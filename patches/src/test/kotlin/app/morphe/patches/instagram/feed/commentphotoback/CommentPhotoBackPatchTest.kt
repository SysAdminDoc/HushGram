/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.commentphotoback

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Back closes the comment photo: the photo viewer tells the extension it opened, over which bottom
 * sheet controller, and that controller's Back closes a photo still up before the sheet.
 */
class CommentPhotoBackPatchTest {
    /** A build without the places it hooks stops the patch, naming it, with its status left off. */
    @Test
    fun aBuildItCantReadStopsThePatchWithItsStatusOff() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)))
        val refusal = assertThrows(PatchException::class.java) { commentPhotoBackPatch.execute(context) }
        assertTrue(refusal.message, refusal.message!!.startsWith("Back closes the comment photo: "))
        val status = context.method(SETTINGS_STATUS, COMMENT_PHOTO_BACK_STATUS).code()
        assertEquals("still off", 0, (status.first() as NarrowLiteralInstruction).narrowLiteral)
    }

    /** The hooks the patch writes are in the CommentPhotoBack the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(PHOTO_BACK).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(PHOTO_OPENED, PHOTO_OVER)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    /**
     * In each 457 build the viewer's open method reads the activity's sheet controller and hands it
     * and the viewer to the extension right before asking for the back dispatcher, and the
     * controller's Back asks the extension first, closing a viewer that's still up and answering
     * true, or going on as it was. On 386314341 those are LX/0TRo;->A01, IgFragmentActivity->A00
     * and LX/04hD;->A0t.
     */
    @Test
    fun eachBuildClosesThePhotoBeforeTheSheet() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every 457 build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val anchors = FixtureDex.classes(bundle, setOf(IG_ACTIVITY, EFFECT_HANDLER))
            assertEquals("${bundle.name}: both anchors", 2, anchors.size)
            val sheetTypes = anchors.getValue(IG_ACTIVITY).fields.map { it.type }.filter { it.startsWith("LX/") }
            val viewerTypes = anchors.getValue(EFFECT_HANDLER).methods.flatMap { it.code() }.mapNotNull { it.call() }
                .filter { it.parameterTypes.firstOrNull()?.toString() == "Landroid/app/Activity;" }.map { it.definingClass }
            val rest = FixtureDex.classes(bundle, (sheetTypes + viewerTypes).toSet()).values
            val context = PatchContexts.of(FixtureDex.withStringPools(bundle, anchors.values + rest))

            val site = context.findPhotoBack()
            val stockOpen = context.classDefBy(site.viewer).methods.single { it.named(site.open) }.code()
            val stockBack = context.classDefBy(site.sheetsBack.definingClass).methods.single { it.named(site.sheetsBack) }.code()
            context.closePhotoFirst(site)

            // The open method: a null controller, the activity's own when it's Instagram's, then the call, then the getter as it was.
            val open = context.mutableClassDefBy(site.viewer).methods.single { it.named(site.open) }
            val code = open.code()
            assertEquals("${bundle.name}: one opened call", 1, code.count { it.method() == PHOTO_OPENED })
            val opened = code.indexOfFirst { it.method() == PHOTO_OPENED }
            assertEquals("${bundle.name}: the getter follows the call", stockOpen[site.getter].text(), code[opened + 1].text())
            assertEquals("${bundle.name}: eight instructions in front of the getter", site.getter + 7, opened)
            val sheets = (code[site.getter] as OneRegisterInstruction).registerA
            assertEquals("${bundle.name}: starts with no controller", Opcode.CONST_4, code[site.getter].opcode)
            assertEquals(Opcode.MOVE_OBJECT_FROM16, code[site.getter + 1].opcode)
            assertEquals("${bundle.name}: from the activity", site.activityRegister, (code[site.getter + 1] as TwoRegisterInstruction).registerB)
            assertEquals(Opcode.INSTANCE_OF, code[site.getter + 2].opcode)
            assertEquals(IG_ACTIVITY, ((code[site.getter + 2] as ReferenceInstruction).reference as TypeReference).type)
            val skip = code[site.getter + 3]
            assertEquals(Opcode.IF_EQZ, skip.opcode)
            assertEquals("${bundle.name}: not Instagram's activity skips to the call", site.getter + 6, (skip as BuilderOffsetInstruction).target.location.index)
            assertEquals(Opcode.IGET_OBJECT, code[site.getter + 5].opcode)
            assertEquals(site.sheetsField.toString(), code[site.getter + 5].field().toString())
            assertEquals(sheets, (code[site.getter + 5] as TwoRegisterInstruction).registerA)
            assertEquals(Opcode.MOVE_OBJECT_FROM16, code[site.getter + 6].opcode)
            assertEquals("${bundle.name}: then the viewer", site.viewerRegister, (code[site.getter + 6] as TwoRegisterInstruction).registerB)
            val call = code[opened] as FiveRegisterInstruction
            assertEquals("${bundle.name}: viewer first", (code[site.getter + 6] as OneRegisterInstruction).registerA, call.registerC)
            assertEquals("${bundle.name}: controller second", sheets, call.registerD)
            assertTrue("${bundle.name}: nothing jumps into the hook", (site.getter + 1..opened).none { it in open.jumpTargets() && it != site.getter + 6 })

            // The controller's Back: the extension first, a still-open viewer closed and Back taken, otherwise as it was.
            val back = context.mutableClassDefBy(site.sheetsBack.definingClass).methods.single { it.named(site.sheetsBack) }
            val backCode = back.code()
            assertEquals("${bundle.name}: one ask", 1, backCode.count { it.method() == PHOTO_OVER })
            assertEquals(Opcode.MOVE_OBJECT_FROM16, backCode[0].opcode)
            assertEquals("${bundle.name}: hands over the controller", back.implementation!!.registerCount - 1, (backCode[0] as TwoRegisterInstruction).registerB)
            assertEquals(PHOTO_OVER, backCode[1].method())
            assertEquals(Opcode.MOVE_RESULT_OBJECT, backCode[2].opcode)
            val noPhoto = backCode[3] as BuilderOffsetInstruction
            assertEquals(Opcode.IF_EQZ, backCode[3].opcode)
            assertEquals("${bundle.name}: no photo goes on as before", 10, noPhoto.target.location.index)
            assertEquals(site.viewer, ((backCode[4] as ReferenceInstruction).reference as TypeReference).type)
            assertEquals(site.callback.toString(), backCode[5].field().toString())
            val closed = backCode[6] as BuilderOffsetInstruction
            assertEquals(Opcode.IF_EQZ, backCode[6].opcode)
            assertEquals("${bundle.name}: a closed photo goes on as before", 10, closed.target.location.index)
            assertEquals("${site.viewer}->${site.close.name}(${site.viewer})V", backCode[7].method())
            assertEquals(1, (backCode[8] as NarrowLiteralInstruction).narrowLiteral)
            assertEquals(Opcode.RETURN, backCode[9].opcode)
            assertEquals("${bundle.name}: then the stock Back", stockBack.unpadded(), backCode.drop(10).unpadded())
        }
    }

    private fun BytecodePatchContext.method(type: String, name: String): Method = classDefBy(type).methods.first { it.name == name }

    private fun Method.named(reference: MethodReference) = name == reference.name && returnType == reference.returnType &&
        parameterTypes.map(Any::toString) == reference.parameterTypes.map(Any::toString)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun MutableMethod.jumpTargets(): Set<Int> =
        implementation!!.instructions.filterIsInstance<BuilderOffsetInstruction>().map { it.target.location.index }.toSet()

    private fun Instruction.call(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.method(): String? = call()?.toString()

    private fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

    private fun Instruction.text(): String = "$opcode ${(this as? ReferenceInstruction)?.reference}"

    /** The code as text without alignment nops, which a payload's move can add or drop. */
    private fun List<Instruction>.unpadded(): List<String> = filter { it.opcode != Opcode.NOP }.map { it.text() }
}
