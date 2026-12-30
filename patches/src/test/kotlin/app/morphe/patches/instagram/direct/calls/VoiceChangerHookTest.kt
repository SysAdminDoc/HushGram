/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.calls

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A switch's or fill-array-data's offset names its table, not a place anything jumps to. */
private val VOICE_TABLES = setOf(Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH, Opcode.FILL_ARRAY_DATA)

/** Voice changer in calls (#733): the hook after each of WebRTC's recording threads reads its microphone. */
class VoiceChangerHookTest {
    /**
     * On every build both recording threads' run() hand `this`, the AudioRecord, the buffer and the
     * count read to the hook right after the read's move-result, nothing jumps onto the hook, and the
     * rest of run() is Instagram's. The status goes on with it. The contract rule's selection (the
     * instance ()V reading the thread's keepAlive and calling AudioRecord.read) picks run() alone.
     */
    @Test
    fun eachBuildHooksBothRecordersRightAfterTheirRead() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        val threads = VOICE_RECORDERS.map { it.thread }.toSet()
        for (bundle in bundles) {
            val name = bundle.parentFile.name + "/" + bundle.name
            val classes = FixtureDex.classes(bundle, threads)
            assertEquals("$name: both recording threads", threads, classes.keys)
            val context = PatchContexts.of(classes.values + ExtensionDex.classDef(SETTINGS_STATUS) + ExtensionDex.classDef(VOICE_CHANGER_CLASS))
            val stock = threads.associateWith { thread -> context.run(thread) }
            val stockLandings = stock.mapValues { (_, run) -> branchLandings(run.code()) }
            val stockCode = stock.mapValues { (_, run) -> run.code() }

            for (thread in threads) {
                val picked = classes.getValue(thread).methods.filter { method ->
                    !AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.isEmpty() && method.returnType == "V" &&
                        method.code().any { it.field() == "$thread->keepAlive:Z" } &&
                        method.code().any { (it as? ReferenceInstruction)?.reference?.toString() == AUDIO_RECORD_READ }
                }.map { it.name }
                assertEquals("$name: the contract rule picks run() alone in $thread", listOf("run"), picked)
            }

            voiceChangerPatch.execute(context)
            assertEquals("$name: the status is on", 1,
                (context.classDefBy(SETTINGS_STATUS).methods.first { it.name == "voiceChanger" }.code().first() as NarrowLiteralInstruction).narrowLiteral)

            for (thread in threads) {
                val run = context.mutableClassDefBy(thread).methods.single { it.name == "run" && it.parameterTypes.isEmpty() }
                val code = run.code()
                val hooks = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == VOICE_RECORDED_HOOK }
                assertEquals("$name: one hook in $thread", 1, hooks.size)
                val hook = hooks.single()
                val read = code[hook - 2]
                assertEquals("$name: right after the read in $thread", AUDIO_RECORD_READ, (read as ReferenceInstruction).reference.toString())
                assertEquals("$name: and its move-result", Opcode.MOVE_RESULT, code[hook - 1].opcode)
                val call = code[hook] as FiveRegisterInstruction
                val reader = read as FiveRegisterInstruction
                assertEquals("$name: this, the recorder, the buffer and the count in $thread",
                    listOf(4, run.implementation!!.registerCount - 1, reader.registerC, reader.registerD, (code[hook - 1] as OneRegisterInstruction).registerA),
                    listOf(call.registerCount, call.registerC, call.registerD, call.registerE, call.registerF))
                val landings = code.filter { it.opcode !in VOICE_TABLES }
                    .mapNotNull { (it as? BuilderOffsetInstruction)?.target?.location?.index }.toSet()
                assertTrue("$name: nothing jumps onto the hook in $thread: $landings", hook !in landings)
                assertEquals("$name: every jump lands where it did in $thread",
                    stockLandings.getValue(thread).map { if (it >= hook) it + 1 else it }.toSet(), landings)
                fun kinds(list: List<Instruction>) = list.map { it.opcode.kind() }.filter { it != Opcode.NOP }
                assertEquals("$name: the rest of $thread's run() is Instagram's",
                    kinds(stockCode.getValue(thread)), kinds(code.filterIndexed { at, _ -> at != hook }))
            }
        }
        assertEquals("every build is read", Fixtures.BUILDS, bundles.size)
    }

    /** A build with neither recording thread stops the patch, naming both, and leaves the status off. */
    @Test
    fun noRecorderStopsThePatch() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS), ExtensionDex.classDef(VOICE_CHANGER_CLASS)))
        try {
            voiceChangerPatch.execute(context)
            fail("a build with no recording thread applied")
        } catch (refused: PatchException) {
            val message = refused.message.orEmpty()
            VOICE_RECORDERS.forEach { assertTrue("names ${it.thread}: $message", it.thread in message) }
        }
        val status = context.classDefBy(SETTINGS_STATUS).methods.first { it.name == "voiceChanger" }.code()
        assertEquals("the status stays off", 0, (status.first() as NarrowLiteralInstruction).narrowLiteral)
    }

    /** The hook the patch writes is in the extension the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(VOICE_CHANGER_CLASS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$VOICE_RECORDED_HOOK is not in the extension: $declared", VOICE_RECORDED_HOOK.substringAfter("->") in declared)
    }

    /** The indices stock [code]'s branches and gotos land on, read from their offsets before anything moves them. */
    private fun branchLandings(code: List<Instruction>): Set<Int> {
        val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        val byAddress = addresses.withIndex().associate { (index, address) -> address to index }
        return code.indices.filter { code[it] is OffsetInstruction && code[it].opcode !in VOICE_TABLES }
            .map { byAddress.getValue(addresses[it] + (code[it] as OffsetInstruction).codeOffset) }.toSet()
    }

    private fun BytecodePatchContext.run(thread: String): Method =
        classDefBy(thread).methods.single { it.name == "run" && it.parameterTypes.isEmpty() }

    private fun Instruction.field(): String? = ((this as? ReferenceInstruction)?.reference as? FieldReference)
        ?.let { "${it.definingClass}->${it.name}:${it.type}" }

    private fun Opcode.kind(): Opcode = if (this == Opcode.GOTO_16 || this == Opcode.GOTO_32) Opcode.GOTO else this

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
}
