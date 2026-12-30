/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.captions

import app.morphe.patcher.patch.patch
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities

internal const val EXPAND_CAPTIONS_STATUS = "expandCaptions"

/**
 * Shows more of a feed post's caption before "more" (#771). See CaptionLength in the extension.
 *
 * Instagram builds a caption's text in one place for every surface and cuts it with a helper that
 * takes the line count to stop at, one or two lines depending on the feed. The patch asks the
 * extension for that count right before the cut, with the surface the post shows on, so the feeds
 * get the count picked in settings, reels the whole caption on their own switch (#752), and stories
 * keep Instagram's (see [findCaptionTrim]). The Reels tab's own caption, which Instagram draws
 * without that builder, asks the same reels switch where it settles its line count, and whether its
 * caption is open wherever it reads that, so it draws the caption open on the reel rather than cut
 * short with a "..." that opens the caption sheet (#821, see [findReelCaptionLines] and
 * [findReelCaptionOpens]); a line count picked for reels (#771) cuts there instead.
 * Where that one place, and the open caption's builder, read the caption or its translation out of
 * the post's comment, the caption goes past the extension first, which takes its hashtags out on the
 * feeds or reels when their switch is on (#771, see [findCaptionText] and CaptionHashtags). Instagram
 * then makes what's left tappable as usual.
 * Where both caption spans' taps land, the method picking between opening the caption on the post and
 * the comments sheet asks the extension first, which picks the post for the feeds with Open captions
 * on the post on (discussion #1168, see [findCaptionInPlace]); a build where it can't be found goes in
 * without that switch. A reel caption's tap goes through a method of its own that posts the same event,
 * and with Open captions on the reel on it goes without the delegate that opens the caption sheet, so the
 * caption opens and closes on the reel ([findReelCaptionTap]). The feed's caption spans the Reels viewer
 * draws post those events from the feed's tap instead, so the reels answer yes there too and the screen
 * hearing the events swaps a reel's delegate for its own ([findReelCaptionEvents]). Both need the feed's
 * tap found first.
 * The patch switches the status method on, and the settings screen then offers the switch. In the
 * default selection with its switch off.
 */
@Suppress("unused")
val expandCaptionsPatch = patch(
    name = "Expand captions",
    description = "Shows the whole caption on posts in your feed and on reels, or as many lines as you pick, " +
        "before \"more\", and can take the hashtags out of captions. Stories stay as they are. Starts off. " +
        "Turn them on in HushGram settings > Feed and Reels.",
) {
    category("Comments")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(EXPAND_CAPTIONS_STATUS)
        requireStatusMethod(CAPTION_IN_PLACE_STATUS)
        requireStatusMethod(REEL_CAPTION_IN_PLACE_STATUS)
        val reels = findReelCaptionLines()
        val opens = findReelCaptionOpens()
        val trim = findCaptionTrim()
        val text = findCaptionText(trim)
        val inPlace = findCaptionInPlaceOrWarn()
        val reelInPlace = inPlace?.let { findReelCaptionTapOrWarn(it) }
        val reelEvents = inPlace?.let { findReelCaptionEventsOrWarn(it) }
        trim.write()
        text.write()
        reels.forEach { it.write() }
        // After the line counts: their hook is found by the flag's read right before its branch.
        opens.forEach { it.write() }
        inPlace?.let {
            writeCaptionInPlace(it)
            enableStatus(CAPTION_IN_PLACE_STATUS)
        }
        reelInPlace?.let { writeReelCaptionTap(it) }
        reelEvents?.let { writeReelCaptionEvents(it) }
        if (reelInPlace != null || reelEvents != null) enableStatus(REEL_CAPTION_IN_PLACE_STATUS)
        enableStatus(EXPAND_CAPTIONS_STATUS)
    }
}
