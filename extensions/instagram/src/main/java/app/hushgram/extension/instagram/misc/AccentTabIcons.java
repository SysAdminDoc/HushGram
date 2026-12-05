/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.ViewWatcher;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Gives the tab icons on Instagram's newer tab bar the picked color (#187). The older bar draws each icon in an
 * image view that takes the colors a tab is told, which {@link AccentTheme#tabIcons(int)} answers. The newer
 * bar's icons are plain image views tinted from the theme, which nothing told, so with Icons in the accent
 * color on they stayed white or black. Before each frame of a screen with a tab bar, each such icon whose tint
 * isn't the one this gave it gets {@link AccentTheme#newerTabIcon}'s, and Instagram's goes back once the switch
 * is off. The older bar's icons are left to the colors they're told.
 */
public final class AccentTabIcons {
    static final String TAB_BAR = "tab_bar";
    static final String ICON = "tab_icon";
    /** The older bar's icon view, whose colors {@link AccentTheme#tabIcons(int)} already reaches. */
    static final String TOLD_ICON = "com.instagram.common.ui.colorfilter.ColorFilterAlphaImageView";
    static final String HOOK = "newer tab icons";
    /** How deep under the bar an icon is looked for. */
    private static final int MAX_DEPTH = 6;

    /** Instagram's tint and the one given in its place, for each icon given one. Main thread only. */
    private static final WeakHashMap<ImageView, Held> tinted = new WeakHashMap<>();
    private static final WeakHashMap<Activity, Session> sessions = new WeakHashMap<>();
    private static int barId = -1;
    private static int iconId = -1;
    private static volatile boolean registered;

    private AccentTabIcons() {
    }

    /** Called as the application starts. Does nothing in a build without the accent color. */
    public static void install(Context context) {
        try {
            if (registered || !(context instanceof Application) || !SettingsStatus.accentColor()) return;
            registered = true;
            ViewWatcher.onResumeAndPause((Application) context, AccentTabIcons::watch, AccentTabIcons::unwatch);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, HOOK, failure);
        }
    }

    static void watch(Activity activity) {
        try {
            if (!Utils.settingsReady()) return;
            Session session;
            synchronized (sessions) {
                session = sessions.get(activity);
                if (session == null) {
                    session = new Session();
                    sessions.put(activity, session);
                }
            }
            if (!ViewWatcher.joined(activity, session)) ViewWatcher.join(activity, session);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, HOOK, failure);
        }
    }

    static void unwatch(Activity activity) {
        try {
            Session session;
            synchronized (sessions) {
                session = sessions.remove(activity);
            }
            if (session != null) ViewWatcher.leave(activity, session);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, HOOK, failure);
        }
    }

    private static int id(Context context, String name) {
        return context.getResources().getIdentifier(name, "id", Utils.resourcePackage(context));
    }

    static void idsForTests(int bar, int icon) {
        barId = bar;
        iconId = icon;
    }

    /** The newer bar's tab icons under [bar]: image views with the icon id that aren't the older bar's kind. */
    static List<ImageView> icons(View bar, int icon) {
        List<ImageView> found = new ArrayList<>();
        collect(bar, icon, found, 0);
        return found;
    }

    private static void collect(View view, int icon, List<ImageView> found, int depth) {
        if (view.getId() == icon && view instanceof ImageView && !TOLD_ICON.equals(view.getClass().getName())) {
            found.add((ImageView) view);
            return;
        }
        if (!(view instanceof ViewGroup) || depth >= MAX_DEPTH) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), icon, found, depth + 1);
    }

    /**
     * Gives [icon] the picked color's tint, or Instagram's back with the switch off. A tint Instagram set
     * since is taken as its own and tinted again. Answers whether the icon changed.
     */
    static boolean tint(ImageView icon) {
        ColorStateList now = icon.getImageTintList();
        Held held = tinted.get(icon);
        Object hue = Settings.ACCENT_ICONS.get() ? AccentColor.picked() : null;
        boolean ours = held != null && held.given != null && now == held.given;
        // Nothing changed since the last look: the tint this gave, or Instagram's with nothing to give it.
        if (held != null && held.hue == hue && (ours || (held.given == null && now == held.instagrams))) return false;
        ColorStateList instagrams = ours ? held.instagrams : now;
        ColorStateList wanted = hue == null ? null : AccentTheme.newerTabIcon(instagrams);
        if (wanted == null) {
            if (hue == null) tinted.remove(icon);
            else tinted.put(icon, new Held(instagrams, null, hue));
            if (!ours) return false;
            icon.setImageTintList(instagrams);
            return true;
        }
        tinted.put(icon, new Held(instagrams, wanted, hue));
        icon.setImageTintList(wanted);
        return true;
    }

    /** An icon's tint from Instagram, the one given in its place or null for none, and the color it was given for. */
    private static final class Held {
        @Nullable final ColorStateList instagrams;
        @Nullable final ColorStateList given;
        @Nullable final Object hue;

        Held(@Nullable ColorStateList instagrams, @Nullable ColorStateList given, @Nullable Object hue) {
            this.instagrams = instagrams;
            this.given = given;
            this.hue = hue;
        }
    }

    /** Gives every tinted icon Instagram's tint back. */
    static void putBack() {
        for (Map.Entry<ImageView, Held> each : new ArrayList<>(tinted.entrySet())) {
            ImageView icon = each.getKey();
            Held held = each.getValue();
            if (icon != null && held.given != null && icon.getImageTintList() == held.given) icon.setImageTintList(held.instagrams);
        }
        tinted.clear();
    }

    static void resetForTests() {
        tinted.clear();
        barId = -1;
        iconId = -1;
    }

    /** Tints the icons on [owner]'s tab bar. Answers whether one changed. */
    static boolean apply(Activity owner, Session session, boolean laidOut) {
        if (barId == -1) barId = id(owner, TAB_BAR);
        if (iconId == -1) iconId = id(owner, ICON);
        if (barId == 0 || iconId == 0) return false;
        List<WeakReference<ImageView>> known = session.icons;
        if (laidOut || known == null) {
            View bar = owner.findViewById(barId);
            known = new ArrayList<>();
            if (bar != null) for (ImageView icon : icons(bar, iconId)) known.add(new WeakReference<>(icon));
            session.icons = known;
        }
        boolean changed = false;
        for (WeakReference<ImageView> each : known) {
            ImageView icon = each.get();
            if (icon != null) changed |= tint(icon);
        }
        return changed;
    }

    static final class Session implements ViewWatcher.Member {
        /** The icons found after the last layout. */
        @Nullable
        List<WeakReference<ImageView>> icons;

        @Override
        public boolean wanted() {
            return Utils.settingsReady();
        }

        @Override
        public boolean preDraw(Activity owner, boolean laidOut) {
            try {
                return apply(owner, this, laidOut);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.ACCENT_COLOR, HOOK, failure);
                putBack();
                return false;
            }
        }
    }
}
