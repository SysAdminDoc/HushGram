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
 *
 * <p>Home's feed is left as it is (#1057): it never ends, so it needs no room for a last row, and each change to
 * its padding lays out the posts on screen again. A list is told from a pager by its height without the
 * room given, so a list holding one tall row, as the feed does with a tall reel, isn't padded and put back by
 * turns. The [TAB BAR] report names each list given room and how often ({@link #report}).
 *
 * <p>The stack of Instants in the corner of Messages, and the round button Instagram may show there, sat under
 * the pill too, where Instagram keeps them above its own bar (#1274). They stop above the pill now with the gap
 * Instagram gave them over its bar, and get their own margin back once the pill doesn't show. Where Instagram's own
 * bar floats, as some accounts have it, their margin already keeps them over it and over the pill as drawn, so they're
 * left there: the room on top had the stack stand that far over the pill again.
 */
final class PillRoom {
    static final String COUNT_FOOTER_LIFTED = "Selection bar kept above the pill";
    static final String COUNT_FLOATER_LIFTED = "Instants stack or Messages button kept above the pill";
    static final String COUNT_LIST_PADDED = "List given room under the pill";
    /** Home's list, by the name it keeps in Instagram, which is left without room (#1057). */
    static final String HOME_FEED = "MainFeedRecyclerView";
    /** How many lists the [TAB BAR] report names, the last given room. */
    static final int REPORTED_LISTS = 4;
    /**
     * Instagram's bars at the foot of Messages while chats are picked: their actions (More, Reply and Delete), and
     * the box that replies to them all. 457 inflates both from stubs as views.
     */
    static final String[] FOOTERS = {"direct_inbox_multi_select_footer", "direct_inbox_bulk_reply_footer"};
    /**
     * The stack of Instants in the corner of Messages (#1274). 460 inflates it from
     * direct_inbox_quick_snap_with_peek_container_stub into the inbox and finds this view in it.
     */
    static final String INSTANTS_STACK = "direct_quick_snap_consumption_preview";
    /** The round button Messages may show at its foot, which 460 inflates from rolls_fab_stub. */
    static final String MESSAGES_BUTTON = "rolls_fab";
    /** What stands in Messages' foot with a gap of its own above Instagram's bar, kept above the pill with that gap. */
    static final String[] FLOATERS = {INSTANTS_STACK, MESSAGES_BUTTON};
    /** How many parents up from a floater the part of it standing in its screen is looked for. */
    static final int FLOATER_DEPTH = 3;
    /** How often the footers are looked for, and the lists behind the pill. Between looks the ones found are kept. */
    static final long FOOTER_LOOK_MS = 250;
    static final long LIST_LOOK_MS = 500;
    /** How many views one look for the lists walks at most, so a deep screen never costs a long frame. */
    static final int MAX_VIEWS = 4000;

    /** Each footer and floater given room, with Instagram's own bottom margin and the margin it was given. */
    private final WeakHashMap<View, int[]> footers = new WeakHashMap<>();
    /** Each floater at its screen's foot whose own margin already keeps it over the pill as drawn, with that margin. */
    private final WeakHashMap<View, Integer> clearing = new WeakHashMap<>();
    private final ArrayList<WeakReference<View>> floatersFound = new ArrayList<>();
    /** The part of the stack of Instants the last look found standing in its screen, for the [TAB BAR] report. */
    private WeakReference<View> stackFound = new WeakReference<>(null);
    /** Whether a look has found the stack of Instants at all, standing in its screen or not. */
    private boolean stackSeen;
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
     * The lists given room since Instagram started, by class and id, oldest first, each with how many times
     * its padding was set, the room it last got and its own padding then, for the [TAB BAR] report (#1057).
     */
    private final java.util.LinkedHashMap<String, int[]> given = new java.util.LinkedHashMap<>();
    /** Whether a look met Home's feed behind the pill and left it as it is. */
    private boolean feedLeft;

    /**
     * Keeps the room under [bar] for this frame, or puts everything back when it isn't a floating pill on the
     * screen. [pillInBar] is how far down the bar the pill is drawn from its top, past the room Instagram's newer bar
     * keeps above its tabs. True when a margin or padding changed, so the frame waits for the layout that follows.
     */
    boolean keep(View bar, boolean floating, int pillInBar, long now) {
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
            floatersFound.clear();
            for (String name : FLOATERS) {
                int id = GlassTabBar.id(bar.getContext(), name);
                View found = id == 0 ? null : holder.findViewById(id);
                View standing = found == null ? null : standing(found, holder);
                if (standing != null) floatersFound.add(new WeakReference<>(standing));
                if (INSTANTS_STACK.equals(name) && found != null) {
                    stackSeen = true;
                    stackFound = new WeakReference<>(standing);
                }
            }
        }
        for (WeakReference<View> ref : footersFound) {
            View footer = ref.get();
            if (footer != null) moved |= lift(footer, bar, pillTop, pillInBar, false);
        }
        for (WeakReference<View> ref : floatersFound) {
            View floater = ref.get();
            if (floater != null) moved |= lift(floater, bar, pillTop, pillInBar, true);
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
        if (footers.isEmpty() && lists.isEmpty() && footersFound.isEmpty() && floatersFound.isEmpty()) return false;
        for (Map.Entry<View, int[]> held : new ArrayList<>(footers.entrySet())) {
            View footer = held.getKey();
            if (footer != null && footer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) footer.getLayoutParams();
                if (params.bottomMargin == held.getValue()[1] && held.getValue()[1] != held.getValue()[0]) {
                    params.bottomMargin = held.getValue()[0];
                    footer.setLayoutParams(params);
                    moved = true;
                }
            }
        }
        footers.clear();
        clearing.clear();
        footersFound.clear();
        floatersFound.clear();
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
     * left where it is, and a margin that isn't the one given is Instagram's own, with the room on top. With
     * [ownGap], as for the stack of Instants, it keeps its own margin above the pill, as it does above
     * Instagram's bar, and a footer's foot goes right to the pill's top. One with [ownGap] whose own margin
     * already keeps its foot at or over the pill as drawn, [pillInBar] down the bar, is left where it is: that
     * margin is Instagram's room over a floating bar of its own, and the room on top stood it that far over the
     * pill again (#1274). A footer's own margin already counts against the room it gets.
     */
    private boolean lift(View footer, View bar, int pillTop, int pillInBar, boolean ownGap) {
        if (!(footer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) || !(footer.getParent() instanceof View)
                || !footer.isShown() || footer.isLayoutRequested()) {
            return false;
        }
        View parent = (View) footer.getParent();
        if (parent.isLayoutRequested()) return false;
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) footer.getLayoutParams();
        int[] held = footers.get(footer);
        int own = held != null && params.bottomMargin == held[1] ? held[0] : params.bottomMargin;
        int floor = parent.getHeight() - parent.getPaddingBottom();
        if (footer.getBottom() + params.bottomMargin != floor) {
            clearing.remove(footer);
            return false;
        }
        parent.getLocationInWindow(at);
        boolean clear = ownGap && at[1] + floor - own <= pillTop + pillInBar;
        if (clear) {
            clearing.put(footer, own);
        } else {
            clearing.remove(footer);
        }
        int room = clear ? 0 : Math.max(0, Math.min(at[1] + floor - (ownGap ? 0 : own) - pillTop, bar.getHeight()));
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
        HookStatus.counted(FamilyNames.GLASS_TAB_BAR, ownGap ? COUNT_FLOATER_LIFTED : COUNT_FOOTER_LIFTED);
        return true;
    }

    /**
     * The part of [found] that stands in its screen, which is what gets lifted: [found] itself, or the nearest of its
     * parents, at most {@link #FLOATER_DEPTH} up, whose own parent is at least half as tall as [holder], as a screen
     * is. The stack of Instants stands in the inbox in the box Instagram inflates it into, or in that box when the box
     * fills the inbox. Null when none does, or the way there meets a view that tall, so a screen is never lifted.
     */
    static View standing(View found, View holder) {
        View view = found;
        for (int depth = 0; depth <= FLOATER_DEPTH; depth++) {
            if (view.getHeight() * 2 >= holder.getHeight() || !(view.getParent() instanceof ViewGroup)
                    || view.getParent() == holder) {
                return null;
            }
            ViewGroup parent = (ViewGroup) view.getParent();
            if (parent.getHeight() * 2 >= holder.getHeight()) return view;
            view = parent;
        }
        return null;
    }

    /** Looks for lists in [view] that run on behind the pill, at most {@link #MAX_VIEWS} views in. */
    private void look(View view, View holder) {
        if (walked++ >= MAX_VIEWS || view.getVisibility() != View.VISIBLE || !(view instanceof ViewGroup)) return;
        int id = view.getId();
        // Reels, a story and a chat keep their own room under the pill, or have the bar step aside.
        if (id != View.NO_ID && (id == ownRoom[0] || id == ownRoom[1] || id == ownRoom[2])) return;
        ViewGroup group = (ViewGroup) view;
        if (isList(group)) {
            if (named(group, HOME_FEED)) {
                feedLeft = true;
                return;
            }
            boolean big = group.getHeight() * 2 >= holder.getHeight() && group.getWidth() * 2 >= holder.getWidth();
            if (big && !pages(group, ownBottom(group))) {
                found.add(group);
                return;
            }
            if (big && holdsOneStillRow(group)) {
                int before = found.size();
                look(group.getChildAt(0), holder);
                // A row with no list of its own is the list's whole content, as an empty profile's grid is its
                // Create your first post, so the list gets the room as any list does.
                if (found.size() == before) found.add(group);
                return;
            }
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
        int own = ownBottom(list);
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
        note(list, own, room);
        return true;
    }

    /**
     * Whether [list] holds one row that fills it and scrolls neither way: not a pager, which scrolls across its
     * pages, nor a feed showing one tall row, which scrolls on. One given room already stays one, since its row
     * may reach into the room and scroll that far.
     */
    private boolean holdsOneStillRow(ViewGroup list) {
        if (list.getChildCount() != 1) return false;
        if (lists.containsKey(list)) return true;
        return !list.canScrollVertically(1) && !list.canScrollVertically(-1)
                && !list.canScrollHorizontally(1) && !list.canScrollHorizontally(-1);
    }

    /** [list]'s own bottom padding: what it has, less the room given while that's still what it has. */
    private int ownBottom(View list) {
        int[] held = lists.get(list);
        return held != null && list.getPaddingBottom() == held[1] ? held[0] : list.getPaddingBottom();
    }

    /** Notes that [list] was given [room] over its [own] padding, for the [TAB BAR] report. */
    private void note(View list, int own, int room) {
        String type = list.getClass().getSimpleName();
        String name = (type.isEmpty() ? list.getClass().getName() : type);
        String id = GlassTabBar.idName(list);
        if (id != null) name += " id " + id;
        int[] seen = given.remove(name);
        if (seen == null) seen = new int[3];
        seen[0]++;
        seen[1] = room;
        seen[2] = own;
        given.put(name, seen);
        while (given.size() > REPORTED_LISTS) given.remove(given.keySet().iterator().next());
    }

    /**
     * This pill's lines in the [TAB BAR] report (#1057): each list given room, with the room it last got over its
     * own padding and how many times its padding was set, which climbs on a list padded and put back by turns, and
     * whether Home's feed was met and left as it is.
     */
    void report(java.util.List<String> lines) {
        if (given.isEmpty()) lines.add("lists given room under the pill: none");
        for (Map.Entry<String, int[]> each : given.entrySet()) {
            int[] seen = each.getValue();
            lines.add("list given room under the pill: " + each.getKey() + ", " + seen[1] + " px over its own "
                    + seen[2] + " px, given it " + seen[0] + (seen[0] == 1 ? " time" : " times"));
        }
        if (feedLeft) lines.add("Home's feed behind the pill: left as it is");
        if (stackSeen) {
            // Where the stack of Instants went, so a report of it under the pill says why (#1274).
            View stack = stackFound.get();
            int[] held = stack == null ? null : footers.get(stack);
            Integer clear = stack == null ? null : clearing.get(stack);
            if (stack == null) {
                lines.add("Instants stack: nothing of it stands in its screen");
            } else if (held == null || held[1] == held[0]) {
                lines.add("Instants stack: " + stack.getClass().getSimpleName() + " left where it is"
                        + (clear == null ? "" : ", its own " + clear + " px margin keeps it over the pill"));
            } else {
                lines.add("Instants stack: " + stack.getClass().getSimpleName() + " raised " + (held[1] - held[0])
                        + " px over its own " + held[0] + " px margin");
            }
        }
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
        return view instanceof AbsListView || named(view, "RecyclerView");
    }

    /** Whether [view]'s class, or one it extends, is named [name]. */
    static boolean named(View view, String name) {
        for (Class<?> type = view.getClass(); type != null; type = type.getSuperclass()) {
            if (name.equals(type.getSimpleName())) return true;
        }
        return false;
    }

    /**
     * Whether [list] pages whole screens the way a pager does, with a child that fills it: room at its foot
     * would shrink each page. Its pages are looked into for lists of their own. It's judged with [ownBottom], the
     * list's own bottom padding, so the room given doesn't make a list with one tall row look like a pager
     * (#1057).
     */
    static boolean pages(ViewGroup list, int ownBottom) {
        int high = list.getHeight() - list.getPaddingTop() - ownBottom;
        int wide = list.getWidth() - list.getPaddingLeft() - list.getPaddingRight();
        if (high <= 0 || wide <= 0) return false;
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (child.getHeight() >= high && child.getWidth() >= wide) return true;
        }
        return false;
    }
}
