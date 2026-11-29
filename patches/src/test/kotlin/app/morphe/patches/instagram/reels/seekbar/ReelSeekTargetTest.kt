/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.seekbar

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureCache
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.media.taptoplay.REELS_PLAYER_PAUSE
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Reels controller's seek forgets the position it keeps on the reel for the next resume once it hands that
 * position to the player (#938): a drag, then a pause and play, went back to the drag's position.
 */
class ReelSeekTargetTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(REEL_SEEK_BAR).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$FORGET_SEEK_TARGET is not in the extension: $declared", FORGET_SEEK_TARGET.substringAfter("->") in declared)
    }

    /** 457's 386314341: `LX/0ASt;->A1v(IZZ)Z` keeps the position in `LX/075A;->A00:I` and seeks through `LX/06n0;->A0W(IZZ)V`. */
    @Test
    fun eachDeclaredBuildForgetsTheSeekTarget() {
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
    fun eachOtherBuildForgetsTheSeekTargetToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    /** A second class loading the pause's trace leaves no one controller to hook. */
    @Test
    fun twoControllersAreRefused() {
        val bundle = declaredBundle()
        val classes = classes(bundle)
        val controller = PatchContexts.of(classes).findSeekTargetSite().method.definingClass
        val original = classes.single { it.type == controller }
        val copy = ImmutableClassDef(
            "LX/HushGramSecondController;", original.accessFlags, original.superclass, original.interfaces,
            original.sourceFile, original.annotations, original.fields, original.methods,
        )
        val refused = assertThrows(PatchException::class.java) { PatchContexts.of(classes + copy).findSeekTargetSite() }
        assertTrue(refused.message, refused.message!!.contains("the Reels controller, found 2"))
    }

    /** A seek that keeps no position on the reel isn't the one. */
    @Test
    fun aSeekKeepingNoPositionIsRefused() {
        refusedWithout("the position's store") { site ->
            val code = site.method.implementation!!.instructions.toList()
            code.indices.single {
                code[it].opcode == Opcode.IPUT && (code[it] as TwoRegisterInstruction).registerA == site.method.parameterRegisterNumber(0)
            }
        }
    }

    /** Nor is a seek that doesn't hand the player the position with its flags. */
    @Test
    fun aSeekNotHandingThePlayerThePositionIsRefused() {
        refusedWithout("the player seek") { site -> site.seekAt }
    }

    private fun refusedWithout(what: String, at: (SeekTargetSite) -> Int) {
        val context = PatchContexts.of(classes(declaredBundle()))
        val site = context.findSeekTargetSite()
        context.mutable(site.method).replaceInstruction(at(site), "nop")
        val refused = assertThrows("$what removed", PatchException::class.java) { context.findSeekTargetSite() }
        assertTrue(refused.message, refused.message!!.contains("handing it to the player, found 0"))
    }

    /**
     * The hook asks [FORGET_SEEK_TARGET] right before the player seek, gets the reel the way the seek did and puts 0 in
     * the field the seek just wrote; no, or no reel, lands on the seek. Every other instruction and branch is as it was.
     */
    private fun builds(bundle: File, label: String) {
        val context = PatchContexts.of(classes(bundle))
        val site = context.findSeekTargetSite()
        val method = site.method
        val stock = method.implementation!!.instructions.toList()
        val stockLandings = landings(method)
        val seekAt = site.seekAt
        val seek = stock[seekAt]
        val self = method.localRegisterCount()
        val position = method.parameterRegisterNumber(0)
        assertEquals("$label: the seek's position goes to the player", listOf(position, position + 1, position + 2), seek.arguments().drop(1))
        assertEquals("$label: two scratch registers", 2, site.scratch.distinct().size)
        site.scratch.forEach { register ->
            assertTrue("$label: v$register is a local of v15 or below", register < minOf(self, 16))
            assertTrue("$label: v$register isn't the player's", register !in seek.arguments())
        }
        if ("-386314341" in label) {
            assertEquals("LX/0ASt;->A1v(IZZ)Z", method.text())
            assertEquals("LX/075A;->A00:I", "${site.target.definingClass}->${site.target.name}:${site.target.type}")
            assertEquals("LX/06n0;->A0W(IZZ)V", seek.referenceText())
        }

        context.applySeekTarget(site)

        val patched = context.mutable(method).implementation!!.instructions.toList()
        val (flag, cleared) = site.scratch
        val hook = patched.subList(seekAt, seekAt + HOOK_SIZE)
        assertEquals("$label: the switch", FORGET_SEEK_TARGET, hook[0].referenceText())
        assertEquals("$label: its answer", listOf(Opcode.MOVE_RESULT, flag), listOf(hook[1].opcode, (hook[1] as OneRegisterInstruction).registerA))
        assertEquals("$label: the reel list on this", listOf(self), hook[3].arguments())
        assertEquals("$label: the reel list", "${site.current}", hook[3].referenceText())
        assertEquals(Opcode.MOVE_RESULT_OBJECT, hook[4].opcode)
        assertEquals("$label: the reel", listOf(flag), hook[5].arguments())
        assertEquals("$label: the reel", "${site.item}", hook[5].referenceText())
        assertEquals(if (site.itemInterface) Opcode.INVOKE_INTERFACE else Opcode.INVOKE_VIRTUAL, hook[5].opcode)
        assertEquals(Opcode.MOVE_RESULT_OBJECT, hook[6].opcode)
        assertEquals("$label: none", listOf(Opcode.CONST_4, 0), listOf(hook[8].opcode, (hook[8] as NarrowLiteralInstruction).narrowLiteral))
        assertEquals("$label: cleared", listOf(Opcode.IPUT, cleared, flag), listOf(hook[9].opcode, (hook[9] as TwoRegisterInstruction).registerA, hook[9].registerB()))
        assertEquals("$label: the seek's own field", "${site.target}", hook[9].referenceText())
        for (branch in listOf(2, 7)) {
            assertEquals("$label: a branch of the hook", Opcode.IF_EQZ, hook[branch].opcode)
            assertEquals("$label: it tests the answer", flag, (hook[branch] as OneRegisterInstruction).registerA)
            assertEquals("$label: it lands on the player seek", seekAt + HOOK_SIZE, (hook[branch] as BuilderOffsetInstruction).target.location.index)
        }
        assertEquals("$label: then the seek as it was", seek.referenceText(), patched[seekAt + HOOK_SIZE].referenceText())
        assertEquals("$label: with its registers", seek.arguments(), patched[seekAt + HOOK_SIZE].arguments())
        assertEquals("$label: the hook is asked once", 1, patched.count { it.referenceText() == FORGET_SEEK_TARGET })

        val kept = patched.subList(0, seekAt) + patched.subList(seekAt + HOOK_SIZE, patched.size)
        assertEquals("$label: the rest is Instagram's", shapes(stock), shapes(kept))
        fun moved(index: Int) = if (index < seekAt) index else index + HOOK_SIZE
        val expected = stockLandings.entries.associate { (from, to) -> moved(from) to moved(to) } + mapOf(seekAt + 2 to seekAt + HOOK_SIZE, seekAt + 7 to seekAt + HOOK_SIZE)
        assertEquals("$label: every branch lands where it did", expected, landings(context.mutable(method)))
    }

    private fun declaredBundle(): File = Fixtures.files {
        it.extension == "apks" && it.name.contains("-${AppCompatibilities.INSTAGRAM_TARGET_VERSION}-")
    }.first()

    private fun classes(bundle: File): List<ClassDef> = cached.get(bundle) { FixtureDex.classesLoading(bundle, REELS_PLAYER_PAUSE) }

    private fun BytecodePatchContext.mutable(method: Method) = mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.returnType == method.returnType &&
            it.parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString)
    }

    /** Where each branch, goto and switch arm lands, by index. */
    private fun landings(method: Method): Map<Int, Int> {
        val flow = ControlFlow.of(method)
        return flow.instructions.indices.filter { flow.instructions[it] is OffsetInstruction && flow.instructions[it].opcode != Opcode.PACKED_SWITCH &&
            flow.instructions[it].opcode != Opcode.SPARSE_SWITCH && flow.instructions[it].opcode != Opcode.FILL_ARRAY_DATA }
            .associateWith { flow.normal[it].first() }
    }

    private fun shapes(code: List<Instruction>) = code.filter { it.opcode != Opcode.NOP }
        .map { "${kind(it.opcode)} ${(it as? OneRegisterInstruction)?.registerA} ${it.arguments()} ${it.referenceText()}" }

    private fun kind(opcode: Opcode) = when (opcode) {
        Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
        else -> opcode
    }

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Instruction.registerB(): Int = (this as TwoRegisterInstruction).registerB

    private fun Instruction.arguments(): List<Int> = when (this) {
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        else -> emptyList()
    }

    private fun Method.text() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

    private companion object {
        /** The hook's instructions, from the switch to the field's write. */
        const val HOOK_SIZE = 10

        val cached = FixtureCache<List<ClassDef>>()
    }
}
