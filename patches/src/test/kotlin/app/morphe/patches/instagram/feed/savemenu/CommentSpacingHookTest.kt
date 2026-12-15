/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.savemenu

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Hide the Like button's Comment button (D#877): the builder of a feed post's row of buttons hands
 * the comment's gap through FeedSaveRow right before making it, so with the heart left out the
 * comment takes the heart's spacing and starts where the heart did.
 */
class CommentSpacingHookTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(SAVE_ROW).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf("$HEART_SPACING()I", COMMENT_SPACING.substringAfter("->"))) {
            assertTrue("$hook is not in the extension: $declared", hook in declared)
        }
    }

    @Test
    fun withoutTheLikeButtonNothingIsLookedFor() {
        assertNull(PatchContexts.of(emptyList()).findFeedCommentSpacingOrWarn(null))
    }

    /**
     * On each build the comment is the Like button's own component, built with a dimen, and the hook
     * hands that dimen's register through the extension right before the constructor, with the stub
     * answering the dimen the Like button's class builds it with.
     */
    @Test
    fun eachBuildBuildsTheCommentOnTheHeartsSpacing() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("the declared build and the others", Fixtures.BUILDS, bundles.size)
        for (bundle in bundles) builds(bundle, "${bundle.parentFile.name}/${bundle.name}")
    }

    private fun builds(bundle: File, label: String) {
        val loading = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, COMMENT_COMPONENT))
        val have = loading.mapTo(HashSet()) { it.type }
        val code = loading.asSequence().flatMap { it.methods.asSequence() }.flatMap { it.code().asSequence() }.toList()
        val enums = code.filter { it.opcode == Opcode.SGET_OBJECT }
            .map { (it as ReferenceInstruction).reference as FieldReference }
            .filter { it.type == it.definingClass && it.definingClass !in have }
            .map { it.definingClass }
        val made = code.filter { it.opcode == Opcode.NEW_INSTANCE }
            .map { ((it as ReferenceInstruction).reference as TypeReference).type }
            .filter { it !in have }
        // 459 makes the Like button whole, and its own render loads the click area.
        val madeEnums = FixtureDex.classes(bundle, made.toSet()).values.flatMap { it.methods }.flatMap { it.code() }
            .filter { it.opcode == Opcode.SGET_OBJECT }
            .map { (it as ReferenceInstruction).reference as FieldReference }
            .filter { it.type == it.definingClass && it.definingClass !in have }
            .map { it.definingClass }
        val context = PatchContexts.of(
            loading + FixtureDex.classes(bundle, (enums + made + madeEnums).toSet()).values + ExtensionDex.classDef(SAVE_ROW),
        )

        val like = context.findFeedLikeButton()
        val spacing = context.findFeedCommentSpacing(like)
        assertEquals("$label: the builder", like.method, spacing.method)
        assertEquals("$label: a resource", 0x7f, spacing.heart ushr 24)
        if (bundle.name.contains("386513489")) {
            // Read off this build's dex: the heart's own component is built with a 0 dp gap, the comment's with 12 dp.
            assertEquals("$label: the heart's spacing", 0x7f07002e, spacing.heart)
            val stock = spacing.method.implementation!!.instructions.toList()
            // The Share button is built by the same constructor right after, so look between the two names.
            val comment = stock.indexOfFirst { it.loads(COMMENT_COMPONENT) }
            val share = stock.indexOfFirst { it.loads(SHARE_COMPONENT) }
            val call = (comment + 1 until share).single { stock.calls(it, spacing.constructor) }
            val gap = stock.subList(0, call).last { (it as? OneRegisterInstruction)?.registerA == spacing.register }
            assertEquals("$label: the comment's gap", 0x7f070021, (gap as NarrowLiteralInstruction).narrowLiteral)
        }

        spacing.write()
        like.write()

        val written = spacing.method.implementation!!.instructions.toList()
        val hooks = written.indices.filter { written.calls(it, COMMENT_SPACING) }
        assertEquals("$label: one hook", 1, hooks.size)
        val hook = hooks.single()
        val call = written[hook] as RegisterRangeInstruction
        assertEquals("$label: the gap's register", spacing.register, call.startRegister)
        assertEquals("$label: that one alone", 1, call.registerCount)
        assertEquals("$label: the answer", Opcode.MOVE_RESULT, written[hook + 1].opcode)
        assertEquals("$label: back into the gap's register", spacing.register, (written[hook + 1] as OneRegisterInstruction).registerA)
        assertTrue("$label: right before the comment's constructor", written.calls(hook + 2, spacing.constructor))
        val constructor = (written[hook + 2] as ReferenceInstruction).reference as MethodReference
        val slot = 1 + constructor.parameterTypes.map(CharSequence::toString).indexOf("I")
        assertEquals("$label: handed the gap", spacing.register, (written[hook + 2] as RegisterRangeInstruction).startRegister + slot)
        assertTrue("$label: after the heart's hook", written.indexOfFirst { it.reference() == LIKE_BUTTON } in 0 until hook)

        val stub = context.mutableClassDefBy(SAVE_ROW).methods.single { it.name == HEART_SPACING }.implementation!!.instructions.toList()
        assertEquals("$label: the stub loads", Opcode.CONST, stub[0].opcode)
        assertEquals("$label: the heart's spacing", spacing.heart, (stub[0] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("$label: and answers it", Opcode.RETURN, stub[1].opcode)
        assertEquals("$label: from its own register", (stub[0] as OneRegisterInstruction).registerA, (stub[1] as OneRegisterInstruction).registerA)
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    private fun Instruction.reference(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun List<Instruction>.calls(at: Int, reference: String) = this[at].reference() == reference

    private fun Instruction.loads(text: String) =
        (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) && reference() == text
}
