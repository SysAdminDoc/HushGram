/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPopupMenu;

import java.util.ArrayList;
import java.util.List;

import app.hushgram.extension.instagram.feed.ConfirmDialog;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.ScreenColors;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * HushGram's pop-up menus as glass (#966): the same lines in a rounded pane, a tap passed to the menu's own listener,
 * the tint nearly solid where the phone doesn't blur, and the plain menu for anything it can't pass taps on for.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GlassMenuTest {
    private static final String FAMILY = FamilyNames.GLASS_CHAT;

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private Activity activity;
    private View anchor;
    private final List<Integer> tapped = new ArrayList<>();

    @Before
    public void prepare() {
        HookStatus.clear();
        tapped.clear();
    }

    @After
    public void restore() {
        GlassMenu.resetForTests();
        HookStatus.clear();
        Settings.GLASS_MENUS.resetToDefault();
        Settings.GLASS_MENU_RIM.resetToDefault();
        Settings.GLASS_DIALOGS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    /** The line Diagnostics shows for [family], or "" when it has none. */
    private static String reportLine(String family) {
        for (String line : HookStatus.report()) {
            if (line.startsWith(family + ":")) return line;
        }
        return "";
    }

    /**
     * Glass menus (#966): off by default, so HushGram's own menus stay plain; on, each one goes through
     * {@link GlassMenu#pop} as glass, counted under the glass tab bar's family, whose section holds the switch; and
     * plain again while HushGram is paused.
     */
    @Test
    public void glassMenusPutsHushGramsOwnMenusOnGlassWhileItsOn() {
        GlassMenu.blursForTests = true;
        assertEquals(Boolean.FALSE, Settings.GLASS_MENUS.defaultValue);
        assertFalse("off by default", GlassMenu.wanted());
        PopupMenu plain = menu();
        GlassMenu.pop(plain, anchor);
        assertNull(GlassMenu.shownFor(plain));
        assertSame(plain, ShadowPopupMenu.getLatestPopupMenu());
        GlassMenu.dismiss(plain);

        Settings.GLASS_MENUS.save(true);
        assertTrue(GlassMenu.wanted());
        PopupMenu popup = menu();
        GlassMenu.pop(popup, anchor);
        Dialog glass = GlassMenu.shownFor(popup);
        assertNotNull("shown as glass", glass);
        String line = reportLine(FamilyNames.GLASS_TAB_BAR);
        assertTrue(line, line.contains(GlassMenu.COUNT_SHOWN + " 1"));
        assertTrue(lines(glass).get(1).performClick());
        ShadowLooper.idleMainLooper();
        assertEquals(java.util.Collections.singletonList(8), tapped);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", GlassMenu.wanted());
        PopupMenu paused = menu();
        GlassMenu.pop(paused, anchor);
        assertNull(GlassMenu.shownFor(paused));
        assertSame(paused, ShadowPopupMenu.getLatestPopupMenu());
    }

    private PopupMenu menu() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(activity);
        anchor = new View(activity);
        root.addView(anchor, new FrameLayout.LayoutParams(144, 144, Gravity.END | Gravity.TOP));
        activity.setContentView(root);
        ShadowLooper.idleMainLooper();
        PopupMenu popup = new PopupMenu(activity, anchor, Gravity.END);
        Menu menu = popup.getMenu();
        menu.add(0, 7, 0, "Mark as read").setIcon(new ColorDrawable(Color.WHITE));
        MenuItem held = menu.add(1, 8, 1, "Always hold Seen in this chat");
        held.setCheckable(true);
        held.setChecked(true);
        menu.add(1, 9, 2, "Jump to a date");
        popup.setOnMenuItemClickListener(item -> {
            tapped.add(item.getItemId());
            return true;
        });
        return popup;
    }

    private static List<View> lines(Dialog dialog) {
        List<View> lines = new ArrayList<>();
        collect(dialog.getWindow().getDecorView(), lines);
        return lines;
    }

    private static void collect(View at, List<View> lines) {
        if (at.getTag() instanceof MenuItem) lines.add(at);
        if (!(at instanceof ViewGroup)) return;
        for (int i = 0; i < ((ViewGroup) at).getChildCount(); i++) collect(((ViewGroup) at).getChildAt(i), lines);
    }

    private static String text(View line) {
        StringBuilder said = new StringBuilder();
        for (int i = 0; i < ((ViewGroup) line).getChildCount(); i++) {
            View child = ((ViewGroup) line).getChildAt(i);
            if (child instanceof TextView) said.append('[').append(((TextView) child).getText()).append(']');
        }
        return said.toString();
    }

    @Test
    public void glassListsTheSameLinesAndATapReachesTheMenusListener() {
        GlassMenu.blursForTests = true;
        PopupMenu popup = menu();
        assertTrue(GlassMenu.show(popup, anchor, true, FAMILY));
        Dialog glass = GlassMenu.shownFor(popup);
        assertNotNull(glass);
        assertNull("the plain menu never opened", ShadowPopupMenu.getLatestPopupMenu());

        List<View> lines = lines(glass);
        assertEquals(3, lines.size());
        assertEquals("[Mark as read]", text(lines.get(0)));
        assertEquals("the checked line carries a tick",
                "[Always hold Seen in this chat][" + GlassMenu.TICK + "]", text(lines.get(1)));
        assertEquals("[Jump to a date]", text(lines.get(2)));
        float density = activity.getResources().getDisplayMetrics().density;
        assertEquals("a line is as tall as a button", Math.round(GlassMenu.ROW_DP * density), lines.get(0).getMinimumHeight());

        assertTrue(lines.get(2).performClick());
        ShadowLooper.idleMainLooper();
        assertEquals(java.util.Collections.singletonList(9), tapped);
        assertFalse("a tap closes it", glass.isShowing());
        assertNull(GlassMenu.shownFor(popup));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(GlassMenu.COUNT_SHOWN + " 1"));
    }

    /** A menu that waits for its close, as a story held still under a list does, hears the glass close too. */
    @Test
    public void whatWaitsForTheMenuToCloseHearsTheGlassClose() {
        GlassMenu.blursForTests = false;
        PopupMenu popup = menu();
        List<PopupMenu> closed = new ArrayList<>();
        assertTrue(GlassMenu.show(popup, anchor, true, FAMILY));
        GlassMenu.onClose(popup, closed::add);
        lines(GlassMenu.shownFor(popup)).get(0).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(java.util.Collections.singletonList(popup), closed);
        assertEquals(java.util.Collections.singletonList(7), tapped);

        GlassMenu.onClose(popup, closed::add);
        assertTrue(GlassMenu.show(popup, anchor, true, FAMILY));
        GlassMenu.dismiss(popup);
        ShadowLooper.idleMainLooper();
        assertEquals("closed from outside, once", 2, closed.size());
    }

    @Test
    public void thePaneIsSeeThroughOverABlurAndNearlySolidWithout() {
        GlassMenu.blursForTests = true;
        PopupMenu popup = menu();
        assertTrue(GlassMenu.show(popup, anchor, true, FAMILY));
        Dialog glass = GlassMenu.shownFor(popup);
        GradientDrawable pane = (GradientDrawable) glass.getWindow().getDecorView().getBackground();
        assertEquals(GlassMenu.tint(GlassMenu.LIGHT, true), pane.getColor().getDefaultColor());
        assertEquals(GlassMenu.GLASS_ALPHA, Color.alpha(pane.getColor().getDefaultColor()));
        WindowManager.LayoutParams where = glass.getWindow().getAttributes();
        assertEquals("no dimming behind a menu", 0, where.flags & WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        assertEquals(Gravity.TOP | Gravity.LEFT, where.gravity);
        GlassMenu.dismiss(popup);
        assertFalse(glass.isShowing());

        GlassMenu.blursForTests = false;
        assertTrue(GlassMenu.show(popup, anchor, true, FAMILY));
        pane = (GradientDrawable) GlassMenu.shownFor(popup).getWindow().getDecorView().getBackground();
        assertEquals(GlassMenu.CLEAR_ALPHA, Color.alpha(pane.getColor().getDefaultColor()));
        assertEquals(0xf2ffffff, pane.getColor().getDefaultColor());
    }

    @Test
    public void aDarkScreenGetsADarkPane() {
        RuntimeEnvironment.setQualifiers("+night");
        GlassMenu.blursForTests = true;
        PopupMenu popup = menu();
        assertTrue(GlassMenu.show(popup, anchor, true, FAMILY));
        GradientDrawable pane = (GradientDrawable) GlassMenu.shownFor(popup).getWindow().getDecorView().getBackground();
        assertEquals(GlassMenu.tint(GlassMenu.DARK, true), pane.getColor().getDefaultColor());
    }

    /**
     * Brighter rim on glass menus (D#966): a dark menu's edge comes up clearly off a black screen while the pane
     * inside stays as it was. It waits on Glass menus, so a chat's More menu on glass through Glass in chats alone
     * keeps the hairline.
     */
    @Test
    public void aBrighterRimLiftsADarkMenusEdgeOffABlackScreen() {
        RuntimeEnvironment.setQualifiers("+night");
        GlassMenu.blursForTests = true;
        assertEquals(Boolean.FALSE, Settings.GLASS_MENU_RIM.defaultValue);
        Settings.GLASS_MENUS.save(true);
        PopupMenu popup = menu();
        Bitmap plain = paneOnBlack(popup);

        Settings.GLASS_MENU_RIM.save(true);
        assertTrue(GlassMenu.brightRim());
        Bitmap bright = paneOnBlack(popup);
        assertTrue("the edge: " + Integer.toHexString(plain.getPixel(100, 0)) + " then "
                        + Integer.toHexString(bright.getPixel(100, 0)),
                Color.red(bright.getPixel(100, 0)) > Color.red(plain.getPixel(100, 0)) + 40);
        assertTrue("the side too", Color.red(bright.getPixel(0, 50)) > Color.red(plain.getPixel(0, 50)) + 40);
        assertEquals("the pane inside is as it was", plain.getPixel(100, 50), bright.getPixel(100, 50));
        assertEquals(GlassMenu.BRIGHT_RIM_LIGHT, GlassMenu.rim(false, true));
        assertEquals(GlassMenu.RIM_LIGHT, GlassMenu.rim(false, false));

        Settings.GLASS_MENUS.save(false);
        assertFalse("it waits on Glass menus", GlassMenu.brightRim());
        assertEquals("a chat's More menu on glass keeps the hairline", plain.getPixel(100, 0),
                paneOnBlack(popup).getPixel(100, 0));
    }

    /**
     * Glass dialogs (D#1075): the Refresh this list? question, asked through the same {@link ConfirmDialog#ask} the
     * Following feed's refresh asks through, keeps its solid panel while the switch is off or Glass menus is, and opens
     * on the menus' glass, over the look's own dialog surface, once both are on. The dim behind it stays.
     */
    @Test
    public void glassDialogsPutHushGramsOwnQuestionsOnTheMenusGlass() {
        GlassMenu.blursForTests = true;
        menu();
        float density = activity.getResources().getDisplayMetrics().density;
        int surface = ScreenColors.current().dialog;
        assertEquals(Boolean.FALSE, Settings.GLASS_DIALOGS.defaultValue);
        GradientDrawable plain = askedPane();
        assertEquals("off, the solid panel", surface, plain.getColor().getDefaultColor());
        assertEquals(12 * density, plain.getCornerRadius(), 0.5f);

        Settings.GLASS_DIALOGS.save(true);
        assertFalse("it waits on Glass menus", GlassMenu.glassDialogs());
        assertEquals(surface, askedPane().getColor().getDefaultColor());
        String report = HookStatus.report().toString();
        assertFalse(report, report.contains(GlassMenu.COUNT_DIALOGS));

        Settings.GLASS_MENUS.save(true);
        assertTrue(GlassMenu.glassDialogs());
        GradientDrawable glass = askedPane();
        assertEquals(GlassMenu.tint(surface, true), glass.getColor().getDefaultColor());
        assertEquals(GlassMenu.GLASS_ALPHA, Color.alpha(glass.getColor().getDefaultColor()));
        assertEquals("the menus' corners", GlassMenu.CORNER_DP * density, glass.getCornerRadius(), 0.5f);
        assertTrue(reportLine(FamilyNames.GLASS_TAB_BAR), reportLine(FamilyNames.GLASS_TAB_BAR)
                .contains(GlassMenu.COUNT_DIALOGS + " 1"));

        GlassMenu.blursForTests = false;
        assertEquals("nearly solid without a blur", GlassMenu.CLEAR_ALPHA,
                Color.alpha(askedPane().getColor().getDefaultColor()));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused, the solid panel", surface, askedPane().getColor().getDefaultColor());
    }

    /** The panel behind a Refresh this list? question asked over [activity], then the question closed. */
    private GradientDrawable askedPane() {
        android.app.AlertDialog question = ConfirmDialog.ask(activity, "Refresh this list?", "Refresh", () -> { }, null,
                gone -> { });
        assertNotNull(question);
        assertTrue(question.isShowing());
        assertTrue("the dim behind a question stays",
                (question.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0);
        GradientDrawable pane = (GradientDrawable) question.getWindow().getDecorView().getBackground();
        question.dismiss();
        ShadowLooper.idleMainLooper();
        return pane;
    }

    /** [popup] shown as glass, its pane drawn 200 by 100 over black, then closed. */
    private Bitmap paneOnBlack(PopupMenu popup) {
        assertTrue(GlassMenu.show(popup, anchor, true, FAMILY));
        GradientDrawable pane = (GradientDrawable) GlassMenu.shownFor(popup).getWindow().getDecorView().getBackground();
        Bitmap bitmap = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.BLACK);
        pane.setBounds(0, 0, 200, 100);
        pane.draw(canvas);
        GlassMenu.dismiss(popup);
        return bitmap;
    }

    @Test
    public void unwantedOrWithASubmenuItShowsThePlainMenu() {
        PopupMenu popup = menu();
        assertFalse(GlassMenu.show(popup, anchor, false, FAMILY));
        assertSame(popup, ShadowPopupMenu.getLatestPopupMenu());
        assertNull(GlassMenu.shownFor(popup));
        GlassMenu.dismiss(popup);

        PopupMenu nested = menu();
        nested.getMenu().addSubMenu("More choices").add("Inside");
        assertNull("a submenu can't pass its taps on", GlassMenu.lines(nested));
        assertFalse(GlassMenu.show(nested, anchor, true, FAMILY));
        assertSame(nested, ShadowPopupMenu.getLatestPopupMenu());
        String report = HookStatus.report().toString();
        assertFalse(report, report.contains(GlassMenu.COUNT_SHOWN));
    }

    @Test
    public void tintKeepsTheColourAndSetsHowMuchShowsThrough() {
        assertEquals(0xb4262628, GlassMenu.tint(GlassMenu.DARK, true));
        assertEquals(0xf2262628, GlassMenu.tint(GlassMenu.DARK, false));
        assertEquals(0xb4ffffff, GlassMenu.tint(GlassMenu.LIGHT, true));
    }
}
