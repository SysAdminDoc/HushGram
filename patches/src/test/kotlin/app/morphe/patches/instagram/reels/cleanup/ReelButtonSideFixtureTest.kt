/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.util.namedRegisters
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reel buttons on the left: the row over the reel and the gutter beside it, on Instagram's own code. */
class ReelButtonSideFixtureTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(REEL_BUTTONS_LEFT.substringBefore("->")).methods
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue(declared.toString(), REEL_BUTTONS_LEFT in declared && REEL_BUTTONS_GUTTER in declared)
    }

    @Test
    fun theButtonsAskWhichSide() = Fixtures.files { it.extension == "apks" }.forEach(::check)

    @Test
    fun theButtonsAskWhichSideOnTheOtherBuilds() = Fixtures.otherBuilds().forEach(::check)

    private fun check(build: File) {
        val named = listOf("clips_info_overlay_component", "clips_wide_screen_border_host")
            .flatMap { FixtureDex.classesHolding(build, it) }.associateBy { it.type }
        // The position setters the gutter's class calls, and the edge names those read.
        val setters = FixtureDex.classes(build, named.values.flatMap { it.methods }.flatMap { it.staticCalls() }.toSet())
        val edges = FixtureDex.classes(build, setters.values.flatMap { it.methods }.flatMap { it.staticFields() }.toSet())
        val context = PatchContexts.of((named + setters + edges).values)
        val sites = context.findReelButtonSide()
        val stock = sites.gutter.code()
        context.moveReelButtons(sites)

        val overlay = context.mutableClassDefBy(sites.overlay.definingClass).methods.single { it.name == sites.overlay.name && it.parameterTypes == sites.overlay.parameterTypes }.code()
        val asked = overlay.indices.single { overlay[it].calls(REEL_BUTTONS_LEFT) }
        assertEquals(build.name, Opcode.MOVE_RESULT, overlay[asked + 1].opcode)
        assertEquals("${build.name}: the answer is the row's last argument", overlay[asked + 1].namedRegisters().single(), overlay[asked + 2].namedRegisters().last())

        val gutter = context.mutableClassDefBy(sites.gutter.definingClass).methods.single { it.name == sites.gutter.name && it.parameterTypes == sites.gutter.parameterTypes }.code()
        val picked = gutter.indices.single { gutter[it].calls(REEL_BUTTONS_GUTTER) }
        assertEquals("${build.name}: the gutter goes by the answer", gutter[picked + 1].namedRegisters(), gutter[picked + 3].namedRegisters())
        val side = gutter.indices.single { gutter[it].calls(REEL_BUTTONS_LEFT) }
        val stockCall = side + 6
        assertEquals(build.name, (stock[sites.place] as ReferenceInstruction).reference.toString(), (gutter[stockCall] as ReferenceInstruction).reference.toString())
        assertTrue(build.name, gutter[side + 3].calls(sites.fromEnd))
        assertEquals("${build.name}: both take the same arguments", gutter[stockCall].namedRegisters(), gutter[side + 3].namedRegisters())
        assertEquals("${build.name}: a no goes to Instagram's own call", stockCall, (gutter[side + 2] as BuilderOffsetInstruction).target.location.index)
        assertEquals("${build.name}: a yes goes past it", stockCall + 2, (gutter[side + 5] as BuilderOffsetInstruction).target.location.index)
    }

    private fun Method.code() = implementation!!.instructions.toList()

    private fun Instruction.calls(method: String) = (this as? ReferenceInstruction)?.reference?.toString() == method

    private fun Method.staticCalls() = implementation?.instructions?.toList().orEmpty().filter { it.opcode == Opcode.INVOKE_STATIC }
        .map { ((it as ReferenceInstruction).reference as MethodReference).definingClass }

    private fun Method.staticFields() = implementation?.instructions?.toList().orEmpty().filter { it.opcode == Opcode.SGET_OBJECT }
        .map { ((it as ReferenceInstruction).reference as FieldReference).definingClass }
}
