/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.PreferenceGroup;
import java.util.EnumSet;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Full screen Reels sits under Reels and Full screen Home under Feed, both start off, are kept in a backup and answer off while paused. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class FullScreenBarsSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.FULL_SCREEN_REELS.resetToDefault();
        Settings.FILL_REEL_SCREEN.resetToDefault();
        Settings.FIT_REEL_SCREEN.resetToDefault();
        Settings.HIDE_REEL_COVER.resetToDefault();
        Settings.FULL_SCREEN_HOME.resetToDefault();
        Settings.FULL_SCREEN_MESSAGES.resetToDefault();
        Settings.FULL_SCREEN_STORIES.resetToDefault();
        Settings.FULL_SCREEN_EXPLORE.resetToDefault();
        Settings.FULL_SCREEN_PROFILE.resetToDefault();
        Settings.FILL_STORY_SCREEN.resetToDefault();
        Settings.FULL_SCREEN_HIDES.resetToDefault();
        Settings.SEE_THROUGH_STATUS_BAR.resetToDefault();
        Settings.SEE_THROUGH_STATUS_BAR_REELS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.FULL_SCREEN_REELS.resetToDefault();
        Settings.FILL_REEL_SCREEN.resetToDefault();
        Settings.FIT_REEL_SCREEN.resetToDefault();
        Settings.HIDE_REEL_COVER.resetToDefault();
        Settings.FULL_SCREEN_HOME.resetToDefault();
        Settings.FULL_SCREEN_MESSAGES.resetToDefault();
        Settings.FULL_SCREEN_STORIES.resetToDefault();
        Settings.FULL_SCREEN_EXPLORE.resetToDefault();
        Settings.FULL_SCREEN_PROFILE.resetToDefault();
        Settings.FILL_STORY_SCREEN.resetToDefault();
        Settings.FULL_SCREEN_HIDES.resetToDefault();
        Settings.SEE_THROUGH_STATUS_BAR.resetToDefault();
        Settings.SEE_THROUGH_STATUS_BAR_REELS.resetToDefault();
        Settings.REELS_LIGHT_BARS.resetToDefault();
        PatchFamily.reelsLightBarsForTests = null;
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(EnumSet<PatchFamily> build) throws Exception {
        PatchFamily.inBuildForTests = build;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    @Test public void reelsIsUnderReelsAndHomeIsUnderFeedAndBothStartOff() throws Exception {
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
        android.preference.Preference reels = page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_REELS.key);
        android.preference.Preference home = page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_HOME.key);
        assertNotNull(reels);
        assertNotNull(home);
        assertEquals("Full screen Reels", reels.getTitle().toString());
        assertEquals("Full screen Home", home.getTitle().toString());
        assertEquals("Reels", ((PreferenceGroup) reels.getParent()).getTitle().toString());
        assertEquals("Feed", ((PreferenceGroup) home.getParent()).getTitle().toString());
        assertFalse(Settings.FULL_SCREEN_REELS.get());
        assertFalse(Settings.FULL_SCREEN_HOME.get());
        assertEquals("Full screen Reels and Home", PatchFamily.FULL_SCREEN_BARS.patchName);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FULL_SCREEN_REELS.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FULL_SCREEN_HOME.key));
    }
    @Test public void savedSwitchesAnswerOffWhilePaused() throws Exception {
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
        Settings.FULL_SCREEN_REELS.save(true);
        Settings.FULL_SCREEN_HOME.save(true);
        assertTrue(Settings.FULL_SCREEN_REELS.get());
        assertTrue(Settings.FULL_SCREEN_HOME.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.FULL_SCREEN_REELS.get());
        assertFalse(Settings.FULL_SCREEN_HOME.get());
        assertTrue(Settings.FULL_SCREEN_REELS.savedValue());
    }
    @Test public void missingPatchHasNoSwitches() throws Exception {
        open(EnumSet.noneOf(PatchFamily.class));
        assertNull(page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_REELS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_HOME.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_MESSAGES.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_HIDES.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.FIT_REEL_SCREEN.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.FILL_STORY_SCREEN.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_STORIES.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_EXPLORE.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_PROFILE.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SEE_THROUGH_STATUS_BAR.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SEE_THROUGH_STATUS_BAR_REELS.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.FULL_SCREEN_HIDES.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.FULL_SCREEN_EXPLORE.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.FILL_STORY_SCREEN.key));
    }

    /** #436: Stories fill the screen sits under Stories, starts off, needs no other switch, is backed up and answers off while paused. */
    @Test public void storiesFillTheScreenIsUnderStoriesAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.FILL_STORY_SCREEN.key);
        assertNotNull(row);
        assertEquals("Stories fill the screen", row.getTitle().toString());
        assertEquals("On a tall screen a story covers the whole screen, with the reply bar on top of it like on shorter "
                + "phones, instead of a rounded card above the bar.", row.getSummary().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(Settings.FILL_STORY_SCREEN.defaultValue);
        assertFalse(Settings.FILL_STORY_SCREEN.get());
        assertFalse(app.hushgram.extension.instagram.reels.ReelFill.story());
        assertTrue("needs no other switch", Settings.FILL_STORY_SCREEN.isAvailable());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FILL_STORY_SCREEN.key));

        Settings.FILL_STORY_SCREEN.save(true);
        assertTrue(app.hushgram.extension.instagram.reels.ReelFill.story());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.FILL_STORY_SCREEN.get());
        assertFalse("a paused story keeps Instagram's card", app.hushgram.extension.instagram.reels.ReelFill.story());
        assertTrue(Settings.FILL_STORY_SCREEN.savedValue());
    }

    /** #231: Bars to hide sits right under Full screen Reels, starts at both and waits for a switch. */
    @Test public void barsToHideSitsUnderFullScreenReelsAndStartsAtBoth() throws Exception {
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
        android.preference.Preference reels = page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_REELS.key);
        android.preference.ListPreference row =
                (android.preference.ListPreference) page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_HIDES.key);
        assertNotNull(row);
        PreferenceGroup group = (PreferenceGroup) reels.getParent();
        assertSame(group, row.getParent());
        int at = -1;
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            if (group.getPreference(i) == reels) at = i;
        }
        assertSame("right under Full screen Reels", row, group.getPreference(at + 1));
        assertEquals("Bars to hide", row.getTitle().toString());
        assertArrayEquals(new CharSequence[] {"Both bars", "The status bar only", "The navigation bar only"}, row.getEntries());
        assertArrayEquals(new CharSequence[] {"BOTH", "STATUS_BAR", "NAVIGATION_BAR"}, row.getEntryValues());
        assertEquals("BOTH", row.getValue());
        assertEquals(app.hushgram.extension.instagram.reels.HiddenBars.BOTH, Settings.FULL_SCREEN_HIDES.get());
        assertFalse(Settings.FULL_SCREEN_HIDES.isAvailable());
        assertEquals("Turn on Full screen Reels, Full screen Home or Full screen Messages to use this choice.", row.getSummary().toString());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FULL_SCREEN_HIDES.key));
    }

    /** #288: Full screen Messages sits under Messages, starts off, is backed up, wakes Bars to hide and answers off while paused. */
    @Test public void messagesIsUnderMessagesAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_MESSAGES.key);
        assertNotNull(row);
        assertEquals("Full screen Messages", row.getTitle().toString());
        assertEquals("Hides the status bar and the navigation bar while your messages or a chat shows. Swipe in from "
                + "the edge to bring them back for a moment. Back and the keyboard work as usual.", row.getSummary().toString());
        assertEquals("Messages", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(Settings.FULL_SCREEN_MESSAGES.get());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FULL_SCREEN_MESSAGES.key));

        page.searchSettings("full screen reels and home");
        assertNotNull("the patch's name finds it", row.getParent());
        page.searchSettings("");

        assertFalse(Settings.FULL_SCREEN_HIDES.isAvailable());
        Settings.FULL_SCREEN_MESSAGES.save(true);
        assertTrue("Bars to hide picks for it too", Settings.FULL_SCREEN_HIDES.isAvailable());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.FULL_SCREEN_MESSAGES.get());
        assertTrue(Settings.FULL_SCREEN_MESSAGES.savedValue());
    }

    /**
     * #187: Full screen stories sits under Stories, Full screen Explore under Explore and Full screen
     * profile under Profiles, each with only this patch in the build. Each starts off, is backed up,
     * wakes Bars to hide on its own and answers off while paused.
     */
    @Test public void storiesExploreAndProfileHaveTheirOwnSwitches() throws Exception {
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
        Object[][] rows = {
                {Settings.FULL_SCREEN_STORIES, "Full screen stories", "Stories",
                        "Hides the status bar and the navigation bar while a story shows. Swipe in from the edge to "
                                + "bring them back for a moment."},
                {Settings.FULL_SCREEN_EXPLORE, "Full screen Explore", "Explore",
                        "Hides the status bar and the navigation bar while Explore shows. Swipe in from the edge to "
                                + "bring them back for a moment."},
                {Settings.FULL_SCREEN_PROFILE, "Full screen profile", "Profiles",
                        "Hides the status bar and the navigation bar while your profile tab shows. Swipe in from the "
                                + "edge to bring them back for a moment."},
        };
        for (Object[] expected : rows) {
            app.hushgram.extension.shared.settings.BooleanSetting setting =
                    (app.hushgram.extension.shared.settings.BooleanSetting) expected[0];
            android.preference.Preference row = page.getPreferenceScreen().findPreference(setting.key);
            assertNotNull(expected[1].toString(), row);
            assertEquals(expected[1], row.getTitle().toString());
            assertEquals(expected[3], row.getSummary().toString());
            assertEquals(expected[2], ((PreferenceGroup) row.getParent()).getTitle().toString());
            assertFalse(setting.defaultValue);
            assertFalse(setting.get());
            assertTrue(ConfigurationBackup.eligible().containsKey(setting.key));

            assertFalse(Settings.FULL_SCREEN_HIDES.isAvailable());
            setting.save(true);
            assertTrue(expected[1] + " wakes Bars to hide", Settings.FULL_SCREEN_HIDES.isAvailable());
            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertFalse(setting.get());
            assertTrue(setting.savedValue());
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
            setting.save(false);
        }
    }

    /** #231: with either switch on the row says what each choice hides. */
    @Test public void barsToHideSaysWhatEachChoiceHides() throws Exception {
        Settings.FULL_SCREEN_HOME.save(true);
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
        android.preference.ListPreference row =
                (android.preference.ListPreference) page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_HIDES.key);
        assertTrue(Settings.FULL_SCREEN_HIDES.isAvailable());
        assertEquals("Full screen Reels and Home hide the status bar and the navigation bar.", row.getSummary().toString());
        row.setValue("STATUS_BAR");
        assertEquals("Full screen Reels and Home hide only the status bar at the top. The navigation bar stays.",
                row.getSummary().toString());
        row.setValue("NAVIGATION_BAR");
        assertEquals("Full screen Reels and Home hide only the navigation bar at the bottom. The status bar stays.",
                row.getSummary().toString());
    }

    /** #288: Fill the screen sits right under Bars to hide, starts off, waits for Full screen Reels, is backed up and answers off while paused. */
    @Test public void fillTheScreenSitsUnderBarsToHideAndWaitsForFullScreenReels() throws Exception {
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
        android.preference.Preference bars = page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_HIDES.key);
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.FILL_REEL_SCREEN.key);
        assertNotNull(row);
        PreferenceGroup group = (PreferenceGroup) bars.getParent();
        assertSame(group, row.getParent());
        int at = -1;
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            if (group.getPreference(i) == bars) at = i;
        }
        assertSame("right under Bars to hide", row, group.getPreference(at + 1));
        assertEquals("Fill the screen", row.getTitle().toString());
        assertFalse(Settings.FILL_REEL_SCREEN.defaultValue);
        assertFalse(Settings.FILL_REEL_SCREEN.isAvailable());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FILL_REEL_SCREEN.key));

        Settings.FULL_SCREEN_REELS.save(true);
        assertTrue(Settings.FILL_REEL_SCREEN.isAvailable());
        Settings.FILL_REEL_SCREEN.save(true);
        assertTrue(Settings.FILL_REEL_SCREEN.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.FILL_REEL_SCREEN.get());
        assertTrue(Settings.FILL_REEL_SCREEN.savedValue());
    }

    /** piko #2183: Show the whole reel sits right under Fill the screen, starts off, needs no other switch, is backed up and answers off while paused. */
    @Test public void showTheWholeReelSitsUnderFillTheScreenAndStandsAlone() throws Exception {
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
        android.preference.Preference fill = page.getPreferenceScreen().findPreference(Settings.FILL_REEL_SCREEN.key);
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.FIT_REEL_SCREEN.key);
        assertNotNull(row);
        PreferenceGroup group = (PreferenceGroup) fill.getParent();
        assertSame(group, row.getParent());
        int at = -1;
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            if (group.getPreference(i) == fill) at = i;
        }
        assertSame("right under Fill the screen", row, group.getPreference(at + 1));
        assertEquals("Show the whole reel", row.getTitle().toString());
        assertEquals("Every reel fits inside the screen, with black bars where its shape differs, so nothing is cut off at "
                + "the sides. Works without Full screen Reels and wins over Fill the screen.", row.getSummary().toString());
        assertFalse(Settings.FIT_REEL_SCREEN.defaultValue);
        assertFalse(Settings.FULL_SCREEN_REELS.get());
        assertTrue("needs no other switch", Settings.FIT_REEL_SCREEN.isAvailable());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FIT_REEL_SCREEN.key));

        Settings.FIT_REEL_SCREEN.save(true);
        assertTrue(Settings.FIT_REEL_SCREEN.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.FIT_REEL_SCREEN.get());
        assertTrue(Settings.FIT_REEL_SCREEN.savedValue());
    }

    /**
     * #740: Hide the cover before a reel plays sits right under Show the whole reel, comes with Full screen Reels and
     * Home, starts off, needs no other switch and no restart, is backed up and answers off while paused.
     */
    @Test public void hideTheCoverSitsUnderShowTheWholeReelAndStandsAlone() throws Exception {
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
        android.preference.Preference fit = page.getPreferenceScreen().findPreference(Settings.FIT_REEL_SCREEN.key);
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.HIDE_REEL_COVER.key);
        assertNotNull(row);
        PreferenceGroup group = (PreferenceGroup) fit.getParent();
        assertSame(group, row.getParent());
        int at = -1;
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            if (group.getPreference(i) == fit) at = i;
        }
        assertSame("right under Show the whole reel", row, group.getPreference(at + 1));
        assertEquals("Hide the cover before a reel plays", row.getTitle().toString());
        assertEquals("A reel stays black until its video starts, instead of showing its cover picture first. Works "
                + "without Full screen Reels.", row.getSummary().toString());
        assertTrue(PatchFamily.FULL_SCREEN_BARS.switches.contains(Settings.HIDE_REEL_COVER));
        assertFalse(Settings.HIDE_REEL_COVER.defaultValue);
        assertFalse("each bind reads the switch, so no restart prompt", Settings.HIDE_REEL_COVER.rebootApp);
        assertFalse(Settings.FULL_SCREEN_REELS.get());
        assertTrue("needs no other switch", Settings.HIDE_REEL_COVER.isAvailable());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_REEL_COVER.key));

        Settings.HIDE_REEL_COVER.save(true);
        assertTrue(Settings.HIDE_REEL_COVER.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.HIDE_REEL_COVER.get());
        assertTrue(Settings.HIDE_REEL_COVER.savedValue());
    }

    /**
     * #919: See-through status bar sits under Layout with only this patch in the build, starts off, needs no
     * restart, is backed up, leaves Bars to hide asleep, since it hides no bar, and answers off while paused.
     */
    @Test public void seeThroughStatusBarIsUnderLayoutAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.SEE_THROUGH_STATUS_BAR.key);
        assertNotNull(row);
        assertEquals("See-through status bar", row.getTitle().toString());
        assertEquals("Home's posts scroll up behind the clock instead of stopping under a strip. "
                + "Home's top bar stays below the clock, and other pages look as they always do.", row.getSummary().toString());
        assertEquals("Layout", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(Settings.SEE_THROUGH_STATUS_BAR.defaultValue);
        assertFalse(Settings.SEE_THROUGH_STATUS_BAR.get());
        assertFalse("read as the screen changes", Settings.SEE_THROUGH_STATUS_BAR.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SEE_THROUGH_STATUS_BAR.key));

        Settings.SEE_THROUGH_STATUS_BAR.save(true);
        assertFalse("it hides no bar", Settings.FULL_SCREEN_HIDES.isAvailable());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.SEE_THROUGH_STATUS_BAR.get());
        assertTrue(Settings.SEE_THROUGH_STATUS_BAR.savedValue());
    }

    /**
     * Discussion #1078: See-through status bar on Reels sits right under Hide the cover before a reel plays with only
     * this patch in the build, starts off, needs no other switch, offers Restart now when flipped (the Reels viewer
     * built with every switch off hears the status bar's height only once), is backed up, leaves Bars to hide asleep,
     * since it hides no bar, and answers off while paused.
     */
    @Test public void seeThroughStatusBarOnReelsSitsUnderHideTheCoverAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
        android.preference.Preference cover = page.getPreferenceScreen().findPreference(Settings.HIDE_REEL_COVER.key);
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.SEE_THROUGH_STATUS_BAR_REELS.key);
        assertNotNull(row);
        PreferenceGroup group = (PreferenceGroup) cover.getParent();
        assertSame(group, row.getParent());
        assertEquals("Reels", group.getTitle().toString());
        int at = -1;
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            if (group.getPreference(i) == cover) at = i;
        }
        assertSame("right under Hide the cover before a reel plays", row, group.getPreference(at + 1));
        assertEquals("See-through status bar on Reels", row.getTitle().toString());
        assertEquals("A reel plays up behind the clock instead of under a black strip, with a soft shade at the top so "
                + "the clock stays easy to read. The Reels top bar sits below the clock. When Full screen Reels hides "
                + "the status bar, that comes first.", row.getSummary().toString());
        assertTrue(PatchFamily.FULL_SCREEN_BARS.switches.contains(Settings.SEE_THROUGH_STATUS_BAR_REELS));
        assertFalse(Settings.SEE_THROUGH_STATUS_BAR_REELS.defaultValue);
        assertFalse(Settings.SEE_THROUGH_STATUS_BAR_REELS.get());
        assertTrue("offers Restart now", Settings.SEE_THROUGH_STATUS_BAR_REELS.rebootApp);
        assertTrue("needs no other switch", Settings.SEE_THROUGH_STATUS_BAR_REELS.isAvailable());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SEE_THROUGH_STATUS_BAR_REELS.key));

        Settings.SEE_THROUGH_STATUS_BAR_REELS.save(true);
        assertTrue(Settings.SEE_THROUGH_STATUS_BAR_REELS.get());
        assertFalse("it hides no bar", Settings.FULL_SCREEN_HIDES.isAvailable());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.SEE_THROUGH_STATUS_BAR_REELS.get());
        assertTrue(Settings.SEE_THROUGH_STATUS_BAR_REELS.savedValue());
    }

    /**
     * #1092: Space above the tab bar is a slider right under See-through status bar on Reels, 0 to 60 dp in 2 dp
     * notches. It starts at 0, where Instagram puts a reel, needs no switch and no restart, goes in a backup, has a
     * picture, and is gone without the patch.
     */
    @Test public void spaceAboveTheTabBarIsASliderUnderSeeThroughOnReels() throws Exception {
        try {
            open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
            android.preference.Preference through = page.getPreferenceScreen().findPreference(Settings.SEE_THROUGH_STATUS_BAR_REELS.key);
            android.preference.Preference found = page.getPreferenceScreen().findPreference(Settings.REEL_TAB_BAR_GAP.key);
            assertTrue(String.valueOf(found), found instanceof HushgramPreferenceFragment.SliderRow);
            HushgramPreferenceFragment.SliderRow row = (HushgramPreferenceFragment.SliderRow) found;
            PreferenceGroup group = (PreferenceGroup) through.getParent();
            assertSame(group, row.getParent());
            assertEquals("Reels", group.getTitle().toString());
            int at = -1;
            for (int i = 0; i < group.getPreferenceCount(); i++) {
                if (group.getPreference(i) == through) at = i;
            }
            assertSame("right under See-through status bar on Reels", row, group.getPreference(at + 1));
            assertEquals("Space above the tab bar", row.getTitle().toString());
            assertEquals("0 dp (standard)", String.valueOf(row.getSummary()));
            android.view.View view = row.getView(null, (android.view.ViewGroup) controller.get().findViewById(android.R.id.content));
            android.widget.SeekBar slider = (android.widget.SeekBar) view.findViewWithTag("hushgram_slider");
            assertNotNull("the row carries its slider", slider);
            assertEquals("0 to 60 dp in 2 dp notches", 30, slider.getMax());
            assertEquals(0, slider.getProgress());
            row.choose(38);
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            assertEquals(38, (int) Settings.REEL_TAB_BAR_GAP.savedValue());
            assertEquals("38 dp", String.valueOf(row.getSummary()));
            assertEquals(Integer.valueOf(0), Settings.REEL_TAB_BAR_GAP.defaultValue);
            assertTrue("needs no switch", Settings.REEL_TAB_BAR_GAP.isAvailable());
            assertFalse("read as the screen is drawn, so no restart", Settings.REEL_TAB_BAR_GAP.rebootApp);
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_TAB_BAR_GAP.key));
            assertTrue("a picture of the space", SettingPictures.has(Settings.REEL_TAB_BAR_GAP.key));
            controller.close();
            controller = null;

            open(EnumSet.of(PatchFamily.FEED_HEADER_LINE));
            assertNull(page.getPreferenceScreen().findPreference(Settings.REEL_TAB_BAR_GAP.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.REEL_TAB_BAR_GAP.key));
        } finally {
            Settings.REEL_TAB_BAR_GAP.resetToDefault();
        }
    }

    /**
     * #1173: Light bars on Reels sits right under Space above the tab bar, starts off, needs no other switch and no
     * restart, goes in a backup, has a picture, answers off while paused, and is gone without the patch.
     */
    @Test public void lightBarsOnReelsSitsUnderSpaceAboveTheTabBarAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
        android.preference.Preference gap = page.getPreferenceScreen().findPreference(Settings.REEL_TAB_BAR_GAP.key);
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.REELS_LIGHT_BARS.key);
        assertNotNull(row);
        PreferenceGroup group = (PreferenceGroup) gap.getParent();
        assertSame(group, row.getParent());
        assertEquals("Reels", group.getTitle().toString());
        int at = -1;
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            if (group.getPreference(i) == gap) at = i;
        }
        assertSame("right under Space above the tab bar", row, group.getPreference(at + 1));
        assertEquals("Light bars on Reels", row.getTitle().toString());
        assertEquals("In the light theme, the status bar, the tab bar and the navigation bar stay light on the Reels tab, "
                + "like on the other tabs. See-through status bar on Reels comes first.", row.getSummary().toString());
        assertTrue(PatchFamily.FULL_SCREEN_BARS.switches.contains(Settings.REELS_LIGHT_BARS));
        assertFalse(Settings.REELS_LIGHT_BARS.defaultValue);
        assertFalse(Settings.REELS_LIGHT_BARS.get());
        assertFalse("read as the tab comes to the front, so no restart", Settings.REELS_LIGHT_BARS.rebootApp);
        assertTrue("needs no other switch", Settings.REELS_LIGHT_BARS.isAvailable());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REELS_LIGHT_BARS.key));
        assertTrue("a picture of the bars", SettingPictures.has(Settings.REELS_LIGHT_BARS.key));

        Settings.REELS_LIGHT_BARS.save(true);
        assertTrue(Settings.REELS_LIGHT_BARS.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.REELS_LIGHT_BARS.get());
        assertTrue(Settings.REELS_LIGHT_BARS.savedValue());
        controller.close();
        controller = null;

        open(EnumSet.noneOf(PatchFamily.class));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REELS_LIGHT_BARS.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.REELS_LIGHT_BARS.key));
    }

    /** A build whose dark look didn't match keeps Full screen Reels, offers no Light bars switch that does nothing, and says so. */
    @Test public void aBuildWithoutTheLightBarsHooksHasNoSwitchAndSaysSo() throws Exception {
        PatchFamily.reelsLightBarsForTests = false;
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_REELS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REELS_LIGHT_BARS.key));
        java.util.List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.FULL_SCREEN_BARS), false);
        assertTrue(report.toString(), report.contains(
                "  Light bars on Reels: not in this build (Instagram's dark look for the window didn't match)"));
    }
}
