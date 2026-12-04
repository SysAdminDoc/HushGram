/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;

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
 * over and its taps went to the tabs, so it looked frozen, and a list's last row never came out from behind
 * the glass. The selection bar now stops above the pill, and a list behind the pill gets the pill's room at
 * its bottom, the navigation bar's included, and draws into it, so its last row scrolls clear while the rows
 * above still pass behind the glass. The room goes on top of what Instagram gave each, which they get back as
 * soon as the pill doesn't show. A docked bar's screens stop above it already and are left alone.
 */
final class PillRoom {
    static final String COUNT_FOOTER_LIFTED = "Selection bar kept above the pill";
    static final String COUNT_LIST_PADDED = "List given room under the pill";
    /**
     * Instagram's bars at the foot of Messages while chats are picked: their actions (More, Reply and Delete), and
     * the box that replies to them all. 457 inflates both from stubs as views.
     */
    static final String[] FOOTERS = {"direct_inbox_multi_select_footer", "direct_inbox_bulk_reply_footer"};
    /** How often the footers are looked for, and the lists behind the pill. Between looks the ones found are kept. */
    static final long FOOTER_LOOK_MS = 250;
    static final long LIST_LOOK_MS = 500;
    /** How many views one look for the lists walks at most, so a deep screen never costs a long frame. */
    static final int MAX_VIEWS = 4000;

    /** Each footer given room, with Instagram's own bottom margin and the margin it was given. */
    private final WeakHashMap<View, int[]> footers = new WeakHashMap<>();
    /**
     * Each list given room, with Instagram's own bottom padding, the padding it was given, 1 when it clipped to
     * its padding before, and its top padding then.
     */
    private final WeakHashMap<View, int[]> lists = new WeakHashMap<>();
    private final ArrayList<WeakReference<View>> footersFound = new ArrayList<>();
    private final ArrayList<View> found = new ArrayList<>();
    private final int[] at = new int[2];
    private final int[] ownRoom = new int[3];
    private long footersAt = Long.MIN_VALUE / 2;
    private long listsAt = Long.MIN_VALUE / 2;
    private int walked;

    /**
     * Keeps the room under [bar] for this frame, or puts everything back when it isn't a floating pill on the
     * screen. True when a margin or padding changed, so the frame waits for the layout that follows.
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
        if (now - listsAt >= LIST_LOOK_MS) {
            listsAt = now;
            found.clear();
            walked = 0;
            Context context = bar.getContext();
            ownRoom[0] = GlassTabBar.id(context, GlassTabBar.REELS_ROOT);
            ownRoom[1] = GlassTabBar.id(context, GlassTabBar.STORY_ROOT);
            ownRoom[2] = GlassTabBar.id(context, GlassTabBar.CHAT_ROOT);
            // Only what's under the bar: the views before it in its holder.
            int end = holder.indexOfChild(bar);
            for (int i = 0; i < end; i++) look(holder.getChildAt(i), holder);
            for (View list : new ArrayList<>(lists.keySet())) {
                if (!found.contains(list)) moved |= putBack(list);
            }
            for (View list : found) moved |= pad(list, bar, pillTop);
            found.clear();
        } else if (!lists.isEmpty()) {
            for (View list : new ArrayList<>(lists.keySet())) moved |= pad(list, bar, pillTop);
        }
        return moved;
    }

    /** Gives every footer and list its own margin and padding back. True when one changed. */
    boolean release() {
        boolean moved = false;
        if (footers.isEmpty() && lists.isEmpty() && footersFound.isEmpty()) return false;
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
        if (!lists.isEmpty()) {
            for (View list : new ArrayList<>(lists.keySet())) moved |= putBack(list);
        }
        footersAt = Long.MIN_VALUE / 2;
        listsAt = Long.MIN_VALUE / 2;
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

    /** Looks for lists in [view] that run on behind the pill, at most {@link #MAX_VIEWS} views in. */
    private void look(View view, View holder) {
        if (walked++ >= MAX_VIEWS || view.getVisibility() != View.VISIBLE || !(view instanceof ViewGroup)) return;
        int id = view.getId();
        // Reels, a story and a chat keep their own room under the pill, or have the bar step aside.
        if (id != View.NO_ID && (id == ownRoom[0] || id == ownRoom[1] || id == ownRoom[2])) return;
        ViewGroup group = (ViewGroup) view;
        if (isList(group) && !pages(group) && group.getHeight() * 2 >= holder.getHeight()
                && group.getWidth() * 2 >= holder.getWidth()) {
            found.add(group);
            return;
        }
        for (int i = 0; i < group.getChildCount(); i++) look(group.getChildAt(i), holder);
    }

    /**
     * Gives [list] room at its bottom for what of it runs on behind the pill, and lets its rows draw into that
     * room. Padding that isn't the one given is Instagram's own, with the room on top.
     */
    private boolean pad(View list, View bar, int pillTop) {
        if (!list.isAttachedToWindow() || list.getVisibility() != View.VISIBLE) return putBack(list);
        int[] held = lists.get(list);
        int own = held != null && list.getPaddingBottom() == held[1] ? held[0] : list.getPaddingBottom();
        list.getLocationInWindow(at);
        int room = Math.max(0, Math.min(at[1] + list.getHeight() - pillTop, bar.getHeight()));
        if (room == 0) return putBack(list);
        ViewGroup group = (ViewGroup) list;
        int wanted = own + room;
        if (held == null) {
            held = new int[] {own, wanted, group.getClipToPadding() ? 1 : 0, list.getPaddingTop()};
            lists.put(list, held);
        }
        held[0] = own;
        held[1] = wanted;
        // Drawn into the room, so the rows still pass behind the glass and only the last one stops above it.
        if (group.getClipToPadding()) group.setClipToPadding(false);
        if (list.getPaddingBottom() == wanted) return false;
        list.setPadding(list.getPaddingLeft(), list.getPaddingTop(), list.getPaddingRight(), wanted);
        HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_LIST_PADDED);
        return true;
    }

    /**
     * Gives [list] its own padding back, and its clipping when it clipped before and its top padding is as it
     * was: a list a header's glass reaches into changed its top and clipping for that, and keeps them.
     */
    private boolean putBack(View list) {
        int[] held = lists.remove(list);
        if (held == null) return false;
        ViewGroup group = (ViewGroup) list;
        if (held[2] == 1 && list.getPaddingTop() == held[3] && !group.getClipToPadding()) group.setClipToPadding(true);
        if (list.getPaddingBottom() != held[1]) return false;
        list.setPadding(list.getPaddingLeft(), list.getPaddingTop(), list.getPaddingRight(), held[0]);
        return true;
    }

    /** Whether [view] is a list: a RecyclerView by any name Instagram gives its own, or a ListView or GridView. */
    static boolean isList(View view) {
        if (view instanceof AbsListView) return true;
        for (Class<?> type = view.getClass(); type != null; type = type.getSuperclass()) {
            if ("RecyclerView".equals(type.getSimpleName())) return true;
        }
        return false;
    }

    /**
     * Whether [list] pages whole screens the way a pager does, with a child that fills it: room at its foot
     * would shrink each page. Its pages are looked into for lists of their own.
     */
    static boolean pages(ViewGroup list) {
        int high = list.getHeight() - list.getPaddingTop() - list.getPaddingBottom();
        int wide = list.getWidth() - list.getPaddingLeft() - list.getPaddingRight();
        if (high <= 0 || wide <= 0) return false;
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (child.getHeight() >= high && child.getWidth() >= wide) return true;
        }
        return false;
    }
}
