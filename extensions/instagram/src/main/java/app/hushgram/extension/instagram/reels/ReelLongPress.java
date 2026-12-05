/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.content.Context;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Keeps a reel's long press to a finger that is down and holding still (#992). Instagram's reel touch
 * listener opens its long press sheet from GestureDetector's long press, which the detector posts half
 * a second after a finger goes down and takes back when the finger moves away, lifts, or the pager takes
 * the swipe. A long press that comes after the finger lifted, or after it travelled well past the
 * distance that ends a press, has lost its gesture's end or moves somewhere on the way, and nobody
 * pressed anything. The activity's touch hook ({@link ReelTapAndVolume#touch}) sees every touch
 * before any view does and hands it to {@link #finger}, and the patch asks {@link #stale} first thing
 * in the listener's long press: a long press for a gesture the screen saw end or move away returns
 * before Instagram opens anything. One the screen never saw, or one whose finger is still down where it
 * went down, goes on as before.
 */
@SuppressWarnings("unused")
public final class ReelLongPress {
    /** The hook's name in a failure report. */
    static final String HOOK = "reel long press check";
    /** Counted each time a long press arrives for a gesture whose finger already lifted. */
    static final String NO_FINGER = "reel long-press while no finger was down";
    /** Counted each time a long press arrives for a finger that is down but moved far from where it went down. */
    static final String MOVED = "reel long-press after the finger moved away";

    /** How many gestures it remembers; a long press comes half a second after its own. */
    private static final int KEPT = 8;
    /** A gesture the screen never saw. */
    static final long NEVER_SEEN = Long.MIN_VALUE;
    /** A gesture whose finger is still down. */
    static final long STILL_DOWN = Long.MAX_VALUE;
    /**
     * How far past the touch slop a finger may go before its long press is a swipe's. GestureDetector
     * takes a press back at the slop, or twice it for a touch it reads as ambiguous, so a long press
     * past three times it never came from a detector that saw the moves.
     */
    private static final int SLOPS = 3;

    private static final Object LOCK = new Object();
    private static final long[] downs = new long[KEPT];
    private static final long[] ends = new long[KEPT];
    private static final boolean[] used = new boolean[KEPT];
    private static final int[] pointers = new int[KEPT];
    private static final float[] startX = new float[KEPT];
    private static final float[] startY = new float[KEPT];
    private static final float[] travel = new float[KEPT];
    private static int next;
    /** The farthest a finger may go and still be pressing, in pixels; 0 before a context gave the slop. */
    private static float limit;

    /** The last long press asked about, so the subclass's question and its super's count once. */
    @Nullable
    private static MotionEvent lastAsked;
    private static long lastDown;
    private static boolean lastAnswer;
    /** When the last long press went on to Instagram, by uptime; {@link #NEVER_SEEN} when the last one was dropped. */
    private static long wentOnAt = NEVER_SEEN;
    /** How long after a long press went on the sheet it opens may come up and still be that long press's. */
    static final long SHEET_FOLLOWS_MS = 1000;

    private ReelLongPress() {
    }

    /**
     * Every touch on the activity, from its touch hook, before any view sees it: a finger going down
     * starts a gesture, its moves are measured from there, and its lift or cancel ends it. Never throws.
     */
    static void finger(@Nullable Context context, @Nullable MotionEvent event) {
        try {
            if (event == null) return;
            int action = event.getActionMasked();
            if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_UP
                    && action != MotionEvent.ACTION_CANCEL) {
                return;
            }
            if (limit <= 0 && context != null) limit = SLOPS * ViewConfiguration.get(context).getScaledTouchSlop();
            long down = event.getDownTime();
            synchronized (LOCK) {
                int at = find(down);
                if (action == MotionEvent.ACTION_MOVE) {
                    if (at >= 0 && ends[at] == STILL_DOWN) measure(at, event);
                    return;
                }
                if (at < 0) {
                    at = next;
                    next = (next + 1) % KEPT;
                    used[at] = true;
                    downs[at] = down;
                    travel[at] = 0;
                }
                if (action == MotionEvent.ACTION_DOWN) {
                    ends[at] = STILL_DOWN;
                    pointers[at] = event.getPointerId(0);
                    startX[at] = event.getRawX();
                    startY[at] = event.getRawY();
                    travel[at] = 0;
                } else {
                    ends[at] = event.getEventTime();
                }
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, HOOK, failure);
        }
    }

    /** Notes how far the gesture's first finger has gone from where it went down, by screen position. */
    private static void measure(int at, MotionEvent event) {
        int index = event.findPointerIndex(pointers[at]);
        if (index != 0) return;
        float dx = event.getRawX() - startX[at];
        float dy = event.getRawY() - startY[at];
        float distance = (float) Math.sqrt(dx * dx + dy * dy);
        if (distance > travel[at]) travel[at] = distance;
    }

    /**
     * The hook, first thing in the reel touch listener's onLongPress (and its subclass's), handed the
     * listener and the event GestureDetector gives it, which holds the gesture's down time. True when
     * that gesture's finger already lifted, or went far from where it went down, so the long press
     * returns before Instagram acts on it; false lets it go on. Paused, every long press is
     * Instagram's, and nothing is counted or logged (#991). Never throws.
     */
    public static boolean stale(@Nullable Object listener, @Nullable MotionEvent down) {
        try {
            HookStatus.invoked(FamilyNames.REEL_TAP_AND_VOLUME);
            if (down == null || (Utils.settingsReady() && HushgramPause.isPaused())) return false;
            long downTime = down.getDownTime();
            long ended;
            float went;
            synchronized (LOCK) {
                if (down == lastAsked && downTime == lastDown) return lastAnswer;
                int at = find(downTime);
                ended = at < 0 ? NEVER_SEEN : ends[at];
                went = at < 0 ? 0 : travel[at];
            }
            boolean answer;
            if (ended == NEVER_SEEN) {
                Logger.printDebug(() -> "Reel long press: from " + who(Thread.currentThread().getStackTrace())
                        + ", a touch this screen never saw, left to Instagram");
                answer = false;
            } else if (ended == STILL_DOWN && (limit <= 0 || went <= limit)) {
                Logger.printDebug(() -> "Reel long press: from " + who(Thread.currentThread().getStackTrace()) + ", a finger was down");
                answer = false;
            } else {
                answer = Utils.settingsReady();
                boolean dropped = answer;
                String what;
                if (ended == STILL_DOWN) {
                    HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, MOVED);
                    what = "a finger was down but had moved " + Math.round(went) + " px, past " + Math.round(limit);
                } else {
                    HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, NO_FINGER);
                    what = "no finger was down (lifted " + (SystemClock.uptimeMillis() - ended) + " ms before)";
                }
                Logger.printDebug(() -> "Reel long press: from " + who(Thread.currentThread().getStackTrace()) + ", " + what + ", "
                        + (dropped ? "dropped" : "left to Instagram before the settings are read"));
            }
            synchronized (LOCK) {
                lastAsked = down;
                lastDown = downTime;
                lastAnswer = answer;
                wentOnAt = answer ? NEVER_SEEN : SystemClock.uptimeMillis();
            }
            return answer;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, HOOK, failure);
            return false;
        }
    }

    /**
     * True when a reel's long press went on to Instagram less than {@link #SHEET_FOLLOWS_MS} ago and no
     * finger went down since, so a sheet showing now is the one that long press opens (#187). A long press
     * {@link #stale} dropped, a newer touch, or a sheet that comes later (from the three dots, say) isn't.
     */
    static boolean pressing() {
        synchronized (LOCK) {
            if (lastAsked == null || lastAnswer || wentOnAt == NEVER_SEEN) return false;
            if (SystemClock.uptimeMillis() - wentOnAt > SHEET_FOLLOWS_MS) return false;
            for (int at = 0; at < KEPT; at++) {
                if (used[at] && downs[at] > lastDown) return false;
            }
            return true;
        }
    }

    /** When the gesture that went down at [downTime] ended: {@link #STILL_DOWN}, {@link #NEVER_SEEN}, or its lift's time. */
    @VisibleForTesting
    static long endOf(long downTime) {
        synchronized (LOCK) {
            int at = find(downTime);
            return at < 0 ? NEVER_SEEN : ends[at];
        }
    }

    private static int find(long down) {
        for (int at = 0; at < KEPT; at++) {
            if (used[at] && downs[at] == down) return at;
        }
        return -1;
    }

    /**
     * Who fired the long press, from the stack: the three calls below the listener's onLongPress, such
     * as GestureDetector's dispatchLongPress and the handler message that ran it, as class and method.
     */
    @VisibleForTesting
    static String who(StackTraceElement[] stack) {
        String own = ReelLongPress.class.getName();
        int last = -1;
        for (int at = 0; at < stack.length; at++) {
            String name = stack[at].getClassName();
            if (name.equals(own) || name.startsWith(own + "$")) last = at;
        }
        int from = last + 1;
        while (from < stack.length && "onLongPress".equals(stack[from].getMethodName())) from++;
        StringBuilder text = new StringBuilder();
        for (int at = from; at < stack.length && at < from + 3; at++) {
            if (text.length() > 0) text.append(" < ");
            String name = stack[at].getClassName();
            text.append(name.substring(name.lastIndexOf('.') + 1)).append('.').append(stack[at].getMethodName());
        }
        return text.length() == 0 ? "an unknown caller" : text.toString();
    }

    /** Forgets every gesture and the slop, for tests. */
    @VisibleForTesting
    static void forget() {
        synchronized (LOCK) {
            for (int at = 0; at < KEPT; at++) {
                used[at] = false;
                downs[at] = 0;
                ends[at] = 0;
                travel[at] = 0;
            }
            next = 0;
            limit = 0;
            lastAsked = null;
            lastDown = 0;
            lastAnswer = false;
            wentOnAt = NEVER_SEEN;
        }
    }
}
