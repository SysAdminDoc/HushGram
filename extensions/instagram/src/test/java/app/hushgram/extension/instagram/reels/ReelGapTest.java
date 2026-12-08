/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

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
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.time.Duration;

import app.hushgram.extension.instagram.misc.GlassReelsHide;
import app.hushgram.extension.instagram.misc.GlassTabBar;
import app.hushgram.extension.instagram.misc.ReelGap;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;

/**
 * Space above the tab bar (#1092), through the frame watcher Full screen Reels keeps on every resumed window: the reel's
 * video and the buttons Instagram lays over it end that much higher, with the viewer still stopping at the bar, and 0
 * changes nothing.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37}, qualifiers = "xxhdpi")
public class ReelGapTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final int ROOT = 7301, BAR = 7302, REELS_TAB = 7303, HOME_TAB = 7304;
    private static final String[] NAMES = {"tab_bar", "clips_tab", "root_clips_layout"};
    /** The padding Instagram gives the viewer itself, which the space goes on top of. */
    private static final int OWN = 6;
    private static final int BAR_HEIGHT = 150;

    private int W, H;
    private ActivityController<Activity> controller;
    private Activity activity;
    private FrameLayout viewer;
    private View video;
    private View buttons;
    private LinearLayout bar;
    private View reelsTab;
    private View homeTab;

    @Before public void prepare() {
        Settings.REEL_TAB_BAR_GAP.resetToDefault();
        Settings.GLASS_TAB_BAR_REELS_HIDE.resetToDefault();
        name("tab_bar", BAR);
        name("clips_tab", REELS_TAB);
        name("root_clips_layout", ROOT);
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        W = activity.getWindow().getDecorView().getWidth();
        H = activity.getWindow().getDecorView().getHeight();
        assertTrue("the test window has a size", W > 0 && H > 0);
        FrameLayout content = new FrameLayout(activity);
        activity.setContentView(content);
        // Instagram's screen stops at the bar's top, and the Reels viewer fills it.
        FrameLayout screen = new FrameLayout(activity);
        FrameLayout.LayoutParams above = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        above.bottomMargin = BAR_HEIGHT;
        content.addView(screen, above);
        viewer = new FrameLayout(activity);
        viewer.setId(ROOT);
        viewer.setPadding(0, 0, 0, OWN);
        screen.addView(viewer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        video = new View(activity);
        viewer.addView(video, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        buttons = new View(activity);
        viewer.addView(buttons, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 120, Gravity.BOTTOM));
        bar = new LinearLayout(activity);
        bar.setId(BAR);
        reelsTab = tab(REELS_TAB);
        homeTab = tab(HOME_TAB);
        content.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, BAR_HEIGHT, Gravity.BOTTOM));
        reelsTab.setSelected(true);
        layout();
    }

    @After public void close() {
        FullScreenBars.release(activity);
        controller.close();
        Settings.REEL_TAB_BAR_GAP.resetToDefault();
        Settings.GLASS_TAB_BAR_REELS_HIDE.resetToDefault();
        for (String name : NAMES) name(name, null);
        ReflectionHelpers.callStaticMethod(ReelGap.class, "forgetForTests");
        ReflectionHelpers.callStaticMethod(GlassTabBar.class, "resetForTests");
        FullScreenBars.registeredForTests(false);
        FullScreenBars.nowResumed(null);
        FullScreenBars.resetHeightsForTests(null);
    }

    private static void name(String name, Integer id) {
        ReflectionHelpers.callStaticMethod(GlassTabBar.class, "idForTests",
                ClassParameter.from(String.class, name), ClassParameter.from(Integer.class, id));
    }

    private View tab(int id) {
        View tab = new View(activity);
        tab.setId(id);
        bar.addView(tab, new LinearLayout.LayoutParams(100, BAR_HEIGHT));
        return tab;
    }

    private void layout() {
        View decor = activity.getWindow().getDecorView();
        decor.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, W, H);
    }

    /** The resumed window's watcher, as Instagram's resume starts it. */
    private ViewTreeObserver watch() {
        FullScreenBars.track(activity);
        assertNotNull(FullScreenBars.sessionFor(activity));
        return activity.getWindow().getDecorView().getViewTreeObserver();
    }

    /** One frame after the space's next look is due, laid out as Instagram does after a padding change. */
    private void frameLater(ViewTreeObserver frames) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300));
        frames.dispatchOnPreDraw();
        layout();
    }

    private static int bottom(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return at[1] + view.getHeight();
    }

    private static int top(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return at[1];
    }

    private int px(int dp) {
        return Math.round(dp * activity.getResources().getDisplayMetrics().density);
    }

    /**
     * #1092: at 0 the reel, its buttons and Instagram's padding stay as they were. At 38 dp the viewer still stops at
     * the bar, and the video and the buttons both end 38 dp higher, with only black between them and the bar. Back
     * to 0, everything is where it was.
     */
    @Test public void theSpaceLiftsTheReelAndItsButtonsTogetherAboveTheTabBar() {
        int videoBottom = bottom(video);
        int buttonsBottom = bottom(buttons);
        int barTop = top(bar);
        int viewerBottom = bottom(viewer);
        assertEquals("the viewer stops at the bar", barTop, viewerBottom);
        assertEquals(viewerBottom - OWN, buttonsBottom);

        ViewTreeObserver frames = watch();
        frames.dispatchOnPreDraw();
        layout();
        assertEquals("0 changes nothing", OWN, viewer.getPaddingBottom());
        assertEquals(videoBottom, bottom(video));
        assertEquals(buttonsBottom, bottom(buttons));

        Settings.REEL_TAB_BAR_GAP.save(38);
        frames.dispatchOnPreDraw();
        layout();
        int space = px(38);
        assertTrue("xxhdpi turns dp into more px", space > 38);
        assertEquals("on top of Instagram's own, at the first frame after the slider moves", OWN + space,
                viewer.getPaddingBottom());
        assertEquals("the video ends that much higher", videoBottom - space, bottom(video));
        assertEquals("and the buttons with it", buttonsBottom - space, bottom(buttons));
        assertEquals("the viewer still stops at the bar", barTop, bottom(viewer));
        assertEquals("the bar stays put", barTop, top(bar));
        assertEquals("the space between the buttons and the bar", OWN + space, barTop - bottom(buttons));

        Settings.REEL_TAB_BAR_GAP.save(0);
        frames.dispatchOnPreDraw();
        layout();
        assertEquals("Instagram's own back", OWN, viewer.getPaddingBottom());
        assertEquals(videoBottom, bottom(video));
        assertEquals(buttonsBottom, bottom(buttons));
    }

    /**
     * Over a reel opened from a post Instagram hides the bar, and the reel gets the screen's foot back. A bar hidden
     * on the Reels tab (a paused reel) keeps the space, and a Reels auto-hide that runs the reel behind the bar has
     * none.
     */
    @Test public void noSpaceWhereNoBarStaysUnderTheReel() {
        Settings.REEL_TAB_BAR_GAP.save(20);
        ViewTreeObserver frames = watch();
        frames.dispatchOnPreDraw();
        layout();
        assertEquals(OWN + px(20), viewer.getPaddingBottom());

        reelsTab.setSelected(false);
        homeTab.setSelected(true);
        bar.setVisibility(View.GONE);
        frameLater(frames);
        assertEquals("a reel opened from a post", OWN, viewer.getPaddingBottom());

        homeTab.setSelected(false);
        reelsTab.setSelected(true);
        frameLater(frames);
        assertEquals("the Reels tab keeps the bar's place", OWN + px(20), viewer.getPaddingBottom());

        bar.setVisibility(View.VISIBLE);
        Settings.GLASS_TAB_BAR_REELS_HIDE.save(GlassReelsHide.THREE_SECONDS);
        frameLater(frames);
        assertEquals("the reel runs behind the bar", OWN, viewer.getPaddingBottom());
    }

    /** A padding Instagram gives the viewer while it has the space is its own from then on, and what comes back at 0. */
    @Test public void aPaddingInstagramSetsMeanwhileIsTheOneAddedTo() {
        Settings.REEL_TAB_BAR_GAP.save(20);
        ViewTreeObserver frames = watch();
        frames.dispatchOnPreDraw();
        assertEquals(OWN + px(20), viewer.getPaddingBottom());

        viewer.setPadding(0, 0, 0, 30);
        frameLater(frames);
        assertEquals(30 + px(20), viewer.getPaddingBottom());

        Settings.REEL_TAB_BAR_GAP.save(0);
        frames.dispatchOnPreDraw();
        assertEquals(30, viewer.getPaddingBottom());
    }
}
