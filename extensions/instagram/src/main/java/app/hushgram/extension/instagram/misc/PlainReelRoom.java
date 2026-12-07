/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.reels.TabBarLayoutChoice;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Keeps the Reels viewer above Instagram's own tab bar under the Classic layout with Glass tab bar off (#1024).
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
 * reel behind the bar as the glass does. A margin Instagram gave stays. Nothing moves on Instagram's choice or
 * Swipe, paused, or before the settings are ready.
 */
final class PlainReelRoom implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    static final long LOOK_MS = 250;
    /** Counted each time a Reels viewer is kept above Instagram's own bar, or let back down. */
    static final String COUNT_KEPT = "Reels viewer kept above Instagram's own bar";

    private static final Map<View, WeakReference<PlainReelRoom>> rooms = new WeakHashMap<>();
    private static final int[] AT = new int[2];

    private final View bar;
    private final Map<View, Integer> given = new WeakHashMap<>();
    private long lookedAt = Long.MIN_VALUE / 2;
    private int lastWanted = -1;

    private PlainReelRoom(View bar) {
        this.bar = bar;
        bar.addOnAttachStateChangeListener(this);
        if (bar.isAttachedToWindow()) bar.getViewTreeObserver().addOnPreDrawListener(this);
    }

    /**
     * Watches [activity]'s tab bar, once, when it wears no glass under the Classic layout. On Instagram's choice,
     * Swipe or paused, no frame listener goes on the window (#129).
     */
    static void apply(Activity activity) {
        try {
            if (!Utils.settingsReady() || HushgramPause.isPaused()) return;
            if (Settings.TAB_BAR_LAYOUT.get() != TabBarLayoutChoice.CLASSIC) return;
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

    @Override public boolean onPreDraw() {
        try {
            long now = SystemClock.uptimeMillis();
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
        bar.getViewTreeObserver().removeOnPreDrawListener(this);
    }
}
