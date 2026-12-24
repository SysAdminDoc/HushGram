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

/** The Line breaks in comments switch (#1189): under Comments right after the keyboard switch, off to start, no restart needed. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class CommentLineBreaksSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.COMMENT_LINE_BREAKS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.COMMENT_LINE_BREAKS.resetToDefault();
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
        assertNull(page.getPreferenceScreen().findPreference(Settings.COMMENT_LINE_BREAKS.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.COMMENT_KEYBOARD_DOWN.key));
    }
    /** Without the other comment patches, Comments still opens for this switch alone. */
    @Test public void aloneItStillGetsComments() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_LINE_BREAKS));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.COMMENT_LINE_BREAKS.key);
        assertNotNull(row);
        assertEquals("Comments", row.getParent().getTitle().toString());
    }
    @Test public void switchStartsOffRightUnderTheKeyboardSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_KEYBOARD, PatchFamily.COMMENT_LINE_BREAKS));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.COMMENT_LINE_BREAKS.key);
        assertNotNull(row);
        assertEquals("Line breaks in comments", row.getTitle().toString());
        assertEquals("The keyboard shows Return instead of Send while you write a comment, so you can start a new line. "
                + "Post still sends it.", row.getSummary().toString());
        PreferenceGroup comments = row.getParent();
        assertEquals("Comments", comments.getTitle().toString());
        assertEquals("right after the keyboard switch", Settings.COMMENT_KEYBOARD_DOWN.key,
                comments.getPreference(indexOf(comments, row) - 1).getKey());
        assertFalse(row.isChecked());
        assertFalse(Settings.COMMENT_LINE_BREAKS.get());
        assertFalse("the box reads the switch each time it takes focus, so no restart prompt", Settings.COMMENT_LINE_BREAKS.rebootApp);
        assertEquals(Collections.singletonList(Settings.COMMENT_LINE_BREAKS), PatchFamily.COMMENT_LINE_BREAKS.switches);
        assertEquals("Line breaks in comments", PatchFamily.COMMENT_LINE_BREAKS.patchName);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.COMMENT_LINE_BREAKS.key));
    }
    private static int indexOf(PreferenceGroup group, SwitchPreference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) if (group.getPreference(i) == row) return i;
        return -1;
    }
}
