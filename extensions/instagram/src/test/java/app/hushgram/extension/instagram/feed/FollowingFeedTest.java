/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;
import instagram.features.feed.mainfeed.actionbar.MainFeedActionBar;
import org.robolectric.RuntimeEnvironment;

/** When Start Home on Following turns on the remembered feed, and what it answers for the saved pick. */
@RunWith(RobolectricTestRunner.class)
public class FollowingFeedTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @Before
    public void switchOn() {
        FollowingFeed.forgetStartForTests();
        Settings.START_ON_FOLLOWING.save(true);
    }

    @After
    public void switchBack() {
        FollowingFeed.forgetStartForTests();
        HiddenAccounts.resetForTests();
        Settings.START_ON_FOLLOWING.resetToDefault();
        Settings.START_ON_FAVORITES.resetToDefault();
        Settings.ONLY_FOLLOWING.resetToDefault();
        Settings.LOGO_ON_FOLLOWING.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    private static View titleInHomeHeader() {
        Context context = RuntimeEnvironment.getApplication();
        MainFeedActionBar bar = new MainFeedActionBar(context);
        FrameLayout row = new FrameLayout(context);
        View title = new View(context);
        row.addView(title);
        bar.addView(row);
        return title;
    }

    /** Home's header about to show Following's name with the picker's arrow, as Instagram's title view asks. */
    private static int logo(Object titleView) {
        return FollowingFeed.keepLogo(titleView, 1, "Following");
    }

    private static boolean logged(String text) {
        for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.contains(text)) return true;
        }
        return false;
    }

    /** #413: the logo switch works on its own, since Home shows its name on scroll with For you too. */
    @Test
    public void theLogoSwitchStartsOffAndWorksWithoutStartOnFollowing() {
        org.junit.Assert.assertEquals(Boolean.FALSE, Settings.LOGO_ON_FOLLOWING.defaultValue);
        assertTrue(Settings.LOGO_ON_FOLLOWING.rebootApp);
        Settings.LOGO_ON_FOLLOWING.save(true);
        assertTrue(Settings.LOGO_ON_FOLLOWING.isAvailable());
        Settings.START_ON_FOLLOWING.save(false);
        assertTrue(Settings.LOGO_ON_FOLLOWING.isAvailable());
    }

    @Test
    public void theLogoStandsInForTheNameOnlyInHomesHeader() {
        View title = titleInHomeHeader();
        assertEquals("off to start", 0, logo(title));
        Settings.LOGO_ON_FOLLOWING.save(true);
        HookStatus.clear();
        assertEquals(1, logo(title));
        assertEquals(
                java.util.Arrays.asList(FamilyNames.FOLLOWING_FEED + ": invoked 1, 0 found, 0 missing. Counted: "
                        + FollowingFeed.LOGO_KEPT + " 1"),
                HookStatus.report());

        assertEquals("a title view outside Home's header", 0,
                logo(new View(RuntimeEnvironment.getApplication())));
        assertEquals(0, logo(null));
        assertEquals(0, logo("not a view"));
        Settings.START_ON_FOLLOWING.save(false);
        assertEquals("#413: Start Home on Following off", 1, logo(title));
        Settings.LOGO_ON_FOLLOWING.save(false);
        assertEquals("the logo switch off", 0, logo(title));
    }

    /**
     * #413: Home asks for its name on every scroll step past the top. With the logo already up the
     * answer is 2, so the logo isn't shown again and its fade doesn't start over.
     */
    @Test
    public void aLogoAlreadyUpIsLeftAlone() {
        Settings.LOGO_ON_FOLLOWING.save(true);
        Context context = RuntimeEnvironment.getApplication();
        MainFeedActionBar bar = new MainFeedActionBar(context);
        android.widget.ViewAnimator title = new android.widget.ViewAnimator(context);
        title.addView(new View(context));
        title.addView(new View(context));
        bar.addView(title);

        title.setDisplayedChild(1);
        assertEquals("the name is up: show the logo", 1, logo(title));
        title.setDisplayedChild(0);
        assertEquals("the logo is up: leave it", 2, logo(title));
        Settings.LOGO_ON_FOLLOWING.save(false);
        assertEquals("the switch off", 0, logo(title));
    }

    @Test
    public void pausedAndUnreadyShowTheName() {
        Settings.LOGO_ON_FOLLOWING.save(true);
        View title = titleInHomeHeader();
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(0, logo(title));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertEquals(1, logo(title));
        SettingsContextRule.withoutContext(() -> assertEquals(0, logo(title)));
    }

    @Test
    public void theHeaderIsFoundOnlyWithinAFewParents() {
        Context context = RuntimeEnvironment.getApplication();
        MainFeedActionBar bar = new MainFeedActionBar(context);
        FrameLayout top = bar;
        for (int level = 0; level < 8; level++) {
            FrameLayout inner = new FrameLayout(context);
            top.addView(inner);
            top = inner;
        }
        View deep = new View(context);
        top.addView(deep);
        assertFalse(FollowingFeed.underBar(deep, FollowingFeed.HOME_BAR));
        assertTrue(FollowingFeed.underBar(titleInHomeHeader(), FollowingFeed.HOME_BAR));
    }

    @Test
    public void homesHeaderKeepsTheNameInstagramsLayoutsGiveIt() {
        assertEquals(MainFeedActionBar.class.getName(), FollowingFeed.HOME_BAR);
    }

    @Test
    public void theFlagIsOnWhileTheSwitchIsOn() {
        assertTrue(FollowingFeed.flag(0));
        assertTrue(FollowingFeed.flag(1));
    }

    @Test
    public void withNothingPickedHomeStartsOnFollowing() {
        assertEquals("FOLLOWING", FollowingFeed.saved(null));
        assertEquals("FOLLOWING", FollowingFeed.saved(""));
    }

    @Test
    public void aPickOtherThanForYouIsKept() {
        assertEquals("FOLLOWING", FollowingFeed.saved("FOLLOWING"));
        assertEquals("FAVORITES", FollowingFeed.saved("FAVORITES"));
    }

    /**
     * #925: a For you picked before Instagram started opens Home on Following. One picked since
     * holds until the next start, through a rotation, and comes back to Following after it.
     */
    @Test
    public void aForYouPickHoldsUntilTheNextStart() {
        FollowingFeed.activityCreated();
        assertEquals("picked before this start", "FOLLOWING", FollowingFeed.saved("BLENDED_FOR_YOU"));

        assertEquals(Feed.BLENDED_FOR_YOU, FollowingFeed.picked(Feed.BLENDED_FOR_YOU));
        assertEquals("picked since", "BLENDED_FOR_YOU", FollowingFeed.saved("BLENDED_FOR_YOU"));
        FollowingFeed.activityCreated();
        FollowingFeed.activityDestroyed(false);
        assertEquals("a second activity came and went", "BLENDED_FOR_YOU", FollowingFeed.saved("BLENDED_FOR_YOU"));
        FollowingFeed.activityDestroyed(true);
        FollowingFeed.activityCreated();
        assertEquals("a rotation", "BLENDED_FOR_YOU", FollowingFeed.saved("BLENDED_FOR_YOU"));

        assertEquals(Feed.FOLLOWING, FollowingFeed.picked(Feed.FOLLOWING));
        assertEquals("switched back to Following", "FOLLOWING", FollowingFeed.saved("BLENDED_FOR_YOU"));
        FollowingFeed.picked(Feed.BLENDED_FOR_YOU);

        FollowingFeed.activityDestroyed(false);
        FollowingFeed.activityCreated();
        assertEquals("the next start", "FOLLOWING", FollowingFeed.saved("BLENDED_FOR_YOU"));

        assertEquals(Feed.BLENDED_FOR_YOU, FollowingFeed.picked(Feed.BLENDED));
        assertEquals("Back to home took Home to For you", "BLENDED_FOR_YOU", FollowingFeed.saved("BLENDED_FOR_YOU"));
    }

    @Test
    public void withTheSwitchOffInstagramsAnswersStand() {
        Settings.START_ON_FOLLOWING.save(false);
        try {
            assertFalse(FollowingFeed.flag(0));
            assertTrue(FollowingFeed.flag(1));
            assertNull(FollowingFeed.saved(null));
            assertEquals("", FollowingFeed.saved(""));
            assertEquals("BLENDED_FOR_YOU", FollowingFeed.saved("BLENDED_FOR_YOU"));
        } finally {
            Settings.START_ON_FOLLOWING.save(true);
        }
    }

    @Test
    public void onlyFollowingSendsAForYouPickToFollowing() {
        Settings.ONLY_FOLLOWING.save(true);
        try {
            assertEquals("FOLLOWING", FollowingFeed.saved("BLENDED_FOR_YOU"));
            assertEquals("FOLLOWING", FollowingFeed.saved("BLENDED"));
            assertEquals("FAVORITES", FollowingFeed.saved("FAVORITES"));
            assertEquals("FOLLOWING", FollowingFeed.saved(null));
        } finally {
            Settings.ONLY_FOLLOWING.resetToDefault();
        }
    }

    /**
     * Only accounts you follow works with Start Home on Following off (#925): Home starts on
     * Following, a remembered For you is passed over and For you leaves the picker.
     */
    @Test
    public void onlyFollowingNeedsNoOtherSwitch() {
        Settings.START_ON_FOLLOWING.save(false);
        Settings.ONLY_FOLLOWING.save(true);
        try {
            assertTrue(FollowingFeed.flag(0));
            assertEquals("FOLLOWING", FollowingFeed.saved(null));
            assertEquals("FOLLOWING", FollowingFeed.saved(""));
            assertEquals("FOLLOWING", FollowingFeed.saved("BLENDED_FOR_YOU"));
            assertEquals("FOLLOWING", FollowingFeed.saved("BLENDED"));
            assertEquals("FAVORITES", FollowingFeed.saved("FAVORITES"));
            List<Item> feeds = picker(Feed.BLENDED_FOR_YOU, Feed.FOLLOWING, Feed.FAVORITES);
            FollowingFeed.limitPicker(feeds);
            assertEquals(Arrays.asList(Feed.FOLLOWING, Feed.FAVORITES), types(feeds));
        } finally {
            Settings.ONLY_FOLLOWING.resetToDefault();
            Settings.START_ON_FOLLOWING.save(true);
        }
    }

    /**
     * Start Home on Favorites (#643). Instagram takes a saved feed for Home only when it's For you
     * or Following, so Home starts on its Following page, over a For you picked before the start,
     * and that page, made fresh at a start, shows Favorites. A feed picked at the top of Home since
     * holds until the next start: Following picked takes the page back. It works on its own, with
     * the remembered feed on.
     */
    @Test
    public void favoritesOpensHomesFollowingPageOnFavorites() {
        Settings.START_ON_FOLLOWING.save(false);
        Settings.START_ON_FAVORITES.save(true);
        try {
            FollowingFeed.activityCreated();
            assertTrue("the remembered feed is on", FollowingFeed.flag(0));
            assertEquals("nothing picked", "FOLLOWING", FollowingFeed.saved(null));
            assertEquals("For you picked before this start", "FOLLOWING", FollowingFeed.saved("BLENDED_FOR_YOU"));
            Object page = new Object();
            assertEquals("Following's page shows Favorites", Feed.FAVORITES, FollowingFeed.followingPage(page, Feed.FOLLOWING, null));
            assertEquals("For you's page keeps its feed", Feed.BLENDED_FOR_YOU, FollowingFeed.followingPage(new Object(), Feed.BLENDED_FOR_YOU, null));
            assertEquals("a page restored keeps its own", Feed.FOLLOWING, FollowingFeed.followingPage(new Object(), Feed.FOLLOWING, new Bundle()));

            HookStatus.clear();
            assertEquals(Feed.FOLLOWING, FollowingFeed.picked(Feed.FOLLOWING));
            ShadowLooper.idleMainLooper();
            assertTrue("Following picked takes the page back", String.join("\n", HookStatus.report()).contains(FollowingFeed.FAVORITES_LEFT));
            assertEquals("and holds", Feed.FOLLOWING, FollowingFeed.followingPage(new Object(), Feed.FOLLOWING, null));

            FollowingFeed.activityDestroyed(false);
            FollowingFeed.activityCreated();
            assertEquals("the next start", Feed.FAVORITES, FollowingFeed.followingPage(new Object(), Feed.FOLLOWING, null));
            assertEquals(Feed.BLENDED_FOR_YOU, FollowingFeed.picked(Feed.BLENDED_FOR_YOU));
            assertEquals("For you picked since", "BLENDED_FOR_YOU", FollowingFeed.saved("BLENDED_FOR_YOU"));
            assertEquals("Following's page made after it", Feed.FOLLOWING, FollowingFeed.followingPage(new Object(), Feed.FOLLOWING, null));
            Settings.ONLY_FOLLOWING.save(true);
            assertEquals("For you kept out", "FOLLOWING", FollowingFeed.saved("BLENDED_FOR_YOU"));

            FollowingFeed.activityDestroyed(false);
            FollowingFeed.activityCreated();
            Object back = new Object();
            assertEquals("a page brought back on Favorites", Feed.FAVORITES, FollowingFeed.followingPage(back, Feed.FAVORITES, new Bundle()));
            HookStatus.clear();
            FollowingFeed.picked(Feed.FOLLOWING);
            ShadowLooper.idleMainLooper();
            assertTrue("is taken back too", String.join("\n", HookStatus.report()).contains(FollowingFeed.FAVORITES_LEFT));
        } finally {
            Settings.START_ON_FAVORITES.resetToDefault();
            Settings.ONLY_FOLLOWING.resetToDefault();
            Settings.START_ON_FOLLOWING.save(true);
        }
    }

    @Test
    public void favoritesStartsOff() {
        assertFalse(Settings.START_ON_FAVORITES.defaultValue);
        assertEquals("FOLLOWING", FollowingFeed.saved("FOLLOWING"));
        assertEquals("FOLLOWING", FollowingFeed.saved(null));
        FollowingFeed.activityCreated();
        assertEquals("the page keeps Following", Feed.FOLLOWING, FollowingFeed.followingPage(new Object(), Feed.FOLLOWING, null));
        assertEquals("Home's request keeps Following", "FOLLOWING", homeRequest("BLENDED_FOR_YOU", new HashMap<>()));
    }

    /**
     * A start of Instagram on the plain Home some accounts get on 457 (#643, m21): the first
     * activity is created, then Home's fragment reads the remembered feed flag and the saved feed.
     * Answers what Home's fragment got.
     */
    private static String start(String savedName) {
        new FollowingFeed.Watcher().onActivityCreated(Robolectric.buildActivity(Activity.class).get(), null);
        assertTrue("the remembered feed is on", FollowingFeed.flag(0));
        return FollowingFeed.saved(savedName);
    }

    /** Instagram closing for good: its last activity goes without coming back. */
    private static void close() {
        new FollowingFeed.Watcher().onActivityDestroyed(Robolectric.buildActivity(Activity.class).get());
    }

    /**
     * A request for the top of Home as 457's builder makes it: the source check with [params]
     * so far, the remembered feed flag, the saved feed ([savedName], the last For you or
     * Following picked), the saved feed's paging source put in, which For you has none of, and
     * the request's extra parameters read. Answers the feed the request went out for, as the
     * builder's saved read got it.
     */
    private static String homeRequest(String savedName, Map<String, Object> params) {
        Map<String, Object> sent = new HashMap<>(params);
        String feed = null;
        if (FollowingFeed.savedFeedWins(params, params.isEmpty() ? 1 : 0)) {
            assertTrue(FollowingFeed.flag(0));
            feed = FollowingFeed.saved(savedName);
            if (feed != null && !FollowingFeed.FOR_YOU.contains(feed)) {
                sent.put(FollowingFeed.SOURCE_PARAM, feed.toLowerCase(java.util.Locale.ROOT));
            }
        }
        HiddenAccounts.homeRequest(sent);
        HiddenAccounts.homeRequestExtras(new HashMap<>());
        return feed;
    }

    private static Map<String, Object> homecoming() {
        Map<String, Object> params = new HashMap<>();
        params.put(FollowingFeed.SOURCE_PARAM, "homecoming_all");
        return params;
    }

    private static String status() {
        return String.join("\n", HookStatus.report());
    }

    /**
     * #643 on m21, Start Home on Favorites alone: that Home is the plain one, with no page for
     * Following, so the request for the top of Home is where Favorites wins. Home's own read keeps
     * Following, the request asks for Favorites, Home's feed reads as Favorites, and the logo
     * stands in for Following's name at the top.
     */
    @Test
    public void favoritesAloneStartsPlainHomeOnFavorites() {
        Settings.START_ON_FOLLOWING.save(false);
        Settings.START_ON_FAVORITES.save(true);
        HookStatus.clear();
        assertEquals("Home's own read", "FOLLOWING", start("BLENDED_FOR_YOU"));
        assertEquals("the request for the top of Home", "FAVORITES", homeRequest("BLENDED_FOR_YOU", new HashMap<>()));
        assertEquals(FollowingFeed.FAVORITES, FeedSuggestions.homeFeed());
        assertTrue(status(), status().contains(FollowingFeed.FAVORITES_ASKED + " 1"));
        assertEquals("the logo in place of Following's name", 1, logo(titleInHomeHeader()));
        assertEquals("pulled to refresh", "FAVORITES", homeRequest("BLENDED_FOR_YOU", new HashMap<>()));
        assertEquals("over Instagram's own source", "FAVORITES", homeRequest("BLENDED_FOR_YOU", homecoming()));
        assertEquals("nothing ever picked", "FAVORITES", homeRequest(null, new HashMap<>()));
        assertEquals("Home's fragment made again keeps Following", "FOLLOWING", FollowingFeed.saved("BLENDED_FOR_YOU"));
    }

    /**
     * #643 on the S25 (m28): Instagram asks for the top of Home while it starts, before its first
     * screen, and that request asked for Favorites. Its first screen coming up then took the mark
     * off, so the header said Following and Home's feed read as Following. That screen belongs to
     * the start the request was made for, and a later start still starts over. The log says which
     * feed each request leaves for and what the header shows.
     */
    @Test
    public void favoritesAskedWhileInstagramStartsHoldsThroughItsFirstScreen() {
        Settings.START_ON_FOLLOWING.save(false);
        Settings.START_ON_FAVORITES.save(true);
        BaseSettings.DEBUG.save(true);
        try {
            ShadowLog.reset();
            assertEquals("the request made while Instagram starts", "FAVORITES", homeRequest("BLENDED_FOR_YOU", new HashMap<>()));
            assertEquals("Home's own read", "FOLLOWING", start("BLENDED_FOR_YOU"));
            assertEquals("Home's feed reads as Favorites", FollowingFeed.FAVORITES, FeedSuggestions.homeFeed());
            assertEquals("the logo in place of Following's name", 1, logo(titleInHomeHeader()));
            assertEquals("pulled to refresh", "FAVORITES", homeRequest("BLENDED_FOR_YOU", new HashMap<>()));
            assertTrue("the request made before the screen", logged("Hidden accounts: Home's request leaves for favorites, while no Instagram screen is up"));
            assertTrue("the header", logged("Following feed: Home's header shows Instagram's logo in place of Following, with the picker's arrow"));
            assertTrue("the request made with Home up", saidLast("Hidden accounts: Home's request leaves for favorites"));

            close();
            assertEquals("FOLLOWING", start("BLENDED_FOR_YOU"));
            assertEquals("a later start starts over", FollowingFeed.FOLLOWING, FollowingFeed.shownFeed());
            assertEquals("and its request asks for Favorites again", "FAVORITES", homeRequest("BLENDED_FOR_YOU", new HashMap<>()));
            assertEquals(1, logo(titleInHomeHeader()));

            assertEquals(Feed.BLENDED_FOR_YOU, FollowingFeed.picked(Feed.BLENDED_FOR_YOU));
            assertEquals("For you picked shows its name", 0, FollowingFeed.keepLogo(titleInHomeHeader(), 1, "For you"));
            assertTrue(logged("Following feed: Home's header shows For you, with the picker's arrow"));
            assertEquals("BLENDED_FOR_YOU", homeRequest("BLENDED_FOR_YOU", new HashMap<>()));
            assertTrue(logged("Hidden accounts: Home's request leaves with no paging source (For you)"));
        } finally {
            BaseSettings.DEBUG.resetToDefault();
        }
    }

    /**
     * Home's feed picker made as 458's FeedPickerStateManager makes it: its list handed to the hook
     * before it's frozen, then the saved feed read, and the item of that name checked, the first one
     * when none has it. Answers the checked feed's name.
     */
    private static String pickerChecks(String savedName, Feed... offered) {
        List<Item> items = picker(offered);
        FollowingFeed.limitPicker(items);
        String saved = FollowingFeed.saved(savedName);
        for (Item item : items) {
            if (item.type.name().equals(saved)) return item.type.name();
        }
        return items.get(0).type.name();
    }

    /**
     * #643 on 458 (phone pass 13): Start Home on Favorites showed Favorites' posts, but the feed
     * picker, made from the saved feed, had its check on Following and the logo stood in for
     * Following's name at the top of Home. The picker made at a start now checks Favorites, and the
     * name at the top is Favorites', as a Favorites pick shows. Home's own reads keep Following, a
     * picker without Favorites keeps Following under the logo, Following picked takes the check
     * back, and the next start checks Favorites again.
     */
    @Test
    public void favoritesStartPutsThePickersCheckAndHomesNameOnFavorites() {
        Settings.START_ON_FOLLOWING.save(false);
        Settings.START_ON_FAVORITES.save(true);
        HookStatus.clear();
        assertEquals("the request made while Instagram starts", "FAVORITES", homeRequest("BLENDED_FOR_YOU", new HashMap<>()));
        assertEquals("Home's own read", "FOLLOWING", start("BLENDED_FOR_YOU"));
        assertEquals("the picker's check", "FAVORITES",
                pickerChecks("BLENDED_FOR_YOU", Feed.BLENDED_FOR_YOU, Feed.FOLLOWING, Feed.FAVORITES));
        assertTrue(status(), status().contains("Home's feed picker started on Favorites 1"));
        assertEquals("Favorites' name at the top of Home", 0, FollowingFeed.keepLogo(titleInHomeHeader(), 1, "Favorites"));
        assertEquals("Home's own reads after it", "FOLLOWING", FollowingFeed.saved("BLENDED_FOR_YOU"));
        assertEquals("pulled to refresh", "FAVORITES", homeRequest("BLENDED_FOR_YOU", new HashMap<>()));
        assertEquals(FollowingFeed.FAVORITES, FeedSuggestions.homeFeed());

        assertEquals("a picker without Favorites", "FOLLOWING",
                pickerChecks("BLENDED_FOR_YOU", Feed.BLENDED_FOR_YOU, Feed.FOLLOWING));
        assertEquals("the logo in place of Following's name", 1, logo(titleInHomeHeader()));

        assertEquals(Feed.FOLLOWING, FollowingFeed.picked(Feed.FOLLOWING));
        assertEquals("Following picked", "FOLLOWING",
                pickerChecks("FOLLOWING", Feed.BLENDED_FOR_YOU, Feed.FOLLOWING, Feed.FAVORITES));
        assertEquals("Following's own name", 0, logo(titleInHomeHeader()));
        assertEquals("FOLLOWING", homeRequest("FOLLOWING", new HashMap<>()));

        close();
        assertEquals("FOLLOWING", start("FOLLOWING"));
        assertEquals("the next start", "FAVORITES",
                pickerChecks("FOLLOWING", Feed.BLENDED_FOR_YOU, Feed.FOLLOWING, Feed.FAVORITES));
        assertEquals(0, FollowingFeed.keepLogo(titleInHomeHeader(), 1, "Favorites"));
        Settings.LOGO_ON_FOLLOWING.save(true);
        assertEquals("the logo switch still keeps the logo", 1, FollowingFeed.keepLogo(titleInHomeHeader(), 1, "Favorites"));
    }

    /**
     * #643 on the S22 (2026-12-13): with the picker's check on Favorites, Home's header still showed
     * the logo, since it names no feed but Following and For you. Its test of Following now asks
     * headerOnFavorites: yes for the Favorites the picker made at the start is on, so the header names
     * Favorites with the arrow as it names Following, and no for any other feed, paused, with the
     * switch off, once another feed is picked, and with a picker that has no Favorites.
     */
    @Test
    public void homesHeaderNamesTheFavoritesItsPickerStartedOn() {
        Settings.START_ON_FOLLOWING.save(false);
        Settings.START_ON_FAVORITES.save(true);
        HookStatus.clear();
        assertEquals("FAVORITES", homeRequest("BLENDED_FOR_YOU", new HashMap<>()));
        assertEquals("Home's own read", "FOLLOWING", start("BLENDED_FOR_YOU"));
        assertFalse("before the picker is made", FollowingFeed.headerOnFavorites(Feed.FAVORITES));
        assertEquals("the picker's check", "FAVORITES",
                pickerChecks("BLENDED_FOR_YOU", Feed.BLENDED_FOR_YOU, Feed.FOLLOWING, Feed.FAVORITES));
        assertTrue("the header names Favorites", FollowingFeed.headerOnFavorites(Feed.FAVORITES));
        assertTrue(status(), status().contains(FollowingFeed.FAVORITES_HEADER + " 1"));
        assertEquals("with Favorites' own name", 0, FollowingFeed.keepLogo(titleInHomeHeader(), 1, "Favorites"));
        assertFalse("Following stays Instagram's", FollowingFeed.headerOnFavorites(Feed.FOLLOWING));
        assertFalse("For you too", FollowingFeed.headerOnFavorites(Feed.BLENDED_FOR_YOU));
        assertFalse("no feed", FollowingFeed.headerOnFavorites(null));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", FollowingFeed.headerOnFavorites(Feed.FAVORITES));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.START_ON_FAVORITES.save(false);
        assertFalse("the switch off", FollowingFeed.headerOnFavorites(Feed.FAVORITES));
        Settings.START_ON_FAVORITES.save(true);
        assertTrue(FollowingFeed.headerOnFavorites(Feed.FAVORITES));

        assertEquals(Feed.BLENDED_FOR_YOU, FollowingFeed.picked(Feed.BLENDED_FOR_YOU));
        assertFalse("For you picked at the top of Home", FollowingFeed.headerOnFavorites(Feed.FAVORITES));

        close();
        assertEquals("the next start", "FOLLOWING", start("BLENDED_FOR_YOU"));
        assertEquals("a picker without Favorites", "FOLLOWING", pickerChecks("BLENDED_FOR_YOU", Feed.BLENDED_FOR_YOU, Feed.FOLLOWING));
        assertFalse(FollowingFeed.headerOnFavorites(Feed.FAVORITES));
        assertEquals("the next start with Favorites on offer", "FAVORITES",
                pickerChecks("BLENDED_FOR_YOU", Feed.BLENDED_FOR_YOU, Feed.FOLLOWING, Feed.FAVORITES));
        assertTrue(FollowingFeed.headerOnFavorites(Feed.FAVORITES));
        assertEquals(Feed.FOLLOWING, FollowingFeed.picked(Feed.FOLLOWING));
        assertFalse("Following picked at the top of Home", FollowingFeed.headerOnFavorites(Feed.FAVORITES));
    }

    /** Whether a log line ends with [text]. */
    private static boolean saidLast(String text) {
        for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.endsWith(text)) return true;
        }
        return false;
    }

    /**
     * #643 with the switches as the emulator had them: Start Home on Following, Start Home on
     * Favorites and the logo on, For you picked before the start. Favorites wins at each start. A
     * For you picked at the top of Home holds through a rotation until the next start, Following
     * picked holds too, and Favorites picked while Home is on it keeps the start.
     */
    @Test
    public void favoritesWinsOverFollowingAtEachStartAndAPickHolds() {
        Settings.START_ON_FAVORITES.save(true);
        Settings.LOGO_ON_FOLLOWING.save(true);
        HookStatus.clear();
        assertEquals("For you was picked before this start", "FOLLOWING", start("BLENDED_FOR_YOU"));
        assertEquals("FAVORITES", homeRequest("BLENDED_FOR_YOU", new HashMap<>()));
        assertEquals(FollowingFeed.FAVORITES, FeedSuggestions.homeFeed());
        assertTrue(status(), status().contains(FollowingFeed.FAVORITES_ASKED + " 1"));

        assertEquals(Feed.BLENDED_FOR_YOU, FollowingFeed.picked(Feed.BLENDED_FOR_YOU));
        assertEquals("For you picked", "BLENDED_FOR_YOU", homeRequest("BLENDED_FOR_YOU", new HashMap<>()));
        assertEquals(FeedSuggestions.FOR_YOU_FEED, FeedSuggestions.homeFeed());
        FollowingFeed.activityDestroyed(true);
        FollowingFeed.activityCreated();
        assertEquals("through a rotation", "BLENDED_FOR_YOU", homeRequest("BLENDED_FOR_YOU", new HashMap<>()));

        close();
        assertEquals("FOLLOWING", start("BLENDED_FOR_YOU"));
        assertEquals("the next start", "FAVORITES", homeRequest("BLENDED_FOR_YOU", new HashMap<>()));
        assertEquals(Feed.FOLLOWING, FollowingFeed.picked(Feed.FOLLOWING));
        assertEquals("Following picked", "FOLLOWING", homeRequest("FOLLOWING", new HashMap<>()));
        assertEquals(FollowingFeed.FOLLOWING, FeedSuggestions.homeFeed());

        close();
        start("FOLLOWING");
        assertEquals("FAVORITES", homeRequest("FOLLOWING", new HashMap<>()));
        assertEquals(Feed.FAVORITES, FollowingFeed.picked(Feed.FAVORITES));
        assertEquals("Favorites picked while Home is on it", "FAVORITES", homeRequest("FOLLOWING", new HashMap<>()));
    }

    /**
     * #643 with Only accounts you follow: Favorites wins at the start, and a For you picked since
     * still goes to Following, as it does without Favorites.
     */
    @Test
    public void favoritesWithOnlyFollowingKeepsForYouOut() {
        Settings.START_ON_FOLLOWING.save(false);
        Settings.ONLY_FOLLOWING.save(true);
        Settings.START_ON_FAVORITES.save(true);
        assertEquals("FOLLOWING", start("BLENDED_FOR_YOU"));
        assertEquals("FAVORITES", homeRequest("BLENDED_FOR_YOU", homecoming()));
        FollowingFeed.picked(Feed.BLENDED_FOR_YOU);
        assertEquals("For you kept out", "FOLLOWING", homeRequest("BLENDED_FOR_YOU", new HashMap<>()));
    }

    /**
     * Instagram gives some requests for the top of Home a source of its own before the feed you
     * picked gets a say, so Following showed other accounts' posts after a start (#952). While
     * either switch keeps Home to Following the picked feed's source wins; with both off
     * Instagram's stands.
     */
    @Test
    public void thePickedFeedsSourceWinsWhileHomeIsKeptToFollowing() {
        HookStatus.clear();
        Map<String, Object> mixed = new HashMap<>();
        mixed.put(FollowingFeed.SOURCE_PARAM, "homecoming");
        assertTrue("no source yet", FollowingFeed.savedFeedWins(mixed, 1));
        assertTrue("Start Home on Following", FollowingFeed.savedFeedWins(mixed, 0));
        assertTrue(String.join("\n", HookStatus.report()), String.join("\n", HookStatus.report())
                .contains(FollowingFeed.SOURCE_REPLACED + " 1"));
        Settings.START_ON_FOLLOWING.save(false);
        try {
            assertFalse("both off", FollowingFeed.savedFeedWins(mixed, 0));
            assertTrue("both off, no source yet", FollowingFeed.savedFeedWins(mixed, 1));
            Settings.ONLY_FOLLOWING.save(true);
            assertTrue("Only accounts you follow", FollowingFeed.savedFeedWins(mixed, 0));
            assertTrue("no parameters", FollowingFeed.savedFeedWins(null, 0));
            // 458 hands the source over by itself.
            assertTrue("a source by itself", FollowingFeed.savedFeedWins("homecoming", 0));
            Settings.ONLY_FOLLOWING.resetToDefault();
            assertFalse("a source by itself, both off", FollowingFeed.savedFeedWins("homecoming", 0));
        } finally {
            Settings.ONLY_FOLLOWING.resetToDefault();
            Settings.START_ON_FOLLOWING.save(true);
        }
    }

    /** The picker's list, shaped like 449's: items holding one feed type constant, For you first. */
    @Test
    public void onlyFollowingTakesForYouOutOfThePicker() {
        List<Item> feeds = picker(Feed.BLENDED_FOR_YOU, Feed.FOLLOWING, Feed.FAVORITES);
        FollowingFeed.limitPicker(feeds);
        assertEquals(3, feeds.size());

        Settings.ONLY_FOLLOWING.save(true);
        try {
            FollowingFeed.limitPicker(feeds);
            assertEquals(Arrays.asList(Feed.FOLLOWING, Feed.FAVORITES), types(feeds));

            List<Item> home = picker(Feed.BLENDED, Feed.FOLLOWING);
            FollowingFeed.limitPicker(home);
            assertEquals(Arrays.asList(Feed.FOLLOWING), types(home));

            // Nothing would be left, so Instagram's list stands.
            List<Item> alone = picker(Feed.BLENDED_FOR_YOU);
            FollowingFeed.limitPicker(alone);
            assertEquals(Arrays.asList(Feed.BLENDED_FOR_YOU), types(alone));

            // It needs no other switch (#925).
            Settings.START_ON_FOLLOWING.save(false);
            List<Item> alone2 = picker(Feed.BLENDED_FOR_YOU, Feed.FOLLOWING);
            FollowingFeed.limitPicker(alone2);
            assertEquals(Arrays.asList(Feed.FOLLOWING), types(alone2));

            Settings.ONLY_FOLLOWING.save(false);
            List<Item> off = picker(Feed.BLENDED_FOR_YOU, Feed.FOLLOWING);
            FollowingFeed.limitPicker(off);
            assertEquals(2, off.size());
        } finally {
            Settings.ONLY_FOLLOWING.resetToDefault();
            Settings.START_ON_FOLLOWING.save(true);
        }
    }

    /** Back to home at the end of Following asks for the plain Home feed, which opened an empty page and closed Instagram. */
    @Test
    public void backToHomeSwitchesHomeInPlace() {
        HookStatus.clear();
        assertEquals(Feed.BLENDED_FOR_YOU, FollowingFeed.picked(Feed.BLENDED));
        assertEquals(
                java.util.Arrays.asList(FamilyNames.FOLLOWING_FEED + ": invoked 1, 0 found, 0 missing. Counted: "
                        + FollowingFeed.HOME_LINK_KEPT + " 1"),
                HookStatus.report());
        assertEquals(Feed.FOLLOWING, FollowingFeed.picked(Feed.FOLLOWING));
        assertEquals(Feed.FAVORITES, FollowingFeed.picked(Feed.FAVORITES));
        assertEquals("not a feed type", FollowingFeed.picked("not a feed type"));
        assertNull(FollowingFeed.picked(null));

        Settings.ONLY_FOLLOWING.save(true);
        try {
            assertEquals("For you taken out, Home stays on Following", Feed.FOLLOWING, FollowingFeed.picked(Feed.BLENDED));
            Settings.START_ON_FOLLOWING.save(false);
            assertEquals("needs no other switch", Feed.FOLLOWING, FollowingFeed.picked(Feed.BLENDED));
            Settings.ONLY_FOLLOWING.save(false);
            assertEquals("both off", Feed.BLENDED, FollowingFeed.picked(Feed.BLENDED));
        } finally {
            Settings.ONLY_FOLLOWING.resetToDefault();
            Settings.START_ON_FOLLOWING.save(true);
        }
    }

    /** With For you taken out, Back to home asks for the feed Home is on, so it taps the Home tab, a moment later, to go back to the top. */
    @Test
    public void backToHomeOnFollowingTapsTheHomeTab() {
        HookStatus.clear();
        assertEquals(Feed.BLENDED_FOR_YOU, FollowingFeed.picked(Feed.BLENDED));
        ShadowLooper.idleMainLooper();
        assertFalse("For you still offered: no tap", String.join("\n", HookStatus.report()).contains(FollowingFeed.HOME_LINK_NO_TAB));

        Settings.ONLY_FOLLOWING.save(true);
        try {
            assertEquals(Feed.FOLLOWING, FollowingFeed.picked(Feed.BLENDED));
            ShadowLooper.idleMainLooper();
            // No activity is in front in a test, so the tap finds no tab and says so.
            assertTrue(String.join("\n", HookStatus.report()).contains(FollowingFeed.HOME_LINK_NO_TAB + " 1"));
        } finally {
            Settings.ONLY_FOLLOWING.resetToDefault();
        }
    }

    @Test
    public void theHomeTabIsTappedOnlyWhileItsShown() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(activity);
        View home = new View(activity);
        home.setId(7301);
        int[] taps = {0};
        home.setOnClickListener(tab -> taps[0]++);
        root.addView(home);
        activity.setContentView(root);

        assertTrue(FollowingFeed.tapHome(activity, 7301));
        assertEquals(1, taps[0]);
        assertFalse("no such tab", FollowingFeed.tapHome(activity, 7302));
        assertFalse("no id", FollowingFeed.tapHome(activity, 0));
        assertFalse("no activity", FollowingFeed.tapHome(null, 7301));
        home.setVisibility(View.INVISIBLE);
        assertFalse("hidden", FollowingFeed.tapHome(activity, 7301));
        assertEquals(1, taps[0]);
    }

    /** An enum without the constant answered is left as it came. */
    @Test
    public void aFeedTypeWithoutForYouStands() {
        assertEquals(Plain.BLENDED, FollowingFeed.picked(Plain.BLENDED));
    }

    private enum Plain { BLENDED }

    @Test
    public void anItemWithoutOneFeedTypeIsKept() throws Exception {
        assertNull(FollowingFeed.feedName(new Object()));
        assertNull(FollowingFeed.feedName(null));
        assertEquals("FAVORITES", FollowingFeed.feedName(new Item(Feed.FAVORITES)));
    }

    private enum Feed { BLENDED, BLENDED_FOR_YOU, FOLLOWING, FAVORITES }

    /** A picker item: its view state, then its feed type, as 449's are. */
    private static final class Item {
        @SuppressWarnings("unused") Object state;
        final Feed type;

        Item(Feed type) {
            this.type = type;
        }
    }

    private static List<Item> picker(Feed... types) {
        List<Item> items = new ArrayList<>();
        for (Feed type : types) items.add(new Item(type));
        return items;
    }

    private static List<Feed> types(List<Item> items) {
        List<Feed> types = new ArrayList<>();
        for (Item item : items) types.add(item.type);
        return types;
    }
}
