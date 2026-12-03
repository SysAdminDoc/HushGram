/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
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
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** The Hide the line under names switch (#771): under Feed right after Hide Made with Edits, off to start, no restart. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class HeaderLineSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.HIDE_FEED_HEADER_LINE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.KEEP_FEED_HEADER_PLACE.resetToDefault();
        Settings.HIDE_FEED_HEADER_LINE.resetToDefault();
        Settings.HIDE_REEL_HEADER_LINE.resetToDefault();
        Settings.HIDE_AI_HEADER_LABELS.resetToDefault();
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
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_FEED_HEADER_LINE.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.FULL_SCREEN_HOME.key));
    }
    /** Without the other Feed patches, Feed still opens for this switch alone. */
    @Test public void aloneItStillGetsFeed() throws Exception {
        open(EnumSet.of(PatchFamily.FEED_HEADER_LINE));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_FEED_HEADER_LINE.key);
        assertNotNull(row);
        assertEquals("Feed", row.getParent().getTitle().toString());
    }
    @Test public void switchStartsOffAfterMadeWithEdits() throws Exception {
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS, PatchFamily.EDITS_LABEL, PatchFamily.FEED_HEADER_LINE));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_FEED_HEADER_LINE.key);
        SwitchPreference edits = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_EDITS_LABEL.key);
        assertNotNull(row);
        assertEquals("Hide the line under names", row.getTitle().toString());
        assertEquals("Takes the song, the place and the other labels off the line under the name "
                + "on posts in your feed. Sponsored and Paid partnership stay. Posts already on screen change when they "
                + "load again.", row.getSummary().toString());
        PreferenceGroup feed = row.getParent();
        assertEquals("Feed", feed.getTitle().toString());
        assertSame(feed, edits.getParent());
        assertEquals(edits.getOrder() + 1, row.getOrder());
        assertFalse(row.isChecked());
        assertFalse(Settings.HIDE_FEED_HEADER_LINE.get());
        assertFalse("each header reads the switch as it's built, so no restart prompt", Settings.HIDE_FEED_HEADER_LINE.rebootApp);
        assertEquals(Arrays.asList(Settings.HIDE_FEED_HEADER_LINE, Settings.KEEP_FEED_HEADER_PLACE, Settings.HIDE_REEL_HEADER_LINE,
                Settings.HIDE_AI_HEADER_LABELS), PatchFamily.FEED_HEADER_LINE.switches);
        assertEquals("Hide the line under names", PatchFamily.FEED_HEADER_LINE.patchName);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_FEED_HEADER_LINE.key));
    }
    /** #771: Keep the place sits right under the switch it goes with, off to start, and rests until that one is on. */
    @Test public void keepThePlaceSitsUnderTheLineSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS, PatchFamily.EDITS_LABEL, PatchFamily.FEED_HEADER_LINE));
        SwitchPreference line = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_FEED_HEADER_LINE.key);
        SwitchPreference place = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.KEEP_FEED_HEADER_PLACE.key);
        assertNotNull(place);
        assertEquals("Keep the place", place.getTitle().toString());
        assertEquals("Leaves the place on the line under names, on its own, so it stays put instead of taking turns "
                + "with the song.", place.getSummary().toString());
        assertSame(line.getParent(), place.getParent());
        assertEquals(line.getOrder() + 1, place.getOrder());
        assertFalse(place.isChecked());
        assertFalse(Settings.KEEP_FEED_HEADER_PLACE.get());
        assertFalse("each header reads it as it's built, so no restart prompt", Settings.KEEP_FEED_HEADER_PLACE.rebootApp);
        assertFalse("it rests while the line shows", Settings.KEEP_FEED_HEADER_PLACE.isAvailable());
        Settings.HIDE_FEED_HEADER_LINE.save(true);
        assertTrue(Settings.KEEP_FEED_HEADER_PLACE.isAvailable());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.KEEP_FEED_HEADER_PLACE.key));
    }

    /** The reel switch sits in Reels with the same patch, before Clean up Reels' rows, off to start. */
    @Test public void reelSwitchStartsOffInReelsBeforeCleanUp() throws Exception {
        open(EnumSet.of(PatchFamily.FEED_HEADER_LINE, PatchFamily.LOW_VIEW_REELS, PatchFamily.REEL_DECLUTTER));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_REEL_HEADER_LINE.key);
        SwitchPreference follow = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_REEL_FOLLOW_BUTTON.key);
        assertNotNull(row);
        assertEquals("Hide the line under names on reels", row.getTitle().toString());
        assertEquals("Takes the song, the place and the other labels off the line under the name on reels. "
                + "Sponsored and Paid partnership stay. Reels already on screen change when they load again.", row.getSummary().toString());
        assertEquals("Reels", row.getParent().getTitle().toString());
        assertSame(row.getParent(), follow.getParent());
        assertEquals(row.getOrder() + 1, follow.getOrder());
        assertFalse(row.isChecked());
        assertFalse(Settings.HIDE_REEL_HEADER_LINE.get());
        assertFalse("each reel's author row reads the switch as it's built, so no restart prompt", Settings.HIDE_REEL_HEADER_LINE.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_REEL_HEADER_LINE.key));
    }
    /** #787: the AI labels' switch sits in Reels right under Hide AI-labeled reels, off to start, with no restart. */
    @Test public void aiLabelSwitchSitsUnderAiLabeledReels() throws Exception {
        open(EnumSet.of(PatchFamily.FEED_HEADER_LINE, PatchFamily.AI_LABELED_REELS));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_AI_HEADER_LABELS.key);
        SwitchPreference reels = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_AI_LABELED_REELS.key);
        assertNotNull(row);
        assertEquals("Hide AI labels under names", row.getTitle().toString());
        assertEquals("Takes AI info, the AI-generated profile label, Translated with AI and Meta AI credits off the line "
                + "under the name on reels and posts. The song and the place stay.", row.getSummary().toString());
        assertEquals("Reels", row.getParent().getTitle().toString());
        assertSame(reels.getParent(), row.getParent());
        assertEquals(reels.getOrder() + 1, row.getOrder());
        assertFalse(row.isChecked());
        assertFalse(Settings.HIDE_AI_HEADER_LABELS.get());
        assertFalse("each header and reel author row reads it as it's built, so no restart prompt", Settings.HIDE_AI_HEADER_LABELS.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_AI_HEADER_LABELS.key));

        controller.close();
        controller = null;
        open(EnumSet.of(PatchFamily.AI_LABELED_REELS));
        assertNull("it needs the line's patch", page.getPreferenceScreen().findPreference(Settings.HIDE_AI_HEADER_LABELS.key));
    }
    @Test public void reelSwitchNeedsThePatch() throws Exception {
        open(EnumSet.of(PatchFamily.REEL_DECLUTTER));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_REEL_HEADER_LINE.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_REEL_FOLLOW_BUTTON.key));
    }
}
