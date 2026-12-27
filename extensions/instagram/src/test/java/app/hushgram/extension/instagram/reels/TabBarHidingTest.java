/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.View;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** What the tab list and tab switch hooks do with the Search, Create and Profile switches. */
@RunWith(RobolectricTestRunner.class)
public class TabBarHidingTest {
    /** Named like Instagram's tab enum, which is all the hooks go by. */
    enum Tab { FEED, SEARCH, CREATION, CLIPS, DIRECT, PROFILE }

    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After
    public void tearDown() {
        Settings.HIDE_REELS_TAB.resetToDefault();
        Settings.SHOW_REELS_TAB.resetToDefault();
        Settings.HIDE_SEARCH_TAB.resetToDefault();
        Settings.HIDE_CREATE_TAB.resetToDefault();
        Settings.HIDE_PROFILE_TAB.resetToDefault();
        Settings.HIDE_MESSAGES_TAB.resetToDefault();
        Settings.HIDE_LONE_TAB_BAR.resetToDefault();
        ReelsTab.forgetHomeForTests();
    }

    /**
     * Hide the tab bar with one tab left: with the switches leaving one button, the main activity is told
     * GONE for its bar whatever it asked, and Messages counts only while its button shows.
     */
    @Test
    public void withOneTabLeftTheBarGoes() {
        assertFalse("off to start", Settings.HIDE_LONE_TAB_BAR.get());
        assertTrue(Settings.HIDE_LONE_TAB_BAR.rebootApp);
        Settings.HIDE_SEARCH_TAB.save(true);
        Settings.HIDE_CREATE_TAB.save(true);
        Settings.HIDE_PROFILE_TAB.save(true);
        Settings.HIDE_REELS_TAB.save(true);
        assertEquals(Collections.singletonList(Tab.FEED), ReelsTab.tabs(built()));
        assertEquals("off, the bar shows as asked", View.VISIBLE, ReelsTab.barVisibility(View.VISIBLE));

        Settings.HIDE_LONE_TAB_BAR.save(true);
        assertEquals(View.GONE, ReelsTab.barVisibility(View.VISIBLE));
        assertEquals(View.GONE, ReelsTab.barVisibility(View.INVISIBLE));
        assertEquals(View.GONE, ReelsTab.barVisibility(View.GONE));

        // Home and Messages in the list hold two buttons, until Hide the Messages tab folds Messages' one.
        List<Tab> homeAndMessages = Arrays.asList(Tab.FEED, Tab.DIRECT);
        assertEquals(homeAndMessages, ReelsTab.tabs(homeAndMessages));
        assertEquals("two buttons keep the bar", View.VISIBLE, ReelsTab.barVisibility(View.VISIBLE));
        Settings.HIDE_MESSAGES_TAB.save(true);
        assertEquals("Messages' button folded leaves one", View.GONE, ReelsTab.barVisibility(View.VISIBLE));
    }

    /** With two tabs left, or the switch off, paused or before any list, the bar keeps what Instagram asked. */
    @Test
    public void withTwoTabsLeftTheBarStays() {
        Settings.HIDE_LONE_TAB_BAR.save(true);
        assertEquals("no list yet", View.VISIBLE, ReelsTab.barVisibility(View.VISIBLE));
        Settings.HIDE_SEARCH_TAB.save(true);
        Settings.HIDE_PROFILE_TAB.save(true);
        Settings.HIDE_REELS_TAB.save(true);
        assertEquals(Arrays.asList(Tab.FEED, Tab.CREATION), ReelsTab.tabs(built()));
        assertEquals(View.VISIBLE, ReelsTab.barVisibility(View.VISIBLE));
        assertEquals("Instagram's own hiding goes through", View.INVISIBLE, ReelsTab.barVisibility(View.INVISIBLE));

        Settings.HIDE_CREATE_TAB.save(true);
        ReelsTab.tabs(built());
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try {
            assertEquals("paused, the bar shows", View.VISIBLE, ReelsTab.barVisibility(View.VISIBLE));
        } finally {
            PauseForTests.resume();
        }
        assertEquals(View.GONE, ReelsTab.barVisibility(View.VISIBLE));
    }

    private static List<Tab> built() {
        return Arrays.asList(Tab.FEED, Tab.SEARCH, Tab.CREATION, Tab.CLIPS, Tab.PROFILE);
    }

    @Test
    public void everySwitchStartsOffAndAnUntouchedListComesBackAsBuilt() {
        assertFalse(Settings.HIDE_SEARCH_TAB.get());
        assertFalse(Settings.HIDE_CREATE_TAB.get());
        assertFalse(Settings.HIDE_PROFILE_TAB.get());
        List<Tab> list = built();
        assertSame(list, ReelsTab.tabs(list));
        for (Tab tab : Tab.values()) assertSame(tab, ReelsTab.tab(tab));
    }

    @Test
    public void eachTabLeavesTheListAloneAndClosesUpWithNoGap() {
        Settings.HIDE_SEARCH_TAB.save(true);
        assertEquals(Arrays.asList(Tab.FEED, Tab.CREATION, Tab.CLIPS, Tab.PROFILE), ReelsTab.tabs(built()));
        Settings.HIDE_SEARCH_TAB.save(false);

        Settings.HIDE_CREATE_TAB.save(true);
        assertEquals(Arrays.asList(Tab.FEED, Tab.SEARCH, Tab.CLIPS, Tab.PROFILE), ReelsTab.tabs(built()));
        Settings.HIDE_CREATE_TAB.save(false);

        Settings.HIDE_PROFILE_TAB.save(true);
        assertEquals(Arrays.asList(Tab.FEED, Tab.SEARCH, Tab.CREATION, Tab.CLIPS), ReelsTab.tabs(built()));
    }

    @Test
    public void severalTabsLeaveTogetherAndTheBuiltListIsNeverChanged() {
        Settings.HIDE_SEARCH_TAB.save(true);
        Settings.HIDE_PROFILE_TAB.save(true);
        Settings.HIDE_REELS_TAB.save(true);
        List<Tab> list = new ArrayList<>(built());

        List<?> shown = ReelsTab.tabs(list);

        assertEquals(Arrays.asList(Tab.FEED, Tab.CREATION), shown);
        assertEquals("the built list was changed", built(), list);
    }

    @Test
    public void theBarNeverEndsUpEmpty() {
        Settings.HIDE_SEARCH_TAB.save(true);
        Settings.HIDE_CREATE_TAB.save(true);
        Settings.HIDE_PROFILE_TAB.save(true);
        Settings.HIDE_REELS_TAB.save(true);
        List<Tab> onlyHidden = Arrays.asList(Tab.SEARCH, Tab.PROFILE);

        assertSame(onlyHidden, ReelsTab.tabs(onlyHidden));
        assertEquals("Home is never hidden", Collections.singletonList(Tab.FEED), ReelsTab.tabs(built()));
        assertSame(Collections.emptyList(), ReelsTab.tabs(Collections.emptyList()));
    }

    @Test
    public void aTabTheListDoesNotHoldChangesNothing() {
        Settings.HIDE_SEARCH_TAB.save(true);
        List<Tab> noSearch = Arrays.asList(Tab.FEED, Tab.PROFILE);

        assertSame(noSearch, ReelsTab.tabs(noSearch));
        List<String> strings = Arrays.asList("SEARCH", "FEED");
        assertEquals("names that are not tabs stay", strings, ReelsTab.tabs(strings));
    }

    @Test
    public void aSwitchMeantForAHiddenSearchOrProfileLandsOnHome() {
        Settings.HIDE_SEARCH_TAB.save(true);
        assertSame(Tab.FEED, ReelsTab.tab(Tab.SEARCH));
        assertSame(Tab.PROFILE, ReelsTab.tab(Tab.PROFILE));
        Settings.HIDE_PROFILE_TAB.save(true);
        assertSame(Tab.FEED, ReelsTab.tab(Tab.PROFILE));
        assertSame(Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
    }

    @Test
    public void createIsNeverRedirectedBecauseInstagramOpensItsCameraThroughIt() {
        Settings.HIDE_CREATE_TAB.save(true);
        assertSame(Tab.CREATION, ReelsTab.tab(Tab.CREATION));
        assertSame(Tab.DIRECT, ReelsTab.tab(Tab.DIRECT));
    }

    @Test
    public void hideAndShowReelsKeepTheirOrderOfPrecedence() {
        Settings.SHOW_REELS_TAB.save(true);
        Settings.HIDE_REELS_TAB.save(true);
        assertEquals(Arrays.asList(Tab.FEED, Tab.SEARCH, Tab.CREATION, Tab.PROFILE), ReelsTab.tabs(built()));
        assertSame(Tab.FEED, ReelsTab.tab(Tab.CLIPS));

        // Hide off, Show on: Reels comes back after Home even when another tab is hidden.
        Settings.HIDE_REELS_TAB.save(false);
        Settings.HIDE_SEARCH_TAB.save(true);
        List<Tab> noReels = Arrays.asList(Tab.FEED, Tab.SEARCH, Tab.PROFILE);
        assertEquals(Arrays.asList(Tab.FEED, Tab.CLIPS, Tab.PROFILE), ReelsTab.tabs(noReels));
    }

    @Test
    public void eachHiddenTabIsCountedUnderItsOwnLine() {
        HookStatus.clear();
        Settings.HIDE_SEARCH_TAB.save(true);
        Settings.HIDE_CREATE_TAB.save(true);
        Settings.HIDE_PROFILE_TAB.save(true);
        Settings.HIDE_REELS_TAB.save(true);

        ReelsTab.tabs(built());

        String report = String.join(" | ", HookStatus.report());
        for (String label : Arrays.asList("Search tab hidden 1", "Create tab hidden 1", "Profile tab hidden 1", "Reels tab hidden 1")) {
            assertTrue(label + " in " + report, report.contains(label));
        }
        assertTrue(report, report.contains(FamilyNames.REELS_TAB));
    }

    @Test
    public void pausedOrNotReadySettingsLeaveTheBarAsBuilt() {
        Settings.HIDE_SEARCH_TAB.save(true);
        List<Tab> list = built();
        SettingsContextRule.withoutContext(() -> {
            assertSame(list, ReelsTab.tabs(list));
            assertSame(Tab.SEARCH, ReelsTab.tab(Tab.SEARCH));
        });
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try {
            assertSame(list, ReelsTab.tabs(list));
            assertSame(Tab.SEARCH, ReelsTab.tab(Tab.SEARCH));
        } finally {
            PauseForTests.resume();
        }
    }
}
