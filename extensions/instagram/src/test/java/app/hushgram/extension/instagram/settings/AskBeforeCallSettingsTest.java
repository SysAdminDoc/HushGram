/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;
import app.hushgram.extension.instagram.direct.HeaderMenu;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Ask before a call's switch: under Messages, off to start, and the patch's one switch. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class AskBeforeCallSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.ASK_BEFORE_CALL.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.ASK_BEFORE_CALL.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(boolean installed) throws Exception {
        PatchFamily.inBuildForTests = installed ? EnumSet.of(PatchFamily.ASK_BEFORE_CALL) : EnumSet.noneOf(PatchFamily.class);
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    @Test public void missingPatchHasNoRow() throws Exception {
        open(false);
        assertNull(page.getPreferenceScreen().findPreference(Settings.ASK_BEFORE_CALL.key));
    }
    @Test public void theSwitchSitsUnderMessagesAndStartsOff() throws Exception {
        open(true);
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.ASK_BEFORE_CALL.key);
        assertNotNull(row);
        assertEquals("Ask before a call", row.getTitle().toString());
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), row);
        assertNotNull(section);
        assertEquals("Messages", section.getTitle().toString());
        assertFalse(row.isChecked());
        assertFalse(Settings.ASK_BEFORE_CALL.get());
        assertEquals(java.util.Arrays.asList(Settings.ASK_BEFORE_CALL, Settings.ASK_BEFORE_VOICE, Settings.HIDE_CALL_BUTTONS,
                Settings.HIDE_CHAT_BLEND, Settings.HIDE_CHAT_BACK_BUTTON), PatchFamily.ASK_BEFORE_CALL.switches);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.ASK_BEFORE_CALL.key));
        row.setChecked(true);
        assertTrue(Settings.ASK_BEFORE_CALL.get());
    }
    @Test public void theBlendAndBackSwitchesSitUnderMessagesAndStartOff() throws Exception {
        open(true);
        String[][] rows = {
                {Settings.ASK_BEFORE_VOICE.key, "Ask before sending a voice message"},
                {Settings.HIDE_CHAT_BLEND.key, "Hide Blend in chats"},
                {Settings.HIDE_CHAT_BACK_BUTTON.key, "Hide the back button in chats"}};
        for (String[] expected : rows) {
            SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(expected[0]);
            assertNotNull(expected[0], row);
            assertEquals(expected[1], row.getTitle().toString());
            assertEquals("Messages", categoryHolding(page.getPreferenceScreen(), row).getTitle().toString());
            assertFalse(row.isChecked());
            assertTrue(ConfigurationBackup.eligible().containsKey(expected[0]));
        }
    }
    /**
     * #966: Chat menu buttons sits under Messages with every button left on the bar. Its list ticks and orders them,
     * OK saves the ticked ones in the list's order, Cancel keeps what was saved, and Reset unticks them all.
     */
    @Test public void theChatMenuListSavesTheTickedButtonsInItsOrder() throws Exception {
        Settings.CHAT_HEADER_MENU.resetToDefault();
        try {
            open(true);
            Preference row = page.getPreferenceScreen().findPreference(Settings.CHAT_HEADER_MENU.key);
            assertNotNull(row);
            assertEquals("Chat menu buttons", row.getTitle().toString());
            assertEquals("Messages", categoryHolding(page.getPreferenceScreen(), row).getTitle().toString());
            assertEquals("Pick buttons at the top of a chat to put in one three-dot menu, in your own order. Right now "
                    + "they all stay on the bar.", row.getSummary().toString());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.CHAT_HEADER_MENU.key));

            AlertDialog dialog = openList(row);
            LinearLayout list = list(dialog);
            assertEquals(Arrays.asList("[ ] Video call", "[ ] Audio call", "[ ] Blend", "[ ] Chat history", "[ ] Seen"),
                    shown(list));
            TabPicker.box(list.findViewWithTag(HeaderMenu.AUDIO_CALL)).setChecked(true);
            TabPicker.box(list.findViewWithTag(HeaderMenu.SEEN)).setChecked(true);
            View seen = TabPicker.handle(list.findViewWithTag(HeaderMenu.SEEN));
            for (int i = 0; i < 4; i++) assertTrue(seen.performAccessibilityAction(TabPicker.MOVE_UP, null));
            press(dialog, DialogInterface.BUTTON_POSITIVE);
            assertEquals("ticked, in the list's order", "SEEN,AUDIO_CALL", Settings.CHAT_HEADER_MENU.get());
            assertEquals("In the three-dot menu: " + L10n.isolate("Seen") + ", " + L10n.isolate("Audio call")
                    + ". The rest stay on the bar. Shows the next time a chat opens.", row.getSummary().toString());

            dialog = openList(row);
            list = list(dialog);
            assertEquals("the saved ones come first, ticked",
                    Arrays.asList("[x] Seen", "[x] Audio call", "[ ] Video call", "[ ] Blend", "[ ] Chat history"), shown(list));
            TabPicker.box(list.findViewWithTag(HeaderMenu.BLEND)).setChecked(true);
            press(dialog, DialogInterface.BUTTON_NEGATIVE);
            assertEquals("Cancel saves nothing", "SEEN,AUDIO_CALL", Settings.CHAT_HEADER_MENU.get());

            dialog = openList(row);
            press(dialog, DialogInterface.BUTTON_NEUTRAL);
            assertTrue("Reset keeps the list open", dialog.isShowing());
            list = list(dialog);
            assertEquals(Arrays.asList("[ ] Video call", "[ ] Audio call", "[ ] Blend", "[ ] Chat history", "[ ] Seen"),
                    shown(list));
            press(dialog, DialogInterface.BUTTON_POSITIVE);
            assertEquals("", Settings.CHAT_HEADER_MENU.get());
        } finally {
            Settings.CHAT_HEADER_MENU.resetToDefault();
        }
    }
    private AlertDialog openList(Preference row) {
        assertTrue(row.getOnPreferenceClickListener().onPreferenceClick(row));
        ShadowLooper.idleMainLooper();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        return dialog;
    }
    private static LinearLayout list(AlertDialog dialog) {
        View video = dialog.getWindow().getDecorView().findViewWithTag(HeaderMenu.VIDEO_CALL);
        assertNotNull("the list has a Video call row", video);
        return (LinearLayout) video.getParent();
    }
    private static List<String> shown(LinearLayout list) {
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < list.getChildCount(); i++) {
            CheckBox box = TabPicker.box(list.getChildAt(i));
            labels.add((box.isChecked() ? "[x] " : "[ ] ") + box.getText());
        }
        return labels;
    }
    private static void press(AlertDialog dialog, int which) {
        dialog.getButton(which).performClick();
        ShadowLooper.idleMainLooper();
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
