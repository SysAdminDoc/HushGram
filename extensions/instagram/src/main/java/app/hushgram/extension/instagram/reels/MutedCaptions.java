/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.IntSupplier;
import java.util.function.ObjIntConsumer;
import java.util.function.ToIntFunction;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Captions when the sound is off (#1185): Instagram's captions show on a reel or a feed video while its sound is off.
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
 *
 * <p>Home's video player reads that switch only when it binds a video, so feed videos get their own
 * hook: the feed's sound setter, which every feed video start and every tap on its speaker goes
 * through, hands {@link #feedSound} its audio controller and whether the sound is on. With the switch
 * on, a video starting muted gets its captions turned on through the player's own subtitle call, the
 * one the video's Captions menu row makes, and sound coming on turns off the captions HushGram turned
 * on. Instagram's own Captions switch on keeps them on.
 *
 * <p>The Reels controller outlives the Reels tab, so without more the reader would answer by the last
 * reel's sound while a feed video asks. A feed video start or sound change marks the feed as in front
 * and a reel start ({@link #reelStarting}) marks Reels again: the reader answers on only for Reels.
 */
public final class MutedCaptions {
    /** The hook's name in a failure report. */
    static final String HOOK = "captions when the sound is off";
    /** Counted each time the reader answers on because the sound is off. */
    static final String SHOWN = "captions shown while the sound is off";
    /** The feed hook's name in a failure report. */
    static final String FEED_HOOK = "feed captions when the sound is off";
    /** Counted each time a feed video starting or turning muted gets its captions turned on. */
    static final String FEED_SHOWN = "feed captions shown while the sound is off";

    /** The reel on screen's sound, 1 on, 0 off, -1 when it can't be told. Swapped in tests. */
    @VisibleForTesting
    static volatile IntSupplier sound = ReelTapAndVolume::soundOn;

    /** Turns a feed player's captions on (1) or off (0), handed the feed's audio controller. Swapped in tests. */
    @VisibleForTesting
    static volatile ObjIntConsumer<Object> turn = MutedCaptions::subtitles;

    /** Instagram's own Captions switch as the feed reads it, 1 on, 0 off, -1 when it can't be told. Swapped in tests. */
    @VisibleForTesting
    static volatile ToIntFunction<Object> own = MutedCaptions::instagramCaptions;

    /** Whether the last answer was yes, so the log line comes once each time captions turn on. */
    private static volatile boolean answeredOn;

    /** Whether a feed video started or changed its sound after the last reel started. */
    private static volatile boolean feedInFront;

    /** The feed audio controllers whose player HushGram turned captions on for, weakly. */
    private static final Set<Object> shownOn = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private MutedCaptions() {
    }

    // ------------------------------------------------------------------ what the patch fills in

    /** Filled in by the patch: the feed player's subtitle call, on (1) or off (0). Only a feed audio controller may be passed. */
    public static void subtitles(Object audio, int on) {
    }

    /** Filled in by the patch: Instagram's Captions switch read through its reader, 1 on, 0 off, -1 when it can't be told. */
    public static int instagramCaptions(Object audio) {
        return -1;
    }

    // ------------------------------------------------------------------ the hooks

    /**
     * The hook, first thing in Instagram's read of its Captions setting: true to answer on. Yes with
     * the switch on while the reel on screen plays with its sound off and no feed video has started
     * since it did. Never throws.
     */
    public static boolean captionsOn() {
        try {
            HookStatus.invoked(FamilyNames.REEL_TAP_AND_VOLUME);
            boolean on = Utils.settingsReady() && Settings.REEL_CAPTIONS_WHEN_MUTED.get() && !feedInFront
                    && sound.getAsInt() == 0;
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

    /** Called as a reel starts: Reels are in front again, so the reader goes by the reel's sound. */
    static void reelStarting() {
        feedInFront = false;
    }

    /**
     * The hook, first thing in the feed's sound setter, handed the feed's audio controller and 1 when
     * the sound goes on, 0 when it goes off. With the switch on, a muted video gets its captions on, and
     * sound coming on takes off the captions HushGram turned on, unless Instagram's own switch is on.
     * Never throws.
     */
    public static void feedSound(@Nullable Object audio, int on) {
        try {
            feedInFront = true;
            if (audio == null) return;
            HookStatus.invoked(FamilyNames.REEL_TAP_AND_VOLUME);
            boolean want = on == 0 && Utils.settingsReady() && Settings.REEL_CAPTIONS_WHEN_MUTED.get();
            if (want) {
                if (own.applyAsInt(audio) == 1) {
                    shownOn.remove(audio);
                    return;
                }
                turn.accept(audio, 1);
                HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, FEED_SHOWN);
                if (shownOn.add(audio)) Logger.printDebug(() -> "Captions when the sound is off: the feed video is muted, captions on");
            } else if (shownOn.remove(audio) && own.applyAsInt(audio) != 1) {
                turn.accept(audio, 0);
                Logger.printDebug(() -> "Captions when the sound is off: the feed video has sound, captions off");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, FEED_HOOK, failure);
        }
    }

    /** Puts the sound and the feed calls back to the real ones and forgets the last answers. For tests. */
    @VisibleForTesting
    static void forget() {
        sound = ReelTapAndVolume::soundOn;
        turn = MutedCaptions::subtitles;
        own = MutedCaptions::instagramCaptions;
        answeredOn = false;
        feedInFront = false;
        shownOn.clear();
    }
}
