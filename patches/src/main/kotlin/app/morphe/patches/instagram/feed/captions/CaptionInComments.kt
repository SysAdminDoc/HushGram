/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.captions

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val CAPTION_SHEET_PATCH = "Hide captions"

internal const val CAPTION_IN_COMMENTS_STATUS = "reelCaptionInComments"

/**
 * The comments sheet's argument saying the caption goes at the top of the comments, as a post's
 * comments have it. Instagram keeps the key: it's the name the sheet's arguments carry it under.
 */
internal const val SHOW_CAPTION_AS_COMMENT = "show_caption_as_comment"

/** The argument a comments sheet opened from the Reels viewer carries, which the arguments' parser reads too. */
internal const val IS_REELS_VIEWER = "is_reels_viewer"

internal const val CAPTION_AS_COMMENT = "$HIDE_CAPTIONS->captionAsComment(Landroid/os/BaseBundle;)I"

private const val BUNDLE = "Landroid/os/Bundle;"

private val GET_BOOLEAN = setOf(
    "Landroid/os/BaseBundle;->getBoolean(Ljava/lang/String;Z)Z",
    "Landroid/os/Bundle;->getBoolean(Ljava/lang/String;Z)Z",
)

/**
 * The comments sheet arguments' parser's read of [SHOW_CAPTION_AS_COMMENT]: its class and method, the
 * move-result holding the answer and the register holding the arguments.
 */
internal class CaptionInCommentsSite(val type: String, val name: String, val result: Int, val register: Int, val arguments: Int)

private fun refuse(detail: String): Nothing = throw PatchException("$CAPTION_SHEET_PATCH: $detail")

private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

/** The register holding the key loaded at [at]: a const-string's, or the move-result after a pool's answer. */
private fun keyRegister(code: List<Instruction>, at: Int): Int? = when (code[at].opcode) {
    Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO -> (code[at] as OneRegisterInstruction).registerA
    else -> code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT }?.let { (it as OneRegisterInstruction).registerA }
}

/**
 * Finds the one place that turns a comments sheet's arguments back into the sheet's settings and reads
 * [SHOW_CAPTION_AS_COMMENT] from them (#893): a static method taking only a Bundle that loads that key
 * and [IS_REELS_VIEWER], the key loaded (or asked of Redex's string pool), the next call a `getBoolean`
 * on the arguments handed that key, and its move-result right after. Putting the key into a Bundle is a
 * `putBoolean`, so the builder of the arguments doesn't count. Fails before anything changes when there
 * isn't exactly one such read or something jumps past its answer, since that's an update this patch
 * hasn't seen.
 */
internal fun BytecodePatchContext.findCaptionInComments(): CaptionInCommentsSite {
    val reads = mutableListOf<CaptionInCommentsSite>()
    classesLoadingString(SHOW_CAPTION_AS_COMMENT).forEach { classDef ->
        classDef.methods.forEach { method ->
            if (!AccessFlags.STATIC.isSet(method.accessFlags) || method.parameterTypes.map(CharSequence::toString) != listOf(BUNDLE)) {
                return@forEach
            }
            val code = method.implementation?.instructions?.toList() ?: return@forEach
            if (code.indices.none { stringLoadedAt(code, it) == IS_REELS_VIEWER }) return@forEach
            code.indices.filter { stringLoadedAt(code, it) == SHOW_CAPTION_AS_COMMENT }.forEach { at ->
                val key = keyRegister(code, at) ?: return@forEach
                val call = (at + 1 until code.size).firstOrNull { code[it].methodReference() != null } ?: return@forEach
                if (code[call].methodReference().toString() !in GET_BOOLEAN) return@forEach
                val read = code[call] as? FiveRegisterInstruction ?: return@forEach
                if (read.registerD != key) return@forEach
                val result = code.getOrNull(call + 1)
                if (result?.opcode != Opcode.MOVE_RESULT) refuse("${classDef.type}->${method.name} reads $SHOW_CAPTION_AS_COMMENT into nothing")
                if (call + 2 in method.jumpTargets()) refuse("something in ${classDef.type}->${method.name} jumps past its read of $SHOW_CAPTION_AS_COMMENT")
                if ((result as OneRegisterInstruction).registerA == read.registerC) refuse("${classDef.type}->${method.name} reads $SHOW_CAPTION_AS_COMMENT over its arguments")
                reads += CaptionInCommentsSite(classDef.type, method.name, call + 1, (result as OneRegisterInstruction).registerA, read.registerC)
            }
        }
    }
    return reads.singleOrNull() ?: refuse("expected one read of the comments sheet's $SHOW_CAPTION_AS_COMMENT, found ${reads.size}")
}

/** [findCaptionInComments], or null with a warning, so the rest of Hide captions still goes in. */
internal fun BytecodePatchContext.findCaptionInCommentsOrWarn(): CaptionInCommentsSite? = try {
    findCaptionInComments()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $CAPTION_SHEET_PATCH goes in without the caption at the top of reel comments.")
    null
}

/**
 * Right after the parser's move-result, hands the arguments to [CAPTION_AS_COMMENT] and puts its answer
 * in the same register: Instagram's own answer, or 1 for a reel's comments with Caption at the top of
 * reel comments on. A 1 makes the sheet's list start with the caption row a post's comments have.
 */
internal fun BytecodePatchContext.writeCaptionInComments(site: CaptionInCommentsSite) {
    val method = mutableClassDefBy(site.type).methods.single {
        it.name == site.name && AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(CharSequence::toString) == listOf(BUNDLE)
    }
    method.addInstructions(
        site.result + 1,
        """
            invoke-static/range { v${site.arguments} .. v${site.arguments} }, $CAPTION_AS_COMMENT
            move-result v${site.register}
        """,
    )
}
