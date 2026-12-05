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

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;

/**
 * A reel opened from Search or Explore keeps the tab bar on hosts that hide it for anything pushed on a tab
 * (#385), told by the source its viewer config names.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelSearchTabBarTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final String CONFIG = "ClipsViewerFragment.ARG_CLIPS_VIEWER_CONFIG";

    /** Stands in for Instagram's ClipsViewerSource, an enum. */
    public enum Source { EXPLORE_POPULAR_MAJOR_UNIT, SERP_TOP_CLIPS_UNIT, KEYWORD, FEED_TIMELINE_EXPLORE_STORY, DIRECT_SEARCH, PROFILE }

    /** Stands in for the viewer config, its source in a renamed field. */
    public static final class ViewerConfig implements Parcelable {
        public Source A00;
        final boolean A30 = true;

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
    public void search() {
        ReelLinkTabBar.resetForTests();
        ReelLinkTabBar.viewerConfigForTests = ViewerConfig.class.getName();
        ReelLinkTabBar.viewerSourceForTests = Source.class.getName();
        Settings.REEL_SEARCH_TAB_BAR.save(true);
    }

    @After
    public void reset() {
        Settings.REEL_SEARCH_TAB_BAR.resetToDefault();
        Settings.REEL_LINK_TAB_BAR.resetToDefault();
        ReelLinkTabBar.resetForTests();
    }

    private static Screen reel(Source source) {
        Bundle arguments = new Bundle();
        arguments.putString("ClipsViewerFragment.ARG_MEDIA_ID", "3141592653");
        arguments.putParcelable(CONFIG, new ViewerConfig(source));
        return new Screen(arguments);
    }

    private static int answer(int atRoot, Object... screens) {
        return ReelLinkTabBar.keepTabRoot(atRoot, new Object(), host -> Arrays.asList(screens));
    }

    @Test
    public void reelsFromSearchOrExploreOnTopKeepTheTabBar() {
        Screen results = new Screen(new Bundle());
        assertEquals("Explore's grid", 1, answer(0, results, reel(Source.EXPLORE_POPULAR_MAJOR_UNIT)));
        assertEquals("Search's results", 1, answer(0, results, reel(Source.SERP_TOP_CLIPS_UNIT)));
        assertEquals("a keyword's results", 1, answer(0, results, reel(Source.KEYWORD)));
    }

    @Test
    public void otherReelsAndScreensLeaveTheHostsAnswer() {
        assertEquals("a story in the feed", 0, answer(0, reel(Source.FEED_TIMELINE_EXPLORE_STORY)));
        assertEquals("search in a chat", 0, answer(0, reel(Source.DIRECT_SEARCH)));
        assertEquals("a profile's reel", 0, answer(0, reel(Source.PROFILE)));
        assertEquals("a Search reel under another screen", 0, answer(0, reel(Source.KEYWORD), new Screen(new Bundle())));
        assertEquals("a config naming no source", 0, answer(0, reel(null)));
        assertEquals("no arguments", 0, answer(0, new Screen(null)));
        assertEquals("not a screen", 0, answer(0, "profile"));
        assertEquals("the host's yes stands", 1, answer(1, new Screen(new Bundle())));
    }

    @Test
    public void withTheSwitchOffTheHostsAnswerStands() {
        Settings.REEL_SEARCH_TAB_BAR.resetToDefault();
        assertEquals(0, answer(0, reel(Source.SERP_TOP_CLIPS_UNIT)));
        Settings.REEL_LINK_TAB_BAR.save(true);
        assertEquals("Keep the tab bar on reel links doesn't cover Search reels", 0, answer(0, reel(Source.SERP_TOP_CLIPS_UNIT)));
    }

    @Test
    public void searchSourcesByName() {
        assertTrue(ReelLinkTabBar.isSearchSource("EXPLORE_VIDEO_CHAINING"));
        assertTrue(ReelLinkTabBar.isSearchSource("SERP_CDD_REELS_CHAINING"));
        assertTrue(ReelLinkTabBar.isSearchSource("KEYWORD"));
        assertFalse(ReelLinkTabBar.isSearchSource("FEED_TIMELINE_EXPLORE_STORY"));
        assertFalse(ReelLinkTabBar.isSearchSource("DIRECT_SEARCH"));
        assertFalse(ReelLinkTabBar.isSearchSource("CLIPS_TAB"));
    }
}
