/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tapvolume

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #1126: the Reels long press sheet's onViewCreated hands its view to LongPressSheetSlide first. */
class LongPressSheetSlideHookTest {
    private val view = "Landroid/view/View;"
    private val bundleType = "Landroid/os/Bundle;"
    private val sheet = "Lfixture/LongPressSheet;"
    private val other = "Lfixture/OtherSheet;"

    /** The hook the patch writes is in the LongPressSheetSlide the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(LONG_PRESS_SHEET_SLIDE).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { it.name + it.parameterTypes.joinToString("", "(", ")") + it.returnType }
        assertTrue("$LONG_PRESS_SHEET_SHOWN is not in the extension: $declared", LONG_PRESS_SHEET_SHOWN.substringAfter("->") in declared)
    }

    /**
     * The fragment whose module name is the sheet's gets the call first in its onViewCreated, with the view, and
     * keeps its own code after it; a fragment naming another module, and a class that only loads the name, are left alone.
     */
    @Test
    fun theSheetsOnViewCreatedHandsItsViewOverFirst() {
        val classes = classes()
        val patch = PatchContexts.of(classes)
        val found = patch.findLongPressSheetView()
        assertNotNull("the stand-in sheet", found)
        assertEquals(sheet, found!!.definingClass)
        val stock = classes.associate { it.type to it.methods.associate { method -> method.key() to method.code() } }
        patch.applyLongPressSheetSlide(found)
        patch.viewCreated(sheet).assertHandsOverFirst(sheet, stock.getValue(sheet).getValue(VIEW_CREATED_KEY))
        for (owner in classes) {
            for (method in patch.mutableClassDefBy(owner.type).methods) {
                if (owner.type == sheet && method.key() == VIEW_CREATED_KEY) continue
                assertStockKept("${owner.type}->${method.name}", stock.getValue(owner.type).getValue(method.key()), method.code())
            }
        }
    }

    /** A sheet whose onViewCreated something jumps back to the start of isn't hooked: no hook at a branch target. */
    @Test
    fun aJumpToTheStartLeavesTheSheetAlone() {
        assertNull(PatchContexts.of(classes(jumpToStart = true)).findLongPressSheetView())
    }

    /** With no fragment answering the module name, nothing is found and nothing changes. */
    @Test
    fun noSheetFragmentFindsNothing() {
        assertNull(PatchContexts.of(classes(moduleName = false)).findLongPressSheetView())
    }

    /** In each declared build the sheet's onViewCreated is found and starts with the hook, its own code kept after it. */
    @Test
    fun eachDeclaredBuildHandsTheSheetsViewOver() {
        for (bundle in bundles()) {
            val name = bundle.label()
            val patch = PatchContexts.of(FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, LONG_PRESS_SHEET_MODULE)))
            val found = patch.findLongPressSheetView()
            assertNotNull("$name: the long press sheet's onViewCreated", found)
            val stock = found!!.code()
            patch.applyLongPressSheetSlide(found)
            patch.viewCreated(found.definingClass).assertHandsOverFirst("$name: ${found.definingClass}", stock)
        }
    }

    /**
     * What scripts/injected-mutation-contracts.txt picks for the hook, the instance (View, Bundle)V of a class holding
     * the module name, is on every declared build the method the patch hooks and nothing else.
     */
    @Test
    fun theContractRulePicksTheHookedMethodAlone() {
        for (bundle in bundles()) {
            val name = bundle.label()
            val hooked = PatchContexts.of(FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, LONG_PRESS_SHEET_MODULE)))
                .findLongPressSheetView()!!.id()
            val picked = FixtureDex.classesHolding(bundle, LONG_PRESS_SHEET_MODULE).flatMap { it.methods }.filter {
                !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
                    it.parameterTypes.map(Any::toString) == listOf(view, bundleType) && it.implementation != null
            }.map { it.id() }
            assertEquals("$name: the rule picks the hooked onViewCreated alone", listOf(hooked), picked)
        }
    }

    private fun bundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("every declared build", Fixtures.BUILDS, bundles.size)
        return bundles
    }

    private fun File.label(): String = if (extension == "apk") parentFile.name else name

    private fun Method.id(): String = "$definingClass->$name"

    private fun BytecodePatchContext.viewCreated(owner: String): MutableMethod =
        mutableClassDefBy(owner).methods.single { it.key() == VIEW_CREATED_KEY && it.returnType == "V" }

    /** onViewCreated starts with the hook handed the view through the range form, and the rest is the stock code. */
    private fun MutableMethod.assertHandsOverFirst(what: String, stock: List<Instruction>) {
        val code = code()
        assertEquals("$what: the hook comes first", Opcode.INVOKE_STATIC_RANGE, code[0].opcode)
        assertEquals("$what: the hook", LONG_PRESS_SHEET_SHOWN, code[0].reference().toString())
        val registers = implementation!!.registerCount
        val range = code[0] as RegisterRangeInstruction
        assertEquals("$what: the view, its first parameter", listOf(registers - 2), (range.startRegister until range.startRegister + range.registerCount).toList())
        assertStockKept(what, stock, code.drop(1))
    }

    private fun assertStockKept(what: String, stock: List<Instruction>, kept: List<Instruction>) {
        fun kinds(code: List<Instruction>) = code.map { it.opcode.kind() to it.reference()?.toString() }.filter { it.first != Opcode.NOP }
        assertEquals("$what: Instagram's own code is kept", kinds(stock), kinds(kept))
    }

    private fun Opcode.kind(): Opcode = if (this == Opcode.GOTO_16 || this == Opcode.GOTO_32) Opcode.GOTO else this

    // ---- a stand-in shaped like Instagram 460's ------------------------------------------------

    /**
     * The sheet's fragment, whose getModuleName answers the sheet's module name and whose onViewCreated reads the
     * view; a fragment of another module with its own onViewCreated; and the module-name map, which loads the
     * sheet's name with no onViewCreated.
     */
    private fun classes(jumpToStart: Boolean = false, moduleName: Boolean = true): List<ClassDef> {
        val named = if (moduleName) LONG_PRESS_SHEET_MODULE else "some_other_sheet"
        val fragment = classDef(sheet, listOf(
            method(sheet, "getModuleName", emptyList(), "Ljava/lang/String;", 1, """
                const-string v0, "$named"
                return-object v0
            """),
            method(sheet, "onViewCreated", listOf(view, bundleType), "V", 2, """
                ${if (jumpToStart) ":start" else ""}
                invoke-virtual { p1 }, $view->getWidth()I
                move-result v0
                ${if (jumpToStart) "if-eqz v0, :start" else ""}
                const/4 v1, 0x0
                return-void
            """),
        ))
        val otherFragment = classDef(other, listOf(
            method(other, "getModuleName", emptyList(), "Ljava/lang/String;", 1, """
                const-string v0, "clips_viewer"
                return-object v0
            """),
            method(other, "onViewCreated", listOf(view, bundleType), "V", 0, "return-void"),
        ))
        val map = classDef("Lfixture/ModuleNames;", listOf(
            method("Lfixture/ModuleNames;", "names", emptyList(), "V", 1, """
                const-string v0, "$LONG_PRESS_SHEET_MODULE"
                return-void
            """),
        ))
        return listOf(fragment, otherFragment, map)
    }

    private fun method(owner: String, name: String, parameters: List<String>, returns: String, registers: Int, body: String): Method {
        val total = registers + 1 + parameters.size
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, AccessFlags.PUBLIC.value, null, null,
                ImmutableMethodImplementation(total, emptyList(), null, null),
            ),
        )
        mutable.addInstructionsWithLabels(0, body.trimIndent())
        return ImmutableMethod.of(mutable)
    }

    private fun classDef(type: String, methods: List<Method>): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, emptyList(), methods)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Method.key(): String = name + parameterTypes.joinToString("", "(", ")")

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference

    private companion object {
        const val VIEW_CREATED_KEY = "onViewCreated(Landroid/view/View;Landroid/os/Bundle;)"
    }
}
