/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import androidx.annotation.Nullable;

/**
 * What the Stop swipe up to reply patch fills in for Tap a shared reel to pause (#1067): the fragment
 * the story's sticker controller keeps, and whether a fragment is the story viewer, ReelViewerFragment.
 *
 * <p>Apart from {@link StoryReelShare} for the reason StoryTapsReader is: a stub the phone's verifier
 * refused would take the class the sticker controller's tap calls down with it.
 */
final class StoryReelShareReader {
    private StoryReelShareReader() { }

    /** Filled in by the patch: the fragment [controller] keeps a weak reference to, or null. */
    @Nullable
    static Object viewer(Object controller) {
        return null;
    }

    /** Filled in by the patch: whether [viewer] is the story viewer. */
    static boolean isStoryViewer(@Nullable Object viewer) {
        return false;
    }
}
