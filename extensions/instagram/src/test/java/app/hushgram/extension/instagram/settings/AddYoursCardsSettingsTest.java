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

/** Hide Add Yours cards between stories: a Stories row that starts off, follows Hide Suggested for you between stories, is kept in a backup and answers off while paused. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class AddYoursCardsSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.HIDE_ADD_YOURS_CARDS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.HIDE_ADD_YOURS_CARDS.resetToDefault();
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
    @Test public void theSwitchIsUnderStoriesAfterTheSuggestionsAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORIES_TRAY));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.HIDE_ADD_YOURS_CARDS.key);
        assertNotNull(row);
        assertEquals("Hide Add Yours cards between stories", row.getTitle().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(Settings.HIDE_ADD_YOURS_CARDS.get());
        PreferenceGroup stories = row.getParent();
        String[] keys = new String[stories.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = stories.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.HIDE_STORY_SUGGESTIONS.key, keys[Arrays.asList(keys).indexOf(Settings.HIDE_ADD_YOURS_CARDS.key) - 1]);
        assertTrue(PatchFamily.STORIES_TRAY.switches.contains(Settings.HIDE_ADD_YOURS_CARDS));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_ADD_YOURS_CARDS.key));
    }
    @Test public void aSavedSwitchAnswersOffWhilePaused() throws Exception {
        open(EnumSet.of(PatchFamily.STORIES_TRAY));
        Settings.HIDE_ADD_YOURS_CARDS.save(true);
        assertTrue(Settings.HIDE_ADD_YOURS_CARDS.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.HIDE_ADD_YOURS_CARDS.get());
        assertTrue(Settings.HIDE_ADD_YOURS_CARDS.savedValue());
    }
    /** Hide lives in the Stories tray (#886) sits right below Hide memories and recaps and starts off. */
    @Test public void theLiveSwitchIsUnderStoriesAfterTheRecapsAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORIES_TRAY));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.HIDE_TRAY_LIVE.key);
        assertNotNull(row);
        assertEquals("Hide lives in the Stories tray", row.getTitle().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(Settings.HIDE_TRAY_LIVE.get());
        PreferenceGroup stories = row.getParent();
        String[] keys = new String[stories.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = stories.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.HIDE_STORY_RECAPS.key, keys[Arrays.asList(keys).indexOf(Settings.HIDE_TRAY_LIVE.key) - 1]);
        assertTrue(PatchFamily.STORIES_TRAY.switches.contains(Settings.HIDE_TRAY_LIVE));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_TRAY_LIVE.key));
    }
    /** Hide stories you've watched (#940) sits right below Hide lives in the Stories tray and starts off. */
    @Test public void theWatchedSwitchIsUnderStoriesAfterTheLivesAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORIES_TRAY));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.HIDE_WATCHED_STORIES.key);
        assertNotNull(row);
        assertEquals("Hide stories you've watched", row.getTitle().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(Settings.HIDE_WATCHED_STORIES.get());
        PreferenceGroup stories = row.getParent();
        String[] keys = new String[stories.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = stories.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.HIDE_TRAY_LIVE.key, keys[Arrays.asList(keys).indexOf(Settings.HIDE_WATCHED_STORIES.key) - 1]);
        assertTrue(PatchFamily.STORIES_TRAY.switches.contains(Settings.HIDE_WATCHED_STORIES));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_WATCHED_STORIES.key));
    }
    @Test public void missingPatchHasNoSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_LOOP));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_ADD_YOURS_CARDS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_TRAY_LIVE.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_WATCHED_STORIES.key));
    }
}
