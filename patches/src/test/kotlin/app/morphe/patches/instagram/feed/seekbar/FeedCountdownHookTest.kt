/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.seekbar

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #788: Hide Instagram's countdown answers in place of a feed video's countdown setter. */
class FeedCountdownHookTest {
    /** The call the patch writes into the setter is in the FeedSeekBar the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(FEED_SEEK_BAR).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$FEED_COUNTDOWN is not in the extension: $declared", FEED_COUNTDOWN.substringAfter("->") in declared)
    }

    /**
     * Every declared build and every other build of it finds the one setter and, first thing in it, hands
     * its boolean to the extension and takes the answer back into the same register, which the rest of
     * the setter reads.
     */
    @Test
    fun eachBuildHandsTheSettersBooleanToTheExtension() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                hooks(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
        for (base in Fixtures.otherBuilds()) hooks(base, base.parentFile.name)
    }

    /** A second run finds its own call and refuses instead of asking twice. */
    @Test
    fun aSecondRunRefuses() {
        val bundle = Fixtures.files { it.extension == "apks" }.first()
        val context = PatchContexts.of(classes(bundle))
        context.hookFeedCountdown(context.findFeedCountdown())
        val failure = assertThrows(PatchException::class.java) { context.findFeedCountdown() }
        assertTrue(failure.message, failure.message!!.contains("already calls $FEED_SEEK_BAR"))
    }

    /** A build without Instagram's overlay class leaves the rest of the patch to go in, with nothing written. */
    @Test
    fun aBuildWithoutTheOverlayGoesInWithoutTheHook() {
        val context = PatchContexts.of(emptyList())
        val failure = assertThrows(PatchException::class.java) { context.findFeedCountdown() }
        assertTrue(failure.message, failure.message!!.contains("this build has no $MEDIA_ACTIONS_VIEW"))
        assertNull(context.findFeedCountdownOrWarn())
    }

    private fun hooks(bundle: File, label: String) {
        val classes = classes(bundle)
        val context = PatchContexts.of(classes)
        val setter = context.findFeedCountdown()
        assertEquals("$label: the setter", "$MEDIA_ACTIONS_VIEW->$COUNTDOWN_SETTER(Z)V", setter.signature())
        context.hookFeedCountdown(setter)
        val stock = classes.single { it.type == MEDIA_ACTIONS_VIEW }.setter().code()
        val hooked = context.mutableClassDefBy(MEDIA_ACTIONS_VIEW).setter().code()
        assertEquals("$label: the setter grows by the call and its answer", stock.size + 2, hooked.size)
        val call = hooked[0]
        assertEquals("$label: the setter asks first thing", Opcode.INVOKE_STATIC, call.opcode)
        assertEquals("$label: it asks the extension", FEED_COUNTDOWN, call.method()?.toString())
        val parameter = context.mutableClassDefBy(MEDIA_ACTIONS_VIEW).setter().implementation!!.registerCount - 1
        assertEquals("$label: with the setter's boolean", parameter, (call as Instruction35c).registerC)
        assertEquals("$label: and takes the answer back", Opcode.MOVE_RESULT, hooked[1].opcode)
        assertEquals("$label: into the same register", parameter, (hooked[1] as OneRegisterInstruction).registerA)
        assertEquals("$label: it asks once", 1, hooked.count { it.method()?.toString() == FEED_COUNTDOWN })
    }

    private fun classes(bundle: File): List<ClassDef> = FixtureDex.classes(bundle, setOf(MEDIA_ACTIONS_VIEW)).values.toList()

    private fun ClassDef.setter(): Method =
        methods.single { it.name == COUNTDOWN_SETTER && it.parameterTypes.joinToString("") == "Z" && !AccessFlags.STATIC.isSet(it.accessFlags) }

    private fun Method.signature(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

    /** The method's code without alignment nops, which an insert can add or take away before a payload. */
    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty().filter { it.opcode != Opcode.NOP }

    private fun Instruction.method(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
}
