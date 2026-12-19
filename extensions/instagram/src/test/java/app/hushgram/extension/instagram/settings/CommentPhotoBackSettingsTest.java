/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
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

/** The Back closes the comment photo switch: under Comments, on to start, no restart needed. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class CommentPhotoBackSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.COMMENT_PHOTO_BACK.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.COMMENT_PHOTO_BACK.resetToDefault();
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
        open(EnumSet.of(PatchFamily.COMMENT_KEYBOARD));
        assertNull(page.getPreferenceScreen().findPreference(Settings.COMMENT_PHOTO_BACK.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.COMMENT_KEYBOARD_DOWN.key));
    }
    /** Without the other comment patches, Comments still opens for this switch alone. */
    @Test public void aloneItStillGetsComments() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_PHOTO_BACK));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.COMMENT_PHOTO_BACK.key);
        assertNotNull(row);
        assertEquals("Comments", row.getParent().getTitle().toString());
    }
    @Test public void switchStartsOnUnderCommentsAfterTheKeyboard() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_KEYBOARD, PatchFamily.COMMENT_PHOTO_BACK));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.COMMENT_PHOTO_BACK.key);
        assertNotNull(row);
        assertEquals("Back closes the comment photo", row.getTitle().toString());
        assertEquals("Back on a photo you opened from a comment closes the photo and leaves the comments open, "
                + "instead of closing the comments under it.", row.getSummary().toString());
        PreferenceGroup comments = row.getParent();
        assertEquals("Comments", comments.getTitle().toString());
        assertEquals("right after the keyboard's line breaks switch", Settings.COMMENT_LINE_BREAKS.key,
                comments.getPreference(indexOf(comments, row) - 1).getKey());
        assertTrue(row.isChecked());
        assertTrue(Settings.COMMENT_PHOTO_BACK.get());
        assertFalse("each Back reads the switch, so no restart prompt", Settings.COMMENT_PHOTO_BACK.rebootApp);
        assertEquals(Collections.singletonList(Settings.COMMENT_PHOTO_BACK), PatchFamily.COMMENT_PHOTO_BACK.switches);
        assertEquals("Back closes the comment photo", PatchFamily.COMMENT_PHOTO_BACK.patchName);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.COMMENT_PHOTO_BACK.key));
    }
    /** Paused, the switch answers off like every other one. */
    @Test public void pausedReadsOff() throws Exception {
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(app.hushgram.extension.shared.settings.HushgramPause.Reason.SWITCH);
        assertFalse(Settings.COMMENT_PHOTO_BACK.get());
    }
    private static int indexOf(PreferenceGroup group, SwitchPreference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) if (group.getPreference(i) == row) return i;
        return -1;
    }
}
