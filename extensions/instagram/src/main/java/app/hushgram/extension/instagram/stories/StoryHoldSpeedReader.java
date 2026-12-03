/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.view.View;

import androidx.annotation.Nullable;

/**
 * What the Speed button on stories patch fills in for Hold for 2x on video stories (#967): a story's
 * media type, which tells a video from a photo or anything else, the viewer's resume, and the story
 * viewer's view, which Only at the sides measures a hold against.
 *
 * <p>Apart from {@link StoryHoldSpeed} for the reason StorySpeedReader is: a stub the phone's verifier
 * refused would take the class the hold handler calls down with it. Only StoryHoldSpeed reaches this
 * class, inside its tries.
 */
final class StoryHoldSpeedReader {
    private StoryHoldSpeedReader() { }

    /**
     * Filled in by the patch: the media type of [item], a story, as the story itself answers it (an
     * enum named VIDEO, PHOTO, LIVE and so on). Null for anything else.
     */
    @Nullable
    static Object mediaType(Object item) {
        return null;
    }

    /**
     * Filled in by the patch: plays [viewer]'s story again through the viewer's own resume, with the
     * reason lifting a finger gives it. True once it's called the resume.
     */
    static boolean resume(Object viewer) {
        return false;
    }

    /** Filled in by the patch: the view of [viewer], the story viewer, for Only at the sides. Null before it has one. */
    @Nullable
    static View view(Object viewer) {
        return null;
    }
}
