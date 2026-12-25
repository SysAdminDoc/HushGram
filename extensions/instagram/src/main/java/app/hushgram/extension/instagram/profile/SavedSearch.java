/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import android.app.Activity;
import android.content.Context;
import android.view.View;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import app.hushgram.extension.instagram.direct.ChatAccounts;
import app.hushgram.extension.instagram.direct.CollectionLocks;
import app.hushgram.extension.instagram.direct.LockedCollectionItems;
import app.hushgram.extension.instagram.direct.MessagesLock;
import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Helper for Search in Saved, a part of the "Sort reels on profiles" patch (#1098).
 *
 * <p>The options of Saved and of each collection (the sheet behind its "...") get a row, Search loaded
 * posts, which opens the same small text box as a profile's search ({@link LoadedSearch}). Saved's grid
 * then shows only the posts it has loaded whose caption, hashtags or @username hold every word typed,
 * and Saved's Reels screen of the same collection only such reels. Nothing is asked of Instagram's
 * servers. The row turns into Clear the search, and backing out of the screen drops the search.
 *
 * <p>Saved's grid makes rows of each page of posts as it comes, and clears itself on a first page. The
 * patch hands each page to {@link #posts} first thing, which keeps what the grid has loaded, in order,
 * and answers the posts to make rows of. {@link #page} hears first that a first page is coming. A search
 * rebuilds the grid through its own handler of a first page, from a page of what it has loaded.
 *
 * <p>A grid left short by the search keeps its end on screen, and Saved loads its next page when its end
 * shows, or by itself when it has too few rows to fill the screen, so it would page on. While a search is
 * on, it loads nothing more: the patch asks {@link #mayLoadMore} first thing in the grid's fetch, which
 * every next page goes through, and the Reels screen's fetcher asks through {@link LoadedSearch#mayFetchMore}.
 * A pull to refresh still loads the first page again. Clearing the search lets scrolling load more again.
 *
 * <p>A collection on the list of Lock collections (#678) asks for the phone's lock before it's searched,
 * and posts that lock leaves out of a grid aren't counted. With the switch off, HushGram paused, the
 * settings not read yet or anything thrown, every grid shows what Instagram has and every load goes on.
 */
public final class SavedSearch {
    /** The steps a failure is reported under. */
    static final String FILTER = "search in Saved";
    static final String GUARD = "hold a search in Saved's loads";
    static final String ROW = "search in Saved row";

    /** Reads a post's words. A test swaps them. */
    interface Texts {
        @Nullable String caption(Object media);
        @Nullable String username(Object media);
    }

    static final Texts NATIVE_TEXTS = new Texts() {
        public String caption(Object media) {
            Object caption = InstagramMedia.caption(media);
            return caption == null ? null : InstagramMedia.captionText(caption);
        }
        public String username(Object media) {
            Object owner = InstagramMedia.owner(media);
            return owner == null ? null : InstagramMedia.username(owner);
        }
    };

    static volatile Texts texts = NATIVE_TEXTS;

    /** Saved's screens and sheet, each read one native call the patch writes or by reflection. A test swaps it. */
    interface Saved {
        /** The post a grid item holds, or null. */
        @Nullable Object post(Object item);
        /** The collection a Saved grid or Saved Reels screen is of, or null for anything else. */
        @Nullable Object collection(@Nullable Object screen);
        @Nullable String id(@Nullable Object collection);
        @Nullable String name(@Nullable Object collection);
        /** The collection the options sheet is for, or null. */
        @Nullable Object sheetCollection(Object options);
        void addRow(Object sheet, String label, View.OnClickListener click);
        /** Rebuilds [grid]'s rows from [items], as on a first page. */
        void rebuildPosts(Object grid, List<?> items);
        void rebuildReels(Object grid);
        /** Whether this build holds the Reels screen's fetch and can rebuild its grid. */
        boolean reelsInBuild();
        /** The Saved Reels screen holding the Reels grid [grid], or null. */
        @Nullable Object reelsScreen(Object grid);
        /** Whether [screen] is still there, on top or under another screen, and not left. */
        boolean alive(Object screen);
        /** Whether the lock leaves [media] out of the grid of [collection]. */
        boolean leftOut(Object media, @Nullable Object collection);
        /** Runs [then] at once unless the collection called [name] is locked, else after the phone's lock. */
        void unlockThen(Context context, @Nullable String name, Runnable then);
        /** Asks for the words, handing them to [then]. */
        void ask(Context context, Consumer<String> then);
    }

    static final Saved NATIVE = new Native();

    static volatile Saved saved = NATIVE;

    /** One search: the collection it's in, the words each shown post holds and the screens it's on. */
    static final class Search {
        final String collection;
        final String[] words;
        private final List<WeakReference<Object>> screens = new ArrayList<>();

        Search(String collection, String[] words, List<Object> screens) {
            this.collection = collection;
            this.words = words;
            for (Object screen : screens) this.screens.add(new WeakReference<>(screen));
        }

        /** Whether the search is on [screen], one of the screens it started on. */
        boolean on(@Nullable Object screen) {
            if (screen == null) return false;
            for (WeakReference<Object> each : screens) {
                if (each.get() == screen) return true;
            }
            return false;
        }
    }

    static volatile Search search;

    /** What each Saved grid has loaded, in order, each post's item by the post. Main thread. */
    private static final Map<Object, LinkedHashMap<Object, Object>> RECORDS = Collections.synchronizedMap(new WeakHashMap<>());

    /** Each Saved Reels grid seen building its rows, with the posts of the reels it built them from. */
    private static final Map<Object, List<Object>> REELS = Collections.synchronizedMap(new WeakHashMap<>());

    /** What the last search started showed of how many. */
    static int lastShown = -1;
    static int lastLoaded = -1;

    private SavedSearch() {
    }

    /** Whether the switch is on and this build has the part, which a pause answers off. */
    public static boolean on() {
        try {
            return Utils.settingsReady() && !HushgramPause.isPaused() && PatchFamily.savedSearchInBuild()
                    && Settings.SAVED_LOADED_SEARCH.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, ROW, failure);
            return false;
        }
    }

    /** Whether a search is on, without asking about any screen. */
    static boolean active() {
        return search != null;
    }

    /**
     * Injected first thing in Saved's grid's making of rows of a page of loaded items, with the grid.
     * Keeps the items, and answers [items] as they are, or only those whose post holds the searched
     * words while the grid has a search on. Never throws.
     */
    public static List<?> posts(Object grid, List<?> items) {
        try {
            HookStatus.invoked(FamilyNames.PROFILE_REEL_SORT);
            if (grid == null || items == null || !on()) return items;
            Saved with = saved;
            LinkedHashMap<Object, Object> record;
            synchronized (RECORDS) {
                record = RECORDS.get(grid);
                if (record == null) {
                    record = new LinkedHashMap<>();
                    RECORDS.put(grid, record);
                }
            }
            for (Object item : items) {
                if (item == null) continue;
                Object post = with.post(item);
                record.put(post != null ? post : item, item);
            }
            Search now = searched();
            if (now == null || !now.on(grid)) return items;
            List<Object> kept = new ArrayList<>(items.size());
            for (Object item : items) {
                Object post = item == null ? null : with.post(item);
                if (post != null && matches(now.words, post)) kept.add(item);
            }
            HookStatus.counted(FamilyNames.PROFILE_REEL_SORT, LoadedSearch.FILTERED);
            return kept;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, FILTER, failure);
            return items;
        }
    }

    /**
     * Injected first thing in Saved's grid's handling of a page, with the grid and whether it's a first
     * page, which clears the grid: what the grid had loaded is forgotten. Never throws.
     */
    public static void page(Object grid, int first) {
        try {
            if (grid != null && first != 0) RECORDS.remove(grid);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, FILTER, failure);
        }
    }

    /**
     * Injected first thing in Saved's grid's fetch, with the grid and whether it asks for a first page.
     * Answers 0 to skip a next page while the grid has a search on, else 1. Never throws.
     */
    public static int mayLoadMore(Object grid, int first) {
        try {
            HookStatus.invoked(FamilyNames.PROFILE_REEL_SORT);
            if (grid == null || first != 0 || search == null || !on()) return 1;
            Search now = searched();
            if (now == null || !now.on(grid)) return 1;
            HookStatus.counted(FamilyNames.PROFILE_REEL_SORT, LoadedSearch.HELD);
            return 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, GUARD, failure);
            return 1;
        }
    }

    /** Whether [fetcher] is a Saved Reels screen's with a search on, asked by {@link LoadedSearch#mayFetchMore}. */
    static boolean holdsFetch(Object fetcher) throws IllegalAccessException {
        if (search == null || !on() || !saved.reelsInBuild()) return false;
        Search now = searched();
        if (now == null) return false;
        for (WeakReference<Object> each : now.screens) {
            Object screen = each.get();
            if (screen != null && LoadedSearch.holds(screen, fetcher)) return true;
        }
        return false;
    }

    /**
     * [items], what a Reels grid that isn't a profile's builds its rows from, as they are, or only those
     * whose post ([post]) holds the searched words when the grid is a Saved Reels screen's with a search
     * on. Asked by {@link LoadedPosts#reels}.
     */
    static List<?> reels(Object grid, List<?> items, LoadedPosts.Read post) {
        if (grid == null || items == null || !on()) return items;
        Saved with = saved;
        if (!with.reelsInBuild()) return items;
        Object screen = with.reelsScreen(grid);
        if (screen == null) return items;
        List<Object> posts = new ArrayList<>(items.size());
        for (Object item : items) {
            Object media = item == null ? null : post.of(item);
            if (media != null) posts.add(media);
        }
        REELS.put(grid, posts);
        Search now = searched();
        if (now == null || !now.on(screen)) return items;
        List<Object> kept = new ArrayList<>(items.size());
        for (Object item : items) {
            Object media = item == null ? null : post.of(item);
            if (media != null && matches(now.words, media)) kept.add(item);
        }
        HookStatus.counted(FamilyNames.PROFILE_REEL_SORT, LoadedSearch.FILTERED);
        return kept;
    }

    /**
     * Injected where the options sheet of Saved or a collection is about to show its rows, with the
     * sheet, its context and the options: adds Search loaded posts, or Clear the search while that
     * collection has a search on. Does nothing with the switch off. Never throws.
     */
    public static void offer(Object sheet, Context context, Object options) {
        try {
            HookStatus.invoked(FamilyNames.PROFILE_REEL_SORT);
            if (sheet == null || context == null || options == null || !on()) return;
            Saved with = saved;
            Object collection = with.sheetCollection(options);
            if (collection == null) return;
            String id = key(with.id(collection));
            Search now = searched();
            Row row = new Row(context, id, with.name(collection), now != null && now.collection.equals(id));
            with.addRow(sheet, row.label(), row);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, ROW, failure);
        }
    }

    /** The row: a tap clears the search, or asks for the words to look for in the collection. */
    public static final class Row implements View.OnClickListener {
        final Context context;
        final String collection;
        @Nullable final String name;
        final boolean clears;

        Row(Context context, String collection, @Nullable String name, boolean clears) {
            this.context = context;
            this.collection = collection;
            this.name = name;
            this.clears = clears;
        }

        /** What the row reads. */
        public String label() {
            return clears ? L10n.t(context, "Clear the search") : L10n.t(context, "Search loaded posts");
        }

        @Override
        public void onClick(View view) {
            try {
                if (clears) {
                    clear();
                    Utils.showToastShort(L10n.t("Showing all loaded posts"));
                    return;
                }
                if (anchors(collection).isEmpty()) {
                    Utils.showToastShort(L10n.t("No loaded posts to search"));
                    return;
                }
                Saved with = saved;
                with.unlockThen(context, name, () -> with.ask(context, typed -> searchFor(collection, typed)));
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, ROW, failure);
            }
        }
    }

    /** Starts the search the box was opened for and says how many loaded posts match. */
    static void searchFor(String collection, String typed) {
        try {
            if (LoadedSearch.words(typed).length == 0) return;
            if (!start(collection, typed)) {
                Utils.showToastShort(L10n.t("No loaded posts to search"));
                return;
            }
            Utils.showToastShort(L10n.f("%1$d of %2$d loaded posts match", Math.max(lastShown, 0), Math.max(lastLoaded, 0)));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, FILTER, failure);
        }
    }

    /**
     * Starts a search for [typed] in [collection] on each of its screens that has loaded something, and
     * rebuilds them. Answers whether it started.
     */
    static boolean start(String collection, String typed) {
        String[] words = LoadedSearch.words(typed);
        if (collection == null || words.length == 0 || !on()) return false;
        List<Object> screens = anchors(collection);
        if (screens.isEmpty()) return false;
        count(words, screens);
        Search now = new Search(collection, words, screens);
        search = now;
        rebuild(now);
        return true;
    }

    /** Drops the search and shows the screens it was on as Instagram has them. */
    static void clear() {
        Search now = search;
        search = null;
        if (now != null) rebuild(now);
    }

    /** The search, or null, dropping a search none of whose screens is still there. */
    @Nullable
    static Search searched() {
        Search now = search;
        if (now == null) return null;
        Saved with = saved;
        for (WeakReference<Object> each : now.screens) {
            Object screen = each.get();
            if (screen != null && with.alive(screen)) return now;
        }
        if (search == now) search = null;
        return null;
    }

    /** The screens of [collection] still there that have loaded something: its grids and its Reels screens. */
    static List<Object> anchors(String collection) {
        Saved with = saved;
        List<Object> found = new ArrayList<>();
        for (Map.Entry<Object, LinkedHashMap<Object, Object>> each : records()) {
            Object grid = each.getKey();
            if (each.getValue().isEmpty() || !with.alive(grid) || !collection.equals(key(with.id(with.collection(grid))))) continue;
            found.add(grid);
        }
        if (!with.reelsInBuild()) return found;
        for (Map.Entry<Object, List<Object>> each : reelsGrids()) {
            Object screen = with.reelsScreen(each.getKey());
            if (screen == null || each.getValue().isEmpty() || holds(found, screen) || !with.alive(screen)) continue;
            if (collection.equals(key(with.id(with.collection(screen))))) found.add(screen);
        }
        return found;
    }

    /** Counts the posts loaded on [screens], each once and leaving out those the lock leaves out, and those matching [words]. */
    private static void count(String[] words, List<Object> screens) {
        Saved with = saved;
        Map<Object, Boolean> posts = new IdentityHashMap<>();
        List<Object> order = new ArrayList<>();
        for (Map.Entry<Object, LinkedHashMap<Object, Object>> each : records()) {
            if (!holds(screens, each.getKey())) continue;
            for (Object item : new ArrayList<>(each.getValue().values())) {
                Object post = with.post(item);
                if (post != null && posts.put(post, Boolean.TRUE) == null) order.add(post);
            }
        }
        for (Map.Entry<Object, List<Object>> each : reelsGrids()) {
            if (!holds(screens, with.reelsScreen(each.getKey()))) continue;
            for (Object post : each.getValue()) {
                if (posts.put(post, Boolean.TRUE) == null) order.add(post);
            }
        }
        Object collection = with.collection(screens.get(0));
        int loaded = 0;
        int shown = 0;
        for (Object post : order) {
            if (with.leftOut(post, collection)) continue;
            loaded++;
            if (matches(words, post)) shown++;
        }
        lastShown = shown;
        lastLoaded = loaded;
    }

    /** Rebuilds each grid and Reels grid of [now]'s screens. */
    private static void rebuild(Search now) {
        Saved with = saved;
        for (Map.Entry<Object, LinkedHashMap<Object, Object>> each : records()) {
            if (!now.on(each.getKey())) continue;
            List<Object> items = new ArrayList<>(each.getValue().values());
            // A first page with nothing in it would leave the grid empty, so a grid is only rebuilt from what it has.
            if (!items.isEmpty()) with.rebuildPosts(each.getKey(), items);
        }
        if (!with.reelsInBuild()) return;
        for (Map.Entry<Object, List<Object>> each : reelsGrids()) {
            if (now.on(with.reelsScreen(each.getKey()))) with.rebuildReels(each.getKey());
        }
    }

    /** Whether every word is in the caption or is the @username, ignoring case and accents. */
    static boolean matches(String[] words, Object media) {
        Texts with = texts;
        String username = with.username(media);
        return LoadedSearch.matches(words, with.caption(media), username == null || username.isEmpty() ? null : "@" + username);
    }

    /** A collection's id as a search keeps it. */
    private static String key(@Nullable String id) {
        return id == null ? "" : id;
    }

    private static boolean holds(List<Object> screens, @Nullable Object screen) {
        if (screen == null) return false;
        for (Object each : screens) {
            if (each == screen) return true;
        }
        return false;
    }

    private static List<Map.Entry<Object, LinkedHashMap<Object, Object>>> records() {
        synchronized (RECORDS) {
            return new ArrayList<>(RECORDS.entrySet());
        }
    }

    private static List<Map.Entry<Object, List<Object>>> reelsGrids() {
        synchronized (REELS) {
            return new ArrayList<>(REELS.entrySet());
        }
    }

    /** Forgets every grid and the search. For tests. */
    static void resetForTests() {
        RECORDS.clear();
        REELS.clear();
        search = null;
        lastShown = -1;
        lastLoaded = -1;
    }

    /** The post a Saved grid item holds, or null for anything else. The patch writes the body. Null as built. */
    public static Object postOf(Object item) {
        return null;
    }

    /** The collection a Saved grid or Saved Reels screen is of, or null for anything else. The patch writes the body. */
    public static Object collectionOf(Object screen) {
        return null;
    }

    /** A collection's id, which the patch fills in. Null as built. */
    public static String collectionId(Object collection) {
        return null;
    }

    /** A collection's name, which the patch fills in. Null as built. */
    public static String collectionName(Object collection) {
        return null;
    }

    /** The collection Saved's options are for, which the patch fills in. Null as built. */
    public static Object sheetCollection(Object options) {
        return null;
    }

    /** Adds a plain row to the options sheet. The patch writes the body. Does nothing as built. */
    public static void addSheetRow(Object sheet, String label, View.OnClickListener click) {
    }

    /** Rebuilds Saved's grid from a first page holding [items]. The patch writes the body. Does nothing as built. */
    public static void rebuildPosts(Object grid, List<?> items) {
    }

    /** Instagram's own, through the stubs, the Reels part of Search loaded posts and reflection. */
    static final class Native implements Saved {
        private static final Map<Class<?>, Method> ACTIVITIES = new ConcurrentHashMap<>();

        public Object post(Object item) { return postOf(item); }
        public Object collection(Object screen) { return screen == null ? null : collectionOf(screen); }
        public String id(Object collection) { return collection == null ? null : collectionId(collection); }
        public String name(Object collection) { return collection == null ? null : collectionName(collection); }
        public Object sheetCollection(Object options) { return SavedSearch.sheetCollection(options); }
        public void addRow(Object sheet, String label, View.OnClickListener click) { addSheetRow(sheet, label, click); }
        public void rebuildPosts(Object grid, List<?> items) { SavedSearch.rebuildPosts(grid, items); }
        public void rebuildReels(Object grid) { LoadedSearch.rebuildReels(grid); }
        public boolean reelsInBuild() { return SettingsStatus.profileLoadedSearch(); }

        public Object reelsScreen(Object grid) {
            try {
                for (Field field : LoadedSearch.Reflected.fields(grid.getClass())) {
                    Object value = field.get(grid);
                    if (value != null && value != grid && collectionOf(value) != null) return value;
                }
            } catch (ReflectiveOperationException failure) {
                HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, FILTER, failure);
            }
            return null;
        }

        /** A fragment still has its activity on top or under another screen, and loses it once it's left. */
        public boolean alive(Object screen) {
            try {
                Method activity = ACTIVITIES.computeIfAbsent(screen.getClass(), type -> {
                    try {
                        return type.getMethod("getActivity");
                    } catch (NoSuchMethodException none) {
                        return null;
                    }
                });
                return activity != null && activity.invoke(screen) != null;
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return false;
            }
        }

        public boolean leftOut(Object media, Object collection) {
            return LockedCollectionItems.leaveOut(media, collection) != 0;
        }

        public void unlockThen(Context context, String name, Runnable then) {
            if (!CollectionLocks.listed(ChatAccounts.active(), name)) {
                then.run();
                return;
            }
            Activity activity = LoadedSearch.activity(context);
            if (activity != null) MessagesLock.confirmCollectionsThen(activity, then);
        }

        public void ask(Context context, Consumer<String> then) {
            LoadedSearch.box(context, L10n.t("Words, #hashtags or @names"), then);
        }
    }
}
