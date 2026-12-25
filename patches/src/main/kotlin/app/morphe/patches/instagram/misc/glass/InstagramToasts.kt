/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.glass

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCallingInto
import app.morphe.patches.instagram.misc.settings.EXTENSION_ROOT
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction

internal const val BAR_TOAST = "$EXTENSION_PACKAGE/misc/BarToast;"
internal const val TOAST = "Landroid/widget/Toast;"
internal const val MAKE_TEXT = "$TOAST->makeText(Landroid/content/Context;Ljava/lang/CharSequence;I)$TOAST"
internal const val MAKE_TEXT_ID = "$TOAST->makeText(Landroid/content/Context;II)$TOAST"
internal const val SHOW_TOAST = "$TOAST->show()V"
internal const val CANCEL_TOAST = "$TOAST->cancel()V"

/**
 * Each of Instagram's toast calls and the extension's stand-in for it. A stand-in takes the same
 * registers, the toast first for show and cancel, so each call is swapped in place.
 */
internal val TOAST_STAND_INS = mapOf(
    MAKE_TEXT to "$BAR_TOAST->makeText(Landroid/content/Context;Ljava/lang/CharSequence;I)$TOAST",
    MAKE_TEXT_ID to "$BAR_TOAST->makeText(Landroid/content/Context;II)$TOAST",
    SHOW_TOAST to "$BAR_TOAST->offer($TOAST)V",
    CANCEL_TOAST to "$BAR_TOAST->cancel($TOAST)V",
)

private val STATIC_CALLS = setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)
private val VIRTUAL_CALLS = setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE)

/**
 * Whether this is one of the toast calls [TOAST_STAND_INS] swaps: makeText called statically, show
 * and cancel called on a toast. A toast class's own super.show() stays, or it would call itself.
 */
internal fun Instruction.isToastCall(): Boolean {
    val called = (this as? ReferenceInstruction)?.reference?.toString() ?: return false
    if (called !in TOAST_STAND_INS) return false
    return if (called == MAKE_TEXT || called == MAKE_TEXT_ID) opcode in STATIC_CALLS else opcode in VIRTUAL_CALLS
}

/** The indexes of this method's toast calls. */
internal fun Method.toastCalls(): List<Int> =
    implementation?.instructions?.withIndex()?.filter { (_, instruction) -> instruction.isToastCall() }?.map { it.index }.orEmpty()

/**
 * Instagram's own toasts, for `Instagram's messages too` under Toasts above the tab bar (#1084).
 * Instagram has no one place that shows a toast: 460 makes them in 55 methods and shows them from
 * over a hundred places. So every Toast.makeText call outside the extension goes to BarToast's,
 * which keeps the words the toast is made with, and every show() and cancel() on a toast goes to
 * BarToast's stand-ins, which show the words above the tab bar in its look while the switch is on
 * and make the real call otherwise. Each swap keeps the call's registers and its size, so nothing
 * moves. Run once every patch has made its changes, so a toast call another patch hands elsewhere
 * (Hide the 2x popup's speed lock messages) is left with it. Every stand-in is worked out before the
 * first call is swapped, so a call in a form it can't swap fails the patch with nothing changed.
 * Returns how many calls were swapped.
 */
internal fun BytecodePatchContext.routeInstagramToasts(): Int {
    fun refuse(why: String): Nothing = throw PatchException("Glass tab bar: $why")
    val swaps = classesCallingInto(TOAST).filterNot { it.type.startsWith(EXTENSION_ROOT) }.flatMap { owner ->
        mutableClassDefBy(owner.type).methods.mapNotNull { method ->
            val calls = method.toastCalls()
            if (calls.isEmpty()) return@mapNotNull null
            val code = method.implementation!!.instructions.toList()
            method to calls.map { at -> at to (standInFor(code[at]) ?: refuse("${method.definingClass}->${method.name} calls a toast in a form it can't swap")) }
        }
    }
    if (swaps.none { (_, calls) -> calls.any { (_, smali) -> smali.endsWith(TOAST_STAND_INS.getValue(SHOW_TOAST)) } }) {
        refuse("found no Toast.show call to hand to $BAR_TOAST")
    }
    var swapped = 0
    for ((method, calls) in swaps) {
        for ((at, smali) in calls) {
            method.replaceInstruction(at, smali)
            swapped++
        }
    }
    return swapped
}

/** The stand-in call for the toast [call], on the same registers, or null for a form it has none for. */
private fun standInFor(call: Instruction): String? {
    val standIn = TOAST_STAND_INS.getValue((call as ReferenceInstruction).reference.toString())
    return when (call) {
        is FiveRegisterInstruction -> listOf(call.registerC, call.registerD, call.registerE).take(call.registerCount)
            .joinToString(prefix = "invoke-static { ", postfix = " }, $standIn") { "v$it" }
        is RegisterRangeInstruction ->
            "invoke-static/range { v${call.startRegister} .. v${call.startRegister + call.registerCount - 1} }, $standIn"
        else -> null
    }
}
