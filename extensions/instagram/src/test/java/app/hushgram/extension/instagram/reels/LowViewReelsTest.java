/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Which reels a page keeps by their numbers (views, likes, likes and comments for their views,
 * length and age), the order Newest first puts them in, Home's posts judged by the same numbers, and
 * that the page comes back as it came whenever the hook can't decide.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class LowViewReelsTest {
    /** Now, for the age rule: a fixed time in seconds since 1970. */
    private static final long NOW = 1_800_000_000L;
    private static final long DAY = 86_400L;

    /** A reel's post: its counts (or none), length, post time and whether its author is followed. */
    static final class Post {
        final long views;
        final long likes;
        final boolean followed;
        long comments = LowViewReels.NO_COUNT;
        long shares = LowViewReels.NO_COUNT;
        long saves = LowViewReels.NO_COUNT;
        double seconds = LowViewReels.NO_SECONDS;
        long postedAt = LowViewReels.NO_COUNT;

        Post(long views, long likes, boolean followed) {
            this.views = views;
            this.likes = likes;
            this.followed = followed;
        }
    }

    /** A Reels item carrying a post, which can be null. */
    static final class Clip {
        final Post post;

        Clip(Post post) {
            this.post = post;
        }

        Clip comments(long count) {
            post.comments = count;
            return this;
        }

        Clip shares(long count) {
            post.shares = count;
            return this;
        }

        Clip saves(long count) {
            post.saves = count;
            return this;
        }

        Clip seconds(double length) {
            post.seconds = length;
            return this;
        }

        Clip posted(long at) {
            post.postedAt = at;
            return this;
        }

        @Override
        public String toString() {
            return post == null ? "empty clip" : "clip " + post.views + "/" + post.likes + " at " + post.postedAt;
        }
    }

    static class Reader implements LowViewReels.Reader {
        final AtomicInteger reads = new AtomicInteger();

        @Override
        public Object media(Object item) {
            reads.incrementAndGet();
            return item instanceof Clip ? ((Clip) item).post : null;
        }

        @Override
        public long views(Object media) {
            return ((Post) media).views;
        }

        @Override
        public long likes(Object media) {
            return ((Post) media).likes;
        }

        @Override
        public boolean followed(Object media) {
            return ((Post) media).followed;
        }

        @Override
        public long comments(Object media) {
            return ((Post) media).comments;
        }

        @Override
        public long shares(Object media) {
            return ((Post) media).shares;
        }

        @Override
        public long saves(Object media) {
            return ((Post) media).saves;
        }

        @Override
        public double seconds(Object media) {
            return ((Post) media).seconds;
        }

        @Override
        public long postedAt(Object media) {
            return ((Post) media).postedAt;
        }
    }

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final Reader reader = new Reader();
    private static final String REELS_TAB = "clips_viewer_clips_tab";

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.HIDE_LOW_VIEW_REELS.save(true);
        Settings.MIN_REEL_VIEWS.save(1000);
        Settings.MIN_REEL_LIKES.save(10);
        HookStatus.clear();
        FeedFilterCounters.clear();
    }

    @After
    public void restore() {
        Settings.HIDE_LOW_VIEW_REELS.resetToDefault();
        Settings.MIN_REEL_VIEWS.resetToDefault();
        Settings.MIN_REEL_LIKES.resetToDefault();
        Settings.MAX_REEL_VIEWS.resetToDefault();
        Settings.MAX_REEL_LIKES.resetToDefault();
        Settings.MIN_REEL_COMMENTS.resetToDefault();
        Settings.MAX_REEL_COMMENTS.resetToDefault();
        Settings.MIN_REEL_SHARES.resetToDefault();
        Settings.MAX_REEL_SHARES.resetToDefault();
        Settings.MIN_REEL_SAVES.resetToDefault();
        Settings.MAX_REEL_SAVES.resetToDefault();
        Settings.MIN_REEL_LIKES_PER_1000.resetToDefault();
        Settings.MIN_REEL_COMMENTS_PER_1000.resetToDefault();
        Settings.MIN_REEL_SECONDS.resetToDefault();
        Settings.MAX_REEL_SECONDS.resetToDefault();
        Settings.MAX_REEL_AGE_DAYS.resetToDefault();
        Settings.REELS_NEWEST_FIRST.resetToDefault();
        Settings.HIDE_LOW_VIEW_HOME.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        FeedFilterCounters.clear();
    }

    private List<?> page(List<?> items, String module) {
        return LowViewReels.page(items, module, reader, LowViewReels::rulesWhenOn, () -> NOW);
    }

    /** A reel judged by its views alone: its likes are far over any minimum. */
    private static Clip clip(long views, boolean followed) {
        return clip(views, 1_000_000, followed);
    }

    private static Clip clip(long views, long likes, boolean followed) {
        return new Clip(new Post(views, likes, followed));
    }

    /** A reel inside the default numbers, to be judged by the one number a test sets. */
    private static Clip fine() {
        return clip(50_000, false);
    }

    private static String report() {
        return FeedFilterCounters.report().toString();
    }

    @Test
    public void belowTheLineGoesAndTheLineStays() {
        Clip low = clip(999, false);
        Clip line = clip(1000, false);
        Clip high = clip(50_000, false);
        List<?> kept = page(Arrays.asList(low, line, high), REELS_TAB);
        assertEquals(Arrays.asList(line, high), kept);
        assertTrue(HookStatus.missing(FamilyNames.LOW_VIEW_REELS).toString(),
                HookStatus.missing(FamilyNames.LOW_VIEW_REELS).isEmpty());
        assertTrue(report().contains(LowViewReels.BELOW));
    }

    @Test
    public void aReelWithNoCountAndAFollowedAuthorStay() {
        Clip none = clip(LowViewReels.NO_COUNT, false);
        Clip followed = clip(3, true);
        Clip low = clip(3, false);
        assertEquals(Arrays.asList(none, followed), page(Arrays.asList(none, followed, low), REELS_TAB));
        String report = report();
        assertTrue(report, report.contains(LowViewReels.NO_VIEWS));
        assertTrue(report, report.contains(LowViewReels.FOLLOWED));
    }

    @Test
    public void unknownItemsAndNullsStayInPlace() {
        Clip low = clip(1, false);
        Clip high = clip(5000, false);
        Object other = "not a reels item";
        Clip empty = new Clip(null);
        assertEquals(Arrays.asList(null, other, empty, high), page(Arrays.asList(null, other, low, empty, high), REELS_TAB));
        assertTrue(report().contains(LowViewReels.NOT_A_REEL));
    }

    @Test
    public void onlyTheReelsTabIsFiltered() {
        List<?> items = Arrays.asList(clip(1, false), clip(9999, false));
        assertSame(items, page(items, "clips_viewer_clips_profile"));
        assertSame(items, page(items, "clips_viewer_direct"));
        assertSame(items, page(items, null));
    }

    @Test
    public void aPageOfOnlyLowReelsIsKeptWhole() {
        List<?> items = Arrays.asList(clip(1, false), clip(2, false));
        assertSame(items, page(items, REELS_TAB));
        assertTrue(report().contains(LowViewReels.PAGE_KEPT));
    }

    @Test
    public void offPausedAndUnreadyKeepEveryReel() {
        List<?> items = Arrays.asList(clip(1, false), clip(9999, false));
        Settings.HIDE_LOW_VIEW_REELS.save(false);
        assertSame(items, page(items, REELS_TAB));
        Settings.HIDE_LOW_VIEW_REELS.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(items, page(items, REELS_TAB));
        PauseForTests.resume();
        assertEquals(1, page(items, REELS_TAB).size());
    }

    @Test
    public void aNullPageAndAFailingReaderAreHarmless() {
        assertEquals(null, LowViewReels.page(null, REELS_TAB));
        List<?> items = Arrays.asList(clip(1, false), clip(9999, false));
        LowViewReels.Reader broken = new Reader() {
            @Override
            public long views(Object media) {
                throw new IllegalStateException("boom");
            }
        };
        assertSame(items, LowViewReels.page(items, REELS_TAB, broken,
                () -> new LowViewReels.Rules().minViews(1000).minLikes(10), () -> NOW));
    }

    @Test
    public void fewLikesGoWhetherOrNotThereIsAViewCount() {
        Clip noViewsFewLikes = clip(LowViewReels.NO_COUNT, 9, false);
        Clip noViewsLikesOnTheLine = clip(LowViewReels.NO_COUNT, 10, false);
        Clip manyViewsFewLikes = clip(50_000, 2, false);
        Clip both = clip(50_000, 400, false);
        List<?> kept = page(Arrays.asList(noViewsFewLikes, noViewsLikesOnTheLine, manyViewsFewLikes, both), REELS_TAB);
        assertEquals(Arrays.asList(noViewsLikesOnTheLine, both), kept);
        String report = report();
        assertTrue(report, report.contains(LowViewReels.FEW_LIKES));
        assertTrue(report, report.contains(LowViewReels.NO_VIEWS));
    }

    @Test
    public void noLikeCountAndAFollowedAuthorKeepAReel() {
        Clip noCounts = clip(LowViewReels.NO_COUNT, LowViewReels.NO_COUNT, false);
        Clip followed = clip(LowViewReels.NO_COUNT, 1, true);
        Clip fewLikes = clip(LowViewReels.NO_COUNT, 1, false);
        assertEquals(Arrays.asList(noCounts, followed), page(Arrays.asList(noCounts, followed, fewLikes), REELS_TAB));
        String report = report();
        assertTrue(report, report.contains(LowViewReels.NO_LIKES));
        assertTrue(report, report.contains(LowViewReels.FOLLOWED));
    }

    @Test
    public void zeroLikesLeavesLikesAlone() {
        Settings.MIN_REEL_LIKES.save(0);
        List<?> items = Arrays.asList(clip(LowViewReels.NO_COUNT, 1, false), clip(50_000, 0, false),
                clip(LowViewReels.NO_COUNT, LowViewReels.NO_COUNT, false));
        assertSame(items, page(items, REELS_TAB));
        String report = report();
        assertFalse(report, report.contains(LowViewReels.NO_LIKES));
        assertFalse(report, report.contains(LowViewReels.FEW_LIKES));
    }

    @Test
    public void viewsAndLikesBothCountTowardAWholePage() {
        Clip fewViews = clip(5, false);
        Clip fewLikes = clip(LowViewReels.NO_COUNT, 3, false);
        List<?> items = Arrays.asList(fewViews, fewLikes);
        assertSame(items, page(items, REELS_TAB));
        assertTrue(report().contains(LowViewReels.PAGE_KEPT));
    }

    @Test
    public void theLikesMinimumDefaultsToTenAndCanBeZero() {
        Settings.MIN_REEL_LIKES.resetToDefault();
        assertEquals(10, (int) Settings.MIN_REEL_LIKES.get());
        Settings.MIN_REEL_LIKES.save(-5);
        assertEquals(0, (int) Settings.MIN_REEL_LIKES.get());
        Settings.HIDE_LOW_VIEW_REELS.save(false);
        Settings.MIN_REEL_LIKES.save(50);
        assertNull("off, nothing is judged", LowViewReels.rulesWhenOn());
    }

    @Test
    public void theMinimumDefaultsToAThousandAndCanBeZero() {
        Settings.MIN_REEL_VIEWS.resetToDefault();
        assertEquals(1000, (int) Settings.MIN_REEL_VIEWS.get());
        Settings.MIN_REEL_VIEWS.save(-3);
        assertEquals(0, (int) Settings.MIN_REEL_VIEWS.get());
    }

    @Test
    public void theNewNumbersStartAtZeroAndStayInRange() {
        assertEquals(0, (int) Settings.MAX_REEL_VIEWS.get());
        assertEquals(0, (int) Settings.MIN_REEL_LIKES_PER_1000.get());
        assertEquals(0, (int) Settings.MIN_REEL_COMMENTS_PER_1000.get());
        assertEquals(0, (int) Settings.MIN_REEL_SECONDS.get());
        assertEquals(0, (int) Settings.MAX_REEL_SECONDS.get());
        assertEquals(0, (int) Settings.MAX_REEL_AGE_DAYS.get());
        assertFalse(Settings.REELS_NEWEST_FIRST.get());
        assertFalse(Settings.HIDE_LOW_VIEW_HOME.get());
        Settings.MIN_REEL_LIKES_PER_1000.save(5000);
        assertEquals(1000, (int) Settings.MIN_REEL_LIKES_PER_1000.get());
        Settings.MAX_REEL_SECONDS.save(1_000_000);
        assertEquals(86_400, (int) Settings.MAX_REEL_SECONDS.get());
        Settings.MAX_REEL_AGE_DAYS.save(99_999);
        assertEquals(3650, (int) Settings.MAX_REEL_AGE_DAYS.get());
    }

    @Test
    public void theRulesReadEverySetting() {
        Settings.MAX_REEL_VIEWS.save(2);
        Settings.MIN_REEL_LIKES_PER_1000.save(3);
        Settings.MIN_REEL_COMMENTS_PER_1000.save(4);
        Settings.MIN_REEL_SECONDS.save(5);
        Settings.MAX_REEL_SECONDS.save(6);
        Settings.MAX_REEL_AGE_DAYS.save(7);
        Settings.REELS_NEWEST_FIRST.save(true);
        Settings.MAX_REEL_LIKES.save(11);
        Settings.MIN_REEL_COMMENTS.save(12);
        Settings.MAX_REEL_COMMENTS.save(13);
        Settings.MIN_REEL_SHARES.save(14);
        Settings.MAX_REEL_SHARES.save(15);
        Settings.MIN_REEL_SAVES.save(16);
        Settings.MAX_REEL_SAVES.save(17);
        LowViewReels.Rules rules = LowViewReels.rulesWhenOn();
        assertNotNull(rules);
        assertEquals(1000, rules.minViews);
        assertEquals(2, rules.maxViews);
        assertEquals(10, rules.minLikes);
        assertEquals(11, rules.maxLikes);
        assertEquals(12, rules.minComments);
        assertEquals(13, rules.maxComments);
        assertEquals(14, rules.minShares);
        assertEquals(15, rules.maxShares);
        assertEquals(16, rules.minSaves);
        assertEquals(17, rules.maxSaves);
        assertEquals(3, rules.likesPerThousand);
        assertEquals(4, rules.commentsPerThousand);
        assertEquals(5, rules.shortest);
        assertEquals(6, rules.longest);
        assertEquals(7, rules.maxAgeDays);
        assertTrue(rules.newestFirst);
    }

    @Test
    public void everyNumberAtZeroLeavesThePageAlone() {
        Settings.MIN_REEL_VIEWS.save(0);
        Settings.MIN_REEL_LIKES.save(0);
        List<?> items = Arrays.asList(clip(1, 0, false), clip(LowViewReels.NO_COUNT, LowViewReels.NO_COUNT, false));
        assertSame(items, page(items, REELS_TAB));
        assertEquals("no post is read", 0, reader.reads.get());
        assertFalse(report(), report().contains(LowViewReels.NO_VIEWS));
    }

    @Test
    public void overTheMaximumGoesAndZeroMeansNoMaximum() {
        Settings.MAX_REEL_VIEWS.save(10_000);
        Clip over = clip(10_001, false);
        Clip line = clip(10_000, false);
        Clip none = clip(LowViewReels.NO_COUNT, false);
        assertEquals(Arrays.asList(line, none), page(Arrays.asList(over, line, none), REELS_TAB));
        assertTrue(report(), report().contains(LowViewReels.ABOVE));

        Settings.MAX_REEL_VIEWS.save(0);
        List<?> items = Arrays.asList(clip(5_000_000, false), line);
        assertSame(items, page(items, REELS_TAB));
    }

    @Test
    public void viewsAtZeroStillLetsTheMaximumJudge() {
        Settings.MIN_REEL_VIEWS.save(0);
        Settings.MIN_REEL_LIKES.save(0);
        Settings.MAX_REEL_VIEWS.save(100);
        Clip few = clip(3, false);
        Clip many = clip(101, false);
        assertEquals(Arrays.asList(few), page(Arrays.asList(few, many), REELS_TAB));
    }

    @Test
    public void fewLikesForTheirViewsGo() {
        Settings.MIN_REEL_LIKES.save(0);
        Settings.MIN_REEL_LIKES_PER_1000.save(20);
        Clip under = clip(10_000, 199, false);
        Clip line = clip(10_000, 200, false);
        Clip noViews = clip(LowViewReels.NO_COUNT, 1, false);
        Clip noLikes = clip(10_000, LowViewReels.NO_COUNT, false);
        assertEquals(Arrays.asList(line, noViews, noLikes), page(Arrays.asList(under, line, noViews, noLikes), REELS_TAB));
        String report = report();
        assertTrue(report, report.contains(LowViewReels.FEW_LIKES_FOR_VIEWS));
        assertTrue(report, report.contains(LowViewReels.NO_VIEWS));
        assertTrue(report, report.contains(LowViewReels.NO_LIKES));
    }

    @Test
    public void fewCommentsForTheirViewsGo() {
        Settings.MIN_REEL_COMMENTS_PER_1000.save(2);
        Clip under = fine().comments(99);
        Clip line = fine().comments(100);
        Clip noComments = fine();
        Clip noViews = clip(LowViewReels.NO_COUNT, false).comments(0);
        assertEquals(Arrays.asList(line, noComments, noViews), page(Arrays.asList(under, line, noComments, noViews), REELS_TAB));
        String report = report();
        assertTrue(report, report.contains(LowViewReels.FEW_COMMENTS_FOR_VIEWS));
        assertTrue(report, report.contains(LowViewReels.NO_COMMENTS));
    }

    /** Maximum likes (#780): a reel over it goes, one at it stays, and 0 means no maximum. */
    @Test
    public void overTheMaximumLikesGoes() {
        Settings.MAX_REEL_LIKES.save(500);
        Clip over = clip(50_000, 501, false);
        Clip line = clip(50_000, 500, false);
        Clip noLikes = clip(50_000, LowViewReels.NO_COUNT, false);
        Settings.MIN_REEL_LIKES.save(0);
        assertEquals(Arrays.asList(line, noLikes), page(Arrays.asList(over, line, noLikes), REELS_TAB));
        String report = report();
        assertTrue(report, report.contains(LowViewReels.MANY_LIKES));
        assertTrue(report, report.contains(LowViewReels.NO_LIKES));

        Settings.MAX_REEL_LIKES.save(0);
        List<?> items = Arrays.asList(over, line);
        assertSame(items, page(items, REELS_TAB));
    }

    /** Minimum and maximum comments (#780): outside either goes, the lines stay, and a post that doesn't say stays. */
    @Test
    public void commentsOutsideTheirRangeGo() {
        Settings.MIN_REEL_COMMENTS.save(10);
        Settings.MAX_REEL_COMMENTS.save(1000);
        Clip few = fine().comments(9);
        Clip low = fine().comments(10);
        Clip high = fine().comments(1000);
        Clip many = fine().comments(1001);
        Clip none = fine();
        assertEquals(Arrays.asList(low, high, none), page(Arrays.asList(few, low, high, many, none), REELS_TAB));
        String report = report();
        assertTrue(report, report.contains(LowViewReels.FEW_COMMENTS));
        assertTrue(report, report.contains(LowViewReels.MANY_COMMENTS));
        assertTrue(report, report.contains(LowViewReels.NO_COMMENTS));
    }

    /** Minimum and maximum shares (#780). */
    @Test
    public void sharesOutsideTheirRangeGo() {
        Settings.MIN_REEL_SHARES.save(5);
        Settings.MAX_REEL_SHARES.save(50);
        Clip few = fine().shares(4);
        Clip low = fine().shares(5);
        Clip high = fine().shares(50);
        Clip many = fine().shares(51);
        Clip none = fine();
        assertEquals(Arrays.asList(low, high, none), page(Arrays.asList(few, low, high, many, none), REELS_TAB));
        String report = report();
        assertTrue(report, report.contains(LowViewReels.FEW_SHARES));
        assertTrue(report, report.contains(LowViewReels.MANY_SHARES));
        assertTrue(report, report.contains(LowViewReels.NO_SHARES));
    }

    /** Minimum and maximum saves (#780), each judging alone. */
    @Test
    public void savesOutsideTheirRangeGo() {
        Settings.MIN_REEL_SAVES.save(3);
        Clip few = fine().saves(2);
        Clip line = fine().saves(3);
        Clip none = fine();
        assertEquals(Arrays.asList(line, none), page(Arrays.asList(few, line, none), REELS_TAB));
        assertTrue(report(), report().contains(LowViewReels.FEW_SAVES));
        assertTrue(report(), report().contains(LowViewReels.NO_SAVES));

        Settings.MIN_REEL_SAVES.save(0);
        Settings.MAX_REEL_SAVES.save(30);
        Clip many = fine().saves(31);
        Clip top = fine().saves(30);
        assertEquals(Arrays.asList(top, few), page(Arrays.asList(many, top, few), REELS_TAB));
        assertTrue(report(), report().contains(LowViewReels.MANY_SAVES));
    }

    /** With only a new range set, the others aren't read, and at 0 nothing is. */
    @Test
    public void theRangesOnlyReadWhatTheyNeed() {
        Settings.MIN_REEL_VIEWS.save(0);
        Settings.MIN_REEL_LIKES.save(0);
        Settings.MAX_REEL_SHARES.save(10);
        Clip over = clip(LowViewReels.NO_COUNT, LowViewReels.NO_COUNT, false).shares(11);
        Clip under = clip(LowViewReels.NO_COUNT, LowViewReels.NO_COUNT, false).shares(1);
        assertEquals(Arrays.asList(under), page(Arrays.asList(over, under), REELS_TAB));
        String report = report();
        assertFalse(report, report.contains(LowViewReels.NO_VIEWS));
        assertFalse(report, report.contains(LowViewReels.NO_LIKES));
        assertFalse(report, report.contains(LowViewReels.NO_COMMENTS));
        assertFalse(report, report.contains(LowViewReels.NO_SAVES));

        Settings.MAX_REEL_SHARES.save(0);
        List<?> items = Arrays.asList(over, under);
        assertSame(items, page(items, REELS_TAB));
    }

    @Test
    public void tooShortAndTooLongGoAndTheLinesStay() {
        Settings.MIN_REEL_SECONDS.save(5);
        Settings.MAX_REEL_SECONDS.save(60);
        Clip short_ = fine().seconds(4.5);
        Clip shortest = fine().seconds(5);
        Clip longest = fine().seconds(60);
        Clip long_ = fine().seconds(60.5);
        Clip photo = fine();
        assertEquals(Arrays.asList(shortest, longest, photo),
                page(Arrays.asList(short_, shortest, longest, long_, photo), REELS_TAB));
        String report = report();
        assertTrue(report, report.contains(LowViewReels.TOO_SHORT));
        assertTrue(report, report.contains(LowViewReels.TOO_LONG));
        assertTrue(report, report.contains(LowViewReels.NO_LENGTH));
    }

    @Test
    public void olderThanTheMaximumAgeGoes() {
        Settings.MAX_REEL_AGE_DAYS.save(7);
        Clip line = fine().posted(NOW - 7 * DAY);
        Clip old = fine().posted(NOW - 7 * DAY - 1);
        Clip fresh = fine().posted(NOW - 60);
        Clip untimed = fine();
        assertEquals(Arrays.asList(line, fresh, untimed), page(Arrays.asList(line, old, fresh, untimed), REELS_TAB));
        String report = report();
        assertTrue(report, report.contains(LowViewReels.TOO_OLD));
        assertTrue(report, report.contains(LowViewReels.NO_TIME));
    }

    @Test
    public void aFollowedAuthorKeepsAReelWhateverItsNumbers() {
        Settings.MAX_REEL_AGE_DAYS.save(1);
        Settings.MAX_REEL_SECONDS.save(10);
        Clip followed = clip(1, 0, true).seconds(500).posted(NOW - 900 * DAY);
        Clip stranger = clip(1, 0, false).seconds(500).posted(NOW - 900 * DAY);
        Clip other = fine();
        assertEquals(Arrays.asList(followed, other), page(Arrays.asList(followed, stranger, other), REELS_TAB));
    }

    @Test
    public void eachReasonIsCountedOnItsOwn() {
        Settings.MAX_REEL_SECONDS.save(10);
        page(Arrays.asList(clip(5, false), clip(6, false), fine().seconds(30), fine()), REELS_TAB);
        String report = report();
        assertTrue(report, report.contains(LowViewReels.BELOW));
        assertTrue(report, report.contains(LowViewReels.TOO_LONG));
        String hooks = HookStatus.report().toString();
        assertTrue(hooks, hooks.contains(LowViewReels.REMOVED + " 3"));
    }

    @Test
    public void newestFirstPutsTimedReelsInTheirPlacesNewestOnTop() {
        Settings.REELS_NEWEST_FIRST.save(true);
        Clip a = fine().posted(NOW - 300);
        Clip b = fine().posted(NOW - 100);
        Object other = "not a reels item";
        Clip c = fine().posted(NOW - 200);
        Clip untimed = fine();
        List<?> sorted = page(Arrays.asList(a, b, other, c, untimed), REELS_TAB);
        assertEquals(Arrays.asList(b, c, other, a, untimed), sorted);
        assertTrue(report(), report().contains(LowViewReels.NEWEST_FIRST));
    }

    @Test
    public void newestFirstLeavesAnOrderedPageAndTiesAlone() {
        Settings.REELS_NEWEST_FIRST.save(true);
        Clip first = fine().posted(NOW - 10);
        Clip tie = fine().posted(NOW - 10);
        Clip last = fine().posted(NOW - 99);
        List<?> items = Arrays.asList(first, tie, last);
        assertSame(items, page(items, REELS_TAB));
        assertFalse(report(), report().contains(LowViewReels.NEWEST_FIRST));
    }

    @Test
    public void newestFirstWorksOnItsOwnAndAfterRemovals() {
        Settings.REELS_NEWEST_FIRST.save(true);
        Settings.MIN_REEL_VIEWS.save(0);
        Settings.MIN_REEL_LIKES.save(0);
        Clip older = clip(1, 0, false).posted(NOW - 50);
        Clip newer = clip(1, 0, false).posted(NOW - 5);
        assertEquals("no number, only the order", Arrays.asList(newer, older), page(Arrays.asList(older, newer), REELS_TAB));

        Settings.MIN_REEL_VIEWS.save(1000);
        Clip low = clip(3, false).posted(NOW);
        Clip a = fine().posted(NOW - 50);
        Clip b = fine().posted(NOW - 5);
        assertEquals(Arrays.asList(b, a), page(Arrays.asList(a, low, b), REELS_TAB));
    }

    @Test
    public void newestFirstStaysOffUntilTurnedOn() {
        Clip older = fine().posted(NOW - 50);
        Clip newer = fine().posted(NOW - 5);
        List<?> items = Arrays.asList(older, newer);
        assertSame(items, page(items, REELS_TAB));
    }

    @Test
    public void homeTakesTheSameNumbersOnlyWithAlsoOnHome() {
        Settings.MAX_REEL_AGE_DAYS.save(7);
        Post old = new Post(50_000, 1_000_000, false);
        old.postedAt = NOW - 30 * DAY;
        assertNull("Also on Home is off", home(old));
        assertNull(LowViewReels.homeRulesWhenOn());

        Settings.HIDE_LOW_VIEW_HOME.save(true);
        assertEquals(LowViewReels.TOO_OLD, home(old));
        assertEquals(LowViewReels.BELOW, home(new Post(5, 1_000_000, false)));
        assertNull("inside every number", home(new Post(50_000, 1_000_000, false)));
        assertNull("followed", home(new Post(5, 1, true)));
        assertTrue(FeedFilterCounters.report().toString().contains(LowViewReels.FOLLOWED));
        assertNull(home(null));
    }

    @Test
    public void homeIsLeftAloneWhenOnlyTheOrderIsAskedFor() {
        Settings.HIDE_LOW_VIEW_HOME.save(true);
        Settings.REELS_NEWEST_FIRST.save(true);
        Settings.MIN_REEL_VIEWS.save(0);
        Settings.MIN_REEL_LIKES.save(0);
        assertNull(LowViewReels.homeRulesWhenOn());
        assertFalse(LowViewReels.homeOn());
        Settings.MIN_REEL_VIEWS.save(10);
        assertTrue(LowViewReels.homeOn());
        Settings.HIDE_LOW_VIEW_REELS.save(false);
        assertFalse("the switch rules Also on Home", LowViewReels.homeOn());
    }

    @Test
    public void aFailingHomeReadKeepsThePost() {
        Settings.HIDE_LOW_VIEW_HOME.save(true);
        LowViewReels.Reader broken = new Reader() {
            @Override
            public long views(Object media) {
                throw new IllegalStateException("boom");
            }
        };
        assertNull(LowViewReels.homeReason(new Post(5, 1, false), broken, LowViewReels::homeRulesWhenOn, () -> NOW,
                LowViewReels.HOME_ROUTE));
        String missing = HookStatus.missing(FamilyNames.LOW_VIEW_REELS).toString();
        assertTrue(missing, missing.contains("home post"));
    }

    private String home(Post post) {
        return LowViewReels.homeReason(post, reader, LowViewReels::homeRulesWhenOn, () -> NOW, LowViewReels.HOME_ROUTE);
    }

    private List<?> added(List<?> items, String module, int held) {
        return LowViewReels.added(items, module, held, reader, LowViewReels::rulesWhenOn, () -> NOW);
    }

    /** Once the viewer holds reels, a short page where every reel goes is emptied instead of kept whole (#780). */
    @Test
    public void addedReelsGoEvenWhenNoneStay() {
        Settings.MIN_REEL_SECONDS.save(20);
        Settings.MAX_REEL_AGE_DAYS.save(30);
        Clip short_ = fine().seconds(9);
        Clip old = fine().seconds(45).posted(NOW - 40 * DAY);
        assertEquals(Arrays.asList(), added(Arrays.asList(short_, old), REELS_TAB, 6));

        Clip kept = fine().seconds(45).posted(NOW - DAY);
        Clip low = clip(5, false).seconds(45);
        assertEquals(Arrays.asList(kept), added(Arrays.asList(low, kept, short_), REELS_TAB, 9));
        String report = report();
        assertTrue(report, report.contains(LowViewReels.ADDED_ROUTE));
        assertTrue(report, report.contains(LowViewReels.TOO_SHORT));
        assertTrue(report, report.contains(LowViewReels.TOO_OLD));
        assertTrue(report, report.contains(LowViewReels.BELOW));
    }

    /**
     * The first add brings the tab's head pages in while the viewer holds nothing, since the data source
     * drops its placeholder before it adds, and pages where every reel would go come in whole. It keeps
     * the reel the tab opens on, so the tab never starts empty, and loses the other reels outside the
     * numbers (#921).
     */
    @Test
    public void theFirstAddKeepsOnlyTheReelTheTabOpensOn() {
        Clip opening = clip(1, false);
        Clip next = clip(2, false);
        Clip good = fine();
        assertEquals(Arrays.asList(opening, good), added(Arrays.asList(opening, next, good), REELS_TAB, 0));
        assertEquals(Arrays.asList(opening), added(Arrays.asList(opening, next), REELS_TAB, 0));
        String report = report();
        assertTrue(report, report.contains(LowViewReels.OPENING_KEPT));
        assertTrue(report, report.contains(LowViewReels.ADDED_ROUTE));

        List<?> alone = Arrays.asList(opening);
        assertSame("a lone opening reel stays", alone, added(alone, REELS_TAB, 0));
        assertEquals("a placeholder ahead of it isn't the reel the tab opens on",
                Arrays.asList("placeholder", opening), added(Arrays.asList("placeholder", opening, next), REELS_TAB, 0));
        assertEquals("the placeholder Instagram adds after the reels stays",
                Arrays.asList(opening, "placeholder"), added(Arrays.asList(opening, next, "placeholder"), REELS_TAB, 0));
        Clip followed = clip(3, true);
        assertEquals("a followed opening reel stays by itself and the next one goes",
                Arrays.asList(followed), added(Arrays.asList(followed, next), REELS_TAB, 0));
    }

    /**
     * Once the first add has lost every reel but the one the tab opens on, the viewer holds that reel
     * alone when the next add comes. That add is judged whole, its first reel too, unless it would lose
     * every reel: emptied, it leaves the tab on Instagram's loading placeholder, which asks for no more
     * pages, so it keeps its most liked reel. A reel inserted on its own still goes, and later adds empty (#921).
     */
    @Test
    public void theAddBehindTheOpeningReelLosesItsMatchesUnlessNoneWouldStay() {
        Clip next = clip(2, false);
        Clip after = clip(3, false);
        Clip good = fine();
        assertEquals(Arrays.asList(good), added(Arrays.asList(next, after, good), REELS_TAB, 1));
        String judged = report();
        assertFalse(judged, judged.contains(LowViewReels.OPENING_KEPT));
        assertFalse(judged, judged.contains(LowViewReels.ADD_KEPT));

        List<?> matching = Arrays.asList(next, after, "placeholder");
        assertEquals("an add that would lose every reel keeps its most liked one, most views breaking a tie",
                Arrays.asList(after, "placeholder"), added(matching, REELS_TAB, 1));
        List<?> bare = Arrays.asList(next, after);
        assertEquals(Arrays.asList(after), added(bare, REELS_TAB, 1));
        Clip few = clip(5, 10, false);
        Clip more = clip(5, 500, false);
        assertEquals("the most liked of them stays (#921)", Arrays.asList(more), added(Arrays.asList(few, more), REELS_TAB, 1));
        String report = report();
        assertTrue(report, report.contains(LowViewReels.ADD_KEPT));
        assertFalse(report, report.contains(LowViewReels.OPENING_KEPT));

        assertEquals("a reel inserted on its own still goes", 1, single(next, REELS_TAB, 1));
        assertEquals("a viewer holding more empties the add", Arrays.asList("placeholder"), added(matching, REELS_TAB, 2));
        assertEquals(0, added(bare, REELS_TAB, 2).size());
    }

    /**
     * #921's stall: a later add where every reel is outside the numbers would leave the tab on
     * Instagram's loading placeholder, which asks for no more pages, so the viewer is asked for its next
     * page, once. An add that keeps a reel, has none outside the numbers, comes while the viewer holds
     * the opening reel or nothing, a lone insert and another viewer never ask.
     */
    @Test
    public void anAddLosingEveryReelAsksTheViewerForItsNextPage() {
        List<String> asked = new ArrayList<>();
        ReelsAdds.pager = (module, family, name) -> asked.add(module + "|" + family);
        ReelsAdds.forgetAsks();
        try {
            Clip next = clip(2, false);
            Clip good = fine();
            assertEquals(Arrays.asList("placeholder"),
                    added(Arrays.asList(next, clip(3, false), "placeholder"), REELS_TAB, 2));
            assertEquals(Collections.singletonList(REELS_TAB + "|" + FamilyNames.LOW_VIEW_REELS), asked);

            assertEquals(Arrays.asList(good), added(Arrays.asList(next, good), REELS_TAB, 5));
            List<?> inside = Arrays.asList(good);
            assertSame(inside, added(inside, REELS_TAB, 5));
            List<?> behindOpening = Arrays.asList(next);
            assertSame(behindOpening, added(behindOpening, REELS_TAB, 1));
            added(Arrays.asList(next, next), REELS_TAB, 0);
            assertEquals(1, single(next, REELS_TAB, 5));
            assertSame(behindOpening, added(behindOpening, "clips_viewer_clips_profile", 5));
            Clip followed = clip(4, true);
            List<?> kept = Arrays.asList(followed);
            assertSame("a followed author's reel stays, so the add keeps a reel", kept, added(kept, REELS_TAB, 5));
            assertEquals("nothing else asks", 1, asked.size());
            String report = report();
            assertTrue(report, report.contains(ReelsAdds.ASKED + " 1"));
        } finally {
            ReelsAdds.pager = ReelsAdds.PAGER;
            ReelsAdds.forgetAsks();
        }
    }

    /**
     * #934: at a strict minimum, add after add loses every reel. Once the viewer's asks in a row are
     * spent, the next such add keeps its most liked reel so the tab never stands on the loading placeholder, and the
     * one after it asks again.
     */
    @Test
    public void anAddLosingEveryReelAfterTheAsksRunOutKeepsOneReel() {
        List<String> asked = new ArrayList<>();
        ReelsAdds.pager = (module, family, name) -> asked.add(module);
        ReelsAdds.forgetAsks();
        try {
            for (int ask = 0; ask < ReelsAdds.MOST_ASKS; ask++) {
                assertEquals(Arrays.asList("placeholder"),
                        added(Arrays.asList(clip(2, false), clip(3, false), "placeholder"), REELS_TAB, 2));
            }
            assertEquals(ReelsAdds.MOST_ASKS, asked.size());
            List<?> spent = Arrays.asList(clip(2, false), clip(3, false), "placeholder");
            assertEquals("the add after the last ask keeps one reel, not the batch (#921): the most liked, then most viewed",
                    Arrays.asList(spent.get(1), "placeholder"), added(spent, REELS_TAB, 2));
            assertEquals("and asks nothing", ReelsAdds.MOST_ASKS, asked.size());
            assertEquals("the next one asks again", Arrays.asList("placeholder"),
                    added(Arrays.asList(clip(2, false), clip(3, false), "placeholder"), REELS_TAB, 2));
            assertEquals(ReelsAdds.MOST_ASKS + 1, asked.size());
            String report = report();
            assertTrue(report, report.contains(ReelsAdds.ASKS_SPENT + " 1"));
        } finally {
            ReelsAdds.pager = ReelsAdds.PAGER;
            ReelsAdds.forgetAsks();
        }
    }

    @Test
    public void otherViewersAndListsInsideTheNumbersAreLeftAlone() {
        List<?> items = Arrays.asList(clip(1, false), clip(2, false));
        assertSame(items, added(items, "clips_viewer_clips_profile", 9));
        assertSame(items, added(items, "clips_viewer_clips_profile", 0));
        assertSame(items, added(items, null, 9));
        List<?> inside = Arrays.asList(fine(), fine());
        assertSame("nothing goes", inside, added(inside, REELS_TAB, 9));
        assertSame("nothing goes", inside, added(inside, REELS_TAB, 0));
        assertNull(added(null, REELS_TAB, 9));
    }

    @Test
    public void addedReelsFromFollowedAccountsStay() {
        Clip followed = clip(3, true);
        Clip stranger = clip(3, false);
        assertEquals(Arrays.asList(followed), added(Arrays.asList(followed, stranger), REELS_TAB, 4));
        assertTrue(report().contains(LowViewReels.FOLLOWED));
    }

    @Test
    public void addedReelsStayWhenOffOrPaused() {
        List<?> items = Arrays.asList(clip(1, false), clip(2, false));
        Settings.HIDE_LOW_VIEW_REELS.save(false);
        assertSame(items, added(items, REELS_TAB, 9));
        Settings.HIDE_LOW_VIEW_REELS.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(items, added(items, REELS_TAB, 9));
        PauseForTests.resume();
        assertEquals(0, added(items, REELS_TAB, 9).size());
    }

    @Test
    public void aFailingReaderKeepsTheAddedReels() {
        List<?> items = Arrays.asList(clip(1, false), clip(9999, false));
        LowViewReels.Reader broken = new Reader() {
            @Override
            public long views(Object media) {
                throw new IllegalStateException("boom");
            }
        };
        assertSame(items, LowViewReels.added(items, REELS_TAB, 9, broken,
                () -> new LowViewReels.Rules().minViews(1000).minLikes(10), () -> NOW));
        String missing = HookStatus.missing(FamilyNames.LOW_VIEW_REELS).toString();
        assertTrue(missing, missing.contains("reels items added"));
    }

    private int single(Object item, String module, int held) {
        return LowViewReels.single(item, module, held, reader, LowViewReels::rulesWhenOn, () -> NOW);
    }

    /**
     * #921's numbers: 100,000 views, 100 likes for each 1,000 views and a month at most. A reel with no
     * view count, 10 likes and two months up is judged by its age alone, and the reel Instagram's adapter
     * inserts on its own goes too, which nothing filtered before.
     */
    @Test
    public void anOldReelInsertedOnItsOwnGoesOnceTheViewerHoldsReels() {
        Settings.MIN_REEL_VIEWS.save(100_000);
        Settings.MIN_REEL_LIKES_PER_1000.save(100);
        Settings.MAX_REEL_AGE_DAYS.save(30);
        Clip old = clip(LowViewReels.NO_COUNT, 10, false).posted(NOW - 61 * DAY);
        Clip fresh = clip(LowViewReels.NO_COUNT, 10, false).posted(NOW - 2 * DAY);
        assertEquals(1, single(old, REELS_TAB, 4));
        assertEquals(0, single(fresh, REELS_TAB, 4));
        String report = report();
        assertTrue(report, report.contains(LowViewReels.INSERTED_ROUTE));
        assertTrue(report, report.contains(LowViewReels.TOO_OLD));
        assertTrue(report, report.contains(LowViewReels.NO_VIEWS));
        assertEquals(Arrays.asList(fresh), added(Arrays.asList(old, fresh), REELS_TAB, 4));
    }

    /** An insert the list filters would leave alone gets in: early on, another viewer, off, paused, followed, or a failure. */
    @Test
    public void aSingleInsertGetsInWhereTheListFiltersWouldKeepIt() {
        Settings.MAX_REEL_AGE_DAYS.save(30);
        Clip old = fine().posted(NOW - 61 * DAY);
        assertEquals(0, single(old, REELS_TAB, 0));
        assertEquals(0, single(old, "clips_viewer_clips_profile", 9));
        assertEquals(0, single(clip(1, 0, true).posted(NOW - 61 * DAY), REELS_TAB, 9));
        assertEquals(0, single("not a reels item", REELS_TAB, 9));
        assertEquals(0, single(null, REELS_TAB, 9));
        Settings.HIDE_LOW_VIEW_REELS.save(false);
        assertEquals(0, single(old, REELS_TAB, 9));
        Settings.HIDE_LOW_VIEW_REELS.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(0, single(old, REELS_TAB, 9));
        PauseForTests.resume();
        assertEquals(1, single(old, REELS_TAB, 9));

        LowViewReels.Reader broken = new Reader() {
            @Override
            public long postedAt(Object media) {
                throw new IllegalStateException("boom");
            }
        };
        assertEquals(0, LowViewReels.single(old, REELS_TAB, 9, broken, LowViewReels::rulesWhenOn, () -> NOW));
        String missing = HookStatus.missing(FamilyNames.LOW_VIEW_REELS).toString();
        assertTrue(missing, missing.contains("reels item inserted"));
    }

    /** The debug log names what decided a reel: its views, likes and age, "none" for what it doesn't carry. */
    @Test
    public void theDebugLineSaysWhatTheReelCarries() {
        Post old = new Post(LowViewReels.NO_COUNT, 10, false);
        old.postedAt = NOW - 61 * DAY;
        assertEquals("views none, likes 10, 61 days old", LowViewReels.describe(reader, old, NOW));
        assertEquals("views 1234, likes none, no post time",
                LowViewReels.describe(reader, new Post(1234, LowViewReels.NO_COUNT, false), NOW));
    }
}
