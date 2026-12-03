/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Map;
import java.util.function.Function;
import java.util.function.ToIntFunction;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/**
 * Posts Instagram marks as suggestions on Following (#989): Start Home on Following takes one from an
 * account you don't follow out of Home's reads, Hide suggested posts takes it out at the feed item
 * helper, and the Following pages line counts what each filter took from Following.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class HomeMarkedSuggestionsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** A feed item's kind, as the helper's items carry one. */
    enum Kind { MEDIA }

    /** The feed picker's feed types, by the names Instagram gives them. */
    enum Feed { BLENDED, BLENDED_FOR_YOU, FOLLOWING, FAVORITES }

    /** A feed item carrying a post: what its author's friendship status says, its marks, and whether it's an ad. */
    static final class Item {
        final Kind kind = Kind.MEDIA;
        final int following;
        final String source;
        final int flag;
        final int sponsored;

        Item(int following, String source, int flag, int sponsored) {
            this.following = following;
            this.source = source;
            this.flag = flag;
            this.sponsored = sponsored;
        }
    }

    /** The two posts of #989: "Suggested for you" with a Follow button, from accounts you don't follow. */
    private static Item suggested() {
        return new Item(FeedSuggestions.NOT_FOLLOWING, "recommended_in_feed_recs", 1, 0);
    }

    private static Item friend() {
        return new Item(FeedSuggestions.FOLLOWING, "connected_following", 0, 0);
    }

    private int markReads;
    private final Function<Object, String> markOf = item -> {
        markReads++;
        Item post = (Item) item;
        return FeedSuggestions.markOf(post.source, post.flag);
    };
    private final ToIntFunction<Object> followingOf = item -> ((Item) item).following;
    private final ToIntFunction<Object> sponsoredOf = item -> ((Item) item).sponsored;

    @Before
    public void start() {
        clear();
        Settings.HIDE_SUGGESTED_POSTS.save(false);
        Settings.ONLY_FOLLOWING.save(false);
    }

    @After
    public void restore() {
        FeedSuggestions.homePageParsed();
        Settings.START_ON_FOLLOWING.resetToDefault();
        Settings.START_ON_FAVORITES.resetToDefault();
        Settings.ONLY_FOLLOWING.resetToDefault();
        Settings.HIDE_SUGGESTED_POSTS.resetToDefault();
        BaseSettings.DEBUG.resetToDefault();
        clear();
    }

    private void clear() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        FeedSuggestions.typesTookOut = false;
        FeedSuggestions.tookOut = false;
        FeedSuggestions.adsTookOut = false;
        FeedSuggestions.homePageLost = false;
        FeedSuggestions.homePageKeptMedia = false;
        FeedSuggestions.pageLostEverything = false;
        FeedSuggestions.pageLostEverythingAt = 0;
        HiddenAccounts.resetForTests();
        FollowingFeed.forgetStartForTests();
        ForYouFallback.resetForTests();
        HomeNextPage.pages = 0;
        HomeNextPage.shortPage = 0;
        HomeNextPage.shortPageAt = 0;
        HomeNextPage.decided = 0;
        HomeNextPage.chain = 0;
        HomeNextPage.waitingForOurs = false;
        HomeNextPage.capCounted = false;
        HomeNextPage.posted = false;
        HomeNextPage.latest = null;
        HomeNextPage.holdSince = 0;
        HomeNextPage.holdFeed = null;
        HookStatus.clear();
        FeedFilterCounters.clear();
    }

    /** Home's own read of [item], with every other switch's read standing in as "doesn't say". */
    private Object home(Object item) {
        return FeedSuggestions.homeItem(item, ignored -> FeedSuggestions.PHOTO, ignored -> 0, ignored -> null,
                ignored -> null, ignored -> FeedSuggestions.UNSAID, ignored -> null, ignored -> null, followingOf,
                markOf, sponsoredOf);
    }

    /** The feed item helper's read of [item], then Home's, as a page of Home's response reads each item. */
    private Object helperThenHome(Object item) {
        return home(FeedSuggestions.filter(item, markOf, followingOf, sponsoredOf));
    }

    /** A start on Following: Instagram just started, and Home asked for its remembered feed. */
    private static void startedOnFollowing() {
        FollowingFeed.forgetStartForTests();
        assertEquals(FollowingFeed.FOLLOWING, FollowingFeed.saved(null));
    }

    private static void request(String source) {
        HiddenAccounts.homeRequest(Map.of(HiddenAccounts.PAGINATION_SOURCE, source));
    }

    private static String report() {
        return String.join("\n", FeedFilterCounters.report());
    }

    private static String status() {
        return String.join("\n", HookStatus.report());
    }

    /** #989 as reported: Start Home on Following on, Only accounts you follow off, the two posts first on Following's first page. */
    @Test
    public void startOnFollowingTakesMarkedPostsOffFollowingsFirstPage() {
        Settings.START_ON_FOLLOWING.save(true);
        startedOnFollowing();
        request(HiddenAccounts.FOLLOWING_SOURCE);
        FeedSuggestions.homePageStarts();
        assertNull(home(suggested()));
        assertNull(home(new Item(FeedSuggestions.NOT_FOLLOWING, "explore_unconnected", 0, 0)));
        Item post = friend();
        assertSame(post, home(post));
        FeedSuggestions.homePageParsed();

        assertTrue(FeedSuggestions.typesTookOut);
        assertTrue(status(), status().contains(FeedSuggestions.MARKED_REMOVED + " 2"));
        assertTrue(report(), report().contains(FeedSuggestions.FOLLOWING_ROUTE + ": 1 lists, 3 items, 2 removed"));
        assertTrue(report(), report().contains("Removed: " + FeedSuggestions.MARKED_SUGGESTION + " 2"));
        assertTrue(report(), report().contains(FeedSuggestions.TYPES_ROUTE + ": "));
    }

    /** Before Home's first request names a source, the feed it started on says which feed the posts are for. */
    @Test
    public void withNoSourceYetTheFeedHomeStartedOnCounts() {
        Settings.START_ON_FOLLOWING.save(true);
        startedOnFollowing();
        assertNull(home(suggested()));
        assertNull("is_ayf_media alone is a mark", home(new Item(FeedSuggestions.NOT_FOLLOWING, null, 1, 0)));
    }

    /** Only Start Home on Following does it: with the switch off, Following keeps the posts and reads no mark. */
    @Test
    public void offKeepsMarkedPosts() {
        Settings.START_ON_FOLLOWING.save(false);
        FollowingFeed.saved("FOLLOWING");
        request(HiddenAccounts.FOLLOWING_SOURCE);
        Item post = suggested();
        assertSame(post, home(post));
        assertEquals(0, markReads);
        assertFalse(FeedSuggestions.typesTookOut);
    }

    /** For you keeps every post, a stale Following source or a remembered Following notwithstanding. */
    @Test
    public void forYouKeepsMarkedPosts() {
        Settings.START_ON_FOLLOWING.save(true);
        startedOnFollowing();
        request(HiddenAccounts.FOLLOWING_SOURCE);
        FollowingFeed.picked(Feed.BLENDED_FOR_YOU);
        Item post = suggested();
        assertSame("For you picked since the start", post, home(post));

        startedOnFollowing();
        request("homecoming_all");
        assertSame("a page asked for with For you's source", post, home(post));
        assertEquals(0, markReads);
    }

    /** Favorites holds only accounts you picked, and keeps what it shows. */
    @Test
    public void favoritesKeepsMarkedPosts() {
        Settings.START_ON_FOLLOWING.save(true);
        startedOnFollowing();
        request(HiddenAccounts.FAVORITES);
        Item post = suggested();
        assertSame(post, home(post));
        FollowingFeed.picked(Feed.FAVORITES);
        HiddenAccounts.homeRequest(Map.of());
        assertSame(post, home(post));
    }

    /**
     * A request for the top of Home as 457's builder makes it, with nothing in it yet: the source
     * check, the remembered feed flag, the saved feed [savedName], and that feed's paging source.
     */
    private static void builderRequest(String savedName) {
        assertTrue(FollowingFeed.savedFeedWins(new java.util.HashMap<>(), 1));
        assertTrue(FollowingFeed.flag(0));
        String feed = FollowingFeed.saved(savedName);
        request(feed.toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * #643 with #989's switches as the emulator had them, Start Home on Following and Start Home
     * on Favorites on, For you picked before the start: Home starts on Favorites, which keeps what
     * it shows, and Following picked at the top of Home since gets #989's filter.
     */
    @Test
    public void aStartOnFavoritesKeepsMarkedPostsAndFollowingPickedTakesThemOut() {
        Settings.START_ON_FOLLOWING.save(true);
        Settings.START_ON_FAVORITES.save(true);
        FollowingFeed.activityCreated();
        assertEquals("For you was picked before this start", FollowingFeed.FOLLOWING, FollowingFeed.saved("BLENDED_FOR_YOU"));
        builderRequest("BLENDED_FOR_YOU");
        FeedSuggestions.homePageStarts();
        Item post = suggested();
        assertSame("Favorites keeps it", post, home(post));
        FeedSuggestions.homePageParsed();
        assertFalse(report(), report().contains(FeedSuggestions.FOLLOWING_ROUTE));

        FollowingFeed.picked(Feed.FOLLOWING);
        builderRequest("FOLLOWING");
        FeedSuggestions.homePageStarts();
        assertNull("Following picked since", home(suggested()));
        FeedSuggestions.homePageParsed();
        assertTrue(report(), report().contains(FeedSuggestions.FOLLOWING_ROUTE + ": 1 lists, 1 items, 1 removed"));
    }

    /** An ad stays for Hide ads, and so do a followed author, an author that doesn't say, and an unmarked post. */
    @Test
    public void adsFollowedUnsaidAndUnmarkedPostsStay() {
        Settings.START_ON_FOLLOWING.save(true);
        startedOnFollowing();
        request(HiddenAccounts.FOLLOWING_SOURCE);
        Item ad = new Item(FeedSuggestions.NOT_FOLLOWING, "recommended_in_feed_recs", 1, 1);
        assertSame(ad, home(ad));
        Item followed = new Item(FeedSuggestions.FOLLOWING, "recommended_in_feed_recs", 1, 0);
        assertSame(followed, home(followed));
        Item unsaid = new Item(FeedSuggestions.UNSAID, "recommended_in_feed_recs", 1, 0);
        assertSame(unsaid, home(unsaid));
        Item unmarked = new Item(FeedSuggestions.NOT_FOLLOWING, "connected_following", 0, 0);
        assertSame("Only accounts you follow's job, and it's off", unmarked, home(unmarked));
        assertFalse(FeedSuggestions.typesTookOut);
    }

    /** The debug line names the mark, and nothing about the post or its author. */
    @Test
    public void theDebugLineNamesTheMark() {
        BaseSettings.DEBUG.save(true);
        LogBufferManager.clearLogBuffer();
        Settings.START_ON_FOLLOWING.save(true);
        startedOnFollowing();
        request(HiddenAccounts.FOLLOWING_SOURCE);
        assertNull(home(suggested()));
        String log = LogBufferManager.buildExportText();
        assertTrue(log, log.contains("Feed suggestions: took a post marked as a suggestion (inventory source "
                + "recommended_in_feed_recs) from an account you don't follow out of Following"));
    }

    /** Instagram's own unconnected sources, and any other it names as a recommendation or unconnected, are marks. */
    @Test
    public void marksAreInstagramsUnconnectedSourcesAndTheAyfFlag() {
        for (String source : FeedSuggestions.UNCONNECTED_SOURCES) {
            assertEquals(source, "inventory source " + source, FeedSuggestions.markOf(source, 0));
        }
        assertEquals("inventory source recommended_something_new", FeedSuggestions.markOf("recommended_something_new", 0));
        assertEquals("inventory source coauthored_post_unconnected", FeedSuggestions.markOf("coauthored_post_unconnected", 0));
        for (String connected : new String[] {"connected_following", "media_or_ad", "user_connected", "", null}) {
            assertNull(connected, FeedSuggestions.markOf(connected, 0));
            assertEquals(connected, "is_ayf_media", FeedSuggestions.markOf(connected, 1));
        }
    }

    /** Hide suggested posts takes a marked post out at the feed item helper on Following, Start Home on Following or not. */
    @Test
    public void hideSuggestedPostsTakesMarkedPostsOffAPageOfFollowing() {
        Settings.START_ON_FOLLOWING.save(false);
        Settings.HIDE_SUGGESTED_POSTS.save(true);
        FollowingFeed.picked(Feed.FOLLOWING);
        request(HiddenAccounts.FOLLOWING_SOURCE);
        FeedSuggestions.homePageStarts();
        assertNull(helperThenHome(suggested()));
        Item post = friend();
        assertSame(post, helperThenHome(post));
        FeedSuggestions.homePageParsed();

        assertTrue(FeedSuggestions.tookOut);
        assertTrue(FeedSuggestions.homePageLost);
        assertTrue(status(), status().contains(FeedSuggestions.MARKED_REMOVED + " 1"));
        String suggestions = FeedSuggestions.ROUTE + ": 0 lists, 0 items, 1 removed. Last reason: "
                + FeedSuggestions.MARKED_SUGGESTION;
        assertTrue(report(), report().contains(suggestions));
        assertTrue(report(), report().contains("Kinds: " + FeedSuggestions.MARKED_SUGGESTION + " 1"));
        assertTrue(report(), report().contains(FeedSuggestions.FOLLOWING_ROUTE + ": 1 lists, 2 items, 1 removed"));
    }

    /** With the switch off a marked post on Following is still counted as seen, and kept. */
    @Test
    public void theSwitchOffCountsAndKeeps() {
        Settings.HIDE_SUGGESTED_POSTS.save(false);
        FollowingFeed.picked(Feed.FOLLOWING);
        request(HiddenAccounts.FOLLOWING_SOURCE);
        FeedSuggestions.homePageStarts();
        Item post = suggested();
        assertSame(post, FeedSuggestions.filter(post, markOf, followingOf, sponsoredOf));
        assertTrue(report(), report().contains("Kinds: " + FeedSuggestions.MARKED_SUGGESTION + " 1"));
        assertFalse(FeedSuggestions.tookOut);
    }

    /** Outside a page of Home (Explore's chain, the shop and ad feeds) and on For you, the helper reads no mark. */
    @Test
    public void theHelperLeavesOtherFeedsAlone() {
        Settings.HIDE_SUGGESTED_POSTS.save(true);
        FollowingFeed.picked(Feed.FOLLOWING);
        request(HiddenAccounts.FOLLOWING_SOURCE);
        Item post = suggested();
        assertSame("no page of Home", post, FeedSuggestions.filter(post, markOf, followingOf, sponsoredOf));

        FollowingFeed.picked(Feed.BLENDED_FOR_YOU);
        request("homecoming_all");
        FeedSuggestions.homePageStarts();
        assertSame("For you", post, FeedSuggestions.filter(post, markOf, followingOf, sponsoredOf));
        assertEquals(0, markReads);

        FollowingFeed.picked(Feed.FOLLOWING);
        request(HiddenAccounts.FOLLOWING_SOURCE);
        Item ad = new Item(FeedSuggestions.NOT_FOLLOWING, "recommended_in_feed_recs", 1, 1);
        assertSame("an ad", ad, FeedSuggestions.filter(ad, markOf, followingOf, sponsoredOf));
        assertFalse(FeedSuggestions.tookOut);
    }

    /** The Following pages line counts what each filter took from Following: ads and Hide the home feed here. */
    @Test
    public void followingPagesCountWhatEachFilterTook() {
        FollowingFeed.picked(Feed.FOLLOWING);
        request(HiddenAccounts.FOLLOWING_SOURCE);
        FeedSuggestions.homePageStarts();
        FeedSuggestions.adTakenOut();
        assertNull(HomeFeed.filter(friend(), () -> true));
        FeedSuggestions.homePageParsed();
        assertTrue(report(), report().contains(FeedSuggestions.FOLLOWING_ROUTE + ": 1 lists, "));
        assertTrue(report(), report().contains("Removed: " + FeedSuggestions.AD + " 1, " + HomeFeed.HOME_HIDDEN + " 1"));

        FeedFilterCounters.clear();
        FollowingFeed.picked(Feed.BLENDED_FOR_YOU);
        request("homecoming_all");
        FeedSuggestions.homePageStarts();
        FeedSuggestions.adTakenOut();
        FeedSuggestions.homePageParsed();
        assertFalse("For you's pages aren't Following's", report().contains(FeedSuggestions.FOLLOWING_ROUTE));
    }

    /**
     * #989 on the emulator: after a restart the marked post went from Home's store of the last run,
     * with no page being parsed, and the first page lost only an ad. Following pages counts both.
     */
    @Test
    public void aMarkedPostFromHomesStoreCountsOnFollowingPages() {
        Settings.START_ON_FOLLOWING.save(true);
        startedOnFollowing();
        request(HiddenAccounts.FOLLOWING_SOURCE);
        assertNull("from Home's store", home(suggested()));
        FeedSuggestions.homePageStarts();
        FeedSuggestions.adTakenOut();
        Item post = friend();
        assertSame(post, home(post));
        FeedSuggestions.homePageParsed();

        assertTrue(report(), report().contains(FeedSuggestions.FOLLOWING_ROUTE + ": 1 lists, 2 items, 2 removed"));
        assertTrue(report(), report().contains("Removed: " + FeedSuggestions.AD + " 1, "
                + FeedSuggestions.MARKED_SUGGESTION + " 1"));
        assertTrue(report(), report().contains(FeedSuggestions.TYPES_ROUTE + ": 0 lists, 0 items, 1 removed"));
    }

    /** Hide the home feed and Home's other own reads count on Following pages from Home's store too, never on For you. */
    @Test
    public void homesOwnRemovalsFromItsStoreCountOnFollowingOnly() {
        FollowingFeed.picked(Feed.FOLLOWING);
        request(HiddenAccounts.FOLLOWING_SOURCE);
        assertNull(HomeFeed.filter(friend(), () -> true));
        assertTrue(report(), report().contains(FeedSuggestions.FOLLOWING_ROUTE + ": 0 lists, 0 items, 1 removed. Last reason: "
                + HomeFeed.HOME_HIDDEN));

        FeedFilterCounters.clear();
        FollowingFeed.picked(Feed.BLENDED_FOR_YOU);
        request("homecoming_all");
        assertNull(HomeFeed.filter(friend(), () -> true));
        Settings.START_ON_FOLLOWING.save(true);
        Item post = suggested();
        assertSame(post, home(post));
        assertFalse("For you's store isn't Following's", report().contains(FeedSuggestions.FOLLOWING_ROUTE));

        FollowingFeed.picked(Feed.FOLLOWING);
        request(HiddenAccounts.FOLLOWING_SOURCE);
        assertSame("outside a page the feed item helper can't tell Home's store from Explore", post,
                FeedSuggestions.filter(post, markOf, followingOf, sponsoredOf));
        FeedSuggestions.adTakenOut();
        assertFalse(report(), report().contains(FeedSuggestions.FOLLOWING_ROUTE));
    }

    /** As built, with no patch to fill them, the mark stubs read nothing and the real reads keep every post. */
    @Test
    public void asBuiltTheRealReadsKeepEveryPost() {
        Settings.START_ON_FOLLOWING.save(true);
        Settings.HIDE_SUGGESTED_POSTS.save(true);
        startedOnFollowing();
        request(HiddenAccounts.FOLLOWING_SOURCE);
        Item post = suggested();
        assertNull(FeedSuggestions.inventorySource(post));
        assertEquals(0, FeedSuggestions.suggestedFlag(post));
        assertNull(FeedSuggestions.suggestionMark(post));
        FeedSuggestions.homePageStarts();
        assertSame(post, FeedSuggestions.homeItem(FeedSuggestions.filter(post)));
    }
}
