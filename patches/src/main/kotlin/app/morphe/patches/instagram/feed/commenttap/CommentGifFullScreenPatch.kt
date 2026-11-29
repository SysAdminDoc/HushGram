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
import app.morphe.patches.instagram.misc.comment.saveCommentPhotoPatch
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities

internal const val COMMENT_GIF_FULL_SCREEN_STATUS = "commentGifFullScreen"

private const val PATCH = "Open comment GIFs full screen"

internal const val GIF_FULL_SCREEN = "$EXTENSION_PACKAGE/comment/CommentGifFullScreen;"
internal const val GIF_TAPPED = "$GIF_FULL_SCREEN->tapped(Ljava/lang/Object;Ljava/lang/Object;Landroid/view/MotionEvent;)I"

/**
 * First in each of [sites]' single taps, hands [GIF_TAPPED] the row's activity, its comment and the
 * tap. On a yes the GIF opened full screen, and the tap answers true, taken, without going on to the
 * reply; otherwise the tap runs as it was. The three registers it borrows hold nothing yet.
 */
internal fun BytecodePatchContext.openGifsFullScreen(sites: List<CommentTapSite>) {
    for (site in sites) {
        val tap = mutableClassDefBy(site.listener).methods.single(::isSingleTap)
        if (0 in tap.jumpTargets()) throw PatchException("$PATCH: ${site.listener}->$SINGLE_TAP jumps back to its start")
        tap.requireLocals(PATCH, 3)
        val self = tap.localRegisterCount()
        tap.addInstructionsWithLabels(
            0,
            """
                move-object/from16 v0, v$self
                iget-object v0, v0, ${site.row}
                iget-object v1, v0, ${site.activity}
                iget-object v0, v0, ${site.comment}
                move-object/from16 v2, v${self + 1}
                invoke-static { v1, v0, v2 }, $GIF_TAPPED
                move-result v0
                if-eqz v0, :stock_tap
                const/4 v0, 0x1
                return v0
            """,
            ExternalLabel("stock_tap", tap.getInstruction(0)),
        )
    }
}

/**
 * A tap on a comment's GIF or sticker opens it full screen (#918). See CommentGifFullScreen in the
 * extension.
 *
 * The GIF is a view inside the comment's row, and the row's tap listener reads a tap on it as Reply
 * like a tap anywhere else on the row. The hook asks the extension first in the listener's single
 * tap; the extension finds the GIF under the tap and reads its files the way Save comment photo
 * does, so it takes that patch. In the default selection with its switch off.
 */
@Suppress("unused")
val commentGifFullScreenPatch = bytecodePatch(
    name = "Open comment GIFs full screen",
    description = "Tapping a GIF in a comment opens it full screen instead of starting a reply. " +
        "It can show the GIF's name there, with a button to copy it. " +
        "Starts off. Turn it on in HushGram settings > Comments.",
) {
    category("Comments")
    dependsOn(settingsPatch, instagramExtensionPatch, saveCommentPhotoPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(COMMENT_GIF_FULL_SCREEN_STATUS)
        openGifsFullScreen(commentTaps(PATCH))
        enableStatus(COMMENT_GIF_FULL_SCREEN_STATUS)
    }
}
