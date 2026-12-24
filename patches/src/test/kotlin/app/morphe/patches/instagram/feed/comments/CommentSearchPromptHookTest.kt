/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.comments

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Hide search suggestions in comments (#1170): the runnable a comment sheet posts to make its Meta AI
 * search prompt asks CommentSheetExtras.promptLeftOut first and returns on a yes, so the comment list's
 * scroll-away header never gets a prompt to slide the comments for.
 */
class CommentSearchPromptHookTest {
    @Test
    fun theHookIsInTheExtension() {
        val type = COMMENT_PROMPT_LEFT_OUT.substringBefore("->")
        val declared = ExtensionDex.classDef(type).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$type->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$COMMENT_PROMPT_LEFT_OUT is not in the extension: $declared", COMMENT_PROMPT_LEFT_OUT in declared)
    }

    @Test
    fun thePromptsRunnableAsksFirst() {
        val context = PatchContexts.of(listOf(runnable()))
        val found = context.findCommentSearchPrompt()
        assertEquals(RUNNABLE_TYPE, found.method.definingClass)
        val stock = found.method.code()

        found.write()

        assertAsksFirst("fixture", found.method, stock)
    }

    @Test
    fun aRunnableDoingMoreThanRunIsRefused() {
        val context = PatchContexts.of(listOf(runnable(merged = true)))
        assertThrows(PatchException::class.java) { context.findCommentSearchPrompt() }
        assertNull(context.findCommentSearchPromptOrWarn())
    }

    @Test
    fun eachBuildAsksBeforeMakingThePrompt() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        for (bundle in bundles) builds(bundle)
        assertEquals("every build is read", Fixtures.BUILDS, bundles.size)
    }

    private fun builds(bundle: File) {
        val name = bundle.parentFile.name + "/" + bundle.name
        val loading = FixtureDex.classesLoading(bundle, COMMENT_PROMPT_HOLDER)
        val context = PatchContexts.of(loading)
        val found = try {
            context.findCommentSearchPrompt()
        } catch (failure: PatchException) {
            throw AssertionError("$name: ${failure.message}", failure)
        }
        val stock = found.method.code()
        found.write()
        assertAsksFirst(name, found.method, stock)
    }

    /**
     * Four instructions at the top: the question, its answer, a branch past the return onto Instagram's
     * first instruction, and the return. Everything after is Instagram's, unchanged.
     */
    private fun assertAsksFirst(what: String, method: MutableMethod, stock: List<Instruction>) {
        val code = method.code()
        assertEquals("$what: the question", COMMENT_PROMPT_LEFT_OUT, (code[0] as ReferenceInstruction).reference.toString())
        assertEquals("$what: its answer", Opcode.MOVE_RESULT, code[1].opcode)
        val answer = (code[1] as OneRegisterInstruction).registerA
        assertEquals("$what: a branch on it", Opcode.IF_EQZ, code[2].opcode)
        assertEquals("$what: on the answer", answer, (code[2] as OneRegisterInstruction).registerA)
        val branch = method.implementation!!.instructions.toList()[2] as BuilderOffsetInstruction
        assertEquals("$what: past the return, onto Instagram's first instruction", 4, branch.target.location.index)
        assertEquals("$what: the return", Opcode.RETURN_VOID, code[3].opcode)
        assertEquals("$what: Instagram's own code follows", stock.map { it.opcode }, code.drop(4).map { it.opcode })
        assertEquals("$what: one question", 1, code.count { (it as? ReferenceInstruction)?.reference?.toString() == COMMENT_PROMPT_LEFT_OUT })
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    private companion object {
        const val RUNNABLE_TYPE = "Lfixture/PromptRun;"
        val FINAL = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value

        /** The sheet's runnable: reads its view model, inflates the prompt's stub and names the holder. */
        fun runnable(merged: Boolean = false): ClassDef {
            val run = method("run", """
                iget-object v0, p0, $RUNNABLE_TYPE->model:$COMMENT_LIST_VIEW_MODEL
                invoke-static { v0 }, $COMMENT_LIST_VIEW_MODEL->A08($COMMENT_LIST_VIEW_MODEL)Ljava/lang/Object;
                iget-object v1, p0, $RUNNABLE_TYPE->stub:Landroid/view/ViewStub;
                invoke-virtual { v1 }, Landroid/view/ViewStub;->inflate()Landroid/view/View;
                const-string v0, "$COMMENT_PROMPT_HOLDER"
                return-void
            """)
            val methods = if (merged) listOf(run, method("A00", "return-void")) else listOf(run)
            return ImmutableClassDef(RUNNABLE_TYPE, FINAL, "Ljava/lang/Object;", listOf("Ljava/lang/Runnable;"),
                null, null, emptyList(), methods)
        }

        fun method(name: String, body: String): Method =
            MutableMethod(ImmutableMethod(RUNNABLE_TYPE, name, emptyList(), "V", FINAL, null, null,
                ImmutableMethodImplementation(3, emptyList(), null, null))).apply {
                addInstructionsWithLabels(0, body.trimIndent().lines().map(String::trim).filter(String::isNotEmpty).joinToString("\n"))
            }.let(ImmutableMethod::of)
    }
}
