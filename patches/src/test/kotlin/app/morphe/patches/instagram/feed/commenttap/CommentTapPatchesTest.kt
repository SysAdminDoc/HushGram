/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.commenttap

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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Don't reply on comment tap and Open comment GIFs full screen: both comment rows' single taps ask
 * the GIF hook first and the reply hook right before they start a reply, the same way whichever
 * patch goes in first.
 */
class CommentTapPatchesTest {
    /** A build without the comment rows' taps stops each patch, naming it, with its status left off. */
    @Test
    fun aBuildItCantReadStopsEachPatchWithItsStatusOff() {
        val patches = listOf(
            Triple(commentTapReplyPatch, COMMENT_TAP_REPLY_STATUS, "Don't reply on comment tap"),
            Triple(commentGifFullScreenPatch, COMMENT_GIF_FULL_SCREEN_STATUS, "Open comment GIFs full screen"),
        )
        for ((patch, status, name) in patches) {
            assertEquals(name, patch.name)
            val context = PatchContexts.of(listOf(ExtensionDex.classDef(SETTINGS_STATUS)))
            val refusal = assertThrows(PatchException::class.java) { patch.execute(context) }
            assertTrue(refusal.message, refusal.message!!.startsWith("$name: "))
            val code = context.method(SETTINGS_STATUS, status).code()
            assertEquals("$name still off", 0, (code.first() as NarrowLiteralInstruction).narrowLiteral)
        }
    }

    /** The hooks the patches write are in the extension the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        for (hook in listOf(SKIP_REPLY, GIF_TAPPED)) {
            val declared = ExtensionDex.classDef(hook.substringBefore("->")).methods
                .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
                .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    /**
     * In each 457 build two comment rows' tap listeners start a reply on a single tap (LX/0EcE and
     * LX/0Ecb on 386314341). Each one gets the GIF hook first, handing over the row's activity, its
     * comment and the tap, and answering true when the GIF opened; and right before the tap reads
     * TAP_TO_REPLY, the reply hook, which goes to the tap's own return on a yes. Everything else in
     * the tap is as it was, and the result is the same whichever patch goes in first.
     */
    @Test
    fun eachBuildHooksBothCommentRowTaps() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } + Fixtures.otherBuilds()
        assertEquals("every 457 build: ${bundles.map { it.name }}", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) {
            val classes = FixtureDex.withStringPools(
                bundle, FixtureDex.classesLoadingAny(bundle, setOf(TAP_TO_REPLY)) { it.superclass == GESTURE_LISTENER },
            )
            val results = listOf(true, false).map { replyFirst ->
                val context = PatchContexts.of(classes)
                val sites = context.commentTaps("test")
                assertSame("${bundle.name}: read once", sites, context.commentTaps("again"))
                assertEquals("${bundle.name}: two comment rows' taps", 2, sites.map { it.listener }.distinct().size)
                assertEquals("${bundle.name}: both rows show the same comment type", 1, sites.map { it.comment.type }.distinct().size)
                val stock = sites.associate { site -> site.listener to context.classDefBy(site.listener).methods.single(::isSingleTap).code() }
                if (replyFirst) {
                    context.keepTapFromReplying(sites)
                    context.openGifsFullScreen(sites)
                } else {
                    context.openGifsFullScreen(sites)
                    context.keepTapFromReplying(sites)
                }
                sites.associate { site -> site.listener to context.checkTap(bundle.name, site, stock.getValue(site.listener)) }
            }
            assertEquals("${bundle.name}: the same either way round", results[0], results[1])
        }
    }

    /** Checks [site]'s patched tap against its [stock] code, and answers the patched code as text. */
    private fun BytecodePatchContext.checkTap(build: String, site: CommentTapSite, stock: List<Instruction>): List<String> {
        val tap = mutableClassDefBy(site.listener).methods.single(::isSingleTap)
        val code = tap.code()
        val where = "$build ${site.listener}"
        val self = tap.implementation!!.registerCount - 2

        // The GIF hook, first.
        assertEquals("$where: one GIF hook", 1, code.count { it.method() == GIF_TAPPED })
        assertEquals(Opcode.MOVE_OBJECT_FROM16, code[0].opcode)
        assertEquals("$where: from the listener", self, (code[0] as TwoRegisterInstruction).registerB)
        assertEquals(site.row.toString(), code[1].field().toString())
        assertEquals(site.activity.toString(), code[2].field().toString())
        assertEquals(1, (code[2] as TwoRegisterInstruction).registerA)
        assertEquals(site.comment.toString(), code[3].field().toString())
        assertEquals(0, (code[3] as TwoRegisterInstruction).registerA)
        assertEquals(Opcode.MOVE_OBJECT_FROM16, code[4].opcode)
        assertEquals("$where: then the tap", self + 1, (code[4] as TwoRegisterInstruction).registerB)
        assertEquals(GIF_TAPPED, code[5].method())
        val handed = code[5] as FiveRegisterInstruction
        assertEquals("$where: activity, comment, tap", listOf(1, 0, 2), listOf(handed.registerC, handed.registerD, handed.registerE))
        assertEquals(Opcode.MOVE_RESULT, code[6].opcode)
        assertEquals(Opcode.IF_EQZ, code[7].opcode)
        assertEquals("$where: no GIF goes on to the stock tap", 10, (code[7] as BuilderOffsetInstruction).target.location.index)
        assertEquals(1, (code[8] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals(Opcode.RETURN, code[9].opcode)

        // The reply hook, right before the reply reason, skipping to the return after the reply.
        assertEquals("$where: one reply hook", 1, code.count { it.method() == SKIP_REPLY })
        val ask = code.indexOfFirst { it.method() == SKIP_REPLY }
        val answer = (code[ask + 1] as OneRegisterInstruction).registerA
        assertEquals(Opcode.MOVE_RESULT, code[ask + 1].opcode)
        assertEquals(Opcode.IF_NEZ, code[ask + 2].opcode)
        assertEquals(answer, (code[ask + 2] as OneRegisterInstruction).registerA)
        assertTrue("$where: the reason follows", code[ask + 3].opcode == Opcode.SGET_OBJECT && code[ask + 3].field().toString() == site.tapToReply.toString())
        assertEquals("$where: a yes lands on the return after the reply", ask + 5, (code[ask + 2] as BuilderOffsetInstruction).target.location.index)
        assertEquals(Opcode.RETURN, code[ask + 5].opcode)
        assertTrue("$where: nothing jumps into the reply hook", tap.branchLandings().none { it in ask + 1..ask + 3 })

        val kept = code.filterIndexed { at, _ -> at >= 10 && at !in ask..ask + 2 }
        assertEquals("$where: the stock tap as it was", stock.unpadded(), kept.unpadded())
        return code.unpadded()
    }

    private fun BytecodePatchContext.method(type: String, name: String): Method = classDefBy(type).methods.first { it.name == name }

    private fun Method.branchLandings(): Set<Int> =
        implementation!!.instructions.filterIsInstance<BuilderOffsetInstruction>().map { it.target.location.index }.toSet()

    private fun Instruction.method(): String? = ((this as? ReferenceInstruction)?.reference as? com.android.tools.smali.dexlib2.iface.reference.MethodReference)?.toString()

    /** The opcode and what it names; a goto the insert pushed out of reach widens, so every goto reads as one. */
    private fun Instruction.text(): String {
        val kind = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode
        return "$kind ${(this as? ReferenceInstruction)?.reference}"
    }

    /** The code as text without alignment nops, which a payload's move can add or drop. */
    private fun List<Instruction>.unpadded(): List<String> = filter { it.opcode != Opcode.NOP }.map { it.text() }
}
