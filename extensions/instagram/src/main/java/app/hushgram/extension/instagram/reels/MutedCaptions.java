/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import androidx.annotation.VisibleForTesting;

import java.util.function.IntSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Captions when the sound is off (#1185): Instagram's captions show on a reel while its sound is off.
 *
 * <p>Instagram keeps its own Captions switch as a per-user setting, show_video_captions (0x15136812,
 * off to start), and one reader answers it for every place that decides whether a video's captions
 * show (LX/05vR;->A02 on 386614099). The patch asks {@link #captionsOn} first in that reader, and a yes
 * answers on in place of the setting. It says yes with the switch on while the reel on screen plays
 * with its sound off, read through the Reels controller the way the speaker icon reads it
 * ({@link ReelTapAndVolume#soundOn}). With the sound on, the switch off, HushGram paused, before the
 * settings are read, or before a reel has started, the setting's own answer stands, so a Captions
 * switch turned on in Instagram keeps captions on either way. Instagram reads the setting as it lays a
 * reel out, so a reel already showing keeps what it had until the next one. Never throws.
 */
public final class MutedCaptions {
    /** The hook's name in a failure report. */
    static final String HOOK = "captions when the sound is off";
    /** Counted each time the reader answers on because the sound is off. */
    static final String SHOWN = "captions shown while the sound is off";

    /** The reel on screen's sound, 1 on, 0 off, -1 when it can't be told. Swapped in tests. */
    @VisibleForTesting
    static volatile IntSupplier sound = ReelTapAndVolume::soundOn;

    /** Whether the last answer was yes, so the log line comes once each time captions turn on. */
    private static volatile boolean answeredOn;

    private MutedCaptions() {
    }

    /**
     * The hook, first thing in Instagram's read of its Captions setting: true to answer on. Yes with
     * the switch on while the reel on screen plays with its sound off. Never throws.
     */
    public static boolean captionsOn() {
        try {
            HookStatus.invoked(FamilyNames.REEL_TAP_AND_VOLUME);
            boolean on = Utils.settingsReady() && Settings.REEL_CAPTIONS_WHEN_MUTED.get() && sound.getAsInt() == 0;
            boolean was = answeredOn;
            answeredOn = on;
            if (!on) return false;
            HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, SHOWN);
            if (!was) Logger.printDebug(() -> "Captions when the sound is off: the reel is muted, captions on");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, HOOK, failure);
            return false;
        }
    }

    /** Puts the sound back to the controller's and forgets the last answer. For tests. */
    @VisibleForTesting
    static void forget() {
        sound = ReelTapAndVolume::soundOn;
        answeredOn = false;
    }
}
