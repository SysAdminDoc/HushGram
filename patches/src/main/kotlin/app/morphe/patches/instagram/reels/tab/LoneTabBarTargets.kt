/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tab

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Hide the Reels tab"

/** What the main activity's tab bar visibility goes through first, see ReelsTab.barVisibility. */
internal const val BAR_VISIBILITY = "$EXTENSION_PACKAGE/reels/ReelsTab;->barVisibility(I)I"

/**
 * The main activity's two methods that take the visibility its tab bar is to have, for Hide the tab bar
 * with one tab left: [shown], the one screens call through an interface the activity implements to show
 * or hide the bar (Hi7 on 386614099), which keeps the visibility and tells Instagram's screens whether the
 * bar shows, and [laidOut], the private one it hands the visibility to (A0X), which lays the screens out
 * for it and sets it on the bar. Instagram's own layout pass calls [laidOut] too, past [shown].
 */
internal class LoneTabBarHooks(val shown: Method, val laidOut: Method)

/**
 * Finds both, failing before anything changes when either isn't there exactly once:
 *
 *  - [LoneTabBarHooks.shown] is the one instance `(int)V` method of [MAIN_ACTIVITY] that hands its int
 *    straight to a `(int, int)V` method of the activity's own with invoke-direct, and an interface the
 *    activity implements names it;
 *  - [LoneTabBarHooks.laidOut] is that `(int, int)V` method.
 *
 * Nothing may jump to the first instruction of either, where the hook goes.
 */
internal fun findLoneTabBar(): LoneTabBarHooks {
    val activity = classDefByOrNull(MAIN_ACTIVITY) ?: refuse("$MAIN_ACTIVITY isn't in the app")
    val found = activity.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && method.parameters() == listOf("I") &&
            method.implementation != null
    }.mapNotNull { method ->
        val visibility = method.parameterRegisterNumber(0)
        val self = visibility - 1
        val calls = method.code().mapNotNull { instruction ->
            val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: return@mapNotNull null
            val args = instruction as? FiveRegisterInstruction ?: return@mapNotNull null
            val handsOn = instruction.opcode == Opcode.INVOKE_DIRECT && called.definingClass == MAIN_ACTIVITY &&
                called.returnType == "V" && called.parameterTypes.map(CharSequence::toString) == listOf("I", "I") &&
                args.registerC == self && args.registerD == visibility
            if (handsOn) called else null
        }.distinctBy { it.name }
        if (calls.isEmpty()) null else method to calls
    }
    val (shown, calls) = found.singleOrNull()
        ?: refuse("expected one method of $MAIN_ACTIVITY handing its int to a (II)V method of its own, found ${found.size}")
    val call = calls.singleOrNull()
        ?: refuse("${shown.describe()} hands its int to ${calls.size} (II)V methods of $MAIN_ACTIVITY, expected one")
    val named = activity.interfaces.mapNotNull { classDefByOrNull(it) }.any { face ->
        face.methods.any { it.name == shown.name && it.returnType == "V" && it.parameters() == listOf("I") }
    }
    if (!named) refuse("no interface $MAIN_ACTIVITY implements names ${shown.describe()}(I)V")
    val laidOut = activity.methods.singleOrNull {
        it.name == call.name && it.returnType == "V" && it.parameters() == listOf("I", "I")
    } ?: refuse("$MAIN_ACTIVITY has no ${call.name}(II)V")
    for (method in listOf(shown, laidOut)) {
        if (0 in method.jumpTargets()) refuse("something jumps to the start of ${method.describe()}")
        // move-result names its register in eight bits.
        if (method.parameterRegisterNumber(0) > 255) refuse("${method.describe()} keeps its visibility past v255")
    }
    return LoneTabBarHooks(shown, laidOut)
}

/** Each method hands the visibility it was given to [BAR_VISIBILITY] first, and goes on with the answer. */
internal fun hideLoneTabBar(hooks: LoneTabBarHooks) {
    for (method in listOf(hooks.shown, hooks.laidOut)) {
        val register = method.parameterRegisterNumber(0)
        mutableClassDefBy(method.definingClass).methods.single {
            it.name == method.name && it.returnType == method.returnType && it.parameters() == method.parameters()
        }.addInstructions(
            0,
            """
                invoke-static/range { v$register .. v$register }, $BAR_VISIBILITY
                move-result v$register
            """,
        )
    }
}

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

private fun Method.parameters(): List<String> = parameterTypes.map(CharSequence::toString)

private fun Method.describe(): String = "$definingClass->$name"

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()
