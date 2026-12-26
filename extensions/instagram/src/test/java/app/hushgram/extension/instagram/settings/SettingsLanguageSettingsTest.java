/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.view.View;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.preference.AbstractPreferenceFragment;

/**
 * Settings language (#947): every build has the row at the top of Settings entry, its list offers
 * the language Instagram runs in and then English and every table by its own name, and a pick
 * saves, owes a restart and has HushGram's text come out in it. Going back owes nothing, the pick
 * stays out of backups, and a right-to-left pick mirrors the settings screen while English picked
 * on an Arabic phone lays it out left to right.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@SuppressWarnings("deprecation")
public class SettingsLanguageSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @Before public void prepare() {
        BaseSettings.SETTINGS_LANGUAGE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }

    @After public void restore() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        PauseForTests.resume();
        BaseSettings.SETTINGS_LANGUAGE.resetToDefault();
        AbstractPreferenceFragment.restartPending.remove(BaseSettings.SETTINGS_LANGUAGE.key);
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }

    @Test public void aPickedSettingsLanguageSavesOwesARestartAndTheTextFollows() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.FOLLOWING_FEED);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = new HushgramPreferenceFragment();
            controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
            Utils.awaitBackgroundTasksForTests();
            Preference found = page.getPreferenceScreen().findPreference(BaseSettings.SETTINGS_LANGUAGE.key);
            assertTrue("no Settings language row", found instanceof HushgramPreferenceFragment.SettingsLanguageRow);
            ListPreference row = (ListPreference) found;
            assertEquals("Settings language", String.valueOf(row.getTitle()));
            PreferenceGroup entry = (PreferenceGroup) row.getParent();
            assertEquals("Settings entry", String.valueOf(entry.getTitle()));
            assertEquals("first in its category", BaseSettings.SETTINGS_LANGUAGE.key, entry.getPreference(0).getKey());

            assertEquals(Arrays.asList("", "en", "ar", "de", "es", "fr", "in", "it", "ko", "pt-rbr", "ru", "th", "tr",
                    "uk", "vi", "zh", "zh-rtw"), texts(row.getEntryValues()));
            List<String> entries = texts(row.getEntries());
            assertEquals("Same as Instagram", entries.get(0));
            assertEquals(L10n.isolate("English"), entries.get(1));
            assertEquals(L10n.isolate("Deutsch"), entries.get(3));
            assertEquals("Same as Instagram", String.valueOf(row.getSummary()));

            pick(row, "de");
            assertEquals("de", BaseSettings.SETTINGS_LANGUAGE.savedValue());
            assertEquals(L10n.isolate("Deutsch"), String.valueOf(row.getSummary()));
            assertTrue("a pick owes a restart", AbstractPreferenceFragment.restartPending
                    .contains(BaseSettings.SETTINGS_LANGUAGE.key));
            assertEquals("Sprache der Einstellungen", L10n.t("Settings language"));

            pick(row, "");
            assertEquals("", BaseSettings.SETTINGS_LANGUAGE.savedValue());
            assertEquals("Same as Instagram", String.valueOf(row.getSummary()));
            assertFalse("going back owes nothing", AbstractPreferenceFragment.restartPending
                    .contains(BaseSettings.SETTINGS_LANGUAGE.key));
            assertEquals("Settings language", L10n.t("Settings language"));
        }
    }

    @Test public void thePickStaysThroughAPauseAndOutOfBackups() {
        assertTrue(BaseSettings.SETTINGS_LANGUAGE.rebootApp);
        assertFalse(BaseSettings.SETTINGS_LANGUAGE.includeWithImportExport);
        assertFalse("a restore would change the phone's settings language",
                ConfigurationBackup.eligible().containsKey(BaseSettings.SETTINGS_LANGUAGE.key));
    }

    @Test public void aPickedRightToLeftLanguageMirrorsTheSettingsScreen() throws Exception {
        BaseSettings.SETTINGS_LANGUAGE.save("ar");
        assertEquals(View.LAYOUT_DIRECTION_RTL, rootDirection());
    }

    @Test @Config(qualifiers = "ar-rEG-ldrtl")
    public void englishPickedOnAnArabicPhoneReadsLeftToRight() throws Exception {
        assertEquals("the phone's way with nothing picked", View.LAYOUT_DIRECTION_RTL, rootDirection());
        BaseSettings.SETTINGS_LANGUAGE.save("en");
        assertEquals(View.LAYOUT_DIRECTION_LTR, rootDirection());
    }

    private static int rootDirection() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.FOLLOWING_FEED);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            SettingsDialog dialog = new SettingsDialog();
            dialog.show(controller.get().getFragmentManager(), "settings_language");
            controller.get().getFragmentManager().executePendingTransactions();
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            View root = dialog.getView();
            assertNotNull(root);
            int direction = root.getLayoutDirection();
            dialog.dismissAllowingStateLoss();
            ShadowLooper.idleMainLooper();
            return direction;
        }
    }

    private static void pick(ListPreference row, String value) {
        Preference.OnPreferenceChangeListener listener = row.getOnPreferenceChangeListener();
        if (listener == null || listener.onPreferenceChange(row, value)) row.setValue(value);
        ShadowLooper.idleMainLooper();
    }

    private static List<String> texts(CharSequence[] items) {
        List<String> out = new ArrayList<>();
        for (CharSequence item : items) out.add(String.valueOf(item));
        return out;
    }
}
