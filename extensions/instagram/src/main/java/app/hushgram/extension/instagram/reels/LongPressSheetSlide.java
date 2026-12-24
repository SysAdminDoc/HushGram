/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.app.Activity;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.lang.ref.WeakReference;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Slide onto the long press menu (#1126): the finger that long pressed a reel stays down when Instagram's
 * menu comes up from the bottom, slides onto one of its rows and lifts there to pick it, the way a tap on
 * the row picks it. The patch hands the menu's view over ({@link #sheetShown}) first thing in its
 * fragment's onViewCreated, and the activity's touch hook ({@link ReelTapAndVolume#touch}) hands every
 * touch here. Once the finger moves past the touch slop from where it went down, Instagram's views get a
 * cancel for it, so the reels behind the menu don't scroll with it, and the row under it shows pressed.
 * Lifted on a row, that row's own click runs; lifted off the rows, or with no slide, the menu stays for a
 * tap as before. A row is the deepest view under the finger that takes clicks: a plain row, a switch's
 * row, or one choice of the speed row.
 */
@SuppressWarnings("unused")
public final class LongPressSheetSlide {
    /** The hook's name in a failure report. */
    static final String HOOK = "long press menu slide";
    /** Counted each time a lift after a slide picks a row of the menu. */
    static final String PICKED = "long press menu row picked by a slide";

    /** Where the last finger went down, in screen pixels; NaN before the first. */
    private static float downX = Float.NaN;
    private static float downY = Float.NaN;
    /** Whether the finger that last went down is still down. */
    private static boolean fingerHeld;

    /** The menu the held finger may slide over; null when none is followed. */
    @Nullable
    private static WeakReference<View> sheet;
    /** Whether that finger has slid past the touch slop. */
    private static boolean sliding;
    /** The row under the sliding finger, shown pressed. */
    @Nullable
    private static WeakReference<View> under;

    private LongPressSheetSlide() {
    }

    /**
     * The hook, first thing in the long press menu's onViewCreated: [root] is the menu's view. With the
     * switch on and the finger that opened the menu still down, that finger can slide onto a row. Never throws.
     */
    public static void sheetShown(@Nullable View root) {
        try {
            if (root == null || !Utils.settingsReady() || HushgramPause.isPaused()) return;
            if (!Settings.REEL_LONG_PRESS_SLIDE.get() || !fingerHeld || Float.isNaN(downX)) return;
            mark(null);
            sheet = new WeakReference<>(root);
            sliding = false;
            Logger.printDebug(() -> "Long press menu: the finger that opened it can slide onto a row");
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, HOOK, failure);
        }
    }

    /** A finger went down, from the activity's touch hook: a menu left from an older gesture is no longer followed. */
    static void fingerDown(float x, float y) {
        stop();
        downX = x;
        downY = y;
        fingerHeld = true;
    }

    /** The held finger moved to the screen point [x], [y]: past the slop it slides, and the row under it shows pressed. */
    static void fingerMoved(@Nullable Activity activity, float x, float y) {
        View root = followed();
        if (root == null) return;
        if (!sliding) {
            float slop = ViewConfiguration.get(root.getContext()).getScaledTouchSlop();
            float dx = x - downX;
            float dy = y - downY;
            if (dx * dx + dy * dy <= slop * slop) return;
            sliding = true;
            takeGesture(activity);
            Logger.printDebug(() -> "Long press menu: the finger slides over it");
        }
        mark(rowAt(root, x, y));
    }

    /** The held finger lifted at [x], [y]: after a slide the row under it is clicked, once Instagram is done with the lift. */
    static void fingerUp(float x, float y) {
        View root = followed();
        boolean slid = root != null && sliding;
        View picked = slid ? rowAt(root, x, y) : null;
        fingerHeld = false;
        stop();
        if (picked == null) {
            if (slid) Logger.printDebug(() -> "Long press menu: lifted off its rows, it stays for a tap");
            return;
        }
        HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, PICKED);
        Logger.printDebug(() -> "Long press menu: lifted on a row");
        Utils.runOnMainThread(() -> {
            try {
                if (picked.isAttachedToWindow()) picked.performClick();
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, HOOK, failure);
            }
        });
    }

    /** A second finger or a gesture taken away: the slide ends with nothing picked, and the menu stays for a tap. */
    static void fingerCancelled() {
        fingerHeld = false;
        stop();
    }

    /** The menu followed for the held finger, while it's still on screen. */
    @Nullable
    private static View followed() {
        WeakReference<View> held = sheet;
        View root = held == null ? null : held.get();
        if (root == null) return null;
        if (!root.isAttachedToWindow()) {
            stop();
            return null;
        }
        return root;
    }

    private static void stop() {
        mark(null);
        sheet = null;
        sliding = false;
    }

    /** Shows [view] pressed as the row under the sliding finger, and the last one no longer. */
    private static void mark(@Nullable View view) {
        WeakReference<View> held = under;
        View last = held == null ? null : held.get();
        if (view == last) return;
        under = view == null ? null : new WeakReference<>(view);
        if (last != null) last.setPressed(false);
        if (view != null) view.setPressed(true);
    }

    /** Sends Instagram's views a cancel for the sliding finger, so the reels behind the menu don't scroll with it. */
    private static void takeGesture(@Nullable Activity activity) {
        Window window = activity == null ? null : activity.getWindow();
        if (window == null) return;
        long now = SystemClock.uptimeMillis();
        MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0);
        try {
            window.superDispatchTouchEvent(cancel);
        } finally {
            cancel.recycle();
        }
    }

    /** The deepest view under the screen point [x], [y] in [view] that takes clicks, or null. */
    @VisibleForTesting
    @Nullable
    static View rowAt(View view, float x, float y) {
        if (view.getVisibility() != View.VISIBLE || view.getWidth() <= 0 || view.getHeight() <= 0) return null;
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        if (x < at[0] || y < at[1] || x >= at[0] + view.getWidth() || y >= at[1] + view.getHeight()) return null;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View found = rowAt(group.getChildAt(i), x, y);
                if (found != null) return found;
            }
        }
        return view.isEnabled() && view.isClickable() && view.hasOnClickListeners() ? view : null;
    }

    /** Forgets the finger and any menu followed. For tests. */
    @VisibleForTesting
    static void forget() {
        stop();
        under = null;
        downX = Float.NaN;
        downY = Float.NaN;
        fingerHeld = false;
    }
}
