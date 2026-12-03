/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;
import java.util.EnumSet;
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
import org.robolectric.shadows.ShadowLooper;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.preference.AbstractPreferenceFragment;

/** Seek bar on photos with music (#10) is its own switch under Reels, right after the seek bar's other rows, and starts off. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class ReelPhotoSeekBarSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.PHOTO_REEL_SEEK_BAR.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }

    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.PHOTO_REEL_SEEK_BAR.resetToDefault();
        Settings.REEL_SEEK_LINE_UP.resetToDefault();
        Settings.REEL_SEEK_ON_GESTURE_LINE.resetToDefault();
        Settings.REEL_SEEK_GESTURE_GAP.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }

    @Test public void itIsAnOwnSwitchUnderReelsAndStartsOff() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_SEEK_BAR);
        controller = Robolectric.buildActivity(Activity.class).setup();
        HushgramPreferenceFragment page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();

        Preference row = page.getPreferenceScreen().findPreference(Settings.PHOTO_REEL_SEEK_BAR.key);
        assertNotNull(row);
        assertTrue(row instanceof SwitchPreference);
        assertEquals("Seek bar on photos with music", row.getTitle().toString());
        assertEquals("Reels that are a photo with a song get the same seek bar and time as a video reel, "
                + "following the song. Drag it to seek.", row.getSummary().toString());
        PreferenceGroup reels = (PreferenceGroup) row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        int lineUp = -1;
        int photo = -1;
        for (int i = 0; i < reels.getPreferenceCount(); i++) {
            String key = reels.getPreference(i).getKey();
            if (Settings.REEL_SEEK_LINE_UP.key.equals(key)) lineUp = i;
            if (Settings.PHOTO_REEL_SEEK_BAR.key.equals(key)) photo = i;
        }
        assertEquals("right after Line up the seek bar", lineUp + 1, photo);
        assertFalse(((SwitchPreference) row).isChecked());
        assertFalse(Settings.PHOTO_REEL_SEEK_BAR.get());
        assertEquals(Boolean.FALSE, Settings.PHOTO_REEL_SEEK_BAR.defaultValue);
        assertFalse("read as each reel binds, so no restart", Settings.PHOTO_REEL_SEEK_BAR.rebootApp);
        assertTrue(PatchFamily.REEL_SEEK_BAR.switches.contains(Settings.PHOTO_REEL_SEEK_BAR));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.PHOTO_REEL_SEEK_BAR.key));
    }

    /** Line up the seek bar (#914) sits right after Seek bar like DM videos, starts off and needs no restart. */
    @Test public void lineUpIsItsOwnSwitchAfterTheDmLookAndStartsOff() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_SEEK_BAR);
        controller = Robolectric.buildActivity(Activity.class).setup();
        HushgramPreferenceFragment page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();

        Preference row = page.getPreferenceScreen().findPreference(Settings.REEL_SEEK_LINE_UP.key);
        assertNotNull(row);
        assertTrue(row instanceof SwitchPreference);
        assertEquals("Line up the seek bar", row.getTitle().toString());
        assertEquals("Gives the seek bar on reels rounded ends and the same gap on each side, so it starts where "
                + "the name and caption start and ends at the edge of the buttons. The time sits at its right end.",
                row.getSummary().toString());
        PreferenceGroup reels = (PreferenceGroup) row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        int dm = -1;
        int lineUp = -1;
        for (int i = 0; i < reels.getPreferenceCount(); i++) {
            String key = reels.getPreference(i).getKey();
            if (Settings.DM_REEL_SEEK_BAR.key.equals(key)) dm = i;
            if (Settings.REEL_SEEK_LINE_UP.key.equals(key)) lineUp = i;
        }
        assertEquals("right after Seek bar like DM videos", dm + 1, lineUp);
        assertFalse(((SwitchPreference) row).isChecked());
        assertFalse(Settings.REEL_SEEK_LINE_UP.get());
        assertEquals(Boolean.FALSE, Settings.REEL_SEEK_LINE_UP.defaultValue);
        assertFalse("read as the bar updates, so no restart", Settings.REEL_SEEK_LINE_UP.rebootApp);
        assertTrue(PatchFamily.REEL_SEEK_BAR.switches.contains(Settings.REEL_SEEK_LINE_UP));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_SEEK_LINE_UP.key));
    }

    /**
     * Seek bar right above the gesture line (#903) sits right after Seek bar on photos with music, starts off,
     * needs no restart and says a drag from the bar's lower edge can go home.
     */
    @Test public void onTheGestureLineIsItsOwnSwitchAfterPhotosAndStartsOff() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_SEEK_BAR);
        controller = Robolectric.buildActivity(Activity.class).setup();
        HushgramPreferenceFragment page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();

        Preference row = page.getPreferenceScreen().findPreference(Settings.REEL_SEEK_ON_GESTURE_LINE.key);
        assertNotNull(row);
        assertTrue(row instanceof SwitchPreference);
        assertEquals("Seek bar right above the gesture line", row.getTitle().toString());
        assertEquals("On reels that run to the bottom of the screen with gesture navigation, the seek bar sits just "
                + "above the gesture line instead of a little higher, clear of where a swipe up goes home. "
                + "A drag that starts on the bar's lower edge can then take you home.",
                row.getSummary().toString());
        PreferenceGroup reels = (PreferenceGroup) row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        int photo = -1;
        int line = -1;
        for (int i = 0; i < reels.getPreferenceCount(); i++) {
            String key = reels.getPreference(i).getKey();
            if (Settings.PHOTO_REEL_SEEK_BAR.key.equals(key)) photo = i;
            if (Settings.REEL_SEEK_ON_GESTURE_LINE.key.equals(key)) line = i;
        }
        assertEquals("right after Seek bar on photos with music", photo + 1, line);
        assertFalse(((SwitchPreference) row).isChecked());
        assertFalse(Settings.REEL_SEEK_ON_GESTURE_LINE.get());
        assertEquals(Boolean.FALSE, Settings.REEL_SEEK_ON_GESTURE_LINE.defaultValue);
        assertFalse("read as the bar is measured, so no restart", Settings.REEL_SEEK_ON_GESTURE_LINE.rebootApp);
        assertTrue(PatchFamily.REEL_SEEK_BAR.switches.contains(Settings.REEL_SEEK_ON_GESTURE_LINE));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_SEEK_ON_GESTURE_LINE.key));
    }

    /**
     * #956: Gap above the gesture line is a slider right under Seek bar right above the gesture line, 0 to 24 dp
     * in 2 dp notches. It starts at 0, where the bar sat before, needs no restart and goes in a backup.
     */
    @Test public void theGapAboveTheGestureLineIsASliderUnderItsSwitch() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_SEEK_BAR);
        controller = Robolectric.buildActivity(Activity.class).setup();
        HushgramPreferenceFragment page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();

        Preference found = page.getPreferenceScreen().findPreference(Settings.REEL_SEEK_GESTURE_GAP.key);
        assertTrue(String.valueOf(found), found instanceof HushgramPreferenceFragment.SliderRow);
        HushgramPreferenceFragment.SliderRow row = (HushgramPreferenceFragment.SliderRow) found;
        PreferenceGroup reels = (PreferenceGroup) row.getParent();
        int line = -1;
        for (int i = 0; i < reels.getPreferenceCount(); i++) {
            if (Settings.REEL_SEEK_ON_GESTURE_LINE.key.equals(reels.getPreference(i).getKey())) line = i;
        }
        assertTrue("its switch is in the same section", line >= 0);
        assertEquals("right under its switch", row, reels.getPreference(line + 1));
        assertEquals("Gap above the gesture line", String.valueOf(row.getTitle()));
        assertEquals("Turn on Seek bar right above the gesture line to use this slider.", String.valueOf(row.getSummary()));

        ((SwitchPreference) page.getPreferenceScreen().findPreference(Settings.REEL_SEEK_ON_GESTURE_LINE.key)).setChecked(true);
        ShadowLooper.idleMainLooper();
        assertEquals("0 dp (standard)", String.valueOf(row.getSummary()));
        View view = row.getView(null, (ViewGroup) controller.get().findViewById(android.R.id.content));
        SeekBar slider = (SeekBar) view.findViewWithTag("hushgram_slider");
        assertNotNull("the row carries its slider", slider);
        assertEquals("0 to 24 dp in 2 dp notches", 12, slider.getMax());
        assertEquals(0, slider.getProgress());
        row.choose(8);
        ShadowLooper.idleMainLooper();
        assertEquals(8, (int) Settings.REEL_SEEK_GESTURE_GAP.savedValue());
        assertEquals("8 dp", String.valueOf(row.getSummary()));
        assertEquals(Integer.valueOf(0), Settings.REEL_SEEK_GESTURE_GAP.defaultValue);
        assertFalse("read as the bar is measured, so no restart", Settings.REEL_SEEK_GESTURE_GAP.rebootApp);
        assertFalse(AbstractPreferenceFragment.restartPending.contains(Settings.REEL_SEEK_GESTURE_GAP.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_SEEK_GESTURE_GAP.key));
    }
}
