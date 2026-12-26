/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.app.AlertDialog;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
import android.widget.ListView;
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
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;
import app.hushgram.extension.instagram.feed.HeaderLine;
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
        Settings.FEED_HEADER_LINE_HIDDEN.resetToDefault();
        Settings.REEL_HEADER_LINE_HIDDEN.resetToDefault();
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
        assertEquals(Arrays.asList(Settings.HIDE_FEED_HEADER_LINE, Settings.HIDE_REEL_HEADER_LINE,
                Settings.HIDE_AI_HEADER_LABELS), PatchFamily.FEED_HEADER_LINE.switches);
        assertEquals("Hide the line under names", PatchFamily.FEED_HEADER_LINE.patchName);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_FEED_HEADER_LINE.key));
    }
    private static void tap(ListView list, int at) {
        assertTrue(list.performItemClick(list.getAdapter().getView(at, null, list), at, list.getItemIdAtPosition(at)));
        ShadowLooper.idleMainLooper();
    }

    /** [text] without the direction marks that keep each picked label whole in a right-to-left language. */
    private static String unmarked(CharSequence text) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 0x2066 || c > 0x2069) out.append(c);
        }
        return out.toString();
    }

    /**
     * #771: what the line loses is a list right under its switch, which took Keep the place's spot: the song,
     * the place, the suggestions and the other labels, all ticked to start, greyed while the switch is off.
     * A tick saves at once, and the row says what goes.
     */
    @Test public void thePickSitsUnderTheLineSwitchWithEveryGroupTicked() throws Exception {
        open(EnumSet.of(PatchFamily.FULL_SCREEN_BARS, PatchFamily.EDITS_LABEL, PatchFamily.FEED_HEADER_LINE));
        SwitchPreference line = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_FEED_HEADER_LINE.key);
        Preference pick = page.getPreferenceScreen().findPreference(Settings.FEED_HEADER_LINE_HIDDEN.key);
        assertNotNull(pick);
        assertNull("Keep the place is gone", page.getPreferenceScreen().findPreference(Settings.KEEP_FEED_HEADER_PLACE_KEY));
        assertEquals("What to hide under names", pick.getTitle().toString());
        assertEquals("Takes off: Song, Place, Suggested for you and similar, Other labels. A label you leave shows by "
                + "itself, and Sponsored and Paid partnership stay.", unmarked(pick.getSummary()));
        assertSame(line.getParent(), pick.getParent());
        assertEquals(line.getOrder() + 1, pick.getOrder());
        assertEquals(HeaderLine.ALL, Settings.FEED_HEADER_LINE_HIDDEN.savedValue());
        assertFalse("it rests while the line shows", pick.isEnabled());
        assertFalse(Settings.FEED_HEADER_LINE_HIDDEN.isAvailable());
        assertFalse("each header reads it as it's built, so no restart prompt", Settings.FEED_HEADER_LINE_HIDDEN.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FEED_HEADER_LINE_HIDDEN.key));
        assertEquals("a report shows the pick", Arrays.asList(Settings.FEED_HEADER_LINE_HIDDEN, Settings.REEL_HEADER_LINE_HIDDEN),
                PatchFamily.FEED_HEADER_LINE.choices());
        Settings.HIDE_FEED_HEADER_LINE.save(true);
        assertTrue(Settings.FEED_HEADER_LINE_HIDDEN.isAvailable());

        pick.getOnPreferenceClickListener().onPreferenceClick(pick);
        ShadowLooper.idleMainLooper();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        ListView list = dialog.getListView();
        assertEquals(4, list.getCount());
        assertEquals("Song", list.getItemAtPosition(0).toString());
        assertEquals("Place", list.getItemAtPosition(1).toString());
        assertEquals("Suggested for you and similar", list.getItemAtPosition(2).toString());
        assertEquals("Other labels", list.getItemAtPosition(3).toString());
        for (int i = 0; i < 4; i++) assertTrue("group " + i + " ticked", list.isItemChecked(i));

        tap(list, 1);
        assertEquals("SONG,SUGGESTED,OTHER", Settings.FEED_HEADER_LINE_HIDDEN.savedValue());
        assertEquals("Takes off: Song, Suggested for you and similar, Other labels. A label you leave shows by itself, "
                + "and Sponsored and Paid partnership stay.", unmarked(pick.getSummary()));
        assertEquals("the reels keep their own pick", HeaderLine.ALL, Settings.REEL_HEADER_LINE_HIDDEN.savedValue());
        tap(list, 0);
        tap(list, 2);
        tap(list, 3);
        assertEquals("", Settings.FEED_HEADER_LINE_HIDDEN.savedValue());
        assertEquals("Nothing picked. One label stays on the line by itself, and Sponsored and Paid partnership stay.",
                pick.getSummary().toString());
        tap(list, 1);
        assertEquals("PLACE", Settings.FEED_HEADER_LINE_HIDDEN.savedValue());
    }

    /** #771: the reels' line has its own list right under its switch, all ticked to start. */
    @Test public void theReelsPickSitsUnderTheirLineSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.FEED_HEADER_LINE, PatchFamily.LOW_VIEW_REELS, PatchFamily.REEL_DECLUTTER));
        SwitchPreference line = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_REEL_HEADER_LINE.key);
        Preference pick = page.getPreferenceScreen().findPreference(Settings.REEL_HEADER_LINE_HIDDEN.key);
        assertNotNull(pick);
        assertEquals("What to hide under names", pick.getTitle().toString());
        assertSame(line.getParent(), pick.getParent());
        assertEquals(line.getOrder() + 1, pick.getOrder());
        assertFalse(pick.isEnabled());
        assertEquals(HeaderLine.ALL, Settings.REEL_HEADER_LINE_HIDDEN.savedValue());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.REEL_HEADER_LINE_HIDDEN.key));

        Settings.HIDE_REEL_HEADER_LINE.save(true);
        pick.getOnPreferenceClickListener().onPreferenceClick(pick);
        ShadowLooper.idleMainLooper();
        ListView list = ShadowAlertDialog.getLatestAlertDialog().getListView();
        assertEquals(4, list.getCount());
        tap(list, 0);
        assertEquals("PLACE,SUGGESTED,OTHER", Settings.REEL_HEADER_LINE_HIDDEN.savedValue());
        assertEquals("the feed keeps its own pick", HeaderLine.ALL, Settings.FEED_HEADER_LINE_HIDDEN.savedValue());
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
        assertEquals("its pick sits between them (#771)", row.getOrder() + 2, follow.getOrder());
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
                + "under the name on reels and posts, and the Translate with AI offer off captions. The song and the place "
                + "stay.", row.getSummary().toString());
        assertEquals("Reels", row.getParent().getTitle().toString());
        assertSame(reels.getParent(), row.getParent());
        SwitchPreference posts = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_AI_LABELED_POSTS.key);
        assertNotNull(posts);
        assertEquals("Hide AI-labeled posts on Home", posts.getTitle().toString());
        assertEquals("Also leaves out posts with that label on Home and in Explore, and stories that carry it.",
                posts.getSummary().toString());
        assertEquals("the posts' switch sits right under the reels' one", reels.getOrder() + 1, posts.getOrder());
        assertFalse(posts.isChecked());
        assertFalse(Settings.HIDE_AI_LABELED_POSTS.get());
        assertFalse("Home reads it as each post comes, so no restart prompt", Settings.HIDE_AI_LABELED_POSTS.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_AI_LABELED_POSTS.key));
        assertEquals(posts.getOrder() + 1, row.getOrder());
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
