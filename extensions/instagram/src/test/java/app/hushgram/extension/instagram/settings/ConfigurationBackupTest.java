/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;

import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityManager;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import app.hushgram.extension.instagram.download.DownloadQuality;
import app.hushgram.extension.instagram.media.PlaybackQuality;
import app.hushgram.extension.instagram.stories.StoryButtonsPlace;
import app.hushgram.extension.instagram.stories.StoryRingColor;
import app.hushgram.extension.instagram.stories.StoryRingSize;
import app.hushgram.extension.instagram.stories.StoryRingThickness;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.preference.SharedPrefCategory;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {30, 37})
public class ConfigurationBackupTest {
    @Rule public final SettingsContextRule context = new SettingsContextRule();
    private SharedPreferences original;

    @Before public void setup() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37; // Instagram 453's target on every runtime.
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        original = Setting.preferences.preferences;
        ConfigurationBackup.forgetUndo();
        for (Setting<?> setting : ConfigurationBackup.eligible().values()) setting.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }

    @After public void restore() throws Exception {
        setStore(original);
        Utils.awaitBackgroundTasksForTests();
        PauseForTests.resume();
        ConfigurationBackup.forgetUndo();
        for (Setting<?> setting : ConfigurationBackup.eligible().values()) setting.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        PatchFamily.inBuildForTests = null;
    }

    @Test @Config(sdk = {28, 29, 37})
    public void staleActionAndExpiryCannotConsumeTheNextImport() throws Exception {
        ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)));
        long old = ConfigurationBackup.undoToken();
        long firstDeadline = ConfigurationBackup.undoDeadline(old);
        SystemClock.sleep(5_000);
        ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", true)));
        long current = ConfigurationBackup.undoToken();
        assertNotEquals(old, current);
        assertEquals(0, ConfigurationBackup.undoDeadline(old));
        assertNull(ConfigurationBackup.undo(old));
        SystemClock.sleep(firstDeadline - SystemClock.elapsedRealtime());
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertTrue(ConfigurationBackup.canUndo());
        assertNotNull(ConfigurationBackup.undo(current));
        assertFalse(Settings.HIDE_ADS.savedValue());
        assertNull(ConfigurationBackup.undo(current));
        assertEquals(0, ConfigurationBackup.undoToken());
    }

    @Test public void undoPreservesAChoiceChangedAwayAndBackAfterImport() throws Exception {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.AUTO);
        ConfigurationBackup.restore(file(entry(Settings.PLAYBACK_QUALITY.key, "enum", "HIGHEST")));
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.DATA_SAVER);
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        ConfigurationBackup.Result result = ConfigurationBackup.undo();
        assertEquals(PlaybackQuality.HIGHEST, Settings.PLAYBACK_QUALITY.savedValue());
        assertEquals(1, result.skipped);
        assertFalse(ConfigurationBackup.canUndo());
    }

    @Test public void processStateLossCannotLeaveAnAvailableUndo() throws Exception {
        ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)));
        long token = ConfigurationBackup.undoToken();
        ConfigurationBackup.forgetUndo();
        assertEquals(0, ConfigurationBackup.undoToken());
        assertEquals(0, ConfigurationBackup.undoDeadline(token));
        assertNull(ConfigurationBackup.undo(token));
        assertFalse(Settings.HIDE_ADS.savedValue());
    }

    /**
     * With every patch in the build, the backup holds every setting there is and still has room under the
     * entry cap for the ones to come, so exporting never fails as the settings grow.
     */
    @Test public void aFullBuildsBackupHoldsEverySettingWithRoomToGrow() throws Exception {
        int settings = ConfigurationBackup.eligible().size();
        assertTrue(settings + " settings against a cap of " + ConfigurationBackup.MAX_ENTRIES,
                settings + 128 <= ConfigurationBackup.MAX_ENTRIES);
        JSONObject values = new JSONObject(new String(ConfigurationBackup.export(), StandardCharsets.UTF_8)).getJSONObject("settings");
        assertEquals(settings, values.length());
        assertNotNull("the file it wrote opens again", ConfigurationBackup.restore(ConfigurationBackup.export()));
    }

    /** #711 and #784: the time switches under both seek bars go in the backup with the bars' other choices. */
    @Test public void theSeekBarsTimeSwitchesAreBackedUp() {
        java.util.Map<String, ?> settings = ConfigurationBackup.eligible();
        assertTrue(settings.containsKey(Settings.FEED_SEEK_TIME.key));
        assertTrue(settings.containsKey(Settings.FEED_SEEK_TIME_LEFT.key));
        assertTrue(settings.containsKey(Settings.FEED_SEEK_TIME_UNDER_TAGS.key));
        assertTrue(settings.containsKey(Settings.FEED_SEEK_TIME_TOP.key));
        assertTrue("#788", settings.containsKey(Settings.FEED_HIDE_COUNTDOWN.key));
        assertTrue(settings.containsKey(Settings.STORY_SEEK_TIME.key));
        assertTrue(settings.containsKey(Settings.STORY_SEEK_TIME_LEFT.key));
    }

    /**
     * #1091: a full build's backup holds every setting there is but for the few left out on purpose, so
     * a restore can put each one back. The Feed seek bar's music, edge, arrows and preview switches were missing.
     * HushGram's own settings only: the shared library's (stack traces, error toasts, its language and menu
     * icons) have no HushGram row, and the two it does show, Pause and Debug, have their own cases below.
     */
    @Test public void everySettingButTheOnesLeftOutOnPurposeIsBackedUp() throws Exception {
        java.util.Set<String> leftOut = java.util.Set.of(Settings.RISK_NOTICE_DISMISSED.key, Settings.LOCK_AGAIN.key,
                Settings.FRIENDS_TAB_SEEN.key, Settings.STORY_BUTTONS_BY_THUMB.key, Settings.SAVE_TREE.key,
                Settings.COMMENT_SAVE_TREE.key, Settings.CHAT_PHOTO_SAVE_TREE.key, Settings.CHAT_VIDEO_SAVE_TREE.key,
                Settings.CHAT_VOICE_SAVE_TREE.key);
        java.util.Map<String, Setting<?>> eligible = ConfigurationBackup.eligible();
        java.util.List<String> missing = new java.util.ArrayList<>();
        for (Field field : Settings.class.getDeclaredFields()) {
            if (!java.lang.reflect.Modifier.isPublic(field.getModifiers())
                    || !java.lang.reflect.Modifier.isStatic(field.getModifiers()) || !Setting.class.isAssignableFrom(field.getType())) continue;
            Setting<?> setting = (Setting<?>) field.get(null);
            if (setting.includeWithImportExport && !leftOut.contains(setting.key) && eligible.get(setting.key) != setting) {
                missing.add(field.getName());
            }
        }
        assertEquals(java.util.List.of(), missing);
    }

    /**
     * #1091: a restore puts every setting back to how HushGram comes before it applies the file, in one
     * save, so a setting the file doesn't name ends at its default rather than where it was. Undo puts
     * each one back.
     */
    @Test public void aRestorePutsWhatTheFileLeavesOutBackToItsDefault() throws Exception {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Settings.GLASS_TAB_BAR_OPACITY.save(65);
        Settings.FEED_SEEK_BAR_ON_EDGE.save(true);
        ConfigurationBackup.Result restored = ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)));
        assertEquals("the file's one entry", 1, restored.applied);
        assertFalse(Settings.HIDE_ADS.savedValue());
        assertEquals(PlaybackQuality.AUTO, Settings.PLAYBACK_QUALITY.savedValue());
        assertEquals(100, (int) Settings.GLASS_TAB_BAR_OPACITY.savedValue());
        assertFalse(Settings.FEED_SEEK_BAR_ON_EDGE.savedValue());

        assertNotNull(ConfigurationBackup.undo());
        assertTrue(Settings.HIDE_ADS.savedValue());
        assertEquals(PlaybackQuality.HIGHEST, Settings.PLAYBACK_QUALITY.savedValue());
        assertEquals(65, (int) Settings.GLASS_TAB_BAR_OPACITY.savedValue());
        assertTrue(Settings.FEED_SEEK_BAR_ON_EDGE.savedValue());
    }

    /** A file that leaves the locks out leaves them as they are: a restore never opens what a lock keeps shut. */
    @Test public void aRestoreLeavesTheLocksAFileDoesNotName() throws Exception {
        Settings.LOCK_MESSAGES.save(true);
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)));
        assertTrue(Settings.LOCK_MESSAGES.savedValue());
        assertEquals(PlaybackQuality.AUTO, Settings.PLAYBACK_QUALITY.savedValue());
    }

    /**
     * #1091: Reset all settings puts every setting a backup carries back to how HushGram comes, in one
     * save, and leaves the locks as they are. Undo puts each one back, and with nothing to put back
     * there's nothing to undo.
     */
    @Test public void resetAllPutsEverySettingBackAndUndoTakesItBack() throws Exception {
        assertTrue("nothing to put back", ConfigurationBackup.resetAll(() -> true).before.isEmpty());
        assertFalse(ConfigurationBackup.canUndo());

        boolean ads = !Settings.HIDE_ADS.defaultValue;
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Settings.GLASS_TAB_BAR_OPACITY.save(65);
        Settings.HIDE_ADS.save(ads);
        Settings.LOCK_MESSAGES.save(true);
        ConfigurationBackup.Result reset = ConfigurationBackup.resetAll(() -> true);
        assertEquals(java.util.Set.of(Settings.PLAYBACK_QUALITY, Settings.GLASS_TAB_BAR_OPACITY, Settings.HIDE_ADS),
                reset.before.keySet());
        assertEquals(PlaybackQuality.AUTO, Settings.PLAYBACK_QUALITY.savedValue());
        assertEquals(100, (int) Settings.GLASS_TAB_BAR_OPACITY.savedValue());
        assertEquals(Settings.HIDE_ADS.defaultValue, Settings.HIDE_ADS.savedValue());
        assertTrue("the lock stays on", Settings.LOCK_MESSAGES.savedValue());
        assertTrue(ConfigurationBackup.canUndo());

        assertNotNull(ConfigurationBackup.undo(ConfigurationBackup.undoToken()));
        assertEquals(PlaybackQuality.HIGHEST, Settings.PLAYBACK_QUALITY.savedValue());
        assertEquals(65, (int) Settings.GLASS_TAB_BAR_OPACITY.savedValue());
        assertEquals(ads, Settings.HIDE_ADS.savedValue());
        assertTrue(Settings.LOCK_MESSAGES.savedValue());
        assertFalse(ConfigurationBackup.canUndo());
    }

    @Test public void exportUsesSavedChoicesAndOnlyInstalledControls() throws Exception {
        Settings.HIDE_ADS.save(true);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        original.edit().putString("private-session", "secret-token").commit();
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS);
        JSONObject values = new JSONObject(new String(ConfigurationBackup.export(), StandardCharsets.UTF_8)).getJSONObject("settings");
        // 19 with Pause shortcut on the app icon (#1171), which every build has.
        assertEquals(19, values.length());
        assertFalse(values.getJSONObject(Settings.PAUSE_SHORTCUT.key).getBoolean("value"));
        assertFalse("#930", values.getJSONObject(Settings.SETTINGS_FOLLOW_DARK_MODE.key).getBoolean("value"));
        assertEquals("#872: the settings page's own name goes in, blank by default", "",
                values.getJSONObject(Settings.SETTINGS_HEADER_NAME.key).getString("value"));
        assertFalse("its logo stays on the phone", values.has(Settings.SETTINGS_HEADER_LOGO.key));
        assertFalse(values.getJSONObject(Settings.SETTINGS_LIGHT_LOOK.key).getBoolean("value"));
        assertFalse(values.getJSONObject(Settings.SETTINGS_INSTAGRAM_LOOK.key).getBoolean("value"));
        assertFalse("#923", values.getJSONObject(Settings.SETTINGS_MATERIAL_SWITCHES.key).getBoolean("value"));
        assertTrue(values.getJSONObject(Settings.CATEGORY_OWN_PAGE.key).getBoolean("value"));
        assertFalse(values.getJSONObject(Settings.DATE_SETTINGS_EXPORT.key).getBoolean("value"));
        assertTrue(values.getJSONObject(Settings.DESCRIPTIONS_BEHIND_INFO.key).getBoolean("value"));
        assertTrue(values.getJSONObject(Settings.SETTINGS_BLACK_LOOK.key).getBoolean("value"));
        assertTrue(values.getJSONObject(Settings.HIDE_ADS.key).getBoolean("value"));
        assertTrue(values.has(BaseSettings.DEBUG.key));
        assertEquals("OFF", values.getJSONObject(Settings.NAVIGATION_SETTINGS_TARGET.key).getString("value"));
        assertFalse(values.getJSONObject(Settings.HIDE_MENU_ROW.key).getBoolean("value"));
        assertFalse(values.getJSONObject(Settings.PROFILE_MENU_LONG_PRESS.key).getBoolean("value"));
        assertTrue("a pause doesn't change what the shortcut's switch exports",
                values.getJSONObject(Settings.SETTINGS_SHORTCUT.key).getBoolean("value"));
        assertTrue(values.getJSONObject(Settings.SETTINGS_LOGO_PRESS.key).getBoolean("value"));
        assertTrue("categories are the default page now (#80)", values.getJSONObject(Settings.CATEGORY_PAGES.key).getBoolean("value"));
        assertFalse(values.has(BaseSettings.PAUSED.key));
        assertFalse(values.has(BaseSettings.SAFE_MODE.key));
        assertFalse(values.has(BaseSettings.FIRST_TIME_APP_LAUNCHED.key));
        assertFalse(new String(ConfigurationBackup.export(), StandardCharsets.UTF_8).contains("secret-token"));
        assertFalse(values.has(Settings.DOWNLOAD_QUALITY.key));
    }

    @Test public void roundTripRestoresBooleansEnumsAndNamesTogetherEvenDuringPause() throws Exception {
        Settings.HIDE_ADS.save(false);
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Settings.DOWNLOAD_QUALITY.save(DownloadQuality.BEST);
        Settings.SAVE_FOLDER.save("Clips");
        Settings.FILENAME_TEMPLATE.save("Trip_{date}");
        byte[] file = ConfigurationBackup.export();
        Settings.HIDE_ADS.save(true);
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.AUTO);
        Settings.SAVE_FOLDER.resetToDefault();
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        ConfigurationBackup.Result result = ConfigurationBackup.restore(file);
        assertEquals(0, result.skipped);
        assertFalse(Settings.HIDE_ADS.savedValue());
        assertEquals(PlaybackQuality.HIGHEST, Settings.PLAYBACK_QUALITY.savedValue());
        assertEquals("Clips", Settings.SAVE_FOLDER.savedValue());
        assertEquals("Trip_{date}", Settings.FILENAME_TEMPLATE.savedValue());
        assertEquals("HIGHEST", original.getString(Settings.PLAYBACK_QUALITY.key, ""));
        assertTrue(ConfigurationBackup.canUndo());
    }

    @Test public void shortcodeTemplatesImportAndRoundTripWithoutAnAddedDate() throws Exception {
        ConfigurationBackup.Result imported = ConfigurationBackup.restore(file(
                entry(Settings.FILENAME_TEMPLATE.key, "string", "{shortcode}")));
        assertEquals(1, imported.applied);
        assertEquals(0, imported.skipped);
        assertEquals("{shortcode}", Settings.FILENAME_TEMPLATE.savedValue());
        byte[] exported = ConfigurationBackup.export();
        Settings.FILENAME_TEMPLATE.save("Old_{date}");
        assertEquals(0, ConfigurationBackup.restore(exported).skipped);
        assertEquals("{shortcode}", Settings.FILENAME_TEMPLATE.savedValue());
    }

    /** #961: a caption template is a template with a token, so it comes in and goes out as written. */
    @Test public void captionTemplatesImportAndRoundTripWithoutAnAddedDate() throws Exception {
        for (String template : new String[]{"{caption}", "{posted} {caption_no_hashtags}"}) {
            ConfigurationBackup.Result imported = ConfigurationBackup.restore(file(
                    entry(Settings.FILENAME_TEMPLATE.key, "string", template)));
            assertEquals(template, 1, imported.applied);
            assertEquals(template, 0, imported.skipped);
            assertEquals(template, Settings.FILENAME_TEMPLATE.savedValue());
            byte[] exported = ConfigurationBackup.export();
            Settings.FILENAME_TEMPLATE.save("Old_{date}");
            assertEquals(0, ConfigurationBackup.restore(exported).skipped);
            assertEquals(template, Settings.FILENAME_TEMPLATE.savedValue());
        }
    }

    /**
     * #959: the comment media folder goes out and comes back as a clean name or blank, the way its
     * row keeps it. A name its row would have changed, or a path, is skipped.
     */
    @Test public void theCommentMediaFolderRoundTripsAsACleanNameOrBlank() throws Exception {
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.COMMENT_SAVE_FOLDER.key));
        Settings.COMMENT_SAVE_FOLDER.save("From comments");
        byte[] exported = ConfigurationBackup.export();
        Settings.COMMENT_SAVE_FOLDER.resetToDefault();
        assertEquals(0, ConfigurationBackup.restore(exported).skipped);
        assertEquals("From comments", Settings.COMMENT_SAVE_FOLDER.savedValue());

        ConfigurationBackup.Result blank = ConfigurationBackup.restore(file(
                entry(Settings.COMMENT_SAVE_FOLDER.key, "string", "")));
        assertEquals(1, blank.applied);
        assertEquals("", Settings.COMMENT_SAVE_FOLDER.savedValue());

        Settings.COMMENT_SAVE_FOLDER.save("Comments");
        for (String unclean : new String[]{"../Outside", " Comments ", "Clips/Comments"}) {
            ConfigurationBackup.Result refused = ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)
                    + "," + entry(Settings.COMMENT_SAVE_FOLDER.key, "string", unclean)));
            assertEquals(unclean, 1, refused.applied);
            assertEquals(unclean, 1, refused.skipped);
            assertEquals(unclean, "Comments", Settings.COMMENT_SAVE_FOLDER.savedValue());
        }

        Settings.COMMENT_SAVE_FOLDER.resetToDefault();
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        assertFalse("its row isn't in a build without Save comment photo",
                ConfigurationBackup.eligible().containsKey(Settings.COMMENT_SAVE_FOLDER.key));
    }

    /** #990: the speeds a tap on the speed icon steps through go out and come back, and a list it never saves stays out. */
    @Test public void theSpeedIconsStepListExportsAndImports() throws Exception {
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SPEED_ON_BUTTON.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SPEED_BUTTON_STEPS.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SPEED_STEP_LIST.key));
        Settings.SPEED_BUTTON_STEPS.save(true);
        Settings.SPEED_STEP_LIST.save("0.5,1,2.5");
        byte[] exported = ConfigurationBackup.export();
        Settings.SPEED_BUTTON_STEPS.resetToDefault();
        Settings.SPEED_STEP_LIST.resetToDefault();
        assertEquals(0, ConfigurationBackup.restore(exported).skipped);
        assertTrue(Settings.SPEED_BUTTON_STEPS.savedValue());
        assertEquals("0.5,1,2.5", Settings.SPEED_STEP_LIST.savedValue());

        for (String unclean : new String[]{"2,1", "1,abc", "1", "", "1,1.5,9"}) {
            ConfigurationBackup.Result refused = ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)
                    + "," + entry(Settings.SPEED_STEP_LIST.key, "string", unclean)));
            assertEquals(unclean, 1, refused.applied);
            assertEquals(unclean, 1, refused.skipped);
            assertEquals(unclean, "0.5,1,2.5", Settings.SPEED_STEP_LIST.savedValue());
        }

        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        assertFalse("no speed icon without Keep the reel speed",
                ConfigurationBackup.eligible().containsKey(Settings.SPEED_STEP_LIST.key));
    }

    @Test public void unknownAndAbsentFamilyKeysSkipWithoutChangingThemOrPause() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS);
        Settings.DOWNLOAD_PHOTOS.save(false);
        BaseSettings.PAUSED.save(false);
        String entries = entry(Settings.HIDE_ADS.key, "boolean", false) + ","
                + entry(Settings.DOWNLOAD_PHOTOS.key, "boolean", true) + ","
                + entry(BaseSettings.PAUSED.key, "boolean", true) + ","
                + entry("future_key", "string", "ignored");
        ConfigurationBackup.Result result = ConfigurationBackup.restore(file(entries));
        assertEquals(1, result.applied);
        assertEquals(3, result.skipped);
        assertFalse(Settings.DOWNLOAD_PHOTOS.savedValue());
        assertFalse(BaseSettings.PAUSED.savedValue());
    }

    @Test public void malformedShapeSchemaDuplicatesAndUtf8CannotPartiallyApply() throws Exception {
        String first = entry(Settings.HIDE_ADS.key, "boolean", false);
        String[] entries = {
                first + "," + first,
                first + ",\"unknown\":{\"type\":\"boolean\",\"value\":false,\"value\":true}",
                first + ",\"unknown\":{\"type\":\"boolean\"}",
                first + ",\"unknown\":{\"type\":\"boolean\",\"value\":true,\"extra\":1}",
                first + ",\"unknown\":{\"type\":7,\"value\":true}",
                first + ",\"unknown\":true",
                first + ",\"bad key!\":{\"type\":\"boolean\",\"value\":true}",
        };
        for (String malformed : entries) rejected(file(malformed));
        rejected(new String(file(first), StandardCharsets.UTF_8).replace("\"schema\":1", "\"schema\":2").getBytes(StandardCharsets.UTF_8));
        rejected(new String(file(first), StandardCharsets.UTF_8).replace("\"schema\":1", "\"schema\":1.0").getBytes(StandardCharsets.UTF_8));
        rejected(new String(file(first), StandardCharsets.UTF_8).replace("HushGram", "OtherProject").getBytes(StandardCharsets.UTF_8));
        rejected(new byte[]{(byte) 0xc3, (byte) 0x28});
        rejected((new String(file(first), StandardCharsets.UTF_8) + "{}").getBytes(StandardCharsets.UTF_8));
    }

    // A file from a newer HushGram can name a choice this build lacks or carry a value it can't
    // read. Each of those used to refuse the whole file, so one entry cost every other choice in it.
    @Test public void entriesThisBuildCannotTakeSkipWhileTheRestApply() throws Exception {
        Settings.HIDE_REELS_TAB.save(false);
        String[] unusable = {
                entry(Settings.PLAYBACK_QUALITY.key, "enum", "P9999"),
                entry(Settings.PLAYBACK_QUALITY.key, "string", "HIGHEST"),
                entry(Settings.HIDE_REELS_TAB.key, "boolean", "true"),
                entry(Settings.HIDE_REELS_TAB.key, "enum", "TRUE"),
                "\"" + Settings.HIDE_REELS_TAB.key + "\":{\"type\":\"boolean\",\"value\":null}",
                entry(Settings.SAVE_FOLDER.key, "string", "../../Outside"),
                entry(Settings.SAVE_FOLDER.key, "boolean", true),
                entry(Settings.FILENAME_TEMPLATE.key, "string", "../bad.mp4"),
                entry(Settings.SHARING_DOMAIN.key, "string", "not a domain"),
                entry(Settings.SHARING_DOMAIN.key, "string", "192.168.1.1"),
                entry(Settings.SPOOF_LOCATION_PLACE.key, "string", "91,0"),
                entry(Settings.SPOOF_LOCATION_PLACE.key, "string", "somewhere"),
                entry(Settings.TAB_ORDER.key, "string", "FEED,FEED"),
                entry(Settings.TAB_ORDER.key, "string", "FEED, SEARCH"),
                entry(Settings.TAB_ORDER.key, "string", "FEED,NOT_A_TAB"),
                entry(Settings.CHAT_HEADER_MENU.key, "string", "SEEN,SEEN"),
                entry(Settings.CHAT_HEADER_MENU.key, "string", "SEEN, BLEND"),
                entry(Settings.CHAT_HEADER_MENU.key, "string", "SEEN,NOT_A_BUTTON"),
                entry(Settings.LIKE_ANIMATION.key, "string", "<heart>"),
                entry(Settings.LIKE_ANIMATION.key, "string", new String(new char[ConfigurationBackup.MAX_TEXT + 1]).replace('\0', 'A')),
                "\"future_key\":{\"type\":\"boolean\",\"value\":null}",
                "\"future_key\":{\"type\":\"enum\",\"value\":99}",
                "\"future_key\":{\"type\":\"number\",\"value\":3}",
        };
        for (String entry : unusable) {
            ConfigurationBackup.Result result = ConfigurationBackup.restore(
                    file(entry(Settings.HIDE_ADS.key, "boolean", false) + "," + entry));
            assertEquals(entry, 1, result.applied);
            assertEquals(entry, 1, result.skipped);
            assertFalse(entry, Settings.HIDE_ADS.savedValue());
            Settings.HIDE_ADS.resetToDefault();
            ConfigurationBackup.forgetUndo();
        }
        assertEquals(PlaybackQuality.AUTO, Settings.PLAYBACK_QUALITY.savedValue());
        assertFalse(Settings.HIDE_REELS_TAB.savedValue());
        for (Setting<?> text : new Setting<?>[]{Settings.SAVE_FOLDER, Settings.FILENAME_TEMPLATE,
                Settings.SHARING_DOMAIN, Settings.SPOOF_LOCATION_PLACE, Settings.TAB_ORDER, Settings.CHAT_HEADER_MENU,
                Settings.LIKE_ANIMATION}) {
            assertEquals(text.key, text.defaultValue, text.savedValue());
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS);
        ConfigurationBackup.Result absent = ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)
                + "," + entry(Settings.PLAYBACK_QUALITY.key, "enum", "P9999")));
        assertEquals(1, absent.applied);
        assertEquals(1, absent.skipped);
    }

    @Test public void textChoicesThatPassTheirOwnChecksApply() throws Exception {
        String entries = entry(Settings.SHARING_DOMAIN.key, "string", "dd.example.com") + ","
                + entry(Settings.SPOOF_LOCATION_PLACE.key, "string", "40.7128, -74.006") + ","
                + entry(Settings.TAB_ORDER.key, "string", "SEARCH,FEED") + ","
                + entry(Settings.LIKE_ANIMATION.key, "string", "FIRE") + ","
                + entry(Settings.SAVE_FOLDER.key, "string", "Clips") + ","
                + entry(Settings.CHAT_HEADER_MENU.key, "string", "SEEN,VIDEO_CALL");
        ConfigurationBackup.Result result = ConfigurationBackup.restore(file(entries));
        assertEquals(6, result.applied);
        assertEquals(0, result.skipped);
        assertEquals("dd.example.com", Settings.SHARING_DOMAIN.savedValue());
        assertEquals("40.7128, -74.006", Settings.SPOOF_LOCATION_PLACE.savedValue());
        assertEquals("SEARCH,FEED", Settings.TAB_ORDER.savedValue());
        assertEquals("FIRE", Settings.LIKE_ANIMATION.savedValue());
        assertEquals("Clips", Settings.SAVE_FOLDER.savedValue());
        assertEquals("SEEN,VIDEO_CALL", Settings.CHAT_HEADER_MENU.savedValue());
        // The Place row saves blank text as typed, so a file of one restores it.
        assertEquals(1, ConfigurationBackup.restore(file(entry(Settings.SPOOF_LOCATION_PLACE.key, "string", "  "))).applied);
        assertEquals("  ", Settings.SPOOF_LOCATION_PLACE.savedValue());
    }

    /**
     * The blocked words come back with their line breaks and up to the row's own limit, which is
     * longer than any other text's, and a list holding another control character is skipped (#192).
     */
    @Test public void blockedWordsRoundTripUpToTheirRowsLimit() throws Exception {
        String words = "spoiler, #ad\ngiveaway\r\nlink in bio";
        Settings.REELS_BLOCKED_WORDS.save(words);
        byte[] exported = ConfigurationBackup.export();
        Settings.REELS_BLOCKED_WORDS.resetToDefault();
        ConfigurationBackup.Result result = ConfigurationBackup.restore(exported);
        assertEquals(0, result.skipped);
        assertEquals(words, Settings.REELS_BLOCKED_WORDS.savedValue());
        ConfigurationBackup.forgetUndo();

        String longest = new String(new char[ConfigurationBackup.MAX_WORDS_TEXT]).replace('\0', 'a');
        assertEquals(1, ConfigurationBackup.restore(file(entry(Settings.REELS_BLOCKED_WORDS.key, "string", longest))).applied);
        assertEquals(longest, Settings.REELS_BLOCKED_WORDS.savedValue());
        ConfigurationBackup.forgetUndo();

        assertNull(ConfigurationBackup.accepted(Settings.REELS_BLOCKED_WORDS, "string", longest + "a"));
        assertNull(ConfigurationBackup.accepted(Settings.REELS_BLOCKED_WORDS, "string", "spoiler\tgiveaway"));
        assertNull(ConfigurationBackup.accepted(Settings.REELS_BLOCKED_WORDS, "string", "spoiler\u0000"));
        assertNull("other text keeps its own limit",
                ConfigurationBackup.accepted(Settings.LIKE_ANIMATION, "string", new String(new char[ConfigurationBackup.MAX_TEXT + 1]).replace('\0', 'A')));
        Settings.REELS_BLOCKED_WORDS.save("cat");
        ConfigurationBackup.Result refused = ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)
                + "," + entry(Settings.REELS_BLOCKED_WORDS.key, "string", "dog\u0007")));
        assertEquals(1, refused.applied);
        assertEquals(1, refused.skipped);
        assertEquals("cat", Settings.REELS_BLOCKED_WORDS.savedValue());
    }

    // A text choice added to the file without a check of its own would never restore; its default
    // must pass the check too, or a file exported before it was ever changed would lose it.
    @Test public void everyExportedTextChoiceHasACheckItsDefaultPasses() {
        for (Setting<?> setting : ConfigurationBackup.eligible().values()) {
            if (!(setting.defaultValue instanceof String)) continue;
            assertTrue(setting.key, ConfigurationBackup.textAllowed(setting, (String) setting.defaultValue));
            assertNotNull(setting.key, ConfigurationBackup.accepted(setting, "string", setting.defaultValue));
        }
    }

    // A full build passed 512 settings with Sort reels on profiles (#679), and every export threw.
    @Test public void aFullBuildExportsWithRoomToGrow() throws Exception {
        assertTrue(ConfigurationBackup.eligible().size() > 512);
        assertNotNull(ConfigurationBackup.export());
    }

    @Test public void byteAndEntryBoundsRejectOversizeAndAcceptExactlyTheCapsEntries() throws Exception {
        assertEquals(1024, ConfigurationBackup.MAX_ENTRIES);
        StringBuilder entries = new StringBuilder();
        for (int i = 0; i < ConfigurationBackup.MAX_ENTRIES; i++) {
            if (i != 0) entries.append(',');
            entries.append(entry("future_" + i, "boolean", false));
        }
        assertEquals(ConfigurationBackup.MAX_ENTRIES, ConfigurationBackup.restore(file(entries.toString())).skipped);
        rejected(file(entries + "," + entry("extra", "boolean", true)));
        rejected(new byte[ConfigurationBackup.MAX_BYTES + 1]);
        assertEquals(ConfigurationBackup.MAX_BYTES, ConfigurationBackup.read(
                new ByteArrayInputStream(new byte[ConfigurationBackup.MAX_BYTES])).length);
        try {
            ConfigurationBackup.read(new ByteArrayInputStream(new byte[ConfigurationBackup.MAX_BYTES + 1]));
            fail("Oversized provider stream accepted");
        } catch (IOException expected) { }
    }

    @Test public void undoIsOneUseAndRestartRequirementsDescribeActualChanges() throws Exception {
        ConfigurationBackup.Result applied = ConfigurationBackup.restore(file(entry(Settings.HIDE_META_AI_SEARCH.key, "boolean", false)));
        assertTrue(applied.restart);
        assertFalse(Settings.HIDE_META_AI_SEARCH.savedValue());
        assertTrue(ConfigurationBackup.undo().restart);
        assertTrue(Settings.HIDE_META_AI_SEARCH.savedValue());
        assertNull(ConfigurationBackup.undo());
        assertFalse(ConfigurationBackup.restore(file(entry(Settings.HIDE_META_AI_SEARCH.key, "boolean", true))).restart);
        assertFalse(ConfigurationBackup.canUndo());
    }

    // The ring's color travels beside its size: a file carries it by name and gives it back, and a
    // name this build has no color for is skipped while the size beside it applies.
    @Test public void ringColorIsCarriedAndRestoredBesideTheSize() throws Exception {
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_RING_COLOR.key));
        Settings.STORY_RING_COLOR.save(StoryRingColor.GOLD);
        JSONObject values = new JSONObject(new String(ConfigurationBackup.export(), StandardCharsets.UTF_8)).getJSONObject("settings");
        assertEquals("GOLD", values.getJSONObject(Settings.STORY_RING_COLOR.key).getString("value"));
        assertEquals("INSTAGRAM", values.getJSONObject(Settings.STORY_RING_SCALE.key).getString("value"));
        Settings.STORY_RING_COLOR.resetToDefault();

        ConfigurationBackup.Result restored = ConfigurationBackup.restore(file(
                entry(Settings.STORY_RING_COLOR.key, "enum", "BLUE") + "," + entry(Settings.STORY_RING_SCALE.key, "enum", "LARGER")));
        assertEquals(2, restored.applied);
        assertTrue("a new color shows after a restart", restored.restart);
        assertEquals(StoryRingColor.BLUE, Settings.STORY_RING_COLOR.savedValue());
        assertEquals(StoryRingSize.LARGER, Settings.STORY_RING_SCALE.savedValue());
        ConfigurationBackup.forgetUndo();

        ConfigurationBackup.Result unknown = ConfigurationBackup.restore(file(
                entry(Settings.STORY_RING_COLOR.key, "enum", "GREEN") + "," + entry(Settings.STORY_RING_SCALE.key, "enum", "SMALLER")));
        assertEquals(1, unknown.applied);
        assertEquals(1, unknown.skipped);
        assertEquals(StoryRingColor.BLUE, Settings.STORY_RING_COLOR.savedValue());
        assertEquals(StoryRingSize.SMALLER, Settings.STORY_RING_SCALE.savedValue());
    }

    // The ring's thickness (#528) travels by name beside the color, and a name this build has no
    // thickness for is skipped while the color beside it applies.
    @Test public void ringThicknessIsCarriedAndRestoredBesideTheColor() throws Exception {
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_RING_THICKNESS.key));
        Settings.STORY_RING_THICKNESS.save(StoryRingThickness.PERCENT_150);
        JSONObject values = new JSONObject(new String(ConfigurationBackup.export(), StandardCharsets.UTF_8)).getJSONObject("settings");
        assertEquals("PERCENT_150", values.getJSONObject(Settings.STORY_RING_THICKNESS.key).getString("value"));
        Settings.STORY_RING_THICKNESS.resetToDefault();

        ConfigurationBackup.Result restored = ConfigurationBackup.restore(file(
                entry(Settings.STORY_RING_THICKNESS.key, "enum", "PERCENT_50") + "," + entry(Settings.STORY_RING_COLOR.key, "enum", "TEAL")));
        assertEquals(2, restored.applied);
        assertTrue("a new thickness shows after a restart", restored.restart);
        assertEquals(StoryRingThickness.PERCENT_50, Settings.STORY_RING_THICKNESS.savedValue());
        ConfigurationBackup.forgetUndo();

        ConfigurationBackup.Result unknown = ConfigurationBackup.restore(file(
                entry(Settings.STORY_RING_THICKNESS.key, "enum", "PERCENT_300") + "," + entry(Settings.STORY_RING_COLOR.key, "enum", "RED")));
        assertEquals(1, unknown.applied);
        assertEquals(1, unknown.skipped);
        assertEquals(StoryRingThickness.PERCENT_50, Settings.STORY_RING_THICKNESS.savedValue());
        assertEquals(StoryRingColor.RED, Settings.STORY_RING_COLOR.savedValue());

        Settings.STORY_RING_THICKNESS.resetToDefault();
        Settings.STORY_RING_COLOR.resetToDefault();
        PatchFamily.inBuildForTests = EnumSet.complementOf(EnumSet.of(PatchFamily.STORY_RING));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.STORY_RING_THICKNESS.key));
    }

    // The colors typed for Custom (#696) travel as #RRGGBB beside the ring color, and anything else
    // in a file (a word, small letters, a color with no #) is skipped while the rest applies.
    @Test public void customRingColorsAreCarriedAndRestoredAsHexColors() throws Exception {
        try {
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_RING_CUSTOM.key));
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_RING_CUSTOM_END.key));
            Settings.STORY_RING_COLOR.save(StoryRingColor.CUSTOM);
            Settings.STORY_RING_CUSTOM.save("#4A6B82");
            Settings.STORY_RING_CUSTOM_END.save("#FF8A00");
            JSONObject values = new JSONObject(new String(ConfigurationBackup.export(), StandardCharsets.UTF_8)).getJSONObject("settings");
            assertEquals("CUSTOM", values.getJSONObject(Settings.STORY_RING_COLOR.key).getString("value"));
            assertEquals("#4A6B82", values.getJSONObject(Settings.STORY_RING_CUSTOM.key).getString("value"));
            assertEquals("#FF8A00", values.getJSONObject(Settings.STORY_RING_CUSTOM_END.key).getString("value"));
            Settings.STORY_RING_COLOR.resetToDefault();
            Settings.STORY_RING_CUSTOM.resetToDefault();
            Settings.STORY_RING_CUSTOM_END.resetToDefault();

            ConfigurationBackup.Result restored = ConfigurationBackup.restore(file(
                    entry(Settings.STORY_RING_COLOR.key, "enum", "CUSTOM") + ","
                            + entry(Settings.STORY_RING_CUSTOM.key, "string", "#4A6B82") + ","
                            + entry(Settings.STORY_RING_CUSTOM_END.key, "string", "")));
            assertEquals(3, restored.applied);
            assertTrue("a new color shows after a restart", restored.restart);
            assertEquals(StoryRingColor.CUSTOM, Settings.STORY_RING_COLOR.savedValue());
            assertEquals("#4A6B82", Settings.STORY_RING_CUSTOM.savedValue());
            assertEquals("", Settings.STORY_RING_CUSTOM_END.savedValue());
            ConfigurationBackup.forgetUndo();

            ConfigurationBackup.Result refused = ConfigurationBackup.restore(file(
                    entry(Settings.STORY_RING_CUSTOM.key, "string", "teal") + ","
                            + entry(Settings.STORY_RING_CUSTOM_END.key, "string", "#ff8a00") + ","
                            + entry(Settings.STORY_RING_COLOR.key, "enum", "GOLD")));
            assertEquals(1, refused.applied);
            assertEquals(2, refused.skipped);
            assertEquals("#4A6B82", Settings.STORY_RING_CUSTOM.savedValue());
            assertEquals("", Settings.STORY_RING_CUSTOM_END.savedValue());
            assertEquals(StoryRingColor.GOLD, Settings.STORY_RING_COLOR.savedValue());
            ConfigurationBackup.forgetUndo();
            assertFalse(ConfigurationBackup.textAllowed(Settings.STORY_RING_CUSTOM, "4A6B82"));

            PatchFamily.inBuildForTests = EnumSet.complementOf(EnumSet.of(PatchFamily.STORY_RING));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.STORY_RING_CUSTOM.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.STORY_RING_CUSTOM_END.key));
        } finally {
            Settings.STORY_RING_COLOR.resetToDefault();
            Settings.STORY_RING_CUSTOM.resetToDefault();
            Settings.STORY_RING_CUSTOM_END.resetToDefault();
        }
    }

    // The glass sliders (#391) travel as whole numbers and come back without a restart. A number outside
    // the slider's range, or one that isn't a whole number, is skipped while the rest of the file applies.
    @Test public void glassSlidersRoundTripAsWholeNumbersInsideTheirRange() throws Exception {
        Settings.GLASS_TAB_BAR_OPACITY.save(65);
        Settings.GLASS_TAB_BAR_BLUR_RADIUS.save(36);
        byte[] exported = ConfigurationBackup.export();
        JSONObject values = new JSONObject(new String(exported, StandardCharsets.UTF_8)).getJSONObject("settings");
        assertEquals("integer", values.getJSONObject(Settings.GLASS_TAB_BAR_OPACITY.key).getString("type"));
        assertEquals(65, values.getJSONObject(Settings.GLASS_TAB_BAR_OPACITY.key).getInt("value"));
        assertEquals(36, values.getJSONObject(Settings.GLASS_TAB_BAR_BLUR_RADIUS.key).getInt("value"));
        Settings.GLASS_TAB_BAR_OPACITY.resetToDefault();
        Settings.GLASS_TAB_BAR_BLUR_RADIUS.resetToDefault();

        ConfigurationBackup.Result restored = ConfigurationBackup.restore(exported);
        assertEquals(0, restored.skipped);
        assertFalse("the sliders show at once", restored.restart);
        assertEquals(65, (int) Settings.GLASS_TAB_BAR_OPACITY.savedValue());
        assertEquals(36, (int) Settings.GLASS_TAB_BAR_BLUR_RADIUS.savedValue());
        assertEquals("65", original.getString(Settings.GLASS_TAB_BAR_OPACITY.key, ""));
        ConfigurationBackup.forgetUndo();

        for (String entry : new String[]{
                entry(Settings.GLASS_TAB_BAR_OPACITY.key, "integer", 151),
                entry(Settings.GLASS_TAB_BAR_OPACITY.key, "integer", -1),
                entry(Settings.GLASS_TAB_BAR_OPACITY.key, "integer", 12.5),
                entry(Settings.GLASS_TAB_BAR_OPACITY.key, "integer", "80"),
                entry(Settings.GLASS_TAB_BAR_OPACITY.key, "enum", "FROSTED"),
                entry(Settings.GLASS_TAB_BAR_BLUR_RADIUS.key, "integer", 1),
                entry(Settings.GLASS_TAB_BAR_BLUR_RADIUS.key, "integer", 49),
                entry(Settings.GLASS_TAB_BAR_BLUR_RADIUS.key, "string", "20"),
        }) {
            // The file names the other slider too, since one it leaves out goes back to its default (#1091).
            String other = entry.contains(Settings.GLASS_TAB_BAR_OPACITY.key)
                    ? entry(Settings.GLASS_TAB_BAR_BLUR_RADIUS.key, "integer", 36) : entry(Settings.GLASS_TAB_BAR_OPACITY.key, "integer", 65);
            ConfigurationBackup.Result refused = ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false) + "," + entry + "," + other));
            assertEquals(entry, 1, refused.skipped);
            assertFalse(entry, Settings.HIDE_ADS.savedValue());
            assertEquals(entry, 65, (int) Settings.GLASS_TAB_BAR_OPACITY.savedValue());
            assertEquals(entry, 36, (int) Settings.GLASS_TAB_BAR_BLUR_RADIUS.savedValue());
            Settings.HIDE_ADS.resetToDefault();
            ConfigurationBackup.forgetUndo();
        }
        assertEquals(0, ConfigurationBackup.accepted(Settings.GLASS_TAB_BAR_OPACITY, "integer", 0));
        assertEquals(150, ConfigurationBackup.accepted(Settings.GLASS_TAB_BAR_OPACITY, "integer", 150));
        assertEquals(2, ConfigurationBackup.accepted(Settings.GLASS_TAB_BAR_BLUR_RADIUS, "integer", 2));
        assertEquals(48, ConfigurationBackup.accepted(Settings.GLASS_TAB_BAR_BLUR_RADIUS, "integer", 48));
    }

    // A file an older build exported carries the glass steps under their old keys. Each comes back as the
    // value it drew, a step this build never had is skipped, and a file that carries a slider too keeps the slider.
    @Test public void glassStepsFromAnOlderFileComeBackAsTheValueTheyDrew() throws Exception {
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.OLD_GLASS_BLUR_KEY));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.OLD_GLASS_OPACITY_KEY));
        ConfigurationBackup.Result restored = ConfigurationBackup.restore(file(
                entry(Settings.OLD_GLASS_BLUR_KEY, "enum", "STRONG") + "," + entry(Settings.OLD_GLASS_OPACITY_KEY, "enum", "FROSTED")));
        assertEquals(2, restored.applied);
        assertEquals(0, restored.skipped);
        assertEquals(30, (int) Settings.GLASS_TAB_BAR_BLUR_RADIUS.savedValue());
        assertEquals(135, (int) Settings.GLASS_TAB_BAR_OPACITY.savedValue());
        assertFalse("nothing is saved under the old keys", original.contains(Settings.OLD_GLASS_BLUR_KEY));
        assertFalse(original.contains(Settings.OLD_GLASS_OPACITY_KEY));
        ConfigurationBackup.forgetUndo();

        ConfigurationBackup.Result light = ConfigurationBackup.restore(file(
                entry(Settings.OLD_GLASS_BLUR_KEY, "enum", "LIGHT") + "," + entry(Settings.OLD_GLASS_OPACITY_KEY, "enum", "CLEAR")));
        assertEquals(2, light.applied);
        assertEquals(9, (int) Settings.GLASS_TAB_BAR_BLUR_RADIUS.savedValue());
        assertEquals(50, (int) Settings.GLASS_TAB_BAR_OPACITY.savedValue());
        ConfigurationBackup.forgetUndo();

        ConfigurationBackup.Result unknown = ConfigurationBackup.restore(file(
                entry(Settings.OLD_GLASS_BLUR_KEY, "enum", "HEAVY") + "," + entry(Settings.OLD_GLASS_OPACITY_KEY, "string", "STANDARD")
                        + "," + entry(Settings.HIDE_ADS.key, "boolean", false)));
        assertEquals(1, unknown.applied);
        assertEquals(2, unknown.skipped);
        assertEquals(9, (int) Settings.GLASS_TAB_BAR_BLUR_RADIUS.savedValue());
        assertEquals(50, (int) Settings.GLASS_TAB_BAR_OPACITY.savedValue());
        ConfigurationBackup.forgetUndo();

        ConfigurationBackup.Result both = ConfigurationBackup.restore(file(
                entry(Settings.OLD_GLASS_BLUR_KEY, "enum", "STRONG") + "," + entry(Settings.GLASS_TAB_BAR_BLUR_RADIUS.key, "integer", 12)));
        assertEquals(1, both.applied);
        assertEquals(1, both.skipped);
        assertEquals(12, (int) Settings.GLASS_TAB_BAR_BLUR_RADIUS.savedValue());
        ConfigurationBackup.forgetUndo();

        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS);
        assertNull("no glass bar in the build, no slider to carry a step to", ConfigurationBackup.oldGlassStep(
                Settings.OLD_GLASS_BLUR_KEY, "enum", "STRONG", ConfigurationBackup.eligible()));
    }

    // A step saved on the phone by an older build becomes the slider's value the first time this build's
    // settings load, its key goes, and a slider the user already moved is left alone (#391).
    @Test public void glassStepsSavedByAnOlderBuildCarryOverOnceToTheSliders() {
        original.edit().putString(Settings.OLD_GLASS_BLUR_KEY, "STRONG").putString(Settings.OLD_GLASS_OPACITY_KEY, "CLEAR").commit();
        Settings.carryOverGlassSteps();
        assertEquals(30, (int) Settings.GLASS_TAB_BAR_BLUR_RADIUS.savedValue());
        assertEquals(50, (int) Settings.GLASS_TAB_BAR_OPACITY.savedValue());
        assertFalse(original.contains(Settings.OLD_GLASS_BLUR_KEY));
        assertFalse(original.contains(Settings.OLD_GLASS_OPACITY_KEY));

        original.edit().putString(Settings.OLD_GLASS_BLUR_KEY, "LIGHT").putString(Settings.OLD_GLASS_OPACITY_KEY, "FROSTED").commit();
        Settings.carryOverGlassSteps();
        assertEquals("the slider already moved, so the step is dropped", 30, (int) Settings.GLASS_TAB_BAR_BLUR_RADIUS.savedValue());
        assertEquals(50, (int) Settings.GLASS_TAB_BAR_OPACITY.savedValue());
        assertFalse(original.contains(Settings.OLD_GLASS_BLUR_KEY));
        assertFalse(original.contains(Settings.OLD_GLASS_OPACITY_KEY));

        Settings.GLASS_TAB_BAR_BLUR_RADIUS.resetToDefault();
        Settings.GLASS_TAB_BAR_OPACITY.resetToDefault();
        original.edit().putString(Settings.OLD_GLASS_BLUR_KEY, "HEAVY").putString(Settings.OLD_GLASS_OPACITY_KEY, "STANDARD").commit();
        Settings.carryOverGlassSteps();
        assertEquals("a step this build never had leaves the slider where it starts", 8, (int) Settings.GLASS_TAB_BAR_BLUR_RADIUS.savedValue());
        assertEquals(100, (int) Settings.GLASS_TAB_BAR_OPACITY.savedValue());
        assertFalse(original.contains(Settings.OLD_GLASS_BLUR_KEY));
        assertFalse(original.contains(Settings.OLD_GLASS_OPACITY_KEY));
        assertFalse("standard saves nothing", original.contains(Settings.GLASS_TAB_BAR_OPACITY.key));
    }

    // A file an older build exported carries Keep the place. On, the place is left out of the pick under
    // Hide the line under names; off, every group is picked. A file with the pick too keeps the pick, and
    // every export writes both picks and the reels' line count, never the old key (#771).
    @Test public void keepThePlaceFromAnOlderFileBecomesThePick() throws Exception {
        try {
            JSONObject values = new JSONObject(new String(ConfigurationBackup.export(), StandardCharsets.UTF_8)).getJSONObject("settings");
            assertTrue(values.has(Settings.FEED_HEADER_LINE_HIDDEN.key));
            assertTrue(values.has(Settings.REEL_HEADER_LINE_HIDDEN.key));
            assertTrue(values.has(Settings.REEL_CAPTION_LINES.key));
            assertTrue(values.has(Settings.HIDE_FEED_HASHTAGS.key));
            assertTrue(values.has(Settings.HIDE_REEL_HASHTAGS.key));
            assertFalse(values.has(Settings.KEEP_FEED_HEADER_PLACE_KEY));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.KEEP_FEED_HEADER_PLACE_KEY));

            ConfigurationBackup.Result kept = ConfigurationBackup.restore(file(entry(Settings.KEEP_FEED_HEADER_PLACE_KEY, "boolean", true)));
            assertEquals(1, kept.applied);
            assertEquals(0, kept.skipped);
            assertEquals("SONG,SUGGESTED,OTHER", Settings.FEED_HEADER_LINE_HIDDEN.savedValue());
            assertFalse("nothing is saved under the old key", original.contains(Settings.KEEP_FEED_HEADER_PLACE_KEY));
            ConfigurationBackup.forgetUndo();

            ConfigurationBackup.restore(file(entry(Settings.KEEP_FEED_HEADER_PLACE_KEY, "boolean", false)));
            assertEquals(app.hushgram.extension.instagram.feed.HeaderLine.ALL, Settings.FEED_HEADER_LINE_HIDDEN.savedValue());
            ConfigurationBackup.forgetUndo();

            ConfigurationBackup.Result both = ConfigurationBackup.restore(file(entry(Settings.KEEP_FEED_HEADER_PLACE_KEY, "boolean", true)
                    + "," + entry(Settings.FEED_HEADER_LINE_HIDDEN.key, "string", "PLACE")));
            assertEquals(1, both.applied);
            assertEquals(1, both.skipped);
            assertEquals("PLACE", Settings.FEED_HEADER_LINE_HIDDEN.savedValue());
            ConfigurationBackup.forgetUndo();

            ConfigurationBackup.Result picks = ConfigurationBackup.restore(file(
                    entry(Settings.REEL_HEADER_LINE_HIDDEN.key, "string", "SONG,OTHER")
                            + "," + entry(Settings.REEL_CAPTION_LINES.key, "enum", "THREE")
                            + "," + entry(Settings.HIDE_REEL_HASHTAGS.key, "boolean", true)
                            + "," + entry(Settings.FEED_HEADER_LINE_HIDDEN.key, "string", "OTHER,SONG")));
            assertEquals(3, picks.applied);
            assertEquals("a pick in an order the list never saves is left out", 1, picks.skipped);
            assertEquals("SONG,OTHER", Settings.REEL_HEADER_LINE_HIDDEN.savedValue());
            assertEquals(app.hushgram.extension.instagram.feed.CaptionLines.THREE, Settings.REEL_CAPTION_LINES.savedValue());
            assertTrue(Settings.HIDE_REEL_HASHTAGS.savedValue());
            assertEquals("PLACE", Settings.FEED_HEADER_LINE_HIDDEN.savedValue());
            ConfigurationBackup.forgetUndo();

            PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS);
            assertNull("no line under names in the build, no pick to carry the place to", ConfigurationBackup.oldKeptPlace(
                    Settings.KEEP_FEED_HEADER_PLACE_KEY, "boolean", true, ConfigurationBackup.eligible()));
        } finally {
            Settings.FEED_HEADER_LINE_HIDDEN.resetToDefault();
            Settings.REEL_HEADER_LINE_HIDDEN.resetToDefault();
            Settings.REEL_CAPTION_LINES.resetToDefault();
            Settings.HIDE_REEL_HASHTAGS.resetToDefault();
        }
    }

    // Keep the place saved on the phone by an older build leaves the place out of the pick the first time
    // this build's settings load, and its key goes. A pick already changed is left alone (#771).
    @Test public void keepThePlaceSavedByAnOlderBuildCarriesOverOnceToThePick() {
        try {
            original.edit().putBoolean(Settings.KEEP_FEED_HEADER_PLACE_KEY, true).commit();
            Settings.carryOverKeptPlace();
            assertEquals("SONG,SUGGESTED,OTHER", Settings.FEED_HEADER_LINE_HIDDEN.savedValue());
            assertFalse(original.contains(Settings.KEEP_FEED_HEADER_PLACE_KEY));
            Settings.FEED_HEADER_LINE_HIDDEN.resetToDefault();
            Settings.carryOverKeptPlace();
            assertEquals("once: with the key gone, nothing carries again", app.hushgram.extension.instagram.feed.HeaderLine.ALL,
                    Settings.FEED_HEADER_LINE_HIDDEN.savedValue());

            Settings.FEED_HEADER_LINE_HIDDEN.save("SONG");
            original.edit().putBoolean(Settings.KEEP_FEED_HEADER_PLACE_KEY, true).commit();
            Settings.carryOverKeptPlace();
            assertEquals("a pick already changed stays", "SONG", Settings.FEED_HEADER_LINE_HIDDEN.savedValue());
            assertFalse(original.contains(Settings.KEEP_FEED_HEADER_PLACE_KEY));

            Settings.FEED_HEADER_LINE_HIDDEN.resetToDefault();
            original.edit().putBoolean(Settings.KEEP_FEED_HEADER_PLACE_KEY, false).commit();
            Settings.carryOverKeptPlace();
            assertEquals(app.hushgram.extension.instagram.feed.HeaderLine.ALL, Settings.FEED_HEADER_LINE_HIDDEN.savedValue());
            assertFalse("off goes too", original.contains(Settings.KEEP_FEED_HEADER_PLACE_KEY));
            assertEquals("the reels' pick is their own", app.hushgram.extension.instagram.feed.HeaderLine.ALL,
                    Settings.REEL_HEADER_LINE_HIDDEN.savedValue());
        } finally {
            Settings.FEED_HEADER_LINE_HIDDEN.resetToDefault();
            original.edit().remove(Settings.KEEP_FEED_HEADER_PLACE_KEY).commit();
        }
    }

    // Hide 'Are you interested?' covered reels too before the Reels page got its own switch, so the
    // first load of this build turns the Reels one on for anyone who had it on, once (#769).
    @Test public void interestSwitchSavedByAnOlderBuildCarriesOverOnceToReels() {
        try {
            original.edit().remove(Settings.REEL_INTEREST_CARRIED_KEY).commit();
            Settings.HIDE_FEED_INTEREST.save(true);
            Settings.carryOverReelInterest();
            assertTrue(Settings.HIDE_REEL_INTEREST.savedValue());
            assertTrue(original.getBoolean(Settings.REEL_INTEREST_CARRIED_KEY, false));

            Settings.HIDE_REEL_INTEREST.save(false);
            Settings.carryOverReelInterest();
            assertFalse("turned off on the Reels page, it stays off", Settings.HIDE_REEL_INTEREST.savedValue());

            Settings.HIDE_FEED_INTEREST.resetToDefault();
            original.edit().remove(Settings.REEL_INTEREST_CARRIED_KEY).commit();
            Settings.carryOverReelInterest();
            assertFalse(Settings.HIDE_REEL_INTEREST.savedValue());
            assertTrue("nothing to carry still marks it done", original.getBoolean(Settings.REEL_INTEREST_CARRIED_KEY, false));
        } finally {
            Settings.HIDE_FEED_INTEREST.resetToDefault();
            Settings.HIDE_REEL_INTEREST.resetToDefault();
            original.edit().putBoolean(Settings.REEL_INTEREST_CARRIED_KEY, true).commit();
        }
    }

    // Story buttons at the bottom was a switch before Where story buttons sit was a choice (#1012): left
    // on, the first load of this build picks By your thumb, once, and a place picked already stays.
    @Test public void theBottomRowSwitchCarriesOverOnceToWhereStoryButtonsSit() {
        try {
            Settings.STORY_BUTTONS_BY_THUMB.save(true);
            Settings.carryOverStoryButtonsPlace();
            assertEquals(StoryButtonsPlace.THUMB, Settings.STORY_BUTTONS_PLACE.savedValue());
            assertFalse("the old switch goes off, so it can't carry over again", Settings.STORY_BUTTONS_BY_THUMB.savedValue());

            Settings.STORY_BUTTONS_PLACE.save(StoryButtonsPlace.HEADER);
            Settings.carryOverStoryButtonsPlace();
            assertEquals("picked back to the header, it stays", StoryButtonsPlace.HEADER, Settings.STORY_BUTTONS_PLACE.savedValue());

            Settings.STORY_BUTTONS_PLACE.save(StoryButtonsPlace.MENU);
            Settings.STORY_BUTTONS_BY_THUMB.save(true);
            Settings.carryOverStoryButtonsPlace();
            assertEquals("a place picked already wins", StoryButtonsPlace.MENU, Settings.STORY_BUTTONS_PLACE.savedValue());
            assertFalse(Settings.STORY_BUTTONS_BY_THUMB.savedValue());
        } finally {
            Settings.STORY_BUTTONS_BY_THUMB.resetToDefault();
            Settings.STORY_BUTTONS_PLACE.resetToDefault();
        }
    }

    // Menu order travels with Three-dot menu items as its names, the stories' marked story:, and a value its
    // row would never save (an unknown name, a repeat, stories first, a space) is skipped (#1016).
    @Test public void menuOrderRoundTripsAsItsNames() throws Exception {
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.MENU_ORDER.key));
        Settings.MENU_ORDER.save("SAVE,DOWNLOAD,story:COPY_USERNAME");
        byte[] exported = ConfigurationBackup.export();
        Settings.MENU_ORDER.resetToDefault();
        assertEquals(0, ConfigurationBackup.restore(exported).skipped);
        assertEquals("SAVE,DOWNLOAD,story:COPY_USERNAME", Settings.MENU_ORDER.savedValue());
        ConfigurationBackup.forgetUndo();

        for (String odd : new String[]{"SAVE,NOPE", "story:COPY_USERNAME,SAVE", "SAVE,SAVE", " SAVE", "story:REMIX"}) {
            ConfigurationBackup.Result refused = ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)
                    + "," + entry(Settings.MENU_ORDER.key, "string", odd)));
            assertEquals(odd, 1, refused.applied);
            assertEquals(odd, 1, refused.skipped);
            assertEquals(odd, "SAVE,DOWNLOAD,story:COPY_USERNAME", Settings.MENU_ORDER.savedValue());
            ConfigurationBackup.forgetUndo();
        }

        ConfigurationBackup.Result blank = ConfigurationBackup.restore(file(entry(Settings.MENU_ORDER.key, "string", "")));
        assertEquals(1, blank.applied);
        assertEquals("", Settings.MENU_ORDER.savedValue());

        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.FEED_SAVE);
        assertFalse("its row isn't in a build without Three-dot menu items",
                ConfigurationBackup.eligible().containsKey(Settings.MENU_ORDER.key));
    }

    // Where story buttons sit travels by name with either button's patch, and stays out without both (#1012).
    @Test public void whereStoryButtonsSitIsCarriedWithEitherButton() throws Exception {
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_BUTTONS_PLACE.key));
        assertFalse("the old switch never travels", ConfigurationBackup.eligible().containsKey(Settings.STORY_BUTTONS_BY_THUMB.key));
        Settings.STORY_BUTTONS_PLACE.save(StoryButtonsPlace.MENU);
        JSONObject values = new JSONObject(new String(ConfigurationBackup.export(), StandardCharsets.UTF_8)).getJSONObject("settings");
        assertEquals("MENU", values.getJSONObject(Settings.STORY_BUTTONS_PLACE.key).getString("value"));
        Settings.STORY_BUTTONS_PLACE.resetToDefault();

        ConfigurationBackup.Result restored = ConfigurationBackup.restore(file(entry(Settings.STORY_BUTTONS_PLACE.key, "enum", "THUMB")));
        assertEquals(1, restored.applied);
        assertEquals(StoryButtonsPlace.THUMB, Settings.STORY_BUTTONS_PLACE.savedValue());
        ConfigurationBackup.forgetUndo();

        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.STORY_DOWNLOAD);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_BUTTONS_PLACE.key));
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS);
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.STORY_BUTTONS_PLACE.key));
    }

    // A file exported before the Reels switch has only the Feed one, so Reels takes its answer. Every
    // export now writes both, and a file with both keeps each as it was (#769).
    @Test public void aFileFromBeforeTheReelsSwitchGivesReelsTheHomeAnswer() throws Exception {
        JSONObject values = new JSONObject(new String(ConfigurationBackup.export(), StandardCharsets.UTF_8)).getJSONObject("settings");
        assertTrue(values.has(Settings.HIDE_FEED_INTEREST.key));
        assertTrue(values.has(Settings.HIDE_REEL_INTEREST.key));

        ConfigurationBackup.Result old = ConfigurationBackup.restore(file(entry(Settings.HIDE_FEED_INTEREST.key, "boolean", true)));
        assertEquals(2, old.applied);
        assertTrue(Settings.HIDE_FEED_INTEREST.savedValue());
        assertTrue(Settings.HIDE_REEL_INTEREST.savedValue());
        ConfigurationBackup.forgetUndo();

        ConfigurationBackup.restore(file(entry(Settings.HIDE_FEED_INTEREST.key, "boolean", true)
                + "," + entry(Settings.HIDE_REEL_INTEREST.key, "boolean", false)));
        assertTrue(Settings.HIDE_FEED_INTEREST.savedValue());
        assertFalse(Settings.HIDE_REEL_INTEREST.savedValue());
        ConfigurationBackup.forgetUndo();

        // Its one switch named both, so a Home entry this build skips leaves Reels as it is too (#1091).
        Settings.HIDE_REEL_INTEREST.save(true);
        ConfigurationBackup.Result skipped = ConfigurationBackup.restore(file(entry(Settings.HIDE_FEED_INTEREST.key, "string", "yes")));
        assertEquals(1, skipped.skipped);
        assertEquals(0, skipped.reset);
        assertTrue(Settings.HIDE_REEL_INTEREST.savedValue());
    }

    @Test public void documentedRestartChoicesShareMetadataWithRowAndImportFeedback() throws Exception {
        Setting<?>[] choices = {Settings.START_ON_FOLLOWING, Settings.ONLY_FOLLOWING,
                Settings.STORY_RING, Settings.STORY_RING_SCALE, Settings.STORY_RING_COLOR, Settings.STORY_RING_THICKNESS,
                Settings.STORY_RING_CUSTOM, Settings.STORY_RING_CUSTOM_END,
                Settings.HIDE_META_AI_SEARCH,
                Settings.REMOVE_BOTTOM_SPACE};
        for (Setting<?> setting : choices) assertTrue(setting.key, setting.rebootApp);
        assertFalse(Settings.HIDE_ADS.rebootApp);
        ConfigurationBackup.Result imported = ConfigurationBackup.restore(file(entry(Settings.ONLY_FOLLOWING.key, "boolean", true)));
        assertTrue(imported.restart);
        assertTrue(ConfigurationBackup.undo().restart);
    }

    @Test public void exactExpiryAndProcessRestartDiscardUndoWithoutRevertingImport() throws Exception {
        ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)));
        SystemClock.sleep(ConfigurationBackup.UNDO_WINDOW_MS - 1);
        assertTrue(ConfigurationBackup.canUndo());
        SystemClock.sleep(1);
        assertFalse(ConfigurationBackup.canUndo());
        assertNull(ConfigurationBackup.undo());
        assertFalse(Settings.HIDE_ADS.savedValue());
        ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", true)));
        ConfigurationBackup.forgetUndo();
        assertNull(ConfigurationBackup.undo());
        assertTrue(Settings.HIDE_ADS.savedValue());
    }

    @Test public void failedCommitReportsSuccessfulRollbackWithNoPartialApplication() throws Exception {
        failCommits(1);
        try {
            ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)));
            fail("Commit failure wasn't reported");
        } catch (Setting.BatchFailed failed) { assertTrue(failed.restored); }
        assertTrue(Settings.HIDE_ADS.savedValue());
        assertTrue(original.getBoolean(Settings.HIDE_ADS.key, true));
        assertFalse(ConfigurationBackup.canUndo());
    }

    @Test public void failedRollbackIsReportedAndTheSnapshotCanRecoverOnce() throws Exception {
        failCommits(2);
        try {
            ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)));
            fail("Commit failure wasn't reported");
        } catch (Setting.BatchFailed failed) { assertFalse(failed.restored); }
        assertTrue(ConfigurationBackup.canUndo());
        setStore(original);
        assertNotNull(ConfigurationBackup.undo());
        assertTrue(Settings.HIDE_ADS.savedValue());
        assertNull(ConfigurationBackup.undo());
    }

    @Test public void failedUndoIsConsumedAndReportsItsRollbackVerdict() throws Exception {
        ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)));
        failCommits(1);
        try { ConfigurationBackup.undo(); fail("Undo commit failure wasn't reported"); }
        catch (Setting.BatchFailed failed) { assertTrue(failed.restored); }
        assertFalse(Settings.HIDE_ADS.savedValue());
        assertNull(ConfigurationBackup.undo());
    }

    @Test @Config(sdk = {28, 29, 37})
    public void undoUsesTheRecommendedInteractiveWindowOrTheLegacyFallback() throws Exception {
        AccessibilityManager manager = RuntimeEnvironment.getApplication()
                .getSystemService(AccessibilityManager.class);
        for (int recommendation : new int[]{10_000, 30_000, 120_000}) {
            if (Build.VERSION.SDK_INT >= 29) {
                Shadows.shadowOf(manager).setInteractiveUiTimeout(recommendation);
                Shadows.shadowOf(manager).setNonInteractiveUiTimeout(0);
            }
            Settings.HIDE_ADS.save(true);
            ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)));
            int window = Build.VERSION.SDK_INT >= 29 ? recommendation : 10_000;
            SystemClock.sleep(window - 1);
            assertTrue("Undo ended before the recommended window", ConfigurationBackup.canUndo());
            SystemClock.sleep(1);
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            assertFalse(ConfigurationBackup.canUndo());
        }
    }

    @Test @Config(sdk = {29, 37})
    public void undoAlsoRespectsTheRecommendedReadingTime() throws Exception {
        AccessibilityManager manager = RuntimeEnvironment.getApplication()
                .getSystemService(AccessibilityManager.class);
        Shadows.shadowOf(manager).setInteractiveUiTimeout(10_000);
        Shadows.shadowOf(manager).setNonInteractiveUiTimeout(120_000);
        ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)));
        SystemClock.sleep(30_000);
        assertTrue("Undo omitted the text content flag", ConfigurationBackup.canUndo());
    }

    @Test public void undoPreservesAChoiceChangedAfterTheImport() throws Exception {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.AUTO);
        ConfigurationBackup.restore(file(entry(Settings.PLAYBACK_QUALITY.key, "enum", "HIGHEST")));
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.DATA_SAVER);
        ConfigurationBackup.undo();
        assertEquals(PlaybackQuality.DATA_SAVER, Settings.PLAYBACK_QUALITY.savedValue());
        assertFalse(ConfigurationBackup.canUndo());
    }

    /**
     * Settings per account (#1199): once the account an import went onto is left, Undo puts back what
     * every account shares on the settings in use, and the rest in that account's copy, each only while
     * the copy still holds the import.
     */
    @Test public void undoAfterItsAccountIsLeftChangesThatAccountsCopy() throws Exception {
        String account = "4718250093";
        try {
            ConfigurationBackup.restore(file(entry(Settings.PLAYBACK_QUALITY.key, "enum", "HIGHEST") + ","
                    + entry(Settings.HIDE_PLUS_UPSELL.key, "boolean", true) + ","
                    + entry(Settings.VIEWING_HISTORY_DAYS.key, "integer", 30)));
            assertTrue(AccountSettings.keepCopy(account, new String(ConfigurationBackup.accountCopy(), StandardCharsets.UTF_8)));
            ConfigurationBackup.accountLeft(account);
            // The copy no longer holds the import's playback quality.
            JSONObject copy = new JSONObject(AccountSettings.copyOf(account));
            copy.getJSONObject("settings").getJSONObject(Settings.PLAYBACK_QUALITY.key).put("value", "DATA_SAVER");
            assertTrue(AccountSettings.keepCopy(account, copy.toString()));

            ConfigurationBackup.Result result = ConfigurationBackup.undo();
            assertEquals(2, result.applied);
            assertEquals(1, result.skipped);
            assertEquals(java.util.Set.of(Settings.VIEWING_HISTORY_DAYS), result.before.keySet());
            assertEquals(0, (int) Settings.VIEWING_HISTORY_DAYS.savedValue());
            assertTrue("the settings in use are another account's", Settings.HIDE_PLUS_UPSELL.savedValue());
            assertEquals(PlaybackQuality.HIGHEST, Settings.PLAYBACK_QUALITY.savedValue());
            JSONObject settings = new JSONObject(AccountSettings.copyOf(account)).getJSONObject("settings");
            assertFalse(settings.getJSONObject(Settings.HIDE_PLUS_UPSELL.key).getBoolean("value"));
            assertEquals("DATA_SAVER", settings.getJSONObject(Settings.PLAYBACK_QUALITY.key).getString("value"));
            assertFalse(ConfigurationBackup.canUndo());
        } finally {
            AccountSettings.resetForTests();
        }
    }

    /**
     * The page reads whether Undo is on offer, and its deadline, on the main thread. An import holds
     * the class lock from its validation through its commit, including while it asks the page's leave
     * to commit, and those reads mustn't wait on it.
     */
    @Test public void undoReadsDoNotWaitOnAnImportHoldingTheLock() throws Exception {
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        AtomicReference<Throwable> failed = new AtomicReference<>();
        Thread importing = new Thread(() -> {
            try {
                ConfigurationBackup.restore(file(entry(Settings.HIDE_ADS.key, "boolean", false)), () -> {
                    asked.countDown();
                    try {
                        return answer.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        return false;
                    }
                });
            } catch (Throwable failure) {
                failed.set(failure);
            }
        });
        ExecutorService reader = Executors.newSingleThreadExecutor();
        try {
            importing.start();
            assertTrue("the import asked for leave", asked.await(10, TimeUnit.SECONDS));
            Callable<Boolean> canUndo = ConfigurationBackup::canUndo;
            Callable<Long> token = ConfigurationBackup::undoToken;
            Callable<Long> deadline = () -> ConfigurationBackup.undoDeadline(1);
            assertFalse(reader.submit(canUndo).get(5, TimeUnit.SECONDS));
            assertEquals(0L, (long) reader.submit(token).get(5, TimeUnit.SECONDS));
            assertEquals(0L, (long) reader.submit(deadline).get(5, TimeUnit.SECONDS));
        } finally {
            answer.countDown();
            importing.join(10_000);
            reader.shutdownNow();
        }
        assertNull(String.valueOf(failed.get()), failed.get());
        assertFalse(Settings.HIDE_ADS.savedValue());
        assertTrue(ConfigurationBackup.canUndo());
    }

    private void rejected(byte[] bytes) throws Exception {
        try { ConfigurationBackup.restore(bytes); fail("Invalid file accepted"); }
        catch (IOException expected) { }
        assertTrue("Invalid file partially applied", Settings.HIDE_ADS.savedValue());
        assertTrue(original.getBoolean(Settings.HIDE_ADS.key, true));
        assertFalse(ConfigurationBackup.canUndo());
    }

    static byte[] file(String entries) {
        return ("{\"project\":\"HushGram\",\"schema\":1,\"settings\":{" + entries + "}}").getBytes(StandardCharsets.UTF_8);
    }

    static String entry(String key, String type, Object value) throws Exception {
        return JSONObject.quote(key) + ":" + new JSONObject().put("type", type).put("value", value);
    }

    private static void setStore(SharedPreferences store) throws Exception {
        Field field = SharedPrefCategory.class.getDeclaredField("preferences");
        field.setAccessible(true);
        field.set(Setting.preferences, store);
    }

    private void failCommits(int failures) throws Exception {
        AtomicInteger commits = new AtomicInteger();
        SharedPreferences proxy = (SharedPreferences) Proxy.newProxyInstance(SharedPreferences.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class}, (object, method, args) -> {
                    Object result = method.invoke(original, args);
                    if (!method.getName().equals("edit")) return result;
                    SharedPreferences.Editor editor = (SharedPreferences.Editor) result;
                    return Proxy.newProxyInstance(SharedPreferences.Editor.class.getClassLoader(),
                            new Class<?>[]{SharedPreferences.Editor.class}, (self, action, parameters) -> {
                                if (action.getName().equals("commit") && commits.incrementAndGet() <= failures) {
                                    // The first failed commit may land. The failed rollback does not.
                                    if (commits.get() == 1) editor.commit();
                                    return false;
                                }
                                Object answer = action.invoke(editor, parameters);
                                return answer == editor ? self : answer;
                            });
                });
        setStore(proxy);
    }
}
