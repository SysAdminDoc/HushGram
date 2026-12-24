/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Context;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.ImageView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * The calendar on the top bar of search results (#898): when it goes on the bar, what its two
 * calendars save, and when it stays out.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class SearchDateButtonTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private ActivityController<Activity> screen;
    private Activity activity;
    private final Object bar = new Object();
    private final List<Object[]> added = new ArrayList<>();
    private ImageView button;

    @Before public void prepare() {
        HookStatus.clear();
        ShadowToast.reset();
        reset();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        screen = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = screen.get();
        // Instagram's buttons carry a themed wrapper around the activity, which the tap looks through.
        button = new ImageView(new ContextThemeWrapper(activity, android.R.style.Theme_DeviceDefault));
        SearchDateButton.addForTests = (on, tap, icon) -> {
            added.add(new Object[] {on, tap, icon});
            button.setOnClickListener(tap);
            return button;
        };
    }

    @After public void restore() {
        SearchDateButton.addForTests = null;
        SearchDateButton.configured();
        reset();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        screen.close();
    }

    private static void reset() {
        Settings.SEARCH_DATE_BUTTON.resetToDefault();
        Settings.FILTER_SEARCH_BY_DATE.resetToDefault();
        Settings.SEARCH_DATE_FROM.resetToDefault();
        Settings.SEARCH_DATE_TO.resetToDefault();
    }

    private static String report() {
        return String.join("\n", HookStatus.report());
    }

    private void build() {
        SearchDateButton.configure(bar);
        SearchDateButton.configured();
    }

    private DatePickerDialog latest() {
        ShadowLooper.idleMainLooper();
        DatePickerDialog dialog = (DatePickerDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        return dialog;
    }

    private DatePickerDialog tap() {
        Settings.SEARCH_DATE_BUTTON.save(true);
        build();
        button.performClick();
        return latest();
    }

    private static long startOf(String day) {
        return SearchDates.parse(day, TimeZone.getDefault()).getTimeInMillis();
    }

    @Test public void theSwitchStartsOffAndLeavesTheBarAlone() {
        assertEquals(Boolean.FALSE, Settings.SEARCH_DATE_BUTTON.defaultValue);
        build();
        assertTrue(added.isEmpty());
        assertFalse(report(), report().contains(SearchDateButton.PLACED));
    }

    @Test public void withTheSwitchOnTheCalendarGoesOnTheBarBeingSetUp() {
        Settings.SEARCH_DATE_BUTTON.save(true);
        build();
        assertEquals(1, added.size());
        assertSame("the bar handed over first thing", bar, added.get(0)[0]);
        assertNotNull("with a tap", added.get(0)[1]);
        assertEquals("Android's calendar where Instagram's isn't there", android.R.drawable.ic_menu_my_calendar, added.get(0)[2]);
        assertEquals("Filter search results by date", String.valueOf(button.getContentDescription()));
        assertTrue(report(), report().contains(SearchDateButton.PLACED + " 1"));

        // A return with no set up running puts nothing on.
        SearchDateButton.configured();
        assertEquals(1, added.size());
    }

    /**
     * #898: results with the search box at the bottom hide the top bar, button and all, so the calendar
     * also goes in the bottom bar's row right before its More button, once, and opens the From calendar.
     */
    @Test public void aHiddenTopBarPutsTheCalendarInTheBottomBar() {
        android.widget.FrameLayout root = new android.widget.FrameLayout(activity);
        android.widget.LinearLayout top = new android.widget.LinearLayout(activity);
        top.addView(button);
        top.setVisibility(View.GONE);
        android.widget.LinearLayout row = new android.widget.LinearLayout(activity);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        View hints = new android.widget.FrameLayout(activity);
        ImageView more = new ImageView(activity);
        more.setId(0x7f0b0647);
        more.setPadding(3, 4, 5, 6);
        row.addView(hints, new android.widget.LinearLayout.LayoutParams(0, 40, 1f));
        row.addView(more, new android.widget.LinearLayout.LayoutParams(48, 48));
        root.addView(top);
        root.addView(row);
        activity.setContentView(root);
        SearchDateButton.idForTests(activity, SearchDateButton.BOTTOM_MORE, 0x7f0b0647);
        try {
            Settings.SEARCH_DATE_BUTTON.save(true);
            build();
            ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS);

            assertEquals("one calendar for every look", 3, row.getChildCount());
            View calendar = row.getChildAt(1);
            assertSame(more, row.getChildAt(2));
            assertEquals(SearchDateButton.BOTTOM_TAG, calendar.getTag());
            assertEquals("Filter search results by date", String.valueOf(calendar.getContentDescription()));
            assertEquals(3, calendar.getPaddingLeft());
            assertEquals(48, calendar.getLayoutParams().width);
            assertTrue(report(), report().contains(SearchDateButton.BOTTOM_PLACED + " 1"));

            calendar.performClick();
            latest();
        } finally {
            SearchDateButton.resetForTests();
        }
    }

    /** A top bar that shows keeps the calendar to itself. */
    @Test public void aShownTopBarLeavesTheBottomBarAlone() {
        android.widget.LinearLayout root = new android.widget.LinearLayout(activity);
        android.widget.LinearLayout top = new android.widget.LinearLayout(activity);
        top.addView(button);
        android.widget.LinearLayout row = new android.widget.LinearLayout(activity);
        ImageView more = new ImageView(activity);
        more.setId(0x7f0b0647);
        row.addView(more, new android.widget.LinearLayout.LayoutParams(48, 48));
        root.addView(top);
        root.addView(row);
        activity.setContentView(root);
        SearchDateButton.idForTests(activity, SearchDateButton.BOTTOM_MORE, 0x7f0b0647);
        try {
            Settings.SEARCH_DATE_BUTTON.save(true);
            build();
            ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(1, row.getChildCount());
        } finally {
            SearchDateButton.resetForTests();
        }
    }

    @Test public void whilePausedTheBarIsLeftAlone() {
        Settings.SEARCH_DATE_BUTTON.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        build();
        assertTrue(added.isEmpty());
    }

    @Test public void unpatchedTheStubPutsNothingOn() {
        SearchDateButton.addForTests = null;
        Settings.SEARCH_DATE_BUTTON.save(true);
        assertNull(SearchDateButton.addButton(bar, view -> { }, 1));
        build();
        assertTrue(report(), report().contains(SearchDateButton.NOT_PLACED + " 1"));
        assertFalse(report(), report().contains(SearchDateButton.PLACED + " 1"));
    }

    @Test public void aTapAsksForTheFromDayOnTheFromRowsDay() {
        Settings.SEARCH_DATE_FROM.save("2025-11-02");
        DatePickerDialog from = tap();
        assertEquals(2025, from.getDatePicker().getYear());
        assertEquals(Calendar.NOVEMBER, from.getDatePicker().getMonth());
        assertEquals(2, from.getDatePicker().getDayOfMonth());
        assertEquals("Any date", from.getButton(AlertDialog.BUTTON_NEUTRAL).getText().toString());
        Calendar first = Calendar.getInstance();
        first.clear();
        first.set(2010, Calendar.JANUARY, 1);
        assertEquals("no day before Instagram", first.getTimeInMillis(), from.getDatePicker().getMinDate());
        assertTrue("no day after today", from.getDatePicker().getMaxDate() <= System.currentTimeMillis());
    }

    @Test public void bothDaysPickedSaveAndTurnTheFilterOn() {
        DatePickerDialog from = tap();
        from.updateDate(2025, Calendar.MARCH, 4);
        from.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        DatePickerDialog to = latest();
        assertFalse("a second calendar", from == to);
        assertEquals("Today", to.getButton(AlertDialog.BUTTON_NEUTRAL).getText().toString());
        assertEquals("no To day before the From day", startOf("2025-03-04"), to.getDatePicker().getMinDate());
        assertEquals("nothing saved before the To day is picked", "", Settings.SEARCH_DATE_FROM.savedValue());
        assertFalse(Settings.FILTER_SEARCH_BY_DATE.savedValue());

        to.updateDate(2025, Calendar.APRIL, 9);
        to.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("2025-03-04", Settings.SEARCH_DATE_FROM.savedValue());
        assertEquals("2025-04-09", Settings.SEARCH_DATE_TO.savedValue());
        assertTrue(Settings.FILTER_SEARCH_BY_DATE.savedValue());
        assertEquals("Search again to see the change.", ShadowToast.getTextOfLatestToast());
        assertTrue(report(), report().contains(SearchDateButton.PICKED + " 1"));
    }

    @Test public void todayOnTheToCalendarKeepsItOnToday() {
        Settings.SEARCH_DATE_TO.save("2025-04-09");
        DatePickerDialog from = tap();
        from.updateDate(2025, Calendar.MARCH, 4);
        from.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        DatePickerDialog to = latest();
        assertEquals("it opens on the To row's day", 2025, to.getDatePicker().getYear());
        assertEquals(Calendar.APRIL, to.getDatePicker().getMonth());
        to.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("2025-03-04", Settings.SEARCH_DATE_FROM.savedValue());
        assertEquals("", Settings.SEARCH_DATE_TO.savedValue());
        assertTrue(Settings.FILTER_SEARCH_BY_DATE.savedValue());
    }

    @Test public void anyDateTurnsTheFilterOffAndKeepsTheDays() {
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        Settings.SEARCH_DATE_FROM.save("2025-03-04");
        DatePickerDialog from = tap();
        from.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        ShadowLooper.idleMainLooper();
        assertFalse(Settings.FILTER_SEARCH_BY_DATE.savedValue());
        assertEquals("2025-03-04", Settings.SEARCH_DATE_FROM.savedValue());
        assertEquals("Search again to see the change.", ShadowToast.getTextOfLatestToast());
        assertTrue(report(), report().contains(SearchDateButton.CLEARED + " 1"));
    }

    @Test public void aTapWhilePausedOpensNothing() {
        Settings.SEARCH_DATE_BUTTON.save(true);
        build();
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        Object before = ShadowDialog.getLatestDialog();
        button.performClick();
        ShadowLooper.idleMainLooper();
        assertSame(before, ShadowDialog.getLatestDialog());
    }

    @Test public void aTapWithTheSwitchTurnedOffHidesTheButton() {
        Settings.SEARCH_DATE_BUTTON.save(true);
        build();
        Settings.SEARCH_DATE_BUTTON.save(false);
        button.performClick();
        assertEquals(View.GONE, button.getVisibility());
    }

    @Test public void theIconLooksForInstagramsCalendar() {
        Context context = activity;
        assertEquals(android.R.drawable.ic_menu_my_calendar, SearchDateButton.icon(context));
        assertEquals(android.R.drawable.ic_menu_my_calendar, SearchDateButton.icon(null));
        assertEquals("instagram_calendar_outline_24", SearchDateButton.OUTLINE);
        assertEquals("instagram_calendar_filled_24", SearchDateButton.FILLED);
    }
}
