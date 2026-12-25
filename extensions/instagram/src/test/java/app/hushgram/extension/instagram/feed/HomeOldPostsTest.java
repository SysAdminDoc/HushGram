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

import java.util.function.ToIntFunction;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Hide older posts (#1047): which of Home's posts go by when they were posted, and that ads stay. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class HomeOldPostsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final long NOW_SECONDS = 2_000_000_000L;
    private static final long DAY = 86_400L;

    /** A feed item whose post was posted [posted] (seconds since 1970, or null), an ad when [ad]. */
    private static final class Item {
        final Long posted;
        final boolean ad;

        Item(Long posted, boolean ad) {
            this.posted = posted;
            this.ad = ad;
        }
    }

    private static final ToIntFunction<Object> SPONSORED = item -> ((Item) item).ad ? 1 : 0;

    @Before
    public void start() {
        clear();
        FeedSuggestions.postedOf = item -> ((Item) item).posted;
        FeedSuggestions.wallClock = () -> NOW_SECONDS * 1000L;
    }

    @After
    public void restore() {
        Settings.HIDE_OLD_HOME_POSTS.resetToDefault();
        Settings.HOME_POST_MAX_DAYS.resetToDefault();
        FeedSuggestions.postedOf = FeedSuggestions::itemTakenAt;
        FeedSuggestions.wallClock = System::currentTimeMillis;
        clear();
    }

    private void clear() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        FeedSuggestions.typesTookOut = false;
        HiddenAccounts.resetForTests();
        HookStatus.clear();
        FeedFilterCounters.clear();
    }

    private static Object home(Item item) {
        return FeedSuggestions.homeItem(item, ignored -> FeedSuggestions.PHOTO, ignored -> 0, ignored -> null,
                ignored -> null, ignored -> FeedSuggestions.UNSAID, ignored -> null, ignored -> null, ignored -> 0,
                ignored -> null, SPONSORED);
    }

    private static Item postedDaysAgo(double days) {
        return new Item(NOW_SECONDS - (long) (days * DAY), false);
    }

    /** Off to start, so a post of any age stays. */
    @Test
    public void offKeepsEveryPost() {
        assertFalse(Settings.HIDE_OLD_HOME_POSTS.get());
        Item old = postedDaysAgo(400);
        assertSame(old, home(old));
        assertFalse(FeedSuggestions.typesTookOut);
    }

    /** On, a post past Oldest post's days goes, and one within it, or one that doesn't say when, stays. */
    @Test
    public void onTakesOutPostsPastTheAgePicked() {
        Settings.HIDE_OLD_HOME_POSTS.save(true);
        Settings.HOME_POST_MAX_DAYS.save(3);
        Item fresh = postedDaysAgo(2.9);
        assertSame(fresh, home(fresh));
        assertNull(home(postedDaysAgo(3.1)));
        Item unsaid = new Item(null, false);
        assertSame(unsaid, home(unsaid));
        Item zero = new Item(0L, false);
        assertSame(zero, home(zero));
        assertTrue(FeedSuggestions.typesTookOut);
        assertTrue(String.join("\n", HookStatus.report()).contains(FeedSuggestions.OLD_REMOVED));
    }

    /** An ad keeps its place however old: Hide ads decides those. */
    @Test
    public void anAdStays() {
        Settings.HIDE_OLD_HOME_POSTS.save(true);
        Settings.HOME_POST_MAX_DAYS.save(1);
        Item ad = new Item(NOW_SECONDS - 30 * DAY, true);
        assertSame(ad, home(ad));
    }

    /** A week to start, and the slider goes from a day to a month. */
    @Test
    public void aWeekToStart() {
        assertEquals(7, (int) Settings.HOME_POST_MAX_DAYS.get());
        Settings.HIDE_OLD_HOME_POSTS.save(true);
        Item week = postedDaysAgo(6.5);
        assertSame(week, home(week));
        assertNull(home(postedDaysAgo(7.5)));
    }
}
