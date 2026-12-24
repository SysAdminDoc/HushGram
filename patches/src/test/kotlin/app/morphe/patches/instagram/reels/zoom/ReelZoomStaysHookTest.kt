/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.zoom

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Keep the zoom (#1233): in every fixture build, the reel zoom overlay's touch handler asks the
 * extension with its touch and its overlay right before it springs a zoom back and returns yes when
 * told to, and asks at its top whether a finger landed on a kept zoom, taking the fingers' middle
 * from that touch on a yes. Otherwise it is as it came. A handler something jumps into at either
 * place refuses.
 */
class ReelZoomStaysHookTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(REEL_ZOOM_STAYS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$REEL_ZOOM_STAYS->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(KEEP_ZOOM, ZOOM_LANDED)) assertTrue("ReelZoomStays declares no $hook: $declared", hook in declared)
    }

    @Test
    fun eachBuildAsksBeforeTheSpringBackAndAsATouchComesIn() {
        var checked = 0
        for (bundle in bundles() + Fixtures.otherBuilds()) {
            val label = bundle.name
            val context = PatchContexts.of(zoomClasses(bundle) + ExtensionDex.classDef(REEL_ZOOM_STAYS))
            val lift = context.findReelZoomLift()
            val stock = lift.handler.implementation!!.instructions.toList()
            val read = stock[lift.spring]
            val springing = (read as ReferenceInstruction).reference as FieldReference
            assertEquals("$label: the spring back reads the springing state", Opcode.SGET_OBJECT, read.opcode)
            assertEquals("$label: into the overlay's state", Opcode.IPUT_OBJECT, stock[lift.spring + 1].opcode)
            assertTrue("$label: the lift and the cancel come to the instruction before it", lift.spring - 1 in lift.handler.jumpTargets())
            val overlay = (stock[lift.spring + 1] as TwoRegisterInstruction).registerB
            val touch = lift.handler.parameterRegisterNumber(0)

            context.keepZoomOnLift(lift)

            val code = context.mutable(lift.handler).implementation!!.instructions.toList()
            // The top: the overlay, the ask, and on a yes the fingers' middle from the touch.
            val self = touch - 1
            val take = code[0] as TwoRegisterInstruction
            assertEquals("$label: the top reads the overlay", Opcode.IGET_OBJECT, code[0].opcode)
            assertEquals("$label: from the handler itself", self, take.registerB)
            assertEquals("$label: its own field", lift.overlay, (code[0] as ReferenceInstruction).reference)
            val landed = code[1] as FiveRegisterInstruction
            assertEquals("$label: the top asks", ZOOM_LANDED, (code[1] as ReferenceInstruction).reference.toString())
            assertEquals("$label: with the touch and the overlay", listOf(touch, take.registerA), listOf(landed.registerC, landed.registerD))
            val yes = (code[2] as OneRegisterInstruction).registerA
            assertEquals("$label: its answer is kept", Opcode.MOVE_RESULT, code[2].opcode)
            assertEquals("$label: a no goes on to the handler", Opcode.IF_EQZ, code[3].opcode)
            assertEquals("$label: on that answer", yes, (code[3] as OneRegisterInstruction).registerA)
            assertEquals("$label: a yes takes every finger", -1, (code[4] as NarrowLiteralInstruction).narrowLiteral)
            val focus = code[5] as FiveRegisterInstruction
            assertEquals("$label: into the overlay's middle", lift.focus.toString(), (code[5] as ReferenceInstruction).reference.toString())
            assertEquals(
                "$label: from the touch, the overlay and all fingers",
                listOf(touch, take.registerA, (code[4] as OneRegisterInstruction).registerA),
                listOf(focus.registerC, focus.registerD, focus.registerE),
            )
            val body = code.drop(TOP)
            // The spring back: the ask, and on a yes the handler's answer.
            val ask = body[lift.spring] as FiveRegisterInstruction
            assertEquals("$label: the extension is asked", KEEP_ZOOM, (ask as ReferenceInstruction).reference.toString())
            assertEquals("$label: with the touch and the overlay", listOf(touch, overlay), listOf(ask.registerC, ask.registerD))
            val answer = (body[lift.spring + 1] as OneRegisterInstruction).registerA
            assertEquals("$label: its answer is kept", Opcode.MOVE_RESULT, body[lift.spring + 1].opcode)
            assertEquals("$label: a no goes on to the spring back", Opcode.IF_EQZ, body[lift.spring + 2].opcode)
            assertEquals("$label: on that answer", answer, (body[lift.spring + 2] as OneRegisterInstruction).registerA)
            assertEquals("$label: a yes returns it", Opcode.RETURN, body[lift.spring + 3].opcode)
            assertEquals("$label: as the handler's answer", answer, (body[lift.spring + 3] as OneRegisterInstruction).registerA)
            assertEquals("$label: and the spring back follows", springing, (body[lift.spring + 4] as ReferenceInstruction).reference)
            assertEquals("$label: the rest is stock", stock.kinds(), (body.take(lift.spring) + body.drop(lift.spring + 4)).kinds())
            for (hook in listOf(KEEP_ZOOM, ZOOM_LANDED)) {
                assertEquals("$label: $hook asked once", 1, code.count { (it as? ReferenceInstruction)?.reference?.toString() == hook })
            }
            checked++
        }
        assertEquals("every build is read", Fixtures.BUILDS, checked)
    }

    @Test
    fun aHandlerSomethingJumpsIntoRefuses() {
        val classes = zoomClasses(bundles().first()) + ExtensionDex.classDef(REEL_ZOOM_STAYS)
        val toSpring = PatchContexts.of(classes)
        val lift = toSpring.findReelZoomLift()
        val handler = toSpring.mutable(lift.handler)
        handler.addInstructionsWithLabels(0, "goto :spring", ExternalLabel("spring", handler.getInstruction(lift.spring)))
        refuses("jumps onto its spring back") { toSpring.findReelZoomLift() }

        val toTop = PatchContexts.of(classes)
        val top = toTop.mutable(toTop.findReelZoomLift().handler)
        top.addInstructionsWithLabels(1, "goto :top", ExternalLabel("top", top.getInstruction(0)))
        refuses("jumps onto its first instruction") { toTop.findReelZoomLift() }

        val none = PatchContexts.of(listOf(ExtensionDex.classDef(REEL_ZOOM_STAYS)))
        refuses("expected one enum naming ${ZOOM_STATES.joinToString()}") { none.findReelZoomLift() }
        assertFalse("the patch goes in without it", PatchContexts.of(listOf(ExtensionDex.classDef(REEL_ZOOM_STAYS))).addReelZoomStays())
    }

    private fun refuses(why: String, run: () -> Unit) {
        val failure = assertThrows(PatchException::class.java) { run() }
        assertTrue(failure.message, failure.message!!.startsWith("Keep the zoom: ") && why in failure.message!!)
    }

    /** The zoom state enum of [bundle] and every class reading one of its states, as the finder slices the app. */
    private fun zoomClasses(bundle: File): List<ClassDef> {
        val enums = FixtureDex.classesLoading(bundle, "ANIMATING").filter { it.superclass == "Ljava/lang/Enum;" }
        val types = enums.map { it.type }.toSet()
        val readers = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            dex.classes.filterTo(readers) { classDef ->
                classDef.type !in types && classDef.methods.any { method ->
                    method.implementation?.instructions?.any {
                        it.opcode == Opcode.SGET_OBJECT && ((it as ReferenceInstruction).reference as FieldReference).definingClass in types
                    } == true
                }
            }
        }
        return FixtureDex.withStringPools(bundle, enums + readers.map { ImmutableClassDef.of(it) })
    }

    private fun bundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        return versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
            .also { assertTrue("no declared build has a fixture", it.isNotEmpty()) }
    }

    /** The opcodes without the alignment nops, with a widened goto read as a goto. */
    private fun List<Instruction>.kinds(): List<Opcode> = filter { it.opcode != Opcode.NOP }.map {
        if (it.opcode == Opcode.GOTO_16 || it.opcode == Opcode.GOTO_32) Opcode.GOTO else it.opcode
    }

    private companion object {
        /** How many instructions the top's ask takes. */
        const val TOP = 6
    }
}
