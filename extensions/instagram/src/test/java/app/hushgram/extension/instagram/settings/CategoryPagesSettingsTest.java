/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.app.Dialog;
import android.os.Bundle;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;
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
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Categories expand on one screen, retain their choices, and return after search or recreation. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37}, qualifiers = "w320dp-h480dp-mdpi")
@SuppressWarnings("deprecation")
public class CategoryPagesSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;
    private SettingsDialog dialog;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.CATEGORY_PAGES.resetToDefault();
        // On to start (#650); most of these open categories in place, and the tests of own pages turn it on.
        Settings.CATEGORY_OWN_PAGE.save(false);
        // The classic page's order and category lines; BlackSettingsPageTest covers the black one.
        Settings.SETTINGS_BLACK_LOOK.save(false);
        Settings.START_ON_FOLLOWING.resetToDefault();
        Settings.ONLY_FOLLOWING.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS, PatchFamily.FOLLOWING_FEED,
                PatchFamily.NOTIFICATION_GROUPS);
    }

    @After public void close() throws Exception {
        if (dialog != null) dialog.dismissAllowingStateLoss();
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.CATEGORY_PAGES.resetToDefault();
        Settings.CATEGORY_OWN_PAGE.resetToDefault();
        Settings.SETTINGS_BLACK_LOOK.resetToDefault();
        Settings.START_ON_FOLLOWING.resetToDefault();
        Settings.ONLY_FOLLOWING.resetToDefault();
        Settings.LONG_PRESS_TO_ZOOM.resetToDefault();
        Settings.LONG_PRESS_ZOOM_STAYS_OPEN.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        SettingsEntry.onClosedByUser();
    }

    private void open() throws Exception {
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
    }

    /** Titles of sections with visible children, or of expandable headers, in screen order. */
    private List<String> shown(Class<? extends Preference> type) {
        PreferenceScreen screen = page.getPreferenceScreen();
        List<String> titles = new ArrayList<>();
        for (int i = 0; i < screen.getPreferenceCount(); i++) {
            Preference item = screen.getPreference(i);
            // Not a category: the section on a suspended account below them.
            if (HushgramPreferenceFragment.SUSPENDED_KEY.equals(item.getKey())) continue;
            boolean row = item instanceof HushgramPreferenceFragment.Heading
                    && ((HushgramPreferenceFragment.Heading) item).collapsible;
            if (type == PreferenceCategory.class ? item instanceof PreferenceCategory
                    && ((PreferenceCategory) item).getPreferenceCount() > 0 : row) {
                titles.add(String.valueOf(item.getTitle()));
            }
        }
        return titles;
    }

    private HushgramPreferenceFragment.Heading categoryRow(String title) {
        PreferenceScreen screen = page.getPreferenceScreen();
        for (int i = 0; i < screen.getPreferenceCount(); i++) {
            Preference item = screen.getPreference(i);
            if (item.getKey() != null && item.getKey().startsWith(HushgramPreferenceFragment.CATEGORY_ROW_KEY)
                    && title.contentEquals(item.getTitle())) return (HushgramPreferenceFragment.Heading) item;
        }
        throw new AssertionError("no row for " + title + " in " + shown(Preference.class));
    }

    private void tap(Preference row) {
        assertTrue(row.getOnPreferenceClickListener().onPreferenceClick(row));
        ShadowLooper.idleMainLooper();
    }

    private int positionOf(Preference preference) {
        ListAdapter adapter = page.getPreferenceScreen().getRootAdapter();
        for (int i = 0; i < adapter.getCount(); i++) {
            if (adapter.getItem(i) == preference) return i;
        }
        throw new AssertionError("no visible row for " + preference.getTitle());
    }

    private TextView toolbarTitleView() {
        LinearLayout bar = (LinearLayout) ((LinearLayout) dialog.getView()).getChildAt(0);
        return (TextView) bar.getChildAt(1);
    }

    /** The name the bar shows: the search's title, or the main page's own name beside Back. */
    private String toolbarTitle() {
        if (toolbarTitleView().getVisibility() == View.VISIBLE) return toolbarTitleView().getText().toString();
        LinearLayout bar = (LinearLayout) ((LinearLayout) dialog.getView()).getChildAt(0);
        TextView name = bar.findViewWithTag(SettingsHeader.NAME);
        return name != null && name.isShown() ? name.getText().toString() : "";
    }

    /**
     * The name a category's own page shows. Since the redesign (#970) the page's hero says it, and
     * HushGram's name, like its header and the risk notice, stays on the main page: the bar over a
     * page shows no name (Matt, 2026-12-03), so this checks the bar too.
     */
    private String pageName() {
        assertNotEquals("no HushGram name over a page", View.VISIBLE, toolbarTitleView().getVisibility());
        PreferenceScreen screen = page.getPreferenceScreen();
        List<String> heroes = new ArrayList<>();
        for (int i = 0; i < screen.getPreferenceCount(); i++) {
            Preference item = screen.getPreference(i);
            if (item instanceof HushgramPreferenceFragment.Heading && ((HushgramPreferenceFragment.Heading) item).hero) {
                heroes.add(String.valueOf(item.getTitle()));
            }
        }
        assertEquals("one hero on the page: " + heroes, 1, heroes.size());
        return heroes.get(0);
    }

    private void openDialog() throws Exception {
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        dialog = new SettingsDialog();
        dialog.show(controller.get().getFragmentManager(), "category_pages");
        controller.get().getFragmentManager().executePendingTransactions();
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        page = (HushgramPreferenceFragment) dialog.getChildFragmentManager()
                .findFragmentById(SettingsDialog.CONTAINER_ID);
        layoutPage();
    }

    private void layoutPage() {
        // PreferenceGroupAdapter applies hierarchy changes on its next main-thread turn.
        ShadowLooper.idleMainLooper();
        // Lay out the actual dialog viewport. Measuring only its child page at a different
        // height lets the attached window's next traversal undo the scroll under test.
        View root = dialog.getView();
        float density = root.getResources().getDisplayMetrics().density;
        int width = Math.round(320 * density), height = Math.round(480 * density);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        ShadowLooper.idleMainLooper();
    }

    @Test public void categoriesStartCollapsedWithSearchAndTheListOptionFirst() throws Exception {
        open();
        SwitchPreference pages = (SwitchPreference) page.findPreference(Settings.CATEGORY_PAGES.key);
        assertNotNull(pages);
        assertEquals("Expandable categories", pages.getTitle().toString());
        assertTrue(pages.isChecked());
        assertTrue(shown(Preference.class).contains("Feed"));
        assertFalse(categoryRow("Feed").expanded);
        assertEquals(0, categoryRow("Feed").getPreferenceCount());
        // #970: the header leads the page in every look, then Search; the view switches sit at the bottom.
        assertEquals(SettingsHeader.KEY, page.getPreferenceScreen().getPreference(0).getKey());
        assertEquals("hushgram_settings_search", page.getPreferenceScreen().getPreference(1).getKey());
        assertViewSwitchesUnderReport();
    }

    /** #970: with the categories as pages, the view switches' card follows Report a problem, near the bottom. */
    private void assertViewSwitchesUnderReport() {
        PreferenceScreen screen = page.getPreferenceScreen();
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < screen.getPreferenceCount(); i++) keys.add(screen.getPreference(i).getKey());
        int report = keys.indexOf(HushgramPreferenceFragment.REPORT_ROW_KEY);
        assertTrue(keys.toString(), report > 2);
        assertEquals(keys.toString(), "hushgram_view_toggle", keys.get(report + 1));
        assertEquals(keys.toString(), HushgramPreferenceFragment.GRID_TOGGLE_KEY, keys.get(report + 2));
        assertEquals("Support HushGram stays last", HushgramPreferenceFragment.SUPPORT_ROW_KEY, keys.get(keys.size() - 1));
    }

    @Test @Config(qualifiers = "zh-rTW-w320dp-h480dp-mdpi")
    public void traditionalChineseReachesTheSettingsCategoryAndBoundSwitch() throws Exception {
        Settings.CATEGORY_PAGES.save(false);
        Settings.HIDE_ADS.save(false);
        try {
            open();
            SwitchPreference ads = (SwitchPreference) page.findPreference(Settings.HIDE_ADS.key);
            assertNotNull(ads);
            assertEquals("廣告與隱私", ads.getParent().getTitle().toString());
            assertEquals("隱藏廣告", ads.getTitle().toString());
            assertFalse(ads.isChecked());

            ListAdapter adapter = page.getPreferenceScreen().getRootAdapter();
            View bound = null;
            for (int i = 0; i < adapter.getCount(); i++) {
                if (adapter.getItem(i) == ads) bound = adapter.getView(i, null, new FrameLayout(controller.get()));
            }
            assertNotNull("the real settings adapter bound the translated switch", bound);
            assertEquals("隱藏廣告", ((TextView) bound.findViewById(android.R.id.title)).getText().toString());
            assertEquals("隱藏贊助貼文、Reels、限時動態和留言中的廣告，原本顯示廣告的位置不會留下空白。",
                    ((TextView) bound.findViewById(android.R.id.summary)).getText().toString());
            ads.setChecked(true);
            assertTrue(Settings.HIDE_ADS.get());
        } finally {
            Settings.HIDE_ADS.resetToDefault();
        }
    }

    @Test public void theTopButtonSwitchesBetweenListAndCategories() throws Exception {
        open();
        HushgramPreferenceFragment.Heading feed = categoryRow("Feed");
        HushgramPreferenceFragment.Heading ads = categoryRow("Ads and privacy");
        tap(feed);
        Preference following = page.findPreference(Settings.START_ON_FOLLOWING.key);
        Preference button = page.findPreference("hushgram_view_toggle");
        assertEquals("Show all settings as a list", button.getTitle().toString());
        tap(button);
        assertFalse(Settings.CATEGORY_PAGES.savedValue());
        assertEquals("Show settings by category", button.getTitle().toString());
        assertSame("the long list keeps the way back under the header and Search (#970)", button,
                page.getPreferenceScreen().getPreference(2));
        assertTrue(shown(Preference.class).isEmpty());
        assertTrue(shown(PreferenceCategory.class).containsAll(
                List.of("Settings entry", "Ads and privacy", "Feed", "Notifications", "Pause and diagnostics")));
        assertFalse(feed.collapsible);
        assertSame(following, page.getPreferenceScreen().findPreference(Settings.START_ON_FOLLOWING.key));
        // The switch the long list shows says the same as the button did, so a tap on it changes the view.
        SwitchPreference pages = (SwitchPreference) page.findPreference(Settings.CATEGORY_PAGES.key);
        assertSame(pages, page.getPreferenceScreen().findPreference(Settings.CATEGORY_PAGES.key));
        assertFalse(pages.isChecked());
        tap(button);
        assertTrue(Settings.CATEGORY_PAGES.savedValue());
        assertTrue(shown(Preference.class).contains("Feed"));
        assertTrue(pages.isChecked());
        assertSame(feed, categoryRow("Feed"));
        assertTrue(feed.expanded);
        assertSame(following, page.getPreferenceScreen().findPreference(Settings.START_ON_FOLLOWING.key));
        assertFalse(ads.expanded);
        assertEquals(0, ads.getPreferenceCount());
        // #970: back on the categories, it sits at the bottom again, under Report a problem.
        assertViewSwitchesUnderReport();
        assertSame(button, page.getPreferenceScreen().findPreference("hushgram_view_toggle"));
    }

    @Test public void offTheCategoriesStayOneList() throws Exception {
        Settings.CATEGORY_PAGES.save(false);
        open();
        assertTrue(shown(Preference.class).isEmpty());
        assertTrue(shown(PreferenceCategory.class).containsAll(
                List.of("Settings entry", "Ads and privacy", "Feed", "Notifications", "Pause and diagnostics")));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.CATEGORY_PAGES.key));
    }

    /** Everyday controls lead; Settings entry and the upkeep sections follow them, About last. */
    @Test public void settingsAccessAndUpkeepComeAfterTheEverydayControls() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        Settings.CATEGORY_PAGES.save(true);
        open();
        List<String> categories = shown(Preference.class);
        assertEquals(categories.toString(), "Ads and privacy", categories.get(0));
        int entry = categories.indexOf("Settings entry");
        for (String everyday : List.of("Feed", "Messages", "Notifications", "Downloads", "Battery", "Version warnings")) {
            assertTrue(everyday + " before Settings entry: " + categories, categories.indexOf(everyday) >= 0
                    && categories.indexOf(everyday) < entry);
        }
        assertEquals(categories.toString(), List.of("Settings entry", "Set when you patched", "Settings backup",
                "Pause and diagnostics", "About"), categories.subList(entry, categories.size()));
        // #970: the header leads the page in every look, then Search; the view switches sit at the bottom.
        assertEquals(SettingsHeader.KEY, page.getPreferenceScreen().getPreference(0).getKey());
        assertEquals("hushgram_settings_search", page.getPreferenceScreen().getPreference(1).getKey());
        assertViewSwitchesUnderReport();
    }

    @Test public void onTheCategoriesAreListedWithPauseFoldedLikeTheRest() throws Exception {
        Settings.CATEGORY_PAGES.save(true);
        open();
        List<String> rows = shown(Preference.class);
        assertTrue(rows.toString(), rows.containsAll(List.of("Settings entry", "Ads and privacy", "Feed", "Notifications",
                "Pause and diagnostics")));
        assertEquals("nothing opens by itself while HushGram runs normally", List.of(), shown(PreferenceCategory.class));
        assertNull(page.getPreferenceScreen().findPreference(BaseSettings.DEBUG.key));
        assertTrue(categoryRow("Pause and diagnostics").getSummary().toString().contains("Pause HushGram"));
        assertTrue(categoryRow("Ads and privacy").getSummary().toString().contains("Hide ads"));
        // Rows off the screen are still the page's own, for syncing and saved choices.
        assertNotNull(page.findPreference(Settings.HIDE_ADS.key));
    }

    @Test public void eachHeaderExpandsItsSettingsBelowItAndCollapsesIndependently() throws Exception {
        open();
        PreferenceScreen screen = page.getPreferenceScreen();
        List<String> headers = shown(Preference.class);
        HushgramPreferenceFragment.Heading feed = categoryRow("Feed");
        HushgramPreferenceFragment.Heading ads = categoryRow("Ads and privacy");
        Preference following = page.findPreference(Settings.START_ON_FOLLOWING.key);
        Preference hideAds = page.findPreference(Settings.HIDE_ADS.key);
        tap(feed);
        assertSame(screen, page.getPreferenceScreen());
        assertTrue(feed.expanded);
        assertSame(feed, following.getParent());
        assertEquals(positionOf(feed) + 1, positionOf(feed.getPreference(0)));
        assertEquals(headers, shown(Preference.class));
        assertEquals(List.of("Feed"), shown(PreferenceCategory.class));

        tap(ads);
        assertTrue(feed.expanded);
        assertTrue(ads.expanded);
        assertSame(ads, hideAds.getParent());
        assertEquals(positionOf(ads) + 1, positionOf(ads.getPreference(0)));
        assertEquals(headers, shown(Preference.class));

        tap(feed);
        assertFalse(feed.expanded);
        assertEquals(0, feed.getPreferenceCount());
        assertNull(screen.findPreference(Settings.START_ON_FOLLOWING.key));
        assertSame(following, page.findPreference(Settings.START_ON_FOLLOWING.key));
        assertTrue(ads.expanded);
        assertSame(hideAds, screen.findPreference(Settings.HIDE_ADS.key));
        assertFalse("expanded categories add no Back level", page.closeCategory());

        tap(feed);
        assertSame(following, screen.findPreference(Settings.START_ON_FOLLOWING.key));
        assertEquals(headers, shown(Preference.class));
    }

    @Test public void collapsedRowsKeepTheirSavedChoicesAndParentAvailability() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS, PatchFamily.FOLLOWING_FEED,
                PatchFamily.NOTIFICATION_GROUPS, PatchFamily.LONG_PRESS_ZOOM);
        Settings.LONG_PRESS_TO_ZOOM.save(true);
        open();
        HushgramPreferenceFragment.Heading feed = categoryRow("Feed");
        tap(feed);
        SwitchPreference parent = (SwitchPreference) page.findPreference(Settings.LONG_PRESS_TO_ZOOM.key);
        SwitchPreference child = (SwitchPreference) page.findPreference(Settings.LONG_PRESS_ZOOM_STAYS_OPEN.key);
        assertTrue("an expanded heading must not disable its children", parent.isEnabled());
        assertTrue(child.isEnabled());
        child.setChecked(true);
        assertTrue(Settings.LONG_PRESS_ZOOM_STAYS_OPEN.savedValue());

        tap(feed);
        Settings.LONG_PRESS_TO_ZOOM.save(false);
        ShadowLooper.idleMainLooper();
        assertSame(child, page.findPreference(Settings.LONG_PRESS_ZOOM_STAYS_OPEN.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.LONG_PRESS_ZOOM_STAYS_OPEN.key));
        tap(feed);
        assertSame(parent, page.getPreferenceScreen().findPreference(Settings.LONG_PRESS_TO_ZOOM.key));
        assertSame(child, page.getPreferenceScreen().findPreference(Settings.LONG_PRESS_ZOOM_STAYS_OPEN.key));
        assertTrue(parent.isEnabled());
        assertFalse(parent.isChecked());
        assertFalse(child.isEnabled());
        assertTrue(child.isChecked());
        assertTrue(Settings.LONG_PRESS_ZOOM_STAYS_OPEN.savedValue());
    }

    @Test public void expansionKeepsTheRiskNoticeAndNavigationOnTheMainScreen() throws Exception {
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        Settings.CATEGORY_PAGES.save(true);
        open();
        PreferenceScreen screen = page.getPreferenceScreen();
        Preference notice = screen.findPreference(HushgramPreferenceFragment.RISK_NOTICE_KEY);
        assertNotNull(notice);
        tap(categoryRow("Feed"));
        assertSame("expansion keeps the notice attached", notice,
                screen.findPreference(HushgramPreferenceFragment.RISK_NOTICE_KEY));
        // #970: the header leads the page in every look, the notice follows it, then Search; the
        // view switches share one card near the bottom.
        assertEquals("the header leads the page", SettingsHeader.KEY, screen.getPreference(0).getKey());
        assertEquals("the notice follows it", HushgramPreferenceFragment.RISK_NOTICE_KEY,
                screen.getPreference(1).getKey());
        assertEquals("Search follows the notice", "hushgram_settings_search", screen.getPreference(2).getKey());
        assertViewSwitchesUnderReport();

        assertNull("nothing on it takes a tap", notice.getOnPreferenceClickListener());
        assertFalse(notice.isSelectable());
        tap(categoryRow("Feed"));
        assertSame("folding keeps it too", notice, screen.findPreference(HushgramPreferenceFragment.RISK_NOTICE_KEY));
    }

    @Test public void searchRevealsCollapsedMatchesThenRestoresEveryExpansion() throws Exception {
        Settings.CATEGORY_PAGES.save(true);
        open();
        tap(categoryRow("Feed"));
        tap(categoryRow("Notifications"));
        List<String> headers = shown(Preference.class);
        Preference feed = categoryRow("Feed");
        Preference ads = page.findPreference(Settings.HIDE_ADS.key);
        page.searchSettings("Hide ads");
        assertTrue(shown(PreferenceCategory.class).contains("Ads and privacy"));
        assertFalse(shown(PreferenceCategory.class).contains("Feed"));
        assertTrue(shown(Preference.class).isEmpty());
        assertSame(ads, page.getPreferenceScreen().findPreference(Settings.HIDE_ADS.key));

        page.searchSettings("");
        assertEquals(List.of("Feed", "Notifications"), shown(PreferenceCategory.class));
        assertEquals(headers, shown(Preference.class));
        assertSame(feed, categoryRow("Feed"));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_ADS.key));
        assertSame(ads, page.findPreference(Settings.HIDE_ADS.key));
        assertFalse(categoryRow("Ads and privacy").expanded);
    }

    @Test public void expansionAndSearchKeepTheSameLiveInput() throws Exception {
        openDialog();
        page.openSearch();
        layoutPage();
        EditText input = page.getView().findViewWithTag("hushgram-settings-search");
        tap(categoryRow("Feed"));
        layoutPage();
        assertNotNull(page.getPreferenceScreen().findPreference("hushgram_settings_search"));
        assertNotNull(input);
        assertSame(input, page.getView().findViewWithTag("hushgram-settings-search"));
        assertEquals("HushGram", toolbarTitle());
        assertTrue(input.isShown());
        assertEquals("Search settings", input.getContentDescription());
        touchMode(input, true);
        assertTrue(input.requestFocus());
        layoutPage();
        input.setText("Hide ads");
        layoutPage();
        assertSame("typing keeps the live input", input,
                page.getView().findViewWithTag("hushgram-settings-search"));
        assertTrue(input.hasFocus());
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_ADS.key));
        assertFalse(shown(PreferenceCategory.class).contains("Feed"));
        assertTrue("a search shows the descriptions it matched (#130)", DescriptionInfo.searching);
        input.setText("");
        layoutPage();
        assertFalse(DescriptionInfo.searching);
        assertEquals(List.of("Feed"), shown(PreferenceCategory.class));
        assertSame(input, page.getView().findViewWithTag("hushgram-settings-search"));
        assertTrue(input.hasFocus());
        assertEquals("HushGram", toolbarTitle());
    }

    @Test public void backClearsSearchWithoutCollapsingTheExpandedSections() throws Exception {
        openDialog();
        tap(categoryRow("Feed"));
        tap(categoryRow("Notifications"));
        page.openSearch();
        layoutPage();
        EditText input = page.getView().findViewWithTag("hushgram-settings-search");
        assertNotNull(input);
        touchMode(input, true);
        assertTrue(input.requestFocus());
        layoutPage();
        input.setText("Hide ads");
        layoutPage();
        assertTrue(shown(PreferenceCategory.class).contains("Ads and privacy"));

        assertTrue("Back ends the search", page.closeCategory());
        layoutPage();
        assertEquals(List.of("Feed", "Notifications"), shown(PreferenceCategory.class));
        input = page.getView().findViewWithTag("hushgram-settings-search");
        assertNotNull(input);
        assertEquals("", input.getText().toString());
        assertEquals("HushGram", toolbarTitle());
        assertFalse("the next Back closes settings", page.closeCategory());
        assertTrue(categoryRow("Feed").expanded);
        assertTrue(categoryRow("Notifications").expanded);

        tap(categoryRow("Feed"));
        tap(categoryRow("Notifications"));
        page.searchSettings("Hide ads");
        layoutPage();
        assertFalse("the search took the category rows off", shown(Preference.class).contains("Feed"));
        assertTrue("Back ends a search started from the list too", page.closeCategory());
        layoutPage();
        assertTrue(shown(Preference.class).contains("Feed"));
        assertFalse("and the Back after it closes settings", page.closeCategory());
    }

    /**
     * The list keeps more than one view of Search. Back cleared the one it found, and the view the
     * list brought back still showed the old words over the cleared list (S25, 2026-12-03).
     */
    @Test public void backClearsEveryViewOfTheSearchField() throws Exception {
        openDialog();
        page.openSearch();
        layoutPage();
        EditText input = page.getView().findViewWithTag("hushgram-settings-search");
        touchMode(input, true);
        assertTrue(input.requestFocus());
        layoutPage();
        input.setText("Hide ads");
        layoutPage();
        assertTrue(DescriptionInfo.searching);
        ListView list = page.getView().findViewById(android.R.id.list);
        ListAdapter adapter = page.getPreferenceScreen().getRootAdapter();
        int at = positionOf(page.getPreferenceScreen().findPreference("hushgram_settings_search"));
        View other = adapter.getView(at, null, list);
        EditText otherField = other.findViewWithTag("hushgram-settings-search");
        assertEquals("a second view shows the search too", "Hide ads", otherField.getText().toString());

        assertTrue("Back ends the search", page.closeCategory());
        layoutPage();
        adapter = page.getPreferenceScreen().getRootAdapter();
        at = positionOf(page.getPreferenceScreen().findPreference("hushgram_settings_search"));
        View back = adapter.getView(at, other, list);
        EditText shownField = back.findViewWithTag("hushgram-settings-search");
        assertEquals("the view the list brings back is cleared", "", shownField.getText().toString());
        assertFalse("putting the cleared search back starts no search", DescriptionInfo.searching);
        assertTrue(shown(Preference.class).contains("Feed"));
        assertFalse("nothing left to clear, so Back closes settings", page.closeCategory());
    }

    @Test public void aLaterHeaderKeepsItsViewportWhenExpandedAndCollapsedOutsideTouchMode() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        openDialog();
        touchMode(page.getView(), false);
        List<String> categories = shown(Preference.class);
        assertEquals(25, categories.size());
        HushgramPreferenceFragment.Heading header = categoryRow(categories.get(categories.size() / 2));
        ListView list = page.getView().findViewById(android.R.id.list);
        list.setSelectionFromTop(positionOf(header), -8);
        layoutPage();
        assertTrue("the test must start below Search", list.getFirstVisiblePosition() > 0);
        assertSame(header, list.getItemAtPosition(list.getFirstVisiblePosition()));
        int top = list.getChildAt(0).getTop() - list.getPaddingTop();
        for (boolean expanded : new boolean[]{true, false}) {
            int position = positionOf(header);
            View row = list.getChildAt(position - list.getFirstVisiblePosition());
            assertNotNull("the header must be visible for its tap", row);
            assertTrue(list.performItemClick(row, position, list.getItemIdAtPosition(position)));
            layoutPage();
            assertEquals(expanded, header.expanded);
            assertSame("the tapped header remains the viewport anchor", header,
                    list.getItemAtPosition(list.getFirstVisiblePosition()));
            assertEquals(top, list.getChildAt(0).getTop() - list.getPaddingTop());
            assertEquals(categories, shown(Preference.class));
            assertEquals("HushGram", toolbarTitle());
        }
    }

    /**
     * The two views that hold the focus for touch aren't stops under a keyboard. Left focusable, the
     * screen's root took the focus a field gave up, the arrows couldn't leave it, and its focus
     * highlight grayed the whole screen (S25, 2026-10-13).
     */
    @Test public void aKeyboardNeverLandsOnTheViewsThatHoldFocusForTouch() throws Exception {
        openDialog();
        layoutPage();
        View root = dialog.getView();
        View body = page.getView();
        ListView list = body.findViewById(android.R.id.list);
        touchMode(body, true);
        assertTrue(root.isFocusableInTouchMode());
        assertTrue(body.isFocusableInTouchMode());
        assertFalse(root.getDefaultFocusHighlightEnabled());
        assertFalse(body.getDefaultFocusHighlightEnabled());
        assertTrue("touch keeps the focus off the rows: " + root.findFocus(), body.requestFocus() && body.isFocused());

        touchMode(body, false);
        assertFalse(root.isFocusable());
        assertFalse(body.isFocusable());
        assertTrue("the focus a rest gives up goes to the rows: " + root.findFocus(), list.hasFocus());

        page.openSearch();
        layoutPage();
        EditText input = body.findViewWithTag("hushgram-settings-search");
        assertNotNull(input);
        assertTrue(input.requestFocus());
        input.clearFocus();
        assertTrue("a field giving its focus up lands in the rows: " + root.findFocus(), list.hasFocus());

        tap(categoryRow("Feed"));
        layoutPage();
        assertFalse(body.isFocusable());
        assertTrue("expansion by keyboard keeps focus in the rows: " + root.findFocus(), list.hasFocus());

        touchMode(body, true);
        assertTrue(root.isFocusableInTouchMode());
        assertTrue(body.isFocusableInTouchMode());
    }

    /**
     * Under a keyboard the list's selection takes the focus, and a category's own page starts with
     * Search, so opening one put the cursor in the field and TalkBack spoke Search first (API 28
     * emulator, 2026-11-14). A row of the page takes it, the page still shows from its top, and a
     * tap on Search still focuses it.
     */
    @Test public void aCategorysOwnPageKeepsTheFocusOffSearchUnderAKeyboard() throws Exception {
        Settings.CATEGORY_OWN_PAGE.save(true);
        openDialog();
        View root = dialog.getView();
        View body = page.getView();
        ListView list = body.findViewById(android.R.id.list);
        touchMode(body, false);
        List<View> focused = new ArrayList<>();
        StringBuilder how = new StringBuilder();
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> {
            focused.add(now);
            if (searchField(now) && how.length() == 0) {
                for (StackTraceElement at : new Throwable().getStackTrace()) {
                    if (at.getClassName().startsWith("org.junit")) break;
                    if (!at.getClassName().startsWith("java.") && !at.getClassName().startsWith("jdk.")
                            && !at.getClassName().startsWith("org.robolectric")) how.append("\n  ").append(at);
                }
            }
        });
        tap(categoryRow("Feed"));
        layoutPage();
        assertEquals(List.of("Feed"), shown(PreferenceCategory.class));
        Preference field = page.getPreferenceScreen().findPreference("hushgram_settings_search");
        assertEquals("Search leads the page", 0, positionOf(field));
        for (View view : focused) assertFalse("Search took the focus on the way in: " + focused + how, searchField(view));
        View focus = root.findFocus();
        assertTrue("the focus stays in the rows: " + focus, list.hasFocus());
        assertFalse("Search holds no focus: " + focus, searchField(focus));
        assertTrue("a row of the page holds the selection: " + list.getSelectedItemPosition(),
                list.getSelectedItemPosition() > 0);
        assertNotSame(field, list.getSelectedItem());
        assertEquals("the page shows from its top", 0, list.getFirstVisiblePosition());
        assertEquals(list.getPaddingTop(), list.getChildAt(0).getTop());

        touchMode(body, true);
        // On a category page Search waits folded until the bar's search button opens it (2026-12-28).
        page.openSearch();
        layoutPage();
        EditText input = body.findViewWithTag("hushgram-settings-search");
        assertNotNull(input);
        assertTrue("a tap on Search still focuses it", input.requestFocus());
        layoutPage();
        assertTrue("and it keeps it: " + root.findFocus(), searchField(root.findFocus()));
    }

    private static boolean searchField(View view) {
        return view != null && "hushgram-settings-search".equals(view.getTag());
    }

    /**
     * A search that starts brings its field to the top of the list. Under the status card and the
     * sign-in notice it sat two thirds down a phone's screen, so the matches came up behind the
     * keyboard (S25, 2026-10-13).
     */
    @Test public void startingASearchBringsItsFieldToTheTopOfTheList() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        openDialog();
        page.openSearch();
        layoutPage();
        ListView list = page.getView().findViewById(android.R.id.list);
        EditText input = page.getView().findViewWithTag("hushgram-settings-search");
        assertNotNull(input);
        touchMode(input, true);
        assertTrue(input.requestFocus());
        input.setText("hide");
        layoutPage();
        Preference field = page.getPreferenceScreen().findPreference("hushgram_settings_search");
        int at = -1;
        for (int i = 0; i < list.getAdapter().getCount(); i++) if (list.getAdapter().getItem(i) == field) at = i;
        // #970: the header stays over it in every look, so no row above the field comes or goes mid-word.
        assertEquals("Search stays right under the header while typing", 1, at);
        assertEquals(at, list.getFirstVisiblePosition());
        assertEquals(list.getPaddingTop(), list.getChildAt(0).getTop());
        assertTrue("moving the list lost typing focus: " + page.getView().findFocus(), input.hasFocus());

        list.setSelectionFromTop(0, 0);
        layoutPage();
        input.setText("hide s");
        layoutPage();
        assertEquals("typing on leaves the list where the reader put it", 0, list.getFirstVisiblePosition());
    }

    private static void touchMode(View view, boolean value) {
        Object root = org.robolectric.util.ReflectionHelpers.callInstanceMethod(view, "getViewRootImpl");
        assertNotNull("The test must change the attached window's touch mode", root);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(root, "ensureTouchMode",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(boolean.class, value));
        assertEquals(value, view.isInTouchMode());
    }

    /**
     * As the page's first row, Restart now was two screens above a switch far down the Tab bar page,
     * and putting it in moved the rows under the finger (S25, 2026-10-13). It's the screen's bar
     * under the page now: in view wherever the page is scrolled, and no row goes in or out.
     */
    @Test public void aPendingRestartShowsItsBarBelowTheListAndMovesNoRow() throws Exception {
        openDialog();
        Preference homeControl = page.getPreferenceScreen().findPreference("hushgram_view_toggle");
        View bar = dialog.getView().findViewById(SettingsDialog.RESTART_ID);
        tap(categoryRow("Feed"));
        layoutPage();
        assertSame(page.getPreferenceScreen(), homeControl.getParent());
        assertEquals("nothing waits on a restart yet", View.GONE, bar.getVisibility());
        ListView list = page.getView().findViewById(android.R.id.list);
        int rows = list.getAdapter().getCount();
        SwitchPreference following = (SwitchPreference) page.findPreference(Settings.START_ON_FOLLOWING.key);
        boolean before = following.isChecked();
        following.setChecked(!before);
        layoutPage();
        assertEquals("the bar offers the restart", View.VISIBLE, bar.getVisibility());
        assertTrue(bar.isClickable());
        assertEquals("Tap to apply changes", ((android.widget.TextView) bar).getText().toString());
        assertTrue("under the page, not over its rows",
                bar.getTop() >= dialog.getView().findViewById(SettingsDialog.CONTAINER_ID).getBottom());
        assertSame("the list option stays attached", page.getPreferenceScreen(), homeControl.getParent());
        assertEquals(rows, list.getAdapter().getCount());
        assertEquals("under the header (#970)", "hushgram_settings_search", page.getPreferenceScreen().getPreference(1).getKey());
        following.setChecked(before);
        layoutPage();
        assertEquals("a resolved restart takes the bar off", View.GONE, bar.getVisibility());
        assertEquals(rows, list.getAdapter().getCount());
    }

    @Test public void recreationKeepsExpandedSectionsAndScrollWithoutSavingTheSearchText() throws Exception {
        PatchFamily.inBuildForTests.add(PatchFamily.REEL_DECLUTTER);
        openDialog();
        tap(categoryRow("Feed"));
        tap(categoryRow("Reels"));
        layoutPage();
        ListView list = page.getView().findViewById(android.R.id.list);
        list.setSelectionFromTop(positionOf(categoryRow("Reels")) + 2, -8);
        layoutPage();
        int position = list.getFirstVisiblePosition();
        int top = list.getChildAt(0).getTop() - list.getPaddingTop();
        assertTrue("the test must leave the top of the page: first=" + position
                + ", last=" + list.getLastVisiblePosition() + ", count=" + list.getCount()
                + ", height=" + list.getHeight() + ", focus=" + page.getView().findFocus(), position > 0);
        Bundle state = new Bundle();
        page.onSaveInstanceState(state);
        assertFalse(state.containsKey("hushgram_settings_query"));
        List<String> expanded = state.getStringArrayList("hushgram_expanded_categories");
        assertNotNull(expanded);
        assertEquals(2, expanded.size());
        assertTrue(expanded.containsAll(
                List.of(categoryRow("Feed").getKey(), categoryRow("Reels").getKey())));

        controller.recreate();
        ShadowLooper.idleMainLooper();
        dialog = (SettingsDialog) controller.get().getFragmentManager().findFragmentByTag("category_pages");
        assertNotNull(dialog);
        page = (HushgramPreferenceFragment) dialog.getChildFragmentManager()
                .findFragmentById(SettingsDialog.CONTAINER_ID);
        layoutPage();
        assertEquals(List.of("Feed", "Reels"), shown(PreferenceCategory.class));
        assertTrue(categoryRow("Feed").expanded);
        assertTrue(categoryRow("Reels").expanded);
        assertEquals("HushGram", toolbarTitle());
        list = page.getView().findViewById(android.R.id.list);
        assertEquals(position, list.getFirstVisiblePosition());
        assertEquals(top, list.getChildAt(0).getTop() - list.getPaddingTop());
        page.searchSettings("location setup");
        controller.recreate();
        ShadowLooper.idleMainLooper();
        dialog = (SettingsDialog) controller.get().getFragmentManager().findFragmentByTag("category_pages");
        page = (HushgramPreferenceFragment) dialog.getChildFragmentManager()
                .findFragmentById(SettingsDialog.CONTAINER_ID);
        layoutPage();
        assertEquals("expansions return without retaining what was searched",
                List.of("Feed", "Reels"),
                shown(PreferenceCategory.class));
        EditText input = page.getView().findViewWithTag("hushgram-settings-search");
        assertNotNull("the restored page starts at its search field", input);
        assertEquals("", input.getText().toString());
        assertFalse(input.isSaveEnabled());
        assertFalse(page.closeCategory());
        assertTrue(shown(Preference.class).contains("Reels"));
        assertEquals("HushGram", toolbarTitle());
    }

    @Test public void recreationAlsoKeepsOverviewAndFlatListScroll() throws Exception {
        for (boolean pages : new boolean[]{true, false}) {
            Settings.CATEGORY_PAGES.save(pages);
            openDialog();
            ListView list = page.getView().findViewById(android.R.id.list);
            list.setSelectionFromTop(3, -8);
            layoutPage();
            int position = list.getFirstVisiblePosition();
            int top = list.getChildAt(0).getTop() - list.getPaddingTop();
            assertTrue("the test must scroll the " + (pages ? "overview" : "flat list"), position > 0);
            controller.recreate();
            ShadowLooper.idleMainLooper();
            dialog = (SettingsDialog) controller.get().getFragmentManager().findFragmentByTag("category_pages");
            page = (HushgramPreferenceFragment) dialog.getChildFragmentManager()
                    .findFragmentById(SettingsDialog.CONTAINER_ID);
            layoutPage();
            list = page.getView().findViewById(android.R.id.list);
            assertEquals(position, list.getFirstVisiblePosition());
            assertEquals(top, list.getChildAt(0).getTop() - list.getPaddingTop());
            if (pages) assertEquals(List.of(), shown(PreferenceCategory.class));
            assertFalse("restoration adds no Back level", page.closeCategory());
            dialog.dismissAllowingStateLoss();
            controller.close();
            dialog = null;
            controller = null;
        }
    }

    @Test public void theSettingsSwitchChangesModeAndKeepsTheExpandedSections() throws Exception {
        Settings.CATEGORY_PAGES.save(false);
        open();
        ((SwitchPreference) page.findPreference(Settings.CATEGORY_PAGES.key)).setChecked(true);
        ShadowLooper.idleMainLooper();
        assertTrue(Settings.CATEGORY_PAGES.savedValue());
        assertTrue(shown(Preference.class).contains("Feed"));

        tap(categoryRow("Settings entry"));
        tap(categoryRow("Feed"));
        ((SwitchPreference) page.findPreference(Settings.CATEGORY_PAGES.key)).setChecked(false);
        ShadowLooper.idleMainLooper();
        assertTrue(shown(Preference.class).isEmpty());
        assertTrue(shown(PreferenceCategory.class).containsAll(List.of("Settings entry", "Feed", "Ads and privacy")));
        assertFalse(page.closeCategory());
        ((SwitchPreference) page.findPreference(Settings.CATEGORY_PAGES.key)).setChecked(true);
        ShadowLooper.idleMainLooper();
        assertTrue(categoryRow("Settings entry").expanded);
        assertTrue(categoryRow("Feed").expanded);
        assertFalse(categoryRow("Ads and privacy").expanded);
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.START_ON_FOLLOWING.key));
        assertFalse(page.closeCategory());
    }

    /** #525: a tapped category fills the screen on its own, and Back puts the list back as it was. */
    @Test public void onTheirOwnPagesACategoryFillsTheScreenAndBackReturnsToTheList() throws Exception {
        Settings.CATEGORY_OWN_PAGE.save(true);
        openDialog();
        List<String> headers = shown(Preference.class);
        Preference toggle = page.getPreferenceScreen().findPreference("hushgram_view_toggle");
        assertNotNull(toggle);
        HushgramPreferenceFragment.Heading feed = categoryRow("Feed");
        tap(feed);
        layoutPage();
        assertEquals("no other category shares the page", List.of(), shown(Preference.class));
        assertEquals(List.of("Feed"), shown(PreferenceCategory.class));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.START_ON_FOLLOWING.key));
        assertNull("the home page's rows stay on the list", page.getPreferenceScreen().findPreference("hushgram_view_toggle"));
        assertEquals("hushgram_settings_search", page.getPreferenceScreen().getPreference(0).getKey());
        assertEquals("the hero names the page", "Feed", pageName());
        assertEquals("a restart comes back to it", feed.getKey(), page.currentPage());

        // A search from the page looks through everything, and ending it lands on the page again.
        page.searchSettings("Hide ads");
        layoutPage();
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_ADS.key));
        assertNull(page.getPreferenceScreen().findPreference("hushgram_view_toggle"));
        assertTrue("Back ends the search first", page.closeCategory());
        layoutPage();
        assertEquals(List.of("Feed"), shown(PreferenceCategory.class));
        assertEquals("Feed", pageName());

        assertTrue("Back leaves the page", page.closeCategory());
        layoutPage();
        assertEquals(headers, shown(Preference.class));
        assertEquals("every category folded again", List.of(), shown(PreferenceCategory.class));
        assertSame(toggle, page.getPreferenceScreen().findPreference("hushgram_view_toggle"));
        assertEquals("HushGram", toolbarTitle());
        assertEquals("", page.currentPage());
        assertFalse("and the next Back closes settings", page.closeCategory());
    }

    /**
     * Pause and diagnostics opens on its own page while nothing holds it open. Its page never folds
     * it, so the lock's refold has nothing to change there, and Back folds it on the list again.
     */
    @Test public void pauseAndDiagnosticsOpensOnItsOwnPage() throws Exception {
        Settings.CATEGORY_OWN_PAGE.save(true);
        openDialog();
        tap(categoryRow("Pause and diagnostics"));
        layoutPage();
        assertEquals(List.of("Pause and diagnostics"), shown(PreferenceCategory.class));
        assertNotNull(page.getPreferenceScreen().findPreference(BaseSettings.PAUSED.key));
        assertNotNull(page.getPreferenceScreen().findPreference(HushgramPreferenceFragment.LOCK_ROW_KEY));
        assertEquals("Pause and diagnostics", pageName());

        // The lock's minute tick while the page shows.
        page.showLock();
        layoutPage();
        assertEquals(List.of("Pause and diagnostics"), shown(PreferenceCategory.class));

        assertTrue("Back leaves the page", page.closeCategory());
        layoutPage();
        assertTrue("folded on the list again", categoryRow("Pause and diagnostics").collapsible);
        assertEquals(List.of(), shown(PreferenceCategory.class));
    }

    /**
     * Version warnings and Viewing history draw the same icon, and a category's key was its icon, so
     * on their own pages a tap on Version warnings opened Viewing history (0.0.23's walk on the S22).
     */
    @Test public void categoriesThatShareAnIconEachOpenTheirOwnPage() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS, PatchFamily.VIDEO_DOWNLOAD,
                PatchFamily.BUILD_EXPIRED_POPUP);
        Settings.CATEGORY_OWN_PAGE.save(true);
        openDialog();
        HushgramPreferenceFragment.Heading history = categoryRow("Viewing history");
        HushgramPreferenceFragment.Heading warnings = categoryRow("Version warnings");
        assertFalse("each category has its own key", history.getKey().equals(warnings.getKey()));

        tap(warnings);
        layoutPage();
        assertEquals(List.of("Version warnings"), shown(PreferenceCategory.class));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.REMOVE_BUILD_EXPIRED_POPUP.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.VIEWING_HISTORY.key));
        assertEquals("Version warnings", pageName());
        assertEquals(warnings.getKey(), page.currentPage());

        assertTrue("Back leaves the page", page.closeCategory());
        layoutPage();
        tap(categoryRow("Viewing history"));
        layoutPage();
        assertEquals(List.of("Viewing history"), shown(PreferenceCategory.class));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.VIEWING_HISTORY.key));
        assertEquals("Viewing history", pageName());
    }

    /** #642: a category's page has a chip for every category under Search, and a tap moves to that one. */
    @Test public void theChipsUnderSearchMoveBetweenCategoryPages() throws Exception {
        Settings.CATEGORY_OWN_PAGE.save(true);
        openDialog();
        List<String> headers = shown(Preference.class);
        // #970: each group heads its own card, so the list has no chips of its own.
        assertNull("no chips on the list", page.getPreferenceScreen().findPreference(CategoryStrip.KEY));
        tap(categoryRow("Feed"));
        layoutPage();
        CategoryStrip strip = (CategoryStrip) page.getPreferenceScreen().findPreference(CategoryStrip.KEY);
        assertNotNull(strip);
        assertEquals("right under Search", CategoryStrip.KEY, page.getPreferenceScreen().getPreference(1).getKey());
        List<String> names = new ArrayList<>();
        for (HushgramPreferenceFragment.Heading each : strip.chips()) names.add(String.valueOf(each.getTitle()));
        assertTrue(names.toString(), names.containsAll(List.of("Settings entry", "Ads and privacy", "Feed", "Notifications")));
        List<String> listed = new ArrayList<>(headers);
        listed.retainAll(names);
        List<String> chipped = new ArrayList<>(names);
        chipped.retainAll(headers);
        assertEquals("in the list's order", listed, chipped);
        assertTrue(chip("Feed").isSelected());
        assertFalse(chip("Notifications").isSelected());

        assertTrue(chip("Notifications").performClick());
        layoutPage();
        assertEquals(List.of("Notifications"), shown(PreferenceCategory.class));
        assertEquals("Notifications", pageName());
        assertEquals(categoryRow("Notifications").getKey(), page.currentPage());
        assertTrue(chip("Notifications").isSelected());
        assertFalse(chip("Feed").isSelected());

        page.searchSettings("Hide ads");
        layoutPage();
        assertNull("a search shows no chips", page.getPreferenceScreen().findPreference(CategoryStrip.KEY));
        assertTrue(page.closeCategory());
        layoutPage();
        assertNotNull(page.getPreferenceScreen().findPreference(CategoryStrip.KEY));

        assertTrue("one Back leaves the pages, however many chips were tapped", page.closeCategory());
        layoutPage();
        assertEquals(headers, shown(Preference.class));
        assertNull("the list's chips leave with the page", page.getPreferenceScreen().findPreference(CategoryStrip.KEY));
        assertEquals("HushGram", toolbarTitle());
        assertFalse(page.closeCategory());
    }

    /** #650: a category opens on its own page to start. */
    @Test public void categoriesOpenOnTheirOwnPageToStart() {
        Settings.CATEGORY_OWN_PAGE.resetToDefault();
        assertTrue(Settings.CATEGORY_OWN_PAGE.savedValue());
    }

    /**
     * #642: a group shows its categories alone, and their pages' chips stay in that group, until the
     * list shows every one again with each group's name. The list's own group chips went with the
     * redesign (#970), which gave each group a card under its name, so the group is picked directly.
     */
    @Test public void aGroupsChipShowsItsCategoriesAlone() throws Exception {
        Settings.CATEGORY_OWN_PAGE.save(true);
        openDialog();
        List<String> every = shown(Preference.class);
        PreferenceScreen screen = page.getPreferenceScreen();
        assertNull("no group chips on the list", screen.findPreference(CategoryStrip.KEY));
        assertEquals("Privacy", String.valueOf(screen.findPreference("hushgram_category_group_0").getTitle()));
        assertEquals("Content", String.valueOf(screen.findPreference("hushgram_category_group_1").getTitle()));
        assertEquals("HushGram's own settings, not named HushGram twice", "App",
                String.valueOf(screen.findPreference("hushgram_category_group_4").getTitle()));

        page.pickGroup(CategoryGroups.CONTENT);
        layoutPage();
        List<String> content = shown(Preference.class);
        assertTrue(content.toString(), content.containsAll(List.of("Feed", "Notifications")));
        assertFalse(content.toString(), content.contains("Ads and privacy") || content.contains("About"));
        for (String title : content) {
            assertEquals(title, CategoryGroups.CONTENT, CategoryGroups.of(categoryRow(title)));
        }
        assertNull("no names over one group", page.getPreferenceScreen().findPreference("hushgram_category_group_1"));

        tap(categoryRow("Feed"));
        layoutPage();
        CategoryStrip onPage = (CategoryStrip) page.getPreferenceScreen().findPreference(CategoryStrip.KEY);
        List<String> chipped = new ArrayList<>();
        for (HushgramPreferenceFragment.Heading each : onPage.chips()) chipped.add(String.valueOf(each.getTitle()));
        assertEquals("the page's chips stay in the group", content, chipped);
        assertTrue(page.closeCategory());
        layoutPage();
        assertEquals("Back keeps the group", content, shown(Preference.class));

        page.searchSettings("Hide ads");
        layoutPage();
        assertTrue("a search looks through every group", shown(PreferenceCategory.class).contains("Ads and privacy"));
        page.searchSettings("");
        layoutPage();

        page.pickGroup(-1);
        layoutPage();
        assertEquals(every, shown(Preference.class));
        assertNotNull(page.getPreferenceScreen().findPreference("hushgram_category_group_1"));
    }

    /** #650: down a long page the chips stay over the top, and a tap there still moves between categories. */
    @Test public void theChipsStayOverTheTopDownALongPage() throws Exception {
        Settings.CATEGORY_OWN_PAGE.save(true);
        // Every patch, for a page longer than the screen.
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        openDialog();
        tap(categoryRow("Ads and privacy"));
        layoutPage();
        ListView list = page.getView().findViewById(android.R.id.list);
        View pinned = ((View) list.getParent()).findViewWithTag(CategoryStrip.PINNED_TAG);
        assertNotNull("a copy of the chips over the list", pinned);
        assertNotEquals("hidden while the chips show", View.VISIBLE, pinned.getVisibility());

        list.setSelectionFromTop(list.getCount() - 1, 0);
        layoutPage();
        assertTrue("the strip has scrolled off", list.getFirstVisiblePosition() > positionOf(
                page.getPreferenceScreen().findPreference(CategoryStrip.KEY)));
        assertEquals("the copy shows", View.VISIBLE, pinned.getVisibility());
        assertTrue("over the list's top", pinned.getTop() <= list.getTop());
        View feed = null;
        LinearLayout chips = (LinearLayout) ((android.widget.HorizontalScrollView) pinned).getChildAt(0);
        for (int i = 0; i < chips.getChildCount(); i++) {
            TextView name = chips.getChildAt(i).findViewById(CategoryStrip.NAME_ID);
            // Android hid the first one, which has Android's title id on a page with no title (#650).
            assertEquals(name.getText() + " shows", View.VISIBLE, name.getVisibility());
            assertTrue(name.getText() + " has room", name.getWidth() > 0);
            if ("Feed".contentEquals(name.getText())) feed = chips.getChildAt(i);
        }
        assertNotNull("the copy has the chips", feed);
        assertTrue(feed.performClick());
        layoutPage();
        assertEquals("Feed", pageName());
        assertEquals(categoryRow("Feed").getKey(), page.currentPage());

        list.setSelectionFromTop(0, 0);
        layoutPage();
        assertNotEquals("hidden again at the top", View.VISIBLE, pinned.getVisibility());
    }

    /** The bound chip for [title] on the strip under Search. */
    private View chip(String title) {
        ListView list = page.getView().findViewById(android.R.id.list);
        Preference strip = page.getPreferenceScreen().findPreference(CategoryStrip.KEY);
        View row = list.getChildAt(positionOf(strip) - list.getFirstVisiblePosition());
        assertNotNull("the strip must be on the screen", row);
        LinearLayout chips = (LinearLayout) ((android.widget.HorizontalScrollView) row).getChildAt(0);
        for (int i = 0; i < chips.getChildCount(); i++) {
            View chip = chips.getChildAt(i);
            TextView name = chip.findViewById(CategoryStrip.NAME_ID);
            if (CategoryStrip.CHIP_TAG.equals(chip.getTag()) && title.contentEquals(name.getText())) return chip;
        }
        throw new AssertionError("no chip for " + title);
    }

    @Test public void theDialogsBackLeavesACategorysOwnPageBeforeClosing() throws Exception {
        Settings.CATEGORY_OWN_PAGE.save(true);
        openDialog();
        tap(categoryRow("Notifications"));
        Dialog window = dialog.getDialog();
        window.onBackPressed();
        ShadowLooper.idleMainLooper();
        assertTrue("Back from a page stays in settings", window.isShowing());
        assertTrue(shown(Preference.class).contains("Notifications"));
        window.onBackPressed();
        ShadowLooper.idleMainLooper();
        assertFalse(window.isShowing());
        dialog = null;
    }

    @Test public void recreationReopensTheCategorysOwnPage() throws Exception {
        Settings.CATEGORY_OWN_PAGE.save(true);
        openDialog();
        tap(categoryRow("Feed"));
        layoutPage();
        controller.recreate();
        ShadowLooper.idleMainLooper();
        dialog = (SettingsDialog) controller.get().getFragmentManager().findFragmentByTag("category_pages");
        page = (HushgramPreferenceFragment) dialog.getChildFragmentManager()
                .findFragmentById(SettingsDialog.CONTAINER_ID);
        layoutPage();
        assertEquals(List.of("Feed"), shown(PreferenceCategory.class));
        assertEquals(List.of(), shown(Preference.class));
        assertEquals("Feed", pageName());
        assertTrue(page.closeCategory());
        layoutPage();
        assertTrue(shown(Preference.class).contains("Feed"));
    }

    @Test public void theOwnPageSwitchKeepsYouOnSettingsEntryBothWays() throws Exception {
        openDialog();
        tap(categoryRow("Feed"));
        tap(categoryRow("Settings entry"));
        SwitchPreference own = (SwitchPreference) page.findPreference(Settings.CATEGORY_OWN_PAGE.key);
        assertNotNull(own);
        assertEquals("Categories on their own page", own.getTitle().toString());
        assertFalse(own.isChecked());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.CATEGORY_OWN_PAGE.key));

        flip(own, true);
        assertTrue(Settings.CATEGORY_OWN_PAGE.savedValue());
        assertEquals("the section with the switch becomes the page", List.of("Settings entry"),
                shown(PreferenceCategory.class));
        assertEquals("Settings entry", pageName());
        assertSame(own, page.getPreferenceScreen().findPreference(Settings.CATEGORY_OWN_PAGE.key));

        flip(own, false);
        assertEquals("HushGram", toolbarTitle());
        assertTrue(categoryRow("Settings entry").expanded);
        assertTrue("what was open before comes back", categoryRow("Feed").expanded);
        assertFalse(page.closeCategory());
    }

    /** What a tap on a switch does: asks its change listener, then saves the new value. */
    private void flip(SwitchPreference row, boolean value) {
        assertTrue(row.getOnPreferenceChangeListener().onPreferenceChange(row, value));
        row.setChecked(value);
        ShadowLooper.idleMainLooper();
        layoutPage();
    }

    @Test public void pauseLeavesTheListAsChosen() throws Exception {
        Settings.CATEGORY_PAGES.save(true);
        BaseSettings.PAUSED.save(true);
        try {
            open();
            assertTrue(shown(Preference.class).contains("Feed"));
        } finally {
            BaseSettings.PAUSED.save(false);
        }
    }

    @Test public void theDialogsBackClosesSettingsWithExpandedCategories() throws Exception {
        openDialog();
        tap(categoryRow("Notifications"));
        tap(categoryRow("Feed"));
        Dialog window = dialog.getDialog();

        window.onBackPressed();
        ShadowLooper.idleMainLooper();
        assertFalse("expansion adds no separate screen to close", window.isShowing());
        dialog = null;
    }

    @Test public void theToolbarBackClosesSettingsWithExpandedCategories() throws Exception {
        openDialog();
        tap(categoryRow("Feed"));
        Dialog window = dialog.getDialog();
        LinearLayout bar = (LinearLayout) ((LinearLayout) dialog.getView()).getChildAt(0);
        assertTrue(bar.getChildAt(0).performClick());
        ShadowLooper.idleMainLooper();
        assertFalse(window.isShowing());
        dialog = null;
    }
}
