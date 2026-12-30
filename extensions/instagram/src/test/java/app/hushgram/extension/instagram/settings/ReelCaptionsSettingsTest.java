/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.ListPreference;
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
import app.hushgram.extension.instagram.feed.CaptionLines;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * The reel captions switch (#752) comes with Expand captions, sits on the Reels page right before the
 * reel name line switch (so the #769 pair after it stays together), starts off apart from the feed
 * switch and is kept in a backup.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class ReelCaptionsSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.EXPAND_REEL_CAPTIONS.resetToDefault();
        Settings.EXPAND_CAPTIONS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.EXPAND_REEL_CAPTIONS.resetToDefault();
        Settings.EXPAND_CAPTIONS.resetToDefault();
        Settings.REEL_CAPTION_LINES.resetToDefault();
        Settings.HIDE_FEED_HASHTAGS.resetToDefault();
        Settings.HIDE_REEL_HASHTAGS.resetToDefault();
        Settings.FEED_CAPTION_IN_PLACE.resetToDefault();
        Settings.REEL_CAPTION_IN_PLACE.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(EnumSet<PatchFamily> build) throws Exception {
        PatchFamily.inBuildForTests = build;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    private static int indexOf(PreferenceGroup group, String key) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            if (key.equals(group.getPreference(i).getKey())) return i;
        }
        return -1;
    }
    @Test public void itIsOnTheReelsPageBeforeTheNameLineAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.LOW_VIEW_REELS, PatchFamily.FEED_HEADER_LINE, PatchFamily.EXPAND_CAPTIONS,
                PatchFamily.FEED_SUGGESTIONS, PatchFamily.REEL_DECLUTTER));
        Preference row = page.getPreferenceScreen().findPreference(Settings.EXPAND_REEL_CAPTIONS.key);
        assertNotNull(row);
        assertEquals("Expand captions on reels", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().contains("whole caption"));
        PreferenceGroup reels = (PreferenceGroup) row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        int nameLine = indexOf(reels, Settings.HIDE_REEL_HEADER_LINE.key);
        assertTrue("Hide the line under names on reels is on Reels", nameLine >= 0);
        assertEquals("then its line count, the hashtags (#771) and the caption tap (#1168), right before the name line switch",
                nameLine - 4, indexOf(reels, Settings.EXPAND_REEL_CAPTIONS.key));
        assertEquals(nameLine - 3, indexOf(reels, Settings.REEL_CAPTION_LINES.key));
        assertEquals(nameLine - 2, indexOf(reels, Settings.HIDE_REEL_HASHTAGS.key));
        assertEquals(nameLine - 1, indexOf(reels, Settings.REEL_CAPTION_IN_PLACE.key));
        assertEquals("the name line's pick sits under it (#771)", nameLine + 1, indexOf(reels, Settings.REEL_HEADER_LINE_HIDDEN.key));
        int interest = indexOf(reels, Settings.HIDE_REEL_INTEREST.key);
        assertEquals("the #769 pair stays together", nameLine + 2, interest);
        assertEquals(interest + 1, indexOf(reels, Settings.HIDE_REEL_FOLLOW_BUTTON.key));
        assertFalse(Settings.EXPAND_REEL_CAPTIONS.get());
        assertTrue("needs a restart", Settings.EXPAND_REEL_CAPTIONS.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.EXPAND_REEL_CAPTIONS.key));
        assertTrue(PatchFamily.EXPAND_CAPTIONS.switches.contains(Settings.EXPAND_REEL_CAPTIONS));
    }
    /**
     * #771: how much of a reel's caption shows is its own pick under Expand captions on reels, the whole
     * caption to start, and a report shows both counts.
     */
    @Test public void theReelsLineCountStartsWholeUnderItsSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.EXPAND_CAPTIONS));
        ListPreference row = (ListPreference) page.getPreferenceScreen().findPreference(Settings.REEL_CAPTION_LINES.key);
        assertNotNull(row);
        assertEquals("Lines before \"more\"", row.getTitle().toString());
        assertEquals("Reels", row.getParent().getTitle().toString());
        assertEquals(CaptionLines.WHOLE, Settings.REEL_CAPTION_LINES.savedValue());
        assertEquals("WHOLE", row.getValue());
        assertEquals(CaptionLines.values().length, row.getEntries().length);
        assertEquals("Turn on Expand captions on reels to use this choice.", String.valueOf(row.getSummary()));
        assertFalse(row.isEnabled());
        assertTrue("captions are laid out once, so it takes a restart", Settings.REEL_CAPTION_LINES.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_CAPTION_LINES.key));
        assertEquals(Arrays.asList(Settings.CAPTION_LINES, Settings.REEL_CAPTION_LINES), PatchFamily.EXPAND_CAPTIONS.choices());
        Preference feed = page.getPreferenceScreen().findPreference(Settings.CAPTION_LINES.key);
        assertNotNull("the feed's count keeps its own row", feed);
        assertEquals("Feed", feed.getParent().getTitle().toString());
    }
    /** #771: Hide hashtags in captions sits under Feed and under Reels, each off to start, and each takes a restart. */
    @Test public void theHashtagSwitchesStartOffOnBothPages() throws Exception {
        open(EnumSet.of(PatchFamily.EXPAND_CAPTIONS));
        SwitchPreference feed = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_FEED_HASHTAGS.key);
        SwitchPreference reels = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_REEL_HASHTAGS.key);
        assertNotNull(feed);
        assertNotNull(reels);
        assertEquals("Hide hashtags in captions", feed.getTitle().toString());
        assertEquals("Hide hashtags in captions", reels.getTitle().toString());
        assertEquals("Takes the #tags out of captions on posts in your feed. Mentions and links stay, and copying or "
                + "sharing a post gives its whole caption.", feed.getSummary().toString());
        assertEquals("Takes the #tags out of captions on reels. Mentions and links stay, and copying or sharing a reel "
                + "gives its whole caption.", reels.getSummary().toString());
        PreferenceGroup feedPage = feed.getParent();
        assertEquals("Feed", feedPage.getTitle().toString());
        assertEquals("right under the feed's line count", indexOf(feedPage, Settings.CAPTION_LINES.key) + 1,
                indexOf(feedPage, Settings.HIDE_FEED_HASHTAGS.key));
        assertEquals("Reels", reels.getParent().getTitle().toString());
        for (SwitchPreference row : Arrays.asList(feed, reels)) {
            assertFalse(row.isChecked());
            assertTrue("usable without Expand captions", row.isEnabled());
        }
        assertFalse(Settings.HIDE_FEED_HASHTAGS.get());
        assertFalse(Settings.HIDE_REEL_HASHTAGS.get());
        assertTrue(Settings.HIDE_FEED_HASHTAGS.rebootApp);
        assertTrue(Settings.HIDE_REEL_HASHTAGS.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_FEED_HASHTAGS.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_REEL_HASHTAGS.key));
        assertTrue(PatchFamily.EXPAND_CAPTIONS.switches.containsAll(Arrays.asList(Settings.HIDE_FEED_HASHTAGS, Settings.HIDE_REEL_HASHTAGS)));
    }
    @Test public void itWorksWithoutTheFeedSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.EXPAND_CAPTIONS));
        Preference row = page.getPreferenceScreen().findPreference(Settings.EXPAND_REEL_CAPTIONS.key);
        assertNotNull(row);
        assertFalse("the feed switch is off", Settings.EXPAND_CAPTIONS.get());
        assertTrue("usable on its own", row.isEnabled());
        assertNotNull("the feed switch keeps its own row",
                page.getPreferenceScreen().findPreference(Settings.EXPAND_CAPTIONS.key));
    }
    @Test public void withoutTheExpandCaptionsPatchThereIsNoSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.FEED_HEADER_LINE));
        assertNull(page.getPreferenceScreen().findPreference(Settings.EXPAND_REEL_CAPTIONS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.FEED_CAPTION_IN_PLACE.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REEL_CAPTION_IN_PLACE.key));
    }
    /**
     * Discussion #1168: Open captions on the post sits under Feed right after Hide hashtags in captions,
     * starts off, needs no restart and is kept in a backup.
     */
    @Test public void theInPlaceSwitchFollowsTheFeedHashtagsAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.EXPAND_CAPTIONS));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.FEED_CAPTION_IN_PLACE.key);
        assertNotNull(row);
        assertEquals("Open captions on the post", row.getTitle().toString());
        assertEquals("Tapping \"more\" or the caption on a post in your feed shows the whole caption right there instead "
                + "of opening the comments. The comment button still opens them.", row.getSummary().toString());
        PreferenceGroup feed = row.getParent();
        assertEquals("Feed", feed.getTitle().toString());
        assertEquals("right after the feed's hashtags", indexOf(feed, Settings.HIDE_FEED_HASHTAGS.key) + 1,
                indexOf(feed, Settings.FEED_CAPTION_IN_PLACE.key));
        assertFalse(row.isChecked());
        assertTrue("usable without Expand captions", row.isEnabled());
        assertFalse(Settings.FEED_CAPTION_IN_PLACE.get());
        assertFalse("read at each tap", Settings.FEED_CAPTION_IN_PLACE.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FEED_CAPTION_IN_PLACE.key));
        assertTrue(PatchFamily.EXPAND_CAPTIONS.switches.contains(Settings.FEED_CAPTION_IN_PLACE));
    }
    /** A build where Expand captions went in without the caption tap offers the rest and not this switch. */
    @Test public void withoutTheCaptionTapThereIsNoInPlaceSwitch() throws Exception {
        PatchFamily.captionInPlaceForTests = false;
        try {
            open(EnumSet.of(PatchFamily.EXPAND_CAPTIONS));
            assertNull(page.getPreferenceScreen().findPreference(Settings.FEED_CAPTION_IN_PLACE.key));
            assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_FEED_HASHTAGS.key));
        } finally {
            PatchFamily.captionInPlaceForTests = null;
        }
    }
    /**
     * Discussion #1168: Open captions on the reel sits under Reels right after its hashtags, starts off,
     * needs no restart and is kept in a backup.
     */
    @Test public void theReelInPlaceSwitchFollowsTheReelHashtagsAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.EXPAND_CAPTIONS));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.REEL_CAPTION_IN_PLACE.key);
        assertNotNull(row);
        assertEquals("Open captions on the reel", row.getTitle().toString());
        assertEquals("Tapping \"more\" or the caption on a reel shows the whole caption right there instead of opening "
                + "the comments. The comment button still opens them.", row.getSummary().toString());
        PreferenceGroup reels = row.getParent();
        assertEquals("Reels", reels.getTitle().toString());
        assertEquals("right after the reels' hashtags", indexOf(reels, Settings.HIDE_REEL_HASHTAGS.key) + 1,
                indexOf(reels, Settings.REEL_CAPTION_IN_PLACE.key));
        assertFalse(row.isChecked());
        assertTrue("usable without Expand captions on reels", row.isEnabled());
        assertFalse("read at each tap", Settings.REEL_CAPTION_IN_PLACE.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_CAPTION_IN_PLACE.key));
        assertTrue(PatchFamily.EXPAND_CAPTIONS.switches.contains(Settings.REEL_CAPTION_IN_PLACE));
    }
    /** A build where Expand captions went in without the reel caption tap offers the feed's switch and not this one. */
    @Test public void withoutTheReelCaptionTapThereIsNoReelInPlaceSwitch() throws Exception {
        PatchFamily.reelCaptionInPlaceForTests = false;
        try {
            open(EnumSet.of(PatchFamily.EXPAND_CAPTIONS));
            assertNull(page.getPreferenceScreen().findPreference(Settings.REEL_CAPTION_IN_PLACE.key));
            assertNotNull("the feed's switch stays", page.getPreferenceScreen().findPreference(Settings.FEED_CAPTION_IN_PLACE.key));
        } finally {
            PatchFamily.reelCaptionInPlaceForTests = null;
        }
    }
}
