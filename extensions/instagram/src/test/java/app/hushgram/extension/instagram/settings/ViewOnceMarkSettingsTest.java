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

/** The Mark one-time photos and videos switch (#165): under Messages right after Keep in chat, off to start, no restart. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class ViewOnceMarkSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.MARK_VIEW_ONCE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.MARK_VIEW_ONCE.resetToDefault();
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
        open(EnumSet.of(PatchFamily.KEEP_IN_CHAT));
        assertNull(page.getPreferenceScreen().findPreference(Settings.MARK_VIEW_ONCE.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.KEEP_IN_CHAT.key));
    }
    /** Without the other Messages patches, Messages still opens for this switch alone. */
    @Test public void aloneItStillGetsMessages() throws Exception {
        open(EnumSet.of(PatchFamily.VIEW_ONCE_MARK));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.MARK_VIEW_ONCE.key);
        assertNotNull(row);
        assertEquals("Messages", row.getParent().getTitle().toString());
    }
    @Test public void switchStartsOffUnderMessagesRightAfterKeepInChat() throws Exception {
        open(EnumSet.of(PatchFamily.KEEP_IN_CHAT, PatchFamily.VIEW_ONCE_MARK));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.MARK_VIEW_ONCE.key);
        assertNotNull(row);
        assertEquals("Mark one-time photos and videos", row.getTitle().toString());
        PreferenceGroup messages = row.getParent();
        assertEquals("Messages", messages.getTitle().toString());
        assertEquals("right after Keep in chat", Settings.KEEP_IN_CHAT.key,
                messages.getPreference(indexOf(messages, row) - 1).getKey());
        assertFalse(row.isChecked());
        assertFalse(Settings.MARK_VIEW_ONCE.get());
        assertFalse("read at each bind, so no restart", Settings.MARK_VIEW_ONCE.rebootApp);
        assertEquals(Arrays.asList(Settings.MARK_VIEW_ONCE, Settings.ZOOM_VIEW_ONCE), PatchFamily.VIEW_ONCE_MARK.switches);
        assertEquals("Mark one-time photos and videos", PatchFamily.VIEW_ONCE_MARK.patchName);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.MARK_VIEW_ONCE.key));
    }
    /** Zoom view once photos (#1132): right after Mark one-time photos and videos, off to start, no restart. */
    @Test public void zoomSwitchStartsOffRightAfterTheMark() throws Exception {
        open(EnumSet.of(PatchFamily.KEEP_IN_CHAT, PatchFamily.VIEW_ONCE_MARK));
        SwitchPreference mark = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.MARK_VIEW_ONCE.key);
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.ZOOM_VIEW_ONCE.key);
        assertNotNull(row);
        assertEquals("Zoom view once photos", row.getTitle().toString());
        PreferenceGroup messages = row.getParent();
        assertEquals("Messages", messages.getTitle().toString());
        assertEquals("right after Mark one-time photos and videos", indexOf(messages, mark) + 1, indexOf(messages, row));
        assertFalse(row.isChecked());
        assertFalse(Settings.ZOOM_VIEW_ONCE.get());
        assertFalse("read at each pinch, so no restart", Settings.ZOOM_VIEW_ONCE.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.ZOOM_VIEW_ONCE.key));
    }
    /** A build whose activity touch dispatch didn't match has the mark without the zoom. */
    @Test public void noZoomSwitchWithoutItsHook() throws Exception {
        PatchFamily.viewOnceZoomForTests = false;
        try {
            open(EnumSet.of(PatchFamily.VIEW_ONCE_MARK));
            assertNotNull(page.getPreferenceScreen().findPreference(Settings.MARK_VIEW_ONCE.key));
            assertNull(page.getPreferenceScreen().findPreference(Settings.ZOOM_VIEW_ONCE.key));
        } finally {
            PatchFamily.viewOnceZoomForTests = null;
        }
    }
    private static int indexOf(PreferenceGroup group, SwitchPreference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) if (group.getPreference(i) == row) return i;
        return -1;
    }
}
