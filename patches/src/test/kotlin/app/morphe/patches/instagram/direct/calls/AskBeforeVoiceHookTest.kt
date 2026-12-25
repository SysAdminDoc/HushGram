/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.calls

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.feed.FeedItemStandIns.instructions
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Ask before sending a voice message, a switch of Ask before a call: in each build the chat's voice
 * message send hands its task to the extension in place of the chat's host, on the same registers,
 * and the stub hands it on to that host.
 */
class AskBeforeVoiceHookTest {
    @Test
    fun theHookAndStubAreInTheExtension() {
        val declared = ExtensionDex.classDef(VOICE_CONFIRM).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (method in listOf(SEND_VOICE.substringAfter("->"), "$SEND_NOW_STUB(Ljava/lang/Object;Ljava/lang/Object;)V",
            VOICE_RECORDING.substringAfter("->"), "$RECORDING_PATH_STUB(Ljava/lang/Object;)Ljava/lang/String;")) {
            assertTrue("$method is not in the extension: $declared", method in declared)
        }
    }

    @Test
    fun eachDeclaredBuildAsksBeforeAVoiceMessage() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    @Test
    fun eachOtherBuildAsksBeforeAVoiceMessageToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, label: String) {
        val kept = FixtureDex.classesHolding(bundle, VOICE_SEND_TAG).map { ImmutableClassDef.of(it) }
        // The recordings the sends take, for the file Cancel deletes.
        val recordings = kept.flatMap { it.methods }.filter { it.parameterTypes.size == 2 && it.parameterTypes[1].toString() == "Ljava/lang/String;" }
            .map { it.parameterTypes[0].toString() }.toSet()
        val context = PatchContexts.of(kept.distinctBy { it.type } + FixtureDex.classes(bundle, recordings).values + ExtensionDex.classDef(VOICE_CONFIRM))

        val found = context.findVoiceSend()
        val before = found.send.instructions()
        val was = before[found.at] as FiveRegisterInstruction
        context.askBeforeVoice(found)

        val send = context.mutableClassDefBy(found.send.definingClass).methods.single {
            it.name == found.send.name && it.parameterTypes.map(CharSequence::toString) == found.send.parameterTypes.map(CharSequence::toString)
        }
        val code = send.instructions()
        val what = "$label ${send.definingClass}->${send.name}"
        assertEquals("$what: one instruction for one, and the recording's hand-over", before.size + 1, code.size)
        assertEquals("$what: the recording goes first", Opcode.INVOKE_STATIC_RANGE, code[0].opcode)
        assertEquals(what, VOICE_RECORDING, (code[0] as ReferenceInstruction).reference.toString())
        assertEquals("$what: the recording is p1", send.implementation!!.registerCount - 2,
            (code[0] as com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction).startRegister)
        val hook = code[found.at + 1]
        assertEquals("$what: the hook", Opcode.INVOKE_STATIC, hook.opcode)
        assertEquals("$what: the hook", SEND_VOICE, (hook as ReferenceInstruction).reference.toString())
        assertEquals("$what: the host", was.registerC, (hook as FiveRegisterInstruction).registerC)
        assertEquals("$what: the task", was.registerD, hook.registerD)
        assertEquals("$what: hooks", 1, code.count { (it as? ReferenceInstruction)?.reference?.toString() == SEND_VOICE })
        assertTrue("$what: the host's hand-off is still there",
            code.none { (it as? ReferenceInstruction)?.reference?.toString() == found.handOff.toString() })

        val stub = context.mutableClassDefBy(VOICE_CONFIRM).methods.single { it.name == SEND_NOW_STUB }.instructions()
        assertEquals("$label: the stub hands on to the host", found.handOff.toString(),
            stub.first { it.opcode == Opcode.INVOKE_INTERFACE }.let { (it as ReferenceInstruction).reference.toString() })
        val path = context.mutableClassDefBy(VOICE_CONFIRM).methods.single { it.name == RECORDING_PATH_STUB }.instructions()
        val read = path.single { it.opcode == Opcode.IGET_OBJECT }
        assertEquals("$label: the stub reads the recording's path", found.path.toString(), (read as ReferenceInstruction).reference.toString())
        assertEquals("$label: a String", "Ljava/lang/String;", found.path!!.type)
        assertEquals("$label: of the recording the send takes", found.send.parameterTypes[0].toString(), found.path.definingClass)
    }
}
