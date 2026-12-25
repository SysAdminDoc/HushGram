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
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Speed button on feed videos (#976): a Feed row right before Hold for 2x on feed videos, off to start, with its own
 * switch, kept in a backup, and gone from a build whose patch went in without it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class FeedSpeedButtonSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.FEED_SPEED_BUTTON.resetToDefault();
        Settings.HOLD_FEED_VIDEO_FAST.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        PatchFamily.feedSpeedButtonForTests = null;
        Settings.FEED_SPEED_BUTTON.resetToDefault();
        Settings.HOLD_FEED_VIDEO_FAST.resetToDefault();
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
    @Test public void theRowSitsRightBeforeHoldFor2xAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.FEED_HOLD_FAST));
        Preference row = page.getPreferenceScreen().findPreference(Settings.FEED_SPEED_BUTTON.key);
        assertNotNull(row);
        assertEquals("Speed button on feed videos", row.getTitle().toString());
        assertEquals("Puts a speed icon next to the sound button on a feed video. Tap it to pick a speed from 0.5x to 3x. "
                + "The next video plays at normal speed.", row.getSummary().toString());
        assertEquals("Feed", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(((SwitchPreference) row).isChecked());
        assertFalse(Settings.FEED_SPEED_BUTTON.defaultValue);
        assertTrue("its own switch, on with Hold for 2x off", row.isEnabled());
        assertTrue(Settings.FEED_SPEED_BUTTON.getParentSettings().isEmpty());
        PreferenceGroup feed = row.getParent();
        String[] keys = new String[feed.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = feed.getPreference(i).getKey();
        int at = Arrays.asList(keys).indexOf(Settings.FEED_SPEED_BUTTON.key);
        assertEquals(Arrays.toString(keys), Settings.HOLD_FEED_VIDEO_FAST.key, keys[at + 1]);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FEED_SPEED_BUTTON.key));
        assertFalse("not one of the hold's switches", PatchFamily.FEED_HOLD_FAST.switches.contains(Settings.FEED_SPEED_BUTTON));
    }
    @Test public void aBuildWhosePatchWentInWithoutTheButtonHasNoRow() throws Exception {
        PatchFamily.feedSpeedButtonForTests = false;
        open(EnumSet.of(PatchFamily.FEED_HOLD_FAST));
        assertNull(page.getPreferenceScreen().findPreference(Settings.FEED_SPEED_BUTTON.key));
        assertNotNull("Hold for 2x stays", page.getPreferenceScreen().findPreference(Settings.HOLD_FEED_VIDEO_FAST.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.FEED_SPEED_BUTTON.key));
    }
    @Test public void missingPatchHasNoRow() throws Exception {
        open(EnumSet.of(PatchFamily.FEED_TAP_PAUSE));
        assertNull(page.getPreferenceScreen().findPreference(Settings.FEED_SPEED_BUTTON.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.FEED_SPEED_BUTTON.key));
    }
}
