/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.res.Resources;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * What Three-dot menu items does (#697, #707): a feed menu loses the rows whose option is unticked,
 * a reel's row adder skips an unticked option, a reel's Edits rows go by their keys, and a story
 * menu loses Report and Mute by the icon Instagram gives each label. Nothing saved, paused or
 * anything thrown leaves the menu as built.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class MenuItemsTest {
    /** Stand-in for Instagram's option enum: the names are all the hooks read. */
    private enum Option { REPORT, REPORT_AD, MUTE_USER, UNFOLLOW_USER, NOT_INTERESTED, INTERESTED, WHY_AM_I_SEEING_THIS,
        PLAYBACK_SPEED, PLAYBACK_CONTROLS, SAVE, DOWNLOAD, SEE_MORE, SEE_FEWER, SEE_FEWER_CONNECTED, ABOUT_THIS_ACCOUNT, QR_CODE,
        HUSHGRAM_POST_DETAILS, HUSHGRAM_POST_BLOCK, HUSHGRAM_HIDE_ACCOUNT, GEN_AI_INFO, CONTENT_DEEP_DIVE, AI_REMIX }

    /** A feed menu row the way Instagram's hold theirs: the option in a field of its own type. */
    private static final class Row {
        private final String label;
        private final Option option;

        Row(String label, Option option) {
            this.label = label;
            this.option = option;
        }

        @Override public String toString() {
            return label + "/" + option;
        }
    }

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @Before
    public void start() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.HIDDEN_MENU_ITEMS.resetToDefault();
        Settings.MENU_ORDER.resetToDefault();
        HookStatus.clear();
        MenuItems.resetForTests();
    }

    @After
    public void restore() {
        Settings.HIDDEN_MENU_ITEMS.resetToDefault();
        Settings.MENU_ORDER.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        MenuItems.resetForTests();
    }

    private static Set<String> hiding(String... names) {
        return new LinkedHashSet<>(Arrays.asList(names));
    }

    private static List<Row> feedMenu() {
        return new ArrayList<>(Arrays.asList(new Row("Save", Option.SAVE), new Row("Report", Option.REPORT),
                new Row("Mute", Option.MUTE_USER), new Row("Unfollow", Option.UNFOLLOW_USER),
                new Row("Why", Option.WHY_AM_I_SEEING_THIS), new Row("Ad", Option.REPORT_AD)));
    }

    @Test
    public void aFeedMenuLosesTheUntickedRowsInOrder() {
        List<Row> rows = feedMenu();
        MenuItems.feedRows(rows, () -> hiding("REPORT", "MUTE"), () -> Option.REPORT, FeedSaveRow::optionOf);
        assertEquals("[Save/SAVE, Unfollow/UNFOLLOW_USER, Why/WHY_AM_I_SEEING_THIS]", rows.toString());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("Counted: " + MenuItems.LEFT_OFF + " 3"));
    }

    /**
     * #707: a suggested feed video's menu on Instagram 456, as it's built: Interested and Not interested
     * carry SEE_MORE and SEE_FEWER there, and HushGram's own Details, Block and Hide posts rows go by
     * their names too. QR code isn't offered and stays.
     */
    @Test
    public void aSuggestedFeedVideosMenuLosesItsUntickedRowsToo() {
        List<Row> rows = new ArrayList<>(Arrays.asList(new Row("Download", Option.DOWNLOAD),
                new Row("Details", Option.HUSHGRAM_POST_DETAILS), new Row("Block", Option.HUSHGRAM_POST_BLOCK),
                new Row("Why you're seeing this", Option.WHY_AM_I_SEEING_THIS), new Row("Interested", Option.SEE_MORE),
                new Row("Not interested", Option.SEE_FEWER), new Row("Report", Option.REPORT),
                new Row("Hide posts from this account", Option.HUSHGRAM_HIDE_ACCOUNT),
                new Row("About this account", Option.ABOUT_THIS_ACCOUNT), new Row("QR code", Option.QR_CODE),
                new Row("Save", Option.SAVE)));
        MenuItems.feedRows(rows, () -> hiding("INTERESTED", "NOT_INTERESTED", "DETAILS", "HIDE_ACCOUNT"),
                () -> Option.REPORT, FeedSaveRow::optionOf);
        assertEquals("[Download/DOWNLOAD, Block/HUSHGRAM_POST_BLOCK, Why you're seeing this/WHY_AM_I_SEEING_THIS, "
                + "Report/REPORT, About this account/ABOUT_THIS_ACCOUNT, QR code/QR_CODE, Save/SAVE]", rows.toString());
        MenuItems.feedRows(rows, () -> hiding("DOWNLOAD", "BLOCK", "ABOUT", "SAVE"), () -> Option.REPORT, FeedSaveRow::optionOf);
        assertEquals("[Why you're seeing this/WHY_AM_I_SEEING_THIS, Report/REPORT, QR code/QR_CODE]", rows.toString());
    }

    @Test
    public void nothingTickedOffLeavesTheFeedMenuAlone() {
        List<Row> rows = feedMenu();
        String before = rows.toString();
        MenuItems.feedRows(rows, Collections::emptySet, () -> Option.REPORT, FeedSaveRow::optionOf);
        assertEquals(before, rows.toString());
        MenuItems.feedRows(rows, () -> hiding("REPORT"), () -> null, FeedSaveRow::optionOf);
        assertEquals("no Report option to read rows against", before, rows.toString());
        MenuItems.feedRows("not a list", () -> hiding("REPORT"), () -> Option.REPORT, FeedSaveRow::optionOf);
    }

    @Test
    public void aFeedMenuThatCantBeReadStaysAsBuilt() {
        List<Row> rows = feedMenu();
        String before = rows.toString();
        MenuItems.feedRows(rows, () -> hiding("REPORT"), () -> Option.REPORT, (row, sample) -> {
            throw new IllegalAccessException("moved");
        });
        assertEquals(before, rows.toString());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("IllegalAccessException"));
    }

    /**
     * #1017: a post's AI info row and its Meta AI rows (AI_REMIX in the icon row, CONTENT_DEEP_DIVE in a
     * reel's menu) go when their items are unticked, each on its own, and stay otherwise.
     */
    @Test
    public void theAiRowsGoByTheirOwnItems() {
        List<Row> rows = new ArrayList<>(Arrays.asList(new Row("Save", Option.SAVE), new Row("AI info", Option.GEN_AI_INFO),
                new Row("Remix with AI", Option.AI_REMIX), new Row("Report", Option.REPORT)));
        MenuItems.feedRows(rows, () -> hiding("REPORT"), () -> Option.REPORT, FeedSaveRow::optionOf);
        assertEquals("[Save/SAVE, AI info/GEN_AI_INFO, Remix with AI/AI_REMIX]", rows.toString());
        MenuItems.feedRows(rows, () -> hiding("AI_INFO"), () -> Option.REPORT, FeedSaveRow::optionOf);
        assertEquals("[Save/SAVE, Remix with AI/AI_REMIX]", rows.toString());
        MenuItems.feedRows(rows, () -> hiding("META_AI"), () -> Option.REPORT, FeedSaveRow::optionOf);
        assertEquals("[Save/SAVE]", rows.toString());
        assertTrue(MenuItems.reelRow(Option.CONTENT_DEEP_DIVE, () -> hiding("META_AI")));
        assertFalse(MenuItems.reelRow(Option.CONTENT_DEEP_DIVE, () -> hiding("AI_INFO")));
        assertFalse(MenuItems.reelRow(Option.GEN_AI_INFO, () -> hiding("META_AI")));
    }

    @Test
    public void aReelRowIsSkippedOnlyWhenItsItemIsUnticked() {
        assertTrue(MenuItems.reelRow(Option.PLAYBACK_CONTROLS, () -> hiding("PLAYBACK")));
        assertTrue(MenuItems.reelRow(Option.INTERESTED, () -> hiding("INTERESTED")));
        assertFalse("Interested and Not interested are two items",
                MenuItems.reelRow(Option.NOT_INTERESTED, () -> hiding("INTERESTED")));
        assertTrue("456's name for Not interested", MenuItems.reelRow(Option.SEE_FEWER, () -> hiding("NOT_INTERESTED")));
        assertFalse(MenuItems.reelRow(Option.DOWNLOAD, () -> hiding("REPORT", "MUTE", "PLAYBACK")));
        assertFalse(MenuItems.reelRow(null, () -> hiding("REPORT")));
        assertFalse(MenuItems.reelRow("REPORT", () -> hiding("REPORT")));
        assertFalse(MenuItems.reelRow(Option.REPORT, () -> {
            throw new IllegalStateException("settings");
        }));
    }

    @Test
    public void theSavedSettingDecidesAndPauseShowsEverything() {
        Settings.HIDDEN_MENU_ITEMS.save("WHY,UNFOLLOW");
        assertEquals(hiding("UNFOLLOW", "WHY"), MenuItems.hidden());
        assertTrue(MenuItems.reelRow(Option.WHY_AM_I_SEEING_THIS));
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(Collections.emptySet(), MenuItems.hidden());
        assertFalse(MenuItems.reelRow(Option.WHY_AM_I_SEEING_THIS));
    }

    private static final int REPORT_ICON = 0x7f08290c;
    private static final int MUTE_ICON = 0x7f08228a;
    private static final int UNMUTE_ICON = 0x7f08228d;
    private static final int OTHER_ICON = 0x7f082aa4;

    private static CharSequence[] storyMenu() {
        return new CharSequence[] {"Download", "Report", "Mute", "Unmute", "About this account", "Odd"};
    }

    private static int iconOf(Object menu, CharSequence label) {
        switch (label.toString()) {
            case "Report":
                return REPORT_ICON;
            case "Mute":
                return MUTE_ICON;
            case "Unmute":
                return UNMUTE_ICON;
            case "About this account":
                return OTHER_ICON;
            case "Odd":
                return 0x7f0fffff;
            default:
                return 0;
        }
    }

    private static String nameOf(int icon) {
        Map<Integer, String> names = new HashMap<>();
        names.put(REPORT_ICON, MenuItems.REPORT_ICON);
        names.put(MUTE_ICON, MenuItems.MUTE_ICON);
        names.put(UNMUTE_ICON, "instagram_alert_outline_24");
        names.put(OTHER_ICON, "instagram_user_circle_outline_24");
        String name = names.get(icon);
        if (name == null) throw new Resources.NotFoundException("#0x" + Integer.toHexString(icon));
        return name;
    }

    @Test
    public void aStoryMenuLosesReportAndMuteByTheirIcons() {
        Object menu = new Object();
        CharSequence[] kept = MenuItems.storyLabels(storyMenu(), menu, () -> hiding("REPORT", "MUTE"),
                MenuItemsTest::iconOf, MenuItemsTest::nameOf);
        assertArrayEquals(new CharSequence[] {"Download", "Unmute", "About this account", "Odd"}, kept);
        assertEquals(CharSequence[].class, kept.getClass());
        kept = MenuItems.storyLabels(storyMenu(), menu, () -> hiding("MUTE"), MenuItemsTest::iconOf, MenuItemsTest::nameOf);
        assertArrayEquals(new CharSequence[] {"Download", "Report", "Unmute", "About this account", "Odd"}, kept);
    }

    @Test
    public void aStoryMenuIsLeftAloneWithoutItsMenuOrAnItemItCanLose() {
        CharSequence[] labels = storyMenu();
        assertSame(labels, MenuItems.storyLabels(labels, null, () -> hiding("REPORT"), MenuItemsTest::iconOf, MenuItemsTest::nameOf));
        assertSame(labels, MenuItems.storyLabels(labels, new Object(), () -> hiding("PLAYBACK", "UNFOLLOW"), (menu, label) -> {
            throw new AssertionError("no icon asked for when stories have nothing to lose");
        }, MenuItemsTest::nameOf));
        assertSame(labels, MenuItems.storyLabels(labels, new Object(), () -> hiding("REPORT"), (menu, label) -> {
            throw new IllegalStateException("moved");
        }, MenuItemsTest::nameOf));
        assertSame(null, MenuItems.storyLabels(null, new Object(), () -> hiding("REPORT"), MenuItemsTest::iconOf, MenuItemsTest::nameOf));
    }

    @Test
    public void theBuilderOnThisThreadNamesTheMenu() {
        MenuItems.storyMenu(new Object());
        // The stub answers no icon until the patch writes it, so the labels come back as they were.
        CharSequence[] labels = storyMenu();
        Settings.HIDDEN_MENU_ITEMS.save("REPORT");
        assertSame(labels, MenuItems.storyLabels(labels));
    }

    @Test
    public void theSavedValueKeepsOnlyOfferedNamesInListOrder() {
        assertEquals(hiding("REPORT", "WHY"), MenuItems.parse(" WHY , REPORT,REPORT,, QR_CODE"));
        assertEquals("REPORT,MUTE,PLAYBACK", MenuItems.join(hiding("PLAYBACK", "MUTE", "REPORT", "QR_CODE")));
        assertEquals("", MenuItems.join(Collections.emptySet()));
        assertEquals(Collections.emptySet(), MenuItems.parse(null));
        for (String name : MenuItems.OFFERED) {
            boolean read = MenuItems.itemOf(optionFor(name)) != null || name.equals(MenuItems.itemOfEditsKey(keyFor(name)))
                    || name.equals("LOOP") || name.equals("STORY_LOOP") || name.equals("PRIORITY")
                    // HushGram's own story rows, left out where they're added (#1017).
                    || name.equals("COPY_USERNAME") || name.equals("COPY_TEXT") || name.equals("STORY_WHOLE") || name.equals("HIGHLIGHT_COVER")
                    || name.equals("FULL_REEL") || name.equals("STORY_LINKS");
            assertTrue(name, read);
        }
    }

    /** An Edits row the way Instagram holds one: its key in a String field. */
    private static final class EditsRow {
        final String key;

        EditsRow(String key) {
            this.key = key;
        }

        @Override public String toString() {
            return key;
        }
    }

    private static List<EditsRow> editsRows() {
        return Arrays.asList(new EditsRow("show_as_template"), new EditsRow("remix_and_sequence"),
                new EditsRow("use_as_reference"), new EditsRow("basel_made_with_edits_audio_menu"), new EditsRow("new_row"));
    }

    private static String keyOf(Object row) {
        return ((EditsRow) row).key;
    }

    @Test
    public void theEditsRowsLoseTheUntickedOnesAsANewList() {
        List<EditsRow> rows = editsRows();
        List<?> kept = MenuItems.editsRows(rows, () -> hiding("REMIX", "GET_EDITS"), MenuItemsTest::keyOf);
        assertEquals("[show_as_template, use_as_reference, new_row]", kept.toString());
        assertEquals("Instagram's list is left as it was", 5, rows.size());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("Counted: " + MenuItems.LEFT_OFF + " 2"));
        kept = MenuItems.editsRows(rows, () -> hiding("TEMPLATE", "REFERENCE"), MenuItemsTest::keyOf);
        assertEquals("[remix_and_sequence, basel_made_with_edits_audio_menu, new_row]", kept.toString());
    }

    @Test
    public void theEditsRowsStayAsBuiltWithNothingToLoseOrAKeyThatCantBeRead() {
        List<EditsRow> rows = editsRows();
        assertSame(rows, MenuItems.editsRows(rows, Collections::emptySet, MenuItemsTest::keyOf));
        assertSame(rows, MenuItems.editsRows(rows, () -> hiding("REPORT", "LOOP"), MenuItemsTest::keyOf));
        assertSame(rows, MenuItems.editsRows(rows, () -> hiding("REMIX"), row -> {
            throw new ClassCastException("moved");
        }));
        assertSame(null, MenuItems.editsRows(null, () -> hiding("REMIX"), MenuItemsTest::keyOf));
        List<EditsRow> none = Collections.emptyList();
        assertSame(none, MenuItems.editsRows(none, () -> hiding("REMIX"), MenuItemsTest::keyOf));
        // The stub answers no key until the patch writes it.
        Settings.HIDDEN_MENU_ITEMS.save("REMIX,REFERENCE,TEMPLATE,GET_EDITS");
        assertSame(rows, MenuItems.editsRows(rows));
    }

    @Test
    public void madeWithEditsGoesOnlyWithTheLastEditsRow() {
        List<EditsRow> rows = editsRows();
        List<?> left = MenuItems.editsRows(rows, () -> hiding("REMIX", "REFERENCE", "TEMPLATE", "GET_EDITS"), MenuItemsTest::keyOf);
        assertEquals(1, left.size());
        assertEquals("Made with Edits", MenuItems.editsTitle("Made with Edits", rows, left));
        List<?> gone = Collections.emptyList();
        assertEquals(null, MenuItems.editsTitle("Made with Edits", rows, gone));
        assertEquals("nothing there to begin with", "Made with Edits", MenuItems.editsTitle("Made with Edits", gone, gone));
        assertEquals(null, MenuItems.editsTitle(null, rows, rows));
        assertEquals("Made with Edits", MenuItems.editsTitle("Made with Edits", null, gone));
    }

    @Test
    public void loopNeedsThePatchInTheBuild() {
        Settings.HIDDEN_MENU_ITEMS.save("LOOP");
        assertFalse("SettingsStatus.menuItems() answers no until the patch writes it", MenuItems.hidesLoop());
    }

    /** A row of a menu Instagram pins in its place, like the icon row at the top of a post's menu: it holds no option. */
    private static final class Pinned {
        private final String label;

        Pinned(String label) {
            this.label = label;
        }

        @Override public String toString() {
            return label;
        }
    }

    /**
     * #1016: the reporter's post menu reads Download, Details, Playback speed, Not interested and Save.
     * With Save and Not interested named, they come first in that order, the rest follow as Instagram
     * built them, a left-out row stays out, unknown names and story items are ignored, and the pinned
     * rows at the top and bottom keep their places.
     */
    @Test
    public void aFeedMenuPutsTheNamedItemsFirstAndTheRestInTheirOrder() {
        List<Object> rows = new ArrayList<>(Arrays.asList(new Pinned("Icons"), new Row("Download", Option.DOWNLOAD),
                new Row("Details", Option.HUSHGRAM_POST_DETAILS), new Row("Speed", Option.PLAYBACK_SPEED),
                new Row("Mute", Option.MUTE_USER), new Row("Not interested", Option.SEE_FEWER), new Row("QR code", Option.QR_CODE),
                new Row("Save", Option.SAVE), new Pinned("Delete")));
        List<String> order = MenuItems.postOrder("SAVE, NOPE,NOT_INTERESTED,SAVE,story:REPORT");
        assertEquals(Arrays.asList("SAVE", "NOT_INTERESTED"), order);
        MenuItems.feedRows(rows, () -> hiding("MUTE"), () -> order, () -> Option.REPORT, FeedSaveRow::optionOf);
        assertEquals("[Icons, Save/SAVE, Not interested/SEE_FEWER, Download/DOWNLOAD, Details/HUSHGRAM_POST_DETAILS, "
                + "Speed/PLAYBACK_SPEED, QR code/QR_CODE, Delete]", rows.toString());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(MenuItems.ORDERED + " 1"));
        assertTrue(report, report.contains(MenuItems.LEFT_OFF + " 1"));

        HookStatus.clear();
        MenuItems.feedRows(rows, Collections::emptySet, () -> order, () -> Option.REPORT, FeedSaveRow::optionOf);
        assertEquals("in order already, nothing moves", "[Icons, Save/SAVE, Not interested/SEE_FEWER, Download/DOWNLOAD, "
                + "Details/HUSHGRAM_POST_DETAILS, Speed/PLAYBACK_SPEED, QR code/QR_CODE, Delete]", rows.toString());
        assertFalse(HookStatus.report().toString().contains(MenuItems.ORDERED));
    }

    /**
     * #1016: a feed post's three dots open Instagram's simplified sheet, which keeps the rows whose
     * option is in one list of options and sorts them by where that option stands in the list, so the
     * order the builder's rows were put in never shows. The list, with the options HushGram adds to it,
     * comes back in Menu order's order, Instagram's after; Instagram's own list is left as it came.
     */
    @Test
    public void theShortMenusListOfOptionsTakesMenuOrder() {
        List<Object> kept = Collections.unmodifiableList(Arrays.asList(Option.WHY_AM_I_SEEING_THIS, Option.SEE_MORE,
                Option.SEE_FEWER, Option.REPORT, Option.DOWNLOAD, Option.HUSHGRAM_POST_DETAILS, Option.PLAYBACK_SPEED, Option.SAVE));
        List<String> order = MenuItems.postOrder("NOT_INTERESTED,DETAILS,DOWNLOAD,PLAYBACK_SPEED");
        List<?> sorted = MenuItems.shortOptions(kept, () -> order);
        assertEquals(Arrays.asList(Option.SEE_FEWER, Option.HUSHGRAM_POST_DETAILS, Option.DOWNLOAD, Option.PLAYBACK_SPEED,
                Option.WHY_AM_I_SEEING_THIS, Option.SEE_MORE, Option.REPORT, Option.SAVE), sorted);
        assertEquals(Option.WHY_AM_I_SEEING_THIS, kept.get(0));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(MenuItems.ORDERED + " 1"));

        HookStatus.clear();
        assertSame("with no order the list comes back as itself", kept, MenuItems.shortOptions(kept, Collections::emptyList));
        assertSame("and in order already, too", sorted, MenuItems.shortOptions(sorted, () -> order));
        assertFalse(HookStatus.report().toString().contains(MenuItems.ORDERED));
        assertEquals("a list that isn't there stays so", null, MenuItems.shortOptions(null, () -> order));
    }

    /**
     * #1016: a post from an account the user follows gives Not interested an option of its own,
     * SEE_FEWER_CONNECTED, which stood after the ordered rows and couldn't be left out.
     */
    @Test
    public void aFollowedAccountsNotInterestedTakesItsPlaceToo() {
        List<Object> kept = Arrays.asList(Option.SEE_MORE, Option.SEE_FEWER_CONNECTED, Option.REPORT, Option.DOWNLOAD,
                Option.HUSHGRAM_POST_DETAILS, Option.PLAYBACK_SPEED);
        List<String> order = MenuItems.postOrder("NOT_INTERESTED,DETAILS,DOWNLOAD,PLAYBACK_SPEED");
        assertEquals(Arrays.asList(Option.SEE_FEWER_CONNECTED, Option.HUSHGRAM_POST_DETAILS, Option.DOWNLOAD,
                Option.PLAYBACK_SPEED, Option.SEE_MORE, Option.REPORT), MenuItems.shortOptions(kept, () -> order));

        List<Row> rows = new ArrayList<>(Arrays.asList(new Row("Not interested", Option.SEE_FEWER_CONNECTED), new Row("Report", Option.REPORT)));
        MenuItems.feedRows(rows, () -> hiding("NOT_INTERESTED"), Collections::emptyList, () -> Option.REPORT, FeedSaveRow::optionOf);
        assertEquals("[Report/REPORT]", rows.toString());
    }

    @Test
    public void anEmptyOrderLeavesTheFeedMenuAsBuilt() {
        List<Row> rows = feedMenu();
        String before = rows.toString();
        MenuItems.feedRows(rows, Collections::emptySet, Collections::emptyList, () -> Option.REPORT, FeedSaveRow::optionOf);
        assertEquals(before, rows.toString());
        MenuItems.feedRows(rows, Collections::emptySet, () -> Arrays.asList("WHY"), () -> Option.REPORT, (row, sample) -> {
            throw new IllegalAccessException("moved");
        });
        assertEquals("a row that can't be read keeps its place", before, rows.toString());
    }

    /** What the reel row adder does with the hooks the patch puts around it: tell, ask, add, tell. */
    private static void add(List<Object> sheet, Option option, String label, List<String> order, Set<String> hidden, Runnable inside) {
        MenuItems.reelRowAdding(option, sheet, rows -> (List<?>) rows, () -> order);
        if (MenuItems.reelRow(option, () -> hidden)) {
            MenuItems.reelRowAdded(() -> order);
            return;
        }
        inside.run();
        sheet.add(new Row(label, option));
        MenuItems.reelRowAdded(() -> order);
    }

    /**
     * #1016: a reel's rows come one call of the adder at a time, Download's nesting a call for Loop this
     * video inside its own. The rows it adds move among themselves as they come, the named first; a
     * header and a divider Instagram adds outside it keep their places, and a left-out row stays out.
     */
    @Test
    public void aReelMenuIsPutInOrderRowByRow() {
        List<Object> sheet = new LinkedList<>();
        List<String> order = Arrays.asList("DOWNLOAD", "REPORT");
        Set<String> hidden = hiding("MUTE");
        Runnable nothing = () -> { };
        sheet.add(new Pinned("Header"));
        add(sheet, Option.REPORT, "Report", order, hidden, nothing);
        sheet.add(new Pinned("Divider"));
        add(sheet, Option.SAVE, "Save", order, hidden, nothing);
        add(sheet, Option.DOWNLOAD, "Download", order, hidden,
                () -> add(sheet, Option.PLAYBACK_CONTROLS, "Playback", order, hidden, nothing));
        add(sheet, Option.MUTE_USER, "Mute", order, hidden, nothing);
        add(sheet, Option.QR_CODE, "QR code", order, hidden, nothing);
        assertEquals("[Header, Download/DOWNLOAD, Divider, Report/REPORT, Save/SAVE, Playback/PLAYBACK_CONTROLS, QR code/QR_CODE]",
                sheet.toString());
        String report = HookStatus.report().toString();
        assertTrue("counted once for the menu: " + report, report.contains(MenuItems.ORDERED + " 1"));

        // A call with no hook before it leaves nothing to undo.
        MenuItems.reelRowAdded(() -> order);
        assertEquals(7, sheet.size());
    }

    @Test
    public void aReelMenuKeepsInstagramsOrderWithNothingNamedOrNoRowsToRead() {
        List<Object> sheet = new LinkedList<>();
        Runnable nothing = () -> { };
        add(sheet, Option.REPORT, "Report", Collections.emptyList(), Collections.emptySet(), nothing);
        add(sheet, Option.DOWNLOAD, "Download", Collections.emptyList(), Collections.emptySet(), nothing);
        assertEquals("[Report/REPORT, Download/DOWNLOAD]", sheet.toString());

        List<String> order = Collections.singletonList("DOWNLOAD");
        MenuItems.reelRowAdding(Option.SAVE, sheet, rows -> {
            throw new IllegalStateException("moved");
        }, () -> order);
        sheet.add(new Row("Save", Option.SAVE));
        MenuItems.reelRowAdded(() -> order);
        assertEquals("[Report/REPORT, Download/DOWNLOAD, Save/SAVE]", sheet.toString());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("IllegalStateException"));
        MenuItems.reelRowAdding(Option.SAVE, null, rows -> (List<?>) rows, () -> order);
        MenuItems.reelRowAdded(() -> order);
        assertEquals(3, sheet.size());
    }

    /**
     * #1016: a story's menu with the story order set puts Copy username, then Mute, first. Report is
     * left out, the Mark as seen row at the top keeps its place, story items named for posts and
     * unknown names are ignored, and the rest follow in their order.
     */
    @Test
    public void aStoryMenuPutsItsNamedItemsFirst() {
        CharSequence[] labels = {"Mark as seen", "Download", "Report", "Mute", "About this account", "Copy username", "Odd"};
        List<String> order = MenuItems.storyOrder("REPORT,story:COPY_USERNAME, story:NOPE ,story:MUTE,story:COPY_USERNAME");
        assertEquals(Arrays.asList("COPY_USERNAME", "MUTE"), order);
        CharSequence[] shown = MenuItems.storyLabels(labels, new Object(), () -> hiding("REPORT"), () -> order,
                MenuItemsTest::iconOf, MenuItemsTest::nameOf, label -> {
                    switch (label.toString()) {
                        case "Mark as seen":
                            return MenuItems.STAYS;
                        case "Download":
                            return "DOWNLOAD";
                        case "Copy username":
                            return "COPY_USERNAME";
                        default:
                            return null;
                    }
                });
        assertArrayEquals(new CharSequence[] {"Mark as seen", "Copy username", "Mute", "Download", "About this account", "Odd"}, shown);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(MenuItems.ORDERED + " 1"));
    }

    /** Menu order's saved value: the posts' and reels' names, then the stories' marked story:, each once. */
    @Test
    public void theSavedOrderKeepsOnlyPlacedNamesOnce() {
        String saved = " SAVE ,NOPE,,REPORT,SAVE,story:MUTE, REMIX,story:REMIX";
        assertEquals(Arrays.asList("SAVE", "REPORT"), MenuItems.postOrder(saved));
        assertEquals(Collections.singletonList("MUTE"), MenuItems.storyOrder(saved));
        assertEquals("DOWNLOAD,REPORT,story:COPY_USERNAME,story:MUTE", MenuItems.joinOrder(
                Arrays.asList("DOWNLOAD", "NOPE", "DOWNLOAD", "REPORT"), Arrays.asList("COPY_USERNAME", "NOPE", "MUTE", "COPY_USERNAME")));
        assertEquals("", MenuItems.joinOrder(Collections.emptyList(), Collections.emptyList()));
        assertEquals(Collections.emptyList(), MenuItems.postOrder(null));
        assertTrue(MenuItems.OFFERED.containsAll(MenuItems.POST_ORDER));
        assertTrue(MenuItems.OFFERED.containsAll(MenuItems.STORY_ORDER));
        for (String name : MenuItems.POST_ORDER) {
            assertEquals(name, name, MenuItems.orderItem(name.equals("LOOP") ? "HUSHGRAM_VIDEO_LOOP" : optionFor(name)));
        }
        Settings.MENU_ORDER.save("SAVE,story:MUTE");
        assertEquals("SettingsStatus.menuItems() answers no until the patch writes it", Collections.emptyList(), MenuItems.postOrderNow());
        assertEquals(Collections.emptyList(), MenuItems.storyOrderNow());
    }

    /** Two rows of one item keep their order, and a list nothing moves in comes back as itself. */
    @Test
    public void orderedKeepsTiesAndAnswersTheSameListWhenNothingMoves() {
        List<String> rows = Arrays.asList("a1", "x", "b", "a2");
        assertEquals(Arrays.asList("a1", "a2", "b", "x"), MenuItems.ordered(rows, row -> row.substring(0, 1), Arrays.asList("a", "b")));
        List<String> still = Arrays.asList("b", "x");
        assertSame(still, MenuItems.ordered(still, row -> row, Collections.singletonList("b")));
        assertSame(still, MenuItems.ordered(still, row -> row, Collections.emptyList()));
    }

    private static String keyFor(String item) {
        switch (item) {
            case "REMIX":
                return "remix_and_sequence";
            case "REFERENCE":
                return "use_as_reference";
            case "TEMPLATE":
                return "show_as_template";
            case "GET_EDITS":
                return "basel_made_with_edits_audio_menu";
            default:
                return null;
        }
    }

    private static String optionFor(String item) {
        switch (item) {
            case "MUTE":
                return "MUTE_USER";
            case "UNFOLLOW":
                return "UNFOLLOW_USER";
            case "WHY":
                return "WHY_AM_I_SEEING_THIS";
            case "PLAYBACK":
                return "PLAYBACK_CONTROLS";
            case "DOWNLOAD_PHOTO":
                return "HUSHGRAM_DOWNLOAD_AS_PHOTO";
            case "DOWNLOAD_VIDEO":
                return "HUSHGRAM_DOWNLOAD_AS_VIDEO";
            case "DOWNLOAD_COVER":
                return "HUSHGRAM_DOWNLOAD_COVER";
            case "DETAILS":
                return "HUSHGRAM_POST_DETAILS";
            case "ABOUT":
                return "ABOUT_THIS_ACCOUNT";
            case "BLOCK":
                return "HUSHGRAM_POST_BLOCK";
            case "HIDE_ACCOUNT":
                return "HUSHGRAM_HIDE_ACCOUNT";
            case "AI_INFO":
                return "GEN_AI_INFO";
            case "META_AI":
                return "CONTENT_DEEP_DIVE";
            default:
                return item;
        }
    }
}
