/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.VisibleForTesting;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.ResourceIdCache;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.ViewWatcher;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Shadow behind the reel's name (#1113): a soft dark shadow round the letters of the author's name
 * and the lines under it at the bottom of a reel, so a white name stays readable on a white reel.
 * Before a frame after each layout or scroll, every text in a reel's author column
 * ({@link ReelButtonRow#AUTHOR}) gets the shadow, and each one gets back the shadow it had when the
 * switch goes off, HushGram is paused or the settings aren't ready. A text Instagram draws some
 * other way than a TextView is passed by.
 */
public final class ReelNameShadow {
    static final String HOOK = "reel name shadow";
    /** How far the shadow spreads round each letter, and how far it drops, in dp. */
    static final float RADIUS_DP = 4f;
    static final float DROP_DP = 0.5f;
    /** The shadow's color: black at 80%, enough to lift white text off a white reel. */
    static final int DARK = 0xCC000000;
    /** The most views looked at in one window, so a strange tree can't make a long search. */
    static final int MAX_VIEWS = 4000;
    /** How deep under the author's column a text is looked for. */
    static final int DEPTH = 4;
    static final String COUNT_SHADED = "reel name texts shaded";

    private static final Map<TextView, Shadow> shaded = new WeakHashMap<>();
    private static final WeakHashMap<Activity, Session> sessions = new WeakHashMap<>();
    private static final ResourceIdCache ids = new ResourceIdCache();
    private static boolean registered;

    private ReelNameShadow() {
    }

    /** Called as the application starts. Does nothing in a build without Clean up Reels. */
    public static void install(Context context) {
        try {
            if (registered || !(context instanceof Application) || !SettingsStatus.reelDeclutter()) return;
            registered = true;
            ViewWatcher.onResumeAndPause((Application) context, ReelNameShadow::watch, ReelNameShadow::unwatch);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, HOOK + " start", failure);
        }
    }

    /** Whether the names wear the shadow now: the settings read, HushGram not paused, the switch on. */
    static boolean wanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.REEL_NAME_SHADOW.get();
    }

    /** Starts watching [activity]'s frames. Called as an activity resumes. */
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
            if (ViewWatcher.joined(activity, session)) return;
            ViewWatcher.join(activity, session);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, HOOK, failure);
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
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, HOOK, failure);
        }
    }

    /**
     * One look at [owner]'s window: while wanted, every text under a reel's author column wears the
     * shadow, and otherwise every text that wore it gets its own back. Answers whether anything changed.
     */
    @VisibleForTesting
    static boolean look(Activity owner) {
        if (!wanted()) return putBack();
        int author = ids.resolve(owner.getResources(), Utils.resourcePackage(owner), ReelButtonRow.AUTHOR, false);
        if (author == 0) return false;
        float density = owner.getResources().getDisplayMetrics().density;
        int[] budget = {MAX_VIEWS};
        return find(owner.getWindow().getDecorView(), author, density, budget);
    }

    private static boolean find(View view, int author, float density, int[] budget) {
        if (budget[0]-- <= 0) return false;
        if (view.getId() == author) return shade(view, density, 0);
        if (!(view instanceof ViewGroup)) return false;
        ViewGroup group = (ViewGroup) view;
        boolean changed = false;
        for (int i = 0; i < group.getChildCount(); i++) changed |= find(group.getChildAt(i), author, density, budget);
        return changed;
    }

    private static boolean shade(View view, float density, int depth) {
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            float radius = RADIUS_DP * density;
            float drop = DROP_DP * density;
            if (!shaded.containsKey(text)) {
                shaded.put(text, new Shadow(text));
                HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_SHADED);
            }
            if (text.getShadowRadius() == radius && text.getShadowDx() == 0f && text.getShadowDy() == drop
                    && text.getShadowColor() == DARK) {
                return false;
            }
            text.setShadowLayer(radius, 0f, drop, DARK);
            return true;
        }
        if (!(view instanceof ViewGroup) || depth >= DEPTH) return false;
        ViewGroup group = (ViewGroup) view;
        boolean changed = false;
        for (int i = 0; i < group.getChildCount(); i++) changed |= shade(group.getChildAt(i), density, depth + 1);
        return changed;
    }

    /** Gives every text the shadow went on the shadow it had. Answers whether there was any. */
    static boolean putBack() {
        if (shaded.isEmpty()) return false;
        for (Map.Entry<TextView, Shadow> entry : shaded.entrySet()) {
            Shadow had = entry.getValue();
            entry.getKey().setShadowLayer(had.radius, had.dx, had.dy, had.colour);
        }
        shaded.clear();
        return true;
    }

    /** Tests give the author's column an id of their own, since a test app has none of Instagram's. */
    @VisibleForTesting
    static void idForTests(Context context, int id) {
        ids.putForTests(Utils.resourcePackage(context), ReelButtonRow.AUTHOR, id);
    }

    /** A text's shadow as it was before the name's shadow went on. */
    private static final class Shadow {
        final float radius;
        final float dx;
        final float dy;
        final int colour;

        Shadow(TextView text) {
            radius = text.getShadowRadius();
            dx = text.getShadowDx();
            dy = text.getShadowDy();
            colour = text.getShadowColor();
        }
    }

    private static final class Session implements ViewWatcher.Member {
        @Override
        public boolean wanted() {
            return Utils.settingsReady();
        }

        @Override
        public boolean preDraw(Activity owner, boolean laidOut) {
            try {
                if (!ReelNameShadow.wanted()) return putBack();
                return laidOut && look(owner);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_DECLUTTER, HOOK, failure);
                putBack();
                return false;
            }
        }

        /** A scroll brings in reel pages only while the switch is on; off, scrolls cost nothing here. */
        @Override
        public boolean followsScrolls() {
            return ReelNameShadow.wanted();
        }
    }
}
