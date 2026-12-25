/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceCategory;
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
import app.hushgram.extension.instagram.settings.pictures.Sketches;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Map button on Search's switch (#953): under Explore, only with the patch, off to start, off while paused. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class SearchMapSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.SEARCH_MAP_BUTTON.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.SEARCH_MAP_BUTTON.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(boolean installed) throws Exception {
        PatchFamily.inBuildForTests = installed ? EnumSet.of(PatchFamily.SEARCH_MAP) : EnumSet.noneOf(PatchFamily.class);
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    @Test public void missingPatchHasNoSwitch() throws Exception {
        open(false);
        assertNull(page.getPreferenceScreen().findPreference(Settings.SEARCH_MAP_BUTTON.key));
    }
    @Test public void theSwitchSitsUnderExploreOnItsOwnAndStartsOff() throws Exception {
        open(true);
        SwitchPreference map = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SEARCH_MAP_BUTTON.key);
        assertNotNull(map);
        assertEquals("Map button on Search", map.getTitle().toString());
        assertTrue(map.getSummary().toString(), map.getSummary().toString().contains("Instagram's own map"));
        PreferenceCategory explore = categoryHolding(page.getPreferenceScreen(), map);
        assertNotNull(explore);
        assertEquals("Explore", explore.getTitle().toString());
        assertEquals("the map button and Room above the search bar", 2, explore.getPreferenceCount());
        assertFalse(map.isChecked());
        assertFalse(Settings.SEARCH_MAP_BUTTON.get());
        assertEquals(Arrays.asList(Settings.SEARCH_MAP_BUTTON, Settings.SEARCH_BOX_ROOM), PatchFamily.SEARCH_MAP.switches);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SEARCH_MAP_BUTTON.key));
    }
    /** Room above the search bar (#1218) rides on the same hook, the bar's bind: beside the map button, off to start. */
    @Test public void roomAboveTheSearchBarSitsUnderTheMapButtonAndStartsOff() throws Exception {
        open(true);
        SwitchPreference room = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SEARCH_BOX_ROOM.key);
        assertNotNull(room);
        assertEquals("Room above the search bar", room.getTitle().toString());
        assertTrue(room.getSummary().toString(), room.getSummary().toString().contains("under the status bar"));
        PreferenceCategory explore = categoryHolding(page.getPreferenceScreen(), room);
        assertNotNull(explore);
        assertEquals("Explore", explore.getTitle().toString());
        assertSame(room, explore.getPreference(1));
        assertFalse(room.isChecked());
        assertEquals(Boolean.FALSE, Settings.SEARCH_BOX_ROOM.defaultValue);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SEARCH_BOX_ROOM.key));
        assertTrue("it has a picture", Sketches.keys().contains(Settings.SEARCH_BOX_ROOM.key));
    }
    @Test public void theSwitchPersistsAndHonorsPause() throws Exception {
        open(true);
        Settings.SEARCH_MAP_BUTTON.save(true);
        assertTrue(Settings.SEARCH_MAP_BUTTON.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.SEARCH_MAP_BUTTON.get());
        assertTrue(Settings.SEARCH_MAP_BUTTON.savedValue());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertTrue(Settings.SEARCH_MAP_BUTTON.get());
    }
    private static PreferenceCategory categoryHolding(PreferenceGroup group, Preference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference child = group.getPreference(i);
            if (child instanceof PreferenceCategory) {
                PreferenceCategory category = (PreferenceCategory) child;
                for (int j = 0; j < category.getPreferenceCount(); j++) {
                    if (category.getPreference(j) == row) return category;
                }
            }
            if (child instanceof PreferenceGroup) {
                PreferenceCategory found = categoryHolding((PreferenceGroup) child, row);
                if (found != null) return found;
            }
        }
        return null;
    }
}
