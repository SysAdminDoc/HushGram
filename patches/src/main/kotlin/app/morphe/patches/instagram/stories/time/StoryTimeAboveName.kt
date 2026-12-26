/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.time

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.misc.flags.FlagLoad
import app.morphe.patches.instagram.misc.flags.findFlagLoads
import app.morphe.util.reachingWrites
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/*
 * Time above the name (#1052), a choice under Show a story's exact time.
 *
 * Instagram 460 draws a story header's name and time two ways. While the server flag
 * [COMPOSE_ROW_FLAG] is on, as it is on the S22, both go in one Compose row
 * (reel_viewer_title_row_compose), which can't be rearranged. Otherwise the header binds its
 * name view (reel_viewer_title) and its time view (reel_viewer_timestamp), side by side in the
 * name's row (reel_viewer_title_row). The header's state, a data class whose toString starts
 * "StoryHeaderUiState(title=", says which in its shouldUseComposeTitleRow, read on 460 off a lazy
 * of the header's config (0Im1.A05) holding that flag's read (0Jtj case 0x42).
 *
 * The patch answers that flag through [COMPOSE_ROW], which answers off while the time goes above
 * the name, and asks [PLACE_TIME] with the time view where the header's time binder (029p.A00 on
 * 460: the one static method taking the state and the header's views that reads the state's
 * formattedTimestamp and sets one TextView's text) returns after setting it. The flag the header
 * binder reads before inflating the Compose row's stub (0x811214001b67ea) only picks the stub's
 * inflater, inside the Compose branch, so it isn't the one answered.
 *
 * A build where any of it isn't there exactly once leaves only this choice out.
 */

internal const val COMPOSE_ROW = "$STORY_TIME->composeRow(I)Z"
internal const val PLACE_TIME = "$STORY_TIME->placeTime(Landroid/view/View;)V"

/** The status method saying the choice went in, so its switch is offered. */
internal const val ABOVE_NAME_STATUS = "storyTimeAboveName"

/** The server flag that has a story header draw its name and time as one Compose row, on 460. */
internal const val COMPOSE_ROW_FLAG = 0x811214000967e3L

/** How the header state's toString starts, and what it writes before the formatted time. */
internal const val HEADER_STATE = "StoryHeaderUiState(title="
internal const val HEADER_STATE_TIME = ", formattedTimestamp="

private const val ABOVE = "Time above the name"
private const val TEXT_VIEW = "Landroid/widget/TextView;"
private const val CHAR_SEQUENCE = "Ljava/lang/CharSequence;"
private const val STRING_TYPE = "Ljava/lang/String;"

/**
 * Where the hooks go: [flag], the config's read of [COMPOSE_ROW_FLAG], and the header's time
 * binder [binder] in [type] taking [parameters], whose return after it sets the time's text is at
 * [at] with the time view in [time].
 */
internal class AboveNameSites(
    val flag: FlagLoad,
    val type: String,
    val binder: String,
    val parameters: List<String>,
    val at: Int,
    val time: Int,
)

/**
 * Finds the config's one read of [COMPOSE_ROW_FLAG] and the header's time binder, or null after the
 * patch log says why, so the rest of Show a story's exact time still goes in. Throws when the
 * extension lacks the hooks.
 */
internal fun findAboveName(): AboveNameSites? {
    fun skip(why: String): AboveNameSites? {
        patchLog.info("$ABOVE: $why. Show a story's exact time goes in without putting the time above the name.")
        return null
    }
    val hooks = classDefByOrNull(STORY_TIME) ?: throw PatchException("$ABOVE: the extension has no $STORY_TIME")
    for (wanted in listOf(COMPOSE_ROW, PLACE_TIME)) {
        if (hooks.methods.none { "$STORY_TIME->${it.name}${it.shape()}" == wanted && AccessFlags.STATIC.isSet(it.accessFlags) }) {
            throw PatchException("$ABOVE: the extension has no static $wanted")
        }
    }

    val hex = COMPOSE_ROW_FLAG.toString(16)
    val loads = try {
        findFlagLoads(ABOVE, COMPOSE_ROW_FLAG, "Z")
    } catch (refusal: PatchException) {
        return skip(refusal.message ?: "the read of $hex didn't match")
    }
    val flag = loads.singleOrNull() ?: return skip("expected one read of the header's Compose row flag $hex, found ${loads.size}")

    val states = classesLoadingString(HEADER_STATE).filter { state ->
        state.methods.any { it.name == "toString" && it.parameterTypes.isEmpty() && loadsString(it, HEADER_STATE) }
    }
    val state = states.singleOrNull() ?: return skip("expected one class whose toString starts \"$HEADER_STATE\", found ${states.size}")
    // A data class's toString reads its fields first, then appends each label and its value in turn.
    val toString = state.methods.first { it.name == "toString" && it.parameterTypes.isEmpty() }
    val written = toString.code()
    val labels = written.indices.filter { stringLoadedAt(written, it) == HEADER_STATE_TIME }
    val label = labels.singleOrNull() ?: return skip("expected ${state.type}'s toString to write \"$HEADER_STATE_TIME\" once, found ${labels.size}")
    val value = (label + 1 until written.size).filter { written[it].appends() }.getOrNull(1)
        ?: return skip("${state.type}'s toString appends nothing after \"$HEADER_STATE_TIME\"")
    val reads = reachingWrites(toString, written, written[value].arguments()[1], value)
    val field = reads.singleOrNull()?.let { written[it] }?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.field()
        ?.takeIf { it.definingClass == state.type && it.type == STRING_TYPE }
        ?: return skip("${state.type}'s toString doesn't write a String of its own after \"$HEADER_STATE_TIME\"")

    val binders = classesAccessing(state.type, field.name, Opcode.IGET_OBJECT).flatMap { holder ->
        holder.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && method.parameterTypes.size == 2 &&
                method.parameterTypes[0].toString() == state.type &&
                method.code().any { it.opcode == Opcode.IGET_OBJECT && it.field()?.let { read -> read.definingClass == state.type && read.name == field.name } == true } &&
                method.code().count { it.setsText() } == 1
        }
    }
    val binder = binders.singleOrNull()
        ?: return skip("expected one static (${state.type}, views)V setting the text of the time it reads, found ${binders.size}")
    val where = "${binder.definingClass}->${binder.name}"
    val code = binder.code()
    val set = code.indexOfFirst { it.setsText() }
    val time = code[set].arguments().first()
    val returned = (set + 1 until code.size).firstOrNull { code[it].opcode == Opcode.RETURN_VOID }
        ?: return skip("$where doesn't return after setting the time's text")
    if (returned in binder.jumpTargets()) return skip("something in $where jumps to its return after the time's text")
    val view = reachingWrites(binder, code, time, set)
    if (view.isEmpty() || reachingWrites(binder, code, time, returned) != view) {
        return skip("$where doesn't still hold the time's view when it returns")
    }
    return AboveNameSites(flag, binder.definingClass, binder.name, binder.parameterTypes.map(CharSequence::toString), returned, time)
}

/** Asks [PLACE_TIME] with the time view right before the binder's return. The flag is answered with the header's. */
internal fun placeTimeAboveName(sites: AboveNameSites) {
    val binder = mutableClassDefBy(sites.type).methods.single {
        it.name == sites.binder && it.returnType == "V" && it.parameterTypes.map(CharSequence::toString) == sites.parameters
    }
    binder.addInstructions(sites.at, "invoke-static/range { v${sites.time} .. v${sites.time} }, $PLACE_TIME")
}

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Method.shape(): String = "(${parameterTypes.joinToString("")})$returnType"

private fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

/** Whether this sets a TextView's text from a CharSequence. */
private fun Instruction.setsText(): Boolean {
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_VIRTUAL_RANGE) return false
    val called = (this as ReferenceInstruction).reference as? MethodReference ?: return false
    return called.definingClass == TEXT_VIEW && called.name == "setText" && called.returnType == "V" &&
        called.parameterTypes.map(CharSequence::toString) == listOf(CHAR_SEQUENCE)
}

/** Whether this appends one value to a StringBuilder. */
private fun Instruction.appends(): Boolean {
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_VIRTUAL_RANGE) return false
    val called = (this as ReferenceInstruction).reference as? MethodReference ?: return false
    return called.definingClass == "Ljava/lang/StringBuilder;" && called.name == "append" && called.parameterTypes.size == 1
}

/** The registers an invoke hands over, in order. */
private fun Instruction.arguments(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}
