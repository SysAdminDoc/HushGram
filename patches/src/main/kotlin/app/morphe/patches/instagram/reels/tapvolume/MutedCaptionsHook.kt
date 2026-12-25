/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tapvolume

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoading
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val MUTED_CAPTIONS = "$EXTENSION_PACKAGE/reels/MutedCaptions;"
internal const val CAPTIONS_ON = "$MUTED_CAPTIONS->captionsOn()Z"

/** Instagram's Captions switch, show_video_captions, as its per-user settings number it (off to start). */
internal const val SHOW_VIDEO_CAPTIONS = 0x15136812

private const val MUTED_CAPTIONS_PATCH = "Control taps and volume on Reels"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"

/**
 * The read of Instagram's Captions switch (#1185): the static (UserSession)Z method that loads
 * [SHOW_VIDEO_CAPTIONS] and asks the per-user settings for it as a Boolean (LX/05vR;->A02 on 386614099),
 * which every place deciding whether a video's captions show calls. The settings' writer and its
 * listener load the number too, in other shapes. Null with a warning when there isn't exactly one, it
 * has no local to borrow, or something jumps to its start: the rest of the patch still goes in, and
 * captions keep Instagram's switch.
 */
internal fun BytecodePatchContext.findCaptionsRead(): Method? {
    val found = classesLoading(SHOW_VIDEO_CAPTIONS.toLong()).flatMap { it.methods }.filter { it.readsCaptionsSwitch() }
    val method = found.singleOrNull()
    val refusal = when {
        method == null -> "expected one static (UserSession)Z read of the Captions setting ${SHOW_VIDEO_CAPTIONS.toString(16)}, found ${found.size}"
        method.localRegisterCount() < 1 -> "${method.definingClass}->${method.name} has no local for the answer"
        0 in method.jumpTargets() -> "something in ${method.definingClass}->${method.name} jumps to its start"
        else -> null
    }
    if (refusal != null) {
        patchLog.warning("$MUTED_CAPTIONS_PATCH: $refusal. Captions keep Instagram's own switch in this build.")
        return null
    }
    return method
}

/** Whether this is the static (UserSession)Z method loading [SHOW_VIDEO_CAPTIONS] and asking for it as a Boolean by number. */
internal fun Method.readsCaptionsSwitch(): Boolean {
    if (!AccessFlags.STATIC.isSet(accessFlags) || returnType != "Z" || parameterTypes.map(Any::toString) != listOf(USER_SESSION)) return false
    val code = implementation?.instructions?.toList() ?: return false
    val at = code.indexOfFirst { it.opcode == Opcode.CONST && (it as NarrowLiteralInstruction).narrowLiteral == SHOW_VIDEO_CAPTIONS }
    if (at < 0) return false
    val asked = code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.INVOKE_INTERFACE }
        ?.let { (it as ReferenceInstruction).reference as MethodReference } ?: return false
    return asked.parameterTypes.map(Any::toString) == listOf("I") && asked.returnType == "Ljava/lang/Boolean;"
}

/**
 * Asks the extension first thing in the Captions read whether captions show because the sound is off;
 * a yes returns true there, a no goes on to Instagram's own read.
 */
internal fun BytecodePatchContext.applyMutedCaptions(read: Method) {
    val method = mutableClassDefBy(read.definingClass).methods.single {
        it.name == read.name && it.returnType == "Z" && it.parameterTypes.map(Any::toString) == listOf(USER_SESSION) &&
            AccessFlags.STATIC.isSet(it.accessFlags)
    }
    method.addInstructionsWithLabels(
        0,
        """
            invoke-static { }, $CAPTIONS_ON
            move-result v0
            if-eqz v0, :read
            const/4 v0, 0x1
            return v0
        """,
        ExternalLabel("read", method.getInstruction(0)),
    )
}
