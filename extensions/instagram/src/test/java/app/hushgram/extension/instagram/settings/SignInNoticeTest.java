/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;

import java.util.ArrayList;
import java.util.List;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.FailingStore;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.Setting;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/** The Before you sign in notice below navigation, and the tap that hides it for good. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@SuppressWarnings("deprecation")
public class SignInNoticeTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After
    public void restore() {
        PatchFamily.inBuildForTests = null;
        ScreenColors.shown = null;
        PauseForTests.resume();
        Settings.SIGN_IN_NOTICE_HIDDEN.resetToDefault();
        Settings.CATEGORY_PAGES.resetToDefault();
        Settings.CATEGORY_OWN_PAGE.resetToDefault();
    }

    /**
     * #984: Export and Import come right under the notice, one card, ahead of the first category,
     * with the categories as pages and as one long list. Moved there, so each is on the page once.
     */
    @Test
    public void exportAndImportFollowTheNoticeAheadOfTheCategories() throws Exception {
        for (boolean pages : new boolean[]{true, false}) {
            Settings.CATEGORY_PAGES.save(pages);
            try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
                PreferenceScreen screen = opened(controller).getPreferenceScreen();
                int notice = indexOf(screen, HushgramPreferenceFragment.SIGN_IN_NOTICE_KEY);
                assertEquals(pages + ": the notice under the view switch", 3, notice);
                assertEquals(pages + ": Export under the notice", HushgramPreferenceFragment.EXPORT_ROW_KEY,
                        screen.getPreference(notice + 1).getKey());
                assertEquals(pages + ": Import under Export", HushgramPreferenceFragment.IMPORT_ROW_KEY,
                        screen.getPreference(notice + 2).getKey());
                assertTrue(pages + ": both ahead of the first category", notice + 2 < firstCategory(screen));
                assertOnceEach(screen, pages + "");
                Preference export = screen.getPreference(notice + 1);
                Preference imports = screen.getPreference(notice + 2);
                assertTrue(pages + ": Export opens their card", ScreenColors.opensCard(export));
                assertFalse(pages + ": Import shares it", ScreenColors.closesCard(export));
                assertFalse(pages + ": Import shares it", ScreenColors.opensCard(imports));
                assertTrue(pages + ": Import closes their card", ScreenColors.closesCard(imports));
            }
        }
    }

    /** With the notice hidden for good, the two follow the view switch, the next thing above them. */
    @Test
    public void withTheNoticeHiddenExportAndImportFollowTheViewSwitch() throws Exception {
        Settings.SIGN_IN_NOTICE_HIDDEN.save(true);
        for (boolean pages : new boolean[]{true, false}) {
            Settings.CATEGORY_PAGES.save(pages);
            try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
                PreferenceScreen screen = opened(controller).getPreferenceScreen();
                assertNull(screen.findPreference(HushgramPreferenceFragment.SIGN_IN_NOTICE_KEY));
                assertEquals(pages + "", "hushgram_view_toggle", screen.getPreference(2).getKey());
                assertEquals(pages + "", HushgramPreferenceFragment.EXPORT_ROW_KEY, screen.getPreference(3).getKey());
                assertEquals(pages + "", HushgramPreferenceFragment.IMPORT_ROW_KEY, screen.getPreference(4).getKey());
                assertTrue(pages + ": both ahead of the first category", 4 < firstCategory(screen));
                assertOnceEach(screen, pages + "");
            }
        }
    }

    /**
     * A search finds them in Settings backup, where their words have always been, and ending it puts
     * them back at the top. Neither is ever listed twice.
     */
    @Test
    public void aSearchShowsThemInSettingsBackupAndEndingItPutsThemBack() throws Exception {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = opened(controller);
            PreferenceScreen screen = page.getPreferenceScreen();
            page.searchSettings("HushGram settings");
            Preference export = screen.findPreference(HushgramPreferenceFragment.EXPORT_ROW_KEY);
            assertNotNull("search finds Export", export);
            assertTrue("in a category while searching", export.getParent() instanceof PreferenceCategory);
            assertEquals("Settings backup", String.valueOf(export.getParent().getTitle()));
            assertEquals(-1, indexOf(screen, HushgramPreferenceFragment.EXPORT_ROW_KEY));
            assertEquals(-1, indexOf(screen, HushgramPreferenceFragment.IMPORT_ROW_KEY));
            assertOnceEach(screen, "searching");
            page.searchSettings("");
            int notice = indexOf(screen, HushgramPreferenceFragment.SIGN_IN_NOTICE_KEY);
            assertEquals(HushgramPreferenceFragment.EXPORT_ROW_KEY, screen.getPreference(notice + 1).getKey());
            assertEquals(HushgramPreferenceFragment.IMPORT_ROW_KEY, screen.getPreference(notice + 2).getKey());
            assertOnceEach(screen, "after the search");
        }
    }

    /**
     * Settings backup's own page lists them in its order (Export, Date, Import), and the home page's
     * top keeps them off another category's page. Back puts them at the top again.
     */
    @Test
    public void settingsBackupsOwnPageKeepsItsOrder() throws Exception {
        // Feed lists only with one of its patches in the build.
        PatchFamily.inBuildForTests = java.util.EnumSet.of(PatchFamily.FOLLOWING_FEED);
        Settings.CATEGORY_PAGES.save(true);
        Settings.CATEGORY_OWN_PAGE.save(true);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = opened(controller);
            PreferenceScreen screen = page.getPreferenceScreen();
            Preference backup = categoryRow(screen, "Settings backup");
            assertTrue(backup.getOnPreferenceClickListener().onPreferenceClick(backup));
            ShadowLooper.idleMainLooper();
            PreferenceCategory group = (PreferenceCategory) backup;
            assertEquals(HushgramPreferenceFragment.EXPORT_ROW_KEY, group.getPreference(0).getKey());
            assertEquals(Settings.DATE_SETTINGS_EXPORT.key, group.getPreference(1).getKey());
            assertEquals(HushgramPreferenceFragment.IMPORT_ROW_KEY, group.getPreference(2).getKey());
            assertEquals(-1, indexOf(screen, HushgramPreferenceFragment.EXPORT_ROW_KEY));
            assertOnceEach(screen, "on its page");
            assertTrue("Back leaves the page", page.closeCategory());
            ShadowLooper.idleMainLooper();
            int notice = indexOf(screen, HushgramPreferenceFragment.SIGN_IN_NOTICE_KEY);
            assertEquals(HushgramPreferenceFragment.EXPORT_ROW_KEY, screen.getPreference(notice + 1).getKey());
            assertOnceEach(screen, "back home");

            Preference feed = categoryRow(screen, "Feed");
            assertTrue(feed.getOnPreferenceClickListener().onPreferenceClick(feed));
            ShadowLooper.idleMainLooper();
            assertNull("not on another category's page", screen.findPreference(HushgramPreferenceFragment.EXPORT_ROW_KEY));
            assertNull(screen.findPreference(HushgramPreferenceFragment.IMPORT_ROW_KEY));
            assertNotNull("still found for the lock and sync", page.findPreference(HushgramPreferenceFragment.EXPORT_ROW_KEY));
        }
    }

    private static HushgramPreferenceFragment opened(ActivityController<Activity> controller) throws Exception {
        HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        return page;
    }

    private static int indexOf(PreferenceGroup group, String key) {
        for (int i = 0; i < group.getPreferenceCount(); i++) if (key.equals(group.getPreference(i).getKey())) return i;
        return -1;
    }

    private static int firstCategory(PreferenceScreen screen) {
        for (int i = 0; i < screen.getPreferenceCount(); i++) {
            if (screen.getPreference(i) instanceof PreferenceCategory) return i;
        }
        return screen.getPreferenceCount();
    }

    private static Preference categoryRow(PreferenceScreen screen, String title) {
        for (int i = 0; i < screen.getPreferenceCount(); i++) {
            Preference item = screen.getPreference(i);
            if (item.getKey() != null && item.getKey().startsWith(HushgramPreferenceFragment.CATEGORY_ROW_KEY)
                    && title.contentEquals(item.getTitle())) return item;
        }
        throw new AssertionError("no row for " + title);
    }

    /** Export and Import each listed once in the whole page, by the group its parent says it's in. */
    private static void assertOnceEach(PreferenceScreen screen, String when) {
        for (String key : new String[]{HushgramPreferenceFragment.EXPORT_ROW_KEY, HushgramPreferenceFragment.IMPORT_ROW_KEY}) {
            List<Preference[]> listed = new ArrayList<>();
            holding(screen, key, listed);
            assertEquals(when + ": " + key + " listed once", 1, listed.size());
            assertSame(when + ": " + key + "'s parent lists it", listed.get(0)[0], listed.get(0)[1].getParent());
        }
    }

    /** Each group in [group] listing a row with [key], with the row: {group, row}. */
    private static void holding(PreferenceGroup group, String key, List<Preference[]> listed) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference item = group.getPreference(i);
            if (key.equals(item.getKey())) listed.add(new Preference[]{group, item});
            if (item instanceof PreferenceGroup) holding((PreferenceGroup) item, key, listed);
        }
    }

    /** Search and the view switch stay ahead of the notice, which a tap acts on. */
    @Test
    public void aFreshScreenShowsTheNoticeBelowSearchAndTheViewSwitch() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PreferenceScreen screen = DownloadSettingsTest.pageIn(controller).getPreferenceScreen();
            assertEquals(SettingsHeader.KEY, screen.getPreference(0).getKey());
            assertEquals("hushgram_settings_search", screen.getPreference(1).getKey());
            assertEquals("hushgram_view_toggle", screen.getPreference(2).getKey());
            Preference notice = screen.getPreference(3);
            assertEquals(HushgramPreferenceFragment.SIGN_IN_NOTICE_KEY, notice.getKey());
            assertEquals("Before you sign in", String.valueOf(notice.getTitle()));
            String summary = String.valueOf(notice.getSummary());
            assertTrue(summary, summary.contains("sign-in"));
            assertTrue(summary, summary.startsWith("Nobody outside Meta knows what gets an account suspended."));
            assertTrue(summary, summary.contains("same signing key"));
            assertTrue(summary, summary.endsWith("keeps the sign-in you already have.\n\nTap to hide this."));
            assertTrue("a tap on it acts at once", ((HushgramPreferenceFragment.Row) notice).actsOnTap());
        }
    }

    /** A tap takes the notice off the screen at once, and it doesn't come back when the screen opens again. */
    @Test
    public void aTapHidesTheNoticeForGood() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PreferenceScreen screen = DownloadSettingsTest.pageIn(controller).getPreferenceScreen();
            Preference notice = screen.findPreference(HushgramPreferenceFragment.SIGN_IN_NOTICE_KEY);
            assertNotNull(notice);
            assertTrue(notice.getOnPreferenceClickListener().onPreferenceClick(notice));
            assertNull("still on screen after the tap", screen.findPreference(HushgramPreferenceFragment.SIGN_IN_NOTICE_KEY));
            assertTrue(Settings.SIGN_IN_NOTICE_HIDDEN.savedValue());
        }
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PreferenceScreen screen = DownloadSettingsTest.pageIn(controller).getPreferenceScreen();
            assertNull("back on a new screen", screen.findPreference(HushgramPreferenceFragment.SIGN_IN_NOTICE_KEY));
            assertFalse(HushgramPreferenceFragment.SIGN_IN_NOTICE_KEY.equals(screen.getPreference(1).getKey()));
        }
    }

    /** A pause makes every switch answer off, and that mustn't read as the notice never having been hidden. */
    @Test
    public void aPauseDoesntBringAHiddenNoticeBack() {
        Settings.SIGN_IN_NOTICE_HIDDEN.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PreferenceScreen screen = DownloadSettingsTest.pageIn(controller).getPreferenceScreen();
            assertNull(screen.findPreference(HushgramPreferenceFragment.SIGN_IN_NOTICE_KEY));
        }
    }

    @Test
    @Config(sdk = {28, 29, 30, 37})
    public void aFailedDismissalKeepsTheNoticeAndExplainsTheFailure() {
        org.robolectric.RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        BaseSettings.DEBUG.save(false);
        ShadowToast.reset();
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PreferenceScreen screen = DownloadSettingsTest.pageIn(controller).getPreferenceScreen();
            Preference notice = screen.findPreference(HushgramPreferenceFragment.SIGN_IN_NOTICE_KEY);
            assertNotNull(notice);
            try (FailingStore ignored = FailingStore.install(FailingStore.Fault.COMMIT_FALSE)) {
                assertTrue(notice.getOnPreferenceClickListener().onPreferenceClick(notice));
            }
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            assertFalse(Settings.SIGN_IN_NOTICE_HIDDEN.savedValue());
            assertSame("a refused dismissal must leave the retry target on screen", notice,
                    screen.findPreference(HushgramPreferenceFragment.SIGN_IN_NOTICE_KEY));
            assertEquals("Couldn't hide this notice. Try again.",
                    ShadowToast.getTextOfLatestToast());
        }
    }

    @Test
    @Config(sdk = {28, 29, 30, 37})
    public void aFailedDismissalDoesNotClaimAnUnprovenRollback() {
        org.robolectric.RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        BaseSettings.DEBUG.save(false);
        ShadowToast.reset();
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PreferenceScreen screen = DownloadSettingsTest.pageIn(controller).getPreferenceScreen();
            Preference notice = screen.findPreference(HushgramPreferenceFragment.SIGN_IN_NOTICE_KEY);
            assertNotNull(notice);
            try (FailingStore ignored = FailingStore.install(
                    FailingStore.Fault.COMMIT_THROWS_AFTER_LANDING, FailingStore.Fault.LOST)) {
                assertTrue(notice.getOnPreferenceClickListener().onPreferenceClick(notice));
            }
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            assertFalse("the scalar setting retained its previous live value", Settings.SIGN_IN_NOTICE_HIDDEN.savedValue());
            assertTrue("the injected commit landed and rollback did not", Setting.preferences
                    .getBoolean(Settings.SIGN_IN_NOTICE_HIDDEN.key, false));
            assertSame("the failed dismissal must leave a retry target", notice,
                    screen.findPreference(HushgramPreferenceFragment.SIGN_IN_NOTICE_KEY));
            assertEquals("Couldn't hide this notice. Try again.",
                    ShadowToast.getTextOfLatestToast());
        } finally {
            Setting.preferences.removeKey(Settings.SIGN_IN_NOTICE_HIDDEN.key);
        }
    }
}
