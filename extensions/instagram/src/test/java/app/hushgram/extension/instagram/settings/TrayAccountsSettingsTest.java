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
import java.util.List;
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
 * Stories rows right below Hide stories you've watched that start off, are kept in a backup,
 * answer off while paused, and aren't offered when the patch went in without their reader.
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
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        PatchFamily.trayMutedForTests = null;
        PatchFamily.trayPagesForTests = null;
        Settings.HIDE_MUTED_STORIES.resetToDefault();
        Settings.HIDE_PAGE_STORIES.resetToDefault();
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

    /** A build whose muted flag didn't match keeps the other switch and offers no muted switch that does nothing. */
    @Test public void aBuildWithoutTheMutedReaderHasNoMutedSwitchAndSaysSo() throws Exception {
        PatchFamily.trayMutedForTests = false;
        open(EnumSet.of(PatchFamily.STORIES_TRAY));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_MUTED_STORIES.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_PAGE_STORIES.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_WATCHED_STORIES.key));
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.STORIES_TRAY), false);
        assertTrue(report.toString(), report.contains(MUTED_MISSING));
        assertFalse(report.toString(), report.contains(PAGES_MISSING));
    }

    /** A build whose account type didn't match keeps the muted switch and offers no page switch that does nothing. */
    @Test public void aBuildWithoutTheAccountTypeReaderHasNoPageSwitchAndSaysSo() throws Exception {
        PatchFamily.trayPagesForTests = false;
        open(EnumSet.of(PatchFamily.STORIES_TRAY));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_PAGE_STORIES.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_MUTED_STORIES.key));
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.STORIES_TRAY), false);
        assertTrue(report.toString(), report.contains(PAGES_MISSING));
        assertFalse(report.toString(), report.contains(MUTED_MISSING));
    }

    @Test public void aBuildWithBothReadersReportsNothingMissing() throws Exception {
        open(EnumSet.of(PatchFamily.STORIES_TRAY));
        assertTrue(PatchFamily.trayMutedInBuild());
        assertTrue(PatchFamily.trayPagesInBuild());
        for (String line : PatchFamily.reportLines(EnumSet.of(PatchFamily.STORIES_TRAY), false)) {
            assertFalse(line, line.contains("not in this build ("));
        }
    }

    private static final String MUTED_MISSING =
            "  Hide stories you've muted: not in this build (the tray's muted flag didn't match)";
    private static final String PAGES_MISSING =
            "  Hide stories from business and creator accounts: not in this build (a story owner's account type didn't match)";

    @Test public void missingPatchHasNoSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_LOOP));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_MUTED_STORIES.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_PAGE_STORIES.key));
    }
}
