/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.ToIntFunction;

import app.hushgram.extension.instagram.reels.FullScreenBars;
import app.hushgram.extension.instagram.reels.TabBarLayoutChoice;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Places the reels over Instagram's own tab bar with Glass tab bar off: above it under the Classic layout (#1024),
 * and behind a floating one on Instagram's choice when asked to (#1187).
 *
 * <p>Instagram's floating bar style, which an account can have under the Classic layout too, runs every screen to
 * the window's foot behind the bar, and under the Classic layout nothing lifts a reel over it. The bar covered the
 * reel's foot, clear mode's exit button with it, so a reel in clear mode had no button to bring its buttons back.
 * The glass places the reel itself ({@link GlassTabBar}), so this is only for a bar without it.
 *
 * <p>At most every {@link #LOOK_MS}, and at once when the room changes, each frame gives the Reels viewers in the
 * window a bottom margin reaching the bar's top while the bar keeps its slot ({@link GlassTabBar#reelsKeepTheSlot}),
 * and takes it back when it doesn't, as over a reel opened from a post, where Instagram hides the bar. The bar's
 * place is read without its slide, so hiding it as you scroll doesn't resize the reel. A Reels auto-hide runs the
 * reel behind the bar as the glass does. A margin Instagram gave stays.
 *
 * <p>On Instagram's choice, nothing moves unless Run Reels behind the tab bar or a Reels auto-hide is on and the
 * account has Instagram's floating bar. From 459 Instagram trades that bar for a solid one on Reels and stops every
 * screen above it, which left a black band under the reel, there even with the bar hidden. The patch keeps the bar
 * floating ({@link GlassTabBar#solidBarForReels}), so the viewer runs to the window's foot, and each frame the
 * caption, buttons and seek bar are raised clear of the bar ({@link ReelLift}), as over the glass pill. How far is
 * measured on each viewer, so one that still stops at the bar isn't raised. Off the Reels tab with the bar hidden,
 * as over a reel opened from a post, everything is put back. Nothing moves under Swipe, paused, or before the
 * settings are ready.
 */
final class PlainReelRoom implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    static final long LOOK_MS = 250;
    /** Counted each time a Reels viewer is kept above Instagram's own bar, or let back down. */
    static final String COUNT_KEPT = "Reels viewer kept above Instagram's own bar";
    /** Counted each time a bar starts having the reels run behind it (#1187). */
    static final String COUNT_BEHIND = "Reels run behind Instagram's floating bar";
    /** The key of the tag Instagram keeps the bar's style under, and the floating style's name in its enum. */
    static final String STYLE_TAG = "tab_bar_style";
    static final String FLOATING = "FLOATING";

    private static final Map<View, WeakReference<PlainReelRoom>> rooms = new WeakHashMap<>();
    private static final int[] AT = new int[2];
    /** Whether the bar last drawn had the reels run behind it, for a reader off the main thread. */
    static volatile boolean behindNow;

    private final View bar;
    private final Map<View, Integer> given = new WeakHashMap<>();
    private long lookedAt = Long.MIN_VALUE / 2;
    private int lastWanted = -1;

    /** Whether the last frame had the reels run behind the bar. */
    private boolean behind;
    private final ReelLift lift = new ReelLift();
    /** The Reels viewers last found, and those of them reaching down behind the bar. */
    private final ArrayList<View> viewers = new ArrayList<>(), under = new ArrayList<>();
    /** The bar's top in the window without its slide, kept from when it was last laid out. */
    private int barTop;
    private final ToIntFunction<View> slotUnder = viewer -> slot(viewer, barTop);
    @Nullable private WeakReference<View> stripRef;
    private final Rect stripRect = new Rect();
    private long footerRedrawAt = Long.MIN_VALUE / 2;

    private PlainReelRoom(View bar) {
        this.bar = bar;
        bar.addOnAttachStateChangeListener(this);
        if (bar.isAttachedToWindow()) bar.getViewTreeObserver().addOnPreDrawListener(this);
    }

    /**
     * Watches [activity]'s tab bar, once, when it wears no glass under the Classic layout, or on Instagram's choice
     * with the reels to run behind it. Otherwise, or paused, no frame listener goes on the window (#129).
     */
    static void apply(Activity activity) {
        try {
            if (!Utils.settingsReady() || HushgramPause.isPaused()) return;
            if (Settings.TAB_BAR_LAYOUT.get() != TabBarLayoutChoice.CLASSIC && !wantsBehind()) return;
            View found = GlassTabBar.barIn(activity.getWindow().getDecorView());
            if (!(found instanceof ViewGroup) || GlassTabBar.wearsGlass(found)) return;
            WeakReference<PlainReelRoom> held = rooms.get(found);
            if (held != null && held.get() != null) return;
            rooms.put(found, new WeakReference<>(new PlainReelRoom(found)));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "plain reel room", failure);
        }
    }

    /** The watcher on [bar], or null. For tests. */
    @Nullable
    static PlainReelRoom of(View bar) {
        WeakReference<PlainReelRoom> held = rooms.get(bar);
        return held == null ? null : held.get();
    }

    /**
     * Whether the reels are to run behind Instagram's own floating bar (#1187): Run Reels behind the tab bar or a
     * Reels auto-hide is on, the glass is off and the layout is left to Instagram.
     */
    static boolean wantsBehind() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && !Settings.GLASS_TAB_BAR.get()
                && Settings.TAB_BAR_LAYOUT.get() == TabBarLayoutChoice.INSTAGRAM
                && GlassTabBar.reelsRunBehind(Settings.GLASS_TAB_BAR_REELS_BEHIND.get(), Settings.GLASS_TAB_BAR_REELS_HIDE.get());
    }

    /** Whether [bar] is Instagram's own, watched here, and has the reels run behind it now. */
    static boolean behind(@Nullable View bar) {
        return bar != null && of(bar) != null && runsBehind(bar);
    }

    private static boolean runsBehind(View bar) {
        return wantsBehind() && !GlassTabBar.wearsGlass(bar) && floats(bar);
    }

    /** Whether Instagram draws [bar] in its floating style, by the tag it keeps on it. */
    static boolean floats(View bar) {
        int key = GlassTabBar.id(bar.getContext(), STYLE_TAG);
        Object style = key == 0 ? null : bar.getTag(key);
        return style instanceof Enum && FLOATING.equals(((Enum<?>) style).name());
    }

    @Override public boolean onPreDraw() {
        try {
            long now = SystemClock.uptimeMillis();
            boolean runs = runsBehind(bar);
            behindNow = runs;
            if (runs) return keepBehind(now);
            if (behind) {
                behind = false;
                lastWanted = -1;
                viewers.clear();
                lift.release();
            }
            int wanted = wanted(bar);
            if (wanted == lastWanted && now - lookedAt < LOOK_MS) return true;
            lookedAt = now;
            lastWanted = wanted;
            int viewer = GlassTabBar.id(bar.getContext(), GlassTabBar.REELS_ROOT);
            int moved = GlassTabBar.reelsAboveTheBar(bar.getRootView(), bar, viewer, wanted, given);
            if (moved > 0) {
                HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_KEPT);
                GlassTabBar.movedForReels("kept the Reels viewer above Instagram's own bar", moved, wanted);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "plain reel room", failure);
        }
        return true;
    }

    /**
     * Raises each reel's caption, buttons and seek bar clear of the bar, which floats over the reel, or puts them
     * back where the bar's slot isn't kept. Says whether the frame may be drawn as it was laid out.
     */
    private boolean keepBehind(long now) {
        int root = GlassTabBar.id(bar.getContext(), GlassTabBar.REELS_ROOT);
        if (!behind || now - lookedAt >= LOOK_MS) {
            if (!behind) HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_BEHIND);
            behind = true;
            lookedAt = now;
            lastWanted = 0;
            viewers.clear();
            // Takes back a margin given under the Classic layout. One of Instagram's own stays.
            GlassTabBar.reelsAboveTheBar(bar.getRootView(), bar, root, 0, given, viewers);
        }
        if (!GlassTabBar.reelsKeepTheSlot(bar, GlassTabBar.id(bar.getContext(), GlassTabBar.REELS_TAB))) {
            lift.release();
            return true;
        }
        int cover = cover(bar);
        if (cover > 0) barTop = bar.getRootView().getHeight() - cover;
        under.clear();
        for (View viewer : viewers) {
            if (viewer != null && viewer.isAttachedToWindow() && slot(viewer, barTop) > 0) under.add(viewer);
        }
        PlainScrollHide hider = PlainScrollHide.of(bar);
        int gap = dp(GlassTabBar.REELS_GAP_DP);
        lift.footerMoved = false;
        lift.raise(bar.getContext(), under, true, true, slotUnder, gap, hider == null ? 0f : hider.hide.awayShare());
        keepTheStrip(gap);
        under.clear();
        // As over the pill: a reel laid out shrunk over its footer waits for the layout that undoes it (#260).
        if (!lift.footerMoved || now - footerRedrawAt < GlassTabBar.FOOTER_REDRAW_MS) return true;
        footerRedrawAt = now;
        return false;
    }

    /** How far [viewer]'s content reaches down past [barTop], the bar's top, in the window's pixels. */
    static int slot(View viewer, int barTop) {
        viewer.getLocationInWindow(AT);
        return Math.max(0, AT[1] + viewer.getHeight() - viewer.getPaddingBottom() - barTop);
    }

    /** Keeps Instagram's touch strip on the raised seek bar, [below] past it at most, so it never lies on the bar. */
    private void keepTheStrip(int below) {
        if (under.isEmpty() || !(bar.getParent() instanceof View) || ((View) bar.getParent()).isLayoutRequested()) return;
        View strip = stripRef == null ? null : stripRef.get();
        if (strip == null || !strip.isAttachedToWindow()) {
            strip = GlassTabBar.find((View) bar.getParent(), GlassTabBar.TOUCH_STRIP);
            stripRef = strip == null ? null : new WeakReference<>(strip);
        }
        if (strip != null && GlassTabBar.stripOnTheReel(strip, under, GlassTabBar.id(bar.getContext(), GlassTabBar.SCRUBBER),
                below, FullScreenBars.systemStripTop(bar), stripRect)) {
            HookStatus.counted(FamilyNames.GLASS_TAB_BAR, GlassTabBar.COUNT_STRIP_KEPT);
        }
    }

    private int dp(int size) {
        return Math.round(size * bar.getResources().getDisplayMetrics().density);
    }

    /** The bottom margin the Reels viewers want under [bar]: how far the bar reaches up from the window's foot, or 0. */
    static int wanted(View bar) {
        if (!Utils.settingsReady() || HushgramPause.isPaused()) return 0;
        if (Settings.TAB_BAR_LAYOUT.get() != TabBarLayoutChoice.CLASSIC || GlassTabBar.wearsGlass(bar)) return 0;
        if (GlassTabBar.reelsRunBehind(false, Settings.GLASS_TAB_BAR_REELS_HIDE.get())) return 0;
        if (!GlassTabBar.reelsKeepTheSlot(bar, GlassTabBar.id(bar.getContext(), GlassTabBar.REELS_TAB))) return 0;
        return cover(bar);
    }

    /** From [bar]'s top, where it's laid out and not where a slide has it now, to its window's foot. */
    static int cover(View bar) {
        int window = bar.getRootView().getHeight();
        if (window <= 0 || bar.getHeight() <= 0) return 0;
        bar.getLocationInWindow(AT);
        int top = AT[1] - Math.round(bar.getTranslationY());
        return Math.max(0, Math.min(window, window - top));
    }

    @Override public void onViewAttachedToWindow(@NonNull View view) {
        bar.getViewTreeObserver().addOnPreDrawListener(this);
    }

    @Override public void onViewDetachedFromWindow(@NonNull View view) {
        behindNow = false;
        bar.getViewTreeObserver().removeOnPreDrawListener(this);
    }
}
