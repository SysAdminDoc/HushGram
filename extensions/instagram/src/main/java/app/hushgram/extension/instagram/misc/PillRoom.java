/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Room at a screen's foot under a floating pill (D#838, D#966). Screens run on behind the pill, so what
 * Instagram put at their foot sat under it: Messages' selection bar, with More, Reply and Delete, was drawn
 * over and its taps went to the tabs, so it looked frozen. The selection bar now stops above the pill. The
 * room goes on top of what Instagram gave it, which it gets back as soon as the pill doesn't show. A docked
 * bar's screens stop above it already and are left alone.
 */
final class PillRoom {
    static final String COUNT_FOOTER_LIFTED = "Selection bar kept above the pill";
    /**
     * Instagram's bars at the foot of Messages while chats are picked: their actions (More, Reply and Delete), and
     * the box that replies to them all. 457 inflates both from stubs as views.
     */
    static final String[] FOOTERS = {"direct_inbox_multi_select_footer", "direct_inbox_bulk_reply_footer"};
    /** How often the footers are looked for. Between looks the ones found are kept. */
    static final long FOOTER_LOOK_MS = 250;

    /** Each footer given room, with Instagram's own bottom margin and the margin it was given. */
    private final WeakHashMap<View, int[]> footers = new WeakHashMap<>();
    private final ArrayList<WeakReference<View>> footersFound = new ArrayList<>();
    private final int[] at = new int[2];
    private long footersAt = Long.MIN_VALUE / 2;

    /**
     * Keeps the room under [bar] for this frame, or puts everything back when it isn't a floating pill on the
     * screen. True when a margin changed, so the frame waits for the layout that follows.
     */
    boolean keep(View bar, boolean floating, long now) {
        int pillTop = floating ? pillTop(bar) : Integer.MIN_VALUE;
        if (pillTop == Integer.MIN_VALUE) return release();
        ViewGroup holder = (ViewGroup) bar.getParent();
        boolean moved = false;
        if (now - footersAt >= FOOTER_LOOK_MS) {
            footersAt = now;
            footersFound.clear();
            for (String name : FOOTERS) {
                int id = GlassTabBar.id(bar.getContext(), name);
                View footer = id == 0 ? null : holder.findViewById(id);
                if (footer != null) footersFound.add(new WeakReference<>(footer));
            }
        }
        for (WeakReference<View> ref : footersFound) {
            View footer = ref.get();
            if (footer != null) moved |= lift(footer, bar, pillTop);
        }
        return moved;
    }

    /** Gives every footer its own margin back. True when one changed. */
    boolean release() {
        boolean moved = false;
        if (footers.isEmpty() && footersFound.isEmpty()) return false;
        for (Map.Entry<View, int[]> held : new ArrayList<>(footers.entrySet())) {
            View footer = held.getKey();
            if (footer != null && footer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) footer.getLayoutParams();
                if (params.bottomMargin == held.getValue()[1]) {
                    params.bottomMargin = held.getValue()[0];
                    footer.setLayoutParams(params);
                    moved = true;
                }
            }
        }
        footers.clear();
        footersFound.clear();
        footersAt = Long.MIN_VALUE / 2;
        return moved;
    }

    /** Where the top of the bar is in its window as laid out, or MIN_VALUE when there's no pill on the screen. */
    private int pillTop(View bar) {
        if (HushgramPause.isPaused() || bar.getVisibility() != View.VISIBLE || !bar.isShown() || bar.getHeight() <= 0
                || !(bar.getParent() instanceof ViewGroup) || GlassTabBar.besideTheWindow(bar)) {
            return Integer.MIN_VALUE;
        }
        bar.getLocationInWindow(at);
        // As laid out: a pill sliding off on a scroll keeps the room it slides back into.
        return at[1] - Math.round(bar.getTranslationY());
    }

    /**
     * Stops [footer] above the pill, when it sits at its screen's foot. One Instagram placed anywhere else is
     * left where it is, and a margin that isn't the one given is Instagram's own, with the room on top.
     */
    private boolean lift(View footer, View bar, int pillTop) {
        if (!(footer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) || !(footer.getParent() instanceof View)
                || footer.getVisibility() != View.VISIBLE || footer.isLayoutRequested()) {
            return false;
        }
        View parent = (View) footer.getParent();
        if (parent.isLayoutRequested()) return false;
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) footer.getLayoutParams();
        int[] held = footers.get(footer);
        int own = held != null && params.bottomMargin == held[1] ? held[0] : params.bottomMargin;
        int floor = parent.getHeight() - parent.getPaddingBottom();
        if (footer.getBottom() + params.bottomMargin != floor) return false;
        parent.getLocationInWindow(at);
        int room = Math.max(0, Math.min(at[1] + floor - own - pillTop, bar.getHeight()));
        int wanted = own + room;
        if (held == null) {
            if (room == 0) return false;
            held = new int[2];
            footers.put(footer, held);
        }
        held[0] = own;
        held[1] = wanted;
        if (params.bottomMargin == wanted) return false;
        params.bottomMargin = wanted;
        footer.setLayoutParams(params);
        HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_FOOTER_LIFTED);
        return true;
    }
}
