/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Pinch for clear mode (#744): two fingers on a reel turn Instagram's clear mode on, and two
 * fingers again turn it off.
 *
 * <p>The Reels viewer's pinch listener hears each time two fingers lift off a reel. Up to 458 it ran
 * an action there that, behind a server flag, wrote the reel's clear mode state without redrawing
 * anything; 459 dropped the flag and the action. The patch hands the listener's reel to
 * {@link #scaled} first thing in its scale end, which turns clear mode on or off through the handler
 * Instagram's own menu row uses, with the reason a pinch gives where the build has one
 * ({@link ReelClearMode#pinched}). With Pinch to zoom on, two fingers zoom instead. The reel's touch
 * hands each event to {@link #touch} first, and a second finger landing keeps the list around the
 * reel out of the gesture, so fingers spreading apart get there too.
 *
 * <p>A reel in clear mode draws a round exit button in its corner. Hide the exit button in clear
 * mode keeps that button where it is and as big as it was, but draws nothing there and takes no tap:
 * the patch hands its icon to {@link #exitIcon} and its circle and tap to {@link #exitPart}. The
 * button stays on the page, so Instagram still hears it leave the screen on a swipe and ends clear
 * mode as it always does. With Pinch to zoom on, the button stays, since a pinch can't leave clear
 * mode then.
 *
 * <p>Both switches are read each time, so a change shows on the next pinch or the next reel. Nothing
 * changes while they're off, HushGram is paused, the settings aren't ready, or anything here fails.
 */
public final class ReelPinchClearMode {
    private static final String FAMILY = FamilyNames.REEL_DECLUTTER;

    private ReelPinchClearMode() {
    }

    /**
     * The hook, first thing in the pinch listener's scale end, with the reel the listener was made
     * for, each time two fingers lift off it. While Pinch for clear mode is on and nothing else takes
     * the pinch, the reel is put in clear mode or taken out of it the way Instagram's menu row does
     * ({@link ReelClearMode#pinched}). Otherwise, or when anything here fails, nothing changes.
     */
    public static void scaled(@Nullable Object item) {
        ReelPinchReport.scaleEnded();
        try {
            if (item == null || !on() || zoomTakesPinch()) return;
            HookStatus.invoked(FAMILY);
            ReelClearMode.pinched(item);
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "pinch for clear mode", failure);
        }
    }

    /**
     * The exit button's icon: one that keeps the icon's size but draws nothing while the button is
     * hidden, or the icon itself.
     */
    @Nullable
    public static Drawable exitIcon(@Nullable Drawable icon) {
        try {
            if (icon == null || icon instanceof Unseen || !hidden()) return icon;
            HookStatus.invoked(FAMILY);
            return new Unseen(icon);
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "clear mode exit button", failure);
            return icon;
        }
    }

    /**
     * The exit button's circle or tap: the modifier from before the part was added ([without]) while
     * the button is hidden, or the one with it ([with]).
     */
    @Nullable
    public static Object exitPart(@Nullable Object without, @Nullable Object with) {
        try {
            if (without == null || !hidden()) return with;
            HookStatus.invoked(FAMILY);
            return without;
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "clear mode exit button", failure);
            return with;
        }
    }

    /** Whether the exit button is hidden: both switches on, and no zoom taking the pinch. */
    static boolean hidden() {
        return on() && Settings.HIDE_CLEAR_MODE_EXIT_BUTTON.get() && !zoomTakesPinch();
    }

    /** What the diagnostic report counts each time a second finger keeps the list out. */
    static final String KEPT_SPREAD = "pinch kept from the list";

    /**
     * The reel's touch, first thing, with the reel's view and the event. While Pinch for clear mode
     * is on and nothing else takes the pinch, a second finger landing on a reel asks the list around
     * it to leave the gesture alone. Without that, two fingers spreading out from close together
     * only start Instagram's pinch once they're about an inch apart, and by then the list has taken
     * them as a scroll or a pull to refresh, so only fingers closing in turned clear mode on or off.
     * Any other event, or the switch off, changes nothing.
     */
    public static void touch(@Nullable View view, @Nullable MotionEvent event) {
        ReelPinchReport.touched(view, event);
        try {
            if (view == null || event == null || event.getActionMasked() != MotionEvent.ACTION_POINTER_DOWN) return;
            if (!on() || zoomTakesPinch()) return;
            ViewParent parent = view.getParent();
            if (parent == null) return;
            HookStatus.invoked(FAMILY);
            parent.requestDisallowInterceptTouchEvent(true);
            HookStatus.counted(FAMILY, KEPT_SPREAD);
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "pinch for clear mode", failure);
        }
    }

    /** Whether Pinch to zoom is on and in the build, so two fingers zoom the reel instead. */
    private static boolean zoomTakesPinch() {
        return Settings.PINCH_ZOOM_REELS.get() && PatchFamily.REEL_ZOOM.inBuild();
    }

    private static boolean on() {
        return Utils.settingsReady() && Settings.PINCH_CLEAR_MODE.get();
    }

    /** An icon's stand-in that keeps its size and draws nothing. */
    static final class Unseen extends Drawable {
        private final int width;
        private final int height;

        Unseen(Drawable icon) {
            width = icon.getIntrinsicWidth();
            height = icon.getIntrinsicHeight();
            setBounds(icon.getBounds());
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter filter) {
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSPARENT;
        }

        @Override
        public int getIntrinsicWidth() {
            return width;
        }

        @Override
        public int getIntrinsicHeight() {
            return height;
        }
    }
}
