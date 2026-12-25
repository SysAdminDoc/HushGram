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
 * <p>With the choice on Instagram's order, HushGram paused, the settings not read yet or anything
 * thrown, the list is Instagram's own.
 */
public final class LoadedPosts {
    /** The steps a failure is reported under. */
    static final String ORDER = "order loaded posts";
    static final String REELS_GRID = "read the Reels grid";
    static final String SORT = "read the Reels tab's sort";

    /** Counted for each grid put in another order. */
    static final String ORDERED = "put loaded posts in another order";

    /** Counted for each Reels grid sorted by Most viewed whose loaded reels were put in order of views. */
    static final String BY_VIEWS = "put loaded reels in order of views";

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

    /** The order picked now. A test swaps it. */
    static volatile Supplier<LoadedOrder> choice = LoadedPosts::chosen;

    /** Whether Sort reels on profiles is on now. A test swaps it. */
    static volatile BooleanSupplier sortOn = LoadedPosts::sortSwitchedOn;

    /** The posts grid and the Reels grid building their rows now, handed over first thing in each build. */
    private static volatile WeakReference<Object> postsBuilding = new WeakReference<>(null);
    private static volatile WeakReference<Object> reelsBuilding = new WeakReference<>(null);

    /** The Reels grids whose tab is sorted by Most viewed now, held weakly. Main thread only. */
    private static final Set<Object> MOST_VIEWED = Collections.newSetFromMap(new WeakHashMap<>());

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
     * is picked from its arrow, with the tab's grid and the sort: an enum named {@link #MOST_VIEWS} for
     * Most viewed. Never throws.
     */
    public static void reelsSorted(Object grid, Object sort) {
        try {
            if (grid == null) return;
            if (sort instanceof Enum && MOST_VIEWS.equals(((Enum<?>) sort).name())) {
                MOST_VIEWED.add(grid);
            } else {
                MOST_VIEWED.remove(grid);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, SORT, failure);
        }
    }

    /** Whether [grid]'s tab was last sorted by Most viewed. */
    static boolean mostViewed(Object grid) {
        return grid != null && MOST_VIEWED.contains(grid);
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
}
