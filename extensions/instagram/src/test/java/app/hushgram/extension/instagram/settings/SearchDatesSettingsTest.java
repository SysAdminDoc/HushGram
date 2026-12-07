/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
import java.util.Arrays;
import java.util.Calendar;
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
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Filter search results by date (#898): an Explore switch that starts off below Hide tall reels,
 * with From and To rows under it that start on Today, wait for the switch, save the day a calendar
 * picks, go back to Today from the calendar's button and are kept in a backup.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class SearchDatesSettingsTest {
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
        PatchFamily.searchDateButtonForTests = null;
        reset();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }

    private static void reset() {
        Settings.FILTER_SEARCH_BY_DATE.resetToDefault();
        Settings.SEARCH_DATE_FROM.resetToDefault();
        Settings.SEARCH_DATE_TO.resetToDefault();
        Settings.SEARCH_DATE_BUTTON.resetToDefault();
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

    private DatePickerDialog openCalendar(Preference row) {
        row.getOnPreferenceClickListener().onPreferenceClick(row);
        ShadowLooper.idleMainLooper();
        DatePickerDialog dialog = (DatePickerDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        return dialog;
    }

    @Test public void theSwitchAndItsDaysSitBelowTallReelsStartingOffOnToday() throws Exception {
        open(EnumSet.of(PatchFamily.EXPLORE_GRID));
        SwitchPreference filter = (SwitchPreference) row(Settings.FILTER_SEARCH_BY_DATE.key);
        assertNotNull(filter);
        assertEquals("Filter search results by date", filter.getTitle().toString());
        assertTrue(filter.getSummary().toString(), filter.getSummary().toString().contains("It filters what Instagram sent back"));
        assertEquals("Explore", ((PreferenceGroup) filter.getParent()).getTitle().toString());
        assertFalse(filter.isChecked());
        assertFalse(Settings.FILTER_SEARCH_BY_DATE.get());
        assertFalse(Settings.FILTER_SEARCH_BY_DATE.rebootApp);

        PreferenceGroup explore = filter.getParent();
        String[] keys = new String[explore.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = explore.getPreference(i).getKey();
        List<String> order = Arrays.asList(keys);
        int at = order.indexOf(Settings.FILTER_SEARCH_BY_DATE.key);
        assertEquals(order.toString(), Settings.HIDE_EXPLORE_WIDE_VIDEOS.key, keys[at - 1]);
        assertEquals(order.toString(), Settings.SEARCH_DATE_FROM.key, keys[at + 1]);
        assertEquals(order.toString(), Settings.SEARCH_DATE_TO.key, keys[at + 2]);
        assertEquals(order.toString(), Settings.SEARCH_DATE_BUTTON.key, keys[at + 3]);

        Preference from = row(Settings.SEARCH_DATE_FROM.key);
        Preference to = row(Settings.SEARCH_DATE_TO.key);
        assertEquals("From", from.getTitle().toString());
        assertEquals("To", to.getTitle().toString());
        assertEquals("Today", from.getSummary().toString());
        assertEquals("Today", to.getSummary().toString());
        assertFalse("the days wait for the switch", from.isEnabled() || to.isEnabled());
        filter.setChecked(true);
        ShadowLooper.idleMainLooper();
        assertTrue(from.isEnabled() && to.isEnabled());
        assertTrue(Settings.FILTER_SEARCH_BY_DATE.get());

        assertTrue(PatchFamily.EXPLORE_GRID.switches.contains(Settings.FILTER_SEARCH_BY_DATE));
        for (String key : Arrays.asList(Settings.FILTER_SEARCH_BY_DATE.key, Settings.SEARCH_DATE_FROM.key, Settings.SEARCH_DATE_TO.key)) {
            assertTrue(key, ConfigurationBackup.eligible().containsKey(key));
        }
    }

    @Test public void theCalendarSavesTheDayPickedAndTodayPutsItBack() throws Exception {
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        open(EnumSet.of(PatchFamily.EXPLORE_GRID));
        Preference from = row(Settings.SEARCH_DATE_FROM.key);

        DatePickerDialog calendar = openCalendar(from);
        Calendar first = Calendar.getInstance();
        first.clear();
        first.set(2010, Calendar.JANUARY, 1);
        assertEquals("no day before Instagram", first.getTimeInMillis(), calendar.getDatePicker().getMinDate());
        assertTrue("no day after today", calendar.getDatePicker().getMaxDate() <= System.currentTimeMillis());
        assertEquals("Today", calendar.getButton(AlertDialog.BUTTON_NEUTRAL).getText().toString());
        calendar.updateDate(2025, Calendar.NOVEMBER, 2);
        calendar.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("2025-11-02", Settings.SEARCH_DATE_FROM.savedValue());
        assertEquals("Nov 2, 2025", from.getSummary().toString());
        assertEquals("the other end stays", "", Settings.SEARCH_DATE_TO.savedValue());

        DatePickerDialog again = openCalendar(from);
        assertEquals("it opens on the saved day", 2025, again.getDatePicker().getYear());
        assertEquals(Calendar.NOVEMBER, again.getDatePicker().getMonth());
        assertEquals(2, again.getDatePicker().getDayOfMonth());
        again.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("", Settings.SEARCH_DATE_FROM.savedValue());
        assertEquals("Today", from.getSummary().toString());
    }

    @Test public void aSavedDayShowsOnItsRow() throws Exception {
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        Settings.SEARCH_DATE_TO.save("2026-03-14");
        open(EnumSet.of(PatchFamily.EXPLORE_GRID));
        assertEquals("Mar 14, 2026", row(Settings.SEARCH_DATE_TO.key).getSummary().toString());
        assertEquals("Today", row(Settings.SEARCH_DATE_FROM.key).getSummary().toString());
    }

    @Test public void aBackupTakesOnlyARealDay() {
        for (String day : Arrays.asList("", "2026-11-02", "2028-02-29")) {
            assertTrue(day, ConfigurationBackup.textAllowed(Settings.SEARCH_DATE_FROM, day));
            assertTrue(day, ConfigurationBackup.textAllowed(Settings.SEARCH_DATE_TO, day));
        }
        for (String day : Arrays.asList("2026-02-29", "2009-12-31", "yesterday", "2026-11-2")) {
            assertFalse(day, ConfigurationBackup.textAllowed(Settings.SEARCH_DATE_FROM, day));
            assertFalse(day, ConfigurationBackup.textAllowed(Settings.SEARCH_DATE_TO, day));
        }
    }

    @Test public void aSavedSwitchAnswersOffWhilePaused() throws Exception {
        open(EnumSet.of(PatchFamily.EXPLORE_GRID));
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        assertTrue(Settings.FILTER_SEARCH_BY_DATE.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.FILTER_SEARCH_BY_DATE.get());
        assertTrue(Settings.FILTER_SEARCH_BY_DATE.savedValue());
    }

    /** #898: the calendar on search results has its own switch under the days, starting off. */
    @Test public void theDateButtonSwitchSitsUnderTheDaysStartingOff() throws Exception {
        open(EnumSet.of(PatchFamily.EXPLORE_GRID));
        SwitchPreference button = (SwitchPreference) row(Settings.SEARCH_DATE_BUTTON.key);
        assertNotNull(button);
        assertEquals("Date button on search results", button.getTitle().toString());
        assertEquals("Puts a calendar button at the top of search results. Pick the From and To days there to turn on "
                + "Filter search results by date, or Any date to turn it off.", button.getSummary().toString());
        assertFalse(button.isChecked());
        assertFalse(Settings.SEARCH_DATE_BUTTON.get());
        assertTrue("it works with the filter off", button.isEnabled());
        assertTrue(PatchFamily.EXPLORE_GRID.switches.contains(Settings.SEARCH_DATE_BUTTON));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SEARCH_DATE_BUTTON.key));
    }

    /** A build whose results bar moved goes in without the button, and the switch isn't offered. */
    @Test public void noResultsBarHasNoDateButtonRow() throws Exception {
        PatchFamily.searchDateButtonForTests = false;
        open(EnumSet.of(PatchFamily.EXPLORE_GRID));
        assertNotNull(row(Settings.SEARCH_DATE_TO.key));
        assertNull(row(Settings.SEARCH_DATE_BUTTON.key));
    }

    @Test public void missingPatchHasNoRows() throws Exception {
        open(EnumSet.of(PatchFamily.RECENT_SEARCHES));
        assertNull(row(Settings.FILTER_SEARCH_BY_DATE.key));
        assertNull(row(Settings.SEARCH_DATE_FROM.key));
        assertNull(row(Settings.SEARCH_DATE_TO.key));
        assertNull(row(Settings.SEARCH_DATE_BUTTON.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.SEARCH_DATE_FROM.key));
    }
}
