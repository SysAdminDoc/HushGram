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

/**
 * Seek bar on stories (#355): a Stories switch that starts off, after Thicker story progress bar's
 * rows and before Stop Story auto-advance, kept in a backup, and off while paused.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class StorySeekBarSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.STORY_SEEK_BAR.resetToDefault();
        Settings.STORY_SCRUBBER.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.STORY_SEEK_BAR.resetToDefault();
        Settings.STORY_SCRUBBER.resetToDefault();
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
    @Test public void theSwitchSitsUnderStoriesAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_PROGRESS_BAR, PatchFamily.STORY_SEEK_BAR, PatchFamily.STORY_AUTO_ADVANCE));
        Preference row = page.getPreferenceScreen().findPreference(Settings.STORY_SEEK_BAR.key);
        assertNotNull(row);
        assertEquals("Seek bar on stories", row.getTitle().toString());
        assertEquals("Shows a bar near the bottom of a video story. Drag it to jump to any point in the video. "
                + "Photos don't get one.", row.getSummary().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(((SwitchPreference) row).isChecked());
        assertFalse(Settings.STORY_SEEK_BAR.get());
        PreferenceGroup stories = row.getParent();
        String[] keys = new String[stories.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = stories.getPreference(i).getKey();
        int at = Arrays.asList(keys).indexOf(Settings.STORY_SEEK_BAR.key);
        assertEquals(Arrays.toString(keys), Settings.STORY_BAR_THICKNESS.key, keys[at - 1]);
        assertEquals("its look right under it", Settings.STORY_SEEK_BAR_LOOK.key, keys[at + 1]);
        assertEquals("then its position (#636)", Settings.STORY_SEEK_BAR_POSITION.key, keys[at + 2]);
        assertEquals("then its time (#784)", Settings.STORY_SEEK_TIME.key, keys[at + 3]);
        assertEquals("and the time left", Settings.STORY_SEEK_TIME_LEFT.key, keys[at + 4]);
        assertEquals("then Scrub through stories (#1000)", Settings.STORY_SCRUBBER.key, keys[at + 5]);
        assertEquals(Arrays.toString(keys), Settings.BLOCK_STORY_AUTO_ADVANCE.key, keys[at + 6]);
        Preference time = stories.getPreference(at + 3);
        assertEquals("Time on the seek bar", time.getTitle().toString());
        assertEquals("Shows the time played and the story's length at the start of its seek bar, like 0:03 / 0:15. "
                + "Tap the time to see the time left instead.", time.getSummary().toString());
        assertFalse(((SwitchPreference) time).isChecked());

        ((SwitchPreference) row).setChecked(true);
        assertTrue(Settings.STORY_SEEK_BAR.get());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_SEEK_BAR.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_SEEK_TIME.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_SEEK_TIME_LEFT.key));
    }
    @Test public void aSavedSwitchAnswersOffWhilePaused() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SEEK_BAR));
        Settings.STORY_SEEK_BAR.save(true);
        assertTrue(Settings.STORY_SEEK_BAR.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.STORY_SEEK_BAR.get());
        assertTrue(Settings.STORY_SEEK_BAR.savedValue());
    }
    /** Scrub through stories (#1000): its own switch, off to start, not greyed by the seek bar's, and off while paused. */
    @Test public void theScrubberSwitchStandsOnItsOwnAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SEEK_BAR));
        Preference row = page.getPreferenceScreen().findPreference(Settings.STORY_SCRUBBER.key);
        assertNotNull(row);
        assertEquals("Scrub through stories", row.getTitle().toString());
        assertEquals("Lets you slide along the bottom of someone's stories to move between them, the way highlights "
                + "already work. It shows from the next story you open.", row.getSummary().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(((SwitchPreference) row).isChecked());
        assertFalse(Settings.STORY_SCRUBBER.get());
        assertFalse("the seek bar is off", Settings.STORY_SEEK_BAR.get());
        assertTrue("so the scrubber's row doesn't wait on it", row.isEnabled());

        ((SwitchPreference) row).setChecked(true);
        assertTrue(Settings.STORY_SCRUBBER.get());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_SCRUBBER.key));
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.STORY_SCRUBBER.get());
        assertTrue(Settings.STORY_SCRUBBER.savedValue());
    }
    @Test public void missingPatchHasNeitherRowNorBackupKey() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_PROGRESS_BAR));
        assertNull(page.getPreferenceScreen().findPreference(Settings.STORY_SEEK_BAR.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.STORY_SEEK_BAR.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.STORY_SCRUBBER.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.STORY_SCRUBBER.key));
    }
}
