/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.os.SystemClock;
import android.view.ViewConfiguration;

import app.hushgram.extension.instagram.media.TapClock;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Keep stories playing while zooming" patch.
 *
 * <p>When two fingers start a pinch on a story, the story viewer pauses it for the zoom and plays
 * it again when the fingers lift. The patch asks {@link #keepPlaying()} first thing in the
 * viewer's pause for a pinch. When it says yes, that pause is skipped and the viewer's resume runs
 * instead: the first finger down has already paused the story ("tapped"), and that pause would
 * otherwise hold until the fingers lift. The pinch's moving fingers count as a drag to that resume,
 * which won't play a story being dragged, so {@link #dragging(int)} answers "not dragging" for that
 * one call.
 *
 * <p>A pinch that starts on a story the user is already holding still leaves it paused, which is
 * what holding and then adding a finger to zoom asks for. Held means the first finger stayed down
 * alone for the system's touch and hold delay before the second one joined, the same rule Android's
 * own long press keeps, which a second finger cancels. Tap to play's touch clock says when each
 * finger landed. When the pinch starts is no guide (#1012): the viewer's pinch pause comes from its
 * scale detector's begin, which waits until the fingers are far enough apart and have spread past the
 * slop, so a slow spread, or fingers that land close together, begin well past that delay. In a build
 * without the touch clock, only a pause for {@link #HOLD} counts as held, until the next resume. The
 * patch reports every pause here ({@link #paused(String)}) and every resume ({@link #resumed()}).
 * Nothing else counts as held: leaving the viewer pauses it too ("fragment_paused"), and the next
 * story starts playing without a resume, so counting that pause kept every later pinch paused.
 *
 * <p>A kept pinch skips the pause that would have armed {@link StoryStuckHold}'s look, so it arms one
 * itself (#1012): when one of the resume's checks turns the pinch's resume down, the story stayed on
 * its first finger's pause for good. And once the fingers have lifted after a pinch, the viewer can
 * still read the pinch as a drag of the story, which turned down every later resume, the pause
 * button's included, until the story was opened again. So from a pinch until the next finger lands,
 * {@link #dragging(int)} answers "not dragging" while the touch clock says no finger is down.
 */
public final class StoryZoomPlay {
    /** The reason Instagram gives the viewer when a pinch pauses a story. */
    static final String PINCH = "paused_for_pinch_to_zoom";

    /** The reason Instagram gives the viewer when a long press pauses a story. */
    static final String HOLD = "long_pressed";

    /** The reason Instagram gives the viewer when a finger lands on a story. */
    static final String TAP = "tapped";

    /** What the diagnostic report counts for a pinch with the switch on. */
    static final String KEPT = "pinches kept playing";
    static final String LEFT_HELD = "pinches left paused, story held";

    /** What the diagnostic report counts when the viewer turns a kept pinch's resume down before its drag check. */
    static final String TURNED_DOWN = "kept pinches the viewer turned down before its drag check";

    /** True from a {@link #HOLD} pause until the next resume. */
    private static volatile boolean held;

    /** When the last {@link #TAP} pause came, in uptime ms, or -1 after a resume. Only the log reads it. */
    private static volatile long tappedAt = -1;

    /** True while the resume a kept pinch asks for runs. */
    private static volatile boolean pinchResume;

    /** True once that resume has reached its drag check. */
    private static volatile boolean pinchDragAsked;

    /** True from a pinch until the next finger lands on the story (#1012). */
    private static volatile boolean pinched;

    /** What the diagnostic report counts each time a pinch's lifted fingers no longer count as a drag. */
    static final String UNSTUCK = "resumes after a pinch let past the drag check";

    private StoryZoomPlay() {
    }

    /**
     * Injected at the top of the viewer's pause, with its reason. Does nothing while the switch is
     * off, HushGram is paused or the settings aren't ready: only a kept pinch reads what it notes
     * (#991). Never throws.
     */
    public static void paused(String reason) {
        try {
            if (TAP.equals(reason) || HOLD.equals(reason)) pinched = false;
            if (!on()) return;
            Logger.printDebug(() -> "Story paused: " + reason);
            if (HOLD.equals(reason)) held = true;
            else if (TAP.equals(reason)) tappedAt = SystemClock.uptimeMillis();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_ZOOM_PLAY, "story paused", failure);
        }
    }

    /** Injected at the top of the viewer's resume. Never throws. */
    public static void resumed() {
        try {
            if (held) Logger.printDebug(() -> "Story resumed after a hold");
            held = false;
            tappedAt = -1;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_ZOOM_PLAY, "story resumed", failure);
        }
    }

    /**
     * True skips the pause a pinch asks for and plays the story again. False while the switch is
     * off, HushGram is paused, the settings aren't ready, the story is held still, or when anything
     * goes wrong. Never throws.
     */
    public static boolean keepPlaying() {
        try {
            HookStatus.invoked(FamilyNames.STORY_ZOOM_PLAY);
            if (!on()) return false;
            long now = SystemClock.uptimeMillis();
            long first = TapClock.firstDownAt();
            long second = TapClock.secondDownAt();
            boolean timed = first >= 0 && second >= first;
            boolean keep = timed ? second - first < ViewConfiguration.getLongPressTimeout() : !held;
            pinchResume = keep;
            pinchDragAsked = false;
            if (keep) {
                pinched = true;
                StoryStuckHold.pinchKept();
            }
            HookStatus.counted(FamilyNames.STORY_ZOOM_PLAY, keep ? KEPT : LEFT_HELD);
            long tapped = tappedAt;
            Logger.printDebug(() -> (keep ? "Pinch on a story: kept playing, " : "Pinch on a story: held, left paused, ")
                    + (timed ? "pinch began " + (now - first) + " ms after the first finger, second finger after "
                            + (second - first) + " ms"
                    : tapped >= 0 ? "pinch began " + (now - tapped) + " ms after the first finger's pause, no touch clock"
                    : "no touch clock"));
            return keep;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_ZOOM_PLAY, "pinch pause", failure);
            return false;
        }
    }

    /** Whether the switch is on: false while HushGram is paused, whose settings answer off then. */
    private static boolean on() {
        return Utils.settingsReady() && Settings.KEEP_STORIES_PLAYING_ON_ZOOM.get();
    }

    /**
     * Injected right after the resume a kept pinch asks for returns. A resume that never reached its
     * drag check was turned down by one of the viewer's earlier checks, which the report counts.
     * Never throws.
     */
    public static void pinchResumed() {
        pinchResume = false;
        try {
            if (pinchDragAsked) return;
            HookStatus.counted(FamilyNames.STORY_ZOOM_PLAY, TURNED_DOWN);
            Logger.printDebug(() -> "Pinch on a story: the viewer turned the resume down before its drag check");
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_ZOOM_PLAY, "pinch resumed", failure);
        }
    }

    /** The pinch's own pause armed a look at the story: its lifted fingers aren't a drag either. */
    static void pinchPaused() {
        pinched = true;
    }

    /**
     * Injected where the viewer's resume reads whether the story is being dragged, with that answer
     * (non-zero for yes). Answers 0 during the resume a kept pinch asks for, and after a pinch while
     * no finger is down, until the next finger lands (#1012). Passes every other answer through,
     * and every answer while nothing can tell whether a finger is down. Never throws.
     */
    public static int dragging(int dragging) {
        try {
            if (pinchResume) pinchDragAsked = true;
            if (dragging == 0) return 0;
            if (pinchResume) {
                Logger.printDebug(() -> "Pinch on a story: resumed past the drag check");
                return 0;
            }
            if (!pinched || !Boolean.FALSE.equals(StoryStuckHold.fingersDown())) return dragging;
            HookStatus.counted(FamilyNames.STORY_ZOOM_PLAY, UNSTUCK);
            Logger.printDebug(() -> "Pinch on a story: the fingers lifted, so it isn't a drag");
            return 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_ZOOM_PLAY, "drag check", failure);
            return dragging;
        }
    }

    /** For tests. */
    static void reset() {
        held = false;
        tappedAt = -1;
        pinchResume = false;
        pinchDragAsked = false;
        pinched = false;
    }
}
