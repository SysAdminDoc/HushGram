/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val PINCH_CLEAR_MODE_PART = "Clean up Reels: Pinch for clear mode"
internal const val REEL_PINCH_CLEAR_MODE = "$EXTENSION_PACKAGE/reels/ReelPinchClearMode;"
internal const val PINCH_CLEAR_MODE_SCALED = "$REEL_PINCH_CLEAR_MODE->scaled(Ljava/lang/Object;)V"
internal const val EXIT_BUTTON_DRAWABLE = "Landroid/graphics/drawable/Drawable;"
internal const val CLEAR_MODE_EXIT_ICON = "$REEL_PINCH_CLEAR_MODE->exitIcon($EXIT_BUTTON_DRAWABLE)$EXIT_BUTTON_DRAWABLE"
internal const val CLEAR_MODE_EXIT_PART = "$REEL_PINCH_CLEAR_MODE->exitPart(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"
private const val OBJECT = "Ljava/lang/Object;"
private const val SCALE_DETECTOR = "Landroid/view/ScaleGestureDetector;"

/**
 * Where Pinch for clear mode goes (#744): the Reels viewer's pinch listener and its field holding
 * the reel it was made for, and, where Keep clear mode on found the exit button's render, the three
 * places in it that Hide the exit button in clear mode changes.
 *
 * Up to 458, the listener's scale end ran an action that read a server flag and, with it on, wrote
 * the reel's clear mode state, which showed nothing, so the patch answered the flag and handed the
 * writes to the extension. 459 dropped the flag and the action: its scale end (`LX/0KDL` on
 * 386513489) only logs a zoom, so the listener's scale end hands the extension its reel first thing,
 * each time two fingers lift off a reel. The listener only gets the pinch while Instagram's zoom for
 * Reels doesn't take it.
 */
internal class PinchClearModeHooks(
    val listener: String,
    /** The listener's field holding its reel. */
    val item: FieldReference,
    val button: Method?,
    val parts: ExitButtonParts?,
) {
    val itemField: String get() = "${item.definingClass}->${item.name}:${item.type}"
}

/**
 * The exit button render's places, by index: the call building the button's icon, with the register
 * its drawable is in, and the calls adding the circle behind it and its tap to the button's modifier,
 * each with the register it answers into and the one holding the modifier it was handed.
 */
internal class ExitButtonParts(
    val icon: Int,
    val iconDrawable: Int,
    val circle: Int,
    val circleAnswer: Int,
    val circleBefore: Int,
    val tap: Int,
    val tapAnswer: Int,
    val tapBefore: Int,
    val modifier: String,
) {
    fun sameShape(other: ExitButtonParts): Boolean =
        iconDrawable == other.iconDrawable && circleAnswer == other.circleAnswer && circleBefore == other.circleBefore &&
            tapAnswer == other.tapAnswer && tapBefore == other.tapBefore && modifier == other.modifier
}

private fun stopPinch(detail: String): Nothing = throw PatchException("$PINCH_CLEAR_MODE_PART: $detail")

/**
 * What [findPinchClearMode] finds, or null with a warning when the build differs, so Clean up Reels
 * goes in without Pinch for clear mode rather than not at all. An exit button that doesn't fit
 * leaves only Hide the exit button in clear mode out.
 */
internal fun BytecodePatchContext.findPinchClearModeWhereItFits(clearMode: ClearModeHooks?): PinchClearModeHooks? = try {
    findPinchClearMode(clearMode)
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. Clean up Reels goes in without Pinch for clear mode.")
    null
}

/**
 * The Reels viewer's pinch listener ([pinchListeners], one of them), its one scale end, which nothing
 * may jump back to the start of and which needs a local for the hook, and the listener's one field
 * holding the reel Keep clear mode on found. Then the exit button's parts in the render [clearMode]
 * found, or null with a warning where they don't fit. Fails before anything changes when the
 * listener isn't so, or when Keep clear mode on wasn't found, since its handler is what turns clear
 * mode on and off.
 */
internal fun BytecodePatchContext.findPinchClearMode(clearMode: ClearModeHooks?): PinchClearModeHooks {
    if (clearMode == null) stopPinch("Keep clear mode on's places weren't found, so nothing can turn clear mode on and off for a pinch")
    val button = clearMode.button
    val (listener, item) = findPinchScaleEnd(clearMode.item)
    if (classDefBy(REEL_PINCH_CLEAR_MODE).methods.count { it.isScaledHook() } != 1) {
        stopPinch("$REEL_PINCH_CLEAR_MODE has no static void scaled(Object)")
    }
    val parts = try {
        button.exitButtonParts()
    } catch (unknown: PatchException) {
        patchLog.warning("${unknown.message}. Pinch for clear mode goes in without Hide the exit button in clear mode.")
        null
    }
    return PinchClearModeHooks(listener, item, button.takeIf { parts != null }, parts)
}

/** The pinch listener's type and its one instance field holding a reel of type [item], checked as [findPinchClearMode] says. */
internal fun BytecodePatchContext.findPinchScaleEnd(item: String): Pair<String, FieldReference> {
    val listeners = pinchListeners()
    val listener = listeners.singleOrNull() ?: stopPinch("expected one pinch listener logging $PINCH_TO_ZOOM, found ${listeners.size}")
    val ends = listener.methods.filter { it.isScaleEnd() }
    val end = ends.singleOrNull() ?: stopPinch("expected one scale end in ${listener.type}, found ${ends.size}")
    end.requireScaleEndHookable(listener.type)
    val items = listener.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == item }
    val field = items.singleOrNull() ?: stopPinch("expected one field of ${listener.type} holding its reel, a $item, found ${items.size}")
    return listener.type to field
}

/** An instance onScaleEnd(ScaleGestureDetector) answering nothing. */
internal fun Method.isScaleEnd(): Boolean =
    name == "onScaleEnd" && returnType == "V" && !AccessFlags.STATIC.isSet(accessFlags) &&
        parameterTypes.map(CharSequence::toString) == listOf(SCALE_DETECTOR)

private fun Method.isScaledHook(): Boolean =
    name == "scaled" && returnType == "V" && AccessFlags.STATIC.isSet(accessFlags) && parameterTypes.map(CharSequence::toString) == listOf(OBJECT)

/** The scale end's hook borrows its first local and goes in first, where nothing may jump back to. */
private fun Method.requireScaleEndHookable(listener: String) {
    if (implementation == null) stopPinch("$listener->onScaleEnd has no body")
    if (localRegisterCount() < 1) stopPinch("$listener->onScaleEnd has no local register for the hook")
    if (0 in jumpTargets()) stopPinch("$listener->onScaleEnd jumps back to its start")
}

/**
 * Hands the pinch listener's reel to [PINCH_CLEAR_MODE_SCALED] first thing in its scale end, read
 * into the scale end's first local from `this`, which a hook at the start always finds in place.
 * Where the exit button's parts were found, it also hands the button's icon to [CLEAR_MODE_EXIT_ICON]
 * and its circle and tap to [CLEAR_MODE_EXIT_PART], each with the modifier from before it, so a
 * hidden button keeps its place and size but draws nothing and takes no tap. Its visibility handler
 * stays, which is how Instagram hears the button leave the screen and ends clear mode on a swipe.
 * Goes in after Keep clear mode on's hooks, so the render's places are found again in the hooked
 * render, and stops when they aren't the ones found before.
 */
internal fun BytecodePatchContext.pinchClearMode(found: PinchClearModeHooks) {
    val end = mutableClassDefBy(found.listener).methods.filter { it.isScaleEnd() }.singleOrNull()
        ?: stopPinch("${found.listener}'s scale end changed after it was found")
    end.requireScaleEndHookable(found.listener)
    val render = found.button?.let { button ->
        mutableClassDefBy(button.definingClass).methods.single {
            it.name == button.name && it.parameterTypes.map(Any::toString) == button.parameterTypes.map(Any::toString) &&
                it.returnType == button.returnType
        }
    }
    val parts = render?.let { hooked ->
        val again = hooked.exitButtonParts()
        if (!again.sameShape(found.parts!!)) stopPinch("the exit button's render changed shape after its places were found")
        again
    }
    // `this` may sit past v15, so it's moved down before the read.
    end.addInstructions(
        0,
        """
            move-object/from16 v0, p0
            iget-object v0, v0, ${found.itemField}
            invoke-static { v0 }, $PINCH_CLEAR_MODE_SCALED
        """,
    )
    if (render != null && parts != null) hideExitButton(render, parts)
}

private fun hideExitButton(render: MutableMethod, parts: ExitButtonParts) {
    val modifier = parts.modifier
    fun kept(answer: Int, before: Int) = """
        invoke-static { v$before, v$answer }, $CLEAR_MODE_EXIT_PART
        move-result-object v$answer
        check-cast v$answer, $modifier
    """
    val icon = """
        invoke-static/range { v${parts.iconDrawable} .. v${parts.iconDrawable} }, $CLEAR_MODE_EXIT_ICON
        move-result-object v${parts.iconDrawable}
    """
    // Last place first, so no write moves another's. The tap's answer and the icon's call can share a
    // place, and either order there is the same, since they touch different registers.
    listOf(
        parts.icon to icon,
        parts.tap + 2 to kept(parts.tapAnswer, parts.tapBefore),
        parts.circle + 2 to kept(parts.circleAnswer, parts.circleBefore),
    ).sortedByDescending { it.first }.forEach { (at, smali) -> render.addInstructions(at, smali) }
}

/**
 * The exit button's places in [this] render: the one static call taking a drawable and a modifier and
 * answering something else, the button's icon; the one taking a drawable and a modifier and answering
 * a modifier, the circle behind it; and the tap, the static call taking a modifier and an action and
 * answering a modifier, whose answer is the modifier the icon gets, with nothing in between writing
 * it. Each answer is moved straight into a register other than the modifier it was handed, which
 * stays as it was for the hook, and the hooks' two-register calls need both under v16. Nothing may
 * jump into a place a hook goes, or the hook would be skipped.
 */
internal fun Method.exitButtonParts(): ExitButtonParts {
    val code = implementation?.instructions?.toList() ?: stopPinch("the exit button's render $definingClass->$name has no body")
    fun staticCall(at: Int): MethodReference? {
        val instruction = code[at]
        if (instruction.opcode != Opcode.INVOKE_STATIC && instruction.opcode != Opcode.INVOKE_STATIC_RANGE) return null
        return (instruction as ReferenceInstruction).reference as? MethodReference
    }
    fun parameters(call: MethodReference) = call.parameterTypes.map(CharSequence::toString)
    val icons = code.indices.filter { at ->
        val call = staticCall(at) ?: return@filter false
        val types = parameters(call)
        types.size == 2 && types[0] == EXIT_BUTTON_DRAWABLE && call.returnType.startsWith("L") && call.returnType != types[1]
    }
    val icon = icons.singleOrNull() ?: stopPinch("expected one call building the exit button's icon, found ${icons.size}")
    val modifier = parameters(staticCall(icon)!!)[1]
    val (iconDrawable, iconModifier) = code[icon].pinchRegisters()
    val circles = code.indices.filter { at ->
        val call = staticCall(at) ?: return@filter false
        parameters(call) == listOf(EXIT_BUTTON_DRAWABLE, modifier) && call.returnType == modifier
    }
    val circle = circles.singleOrNull() ?: stopPinch("expected one call adding the exit button's circle, found ${circles.size}")
    val circleAnswer = answerOf(code, circle) ?: stopPinch("the exit button's circle isn't moved straight into a register")
    val circleBefore = code[circle].pinchRegisters()[1]
    val written = (icon - 1 downTo 0).firstOrNull { code[it].writesRegister(iconModifier) }
        ?: stopPinch("the exit button's icon gets a modifier nothing wrote")
    val tap = written - 1
    val tapCall = staticCall(tap.coerceAtLeast(0))
    if (code[written].opcode != Opcode.MOVE_RESULT_OBJECT || tapCall == null ||
        parameters(tapCall) != listOf(modifier, FUNCTION1) || tapCall.returnType != modifier
    ) {
        stopPinch("the exit button's icon doesn't get its modifier straight from the call adding its tap")
    }
    val tapAnswer = iconModifier
    val tapBefore = code[tap].pinchRegisters()[0]
    if (tapBefore == tapAnswer || circleBefore == circleAnswer) stopPinch("the exit button writes a modifier over the one it was handed")
    if (listOf(tapBefore, tapAnswer, circleBefore, circleAnswer).any { it > 15 }) {
        stopPinch("the exit button keeps its modifiers past v15, out of reach of the hook's call")
    }
    val targets = jumpTargets()
    if (listOf(icon, tap + 2, circle + 2).any { it in targets }) stopPinch("the exit button's render jumps into a place a hook goes")
    return ExitButtonParts(icon, iconDrawable, circle, circleAnswer, circleBefore, tap, tapAnswer, tapBefore, modifier)
}

/** The register the call at [at] answers into, when the next instruction moves its answer straight into one. */
private fun answerOf(code: List<Instruction>, at: Int): Int? {
    val next = code.getOrNull(at + 1) ?: return null
    return if (next.opcode == Opcode.MOVE_RESULT_OBJECT) (next as OneRegisterInstruction).registerA else null
}

/** The registers an invoke names, in order. */
private fun Instruction.pinchRegisters(): List<Int> = when (this) {
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}

/** Whether [this] writes [register], wide writes included. */
private fun Instruction.writesRegister(register: Int): Boolean {
    if (this !is OneRegisterInstruction) return false
    if (opcode.setsRegister() && registerA == register) return true
    return opcode.setsWideRegister() && registerA + 1 == register
}
