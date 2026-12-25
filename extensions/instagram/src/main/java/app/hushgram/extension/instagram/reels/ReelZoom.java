/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Pinch to zoom on Reels" patch.
 *
 * <p>Instagram already zooms a reel under two fingers, behind two server flags it reads once a
 * session into its Reels zoom settings: one puts a reel's video in its zoomable component, and
 * the other has the Reels gesture detector start a zoom when a second finger lands. Lifting the
 * fingers lets the video go back, which is Instagram's own handling too. The patch answers both
 * reads through {@link #zoom(int)}, so a change shows after a restart.
 *
 * <p>Instagram turns its zoom on for some accounts by itself (#1234). A zooming reel never hands
 * the pinch to the listener Pinch for clear mode works through, so on those accounts two fingers
 * zoomed even with Pinch to zoom off, and Pinch for clear mode did nothing. While Pinch for clear
 * mode is on and Pinch to zoom is off, both flags say no, so the pinch reaches clear mode on every
 * account.
 */
public final class ReelZoom {
    private ReelZoom() {
    }

    /**
     * Both zoom flags: yes while Pinch to zoom is on, no while Pinch for clear mode is on and in the
     * build instead, so Instagram's own zoom can't take its pinch, and otherwise Instagram's answer
     * ([answer] nonzero for yes). Instagram's answer while HushGram is paused or the settings aren't
     * ready. Never throws.
     */
    public static boolean zoom(int answer) {
        boolean instagram = answer != 0;
        boolean answered = instagram;
        try {
            HookStatus.invoked(FamilyNames.REEL_ZOOM);
            if (Utils.settingsReady()) {
                if (Settings.PINCH_ZOOM_REELS.get()) answered = true;
                else if (pinchClearModeTakesPinch()) answered = false;
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_ZOOM, "reel zoom flag", failure);
            answered = instagram;
        }
        // Instagram's own answer is what differs from one account to another (#1234).
        ReelPinchReport.zoomAsked(instagram, answered);
        return answered;
    }

    /** Whether Pinch for clear mode is on and in the build, so a pinch is meant for clear mode. */
    private static boolean pinchClearModeTakesPinch() {
        return Settings.PINCH_CLEAR_MODE.get() && PatchFamily.REEL_DECLUTTER.inBuild();
    }
}
