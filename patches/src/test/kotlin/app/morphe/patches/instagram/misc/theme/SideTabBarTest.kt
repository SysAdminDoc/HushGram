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
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction31i
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A tablet's strip of tabs down the side goes through the extension as it's found in its layout (#1250). */
class SideTabBarTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(SIDE_TAB_BAR).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$PAINT_SIDE_TAB_BAR is not in the extension: $declared", PAINT_SIDE_TAB_BAR in declared)
    }

    @Test
    fun everyDeclaredBuildHooksItsSideTabBar() {
        var checked = 0
        for (version in AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                hooks(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /**
     * The strip found where a View finds it and casts it gets the hook right after the cast, with the
     * strip's register. The activity's own lookups, a find without the cast, and a find whose answer is
     * jumped past aren't the inflating one.
     */
    @Test
    fun theHookFollowsTheCast() {
        val context = PatchContexts.of(listOf(holder(jumped = false), ImmutableClassDef.of(ExtensionDex.classDef(SIDE_TAB_BAR))))
        val site = context.findSideTabBar()
        assertNotNull(site)
        assertEquals(listOf("inflate", 3, 2), listOf(site!!.method.name, site.cast, site.register))

        context.paintSideTabBar()

        val code = context.mutableClassDefBy(HOLDER).methods.single { it.name == "inflate" }.code()
        val hook = code.indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == PAINT_SIDE_TAB_BAR }
        assertEquals("the hook after the cast", 4, hook)
        assertEquals(Opcode.CHECK_CAST, code[hook - 1].opcode)
        assertEquals("the strip", listOf(2, 1), (code[hook] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })
        for (name in listOf("activity", "uncast")) {
            assertTrue("$name: no hook", context.mutableClassDefBy(HOLDER).methods.single { it.name == name }.code().none { it.opcode == Opcode.INVOKE_STATIC_RANGE })
        }
    }

    /** Something jumping onto the instruction after the cast leaves the strip alone, and no hook in the extension refuses. */
    @Test
    fun aJumpPastTheCastOrNoHookLeavesItAlone() {
        val jumped = PatchContexts.of(listOf(holder(jumped = true), ImmutableClassDef.of(ExtensionDex.classDef(SIDE_TAB_BAR))))
        assertNull(jumped.findSideTabBar())
        jumped.paintSideTabBar()

        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(listOf(holder(jumped = false))).paintSideTabBar() }
        assertTrue(failure.message, failure.message!!.startsWith("Side tab bar"))
        val none = PatchContexts.of(listOf(ImmutableClassDef.of(ExtensionDex.classDef(SIDE_TAB_BAR))))
        assertNull(none.findSideTabBar())
        none.paintSideTabBar()
    }

    /**
     * The one place a View finds the strip and casts it to a ViewGroup gets the hook right after the cast,
     * with the strip, and keeps Instagram's code around it.
     */
    private fun hooks(bundle: File, label: String) {
        val classes = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                if (classDef.methods.any { method -> method.code().any { it.loadsStrip() } }) classes += ImmutableClassDef.of(classDef)
            }
        }
        val context = PatchContexts.of(classes + ImmutableClassDef.of(ExtensionDex.classDef(SIDE_TAB_BAR)))
        val site = context.findSideTabBar()
        assertNotNull("$label: the strip's inflation", site)
        val before = site!!.method.code()
        assertTrue("$label: the method returns the strip as a ViewGroup", site.method.returnType == "Landroid/view/ViewGroup;")

        context.paintSideTabBar()

        val code = context.mutableClassDefBy(site.method.definingClass).methods.single {
            it.name == site.method.name && it.parameterTypes.map(Any::toString) == site.method.parameterTypes.map(Any::toString)
        }.code()
        val hooks = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == PAINT_SIDE_TAB_BAR }
        assertEquals("$label: one hook, after the cast", listOf(site.cast + 1), hooks)
        assertEquals("$label: the strip", listOf(site.register, 1), (code[site.cast + 1] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })
        assertEquals("$label: the cast before it", site.register, (code[site.cast] as OneRegisterInstruction).registerA)
        val kept = code.filterIndexed { index, it -> index != site.cast + 1 && it.opcode != Opcode.NOP }
        assertEquals("$label: Instagram's own code around it", before.filter { it.opcode != Opcode.NOP }.map { kind(it.opcode) }, kept.map { kind(it.opcode) })
    }

    private fun Instruction.loadsStrip(): Boolean =
        this is NarrowLiteralInstruction && (narrowLiteral.toLong() and 0xffffffffL) == SIDE_TAB_BAR_ID

    /**
     * A holder: inflate finds the strip on a View and casts it, `const v0, id; invoke-virtual {p0, v0} findViewById;
     * move-result-object v2; check-cast v2; return-object v2`, or with [jumped] a branch first onto the return; activity
     * asks an Activity, and uncast leaves the cast out.
     */
    private fun holder(jumped: Boolean): ClassDef {
        val id = SIDE_TAB_BAR_ID.toInt()
        val group = ImmutableTypeReference("Landroid/view/ViewGroup;")
        val inflate = listOf(
            ImmutableInstruction31i(Opcode.CONST, 0, id),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 3, 0, 0, 0, 0, VIEW_FIND),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 2),
            ImmutableInstruction21c(Opcode.CHECK_CAST, 2, group),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 2),
        )
        val branched = listOf(
            ImmutableInstruction21t(Opcode.IF_EQZ, 3, 11),
            ImmutableInstruction31i(Opcode.CONST, 0, id),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 3, 0, 0, 0, 0, VIEW_FIND),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 2),
            ImmutableInstruction21c(Opcode.CHECK_CAST, 2, group),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 2),
        )
        val activity = listOf(
            ImmutableInstruction31i(Opcode.CONST, 0, id),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 3, 0, 0, 0, 0, ACTIVITY_FIND),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 2),
            ImmutableInstruction21c(Opcode.CHECK_CAST, 2, group),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 2),
        )
        val uncast = listOf(
            ImmutableInstruction31i(Opcode.CONST, 0, id),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 3, 0, 0, 0, 0, VIEW_FIND),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 2),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 2),
        )
        val methods = listOf(
            method("inflate", if (jumped) branched else inflate),
            method("activity", activity),
            method("uncast", uncast),
        )
        return ImmutableClassDef(HOLDER, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, methods)
    }

    private fun method(name: String, code: List<Instruction>) = ImmutableMethod(
        HOLDER, name, listOf(ImmutableMethodParameter("Landroid/view/View;", null, null)), "Landroid/view/ViewGroup;",
        AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, ImmutableMethodImplementation(4, code, null, null),
    )

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    /** An insert can push a branch past a plain goto's reach, and dexlib2 widens it. */
    private fun kind(opcode: Opcode) = when (opcode) {
        Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
        else -> opcode
    }

    private companion object {
        const val HOLDER = "Lfixture/Holder;"
        val VIEW_FIND = ImmutableMethodReference("Landroid/view/View;", "findViewById", listOf("I"), "Landroid/view/View;")
        val ACTIVITY_FIND = ImmutableMethodReference("Landroid/app/Activity;", "findViewById", listOf("I"), "Landroid/view/View;")
    }
}
