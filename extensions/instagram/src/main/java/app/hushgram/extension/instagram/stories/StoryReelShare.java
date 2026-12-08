/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for Tap a shared reel to pause, a switch of the "Stop swipe up to reply" patch (#1067).
 *
 * <p>A reel someone shares to their story sits on it as a sticker. A tap on the sticker reaches the
 * story's sticker controller, which hands the reel to its listener, and the listener opens the reel
 * in place of the story. The patch asks {@link #pausesInstead} right before that call, with the
 * controller, and a yes returns before the reel opens.
 *
 * <p>With the switch on, the tap pauses the story the way Tap the middle to pause does, with the
 * pause mark, and the next tap on the reel plays it on ({@link StoryTaps}). Instagram's Watch full
 * reel button has a listener of its own, so it still opens the reel. The pause goes through Seek bar
 * on stories' stubs, as a tap in the middle does, so without that patch the reel opens as before.
 *
 * <p>Fails open: with the switch off, HushGram paused, the settings not read yet, a controller that
 * isn't on the story viewer or anything thrown, the tap opens the reel the way Instagram has it.
 */
public final class StoryReelShare {
    static final String TAP = "shared reel tap";

    /** The controller's fragment, through the patch's stubs; tests stand in. */
    interface Reel {
        @Nullable Object viewer(Object controller);
        boolean isStoryViewer(@Nullable Object viewer);
    }

    static final Reel PATCHED = new Reel() {
        @Override public Object viewer(Object controller) { return StoryReelShareReader.viewer(controller); }
        @Override public boolean isStoryViewer(Object viewer) { return StoryReelShareReader.isStoryViewer(viewer); }
    };

    private static Reel reel = PATCHED;

    private StoryReelShare() {
    }

    /**
     * Injected right before the story's sticker controller hands a shared reel to its listener to
     * open, with the controller. True keeps the reel closed, since the tap paused the story or played
     * it on instead. Never throws.
     */
    public static boolean pausesInstead(@Nullable Object controller) {
        try {
            HookStatus.invoked(FamilyNames.STORY_SWIPE_REPLY);
            if (controller == null || !Utils.settingsReady() || !Settings.STORY_REEL_SHARE_PAUSE.get()) return false;
            Object viewer = reel.viewer(controller);
            if (viewer == null || !reel.isStoryViewer(viewer)) return false;
            return StoryTaps.reelShareTapped(viewer);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SWIPE_REPLY, TAP, failure);
            return false;
        }
    }

    @VisibleForTesting
    static void reelForTests(@Nullable Reel stand) {
        reel = stand == null ? PATCHED : stand;
    }
}
