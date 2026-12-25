/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.content.res.Resources;
import android.graphics.Rect;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.widget.SeekBar;

import java.util.Collections;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.misc.GlassTabBar;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Keeps a reel's seek bar out of the strip at the window's foot where a swipe up leaves the app (#450, #385).
 *
 * <p>A viewer that runs to the window's foot has its seek bar on the very last pixels: Instagram's own screen
 * for a reel opened from a profile, or any reel once the tab bar has given up its room. A drag along it then
 * can swipe home. The floating glass pill raises a reel's controls past that strip for the viewers it knows of,
 * but nothing did for the rest. So before the first frame of each reel Instagram binds ({@link #bound}), and each
 * time the bar's position changes, at most every {@link #LOOK_MS}, the
 * view holding the bar goes up by however far the bar still reaches into the strip. A bar that's clear of it,
 * as anything already raised is, gets nothing, and one that stops needing it goes back. A tab bar showing over
 * the reel counts as part of that strip ({@link #tabBarCover(View)}, #1024).
 *
 * <p>The holder is moved rather than the bar, so the bar's time label, which follows what the views around the
 * bar do, comes along. Where the holder sits in a short row, the row goes instead: Instagram draws the times it
 * shows during a drag beside the holder, and left behind they'd end up under the raised bar (#567). The reel's
 * name, caption and buttons sit just over that row, so they go up as far ({@link #along}), or the bar would
 * land on the caption (#633). Instagram's touch strip for the bar comes too ({@link #touches}). Off when
 * HushGram is paused or the settings aren't ready, when anything lifted is put back.
 */
public final class ReelSeekRoom {
    /** How often, at most, a playing bar is measured. */
    static final long LOOK_MS = 300;

    /** A parent over this share of the window is the page around the bar, not a row of its controls. */
    static final int ROW_SHARE = 4;

    /** The view holding a reel's name and caption. */
    static final String INFO = "clips_media_info_component";

    /** The step a failure is reported under. */
    static final String STEP = "seek bar room";

    /**
     * The part of a pixel each lift adds past its whole pixels ({@link #move}), so a translation Instagram writes
     * itself, a whole pixel count or a step of one of its slides, never matches the one this left. A
     * sixty-fourth of a pixel never shows, and it's exact in a float, so adding and taking it away leaves nothing.
     */
    static final float MARK = 1f / 64;

    /** What's been done to one holder. */
    private static final class Held {
        /** How far this has the holder up. */
        int lift;
        /** The holder's translation as this last left it, to tell when Instagram has rewritten it. */
        float wrote;
        long lookedAt;
    }

    /** The holders moved or looked at, held weakly. Main thread only. */
    private static final WeakHashMap<View, Held> HELD = new WeakHashMap<>();
    /** The scroll this gave each view that came along with a holder ({@link #along}). Main thread only. */
    private static final WeakHashMap<View, Integer> SCROLLED = new WeakHashMap<>();
    /** The bars waiting for their look before the next frame ({@link #bound}). Main thread only. */
    private static final WeakHashMap<View, Boolean> WAITING = new WeakHashMap<>();
    private static final int[] AT = new int[2];
    private static final Rect RECT = new Rect();

    private ReelSeekRoom() {
    }

    /** How far up a bar whose bottom is at [bottom] goes to clear a [strip] at the foot of a window [window] tall. */
    static int liftFor(int bottom, int window, int strip) {
        if (window <= 0 || strip <= 0) return 0;
        return Math.max(0, Math.min(strip, bottom - (window - strip)));
    }

    /** Called with every change of a reel seek bar's position. Never throws. */
    static void keep(View bar) {
        look(bar, false);
    }

    /**
     * Called as Instagram binds a seek bar container to a reel ([container]). Each bar in it is looked at before
     * the next frame, from where it sits once its reel has settled in the viewer, whenever it was last looked at.
     * Before, a reel swiped in waited for its first play tick, so its name, caption and buttons showed low for a
     * moment and then jumped up (#1174). Never throws.
     */
    static void bound(Object container) {
        try {
            if (!(container instanceof View) || !Utils.settingsReady()) return;
            for (SeekBar bar : ReelTimeLabel.barsIn((View) container)) lookBeforeNextFrame(bar);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_SEEK_BAR, STEP, failure);
        }
    }

    /** Looks at [bar] once, before the frame after its layout, as {@link #bound} says. */
    private static void lookBeforeNextFrame(View bar) {
        if (WAITING.put(bar, Boolean.TRUE) != null) return;
        ViewTreeObserver.OnPreDrawListener[] once = new ViewTreeObserver.OnPreDrawListener[1];
        once[0] = () -> {
            ViewTreeObserver observer = bar.getViewTreeObserver();
            if (observer.isAlive()) observer.removeOnPreDrawListener(once[0]);
            WAITING.remove(bar);
            look(bar, true);
            return true;
        };
        bar.getViewTreeObserver().addOnPreDrawListener(once[0]);
    }

    /**
     * Measures [bar] and lifts its holder as far as it needs: as it is now, at most every {@link #LOOK_MS}, or,
     * when [settled], right away and where it will be once its reel settles ({@link #settledBottom(View)}).
     */
    private static void look(View bar, boolean settled) {
        try {
            if (bar == null || !(bar.getParent() instanceof View)) return;
            View holder = lifted((View) bar.getParent(), bar.getRootView().getHeight());
            if (!due(holder, SystemClock.uptimeMillis()) && !settled) return;
            boolean ready = Utils.settingsReady() && bar.isShown();
            int bottom = 0, window = 0, strip = 0, room = 0;
            if (ready) {
                if (settled) {
                    bottom = settledBottom(bar);
                } else {
                    bar.getLocationInWindow(AT);
                    bottom = AT[1] + bar.getHeight();
                }
                window = bar.getRootView().getHeight();
                strip = strip(bar);
                room = Math.max(strip, tabBarCover(bar));
            }
            keep(holder, ready, bottom, window, room);
            along(holder, FullScreenBars.id(bar.getContext(), INFO));
            if (ready) {
                touches(bar, holder, FullScreenBars.id(bar.getContext(), GlassTabBar.TOUCH_STRIP),
                        dp(bar, GlassTabBar.STRIP_BELOW_DP), FullScreenBars.systemStripTop(bar) - (room - strip));
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_SEEK_BAR, STEP, failure);
        }
    }

    /**
     * Where [bar]'s bottom will be in the window once its reel has settled in the Reels pager: its place in its own
     * page, under the top of the view holding the pages. A page Instagram binds is often still off the screen or
     * sliding in, so where the bar is now says nothing about the room it will need. Where it isn't in a Reels
     * pager, where it is now.
     */
    static int settledBottom(View bar) {
        int pagerId = FullScreenBars.id(bar.getContext(), ReelButtonRow.PAGER);
        for (View at = bar; pagerId != 0 && at.getParent() instanceof View; at = (View) at.getParent()) {
            View parent = (View) at.getParent();
            if (parent.getId() != pagerId || !(parent instanceof ViewGroup)) continue;
            ViewGroup pages = ReelButtonRow.pagesOf((ViewGroup) parent);
            View page = pageIn(bar, pages);
            if (page == null) break;
            pages.getLocationInWindow(AT);
            return settledBottom(bar, page, AT[1]);
        }
        bar.getLocationInWindow(AT);
        return AT[1] + bar.getHeight();
    }

    /** The child of [pages] [bar] is in, or null. */
    private static View pageIn(View bar, ViewGroup pages) {
        for (View at = bar; at.getParent() instanceof View; at = (View) at.getParent()) {
            if (at.getParent() == pages) return at;
        }
        return null;
    }

    /** [bar]'s bottom in the window with its [page] at the top of the pages, which is [pagesTop] down the window. */
    static int settledBottom(View bar, View page, int pagesTop) {
        float[] at = ReelButtonRow.placeIn(bar, page);
        if (at == null) {
            bar.getLocationInWindow(AT);
            return AT[1] + bar.getHeight();
        }
        return Math.round(pagesTop + at[1]) + bar.getHeight();
    }

    /**
     * How much of the window's foot the tab bar in [seekBar]'s window covers, so the seek bar goes over it as
     * it goes over the system's strip (#1024). Instagram's floating bar style, which an account can have under
     * the Classic layout too, leaves every screen running to the window's foot behind the bar, the Reels viewer
     * included, and the seek bar ended up under the tabs. 0 with no tab bar in that window.
     */
    static int tabBarCover(View seekBar) {
        int id = FullScreenBars.id(seekBar.getContext(), ReelProfileTabBar.TAB_BAR);
        View root = seekBar.getRootView();
        View tabBar = id == 0 ? null : root.findViewById(id);
        return tabBar == null ? 0 : tabBarCover(tabBar, root.getHeight(), GlassTabBar.placesReels(tabBar));
    }

    /**
     * {@link #tabBarCover(View)} for [tabBar] in a window [window] tall: from the bar's top as it is now to the
     * window's foot. Nothing for a bar that isn't showing, or one slid out of the window. Where HushGram places a reel's
     * controls over the bar itself ([placed], {@link GlassTabBar#placesReels}), it's left to that.
     */
    static int tabBarCover(View tabBar, int window, boolean placed) {
        if (placed || window <= 0 || !tabBar.isShown() || tabBar.getHeight() <= 0 || tabBar.getAlpha() <= 0f) return 0;
        tabBar.getLocationInWindow(AT);
        return Math.max(0, Math.min(window, window - AT[1]));
    }

    /** The view to move for a bar in [holder] on a window [window] tall: the short row it sits in, or else itself. */
    static View lifted(View holder, int window) {
        if (!(holder.getParent() instanceof View)) return holder;
        View row = (View) holder.getParent();
        int height = row.getHeight();
        return height > 0 && height * ROW_SHARE <= window ? row : holder;
    }

    /** Whether it's time to measure this holder's bar again, and notes that it's being done now if so. */
    static boolean due(View holder, long now) {
        Held held = HELD.get(holder);
        if (held == null) {
            held = new Held();
            HELD.put(holder, held);
        } else if (now - held.lookedAt < LOOK_MS) {
            return false;
        }
        held.lookedAt = now;
        return true;
    }

    /** With [ready] false anything lifted goes back. [bottom] is the bar's bottom in the window as it is now. */
    static void keep(View holder, boolean ready, int bottom, int window, int strip) {
        Held held = HELD.get(holder);
        if (held == null) return;
        // Instagram laid the holder out again and took the lift away with it, so there's none left to take
        // back. Taking it back anyway pushed a hidden bar down into the strip, where it stayed (#694).
        if (held.lift != 0 && holder.getTranslationY() != held.wrote) held.lift = 0;
        if (!ready) {
            if (held.lift != 0) move(holder, held, 0);
            return;
        }
        move(holder, held, liftFor(bottom + held.lift, window, strip));
    }

    /**
     * Whether [view] is a seek bar's holder or row this has up, with no translation under the lift but this
     * one. The floating glass pill raises the same row for the reels it knows, and takes such a lift over
     * rather than leaving it be as Instagram's (#704). Once it has, the next look finds the translation
     * rewritten and lets go of the lift ({@link #keep(View, boolean, int, int, int)}). Main thread only.
     */
    public static boolean holdsUp(View view) {
        Held held = HELD.get(view);
        return held != null && held.lift != 0 && held.wrote == MARK - held.lift && view.getTranslationY() == held.wrote;
    }

    /** Whether [view] is a band over the bar that this has scrolled up as far as the bar ({@link #along}). Main thread only. */
    public static boolean scrollsUp(View view) {
        Integer ours = SCROLLED.get(view);
        return ours != null && ours != 0 && view.getScrollY() == ours;
    }

    /**
     * Raises [holder] by [lift] over the translation Instagram gave it, which a lift of 0 gives back as it was.
     * A lift carries {@link #MARK} on top of its whole pixels. Without it, a lift that just cancelled Instagram's
     * own translation wrote 0, the very value Instagram writes when it takes its translation away. The lift then
     * read as still in place, and taking it back pushed the bar down by the lift, behind the tab bar (#892).
     */
    private static void move(View holder, Held held, int lift) {
        if (lift == held.lift) return;
        float under = held.lift == 0 ? holder.getTranslationY() : held.wrote + held.lift - MARK;
        held.wrote = lift == 0 ? under : under - lift + MARK;
        holder.setTranslationY(held.wrote);
        held.lift = lift;
    }

    /**
     * Raises each other child of [holder]'s parent that holds the reel's name and caption ([info]) as far as
     * the holder is up, so the raised bar keeps its place under them. Their content scrolls rather than the
     * views moving, as under the glass pill (#221): Litho puts a child it animates back where its layout says,
     * counting the translations of the views it's in but not their scrolls. It never scrolls past the highest
     * child's top, which would cut that child off. A view whose scroll is neither 0 nor the last one this gave
     * is someone else's and is left to them.
     */
    static void along(View holder, int info) {
        if (info == 0 || !(holder.getParent() instanceof ViewGroup)) return;
        Held held = HELD.get(holder);
        int lift = held == null ? 0 : held.lift;
        ViewGroup row = (ViewGroup) holder.getParent();
        for (int i = 0; i < row.getChildCount(); i++) {
            View band = row.getChildAt(i);
            if (band == holder || !(band instanceof ViewGroup) || band.findViewById(info) == null) continue;
            scroll(band, Math.min(lift, GlassTabBar.roomAbove((ViewGroup) band)));
        }
    }

    private static void scroll(View band, int by) {
        Integer ours = SCROLLED.get(band);
        int now = band.getScrollY();
        if (ours == null ? now != 0 : now != ours) {
            SCROLLED.remove(band);
            return;
        }
        if (by <= 0) {
            if (ours != null) {
                SCROLLED.remove(band);
                band.scrollTo(band.getScrollX(), 0);
            }
            return;
        }
        SCROLLED.put(band, by);
        if (now != by) band.scrollTo(band.getScrollX(), by);
    }

    /**
     * Keeps Instagram's touch strip for the seek bar ([stripId]) on [bar] while [holder] has it up, so a drag
     * along the bar where it now shows seeks (#633). Instagram measured the strip for the bar where it was, so
     * left there it took drags over the caption while one on the bar reached the reel. It runs [below] past
     * the bar, as over Instagram's own, but never past [floor] ({@link GlassTabBar#stripOnTheReel}), which
     * the glass pill keeps to as well, so the two never pull it apart.
     */
    static void touches(View bar, View holder, int stripId, int below, int floor) {
        Held held = HELD.get(holder);
        if (stripId == 0 || held == null || held.lift == 0) return;
        View strip = touchStrip(bar, stripId);
        if (strip != null) GlassTabBar.stripOnTheReel(strip, Collections.singletonList(bar), 0, below, floor, RECT);
    }

    /** Instagram's touch strip, [stripId]: a child of one of [bar]'s parents, beside the screens the reel is on. */
    private static View touchStrip(View bar, int stripId) {
        for (ViewParent parent = bar.getParent(); parent instanceof ViewGroup; parent = parent.getParent()) {
            ViewGroup group = (ViewGroup) parent;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child.getId() == stripId) return child;
            }
        }
        return null;
    }

    private static int dp(View view, int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }

    /**
     * How tall the strip at the window's foot is: the navigation bar at its full height whether it shows or
     * not, or the area the system keeps for its gestures where that's taller ({@link #strip(int, int, int)}). A window
     * ending above the screen's foot has no bar under it to take for one it doesn't report (#633).
     */
    static int strip(View view) {
        WindowInsets insets = view.getRootWindowInsets();
        if (insets == null) return 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return strip(insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom,
                    insets.getInsetsIgnoringVisibility(WindowInsets.Type.mandatorySystemGestures()).bottom,
                    FullScreenBars.unreportedNavHeight(view));
        }
        return strip(insets.getStableInsetBottom(), 0, FullScreenBars.unreportedNavHeight(view));
    }

    /**
     * The strip from the navigation bar's height [nav] and the system's gesture area [gestures]: the taller.
     * A Samsung with its gesture hint hidden reports neither, though a swipe up from there still leaves the
     * app, and its curved corners cut off the ends of a bar on the edge (#633): then [unreported], the height
     * the bar is taken to have ({@link FullScreenBars#unreportedNavHeight}). With the bar on the gesture line,
     * the gap picked under that switch goes on top (#956), so the bar's room and the floating tab bar's lift,
     * which both read this, keep it alike.
     */
    public static int strip(int nav, int gestures, int unreported) {
        boolean line = Utils.settingsReady() && Settings.REEL_SEEK_ON_GESTURE_LINE.get();
        int strip = strip(nav, gestures, unreported, line);
        return line && nav > 0 ? strip + gap() : strip;
    }

    /** The gap the bar keeps above the gesture line, in pixels, from Gap above the gesture line's dp (#956). */
    private static int gap() {
        int dp = Math.max(0, Settings.REEL_SEEK_GESTURE_GAP.get());
        return Math.round(dp * Resources.getSystem().getDisplayMetrics().density);
    }

    /**
     * {@link #strip(int, int, int)}, with [line] the switch that puts the bar right on the gesture line (#903):
     * then the navigation bar alone counts where the phone reports one, and the rest of the gesture area is
     * left under the bar. A phone reporting no bar keeps the gesture area, or the height it's taken to have.
     */
    static int strip(int nav, int gestures, int unreported, boolean line) {
        int measured = line && nav > 0 ? nav : Math.max(nav, gestures);
        return measured > 0 ? measured : Math.max(0, unreported);
    }
}
