/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/**
 * #997: with the liquid look each tab's icon sits in the middle of its slot on the pill, and Search's in its
 * circle, on a tab bar built the way Instagram 457 builds its own, at the reporter's 1080x2340 screen and 450 dpi
 * with the reporter's switches, left to right and right to left. Before and after Instagram lays the bar out
 * again, whatever else the bar holds, and at the widest Side margin.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 33, qualifiers = "en-rUS-w384dp-h832dp-450dpi")
public class GlassTabSlotsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** The reporter's tab buttons, in the order the [SCREEN] report of #997 listed them. */
    private static final String[] REPORTERS = {"feed_tab", "clips_tab", "direct_tab", "search_tab", "profile_tab"};

    /** How far an icon's middle may show from its slot's: the emulator check's own 2 px. */
    private static final float NEAR = 2f;

    @After public void resetGlassSettings() {
        GlassTabBar.animationsOnForTests = null;
        Settings.GLASS_TAB_BAR.resetToDefault();
        Settings.GLASS_TAB_BAR_BLUR.resetToDefault();
        Settings.GLASS_TAB_BAR_FLOAT.resetToDefault();
        Settings.GLASS_TAB_BAR_REELS_BEHIND.resetToDefault();
        Settings.GLASS_TAB_BAR_HEIGHT.resetToDefault();
        Settings.GLASS_TAB_BAR_OPACITY.resetToDefault();
        Settings.GLASS_TAB_BAR_HAPTICS.resetToDefault();
        Settings.GLASS_TAB_BAR_TAP_SOUND.resetToDefault();
        Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.resetToDefault();
        Settings.GLASS_TAB_BAR_SLIDE.resetToDefault();
        Settings.GLASS_TAB_BAR_LIQUID.resetToDefault();
        Settings.GLASS_TAB_BAR_KEEP_SIZE.resetToDefault();
        Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.resetToDefault();
        Settings.GLASS_TAB_BAR_HOLD_LENS.resetToDefault();
        Settings.GLASS_TAB_BAR_SHRINK_ON_SCROLL.resetToDefault();
        Settings.GLASS_TAB_BAR_MATERIAL.resetToDefault();
        Settings.GLASS_TAB_BAR_REFRACT.resetToDefault();
        Settings.GLASS_TAB_BAR_TINT.resetToDefault();
        Settings.GLASS_TAB_BAR_SIDE_MARGIN.resetToDefault();
        Settings.GLASS_TAB_BAR_PILL_SIDE.resetToDefault();
        BaseSettings.DEBUG.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        GlassTabBar.resetForTests();
    }

    /** The reporter's switches from the #997 export: Glass tab bar with blur, floating, liquid, Keep size and the lens. */
    private static void reportersSwitches() {
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_BLUR.save(true);
        Settings.GLASS_TAB_BAR_FLOAT.save(true);
        Settings.GLASS_TAB_BAR_HAPTICS.save(false);
        Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.save(false);
        Settings.GLASS_TAB_BAR_SLIDE.save(false);
        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        Settings.GLASS_TAB_BAR_KEEP_SIZE.save(true);
        Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.save(false);
        Settings.GLASS_TAB_BAR_HOLD_LENS.save(true);
        Settings.GLASS_TAB_BAR_SHRINK_ON_SCROLL.save(false);
        Settings.GLASS_TAB_BAR_MATERIAL.save(false);
        Settings.GLASS_TAB_BAR_REFRACT.save(false);
        Settings.GLASS_TAB_BAR_REELS_BEHIND.save(true);
        Settings.GLASS_TAB_BAR_TAP_SOUND.save(false);
    }

    /** The reporter's own bar, each tab opened in turn: every icon in its slot, Search's in its circle. */
    @Test
    public void everyIconSitsInItsSlotOnTheReportersBar() {
        for (boolean rtl : new boolean[]{false, true}) {
            for (int padding : new int[]{0, 20}) {
                try (IgBar host = new IgBar(rtl, padding, 0, REPORTERS)) {
                    String where = (rtl ? "right to left" : "left to right") + ", Instagram's padding " + padding + " dp";
                    assertEquals(where + ": the reporter's screen", 1080, host.width);
                    host.apply();
                    assertIconsInSlots(where, host);
                    for (String name : REPORTERS) {
                        host.select(name);
                        host.settle();
                        assertIconsInSlots(where + ", " + name + " open", host);
                    }
                }
            }
        }
    }

    /**
     * A view in the bar that isn't a tab button, a marker or a spacer as a layout Instagram's servers hand some
     * accounts may hold, gets no slot of its own, so it moves no icon off its slot, and isn't moved itself.
     */
    @Test
    public void aViewInTheBarThatIsNotATabGetsNoSlot() {
        for (boolean rtl : new boolean[]{false, true}) {
            for (String extra : new String[]{"tab_selection", null}) {
                for (int at : new int[]{0, REPORTERS.length}) {
                    try (IgBar host = new IgBar(rtl, 0, 0, REPORTERS)) {
                        View other = host.addOther(extra, at, 8);
                        host.apply();
                        String where = (rtl ? "right to left" : "left to right") + ", "
                                + (extra == null ? "a view without an id" : extra) + " at " + at;
                        assertIconsInSlots(where, host);
                        assertEquals(where + ": left where Instagram put it", 0f, other.getTranslationX(), 0f);
                        assertEquals(where + ": not faded", 1f, other.getAlpha(), 0f);
                        assertEquals(where + ": still shown", View.VISIBLE, other.getVisibility());
                    }
                }
            }
        }
    }

    /**
     * An icon that isn't in its tab's middle, the profile picture beside the arrow that opens the account list, or
     * Reels' icon beside its name, still sits in its slot's middle, and the open tab's capsule goes round it.
     */
    @Test
    public void anIconBesideALabelStillSitsInItsSlot() {
        for (boolean rtl : new boolean[]{false, true}) {
            try (IgBar host = new IgBar(rtl, 0, 0, REPORTERS)) {
                host.addLabel("clips_tab", true);
                host.addDropdown();
                host.apply();
                String where = rtl ? "right to left" : "left to right";
                View profile = host.tab("profile_tab");
                assertTrue(where + ": the picture is off its tab's middle",
                        Math.abs(host.iconMiddle(profile) - profile.getTranslationX() - (profile.getLeft() + profile.getRight()) / 2f) > 10f);
                assertIconsInSlots(where, host);
                for (String name : new String[]{"profile_tab", "clips_tab"}) {
                    host.select(name);
                    host.settle();
                    assertIconsInSlots(where + ", " + name + " open", host);
                    assertEquals(where + ": " + name + "'s capsule goes round its icon",
                            host.iconMiddle(host.tab(name)), host.capsule().centerX(), NEAR);
                }
            }
        }
    }

    /**
     * #997, "after a refresh": Instagram lays the bar out again, Reels' name showing beside its icon, its own
     * padding moving, or Messages going and coming back, and every icon is in its slot as that layout ends, before
     * the next frame, and still after it. A tab that layout moved off its slot is counted and logged.
     */
    @Test
    public void iconsStayInTheirSlotsWhenInstagramLaysTheBarOutAgain() {
        BaseSettings.DEBUG.save(true);
        for (boolean rtl : new boolean[]{false, true}) {
            try (IgBar host = new IgBar(rtl, 0, 0, REPORTERS)) {
                View label = host.addLabel("clips_tab", false);
                host.apply();
                String where = rtl ? "right to left" : "left to right";
                assertIconsInSlots(where + ", before", host);
                int counted = putBacks(host);

                ShadowLog.reset();
                label.setVisibility(View.VISIBLE);
                host.layoutOnly();
                assertIconsInSlots(where + ", Reels' name shown, as laid out", host);
                assertTrue(where + ": the put back was counted", counted >= 0 && putBacks(host) > counted);
                String report = String.join("\n", GlassTabBar.tabBarReport(host.activity));
                assertTrue(report, report.contains("\nput back in their slots: ") && report.contains(", last clips_tab "));
                assertTrue(where + ": the put back was logged", logged("Glass tab bar: put clips_tab back in its slot, it was "));
                host.settle();
                assertIconsInSlots(where + ", Reels' name shown, next frame", host);

                host.bar.setPadding(host.bar.getPaddingLeft() + host.dp(12), host.bar.getPaddingTop(),
                        host.bar.getPaddingRight(), host.bar.getPaddingBottom());
                host.layoutOnly();
                assertIconsInSlots(where + ", Instagram's padding moved, as laid out", host);
                host.settle();
                host.settle();
                assertIconsInSlots(where + ", Instagram's padding moved, next frames", host);

                View direct = host.tab("direct_tab");
                direct.setVisibility(View.GONE);
                host.layoutOnly();
                assertIconsInSlots(where + ", Messages gone, as laid out", host);
                direct.setVisibility(View.VISIBLE);
                host.layoutOnly();
                assertIconsInSlots(where + ", Messages back, as laid out", host);
                host.settle();
                assertIconsInSlots(where + ", Messages back, next frame", host);
            }
        }
    }

    /**
     * A bar that centers a row of tabs narrower than itself keeps it centered: the glass sets only the bar's
     * vertical gravity, where it used to put the row against the start. Without the liquid look, and with it and
     * Search kept in the pill, the tabs stay where Instagram put them.
     */
    @Test
    public void aRowInstagramCentersStaysCentered() {
        for (boolean rtl : new boolean[]{false, true}) {
            for (boolean liquid : new boolean[]{false, true}) {
                try (IgBar host = new IgBar(rtl, 0, 56, REPORTERS)) {
                    host.bar.setGravity(Gravity.CENTER);
                    Settings.GLASS_TAB_BAR_LIQUID.save(liquid);
                    Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.save(true);
                    host.apply();
                    String where = (rtl ? "right to left" : "left to right") + (liquid ? ", liquid" : ", plain");
                    assertEquals(where + ": Instagram's centering kept", Gravity.CENTER_HORIZONTAL,
                            host.bar.getGravity() & Gravity.HORIZONTAL_GRAVITY_MASK);
                    int first = Integer.MAX_VALUE;
                    int last = Integer.MIN_VALUE;
                    for (View tab : host.shownTabs(true)) {
                        first = Math.min(first, tab.getLeft());
                        last = Math.max(last, tab.getRight());
                        assertEquals(where + ": " + GlassTabBar.nameOf(tab) + " where Instagram put it", 0f, tab.getTranslationX(), 0f);
                        assertEquals(where + ": " + GlassTabBar.nameOf(tab) + "'s icon in its middle",
                                (tab.getLeft() + tab.getRight()) / 2f, host.iconMiddle(tab), NEAR);
                    }
                    float before = first - host.bar.getPaddingLeft();
                    float after = host.bar.getWidth() - host.bar.getPaddingRight() - last;
                    assertTrue(where + ": room on both sides", before > host.dp(10));
                    assertEquals(where + ": the row is centered", before, after, 1f);
                }
            }
        }
    }

    /** Side margin at its widest on the reporter's screen: no slot narrower than a tab, so no two tabs overlap. */
    @Test
    public void aWideSideMarginNeverRunsTheTabsIntoEachOther() {
        wideMargin();
    }

    /** The same on a 720 px screen at 2.0, where the slots would also come out narrower than 48 dp. */
    @Test
    @Config(sdk = 33, qualifiers = "en-rUS-w360dp-h800dp-xhdpi")
    public void aWideSideMarginOnASmallScreenKeepsEverySlotATouchWide() {
        wideMargin();
    }

    private static void wideMargin() {
        for (boolean rtl : new boolean[]{false, true}) {
            try (IgBar host = new IgBar(rtl, 0, 0, REPORTERS)) {
                // #1141: the slider goes to 500.
                Settings.GLASS_TAB_BAR_SIDE_MARGIN.save(500);
                assertEquals(500, (int) Settings.GLASS_TAB_BAR_SIDE_MARGIN.get());
                host.apply();
                String where = (rtl ? "right to left" : "left to right") + " at " + host.width + " px";
                assertIconsInSlots(where, host);
                RectF holder = host.holder();
                List<View> tabs = host.shownTabs(false);
                float slot = (holder.width() - 2 * host.dp(GlassTabBar.INNER_DP)) / tabs.size();
                assertTrue(where + ": slots 48 dp wide at least, " + slot + " px",
                        slot >= host.dp(GlassTabBar.MIN_SLOT_DP) - 0.5f);
                for (View tab : tabs) {
                    assertTrue(where + ": " + GlassTabBar.nameOf(tab) + ", " + tab.getWidth() + " px, fits its "
                            + slot + " px slot", tab.getWidth() <= slot + 1f);
                }
                List<View> shown = host.shownTabs(true);
                shown.sort((one, other) -> Float.compare(one.getLeft() + one.getTranslationX(), other.getLeft() + other.getTranslationX()));
                for (int k = 1; k < shown.size(); k++) {
                    View one = shown.get(k - 1);
                    View next = shown.get(k);
                    float overlap = one.getRight() + one.getTranslationX() - (next.getLeft() + next.getTranslationX());
                    assertTrue(where + ": " + GlassTabBar.nameOf(one) + " runs " + overlap + " px into "
                            + GlassTabBar.nameOf(next), overlap <= 1f);
                }
            }
        }
    }

    /**
     * Pill position (#1133): with Side margin at 300%, against the right side the liquid pill and Search's circle keep
     * the width they have in the middle and sit 5% of the screen from its right edge, and against the left side from
     * its left edge. Every icon stays in its slot, Search's in its circle, either way round.
     */
    @Test
    public void pillPositionMovesThePillOverAtTheSameWidth() {
        for (boolean rtl : new boolean[]{false, true}) {
            float middleWidth = -1f;
            for (GlassPillSide side : GlassPillSide.values()) {
                try (IgBar host = new IgBar(rtl, 0, 0, REPORTERS)) {
                    Settings.GLASS_TAB_BAR_SIDE_MARGIN.save(300);
                    Settings.GLASS_TAB_BAR_PILL_SIDE.save(side);
                    host.apply();
                    String where = side + ", " + (rtl ? "right to left" : "left to right");
                    assertIconsInSlots(where, host);
                    RectF pill = host.holder();
                    pill.union(host.circle());
                    float edge = Math.max(host.dp(GlassTabBar.MIN_SIDE_DP), Math.round(host.width * GlassTabBar.SIDE_SHARE));
                    if (side == GlassPillSide.MIDDLE) {
                        middleWidth = pill.width();
                        assertEquals(where + ": in the middle", pill.left, host.width - pill.right, 1f);
                        assertTrue(where + ": Side margin narrows it", pill.left > 2 * edge);
                    } else {
                        assertEquals(where + ": as wide as in the middle", middleWidth, pill.width(), 1f);
                        if (side == GlassPillSide.RIGHT) assertEquals(where + ": against the right edge", host.width - edge, pill.right, 1f);
                        else assertEquals(where + ": against the left edge", edge, pill.left, 1f);
                    }
                }
            }
        }
    }

    /** Pill position's sides worked by hand (#1133): the pill moves over by what the near side gives up, and no more. */
    @Test
    public void pillSidesKeepTheRoomAndMoveIt() {
        // 1080 px at 2.625: 5% is 54 px, more than 16 dp (42 px).
        assertArrayEquals(new int[]{162, 162}, GlassTabBar.pillSides(1080, 2.625f, 162, GlassPillSide.MIDDLE));
        assertArrayEquals(new int[]{162, 162}, GlassTabBar.pillSides(1080, 2.625f, 162, null));
        assertArrayEquals(new int[]{270, 54}, GlassTabBar.pillSides(1080, 2.625f, 162, GlassPillSide.RIGHT));
        assertArrayEquals(new int[]{54, 270}, GlassTabBar.pillSides(1080, 2.625f, 162, GlassPillSide.LEFT));
        // At Side margin's own 100% the near side already has its 5%: nothing to move.
        assertArrayEquals(new int[]{54, 54}, GlassTabBar.pillSides(1080, 2.625f, 54, GlassPillSide.RIGHT));
        // Less room than 5%, down to the edge at 0: the near side never gets more than its share.
        assertArrayEquals(new int[]{20, 20}, GlassTabBar.pillSides(1080, 2.625f, 20, GlassPillSide.LEFT));
        assertArrayEquals(new int[]{0, 0}, GlassTabBar.pillSides(1080, 2.625f, 0, GlassPillSide.RIGHT));
        // A small screen keeps 16 dp: 32 px at 2.0 on 600 px, where 5% would be 30.
        assertArrayEquals(new int[]{168, 32}, GlassTabBar.pillSides(600, 2f, 100, GlassPillSide.RIGHT));
        assertEquals(GlassPillSide.MIDDLE, Settings.GLASS_TAB_BAR_PILL_SIDE.defaultValue);
        assertFalse(Settings.GLASS_TAB_BAR_PILL_SIDE.rebootApp);
    }

    /** Side margin held down so the tabs fit (#997), each number worked by hand from the slots and tabs it gives. */
    @Test
    public void sideMarginIsHeldDownSoTheTabsFit() {
        // 1080 px, Search in a 135 px circle 17 px off the pill, 20 px inside it, slots 135 px at least. At 140 a
        // side a slot is as wide as a tab: (1080 - 2 * 140 - 40) / 5 = 152 = (1080 - 2 * 140 - 152 - 40) / 4.
        assertEquals(140, GlassTabBar.roomyOuterPx(1080, 162, 5, 135f, 17f, 20f, 0f, 135f));
        assertEquals(54, GlassTabBar.roomyOuterPx(1080, 54, 5, 135f, 17f, 20f, 0f, 135f));
        // Instagram's own 56 px a side narrows its tabs to 120.8 px, and the slots at 162 are 141 px.
        assertEquals(162, GlassTabBar.roomyOuterPx(1080, 162, 5, 135f, 17f, 20f, 56f, 135f));
        // Search kept in the pill on a 720 px screen at 2.0: five 96 px (48 dp) slots leave 106 a side.
        assertEquals(106, GlassTabBar.roomyOuterPx(720, 108, 5, 0f, 0f, 14f, 0f, 96f));
        // No room for any margin, and no tabs to make room for.
        assertEquals(0, GlassTabBar.roomyOuterPx(300, 100, 5, 135f, 17f, 20f, 0f, 135f));
        assertEquals(162, GlassTabBar.roomyOuterPx(1080, 162, 0, 135f, 17f, 20f, 0f, 135f));
    }

    /**
     * The [TAB BAR] report reads the live bar, hidden too, as the settings page hides it: the bar, the glass's
     * pill and Search's circle, what the tabs were last arranged from, and each child with its place, width,
     * move, alpha and icon, a view that isn't a tab marked as other. It's one of the report's sections.
     */
    @Test
    public void theTabBarReportReadsTheLiveBar() {
        try (IgBar host = new IgBar(true, 0, 0, REPORTERS)) {
            host.addOther("tab_selection", REPORTERS.length, 8);
            host.apply();
            List<String> lines = GlassTabBar.tabBarReport(host.activity);
            String text = String.join("\n", lines);
            assertFalse("no [TAB BAR] lines", lines.isEmpty());
            assertTrue(text, lines.get(0).startsWith("bar: tab_bar LinearLayout 1080x"));
            assertTrue(text, lines.get(0).contains(", shown, right to left, padding "));
            assertTrue(text, text.contains("\nglass: liquid on, Search apart yes, compact 0, side margin "));
            assertTrue(text, text.contains("\npill: ") && text.contains(", Search's circle "));
            assertTrue(text, text.contains("\nlast arranged: ") && text.contains(", 4 tabs from "));
            assertTrue(text, text.contains(", Search apart, bar padding "));
            assertTrue(text, text.contains("\nput back in their slots: "));
            View feed = host.tab("feed_tab");
            assertTrue(text, text.contains("\ntab 0 feed_tab: left " + feed.getLeft() + ", right " + feed.getRight()
                    + ", width " + feed.getWidth() + ", moved " + ScreenReport.number(feed.getTranslationX())
                    + ", alpha 1, shown, selected, children 1 (tab_icon " + host.dp(24) + " at "));
            assertTrue(text, text.contains(", icon tab_icon " + host.dp(24) + " wide, its middle at "));
            assertTrue(text, text.contains("\ntab 4 profile_tab: ") && text.contains(", icon tab_avatar " + host.dp(30) + " wide"));
            assertTrue(text, text.contains("\nother 5 tab_selection: left "));

            host.bar.setVisibility(View.GONE);
            lines = GlassTabBar.tabBarReport(host.activity);
            text = String.join("\n", lines);
            assertTrue(text, lines.get(0).contains(", gone, right to left"));
            assertTrue(text, text.contains("\ntab 3 search_tab: left "));

            PatchFamily.registerDiagnostics();
            assertEquals("TAB BAR", GlassTabBar.TAB_BAR_SECTION.title());
            String export = LogBufferManager.buildExportText();
            assertTrue(export, export.contains("\n[TAB BAR]\nbar: tab_bar LinearLayout"));
        }
    }

    /** Fails unless each icon shows in its slot's middle and Search's in its circle, to within {@link #NEAR}. */
    private static void assertIconsInSlots(String where, IgBar host) {
        RectF holder = host.holder();
        RectF circle = host.circle();
        assertFalse(where + ": Search has its circle", circle.isEmpty());
        assertTrue(where + ": the circle at the pill's end", host.rtl ? circle.right < holder.left : circle.left > holder.right);
        float inner = host.dp(GlassTabBar.INNER_DP);
        float from = holder.left + inner;
        float to = holder.right - inner;
        List<View> tabs = host.shownTabs(false);
        for (int k = 0; k < tabs.size(); k++) {
            View tab = tabs.get(k);
            float slot = from + (to - from) * (k + 0.5f) / tabs.size();
            assertEquals(where + ": " + GlassTabBar.nameOf(tab) + "'s icon in slot " + k, slot, host.iconMiddle(tab), NEAR);
        }
        assertEquals(where + ": Search's icon in its circle", circle.centerX(), host.iconMiddle(host.tab("search_tab")), NEAR);
    }

    private static boolean logged(String text) {
        for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.contains(text)) return true;
        }
        return false;
    }

    /** How many times the [TAB BAR] report says a tab was put back in its slot, or -1 when it doesn't say. */
    private static int putBacks(IgBar host) {
        String prefix = "put back in their slots: ";
        for (String line : GlassTabBar.tabBarReport(host.activity)) {
            if (!line.startsWith(prefix)) continue;
            String rest = line.substring(prefix.length());
            int end = rest.indexOf(',');
            return Integer.parseInt(end < 0 ? rest : rest.substring(0, end));
        }
        return -1;
    }

    /** A tab bar built the way Instagram 457 builds its own (#997), in a window as wide as the screen. */
    private static final class IgBar implements AutoCloseable {
        private static final int FIRST_ID = 0x7f0b0150;
        final ActivityController<Activity> controller;
        final Activity activity;
        final FrameLayout root;
        final LinearLayout bar;
        final float density;
        final int width;
        final boolean rtl;
        private final Map<String, Integer> ids = new LinkedHashMap<>();
        private final Map<String, View> tabs = new HashMap<>();
        private final Map<View, View> icons = new HashMap<>();
        private final GlassTabBar.Watcher watcher = new GlassTabBar.Watcher();

        /**
         * The tabs [names], in that order, with the reporter's switches. [paddingDp] is Instagram's own padding
         * each side; [tabDp] 0 spreads the tabs across the bar by weight, as Instagram does, more gives each that width.
         */
        IgBar(boolean rtl, int paddingDp, int tabDp, String... names) {
            GlassTabBar.animationsOnForTests = false;
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
            reportersSwitches();
            this.rtl = rtl;
            controller = Robolectric.buildActivity(Activity.class).setup();
            activity = controller.get();
            activity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
            density = activity.getResources().getDisplayMetrics().density;
            width = activity.getResources().getDisplayMetrics().widthPixels;
            root = new FrameLayout(activity);
            root.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
            root.setBackgroundColor(0xff0c1014);
            bar = new LinearLayout(activity);
            bar.setId(id(GlassTabBar.TAB_BAR));
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setBackgroundColor(Color.BLACK);
            bar.setPadding(dp(paddingDp), 0, dp(paddingDp), 0);
            for (String name : names) addTab(name, tabDp);
            select("feed_tab");
            root.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52), Gravity.BOTTOM));
            activity.setContentView(root);
            activity.getApplication().registerActivityLifecycleCallbacks(watcher);
            layout();
        }

        int dp(int value) {
            return Math.round(value * density);
        }

        /** The id named [name], one of this host's own, as Instagram's ids are looked up by name. */
        int id(String name) {
            Integer known = ids.get(name);
            if (known != null) return known;
            int made = FIRST_ID + ids.size();
            ids.put(name, made);
            GlassTabBar.idForTests(name, made);
            return made;
        }

        /** A tab button: its icon in its middle, or for Profile the picture in a wrapper with its badge. */
        private void addTab(String name, int tabDp) {
            FrameLayout tab = new FrameLayout(activity);
            tab.setId(id(name));
            tab.setContentDescription(name);
            View icon;
            if (name.equals("profile_tab")) {
                FrameLayout container = new FrameLayout(activity);
                ImageView avatar = new ImageView(activity);
                avatar.setId(id("tab_avatar"));
                avatar.setImageDrawable(new ColorDrawable(0xff8a8a8a));
                container.addView(avatar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
                View badge = new View(activity);
                badge.setId(id("led_badge"));
                container.addView(badge, new FrameLayout.LayoutParams(dp(10), dp(10), Gravity.BOTTOM | Gravity.END));
                FrameLayout wrapper = new FrameLayout(activity);
                wrapper.addView(container, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
                tab.addView(wrapper, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
                icon = avatar;
            } else {
                ImageView image = new ImageView(activity);
                image.setId(id(GlassTabBar.TAB_ICON));
                image.setImageDrawable(new ColorDrawable(Color.WHITE));
                tab.addView(image, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
                icon = image;
            }
            tabs.put(name, tab);
            icons.put(tab, icon);
            bar.addView(tab, tabDp > 0 ? new LinearLayout.LayoutParams(dp(tabDp), ViewGroup.LayoutParams.MATCH_PARENT)
                    : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }

        /** Puts the tab's name beside its icon, the pair centered in the tab, [shown] or gone for now. */
        View addLabel(String name, boolean shown) {
            FrameLayout tab = (FrameLayout) tab(name);
            View icon = icons.get(tab);
            tab.removeView(icon);
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));
            View label = new View(activity);
            label.setId(id("tab_button_name_text"));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(36), dp(14));
            params.setMarginStart(dp(4));
            row.addView(label, params);
            label.setVisibility(shown ? View.VISIBLE : View.GONE);
            tab.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            layout();
            return label;
        }

        /** Puts the arrow that opens the account list beside the profile picture, the pair centered in the tab. */
        void addDropdown() {
            FrameLayout wrapper = (FrameLayout) ((ViewGroup) tab("profile_tab")).getChildAt(0);
            View container = wrapper.getChildAt(0);
            wrapper.removeView(container);
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(container, new LinearLayout.LayoutParams(dp(30), dp(30)));
            ImageView arrow = new ImageView(activity);
            arrow.setId(id("profile_tab_icon_dropdown"));
            arrow.setImageDrawable(new ColorDrawable(Color.WHITE));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(12), dp(12));
            params.setMarginStart(dp(2));
            row.addView(arrow, params);
            wrapper.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            layout();
        }

        /** Puts a view that isn't a tab button in the bar at [index], [widthDp] wide, named [name] or without an id. */
        View addOther(String name, int index, int widthDp) {
            View other = new View(activity);
            if (name != null) other.setId(id(name));
            bar.addView(other, index, new LinearLayout.LayoutParams(dp(widthDp), ViewGroup.LayoutParams.MATCH_PARENT));
            layout();
            return other;
        }

        View tab(String name) {
            View tab = tabs.get(name);
            assertNotNull(name, tab);
            return tab;
        }

        /** Marks [name] selected, as Instagram marks the tab you're on. */
        void select(String name) {
            View tab = tabs.get(name);
            for (int i = 0; i < bar.getChildCount(); i++) bar.getChildAt(i).setSelected(bar.getChildAt(i) == tab);
        }

        /** The tab buttons showing, Search with them or not, left to right on the screen as Instagram lays them out. */
        List<View> shownTabs(boolean search) {
            List<View> shown = new ArrayList<>();
            View searchTab = tabs.get("search_tab");
            for (int i = 0; i < bar.getChildCount(); i++) {
                View child = bar.getChildAt(i);
                if (!icons.containsKey(child) || child.getVisibility() != View.VISIBLE) continue;
                if (!search && child == searchTab) continue;
                shown.add(child);
            }
            if (rtl) Collections.reverse(shown);
            return shown;
        }

        /** Where [tab]'s icon's middle shows across the bar: its laid-out place and every move up to the bar. */
        float iconMiddle(View tab) {
            View icon = icons.get(tab);
            float x = icon.getWidth() / 2f;
            for (View at = icon; at != bar; at = (View) at.getParent()) {
                x += at.getLeft() + at.getTranslationX() - ((View) at.getParent()).getScrollX();
            }
            return x;
        }

        Object glass() {
            Map<View, ?> applied = ReflectionHelpers.getStaticField(GlassTabBar.class, "applied");
            Object held = applied.get(bar);
            Object glass = held == null ? null : ((WeakReference<?>) held).get();
            assertNotNull("the bar wasn't restyled", glass);
            return glass;
        }

        RectF holder() {
            return new RectF(ReflectionHelpers.<RectF>getField(glass(), "holder"));
        }

        RectF circle() {
            return new RectF(ReflectionHelpers.<RectF>getField(glass(), "circle"));
        }

        /** The open tab's capsule, as the pill draws it now. */
        RectF capsule() {
            Bitmap bitmap = Bitmap.createBitmap(bar.getWidth(), bar.getHeight(), Bitmap.Config.ARGB_8888);
            try {
                bar.getBackground().setBounds(0, 0, bar.getWidth(), bar.getHeight());
                bar.getBackground().draw(new Canvas(bitmap));
            } finally {
                bitmap.recycle();
            }
            return new RectF(ReflectionHelpers.<RectF>getField(bar.getBackground(), "capsule"));
        }

        /** Puts the glass on the bar and lets it settle over a few frames. */
        void apply() {
            GlassTabBar.apply(activity);
            for (int i = 0; i < 4; i++) settle();
        }

        /** One frame as a phone draws it: the window's pass and the test's layout, then the pre-draw. */
        void settle() {
            bar.getViewTreeObserver().dispatchOnPreDraw();
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            layout();
            bar.getViewTreeObserver().dispatchOnPreDraw();
        }

        void layout() {
            ShadowLooper.idleMainLooper();
            layoutOnly();
        }

        /** A layout of the window's views and nothing else: no frame, so no pre-draw. */
        void layoutOnly() {
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(dp(104), View.MeasureSpec.EXACTLY));
            root.layout(0, 0, width, dp(104));
        }

        @Override public void close() {
            controller.close();
            activity.getApplication().unregisterActivityLifecycleCallbacks(watcher);
            for (String name : ids.keySet()) GlassTabBar.idForTests(name, null);
        }
    }
}
