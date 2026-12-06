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
import org.robolectric.shadows.ShadowLooper;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * The Show a reel's exact time switch and its Show seconds in a reel's time: under Reels after Keep
 * the reel speed, both off to start, the seconds waiting for the switch, off while paused, and gone
 * without the patch.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class ReelPostTimeSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.SHOW_REEL_POST_TIME.resetToDefault();
        Settings.REEL_POST_TIME_SECONDS.resetToDefault();
        Settings.REEL_POST_TIME_AGO.resetToDefault();
        Settings.OPEN_REEL_LINKS_FIRST.resetToDefault();
        Settings.HIDE_LINK_SHARER.resetToDefault();
        Settings.REEL_ABOVE_COMMENTS.resetToDefault();
        Settings.REEL_ABOVE_SHEETS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        PatchFamily.reelHoldSlideForTests = null;
        Settings.SHOW_REEL_POST_TIME.resetToDefault();
        Settings.REEL_POST_TIME_SECONDS.resetToDefault();
        Settings.REEL_POST_TIME_AGO.resetToDefault();
        Settings.REEL_ABOVE_COMMENTS.resetToDefault();
        Settings.REEL_ABOVE_SHEETS.resetToDefault();
        Settings.HIDE_LINK_SHARER.resetToDefault();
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
    @Test public void missingPatchHasNoReelTimeSwitches() throws Exception {
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SHOW_REEL_POST_TIME.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REEL_POST_TIME_SECONDS.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.KEEP_REEL_SPEED.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.SHOW_REEL_POST_TIME.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.REEL_POST_TIME_SECONDS.key));
    }
    /** Slide to change the hold speed (#990) sits on Reels right after Keep the reel speed, off to start, in the speed patch's family. */
    @Test public void slideHoldSpeedSwitchStartsOffRightAfterKeepTheReelSpeed() throws Exception {
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SLIDE_HOLD_SPEED.key);
        assertNotNull(row);
        assertEquals("Slide to change the hold speed", row.getTitle().toString());
        assertEquals("While you hold a reel's edge at 2x, slide up to play faster, up to 3x, then back down to play slower, "
                + "down to 1.25x. Slide down first to lock 2x as before. Let go for normal speed.", row.getSummary().toString());
        assertFalse(row.isChecked());
        assertTrue("it has its own switch", row.isEnabled());
        PreferenceGroup reels = row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        String[] keys = new String[reels.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = reels.getPreference(i).getKey();
        int speed = Arrays.asList(keys).indexOf(Settings.KEEP_REEL_SPEED.key);
        assertTrue(Arrays.toString(keys), speed >= 0);
        assertEquals("right after Keep the reel speed", Settings.SLIDE_HOLD_SPEED.key, keys[speed + 1]);
        assertEquals(Arrays.asList(Settings.KEEP_REEL_SPEED, Settings.SLIDE_HOLD_SPEED), PatchFamily.KEEP_REEL_SPEED.switches);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SLIDE_HOLD_SPEED.key));
        row.setChecked(true);
        try {
            assertTrue("the switch saves", Settings.SLIDE_HOLD_SPEED.get());
        } finally {
            Settings.SLIDE_HOLD_SPEED.resetToDefault();
        }
        for (String line : PatchFamily.reportLines(EnumSet.of(PatchFamily.KEEP_REEL_SPEED), false)) {
            assertFalse(line, line.contains("not in this build ("));
        }
        controller.close();
        open(EnumSet.of(PatchFamily.REEL_LINKS));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SLIDE_HOLD_SPEED.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.SLIDE_HOLD_SPEED.key));
    }
    /** A build whose reel hold didn't match keeps Keep the reel speed, offers no slide switch that does nothing, and says so. */
    @Test public void aBuildWithoutTheSlideHooksHasNoSlideSwitchAndSaysSo() throws Exception {
        PatchFamily.reelHoldSlideForTests = false;
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED, PatchFamily.REEL_LINKS));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.KEEP_REEL_SPEED.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SLIDE_HOLD_SPEED.key));
        java.util.List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.KEEP_REEL_SPEED), false);
        assertTrue(report.toString(), report.contains(
                "  Slide to change the hold speed: not in this build (the reel hold's handler didn't match)"));
    }
    /** Open reel links on that reel (#606) sits on Reels right after the speed, on to start, and only in a build with it. */
    @Test public void reelLinksSwitchStartsOnUnderReelsAfterTheSpeed() throws Exception {
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED, PatchFamily.REEL_LINKS));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.OPEN_REEL_LINKS_FIRST.key);
        assertNotNull(row);
        assertEquals("Open reel links on that reel", row.getTitle().toString());
        assertTrue(row.isChecked());
        PreferenceGroup reels = row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        String[] keys = new String[reels.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = reels.getPreference(i).getKey();
        int speed = Arrays.asList(keys).indexOf(Settings.SLIDE_HOLD_SPEED.key);
        assertTrue(Arrays.toString(keys), speed >= 0);
        assertEquals("right after the speed rows", Settings.OPEN_REEL_LINKS_FIRST.key, keys[speed + 1]);
        assertEquals(Arrays.asList(Settings.OPEN_REEL_LINKS_FIRST, Settings.HIDE_LINK_SHARER), PatchFamily.REEL_LINKS.switches);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.OPEN_REEL_LINKS_FIRST.key));
        controller.close();
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED));
        assertNull(page.getPreferenceScreen().findPreference(Settings.OPEN_REEL_LINKS_FIRST.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.OPEN_REEL_LINKS_FIRST.key));
    }
    /** Hide who shared a link (#935) sits on Reels right under Open reel links on that reel, off to start, and only in a build with that patch. */
    @Test public void linkSharerSwitchStartsOffUnderOpenReelLinks() throws Exception {
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED, PatchFamily.REEL_LINKS));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_LINK_SHARER.key);
        assertNotNull(row);
        assertEquals("Hide who shared a link", row.getTitle().toString());
        assertEquals("A reel someone sent you as a link opens without the card naming them with a Follow button. "
                + "Instagram isn't asked who shared it.", row.getSummary().toString());
        assertFalse(row.isChecked());
        PreferenceGroup reels = row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        String[] keys = new String[reels.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = reels.getPreference(i).getKey();
        int links = Arrays.asList(keys).indexOf(Settings.OPEN_REEL_LINKS_FIRST.key);
        assertTrue(Arrays.toString(keys), links >= 0);
        assertEquals("right under Open reel links on that reel", Settings.HIDE_LINK_SHARER.key, keys[links + 1]);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_LINK_SHARER.key));
        row.setChecked(true);
        assertTrue("the switch saves", Settings.HIDE_LINK_SHARER.get());
        controller.close();
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_LINK_SHARER.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.HIDE_LINK_SHARER.key));
    }
    /** Control the reel above comments (#665) sits on Reels right after the speed, off to start, and only in a build with it. */
    @Test public void reelAboveCommentsSwitchStartsOffUnderReelsAfterTheSpeed() throws Exception {
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED, PatchFamily.REEL_ABOVE_COMMENTS, PatchFamily.REEL_LINKS));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.REEL_ABOVE_COMMENTS.key);
        assertNotNull(row);
        assertEquals("Control the reel above comments", row.getTitle().toString());
        assertEquals("With a reel's comments open, tap the reel above them to pause or play it, or hold it to play at 2x. "
                + "The comments stay open.", row.getSummary().toString());
        assertFalse(row.isChecked());
        PreferenceGroup reels = row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        String[] keys = new String[reels.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = reels.getPreference(i).getKey();
        int speed = Arrays.asList(keys).indexOf(Settings.SLIDE_HOLD_SPEED.key);
        assertTrue(Arrays.toString(keys), speed >= 0);
        assertEquals("right after the speed rows", Settings.REEL_ABOVE_COMMENTS.key, keys[speed + 1]);
        assertEquals("then the sound button", Settings.SOUND_BUTTON_ON_REEL.key, keys[speed + 2]);
        assertEquals("then the comments under the reel", Settings.COMMENTS_UNDER_REEL.key, keys[speed + 3]);
        assertEquals("then the reel above other sheets", Settings.REEL_ABOVE_SHEETS.key, keys[speed + 4]);
        assertEquals("then Open reel links", Settings.OPEN_REEL_LINKS_FIRST.key, keys[speed + 5]);
        assertEquals(Arrays.asList(Settings.REEL_ABOVE_COMMENTS, Settings.SOUND_BUTTON_ON_REEL, Settings.COMMENTS_UNDER_REEL,
                        Settings.REEL_ABOVE_SHEETS),
                PatchFamily.REEL_ABOVE_COMMENTS.switches);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_ABOVE_COMMENTS.key));
        controller.close();
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REEL_ABOVE_COMMENTS.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.REEL_ABOVE_COMMENTS.key));
    }
    /** Put the sound button on the reel (#928) sits on Reels under the tap's switch, off to start, and only in a build with the patch. */
    @Test public void soundButtonOnReelSwitchStartsOffUnderReels() throws Exception {
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED, PatchFamily.REEL_ABOVE_COMMENTS));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SOUND_BUTTON_ON_REEL.key);
        assertNotNull(row);
        assertEquals("Put the sound button on the reel", row.getTitle().toString());
        assertEquals("With a reel's comments open, the sound button sits in the reel's bottom right corner, "
                + "like on feed videos, instead of on top of the comments.", row.getSummary().toString());
        assertFalse(row.isChecked());
        assertEquals("Reels", row.getParent().getTitle().toString());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SOUND_BUTTON_ON_REEL.key));
        controller.close();
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SOUND_BUTTON_ON_REEL.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.SOUND_BUTTON_ON_REEL.key));
    }
    /** Move comments up to the reel (#928) sits on Reels under the sound button's switch, off to start, and only in a build with the patch. */
    @Test public void commentsUnderReelSwitchStartsOffUnderReels() throws Exception {
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED, PatchFamily.REEL_ABOVE_COMMENTS));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.COMMENTS_UNDER_REEL.key);
        assertNotNull(row);
        assertEquals("Move comments up to the reel", row.getTitle().toString());
        assertEquals("With comments open on a landscape reel, the comments move up to meet the video, "
                + "leaving no gap between them.", row.getSummary().toString());
        assertFalse(row.isChecked());
        assertEquals("Reels", row.getParent().getTitle().toString());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.COMMENTS_UNDER_REEL.key));
        controller.close();
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED));
        assertNull(page.getPreferenceScreen().findPreference(Settings.COMMENTS_UNDER_REEL.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.COMMENTS_UNDER_REEL.key));
    }
    /** Keep the reel above other sheets (#939) sits on Reels under Move comments up to the reel, off to start, and only in a build with the patch. */
    @Test public void reelAboveSheetsSwitchStartsOffUnderTheCommentsUnderTheReel() throws Exception {
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED, PatchFamily.REEL_ABOVE_COMMENTS));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.REEL_ABOVE_SHEETS.key);
        assertNotNull(row);
        assertEquals("Keep the reel above other sheets", row.getTitle().toString());
        assertEquals("Likes and plays, Share and the More menu open part way up on a reel, like its comments, "
                + "with the reel above them. With Likes and plays or Share open, the reel keeps playing.",
                row.getSummary().toString());
        assertFalse(row.isChecked());
        PreferenceGroup reels = row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        String[] keys = new String[reels.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = reels.getPreference(i).getKey();
        int under = Arrays.asList(keys).indexOf(Settings.COMMENTS_UNDER_REEL.key);
        assertTrue(Arrays.toString(keys), under >= 0);
        assertEquals("right under Move comments up to the reel", Settings.REEL_ABOVE_SHEETS.key, keys[under + 1]);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_ABOVE_SHEETS.key));
        row.setChecked(true);
        assertTrue("the switch saves", Settings.REEL_ABOVE_SHEETS.get());
        controller.close();
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REEL_ABOVE_SHEETS.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.REEL_ABOVE_SHEETS.key));
    }
    /** Without the other Reels patches, Reels still opens for these two rows alone. */
    @Test public void reelTimeAloneStillGetsReels() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_POST_TIME));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SHOW_REEL_POST_TIME.key);
        assertNotNull(row);
        PreferenceGroup reels = row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        assertEquals(3, reels.getPreferenceCount());
        assertEquals(Settings.REEL_POST_TIME_SECONDS.key, reels.getPreference(1).getKey());
        assertEquals(Settings.REEL_POST_TIME_AGO.key, reels.getPreference(2).getKey());
        assertNull(page.getPreferenceScreen().findPreference(Settings.KEEP_REEL_SPEED.key));
    }
    @Test public void reelTimeSwitchStartsOffUnderReelsAfterTheSpeedAndHonorsPause() throws Exception {
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED, PatchFamily.REEL_POST_TIME, PatchFamily.REEL_SEEK_BAR));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SHOW_REEL_POST_TIME.key);
        assertNotNull(row);
        assertEquals("Show a reel's exact time", row.getTitle().toString());
        assertEquals("Shows the date and time a reel was posted under the author's name, like Oct 2, 3:45 PM. "
                + "A change shows from the next reel.", row.getSummary().toString());
        PreferenceGroup reels = row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        String[] keys = new String[reels.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = reels.getPreference(i).getKey();
        int speed = Arrays.asList(keys).indexOf(Settings.SLIDE_HOLD_SPEED.key);
        assertTrue(Arrays.toString(keys), speed >= 0);
        assertEquals("right after the speed rows", Settings.SHOW_REEL_POST_TIME.key, keys[speed + 1]);
        assertEquals("then its seconds", Settings.REEL_POST_TIME_SECONDS.key, keys[speed + 2]);
        assertEquals("then how long ago", Settings.REEL_POST_TIME_AGO.key, keys[speed + 3]);
        assertEquals("then the seek bar", Settings.REEL_SEEK_BAR.key, keys[speed + 4]);
        assertFalse(row.isChecked());
        assertFalse(Settings.SHOW_REEL_POST_TIME.get());
        assertFalse("each reel's title reads the switch as it's drawn, so no restart prompt", Settings.SHOW_REEL_POST_TIME.rebootApp);
        assertEquals(Collections.singletonList(Settings.SHOW_REEL_POST_TIME), PatchFamily.REEL_POST_TIME.switches);
        assertEquals("Show a reel's exact time", PatchFamily.REEL_POST_TIME.patchName);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SHOW_REEL_POST_TIME.key));

        Settings.SHOW_REEL_POST_TIME.save(false);
        assertFalse(Settings.SHOW_REEL_POST_TIME.savedValue());
        Settings.SHOW_REEL_POST_TIME.save(true);
        assertTrue(Settings.SHOW_REEL_POST_TIME.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.SHOW_REEL_POST_TIME.get());
        assertTrue(Settings.SHOW_REEL_POST_TIME.savedValue());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertTrue(Settings.SHOW_REEL_POST_TIME.get());
    }
    /** The seconds are a choice of their own, off to start so a reel's time reads the way a post's does, and wait for the switch. */
    @Test public void theSecondsStartOffAndWaitForTheSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_POST_TIME));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SHOW_REEL_POST_TIME.key);
        SwitchPreference seconds = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.REEL_POST_TIME_SECONDS.key);
        assertNotNull(seconds);
        assertEquals("Show seconds in a reel's time", seconds.getTitle().toString());
        assertEquals("Adds the seconds to a reel's time, like Oct 2, 3:45:30 PM.", seconds.getSummary().toString());
        assertFalse(seconds.isChecked());
        assertEquals(Boolean.FALSE, Settings.REEL_POST_TIME_SECONDS.defaultValue);
        assertFalse("read as each reel's title is drawn", Settings.REEL_POST_TIME_SECONDS.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_POST_TIME_SECONDS.key));

        assertFalse("the seconds wait for Show a reel's exact time", seconds.isEnabled());
        row.setChecked(true);
        ShadowLooper.idleMainLooper();
        assertTrue(seconds.isEnabled());
        row.setChecked(false);
        ShadowLooper.idleMainLooper();
        assertFalse(seconds.isEnabled());
    }
    /** How long ago is a choice of its own too (#195), off to start, backed up, and waiting for the switch. */
    @Test public void howLongAgoStartsOffAndWaitsForTheSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_POST_TIME));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SHOW_REEL_POST_TIME.key);
        SwitchPreference ago = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.REEL_POST_TIME_AGO.key);
        assertNotNull(ago);
        assertEquals("Show how long ago a reel was posted", ago.getTitle().toString());
        assertEquals("Shows the days, hours and minutes since it went up on a line under the time, like 1d 2h 5m ago.",
                ago.getSummary().toString());
        assertFalse(ago.isChecked());
        assertEquals(Boolean.FALSE, Settings.REEL_POST_TIME_AGO.defaultValue);
        assertFalse("read as each reel's title is drawn", Settings.REEL_POST_TIME_AGO.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_POST_TIME_AGO.key));

        assertFalse("waits for Show a reel's exact time", ago.isEnabled());
        row.setChecked(true);
        ShadowLooper.idleMainLooper();
        assertTrue(ago.isEnabled());
    }
    /** Searching the patch's name finds both of its choices with it, and nothing of the patch next to it. */
    @Test public void searchingThePatchsNameFindsItsChoices() throws Exception {
        open(EnumSet.of(PatchFamily.KEEP_REEL_SPEED, PatchFamily.REEL_POST_TIME));
        Preference row = page.getPreferenceScreen().findPreference(Settings.SHOW_REEL_POST_TIME.key);
        Preference seconds = page.getPreferenceScreen().findPreference(Settings.REEL_POST_TIME_SECONDS.key);
        Preference ago = page.getPreferenceScreen().findPreference(Settings.REEL_POST_TIME_AGO.key);
        Preference speed = page.getPreferenceScreen().findPreference(Settings.KEEP_REEL_SPEED.key);
        page.searchSettings("show a reel's exact time");
        assertNotNull("the switch", row.getParent());
        assertNotNull("its seconds", seconds.getParent());
        assertNotNull("how long ago", ago.getParent());
        assertNull("Keep the reel speed", speed.getParent());
        page.searchSettings("");
        assertNotNull(speed.getParent());
    }
}
