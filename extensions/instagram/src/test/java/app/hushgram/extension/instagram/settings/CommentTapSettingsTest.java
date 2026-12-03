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
import java.util.Collections;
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

/** The Don't reply on comment tap and Open comment GIFs full screen switches: under Comments, off to start, no restart needed. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class CommentTapSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.COMMENT_TAP_NO_REPLY.resetToDefault();
        Settings.COMMENT_GIF_FULL_SCREEN.resetToDefault();
        Settings.SHOW_FULL_SCREEN_GIF_NAMES.resetToDefault();
        Settings.ZOOM_COMMENT_PHOTOS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.COMMENT_TAP_NO_REPLY.resetToDefault();
        Settings.COMMENT_GIF_FULL_SCREEN.resetToDefault();
        Settings.SHOW_FULL_SCREEN_GIF_NAMES.resetToDefault();
        Settings.ZOOM_COMMENT_PHOTOS.resetToDefault();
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
    @Test public void missingPatchesHaveNoSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_PHOTO_BACK));
        assertNull(page.getPreferenceScreen().findPreference(Settings.COMMENT_TAP_NO_REPLY.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.COMMENT_GIF_FULL_SCREEN.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.COMMENT_PHOTO_BACK.key));
    }
    /** Without the other comment patches, Comments still opens for either switch alone. */
    @Test public void eachAloneStillGetsComments() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_TAP_REPLY));
        SwitchPreference tap = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.COMMENT_TAP_NO_REPLY.key);
        assertNotNull(tap);
        assertEquals("Comments", tap.getParent().getTitle().toString());
        assertNull(page.getPreferenceScreen().findPreference(Settings.COMMENT_GIF_FULL_SCREEN.key));
        controller.close();
        controller = null;

        open(EnumSet.of(PatchFamily.COMMENT_GIF_FULL_SCREEN));
        SwitchPreference gif = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.COMMENT_GIF_FULL_SCREEN.key);
        assertNotNull(gif);
        assertEquals("Comments", gif.getParent().getTitle().toString());
        assertNull(page.getPreferenceScreen().findPreference(Settings.COMMENT_TAP_NO_REPLY.key));
    }
    @Test public void bothStartOffUnderCommentsAfterThePhotoBack() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_PHOTO_BACK, PatchFamily.COMMENT_TAP_REPLY, PatchFamily.COMMENT_GIF_FULL_SCREEN));
        SwitchPreference tap = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.COMMENT_TAP_NO_REPLY.key);
        SwitchPreference gif = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.COMMENT_GIF_FULL_SCREEN.key);
        assertNotNull(tap);
        assertNotNull(gif);
        assertEquals("Don't reply on comment tap", tap.getTitle().toString());
        assertEquals("Tapping a comment no longer opens the reply bar and the keyboard. Reply under the comment still does.",
                tap.getSummary().toString());
        assertEquals("Open comment GIFs full screen", gif.getTitle().toString());
        assertEquals("Tapping a GIF in a comment opens it full screen instead of starting a reply.",
                gif.getSummary().toString());
        PreferenceGroup comments = tap.getParent();
        assertEquals("Comments", comments.getTitle().toString());
        assertSame(comments, gif.getParent());
        assertEquals("right after the photo's Back", Settings.COMMENT_PHOTO_BACK.key,
                comments.getPreference(indexOf(comments, tap) - 1).getKey());
        assertEquals("the GIF switch right after the tap switch", indexOf(comments, tap) + 1, indexOf(comments, gif));
        assertFalse(tap.isChecked());
        assertFalse(gif.isChecked());
        assertFalse(Settings.COMMENT_TAP_NO_REPLY.get());
        assertFalse(Settings.COMMENT_GIF_FULL_SCREEN.get());
        assertFalse("each tap reads the switch, so no restart prompt", Settings.COMMENT_TAP_NO_REPLY.rebootApp);
        assertFalse("each tap reads the switch, so no restart prompt", Settings.COMMENT_GIF_FULL_SCREEN.rebootApp);
        assertEquals(Collections.singletonList(Settings.COMMENT_TAP_NO_REPLY), PatchFamily.COMMENT_TAP_REPLY.switches);
        assertEquals(Arrays.asList(Settings.COMMENT_GIF_FULL_SCREEN, Settings.SHOW_FULL_SCREEN_GIF_NAMES), PatchFamily.COMMENT_GIF_FULL_SCREEN.switches);
        assertEquals("Don't reply on comment tap", PatchFamily.COMMENT_TAP_REPLY.patchName);
        assertEquals("Open comment GIFs full screen", PatchFamily.COMMENT_GIF_FULL_SCREEN.patchName);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.COMMENT_TAP_NO_REPLY.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.COMMENT_GIF_FULL_SCREEN.key));
    }
    /** Paused, both switches answer off like every other one. */
    @Test public void pausedReadsOff() throws Exception {
        Settings.COMMENT_TAP_NO_REPLY.save(true);
        Settings.COMMENT_GIF_FULL_SCREEN.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(app.hushgram.extension.shared.settings.HushgramPause.Reason.SWITCH);
        assertFalse(Settings.COMMENT_TAP_NO_REPLY.get());
        assertFalse(Settings.COMMENT_GIF_FULL_SCREEN.get());
    }
    /** #931: the GIF's name in the full screen viewer has its own switch, right after the GIF switch, off to start. */
    @Test public void theNameSwitchFollowsTheGifSwitchAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_GIF_FULL_SCREEN));
        SwitchPreference gif = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.COMMENT_GIF_FULL_SCREEN.key);
        SwitchPreference name = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SHOW_FULL_SCREEN_GIF_NAMES.key);
        assertNotNull(name);
        assertEquals("Name on full screen GIFs", name.getTitle().toString());
        assertEquals("A GIF you open full screen shows its name under it, with Copy name.", name.getSummary().toString());
        PreferenceGroup comments = gif.getParent();
        assertSame(comments, name.getParent());
        assertEquals("right after the GIF switch", indexOf(comments, gif) + 1, indexOf(comments, name));
        assertFalse(name.isChecked());
        assertFalse(Settings.SHOW_FULL_SCREEN_GIF_NAMES.get());
        assertFalse("each GIF reads the switch, so no restart prompt", Settings.SHOW_FULL_SCREEN_GIF_NAMES.rebootApp);
        assertEquals("hushgram_show_full_screen_gif_names", Settings.SHOW_FULL_SCREEN_GIF_NAMES.key);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SHOW_FULL_SCREEN_GIF_NAMES.key));
        controller.close();
        controller = null;
        open(EnumSet.of(PatchFamily.COMMENT_TAP_REPLY));
        assertNull("no viewer, no name switch", page.getPreferenceScreen().findPreference(Settings.SHOW_FULL_SCREEN_GIF_NAMES.key));
    }
    /** #932: Zoom comment photos stands alone under Comments, off to start. */
    @Test public void theZoomSwitchStandsAloneUnderCommentsAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_PHOTO_ZOOM));
        SwitchPreference zoom = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.ZOOM_COMMENT_PHOTOS.key);
        assertNotNull(zoom);
        assertEquals("Comments", zoom.getParent().getTitle().toString());
        assertEquals("Zoom comment photos", zoom.getTitle().toString());
        assertEquals("Tapping a photo in a comment opens it full screen, where you can zoom in.", zoom.getSummary().toString());
        assertFalse(zoom.isChecked());
        assertFalse(Settings.ZOOM_COMMENT_PHOTOS.get());
        assertFalse("each tap reads the switch, so no restart prompt", Settings.ZOOM_COMMENT_PHOTOS.rebootApp);
        assertEquals("hushgram_zoom_comment_photos", Settings.ZOOM_COMMENT_PHOTOS.key);
        assertEquals(Collections.singletonList(Settings.ZOOM_COMMENT_PHOTOS), PatchFamily.COMMENT_PHOTO_ZOOM.switches);
        assertEquals("Zoom comment photos", PatchFamily.COMMENT_PHOTO_ZOOM.patchName);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.ZOOM_COMMENT_PHOTOS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.COMMENT_GIF_FULL_SCREEN.key));
        controller.close();
        controller = null;
        open(EnumSet.of(PatchFamily.COMMENT_GIF_FULL_SCREEN));
        assertNull(page.getPreferenceScreen().findPreference(Settings.ZOOM_COMMENT_PHOTOS.key));
    }
    /** Paused, the new switches answer off too. */
    @Test public void pausedReadsTheNewSwitchesOff() throws Exception {
        Settings.SHOW_FULL_SCREEN_GIF_NAMES.save(true);
        Settings.ZOOM_COMMENT_PHOTOS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(app.hushgram.extension.shared.settings.HushgramPause.Reason.SWITCH);
        assertFalse(Settings.SHOW_FULL_SCREEN_GIF_NAMES.get());
        assertFalse(Settings.ZOOM_COMMENT_PHOTOS.get());
    }
    private static int indexOf(PreferenceGroup group, SwitchPreference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) if (group.getPreference(i) == row) return i;
        return -1;
    }
}
