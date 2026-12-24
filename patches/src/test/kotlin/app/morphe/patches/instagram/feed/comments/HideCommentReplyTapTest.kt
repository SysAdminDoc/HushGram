/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.comments

import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Keep the counts on comments (#1082): in every build, each place a comment's Reply button starts a
 * reply, the Compose row's delegate that the reply icon calls among them, asks
 * CommentReply.tapLeftOut right before it reads the REPLY_BUTTON reason, and a yes goes on past the
 * call to the return or goto after it. The rest of the method stays as it was.
 */
class HideCommentReplyTapTest {
    @Test
    fun eachDeclaredBuildDropsTheReplyTap() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                dropsTheTap(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildDropsTheReplyTap() {
        var checked = 0
        for (apk in Fixtures.otherBuilds()) {
            dropsTheTap(apk, apk.parentFile.name)
            checked++
        }
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, checked)
    }

    /** Without the reasons' enum nothing names the Reply button: the find stops, and the warning route answers null. */
    @Test
    fun withoutTheReasonsTheFindStops() {
        val version = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.first()
        val bundle = Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }.first()
        val classes = tapClasses(bundle)
        val reasons = FixtureDex.classesLoading(bundle, REPLY_BUTTON).map { it.type }.toSet()
        val without = classes.filter { it.type !in reasons }
        val failure = runCatching { PatchContexts.of(without).findReplyTaps() }.exceptionOrNull()
        assertTrue("the find went on: $failure", failure is PatchException)
        assertTrue(failure!!.message!!, failure.message!!.startsWith("Hide comments: ") && failure.message!!.contains("found 0"))
        assertNull(PatchContexts.of(without).findReplyTapsOrWarn())
    }

    private fun dropsTheTap(bundle: File, label: String) {
        val context = PatchContexts.of(tapClasses(bundle))
        val sites = context.findReplyTaps()
        assertTrue("$label: the Compose row's delegate starts a reply from the Reply button: ${sites.map { it.type }}",
            sites.any { it.returnType == "V" && it.parameters.isEmpty() })
        val methods = sites.associateWith { site ->
            context.mutableClassDefBy(site.type).methods.single {
                it.name == site.name && it.returnType == site.returnType && it.parameterTypes.map(CharSequence::toString) == site.parameters
            }
        }
        val stock = methods.mapValues { (_, method) -> method.code() }
        for ((site, code) in stock) {
            assertEquals("$label: ${site.type} reads the reason", Opcode.SGET_OBJECT, code[site.readAt].opcode)
            val reason = (code[site.readAt] as ReferenceInstruction).reference as FieldReference
            assertEquals("$label: the reason is the enum's own", reason.definingClass, reason.type)
        }

        context.leaveReplyTapsOut(sites)

        for ((site, method) in methods) {
            val code = method.code()
            val where = "$label: ${site.type}->${site.name}"
            val hooks = code.indices.filter { code[it].referenceText() == COMMENT_REPLY_TAP_LEFT_OUT }
            assertEquals("$where: one check, in front of the reason", listOf(site.readAt), hooks)
            val at = hooks.single()
            assertEquals("$where: the check", Opcode.INVOKE_STATIC to 0, code[at].opcode to (code[at] as FiveRegisterInstruction).registerCount)
            assertEquals("$where: its answer", Opcode.MOVE_RESULT, code[at + 1].opcode)
            val answer = (code[at + 1] as OneRegisterInstruction).registerA
            assertEquals("$where: the branch reads it", Opcode.IF_NEZ to answer, code[at + 2].opcode to (code[at + 2] as OneRegisterInstruction).registerA)
            assertEquals("$where: a yes goes past the call", at + 5, (code[at + 2] as BuilderOffsetInstruction).target.location.index)
            assertEquals("$where: the reason and the call follow", Opcode.SGET_OBJECT, code[at + 3].opcode)
            assertTrue("$where: the call doesn't read v$answer", answer !in code[at + 4].arguments())
            assertTrue("$where: a return or a goto after it", code[at + 5].opcode in setOf(Opcode.RETURN_VOID, Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32))
            val kept = code.filterIndexed { index, _ -> index !in at..at + 2 }
            assertEquals("$where: its own code is kept", stock.getValue(site).shape(), kept.shape())
        }
    }

    /** The reasons' enum and every class reading one of its constants, the pools they ask included. */
    private fun tapClasses(bundle: File): List<ClassDef> {
        val reasons = FixtureDex.classesLoading(bundle, REPLY_BUTTON).map { it.type }.toSet()
        return FixtureDex.classesLoadingAny(bundle, setOf(REPLY_BUTTON)) { classDef ->
            classDef.methods.any { method ->
                method.implementation?.instructions?.any {
                    it.opcode == Opcode.SGET_OBJECT && ((it as ReferenceInstruction).reference as FieldReference).definingClass in reasons
                } == true
            }
        }
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Instruction.arguments(): List<Int> = when (this) {
        is com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction -> List(registerCount) { startRegister + it }
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        else -> emptyList()
    }

    private fun List<Instruction>.shape() = filter { it.opcode != Opcode.NOP && !it.opcode.format.isPayloadFormat }
        .map { (if (it.opcode == Opcode.GOTO_16 || it.opcode == Opcode.GOTO_32) Opcode.GOTO else it.opcode) to it.referenceText() }
}
