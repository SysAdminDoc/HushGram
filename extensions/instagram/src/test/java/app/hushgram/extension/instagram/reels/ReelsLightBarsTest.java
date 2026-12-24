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

    private Activity activity;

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
    }

    @After
    public void reset() {
        Settings.REELS_LIGHT_BARS.resetToDefault();
        Settings.SEE_THROUGH_STATUS_BAR_REELS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ReelLinkTabBar.resetForTests();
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
}
