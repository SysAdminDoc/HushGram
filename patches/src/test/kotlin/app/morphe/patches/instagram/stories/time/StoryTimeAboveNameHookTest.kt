/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.time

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
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Time above the name (#1052): the config's read of the header's Compose row flag is answered
 * through the extension, and the header's time binder hands its time view on right before it
 * returns, along with the rest of Show a story's exact time.
 */
class StoryTimeAboveNameHookTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(STORY_TIME).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$STORY_TIME->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(COMPOSE_ROW, PLACE_TIME)) assertTrue("$hook is not in the extension: $declared", hook in declared)
    }

    @Test
    fun eachDeclaredBuildPutsTheTimeAboveTheName() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    /** A build without the flag's read keeps the rest of the patch: the choice alone is left out. */
    @Test
    fun aBuildWithoutTheFlagLeavesOnlyTheChoiceOut() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(STORY_TIME)))
        assertNull(context.findAboveName())
    }

    @Test
    fun anExtensionWithoutTheHooksFailsThePatch() {
        val context = PatchContexts.of(emptyList())
        val refusal = assertThrows(PatchException::class.java) { context.findAboveName() }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains("the extension has no $STORY_TIME"))
    }

    private fun builds(bundle: File, label: String) {
        val classes = FixtureDex.classesLoadingAny(bundle, setOf(HEADER_STATE)) { classDef ->
            classDef.type == STORY_ITEM || classDef.methods.any { it.loads(RELATIVE_HEADER_FLAG) || it.loads(COMPOSE_ROW_FLAG) || it.mightBindTheTime() }
        }
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, classes) + ExtensionDex.classDef(STORY_TIME))

        val sites = context.findStoryTime()
        val above = context.findAboveName()
        assertNotNull("$label: the header's name and time weren't found", above)
        above!!
        val stockBinder = classes.single { it.type == above.type }.methods.single { it.name == above.binder && it.parameters() == above.parameters }.code()
        context.showStoryTime(sites, above)

        // The flag's own read, answered through the hook right after its copy of the shared read.
        val config = context.mutableClassDefBy(above.flag.type).methods.single {
            it.name == above.flag.name && it.parameters() == above.flag.parameters
        }.implementation!!.instructions.toList()
        val load = config.indexOfFirst { it.opcode == Opcode.CONST_WIDE && (it as WideLiteralInstruction).wideLiteral == COMPOSE_ROW_FLAG }
        val hook = config.indexOfFirst { it.referenceText() == COMPOSE_ROW }
        assertEquals("$label: the hook is asked once", 1, config.count { it.referenceText() == COMPOSE_ROW })
        assertTrue("$label: after the flag's load", hook > load)
        assertTrue("$label: within its own read", (load + 1 until hook).none { config[it].opcode == Opcode.CONST_WIDE })
        val read = config[hook - 1] as OneRegisterInstruction
        assertEquals("$label: handed the read's answer", Opcode.MOVE_RESULT, config[hook - 1].opcode)
        assertEquals("$label: in a range of one", read.registerA, (config[hook] as RegisterRangeInstruction).startRegister)
        assertEquals("$label: its answer back in the register", Opcode.MOVE_RESULT, config[hook + 1].opcode)
        assertEquals(read.registerA, (config[hook + 1] as OneRegisterInstruction).registerA)
        assertTrue("$label: the read before is the flag's", (config[hook - 2].reference() as? MethodReference)?.returnType == "Z")

        // The binder hands the view whose text it set to the hook, right before it returns.
        val binder = context.mutableClassDefBy(above.type).methods.single { it.name == above.binder && it.parameters() == above.parameters }
            .implementation!!.instructions.toList()
        val set = binder.indexOfFirst { (it.reference() as? MethodReference)?.let { m -> m.definingClass == "Landroid/widget/TextView;" && m.name == "setText" } == true }
        val placed = binder.indexOfFirst { it.referenceText() == PLACE_TIME }
        assertEquals("$label: asked once", 1, binder.count { it.referenceText() == PLACE_TIME })
        assertTrue("$label: after the text is set", placed > set)
        assertEquals("$label: with the time view", above.time, (binder[placed] as RegisterRangeInstruction).startRegister)
        assertEquals("$label: and only it", 1, (binder[placed] as RegisterRangeInstruction).registerCount)
        assertEquals("$label: then returns", Opcode.RETURN_VOID, binder[placed + 1].opcode)
        assertEquals("$label: the binder is otherwise as it was", stockBinder.map(::kind), binder.filterIndexed { i, _ -> i != placed }.map(::kind))
        assertTrue("$label: the binder reads the state's formatted time", stockBinder.any { it.opcode == Opcode.IGET_OBJECT })

        // The header's own flag is still answered, and nothing else asks the two hooks.
        val asking = classes.map { it.type }.distinct().flatMap { type -> context.mutableClassDefBy(type).methods }
            .filter { method -> method.implementation?.instructions?.any { it.referenceText() == COMPOSE_ROW || it.referenceText() == PLACE_TIME } == true }
        assertEquals("$label: methods asking the hooks", 2, asking.size)
        val header = context.mutableClassDefBy(sites.header.type).methods.single { it.name == sites.header.name && it.parameters() == sites.header.parameters }
        assertEquals("$label: the header's flag", 1, header.implementation!!.instructions.count { it.referenceText() == RELATIVE_HEADER })
    }

    private fun kind(instruction: Instruction): String = instruction.opcode.name + " " + instruction.referenceText().orEmpty()

    /** A static two-object method setting a TextView's text, which the time binder is. */
    private fun Method.mightBindTheTime(): Boolean =
        AccessFlags.STATIC.isSet(accessFlags) && returnType == "V" && parameterTypes.size == 2 &&
            code().any { (it.reference() as? MethodReference)?.let { m -> m.definingClass == "Landroid/widget/TextView;" && m.name == "setText" } == true }

    private fun Method.loads(flag: Long): Boolean = code().any { it.opcode == Opcode.CONST_WIDE && (it as WideLiteralInstruction).wideLiteral == flag }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Method.parameters(): List<String> = parameterTypes.map(CharSequence::toString)

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

    private fun Instruction.referenceText(): String? = reference()?.toString()
}
