/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.preference.EditTextPreference;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.SwitchPreference;

import java.util.EnumSet;

import app.hushgram.extension.instagram.media.PlaybackQuality;
import app.hushgram.extension.instagram.stories.StoryRingColor;
import app.hushgram.extension.instagram.stories.StoryRingSize;
import app.hushgram.extension.instagram.stories.StoryRingThickness;
import app.hushgram.extension.instagram.stories.StoryTimeMode;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.Setting;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@SuppressWarnings("deprecation")
public class ChildControlAvailabilityTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After public void restore() {
        PatchFamily.inBuildForTests = null;
        ScreenColors.shown = null;
        PauseForTests.resume();
        Settings.START_ON_FOLLOWING.resetToDefault();
        Settings.ONLY_FOLLOWING.resetToDefault();
        Settings.STORY_RING.resetToDefault();
        Settings.STORY_RING_SCALE.resetToDefault();
        Settings.STORY_RING_COLOR.resetToDefault();
        Settings.STORY_RING_CUSTOM.resetToDefault();
        Settings.STORY_RING_CUSTOM_END.resetToDefault();
        Settings.STORY_RING_THICKNESS.resetToDefault();
        Settings.DEFAULT_PLAYBACK_QUALITY.resetToDefault();
        Settings.PLAYBACK_QUALITY.resetToDefault();
        Settings.DOWNLOAD_REELS.resetToDefault();
        Settings.SHOW_STORY_TIME.resetToDefault();
        Settings.STORY_TIME_MODE.resetToDefault();
        Settings.FULL_SCREEN_REELS.resetToDefault();
        Settings.FILL_REEL_SCREEN.resetToDefault();
        Settings.FIT_REEL_SCREEN.resetToDefault();
    }

    /** Only accounts you follow works on its own (#925): Start Home on Following off leaves it on and usable. */
    @Test public void onlyAccountsYouFollowNeedsNoOtherSwitch() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.FOLLOWING_FEED);
        Settings.START_ON_FOLLOWING.save(false);
        Settings.ONLY_FOLLOWING.save(true);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
            SwitchPreference row = (SwitchPreference) page.findPreference(Settings.ONLY_FOLLOWING.key);
            assertNotNull(row);
            assertTrue("usable with Start Home on Following off", row.isEnabled());
            assertTrue(row.isChecked());
            assertTrue(Settings.ONLY_FOLLOWING.isAvailable());
            ((SwitchPreference) page.findPreference(Settings.START_ON_FOLLOWING.key)).setChecked(true);
            ((SwitchPreference) page.findPreference(Settings.START_ON_FOLLOWING.key)).setChecked(false);
            ShadowLooper.idleMainLooper();
            assertTrue("turning Start Home on Following off leaves it as it was", row.isEnabled());
            assertTrue(Settings.ONLY_FOLLOWING.savedValue());
        }
    }

    @Test public void ringSizeKeepsItsSavedChoiceAcrossParentChanges() {
        Settings.STORY_RING_SCALE.save(StoryRingSize.LARGEST);
        checkParent(Settings.STORY_RING, Settings.STORY_RING_SCALE, PatchFamily.STORY_RING,
                "Turn on Story ring size to use this choice.", "LARGEST");
    }

    @Test public void ringColorKeepsItsSavedChoiceAcrossParentChanges() {
        Settings.STORY_RING_COLOR.save(StoryRingColor.GOLD);
        checkParent(Settings.STORY_RING, Settings.STORY_RING_COLOR, PatchFamily.STORY_RING,
                "Turn on Story ring size to use this choice.", "GOLD");
    }

    @Test public void ringThicknessKeepsItsSavedChoiceAcrossParentChanges() {
        Settings.STORY_RING_THICKNESS.save(StoryRingThickness.PERCENT_75);
        checkParent(Settings.STORY_RING, Settings.STORY_RING_THICKNESS, PatchFamily.STORY_RING,
                "Turn on Story ring size to use this choice.", "PERCENT_75");
    }

    @Test public void customRingColorsKeepWhatWasTypedAcrossParentChanges() {
        Settings.STORY_RING_CUSTOM.save("#4A6B82");
        Settings.STORY_RING_CUSTOM_END.save("#FF8A00");
        checkParent(Settings.STORY_RING, Settings.STORY_RING_CUSTOM, PatchFamily.STORY_RING,
                "Turn on Story ring size to use this choice.", "#4A6B82");
        checkParent(Settings.STORY_RING, Settings.STORY_RING_CUSTOM_END, PatchFamily.STORY_RING,
                "Turn on Story ring size to use this choice.", "#FF8A00");
    }

    @Test public void followLabelKeepsItsSavedChoiceAcrossChipChanges() {
        Settings.FOLLOW_LABEL_PLACE.save(app.hushgram.extension.instagram.profile.FollowLabelPlace.UNDER_PICTURE);
        try {
            checkParent(Settings.FRIENDSHIP_STATUS_CHIP, Settings.FOLLOW_LABEL_PLACE, PatchFamily.FRIENDSHIP_STATUS,
                    "Turn on Show it as a chip to use this choice.", "UNDER_PICTURE");
        } finally {
            Settings.FRIENDSHIP_STATUS_CHIP.resetToDefault();
            Settings.FOLLOW_LABEL_PLACE.resetToDefault();
        }
    }

    @Test public void storyTimeKeepsItsSavedChoiceAcrossParentChanges() {
        Settings.STORY_TIME_MODE.save(StoryTimeMode.TIME_LEFT);
        checkParent(Settings.SHOW_STORY_TIME, Settings.STORY_TIME_MODE, PatchFamily.STORY_TIME,
                "Turn on Show a story's exact time to use this choice.", "TIME_LEFT");
    }

    @Test public void mentionLookKeepsItsSavedChoiceAcrossParentChanges() {
        Settings.STORY_MENTIONS_LOOK.save(app.hushgram.extension.instagram.stories.StoryMentionsLook.TOP_BAR);
        try {
            checkParent(Settings.SHOW_STORY_MENTIONS, Settings.STORY_MENTIONS_LOOK, PatchFamily.STORY_MENTIONS,
                    "Turn on See who a story mentions to use this choice.", "TOP_BAR");
        } finally {
            Settings.SHOW_STORY_MENTIONS.resetToDefault();
            Settings.STORY_MENTIONS_LOOK.resetToDefault();
        }
    }

    @Test public void pillLookKeepsItsSavedChoiceAcrossParentChanges() {
        Settings.CAROUSEL_PILL_LOOK.save(app.hushgram.extension.instagram.feed.OverlayLook.FROSTED);
        try {
            checkParent(Settings.CAROUSEL_DOTS_PILL, Settings.CAROUSEL_PILL_LOOK, PatchFamily.CAROUSEL_ARROWS,
                    "Turn on Page dots on a pill to use this choice.", "FROSTED");
        } finally {
            Settings.CAROUSEL_DOTS_PILL.resetToDefault();
            Settings.CAROUSEL_PILL_LOOK.resetToDefault();
        }
    }

    @Test public void feedSeekBarLookKeepsItsSavedChoiceAcrossParentChanges() {
        Settings.FEED_SEEK_BAR_LOOK.save(app.hushgram.extension.instagram.feed.OverlayLook.SEE_THROUGH);
        try {
            checkParent(Settings.FEED_SEEK_BAR, Settings.FEED_SEEK_BAR_LOOK, PatchFamily.FEED_SEEK_BAR,
                    "Turn on Seek bar on feed videos or its button to use this choice.", "SEE_THROUGH");
        } finally {
            Settings.FEED_SEEK_BAR.resetToDefault();
            Settings.FEED_SEEK_BAR_LOOK.resetToDefault();
        }
    }

    @Test public void storySeekBarLookKeepsItsSavedChoiceAcrossParentChanges() {
        Settings.STORY_SEEK_BAR_LOOK.save(app.hushgram.extension.instagram.feed.OverlayLook.FROSTED);
        try {
            checkParent(Settings.STORY_SEEK_BAR, Settings.STORY_SEEK_BAR_LOOK, PatchFamily.STORY_SEEK_BAR,
                    "Turn on Seek bar on stories to use this choice.", "FROSTED");
        } finally {
            Settings.STORY_SEEK_BAR.resetToDefault();
            Settings.STORY_SEEK_BAR_LOOK.resetToDefault();
        }
    }

    @Test public void storySeekBarPositionKeepsItsSavedChoiceAcrossParentChanges() {
        Settings.STORY_SEEK_BAR_POSITION.save(app.hushgram.extension.instagram.stories.StorySeekBarPosition.BELOW);
        try {
            checkParent(Settings.STORY_SEEK_BAR, Settings.STORY_SEEK_BAR_POSITION, PatchFamily.STORY_SEEK_BAR,
                    "Turn on Seek bar on stories to use this choice.", "BELOW");
        } finally {
            Settings.STORY_SEEK_BAR.resetToDefault();
            Settings.STORY_SEEK_BAR_POSITION.resetToDefault();
        }
    }

    @Test public void captionLinesKeepItsSavedChoiceAcrossParentChanges() {
        Settings.CAPTION_LINES.save(app.hushgram.extension.instagram.feed.CaptionLines.FOUR);
        try {
            checkParent(Settings.EXPAND_CAPTIONS, Settings.CAPTION_LINES, PatchFamily.EXPAND_CAPTIONS,
                    "Turn on Expand captions to use this choice.", "FOUR");
        } finally {
            Settings.EXPAND_CAPTIONS.resetToDefault();
            Settings.CAPTION_LINES.resetToDefault();
        }
    }

    @Test public void reelCaptionLinesKeepTheirSavedChoiceAcrossParentChanges() {
        // The reels' own count rests under Expand captions on reels and keeps its pick (#771).
        Settings.REEL_CAPTION_LINES.save(app.hushgram.extension.instagram.feed.CaptionLines.FOUR);
        try {
            checkParent(Settings.EXPAND_REEL_CAPTIONS, Settings.REEL_CAPTION_LINES, PatchFamily.EXPAND_CAPTIONS,
                    "Turn on Expand captions on reels to use this choice.", "FOUR");
        } finally {
            Settings.EXPAND_REEL_CAPTIONS.resetToDefault();
            Settings.REEL_CAPTION_LINES.resetToDefault();
        }
    }

    @Test public void captionLinesSummaryNamesThePickedCount() {
        // Every count shares one explanation, so without the count the row never said which one was picked (#771).
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.EXPAND_CAPTIONS);
        Settings.EXPAND_CAPTIONS.save(true);
        Settings.CAPTION_LINES.save(app.hushgram.extension.instagram.feed.CaptionLines.FOUR);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
            ListPreference row = (ListPreference) page.findPreference(Settings.CAPTION_LINES.key);
            assertNotNull(row);
            String cut = L10n.t("Captions longer than that end with \"more\", which opens the rest.");
            assertEquals(L10n.t("4 lines") + "\n" + cut, String.valueOf(row.getSummary()));
            row.setValue("TEN");
            assertEquals(L10n.t("10 lines") + "\n" + cut, String.valueOf(row.getSummary()));
            row.setValue("WHOLE");
            assertEquals(L10n.t("The whole caption shows, with no \"more\" to tap."), String.valueOf(row.getSummary()));
        } finally {
            Settings.EXPAND_CAPTIONS.resetToDefault();
            Settings.CAPTION_LINES.resetToDefault();
        }
    }

    @Test public void playbackKeepsItsSavedChoiceAcrossParentChanges() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        checkParent(Settings.DEFAULT_PLAYBACK_QUALITY, Settings.PLAYBACK_QUALITY, PatchFamily.PLAYBACK_QUALITY,
                "Turn on Default playback quality to use this choice.", "HIGHEST");
    }

    @Test public void fillTheScreenRestsWhileShowTheWholeReelIsOn() {
        // Show the whole reel wins over Fill the screen, so with both on Fill did nothing and nothing said why (#755).
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.FULL_SCREEN_BARS);
        Settings.FULL_SCREEN_REELS.save(true);
        Settings.FILL_REEL_SCREEN.save(true);
        Settings.FIT_REEL_SCREEN.save(true);
        String reason = L10n.t("Turn off Show the whole reel to use this choice.");
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
            SwitchPreference fill = (SwitchPreference) page.findPreference(Settings.FILL_REEL_SCREEN.key);
            SwitchPreference fit = (SwitchPreference) page.findPreference(Settings.FIT_REEL_SCREEN.key);
            assertNotNull(fill);
            assertFalse(fill.isEnabled());
            assertEquals(reason, String.valueOf(fill.getSummary()));
            assertTrue(fill.isChecked());
            fit.setChecked(false);
            ShadowLooper.idleMainLooper();
            assertTrue(fill.isEnabled());
            assertEquals(ReelsCategory.fillSummary(), String.valueOf(fill.getSummary()));
            assertTrue(Settings.FILL_REEL_SCREEN.savedValue());
            fit.setChecked(true);
            ShadowLooper.idleMainLooper();
            assertFalse(fill.isEnabled());
            assertEquals(reason, String.valueOf(fill.getSummary()));
            assertTrue(Settings.FILL_REEL_SCREEN.savedValue());
            ((SwitchPreference) page.findPreference(Settings.FULL_SCREEN_REELS.key)).setChecked(false);
            fit.setChecked(false);
            ShadowLooper.idleMainLooper();
            assertFalse(fill.isEnabled());
        }
    }

    @Test @Config(qualifiers = "es")
    public void unavailableExplanationsUseTheSelectedLanguage() {
        Settings.STORY_RING_SCALE.save(StoryRingSize.LARGER);
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.DATA_SAVER);
        checkParent(Settings.STORY_RING, Settings.STORY_RING_SCALE, PatchFamily.STORY_RING,
                "Turn on Story ring size to use this choice.", "LARGER");
        checkParent(Settings.DEFAULT_PLAYBACK_QUALITY, Settings.PLAYBACK_QUALITY, PatchFamily.PLAYBACK_QUALITY,
                "Turn on Default playback quality to use this choice.", "DATA_SAVER");
        assertNotEquals("Turn on Story ring size to use this choice.",
                L10n.t("Turn on Story ring size to use this choice."));
    }

    @Test public void missingFamiliesHaveNoChildControlsAndDownloadsStayAvailableWhilePaused() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REEL_DOWNLOAD);
        Settings.DOWNLOAD_REELS.save(false);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
            assertNull(page.findPreference(Settings.ONLY_FOLLOWING.key));
            assertNull(page.findPreference(Settings.STORY_RING_SCALE.key));
            assertNull(page.findPreference(Settings.STORY_RING_COLOR.key));
            assertNull(page.findPreference(Settings.STORY_RING_THICKNESS.key));
            assertNull(page.findPreference(Settings.STORY_RING_CUSTOM.key));
            assertNull(page.findPreference(Settings.STORY_RING_CUSTOM_END.key));
            assertNull(page.findPreference(Settings.PLAYBACK_QUALITY.key));
            assertTrue(page.findPreference(BaseSettings.PAUSED.key).isEnabled());
            assertTrue(page.findPreference(Settings.DOWNLOAD_QUALITY.key).isEnabled());
        }
    }

    private static void checkParent(BooleanSetting parent, Setting<?> child, PatchFamily family,
                                    String explanation, String saved) {
        PatchFamily.inBuildForTests = EnumSet.of(family);
        parent.save(false);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
            Preference row = page.findPreference(child.key);
            assertNotNull(row);
            assertFalse(row.isEnabled());
            assertEquals(L10n.t(explanation), String.valueOf(row.getSummary()));
            assertEquals(saved, child.savedValue().toString());
            ((SwitchPreference) page.findPreference(parent.key)).setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(row.isEnabled());
            assertNotEquals(L10n.t(explanation), String.valueOf(row.getSummary()));
            assertEquals(saved, child.savedValue().toString());
            if (row instanceof ListPreference) assertEquals(saved, ((ListPreference) row).getValue());
            else if (row instanceof EditTextPreference) assertEquals(saved, ((EditTextPreference) row).getText());
            else assertTrue(((SwitchPreference) row).isChecked());
            ((SwitchPreference) page.findPreference(parent.key)).setChecked(false);
            ShadowLooper.idleMainLooper();
            assertFalse(row.isEnabled());
            assertEquals(L10n.t(explanation), String.valueOf(row.getSummary()));
            assertEquals(saved, child.savedValue().toString());
        }
    }
}
