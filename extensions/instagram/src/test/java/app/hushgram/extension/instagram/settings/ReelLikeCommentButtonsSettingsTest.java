/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceGroup;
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
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Hide the Like button and Hide the Comment button on reels (#668) sit under Reels right before
 * the Save button's switch, start off and are kept in a backup.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class ReelLikeCommentButtonsSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.HIDE_REEL_LIKE_BUTTON.resetToDefault();
        Settings.HIDE_REEL_COMMENT_BUTTON.resetToDefault();
        Settings.HIDE_REEL_PAUSE_ICON.resetToDefault();
        Settings.HIDE_REEL_AUTHOR_PHOTO.resetToDefault();
        Settings.REEL_BUTTONS_IN_A_ROW.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.HIDE_REEL_LIKE_BUTTON.resetToDefault();
        Settings.HIDE_REEL_COMMENT_BUTTON.resetToDefault();
        Settings.HIDE_REEL_PAUSE_ICON.resetToDefault();
        Settings.HIDE_REEL_AUTHOR_PHOTO.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(EnumSet<PatchFamily> build) throws Exception {
        PatchFamily.inBuildForTests = build;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    private static int indexIn(PreferenceGroup group, String key) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            if (key.equals(group.getPreference(i).getKey())) return i;
        }
        return -1;
    }
    private void assertRow(BooleanSetting setting, String title, String summaryPart, int beforeSave) {
        Preference row = page.getPreferenceScreen().findPreference(setting.key);
        assertNotNull(title, row);
        assertEquals(title, row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().contains(summaryPart));
        PreferenceGroup reels = (PreferenceGroup) row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        assertEquals(title + " sits before the Save button's switch",
                indexIn(reels, Settings.HIDE_REEL_SAVE_BUTTON.key) - beforeSave, indexIn(reels, setting.key));
        assertFalse(setting.get());
        assertTrue(ConfigurationBackup.eligible().containsKey(setting.key));
        assertTrue(PatchFamily.REEL_DECLUTTER.switches.contains(setting));
    }
    @Test public void bothAreUnderReelsBeforeTheSaveSwitchAndStartOff() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        assertRow(Settings.HIDE_REEL_LIKE_BUTTON, "Hide the Like button on reels", "Double tap still likes a reel.", 2);
        assertRow(Settings.HIDE_REEL_COMMENT_BUTTON, "Hide the Comment button on reels", "has its own switch.", 1);
    }
    /** Hide the More button on reels (#647) comes right after the Save button's switch, the column's last button. */
    @Test public void theMoreSwitchFollowsTheSaveSwitchAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        assertRow(Settings.HIDE_REEL_MORE_BUTTON, "Hide the More button on reels", "the menu they open", -1);
    }
    /** Hide the pause icon on reels (#686) comes after the Save and More buttons' switches, the five count switches and the view count's. */
    @Test public void thePauseIconSwitchFollowsTheSaveSwitchAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        assertRow(Settings.HIDE_REEL_PAUSE_ICON, "Hide the pause icon on reels", "Tap the reel to play it again.", -8);
    }
    /** Reel buttons in a row (#904) comes right after the pause icon's switch, before Burn-in guard. */
    @Test public void theButtonRowSwitchFollowsThePauseIconSwitchAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        assertRow(Settings.REEL_BUTTONS_IN_A_ROW, "Reel buttons in a row", "next to the author's name", -9);
    }
    /** Shadow behind the reel's name (#1113) comes right after Lower the button row, starts off, and goes in a backup. */
    @Test public void theNameShadowSwitchFollowsTheRowSliderAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        assertRow(Settings.REEL_NAME_SHADOW, "Shadow behind the reel's name", "readable on a white reel", -11);
    }
    /**
     * #1157: Lower the button row is a slider right under Reel buttons in a row, 0 to 48 dp in 2 dp notches. It
     * starts at 0, needs no restart, goes in a backup, has a picture, and is gone without the patch.
     */
    @Test public void lowerTheButtonRowIsASliderUnderTheRowSwitch() throws Exception {
        try {
            Settings.REEL_BUTTONS_IN_A_ROW.save(true);
            open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
            Preference rowSwitch = page.getPreferenceScreen().findPreference(Settings.REEL_BUTTONS_IN_A_ROW.key);
            Preference found = page.getPreferenceScreen().findPreference(Settings.REEL_ROW_LOWER.key);
            assertTrue(String.valueOf(found), found instanceof HushgramPreferenceFragment.SliderRow);
            HushgramPreferenceFragment.SliderRow row = (HushgramPreferenceFragment.SliderRow) found;
            PreferenceGroup reels = (PreferenceGroup) rowSwitch.getParent();
            assertSame(reels, row.getParent());
            assertEquals("right under Reel buttons in a row",
                    indexIn(reels, Settings.REEL_BUTTONS_IN_A_ROW.key) + 1, indexIn(reels, Settings.REEL_ROW_LOWER.key));
            assertEquals("Lower the button row", row.getTitle().toString());
            assertEquals("0 dp (standard)", String.valueOf(row.getSummary()));
            android.view.View view = row.getView(null, (android.view.ViewGroup) controller.get().findViewById(android.R.id.content));
            android.widget.SeekBar slider = (android.widget.SeekBar) view.findViewWithTag("hushgram_slider");
            assertNotNull("the row carries its slider", slider);
            assertEquals("0 to 48 dp in 2 dp notches", 24, slider.getMax());
            row.choose(12);
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            assertEquals(12, (int) Settings.REEL_ROW_LOWER.savedValue());
            assertEquals(Integer.valueOf(0), Settings.REEL_ROW_LOWER.defaultValue);
            assertFalse("read before each frame, so no restart", Settings.REEL_ROW_LOWER.rebootApp);
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_ROW_LOWER.key));
            assertTrue("a picture of the lower row", SettingPictures.has(Settings.REEL_ROW_LOWER.key));
            controller.close();
            controller = null;

            open(EnumSet.noneOf(PatchFamily.class));
            assertNull(page.getPreferenceScreen().findPreference(Settings.REEL_ROW_LOWER.key));
            assertFalse(ConfigurationBackup.eligible().containsKey(Settings.REEL_ROW_LOWER.key));
        } finally {
            Settings.REEL_ROW_LOWER.resetToDefault();
        }
    }
    /** Show view counts on reels (#936) comes right after the count switches, under Hide save counts on reels. */
    @Test public void theViewCountSwitchFollowsTheSaveCountSwitchAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        assertRow(Settings.SHOW_REEL_VIEW_COUNT, "Show view counts on reels", "under its comment count", -7);
        Preference row = page.getPreferenceScreen().findPreference(Settings.SHOW_REEL_VIEW_COUNT.key);
        assertEquals("Shows how many times a reel was played, under its comment count. Instagram sends that number "
                + "with only some reels, so the rest show none.", row.getSummary().toString());
    }
    /** The count-only switches (#719) follow the Save and More buttons' switches, one per button, in the column's order. */
    @Test public void theCountSwitchesFollowTheSaveSwitchAndStartOff() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        assertRow(Settings.HIDE_REEL_LIKE_COUNT, "Hide like counts on reels", "The heart stays.", -2);
        assertRow(Settings.HIDE_REEL_COMMENT_COUNT, "Hide comment counts on reels", "under the Comment button", -3);
        assertRow(Settings.HIDE_REEL_REPOST_COUNT, "Hide repost counts on reels", "under the Repost button", -4);
        assertRow(Settings.HIDE_REEL_SHARE_COUNT, "Hide share counts on reels", "under the Share button", -5);
        assertRow(Settings.HIDE_REEL_SAVE_COUNT, "Hide save counts on reels", "under the Save button", -6);
    }
    /** Hide the author's photo on reels (#927) comes right after the Follow button's switch, the other part beside the name. */
    @Test public void theAuthorPhotoSwitchFollowsTheFollowSwitchAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        Preference row = page.getPreferenceScreen().findPreference(Settings.HIDE_REEL_AUTHOR_PHOTO.key);
        assertNotNull(row);
        assertEquals("Hide the author's photo on reels", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().contains("tapping the name still opens the profile"));
        assertTrue(row.getSummary().toString(), row.getSummary().toString().endsWith("they share one line."));
        PreferenceGroup reels = (PreferenceGroup) row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        assertEquals("right after Hide the Follow button",
                indexIn(reels, Settings.HIDE_REEL_FOLLOW_BUTTON.key) + 1, indexIn(reels, Settings.HIDE_REEL_AUTHOR_PHOTO.key));
        assertFalse(Settings.HIDE_REEL_AUTHOR_PHOTO.get());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_REEL_AUTHOR_PHOTO.key));
    }
    @Test public void withoutCleanUpReelsThereIsNoSwitch() throws Exception {
        open(EnumSet.noneOf(PatchFamily.class));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_REEL_AUTHOR_PHOTO.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_REEL_LIKE_BUTTON.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_REEL_COMMENT_BUTTON.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_REEL_PAUSE_ICON.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_REEL_MORE_BUTTON.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REEL_BUTTONS_IN_A_ROW.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SHOW_REEL_VIEW_COUNT.key));
    }
}
