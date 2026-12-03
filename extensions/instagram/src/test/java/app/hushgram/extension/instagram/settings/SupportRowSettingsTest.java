/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.preference.Preference;
import android.preference.PreferenceScreen;
import java.util.ArrayList;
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
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Support HushGram: the settings home's last row, which opens the Ko-fi page in a browser. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class SupportRowSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.CATEGORY_PAGES.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS, PatchFamily.FOLLOWING_FEED);
        ShadowToast.reset();
    }

    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.CATEGORY_PAGES.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(false);
        SettingsEntry.onClosedByUser();
    }

    private void open() throws Exception {
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
    }

    private Preference last() {
        PreferenceScreen screen = page.getPreferenceScreen();
        return screen.getPreference(screen.getPreferenceCount() - 1);
    }

    private void assertLastIsSupport() {
        Preference row = last();
        assertEquals("action_support_hushgram", row.getKey());
        assertEquals("Support HushGram", String.valueOf(row.getTitle()));
        assertNull("the row is its name alone", row.getSummary());
    }

    @Test public void itEndsTheHomeAsOneList() throws Exception {
        open();
        assertLastIsSupport();
    }

    @Test public void itEndsTheHomeWhenCategoriesArePages() throws Exception {
        Settings.CATEGORY_PAGES.save(true);
        open();
        assertLastIsSupport();
    }

    @Test public void aTapOpensKofiInABrowserTask() throws Exception {
        open();
        Preference row = last();
        assertTrue(row.getOnPreferenceClickListener().onPreferenceClick(row));
        Intent started = shadowOf(RuntimeEnvironment.getApplication()).getNextStartedActivity();
        if (started == null) started = shadowOf(controller.get()).getNextStartedActivity();
        assertNotNull(started);
        assertEquals(Intent.ACTION_VIEW, started.getAction());
        assertEquals(Uri.parse("https://ko-fi.com/X8K126YVER"), started.getData());
        assertTrue(started.hasCategory(Intent.CATEGORY_BROWSABLE));
        assertTrue((started.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
    }

    @Test public void noBrowserShowsATipAndKeepsRunning() throws Exception {
        open();
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true);
        Preference row = last();
        assertTrue(row.getOnPreferenceClickListener().onPreferenceClick(row));
        ShadowLooper.idleMainLooper();
        assertEquals("the sentence, then the address", 2, ShadowToast.shownToastCount());
        assertTrue(ShadowToast.showedToast("No app can open this link."));
        assertEquals("ko-fi.com/X8K126YVER", ShadowToast.getTextOfLatestToast());
    }

    /**
     * Source code and issues in About says the same and then shows its address on its own: after
     * the sentence, the 31 characters of the address ran to a third line, which a toast cuts off.
     */
    @Test public void sourceCodeWithNoBrowserShowsTheAddressOnItsOwn() throws Exception {
        open();
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true);
        // About opens with a tap on its heading, as it does for a user.
        assertTrue(page.about.getOnPreferenceClickListener().onPreferenceClick(page.about));
        ShadowLooper.idleMainLooper();
        Preference source = titled(page.about, "Source code and issues");
        assertNotNull(source);
        assertTrue(source.getOnPreferenceClickListener().onPreferenceClick(source));
        ShadowLooper.idleMainLooper();
        assertEquals("the sentence, then the address", 2, ShadowToast.shownToastCount());
        assertTrue(ShadowToast.showedToast("No app can open this link."));
        assertEquals("github.com/SysAdminDoc/HushGram", ShadowToast.getTextOfLatestToast());
    }

    private static Preference titled(android.preference.PreferenceGroup group, String title) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference row = group.getPreference(i);
            if (title.equals(String.valueOf(row.getTitle()))) return row;
            if (row instanceof android.preference.PreferenceGroup) {
                Preference inside = titled((android.preference.PreferenceGroup) row, title);
                if (inside != null) return inside;
            }
        }
        return null;
    }

    /** The home page's keys from Report a problem down. */
    private List<String> fromReport() {
        PreferenceScreen screen = page.getPreferenceScreen();
        List<String> keys = new ArrayList<>();
        boolean seen = false;
        for (int i = 0; i < screen.getPreferenceCount(); i++) {
            String key = screen.getPreference(i).getKey();
            seen |= HushgramPreferenceFragment.REPORT_ROW_KEY.equals(key);
            if (seen) keys.add(key);
        }
        return keys;
    }

    /**
     * Report a problem sits above it, closing the last category's card, with the view switches,
     * Export and Import and If your account gets suspended between (#970), and opens HushGram's bug
     * form with the versions, the phone and the switches that are on filled in, the ones a category
     * page keeps off the screen too.
     */
    @Test public void reportAProblemSitsAboveItAndFillsInTheBugForm() throws Exception {
        Settings.CATEGORY_PAGES.save(true);
        Settings.HIDE_ADS.save(true);
        open();
        PreferenceScreen screen = page.getPreferenceScreen();
        assertEquals(List.of(HushgramPreferenceFragment.REPORT_ROW_KEY, HushgramPreferenceFragment.VIEW_TOGGLE_KEY,
                HushgramPreferenceFragment.GRID_TOGGLE_KEY, HushgramPreferenceFragment.EXPORT_ROW_KEY,
                HushgramPreferenceFragment.IMPORT_ROW_KEY, HushgramPreferenceFragment.SUSPENDED_KEY,
                HushgramPreferenceFragment.SUPPORT_ROW_KEY), fromReport());
        Preference report = screen.findPreference(HushgramPreferenceFragment.REPORT_ROW_KEY);
        assertEquals("Report a problem", String.valueOf(report.getTitle()));
        assertNull("Hide ads is on a category's page, not the home", screen.findPreference(Settings.HIDE_ADS.key));

        assertTrue(report.getOnPreferenceClickListener().onPreferenceClick(report));
        Intent started = shadowOf(RuntimeEnvironment.getApplication()).getNextStartedActivity();
        if (started == null) started = shadowOf(controller.get()).getNextStartedActivity();
        assertNotNull(started);
        assertEquals(Intent.ACTION_VIEW, started.getAction());
        assertTrue((started.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
        Uri link = started.getData();
        assertEquals("/SysAdminDoc/HushGram/issues/new", link.getPath());
        assertEquals("bug_report.yml", link.getQueryParameter("template"));
        assertTrue(link.getQueryParameter("versions"), link.getQueryParameter("versions").startsWith("HushGram "));
        assertTrue(link.getQueryParameter("bug_description").startsWith("What happened:"));
        String switches = link.getQueryParameter("additional_context");
        assertTrue(switches, switches.startsWith("Switches on: ") && switches.contains("Hide ads"));
        Settings.HIDE_ADS.resetToDefault();
    }

    /**
     * With no browser, Report a problem says so and then shows where the reports are, each in a
     * toast of its own: the address after the sentence ran to a third line, which a toast cuts off.
     */
    @Test public void reportAProblemWithNoBrowserShowsTheAddressOnItsOwn() throws Exception {
        open();
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true);
        PreferenceScreen screen = page.getPreferenceScreen();
        assertEquals(HushgramPreferenceFragment.SUSPENDED_KEY, screen.getPreference(screen.getPreferenceCount() - 2).getKey());
        Preference report = screen.findPreference(HushgramPreferenceFragment.REPORT_ROW_KEY);
        assertNotNull(report);
        assertTrue(report.getOnPreferenceClickListener().onPreferenceClick(report));
        ShadowLooper.idleMainLooper();
        assertEquals("the sentence, then the address", 2, ShadowToast.shownToastCount());
        assertTrue(ShadowToast.showedToast("No app can open the bug report."));
        assertEquals("github.com/SysAdminDoc/HushGram/issues", ShadowToast.getTextOfLatestToast());
    }

    @Test public void aCategoryPageAndAMissSearchLeaveItOff() throws Exception {
        Settings.CATEGORY_PAGES.save(true);
        open();
        page.searchSettings("zzzz nothing");
        PreferenceScreen screen = page.getPreferenceScreen();
        for (int i = 0; i < screen.getPreferenceCount(); i++) {
            assertNotEquals("action_support_hushgram", screen.getPreference(i).getKey());
        }
        page.searchSettings("coffee");
        assertLastIsSupport();
        page.searchSettings("");
        assertLastIsSupport();
    }
}
