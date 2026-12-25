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
import org.robolectric.shadows.ShadowLooper;
import app.hushgram.extension.instagram.stories.StoryControlsSpacing;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Keep story buttons below the story (#598): a Stories switch that starts on, right after the reply
 * box's family (its last row, Hide the Share button on stories), kept in a backup, and off while
 * paused. Its second switch, Move story controls off the story (#902), comes right after it, before
 * Show a story's exact time, and starts off.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class StoryButtonsRoomSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.KEEP_STORY_BUTTONS_BELOW.resetToDefault();
        Settings.STORY_CONTROLS_OFF_STORY.resetToDefault();
        Settings.STORY_PROGRESS_ABOVE_NAME.resetToDefault();
        Settings.STORY_CONTROLS_SPACING.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.KEEP_STORY_BUTTONS_BELOW.resetToDefault();
        Settings.STORY_CONTROLS_OFF_STORY.resetToDefault();
        Settings.STORY_PROGRESS_ABOVE_NAME.resetToDefault();
        Settings.STORY_CONTROLS_SPACING.resetToDefault();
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
    @Test public void theSwitchSitsUnderStoriesAfterTheReplyBoxAndStartsOn() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_REPLY_BOX, PatchFamily.STORY_BUTTONS_ROOM, PatchFamily.STORY_TIME));
        Preference row = page.getPreferenceScreen().findPreference(Settings.KEEP_STORY_BUTTONS_BELOW.key);
        assertNotNull(row);
        assertEquals("Keep story buttons below the story", row.getTitle().toString());
        assertEquals("With a large font or display size, the reply box and buttons at the bottom of a story sit "
                + "in the space under it instead of covering the story.", row.getSummary().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertTrue(((SwitchPreference) row).isChecked());
        assertTrue(Settings.KEEP_STORY_BUTTONS_BELOW.get());
        PreferenceGroup stories = row.getParent();
        String[] keys = new String[stories.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = stories.getPreference(i).getKey();
        int at = Arrays.asList(keys).indexOf(Settings.KEEP_STORY_BUTTONS_BELOW.key);
        assertEquals(Arrays.toString(keys), Settings.SLIM_STORY_REPLY_BAR.key, keys[at - 1]);
        assertEquals(Arrays.toString(keys), Settings.STORY_COMMENT_LINE.key, keys[at - 2]);
        assertEquals(Arrays.toString(keys), Settings.HIDE_STORY_COMMENTS.key, keys[at - 3]);
        assertEquals(Arrays.toString(keys), Settings.HIDE_STORY_SHARE_BUTTON.key, keys[at - 4]);
        assertEquals(Arrays.toString(keys), Settings.STORY_CONTROLS_OFF_STORY.key, keys[at + 1]);
        assertEquals(Arrays.toString(keys), Settings.STORY_PROGRESS_ABOVE_NAME.key, keys[at + 2]);
        assertEquals(Arrays.toString(keys), Settings.STORY_CONTROLS_SPACING.key, keys[at + 3]);
        assertEquals(Arrays.toString(keys), Settings.SHOW_STORY_TIME.key, keys[at + 4]);
        assertEquals("Keep story buttons below the story", PatchFamily.STORY_BUTTONS_ROOM.patchName);
        assertEquals(Arrays.asList(Settings.KEEP_STORY_BUTTONS_BELOW, Settings.STORY_CONTROLS_OFF_STORY,
                        Settings.STORY_PROGRESS_ABOVE_NAME),
                PatchFamily.STORY_BUTTONS_ROOM.switches);

        ((SwitchPreference) row).setChecked(false);
        assertFalse(Settings.KEEP_STORY_BUTTONS_BELOW.get());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.KEEP_STORY_BUTTONS_BELOW.key));
    }
    @Test public void moveStoryControlsOffTheStorySitsUnderItAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_BUTTONS_ROOM));
        Preference row = page.getPreferenceScreen().findPreference(Settings.STORY_CONTROLS_OFF_STORY.key);
        assertNotNull(row);
        assertEquals("Move story controls off the story", row.getTitle().toString());
        assertEquals("Where a story leaves black space above and below it, the name and progress bar move up into it "
                + "and the reply box moves down to the bottom.", row.getSummary().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(((SwitchPreference) row).isChecked());
        assertFalse(Settings.STORY_CONTROLS_OFF_STORY.get());
        Settings.KEEP_STORY_BUTTONS_BELOW.save(false);
        assertTrue("a switch of its own, not one under Keep story buttons below the story",
                Settings.STORY_CONTROLS_OFF_STORY.isAvailable());

        ((SwitchPreference) row).setChecked(true);
        assertTrue(Settings.STORY_CONTROLS_OFF_STORY.get());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_CONTROLS_OFF_STORY.key));
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("off while paused", Settings.STORY_CONTROLS_OFF_STORY.get());
        assertTrue(Settings.STORY_CONTROLS_OFF_STORY.savedValue());
    }
    @Test public void progressBarAboveTheNameSitsUnderMoveStoryControlsAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_BUTTONS_ROOM));
        Preference row = page.getPreferenceScreen().findPreference(Settings.STORY_PROGRESS_ABOVE_NAME.key);
        assertNotNull(row);
        assertEquals("Progress bar above the name", row.getTitle().toString());
        assertEquals("When the name and progress bar move up, the progress bar stays on top with the name under it.",
                row.getSummary().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(((SwitchPreference) row).isChecked());
        assertFalse(Settings.STORY_PROGRESS_ABOVE_NAME.get());
        assertFalse("it only means something with the controls moved off the story",
                Settings.STORY_PROGRESS_ABOVE_NAME.isAvailable());
        Settings.STORY_CONTROLS_OFF_STORY.save(true);
        assertTrue(Settings.STORY_PROGRESS_ABOVE_NAME.isAvailable());

        ((SwitchPreference) row).setChecked(true);
        assertTrue(Settings.STORY_PROGRESS_ABOVE_NAME.get());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_PROGRESS_ABOVE_NAME.key));
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("off while paused", Settings.STORY_PROGRESS_ABOVE_NAME.get());
        assertTrue(Settings.STORY_PROGRESS_ABOVE_NAME.savedValue());
    }
    /** How the moved controls are spaced (#948, #957): a choice under Move story controls off the story, Instagram's to start. */
    @Test public void theSpacingIsAChoiceUnderMoveStoryControlsThatStartsWithInstagrams() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_BUTTONS_ROOM));
        Preference found = page.getPreferenceScreen().findPreference(Settings.STORY_CONTROLS_SPACING.key);
        assertTrue(String.valueOf(found), found instanceof HushgramPreferenceFragment.ChoiceRow);
        HushgramPreferenceFragment.ChoiceRow<?> row = (HushgramPreferenceFragment.ChoiceRow<?>) found;
        assertEquals("Story controls spacing", row.getTitle().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertEquals(Arrays.asList("Instagram's spacing", "Centered above the story", "4 dp gaps", "6 dp gaps",
                        "8 dp gaps", "12 dp gaps"),
                Arrays.asList(Arrays.stream(row.getEntries()).map(CharSequence::toString).toArray()));
        assertEquals(Arrays.asList("INSTAGRAM", "CENTERED", "GAP_4", "GAP_6", "GAP_8", "GAP_12"),
                Arrays.asList(Arrays.stream(row.getEntryValues()).map(CharSequence::toString).toArray()));
        assertEquals("INSTAGRAM", row.getValue());
        assertEquals(StoryControlsSpacing.INSTAGRAM, Settings.STORY_CONTROLS_SPACING.get());
        assertFalse("it only means something with the controls moved off the story",
                Settings.STORY_CONTROLS_SPACING.isAvailable());
        Settings.STORY_CONTROLS_OFF_STORY.save(true);
        assertTrue(Settings.STORY_CONTROLS_SPACING.isAvailable());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_CONTROLS_SPACING.key));

        assertTrue(row.getOnPreferenceChangeListener().onPreferenceChange(row, "GAP_6"));
        row.setValue("GAP_6");
        ShadowLooper.idleMainLooper();
        assertEquals(StoryControlsSpacing.GAP_6, Settings.STORY_CONTROLS_SPACING.get());
        assertEquals(6, StoryControlsSpacing.GAP_6.dp);
        assertEquals("The same gap between the name, progress bar, story, seek bar and reply box. The story moves "
                + "down to make room.", row.getSummary().toString());
    }
    @Test public void aSavedSwitchAnswersOffWhilePaused() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_BUTTONS_ROOM));
        assertTrue(Settings.KEEP_STORY_BUTTONS_BELOW.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.KEEP_STORY_BUTTONS_BELOW.get());
        assertTrue(Settings.KEEP_STORY_BUTTONS_BELOW.savedValue());
    }
    @Test public void missingPatchHasNeitherRowNorBackupKey() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_REPLY_BOX));
        assertNull(page.getPreferenceScreen().findPreference(Settings.KEEP_STORY_BUTTONS_BELOW.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.KEEP_STORY_BUTTONS_BELOW.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.STORY_CONTROLS_OFF_STORY.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.STORY_CONTROLS_OFF_STORY.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.STORY_PROGRESS_ABOVE_NAME.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.STORY_PROGRESS_ABOVE_NAME.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.STORY_CONTROLS_SPACING.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.STORY_CONTROLS_SPACING.key));
    }
}
