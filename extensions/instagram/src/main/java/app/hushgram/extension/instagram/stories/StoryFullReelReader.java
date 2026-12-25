/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.view.View;

import androidx.annotation.Nullable;

/**
 * What the Stop swipe up to reply patch fills in for Watch full reel in the menu (#1067): the line of
 * a story's header a Watch full reel listener of a kind goes on.
 *
 * <p>Apart from {@link StoryFullReel} for the reason StoryTapsReader is: a stub the phone's verifier
 * refused would take the class the header's listener calls down with it.
 */
final class StoryFullReelReader {
    private StoryFullReelReader() { }

    /**
     * Filled in by the patch: the line of [component], the header's subtitle view component, that a
     * listener of [kind] opening the full reel goes on, or null for a kind that opens something else.
     */
    @Nullable
    static View line(Object component, int kind) {
        return null;
    }
}
