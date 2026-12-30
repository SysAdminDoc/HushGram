/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.calls

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patches.instagram.feed.confirm.publicStatic
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.handleTargets
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val VOICE_CHANGER_PATCH = "Voice changer in calls"

internal const val VOICE_CHANGER_CLASS = "$EXTENSION_PACKAGE/direct/VoiceChanger;"
internal const val VOICE_RECORDED_HOOK =
    "$VOICE_CHANGER_CLASS->recorded(Ljava/lang/Object;Landroid/media/AudioRecord;Ljava/nio/ByteBuffer;I)V"

/** The read a call's recording thread fills its buffer with. */
internal const val AUDIO_RECORD_READ = "Landroid/media/AudioRecord;->read(Ljava/nio/ByteBuffer;I)I"

/** A recording thread of a call: WebRTC's Java recorders, whose names Instagram keeps. */
internal class VoiceRecorder(val label: String, val thread: String)

internal val VOICE_RECORDERS = listOf(
    VoiceRecorder("webrtc audio recorder", "Lorg/webrtc/audio/WebRtcAudioRecord\$AudioRecordThread;"),
    VoiceRecorder("webrtc voiceengine recorder", "Lorg/webrtc/voiceengine/WebRtcAudioRecord\$AudioRecordThread;"),
)

/**
 * Changes how your voice sounds to the other person on a call: deeper, higher or a robot (#733).
 * Included in the default selection with its switch off.
 */
@Suppress("unused")
val voiceChangerPatch = patch(
    name = "Voice changer in calls",
    description = "Changes how your voice sounds to the other person on an audio or video call: deeper, " +
        "higher or a robot. Starts off. Turn it on in HushGram settings > Messages.",
    default = true,
) {
    category("Messages")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("voiceChanger")
        classDefByOrNull(VOICE_CHANGER_CLASS)?.publicStatic(VOICE_RECORDED_HOOK)
            ?: throw PatchException("$VOICE_CHANGER_PATCH: the extension has no public static $VOICE_RECORDED_HOOK")
        handleTargets(VOICE_CHANGER_PATCH, "call recording threads", VOICE_RECORDERS, label = { it.label }) { recorder ->
            when (val found = findRecorderRead(recorder.thread)) {
                is RecorderRead -> {
                    hookRecorderRead(found)
                    null
                }
                else -> found as String
            }
        }
        enableStatus("voiceChanger")
    }
}

/** Where a recording thread's run() reads its buffer, and the registers the hook passes on. */
internal class RecorderRead(
    val thread: String,
    /** The instruction right after the read's move-result, where the hook goes in. */
    val at: Int,
    val self: Int,
    val record: Int,
    val buffer: Int,
    val bytes: Int,
)

/**
 * Finds the one AudioRecord.read(ByteBuffer, int) in [thread]'s run() and the int it answers, or says
 * why it can't: no such class or run(), not exactly one read, a read whose answer isn't moved out
 * right after, a register the four-register call can't name, an answer written over the recorder or
 * the buffer, `this` lost before the hook, a jump onto the hook's place, or a hook already in.
 */
internal fun findRecorderRead(thread: String): Any {
    val owner: ClassDef = classDefByOrNull(thread) ?: return "this build has no $thread"
    val run: Method = owner.methods.singleOrNull {
        it.name == "run" && it.parameterTypes.isEmpty() && it.returnType == "V" && it.implementation != null &&
            !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: return "$thread has no run()"
    val code = run.voiceCode()
    if (code.any { it.voiceCalls()?.startsWith(VOICE_CHANGER_CLASS) == true }) return "$thread's run() already calls $VOICE_CHANGER_CLASS"
    val reads = code.indices.filter { code[it].opcode == Opcode.INVOKE_VIRTUAL && code[it].voiceCalls() == AUDIO_RECORD_READ }
    val read = reads.singleOrNull() ?: return "expected $thread's run() to read its AudioRecord once, found ${reads.size}"
    val move = code.getOrNull(read + 1)
    if (move?.opcode != Opcode.MOVE_RESULT) return "$thread's run() doesn't keep what its AudioRecord read answers"
    val invoke = code[read] as FiveRegisterInstruction
    val bytes = (move as OneRegisterInstruction).registerA
    val record = invoke.registerC
    val buffer = invoke.registerD
    if (bytes == record || bytes == buffer) return "$thread's run() keeps the read's count over its recorder or buffer"
    val self = run.implementation!!.registerCount - 1
    val registers = listOf(self, record, buffer, bytes)
    if (registers.any { it > 15 }) return "$thread's run() holds the hook's values past v15 ($registers)"
    val at = read + 2
    if (at >= code.size) return "$thread's run() ends at its read"
    if (at in run.voiceReadOnly().jumpTargets()) return "something in $thread's run() jumps right after its read"
    try {
        run.voiceReadOnly().requireThisIntact(VOICE_CHANGER_PATCH, listOf(at))
    } catch (lost: PatchException) {
        return lost.message ?: "$thread's run() writes over this before its read"
    }
    return RecorderRead(thread, at, self, record, buffer, bytes)
}

/** Hands the recording thread, its AudioRecord, its buffer and the count read to the extension. */
internal fun hookRecorderRead(found: RecorderRead) {
    val run = mutableClassDefBy(found.thread).methods.single {
        it.name == "run" && it.parameterTypes.isEmpty() && it.returnType == "V"
    }
    run.addInstructions(
        found.at,
        "invoke-static { v${found.self}, v${found.record}, v${found.buffer}, v${found.bytes} }, $VOICE_RECORDED_HOOK",
    )
}

private fun Method.voiceReadOnly(): Method = readOnly()

private fun Method.voiceCode(): List<Instruction> = readOnly().implementation?.instructions?.toList() ?: emptyList()

private fun Instruction.voiceCalls(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)
    ?.let { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
