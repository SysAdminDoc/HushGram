/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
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
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Stop story side taps (#887): a Stories row that starts off, follows Stop swipe up to reply, is kept in a backup and answers off while paused. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class StorySideTapsSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        resetTapSwitches();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        resetTapSwitches();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private static void resetTapSwitches() {
        Settings.STOP_STORY_SIDE_TAPS.resetToDefault();
        Settings.STORY_MIDDLE_TAP_PAUSE.resetToDefault();
        Settings.STORY_REEL_SHARE_PAUSE.resetToDefault();
        Settings.STORY_DOUBLE_TAP_SKIP.resetToDefault();
        Settings.STORY_DOUBLE_TAP_SKIP_SECONDS.resetToDefault();
        Settings.STORY_MOVE_BUTTONS.resetToDefault();
        Settings.STORY_FULL_REEL_MENU.resetToDefault();
    }
    private void open(EnumSet<PatchFamily> build) throws Exception {
        PatchFamily.inBuildForTests = build;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    @Test public void theSwitchIsUnderStoriesAfterSwipeReplyAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SWIPE_REPLY));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.STOP_STORY_SIDE_TAPS.key);
        assertNotNull(row);
        assertEquals("Stop story side taps", row.getTitle().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(row.isChecked());
        assertFalse(Settings.STOP_STORY_SIDE_TAPS.get());
        assertFalse("read at each tap, so no restart", Settings.STOP_STORY_SIDE_TAPS.rebootApp);
        PreferenceGroup stories = row.getParent();
        String[] keys = new String[stories.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = stories.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.STOP_STORY_SWIPE_REPLY.key,
                keys[Arrays.asList(keys).indexOf(Settings.STOP_STORY_SIDE_TAPS.key) - 1]);
        assertEquals("rides on the swipe reply patch", "Stop swipe up to reply", PatchFamily.STORY_SWIPE_REPLY.patchName);
        assertEquals(Arrays.asList(Settings.STOP_STORY_SWIPE_REPLY, Settings.STOP_STORY_SIDE_TAPS, Settings.STORY_MIDDLE_TAP_PAUSE,
                Settings.STORY_REEL_SHARE_PAUSE, Settings.STORY_DOUBLE_TAP_SKIP, Settings.STORY_MOVE_BUTTONS,
                Settings.STORY_FULL_REEL_MENU),
                PatchFamily.STORY_SWIPE_REPLY.switches);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STOP_STORY_SIDE_TAPS.key));
    }
    @Test public void aSavedSwitchPersistsAndAnswersOffWhilePaused() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SWIPE_REPLY));
        Settings.STOP_STORY_SIDE_TAPS.save(true);
        assertTrue(Settings.STOP_STORY_SIDE_TAPS.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.STOP_STORY_SIDE_TAPS.get());
        assertTrue(Settings.STOP_STORY_SIDE_TAPS.savedValue());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertTrue(Settings.STOP_STORY_SIDE_TAPS.get());
    }
    /** The tap switches that need Seek bar on stories (#887, #1067) follow side taps in order, start off and are kept in a backup. */
    @Test public void theTapSwitchesFollowSideTapsWithTheSeekBarAndStartOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SWIPE_REPLY, PatchFamily.STORY_SEEK_BAR));
        SwitchPreference middle = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.STORY_MIDDLE_TAP_PAUSE.key);
        SwitchPreference reel = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.STORY_REEL_SHARE_PAUSE.key);
        SwitchPreference skip = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.STORY_DOUBLE_TAP_SKIP.key);
        SwitchPreference buttons = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.STORY_MOVE_BUTTONS.key);
        assertNotNull(middle);
        assertNotNull(reel);
        assertNotNull(skip);
        assertNotNull(buttons);
        assertEquals("Tap the middle to pause", middle.getTitle().toString());
        assertEquals("Tap a shared reel to pause", reel.getTitle().toString());
        assertEquals("Double tap to skip on stories", skip.getTitle().toString());
        assertEquals("Previous and next story buttons", buttons.getTitle().toString());
        for (SwitchPreference row : Arrays.asList(middle, reel, skip, buttons)) {
            assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
            assertFalse(row.getTitle() + " starts off", row.isChecked());
        }
        PreferenceGroup stories = middle.getParent();
        String[] keys = new String[stories.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = stories.getPreference(i).getKey();
        int at = Arrays.asList(keys).indexOf(Settings.STOP_STORY_SIDE_TAPS.key);
        assertEquals(Arrays.toString(keys), Settings.STORY_MIDDLE_TAP_PAUSE.key, keys[at + 1]);
        assertEquals("right under the middle tap", Settings.STORY_REEL_SHARE_PAUSE.key, keys[at + 2]);
        assertEquals(Arrays.toString(keys), Settings.STORY_DOUBLE_TAP_SKIP.key, keys[at + 3]);
        assertEquals("the skip length right under it", Settings.STORY_DOUBLE_TAP_SKIP_SECONDS.key, keys[at + 4]);
        assertEquals(Arrays.toString(keys), Settings.STORY_MOVE_BUTTONS.key, keys[at + 5]);
        assertEquals(10, (int) Settings.STORY_DOUBLE_TAP_SKIP_SECONDS.get());
        for (String key : Arrays.asList(Settings.STORY_MIDDLE_TAP_PAUSE.key, Settings.STORY_REEL_SHARE_PAUSE.key, Settings.STORY_DOUBLE_TAP_SKIP.key,
                Settings.STORY_DOUBLE_TAP_SKIP_SECONDS.key, Settings.STORY_MOVE_BUTTONS.key)) {
            assertTrue(key, ConfigurationBackup.eligible().containsKey(key));
        }
    }
    /**
     * Watch full reel in the menu (#1067) needs the story menu of Download stories: with it the switch
     * follows the tap switches, starts off and is kept in a backup, and without it there's no switch.
     */
    @Test public void watchFullReelInTheMenuNeedsTheStoryMenu() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SWIPE_REPLY, PatchFamily.STORY_SEEK_BAR, PatchFamily.STORY_DOWNLOAD));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.STORY_FULL_REEL_MENU.key);
        assertNotNull(row);
        assertEquals("Watch full reel in the menu", row.getTitle().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(row.isChecked());
        PreferenceGroup stories = row.getParent();
        String[] keys = new String[stories.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = stories.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.STORY_MOVE_BUTTONS.key,
                keys[Arrays.asList(keys).indexOf(Settings.STORY_FULL_REEL_MENU.key) - 1]);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_FULL_REEL_MENU.key));
        controller.close();
        open(EnumSet.of(PatchFamily.STORY_SWIPE_REPLY, PatchFamily.STORY_SEEK_BAR));
        assertNull(page.getPreferenceScreen().findPreference(Settings.STORY_FULL_REEL_MENU.key));
    }
    /** Without Seek bar on stories there's no player to pause or skip, so only Stop story side taps shows. */
    @Test public void withoutTheSeekBarOnlySideTapsShows() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SWIPE_REPLY));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.STOP_STORY_SIDE_TAPS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.STORY_MIDDLE_TAP_PAUSE.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.STORY_REEL_SHARE_PAUSE.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.STORY_DOUBLE_TAP_SKIP.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.STORY_DOUBLE_TAP_SKIP_SECONDS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.STORY_MOVE_BUTTONS.key));
    }
    @Test public void missingPatchHasNoSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SOUND));
        assertNull(page.getPreferenceScreen().findPreference(Settings.STOP_STORY_SIDE_TAPS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.STOP_STORY_SWIPE_REPLY.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.START_STORIES_WITH_SOUND.key));
    }
}
