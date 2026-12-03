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
import app.hushgram.extension.shared.settings.PauseForTests;

/** Story header lines (#866): two more switches of Hide Follow on stories, right after its own, both off to start. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class StoryHeaderLinesSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.HIDE_STORY_CAMERA_CREDIT.resetToDefault();
        Settings.HIDE_STORY_APP_CREDIT.resetToDefault();
        Settings.HIDE_STORY_TRANSLATION.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(EnumSet<PatchFamily> build) throws Exception {
        PatchFamily.inBuildForTests = build;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    @Test public void missingPatchHasNoSwitches() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_TIME));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_STORY_CAMERA_CREDIT.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_STORY_TRANSLATION.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_STORY_APP_CREDIT.key));
    }
    @Test public void bothStartOffUnderStoriesAfterHideFollow() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_FOLLOW));
        SwitchPreference camera = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_STORY_CAMERA_CREDIT.key);
        SwitchPreference translation = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_STORY_TRANSLATION.key);
        assertEquals("Hide camera credits on stories", camera.getTitle().toString());
        assertEquals("Takes the line naming the camera tool or effect a story was made with, like Layout or "
                + "Boomerang, out from under the name. The story stays.", camera.getSummary().toString());
        assertEquals("Hide See translation on stories", translation.getTitle().toString());
        assertEquals("Takes the See translation line out from under a story's name. The story stays as it was posted.",
                translation.getSummary().toString());
        PreferenceGroup stories = camera.getParent();
        assertEquals("Stories", stories.getTitle().toString());
        String[] keys = new String[stories.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = stories.getPreference(i).getKey();
        int follow = Arrays.asList(keys).indexOf(Settings.HIDE_STORY_FOLLOW.key);
        assertTrue(Arrays.toString(keys), follow >= 0);
        assertEquals(Settings.HIDE_STORY_CAMERA_CREDIT.key, keys[follow + 1]);
        assertEquals(Settings.HIDE_STORY_APP_CREDIT.key, keys[follow + 2]);
        assertEquals(Settings.HIDE_STORY_TRANSLATION.key, keys[follow + 3]);
        assertFalse(camera.isChecked());
        assertFalse(translation.isChecked());
        assertFalse("each story's lines read the switch, so no restart prompt", Settings.HIDE_STORY_CAMERA_CREDIT.rebootApp);
        assertFalse(Settings.HIDE_STORY_TRANSLATION.rebootApp);
        assertEquals("they come with Hide Follow on stories",
                Arrays.asList(Settings.HIDE_STORY_FOLLOW, Settings.HIDE_STORY_CAMERA_CREDIT, Settings.HIDE_STORY_APP_CREDIT,
                        Settings.HIDE_STORY_TRANSLATION),
                PatchFamily.STORY_FOLLOW.switches);
        assertEquals("Hide Follow on stories", PatchFamily.STORY_FOLLOW.patchName);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_STORY_CAMERA_CREDIT.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_STORY_TRANSLATION.key));
    }

    /** #570: Made with Edits on a story, beside the camera credit, starting off. */
    @Test public void theAppCreditStartsOffBesideTheCameraCredit() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_FOLLOW));
        SwitchPreference app = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_STORY_APP_CREDIT.key);
        assertEquals("Hide app credits on stories", app.getTitle().toString());
        assertEquals("Takes the line naming the app a story was made with, like Made with Edits, off the story. "
                + "The story stays.", app.getSummary().toString());
        assertEquals("Stories", app.getParent().getTitle().toString());
        assertFalse(app.isChecked());
        assertFalse(Settings.HIDE_STORY_APP_CREDIT.get());
        assertEquals("hushgram_hide_story_app_credit", Settings.HIDE_STORY_APP_CREDIT.key);
        assertFalse("each story's lines read the switch, so no restart prompt", Settings.HIDE_STORY_APP_CREDIT.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_STORY_APP_CREDIT.key));
    }
}
