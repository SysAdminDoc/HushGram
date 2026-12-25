/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** How Order of loaded posts on profiles (#1096) puts what each profile grid has loaded in order. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class LoadedPostsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** A post as the fake reads see it: its time, counts and whether someone pinned it. Null counts can't be read. */
    static final class Post {
        final String name;
        final Long taken;
        final Integer likes;
        final Integer comments;
        final boolean pinned;

        Post(String name, Long taken, Integer likes, Integer comments, boolean pinned) {
            this.name = name;
            this.taken = taken;
            this.likes = likes;
            this.comments = comments;
            this.pinned = pinned;
        }

        @Override public String toString() { return name; }
    }

    /** A grid item holding a post, or nothing when [post] is null. */
    static final class Item {
        final Post post;
        Item(Post post) { this.post = post; }
        @Override public String toString() { return post == null ? "empty" : post.name; }
    }

    /** What a profile's Reels tab hands its grid, and what another screen hands one. */
    static final class Grid {
        private final String source;
        Grid(String source) { this.source = source; }
    }

    static final LoadedPosts.Reads FAKE = new LoadedPosts.Reads() {
        public Object postMedia(Object item) { return item instanceof Item ? ((Item) item).post : null; }
        public Object reelMedia(Object item) { return postMedia(item); }
        public Long takenAt(Object media) { return ((Post) media).taken; }
        public Integer likes(Object media) { return ((Post) media).likes; }
        public Integer comments(Object media) { return ((Post) media).comments; }
        public List<?> gridPins(Object media) { return ((Post) media).pinned ? Collections.singletonList("me") : Collections.emptyList(); }
        public List<?> reelPins(Object media) { return gridPins(media); }
    };

    /**
     * Each fake reel's play, Instagram play and view counts, by its post: filled as a test is
     * made (before {@code @Before} runs), cleared after it.
     */
    private static final Map<Object, Integer[]> COUNTS = new IdentityHashMap<>();

    static final LoadedPosts.Views FAKE_VIEWS = new LoadedPosts.Views() {
        public Integer plays(Object media) { Integer[] counts = COUNTS.get(media); return counts == null ? null : counts[0]; }
        public Integer igPlays(Object media) { Integer[] counts = COUNTS.get(media); return counts == null ? null : counts[1]; }
        public Integer views(Object media) { Integer[] counts = COUNTS.get(media); return counts == null ? null : counts[2]; }
    };

    /** The Reels tab's sorts as Instagram names them. */
    enum Sort { SORT_BY_LATEST, SORT_BY_MOST_VIEWS, FILTER_BY_TRIALS }

    /** A reel posted at [taken] with its play, Instagram play and view counts, null where it has none. */
    private static Item reel(String name, long taken, Integer plays, Integer igPlays, Integer views) {
        Item reel = item(name, taken, 0, 0);
        COUNTS.put(reel.post, new Integer[] {plays, igPlays, views});
        return reel;
    }

    private static Item item(String name, long taken, Integer likes, Integer comments) {
        return new Item(new Post(name, taken, likes, comments, false));
    }

    private static Item pinned(String name, long taken) {
        return new Item(new Post(name, taken, 0, 0, true));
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
        Settings.PROFILE_LOADED_ORDER.resetToDefault();
        Settings.PROFILE_REEL_SORT.resetToDefault();
        LoadedPosts.reads = FAKE;
        LoadedPosts.views = FAKE_VIEWS;
        HookStatus.clear();
    }

    @After
    public void restore() {
        LoadedPosts.reads = LoadedPosts.NATIVE;
        LoadedPosts.views = LoadedPosts.NATIVE_VIEWS;
        COUNTS.clear();
        LoadedPosts.choice = LoadedPosts::chosen;
        LoadedPosts.sortOn = LoadedPosts::sortSwitchedOn;
        Settings.PROFILE_LOADED_ORDER.resetToDefault();
        Settings.PROFILE_REEL_SORT.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    private final List<Item> grid = Arrays.asList(
            item("b", 200, 5, 9), item("a", 100, 50, 1), item("d", 400, 50, 3), item("c", 300, 7, null));

    @Test
    public void instagramsOrderIsInstagramsOwnList() {
        assertSame(grid, LoadedPosts.ordered(grid, LoadedOrder.INSTAGRAM, FAKE::postMedia, FAKE::gridPins, FAKE));
        assertSame("off to start", grid, LoadedPosts.posts(grid));
        assertEquals(LoadedOrder.INSTAGRAM, Settings.PROFILE_LOADED_ORDER.get());
    }

    @Test
    public void oldestFirstGoesByTheTimeEachWasPosted() {
        List<?> ordered = LoadedPosts.ordered(grid, LoadedOrder.OLDEST, FAKE::postMedia, FAKE::gridPins, FAKE);
        assertEquals("a b c d", names(ordered));
        assertEquals("Instagram's list itself isn't changed", "b a d c", names(grid));
    }

    @Test
    public void mostLikedKeepsInstagramsOrderForATie() {
        assertEquals("a d c b", names(LoadedPosts.ordered(grid, LoadedOrder.MOST_LIKED, FAKE::postMedia, FAKE::gridPins, FAKE)));
    }

    @Test
    public void aPostWhoseNumberCantBeReadGoesLastInInstagramsOrder() {
        List<Item> withGaps = Arrays.asList(new Item(null), item("b", 200, 5, 9), item("x", 50, 1, null), item("a", 100, 1, 2));
        assertEquals("b a empty x", names(LoadedPosts.ordered(withGaps, LoadedOrder.MOST_COMMENTED, FAKE::postMedia, FAKE::gridPins, FAKE)));
    }

    @Test
    public void pinnedPostsStayFirst() {
        List<Item> withPins = Arrays.asList(pinned("p1", 900), pinned("p2", 800), item("b", 200, 5, 9), item("a", 100, 50, 1));
        assertEquals("p1 p2 a b", names(LoadedPosts.ordered(withPins, LoadedOrder.OLDEST, FAKE::postMedia, FAKE::gridPins, FAKE)));
        List<Item> laterPin = Arrays.asList(item("b", 200, 5, 9), pinned("p", 50), item("a", 100, 50, 1));
        assertEquals("only the leading ones count as pinned", "p a b",
                names(LoadedPosts.ordered(laterPin, LoadedOrder.OLDEST, FAKE::postMedia, FAKE::gridPins, FAKE)));
    }

    @Test
    public void aShortListStaysAsItIs() {
        List<Item> one = Collections.singletonList(item("a", 1, 1, 1));
        assertSame(one, LoadedPosts.ordered(one, LoadedOrder.OLDEST, FAKE::postMedia, FAKE::gridPins, FAKE));
        assertSame(null, LoadedPosts.ordered(null, LoadedOrder.OLDEST, FAKE::postMedia, FAKE::gridPins, FAKE));
    }

    @Test
    public void thePostsGridBuildsFromTheOrderPicked() {
        Settings.PROFILE_LOADED_ORDER.save(LoadedOrder.OLDEST);
        LoadedPosts.postsRebuilding(new Object());
        List<?> rows = LoadedPosts.posts(grid);
        assertNotSame(grid, rows);
        assertEquals("a b c d", names(rows));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(LoadedPosts.ORDERED + " 1"));
    }

    @Test
    public void pausedKeepsInstagramsOrder() {
        Settings.PROFILE_LOADED_ORDER.save(LoadedOrder.OLDEST);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(grid, LoadedPosts.posts(grid));
    }

    @Test
    public void aFailureKeepsInstagramsList() {
        LoadedPosts.choice = () -> LoadedOrder.OLDEST;
        LoadedPosts.reads = new LoadedPosts.Reads() {
            public Object postMedia(Object item) { throw new IllegalStateException("model moved"); }
            public Object reelMedia(Object item) { throw new IllegalStateException("model moved"); }
            public Long takenAt(Object media) { return null; }
            public Integer likes(Object media) { return null; }
            public Integer comments(Object media) { return null; }
            public List<?> gridPins(Object media) { return null; }
            public List<?> reelPins(Object media) { return null; }
        };
        assertSame(grid, LoadedPosts.posts(grid));
        assertSame(grid, LoadedPosts.reels(grid));
        assertTrue(HookStatus.report().toString().contains(LoadedPosts.ORDER));
    }

    @Test
    public void onlyAProfilesReelsTabIsPutInOrder() {
        LoadedPosts.choice = () -> LoadedOrder.OLDEST;
        LoadedPosts.reelsRebuilding(new Grid(LoadedPosts.REELS_TAB));
        assertEquals("a b c d", names(LoadedPosts.reels(grid)));

        LoadedPosts.reelsRebuilding(new Grid("audio_page"));
        assertSame("another screen's grid keeps its order", grid, LoadedPosts.reels(grid));

        assertSame("a grid that wasn't handed over keeps its order", grid, LoadedPosts.reels(grid));
        assertFalse(LoadedPosts.profileReels(null));
        assertTrue(LoadedPosts.profileReels(new Grid(LoadedPosts.REELS_TAB)));
    }

    /** The server's Most viewed ranking: an older reel first, the newer one with more views (#1263). */
    private final List<Item> mostViewed = Arrays.asList(
            reel("old", 100, 5000, null, null), reel("mid", 200, 900, null, null),
            reel("december", 900, 40000, null, null), reel("other", 300, 900, null, null));

    @Test
    public void mostViewedOnTheTabPutsTheLoadedReelsInOrderOfViews() {
        Settings.PROFILE_REEL_SORT.save(true);
        Grid tab = new Grid(LoadedPosts.REELS_TAB);
        LoadedPosts.reelsSorted(tab, Sort.SORT_BY_MOST_VIEWS);
        LoadedPosts.reelsRebuilding(tab);
        List<?> rows = LoadedPosts.reels(mostViewed);
        assertEquals("the most viewed first, a tie in the server's order", "december old mid other", names(rows));
        assertEquals("Instagram's list itself isn't changed", "old mid december other", names(mostViewed));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(LoadedPosts.BY_VIEWS + " 1"));

        LoadedPosts.reelsSorted(tab, Sort.SORT_BY_LATEST);
        LoadedPosts.reelsRebuilding(tab);
        assertSame("Latest keeps Instagram's order", mostViewed, LoadedPosts.reels(mostViewed));
    }

    @Test
    public void mostViewedKeepsTheServersRankingWithTheSwitchOffOrPaused() {
        Grid tab = new Grid(LoadedPosts.REELS_TAB);
        LoadedPosts.reelsSorted(tab, Sort.SORT_BY_MOST_VIEWS);
        LoadedPosts.reelsRebuilding(tab);
        assertSame("off to start", mostViewed, LoadedPosts.reels(mostViewed));

        Settings.PROFILE_REEL_SORT.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        LoadedPosts.reelsRebuilding(tab);
        assertSame(mostViewed, LoadedPosts.reels(mostViewed));
    }

    @Test
    public void onlyTheGridOfATabSortedByMostViewedIsPutInOrderOfViews() {
        LoadedPosts.sortOn = () -> true;
        Grid sorted = new Grid(LoadedPosts.REELS_TAB);
        Grid other = new Grid(LoadedPosts.REELS_TAB);
        LoadedPosts.reelsSorted(sorted, Sort.SORT_BY_MOST_VIEWS);
        LoadedPosts.reelsSorted(other, Sort.FILTER_BY_TRIALS);
        LoadedPosts.reelsRebuilding(other);
        assertSame("another profile's tab keeps its order", mostViewed, LoadedPosts.reels(mostViewed));
        LoadedPosts.reelsSorted(null, Sort.SORT_BY_MOST_VIEWS);
        LoadedPosts.reelsSorted(other, "SORT_BY_MOST_VIEWS");
        LoadedPosts.reelsRebuilding(other);
        assertSame("only the tab's own sort counts", mostViewed, LoadedPosts.reels(mostViewed));
        LoadedPosts.reelsRebuilding(sorted);
        assertEquals("december old mid other", names(LoadedPosts.reels(mostViewed)));
    }

    @Test
    public void theOrderPickedInHushgramComesFirst() {
        LoadedPosts.sortOn = () -> true;
        LoadedPosts.choice = () -> LoadedOrder.OLDEST;
        Grid tab = new Grid(LoadedPosts.REELS_TAB);
        LoadedPosts.reelsSorted(tab, Sort.SORT_BY_MOST_VIEWS);
        LoadedPosts.reelsRebuilding(tab);
        assertEquals("old mid other december", names(LoadedPosts.reels(mostViewed)));
    }

    @Test
    public void aReelsViewsAreItsPlaysElseItsInstagramPlaysElseItsViews() {
        List<Item> reels = Arrays.asList(
                reel("none", 1, null, null, null), reel("views", 2, null, null, 70), reel("ig", 3, null, 80, 1),
                reel("plays", 4, 60, 99, 99), new Item(null), reel("zero", 5, 0, null, null));
        assertEquals("ig views plays zero none empty", names(LoadedPosts.byViews(reels, FAKE::reelMedia, FAKE_VIEWS)));
    }

    @Test
    public void mostViewedRanksPinnedReelsWithTheRest() {
        Item pin = pinned("pin", 50);
        COUNTS.put(pin.post, new Integer[] {10, null, null});
        List<Item> reels = Arrays.asList(pin, reel("a", 1, 500, null, null));
        assertEquals("a pin", names(LoadedPosts.byViews(reels, FAKE::reelMedia, FAKE_VIEWS)));
        List<Item> one = Collections.singletonList(pin);
        assertSame(one, LoadedPosts.byViews(one, FAKE::reelMedia, FAKE_VIEWS));
    }
}
