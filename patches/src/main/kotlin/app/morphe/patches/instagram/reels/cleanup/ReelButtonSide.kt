/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireFreeAt
import app.morphe.util.ControlFlow
import app.morphe.util.namedRegisters
import app.morphe.util.readsAfter
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal const val REEL_BUTTONS_LEFT = "$EXTENSION_PACKAGE/reels/ReelButtonSide;->left()Z"
internal const val REEL_BUTTONS_GUTTER = "$EXTENSION_PACKAGE/reels/ReelButtonSide;->otherGutter(I)Z"

private const val BUTTON_SIDE_SWITCH = "Reel buttons on the left"
private const val OVERLAY = "clips_info_overlay_component"
private const val GUTTER_HOST = "clips_wide_screen_border_host"
private const val CONTEXT = "Landroid/content/Context;"

/**
 * Where a reel's buttons get their side, found before anything changes.
 *
 * Over the reel, [overlay] lays the caption and the column of buttons out in one row, built at
 * instruction [row], whose last argument, v[reverse], says whether to lay it out in reverse.
 *
 * Beside the reel, on a wide window, [gutter] measures the column's place from one of the two gutters,
 * picked at instruction [direction] by v[rightToLeft], and sets it from the start edge at [place].
 * [fromEnd] is the call that sets the same place from the end edge.
 */
internal class ReelButtonSideSites(
    val overlay: Method,
    val row: Int,
    val reverse: Int,
    val gutter: Method,
    val direction: Int,
    val rightToLeft: Int,
    val place: Int,
    val fromEnd: String,
)

/** [findReelButtonSide], or null with a warning, so Clean up Reels goes in without the side. */
internal fun BytecodePatchContext.findReelButtonSideWhereItFits(): ReelButtonSideSites? = try {
    findReelButtonSide()
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. Clean up Reels goes in without $BUTTON_SIDE_SWITCH.")
    null
}

private fun stopSide(why: String): Nothing = throw PatchException("$BUTTON_SIDE_SWITCH: $why")

internal fun BytecodePatchContext.findReelButtonSide(): ReelButtonSideSites {
    val rows = classesLoadingString(OVERLAY).flatMap { it.methods }.flatMap { method -> buttonRows(method).map { method to it } }
    val (overlay, row) = rows.singleOrNull() ?: stopSide("expected one row holding a reel's buttons, found ${rows.size}")
    val reverse = overlay.code()[row].namedRegisters().last()
    if (row in overlay.jumpTargets()) stopSide("something jumps to the row holding a reel's buttons")
    if (reverse >= overlay.localRegisterCount() || overlay.readsAfter(row, reverse).isNotEmpty()) {
        stopSide("the row's direction is read again after the row")
    }

    val gutters = classesLoadingString(GUTTER_HOST).flatMap { it.methods }.flatMap { method -> gutterPicks(method).map { method to it } }
    val (gutter, direction) = gutters.singleOrNull() ?: stopSide("expected one place picking the buttons' gutter, found ${gutters.size}")
    val rightToLeft = gutter.code()[direction].namedRegisters().single()
    val branch = direction + 2
    if (gutter.readsAfter(direction, rightToLeft) != listOf(branch)) stopSide("the layout direction is read for more than the gutter")

    val places = gutter.code().indices.filter { it > branch }.mapNotNull { at -> fromEndOf(gutter.code()[at])?.let { at to it } }
    val (place, fromEnd) = places.singleOrNull() ?: stopSide("expected one place setting the buttons' position, found ${places.size}")
    val code = gutter.code()
    if (code[place + 1].opcode != Opcode.MOVE_RESULT_OBJECT || place in gutter.jumpTargets() || place + 1 in gutter.jumpTargets()) {
        stopSide("the buttons' position isn't kept right after it's set")
    }
    val result = code[place + 1].namedRegisters().single()
    if (result in code[place].namedRegisters()) stopSide("the buttons' position is set from the register that keeps it")
    gutter.requireFreeAt(BUTTON_SIDE_SWITCH, place, listOf(result))
    return ReelButtonSideSites(overlay, row, reverse, gutter, direction, rightToLeft, place, fromEnd)
}

/**
 * Lays the row over the reel out in reverse, and measures and sets the column beside the reel from
 * the opposite edge, when [REEL_BUTTONS_LEFT] says so.
 */
internal fun BytecodePatchContext.moveReelButtons(sites: ReelButtonSideSites) {
    mutable(sites.overlay).addInstructions(
        sites.row,
        """
            invoke-static { }, $REEL_BUTTONS_LEFT
            move-result v${sites.reverse}
        """,
    )
    val gutter = mutable(sites.gutter)
    val result = gutter.code()[sites.place + 1].namedRegisters().single()
    val arguments = gutter.code()[sites.place].namedRegisters().joinToString { "v$it" }
    gutter.addInstructionsWithLabels(
        sites.place,
        """
            invoke-static { }, $REEL_BUTTONS_LEFT
            move-result v$result
            if-eqz v$result, :start
            invoke-static { $arguments }, ${sites.fromEnd}
            move-result-object v$result
            goto :placed
        """,
        ExternalLabel("start", gutter.getInstruction(sites.place)),
        ExternalLabel("placed", gutter.getInstruction(sites.place + 2)),
    )
    gutter.addInstructions(
        sites.direction + 1,
        """
            invoke-static { v${sites.rightToLeft} }, $REEL_BUTTONS_GUTTER
            move-result v${sites.rightToLeft}
        """,
    )
}

/**
 * The rows in [method] whose last child is a component a static call answers, added only when there
 * is one: the call, its result, a null check that skips to the row, the list, the add, the row.
 */
private fun buttonRows(method: Method): List<Int> {
    val code = method.implementation?.instructions?.toList() ?: return emptyList()
    return code.indices.filter { at ->
        val constructor = code[at].methodCall()?.takeIf { it.name == "<init>" } ?: return@filter false
        if (constructor.parameterTypes.takeLast(2).map(Any::toString) != listOf("Ljava/util/List;", "Z")) return@filter false
        val made = (at - 1 downTo 0).firstOrNull { code[it].opcode == Opcode.NEW_INSTANCE } ?: return@filter false
        if (made < 6 || code[at].opcode != Opcode.INVOKE_DIRECT_RANGE) return@filter false
        val (built, answer, check, list) = code.subList(made - 5, made - 1)
        val add = code[made - 1]
        if (built.methodCall() == null || !built.isStaticCall() || answer.opcode != Opcode.MOVE_RESULT_OBJECT) return@filter false
        val child = answer.namedRegisters().single()
        if (check.opcode != Opcode.IF_EQZ || check.namedRegisters() != listOf(child)) return@filter false
        if (ControlFlow.of(method).normal[made - 3].first() != made) return@filter false
        if (!list.isObjectMove() || add.methodCall()?.name != "add") return@filter false
        val (to, from) = list.namedRegisters()
        if (add.namedRegisters() != listOf(to, child)) return@filter false
        val children = code[at].namedRegisters().let { it[it.size - 2] }
        code.subList(made, at).any { it.isObjectMove() && it.namedRegisters() == listOf(children, from) }
    }
}

/**
 * The instructions in [method] keeping whether the layout runs right to left, where it then takes one
 * gutter from the total width, or the other when it does.
 */
private fun gutterPicks(method: Method): List<Int> {
    val code = method.implementation?.instructions?.toList() ?: return emptyList()
    return (1 until code.size - 3).filter { at ->
        val asked = code[at - 1].methodCall() ?: return@filter false
        if (asked.returnType != "Z" || asked.parameterTypes.map(Any::toString) != listOf(CONTEXT)) return@filter false
        if (code[at].opcode != Opcode.MOVE_RESULT || code[at + 1].opcode != Opcode.SUB_INT || code[at + 3].opcode != Opcode.SUB_INT) return@filter false
        if (code[at + 2].opcode != Opcode.IF_EQZ || code[at + 2].namedRegisters() != code[at].namedRegisters()) return@filter false
        val (end, total, first) = code[at + 1].namedRegisters()
        val (otherEnd, otherTotal, second) = code[at + 3].namedRegisters()
        end == otherEnd && total == otherTotal && first != second
    }
}

/**
 * For a call setting a style's start and bottom position, the call of the same shape in its class
 * that sets the end and bottom instead, or null for any other call.
 */
private fun BytecodePatchContext.fromEndOf(call: Instruction): String? {
    val from = call.methodCall()?.takeIf { call.opcode == Opcode.INVOKE_STATIC && it.parameterTypes.size == 3 } ?: return null
    val shape = from.parameterTypes.map(Any::toString)
    if (from.returnType != shape[0] || shape[1] != shape[2]) return null
    val siblings = classDefByOrNull(from.definingClass)?.methods?.filter {
        it.returnType == from.returnType && it.parameterTypes.map(Any::toString) == shape
    } ?: return null
    if (siblings.singleOrNull { it.name == from.name }?.let { edges(it) } != listOf("POSITION_START", "POSITION_BOTTOM")) return null
    return siblings.singleOrNull { edges(it) == listOf("POSITION_END", "POSITION_BOTTOM") }
        ?.let { "${it.definingClass}->${it.name}(${shape.joinToString("")})${it.returnType}" }
}

/**
 * The edges a position setter sets its second and third arguments on, as Instagram's layout names
 * them. The setter hands every edge, most of them null, to one method that checks each for null and
 * then reads that edge's name.
 */
private fun BytecodePatchContext.edges(setter: Method): List<String>? {
    val code = setter.implementation?.instructions?.toList() ?: return null
    val parameters = setter.localRegisterCount()
    val held = mutableMapOf(parameters + 1 to 1, parameters + 2 to 2)
    for (instruction in code) {
        if (instruction.isObjectMove()) {
            val (to, from) = instruction.namedRegisters()
            val value = held[from]
            if (value == null) held.remove(to) else held[to] = value
            continue
        }
        val call = instruction.methodCall() ?: continue
        val all = classDefByOrNull(call.definingClass)?.methods?.singleOrNull {
            it.name == call.name && it.returnType == call.returnType && it.parameterTypes.map(Any::toString) == call.parameterTypes.map(Any::toString)
        } ?: return null
        val slots = instruction.namedRegisters().map { held[it] }
        return listOf(1, 2).map { edge(all, slots.indexOf(it)) ?: return null }
    }
    return null
}

/** The name of the edge [all] sets argument [slot] on. */
private fun BytecodePatchContext.edge(all: Method, slot: Int): String? {
    if (slot < 0) return null
    val code = all.implementation?.instructions?.toList() ?: return null
    val register = all.localRegisterCount() + slot
    val check = code.indexOfFirst { it.opcode == Opcode.IF_EQZ && it.namedRegisters() == listOf(register) }
    if (check < 0) return null
    val read = code.drop(check).firstOrNull { it.opcode == Opcode.SGET_OBJECT } as? ReferenceInstruction ?: return null
    val field = read.reference as FieldReference
    val names = classDefByOrNull(field.definingClass)?.methods?.singleOrNull { it.name == "<clinit>" }?.implementation?.instructions ?: return null
    var name: String? = null
    for (instruction in names) {
        val reference = (instruction as? ReferenceInstruction)?.reference
        if (reference is StringReference) name = reference.string
        if (instruction.opcode == Opcode.SPUT_OBJECT && reference == field) return name
    }
    return null
}

private fun Method.code() = implementation!!.instructions.toList()

private fun Instruction.methodCall() = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.isStaticCall() = opcode == Opcode.INVOKE_STATIC || opcode == Opcode.INVOKE_STATIC_RANGE

private fun Instruction.isObjectMove() =
    opcode == Opcode.MOVE_OBJECT || opcode == Opcode.MOVE_OBJECT_FROM16 || opcode == Opcode.MOVE_OBJECT_16
