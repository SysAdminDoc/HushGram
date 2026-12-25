/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.theme

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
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
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The icons of the reply bar under a reel you open in a chat go through the extension (#187). */
class ReplyBarIconsTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(ACCENT_THEME).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$REPLY_BAR_ICONS is not in the extension: $declared", REPLY_BAR_ICONS in declared)
    }

    @Test
    fun everyDeclaredBuildTintsItsReplyBarIcons() {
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
     * The one reply bar gets the hook right before the filter its buttons share is made, on the color that
     * call takes, keeps the call and the filter's [SHARED_FILTER_ICONS] or more uses, and Instagram's code
     * around it.
     */
    private fun hooks(bundle: File, label: String) {
        val classes = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                if (classDef.methods.any { method -> method.code().any { it.setsHint() } }) classes += ImmutableClassDef.of(classDef)
            }
        }
        val context = PatchContexts.of(classes + ImmutableClassDef.of(ExtensionDex.classDef(ACCENT_THEME)))
        val site = context.findReplyBarIcons()
        assertNotNull("$label: the reply bar's icon filter", site)
        val before = site!!.method.code()
        val made = before[site.factory]
        assertEquals("$label: the filter maker takes the color", site.color, (made as FiveRegisterInstruction).registerC)
        val filter = (before[site.factory + 1] as OneRegisterInstruction).registerA

        context.tintReplyBarIcons()

        val code = context.mutableClassDefBy(site.method.definingClass).methods.single {
            it.name == site.method.name && it.parameterTypes.map(Any::toString) == site.method.parameterTypes.map(Any::toString)
        }.code()
        val hooks = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == REPLY_BAR_ICONS }
        assertEquals("$label: one hook, before the filter", listOf(site.factory), hooks)
        assertEquals("$label: the color", listOf(site.color, 1), (code[site.factory] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })
        assertEquals("$label: its answer kept", Opcode.MOVE_RESULT, code[site.factory + 1].opcode)
        assertEquals("$label: into the color", site.color, (code[site.factory + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: the filter maker after it", (made as ReferenceInstruction).reference.toString(), (code[site.factory + 2] as ReferenceInstruction).reference.toString())
        val uses = code.count { (it as? FiveRegisterInstruction)?.let { call -> call.opcode == Opcode.INVOKE_STATIC && call.registerC == filter && call.helperCall() } == true }
        assertTrue("$label: the filter goes to $uses icons", uses >= SHARED_FILTER_ICONS)
        val kept = code.filterIndexed { index, it -> index != site.factory && index != site.factory + 1 && it.opcode != Opcode.NOP }
        assertEquals("$label: Instagram's own code around it", before.filter { it.opcode != Opcode.NOP }.map { kind(it.opcode) }, kept.map { kind(it.opcode) })
    }

    private fun Instruction.setsHint(): Boolean =
        ((this as? ReferenceInstruction)?.reference as? MethodReference)?.let { it.definingClass == "Landroid/widget/TextView;" && it.name == "setHintTextColor" } == true

    private fun Instruction.helperCall(): Boolean =
        ((this as? ReferenceInstruction)?.reference as? MethodReference)?.parameterTypes?.map(Any::toString) ==
            listOf("Landroid/graphics/ColorFilter;", "Landroid/widget/ImageView;")

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    /** An insert can push a branch past a plain goto's reach, and dexlib2 widens it. */
    private fun kind(opcode: Opcode) = when (opcode) {
        Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
        else -> opcode
    }
}
