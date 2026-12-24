/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.theme

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.classesLoading
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Accent color"

/** The extension's answer to the color the Messages folder chip paints its unread dot with (#671). */
internal const val SWAP_BADGE = "$ACCENT_THEME->composeBadge(J)J"

/** The trace name Compose gives the content of a Messages folder chip (Primary, Requests), which draws the unread dot. */
internal const val FOLDER_CHIP_CONTENT =
    "instagram.features.direct.inbox.feature.folderrowpill.ui.FolderPillChip.<anonymous> (FolderRowPillRow.kt:434)"

/**
 * The key the chip content's Compose trace starts with. 456 logs the key without [FOLDER_CHIP_CONTENT]
 * (`LX/0Q8n;->invoke` on 386214574), and the key stays put as long as the chip's source does.
 */
internal const val FOLDER_CHIP_TRACE_KEY = 0x615bc9e1

/** Whether [method] starts the chip content's Compose trace, by its label or its key. */
internal fun BytecodePatchContext.tracesFolderChip(method: Method): Boolean =
    loadsString(method, FOLDER_CHIP_CONTENT) || startsFolderChipTrace(method)

/** Whether [method] loads [FOLDER_CHIP_TRACE_KEY], as 456's chip content does to start its trace. */
internal fun startsFolderChipTrace(method: Method): Boolean = method.implementation?.instructions?.any {
    it.opcode == Opcode.CONST && (it as NarrowLiteralInstruction).narrowLiteral == FOLDER_CHIP_TRACE_KEY
} == true

private fun refuse(why: String): Nothing = throw PatchException("$PATCH: $why")

/** Where a folder chip's content paints its dot: in [method], the background call at [call], its color in the pair from [color]. */
internal class ChipDot(val method: Method, val call: Int, val color: Int)

/**
 * The unread dot on the Messages inbox's folder chips (#671). The chip is Compose, and its content
 * paints the dot as a background whose color comes from Instagram's Compose palette (`LX/05Ah;->A0j`
 * on 386014758, or Prism's token read), never from a theme attribute, so the badge style Badges in the
 * accent color lays on the theme can't reach it. The content is the method starting its trace (see
 * [tracesFolderChip]); of its background calls (see [paletteBackgrounds]), the chip's own reads its
 * color from the content's own field and the dot's from a palette object's long field.
 * Answers null with a warning when there's not exactly one such call or something jumps onto it, and
 * refuses without the extension's hook.
 */
internal fun BytecodePatchContext.findChipDot(): ChipDot? {
    val contents = (classesLoadingString(FOLDER_CHIP_CONTENT) + classesLoading(FOLDER_CHIP_TRACE_KEY.toLong()))
        .distinctBy { it.type }
        .flatMap { type -> type.methods.filter { tracesFolderChip(it) } }
    val dots = contents.flatMap { method -> paletteBackgrounds(method).map { (call, color) -> ChipDot(method, call, color) } }
    if (dots.size != 1) {
        patchLog.warning("$PATCH: ${dots.size} folder chip dots found, not one, so the Messages chips keep Instagram's red dot")
        return null
    }
    if (classDefByOrNull(ACCENT_THEME)?.methods?.any {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == SWAP_BADGE &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } != true
    ) {
        refuse("the extension has no public static $SWAP_BADGE")
    }
    val dot = dots.single()
    if (dot.call in dot.method.jumpTargets()) {
        patchLog.warning("$PATCH: something jumps onto the folder chip's dot, so the Messages chips keep Instagram's red dot")
        return null
    }
    return dot
}

/**
 * Hands the color the folder chip's dot is about to be painted with to the extension right before
 * the background call, and paints with its answer instead (#671). Nothing jumps there, and both of
 * the palette's paths have joined by then. Leaves the chips as they are when there's no one dot.
 */
internal fun BytecodePatchContext.tintChipDot() {
    val dot = findChipDot() ?: return
    val method = mutableClassDefBy(dot.method.definingClass).methods.single {
        it.name == dot.method.name && it.parameterTypes.map(Any::toString) == dot.method.parameterTypes.map(Any::toString) &&
            it.returnType == dot.method.returnType
    }
    method.addInstructions(
        dot.call,
        """
            invoke-static/range { v${dot.color} .. v${dot.color + 1} }, $SWAP_BADGE
            move-result-wide v${dot.color}
        """,
    )
}

/**
 * [method]'s background calls painting a color read from a palette: each static
 * (Object, Object, long)Object, or (Object, long)Object as the armeabi-v7a build calls it, or a static
 * laying out what it painted too ([laysOutBackground]), whose long
 * pair was last written, going back through the code, by an `iget-wide` of a long field of another
 * class, or by the result of another class's static long read, as 456's armeabi-v7a build reads a
 * Prism token (`LX/0T63;->A06` on 386214562). Answers the call's index and the pair's first register.
 */
internal fun BytecodePatchContext.paletteBackgrounds(method: Method): List<Pair<Int, Int>> {
    val code = method.implementation?.instructions?.toList().orEmpty()
    return code.indices.mapNotNull { at ->
        val call = code[at]
        if (call.opcode != Opcode.INVOKE_STATIC) return@mapNotNull null
        val called = (call as ReferenceInstruction).reference as MethodReference
        val parameters = called.parameterTypes.map(Any::toString)
        if (!called.paints(2..3) && !laysOutBackground(called)) return@mapNotNull null
        val passed = call as FiveRegisterInstruction
        if (passed.registerCount != parameters.size + 1) return@mapNotNull null
        val registers = passed.passed()
        val color = registers[registers.size - 2]
        if (registers.last() != color + 1) return@mapNotNull null
        val read = code.lastWriteOf(at, color) ?: return@mapNotNull null
        if ((read as OneRegisterInstruction).registerA != color) return@mapNotNull null
        val palette = when (read.opcode) {
            Opcode.IGET_WIDE -> ((read as ReferenceInstruction).reference as FieldReference).takeIf { it.type == "J" }?.definingClass
            Opcode.MOVE_RESULT_WIDE -> code.getOrNull(code.indexOf(read) - 1)?.takeIf { it.opcode == Opcode.INVOKE_STATIC }
                ?.let { (it as ReferenceInstruction).reference as MethodReference }?.takeIf { it.returnType == "J" }?.definingClass
            else -> null
        }
        if (palette == null || palette == method.definingClass) return@mapNotNull null
        at to color
    }
}

/** Whether this is a background call: [taken] parameters, all objects but the last, a long, answering an object. */
private fun MethodReference.paints(taken: IntRange): Boolean {
    val parameters = parameterTypes.map(Any::toString)
    return parameters.size in taken && parameters.last() == "J" && parameters.dropLast(1).all { it.startsWith("L") } && returnType.startsWith("L")
}

private fun FiveRegisterInstruction.passed(): List<Int> =
    listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)

/**
 * Whether [called] is a static (composer, modifier, shape, long) void that starts by handing the last
 * three to a background call, then lays the result out: 460's arm64 build paints the chip's dot with
 * one (0U45.A1H on 386614099). An icon's draw has the same shape and hands them to something else.
 */
private fun BytecodePatchContext.laysOutBackground(called: MethodReference): Boolean {
    val parameters = called.parameterTypes.map(Any::toString)
    if (called.returnType != "V" || parameters.size != 4 || parameters.last() != "J" || !parameters.dropLast(1).all { it.startsWith("L") }) return false
    val body = classDefByOrNull(called.definingClass)?.methods?.singleOrNull {
        it.name == called.name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == parameters
    } ?: return false
    val first = body.implementation?.instructions?.firstOrNull() ?: return false
    if (first.opcode != Opcode.INVOKE_STATIC) return false
    val handed = body.localRegisterCount() + 1
    return ((first as ReferenceInstruction).reference as MethodReference).paints(3..3) &&
        (first as FiveRegisterInstruction).passed() == List(4) { handed + it }
}

/** The last instruction before [at] writing [register], as one register or half of a pair, or null for none. */
private fun List<Instruction>.lastWriteOf(at: Int, register: Int): Instruction? =
    subList(0, at).lastOrNull { instruction ->
        val written = (instruction as? OneRegisterInstruction)?.registerA
        instruction.opcode.setsRegister() && written != null &&
            (written == register || written == register + 1 || instruction.opcode.setsWideRegister() && written + 1 == register)
    }
