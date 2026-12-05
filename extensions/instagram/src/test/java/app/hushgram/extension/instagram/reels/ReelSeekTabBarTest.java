/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;

/**
 * A reel's seek bar stays over a tab bar showing in front of the reel (#1024): Instagram's floating bar style
 * runs the Reels viewer to the window's foot behind its newer bar, under the Classic layout too.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "en-rUS-w384dp-h832dp-450dpi")
public class ReelSeekTabBarTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final int TAB_BAR = 0x7f0b4099;
    /** Instagram's newer bar at 450 dpi, 64 dp, and what it adds under its tabs for each navigation mode. */
    private static final int NEW_BAR = 181;
    private static final int THREE_BUTTON = 138;
    private static final int GESTURE = 82;
    private static final int SEEK_BAR = 26;

    @After public void reset() {
        Settings.GLASS_TAB_BAR_REELS_BEHIND.resetToDefault();
    }

    /** A Reels tab: the viewer fills the window, unless [stopsAbove], its seek bar at its foot, and the tab bar in front. */
    private static final class Screen implements AutoCloseable {
        final ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        final FrameLayout root;
        final FrameLayout holder;
        final View seekBar;
        final LinearLayout tabBar;

        Screen(int under, boolean stopsAbove) {
            FullScreenBars.idForTests(ReelProfileTabBar.TAB_BAR, TAB_BAR);
            Activity activity = controller.get();
            root = new FrameLayout(activity);
            FrameLayout viewer = new FrameLayout(activity);
            FrameLayout.LayoutParams viewerParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            if (stopsAbove) viewerParams.bottomMargin = NEW_BAR + under;
            root.addView(viewer, viewerParams);
            holder = new FrameLayout(activity);
            viewer.addView(holder, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, SEEK_BAR, Gravity.BOTTOM));
            seekBar = new View(activity);
            holder.addView(seekBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            tabBar = new LinearLayout(activity);
            tabBar.setId(TAB_BAR);
            tabBar.setPadding(130, 3, 130, under);
            root.addView(tabBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, NEW_BAR + under,
                    Gravity.BOTTOM | Gravity.START));
            activity.setContentView(root);
            layOut();
        }

        void layOut() {
            ShadowLooper.idleMainLooper();
            View content = (View) root.getParent();
            root.measure(View.MeasureSpec.makeMeasureSpec(content.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(content.getHeight(), View.MeasureSpec.EXACTLY));
            root.layout(0, 0, content.getWidth(), content.getHeight());
        }

        int top(View view) {
            int[] at = new int[2];
            view.getLocationInWindow(at);
            return at[1];
        }

        int seekBarBottom() {
            return top(seekBar) + seekBar.getHeight();
        }

        int window() {
            return root.getRootView().getHeight();
        }

        @Override public void close() {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void theSeekBarGoesOverTheNewerBarWithEitherNavigation() {
        for (int under : new int[]{GESTURE, THREE_BUTTON}) {
            for (boolean behind : new boolean[]{false, true}) {
                Settings.GLASS_TAB_BAR_REELS_BEHIND.save(behind);
                try (Screen screen = new Screen(under, false)) {
                    assertTrue("starts under the tab bar", screen.seekBarBottom() > screen.top(screen.tabBar));
                    assertEquals(screen.window() - screen.top(screen.tabBar), ReelSeekRoom.tabBarCover(screen.seekBar));

                    ReelSeekRoom.keep(screen.seekBar);

                    assertEquals("over the tab bar, " + under + (behind ? ", reels behind" : ""),
                            screen.top(screen.tabBar), screen.seekBarBottom());
                }
            }
        }
    }

    @Test
    public void aViewerStoppingAboveTheBarIsLeftWhereItIs() {
        try (Screen screen = new Screen(GESTURE, true)) {
            assertTrue(screen.seekBarBottom() <= screen.top(screen.tabBar));
            int before = screen.seekBarBottom();

            ReelSeekRoom.keep(screen.seekBar);

            assertEquals(before, screen.seekBarBottom());
            assertEquals(0f, screen.holder.getTranslationY(), 0f);
        }
    }

    @Test
    public void aHiddenOrSlidAwayBarCoversNothing() {
        try (Screen screen = new Screen(GESTURE, false)) {
            int full = screen.window() - screen.top(screen.tabBar);
            screen.tabBar.setVisibility(View.GONE);
            screen.layOut();
            assertEquals(0, ReelSeekRoom.tabBarCover(screen.seekBar));

            screen.tabBar.setVisibility(View.VISIBLE);
            screen.layOut();
            assertEquals(full, ReelSeekRoom.tabBarCover(screen.seekBar));
            screen.tabBar.setTranslationY(full);
            assertEquals(0, ReelSeekRoom.tabBarCover(screen.seekBar));

            screen.tabBar.setTranslationY(100);
            assertEquals(full - 100, ReelSeekRoom.tabBarCover(screen.seekBar));
        }
    }

    @Test
    public void floatingGlassPlacesTheReelItself() {
        try (Screen screen = new Screen(GESTURE, false)) {
            assertEquals(0, ReelSeekRoom.tabBarCover(screen.tabBar, screen.window(), true));
            assertEquals(screen.window() - screen.top(screen.tabBar),
                    ReelSeekRoom.tabBarCover(screen.tabBar, screen.window(), false));
        }
    }

    @Test
    public void noTabBarInTheWindowCoversNothing() {
        try (Screen screen = new Screen(GESTURE, false)) {
            screen.root.removeView(screen.tabBar);
            screen.layOut();
            assertEquals(0, ReelSeekRoom.tabBarCover(screen.seekBar));
        }
    }
}
