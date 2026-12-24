/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.comments

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction

private const val SEARCH_PROMPT_PATCH = "Hide comments"

/**
 * The name the runnable showing a comment sheet's Meta AI search prompt gives the prompt's view holder
 * in its null checks, a Kotlin property name Redex keeps (0lvm.run on 460's 386614099).
 */
internal const val COMMENT_PROMPT_HOLDER = "blueLinkViewHolder"

/** Asked at the top of that runnable: non-zero leaves the prompt out for this sheet. */
internal const val COMMENT_PROMPT_LEFT_OUT = "$EXTENSION_PACKAGE/feed/CommentSheetExtras;->promptLeftOut()I"

private const val PROMPT_RUNNABLE = "Ljava/lang/Runnable;"
private const val PROMPT_INFLATE = "Landroid/view/ViewStub;->inflate()Landroid/view/View;"

/**
 * The runnable a comment sheet posts when its post has a Meta AI search prompt (#1170). It inflates the
 * prompt's row from its stub, fills it in and hands it to the comment list's scroll-away header, which
 * then slides the list down by the row's height and back up as the comments scroll. With Hide search
 * suggestions in comments on, the extension sets the row gone, yet the header still slides the list.
 * [write] asks the extension first and returns when it says so, the way a sheet with no prompt never
 * posts the runnable at all, so the row is never made and the comments scroll like they do there.
 */
internal class CommentSearchPrompt(val method: MutableMethod) {
    fun write() {
        method.addInstructionsWithLabels(
            0,
            """
                invoke-static {}, $COMMENT_PROMPT_LEFT_OUT
                move-result v0
                if-eqz v0, :show
                return-void
            """.trimIndent(),
            ExternalLabel("show", method.getInstruction(0)),
        )
    }
}

internal fun BytecodePatchContext.findCommentSearchPrompt(): CommentSearchPrompt {
    val runs = classesLoadingString(COMMENT_PROMPT_HOLDER).filter { PROMPT_RUNNABLE in it.interfaces }.flatMap { owner ->
        owner.methods.filter { it.isPromptRun() && loadsString(it, COMMENT_PROMPT_HOLDER) }.map { owner to it }
    }
    val (owner, run) = runs.singleOrNull()
        ?: searchPromptRefusal("expected one runnable naming \"$COMMENT_PROMPT_HOLDER\", found ${runs.size}")
    val where = "${owner.type}->run"
    val code = run.implementation?.instructions?.toList() ?: emptyList()
    if (code.none { it.names(PROMPT_INFLATE) }) searchPromptRefusal("$where inflates no view stub")
    if (code.none { it.names(COMMENT_LIST_VIEW_MODEL) }) searchPromptRefusal("$where doesn't read the comment sheet's view model")
    // A runnable Redex merged with others would switch on a case key, and the return would stop them all.
    if (code.any { it.opcode == Opcode.PACKED_SWITCH || it.opcode == Opcode.SPARSE_SWITCH }) searchPromptRefusal("$where switches")
    if (owner.methods.count { it.name != "<init>" && it.name != "<clinit>" } != 1) searchPromptRefusal("${owner.type} does more than run")
    if (0 in run.jumpTargets()) searchPromptRefusal("$where jumps back to its first instruction")
    if ((run.implementation?.registerCount ?: 0) < 2) searchPromptRefusal("$where has no local to borrow")
    return CommentSearchPrompt(mutableClassDefBy(owner.type).methods.single { it.isPromptRun() })
}

/** [findCommentSearchPrompt], or null with a warning, so the other switches still go in. */
internal fun BytecodePatchContext.findCommentSearchPromptOrWarn(): CommentSearchPrompt? = try {
    findCommentSearchPrompt()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $SEARCH_PROMPT_PATCH goes in leaving the room a hidden search suggestion keeps.")
    null
}

private fun Method.isPromptRun() = name == "run" && parameterTypes.isEmpty() && returnType == "V"

private fun Instruction.names(text: String) = (this as? ReferenceInstruction)?.reference?.toString()?.contains(text) == true

private fun searchPromptRefusal(detail: String): Nothing = throw PatchException("$SEARCH_PROMPT_PATCH: $detail")
