/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.glass

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction12x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The bottom padding Instagram gives a chat's messages goes through the extension as it's set, and as the chat
 * reads it back, so the room the glass gives them under the message bar stays (#528).
 */
class ChatListPaddingTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(GLASS_TOP_BAR).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$SET_BOTTOM_PADDING is not in the extension: $declared", SET_BOTTOM_PADDING in declared)
        assertTrue("$READ_BOTTOM_PADDING is not in the extension: $declared", READ_BOTTOM_PADDING in declared)
        assertTrue("$COMPOSE_BOTTOM_PADDING is not in the extension: $declared", COMPOSE_BOTTOM_PADDING in declared)
    }

    /**
     * #1283: every build's Compose chat list reads the padding at the bottom of its content through the hook, on each
     * return of its PaddingValues' bottom padding, with Instagram's code around it kept and its top padding left alone.
     */
    @Test
    fun everyBuildHooksItsComposeListsBottomPadding() {
        var checked = 0
        for (version in AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                composeHooks(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
        for (base in Fixtures.otherBuilds()) composeHooks(base, base.parentFile.name)
    }

    /**
     * The bottom padding is the method answering the field PaddingValuesImpl keeps its last float in, and its return,
     * which a branch lands on, goes through the hook with the branch landing on the hook. The top padding isn't touched.
     */
    @Test
    fun theComposeListsBottomPaddingGoesThroughTheHook() {
        val context = PatchContexts.of(listOf(paddingValuesImpl(), composePadding(OWNER), ImmutableClassDef.of(ExtensionDex.classDef(GLASS_TOP_BAR))))
        val found = findComposeBottom()
        assertNotNull(found)
        assertEquals(listOf(OWNER, "bottom", listOf(4)), found!!.let { listOf(it.method.definingClass, it.method.name, it.returns) })

        roomUnderComposeList()

        val methods = context.mutableClassDefBy(OWNER).methods.associateBy { it.name }
        val bottom = methods.getValue("bottom").implementation!!.instructions.toList()
        assertEquals("the hook right before the return", listOf(4), bottom.indices.filter { bottom[it].named(COMPOSE_BOTTOM_PADDING) })
        assertEquals("it takes the padding", listOf(1, 0), (bottom[4] as FiveRegisterInstruction).let { listOf(it.registerCount, it.registerC) })
        assertEquals("its answer is returned", listOf(Opcode.MOVE_RESULT, 0, Opcode.RETURN, 0),
            listOf(bottom[5].opcode, (bottom[5] as OneRegisterInstruction).registerA, bottom[6].opcode, (bottom[6] as OneRegisterInstruction).registerA))
        assertEquals("the branch onto the return lands on the hook", 4, (bottom[2] as BuilderOffsetInstruction).target.location.index)
        assertTrue("the top padding is left alone", methods.getValue("top").implementation!!.instructions.none { it.named(COMPOSE_BOTTOM_PADDING) })
    }

    /** Two look-alikes leave the Compose list's padding as it is, and the padding found without the hook refuses. */
    @Test
    fun aLookAlikeOrNoHookLeavesTheComposeListAlone() {
        val extension = ImmutableClassDef.of(ExtensionDex.classDef(GLASS_TOP_BAR))
        val context = PatchContexts.of(listOf(paddingValuesImpl(), composePadding(OWNER), composePadding("Lfixture/Other;"), extension))
        assertNull(findComposeBottom())
        roomUnderComposeList()
        assertTrue(context.mutableClassDefBy(OWNER).methods.none { method -> method.implementation!!.instructions.any { it.named(COMPOSE_BOTTOM_PADDING) } })

        PatchContexts.of(listOf(paddingValuesImpl(), composePadding(OWNER)))
        val failure = assertThrows(PatchException::class.java) { roomUnderComposeList() }
        assertTrue(failure.message, failure.message!!.startsWith("Glass in chats"))
    }

    /** The bundle's PaddingValuesImpl and every class with a constructor taking an object and two lambdas, the hook on the one found. */
    private fun composeHooks(bundle: File, label: String) {
        val found = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                val lambdas = classDef.methods.any { method ->
                    method.name == "<init>" && method.parameterTypes.map(Any::toString).let {
                        it.size == 3 && it[1] == LAMBDA && it[2] == LAMBDA
                    }
                }
                if (classDef.type == PADDING_VALUES_IMPL || lambdas) found += ImmutableClassDef.of(classDef)
            }
        }
        val context = PatchContexts.of(found + ImmutableClassDef.of(ExtensionDex.classDef(GLASS_TOP_BAR)))
        val sites = findComposeBottom()
        assertNotNull("$label: the Compose list's bottom padding", sites)
        val paddingValues = found.single { it.type == PADDING_VALUES_IMPL }.interfaces.single()
        assertTrue("$label: a PaddingValues", paddingValues in found.single { it.type == sites!!.method.definingClass }.interfaces)
        val before = sites!!.method.code()
        val top = found.single { it.type == sites.method.definingClass }.methods
            .single { it.name != sites.method.name && it.parameterTypes.isEmpty() && it.returnType == "F" }

        roomUnderComposeList()

        val after = context.mutate(sites.method).code()
        val hooks = after.indices.filter { after[it].named(COMPOSE_BOTTOM_PADDING) }
        assertEquals("$label: a hook before each return", sites.returns.mapIndexed { n, at -> at + 2 * n }, hooks)
        for (at in hooks) {
            val returned = (after[at + 2] as OneRegisterInstruction).registerA
            assertEquals("$label: the hook takes the returned padding", returned, (after[at] as FiveRegisterInstruction).registerC)
            assertEquals("$label: and answers it", listOf(Opcode.MOVE_RESULT, returned), listOf(after[at + 1].opcode, (after[at + 1] as OneRegisterInstruction).registerA))
        }
        val inserted = hooks.flatMap { listOf(it, it + 1) }.toSet()
        assertEquals("$label: the padding's own code around it", before.kinds(), after.filterIndexed { at, _ -> at !in inserted }.kinds())
        assertTrue("$label: the top padding left alone", context.mutate(top).code().none { it.named(COMPOSE_BOTTOM_PADDING) })
    }

    /**
     * Compose's PaddingValuesImpl(start, top, end, bottom), implementing [PADDING_VALUES]: its constructor keeps each
     * float in a field, the bottom last, and `bottom()` and `top()` answer theirs.
     */
    private fun paddingValuesImpl(): ClassDef {
        val fields = listOf("start", "upper", "end", "lower").map { ImmutableFieldReference(PADDING_VALUES_IMPL, it, "F") }
        // this in v4, the floats in v5 to v8.
        val constructor = ImmutableMethod(
            PADDING_VALUES_IMPL, "<init>", List(4) { ImmutableMethodParameter("F", null, null) }, "V", AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
            null, null, ImmutableMethodImplementation(9, fields.mapIndexed { n, field -> ImmutableInstruction22c(Opcode.IPUT, 5 + n, 4, field) } +
                ImmutableInstruction10x(Opcode.RETURN_VOID), null, null),
        )
        val reads = listOf("top" to fields[1], "bottom" to fields[3]).map { (name, field) ->
            ImmutableMethod(
                PADDING_VALUES_IMPL, name, listOf(), "F", AccessFlags.PUBLIC.value, null, null,
                ImmutableMethodImplementation(2, listOf(ImmutableInstruction22c(Opcode.IGET, 0, 1, field), ImmutableInstruction11x(Opcode.RETURN, 0)), null, null),
            )
        }
        return ImmutableClassDef(PADDING_VALUES_IMPL, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", listOf(PADDING_VALUES), null, null, null, listOf(constructor) + reads)
    }

    /**
     * Instagram's PaddingValues for the Compose chat list, as [type]: built from a Density and two lambdas. `bottom()`
     * reads its lambda into v1 (this in v2), `const/4 v0, 0`, branches over a `neg-float v0, v0` onto `return v0`;
     * `top()` answers 0.
     */
    private fun composePadding(type: String): ClassDef {
        val lambda = ImmutableFieldReference(type, "lower", LAMBDA)
        val constructor = ImmutableMethod(
            type, "<init>", listOf("Lfixture/Density;", LAMBDA, LAMBDA).map { ImmutableMethodParameter(it, null, null) }, "V",
            AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value, null, null,
            ImmutableMethodImplementation(4, listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)), null, null),
        )
        // iget-object (2 units), const/4 (1), the branch at address 3 over neg-float (1) onto the return at address 6.
        val bottom = ImmutableMethod(
            type, "bottom", listOf(), "F", AccessFlags.PUBLIC.value, null, null, ImmutableMethodImplementation(3, listOf(
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 1, 2, lambda),
                ImmutableInstruction11n(Opcode.CONST_4, 0, 0),
                ImmutableInstruction21t(Opcode.IF_EQZ, 1, 3),
                ImmutableInstruction12x(Opcode.NEG_FLOAT, 0, 0),
                ImmutableInstruction11x(Opcode.RETURN, 0),
            ), null, null),
        )
        val top = ImmutableMethod(
            type, "top", listOf(), "F", AccessFlags.PUBLIC.value, null, null,
            ImmutableMethodImplementation(2, listOf(ImmutableInstruction11n(Opcode.CONST_4, 0, 0), ImmutableInstruction11x(Opcode.RETURN, 0)), null, null),
        )
        return ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", listOf(PADDING_VALUES), null, null, null, listOf(constructor, bottom, top))
    }

    @Test
    fun everyDeclaredBundleHooksItsChatPadding() {
        var checked = 0
        for (version in AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                hooks(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    @Test
    fun everyOtherBuildHooksItsChatPadding() {
        for (base in Fixtures.otherBuilds()) hooks(base, base.parentFile.name)
    }

    /** Sites found but no hooks in the extension refuses under the patch's name, and no sites changes nothing. */
    @Test
    fun withoutTheHooksItRefuses() {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(listOf(setterClass(), chat())).let { _ -> keepChatPadding() } }
        assertTrue(failure.message, failure.message!!.startsWith("Glass in chats"))
        val none = PatchContexts.of(listOf(setterClass(), ImmutableClassDef.of(ExtensionDex.classDef(GLASS_TOP_BAR))))
        assertNull(findChatPadding())
        keepChatPadding()
    }

    /**
     * The helper's bottom goes through the hook right before its setPadding call, and the chat's read of the list's
     * padding right after its move-result. A read something jumps past isn't hooked.
     */
    @Test
    fun theHelperAndTheReadGoThroughTheHooks() {
        val context = PatchContexts.of(listOf(setterClass(), chat(), ImmutableClassDef.of(ExtensionDex.classDef(GLASS_TOP_BAR))))
        val sites = findChatPadding()
        assertNotNull(sites)
        assertEquals(listOf("bottom", 6, 3, 4), sites!!.setter.let { listOf(it.method.name, it.call, it.view, it.bottom) })
        assertEquals(listOf("pad", 2, 0, 1), sites.read.let { listOf(it.method.name, it.result, it.list, it.value) })

        keepChatPadding()

        val setter = context.mutableClassDefBy(PAD).methods.single().code()
        assertEquals("the hook before setPadding", listOf(6), setter.indices.filter { setter[it].named(SET_BOTTOM_PADDING) })
        assertEquals("the view and the padding", listOf(3, 2), (setter[6] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })
        assertEquals("its answer is the padding", listOf(Opcode.MOVE_RESULT, 4), listOf(setter[7].opcode, (setter[7] as OneRegisterInstruction).registerA))
        assertEquals("setPadding takes it", 4, (setter[8] as FiveRegisterInstruction).registerG)

        val methods = context.mutableClassDefBy(CHAT).methods.associateBy { it.name }
        val pad = methods.getValue("pad").code()
        assertEquals("the hook after the read", listOf(3), pad.indices.filter { pad[it].named(READ_BOTTOM_PADDING) })
        assertEquals("the list and the read", listOf(0, 1), (pad[3] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) })
        assertEquals("its answer is the read", listOf(Opcode.MOVE_RESULT, 1), listOf(pad[4].opcode, (pad[4] as OneRegisterInstruction).registerA))
        assertTrue("jumped past: no hook", methods.getValue("jumped").code().none { it.named(READ_BOTTOM_PADDING) })
    }

    /**
     * The one helper both of a chat's padding callers hand the message list to gets its hook right before its
     * setPadding, and the one read of the list's padding gets its hook right after, each with Instagram's code
     * around it kept.
     */
    private fun hooks(bundle: File, label: String) {
        val context = PatchContexts.of(paddingClasses(bundle) + ImmutableClassDef.of(ExtensionDex.classDef(GLASS_TOP_BAR)))
        val sites = findChatPadding()
        assertNotNull("$label: the chat's padding", sites)
        val setter = sites!!.setter
        val read = sites.read
        val setterBefore = setter.method.code()
        val readBefore = read.method.code()
        val setterRef = "${setter.method.definingClass}->${setter.method.name}(Landroid/view/View;I)V"
        assertTrue("$label: the read's method calls the helper", readBefore.any { it.named(setterRef) })
        assertEquals("$label: the read is the list's padding", "Landroid/view/View;->getPaddingBottom()I", (readBefore[read.result - 1] as ReferenceInstruction).reference.toString())

        keepChatPadding()

        val setterAfter = context.mutate(setter.method).code()
        assertEquals("$label: one hook, before setPadding", listOf(setter.call), setterAfter.indices.filter { setterAfter[it].named(SET_BOTTOM_PADDING) })
        assertEquals("$label: the view and the padding", listOf(setter.view, 2), (setterAfter[setter.call] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })
        assertEquals("$label: setPadding takes the answer", setter.bottom, (setterAfter[setter.call + 2] as FiveRegisterInstruction).registerG)
        assertEquals("$label: the helper's own code around it", setterBefore.kinds(), setterAfter.filterIndexed { at, _ -> at != setter.call && at != setter.call + 1 }.kinds())

        val readAfter = context.mutate(read.method).code()
        assertEquals("$label: one hook, after the read", listOf(read.result + 1), readAfter.indices.filter { readAfter[it].named(READ_BOTTOM_PADDING) })
        assertEquals("$label: its answer is the read", read.value, (readAfter[read.result + 2] as OneRegisterInstruction).registerA)
        assertEquals("$label: the chat's own code around it", readBefore.kinds(), readAfter.filterIndexed { at, _ -> at != read.result + 1 && at != read.result + 2 }.kinds())
    }

    /** The bundle's classes reading a message list from a field, and those with a static (View, int) method calling setPadding. */
    private fun paddingClasses(bundle: File): List<ClassDef> {
        val found = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                val readsList = classDef.methods.any { method ->
                    method.code().any { it.opcode == Opcode.IGET_OBJECT && ((it as ReferenceInstruction).reference as FieldReference).type == MESSAGE_LIST }
                }
                val sets = classDef.methods.any { method ->
                    AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.map(Any::toString) == listOf("Landroid/view/View;", "I") &&
                        method.code().any { it.named("Landroid/view/View;->setPadding(IIII)V") }
                }
                if (readsList || sets) found += ImmutableClassDef.of(classDef)
            }
        }
        return found
    }

    private fun BytecodePatchContext.mutate(method: Method) = mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
    }

    /**
     * Instagram's helper: `bottom(View, int)`, five registers, the view in v3 and the padding in v4, keeping the
     * left, top and right padding: three reads with their move-results, then `setPadding {v3, v2, v1, v0, v4}`.
     */
    private fun setterClass(): ClassDef {
        val code = listOf(
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 3, 0, 0, 0, 0, viewCall("getPaddingLeft", listOf(), "I")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 2),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 3, 0, 0, 0, 0, viewCall("getPaddingTop", listOf(), "I")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 1),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 3, 0, 0, 0, 0, viewCall("getPaddingRight", listOf(), "I")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 5, 3, 2, 1, 0, 4, viewCall("setPadding", listOf("I", "I", "I", "I"), "V")),
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        val method = ImmutableMethod(
            PAD, "bottom", listOf("Landroid/view/View;", "I").map { ImmutableMethodParameter(it, null, null) }, "V",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, ImmutableMethodImplementation(5, code, null, null),
        )
        return ImmutableClassDef(PAD, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, listOf(method))
    }

    /**
     * A chat: pad reads the list from its field into v0, reads its bottom padding into v1, pads it through the
     * helper and keeps the newest message in view, `iget-object v0, p0, list; getPaddingBottom {v0}; move-result v1;
     * bottom {v0, p1}; newest {v0, v1}; return-void`; jumped branches past the read onto the call after it.
     */
    private fun chat(): ClassDef {
        val list = ImmutableFieldReference(CHAT, "list", MESSAGE_LIST)
        val paddingBottom = viewCall("getPaddingBottom", listOf(), "I")
        val pad = listOf(
            ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 3, list),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 0, 0, 0, 0, 0, paddingBottom),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 1),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 2, 0, 4, 0, 0, 0, BOTTOM),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 2, 0, 1, 0, 0, 0, NEWEST),
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        // iget-object (2 units) then the branch at address 2, over the read (3) and its move-result (1) to address 8.
        val jumped = listOf(
            ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 3, list),
            ImmutableInstruction21t(Opcode.IF_EQZ, 4, 6),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 0, 0, 0, 0, 0, paddingBottom),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 1),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 2, 0, 4, 0, 0, 0, BOTTOM),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 2, 0, 1, 0, 0, 0, NEWEST),
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        val methods = listOf(pad to "pad", jumped to "jumped").map { (code, name) ->
            ImmutableMethod(
                CHAT, name, listOf(ImmutableMethodParameter("I", null, null)), "V",
                AccessFlags.PUBLIC.value, null, null, ImmutableMethodImplementation(5, code, null, null),
            )
        }
        return ImmutableClassDef(CHAT, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, methods)
    }

    private fun viewCall(name: String, parameters: List<String>, returnType: String) =
        ImmutableMethodReference("Landroid/view/View;", name, parameters, returnType)

    private fun Instruction.named(reference: String) = (this as? ReferenceInstruction)?.reference?.toString() == reference

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    /** The opcodes, payload alignment nops left out and widened gotos read as gotos: an insert can change either. */
    private fun List<Instruction>.kinds() = filter { it.opcode != Opcode.NOP }.map {
        when (it.opcode) {
            Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
            else -> it.opcode
        }
    }

    private companion object {
        const val PAD = "Lfixture/Pad;"
        const val CHAT = "Lfixture/Chat;"
        val BOTTOM = ImmutableMethodReference(PAD, "bottom", listOf("Landroid/view/View;", "I"), "V")
        val NEWEST = ImmutableMethodReference("Lfixture/Keep;", "newest", listOf("Landroidx/recyclerview/widget/RecyclerView;", "I"), "V")
        const val OWNER = "Lfixture/ChatPadding;"
        const val PADDING_VALUES = "Lfixture/PaddingValues;"
        const val LAMBDA = "Lkotlin/jvm/functions/Function0;"
    }
}
