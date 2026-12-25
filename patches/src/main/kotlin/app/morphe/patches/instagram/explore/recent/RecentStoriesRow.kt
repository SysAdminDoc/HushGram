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
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.requireFreeAt
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.util.ControlFlow
import app.morphe.util.RegisterLiveness
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.reachingWrites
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
private val ANY_IS_EMPTY = Regex("""Ljava/util/\w+;->isEmpty\(\)Z""")
private val STATIC_CALLS = setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)

private val FIELD_READS = setOf(
    Opcode.IGET, Opcode.IGET_BOOLEAN, Opcode.IGET_BYTE, Opcode.IGET_CHAR, Opcode.IGET_SHORT, Opcode.IGET_WIDE,
    Opcode.IGET_OBJECT,
)

/**
 * Where the Recent group of Search's empty screen gets its hide check, in [type]->[name]: in front of
 * instruction [at], near [check], the group's own emptiness test, which skips to [skip] past the
 * whole group (its header, its row of circles and Show more). [gate] is Instagram's flag for drawing
 * the group as a row of circles, read off the register [holder] in front of the test. Without a
 * [gate] the flag is a config switch's answer, already in [holder] at [at], right after it is read.
 * [scratch] is the register the test's answer lands in.
 */
internal class RecentStoriesSite(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val check: Int,
    val at: Int,
    val skip: Int,
    val gate: FieldReference?,
    val holder: Int,
    val scratch: Int,
)

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Instruction.methodCalled() = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.toString()

/**
 * Each builder of Search's empty screen naming [NULL_STATE_RECENT] whose Recent group has one of the
 * two shapes 457 and 460 build (#1014). Both start with the recent list's isEmpty test and a branch
 * past the whole group when it is, and end in a flag whose branch keeps the code naming
 * [NULL_STATE_RECENT], where the row of circles is made, on the not-zero side.
 *
 * - The empty screen's builder reads the flag as a boolean off an object after the test. The same
 *   object is read just in front of the test, off the same register, which nothing writes in between.
 * - The classic Search screen's builder (MainSearchResultsProvider in 460) asks a config switch for
 *   the flag after the test: a static call taking a long answers it. Nothing between the test and
 *   that answer branches, and nothing jumps in there.
 *
 * Throws when no builder has either, or when the registers the check needs can't be used there.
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
    return fieldFlagSite(method, code, named, flow) ?: configFlagSite(method, code, named, flow)
}

private fun fieldFlagSite(method: Method, code: List<Instruction>, named: Int, flow: ControlFlow): RecentStoriesSite? {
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
    return RecentStoriesSite(method.definingClass, method.name, method.parameterTypes.map(Any::toString), check, check, skip, field, holder, scratch)
}

private fun configFlagSite(method: Method, code: List<Instruction>, named: Int, flow: ControlFlow): RecentStoriesSite? {
    // The flag: the nearest if-eqz in front of the named group whose zero side lands past it, on a
    // config switch's answer, the boolean of a static call taking a long, and nothing else.
    val branchAt = (named - 1 downTo 0).firstOrNull { code[it].opcode == Opcode.IF_EQZ && flow.normal[it].first() > named }
        ?: return null
    val holder = (code[branchAt] as OneRegisterInstruction).registerA
    val answered = reachingWrites(method, code, holder, branchAt).singleOrNull() ?: return null
    if (answered < 1 || code[answered].opcode != Opcode.MOVE_RESULT) return null
    val asked = code[answered - 1]
    val call = (asked as? ReferenceInstruction)?.reference as? MethodReference ?: return null
    if (asked.opcode !in STATIC_CALLS || call.returnType != "Z" || call.parameterTypes.none { it.toString() == "J" }) return null
    // The group's emptiness test in front of it: isEmpty on a java.util collection, its answer, and
    // a branch past the whole group on yes.
    val check = (answered - 2 downTo 0).firstOrNull { code[it].methodCalled()?.let(ANY_IS_EMPTY::matches) == true } ?: return null
    val answer = code.getOrNull(check + 1)
    val branch = code.getOrNull(check + 2)
    if (answer?.opcode != Opcode.MOVE_RESULT || branch?.opcode != Opcode.IF_NEZ) return null
    val scratch = (answer as OneRegisterInstruction).registerA
    if ((branch as OneRegisterInstruction).registerA != scratch) return null
    val skip = flow.normal[check + 2].first()
    if (skip <= named) return null
    val where = "${method.definingClass}->${method.name}"
    // The check goes right after the answer, so a yes must find the method just as the test's yes
    // would: the only road there is the one from the test, and nothing it changed on the way is read
    // where an empty group goes.
    val at = answered + 1
    (check + 3 until at).firstOrNull { flow.normal[it] != listOf(it + 1) }?.let {
        refuse("$where branches at instruction $it, between the Recent group's test and its flag")
    }
    method.jumpTargets().firstOrNull { it in check + 3..at }?.let {
        refuse("$where jumps to instruction $it, between the Recent group's test and its flag")
    }
    val changed = (check + 1 until at).flatMap { code[it].written() }.toSet()
    val read = RegisterLiveness.of(method).liveInto(skip).filter { it in changed }.sorted()
    if (read.isNotEmpty()) {
        refuse("$where reads ${read.joinToString { "v$it" }} where an empty Recent group goes, which the check would reach changed")
    }
    method.requireFreeAt(PATCH, at, listOf(scratch), listOf(skip))
    return RecentStoriesSite(method.definingClass, method.name, method.parameterTypes.map(Any::toString), check, at, skip, null, holder, scratch)
}

/** The registers an instruction writes: its first, and the one after it for a wide value. */
private fun Instruction.written(): List<Int> {
    if (!opcode.setsRegister() || this !is OneRegisterInstruction) return emptyList()
    return if (opcode.setsWideRegister()) listOf(registerA, registerA + 1) else listOf(registerA)
}

/**
 * Puts the extension's check in front of each group's emptiness test, or right after the config
 * switch's answer: the flag goes to [HIDES_STORY_ROW], and a yes skips to where an empty group goes,
 * so the header, the row of circles and Show more are never added and nothing is left in their place.
 */
internal fun BytecodePatchContext.hideRecentStoriesRows(sites: List<RecentStoriesSite>) {
    for (site in sites) {
        val method = mutableClassDefBy(site.type).methods.single {
            it.name == site.name && it.parameterTypes.map(Any::toString) == site.parameters
        }
        val skip = method.getInstruction(site.skip)
        val flag = if (site.gate != null) site.scratch else site.holder
        val read = site.gate?.let { "iget-boolean v${site.scratch}, v${site.holder}, $it" }.orEmpty()
        method.addInstructionsAtControlFlowLabel(
            site.at,
            """
                $read
                invoke-static/range { v$flag .. v$flag }, $HIDES_STORY_ROW
                move-result v${site.scratch}
                if-nez v${site.scratch}, :skip
            """,
            ExternalLabel("skip", skip),
        )
    }
}
