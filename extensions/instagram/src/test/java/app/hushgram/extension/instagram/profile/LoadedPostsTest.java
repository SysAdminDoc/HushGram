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
import java.util.List;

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
        LoadedPosts.reads = FAKE;
        HookStatus.clear();
    }

    @After
    public void restore() {
        LoadedPosts.reads = LoadedPosts.NATIVE;
        LoadedPosts.choice = LoadedPosts::chosen;
        Settings.PROFILE_LOADED_ORDER.resetToDefault();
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
}
