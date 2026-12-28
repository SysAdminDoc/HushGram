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
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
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
        val failure = runCatching { PatchContexts.of(without).let { _ -> findReplyTaps() } }.exceptionOrNull()
        assertTrue("the find went on: $failure", failure is PatchException)
        assertTrue(failure!!.message!!, failure.message!!.startsWith("Hide comments: ") && failure.message!!.contains("found 0"))
        assertNull(PatchContexts.of(without).let { _ -> findReplyTapsOrWarn() })
    }

    private fun dropsTheTap(bundle: File, label: String) {
        val context = PatchContexts.of(tapClasses(bundle))
        val sites = findReplyTaps()
        // The delegate takes nothing (merged into a function reference's invoke() on 386614100 and 386614101), and the
        // component row's merged lambda takes its one argument.
        assertEquals("$label: the Compose row's delegate and the component row's lambda start a reply from the Reply button: ${sites.map { it.type }}",
            listOf(0, 1), sites.map { it.parameters.size }.sorted())
        contractPicks(bundle, label, sites)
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

        leaveReplyTapsOut(sites)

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
            // The check may borrow the reason's own register, which the read writes again before the call.
            val reason = (code[at + 3] as OneRegisterInstruction).registerA
            assertTrue("$where: the call reads v$answer only as the reason read after the check",
                answer !in code[at + 4].arguments() || answer == reason)
            val after = code[at + 5]
            val unit = after.opcode == Opcode.SGET_OBJECT && after.referenceText() == "Lkotlin/Unit;->INSTANCE:Lkotlin/Unit;" &&
                code[at + 6].opcode == Opcode.RETURN_OBJECT
            assertTrue("$where: a return, a goto or a return of Unit after it",
                unit || after.opcode in setOf(Opcode.RETURN_VOID, Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32))
            val kept = code.filterIndexed { index, _ -> index !in at..at + 2 }
            assertEquals("$where: its own code is kept", stock.getValue(site).shape(), kept.shape())
        }
    }

    /**
     * What the tapLeftOut rules in scripts/injected-mutation-contracts.txt pick on [bundle]'s build:
     * the hooked delegate and the hooked lambda, each alone.
     */
    private fun contractPicks(bundle: File, label: String, sites: List<ReplyTapSite>) {
        val merged = MERGED_DELEGATE_BUILDS.any { label.contains("-$it") }
        val held = FixtureDex.methodsWhere(bundle, { true }) { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.size <= 1 && method.implementation != null &&
                method.tokens().containsAll(listOf("A0R:$STRING", "A0U:$STRING", "A04:LX", HANDS_ON))
        }
        val delegates = held.filter {
            it.parameterTypes.isEmpty() && if (merged) it.returnType == OBJECT && "A0f:Z" in it.tokens() else it.returnType == "V"
        }
        val tell = if (ROW_A0R_BUILDS.any { label.contains("-$it") }) "A0R:LX" else "A0N:LX"
        val lambdas = held.filter { it.parameterTypes.map(Any::toString) == listOf(OBJECT) && it.returnType == OBJECT && tell in it.tokens() }
        assertEquals("$label: the delegate's rule picks it alone",
            sites.filter { it.parameters.isEmpty() }.map { it.type + "->" + it.name }, delegates.map { it.definingClass + "->" + it.name })
        assertEquals("$label: the lambda's rule picks it alone",
            sites.filter { it.parameters.size == 1 }.map { it.type + "->" + it.name }, lambdas.map { it.definingClass + "->" + it.name })
    }

    /**
     * What a rule's tokens can say about [this]: each field of a Redex class it reads or writes, as
     * its name and type (an LX class type written LX), and [HANDS_ON] for a call that isn't static
     * to a Redex class's method taking an LX class and two Strings and answering nothing.
     */
    private fun Method.tokens(): Set<String> = code().mapNotNullTo(HashSet<String>()) { instruction ->
        when (val reference = (instruction as? ReferenceInstruction)?.reference) {
            is FieldReference -> if (reference.definingClass.startsWith("LX/")) {
                reference.name + ":" + if (reference.type.startsWith("LX/")) "LX" else reference.type
            } else null
            is MethodReference -> HANDS_ON.takeIf {
                instruction.opcode != Opcode.INVOKE_STATIC && instruction.opcode != Opcode.INVOKE_STATIC_RANGE &&
                    reference.definingClass.startsWith("LX/") && reference.returnType == "V" &&
                    reference.parameterTypes.map(Any::toString).let { it.size == 3 && it[0].startsWith("LX/") && it[1] == STRING && it[2] == STRING }
            }
            else -> null
        }
    }

    private companion object {
        /** The builds that merge the delegate into a function reference's invoke(), as the rules' on and except say. */
        val MERGED_DELEGATE_BUILDS = listOf("386614100", "386614101")

        /**
         * The builds whose component row lambda reads no A0N of a Redex class (0S39.invoke on 386614101), so
         * their rule tells it by the row's static A0R its reply case reads (LX/0DF0;->A0R:LX/00eH;).
         */
        val ROW_A0R_BUILDS = listOf("386614101")
        const val STRING = "Ljava/lang/String;"
        const val OBJECT = "Ljava/lang/Object;"
        const val HANDS_ON = "hands on"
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
