/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.captions

import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities

internal const val HIDE_CAPTIONS_STATUS = "hideCaptions"

/**
 * Takes the caption off feed posts and reels (#395). See HideCaptions in the extension.
 *
 * Instagram 453 draws a feed post's caption as a declarative component with no view of its own, so
 * the patch asks the extension at the start of the caption's render and a yes draws nothing (see
 * [findFeedCaption]). A reel's caption is declarative too, with a host view the extension can set
 * gone, but its room stayed under the username (#680), so its renders get the same question (see
 * [findReelCaptions]). The extension still sets any caption host it finds by id gone, which the
 * application-start hook the settings patch already writes starts watching. The patch switches the
 * status method on, and the settings screen then offers the switch. In the default selection with
 * its switch off. Its second switch, Hide captions on reels (#893), answers the reel renders alone. A third,
 * Caption at the top of reel comments (#893), answers the comments sheet's own question of whether its
 * caption row goes first (see [findCaptionInComments]); a build where that can't be found goes in without it.
 */
@Suppress("unused")
val hideCaptionsPatch = bytecodePatch(
    name = "Hide captions",
    description = "Takes the caption off posts in your feed and off reels. The post stays, and the comments sheet " +
        "still shows it. A second switch takes it off reels alone, and a third starts a reel's comments with its " +
        "caption. All start off. Turn them on in HushGram settings > Feed and Reels.",
) {
    category("Interaction")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(HIDE_CAPTIONS_STATUS)
        requireStatusMethod(CAPTION_IN_COMMENTS_STATUS)
        val feed = findFeedCaption()
        val reels = findReelCaptions(feed)
        val comments = findCaptionInCommentsOrWarn()
        feed.write(this)
        reels.forEach { it.write(this) }
        comments?.let {
            writeCaptionInComments(it)
            enableStatus(CAPTION_IN_COMMENTS_STATUS)
        }
        enableStatus(HIDE_CAPTIONS_STATUS)
    }
}
