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
import android.view.WindowManager;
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
import org.robolectric.shadows.ShadowLooper;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Stories priority's rows (#451): the switch, off to start, and the Priority accounts row under it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class StoryPrioritySettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.STORY_PRIORITY.resetToDefault();
        Settings.STORY_PRIORITY_ACCOUNTS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.STORY_PRIORITY.resetToDefault();
        Settings.STORY_PRIORITY_ACCOUNTS.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(boolean installed) throws Exception {
        PatchFamily.inBuildForTests = installed
                ? EnumSet.of(PatchFamily.STORY_PRIORITY) : EnumSet.noneOf(PatchFamily.class);
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    @Test public void missingPatchHasNoRows() throws Exception {
        open(false);
        assertNull(page.getPreferenceScreen().findPreference(Settings.STORY_PRIORITY.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.STORY_PRIORITY_ACCOUNTS.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.STORY_PRIORITY_ACCOUNTS.key));
    }
    @Test public void theMinimumSitsUnderItsSwitchUnderReelsAndWaitsForIt() throws Exception {
        open(true);
        SwitchPreference hide = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.STORY_PRIORITY.key);
        HushgramPreferenceFragment.AccountsRow min =
                (HushgramPreferenceFragment.AccountsRow) page.getPreferenceScreen().findPreference(Settings.STORY_PRIORITY_ACCOUNTS.key);
        assertNotNull(hide);
        assertNotNull(min);
        assertEquals("Stories priority", hide.getTitle().toString());
        assertFalse("off to start", hide.isChecked());
        assertEquals("Priority accounts", min.getTitle().toString());
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), hide);
        assertNotNull(section);
        assertEquals("Stories", section.getTitle().toString());
        assertSame(section, categoryHolding(page.getPreferenceScreen(), min));
        assertEquals("right under its switch", indexIn(section, hide) + 1, indexIn(section, min));
        assertFalse("waits for the switch", min.isEnabled());
        hide.setChecked(true);
        ShadowLooper.idleMainLooper();
        assertTrue(min.isEnabled());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_PRIORITY_ACCOUNTS.key));
    }
    @Test public void theSummaryCountsTheAccountsAndAnImportIsKeptToLines() throws Exception {
        open(true);
        HushgramPreferenceFragment.AccountsRow row =
                (HushgramPreferenceFragment.AccountsRow) page.getPreferenceScreen().findPreference(Settings.STORY_PRIORITY_ACCOUNTS.key);
        assertEquals("No accounts yet", row.getSummary().toString());
        row.setText("@ann\nBob\n\nann");
        assertEquals("2 accounts", row.getSummary().toString());
        row.setText("zed");
        assertEquals("1 account", row.getSummary().toString());
        assertTrue(ConfigurationBackup.textAllowed(Settings.STORY_PRIORITY_ACCOUNTS, "ann" + (char) 10 + "bob"));
        assertFalse(ConfigurationBackup.textAllowed(Settings.STORY_PRIORITY_ACCOUNTS, "ann" + (char) 7));
    }
    /**
     * #1271: five names saved on one line read "1 account". The summary counts the names the sorter splits the list
     * into, one to a line, on one line with spaces, between commas or all of those, a rank number not counted as a name.
     */
    @Test public void theSummaryCountsTheNamesTheSorterSplitsTheListInto() throws Exception {
        open(true);
        HushgramPreferenceFragment.AccountsRow row =
                (HushgramPreferenceFragment.AccountsRow) page.getPreferenceScreen().findPreference(Settings.STORY_PRIORITY_ACCOUNTS.key);
        String line = String.valueOf((char) 10);
        String[] lists = {
                "ann" + line + "bob" + line + "carl" + line + "dee" + line + "eve",
                "ann bob  carl dee eve",
                "ann,bob, carl ,dee,eve",
                "@Ann 2 bob" + line + "carl, dee 1" + line + "eve ann",
        };
        for (String list : lists) {
            row.setText(list);
            assertEquals(list, 5, app.hushgram.extension.instagram.stories.StoryPriority.ranked(list).size());
            assertEquals(list, "5 accounts", row.getSummary().toString());
        }
    }
    @Test public void theEditDialogResizesAboveTheKeyboard() throws Exception {
        open(true);
        HushgramPreferenceFragment.AccountsRow min =
                (HushgramPreferenceFragment.AccountsRow) page.getPreferenceScreen().findPreference(Settings.STORY_PRIORITY_ACCOUNTS.key);
        min.showDialog(null);
        ShadowLooper.idleMainLooper();
        try {
            int mode = min.getDialog().getWindow().getAttributes().softInputMode;
            assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
                    mode & WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST);
        } finally {
            min.getDialog().dismiss();
        }
    }
    private static int indexIn(PreferenceGroup group, Preference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            if (group.getPreference(i) == row) return i;
        }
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
