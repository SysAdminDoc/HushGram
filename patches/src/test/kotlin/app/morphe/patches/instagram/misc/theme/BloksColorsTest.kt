/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.theme

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Bloks screens, the profile dashboard card among them, take the accent through their themed colors (#8). */
class BloksColorsTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(ACCENT_THEME).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$SWAP_BLOKS_LIGHT is not in the extension: $declared", SWAP_BLOKS_LIGHT in declared)
        assertTrue("$SWAP_BLOKS_DARK is not in the extension: $declared", SWAP_BLOKS_DARK in declared)
    }

    @Test
    fun everyDeclaredBundleHandsItsColorsOn() {
        var checked = 0
        for (version in AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                handsOn(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    @Test
    fun everyOtherBuildHandsItsColorsOn() {
        for (base in Fixtures.otherBuilds()) handsOn(base, base.parentFile.name)
    }

    /** The resolver found but no hook in the extension refuses under the patch's name, and no resolver at all changes nothing. */
    @Test
    fun withoutTheHooksItRefuses() {
        val bundle = Fixtures.oneBuild()
        val failure = assertThrows(PatchException::class.java) {
            PatchContexts.of(FixtureDex.classesLoading(bundle, BLOKS_COLOR_FAILURE)).swapBloksColors()
        }
        assertTrue(failure.message, failure.message!!.startsWith("Accent color"))
        val none = PatchContexts.of(listOf(ImmutableClassDef.of(ExtensionDex.classDef(ACCENT_THEME))))
        assertNull(none.findBloksThemedColor())
        none.swapBloksColors()
    }

    /**
     * The resolver hands the color it parsed under '#' to bloksDark and the one under '$' to bloksLight
     * right before returning it, in the parse's own register, and returns the answer. Instagram's code
     * stays as it was around the two hooks, the failure path's return of the default included.
     */
    private fun handsOn(bundle: File, label: String) {
        val context = PatchContexts.of(FixtureDex.classesLoading(bundle, BLOKS_COLOR_FAILURE) + ImmutableClassDef.of(ExtensionDex.classDef(ACCENT_THEME)))
        val found = context.findBloksThemedColor()
        assertNotNull("$label: no Bloks themed color resolver", found)
        val before = found!!.method.code()
        val types = found.method.parameterTypes.map(Any::toString)

        context.swapBloksColors()

        val code = context.mutableClassDefBy(found.method.definingClass).methods.single {
            it.name == found.method.name && it.parameterTypes.map(Any::toString) == types
        }.code()
        val hooks = code.indices.filter { at -> (code[at].reference() as? MethodReference)?.definingClass == ACCENT_THEME }
        assertEquals("$label: the hooks", setOf(SWAP_BLOKS_LIGHT, SWAP_BLOKS_DARK), hooks.map { code[it].reference().toString() }.toSet())
        assertEquals("$label: two hooks", 2, hooks.size)
        for (at in hooks) {
            val hook = code[at].reference().toString()
            val parsed = (code[at - 1] as OneRegisterInstruction).registerA
            assertEquals("$label: $hook comes after a parse", Opcode.MOVE_RESULT, code[at - 1].opcode)
            val parse = code[at - 2].reference() as MethodReference
            assertTrue("$label: the parse takes the hex color, with or without a default: $parse", parse.parameterTypes.map(Any::toString) in BLOKS_PARSE_SHAPES)
            assertEquals("$label: $hook's shape", listOf(Opcode.INVOKE_STATIC_RANGE, Opcode.MOVE_RESULT, Opcode.RETURN), code.subList(at, at + 3).map { it.opcode })
            assertEquals("$label: $hook takes the parsed color alone", listOf(parsed, 1), (code[at] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })
            assertEquals("$label: $hook writes it back", parsed, (code[at + 1] as OneRegisterInstruction).registerA)
            assertEquals("$label: and it's returned", parsed, (code[at + 2] as OneRegisterInstruction).registerA)
            val branch = code.subList(0, at).indexOfLast { it.opcode == Opcode.RETURN } + 1
            val key = code.subList(branch, at).filterIsInstance<NarrowLiteralInstruction>().last().narrowLiteral
            assertEquals("$label: $hook goes with its key", if (hook == SWAP_BLOKS_DARK) BLOKS_DARK_KEY else BLOKS_LIGHT_KEY, key)
        }
        assertEquals("$label: Instagram's own code around them", before.map { it.opcode }, code.filterIndexed { at, _ -> hooks.none { at == it || at == it + 1 } }.map { it.opcode })
    }

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
}
