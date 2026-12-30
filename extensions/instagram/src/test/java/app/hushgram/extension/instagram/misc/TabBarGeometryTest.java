/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Insets;
import android.view.View;
import android.view.WindowInsets;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLog;

/**
 * The glass bar's layout model (#1024) on both of Instagram's tab bars, at 450 dpi: its older bar, 48 dp (135 px)
 * with its tabs filling it, and its newer one, 64 dp (181 px) round 48 dp tabs, padding itself for the navigation bar
 * (three-button 135 px, or a 68 px gesture bar and 11 px more). The numbers are the ones {@link GlassPaddedTabBarTest}
 * sees on the bar itself.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class TabBarGeometryTest {
    private static final float DENSITY = 2.8125f;
    private static final int GAP = 3;
    private static final int TAB = 135;
    private static final int OLD_BAR = 135;
    private static final int NEW_BAR = 181;

    private static TabBarGeometry geometry(GlassHeight height) {
        return new TabBarGeometry(height, 0, GAP, DENSITY);
    }

    /** The older bar keeps no room of its own: the pill takes the whole bar, and a floating one the navigation bar's room under it. */
    @Test
    public void theOlderBar() {
        for (int nav : new int[] {0, 135, 68}) {
            TabBarGeometry bar = geometry(GlassHeight.STANDARD);
            bar.measure(nav, 0, OLD_BAR, 0, 0, TAB);
            String where = "navigation bar room " + nav;
            assertEquals(where, TabBarGeometry.Kind.OLDER, bar.kind());
            assertEquals(where, nav, bar.room());
            assertEquals(where, 0, bar.emptyAbove());
            assertEquals(where, 0, bar.emptyUnder());
            assertEquals(where, OLD_BAR + nav, bar.wantedHeight());
            assertEquals(where, GAP, bar.pillTop(0));
            assertEquals(where, OLD_BAR - GAP, bar.pillBottom(bar.wantedHeight(), 0));
            assertEquals(where + ": the Reels viewer stops at the bar's top", OLD_BAR, bar.reelsSlot());
            bar.gave(bar.wantedHeight());
            bar.measure(nav, 0, bar.wantedHeight(), 0, 0, TAB);
            assertEquals(where + ": our own height isn't Instagram's", OLD_BAR, bar.instagramHeight());
        }
    }

    /**
     * Under a floating pill the newer bar's padding holds the navigation bar's room, which counts once, the room above
     * its tabs stays out of the pill, and the Reels viewer stops at the pill's top (#997, #1015, #1019).
     */
    @Test
    public void theNewerBarUnderAFloatingPill() {
        int[][] navs = {{135, 0}, {68, 11}};
        for (int[] nav : navs) {
            TabBarGeometry bar = geometry(GlassHeight.STANDARD);
            bar.measure(nav[0], 0, NEW_BAR, 0, nav[0] + nav[1], TAB);
            String where = "navigation bar " + nav[0] + " + " + nav[1];
            assertEquals(where, TabBarGeometry.Kind.NEWER, bar.kind());
            assertEquals(where, nav[0], bar.room());
            assertEquals(where + ": Instagram's room under the tabs", nav[1], bar.emptyUnder());
            int above = NEW_BAR - nav[1] - 2 * GAP - TAB;
            assertEquals(where + ": and above them", above, bar.emptyAbove());
            assertEquals(where, NEW_BAR + nav[0], bar.wantedHeight());
            int pill = bar.pillBottom(bar.wantedHeight(), 0) - bar.pillTop(0);
            assertEquals(where + ": the pill as tall as the tabs", TAB, pill);
            assertEquals(where + ": pill bottom", NEW_BAR - nav[1] - GAP, bar.pillBottom(bar.wantedHeight(), 0));
            assertEquals(where + ": the Reels viewer stops at the pill's top", NEW_BAR - above, bar.reelsSlot());
            assertEquals(where + ": the tabs' padding", above + GAP, bar.paddingAbove());
            assertEquals(where, nav[1] + GAP + nav[0], bar.paddingUnder());
        }
    }

    /** Before the window's insets come the newer bar is told by the room above its tabs alone. */
    @Test
    public void theNewerBarBeforeItsInsets() {
        TabBarGeometry bar = geometry(GlassHeight.STANDARD);
        bar.measure(0, 0, NEW_BAR, 0, 0, TAB);
        assertEquals(TabBarGeometry.Kind.NEWER, bar.kind());
        assertEquals(NEW_BAR - 2 * GAP - TAB, bar.emptyAbove());
        assertEquals(NEW_BAR, bar.wantedHeight());
    }

    /**
     * #1062: given the navigation bar's real height, Instagram's newer bar counts it in its own, and a Tall pill puts
     * its extra on the rest. Docked, nothing of it is room under the pill.
     */
    @Test
    public void aDockedTallPillOnTheNewerBarCountingTheNavigationBar() {
        TabBarGeometry bar = geometry(GlassHeight.TALL);
        bar.measure(0, 68, NEW_BAR + 68, 0, 79, TAB);
        assertEquals(TabBarGeometry.Kind.NEWER, bar.kind());
        assertEquals(68, bar.navCounted());
        assertEquals(79, bar.emptyUnder());
        int extra = GlassTabBar.barHeightPx(GlassHeight.TALL, 152, DENSITY) - 152;
        assertEquals(NEW_BAR + 68 + extra, bar.wantedHeight());
    }

    /**
     * #1062: a floating Tall pill on the newer bar, which grows by just the navigation bar after the glass gave it its
     * height, counts that growth as the navigation bar and keeps its extra, once.
     */
    @Test
    public void aFloatingTallPillKeepsItsHeightAsTheNewerBarGrows() {
        TabBarGeometry bar = geometry(GlassHeight.TALL);
        bar.measure(68, 0, NEW_BAR, 0, 79, TAB);
        int before = bar.wantedHeight();
        bar.gave(before);
        bar.measure(68, 0, NEW_BAR + 68, 0, 79, TAB);
        assertEquals("the growth is the navigation bar", 68, bar.navCounted());
        assertEquals(NEW_BAR + 68, bar.instagramHeight());
        assertEquals("the same height as before it grew", before, bar.wantedHeight());
        bar.gave(bar.wantedHeight());
        bar.measure(68, 0, bar.wantedHeight(), 0, 79, TAB);
        assertEquals("our own height changes nothing", before, bar.wantedHeight());
    }

    /** Instagram 460's own enum for the bar's style, as MainTabUtil.applyTabBarStyle tags the bar with it. */
    private enum BarStyle { FLOATING, FIXED, FIXED_IN_FLOATING_POSITION, SOMETHING_NEWER }

    /**
     * #1024: which bar this is comes from Instagram's own style tag where the bar has one, whatever the layout looked
     * like: its floating bar and the same bar made solid in place are the newer one, FIXED the older. The first time
     * the guess from the layout disagrees, both go in the log once, and the [TAB BAR] report names both.
     */
    @Test
    public void theKindIsInstagramsTagWhereTheBarHasOne() {
        int styleId = 0x7f0b0150;
        GlassTabBar.idForTests(TabBarGeometry.STYLE_TAG, styleId);
        TabBarGeometry.resetInsetsForTests();
        ShadowLog.reset();
        try {
            View view = new View(RuntimeEnvironment.getApplication());
            view.setTag(styleId, BarStyle.FLOATING);
            TabBarGeometry older = geometry(GlassHeight.STANDARD);
            older.measure(0, 0, OLD_BAR, 0, 0, TAB);
            older.styled(TabBarGeometry.styleOf(view));
            assertEquals("the tag over the layout", TabBarGeometry.Kind.NEWER, older.kind());
            assertEquals(TabBarGeometry.Kind.OLDER, older.guessed());
            assertEquals("kind: Instagram's tag says newer (FLOATING), guessed older", older.kindLine());
            String said = "Tab bar: guessed older but Instagram's tag says newer (FLOATING)";
            assertEquals(1, logged(said));
            older.measure(0, 0, OLD_BAR, 0, 0, TAB);
            older.styled(TabBarGeometry.styleOf(view));
            assertEquals("logged once a process", 1, logged(said));

            view.setTag(styleId, BarStyle.FIXED);
            TabBarGeometry newer = geometry(GlassHeight.STANDARD);
            newer.measure(0, 0, NEW_BAR, 0, 0, TAB);
            newer.styled(TabBarGeometry.styleOf(view));
            assertEquals(TabBarGeometry.Kind.OLDER, newer.kind());
            assertEquals("kind: Instagram's tag says older (FIXED), guessed newer", newer.kindLine());
            assertEquals("not twice in a process", 0, logged("Instagram's tag says older"));

            view.setTag(styleId, BarStyle.FIXED_IN_FLOATING_POSITION);
            older.styled(TabBarGeometry.styleOf(view));
            assertEquals("made solid for Reels, still the newer bar", TabBarGeometry.Kind.NEWER, older.kind());
        } finally {
            GlassTabBar.idForTests(TabBarGeometry.STYLE_TAG, null);
            TabBarGeometry.resetInsetsForTests();
        }
    }

    /** With no tag to read, one that isn't Instagram's enum, or a style this doesn't know, the layout's guess stands, unlogged. */
    @Test
    public void withoutATagTheKindIsGuessed() {
        int styleId = 0x7f0b0151;
        TabBarGeometry.resetInsetsForTests();
        ShadowLog.reset();
        try {
            View view = new View(RuntimeEnvironment.getApplication());
            GlassTabBar.idForTests(TabBarGeometry.STYLE_TAG, 0);
            view.setTag(styleId, BarStyle.FIXED);
            assertNull("no such tag in this Instagram", TabBarGeometry.styleOf(view));
            GlassTabBar.idForTests(TabBarGeometry.STYLE_TAG, styleId);
            view.setTag(styleId, "FIXED");
            assertNull("not Instagram's enum", TabBarGeometry.styleOf(view));
            view.setTag(styleId, null);
            assertNull("not styled yet", TabBarGeometry.styleOf(view));
            view.setTag(styleId, BarStyle.SOMETHING_NEWER);
            for (int laidOut : new int[] {OLD_BAR, NEW_BAR}) {
                TabBarGeometry bar = geometry(GlassHeight.STANDARD);
                bar.measure(0, 0, laidOut, 0, 0, TAB);
                for (String style : new String[] {null, TabBarGeometry.styleOf(view)}) {
                    bar.styled(style);
                    assertEquals(laidOut + " " + style, bar.guessed(), bar.kind());
                    assertEquals("kind: Instagram's tag " + (style == null ? "not on the bar"
                            : "says no bar known here (SOMETHING_NEWER)") + ", guessed "
                            + TabBarGeometry.word(bar.guessed()), bar.kindLine());
                }
            }
            assertEquals(TabBarGeometry.Kind.OLDER, kindAt(OLD_BAR));
            assertEquals(TabBarGeometry.Kind.NEWER, kindAt(NEW_BAR));
            assertEquals("nothing to disagree with", 0, logged("Tab bar: guessed"));
        } finally {
            GlassTabBar.idForTests(TabBarGeometry.STYLE_TAG, null);
            TabBarGeometry.resetInsetsForTests();
        }
    }

    private static TabBarGeometry.Kind kindAt(int laidOut) {
        TabBarGeometry bar = geometry(GlassHeight.STANDARD);
        bar.measure(0, 0, laidOut, 0, 0, TAB);
        bar.styled(null);
        return bar.kind();
    }

    private static int logged(String text) {
        int count = 0;
        for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.contains(text)) count++;
        }
        return count;
    }

    /** A tab that fills the bar, or none with a height yet, leaves no room above the tabs. */
    @Test
    public void roomAboveTheTabs() {
        assertEquals(0, TabBarGeometry.roomAboveTabs(0, 175));
        assertEquals(0, TabBarGeometry.roomAboveTabs(TAB, TAB));
        assertEquals(40, TabBarGeometry.roomAboveTabs(TAB, 175));
        assertEquals("the lift is the room before a pass", 20, new TabBarGeometry(GlassHeight.STANDARD, 20, GAP, DENSITY).room());
    }

    /**
     * What Instagram was last told for the navigation bar: taken by a floating pill, the room kept under the pill and
     * its sheets; given through, nothing kept; hidden by HushGram's full screen, the pill keeps its room and the sheets
     * none; given over the keyboard, the pill keeps the room it had and Instagram pads by the height itself.
     */
    @Test
    public void theNavigationBarsAnswer() {
        TabBarGeometry.resetInsetsForTests();
        try {
            TabBarGeometry.navTakenByThePill(135, false);
            assertEquals(135, TabBarGeometry.navRoom(true));
            assertEquals("a docked pill keeps none", 0, TabBarGeometry.navRoom(false));
            assertEquals(135, TabBarGeometry.sheetRoom(true));
            assertEquals(0, TabBarGeometry.sheetRoom(false));
            assertEquals(135, TabBarGeometry.navUnpadded());

            TabBarGeometry.navGivenOverTheKeyboard(135);
            assertEquals("the pill stays where it was", 135, TabBarGeometry.navRoom(true));
            assertEquals(0, TabBarGeometry.sheetRoom(true));
            assertEquals(135, TabBarGeometry.navGiven());
            assertEquals("Instagram pads by it itself", 0, TabBarGeometry.navUnpadded());

            TabBarGeometry.navGivenThrough(135);
            assertEquals(0, TabBarGeometry.navRoom(true));
            assertEquals(135, TabBarGeometry.navGiven());

            TabBarGeometry.navHidden(68);
            assertEquals("a hidden bar's room under the pill (#285)", 68, TabBarGeometry.navRoom(true));
            assertEquals("no bar for a sheet to stop above", 0, TabBarGeometry.sheetRoom(true));
            assertEquals(68, TabBarGeometry.navUnpadded());

            TabBarGeometry.navTakenByThePill(68, true);
            assertEquals(68, TabBarGeometry.navRoom(true));
            assertEquals(0, TabBarGeometry.sheetRoom(true));

            TabBarGeometry.navGivenThrough(-1);
            assertEquals(0, TabBarGeometry.navGiven());
        } finally {
            TabBarGeometry.resetInsetsForTests();
        }
    }

    /**
     * Whether the last answer was made with the keyboard up (#209, #1081, #1086), which the [TAB BAR] report shows: up
     * once Instagram is given the height over the keyboard or a sheet keeps it, down again with the next answer
     * without it.
     */
    @Test
    public void theKeyboardGoesWithTheAnswer() {
        TabBarGeometry.resetInsetsForTests();
        try {
            TabBarGeometry.navTakenByThePill(135, false);
            assertFalse(TabBarGeometry.keyboardUp());
            TabBarGeometry.navGivenOverTheKeyboard(135);
            assertTrue(TabBarGeometry.keyboardUp());
            assertEquals("navigation bar: answered 0 for 135 px, given 135 px, sheets keep 0 px, keyboard up",
                    TabBarGeometry.insetsLine());
            TabBarGeometry.navTakenByThePill(135, false);
            assertFalse(TabBarGeometry.keyboardUp());
            TabBarGeometry.navTakenOverTheKeyboard(135);
            assertTrue("a sheet over the pill keeps the room with the keyboard up", TabBarGeometry.keyboardUp());
            assertEquals(135, TabBarGeometry.sheetRoom(true));
            assertEquals(0, TabBarGeometry.navGiven());
            TabBarGeometry.navGivenThrough(135);
            assertFalse(TabBarGeometry.keyboardUp());
            TabBarGeometry.navGivenOverTheKeyboard(135);
            TabBarGeometry.navHidden(68);
            assertFalse(TabBarGeometry.keyboardUp());
            assertEquals("navigation bar: answered 0 for 68 px, given 0 px, sheets keep 0 px, keyboard down",
                    TabBarGeometry.insetsLine());
        } finally {
            TabBarGeometry.resetInsetsForTests();
        }
    }

    /**
     * The window's own bars, which a story's header, reply box, buttons and seek bar keep clear of (#1076): a cutout
     * past the status bar, the button bar of three-button navigation, a gesture bar and the swipe area over it, the
     * keyboard, and a bar full screen hides.
     */
    @Test
    public void theWindowsOwnBars() {
        WindowInsets buttons = new WindowInsets.Builder()
                .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, 63, 0, 0))
                .setInsets(WindowInsets.Type.displayCutout(), Insets.of(0, 80, 0, 0))
                .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 126))
                .build();
        assertEquals("a cutout past the status bar", 80, TabBarGeometry.barsAbove(buttons));
        assertEquals("the button bar", 126, TabBarGeometry.barsUnder(buttons, false));
        assertEquals("no swipe area past it", 126, TabBarGeometry.barsUnder(buttons, true));
        WindowInsets gestures = new WindowInsets.Builder()
                .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 42))
                .setInsets(WindowInsets.Type.mandatorySystemGestures(), Insets.of(0, 0, 0, 84))
                .build();
        assertEquals("the gesture bar", 42, TabBarGeometry.barsUnder(gestures, false));
        assertEquals("a drag over its swipe area goes home", 84, TabBarGeometry.barsUnder(gestures, true));
        WindowInsets keys = new WindowInsets.Builder()
                .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 126))
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, 900))
                .build();
        assertEquals("the keyboard", 900, TabBarGeometry.barsUnder(keys, false));
        WindowInsets hidden = new WindowInsets.Builder()
                .setInsetsIgnoringVisibility(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 126))
                .setVisible(WindowInsets.Type.navigationBars(), false)
                .build();
        assertEquals("a bar full screen hides", 0, TabBarGeometry.barsUnder(hidden, false));
        assertEquals("no insets yet", 0, TabBarGeometry.barsUnder((WindowInsets) null, true));
        assertEquals(0, TabBarGeometry.barsAbove((WindowInsets) null));
    }
}
