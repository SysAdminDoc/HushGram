/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.view.View;

import androidx.annotation.Nullable;

/**
 * What the Hold for 2x on feed videos patch fills in for the speed button on feed videos (#976): the
 * cover of the video the feed's video player has, which sits in the video's frame, the post it plays,
 * whether that post is an ad, and the speed setter Instagram's own 2x reset calls on the player.
 *
 * <p>Apart from {@link FeedSpeedButton} for the reason {@link FeedSeekReader} is: a stub the phone's
 * verifier refused would take the class the player's progress callback calls down with it. Only
 * FeedSpeedButton reaches this class, inside its tries. Each stub works in its own parameters.
 */
final class FeedSpeedReader {
    private FeedSpeedReader() { }

    /** Filled in by the patch: the cover of the video [player] has now, or null while it has none. */
    @Nullable
    static View view(Object player) {
        return null;
    }

    /** Filled in by the patch: the post [player] has now, or null while it has none. */
    @Nullable
    static Object media(Object player) {
        return null;
    }

    /**
     * Filled in by the patch: sets [player]'s video to play at [speed] through the setter Instagram's
     * 2x reset calls. True once it's called the setter, false while the player has no video.
     */
    static boolean setSpeed(Object player, float speed) {
        return false;
    }

    /** Filled in by the patch: [media]'s ad details, null when it isn't an ad. */
    @Nullable
    static Object adDetailsOf(Object media) {
        return null;
    }
}
