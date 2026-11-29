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
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Zoom comment photos (#932): the comment photo viewer's open method asks the extension first, with
 * the activity and the photo's ImageUrl, and returns at once when the photo opened in HushGram's
 * zoomable viewer instead.
 */
class CommentPhotoZoomPatchTest {
    /** A build without the photo viewer stops the patch, naming it, with its status left off. */
    @Test
    fun aBuildItCantReadStopsThePatchWithItsStatusOff() {
        val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)))
        val refusal = assertThrows(PatchException::class.java) { commentPhotoZoomPatch.execute(context) }
        assertTrue(refusal.message, refusal.message!!.startsWith("Zoom comment photos: "))
        val status = context.method(SETTINGS_STATUS, COMMENT_PHOTO_ZOOM_STATUS).code()
        assertEquals("still off", 0, (status.first() as NarrowLiteralInstruction).narrowLiteral)
    }

    /** The hook the patch writes is in the CommentPhotoZoom the bundle ships, public and static. */
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(PHOTO_ZOOM).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$ZOOM_OPENING is not in the extension: $declared", ZOOM_OPENING.substringAfter("->") in declared)
    }

    /**
     * In each 457 build the viewer's open method starts by handing the extension its activity and
     * ImageUrl parameters. A 1 returns before anything of Instagram's runs, a 0 goes on to the stock
     * code, untouched. On 386314286 that's LX/0Txp;->A01, with the activity in v56 and the ImageUrl
     * in v60 of 66 registers.
     */
    @Test
    fun eachBuildAsksTheExtensionBeforeTheOverlayOpens() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every 457 build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val handler = FixtureDex.classes(bundle, setOf(EFFECT_HANDLER))
            assertEquals("${bundle.name}: the effect handler", 1, handler.size)
            val viewerTypes = handler.getValue(EFFECT_HANDLER).methods.flatMap { it.code() }.mapNotNull { it.call() }
                .filter { it.parameterTypes.firstOrNull()?.toString() == "Landroid/app/Activity;" }.map { it.definingClass }
            val rest = FixtureDex.classes(bundle, viewerTypes.toSet()).values
            val context = PatchContexts.of(FixtureDex.withStringPools(bundle, handler.values + rest))

            val site = context.findPhotoZoom()
            val stockMethod = context.classDefBy(site.viewer).methods.single { it.named(site.open) }
            val stock = stockMethod.code()
            // Counted from the top: the parameters take the last registers, p0 (the viewer) first.
            val parameters = site.open.parameterTypes.map(Any::toString)
            val words = parameters.map { if (it == "J" || it == "D") 2 else 1 }
            val p0 = stockMethod.implementation!!.registerCount - 1 - words.sum()
            assertEquals("${bundle.name}: the activity comes first", "Landroid/app/Activity;", parameters.first())
            assertEquals("${bundle.name}: the activity is p1", p0 + 1, site.activityRegister)
            val image = parameters.indexOf("Lcom/instagram/common/typedurl/ImageUrl;")
            assertTrue("${bundle.name}: an ImageUrl parameter", image > 0)
            assertEquals("${bundle.name}: the ImageUrl's register", p0 + 1 + words.take(image).sum(), site.imageRegister)

            context.openZoomable(site)
            val code = context.mutableClassDefBy(site.viewer).methods.single { it.named(site.open) }.code()
            assertEquals("${bundle.name}: one ask", 1, code.count { it.method() == ZOOM_OPENING })
            assertEquals(Opcode.MOVE_OBJECT_FROM16, code[0].opcode)
            assertEquals("${bundle.name}: hands over the activity", site.activityRegister, (code[0] as TwoRegisterInstruction).registerB)
            assertEquals(Opcode.MOVE_OBJECT_FROM16, code[1].opcode)
            assertEquals("${bundle.name}: then the ImageUrl", site.imageRegister, (code[1] as TwoRegisterInstruction).registerB)
            assertEquals(ZOOM_OPENING, code[2].method())
            val call = code[2] as FiveRegisterInstruction
            assertEquals("${bundle.name}: activity first", (code[0] as OneRegisterInstruction).registerA, call.registerC)
            assertEquals("${bundle.name}: ImageUrl second", (code[1] as OneRegisterInstruction).registerA, call.registerD)
            assertEquals(Opcode.MOVE_RESULT, code[3].opcode)
            assertEquals(Opcode.IF_EQZ, code[4].opcode)
            assertEquals("${bundle.name}: a 0 goes on to the stock code", 6, (code[4] as BuilderOffsetInstruction).target.location.index)
            assertEquals(Opcode.RETURN_VOID, code[5].opcode)
            assertEquals("${bundle.name}: then the stock open, as it was", stock.unpadded(), code.drop(6).unpadded())
            assertFalse("${bundle.name}: the stock code never jumps into the ask",
                code.drop(6).filterIsInstance<BuilderOffsetInstruction>().any { it.target.location.index in 1..5 })
        }
    }

    private fun BytecodePatchContext.method(type: String, name: String): Method = classDefBy(type).methods.first { it.name == name }

    private fun Method.named(reference: MethodReference) = name == reference.name && returnType == reference.returnType &&
        parameterTypes.map(Any::toString) == reference.parameterTypes.map(Any::toString)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.call(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.method(): String? = call()?.toString()

    private fun Instruction.text(): String = "$opcode ${(this as? ReferenceInstruction)?.reference}"

    /** The code as text without alignment nops, which a payload's move can add or drop. */
    private fun List<Instruction>.unpadded(): List<String> = filter { it.opcode != Opcode.NOP }.map { it.text() }
}
