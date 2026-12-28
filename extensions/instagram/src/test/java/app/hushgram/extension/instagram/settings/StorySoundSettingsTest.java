/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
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
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Start stories with sound: a Stories row that starts off, follows Loop a story, is kept in a backup and answers off while paused. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class StorySoundSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.START_STORIES_WITH_SOUND.resetToDefault();
        Settings.START_STORIES_ON_SILENT.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.START_STORIES_WITH_SOUND.resetToDefault();
        Settings.START_STORIES_ON_SILENT.resetToDefault();
        Settings.SOUND_BUTTON_ON_STORIES.resetToDefault();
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
    @Test public void theSwitchIsUnderStoriesAfterLoopAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_LOOP, PatchFamily.STORY_SOUND));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.START_STORIES_WITH_SOUND.key);
        assertNotNull(row);
        assertEquals("Start stories with sound", row.getTitle().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(Settings.START_STORIES_WITH_SOUND.get());
        PreferenceGroup stories = row.getParent();
        String[] keys = new String[stories.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = stories.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.LOOP_STORIES.key, keys[Arrays.asList(keys).indexOf(Settings.START_STORIES_WITH_SOUND.key) - 1]);
        assertEquals("Start stories with sound", PatchFamily.STORY_SOUND.patchName);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.START_STORIES_WITH_SOUND.key));
    }
    /** Even on silent sits right under Start stories with sound, starts off, is kept in a backup and rides on its patch (#907). */
    @Test public void evenOnSilentSitsUnderTheSwitchAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SOUND));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.START_STORIES_ON_SILENT.key);
        assertNotNull(row);
        assertEquals("Even on silent", row.getTitle().toString());
        assertFalse(Settings.START_STORIES_ON_SILENT.get());
        PreferenceGroup stories = row.getParent();
        String[] keys = new String[stories.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = stories.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.START_STORIES_WITH_SOUND.key,
                keys[Arrays.asList(keys).indexOf(Settings.START_STORIES_ON_SILENT.key) - 1]);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.START_STORIES_ON_SILENT.key));
        assertEquals(Arrays.asList(Settings.START_STORIES_WITH_SOUND, Settings.START_STORIES_ON_SILENT,
                Settings.SOUND_BUTTON_ON_STORIES), PatchFamily.STORY_SOUND.switches);
    }
    /** Sound button on stories sits right under Even on silent, starts off and is kept in a backup (discussion #1278). */
    @Test public void theSoundButtonSitsUnderEvenOnSilentAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SOUND));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.SOUND_BUTTON_ON_STORIES.key);
        assertNotNull(row);
        assertEquals("Sound button on stories", row.getTitle().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(Settings.SOUND_BUTTON_ON_STORIES.get());
        PreferenceGroup stories = row.getParent();
        String[] keys = new String[stories.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = stories.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.START_STORIES_ON_SILENT.key,
                keys[Arrays.asList(keys).indexOf(Settings.SOUND_BUTTON_ON_STORIES.key) - 1]);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SOUND_BUTTON_ON_STORIES.key));
    }
    @Test public void aSavedSwitchAnswersOffWhilePaused() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SOUND));
        Settings.START_STORIES_WITH_SOUND.save(true);
        assertTrue(Settings.START_STORIES_WITH_SOUND.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.START_STORIES_WITH_SOUND.get());
        assertTrue(Settings.START_STORIES_WITH_SOUND.savedValue());
    }
    @Test public void missingPatchHasNoSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_LOOP));
        assertNull(page.getPreferenceScreen().findPreference(Settings.START_STORIES_WITH_SOUND.key));
    }
}
