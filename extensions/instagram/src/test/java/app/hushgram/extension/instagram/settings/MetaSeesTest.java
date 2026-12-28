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
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;
import android.preference.TwoStatePreference;
import android.text.Spanned;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.EnumSetting;
import app.hushgram.extension.shared.settings.Setting;

/** The red "!" and the red line on a switch Meta can see, and on no other (Matt, 2026-12-03). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class MetaSeesTest {
    private static final String DESCRIPTION = "Holds back the seen record, so the poster doesn't see you in their viewers.";
    private static final String LINE = "Meta can see this. Using it can get your account suspended.";
    /** What the row shows: the red mark's character, then the short line. */
    private static final String SHOWN = "! Meta can see this.";

    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private FrameLayout parent;

    @Before public void prepare() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(false);
        controller = Robolectric.buildActivity(Activity.class).setup();
        parent = new FrameLayout(controller.get());
        controller.get().setContentView(parent);
    }

    @After public void close() {
        Settings.DESCRIPTIONS_BEHIND_INFO.resetToDefault();
        // Turn all of these off also turns off the marked switches that start on (Save photos at full
        // size), and the saved value outlives the test for every class after this one in the JVM.
        for (Setting<?> setting : MetaSees.SETTINGS) setting.resetToDefault();
        DescriptionInfo.searching = false;
        PatchFamily.inBuildForTests = null;
        ScreenColors.shown = null;
        controller.close();
    }

    private SwitchPreference marked() {
        SwitchPreference row = HushgramPreferenceFragment.toggle(controller.get(), Settings.VIEW_STORIES_ANONYMOUSLY,
                "View stories anonymously", DESCRIPTION);
        row.setPersistent(false);
        HushgramPreferenceFragment.mark(row, SettingsIcons.STORIES);
        return row;
    }

    private SwitchPreference unmarked() {
        SwitchPreference row = HushgramPreferenceFragment.toggle(controller.get(), Settings.HIDE_ADS,
                "Hide ads", "Takes ads out of the feed.");
        row.setPersistent(false);
        HushgramPreferenceFragment.mark(row, SettingsIcons.BLOCK);
        return row;
    }

    private View bind(Preference row, View recycled) {
        View view = row.getView(recycled, parent);
        view.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        return view;
    }

    private static int red() {
        return MetaSees.red(ScreenColors.current());
    }

    /**
     * A marked switch ends with a short red line led by the red ! (the 2026-12-28 redesign), with no
     * icon at the row's start: the risk notice and a screen reader carry the whole sentence.
     */
    @Test public void aMarkedSwitchEndsWithTheShortRedLineLedByTheRedMark() {
        View view = bind(marked(), null);
        ImageView icon = view.findViewById(android.R.id.icon);
        assertFalse("no red ! in the icon's place", icon.isShown() && icon.getDrawable() instanceof MetaSees.Bang);
        TextView summary = view.findViewById(android.R.id.summary);
        assertEquals(View.VISIBLE, summary.getVisibility());
        assertEquals(DESCRIPTION + "\n" + SHOWN, summary.getText().toString());
        Spanned text = (Spanned) summary.getText();
        MetaSees.Line[] lines = text.getSpans(0, text.length(), MetaSees.Line.class);
        assertEquals(1, lines.length);
        assertEquals("only the last line is red", DESCRIPTION.length() + 1, text.getSpanStart(lines[0]));
        assertEquals(text.length(), text.getSpanEnd(lines[0]));
        assertEquals(red(), lines[0].getForegroundColor());
        MetaSees.BangSpan[] marks = text.getSpans(0, text.length(), MetaSees.BangSpan.class);
        assertEquals("the red ! leads the line", 1, marks.length);
        assertEquals(DESCRIPTION.length() + 1, text.getSpanStart(marks[0]));
        assertEquals(red(), marks[0].color);
    }

    /** On Settings Meta can see the page says what they risk once, so each row names its category alone. */
    @Test public void onTheMetaPageARowNamesItsCategoryInPlaceOfTheLine() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        SwitchPreference row = marked();
        MetaSees.placeIn(row, "Stories");
        TextView summary = bind(row, null).findViewById(android.R.id.summary);
        assertEquals(View.VISIBLE, summary.getVisibility());
        assertEquals("Stories", summary.getText().toString());
        Spanned text = (Spanned) summary.getText();
        assertEquals("no red !", 0, text.getSpans(0, text.length(), MetaSees.BangSpan.class).length);
    }

    /** The row's own summary stays its own, so a search for its words finds what it always found. */
    @Test public void theRowsOwnSummaryIsUntouched() {
        SwitchPreference row = marked();
        bind(row, null);
        assertEquals(DESCRIPTION, String.valueOf(row.getSummary()));
    }

    /** With descriptions behind the "i", the description goes there and the red line stays in sight. */
    @Test public void behindTheInfoMarkTheRedLineStays() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        View view = bind(marked(), null);
        TextView title = view.findViewById(android.R.id.title);
        TextView summary = view.findViewById(android.R.id.summary);
        assertTrue("the i is still at the title's end", title.getCompoundDrawablesRelative()[2] instanceof DescriptionInfo.Mark);
        assertEquals(View.VISIBLE, summary.getVisibility());
        assertEquals(SHOWN, summary.getText().toString());
        Spanned text = (Spanned) summary.getText();
        assertEquals(1, text.getSpans(0, text.length(), MetaSees.Line.class).length);
    }

    /** A row bound again into its own view, as a list does, still has the line once. */
    @Test public void bindingAgainDoesntDoubleTheLine() {
        SwitchPreference row = marked();
        View view = bind(row, null);
        view = bind(row, view);
        view = bind(row, view);
        assertEquals(DESCRIPTION + "\n" + SHOWN, ((TextView) view.findViewById(android.R.id.summary)).getText().toString());
    }

    @Test public void aSwitchMetaCantSeeGetsNeither() {
        View view = bind(unmarked(), null);
        assertFalse(((ImageView) view.findViewById(android.R.id.icon)).getDrawable() instanceof MetaSees.Bang);
        assertEquals("Takes ads out of the feed.", ((TextView) view.findViewById(android.R.id.summary)).getText().toString());
    }

    /** A view the list hands from a marked row to an unmarked one shows only the unmarked row. */
    @Test public void aRecycledViewGoesBackForARowMetaCantSee() {
        View view = bind(marked(), null);
        view = bind(unmarked(), view);
        assertFalse(((ImageView) view.findViewById(android.R.id.icon)).getDrawable() instanceof MetaSees.Bang);
        TextView summary = view.findViewById(android.R.id.summary);
        assertEquals("Takes ads out of the feed.", summary.getText().toString());
    }

    @Test public void aGreyedOutSwitchDimsItsRed() {
        SwitchPreference row = marked();
        row.setEnabled(false);
        Spanned text = (Spanned) ((TextView) bind(row, null).findViewById(android.R.id.summary)).getText();
        assertEquals(ScreenColors.half(red()), text.getSpans(0, text.length(), MetaSees.BangSpan.class)[0].color);
    }

    /** Light looks use their own error red; the dark ones a brighter red that reads on black. */
    @Test public void eachLookHasARedThatReads() {
        assertEquals(ScreenColors.LIGHT.error, MetaSees.red(ScreenColors.LIGHT));
        assertEquals(ScreenColors.INSTAGRAM_LIGHT.error, MetaSees.red(ScreenColors.INSTAGRAM_LIGHT));
        assertEquals(MetaSees.DARK_RED, MetaSees.red(ScreenColors.BLACK));
        assertEquals(MetaSees.DARK_RED, MetaSees.red(ScreenColors.DEFAULT));
        assertEquals(MetaSees.DARK_RED, MetaSees.red(ScreenColors.INSTAGRAM_DARK));
    }

    @Test public void aScreenReaderHearsTheLineToo() {
        assertEquals(DESCRIPTION + "\n" + LINE, MetaSees.spoken(marked(), DESCRIPTION).toString());
        assertEquals("Takes ads out of the feed.", MetaSees.spoken(unmarked(), "Takes ads out of the feed.").toString());
        // On Settings Meta can see, the category's name comes last (#1094).
        SwitchPreference row = marked();
        MetaSees.placeIn(row, "Stories");
        assertEquals(DESCRIPTION + "\n" + LINE + "\nStories", MetaSees.spoken(row, DESCRIPTION).toString());
        MetaSees.placeIn(row, null);
        assertEquals(DESCRIPTION + "\n" + LINE, MetaSees.spoken(row, DESCRIPTION).toString());
    }

    /**
     * Settings Meta can see (#1094): a row on the home page, over If your account gets suspended,
     * opens one page with every marked switch once, the same rows under the same keys as in their
     * categories, each with its category's name under the red line. No chips and no categories show
     * with it, and Back puts every row back in its own category where it was.
     */
    @Test public void oneRowOpensEveryMarkedSwitchOnOnePage() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        Settings.CATEGORY_PAGES.save(false);
        try {
            HushgramPreferenceFragment page = opened();
            PreferenceScreen screen = page.getPreferenceScreen();
            Preference typing = page.findPreference(Settings.HIDE_TYPING.key);
            PreferenceGroup own = typing.getParent();
            assertTrue("the long list shows it in its category", own instanceof PreferenceCategory);
            int order = typing.getOrder();
            Preference entry = screen.findPreference(HushgramPreferenceFragment.META_PAGE_KEY);
            assertNotNull("on the home page", entry);
            assertSame(screen, entry.getParent());
            assertEquals("Settings Meta can see", String.valueOf(entry.getTitle()));
            int at = indexIn(screen, entry);
            assertEquals("under Import", HushgramPreferenceFragment.IMPORT_ROW_KEY, screen.getPreference(at - 1).getKey());
            assertEquals("over If your account gets suspended", HushgramPreferenceFragment.SUSPENDED_KEY,
                    screen.getPreference(at + 1).getKey());

            assertTrue(entry.getOnPreferenceClickListener().onPreferenceClick(entry));
            ShadowLooper.idleMainLooper();
            HushgramPreferenceFragment.Heading section = null;
            for (int i = 0; i < screen.getPreferenceCount(); i++) {
                Preference item = screen.getPreference(i);
                assertFalse("no chips", item instanceof CategoryStrip);
                if (!(item instanceof PreferenceCategory)) continue;
                assertEquals("no category beside it", HushgramPreferenceFragment.META_SECTION_KEY, item.getKey());
                section = (HushgramPreferenceFragment.Heading) item;
            }
            assertNotNull(section);
            assertTrue("it heads its page the way a category does", section.hero);
            assertEquals("Settings Meta can see", String.valueOf(section.getTitle()));
            Map<String, Integer> seen = new HashMap<>();
            assertEquals("Turn all of these off first", HushgramPreferenceFragment.META_OFF_KEY, section.getPreference(0).getKey());
            for (int i = 1; i < section.getPreferenceCount(); i++) {
                Preference row = section.getPreference(i);
                assertTrue(row.getTitle() + " is marked", MetaSees.marked(row));
                assertNotNull(row.getTitle() + " names its category", MetaSees.where(row));
                if (row.getKey() != null) seen.merge(row.getKey(), 1, Integer::sum);
            }
            for (String key : MetaSees.KEYS) assertEquals(key, Integer.valueOf(1), seen.get(key));
            assertEquals("Turn all of these off, the listed switches and Ghost mode", MetaSees.KEYS.size() + 2,
                    section.getPreferenceCount());
            assertSame("Ghost mode's own row", section, page.ghostMode.getParent());
            assertSame("the same row, not a copy", typing, section.findPreference(Settings.HIDE_TYPING.key));
            assertEquals(String.valueOf(own.getTitle()), String.valueOf(MetaSees.where(typing)));
            String summary = ((TextView) bind(typing, null).findViewById(android.R.id.summary)).getText().toString();
            assertTrue(summary, summary.endsWith("\n" + own.getTitle()));
            assertFalse("its category in place of the red line: " + summary, summary.contains(SHOWN));

            assertTrue("Back leaves the page", page.closeCategory());
            ShadowLooper.idleMainLooper();
            assertSame(own, typing.getParent());
            assertEquals(order, typing.getOrder());
            assertNull(MetaSees.where(typing));
            assertSame(screen, entry.getParent());
            assertNull(screen.findPreference(HushgramPreferenceFragment.META_SECTION_KEY));
            assertFalse("no Back level left", page.closeCategory());
        } finally {
            Settings.CATEGORY_PAGES.resetToDefault();
        }
    }

    /** A tap on a switch on Settings Meta can see saves the same key its own category's row does (#1094). */
    @Test public void aFlipThereChangesTheSameKey() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        try {
            HushgramPreferenceFragment page = opened();
            Preference entry = page.getPreferenceScreen().findPreference(HushgramPreferenceFragment.META_PAGE_KEY);
            assertTrue(entry.getOnPreferenceClickListener().onPreferenceClick(entry));
            ShadowLooper.idleMainLooper();
            TwoStatePreference typing = (TwoStatePreference) page.getPreferenceScreen().findPreference(Settings.HIDE_TYPING.key);
            assertNotNull("on the page", typing);
            assertFalse(Settings.HIDE_TYPING.savedValue());
            ListView list = page.getView().findViewById(android.R.id.list);
            int at = -1;
            for (int i = 0; i < list.getCount(); i++) if (list.getItemAtPosition(i) == typing) at = i;
            assertTrue("a row of the list", at >= 0);
            assertTrue(list.performItemClick(list.getAdapter().getView(at, null, list), at, list.getItemIdAtPosition(at)));
            ShadowLooper.idleMainLooper();
            Utils.awaitBackgroundTasksForTests();
            assertTrue(typing.isChecked());
            assertTrue("the same key", Settings.HIDE_TYPING.savedValue());

            assertTrue(page.closeCategory());
            ShadowLooper.idleMainLooper();
            assertTrue("its own row shows it", ((TwoStatePreference) page.findPreference(Settings.HIDE_TYPING.key)).isChecked());
        } finally {
            Settings.HIDE_TYPING.resetToDefault();
        }
    }

    /**
     * Turn all of these off (#1094), first on Settings Meta can see: every marked switch that's on goes
     * off as one batch and says so, switches Meta can't see stay, and a second tap says there's nothing left.
     */
    @Test public void turnAllOfTheseOffTurnsOffOnlyTheMarkedSwitches() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        try {
            Settings.HIDE_TYPING.save(true);
            Settings.HIDE_ADS.save(true);
            Settings.FAVORITE_COMMENT_GIFS.save(true);
            Settings.FAVORITE_GIFS_PLACE.save(app.hushgram.extension.instagram.comment.FavoriteGifPlace.HUSHGRAM_AND_INSTAGRAM);
            assertFalse("Hide ads isn't one Meta can see", MetaSees.KEYS.contains(Settings.HIDE_ADS.key));
            HushgramPreferenceFragment page = opened();
            Preference entry = page.getPreferenceScreen().findPreference(HushgramPreferenceFragment.META_PAGE_KEY);
            assertTrue(entry.getOnPreferenceClickListener().onPreferenceClick(entry));
            ShadowLooper.idleMainLooper();
            Preference off = page.getPreferenceScreen().findPreference(HushgramPreferenceFragment.META_OFF_KEY);
            assertNotNull("on the page", off);
            assertEquals("Turn all of these off", String.valueOf(off.getTitle()));
            assertFalse("its own row isn't one Meta can see", MetaSees.marked(off));

            assertTrue(off.getOnPreferenceClickListener().onPreferenceClick(off));
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            assertFalse("a marked switch goes off", Settings.HIDE_TYPING.savedValue());
            assertTrue("one Meta can't see stays", Settings.HIDE_ADS.savedValue());
            assertEquals("a marked choice goes back to sending nothing (#1136)",
                    app.hushgram.extension.instagram.comment.FavoriteGifPlace.HUSHGRAM, Settings.FAVORITE_GIFS_PLACE.savedValue());
            assertTrue("the switch it hangs off isn't marked, so it stays", Settings.FAVORITE_COMMENT_GIFS.savedValue());
            assertFalse("its row shows it", ((TwoStatePreference) page.findPreference(Settings.HIDE_TYPING.key)).isChecked());
            assertEquals("Every switch Meta can see is off.", org.robolectric.shadows.ShadowToast.getTextOfLatestToast());

            assertTrue(off.getOnPreferenceClickListener().onPreferenceClick(off));
            ShadowLooper.idleMainLooper();
            assertEquals("Every switch here is already off.", org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
        } finally {
            Settings.HIDE_TYPING.resetToDefault();
            Settings.HIDE_ADS.resetToDefault();
            Settings.FAVORITE_COMMENT_GIFS.resetToDefault();
            Settings.FAVORITE_GIFS_PLACE.resetToDefault();
        }
    }

    /** With no switch Meta can see in the build, the home page has no row for the page (#1094). */
    @Test public void noRowForThePageWithoutAMarkedSwitch() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS);
        HushgramPreferenceFragment page = opened();
        assertNull(page.getPreferenceScreen().findPreference(HushgramPreferenceFragment.META_PAGE_KEY));
    }

    /**
     * Each switch that changes the screen size Instagram is told (LargerPhotos' three: larger photos,
     * full size covers, and full size saves while photo downloads are on) carries the mark. Save
     * photos at full size reported a 2560 screen with no mark until 2026-12-12 (#500).
     */
    @Test public void everySwitchThatChangesTheReportedScreenIsMarked() {
        for (BooleanSetting setting : new BooleanSetting[] {
                Settings.ASK_FOR_LARGER_PHOTOS, Settings.FULL_SIZE_COVERS, Settings.SAVE_PHOTOS_AT_FULL_SIZE}) {
            assertTrue(setting.key, MetaSees.KEYS.contains(setting.key));
        }
    }

    /**
     * Every marked key is a switch, or a choice whose first value is the one that sends nothing and
     * is where it starts (#1136), so Turn all of these off has somewhere to put it back.
     */
    @Test public void everyMarkedKeyIsASwitchOrAChoiceThatStartsOnSendingNothing() {
        for (String key : MetaSees.KEYS) {
            Setting<?> setting = Setting.getSettingFromPath(key);
            if (setting instanceof EnumSetting) {
                assertEquals(key, 0, ((Enum<?>) setting.defaultValue).ordinal());
            } else {
                assertTrue(key, setting instanceof BooleanSetting);
            }
        }
    }

    /**
     * On the page with every patch in, each marked switch has a row, Ghost mode's row is marked with
     * no key of its own, and a switch outside the list isn't marked.
     */
    @Test public void thePageMarksTheListedSwitchesAndGhostMode() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        Settings.CATEGORY_PAGES.save(false);
        try {
            HushgramPreferenceFragment page = opened();
            for (String key : MetaSees.KEYS) assertNotNull("a row for " + key, page.findPreference(key));
            SwitchPreference ghost = page.ghostMode;
            assertNotNull(ghost);
            assertNull("no key: a key with no setting is logged as a fault", ghost.getKey());
            assertTrue(MetaSees.marked(ghost));
            Preference ads = page.findPreference(Settings.HIDE_ADS.key);
            assertNotNull(ads);
            assertFalse(MetaSees.marked(ads));
        } finally {
            Settings.CATEGORY_PAGES.resetToDefault();
        }
    }

    /** A search for "suspended" finds the section on what to do, not every marked switch. */
    @Test public void aSearchForSuspendedLeavesTheMarkedSwitchesOut() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        HushgramPreferenceFragment page = opened();
        page.searchSettings("suspended");
        PreferenceScreen screen = page.getPreferenceScreen();
        assertNotNull(screen.findPreference(HushgramPreferenceFragment.SUSPENDED_KEY));
        List<String> listed = new ArrayList<>();
        keys(screen, listed);
        for (String key : MetaSees.KEYS) assertFalse(key + " in " + listed, listed.contains(key));
    }

    private HushgramPreferenceFragment opened() throws Exception {
        HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        return page;
    }

    private static int indexIn(PreferenceGroup group, Preference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) if (group.getPreference(i) == row) return i;
        return -1;
    }

    private static void keys(PreferenceGroup group, List<String> keys) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference item = group.getPreference(i);
            if (item.getKey() != null) keys.add(item.getKey());
            if (item instanceof PreferenceGroup) keys((PreferenceGroup) item, keys);
        }
    }
}
