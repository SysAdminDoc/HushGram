/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.share;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Color;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.ArrayList;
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

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/** When Hide group buttons on the share sheet leaves the group buttons out. */
@RunWith(RobolectricTestRunner.class)
public class ShareSheetTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @Before
    public void switchOn() {
        Settings.HIDE_SHARE_SHEET_GROUP.save(true);
    }

    @After
    public void switchBack() {
        Settings.HIDE_SHARE_SHEET_GROUP.resetToDefault();
        Settings.HIDE_SHARE_SHEET_SEARCH.resetToDefault();
        Settings.HIDE_SHARE_SHEET_PEOPLE.resetToDefault();
        Settings.SHARE_SHEET_PEOPLE_AFTER_SEARCH.resetToDefault();
        ShareSheet.sheetWithBridges();
    }

    /**
     * Keep people after a search starts off, so clearing the bar hides the people again (#1074). On,
     * the first search shows them for the rest of the sheet: Instagram clears the bar when you tick
     * someone, and the people (the one you ticked with them) stay.
     */
    @Test
    public void keepPeopleAfterASearchLeavesThemOnceYouSearched() {
        assertFalse(Settings.SHARE_SHEET_PEOPLE_AFTER_SEARCH.defaultValue);
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(true);
        Settings.SHARE_SHEET_PEOPLE_AFTER_SEARCH.save(true);
        View list = new View(RuntimeEnvironment.getApplication());
        EditText field = new EditText(RuntimeEnvironment.getApplication());
        ShareSheet.people(list, bar(field));
        assertEquals("hidden until a search, as before", View.GONE, list.getVisibility());

        field.setText("a");
        assertEquals(View.VISIBLE, list.getVisibility());
        field.setText("");
        assertEquals("the search cleared, the people stay", View.VISIBLE, list.getVisibility());
        list.layout(0, 0, 688, 900);
        assertEquals("and stay when the sheet lays them out again", View.VISIBLE, list.getVisibility());

        // Another sheet starts hidden again.
        View next = new View(RuntimeEnvironment.getApplication());
        ShareSheet.people(next, bar(new EditText(RuntimeEnvironment.getApplication())));
        assertEquals(View.GONE, next.getVisibility());
    }

    /** With it off, a cleared search hides the people again, as Hide people until you search always did (#1074). */
    @Test
    public void withKeepPeopleOffAClearedSearchHidesThemAgain() {
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(true);
        View list = new View(RuntimeEnvironment.getApplication());
        EditText field = new EditText(RuntimeEnvironment.getApplication());
        ShareSheet.people(list, bar(field));
        field.setText("a");
        assertEquals(View.VISIBLE, list.getVisibility());
        field.setText("");
        assertEquals(View.GONE, list.getVisibility());
    }

    /** Under a parent that's off it does nothing: the people show from the start (#1074). */
    @Test
    public void keepPeopleDoesNothingWithItsParentOff() {
        Settings.SHARE_SHEET_PEOPLE_AFTER_SEARCH.save(true);
        View list = new View(RuntimeEnvironment.getApplication());
        EditText field = new EditText(RuntimeEnvironment.getApplication());
        ShareSheet.people(list, bar(field));
        assertEquals(View.VISIBLE, list.getVisibility());
        field.setText("a");
        field.setText("");
        assertEquals(View.VISIBLE, list.getVisibility());
    }

    /** Hide people until you search starts off, and with it off the people stay (#899). */
    @Test
    public void thePeopleStayWhileTheirSwitchIsOff() {
        assertFalse(Settings.HIDE_SHARE_SHEET_PEOPLE.defaultValue);
        View list = new View(RuntimeEnvironment.getApplication());
        EditText field = new EditText(RuntimeEnvironment.getApplication());
        ShareSheet.people(list, bar(field));
        assertEquals(View.VISIBLE, list.getVisibility());
    }

    /** With the switch on the people go while the bar is empty, show once you type, and go again when it's cleared (#899). */
    @Test
    public void thePeopleShowOnlyWhileYouSearch() {
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(true);
        View list = new View(RuntimeEnvironment.getApplication());
        EditText field = new EditText(RuntimeEnvironment.getApplication());
        ShareSheet.people(list, bar(field));
        assertEquals(View.GONE, list.getVisibility());

        field.setText("a");
        assertEquals(View.VISIBLE, list.getVisibility());

        field.setText(" ");
        assertEquals(View.GONE, list.getVisibility());
    }

    /** The sheet shows its list itself as it loads, so the people go again when it's laid out with the bar empty (#899). */
    @Test
    public void thePeopleStayGoneWhenTheSheetShowsThemAgain() {
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(true);
        View list = new View(RuntimeEnvironment.getApplication());
        EditText field = new EditText(RuntimeEnvironment.getApplication());
        ShareSheet.people(list, bar(field));
        list.setVisibility(View.VISIBLE);
        list.layout(0, 0, 688, 900);
        assertEquals(View.GONE, list.getVisibility());

        // Once you type, a layout leaves them.
        field.setText("ab");
        list.layout(0, 0, 688, 901);
        assertEquals(View.VISIBLE, list.getVisibility());
    }

    /** A list the sheet hid on its own isn't shown by typing (#899). */
    @Test
    public void aListTheSheetHidStaysHidden() {
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(true);
        View list = new View(RuntimeEnvironment.getApplication());
        list.setVisibility(View.GONE);
        EditText field = new EditText(RuntimeEnvironment.getApplication());
        ShareSheet.people(list, bar(field));
        field.setText("a");
        assertEquals(View.GONE, list.getVisibility());
    }

    /** With Hide the search bar on there's nowhere to type, so the people stay (#899). */
    @Test
    public void thePeopleStayWhenTheSearchBarIsHidden() {
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(true);
        Settings.HIDE_SHARE_SHEET_SEARCH.save(true);
        View list = new View(RuntimeEnvironment.getApplication());
        EditText field = new EditText(RuntimeEnvironment.getApplication());
        ShareSheet.people(list, bar(field));
        assertEquals(View.VISIBLE, list.getVisibility());
    }

    /** A bar without a text field, or no list, leaves everything as it is (#899). */
    @Test
    public void noTextFieldOrNoListLeavesThePeople() {
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(true);
        View list = new View(RuntimeEnvironment.getApplication());
        ShareSheet.people(list, new FrameLayout(RuntimeEnvironment.getApplication()));
        ShareSheet.people(list, null);
        assertEquals(View.VISIBLE, list.getVisibility());
        ShareSheet.people(null, bar(new EditText(RuntimeEnvironment.getApplication())));
    }

    /**
     * Instagram's sheet stretches the people's frame from the search bar down to the buttons pinned to
     * its bottom (Copy link and the rest), and keeps that room with the people gone, which left an
     * empty band above the buttons (#1074). While the people are hidden the buttons move up to where
     * the frame starts, follow it when the sheet lays out again, and go back while a search shows them.
     */
    @Test
    public void theButtonsMoveUpIntoThePeoplesRoom() {
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(true);
        Sheet sheet = new Sheet();
        View list = sheet.frame.getChildAt(0);
        EditText field = new EditText(RuntimeEnvironment.getApplication());
        ShareSheet.people(list, bar(field));
        sheet.lay(200, 1500, 1800);
        assertEquals(View.GONE, list.getVisibility());
        assertEquals("the buttons sit where the people's frame starts", -1300f, sheet.buttons.getTranslationY(), 0f);

        field.setText("a");
        assertEquals(View.VISIBLE, list.getVisibility());
        assertEquals("back under the people while you search", 0f, sheet.buttons.getTranslationY(), 0f);

        field.setText("");
        assertEquals(-1300f, sheet.buttons.getTranslationY(), 0f);

        // The keyboard opens and the sheet lays out shorter.
        sheet.lay(200, 1000, 1300);
        assertEquals(-800f, sheet.buttons.getTranslationY(), 0f);
        assertEquals("the people's frame keeps its place", 200, sheet.frame.getTop());
    }

    /** While the frame shows something of the sheet's own, its loading shimmer or its no-one-found note, the buttons stay (#1074). */
    @Test
    public void theButtonsStayWhileThePeoplesFrameShowsSomething() {
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(true);
        Sheet sheet = new Sheet();
        View list = sheet.frame.getChildAt(0);
        View loading = new View(RuntimeEnvironment.getApplication());
        sheet.frame.addView(loading);
        ShareSheet.people(list, bar(new EditText(RuntimeEnvironment.getApplication())));
        sheet.lay(200, 1500, 1800);
        assertEquals(View.GONE, list.getVisibility());
        assertEquals(0f, sheet.buttons.getTranslationY(), 0f);

        // Loaded: the shimmer goes, and the buttons move up at the next layout.
        loading.setVisibility(View.GONE);
        sheet.lay(200, 1500, 1801);
        assertEquals(-1300f, sheet.buttons.getTranslationY(), 0f);
    }

    /**
     * 458's frame also holds a stub, its loading overlay (gone, with a background of its own) and its
     * loading shimmer inside a wrapper that stays visible once the shimmer goes. That wrapper kept the
     * buttons down on the phone, leaving the band (#1074). A group showing nothing counts as nothing,
     * and the shimmer or the overlay showing still keeps the buttons down.
     */
    @Test
    public void theButtonsMoveUpPastTheShimmersEmptyWrapper() {
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(true);
        Sheet sheet = new Sheet();
        View list = sheet.frame.getChildAt(0);
        sheet.frame.addView(new ViewStub(RuntimeEnvironment.getApplication()));
        FrameLayout shimmer = new FrameLayout(RuntimeEnvironment.getApplication());
        shimmer.addView(new View(RuntimeEnvironment.getApplication()));
        shimmer.setVisibility(View.GONE);
        LinearLayout wrapper = new LinearLayout(RuntimeEnvironment.getApplication());
        wrapper.addView(shimmer);
        sheet.frame.addView(wrapper);
        FrameLayout overlay = new FrameLayout(RuntimeEnvironment.getApplication());
        overlay.setBackgroundColor(Color.BLACK);
        overlay.setVisibility(View.GONE);
        sheet.frame.addView(overlay);
        ShareSheet.people(list, bar(new EditText(RuntimeEnvironment.getApplication())));
        sheet.lay(200, 1500, 1800);
        assertEquals(View.GONE, list.getVisibility());
        assertEquals("up past the shimmer's empty wrapper", -1300f, sheet.buttons.getTranslationY(), 0f);

        shimmer.setVisibility(View.VISIBLE);
        sheet.lay(200, 1500, 1801);
        assertEquals("down while the shimmer shows", 0f, sheet.buttons.getTranslationY(), 0f);

        shimmer.setVisibility(View.GONE);
        overlay.setVisibility(View.VISIBLE);
        sheet.lay(200, 1500, 1800);
        assertEquals("down while the loading overlay shows, empty but painted", 0f, sheet.buttons.getTranslationY(), 0f);

        overlay.setVisibility(View.GONE);
        sheet.lay(200, 1500, 1801);
        assertEquals(-1300f, sheet.buttons.getTranslationY(), 0f);
    }

    /**
     * 458's sheet moves the buttons itself as it slides, to keep them on the screen, which put them
     * back over the band (#1074). While they're up they go up again before the next frame, and once a
     * search shows the people they go back to where Instagram last put them. A sheet that's gone
     * leaves the window's frames alone.
     */
    @Test
    public void theButtonsStayUpWhenTheSheetMovesThem() {
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(true);
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible();
        try {
            Activity activity = controller.get();
            Sheet sheet = new Sheet();
            View list = sheet.frame.getChildAt(0);
            EditText field = new EditText(activity);
            ShareSheet.people(list, bar(field));
            activity.setContentView(sheet);
            shadowOf(Looper.getMainLooper()).idle();
            sheet.lay(200, 1500, 1800);
            assertEquals(-1300f, sheet.buttons.getTranslationY(), 0f);

            sheet.buttons.setTranslationY(-600f);
            sheet.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals("up again before the frame", -1300f, sheet.buttons.getTranslationY(), 0f);
            sheet.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(-1300f, sheet.buttons.getTranslationY(), 0f);

            field.setText("a");
            assertEquals(View.VISIBLE, list.getVisibility());
            assertEquals("back where the sheet put them, not to 0", -600f, sheet.buttons.getTranslationY(), 0f);
            sheet.buttons.setTranslationY(-650f);
            sheet.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals("the sheet's own while you search", -650f, sheet.buttons.getTranslationY(), 0f);

            field.setText("");
            assertEquals(-1300f, sheet.buttons.getTranslationY(), 0f);
            field.setText("b");
            assertEquals(-650f, sheet.buttons.getTranslationY(), 0f);

            field.setText("");
            View decor = activity.getWindow().getDecorView();
            activity.setContentView(new View(activity));
            sheet.buttons.setTranslationY(-700f);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals("a closed sheet is left alone", -700f, sheet.buttons.getTranslationY(), 0f);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /** With Hide people until you search off, the people and the buttons stay where Instagram puts them (#1074). */
    @Test
    public void theButtonsStayWithThePeoplesSwitchOff() {
        Sheet sheet = new Sheet();
        View list = sheet.frame.getChildAt(0);
        ShareSheet.people(list, bar(new EditText(RuntimeEnvironment.getApplication())));
        sheet.lay(200, 1500, 1800);
        assertEquals(View.VISIBLE, list.getVisibility());
        assertEquals(0f, sheet.buttons.getTranslationY(), 0f);
    }

    /**
     * With the buttons drawn up under the search bar, the sheet kept its height, black from the
     * buttons to the bottom of the screen (#1074). Once its container asks about the sheet, each
     * height the sheet answers is its top down to the bottom of the buttons, and the sheet is sent to
     * the height it opens at to fit them, where a light drag down springs back. A search that shows
     * the people sends it to its own stretched height, and clearing the search fits it again.
     */
    @Test
    public void theSheetFitsTheSearchBarAndTheButtons() {
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(true);
        List<Object> settled = new ArrayList<>();
        List<Object> expanded = new ArrayList<>();
        Object fragment = new Object();
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible();
        try {
            Activity activity = controller.get();
            Sheet sheet = new Sheet();
            ShareSheet.sheetWith(asked -> asked == fragment ? sheet : null, expanded::add, settled::add, (field, root) -> 0);
            EditText field = new EditText(activity);
            ShareSheet.people(sheet.frame.getChildAt(0), bar(field));
            show(activity, sheet);
            long fitted = HookStatus.count(FamilyNames.SHARE_SHEET, ShareSheet.FITTED);
            long restored = HookStatus.count(FamilyNames.SHARE_SHEET, ShareSheet.RESTORED);
            sheet.lay(200, 1500, 1800);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(-1300f, sheet.buttons.getTranslationY(), 0f);
            assertTrue("not sent before its container asks about it", settled.isEmpty() && expanded.isEmpty());

            // The people's frame starts 200 px down and the buttons are 300 px tall: 500 of the sheet's 1800 px.
            float fits = 500f / 1800f;
            assertEquals("the height it opens at", fits, ShareSheet.sheetShare(fragment, 0.66f), 0.0001f);
            assertEquals("the height it stretches to", fits, ShareSheet.sheetShare(fragment, 1f), 0.0001f);
            assertEquals("a smaller height of Instagram's comes up to the buttons", fits, ShareSheet.sheetShare(fragment, 0.1f), 0.0001f);
            assertEquals("no height stays none", 0f, ShareSheet.sheetShare(fragment, 0f), 0f);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("sent once to the height it opens at", 1, settled.size());
            assertSame(fragment, settled.get(0));
            assertTrue("never to its stretched height while it's fitted", expanded.isEmpty());
            assertEquals(fitted + 1, HookStatus.count(FamilyNames.SHARE_SHEET, ShareSheet.FITTED));

            field.setText("a");
            assertEquals("its own height while a search shows the people", 1f, ShareSheet.sheetShare(fragment, 1f), 0f);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("sent to its own stretched height", 1, expanded.size());
            assertSame(fragment, expanded.get(0));
            assertEquals(1, settled.size());
            assertEquals(restored + 1, HookStatus.count(FamilyNames.SHARE_SHEET, ShareSheet.RESTORED));

            field.setText("");
            assertEquals(fits, ShareSheet.sheetShare(fragment, 1f), 0.0001f);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("fitted again once the search is cleared", 2, settled.size());

            // Laid out again the same, it isn't sent again.
            sheet.lay(200, 1500, 1800);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(2, settled.size());
            assertEquals(1, expanded.size());
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /**
     * With the search empty and the keyboard open, the sheet kept its own height, an empty panel down
     * to the keyboard (#1074). What the keyboard covers at the sheet's bottom now counts in what the
     * sheet needs, so the search bar and the buttons sit just above the keyboard, even where that's
     * taller than the height Instagram opens it at. Typing still gives the sheet its own height,
     * clearing the search fits it above the keyboard again, and once the keyboard closes it fits the
     * buttons alone. A keyboard whose reach can't be read leaves the sheet its own height.
     */
    @Test
    public void theSheetFitsAboveTheKeyboard() {
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(true);
        List<Object> settled = new ArrayList<>();
        List<Object> expanded = new ArrayList<>();
        Object fragment = new Object();
        int[] keyboard = {0};
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible();
        try {
            Activity activity = controller.get();
            Sheet sheet = new Sheet();
            EditText field = new EditText(activity);
            ShareSheet.sheetWith(asked -> sheet, expanded::add, settled::add, (asked, root) -> {
                assertSame("the sheet's own search field", field, asked);
                assertSame("measured over the sheet's view", sheet, root);
                return keyboard[0];
            });
            ShareSheet.people(sheet.frame.getChildAt(0), bar(field));
            show(activity, sheet);
            sheet.lay(200, 1500, 1800);
            assertEquals(500f / 1800f, ShareSheet.sheetShare(fragment, 1f), 0.0001f);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, settled.size());

            // The keyboard opens over the sheet's bottom 700 px.
            keyboard[0] = 700;
            sheet.getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("fitted again before the next frame", 2, settled.size());
            float above = 1200f / 1800f;
            assertEquals("above the keyboard, past the height it opens at", above, ShareSheet.sheetShare(fragment, 0.66f), 0.0001f);
            assertEquals(above, ShareSheet.sheetShare(fragment, 1f), 0.0001f);
            assertTrue(expanded.isEmpty());

            field.setText("a");
            assertEquals("its own height while a search shows the people", 1f, ShareSheet.sheetShare(fragment, 1f), 0f);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, expanded.size());

            field.setText("");
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("fitted above the keyboard once the search is cleared", 3, settled.size());
            assertEquals(above, ShareSheet.sheetShare(fragment, 1f), 0.0001f);

            keyboard[0] = 0;
            sheet.getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("fitted to the buttons once the keyboard closes", 4, settled.size());
            assertEquals(500f / 1800f, ShareSheet.sheetShare(fragment, 1f), 0.0001f);

            keyboard[0] = -1;
            sheet.getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("its own height with a keyboard it can't measure", 2, expanded.size());
            assertEquals(1f, ShareSheet.sheetShare(fragment, 1f), 0f);
            assertEquals(4, settled.size());
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /**
     * The sheet makes room for the keyboard itself, as bottom padding on its buttons, so the buttons
     * grow by the keyboard's height. Counting the keyboard again on top of that asked for more than
     * the whole sheet, which kept it a full height empty panel with Search at the top on the S22
     * (#1074). Only what the keyboard covers past that padding counts, so the buttons still sit just
     * above it.
     */
    @Test
    public void theKeyboardCountsOnceWhenTheSheetPadsTheButtonsForIt() {
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(true);
        List<Object> settled = new ArrayList<>();
        List<Object> expanded = new ArrayList<>();
        Object fragment = new Object();
        int[] keyboard = {0};
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible();
        try {
            Activity activity = controller.get();
            Sheet sheet = new Sheet();
            EditText field = new EditText(activity);
            ShareSheet.sheetWith(asked -> sheet, expanded::add, settled::add, (asked, root) -> keyboard[0]);
            ShareSheet.people(sheet.frame.getChildAt(0), bar(field));
            show(activity, sheet);
            sheet.lay(200, 1500, 1800);
            assertEquals(500f / 1800f, ShareSheet.sheetShare(fragment, 1f), 0.0001f);

            // The keyboard opens over the sheet's bottom 700 px, and the sheet pads the buttons'
            // bottom by as much, so the 300 px of buttons are 1000 px from 800 px down.
            keyboard[0] = 700;
            sheet.buttons.setPadding(0, 0, 0, 700);
            sheet.lay(200, 800, 1800);
            sheet.getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();
            float above = 1200f / 1800f;
            assertEquals("the search bar and the buttons above the keyboard, not the whole sheet",
                    above, ShareSheet.sheetShare(fragment, 1f), 0.0001f);
            assertEquals(above, ShareSheet.sheetShare(fragment, 0.66f), 0.0001f);

            // Padding short of the keyboard, by a bar the sheet left out of it: the rest counts.
            sheet.buttons.setPadding(0, 0, 0, 600);
            sheet.lay(200, 900, 1800);
            sheet.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(above, ShareSheet.sheetShare(fragment, 1f), 0.0001f);
            assertTrue(expanded.isEmpty());

            // Closed again, the padding goes and the sheet fits the buttons alone.
            keyboard[0] = 0;
            sheet.buttons.setPadding(0, 0, 0, 0);
            sheet.lay(200, 1500, 1800);
            sheet.getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(500f / 1800f, ShareSheet.sheetShare(fragment, 1f), 0.0001f);
            assertTrue(expanded.isEmpty());
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /**
     * The keyboard's reach is measured from where the sheet's view is laid out, so a sheet the
     * container slid down to show less of it still counts every px the keyboard covers (#1074).
     */
    @Test
    public void theKeyboardIsMeasuredFromWhereTheSheetIsLaidOut() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible();
        try {
            Activity activity = controller.get();
            Sheet sheet = new Sheet();
            show(activity, sheet);
            sheet.lay(200, 1500, 1800);
            int[] at = new int[2];
            sheet.getLocationInWindow(at);
            int bottom = at[1] + 1800;
            assertEquals(700, ShareSheet.covered(sheet, bottom - 700));
            sheet.setTranslationY(1300f);
            assertEquals("the slide doesn't count", 700, ShareSheet.covered(sheet, bottom - 700));
            assertEquals("a keyboard below the sheet covers none of it", 0, ShareSheet.covered(sheet, bottom + 50));
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /**
     * Only a sheet whose people this hid answers less, so comments, likes and Instagram's other sheets
     * keep their heights, and so does this one while its frame shows the loading shimmer, with the
     * switch off, or before the settings are ready. A sheet its container never asked about is never
     * sent anywhere (#1074).
     */
    @Test
    public void otherSheetsKeepTheirHeight() {
        Settings.HIDE_SHARE_SHEET_PEOPLE.save(true);
        List<Object> sent = new ArrayList<>();
        Object fragment = new Object();
        Object comments = new Object();
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible();
        try {
            Activity activity = controller.get();
            Sheet sheet = new Sheet();
            FrameLayout commentsView = new FrameLayout(activity);
            commentsView.layout(0, 0, 1080, 1800);
            ShareSheet.sheetWith(asked -> asked == fragment ? sheet : asked == comments ? commentsView : null, sent::add, sent::add, (field, root) -> 0);
            View loading = new View(activity);
            sheet.frame.addView(loading);
            ShareSheet.people(sheet.frame.getChildAt(0), bar(new EditText(activity)));
            show(activity, sheet);
            sheet.lay(200, 1500, 1800);

            assertEquals("a sheet whose people this never hid", 0.5f, ShareSheet.sheetShare(comments, 0.5f), 0f);
            assertEquals("a sheet with no view", 0.5f, ShareSheet.sheetShare(new Object(), 0.5f), 0f);
            assertEquals(0.5f, ShareSheet.sheetShare(null, 0.5f), 0f);
            assertEquals("while the shimmer shows", 0.66f, ShareSheet.sheetShare(fragment, 0.66f), 0f);
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(sent.isEmpty());

            loading.setVisibility(View.GONE);
            sheet.lay(200, 1500, 1801);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("fitted once the shimmer goes", 1, sent.size());

            Settings.HIDE_SHARE_SHEET_PEOPLE.save(false);
            assertEquals("its own height with the switch off", 0.66f, ShareSheet.sheetShare(fragment, 0.66f), 0f);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /** Puts [sheet] on [activity]'s screen at 1080 by 1800 px, whatever the size of the screen. */
    private static void show(Activity activity, Sheet sheet) {
        FrameLayout host = new FrameLayout(activity);
        host.addView(sheet, new FrameLayout.LayoutParams(1080, 1800));
        activity.setContentView(host);
        shadowOf(Looper.getMainLooper()).idle();
    }

    /**
     * The share sheet's body as Instagram lays it out: the people's frame, holding the list, stretched
     * down to the row of buttons pinned to the bottom, and a stub of the sheet's that shows nothing.
     * {@link #lay} puts them where a phone did; the sheet itself moves nothing.
     */
    private static final class Sheet extends ViewGroup {
        final FrameLayout frame;
        final LinearLayout buttons;

        Sheet() {
            super(RuntimeEnvironment.getApplication());
            frame = new FrameLayout(getContext());
            frame.addView(new View(getContext()));
            buttons = new LinearLayout(getContext());
            addView(frame);
            addView(new ViewStub(getContext()));
            addView(buttons);
        }

        /** The frame from [top] to [split], the buttons from there to [bottom], then the sheet laid out. */
        void lay(int top, int split, int bottom) {
            frame.layout(0, top, 1080, split);
            buttons.layout(0, split, 1080, bottom);
            forceLayout();
            measure(MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(bottom, MeasureSpec.EXACTLY));
            layout(0, 0, 1080, bottom);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        }
    }

    /** A search bar like Instagram's, a row holding an icon and the text field. */
    private static LinearLayout bar(EditText field) {
        LinearLayout bar = new LinearLayout(RuntimeEnvironment.getApplication());
        bar.addView(new View(RuntimeEnvironment.getApplication()));
        bar.addView(field);
        return bar;
    }

    /** Hide the search bar takes the sheet's search bar away, and starts off so the bar stays (#545). */
    @Test
    public void theSearchBarGoesOnlyWhileItsSwitchIsOn() {
        assertFalse(Settings.HIDE_SHARE_SHEET_SEARCH.defaultValue);
        View box = new View(RuntimeEnvironment.getApplication());
        ShareSheet.searchBox(box);
        assertEquals(View.VISIBLE, box.getVisibility());

        Settings.HIDE_SHARE_SHEET_SEARCH.save(true);
        ShareSheet.searchBox(box);
        assertEquals(View.GONE, box.getVisibility());
    }

    /**
     * The sheet shows the bar itself right after handing it over (454's onViewCreated), so the bar
     * goes again the next time it's laid out, and stays once the switch is off (#545).
     */
    @Test
    public void theSearchBarStaysGoneWhenTheSheetShowsItAgain() {
        Settings.HIDE_SHARE_SHEET_SEARCH.save(true);
        View box = new View(RuntimeEnvironment.getApplication());
        ShareSheet.searchBox(box);
        ShareSheet.searchBox(box);
        box.setVisibility(View.VISIBLE);
        box.layout(0, 0, 688, 88);
        assertEquals(View.GONE, box.getVisibility());

        Settings.HIDE_SHARE_SHEET_SEARCH.save(false);
        box.setVisibility(View.VISIBLE);
        box.layout(0, 0, 688, 90);
        assertEquals(View.VISIBLE, box.getVisibility());
    }

    /**
     * With both switches on, the row the bar sits in holds nothing else the sheet will build, so the
     * row goes too instead of leaving an empty band at the top of the sheet, and stays gone when the
     * sheet shows it again (#685).
     */
    @Test
    public void bothSwitchesTakeTheEmptySearchRowAway() {
        Settings.HIDE_SHARE_SHEET_SEARCH.save(true);
        FrameLayout row = searchRow();
        ShareSheet.searchBox(row.getChildAt(0));
        assertEquals(View.GONE, row.getVisibility());

        row.setVisibility(View.VISIBLE);
        row.layout(0, 0, 688, 132);
        assertEquals(View.GONE, row.getVisibility());
    }

    /** With the group switch off, the sheet still builds the New group button into the row later, so it stays (#685). */
    @Test
    public void theSearchRowStaysForTheGroupButton() {
        Settings.HIDE_SHARE_SHEET_GROUP.save(false);
        Settings.HIDE_SHARE_SHEET_SEARCH.save(true);
        FrameLayout row = searchRow();
        ShareSheet.searchBox(row.getChildAt(0));
        assertEquals(View.GONE, row.getChildAt(0).getVisibility());
        assertEquals(View.VISIBLE, row.getVisibility());
    }

    /** A row that still shows something stays, and so does any row once the search switch is off (#685). */
    @Test
    public void aRowThatStillShowsSomethingStays() {
        Settings.HIDE_SHARE_SHEET_SEARCH.save(true);
        FrameLayout row = searchRow();
        View extra = new View(RuntimeEnvironment.getApplication());
        row.addView(extra);
        ShareSheet.searchBox(row.getChildAt(0));
        assertEquals(View.VISIBLE, row.getVisibility());

        row.removeView(extra);
        Settings.HIDE_SHARE_SHEET_SEARCH.save(false);
        ShareSheet.searchBox(row.getChildAt(0));
        row.layout(0, 0, 688, 132);
        assertEquals(View.VISIBLE, row.getVisibility());
    }

    /** The sheet's search row: the bar, then the New group and debug stubs, which start out gone. */
    private static FrameLayout searchRow() {
        FrameLayout row = new FrameLayout(RuntimeEnvironment.getApplication());
        row.addView(new View(RuntimeEnvironment.getApplication()));
        row.addView(new ViewStub(RuntimeEnvironment.getApplication()));
        row.addView(new ViewStub(RuntimeEnvironment.getApplication()));
        return row;
    }

    /** The group switch alone leaves the search bar, and a missing bar is no trouble. */
    @Test
    public void theGroupSwitchLeavesTheSearchBarAlone() {
        View box = new View(RuntimeEnvironment.getApplication());
        ShareSheet.searchBox(box);
        assertEquals(View.VISIBLE, box.getVisibility());

        Settings.HIDE_SHARE_SHEET_SEARCH.save(true);
        ShareSheet.searchBox(null);
    }

    /** With the switch on, every group button stays away. */
    @Test
    public void theGroupButtonsGoWhileTheSwitchIsOn() {
        assertTrue(ShareSheet.hideGroupButton());
        assertTrue(ShareSheet.hideGroupAction());
        assertTrue(ShareSheet.hideGroupSend());
    }

    @Test
    public void withTheSwitchOffTheGroupButtonsStay() {
        Settings.HIDE_SHARE_SHEET_GROUP.save(false);
        try {
            assertFalse(ShareSheet.hideGroupButton());
            assertFalse(ShareSheet.hideGroupAction());
            assertFalse(ShareSheet.hideGroupSend());
        } finally {
            Settings.HIDE_SHARE_SHEET_GROUP.save(true);
        }
    }
}
