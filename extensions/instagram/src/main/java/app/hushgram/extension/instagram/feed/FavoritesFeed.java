/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Favorites from the tab bar (#643), part of the "Start Home on Following" patch.
 *
 * <p>Instagram opens Favorites from Home's feed picker as a page on the current tab, and the tab
 * host hides the tab bar for anything pushed on a tab, so Search and Messages were out of reach
 * until Back. With its switch on, {@link #keepTabRoot} answers the host's check for a tab at its
 * root with yes while Favorites is on top, and the bar stays.
 *
 * <p>A tab chosen in the settings opens Favorites on a long press through {@link #open}: it hands
 * the Favorites feed type to the feed switch Home's picker uses, which {@link #switchReady} keeps
 * as Instagram builds it.
 *
 * <p>With Favorites on the Reels tab on, a tap on the Reels tab switches to Home in its place and
 * asks {@link #openFromReelsTab}, which opens Favorites on Home once that switch is done, or once
 * Home has built its feed switch when it hadn't yet.
 */
public final class FavoritesFeed {
    /** The Favorites feed type's constant name. */
    static final String FAVORITES = "FAVORITES";

    /** The argument Instagram names the feed of a feed page with, and the Favorites page's value. */
    static final String MODE_KEY = "ContextualFeedFragment.ARGUMENT_CONTEXTUAL_FEED_MODE";
    static final String FAVORITES_MODE = "Favorites_Feed";

    /** What's counted each time a tab long press opened Favorites. */
    static final String OPENED = "Favorites opened from a tab long press";

    /** What's counted each time a tab long press found no feed switch of the activity's own. */
    static final String NO_SWITCH = "Favorites tab long press found no feed switch";

    /** What's counted each time the tab bar stayed on Favorites. */
    static final String BAR_KEPT = "Tab bar kept on Favorites";

    /** What's counted each time a tap on the Reels tab opened Favorites. */
    static final String REELS_TAB_OPENED = "Favorites opened from the Reels tab";

    /** How long a tap on the Reels tab waits for Favorites to open, in milliseconds. */
    static final long REELS_TAB_WAIT_MS = 5000;

    static final String WHAT_OPEN = "open Favorites";
    static final String WHAT_REELS_TAB = "open Favorites from the Reels tab";
    static final String WHAT_ROOT = "keep the tab bar on Favorites";

    /** Home's feed switch, last built. It holds the activity it was built for. */
    private static volatile WeakReference<Object> feedSwitch = new WeakReference<>(null);

    /** Stand in for the feed type and the feed switch's call, which only the patch writes. Tests only. */
    @Nullable static volatile Class<?> typesForTests;
    @Nullable static volatile Show showForTests;

    /** When a tap on the Reels tab asked for Favorites that hasn't opened yet, by the uptime clock, or 0. */
    private static volatile long reelsTabAsked;

    private static volatile boolean loggedOpen;
    private static volatile boolean loggedBar;

    private FavoritesFeed() {
    }

    interface Show {
        void feed(Object feedSwitch, Object feed);
    }

    interface Screens {
        List<?> of(Object host);
    }

    /** Injected as Instagram finishes building Home's feed switch. Never throws. */
    public static void switchReady(Object built) {
        feedSwitch = new WeakReference<>(built);
        if (built != null && reelsTabAsked != 0) openAfterSwitch(built);
    }

    /**
     * Asked by a tap on the Reels tab with Favorites on the Reels tab on (#643), as the tab bar
     * switches to Home in its place. Favorites opens on Home once that switch is done, through the
     * feed switch Home's picker uses, or as Home builds that switch when it hadn't yet, if that
     * comes within {@link #REELS_TAB_WAIT_MS}. Never throws.
     */
    public static void openFromReelsTab() {
        try {
            reelsTabAsked = Math.max(1, SystemClock.uptimeMillis());
            Object owner = feedSwitch.get();
            if (owner != null) openAfterSwitch(owner);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, WHAT_REELS_TAB, failure);
        }
    }

    /**
     * Opens Favorites on [owner]'s activity once what the main thread has queued has run, and what
     * that queued in turn, so the tab switch a tap queued is done first and Favorites opens on Home.
     * An activity that has gone, or no switch for it, leaves the ask for the next switch Home builds.
     */
    private static void openAfterSwitch(Object owner) {
        try {
            Activity activity = activityOf(owner);
            if (activity == null) return;
            Handler main = new Handler(Looper.getMainLooper());
            main.post(() -> main.post(() -> {
                long asked = reelsTabAsked;
                if (asked == 0) return;
                if (SystemClock.uptimeMillis() - asked > REELS_TAB_WAIT_MS) {
                    reelsTabAsked = 0;
                    return;
                }
                if (open(activity, REELS_TAB_OPENED)) reelsTabAsked = 0;
            }));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, WHAT_REELS_TAB, failure);
        }
    }

    /** Forgets a tap on the Reels tab still waiting, for tests. */
    static void forgetReelsTabForTests() {
        reelsTabAsked = 0;
    }

    /**
     * Opens Favorites as a page on [activity]'s current tab, the way Home's picker does. Answers
     * false, having done nothing, when there's no feed switch built for [activity] or anything goes
     * wrong. Main thread. Never throws.
     */
    public static boolean open(Activity activity) {
        return open(activity, OPENED);
    }

    /** {@link #open(Activity)}, counting an open under [counted]. */
    static boolean open(Activity activity, String counted) {
        Show stand = showForTests;
        if (stand != null) return open(activity, feedSwitch.get(), typesForTests, stand, counted);
        return open(activity, feedSwitch.get(), FavoritesFeedTargets.feedTypes(), FavoritesFeedTargets::show, counted);
    }

    static boolean open(Activity activity, @Nullable Object owner, @Nullable Class<?> feedTypes, Show show) {
        return open(activity, owner, feedTypes, show, OPENED);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static boolean open(Activity activity, @Nullable Object owner, @Nullable Class<?> feedTypes, Show show, String counted) {
        try {
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
            if (owner == null || feedTypes == null || !feedTypes.isEnum() || !builtFor(owner, activity)) {
                HookStatus.counted(FamilyNames.FOLLOWING_FEED, NO_SWITCH);
                return false;
            }
            show.feed(owner, Enum.valueOf((Class) feedTypes, FAVORITES));
            HookStatus.counted(FamilyNames.FOLLOWING_FEED, counted);
            if (!loggedOpen) {
                loggedOpen = true;
                Logger.printDebug(() -> "Favorites feed: " + counted);
            }
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, WHAT_OPEN, failure);
            return false;
        }
    }

    /** The activity in [owner]'s one activity field, or null when it has none or more than one. */
    @Nullable
    static Activity activityOf(Object owner) throws IllegalAccessException {
        Field held = null;
        for (Field field : owner.getClass().getDeclaredFields()) {
            if (!Activity.class.isAssignableFrom(field.getType())) continue;
            if (held != null) return null;
            held = field;
        }
        if (held == null) return null;
        held.setAccessible(true);
        return (Activity) held.get(owner);
    }

    /** Whether [owner]'s one activity field holds [activity]: a switch built for an older activity can't open pages on this one. */
    static boolean builtFor(Object owner, Activity activity) throws IllegalAccessException {
        Field held = null;
        for (Field field : owner.getClass().getDeclaredFields()) {
            if (!Activity.class.isAssignableFrom(field.getType())) continue;
            if (held != null) return false;
            held = field;
        }
        if (held == null) return false;
        held.setAccessible(true);
        return held.get(owner) == activity;
    }

    /** Called with a tab host's answer to whether it's at its root, which decides on the tab bar. Non-zero is yes. */
    public static int keepTabRoot(int atRoot, Object host) {
        return keepTabRoot(atRoot, host, FavoritesFeedTargets::fragments);
    }

    static int keepTabRoot(int atRoot, Object host, Screens screens) {
        if (atRoot != 0) return atRoot;
        try {
            if (!Utils.settingsReady() || !Settings.FAVORITES_TAB_BAR.get()) return atRoot;
            List<?> added = screens.of(host);
            if (added == null || added.isEmpty() || !isFavorites(added.get(added.size() - 1))) return atRoot;
            HookStatus.counted(FamilyNames.FOLLOWING_FEED, BAR_KEPT);
            if (!loggedBar) {
                loggedBar = true;
                Logger.printDebug(() -> "Favorites feed: tab bar kept on Favorites");
            }
            return 1;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, WHAT_ROOT, failure);
            return atRoot;
        }
    }

    /** Whether [screen] is a feed page showing Favorites, by the arguments it was opened with. */
    @SuppressWarnings("deprecation")
    static boolean isFavorites(@Nullable Object screen) throws ReflectiveOperationException {
        if (screen == null) return false;
        Method arguments;
        try {
            arguments = screen.getClass().getMethod("getArguments");
        } catch (NoSuchMethodException notAScreen) {
            return false;
        }
        Object bundle = arguments.invoke(screen);
        return bundle instanceof Bundle && FAVORITES_MODE.equals(String.valueOf(((Bundle) bundle).get(MODE_KEY)));
    }
}
