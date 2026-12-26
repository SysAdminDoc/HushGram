/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * #1173: Instagram's dark look for the window returns at once, leaving the bars light, only for the Reels tab
 * or its own viewer, in the light theme, with Light bars on Reels on and See-through status bar on Reels off.
 * The main activity's resume leaves the bars alone while the Reels tab that turned them dark is resumed there.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelsLightBarsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    public enum Source { CLIPS_TAB, CLIPS_TAB_HOMECOMING, PROFILE, DIRECT }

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

    /** Stands in for a viewer fragment, its config in its arguments. */
    public static final class Viewer {
        private final Bundle arguments = new Bundle();

        Viewer(Source source) {
            arguments.putParcelable("ClipsConstants.ARG_CLIPS_VIEWER_CONFIG", new ViewerConfig(source));
        }

        public Bundle getArguments() {
            return arguments;
        }
    }

    /** A viewer that keeps its config in a field and has no arguments. */
    public static final class HeldViewer {
        final ViewerConfig A0K;

        HeldViewer(Source source) {
            A0K = new ViewerConfig(source);
        }
    }

    /** Stands in for the Reels tab, with Fragment's own isResumed(). Held here, since the extension holds it weakly. */
    public static final class Tab {
        boolean resumed = true;

        public boolean isResumed() {
            return resumed;
        }
    }

    private Activity activity;
    private Tab tab;

    @Before
    public void light() {
        ReelLinkTabBar.resetForTests();
        ReelLinkTabBar.viewerConfigForTests = ViewerConfig.class.getName();
        ReelLinkTabBar.viewerSourceForTests = Source.class.getName();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.REELS_LIGHT_BARS.save(true);
        RuntimeEnvironment.setQualifiers("notnight");
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        tab = new Tab();
        ReelsLightBars.resetForTests();
    }

    @After
    public void reset() {
        Settings.REELS_LIGHT_BARS.resetToDefault();
        Settings.SEE_THROUGH_STATUS_BAR_REELS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ReelLinkTabBar.resetForTests();
        ReelsLightBars.resetForTests();
    }

    @Test
    public void theReelsTabAndItsViewerStayLight() throws Exception {
        assertTrue("the tab itself", ReelsLightBars.keepLight(activity, new Object(), 1));
        assertTrue("the tab's viewer", ReelsLightBars.keepLight(activity, new Viewer(Source.CLIPS_TAB), 0));
        assertTrue("the tab's viewer after Home", ReelsLightBars.keepLight(activity, new Viewer(Source.CLIPS_TAB_HOMECOMING), 0));
        assertTrue("a config in a field", ReelsLightBars.keepLight(activity, new HeldViewer(Source.CLIPS_TAB), 0));
    }

    @Test
    public void otherScreensKeepInstagramsDarkLook() {
        assertFalse("a profile's reel", ReelsLightBars.keepLight(activity, new Viewer(Source.PROFILE), 0));
        assertFalse("a chat's reel", ReelsLightBars.keepLight(activity, new HeldViewer(Source.DIRECT), 0));
        assertFalse("a config naming no source", ReelsLightBars.keepLight(activity, new Viewer(null), 0));
        assertFalse("another fragment", ReelsLightBars.keepLight(activity, new Object(), 0));
        assertFalse("no fragment", ReelsLightBars.keepLight(activity, null, 0));
        assertFalse("no activity", ReelsLightBars.keepLight(null, new Object(), 1));
    }

    @Test
    public void theSwitchSeeThroughTheDarkThemeAndPauseGoBackToInstagram() {
        Settings.REELS_LIGHT_BARS.save(false);
        assertFalse("switch off", ReelsLightBars.keepLight(activity, new Object(), 1));
        Settings.REELS_LIGHT_BARS.save(true);

        Settings.SEE_THROUGH_STATUS_BAR_REELS.save(true);
        assertFalse("See-through status bar on Reels comes first", ReelsLightBars.keepLight(activity, new Object(), 1));
        Settings.SEE_THROUGH_STATUS_BAR_REELS.save(false);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", ReelsLightBars.keepLight(activity, new Object(), 1));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        RuntimeEnvironment.setQualifiers("night");
        Activity dark = Robolectric.buildActivity(Activity.class).setup().get();
        assertFalse("the dark theme", ReelsLightBars.keepLight(dark, new Object(), 1));
    }

    @Test
    public void theResumeLeavesTheResumedReelsTabDark() {
        Settings.REELS_LIGHT_BARS.save(false);
        assertFalse("before the tab asks", ReelsLightBars.keepDark(activity));
        assertFalse("the tab turns the window dark", ReelsLightBars.keepLight(activity, tab, 1));
        assertTrue("Reels shown: the resume keeps the tab's dark bars", ReelsLightBars.keepDark(activity));
        tab.resumed = false;
        assertFalse("Home shown: the resume sets the bars as before", ReelsLightBars.keepDark(activity));
        tab.resumed = true;
        assertTrue("Reels back", ReelsLightBars.keepDark(activity));
    }

    @Test
    public void onlyTheTabCountsAndOnlyInItsActivity() {
        Settings.REELS_LIGHT_BARS.save(false);
        ReelsLightBars.keepLight(activity, new Viewer(Source.CLIPS_TAB), 0);
        assertFalse("the tab's viewer asking isn't the tab", ReelsLightBars.keepDark(activity));
        ReelsLightBars.keepLight(activity, tab, 1);
        Activity other = Robolectric.buildActivity(Activity.class).setup().get();
        assertFalse("another activity, as after a theme change", ReelsLightBars.keepDark(other));
        assertFalse("no activity", ReelsLightBars.keepDark(null));
        Object noLifecycle = new Object();
        ReelsLightBars.keepLight(activity, noLifecycle, 1);
        assertFalse("a tab without isResumed()", ReelsLightBars.keepDark(activity));
    }

    @Test
    public void lightBarsOnReelsTheDarkThemeAndPauseLeaveTheResumeToInstagram() {
        Settings.REELS_LIGHT_BARS.save(false);
        ReelsLightBars.keepLight(activity, tab, 1);
        assertTrue(ReelsLightBars.keepDark(activity));

        Settings.REELS_LIGHT_BARS.save(true);
        assertFalse("Light bars on Reels keeps the tab light", ReelsLightBars.keepDark(activity));
        Settings.SEE_THROUGH_STATUS_BAR_REELS.save(true);
        assertTrue("See-through status bar on Reels keeps the tab dark", ReelsLightBars.keepDark(activity));
        Settings.SEE_THROUGH_STATUS_BAR_REELS.save(false);
        Settings.REELS_LIGHT_BARS.save(false);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", ReelsLightBars.keepDark(activity));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        RuntimeEnvironment.setQualifiers("night");
        Activity dark = Robolectric.buildActivity(Activity.class).setup().get();
        ReelsLightBars.keepLight(dark, tab, 1);
        assertFalse("the dark theme", ReelsLightBars.keepDark(dark));
    }
}
