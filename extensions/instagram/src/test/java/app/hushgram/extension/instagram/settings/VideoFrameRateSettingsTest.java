/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.EnumSet;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Where Match the video's frame rate and Smoother video playback sit under Layout (#868), and when they're offered. */
@RunWith(RobolectricTestRunner.class)
public class VideoFrameRateSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.HIGHEST_REFRESH_RATE.resetToDefault();
        Settings.MATCH_VIDEO_FRAME_RATE.resetToDefault();
        Settings.SMOOTH_VIDEO_PLAYBACK.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }

    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.HIGHEST_REFRESH_RATE.resetToDefault();
        Settings.MATCH_VIDEO_FRAME_RATE.resetToDefault();
        Settings.SMOOTH_VIDEO_PLAYBACK.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }

    private void open(boolean installed) throws Exception {
        PatchFamily.inBuildForTests = installed ? EnumSet.of(PatchFamily.REFRESH_RATE) : EnumSet.noneOf(PatchFamily.class);
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }

    @Test public void theSwitchBelongsToTheRefreshRatePatch() {
        assertEquals(Arrays.asList(Settings.HIGHEST_REFRESH_RATE, Settings.MATCH_VIDEO_FRAME_RATE, Settings.SMOOTH_VIDEO_PLAYBACK),
                PatchFamily.REFRESH_RATE.switches);
        assertFalse(Settings.MATCH_VIDEO_FRAME_RATE.get());
        assertFalse("each frame reads it, so no restart prompt", Settings.MATCH_VIDEO_FRAME_RATE.rebootApp);
        assertFalse(Settings.SMOOTH_VIDEO_PLAYBACK.get());
        assertFalse("each new player reads it, so no restart prompt", Settings.SMOOTH_VIDEO_PLAYBACK.rebootApp);
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REFRESH_RATE);
        assertTrue("a backup carries it", ConfigurationBackup.eligible().containsKey(Settings.MATCH_VIDEO_FRAME_RATE.key));
        assertTrue("a backup carries it", ConfigurationBackup.eligible().containsKey(Settings.SMOOTH_VIDEO_PLAYBACK.key));
    }

    @Test @Config(sdk = 37) public void missingPatchHasNoRow() throws Exception {
        open(false);
        assertNull(page.getPreferenceScreen().findPreference(Settings.MATCH_VIDEO_FRAME_RATE.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SMOOTH_VIDEO_PLAYBACK.key));
    }

    /**
     * #868: Smoother video playback sits right under Match the video's frame rate, starts off, keeps its own value and
     * says which switches keep the video where it is.
     */
    @Test @Config(sdk = 37) public void smootherPlaybackFollowsMatchAndStartsOff() throws Exception {
        open(true);
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SMOOTH_VIDEO_PLAYBACK.key);
        assertNotNull(row);
        assertEquals("Smoother video playback", row.getTitle().toString());
        assertEquals(SMOOTH_SUMMARY, row.getSummary().toString());
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), row);
        assertNotNull(section);
        assertEquals(Settings.MATCH_VIDEO_FRAME_RATE.key, section.getPreference(indexOf(section, row) - 1).getKey());
        assertFalse(row.isChecked());
        row.setChecked(true);
        assertTrue(Settings.SMOOTH_VIDEO_PLAYBACK.get());
        assertFalse("each keeps its own value", Settings.HIGHEST_REFRESH_RATE.get());
        assertFalse("each keeps its own value", Settings.MATCH_VIDEO_FRAME_RATE.get());
    }

    /** It sits right under Use the highest refresh rate, starts off and keeps its own value. */
    @Test @Config(sdk = 37) public void theRowFollowsTheHighestRefreshRateAndStartsOff() throws Exception {
        open(true);
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.MATCH_VIDEO_FRAME_RATE.key);
        assertNotNull(row);
        assertEquals("Match the video's frame rate", row.getTitle().toString());
        assertEquals("While a video plays, tells Android its frame rate and asks for a refresh rate that frame rate "
                + "divides into, like 60 Hz for a 30 fps reel. With Use the highest refresh rate on, it asks for the fastest one that fits.",
                row.getSummary().toString());
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), row);
        assertNotNull(section);
        assertEquals(Settings.HIGHEST_REFRESH_RATE.key, section.getPreference(indexOf(section, row) - 1).getKey());
        assertFalse(row.isChecked());
        row.setChecked(true);
        assertTrue(Settings.MATCH_VIDEO_FRAME_RATE.get());
        assertFalse("each keeps its own value", Settings.HIGHEST_REFRESH_RATE.get());
    }

    /**
     * Before Android 15 nothing takes the request, so the switch isn't offered, and before Android 11 Instagram plays
     * no video on a SurfaceView, so neither is Smoother video playback.
     */
    @Test @Config(sdk = 28) public void noRowBeforeAndroid15() throws Exception {
        open(true);
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIGHEST_REFRESH_RATE.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.MATCH_VIDEO_FRAME_RATE.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SMOOTH_VIDEO_PLAYBACK.key));
    }

    private static final String SMOOTH_SUMMARY = "Plays reels and feed videos on a layer the screen times itself, so fewer "
            + "frames are dropped or shown twice. HDR videos may look brighter. Switches that change how the video looks, "
            + "like glass, blur, ambient light, Rounded corners on posts and Turn off HDR brightness boosts, need the usual "
            + "view, so while one is on, videos stay on it.";

    private static int indexOf(PreferenceGroup group, Preference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) if (group.getPreference(i) == row) return i;
        return -1;
    }

    private static PreferenceCategory categoryHolding(PreferenceGroup group, Preference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference child = group.getPreference(i);
            if (child instanceof PreferenceCategory) {
                PreferenceCategory category = (PreferenceCategory) child;
                for (int j = 0; j < category.getPreferenceCount(); j++) {
                    if (category.getPreference(j) == row) return category;
                }
            }
        }
        return null;
    }
}
