/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Fragment;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.preference.EditTextPreference;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;
import android.provider.DocumentsContract;
import android.view.WindowManager;
import android.widget.ListView;
import android.widget.TextView;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

import app.hushgram.extension.instagram.download.DownloadHistory;
import app.hushgram.extension.instagram.download.DownloadQuality;
import app.hushgram.extension.instagram.download.SaveTree;
import app.hushgram.extension.instagram.download.SaveTreeTest;
import app.hushgram.extension.instagram.download.SavesForTests;
import app.hushgram.extension.instagram.reels.HiddenSounds;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.Setting;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

/**
 * The Downloads section and the reel switch: there with the reel download in the build and gone
 * without it, each row keeping the one clean value a save would use, and each dialog in
 * Instagram's language, in the screen's colours and above the keyboard.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@SuppressWarnings("deprecation")
public class DownloadSettingsTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After
    public void restore() {
        PatchFamily.inBuildForTests = null;
        ScreenColors.shown = null;
        PauseForTests.resume();
        Settings.SAVE_FOLDER.resetToDefault();
        Settings.DOWNLOAD_QUALITY.resetToDefault();
        Settings.FILENAME_TEMPLATE.resetToDefault();
        Settings.COMMENT_SAVE_FOLDER.resetToDefault();
        Settings.SAVE_FOLDER_PER_ACCOUNT.resetToDefault();
        Settings.SAVE_ONE_ALBUM.resetToDefault();
        Settings.SAVE_NAME_BY_POST.resetToDefault();
        Settings.SAVE_POST_DATE.resetToDefault();
        Settings.SEND_DOWNLOADS_TO_APP.resetToDefault();
        Settings.OPEN_IN_PLAYER.resetToDefault();
        Settings.POST_DETAILS.resetToDefault();
        Settings.DOWNLOAD_REELS.resetToDefault();
        Settings.DOWNLOAD_REEL_COVER.resetToDefault();
        Settings.DOWNLOAD_REEL_AUDIO.resetToDefault();
        Settings.DOWNLOAD_REEL_SONG.resetToDefault();
        Settings.DOWNLOAD_VIDEOS.resetToDefault();
        Settings.DOWNLOAD_FEED_COVER.resetToDefault();
        Settings.DOWNLOAD_PHOTOS.resetToDefault();
        Settings.SAVE_PHOTOS_AT_FULL_SIZE.resetToDefault();
        Settings.DOWNLOAD_CHOOSE_PAGES.resetToDefault();
        Settings.FEED_DOWNLOAD_BUTTON.resetToDefault();
        Settings.FEED_DOWNLOAD_ALL_PAGES.resetToDefault();
        Settings.REEL_DOWNLOAD_BUTTON_ASKS.resetToDefault();
        Settings.REEL_DOWNLOAD_BUTTON.resetToDefault();
        Settings.REEL_NOT_INTERESTED_BUTTON.resetToDefault();
        Settings.REEL_INTERESTED_BUTTON.resetToDefault();
        Settings.REEL_DONT_SUGGEST.resetToDefault();
        PatchFamily.reelDontSuggestForTests = null;
        Settings.REEL_BLOCK_BUTTON.resetToDefault();
        Settings.HIDE_SOUND_REELS.resetToDefault();
        Settings.HIDE_SOUND_HOME.resetToDefault();
        Settings.TEXT_BUTTON_ON_REELS.resetToDefault();
        Settings.SPEED_BUTTON_ON_REELS.resetToDefault();
        Settings.FULL_SCREEN_BUTTON_ON_REELS.resetToDefault();
        Settings.MUTE_BUTTON_ON_REELS.resetToDefault();
        Settings.MUTE_BUTTON_IN_CLEAR_MODE.resetToDefault();
        Settings.PLAY_PAUSE_BUTTON_ON_REELS.resetToDefault();
        Settings.HIDDEN_SOUNDS.resetToDefault();
        Settings.HOLD_TO_DOWNLOAD.resetToDefault();
        Settings.HOLD_FINGERS.resetToDefault();
        Settings.HOLD_TIME.resetToDefault();
        Settings.DOWNLOAD_SKIP_SAVED.resetToDefault();
        Settings.DOWNLOAD_BUTTON_TICK.resetToDefault();
        DownloadHistory.clear(RuntimeEnvironment.getApplication());
        SavesForTests.forgetHistoryForTests();
    }

    /**
     * Download button on reels (#178) sits under Downloads, right after the feed post one when that
     * is in the build too. It starts off, waits for Download on reels and goes in a settings file. A
     * build without the reel download has none.
     */
    @Test
    public void theReelButtonSitsUnderDownloadsAndWaitsForDownloadOnReels() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            PreferenceGroup downloads = section(page.getPreferenceScreen(), "Downloads");
            Preference row = downloads.findPreference(Settings.REEL_DOWNLOAD_BUTTON.key);
            assertTrue("the reel button isn't under Downloads", row instanceof SwitchPreference);
            assertEquals("Download button on reels", String.valueOf(row.getTitle()));
            assertTrue(String.valueOf(row.getSummary()).contains("Needs Download on reels"));
            assertTrue("it says a press and hold asks (#792)", String.valueOf(row.getSummary()).contains("Press and hold it"));
            assertFalse("it starts off", ((SwitchPreference) row).isChecked());
            assertTrue(row.isEnabled());
            ((SwitchPreference) page.findPreference(Settings.DOWNLOAD_REELS.key)).setChecked(false);
            ShadowLooper.idleMainLooper();
            assertFalse("it waits for Download on reels", row.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_DOWNLOAD_BUTTON.key));

            // Ask what to save (#524) sits right under it and waits for it.
            List<Preference> rows = rowsOf(page);
            assertEquals(indexOfKey(rows, Settings.REEL_DOWNLOAD_BUTTON.key) + 1,
                    indexOfKey(rows, Settings.REEL_DOWNLOAD_BUTTON_ASKS.key));
            Preference asks = downloads.findPreference(Settings.REEL_DOWNLOAD_BUTTON_ASKS.key);
            assertTrue(asks instanceof SwitchPreference);
            assertEquals("Ask what to save", String.valueOf(asks.getTitle()));
            assertFalse("it starts off", ((SwitchPreference) asks).isChecked());
            ((SwitchPreference) page.findPreference(Settings.DOWNLOAD_REELS.key)).setChecked(true);
            ShadowLooper.idleMainLooper();
            assertFalse("it waits for the icon's switch", asks.isEnabled());
            ((SwitchPreference) row).setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(asks.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_DOWNLOAD_BUTTON_ASKS.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD, PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            assertEquals(indexOfKey(rows, Settings.FEED_DOWNLOAD_ALL_PAGES.key) + 1, indexOfKey(rows, Settings.REEL_DOWNLOAD_BUTTON.key));
            assertEquals(indexOfKey(rows, Settings.REEL_DOWNLOAD_BUTTON.key) + 1,
                    indexOfKey(rows, Settings.REEL_DOWNLOAD_BUTTON_ASKS.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals(-1, indexOfKey(rowsOf(pageIn(controller)), Settings.REEL_DOWNLOAD_BUTTON.key));
            assertEquals(-1, indexOfKey(rowsOf(pageIn(controller)), Settings.REEL_DOWNLOAD_BUTTON_ASKS.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.REEL_DOWNLOAD_BUTTON.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.REEL_DOWNLOAD_BUTTON_ASKS.key));
        }
    }

    /**
     * Not interested button on reels (#191) sits under Reels with the reel download in the build. It
     * starts off, has its own switch and goes in a settings file. A build without the reel download has none.
     */
    @Test
    public void theNotInterestedButtonSitsUnderReelsWithItsOwnSwitch() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            PreferenceGroup reels = section(page.getPreferenceScreen(), "Reels");
            Preference row = reels.findPreference(Settings.REEL_NOT_INTERESTED_BUTTON.key);
            assertTrue("the Not interested button isn't under Reels", row instanceof SwitchPreference);
            assertEquals("Not interested button on reels", String.valueOf(row.getTitle()));
            assertFalse("it starts off", ((SwitchPreference) row).isChecked());
            ((SwitchPreference) page.findPreference(Settings.DOWNLOAD_REELS.key)).setChecked(false);
            ShadowLooper.idleMainLooper();
            assertTrue("it doesn't wait for Download on reels", row.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_NOT_INTERESTED_BUTTON.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals(-1, indexOfKey(rowsOf(pageIn(controller)), Settings.REEL_NOT_INTERESTED_BUTTON.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.REEL_NOT_INTERESTED_BUTTON.key));
        }
    }

    /**
     * Interested button on reels (#1002) sits right after the Not interested one under Reels. It starts
     * off, has its own switch and goes in a settings file. A build without the reel download has none.
     */
    @Test
    public void theInterestedButtonSitsAfterNotInterestedWithItsOwnSwitch() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            PreferenceGroup reels = section(page.getPreferenceScreen(), "Reels");
            Preference row = reels.findPreference(Settings.REEL_INTERESTED_BUTTON.key);
            assertTrue("the Interested button isn't under Reels", row instanceof SwitchPreference);
            assertEquals("Interested button on reels", String.valueOf(row.getTitle()));
            assertTrue(String.valueOf(row.getSummary()).contains("Interested in its menu"));
            assertFalse("it starts off", ((SwitchPreference) row).isChecked());
            assertFalse(Settings.REEL_INTERESTED_BUTTON.defaultValue);
            assertTrue("it has its own switch", Settings.REEL_INTERESTED_BUTTON.getParentSettings().isEmpty());
            List<Preference> rows = rowsOf(page);
            assertEquals(indexOfKey(rows, Settings.REEL_NOT_INTERESTED_BUTTON.key) + 1, indexOfKey(rows, Settings.REEL_INTERESTED_BUTTON.key));
            ((SwitchPreference) page.findPreference(Settings.DOWNLOAD_REELS.key)).setChecked(false);
            ShadowLooper.idleMainLooper();
            assertTrue("it doesn't wait for Download on reels", row.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_INTERESTED_BUTTON.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals(-1, indexOfKey(rowsOf(pageIn(controller)), Settings.REEL_INTERESTED_BUTTON.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.REEL_INTERESTED_BUTTON.key));
        }
    }

    /**
     * Don't suggest in the reel menu (#1077) sits right after Whole reel in the reel menu under Reels.
     * It starts off, has its own switch and goes in a settings file. A build whose sheet after Not
     * interested moved, or without the reel download, has none.
     */
    @Test
    public void dontSuggestSitsAfterWholeReelWithItsOwnSwitch() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            PreferenceGroup reels = section(page.getPreferenceScreen(), "Reels");
            Preference row = reels.findPreference(Settings.REEL_DONT_SUGGEST.key);
            assertTrue("Don't suggest isn't under Reels", row instanceof SwitchPreference);
            assertEquals("Don't suggest in the reel menu", String.valueOf(row.getTitle()));
            assertTrue(String.valueOf(row.getSummary()).contains("above Not interested"));
            assertFalse("it starts off", ((SwitchPreference) row).isChecked());
            assertFalse(Settings.REEL_DONT_SUGGEST.defaultValue);
            assertTrue("it has its own switch", Settings.REEL_DONT_SUGGEST.getParentSettings().isEmpty());
            List<Preference> rows = rowsOf(page);
            assertEquals(indexOfKey(rows, Settings.WHOLE_REEL_IN_REEL_MENU.key) + 1, indexOfKey(rows, Settings.REEL_DONT_SUGGEST.key));
            ((SwitchPreference) page.findPreference(Settings.DOWNLOAD_REELS.key)).setChecked(false);
            ShadowLooper.idleMainLooper();
            assertTrue("it doesn't wait for Download on reels", row.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_DONT_SUGGEST.key));
        }
        PatchFamily.reelDontSuggestForTests = false;
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals("the sheet moved", -1, indexOfKey(rowsOf(pageIn(controller)), Settings.REEL_DONT_SUGGEST.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.REEL_DONT_SUGGEST.key));
            assertTrue("the rest of the reel download stays", indexOfKey(rowsOf(pageIn(controller)), Settings.WHOLE_REEL_IN_REEL_MENU.key) >= 0);
        }
        PatchFamily.reelDontSuggestForTests = null;
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals(-1, indexOfKey(rowsOf(pageIn(controller)), Settings.REEL_DONT_SUGGEST.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.REEL_DONT_SUGGEST.key));
        }
    }

    /**
     * Block button on reels (#191) sits right after the Interested one (#1002), which follows Not
     * interested, under Reels. It starts off, has its own switch and goes in a settings file. A build
     * without the reel download has none.
     */
    @Test
    public void theBlockButtonSitsAfterNotInterestedWithItsOwnSwitch() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            PreferenceGroup reels = section(page.getPreferenceScreen(), "Reels");
            Preference row = reels.findPreference(Settings.REEL_BLOCK_BUTTON.key);
            assertTrue("the Block button isn't under Reels", row instanceof SwitchPreference);
            assertEquals("Block button on reels", String.valueOf(row.getTitle()));
            assertTrue(String.valueOf(row.getSummary()).contains("confirm"));
            assertFalse("it starts off", ((SwitchPreference) row).isChecked());
            List<Preference> rows = rowsOf(page);
            assertEquals(indexOfKey(rows, Settings.REEL_INTERESTED_BUTTON.key) + 1, indexOfKey(rows, Settings.REEL_BLOCK_BUTTON.key));
            ((SwitchPreference) page.findPreference(Settings.DOWNLOAD_REELS.key)).setChecked(false);
            ShadowLooper.idleMainLooper();
            assertTrue("it doesn't wait for Download on reels", row.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_BLOCK_BUTTON.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals(-1, indexOfKey(rowsOf(pageIn(controller)), Settings.REEL_BLOCK_BUTTON.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.REEL_BLOCK_BUTTON.key));
        }
    }

    /**
     * Hide reels by sound (#191) sits right after the Block button under Reels, with the Hidden sounds
     * row under it. The switch starts off and goes in a settings file, the list stays out of one, and
     * a build without the reel download has neither.
     */
    @Test
    public void hideReelsBySoundSitsAfterBlockWithItsListUnderIt() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            PreferenceGroup reels = section(page.getPreferenceScreen(), "Reels");
            Preference row = reels.findPreference(Settings.HIDE_SOUND_REELS.key);
            assertTrue("Hide reels by sound isn't under Reels", row instanceof SwitchPreference);
            assertEquals("Hide reels by sound", String.valueOf(row.getTitle()));
            assertTrue(String.valueOf(row.getSummary()).contains("music icon"));
            assertFalse("it starts off", ((SwitchPreference) row).isChecked());
            Preference list = reels.findPreference(HushgramPreferenceFragment.HIDDEN_SOUNDS_ROW);
            assertNotNull("no Hidden sounds row", list);
            assertEquals("Hidden sounds", String.valueOf(list.getTitle()));
            List<Preference> rows = rowsOf(page);
            assertEquals(indexOfKey(rows, Settings.REEL_BLOCK_BUTTON.key) + 1, indexOfKey(rows, Settings.HIDE_SOUND_REELS.key));
            assertEquals(indexOfKey(rows, Settings.HIDE_SOUND_REELS.key) + 1, indexOfKey(rows, HushgramPreferenceFragment.HIDDEN_SOUNDS_ROW));
            ((SwitchPreference) page.findPreference(Settings.DOWNLOAD_REELS.key)).setChecked(false);
            ShadowLooper.idleMainLooper();
            assertTrue("it doesn't wait for Download on reels", row.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_SOUND_REELS.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.HIDDEN_SOUNDS.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            assertEquals(-1, indexOfKey(rows, Settings.HIDE_SOUND_REELS.key));
            assertEquals(-1, indexOfKey(rows, HushgramPreferenceFragment.HIDDEN_SOUNDS_ROW));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.HIDE_SOUND_REELS.key));
        }
    }

    /**
     * Also on Home (#822) sits right under the Hidden sounds row with Home's reads in the build, off
     * to start and waiting for Hide reels by sound. It goes in a settings file, and a build without
     * Home's reads has neither the row nor the key.
     */
    @Test
    public void alsoOnHomeSitsUnderHiddenSoundsWithHomesReadsInTheBuild() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD, PatchFamily.FEED_SUGGESTIONS);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            PreferenceGroup reels = section(page.getPreferenceScreen(), "Reels");
            Preference row = reels.findPreference(Settings.HIDE_SOUND_HOME.key);
            assertTrue("Also on Home isn't under Reels", row instanceof SwitchPreference);
            assertEquals("Also on Home", String.valueOf(row.getTitle()));
            assertTrue(String.valueOf(row.getSummary()).contains("hidden sound"));
            assertFalse("it starts off", ((SwitchPreference) row).isChecked());
            List<Preference> rows = rowsOf(page);
            assertEquals(indexOfKey(rows, HushgramPreferenceFragment.HIDDEN_SOUNDS_ROW) + 1, indexOfKey(rows, Settings.HIDE_SOUND_HOME.key));
            assertFalse("it waits for Hide reels by sound", row.isEnabled());
            ((SwitchPreference) page.findPreference(Settings.HIDE_SOUND_REELS.key)).setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(row.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_SOUND_HOME.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals(-1, indexOfKey(rowsOf(pageIn(controller)), Settings.HIDE_SOUND_HOME.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.HIDE_SOUND_HOME.key));
        }
    }

    /**
     * Copy text button on reels (#303) sits right after the Hidden sounds row under Reels. It starts
     * off, has its own switch and goes in a settings file. A build without the reel download has none.
     */
    @Test
    public void theCopyTextButtonSitsAfterHiddenSoundsWithItsOwnSwitch() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            PreferenceGroup reels = section(page.getPreferenceScreen(), "Reels");
            Preference row = reels.findPreference(Settings.TEXT_BUTTON_ON_REELS.key);
            assertTrue("the Copy text button isn't under Reels", row instanceof SwitchPreference);
            assertEquals("Copy text button on reels", String.valueOf(row.getTitle()));
            assertTrue(String.valueOf(row.getSummary()).contains("Google Lens"));
            assertFalse("it starts off", ((SwitchPreference) row).isChecked());
            List<Preference> rows = rowsOf(page);
            assertEquals(indexOfKey(rows, HushgramPreferenceFragment.HIDDEN_SOUNDS_ROW) + 1, indexOfKey(rows, Settings.TEXT_BUTTON_ON_REELS.key));
            ((SwitchPreference) page.findPreference(Settings.DOWNLOAD_REELS.key)).setChecked(false);
            ShadowLooper.idleMainLooper();
            assertTrue("it doesn't wait for Download on reels", row.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.TEXT_BUTTON_ON_REELS.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals(-1, indexOfKey(rowsOf(pageIn(controller)), Settings.TEXT_BUTTON_ON_REELS.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.TEXT_BUTTON_ON_REELS.key));
        }
    }

    /**
     * Speed button on reels and Full screen button on reels (#480) sit right after Copy text under
     * Reels, each only with the patch its tap goes through. They start off, have their own switches
     * and go in a settings file.
     */
    @Test
    public void theSpeedAndFullScreenButtonsSitAfterCopyTextWithTheirPatches() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD, PatchFamily.KEEP_REEL_SPEED, PatchFamily.REEL_DECLUTTER);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            PreferenceGroup reels = section(page.getPreferenceScreen(), "Reels");
            Preference speed = reels.findPreference(Settings.SPEED_BUTTON_ON_REELS.key);
            assertTrue("the speed button isn't under Reels", speed instanceof SwitchPreference);
            assertEquals("Speed button on reels", String.valueOf(speed.getTitle()));
            assertTrue(String.valueOf(speed.getSummary()).contains("0.5x to 3x"));
            assertFalse("it starts off", ((SwitchPreference) speed).isChecked());
            Preference full = reels.findPreference(Settings.FULL_SCREEN_BUTTON_ON_REELS.key);
            assertTrue("the Full screen button isn't under Reels", full instanceof SwitchPreference);
            assertEquals("Full screen button on reels", String.valueOf(full.getTitle()));
            assertTrue("it points at the switch that opens every reel that way",
                    String.valueOf(full.getSummary()).contains("Start every reel in clear mode"));
            assertFalse("it starts off", ((SwitchPreference) full).isChecked());
            List<Preference> rows = rowsOf(page);
            assertEquals(indexOfKey(rows, Settings.TEXT_BUTTON_ON_REELS.key) + 1, indexOfKey(rows, Settings.SPEED_BUTTON_ON_REELS.key));
            // #990: the speed icon's own rows sit under it, before Full screen.
            int speedAt = indexOfKey(rows, Settings.SPEED_BUTTON_ON_REELS.key);
            assertEquals(speedAt + 1, indexOfKey(rows, Settings.SPEED_ON_BUTTON.key));
            assertEquals(speedAt + 2, indexOfKey(rows, Settings.SPEED_BUTTON_STEPS.key));
            assertEquals(speedAt + 3, indexOfKey(rows, Settings.SPEED_STEP_LIST.key));
            assertEquals(speedAt + 4, indexOfKey(rows, Settings.FULL_SCREEN_BUTTON_ON_REELS.key));
            Preference shows = reels.findPreference(Settings.SPEED_ON_BUTTON.key);
            Preference steps = reels.findPreference(Settings.SPEED_BUTTON_STEPS.key);
            Preference list = reels.findPreference(Settings.SPEED_STEP_LIST.key);
            assertEquals("Show the speed on the button", String.valueOf(shows.getTitle()));
            assertEquals("Tap to step through speeds", String.valueOf(steps.getTitle()));
            assertEquals("Speeds to step through", String.valueOf(list.getTitle()));
            assertEquals("A tap goes through 1x, 1.5x, 2x, then starts over.", String.valueOf(list.getSummary())
                    .replace(String.valueOf((char) 0x2068), "").replace(String.valueOf((char) 0x2069), ""));
            assertFalse("both start off", ((SwitchPreference) shows).isChecked() || ((SwitchPreference) steps).isChecked());
            assertFalse("they wait for the speed button", shows.isEnabled() || steps.isEnabled() || list.isEnabled());
            ((SwitchPreference) speed).setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(shows.isEnabled() && steps.isEnabled());
            assertFalse("the list waits for Tap to step through speeds", list.isEnabled());
            ((SwitchPreference) steps).setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(list.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SPEED_STEP_LIST.key));
            ((SwitchPreference) page.findPreference(Settings.DOWNLOAD_REELS.key)).setChecked(false);
            ShadowLooper.idleMainLooper();
            assertTrue("neither waits for Download on reels", speed.isEnabled() && full.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SPEED_BUTTON_ON_REELS.key));
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FULL_SCREEN_BUTTON_ON_REELS.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            assertEquals("no speed icon without Keep the reel speed", -1, indexOfKey(rows, Settings.SPEED_BUTTON_ON_REELS.key));
            assertEquals("no Full screen icon without clear mode's patch", -1, indexOfKey(rows, Settings.FULL_SCREEN_BUTTON_ON_REELS.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.SPEED_BUTTON_ON_REELS.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.FULL_SCREEN_BUTTON_ON_REELS.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.KEEP_REEL_SPEED, PatchFamily.REEL_DECLUTTER);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            assertEquals("no column to put them in without the reel download", -1, indexOfKey(rows, Settings.SPEED_BUTTON_ON_REELS.key));
            assertEquals(-1, indexOfKey(rows, Settings.FULL_SCREEN_BUTTON_ON_REELS.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.FULL_SCREEN_BUTTON_ON_REELS.key));
        }
    }

    /**
     * Mute button on reels and Mute button in clear mode (#608) close the column's switches under
     * Reels, only with Control taps and volume on Reels, whose audio toggle a tap goes through. Both
     * start off, clear mode's waits for the icon's own, and both go in a settings file.
     */
    @Test
    public void theMuteButtonsCloseTheColumnsSwitchesWithTheTapPatch() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD, PatchFamily.KEEP_REEL_SPEED, PatchFamily.REEL_TAP_AND_VOLUME);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            PreferenceGroup reels = section(page.getPreferenceScreen(), "Reels");
            Preference mute = reels.findPreference(Settings.MUTE_BUTTON_ON_REELS.key);
            assertTrue("the mute button isn't under Reels", mute instanceof SwitchPreference);
            assertEquals("Mute button on reels", String.valueOf(mute.getTitle()));
            assertTrue(String.valueOf(mute.getSummary()).contains("speaker icon"));
            assertFalse("it starts off", ((SwitchPreference) mute).isChecked());
            Preference clear = reels.findPreference(Settings.MUTE_BUTTON_IN_CLEAR_MODE.key);
            assertTrue("the clear mode one isn't under Reels", clear instanceof SwitchPreference);
            assertEquals("Mute button in clear mode", String.valueOf(clear.getTitle()));
            assertFalse("it starts off", ((SwitchPreference) clear).isChecked());
            List<Preference> rows = rowsOf(page);
            assertEquals(indexOfKey(rows, Settings.SPEED_IN_REEL_MENU.key) + 1, indexOfKey(rows, Settings.MUTE_BUTTON_ON_REELS.key));
            assertEquals(indexOfKey(rows, Settings.MUTE_BUTTON_ON_REELS.key) + 1, indexOfKey(rows, Settings.MUTE_BUTTON_IN_CLEAR_MODE.key));
            assertFalse("clear mode's speaker waits for the icon's switch", clear.isEnabled());
            ((SwitchPreference) mute).setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(clear.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.MUTE_BUTTON_ON_REELS.key));
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.MUTE_BUTTON_IN_CLEAR_MODE.key));
            // The play and pause button (#990) comes right after them, through the same tap patch.
            Preference play = reels.findPreference(Settings.PLAY_PAUSE_BUTTON_ON_REELS.key);
            assertTrue("the play button isn't under Reels", play instanceof SwitchPreference);
            assertEquals("Play and pause button on reels", String.valueOf(play.getTitle()));
            assertTrue(String.valueOf(play.getSummary()).contains("pause icon"));
            assertTrue(String.valueOf(play.getSummary()).contains("Show view counts on reels"));
            assertFalse("it starts off", ((SwitchPreference) play).isChecked());
            assertTrue("it has its own switch", play.isEnabled());
            assertEquals(indexOfKey(rows, Settings.MUTE_BUTTON_IN_CLEAR_MODE.key) + 1, indexOfKey(rows, Settings.PLAY_PAUSE_BUTTON_ON_REELS.key));
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.PLAY_PAUSE_BUTTON_ON_REELS.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD, PatchFamily.KEEP_REEL_SPEED);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            assertEquals("no speaker without Control taps and volume on Reels", -1, indexOfKey(rows, Settings.MUTE_BUTTON_ON_REELS.key));
            assertEquals(-1, indexOfKey(rows, Settings.MUTE_BUTTON_IN_CLEAR_MODE.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.MUTE_BUTTON_ON_REELS.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.MUTE_BUTTON_IN_CLEAR_MODE.key));
            assertEquals("no play button without it either", -1, indexOfKey(rows, Settings.PLAY_PAUSE_BUTTON_ON_REELS.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.PLAY_PAUSE_BUTTON_ON_REELS.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_TAP_AND_VOLUME);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals("no column to put it in without the reel download", -1,
                    indexOfKey(rowsOf(pageIn(controller)), Settings.MUTE_BUTTON_ON_REELS.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.MUTE_BUTTON_ON_REELS.key));
        }
    }

    /**
     * Speed in the reel menu (#553) follows the Full screen button under Reels, only with Keep the
     * reel speed, whose player setter a pick goes through. It starts off, doesn't wait for Download
     * on reels, and goes in a settings file.
     */
    @Test
    public void speedInTheReelMenuFollowsTheIconsWithKeepTheReelSpeed() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD, PatchFamily.KEEP_REEL_SPEED, PatchFamily.REEL_DECLUTTER);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            Preference menu = section(page.getPreferenceScreen(), "Reels").findPreference(Settings.SPEED_IN_REEL_MENU.key);
            assertTrue("the menu switch isn't under Reels", menu instanceof SwitchPreference);
            assertEquals("Speed in the reel menu", String.valueOf(menu.getTitle()));
            assertTrue(String.valueOf(menu.getSummary()).contains("0.5x to 3x"));
            assertFalse("it starts off", ((SwitchPreference) menu).isChecked());
            List<Preference> rows = rowsOf(page);
            assertEquals(indexOfKey(rows, Settings.FULL_SCREEN_BUTTON_ON_REELS.key) + 1, indexOfKey(rows, Settings.SPEED_IN_REEL_MENU.key));
            ((SwitchPreference) page.findPreference(Settings.DOWNLOAD_REELS.key)).setChecked(false);
            ShadowLooper.idleMainLooper();
            assertTrue("it waited for Download on reels", menu.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SPEED_IN_REEL_MENU.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD, PatchFamily.REEL_DECLUTTER);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals("no menu speed without Keep the reel speed", -1,
                    indexOfKey(rowsOf(pageIn(controller)), Settings.SPEED_IN_REEL_MENU.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.SPEED_IN_REEL_MENU.key));
        }
    }

    /** Hidden sounds lists each sound by title and artist, checked; unchecking one brings its reels back and checking it hides them again. */
    @Test
    public void hiddenSoundsListsEachSoundAndUncheckingOneBringsItsReelsBack() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            Preference row = page.findPreference(HushgramPreferenceFragment.HIDDEN_SOUNDS_ROW);
            assertTrue(row.getOnPreferenceClickListener().onPreferenceClick(row));
            ShadowLooper.idleMainLooper();
            AlertDialog empty = ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(String.valueOf(Shadows.shadowOf(empty).getMessage()).startsWith("No sounds are hidden yet."));
            empty.dismiss();

            HiddenSounds.add(new HiddenSounds.Sound("111", "Espresso", "Sabrina Carpenter"));
            HiddenSounds.add(new HiddenSounds.Sound("222", "Original audio", "@nasa"));
            page.showHiddenSounds();
            ShadowLooper.idleMainLooper();
            ListView list = ShadowAlertDialog.getLatestAlertDialog().getListView();
            assertEquals(2, list.getCount());
            assertEquals(L10n.isolate("Espresso by Sabrina Carpenter"), list.getItemAtPosition(0).toString());
            assertTrue(list.isItemChecked(0));

            assertTrue(list.performItemClick(list.getAdapter().getView(0, null, list), 0, list.getItemIdAtPosition(0)));
            ShadowLooper.idleMainLooper();
            assertTrue(String.valueOf(ShadowToast.getTextOfLatestToast()).startsWith("Showing reels with"));
            assertFalse(HiddenSounds.hides("111"));
            assertTrue(HiddenSounds.hides("222"));

            assertTrue(list.performItemClick(list.getAdapter().getView(0, null, list), 0, list.getItemIdAtPosition(0)));
            ShadowLooper.idleMainLooper();
            assertTrue(String.valueOf(ShadowToast.getTextOfLatestToast()).startsWith("Hiding reels with"));
            assertTrue(HiddenSounds.hides("111"));
        }
    }

    /** The reel switch sits in Reels, starts on, and says Instagram's menu comes back when it's off. */
    @Test
    public void theReelSwitchIsInReelsWithTheReelDownloadIn() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            PreferenceScreen screen = page.getPreferenceScreen();
            PreferenceGroup reels = section(screen, "Reels");
            assertNotNull("no Reels section with the reel download in", reels);
            Preference row = reels.findPreference(Settings.DOWNLOAD_REELS.key);
            assertTrue("the reel switch isn't in Reels", row instanceof SwitchPreference);
            assertTrue(((SwitchPreference) row).isChecked());
            assertEquals("Download on reels", String.valueOf(row.getTitle()));
            assertEquals("Adds Download to every reel's more menu, saved at your download quality. Off or paused, "
                    + "Instagram's own menu returns.", String.valueOf(row.getSummary()));
            assertNotNull("no Downloads section with the reel download in", section(screen, "Downloads"));

            Preference cover = reels.findPreference(Settings.DOWNLOAD_REEL_COVER.key);
            assertTrue("Download cover isn't in Reels", cover instanceof SwitchPreference);
            assertEquals("Download cover", String.valueOf(cover.getTitle()));
            assertFalse("Download cover starts off", ((SwitchPreference) cover).isChecked());
            assertTrue(cover.isEnabled());
            ((SwitchPreference) row).setChecked(false);
            ShadowLooper.idleMainLooper();
            assertFalse("Download cover waits for Download on reels", cover.isEnabled());
            ((SwitchPreference) row).setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(cover.isEnabled());
            assertEquals(java.util.Collections.singletonList(Settings.DOWNLOAD_REELS), PatchFamily.REEL_DOWNLOAD.switches);
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.DOWNLOAD_REEL_COVER.key));

            Preference audio = reels.findPreference(Settings.DOWNLOAD_REEL_AUDIO.key);
            assertTrue("Download audio isn't in Reels", audio instanceof SwitchPreference);
            assertEquals("Download audio", String.valueOf(audio.getTitle()));
            assertFalse("Download audio starts off", ((SwitchPreference) audio).isChecked());
            ((SwitchPreference) row).setChecked(false);
            ShadowLooper.idleMainLooper();
            assertFalse("Download audio waits for Download on reels", audio.isEnabled());
            ((SwitchPreference) row).setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(audio.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.DOWNLOAD_REEL_AUDIO.key));

            Preference song = reels.findPreference(Settings.DOWNLOAD_REEL_SONG.key);
            assertTrue("Download full song isn't in Reels", song instanceof SwitchPreference);
            assertEquals("Download full song", String.valueOf(song.getTitle()));
            assertTrue(String.valueOf(song.getSummary()), String.valueOf(song.getSummary()).contains("not only the part the reel plays"));
            int audioAt = -1;
            int songAt = -1;
            for (int i = 0; i < reels.getPreferenceCount(); i++) {
                if (reels.getPreference(i) == audio) audioAt = i;
                if (reels.getPreference(i) == song) songAt = i;
            }
            assertEquals("Download full song sits right after Download audio", audioAt + 1, songAt);
            assertFalse("Download full song starts off", ((SwitchPreference) song).isChecked());
            ((SwitchPreference) row).setChecked(false);
            ShadowLooper.idleMainLooper();
            assertFalse("Download full song waits for Download on reels", song.isEnabled());
            ((SwitchPreference) row).setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(song.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.DOWNLOAD_REEL_SONG.key));
        }

        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            assertNull("a reel switch with no reel download in the build", page.findPreference(Settings.DOWNLOAD_REELS.key));
            assertNull("a Downloads section with no download in the build", section(page.getPreferenceScreen(), "Downloads"));
        }
    }

    /**
     * Saves other apps can open is a switch every save reads, so it's under Downloads with the
     * download patch in, above the quality it keeps within, and starts off. The switch that converts
     * a VP9 or AV1 full size picture for those saves sits right under it, also off (#236).
     */
    @Test
    public void theCompatibleSwitchSitsAboveTheQuality() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            int compatible = indexOfKey(rows, Settings.DOWNLOAD_COMPATIBLE.key);
            assertTrue("no row for saves other apps can open", compatible >= 0);
            Preference row = rows.get(compatible);
            assertTrue(row instanceof SwitchPreference);
            assertFalse(((SwitchPreference) row).isChecked());
            assertEquals("Save videos other apps can open", String.valueOf(row.getTitle()));
            assertEquals("For WhatsApp, video editors such as CapCut and InShot, or a gallery or player that plays saves "
                    + "without sound. May lower quality.", String.valueOf(row.getSummary()));

            int convert = indexOfKey(rows, Settings.DOWNLOAD_CONVERT.key);
            assertEquals("the convert switch isn't right under the compatible one", compatible + 1, convert);
            Preference convertRow = rows.get(convert);
            assertTrue(convertRow instanceof SwitchPreference);
            assertFalse(((SwitchPreference) convertRow).isChecked());
            assertEquals("Convert to keep the full size", String.valueOf(convertRow.getTitle()));
            assertEquals("Saves videos other apps can open, at full size. A video Instagram only has as VP9 or AV1 "
                    + "is converted to H.264 on your phone instead of saved smaller. Slower, and videos over "
                    + "3 minutes stay smaller. So does HDR your phone can't convert.",
                    String.valueOf(convertRow.getSummary()));

            int noAv1 = indexOfKey(rows, Settings.DOWNLOAD_NO_AV1.key);
            assertEquals("the AV1 switch isn't right under the convert one (#379)", convert + 1, noAv1);
            Preference noAv1Row = rows.get(noAv1);
            assertTrue(noAv1Row instanceof SwitchPreference);
            assertFalse(((SwitchPreference) noAv1Row).isChecked());
            assertEquals("Never save AV1 video", String.valueOf(noAv1Row.getTitle()));
            assertEquals("For phones that play AV1 badly. A video Instagram has at full size only as AV1 is saved "
                    + "as VP9 when it has one, or at its largest H.264 size. Convert to keep the full size "
                    + "then converts only VP9.", String.valueOf(noAv1Row.getSummary()));

            int noHdr = indexOfKey(rows, Settings.DOWNLOAD_NO_HDR.key);
            assertEquals("the HDR switch isn't right under the AV1 one (#352)", noAv1 + 1, noHdr);
            Preference noHdrRow = rows.get(noHdr);
            assertTrue(noHdrRow instanceof SwitchPreference);
            assertFalse(((SwitchPreference) noHdrRow).isChecked());
            assertEquals("Never save HDR video", String.valueOf(noHdrRow.getTitle()));
            assertEquals("For apps that show HDR with a yellow or green cast, such as Messenger. A video Instagram "
                    + "has at full size only in HDR is saved at its largest standard size instead.",
                    String.valueOf(noHdrRow.getSummary()));

            // Keep the original sound (PR #1058) changes what a save holds too, so it's with them.
            int sound = indexOfKey(rows, Settings.DOWNLOAD_ORIGINAL_SOUND.key);
            assertEquals("the original sound switch isn't right under the HDR one", noHdr + 1, sound);
            Preference soundRow = rows.get(sound);
            assertTrue(soundRow instanceof SwitchPreference);
            assertFalse(((SwitchPreference) soundRow).isChecked());
            assertFalse(Settings.DOWNLOAD_ORIGINAL_SOUND.get());
            assertEquals("Keep the original sound", String.valueOf(soundRow.getTitle()));
            assertEquals("Saves take a video's sound at its highest bitrate, often xHE-AAC, instead of AAC. Some "
                    + "players and galleries can't play xHE-AAC. Save videos other apps can open still keeps AAC.",
                    String.valueOf(soundRow.getSummary()));

            int mkv = indexOfKey(rows, Settings.SAVE_VIDEOS_AS_MKV.key);
            assertEquals("the MKV switch isn't right under the original sound one (#547)", sound + 1, mkv);
            assertEquals(indexOfKey(rows, Settings.DOWNLOAD_QUALITY.key) - 1, mkv);
            Preference mkvRow = rows.get(mkv);
            assertTrue(mkvRow instanceof SwitchPreference);
            assertFalse(((SwitchPreference) mkvRow).isChecked());
            assertEquals("Save videos as MKV", String.valueOf(mkvRow.getTitle()));
            assertEquals("Saves videos as .mkv files instead of .mp4, for galleries that show no thumbnail for VP9 "
                    + "or AV1 videos. Nothing is re-encoded. A video Instagram sends as one file stays .mp4.",
                    String.valueOf(mkvRow.getSummary()));

            // A settings backup carries all three, like the compatible and convert switches above them.
            for (Setting<?> kept : Arrays.<Setting<?>>asList(Settings.DOWNLOAD_COMPATIBLE, Settings.DOWNLOAD_CONVERT,
                    Settings.DOWNLOAD_NO_AV1, Settings.DOWNLOAD_NO_HDR, Settings.DOWNLOAD_ORIGINAL_SOUND,
                    Settings.SAVE_VIDEOS_AS_MKV)) {
                assertTrue(kept.key + " left out of a settings backup", ConfigurationBackup.eligible().containsKey(kept.key));
            }
        }

        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            assertEquals("a compatible-saves row with no download in the build",
                    -1, indexOfKey(rows, Settings.DOWNLOAD_COMPATIBLE.key));
            assertEquals("a convert row with no download in the build",
                    -1, indexOfKey(rows, Settings.DOWNLOAD_CONVERT.key));
            assertEquals("an AV1 row with no download in the build",
                    -1, indexOfKey(rows, Settings.DOWNLOAD_NO_AV1.key));
            assertEquals("an HDR row with no download in the build",
                    -1, indexOfKey(rows, Settings.DOWNLOAD_NO_HDR.key));
            assertEquals("an MKV row with no download in the build",
                    -1, indexOfKey(rows, Settings.SAVE_VIDEOS_AS_MKV.key));
            assertEquals("an original sound row with no download in the build",
                    -1, indexOfKey(rows, Settings.DOWNLOAD_ORIGINAL_SOUND.key));
        }
    }

    /**
     * With Ask for VP9 instead of AV1 in the build, its switch sits between Never save AV1 video and
     * Never save HDR video, starts off and goes into a settings backup. Without it, no row (#546).
     */
    @Test
    public void theVp9SwitchSitsUnderTheAv1One() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD, PatchFamily.VP9_VIDEO);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            int noAv1 = indexOfKey(rows, Settings.DOWNLOAD_NO_AV1.key);
            int vp9 = indexOfKey(rows, Settings.ASK_FOR_VP9.key);
            assertEquals("the VP9 switch isn't right under the AV1 one", noAv1 + 1, vp9);
            assertEquals("the HDR switch isn't right under the VP9 one", vp9 + 1, indexOfKey(rows, Settings.DOWNLOAD_NO_HDR.key));
            Preference row = rows.get(vp9);
            assertTrue(row instanceof SwitchPreference);
            assertFalse(((SwitchPreference) row).isChecked());
            assertEquals("Ask for VP9 instead of AV1", String.valueOf(row.getTitle()));
            assertEquals("Tells Instagram your phone has no AV1 decoder, which takes a restart. A public post or reel "
                    + "is saved from Instagram's website when that copy is VP9 where the app has AV1, or sharper or "
                    + "smoother, up to 1440p at 60 fps. Stories can still be AV1, and Convert to keep the full size "
                    + "turns those into H.264.",
                    String.valueOf(row.getSummary()));
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.ASK_FOR_VP9.key));
        }

        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals("a VP9 row without its patch", -1, indexOfKey(rowsOf(pageIn(controller)), Settings.ASK_FOR_VP9.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.ASK_FOR_VP9.key));
        }
    }

    /**
     * The download quality's row offers every quality, says what the chosen one does, and a pick
     * reaches the setting the way the list's own dialog sends it. It sits above the folder.
     */
    @Test
    public void theQualityRowOffersEveryQualityAndSaysWhatItDoes() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            int qualityAt = indexOfKey(rows, Settings.DOWNLOAD_QUALITY.key);
            assertTrue("no quality row with the download in the build",
                    qualityAt >= 0 && rows.get(qualityAt) instanceof HushgramPreferenceFragment.QualityRow);
            HushgramPreferenceFragment.QualityRow quality = (HushgramPreferenceFragment.QualityRow) rows.get(qualityAt);
            assertEquals("the quality row isn't next to the folder", indexOfKey(rows, Settings.SAVE_FOLDER.key) - 1, qualityAt);
            assertEquals("Download quality", String.valueOf(quality.getTitle()));

            List<String> entries = new ArrayList<>();
            for (CharSequence entry : quality.getEntries()) entries.add(String.valueOf(entry));
            assertEquals(Arrays.asList("Best", "Best, even above 1080p", L10n.isolate("1080p"), L10n.isolate("720p"),
                    L10n.isolate("480p"), L10n.isolate("360p"), "Smallest"), entries);
            List<String> values = new ArrayList<>();
            for (CharSequence value : quality.getEntryValues()) values.add(String.valueOf(value));
            List<String> names = new ArrayList<>();
            for (DownloadQuality each : DownloadQuality.values()) names.add(each.name());
            assertEquals(names, values);

            assertEquals("BEST", quality.getValue());
            // Each summary ends by saying a hold on a Download button picks the quality of one save (#1135).
            String hold = " Hold a Download button to pick the quality for one save.";
            assertEquals("Each video saves at the best quality Instagram offers for it." + hold,
                    String.valueOf(quality.getSummary()));

            // A pick in the list, the way its dialog sends one.
            quality.setValue("P480");
            ShadowLooper.idleMainLooper();
            assertEquals(DownloadQuality.P480, Settings.DOWNLOAD_QUALITY.savedValue());
            // A cap prefers anything at or under it, so the summary can't promise the nearest
            // quality: under 720p a video with 1080p and 240p saves at 240p.
            assertEquals("Each video saves at " + L10n.isolate("480p") + " or the closest quality below it. A video "
                            + "with nothing that low saves at the closest quality above." + hold,
                    String.valueOf(quality.getSummary()));

            quality.setValue("SMALLEST");
            ShadowLooper.idleMainLooper();
            assertEquals(DownloadQuality.SMALLEST, Settings.DOWNLOAD_QUALITY.savedValue());
            assertEquals("Each video saves at its lowest quality, for the smallest file." + hold,
                    String.valueOf(quality.getSummary()));

            // A value saved behind the row shows on it once the page hears of it.
            Settings.DOWNLOAD_QUALITY.save(DownloadQuality.P720);
            ShadowLooper.idleMainLooper();
            assertEquals("P720", quality.getValue());
            assertEquals(HushgramPreferenceFragment.qualitySummary(DownloadQuality.P720) + hold,
                    String.valueOf(quality.getSummary()));
        }
    }

    /**
     * The save folder's row keeps the one clean folder name a save would use, whatever is typed
     * into it, and says where videos and photos go.
     */
    /** Send downloads to another app is under Downloads, above the switch every save reads, and starts off. */
    @Test
    public void sendToAnotherAppSitsAboveTheCompatibleSwitch() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            int send = indexOfKey(rows, Settings.SEND_DOWNLOADS_TO_APP.key);
            assertEquals(indexOfKey(rows, Settings.DOWNLOAD_COMPATIBLE.key) - 1, send);
            Preference row = rows.get(send);
            assertEquals("Send downloads to another app", String.valueOf(row.getTitle()));
            assertFalse(((SwitchPreference) row).isChecked());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SEND_DOWNLOADS_TO_APP.key));
        }
    }

    /**
     * Open in another player is under Downloads, above Send downloads to another app, with a reel or
     * a feed video download in the build, starts off and goes in a settings file. A build with only
     * story downloads has no menu it joins, so no row.
     */
    @Test
    public void openInAnotherPlayerSitsAboveSendToAnotherApp() {
        for (PatchFamily family : EnumSet.of(PatchFamily.REEL_DOWNLOAD, PatchFamily.VIDEO_DOWNLOAD)) {
            PatchFamily.inBuildForTests = EnumSet.of(family);
            try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
                List<Preference> rows = rowsOf(pageIn(controller));
                int player = indexOfKey(rows, Settings.OPEN_IN_PLAYER.key);
                assertEquals(family.name(), indexOfKey(rows, Settings.SEND_DOWNLOADS_TO_APP.key) - 1, player);
                Preference row = rows.get(player);
                assertEquals("Open in another player", String.valueOf(row.getTitle()));
                assertFalse(((SwitchPreference) row).isChecked());
                assertTrue(ConfigurationBackup.eligible().containsKey(Settings.OPEN_IN_PLAYER.key));
            }
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.STORY_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals(-1, indexOfKey(rowsOf(pageIn(controller)), Settings.OPEN_IN_PLAYER.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.OPEN_IN_PLAYER.key));
        }
    }

    /**
     * Details in a post's menu is under Downloads right below Download feed photos and Save photos
     * with music as photos, with the feed video download in the build, starts off, belongs to that
     * patch and goes in a settings file.
     * A build with only reel downloads has no feed menu for it, so no row.
     */
    @Test
    public void postDetailsSitsUnderDownloadFeedPhotos() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            int details = indexOfKey(rows, Settings.POST_DETAILS.key);
            assertEquals(indexOfKey(rows, Settings.DOWNLOAD_PHOTOS.key) + 2, details);
            Preference row = rows.get(details);
            assertEquals("Details in a post's menu", String.valueOf(row.getTitle()));
            assertFalse(((SwitchPreference) row).isChecked());
            assertTrue(PatchFamily.VIDEO_DOWNLOAD.switches.contains(Settings.POST_DETAILS));
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.POST_DETAILS.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals(-1, indexOfKey(rowsOf(pageIn(controller)), Settings.POST_DETAILS.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.POST_DETAILS.key));
        }
    }

    /**
     * Save photos with music as photos (D#980) sits right under Download feed photos with the feed
     * video download in the build, starts off, waits for Download feed photos and goes in a settings
     * file. A build with only reel downloads has no row.
     */
    @Test
    public void savePhotosWithMusicAsPhotosSitsUnderDownloadFeedPhotos() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            List<Preference> rows = rowsOf(page);
            int music = indexOfKey(rows, Settings.MUSIC_PHOTOS_AS_PHOTOS.key);
            assertEquals(indexOfKey(rows, Settings.DOWNLOAD_PHOTOS.key) + 1, music);
            SwitchPreference row = (SwitchPreference) rows.get(music);
            assertEquals("Save photos with music as photos", String.valueOf(row.getTitle()));
            assertFalse("it starts off", row.isChecked());
            assertFalse("it waits for Download feed photos", row.isEnabled());
            ((SwitchPreference) page.findPreference(Settings.DOWNLOAD_PHOTOS.key)).setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(row.isEnabled());
            assertEquals("Download on a photo post with a song saves the photo right away, without asking photo or "
                    + "video. Press and hold the Download icon beside a reel to still get the choice.",
                    String.valueOf(row.getSummary()));
            assertTrue(Settings.MUSIC_PHOTOS_AS_PHOTOS.getParentSettings().contains(Settings.DOWNLOAD_PHOTOS));
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.MUSIC_PHOTOS_AS_PHOTOS.key));
        } finally {
            Settings.DOWNLOAD_PHOTOS.resetToDefault();
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals(-1, indexOfKey(rowsOf(pageIn(controller)), Settings.MUSIC_PHOTOS_AS_PHOTOS.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.MUSIC_PHOTOS_AS_PHOTOS.key));
        }
    }

    /**
     * Block and Playback speed for a feed post's menu (#743) follow Details, start off, belong to
     * the feed video patch and go in a settings file. A build with no feed menu has neither row.
     */
    @Test
    public void thePostMenuRowsFollowDetails() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            int details = indexOfKey(rows, Settings.POST_DETAILS.key);
            assertEquals(details + 1, indexOfKey(rows, Settings.POST_MENU_BLOCK.key));
            assertEquals(details + 2, indexOfKey(rows, Settings.POST_MENU_SPEED.key));
            assertEquals("Block in a post's menu", String.valueOf(rows.get(details + 1).getTitle()));
            assertEquals("Speed in a post's menu", String.valueOf(rows.get(details + 2).getTitle()));
            assertEquals("#1119", details + 3, indexOfKey(rows, Settings.POST_MENU_COPY_TEXT.key));
            assertFalse(((SwitchPreference) rows.get(details + 3)).isChecked());
            assertTrue(PatchFamily.VIDEO_DOWNLOAD.switches.contains(Settings.POST_MENU_COPY_TEXT));
            assertFalse(((SwitchPreference) rows.get(details + 1)).isChecked());
            assertFalse(((SwitchPreference) rows.get(details + 2)).isChecked());
            assertTrue(PatchFamily.VIDEO_DOWNLOAD.switches.contains(Settings.POST_MENU_BLOCK));
            assertTrue(PatchFamily.VIDEO_DOWNLOAD.switches.contains(Settings.POST_MENU_SPEED));
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.POST_MENU_BLOCK.key));
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.POST_MENU_SPEED.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            assertEquals(-1, indexOfKey(rows, Settings.POST_MENU_BLOCK.key));
            assertEquals(-1, indexOfKey(rows, Settings.POST_MENU_SPEED.key));
        }
    }

    /**
     * Save photos at full size (#500) sits right under Download feed photos when the full resolution
     * patch is in the build too, since that patch reports the larger screen the original needs. It
     * starts on, waits for Download feed photos, asks for a restart and goes in a settings file. A
     * build without either patch has no row.
     */
    @Test
    public void savePhotosAtFullSizeSitsUnderDownloadFeedPhotos() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD, PatchFamily.FULL_RESOLUTION);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            List<Preference> rows = rowsOf(page);
            int full = indexOfKey(rows, Settings.SAVE_PHOTOS_AT_FULL_SIZE.key);
            assertEquals(indexOfKey(rows, Settings.DOWNLOAD_PHOTOS.key) + 1, full);
            assertEquals(full + 1, indexOfKey(rows, Settings.MUSIC_PHOTOS_AS_PHOTOS.key));
            assertEquals(full + 2, indexOfKey(rows, Settings.POST_DETAILS.key));
            SwitchPreference row = (SwitchPreference) rows.get(full);
            assertEquals("Save photos at full size", String.valueOf(row.getTitle()));
            assertTrue(String.valueOf(row.getSummary()), String.valueOf(row.getSummary()).endsWith("Restart Instagram to see the change."));
            assertTrue("it starts on", row.isChecked());
            assertFalse("it waits for Download feed photos", row.isEnabled());
            ((SwitchPreference) page.findPreference(Settings.DOWNLOAD_PHOTOS.key)).setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(row.isEnabled());
            assertTrue(Settings.SAVE_PHOTOS_AT_FULL_SIZE.rebootApp);
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SAVE_PHOTOS_AT_FULL_SIZE.key));
        }
        for (EnumSet<PatchFamily> build : Arrays.asList(EnumSet.of(PatchFamily.VIDEO_DOWNLOAD), EnumSet.of(PatchFamily.REEL_DOWNLOAD,
                PatchFamily.FULL_RESOLUTION))) {
            PatchFamily.inBuildForTests = build;
            try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
                assertEquals(build.toString(), -1, indexOfKey(rowsOf(pageIn(controller)), Settings.SAVE_PHOTOS_AT_FULL_SIZE.key));
            }
        }
    }

    /**
     * Download video covers sits right below Download feed videos, which it waits for, with the
     * feed video download in the build (#94). It starts off and goes in a settings file. A build
     * with only reel downloads has no feed menu for it, so no row.
     */
    @Test
    public void videoCoversSitUnderDownloadFeedVideos() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            int cover = indexOfKey(rows, Settings.DOWNLOAD_FEED_COVER.key);
            assertEquals(indexOfKey(rows, Settings.DOWNLOAD_VIDEOS.key) + 1, cover);
            SwitchPreference row = (SwitchPreference) rows.get(cover);
            assertEquals("Download video covers", String.valueOf(row.getTitle()));
            assertFalse("Download video covers starts off", row.isChecked());
            SwitchPreference videos = (SwitchPreference) rows.get(cover - 1);
            assertFalse("Download feed videos starts off", videos.isChecked());
            assertFalse("Download video covers waits for Download feed videos", row.isEnabled());
            videos.setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(row.isEnabled());
            videos.setChecked(false);
            ShadowLooper.idleMainLooper();
            assertFalse(row.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.DOWNLOAD_FEED_COVER.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals(-1, indexOfKey(rowsOf(pageIn(controller)), Settings.DOWNLOAD_FEED_COVER.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.DOWNLOAD_FEED_COVER.key));
        }
    }

    /**
     * Choose carousel pages sits right under Details, with the feed menu's other rows. It starts
     * off, waits for Download feed videos or Download feed photos, and goes in a settings file. A
     * build with only reel downloads has no feed menu for it, so no row.
     */
    @Test
    public void chooseCarouselPagesSitsUnderDetailsAndWaitsForAFeedSwitch() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            int choose = indexOfKey(rows, Settings.DOWNLOAD_CHOOSE_PAGES.key);
            assertEquals(indexOfKey(rows, Settings.POST_MENU_COPY_TEXT.key) + 1, choose);
            SwitchPreference row = (SwitchPreference) rows.get(choose);
            assertEquals("Choose carousel pages", String.valueOf(row.getTitle()));
            assertFalse("Choose carousel pages starts off", row.isChecked());
            assertFalse("it waits for a feed download switch", row.isEnabled());
            SwitchPreference photos = (SwitchPreference) rows.get(indexOfKey(rows, Settings.DOWNLOAD_PHOTOS.key));
            photos.setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue("the photo switch alone is enough", row.isEnabled());
            photos.setChecked(false);
            ShadowLooper.idleMainLooper();
            assertFalse(row.isEnabled());
            SwitchPreference videos = (SwitchPreference) rows.get(indexOfKey(rows, Settings.DOWNLOAD_VIDEOS.key));
            videos.setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue("the video switch alone is enough", row.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.DOWNLOAD_CHOOSE_PAGES.key));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals(-1, indexOfKey(rowsOf(pageIn(controller)), Settings.DOWNLOAD_CHOOSE_PAGES.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.DOWNLOAD_CHOOSE_PAGES.key));
        }
    }

    /**
     * Save every page without asking sits right under the feed's Download button, starts off, waits
     * for the button and goes in a settings file with it (#190).
     */
    @Test
    public void saveEveryPageSitsUnderTheFeedButtonAndWaitsForIt() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            int at = indexOfKey(rows, Settings.FEED_DOWNLOAD_ALL_PAGES.key);
            assertEquals(indexOfKey(rows, Settings.FEED_DOWNLOAD_BUTTON.key) + 1, at);
            SwitchPreference all = (SwitchPreference) rows.get(at);
            assertEquals("Save every page without asking", String.valueOf(all.getTitle()));
            assertFalse("it starts off", all.isChecked());
            assertFalse("it waits for the Download button", all.isEnabled());
            ((SwitchPreference) rows.get(indexOfKey(rows, Settings.DOWNLOAD_PHOTOS.key))).setChecked(true);
            ((SwitchPreference) rows.get(indexOfKey(rows, Settings.FEED_DOWNLOAD_BUTTON.key))).setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(all.isEnabled());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FEED_DOWNLOAD_ALL_PAGES.key));
        }
    }

    /** Searching the patch's name finds the feed button and the switch under it, though neither says it. */
    @Test
    public void searchingThePatchsNameFindsTheFeedButtonRows() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            List<Preference> rows = rowsOf(page);
            Preference button = rows.get(indexOfKey(rows, Settings.FEED_DOWNLOAD_BUTTON.key));
            Preference all = rows.get(indexOfKey(rows, Settings.FEED_DOWNLOAD_ALL_PAGES.key));
            page.searchSettings("download any video");
            assertNotNull("the feed button", button.getParent());
            assertNotNull("save every page", all.getParent());
        }
    }

    /**
     * Hold to download sits right below the Download button, starts off and waits for Download feed
     * videos or photos, as the button does. Its Fingers and Hold time lists follow it, start on two
     * fingers and a second, wait for it, and go in a settings file with it. A build with only reel
     * downloads has none of the three.
     */
    @Test
    @Config(sdk = {28, 37})
    public void holdToDownloadSitsUnderTheDownloadButtonWithItsTwoLists() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            int at = indexOfKey(rows, Settings.HOLD_TO_DOWNLOAD.key);
            assertEquals(indexOfKey(rows, Settings.FEED_DOWNLOAD_ALL_PAGES.key) + 1, at);
            SwitchPreference hold = (SwitchPreference) rows.get(at);
            assertEquals("Hold to download", String.valueOf(hold.getTitle()));
            assertTrue(String.valueOf(hold.getSummary()).contains("Needs Download feed videos or photos"));
            assertFalse("it starts off", hold.isChecked());
            assertFalse("it waits for a download switch", hold.isEnabled());

            assertTrue(rows.get(at + 1) instanceof HushgramPreferenceFragment.HoldFingersRow);
            HushgramPreferenceFragment.HoldFingersRow fingers = (HushgramPreferenceFragment.HoldFingersRow) rows.get(at + 1);
            assertTrue(rows.get(at + 2) instanceof HushgramPreferenceFragment.HoldTimeRow);
            HushgramPreferenceFragment.HoldTimeRow time = (HushgramPreferenceFragment.HoldTimeRow) rows.get(at + 2);
            assertEquals("Fingers", String.valueOf(fingers.getTitle()));
            assertEquals(Arrays.asList("Two fingers", "Three fingers"), texts(fingers.getEntries()));
            assertEquals("TWO", fingers.getValue());
            assertEquals("Two fingers", String.valueOf(fingers.getSummary()));
            assertEquals("Hold time", String.valueOf(time.getTitle()));
            assertEquals(Arrays.asList("Half a second", "1 second", "1.5 seconds"), texts(time.getEntries()));
            assertEquals("ONE_SECOND", time.getValue());
            assertEquals("1 second", String.valueOf(time.getSummary()));
            assertFalse("the lists wait for the switch", fingers.isEnabled());

            ((SwitchPreference) rows.get(indexOfKey(rows, Settings.DOWNLOAD_PHOTOS.key))).setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(hold.isEnabled());
            hold.setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(fingers.isEnabled());
            assertTrue(time.isEnabled());
            fingers.setValue("THREE");
            time.setValue("HALF_SECOND");
            ShadowLooper.idleMainLooper();
            assertEquals(app.hushgram.extension.instagram.download.HoldFingers.THREE, Settings.HOLD_FINGERS.savedValue());
            assertEquals(app.hushgram.extension.instagram.download.HoldTime.HALF_SECOND, Settings.HOLD_TIME.savedValue());
            assertEquals("Three fingers", String.valueOf(fingers.getSummary()));
            assertEquals("Half a second", String.valueOf(time.getSummary()));
            for (String key : List.of(Settings.HOLD_TO_DOWNLOAD.key, Settings.HOLD_FINGERS.key, Settings.HOLD_TIME.key)) {
                assertTrue(key, ConfigurationBackup.eligible().containsKey(key));
            }
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            for (String key : List.of(Settings.HOLD_TO_DOWNLOAD.key, Settings.HOLD_FINGERS.key, Settings.HOLD_TIME.key)) {
                assertEquals(key, -1, indexOfKey(rows, key));
                assertFalse(key, ConfigurationBackup.eligible().containsKey(key));
            }
        }
    }

    private static List<String> texts(CharSequence[] entries) {
        List<String> texts = new ArrayList<>();
        for (CharSequence entry : entries) texts.add(String.valueOf(entry));
        return texts;
    }

    /** Folder per account sits under the folder and the file name, starts off and goes in a settings file. */
    @Test
    public void folderPerAccountSitsUnderTheFolder() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.STORY_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            PreferenceGroup downloads = section(page.getPreferenceScreen(), "Downloads");
            Preference row = downloads.findPreference(Settings.SAVE_FOLDER_PER_ACCOUNT.key);
            assertTrue(row instanceof SwitchPreference);
            assertEquals("Folder per account", String.valueOf(row.getTitle()));
            assertFalse(((SwitchPreference) row).isChecked());
            int name = -1;
            int account = -1;
            for (int i = 0; i < downloads.getPreferenceCount(); i++) {
                String key = downloads.getPreference(i).getKey();
                if (Settings.FILENAME_TEMPLATE.key.equals(key)) name = i;
                if (Settings.SAVE_FOLDER_PER_ACCOUNT.key.equals(key)) account = i;
            }
            assertEquals(name + 1, account);
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SAVE_FOLDER_PER_ACCOUNT.key));
        }
    }

    /**
     * One album for photos and videos sits right under Save folder, starts off, goes in a settings
     * file, and the folder's row says where videos go once it's flipped either way.
     */
    @Test
    public void oneAlbumSitsUnderTheFolderAndTheFolderRowFollowsIt() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            int at = indexOfKey(rows, Settings.SAVE_ONE_ALBUM.key);
            assertEquals("the switch isn't under Save folder", indexOfKey(rows, Settings.SAVE_FOLDER.key) + 1, at);
            Preference row = rows.get(at);
            assertTrue(row instanceof SwitchPreference);
            assertEquals("One album for photos and videos", String.valueOf(row.getTitle()));
            assertEquals("Saves videos to Pictures with your photos, so your gallery shows one album for both. "
                    + "Off, videos go to Movies.", String.valueOf(row.getSummary()));
            assertFalse(((SwitchPreference) row).isChecked());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SAVE_ONE_ALBUM.key));
            Preference folder = rows.get(indexOfKey(rows, Settings.SAVE_FOLDER.key));
            String split = L10n.f("Videos go to %1$s and photos to %2$s.", L10n.isolate("Movies/Instagram"),
                    L10n.isolate("Pictures/Instagram"));
            assertEquals(split, String.valueOf(folder.getSummary()));

            ((SwitchPreference) row).setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(Settings.SAVE_ONE_ALBUM.get());
            assertEquals(L10n.f("Photos and videos go to %1$s.", L10n.isolate("Pictures/Instagram")),
                    String.valueOf(folder.getSummary()));
            ((SwitchPreference) row).setChecked(false);
            ShadowLooper.idleMainLooper();
            assertEquals(split, String.valueOf(folder.getSummary()));
        }
    }

    /**
     * Choose a folder and Use Movies and Pictures sit right under Save folder (#333). Choose opens
     * Android's folder picker, the folder picked becomes where saves go and the row says so, a
     * cancelled picker changes nothing, and Use Movies and Pictures, there only once a folder is
     * picked, puts saves back. The folder picked never goes in a settings file.
     */
    @Test
    public void chooseAFolderPicksWhereSavesGoAndUseMoviesAndPicturesPutsThemBack() throws Exception {
        SaveTreeTest.install();
        Uri tree = SaveTreeTest.TREE;
        String label = L10n.isolate("Download/.Insta");
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            PreferenceGroup downloads = section(page.getPreferenceScreen(), "Downloads");
            int choose = -1;
            int gallery = -1;
            for (int i = 0; i < downloads.getPreferenceCount(); i++) {
                String key = downloads.getPreference(i).getKey();
                if (Settings.SAVE_TREE.key.equals(key)) choose = i;
                if (HushgramPreferenceFragment.GALLERY_FOLDERS.equals(key)) gallery = i;
            }
            assertEquals("the folder choice isn't the last pair in Downloads", downloads.getPreferenceCount() - 2, choose);
            assertEquals(choose + 1, gallery);
            Preference chooseRow = downloads.getPreference(choose);
            Preference galleryRow = downloads.getPreference(gallery);
            assertEquals("Choose a folder", String.valueOf(chooseRow.getTitle()));
            assertTrue(String.valueOf(chooseRow.getSummary()),
                    String.valueOf(chooseRow.getSummary()).startsWith("Saves go to Movies and Pictures."));
            assertEquals("Use Movies and Pictures", String.valueOf(galleryRow.getTitle()));
            assertFalse("Use Movies and Pictures works with no folder picked", galleryRow.isEnabled());

            assertTrue(chooseRow.getOnPreferenceClickListener().onPreferenceClick(chooseRow));
            ShadowActivity.IntentForResult asked = Shadows.shadowOf(controller.get()).getNextStartedActivityForResult();
            assertNotNull("no folder picker opened", asked);
            assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, asked.intent.getAction());
            assertTrue("the picker's grant can't be kept",
                    (asked.intent.getFlags() & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0);
            assertFalse("Choose a folder works again while the picker is open", chooseRow.isEnabled());
            page.onActivityResult(asked.requestCode, Activity.RESULT_OK, new Intent().setData(tree));
            ShadowLooper.idleMainLooper();
            assertEquals(tree.toString(), Settings.SAVE_TREE.get());
            assertEquals("Folder set to " + label + ".", ShadowToast.getTextOfLatestToast());
            assertEquals(L10n.f("Photos and videos go to %1$s. Tap to pick another folder.", label),
                    String.valueOf(chooseRow.getSummary()));
            assertTrue(chooseRow.isEnabled());
            assertTrue(galleryRow.isEnabled());
            Preference nameRow = page.findPreference(Settings.SAVE_FOLDER.key);
            assertEquals("the name row still says saves go to Movies and Pictures",
                    "Not used while you've picked a folder. Saves go there.", String.valueOf(nameRow.getSummary()));

            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.SAVE_TREE.key));
            String exported = new String(ConfigurationBackup.export(), StandardCharsets.UTF_8);
            assertFalse("the folder picked went into a settings file", exported.contains(Settings.SAVE_TREE.key));
            assertFalse("the folder picked went into a settings file", exported.contains("externalstorage"));

            assertTrue(chooseRow.getOnPreferenceClickListener().onPreferenceClick(chooseRow));
            asked = Shadows.shadowOf(controller.get()).getNextStartedActivityForResult();
            assertEquals("the picker doesn't start in the folder picked", SaveTree.root(tree),
                    asked.intent.getParcelableExtra(DocumentsContract.EXTRA_INITIAL_URI));
            page.onActivityResult(asked.requestCode, Activity.RESULT_CANCELED, null);
            assertEquals("a cancelled picker changed the folder", tree.toString(), Settings.SAVE_TREE.get());

            assertTrue(galleryRow.getOnPreferenceClickListener().onPreferenceClick(galleryRow));
            ShadowLooper.idleMainLooper();
            assertEquals("", Settings.SAVE_TREE.get());
            assertEquals("Saves go to Movies and Pictures again.", ShadowToast.getTextOfLatestToast());
            assertFalse(galleryRow.isEnabled());
            assertTrue(String.valueOf(chooseRow.getSummary()).startsWith("Saves go to Movies and Pictures."));
            assertEquals(HushgramPreferenceFragment.folderSummary("Instagram"), String.valueOf(nameRow.getSummary()));
        } finally {
            SaveTree.forget(RuntimeEnvironment.getApplication());
        }
    }

    /** A folder whose grant went: the row says saves went back, and to pick it again. */
    @Test
    public void aFolderOutOfReachSaysSoOnItsRow() {
        SaveTreeTest.install();
        Context context = RuntimeEnvironment.getApplication();
        assertTrue(SaveTree.keep(context, SaveTreeTest.TREE));
        context.getContentResolver().releasePersistableUriPermission(SaveTreeTest.TREE,
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            Preference row = page.findPreference(Settings.SAVE_TREE.key);
            assertEquals(L10n.f("HushGram can't reach %1$s anymore, so saves go to Movies and Pictures. Pick the folder again.",
                    L10n.isolate("Download/.Insta")), String.valueOf(row.getSummary()));
            assertEquals("the name is what saves use now", HushgramPreferenceFragment.folderSummary("Instagram"),
                    String.valueOf(page.findPreference(Settings.SAVE_FOLDER.key).getSummary()));
        } finally {
            SaveTree.forget(context);
        }
    }

    /** A folder deleted in Files keeps its grant, but its row says saves went back, not that they go there. */
    @Test
    public void aDeletedFolderSaysSoOnItsRow() {
        SaveTreeTest.Tree tree = SaveTreeTest.install();
        Context context = RuntimeEnvironment.getApplication();
        assertTrue(SaveTree.keep(context, SaveTreeTest.TREE));
        tree.deleteFolder();
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            Preference row = page.findPreference(Settings.SAVE_TREE.key);
            assertEquals(L10n.f("HushGram can't reach %1$s anymore, so saves go to Movies and Pictures. Pick the folder again.",
                    L10n.isolate("Download/.Insta")), String.valueOf(row.getSummary()));
            assertTrue("Use Movies and Pictures can't be tapped for a deleted folder",
                    page.findPreference(HushgramPreferenceFragment.GALLERY_FOLDERS).isEnabled());
            assertEquals("the name is what saves use now", HushgramPreferenceFragment.folderSummary("Instagram"),
                    String.valueOf(page.findPreference(Settings.SAVE_FOLDER.key).getSummary()));
        } finally {
            SaveTree.forget(context);
        }
    }

    /** Name saves by account and post time sits right under Folder per account, starts off and goes in a settings file. */
    @Test
    public void nameSavesByPostSitsUnderFolderPerAccount() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            PreferenceGroup downloads = section(page.getPreferenceScreen(), "Downloads");
            Preference row = downloads.findPreference(Settings.SAVE_NAME_BY_POST.key);
            assertTrue(row instanceof SwitchPreference);
            assertEquals("Name saves by account and post time", String.valueOf(row.getTitle()));
            assertTrue(String.valueOf(row.getSummary()), String.valueOf(row.getSummary()).contains("username_20261005_143012"));
            assertFalse(((SwitchPreference) row).isChecked());
            int account = -1;
            int byPost = -1;
            for (int i = 0; i < downloads.getPreferenceCount(); i++) {
                String key = downloads.getPreference(i).getKey();
                if (Settings.SAVE_FOLDER_PER_ACCOUNT.key.equals(key)) account = i;
                if (Settings.SAVE_NAME_BY_POST.key.equals(key)) byPost = i;
            }
            assertEquals(account + 1, byPost);
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SAVE_NAME_BY_POST.key));
        }
    }

    /**
     * Skip what's already saved sits in the download naming rows, under Name saves by account and
     * post time, Date saves by when they were posted and the Add the source to saved photos and
     * videos row that follow it, with Clear download history under Skip and Mark what you've saved. The switch starts
     * off and goes in a settings file, the list it keeps never does, and Clear forgets the list at
     * once and says so (#150).
     */
    @Test
    public void skipWhatsAlreadySavedSitsUnderTheNameSwitchWithItsClearRow() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        SavesForTests.rememberSave(context, "3100000000000000042", "content://media/external/video/media/42");
        assertEquals(1, SavesForTests.historyCount(context));
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PreferenceGroup downloads = section(pageIn(controller).getPreferenceScreen(), "Downloads");
            int byPost = -1;
            int date = -1;
            int metadata = -1;
            int scrub = -1;
            int skip = -1;
            int mark = -1;
            int clear = -1;
            for (int i = 0; i < downloads.getPreferenceCount(); i++) {
                String key = downloads.getPreference(i).getKey();
                if (Settings.SAVE_NAME_BY_POST.key.equals(key)) byPost = i;
                if (Settings.SAVE_POST_DATE.key.equals(key)) date = i;
                if (Settings.SAVE_PHOTO_METADATA.key.equals(key)) metadata = i;
                if (Settings.SAVE_PHOTO_SCRUB.key.equals(key)) scrub = i;
                if (Settings.DOWNLOAD_SKIP_SAVED.key.equals(key)) skip = i;
                if (Settings.DOWNLOAD_SAVED_MARK.key.equals(key)) mark = i;
                if (HushgramPreferenceFragment.CLEAR_DOWNLOAD_HISTORY.equals(key)) clear = i;
            }
            assertEquals(byPost + 1, date);
            assertEquals(date + 1, metadata);
            assertEquals(metadata + 1, scrub);

            // Date saves by when they were posted (#792) sits right under Name saves by post, off at first.
            Preference dateRow = downloads.getPreference(date);
            assertTrue(dateRow instanceof SwitchPreference);
            assertEquals("Date saves by when they were posted", String.valueOf(dateRow.getTitle()));
            assertTrue(String.valueOf(dateRow.getSummary()),
                    String.valueOf(dateRow.getSummary()).contains("the time its post went up"));
            assertFalse(((SwitchPreference) dateRow).isChecked());
            assertFalse(Settings.SAVE_POST_DATE.get());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SAVE_POST_DATE.key));
            assertEquals(scrub + 1, skip);
            // Mark what you've saved needs Skip's list, so it sits between Skip and Clear, and a feed
            // post's Download icon takes its dot, so a build with only Download any video has it (#792).
            assertEquals(skip + 1, mark);
            assertEquals(mark + 1, clear);

            // Remove hidden data from saved photos (#699) sits right under Add the source, off at first.
            Preference scrubRow = downloads.getPreference(scrub);
            assertTrue(scrubRow instanceof SwitchPreference);
            assertEquals("Remove hidden data from saved photos", String.valueOf(scrubRow.getTitle()));
            assertTrue(String.valueOf(scrubRow.getSummary()), String.valueOf(scrubRow.getSummary()).contains("FBMD"));
            assertFalse(((SwitchPreference) scrubRow).isChecked());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SAVE_PHOTO_SCRUB.key));
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SAVE_PHOTO_METADATA.key));

            Preference row = downloads.getPreference(skip);
            assertTrue(row instanceof SwitchPreference);
            assertEquals("Skip what's already saved", String.valueOf(row.getTitle()));
            assertTrue(String.valueOf(row.getSummary()), String.valueOf(row.getSummary()).contains("30 seconds"));
            assertFalse(((SwitchPreference) row).isChecked());
            assertFalse(Settings.DOWNLOAD_SKIP_SAVED.get());
            assertTrue(PatchFamily.VIDEO_DOWNLOAD.switches.contains(Settings.DOWNLOAD_SKIP_SAVED));
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.DOWNLOAD_SKIP_SAVED.key));

            String exported = new String(ConfigurationBackup.export(), StandardCharsets.UTF_8);
            assertTrue(exported.contains(Settings.DOWNLOAD_SKIP_SAVED.key));
            assertFalse("the download history went into a settings file", exported.contains("3100000000000000042"));
            assertFalse("the download history went into a settings file", exported.contains("content://media"));

            Preference clearRow = downloads.getPreference(clear);
            assertEquals("Clear download history", String.valueOf(clearRow.getTitle()));
            assertTrue("Clear download history doesn't act at once",
                    ((HushgramPreferenceFragment.Row) clearRow).actsOnTap());
            assertTrue(clearRow.getOnPreferenceClickListener().onPreferenceClick(clearRow));
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            assertEquals("Download history cleared.", ShadowToast.getTextOfLatestToast());
            assertEquals(0, SavesForTests.historyCount(context));
        }

        // Reels alone still save by the media's id, so the rows are there.
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            assertNotNull(page.findPreference(Settings.DOWNLOAD_SKIP_SAVED.key));
            assertNotNull(page.findPreference(HushgramPreferenceFragment.CLEAR_DOWNLOAD_HISTORY));
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.DOWNLOAD_SKIP_SAVED.key));

            // Mark what you've saved (#792) sits right under Skip, off at first, wherever a Download icon can take the dot.
            PreferenceGroup downloads = section(page.getPreferenceScreen(), "Downloads");
            int skip = -1;
            int mark = -1;
            for (int i = 0; i < downloads.getPreferenceCount(); i++) {
                String key = downloads.getPreference(i).getKey();
                if (Settings.DOWNLOAD_SKIP_SAVED.key.equals(key)) skip = i;
                if (Settings.DOWNLOAD_SAVED_MARK.key.equals(key)) mark = i;
            }
            assertEquals(skip + 1, mark);
            Preference markRow = downloads.getPreference(mark);
            assertTrue(markRow instanceof SwitchPreference);
            assertEquals("Mark what you've saved", String.valueOf(markRow.getTitle()));
            assertTrue(String.valueOf(markRow.getSummary()), String.valueOf(markRow.getSummary()).contains("green dot"));
            assertFalse(((SwitchPreference) markRow).isChecked());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.DOWNLOAD_SAVED_MARK.key));
        }

        // A story's Download button takes the dot too, so stories alone offer it.
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.STORY_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            assertNotNull(page.findPreference(Settings.DOWNLOAD_SAVED_MARK.key));
        }

        // And the Download icon under a feed post, so Download any video alone offers it (#792).
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VIDEO_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            assertNotNull(page.findPreference(Settings.DOWNLOAD_SAVED_MARK.key));
        }

        // Voice messages and profile pictures are never remembered, so alone they don't offer it.
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VOICE_MESSAGE, PatchFamily.PROFILE_PICTURE);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            assertNotNull(section(page.getPreferenceScreen(), "Downloads"));
            assertNull(page.findPreference(Settings.DOWNLOAD_SKIP_SAVED.key));
            assertNull(page.findPreference(HushgramPreferenceFragment.CLEAR_DOWNLOAD_HISTORY));
            assertNull(page.findPreference(Settings.DOWNLOAD_SAVED_MARK.key));
        }
    }

    /**
     * Vibrate when you tap Download (#792) sits right under Clear download history in any build with
     * one of HushGram's Download icons, starts off and goes in a settings file. Voice messages and
     * profile pictures alone have no such icon, so no row.
     */
    @Test
    public void vibrateOnDownloadSitsUnderClearDownloadHistoryWithAnyDownloadIcon() {
        for (PatchFamily family : EnumSet.of(PatchFamily.VIDEO_DOWNLOAD, PatchFamily.REEL_DOWNLOAD,
                PatchFamily.STORY_DOWNLOAD)) {
            PatchFamily.inBuildForTests = EnumSet.of(family);
            try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
                PreferenceGroup downloads = section(pageIn(controller).getPreferenceScreen(), "Downloads");
                int clear = -1;
                int tick = -1;
                for (int i = 0; i < downloads.getPreferenceCount(); i++) {
                    String key = downloads.getPreference(i).getKey();
                    if (HushgramPreferenceFragment.CLEAR_DOWNLOAD_HISTORY.equals(key)) clear = i;
                    if (Settings.DOWNLOAD_BUTTON_TICK.key.equals(key)) tick = i;
                }
                assertTrue(family + " has no row", tick > 0);
                assertEquals(family.name(), clear + 1, tick);
                Preference row = downloads.getPreference(tick);
                assertTrue(row instanceof SwitchPreference);
                assertEquals("Vibrate when you tap Download", String.valueOf(row.getTitle()));
                assertTrue(String.valueOf(row.getSummary()), String.valueOf(row.getSummary()).contains("touch feedback"));
                assertFalse("it starts off", ((SwitchPreference) row).isChecked());
                assertFalse("no restart needed", Settings.DOWNLOAD_BUTTON_TICK.rebootApp);
                assertTrue(ConfigurationBackup.eligible().containsKey(Settings.DOWNLOAD_BUTTON_TICK.key));
            }
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VOICE_MESSAGE, PatchFamily.PROFILE_PICTURE);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertNull(pageIn(controller).findPreference(Settings.DOWNLOAD_BUTTON_TICK.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.DOWNLOAD_BUTTON_TICK.key));
        }
    }

    @Test
    public void theFolderRowKeepsOneCleanNameAndSaysWhereSavesGo() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment.FolderRow folder = (HushgramPreferenceFragment.FolderRow)
                    pageIn(controller).findPreference(Settings.SAVE_FOLDER.key);
            assertNotNull("no folder row with a download in the build", folder);
            assertEquals("Videos go to " + L10n.isolate("Movies/Instagram") + " and photos to "
                    + L10n.isolate("Pictures/Instagram") + ".", String.valueOf(folder.getSummary()));
            assertEquals("Save", String.valueOf(folder.getPositiveButtonText()));
            assertEquals("Folder name", String.valueOf(folder.getEditText().getHint()));
            assertTrue(String.valueOf(folder.getDialogMessage()).contains(L10n.isolate("Instagram")));

            // What's typed reaches the row's check the way the dialog's OK sends it.
            Preference.OnPreferenceChangeListener ok = folder.getOnPreferenceChangeListener();
            assertFalse("a bad character was kept as typed", ok.onPreferenceChange(folder, "My:Clips"));
            ShadowLooper.idleMainLooper();
            assertEquals("My_Clips", folder.getText());
            assertEquals("My_Clips", Settings.SAVE_FOLDER.savedValue());
            assertEquals(HushgramPreferenceFragment.folderSummary("My_Clips"), String.valueOf(folder.getSummary()));
            assertEquals("Folder set to " + L10n.isolate("My_Clips") + ".", ShadowToast.getTextOfLatestToast());

            assertTrue("a clean name was changed", ok.onPreferenceChange(folder, "Clips"));
            folder.setText("Clips");
            ShadowLooper.idleMainLooper();
            assertEquals("Clips", Settings.SAVE_FOLDER.savedValue());

            assertFalse("an empty name was kept", ok.onPreferenceChange(folder, "  "));
            ShadowLooper.idleMainLooper();
            assertEquals("Instagram", folder.getText());
            assertEquals("Instagram", Settings.SAVE_FOLDER.savedValue());
        }
    }

    @Test
    public void aPathInTheFolderRowIsSentToChooseAFolder() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment.FolderRow folder = (HushgramPreferenceFragment.FolderRow)
                    pageIn(controller).findPreference(Settings.SAVE_FOLDER.key);
            Preference.OnPreferenceChangeListener ok = folder.getOnPreferenceChangeListener();
            assertTrue(ok.onPreferenceChange(folder, "Clips"));
            folder.setText("Clips");
            ShadowLooper.idleMainLooper();

            // Cleaned, this card path was a folder named after it under Movies on internal storage.
            for (String path : new String[] {"/storage/F929-FA97/Movies/Instagram", "../My/Clips", "My\\Clips"}) {
                assertFalse(path + " was kept", ok.onPreferenceChange(folder, path));
                ShadowLooper.idleMainLooper();
                assertEquals(path + " changed the row", "Clips", folder.getText());
                assertEquals(path + " changed the folder", "Clips", Settings.SAVE_FOLDER.savedValue());
                assertEquals("Use Choose a folder for a path or an SD card.", ShadowToast.getTextOfLatestToast());
            }

            assertTrue("the dialog doesn't say where a card goes",
                    String.valueOf(folder.getDialogMessage()).endsWith("use Choose a folder."));
        }
    }

    /**
     * #959: Comment media folder sits under the file name row with Save comment photo in the build,
     * starts blank, keeps one clean name, refuses a path, says where comment media goes and goes in
     * a settings file. Without the comment photo patch there's no row.
     */
    @Test
    public void theCommentMediaFolderRowKeepsOneCleanNameUnderTheFileName() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertNull("a comment media folder without Save comment photo",
                    pageIn(controller).findPreference(Settings.COMMENT_SAVE_FOLDER.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.COMMENT_SAVE_FOLDER.key));
        }
        String blank = "Photos, GIFs and videos you save from comments go with your other saves.";
        Context context = RuntimeEnvironment.getApplication();
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD, PatchFamily.COMMENT_PHOTO);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            int at = indexOfKey(rows, Settings.COMMENT_SAVE_FOLDER.key);
            assertEquals("the row isn't under the file name", indexOfKey(rows, Settings.FILENAME_TEMPLATE.key) + 1, at);
            // A folder of its own anywhere on the phone (#959), and the way back.
            Preference pick = rows.get(at + 1);
            assertEquals(Settings.COMMENT_SAVE_TREE.key, pick.getKey());
            assertEquals("Choose a comment media folder", String.valueOf(pick.getTitle()));
            assertEquals("Pick any folder on your phone or SD card for the photos, GIFs and videos you save from comments. "
                    + "Your other saves stay where they are.", String.valueOf(pick.getSummary()));
            assertEquals("Stop using that folder for comments", String.valueOf(rows.get(at + 2).getTitle()));
            assertFalse("a way back from no folder", rows.get(at + 2).isEnabled());
            assertEquals("Folder per account isn't under it", at + 3, indexOfKey(rows, Settings.SAVE_FOLDER_PER_ACCOUNT.key));
            HushgramPreferenceFragment.FolderRow folder = (HushgramPreferenceFragment.FolderRow) rows.get(at);
            assertEquals("Comment media folder", String.valueOf(folder.getTitle()));
            assertEquals("Folder name", String.valueOf(folder.getEditText().getHint()));
            assertEquals(blank, String.valueOf(folder.getSummary()));
            assertTrue(String.valueOf(folder.getDialogMessage()).endsWith("Leave it blank to keep them with your other saves."));
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.COMMENT_SAVE_FOLDER.key));

            Preference.OnPreferenceChangeListener ok = folder.getOnPreferenceChangeListener();
            assertFalse("a bad character was kept as typed", ok.onPreferenceChange(folder, " From:comments "));
            ShadowLooper.idleMainLooper();
            assertEquals("From_comments", folder.getText());
            assertEquals("From_comments", Settings.COMMENT_SAVE_FOLDER.savedValue());
            assertEquals(HushgramPreferenceFragment.folderSummary("From_comments"), String.valueOf(folder.getSummary()));
            assertEquals("Folder set to " + L10n.isolate("From_comments") + ".", ShadowToast.getTextOfLatestToast());

            assertFalse("a path was kept", ok.onPreferenceChange(folder, "Instagram/Comments"));
            ShadowLooper.idleMainLooper();
            assertEquals("From_comments", Settings.COMMENT_SAVE_FOLDER.savedValue());
            assertEquals("Use Choose a comment media folder for a path.", ShadowToast.getTextOfLatestToast());

            assertFalse("blank text was kept as typed", ok.onPreferenceChange(folder, "   "));
            ShadowLooper.idleMainLooper();
            assertEquals("", folder.getText());
            assertEquals("", Settings.COMMENT_SAVE_FOLDER.savedValue());
            assertEquals(blank, String.valueOf(folder.getSummary()));

            assertTrue("a clean name was changed", ok.onPreferenceChange(folder, "Comments"));
            folder.setText("Comments");
            ShadowLooper.idleMainLooper();
            assertEquals("Comments", Settings.COMMENT_SAVE_FOLDER.savedValue());
        }

        // With a folder picked for comments, that's where they go, and the name isn't used.
        SaveTreeTest.install();
        assertTrue(SaveTree.keep(context, SaveTreeTest.TREE, Settings.COMMENT_SAVE_TREE));
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            assertEquals("Photos, GIFs and videos you save from comments go to " + L10n.isolate("Download/.Insta")
                    + ". Tap to pick another folder.",
                    String.valueOf(page.findPreference(Settings.COMMENT_SAVE_TREE.key).getSummary()));
            assertEquals("Not used while you've picked a folder. Saves go there.",
                    String.valueOf(page.findPreference(Settings.COMMENT_SAVE_FOLDER.key).getSummary()));
        } finally {
            SaveTree.forget(context, Settings.COMMENT_SAVE_TREE);
        }

        // With a folder picked for every save, the comment media folder is a folder inside it.
        assertTrue(SaveTree.keep(context, SaveTreeTest.TREE));
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Preference row = pageIn(controller).findPreference(Settings.COMMENT_SAVE_FOLDER.key);
            assertEquals(L10n.f("Photos, GIFs and videos you save from comments go to %1$s inside the folder you picked.",
                    L10n.isolate("Comments")), String.valueOf(row.getSummary()));
        } finally {
            SaveTree.forget(context);
        }
    }

    /**
     * #1264: a folder of its own for chat photos and one for chat videos with Save chat photos and
     * videos in the build, and one for voice messages with Download voice messages, each with its
     * way back, next to the comment media folder rows. Each starts unset, says where it saves once
     * picked, lets go with a toast, and stays out of a settings file.
     */
    @Test
    public void eachKindOfChatSaveGetsAFolderRowAndAWayBack() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            assertNull("a chat photos folder without Save chat photos and videos",
                    page.findPreference(Settings.CHAT_PHOTO_SAVE_TREE.key));
            assertNull("a voice messages folder without Download voice messages",
                    page.findPreference(Settings.CHAT_VOICE_SAVE_TREE.key));
        }
        Context context = RuntimeEnvironment.getApplication();
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD, PatchFamily.COMMENT_PHOTO,
                PatchFamily.DM_MEDIA, PatchFamily.VOICE_MESSAGE);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            int at = indexOfKey(rows, HushgramPreferenceFragment.COMMENTS_WITH_SAVES) + 1;
            String[] keys = {Settings.CHAT_PHOTO_SAVE_TREE.key, HushgramPreferenceFragment.CHAT_PHOTOS_BACK,
                    Settings.CHAT_VIDEO_SAVE_TREE.key, HushgramPreferenceFragment.CHAT_VIDEOS_BACK,
                    Settings.CHAT_VOICE_SAVE_TREE.key, HushgramPreferenceFragment.CHAT_VOICE_BACK};
            String[] titles = {"Choose a chat photos folder", "Stop using that folder for chat photos",
                    "Choose a chat videos folder", "Stop using that folder for chat videos",
                    "Choose a voice messages folder", "Stop using that folder for voice messages"};
            for (int i = 0; i < keys.length; i++) {
                assertEquals(keys[i], rows.get(at + i).getKey());
                assertEquals(titles[i], String.valueOf(rows.get(at + i).getTitle()));
            }
            assertEquals("Pick any folder on your phone or SD card for the photos you save from chats. "
                    + "Your other saves stay where they are.", String.valueOf(rows.get(at).getSummary()));
            assertEquals("Pick any folder on your phone or SD card for the voice messages you save. "
                    + "Your other saves stay where they are.", String.valueOf(rows.get(at + 4).getSummary()));
            assertFalse("a way back from no folder", rows.get(at + 3).isEnabled());
            assertEquals("Folder per account isn't under them", at + 6,
                    indexOfKey(rows, Settings.SAVE_FOLDER_PER_ACCOUNT.key));
            for (String key : keys) assertFalse(key, ConfigurationBackup.eligible().containsKey(key));
        }

        SaveTreeTest.install();
        assertTrue(SaveTree.keep(context, SaveTreeTest.TREE, Settings.CHAT_VIDEO_SAVE_TREE));
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            assertEquals("Videos you save from chats go to " + L10n.isolate("Download/.Insta")
                    + ". Tap to pick another folder.",
                    String.valueOf(page.findPreference(Settings.CHAT_VIDEO_SAVE_TREE.key).getSummary()));
            Preference back = page.findPreference(HushgramPreferenceFragment.CHAT_VIDEOS_BACK);
            assertTrue(back.isEnabled());
            assertFalse("the chat photos way back with only a videos folder",
                    page.findPreference(HushgramPreferenceFragment.CHAT_PHOTOS_BACK).isEnabled());
            assertTrue(back.getOnPreferenceClickListener().onPreferenceClick(back));
            ShadowLooper.idleMainLooper();
            assertEquals("Chat videos go where they used to.", ShadowToast.getTextOfLatestToast());
            assertFalse(SaveTree.picked(Settings.CHAT_VIDEO_SAVE_TREE));
        } finally {
            SaveTree.forget(context, Settings.CHAT_VIDEO_SAVE_TREE);
        }
    }

    /**
     * The video file name's row, next to the folder, keeps the one clean template a save would use,
     * whatever is typed into it, says so in a toast when it changed what was typed, says what videos
     * and photos are named, and names every token in its dialog.
     */
    @Test
    public void theFileNameRowKeepsOneCleanTemplateNextToTheFolder() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<Preference> rows = rowsOf(pageIn(controller));
            int nameAt = indexOfKey(rows, Settings.FILENAME_TEMPLATE.key);
            assertTrue("no file name row with a download in the build",
                    nameAt >= 0 && rows.get(nameAt) instanceof HushgramPreferenceFragment.FileNameRow);
            HushgramPreferenceFragment.FileNameRow name = (HushgramPreferenceFragment.FileNameRow) rows.get(nameAt);
            // One album for photos and videos sits between them, under the folder it changes.
            assertEquals("the file name row isn't next to the folder", indexOfKey(rows, Settings.SAVE_FOLDER.key) + 2, nameAt);
            assertEquals(indexOfKey(rows, Settings.SAVE_ONE_ALBUM.key) + 1, nameAt);
            assertEquals("Download file name", String.valueOf(name.getTitle()));
            assertTrue(String.valueOf(name.getDialogMessage()).contains("{shortcode}"));
            assertTrue(String.valueOf(name.getDialogMessage()).contains(L10n.isolate("{display_name}")));
            // The photo prefix is HushGram's own, so the summary doesn't call it Instagram's.
            assertEquals("Videos are named " + L10n.isolate("IG_VID_{date}") + ". Photos are named "
                    + L10n.isolate("IG_IMG_") + " followed by the date and time.", String.valueOf(name.getSummary()));
            String message = String.valueOf(name.getDialogMessage());
            assertTrue(message, message.contains(L10n.isolate("{date}")) && message.contains(L10n.isolate("{video_id}"))
                    && message.contains(L10n.isolate("{owner}")) && message.contains(L10n.isolate("{posted}"))
                    && message.contains(L10n.isolate("IG_VID_{date}")) && message.contains("number on Instagram"));
            assertEquals("Save", String.valueOf(name.getPositiveButtonText()));
            assertEquals("File name", String.valueOf(name.getEditText().getHint()));

            Preference.OnPreferenceChangeListener ok = name.getOnPreferenceChangeListener();
            assertFalse("a path was kept as typed", ok.onPreferenceChange(name, "../Reels/{video_id}"));
            ShadowLooper.idleMainLooper();
            assertEquals("Reels_{video_id}", name.getText());
            assertEquals("Reels_{video_id}", Settings.FILENAME_TEMPLATE.savedValue());
            assertEquals(HushgramPreferenceFragment.fileNameSummary("Reels_{video_id}"), String.valueOf(name.getSummary()));
            assertEquals("File name set to " + L10n.isolate("Reels_{video_id}") + ".", ShadowToast.getTextOfLatestToast());

            // A name that would be the same for every video gets the date.
            assertFalse("a name with no token was kept", ok.onPreferenceChange(name, "Clip"));
            ShadowLooper.idleMainLooper();
            assertEquals("Clip_{date}", name.getText());
            assertEquals("Clip_{date}", Settings.FILENAME_TEMPLATE.savedValue());

            ShadowToast.reset();
            assertTrue("a clean template was changed", ok.onPreferenceChange(name, "{date} {video_id}"));
            name.setText("{date} {video_id}");
            ShadowLooper.idleMainLooper();
            assertEquals("{date} {video_id}", Settings.FILENAME_TEMPLATE.savedValue());
            assertNull("a clean template raised a toast", ShadowToast.getLatestToast());

            // A photo's own prefix can't name a video.
            assertFalse(ok.onPreferenceChange(name, "IG_IMG_{date}"));
            ShadowLooper.idleMainLooper();
            assertEquals("IG_VID_{date}", name.getText());

            assertFalse("an empty template was kept", ok.onPreferenceChange(name, " . "));
            ShadowLooper.idleMainLooper();
            assertEquals("IG_VID_{date}", name.getText());
            assertEquals("IG_VID_{date}", Settings.FILENAME_TEMPLATE.savedValue());

            assertTrue(ok.onPreferenceChange(name, "{shortcode}"));
            name.setText("{shortcode}");
            ShadowLooper.idleMainLooper();
            assertEquals("{shortcode}", Settings.FILENAME_TEMPLATE.savedValue());
            assertEquals("Videos and photos use " + L10n.isolate("{shortcode}")
                    + ". Unknown codes are left out.", name.getSummary().toString());

            // #961: the dialog names both caption tokens, a template with one is kept as typed, and
            // the summary says it names photos too.
            assertTrue(message, message.contains(L10n.isolate("{caption}"))
                    && message.contains(L10n.isolate("{caption_no_hashtags}")) && message.contains("without hashtags"));
            ShadowToast.reset();
            assertTrue("a caption template was changed", ok.onPreferenceChange(name, "{owner} {caption_no_hashtags}"));
            name.setText("{owner} {caption_no_hashtags}");
            ShadowLooper.idleMainLooper();
            assertEquals("{owner} {caption_no_hashtags}", Settings.FILENAME_TEMPLATE.savedValue());
            assertNull("a clean caption template raised a toast", ShadowToast.getLatestToast());
            assertEquals("Videos and photos use " + L10n.isolate("{owner} {caption_no_hashtags}")
                    + ". A post without a caption leaves it out.", name.getSummary().toString());
        }
    }

    /**
     * With Name saves by account and post time on, the file name row says its names are only for the
     * saves that switch can't name, and it drops that the moment the switch goes off.
     */
    @Test
    public void theFileNameRowSaysNameByPostTakesTheSavesItCanName() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD, PatchFamily.VIDEO_DOWNLOAD);
        String names = "Videos are named " + L10n.isolate("IG_VID_{date}") + ". Photos are named "
                + L10n.isolate("IG_IMG_") + " followed by the date and time.";
        String onlyLeftovers = " With Name saves by account and post time on, only a save that doesn't know who "
                + "posted or when is named this way.";
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = pageIn(controller);
            Preference name = page.findPreference(Settings.FILENAME_TEMPLATE.key);
            SwitchPreference byPost = (SwitchPreference) page.findPreference(Settings.SAVE_NAME_BY_POST.key);
            assertEquals(names, String.valueOf(name.getSummary()));

            byPost.setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(Settings.SAVE_NAME_BY_POST.savedValue());
            assertEquals(names + onlyLeftovers, String.valueOf(name.getSummary()));

            byPost.setChecked(false);
            ShadowLooper.idleMainLooper();
            assertEquals(names, String.valueOf(name.getSummary()));
        }
        assertEquals("Videos and photos use " + L10n.isolate("{shortcode}") + ". Unknown codes are left out."
                + onlyLeftovers, HushgramPreferenceFragment.fileNameSummary("{shortcode}", true));
    }

    /** The dialog's example is the name the save pipeline would give, and Cancel keeps the saved template. */
    @Test
    public void theFileNameExampleIsThePipelinesNameAndCancelKeepsTheTemplate() {
        assertEquals("Example_123456.mp4",
                HushgramPreferenceFragment.FileNameRow.previewName("Example_{video_id}", new java.util.Date(0)));
        assertEquals("eJA.mp4",
                HushgramPreferenceFragment.FileNameRow.previewName("{shortcode}", new java.util.Date(0)));
        assertEquals("the example left the poster and the caption out (#1213)", "username_Post caption #hashtag.mp4",
                HushgramPreferenceFragment.FileNameRow.previewName("{owner}_{caption}", new java.util.Date(0)));
        assertEquals("the example names the poster by the profile's name (#1103)", "Full name_username.mp4",
                HushgramPreferenceFragment.FileNameRow.previewName("{display_name}_{owner}", new java.util.Date(0)));
        assertEquals("Videos and photos use " + L10n.isolate("{owner}_{date}") + ".",
                HushgramPreferenceFragment.fileNameSummary("{owner}_{date}", false));
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment.FileNameRow name = (HushgramPreferenceFragment.FileNameRow)
                    pageIn(controller).findPreference(Settings.FILENAME_TEMPLATE.key);
            String before = Settings.FILENAME_TEMPLATE.savedValue();
            name.showDialog(null);
            ShadowLooper.idleMainLooper();
            name.getEditText().setText("Example_{video_id}");
            ((AlertDialog) name.getDialog()).getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            ShadowLooper.idleMainLooper();
            assertEquals(before, Settings.FILENAME_TEMPLATE.savedValue());
        }
    }

    /**
     * Unset, a dialog's Cancel is Android's own, in the activity's language rather than
     * Instagram's, and it read "Cancel" next to "Speichern". Every download dialog sets its own.
     */
    @Test
    @Config(qualifiers = "de")
    public void everyDownloadDialogCancelsInInstagramsLanguage() {
        assertEquals("Abbrechen", L10n.t("Cancel"));
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals("Abbrechen", String.valueOf(
                    HushgramPreferenceFragment.folderRow(controller.get()).getNegativeButtonText()));
            HushgramPreferenceFragment.FileNameRow name = HushgramPreferenceFragment.fileNameRow(controller.get());
            assertEquals(L10n.t("Save"), String.valueOf(name.getPositiveButtonText()));
            assertEquals("Abbrechen", String.valueOf(name.getNegativeButtonText()));
            assertEquals("Abbrechen", String.valueOf(
                    HushgramPreferenceFragment.qualityRow(controller.get()).getNegativeButtonText()));
        }
    }

    /** At a large font size the file name's long message pushed Save and Cancel under the keyboard. */
    @Test
    public void bothEditDialogsResizeAboveTheKeyboardInTheScreensColours() {
        assertResizes(Settings.SAVE_FOLDER.key);
        assertResizes(Settings.FILENAME_TEMPLATE.key);
        assertResizes(Settings.COMMENT_SAVE_FOLDER.key);
        HushgramPreferenceFragment.fitAboveKeyboard(null);
    }

    /** The quality list takes the screen's colours and offers each quality. */
    @Test
    public void theQualityListTakesTheScreensColours() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment.QualityRow row = (HushgramPreferenceFragment.QualityRow)
                    pageInDialog(controller).findPreference(Settings.DOWNLOAD_QUALITY.key);
            row.showDialog(null);
            ShadowLooper.idleMainLooper();
            try {
                AlertDialog list = (AlertDialog) row.getDialog();
                int titleId = list.getContext().getResources().getIdentifier("alertTitle", "id", "android");
                TextView title = list.findViewById(titleId);
                assertEquals("Download quality", String.valueOf(title.getText()));
                assertTrue("dialog titles wear HushGram's gradient", ShimmerTitle.wears(title));
                assertEquals(DownloadQuality.values().length, list.getListView().getAdapter().getCount());
            } finally {
                row.getDialog().dismiss();
            }
        }
    }

    private static void assertResizes(String key) {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD, PatchFamily.COMMENT_PHOTO);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            EditTextPreference row = (EditTextPreference) pageInDialog(controller).findPreference(key);
            assertNotNull("no row for " + key, row);
            if (row instanceof HushgramPreferenceFragment.FolderRow) {
                ((HushgramPreferenceFragment.FolderRow) row).showDialog(null);
            } else {
                ((HushgramPreferenceFragment.FileNameRow) row).showDialog(null);
            }
            ShadowLooper.idleMainLooper();
            try {
                int mode = row.getDialog().getWindow().getAttributes().softInputMode;
                assertEquals(key + " doesn't resize above the keyboard", WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
                        mode & WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST);
                assertTrue(key + "'s field has no outlined surface", row.getEditText().getBackground() instanceof GradientDrawable);
                assertEquals(ScreenColors.current().dialog,
                        ((GradientDrawable) row.getEditText().getBackground()).getColor().getDefaultColor());
            } finally {
                row.getDialog().dismiss();
            }
        }
    }

    /** The page on its own in the activity. */
    static HushgramPreferenceFragment pageIn(ActivityController<Activity> controller) {
        HushgramPreferenceFragment page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        return page;
    }

    /** The page as a person opens it, inside the settings dialog. */
    private static HushgramPreferenceFragment pageInDialog(ActivityController<Activity> controller) {
        SettingsDialog dialog = new SettingsDialog();
        dialog.show(controller.get().getFragmentManager(), "hushgram_settings");
        controller.get().getFragmentManager().executePendingTransactions();
        ShadowLooper.idleMainLooper();
        Fragment page = dialog.getChildFragmentManager().findFragmentById(SettingsDialog.CONTAINER_ID);
        assertTrue("no preference page", page instanceof HushgramPreferenceFragment);
        return (HushgramPreferenceFragment) page;
    }

    private static List<Preference> rowsOf(HushgramPreferenceFragment page) {
        List<Preference> rows = new ArrayList<>();
        collect(page.getPreferenceScreen(), rows);
        assertFalse("the screen has no rows", rows.isEmpty());
        return rows;
    }

    private static void collect(PreferenceGroup group, List<Preference> rows) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            if (preference instanceof PreferenceGroup) {
                collect((PreferenceGroup) preference, rows);
            } else {
                rows.add(preference);
            }
        }
    }

    private static int indexOfKey(List<Preference> rows, String key) {
        for (int i = 0; i < rows.size(); i++) {
            if (key.equals(rows.get(i).getKey())) return i;
        }
        return -1;
    }

    private static PreferenceGroup section(PreferenceScreen screen, String title) {
        for (int i = 0; i < screen.getPreferenceCount(); i++) {
            Preference preference = screen.getPreference(i);
            if (preference instanceof PreferenceGroup && title.equals(String.valueOf(preference.getTitle()))) {
                return (PreferenceGroup) preference;
            }
        }
        return null;
    }
}
