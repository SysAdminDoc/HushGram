/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.PatchFamilyForTests;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Search in Saved (#1098): with a search on a collection, Saved's grid of it shows only the loaded
 * posts whose caption, hashtags or @username hold every word, and its fetch holds every next page,
 * so the grid can't page on by itself. Other collections, a grid opened later, the switch off and a
 * pause leave everything as it is. A locked collection asks for the lock first.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class SavedSearchTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** A post as the fake texts read it. */
    static final class Post {
        final String name;
        final String caption;
        final String user;

        Post(String name, String caption, String user) {
            this.name = name;
            this.caption = caption;
            this.user = user;
        }

        @Override public String toString() { return name; }
    }

    /** A grid item holding a post, or nothing. */
    static final class Item {
        final Post post;
        Item(Post post) { this.post = post; }
        @Override public String toString() { return post == null ? "empty" : post.name; }
    }

    /** A collection, with its id and name. */
    static final class Collection {
        final String id;
        final String name;
        Collection(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    /** A Saved Reels screen, holding its fetcher. */
    static final class ReelsScreen {
        private final Object fetcher;
        ReelsScreen(Object fetcher) { this.fetcher = fetcher; }
    }

    static final SavedSearch.Texts TEXTS = new SavedSearch.Texts() {
        public String caption(Object media) { return ((Post) media).caption; }
        public String username(Object media) { return ((Post) media).user; }
    };

    static final LoadedPosts.Reads READS = new LoadedPosts.Reads() {
        public Object postMedia(Object item) { return media(item); }
        public Object reelMedia(Object item) { return media(item); }
        public Long takenAt(Object media) { return null; }
        public Integer likes(Object media) { return null; }
        public Integer comments(Object media) { return null; }
        public List<?> gridPins(Object media) { return null; }
        public List<?> reelPins(Object media) { return null; }
    };

    /** Saved as Instagram would have it: a rebuild clears the grid's record and makes rows of the page again. */
    final class FakeSaved implements SavedSearch.Saved {
        final Map<Object, Object> collectionOf = new HashMap<>();
        final Map<Object, Object> screenOf = new HashMap<>();
        final Set<Object> gone = new HashSet<>();
        final Set<Object> leftOut = new HashSet<>();
        final Set<String> locked = new HashSet<>();
        final List<String> lockAsked = new ArrayList<>();
        final Map<Object, String> rows = new LinkedHashMap<>();
        final Map<Object, View.OnClickListener> clicks = new LinkedHashMap<>();
        final Map<Object, List<?>> shown = new LinkedHashMap<>();
        final List<Object> reelsRebuilt = new ArrayList<>();
        boolean reels = true;
        boolean unlocks = true;
        String typed = "beach";
        int asked;

        public Object post(Object item) { return media(item); }
        public Object collection(Object screen) { return screen == null ? null : collectionOf.get(screen); }
        public String id(Object collection) { return collection == null ? null : ((Collection) collection).id; }
        public String name(Object collection) { return collection == null ? null : ((Collection) collection).name; }
        public Object sheetCollection(Object options) { return collectionOf.get(options); }
        public void addRow(Object sheet, String label, View.OnClickListener click) {
            rows.put(sheet, label);
            clicks.put(sheet, click);
        }
        public void rebuildPosts(Object grid, List<?> items) {
            SavedSearch.page(grid, 1);
            shown.put(grid, SavedSearch.posts(grid, items));
        }
        public void rebuildReels(Object grid) { reelsRebuilt.add(grid); }
        public boolean reelsInBuild() { return reels; }
        public Object reelsScreen(Object grid) { return screenOf.get(grid); }
        public boolean alive(Object screen) { return !gone.contains(screen); }
        public boolean leftOut(Object media, Object collection) { return leftOut.contains(media); }
        public void unlockThen(Context context, String name, Runnable then) {
            if (!locked.contains(name)) {
                then.run();
                return;
            }
            lockAsked.add(name);
            if (unlocks) then.run();
        }
        public void ask(Context context, Consumer<String> then) {
            asked++;
            then.accept(typed);
        }
    }

    private final FakeSaved fake = new FakeSaved();
    private final Context context = RuntimeEnvironment.getApplication();
    private final Collection all = new Collection("ALL_MEDIA_AUTO_COLLECTION", "");
    private final Collection trips = new Collection("17890", "Trips");
    private final Object grid = new Object();
    private final Object tripsGrid = new Object();
    private final Object options = new Object();
    private final Object tripsOptions = new Object();
    private final Object sheet = new Object();

    private final Post beach = new Post("beach", "Sunny day at the beach #summer", "surfer");
    private final Post cafe = new Post("cafe", "Coffee at the Café", "natgeo");
    private final Post dog = new Post("dog", "Walk with @natgeo", "walker");
    private final Post sea = new Post("sea", "The sea", "oceanlife");
    private final List<Item> first = Arrays.asList(new Item(beach), new Item(cafe), new Item(null));
    private final List<Item> next = Arrays.asList(new Item(dog), new Item(sea));

    private static Object media(Object item) {
        return item instanceof Item ? ((Item) item).post : null;
    }

    private static String names(List<?> items) {
        StringBuilder out = new StringBuilder();
        for (Object item : items) out.append(out.length() == 0 ? "" : " ").append(item);
        return out.toString();
    }

    @Before
    public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        PatchFamilyForTests.carry(PatchFamily.PROFILE_REEL_SORT);
        Settings.SAVED_LOADED_SEARCH.save(true);
        Settings.PROFILE_LOADED_ORDER.resetToDefault();
        SavedSearch.resetForTests();
        LoadedSearch.resetForTests();
        SavedSearch.saved = fake;
        SavedSearch.texts = TEXTS;
        LoadedPosts.reads = READS;
        fake.collectionOf.put(grid, all);
        fake.collectionOf.put(options, all);
        fake.collectionOf.put(tripsGrid, trips);
        fake.collectionOf.put(tripsOptions, trips);
        HookStatus.clear();
    }

    @After
    public void restore() {
        SavedSearch.resetForTests();
        LoadedSearch.resetForTests();
        SavedSearch.saved = SavedSearch.NATIVE;
        SavedSearch.texts = SavedSearch.NATIVE_TEXTS;
        LoadedPosts.reads = LoadedPosts.NATIVE;
        Settings.SAVED_LOADED_SEARCH.resetToDefault();
        PatchFamilyForTests.reset();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** Saved's grid of All loads two pages, as Instagram does on opening it and scrolling down. */
    private void loadBoth() {
        SavedSearch.page(grid, 1);
        assertSame(first, SavedSearch.posts(grid, first));
        SavedSearch.page(grid, 0);
        assertSame(next, SavedSearch.posts(grid, next));
    }

    @Test
    public void theSwitchStartsOff() {
        Settings.SAVED_LOADED_SEARCH.resetToDefault();
        assertFalse(Settings.SAVED_LOADED_SEARCH.get());
        assertFalse(SavedSearch.on());
        SavedSearch.offer(sheet, context, options);
        assertTrue("no row with the switch off", fake.rows.isEmpty());
        assertSame(first, SavedSearch.posts(grid, first));
        assertFalse(SavedSearch.start(all.id, "beach"));
    }

    @Test
    public void aSearchShowsOnlyTheMatchingLoadedPostsOfBothPages() {
        loadBoth();
        assertTrue(SavedSearch.start(all.id, "beach"));
        assertEquals("rebuilt from both pages, in order", "beach", names(fake.shown.get(grid)));
        assertEquals(1, SavedSearch.lastShown);
        assertEquals("the empty item isn't counted", 4, SavedSearch.lastLoaded);
        assertEquals("a page coming in later is searched too", "", names(SavedSearch.posts(grid, next)));
    }

    @Test
    public void captionsHashtagsAndUsernamesMatch() {
        assertTrue(SavedSearch.matches(LoadedSearch.words("#summer"), beach));
        assertFalse("a hashtag needs its #", SavedSearch.matches(LoadedSearch.words("#sunny"), beach));
        assertTrue("the @username", SavedSearch.matches(LoadedSearch.words("@natgeo"), cafe));
        assertTrue("a part of it", SavedSearch.matches(LoadedSearch.words("@nat"), cafe));
        assertTrue("an @name in the caption", SavedSearch.matches(LoadedSearch.words("@natgeo"), dog));
        assertFalse("another account's", SavedSearch.matches(LoadedSearch.words("@surfer"), cafe));
        assertTrue("a plain word finds the username too", SavedSearch.matches(LoadedSearch.words("oceanlife"), sea));
        assertTrue("ignoring case and accents", SavedSearch.matches(LoadedSearch.words("CAFE"), cafe));
        assertTrue("every word", SavedSearch.matches(LoadedSearch.words("coffee @natgeo"), cafe));
        assertFalse(SavedSearch.matches(LoadedSearch.words("coffee @surfer"), cafe));
    }

    /** The guard: while a search hides posts, no next page loads by itself. A pull to refresh still does. */
    @Test
    public void theGridsNextPagesAreHeldWhileItsSearchIsOn() {
        loadBoth();
        assertEquals("no search, the next page loads", 1, SavedSearch.mayLoadMore(grid, 0));
        SavedSearch.start(all.id, "beach");
        assertEquals(0, SavedSearch.mayLoadMore(grid, 0));
        assertEquals("a first page, as a pull to refresh asks, loads", 1, SavedSearch.mayLoadMore(grid, 1));
        assertEquals("another collection loads on", 1, SavedSearch.mayLoadMore(tripsGrid, 0));
        assertEquals(1, SavedSearch.mayLoadMore(null, 0));
        assertEquals("a load held is counted", 1L, HookStatus.count(FamilyNames.PROFILE_REEL_SORT, LoadedSearch.HELD));
        SavedSearch.clear();
        assertEquals("clearing lets scrolling load again", 1, SavedSearch.mayLoadMore(grid, 0));
    }

    @Test
    public void aFirstPageForgetsWhatTheGridHadLoaded() {
        loadBoth();
        SavedSearch.page(grid, 1);
        SavedSearch.posts(grid, next);
        SavedSearch.start(all.id, "the");
        assertEquals("only what the grid holds now", "sea", names(fake.shown.get(grid)));
        assertEquals(2, SavedSearch.lastLoaded);
    }

    @Test
    public void anotherCollectionsGridIsLeftAlone() {
        loadBoth();
        SavedSearch.posts(tripsGrid, next);
        SavedSearch.start(all.id, "beach");
        assertFalse("only the searched collection's grid rebuilds", fake.shown.containsKey(tripsGrid));
        assertSame(next, SavedSearch.posts(tripsGrid, next));
    }

    @Test
    public void aGridOpenedAfterTheSearchStartedIsLeftAlone() {
        loadBoth();
        SavedSearch.start(all.id, "beach");
        Object later = new Object();
        fake.collectionOf.put(later, all);
        assertSame(first, SavedSearch.posts(later, first));
        assertEquals(1, SavedSearch.mayLoadMore(later, 0));
    }

    @Test
    public void leavingTheScreenDropsTheSearch() {
        loadBoth();
        SavedSearch.start(all.id, "beach");
        fake.gone.add(grid);
        assertEquals(1, SavedSearch.mayLoadMore(grid, 0));
        assertFalse(SavedSearch.active());
    }

    @Test
    public void theSwitchOffOrAPauseLetsEveryLoadGoOn() {
        loadBoth();
        SavedSearch.start(all.id, "beach");
        Settings.SAVED_LOADED_SEARCH.save(false);
        assertEquals(1, SavedSearch.mayLoadMore(grid, 0));
        assertSame(next, SavedSearch.posts(grid, next));
        Settings.SAVED_LOADED_SEARCH.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(1, SavedSearch.mayLoadMore(grid, 0));
        assertSame(next, SavedSearch.posts(grid, next));
    }

    @Test
    public void clearingRebuildsTheGridAsInstagramHasIt() {
        loadBoth();
        SavedSearch.start(all.id, "beach");
        SavedSearch.clear();
        assertFalse(SavedSearch.active());
        assertEquals("every loaded item, in order", "beach cafe empty dog sea", names(fake.shown.get(grid)));
    }

    @Test
    public void nothingLoadedStartsNothing() {
        assertFalse(SavedSearch.start(all.id, "beach"));
        SavedSearch.offer(sheet, context, options);
        fake.clicks.get(sheet).onClick(null);
        assertEquals("the box isn't opened", 0, fake.asked);
        assertFalse(SavedSearch.active());
        loadBoth();
        assertFalse("nothing to look for starts nothing", SavedSearch.start(all.id, " # "));
    }

    @Test
    public void theRowSearchesAndThenClearsTheSearch() {
        loadBoth();
        SavedSearch.offer(sheet, context, options);
        assertEquals("Search loaded posts", fake.rows.get(sheet));
        fake.clicks.get(sheet).onClick(null);
        assertEquals(1, fake.asked);
        assertTrue(SavedSearch.active());
        assertEquals("beach", names(fake.shown.get(grid)));

        SavedSearch.offer(sheet, context, options);
        assertEquals("Clear the search", fake.rows.get(sheet));
        Object other = new Object();
        SavedSearch.offer(other, context, tripsOptions);
        assertEquals("another collection gets its own search", "Search loaded posts", fake.rows.get(other));

        fake.clicks.get(sheet).onClick(null);
        assertFalse(SavedSearch.active());
        assertEquals("beach cafe empty dog sea", names(fake.shown.get(grid)));
    }

    @Test
    public void aLockedCollectionAsksForTheLockFirst() {
        fake.locked.add(trips.name);
        SavedSearch.posts(tripsGrid, first);
        fake.unlocks = false;
        SavedSearch.offer(sheet, context, tripsOptions);
        fake.clicks.get(sheet).onClick(null);
        assertEquals(Arrays.asList(trips.name), fake.lockAsked);
        assertEquals("no box until the lock says it's you", 0, fake.asked);
        assertFalse(SavedSearch.active());

        fake.unlocks = true;
        fake.clicks.get(sheet).onClick(null);
        assertEquals(1, fake.asked);
        assertTrue(SavedSearch.active());
        assertEquals("beach", names(fake.shown.get(tripsGrid)));
    }

    @Test
    public void postsTheLockLeavesOutArentCounted() {
        loadBoth();
        fake.leftOut.add(beach);
        SavedSearch.start(all.id, "the");
        assertEquals("cafe, dog and sea", 3, SavedSearch.lastLoaded);
        assertEquals("cafe and sea", 2, SavedSearch.lastShown);
    }

    @Test
    public void savedReelsAreSearchedAndTheirFetchHeldWithTheirCollection() {
        Object fetcher = new Object();
        ReelsScreen screen = new ReelsScreen(fetcher);
        Object reels = new Object();
        fake.screenOf.put(reels, screen);
        fake.collectionOf.put(screen, all);
        LoadedPosts.reelsRebuilding(reels);
        assertSame(next, LoadedPosts.reels(next));
        assertEquals(1, LoadedSearch.mayFetchMore(fetcher));

        assertTrue("the Reels screen alone has loaded something", SavedSearch.start(all.id, "sea"));
        assertEquals(Arrays.asList(reels), fake.reelsRebuilt);
        LoadedPosts.reelsRebuilding(reels);
        assertEquals("sea", names(LoadedPosts.reels(next)));
        assertEquals(0, LoadedSearch.mayFetchMore(fetcher));
        assertEquals("another fetcher fetches on", 1, LoadedSearch.mayFetchMore(new Object()));
        SavedSearch.clear();
        assertEquals(1, LoadedSearch.mayFetchMore(fetcher));
        LoadedPosts.reelsRebuilding(reels);
        assertSame(next, LoadedPosts.reels(next));
    }

    @Test
    public void withoutTheReelsPartSavedsReelsAreLeftAlone() {
        fake.reels = false;
        Object fetcher = new Object();
        ReelsScreen screen = new ReelsScreen(fetcher);
        Object reels = new Object();
        fake.screenOf.put(reels, screen);
        fake.collectionOf.put(screen, all);
        loadBoth();
        LoadedPosts.reelsRebuilding(reels);
        assertSame(next, LoadedPosts.reels(next));
        SavedSearch.start(all.id, "sea");
        assertTrue(fake.reelsRebuilt.isEmpty());
        LoadedPosts.reelsRebuilding(reels);
        assertSame(next, LoadedPosts.reels(next));
        assertEquals(1, LoadedSearch.mayFetchMore(fetcher));
    }

    @Test
    public void aReelsGridOffSavedIsLeftAlone() {
        loadBoth();
        SavedSearch.start(all.id, "sea");
        Object audio = new Object();
        LoadedPosts.reelsRebuilding(audio);
        assertSame(next, LoadedPosts.reels(next));
    }
}
