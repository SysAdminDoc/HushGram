/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tapvolume

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.feed.sound.FEED_CONTROLLER_STRING
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #1185: Instagram's read of its Captions switch asks MutedCaptions first, and answers on when it says yes. */
class MutedCaptionsHookTest {
    private val session = "Lcom/instagram/common/session/UserSession;"
    private val reader = "Lfixture/CaptionsSetting;"
    private val typed = "Lfixture/Typed;"

    /** What the contract rule names the feed's sound setter by: a string its class holds. */
    private val FEED_SOUND_MARKER = "paused_for_music_audio_off"

    /** The hook the patch writes is in the MutedCaptions the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(MUTED_CAPTIONS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { it.name + it.parameterTypes.joinToString("", "(", ")") + it.returnType }
        assertTrue("$CAPTIONS_ON is not in the extension: $declared", CAPTIONS_ON.substringAfter("->") in declared)
    }

    /**
     * The static (UserSession)Z read asking for the setting's number gets the call first, a yes returns
     * true, and a no goes on to its own code; the setting's writer and a read of another number are left alone.
     */
    @Test
    fun theReadAsksTheExtensionFirst() {
        val classes = classes()
        val patch = PatchContexts.of(classes)
        val found = patch.findCaptionsRead()
        assertNotNull("the stand-in read", found)
        assertEquals("$reader->read", "${found!!.definingClass}->${found.name}")
        val stock = classes.associate { it.type to it.methods.associate { method -> method.name to method.code() } }
        patch.applyMutedCaptions(found)
        for (owner in classes) {
            for (method in patch.mutableClassDefBy(owner.type).methods) {
                val before = stock.getValue(owner.type).getValue(method.name)
                if (owner.type == reader && method.name == "read") {
                    method.assertAnswersFirst("the read", before)
                } else {
                    assertStockKept("${owner.type}->${method.name}", before, method.code())
                }
            }
        }
    }

    /** A read whose start something jumps back to isn't hooked: no hook at a branch target. */
    @Test
    fun aJumpToTheStartLeavesTheReadAlone() {
        assertNull(PatchContexts.of(classes(jumpToStart = true)).findCaptionsRead())
    }

    /** With only the writer and other numbers' reads, nothing is found and nothing changes. */
    @Test
    fun noReadFindsNothing() {
        assertNull(PatchContexts.of(classes(read = false)).findCaptionsRead())
    }

    /**
     * In each declared build there is one read of the Captions setting, the patch finds it and starts it with
     * the hook, Instagram's own read kept after it. What scripts/injected-mutation-contracts.txt picks for the
     * hook, the static (UserSession)Z method holding the number, is that method and nothing else.
     */
    @Test
    fun eachDeclaredBuildAnswersTheReadFirst() {
        for (bundle in bundles()) {
            val name = bundle.label()
            val holding = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == session } }) { method ->
                AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "Z" &&
                    method.parameterTypes.map(Any::toString) == listOf(session) && method.holdsTheNumber()
            }
            val reads = holding.filter { it.readsCaptionsSwitch() }
            assertEquals("$name: one read of the Captions setting: ${holding.map { it.id() }}", 1, reads.size)
            assertEquals("$name: the rule picks the read alone", reads.map { it.id() }, holding.map { it.id() })
            val read = reads.single()
            val patch = PatchContexts.of(FixtureDex.classes(bundle, setOf(read.definingClass)).values)
            val found = patch.findCaptionsRead()
            assertNotNull("$name: the read", found)
            assertEquals(name, read.id(), found!!.id())
            val stock = found.code()
            patch.applyMutedCaptions(found)
            patch.mutableClassDefBy(found.definingClass).methods.single { it.name == found.name && it.returnType == "Z" &&
                it.parameterTypes.map(Any::toString) == listOf(session) }.assertAnswersFirst("$name: ${read.id()}", stock)
        }
    }

    /**
     * The feed half: on every declared build the feed's sound setter hands MutedCaptions.feedSound the audio
     * controller and the sound first thing, by the range form, and the two stubs are filled, the subtitle call on
     * the feed player and Instagram's Captions read with the controller's session. What
     * scripts/injected-mutation-contracts.txt picks for the hook, the instance (ZI)V in the class holding its
     * marker, is the setter alone.
     */
    @Test
    fun eachDeclaredBuildHooksTheFeedSoundSetter() {
        val read = classes().single().methods.single { it.name == "read" }
        for (bundle in bundles()) {
            val name = bundle.label()
            val controllers = FixtureDex.classesLoading(bundle, FEED_CONTROLLER_STRING)
            assertEquals("$name: one feed controller", 1, controllers.size)
            val near = FixtureDex.classes(bundle, controllers.single().fields.map { it.type }.filter { it.startsWith("L") }.toSet())
            val farther = near.values.flatMap { c -> c.fields.map { it.type } }.filter { it.startsWith("L") }.toSet() - near.keys
            val slice = controllers + near.values + FixtureDex.classes(bundle, farther).values
            val patch = PatchContexts.of(FixtureDex.withStringPools(bundle, slice) + ExtensionDex.classDef(MUTED_CAPTIONS) + classes())
            val site = patch.findFeedCaptionsSite()
            assertNotNull("$name: the feed sound setter", site)
            val audio = site!!.setter.definingClass
            val stock = site.setter.code()
            patch.applyFeedCaptions(site, read)
            val setter = patch.mutableClassDefBy(audio).methods.single {
                it.name == site.setter.name && it.parameterTypes.map(Any::toString) == listOf("Z", "I")
            }
            val code = setter.code()
            assertEquals("$name: the hook comes first", Opcode.INVOKE_STATIC_RANGE, code[0].opcode)
            assertEquals(name, FEED_CAPTIONS_SOUND, code[0].reference().toString())
            val range = code[0] as RegisterRangeInstruction
            assertEquals("$name: this and the sound", setter.implementation!!.registerCount - 3, range.startRegister)
            assertEquals(name, 2, range.registerCount)
            assertStockKept("$name: $audio->${site.setter.name}", stock, code.drop(1))

            val bridges = patch.mutableClassDefBy(MUTED_CAPTIONS).methods
            val subtitles = bridges.single { it.name == SUBTITLES_STUB }.code()
            assertEquals("$name: the stub calls the player's subtitle call", 1, subtitles.count { it.reference()?.toString() == site.subtitles.toString() })
            assertTrue("$name: the player is read through the feed controller", subtitles.any { it.reference()?.toString() == site.player.toString() })
            val own = bridges.single { it.name == OWN_CAPTIONS_STUB }.code()
            assertTrue("$name: Instagram's read is asked", own.any { it.opcode == Opcode.INVOKE_STATIC && it.reference()?.toString() == "${read.definingClass}->read($session)Z" })
            assertTrue("$name: with the controller's session", own.any { it.reference()?.toString() == site.session.toString() })

            val picked = FixtureDex.classesHolding(bundle, FEED_SOUND_MARKER).flatMap { it.methods }.filter {
                !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("Z", "I")
            }.map { it.id() }
            assertEquals("$name: the contract rule picks the setter alone", listOf("$audio->${site.setter.name}"), picked)
        }
    }

    private fun bundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("every declared build", Fixtures.BUILDS, bundles.size)
        return bundles
    }

    private fun File.label(): String = if (extension == "apk") parentFile.name else name

    private fun Method.id(): String = "$definingClass->$name"

    private fun Method.holdsTheNumber(): Boolean = code().any {
        it.opcode == Opcode.CONST && (it as NarrowLiteralInstruction).narrowLiteral == SHOW_VIDEO_CAPTIONS
    }

    /** The hook first, its answer into a local, a branch past the return to the stock code, true returned, then the stock read. */
    private fun MutableMethod.assertAnswersFirst(what: String, stock: List<Instruction>) {
        val code = code()
        assertEquals("$what: the hook comes first", Opcode.INVOKE_STATIC, code[0].opcode)
        assertEquals("$what: the hook", CAPTIONS_ON, code[0].reference().toString())
        assertEquals("$what: its answer", Opcode.MOVE_RESULT, code[1].opcode)
        val answer = (code[1] as OneRegisterInstruction).registerA
        assertTrue("$what: into a local", answer < implementation!!.registerCount - 1)
        assertEquals("$what: a branch on it", Opcode.IF_EQZ, code[2].opcode)
        assertEquals(answer, (code[2] as OneRegisterInstruction).registerA)
        assertEquals("$what: past the return to Instagram's read", 4, (code[2] as OffsetInstruction).codeOffset)
        assertEquals("$what: true", Opcode.CONST_4, code[3].opcode)
        assertEquals(answer, (code[3] as OneRegisterInstruction).registerA)
        assertEquals(1, (code[3] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("$what: returned", Opcode.RETURN, code[4].opcode)
        assertEquals(answer, (code[4] as OneRegisterInstruction).registerA)
        assertStockKept(what, stock, code.drop(5))
    }

    private fun assertStockKept(what: String, stock: List<Instruction>, kept: List<Instruction>) {
        fun kinds(code: List<Instruction>) = code.map { it.opcode.kind() to it.reference()?.toString() }.filter { it.first != Opcode.NOP }
        assertEquals("$what: Instagram's own code is kept", kinds(stock), kinds(kept))
    }

    private fun Opcode.kind(): Opcode = if (this == Opcode.GOTO_16 || this == Opcode.GOTO_32) Opcode.GOTO else this

    // ---- a stand-in shaped like Instagram 460's ------------------------------------------------

    /**
     * The settings holder with the read of the Captions setting by its number (or, without [read], of
     * another number), a read of another number in the same shape, and the setting's writer, which loads
     * the number in another shape.
     */
    private fun classes(jumpToStart: Boolean = false, read: Boolean = true): List<ClassDef> {
        val number = if (read) "0x15136812" else "0x15136813"
        val holder = classDef(reader, listOf(
            method(reader, "read", listOf(session), "Z", 3, static = true, body = """
                ${if (jumpToStart) ":start" else ""}
                const/4 v2, 0x0
                invoke-static { p0 }, $reader->typed($session)$typed
                move-result-object v1
                const v0, $number
                invoke-interface { v1, v0 }, $typed->Cn4(I)Ljava/lang/Boolean;
                move-result-object v0
                if-eqz v0, :none
                invoke-virtual { v0 }, Ljava/lang/Boolean;->booleanValue()Z
                move-result v0
                ${if (jumpToStart) "if-eqz v0, :start" else ""}
                return v0
                :none
                return v2
            """),
            method(reader, "other", listOf(session), "Z", 2, static = true, body = """
                invoke-static { p0 }, $reader->typed($session)$typed
                move-result-object v1
                const v0, 0x2470a1b3
                invoke-interface { v1, v0 }, $typed->Cn4(I)Ljava/lang/Boolean;
                move-result-object v0
                invoke-virtual { v0 }, Ljava/lang/Boolean;->booleanValue()Z
                move-result v0
                return v0
            """),
            method(reader, "typed", listOf(session), typed, 1, static = true, body = """
                const/4 v0, 0x0
                return-object v0
            """),
            method(reader, "write", listOf(typed, "Z"), "V", 1, static = true, body = """
                const v0, 0x15136812
                invoke-interface { p0, v0, p1 }, $typed->H0x(IZ)V
                return-void
            """),
        ))
        return listOf(holder)
    }

    private fun method(owner: String, name: String, parameters: List<String>, returns: String, registers: Int, static: Boolean, body: String): Method {
        val total = registers + (if (static) 0 else 1) + parameters.size
        val flags = AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0)
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(total, emptyList(), null, null),
            ),
        )
        mutable.addInstructionsWithLabels(0, body.trimIndent())
        return ImmutableMethod.of(mutable)
    }

    private fun classDef(type: String, methods: List<Method>): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, emptyList(), methods)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference
}
