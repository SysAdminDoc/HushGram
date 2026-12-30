/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.glass

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.direct.glass.GLASS_TOP_BAR
import app.morphe.patches.instagram.direct.glass.PADDING_VALUES_IMPL
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #1285: each padding the Messages inbox builds for its Compose list of chats goes to the extension, and the top of
 * every PaddingValuesImpl goes through it, so the inbox's own can take the room the glass gives the chats under its bar.
 */
class InboxListPaddingTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(GLASS_TOP_BAR).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$INBOX_PADDING is not in the extension: $declared", INBOX_PADDING in declared)
        assertTrue("$COMPOSE_TOP_PADDING is not in the extension: $declared", COMPOSE_TOP_PADDING in declared)
    }

    /**
     * Every declared build's inbox list hands its padding over right after building it, through a factory on some
     * builds and the constructor on others, and PaddingValuesImpl's top goes through the hook, Instagram's code kept.
     */
    @Test
    fun everyBuildHooksTheInboxListsPadding() {
        var checked = 0
        for (version in AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                hooks(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
        for (base in Fixtures.otherBuilds()) hooks(base, base.parentFile.name)
    }

    /** A padding from a factory goes to the hook after its move-result, and the top padding through its hook. */
    @Test
    fun aPaddingFromAFactoryGoesThroughTheHooks() {
        val context = PatchContexts.of(listOf(paddingValuesImpl(), inboxList(factory = true, jumped = false), extension()))
        val sites = findInboxPadding()
        assertNotNull(sites)
        assertEquals(listOf("show", 4, 4), sites!!.made.let { listOf(it.method.name, it.at, it.register) })

        roomOverInboxList()

        val list = context.mutableClassDefBy(LIST).methods.single().code()
        assertEquals("the hook right after the move-result", listOf(4), list.indices.filter { list[it].named(INBOX_PADDING) })
        assertEquals("it takes the padding", listOf(1, 4), (list[4] as FiveRegisterInstruction).let { listOf(it.registerCount, it.registerC) })
        assertEquals("then Instagram's list", LIST_SHOW.toString(), (list[5] as ReferenceInstruction).reference.toString())
        assertTheTopGoesThroughTheHook(context)
    }

    /** A padding the constructor builds in the inbox's own code goes to the hook right after the constructor. */
    @Test
    fun aPaddingBuiltInPlaceGoesThroughTheHook() {
        val context = PatchContexts.of(listOf(paddingValuesImpl(), inboxList(factory = false, jumped = false), extension()))
        assertEquals(listOf(4, 4), findInboxPadding()!!.made.let { listOf(it.at, it.register) })

        roomOverInboxList()

        val list = context.mutableClassDefBy(LIST).methods.single().code()
        assertEquals("the hook right after the constructor", listOf(4), list.indices.filter { list[it].named(INBOX_PADDING) })
        assertEquals(4, (list[4] as FiveRegisterInstruction).registerC)
        assertTheTopGoesThroughTheHook(context)
    }

    /** Something jumping to right after the padding leaves the inbox alone, and found without the hooks it refuses. */
    @Test
    fun aJumpOrNoHookLeavesTheInboxAlone() {
        val context = PatchContexts.of(listOf(paddingValuesImpl(), inboxList(factory = true, jumped = true), extension()))
        assertNull(findInboxPadding())
        roomOverInboxList()
        assertTrue(context.mutableClassDefBy(LIST).methods.single().code().none { it.named(INBOX_PADDING) })
        assertTrue(context.mutableClassDefBy(PADDING_VALUES_IMPL).methods.none { method -> method.code().any { it.named(COMPOSE_TOP_PADDING) } })

        PatchContexts.of(listOf(paddingValuesImpl(), inboxList(factory = false, jumped = false)))
        val failure = assertThrows(PatchException::class.java) { roomOverInboxList() }
        assertTrue(failure.message, failure.message!!.startsWith("Glass tab bar"))
    }

    private fun assertTheTopGoesThroughTheHook(context: BytecodePatchContext) {
        val methods = context.mutableClassDefBy(PADDING_VALUES_IMPL).methods.associateBy { it.name }
        val top = methods.getValue("top").code()
        assertEquals("the read, the hook, its answer returned", listOf(Opcode.IGET, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.RETURN), top.map { it.opcode })
        assertTrue(top[1].named(COMPOSE_TOP_PADDING))
        assertEquals("it takes this and the top", listOf(1, 0), (top[1] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) })
        assertEquals(listOf(0, 0), listOf((top[2] as OneRegisterInstruction).registerA, (top[3] as OneRegisterInstruction).registerA))
        assertTrue("the bottom is left alone", methods.getValue("bottom").code().none { it.named(COMPOSE_TOP_PADDING) })
    }

    /** The bundle's inbox list and PaddingValuesImpl, the hooks on the one place and the top padding found. */
    private fun hooks(bundle: File, label: String) {
        val found = FixtureDex.classesLoadingAny(bundle, setOf(INBOX_LIST_TAG, INBOX_LIST_NAME)) { it.type == PADDING_VALUES_IMPL }
        val context = PatchContexts.of(found + extension())
        val sites = findInboxPadding()
        assertNotNull("$label: the inbox list's padding", sites)
        val made = sites!!.made
        val before = made.method.code()
        val maker = before[made.at - 1].let { if (it.opcode == Opcode.MOVE_RESULT_OBJECT) before[made.at - 2] else it }
        val called = (maker as ReferenceInstruction).reference.toString()
        assertTrue("$label: a PaddingValuesImpl built there, $called", called.endsWith(")$PADDING_VALUES_IMPL") || called.startsWith("$PADDING_VALUES_IMPL-><init>"))
        val topBefore = sites.top.method.code()
        val read = topBefore[0] as TwoRegisterInstruction

        roomOverInboxList()

        val after = context.mutate(made.method).code()
        assertEquals("$label: one hook, right after the padding is built", listOf(made.at), after.indices.filter { after[it].named(INBOX_PADDING) })
        val hook = after[made.at]
        val taken = (hook as? FiveRegisterInstruction)?.registerC ?: (hook as RegisterRangeInstruction).startRegister
        assertEquals("$label: it takes the padding", made.register, taken)
        assertEquals("$label: the list's own code around it", before.kinds(), after.filterIndexed { at, _ -> at != made.at }.kinds())

        val top = context.mutate(sites.top.method).code()
        assertEquals("$label: the top read, the hook, its answer returned", listOf(Opcode.IGET, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.RETURN), top.map { it.opcode })
        assertTrue("$label: the top's hook", top[1].named(COMPOSE_TOP_PADDING))
        assertEquals("$label: it takes this and the top", listOf(read.registerB, read.registerA), (top[1] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) })
    }

    private fun extension(): ClassDef = ImmutableClassDef.of(ExtensionDex.classDef(GLASS_TOP_BAR))

    /**
     * Compose's PaddingValuesImpl(start, top, end, bottom): its constructor keeps each float in a field, `top()` and
     * `bottom()` read theirs into v0 from this in v1 and return it.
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
     * The inbox's list: `show(float, float)` loads the tag and the name into v0 and v1 and builds the padding in v4 from
     * the floats in v2 and v3, through a factory and its move-result with [factory], else `new-instance` and the
     * constructor, then hands it to Instagram's list. With [jumped], a branch on v2 lands right after the padding.
     */
    private fun inboxList(factory: Boolean, jumped: Boolean): ClassDef {
        val built: List<ImmutableInstruction> = if (factory) {
            listOf(
                ImmutableInstruction35c(Opcode.INVOKE_STATIC, 2, 2, 3, 0, 0, 0, ImmutableMethodReference("Lfixture/Pads;", "make", listOf("F", "F"), PADDING_VALUES_IMPL)),
                ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 4),
            )
        } else {
            listOf(
                ImmutableInstruction21c(Opcode.NEW_INSTANCE, 4, ImmutableTypeReference(PADDING_VALUES_IMPL)),
                ImmutableInstruction35c(Opcode.INVOKE_DIRECT, 5, 4, 2, 3, 2, 3, ImmutableMethodReference(PADDING_VALUES_IMPL, "<init>", List(4) { "F" }, "V")),
            )
        }
        // The branch (2 units) sits at address 4 after the two const-strings, over the factory (3) and its move-result (1).
        val jump: List<ImmutableInstruction> = if (jumped) listOf(ImmutableInstruction21t(Opcode.IF_EQZ, 2, 6)) else emptyList()
        val code = listOf(
            ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(INBOX_LIST_TAG)),
            ImmutableInstruction21c(Opcode.CONST_STRING, 1, ImmutableStringReference(INBOX_LIST_NAME)),
        ) + jump + built + listOf(
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 3, 4, 0, 1, 0, 0, LIST_SHOW),
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        val method = ImmutableMethod(
            LIST, "show", listOf("F", "F").map { ImmutableMethodParameter(it, null, null) }, "V",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, ImmutableMethodImplementation(5, code, null, null),
        )
        return ImmutableClassDef(LIST, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, listOf(method))
    }

    private fun BytecodePatchContext.mutate(method: Method) = mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
    }

    private fun Instruction.named(reference: String) = (this as? ReferenceInstruction)?.reference?.toString() == reference

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    /** The opcodes, payload alignment nops left out and widened gotos read as gotos: an insert can change either. */
    private fun List<Instruction>.kinds() = filter { it.opcode != Opcode.NOP }.map {
        when (it.opcode) {
            Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
            else -> it.opcode
        }
    }

    private companion object {
        const val LIST = "Lfixture/InboxList;"
        const val PADDING_VALUES = "Lfixture/PaddingValues;"
        val LIST_SHOW = ImmutableMethodReference("Lfixture/List;", "show", listOf(PADDING_VALUES_IMPL, "Ljava/lang/String;", "Ljava/lang/String;"), "V")
    }
}
