/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewTreeObserver;

import androidx.annotation.Nullable;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.ViewWatcher;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Part of the "Phone layout on big screens" patch: a phone's width on a tablet turned sideways (#1219).
 *
 * <p>With the phone layout on a big screen (the switch, or Glass tab bar on a tablet, see {@link PhoneLayout}) every
 * window sorts as compact and Instagram lays its phone screens out across the whole window. Turned sideways, a post's
 * photo was as wide as the tablet and taller than the screen, and Reels and a profile's grid stretched the same way.
 * With the choice on, Instagram's main screen keeps a phone's width in the middle while its window is a big screen
 * wider than it is tall: the window's content view gets room on each side, painted the page's own color, so the
 * feed, a post, Reels and a profile's grid all lay out in that column. The column is nine sixteenths of the window's
 * height, the shape of a phone held upright, kept between {@link #NARROWEST} and {@link PhoneLayout#PHONE_WIDTH} dp.
 *
 * <p>The column is checked as the main screen resumes, as its window changes size (the tablet turning) and as it
 * gets back the focus (a closed HushGram settings page). Upright, on a phone, with the choice off, the phone layout
 * not in use or HushGram paused, the room and the background go back to what Instagram had. Anything thrown leaves
 * the screen as Instagram laid it out.
 */
public final class PhoneColumn {
    /** Instagram's main screen: the tabs, and the feed, posts, Reels and profiles opened from them. */
    static final String MAIN = "com.instagram.mainactivity.InstagramMainActivity";
    /** The narrowest column, in dp: the narrowest phones Instagram lays out for. */
    static final int NARROWEST = 360;
    /** The step a failed fit is reported under. */
    static final String FIT = "phone width in landscape";
    /** Status count for each time a screen is narrowed to a phone's width. */
    static final String NARROWED = "screen kept at a phone's width in landscape";

    /** The content views narrowed now, with the room and background each had before. Main thread only. */
    private static final Map<View, Before> NARROWED_VIEWS = new WeakHashMap<>();
    /** The content views watched for size and focus, once each. Main thread only. */
    private static final Map<View, Boolean> WATCHED = new WeakHashMap<>();
    private static volatile boolean registered;

    private PhoneColumn() {
    }

    /** Called as the application starts. Does nothing in a build without the patch. */
    public static void install(Context context) {
        try {
            if (registered || !(context instanceof Application) || !SettingsStatus.phoneLayout()) return;
            registered = true;
            ViewWatcher.onResumeAndPause((Application) context, PhoneColumn::resumed, activity -> { });
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PHONE_LAYOUT, FIT + " start", failure);
        }
    }

    /**
     * Whether the column is wanted now: the settings read, HushGram not paused, the choice on, and the phone
     * layout in use this run, by its switch or the glass, with a window already sorted as compact for it.
     */
    static boolean wanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.PHONE_WIDTH_IN_LANDSCAPE.get()
                && PhoneLayout.switchedOn() && PhoneLayout.narrowed();
    }

    /**
     * The column's width in pixels for a window [widthPx] by [heightPx] at [density], or 0 when the window keeps its
     * whole width: upright, not a big screen, or no wider than the column.
     */
    static int column(float density, int widthPx, int heightPx) {
        if (!(density > 0) || widthPx <= heightPx || !PhoneLayout.big(density, widthPx, heightPx)) return 0;
        float dp = Math.max(NARROWEST, Math.min(PhoneLayout.PHONE_WIDTH, heightPx / density * 9f / 16f));
        int px = Math.round(dp * density);
        return px < widthPx ? px : 0;
    }

    private static void resumed(Activity activity) {
        try {
            if (!MAIN.equals(activity.getClass().getName())) return;
            View content = activity.findViewById(android.R.id.content);
            if (content == null) return;
            watch(content);
            Utils.runOnMainThread(() -> refresh(content));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PHONE_LAYOUT, FIT, failure);
        }
    }

    /** Checks [content] again as its size changes and as its window gets the focus back. Once a view. */
    static void watch(View content) {
        if (WATCHED.containsKey(content)) return;
        WATCHED.put(content, Boolean.TRUE);
        content.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                Utils.runOnMainThread(() -> refresh(view));
            }
        });
        ViewTreeObserver observer = content.getViewTreeObserver();
        if (observer.isAlive()) {
            observer.addOnWindowFocusChangeListener(focused -> {
                if (focused) Utils.runOnMainThread(() -> refresh(content));
            });
        }
    }

    /** Fits [content] to what's wanted now. Never throws. */
    static void refresh(View content) {
        try {
            HookStatus.invoked(FamilyNames.PHONE_LAYOUT);
            fit(content, wanted());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PHONE_LAYOUT, FIT, failure);
        }
    }

    /**
     * Gives [content] room on each side for a phone-wide column in the middle when [wanted] and its size calls for
     * one, its background the page's color. Otherwise puts back the room and background it had before.
     */
    static void fit(View content, boolean wanted) {
        fit(content, wanted, SideTabBar::pageColor);
    }

    /** {@link #fit(View, boolean)} with the page's color read from a context by [page]: null for none. */
    static void fit(View content, boolean wanted, Function<Context, Integer> page) {
        int width = content.getWidth();
        float density = content.getResources().getDisplayMetrics().density;
        int column = wanted ? column(density, width, content.getHeight()) : 0;
        Before before = NARROWED_VIEWS.get(content);
        if (column <= 0) {
            if (before == null) return;
            NARROWED_VIEWS.remove(content);
            content.setPadding(before.left, content.getPaddingTop(), before.right, content.getPaddingBottom());
            content.setBackground(before.background);
            return;
        }
        if (before == null) {
            before = new Before(content.getPaddingLeft(), content.getPaddingRight(), content.getBackground());
            NARROWED_VIEWS.put(content, before);
            Integer color = page.apply(content.getContext());
            if (color != null) content.setBackground(new ColorDrawable(color));
            HookStatus.counted(FamilyNames.PHONE_LAYOUT, NARROWED);
        }
        int left = (width - column) / 2;
        int right = width - column - left;
        if (content.getPaddingLeft() != left || content.getPaddingRight() != right) {
            content.setPadding(left, content.getPaddingTop(), right, content.getPaddingBottom());
        }
    }

    /** Whether [content] is narrowed now, for tests. */
    static boolean narrowed(View content) {
        return NARROWED_VIEWS.containsKey(content);
    }

    /** The room and background a content view had before it was narrowed. */
    private static final class Before {
        final int left;
        final int right;
        @Nullable final Drawable background;

        Before(int left, int right, @Nullable Drawable background) {
            this.left = left;
            this.right = right;
            this.background = background;
        }
    }
}
