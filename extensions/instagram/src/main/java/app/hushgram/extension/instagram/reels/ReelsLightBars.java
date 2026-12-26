/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Light bars on Reels (#1173). In Instagram's light theme the Reels tab turns the window dark as it comes to
 * the front: the status bar, the navigation bar and the tab bar go black, which no other tab does. The
 * patch has Instagram's dark look, and its blend toward that look while a sheet slides up, ask
 * {@link #keepLight} first and return on a yes, so the bars keep the light look the other tabs wear. The
 * tab's onStop gives the light look back as before, so nothing else needs undoing.
 *
 * <p>Only the Reels tab: the tab itself (the patch tells it by its class) and the viewer inside it, whose
 * config's {@code ClipsViewerSource} is one of {@link ReelsTopBar#REELS_TAB}. A reel opened from a profile,
 * a post or a chat keeps Instagram's dark look. So does the dark theme, where the bars are dark anyway,
 * and See-through status bar on Reels, whose shade under the clock needs the light icons.
 *
 * <p>With the switch off the Reels tab's dark look has to hold too. Instagram's main activity sets the
 * bars for the theme as it resumes, and on a cold start, or when a change of theme brings the activity
 * back, that resume runs after the tab's own: in the light theme it put dark icons back over the black
 * bars. The dark look remembers the tab that asked for it, and the activity's resume asks
 * {@link #keepDark} before it sets the bars, skipping that while the tab is resumed there.
 */
public final class ReelsLightBars {
    /** What Diagnostics counts each time the bars stay light. */
    static final String KEPT_LIGHT = "Reels bars kept light";
    static final String WHAT = "light bars on Reels";
    /** What Diagnostics counts each time the main activity's resume leaves the Reels tab's dark bars alone. */
    static final String KEPT_DARK = "Reels bars kept dark";
    static final String WHAT_DARK = "dark bars on Reels";

    /** The Reels tab as it last asked for the dark look, and the activity it asked in. */
    private static volatile WeakReference<Object> darkTab = new WeakReference<>(null);
    private static volatile WeakReference<Activity> darkTabActivity = new WeakReference<>(null);

    private ReelsLightBars() {
    }

    /**
     * Called first in Instagram's dark look for [activity], asked for by [fragment]: whether it returns at
     * once, leaving the window light. [tab] is non-zero when [fragment] is the Reels tab.
     */
    public static boolean keepLight(@Nullable Activity activity, @Nullable Object fragment, int tab) {
        try {
            if (tab != 0 && activity != null && fragment != null) {
                darkTab = new WeakReference<>(fragment);
                darkTabActivity = new WeakReference<>(activity);
            }
            if (activity == null || !wanted() || !lightTheme(activity)) return false;
            if (tab == 0 && !tabsViewer(fragment)) return false;
            HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, KEPT_LIGHT);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, WHAT, failure);
            return false;
        }
    }

    /**
     * Called in Instagram's main activity [activity] as it resumes, right before it sets the status bar
     * and the navigation bar for the theme: whether it skips that and leaves the bars as they are. Yes in
     * the light theme while the Reels tab that last asked for the dark look is resumed in [activity] and
     * the switch doesn't keep the tab light. Instagram's answer before the settings are ready, while
     * paused, or when anything goes wrong.
     */
    public static boolean keepDark(@Nullable Activity activity) {
        try {
            if (activity == null || !Utils.settingsReady() || HushgramPause.isPaused()) return false;
            if (darkTabActivity.get() != activity || !resumed(darkTab.get())) return false;
            if (!lightTheme(activity) || wanted()) return false;
            HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, KEPT_DARK);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, WHAT_DARK, failure);
            return false;
        }
    }

    /** Whether [fragment] answers yes to its isResumed(), the fragment's own. No for anything without one. */
    static boolean resumed(@Nullable Object fragment) throws ReflectiveOperationException {
        if (fragment == null) return false;
        Method resumed;
        try {
            resumed = fragment.getClass().getMethod("isResumed");
        } catch (NoSuchMethodException notAFragment) {
            return false;
        }
        return Boolean.TRUE.equals(resumed.invoke(fragment));
    }

    static void resetForTests() {
        darkTab = new WeakReference<>(null);
        darkTabActivity = new WeakReference<>(null);
    }

    /** Whether the switch is on and nothing that needs the dark look's light icons is. */
    static boolean wanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.REELS_LIGHT_BARS.get()
                && !Settings.SEE_THROUGH_STATUS_BAR_REELS.get();
    }

    /** Whether [context] shows Instagram's light theme: its night mode isn't on. */
    static boolean lightTheme(Context context) {
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night != Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * Whether [fragment] is the Reels tab's own viewer: a viewer config in its arguments, or in a field of its
     * own, names one of the tab's sources. Anything else, or nothing to read, is another screen's.
     */
    static boolean tabsViewer(@Nullable Object fragment) throws ReflectiveOperationException {
        if (fragment == null) return false;
        Bundle arguments = argumentsOf(fragment);
        if (arguments != null) {
            for (String key : arguments.keySet()) {
                @SuppressWarnings("deprecation") Object value = arguments.get(key);
                if (value != null && ReelLinkTabBar.isViewerConfig(value.getClass().getName())) return fromTheTab(value);
            }
        }
        for (Class<?> type = fragment.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!ReelLinkTabBar.isViewerConfig(field.getType().getName())) continue;
                field.setAccessible(true);
                Object config = field.get(fragment);
                if (config != null) return fromTheTab(config);
            }
        }
        return false;
    }

    private static boolean fromTheTab(Object config) throws IllegalAccessException {
        String source = ReelLinkTabBar.sourceOf(config);
        return source != null && ReelsTopBar.REELS_TAB.contains(source);
    }

    @Nullable
    private static Bundle argumentsOf(Object fragment) throws ReflectiveOperationException {
        Method arguments;
        try {
            arguments = fragment.getClass().getMethod("getArguments");
        } catch (NoSuchMethodException notAScreen) {
            return null;
        }
        Object bundle = arguments.invoke(fragment);
        return bundle instanceof Bundle ? (Bundle) bundle : null;
    }
}
