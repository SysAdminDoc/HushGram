/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.res.Resources;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
import org.robolectric.util.ReflectionHelpers;

import app.hushgram.extension.instagram.misc.GlassTabBar;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;
import instagram.features.clips.viewer.actionbar.ClipsViewerActionBar;

/** Full screen Reels and Home: the bars hide on the screens the switches name and come back when they're left. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class FullScreenBarsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final int VIEWER = 7101, BAR = 7102, REELS_TAB = 7103, HOME_TAB = 7104, OTHER_TAB = 7105,
            INBOX = 7106, CHAT = 7107, TOP_BAR = 7108, SHEET_HOLDER = 7109, SHEET_CONTENT = 7110, INBOX_BAR = 7111,
            STORY = 7112, SEARCH_TAB = 7113, PROFILE_TAB = 7114, TITLES = 7115;

    /** The window's own size: a view is only on screen as far as the window goes. */
    private int W, H;
    private ActivityController<Activity> controller;
    private Activity activity;
    private FrameLayout root;
    private View viewer;
    private ViewGroup bar;
    private View reelsTab, homeTab, otherTab;

    @Before public void prepare() {
        FullScreenBars.resetHeightsForTests(null);
        Settings.FULL_SCREEN_REELS.resetToDefault();
        Settings.FULL_SCREEN_HOME.resetToDefault();
        Settings.FULL_SCREEN_MESSAGES.resetToDefault();
        Settings.FULL_SCREEN_STORIES.resetToDefault();
        Settings.FULL_SCREEN_EXPLORE.resetToDefault();
        Settings.FULL_SCREEN_PROFILE.resetToDefault();
        Settings.FULL_SCREEN_HIDES.resetToDefault();
        Settings.SEE_THROUGH_STATUS_BAR.resetToDefault();
        Settings.SEE_THROUGH_STATUS_BAR_REELS.resetToDefault();
        Settings.GLASS_TAB_BAR.resetToDefault();
        Settings.GLASS_TAB_BAR_FLOAT.resetToDefault();
        FullScreenBars.idForTests(FullScreenBars.STORY_VIEWER, STORY);
        FullScreenBars.idForTests(FullScreenBars.SEARCH_TAB, SEARCH_TAB);
        FullScreenBars.idForTests(FullScreenBars.PROFILE_TAB, PROFILE_TAB);
        FullScreenBars.idForTests(FullScreenBars.INBOX, INBOX);
        FullScreenBars.idForTests(FullScreenBars.CHAT, CHAT);
        FullScreenBars.idForTests(FullScreenBars.INBOX_BAR, INBOX_BAR);
        FullScreenBars.idForTests(FullScreenBars.VIEWER, VIEWER);
        FullScreenBars.idForTests(FullScreenBars.TAB_BAR, BAR);
        FullScreenBars.idForTests(FullScreenBars.REELS_TAB, REELS_TAB);
        FullScreenBars.idForTests(FullScreenBars.HOME_TAB, HOME_TAB);
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        W = activity.getWindow().getDecorView().getWidth();
        H = activity.getWindow().getDecorView().getHeight();
        assertTrue("the test window has a size", W > 0 && H > 0);
        root = new FrameLayout(activity);
        activity.setContentView(root);
        bar = new LinearLayout(activity);
        bar.setId(BAR);
        reelsTab = tab(REELS_TAB);
        homeTab = tab(HOME_TAB);
        otherTab = tab(OTHER_TAB);
        root.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 50));
        layout();
    }

    @After public void close() {
        FullScreenBars.release(activity);
        controller.close();
        Settings.FULL_SCREEN_REELS.resetToDefault();
        Settings.FULL_SCREEN_HOME.resetToDefault();
        Settings.FULL_SCREEN_MESSAGES.resetToDefault();
        Settings.FULL_SCREEN_STORIES.resetToDefault();
        Settings.FULL_SCREEN_EXPLORE.resetToDefault();
        Settings.FULL_SCREEN_PROFILE.resetToDefault();
        Settings.FULL_SCREEN_HIDES.resetToDefault();
        Settings.SEE_THROUGH_STATUS_BAR.resetToDefault();
        Settings.SEE_THROUGH_STATUS_BAR_REELS.resetToDefault();
        Settings.GLASS_TAB_BAR.resetToDefault();
        Settings.GLASS_TAB_BAR_FLOAT.resetToDefault();
        // A height taken here for the pill would otherwise reach the next class's tests.
        ReflectionHelpers.callStaticMethod(GlassTabBar.class, "resetForTests");
        // So would a watcher a test stood in for, the window it resumed, a guess and a test bar, even
        // where the test stopped before its own finally.
        FullScreenBars.registeredForTests(false);
        FullScreenBars.nowResumed(null);
        FullScreenBars.resetHeightsForTests(null);
        ReflectionHelpers.callStaticMethod(app.hushgram.extension.instagram.misc.BottomSpace.class, "forgetGuess");
        ReflectionHelpers.callStaticMethod(app.hushgram.extension.instagram.misc.HomeTopReport.class, "forgetForTests");
    }

    private View tab(int id) {
        View tab = new View(activity);
        tab.setId(id);
        bar.addView(tab, new LinearLayout.LayoutParams(10, 40));
        return tab;
    }

    private void showViewer(int width, int height) {
        if (viewer != null) root.removeView(viewer);
        viewer = new FrameLayout(activity);
        viewer.setId(VIEWER);
        root.addView(viewer, new FrameLayout.LayoutParams(width, height));
        layout();
    }

    private void select(View tab) {
        reelsTab.setSelected(false);
        homeTab.setSelected(false);
        otherTab.setSelected(false);
        tab.setSelected(true);
    }

    private void layout() {
        View decor = activity.getWindow().getDecorView();
        decor.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, W, H);
    }

    private FullScreenBars.Session watch() {
        FullScreenBars.track(activity);
        FullScreenBars.Session session = FullScreenBars.sessionFor(activity);
        assertNotNull(session);
        session.evaluate();
        return session;
    }

    private boolean barsGone() {
        int flags = activity.getWindow().getDecorView().getSystemUiVisibility();
        return (flags & FullScreenBars.IMMERSIVE_FLAGS) == FullScreenBars.IMMERSIVE_FLAGS;
    }

    private FullScreenBars.Screen screen() {
        return FullScreenBars.screenOf(activity.getWindow().getDecorView());
    }

    @Test public void bothSwitchesStartOffAndNothingHides() {
        assertFalse(Settings.FULL_SCREEN_REELS.get());
        assertFalse(Settings.FULL_SCREEN_HOME.get());
        showViewer(W, H);
        assertFalse(watch().isHidden());
        assertFalse(barsGone());
    }

    /** The viewer's top bar and the window's sizes as Instagram has them: laid out again, and its layout heard. */
    private void relayout() {
        layout();
        activity.getWindow().getDecorView().getViewTreeObserver().dispatchOnGlobalLayout();
    }

    /**
     * With the status bar hidden, a reels top bar inside the camera cutout's band is lowered below it
     * by padding and height, the way Instagram's edge to edge screens do it, and gets its own back when
     * the bar shows again (#525). Padding Instagram gives it meanwhile is the bar's own from then on.
     */
    @Test public void theReelsTopBarMovesBelowTheCameraCutoutWhileTheStatusBarIsHidden() {
        FullScreenBars.idForTests(ReelsTopBar.BAR_ID, TOP_BAR);
        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        ViewGroup top = new FrameLayout(activity);
        top.setId(TOP_BAR);
        ((ViewGroup) viewer).addView(top, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 20));
        relayout();
        // The cutout reaches 30 pixels past where the bar starts, wherever the test window puts it.
        FullScreenBars.cutoutForTests(ReelsBarCutout.layoutTop(top, activity.getWindow().getDecorView()) + 30);
        View below = new FrameLayout(activity);
        below.setId(TOP_BAR);
        FrameLayout.LayoutParams low = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 20);
        low.topMargin = 100;
        ((ViewGroup) viewer).addView(below, low);
        relayout();
        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        assertEquals(30, top.getPaddingTop());
        assertEquals("taller by as much, so its row keeps its height", 50, top.getLayoutParams().height);
        assertEquals("a bar clear of the cutout stays as it is", 0, below.getPaddingTop());
        assertEquals(1, session.barsLowered());

        relayout();
        session.evaluate();
        assertEquals("lowered once, not again at each look", 30, top.getPaddingTop());
        assertEquals(50, top.getLayoutParams().height);

        top.setPadding(0, 40, 0, 0);
        top.getLayoutParams().height = 60;
        relayout();
        session.evaluate();
        assertEquals("Instagram's own padding already clears it", 40, top.getPaddingTop());
        assertEquals(60, top.getLayoutParams().height);
        assertEquals(0, session.barsLowered());

        top.setPadding(0, 0, 0, 0);
        top.getLayoutParams().height = 20;
        relayout();
        session.evaluate();
        assertEquals(30, top.getPaddingTop());
        assertEquals(50, top.getLayoutParams().height);

        Settings.FULL_SCREEN_REELS.save(false);
        session.evaluate();
        assertFalse(session.isHidden());
        assertEquals("the status bar back, the bar has its own padding", 0, top.getPaddingTop());
        assertEquals(20, top.getLayoutParams().height);
        assertEquals(0, session.barsLowered());
    }

    /** Home's list, the last one {@link #homeFeed} put on screen. */
    private MainFeedRecyclerView feed;

    /** Home's list on screen behind its top bar, starting [top] pixels down the window's content. */
    private MainFeedRecyclerView homeFeed(int top) {
        feed = new MainFeedRecyclerView(activity);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 400);
        params.topMargin = top;
        root.addView(feed, 0, params);
        relayout();
        return feed;
    }

    /**
     * Home's top bar at the window's top over Home's list starting [feedTop] down, and the status bar's
     * height Instagram offers, 30 pixels past the bar's top.
     */
    private ViewGroup homeTopBar(int feedTop) {
        FullScreenBars.idForTests(StatusBarRoom.BAR_IDS[0], TOP_BAR);
        select(homeTab);
        homeFeed(feedTop);
        ViewGroup top = new FrameLayout(activity);
        top.setId(TOP_BAR);
        root.addView(top, 1, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 20));
        relayout();
        return top;
    }

    private int statusPast(View top) {
        return ReelsBarCutout.layoutTop(top, activity.getWindow().getDecorView()) + 30;
    }

    /**
     * #919: See-through status bar starts off. On, Home runs up behind the status bar, which still shows:
     * Instagram's copy of its height goes to 0 as for a hidden bar, its kept screens hear it, and Home's top
     * bar is lowered below the clock by padding and height. Reels keeps Instagram's look, and the switch
     * turned off gives back the height and the bar's own padding. Home's list starts below the clock here,
     * so only the bar is lowered.
     */
    @Test public void seeThroughStatusBarRunsHomeUpBehindTheClockWithItsTopBarBelowIt() {
        assertFalse("off to start", Settings.SEE_THROUGH_STATUS_BAR.get());
        List<String> told = new ArrayList<>();
        FullScreenBars.resetHeightsForTests((listener, status, nav) -> told.add(listener + " " + status + " " + nav));
        FullScreenBars.registeredForTests(true);
        try {
            ViewGroup top = homeTopBar(200);
            int status = statusPast(top);
            FullScreenBars.nowResumed(activity);
            heights(status, 63);
            FullScreenBars.Session session = watch();
            assertFalse(session.runsBehindNow());
            assertEquals(status, FullScreenBars.barHeight(status));
            assertEquals(0, top.getPaddingTop());

            Settings.SEE_THROUGH_STATUS_BAR.save(true);
            FullScreenBars.heightsAsked(activity, "home");
            heights(status, 63);
            assertTrue("nothing new to tell yet", told.isEmpty());
            session.evaluate();
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(session.runsBehindNow());
            assertFalse("the status bar still shows", session.isHidden());
            assertFalse(barsGone());
            assertEquals("the screens heard the 0", "home 0 63", told.get(told.size() - 1));
            assertEquals("Instagram keeps no room for the bar", 0, FullScreenBars.barHeight(status));
            assertEquals("the navigation bar keeps its room", 63, FullScreenBars.navBarHeight(63));
            assertEquals(30, top.getPaddingTop());
            assertEquals("taller by as much, so its row keeps its height", 50, top.getLayoutParams().height);
            assertEquals(1, session.barsBelowTheClock());

            relayout();
            session.evaluate();
            assertEquals("lowered once, not again at each look", 30, top.getPaddingTop());
            assertEquals(50, top.getLayoutParams().height);

            showViewer(W, H);
            session.evaluate();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse("Reels look as Instagram draws them", session.runsBehindNow());
            assertEquals("home " + status + " 63", told.get(told.size() - 1));
            assertEquals(status, FullScreenBars.barHeight(status));
            assertEquals(0, top.getPaddingTop());
            assertEquals(20, top.getLayoutParams().height);

            root.removeView(viewer);
            relayout();
            session.evaluate();
            assertTrue("back on Home", session.runsBehindNow());
            assertEquals(30, top.getPaddingTop());

            Settings.SEE_THROUGH_STATUS_BAR.save(false);
            session.evaluate();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(session.runsBehindNow());
            assertEquals("home " + status + " 63", told.get(told.size() - 1));
            assertEquals(status, FullScreenBars.barHeight(status));
            assertEquals("the bar has its own padding back", 0, top.getPaddingTop());
            assertEquals(20, top.getLayoutParams().height);
            assertEquals(0, session.barsBelowTheClock());
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /**
     * #1087: the story camera opens in the main window over Home, and its 9:16 layout reads the status
     * bar's height Instagram keeps once, as it's made, and lays the story editor out below it. Made while
     * See-through status bar ran Home up behind the clock, or while Full screen Home hid the status bar,
     * it read HushGram's 0 and drew the editor for a gallery photo a status bar's height too high. Each
     * such layout gets the height Instagram last offered. A height given through, and a 0 of Instagram's
     * own, go through as they came.
     */
    @Test public void aCameraLayoutMadeOverHomeGetsTheStatusBarWithEverySwitch() {
        FullScreenBars.registeredForTests(true);
        try {
            ViewGroup top = homeTopBar(200);
            int status = statusPast(top);
            FullScreenBars.nowResumed(activity);
            assertEquals("no heights yet", 0, cameraStatus(0));
            heights(status, 63);
            FullScreenBars.Session session = watch();
            assertEquals(status, FullScreenBars.barHeight(status));
            assertEquals("a height given through stays", status, cameraStatus(status));
            assertEquals("and a 0 then is Instagram's own", 0, cameraStatus(0));

            Settings.SEE_THROUGH_STATUS_BAR.save(true);
            session.evaluate();
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(session.runsBehindNow());
            assertFalse("the status bar still shows", session.isHidden());
            assertEquals("Instagram keeps no room for the bar", 0, FullScreenBars.barHeight(status));
            assertEquals("the camera's layout gets the status bar's height", status, cameraStatus(0));

            Settings.FULL_SCREEN_HOME.save(true);
            session.evaluate();
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(session.isHidden());
            assertEquals(0, FullScreenBars.barHeight(status));
            assertEquals("with the bars hidden too", status, cameraStatus(0));

            Settings.SEE_THROUGH_STATUS_BAR.save(false);
            session.evaluate();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(0, FullScreenBars.barHeight(status));
            assertEquals("with only Full screen Home", status, cameraStatus(0));

            Settings.FULL_SCREEN_HOME.save(false);
            session.evaluate();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(session.isHidden());
            assertEquals(status, FullScreenBars.barHeight(status));
            assertEquals("both off, the height goes through", status, cameraStatus(status));
            assertEquals("and a 0 then is Instagram's own again", 0, cameraStatus(0));
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /** What the camera's 9:16 layout builds itself with when Instagram's copy of the status bar's height holds [kept]. */
    private static int cameraStatus(int kept) {
        return FullScreenBars.cameraStatusBarHeight(kept);
    }

    /**
     * #919: a top bar laid out below the clock already, or padded clear of it by Instagram, is left as it is,
     * and padding Instagram gives a lowered bar is the bar's own from then on. The pause that ends the window's
     * session puts the bar back, and the height answered 0 is owed back to Instagram's copy.
     */
    @Test public void seeThroughStatusBarLeavesABarClearOfTheClockAndPutsBackOnAPause() {
        Settings.SEE_THROUGH_STATUS_BAR.save(true);
        ViewGroup top = homeTopBar(200);
        int status = statusPast(top);
        View below = new FrameLayout(activity);
        below.setId(TOP_BAR);
        FrameLayout.LayoutParams low = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 20);
        low.topMargin = 200;
        root.addView(below, low);
        relayout();
        heights(status, 63);
        FullScreenBars.Session session = watch();
        assertTrue(session.runsBehindNow());
        assertEquals(30, top.getPaddingTop());
        assertEquals("a bar below the clock stays as it is", 0, below.getPaddingTop());
        assertEquals(1, session.barsBelowTheClock());

        top.setPadding(0, 40, 0, 0);
        top.getLayoutParams().height = 60;
        relayout();
        session.evaluate();
        assertEquals("Instagram's own padding already clears it", 40, top.getPaddingTop());
        assertEquals(60, top.getLayoutParams().height);
        assertEquals(0, session.barsBelowTheClock());

        top.setPadding(0, 0, 0, 0);
        top.getLayoutParams().height = 20;
        relayout();
        session.evaluate();
        assertEquals(30, top.getPaddingTop());

        FullScreenBars.release(activity);
        assertEquals("put back as the window pauses", 0, top.getPaddingTop());
        assertEquals(20, top.getLayoutParams().height);
        assertArrayEquals("the 0 is owed back", new int[] {status, 0}, FullScreenBars.heightsToGiveBack());
        assertEquals(status, FullScreenBars.barHeight(status));
    }

    /**
     * Stands in for Home's list, found by its class's name as in Instagram. It scrolls up only while scrolled
     * down, always down to more posts, and stops at its top.
     */
    static final class MainFeedRecyclerView extends FrameLayout {
        MainFeedRecyclerView(Activity activity) {
            super(activity);
        }

        @Override public boolean canScrollVertically(int direction) {
            return direction > 0 || getScrollY() > 0;
        }

        @Override public void scrollTo(int x, int y) {
            super.scrollTo(x, Math.max(0, y));
        }
    }

    /**
     * #919: Home's bar floats over Home's list, so with both run up behind the clock the list is padded as
     * far as the bar is lowered and stops clipping to its padding: its first posts start below the bar and
     * scroll up behind the clock. Turned off, the list gets its own padding and clipping back.
     */
    @Test public void seeThroughStatusBarStartsHomesPostsBelowItsLoweredBar() {
        ViewGroup top = homeTopBar(0);
        ViewGroup list = feed;
        list.setPadding(0, 4, 0, 9);
        relayout();
        int status = statusPast(top);
        heights(status, 63);
        FullScreenBars.Session session = watch();
        assertEquals(4, list.getPaddingTop());
        assertTrue(list.getClipToPadding());

        Settings.SEE_THROUGH_STATUS_BAR.save(true);
        session.evaluate();
        assertTrue(session.runsBehindNow());
        assertEquals(30, top.getPaddingTop());
        assertEquals("the posts start below the lowered bar", 30, list.getPaddingTop());
        assertEquals("the list keeps its own bottom padding", 9, list.getPaddingBottom());
        assertEquals("and its height", 400, list.getLayoutParams().height);
        assertFalse("posts scroll up behind the clock", list.getClipToPadding());
        assertEquals(2, session.barsBelowTheClock());

        relayout();
        session.evaluate();
        assertEquals("padded once, not again at each look", 30, list.getPaddingTop());

        Settings.SEE_THROUGH_STATUS_BAR.save(false);
        session.evaluate();
        assertEquals("the list's own padding back", 4, list.getPaddingTop());
        assertTrue(list.getClipToPadding());
        assertEquals(0, top.getPaddingTop());
        assertEquals(0, session.barsBelowTheClock());
    }

    /**
     * #1010, both account shapes. On one, Instagram keeps no room for the clock and Home's bar and list both
     * start under it, so both go down by the status bar's height. On the other, Instagram lays the bar out
     * below the clock itself while the list runs up behind it with room for the bar of its own. The bar
     * stays as it is there, and so does the list: padded anyway, its first post started a status bar's
     * height below the bar, an empty band at the top of Home.
     */
    @Test public void seeThroughStatusBarPadsHomesListOnlyAsFarAsItsBarWasLowered() {
        Settings.SEE_THROUGH_STATUS_BAR.save(true);
        ViewGroup top = homeTopBar(0);
        int status = statusPast(top);
        heights(status, 63);
        FullScreenBars.Session session = watch();
        assertTrue(session.runsBehindNow());
        assertEquals(30, top.getPaddingTop());
        assertEquals("the posts go down with the bar", 30, feed.getPaddingTop());
        Settings.SEE_THROUGH_STATUS_BAR.save(false);
        session.evaluate();
        assertEquals(0, top.getPaddingTop());
        assertEquals(0, feed.getPaddingTop());

        // The other account: the bar laid out below the clock by Instagram, the list behind it.
        FrameLayout.LayoutParams below = (FrameLayout.LayoutParams) top.getLayoutParams();
        below.topMargin = 30;
        top.setLayoutParams(below);
        relayout();
        Settings.SEE_THROUGH_STATUS_BAR.save(true);
        session.evaluate();
        assertTrue(session.runsBehindNow());
        assertEquals("the bar is clear of the clock already", 0, top.getPaddingTop());
        assertEquals("so the list keeps its own room for it, with no band above its first post", 0, feed.getPaddingTop());
        assertEquals(0, session.barsBelowTheClock());
    }

    /**
     * #1010: the list's room is for a lowered bar on screen. A Home with no bar by its name keeps the list's
     * own padding, and when Instagram takes a lowered bar away the list gets its padding back, and its room
     * again once the bar is back.
     */
    @Test public void seeThroughStatusBarGivesBackHomesListRoomWithoutItsBar() {
        Settings.SEE_THROUGH_STATUS_BAR.save(true);
        ViewGroup top = homeTopBar(0);
        int status = statusPast(top);
        heights(status, 63);
        FullScreenBars.Session session = watch();
        assertEquals(30, feed.getPaddingTop());

        top.setVisibility(View.GONE);
        relayout();
        session.evaluate();
        assertEquals("no bar, no room for one", 0, feed.getPaddingTop());

        top.setVisibility(View.VISIBLE);
        relayout();
        session.evaluate();
        assertEquals(30, top.getPaddingTop());
        assertEquals("the bar back, its room back", 30, feed.getPaddingTop());

        root.removeView(top);
        relayout();
        session.evaluate();
        assertTrue("Home's feed still runs behind the clock", session.runsBehindNow());
        assertEquals("a Home with no bar by its name", 0, feed.getPaddingTop());
    }

    /**
     * #1010: the [HOME TOP] report says who set what at the top of Home, for which view: the 0 answered for
     * Instagram's room for the status bar, how far the bar and the list went down, and the room given back.
     */
    @Test public void seeThroughStatusBarSaysInTheReportWhatItSetAtTheTopOfHome() {
        Settings.SEE_THROUGH_STATUS_BAR.save(true);
        ViewGroup top = homeTopBar(0);
        int status = statusPast(top);
        heights(status, 63);
        FullScreenBars.Session session = watch();
        assertEquals(0, FullScreenBars.barHeight(status));
        String notes = homeTopNotes();
        assertTrue(notes, notes.contains("Full screen and See-through status bar: Instagram's room for the status bar answered 0 of " + status));
        assertTrue(notes, notes.contains("See-through status bar: FrameLayout ")
                && notes.contains(" lowered by 30 for a " + status + " status bar, top padding 0 to 30, height 20 to 50"));
        assertTrue(notes, notes.contains("See-through status bar: MainFeedRecyclerView ")
                && notes.contains(" padded by 30 for a " + status + " status bar, top padding 0 to 30"));

        top.setVisibility(View.GONE);
        relayout();
        session.evaluate();
        notes = homeTopNotes();
        assertTrue(notes, notes.contains(" gave back its room, top padding 0"));
        assertFalse("the list's newest note replaces its last:\n" + notes, notes.contains(" padded by 30 for a "));

        Settings.SEE_THROUGH_STATUS_BAR.save(false);
        session.evaluate();
        notes = homeTopNotes();
        assertTrue(notes, notes.contains(" put back, top padding 0"));
    }

    /** The [HOME TOP] report's notes, one per line. */
    private static String homeTopNotes() {
        List<String> notes = ReflectionHelpers.callStaticMethod(app.hushgram.extension.instagram.misc.HomeTopReport.class, "notes");
        return String.join("\n", notes);
    }

    /**
     * #919: on a cold start Home's list is at its top when it's padded, and the layout that follows keeps its
     * first post where it was, which leaves the list scrolled down by as much. Once that layout is done it's
     * scrolled back to its top, so the first post starts below the lowered bar. A list scrolled down when
     * it's padded stays where it is.
     */
    @Test public void seeThroughStatusBarScrollsHomesListBackToItsTopOnceLowered() {
        ViewGroup top = homeTopBar(0);
        heights(statusPast(top), 63);
        Settings.SEE_THROUGH_STATUS_BAR.save(true);
        FullScreenBars.Session session = watch();
        assertTrue(session.runsBehindNow());
        assertEquals(30, feed.getPaddingTop());
        // Where the layout the padding asked for leaves the list.
        feed.scrollTo(0, 25);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("back at its top, its first post below the bar", 0, feed.getScrollY());

        Settings.SEE_THROUGH_STATUS_BAR.save(false);
        session.evaluate();
        assertEquals(0, feed.getPaddingTop());
        feed.scrollTo(0, 500);
        Settings.SEE_THROUGH_STATUS_BAR.save(true);
        session.evaluate();
        assertEquals(30, feed.getPaddingTop());
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("a list scrolled down stays where it is", 500, feed.getScrollY());
    }

    /**
     * #919: Instagram slides Home's top bar up by its own height as the posts scroll, which would leave the
     * lowered bar's room below the clock showing as a strip. While it slides, the bar is cut short by as
     * much of that room as it slid of its own height, so slid all the way none of it shows. At rest it's
     * whole, a slide of a view it's in counts too, a clip of Instagram's own is left as it is, and the
     * switch turned off takes the cut away.
     */
    @Test public void seeThroughStatusBarCutsHomesTopBarShortAsItSlidesUp() {
        ViewGroup top = homeTopBar(200);
        heights(statusPast(top), 63);
        Settings.SEE_THROUGH_STATUS_BAR.save(true);
        FullScreenBars.Session session = watch();
        relayout();
        assertEquals("its own 20 and 30 of room for the clock", 50, top.getHeight());
        ViewTreeObserver frames = activity.getWindow().getDecorView().getViewTreeObserver();
        frames.dispatchOnPreDraw();
        assertNull("whole at rest", top.getClipBounds());

        top.setTranslationY(-10);
        frames.dispatchOnPreDraw();
        assertEquals("half its height slid, half the room gone", new Rect(0, 0, top.getWidth(), 35), top.getClipBounds());
        top.setTranslationY(-20);
        frames.dispatchOnPreDraw();
        assertEquals("slid all the way, none of the room shows", 20, top.getClipBounds().bottom);
        top.setTranslationY(-40);
        frames.dispatchOnPreDraw();
        assertEquals(20, top.getClipBounds().bottom);
        top.setTranslationY(0);
        frames.dispatchOnPreDraw();
        assertNull("whole again back at rest", top.getClipBounds());

        root.setTranslationY(-10);
        frames.dispatchOnPreDraw();
        assertEquals("the view it's in slid", 35, top.getClipBounds().bottom);
        root.setTranslationY(0);
        frames.dispatchOnPreDraw();
        assertNull(top.getClipBounds());

        Rect own = new Rect(0, 0, 5, 5);
        top.setClipBounds(own);
        top.setTranslationY(-10);
        frames.dispatchOnPreDraw();
        assertEquals("Instagram's own clip stays", own, top.getClipBounds());
        top.setClipBounds(null);
        frames.dispatchOnPreDraw();
        assertEquals(35, top.getClipBounds().bottom);

        Settings.SEE_THROUGH_STATUS_BAR.save(false);
        session.evaluate();
        assertNull("the cut goes with the switch", top.getClipBounds());
        assertEquals(0, top.getPaddingTop());
        frames.dispatchOnPreDraw();
        assertNull(top.getClipBounds());
    }

    /**
     * #919: with See-through status bar on, only Home's feed runs up behind the clock. Stories, a chat, your
     * messages, a page opened over Home (which takes Home's list out) and Home's page kept off to the side
     * keep Instagram's room for the bar. Home's own full screen hides the status bar as it did, and once Home
     * shows the bars again its status bar's 0 stays while the navigation bar's height comes back.
     */
    @Test public void seeThroughStatusBarRunsOnlyHomesFeedBehindAndOutlastsHomesFullScreen() {
        Settings.SEE_THROUGH_STATUS_BAR.save(true);
        heights(75, 63);
        View story = messagesView(STORY, W, H);
        assertEquals(FullScreenBars.Screen.STORIES, screen());
        FullScreenBars.Session session = watch();
        assertFalse("stories look as Instagram draws them", session.runsBehindNow());
        assertEquals(75, FullScreenBars.barHeight(75));
        root.removeView(story);

        View chat = messagesView(CHAT, W, H);
        session.evaluate();
        assertEquals(FullScreenBars.Screen.MESSAGES, screen());
        assertFalse("a chat's header has no room made for it", session.runsBehindNow());
        root.removeView(chat);

        View inbox = messagesView(INBOX, W, H);
        session.evaluate();
        assertEquals(FullScreenBars.Screen.MESSAGES, screen());
        assertFalse("your messages keep Instagram's room", session.runsBehindNow());
        assertEquals(75, FullScreenBars.barHeight(75));
        root.removeView(inbox);

        select(homeTab);
        layout();
        session.evaluate();
        assertEquals(FullScreenBars.Screen.HOME, screen());
        assertFalse("a page opened over Home took its list out", session.runsBehindNow());
        assertEquals(75, FullScreenBars.barHeight(75));

        homeFeed(0);
        FrameLayout.LayoutParams aside = new FrameLayout.LayoutParams(W, 400);
        aside.leftMargin = -W;
        feed.setLayoutParams(aside);
        relayout();
        session.evaluate();
        assertFalse("Home's page kept off to the side", session.runsBehindNow());
        assertEquals(75, FullScreenBars.barHeight(75));

        feed.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 400));
        relayout();
        session.evaluate();
        assertTrue("Home's feed on screen runs behind the clock", session.runsBehindNow());
        assertEquals(0, FullScreenBars.barHeight(75));

        Settings.FULL_SCREEN_HOME.save(true);
        session.evaluate();
        assertTrue(session.isHidden());
        assertFalse("Home hides the status bar itself", session.runsBehindNow());
        assertEquals(0, FullScreenBars.barHeight(75));
        assertEquals(0, FullScreenBars.navBarHeight(63));

        Settings.FULL_SCREEN_HOME.save(false);
        session.evaluate();
        assertFalse(session.isHidden());
        assertTrue(session.runsBehindNow());
        assertEquals("the status bar's 0 stays", 0, FullScreenBars.barHeight(75));
        assertEquals("the navigation bar's room comes back", 63, FullScreenBars.navBarHeight(63));
    }

    /**
     * Discussion #1078: See-through status bar on Reels starts off, and Home's switch alone leaves Reels as
     * Instagram draws them. On, a reel runs up behind the clock while the status bar still shows: the screens
     * hear 0 for it, the Reels top bar is lowered below the clock, and a shade as tall as the bar, darkest at the
     * top, sits behind the clock. Full screen Reels hiding the status bar comes first and takes the shade off,
     * and the switch turned off, or Reels left, puts everything back.
     */
    @Test public void seeThroughStatusBarOnReelsRunsAReelUpBehindTheClockUnderAShade() {
        assertFalse("off to start", Settings.SEE_THROUGH_STATUS_BAR_REELS.get());
        FullScreenBars.idForTests(ReelsTopBar.BAR_ID, TOP_BAR);
        List<String> told = new ArrayList<>();
        FullScreenBars.resetHeightsForTests((listener, status, nav) -> told.add(listener + " " + status + " " + nav));
        FullScreenBars.registeredForTests(true);
        try {
            showViewer(W, H);
            ViewGroup top = new FrameLayout(activity);
            top.setId(TOP_BAR);
            ((ViewGroup) viewer).addView(top, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 20));
            relayout();
            int status = statusPast(top);
            FullScreenBars.nowResumed(activity);
            heights(status, 63);
            Settings.SEE_THROUGH_STATUS_BAR.save(true);
            FullScreenBars.Session session = watch();
            assertEquals(FullScreenBars.Screen.REELS, screen());
            assertFalse("Home's switch leaves Reels alone", session.runsBehindNow());
            assertEquals(status, FullScreenBars.barHeight(status));
            assertEquals(0, top.getPaddingTop());
            assertNull(session.reelsShadeForTests());

            Settings.SEE_THROUGH_STATUS_BAR_REELS.save(true);
            FullScreenBars.heightsAsked(activity, "reels");
            heights(status, 63);
            session.evaluate();
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(session.runsBehindNow());
            assertFalse("the status bar still shows", session.isHidden());
            assertFalse(barsGone());
            assertEquals("the screens heard the 0", "reels 0 63", told.get(told.size() - 1));
            assertEquals(0, FullScreenBars.barHeight(status));
            assertEquals("the navigation bar keeps its room", 63, FullScreenBars.navBarHeight(63));
            assertEquals("the top bar below the clock", 30, top.getPaddingTop());
            assertEquals("taller by as much, so its row keeps its height", 50, top.getLayoutParams().height);
            assertEquals(1, session.barsLowered());
            GradientDrawable shade = (GradientDrawable) session.reelsShadeForTests();
            assertNotNull("a shade behind the clock", shade);
            assertEquals(new Rect(0, 0, W, status), shade.getBounds());
            assertArrayEquals("darkest at the top, gone at its foot",
                    new int[] {FullScreenBars.REELS_SHADE_TOP, 0}, shade.getColors());
            assertEquals("Home's room stays Home's", 0, session.barsBelowTheClock());

            relayout();
            session.evaluate();
            assertEquals("lowered once, not again at each look", 30, top.getPaddingTop());
            assertEquals(50, top.getLayoutParams().height);
            assertTrue("one shade", shade == session.reelsShadeForTests());

            FullScreenBars.cutoutForTests(status);
            Settings.FULL_SCREEN_REELS.save(true);
            session.evaluate();
            assertTrue(session.isHidden());
            assertFalse("Full screen Reels hides the bar itself", session.runsBehindNow());
            assertNull("no shade over a hidden bar", session.reelsShadeForTests());
            assertEquals("below the camera instead", 30, top.getPaddingTop());

            Settings.FULL_SCREEN_REELS.save(false);
            session.evaluate();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(session.isHidden());
            assertTrue(session.runsBehindNow());
            assertEquals("the status bar's 0 stays", 0, FullScreenBars.barHeight(status));
            assertEquals(30, top.getPaddingTop());
            assertNotNull("the shade is back", session.reelsShadeForTests());

            Settings.SEE_THROUGH_STATUS_BAR_REELS.save(false);
            session.evaluate();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(session.runsBehindNow());
            assertEquals("reels " + status + " 63", told.get(told.size() - 1));
            assertEquals(status, FullScreenBars.barHeight(status));
            assertEquals("the bar has its own padding back", 0, top.getPaddingTop());
            assertEquals(20, top.getLayoutParams().height);
            assertEquals(0, session.barsLowered());
            assertNull(session.reelsShadeForTests());

            Settings.SEE_THROUGH_STATUS_BAR_REELS.save(true);
            session.evaluate();
            assertNotNull(session.reelsShadeForTests());
            root.removeView(viewer);
            relayout();
            session.evaluate();
            assertFalse("Reels left", session.runsBehindNow());
            assertNull("the shade goes with it", session.reelsShadeForTests());
            assertEquals(status, FullScreenBars.barHeight(status));
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /**
     * Discussion #1078 on 458: the Reels top bar is a RelativeLayout that centers the Reels and Friends titles in its
     * whole height, padding and all, so with the bar lowered below the clock the titles rode half as far as the + and
     * the filter. They go the rest of the way by the bar's own title offset, half the padding rounded up, set once, and
     * the offset goes back with the padding. Titles laid out from the bar's top follow the padding by themselves.
     */
    @Test public void theReelsTitlesStayLevelWithTheButtonsOfATopBarLoweredBelowTheClock() {
        FullScreenBars.idForTests("clips_viewer_action_bar_title_container", TITLES);
        FullScreenBars.resetHeightsForTests((listener, status, nav) -> { });
        FullScreenBars.registeredForTests(true);
        HookStatus.clear();
        try {
            showViewer(W, H);
            ClipsViewerActionBar top = new ClipsViewerActionBar(activity);
            View plus = new View(activity);
            RelativeLayout.LayoutParams start = new RelativeLayout.LayoutParams(40, ViewGroup.LayoutParams.MATCH_PARENT);
            start.addRule(RelativeLayout.ALIGN_PARENT_START);
            top.addView(plus, start);
            View titles = new View(activity);
            titles.setId(TITLES);
            RelativeLayout.LayoutParams centered = new RelativeLayout.LayoutParams(200, ViewGroup.LayoutParams.MATCH_PARENT);
            centered.addRule(RelativeLayout.CENTER_IN_PARENT);
            top.addView(titles, centered);
            top.titles(titles);
            ((ViewGroup) viewer).addView(top, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 56));
            relayout();
            assertEquals("level as Instagram lays them out", plus.getTop(), shownTop(titles));
            // The clock reaches 31 pixels past the bar's top, an odd count, so half of it rounds.
            int status = ReelsBarCutout.layoutTop(top, activity.getWindow().getDecorView()) + 31;
            FullScreenBars.nowResumed(activity);
            heights(status, 63);
            Settings.SEE_THROUGH_STATUS_BAR_REELS.save(true);
            FullScreenBars.Session session = watch();
            relayout();
            assertTrue(session.runsBehindNow());
            assertEquals(31, top.getPaddingTop());
            assertEquals(87, top.getLayoutParams().height);
            assertEquals("the + below the clock", 31, plus.getTop());
            assertEquals("the titles keep their height", 56, titles.getHeight());
            assertEquals("the titles on the +'s row", plus.getTop(), shownTop(titles));
            assertEquals("half the padding, rounded up", 16, top.titleOffset());
            String report = HookStatus.report().toString();
            assertTrue(report, report.contains("Reels titles moved down with their top bar 1"));

            relayout();
            session.evaluate();
            relayout();
            assertEquals("set once, not at each look", 1, top.titleOffsetsSet());
            assertEquals(plus.getTop(), shownTop(titles));

            Settings.SEE_THROUGH_STATUS_BAR_REELS.save(false);
            session.evaluate();
            relayout();
            assertEquals(0, top.getPaddingTop());
            assertEquals("the bar's own offset back", 0, top.titleOffset());
            assertEquals(0f, titles.getTranslationY(), 0f);
            assertEquals(plus.getTop(), shownTop(titles));

            // Titles laid out from the bar's top, as in the bar Instagram builds in code.
            RelativeLayout.LayoutParams fromTop = new RelativeLayout.LayoutParams(200, ViewGroup.LayoutParams.MATCH_PARENT);
            fromTop.addRule(RelativeLayout.ALIGN_PARENT_TOP);
            titles.setLayoutParams(fromTop);
            Settings.SEE_THROUGH_STATUS_BAR_REELS.save(true);
            session.evaluate();
            relayout();
            assertEquals(31, top.getPaddingTop());
            assertEquals("they follow the padding", plus.getTop(), shownTop(titles));
            assertEquals("no offset for them", 0, top.titleOffset());
            assertEquals(2, top.titleOffsetsSet());
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /** Where [view] shows below its parent's top: laid out, then moved by its translation. */
    private static int shownTop(View view) {
        return view.getTop() + Math.round(view.getTranslationY());
    }

    /**
     * #626: on a Galaxy S21 with the bars hidden, Instagram sized the comments sheet's content past the
     * window's foot, so the comment box sat under the screen. The content is padded up by as much while
     * the bars stay hidden, kept as it is while the keyboard shows, and gets its own padding back when it
     * fits again or the bars come back. Padding Instagram gives it meanwhile is the content's own.
     */
    @Test public void aSheetsContentSizedPastTheWindowsFootIsPaddedBackOnScreen() {
        FullScreenBars.idForTests(SheetsOnScreen.HOLDER, SHEET_HOLDER);
        FullScreenBars.idForTests(SheetsOnScreen.CONTENT, SHEET_CONTENT);
        boolean[] up = {false};
        FullScreenBars.keyboardForTests(() -> up[0]);
        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        int top = windowTop(root);
        int shown = H / 2;
        // Instagram's holder fills the window, and the sheet in it is slid up by a translation.
        FrameLayout holder = new FrameLayout(activity);
        holder.setId(SHEET_HOLDER);
        root.addView(holder, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout sheet = new FrameLayout(activity);
        sheet.setTranslationY(H - top - shown);
        holder.addView(sheet, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout content = new FrameLayout(activity);
        content.setId(SHEET_CONTENT);
        sheet.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout comments = new LinearLayout(activity);
        comments.setOrientation(LinearLayout.VERTICAL);
        comments.addView(new View(activity), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        View box = new View(activity);
        comments.addView(box, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 30));
        // The part showing worked out 40 pixels taller than the window has.
        content.addView(comments, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, shown + 40));
        relayout();
        assertEquals("the box starts out under the window's foot", H + 40, windowTop(box) + box.getHeight());

        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        assertEquals(40, comments.getPaddingBottom());
        assertEquals(shown + 40, comments.getHeight());
        assertEquals(1, session.sheetsLifted());
        relayout();
        assertEquals("the comment box ends at the window's foot", H, windowTop(box) + box.getHeight());
        session.evaluate();
        assertEquals("padded once, not again at each look", 40, comments.getPaddingBottom());

        // Instagram shortens the content for the keys, past where the window's foot would have it.
        up[0] = true;
        resize(comments, shown / 2);
        relayout();
        session.evaluate();
        assertEquals("kept as it is while the keyboard shows", 40, comments.getPaddingBottom());

        up[0] = false;
        resize(comments, shown);
        relayout();
        session.evaluate();
        assertEquals("content that fits gets its own padding back", 0, comments.getPaddingBottom());
        assertEquals(0, session.sheetsLifted());

        comments.setPadding(0, 0, 0, 12);
        resize(comments, shown + 40);
        relayout();
        session.evaluate();
        assertEquals("on top of Instagram's own padding", 52, comments.getPaddingBottom());

        Settings.FULL_SCREEN_REELS.save(false);
        session.evaluate();
        assertFalse(session.isHidden());
        assertEquals("the bars back, the content has its own padding", 12, comments.getPaddingBottom());
        assertEquals(0, session.sheetsLifted());
    }

    /**
     * #626, the way Instagram 454 keeps a comments sheet to what shows: content as tall as its holder,
     * its bottom padded by the part below the window's foot. Padding that comes up short is made up, and
     * padding Instagram sets itself after that, as at each frame of a drag, takes over.
     */
    @Test public void aSheetsContentPaddedShortOfTheWindowsFootIsPaddedTheRestOfTheWay() {
        FullScreenBars.idForTests(SheetsOnScreen.HOLDER, SHEET_HOLDER);
        FullScreenBars.idForTests(SheetsOnScreen.CONTENT, SHEET_CONTENT);
        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        int top = windowTop(root);
        int shown = H / 2;
        int below = H - top - shown;
        FrameLayout holder = new FrameLayout(activity);
        holder.setId(SHEET_HOLDER);
        root.addView(holder, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout sheet = new FrameLayout(activity);
        sheet.setTranslationY(below);
        holder.addView(sheet, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout content = new FrameLayout(activity);
        content.setId(SHEET_CONTENT);
        sheet.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout comments = new LinearLayout(activity);
        comments.setOrientation(LinearLayout.VERTICAL);
        comments.addView(new View(activity), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        View box = new View(activity);
        comments.addView(box, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 30));
        content.addView(comments, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // Instagram's padding 40 pixels short of the part below the foot.
        comments.setPadding(0, 0, 0, below - 40);
        relayout();
        assertEquals("as tall as its holder", content.getHeight(), comments.getHeight());
        assertEquals("the box starts out under the window's foot", H + 40, windowTop(box) + box.getHeight());

        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        assertEquals(below, comments.getPaddingBottom());
        assertEquals(1, session.sheetsLifted());
        relayout();
        assertEquals("the comment box ends at the window's foot", H, windowTop(box) + box.getHeight());
        session.evaluate();
        assertEquals("padded once, not again at each look", below, comments.getPaddingBottom());

        // Padding Instagram sets that equals HushGram's can't be told apart from it, and shows the same.
        comments.setPadding(0, 0, 0, below + 20);
        relayout();
        session.evaluate();
        assertEquals("Instagram's own padding, past the foot this time, is left as it is", below + 20, comments.getPaddingBottom());
        assertEquals(0, session.sheetsLifted());

        comments.setPadding(0, 0, 0, below - 40);
        relayout();
        session.evaluate();
        assertEquals(below, comments.getPaddingBottom());
        Settings.FULL_SCREEN_REELS.save(false);
        session.evaluate();
        assertFalse(session.isHidden());
        assertEquals("the bars back, the content has Instagram's padding back", below - 40, comments.getPaddingBottom());
        assertEquals(0, session.sheetsLifted());
    }

    /**
     * A sheet's content as tall as its holder with no padding of its own, or far past the foot while it
     * slides, is left as Instagram has it (#626).
     */
    @Test public void aSheetsContentNotSizedToWhatShowsIsLeftAlone() {
        FullScreenBars.idForTests(SheetsOnScreen.HOLDER, SHEET_HOLDER);
        FullScreenBars.idForTests(SheetsOnScreen.CONTENT, SHEET_CONTENT);
        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        FrameLayout holder = new FrameLayout(activity);
        holder.setId(SHEET_HOLDER);
        root.addView(holder, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout content = new FrameLayout(activity);
        content.setId(SHEET_CONTENT);
        content.setTranslationY(20);
        holder.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View full = new View(activity);
        content.addView(full, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View sliding = new View(activity);
        // Still a whole window below where it comes to rest.
        sliding.setTranslationY(H);
        content.addView(sliding, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, H / 2));
        relayout();
        assertTrue("both run past the window's foot", windowTop(full) + full.getHeight() > H && windowTop(sliding) + sliding.getHeight() > H);

        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        assertEquals(0, full.getPaddingBottom());
        assertEquals(0, sliding.getPaddingBottom());
        assertEquals(0, session.sheetsLifted());
    }

    /**
     * #1281: with the navigation bar still at the window's foot, as when Full screen hides only the status bar or
     * See-through status bar runs Home up behind the clock, Instagram kept the comments sheet's content a status
     * bar's height past what shows, and the comment box sat under the navigation bar. The content is padded up to
     * the bar's top, not the window's foot, and gets its own padding back once neither switch changes the bars.
     */
    @Test public void aSheetsContentEndsAboveANavigationBarThatStillShows() {
        FullScreenBars.idForTests(SheetsOnScreen.HOLDER, SHEET_HOLDER);
        FullScreenBars.idForTests(SheetsOnScreen.CONTENT, SHEET_CONTENT);
        int nav = 63;
        assertEquals("what shows ends above the bar", H - nav, SheetsOnScreen.foot(H, nav));
        assertEquals("or at the foot with none", H, SheetsOnScreen.foot(H, 0));
        FullScreenBars.navBarForTests(nav);
        Settings.FULL_SCREEN_REELS.save(true);
        Settings.FULL_SCREEN_HIDES.save(HiddenBars.STATUS_BAR);
        showViewer(W, H);
        int top = windowTop(root);
        int shown = H / 2;
        FrameLayout holder = new FrameLayout(activity);
        holder.setId(SHEET_HOLDER);
        root.addView(holder, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout sheet = new FrameLayout(activity);
        sheet.setTranslationY(H - top - shown);
        holder.addView(sheet, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout content = new FrameLayout(activity);
        content.setId(SHEET_CONTENT);
        sheet.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout comments = new LinearLayout(activity);
        comments.setOrientation(LinearLayout.VERTICAL);
        comments.addView(new View(activity), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        View box = new View(activity);
        comments.addView(box, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 30));
        // Sized for no status bar: a status bar's height, 40 pixels, past the navigation bar's top.
        content.addView(comments, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, shown - nav + 40));
        relayout();
        assertEquals("the box starts out under the navigation bar", H - nav + 40, windowTop(box) + box.getHeight());

        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        assertEquals(40, comments.getPaddingBottom());
        relayout();
        assertEquals("the comment box ends at the navigation bar's top", H - nav, windowTop(box) + box.getHeight());

        Settings.FULL_SCREEN_REELS.save(false);
        session.evaluate();
        assertFalse(session.isHidden());
        assertEquals("nothing changes the bars, so the content has its own padding", 0, comments.getPaddingBottom());
        assertEquals(0, session.sheetsLifted());

        // See-through status bar hides nothing, but tells Instagram the status bar has no height all the same.
        root.removeView(viewer);
        homeTopBar(200);
        Settings.SEE_THROUGH_STATUS_BAR.save(true);
        session.evaluate();
        assertTrue(session.runsBehindNow());
        assertFalse(session.isHidden());
        assertEquals(40, comments.getPaddingBottom());
        assertEquals(1, session.sheetsLifted());

        Settings.SEE_THROUGH_STATUS_BAR.save(false);
        session.evaluate();
        assertFalse(session.runsBehindNow());
        assertEquals(0, comments.getPaddingBottom());
        assertEquals(0, session.sheetsLifted());
    }

    /** Gives [view] a new height the way Instagram does, asking for a layout. */
    private static void resize(View view, int height) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        params.height = height;
        view.setLayoutParams(params);
    }

    private static int windowTop(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return at[1];
    }

    /** With the status bar kept and only the navigation bar hidden, the top bar stays where Instagram puts it (#525). */
    @Test public void theTopBarStaysPutWhenOnlyTheNavigationBarHides() {
        FullScreenBars.idForTests(ReelsTopBar.BAR_ID, TOP_BAR);
        Settings.FULL_SCREEN_REELS.save(true);
        Settings.FULL_SCREEN_HIDES.save(HiddenBars.NAVIGATION_BAR);
        showViewer(W, H);
        ViewGroup top = new FrameLayout(activity);
        top.setId(TOP_BAR);
        ((ViewGroup) viewer).addView(top, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 20));
        relayout();
        FullScreenBars.cutoutForTests(ReelsBarCutout.layoutTop(top, activity.getWindow().getDecorView()) + 30);
        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        assertEquals(0, top.getPaddingTop());
        assertEquals(20, top.getLayoutParams().height);
    }

    /**
     * #1090: the Reels tab's viewer stays in the window, hidden, behind a reel opened from Saved,
     * which fills the window. That reel counts as Reels all the same.
     */
    @Test public void aViewerFillingTheWindowOverAHiddenOneIsReels() {
        FrameLayout tabPage = new FrameLayout(activity);
        View hidden = new FrameLayout(activity);
        hidden.setId(VIEWER);
        tabPage.addView(hidden, new FrameLayout.LayoutParams(W, H));
        tabPage.setVisibility(View.GONE);
        root.addView(tabPage, 0, new FrameLayout.LayoutParams(W, H));
        select(otherTab);
        showViewer(W, H);
        assertEquals(FullScreenBars.Screen.REELS, screen());
    }

    @Test public void aViewerFillingTheWindowHidesTheBarsAndLeavingItBringsThemBack() {
        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) assertTrue(barsGone());
        root.removeView(viewer);
        viewer = null;
        layout();
        session.evaluate();
        assertFalse(session.isHidden());
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) assertFalse(barsGone());
    }

    /**
     * #147: Instagram's insets listener keeps each bar's height while the bar is hidden, so the
     * screen kept an empty strip for it. While HushGram has the bars hidden the heights come back 0,
     * and once they show again, or with nothing hidden, they go through as they came.
     */
    @Test public void hiddenBarsLeaveNoSpaceBehind() {
        assertEquals(128, FullScreenBars.barHeight(128));
        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        assertEquals("the status bar's space stayed", 0, FullScreenBars.barHeight(128));
        assertEquals("the navigation bar's space stayed", 0, FullScreenBars.navBarHeight(63));
        assertEquals("an unset height changed", -1, FullScreenBars.barHeight(-1));
        assertEquals("an unset navigation bar height changed", -1, FullScreenBars.navBarHeight(-1));
        // #285: a floating glass pill keeps the hidden bar's room, the height offered or the last one.
        assertEquals(63, FullScreenBars.hiddenNavHeight(63));
        assertEquals("Instagram's 0 offered back", 63, FullScreenBars.hiddenNavHeight(0));
        assertEquals(0, FullScreenBars.hiddenNavHeight(-1));

        root.removeView(viewer);
        viewer = null;
        layout();
        session.evaluate();
        assertFalse(session.isHidden());
        assertEquals("the bars came back without their space", 128, FullScreenBars.barHeight(128));
        assertEquals(63, FullScreenBars.barHeight(63));
        assertEquals("without a glass pill the navigation bar's height goes through", 63, FullScreenBars.navBarHeight(63));
        assertEquals(63, GlassTabBar.navBarHeight(63));
        assertEquals("a bar that shows isn't kept room for", 0, FullScreenBars.hiddenNavHeight(63));
    }

    /**
     * #187: an opened chat's theme paints a strip as tall as the status bar across its top, by the
     * window's insets whether the bar shows or not, so with Full screen Messages a themed chat kept a
     * dark band where the hidden bar had been. With that switch on and the status bar among the bars it
     * hides the strip comes back 0, even before a chat's bar is gone; another screen's switch, the
     * navigation bar alone, a pause or settings not read yet keep it, and so does an unset height.
     */
    @Test public void aChatThemeKeepsNoStripWhereTheHiddenStatusBarWas() {
        assertEquals("nothing hidden", 84, chatThemeStrip(84));
        Settings.FULL_SCREEN_REELS.save(true);
        Settings.FULL_SCREEN_HOME.save(true);
        assertEquals("another screen's switch", 84, chatThemeStrip(84));

        Settings.FULL_SCREEN_MESSAGES.save(true);
        assertEquals("the strip stayed under the hidden status bar", 0, chatThemeStrip(84));
        assertEquals("an unset height changed", -1, chatThemeStrip(-1));
        assertEquals(0, chatThemeStrip(0));
        Settings.FULL_SCREEN_HIDES.save(HiddenBars.STATUS_BAR);
        assertEquals("the status bar alone hidden", 0, chatThemeStrip(84));
        Settings.FULL_SCREEN_HIDES.save(HiddenBars.NAVIGATION_BAR);
        assertEquals("the status bar shows", 84, chatThemeStrip(84));
        Settings.FULL_SCREEN_HIDES.save(HiddenBars.BOTH);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try {
            assertEquals("paused", 84, chatThemeStrip(84));
        } finally {
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
        }
        SettingsContextRule.withoutContext(() -> assertEquals("no settings", 84, chatThemeStrip(84)));
        assertEquals("back on", 0, chatThemeStrip(84));
    }

    /** FullScreenBars.chatThemeStrip by name, so this class still builds against code without it. */
    private static int chatThemeStrip(int height) {
        return ReflectionHelpers.callStaticMethod(FullScreenBars.class, "chatThemeStrip",
                ReflectionHelpers.ClassParameter.from(int.class, height));
    }

    /**
     * #209: the keyboard brings the navigation bar back, and Instagram lifts a comment box above it
     * by the keyboard's height less that bar's, so the 0 kept the box behind the keys. While the
     * keyboard shows the height goes through, and once it closes the hidden bars take it again.
     */
    @Test public void theKeyboardGetsTheNavigationBarsHeight() {
        boolean[] up = {false};
        FullScreenBars.keyboardForTests(() -> up[0]);
        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        assertTrue(watch().isHidden());
        assertEquals(0, FullScreenBars.navBarHeight(63));

        up[0] = true;
        assertEquals("the comment box sat behind the keyboard", 63, FullScreenBars.navBarHeight(63));
        assertEquals("the status bar stays hidden", 0, FullScreenBars.barHeight(128));
        assertEquals("an unset height changed", -1, FullScreenBars.navBarHeight(-1));
        assertArrayEquals("a height that went through isn't owed", new int[] {128, 0}, FullScreenBars.heightsToGiveBack());

        up[0] = false;
        assertEquals("the keyboard closed and the strip came back", 0, FullScreenBars.navBarHeight(63));
    }

    /**
     * #1155: Instagram's older keyboard watcher works the keyboard out from the bars it sees, so it took a hidden
     * bar for a keyboard, and a reel opened from a chat stayed dimmed under its reply bar's shade. With a bar
     * hidden and no keyboard showing, a height up to a seventh of the screen is told as 0. A keyboard's own
     * height, any height while one shows, and every height with the bars showing go through.
     */
    @Test public void aHiddenBarDoesntReadAsTheKeyboard() {
        int screen = Resources.getSystem().getDisplayMetrics().heightPixels;
        int bar = screen / 7;
        boolean[] up = {false};
        FullScreenBars.keyboardForTests(() -> up[0]);
        HookStatus.clear();
        assertEquals("the bars show", bar, FullScreenBars.keyboardHeight(bar));

        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        assertTrue(watch().isHidden());
        assertEquals("a hidden bar read as the keyboard", 0, FullScreenBars.keyboardHeight(bar));
        assertEquals("a keyboard's own height", screen / 3, FullScreenBars.keyboardHeight(screen / 3));
        assertEquals("no keyboard stays none", 0, FullScreenBars.keyboardHeight(0));
        assertEquals("a height below 0 changed", -1, FullScreenBars.keyboardHeight(-1));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(FullScreenBars.COUNT_NO_PHANTOM_KEYBOARD + " 1"));

        up[0] = true;
        assertEquals("a keyboard that shows keeps its height", bar, FullScreenBars.keyboardHeight(bar));
        HookStatus.clear();
    }

    /**
     * #288: in a chat that opened with the bars hidden, Instagram offers back the 0 it kept as the
     * keyboard comes up, or isn't asked at all, so its message box sat a navigation bar's height
     * behind the keys. The height last offered goes through for a 0 offer while the keyboard shows,
     * and a keyboard seen at a frame gives it back to the kept screens itself. When the keyboard goes,
     * the hidden bar takes it again.
     */
    @Test public void theKeyboardInAChatOpenedHiddenGetsTheHeightBack() {
        List<String> told = new ArrayList<>();
        FullScreenBars.resetHeightsForTests((listener, status, nav) -> told.add(listener + " " + status + " " + nav));
        FullScreenBars.registeredForTests(true);
        boolean[] up = {false};
        FullScreenBars.keyboardForTests(() -> up[0]);
        try {
            Settings.FULL_SCREEN_REELS.save(true);
            showViewer(W, H);
            FullScreenBars.Session session = watch();
            assertTrue(session.isHidden());
            FullScreenBars.nowResumed(activity);
            FullScreenBars.heightsAsked(activity, "chat");
            heights(128, 63);
            assertEquals(Collections.singletonList("chat 0 0"), told);

            up[0] = true;
            session.watchKeyboard();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("a frame with the keyboard up gives the height back", "chat 0 63", told.get(told.size() - 1));
            up[0] = false;
            session.watchKeyboard();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("the keyboard went and the hidden bar took it again", "chat 0 0", told.get(told.size() - 1));
            assertArrayEquals(new int[] {128, 63}, FullScreenBars.heightsToGiveBack());
            heights(128, 63);

            up[0] = true;
            assertEquals(0, FullScreenBars.barHeight(0));
            assertEquals("a 0 offered back with the keyboard up", 63, FullScreenBars.navBarHeight(0));
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("chat 0 63", told.get(told.size() - 1));
            up[0] = false;
            assertEquals(0, FullScreenBars.navBarHeight(63));
            assertEquals("still hidden, a 0 stays 0", 0, FullScreenBars.navBarHeight(0));
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /**
     * #1081: with nothing hidden and no pill, a 0 Instagram offers with the keyboard up is its own (some
     * keyboards on a Samsung) and goes through. The height offered before stood in for it and left the
     * Activity tab's reply box under the keys.
     */
    @Test public void aZeroInstagramOffersWithTheKeyboardUpIsItsOwn() {
        boolean[] up = {false};
        FullScreenBars.keyboardForTests(() -> up[0]);
        assertEquals(63, FullScreenBars.navBarHeight(63));
        up[0] = true;
        assertEquals("Instagram's own 0 changed", 0, FullScreenBars.navBarHeight(0));
        assertEquals(63, FullScreenBars.navBarHeight(63));
        up[0] = false;
        assertEquals(0, FullScreenBars.navBarHeight(0));
    }

    /**
     * #1121: Android 9 and 10 have no keyboard in their insets, so the keyboard was never seen there and the 0 kept for a
     * hidden bar or a floating pill left a message box behind the keys. The window's bottom inset holds the keyboard
     * over the navigation bar's stable one: a gap that big is a keyboard, a bar's height or a sliver isn't.
     */
    @Test public void aKeyboardIsSeenOnAndroid9And10ByTheWindowsBottomInset() {
        assertTrue("a keyboard over a gesture bar", FullScreenBars.keyboardBelow(980 + 63, 63, 2400));
        assertTrue("a keyboard over three buttons", FullScreenBars.keyboardBelow(900 + 144, 144, 2400));
        assertFalse("the bar alone", FullScreenBars.keyboardBelow(144, 144, 2400));
        assertFalse("a bar's height more", FullScreenBars.keyboardBelow(144 + 144, 144, 2400));
        assertFalse("no window yet", FullScreenBars.keyboardBelow(980, 63, 0));
    }

    /**
     * #196: a chat opens in an activity of its own and reads the bar heights Instagram kept before
     * that window's insets reach the listener, so each height answered 0 is owed back as the activity
     * pauses, at the height Instagram last offered for it, and only once.
     */
    @Test public void aPauseGivesBackTheHeightsAnsweredZero() {
        assertEquals(128, FullScreenBars.barHeight(128));
        assertEquals(63, FullScreenBars.navBarHeight(63));
        assertArrayEquals("nothing was answered 0", new int[] {0, 0}, FullScreenBars.heightsToGiveBack());

        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        assertEquals(0, FullScreenBars.barHeight(128));
        assertEquals(0, FullScreenBars.navBarHeight(63));
        // While the bars are hidden Instagram offers what it kept, the 0 it was given.
        assertEquals(0, FullScreenBars.barHeight(0));
        assertEquals(0, FullScreenBars.navBarHeight(0));
        assertArrayEquals("the heights Instagram last offered", new int[] {128, 63}, FullScreenBars.heightsToGiveBack());
        assertArrayEquals("owed once", new int[] {0, 0}, FullScreenBars.heightsToGiveBack());

        assertEquals(0, FullScreenBars.navBarHeight(63));
        FullScreenBars.giveBackBarHeights();
        assertArrayEquals("the pause paid it", new int[] {0, 0}, FullScreenBars.heightsToGiveBack());

        assertEquals(0, FullScreenBars.navBarHeight(63));
        FullScreenBars.release(activity);
        assertEquals("the bars came back", 63, FullScreenBars.navBarHeight(63));
        assertArrayEquals("a height that went through isn't owed", new int[] {0, 0}, FullScreenBars.heightsToGiveBack());
    }

    /** #196: coming back under a floating pill, Instagram's copy goes back to 0 once, and is owed back again. */
    @Test public void aPillComingBackTakesTheNavigationBarsHeightOnce() {
        FullScreenBars.takeNavBarHeight();
        assertArrayEquals("nothing offered yet, nothing taken", new int[] {0, 0}, FullScreenBars.heightsToGiveBack());
        assertEquals(63, FullScreenBars.navBarHeight(63));
        FullScreenBars.takeNavBarHeight();
        FullScreenBars.takeNavBarHeight();
        assertArrayEquals("taken, so owed back once", new int[] {0, 63}, FullScreenBars.heightsToGiveBack());
        assertArrayEquals(new int[] {0, 0}, FullScreenBars.heightsToGiveBack());
    }

    /**
     * #200: on a cold start into Reels the viewer's bar heights listener heard the bars' heights
     * before Full screen Reels hid them, and Instagram let it go, so the strips stayed. While a switch
     * is on, an activity's listeners are kept and told each new pair once Instagram's pass is over.
     */
    @Test public void keptListenersHearTheHeightsTheHideBrings() {
        List<String> told = new ArrayList<>();
        FullScreenBars.resetHeightsForTests((listener, status, nav) -> told.add(listener + " " + status + " " + nav));
        FullScreenBars.registeredForTests(true);
        try {
            Object reels = "reels";
            FullScreenBars.heightsAsked(activity, reels);
            assertTrue("both switches off, nothing kept", FullScreenBars.askersForTests(activity).isEmpty());

            Settings.FULL_SCREEN_REELS.save(true);
            FullScreenBars.nowResumed(activity);
            FullScreenBars.heightsAsked(activity, reels);
            FullScreenBars.heightsAsked(activity, reels);
            assertEquals("kept once", 1, FullScreenBars.askersForTests(activity).size());

            heights(128, 63);
            assertEquals(Collections.singletonList("reels 128 63"), told);
            heights(128, 63);
            assertEquals("the same pair isn't told again", 1, told.size());

            showViewer(W, H);
            assertTrue(watch().isHidden());
            heights(128, 63);
            assertEquals("the hide's pair", "reels 0 0", told.get(1));

            FullScreenBars.heightsDropped(activity, reels);
            assertTrue("dropped by Instagram", FullScreenBars.askersForTests(activity).isEmpty());
            FullScreenBars.release(activity);
            heights(128, 63);
            assertEquals("a dropped listener isn't told", 2, told.size());
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /**
     * #200: back on Reels from another window, Instagram's copy holds the heights the pause gave back
     * and its listener keeps them while the bars are hidden, so the hide takes both to 0 itself and the
     * kept listeners hear it.
     */
    @Test public void comingBackToReelsTakesTheHeightsThePauseGaveBack() {
        List<String> told = new ArrayList<>();
        FullScreenBars.resetHeightsForTests((listener, status, nav) -> told.add(listener + " " + status + " " + nav));
        FullScreenBars.registeredForTests(true);
        try {
            Settings.FULL_SCREEN_REELS.save(true);
            FullScreenBars.nowResumed(activity);
            FullScreenBars.heightsAsked(activity, "reels");
            heights(75, 135);
            showViewer(W, H);
            FullScreenBars.Session session = watch();
            assertTrue(session.isHidden());
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(Arrays.asList("reels 75 135", "reels 0 0"), told);

            FullScreenBars.giveBackBarHeights();
            session.show();
            assertFalse(session.isHidden());
            session.evaluate();
            assertTrue(session.isHidden());
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("the hide took them again", Arrays.asList("reels 75 135", "reels 0 0", "reels 0 0"), told);
            assertArrayEquals("and owes them back", new int[] {75, 135}, FullScreenBars.heightsToGiveBack());
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /**
     * #385: a reel opened from its author's profile plays in the profile's window, and Back leaves it
     * for the profile in that same window. The hide wrote 0 into Instagram's copy and no pass of its
     * listener came after the show, so the profile kept no room for the status bar and its name sat
     * under the clock. The show writes back the heights Instagram last offered, and the kept listeners
     * hear them without waiting for a pass.
     */
    @Test public void leavingAReelInItsOwnWindowGivesTheHeightsBack() {
        List<String> told = new ArrayList<>();
        FullScreenBars.resetHeightsForTests((listener, status, nav) -> told.add(listener + " " + status + " " + nav));
        FullScreenBars.registeredForTests(true);
        try {
            Settings.FULL_SCREEN_REELS.save(true);
            FullScreenBars.nowResumed(activity);
            FullScreenBars.heightsAsked(activity, "profile");
            heights(75, 135);
            showViewer(W, H);
            FullScreenBars.Session session = watch();
            assertTrue(session.isHidden());
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(Arrays.asList("profile 75 135", "profile 0 0"), told);

            root.removeView(viewer);
            layout();
            session.evaluate();
            assertFalse(session.isHidden());
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("told with no pass of Instagram's", Arrays.asList("profile 75 135", "profile 0 0", "profile 75 135"), told);
            assertArrayEquals("nothing is owed back", new int[] {0, 0}, FullScreenBars.heightsToGiveBack());
            heights(75, 135);
            assertEquals("the pass after it tells nothing new", 3, told.size());
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /**
     * A window left with no navigation bar at its foot, like the top half of a split screen, gets no
     * height for one: the height Instagram offered before doesn't stand in for its 0 with the keyboard
     * up, and the bars coming back give only the status bar's height back.
     */
    @Test public void aWindowWithNoNavigationBarGetsNoHeightForOne() {
        List<String> told = new ArrayList<>();
        FullScreenBars.resetHeightsForTests((listener, status, nav) -> told.add(listener + " " + status + " " + nav));
        FullScreenBars.registeredForTests(true);
        boolean[] up = {false};
        FullScreenBars.keyboardForTests(() -> up[0]);
        try {
            Settings.FULL_SCREEN_REELS.save(true);
            FullScreenBars.nowResumed(activity);
            FullScreenBars.heightsAsked(activity, "profile");
            heights(75, 135);
            showViewer(W, H);
            FullScreenBars.Session session = watch();
            assertTrue(session.isHidden());
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(Arrays.asList("profile 75 135", "profile 0 0"), told);

            FullScreenBars.navBarForTests(0);
            up[0] = true;
            assertEquals(0, FullScreenBars.barHeight(0));
            assertEquals("nothing stands in for the 0 with the keyboard up", 0, FullScreenBars.navBarHeight(0));
            session.watchKeyboard();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("the keyboard gives no height back", 2, told.size());
            up[0] = false;

            root.removeView(viewer);
            layout();
            session.evaluate();
            assertFalse(session.isHidden());
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("only the status bar's height comes back", "profile 75 0", told.get(told.size() - 1));
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /**
     * #196: a window that reports no navigation bar, as a Samsung with its gesture hint hidden does while
     * Instagram keeps its guessed height, still gets back the height Instagram offered as it pauses.
     */
    @Test public void aWindowReportingNoNavigationBarIsStillOwedItsHeight() {
        List<String> told = new ArrayList<>();
        FullScreenBars.resetHeightsForTests((listener, status, nav) -> told.add(listener + " " + status + " " + nav));
        FullScreenBars.registeredForTests(true);
        try {
            Settings.FULL_SCREEN_REELS.save(true);
            FullScreenBars.nowResumed(activity);
            FullScreenBars.heightsAsked(activity, "reels");
            heights(75, 135);
            showViewer(W, H);
            assertTrue(watch().isHidden());
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(Arrays.asList("reels 75 135", "reels 0 0"), told);

            FullScreenBars.navBarForTests(0);
            assertArrayEquals("both heights Instagram offered", new int[] {75, 135}, FullScreenBars.heightsToGiveBack());
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /**
     * #633: where the phone reports no bar, a reel's seek bar keeps clear of the hidden bar's height, also
     * with "Remove the empty space at the bottom" left out, so Instagram's guess is 0.
     */
    @Test public void aWindowReportingNoNavigationBarKeepsRoomForAHiddenOne() {
        try {
            ReflectionHelpers.callStaticMethod(app.hushgram.extension.instagram.misc.BottomSpace.class, "forgetGuess");
            Settings.FULL_SCREEN_REELS.save(true);
            showViewer(W, H);
            assertTrue(watch().isHidden());
            assertEquals(0, FullScreenBars.navBarHeight(63));
            assertEquals("a window that can't say keeps the hidden bar's room", 63, FullScreenBars.unreportedNavHeight());

            FullScreenBars.navBarForTests(0);
            assertEquals("one that reports no bar keeps it too", 63, FullScreenBars.unreportedNavHeight());
        } finally {
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /**
     * A window whose foot sits above the screen's foot, as the top half of a split screen or a pop-up window does,
     * has no navigation bar under it, so a reel's seek bar keeps no room for one it doesn't report, with "Remove the
     * empty space at the bottom" left out and with Instagram's guess kept under it. A window down to the screen's
     * foot keeps the #633 room, and one that can't be read is taken to reach it.
     */
    @Test public void onlyAWindowDownToTheScreensFootKeepsRoomForABarItDoesntReport() {
        try {
            ReflectionHelpers.callStaticMethod(app.hushgram.extension.instagram.misc.BottomSpace.class, "forgetGuess");
            Settings.FULL_SCREEN_REELS.save(true);
            showViewer(W, H);
            assertTrue(watch().isHidden());
            assertEquals(0, FullScreenBars.navBarHeight(63));
            FullScreenBars.navBarForTests(0);
            assertEquals("the hidden bar's room", 63, FullScreenBars.unreportedNavHeight());
            assertEquals("the top half of a split screen", 0, FullScreenBars.unreportedNavHeight(1150, 2340));
            assertEquals("a window down to the screen's foot", 63, FullScreenBars.unreportedNavHeight(2340, 2340));
            assertEquals("a foot that can't be read", 63, FullScreenBars.unreportedNavHeight(0, 2340));
            assertEquals("a screen that can't be read", 63, FullScreenBars.unreportedNavHeight(1150, 0));
            assertEquals("a view in no window", 63, FullScreenBars.unreportedNavHeight(new View(activity)));

            // Instagram's own guess, which "Remove the empty space at the bottom" leaves out of its layout (#633).
            app.hushgram.extension.instagram.misc.BottomSpace.navigationBarHeight(135);
            assertEquals(135, FullScreenBars.unreportedNavHeight(2340, 2340));
            assertEquals(0, FullScreenBars.unreportedNavHeight(1150, 2340));
        } finally {
            ReflectionHelpers.callStaticMethod(app.hushgram.extension.instagram.misc.BottomSpace.class, "forgetGuess");
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /**
     * A window just made isn't attached as it first resumes, and GlassTabBar names it in front before
     * this class hears the resume. The window it opened over answers for its bar: over one with no bar at
     * its foot, the height Instagram offered before doesn't stand in for a 0 with the keyboard up.
     */
    @Test public void aWindowNotYetAttachedTakesTheBarOfTheOneItOpenedOver() {
        FullScreenBars.registeredForTests(true);
        boolean[] up = {false};
        FullScreenBars.keyboardForTests(() -> up[0]);
        ActivityController<Activity> made = Robolectric.buildActivity(Activity.class).create();
        try {
            Settings.FULL_SCREEN_REELS.save(true);
            FullScreenBars.nowResumed(activity);
            FullScreenBars.heightsAsked(activity, "reels");
            heights(75, 135);
            showViewer(W, H);
            assertTrue(watch().isHidden());

            FullScreenBars.windowsOwnNavBarForTests();
            android.view.WindowInsets insets = activity.getWindow().getDecorView().getRootWindowInsets();
            assertNotNull("the window left is attached", insets);
            int bottom = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? insets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars()).bottom
                    : insets.getStableInsetBottom();
            assertEquals("the test window has no bar at its foot", 0, bottom);
            assertNull("the new one isn't attached yet", made.get().getWindow().getDecorView().getRootWindowInsets());
            ReflectionHelpers.callStaticMethod(GlassTabBar.class, "nowInFront",
                    ReflectionHelpers.ClassParameter.from(Activity.class, made.get()));
            up[0] = true;
            assertEquals("the window it opened over has no bar", 0, FullScreenBars.navBarHeight(0));
        } finally {
            made.destroy();
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /**
     * #203: with Full screen Home on, the first tab opened from Home (Messages, Profile) was built
     * while Home had the bars hidden, so it heard 0 and drew under the status bar until the next
     * switch. Its kept listener hears the real heights once the bars come back.
     */
    @Test public void aTabBuiltUnderHomesHiddenBarsHearsTheHeightsWhenTheyComeBack() {
        List<String> told = new ArrayList<>();
        FullScreenBars.resetHeightsForTests((listener, status, nav) -> told.add(listener + " " + status + " " + nav));
        FullScreenBars.registeredForTests(true);
        try {
            Settings.FULL_SCREEN_HOME.save(true);
            FullScreenBars.nowResumed(activity);
            heights(75, 135);
            select(homeTab);
            FullScreenBars.Session session = watch();
            assertTrue(session.isHidden());
            heights(75, 135);
            FullScreenBars.heightsAsked(activity, "messages");

            select(otherTab);
            session.evaluate();
            assertFalse(session.isHidden());
            heights(75, 135);
            assertEquals("the new tab hears the bars' heights", "messages 75 135", told.get(told.size() - 1));
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /**
     * #209: with only Glass tab bar on and its pill floating, a reel's comments or a chat built while
     * the pill had the navigation bar's height at 0 heard 0 and put its text box under the navigation
     * bar. Its listener is kept and hears the real height when the insets go round again. A pill that
     * doesn't float changes no height, so nothing is kept for it.
     */
    @Test public void aFloatingGlassPillKeepsListenersSoAScreenOverItHearsTheRealHeight() {
        List<String> told = new ArrayList<>();
        FullScreenBars.resetHeightsForTests((listener, status, nav) -> told.add(listener + " " + status + " " + nav));
        FullScreenBars.registeredForTests(true);
        try {
            Settings.GLASS_TAB_BAR.save(true);
            Settings.GLASS_TAB_BAR_FLOAT.save(false);
            FullScreenBars.nowResumed(activity);
            FullScreenBars.heightsAsked(activity, "comments");
            assertTrue("a pill that doesn't float, nothing kept", FullScreenBars.askersForTests(activity).isEmpty());

            Settings.GLASS_TAB_BAR_FLOAT.save(true);
            FullScreenBars.heightsAsked(activity, "comments");
            assertEquals("kept for the floating pill", 1, FullScreenBars.askersForTests(activity).size());
            heights(75, 135);
            assertEquals(Collections.singletonList("comments 75 135"), told);

            Settings.GLASS_TAB_BAR.save(false);
            heights(75, 0);
            assertEquals("Glass tab bar off, nobody is told", 1, told.size());
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /**
     * A chat hides the tab bar, and with a floating pill its keyboard changes the navigation bar's
     * height. The main activity's own listener is kept, and being told the new pair lays the bar out
     * and shows it: that show is skipped, so the pill stays off the message box. A hide still goes
     * through, a listener that throws ends the tell all the same, and a show outside a tell goes through.
     */
    @Test public void aTellLeavesTheTabBarAChatHid() {
        List<String> asked = new ArrayList<>();
        FullScreenBars.resetHeightsForTests((listener, status, nav) -> {
            asked.add(listener + " show " + FullScreenBars.keepsTabBarThroughATell(View.VISIBLE));
            asked.add(listener + " hide " + FullScreenBars.keepsTabBarThroughATell(View.GONE));
            if ("broken".equals(listener)) throw new IllegalStateException("listener failed");
        });
        FullScreenBars.registeredForTests(true);
        try {
            Settings.GLASS_TAB_BAR.save(true);
            Settings.GLASS_TAB_BAR_FLOAT.save(true);
            FullScreenBars.nowResumed(activity);
            FullScreenBars.heightsAsked(activity, "main activity");
            FullScreenBars.heightsAsked(activity, "broken");
            heights(75, 135);
            assertEquals(Arrays.asList("main activity show true", "main activity hide false", "broken show true", "broken hide false"), asked);
            assertFalse("a show outside a tell goes through", FullScreenBars.keepsTabBarThroughATell(View.VISIBLE));
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /** An activity keeps its newest listeners only, so a screen built again and again doesn't pile them up. */
    @Test public void anActivityKeepsItsNewestListeners() {
        FullScreenBars.registeredForTests(true);
        try {
            Settings.FULL_SCREEN_REELS.save(true);
            for (int i = 0; i <= FullScreenBars.ASKERS_KEPT; i++) FullScreenBars.heightsAsked(activity, "screen " + i);
            List<Object> kept = FullScreenBars.askersForTests(activity);
            assertEquals(FullScreenBars.ASKERS_KEPT, kept.size());
            assertFalse("the oldest went", kept.contains("screen 0"));
            assertEquals("screen " + FullScreenBars.ASKERS_KEPT, kept.get(kept.size() - 1));
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /** One pass of Instagram's insets listener with these offered heights, then the main loop's next turn. */
    private static void heights(int status, int nav) {
        FullScreenBars.barHeight(status);
        FullScreenBars.navBarHeight(nav);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void aViewerOnlyPartlyOnScreenIsNotReels() {
        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H / 3);
        assertFalse(watch().isHidden());
        assertEquals(FullScreenBars.Screen.OTHER, screen());
    }

    @Test public void withoutAViewerTheSelectedReelsTabIsReels() {
        Settings.FULL_SCREEN_REELS.save(true);
        select(reelsTab);
        assertEquals(FullScreenBars.Screen.REELS, screen());
        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        select(otherTab);
        session.evaluate();
        assertFalse(session.isHidden());
    }

    @Test public void homeHidesTheBarsOnlyWithItsOwnSwitch() {
        select(homeTab);
        assertEquals(FullScreenBars.Screen.HOME, screen());
        FullScreenBars.Session session = watch();
        assertFalse(session.isHidden());
        Settings.FULL_SCREEN_REELS.save(true);
        session.evaluate();
        assertFalse("the Reels switch is not Home's", session.isHidden());
        Settings.FULL_SCREEN_HOME.save(true);
        session.evaluate();
        assertTrue(session.isHidden());
    }

    private View messagesView(int id, int width, int height) {
        View view = new FrameLayout(activity);
        view.setId(id);
        root.addView(view, new FrameLayout.LayoutParams(width, height));
        layout();
        return view;
    }

    /** #288: your messages and a chat hide the bars with their own switch, Home selected under them or not. */
    @Test public void messagesHideTheBarsOnlyWithTheirOwnSwitch() {
        select(homeTab);
        View inbox = messagesView(INBOX, W, H * 3 / 4);
        assertEquals("your messages over Home aren't Home", FullScreenBars.Screen.MESSAGES, screen());
        Settings.FULL_SCREEN_HOME.save(true);
        Settings.FULL_SCREEN_REELS.save(true);
        FullScreenBars.Session session = watch();
        assertFalse("Home's and Reels' switches aren't Messages'", session.isHidden());
        Settings.FULL_SCREEN_MESSAGES.save(true);
        session.evaluate();
        assertTrue(session.isHidden());
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) assertTrue(barsGone());

        root.removeView(inbox);
        layout();
        Settings.FULL_SCREEN_HOME.save(false);
        session.evaluate();
        assertFalse("back on Home with its switch off", session.isHidden());
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) assertFalse(barsGone());
    }

    /** #288: the keyboard takes about half the window and the chat still counts; a sliver of one doesn't. */
    @Test public void aChatCountsWithTheKeyboardUpButNotAsASliver() {
        View chat = messagesView(CHAT, W, H / 2);
        assertEquals(FullScreenBars.Screen.MESSAGES, screen());
        root.removeView(chat);
        messagesView(CHAT, W, H / 4);
        assertEquals(FullScreenBars.Screen.OTHER, screen());
    }

    /** #288: a list left behind out of sight doesn't hide the one showing, and one off to the side doesn't count. */
    @Test public void onlyAMessagesListOnScreenCounts() {
        FrameLayout gone = new FrameLayout(activity);
        gone.setVisibility(View.GONE);
        View left = new View(activity);
        left.setId(INBOX);
        gone.addView(left, new FrameLayout.LayoutParams(W, H));
        root.addView(gone, 0, new FrameLayout.LayoutParams(W, H));
        layout();
        assertEquals(FullScreenBars.Screen.OTHER, screen());

        FrameLayout.LayoutParams aside = new FrameLayout.LayoutParams(W, H);
        aside.leftMargin = W;
        View swipedAway = new View(activity);
        swipedAway.setId(INBOX);
        root.addView(swipedAway, aside);
        layout();
        assertEquals("swiped away to the side", FullScreenBars.Screen.OTHER, screen());

        messagesView(INBOX, W, H);
        assertEquals(FullScreenBars.Screen.MESSAGES, screen());
    }

    /** A screen headed by your messages' own top bar, with a Compose list below it and no list id. */
    private FrameLayout composeInbox(int height) {
        FrameLayout screen = new FrameLayout(activity);
        View top = new View(activity);
        top.setId(INBOX_BAR);
        screen.addView(top, new FrameLayout.LayoutParams(W, H / 12));
        root.addView(screen, new FrameLayout.LayoutParams(W, height));
        layout();
        return screen;
    }

    /** #187: 454's messages list is Compose, so its top bar names the screen; a sliver or a hidden one doesn't. */
    @Test public void theComposeMessagesListCountsByItsTopBar() {
        FrameLayout inbox = composeInbox(H);
        assertEquals(FullScreenBars.Screen.MESSAGES, screen());
        Settings.FULL_SCREEN_MESSAGES.save(true);
        assertTrue(watch().isHidden());

        inbox.setVisibility(View.GONE);
        layout();
        assertEquals("left behind out of sight", FullScreenBars.Screen.OTHER, screen());
        root.removeView(inbox);
        composeInbox(H / 4);
        assertEquals("a sliver of it", FullScreenBars.Screen.OTHER, screen());
    }

    /** #288: a reel opened from a chat is Reels, and the Messages switch leaves it alone. */
    @Test public void aReelOverAChatIsReels() {
        Settings.FULL_SCREEN_MESSAGES.save(true);
        messagesView(CHAT, W, H);
        showViewer(W, H);
        assertEquals(FullScreenBars.Screen.REELS, screen());
        assertFalse(watch().isHidden());
    }

    /**
     * #187: a story filling the window, Explore's tab and your profile's tab each hide the bars with
     * their own switch, and the other switches leave them. A story the pager keeps beside the one
     * showing doesn't count, the one showing does whichever of its name it is, and a story over a tab
     * is a story.
     */
    @Test public void storiesExploreAndYourProfileHideTheBarsWithTheirOwnSwitches() {
        View explore = tab(SEARCH_TAB);
        View profile = tab(PROFILE_TAB);
        layout();
        Settings.FULL_SCREEN_REELS.save(true);
        Settings.FULL_SCREEN_HOME.save(true);
        Settings.FULL_SCREEN_MESSAGES.save(true);

        select(explore);
        assertEquals(FullScreenBars.Screen.EXPLORE, screen());
        FullScreenBars.Session session = watch();
        assertFalse("the other switches aren't Explore's", session.isHidden());
        Settings.FULL_SCREEN_EXPLORE.save(true);
        session.evaluate();
        assertTrue(session.isHidden());

        explore.setSelected(false);
        select(profile);
        assertEquals(FullScreenBars.Screen.PROFILE, screen());
        session.evaluate();
        assertFalse("Explore's switch isn't your profile's", session.isHidden());
        Settings.FULL_SCREEN_PROFILE.save(true);
        session.evaluate();
        assertTrue(session.isHidden());

        FrameLayout pager = new FrameLayout(activity);
        View beside = new View(activity);
        beside.setId(STORY);
        FrameLayout.LayoutParams aside = new FrameLayout.LayoutParams(W, H);
        aside.leftMargin = W;
        pager.addView(beside, aside);
        root.addView(pager, new FrameLayout.LayoutParams(W, H));
        layout();
        assertEquals("a story beside the screen isn't showing", FullScreenBars.Screen.PROFILE, screen());
        View story = new View(activity);
        story.setId(STORY);
        pager.addView(story, new FrameLayout.LayoutParams(W, H));
        layout();
        assertEquals("the one showing counts, the second of its name", FullScreenBars.Screen.STORIES, screen());
        session.evaluate();
        assertFalse("the other switches aren't a story's", session.isHidden());
        Settings.FULL_SCREEN_STORIES.save(true);
        session.evaluate();
        assertTrue(session.isHidden());
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) assertTrue(barsGone());

        root.removeView(pager);
        layout();
        Settings.FULL_SCREEN_PROFILE.save(false);
        session.evaluate();
        assertFalse("back on your profile with its switch off", session.isHidden());
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) assertFalse(barsGone());
    }

    /** #187: a reel filling the window over Explore is Reels, so Explore's switch leaves it. */
    @Test public void aReelOverExploreIsReels() {
        View explore = tab(SEARCH_TAB);
        layout();
        select(explore);
        Settings.FULL_SCREEN_EXPLORE.save(true);
        showViewer(W, H);
        assertEquals(FullScreenBars.Screen.REELS, screen());
        assertFalse(watch().isHidden());
    }

    @Test public void homesSwitchDoesNotHideReels() {
        Settings.FULL_SCREEN_HOME.save(true);
        showViewer(W, H);
        assertFalse("Home's switch is not Reels'", watch().isHidden());
    }

    @Test public void aViewerOverTheHomeTabIsReelsNotHome() {
        select(homeTab);
        showViewer(W, H);
        assertEquals(FullScreenBars.Screen.REELS, screen());
    }

    @Test public void turningTheSwitchOffBringsTheBarsBack() {
        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        Settings.FULL_SCREEN_REELS.save(false);
        session.evaluate();
        assertFalse(session.isHidden());
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) assertFalse(barsGone());
    }

    @Test public void pausingTheActivityBringsTheBarsBackAndForgetsIt() {
        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        FullScreenBars.release(activity);
        assertFalse(session.isHidden());
        assertNull(FullScreenBars.sessionFor(activity));
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) assertFalse(barsGone());
    }

    @Test public void theWindowsOwnFlagsAreKeptAndPutBack() {
        View decor = activity.getWindow().getDecorView();
        int before = View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        decor.setSystemUiVisibility(before);
        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        FullScreenBars.Session session = watch();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            assertEquals(before | FullScreenBars.IMMERSIVE_FLAGS, decor.getSystemUiVisibility());
            // The window asking again, as it does when it gets focus back, must not save the hidden state.
            session.onWindowFocusChanged(true);
            FullScreenBars.release(activity);
            assertEquals(before, decor.getSystemUiVisibility());
        } else {
            session.onWindowFocusChanged(true);
            FullScreenBars.release(activity);
        }
        assertFalse(session.isHidden());
    }

    /**
     * A dialog over Reels that leads to a profile: focus comes back on a screen that doesn't want the
     * bars hidden, and the window still asks for them hidden, so they have to be put back right then.
     */
    @Test public void focusComingBackAwayFromReelsBringsTheBarsBack() {
        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        root.removeView(viewer);
        viewer = null;
        layout();
        session.onWindowFocusChanged(true);
        assertFalse(session.isHidden());
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) assertFalse(barsGone());
    }

    /** A flag Instagram sets while the bars are hidden (a light status bar on the next screen) stays. */
    @Test public void flagsSetWhileTheBarsAreHiddenStayWhenTheyComeBack() {
        View decor = activity.getWindow().getDecorView();
        decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            decor.setSystemUiVisibility(decor.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            FullScreenBars.release(activity);
            assertEquals(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR, decor.getSystemUiVisibility());
        }
    }

    /** Only the immersive flags HushGram added come off; one the window had already stays. */
    @Test public void onlyTheAddedImmersiveFlagsComeOff() {
        int before = View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        int now = before | FullScreenBars.IMMERSIVE_FLAGS | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        assertEquals(before | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR, FullScreenBars.withoutAdded(now, before));
        assertEquals(0, FullScreenBars.withoutAdded(FullScreenBars.IMMERSIVE_FLAGS, 0));
    }

    /**
     * Home, away, Home again before the insets caught up, away again: every show asks for all the bars
     * back. The S22 kept them hidden off Home when a show went by which bars the insets said were up.
     */
    @Config(sdk = 37)
    @Test public void everyShowAsksForAllTheBarsBack() throws Exception {
        int status = android.view.WindowInsets.Type.statusBars(), navigation = android.view.WindowInsets.Type.navigationBars();
        int caption = android.view.WindowInsets.Type.captionBar();
        assertEquals(status | navigation | caption, FullScreenBars.barsToShow() & (status | navigation | caption));
        Settings.FULL_SCREEN_HOME.save(true);
        select(homeTab);
        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        assertEquals("hidden on Home", 0, requestedVisible() & (status | navigation));
        for (int round = 1; round <= 2; round++) {
            select(otherTab);
            session.evaluate();
            assertFalse(session.isHidden());
            assertEquals("back off Home, round " + round, status | navigation, requestedVisible() & (status | navigation));
            select(homeTab);
            session.evaluate();
            assertTrue(session.isHidden());
            assertEquals("hidden on Home, round " + round, 0, requestedVisible() & (status | navigation));
        }
        FullScreenBars.release(activity);
        assertEquals("back after a pause", status | navigation, requestedVisible() & (status | navigation));
    }

    /**
     * #231: Bars to hide set to the status bar only hides that bar and keeps the navigation bar, with
     * its height going through, and the bar comes back when Reels is left.
     */
    @Test public void theStatusBarAloneHidesWhenItsChosen() throws Exception {
        Settings.FULL_SCREEN_HIDES.save(HiddenBars.STATUS_BAR);
        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        assertBarsShowing(false, true);
        assertEquals("the status bar's space stayed", 0, FullScreenBars.barHeight(128));
        assertEquals("the navigation bar lost its space", 63, FullScreenBars.navBarHeight(63));
        FullScreenBars.release(activity);
        assertBarsShowing(true, true);
    }

    /** #231: the navigation bar only is the mirror, and the status bar keeps its height. */
    @Test public void theNavigationBarAloneHidesWhenItsChosen() throws Exception {
        Settings.FULL_SCREEN_HIDES.save(HiddenBars.NAVIGATION_BAR);
        Settings.FULL_SCREEN_HOME.save(true);
        select(homeTab);
        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        assertBarsShowing(true, false);
        assertEquals("the status bar lost its space", 128, FullScreenBars.barHeight(128));
        assertEquals("the navigation bar's space stayed", 0, FullScreenBars.navBarHeight(63));
        FullScreenBars.release(activity);
        assertBarsShowing(true, true);
    }

    /**
     * #231: a choice changed while the bars are hidden takes over at the next look, and the bar the
     * earlier choice hid comes back, flags and all, before and after the window asks again.
     */
    @Test public void aChoiceChangedWhileHiddenTakesOverAtTheNextLook() throws Exception {
        View decor = activity.getWindow().getDecorView();
        decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        Settings.FULL_SCREEN_HIDES.save(HiddenBars.STATUS_BAR);
        Settings.FULL_SCREEN_REELS.save(true);
        showViewer(W, H);
        FullScreenBars.Session session = watch();
        assertBarsShowing(false, true);
        Settings.FULL_SCREEN_HIDES.save(HiddenBars.NAVIGATION_BAR);
        session.evaluate();
        assertTrue(session.isHidden());
        assertBarsShowing(true, false);
        assertEquals(128, FullScreenBars.barHeight(128));
        assertEquals(0, FullScreenBars.navBarHeight(63));
        session.onWindowFocusChanged(true);
        assertBarsShowing(true, false);
        FullScreenBars.release(activity);
        assertBarsShowing(true, true);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            assertEquals(View.SYSTEM_UI_FLAG_LAYOUT_STABLE, decor.getSystemUiVisibility());
        }
    }

    /** #231: the hide takes only the chosen bar's height, and only that one is owed back. */
    @Test public void theHideTakesOnlyTheChosenBarsHeight() {
        List<String> told = new ArrayList<>();
        FullScreenBars.resetHeightsForTests((listener, status, nav) -> told.add(listener + " " + status + " " + nav));
        FullScreenBars.registeredForTests(true);
        try {
            Settings.FULL_SCREEN_HIDES.save(HiddenBars.STATUS_BAR);
            Settings.FULL_SCREEN_REELS.save(true);
            FullScreenBars.nowResumed(activity);
            FullScreenBars.heightsAsked(activity, "reels");
            heights(75, 135);
            showViewer(W, H);
            assertTrue(watch().isHidden());
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(Arrays.asList("reels 75 135", "reels 0 135"), told);
            assertArrayEquals(new int[] {75, 0}, FullScreenBars.heightsToGiveBack());
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /**
     * #378: back from a reel's profile, the pause had given the navigation bar's height back and the
     * resume put the pill's 0 in again before the screens read it. The pass that keeps that 0 brings
     * the screens nothing new, so they aren't told it again: a tell there stopped the reel's video.
     */
    @Test public void theZeroTakenBackAsTheActivityResumesIsntToldAgain() {
        List<String> told = new ArrayList<>();
        FullScreenBars.resetHeightsForTests((listener, status, nav) -> told.add(listener + " " + status + " " + nav));
        FullScreenBars.registeredForTests(true);
        try {
            Settings.FULL_SCREEN_HIDES.save(HiddenBars.NAVIGATION_BAR);
            Settings.FULL_SCREEN_REELS.save(true);
            FullScreenBars.nowResumed(activity);
            FullScreenBars.heightsAsked(activity, "reels");
            heights(75, 135);
            showViewer(W, H);
            assertTrue(watch().isHidden());
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(Arrays.asList("reels 75 135", "reels 75 0"), told);

            FullScreenBars.giveBackBarHeights();
            FullScreenBars.takeNavBarHeight();
            heights(75, 135);
            assertEquals("the screens already have 75/0", 2, told.size());

            FullScreenBars.giveBackBarHeights();
            heights(75, 135);
            assertEquals("without the resume's 0 the pass's 0 is news", Arrays.asList("reels 75 135", "reels 75 0", "reels 75 0"), told);
        } finally {
            FullScreenBars.registeredForTests(false);
            FullScreenBars.resetHeightsForTests(null);
        }
    }

    /** Whether the window shows the status bar ([status]) and the navigation bar ([navigation]), as far as HushGram asked. */
    private void assertBarsShowing(boolean status, boolean navigation) throws Exception {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            int flags = activity.getWindow().getDecorView().getSystemUiVisibility();
            assertEquals("status bar showing", status, (flags & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0);
            assertEquals("navigation bar showing", navigation, (flags & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) == 0);
        } else {
            int visible = requestedVisible();
            assertEquals("status bar showing", status, (visible & android.view.WindowInsets.Type.statusBars()) != 0);
            assertEquals("navigation bar showing", navigation,
                    (visible & android.view.WindowInsets.Type.navigationBars()) != 0);
        }
    }

    /** The bar types the window asks to have showing (Android 13 and newer keep it on the controller). */
    private int requestedVisible() throws Exception {
        Object insetsController = activity.getWindow().getInsetsController();
        java.lang.reflect.Method method = insetsController.getClass().getMethod("getRequestedVisibleTypes");
        method.setAccessible(true);
        return (int) method.invoke(insetsController);
    }

    /**
     * Swiping Home over to the story camera moves Home's whole panel sideways, tab bar and all, with
     * Home still selected: that's the camera, and the bars come back. The glass bar sliding down on
     * scroll is still Home.
     */
    @Test public void homeSwipedSidewaysToTheCameraIsNotHome() {
        Settings.FULL_SCREEN_HOME.save(true);
        select(homeTab);
        FullScreenBars.Session session = watch();
        assertTrue(session.isHidden());
        bar.setTranslationY(H);
        session.evaluate();
        assertTrue("a tab bar slid down on scroll is still Home", session.isHidden());
        bar.setTranslationY(0);
        root.setTranslationX(W / 2f);
        assertEquals(FullScreenBars.Screen.OTHER, screen());
        session.evaluate();
        assertFalse(session.isHidden());
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) assertFalse(barsGone());
        root.setTranslationX(-W / 3f);
        assertEquals("partway through the swipe it's still Home", FullScreenBars.Screen.HOME, screen());
        session.evaluate();
        assertTrue(session.isHidden());
    }

    @Test public void aScreenWithNoTabBarAndNoViewerIsLeftAlone() {
        Settings.FULL_SCREEN_REELS.save(true);
        Settings.FULL_SCREEN_HOME.save(true);
        root.removeView(bar);
        layout();
        assertEquals(FullScreenBars.Screen.OTHER, screen());
        assertFalse(watch().isHidden());
    }
}
