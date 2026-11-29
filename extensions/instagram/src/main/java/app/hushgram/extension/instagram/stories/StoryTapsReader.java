/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import androidx.annotation.Nullable;

/**
 * What the Stop swipe up to reply patch fills in beside its side tap guards (#887): a move to the
 * story after or before, through the story viewer's own tap forward and tap back handlers, handed
 * no tap position, as Instagram's own seek past a video's end hands them.
 *
 * <p>Apart from {@link StoryTaps} for the reason StorySeekReader is: a stub the phone's verifier
 * refused would take the class the viewer's tap handlers call down with it. Each stub is handed the
 * viewer, ReelViewerFragment, and a null that stands for the tap's x and y.
 */
final class StoryTapsReader {
    private StoryTapsReader() { }

    /** Filled in by the patch: moves to the story after, as a tap on the right does. True once it's called the viewer. */
    static boolean forward(Object viewer, @Nullable Float none) {
        return false;
    }

    /** Filled in by the patch: moves to the story before, as a tap on the left does. True once it's called the viewer. */
    static boolean back(Object viewer, @Nullable Float none) {
        return false;
    }
}
