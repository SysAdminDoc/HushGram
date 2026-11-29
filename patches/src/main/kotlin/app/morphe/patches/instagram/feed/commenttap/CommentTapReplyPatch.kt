/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.commenttap

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities

internal const val COMMENT_TAP_REPLY_STATUS = "commentTapReply"

private const val PATCH = "Don't reply on comment tap"

internal const val TAP_REPLY = "$EXTENSION_PACKAGE/comment/CommentTapReply;"
internal const val SKIP_REPLY = "$TAP_REPLY->skipReply()I"

/**
 * Asks [SKIP_REPLY] in each of [sites]' single taps right before the tap reads its reply reason,
 * and on a yes goes straight to the return after the reply, answering true as the tap does once
 * it has started one: the tap is taken, and nothing opens. Everything the tap does before that,
 * cancelling a reply already open among it, goes on as before.
 */
internal fun BytecodePatchContext.keepTapFromReplying(sites: List<CommentTapSite>) {
    for (site in sites) {
        val tap = mutableClassDefBy(site.listener).methods.single(::isSingleTap)
        val code = tap.code()
        val at = replyAt(code, site.tapToReply)
        if (at < 0 || at in tap.jumpTargets()) throw PatchException("$PATCH: ${site.listener}->$SINGLE_TAP changed before it could be hooked")
        val answer = tap.freeLocalsAt(PATCH, at, 1, targets = listOf(at + 2), highest = 255).single()
        tap.addInstructionsWithLabels(
            at,
            """
                invoke-static { }, $SKIP_REPLY
                move-result v$answer
                if-nez v$answer, :hushgram_no_reply
            """,
            ExternalLabel("hushgram_no_reply", tap.getInstruction(at + 2)),
        )
    }
}

/**
 * A tap on a comment leaves the reply bar and the keyboard closed (#917). See CommentTapReply in
 * the extension.
 *
 * Instagram reads a tap anywhere on a comment's row as Reply. The row's tap listener starts the
 * reply last, with the TAP_TO_REPLY reason, so the hook goes in front of that one step. The Reply
 * link under the comment starts its reply elsewhere, with its own reason, and still does. In the
 * default selection with its switch off.
 */
@Suppress("unused")
val commentTapReplyPatch = bytecodePatch(
    name = "Don't reply on comment tap",
    description = "Tapping a comment no longer opens the reply bar and the keyboard. Reply under the comment still " +
        "does. Starts off. Turn it on in HushGram settings > Comments.",
) {
    category("Comments")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(COMMENT_TAP_REPLY_STATUS)
        keepTapFromReplying(commentTaps(PATCH))
        enableStatus(COMMENT_TAP_REPLY_STATUS)
    }
}
