/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.Preference;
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

/**
 * Hide stories you've muted (#977) and Hide stories from business and creator accounts (#940):
 * Stories rows right below Hide stories you've watched that start off, are kept in a backup and
 * answer off while paused.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class TrayAccountsSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.HIDE_MUTED_STORIES.resetToDefault();
        Settings.HIDE_PAGE_STORIES.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        Settings.SIGN_IN_NOTICE_HIDDEN.save(true);
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.HIDE_MUTED_STORIES.resetToDefault();
        Settings.HIDE_PAGE_STORIES.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.SIGN_IN_NOTICE_HIDDEN.resetToDefault();
    }
    private void open(EnumSet<PatchFamily> build) throws Exception {
        PatchFamily.inBuildForTests = build;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }

    @Test public void bothSwitchesFollowTheWatchedSwitchAndStartOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORIES_TRAY));
        Preference muted = page.getPreferenceScreen().findPreference(Settings.HIDE_MUTED_STORIES.key);
        Preference pages = page.getPreferenceScreen().findPreference(Settings.HIDE_PAGE_STORIES.key);
        assertNotNull(muted);
        assertNotNull(pages);
        assertEquals("Hide stories you've muted", muted.getTitle().toString());
        assertEquals("Hide stories from business and creator accounts", pages.getTitle().toString());
        assertEquals("Stories", ((PreferenceGroup) muted.getParent()).getTitle().toString());
        PreferenceGroup stories = muted.getParent();
        String[] keys = new String[stories.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = stories.getPreference(i).getKey();
        int at = Arrays.asList(keys).indexOf(Settings.HIDE_MUTED_STORIES.key);
        assertEquals(Arrays.toString(keys), Settings.HIDE_WATCHED_STORIES.key, keys[at - 1]);
        assertEquals(Arrays.toString(keys), Settings.HIDE_PAGE_STORIES.key, keys[at + 1]);
        for (app.hushgram.extension.shared.settings.BooleanSetting setting
                : Arrays.asList(Settings.HIDE_MUTED_STORIES, Settings.HIDE_PAGE_STORIES)) {
            assertFalse(setting.get());
            assertTrue(PatchFamily.STORIES_TRAY.switches.contains(setting));
            assertTrue(ConfigurationBackup.eligible().containsKey(setting.key));
        }
    }

    @Test public void savedSwitchesAnswerOffWhilePaused() throws Exception {
        open(EnumSet.of(PatchFamily.STORIES_TRAY));
        Settings.HIDE_MUTED_STORIES.save(true);
        Settings.HIDE_PAGE_STORIES.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.HIDE_MUTED_STORIES.get());
        assertFalse(Settings.HIDE_PAGE_STORIES.get());
        assertTrue(Settings.HIDE_MUTED_STORIES.savedValue());
    }

    @Test public void missingPatchHasNoSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_LOOP));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_MUTED_STORIES.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_PAGE_STORIES.key));
    }
}
