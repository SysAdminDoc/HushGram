/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;
import android.text.Layout;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ListAdapter;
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
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Categories expand directly under their buttons, without repeating their title or introduction.
 * Rows share rounded cards under the section buttons, every row leads with a decorative icon, and
 * only a row that opens something ends in a chevron. Text still wraps at twice the size.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37}, qualifiers = "w320dp-h640dp-xhdpi")
@SuppressWarnings("deprecation")
public class SettingsCardsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
        // The charcoal cards and category lines the page draws while it follows dark mode is off.
        Settings.SETTINGS_BLACK_LOOK.save(false);
    }

    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        ScreenColors.shown = null;
        Settings.SETTINGS_BLACK_LOOK.resetToDefault();
        Settings.CATEGORY_PAGES.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        RuntimeEnvironment.setFontScale(1f);
        SettingsEntry.onClosedByUser();
    }

    private void open(boolean pages, EnumSet<PatchFamily> build) throws Exception {
        Settings.CATEGORY_PAGES.save(pages);
        PatchFamily.inBuildForTests = build;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
    }

    private List<Preference> onScreen() {
        PreferenceScreen screen = page.getPreferenceScreen();
        List<Preference> shown = new ArrayList<>();
        for (int i = 0; i < screen.getPreferenceCount(); i++) shown.add(screen.getPreference(i));
        return shown;
    }

    private List<Preference> categoryRows() {
        List<Preference> rows = new ArrayList<>();
        for (Preference item : onScreen()) {
            if (item instanceof HushgramPreferenceFragment.Heading && ((HushgramPreferenceFragment.Heading) item).collapsible
                    && !HushgramPreferenceFragment.SUSPENDED_KEY.equals(item.getKey())) rows.add(item);
        }
        return rows;
    }

    private Preference categoryRow(String title) {
        for (Preference row : categoryRows()) if (title.contentEquals(row.getTitle())) return row;
        throw new AssertionError("no row for " + title);
    }

    @SuppressWarnings("unchecked")
    private <T extends Preference> T titled(String title) {
        for (Preference item : onScreen()) {
            // The chips' row has no title.
            if (item.getTitle() != null && title.contentEquals(item.getTitle())) return (T) item;
            if (!(item instanceof PreferenceCategory)) continue;
            PreferenceCategory group = (PreferenceCategory) item;
            for (int i = 0; i < group.getPreferenceCount(); i++) {
                if (title.contentEquals(group.getPreference(i).getTitle())) return (T) group.getPreference(i);
            }
        }
        throw new AssertionError("nothing titled " + title);
    }

    private void tap(Preference row) {
        assertTrue(row.getOnPreferenceClickListener().onPreferenceClick(row));
        ShadowLooper.idleMainLooper();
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

    /** The surface a row draws its slice of its card with: round at the card's ends only. */
    private static ScreenColors.CardSurface card(View row) {
        Drawable background = row.getBackground();
        if (background instanceof RippleDrawable) background = ((RippleDrawable) background).getDrawable(0);
        assertTrue("no card surface behind the row: " + background, background instanceof ScreenColors.CardSurface);
        return (ScreenColors.CardSurface) background;
    }

    /** Round like a card's end, as southstar21's 14 dp. */
    private static boolean roundedTop(ScreenColors.CardSurface card) {
        return card.topRadius() == dp(14);
    }

    private static boolean roundedBottom(ScreenColors.CardSurface card) {
        return card.bottomRadius() == dp(14);
    }

    private static float dp(int value) {
        return value * RuntimeEnvironment.getApplication().getResources().getDisplayMetrics().density;
    }

    private static boolean hasChevron(View row) {
        View chevron = row.findViewWithTag(ScreenColors.CHEVRON);
        return chevron != null && chevron.getVisibility() == View.VISIBLE
                && ((View) chevron.getParent()).getVisibility() == View.VISIBLE;
    }

    @Test public void everyCategoryExpandsItsControlsBelowTheSameButton() throws Exception {
        open(true, EnumSet.allOf(PatchFamily.class));
        List<Preference> categories = categoryRows();
        assertEquals("every category, Pause and diagnostics included", 25, categories.size());
        for (Preference row : categories) {
            HushgramPreferenceFragment.Heading group = (HushgramPreferenceFragment.Heading) row;
            assertEquals(0, group.getPreferenceCount());
            tap(group);
            assertSame(group, categoryRow(group.getTitle().toString()));
            assertTrue(group.getTitle() + " has controls", group.getPreferenceCount() > 0);
            assertEquals(group.intro, group.getSummary());
            assertTrue(group.getSummary().length() <= 90);
            ListAdapter adapter = page.getPreferenceScreen().getRootAdapter();
            int at = -1;
            for (int i = 0; i < adapter.getCount(); i++) if (adapter.getItem(i) == group) at = i;
            assertTrue(at >= 0);
            assertSame("no duplicate heading or intro separates the controls", group.getPreference(0), adapter.getItem(at + 1));
            assertEquals(categories, categoryRows());
            tap(group);
            assertEquals(0, group.getPreferenceCount());
        }
    }

    @Test public void searchAndTheLongListUsePlainHeadingsThenRestoreTheExpandedButton() throws Exception {
        open(true, EnumSet.of(PatchFamily.HIDE_ADS, PatchFamily.FOLLOWING_FEED));
        HushgramPreferenceFragment.Heading feed = (HushgramPreferenceFragment.Heading) categoryRow("Feed");
        tap(feed);
        assertTrue(feed.isSelectable());
        page.searchSettings("Hide ads");
        assertFalse(feed.isSelectable());
        assertNull(feed.getSummary());
        page.searchSettings("");
        assertTrue(feed.isSelectable());
        assertTrue(feed.expanded);
        assertEquals(feed.intro, feed.getSummary());
        Settings.CATEGORY_PAGES.save(false);
        page.searchSettings("");
        assertFalse(feed.isSelectable());
        assertNull(feed.getSummary());
        ShadowLooper.idleMainLooper();
        assertFalse(hasChevron(render(feed)));
    }

    /**
     * The space above a card that no label sits over is the row's own padding, but the card starts
     * below it: the card used to be painted over it, an empty band at its top that pushed its text
     * (Restart Instagram, a page's Reset to defaults) below the middle.
     */
    @Test public void theSpaceAboveACardIsNotPaintedAsPartOfIt() throws Exception {
        open(true, EnumSet.of(PatchFamily.FOLLOWING_FEED));
        Preference restart = page.findPreference(HushgramPreferenceFragment.RESTART_ROW_KEY);
        assertNotNull("the App card is on the page", restart);
        List<Preference> rows = new ArrayList<>(categoryRows());
        rows.add(restart);
        for (Preference row : rows) {
            View view = render(row);
            ScreenColors.CardSurface surface = card(view);
            assertEquals("the padding above the text is the row's own plus the space above its card: " + row.getTitle(),
                    dp(10) + surface.topInset(), view.getPaddingTop(), 0.5f);
            assertTrue("that space is the section gap or nothing: " + row.getTitle(),
                    surface.topInset() == 0 || surface.topInset() == dp(ScreenColors.SECTION_GAP_DP));
        }
    }

    @Test public void aSectionsRowsShareOneRoundedCard() throws Exception {
        open(false, EnumSet.of(PatchFamily.FOLLOWING_FEED));
        Preference first = page.findPreference(Settings.START_ON_FOLLOWING.key);
        Preference middle = page.findPreference(Settings.ONLY_FOLLOWING.key);
        Preference last = page.findPreference(Settings.FAVORITES_TAB_TARGET.key);
        assertSame("one section holds them all", first.getParent(), last.getParent());
        assertTrue(ScreenColors.opensCard(first));
        assertFalse(ScreenColors.closesCard(first));
        assertFalse(ScreenColors.opensCard(middle));
        assertFalse(ScreenColors.closesCard(middle));
        assertFalse(ScreenColors.opensCard(last));
        assertTrue(ScreenColors.closesCard(last));

        ScreenColors.CardSurface top = card(render(first));
        assertTrue(roundedTop(top));
        assertFalse(roundedBottom(top));
        ScreenColors.CardSurface inside = card(render(middle));
        assertFalse(roundedTop(inside));
        assertFalse(roundedBottom(inside));
        assertEquals("rows meet with a hairline and square corners", 0f, inside.topRadius(), 0f);
        ScreenColors.CardSurface bottom = card(render(last));
        assertFalse(roundedTop(bottom));
        assertTrue(roundedBottom(bottom));
        assertEquals("the card takes the page's colours", ScreenColors.DEFAULT.card, top.color());
    }

    /**
     * #642, #650: the categories go by group, each group's name over its first one, and a group's
     * categories share one card, round at its ends with small corners where its rows meet.
     */
    @Test public void theOverviewGroupsCategoriesIntoConnectedCards() throws Exception {
        open(true, EnumSet.of(PatchFamily.HIDE_ADS, PatchFamily.FOLLOWING_FEED, PatchFamily.NOTIFICATION_GROUPS));
        List<Preference> rows = categoryRows();
        Preference entry = categoryRow("Settings entry");
        Preference backup = categoryRow("Settings backup");
        Preference about = categoryRow("About");
        Preference first = categoryRow("Ads and privacy");
        assertSame("the list starts with the everyday controls", first, rows.get(0));
        assertTrue("Settings entry comes after the everyday controls, before backup: " + rows,
                rows.indexOf(entry) > rows.indexOf(categoryRow("Feed")) && rows.indexOf(entry) < rows.indexOf(backup));
        Preference pause = categoryRow("Pause and diagnostics");
        assertEquals("Pause and diagnostics folds between backup and About: " + rows,
                List.of(backup, pause, about), rows.subList(rows.indexOf(backup), rows.size()));
        List<Preference> screen = onScreen();
        int labels = 0;
        for (Preference row : rows) {
            int at = screen.indexOf(row);
            Preference above = screen.get(at - 1);
            boolean leads = above instanceof CategoryGroups.Label;
            int group = CategoryGroups.of((PreferenceCategory) row);
            if (leads) {
                labels++;
                assertEquals("its group's name", CategoryGroups.title(group), above.getTitle());
            } else {
                assertEquals(row.getTitle() + " follows its group", group, CategoryGroups.of((PreferenceCategory) above));
            }
            assertEquals(row.getTitle() + " opens its group's card only first", leads, ScreenColors.opensCard(row));
            Preference below = at + 1 < screen.size() ? screen.get(at + 1) : null;
            assertEquals(row.getTitle() + " closes its group's card only last",
                    below instanceof CategoryGroups.Label, ScreenColors.closesCard(row));
        }
        assertTrue("a name for each group shown: " + labels, labels >= 3);
        View name = render(screen.get(screen.indexOf(first) - 1));
        assertNull("a group's name is no card", name.getBackground());
        assertTrue("and reads as a heading", name.isAccessibilityHeading());
        Preference report = page.findPreference(HushgramPreferenceFragment.REPORT_ROW_KEY);
        assertFalse(ScreenColors.opensCard(report));
        assertFalse(ScreenColors.closesCard(report));
        Preference support = page.findPreference(HushgramPreferenceFragment.SUPPORT_ROW_KEY);
        assertFalse(ScreenColors.opensCard(support));
        assertTrue(ScreenColors.closesCard(support));
        assertNull("the active status strip is absent", page.getPreferenceScreen().findPreference("hushgram_status"));
        assertEquals(SettingsHeader.KEY, onScreen().get(0).getKey());
        assertEquals("hushgram_settings_search", onScreen().get(1).getKey());
        assertTrue("a card's top is round", roundedTop(card(render(first))));
        ScreenColors.CardSurface inside = card(render(backup));
        assertFalse(roundedTop(inside));
        assertFalse(roundedBottom(inside));
        assertEquals("rows meet with a hairline and square corners", 0f, inside.topRadius(), 0f);
        assertTrue("and its bottom", roundedBottom(card(render(support))));
        View drawn = render(entry);
        ImageView icon = drawn.findViewById(android.R.id.icon);
        assertNull("the line icon has no decorative tile", icon.getBackground());
        assertTrue("rows keep a touch target", drawn.getHeight() >= 48 * drawn.getResources().getDisplayMetrics().density);
    }

    @Test public void onlyARowThatOpensSomethingEndsInAChevron() throws Exception {
        open(true, EnumSet.of(PatchFamily.HIDE_ADS));
        Preference ads = categoryRow("Ads and privacy");
        assertTrue("a category button expands its controls", hasChevron(render(ads)));
        tap(ads);
        assertNull("an active status card does not take space", page.getPreferenceScreen().findPreference("hushgram_status"));
        tap(categoryRow("Settings entry"));
        assertTrue("a list row opens its choices",
                hasChevron(render(page.findPreference(Settings.NAVIGATION_SETTINGS_TARGET.key))));
        tap(categoryRow("Settings entry"));
        tap(categoryRow("About"));
        assertFalse("Version only reports", hasChevron(render(titled("Version"))));
        assertTrue("Licenses opens a dialog", hasChevron(render(titled("Licenses"))));
    }

    @Test public void everyRowLeadsWithAnIconAScreenReaderSkips() throws Exception {
        open(false, EnumSet.allOf(PatchFamily.class));
        int rows = 0;
        for (Preference item : onScreen()) {
            // The search field draws its magnifier inside the field, not as a row's icon.
            if ("hushgram_settings_search".equals(item.getKey())) continue;
            if (!(item instanceof PreferenceCategory)) {
                assertNotNull(item.getTitle() + " has no icon", item.getIcon());
                continue;
            }
            PreferenceCategory group = (PreferenceCategory) item;
            for (int i = 0; i < group.getPreferenceCount(); i++, rows++) {
                Preference row = group.getPreference(i);
                assertNotNull(group.getTitle() + " > " + row.getTitle() + " has no icon", row.getIcon());
            }
        }
        assertTrue("too few rows to mean anything: " + rows, rows > 100);

        Preference toggle = page.findPreference(Settings.HIDE_ADS.key);
        View row = render(toggle);
        ImageView icon = row.findViewById(android.R.id.icon);
        assertNotNull(icon);
        assertEquals(View.VISIBLE, icon.getVisibility());
        assertEquals("the icon is decoration", View.IMPORTANT_FOR_ACCESSIBILITY_NO, icon.getImportantForAccessibility());
        assertNull(icon.getContentDescription());
        AccessibilityNodeInfo node = row.createAccessibilityNodeInfo();
        assertEquals("the switch still reads its name and explanation, and nothing else",
                toggle.getTitle() + "\n" + toggle.getSummary(), String.valueOf(node.getContentDescription()));
        node.recycle();
    }

    @Test public void aCategoryButtonReadsItsLabelAndSkipsTheDecorativeIcon() throws Exception {
        open(true, EnumSet.of(PatchFamily.HIDE_ADS, PatchFamily.FOLLOWING_FEED));
        Preference feed = categoryRow("Feed");
        assertNotNull(feed.getIcon());
        View row = render(feed);
        ImageView icon = row.findViewById(android.R.id.icon);
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, icon.getImportantForAccessibility());
        AccessibilityNodeInfo node = row.createAccessibilityNodeInfo();
        assertEquals(Button.class.getName(), String.valueOf(node.getClassName()));
        assertTrue(String.valueOf(node.getContentDescription()).startsWith(feed.getTitle() + "\n" + feed.getSummary()));
        node.recycle();
    }

    @Test public void aRowsIconFollowsTheWordsOfItsKey() {
        String fallback = SettingsIcons.FEED;
        assertSame(SettingsIcons.SEARCH, SettingsIcons.forKey(Settings.DONT_SAVE_RECENT_SEARCHES.key, fallback));
        assertSame(SettingsIcons.DOWNLOADS, SettingsIcons.forKey(Settings.DOWNLOAD_REELS.key, fallback));
        assertSame(SettingsIcons.LOCK, SettingsIcons.forKey(Settings.LOCK_MESSAGES.key, fallback));
        assertSame(SettingsIcons.LIKE, SettingsIcons.forKey(Settings.SHOW_HIDDEN_LIKE_COUNTS.key, fallback));
        assertSame(SettingsIcons.HIDDEN, SettingsIcons.forKey(Settings.VIEW_STORIES_ANONYMOUSLY.key, fallback));
        assertSame("whole words only: block isn't lock", SettingsIcons.STORIES,
                SettingsIcons.forKey(Settings.BLOCK_STORY_AUTO_ADVANCE.key, fallback));
        assertSame(fallback, SettingsIcons.forKey(Settings.HIDE_SUGGESTED_POSTS.key, fallback));
        assertSame(fallback, SettingsIcons.forKey(null, fallback));
    }

    @Test public void aHistoryRowWearsTheClockAndClearingOneKeepsTheBin() {
        String fallback = SettingsIcons.FEED;
        assertSame(SettingsIcons.UPDATES, SettingsIcons.forKey(Settings.VIEWING_HISTORY.key, fallback));
        assertSame(SettingsIcons.DELETE, SettingsIcons.forKey(HushgramPreferenceFragment.CLEAR_VIEWING_HISTORY, fallback));
        assertSame("an earlier word still wins", SettingsIcons.DOWNLOADS,
                SettingsIcons.forKey(HushgramPreferenceFragment.CLEAR_DOWNLOAD_HISTORY, fallback));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void textWrapsAndTheCardsGrowAtTwiceTheSize() throws Exception {
        RuntimeEnvironment.setFontScale(2f);
        open(true, EnumSet.of(PatchFamily.HIDE_ADS));
        Preference adsRow = categoryRow("Ads and privacy");
        assertWhole(render(adsRow));
        tap(adsRow);
        View header = render(adsRow);
        TextView summary = header.findViewById(android.R.id.summary);
        assertTrue("the category description wraps", summary.getLayout().getLineCount() > 1);
        assertTrue(header.isAccessibilityHeading());
        assertWhole(header);
        assertWhole(render(page.findPreference(Settings.HIDE_ADS.key)));
    }

    /** Every line of [row]'s text is drawn in full, inside the row. */
    private static void assertWhole(View row) {
        int texts = 0;
        for (int which : new int[]{android.R.id.title, android.R.id.summary}) {
            TextView text = row.findViewById(which);
            if (text == null || text.getVisibility() != View.VISIBLE || text.getText().length() == 0) continue;
            texts++;
            Layout layout = text.getLayout();
            assertNotNull(text.getText() + " was never laid out", layout);
            for (int line = 0; line < layout.getLineCount(); line++) {
                assertEquals(text.getText() + " line " + line + " is cut short", 0, layout.getEllipsisCount(line));
            }
            assertTrue(text.getText() + " is taller than its view",
                    layout.getHeight() <= text.getHeight() - text.getTotalPaddingTop() - text.getTotalPaddingBottom() + 1);
            int bottom = text.getHeight();
            for (View at = text; at != row; at = (View) at.getParent()) bottom += at.getTop();
            assertTrue(text.getText() + " runs past the bottom of its row", bottom <= row.getHeight());
        }
        assertTrue("the row drew no text", texts > 0);
    }
}
