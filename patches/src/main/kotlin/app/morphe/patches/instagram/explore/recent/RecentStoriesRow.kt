/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore.recent

import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.requireFreeAt
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** Rewritten to answer true once the Recent row of story circles can be hidden. */
internal const val RECENT_STORIES_STATUS = "searchRecentStories"
internal const val HIDES_STORY_ROW = "$RECENT_SEARCHES->hidesStoryRow(I)Z"

private const val PATCH = "Hide Recent stories in Search"
private const val IS_EMPTY = "Ljava/util/List;->isEmpty()Z"

private val FIELD_READS = setOf(
    Opcode.IGET, Opcode.IGET_BOOLEAN, Opcode.IGET_BYTE, Opcode.IGET_CHAR, Opcode.IGET_SHORT, Opcode.IGET_WIDE,
    Opcode.IGET_OBJECT,
)

/**
 * Where the Recent group of Search's empty screen gets its hide check, in [type]->[name]: before
 * [check], the group's own emptiness test, which skips to [skip] past the whole group (its header,
 * its row of circles and Show more). [gate] is Instagram's flag for drawing the group as a row of
 * circles, read off the register [holder], and [scratch] is the register the test's answer lands in.
 */
internal class RecentStoriesSite(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val check: Int,
    val skip: Int,
    val gate: FieldReference,
    val holder: Int,
    val scratch: Int,
)

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Instruction.methodCalled() = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.toString()

/**
 * Each builder of Search's empty screen naming [NULL_STATE_RECENT] whose Recent group has the shape
 * 457 builds (#1014): the recent list's isEmpty test, a branch past the whole group when it is, then
 * a boolean flag read off an object, whose branch keeps the code naming [NULL_STATE_RECENT], where
 * the row of circles is made, on the not-zero side. The same object is read just in front of the
 * test, off the same register, which nothing writes in between. Throws when no builder has it, or
 * when the test's answer register or the flag's object can't be used there.
 */
internal fun BytecodePatchContext.findRecentStoriesRows(): List<RecentStoriesSite> {
    val builders = classesLoadingString(NULL_STATE_RECENT).flatMap { it.methods }.filter { loadsString(it, NULL_STATE_RECENT) }
    val sites = builders.mapNotNull { siteIn(it) }
    if (sites.isEmpty()) refuse("no builder of Search's Recent group reads its row-of-circles flag where it was expected")
    return sites
}

private fun BytecodePatchContext.siteIn(method: Method): RecentStoriesSite? {
    val code = method.code()
    val named = code.indices.firstOrNull { stringLoadedAt(code, it) == NULL_STATE_RECENT } ?: return null
    val flow = ControlFlow.of(method)
    // The flag: a boolean read straight into an if-eqz whose zero side lands past the named group.
    val branchAt = (named - 1 downTo 1).firstOrNull { at ->
        val read = code[at - 1]
        val branch = code[at]
        read.opcode == Opcode.IGET_BOOLEAN && branch.opcode == Opcode.IF_EQZ &&
            (branch as OneRegisterInstruction).registerA == (read as TwoRegisterInstruction).registerA &&
            flow.normal[at].first() > named
    } ?: return null
    val gate = branchAt - 1
    val flag = code[gate] as TwoRegisterInstruction
    val field = (code[gate] as ReferenceInstruction).reference as FieldReference
    // The group's emptiness test: List.isEmpty, its answer, and a branch past the group on yes.
    val check = (gate - 1 downTo 0).firstOrNull { code[it].methodCalled() == IS_EMPTY } ?: return null
    val answer = code.getOrNull(check + 1)
    val branch = code.getOrNull(check + 2)
    if (answer?.opcode != Opcode.MOVE_RESULT || branch?.opcode != Opcode.IF_NEZ) return null
    val scratch = (answer as OneRegisterInstruction).registerA
    if ((branch as OneRegisterInstruction).registerA != scratch) return null
    val skip = flow.normal[check + 2].first()
    val where = "${method.definingClass}->${method.name}"
    if (skip <= gate) refuse("$where skips its empty Recent group to instruction $skip, before the group's flag")
    val holder = flag.registerB
    if (holder > 15 || scratch > 15) refuse("$where keeps the Recent group's flag or test answer above v15")
    val written = (check until gate).firstOrNull { at ->
        val instruction = code[at]
        instruction.opcode.setsRegister() && instruction is OneRegisterInstruction && instruction.registerA == holder
    }
    if (written != null) refuse("$where writes v$holder at instruction $written, between the Recent group's test and its flag")
    val readBefore = (maxOf(0, check - 12) until check).any { at ->
        val instruction = code[at]
        instruction.opcode in FIELD_READS && (instruction as TwoRegisterInstruction).registerB == holder &&
            ((instruction as ReferenceInstruction).reference as FieldReference).definingClass == field.definingClass
    }
    if (!readBefore) refuse("$where doesn't read v$holder as ${field.definingClass} just before the Recent group's test")
    method.requireFreeAt(PATCH, check, listOf(scratch), listOf(skip))
    return RecentStoriesSite(method.definingClass, method.name, method.parameterTypes.map(Any::toString), check, skip, field, holder, scratch)
}

/**
 * Puts the extension's check in front of each group's emptiness test: the flag goes to
 * [HIDES_STORY_ROW], and a yes skips to where an empty group goes, so the header, the row of circles
 * and Show more are never added and nothing is left in their place.
 */
internal fun BytecodePatchContext.hideRecentStoriesRows(sites: List<RecentStoriesSite>) {
    for (site in sites) {
        val method = mutableClassDefBy(site.type).methods.single {
            it.name == site.name && it.parameterTypes.map(Any::toString) == site.parameters
        }
        val skip = method.getInstruction(site.skip)
        method.addInstructionsAtControlFlowLabel(
            site.check,
            """
                iget-boolean v${site.scratch}, v${site.holder}, ${site.gate}
                invoke-static/range { v${site.scratch} .. v${site.scratch} }, $HIDES_STORY_ROW
                move-result v${site.scratch}
                if-nez v${site.scratch}, :skip
            """,
            ExternalLabel("skip", skip),
        )
    }
}
