/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceCategory;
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
import app.hushgram.extension.shared.settings.PauseForTests;

/** Hide comments' switches: under Comments, off to start, and Hide Reply on comments right after Hide comments. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class HideCommentsSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.HIDE_COMMENTS.resetToDefault();
        Settings.HIDE_COMMENT_REPLY.resetToDefault();
        Settings.HIDE_COMMENT_LIKES.resetToDefault();
        Settings.COMMENT_KEEP_COUNTS.resetToDefault();
        Settings.HIDE_COMMENT_AI_LABELS.resetToDefault();
        Settings.HIDE_COMMENT_BOX.resetToDefault();
        Settings.HIDE_COMMENT_SEARCH_PROMPT.resetToDefault();
        Settings.HIDE_COMMENT_GIFT_BUTTON.resetToDefault();
        Settings.HIDE_COMMENT_ABOUT_BUTTON.resetToDefault();
        Settings.HIDE_COMMENT_FACEBOOK_ROW.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        PatchFamily.commentReplyForTests = null;
        PatchFamily.commentLikesForTests = null;
        PatchFamily.commentAiLabelForTests = null;
        PatchFamily.commentAboutButtonForTests = null;
        PatchFamily.commentFacebookRowForTests = null;
        Settings.HIDE_COMMENTS.resetToDefault();
        Settings.HIDE_COMMENT_REPLY.resetToDefault();
        Settings.HIDE_COMMENT_LIKES.resetToDefault();
        Settings.COMMENT_KEEP_COUNTS.resetToDefault();
        Settings.HIDE_COMMENT_AI_LABELS.resetToDefault();
        Settings.HIDE_COMMENT_BOX.resetToDefault();
        Settings.HIDE_COMMENT_SEARCH_PROMPT.resetToDefault();
        Settings.HIDE_COMMENT_GIFT_BUTTON.resetToDefault();
        Settings.HIDE_COMMENT_ABOUT_BUTTON.resetToDefault();
        Settings.HIDE_COMMENT_FACEBOOK_ROW.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(boolean installed) throws Exception {
        PatchFamily.inBuildForTests = installed ? EnumSet.of(PatchFamily.HIDE_COMMENTS) : EnumSet.noneOf(PatchFamily.class);
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    @Test public void missingPatchHasNoRow() throws Exception {
        open(false);
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENTS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_REPLY.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_LIKES.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_AI_LABELS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_BOX.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_SEARCH_PROMPT.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_GIFT_BUTTON.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_ABOUT_BUTTON.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_FACEBOOK_ROW.key));
    }
    @Test public void theSwitchSitsUnderCommentsAndStartsOff() throws Exception {
        open(true);
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENTS.key);
        assertNotNull(row);
        assertEquals("Hide comments", row.getTitle().toString());
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), row);
        assertNotNull(section);
        assertEquals("Comments", section.getTitle().toString());
        assertFalse(row.isChecked());
        assertFalse(Settings.HIDE_COMMENTS.get());
        assertEquals(Arrays.asList(Settings.HIDE_COMMENTS, Settings.HIDE_COMMENT_REPLY, Settings.HIDE_COMMENT_LIKES,
                Settings.COMMENT_KEEP_COUNTS, Settings.HIDE_COMMENT_AI_LABELS, Settings.HIDE_COMMENT_BOX, Settings.HIDE_COMMENT_SEARCH_PROMPT,
                Settings.HIDE_COMMENT_GIFT_BUTTON, Settings.HIDE_COMMENT_ABOUT_BUTTON, Settings.HIDE_COMMENT_FACEBOOK_ROW),
                PatchFamily.HIDE_COMMENTS.switches);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_COMMENTS.key));
        row.setChecked(true);
        assertTrue(Settings.HIDE_COMMENTS.get());
    }
    /** #619: Reply's own switch, named with Instagram's word, sits right under Hide comments and starts off. */
    @Test public void theReplySwitchFollowsHideCommentsAndStartsOff() throws Exception {
        open(true);
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_REPLY.key);
        assertNotNull(row);
        assertEquals("Hide Reply on comments", row.getTitle().toString());
        assertEquals("Takes Reply off each comment in a post's or reel's comments. View more replies stays, so you can "
                + "still open them.", row.getSummary().toString());
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), row);
        assertNotNull(section);
        assertEquals("Comments", section.getTitle().toString());
        assertEquals("right after Hide comments", Settings.HIDE_COMMENTS.key,
                section.getPreference(indexOf(section, row) - 1).getKey());
        assertFalse(row.isChecked());
        assertFalse(Settings.HIDE_COMMENT_REPLY.get());
        assertFalse("each comment reads the switch as it's drawn, so no restart prompt", Settings.HIDE_COMMENT_REPLY.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_COMMENT_REPLY.key));
        row.setChecked(true);
        assertTrue(Settings.HIDE_COMMENT_REPLY.get());
        assertFalse("Hide comments keeps its own value", Settings.HIDE_COMMENTS.get());
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.HIDE_COMMENTS), false);
        for (String line : report) assertFalse(report.toString(), line.contains("Hide Reply on comments: not in this build"));
    }
    /** A build whose comment line moved keeps Hide comments, leaves out Reply's switch and says so in the report. */
    @Test public void aBuildWithoutReplyKeepsHideComments() throws Exception {
        PatchFamily.commentReplyForTests = false;
        open(true);
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENTS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_REPLY.key));
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.HIDE_COMMENTS), false);
        assertTrue(report.toString(), report.contains(
                "  Hide Reply on comments: not in this build (the line under a comment didn't match)"));
    }
    /** #762: the heart and like count get their own switch, right after Reply's, starting off. */
    @Test public void theLikesSwitchFollowsReplyAndStartsOff() throws Exception {
        open(true);
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_LIKES.key);
        assertNotNull(row);
        assertEquals("Hide likes on comments", row.getTitle().toString());
        assertEquals("Takes the heart and the like count off each comment in a post's or reel's comments.",
                row.getSummary().toString());
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), row);
        assertNotNull(section);
        assertEquals("Comments", section.getTitle().toString());
        assertEquals("right after Hide Reply on comments", Settings.HIDE_COMMENT_REPLY.key,
                section.getPreference(indexOf(section, row) - 1).getKey());
        assertFalse(row.isChecked());
        assertFalse(Settings.HIDE_COMMENT_LIKES.get());
        assertFalse("each comment reads the switch as it's drawn, so no restart prompt", Settings.HIDE_COMMENT_LIKES.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_COMMENT_LIKES.key));
        row.setChecked(true);
        assertTrue(Settings.HIDE_COMMENT_LIKES.get());
        assertFalse("Hide comments keeps its own value", Settings.HIDE_COMMENTS.get());
        assertFalse("Reply keeps its own value", Settings.HIDE_COMMENT_REPLY.get());
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.HIDE_COMMENTS), false);
        for (String line : report) assertFalse(report.toString(), line.contains("Hide likes on comments: not in this build"));
    }
    /**
     * #1082: Keep the counts on comments follows the likes switch, starts off and needs no restart.
     * It stays while either the Reply or the likes part is in the build, and goes with both.
     */
    @Test public void keepTheCountsFollowsLikesAndStartsOff() throws Exception {
        open(true);
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.COMMENT_KEEP_COUNTS.key);
        assertNotNull(row);
        assertEquals("Keep the counts on comments", row.getTitle().toString());
        assertEquals("While Hide Reply on comments or Hide likes on comments is on, each comment keeps its heart, like "
                + "count and reply count, and tapping them does nothing.", row.getSummary().toString());
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), row);
        assertNotNull(section);
        assertEquals("right after Hide likes on comments", Settings.HIDE_COMMENT_LIKES.key,
                section.getPreference(indexOf(section, row) - 1).getKey());
        assertFalse(row.isChecked());
        assertFalse(Settings.COMMENT_KEEP_COUNTS.get());
        assertFalse("each comment reads the switch as it's drawn, so no restart prompt", Settings.COMMENT_KEEP_COUNTS.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.COMMENT_KEEP_COUNTS.key));
        row.setChecked(true);
        assertTrue(Settings.COMMENT_KEEP_COUNTS.get());
        assertFalse("the heart keeps its own value", Settings.HIDE_COMMENT_LIKES.get());

        controller.close();
        PatchFamily.commentLikesForTests = false;
        open(true);
        assertNotNull("Reply alone keeps it", page.getPreferenceScreen().findPreference(Settings.COMMENT_KEEP_COUNTS.key));
        controller.close();
        PatchFamily.commentReplyForTests = false;
        open(true);
        assertNull("with neither part it goes", page.getPreferenceScreen().findPreference(Settings.COMMENT_KEEP_COUNTS.key));
    }

    /** A build whose comment heart moved keeps the other switches, leaves out the likes row and says so. */
    @Test public void aBuildWithoutTheHeartKeepsTheRest() throws Exception {
        PatchFamily.commentLikesForTests = false;
        open(true);
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENTS.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_REPLY.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_LIKES.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_BOX.key));
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.HIDE_COMMENTS), false);
        assertTrue(report.toString(), report.contains(
                "  Hide likes on comments: not in this build (the comment row's heart didn't match)"));
    }
    /** #787: the AI label on a comment's name line gets its own switch, right after the likes one, starting off. */
    @Test public void theAiLabelSwitchFollowsLikesAndStartsOff() throws Exception {
        open(true);
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_AI_LABELS.key);
        assertNotNull(row);
        assertEquals("Hide AI labels on comments", row.getTitle().toString());
        assertEquals("Takes AI-generated profile and similar AI labels off the line with a commenter's name. The name and "
                + "the time stay.", row.getSummary().toString());
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), row);
        assertNotNull(section);
        assertEquals("Comments", section.getTitle().toString());
        assertEquals("right after Keep the counts on comments", Settings.COMMENT_KEEP_COUNTS.key,
                section.getPreference(indexOf(section, row) - 1).getKey());
        assertFalse(row.isChecked());
        assertFalse(Settings.HIDE_COMMENT_AI_LABELS.get());
        assertFalse("each comment reads the switch as it's built, so no restart prompt", Settings.HIDE_COMMENT_AI_LABELS.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_COMMENT_AI_LABELS.key));
        row.setChecked(true);
        assertTrue(Settings.HIDE_COMMENT_AI_LABELS.get());
        assertFalse("the heart keeps its own value", Settings.HIDE_COMMENT_LIKES.get());
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.HIDE_COMMENTS), false);
        for (String line : report) assertFalse(report.toString(), line.contains("Hide AI labels on comments: not in this build"));
    }
    /** A build whose comment name line moved keeps the other switches, leaves out the AI label row and says so. */
    @Test public void aBuildWithoutTheAiLabelKeepsTheRest() throws Exception {
        PatchFamily.commentAiLabelForTests = false;
        open(true);
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENTS.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_LIKES.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_AI_LABELS.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_BOX.key));
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.HIDE_COMMENTS), false);
        assertTrue(report.toString(), report.contains(
                "  Hide AI labels on comments: not in this build (the AI label on a comment's name line didn't match)"));
    }
    /** #762: the comment box switch comes last in the group, starts off and needs no restart. */
    @Test public void theCommentBoxSwitchFollowsLikesAndStartsOff() throws Exception {
        open(true);
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_BOX.key);
        assertNotNull(row);
        assertEquals("Hide the comment box", row.getTitle().toString());
        assertEquals("Takes the comment box, with your picture and Post, off the bottom of a post's or reel's comments. "
                + "Turn it off when you want to comment.", row.getSummary().toString());
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), row);
        assertNotNull(section);
        assertEquals("Comments", section.getTitle().toString());
        assertEquals("right after the comments from Facebook switch", Settings.HIDE_COMMENT_FACEBOOK_ROW.key,
                section.getPreference(indexOf(section, row) - 1).getKey());
        assertFalse(row.isChecked());
        assertFalse(Settings.HIDE_COMMENT_BOX.get());
        assertFalse("the box hides as the sheet draws, so no restart prompt", Settings.HIDE_COMMENT_BOX.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_COMMENT_BOX.key));
        row.setChecked(true);
        assertTrue(Settings.HIDE_COMMENT_BOX.get());
        assertFalse("the heart keeps its own value", Settings.HIDE_COMMENT_LIKES.get());
    }
    /**
     * #869: the search suggestion's switch sits between the AI labels and the comment box, the one
     * above the comments, and the gift button's right after the box it sits in. Both start off and
     * need no restart.
     */
    @Test public void theSuggestionAndGiftSwitchesSitAroundTheBoxAndStartOff() throws Exception {
        open(true);
        SwitchPreference prompt = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_SEARCH_PROMPT.key);
        SwitchPreference gift = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_GIFT_BUTTON.key);
        assertNotNull(prompt);
        assertNotNull(gift);
        assertEquals("Hide search suggestions in comments", prompt.getTitle().toString());
        assertEquals("Takes the Meta AI search suggestion off the top of a post's or reel's comments. Not every post has one.",
                prompt.getSummary().toString());
        assertEquals("Hide the gift button", gift.getTitle().toString());
        assertEquals("Takes the gift button off the right end of the comment box. The box itself stays.",
                gift.getSummary().toString());
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), prompt);
        assertNotNull(section);
        assertEquals("Comments", section.getTitle().toString());
        assertSame(section, categoryHolding(page.getPreferenceScreen(), gift));
        assertEquals(Settings.HIDE_COMMENT_AI_LABELS.key, section.getPreference(indexOf(section, prompt) - 1).getKey());
        assertEquals(Settings.HIDE_COMMENT_BOX.key, section.getPreference(indexOf(section, gift) - 1).getKey());
        for (SwitchPreference row : new SwitchPreference[]{prompt, gift}) assertFalse(row.isChecked());
        assertFalse(Settings.HIDE_COMMENT_SEARCH_PROMPT.get());
        assertFalse(Settings.HIDE_COMMENT_GIFT_BUTTON.get());
        assertFalse("each frame reads the switch, so no restart prompt", Settings.HIDE_COMMENT_SEARCH_PROMPT.rebootApp);
        assertFalse(Settings.HIDE_COMMENT_GIFT_BUTTON.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_COMMENT_SEARCH_PROMPT.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_COMMENT_GIFT_BUTTON.key));
        gift.setChecked(true);
        assertTrue(Settings.HIDE_COMMENT_GIFT_BUTTON.get());
        assertFalse("each keeps its own value", Settings.HIDE_COMMENT_SEARCH_PROMPT.get());
        assertFalse(Settings.HIDE_COMMENT_BOX.get());
    }
    /**
     * #869: the (i) button's switch sits right after the search suggestion's, the other thing at the
     * top of the comments, and starts off. The row reads it as it's built, so no restart prompt.
     */
    @Test public void theAboutButtonSwitchFollowsTheSuggestionAndStartsOff() throws Exception {
        open(true);
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_ABOUT_BUTTON.key);
        assertNotNull(row);
        assertEquals("Hide the (i) button in comments", row.getTitle().toString());
        assertEquals("Takes the (i) button off the top right of a post's or reel's comments, and the row with an (i) "
                + "that can sit above a reel's first comment. Not every post has them.", row.getSummary().toString());
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), row);
        assertNotNull(section);
        assertEquals("Comments", section.getTitle().toString());
        assertEquals(Settings.HIDE_COMMENT_SEARCH_PROMPT.key, section.getPreference(indexOf(section, row) - 1).getKey());
        assertFalse(row.isChecked());
        assertFalse(Settings.HIDE_COMMENT_ABOUT_BUTTON.get());
        assertFalse(Settings.HIDE_COMMENT_ABOUT_BUTTON.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_COMMENT_ABOUT_BUTTON.key));
        row.setChecked(true);
        assertTrue(Settings.HIDE_COMMENT_ABOUT_BUTTON.get());
        assertFalse("each keeps its own value", Settings.HIDE_COMMENT_SEARCH_PROMPT.get());
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.HIDE_COMMENTS), false);
        for (String line : report) assertFalse(report.toString(), line.contains("Hide the (i) button in comments: not in this build"));
    }
    /** A build whose comment sheet row moved keeps the other switches, leaves out the (i) row and says so. */
    @Test public void aBuildWithoutTheAboutButtonKeepsTheRest() throws Exception {
        PatchFamily.commentAboutButtonForTests = false;
        open(true);
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_ABOUT_BUTTON.key));
        SwitchPreference box = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_BOX.key);
        assertNotNull(box);
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_SEARCH_PROMPT.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_GIFT_BUTTON.key));
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), box);
        SwitchPreference facebook = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_FACEBOOK_ROW.key);
        assertNotNull("the comments from Facebook switch stays", facebook);
        assertEquals(Settings.HIDE_COMMENT_SEARCH_PROMPT.key, section.getPreference(indexOf(section, facebook) - 1).getKey());
        assertEquals(Settings.HIDE_COMMENT_FACEBOOK_ROW.key, section.getPreference(indexOf(section, box) - 1).getKey());
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.HIDE_COMMENTS), false);
        assertTrue(report.toString(), report.contains(
                "  Hide the (i) button in comments: not in this build (the row above a sheet's comments didn't match)"));
    }
    /**
     * #869: the comments from Facebook switch sits right after the (i) button's, the other row the
     * comment list can hold that isn't a comment, and starts off. The list reads it as it's built, so
     * no restart prompt.
     */
    @Test public void theFacebookRowSwitchFollowsTheAboutButtonAndStartsOff() throws Exception {
        open(true);
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_FACEBOOK_ROW.key);
        assertNotNull(row);
        assertEquals("Hide comments from Facebook", row.getTitle().toString());
        assertEquals("Takes the row that opens a post's comments from Facebook, like 18 comments from Facebook, out of "
                + "its comments. Not every post has one.", row.getSummary().toString());
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), row);
        assertNotNull(section);
        assertEquals("Comments", section.getTitle().toString());
        assertEquals(Settings.HIDE_COMMENT_ABOUT_BUTTON.key, section.getPreference(indexOf(section, row) - 1).getKey());
        assertFalse(row.isChecked());
        assertFalse(Settings.HIDE_COMMENT_FACEBOOK_ROW.get());
        assertFalse(Settings.HIDE_COMMENT_FACEBOOK_ROW.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_COMMENT_FACEBOOK_ROW.key));
        row.setChecked(true);
        assertTrue(Settings.HIDE_COMMENT_FACEBOOK_ROW.get());
        assertFalse("each keeps its own value", Settings.HIDE_COMMENT_ABOUT_BUTTON.get());
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.HIDE_COMMENTS), false);
        for (String line : report) assertFalse(report.toString(), line.contains("Hide comments from Facebook: not in this build"));
    }
    /** A build whose comment list's adds of the row moved keeps the other switches, leaves out that one and says so. */
    @Test public void aBuildWithoutTheFacebookRowKeepsTheRest() throws Exception {
        PatchFamily.commentFacebookRowForTests = false;
        open(true);
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_FACEBOOK_ROW.key));
        SwitchPreference box = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_BOX.key);
        assertNotNull(box);
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_COMMENT_ABOUT_BUTTON.key));
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), box);
        assertEquals(Settings.HIDE_COMMENT_ABOUT_BUTTON.key, section.getPreference(indexOf(section, box) - 1).getKey());
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.HIDE_COMMENTS), false);
        assertTrue(report.toString(), report.contains(
                "  Hide comments from Facebook: not in this build (the comment list's row from Facebook didn't match)"));
    }
    private static int indexOf(PreferenceGroup group, Preference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) if (group.getPreference(i) == row) return i;
        return -1;
    }
    private static PreferenceCategory categoryHolding(PreferenceGroup group, Preference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference child = group.getPreference(i);
            if (child instanceof PreferenceCategory) {
                PreferenceCategory category = (PreferenceCategory) child;
                for (int j = 0; j < category.getPreferenceCount(); j++) {
                    if (category.getPreference(j) == row) return category;
                }
            }
            if (child instanceof PreferenceGroup) {
                PreferenceCategory found = categoryHolding((PreferenceGroup) child, row);
                if (found != null) return found;
            }
        }
        return null;
    }
}
