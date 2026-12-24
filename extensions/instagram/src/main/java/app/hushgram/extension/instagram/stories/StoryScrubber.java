/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for Scrub through stories, which rides on the "Seek bar on stories" patch (#1000).
 *
 * <p>Instagram's story viewer has a scrubber of its own along the bottom of a story, the row a
 * highlight gets for moving between its items. Whether a viewer offers it is one flag of the
 * options the viewer opens with, ReelViewerConfig, which the highlight screens set and the stories
 * row leaves off. Every way of opening the viewer builds those options through one constructor, so
 * the patch hands the flag through {@link #scrubber(int)} right before the constructor stores it.
 * Instagram's own checks on the story (its kind, its items) still decide where the scrubber shows,
 * and nothing about what's seen changes: moving to an item is the same as tapping through to it.
 *
 * <p>The scrubber's binder hides it whenever it builds its list of items again. For new stories opened
 * from a profile it took that path at every move through the same reel, so {@link #reelCompared} and
 * {@link #keepShown} keep it open there while the switch is on.
 */
public final class StoryScrubber {
    private static volatile boolean logged;
    private static volatile boolean loggedKept;

    /** Whether the scrubber's binder last found the reel it binds to be the one it bound before. Main thread. */
    private static boolean sameReel;

    private StoryScrubber() {
    }

    /**
     * Injected in the scrubber's binder right after it compares the story's reel with the one it last
     * bound (#1000), with the answer, non-zero for the same reel. Never throws.
     */
    public static void reelCompared(int same) {
        sameReel = same != 0;
    }

    /**
     * Asked by the scrubber's binder right before it hides the scrubber, at the end of the path that
     * builds its list of items again (#1000). Instagram takes that path for another person's reel, and
     * also for the same reel when its thumbnails don't add up to its items, as for new stories opened
     * from a profile, which closed the scrubber at every move. Yes, which keeps it open, only for the
     * same reel with the switch on. No otherwise, while paused, before the settings are ready, or when
     * anything goes wrong. Never throws.
     */
    public static boolean keepShown() {
        boolean same = sameReel;
        sameReel = false;
        try {
            if (!same || !Utils.settingsReady() || !Settings.STORY_SCRUBBER.get()) return false;
            if (!loggedKept) {
                loggedKept = true;
                Logger.printDebug(() -> "Scrub through stories: kept the scrubber open through a reel's items");
            }
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SEEK_BAR, "story scrubber kept", failure);
            return false;
        }
    }

    /**
     * Injected right before ReelViewerConfig's constructor stores whether the viewer offers its
     * scrubber. Answers yes when Instagram already asked for one, and when the switch is on;
     * otherwise, while paused, before the settings are ready, or when anything goes wrong, Instagram's
     * own [instagrams] (non-zero for yes). Never throws.
     */
    public static boolean scrubber(int instagrams) {
        boolean asked = instagrams != 0;
        try {
            HookStatus.invoked(FamilyNames.STORY_SEEK_BAR);
            if (asked || !Utils.settingsReady() || !Settings.STORY_SCRUBBER.get()) return asked;
            if (!logged) {
                logged = true;
                Logger.printDebug(() -> "Scrub through stories: the story viewer offers its scrubber");
            }
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SEEK_BAR, "story scrubber", failure);
            return asked;
        }
    }
}
