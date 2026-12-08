/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.lang.ref.WeakReference;

import app.hushgram.extension.instagram.media.TapClock;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Plays a story on when a pause, a seek or a pinch left it paused with nothing holding it (#1012).
 *
 * <p>On 457 the story viewer pauses through one static method, which hands its reason to the video
 * player and the story's timer, and plays on through one resume. Nothing counts the pauses or keeps
 * their reasons: one resume undoes any number of them. That resume asks a row of questions first (is
 * the viewer paging, is the story being dragged down, is the keyboard, a sheet, a dialog or a tooltip
 * up, and more), and when one says yes it logs why and returns, and nothing asks again. A resume that
 * lands in a moment when one of them holds leaves the story paused until it's opened again:
 * <ul>
 *   <li>Seek bar on stories plays on when its drag ends. A drag the viewer's pager takes over ends
 *   with a cancel, and that resume lands while the pager is still paging.</li>
 *   <li>A pinch pauses the story, and the pinch's end plays it on. The pinch ends when the first finger
 *   lifts, while the other one still counts as dragging the story down, and the last finger's lift
 *   plays the story on only after a tap, not after a gesture the viewer's swipe handling took.</li>
 *   <li>Double tap to skip on stories and the middle tap's play on make the same resume, as does Tap a
 *   shared reel to pause's (#1067).</li>
 * </ul>
 *
 * <p>So each of those arms a look ({@link #expect} for HushGram's own resumes, {@link #paused} with
 * the pinch's reason for Instagram's pinch, {@link #pinchKept} for a pinch Keep stories playing while
 * zooming played on in place of that pause, #1012). Once no finger is down, the look reads the video's place
 * twice, {@link #CHECK_MS} apart, and a video that didn't move gets the viewer's own resume once more,
 * which still says no while any of Instagram's reasons to hold the story stands. Any other pause after
 * the look was armed (a finger landing, a press and hold, the middle tap's pause, a sheet) ends it, as
 * does the viewer going away, so a story the user paused stays paused. A photo, a live story, a video
 * at its end and a story whose stubs aren't filled are left as they are.
 *
 * <p>Whether a finger is down comes from Tap to play's touch clock, which sees every touch on an
 * Instagram screen. In a build without it, a pinch isn't looked at, since its fingers stay down for as
 * long as the zoom lasts; HushGram's own resumes come after a finger lifts, so they still are.
 *
 * <p>It runs only while Seek bar on stories, Tap the middle to pause, Tap a shared reel to pause,
 * Double tap to skip on stories or Keep stories playing while zooming is on, so with every story switch off Instagram's stories are
 * left as Instagram has them. Never throws.
 */
public final class StoryStuckHold {
    /** How far apart the two looks at the video's place are, in ms. */
    static final long CHECK_MS = 400;

    /** How long a look waits for the fingers to lift before it gives up, in ms. */
    static final long WAIT_MS = 30_000;

    /** What the diagnostic report counts. */
    static final String COUNT = "stories resumed after a stuck hold";

    private static final String HOOK = "story stuck hold";

    /** What tests say about the fingers: null reads the touch clock. */
    @Nullable private static Boolean fingersForTests;

    /** The look armed now, or null. Main thread only. */
    @Nullable private static Look look;

    /** The viewer the last pause went through, which a kept pinch looks at. */
    private static WeakReference<Object> lastViewer = new WeakReference<>(null);

    private StoryStuckHold() {
    }

    /**
     * Injected first thing in the story viewer's pause, with the viewer and the pause's reason. The
     * pinch's own pause arms a look; any other pause ends the one armed. Never throws.
     */
    public static void paused(Object viewer, String reason) {
        try {
            if (viewer != null) lastViewer = new WeakReference<>(viewer);
            if (StoryZoomPlay.PINCH.equals(reason)) {
                if (!wanted() || fingersDown() == null) return;
                // The pinch's end plays the story on, whatever paused it before.
                StoryTaps.playedOn(viewer);
                StoryZoomPlay.pinchPaused();
                arm(viewer, "pinch");
            } else {
                end();
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SEEK_BAR, HOOK, failure);
        }
    }

    /** HushGram just asked [viewer] to play its story on, after [why]: arms a look. Never throws. */
    static void expect(@Nullable Object viewer, String why) {
        try {
            if (viewer == null || !wanted()) return;
            arm(viewer, why);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SEEK_BAR, HOOK, failure);
        }
    }

    /**
     * Keep stories playing while zooming skipped a pinch's pause and asked the viewer to play on in
     * its place (#1012). Arms a look at the viewer the pinch's first finger paused, as the pinch's own
     * pause would have, so a resume one of Instagram's checks turned down still plays the story once
     * the fingers lift. Never throws.
     */
    static void pinchKept() {
        try {
            Object viewer = lastViewer.get();
            if (viewer == null || !wanted() || fingersDown() == null) return;
            StoryTaps.playedOn(viewer);
            arm(viewer, "kept pinch");
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SEEK_BAR, HOOK, failure);
        }
    }

    /** The viewer went away: nothing it armed may play a story now. */
    static void left(Object viewer) {
        Look armed = look;
        if (armed != null && armed.viewer.get() == viewer) end();
    }

    /** Whether any story switch that pauses, seeks or zooms a story is on, HushGram not paused, the settings read. */
    static boolean wanted() {
        return Utils.settingsReady() && (Settings.STORY_SEEK_BAR.get() || Settings.STORY_MIDDLE_TAP_PAUSE.get()
                || Settings.STORY_REEL_SHARE_PAUSE.get() || Settings.STORY_DOUBLE_TAP_SKIP.get()
                || Settings.KEEP_STORIES_PLAYING_ON_ZOOM.get());
    }

    /** True while a finger is on the screen, false while none is, null when nothing can tell. */
    @Nullable
    static Boolean fingersDown() {
        Boolean forTests = fingersForTests;
        if (forTests != null) return forTests;
        if (!TapClock.heard()) return null;
        return TapClock.fingerDown();
    }

    private static void arm(Object viewer, String why) {
        end();
        Look armed = new Look(viewer, why, SystemClock.uptimeMillis() + WAIT_MS);
        look = armed;
        Utils.runOnMainThreadDelayed(armed, CHECK_MS);
    }

    private static void end() {
        Look armed = look;
        look = null;
        if (armed != null) armed.ended = true;
    }

    /** One look at a story that should be playing. */
    private static final class Look implements Runnable {
        final WeakReference<Object> viewer;
        final String why;
        final long until;
        /** The video's place and length at the last look, or -1 before one. */
        int position = -1;
        int duration = -1;
        boolean ended;

        Look(Object viewer, String why, long until) {
            this.viewer = new WeakReference<>(viewer);
            this.why = why;
            this.until = until;
        }

        @Override
        public void run() {
            try {
                if (ended || look != this) return;
                Object on = viewer.get();
                if (on == null || !StorySeekBar.showing(on) || !wanted() || SystemClock.uptimeMillis() > until) {
                    end();
                    return;
                }
                Boolean down = fingersDown();
                if (down != null && down) {
                    position = -1;
                    again();
                    return;
                }
                StorySeekBar.Player player = StorySeekBar.player();
                int length = player.duration(on);
                int at = player.position(on);
                if (length <= 0 || at < 0 || at >= length - CHECK_MS || StoryTaps.pausedHere(on)) {
                    end();
                    return;
                }
                if (position < 0 || length != duration) {
                    position = at;
                    duration = length;
                    again();
                    return;
                }
                end();
                if (at != position) return;
                player.resume(on);
                HookStatus.counted(FamilyNames.STORY_SEEK_BAR, COUNT);
                Logger.printDebug(() -> "Story resumed after a stuck hold, after " + why + ", at " + at + " ms");
            } catch (Throwable failure) {
                end();
                HookStatus.threw(FamilyNames.STORY_SEEK_BAR, HOOK, failure);
            }
        }

        private void again() {
            Utils.runOnMainThreadDelayed(this, CHECK_MS);
        }
    }

    @VisibleForTesting
    static void fingersForTests(@Nullable Boolean down) {
        fingersForTests = down;
    }

    @VisibleForTesting
    static void resetForTests() {
        end();
        fingersForTests = null;
        lastViewer = new WeakReference<>(null);
    }
}
