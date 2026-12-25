/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.preference.Preference;
import android.view.View;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import app.hushgram.extension.instagram.comment.SavedComments;
import app.hushgram.extension.instagram.comment.SavedCommentsRows;
import app.hushgram.extension.instagram.download.SavedProfilesRows;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;

/**
 * The Saved comments page's folders (#1243): the list goes by folder with chips to show one, a long
 * press moves a comment to another folder, and a folder's own menu renames it or takes it away.
 * Save comment asks which folder over the comment's screen once there are folders.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@SuppressWarnings("deprecation")
public class SavedCommentsPageTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();
    private Context context;

    @Before public void start() {
        context = RuntimeEnvironment.getApplication();
        SavedCommentsRows.clear(context);
        Settings.SAVE_COMMENTS.save(true);
    }

    @After public void restore() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        SavedCommentsRows.clear(context);
        Settings.SAVE_COMMENTS.resetToDefault();
    }

    private static void idle() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
    }

    @Test public void theListGoesByFolderAndALongPressMovesRenamesOrRemoves() throws Exception {
        SavedCommentsRows.save(context, "1", "first", "amy", "", 1_000L, "");
        SavedCommentsRows.save(context, "2", "second", "zed", "", 2_000L, "");
        SavedCommentsRows.save(context, "3", "third", "kim", "", 3_000L, "");
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Preference row = new Preference(controller.get());
            SavedCommentsPage page = SavedCommentsPage.open(controller.get(), row);
            idle();
            assertEquals("no folders, no chips", View.GONE, page.chips.getVisibility());
            assertEquals("no folders, no names over them", Arrays.asList("third", "second", "first"), shown(page));

            android.view.Menu menu = new android.widget.PopupMenu(context, new View(context)).getMenu();
            SavedComments.Saved first = comment(page, "first");
            SavedCommentsPage.fill(menu, first);
            assertEquals(Arrays.asList("Copy comment", "Move to folder", "Remove from the list"), titles(menu));

            assertTrue(page.pick(SavedCommentsPage.MOVE, first));
            ShadowLooper.idleMainLooper();
            AlertDialog choose = (AlertDialog) ShadowDialog.getLatestDialog();
            assertEquals("no folders yet, so only none", Collections.singletonList("No folder"), items(choose));
            choose.getButton(DialogInterface.BUTTON_NEUTRAL).performClick();
            ShadowLooper.idleMainLooper();
            AlertDialog name = (AlertDialog) ShadowDialog.getLatestDialog();
            SavedProfilesRows.field(name.getWindow().getDecorView()).setText("  Funny ");
            name.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();
            assertEquals("Comment moved to Funny", ShadowToast.getTextOfLatestToast());
            assertEquals(View.VISIBLE, page.chips.getVisibility());
            assertEquals(Arrays.asList("All", "Funny"), chips(page));
            assertEquals("each folder under its name, the rest last",
                    Arrays.asList("[Funny]", "first", "[No folder]", "third", "second"), shown(page));

            page.moveTo(comment(page, "second"), "work");
            ShadowLooper.idleMainLooper();
            assertEquals("Comment moved to work", ShadowToast.getTextOfLatestToast());
            assertEquals(Arrays.asList("[Funny]", "first", "[work]", "second", "[No folder]", "third"), shown(page));
            page.chipRow.getChildAt(2).performClick();
            assertTrue(page.chipRow.getChildAt(2).isSelected());
            assertEquals("one folder, no names", Collections.singletonList("second"), shown(page));
            page.search.setText("first");
            assertTrue("a search stays in the folder", shown(page).isEmpty());
            page.search.setText("");
            page.chipRow.getChildAt(0).performClick();

            assertTrue(page.pick(SavedCommentsPage.MOVE, comment(page, "third")));
            ShadowLooper.idleMainLooper();
            choose = (AlertDialog) ShadowDialog.getLatestDialog();
            assertEquals("its own folder at the top and marked", Arrays.asList("No folder", "Funny", "work"), items(choose));
            assertTrue(choose.getListView().isItemChecked(0));
            choose.getListView().performItemClick(null, 1, 1);
            ShadowLooper.idleMainLooper();
            assertEquals("Comment moved to Funny", ShadowToast.getTextOfLatestToast());
            assertFalse("a tap takes it at once", choose.isShowing());
            assertEquals(Arrays.asList("[Funny]", "third", "first", "[work]", "second"), shown(page));

            page.list.performItemClick(null, 3, 3);
            assertTrue("a folder's name shows just that folder", page.chipRow.getChildAt(2).isSelected());
            assertTrue(page.pickForFolder(SavedProfilesPage.RENAME_FOLDER, "work"));
            ShadowLooper.idleMainLooper();
            AlertDialog rename = (AlertDialog) ShadowDialog.getLatestDialog();
            assertEquals("work", String.valueOf(SavedProfilesRows.field(rename.getWindow().getDecorView()).getText()));
            SavedProfilesRows.field(rename.getWindow().getDecorView()).setText("Work");
            rename.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();
            assertEquals("Renamed the folder to Work", ShadowToast.getTextOfLatestToast());
            assertEquals(Arrays.asList("All", "Funny", "Work"), chips(page));
            assertTrue("the renamed folder is still the one shown", page.chipRow.getChildAt(2).isSelected());

            assertTrue(page.pickForFolder(SavedProfilesPage.REMOVE_FOLDER, "Funny"));
            ShadowLooper.idleMainLooper();
            assertEquals("Removed the folder Funny", ShadowToast.getTextOfLatestToast());
            page.chipRow.getChildAt(0).performClick();
            assertEquals(Arrays.asList("[Work]", "second", "[No folder]", "third", "first"), shown(page));
            page.moveTo(comment(page, "second"), "");
            ShadowLooper.idleMainLooper();
            assertEquals("The comment is in no folder now", ShadowToast.getTextOfLatestToast());
            assertEquals("no folders left, no chips", View.GONE, page.chips.getVisibility());
            assertEquals(Arrays.asList("third", "second", "first"), shown(page));
        }
        Utils.awaitBackgroundTasksForTests();
        SavedCommentsRows.forget();
        assertEquals("every comment stayed saved", 3, SavedComments.all(context).size());
    }

    /** Over a screen, Save comment asks which folder once there are folders: where the newest went first, and a tap saves. */
    @Test public void saveAsksWhichFolderWithTheLastOneFirst() throws Exception {
        SavedCommentsRows.save(context, "1", "old", "amy", "", 1_000L, "Alpha");
        SavedCommentsRows.save(context, "2", "newer", "amy", "", 2_000L, "Zoo");
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            assertEquals(null, SavedCommentsRows.saveAction(controller.get(), "3", "new one", "kim").invoke());
            ShadowLooper.idleMainLooper();
            AlertDialog choose = (AlertDialog) ShadowDialog.getLatestDialog();
            assertNotNull(choose);
            assertEquals("where the newest went first", Arrays.asList("Zoo", "Alpha", "No folder"), items(choose));
            assertEquals("nothing saved before the pick", 2, SavedComments.all(context).size());
            choose.getListView().performItemClick(null, 1, 1);
            ShadowLooper.idleMainLooper();
            assertEquals("Comment saved to Alpha", ShadowToast.getTextOfLatestToast());
            SavedComments.Saved saved = SavedComments.all(context).get(0);
            assertEquals("new one", saved.text);
            assertEquals("Alpha", saved.folder);
            assertEquals("Alpha", SavedComments.lastFolder(SavedComments.all(context)));

            SavedCommentsRows.saveAction(controller.get(), "3", "new one", "kim").invoke();
            ShadowLooper.idleMainLooper();
            assertEquals("Already in your saved comments", ShadowToast.getTextOfLatestToast());
        }
    }

    /** A tap opens the comment at its place on the post, or the post for one saved without its id. */
    @Test public void aTapOpensTheCommentOnItsPost() throws Exception {
        // The list puts the comment saved last on top.
        SavedCommentsRows.save(context, "", "no id", "zed", "https://www.instagram.com/p/XyZ/", 1_000L, "");
        SavedCommentsRows.save(context, "17900000000000001", "with id", "amy",
                "https://www.instagram.com/p/AbC_1-x/", 2_000L, "");
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            SavedCommentsPage page = SavedCommentsPage.open(controller.get(), new Preference(controller.get()));
            idle();
            tap(page, 0);
            Intent opened = Shadows.shadowOf(controller.get()).getNextStartedActivity();
            assertEquals("https://www.instagram.com/p/AbC_1-x?comment_id=17900000000000001", String.valueOf(opened.getData()));
            assertEquals(Intent.ACTION_VIEW, opened.getAction());
            assertEquals(controller.get().getPackageName(), opened.getPackage());

            page = SavedCommentsPage.open(controller.get(), new Preference(controller.get()));
            idle();
            tap(page, 1);
            opened = Shadows.shadowOf(controller.get()).getNextStartedActivity();
            assertEquals("https://www.instagram.com/p/XyZ/", String.valueOf(opened.getData()));
        }
    }

    private static void tap(SavedCommentsPage page, int at) {
        View row = page.list.getAdapter().getView(at, null, page.list);
        page.list.performItemClick(row, at, page.list.getAdapter().getItemId(at));
    }

    private static SavedComments.Saved comment(SavedCommentsPage page, String text) {
        for (int at = 0; at < page.list.getAdapter().getCount(); at++) {
            Object entry = page.list.getAdapter().getItem(at);
            if (entry instanceof SavedComments.Saved && ((SavedComments.Saved) entry).text.equals(text)) {
                return (SavedComments.Saved) entry;
            }
        }
        throw new AssertionError("no row for " + text);
    }

    /** The comments' texts, and each folder's name in brackets. */
    private static List<String> shown(SavedCommentsPage page) {
        List<String> shown = new ArrayList<>();
        for (int at = 0; at < page.list.getAdapter().getCount(); at++) {
            Object entry = page.list.getAdapter().getItem(at);
            if (entry instanceof SavedComments.Saved) {
                shown.add(((SavedComments.Saved) entry).text);
            } else {
                View view = page.list.getAdapter().getView(at, null, page.list);
                shown.add("[" + ((TextView) view).getText() + "]");
            }
        }
        return shown;
    }

    private static List<String> chips(SavedCommentsPage page) {
        List<String> labels = new ArrayList<>();
        for (int at = 0; at < page.chipRow.getChildCount(); at++) {
            labels.add(String.valueOf(((TextView) page.chipRow.getChildAt(at)).getText()));
        }
        return labels;
    }

    private static List<String> items(AlertDialog dialog) {
        List<String> items = new ArrayList<>();
        for (int at = 0; at < dialog.getListView().getAdapter().getCount(); at++) {
            items.add(String.valueOf(dialog.getListView().getAdapter().getItem(at)));
        }
        return items;
    }

    private static List<String> titles(android.view.Menu menu) {
        List<String> titles = new ArrayList<>();
        for (int at = 0; at < menu.size(); at++) titles.add(String.valueOf(menu.getItem(at).getTitle()));
        return titles;
    }
}
