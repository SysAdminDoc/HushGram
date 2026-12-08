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
 */
public final class StoryScrubber {
    private static volatile boolean logged;

    private StoryScrubber() {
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
