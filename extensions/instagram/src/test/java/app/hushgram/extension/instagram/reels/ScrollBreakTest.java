/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Scroll break (#297): only time on the Home, Reels and Explore tabs counts, and when the choice is
 * up a break screen covers those three, with the tab bar showing through, for 5 minutes with a countdown.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class ScrollBreakTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final int VIEWER = 7301, BAR = 7302, REELS_TAB = 7303, HOME_TAB = 7304, SEARCH_TAB = 7305,
            PROFILE_TAB = 7306;
    private static final long SECOND = 1_000L, MINUTE = 60 * SECOND;
    private static final int BAR_HEIGHT = 50;

    private long now = 5_000_000L;
    private long wallNow = 1_800_000_000_000L;
    private int W, H;
    private ActivityController<Activity> controller;
    private Activity activity;
    private FrameLayout root;
    private ViewGroup bar;
    private View reelsTab, homeTab, searchTab, profileTab, viewer;

    @Before public void prepare() {
        Settings.SCROLL_BREAK.resetToDefault();
        Settings.SCROLL_BREAK_LENGTH.resetToDefault();
        Settings.SCROLL_BREAK_DAILY.resetToDefault();
        PauseForTests.resume();
        ScrollBreak.forgetForTests();
        ScrollBreak.clock = () -> now;
        ScrollBreak.wall = () -> wallNow;
        FullScreenBars.idForTests(FullScreenBars.VIEWER, VIEWER);
        FullScreenBars.idForTests(FullScreenBars.TAB_BAR, BAR);
        FullScreenBars.idForTests(FullScreenBars.REELS_TAB, REELS_TAB);
        FullScreenBars.idForTests(FullScreenBars.HOME_TAB, HOME_TAB);
        FullScreenBars.idForTests(FullScreenBars.SEARCH_TAB, SEARCH_TAB);
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        W = activity.getWindow().getDecorView().getWidth();
        H = activity.getWindow().getDecorView().getHeight();
        assertTrue("the test window has a size", W > 0 && H > 0);
        root = new FrameLayout(activity);
        activity.setContentView(root);
        bar = new LinearLayout(activity);
        bar.setId(BAR);
        homeTab = tab(HOME_TAB);
        reelsTab = tab(REELS_TAB);
        searchTab = tab(SEARCH_TAB);
        profileTab = tab(PROFILE_TAB);
        root.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, BAR_HEIGHT, Gravity.BOTTOM));
        select(homeTab);
        layout();
    }

    @After public void close() {
        ScrollBreak.forgetForTests();
        controller.close();
        Settings.SCROLL_BREAK.resetToDefault();
        Settings.SCROLL_BREAK_LENGTH.resetToDefault();
        Settings.SCROLL_BREAK_DAILY.resetToDefault();
        PauseForTests.resume();
    }

    private View tab(int id) {
        View tab = new View(activity);
        tab.setId(id);
        bar.addView(tab, new LinearLayout.LayoutParams(10, 40));
        return tab;
    }

    private void select(View tab) {
        for (View each : new View[] {homeTab, reelsTab, searchTab, profileTab}) each.setSelected(each == tab);
    }

    private void layout() {
        View decor = activity.getWindow().getDecorView();
        decor.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, W, H);
    }

    /** Instagram in front, the way it comes back from the background. */
    private void open() {
        ScrollBreak.started(now);
        ScrollBreak.resumed(activity);
        layout();
    }

    /** [ms] on whatever screen shows, a look each second. */
    private void spend(long ms) {
        for (long left = ms; left > 0; left -= SECOND) {
            now += Math.min(SECOND, left);
            ScrollBreak.tick();
            layout();
        }
    }

    private ScrollBreak.Cover cover() {
        return ScrollBreak.coverOn(activity);
    }

    /** Instagram goes to the background. */
    private void leave() {
        ScrollBreak.paused(activity);
        ScrollBreak.stopped(now);
    }

    /** Android ends Instagram in the background, and [away] later it starts again on a phone that stayed on. */
    private void restartAfter(long away) {
        ScrollBreak.restartForTests();
        now += away;
        wallNow += away;
    }

    /** #297: a running break went on counting down after Android ended Instagram, it didn't vanish. */
    @Test public void aBreakKeepsRunningAfterInstagramIsEnded() {
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        open();
        spend(10 * MINUTE);
        assertEquals("5:00", cover().countdownText());
        spend(MINUTE);
        leave();
        restartAfter(MINUTE);
        open();
        assertNotNull("the break is still on after the restart", cover());
        assertEquals("3:00", cover().countdownText());
        spend(3 * MINUTE);
        assertNull("and it ends on time", cover());
    }

    /** The clock since the phone started begins again after a reboot; the break's end is kept on the wall clock. */
    @Test public void aBreakKeepsRunningAfterThePhoneRestarts() {
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        open();
        spend(10 * MINUTE);
        spend(MINUTE);
        leave();
        ScrollBreak.restartForTests();
        now = 20 * SECOND;
        wallNow += 2 * MINUTE;
        open();
        assertEquals("2:00", cover().countdownText());
    }

    /** #297: the minutes already used still count when Instagram comes back before a whole break went by. */
    @Test public void theMinutesUsedStayAfterAShortRestart() {
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        open();
        spend(9 * MINUTE);
        leave();
        restartAfter(MINUTE);
        open();
        spend(MINUTE - SECOND);
        assertNull("not yet", cover());
        spend(SECOND);
        assertNotNull("the nine minutes from before still counted", cover());
    }

    @Test public void aWholeBreakAwayStillStartsTheCountOverAfterARestart() {
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        open();
        spend(9 * MINUTE);
        leave();
        restartAfter(ScrollBreak.BREAK_MS);
        open();
        spend(9 * MINUTE);
        assertNull("five minutes away was the break", cover());
    }

    @Test public void aBreakThatEndedWhileInstagramWasGoneStartsTheCountAtZero() {
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        open();
        spend(10 * MINUTE);
        assertNotNull(cover());
        leave();
        restartAfter(6 * MINUTE);
        open();
        assertNull("the break is over", cover());
        spend(10 * MINUTE - SECOND);
        assertNull("the count started at zero", cover());
        spend(SECOND);
        assertNotNull(cover());
    }

    @Test public void offCountsNothing() {
        open();
        spend(70 * MINUTE);
        assertNull(cover());
    }

    @Test public void tenMinutesOnHomeBringsAFiveMinuteBreakAboveTheTabBar() {
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        open();
        spend(10 * MINUTE - SECOND);
        assertNull("not yet", cover());
        spend(SECOND);
        ScrollBreak.Cover cover = cover();
        assertNotNull("ten minutes on Home", cover);
        assertEquals("5:00", cover.countdownText());
        assertEquals("it covers the whole window", H, cover.getHeight());
        assertEquals("but the tab bar shows through it", new Rect(0, H - BAR_HEIGHT, W, H), cover.leftOpen());
        assertTrue(String.valueOf(cover.getContentDescription()), String.valueOf(cover.getContentDescription())
                .contains("5 minutes"));

        spend(MINUTE);
        assertEquals("4:00", cover().countdownText());
        spend(4 * MINUTE - SECOND);
        assertEquals("0:01", cover().countdownText());
        spend(SECOND);
        assertNull("the break is over", cover());
        // The count started over with it.
        spend(10 * MINUTE - SECOND);
        assertNull(cover());
    }

    @Test public void otherTabsDontCountAndAreNeverCovered() {
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        select(profileTab);
        open();
        spend(30 * MINUTE);
        assertNull("the profile tab never counts", cover());

        select(homeTab);
        spend(10 * MINUTE);
        assertNotNull(cover());
        select(profileTab);
        spend(SECOND);
        assertNull("off the three tabs, nothing covers the screen", cover());
        spend(MINUTE);
        select(homeTab);
        spend(SECOND);
        assertEquals("the break kept running meanwhile", "3:58", cover().countdownText());
    }

    @Test public void reelsAndExploreCountWithHome() {
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        select(searchTab);
        open();
        spend(4 * MINUTE);
        select(reelsTab);
        spend(3 * MINUTE);
        // A reel opened from Explore fills the window with Explore still selected.
        select(searchTab);
        viewer = new FrameLayout(activity);
        viewer.setId(VIEWER);
        root.addView(viewer, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        layout();
        spend(3 * MINUTE - SECOND);
        assertNull(cover());
        spend(SECOND);
        assertNotNull(cover());
    }

    @Test public void aLateLookCountsAFewSecondsAtMost() {
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        open();
        // The phone slept with Instagram open, and the next look came half an hour later.
        now += 30 * MINUTE;
        ScrollBreak.tick();
        spend(10 * MINUTE - ScrollBreak.MAX_STEP_MS - SECOND);
        assertNull(cover());
        spend(SECOND);
        assertNotNull(cover());
    }

    @Test public void fiveMinutesInTheBackgroundStartsTheCountOver() {
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        open();
        spend(9 * MINUTE);
        ScrollBreak.paused(activity);
        ScrollBreak.stopped(now);
        now += MINUTE;
        open();
        spend(MINUTE);
        assertNotNull("a minute away isn't a break", cover());

        ScrollBreak.forgetForTests();
        ScrollBreak.clock = () -> now;
        open();
        spend(9 * MINUTE);
        ScrollBreak.paused(activity);
        ScrollBreak.stopped(now);
        now += ScrollBreak.BREAK_MS;
        open();
        spend(9 * MINUTE);
        assertNull("five minutes away was the break", cover());
    }

    /** #297: the break lasts the minutes on the Break length slider, and only that long away counts as one. */
    @Test public void anHourOnTheSliderMakesAnHourLongBreak() {
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        Settings.SCROLL_BREAK_LENGTH.save(60);
        open();
        spend(10 * MINUTE);
        assertEquals("60:00", cover().countdownText());
        spend(59 * MINUTE);
        assertEquals("1:00", cover().countdownText());
        spend(MINUTE);
        assertNull("the hour is over", cover());

        spend(9 * MINUTE);
        ScrollBreak.paused(activity);
        ScrollBreak.stopped(now);
        now += ScrollBreak.BREAK_MS;
        open();
        spend(MINUTE);
        assertNotNull("five minutes away isn't an hour's break", cover());

        ScrollBreak.forgetForTests();
        ScrollBreak.clock = () -> now;
        open();
        spend(9 * MINUTE);
        ScrollBreak.paused(activity);
        ScrollBreak.stopped(now);
        now += 60 * MINUTE;
        open();
        spend(9 * MINUTE);
        assertNull("an hour away was the break", cover());
    }

    @Test public void turningItOffOrPausingTakesTheBreakScreenAway() {
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        open();
        spend(10 * MINUTE);
        assertNotNull(cover());
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        spend(SECOND);
        assertNull("paused", cover());
        PauseForTests.resume();
        Settings.SCROLL_BREAK.save(ScrollBreakTime.OFF);
        spend(SECOND);
        assertNull("off", cover());
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        spend(MINUTE);
        assertNull("off forgot the count", cover());
    }

    @Test public void theBreakScreenTakesEveryTouch() {
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        open();
        spend(10 * MINUTE);
        long at = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(at, at, MotionEvent.ACTION_DOWN, W / 2f, H / 2f, 0);
        assertTrue(cover().dispatchTouchEvent(down));
        down.recycle();
    }

    /** A floating glass pill sits above the bottom with room at its sides: everything but the pill is covered. */
    @Test public void aFloatingTabBarIsTheOnlyThingLeftOpen() {
        FrameLayout.LayoutParams floating = new FrameLayout.LayoutParams(W - 40, BAR_HEIGHT, Gravity.BOTTOM);
        floating.leftMargin = 20;
        floating.bottomMargin = 30;
        bar.setLayoutParams(floating);
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        open();
        spend(10 * MINUTE);
        Rect pill = new Rect(20, H - 30 - BAR_HEIGHT, W - 20, H - 30);
        assertEquals(pill, cover().leftOpen());
        assertFalse("a tap on the pill goes to the tab bar", touch(pill.centerX(), pill.centerY()));
        assertTrue("beside the pill is covered", touch(5, pill.centerY()));
        assertTrue("under the pill is covered", touch(pill.centerX(), H - 10));
    }

    /** Whether the break screen takes a touch that starts at [x],[y]. */
    private boolean touch(int x, int y) {
        long at = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(at, at, MotionEvent.ACTION_DOWN, x, y, 0);
        try {
            return cover().dispatchTouchEvent(down);
        } finally {
            down.recycle();
        }
    }

    @Test public void theCountdownRoundsUp() {
        assertEquals("5:00", ScrollBreak.clockText(ScrollBreak.BREAK_MS));
        assertEquals("5:00", ScrollBreak.clockText(ScrollBreak.BREAK_MS - 999));
        assertEquals("1:01", ScrollBreak.clockText(61 * SECOND));
        assertEquals("0:01", ScrollBreak.clockText(1));
        assertEquals("0:00", ScrollBreak.clockText(0));
    }

    // ---------------------------------------------------------------- daily limit

    private final int[] boot = {3};

    /** A break after two hours, which these never reach, and a daily limit of [minutes]. */
    private void daily(int minutes) {
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TWO_HOURS);
        Settings.SCROLL_BREAK_DAILY.save(minutes);
        ScrollBreak.boots = () -> boot[0];
    }

    /** [hour]:00 on 25 December 2026 on the phone's clock. */
    private static long at(int hour) {
        java.util.Calendar at = java.util.Calendar.getInstance();
        at.set(2026, java.util.Calendar.DECEMBER, 25, hour, 0, 0);
        at.set(java.util.Calendar.MILLISECOND, 0);
        return at.getTimeInMillis();
    }

    /** Only time on Home, Reels and Explore counts, and once the day's is used they stay covered until midnight. */
    /**
     * TalkBack: the cover is a pane titled like its title on API 28 and up, so TalkBack says the title as it
     * shows. What it reads names whole minutes, and each new minute is said once, never every second.
     */
    @Test public void talkBackGetsAPaneTitleAndAMinuteAtATime() {
        List<CharSequence> said = new ArrayList<>();
        ScrollBreak.say = (view, text) -> said.add(text);
        Settings.SCROLL_BREAK.save(ScrollBreakTime.TEN_MINUTES);
        open();
        spend(10 * MINUTE);
        ScrollBreak.Cover cover = cover();
        assertNotNull(cover);
        assertEquals("Time for a break", String.valueOf(cover.getAccessibilityPaneTitle()));
        assertTrue("the pane says itself as it shows", said.isEmpty());
        String first = String.valueOf(cover.getContentDescription());
        assertTrue(first, first.endsWith("open again in 5 minutes."));

        spend(59 * SECOND);
        assertEquals("4:01", cover().countdownText());
        assertTrue("no word every second: " + said, said.isEmpty());
        assertEquals("what it reads holds still within the minute", first, String.valueOf(cover().getContentDescription()));
        spend(SECOND);
        assertEquals(1, said.size());
        assertTrue(String.valueOf(said.get(0)), String.valueOf(said.get(0)).endsWith("open again in 4 minutes."));
        spend(MINUTE - SECOND);
        assertEquals("once a minute at most", 1, said.size());
        spend(3 * MINUTE);
        assertEquals(4, said.size());
        assertTrue(String.valueOf(said.get(3)), String.valueOf(said.get(3)).endsWith("open again in 1 minute."));
        spend(MINUTE);
        assertNull("the break is over", cover());
        assertEquals("nothing said as it goes", 4, said.size());
    }

    /** The daily cover is a pane titled That's it for today, with no countdown to say. */
    @Test public void theDailyCoverIsAPaneTooWithNothingCountedDown() {
        List<CharSequence> said = new ArrayList<>();
        ScrollBreak.say = (view, text) -> said.add(text);
        daily(30);
        wallNow = at(20);
        open();
        spend(30 * MINUTE);
        assertNotNull(cover());
        assertEquals("That's it for today", String.valueOf(cover().getAccessibilityPaneTitle()));
        spend(5 * MINUTE);
        assertTrue(said.toString(), said.isEmpty());
    }

    @Test public void theDailyLimitCoversTheThreeUntilTomorrow() {
        daily(30);
        wallNow = at(20);
        open();
        select(profileTab);
        spend(40 * MINUTE);
        assertNull("the profile doesn't count", cover());
        select(homeTab);
        spend(20 * MINUTE);
        select(reelsTab);
        spend(10 * MINUTE - SECOND);
        assertNull("not yet", cover());
        spend(SECOND);
        assertNotNull("thirty minutes on the three", cover());
        assertEquals("no countdown for a day", "", cover().countdownText());
        assertTrue(String.valueOf(cover().getContentDescription()),
                String.valueOf(cover().getContentDescription()).startsWith("You've used today's time"));
        select(profileTab);
        spend(SECOND);
        assertNull("the profile still works", cover());
        select(searchTab);
        spend(SECOND);
        assertNotNull("Explore stays covered", cover());

        // An hour later on the clock nobody can set, still the same day.
        now += 60 * MINUTE;
        spend(SECOND);
        assertNotNull(cover());
        // Past midnight it's a new day.
        now += 3 * 60 * MINUTE;
        spend(SECOND);
        assertNull("a new day opens them", cover());
    }

    /** Setting the phone's clock ahead, or back after the phone starts again, doesn't hand the day's time back. */
    @Test public void aClockChangeDoesNotHandTheTimeBack() {
        daily(30);
        wallNow = at(20);
        open();
        spend(30 * MINUTE);
        assertNotNull(cover());

        wallNow += 24 * 60 * MINUTE;
        spend(SECOND);
        assertNotNull("a clock set a day ahead didn't open them", cover());

        leave();
        ScrollBreak.restartForTests();
        now += MINUTE;
        open();
        assertNotNull("nor did Instagram starting again", cover());

        leave();
        ScrollBreak.restartForTests();
        boot[0]++;
        now = 30 * SECOND;
        wallNow -= 48 * 60 * MINUTE;
        open();
        assertNotNull("nor the phone starting again with its clock set back", cover());

        now += 4 * 60 * MINUTE;
        spend(SECOND);
        assertNull("the next day opens them", cover());
    }

    /** The minutes used today stay after Instagram is ended, so a restart doesn't start the day over. */
    @Test public void theDaysMinutesStayAfterARestart() {
        daily(30);
        wallNow = at(10);
        open();
        spend(29 * MINUTE);
        leave();
        restartAfter(3 * 60 * MINUTE);
        open();
        spend(MINUTE - SECOND);
        assertNull(cover());
        spend(SECOND);
        assertNotNull("the twenty-nine minutes from before still counted", cover());
    }

    /** Pause takes the cover off at once, and the day's count is still there after it. */
    @Test public void pauseTakesTheDailyCoverOffAtOnce() {
        daily(30);
        wallNow = at(20);
        open();
        spend(30 * MINUTE);
        assertNotNull(cover());
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        spend(SECOND);
        assertNull("paused, nothing covers them", cover());
        PauseForTests.resume();
        spend(SECOND);
        assertNotNull("and the day's count stayed", cover());
        Settings.SCROLL_BREAK_DAILY.save(0);
        spend(SECOND);
        assertNull("no limit, no cover", cover());
    }
}
