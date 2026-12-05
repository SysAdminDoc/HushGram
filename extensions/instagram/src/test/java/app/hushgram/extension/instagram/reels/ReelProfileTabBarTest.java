/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;

/** A reel's profile goes on the tab only with the switch on and a tab bar to keep (#385). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelProfileTabBarTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final int BAR = 11;
    private final Object factory = new Object();
    private final Object session = new Object();
    private final Object config = new Object();
    private Activity activity;
    private int pushes;

    @Before
    public void screen() {
        activity = Robolectric.buildActivity(Activity.class).create().get();
        FrameLayout root = new FrameLayout(activity);
        View bar = new View(activity);
        bar.setId(BAR);
        root.addView(bar);
        activity.setContentView(root);
        Settings.REEL_PROFILE_TAB_BAR.save(true);
    }

    @After
    public void reset() {
        Settings.REEL_PROFILE_TAB_BAR.resetToDefault();
    }

    private void count(Object on, Object from, Object as, Object what) {
        assertSame(activity, on);
        assertSame(factory, from);
        assertSame(session, as);
        assertSame(config, what);
        pushes++;
    }

    private boolean open(int bar) {
        return ReelProfileTabBar.open(activity, bar, factory, session, config, this::count);
    }

    @Test
    public void theProfileGoesOnTheTabWhenTheScreenHasATabBar() {
        assertTrue(open(BAR));
        assertEquals(1, pushes);
    }

    @Test
    public void theSwitchStartsOffAndLeavesTheProfileToInstagram() {
        Settings.REEL_PROFILE_TAB_BAR.resetToDefault();

        assertFalse(open(BAR));
        assertEquals(0, pushes);
    }

    /** Instagram's own screen for a profile has no tab bar, so a reel playing in one keeps its route. */
    @Test
    public void aScreenWithNoTabBarLeavesTheProfileToInstagram() {
        assertFalse(open(99));
        assertFalse(open(0));
        assertEquals(0, pushes);
    }

    @Test
    public void aFinishingScreenLeavesTheProfileToInstagram() {
        activity.finish();

        assertFalse(open(BAR));
        assertEquals(0, pushes);
    }

    /** A push that fails still opens the profile, in Instagram's own screen. */
    @Test
    public void aPushThatThrowsLeavesTheProfileToInstagram() {
        assertFalse(ReelProfileTabBar.open(activity, BAR, factory, session, config, (on, from, as, what) -> {
            throw new IllegalStateException("state already saved");
        }));
    }

    /**
     * No activity is created for a profile put on the tab, so Find the reel you came from is told the
     * reel's own screen is the profile's (#693), and nothing when the push failed.
     */
    @Test
    public void aProfileOnTheTabIsWhereFindTheReelLooks() {
        try {
            ReelOrigin.opening(new ReelOriginTest.Reel("3100_7"), () -> true);
            assertFalse(ReelProfileTabBar.open(activity, BAR, factory, session, config, (on, from, as, what) -> {
                throw new IllegalStateException("state already saved");
            }));
            assertNull(ReelOrigin.hostForTests());

            assertTrue(open(BAR));
            assertSame(activity, ReelOrigin.hostForTests());
        } finally {
            ReelOrigin.forget();
        }
    }

    @Test
    public void somethingOtherThanAnActivityIsLeftAlone() {
        assertFalse(ReelProfileTabBar.open(new Object(), factory, session, config));
    }

    private static final class Profile {
    }

    private static final class ReelViewer {
    }

    private int root(int atRoot, Object... added) {
        List<Object> screens = Arrays.asList(added);
        return ReelProfileTabBar.keepTabRoot(atRoot, activity, Profile.class.getName(), host -> {
            assertSame(activity, host);
            return screens;
        });
    }

    @Test
    public void aProfileOnTopCountsAsTheTabsRoot() {
        assertEquals(1, root(0, new ReelViewer(), new Profile()));
    }

    /** The reel stays full screen: the screen on top decides, and the bar comes back only for a profile. */
    @Test
    public void anythingElseOnTopStaysPushed() {
        assertEquals(0, root(0, new Profile(), new ReelViewer()));
        assertEquals(0, root(0));
    }

    /** Stands in for a Fragment: its container's id, 0 for a helper in none, and whether it's hidden. */
    public static final class Added {
        private final int id;
        private final boolean hidden;

        Added(int id, boolean hidden) {
            this.id = id;
            this.hidden = hidden;
        }

        public int getId() {
            return id;
        }

        public boolean isHidden() {
            return hidden;
        }
    }

    /** A helper in no container, or a hidden screen, added after the profile isn't what's on top (#385). */
    @Test
    public void screensAsideAfterTheProfileArePassedOver() {
        assertEquals("a helper in no container", 1, root(0, new ReelViewer(), new Profile(), new Added(0, false)));
        assertEquals("a hidden screen", 1, root(0, new Profile(), new Added(0x7f0b22b8, true), new Added(0, false)));
    }

    /** A reel pushed over the profile has its container's id before its view, and stays full screen. */
    @Test
    public void aScreenPushedOverTheProfileStaysPushed() {
        assertEquals(0, root(0, new Profile(), new Added(0x7f0b22b8, false)));
        assertEquals(0, root(0, new Profile(), new Added(0x7f0b22b8, false), new Added(0, false)));
    }

    @Test
    public void aTabAlreadyAtItsRootStaysThere() {
        assertEquals(1, root(1, new ReelViewer()));
    }

    @Test
    public void theSwitchOffLeavesTheAnswerAlone() {
        Settings.REEL_PROFILE_TAB_BAR.resetToDefault();

        assertEquals(0, root(0, new Profile()));
    }

    @Test
    public void aListThatThrowsLeavesTheAnswerAlone() {
        assertEquals(0, ReelProfileTabBar.keepTabRoot(0, activity, Profile.class.getName(), host -> {
            throw new IllegalStateException("no child manager");
        }));
    }

    @Test
    public void theStubListsNothingUnpatched() {
        assertEquals(Collections.emptyList(), ReelProfileTabBarTargets.fragments(activity));
    }
}
