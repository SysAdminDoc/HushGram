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

/** The Keyboard GIFs and stickers in chats switch (#643): under Messages right after Message box buttons, off to start. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class KeyboardMediaSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.KEYBOARD_MEDIA.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.KEYBOARD_MEDIA.resetToDefault();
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
        open(EnumSet.of(PatchFamily.MESSAGE_BOX));
        assertNull(page.getPreferenceScreen().findPreference(Settings.KEYBOARD_MEDIA.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.KEYBOARD_MEDIA.key));
    }
    @Test public void switchStartsOffRightAfterMessageBoxButtons() throws Exception {
        open(EnumSet.of(PatchFamily.MESSAGE_BOX, PatchFamily.KEYBOARD_MEDIA, PatchFamily.PLUS_MENU));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.KEYBOARD_MEDIA.key);
        assertNotNull(row);
        assertEquals("Keyboard GIFs and stickers in chats", row.getTitle().toString());
        assertEquals("Lets you pick a GIF or sticker in your keyboard while you write in a chat. A GIF from your "
                + "keyboard's GIF search goes straight to the chat and plays there. Anything else goes to the chat "
                + "as a short video.", row.getSummary().toString());
        PreferenceGroup messages = row.getParent();
        assertEquals("Messages", messages.getTitle().toString());
        assertEquals("right after Message box buttons", Settings.HIDDEN_MESSAGE_BOX_BUTTONS.key,
                messages.getPreference(indexOf(messages, row) - 1).getKey());
        assertFalse(row.isChecked());
        assertFalse(Settings.KEYBOARD_MEDIA.get());
        assertFalse("the box reads the switch each time it asks for the keyboard", Settings.KEYBOARD_MEDIA.rebootApp);
        assertEquals(Collections.singletonList(Settings.KEYBOARD_MEDIA), PatchFamily.KEYBOARD_MEDIA.switches);
        assertEquals("Keyboard GIFs and stickers in chats", PatchFamily.KEYBOARD_MEDIA.patchName);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.KEYBOARD_MEDIA.key));
    }
    private static int indexOf(PreferenceGroup group, SwitchPreference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) if (group.getPreference(i) == row) return i;
        return -1;
    }
}
