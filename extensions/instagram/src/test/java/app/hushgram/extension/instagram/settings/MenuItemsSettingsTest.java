/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Items in the three-dot menus (#697, #707): a Feed row of its own, every item ticked to start, a
 * change saved at once by name, Show all putting everything back, and kept in a backup.
 */
@RunWith(RobolectricTestRunner.class)
// Tall enough that the list draws all eight items, since a list only ticks the rows it has drawn.
@Config(sdk = {28, 37}, qualifiers = "w1080dp-h1920dp")
@SuppressWarnings("deprecation")
public class MenuItemsSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.HIDDEN_MENU_ITEMS.resetToDefault();
        Settings.MENU_ORDER.resetToDefault();
        Settings.INTERESTED_EVERYWHERE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }

    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        PatchFamily.interestedEverywhereForTests = null;
        Settings.HIDDEN_MENU_ITEMS.resetToDefault();
        Settings.MENU_ORDER.resetToDefault();
        Settings.INTERESTED_EVERYWHERE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }

    private void open(EnumSet<PatchFamily> build) throws Exception {
        PatchFamily.inBuildForTests = build;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }

    private static void tap(ListView list, int at) {
        assertTrue(list.performItemClick(list.getAdapter().getView(at, null, list), at, list.getItemIdAtPosition(at)));
        ShadowLooper.idleMainLooper();
    }

    private Preference row() {
        return page.getPreferenceScreen().findPreference(Settings.HIDDEN_MENU_ITEMS.key);
    }

    private ListView openList() {
        Preference row = row();
        row.getOnPreferenceClickListener().onPreferenceClick(row);
        ShadowLooper.idleMainLooper();
        return ShadowAlertDialog.getLatestAlertDialog().getListView();
    }

    private Preference interested() {
        return page.getPreferenceScreen().findPreference(Settings.INTERESTED_EVERYWHERE.key);
    }

    @Test public void missingPatchHasNoRow() throws Exception {
        open(EnumSet.of(PatchFamily.FEED_SAVE));
        assertNull(row());
        assertNull(interested());
    }

    /** Interested on every post and reel (#815) sits right under the items row, starts off, saves at once and a backup keeps it. */
    @Test public void interestedSitsUnderTheItemsAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.MENU_ITEMS));
        SwitchPreference row = (SwitchPreference) interested();
        assertNotNull(row);
        assertEquals("Interested on every post and reel", row.getTitle().toString());
        assertEquals("Adds Interested to the three-dot menu of posts and reels that leave it out, like reels from "
                + "accounts you follow.", row.getSummary().toString());
        PreferenceGroup feed = row.getParent();
        int at = -1;
        for (int i = 0; i < feed.getPreferenceCount(); i++) if (feed.getPreference(i) == row) at = i;
        assertEquals("Menu order sits between them (#1016)", Settings.MENU_ORDER.key, feed.getPreference(at - 1).getKey());
        assertEquals(Settings.HIDDEN_MENU_ITEMS.key, feed.getPreference(at - 2).getKey());
        assertFalse(row.isChecked());
        assertEquals(Collections.singletonList(Settings.INTERESTED_EVERYWHERE), PatchFamily.MENU_ITEMS.switches);
        assertFalse("each menu reads it as it opens", Settings.INTERESTED_EVERYWHERE.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.INTERESTED_EVERYWHERE.key));
        row.setChecked(true);
        assertTrue(Settings.INTERESTED_EVERYWHERE.get());
        assertEquals("the items stay as they were", "", Settings.HIDDEN_MENU_ITEMS.get());
    }

    /** A build whose menus moved keeps the items row, leaves out the Interested switch and says why. */
    @Test public void aBuildWithoutInterestedKeepsTheItemsRow() throws Exception {
        PatchFamily.interestedEverywhereForTests = false;
        open(EnumSet.of(PatchFamily.MENU_ITEMS));
        assertNull(interested());
        assertNotNull(row());
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.MENU_ITEMS), false);
        assertTrue(report.toString(), report.contains("  Interested on every post and reel: not in this build (the reel "
                + "menu's follow test or the post menu's flags didn't match)"));
    }

    /** The row alone makes the Feed section, comes after Save in the post menu, and lists every item ticked. */
    @Test public void everyItemStartsTickedUnderFeed() throws Exception {
        open(EnumSet.of(PatchFamily.FEED_SAVE, PatchFamily.MENU_ITEMS));
        Preference row = row();
        assertNotNull(row);
        PreferenceGroup feed = row.getParent();
        assertEquals("Feed", feed.getTitle().toString());
        assertEquals("Items in the three-dot menus", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().startsWith("Every item shows."));
        String[] keys = new String[feed.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = feed.getPreference(i).getKey();
        int at = Arrays.asList(keys).indexOf(Settings.HIDDEN_MENU_ITEMS.key);
        assertEquals(Arrays.toString(keys), Settings.HIDE_LIKED_BY.key, keys[at - 1]);
        assertEquals(Arrays.asList(Settings.HIDDEN_MENU_ITEMS, Settings.MENU_ORDER), PatchFamily.MENU_ITEMS.choices());
        assertEquals("Three-dot menu items", PatchFamily.MENU_ITEMS.patchName);
        assertEquals("", Settings.HIDDEN_MENU_ITEMS.get());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDDEN_MENU_ITEMS.key));

        ListView list = openList();
        String[] expected = {"Report", "Mute", "Unfollow", "Not interested", "Interested", "Why you're seeing this post",
                "Playback speed", "Playback", "Remix and sequence", "Use as reference", "Use template", "Get Edits",
                "Loop this video", "Save", "Download", "Download as photo", "Download as video", "Download cover",
                "Details", "About this account", "Block", "Hide posts from this account", "AI info", "Meta AI rows", "Loop this story",
                "Add to Stories priority", "Copy username", "Copy text", "Links", "Show the whole story", "View the cover", "Watch full reel"};
        assertEquals(expected.length, list.getCount());
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], list.getItemAtPosition(i).toString());
            assertTrue("item " + i + " ticked", list.isItemChecked(i));
        }
        assertEquals("Show all", ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEUTRAL).getText().toString());
    }

    @Test public void theRowAloneMakesTheFeedSection() throws Exception {
        open(EnumSet.of(PatchFamily.MENU_ITEMS));
        assertEquals("Feed", row().getParent().getTitle().toString());
    }

    /** Unticking saves at once under the item's name, the summary names it, and ticking it again puts it back. */
    @Test public void aChangeSavesAtOnceByName() throws Exception {
        open(EnumSet.of(PatchFamily.MENU_ITEMS));
        ListView list = openList();
        tap(list, 1);
        assertEquals("MUTE", Settings.HIDDEN_MENU_ITEMS.get());
        tap(list, 0);
        assertEquals("REPORT,MUTE", Settings.HIDDEN_MENU_ITEMS.get());
        assertEquals("Left off the three-dot menus: " + L10n.isolate("Report") + ", " + L10n.isolate("Mute") + ".",
                row().getSummary().toString());
        tap(list, 1);
        tap(list, 0);
        assertEquals("", Settings.HIDDEN_MENU_ITEMS.get());
        assertTrue(row().getSummary().toString().startsWith("Every item shows."));
    }

    /** Show all ticks every item and clears the choice without closing the list. */
    @Test public void showAllPutsEveryItemBack() throws Exception {
        Settings.HIDDEN_MENU_ITEMS.save("WHY,PLAYBACK");
        open(EnumSet.of(PatchFamily.MENU_ITEMS));
        ListView list = openList();
        assertFalse(list.isItemChecked(5));
        assertFalse(list.isItemChecked(7));
        assertTrue(list.isItemChecked(0));
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("", Settings.HIDDEN_MENU_ITEMS.get());
        for (int i = 0; i < list.getCount(); i++) assertTrue("item " + i + " ticked", list.isItemChecked(i));
        assertTrue(dialog.isShowing());
    }

    /** Pause answers nothing left out without touching the saved choice. */
    @Test public void pauseKeepsTheChoice() throws Exception {
        Settings.HIDDEN_MENU_ITEMS.save("REPORT");
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("", Settings.HIDDEN_MENU_ITEMS.get());
        assertEquals("REPORT", Settings.HIDDEN_MENU_ITEMS.savedValue());
    }

    private Preference orderRow() {
        return page.getPreferenceScreen().findPreference(Settings.MENU_ORDER.key);
    }

    private AlertDialog openOrder() {
        Preference row = orderRow();
        row.getOnPreferenceClickListener().onPreferenceClick(row);
        ShadowLooper.idleMainLooper();
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    /** The buttons in [dialog] read out as [description] exactly, the posts' part first. */
    private static List<View> buttons(AlertDialog dialog, String description) {
        ArrayList<View> found = new ArrayList<>();
        dialog.getWindow().getDecorView().findViewsWithText(found, description, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        found.removeIf(view -> !description.contentEquals(view.getContentDescription()));
        return found;
    }

    private static void press(AlertDialog dialog, String description) {
        View button = buttons(dialog, description).get(0);
        assertTrue(description + " can be pressed", button.isEnabled());
        assertTrue(button.performClick());
        ShadowLooper.idleMainLooper();
    }

    /** Whether [dialog] shows [text] as a line of its own, like a part's heading. */
    private static boolean shows(AlertDialog dialog, String text) {
        ArrayList<View> found = new ArrayList<>();
        dialog.getWindow().getDecorView().findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT);
        found.removeIf(view -> !(view instanceof TextView) || !text.contentEquals(((TextView) view).getText()));
        return !found.isEmpty();
    }

    private static final String EMPTY_ORDER = "Put the items of the three-dot menus in your own order. Right now every menu keeps "
            + "Instagram's order.";

    /** Menu order (#1016) sits right under the items, starts empty so every menu keeps Instagram's order, and a backup keeps it. */
    @Test public void menuOrderSitsUnderTheItemsAndStartsEmpty() throws Exception {
        open(EnumSet.of(PatchFamily.MENU_ITEMS));
        Preference row = orderRow();
        assertNotNull(row);
        assertEquals("Menu order", row.getTitle().toString());
        assertEquals(EMPTY_ORDER, row.getSummary().toString());
        PreferenceGroup feed = row.getParent();
        int at = -1;
        for (int i = 0; i < feed.getPreferenceCount(); i++) if (feed.getPreference(i) == row) at = i;
        assertEquals(Settings.HIDDEN_MENU_ITEMS.key, feed.getPreference(at - 1).getKey());
        assertEquals("", Settings.MENU_ORDER.get());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.MENU_ORDER.key));
    }

    @Test public void noMenuOrderWithoutThePatch() throws Exception {
        open(EnumSet.of(PatchFamily.FEED_SAVE));
        assertNull(orderRow());
    }

    /**
     * Up on an item not yet placed puts it last among the placed ones, up and down trade places with a
     * neighbour, down on the last placed one sends it back to Instagram's order, and each move saves at
     * once. The stories' part keeps its own order.
     */
    @Test public void upAndDownSaveAtOnce() throws Exception {
        open(EnumSet.of(PatchFamily.MENU_ITEMS));
        AlertDialog dialog = openOrder();
        assertTrue(shows(dialog, "Posts and reels"));
        assertTrue(shows(dialog, "Stories"));
        assertTrue(shows(dialog, "Move an item up to put it first. The items you haven't moved keep Instagram's order after them."));
        assertFalse("nothing put first, so nothing to say the rest follow", shows(dialog, "Then in Instagram's order"));
        assertFalse("nothing placed has nowhere lower to go", buttons(dialog, "Move Save down").get(0).isEnabled());
        assertEquals("one Save button per part", 1, buttons(dialog, "Move Save up").size());
        assertEquals("Download is in both parts", 2, buttons(dialog, "Move Download up").size());

        press(dialog, "Move Save up");
        assertEquals("SAVE", Settings.MENU_ORDER.get());
        assertTrue(shows(dialog, "Then in Instagram's order"));
        assertEquals("Posts and reels start with " + L10n.isolate("Save") + ".", orderRow().getSummary().toString());
        assertFalse("the first can't go higher", buttons(dialog, "Move Save up").get(0).isEnabled());
        press(dialog, "Move Download up");
        assertEquals("SAVE,DOWNLOAD", Settings.MENU_ORDER.get());
        press(dialog, "Move Download up");
        assertEquals("DOWNLOAD,SAVE", Settings.MENU_ORDER.get());
        press(dialog, "Move Download down");
        assertEquals("SAVE,DOWNLOAD", Settings.MENU_ORDER.get());
        press(dialog, "Move Download down");
        assertEquals("back to Instagram's order", "SAVE", Settings.MENU_ORDER.get());

        press(dialog, "Move Copy username up");
        List<View> download = buttons(dialog, "Move Download up");
        assertTrue(download.get(1).performClick());
        ShadowLooper.idleMainLooper();
        assertEquals("SAVE,story:COPY_USERNAME,story:DOWNLOAD", Settings.MENU_ORDER.get());
        assertEquals("Posts and reels start with " + L10n.isolate("Save") + ". Stories start with " + L10n.isolate("Copy username")
                + ", " + L10n.isolate("Download") + ".", orderRow().getSummary().toString());
        assertTrue(dialog.isShowing());
    }

    /** Reset puts every menu back to Instagram's order without closing the list. */
    @Test public void resetClearsTheOrder() throws Exception {
        Settings.MENU_ORDER.save("WHY,story:MUTE");
        open(EnumSet.of(PatchFamily.MENU_ITEMS));
        assertEquals("Posts and reels start with " + L10n.isolate("Why you're seeing this post") + ". Stories start with "
                + L10n.isolate("Mute") + ".", orderRow().getSummary().toString());
        AlertDialog dialog = openOrder();
        assertFalse(buttons(dialog, "Move Why you're seeing this post up").get(0).isEnabled());
        assertEquals("Reset", dialog.getButton(AlertDialog.BUTTON_NEUTRAL).getText().toString());
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("", Settings.MENU_ORDER.get());
        assertEquals(EMPTY_ORDER, orderRow().getSummary().toString());
        assertTrue(buttons(dialog, "Move Why you're seeing this post up").get(0).isEnabled());
        assertTrue(dialog.isShowing());
    }
}
