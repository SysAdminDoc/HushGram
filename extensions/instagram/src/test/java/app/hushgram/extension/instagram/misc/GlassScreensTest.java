/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RenderNode;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import app.hushgram.extension.instagram.direct.GlassChat;
import app.hushgram.extension.instagram.feed.GlassTopBar;
import app.hushgram.extension.instagram.feed.HomeTopBar;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** The liquid glass on the screens round the tab bar (#912): each piece goes on with its switch and comes off again. */
@RunWith(RobolectricTestRunner.class)
public class GlassScreensTest {
    private static final int WIDE = 1080;
    private static final int TALL = 2000;
    private static final int HOME_BAR_ID = 0x7f0c0001;
    private static final int LEFT_ROW_ID = 0x7f0c0002;
    private static final int RIGHT_ROW_ID = 0x7f0c0003;
    private static final int TAB_BAR_ID = 0x7f0c0004;
    private static final int ACTION_BAR_ID = 0x7f0c0005;
    private static final int ACTIVITY_BAR_ID = 0x7f0c0006;
    private static final int ACTIVITY_PAGE_ID = 0x7f0c0007;
    private static final int INBOX_BAR_ID = 0x7f0c0008;
    private static final int EXPLORE_BAR_ID = 0x7f0c0009;
    private static final int PROFILE_BAR_ID = 0x7f0c000a;
    private static final int SEARCH_TAB_ID = 0x7f0c000b;
    private static final int FEED_TAB_ID = 0x7f0c000c;
    private static final int INBOX_FRAME_ID = 0x7f0c000d;
    private static final int INBOX_HOLDER_ID = 0x7f0c000e;
    private static final int PROFILE_TABS_ID = 0x7f0c000f;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    /** The switches, built per call: a static field of Settings would poison the sandbox if Settings failed to load. */
    private static BooleanSetting[] switches() {
        return new BooleanSetting[] {Settings.GLASS_HOME_BUTTONS, Settings.GLASS_STORY_EDGES,
                Settings.GLASS_REEL_EDGES, Settings.GLASS_SCREEN_EDGES, Settings.GLASS_SHEETS,
                Settings.GLASS_ACTIVITY_EDGES, Settings.GLASS_SCREEN_TOP_BARS, Settings.GLASS_MENUS};
    }

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private Activity activity;
    private FrameLayout root;

    @Before
    public void prepare() {
        resetAll();
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        root = new FrameLayout(activity);
        activity.setContentView(root);
        GlassTabBar.idForTests(GlassScreens.HOME_BAR, HOME_BAR_ID);
        GlassTabBar.idForTests(GlassScreens.HOME_ROWS[0], LEFT_ROW_ID);
        GlassTabBar.idForTests(GlassScreens.HOME_ROWS[1], RIGHT_ROW_ID);
        GlassTabBar.idForTests(GlassTabBar.TAB_BAR, TAB_BAR_ID);
        GlassTabBar.idForTests(GlassScreens.ACTION_BAR, ACTION_BAR_ID);
        GlassTabBar.idForTests(GlassScreens.ACTIVITY_BAR, ACTIVITY_BAR_ID);
        GlassTabBar.idForTests(GlassScreens.ACTIVITY_PAGE, ACTIVITY_PAGE_ID);
        GlassTabBar.idForTests(GlassScreens.INBOX_BAR, INBOX_BAR_ID);
        GlassTabBar.idForTests(GlassScreens.EXPLORE_BAR, EXPLORE_BAR_ID);
        GlassTabBar.idForTests(GlassScreens.PROFILE_BAR, PROFILE_BAR_ID);
    }

    @After
    public void restore() {
        BlurCheck.setForTests(null);
        GlassTabBar.idForTests(GlassScreens.HOME_BAR, null);
        GlassTabBar.idForTests(GlassScreens.HOME_ROWS[0], null);
        GlassTabBar.idForTests(GlassScreens.HOME_ROWS[1], null);
        GlassTabBar.idForTests(GlassTabBar.TAB_BAR, null);
        GlassTabBar.idForTests(GlassScreens.ACTION_BAR, null);
        GlassTabBar.idForTests(GlassScreens.ACTIVITY_BAR, null);
        GlassTabBar.idForTests(GlassScreens.ACTIVITY_PAGE, null);
        GlassTabBar.idForTests(GlassScreens.INBOX_BAR, null);
        GlassTabBar.idForTests(GlassScreens.EXPLORE_BAR, null);
        GlassTabBar.idForTests(GlassScreens.PROFILE_BAR, null);
        GlassTabBar.idForTests(GlassTabBar.SEARCH_TAB, null);
        GlassTabBar.idForTests(GlassScreens.FEED_TAB, null);
        GlassTabBar.idForTests(GlassScreens.INBOX_FRAME, null);
        GlassTabBar.idForTests(GlassScreens.INBOX_HOLDER, null);
        resetAll();
    }

    private static void resetAll() {
        for (BooleanSetting setting : switches()) setting.resetToDefault();
        Settings.SEE_THROUGH_HOME_TOP_BAR.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        GlassScreens.resetForTests();
        HookStatus.clear();
    }

    private void layout() {
        ShadowLooper.idleMainLooper();
        root.measure(View.MeasureSpec.makeMeasureSpec(WIDE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(TALL, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, WIDE, TALL);
    }

    private View decor() {
        return activity.getWindow().getDecorView();
    }

    @Test
    public void everyPieceStartsOffInTheGlassTabBarsPatch() {
        for (BooleanSetting setting : switches()) {
            assertEquals(setting.key, Boolean.FALSE, setting.defaultValue);
            assertFalse(setting.key + " is read each frame", setting.rebootApp);
            assertTrue(setting.key, PatchFamily.GLASS_TAB_BAR.switches.contains(setting));
        }
        assertFalse(GlassScreens.homeButtonsOn());
        assertFalse(GlassScreens.storyEdgesOn());
        assertFalse(GlassScreens.reelEdgesOn());
        assertFalse(GlassScreens.screenEdgesOn());
        assertFalse(GlassScreens.sheetsOn());
        assertFalse(GlassScreens.activityEdgesOn());
        assertFalse(GlassScreens.screenTopBarsOn());
        assertFalse(GlassMenu.wanted());
    }

    /**
     * Frosted edges on Activity (#966): with its own switch on, the screen under the tab bar gets the bands while
     * Activity's list shows, the top one starting under Activity's bar, counted once each time it goes there. They
     * come off with the switch, while paused, and once the list goes; Frosted edges on Home and Search alone leaves
     * Activity be. The window matches the laid-out size, so what's on screen counts as on screen.
     */
    @Test
    @Config(qualifiers = "w1080dp-h2000dp")
    public void activityGetsTheFrostedEdgesUnderItsOwnBarWithItsOwnSwitch() {
        FrameLayout parent = new FrameLayout(activity);
        FrameLayout screen = new FrameLayout(activity);
        View actionBar = new View(activity);
        actionBar.setId(ACTION_BAR_ID);
        View list = new View(activity);
        list.setId(ACTIVITY_PAGE_ID);
        screen.addView(actionBar, new FrameLayout.LayoutParams(MATCH, 140));
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(MATCH, MATCH);
        under.topMargin = 140;
        screen.addView(list, under);
        View tabBar = new View(activity);
        tabBar.setId(TAB_BAR_ID);
        FrameLayout.LayoutParams foot = new FrameLayout.LayoutParams(MATCH, 150);
        foot.gravity = android.view.Gravity.BOTTOM;
        parent.addView(screen, new FrameLayout.LayoutParams(MATCH, MATCH));
        parent.addView(tabBar, foot);
        root.addView(parent, new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();
        assertTrue("the list counts as on screen", GlassScreens.onScreen(list));

        GlassScreens.check(decor());
        assertNull("off", GlassScreens.bandsForTests());
        Settings.GLASS_SCREEN_EDGES.save(true);
        GlassScreens.check(decor());
        assertNull("Home and Search's switch leaves Activity be", GlassScreens.bandsForTests());
        Settings.GLASS_SCREEN_EDGES.save(false);

        Settings.GLASS_ACTIVITY_EDGES.save(true);
        GlassScreens.check(decor());
        GlassScreens.Bands bands = GlassScreens.bandsForTests();
        assertNotNull("on", bands);
        assertSame(screen, GlassScreens.bandsHostForTests());
        assertEquals("the top band starts under Activity's bar", 140, bands.topFrom);
        assertTrue(bands.topTo > bands.topFrom);
        assertEquals(screen.getHeight(), bands.bottomTo);
        assertTrue("the bottom band reaches over the tab bar", bands.bottomFrom < screen.getHeight() - 150);
        GlassScreens.check(decor());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(GlassScreens.COUNT_ACTIVITY_BAND + " 1"));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        GlassScreens.check(decor());
        assertNull("paused", GlassScreens.bandsForTests());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        GlassScreens.check(decor());
        assertNotNull("back after the pause", GlassScreens.bandsForTests());
        report = HookStatus.report().toString();
        assertTrue(report, report.contains(GlassScreens.COUNT_ACTIVITY_BAND + " 2"));

        list.setVisibility(View.GONE);
        GlassScreens.check(decor());
        assertNull("Activity's list gone", GlassScreens.bandsForTests());
        list.setVisibility(View.VISIBLE);
        layout();
        GlassScreens.check(decor());
        assertNotNull(GlassScreens.bandsForTests());
        Settings.GLASS_ACTIVITY_EDGES.save(false);
        GlassScreens.check(decor());
        assertNull("the switch off", GlassScreens.bandsForTests());
    }

    /**
     * #966 on 458: the heart opens Activity with the tab bar hidden, the list in the pager and Instagram's top bar laid
     * over it in the same parent, as a phone dump shows. With its switch on the pager gets the top band alone, starting
     * under that bar, counted once; there's no tab bar to frost round, so no band at the foot. It comes off once the
     * list goes and with the switch.
     */
    @Test
    @Config(qualifiers = "w1080dp-h2000dp")
    public void activityOpenedWithTheTabBarHiddenGetsTheTopBandUnderInstagramsBar() {
        FrameLayout parent = new FrameLayout(activity);
        FrameLayout pager = new FrameLayout(activity);
        View list = new View(activity);
        list.setId(ACTIVITY_PAGE_ID);
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(MATCH, MATCH);
        under.topMargin = 157;
        pager.addView(list, under);
        View tabBar = new View(activity);
        tabBar.setId(TAB_BAR_ID);
        tabBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams foot = new FrameLayout.LayoutParams(MATCH, 150);
        foot.gravity = android.view.Gravity.BOTTOM;
        View actionBar = new View(activity);
        actionBar.setId(ACTION_BAR_ID);
        parent.addView(pager, new FrameLayout.LayoutParams(MATCH, MATCH));
        parent.addView(tabBar, foot);
        parent.addView(actionBar, new FrameLayout.LayoutParams(MATCH, 158));
        root.addView(parent, new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();
        assertTrue("the list counts as on screen", GlassScreens.onScreen(list));

        GlassScreens.check(decor());
        assertNull("off", GlassScreens.bandsForTests());
        Settings.GLASS_ACTIVITY_EDGES.save(true);
        GlassScreens.check(decor());
        GlassScreens.Bands bands = GlassScreens.bandsForTests();
        assertNotNull("on with no tab bar", bands);
        assertSame("on the pager under the bar", pager, GlassScreens.bandsHostForTests());
        assertEquals("the top band starts under Instagram's bar", 158, bands.topFrom);
        assertTrue(bands.topTo > bands.topFrom);
        assertEquals("no band at the foot", bands.bottomFrom, bands.bottomTo);
        GlassScreens.check(decor());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(GlassScreens.COUNT_ACTIVITY_BAND + " 1"));

        list.setVisibility(View.GONE);
        GlassScreens.check(decor());
        assertNull("Activity's list gone", GlassScreens.bandsForTests());
        list.setVisibility(View.VISIBLE);
        layout();
        GlassScreens.check(decor());
        assertNotNull(GlassScreens.bandsForTests());
        Settings.GLASS_ACTIVITY_EDGES.save(false);
        GlassScreens.check(decor());
        assertNull("the switch off", GlassScreens.bandsForTests());
    }

    /**
     * #1175, #1215: leaving Activity, the tab bar comes back between the pager and Instagram's top bar the band sits
     * under, a frame or two before the next search moves the band. The band records the pager and what's under it,
     * never the tab bar laid over it, whose glass records the pager, band and all: a band holding that glass held
     * itself, and the render thread's endless walk through it crashed Instagram.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33, qualifiers = "w1080dp-h2000dp")
    public void theBandsRecordingLeavesOutTheTabBarComingBackOverItsScreen() {
        GlassScreens.gpuForTests = true;
        BlurCheck.setForTests(true);
        Counted under = new Counted();
        Counted page = new Counted();
        Counted glass = new Counted();
        View[] views = activityUnderInstagramsBar(under, page, glass);
        View pager = views[0];
        View tabBar = views[1];
        Settings.GLASS_ACTIVITY_EDGES.save(true);
        GlassScreens.check(decor());
        GlassScreens.Bands bands = GlassScreens.bandsForTests();
        assertNotNull(bands);
        assertSame(pager, GlassScreens.bandsHostForTests());

        tabBar.setVisibility(View.VISIBLE);
        layout();
        under.draws = 0;
        page.draws = 0;
        glass.draws = 0;
        GlassScreens.frame(activity);
        assertEquals("recorded", 1, bands.recordings);
        assertTrue("the pager drew into it", page.draws > 0);
        assertTrue("and what's under it", under.draws > 0);
        assertEquals("never the tab bar laid over it", 0, glass.draws);
    }

    /**
     * #1175: a band draws its blurred backdrop on its own screen, but drawn into another glass's backdrop, such as the
     * tab bar's recording that screen, it leaves the backdrop out, so neither recording can ever hold the other.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33, qualifiers = "w1080dp-h2000dp")
    public void aBandNeverDrawsItsBackdropIntoAnotherGlasssRecording() {
        GlassScreens.gpuForTests = true;
        BlurCheck.setForTests(true);
        View pager = activityUnderInstagramsBar(new Counted(), new Counted(), new Counted())[0];
        Settings.GLASS_ACTIVITY_EDGES.save(true);
        GlassScreens.check(decor());
        GlassScreens.Bands bands = GlassScreens.bandsForTests();
        assertNotNull(bands);
        GlassScreens.frame(activity);
        assertEquals("recorded", 1, bands.recordings);

        RenderNode screen = new RenderNode("screen");
        screen.setPosition(0, 0, pager.getWidth(), pager.getHeight());
        Canvas own = screen.beginRecording(pager.getWidth(), pager.getHeight());
        try {
            pager.draw(own);
        } finally {
            screen.endRecording();
        }
        assertEquals("on its own screen the band draws its blur", 1, bands.nodeDraws);

        RenderNode other = new RenderNode("glass");
        other.setPosition(0, 0, pager.getWidth(), pager.getHeight());
        Canvas recording = other.beginRecording(pager.getWidth(), pager.getHeight());
        try {
            assertNull(GlassTabBar.drawLeavingOutSurfaces(recording, pager, new HashSet<>(), 0));
        } finally {
            other.endRecording();
        }
        assertEquals("never into another glass's backdrop", 1, bands.nodeDraws);
        assertFalse("done drawing into it", GlassTabBar.drawingIntoBackdrop());
    }

    /**
     * Activity on 458 and newer as a phone shows it: what's under the pager, the pager holding the list, the tab bar
     * hidden and Instagram's top bar, in one parent. Returns the pager and the tab bar.
     */
    private View[] activityUnderInstagramsBar(Drawable under, Drawable page, Drawable glass) {
        FrameLayout parent = new FrameLayout(activity);
        View below = new View(activity);
        below.setBackground(under);
        FrameLayout pager = new FrameLayout(activity);
        pager.setBackground(page);
        View list = new View(activity);
        list.setId(ACTIVITY_PAGE_ID);
        FrameLayout.LayoutParams down = new FrameLayout.LayoutParams(MATCH, MATCH);
        down.topMargin = 157;
        pager.addView(list, down);
        View tabBar = new View(activity);
        tabBar.setId(TAB_BAR_ID);
        tabBar.setBackground(glass);
        tabBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams foot = new FrameLayout.LayoutParams(MATCH, 150);
        foot.gravity = android.view.Gravity.BOTTOM;
        View actionBar = new View(activity);
        actionBar.setId(ACTION_BAR_ID);
        parent.addView(below, new FrameLayout.LayoutParams(MATCH, MATCH));
        parent.addView(pager, new FrameLayout.LayoutParams(MATCH, MATCH));
        parent.addView(tabBar, foot);
        parent.addView(actionBar, new FrameLayout.LayoutParams(MATCH, 158));
        root.addView(parent, new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();
        return new View[] {pager, tabBar};
    }

    /** A plain colour that counts how often it's drawn. */
    private static final class Counted extends ColorDrawable {
        int draws;

        Counted() {
            super(Color.DKGRAY);
        }

        @Override
        public void draw(Canvas canvas) {
            draws++;
            super.draw(canvas);
        }
    }

    /**
     * #1158: with Frosted edges on Home and Search on, the Messages inbox's search box, Instagram's search box widget
     * with no id of its own, takes the glass pill Search's box takes. Off, or with no inbox on screen, it's left be.
     */
    @Test
    @Config(qualifiers = "w1080dp-h2000dp")
    public void theInboxSearchBoxTurnsToGlassWithFrostedEdges() {
        FrameLayout parent = new FrameLayout(activity);
        FrameLayout screen = new FrameLayout(activity);
        screen.setId(0x7f0c00f1);
        View inboxBar = new View(activity);
        inboxBar.setId(INBOX_BAR_ID);
        screen.addView(new View(activity), new FrameLayout.LayoutParams(MATCH, MATCH));
        screen.addView(inboxBar, new FrameLayout.LayoutParams(MATCH, 160));
        com.instagram.igds.components.search.IgdsInlineSearchBox box =
                new com.instagram.igds.components.search.IgdsInlineSearchBox(activity);
        box.setBackground(new android.graphics.drawable.ColorDrawable(Color.GRAY));
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(MATCH, 120);
        under.topMargin = 170;
        screen.addView(box, under);
        View tabBar = new View(activity);
        tabBar.setId(TAB_BAR_ID);
        FrameLayout.LayoutParams foot = new FrameLayout.LayoutParams(MATCH, 150);
        foot.gravity = android.view.Gravity.BOTTOM;
        parent.addView(screen, new FrameLayout.LayoutParams(MATCH, MATCH));
        parent.addView(tabBar, foot);
        root.addView(parent, new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();

        assertSame("found by its class", box, GlassScreens.inboxSearchBox(decor()));
        GlassScreens.check(decor());
        assertFalse("off", HookStatus.report().toString().contains("message boxes glazed 1"));
        Settings.GLASS_SCREEN_EDGES.save(true);
        GlassScreens.check(decor());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("message boxes glazed 1"));
    }

    /**
     * #1160: a profile's top bar moves as its page scrolls, and the band under it follows on every frame, not only on
     * each search 400 ms apart, which made it jump after the bar in steps.
     */
    @Test
    @Config(qualifiers = "w1080dp-h2000dp")
    public void theBandUnderAProfilesTopBarFollowsItEveryFrame() {
        FrameLayout parent = new FrameLayout(activity);
        FrameLayout screen = new FrameLayout(activity);
        View profileBar = new View(activity);
        profileBar.setId(PROFILE_BAR_ID);
        screen.addView(profileBar, new FrameLayout.LayoutParams(MATCH, 160));
        View tabBar = new View(activity);
        tabBar.setId(TAB_BAR_ID);
        FrameLayout.LayoutParams foot = new FrameLayout.LayoutParams(MATCH, 150);
        foot.gravity = android.view.Gravity.BOTTOM;
        parent.addView(screen, new FrameLayout.LayoutParams(MATCH, MATCH));
        parent.addView(tabBar, foot);
        root.addView(parent, new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();
        Settings.SEE_THROUGH_HOME_TOP_BAR.save(true);

        GlassScreens.frame(activity);
        GlassScreens.Bands bands = GlassScreens.bandsForTests();
        assertNotNull(bands);
        assertEquals(160, bands.topFrom);
        int length = bands.topTo - bands.topFrom;
        profileBar.setTranslationY(-60);
        GlassScreens.frame(activity);
        assertSame("no new search, the same band", bands, GlassScreens.bandsForTests());
        assertEquals("the band follows the bar at once", 100, bands.topFrom);
        assertEquals("and keeps its length", length, bands.topTo - bands.topFrom);
    }

    /**
     * #1285: with Glass top bars on Explore, profiles and Messages on, a profile's bar and Search's bar over
     * Explore, each laid over its screen, take Home's see-through glass on the next frame, Instagram's fill coming
     * back with the switch off. Nothing under them moves.
     */
    @Test
    @Config(qualifiers = "w1080dp-h2000dp")
    public void theProfileAndExploreBarsOverTheirScreensTurnToGlass() {
        FrameLayout profile = new FrameLayout(activity);
        View profileContent = new View(activity);
        profileContent.setBackgroundColor(Color.RED);
        FrameLayout profileBar = new FrameLayout(activity);
        profileBar.setId(PROFILE_BAR_ID);
        profileBar.setBackgroundColor(Color.BLACK);
        profile.addView(profileContent, new FrameLayout.LayoutParams(MATCH, MATCH));
        profile.addView(profileBar, new FrameLayout.LayoutParams(MATCH, 160));
        FrameLayout explore = new FrameLayout(activity);
        View grid = new View(activity);
        FrameLayout exploreBar = new FrameLayout(activity);
        exploreBar.setId(EXPLORE_BAR_ID);
        exploreBar.setBackgroundColor(Color.WHITE);
        explore.addView(grid, new FrameLayout.LayoutParams(MATCH, MATCH));
        explore.addView(exploreBar, new FrameLayout.LayoutParams(MATCH, 150));
        LinearLayout pages = new LinearLayout(activity);
        pages.setOrientation(LinearLayout.VERTICAL);
        pages.addView(profile, new LinearLayout.LayoutParams(MATCH, 1000));
        pages.addView(explore, new LinearLayout.LayoutParams(MATCH, 1000));
        root.addView(pages, new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();

        GlassScreens.check(decor());
        profileBar.getViewTreeObserver().dispatchOnPreDraw();
        assertFalse("off", GlassTopBar.showing(profileBar));
        assertFalse("off", GlassTopBar.showing(exploreBar));

        Settings.GLASS_SCREEN_TOP_BARS.save(true);
        GlassScreens.check(decor());
        profileBar.getViewTreeObserver().dispatchOnPreDraw();
        assertTrue(GlassTopBar.showing(profileBar));
        assertTrue(GlassTopBar.showing(exploreBar));
        assertEquals("what's under the bar stays where it was", 0, profileContent.getTop());
        assertEquals(1000, profileContent.getHeight());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("top bar glazed 2"));

        Settings.GLASS_SCREEN_TOP_BARS.save(false);
        profileBar.getViewTreeObserver().dispatchOnPreDraw();
        assertFalse(GlassTopBar.showing(profileBar));
        assertEquals(Color.BLACK, ((ColorDrawable) profileBar.getBackground()).getColor());
        assertEquals(Color.WHITE, ((ColorDrawable) exploreBar.getBackground()).getColor());
    }

    /**
     * The Messages inbox as 460 lays it out: its bar first, then the frame holding the refresh layout the Compose list of
     * chats fills, laid out below the bar. Answers the bar, the frame and the list.
     */
    private View[] inbox() {
        GlassTabBar.idForTests(GlassScreens.INBOX_FRAME, INBOX_FRAME_ID);
        GlassTabBar.idForTests(GlassScreens.INBOX_HOLDER, INBOX_HOLDER_ID);
        FrameLayout inbox = new FrameLayout(activity);
        FrameLayout inboxBar = new FrameLayout(activity);
        inboxBar.setId(INBOX_BAR_ID);
        inboxBar.setBackgroundColor(Color.BLACK);
        FrameLayout frame = new FrameLayout(activity);
        frame.setId(INBOX_FRAME_ID);
        FrameLayout refreshing = new FrameLayout(activity);
        refreshing.setId(INBOX_HOLDER_ID);
        FrameLayout chats = new FrameLayout(activity);
        chats.addView(new View(activity), new FrameLayout.LayoutParams(MATCH, 400));
        refreshing.addView(chats, new FrameLayout.LayoutParams(MATCH, MATCH));
        frame.addView(refreshing, new FrameLayout.LayoutParams(MATCH, MATCH));
        inbox.addView(inboxBar, new FrameLayout.LayoutParams(MATCH, 160));
        FrameLayout.LayoutParams below = new FrameLayout.LayoutParams(MATCH, MATCH);
        below.topMargin = 160;
        inbox.addView(frame, below);
        root.addView(inbox, new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();
        return new View[] {inboxBar, frame, chats};
    }

    /**
     * #1285: the Messages inbox's bar on 460 sits above its list, with nothing drawn under it. While the inbox list's
     * padding hasn't come through the patch's hook, the switch leaves the bar as Instagram draws it rather than give it a
     * glass with only a plain tint, and says so once.
     */
    @Test
    @Config(qualifiers = "w1080dp-h2000dp")
    public void aBarWithNothingDrawnUnderItIsLeftAsItWas() {
        View[] inbox = inbox();
        View inboxBar = inbox[0];
        Settings.GLASS_SCREEN_TOP_BARS.save(true);

        GlassScreens.check(decor());
        GlassScreens.check(decor());
        inboxBar.getViewTreeObserver().dispatchOnPreDraw();
        assertFalse(GlassTopBar.showing(inboxBar));
        assertEquals(Color.BLACK, ((ColorDrawable) inboxBar.getBackground()).getColor());
        assertEquals("the list stays below the bar", 160, inbox[1].getTop());
        assertEquals(0, inbox[2].getTop());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(GlassScreens.COUNT_BAR_LEFT + " 1"));
        assertTrue(report, report.contains("inbox top bar left as it was, no padding hook 1"));
        assertFalse(report, report.contains("top bar glazed"));
    }

    /**
     * #1285: once the inbox list's padding has come through the hook, the inbox's bar turns to glass with the chats
     * pulled up under it to its top, and back below it with the switch off.
     */
    @Test
    @Config(qualifiers = "w1080dp-h2000dp")
    public void theInboxsBarTurnsToGlassWithItsChatsUnderIt() {
        View[] inbox = inbox();
        View inboxBar = inbox[0];
        GlassTopBar.inboxPadding(new Object());
        Settings.GLASS_SCREEN_TOP_BARS.save(true);

        GlassScreens.check(decor());
        inboxBar.getViewTreeObserver().dispatchOnPreDraw();
        layout();
        inboxBar.getViewTreeObserver().dispatchOnPreDraw();
        assertTrue(GlassTopBar.showing(inboxBar));
        assertEquals("the frame where it was", 160, inbox[1].getTop());
        assertEquals("the chats up to the bar's top", -160, inbox[2].getTop());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("top bar glazed 1"));
        assertFalse(report, report.contains(GlassScreens.COUNT_BAR_LEFT));

        Settings.GLASS_SCREEN_TOP_BARS.save(false);
        inboxBar.getViewTreeObserver().dispatchOnPreDraw();
        layout();
        assertFalse(GlassTopBar.showing(inboxBar));
        assertEquals("off, back below the bar", 0, inbox[2].getTop());
    }

    /**
     * #1285 on the S22: Instagram slides your profile's bar and Search's bar away as the screen scrolls, by the slide
     * step Keep Home's top bar's hook runs, and their glass went with them. A glazed bar, or the header holding it that
     * Instagram slides instead, is held at the top while its glass shows; the profile's only until its tabs, which
     * Instagram keeps at the top, reach under it. Any other view slides as Instagram asks, and with the switch off both
     * bars slide again.
     */
    @Test
    @Config(qualifiers = "w1080dp-h2000dp")
    public void aGlazedBarStaysWhereItIsWhileItsScreenScrolls() {
        GlassTabBar.idForTests(GlassScreens.PROFILE_TABS, PROFILE_TABS_ID);
        try {
            FrameLayout profile = new FrameLayout(activity);
            View profileContent = new View(activity);
            View tabs = new View(activity);
            tabs.setId(PROFILE_TABS_ID);
            FrameLayout profileBar = new FrameLayout(activity);
            profileBar.setId(PROFILE_BAR_ID);
            profileBar.setBackgroundColor(Color.BLACK);
            profile.addView(profileContent, new FrameLayout.LayoutParams(MATCH, MATCH));
            FrameLayout.LayoutParams belowHeader = new FrameLayout.LayoutParams(MATCH, 100);
            belowHeader.topMargin = 600;
            profile.addView(tabs, belowHeader);
            profile.addView(profileBar, new FrameLayout.LayoutParams(MATCH, 160));
            FrameLayout explore = new FrameLayout(activity);
            View grid = new View(activity);
            FrameLayout header = new FrameLayout(activity);
            FrameLayout exploreBar = new FrameLayout(activity);
            exploreBar.setId(EXPLORE_BAR_ID);
            header.addView(exploreBar, new FrameLayout.LayoutParams(MATCH, 150));
            explore.addView(grid, new FrameLayout.LayoutParams(MATCH, MATCH));
            explore.addView(header, new FrameLayout.LayoutParams(MATCH, 150));
            LinearLayout pages = new LinearLayout(activity);
            pages.setOrientation(LinearLayout.VERTICAL);
            pages.addView(profile, new LinearLayout.LayoutParams(MATCH, 1000));
            pages.addView(explore, new LinearLayout.LayoutParams(MATCH, 1000));
            root.addView(pages, new FrameLayout.LayoutParams(MATCH, MATCH));
            layout();
            Settings.GLASS_SCREEN_TOP_BARS.save(true);
            GlassScreens.check(decor());
            profileBar.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue(GlassTopBar.showing(profileBar));
            assertTrue(GlassTopBar.showing(exploreBar));

            assertEquals("the profile's bar held at the top", -Float.MAX_VALUE,
                    HomeTopBar.slideBy(Collections.singletonList(profileBar), 30f), 0f);
            assertEquals("Search's, slid by the header holding it", -Float.MAX_VALUE,
                    HomeTopBar.slideBy(Collections.singletonList(header), 30f), 0f);
            assertEquals("anything else slides", 30f, HomeTopBar.slideBy(Collections.singletonList(grid), 30f), 0f);
            assertEquals(30f, HomeTopBar.slideBy(Collections.emptyList(), 30f), 0f);

            tabs.offsetTopAndBottom(-500);
            assertEquals("the tabs under the bar, it slides", 30f,
                    HomeTopBar.slideBy(Collections.singletonList(profileBar), 30f), 0f);
            assertEquals("Search's still held", -Float.MAX_VALUE,
                    HomeTopBar.slideBy(Collections.singletonList(header), 30f), 0f);
            tabs.offsetTopAndBottom(500);
            assertEquals("the tabs below it again", -Float.MAX_VALUE,
                    HomeTopBar.slideBy(Collections.singletonList(profileBar), 30f), 0f);
            String report = HookStatus.report().toString();
            assertTrue(report, report.contains(GlassTopBar.COUNT_PINNED + " 2"));

            Settings.GLASS_SCREEN_TOP_BARS.save(false);
            profileBar.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals("off, it slides", 30f, HomeTopBar.slideBy(Collections.singletonList(profileBar), 30f), 0f);
            assertEquals(30f, HomeTopBar.slideBy(Collections.singletonList(header), 30f), 0f);
        } finally {
            GlassTabBar.idForTests(GlassScreens.PROFILE_TABS, null);
        }
    }

    /**
     * #1285 on the S22: there the inbox's frame of chats wasn't after its bar, and the bar was left with nothing under
     * it. With Instagram's floating inbox bar the frame comes first and runs up under the bar itself: the bar is glazed
     * as it is, with no padding hook needed, and nothing moves. With the frame first but laid out below the bar, its
     * chats are pulled up under the bar and the frame isn't kept inside its bounds, as the bar draws over it.
     */
    @Test
    @Config(qualifiers = "w1080dp-h2000dp")
    public void theInboxsFrameBeforeItsBarRunsItsChatsUnderIt() {
        GlassTabBar.idForTests(GlassScreens.INBOX_FRAME, INBOX_FRAME_ID);
        GlassTabBar.idForTests(GlassScreens.INBOX_HOLDER, INBOX_HOLDER_ID);
        View[] floating = inboxFrameFirst(0);
        Settings.GLASS_SCREEN_TOP_BARS.save(true);
        GlassScreens.check(decor());
        floating[0].getViewTreeObserver().dispatchOnPreDraw();
        layout();
        floating[0].getViewTreeObserver().dispatchOnPreDraw();
        assertTrue("glazed without the padding hook", GlassTopBar.showing(floating[0]));
        assertEquals("nothing moved", 0, floating[2].getTop());
        assertEquals(0, floating[1].getTop());
        assertNull(floating[1].getForeground());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(GlassTopBar.COUNT_INBOX_THEIRS + " 1"));
        assertFalse(report, report.contains("no padding hook"));
        Settings.GLASS_SCREEN_TOP_BARS.save(false);
        floating[0].getViewTreeObserver().dispatchOnPreDraw();
        root.removeAllViews();
        GlassScreens.resetForTests();
        HookStatus.clear();

        View[] below = inboxFrameFirst(160);
        Object padding = new Object();
        GlassTopBar.inboxPadding(padding);
        Settings.GLASS_SCREEN_TOP_BARS.save(true);
        GlassScreens.check(decor());
        below[0].getViewTreeObserver().dispatchOnPreDraw();
        layout();
        below[0].getViewTreeObserver().dispatchOnPreDraw();
        assertTrue(GlassTopBar.showing(below[0]));
        assertEquals("the frame where it was", 160, below[1].getTop());
        assertEquals("the chats up to the bar's top", -160, below[2].getTop());
        assertNull("drawn under the bar, not kept below it", below[1].getClipBounds());
        assertNotNull("the soft edge", below[1].getForeground());
        assertEquals("the bar's height on the inbox's padding", 8f + 160f, GlassTopBar.composeTopPadding(padding, 8f), 0.001f);

        Settings.GLASS_SCREEN_TOP_BARS.save(false);
        below[0].getViewTreeObserver().dispatchOnPreDraw();
        layout();
        assertEquals("off, back below the bar", 0, below[2].getTop());
        assertNull(below[1].getForeground());
        assertEquals(8f, GlassTopBar.composeTopPadding(padding, 8f), 0f);
    }

    /**
     * The inbox with its frame of chats first and its bar after it, over it: the frame laid out [down] below the
     * parent's top. Answers the bar, the frame and the list.
     */
    private View[] inboxFrameFirst(int down) {
        FrameLayout inbox = new FrameLayout(activity);
        FrameLayout inboxBar = new FrameLayout(activity);
        inboxBar.setId(INBOX_BAR_ID);
        inboxBar.setBackgroundColor(Color.BLACK);
        FrameLayout frame = new FrameLayout(activity);
        frame.setId(INBOX_FRAME_ID);
        FrameLayout refreshing = new FrameLayout(activity);
        refreshing.setId(INBOX_HOLDER_ID);
        FrameLayout chats = new FrameLayout(activity);
        chats.addView(new View(activity), new FrameLayout.LayoutParams(MATCH, 400));
        refreshing.addView(chats, new FrameLayout.LayoutParams(MATCH, MATCH));
        frame.addView(refreshing, new FrameLayout.LayoutParams(MATCH, MATCH));
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(MATCH, MATCH);
        at.topMargin = down;
        inbox.addView(frame, at);
        inbox.addView(inboxBar, new FrameLayout.LayoutParams(MATCH, 160));
        root.addView(inbox, new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();
        return new View[] {inboxBar, frame, chats};
    }

    /**
     * #1083: with Frosted edges on Home and Search on, Search's bar slides away as Explore scrolls, and the band under
     * it follows on every frame, not only on each search 400 ms apart, which made the fade jump after the bar. Home's
     * header, with See-through top bar off, slides away the same way and its band follows it too.
     */
    @Test
    @Config(qualifiers = "w1080dp-h2000dp")
    public void theBandUnderSearchsBarAndHomesHeaderFollowsThemEveryFrame() {
        GlassTabBar.idForTests(GlassTabBar.SEARCH_TAB, SEARCH_TAB_ID);
        GlassTabBar.idForTests(GlassScreens.FEED_TAB, FEED_TAB_ID);
        FrameLayout parent = new FrameLayout(activity);
        FrameLayout screen = new FrameLayout(activity);
        View searchBar = new View(activity);
        searchBar.setId(EXPLORE_BAR_ID);
        screen.addView(searchBar, new FrameLayout.LayoutParams(MATCH, 160));
        View header = new View(activity);
        header.setId(HOME_BAR_ID);
        screen.addView(header, new FrameLayout.LayoutParams(MATCH, 150));
        LinearLayout tabBar = new LinearLayout(activity);
        tabBar.setId(TAB_BAR_ID);
        View feedTab = new View(activity);
        feedTab.setId(FEED_TAB_ID);
        View searchTab = new View(activity);
        searchTab.setId(SEARCH_TAB_ID);
        tabBar.addView(feedTab, new LinearLayout.LayoutParams(0, MATCH, 1f));
        tabBar.addView(searchTab, new LinearLayout.LayoutParams(0, MATCH, 1f));
        FrameLayout.LayoutParams foot = new FrameLayout.LayoutParams(MATCH, 150);
        foot.gravity = android.view.Gravity.BOTTOM;
        parent.addView(screen, new FrameLayout.LayoutParams(MATCH, MATCH));
        parent.addView(tabBar, foot);
        root.addView(parent, new FrameLayout.LayoutParams(MATCH, MATCH));
        searchTab.setSelected(true);
        layout();
        Settings.GLASS_SCREEN_EDGES.save(true);

        GlassScreens.frame(activity);
        GlassScreens.Bands bands = GlassScreens.bandsForTests();
        assertNotNull(bands);
        assertEquals("under Search's bar", 160, bands.topFrom);
        int length = bands.topTo - bands.topFrom;
        searchBar.setTranslationY(-60);
        GlassScreens.frame(activity);
        assertSame("no new search, the same band", bands, GlassScreens.bandsForTests());
        assertEquals("the band follows Search's bar at once", 100, bands.topFrom);
        assertEquals("and keeps its length", length, bands.topTo - bands.topFrom);

        searchBar.setTranslationY(0);
        searchTab.setSelected(false);
        feedTab.setSelected(true);
        GlassScreens.check(decor());
        assertEquals("under Home's header", 150, bands.topFrom);
        header.setTranslationY(-50);
        GlassScreens.frame(activity);
        assertEquals("the band follows Home's header at once", 100, bands.topFrom);
        assertEquals("and keeps its length", length, bands.topTo - bands.topFrom);
    }

    /**
     * #1070: with See-through top bar on, the Messages inbox and a profile get the frosted top band alone, starting
     * under their own bar, counted once each time it goes there. It comes off with the switch, while paused, and with
     * no such bar on screen; Frosted edges on Home and Search alone leaves the inbox be. Search's bar over Explore
     * gets none from it: that band is Frosted edges on Home and Search's (#1000).
     */
    @Test
    @Config(qualifiers = "w1080dp-h2000dp")
    public void messagesAndProfilesGetAFrostedEdgeUnderTheirTopBarWithSeeThroughTopBar() {
        FrameLayout parent = new FrameLayout(activity);
        FrameLayout screen = new FrameLayout(activity);
        View inboxBar = new View(activity);
        inboxBar.setId(INBOX_BAR_ID);
        View list = new View(activity);
        screen.addView(inboxBar, new FrameLayout.LayoutParams(MATCH, 160));
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(MATCH, MATCH);
        under.topMargin = 160;
        screen.addView(list, under);
        View tabBar = new View(activity);
        tabBar.setId(TAB_BAR_ID);
        FrameLayout.LayoutParams foot = new FrameLayout.LayoutParams(MATCH, 150);
        foot.gravity = android.view.Gravity.BOTTOM;
        parent.addView(screen, new FrameLayout.LayoutParams(MATCH, MATCH));
        parent.addView(tabBar, foot);
        root.addView(parent, new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();

        GlassScreens.check(decor());
        assertNull("off", GlassScreens.bandsForTests());
        Settings.GLASS_SCREEN_EDGES.save(true);
        GlassScreens.check(decor());
        assertNull("Home and Search's switch leaves the inbox be", GlassScreens.bandsForTests());
        Settings.GLASS_SCREEN_EDGES.save(false);

        Settings.SEE_THROUGH_HOME_TOP_BAR.save(true);
        GlassScreens.check(decor());
        GlassScreens.Bands bands = GlassScreens.bandsForTests();
        assertNotNull("on", bands);
        assertSame(screen, GlassScreens.bandsHostForTests());
        assertEquals("the band starts under the inbox's bar", 160, bands.topFrom);
        assertTrue(bands.topTo > bands.topFrom);
        assertEquals("no band at the foot", bands.bottomFrom, bands.bottomTo);
        GlassScreens.check(decor());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(GlassScreens.COUNT_TOP_BAR_BAND + " 1"));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        GlassScreens.check(decor());
        assertNull("paused", GlassScreens.bandsForTests());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        GlassScreens.check(decor());
        assertNotNull("back after the pause", GlassScreens.bandsForTests());
        report = HookStatus.report().toString();
        assertTrue(report, report.contains(GlassScreens.COUNT_TOP_BAR_BAND + " 2"));

        inboxBar.setId(PROFILE_BAR_ID);
        inboxBar.getLayoutParams().height = 220;
        under.topMargin = 220;
        // Measured again only once asked to, as Android does.
        inboxBar.requestLayout();
        list.requestLayout();
        layout();
        GlassScreens.check(decor());
        assertNotNull("a profile's bar", GlassScreens.bandsForTests());
        assertEquals(220, GlassScreens.bandsForTests().topFrom);
        inboxBar.setId(EXPLORE_BAR_ID);
        GlassScreens.check(decor());
        assertNull("Search's bar is Frosted edges on Home and Search's (#1000)", GlassScreens.bandsForTests());

        inboxBar.setId(View.NO_ID);
        GlassScreens.check(decor());
        assertNull("no such bar on screen", GlassScreens.bandsForTests());
        inboxBar.setId(INBOX_BAR_ID);
        GlassScreens.check(decor());
        assertNotNull(GlassScreens.bandsForTests());
        Settings.SEE_THROUGH_HOME_TOP_BAR.save(false);
        GlassScreens.check(decor());
        assertNull("the switch off", GlassScreens.bandsForTests());
    }

    /**
     * #1000: on Search, with Frosted edges on Home and Search off, no frosted band shows under Search's bar, See-through
     * top bar on or not, and none is counted as a top bar's. Turning Frosted edges on Home and Search on puts it there
     * and off takes it away again. A profile pushed on the Search tab keeps See-through top bar's band under its bar.
     */
    @Test
    @Config(qualifiers = "w1080dp-h2000dp")
    public void theBandUnderSearchsBarFollowsFrostedEdgesOnHomeAndSearchAlone() {
        GlassTabBar.idForTests(GlassTabBar.SEARCH_TAB, SEARCH_TAB_ID);
        GlassTabBar.idForTests(GlassScreens.FEED_TAB, FEED_TAB_ID);
        FrameLayout parent = new FrameLayout(activity);
        FrameLayout screen = new FrameLayout(activity);
        View searchBar = new View(activity);
        searchBar.setId(EXPLORE_BAR_ID);
        screen.addView(searchBar, new FrameLayout.LayoutParams(MATCH, 160));
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(MATCH, MATCH);
        under.topMargin = 160;
        screen.addView(new View(activity), under);
        LinearLayout tabBar = new LinearLayout(activity);
        tabBar.setId(TAB_BAR_ID);
        View feedTab = new View(activity);
        feedTab.setId(FEED_TAB_ID);
        View searchTab = new View(activity);
        searchTab.setId(SEARCH_TAB_ID);
        tabBar.addView(feedTab, new LinearLayout.LayoutParams(0, MATCH, 1f));
        tabBar.addView(searchTab, new LinearLayout.LayoutParams(0, MATCH, 1f));
        FrameLayout.LayoutParams foot = new FrameLayout.LayoutParams(MATCH, 150);
        foot.gravity = android.view.Gravity.BOTTOM;
        parent.addView(screen, new FrameLayout.LayoutParams(MATCH, MATCH));
        parent.addView(tabBar, foot);
        root.addView(parent, new FrameLayout.LayoutParams(MATCH, MATCH));
        searchTab.setSelected(true);
        layout();

        GlassScreens.check(decor());
        assertNull("every glass switch off", GlassScreens.bandsForTests());
        Settings.SEE_THROUGH_HOME_TOP_BAR.save(true);
        GlassScreens.check(decor());
        assertNull("See-through top bar puts none under Search's bar", GlassScreens.bandsForTests());
        String report = HookStatus.report().toString();
        assertFalse(report, report.contains(GlassScreens.COUNT_TOP_BAR_BAND));

        Settings.GLASS_SCREEN_EDGES.save(true);
        GlassScreens.check(decor());
        GlassScreens.Bands bands = GlassScreens.bandsForTests();
        assertNotNull("Frosted edges on Home and Search's band", bands);
        assertSame(screen, GlassScreens.bandsHostForTests());
        assertEquals("under Search's bar", 160, bands.topFrom);
        assertTrue("with the foot band too", bands.bottomTo > bands.bottomFrom);
        Settings.GLASS_SCREEN_EDGES.save(false);
        GlassScreens.check(decor());
        assertNull("its switch off takes it away", GlassScreens.bandsForTests());

        searchBar.setId(PROFILE_BAR_ID);
        GlassScreens.check(decor());
        assertNotNull("a profile pushed on Search keeps See-through top bar's band", GlassScreens.bandsForTests());
        assertEquals(160, GlassScreens.bandsForTests().topFrom);
        report = HookStatus.report().toString();
        assertTrue(report, report.contains(GlassScreens.COUNT_TOP_BAR_BAND + " 1"));
        Settings.SEE_THROUGH_HOME_TOP_BAR.save(false);
        GlassScreens.check(decor());
        assertNull(GlassScreens.bandsForTests());
    }

    /**
     * #1083: with Frosted edges on stories on, a story's comments button wears a disc with like and share, and discs on
     * buttons laid edge to edge keep a gap between them. They come off with the switch.
     */
    @Test
    @Config(qualifiers = "w1080dp-h2000dp")
    public void aStorysCommentsButtonWearsADiscAndNeighbouringDiscsKeepAGap() {
        int viewerId = 0x7f0c0010;
        String[] names = GlassScreens.STORY_BUTTONS;
        assertEquals("like, comments and share", 3, names.length);
        GlassTabBar.idForTests(GlassTabBar.STORY_ROOT, viewerId);
        try {
            FrameLayout viewer = new FrameLayout(activity);
            viewer.setId(viewerId);
            LinearLayout row = new LinearLayout(activity);
            View[] buttons = new View[names.length];
            for (int i = 0; i < names.length; i++) {
                GlassTabBar.idForTests(names[i], 0x7f0c0011 + i);
                buttons[i] = new View(activity);
                buttons[i].setId(0x7f0c0011 + i);
                row.addView(buttons[i], new LinearLayout.LayoutParams(40, 40));
            }
            FrameLayout.LayoutParams foot = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 40);
            foot.gravity = android.view.Gravity.BOTTOM;
            viewer.addView(row, foot);
            root.addView(viewer, new FrameLayout.LayoutParams(MATCH, MATCH));
            layout();
            assertNotNull("the story shows", GlassTabBar.storyShownOnTop(decor()));

            GlassScreens.check(decor());
            for (View button : buttons) assertFalse("off", GlassChat.hasDisc(button));
            Settings.GLASS_STORY_EDGES.save(true);
            GlassScreens.check(decor());
            for (int i = 0; i < names.length; i++) assertTrue(names[i], GlassChat.hasDisc(buttons[i]));
            float density = activity.getResources().getDisplayMetrics().density;
            float diameter = GlassChat.discDiameter(buttons[1]);
            assertTrue("drawn", diameter > 0f);
            assertEquals("a gap to each neighbour", 40f - 2f * GlassChat.DISC_GAP_DP * density, diameter, 0.01f);
            assertTrue(diameter < buttons[1].getWidth());
            Settings.GLASS_STORY_EDGES.save(false);
            GlassScreens.check(decor());
            for (View button : buttons) assertFalse("the switch off", GlassChat.hasDisc(button));
        } finally {
            GlassTabBar.idForTests(GlassTabBar.STORY_ROOT, null);
            for (String name : names) GlassTabBar.idForTests(name, null);
        }
    }

    /** On large screens Activity draws its own bar in place of the shared one, and the band starts under that. */
    @Test
    @Config(qualifiers = "w1080dp-h2000dp")
    public void onLargeScreensTheBandStartsUnderActivitysOwnBar() {
        FrameLayout parent = new FrameLayout(activity);
        FrameLayout screen = new FrameLayout(activity);
        View ownBar = new View(activity);
        ownBar.setId(ACTIVITY_BAR_ID);
        View list = new View(activity);
        list.setId(ACTIVITY_PAGE_ID);
        screen.addView(ownBar, new FrameLayout.LayoutParams(MATCH, 180));
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(MATCH, MATCH);
        under.topMargin = 180;
        screen.addView(list, under);
        View tabBar = new View(activity);
        tabBar.setId(TAB_BAR_ID);
        FrameLayout.LayoutParams foot = new FrameLayout.LayoutParams(MATCH, 150);
        foot.gravity = android.view.Gravity.BOTTOM;
        parent.addView(screen, new FrameLayout.LayoutParams(MATCH, MATCH));
        parent.addView(tabBar, foot);
        root.addView(parent, new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();

        Settings.GLASS_ACTIVITY_EDGES.save(true);
        GlassScreens.check(decor());
        GlassScreens.Bands bands = GlassScreens.bandsForTests();
        assertNotNull(bands);
        assertEquals(180, bands.topFrom);
    }

    /** Home's header buttons, each row's, wear a glass disc with the switch on, and give it back off or paused. */
    @Test
    public void homesHeaderButtonsWearDiscsWhileTheSwitchIsOn() {
        FrameLayout header = new FrameLayout(activity);
        header.setId(HOME_BAR_ID);
        LinearLayout left = new LinearLayout(activity);
        left.setId(LEFT_ROW_ID);
        LinearLayout right = new LinearLayout(activity);
        right.setId(RIGHT_ROW_ID);
        View create = new View(activity);
        View likes = new View(activity);
        ColorDrawable likesOwn = new ColorDrawable(Color.DKGRAY);
        likes.setBackground(likesOwn);
        View messages = new View(activity);
        View hidden = new View(activity);
        hidden.setVisibility(View.GONE);
        left.addView(create, new LinearLayout.LayoutParams(100, 100));
        right.addView(likes, new LinearLayout.LayoutParams(100, 100));
        right.addView(messages, new LinearLayout.LayoutParams(100, 100));
        right.addView(hidden, new LinearLayout.LayoutParams(100, 100));
        header.addView(left, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 100));
        FrameLayout.LayoutParams end = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 100);
        end.gravity = android.view.Gravity.END;
        header.addView(right, end);
        root.addView(header, new FrameLayout.LayoutParams(MATCH, 150));
        layout();

        GlassScreens.check(decor());
        assertFalse("off", GlassChat.hasDisc(likes));
        assertEquals(0, GlassScreens.homeDiscsForTests());

        Settings.GLASS_HOME_BUTTONS.save(true);
        GlassScreens.check(decor());
        assertTrue(GlassChat.hasDisc(create));
        assertTrue(GlassChat.hasDisc(likes));
        assertTrue(GlassChat.hasDisc(messages));
        assertFalse("a hidden button", GlassChat.hasDisc(hidden));
        assertEquals(3, GlassScreens.homeDiscsForTests());
        GlassScreens.check(decor());
        assertEquals("each button once", 3, GlassScreens.homeDiscsForTests());

        Settings.GLASS_HOME_BUTTONS.save(false);
        GlassScreens.check(decor());
        assertFalse(GlassChat.hasDisc(create));
        assertSame("its own background back", likesOwn, likes.getBackground());
        assertEquals(0, GlassScreens.homeDiscsForTests());

        Settings.GLASS_HOME_BUTTONS.save(true);
        GlassScreens.check(decor());
        assertTrue(GlassChat.hasDisc(likes));
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        GlassScreens.check(decor());
        assertFalse("paused", GlassChat.hasDisc(likes));
        assertSame(likesOwn, likes.getBackground());
    }

    /**
     * #1083: while Instagram floats Home's header buttons over the feed you scroll, each wears a round chip of its
     * own, and the wider disc under it showed as a ring round the chip. The disc now takes the chip's place and its
     * size, and the chip comes back with the switch off. A background that isn't such a chip stays under the disc.
     */
    @Test
    public void aHomeButtonsRoundChipGivesWayToTheDiscAtItsSize() {
        int chipPx = 40;
        FrameLayout header = new FrameLayout(activity);
        header.setId(HOME_BAR_ID);
        LinearLayout right = new LinearLayout(activity);
        right.setId(RIGHT_ROW_ID);
        View likes = new View(activity);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.WHITE);
        LayerDrawable chip = new LayerDrawable(new Drawable[] {circle});
        chip.setLayerSize(0, chipPx, chipPx);
        chip.setLayerGravity(0, android.view.Gravity.CENTER);
        likes.setBackground(chip);
        View messages = new View(activity);
        LayerDrawable square = new LayerDrawable(new Drawable[] {new GradientDrawable()});
        square.setLayerSize(0, chipPx, chipPx);
        messages.setBackground(square);
        right.addView(likes, new LinearLayout.LayoutParams(136, 158));
        right.addView(messages, new LinearLayout.LayoutParams(136, 158));
        header.addView(right, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 158));
        root.addView(header, new FrameLayout.LayoutParams(MATCH, 158));
        layout();

        Settings.GLASS_HOME_BUTTONS.save(true);
        GlassScreens.check(decor());
        assertTrue(GlassChat.hasDisc(likes));
        assertEquals("the disc is the chip's size", chipPx, GlassChat.discDiameter(likes), 0.01f);
        assertEquals("the chip isn't drawn under it", 1, ((LayerDrawable) likes.getBackground()).getNumberOfLayers());
        assertTrue(GlassChat.hasDisc(messages));
        assertEquals("a square stays under the disc", 2, ((LayerDrawable) messages.getBackground()).getNumberOfLayers());
        assertTrue("and that disc keeps its own size", GlassChat.discDiameter(messages) > chipPx);

        Settings.GLASS_HOME_BUTTONS.save(false);
        GlassScreens.check(decor());
        assertSame("the chip back", chip, likes.getBackground());
        assertSame(square, messages.getBackground());
    }

    /**
     * The frosted edges' mask: an eased fade from whole at the top edge to nothing [top] pixels down, nothing
     * through the middle, and back up to whole over the last [bottom] pixels. Each edge takes at most half.
     */
    @Test
    public void theEdgeMaskIsWholeAtTheEdgesAndClearInTheMiddle() {
        float[] stops = GlassScreens.maskStops(1000, 100, 200);
        int[] alphas = GlassScreens.maskAlphas(true, true);
        assertEquals(stops.length, alphas.length);
        int n = stops.length / 2;
        for (int i = 1; i < stops.length; i++) assertTrue("in order at " + i, stops[i] >= stops[i - 1]);
        assertEquals(0f, stops[0], 0f);
        assertEquals(0.1f, stops[n - 1], 1e-6f);
        assertEquals(0.8f, stops[n], 1e-6f);
        assertEquals(1f, stops[stops.length - 1], 1e-6f);
        assertEquals(255, alphas[0]);
        assertEquals(0, alphas[n - 1]);
        assertEquals(0, alphas[n]);
        assertEquals(255, alphas[alphas.length - 1]);

        int[] bottomOnly = GlassScreens.maskAlphas(false, true);
        for (int i = 0; i < n; i++) assertEquals(0, bottomOnly[i]);
        assertEquals(255, bottomOnly[bottomOnly.length - 1]);

        float[] deep = GlassScreens.maskStops(100, 90, 90);
        assertEquals("half at most", 0.5f, deep[n - 1], 1e-6f);
        assertEquals(0.5f, deep[n], 1e-6f);
        assertNotNull(GlassScreens.maskShader(100, 90, 90, Color.BLACK));
    }

    /**
     * Off the GPU, or over a SurfaceView, a reel's frosted edges are a soft shade on its overlay, and come off at 0.
     * The page holds a SurfaceView, since Robolectric counts a view as on the GPU on newer SDKs.
     */
    @Test
    public void withNoBlurTheEdgesAreASoftShadeThatComesOff() {
        FrameLayout page = new FrameLayout(activity);
        page.addView(new SurfaceView(activity), new FrameLayout.LayoutParams(MATCH, MATCH));
        root.addView(page, new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();

        GlassScreens.frost(page, 80, 300);
        GlassScreens.Edge edge = GlassScreens.edgeForTests(page);
        assertNotNull(edge);
        assertFalse(edge.blurs);
        assertNotNull(edge.shade);
        assertEquals(TALL, edge.shade.getBounds().height());

        GlassScreens.frost(page, 0, 0);
        assertNull(GlassScreens.edgeForTests(page));
    }

    /** On the GPU, but where a blur draws nothing (#1210), the edges are the soft shade. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33)
    public void aPhoneWhoseBlurDrawsNothingGetsTheSoftShade() {
        GlassScreens.gpuForTests = true;
        BlurCheck.setForTests(false);
        FrameLayout page = new FrameLayout(activity);
        root.addView(page, new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();

        GlassScreens.frost(page, 80, 300);
        GlassScreens.Edge edge = GlassScreens.edgeForTests(page);
        assertFalse(edge.blurs);
        assertFalse(edge.effectSet);
        assertNotNull(edge.shade);
    }

    /** On Android 12 and newer, on the GPU, the edges are the view's own blur; a SurfaceView in it keeps the shade. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33)
    public void onTheGpuTheEdgesAreTheViewsOwnBlurUnlessItHoldsASurface() {
        GlassScreens.gpuForTests = true;
        FrameLayout page = new FrameLayout(activity);
        root.addView(page, new FrameLayout.LayoutParams(MATCH, MATCH));
        FrameLayout video = new FrameLayout(activity);
        video.addView(new SurfaceView(activity), new FrameLayout.LayoutParams(MATCH, MATCH));
        root.addView(video, new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();

        GlassScreens.frost(page, 80, 300);
        GlassScreens.Edge edge = GlassScreens.edgeForTests(page);
        assertTrue(edge.blurs);
        assertTrue(edge.effectSet);
        assertNull(edge.shade);

        GlassScreens.frost(video, 80, 300);
        assertFalse(GlassScreens.edgeForTests(video).blurs);
        assertNotNull(GlassScreens.edgeForTests(video).shade);

        GlassScreens.frost(page, 0, 0);
        assertNull(GlassScreens.edgeForTests(page));
    }

    /**
     * A glass box records the nearest parent with an id and something drawn before the way down to it, passing over
     * one whose earlier children hold a TextureView, so a reel is never drawn a second time (#222).
     */
    @Test
    public void aBoxsGlassRecordsTheNearestParentWithSomethingBeforeItAndNoVideo() {
        FrameLayout outer = new FrameLayout(activity);
        outer.setId(0x7f0c0010);
        FrameLayout inner = new FrameLayout(activity);
        inner.setId(0x7f0c0011);
        View box = new View(activity);
        inner.addView(box);
        outer.addView(new View(activity));
        outer.addView(inner);
        root.addView(outer);
        assertEquals("inner has nothing before the box", 0x7f0c0010, GlassScreens.backdropId(box));

        inner.addView(new View(activity), 0);
        assertEquals(0x7f0c0011, GlassScreens.backdropId(box));

        TextureView reel = new TextureView(activity);
        inner.removeViewAt(0);
        inner.addView(reel, 0);
        assertEquals("a reel before it", 0x7f0c0010, GlassScreens.backdropId(box));

        FrameLayout lone = new FrameLayout(activity);
        View alone = new View(activity);
        lone.addView(alone);
        assertEquals("no id anywhere", 0, GlassScreens.backdropId(alone));
    }

    /** The recording of the screen edges leaves videos out: a TextureView skipped, the views down to a video noted. */
    @Test
    public void theBandsRecordingGoesRoundVideos() {
        FrameLayout screen = new FrameLayout(activity);
        FrameLayout post = new FrameLayout(activity);
        TextureView reel = new TextureView(activity);
        post.addView(reel);
        FrameLayout other = new FrameLayout(activity);
        SurfaceView surface = new SurfaceView(activity);
        other.addView(surface);
        View text = new View(activity);
        screen.addView(post);
        screen.addView(other);
        screen.addView(text);
        Set<View> paths = new HashSet<>();
        Set<View> skipped = new HashSet<>();
        assertTrue(GlassScreens.aroundVideos(screen, paths, skipped, 0));
        assertTrue(skipped.contains(reel));
        assertFalse(skipped.contains(surface));
        assertTrue(paths.contains(screen) && paths.contains(post) && paths.contains(other));
        assertFalse(paths.contains(text));
        assertTrue(GlassScreens.holdsSurface(screen));
        assertFalse(GlassScreens.holdsSurface(post));
    }

    /**
     * Glass share and comments sheets: while a sheet shows, its background and the ones covering it keep at most
     * {@link GlassScreens#SHEET_UNBLURRED_ALPHA} where nothing behind blurs, so the text stays readable (#1070), and
     * they get their own back once the switch goes off or the sheet goes.
     */
    @Test
    public void aSheetTurnsSeeThroughWhileItShowsAndGetsItsBackgroundBack() {
        FrameLayout holder = new FrameLayout(activity);
        FrameLayout sheet = new FrameLayout(activity);
        sheet.setBackgroundColor(0xff121212);
        View cover = new View(activity);
        cover.setBackgroundColor(0xff202020);
        View small = new View(activity);
        small.setBackgroundColor(0xff303030);
        sheet.addView(cover, new FrameLayout.LayoutParams(MATCH, MATCH));
        sheet.addView(small, new FrameLayout.LayoutParams(100, 100));
        holder.addView(sheet, new FrameLayout.LayoutParams(MATCH, 1200));
        root.addView(holder, new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();
        GlassScreens.sheetHolderForTests(holder);

        GlassScreens.sheetsForTests();
        assertEquals("off", 0xff121212, colour(sheet));

        Settings.GLASS_SHEETS.save(true);
        GlassScreens.sheetsForTests();
        assertEquals(GlassScreens.SHEET_UNBLURRED_ALPHA, Color.alpha(colour(sheet)));
        assertTrue("nearly solid with no blur behind (#1070)", Color.alpha(colour(sheet)) >= 0xf0);
        assertEquals(0x121212, colour(sheet) & 0xffffff);
        assertEquals("covering most of it", GlassScreens.SHEET_UNBLURRED_ALPHA, Color.alpha(colour(cover)));
        assertEquals("a button in it", 0xff303030, colour(small));
        assertEquals("nothing blurred off the GPU", 0, GlassScreens.blurredBehindForTests());

        Settings.GLASS_SHEETS.save(false);
        GlassScreens.sheetsForTests();
        assertEquals(0xff121212, colour(sheet));
        assertEquals(0xff202020, colour(cover));

        Settings.GLASS_SHEETS.save(true);
        GlassScreens.sheetsForTests();
        sheet.setVisibility(View.GONE);
        GlassScreens.sheetsForTests();
        assertEquals("the sheet gone", 0xff121212, colour(sheet));
    }

    /**
     * On Android 12 and newer, on the GPU, the screen behind a sheet blurs, but not one holding a feed video's surface.
     * Over the blur the sheet keeps {@link GlassScreens#SHEET_ALPHA}, firm enough to read; over a sharp video it's
     * nearly solid (#1070). Instagram keeps an empty dimmer beside the holder, which isn't the screen, and the blur
     * starts at the sheet's top and moves with it, so a reel above its comments stays sharp.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33)
    public void theScreenBehindASheetBlursUnlessItHoldsASurface() {
        GlassScreens.gpuForTests = true;
        FrameLayout screen = new FrameLayout(activity);
        screen.addView(new View(activity), new FrameLayout.LayoutParams(MATCH, MATCH));
        FrameLayout holder = new FrameLayout(activity);
        FrameLayout sheet = new FrameLayout(activity);
        sheet.setBackgroundColor(0xff121212);
        holder.addView(sheet, new FrameLayout.LayoutParams(MATCH, 1200));
        FrameLayout dimmer = new FrameLayout(activity);
        FrameLayout container = new FrameLayout(activity);
        container.addView(dimmer, new FrameLayout.LayoutParams(MATCH, MATCH));
        container.addView(holder, new FrameLayout.LayoutParams(MATCH, MATCH));
        root.addView(screen, new FrameLayout.LayoutParams(MATCH, MATCH));
        root.addView(container, new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();
        sheet.setTranslationY(300f);
        GlassScreens.sheetHolderForTests(holder);
        Settings.GLASS_SHEETS.save(true);

        GlassScreens.sheetsForTests();
        assertEquals(1, GlassScreens.blurredBehindForTests());
        int[] at = new int[2];
        screen.getLocationInWindow(at);
        assertEquals("the screen, from the sheet's top down", at[1] + 300, GlassScreens.blurredFromForTests(screen));
        sheet.setTranslationY(120f);
        GlassScreens.sheetsForTests();
        assertEquals("dragged up", at[1] + 120, GlassScreens.blurredFromForTests(screen));
        assertEquals("over the blur", GlassScreens.SHEET_ALPHA, Color.alpha(colour(sheet)));
        assertTrue("readable over a busy post (#1070)", Color.alpha(colour(sheet)) >= 0xd8);
        Settings.GLASS_SHEETS.save(false);
        GlassScreens.sheetsForTests();
        assertEquals(0, GlassScreens.blurredBehindForTests());

        screen.addView(new SurfaceView(activity), new FrameLayout.LayoutParams(MATCH, MATCH));
        layout();
        Settings.GLASS_SHEETS.save(true);
        GlassScreens.sheetsForTests();
        assertEquals("a feed video's hole stays sharp", 0, GlassScreens.blurredBehindForTests());
        assertEquals("nearly solid over the sharp video (#1070)", GlassScreens.SHEET_UNBLURRED_ALPHA,
                Color.alpha(colour(sheet)));
    }

    private static int colour(View view) {
        Drawable background = view.getBackground();
        assertTrue(String.valueOf(background), background instanceof ColorDrawable);
        return ((ColorDrawable) background).getColor();
    }
}
