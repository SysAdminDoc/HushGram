/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.content.Context;
import android.content.res.Resources;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Slide to change the hold speed (#990): while you hold a reel's edge and Instagram plays it at 2x,
 * sliding away from Instagram's lock steps the speed up, 2.5x then 3x, every 48 dp, and sliding back
 * steps it down to 1.5x and 1.25x. Letting go ends the hold the way Instagram ends it, at normal speed.
 *
 * <p>Instagram's hold handler measures each move from where the hold began toward its lock (down on
 * most phones) and locks 2x once that distance passes its own. The patch hands that distance over
 * here ({@link #slid}) just before Instagram compares it, and tells this class each time a hold
 * begins ({@link #began}). The first move of {@link #DECIDE_DP} or more decides the hold: toward the
 * lock, the hold is Instagram's as it always was and every distance goes back untouched, so the lock
 * works. Away from the lock, the hold is a slide: the distance goes back as 0, so Instagram never
 * reaches its lock, and the speed follows the finger through {@link ReelSpeed#slide}. Instagram
 * already keeps the reels pager from moving while a hold lasts, and nothing here touches that.
 *
 * <p>A slide never changes an ad's speed, keeps nothing for the next reels, and leaves the hold to
 * Instagram while the switch is off, HushGram is paused, the settings aren't ready, or anything here
 * fails.
 */
public final class ReelHoldSlide {
    /** The speeds a slide steps through, slowest first; the hold starts at {@link #HELD}. */
    static final float[] SPEEDS = {1.25f, 1.5f, 2f, 2.5f, 3f};

    /** Where Instagram's hold speed, 2x, sits in {@link #SPEEDS}. */
    static final int HELD = 2;

    /** How far a slide goes for each step. */
    static final float STEP_DP = 48f;

    /** How far the first move goes before it decides between Instagram's lock and a slide. */
    static final float DECIDE_DP = 12f;

    /** Counted under the patch's name for each step a slide makes. */
    static final String STEPPED = "hold speed changed by a slide";

    private static final String FAMILY = FamilyNames.KEEP_REEL_SPEED;

    static final int UNDECIDED = 0;
    static final int LOCKING = 1;
    static final int SLIDING = 2;

    /** What a slide does to the reel on screen. {@link #PATCHED} is the patch's; tests stand in. */
    interface Reel {
        /** Puts [speed] on the reel on screen for the rest of the hold. False when it couldn't. */
        boolean slide(float speed);

        /** Whether the reel on screen is an ad. */
        boolean ad();
    }

    static final Reel PATCHED = new Reel() {
        @Override
        public boolean slide(float speed) {
            return ReelSpeed.slide(speed);
        }

        @Override
        public boolean ad() {
            return ReelSpeed.adOnScreen();
        }
    };

    static volatile Reel access = PATCHED;

    /** The hold's mode. Instagram's touch handling runs on the main thread, and so does this. */
    private static int mode = UNDECIDED;

    /** Where in {@link #SPEEDS} the slide put the reel last. */
    private static int step = HELD;

    private ReelHoldSlide() {
    }

    // ------------------------------------------------------------------ hooks

    /** The hook, right after Instagram keeps where a new hold at the edge began. */
    public static void began() {
        try {
            HookStatus.invoked(FAMILY);
            mode = UNDECIDED;
            step = HELD;
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "hold slide start", failure);
        }
    }

    /**
     * The hook, on the distance a move went from where the hold began toward Instagram's lock, in
     * pixels, just before Instagram compares it with its own. [towardLock] as it was, or 0 while the
     * hold is a slide, so the lock never takes.
     */
    public static float slid(float towardLock) {
        try {
            HookStatus.invoked(FAMILY);
            if (!enabled()) {
                mode = LOCKING;
                return towardLock;
            }
            float dp = towardLock / density();
            if (mode == UNDECIDED) {
                if (Math.abs(dp) < DECIDE_DP) return towardLock;
                if (dp > 0 || access.ad()) {
                    mode = LOCKING;
                    return towardLock;
                }
                mode = SLIDING;
                HookStatus.bound(FAMILY, "hold slide");
                Logger.printDebug(() -> "Reel hold slide: the hold slid away from the lock, so it changes the speed");
            }
            if (mode == LOCKING) return towardLock;
            int at = HELD + (int) (-dp / STEP_DP);
            at = Math.max(0, Math.min(SPEEDS.length - 1, at));
            if (at != step) {
                float speed = SPEEDS[at];
                if (access.slide(speed)) {
                    step = at;
                    HookStatus.counted(FAMILY, STEPPED);
                    Logger.printDebug(() -> "Reel hold slide: " + speed + "x while held");
                }
            }
            return 0f;
        } catch (Throwable failure) {
            mode = LOCKING;
            HookStatus.threw(FAMILY, "hold slide", failure);
            return towardLock;
        }
    }

    // ------------------------------------------------------------------ the rule

    private static boolean enabled() {
        return Utils.settingsReady() && Settings.SLIDE_HOLD_SPEED.get();
    }

    /** Pixels per dp on this phone. */
    static float density() {
        Context context = Utils.getContext();
        Resources resources = context != null ? context.getResources() : Resources.getSystem();
        float density = resources.getDisplayMetrics().density;
        return density > 0 ? density : 1f;
    }

    /** The hold's mode. For tests. */
    static int mode() {
        return mode;
    }

    /** Back to no hold and the patch's reel. For tests. */
    static void forget() {
        mode = UNDECIDED;
        step = HELD;
        access = PATCHED;
    }
}
