/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.Preference;
import android.preference.SwitchPreference;
import java.util.Collections;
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

/** Swipe through saved reels' switch (#983): under Reels, off to start, off while paused, found by "collection". */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class SavedReelsSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.SWIPE_SAVED_REELS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.SWIPE_SAVED_REELS.resetToDefault();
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
    @Test public void missingPatchHasNoSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_SCROLLING, PatchFamily.SWIPE_TO_PROFILE));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SWIPE_SAVED_REELS.key));
    }
    @Test public void switchStartsOffUnderReelsAndHonorsPause() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_SCROLLING, PatchFamily.SAVED_REELS_SWIPE, PatchFamily.SWIPE_TO_PROFILE));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SWIPE_SAVED_REELS.key);
        assertNotNull(row);
        assertEquals("Swipe through saved reels", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().contains("Watch more reels"));
        assertEquals("Reels", row.getParent().getTitle().toString());
        assertFalse(row.isChecked());
        assertFalse(Settings.SWIPE_SAVED_REELS.get());
        assertFalse("read on each open, so no restart", Settings.SWIPE_SAVED_REELS.rebootApp);
        assertEquals(Collections.singletonList(Settings.SWIPE_SAVED_REELS), PatchFamily.SAVED_REELS_SWIPE.switches);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SWIPE_SAVED_REELS.key));

        Settings.SWIPE_SAVED_REELS.save(true);
        assertTrue(Settings.SWIPE_SAVED_REELS.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.SWIPE_SAVED_REELS.get());
        assertTrue(Settings.SWIPE_SAVED_REELS.savedValue());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertTrue(Settings.SWIPE_SAVED_REELS.get());
    }
    @Test public void aloneItStillGetsReels() throws Exception {
        open(EnumSet.of(PatchFamily.SAVED_REELS_SWIPE));
        Preference row = page.getPreferenceScreen().findPreference(Settings.SWIPE_SAVED_REELS.key);
        assertNotNull(row);
        assertEquals("Reels", row.getParent().getTitle().toString());
    }
    @Test public void searchFindsItBySavedAndCollection() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_SCROLLING, PatchFamily.SAVED_REELS_SWIPE));
        Preference row = page.getPreferenceScreen().findPreference(Settings.SWIPE_SAVED_REELS.key);
        page.searchSettings("collection");
        assertNotNull("collection finds it", row.getParent());
        page.searchSettings("saved");
        assertNotNull("saved finds it", row.getParent());
        page.searchSettings("burn-in");
        assertNull(row.getParent());
        page.searchSettings("");
        assertNotNull(row.getParent());
    }
}
