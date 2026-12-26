/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;
import android.preference.TwoStatePreference;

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

import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.TreeMap;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.Setting;

/**
 * Every settings page as rows, and every setting with its default, against a checked-in fixture.
 * With every patch in the build it walks the classic list (sub-pages included), the list of
 * categories and each category's own page, and Settings Meta can see. Each row gives its page, depth,
 * order, kind, key, title, summary, whether it's enabled, a switch's state and a list's choices.
 * Sizes measured on disk are left out: other tests in the same JVM change what the data folder holds.
 * Moving code between the settings classes must leave this unchanged.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37)
@SuppressWarnings("deprecation")
public class SettingsCharacterizationTest {
    private static final String FIXTURE = "/settings-characterization.txt";
    /** The row that says how much room the saved photos and videos take. */
    private static final String MEASURED_SIZE = "hushgram_clear_media_cache_now";

    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.CATEGORY_PAGES.resetToDefault();
        Settings.CATEGORY_OWN_PAGE.resetToDefault();
        Settings.CATEGORY_GRID.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
    }

    @After public void close() throws Exception {
        closePage();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.CATEGORY_PAGES.resetToDefault();
        Settings.CATEGORY_OWN_PAGE.resetToDefault();
        Settings.CATEGORY_GRID.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        BaseSettings.PAUSED.save(false);
        SettingsEntry.onClosedByUser();
    }

    private void open() throws Exception {
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
    }

    private void closePage() {
        if (controller != null) controller.close();
        controller = null;
        page = null;
    }

    private static String text(CharSequence value) {
        return value == null ? "-" : value.toString().replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t");
    }

    /** A row's summary, but not the sizes the rows about storage measure in the test's own data folder. */
    private static String summary(Preference row) {
        if (StorageCategory.SPACE_USED.equals(row.getKey())) return "(measured)";
        String shown = text(row.getSummary());
        return MEASURED_SIZE.equals(row.getKey()) ? shown.replaceAll("\u2068[^\u2069]*\u2069", "\u2068(measured)\u2069") : shown;
    }

    private static String kind(Preference row) {
        Class<?> type = row.getClass();
        while (type.getSimpleName().isEmpty()) type = type.getSuperclass();
        return type.getSimpleName();
    }

    private static void walk(String name, PreferenceGroup group, int depth, StringBuilder out) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference row = group.getPreference(i);
            out.append(name).append('\t').append(depth).append('\t').append(row.getOrder()).append('\t')
                    .append(kind(row)).append('\t').append(text(row.getKey())).append('\t')
                    .append(text(row.getTitle())).append('\t').append(summary(row)).append('\t')
                    .append(row.isEnabled() ? "enabled" : "disabled");
            if (row instanceof TwoStatePreference) {
                out.append('\t').append(((TwoStatePreference) row).isChecked() ? "on" : "off");
            }
            if (row instanceof ListPreference) {
                ListPreference list = (ListPreference) row;
                out.append("\tvalue=").append(text(list.getValue()));
                CharSequence[] entries = list.getEntries();
                CharSequence[] values = list.getEntryValues();
                if (entries != null) {
                    for (int at = 0; at < entries.length; at++) {
                        out.append(" | ").append(text(entries[at])).append('=')
                                .append(values != null && at < values.length ? text(values[at]) : "?");
                    }
                }
            }
            out.append('\n');
            if (row instanceof PreferenceGroup) walk(name, (PreferenceGroup) row, depth + 1, out);
        }
    }

    private void walkScreen(String name, StringBuilder out) {
        out.append("== ").append(name).append('\n');
        walk(name, page.getPreferenceScreen(), 0, out);
    }

    private void tap(Preference row) throws Exception {
        assertTrue(text(row.getTitle()), row.getOnPreferenceClickListener().onPreferenceClick(row));
        ShadowLooper.idleMainLooper();
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
    }

    private void walkPages(StringBuilder out) throws Exception {
        // The classic list: every category in one list, sub-pages under their rows.
        Settings.CATEGORY_PAGES.save(false);
        open();
        walkScreen("list", out);
        Preference meta = page.getPreferenceScreen().findPreference(HushgramPreferenceFragment.META_PAGE_KEY);
        assertNotNull("Settings Meta can see has a row with every patch in", meta);
        tap(meta);
        walkScreen("meta", out);
        assertTrue(page.closeCategory());
        closePage();

        // The list of categories, then each category on its own page.
        Settings.CATEGORY_PAGES.save(true);
        Settings.CATEGORY_OWN_PAGE.save(true);
        open();
        walkScreen("categories", out);
        PreferenceScreen screen = page.getPreferenceScreen();
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < screen.getPreferenceCount(); i++) {
            String key = screen.getPreference(i).getKey();
            if (key != null && key.startsWith(HushgramPreferenceFragment.CATEGORY_ROW_KEY)) keys.add(key);
        }
        assertTrue("categories to open: " + keys, keys.size() > 10);
        for (String key : keys) {
            tap(page.getPreferenceScreen().findPreference(key));
            walkScreen("page " + key.substring(HushgramPreferenceFragment.CATEGORY_ROW_KEY.length()), out);
            assertTrue(key, page.closeCategory());
            ShadowLooper.idleMainLooper();
        }
        closePage();
    }

    private static void defaults(StringBuilder out) throws Exception {
        out.append("== defaults\n");
        TreeMap<String, String> rows = new TreeMap<>();
        for (Field field : Settings.class.getFields()) {
            if (!Modifier.isStatic(field.getModifiers()) || !Setting.class.isAssignableFrom(field.getType())) continue;
            Setting<?> setting = (Setting<?>) field.get(null);
            rows.put(field.getName(), field.getName() + '\t' + setting.key + '\t' + text(String.valueOf(setting.defaultValue)));
        }
        for (String row : rows.values()) out.append(row).append('\n');
    }

    @Test public void everyPageAndEveryDefaultMatchTheFixture() throws Exception {
        StringBuilder out = new StringBuilder();
        walkPages(out);
        defaults(out);
        String actual = out.toString();
        File written = new File("build/settings-characterization-actual.txt");
        written.getParentFile().mkdirs();
        Files.write(written.toPath(), actual.getBytes(StandardCharsets.UTF_8));
        String expected;
        try (InputStream input = getClass().getResourceAsStream(FIXTURE)) {
            assertNotNull("no fixture; this run wrote " + written.getAbsolutePath(), input);
            expected = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertEquals("rows or defaults changed; this run wrote " + written.getAbsolutePath(), expected, actual);
    }
}
