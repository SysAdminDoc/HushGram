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
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ListAdapter;

import java.util.ArrayList;
import java.util.List;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/**
 * Your account could get banned at the top of the settings until Got it takes it off for good, and
 * If your account gets suspended at the bottom, just above Support HushGram (Matt, 2026-12-03).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@SuppressWarnings("deprecation")
public class RiskNoticeTest {
    /** Two short sentences since the 2026-12-28 redesign; the whole warning moved to the dialog About opens. */
    private static final String SUMMARY = "Instagram can suspend or ban accounts that use changed apps like this one, "
            + "sometimes for good. Meta can see the switches with a red !, so leave those off if you're worried.";

    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After
    public void restore() {
        PatchFamily.inBuildForTests = null;
        ScreenColors.shown = null;
        PauseForTests.resume();
        Settings.CATEGORY_PAGES.resetToDefault();
        Settings.CATEGORY_OWN_PAGE.resetToDefault();
        Settings.CATEGORY_GRID.resetToDefault();
        Settings.RISK_NOTICE_DISMISSED.resetToDefault();
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(false);
    }

    /** Under the header, above Search, in words that need no tap, on a card of its own. */
    @Test
    public void aFreshScreenShowsTheNoticeUnderTheHeaderAboveSearch() throws Exception {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PreferenceScreen screen = DownloadSettingsTest.pageIn(controller).getPreferenceScreen();
            assertEquals(SettingsHeader.KEY, screen.getPreference(0).getKey());
            Preference notice = screen.getPreference(1);
            assertEquals(HushgramPreferenceFragment.RISK_NOTICE_KEY, notice.getKey());
            assertEquals("hushgram_settings_search", screen.getPreference(2).getKey());
            assertTrue("its own card", ScreenColors.opensCard(notice));
            assertTrue("its own card", ScreenColors.closesCard(notice));
            assertEquals("Your account could get banned", String.valueOf(notice.getTitle()));
            assertEquals(SUMMARY, String.valueOf(notice.getSummary()));
            assertFalse("the card itself is no button", notice.isSelectable());
            assertNull("a tap on its text does nothing", notice.getOnPreferenceClickListener());
            assertTrue("Got it is on it", notice instanceof HushgramPreferenceFragment.RiskNotice);
            assertFalse(notice.isPersistent());
        }
    }

    /**
     * Got it, under the text at the card's end, takes the notice off at once and on every later
     * open, as pages and as one long list. If your account gets suspended stays at the bottom.
     */
    @Test
    public void gotItTakesItOffForGood() throws Exception {
        Settings.CATEGORY_PAGES.save(true);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = opened(controller);
            PreferenceScreen screen = page.getPreferenceScreen();
            Preference notice = screen.findPreference(HushgramPreferenceFragment.RISK_NOTICE_KEY);
            View row = render(controller, page, notice);
            android.widget.TextView gotIt = row.findViewWithTag(HushgramPreferenceFragment.RiskNotice.GOT_IT);
            assertNotNull("Got it on the card", gotIt);
            assertEquals("Got it", gotIt.getText().toString());
            assertTrue(gotIt.isClickable());
            ListAdapter adapter = screen.getRootAdapter();
            int at = -1;
            for (int i = 0; i < adapter.getCount(); i++) if (adapter.getItem(i) == notice) at = i;
            assertSame("the list hands the card its own view back", row, adapter.getView(at, row, new FrameLayout(controller.get())));
            assertEquals("one Got it however often it binds", 1, tagged(row, HushgramPreferenceFragment.RiskNotice.GOT_IT));
            assertFalse("not dismissed before the tap", Settings.RISK_NOTICE_DISMISSED.savedValue());

            assertTrue(gotIt.performClick());
            ShadowLooper.idleMainLooper();
            assertTrue(Settings.RISK_NOTICE_DISMISSED.savedValue());
            assertNull("off the page at once", screen.findPreference(HushgramPreferenceFragment.RISK_NOTICE_KEY));
            assertEquals(SettingsHeader.KEY, screen.getPreference(0).getKey());
            assertEquals("Search moves up under the header", "hushgram_settings_search", screen.getPreference(1).getKey());
            assertNotNull("what to do if suspended stays", screen.findPreference(HushgramPreferenceFragment.SUSPENDED_KEY));
        }
        for (boolean pages : new boolean[]{true, false}) {
            Settings.CATEGORY_PAGES.save(pages);
            try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
                PreferenceScreen screen = opened(controller).getPreferenceScreen();
                assertEquals(pages + ": gone on the next open", -1, indexOf(screen, HushgramPreferenceFragment.RISK_NOTICE_KEY));
                assertEquals(pages + "", "hushgram_settings_search", screen.getPreference(1).getKey());
                assertNotNull(pages + "", screen.findPreference(HushgramPreferenceFragment.SUSPENDED_KEY));
            }
        }
    }

    /** See them, beside Got it, opens Settings Meta can see (#1094). */
    @Test
    public void seeThemOpensTheSwitchesMetaCanSee() throws Exception {
        PatchFamily.inBuildForTests = java.util.EnumSet.allOf(PatchFamily.class);
        Settings.CATEGORY_PAGES.save(true);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = opened(controller);
            PreferenceScreen screen = page.getPreferenceScreen();
            Preference notice = screen.findPreference(HushgramPreferenceFragment.RISK_NOTICE_KEY);
            View row = render(controller, page, notice);
            android.widget.TextView see = row.findViewWithTag(HushgramPreferenceFragment.RiskNotice.SEE_THEM);
            assertNotNull("See them on the card", see);
            assertEquals("See them", see.getText().toString());
            assertEquals(View.VISIBLE, see.getVisibility());
            assertEquals("one See them however often it binds", 1, tagged(row, HushgramPreferenceFragment.RiskNotice.SEE_THEM));
            assertNull(screen.findPreference(HushgramPreferenceFragment.META_SECTION_KEY));

            assertTrue(see.performClick());
            ShadowLooper.idleMainLooper();
            assertNotNull("the page opens", screen.findPreference(HushgramPreferenceFragment.META_SECTION_KEY));
            assertFalse("the notice stays until Got it", Settings.RISK_NOTICE_DISMISSED.savedValue());
        }
    }

    /**
     * D#966: after Got it, About still has the notice. A tap shows the same words again, and the notice stays off
     * the top. About has the row while the notice still shows too.
     */
    @Test
    public void aboutReadsTheNoticeAgainAfterGotIt() throws Exception {
        Settings.CATEGORY_PAGES.save(false);
        Settings.RISK_NOTICE_DISMISSED.save(true);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = opened(controller);
            PreferenceScreen screen = page.getPreferenceScreen();
            assertNull("the notice stays off the top", screen.findPreference(HushgramPreferenceFragment.RISK_NOTICE_KEY));
            Preference again = page.findPreference("hushgram_risk_notice_again");
            assertNotNull("About has a row for the notice", again);
            assertSame("in About", page.about, again.getParent());
            assertEquals("Your account could get banned", String.valueOf(again.getTitle()));
            assertEquals("Read the warning from the top of these settings again", String.valueOf(again.getSummary()));
            assertFalse(again.isPersistent());

            assertTrue(again.getOnPreferenceClickListener().onPreferenceClick(again));
            ShadowLooper.idleMainLooper();
            android.app.AlertDialog shown = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull("a tap shows the notice", shown);
            assertTrue(shown.isShowing());
            assertEquals("Your account could get banned", String.valueOf(shadowOf(shown).getTitle()));
            assertEquals("the whole warning", HushgramPreferenceFragment.riskText(), String.valueOf(shadowOf(shown).getMessage()));
            assertTrue("with the spare account tip the notice leaves out",
                    String.valueOf(shadowOf(shown).getMessage()).contains("try HushGram on a spare account first"));
            assertTrue("reading it again turns nothing back on", Settings.RISK_NOTICE_DISMISSED.savedValue());
            assertNull(screen.findPreference(HushgramPreferenceFragment.RISK_NOTICE_KEY));
        }
        Settings.RISK_NOTICE_DISMISSED.save(false);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = opened(controller);
            assertNotNull("the notice on top", page.getPreferenceScreen().findPreference(HushgramPreferenceFragment.RISK_NOTICE_KEY));
            assertNotNull("and About has it too", page.findPreference("hushgram_risk_notice_again"));
        }
    }

    /** It's there on every open, paused or not, until Got it: no switch or Pause takes it away. */
    @Test
    public void everyOpenShowsItPausedOrNot() throws Exception {
        for (boolean paused : new boolean[]{false, true}) {
            if (paused) PauseForTests.pause(HushgramPause.Reason.SWITCH);
            for (boolean pages : new boolean[]{true, false}) {
                Settings.CATEGORY_PAGES.save(pages);
                try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
                    PreferenceScreen screen = opened(controller).getPreferenceScreen();
                    assertEquals(paused + "/" + pages, 1, indexOf(screen, HushgramPreferenceFragment.RISK_NOTICE_KEY));
                }
            }
        }
    }

    /**
     * A search leaves it where it is, above the field, and scrolls it off: taking a row off above
     * the field moved the field mid-word and dropped a hardware keyboard's next key.
     */
    @Test
    public void aSearchKeepsItAboveTheField() throws Exception {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = opened(controller);
            PreferenceScreen screen = page.getPreferenceScreen();
            Preference notice = screen.findPreference(HushgramPreferenceFragment.RISK_NOTICE_KEY);
            page.searchSettings("feed");
            assertSame(notice, screen.getPreference(1));
            assertEquals("hushgram_settings_search", screen.getPreference(2).getKey());
            page.searchSettings("");
            assertSame(notice, screen.getPreference(1));
        }
    }

    /** A category's own page shows Search and its rows, nothing of the home page (#525); Back brings it again. */
    @Test
    public void aCategorysOwnPageLeavesItOffAndBackBringsIt() throws Exception {
        PatchFamily.inBuildForTests = java.util.EnumSet.of(PatchFamily.FOLLOWING_FEED);
        Settings.CATEGORY_PAGES.save(true);
        Settings.CATEGORY_OWN_PAGE.save(true);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = opened(controller);
            PreferenceScreen screen = page.getPreferenceScreen();
            Preference feed = categoryRow(screen, "Feed");
            assertTrue(feed.getOnPreferenceClickListener().onPreferenceClick(feed));
            ShadowLooper.idleMainLooper();
            assertNull(screen.findPreference(HushgramPreferenceFragment.RISK_NOTICE_KEY));
            // Matt, 2026-12-03: an opened page keeps Search and leaves the main page's top to it.
            assertNull("no header on the page", screen.findPreference(SettingsHeader.KEY));
            assertEquals("Search first", "hushgram_settings_search", screen.getPreference(0).getKey());
            assertTrue(page.closeCategory());
            ShadowLooper.idleMainLooper();
            assertEquals(1, indexOf(screen, HushgramPreferenceFragment.RISK_NOTICE_KEY));
        }
    }

    /** Its icon is the red "!" the switches Meta can see carry, so the two read as one. */
    @Test
    public void itLeadsWithTheRedMark() throws Exception {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = opened(controller);
            View row = render(controller, page, page.getPreferenceScreen().findPreference(HushgramPreferenceFragment.RISK_NOTICE_KEY));
            ImageView icon = row.findViewById(android.R.id.icon);
            assertTrue(icon.getDrawable() instanceof MetaSees.Bang);
            assertEquals(MetaSees.red(ScreenColors.current()), ((MetaSees.Bang) icon.getDrawable()).color());
            assertNull("no tint over the red", icon.getImageTintList());
            assertEquals(View.VISIBLE, icon.getVisibility());
        }
    }

    /**
     * #970, #984: the whole home page, with the categories as pages and as one long list. Export and
     * Import sit at the bottom, one card, moved there so each is on the page once.
     */
    @Test
    public void theHomePageRunsFromTheNoticeToSupport() throws Exception {
        for (boolean pages : new boolean[]{true, false}) {
            Settings.CATEGORY_PAGES.save(pages);
            try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
                PreferenceScreen screen = opened(controller).getPreferenceScreen();
                assertHomeOrder(screen, pages);
                assertOnceEach(screen, pages + "");
            }
        }
    }

    /**
     * A search finds them in Settings backup, where their words have always been, and ending it puts
     * them back at the bottom. Neither is ever listed twice.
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
            assertHomeOrder(screen, Settings.CATEGORY_PAGES.savedValue());
            assertOnceEach(screen, "after the search");
        }
    }

    /** #970: after two searches, so a search's ranking has moved their orders, the end puts them back. */
    @Test
    public void endingASecondSearchPutsThemBackAtTheBottom() throws Exception {
        Settings.CATEGORY_PAGES.save(true);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = opened(controller);
            PreferenceScreen screen = page.getPreferenceScreen();
            page.searchSettings("import");
            Preference imports = screen.findPreference(HushgramPreferenceFragment.IMPORT_ROW_KEY);
            assertNotNull("search finds Import", imports);
            assertTrue("in a category while searching", imports.getParent() instanceof PreferenceCategory);
            page.searchSettings("settings file");
            page.searchSettings("");
            assertHomeOrder(screen, true);
            assertOnceEach(screen, "after the search");
        }
    }

    /**
     * Settings backup's own page lists them in its order (Export, Date, Import), and the home page
     * keeps them off another category's page. Back puts them at the bottom again.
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
            assertEquals("hushgram_undo_configuration", group.getPreference(3).getKey());
            assertEquals("#1091", HushgramPreferenceFragment.RESET_ALL_ROW_KEY, group.getPreference(4).getKey());
            assertEquals(-1, indexOf(screen, HushgramPreferenceFragment.EXPORT_ROW_KEY));
            assertOnceEach(screen, "on its page");
            assertTrue("Back leaves the page", page.closeCategory());
            ShadowLooper.idleMainLooper();
            assertHomeOrder(screen, true);
            assertOnceEach(screen, "back home");

            Preference feed = categoryRow(screen, "Feed");
            assertTrue(feed.getOnPreferenceClickListener().onPreferenceClick(feed));
            ShadowLooper.idleMainLooper();
            assertNull("not on another category's page", screen.findPreference(HushgramPreferenceFragment.EXPORT_ROW_KEY));
            assertNull(screen.findPreference(HushgramPreferenceFragment.IMPORT_ROW_KEY));
            assertNotNull("still found for the lock and sync", page.findPreference(HushgramPreferenceFragment.EXPORT_ROW_KEY));
        }
    }

    /** Folded, a card of its own just above Support HushGram and under Import, saying what it holds. */
    @Test
    public void theSuspendedSectionSitsFoldedRightAboveSupport() throws Exception {
        Settings.CATEGORY_PAGES.save(true);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PreferenceScreen screen = opened(controller).getPreferenceScreen();
            int count = screen.getPreferenceCount();
            assertEquals(HushgramPreferenceFragment.SUPPORT_ROW_KEY, screen.getPreference(count - 1).getKey());
            HushgramPreferenceFragment.Heading section = suspended(screen);
            assertSame(section, screen.getPreference(count - 2));
            assertEquals(HushgramPreferenceFragment.IMPORT_ROW_KEY, screen.getPreference(count - 3).getKey());
            assertTrue("its own card", ScreenColors.opensCard(section));
            assertTrue("its own card", ScreenColors.closesCard(section));
            assertEquals("If your account gets suspended", String.valueOf(section.getTitle()));
            assertEquals("What to do and how to appeal", String.valueOf(section.getSummary()));
            assertTrue("a tap opens it", section.collapsible);
            assertFalse(section.expanded);
            assertEquals("folded, it lists nothing", 0, section.getPreferenceCount());
        }
    }

    /**
     * A tap opens it in place, on the home page, even with categories on pages of their own: its
     * steps and the help link, with Support HushGram still last. Another tap folds it.
     */
    @Test
    public void aTapOpensItInPlaceAndAnotherFoldsIt() throws Exception {
        for (boolean own : new boolean[]{true, false}) {
            Settings.CATEGORY_PAGES.save(true);
            Settings.CATEGORY_OWN_PAGE.save(own);
            try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
                HushgramPreferenceFragment page = opened(controller);
                PreferenceScreen screen = page.getPreferenceScreen();
                HushgramPreferenceFragment.Heading section = suspended(screen);
                assertTrue(section.getOnPreferenceClickListener().onPreferenceClick(section));
                ShadowLooper.idleMainLooper();
                assertTrue(own + ": open", section.expanded);
                assertSame(own + ": no page of its own", section, screen.findPreference(HushgramPreferenceFragment.SUSPENDED_KEY));
                assertEquals(own + "", HushgramPreferenceFragment.RISK_NOTICE_KEY, screen.getPreference(1).getKey());
                assertEquals(own + "", steps(), texts(section));
                Preference help = section.getPreference(5);
                assertEquals(HushgramPreferenceFragment.SUSPENDED_HELP_KEY, help.getKey());
                assertEquals("Open Instagram's help page", String.valueOf(help.getTitle()));
                assertEquals(HushgramPreferenceFragment.SUPPORT_ROW_KEY,
                        screen.getPreference(screen.getPreferenceCount() - 1).getKey());

                assertTrue(section.getOnPreferenceClickListener().onPreferenceClick(section));
                ShadowLooper.idleMainLooper();
                assertFalse(own + ": folded", section.expanded);
                assertEquals(0, section.getPreferenceCount());
            }
        }
    }

    /** As one long list, it's open like every section, above Support HushGram. */
    @Test
    public void theLongListShowsItOpen() throws Exception {
        Settings.CATEGORY_PAGES.save(false);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PreferenceScreen screen = opened(controller).getPreferenceScreen();
            HushgramPreferenceFragment.Heading section = suspended(screen);
            assertFalse(section.collapsible);
            assertEquals(steps(), texts(section));
            assertSame(section, screen.getPreference(screen.getPreferenceCount() - 2));
        }
    }

    /** The grid's tiles are the categories only: it stays a row of its own under them. */
    @Test
    public void theGridLeavesItARow() throws Exception {
        Settings.CATEGORY_PAGES.save(true);
        Settings.CATEGORY_GRID.save(true);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PreferenceScreen screen = opened(controller).getPreferenceScreen();
            HushgramPreferenceFragment.Heading section = suspended(screen);
            assertTrue(section.collapsible);
            assertSame(section, screen.getPreference(screen.getPreferenceCount() - 2));
        }
    }

    /** Words a person would look for all find it, with its rows. */
    @Test
    public void aSearchFindsItByTheWordsPeopleUse() throws Exception {
        Settings.CATEGORY_PAGES.save(true);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = opened(controller);
            PreferenceScreen screen = page.getPreferenceScreen();
            for (String words : new String[]{"suspended", "banned", "ban", "appeal", "disabled", "account help"}) {
                page.searchSettings(words);
                HushgramPreferenceFragment.Heading section =
                        (HushgramPreferenceFragment.Heading) screen.findPreference(HushgramPreferenceFragment.SUSPENDED_KEY);
                assertNotNull(words, section);
                assertEquals(words, steps(), texts(section));
                assertNull(words + ": no empty-search row", screen.findPreference("hushgram_settings_search_empty"));
            }
            page.searchSettings("selfie");
            HushgramPreferenceFragment.Heading section =
                    (HushgramPreferenceFragment.Heading) screen.findPreference(HushgramPreferenceFragment.SUSPENDED_KEY);
            assertNotNull(section);
            assertEquals("just the row that says it", 1, section.getPreferenceCount());
            // Shown alone, the row still says where to do the check, and that it's outside the patched app (#1208).
            String selfie = String.valueOf(section.getPreference(0).getSummary());
            assertTrue(selfie, selfie.contains("official Instagram app or a browser, not in HushGram"));
            assertTrue(selfie, selfie.contains("not a proven cause"));
            page.searchSettings("zzzz nothing");
            assertNull(screen.findPreference(HushgramPreferenceFragment.SUSPENDED_KEY));
            page.searchSettings("");
            assertEquals("a search doesn't open it", 0, suspended(screen).getPreferenceCount());
        }
    }

    /** The help link opens Instagram's appeal page in a browser task of its own, as Ko-fi does. */
    @Test
    public void theHelpLinkOpensInABrowserTask() throws Exception {
        Settings.CATEGORY_PAGES.save(false);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PreferenceScreen screen = opened(controller).getPreferenceScreen();
            Preference help = screen.findPreference(HushgramPreferenceFragment.SUSPENDED_HELP_KEY);
            assertNotNull(help);
            assertTrue(help.getOnPreferenceClickListener().onPreferenceClick(help));
            Intent started = shadowOf(RuntimeEnvironment.getApplication()).getNextStartedActivity();
            if (started == null) started = shadowOf(controller.get()).getNextStartedActivity();
            assertNotNull(started);
            assertEquals(Intent.ACTION_VIEW, started.getAction());
            assertEquals(Uri.parse("https://help.instagram.com/366993040048856"), started.getData());
            assertTrue(started.hasCategory(Intent.CATEGORY_BROWSABLE));
            assertTrue((started.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
        }
    }

    /** With no browser it says so, then shows the address, and Instagram keeps running. */
    @Test
    public void theHelpLinkWithNoBrowserShowsTheAddress() throws Exception {
        Settings.CATEGORY_PAGES.save(false);
        ShadowToast.reset();
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PreferenceScreen screen = opened(controller).getPreferenceScreen();
            shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true);
            Preference help = screen.findPreference(HushgramPreferenceFragment.SUSPENDED_HELP_KEY);
            assertTrue(help.getOnPreferenceClickListener().onPreferenceClick(help));
            ShadowLooper.idleMainLooper();
            assertEquals("the sentence, then the address", 2, ShadowToast.shownToastCount());
            assertTrue(ShadowToast.showedToast("No app can open this link."));
            assertEquals("help.instagram.com/366993040048856", ShadowToast.getTextOfLatestToast());
        }
    }

    /** A category's own page leaves it off, like Report a problem and Support HushGram. */
    @Test
    public void aCategorysOwnPageLeavesTheSectionOff() throws Exception {
        PatchFamily.inBuildForTests = java.util.EnumSet.of(PatchFamily.FOLLOWING_FEED);
        Settings.CATEGORY_PAGES.save(true);
        Settings.CATEGORY_OWN_PAGE.save(true);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            PreferenceScreen screen = opened(controller).getPreferenceScreen();
            Preference feed = categoryRow(screen, "Feed");
            assertTrue(feed.getOnPreferenceClickListener().onPreferenceClick(feed));
            ShadowLooper.idleMainLooper();
            assertNull(screen.findPreference(HushgramPreferenceFragment.SUSPENDED_KEY));
        }
    }

    private static List<String> steps() {
        return List.of(
                "Sign in at instagram.com in a browser or in the official Instagram app, and follow the steps on the "
                        + "suspension screen. The notice says how long you have to appeal, usually 180 days.",
                "If Instagram asks for a video selfie or a photo of your ID, do it in the official Instagram app or a "
                        + "browser, not in HushGram. The people behind piko, another Instagram mod, say every banned "
                        + "account they've seen did this check in the patched app. That's what they saw, not a proven cause.",
                "Don't make a new account while you wait, and ignore anyone who offers to get your account back for money.",
                "When you're back in, turn off the switches marked with a red ! if you'd rather not risk it again.",
                "To lower the risk from the start, try a spare account first. Installing updates over the top with the "
                        + "same signing key keeps Instagram's data and your sign-in, and on a rooted phone a Root Mount "
                        + "install keeps the sign-in you already have.",
                "help.instagram.com/366993040048856");
    }

    /** Each row's summary, in the order the section shows them. */
    private static List<String> texts(PreferenceGroup section) {
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < section.getPreferenceCount(); i++) texts.add(String.valueOf(section.getPreference(i).getSummary()));
        return texts;
    }

    private static HushgramPreferenceFragment.Heading suspended(PreferenceScreen screen) {
        Preference found = screen.findPreference(HushgramPreferenceFragment.SUSPENDED_KEY);
        assertTrue("on the page", found instanceof HushgramPreferenceFragment.Heading);
        return (HushgramPreferenceFragment.Heading) found;
    }

    private static View render(ActivityController<Activity> controller, HushgramPreferenceFragment page, Preference wanted) {
        ListAdapter adapter = page.getPreferenceScreen().getRootAdapter();
        for (int i = 0; i < adapter.getCount(); i++) {
            if (adapter.getItem(i) == wanted) return adapter.getView(i, null, new FrameLayout(controller.get()));
        }
        throw new AssertionError("not on the page: " + wanted.getTitle());
    }

    private static HushgramPreferenceFragment opened(ActivityController<Activity> controller) throws Exception {
        HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        return page;
    }

    /** How many views in [view], itself included, carry [tag]. */
    private static int tagged(View view, Object tag) {
        int count = tag.equals(view.getTag()) ? 1 : 0;
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) count += tagged(group.getChildAt(i), tag);
        }
        return count;
    }

    private static int indexOf(PreferenceGroup group, String key) {
        for (int i = 0; i < group.getPreferenceCount(); i++) if (key.equals(group.getPreference(i).getKey())) return i;
        return -1;
    }

    /**
     * The home page top to bottom (#970): the header, the notice, Search, then the categories, with
     * their first group's name over them as pages and the list switch over them as one long list.
     * At the bottom, Report a problem closes the last category's card, then the view switches' card
     * (as pages), Export and Import's, If your account gets suspended and Support HushGram.
     */
    private static void assertHomeOrder(PreferenceScreen screen, boolean pages) {
        String label = pages ? "pages" : "list";
        assertEquals(label, SettingsHeader.KEY, screen.getPreference(0).getKey());
        assertEquals(label, HushgramPreferenceFragment.RISK_NOTICE_KEY, screen.getPreference(1).getKey());
        assertEquals(label, "hushgram_settings_search", screen.getPreference(2).getKey());
        if (pages) {
            assertTrue(label + ": a group's name under Search", screen.getPreference(3) instanceof CategoryGroups.Label);
        } else {
            assertEquals(label + ": the list switch stays under Search", "hushgram_view_toggle", screen.getPreference(3).getKey());
        }
        assertEquals(label + ": the categories start right after", 4, firstCategory(screen));
        List<String> bottom = new ArrayList<>();
        for (int i = indexOf(screen, HushgramPreferenceFragment.REPORT_ROW_KEY); i >= 0 && i < screen.getPreferenceCount(); i++) {
            bottom.add(screen.getPreference(i).getKey());
        }
        List<String> expected = new ArrayList<>(List.of(HushgramPreferenceFragment.REPORT_ROW_KEY));
        if (pages) expected.addAll(List.of("hushgram_view_toggle", HushgramPreferenceFragment.GRID_TOGGLE_KEY));
        expected.addAll(List.of(HushgramPreferenceFragment.EXPORT_ROW_KEY, HushgramPreferenceFragment.IMPORT_ROW_KEY,
                HushgramPreferenceFragment.SUSPENDED_KEY, HushgramPreferenceFragment.SUPPORT_ROW_KEY));
        assertEquals(label + ": the bottom of the page", expected, bottom);
        Preference report = screen.findPreference(HushgramPreferenceFragment.REPORT_ROW_KEY);
        if (pages) assertFalse(label + ": Report a problem shares the last category's card", ScreenColors.opensCard(report));
        assertTrue(label + ": Report a problem closes its card", ScreenColors.closesCard(report));
        Preference export = screen.findPreference(HushgramPreferenceFragment.EXPORT_ROW_KEY);
        Preference imports = screen.findPreference(HushgramPreferenceFragment.IMPORT_ROW_KEY);
        assertTrue(label + ": Export opens their card", ScreenColors.opensCard(export));
        assertFalse(label + ": Import shares it", ScreenColors.closesCard(export));
        assertFalse(label + ": Import shares it", ScreenColors.opensCard(imports));
        assertTrue(label + ": Import closes their card", ScreenColors.closesCard(imports));
        if (pages) {
            Preference view = screen.findPreference("hushgram_view_toggle");
            Preference grid = screen.findPreference(HushgramPreferenceFragment.GRID_TOGGLE_KEY);
            assertTrue(label + ": the view switches open their own card", ScreenColors.opensCard(view));
            assertFalse(ScreenColors.closesCard(view));
            assertFalse(ScreenColors.opensCard(grid));
            assertTrue(ScreenColors.closesCard(grid));
        }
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
}
