/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.seekbar

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.media.taptoplay.REELS_PLAYER_PAUSE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.settings.EXTENSION_ROOT
import app.morphe.util.findMutableMethodOf
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/**
 * Asked by the Reels controller's seek right before it hands the player the new position, and yes clears the position
 * the seek just kept on the reel for the next resume (#938).
 */
internal const val FORGET_SEEK_TARGET = "$REEL_SEEK_BAR->forgetSeekTarget()Z"

private const val SEEK_TARGET = "Keep a seek bar on Reels: the seek's start position"

/**
 * The Reels controller's seek (ClipsVideoPlayerController, on 457's 386314341 `LX/0ASt;->A1v(IZZ)Z`), which the
 * scrubber's drag and its release, the double tap's two second skips and the transport controls all go through. It
 * keeps the position in the reel item's one-shot start field ([target], `_customStartTimeMs`, `LX/075A;->A00:I`) and
 * then hands it to the player at [seekAt] (`LX/06n0;->A0W(IZZ)V`). Only the controller's maybeResumePlayer reads that
 * field back and clears it, and it returns early in many cases before getting that far, so the position stayed behind
 * and the next pause and play, or a long press let go, seeked back to it.
 *
 * @property current the controller's getter of the reel list
 * @property item that list's getter of the reel on screen, whose [target] the seek writes ([itemInterface]: called
 *           through its interface)
 * @property scratch two locals of v15 or below nothing reads after [seekAt], for the hook
 */
internal data class SeekTargetSite(
    val method: Method,
    val seekAt: Int,
    val target: FieldReference,
    val current: MethodReference,
    val item: MethodReference,
    val itemInterface: Boolean,
    val scratch: List<Int>,
)

/**
 * The controller is the one class loading [REELS_PLAYER_PAUSE], and its seek is its one instance `(IZZ)Z` method that
 * writes its position to an int field of an object it got from `this.<getter>().<getter>()`, then makes one
 * `(IZZ)V` call with the position and its two flags as they came. Nothing changes here.
 */
internal fun BytecodePatchContext.findSeekTargetSite(): SeekTargetSite {
    val controllers = classesLoadingString(REELS_PLAYER_PAUSE)
        .filter { classDef -> !classDef.type.startsWith(EXTENSION_ROOT) && classDef.methods.any { loadsString(it, REELS_PLAYER_PAUSE) } }
    val controller = controllers.singleOrNull()
        ?: refuseSeekTarget("expected one class loading \"$REELS_PLAYER_PAUSE\", the Reels controller, found ${controllers.size}")
    val seeks = controller.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.implementation != null && method.returnType == "Z" &&
            method.parameterTypes.map(CharSequence::toString) == listOf("I", "Z", "Z")
    }.mapNotNull { seekShape(it.readOnly(), controller.type) }
    val seek = seeks.singleOrNull()
        ?: refuseSeekTarget(
            "expected one instance (IZZ)Z method of the Reels controller ${controller.type} keeping its position on the " +
                "reel and handing it to the player, found ${seeks.size}",
        )

    if (seek.seekAt in seek.method.jumpTargets()) {
        refuseSeekTarget("${seek.method.text()} jumps to its player seek at instruction ${seek.seekAt}")
    }
    seek.method.requireThisIntact(SEEK_TARGET, listOf(seek.seekAt))
    return seek.copy(scratch = seek.method.freeLocalsAt(SEEK_TARGET, seek.seekAt, 2))
}

/**
 * Asks [FORGET_SEEK_TARGET] in front of the player seek and, on yes, gets the reel again the way the seek did and
 * puts 0, the field's "none", in its start position. No, or no reel, goes on to the seek as it was.
 */
internal fun BytecodePatchContext.applySeekTarget(site: SeekTargetSite) {
    val method = mutableClassDefBy(site.method.definingClass).findMutableMethodOf(site.method)
    val seek = method.getInstruction(site.seekAt)
    if (seek.methodReference()?.let { it.parameterTypes.map(CharSequence::toString) } != listOf("I", "Z", "Z")) {
        refuseSeekTarget("${site.method.text()} no longer has its player seek at instruction ${site.seekAt}")
    }
    val (flag, cleared) = site.scratch
    val self = method.localRegisterCount()
    val itemCall = if (site.itemInterface) "invoke-interface" else "invoke-virtual"
    method.addInstructionsWithLabels(
        site.seekAt,
        """
            invoke-static { }, $FORGET_SEEK_TARGET
            move-result v$flag
            if-eqz v$flag, :seek
            invoke-virtual/range { v$self .. v$self }, ${site.current.text()}
            move-result-object v$flag
            $itemCall { v$flag }, ${site.item.text()}
            move-result-object v$flag
            if-eqz v$flag, :seek
            const/4 v$cleared, 0x0
            iput v$cleared, v$flag, ${site.target.text()}
        """,
        ExternalLabel("seek", seek),
    )
}

/** The seek's site in [method] when it has the seek's shape, with no scratch registers yet; null otherwise. */
private fun seekShape(method: Method, controller: String): SeekTargetSite? {
    val code = method.implementation?.instructions?.toList() ?: return null
    val position = method.parameterRegisterNumber(0)
    val flags = listOf(method.parameterRegisterNumber(1), method.parameterRegisterNumber(2))
    val store = code.indices.filter { at ->
        val instruction = code[at]
        instruction.opcode == Opcode.IPUT && (instruction as TwoRegisterInstruction).registerA == position &&
            instruction.fieldReference()?.type == "I"
    }.singleOrNull() ?: return null
    val target = code[store].fieldReference()!!
    val seekAt = (store + 1 until code.size).filter { at ->
        val call = code[at]
        val reference = call.methodReference()
        (call.opcode == Opcode.INVOKE_VIRTUAL || call.opcode == Opcode.INVOKE_VIRTUAL_RANGE) && reference != null &&
            reference.returnType == "V" && reference.parameterTypes.map(CharSequence::toString) == listOf("I", "Z", "Z") &&
            call.arguments().drop(1) == listOf(position) + flags
    }.singleOrNull() ?: return null

    // The reel: the result of a getter with no arguments, called on the result of the controller's own getter on this.
    val itemAt = code.resultAt((code[store] as TwoRegisterInstruction).registerB, store) ?: return null
    val itemCall = code[itemAt - 1]
    val item = itemCall.methodReference() ?: return null
    if ((itemCall.opcode != Opcode.INVOKE_INTERFACE && itemCall.opcode != Opcode.INVOKE_VIRTUAL) ||
        item.parameterTypes.isNotEmpty() || item.returnType != target.definingClass
    ) {
        return null
    }
    val currentAt = code.resultAt(itemCall.arguments().single(), itemAt - 1) ?: return null
    val currentCall = code[currentAt - 1]
    val current = currentCall.methodReference() ?: return null
    if ((currentCall.opcode != Opcode.INVOKE_VIRTUAL && currentCall.opcode != Opcode.INVOKE_VIRTUAL_RANGE) ||
        currentCall.arguments() != listOf(method.localRegisterCount()) || current.definingClass != controller ||
        current.parameterTypes.isNotEmpty() || current.returnType != item.definingClass
    ) {
        return null
    }
    return SeekTargetSite(method, seekAt, target, current, item, itemCall.opcode == Opcode.INVOKE_INTERFACE, emptyList())
}

/** The index of the move-result-object that last wrote [register] before [before], right after a call; null otherwise. */
private fun List<Instruction>.resultAt(register: Int, before: Int): Int? {
    val at = (before - 1 downTo 1).firstOrNull { index ->
        val instruction = this[index]
        val destination = (instruction as? OneRegisterInstruction)?.registerA
        instruction.opcode.setsRegister() && destination != null &&
            (destination == register || (instruction.opcode.setsWideRegister() && destination + 1 == register))
    } ?: return null
    return at.takeIf { this[it].opcode == Opcode.MOVE_RESULT_OBJECT && this[it - 1] is ReferenceInstruction }
}

private fun refuseSeekTarget(detail: String): Nothing = throw PatchException("$SEEK_TARGET: $detail")

private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.fieldReference(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun Instruction.arguments(): List<Int> = when (this) {
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}

private fun MethodReference.text(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun FieldReference.text(): String = "$definingClass->$name:$type"

private fun Method.text(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"
