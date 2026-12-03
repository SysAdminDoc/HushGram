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

/**
 * Hide the Threads button's switches: Threads, Create (#254), the empty profile prompt (#762) and
 * Share profile (#253), under Profiles after Hide highlights, off to start, off while paused.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class ThreadsButtonSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.HIDE_THREADS_BUTTON.resetToDefault();
        Settings.HIDE_CREATE_BUTTON.resetToDefault();
        Settings.HIDE_SHARE_PROFILE_BUTTON.resetToDefault();
        Settings.HIDE_SUBSCRIBE_PROFILE_BUTTON.resetToDefault();
        Settings.HIDE_PROFILE_OVERFLOW_BUTTON.resetToDefault();
        Settings.HIDE_EMPTY_PROFILE_PROMPT.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.HIDE_THREADS_BUTTON.resetToDefault();
        Settings.HIDE_CREATE_BUTTON.resetToDefault();
        Settings.HIDE_SHARE_PROFILE_BUTTON.resetToDefault();
        Settings.HIDE_SUBSCRIBE_PROFILE_BUTTON.resetToDefault();
        Settings.HIDE_PROFILE_OVERFLOW_BUTTON.resetToDefault();
        Settings.HIDE_EMPTY_PROFILE_PROMPT.resetToDefault();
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
    @Test public void missingPatchHasNoThreadsSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_HIGHLIGHTS));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_THREADS_BUTTON.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_HIGHLIGHTS.key));
    }
    /** Without the other profile patches, Profiles still opens for Hide the Threads button alone. */
    @Test public void threadsAloneStillGetsProfiles() throws Exception {
        open(EnumSet.of(PatchFamily.THREADS_BUTTON));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_THREADS_BUTTON.key);
        assertNotNull(row);
        assertEquals("Profiles", row.getParent().getTitle().toString());
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_HIGHLIGHTS.key));
    }
    @Test public void threadsSwitchStartsOffUnderProfilesPersistsAndHonorsPause() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_HIGHLIGHTS, PatchFamily.THREADS_BUTTON));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_THREADS_BUTTON.key);
        assertNotNull(row);
        assertEquals("Hide the Threads button", row.getTitle().toString());
        assertEquals("Takes the Threads button off the top of profiles, yours included. The menu and the other "
                + "buttons stay where they were.", row.getSummary().toString());
        PreferenceGroup profiles = row.getParent();
        assertEquals("Profiles", profiles.getTitle().toString());
        String[] keys = new String[profiles.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = profiles.getPreference(i).getKey();
        assertEquals(Arrays.asList(Settings.HIDE_HIGHLIGHTS.key, Settings.HIDE_THREADS_BUTTON.key,
                Settings.HIDE_CREATE_BUTTON.key, Settings.HIDE_EMPTY_PROFILE_PROMPT.key, Settings.HIDE_SHARE_PROFILE_BUTTON.key,
                Settings.HIDE_SUBSCRIBE_PROFILE_BUTTON.key, Settings.HIDE_PROFILE_OVERFLOW_BUTTON.key), Arrays.asList(keys));
        assertFalse(row.isChecked());
        assertFalse(Settings.HIDE_THREADS_BUTTON.get());
        assertEquals(Arrays.asList(Settings.HIDE_THREADS_BUTTON, Settings.HIDE_CREATE_BUTTON,
                Settings.HIDE_SHARE_PROFILE_BUTTON, Settings.HIDE_SUBSCRIBE_PROFILE_BUTTON,
                Settings.HIDE_PROFILE_OVERFLOW_BUTTON, Settings.HIDE_EMPTY_PROFILE_PROMPT), PatchFamily.THREADS_BUTTON.switches);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_THREADS_BUTTON.key));

        Settings.HIDE_THREADS_BUTTON.save(true);
        assertTrue(Settings.HIDE_THREADS_BUTTON.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.HIDE_THREADS_BUTTON.get());
        assertTrue(Settings.HIDE_THREADS_BUTTON.savedValue());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertTrue(Settings.HIDE_THREADS_BUTTON.get());
    }
    @Test public void createAndShareSwitchesStartOffAndHonorPause() throws Exception {
        open(EnumSet.of(PatchFamily.THREADS_BUTTON));
        SwitchPreference create = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_CREATE_BUTTON.key);
        SwitchPreference share = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_SHARE_PROFILE_BUTTON.key);
        assertEquals("Hide the Create button", create.getTitle().toString());
        assertEquals("Takes the plus for new posts off the top of your own profile. The other buttons stay "
                + "where they were.", create.getSummary().toString());
        assertEquals("Hide Share profile", share.getTitle().toString());
        assertEquals("Takes the Share profile button off your profile, and Edit profile stretches to fill the "
                + "space.", share.getSummary().toString());
        SwitchPreference subscribe = (SwitchPreference) page.getPreferenceScreen()
                .findPreference(Settings.HIDE_SUBSCRIBE_PROFILE_BUTTON.key);
        SwitchPreference arrow = (SwitchPreference) page.getPreferenceScreen()
                .findPreference(Settings.HIDE_PROFILE_OVERFLOW_BUTTON.key);
        assertEquals("Hide Subscribe on profiles", subscribe.getTitle().toString());
        assertEquals("Takes the Subscribe button off creators' profiles, and the other buttons stretch to fill "
                + "the space.", subscribe.getSummary().toString());
        assertEquals("Hide the arrow at the end of the buttons", arrow.getTitle().toString());
        assertEquals("Takes the arrow off the end of a profile's row of buttons, along with the menu it opens, "
                + "and the other buttons stretch to fill the space.", arrow.getSummary().toString());
        SwitchPreference prompt = (SwitchPreference) page.getPreferenceScreen()
                .findPreference(Settings.HIDE_EMPTY_PROFILE_PROMPT.key);
        assertEquals("Hide the empty profile prompt", prompt.getTitle().toString());
        assertEquals("Takes the big prompt for your first post off your own profile while it has no posts. Other "
                + "people's profiles stay as they are.", prompt.getSummary().toString());
        assertSame(create.getParent(), prompt.getParent());
        assertEquals(create.getOrder() + 1, prompt.getOrder());
        assertFalse(create.isChecked());
        assertFalse(share.isChecked());
        assertFalse(subscribe.isChecked());
        assertFalse(arrow.isChecked());
        assertFalse(prompt.isChecked());
        assertFalse("the grid reads the switch each time it decides, so no restart prompt",
                Settings.HIDE_EMPTY_PROFILE_PROMPT.rebootApp);
        for (app.hushgram.extension.shared.settings.BooleanSetting setting
                : Arrays.asList(Settings.HIDE_CREATE_BUTTON, Settings.HIDE_SHARE_PROFILE_BUTTON,
                        Settings.HIDE_SUBSCRIBE_PROFILE_BUTTON, Settings.HIDE_PROFILE_OVERFLOW_BUTTON,
                        Settings.HIDE_EMPTY_PROFILE_PROMPT)) {
            assertEquals(Boolean.FALSE, setting.defaultValue);
            assertTrue(ConfigurationBackup.eligible().containsKey(setting.key));
            setting.save(true);
            assertTrue(setting.get());
            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertFalse(setting.get());
            assertTrue(setting.savedValue());
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
        }
    }
}
