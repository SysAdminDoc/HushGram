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

/**
 * Swipe through liked reels' switch (#1143): under Reels right after Swipe through saved reels, off
 * to start, off while paused, found by "likes".
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class LikedReelsSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.SWIPE_LIKED_REELS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.SWIPE_LIKED_REELS.resetToDefault();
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
        open(EnumSet.of(PatchFamily.REEL_SCROLLING, PatchFamily.SAVED_REELS_SWIPE));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SWIPE_LIKED_REELS.key));
    }
    @Test public void switchStartsOffUnderReelsAfterSavedReelsAndHonorsPause() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_SCROLLING, PatchFamily.SAVED_REELS_SWIPE, PatchFamily.LIKED_REELS_SWIPE,
                PatchFamily.SWIPE_TO_PROFILE));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SWIPE_LIKED_REELS.key);
        assertNotNull(row);
        assertEquals("Swipe through liked reels", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().contains("from Likes"));
        PreferenceGroup reels = row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        Preference saved = page.getPreferenceScreen().findPreference(Settings.SWIPE_SAVED_REELS.key);
        assertSame("beside Swipe through saved reels", reels, saved.getParent());
        int at = -1;
        for (int i = 0; i < reels.getPreferenceCount(); i++) if (reels.getPreference(i) == saved) at = i;
        assertTrue("saved reels is in Reels", at >= 0);
        assertSame("right after it", row, reels.getPreference(at + 1));
        assertFalse(row.isChecked());
        assertFalse(Settings.SWIPE_LIKED_REELS.get());
        assertFalse("read on each open, so no restart", Settings.SWIPE_LIKED_REELS.rebootApp);
        assertEquals(Collections.singletonList(Settings.SWIPE_LIKED_REELS), PatchFamily.LIKED_REELS_SWIPE.switches);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SWIPE_LIKED_REELS.key));
        assertTrue("Meta sees the list viewer's request", MetaSees.KEYS.contains(Settings.SWIPE_LIKED_REELS.key));

        Settings.SWIPE_LIKED_REELS.save(true);
        assertTrue(Settings.SWIPE_LIKED_REELS.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.SWIPE_LIKED_REELS.get());
        assertTrue(Settings.SWIPE_LIKED_REELS.savedValue());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertTrue(Settings.SWIPE_LIKED_REELS.get());
    }
    @Test public void aloneItStillGetsReels() throws Exception {
        open(EnumSet.of(PatchFamily.LIKED_REELS_SWIPE));
        Preference row = page.getPreferenceScreen().findPreference(Settings.SWIPE_LIKED_REELS.key);
        assertNotNull(row);
        assertEquals("Reels", row.getParent().getTitle().toString());
    }
    @Test public void searchFindsItByLikesAndLiked() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_SCROLLING, PatchFamily.LIKED_REELS_SWIPE));
        Preference row = page.getPreferenceScreen().findPreference(Settings.SWIPE_LIKED_REELS.key);
        page.searchSettings("likes");
        assertNotNull("likes finds it", row.getParent());
        page.searchSettings("liked");
        assertNotNull("liked finds it", row.getParent());
        page.searchSettings("heart");
        assertNotNull("heart finds it", row.getParent());
        page.searchSettings("burn-in");
        assertNull(row.getParent());
        page.searchSettings("");
        assertNotNull(row.getParent());
    }
}
