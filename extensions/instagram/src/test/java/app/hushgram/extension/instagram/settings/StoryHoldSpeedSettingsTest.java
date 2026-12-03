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
 * Hold for 2x on video stories (#967): a Stories switch right after the speed rows that starts off,
 * belongs to Speed button on stories, is kept in a backup, answers off while paused, and isn't offered
 * when the patch went in without its hold hooks.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class StoryHoldSpeedSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.HOLD_STORY_FAST.resetToDefault();
        Settings.HOLD_STORY_FAST_SIDES.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        PatchFamily.storyHoldSpeedForTests = null;
        Settings.HOLD_STORY_FAST.resetToDefault();
        Settings.HOLD_STORY_FAST_SIDES.resetToDefault();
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
    @Test public void theSwitchFollowsTheSpeedRowsAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SPEED, PatchFamily.STORY_DOWNLOAD, PatchFamily.STORY_AUTO_ADVANCE));
        Preference row = page.getPreferenceScreen().findPreference(Settings.HOLD_STORY_FAST.key);
        assertNotNull(row);
        assertEquals("Hold for 2x on video stories", row.getTitle().toString());
        assertEquals("Press and hold a video story to play it at 2x instead of pausing it. Let go and it goes "
                + "back to the speed it was playing at. Photos and ads still pause.", row.getSummary().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(((SwitchPreference) row).isChecked());
        assertEquals(Boolean.FALSE, Settings.HOLD_STORY_FAST.defaultValue);
        PreferenceGroup stories = row.getParent();
        String[] keys = new String[stories.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = stories.getPreference(i).getKey();
        int at = Arrays.asList(keys).indexOf(Settings.HOLD_STORY_FAST.key);
        assertEquals(Arrays.toString(keys), Settings.STORY_SPEED_IN_MENU.key, keys[at - 1]);
        assertEquals(Arrays.toString(keys), Settings.STORY_SPEED_BUTTON.key, keys[at - 2]);
        assertEquals(Arrays.toString(keys), Settings.HOLD_STORY_FAST_SIDES.key, keys[at + 1]);
        assertEquals(Arrays.toString(keys), Settings.BLOCK_STORY_AUTO_ADVANCE.key, keys[at + 2]);
        // It works on its own, without the speed button.
        assertTrue(row.isEnabled());

        ((SwitchPreference) row).setChecked(true);
        assertTrue(Settings.HOLD_STORY_FAST.get());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HOLD_STORY_FAST.key));
        assertTrue(PatchFamily.STORY_SPEED.switches.contains(Settings.HOLD_STORY_FAST));
    }
    /**
     * Only at the sides (#967) sits right under Hold for 2x on video stories, off, rests until that one
     * is on, belongs to Speed button on stories, goes in a backup and comes up for sides or edges.
     */
    @Test public void onlyAtTheSidesFollowsTheHoldSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SPEED, PatchFamily.STORY_AUTO_ADVANCE));
        Preference row = page.getPreferenceScreen().findPreference(Settings.HOLD_STORY_FAST_SIDES.key);
        assertNotNull(row);
        assertEquals("Only at the sides", row.getTitle().toString());
        assertEquals("Holding the left or right third plays at 2x. Holding the middle pauses the story, the way "
                + "Instagram does.", row.getSummary().toString());
        assertFalse(((SwitchPreference) row).isChecked());
        assertFalse("greyed out with Hold for 2x on video stories off", row.isEnabled());
        PreferenceGroup stories = row.getParent();
        String[] keys = new String[stories.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = stories.getPreference(i).getKey();
        int at = Arrays.asList(keys).indexOf(Settings.HOLD_STORY_FAST_SIDES.key);
        assertEquals(Arrays.toString(keys), Settings.HOLD_STORY_FAST.key, keys[at - 1]);
        assertEquals(Arrays.toString(keys), Settings.BLOCK_STORY_AUTO_ADVANCE.key, keys[at + 1]);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HOLD_STORY_FAST_SIDES.key));
        assertEquals(Arrays.asList(Settings.STORY_SPEED_BUTTON, Settings.STORY_SPEED_IN_MENU, Settings.HOLD_STORY_FAST,
                Settings.HOLD_STORY_FAST_SIDES), PatchFamily.STORY_SPEED.switches);
        for (String query : new String[]{"sides", "edges"}) {
            page.searchSettings(query);
            assertNotNull(query, row.getParent());
        }
        page.searchSettings("burn-in");
        assertNull(row.getParent());
        page.searchSettings("");
        controller.close();
        controller = null;

        Settings.HOLD_STORY_FAST.save(true);
        open(EnumSet.of(PatchFamily.STORY_SPEED));
        Preference on = page.getPreferenceScreen().findPreference(Settings.HOLD_STORY_FAST_SIDES.key);
        assertTrue("on with Hold for 2x on video stories on", on.isEnabled());
        ((SwitchPreference) on).setChecked(true);
        assertTrue(Settings.HOLD_STORY_FAST_SIDES.get());
    }

    /** A build without the hold hooks offers no Only at the sides either. */
    @Test public void aBuildWithoutTheHoldHooksHasNoSidesSwitch() throws Exception {
        PatchFamily.storyHoldSpeedForTests = false;
        open(EnumSet.of(PatchFamily.STORY_SPEED));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HOLD_STORY_FAST_SIDES.key));
    }

    @Test public void aSavedSwitchAnswersOffWhilePaused() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SPEED));
        Settings.HOLD_STORY_FAST.save(true);
        assertTrue(Settings.HOLD_STORY_FAST.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.HOLD_STORY_FAST.get());
        assertTrue(Settings.HOLD_STORY_FAST.savedValue());
    }
    /** A build whose hold handler didn't match keeps the speed button and offers no switch that does nothing. */
    @Test public void aBuildWithoutTheHoldHooksHasNoSwitchAndSaysSo() throws Exception {
        PatchFamily.storyHoldSpeedForTests = false;
        open(EnumSet.of(PatchFamily.STORY_SPEED, PatchFamily.STORY_AUTO_ADVANCE));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.STORY_SPEED_BUTTON.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HOLD_STORY_FAST.key));
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.STORY_SPEED), false);
        assertTrue(report.toString(), report.contains(
                "  Hold for 2x on video stories: not in this build (the story viewer's hold didn't match)"));
    }
    @Test public void aBuildWithTheHoldHooksReportsNothingMissing() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SPEED));
        assertTrue(PatchFamily.storyHoldSpeedInBuild());
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.STORY_SPEED), false);
        for (String line : report) assertFalse(line, line.contains("not in this build ("));
    }
    @Test public void missingPatchHasNeitherRowNorBackupKey() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_SEEK_BAR));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HOLD_STORY_FAST.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.HOLD_STORY_FAST.key));
    }
}
