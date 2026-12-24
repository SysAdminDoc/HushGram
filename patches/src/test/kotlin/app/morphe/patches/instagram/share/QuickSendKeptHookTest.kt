/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.share

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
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
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #889: the method starting the row a long press on Share opens hands the row it kept from the last
 * hold to the extension right after reading it, and keeps the answer in the field and in the
 * register its check reads, so a row that never opened no longer stops every later hold.
 */
class QuickSendKeptHookTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(QUICK_SEND_KEPT.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$QUICK_SEND_KEPT is not in the extension: $declared", QUICK_SEND_KEPT.substringAfter("->") in declared)
    }

    @Test
    fun everyBuildAsksAboutTheRowItKept() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                asks(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
        for (base in Fixtures.otherBuilds()) asks(base, base.parentFile.name)
    }

    /** A second run finds its own call and refuses instead of asking twice. */
    @Test
    fun aSecondRunRefuses() {
        val context = PatchContexts.of(classes(Fixtures.files { it.extension == "apks" }.first()))
        context.askAboutKeptRow(context.findQuickSendKept())
        refuses("already calls $QUICK_SEND_KEPT") { context.findQuickSendKept() }
    }

    /** A check on the kept row that no longer ends the method isn't the one the hook was written for. */
    @Test
    fun aCheckThatGoesOnLeavesTheHookOut() {
        val context = PatchContexts.of(classes(Fixtures.files { it.extension == "apks" }.first()))
        val kept = context.findQuickSendKept()
        val method = context.mutable(kept.method)
        method.replaceInstruction(method.code().targetOf(kept.read + 1), "nop")
        refuses("goes on to build a row when it kept one") { context.findQuickSendKept() }
        assertNull(context.findQuickSendKeptOrWarn())
    }

    /** A build without the row leaves the rest of the share sheet patch to go in, with nothing written. */
    @Test
    fun aBuildWithoutTheRowGoesInWithoutTheHook() {
        val context = PatchContexts.of(emptyList())
        refuses("found 0") { context.findQuickSendKept() }
        assertNull(context.findQuickSendKeptOrWarn())
    }

    private fun asks(bundle: File, label: String) {
        val classes = classes(bundle)
        val context = PatchContexts.of(classes)
        val kept = runCatching { context.findQuickSendKept() }.getOrElse { throw AssertionError("$label: ${it.message}", it) }
        val where = "$label: ${kept.method.type}->${kept.method.name}"
        val stockMethod = classes.single { it.type == kept.method.type }.methods
            .single { it.name == kept.method.name && it.parameterTypes.map(CharSequence::toString) == kept.method.parameters }
        val stock = stockMethod.code()
        val read = stock[kept.read] as TwoRegisterInstruction
        val field = (stock[kept.read] as ReferenceInstruction).reference as FieldReference
        assertEquals("$where: reads a row of its own class", listOf(Opcode.IGET_OBJECT, kept.method.type, "Landroid/widget/PopupWindow;"),
            listOf(stock[kept.read].opcode, field.definingClass, field.type))
        assertEquals("$where: the registers", listOf(kept.row, kept.holder), listOf(read.registerA, read.registerB))
        assertEquals("$where: the check is on the row", listOf(Opcode.IF_NEZ, kept.row),
            listOf(stock[kept.read + 1].opcode, (stock[kept.read + 1] as OneRegisterInstruction).registerA))
        assertEquals("$where: a kept row ends the method", Opcode.RETURN_VOID, stock[stock.targetOf(kept.read + 1)].opcode)

        context.askAboutKeptRow(kept)
        val hooked = context.mutable(kept.method).code()
        assertEquals("$where: the read stays", stock[kept.read].shape(), hooked[kept.read].shape())
        val call = hooked[kept.read + 1] as FiveRegisterInstruction
        assertEquals("$where: hands the row to the extension", listOf(Opcode.INVOKE_STATIC, QUICK_SEND_KEPT, 1, kept.row),
            listOf(call.opcode, call.reference(), call.registerCount, call.registerC))
        assertEquals("$where: takes the answer back", listOf(Opcode.MOVE_RESULT_OBJECT, kept.row),
            listOf(hooked[kept.read + 2].opcode, (hooked[kept.read + 2] as OneRegisterInstruction).registerA))
        val write = hooked[kept.read + 3] as TwoRegisterInstruction
        assertEquals("$where: and keeps it in the field", listOf(Opcode.IPUT_OBJECT, kept.row, kept.holder, field.toString()),
            listOf(write.opcode, write.registerA, write.registerB, hooked[kept.read + 3].reference()))
        assertEquals("$where: before the check on it", listOf(Opcode.IF_NEZ, kept.row),
            listOf(hooked[kept.read + 4].opcode, (hooked[kept.read + 4] as OneRegisterInstruction).registerA))
        assertEquals("$where: which still ends the method", Opcode.RETURN_VOID, hooked[hooked.targetOf(kept.read + 4)].opcode)
        assertEquals("$where: asks once", 1, hooked.count { it.reference() == QUICK_SEND_KEPT })
        assertEquals("$where: the rest is Instagram's", stock.shapes(),
            hooked.filterIndexed { i, _ -> i !in kept.read + 1..kept.read + 3 }.shapes())
    }

    /** The classes loading the note, those making one of them (460's arm64 builder does), and the string pools they ask. */
    private fun classes(bundle: File): List<ClassDef> {
        val loading = FixtureDex.classesLoading(bundle, QUICK_SEND_NOTE)
        val making = FixtureDex.classesCreating(bundle, loading.map { it.type }.toSet())
        return FixtureDex.withStringPools(bundle, (loading + making).distinctBy { it.type })
    }

    /** The patch refuses, for the reason given. */
    private fun refuses(reason: String, search: () -> Unit) {
        val refusal = assertThrows(PatchException::class.java) { search() }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains(reason))
    }

    /** The index a branch or goto at [at] lands on. */
    private fun List<Instruction>.targetOf(at: Int): Int {
        val addresses = runningFold(0) { address, instruction -> address + instruction.codeUnits }
        val target = addresses[at] + (this[at] as OffsetInstruction).codeOffset
        return addresses.indexOf(target).also { assertTrue("no instruction at $target", it in indices) }
    }

    /** Each instruction's kind and reference, nops left out and a widened goto read as a goto. */
    private fun List<Instruction>.shapes() = filter { it.opcode != Opcode.NOP && !it.opcode.format.isPayloadFormat }.map { it.shape() }

    private fun Instruction.shape(): String {
        val kind = when (opcode) {
            Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
            else -> opcode
        }
        return "$kind ${reference().orEmpty()}"
    }

    private fun BytecodePatchContext.mutable(site: SheetMethod): MutableMethod =
        mutableClassDefBy(site.type).methods.single { it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
    private fun Instruction.reference(): String? = (this as? ReferenceInstruction)?.reference?.toString()
}
