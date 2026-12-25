/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
 * Search loaded posts (#1095): with a search on a profile, its grids show only the loaded posts and
 * reels holding every word, and the profile's load more and its Reels tab's fetch are held, so the
 * grid can't page on by itself. Other profiles, the switch off and a pause leave everything as it is.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class LoadedSearchTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** A post as the fake texts read it. */
    static final class Post {
        final String name;
        final String caption;
        final String alt;

        Post(String name, String caption, String alt) {
            this.name = name;
            this.caption = caption;
            this.alt = alt;
        }

        @Override public String toString() { return name; }
    }

    /** A grid item holding a post, or nothing. */
    static final class Item {
        final Post post;
        Item(Post post) { this.post = post; }
        @Override public String toString() { return post == null ? "empty" : post.name; }
    }

    /** A grid, which a profile's Reels tab names. */
    static final class Grid {
        private final String source;
        Grid(String source) { this.source = source; }
    }

    /** A Reels tab, holding its fetcher. */
    static final class Tab {
        private final Object fetcher;
        Tab(Object fetcher) { this.fetcher = fetcher; }
    }

    /** Which screen each grid sits in and which tab holds it, and which screens are alive and shown. */
    static final class FakeScreens implements LoadedSearch.Screens {
        final Map<Object, Object> screenOf = new HashMap<>();
        final Map<Object, Object> holderOf = new HashMap<>();
        final Set<Object> gone = new HashSet<>();
        final Set<Object> hidden = new HashSet<>();

        public Object of(Object grid) { return screenOf.get(grid); }
        public Object holder(Object grid) { return holderOf.get(grid); }
        public boolean alive(Object screen) { return !gone.contains(screen); }
        public boolean shown(Object screen) { return !hidden.contains(screen); }
    }

    static final LoadedSearch.Texts TEXTS = new LoadedSearch.Texts() {
        public String caption(Object media) { return ((Post) media).caption; }
        public String altText(Object media) { return ((Post) media).alt; }
    };

    /** Reads an item's post. Order of loaded posts stays on Instagram's order, so nothing else is read. */
    static final LoadedPosts.Reads READS = new LoadedPosts.Reads() {
        public Object postMedia(Object item) { return media(item); }
        public Object reelMedia(Object item) { return media(item); }
        public Long takenAt(Object media) { return null; }
        public Integer likes(Object media) { return null; }
        public Integer comments(Object media) { return null; }
        public List<?> gridPins(Object media) { return null; }
        public List<?> reelPins(Object media) { return null; }
    };

    private final List<Object> rebuilt = new ArrayList<>();
    private final FakeScreens fake = new FakeScreens();
    private final Object profile = new Object();
    private final Object other = new Object();
    private final Grid posts = new Grid("profile_grid");
    private final Grid reels = new Grid(LoadedPosts.REELS_TAB);
    private final Object fetcher = new Object();

    private final List<Item> items = Arrays.asList(
            item("beach", "Sunny day at the beach #summer", null),
            item("cafe", "Coffee at the Café", "Photo of a cup"),
            new Item(null),
            item("dog", "Walk", "Photo of a dog on the beach"));

    private static Item item(String name, String caption, String alt) {
        return new Item(new Post(name, caption, alt));
    }

    private static String names(List<?> items) {
        StringBuilder out = new StringBuilder();
        for (Object item : items) out.append(out.length() == 0 ? "" : " ").append(item);
        return out.toString();
    }

    private static Object media(Object item) {
        return item instanceof Item ? ((Item) item).post : null;
    }

    @Before
    public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        PatchFamilyForTests.carry(PatchFamily.PROFILE_REEL_SORT, PatchFamily.PROFILE_PICTURE);
        Settings.PROFILE_LOADED_SEARCH.save(true);
        Settings.PROFILE_LOADED_ORDER.resetToDefault();
        LoadedSearch.resetForTests();
        LoadedSearch.texts = TEXTS;
        LoadedSearch.screens = fake;
        LoadedSearch.rebuilder = new LoadedSearch.Rebuilder() {
            public void posts(Object grid) { rebuilt.add(grid); }
            public void reels(Object grid) { rebuilt.add(grid); }
        };
        LoadedPosts.reads = READS;
        fake.screenOf.put(posts, profile);
        fake.screenOf.put(reels, profile);
        fake.holderOf.put(reels, new Tab(fetcher));
        HookStatus.clear();
    }

    @After
    public void restore() {
        LoadedSearch.resetForTests();
        LoadedSearch.texts = LoadedSearch.NATIVE_TEXTS;
        LoadedSearch.screens = new LoadedSearch.Reflected();
        LoadedPosts.reads = LoadedPosts.NATIVE;
        Settings.PROFILE_LOADED_SEARCH.resetToDefault();
        PatchFamilyForTests.reset();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** Both grids built once, as Instagram does on opening the profile. */
    private void seeBoth() {
        LoadedSearch.seen(posts, true);
        LoadedSearch.seen(reels, false);
    }

    @Test
    public void theSwitchStartsOff() {
        Settings.PROFILE_LOADED_SEARCH.resetToDefault();
        assertFalse(Settings.PROFILE_LOADED_SEARCH.get());
        assertFalse(LoadedSearch.on());
        assertNull("no row with the switch off", LoadedSearch.row(RuntimeEnvironment.getApplication()));
    }

    @Test
    public void everyWordMustBeInTheCaptionOrAltTextIgnoringCaseAndAccents() {
        assertTrue(LoadedSearch.matches(LoadedSearch.words("BEACH"), "Sunny day at the beach", null));
        assertTrue(LoadedSearch.matches(LoadedSearch.words("cafe"), "Coffee at the Café", null));
        assertTrue(LoadedSearch.matches(LoadedSearch.words("#summer"), "Day #summer", null));
        assertFalse("a hashtag needs its #", LoadedSearch.matches(LoadedSearch.words("#beach"), "the beach", null));
        assertTrue("the alt text counts", LoadedSearch.matches(LoadedSearch.words("dog"), "Walk", "Photo of a dog"));
        assertTrue(LoadedSearch.matches(LoadedSearch.words("dog beach"), "Walk", "a dog on the beach"));
        assertFalse("every word", LoadedSearch.matches(LoadedSearch.words("dog cat"), "Walk", "a dog"));
        assertFalse("nothing to read matches no word", LoadedSearch.matches(LoadedSearch.words("dog"), null, null));
    }

    @Test
    public void wordsAreSplitOnSpacesAndALoneHashIsDropped() {
        assertArrayEquals(new String[] {"sunny", "#day"}, LoadedSearch.words("  Sunny   #Day "));
        assertEquals(0, LoadedSearch.words(" # ").length);
        assertEquals(0, LoadedSearch.words(null).length);
        assertFalse("nothing to look for starts nothing", LoadedSearch.start(profile, "  "));
        assertFalse(LoadedSearch.active());
    }

    @Test
    public void aSearchShowsOnlyTheMatchingLoadedPostsOfItsProfile() {
        seeBoth();
        assertTrue(LoadedSearch.start(profile, "beach"));
        assertEquals("both grids rebuild", new HashSet<>(Arrays.asList(posts, reels)), new HashSet<>(rebuilt));
        assertEquals(2, rebuilt.size());

        LoadedPosts.postsRebuilding(posts);
        assertEquals("beach dog", names(LoadedPosts.posts(items)));
        assertEquals(2, LoadedSearch.lastShown);
        assertEquals("the empty item isn't counted", 3, LoadedSearch.lastLoaded);
        LoadedPosts.reelsRebuilding(reels);
        assertEquals("the Reels tab too", "beach dog", names(LoadedPosts.reels(items)));
        assertEquals("the posts grid's count stays", 2, LoadedSearch.lastShown);
    }

    @Test
    public void anotherProfilesGridsAreLeftAlone() {
        Grid elsewhere = new Grid("profile_grid");
        fake.screenOf.put(elsewhere, other);
        LoadedSearch.seen(elsewhere, true);
        seeBoth();
        LoadedSearch.start(profile, "beach");
        assertFalse("only the searched profile's grids rebuild", rebuilt.contains(elsewhere));
        LoadedPosts.postsRebuilding(elsewhere);
        assertSame(items, LoadedPosts.posts(items));
        assertSame("a grid in no profile too", items, LoadedSearch.filter(new Grid("x"), items, LoadedSearchTest::media, true));
    }

    @Test
    public void aReelsGridOffTheProfileIsNotRebuilt() {
        Grid audio = new Grid("audio_page");
        fake.screenOf.put(audio, profile);
        LoadedSearch.seen(audio, false);
        LoadedSearch.start(profile, "beach");
        assertFalse(rebuilt.contains(audio));
    }

    @Test
    public void theProfilesLoadMoreIsHeldWhileItsSearchIsOn() {
        seeBoth();
        assertEquals("no search, the load goes on", 1, LoadedSearch.mayLoadMore(profile));
        LoadedSearch.start(profile, "beach");
        assertEquals(0, LoadedSearch.mayLoadMore(profile));
        assertEquals("another profile loads on", 1, LoadedSearch.mayLoadMore(other));
        assertEquals(1, LoadedSearch.mayLoadMore(null));
        assertEquals("a load held is counted", 1L, HookStatus.count(FamilyNames.PROFILE_REEL_SORT, LoadedSearch.HELD));
        LoadedSearch.clear();
        assertEquals("clearing lets scrolling load again", 1, LoadedSearch.mayLoadMore(profile));
    }

    @Test
    public void theReelsTabsFetchIsHeldWhileItsSearchIsOn() {
        seeBoth();
        assertEquals(1, LoadedSearch.mayFetchMore(fetcher));
        LoadedSearch.start(profile, "beach");
        assertEquals(0, LoadedSearch.mayFetchMore(fetcher));
        assertEquals("another fetcher fetches on", 1, LoadedSearch.mayFetchMore(new Object()));
        assertEquals(1, LoadedSearch.mayFetchMore(null));
        LoadedSearch.clear();
        assertEquals(1, LoadedSearch.mayFetchMore(fetcher));
    }

    @Test
    public void theSwitchOffOrAPauseLetsEveryLoadGoOn() {
        seeBoth();
        LoadedSearch.start(profile, "beach");
        Settings.PROFILE_LOADED_SEARCH.save(false);
        assertEquals(1, LoadedSearch.mayLoadMore(profile));
        assertEquals(1, LoadedSearch.mayFetchMore(fetcher));
        LoadedPosts.postsRebuilding(posts);
        assertSame(items, LoadedPosts.posts(items));
        Settings.PROFILE_LOADED_SEARCH.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(1, LoadedSearch.mayLoadMore(profile));
        LoadedPosts.postsRebuilding(posts);
        assertSame(items, LoadedPosts.posts(items));
    }

    @Test
    public void leavingTheProfileDropsTheSearch() {
        seeBoth();
        LoadedSearch.start(profile, "beach");
        fake.gone.add(profile);
        assertEquals(1, LoadedSearch.mayLoadMore(profile));
        assertFalse(LoadedSearch.active());
    }

    @Test
    public void clearingRebuildsTheGridsAsInstagramHasThem() {
        seeBoth();
        LoadedSearch.start(profile, "beach");
        rebuilt.clear();
        LoadedSearch.clear();
        assertEquals(new HashSet<>(Arrays.asList(posts, reels)), new HashSet<>(rebuilt));
        LoadedPosts.postsRebuilding(posts);
        assertSame(items, LoadedPosts.posts(items));
    }

    @Test
    public void theRowReadsClearTheSearchOnTheSearchedProfile() {
        Context context = RuntimeEnvironment.getApplication();
        seeBoth();
        assertEquals("Search loaded posts", LoadedSearch.row(context).label());
        assertSame("the one profile showing", profile, LoadedSearch.shownScreen());
        LoadedSearch.start(profile, "beach");
        assertEquals("Clear the search", LoadedSearch.row(context).label());
        fake.hidden.add(profile);
        assertEquals("another profile on top gets its own search", "Search loaded posts", LoadedSearch.row(context).label());
    }

    @Test
    public void tappingClearTheSearchClearsIt() {
        Context context = RuntimeEnvironment.getApplication();
        seeBoth();
        LoadedSearch.start(profile, "beach");
        LoadedSearch.row(context).onClick(null);
        assertFalse(LoadedSearch.active());
    }

    @Test
    public void twoProfilesShowingIsNoneToSearch() {
        Grid elsewhere = new Grid("profile_grid");
        fake.screenOf.put(elsewhere, other);
        seeBoth();
        LoadedSearch.seen(elsewhere, true);
        assertNull(LoadedSearch.shownScreen());
    }

    @Test
    public void aTabHoldsItsFetcherInAField() throws Exception {
        assertTrue(LoadedSearch.holds(new Tab(fetcher), fetcher));
        assertFalse(LoadedSearch.holds(new Tab(new Object()), fetcher));
    }
}
