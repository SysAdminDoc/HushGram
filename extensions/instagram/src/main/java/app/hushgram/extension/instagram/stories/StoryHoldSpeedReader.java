/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

/**
 * What the Speed button on stories patch fills in for Hold for 2x on video stories (#967): whether a
 * story is a video, read the way the story viewer's hold handler reads it before it sets up its
 * video scrubber.
 *
 * <p>Apart from {@link StoryHoldSpeed} for the reason StorySpeedReader is: a stub the phone's verifier
 * refused would take the class the hold handler calls down with it. Only StoryHoldSpeed reaches this
 * class, inside its tries.
 */
final class StoryHoldSpeedReader {
    private StoryHoldSpeedReader() { }

    /** Filled in by the patch: whether [item], a story, is a video. False for anything else. */
    static boolean video(Object item) {
        return false;
    }
}
