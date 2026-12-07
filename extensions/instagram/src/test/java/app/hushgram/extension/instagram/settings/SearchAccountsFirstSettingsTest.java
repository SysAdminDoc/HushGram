/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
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
import org.robolectric.shadows.ShadowLooper;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Open Accounts first in search results (#1079): an Explore switch of Hide the Explore grid that
 * starts off right under Filter search results by date's To day (under the Date button where that
 * row is in the build), stands on its own, and is kept in a backup.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class SearchAccountsFirstSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        reset();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }

    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        reset();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }

    private static void reset() {
        Settings.SEARCH_ACCOUNTS_FIRST.resetToDefault();
        Settings.FILTER_SEARCH_BY_DATE.resetToDefault();
    }

    private void open(EnumSet<PatchFamily> build) throws Exception {
        PatchFamily.inBuildForTests = build;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }

    private Preference row(String key) {
        return page.getPreferenceScreen().findPreference(key);
    }

    @Test public void theSwitchSitsUnderTheDatesStartingOffOnItsOwn() throws Exception {
        open(EnumSet.of(PatchFamily.EXPLORE_GRID));
        SwitchPreference accounts = (SwitchPreference) row(Settings.SEARCH_ACCOUNTS_FIRST.key);
        assertNotNull(accounts);
        assertEquals("Open Accounts first in search results", accounts.getTitle().toString());
        assertEquals("Search results open on the Accounts tab in place of For you. The other tabs stay a tap away.",
                accounts.getSummary().toString());
        assertEquals("Explore", ((PreferenceGroup) accounts.getParent()).getTitle().toString());
        assertFalse(accounts.isChecked());
        assertFalse(Settings.SEARCH_ACCOUNTS_FIRST.get());
        assertFalse(Settings.SEARCH_ACCOUNTS_FIRST.rebootApp);

        PreferenceGroup explore = accounts.getParent();
        String[] keys = new String[explore.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = explore.getPreference(i).getKey();
        List<String> order = Arrays.asList(keys);
        int at = order.indexOf(Settings.SEARCH_ACCOUNTS_FIRST.key);
        String before = PatchFamily.searchDateButtonInBuild() ? Settings.SEARCH_DATE_BUTTON.key : Settings.SEARCH_DATE_TO.key;
        assertEquals(order.toString(), before, keys[at - 1]);

        assertFalse("the date filter is off", Settings.FILTER_SEARCH_BY_DATE.get());
        assertTrue("it doesn't wait for the date filter", accounts.isEnabled());
        accounts.setChecked(true);
        ShadowLooper.idleMainLooper();
        assertTrue(Settings.SEARCH_ACCOUNTS_FIRST.get());
        assertFalse("the date filter stays off", Settings.FILTER_SEARCH_BY_DATE.get());

        assertTrue(PatchFamily.EXPLORE_GRID.switches.contains(Settings.SEARCH_ACCOUNTS_FIRST));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SEARCH_ACCOUNTS_FIRST.key));
    }

    @Test public void missingPatchHasNoRow() throws Exception {
        open(EnumSet.of(PatchFamily.RECENT_SEARCHES));
        assertNull(row(Settings.SEARCH_ACCOUNTS_FIRST.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.SEARCH_ACCOUNTS_FIRST.key));
    }
}
