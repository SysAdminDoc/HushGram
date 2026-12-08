/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Space above the tab bar on Reels (#1092): the Reels viewers ({@link GlassTabBar#REELS_ROOT}) get that many dp of
 * bottom padding on top of their own, so the reel and everything Instagram lays over it (name, caption, buttons,
 * seek bar) end that far above the tab bar, with the window's black in between.
 *
 * <p>Padding, not the viewer's bottom margin: the margin is where Instagram, the glass ({@link GlassTabBar#reelsAboveTheBar})
 * and {@link PlainReelRoom} each stop the viewer at the bar, and each takes a margin it didn't give for one of
 * Instagram's own. The padding is added inside wherever they stop it, under every tab bar style.
 *
 * <p>The space is kept only while a viewer keeps the bar's slot under it ({@link GlassTabBar#reelsKeepTheSlot}): a
 * reel opened from a post, where Instagram hides the bar, or a reel run behind the bar (Run Reels behind the tab bar
 * on a floating pill, a Reels auto-hide) gets Instagram's padding back. A padding Instagram set since this wrote one
 * is the one added to. 0, the start, changes nothing, and paused nothing moves.
 *
 * <p>{@code FullScreenBars}' frame watcher calls {@link #follow} on every frame of each resumed window. It looks at the
 * views at most every {@link #LOOK_MS}, and at once when the slider moves.
 */
public final class ReelGap {
    static final long LOOK_MS = 250;
    /** Counted each time a Reels viewer gets its space above the tab bar, or loses it. */
    static final String COUNT_PADDED = "Reels viewer kept a space above the tab bar";

    /**
     * Each Reels viewer given room, in every window: the bottom padding it had before (Instagram's) and the one this
     * wrote. Kept across a window's pause, so a viewer paused with its space keeps it and isn't given it twice.
     */
    private static final Map<View, int[]> GIVEN = new WeakHashMap<>();

    private long lookedAt = Long.MIN_VALUE / 2;
    private int lastChosen = -1;
    private final List<View> found = new ArrayList<>();

    /** Every frame of the window [decor] belongs to. Never throws. */
    public void follow(View decor) {
        try {
            int chosen = chosen();
            if (chosen == 0 && GIVEN.isEmpty()) {
                lastChosen = 0;
                return;
            }
            long now = SystemClock.uptimeMillis();
            if (chosen == lastChosen && now - lookedAt < LOOK_MS) return;
            lookedAt = now;
            lastChosen = chosen;
            int moved = place(decor, wanted(decor, chosen));
            if (moved > 0) HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, COUNT_PADDED);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "reel space above the tab bar", failure);
        }
    }

    /** The space chosen in dp, or 0 before the settings are ready or while paused. */
    static int chosen() {
        if (!Utils.settingsReady() || HushgramPause.isPaused()) return 0;
        return Math.max(0, Settings.REEL_TAB_BAR_GAP.get());
    }

    /**
     * The padding in px the Reels viewers under [decor] want on top of their own for [dp]: all of it while a viewer
     * stops at the tab bar, else 0.
     */
    static int wanted(View decor, int dp) {
        if (dp <= 0) return 0;
        View bar = GlassTabBar.barIn(decor);
        if (bar == null || !GlassTabBar.reelsKeepTheSlot(bar, GlassTabBar.id(decor.getContext(), GlassTabBar.REELS_TAB))) {
            return 0;
        }
        boolean behind = GlassTabBar.wearsFloatingGlass(bar) && Settings.GLASS_TAB_BAR_REELS_BEHIND.get();
        if (GlassTabBar.reelsRunBehind(behind, Settings.GLASS_TAB_BAR_REELS_HIDE.get())) return 0;
        return Math.round(dp * decor.getResources().getDisplayMetrics().density);
    }

    /** Gives each Reels viewer under [decor] [wanted] px over its own bottom padding. Returns how many changed. */
    int place(View decor, int wanted) {
        found.clear();
        int id = GlassTabBar.id(decor.getContext(), GlassTabBar.REELS_ROOT);
        if (id != 0) viewers(decor, id, found, 0);
        // At 0 every viewer given room gets its own back, one put away off the window included, which would
        // otherwise come back later with the space in it and be taken for Instagram's own.
        if (wanted == 0) {
            for (View viewer : GIVEN.keySet()) {
                if (viewer != null && !found.contains(viewer)) found.add(viewer);
            }
        }
        int moved = 0;
        for (View viewer : found) {
            if (pad(viewer, wanted, GIVEN)) moved++;
        }
        found.clear();
        return moved;
    }

    private static void viewers(View view, int id, List<View> into, int depth) {
        if (depth > 60) return;
        if (view.getId() == id) {
            into.add(view);
            return;
        }
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) viewers(group.getChildAt(i), id, into, depth + 1);
    }

    /**
     * Gives [view] a bottom padding [wanted] px over Instagram's own, or Instagram's back for 0. A padding that
     * isn't the one this wrote is Instagram's, and the one added to. Says whether it changed.
     */
    static boolean pad(View view, int wanted, Map<View, int[]> given) {
        int now = view.getPaddingBottom();
        int[] held = given.get(view);
        boolean ours = held != null && now == held[1];
        int own = ours ? held[0] : now;
        if (wanted <= 0) {
            given.remove(view);
            if (!ours || now == own) return false;
            view.setPadding(view.getPaddingLeft(), view.getPaddingTop(), view.getPaddingRight(), own);
            return true;
        }
        int target = own + wanted;
        given.put(view, new int[]{own, target});
        if (now == target) return false;
        view.setPadding(view.getPaddingLeft(), view.getPaddingTop(), view.getPaddingRight(), target);
        return true;
    }

    /** The padding [viewer] had before this gave it room, or null when it gave none. For tests. */
    @Nullable
    static Integer ownPadding(View viewer) {
        int[] held = GIVEN.get(viewer);
        return held == null ? null : held[0];
    }

    /** Forgets every viewer given room. For tests. */
    static void forgetForTests() {
        GIVEN.clear();
    }
}
