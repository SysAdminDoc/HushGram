/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Helper for Order of loaded posts on profiles, a part of the "Sort reels on profiles" patch (#1096).
 *
 * <p>A profile's posts grid clears and rebuilds every row from one read of the posts it has loaded, and
 * its Reels tab builds its rows from one list of the reels it has loaded. The patch hands each of those
 * lists to {@link #posts} or {@link #reels} right after the read, and the grid builds its rows from what
 * comes back: Instagram's own list, or a copy in the order picked. Instagram's list itself isn't changed.
 * Only what has loaded is put in order. Nothing more is asked for, so scrolling down loads the next page
 * as before, and the order takes it in when the grid rebuilds. Pinned posts stay first, and a post whose
 * number can't be read keeps its place among the others like it, at the end.
 *
 * <p>The Reels tab's grid class serves other screens too, so its list is only ordered when the grid was
 * made for a profile's Reels tab, which it keeps by name. {@link #reelsRebuilding} hands over the grid
 * first thing in the build, and {@link #reels} asks about it. The posts grid's class is only the posts
 * tab's. Both run on the main thread.
 *
 * <p>Most viewed on the Reels tab's own sort arrow asks Instagram's server for the reels by views, and
 * the server's ranking can put a newer reel with more views below older ones (#1263). So while Sort
 * reels on profiles is on and the tab is sorted by Most viewed, the reels it has loaded show by their
 * own view count, most first. The patch hands the tab's grid and the sort picked to
 * {@link #reelsSorted} each time the tab switches its sort. A reel that hasn't loaded can't be ranked.
 * The order picked under Sort reels on profiles, when it isn't Instagram's, still comes first.
 *
 * <p>A reel tapped on that tab opens Instagram's full screen viewer, which starts from the reels the
 * grid's store holds for the tab, in the server's order, then asks for more without the sort and
 * writes each page it gets back into that store. So the reels after the loaded ones came in Latest
 * order, and the grid, which draws from the store, lost its own (#1263). So while the grid shows its
 * reels by views, the viewer starts from the same order ({@link #viewerReels}), its fetcher asks for
 * no more ({@link #mayViewerPage}) and nothing it gets is written into the grid's store
 * ({@link #mayGridSync}): the swipes end at the last reel loaded, and scrolling the grid loads more.
 * The patch hands {@link #reelsSorted} the tab too, which tells the viewer by the key of the grid it
 * shows.
 *
 * <p>Opened on the first reel, the viewer also drops every reel after it when a later one counts as
 * seen, then writes what's left over the grid's store, as it does again as it closes, and with more
 * to come on the server it puts a loading reel after the last one, which only a page takes away. So
 * the viewer held one reel and a loading screen, and the grid kept that one reel. Now the viewer keeps
 * every loaded reel past that drop ({@link #viewerKept}), its list ends at the last one
 * ({@link #viewerMore}), and nothing writes a whole list over that grid's store
 * ({@link #mayGridWrite}).
 *
 * <p>With the choice on Instagram's order, HushGram paused, the settings not read yet or anything
 * thrown, the list is Instagram's own.
 */
public final class LoadedPosts {
    /** The steps a failure is reported under. */
    static final String ORDER = "order loaded posts";
    static final String REELS_GRID = "read the Reels grid";
    static final String SORT = "read the Reels tab's sort";
    static final String VIEWER = "keep the full screen reels in order";

    /** Counted for each grid put in another order. */
    static final String ORDERED = "put loaded posts in another order";

    /** Counted for each Reels grid sorted by Most viewed whose loaded reels were put in order of views. */
    static final String BY_VIEWS = "put loaded reels in order of views";

    /** Counted when the full screen viewer from a Most viewed tab starts from its reels in order of views. */
    static final String VIEWER_BY_VIEWS = "put full screen reels in order of views";

    /** Counted when that viewer is kept from asking for more reels. */
    static final String VIEWER_HELD = "kept full screen reels to the loaded ones";

    /** Counted when a page the full screen viewer got, or a whole list, is kept out of a Most viewed tab's grid. */
    static final String GRID_KEPT = "kept a Most viewed grid's loaded reels";

    /** Counted when that viewer keeps the loaded reels Instagram drops as seen. */
    static final String VIEWER_KEPT = "kept every loaded reel in full screen";

    /** Counted when that viewer's list ends at its last loaded reel, with no loading reel after it. */
    static final String VIEWER_ENDED = "ended full screen reels at the last loaded one";

    /** The name of the Reels tab's sort that asks for the most viewed reels, kept in Instagram's builds. */
    static final String MOST_VIEWS = "SORT_BY_MOST_VIEWS";

    /** What a profile's Reels tab tells its grid it is, kept in one of the grid's text fields. */
    static final String REELS_TAB = "profile_tab_clips";

    /** Instagram's reads, each one native call the patch writes. A test swaps them. */
    interface Reads {
        Object postMedia(Object item);
        Object reelMedia(Object item);
        Long takenAt(Object media);
        Integer likes(Object media);
        Integer comments(Object media);
        /** Who pinned the post to the top of their posts grid. */
        List<?> gridPins(Object media);
        /** Who pinned the reel to the top of their Reels tab. */
        List<?> reelPins(Object media);
    }

    static final Reads NATIVE = new Reads() {
        public Object postMedia(Object item) { return LoadedPosts.postMedia(item); }
        public Object reelMedia(Object item) { return LoadedPosts.reelMedia(item); }
        public Long takenAt(Object media) { return LoadedPosts.takenAt(media); }
        public Integer likes(Object media) { return LoadedPosts.likeCount(media); }
        public Integer comments(Object media) { return LoadedPosts.commentCount(media); }
        public List<?> gridPins(Object media) { return LoadedPosts.gridPins(media); }
        public List<?> reelPins(Object media) { return LoadedPosts.reelPins(media); }
    };

    static volatile Reads reads = NATIVE;

    /** A reel's view counts, each one native call the patch writes. A test swaps them. */
    interface Views {
        Integer plays(Object media);
        Integer igPlays(Object media);
        Integer views(Object media);
    }

    static final Views NATIVE_VIEWS = new Views() {
        public Integer plays(Object media) { return LoadedPosts.playCount(media); }
        public Integer igPlays(Object media) { return LoadedPosts.igPlayCount(media); }
        public Integer views(Object media) { return LoadedPosts.viewCount(media); }
    };

    static volatile Views views = NATIVE_VIEWS;

    /**
     * The key of the grid a Reels tab shows, the post of a reel the full screen viewer starts from and
     * the fetcher that viewer pages with, each one native call the patch writes. A test swaps them.
     */
    interface Tabs {
        String gridKey(Object tab);
        Object clipMedia(Object clip);
        Object viewerPager(Object viewer);
    }

    static final Tabs NATIVE_TABS = new Tabs() {
        public String gridKey(Object tab) { return LoadedPosts.tabGridKey(tab); }
        public Object clipMedia(Object clip) { return LoadedPosts.clipMedia(clip); }
        public Object viewerPager(Object viewer) { return LoadedPosts.viewerPager(viewer); }
    };

    static volatile Tabs tabs = NATIVE_TABS;

    /** The order picked now. A test swaps it. */
    static volatile Supplier<LoadedOrder> choice = LoadedPosts::chosen;

    /** Whether Sort reels on profiles is on now. A test swaps it. */
    static volatile BooleanSupplier sortOn = LoadedPosts::sortSwitchedOn;

    /** The posts grid and the Reels grid building their rows now, handed over first thing in each build. */
    private static volatile WeakReference<Object> postsBuilding = new WeakReference<>(null);
    private static volatile WeakReference<Object> reelsBuilding = new WeakReference<>(null);

    /** The Reels grids whose tab is sorted by Most viewed now, and those tabs, held weakly. */
    private static final Set<Object> MOST_VIEWED = weakSet();
    private static final Set<Object> MOST_VIEWED_TABS = weakSet();

    /** The fetchers of the full screen viewers started from a Most viewed tab's reels, kept to those, held weakly. */
    private static final Set<Object> HELD_PAGERS = weakSet();

    /**
     * For each viewer started from a Most viewed tab's reels, held weakly: the list it started from and
     * the copy {@link #viewerKept} handed back, which its list is filled from.
     */
    private static final Map<Object, List<?>[]> STARTS = Collections.synchronizedMap(new WeakHashMap<>());

    /** Each Reels grid class's own text fields, read for {@link #REELS_TAB}. */
    private static final Map<Class<?>, List<Field>> TEXT_FIELDS = new ConcurrentHashMap<>();

    private LoadedPosts() {
    }

    /** Injected first thing in the posts grid's rebuild, with the grid. Never throws. */
    public static void postsRebuilding(Object grid) {
        postsBuilding = new WeakReference<>(grid);
        try {
            LoadedSearch.seen(grid, true);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, LoadedSearch.FILTER, failure);
        }
    }

    /** Injected first thing in the Reels grid's build of its rows, with the grid. Never throws. */
    public static void reelsRebuilding(Object grid) {
        reelsBuilding = new WeakReference<>(grid);
        try {
            LoadedSearch.seen(grid, false);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, LoadedSearch.FILTER, failure);
        }
    }

    /**
     * Injected first thing where a profile's Reels tab switches its sort, as it comes up and when a sort
     * is picked from its arrow, with the tab's grid, the tab and the sort: an enum named
     * {@link #MOST_VIEWS} for Most viewed. Never throws.
     */
    public static void reelsSorted(Object grid, Object tab, Object sort) {
        try {
            boolean most = sort instanceof Enum && MOST_VIEWS.equals(((Enum<?>) sort).name());
            keep(MOST_VIEWED, grid, most);
            keep(MOST_VIEWED_TABS, tab, most);
            Logger.printDebug(() -> "Sort reels: Reels tab sorted by " + (sort instanceof Enum ? ((Enum<?>) sort).name() : sort)
                    + ", its grid key was " + tabs.gridKey(tab));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, SORT, failure);
        }
    }

    /** A set holding its items weakly, safe from any thread. */
    private static Set<Object> weakSet() {
        return Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    }

    /** Puts [item] in [set], or takes it out, unless it's null. */
    private static void keep(Set<Object> set, Object item, boolean in) {
        if (item == null) return;
        if (in) set.add(item);
        else set.remove(item);
    }

    /** Whether [grid]'s tab was last sorted by Most viewed. */
    static boolean mostViewed(Object grid) {
        return grid != null && MOST_VIEWED.contains(grid);
    }

    /** Whether [key] is the key of the grid a tab sorted by Most viewed shows now. */
    static boolean mostViewedKey(String key) {
        Tabs with = tabs;
        synchronized (MOST_VIEWED_TABS) {
            for (Object tab : MOST_VIEWED_TABS) {
                if (tab != null && key.equals(with.gridKey(tab))) return true;
            }
        }
        return false;
    }

    /** Whether Sort reels on profiles is on with Instagram's order picked, and [key] is a Most viewed tab's grid. */
    private static boolean mostViewedNow(String key) {
        LoadedOrder order = choice.get();
        return (order == null || order == LoadedOrder.INSTAGRAM) && key != null && sortOn.getAsBoolean()
                && mostViewedKey(key);
    }

    /**
     * Injected where Instagram's full screen viewer takes the reels a grid's store holds to start from,
     * with the viewer, the grid's key and those reels. When the grid is a profile Reels tab's sorted by
     * Most viewed, while Sort reels on profiles is on and Instagram's order is picked, answers them in
     * order of views, as the grid shows them, in a copy of its own, and keeps the viewer's fetcher from
     * asking for more. Else answers [items] as they are, and the viewer asks as Instagram has it. Never
     * throws.
     */
    public static List<?> viewerReels(Object viewer, String key, List<?> items) {
        try {
            boolean viewed = mostViewedNow(key);
            Object pager = viewer == null ? null : tabs.viewerPager(viewer);
            keep(HELD_PAGERS, pager, viewed);
            if (viewer != null) STARTS.remove(viewer);
            if (!viewed) {
                if (key != null && !MOST_VIEWED_TABS.isEmpty()) {
                    Logger.printDebug(() -> "Sort reels: full screen reels from grid " + key
                            + " keep Instagram's order, it isn't a Most viewed tab's grid now");
                }
                return items;
            }
            int count = items == null ? 0 : items.size();
            Logger.printDebug(() -> "Sort reels: full screen reels from a Most viewed tab start from its "
                    + count + " loaded reels in order of views, " + (pager == null
                    ? "found no fetcher to keep from paging" : "their next pages are skipped"));
            if (items == null) return null;
            List<?> ordered = byViews(items, tabs::clipMedia, views);
            if (ordered != items) HookStatus.counted(FamilyNames.PROFILE_REEL_SORT, VIEWER_BY_VIEWS);
            // Never the store's own list: the viewer writes what it starts from over the store.
            List<?> start = ordered == items ? new ArrayList<>(items) : ordered;
            if (viewer != null) STARTS.put(viewer, new List<?>[] {start, null});
            return start;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, VIEWER, failure);
            return items;
        }
    }

    /**
     * Injected where Instagram's full screen viewer has dropped the reels after the one tapped that
     * count as seen, as it does when the tapped one is the first, with the viewer and the reels left.
     * For a viewer {@link #viewerReels} started from a Most viewed tab's reels, while Sort reels on
     * profiles is on, answers a copy of every reel it started from, in the grid's order, which the
     * viewer then shows. Else answers [kept] as it is. Never throws.
     */
    public static List<?> viewerKept(Object viewer, List<?> kept) {
        try {
            List<?>[] start = viewer == null ? null : STARTS.get(viewer);
            if (start == null || start[0] == null || !sortOn.getAsBoolean()) return kept;
            List<?> all = new ArrayList<>(start[0]);
            start[1] = all;
            int dropped = all.size() - (kept == null ? 0 : kept.size());
            if (dropped > 0) {
                HookStatus.counted(FamilyNames.PROFILE_REEL_SORT, VIEWER_KEPT);
                Logger.printDebug(() -> "Sort reels: kept all " + all.size() + " loaded reels in full screen, Instagram dropped "
                        + dropped + " after the one tapped as seen");
            }
            return all;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, VIEWER, failure);
            return kept;
        }
    }

    /**
     * Injected first thing where the full screen viewer's list takes reels to show, with the reels and
     * whether more are to come, which puts a loading reel after the last one. Answers 0 to end the list
     * at its last reel when the reels are the ones a viewer started from a Most viewed tab's reels
     * shows, while Sort reels on profiles is on: that viewer's fetcher asks for no more, so nothing
     * would take the loading reel away. Else 1, leaving the flag as it is. Never throws.
     */
    public static int viewerMore(List<?> items, int more) {
        try {
            if (more == 0 || items == null || !sortOn.getAsBoolean() || !started(items)) return 1;
            HookStatus.counted(FamilyNames.PROFILE_REEL_SORT, VIEWER_ENDED);
            Logger.printDebug(() -> "Sort reels: full screen reels end at the last of their " + items.size()
                    + " loaded reels, with no loading reel after it");
            return 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, VIEWER, failure);
            return 1;
        }
    }

    /** Whether [items] is the very list a viewer started from a Most viewed tab's reels shows. */
    private static boolean started(List<?> items) {
        synchronized (STARTS) {
            for (List<?>[] start : STARTS.values()) {
                if (start != null && (start[0] == items || start[1] == items)) return true;
            }
        }
        return false;
    }

    /**
     * Injected first thing where a grid's store writes a whole list over the one it holds for a grid,
     * with the grid's key and the list, as the full screen viewer does when it starts and as it closes.
     * Answers 0 to leave the store as it is while that grid is a Most viewed tab's, Sort reels on
     * profiles is on and Instagram's order is picked, so the grid keeps every reel it loaded. Else 1.
     * Never throws.
     */
    public static int mayGridWrite(String key, List<?> items) {
        try {
            if (!mostViewedNow(key)) return 1;
            HookStatus.counted(FamilyNames.PROFILE_REEL_SORT, GRID_KEPT);
            int count = items == null ? 0 : items.size();
            Logger.printDebug(() -> "Sort reels: kept the Most viewed grid " + key + "'s loaded reels, skipped writing "
                    + count + " reels over them");
            return 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, VIEWER, failure);
            return 1;
        }
    }

    /**
     * Injected first thing where a fetcher of reels fetches a page, with the fetcher. Answers 0 to skip
     * it for the fetcher of a viewer {@link #viewerReels} kept to a Most viewed tab's reels while Sort
     * reels on profiles is still on, else 1. Never throws.
     */
    public static int mayViewerPage(Object pager) {
        try {
            if (pager == null || !HELD_PAGERS.contains(pager) || !sortOn.getAsBoolean()) return 1;
            HookStatus.counted(FamilyNames.PROFILE_REEL_SORT, VIEWER_HELD);
            Logger.printDebug(() -> "Sort reels: skipped the full screen reels' next page, swiping stops at the last loaded reel");
            return 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, VIEWER, failure);
            return 1;
        }
    }

    /**
     * Injected first thing where the full screen viewer writes a page it got into the store of the grid
     * it opened from, with the grid's key. Answers 0 to leave the store as it is while that grid is a
     * Most viewed tab's, Sort reels on profiles is on and Instagram's order is picked, so the grid keeps
     * the reels it loaded in its own order. Else 1. Never throws.
     */
    public static int mayGridSync(String key) {
        try {
            if (!mostViewedNow(key)) return 1;
            HookStatus.counted(FamilyNames.PROFILE_REEL_SORT, GRID_KEPT);
            Logger.printDebug(() -> "Sort reels: kept a page of the full screen reels out of the Most viewed grid " + key);
            return 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, VIEWER, failure);
            return 1;
        }
    }

    /**
     * Injected right after the posts grid reads the posts it has loaded. Answers the list the grid
     * builds its rows from: [items] as Instagram has them, or a copy in the order picked, holding only
     * the posts that match while its profile has a search on (#1095). Never throws.
     */
    public static List<?> posts(List<?> items) {
        Object grid = postsBuilding.get();
        postsBuilding = new WeakReference<>(null);
        try {
            HookStatus.invoked(FamilyNames.PROFILE_REEL_SORT);
            Reads with = reads;
            List<?> ordered = ordered(items, choice.get(), with::postMedia, with::gridPins, with);
            if (ordered != items) HookStatus.counted(FamilyNames.PROFILE_REEL_SORT, ORDERED);
            return LoadedSearch.filter(grid, ordered, with::postMedia, true);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, ORDER, failure);
            return items;
        }
    }

    /**
     * Injected right after the Reels grid reads the reels it has loaded, before it builds its rows.
     * Answers [items] as they are unless the grid is a profile's Reels tab, else a copy in the order
     * picked, holding only the reels that match while its profile has a search on (#1095). With
     * Instagram's order picked and the tab sorted by Most viewed while Sort reels on profiles is on, the
     * copy is in order of views (#1263). A Saved Reels screen's grid shows only the reels that match while
     * its collection has a search on (#1098). Never throws.
     */
    public static List<?> reels(List<?> items) {
        Object grid = reelsBuilding.get();
        reelsBuilding = new WeakReference<>(null);
        try {
            HookStatus.invoked(FamilyNames.PROFILE_REEL_SORT);
            if (SavedSearch.on() && !profileReels(grid)) return SavedSearch.reels(grid, items, reads::reelMedia);
            LoadedOrder order = choice.get();
            boolean ordering = order != null && order != LoadedOrder.INSTAGRAM;
            boolean viewed = !ordering && mostViewed(grid) && sortOn.getAsBoolean();
            if (!ordering && !viewed && !LoadedSearch.active() || !profileReels(grid)) return items;
            Reads with = reads;
            List<?> ordered = ordering ? ordered(items, order, with::reelMedia, with::reelPins, with)
                    : viewed ? byViews(items, with::reelMedia, views) : items;
            if (ordered != items) HookStatus.counted(FamilyNames.PROFILE_REEL_SORT, ordering ? ORDERED : BY_VIEWS);
            return LoadedSearch.filter(grid, ordered, with::reelMedia, false);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, ORDER, failure);
            return items;
        }
    }

    /** A step of the order: an item's post, or a post's pins. */
    interface Read {
        Object of(Object item);
    }

    /**
     * [items] in [order], as a new list, or [items] itself for Instagram's order or a list too short to
     * change. The leading posts pinned by someone ([pins]) stay first as Instagram has them. The rest go
     * by the number [order] reads off each one's post ([post]), steady, so two with the same number keep
     * Instagram's order. Those whose post or number can't be read come last, in Instagram's order.
     */
    static List<?> ordered(List<?> items, LoadedOrder order, Read post, Read pins, Reads with) {
        if (items == null || order == null || order == LoadedOrder.INSTAGRAM || items.size() < 2) return items;
        return sorted(items, post, pins, media -> key(order, media, with));
    }

    /**
     * [items] by each reel's view count, most first, as a new list, or [items] itself for a list too short
     * to change (#1263). A reel's count is its play count, else its Instagram play count, else its view
     * count, as the view counts on reels read it. Pinned reels get no place of their own: Most viewed
     * ranks them with the rest. Two with the same count keep Instagram's order, and those whose count
     * can't be read come last in Instagram's order.
     */
    static List<?> byViews(List<?> items, Read post, Views with) {
        if (items == null || items.size() < 2) return items;
        return sorted(items, post, media -> null, media -> {
            Integer count = with.plays(media);
            if (count == null) count = with.igPlays(media);
            if (count == null) count = with.views(media);
            return count == null ? null : -(long) count;
        });
    }

    /** The number a post is put in order by, smallest first, or null when it can't be read. */
    interface Key {
        Long of(Object media);
    }

    /** [items] with the leading pinned ones first, then the rest by [key], steady, then those without one. */
    private static List<?> sorted(List<?> items, Read post, Read pins, Key key) {
        int size = items.size();
        int pinned = 0;
        while (pinned < size) {
            Object media = post.of(items.get(pinned));
            Object who = media == null ? null : pins.of(media);
            if (!(who instanceof List) || ((List<?>) who).isEmpty()) break;
            pinned++;
        }
        List<Object> known = new ArrayList<>(size);
        List<Long> keys = new ArrayList<>(size);
        List<Object> unknown = new ArrayList<>();
        for (int at = pinned; at < size; at++) {
            Object item = items.get(at);
            Object media = post.of(item);
            Long number = media == null ? null : key.of(media);
            if (number == null) {
                unknown.add(item);
            } else {
                known.add(item);
                keys.add(number);
            }
        }
        Integer[] places = new Integer[known.size()];
        for (int at = 0; at < places.length; at++) places[at] = at;
        // Arrays.sort on objects is a merge sort, so equal numbers keep Instagram's order.
        java.util.Arrays.sort(places, (a, b) -> Long.compare(keys.get(a), keys.get(b)));
        List<Object> result = new ArrayList<>(size);
        for (int at = 0; at < pinned; at++) result.add(items.get(at));
        for (Integer place : places) result.add(known.get(place));
        result.addAll(unknown);
        return result;
    }

    /** The number [order] sorts [media] by, smallest first: its time for the oldest, else its count turned negative. */
    private static Long key(LoadedOrder order, Object media, Reads with) {
        switch (order) {
            case OLDEST:
                return with.takenAt(media);
            case MOST_LIKED: {
                Integer likes = with.likes(media);
                return likes == null ? null : -(long) likes;
            }
            case MOST_COMMENTED: {
                Integer comments = with.comments(media);
                return comments == null ? null : -(long) comments;
            }
            default:
                return null;
        }
    }

    /** Whether [grid] was made for a profile's Reels tab: one of its own text fields holds {@link #REELS_TAB}. */
    static boolean profileReels(Object grid) {
        if (grid == null) return false;
        try {
            List<Field> fields = TEXT_FIELDS.computeIfAbsent(grid.getClass(), LoadedPosts::textFields);
            for (Field field : fields) {
                if (REELS_TAB.equals(field.get(grid))) return true;
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, REELS_GRID, failure);
        }
        return false;
    }

    private static List<Field> textFields(Class<?> type) {
        List<Field> fields = new ArrayList<>();
        for (Field field : type.getDeclaredFields()) {
            if (field.getType() != String.class || Modifier.isStatic(field.getModifiers())) continue;
            field.setAccessible(true);
            fields.add(field);
        }
        return fields;
    }

    /** The order picked in settings, or Instagram's while they aren't read yet or HushGram is paused. */
    static LoadedOrder chosen() {
        if (!Utils.settingsReady() || HushgramPause.isPaused()) return LoadedOrder.INSTAGRAM;
        return Settings.PROFILE_LOADED_ORDER.get();
    }

    /** Whether Sort reels on profiles is on, and no while the settings aren't read yet or HushGram is paused. */
    static boolean sortSwitchedOn() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.PROFILE_REEL_SORT.get();
    }

    /** The post a posts grid item holds. The patch writes the body, which reads the item's one post field. Null as built. */
    public static Object postMedia(Object item) {
        return null;
    }

    /**
     * The post a Reels grid item holds, or null for anything else. The patch writes the body, which reads
     * the item's reel and the reel's one post field. Null as built.
     */
    public static Object reelMedia(Object item) {
        return null;
    }

    /** When a post was posted, in seconds, which the patch fills in. Null as built, and for a post without it. */
    public static Long takenAt(Object media) {
        return null;
    }

    /** A post's like count, which the patch fills in. Null as built, and for a post with none. */
    public static Integer likeCount(Object media) {
        return null;
    }

    /** A post's comment count, which the patch fills in. Null as built, and for a post with none. */
    public static Integer commentCount(Object media) {
        return null;
    }

    /** Who pinned a post to their posts grid, its timeline_pinned_user_ids, which the patch fills in. Null as built. */
    public static List<?> gridPins(Object media) {
        return null;
    }

    /** Who pinned a reel to their Reels tab, its clips_tab_pinned_user_ids, which the patch fills in. Null as built. */
    public static List<?> reelPins(Object media) {
        return null;
    }

    /** A reel's play count, its play_count, which the patch fills in. Null as built, and for a reel without it. */
    public static Integer playCount(Object media) {
        return null;
    }

    /** A reel's Instagram play count, its ig_play_count, which the patch fills in. Null as built, and for a reel without it. */
    public static Integer igPlayCount(Object media) {
        return null;
    }

    /** A reel's view count, its view_count, which the patch fills in. Null as built, and for a reel without it. */
    public static Integer viewCount(Object media) {
        return null;
    }

    /** The key of the grid a profile's Reels tab shows now, which the patch fills in. Null as built. */
    public static String tabGridKey(Object tab) {
        return null;
    }

    /**
     * The post a reel the full screen viewer starts from holds, or null for anything else. The patch
     * writes the body, which reads the reel's one post field. Null as built.
     */
    public static Object clipMedia(Object clip) {
        return null;
    }

    /**
     * The fetcher the full screen viewer pages with, or null for anything else. The patch writes the
     * body, which reads the viewer's fetcher field. Null as built.
     */
    public static Object viewerPager(Object viewer) {
        return null;
    }
}
