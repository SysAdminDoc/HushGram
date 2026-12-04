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

/** Show all recent searches switch: under Explore on its own, off to start, off while paused. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class ShowAllRecentSearchesSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.SHOW_ALL_RECENT_SEARCHES.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.SHOW_ALL_RECENT_SEARCHES.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(boolean installed) throws Exception {
        PatchFamily.inBuildForTests = installed ? EnumSet.of(PatchFamily.ALL_RECENT_SEARCHES) : EnumSet.noneOf(PatchFamily.class);
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    @Test public void missingPatchHasNoShowAllSwitch() throws Exception {
        open(false);
        assertNull(page.getPreferenceScreen().findPreference(Settings.SHOW_ALL_RECENT_SEARCHES.key));
    }
    @Test public void theSwitchSitsUnderExploreAndStartsOff() throws Exception {
        open(true);
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SHOW_ALL_RECENT_SEARCHES.key);
        assertNotNull(row);
        assertEquals("Show all recent searches", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().contains("not just the first few"));
        PreferenceCategory feed = categoryHolding(page.getPreferenceScreen(), row);
        assertNotNull(feed);
        assertEquals("Explore", feed.getTitle().toString());
        assertEquals("Show all recent searches, then Hide Recent stories in Search", 2, feed.getPreferenceCount());
        assertFalse(row.isChecked());
        assertFalse(Settings.SHOW_ALL_RECENT_SEARCHES.get());
        assertEquals(java.util.Arrays.asList(Settings.SHOW_ALL_RECENT_SEARCHES, Settings.HIDE_SEARCH_RECENT_STORIES),
                PatchFamily.ALL_RECENT_SEARCHES.switches);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SHOW_ALL_RECENT_SEARCHES.key));
    }
    /** #1014: Hide Recent stories in Search sits right under Show all recent searches, off to start, found by its words. */
    @Test public void hideRecentStoriesSitsUnderShowAllAndStartsOff() throws Exception {
        open(true);
        Preference showAll = page.getPreferenceScreen().findPreference(Settings.SHOW_ALL_RECENT_SEARCHES.key);
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_SEARCH_RECENT_STORIES.key);
        assertNotNull(row);
        assertEquals("Hide Recent stories in Search", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().contains("story circles"));
        PreferenceCategory explore = categoryHolding(page.getPreferenceScreen(), row);
        assertEquals("right under Show all recent searches", showAll.getOrder() + 1, row.getOrder());
        assertEquals(explore, categoryHolding(page.getPreferenceScreen(), showAll));
        assertFalse(row.isChecked());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_SEARCH_RECENT_STORIES.key));
    }

    /** A build where the Recent group's flag moved offers Show all recent searches alone. */
    @Test public void hideRecentStoriesStaysOutWhereItsFlagMoved() throws Exception {
        PatchFamily.searchRecentStoriesForTests = false;
        try {
            open(true);
            assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_SEARCH_RECENT_STORIES.key));
            assertNotNull(page.getPreferenceScreen().findPreference(Settings.SHOW_ALL_RECENT_SEARCHES.key));
        } finally {
            PatchFamily.searchRecentStoriesForTests = null;
        }
    }

    @Test public void theSwitchPersistsAndHonorsPause() throws Exception {
        open(true);
        Settings.SHOW_ALL_RECENT_SEARCHES.save(true);
        assertTrue(Settings.SHOW_ALL_RECENT_SEARCHES.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.SHOW_ALL_RECENT_SEARCHES.get());
        assertTrue(Settings.SHOW_ALL_RECENT_SEARCHES.savedValue());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertTrue(Settings.SHOW_ALL_RECENT_SEARCHES.get());
        assertEquals(37, RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion);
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
