/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.calls

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.download.reel.rewriteStub
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference

internal const val VOICE_CONFIRM = "$EXTENSION_PACKAGE/direct/VoiceConfirm;"
internal const val SEND_VOICE = "$VOICE_CONFIRM->send(Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val SEND_NOW_STUB = "sendNow"
internal const val VOICE_RECORDING = "$VOICE_CONFIRM->recording(Ljava/lang/Object;)V"
internal const val RECORDING_PATH_STUB = "recordingPath"

/** What the chat's voice recorder delegate names a finished voice message's send with, a log tag every build keeps. */
internal const val VOICE_SEND_TAG = "DirectThreadFragment.sendVoiceMessage"

internal const val FUNCTION0 = "Lkotlin/jvm/functions/Function0;"
private const val VOICE_OBJECT = "Ljava/lang/Object;"
private const val VOICE_STRING = "Ljava/lang/String;"

private fun refuseVoice(why: String): Nothing = throw PatchException("$CALL_PATCH: $why")

/**
 * The voice message send, where in it the send is handed to the chat's host, that call, the extension's stub,
 * and the recording's path field with the extension's stub for it, null where Cancel can't delete the file.
 */
internal class VoiceSendTargets(
    val send: MutableMethod,
    val at: Int,
    val handOff: MethodReference,
    val sendNow: MutableMethod,
    val path: FieldReference? = null,
    val pathStub: MutableMethod? = null,
)

/**
 * Finds the chat's voice message send before anything changes: the one instance method taking a
 * recording and a String that loads [VOICE_SEND_TAG] (03Xr.HFa on 460 arm64), and in it the one
 * interface call handing a [FUNCTION0] to the chat's host, which is the send itself (0Jgx.Al3 there).
 * Everything else the method does, putting the message bar back among it, stays as it is. Fails when
 * there isn't exactly one of each, or the call has other registers than the host and the task.
 */
internal fun BytecodePatchContext.findVoiceSend(): VoiceSendTargets {
    val sends = classesLoadingString(VOICE_SEND_TAG).flatMap { holder ->
        holder.methods.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                method.parameterTypes.size == 2 && method.parameterTypes[0].startsWith("L") &&
                method.parameterTypes[1].toString() == VOICE_STRING && loadsString(method, VOICE_SEND_TAG)
        }.map { holder.type to it }
    }
    val (holder, found) = sends.singleOrNull()
        ?: refuseVoice("expected one voice message send loading \"$VOICE_SEND_TAG\", found ${sends.size}")
    val send = mutableClassDefBy(holder).methods.single {
        it.name == found.name && it.parameterTypes.map(CharSequence::toString) == found.parameterTypes.map(CharSequence::toString)
    }
    val code = send.implementation!!.instructions.toList()
    val handOffs = code.indices.filter { at ->
        val call = (code[at] as? ReferenceInstruction)?.reference as? MethodReference
        code[at].opcode == Opcode.INVOKE_INTERFACE && call != null && call.returnType == "V" &&
            call.parameterTypes.map(CharSequence::toString) == listOf(FUNCTION0)
    }
    val at = handOffs.singleOrNull()
        ?: refuseVoice("expected one hand-off of a $FUNCTION0 in $holder->${send.name}, found ${handOffs.size}")
    if ((code[at] as FiveRegisterInstruction).registerCount != 2) refuseVoice("the hand-off in $holder->${send.name} isn't a host and a task")

    val extension = mutableClassDefBy(VOICE_CONFIRM)
    if (extension.methods.none {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == SEND_VOICE &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        }
    ) refuseVoice("the extension has no public static $SEND_VOICE")
    val sendNow = extension.methods.singleOrNull {
        it.name == SEND_NOW_STUB && it.returnType == "V" && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(CharSequence::toString) == listOf(VOICE_OBJECT, VOICE_OBJECT)
    } ?: refuseVoice("$VOICE_CONFIRM has no static void $SEND_NOW_STUB($VOICE_OBJECT$VOICE_OBJECT)")
    val pathStub = extension.methods.singleOrNull {
        it.name == RECORDING_PATH_STUB && it.returnType == VOICE_STRING && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(CharSequence::toString) == listOf(VOICE_OBJECT)
    }
    val path = if (pathStub != null && 0 !in send.jumpTargets()) recordingPathField(send.parameterTypes[0].toString()) else null
    if (path == null) patchLog.warning("$CALL_PATCH: the voice recording's file isn't found, so Cancel leaves it in the app's storage.")
    return VoiceSendTargets(send, at, (code[at] as ReferenceInstruction).reference as MethodReference, sendNow, path, pathStub.takeIf { path != null })
}

/**
 * The recording's file path (#1185's sibling ask): the one String field of [recording] its constructors write from a
 * local, the path its namer made (0Bdk.A01 on 460 arm64, an absolute audio_<time>_voice_message.mp4), where its other
 * Strings come straight from parameters. Null when there isn't exactly one, or the extension can't read it.
 */
internal fun BytecodePatchContext.recordingPathField(recording: String): FieldReference? {
    val holder = classDefByOrNull(recording) ?: return null
    val written = holder.methods.filter { it.name == "<init>" }.flatMap { init ->
        val code = init.implementation?.instructions?.toList().orEmpty()
        val registers = init.implementation?.registerCount ?: 0
        val parameters = init.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 } + 1
        code.filter { it.opcode == Opcode.IPUT_OBJECT }.mapNotNull { put ->
            val field = (put as ReferenceInstruction).reference as FieldReference
            val from = (put as TwoRegisterInstruction).registerA
            field.takeIf { it.definingClass == recording && it.type == VOICE_STRING && from < registers - parameters }
        }
    }.distinctBy { it.name }
    val field = written.singleOrNull() ?: return null
    val declared = holder.fields.singleOrNull { it.name == field.name } ?: return null
    if (!AccessFlags.PUBLIC.isSet(holder.accessFlags) || !AccessFlags.PUBLIC.isSet(declared.accessFlags)) return null
    return ImmutableFieldReference.of(field)
}

/**
 * Fills the stub with Instagram's own hand-off, then puts the extension's [SEND_VOICE] in its place,
 * on the same two registers, so with the switch on the send waits for a question.
 */
internal fun BytecodePatchContext.askBeforeVoice(found: VoiceSendTargets = findVoiceSend()) {
    found.sendNow.addInstructions(
        0,
        """
            check-cast p0, ${found.handOff.definingClass}
            check-cast p1, $FUNCTION0
            invoke-interface { p0, p1 }, ${found.handOff}
            return-void
        """,
    )
    val call = found.send.implementation!!.instructions.elementAt(found.at) as FiveRegisterInstruction
    found.send.replaceInstruction(found.at, "invoke-static { v${call.registerC}, v${call.registerD} }, $SEND_VOICE")
    // Cancel deletes the dropped recording's file: the send hands the extension its recording first thing.
    if (found.path != null && found.pathStub != null) {
        found.send.addInstructions(0, "invoke-static/range { p1 .. p1 }, $VOICE_RECORDING")
        rewriteStub(
            mutableClassDefBy(VOICE_CONFIRM), found.pathStub, 1,
            """
                check-cast p0, ${found.path.definingClass}
                iget-object v0, p0, ${found.path}
                return-object v0
            """,
        )
    }
}
