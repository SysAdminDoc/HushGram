/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.graphics.Rect;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.misc.HomeTopReport;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Part of See-through status bar (#919): while Home's feed runs up behind the status bar
 * ({@link FullScreenBars#runsBehind}), Instagram keeps no room for the bar, so Home's top bar would start
 * under the clock. It's lowered below it, and Home's list with it. Only Home: other screens lay their pages
 * out under their bars by a fixed margin that a lowered bar would cover, so they keep Instagram's room.
 *
 * <p>The bar is lowered as {@link ReelsBarCutout} lowers a reels bar below a camera cutout, the way Instagram
 * lowers a bar on its own edge to edge screens: padding on top, and a bar of fixed height made that much
 * taller. A bar laid out clear of the status bar already is left alone.
 *
 * <p>Home's bar floats over Home's list, which starts its posts a bar's height down from its own top. With
 * the list running up behind the clock too, its first posts would sit under the lowered bar, so the list is
 * padded by as much as the bar was lowered and told not to clip to its padding: the posts start below the
 * bar and scroll up behind the clock. A list padded after it laid out keeps its first row where it was, part
 * way under the bar, so a list that was at its top is scrolled back to it once it has laid out again.
 *
 * <p>The list's room is only for a lowered bar on screen. On some accounts Instagram lays Home's bar out
 * below the clock itself while its list runs up behind it with room for the bar of its own, and a Home can
 * come without a bar by this name. Padded there anyway, the list started its posts a status bar's height
 * below the bar, an empty band at the top of Home (#1010). There it keeps its own padding, and a bar
 * Instagram takes away takes the list's room with it. Each change goes in the [HOME TOP] report.
 *
 * <p>As the feed scrolls Instagram slides the bar up by the height it had before it was lowered, which would
 * leave the lowered part showing behind the clock. So while the bar slides, the part of it still on screen
 * is cut short by as much again, in proportion: slid all the way, none of it shows. See-through top bar's
 * glass is the bar's background, so its frosted strip behind the clock goes the same way.
 *
 * <p>When the feed stops running behind the bar, the bar and list get their own padding, height and
 * clipping back, if nothing else changed them since. They're looked for after a layout only, at most as
 * often as {@link FullScreenBars} looks at the screen. Anything thrown leaves them as Instagram has them.
 */
final class StatusBarRoom implements ViewTreeObserver.OnGlobalLayoutListener, ViewTreeObserver.OnPreDrawListener {
    static final String COUNT_LOWERED = "top bar lowered below the status bar";
    static final String COUNT_SCROLLED_BACK = "list scrolled back to its top below the lowered bar";
    /** Who the [HOME TOP] report says set the room. */
    static final String WHO = "See-through status bar";
    /** Home's top bar, by the name Instagram gives it. */
    static final String[] BAR_IDS = {"main_feed_action_bar"};
    /** Home's list, by the name its class keeps in Instagram, that runs under Home's bar. */
    static final String HOME_LIST = "MainFeedRecyclerView";
    /** The most views looked at in one search, so a strange tree can't make a long one. */
    static final int MAX_VIEWS = 4000;

    /**
     * The padding and height a bar or list had before HushGram lowered it by {@code by}, whether it clipped to
     * its padding, and the clip HushGram gave a sliding bar.
     */
    private static final class Lowered {
        final int padding;
        final int height;
        final int by;
        final boolean clips;
        @Nullable Rect cut;

        Lowered(int padding, int height, int by, boolean clips) {
            this.padding = padding;
            this.height = height;
            this.by = by;
            this.clips = clips;
        }

        /** Whether [bar] still has the padding and height HushGram gave it. */
        boolean kept(View bar) {
            if (bar.getPaddingTop() != padding + by) return false;
            ViewGroup.LayoutParams params = bar.getLayoutParams();
            return height <= 0 || (params != null && params.height == height + by);
        }
    }

    /** Held weakly so a closed screen's bar can go. Main thread only. */
    private final WeakHashMap<View, Lowered> lowered = new WeakHashMap<>();
    private WeakReference<View> watched = new WeakReference<>(null);
    private boolean dirty = true;

    /** The status bar's height over [decor]'s window, shown or not, 0 where it can't be told. */
    @SuppressWarnings("deprecation")
    static int statusBar(View decor) {
        WindowInsets insets = decor.getRootWindowInsets();
        if (insets == null) return 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top;
        }
        return insets.getStableInsetTop();
    }

    /**
     * Whether Home's feed is the page on screen in [decor]: its list shown, and not a tab's page kept beside
     * the one showing, which Instagram's pager lays out off to the side. A page opened over Home, like a
     * profile, takes the list out.
     */
    static boolean homeFeedShows(View decor) {
        ArrayDeque<View> pending = new ArrayDeque<>();
        pending.add(decor);
        int seen = 0;
        while (!pending.isEmpty() && seen++ < MAX_VIEWS) {
            View view = pending.poll();
            if (view.getVisibility() != View.VISIBLE) continue;
            if (isList(view)) {
                if (view.isShown() && onScreen(view)) return true;
                continue;
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) pending.add(group.getChildAt(i));
            }
        }
        return false;
    }

    /** Whether [view] is in the window's width: its left edge within half its width of the window's. */
    private static boolean onScreen(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return Math.abs(at[0]) < Math.max(1, view.getWidth() / 2);
    }

    @Override public void onGlobalLayout() {
        // A new bar, or one Instagram padded again, only ever comes with a layout.
        dirty = true;
    }

    @Override public boolean onPreDraw() {
        try {
            for (Map.Entry<View, Lowered> entry : lowered.entrySet()) {
                View bar = entry.getKey();
                if (bar != null && !isList(bar)) cut(bar, entry.getValue());
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "top bar below the status bar slid", failure);
        }
        return true;
    }

    /**
     * Each look at [decor]'s screen: while its feed runs behind the status bar ([behind]) and the bar is
     * [status] tall, lowers the top bar and list that start above its foot; otherwise puts back all it lowered.
     */
    void follow(View decor, boolean behind, int status) {
        try {
            if (!behind || status <= 0) {
                putBack();
                return;
            }
            watch(decor);
            if (!dirty) return;
            dirty = false;
            List<View> found = bars(decor);
            // The bars first: the list is lowered by no more than the bar on screen was.
            int barBy = 0;
            for (View bar : found) {
                if (!isList(bar)) barBy = Math.max(barBy, lower(bar, decor, status, Integer.MAX_VALUE));
            }
            for (View list : found) {
                if (isList(list)) lower(list, decor, status, barBy);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "top bar below the status bar", failure);
        }
    }

    /** Gives each bar and list HushGram lowered its own padding, height and clipping back, and stops listening. */
    void putBack() {
        try {
            unwatch();
            for (Map.Entry<View, Lowered> entry : lowered.entrySet()) {
                View bar = entry.getKey();
                if (bar == null) continue;
                uncut(bar, entry.getValue());
                if (entry.getValue().kept(bar)) giveBack(bar, entry.getValue());
                HomeTopReport.note(WHO, bar, "put back, top padding " + bar.getPaddingTop());
            }
            lowered.clear();
            dirty = true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "top bar below the status bar put back", failure);
        }
    }

    /** How many bars and lists are lowered now, for tests. */
    int loweredCount() {
        return lowered.size();
    }

    private void watch(View decor) {
        if (watched.get() == decor) return;
        unwatch();
        ViewTreeObserver observer = decor.getViewTreeObserver();
        if (!observer.isAlive()) return;
        observer.addOnGlobalLayoutListener(this);
        observer.addOnPreDrawListener(this);
        watched = new WeakReference<>(decor);
        dirty = true;
    }

    private void unwatch() {
        View decor = watched.get();
        watched = new WeakReference<>(null);
        if (decor == null) return;
        ViewTreeObserver observer = decor.getViewTreeObserver();
        if (!observer.isAlive()) return;
        observer.removeOnGlobalLayoutListener(this);
        observer.removeOnPreDrawListener(this);
    }

    /**
     * Home's top bar in [root] by its name, and Home's list by its class's, past what's gone. A bar's or the
     * list's own views aren't looked through.
     */
    static List<View> bars(View root) {
        List<View> found = new ArrayList<>();
        int[] ids = new int[BAR_IDS.length];
        boolean any = false;
        for (int i = 0; i < ids.length; i++) {
            ids[i] = FullScreenBars.id(root.getContext(), BAR_IDS[i]);
            any |= ids[i] != 0;
        }
        if (!any) return found;
        ArrayDeque<View> pending = new ArrayDeque<>();
        pending.add(root);
        int seen = 0;
        while (!pending.isEmpty() && seen++ < MAX_VIEWS) {
            View view = pending.poll();
            if (view.getVisibility() == View.GONE) continue;
            if (isBar(view, ids) || isList(view)) {
                found.add(view);
                continue;
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) pending.add(group.getChildAt(i));
            }
        }
        return found;
    }

    private static boolean isBar(View view, int[] ids) {
        int id = view.getId();
        if (id == View.NO_ID) return false;
        for (int bar : ids) {
            if (bar != 0 && id == bar) return true;
        }
        return false;
    }

    /** Whether [view] is Home's list, whatever Instagram's class around it is called. */
    static boolean isList(View view) {
        if (!(view instanceof ViewGroup)) return false;
        for (Class<?> type = view.getClass(); type != null && type != View.class; type = type.getSuperclass()) {
            if (type.getSimpleName().equals(HOME_LIST)) return true;
        }
        return false;
    }

    /**
     * Lowers [view], Home's top bar or list, so it starts below the status bar's foot at [status], by no more
     * than [most]. Says how far it's lowered now, 0 when it has its own padding.
     */
    private int lower(View view, View decor, int status, int most) {
        Lowered was = lowered.get(view);
        if (was != null && !was.kept(view)) {
            // Instagram padded or sized it itself since: that's its own from now on.
            uncut(view, was);
            lowered.remove(view);
            was = null;
        }
        boolean list = isList(view);
        ViewGroup.LayoutParams params = view.getLayoutParams();
        int padding = was == null ? view.getPaddingTop() : was.padding;
        // A list keeps its height and scrolls its posts up through the padding.
        int height = list ? 0 : was == null ? (params == null ? 0 : params.height) : was.height;
        boolean clips = was == null ? list && ((ViewGroup) view).getClipToPadding() : was.clips;
        int by = Math.min(most, Math.max(0, status - ReelsBarCutout.layoutTop(view, decor) - padding));
        if (was != null && was.by == by) return by;
        if (by == 0) {
            if (was != null) {
                uncut(view, was);
                giveBack(view, was);
                HomeTopReport.note(WHO, view, "gave back its room, top padding " + was.padding);
            }
            lowered.remove(view);
            return 0;
        }
        boolean atTop = list && was == null && !view.canScrollVertically(-1);
        if (was != null) uncut(view, was);
        set(view, padding + by, height > 0 ? height + by : height);
        Lowered now = new Lowered(padding, height, by, clips);
        lowered.put(view, now);
        if (list) {
            ((ViewGroup) view).setClipToPadding(false);
            // Posted behind the layout the padding asked for, which is when the list keeps its first row in place.
            if (atTop) view.post(() -> backToTop(view, now));
        }
        HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, COUNT_LOWERED);
        HomeTopReport.note(WHO, view, (list ? "padded by " : "lowered by ") + by + " for a " + status
                + " status bar, top padding " + padding + " to " + (padding + by)
                + (height > 0 ? ", height " + height + " to " + (height + by) : ""));
        return by;
    }

    /** Scrolls [list], at its top before it was lowered as [mark], back there now that it has laid out again. */
    private void backToTop(View list, Lowered mark) {
        try {
            if (lowered.get(list) != mark || !list.canScrollVertically(-1)) return;
            // The list stops at its top, so this goes no further than the rows it kept in place.
            list.scrollBy(0, -mark.by);
            HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, COUNT_SCROLLED_BACK);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "list back to its top", failure);
        }
    }

    /**
     * Before each frame: cuts lowered [bar] short while Instagram slides it up, so as it slides its original
     * height the part still on screen goes from the whole bar to none of it. No cut at rest. See-through top
     * bar's glass is cut the same way, so its strip behind the clock goes with the bar.
     */
    private static void cut(View bar, Lowered was) {
        if (was.cut != null && !was.cut.equals(bar.getClipBounds())) {
            // Something else clipped the bar since: that's its own.
            was.cut = null;
            return;
        }
        int own = bar.getHeight() - was.by;
        int slid = Math.round(-upwards(bar));
        if (own <= 0 || slid <= 0) {
            uncut(bar, was);
            return;
        }
        if (was.cut == null && bar.getClipBounds() != null) return;
        slid = Math.min(slid, own);
        int bottom = own + was.by - (int) ((long) slid * was.by / own);
        Rect want = new Rect(0, 0, bar.getWidth(), bottom);
        if (want.equals(was.cut)) return;
        bar.setClipBounds(want);
        was.cut = want;
    }

    /** Takes off the clip HushGram gave [bar], if it's still the one it has. */
    private static void uncut(View bar, Lowered was) {
        if (was.cut == null) return;
        if (was.cut.equals(bar.getClipBounds())) bar.setClipBounds(null);
        was.cut = null;
    }

    /** How far [bar] and the views it's in are moved down, negative for up. */
    private static float upwards(View bar) {
        float by = 0f;
        View at = bar;
        for (int i = 0; i < 64 && at != null; i++) {
            by += at.getTranslationY();
            ViewParent parent = at.getParent();
            at = parent instanceof View ? (View) parent : null;
        }
        return by;
    }

    private static void giveBack(View view, Lowered was) {
        set(view, was.padding, was.height);
        if (isList(view)) ((ViewGroup) view).setClipToPadding(was.clips);
    }

    private static void set(View bar, int padding, int height) {
        bar.setPaddingRelative(bar.getPaddingStart(), padding, bar.getPaddingEnd(), bar.getPaddingBottom());
        ViewGroup.LayoutParams params = bar.getLayoutParams();
        if (params != null && height > 0 && params.height != height) {
            params.height = height;
            bar.setLayoutParams(params);
        }
    }
}
