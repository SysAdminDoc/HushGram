/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.SwitchPreference;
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
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Hide videos, Hide photos, Hide carousels, Hide posts you've liked and Hide posts from business and creator accounts: in Feed with Hide suggested posts, off to start, and off while paused. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class FeedTypeSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    /** A method, not a static field, so the settings load once the rule has given them a context. */
    private static BooleanSetting[] switches() {
        return new BooleanSetting[] {Settings.HIDE_FEED_VIDEOS, Settings.HIDE_FEED_PHOTOS, Settings.HIDE_FEED_CAROUSELS,
                Settings.HIDE_FEED_LIKED, Settings.HIDE_FEED_PROFESSIONAL, Settings.HIDE_OLD_HOME_POSTS};
    }
    private static final String[] TITLES = {"Hide videos", "Hide photos", "Hide carousels", "Hide posts you've liked",
            "Hide posts from business and creator accounts", "Hide older posts"};
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        for (BooleanSetting setting : switches()) setting.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        PatchFamily.feedTypesForTests = null;
        PatchFamily.professionalForTests = null;
        PatchFamily.homePostAgeForTests = null;
        Settings.HOME_POST_MAX_DAYS.resetToDefault();
        for (BooleanSetting setting : switches()) setting.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(boolean installed) throws Exception {
        PatchFamily.inBuildForTests = installed ? EnumSet.of(PatchFamily.FEED_SUGGESTIONS) : EnumSet.noneOf(PatchFamily.class);
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    @Test public void missingPatchHasNoTypeSwitches() throws Exception {
        open(false);
        for (BooleanSetting setting : switches()) {
            assertNull(setting.key, page.getPreferenceScreen().findPreference(setting.key));
            assertFalse(setting.key, setting.get());
        }
    }
    @Test public void typeSwitchesStartOffPersistAndHonorPause() throws Exception {
        open(true);
        for (int i = 0; i < switches().length; i++) {
            SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(switches()[i].key);
            assertNotNull(switches()[i].key, row);
            assertEquals(TITLES[i], row.getTitle().toString());
            assertFalse(row.isChecked());
            assertTrue(PatchFamily.FEED_SUGGESTIONS.switches.contains(switches()[i]));
        }
        Settings.HIDE_FEED_VIDEOS.save(true);
        assertTrue(Settings.HIDE_FEED_VIDEOS.savedValue());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.HIDE_FEED_VIDEOS.get());
        assertTrue(Settings.HIDE_FEED_VIDEOS.savedValue());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertTrue(Settings.HIDE_FEED_VIDEOS.get());
    }
    @Test public void aBuildWhoseHomeReadsMovedKeepsTheSuggestionSwitchesWithoutTheTypes() throws Exception {
        PatchFamily.feedTypesForTests = false;
        open(true);
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_SUGGESTED_POSTS.key));
        for (BooleanSetting setting : switches()) assertNull(setting.key, page.getPreferenceScreen().findPreference(setting.key));
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.FEED_SUGGESTIONS), false);
        assertTrue(report.toString(), report.contains(
                "  Hide videos, Hide photos, Hide carousels, Hide posts you've liked, Hide posts from business and "
                        + "creator accounts and Hidden accounts: not in this build (Home's feed or a post's details didn't match)"));
    }
    @Test public void aBuildWhoseAccountTypeMovedKeepsTheOtherTypeSwitches() throws Exception {
        PatchFamily.professionalForTests = false;
        open(true);
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_FEED_PROFESSIONAL.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_FEED_LIKED.key));
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.FEED_SUGGESTIONS), false);
        assertTrue(report.toString(), report.contains(
                "  Hide posts from business and creator accounts: not in this build (an account's type didn't match)"));
    }
    /** Hide older posts (#1047): its days slider sits under it, a week to start, read at each post and kept in a backup. */
    @Test public void hideOlderPostsHasItsDaysSlider() throws Exception {
        open(true);
        Object found = page.getPreferenceScreen().findPreference(Settings.HOME_POST_MAX_DAYS.key);
        assertTrue(String.valueOf(found), found instanceof HushgramPreferenceFragment.SliderRow);
        assertEquals("Oldest post", ((HushgramPreferenceFragment.SliderRow) found).getTitle().toString());
        assertEquals(7, (int) Settings.HOME_POST_MAX_DAYS.defaultValue);
        assertFalse("read at each post", Settings.HOME_POST_MAX_DAYS.rebootApp);
        Settings.HOME_POST_MAX_DAYS.save(99);
        assertEquals("a month at most", 30, (int) Settings.HOME_POST_MAX_DAYS.get());
        Settings.HOME_POST_MAX_DAYS.save(0);
        assertEquals("a day at least", 1, (int) Settings.HOME_POST_MAX_DAYS.get());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HOME_POST_MAX_DAYS.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_OLD_HOME_POSTS.key));
    }

    @Test public void aBuildWhosePostDateMovedKeepsTheOtherTypeSwitches() throws Exception {
        PatchFamily.homePostAgeForTests = false;
        open(true);
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_OLD_HOME_POSTS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HOME_POST_MAX_DAYS.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_FEED_PROFESSIONAL.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.HOME_POST_MAX_DAYS.key));
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.FEED_SUGGESTIONS), false);
        assertTrue(report.toString(), report.contains("  Hide older posts: not in this build (a post's date didn't match)"));
    }

    @Test public void aBuildFilteringByTypeReportsNothingMissing() throws Exception {
        open(true);
        assertTrue(PatchFamily.feedTypesInBuild());
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.FEED_SUGGESTIONS), false);
        for (String line : report) assertFalse(line, line.contains("not in this build ("));
    }
}
