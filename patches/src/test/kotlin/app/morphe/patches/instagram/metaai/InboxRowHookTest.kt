/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.metaai

import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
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
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.ArrayPayload
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction12x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction3rc
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class InboxRowHookTest {
    /** The threads section's row builder reads the model from its own field (LX/07MK;->A05 on 386614099). */
    @Test
    fun oneLocalFilterKeepsTheNativeListsStateAndRowRegistrationIntact() {
        val classes = listOf(renderer(), callback(), threadsSection(), factory())
        val context = PatchContexts.of(classes)
        val site = findOptionalInboxRow()
        assertEquals(listOf(THREADS, "rows", "Ljava/util/List;"), listOf(site.type, site.name, site.returnType))
        holdOptionalInboxRow(site)
        assertGuard(context.method(site), site)
        assertNativeMethods(classes, context, site)
    }

    @Test fun duplicateRenderersRefuseBeforeMutation() = refuses(extra = renderer("Lfixture/OtherRenderer;"))
    @Test fun aSecondItemHandingAnotherModelRefusesBeforeMutation() = refuses(extra = callback("Lfixture/OtherItem;", cast = ORDINARY))

    /** The renderer is called from two item lambdas, one moving the cast row into the argument's register (0zsn and 07Wr on 386614099). */
    @Test
    fun twoItemsHandingTheModelBothFindTheRow() {
        val context = PatchContexts.of(listOf(renderer(), callback(), callback("Lfixture/OtherItem;", castRegister = 0, moved = true), threadsSection()))
        assertEquals(THREADS, findOptionalInboxRow().type)
    }
    @Test fun anItemWithAnotherModelRefusesBeforeMutation() = refuses(replace = callback(cast = ORDINARY))
    @Test fun anItemCastingAnotherRendererArgumentRefusesBeforeMutation() = refuses(replace = callback(castRegister = 5))
    @Test fun anItemCallingAnotherRendererRefusesBeforeMutation() = refuses(replace = callback(render = "Lfixture/OtherRenderer;"))
    @Test fun aSecondSectionReadingTheModelRefusesBeforeMutation() = refuses(extra = threadsSection("Lfixture/OtherThreads;"))
    @Test fun aFieldReadOfAnotherRowRefusesBeforeMutation() = refuses(replace = threadsSection(model = ORDINARY))
    @Test fun aSectionModelReadOfAnotherClassRefusesBeforeMutation() = refuses(replace = threadsSection(owner = "Lfixture/Elsewhere;"))
    @Test fun aBranchIntoTheFreshReadsChecksRefusesBeforeMutation() = refuses(replace = threadsSection(jumpIn = true))
    @Test fun aNullCheckOfAnotherRegisterRefusesBeforeMutation() = refuses(replace = threadsSection(nullRegister = 2))
    @Test fun anEligibilityReadOnAnotherRowRefusesBeforeMutation() = refuses(replace = threadsSection(eligibilityReceiver = 3))
    @Test fun aBranchTestingAnotherEligibilityResultRefusesBeforeMutation() = refuses(replace = threadsSection(eligibilityTest = 3))
    @Test fun anIneligibleRowBypassingTheNullResetRefusesBeforeMutation() = refuses(replace = threadsSection(ineligible = ":kept"))
    @Test fun aNullPathClearingAnotherLocalRefusesBeforeMutation() = refuses(replace = threadsSection(cleared = 2))
    @Test fun aNullPathUsingANonNullConstantRefusesBeforeMutation() = refuses(replace = threadsSection(zero = 1))
    @Test fun anInsertionNotGuardedByTheOptionalRowRefusesBeforeMutation() = refuses(replace = threadsSection(guarded = false))
    @Test fun anInsertionNullBranchThatStillAddsTheRowRefusesBeforeMutation() = refuses(replace = threadsSection(guardTarget = ":insert"))

    /** 386614099's section also hands the model to a method of its own that adds it (07MK.A02 at 383). */
    @Test
    fun aRowHandedToAMethodAddingItIsFound() {
        val classes = listOf(renderer(), callback(), threadsSection(helper = true), factory())
        val context = PatchContexts.of(classes)
        val site = findOptionalInboxRow()
        assertEquals(listOf(THREADS, "rows"), listOf(site.type, site.name))
        holdOptionalInboxRow(site)
        assertGuard(context.method(site), site)
        assertNativeMethods(classes, context, site)
    }

    @Test fun aRowHandedToAMethodThatNeverAddsItRefusesBeforeMutation() = refuses(replace = threadsSection(helper = true, helperAdds = false))

    @Test
    fun extensionMarkersDoNotDuplicateTheNativeDiscovery() {
        val context = PatchContexts.of(listOf(renderer(), callback(), threadsSection(),
            renderer("Lapp/hushgram/extension/instagram/metaai/Probe;")))
        assertEquals(THREADS, findOptionalInboxRow().type)
    }

    @Test
    fun guardVerificationRejectsMissingDuplicateWrongRegisterAndWrongCastMutants() {
        val context = PatchContexts.of(listOf(renderer(), callback(), threadsSection()))
        val site = findOptionalInboxRow()
        holdOptionalInboxRow(site)
        val code = context.method(site).code()
        val at = site.read + 1
        val reference = (code[at] as ReferenceInstruction).reference as MethodReference
        val wrongRegister = code.toMutableList().also { it[at] = ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE, 2, 1, reference) }
        val wrongCast = code.toMutableList().also { it[at + 2] = ImmutableInstruction21c(Opcode.CHECK_CAST, 1, ImmutableTypeReference(ORDINARY)) }
        for (mutant in listOf(code.take(at) + code.drop(at + 3), code.take(at) + code.subList(at, at + 3) + code.drop(at), wrongRegister, wrongCast)) {
            assertThrows(AssertionError::class.java) { assertGuard(method(THREADS, "rows", ROWS_PARAMETERS, "Ljava/util/List;", 10, mutant), site) }
        }
    }

    @Test
    fun bodyVerificationRejectsChangingTheOrdinaryListBuilderAfterInjection() {
        val classes = listOf(renderer(), callback(), threadsSection(), factory())
        val context = PatchContexts.of(classes)
        val site = findOptionalInboxRow()
        holdOptionalInboxRow(site)
        val patched = context.method(site)
        val code = patched.code().toMutableList()
        code[14] = ImmutableInstruction10x(Opcode.NOP)
        val original = classes.single { it.type == site.type }.methods.single { it.name == site.name }
        val changed = method(THREADS, "rows", ROWS_PARAMETERS, "Ljava/util/List;", patched.implementation!!.registerCount, code)
        assertThrows(AssertionError::class.java) { assertNativeBody(original, changed, site) }
    }

    /** Every retained native branch and ordinary sibling must survive, including row registration. */
    @Test
    fun eachDeclaredBuildUsesOnlyItsNativeOptionalInboxRow() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
            builds(bundle, bundle.name)
            checked++
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /** The same checks on every other build of the version, each compiled on its own. */
    @Test
    fun eachOtherBuildUsesOnlyItsNativeOptionalInboxRowToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, label: String) {
        val holders = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex -> for (owner in dex.classes) {
            if (owner.methods.any { method -> method.code().any { instruction ->
                ((instruction as? ReferenceInstruction)?.reference as? StringReference)?.string == INBOX_ROW_NAME
            } }) holders += ImmutableClassDef.of(owner)
        } }
        // The renderer's callers load none of these strings.
        val renderers = holders.mapTo(HashSet()) { it.type }
        FixtureDex.forEach(bundle) { dex -> for (owner in dex.classes) {
            if (holders.none { it.type == owner.type } && owner.methods.any { method -> method.code().any { instruction ->
                ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.definingClass in renderers
            } }) holders += ImmutableClassDef.of(owner)
        } }
        // The threads section reads the model from a field of its own and holds none of the strings;
        // the method it hands the model to for adding is its own too.
        val models = holders.filter { it.type in renderers }.flatMap { it.methods }
            .filter { method -> method.parameterTypes.size == 6 && method.code().any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == INBOX_ROW_NAME } }
            .map { it.parameterTypes[3].toString() }.toSet()
        FixtureDex.forEach(bundle) { dex -> for (owner in dex.classes) {
            if (holders.none { it.type == owner.type } && owner.methods.any { method -> method.code().any {
                it.opcode == Opcode.IGET_OBJECT && ((it as ReferenceInstruction).reference as FieldReference).type in models
            } }) holders += ImmutableClassDef.of(owner)
        } }
        val context = PatchContexts.of(holders)
        val site = findOptionalInboxRow()
        // Include native factories that register the model without retained source strings.
        FixtureDex.forEach(bundle) { dex -> for (owner in dex.classes) {
            if (holders.none { it.type == owner.type } && owner.methods.any { method -> method.code().any {
                it.opcode == Opcode.CONST_CLASS && it.referenceText() == site.model
            } }) holders += ImmutableClassDef.of(owner)
        } }
        val fullContext = PatchContexts.of(holders)
        val fullSite = findOptionalInboxRow()
        assertEquals("$label: the threads section's row builder", site.type, fullSite.type)
        holdOptionalInboxRow(fullSite)
        assertGuard(fullContext.method(fullSite), fullSite)
        assertNativeMethods(holders, fullContext, fullSite)
    }

    private fun refuses(extra: ClassDef? = null, replace: ClassDef? = null) {
        val classes = listOf(renderer(), callback(), threadsSection(), factory()).map { if (it.type == replace?.type) replace else it } + listOfNotNull(extra)
        val context = PatchContexts.of(classes)
        assertThrows(PatchException::class.java) { findOptionalInboxRow() }
        for (owner in classes) for (method in owner.methods) {
            val patched = context.mutableClassDefBy(owner.type).methods.single { it.name == method.name && it.parameterTypes == method.parameterTypes }
            assertEquals("discovery changed ${method.name}", method.code().map { it.key() }, patched.code().map { it.key() })
        }
    }

    private fun assertGuard(method: Method, site: InboxRowSite) {
        val code = method.code()
        val at = site.read + 1
        assertEquals(1, code.count { it.referenceText() == INBOX_ROW })
        assertEquals(Opcode.IGET_OBJECT, code[site.read].opcode)
        assertEquals(site.model, ((code[site.read] as ReferenceInstruction).reference as FieldReference).type)
        assertEquals(Opcode.INVOKE_STATIC_RANGE, code[at].opcode)
        assertEquals(INBOX_ROW, code[at].referenceText())
        assertEquals(site.register, (code[at] as RegisterRangeInstruction).startRegister)
        assertEquals(1, (code[at] as RegisterRangeInstruction).registerCount)
        assertEquals(Opcode.MOVE_RESULT_OBJECT, code[at + 1].opcode)
        assertEquals(site.register, (code[at + 1] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.CHECK_CAST, code[at + 2].opcode)
        assertEquals(site.register, (code[at + 2] as OneRegisterInstruction).registerA)
        assertEquals(site.model, code[at + 2].referenceText())
        assertEquals(Opcode.IF_EQZ, code[at + 3].opcode)
        assertEquals(site.register, (code[at + 3] as OneRegisterInstruction).registerA)
    }

    private fun assertNativeMethods(classes: List<ClassDef>, context: BytecodePatchContext, site: InboxRowSite) {
        for (owner in classes) {
            val patchedOwner = context.mutableClassDefBy(owner.type)
            assertEquals(owner.methods.count(), patchedOwner.methods.size)
            for (original in owner.methods) {
                val patched = patchedOwner.methods.single { it.name == original.name && it.parameterTypes == original.parameterTypes && it.returnType == original.returnType }
                if (owner.type == site.type && original.name == site.name && original.parameterTypes.map(CharSequence::toString) == site.parameters) {
                    assertNativeBody(original, patched, site)
                } else {
                    assertEquals("ordinary sibling ${original.name}", original.code().map { it.key() }, patched.code().map { it.key() })
                }
            }
        }
    }

    private fun assertNativeBody(original: Method, patched: Method, site: InboxRowSite) {
        val before = original.code()
        val after = patched.code()
        val at = site.read + 1
        val native = after.take(at) + after.drop(at + 3)
        assertEquals("native register frame", original.implementation!!.registerCount, patched.implementation!!.registerCount)
        assertEquals("all native operations and their data", before.map { it.key(offset = false) }, native.map { it.key(offset = false) })
        for (index in before.indices) if (before[index] is OffsetInstruction) {
            val patchedIndex = if (index < at) index else index + 3
            val target = after.target(patchedIndex)
            assertTrue("native branch enters the injected guard", target !in at until at + 3)
            val nativeTarget = if (target < at) target else target - 3
            assertEquals("native branch $index", before.target(index), nativeTarget)
        }
    }

    private companion object {
        const val MODEL = "Lfixture/HatchRow;"
        const val ORDINARY = "Lfixture/OrdinaryRow;"
        const val RENDER = "Lfixture/HatchRenderer;"
        const val ITEM = "Lfixture/HatchItem;"
        const val THREADS = "Lfixture/ThreadsSection;"
        val ROWS_PARAMETERS = listOf("Lfixture/Params;")

        fun renderer(type: String = RENDER): ClassDef = clazz(type, listOf(method(type, "render", listOf("Lfixture/Compose;", "Lfixture/Modifier;", "Lfixture/Callback;", MODEL, "I", "I"), "V", 6,
            listOf(ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(INBOX_ROW_NAME)), ImmutableInstruction10x(Opcode.RETURN_VOID)))))

        /** An item calling the renderer with the row cast in [castRegister], copied into the row argument (v3) when [moved]. */
        fun callback(type: String = ITEM, cast: String = MODEL, render: String = RENDER, castRegister: Int = 3, moved: Boolean = false): ClassDef =
            clazz(type, listOf(method(type, "renderItem", listOf("Ljava/lang/Object;"), "V", 6, listOfNotNull(
                ImmutableInstruction21c(Opcode.CHECK_CAST, castRegister, ImmutableTypeReference(cast)),
                if (moved) ImmutableInstruction12x(Opcode.MOVE_OBJECT, 3, castRegister) else null,
                ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE, 0, 6, ImmutableMethodReference(render, "render", listOf("Lfixture/Compose;", "Lfixture/Modifier;", "Lfixture/Callback;", MODEL, "I", "I"), "V")),
                ImmutableInstruction10x(Opcode.RETURN_VOID)))))

        /**
         * Shaped like 386614099's threads section (LX/07MK;->A05): the model kept in the section's
         * field, cleared to null when missing or ineligible, and inserted only when set, in place or,
         * with [helper], through a method of the section that adds it unless not [helperAdds].
         */
        fun threadsSection(
            type: String = THREADS, owner: String = type, model: String = MODEL, ineligible: String = ":none", zero: Int = 0,
            guarded: Boolean = true, jumpIn: Boolean = false, nullRegister: Int = 4, eligibilityReceiver: Int = 4,
            eligibilityTest: Int = 0, cleared: Int = 4, guardTarget: String = ":plain", helper: Boolean = false, helperAdds: Boolean = true,
        ): ClassDef {
            val body = listOfNotNull(
                "const/4 v3, $zero",
                "iget-object v0, p1, Lfixture/Params;->items:Ljava/util/List;",
                "invoke-interface { v0 }, Ljava/util/List;->isEmpty()Z",
                "move-result v0",
                if (jumpIn) "if-eqz v0, :eligible" else "if-eqz v0, :none",
                "iget-object v4, p0, $owner->hatch:$model",
                "if-eqz v$nullRegister, :none",
                ":eligible",
                "iget-boolean v0, v$eligibilityReceiver, $MODEL->eligible:Z",
                "if-eqz v$eligibilityTest, $ineligible",
                "goto :kept",
                ":none",
                "move-object v$cleared, v3",
                ":kept",
                "new-instance v5, Ljava/util/ArrayList;",
                "invoke-direct { v5 }, Ljava/util/ArrayList;-><init>()V",
                "if-eqz v4, $guardTarget".takeIf { guarded },
                ":insert",
                if (helper) "invoke-direct { p0, v4, v5 }, $type->insert($MODEL Ljava/util/List;)V"
                else "invoke-virtual { v5, v4 }, Ljava/util/AbstractCollection;->add(Ljava/lang/Object;)Z",
                ":plain",
                "iget-object v0, p1, Lfixture/Params;->items:Ljava/util/List;",
                "invoke-virtual { v5, v0 }, Ljava/util/AbstractCollection;->addAll(Ljava/util/Collection;)Z",
                "return-object v5",
            ).joinToString("\n")
            val rows = MutableMethod(ImmutableMethod(type, "rows", ROWS_PARAMETERS.map { ImmutableMethodParameter(it, null, null) }, "Ljava/util/List;",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, ImmutableMethodImplementation(10, emptyList(), null, null)))
                .apply { addInstructions(0, body) }
            if (!helper) return clazz(type, listOf(ImmutableMethod.of(rows)))
            val adds = if (helperAdds) "invoke-virtual { p2, p1 }, Ljava/util/AbstractCollection;->add(Ljava/lang/Object;)Z"
            else "invoke-virtual { p2 }, Ljava/util/AbstractCollection;->size()I"
            val insert = MutableMethod(ImmutableMethod(type, "insert", listOf(MODEL, "Ljava/util/List;").map { ImmutableMethodParameter(it, null, null) }, "V",
                AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, null, null, ImmutableMethodImplementation(4, emptyList(), null, null)))
                .apply { addInstructions(0, "$adds\nreturn-void") }
            return clazz(type, listOf(ImmutableMethod.of(rows), ImmutableMethod.of(insert)))
        }

        fun factory(): ClassDef = clazz("Lfixture/InboxFactory;", listOf(method("Lfixture/InboxFactory;", "register", emptyList(), "V", 2, listOf(
            ImmutableInstruction21c(Opcode.CONST_CLASS, 0, ImmutableTypeReference(MODEL)),
            call(Opcode.INVOKE_STATIC, listOf(0), "Lfixture/Registry;", "register", listOf("Ljava/lang/Class;"), "V"),
            ImmutableInstruction21c(Opcode.CONST_CLASS, 0, ImmutableTypeReference(ORDINARY)),
            call(Opcode.INVOKE_STATIC, listOf(0), "Lfixture/Registry;", "register", listOf("Ljava/lang/Class;"), "V"),
            ImmutableInstruction10x(Opcode.RETURN_VOID)))))

        fun BytecodePatchContext.method(site: InboxRowSite): Method = mutableClassDefBy(site.type).methods.single { it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters }
        fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
        fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()
        fun Instruction.key(offset: Boolean = true): List<Any?> = listOf(opcode, codeUnits,
            (this as? OneRegisterInstruction)?.registerA, (this as? TwoRegisterInstruction)?.registerB,
            (this as? ThreeRegisterInstruction)?.registerC, (this as? FiveRegisterInstruction)?.let { listOf(it.registerCount, it.registerC, it.registerD, it.registerE, it.registerF, it.registerG) },
            (this as? RegisterRangeInstruction)?.let { listOf(it.startRegister, it.registerCount) },
            (this as? WideLiteralInstruction)?.wideLiteral, if (offset) (this as? OffsetInstruction)?.codeOffset else null,
            (this as? SwitchPayload)?.switchElements?.map { listOf(it.key, it.offset) },
            (this as? ArrayPayload)?.let { listOf(it.elementWidth, it.arrayElements.map { number -> number.toLong() }) }, referenceText())
        fun List<Instruction>.target(index: Int): Int {
            val address = take(index).sumOf { it.codeUnits } + (this[index] as OffsetInstruction).codeOffset
            var current = 0
            for (candidate in indices) {
                if (current == address) return candidate
                current += this[candidate].codeUnits
            }
            throw AssertionError("branch $index has no instruction target")
        }
        fun call(opcode: Opcode, registers: List<Int>, owner: String, name: String, parameters: List<String>, returns: String): Instruction {
            val r = registers + List(5 - registers.size) { 0 }
            return ImmutableInstruction35c(opcode, registers.size, r[0], r[1], r[2], r[3], r[4], ImmutableMethodReference(owner, name, parameters, returns))
        }
        fun clazz(type: String, methods: List<Method>): ClassDef = ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, methods)
        fun method(type: String, name: String, parameters: List<String>, returns: String, registers: Int, code: List<Instruction>): Method = ImmutableMethod(type, name,
            parameters.map { ImmutableMethodParameter(it, null, null) }, returns, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, ImmutableMethodImplementation(registers, code, null, null))
    }
}
