/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.ListPreference;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
import java.util.Arrays;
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
import app.hushgram.extension.instagram.profile.LoadedOrder;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** The Reels sort switch (#679): under Profiles, off to start, off while paused, and no restart needed. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class ReelSortSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.PROFILE_REEL_SORT.resetToDefault();
        Settings.PROFILE_LOADED_ORDER.resetToDefault();
        Settings.PROFILE_LOADED_SEARCH.resetToDefault();
        Settings.SAVED_LOADED_SEARCH.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        PatchFamily.loadedOrderForTests = null;
        PatchFamily.loadedSearchForTests = null;
        PatchFamily.savedSearchForTests = null;
        Settings.PROFILE_REEL_SORT.resetToDefault();
        Settings.PROFILE_LOADED_ORDER.resetToDefault();
        Settings.PROFILE_LOADED_SEARCH.resetToDefault();
        Settings.SAVED_LOADED_SEARCH.resetToDefault();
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
    @Test public void missingPatchHasNoSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_GRID_JUMP));
        assertNull(page.getPreferenceScreen().findPreference(Settings.PROFILE_REEL_SORT.key));
    }
    /** Without the other profile patches, Profiles still opens for this switch alone. */
    @Test public void aloneItStillGetsProfiles() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_REEL_SORT));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.PROFILE_REEL_SORT.key);
        assertNotNull(row);
        assertEquals("Profiles", row.getParent().getTitle().toString());
        assertEquals("Sort reels on profiles", row.getTitle().toString());
    }
    @Test public void startsOffAndHonorsPause() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_GRID_JUMP, PatchFamily.PROFILE_REEL_SORT));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.PROFILE_REEL_SORT.key);
        assertFalse(row.isChecked());
        assertFalse(Settings.PROFILE_REEL_SORT.get());
        assertFalse("each read asks the switch, so no restart prompt", Settings.PROFILE_REEL_SORT.rebootApp);
        assertEquals(Arrays.asList(Settings.PROFILE_REEL_SORT, Settings.PROFILE_LOADED_SEARCH, Settings.SAVED_LOADED_SEARCH), PatchFamily.PROFILE_REEL_SORT.switches);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.PROFILE_REEL_SORT.key));

        Settings.PROFILE_REEL_SORT.save(true);
        assertTrue(Settings.PROFILE_REEL_SORT.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.PROFILE_REEL_SORT.get());
        assertTrue(Settings.PROFILE_REEL_SORT.savedValue());
    }
    /** Order of loaded posts on profiles (#1096): right after the sort, on Instagram's order to start, and kept in a backup. */
    @Test public void loadedOrderSitsRightAfterTheSort() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_GRID_JUMP, PatchFamily.PROFILE_REEL_SORT));
        ListPreference row = (ListPreference) page.getPreferenceScreen().findPreference(Settings.PROFILE_LOADED_ORDER.key);
        assertNotNull(row);
        PreferenceGroup profiles = row.getParent();
        assertEquals("Profiles", profiles.getTitle().toString());
        int sort = -1;
        for (int at = 0; at < profiles.getPreferenceCount(); at++) {
            if (Settings.PROFILE_REEL_SORT.key.equals(profiles.getPreference(at).getKey())) sort = at;
        }
        assertEquals("right after Sort reels on profiles", Settings.PROFILE_LOADED_ORDER.key, profiles.getPreference(sort + 1).getKey());
        assertEquals("Order of loaded posts on profiles", row.getTitle().toString());
        assertEquals(Arrays.asList("Instagram's order", "Oldest first", "Most liked", "Most commented"),
                Arrays.asList(Arrays.stream(row.getEntries()).map(String::valueOf).toArray()));
        assertEquals("INSTAGRAM", row.getValue());
        assertEquals(LoadedOrder.INSTAGRAM, Settings.PROFILE_LOADED_ORDER.defaultValue);
        assertFalse("each rebuild asks the choice, so no restart prompt", Settings.PROFILE_LOADED_ORDER.rebootApp);
        assertTrue(String.valueOf(row.getSummary()).contains("Instagram's own order"));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.PROFILE_LOADED_ORDER.key));

        Settings.PROFILE_LOADED_ORDER.save(LoadedOrder.MOST_LIKED);
        assertEquals(LoadedOrder.MOST_LIKED, Settings.PROFILE_LOADED_ORDER.get());
        assertEquals("the order is a choice, not a switch", Arrays.asList(Settings.PROFILE_REEL_SORT, Settings.PROFILE_LOADED_SEARCH, Settings.SAVED_LOADED_SEARCH), PatchFamily.PROFILE_REEL_SORT.switches);
    }
    /** A build where a grid's list moved has Sort reels on profiles without the order, so no row offers it. */
    @Test public void noOrderRowWhenThePartIsMissing() throws Exception {
        PatchFamily.loadedOrderForTests = false;
        open(EnumSet.of(PatchFamily.PROFILE_GRID_JUMP, PatchFamily.PROFILE_REEL_SORT));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.PROFILE_REEL_SORT.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.PROFILE_LOADED_ORDER.key));
    }
    /** Search loaded posts (#1095): right after the order, off to start, off while paused, and kept in a backup. */
    @Test public void loadedSearchSitsAfterTheOrderAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_GRID_JUMP, PatchFamily.PROFILE_REEL_SORT, PatchFamily.PROFILE_PICTURE));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.PROFILE_LOADED_SEARCH.key);
        assertNotNull(row);
        PreferenceGroup profiles = row.getParent();
        assertEquals("Profiles", profiles.getTitle().toString());
        int order = -1;
        for (int at = 0; at < profiles.getPreferenceCount(); at++) {
            if (Settings.PROFILE_LOADED_ORDER.key.equals(profiles.getPreference(at).getKey())) order = at;
        }
        assertEquals("right after the order", Settings.PROFILE_LOADED_SEARCH.key, profiles.getPreference(order + 1).getKey());
        assertEquals("Search loaded posts", row.getTitle().toString());
        assertTrue(String.valueOf(row.getSummary()).contains("No more posts load until you clear it."));
        assertFalse(row.isChecked());
        assertFalse(Settings.PROFILE_LOADED_SEARCH.defaultValue);
        assertFalse("each search asks the switch, so no restart prompt", Settings.PROFILE_LOADED_SEARCH.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.PROFILE_LOADED_SEARCH.key));

        Settings.PROFILE_LOADED_SEARCH.save(true);
        assertTrue(Settings.PROFILE_LOADED_SEARCH.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.PROFILE_LOADED_SEARCH.get());
    }
    /** Its row sits in the profile menu Save profile picture fills, so a build without that has no switch. */
    @Test public void noSearchRowWithoutTheProfileMenu() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_GRID_JUMP, PatchFamily.PROFILE_REEL_SORT));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.PROFILE_LOADED_ORDER.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.PROFILE_LOADED_SEARCH.key));
    }
    /** A build where the profile's load more moved has Sort reels on profiles without the search. */
    @Test public void noSearchRowWhenThePartIsMissing() throws Exception {
        PatchFamily.loadedSearchForTests = false;
        open(EnumSet.of(PatchFamily.PROFILE_GRID_JUMP, PatchFamily.PROFILE_REEL_SORT, PatchFamily.PROFILE_PICTURE));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.PROFILE_REEL_SORT.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.PROFILE_LOADED_SEARCH.key));
    }
    /** Search in Saved (#1098): right after Search loaded posts, off to start, off while paused, and kept in a backup. */
    @Test public void savedSearchSitsAfterTheProfileSearchAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_GRID_JUMP, PatchFamily.PROFILE_REEL_SORT, PatchFamily.PROFILE_PICTURE));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SAVED_LOADED_SEARCH.key);
        assertNotNull(row);
        PreferenceGroup profiles = row.getParent();
        assertEquals("Profiles", profiles.getTitle().toString());
        int search = -1;
        for (int at = 0; at < profiles.getPreferenceCount(); at++) {
            if (Settings.PROFILE_LOADED_SEARCH.key.equals(profiles.getPreference(at).getKey())) search = at;
        }
        assertEquals("right after Search loaded posts", Settings.SAVED_LOADED_SEARCH.key, profiles.getPreference(search + 1).getKey());
        assertEquals("Search in Saved", row.getTitle().toString());
        assertTrue(String.valueOf(row.getSummary()).contains("options of Saved"));
        assertTrue(String.valueOf(row.getSummary()).contains("No more posts load until you clear it."));
        assertFalse(row.isChecked());
        assertFalse(Settings.SAVED_LOADED_SEARCH.defaultValue);
        assertFalse("each search asks the switch, so no restart prompt", Settings.SAVED_LOADED_SEARCH.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SAVED_LOADED_SEARCH.key));

        Settings.SAVED_LOADED_SEARCH.save(true);
        assertTrue(Settings.SAVED_LOADED_SEARCH.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.SAVED_LOADED_SEARCH.get());
    }
    /** Its row sits in Saved's own options, so a build without the profile menu still has it. */
    @Test public void savedSearchNeedsNoProfileMenu() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_GRID_JUMP, PatchFamily.PROFILE_REEL_SORT));
        assertNull(page.getPreferenceScreen().findPreference(Settings.PROFILE_LOADED_SEARCH.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.SAVED_LOADED_SEARCH.key));
    }
    /** A build where Saved's grid moved has Sort reels on profiles without the search in Saved. */
    @Test public void noSavedSearchRowWhenThePartIsMissing() throws Exception {
        PatchFamily.savedSearchForTests = false;
        open(EnumSet.of(PatchFamily.PROFILE_GRID_JUMP, PatchFamily.PROFILE_REEL_SORT, PatchFamily.PROFILE_PICTURE));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.PROFILE_REEL_SORT.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SAVED_LOADED_SEARCH.key));
    }
}
