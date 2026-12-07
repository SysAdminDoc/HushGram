/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.Preference;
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
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Hide the top bar on the Reels tab sits under Reels with Clean up Reels' other switches, starts off, is kept in a backup and answers off while paused. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class ReelsTopBarSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.HIDE_REELS_TOP_BAR.resetToDefault();
        Settings.HIDE_REELS_CREATE_BUTTON.resetToDefault();
        Settings.HIDE_SAVED_REELS_CREATE_BUTTON.resetToDefault();
        Settings.HIDE_REELS_YOUR_ALGORITHM.resetToDefault();
        Settings.HIDE_REELS_FRIENDS_TAB.resetToDefault();
        Settings.SHOW_REELS_FRIENDS_TAB.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.HIDE_REELS_TOP_BAR.resetToDefault();
        Settings.HIDE_REELS_CREATE_BUTTON.resetToDefault();
        Settings.HIDE_SAVED_REELS_CREATE_BUTTON.resetToDefault();
        Settings.HIDE_REELS_YOUR_ALGORITHM.resetToDefault();
        Settings.HIDE_REELS_FRIENDS_TAB.resetToDefault();
        Settings.SHOW_REELS_FRIENDS_TAB.resetToDefault();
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
    @Test public void itIsUnderReelsAfterTheOtherCleanUpSwitchesAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        Preference row = page.getPreferenceScreen().findPreference(Settings.HIDE_REELS_TOP_BAR.key);
        assertNotNull(row);
        assertEquals("Hide the top bar on the Reels tab", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().contains("The camera still opens from Home."));
        PreferenceGroup reels = (PreferenceGroup) row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        Preference everywhere = page.getPreferenceScreen().findPreference(Settings.HIDE_REEL_COMMENT_BAR_EVERYWHERE.key);
        assertNotNull(everywhere);
        assertTrue("after the comment bar switches", row.getOrder() > everywhere.getOrder()
                || indexIn(reels, row) > indexIn(reels, everywhere));
        assertFalse(Settings.HIDE_REELS_TOP_BAR.get());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_REELS_TOP_BAR.key));
    }
    /** #680: the switch for every other viewer's bar, the one with Explore's back arrow, starts off. */
    @Test public void theOtherReelsBarSwitchIsThereAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        Preference row = page.getPreferenceScreen().findPreference(Settings.HIDE_OTHER_REELS_TOP_BAR.key);
        assertNotNull(row);
        assertEquals("Hide the top bar on other reels", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().contains("from Explore"));
        assertEquals(Boolean.FALSE, Settings.HIDE_OTHER_REELS_TOP_BAR.defaultValue);
        assertFalse("checked each search, no restart", Settings.HIDE_OTHER_REELS_TOP_BAR.rebootApp);
        assertFalse(Settings.HIDE_OTHER_REELS_TOP_BAR.get());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_OTHER_REELS_TOP_BAR.key));
        assertTrue(PatchFamily.REEL_DECLUTTER.switches.contains(Settings.HIDE_OTHER_REELS_TOP_BAR));
    }
    private static int indexIn(PreferenceGroup group, Preference wanted) {
        for (int i = 0; i < group.getPreferenceCount(); i++) if (group.getPreference(i) == wanted) return i;
        return -1;
    }
    @Test public void theSavedSwitchAnswersOffWhilePaused() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        Settings.HIDE_REELS_TOP_BAR.save(true);
        assertTrue(Settings.HIDE_REELS_TOP_BAR.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.HIDE_REELS_TOP_BAR.get());
        assertTrue(Settings.HIDE_REELS_TOP_BAR.savedValue());
    }
    @Test public void withoutCleanUpReelsThereIsNoSwitch() throws Exception {
        open(EnumSet.noneOf(PatchFamily.class));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_REELS_TOP_BAR.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_OTHER_REELS_TOP_BAR.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_REELS_CREATE_BUTTON.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_SAVED_REELS_CREATE_BUTTON.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_REELS_YOUR_ALGORITHM.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.HIDE_SAVED_REELS_CREATE_BUTTON.key));
    }
    /**
     * The Create and Your algorithm switches (#177, #217) follow the top bar's, each its own row, with
     * the saved reels Create switch (#620) between them.
     */
    @Test public void theButtonSwitchesFollowTheTopBarAndStartOff() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        Preference bar = page.getPreferenceScreen().findPreference(Settings.HIDE_REELS_TOP_BAR.key);
        Preference create = page.getPreferenceScreen().findPreference(Settings.HIDE_REELS_CREATE_BUTTON.key);
        Preference saved = page.getPreferenceScreen().findPreference(Settings.HIDE_SAVED_REELS_CREATE_BUTTON.key);
        Preference algorithm = page.getPreferenceScreen().findPreference(Settings.HIDE_REELS_YOUR_ALGORITHM.key);
        assertNotNull(create);
        assertNotNull(saved);
        assertNotNull(algorithm);
        assertEquals("Hide the Create button on reels", create.getTitle().toString());
        assertTrue(create.getSummary().toString(), create.getSummary().toString().contains("The rest of the bar stays."));
        assertEquals("Hide the Create button on saved reels", saved.getTitle().toString());
        assertEquals("Takes the plus button off the top of reels you open from Saved or a collection and closes "
                + "up the gap. The Reels tab and other reels keep theirs.", saved.getSummary().toString());
        assertEquals("Hide Your algorithm on reels", algorithm.getTitle().toString());
        PreferenceGroup reels = (PreferenceGroup) bar.getParent();
        Preference other = page.getPreferenceScreen().findPreference(Settings.HIDE_OTHER_REELS_TOP_BAR.key);
        assertEquals("the other reels' bar switch sits right under the Reels tab's", indexIn(reels, bar) + 1, indexIn(reels, other));
        assertEquals(indexIn(reels, other) + 1, indexIn(reels, create));
        assertEquals(indexIn(reels, create) + 1, indexIn(reels, saved));
        assertEquals(indexIn(reels, saved) + 1, indexIn(reels, algorithm));
        assertEquals(Boolean.FALSE, Settings.HIDE_SAVED_REELS_CREATE_BUTTON.defaultValue);
        assertFalse("checked each search, no restart", Settings.HIDE_SAVED_REELS_CREATE_BUTTON.rebootApp);
        for (BooleanSetting setting : new BooleanSetting[] {Settings.HIDE_REELS_CREATE_BUTTON,
                Settings.HIDE_SAVED_REELS_CREATE_BUTTON, Settings.HIDE_REELS_YOUR_ALGORITHM}) {
            assertFalse(setting.key, setting.get());
            assertTrue(setting.key, ConfigurationBackup.eligible().containsKey(setting.key));
        }
    }

    /** The Friends tab switch (#300) comes right after Your algorithm, off, and goes with the patch. */
    @Test public void theFriendsTabSwitchFollowsYourAlgorithmAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        Preference algorithm = page.getPreferenceScreen().findPreference(Settings.HIDE_REELS_YOUR_ALGORITHM.key);
        Preference friends = page.getPreferenceScreen().findPreference(Settings.HIDE_REELS_FRIENDS_TAB.key);
        assertNotNull(friends);
        assertEquals("Hide the Friends tab on Reels", friends.getTitle().toString());
        assertTrue(friends.getSummary().toString(), friends.getSummary().toString().contains("Reels stays where it is."));
        PreferenceGroup reels = (PreferenceGroup) algorithm.getParent();
        assertEquals(indexIn(reels, algorithm) + 1, indexIn(reels, friends));
        assertFalse(Settings.HIDE_REELS_FRIENDS_TAB.get());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_REELS_FRIENDS_TAB.key));
        controller.close();
        controller = null;
        open(EnumSet.noneOf(PatchFamily.class));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_REELS_FRIENDS_TAB.key));
    }

    /** Show the Friends tab (#499) comes right after Hide the Friends tab, off, takes a restart and goes with the patch. */
    @Test public void showTheFriendsTabFollowsHideItAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        Preference hide = page.getPreferenceScreen().findPreference(Settings.HIDE_REELS_FRIENDS_TAB.key);
        Preference show = page.getPreferenceScreen().findPreference(Settings.SHOW_REELS_FRIENDS_TAB.key);
        assertNotNull(show);
        assertEquals("Show the Friends tab on Reels", show.getTitle().toString());
        assertTrue(show.getSummary().toString(), show.getSummary().toString().contains("if your account never got it"));
        PreferenceGroup reels = (PreferenceGroup) hide.getParent();
        assertEquals(indexIn(reels, hide) + 1, indexIn(reels, show));
        assertEquals(Boolean.FALSE, Settings.SHOW_REELS_FRIENDS_TAB.defaultValue);
        assertTrue("decided as the viewer is built", Settings.SHOW_REELS_FRIENDS_TAB.rebootApp);
        assertTrue(PatchFamily.REEL_DECLUTTER.switches.contains(Settings.SHOW_REELS_FRIENDS_TAB));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SHOW_REELS_FRIENDS_TAB.key));
        controller.close();
        controller = null;
        open(EnumSet.noneOf(PatchFamily.class));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SHOW_REELS_FRIENDS_TAB.key));
    }

    @Test public void pickingFriendsFollowsShowItStartsOffAndItsPicksTravelInABackup() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        Preference show = page.getPreferenceScreen().findPreference(Settings.SHOW_REELS_FRIENDS_TAB.key);
        Preference pick = page.getPreferenceScreen().findPreference(Settings.PICK_FRIENDS_TAB.key);
        assertNotNull(pick);
        assertEquals("Hold the Friends tab to pick friends", pick.getTitle().toString());
        assertTrue(pick.getSummary().toString(), pick.getSummary().toString().contains("keeps only reels they liked or shared"));
        PreferenceGroup reels = (PreferenceGroup) show.getParent();
        assertEquals(indexIn(reels, show) + 1, indexIn(reels, pick));
        assertEquals(Boolean.FALSE, Settings.PICK_FRIENDS_TAB.defaultValue);
        assertTrue("the hold is checked each time", !Settings.PICK_FRIENDS_TAB.rebootApp);
        assertTrue(PatchFamily.REEL_DECLUTTER.switches.contains(Settings.PICK_FRIENDS_TAB));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.PICK_FRIENDS_TAB.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FRIENDS_TAB_PICKS.key));
    }

    /** Start Reels on Following (#1055) follows the Friends tab rows, off, takes a restart, is marked and goes with the patch. */
    @Test public void startOnFollowingFollowsTheFriendsRowsAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        Preference pick = page.getPreferenceScreen().findPreference(Settings.PICK_FRIENDS_TAB.key);
        Preference start = page.getPreferenceScreen().findPreference(Settings.REELS_START_ON_FOLLOWING.key);
        assertNotNull(start);
        assertEquals("Start Reels on Following", start.getTitle().toString());
        assertTrue(start.getSummary().toString(), start.getSummary().toString().contains("Pick Following there once first"));
        PreferenceGroup reels = (PreferenceGroup) pick.getParent();
        assertEquals(indexIn(reels, pick) + 1, indexIn(reels, start));
        assertEquals(Boolean.FALSE, Settings.REELS_START_ON_FOLLOWING.defaultValue);
        assertTrue("decided as the tab is built", Settings.REELS_START_ON_FOLLOWING.rebootApp);
        assertTrue(PatchFamily.REEL_DECLUTTER.switches.contains(Settings.REELS_START_ON_FOLLOWING));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REELS_START_ON_FOLLOWING.key));
        assertTrue("its answer is a server test's", MetaSees.KEYS.contains(Settings.REELS_START_ON_FOLLOWING.key));
        controller.close();
        controller = null;
        open(EnumSet.noneOf(PatchFamily.class));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REELS_START_ON_FOLLOWING.key));
    }
}
