/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.swipereply

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.stories.autoadvance.STORY_VIEWER
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Stop swipe up to reply's story tap switches (#887): the story viewer's tap forward and tap back
 * handlers ask the extension first, with the viewer and the tap's x and y, and return on a no, the
 * rest of each stays Instagram's, the extension's stubs call the two handlers, the contract rules
 * pick those two methods alone, and a viewer where either handler can't be told apart or called
 * fails the patch unchanged.
 */
class StorySideTapsHookTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(STORY_TAPS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$STORY_TAPS->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(KEEPS_FORWARD_TAP, KEEPS_BACK_TAP)) assertTrue("StoryTaps declares no $hook: $declared", hook in declared)
        val stubs = ExtensionDex.classDef(STORY_TAPS_READER).methods
            .filter { AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (stub in listOf(STUB_FORWARD, STUB_BACK)) assertTrue("StoryTapsReader declares no $stub: $stubs", "$stub$STUB_SHAPE" in stubs)
    }

    @Test
    fun eachDeclaredBuildGuardsBothTaps() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                guards(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildGuardsBothTapsToo() {
        val others = Fixtures.otherBuilds()
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, others.size)
        for (base in others) guards(base, base.parentFile.name)
    }

    @Test
    fun aViewerWithoutTheTapBackHandlerFailsThePatch() =
        refuses("loading \"$TAP_BACK\", found 0", listOf(viewer(handler("A00", TAP_FORWARD))))

    @Test
    fun aViewerWithTwoTapForwardHandlersFailsThePatch() =
        refuses("loading \"$TAP_FORWARD\", found 2", listOf(viewer(handler("A00", TAP_FORWARD), handler("A01", TAP_FORWARD), handler("A02", TAP_BACK))))

    @Test
    fun oneHandlerHoldingBothStringsFailsThePatch() =
        refuses("share $STORY_VIEWER->A00", listOf(viewer(handler("A00", TAP_FORWARD, TAP_BACK))))

    @Test
    fun aBranchOntoAHandlersFirstInstructionFailsThePatch() =
        refuses("lands on its first instruction", listOf(viewer(handler("A00", TAP_FORWARD, loops = true), handler("A01", TAP_BACK))))

    /** The extension's stubs call the handlers from another package, so a handler that isn't public can't be asked. */
    @Test
    fun aHandlerThatIsntPublicFailsThePatch() =
        refuses("A01 isn't public", listOf(viewer(handler("A00", TAP_FORWARD), handler("A01", TAP_BACK, flags = AccessFlags.FINAL.value))))

    @Test
    fun anExtensionWithoutTheStubsFailsThePatch() =
        refuses("the extension has no $STORY_TAPS_READER", listOf(viewer(handler("A00", TAP_FORWARD), handler("A01", TAP_BACK))), reader = false)

    /** A handler of the shape that's static, or takes primitive floats, isn't a tap handler. */
    @Test
    fun otherShapesAreLeftOut() {
        val static = handler("A03", TAP_FORWARD, flags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)
        val primitive = handler("A04", TAP_FORWARD, parameters = listOf("F", "F"))
        val context = PatchContexts.of(listOf(viewer(handler("A00", TAP_FORWARD), handler("A01", TAP_BACK), static, primitive), reader()))
        assertEquals(TapHandlers("A00", "A01"), context.findTapHandlers())
    }

    /** The guard hands the handler's own this, x and y on, and the stubs call each handler with the null they're given. */
    @Test
    fun theGuardAndTheStubsCarryTheRightRegisters() {
        val context = PatchContexts.of(listOf(viewer(handler("A00", TAP_FORWARD), handler("A01", TAP_BACK)), reader()))
        context.stopSideTaps(context.findTapHandlers())
        val viewer = context.mutableClassDefBy(STORY_VIEWER)
        for (name in listOf("A00", "A01")) {
            val method = viewer.methods.single { it.name == name }
            val call = method.code()[0] as RegisterRangeInstruction
            assertEquals("$name: hands on this, x and y", method.implementation!!.registerCount - 3, call.startRegister)
            assertEquals("$name: three registers", 3, call.registerCount)
        }
        stubs(context, TapHandlers("A00", "A01"), "the fixture")
    }

    private fun guards(bundle: File, label: String) {
        val classes = listOf(TAP_FORWARD, TAP_BACK).flatMap { FixtureDex.classesLoading(bundle, it) }.distinctBy { it.type }
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, classes) + reader())
        val found = context.findTapHandlers()
        val stockViewer = classes.single { it.type == STORY_VIEWER }

        // What scripts/injected-mutation-contracts.txt picks each guarded method by is that one method's alone.
        for ((mark, name) in listOf(TAP_FORWARD to found.forward, TAP_BACK to found.back)) {
            val shaped = classes.flatMap { c ->
                c.methods.filter { m ->
                    !AccessFlags.STATIC.isSet(m.accessFlags) && m.returnType == "V" &&
                        m.parameterTypes.map(CharSequence::toString) == TAP_PARAMETERS && m.code().any { it.string() == mark }
                }
            }
            assertEquals("$label: the \"$mark\" rule's method", listOf("$STORY_VIEWER->$name"), shaped.map { "${it.definingClass}->${it.name}" })
        }

        context.stopSideTaps(found)

        val viewer = context.mutableClassDefBy(STORY_VIEWER)
        for ((name, hook) in listOf(found.forward to KEEPS_FORWARD_TAP, found.back to KEEPS_BACK_TAP)) {
            val stock = stockViewer.methods.single { it.name == name && it.parameterTypes.map(CharSequence::toString) == TAP_PARAMETERS }.code()
            val method = viewer.methods.single { it.name == name && it.parameterTypes.map(CharSequence::toString) == TAP_PARAMETERS }
            val patched = method.code()
            val other = if (hook == KEEPS_FORWARD_TAP) KEEPS_BACK_TAP else KEEPS_FORWARD_TAP
            assertEquals("$label $name: asks first", hook, patched[0].referenceText())
            assertEquals("$label $name: asks in a range call", Opcode.INVOKE_STATIC_RANGE, patched[0].opcode)
            assertEquals("$label $name: hands on this, x and y", method.implementation!!.registerCount - 3, (patched[0] as RegisterRangeInstruction).startRegister)
            assertEquals("$label $name: asks once", 1, patched.count { it.referenceText() == hook })
            assertEquals("$label $name: never asks the other hook", 0, patched.count { it.referenceText() == other })
            assertEquals("$label $name: reads the answer", Opcode.MOVE_RESULT, patched[1].opcode)
            val answer = (patched[1] as OneRegisterInstruction).registerA
            assertEquals("$label $name: a yes branches", Opcode.IF_NEZ, patched[2].opcode)
            assertEquals("$label $name: on the answer", answer, (patched[2] as OneRegisterInstruction).registerA)
            assertEquals("$label $name: a yes goes to Instagram's first instruction", 4, patched.target(2))
            assertEquals("$label $name: a no returns", Opcode.RETURN_VOID, patched[3].opcode)
            assertEquals("$label $name: Instagram's code follows as it was", stock.map(::kind), patched.drop(4).map(::kind))
        }
        stubs(context, found, label)
    }

    /** Each of the extension's stubs casts the viewer and calls its handler with the stub's null for both x and y. */
    private fun stubs(context: BytecodePatchContext, found: TapHandlers, label: String) {
        val reader = context.mutableClassDefBy(STORY_TAPS_READER)
        for ((stub, name) in listOf(STUB_FORWARD to found.forward, STUB_BACK to found.back)) {
            val code = reader.methods.single { it.name == stub }.code()
            assertEquals("$label $stub: casts the viewer", Opcode.CHECK_CAST, code[0].opcode)
            assertEquals("$label $stub: to the viewer", STORY_VIEWER, code[0].referenceText())
            assertEquals("$label $stub: calls the handler", "$STORY_VIEWER->$name(Ljava/lang/Float;Ljava/lang/Float;)V", code[1].referenceText())
            assertEquals("$label $stub: answers yes", Opcode.RETURN, code[3].opcode)
        }
    }

    /** The patch refuses for the reason given, and nothing has changed. */
    private fun refuses(reason: String, classes: List<ClassDef>, reader: Boolean = true) {
        val context = PatchContexts.of(if (reader) classes + reader() else classes)
        val refusal = assertThrows(PatchException::class.java) { context.stopSideTaps(context.findTapHandlers()) }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains(reason))
        for (classDef in classes) {
            val after = context.mutableClassDefBy(classDef.type).methods.map { m -> m.code().map(::kind) }
            assertEquals("${classDef.type} changed", classDef.methods.map { m -> m.code().map(::kind) }, after)
        }
    }

    /** An instruction's opcode and what it names, with every goto read as one. */
    private fun kind(instruction: Instruction): String {
        val opcode = when (instruction.opcode) {
            Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
            else -> instruction.opcode
        }
        return "$opcode ${instruction.referenceText().orEmpty()}"
    }

    /** The index of the instruction the branch at [at] jumps to. */
    private fun List<Instruction>.target(at: Int): Int {
        val address = IntArray(size + 1)
        forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
        return address.indexOf(address[at] + (this[at] as OffsetInstruction).codeOffset)
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.filter { it.opcode != Opcode.NOP }.orEmpty()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Instruction.string(): String? = ((this as? ReferenceInstruction)?.reference as? StringReference)?.string

    private companion object {
        fun reader(): ClassDef = ExtensionDex.classDef(STORY_TAPS_READER)

        fun viewer(vararg methods: Method): ClassDef = ImmutableClassDef(
            STORY_VIEWER, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, methods.toList(),
        )

        /** A viewer method loading [marks], shaped like a tap handler unless told otherwise; [loops] ends it with a goto back to its start. */
        fun handler(
            name: String,
            vararg marks: String,
            flags: Int = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
            parameters: List<String> = TAP_PARAMETERS,
            loops: Boolean = false,
        ): Method {
            val loads = marks.map { ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(it)) }
            val end = if (loops) ImmutableInstruction10t(Opcode.GOTO, -marks.size * 2) else ImmutableInstruction10x(Opcode.RETURN_VOID)
            return ImmutableMethod(
                STORY_VIEWER, name, parameters.map { ImmutableMethodParameter(it, null, null) }, "V", flags, null, null,
                ImmutableMethodImplementation(4, loads + end, null, null),
            )
        }
    }
}
