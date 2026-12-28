/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Which posts of a page of Home Post priority puts first, and that everything else keeps Instagram's order (#1279). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PostPriorityTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final long NOW = 1_800_000_000_000L;
    private static final long HOUR = 60L * 60 * 1000;

    /** A post: who posted it, when (milliseconds), whether you liked it, whether it's an ad, and its id. */
    private static final class Post {
        final String account;
        final long postedMs;
        final boolean liked;
        final boolean ad;
        final String id;

        Post(String account, long postedMs, boolean liked, boolean ad, String id) {
            this.account = account;
            this.postedMs = postedMs;
            this.liked = liked;
            this.ad = ad;
            this.id = id;
        }
    }

    /** A feed item: a post of its own, or a row that isn't one (null). */
    private static final class Item {
        final Post post;
        final String label;

        Item(String label, Post post) {
            this.label = label;
            this.post = post;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private static final PostPriority.Reader READER = new PostPriority.Reader() {
        @Override
        public Object post(Object item) {
            return ((Item) item).post;
        }

        @Override
        public boolean ad(Object post) {
            return ((Post) post).ad;
        }

        @Override
        public String account(Object post) {
            return ((Post) post).account;
        }

        @Override
        public Long postedAt(Object post) {
            return ((Post) post).postedMs / 1000;
        }

        @Override
        public boolean likedIt(Object post) {
            return ((Post) post).liked;
        }

        @Override
        public String id(Object post) {
            return ((Post) post).id;
        }
    };

    /** The posts put first, in memory. */
    private static final class Remembered implements PostPriority.Memory {
        final Set<String> ids = new HashSet<>();

        @Override
        public boolean moved(String id) {
            return ids.contains(id);
        }

        @Override
        public void remember(Map<String, Long> posts, long now) {
            ids.addAll(posts.keySet());
        }
    }

    private final Remembered memory = new Remembered();
    private final Supplier<String> forYou = () -> FeedSuggestions.FOR_YOU_FEED;

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.POST_PRIORITY.save(true);
        Settings.POST_PRIORITY_ACCOUNTS.save("zed\nann");
        HookStatus.clear();
    }

    @After
    public void restore() {
        Settings.POST_PRIORITY.resetToDefault();
        Settings.POST_PRIORITY_ACCOUNTS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    private static Item post(String label, String account, long ageMs) {
        return new Item(label, new Post(account, NOW - ageMs, false, false, label));
    }

    private List<Object> order(List<Object> page) {
        return PostPriority.orderWith(page, PostPriority::accountsWhenOn, READER, NOW, memory, forYou);
    }

    @Test
    public void newPostsFromListedAccountsGoFirstInTheListsOrder() {
        Item other = post("other", "someone", HOUR);
        Item ann = post("ann", "ann", 2 * HOUR);
        Item ad = new Item("ad", new Post("zed", NOW - HOUR, false, true, "ad"));
        Item suggestions = new Item("suggestions", null);
        Item zed = post("zed", "Zed", 3 * HOUR);
        Item last = post("last", "someone", 4 * HOUR);
        List<Object> page = new ArrayList<>(Arrays.<Object>asList(other, ann, ad, suggestions, zed, last));

        List<Object> ordered = order(page);

        // The ad and the row that isn't a post keep their slots; the posts fill the others, zed and ann first.
        assertEquals(Arrays.<Object>asList(zed, ann, ad, suggestions, other, last), ordered);
        assertNotSame(page, ordered);
        assertTrue(ordered instanceof ArrayList);
        assertEquals(new HashSet<>(Arrays.asList("zed", "ann")), memory.ids);
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(PostPriority.MOVED));
    }

    @Test
    public void oldLikedAndAlreadyMovedPostsKeepTheirPlace() {
        Item other = post("other", "someone", HOUR);
        Item old = post("old", "zed", PostPriority.NEW_FOR_MS + HOUR);
        Item liked = new Item("liked", new Post("ann", NOW - HOUR, true, false, "liked"));
        Item moved = post("moved", "zed", HOUR);
        memory.ids.add("moved");
        List<Object> page = new ArrayList<>(Arrays.<Object>asList(other, old, liked, moved));

        assertSame(page, order(page));
        assertEquals(Arrays.<Object>asList(other, old, liked, moved), page);
    }

    @Test
    public void aPostIsPutFirstOnce() {
        Item other = post("other", "someone", HOUR);
        Item zed = post("zed", "zed", HOUR);
        List<Object> first = order(new ArrayList<>(Arrays.<Object>asList(other, zed)));
        assertEquals(Arrays.<Object>asList(zed, other), first);

        List<Object> again = new ArrayList<>(Arrays.<Object>asList(other, zed));
        assertSame(again, order(again));
    }

    @Test
    public void followingFavoritesAndTheSwitchOffKeepTheirOrder() {
        Item other = post("other", "someone", HOUR);
        Item zed = post("zed", "zed", HOUR);
        List<Object> page = new ArrayList<>(Arrays.<Object>asList(other, zed));

        assertSame(page, PostPriority.orderWith(page, PostPriority::accountsWhenOn, READER, NOW, memory, () -> FollowingFeed.FOLLOWING));
        assertSame(page, PostPriority.orderWith(page, PostPriority::accountsWhenOn, READER, NOW, memory, () -> FollowingFeed.FAVORITES));
        Settings.POST_PRIORITY.save(false);
        assertSame(page, order(page));
        Settings.POST_PRIORITY.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(page, order(page));
        PauseForTests.resume();
        Settings.POST_PRIORITY_ACCOUNTS.save("");
        assertSame(page, order(page));
        assertTrue(memory.ids.isEmpty());
    }

    @Test
    public void theStoredPostsOutliveARestartUntilTheyreNoLongerNew() {
        SharedPreferences file = RuntimeEnvironment.getApplication()
                .getSharedPreferences(PostPriority.FILE, Context.MODE_PRIVATE);
        file.edit().clear().commit();
        Map<String, Long> posts = new LinkedHashMap<>();
        posts.put("fresh", NOW - HOUR);
        posts.put("stale", NOW - PostPriority.NEW_FOR_MS - HOUR);
        new PostPriority.StoredMemory(file).remember(posts, NOW);

        PostPriority.StoredMemory restarted = new PostPriority.StoredMemory(file);
        assertTrue(restarted.moved("fresh"));
        assertFalse(restarted.moved("stale"));
        file.edit().clear().commit();
    }
}
