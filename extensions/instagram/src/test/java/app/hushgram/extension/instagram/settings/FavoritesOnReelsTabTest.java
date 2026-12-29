/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import app.hushgram.extension.instagram.feed.FavoritesFeedForTests;
import app.hushgram.extension.instagram.reels.ReelsTab;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Favorites on the Reels tab (#643): a tap on the Reels tab lands on Home and Favorites opens there
 * once the tap's switch is done, through Home's feed switch, also when Home builds that switch only
 * then. Instagram's own switches to the Reels tab (a start, a restore, a link) land on Home and open
 * nothing. A tap that finds Home showing stops in the button's handler, so Home isn't reloaded. Off,
 * with Reels hidden, or in a build without Home's feed switch, the tab opens as before.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class FavoritesOnReelsTabTest {
    /** Named like Instagram's tab enum, which is all the hooks go by. */
    enum Tab { FEED, SEARCH, CLIPS, DIRECT, PROFILE }

    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private Activity activity;
    private final List<Object[]> shown = new ArrayList<>();

    @Before public void setUp() {
        PauseForTests.resume();
        HookStatus.clear();
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.FOLLOWING_FEED, PatchFamily.REELS_TAB);
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        FavoritesFeedForTests.use(shown);
        Settings.FAVORITES_ON_REELS_TAB.save(true);
    }

    @After public void tearDown() {
        controller.close();
        FavoritesFeedForTests.reset();
        PatchFamily.inBuildForTests = null;
        PatchFamily.favoritesFeedForTests = null;
        Settings.FAVORITES_ON_REELS_TAB.resetToDefault();
        Settings.HIDE_REELS_TAB.resetToDefault();
        PauseForTests.resume();
        HookStatus.clear();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void aTapOnTheReelsTabLandsOnHomeAndOpensFavoritesThere() {
        FavoritesFeedForTests.switchBuiltFor(activity);
        assertSame(Tab.FEED, ReelsTab.tapped(Tab.CLIPS));
        assertEquals("Favorites waits for the switch to Home", 0, shown.size());
        idle();
        assertEquals(1, shown.size());
        assertSame(FavoritesFeedForTests.Feed.FAVORITES, shown.get(0)[1]);
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains("Favorites opened in place of Reels") && report.contains("Favorites opened from the Reels tab"));
    }

    /** Instagram runs the tab host's switch as it starts and restores its tabs, so Favorites opened by itself there. */
    @Test public void instagramsOwnSwitchToTheReelsTabLandsOnHomeAndOpensNothing() {
        FavoritesFeedForTests.switchBuiltFor(activity);
        assertSame(Tab.FEED, ReelsTab.tab(Tab.CLIPS));
        idle();
        FavoritesFeedForTests.switchBuiltFor(activity);
        idle();
        assertEquals("only a tap opens Favorites", 0, shown.size());
        assertFalse(String.join("\n", HookStatus.report()).contains("Favorites opened in place of Reels"));
    }

    @Test public void aTapThatFindsHomeShowingStopsInTheButtonsHandler() {
        assertEquals(1, ReelsTab.tapStops(Tab.CLIPS, 1));
        assertEquals("Home wasn't showing: the switch to it goes on", 0, ReelsTab.tapStops(Tab.CLIPS, 0));
        assertEquals("a tap on Home itself goes on as before", 0, ReelsTab.tapStops(Tab.FEED, 1));
        Settings.FAVORITES_ON_REELS_TAB.save(false);
        assertEquals("off, a tap on Reels showing goes on as before", 0, ReelsTab.tapStops(Tab.CLIPS, 1));
    }

    @Test public void aHomeBuiltOnlyNowOpensFavoritesAsItsSwitchIsBuilt() {
        assertSame(Tab.FEED, ReelsTab.tapped(Tab.CLIPS));
        idle();
        assertEquals(0, shown.size());
        FavoritesFeedForTests.switchBuiltFor(activity);
        idle();
        assertEquals(1, shown.size());
        FavoritesFeedForTests.switchBuiltFor(activity);
        idle();
        assertEquals("one tap opens Favorites once", 1, shown.size());
    }

    @Test public void aHomeBuiltLongAfterTheTapOpensNothing() {
        assertSame(Tab.FEED, ReelsTab.tapped(Tab.CLIPS));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
        FavoritesFeedForTests.switchBuiltFor(activity);
        idle();
        assertEquals(0, shown.size());
    }

    @Test public void tapsOnOtherTabsOpenAsAsked() {
        FavoritesFeedForTests.switchBuiltFor(activity);
        assertSame(Tab.SEARCH, ReelsTab.tapped(Tab.SEARCH));
        assertSame(Tab.FEED, ReelsTab.tapped(Tab.FEED));
        assertSame(Tab.SEARCH, ReelsTab.tab(Tab.SEARCH));
        idle();
        assertEquals(0, shown.size());
    }

    @Test public void offHiddenOrWithoutHomesFeedSwitchTheReelsTabOpensAsBefore() {
        FavoritesFeedForTests.switchBuiltFor(activity);
        Settings.FAVORITES_ON_REELS_TAB.save(false);
        assertSame(Tab.CLIPS, ReelsTab.tapped(Tab.CLIPS));
        assertSame(Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
        Settings.FAVORITES_ON_REELS_TAB.save(true);
        PatchFamily.favoritesFeedForTests = false;
        assertSame(Tab.CLIPS, ReelsTab.tapped(Tab.CLIPS));
        assertSame(Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
        PatchFamily.favoritesFeedForTests = null;
        Settings.HIDE_REELS_TAB.save(true);
        assertSame("hidden, Reels has no button, and a tap goes through as it came", Tab.CLIPS, ReelsTab.tapped(Tab.CLIPS));
        assertEquals(0, ReelsTab.tapStops(Tab.CLIPS, 1));
        assertSame("hidden, a switch meant for Reels lands on Home as before", Tab.FEED, ReelsTab.tab(Tab.CLIPS));
        idle();
        assertEquals(0, shown.size());
    }
}
