/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceScreen;
import android.preference.TwoStatePreference;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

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
import org.robolectric.shadows.ShadowToast;

import app.hushgram.extension.instagram.download.ProfileHistory;
import app.hushgram.extension.instagram.download.ProfileHistoryRows;
import app.hushgram.extension.instagram.download.ViewingHistoryRows;
import app.hushgram.extension.instagram.profile.SentRequests;
import app.hushgram.extension.instagram.profile.SentRequestsRows;
import app.hushgram.extension.instagram.stories.StoryViewers;
import app.hushgram.extension.instagram.stories.StoryViewersRows;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.IntegerSetting;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.Setting;

/**
 * The redesign StarDust-rs drew (#970): the main page's sections and coloured tiles, a category
 * page's compact hero, the "?" sheet, Reset to defaults with Undo, and switches that
 * stay readable while off.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37, qualifiers = "w320dp-h480dp-mdpi")
@SuppressWarnings("deprecation")
public class SettingsRedesignTest {
    /**
     * Every category with every patch in the build, in the order the page builds them and claims
     * them for their groups, and each one's tile colour from the redesign's main page.
     */
    private static final Object[][] CATEGORIES = {
            {CategoryGroups.PRIVACY, "Ads and privacy", CategoryTiles.INDIGO},
            {CategoryGroups.PRIVACY, "Meta AI", CategoryTiles.PURPLE},
            {CategoryGroups.PRIVACY, "Messages", CategoryTiles.GREEN},
            {CategoryGroups.CONTENT, "Feed", CategoryTiles.CYAN},
            {CategoryGroups.CONTENT, "Explore", CategoryTiles.TEAL},
            {CategoryGroups.CONTENT, "Reels", CategoryTiles.PINK},
            {CategoryGroups.CONTENT, "Stories", CategoryTiles.PURPLE},
            {CategoryGroups.CONTENT, "Sharing", CategoryTiles.TEAL},
            {CategoryGroups.CONTENT, "Comments", CategoryTiles.CYAN},
            {CategoryGroups.CONTENT, "Profiles", CategoryTiles.INDIGO},
            {CategoryGroups.CONTENT, "Notifications", CategoryTiles.RED},
            {CategoryGroups.CONTENT, "Viewing history", CategoryTiles.PURPLE},
            {CategoryGroups.MEDIA, "Playback", CategoryTiles.ORANGE},
            {CategoryGroups.MEDIA, "Storage", CategoryTiles.GREEN},
            {CategoryGroups.MEDIA, "Downloads", CategoryTiles.GREEN},
            {CategoryGroups.MEDIA, "Battery", CategoryTiles.GREEN},
            {CategoryGroups.LOOK, "Layout", CategoryTiles.INDIGO},
            {CategoryGroups.LOOK, "Tab bar", CategoryTiles.INDIGO},
            {CategoryGroups.LOOK, "Liquid glass", CategoryTiles.CYAN},
            {CategoryGroups.HUSHGRAM, "Version warnings", CategoryTiles.INDIGO},
            {CategoryGroups.HUSHGRAM, "Settings entry", CategoryTiles.INDIGO},
            {CategoryGroups.HUSHGRAM, "Set when you patched", CategoryTiles.INDIGO},
            {CategoryGroups.HUSHGRAM, "Settings backup", CategoryTiles.TEAL},
            {CategoryGroups.HUSHGRAM, "Pause and diagnostics", CategoryTiles.GREEN},
            {CategoryGroups.HUSHGRAM, "About", CategoryTiles.GREY},
    };
    /** The pages with nothing Reset to defaults may put back: upkeep, the backup, the build's date and About. */
    private static final List<String> NO_RESET = List.of("Set when you patched", "Settings backup",
            "Pause and diagnostics", "About");

    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private SettingsDialog dialog;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
        Settings.CATEGORY_PAGES.save(true);
        Settings.CATEGORY_OWN_PAGE.save(true);
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        ShadowToast.reset();
    }

    @After public void close() throws Exception {
        if (dialog != null) dialog.dismissAllowingStateLoss();
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        ScreenColors.shown = null;
        Settings.CATEGORY_PAGES.resetToDefault();
        Settings.CATEGORY_OWN_PAGE.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        Settings.DESCRIPTIONS_BEHIND_INFO.resetToDefault();
        Settings.START_ON_FOLLOWING.resetToDefault();
        SettingsEntry.onClosedByUser();
    }

    private void openDialog() throws Exception {
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        dialog = new SettingsDialog();
        dialog.show(controller.get().getFragmentManager(), "redesign");
        controller.get().getFragmentManager().executePendingTransactions();
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        page = (HushgramPreferenceFragment) dialog.getChildFragmentManager().findFragmentById(SettingsDialog.CONTAINER_ID);
        layoutPage();
    }

    private void layoutPage() {
        ShadowLooper.idleMainLooper();
        View root = dialog.getView();
        float density = root.getResources().getDisplayMetrics().density;
        int width = Math.round(320 * density), height = Math.round(480 * density);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        ShadowLooper.idleMainLooper();
    }

    private List<Preference> onScreen() {
        PreferenceScreen screen = page.getPreferenceScreen();
        List<Preference> shown = new ArrayList<>();
        for (int i = 0; i < screen.getPreferenceCount(); i++) shown.add(screen.getPreference(i));
        return shown;
    }

    private HushgramPreferenceFragment.Heading categoryRow(String title) {
        for (Preference item : onScreen()) {
            if (item.getKey() != null && item.getKey().startsWith(HushgramPreferenceFragment.CATEGORY_ROW_KEY)
                    && title.contentEquals(item.getTitle())) return (HushgramPreferenceFragment.Heading) item;
        }
        throw new AssertionError("no row for " + title);
    }

    private void tap(Preference row) {
        assertTrue(row.getOnPreferenceClickListener().onPreferenceClick(row));
        ShadowLooper.idleMainLooper();
    }

    /** Opens [title]'s own page from the list and answers its heading. */
    private HushgramPreferenceFragment.Heading openPage(String title) {
        HushgramPreferenceFragment.Heading heading = categoryRow(title);
        tap(heading);
        layoutPage();
        assertEquals(heading.getKey(), page.currentPage());
        return heading;
    }

    private void leavePage() {
        assertTrue("Back leaves the page", page.closeCategory());
        layoutPage();
    }

    /** [wanted] drawn by the page's own adapter, at the test screen's 320 dp width. */
    private View render(Preference wanted) {
        ListAdapter adapter = page.getPreferenceScreen().getRootAdapter();
        for (int i = 0; i < adapter.getCount(); i++) {
            if (adapter.getItem(i) != wanted) continue;
            View row = adapter.getView(i, null, new FrameLayout(controller.get()));
            int width = Math.round(320 * row.getResources().getDisplayMetrics().density);
            row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            row.layout(0, 0, width, row.getMeasuredHeight());
            return row;
        }
        throw new AssertionError("not on the page: " + wanted.getTitle());
    }

    /** Every row the shown page draws, in order, the ones inside its categories included. */
    private List<Preference> drawnRows() {
        ListAdapter adapter = page.getPreferenceScreen().getRootAdapter();
        List<Preference> rows = new ArrayList<>();
        for (int i = 0; i < adapter.getCount(); i++) rows.add((Preference) adapter.getItem(i));
        return rows;
    }

    private TextView toolbarTitle() {
        LinearLayout bar = (LinearLayout) ((LinearLayout) dialog.getView()).getChildAt(0);
        return (TextView) bar.getChildAt(1);
    }

    /** The category's name in the bar, beside HushGram's own title. */
    private TextView pageName() {
        LinearLayout bar = (LinearLayout) ((LinearLayout) dialog.getView()).getChildAt(0);
        return (TextView) bar.getChildAt(2);
    }

    /** The bar's search button, last in it. */
    private View searchButton() {
        LinearLayout bar = (LinearLayout) ((LinearLayout) dialog.getView()).getChildAt(0);
        return bar.getChildAt(bar.getChildCount() - 1);
    }

    private static boolean press(TextView title, float x) {
        long now = SystemClock.uptimeMillis();
        float y = title.getHeight() / 2f;
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, x, y, 0);
        boolean taken = title.dispatchTouchEvent(down);
        title.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
        return taken;
    }

    /** The home page row's glyph colour, after checking it has no tile behind it. */
    private static int glyphColor(View row) {
        ImageView icon = row.findViewById(android.R.id.icon);
        assertNotNull(icon);
        assertNull("no tile behind the glyph", icon.getBackground());
        assertEquals(View.VISIBLE, icon.getVisibility());
        return icon.getImageTintList().getDefaultColor();
    }

    @Test public void theMainPageListsEveryCategoryInItsSectionOnItsTile() throws Exception {
        openDialog();
        List<Preference> screen = onScreen();
        assertEquals("the header heads the page", SettingsHeader.KEY, screen.get(0).getKey());
        assertEquals("then Search", "hushgram_settings_search", screen.get(1).getKey());
        // The categories come right under Search; the view switches share a card near the bottom,
        // under Report a problem.
        assertFalse("no view switch over the categories",
                HushgramPreferenceFragment.VIEW_TOGGLE_KEY.equals(screen.get(2).getKey()));
        int report = -1;
        for (int i = 0; i < screen.size(); i++) {
            if (HushgramPreferenceFragment.REPORT_ROW_KEY.equals(screen.get(i).getKey())) report = i;
        }
        assertTrue("Report a problem is on the page", report > 2);
        Preference view = screen.get(report + 1);
        Preference grid = screen.get(report + 2);
        assertEquals(HushgramPreferenceFragment.VIEW_TOGGLE_KEY, view.getKey());
        assertEquals("the two view switches share a card", HushgramPreferenceFragment.GRID_TOGGLE_KEY, grid.getKey());
        assertTrue(ScreenColors.closesCard(screen.get(report)));
        assertTrue(ScreenColors.opensCard(view));
        assertFalse(ScreenColors.closesCard(view));
        assertFalse(ScreenColors.opensCard(grid));
        assertTrue(ScreenColors.closesCard(grid));
        assertEquals(ScreenColors.current().summary, glyphColor(render(view)));
        assertEquals("Ko-fi ends the page", HushgramPreferenceFragment.SUPPORT_ROW_KEY, screen.get(screen.size() - 1).getKey());
        assertTrue("by its title alone", screen.get(screen.size() - 1).getSummary() == null
                || screen.get(screen.size() - 1).getSummary().length() == 0);

        List<String> found = new ArrayList<>();
        List<String> expected = new ArrayList<>();
        for (Object[] category : CATEGORIES) {
            expected.add(CategoryGroups.title((Integer) category[0]) + " / " + category[1] + " / "
                    + Integer.toHexString(ScreenColors.current().summary));
        }
        CharSequence section = null;
        for (int i = 0; i < screen.size(); i++) {
            Preference item = screen.get(i);
            if (item instanceof CategoryGroups.Label) {
                section = item.getTitle();
                assertTrue("a section's name sits right over its first category",
                        screen.get(i + 1) instanceof HushgramPreferenceFragment.Heading);
                assertTrue(ScreenColors.opensCard(screen.get(i + 1)));
                continue;
            }
            // If your account gets suspended is no category: it opens in place, never on a page.
            if (!(item instanceof HushgramPreferenceFragment.Heading)
                    || HushgramPreferenceFragment.SUSPENDED_KEY.equals(item.getKey())) continue;
            HushgramPreferenceFragment.Heading heading = (HushgramPreferenceFragment.Heading) item;
            assertTrue(heading.getTitle() + " opens its page", heading.collapsible);
            View row = render(heading);
            found.add(section + " / " + heading.getTitle() + " / " + Integer.toHexString(glyphColor(row)));
            View summary = row.findViewById(android.R.id.summary);
            assertTrue(heading.getTitle() + " goes by its name alone",
                    summary == null || summary.getVisibility() != View.VISIBLE);
            assertEquals("its line stays for search and screen readers", heading.intro, heading.getSummary());
            View chevron = row.findViewWithTag(ScreenColors.CHEVRON);
            assertTrue(heading.getTitle() + " ends in a chevron", chevron != null && chevron.getVisibility() == View.VISIBLE);
            assertEquals(heading.getTitle() + "'s chevron points on to its page", 0,
                    ((ScreenColors.Chevron) ((android.widget.ImageView) chevron).getDrawable()).direction);
        }
        assertEquals(expected, found);
    }

    /**
     * A category's page is named in the bar beside Back, in plain text, with the search button at
     * the bar's end (the 2026-12-28 redesign). The row under the tabs that carried its tile and name
     * is only the room before the first card now, and the search field folds away until the button
     * opens it with the keyboard's focus. The home page names neither.
     */
    @Test public void everyPageIsNamedInTheBarAndItsSearchOpensFromThere() throws Exception {
        openDialog();
        assertEquals("the home page has no page name", View.GONE, pageName().getVisibility());
        assertEquals("its search opens from the bar too", View.VISIBLE, searchButton().getVisibility());
        assertTrue("and the bar shows HushGram's logo and name", ((View) SettingsHeader.shownBrand()).isShown());
        for (Object[] category : CATEGORIES) {
            String title = (String) category[1];
            HushgramPreferenceFragment.Heading heading = openPage(title);
            assertNotEquals(title + ": no HushGram name over its page", View.VISIBLE, toolbarTitle().getVisibility());
            assertEquals(title + " is named in the bar", View.VISIBLE, pageName().getVisibility());
            assertEquals(title, pageName().getText().toString());
            assertTrue(title + "'s name is the screen's heading", pageName().isAccessibilityHeading());
            assertEquals(title + ": the search button", View.VISIBLE, searchButton().getVisibility());
            assertTrue(title + " heads its page", heading.hero);
            View hero = render(heading);
            float density = hero.getResources().getDisplayMetrics().density;
            assertEquals(PageHero.TAG, hero.getTag());
            assertTrue(title + "'s page starts with its rows: " + hero.getHeight() / density + " dp over them",
                    hero.getHeight() <= Math.round(12 * density));
            leavePage();
        }
        openPage("Feed");
        Preference searchRow = page.findPreference("hushgram_settings_search");
        View folded = render(searchRow);
        assertEquals("the field folds away on a page", 0, folded.getHeight());
        searchButton().performClick();
        ShadowLooper.idleMainLooper();
        View opened = render(searchRow);
        float density = opened.getResources().getDisplayMetrics().density;
        assertTrue("the button opens it", opened.getHeight() >= Math.round(48 * density));
        View field = opened.findViewWithTag("hushgram-settings-search");
        assertEquals(View.VISIBLE, field.getVisibility());
        assertTrue("Back folds the open field first", page.closeCategory());
        assertEquals("and stays on the page", "Feed", pageName().getText().toString());
        leavePage();
        openPage("Reels");
        assertEquals("another page starts with it folded again", 0, render(searchRow).getHeight());
    }

    /**
     * Greyed-out rows in a run that rest for the same reason say it under the first alone: Liquid
     * glass's sliders and choices under Glass tab bar said "Turn on Glass tab bar" four times.
     */
    @Test public void greyedOutRowsSayWhyOnce() throws Exception {
        Settings.GLASS_TAB_BAR.save(false);
        openDialog();
        openPage("Liquid glass");
        int said = 0, quiet = 0, cards = 0;
        String reason = null;
        java.util.Set<Integer> saidIn = new java.util.HashSet<>();
        for (Preference row : drawnRows()) {
            if (ScreenColors.opensCard(row)) cards++;
            CharSequence resting = row.isEnabled() ? null : ScreenColors.restingLine(row);
            if (resting == null) continue;
            String line = bare(ScreenColors.reason(resting));
            if (!line.startsWith("Turn on Glass tab bar")) continue;
            // The rows under the first show their value, or nothing, where the reason would be.
            TextView summary = render(row).findViewById(android.R.id.summary);
            if (summary.getVisibility() == View.VISIBLE && bare(summary.getText()).startsWith("Turn on Glass tab bar")) {
                said++;
                assertTrue("one row in a card says why: " + row.getTitle(), saidIn.add(cards));
            } else quiet++;
            reason = line;
        }
        assertTrue("a row says why: " + reason, said >= 1);
        assertTrue("the rest under it don't", quiet >= 2);
    }

    /** [text] without the direction marks L10n.isolate puts around a name. */
    private static String bare(CharSequence text) {
        StringBuilder kept = new StringBuilder();
        for (int at = 0; at < text.length(); at++) {
            char c = text.charAt(at);
            if (c < 0x2066 || c > 0x2069) kept.append(c);
        }
        return kept.toString();
    }

    /** A greyed-out switch names the switch it waits on, and its own description goes behind its "?". */
    @Test public void aRestingSwitchNamesTheSwitchItWaitsOn() throws Exception {
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(false);
        openDialog();
        openPage("Sharing");
        Preference keep = null;
        for (Preference row : drawnRows()) {
            if (Settings.SHARE_SHEET_PEOPLE_AFTER_SEARCH.key.equals(row.getKey())) keep = row;
        }
        assertNotNull("Keep people after a search is on the page", keep);
        assertFalse("it rests while Hide people until you search is off", keep.isEnabled());
        View view = render(keep);
        TextView summary = view.findViewById(android.R.id.summary);
        StringBuilder shown = new StringBuilder();
        for (char c : summary.getText().toString().toCharArray()) if (c < 0x2066 || c > 0x2069) shown.append(c);
        assertEquals("Turn on Hide people until you search first.", shown.toString());
        TextView title = view.findViewById(android.R.id.title);
        assertTrue("its description is behind a ?", title.getCompoundDrawablesRelative()[2] instanceof DescriptionInfo.Mark);
    }

    /**
     * The main page's rows under the categories are their titles alone, with what each is for behind
     * its ? (the 2026-12-28 S25 look: Report a problem, Export, Import and Settings Meta can see took
     * four to six lines each). A line the row puts there later, like an export's result, shows.
     */
    @Test public void theRowsUnderTheCategoriesKeepWhatTheyreForBehindTheirMark() throws Exception {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        // An import's result from another test would rightly show under Import.
        SettingsListCore.importFeedback = null;
        openDialog();
        String[] keys = {HushgramPreferenceFragment.REPORT_ROW_KEY, HushgramPreferenceFragment.EXPORT_ROW_KEY,
                HushgramPreferenceFragment.IMPORT_ROW_KEY};
        for (String key : keys) {
            Preference row = page.findPreference(key);
            assertNotNull(key + " is on the main page", row);
            View view = render(row);
            assertEquals(key + ": no line under the title", View.GONE,
                    view.findViewById(android.R.id.summary).getVisibility());
            TextView title = view.findViewById(android.R.id.title);
            assertTrue(key + ": what it's for is behind a ?",
                    title.getCompoundDrawablesRelative()[2] instanceof DescriptionInfo.Mark);
        }
        Preference export = page.findPreference(HushgramPreferenceFragment.EXPORT_ROW_KEY);
        export.setSummary("Saved to Download/HushGram-settings.json");
        View saved = render(export);
        assertEquals("a result shows under the title", View.VISIBLE,
                saved.findViewById(android.R.id.summary).getVisibility());
    }

    /** A plain line a card would hold alone is a grey note on the page; a row a tap opens keeps its card. */
    @Test public void aLoneLineIsANoteOnThePageNotACard() throws Exception {
        openDialog();
        android.content.Context context = controller.get();
        PreferenceScreen screen = page.getPreferenceManager().createPreferenceScreen(context);
        android.preference.PreferenceCategory group = new android.preference.PreferenceCategory(context);
        screen.addPreference(group);
        Preference line = HushgramPreferenceFragment.info(context, "Tab order isn't in this build",
                "Pick Hide the Reels tab the next time you patch.");
        group.addPreference(line);
        View note = line.getView(null, new FrameLayout(context));
        assertNull("no card round it", note.getBackground());
        assertEquals("its name in the labels' grey", Integer.toHexString(ScreenColors.current().summary),
                Integer.toHexString(((TextView) note.findViewById(android.R.id.title)).getCurrentTextColor()));
        line.setSelectable(true);
        assertNotNull("a row a tap opens keeps its card", line.getView(null, new FrameLayout(context)).getBackground());
    }

    /** One Back ends a search on a category's page and folds the field the bar opened; the next leaves the page. */
    @Test public void backEndsACategorysSearchAndFoldsItsField() throws Exception {
        openDialog();
        HushgramPreferenceFragment.Heading sharing = openPage("Sharing");
        page.openSearch();
        layoutPage();
        android.widget.EditText field = page.getView().findViewWithTag("hushgram-settings-search");
        assertNotNull("the bar's search opened a field", field);
        field.setText("blur");
        layoutPage();
        assertTrue("Back ends the search", page.closeCategory());
        layoutPage();
        assertTrue("the field folds with it", page.searchFolded());
        assertEquals("still on Sharing", sharing.getKey(), page.currentPage());
        leavePage();
    }

    /**
     * A slider's number and a row of choices' pick sit at the end of the title's line, before the chevron; a
     * greyed-out slider keeps its reason under the title.
     */
    @Test public void shortValuesSitAtTheEndOfTheTitlesLine() throws Exception {
        Settings.GLASS_TAB_BAR.save(true);
        openDialog();
        openPage("Liquid glass");
        int sliders = 0, choices = 0;
        for (Preference row : drawnRows()) {
            boolean slider = row instanceof SettingsListCore.SliderRow;
            if (!slider && !(row instanceof android.preference.ListPreference) || !row.isEnabled()) continue;
            View view = render(row);
            TextView title = view.findViewById(android.R.id.title);
            TextView summary = view.findViewById(android.R.id.summary);
            if (summary.getText().length() > ScreenColors.VALUE_AT_END_CHARS) continue;
            assertTrue(row.getTitle() + ": at the end", ScreenColors.atEnd(summary));
            assertEquals(row.getTitle() + ": on the title's line", title.getBaseline() + title.getTop(),
                    summary.getBaseline() + summary.getTop());
            assertTrue(row.getTitle() + ": past the title", summary.getLeft() >= title.getRight());
            if (slider) sliders++;
            else choices++;
        }
        assertTrue("a slider checked", sliders > 0);
        assertTrue("a row of choices checked", choices > 0);

        // Greyed out, the first slider says why under its title and the ones below it keep their number at the end.
        Settings.GLASS_TAB_BAR.save(false);
        openPage("Liquid glass");
        int valued = 0;
        for (Preference row : drawnRows()) {
            if (!(row instanceof SettingsListCore.SliderRow) || row.isEnabled()) continue;
            SettingsListCore.SliderRow slider = (SettingsListCore.SliderRow) row;
            TextView summary = render(row).findViewById(android.R.id.summary);
            assertEquals(row.getTitle() + ": never blank", View.VISIBLE, summary.getVisibility());
            if (summary.getText().toString().equals(slider.label(slider.valueOf(slider.getText())))) {
                assertTrue(row.getTitle() + ": its number at the end", ScreenColors.atEnd(summary));
                valued++;
            } else assertFalse(row.getTitle() + ": reason under it", ScreenColors.atEnd(summary));
        }
        assertTrue("a greyed-out slider under the reason keeps its number", valued > 0);
    }

    /**
     * A short title beside its value starts at the row's text inset, like every other title, and stops short of
     * the value, mirrored for a right-to-left reader. Anchored only on its end, it floated toward the value.
     */
    @Test public void aTitleBesideItsValueStartsAtTheRowsTextInsetInEitherDirection() throws Exception {
        Settings.GLASS_TAB_BAR.save(true);
        openDialog();
        openPage("Liquid glass");
        Preference choices = null;
        for (Preference row : drawnRows()) {
            if (!(row instanceof android.preference.ListPreference) || !row.isEnabled()) continue;
            TextView value = render(row).findViewById(android.R.id.summary);
            if (value.getText().length() <= ScreenColors.VALUE_AT_END_CHARS) {
                choices = row;
                break;
            }
        }
        assertNotNull("a row of choices on the page", choices);
        for (int direction : new int[]{View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
            View view = render(choices);
            view.setLayoutDirection(direction);
            view.measure(View.MeasureSpec.makeMeasureSpec(view.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
            TextView title = view.findViewById(android.R.id.title);
            TextView summary = view.findViewById(android.R.id.summary);
            View line = (View) title.getParent();
            assertTrue("the value is at the end of the title's line", ScreenColors.atEnd(summary));
            assertEquals(direction, line.getLayoutDirection());
            android.view.ViewGroup.MarginLayoutParams margins =
                    (android.view.ViewGroup.MarginLayoutParams) title.getLayoutParams();
            if (direction == View.LAYOUT_DIRECTION_LTR) {
                assertEquals("the title starts at the text inset", line.getPaddingLeft() + margins.leftMargin,
                        title.getLeft());
                assertTrue("the title stops before the value", title.getRight() <= summary.getLeft());
            } else {
                assertEquals("mirrored, the title starts at the text inset",
                        line.getWidth() - line.getPaddingRight() - margins.rightMargin, title.getRight());
                assertTrue("mirrored, the title stops before the value", summary.getRight() <= title.getLeft());
            }
        }
    }

    /** [view] drawn on its own, at the size it was laid out. */
    private static android.graphics.Bitmap drawn(View view) {
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(view.getWidth(), view.getHeight(),
                android.graphics.Bitmap.Config.ARGB_8888);
        view.draw(new android.graphics.Canvas(bitmap));
        return bitmap;
    }

    /**
     * A greyed-out row, like Place while Spoof location is off, meets the rows over and under it
     * with no dark seam: its edge is drawn in the card's own colour, solid, all the way round.
     */
    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void greyedOutRowsMeetTheirNeighboursWithoutASeam() throws Exception {
        openDialog();
        openPage("Ads and privacy");
        int rows = ScreenColors.current().rows;
        int checked = 0;
        for (Preference row : drawnRows()) {
            if (row.isEnabled() || row instanceof HushgramPreferenceFragment.Heading || row.getTitle() == null) continue;
            View view = render(row);
            assertFalse(row.getTitle() + " is drawn greyed out", view.isEnabled());
            android.graphics.Bitmap bitmap = drawn(view);
            float density = view.getResources().getDisplayMetrics().density;
            int inside = Math.round((ScreenColors.CARD_SIDE_DP + 4) * density);
            int middle = bitmap.getHeight() / 2;
            // The first pixel the card covers, from the top and from the side, past any room it keeps.
            int top = 0;
            while (top < middle && android.graphics.Color.alpha(bitmap.getPixel(inside, top)) == 0) top++;
            int edge = 0;
            while (edge < inside && android.graphics.Color.alpha(bitmap.getPixel(edge, middle)) == 0) edge++;
            assertEquals(row.getTitle() + "'s top edge", Integer.toHexString(rows), Integer.toHexString(bitmap.getPixel(inside, top)));
            assertEquals(row.getTitle() + "'s side edge", Integer.toHexString(rows), Integer.toHexString(bitmap.getPixel(edge, middle)));
            checked++;
        }
        assertTrue("no greyed-out row on Ads and privacy to check", checked > 0);
    }

    /** The chips pinned over a scrolled page end in the cards' hairline, so rows go under them. */
    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void thePinnedChipsEndInAHairline() throws Exception {
        openDialog();
        openPage("Ads and privacy");
        View list = page.getView().findViewById(android.R.id.list);
        View pinned = ((View) list.getParent()).findViewWithTag(CategoryStrip.PINNED_TAG);
        assertNotNull("the pinned chips are over the page", pinned);
        int width = list.getWidth();
        pinned.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        pinned.layout(0, 0, width, pinned.getMeasuredHeight());
        android.graphics.Bitmap bitmap = drawn(pinned);
        ScreenColors colors = ScreenColors.current();
        int bottom = bitmap.getHeight() - 1;
        assertEquals("the hairline", Integer.toHexString(colors.divider), Integer.toHexString(bitmap.getPixel(1, bottom)));
        assertEquals("the page's colour over it", Integer.toHexString(colors.background),
                Integer.toHexString(bitmap.getPixel(1, bottom - 2)));
    }

    @Test public void theQuestionMarkShowsTheRowsOwnSummary() throws Exception {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        openDialog();
        int checked = 0;
        for (Object[] category : CATEGORIES) {
            openPage((String) category[1]);
            for (Preference row : drawnRows()) {
                if (!(row instanceof TwoStatePreference) || row.getSummary() == null) continue;
                View view = render(row);
                TextView title = view.findViewById(android.R.id.title);
                if (!(title.getCompoundDrawablesRelative()[2] instanceof DescriptionInfo.Mark)) continue;
                assertTrue(row.getTitle() + "'s ?", press(title, title.getWidth() - 2));
                ShadowLooper.idleMainLooper();
                AlertDialog sheet = ShadowAlertDialog.getLatestAlertDialog();
                assertNotNull(row.getTitle() + "'s ? opens the sheet", sheet);
                assertEquals(row.getTitle().toString(), HelpSheet.title(sheet).getText().toString());
                assertEquals(row.getSummary().toString(), HelpSheet.text(sheet).getText().toString());
                sheet.dismiss();
                ShadowAlertDialog.reset();
                checked++;
            }
            leavePage();
        }
        assertTrue("only " + checked + " switches had a ?", checked > 100);
    }

    /** A value of [setting] that isn't its default and its row can show. */
    private Object otherValue(Setting<?> setting) {
        Object fallback = setting.defaultValue;
        Preference row = page.findPreference(setting.key);
        if (fallback instanceof Boolean) return !(Boolean) fallback;
        if (fallback instanceof Enum) {
            for (Object each : ((Enum<?>) fallback).getDeclaringClass().getEnumConstants()) if (each != fallback) return each;
        }
        if (row instanceof ListPreference && ((ListPreference) row).getEntryValues() != null) {
            for (CharSequence value : ((ListPreference) row).getEntryValues()) {
                String text = value.toString();
                if (text.equals(String.valueOf(fallback))) continue;
                try {
                    if (fallback instanceof Integer) return Integer.parseInt(text);
                    if (fallback instanceof Float) return Float.parseFloat(text);
                } catch (NumberFormatException notANumber) {
                    continue;
                }
                if (fallback instanceof String) return text;
            }
            // A list filled from Instagram as the screen is built (the like animations) has no
            // choices in a test, so there is nothing else to pick.
            if (fallback instanceof String) return null;
        }
        if (setting instanceof IntegerSetting) {
            IntegerSetting number = (IntegerSetting) setting;
            int step = row instanceof HushgramPreferenceFragment.SliderRow ? ((HushgramPreferenceFragment.SliderRow) row).step : 1;
            int up = number.defaultValue + step;
            return up <= number.maximum() ? up : number.defaultValue - step;
        }
        throw new AssertionError("no other value for " + setting.key);
    }

    @Test public void resetPutsEveryChoiceBackAndUndoRestoresEachOne() throws Exception {
        openDialog();
        int pages = 0;
        Map<Setting<?>, Object> every = new LinkedHashMap<>();
        try {
            for (Object[] category : CATEGORIES) {
                String title = (String) category[1];
                HushgramPreferenceFragment.Heading heading = openPage(title);
                List<Setting<?>> resettable = page.resettable(heading);
                Preference reset = page.getPreferenceScreen().findPreference(HushgramPreferenceFragment.RESET_ROW_KEY);
                if (NO_RESET.contains(title)) {
                    assertTrue(title + " has nothing to put back", resettable.isEmpty());
                    assertNull(title + " has no Reset to defaults", reset);
                    leavePage();
                    continue;
                }
                assertFalse(title + " has choices to put back", resettable.isEmpty());
                assertNotNull(title + " ends with Reset to defaults", reset);
                List<Preference> rows = drawnRows();
                assertSame("the last card on the page", reset, rows.get(rows.size() - 1));

                Map<Setting<?>, Object> changed = new LinkedHashMap<>();
                for (Setting<?> setting : resettable) {
                    // These two would take the page itself away.
                    if (setting == Settings.CATEGORY_PAGES || setting == Settings.CATEGORY_OWN_PAGE) continue;
                    Object other = otherValue(setting);
                    if (other != null) changed.put(setting, other);
                }
                every.putAll(changed);
                Setting.saveAll(changed);
                Map<Setting<?>, Object> mine = new LinkedHashMap<>();
                for (Setting<?> setting : changed.keySet()) mine.put(setting, setting.savedValue());

                tap(reset);
                Utils.awaitBackgroundTasksForTests();
                ShadowLooper.idleMainLooper();
                for (Setting<?> setting : changed.keySet()) {
                    assertEquals(title + ": " + setting.key + " back to its default", setting.defaultValue, setting.savedValue());
                }
                assertTrue(title + ": Undo under the page", dialog.undoShown());
                LinearLayout undoBar = dialog.getView().findViewById(SettingsDialog.UNDO_ID);
                TextView message = (TextView) undoBar.getChildAt(0);
                assertEquals("This page is back to its defaults.", message.getText().toString());
                assertNull("no question first", ShadowAlertDialog.getLatestAlertDialog());
                assertSame("Undo sits under the list, so no row moves", dialog.getView(), undoBar.getParent());

                assertTrue(dialog.getView().findViewById(SettingsDialog.UNDO_ACTION_ID).performClick());
                Utils.awaitBackgroundTasksForTests();
                ShadowLooper.idleMainLooper();
                for (Map.Entry<Setting<?>, Object> entry : mine.entrySet()) {
                    assertEquals(title + ": " + entry.getKey().key + " restored", entry.getValue(), entry.getKey().savedValue());
                }
                assertFalse(dialog.undoShown());
                assertEquals("Settings restored.", ShadowToast.getTextOfLatestToast());
                layoutPage();
                pages++;
                leavePage();
            }
        } finally {
            for (Setting<?> setting : every.keySet()) setting.resetToDefault();
        }
        assertEquals(CATEGORIES.length - NO_RESET.size(), pages);
    }

    /** The locks, Pause, and the choices that stand for a file or a kept history stay as they are. */
    @Test public void resetLeavesTheLocksAndTheFilesAlone() throws Exception {
        List<Setting<?>> kept = List.of(Settings.LOCK_MESSAGES, Settings.LOCK_APP, Settings.LOCK_SAVED,
                Settings.LOCK_EACH_CHAT, Settings.LOCK_AGAIN, Settings.UNLOCK_WITH, Settings.FONT, Settings.EMOJI_FONT,
                Settings.STORY_FONTS, Settings.STORY_EMOJI, Settings.IOS_SHARED_POST_FONT, Settings.NOTO_EMOJI,
                Settings.SETTINGS_HEADER_LOGO,
                Settings.CHAT_BACKGROUND_PICTURE, Settings.HEADER_PICTURE, Settings.VIEWING_HISTORY_DAYS,
                BaseSettings.PAUSED, BaseSettings.DEBUG);
        openDialog();
        List<Setting<?>> every = new ArrayList<>();
        for (Object[] category : CATEGORIES) {
            HushgramPreferenceFragment.Heading heading = openPage((String) category[1]);
            every.addAll(page.resettable(heading));
            if ("Messages".equals(category[1])) {
                assertNotNull("the lock's row is on the page", page.findPreference(Settings.LOCK_MESSAGES.key));
            }
            if ("Settings entry".equals(category[1])) {
                assertNotNull("the header's picture is on the page", page.findPreference(Settings.SETTINGS_HEADER_LOGO.key));
            }
            leavePage();
        }
        assertTrue(every.contains(Settings.SETTINGS_BLACK_LOOK));
        assertTrue(every.contains(Settings.START_ON_FOLLOWING));
        for (Setting<?> setting : kept) assertFalse(setting.key + " stays as it is", every.contains(setting));
    }

    @Test public void aResetWithNothingToPutBackSaysSo() throws Exception {
        openDialog();
        openPage("Feed");
        tap(page.getPreferenceScreen().findPreference(HushgramPreferenceFragment.RESET_ROW_KEY));
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        assertFalse(dialog.undoShown());
        assertEquals("This page is already at its defaults.", ShadowToast.getTextOfLatestToast());
    }

    /**
     * #1091: Reset all settings on the backup page puts every setting back at once, with no question, and
     * Undo under the page puts each one back. With nothing changed it says so.
     */
    @Test public void resetAllActsAtOnceWithUndoUnderThePage() throws Exception {
        for (Setting<?> setting : ConfigurationBackup.eligible().values()) setting.resetToDefault();
        openDialog();
        openPage("Settings backup");
        Preference resetAll = page.getPreferenceScreen().findPreference(HushgramPreferenceFragment.RESET_ALL_ROW_KEY);
        assertNotNull("on the backup page", resetAll);
        assertEquals("Reset all settings", String.valueOf(resetAll.getTitle()));
        try {
            tap(resetAll);
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            assertFalse(dialog.undoShown());
            assertEquals("Every setting is already at its default.", ShadowToast.getTextOfLatestToast());

            Settings.START_ON_FOLLOWING.save(!Settings.START_ON_FOLLOWING.defaultValue);
            Settings.DESCRIPTIONS_BEHIND_INFO.save(!Settings.DESCRIPTIONS_BEHIND_INFO.defaultValue);
            tap(resetAll);
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            assertNull("no question first", ShadowAlertDialog.getLatestAlertDialog());
            assertEquals(Settings.START_ON_FOLLOWING.defaultValue, Settings.START_ON_FOLLOWING.savedValue());
            assertEquals(Settings.DESCRIPTIONS_BEHIND_INFO.defaultValue, Settings.DESCRIPTIONS_BEHIND_INFO.savedValue());
            assertTrue("Undo under the page", dialog.undoShown());
            LinearLayout undoBar = dialog.getView().findViewById(SettingsDialog.UNDO_ID);
            assertEquals("All settings are back to their defaults.", ((TextView) undoBar.getChildAt(0)).getText().toString());

            assertTrue(dialog.getView().findViewById(SettingsDialog.UNDO_ACTION_ID).performClick());
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            assertFalse(dialog.undoShown());
            String restored = ShadowToast.getTextOfLatestToast();
            assertTrue(restored, restored.startsWith("Settings restored."));
            assertEquals(!Settings.START_ON_FOLLOWING.defaultValue, Settings.START_ON_FOLLOWING.savedValue());
            assertEquals(!Settings.DESCRIPTIONS_BEHIND_INFO.defaultValue, Settings.DESCRIPTIONS_BEHIND_INFO.savedValue());
        } finally {
            ConfigurationBackup.forgetUndo();
        }
    }

    @Test public void undoGoesWithThePage() throws Exception {
        openDialog();
        openPage("Feed");
        Settings.START_ON_FOLLOWING.save(!Settings.START_ON_FOLLOWING.defaultValue);
        tap(page.getPreferenceScreen().findPreference(HushgramPreferenceFragment.RESET_ROW_KEY));
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        assertTrue(dialog.undoShown());
        leavePage();
        assertFalse("another page lets the Undo go", dialog.undoShown());
        assertEquals(Settings.START_ON_FOLLOWING.defaultValue, Settings.START_ON_FOLLOWING.savedValue());
    }

    /**
     * Clear viewing history acts at once with Undo under the page, as Reset to defaults has, and
     * Undo puts the whole list back. Leaving the page makes the next clear final.
     */
    @Test public void aHistoryClearHasUndoUnderThePageAndLeavingMakesItFinal() throws Exception {
        android.content.Context context = RuntimeEnvironment.getApplication();
        app.hushgram.extension.instagram.download.ViewingHistory.forgetForTests();
        app.hushgram.extension.instagram.download.ViewingHistory.clear(context);
        try {
            ViewingHistoryRows.add(context, app.hushgram.extension.instagram.download.ViewingHistory.Kind.POST, "1_9", "ann", 1_000L);
            ViewingHistoryRows.add(context, app.hushgram.extension.instagram.download.ViewingHistory.Kind.REEL, "2_9", "bob", 2_000L);
            Utils.awaitBackgroundTasksForTests();
            openDialog();
            openPage("Viewing history");
            Preference clear = page.getPreferenceScreen().findPreference(HushgramPreferenceFragment.CLEAR_VIEWING_HISTORY);
            tap(clear);
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            assertEquals(0, app.hushgram.extension.instagram.download.ViewingHistory.entries(context).size());
            assertNull("no question first", ShadowAlertDialog.getLatestAlertDialog());
            assertTrue("Undo under the page", dialog.undoShown());
            LinearLayout undoBar = dialog.getView().findViewById(SettingsDialog.UNDO_ID);
            assertEquals("Viewing history cleared.", ((TextView) undoBar.getChildAt(0)).getText().toString());

            assertTrue(dialog.getView().findViewById(SettingsDialog.UNDO_ACTION_ID).performClick());
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            assertFalse(dialog.undoShown());
            assertEquals("List restored.", ShadowToast.getTextOfLatestToast());
            assertEquals(2, app.hushgram.extension.instagram.download.ViewingHistory.entries(context).size());

            tap(clear);
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            assertTrue(dialog.undoShown());
            leavePage();
            assertFalse("another page lets the Undo go", dialog.undoShown());
            app.hushgram.extension.instagram.download.ViewingHistory.forgetForTests();
            assertEquals("the clear is final", 0, app.hushgram.extension.instagram.download.ViewingHistory.entries(context).size());
        } finally {
            app.hushgram.extension.instagram.download.ViewingHistory.clear(context);
            app.hushgram.extension.instagram.download.ViewingHistory.forgetForTests();
        }
    }

    /** Clear story viewers has the same Undo under the page, and leaving makes the next clear final. */
    @Test public void clearStoryViewersHasUndoAndLeavingMakesItFinal() throws Exception {
        android.content.Context context = RuntimeEnvironment.getApplication();
        StoryViewersRows.forget();
        StoryViewers.clear(context);
        try {
            long now = System.currentTimeMillis();
            StoryViewersRows.keep(context, "101", now - 86_400_000L, 1, now, "11", "someone");
            StoryViewersRows.keep(context, "102", now - 3_600_000L, 1, now, "12", "another");
            clearHasUndoAndLeavingMakesItFinal("Stories", HushgramPreferenceFragment.CLEAR_STORY_VIEWERS,
                    "Story viewers cleared.", () -> StoryViewers.count(context), StoryViewersRows::forget);
        } finally {
            StoryViewers.clear(context);
            StoryViewersRows.forget();
        }
    }

    /** Clear sent requests has the same Undo under the page, and leaving makes the next clear final. */
    @Test public void clearSentRequestsHasUndoAndLeavingMakesItFinal() throws Exception {
        SentRequestsRows.clear();
        try {
            SentRequestsRows.request("me", "1", "amy", "", "", 1_000L);
            SentRequestsRows.request("other", "2", "zed", "", "", 2_000L);
            clearHasUndoAndLeavingMakesItFinal("Profiles", HushgramPreferenceFragment.CLEAR_SENT_REQUESTS,
                    "Sent requests cleared.", () -> SentRequests.all(null).size(), SentRequestsRows::forget);
        } finally {
            SentRequestsRows.clear();
        }
    }

    /** Clear profile history has the same Undo under the page, and leaving makes the next clear final. */
    @Test public void clearProfileHistoryHasUndoAndLeavingMakesItFinal() throws Exception {
        android.content.Context context = RuntimeEnvironment.getApplication();
        ProfileHistoryRows.forget();
        ProfileHistory.clear(context);
        try {
            long now = System.currentTimeMillis();
            ProfileHistoryRows.visit(context, "1", "someone", "a bio", "", now - 2_000L);
            ProfileHistoryRows.visit(context, "1", "someone.else", "a bio", "", now - 1_000L);
            clearHasUndoAndLeavingMakesItFinal("Profiles", HushgramPreferenceFragment.CLEAR_PROFILE_HISTORY,
                    "Profile history cleared.", () -> ProfileHistory.past(context).size(), ProfileHistoryRows::forget);
        } finally {
            ProfileHistory.clear(context);
            ProfileHistoryRows.forget();
        }
    }

    /**
     * [clearKey] on [title]'s page empties the list at once with [message] and Undo under the page,
     * no question first. Undo puts every one of [count] back, on disk too once [forget] drops what's
     * in memory. A second clear then a leave makes it final.
     */
    private void clearHasUndoAndLeavingMakesItFinal(String title, String clearKey, String message,
                                                    java.util.function.IntSupplier count, Runnable forget) throws Exception {
        int kept = count.getAsInt();
        assertTrue(title + ": something to clear", kept > 0);
        openDialog();
        openPage(title);
        Preference clear = page.getPreferenceScreen().findPreference(clearKey);
        assertNotNull(clearKey + " on " + title, clear);
        tap(clear);
        settle();
        assertEquals(0, count.getAsInt());
        assertNull("no question first", ShadowAlertDialog.getLatestAlertDialog());
        assertTrue("Undo under the page", dialog.undoShown());
        LinearLayout undoBar = dialog.getView().findViewById(SettingsDialog.UNDO_ID);
        assertEquals(message, ((TextView) undoBar.getChildAt(0)).getText().toString());

        assertTrue(dialog.getView().findViewById(SettingsDialog.UNDO_ACTION_ID).performClick());
        settle();
        assertFalse(dialog.undoShown());
        assertEquals("List restored.", ShadowToast.getTextOfLatestToast());
        assertEquals("Undo puts them all back", kept, count.getAsInt());
        forget.run();
        assertEquals("back on disk too", kept, count.getAsInt());

        tap(clear);
        settle();
        assertTrue(dialog.undoShown());
        leavePage();
        assertFalse("another page lets the Undo go", dialog.undoShown());
        forget.run();
        assertEquals("the clear is final", 0, count.getAsInt());
    }

    private static void settle() throws Exception {
        for (int pass = 0; pass < 2; pass++) {
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
        }
    }

    @Test public void aRestartSwitchOffersTheRestartAtOnceAndComesBackToItsPage() throws Exception {
        openDialog();
        HushgramPreferenceFragment.Heading feed = openPage("Feed");
        View bar = dialog.getView().findViewById(SettingsDialog.RESTART_ID);
        assertEquals(View.GONE, bar.getVisibility());
        List<Preference> before = drawnRows();
        TwoStatePreference following = (TwoStatePreference) page.findPreference(Settings.START_ON_FOLLOWING.key);
        following.setChecked(!following.isChecked());
        ShadowLooper.idleMainLooper();
        assertEquals("the prompt shows at once", View.VISIBLE, bar.getVisibility());
        assertEquals("no row moves", before, drawnRows());
        assertEquals("the restart opens this page again", feed.getKey(), page.currentPage());
    }

    /**
     * Restart now is a solid green button with white bold text in every look, so a change that waits
     * on a restart stands out from the rows (Matt, 2026-12-03: "make it green or more obvious").
     */
    @Test public void restartNowIsAGreenButtonInEveryLook() throws Exception {
        openDialog();
        openPage("Feed");
        TextView bar = dialog.getView().findViewById(SettingsDialog.RESTART_ID);
        TwoStatePreference following = (TwoStatePreference) page.findPreference(Settings.START_ON_FOLLOWING.key);
        following.setChecked(!following.isChecked());
        ShadowLooper.idleMainLooper();
        assertEquals(View.VISIBLE, bar.getVisibility());
        assertEquals(Color.WHITE, bar.getCurrentTextColor());
        // Its bold text is read in SettingsDialogBoundaryTest, where the real fonts load.
        Drawable surface = ((android.graphics.drawable.RippleDrawable) bar.getBackground()).getDrawable(0);
        assertEquals(SettingsDialog.RESTART_GREEN, ((GradientDrawable) surface).getColor().getDefaultColor());
        assertTrue("raised above the page", bar.getElevation() > 0);
        contrast("every look", "Restart now's text", Color.WHITE, SettingsDialog.RESTART_GREEN, 4.5);
        Map<String, ScreenColors> looks = new LinkedHashMap<>();
        looks.put("default", ScreenColors.DEFAULT);
        looks.put("black", ScreenColors.BLACK);
        looks.put("charcoal", new ScreenColors(false));
        looks.put("light", ScreenColors.LIGHT);
        looks.put("instagram-light", ScreenColors.INSTAGRAM_LIGHT);
        looks.put("instagram-dark", ScreenColors.INSTAGRAM_DARK);
        for (Map.Entry<String, ScreenColors> look : looks.entrySet()) {
            contrast(look.getKey(), "Restart now on the page", SettingsDialog.RESTART_GREEN, look.getValue().background, 3.0);
        }
    }

    /**
     * "Tap to apply changes" sits in the middle of the green bar (Matt, 2026-12-03), with the
     * restart glyph's tile and the chevron the same distance in from either end.
     */
    @Test public void restartNowTextSitsInTheMiddleOfTheBar() throws Exception {
        openDialog();
        openPage("Feed");
        TextView bar = dialog.getView().findViewById(SettingsDialog.RESTART_ID);
        TwoStatePreference following = (TwoStatePreference) page.findPreference(Settings.START_ON_FOLLOWING.key);
        following.setChecked(!following.isChecked());
        ShadowLooper.idleMainLooper();
        assertEquals(View.VISIBLE, bar.getVisibility());
        int width = 1000;
        bar.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        bar.layout(0, 0, width, bar.getMeasuredHeight());
        android.text.Layout text = bar.getLayout();
        assertEquals("one line at this width", 1, text.getLineCount());
        float middle = bar.getCompoundPaddingLeft() + text.getLineLeft(0) + text.getLineWidth(0) / 2f;
        float dp = bar.getResources().getDisplayMetrics().density;
        assertEquals("the text's middle is the bar's", width / 2f, middle, dp);
        Drawable[] ends = bar.getCompoundDrawablesRelative();
        assertEquals("the tile and the chevron take the same width", ends[0].getBounds().width(), ends[2].getBounds().width());
        assertEquals("both ends keep the same padding", bar.getPaddingStart(), bar.getPaddingEnd());
    }

    private static double luminance(int color) {
        return 0.2126 * linear(Color.red(color)) + 0.7152 * linear(Color.green(color)) + 0.0722 * linear(Color.blue(color));
    }

    private static double linear(int component) {
        double value = component / 255.0;
        return value <= 0.03928 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    private static double ratio(int a, int b) {
        double one = luminance(a), two = luminance(b);
        return (Math.max(one, two) + 0.05) / (Math.min(one, two) + 0.05);
    }

    private static void contrast(String look, String label, int foreground, int background, double minimum) {
        double ratio = ratio(foreground, background);
        System.out.println(String.format(Locale.US, "contrast %s %s #%06X on #%06X = %.2f", look, label,
                foreground & 0xFFFFFF, background & 0xFFFFFF, ratio));
        assertTrue(String.format(Locale.US, "%s %s: %.2f, needs %.1f", look, label, ratio, minimum), ratio >= minimum);
    }

    @Test public void anOffSwitchStaysVisibleOnEveryLook() {
        Map<String, ScreenColors> looks = new LinkedHashMap<>();
        looks.put("default", ScreenColors.DEFAULT);
        looks.put("black", ScreenColors.BLACK);
        looks.put("charcoal", new ScreenColors(false));
        looks.put("light", ScreenColors.LIGHT);
        looks.put("instagram-light", ScreenColors.INSTAGRAM_LIGHT);
        looks.put("instagram-dark", ScreenColors.INSTAGRAM_DARK);
        for (Map.Entry<String, ScreenColors> look : looks.entrySet()) {
            ScreenColors colors = look.getValue();
            for (int surface : new int[]{colors.rows, colors.background}) {
                contrast(look.getKey(), "off track", colors.switchOff, surface, 3.0);
                contrast(look.getKey(), "on track", colors.switchOn, surface, 3.0);
            }
            contrast(look.getKey(), "off knob on its track", colors.offThumb(), colors.switchOff, 3.0);
            contrast(look.getKey(), "on knob on its track", colors.onAccent, colors.switchOn, 3.0);
            contrast(look.getKey(), "title", colors.title, colors.rows, 4.5);
            contrast(look.getKey(), "summary", colors.summary, colors.rows, 4.5);
            contrast(look.getKey(), "section name", colors.heading, colors.background, 4.5);
            contrast(look.getKey(), "? mark", colors.hint, colors.rows, 3.0);
        }
    }

    @Test public void aDrawnSwitchWearsThoseColours() throws Exception {
        openDialog();
        openPage("Feed");
        ScreenColors colors = ScreenColors.current();
        TwoStatePreference following = (TwoStatePreference) page.findPreference(Settings.START_ON_FOLLOWING.key);
        Switch toggle = render(following).findViewById(android.R.id.switch_widget);
        int[] offState = {android.R.attr.state_enabled};
        int[] onState = {android.R.attr.state_enabled, android.R.attr.state_checked};
        assertEquals(colors.switchOff, toggle.getTrackTintList().getColorForState(offState, 0));
        assertEquals(colors.offThumb(), toggle.getThumbTintList().getColorForState(offState, 0));
        assertEquals(colors.switchOn, toggle.getTrackTintList().getColorForState(onState, 0));
        assertEquals(colors.onAccent, toggle.getThumbTintList().getColorForState(onState, 0));
        assertTrue("never the PR's 1.5:1 track", ratio(colors.switchOff, colors.rows) >= 3.0);
    }

    @Test public void theHelpSheetKeepsGotItAndTheTextOfTheRow() {
        controller = Robolectric.buildActivity(Activity.class).setup();
        AlertDialog sheet = DescriptionInfo.show(controller.get(), "Hide ads", "Leaves sponsored posts out of the feed.");
        assertTrue(sheet.isShowing());
        assertEquals("Hide ads", HelpSheet.title(sheet).getText().toString());
        assertEquals("Leaves sponsored posts out of the feed.", HelpSheet.text(sheet).getText().toString());
        assertTrue(Objects.requireNonNull(HelpSheet.gotIt(sheet)).performClick());
        ShadowLooper.idleMainLooper();
        assertFalse(sheet.isShowing());
    }
}
