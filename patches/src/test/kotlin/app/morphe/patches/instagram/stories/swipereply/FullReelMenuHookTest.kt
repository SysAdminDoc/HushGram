/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.swipereply

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Watch full reel in the menu (#1067): the header's line listeners hand themselves, the story, the
 * subtitle component and their kind to the extension at the end of their constructor, the component's
 * bind asks first, and the stub answers the line each kind opening the full reel goes on: the
 * subtitle and the second line on 460.
 */
class FullReelMenuHookTest {
    @Test
    fun theHooksAndTheStubAreInTheExtension() {
        val declared = ExtensionDex.classDef(STORY_FULL_REEL).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$STORY_FULL_REEL->${it.name}${it.shape()}" }
        for (hook in listOf(FULL_REEL_LINE, FULL_REEL_BIND)) assertTrue("StoryFullReel declares no $hook: $declared", hook in declared)
        val stubs = ExtensionDex.classDef(STORY_FULL_REEL_READER).methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) }.map { it.name + it.shape() }
        assertTrue("StoryFullReelReader declares no line: $stubs", FULL_REEL_READER_LINE + FULL_REEL_READER_LINE_SHAPE in stubs)
    }

    @Test
    fun eachDeclaredBuildMovesTheWatchFullReelLines() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                moves(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun anExtensionWithoutTheStubFailsThePatch() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(STORY_FULL_REEL)))
        val refusal = assertThrows(PatchException::class.java) { context.findFullReelLines() }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains("the extension has no $STORY_FULL_REEL_READER"))
    }

    private fun moves(bundle: File, label: String) {
        val components = FixtureDex.classesLoading(bundle, FULL_REEL_MARK)
        // The listener and binding classes the component's listeners are made with.
        val named = components.flatMap { component ->
            component.methods.flatMap { method ->
                method.instructions().mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
                    .filter { it.name == "<init>" && it.parameterTypes.size == 3 && it.parameterTypes[1].toString() == component.type && it.parameterTypes[2].toString() == "I" }
                    .flatMap { listOf(it.definingClass, it.parameterTypes[0].toString()) }
            }
        }.toSet()
        val classes = components + FixtureDex.classes(bundle, named).values
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, classes) + extension())
        val found = context.findFullReelLines()
        assertNotNull("$label: no Watch full reel lines found", found)
        found!!
        assertEquals("$label: two kinds open the full reel", 2, found.lines.size)
        assertEquals("$label: each on a line of its own", 2, found.lines.map { it.second }.toSet().size)
        for ((_, line) in found.lines) {
            assertTrue("$label: $line is the component's", line.startsWith("${found.component}->"))
            assertTrue("$label: $line is a text line", line.endsWith(":Lcom/instagram/common/ui/base/IgTextView;"))
        }
        assertTrue("$label: the story is a ReelItem", found.item.endsWith(":Lcom/instagram/model/reels/ReelItem;"))

        // What scripts/injected-mutation-contracts.txt picks the bind by is that one method's alone.
        val shaped = components.filter { c -> c.methods.any { context.loadsString(it, FULL_REEL_MARK) } }.flatMap { c ->
            c.methods.filter { m -> !AccessFlags.STATIC.isSet(m.accessFlags) && BIND_SHAPE.matches(m.shape()) }
        }
        assertEquals("$label: the rule's bind", listOf("${found.component}->${found.bind}"), shaped.map { "${it.definingClass}->${it.name}" })

        val stockBind = classes.single { it.type == found.component }.methods.single { it.name == found.bind && it.parameters() == found.bindParameters }.instructions()
        context.moveFullReelLines(found)

        val constructor = context.mutableClassDefBy(found.listener).methods
            .single { it.name == "<init>" && it.parameters() == found.constructorParameters }.instructions()
        val at = found.constructorReturn
        assertEquals("$label: reads the story", Opcode.IGET_OBJECT, constructor[at].opcode)
        assertEquals("$label: off the binding", found.item, constructor[at].referenceText())
        assertEquals("$label: into the binding's register", found.constructorThis + 1, (constructor[at] as TwoRegisterInstruction).registerA)
        assertEquals("$label: hands the four on in a range", Opcode.INVOKE_STATIC_RANGE, constructor[at + 1].opcode)
        assertEquals("$label: to the hook", FULL_REEL_LINE, constructor[at + 1].referenceText())
        assertEquals("$label: from the listener", found.constructorThis, (constructor[at + 1] as RegisterRangeInstruction).startRegister)
        assertEquals("$label: listener, story, component and kind", 4, (constructor[at + 1] as RegisterRangeInstruction).registerCount)
        assertEquals("$label: then returns", Opcode.RETURN_VOID, constructor[at + 2].opcode)
        assertEquals("$label: the hook is asked once", 1, constructor.count { it.referenceText() == FULL_REEL_LINE })

        val bind = context.mutableClassDefBy(found.component).methods.single { it.name == found.bind && it.parameters() == found.bindParameters }.instructions()
        assertEquals("$label: the bind asks first", FULL_REEL_BIND, bind[0].referenceText())
        assertEquals("$label: with the component", found.bindThis, (bind[0] as RegisterRangeInstruction).startRegister)
        assertEquals("$label: and nothing else", 1, (bind[0] as RegisterRangeInstruction).registerCount)
        assertEquals("$label: the rest of the bind is as it was", stockBind.map(::kind), bind.drop(1).map(::kind))

        val stub = context.mutableClassDefBy(STORY_FULL_REEL_READER).methods.single { it.name == FULL_REEL_READER_LINE }.instructions()
        val reads = stub.filter { it.opcode == Opcode.IGET_OBJECT }.map { it.referenceText() }
        assertEquals("$label: the stub reads each kind's line in turn", found.lines.map { it.second }, reads.take(found.lines.size))
        assertEquals("$label: counting the kind down", found.lines.size, stub.count { it.opcode == Opcode.ADD_INT_LIT16 })
    }

    private fun kind(instruction: Instruction): String = instruction.opcode.name + " " + instruction.referenceText().orEmpty()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Method.instructions(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    private fun Method.parameters(): List<String> = parameterTypes.map(CharSequence::toString)

    private fun Method.shape(): String = "(${parameterTypes.joinToString("") { it.toString() }})$returnType"

    private companion object {
        /** The bind's shape as the contract rule writes it: two obfuscated X classes in, nothing out. */
        val BIND_SHAPE = Regex("""\(LX/[^;]+;LX/[^;]+;\)V""")

        fun extension(): List<ClassDef> = listOf(ExtensionDex.classDef(STORY_FULL_REEL), ExtensionDex.classDef(STORY_FULL_REEL_READER))
    }
}
