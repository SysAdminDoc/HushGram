/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.view.HapticFeedbackConstants;
import android.view.View;

import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * The short tick a tap on one of HushGram's Download icons plays while Vibrate when you tap
 * Download is on (#792): beside a post, beside a reel, on a story and on a song's page. It's the
 * tick a key press plays, so the phone's own touch feedback setting still decides whether it's
 * felt. A press and hold gets Android's own long press tick, never this one as well.
 */
public final class DownloadTick {
    private DownloadTick() {
    }

    /** Whether a tap ticks. Paused answers no. Never throws. */
    static boolean on() {
        try {
            return Utils.settingsReady() && Settings.DOWNLOAD_BUTTON_TICK.get();
        } catch (Throwable failure) {
            return false;
        }
    }

    /** Ticks [view], the icon a tap of [family]'s came from, while the switch is on. Never throws. */
    public static void tick(@Nullable View view, String family) {
        if (view == null || !on()) return;
        try {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        } catch (Throwable failure) {
            HookStatus.threw(family, "download icon tick", failure);
        }
    }
}
