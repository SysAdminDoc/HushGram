/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.ListPreference;
import android.preference.PreferenceGroup;
import java.util.Arrays;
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
import app.hushgram.extension.instagram.reels.ReelTapChoice;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** The reel tap choice: under Playback right after Tap to play's choice, Instagram's own to start, kept while paused. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class ReelTapAndVolumeSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.REEL_TAP_CHOICE.resetToDefault();
        Settings.KEEP_REELS_MUTED.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.REEL_TAP_CHOICE.resetToDefault();
        Settings.KEEP_REELS_MUTED.resetToDefault();
        Settings.REEL_HOLD_TO_PAUSE.resetToDefault();
        Settings.REEL_LONG_PRESS_BUTTONS.resetToDefault();
        Settings.REEL_NO_LONG_PRESS_MENU.resetToDefault();
        Settings.REEL_LONG_PRESS_SLIDE.resetToDefault();
        Settings.REEL_CAPTIONS_WHEN_MUTED.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(EnumSet<PatchFamily> build) throws Exception {
        PatchFamily.inBuildForTests = build;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    @Test public void missingPatchHasNoTapChoice() throws Exception {
        open(EnumSet.of(PatchFamily.TAP_TO_PLAY));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REEL_TAP_CHOICE.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.TAP_TO_PLAY_SCOPE.key));
    }
    /** Without Tap to play or any other Playback patch, Playback still opens for this choice alone. */
    @Test public void theChoiceAloneStillGetsPlayback() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_TAP_AND_VOLUME));
        ListPreference row = (ListPreference) page.getPreferenceScreen().findPreference(Settings.REEL_TAP_CHOICE.key);
        assertNotNull(row);
        assertEquals("Playback", row.getParent().getTitle().toString());
        assertNull(page.getPreferenceScreen().findPreference(Settings.TAP_TO_PLAY.key));
    }
    @Test public void choiceStartsAtInstagramsDefaultRightAfterTapToPlay() throws Exception {
        open(EnumSet.of(PatchFamily.TAP_TO_PLAY, PatchFamily.REEL_TAP_AND_VOLUME, PatchFamily.RESUME_LONG_VIDEOS));
        ListPreference row = (ListPreference) page.getPreferenceScreen().findPreference(Settings.REEL_TAP_CHOICE.key);
        assertNotNull(row);
        assertEquals("A tap on a reel", row.getTitle().toString());
        assertEquals("Instagram's default", row.getEntries()[0].toString());
        assertEquals("Pause", row.getEntries()[1].toString());
        assertEquals("Mute", row.getEntries()[2].toString());
        assertEquals("Keep playing", row.getEntries()[3].toString());
        assertEquals(ReelTapChoice.DEFAULT.name(), row.getValue());
        assertEquals("A tap on a reel does what Instagram does.", row.getSummary().toString());
        PreferenceGroup playback = row.getParent();
        String[] keys = new String[playback.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = playback.getPreference(i).getKey();
        int last = Arrays.asList(keys).indexOf(Settings.TAP_TO_PLAY_AUTO_SCROLL_WAITS.key);
        assertTrue(Arrays.toString(keys), last >= 0);
        assertEquals("right after Tap to play's last row", Settings.REEL_TAP_CHOICE.key, keys[last + 1]);
        assertFalse("it takes effect on the next tap, so no restart prompt", Settings.REEL_TAP_CHOICE.rebootApp);
        assertEquals("Control taps and volume on Reels", PatchFamily.REEL_TAP_AND_VOLUME.patchName);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_TAP_CHOICE.key));
    }
    @Test public void choosingMuteChangesTheSummaryAndPauseKeepsTheSavedChoice() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_TAP_AND_VOLUME));
        ListPreference row = (ListPreference) page.getPreferenceScreen().findPreference(Settings.REEL_TAP_CHOICE.key);
        row.setValue(ReelTapChoice.MUTE.name());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().startsWith("A tap on a playing reel turns its sound"));
        Settings.REEL_TAP_CHOICE.save(ReelTapChoice.MUTE);
        assertEquals(ReelTapChoice.MUTE, Settings.REEL_TAP_CHOICE.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(ReelTapChoice.DEFAULT, Settings.REEL_TAP_CHOICE.get());
        assertEquals(ReelTapChoice.MUTE, Settings.REEL_TAP_CHOICE.savedValue());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertEquals(ReelTapChoice.MUTE, Settings.REEL_TAP_CHOICE.get());
    }
    /** The volume switch sits right after the tap choice, starts off, is kept in a backup and answers off while paused. */
    @Test public void keepMutedSwitchFollowsTheTapChoiceAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.TAP_TO_PLAY, PatchFamily.REEL_TAP_AND_VOLUME));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.KEEP_REELS_MUTED.key);
        assertNotNull(row);
        assertEquals("Keep reels muted on the volume keys", row.getTitle().toString());
        assertFalse(Settings.KEEP_REELS_MUTED.get());
        PreferenceGroup playback = row.getParent();
        String[] keys = new String[playback.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = playback.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.REEL_TAP_CHOICE.key, keys[Arrays.asList(keys).indexOf(Settings.KEEP_REELS_MUTED.key) - 1]);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.KEEP_REELS_MUTED.key));
        Settings.KEEP_REELS_MUTED.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.KEEP_REELS_MUTED.get());
        assertTrue(Settings.KEEP_REELS_MUTED.savedValue());
    }
    @Test public void missingPatchHasNoKeepMutedSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.TAP_TO_PLAY));
        assertNull(page.getPreferenceScreen().findPreference(Settings.KEEP_REELS_MUTED.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REEL_TAP_BUTTON_FIRST.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REEL_HOLD_TO_PAUSE.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REEL_LONG_PRESS_BUTTONS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REEL_NO_LONG_PRESS_MENU.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REEL_LONG_PRESS_SLIDE.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REEL_CAPTIONS_WHEN_MUTED.key));
    }
    /** #706: Show the pause button first sits under Reels right before the long press row, starts off, is kept in a backup and answers off while paused. */
    @Test public void theButtonFirstSwitchSitsUnderReels() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_TAP_AND_VOLUME, PatchFamily.REEL_DOWNLOAD));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.REEL_TAP_BUTTON_FIRST.key);
        assertNotNull(row);
        assertEquals("Show the pause button first", row.getTitle().toString());
        PreferenceGroup reels = row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        String[] keys = new String[reels.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = reels.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.REEL_TAP_BUTTON_FIRST.key, keys[keys.length - 6]);
        assertEquals(Arrays.toString(keys), Settings.REEL_DONT_SUGGEST.key, keys[keys.length - 7]);
        assertEquals(Arrays.toString(keys), Settings.WHOLE_REEL_IN_REEL_MENU.key, keys[keys.length - 8]);
        controller.close();
        controller = null;
        open(EnumSet.of(PatchFamily.REEL_TAP_AND_VOLUME));
        assertNotNull("the patch alone gets the row",
                page.getPreferenceScreen().findPreference(Settings.REEL_TAP_BUTTON_FIRST.key));
        assertFalse(Settings.REEL_TAP_BUTTON_FIRST.get());
        assertFalse(Settings.REEL_TAP_BUTTON_FIRST.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_TAP_BUTTON_FIRST.key));
        try {
            Settings.REEL_TAP_BUTTON_FIRST.save(true);
            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertFalse(Settings.REEL_TAP_BUTTON_FIRST.get());
            assertTrue(Settings.REEL_TAP_BUTTON_FIRST.savedValue());
        } finally {
            Settings.REEL_TAP_BUTTON_FIRST.resetToDefault();
        }
    }
    /** Hold a reel to pause it sits under Reels between Show the pause button first and the long press rows, starts off, is kept in a backup and answers off while paused. */
    @Test public void theHoldToPauseSwitchSitsUnderReels() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_TAP_AND_VOLUME, PatchFamily.REEL_DOWNLOAD));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.REEL_HOLD_TO_PAUSE.key);
        assertNotNull(row);
        assertEquals("Hold a reel to pause it", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().startsWith("Holding a playing reel pauses it until you let go"));
        PreferenceGroup reels = row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        String[] keys = new String[reels.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = reels.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.REEL_HOLD_TO_PAUSE.key, keys[keys.length - 5]);
        assertEquals(Arrays.toString(keys), Settings.REEL_TAP_BUTTON_FIRST.key, keys[keys.length - 6]);
        assertEquals(Arrays.toString(keys), Settings.REEL_LONG_PRESS_BUTTONS.key, keys[keys.length - 4]);
        assertFalse(Settings.REEL_HOLD_TO_PAUSE.get());
        assertFalse("it takes effect on the next hold, so no restart prompt", Settings.REEL_HOLD_TO_PAUSE.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_HOLD_TO_PAUSE.key));
        try {
            Settings.REEL_HOLD_TO_PAUSE.save(true);
            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertFalse(Settings.REEL_HOLD_TO_PAUSE.get());
            assertTrue(Settings.REEL_HOLD_TO_PAUSE.savedValue());
        } finally {
            Settings.REEL_HOLD_TO_PAUSE.resetToDefault();
        }
    }
    /** #943: Floating buttons on a long press sits under Reels before No menu on a long press, starts off, is kept in a backup and answers off while paused. */
    @Test public void theLongPressSwitchIsTheLastRowUnderReels() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_TAP_AND_VOLUME, PatchFamily.REEL_DOWNLOAD));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.REEL_LONG_PRESS_BUTTONS.key);
        assertNotNull(row);
        assertEquals("Floating buttons on a long press", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().startsWith("A long press on a reel pauses it and shows round buttons"));
        PreferenceGroup reels = row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        String[] keys = new String[reels.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = reels.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.REEL_LONG_PRESS_BUTTONS.key, keys[keys.length - 4]);
        assertFalse(Settings.REEL_LONG_PRESS_BUTTONS.get());
        assertFalse("it takes effect on the next long press, so no restart prompt", Settings.REEL_LONG_PRESS_BUTTONS.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_LONG_PRESS_BUTTONS.key));
        try {
            Settings.REEL_LONG_PRESS_BUTTONS.save(true);
            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertFalse(Settings.REEL_LONG_PRESS_BUTTONS.get());
            assertTrue(Settings.REEL_LONG_PRESS_BUTTONS.savedValue());
        } finally {
            Settings.REEL_LONG_PRESS_BUTTONS.resetToDefault();
        }
    }
    /** #187: No menu on a long press sits under Reels right after Floating buttons, starts off, is kept in a backup and answers off while paused. */
    @Test public void theNoMenuSwitchIsTheLastRowUnderReels() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_TAP_AND_VOLUME, PatchFamily.REEL_DOWNLOAD));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.REEL_NO_LONG_PRESS_MENU.key);
        assertNotNull(row);
        assertEquals("No menu on a long press", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().startsWith("Holding a reel no longer opens Instagram's menu."));
        PreferenceGroup reels = row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        String[] keys = new String[reels.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = reels.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.REEL_NO_LONG_PRESS_MENU.key, keys[keys.length - 3]);
        assertEquals(Arrays.toString(keys), Settings.REEL_LONG_PRESS_BUTTONS.key, keys[keys.length - 4]);
        assertFalse(Settings.REEL_NO_LONG_PRESS_MENU.get());
        assertFalse("it takes effect on the next long press, so no restart prompt", Settings.REEL_NO_LONG_PRESS_MENU.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_NO_LONG_PRESS_MENU.key));
        try {
            Settings.REEL_NO_LONG_PRESS_MENU.save(true);
            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertFalse(Settings.REEL_NO_LONG_PRESS_MENU.get());
            assertTrue(Settings.REEL_NO_LONG_PRESS_MENU.savedValue());
        } finally {
            Settings.REEL_NO_LONG_PRESS_MENU.resetToDefault();
        }
    }
    /** #1126: Slide onto the long press menu sits under Reels right after No menu on a long press, starts off, is kept in a backup and answers off while paused. */
    @Test public void theSlideSwitchSitsUnderReels() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_TAP_AND_VOLUME, PatchFamily.REEL_DOWNLOAD));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.REEL_LONG_PRESS_SLIDE.key);
        assertNotNull(row);
        assertEquals("Slide onto the long press menu", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().startsWith("When a long press on a reel opens Instagram's menu"));
        PreferenceGroup reels = row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        String[] keys = new String[reels.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = reels.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.REEL_LONG_PRESS_SLIDE.key, keys[keys.length - 2]);
        assertEquals(Arrays.toString(keys), Settings.REEL_NO_LONG_PRESS_MENU.key, keys[keys.length - 3]);
        assertFalse(Settings.REEL_LONG_PRESS_SLIDE.get());
        assertFalse("it takes effect on the next long press, so no restart prompt", Settings.REEL_LONG_PRESS_SLIDE.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_LONG_PRESS_SLIDE.key));
        try {
            Settings.REEL_LONG_PRESS_SLIDE.save(true);
            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertFalse(Settings.REEL_LONG_PRESS_SLIDE.get());
            assertTrue(Settings.REEL_LONG_PRESS_SLIDE.savedValue());
        } finally {
            Settings.REEL_LONG_PRESS_SLIDE.resetToDefault();
        }
    }
    /** #1185: Captions when the sound is off is the last row under Reels, right after Slide onto the long press menu, starts off, is kept in a backup and answers off while paused. */
    @Test public void theMutedCaptionsSwitchIsTheLastRowUnderReels() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_TAP_AND_VOLUME, PatchFamily.REEL_DOWNLOAD));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.REEL_CAPTIONS_WHEN_MUTED.key);
        assertNotNull(row);
        assertEquals("Captions when the sound is off", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().startsWith("Shows Instagram's captions on reels and feed videos"));
        PreferenceGroup reels = row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        String[] keys = new String[reels.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = reels.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.REEL_CAPTIONS_WHEN_MUTED.key, keys[keys.length - 1]);
        assertEquals(Arrays.toString(keys), Settings.REEL_LONG_PRESS_SLIDE.key, keys[keys.length - 2]);
        assertFalse(Settings.REEL_CAPTIONS_WHEN_MUTED.get());
        assertFalse("Instagram reads it as it lays a reel out, so no restart prompt", Settings.REEL_CAPTIONS_WHEN_MUTED.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_CAPTIONS_WHEN_MUTED.key));
        try {
            Settings.REEL_CAPTIONS_WHEN_MUTED.save(true);
            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertFalse(Settings.REEL_CAPTIONS_WHEN_MUTED.get());
            assertTrue(Settings.REEL_CAPTIONS_WHEN_MUTED.savedValue());
        } finally {
            Settings.REEL_CAPTIONS_WHEN_MUTED.resetToDefault();
        }
    }
}
