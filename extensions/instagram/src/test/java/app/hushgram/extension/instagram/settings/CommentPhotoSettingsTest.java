/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.ListPreference;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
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
import app.hushgram.extension.instagram.comment.FavoriteGifPlace;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class CommentPhotoSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.SAVE_COMMENT_PHOTOS.resetToDefault();
        Settings.COPY_COMMENTS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        PatchFamily.commentGifReplyForTests = null;
        PatchFamily.commentGifNameForTests = null;
        PatchFamily.commentGifPickForTests = null;
        PatchFamily.commentGifFavoritesForTests = null;
        PatchFamily.commentGifInstagramForTests = null;
        Settings.FAVORITE_COMMENT_GIFS.resetToDefault();
        Settings.FAVORITE_GIFS_PLACE.resetToDefault();
        Settings.SAVE_COMMENT_PHOTOS.resetToDefault();
        Settings.REPLY_WITH_COMMENT_GIFS.resetToDefault();
        Settings.SHOW_COMMENT_GIF_NAMES.resetToDefault();
        Settings.SEND_SAVED_GIFS.resetToDefault();
        Settings.COPY_COMMENTS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(EnumSet<PatchFamily> installed) throws Exception {
        PatchFamily.inBuildForTests = installed;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    @Test public void missingPatchHasNoCommentPhotoSwitch() throws Exception {
        open(EnumSet.noneOf(PatchFamily.class));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SAVE_COMMENT_PHOTOS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.COPY_COMMENTS.key));
        assertFalse(Settings.SAVE_COMMENT_PHOTOS.get());
    }
    @Test public void commentPhotoSwitchStartsOffPersistsAndHonorsPause() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_PHOTO));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SAVE_COMMENT_PHOTOS.key);
        assertNotNull(row);
        assertEquals("Save comment photo", row.getTitle().toString());
        assertEquals("Comments", row.getParent().getTitle().toString());
        assertFalse(row.isChecked());
        assertNull(page.getPreferenceScreen().findPreference(Settings.COPY_COMMENTS.key));
        assertEquals(Settings.SAVE_COMMENT_PHOTOS, PatchFamily.COMMENT_PHOTO.switches.get(0));
        Settings.SAVE_COMMENT_PHOTOS.save(true);
        assertTrue(Settings.SAVE_COMMENT_PHOTOS.savedValue());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.SAVE_COMMENT_PHOTOS.get());
        assertTrue(Settings.SAVE_COMMENT_PHOTOS.savedValue());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertTrue(Settings.SAVE_COMMENT_PHOTOS.get());
        assertEquals(37, RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion);
    }
    @Test public void bothCommentSwitchesShareOneCategoryAndStayIndependent() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_COPY, PatchFamily.COMMENT_PHOTO));
        SwitchPreference copy = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.COPY_COMMENTS.key);
        SwitchPreference photo = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SAVE_COMMENT_PHOTOS.key);
        assertNotNull(copy);
        assertNotNull(photo);
        assertSame(copy.getParent(), photo.getParent());
        assertEquals("Comments", copy.getParent().getTitle().toString());
        assertFalse(copy.isChecked());
        assertFalse(photo.isChecked());
        Settings.COPY_COMMENTS.save(true);
        assertFalse(Settings.SAVE_COMMENT_PHOTOS.get());
        Settings.SAVE_COMMENT_PHOTOS.save(true);
        Settings.COPY_COMMENTS.save(false);
        assertTrue(Settings.SAVE_COMMENT_PHOTOS.get());
    }
    /** #402: the GIF reply sits right under Save comment photo, off to start, with a switch of its own. */
    @Test public void theGifReplySwitchSitsUnderSaveAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_PHOTO));
        SwitchPreference photo = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SAVE_COMMENT_PHOTOS.key);
        SwitchPreference reply = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.REPLY_WITH_COMMENT_GIFS.key);
        assertNotNull(reply);
        assertEquals("Reply with a comment's GIF", reply.getTitle().toString());
        assertSame(photo.getParent(), reply.getParent());
        assertFalse(reply.isChecked());
        assertFalse(Settings.REPLY_WITH_COMMENT_GIFS.get());
        assertEquals(Settings.REPLY_WITH_COMMENT_GIFS, PatchFamily.COMMENT_PHOTO.switches.get(1));
        Settings.REPLY_WITH_COMMENT_GIFS.save(true);
        assertFalse("Save stays its own switch", Settings.SAVE_COMMENT_PHOTOS.get());
    }
    /** A build whose GIF reply didn't go in keeps Save and doesn't offer a switch that does nothing. */
    @Test public void aBuildWithoutTheGifReplyKeepsSaveWithoutTheSecondSwitch() throws Exception {
        PatchFamily.commentGifReplyForTests = false;
        open(EnumSet.of(PatchFamily.COMMENT_PHOTO));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.SAVE_COMMENT_PHOTOS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.REPLY_WITH_COMMENT_GIFS.key));
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.COMMENT_PHOTO), false);
        assertTrue(report.toString(), report.contains("  Reply with a comment's GIF: not in this build "
                + "(the comment screen's Reply or GIF send didn't match)"));
    }
    /** #502: the name's switch sits with the other GIF switches, off to start, and needs both families. */
    @Test public void theGifNameSwitchNeedsBothFamiliesAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_COPY, PatchFamily.COMMENT_PHOTO));
        SwitchPreference photo = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SAVE_COMMENT_PHOTOS.key);
        SwitchPreference name = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SHOW_COMMENT_GIF_NAMES.key);
        assertNotNull(name);
        assertEquals("Show a comment GIF's name", name.getTitle().toString());
        assertSame(photo.getParent(), name.getParent());
        assertFalse(name.isChecked());
        assertFalse(Settings.SHOW_COMMENT_GIF_NAMES.get());
        assertTrue(PatchFamily.COMMENT_PHOTO.switches.contains(Settings.SHOW_COMMENT_GIF_NAMES));
        Settings.SHOW_COMMENT_GIF_NAMES.save(true);
        assertFalse("Save stays its own switch", Settings.SAVE_COMMENT_PHOTOS.get());
    }
    /** A build whose name getter didn't match keeps Save and the report says what's missing. */
    @Test public void aBuildWithoutTheGifNameKeepsSaveWithoutItsSwitch() throws Exception {
        PatchFamily.commentGifNameForTests = false;
        open(EnumSet.of(PatchFamily.COMMENT_COPY, PatchFamily.COMMENT_PHOTO));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.SAVE_COMMENT_PHOTOS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SHOW_COMMENT_GIF_NAMES.key));
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.COMMENT_PHOTO), false);
        assertTrue(report.toString(), report.contains("  Show a comment GIF's name: not in this build "
                + "(the GIF's title or Copy username's row didn't match)"));
    }
    /** #402: sending a saved GIF as a GIF is Save's fourth switch, off to start, beside the GIF reply. */
    @Test public void theSavedGifSwitchSitsWithSaveAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_PHOTO));
        SwitchPreference photo = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SAVE_COMMENT_PHOTOS.key);
        SwitchPreference saved = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SEND_SAVED_GIFS.key);
        assertNotNull(saved);
        assertEquals("Send saved GIFs as GIFs", saved.getTitle().toString());
        assertSame(photo.getParent(), saved.getParent());
        assertFalse(saved.isChecked());
        assertFalse(Settings.SEND_SAVED_GIFS.get());
        assertTrue(PatchFamily.COMMENT_PHOTO.switches.contains(Settings.SEND_SAVED_GIFS));
        Settings.SEND_SAVED_GIFS.save(true);
        assertFalse("Save stays its own switch", Settings.SAVE_COMMENT_PHOTOS.get());
        assertFalse("the GIF reply stays its own switch", Settings.REPLY_WITH_COMMENT_GIFS.get());
    }
    /** A build whose gallery pick didn't match keeps Save and the report says what's missing. */
    @Test public void aBuildWithoutTheGalleryPickKeepsSaveWithoutItsSwitch() throws Exception {
        PatchFamily.commentGifPickForTests = false;
        open(EnumSet.of(PatchFamily.COMMENT_PHOTO));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.SAVE_COMMENT_PHOTOS.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.REPLY_WITH_COMMENT_GIFS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SEND_SAVED_GIFS.key));
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.COMMENT_PHOTO), false);
        assertTrue(report.toString(), report.contains("  Send saved GIFs as GIFs: not in this build "
                + "(the GIF send or the comment box's gallery pick didn't match)"));
    }
    /** Save comment photo without Copy comment has no row to put the name in, so it offers no switch. */
    @Test public void withoutCopyCommentTheGifNameIsNotOffered() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_PHOTO));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.SAVE_COMMENT_PHOTOS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SHOW_COMMENT_GIF_NAMES.key));
    }
    /** #931: favorite comment GIFs is Save's last switch, off to start, with its own key. */
    @Test public void theFavoritesSwitchSitsLastWithSaveAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_COPY, PatchFamily.COMMENT_PHOTO));
        SwitchPreference photo = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SAVE_COMMENT_PHOTOS.key);
        SwitchPreference favorites = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.FAVORITE_COMMENT_GIFS.key);
        assertNotNull(favorites);
        assertEquals("Favorite comment GIFs", favorites.getTitle().toString());
        assertEquals("A comment GIF's menu can add it to your favorites, and any comment's menu gets Reply with a favorite GIF.",
                favorites.getSummary().toString());
        assertSame(photo.getParent(), favorites.getParent());
        PreferenceGroup comments = favorites.getParent();
        int at = -1;
        for (int i = 0; i < comments.getPreferenceCount(); i++) if (comments.getPreference(i) == favorites) at = i;
        assertEquals("right after Send saved GIFs as GIFs", Settings.SEND_SAVED_GIFS.key, comments.getPreference(at - 1).getKey());
        assertFalse(favorites.isChecked());
        assertFalse(Settings.FAVORITE_COMMENT_GIFS.get());
        assertEquals("hushgram_favorite_comment_gifs", Settings.FAVORITE_COMMENT_GIFS.key);
        assertTrue(PatchFamily.COMMENT_PHOTO.switches.contains(Settings.FAVORITE_COMMENT_GIFS));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FAVORITE_COMMENT_GIFS.key));
        Settings.FAVORITE_COMMENT_GIFS.save(true);
        assertFalse("the GIF reply stays its own switch", Settings.REPLY_WITH_COMMENT_GIFS.get());
    }
    /** Without Copy comment, whose row the favorites borrow, or the GIF send, the switch isn't offered and the report says so. */
    @Test public void aBuildWithoutTheirRowsOrSendKeepsSaveWithoutTheFavorites() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_PHOTO));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.SAVE_COMMENT_PHOTOS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.FAVORITE_COMMENT_GIFS.key));
        controller.close();
        controller = null;
        PatchFamily.commentGifFavoritesForTests = false;
        open(EnumSet.of(PatchFamily.COMMENT_COPY, PatchFamily.COMMENT_PHOTO));
        assertNull(page.getPreferenceScreen().findPreference(Settings.FAVORITE_COMMENT_GIFS.key));
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.COMMENT_PHOTO), false);
        assertTrue(report.toString(), report.contains("  Favorite comment GIFs: not in this build "
                + "(the comment screen's Reply or GIF send, or Copy username's row, didn't match)"));
    }
    /**
     * #1136: Where favorite GIFs go sits right under Favorite comment GIFs, a choice and not another
     * switch, on HushGram's list to start, kept in a backup, and marked as one Meta can see. It needs
     * Favorite comment GIFs on.
     */
    @Test public void whereFavoriteGifsGoSitsUnderTheFavoritesAndStartsOnHushGramsList() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_COPY, PatchFamily.COMMENT_PHOTO));
        SwitchPreference favorites = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.FAVORITE_COMMENT_GIFS.key);
        ListPreference row = (ListPreference) page.getPreferenceScreen().findPreference(Settings.FAVORITE_GIFS_PLACE.key);
        assertNotNull(row);
        PreferenceGroup comments = favorites.getParent();
        int at = -1;
        for (int i = 0; i < comments.getPreferenceCount(); i++) if (comments.getPreference(i) == favorites) at = i;
        assertSame("right under Favorite comment GIFs", row, comments.getPreference(at + 1));
        assertEquals("Where favorite GIFs go", row.getTitle().toString());
        assertEquals(java.util.Arrays.asList("HushGram's list", "HushGram's list and Instagram's"),
                java.util.Arrays.asList(java.util.Arrays.stream(row.getEntries()).map(String::valueOf).toArray()));
        assertEquals("hushgram_favorite_comment_gifs_place", Settings.FAVORITE_GIFS_PLACE.key);
        assertEquals(FavoriteGifPlace.HUSHGRAM, Settings.FAVORITE_GIFS_PLACE.defaultValue);
        assertEquals("HUSHGRAM", row.getValue());
        assertEquals("Turn on Favorite comment GIFs to use this choice.", String.valueOf(row.getSummary()));
        assertTrue("Meta sees what Instagram's favorites get", MetaSees.marked(row));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FAVORITE_GIFS_PLACE.key));
        assertFalse("a choice, not a switch", PatchFamily.COMMENT_PHOTO.switches.contains(Settings.FAVORITE_GIFS_PLACE));

        Settings.FAVORITE_COMMENT_GIFS.save(true);
        ((HushgramPreferenceFragment.ChoiceRow<?>) row).showSummary();
        assertEquals("A GIF you add stays in HushGram's list on your phone.", String.valueOf(row.getSummary()));
        Settings.FAVORITE_GIFS_PLACE.save(FavoriteGifPlace.HUSHGRAM_AND_INSTAGRAM);
        row.setValue(FavoriteGifPlace.HUSHGRAM_AND_INSTAGRAM.name());
        assertTrue(String.valueOf(row.getSummary()), String.valueOf(row.getSummary())
                .startsWith("A GIF you add also goes to the favorites in Instagram's GIF picker"));
    }
    /** A build without Instagram's GIF favorite save keeps Favorite comment GIFs with no choice, and the report says so. */
    @Test public void aBuildWithoutInstagramsGifSaveKeepsTheFavoritesWithoutTheChoice() throws Exception {
        PatchFamily.commentGifInstagramForTests = false;
        open(EnumSet.of(PatchFamily.COMMENT_COPY, PatchFamily.COMMENT_PHOTO));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.FAVORITE_COMMENT_GIFS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.FAVORITE_GIFS_PLACE.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.FAVORITE_GIFS_PLACE.key));
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.COMMENT_PHOTO), false);
        assertTrue(report.toString(), report.contains("  Where favorite GIFs go: HushGram's list only in this build "
                + "(Instagram's GIF favorite save or the GIF's id, username or sizes didn't match)"));
    }
}
