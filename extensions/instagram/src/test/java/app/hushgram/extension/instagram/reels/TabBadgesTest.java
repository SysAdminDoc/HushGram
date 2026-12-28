/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.Arrays;
import java.util.Collections;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Hide badges on tabs: a picked tab's badge stays off and every other tab keeps its own, tab by tab,
 * with nothing picked to start.
 */
@RunWith(RobolectricTestRunner.class)
public class TabBadgesTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** Instagram's tab enum as its setup names the tabs. */
    private enum Tab { FEED, SEARCH, CLIPS, DIRECT, NEWS, CREATION, PROFILE }

    @Before
    public void prepare() {
        reset();
    }

    @After
    public void restore() {
        reset();
    }

    private static void reset() {
        Settings.HIDDEN_TAB_BADGES.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    private static String report() {
        return String.join("\n", HookStatus.report());
    }

    @Test
    public void nothingIsPickedToStartAndEveryBadgeShows() {
        assertEquals("", Settings.HIDDEN_TAB_BADGES.defaultValue);
        assertTrue("a badge already drawn goes on a new session", Settings.HIDDEN_TAB_BADGES.rebootApp);
        for (Tab tab : Tab.values()) assertEquals(tab.name(), 0, TabBadges.hidden(tab));
        assertFalse(report().contains(TabBadges.COUNT_HIDDEN));
    }

    @Test
    public void eachPickedTabLosesItsBadgeAndTheOthersKeepTheirs() {
        for (String picked : TabBadges.CHOICES) {
            Settings.HIDDEN_TAB_BADGES.save(picked);
            for (Tab tab : Tab.values()) {
                assertEquals(picked + " picked, " + tab, tab.name().equals(picked) ? 1 : 0, TabBadges.hidden(tab));
            }
        }
        assertTrue(report(), report().contains(TabBadges.COUNT_HIDDEN));

        Settings.HIDDEN_TAB_BADGES.save("FEED,DIRECT,PROFILE");
        assertEquals(1, TabBadges.hidden(Tab.FEED));
        assertEquals(1, TabBadges.hidden(Tab.DIRECT));
        assertEquals(0, TabBadges.hidden(Tab.CLIPS));
    }

    @Test
    public void pausedOrWithoutATabEveryBadgeShows() {
        Settings.HIDDEN_TAB_BADGES.save("FEED,PROFILE");
        assertEquals("not Instagram's tab", 0, TabBadges.hidden("FEED"));
        assertEquals(0, TabBadges.hidden(null));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(0, TabBadges.hidden(Tab.FEED));
        assertFalse(report().contains(TabBadges.COUNT_HIDDEN));
    }

    @Test
    public void theSavedChoiceHoldsKnownTabsOnceInTheBarsOrder() {
        assertEquals(Arrays.asList("FEED", "PROFILE"), TabBadges.parse(" PROFILE ,FEED,CREATION,FEED,nonsense"));
        assertEquals(Collections.emptyList(), TabBadges.parse(""));
        assertEquals(Collections.emptyList(), TabBadges.parse(null));
        assertEquals("SEARCH,DIRECT", TabBadges.join(Arrays.asList("DIRECT", "SEARCH", "DIRECT")));
        assertEquals("", TabBadges.join(Collections.emptyList()));
    }
}
