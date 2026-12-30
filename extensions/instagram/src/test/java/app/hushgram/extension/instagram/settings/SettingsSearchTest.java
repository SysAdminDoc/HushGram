/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Fragment;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ListAdapter;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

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
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.instagram.download.DownloadQuality;
import app.hushgram.extension.instagram.download.SaveControl;
import app.hushgram.extension.instagram.download.SavesForTests;
import app.hushgram.extension.instagram.media.ResumePlayback;
import app.hushgram.extension.instagram.media.ResumePlaybackForTests;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;

/** Search preserves installed controls, preference synchronization and the live Cancel action. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37}, qualifiers = "w320dp-h640dp-xhdpi")
@SuppressWarnings("deprecation")
public class SettingsSearchTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void host() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
        Settings.START_ON_FOLLOWING.resetToDefault();
        Settings.ONLY_FOLLOWING.resetToDefault();
        Settings.DOWNLOAD_QUALITY.resetToDefault();
        RuntimeEnvironment.setFontScale(1f);
    }

    @After public void close() throws Exception {
        if (controller != null) controller.close();
        SavesForTests.endAll();
        SavesForTests.resetCarouselOutcome();
        Utils.awaitBackgroundTasksForTests();
        RuntimeEnvironment.setFontScale(1f);
        PatchFamily.inBuildForTests = null;
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        Settings.LONG_PRESS_TO_ZOOM.resetToDefault();
        Settings.LONG_PRESS_ZOOM_STAYS_OPEN.resetToDefault();
        Settings.START_ON_FOLLOWING.resetToDefault();
        Settings.ONLY_FOLLOWING.resetToDefault();
        Settings.DOWNLOAD_QUALITY.resetToDefault();
    }

    private void open(PatchFamily... families) throws Exception {
        PatchFamily.inBuildForTests = EnumSet.noneOf(PatchFamily.class);
        for (PatchFamily family : families) PatchFamily.inBuildForTests.add(family);
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction()
                .add(android.R.id.content, page, "search-page").commitNow();
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        // The field folds away until the bar's search button opens it (the 2026-12-28 review).
        page.openSearch();
        ShadowLooper.idleMainLooper();
    }

    private Preference visible(String key) { return page.getPreferenceScreen().findPreference(key); }

    private List<Preference> rows(PreferenceGroup group) {
        List<Preference> result = new ArrayList<>();
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference row = group.getPreference(i);
            result.add(row);
            if (row instanceof PreferenceGroup) result.addAll(rows((PreferenceGroup) row));
        }
        return result;
    }

    private View render(Preference wanted) {
        ShadowLooper.idleMainLooper();
        ListAdapter adapter = page.getPreferenceScreen().getRootAdapter();
        for (int i = 0; i < adapter.getCount(); i++) {
            if (adapter.getItem(i) == wanted) return adapter.getView(i, null, new FrameLayout(controller.get()));
        }
        throw new AssertionError("Preference isn't in the visible adapter: " + wanted.getKey());
    }

    @Test public void clearActionStaysReachableByItsOriginalWordsThroughUndoAndExpiry() throws Exception {
        ResumePlaybackForTests.install();
        try {
            open(PatchFamily.RESUME_LONG_VIDEOS, PatchFamily.HIDE_ADS);
            String query = L10n.t("Clear remembered positions");
            page.searchSettings(query);
            Preference row = visible("hushgram_clear_resume_points");
            assertNotNull(row);
            Preference.OnPreferenceClickListener clear = row.getOnPreferenceClickListener();
            clear.onPreferenceClick(row);
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            assertSame(row, visible("hushgram_clear_resume_points"));
            assertEquals(L10n.t("Undo cleared positions"), row.getTitle());
            assertNull(visible(Settings.HIDE_ADS.key));
            long token = ResumePlayback.undoHistoryToken();
            clear.onPreferenceClick(row);
            Utils.awaitBackgroundTasksForTests();
            assertEquals(token, ResumePlayback.undoHistoryToken());
            page.searchSettings("");
            page.searchSettings(query);
            assertSame(row, visible("hushgram_clear_resume_points"));
            controller.pause().stop().start().resume();
            assertSame(row, visible("hushgram_clear_resume_points"));
            SystemClock.sleep(ResumePlayback.undoHistoryDeadline(token) - SystemClock.elapsedRealtime());
            ShadowLooper.idleMainLooper();
            assertSame(row, visible("hushgram_clear_resume_points"));
            assertEquals(L10n.t("Clear remembered positions"), row.getTitle());
        } finally { Utils.awaitBackgroundTasksForTests(); ResumePlaybackForTests.forget(); }
    }

    @Test @Config(qualifiers = "es-rES-w320dp-h640dp-xhdpi")
    public void reopeningAnAvailableUndoStillFindsItsLocalizedClearAction() throws Exception {
        ResumePlaybackForTests.install();
        try {
            open(PatchFamily.RESUME_LONG_VIDEOS, PatchFamily.HIDE_ADS);
            Preference row = visible("hushgram_clear_resume_points");
            row.getOnPreferenceClickListener().onPreferenceClick(row);
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            controller.close();
            controller = null;
            open(PatchFamily.RESUME_LONG_VIDEOS, PatchFamily.HIDE_ADS);
            page.searchSettings(L10n.t("Clear remembered positions").toUpperCase(Locale.ROOT));
            row = visible("hushgram_clear_resume_points");
            assertNotNull(row);
            assertEquals(L10n.t("Undo cleared positions"), row.getTitle());
            assertNull(visible(Settings.HIDE_ADS.key));
            row.getOnPreferenceClickListener().onPreferenceClick(row);
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            assertSame(row, visible("hushgram_clear_resume_points"));
            assertEquals(L10n.t("Clear remembered positions"), row.getTitle());
        } finally { Utils.awaitBackgroundTasksForTests(); ResumePlaybackForTests.forget(); }
    }

    @Test public void exportActionKeepsItsOriginalWordsDuringStatusTitleChanges() throws Exception {
        open(PatchFamily.HIDE_ADS);
        Preference row = visible("hushgram_export_configuration");
        String query = row.getTitle().toString();
        for (String status : new String[]{"Export running", "Export finished", "Export failed"}) {
            row.setTitle(status);
            page.searchSettings(query);
            assertSame(row, visible("hushgram_export_configuration"));
            assertNull(visible("hushgram_import_configuration"));
            assertNull(visible(Settings.HIDE_ADS.key));
            page.searchSettings("");
        }
    }

    @Test public void verifiedAliasesFindOnlyTheirInstalledControls() throws Exception {
        open(PatchFamily.SPOOF_LOCATION, PatchFamily.FOLLOWING_FEED, PatchFamily.REEL_DOWNLOAD);
        for (String query : new String[]{"home feed", "HOME FEED"}) {
            page.searchSettings(query);
            assertNotNull(visible(Settings.START_ON_FOLLOWING.key));
            assertNull(visible(Settings.SPOOF_LOCATION.key));
        }
        page.searchSettings("following");
        assertNotNull(visible(Settings.START_ON_FOLLOWING.key));
        assertNotNull(visible(Settings.ONLY_FOLLOWING.key));
        page.searchSettings("reels");
        assertNotNull(visible(Settings.DOWNLOAD_REELS.key));
        assertNull(visible(Settings.DOWNLOAD_STORIES.key));
        assertNull(page.findPreference(Settings.DOWNLOAD_STORIES.key));
        page.searchSettings("Hide ads");
        assertNull(visible(Settings.HIDE_ADS.key));
        assertNotNull(visible("hushgram_settings_search_empty"));
    }

    /** #642: the words people type find what the page calls something else, and only that. */
    @Test public void everydayWordsFindWhatTheSettingsCallSomethingElse() throws Exception {
        open(PatchFamily.REELS_TAB, PatchFamily.THREAD_SEEN, PatchFamily.ACCENT_COLOR, PatchFamily.SPOOF_LOCATION);
        for (String query : new String[]{"navigation bar", "nav bar", "Navig"}) {
            page.searchSettings(query);
            assertNotNull(query, visible(Settings.HIDE_HOME_TAB.key));
            assertNull(query, visible(Settings.SPOOF_LOCATION.key));
        }
        for (String query : new String[]{"dm", "DMs", "inbox"}) {
            page.searchSettings(query);
            assertNotNull(query, visible(Settings.READ_WITHOUT_SEEN_RECEIPT.key));
            assertNull(query, visible(Settings.ACCENT_COLOR.key));
        }
        page.searchSettings("accent colour");
        assertNotNull(visible(Settings.ACCENT_COLOR.key));
        assertNull(visible(Settings.HIDE_HOME_TAB.key));
        page.searchSettings("colours");
        assertNotNull(visible(Settings.ACCENT_COLOR.key));
        page.searchSettings("navigation xyzzy");
        assertNull(visible(Settings.HIDE_HOME_TAB.key));
        assertNotNull(visible("hushgram_settings_search_empty"));
    }

    /**
     * People asked for switches HushGram already ships, by the words they used (Reddit, #1046): each
     * word lands on the row that does it, and only rows that say it.
     */
    @Test public void theWordsPeopleAskedWithFindWhatShips() throws Exception {
        open(PatchFamily.HIDE_PLUS_UPSELL, PatchFamily.SETUP_POPUPS, PatchFamily.FULL_SCREEN_BARS, PatchFamily.REELS_TAB,
                PatchFamily.FEED_SUGGESTIONS, PatchFamily.REEL_DECLUTTER, PatchFamily.SPOOF_LOCATION);
        String[][] asked = {
                {"plus", Settings.HIDE_PLUS_UPSELL.key},
                {"Plus prompts", Settings.HIDE_PLUS_UPSELL.key},
                {"full screen", Settings.FULL_SCREEN_REELS.key},
                {"full screen reels", Settings.FULL_SCREEN_REELS.key},
                {"fullscreen", Settings.FULL_SCREEN_HOME.key},
                {"full-screen", Settings.FULL_SCREEN_REELS.key},
                {"tabs", Settings.TAB_ORDER.key},
                {"tab order", Settings.TAB_ORDER.key},
                {"suggested", Settings.HIDE_SUGGESTED_ACCOUNTS.key},
                {"suggested accounts", Settings.HIDE_SUGGESTED_ACCOUNTS.key},
                {"popup", Settings.SKIP_SETUP_POPUPS.key},
                {"pop-up", Settings.SKIP_SETUP_POPUPS.key},
                {"pop up", Settings.SKIP_SETUP_POPUPS.key},
                {"glasses", Settings.HIDE_REEL_CHIPS.key},
                {"ray-ban", Settings.HIDE_REEL_CHIPS.key},
        };
        for (String[] ask : asked) {
            page.searchSettings(ask[0]);
            assertNotNull(ask[0], visible(ask[1]));
            assertNull(ask[0], visible(Settings.SPOOF_LOCATION.key));
        }
    }

    /**
     * Seven threads asked for switches HushGram already ships, by their own words (#1066, #386, #732,
     * #880, #907, #908, #915): each lands on the switch the thread asked for.
     */
    @Test public void theWordsSevenThreadsAskedWithFindTheirSwitches() throws Exception {
        Settings.START_STORIES_WITH_SOUND.save(true);
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        try {
            open(PatchFamily.REEL_DECLUTTER, PatchFamily.CALL_RECORDER, PatchFamily.EXPLORE_GRID, PatchFamily.STORY_SOUND,
                    PatchFamily.PROFILE_SUGGESTIONS, PatchFamily.GLASS_TAB_BAR, PatchFamily.SPOOF_LOCATION);
            String[][] asked = {
                    {"add comment", Settings.HIDE_REEL_COMMENT_BAR_EVERYWHERE.key},
                    {"comment box", Settings.HIDE_REEL_COMMENT_BAR_EVERYWHERE.key},
                    {"comment input", Settings.HIDE_REEL_COMMENT_BAR_EVERYWHERE.key},
                    {"input bar", Settings.HIDE_REEL_COMMENT_BAR_EVERYWHERE.key},
                    {"call recording", Settings.CALL_RECORDER.key},
                    {"recordings", Settings.CALL_RECORDER.key},
                    {"call recorder", Settings.CALL_RECORDER.key},
                    {"long reels", Settings.HIDE_EXPLORE_TALL_REELS.key},
                    {"silent mode", Settings.START_STORIES_ON_SILENT.key},
                    {"vibrate mode", Settings.START_STORIES_ON_SILENT.key},
                    {"stories sound silent", Settings.START_STORIES_ON_SILENT.key},
                    {"red bubble", Settings.HIDE_HEART_BADGE.key},
                    {"red popup", Settings.HIDE_HEART_BADGE.key},
                    {"red notification", Settings.HIDE_HEART_BADGE.key},
                    {"number", Settings.HIDE_HEART_BADGE.key},
                    {"glass tab bar layout", Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.key},
            };
            for (String[] ask : asked) {
                page.searchSettings(ask[0]);
                assertNotNull(ask[0], visible(ask[1]));
                assertNull(ask[0], visible(Settings.SPOOF_LOCATION.key));
            }
        } finally {
            Settings.START_STORIES_WITH_SOUND.resetToDefault();
            Settings.GLASS_TAB_BAR.resetToDefault();
            Settings.GLASS_TAB_BAR_LIQUID.resetToDefault();
        }
    }

    /** #928: Put the sound button on the reel is found by the words for what the button does. */
    @Test public void muteFindsTheSoundButtonOnTheReel() throws Exception {
        open(PatchFamily.REEL_ABOVE_COMMENTS, PatchFamily.SPOOF_LOCATION);
        for (String query : new String[]{"mute", "audio", "volume"}) {
            page.searchSettings(query);
            assertNotNull(query, visible(Settings.SOUND_BUTTON_ON_REEL.key));
            assertNull(query, visible(Settings.SPOOF_LOCATION.key));
        }
    }

    /** #928: Move comments up to the reel is found by the gap it closes. */
    @Test public void aGapFindsTheCommentsUnderTheReel() throws Exception {
        open(PatchFamily.REEL_ABOVE_COMMENTS, PatchFamily.SPOOF_LOCATION);
        for (String query : new String[]{"gap", "horizontal", "landscape"}) {
            page.searchSettings(query);
            assertNotNull(query, visible(Settings.COMMENTS_UNDER_REEL.key));
            assertNull(query, visible(Settings.SPOOF_LOCATION.key));
        }
    }

    /** Discussion #1168: Open captions on the post and on the reel are found by "more" and by "inline". */
    @Test public void moreFindsTheInPlaceSwitch() throws Exception {
        open(PatchFamily.EXPAND_CAPTIONS, PatchFamily.SPOOF_LOCATION);
        for (String query : new String[]{"more", "inline"}) {
            page.searchSettings(query);
            assertNotNull(query, visible(Settings.FEED_CAPTION_IN_PLACE.key));
            assertNotNull(query, visible(Settings.REEL_CAPTION_IN_PLACE.key));
            assertNull(query, visible(Settings.SPOOF_LOCATION.key));
        }
    }

    /** #771: the line under names and its picks are found by what's on that line, the hashtag switches by tags. */
    @Test public void whatsUnderANameAndTagsFindTheirRows() throws Exception {
        open(PatchFamily.FEED_HEADER_LINE, PatchFamily.EXPAND_CAPTIONS, PatchFamily.SPOOF_LOCATION);
        for (String query : new String[]{"music", "suggested"}) {
            page.searchSettings(query);
            assertNotNull(query, visible(Settings.HIDE_FEED_HEADER_LINE.key));
            assertNotNull(query, visible(Settings.FEED_HEADER_LINE_HIDDEN.key));
            assertNotNull(query, visible(Settings.REEL_HEADER_LINE_HIDDEN.key));
            assertNull(query, visible(Settings.SPOOF_LOCATION.key));
            assertNull(query, visible(Settings.HIDE_FEED_HASHTAGS.key));
        }
        for (String query : new String[]{"hashtag", "tags"}) {
            page.searchSettings(query);
            assertNotNull(query, visible(Settings.HIDE_FEED_HASHTAGS.key));
            assertNotNull(query, visible(Settings.HIDE_REEL_HASHTAGS.key));
            assertNull(query, visible(Settings.SPOOF_LOCATION.key));
        }
    }

    /** #939: Keep the reel above other sheets is found by the sheets' other names. */
    @Test public void optionsFindsTheReelAboveOtherSheets() throws Exception {
        open(PatchFamily.REEL_ABOVE_COMMENTS, PatchFamily.SPOOF_LOCATION);
        for (String query : new String[]{"options", "three dots", "send", "share", "likes"}) {
            page.searchSettings(query);
            assertNotNull(query, visible(Settings.REEL_ABOVE_SHEETS.key));
            assertNull(query, visible(Settings.SPOOF_LOCATION.key));
        }
    }

    /** #680: the band Keep the comment bar's space leaves under a reel is found by what it looks like. */
    @Test public void aBlackBarUnderAReelFindsTheSwitchThatLeavesIt() throws Exception {
        Settings.HIDE_REEL_COMMENT_BAR_EVERYWHERE.save(true);
        try {
            open(PatchFamily.REEL_DECLUTTER);
            for (String query : new String[]{"black bar", "black band", "explore comment bar"}) {
                page.searchSettings(query);
                assertNotNull(query, visible(Settings.KEEP_REEL_COMMENT_BAR_SPACE.key));
            }
        } finally {
            Settings.HIDE_REEL_COMMENT_BAR_EVERYWHERE.resetToDefault();
        }
    }

    @Test @Config(qualifiers = "es-rES-w320dp-h640dp-xhdpi")
    public void localizedTitlesAndSummariesMatchWithoutCaseOrAccentRestrictions() throws Exception {
        open(PatchFamily.SPOOF_LOCATION, PatchFamily.FOLLOWING_FEED);
        Preference spoof = visible(Settings.SPOOF_LOCATION.key);
        assertNotEquals("Spoof location", spoof.getTitle().toString());
        page.searchSettings(spoof.getTitle().toString().toUpperCase(Locale.ROOT));
        assertSame(spoof, visible(Settings.SPOOF_LOCATION.key));
        assertNull(visible(Settings.START_ON_FOLLOWING.key));
        page.searchSettings(spoof.getSummary().toString().toUpperCase(Locale.ROOT));
        assertSame(spoof, visible(Settings.SPOOF_LOCATION.key));
        page.searchSettings("falsificar ubicacion");
        assertSame(spoof, visible(Settings.SPOOF_LOCATION.key));
    }

    /**
     * Each string is worked out once and the answer reused, since every row goes through it on each
     * keystroke: done afresh, typing a query held the main thread past an ANR on the emulator.
     */
    @Test public void searchTextDropsAccentsAndMarksAndWorksEachStringOutOnce() {
        String once = HushgramPreferenceFragment.searchText("Configuración DE Ubicación​");
        String folded = "configuracion de ubicacion";
        assertEquals(folded, once);
        assertSame(once, HushgramPreferenceFragment.searchText(new StringBuilder("Configuración DE Ubicación​")));
        assertEquals("", HushgramPreferenceFragment.searchText(null));
    }

    @Test @Config(qualifiers = "de-rDE-w320dp-h640dp-xhdpi")
    public void englishPatchNamesFindTheirLocalizedSwitchAndDownloadChildren() throws Exception {
        open(PatchFamily.REEL_DOWNLOAD, PatchFamily.STORY_AUTO_ADVANCE);
        page.searchSettings("DOWNLOAD ANY REEL");
        assertNotNull(visible(Settings.DOWNLOAD_REELS.key));
        assertNotNull(visible(Settings.DOWNLOAD_QUALITY.key));
        assertNotNull(visible(Settings.DOWNLOAD_COMPATIBLE.key));
        assertNotNull(visible(Settings.SAVE_FOLDER.key));
        assertNotNull(visible(Settings.FILENAME_TEMPLATE.key));
        assertNull(visible(Settings.BLOCK_STORY_AUTO_ADVANCE.key));
    }

    /** #1264: each chat folder's rows come up under the patch that saves that kind of chat media. */
    @Test @Config(qualifiers = "de-rDE-w320dp-h640dp-xhdpi")
    public void chatSavePatchNamesFindTheirFolderRows() throws Exception {
        open(PatchFamily.REEL_DOWNLOAD, PatchFamily.DM_MEDIA, PatchFamily.VOICE_MESSAGE);
        page.searchSettings("SAVE CHAT PHOTOS AND VIDEOS");
        assertNotNull(visible(Settings.CHAT_PHOTO_SAVE_TREE.key));
        assertNotNull(visible(HushgramPreferenceFragment.CHAT_PHOTOS_BACK));
        assertNotNull(visible(Settings.CHAT_VIDEO_SAVE_TREE.key));
        assertNotNull(visible(HushgramPreferenceFragment.CHAT_VIDEOS_BACK));
        assertNull(visible(Settings.CHAT_VOICE_SAVE_TREE.key));
        page.searchSettings("DOWNLOAD VOICE MESSAGES");
        assertNotNull(visible(Settings.CHAT_VOICE_SAVE_TREE.key));
        assertNotNull(visible(HushgramPreferenceFragment.CHAT_VOICE_BACK));
        assertNull(visible(Settings.CHAT_PHOTO_SAVE_TREE.key));
    }

    @Test @Config(qualifiers = "tr-rTR-w320dp-h640dp-xhdpi")
    public void turkishCaseVariantsAlsoKeepEnglishPatchNameLookup() throws Exception {
        open(PatchFamily.FOLLOWING_FEED, PatchFamily.SPOOF_LOCATION);
        Preference following = visible(Settings.START_ON_FOLLOWING.key);
        page.searchSettings(following.getTitle().toString().toUpperCase(Locale.ROOT));
        assertSame(following, visible(Settings.START_ON_FOLLOWING.key));
        page.searchSettings("TAKLIT");
        assertNotNull(visible(Settings.SPOOF_LOCATION.key));
        page.searchSettings("SPOOF LOCATION");
        assertNotNull(visible(Settings.SPOOF_LOCATION.key));
    }

    /**
     * "Start tab" listed most of the Tab bar page before Start tab itself, because each summary
     * there says "Restart Instagram" (S25, 2026-10-13). A row named for the search comes first in
     * its section, a section with such a row comes before the others, and clearing puts it all back.
     */
    @Test public void rowsNamedForTheSearchComeBeforeTheRowsThatOnlyMentionIt() throws Exception {
        open(PatchFamily.FOLLOWING_FEED, PatchFamily.HIDE_ADS, PatchFamily.GLASS_TAB_BAR, PatchFamily.REELS_TAB,
                PatchFamily.REEL_DOWNLOAD);
        ShadowLooper.idleMainLooper();
        List<Preference> before = rows(page.getPreferenceScreen());
        page.searchSettings("start tab");
        ShadowLooper.idleMainLooper();
        ListAdapter shown = page.getPreferenceScreen().getRootAdapter();
        Preference startTab = visible(Settings.START_TAB.key);
        assertNotNull(startTab);
        int named = 0, mentioned = 0;
        boolean sectionNamed = false, laterSection = false, laterRow = false;
        for (int i = 0; i < shown.getCount(); i++) {
            Preference item = (Preference) shown.getItem(i);
            if (item instanceof PreferenceCategory) {
                PreferenceCategory section = (PreferenceCategory) item;
                sectionNamed = holds(section.getTitle());
                for (Preference row : rows(section)) sectionNamed |= holds(row.getTitle());
                assertFalse("the section " + section.getTitle() + " has a row named for the search and comes "
                        + "after one that only mentions it", sectionNamed && laterSection);
                laterSection |= !sectionNamed;
                laterRow = false;
            } else if (item.getParent() instanceof PreferenceCategory) {
                boolean inTitle = holds(item.getTitle());
                assertFalse(item.getTitle() + " is named for the search and comes after a row that only "
                        + "mentions it", inTitle && laterRow);
                laterRow |= !inTitle;
                if (inTitle) named++;
                else mentioned++;
            }
        }
        assertTrue("no row is named for the search, so nothing was ranked", named > 0);
        assertTrue("no row only mentions the search, so nothing was ranked", mentioned > 0);
        PreferenceGroup home = startTab.getParent();
        ShadowLooper.idleMainLooper();
        assertSame("Start tab leads its section", startTab, home.getPreference(0));

        page.searchSettings("");
        ShadowLooper.idleMainLooper();
        page.getPreferenceScreen().getRootAdapter().getCount();
        assertEquals(before, rows(page.getPreferenceScreen()));
    }

    private static boolean holds(CharSequence title) {
        String text = HushgramPreferenceFragment.searchText(title);
        return text.contains("start") && text.contains("tab");
    }

    @Test public void clearingRestoresTheOriginalObjectsOrderAndChoices() throws Exception {
        open(PatchFamily.FOLLOWING_FEED, PatchFamily.REEL_DOWNLOAD, PatchFamily.SPOOF_LOCATION);
        Settings.DOWNLOAD_QUALITY.save(DownloadQuality.SMALLEST);
        ShadowLooper.idleMainLooper();
        List<Preference> before = rows(page.getPreferenceScreen());
        ListPreference quality = (ListPreference) visible(Settings.DOWNLOAD_QUALITY.key);
        for (int i = 0; i < 4; i++) {
            page.searchSettings("spoof");
            assertNull(visible(Settings.DOWNLOAD_QUALITY.key));
            page.searchSettings("");
            assertEquals(before, rows(page.getPreferenceScreen()));
            assertSame(quality, visible(Settings.DOWNLOAD_QUALITY.key));
            assertEquals("SMALLEST", quality.getValue());
        }
        assertEquals(DownloadQuality.SMALLEST, Settings.DOWNLOAD_QUALITY.savedValue());
    }

    @Test public void hiddenRowsStillSynchronizeStoredChangesAndParentAvailability() throws Exception {
        Settings.LONG_PRESS_TO_ZOOM.save(true);
        open(PatchFamily.LONG_PRESS_ZOOM, PatchFamily.SPOOF_LOCATION);
        Settings.LONG_PRESS_ZOOM_STAYS_OPEN.save(true);
        ShadowLooper.idleMainLooper();
        SwitchPreference parent = (SwitchPreference) visible(Settings.LONG_PRESS_TO_ZOOM.key);
        SwitchPreference child = (SwitchPreference) visible(Settings.LONG_PRESS_ZOOM_STAYS_OPEN.key);
        page.searchSettings("spoof");
        Settings.LONG_PRESS_TO_ZOOM.save(false);
        ShadowLooper.idleMainLooper();
        assertSame(parent, page.findPreference(new StringBuilder(Settings.LONG_PRESS_TO_ZOOM.key)));
        assertNull(visible(Settings.LONG_PRESS_TO_ZOOM.key));
        page.searchSettings("");
        assertSame(parent, visible(Settings.LONG_PRESS_TO_ZOOM.key));
        assertFalse(parent.isChecked());
        assertSame(child, visible(Settings.LONG_PRESS_ZOOM_STAYS_OPEN.key));
        assertFalse(child.isEnabled());
        assertTrue(child.isChecked());
        assertTrue(Settings.LONG_PRESS_ZOOM_STAYS_OPEN.savedValue());
    }

    @Test public void noMatchIsLocalizedWhilePauseAndRecoveryStayReachable() throws Exception {
        open(PatchFamily.SPOOF_LOCATION);
        page.searchSettings("zzzz-no-match");
        assertNotNull(visible(BaseSettings.PAUSED.key));
        assertNotNull(visible(BaseSettings.DEBUG.key));
        assertTrue(rows(page.getPreferenceScreen()).stream()
                .anyMatch(row -> L10n.t("Export diagnostic report").equals(row.getTitle())));
        assertEquals(L10n.t("No matching settings"), visible("hushgram_settings_search_empty").getTitle());
        Preference empty = visible("hushgram_settings_search_empty");
        assertTrue(empty.getSummary().toString().contains("patches included in this install"));
        assertEquals("a new empty result is announced without repeating every keystroke",
                View.ACCESSIBILITY_LIVE_REGION_POLITE, render(empty).getAccessibilityLiveRegion());
        page.searchSettings("null");
        assertNotNull(visible("hushgram_settings_search_empty"));
        page.searchSettings(" \t ");
        assertNull(visible("hushgram_settings_search_empty"));
        assertNotNull(visible(Settings.SPOOF_LOCATION.key));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void typingAndClearUseTheInlineAccessibleControls() throws Exception {
        open(PatchFamily.SPOOF_LOCATION, PatchFamily.FOLLOWING_FEED);
        controller.visible();
        View root = page.getView();
        float density = root.getResources().getDisplayMetrics().density;
        root.measure(View.MeasureSpec.makeMeasureSpec(Math.round(320 * density), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(Math.round(640 * density), View.MeasureSpec.EXACTLY));
        root.layout(0, 0, root.getMeasuredWidth(), root.getMeasuredHeight());
        EditText input = root.findViewWithTag("hushgram-settings-search");
        assertNotNull(input);
        View row = (View) input.getParent();
        assertTrue("typing must use the current, attached native row", row.isAttachedToWindow());
        assertEquals(L10n.t("Search settings"), input.getContentDescription());
        input.setText("spoof");
        assertNotNull(visible(Settings.SPOOF_LOCATION.key));
        assertNull(visible(Settings.START_ON_FOLLOWING.key));
        Button clear = (Button) ((android.view.ViewGroup) row).getChildAt(1);
        assertEquals(L10n.t("Clear search"), clear.getContentDescription());
        int touch = Math.round(48 * row.getResources().getDisplayMetrics().density);
        assertTrue(clear.getMinimumWidth() >= touch);
        assertTrue(clear.getMinimumHeight() >= touch);
        assertTrue(clear.performClick());
        assertEquals("", input.getText().toString());
        assertFalse(clear.isEnabled());
        assertNotNull(visible(Settings.START_ON_FOLLOWING.key));
    }

    @Test public void frameworkStateDoesNotRetainTheSearchQuery() throws Exception {
        open(PatchFamily.SPOOF_LOCATION, PatchFamily.FOLLOWING_FEED);
        page.searchSettings("spoof");
        android.os.Bundle state = new android.os.Bundle();
        page.onSaveInstanceState(state);
        assertFalse(state.containsKey("hushgram_settings_query"));
        Fragment.SavedState saved = controller.get().getFragmentManager().saveFragmentInstanceState(page);
        controller.get().getFragmentManager().beginTransaction().remove(page).commitNow();
        page = new HushgramPreferenceFragment();
        page.setInitialSavedState(saved);
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        assertNotNull(visible(Settings.SPOOF_LOCATION.key));
        assertNotNull(visible(Settings.START_ON_FOLLOWING.key));
        EditText input = render(visible("hushgram_settings_search")).findViewWithTag("hushgram-settings-search");
        assertEquals("", input.getText().toString());
        assertFalse("Android must not serialize the typing field", input.isSaveEnabled());
    }

    @Test @Config(qualifiers = "ar-rEG-ldrtl-w320dp-h640dp-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theLiveInlineControlsFitAndMirrorAtTwiceTheTextSize() throws Exception {
        RuntimeEnvironment.getApplication().getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        RuntimeEnvironment.setFontScale(2f);
        open(PatchFamily.SPOOF_LOCATION, PatchFamily.FOLLOWING_FEED);
        View root = page.getView();
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        float density = root.getResources().getDisplayMetrics().density;
        int width = Math.round(320 * density);
        int height = Math.round(640 * density);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        EditText input = root.findViewWithTag("hushgram-settings-search");
        assertNotNull(input);
        new android.app.Instrumentation().setInTouchMode(true);
        assertTrue(input.requestFocus());
        ShadowLooper.idleMainLooper();
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        assertTrue("typing focus was lost before filtering: " + root.findFocus(), input.hasFocus());
        input.setText("spoof");
        ShadowLooper.idleMainLooper();
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        assertSame("filtering replaced the focused input", input,
                root.findViewWithTag("hushgram-settings-search"));
        assertTrue("filtering lost typing focus", input.hasFocus());
        Button clear = (Button) ((android.view.ViewGroup) input.getParent()).getChildAt(1);
        assertTrue(input.getWidth() >= Math.round(120 * density));
        assertTrue(clear.getWidth() >= Math.round(48 * density));
        assertTrue(clear.getHeight() >= Math.round(48 * density));
        assertTrue(clear.getLeft() < input.getLeft());
        assertNotNull(visible(Settings.SPOOF_LOCATION.key));
        assertNull(visible(Settings.START_ON_FOLLOWING.key));
        capture(root, "filtered");
        assertTrue(clear.performClick());
        ShadowLooper.idleMainLooper();
        assertNotNull(visible(Settings.START_ON_FOLLOWING.key));
        assertEquals("", input.getText().toString());
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        capture(root, "cleared");
        input.setText("zzzz-no-match");
        ShadowLooper.idleMainLooper();
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        assertNotNull(visible("hushgram_settings_search_empty"));
        assertNotNull(visible(BaseSettings.PAUSED.key));
        capture(root, "empty");
    }

    /**
     * Legacy ListView took the focus itself while it laid out the filtered rows, then gave it back.
     * Each hop restarted the keyboard's input, and keys typed meanwhile were lost or typed twice
     * ("Fo" or "FFont" for "Font", 453 emulator, 2026-10-29).
     */
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void typingDeletingAndReplacingNeverMoveTheFocusOffTheField() throws Exception {
        boolean saved = Settings.CATEGORY_PAGES.savedValue();
        try {
            typeWithoutFocusMoves();
        } finally {
            Settings.CATEGORY_PAGES.save(saved);
        }
    }

    private void typeWithoutFocusMoves() throws Exception {
        for (boolean pages : new boolean[]{false, true}) {
            for (boolean touch : new boolean[]{true, false}) {
                Settings.CATEGORY_PAGES.save(pages);
                if (controller != null) controller.close();
                open(PatchFamily.SPOOF_LOCATION, PatchFamily.FOLLOWING_FEED);
                String mode = (pages ? "category pages" : "one list") + (touch ? ", touch" : ", keys");
                View root = page.getView();
                float density = root.getResources().getDisplayMetrics().density;
                int width = Math.round(320 * density);
                int height = Math.round(640 * density);
                // The window would take the change at a later relayout, so it switches now. Entering
                // touch mode lays the list out directly (AbsListView.onTouchModeChanged), which on a
                // phone takes a tap, not typing.
                new android.app.Instrumentation().setInTouchMode(touch);
                org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                        org.robolectric.util.ReflectionHelpers.callInstanceMethod(root, "getViewRootImpl"),
                        "ensureTouchMode", org.robolectric.util.ReflectionHelpers.ClassParameter.from(boolean.class, touch));
                assertEquals(mode, touch, root.isInTouchMode());
                root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                root.layout(0, 0, width, height);
                EditText input = root.findViewWithTag("hushgram-settings-search");
                assertNotNull(mode, input);
                assertTrue(mode, input.requestFocus());
                ShadowLooper.idleMainLooper();
                List<String> moves = new ArrayList<>();
                android.view.ViewTreeObserver.OnGlobalFocusChangeListener watch = (from, to) ->
                        moves.add((from == null ? "nothing" : from.getClass().getSimpleName()) + " -> "
                                + (to == null ? "nothing" : to.getClass().getSimpleName()));
                root.getViewTreeObserver().addOnGlobalFocusChangeListener(watch);
                for (String typed : new String[]{"s", "sp", "spo", "spoof", "spo", "", "loc", "spoof"}) {
                    input.setText(typed);
                    input.setSelection(typed.length());
                    ShadowLooper.idleMainLooper();
                    root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                    root.layout(0, 0, width, height);
                    ShadowLooper.idleMainLooper();
                    assertSame(mode + ": filtering replaced the field at \"" + typed + "\"", input,
                            root.findViewWithTag("hushgram-settings-search"));
                    assertTrue(mode + ": the field lost the focus at \"" + typed + "\"", input.isFocused());
                    assertEquals(mode, typed, input.getText().toString());
                    assertEquals(mode + ": the caret moved at \"" + typed + "\"", typed.length(), input.getSelectionEnd());
                }
                root.getViewTreeObserver().removeOnGlobalFocusChangeListener(watch);
                assertEquals(mode + ": the focus moved while typing", "[]", moves.toString());
                assertNotNull(mode, visible(Settings.SPOOF_LOCATION.key));
                assertNull(mode, visible(Settings.START_ON_FOLLOWING.key));
            }
        }
    }

    private void capture(View root, String state) throws Exception {
        Bitmap pixels = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(pixels));
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        assertTrue(pixels.compress(Bitmap.CompressFormat.PNG, 100, png));
        assertTrue("the framework rendering produced an empty image", png.size() > 1000);
        String folder = System.getenv("HUSHGRAM_UI_DIR");
        if (folder != null) {
            File directory = new File(folder);
            assertTrue(directory.mkdirs() || directory.isDirectory());
            try (FileOutputStream out = new FileOutputStream(new File(directory,
                    "search-api" + android.os.Build.VERSION.SDK_INT + "-" + state + ".png"))) {
                png.writeTo(out);
            }
        }
    }

    @Test public void aCarouselKeepsItsCancelIdentityAcrossFilteredPageChanges() throws Exception {
        open(PatchFamily.VIDEO_DOWNLOAD);
        page.searchSettings("zzzz-no-match");
        int id = SavesForTests.beginCarousel(RuntimeEnvironment.getApplication(), 3);
        try {
            ShadowLooper.idleMainLooper();
            Preference running = visible("running_save_" + id);
            assertEquals("Saving a carousel", running.getTitle());
            assertTrue(running.getSummary().toString().contains("Page 1 of 3"));
            View row = render(running);
            Button cancel = (Button) ((android.view.ViewGroup) row.findViewById(android.R.id.widget_frame)).getChildAt(0);
            assertEquals("Cancel saving this carousel", cancel.getContentDescription());
            SavesForTests.page(id, 2, true);
            SavesForTests.joining(id);
            ShadowLooper.idleMainLooper();
            assertSame(running, visible("running_save_" + id));
            assertTrue(running.getSummary().toString().contains("Page 2 of 3"));
            assertSame(cancel, ((android.view.ViewGroup) row.findViewById(android.R.id.widget_frame)).getChildAt(0));
            assertTrue(cancel.performClick());
            assertTrue(SavesForTests.cancelled(id));
        } finally {
            SavesForTests.end(id);
        }
    }

    @Test public void aCompleteCarouselOutcomeSurvivesFilteringAndReopeningSettings() throws Exception {
        open(PatchFamily.VIDEO_DOWNLOAD);
        page.searchSettings("zzzz-no-match");
        int id = SavesForTests.beginCarousel(RuntimeEnvironment.getApplication(), 3);
        SavesForTests.finishCarousel(id, 1, 1, 1, 0, false);
        ShadowLooper.idleMainLooper();
        Preference result = visible("hushgram_last_carousel_save");
        assertNotNull(result);
        assertEquals("Last carousel save", result.getTitle());
        assertEquals("Saved 1. Failed 1. Skipped 1.", result.getSummary());
        page.searchSettings("");
        assertSame(result, visible("hushgram_last_carousel_save"));
        controller.get().getFragmentManager().beginTransaction().remove(page).commitNow();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        assertEquals("Saved 1. Failed 1. Skipped 1.", visible("hushgram_last_carousel_save").getSummary());
        int next = SavesForTests.beginCarousel(RuntimeEnvironment.getApplication(), 2);
        try {
            ShadowLooper.idleMainLooper();
            assertNull(visible("hushgram_last_carousel_save"));
        } finally {
            SavesForTests.end(next);
        }
    }

    @Test @Config(qualifiers = "ar-rEG-ldrtl-w320dp-h640dp-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void aCancelledCarouselShowsEveryCountAndQualityWarningAtLargeText() throws Exception {
        RuntimeEnvironment.setFontScale(2f);
        RuntimeEnvironment.getApplication().getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        open(PatchFamily.VIDEO_DOWNLOAD);
        int id = SavesForTests.beginCarousel(RuntimeEnvironment.getApplication(), 32);
        SavesForTests.finishCarousel(id, 3, 2, 27, 2, true);
        ShadowLooper.idleMainLooper();
        Preference result = visible("hushgram_last_carousel_save");
        assertNotNull(result);
        assertEquals(SaveControl.batchOutcome(), result.getSummary());
        View row = render(result);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int width = Math.round(320 * row.getResources().getDisplayMetrics().density);
        row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, width, row.getMeasuredHeight());
        assertEquals(View.LAYOUT_DIRECTION_RTL, row.getLayoutDirection());
        android.widget.TextView summary = row.findViewById(android.R.id.summary);
        assertEquals(result.getSummary(), summary.getText());
        assertTrue(summary.getLineCount() > 2);
        capture(row, "carousel-result");
        int room = summary.getWidth() - summary.getTotalPaddingLeft() - summary.getTotalPaddingRight();
        for (int line = 0; line < summary.getLineCount(); line++) {
            assertEquals(0, summary.getLayout().getEllipsisCount(line));
            // Android 9 Layout.getLineWidth includes the trailing space consumed by wrapping.
            // getLineMax measures visible text, so invisible whitespace isn't mistaken for clipping.
            assertTrue("line " + line + " visible width " + summary.getLayout().getLineMax(line) + " in " + room,
                    summary.getLayout().getLineMax(line) <= room + 0.5f);
        }
        assertEquals(summary.getText().length(), summary.getLayout().getLineEnd(summary.getLineCount() - 1));
        assertTrue("the full outcome is clipped", summary.getLayout().getHeight() <= summary.getHeight());
    }

    @Test public void aSaveStartedDuringFilteringKeepsOneWorkingCancelRow() throws Exception {
        open(PatchFamily.REEL_DOWNLOAD);
        page.searchSettings("zzzz-no-match");
        int id = SavesForTests.begin(RuntimeEnvironment.getApplication(), true);
        try {
            ShadowLooper.idleMainLooper();
            Preference running = visible("running_save_" + id);
            assertNotNull(running);
            for (int i = 0; i < 4; i++) {
                page.searchSettings("zzzz-no-match-" + i);
                assertSame(running, visible("running_save_" + id));
                assertEquals(1, rows(page.getPreferenceScreen()).stream()
                        .filter(row -> ("running_save_" + id).equals(row.getKey())).count());
            }
            View row = render(running);
            android.view.ViewGroup buttons = row.findViewById(android.R.id.widget_frame);
            assertTrue(((Button) buttons.getChildAt(0)).performClick());
            assertTrue(SavesForTests.cancelled(id));
        } finally {
            SavesForTests.end(id);
            ShadowLooper.idleMainLooper();
        }
        assertTrue(SaveControl.running().isEmpty());
        assertTrue(rows(page.getPreferenceScreen()).stream()
                .noneMatch(row -> row.getKey() != null && row.getKey().startsWith("running_save_")));
    }
}
