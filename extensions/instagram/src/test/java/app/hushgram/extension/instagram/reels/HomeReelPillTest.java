/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Arrays;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * A reel or video opened from a Home post keeps the floating glass pill (#1063, #1210). Instagram puts its Reels
 * viewer on Home's tab with a viewer config naming a FEED_TIMELINE source, and hosts that hide the bar for anything
 * put on a tab took the pill away there, while the Reels tab kept it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class HomeReelPillTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final String CONFIG = "ClipsViewerFragment.ARG_CLIPS_VIEWER_CONFIG";

    /** Stands in for Instagram's ClipsViewerSource, an enum. */
    public enum Source {
        FEED_TIMELINE, FEED_TIMELINE_FOLLOWING, FEED_TIMELINE_FAVORITES, FEED_TIMELINE_POST_TAP,
        CLIPS_TAB, EXPLORE_POPULAR_MAJOR_UNIT, FEED_CONTEXTUAL_PROFILE, PROFILE, DIRECT
    }

    /** Stands in for the viewer config, its source in a renamed field. */
    public static final class ViewerConfig implements Parcelable {
        public Source A00;

        ViewerConfig(Source source) {
            A00 = source;
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(Parcel out, int flags) {
        }
    }

    /** Stands in for a screen on a tab: Instagram's screens hand their arguments to getArguments. */
    public static final class Screen {
        private final Bundle arguments;

        Screen(Bundle arguments) {
            this.arguments = arguments;
        }

        public Bundle getArguments() {
            return arguments;
        }
    }

    @Before
    public void pill() {
        ReelLinkTabBar.resetForTests();
        ReelLinkTabBar.viewerConfigForTests = ViewerConfig.class.getName();
        ReelLinkTabBar.viewerSourceForTests = Source.class.getName();
        HookStatus.clear();
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_FLOAT.save(true);
    }

    @After
    public void reset() {
        Settings.GLASS_TAB_BAR.resetToDefault();
        Settings.GLASS_TAB_BAR_FLOAT.resetToDefault();
        Settings.REEL_SEARCH_TAB_BAR.resetToDefault();
        Settings.REEL_LINK_TAB_BAR.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ReelLinkTabBar.resetForTests();
        HookStatus.clear();
    }

    private static Screen reel(Source source) {
        Bundle arguments = new Bundle();
        arguments.putString("ClipsViewerFragment.ARG_MEDIA_ID", "3141592653");
        arguments.putParcelable(CONFIG, new ViewerConfig(source));
        return new Screen(arguments);
    }

    private static int answer(int atRoot, Object... screens) {
        return HomeReelPill.keepTabRoot(atRoot, new Object(), host -> Arrays.asList(screens));
    }

    @Test
    public void aHomePostsReelOnTopKeepsThePill() {
        Screen feed = new Screen(new Bundle());
        assertEquals("a reel or video tapped in a Home post", 1, answer(0, feed, reel(Source.FEED_TIMELINE)));
        assertEquals("Home in Following order", 1, answer(0, feed, reel(Source.FEED_TIMELINE_FOLLOWING)));
        assertEquals("Home in Favorites order", 1, answer(0, feed, reel(Source.FEED_TIMELINE_FAVORITES)));
        assertEquals("a post tapped open first", 1, answer(0, feed, reel(Source.FEED_TIMELINE_POST_TAP)));
        assertEquals("counted for the diagnostic report", 4, HookStatus.count(FamilyNames.GLASS_TAB_BAR, HomeReelPill.KEPT));
    }

    @Test
    public void otherReelsAndScreensLeaveTheHostsAnswer() {
        assertEquals("the Reels tab's own viewer", 0, answer(0, reel(Source.CLIPS_TAB)));
        assertEquals("an Explore reel, Keep the tab bar on Search reels' to keep", 0, answer(0, reel(Source.EXPLORE_POPULAR_MAJOR_UNIT)));
        assertEquals("a reel in a profile's posts", 0, answer(0, reel(Source.FEED_CONTEXTUAL_PROFILE)));
        assertEquals("a profile's reel", 0, answer(0, reel(Source.PROFILE)));
        assertEquals("a chat's reel", 0, answer(0, reel(Source.DIRECT)));
        assertEquals("a Home reel under another screen", 0, answer(0, reel(Source.FEED_TIMELINE), new Screen(new Bundle())));
        assertEquals("a config naming no source", 0, answer(0, reel(null)));
        assertEquals("no arguments", 0, answer(0, new Screen(null)));
        assertEquals("not a screen", 0, answer(0, "profile"));
        assertEquals("nothing on the tab", 0, answer(0));
        assertEquals("the host's yes stands", 1, answer(1, new Screen(new Bundle())));
    }

    @Test
    public void withoutAFloatingPillTheHostsAnswerStands() {
        Settings.GLASS_TAB_BAR_FLOAT.save(false);
        assertEquals("a docked glass bar", 0, answer(0, reel(Source.FEED_TIMELINE)));
        Settings.GLASS_TAB_BAR_FLOAT.save(true);
        Settings.GLASS_TAB_BAR.save(false);
        assertEquals("Instagram's own bar", 0, answer(0, reel(Source.FEED_TIMELINE)));
        Settings.REEL_SEARCH_TAB_BAR.save(true);
        Settings.REEL_LINK_TAB_BAR.save(true);
        assertEquals("the reel switches don't cover Home reels", 0,
                ReelLinkTabBar.keepTabRoot(0, new Object(), host -> Arrays.asList(reel(Source.FEED_TIMELINE))));
    }

    @Test
    public void pausedTheHostsAnswerStands() {
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(0, answer(0, reel(Source.FEED_TIMELINE)));
        SettingsContextRule.withoutContext(() -> assertEquals("no context", 0, answer(0, reel(Source.FEED_TIMELINE))));
    }

    @Test
    public void homeSourcesByName() {
        assertTrue(HomeReelPill.isHomeSource("FEED_TIMELINE"));
        assertTrue(HomeReelPill.isHomeSource("FEED_TIMELINE_MIXED_UNCONNECTED"));
        assertTrue(HomeReelPill.isHomeSource("FEED_TIMELINE_FRIENDS"));
        assertFalse(HomeReelPill.isHomeSource("FEED_CONTEXTUAL_CHAIN"));
        assertFalse(HomeReelPill.isHomeSource("FEED_LIKED"));
        assertFalse(HomeReelPill.isHomeSource("CLIPS_TAB"));
        assertFalse(HomeReelPill.isHomeSource("EXPLORE_VIDEO_CHAINING"));
    }
}
