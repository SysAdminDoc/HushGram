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
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.stories.autoadvance.STORY_VIEWER
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction12x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction3rc
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Tap a shared reel to pause (#1067): the story's sticker controller asks the extension, with itself,
 * right before the helper its taps hand a shared reel on to hands it to its listener to open, and a
 * yes jumps to the return after that call. The rest stays Instagram's, the extension's stubs read the controller's
 * fragment and tell the story viewer apart, the contract rule picks that one method, and a build
 * where any of it can't be told apart is skipped unchanged.
 */
class ReelShareTapHookTest {
    @Test
    fun theHookAndTheStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(STORY_REEL_SHARE).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$STORY_REEL_SHARE->${it.name}${it.shape()}" }
        assertTrue("StoryReelShare declares no $REEL_SHARE_TAP: $declared", REEL_SHARE_TAP in declared)
        val stubs = ExtensionDex.classDef(STORY_REEL_SHARE_READER).methods
            .filter { AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}${it.shape()}" }
        for (stub in listOf(REEL_SHARE_VIEWER + REEL_SHARE_VIEWER_SHAPE, REEL_SHARE_IS_VIEWER + REEL_SHARE_IS_VIEWER_SHAPE)) {
            assertTrue("StoryReelShareReader declares no $stub: $stubs", stub in stubs)
        }
    }

    @Test
    fun eachDeclaredBuildGuardsTheSharedReelTap() {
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
    fun eachOtherBuildGuardsTheSharedReelTapToo() {
        val others = Fixtures.otherBuilds()
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, others.size)
        for (base in others) guards(base, base.parentFile.name)
    }

    /**
     * The tap hands the reel on to a helper of the controller's, which the controller's other tap calls
     * too: the guard goes in front of the helper's listener call, hands the controller on in a one
     * register range, reads the answer into a free local and jumps past the call on a yes, and the tap
     * stays as it was.
     */
    @Test
    fun theGuardGoesInTheHelperTheTapHandsTheReelTo() {
        val tap = handing()
        val context = PatchContexts.of(listOf(controller(tap, helper())) + extension())
        val found = findReelShareTap()
        assertNotNull(found)
        found!!
        assertEquals(CONTROLLER, found.type)
        assertEquals("the helper", "A04", found.name)
        assertEquals(HELPER_SHAPE, found.parameters)
        assertEquals("the call", 2, found.call)
        assertEquals("the controller is this", 9, found.holder)
        assertEquals("v0 is free after the call", 0, found.free)
        assertEquals("$CONTROLLER->A0F0:Ljava/lang/ref/WeakReference;", found.viewer)
        pauseOnSharedReelTap(found)
        val methods = context.mutableClassDefBy(CONTROLLER).methods
        guardAt(methods.single { it.name == "A04" }.instructions(), found, "the helper")
        assertEquals("the tap changed", tap.instructions().map(::kind), methods.single { it.name == "A02" }.instructions().map(::kind))
        stubs(context, found, "the helper")
    }

    @Test
    fun aTapHandingTheReelToTwoHelpersIsSkipped() = skipped(controller(handing(helpers = listOf("A04", "A05")), helper("A04"), helper("A05")))

    @Test
    fun aHelperTheTapNeverCallsIsLeftOut() = skipped(controller(handing(helpers = emptyList()), helper()))

    @Test
    fun aHelperThatOpensNoSharedReelIsSkipped() = skipped(controller(handing(), helper(calls = false)))

    @Test
    fun twoStickerTapsAreSkipped() = skipped(controller(handing("A02"), handing("A03"), helper()))

    @Test
    fun aListenerReadOffAnotherClassIsSkipped() = skipped(controller(handing(), helper(readFrom = OTHER)))

    @Test
    fun aControllerRegisterWrittenBeforeTheCallIsSkipped() = skipped(controller(handing(), helper(moves = true)))

    @Test
    fun aCallWithNoReturnRightAfterIsSkipped() = skipped(controller(handing(), helper(returns = false)))

    @Test
    fun aControllerWithoutOneWeakReferenceIsSkipped() {
        skipped(controller(handing(), helper(), weakFields = 0))
        skipped(controller(handing(), helper(), weakFields = 2))
    }

    /**
     * A static method of the tap's shape, one that doesn't load the mark, or one without the object
     * before the flag isn't the sticker controller's tap.
     */
    @Test
    fun otherShapesAreLeftOut() {
        val static = handing("A05", flags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)
        val unmarked = handing("A06", marked = false)
        val short = handing("A07", shape = TAP_SHAPE.take(3) + "Z")
        val context = PatchContexts.of(listOf(controller(handing(), static, unmarked, short, helper())) + extension())
        assertEquals("A04", findReelShareTap()?.name)
    }

    @Test
    fun anExtensionWithoutTheStubsFailsThePatch() {
        val context = PatchContexts.of(listOf(controller(handing(), helper()), ExtensionDex.classDef(STORY_REEL_SHARE)))
        val refusal = assertThrows(PatchException::class.java) { findReelShareTap() }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains("the extension has no $STORY_REEL_SHARE_READER"))
    }

    private fun guards(bundle: File, label: String) {
        val classes = FixtureDex.classesLoading(bundle, REEL_SHARE_MARK)
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, classes) + extension())
        val found = findReelShareTap()
        assertNotNull("$label: no shared reel tap found", found)
        found!!

        // What scripts/injected-mutation-contracts.txt picks the guarded method by is that one method's alone.
        val shaped = classes.flatMap { c ->
            c.methods.filter { m ->
                !AccessFlags.STATIC.isSet(m.accessFlags) && RULE_SHAPE.matches(m.shape()) && loadsString(m, REEL_SHARE_MARK)
            }
        }
        assertEquals("$label: the rule's method", listOf("${found.type}->${found.name}"), shaped.map { "${it.definingClass}->${it.name}" })

        val stock = classes.single { it.type == found.type }.methods
            .single { it.name == found.name && it.parameterTypes.map(CharSequence::toString) == found.parameters }.instructions()
        // The controller register holds the class's own instance: the listener the call asks was read off it.
        val read = (found.call - 1 downTo 0).first { stock[it].opcode == Opcode.IGET_OBJECT && (stock[it] as TwoRegisterInstruction).registerA == stock[found.call].receiver() }
        assertEquals("$label: the listener is read off the controller", found.holder, (stock[read] as TwoRegisterInstruction).registerB)
        assertEquals("$label: a field of the controller's own", found.type, ((stock[read] as ReferenceInstruction).reference as FieldReference).definingClass)

        pauseOnSharedReelTap(found)
        val patched = context.mutableClassDefBy(found.type).methods
            .single { it.name == found.name && it.parameterTypes.map(CharSequence::toString) == found.parameters }.instructions()
        guardAt(patched, found, label)
        assertEquals("$label: the hook is asked once", 1, patched.count { it.referenceText() == REEL_SHARE_TAP })
        val unpadded = { code: List<Instruction> -> code.filter { it.opcode != Opcode.NOP }.map(::kind) }
        assertEquals("$label: Instagram's code before the guard is as it was", unpadded(stock.take(found.call)), unpadded(patched.take(found.call)))
        assertEquals("$label: Instagram's code from the call on is as it was", unpadded(stock.drop(found.call)), unpadded(patched.drop(found.call + 3)))
        val call = patched[found.call + 3]
        val registers = (call as RegisterRangeInstruction).let { it.startRegister until it.startRegister + it.registerCount }
        assertTrue("$label: the answer's register isn't one the call reads", found.free !in registers)
        stubs(context, found, label)
    }

    /** The guard right before the listener call: the hook in a one register range on the controller, its answer, and a yes to the return. */
    private fun guardAt(patched: List<Instruction>, found: ReelShareSite, label: String) {
        val at = found.call
        assertEquals("$label: asks in a range call", Opcode.INVOKE_STATIC_RANGE, patched[at].opcode)
        assertEquals("$label: asks the hook", REEL_SHARE_TAP, patched[at].referenceText())
        assertEquals("$label: hands on the controller", found.holder, (patched[at] as RegisterRangeInstruction).startRegister)
        assertEquals("$label: and nothing else", 1, (patched[at] as RegisterRangeInstruction).registerCount)
        assertEquals("$label: reads the answer", Opcode.MOVE_RESULT, patched[at + 1].opcode)
        assertEquals("$label: into the free local", found.free, (patched[at + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: a yes branches", Opcode.IF_NEZ, patched[at + 2].opcode)
        assertEquals("$label: on the answer", found.free, (patched[at + 2] as OneRegisterInstruction).registerA)
        val opens = (patched[at + 3] as ReferenceInstruction).reference as MethodReference
        assertEquals("$label: the listener call follows", SHARED_REEL_ITEM, opens.parameterTypes.first().toString())
        assertEquals("$label: a yes skips only the call", at + 4, patched.target(at + 2))
        assertEquals("$label: to the return", Opcode.RETURN_VOID, patched[at + 4].opcode)
    }

    /** The viewer stub reads the controller's weak reference, the other checks for the story viewer. */
    private fun stubs(context: BytecodePatchContext, found: ReelShareSite, label: String) {
        val reader = context.mutableClassDefBy(STORY_REEL_SHARE_READER)
        val viewer = reader.methods.single { it.name == REEL_SHARE_VIEWER }.instructions()
        assertEquals("$label viewer: casts the controller", Opcode.CHECK_CAST, viewer[0].opcode)
        assertEquals("$label viewer: to its class", found.type, viewer[0].referenceText())
        assertEquals("$label viewer: reads its weak reference", Opcode.IGET_OBJECT, viewer[1].opcode)
        assertEquals("$label viewer: that field", found.viewer, viewer[1].referenceText())
        assertEquals("$label viewer: gets the fragment", "Ljava/lang/ref/Reference;->get()Ljava/lang/Object;", viewer[2].referenceText())
        assertEquals("$label viewer: answers it", Opcode.RETURN_OBJECT, viewer[4].opcode)
        val isViewer = reader.methods.single { it.name == REEL_SHARE_IS_VIEWER }.instructions()
        assertEquals("$label isStoryViewer: checks the type", Opcode.INSTANCE_OF, isViewer[0].opcode)
        assertEquals("$label isStoryViewer: for the story viewer", STORY_VIEWER, isViewer[0].referenceText())
        assertEquals("$label isStoryViewer: answers that", Opcode.RETURN, isViewer[1].opcode)
    }

    /** The patch finds nothing to guard in [controller], says so in the log and changes nothing. */
    private fun skipped(controller: ClassDef) {
        val context = PatchContexts.of(listOf(controller) + extension())
        assertNull(findReelShareTap())
        val after = context.mutableClassDefBy(controller.type).methods.map { m -> m.instructions().map(::kind) }
        assertEquals("${controller.type} changed", controller.methods.map { m -> m.instructions().map(::kind) }, after)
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

    private fun Instruction.receiver(): Int = (this as? RegisterRangeInstruction)?.startRegister ?: (this as FiveRegisterInstruction).registerC

    private fun Method.instructions(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    private fun Method.shape(): String = "(${parameterTypes.joinToString("") { it.toString() }})$returnType"

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private companion object {
        /** The rule's shape in scripts/injected-mutation-contracts.txt: the helper, 0504.A04 on 386614099. */
        val RULE_SHAPE = Regex("""\(Landroid/view/View;Lcom/instagram/model/reels/ReelItem;LX/[^;]+;Ljava/lang/String;FF\)V""")

        const val CONTROLLER = "LX/0504;"
        const val OTHER = "LX/0Oth;"
        const val LISTENER = "LX/0Qfy;"
        const val MODEL = "LX/03h0;"
        val TAP_SHAPE = listOf("Landroid/view/View;", "LX/0PSn;", SHARED_REEL_INTERACTIVE, "LX/0Om2;", "Z")
        val OPEN = ImmutableMethodReference(
            LISTENER, "FIL", listOf(SHARED_REEL_ITEM, MODEL, "Ljava/lang/Float;", "Ljava/lang/Float;", "Ljava/lang/String;"), "V",
        )

        fun extension(): List<ClassDef> = listOf(ExtensionDex.classDef(STORY_REEL_SHARE), ExtensionDex.classDef(STORY_REEL_SHARE_READER))

        /** A sticker controller with its listener field, [weakFields] weak references and [methods]. */
        fun controller(vararg methods: Method, weakFields: Int = 1): ClassDef = ImmutableClassDef(
            CONTROLLER, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null,
            listOf(ImmutableField(CONTROLLER, "A0D", LISTENER, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null)) +
                (0 until weakFields).map {
                    ImmutableField(CONTROLLER, "A0F$it", "Ljava/lang/ref/WeakReference;", AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null)
                },
            methods.toList(),
        )

        val HELPER_SHAPE = listOf("Landroid/view/View;", SHARED_REEL_ITEM, MODEL, "Ljava/lang/String;", "F", "F")

        /**
         * A helper shaped like 0504.A04's end on 386614099: the mark loaded, the listener read off this (v9)
         * from [readFrom]'s field into v3, the reel handed to it in a v3 to v8 range, and a return-void.
         * [calls] false leaves the call out, [moves] writes this's register between the read and the call,
         * and [returns] false puts an instruction between the call and the return.
         */
        fun helper(
            name: String = "A04",
            calls: Boolean = true,
            readFrom: String = CONTROLLER,
            moves: Boolean = false,
            returns: Boolean = true,
        ): Method {
            val code = mutableListOf<Instruction>(
                ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(REEL_SHARE_MARK)),
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 3, 9, ImmutableFieldReference(readFrom, "A0D", LISTENER)),
            )
            if (moves) code += ImmutableInstruction12x(Opcode.MOVE_OBJECT, 9, 0)
            if (calls) code += ImmutableInstruction3rc(Opcode.INVOKE_INTERFACE_RANGE, 3, 6, OPEN)
            if (!returns) code += ImmutableInstruction11n(Opcode.CONST_4, 0, 0)
            code += ImmutableInstruction10x(Opcode.RETURN_VOID)
            return ImmutableMethod(
                CONTROLLER, name, HELPER_SHAPE.map { ImmutableMethodParameter(it, null, null) }, "V",
                AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, null, null, ImmutableMethodImplementation(16, code, null, null),
            )
        }

        /**
         * A tap shaped like 0504.A02 on 386614099, taking [shape]: the mark loaded (or a constant when not
         * [marked]), this (v8) copied to v2 and handed on with the reel to each of [helpers] in a v2 to v8
         * range, and a return-void.
         */
        fun handing(
            name: String = "A02",
            helpers: List<String> = listOf("A04"),
            marked: Boolean = true,
            flags: Int = AccessFlags.PRIVATE.value or AccessFlags.FINAL.value,
            shape: List<String> = TAP_SHAPE,
        ): Method {
            val code = mutableListOf<Instruction>()
            code += if (marked) ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(REEL_SHARE_MARK)) else ImmutableInstruction11n(Opcode.CONST_4, 0, 0)
            code += ImmutableInstruction12x(Opcode.MOVE_OBJECT, 2, 8)
            for (helper in helpers) {
                code += ImmutableInstruction3rc(Opcode.INVOKE_DIRECT_RANGE, 2, 7, ImmutableMethodReference(CONTROLLER, helper, HELPER_SHAPE, "V"))
            }
            code += ImmutableInstruction10x(Opcode.RETURN_VOID)
            return ImmutableMethod(
                CONTROLLER, name, shape.map { ImmutableMethodParameter(it, null, null) }, "V", flags, null, null,
                ImmutableMethodImplementation(9 + shape.size, code, null, null),
            )
        }
    }
}
