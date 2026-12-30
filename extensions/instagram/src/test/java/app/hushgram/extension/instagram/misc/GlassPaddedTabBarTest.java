/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.time.Duration;
import java.util.ArrayList;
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

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Instagram's newer tab bar, 64 dp tall, pads itself for the navigation bar and sets its 48 dp tabs at its
 * own bottom (#997, #1015, #1019), and the icons on it under the glass (#987). The glass pill wraps the tabs, as
 * on the older bar, and leaves the empty room above them out. The numbers are the reporters' own: a 1080x2340
 * screen at 450 dpi, where that bar is 181 px with padding 135 under it over three-button navigation and 68 + 11
 * over gesture navigation, and tuxmanxd's 1080x2400 at 420 dpi with a 63 px gesture bar.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 33, qualifiers = "en-rUS-w384dp-h832dp-450dpi")
public class GlassPaddedTabBarTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final String[] TABS = {"feed_tab", "clips_tab", "direct_tab", "search_tab", "profile_tab"};
    /** Instagram's newer bar at 450 dpi, 64 dp, and its older one, 48 dp. */
    private static final int NEW_BAR = 181;
    private static final int OLD_BAR = 135;
    /** Instagram's taller newer bar at 450 dpi, 79 dp, as #1256 reported it. */
    private static final int TALL_BAR = 222;
    /** The reporters' navigation bars at 450 dpi, and what Instagram's newer bar adds under its tabs over gestures. */
    private static final int THREE_BUTTON = 135;
    private static final int GESTURE = 68;
    private static final int GESTURE_EXTRA = 11;
    /** The 1 dp gap above and under the pill at 450 dpi. */
    private static final float GAP = 3f;
    /** Instagram's tabs at 450 dpi, 48 dp: the height of a Standard pill on either bar. */
    private static final float TAB = 135f;
    /** How far a middle may sit from the pill's: a pixel and a half of rounding. */
    private static final float NEAR = 1.5f;

    @After public void reset() {
        GlassTabBar.animationsOnForTests = null;
        Settings.GLASS_TAB_BAR.resetToDefault();
        Settings.GLASS_TAB_BAR_BLUR.resetToDefault();
        Settings.GLASS_TAB_BAR_FLOAT.resetToDefault();
        Settings.GLASS_TAB_BAR_REELS_BEHIND.resetToDefault();
        Settings.GLASS_TAB_BAR_HEIGHT.resetToDefault();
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
        Settings.GLASS_TAB_BAR_TINT_CUSTOM.resetToDefault();
        Settings.TAB_ICON_SIZE.resetToDefault();
        Settings.FULL_SIZE_REELS_ICON.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        TabIcons.resetForTests();
        GlassTabBar.resetForTests();
    }

    /** The glass with blur, [floating] or docked, with the liquid look or not, and nothing else. */
    private static void glass(boolean floating, boolean liquid) {
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_BLUR.save(true);
        Settings.GLASS_TAB_BAR_FLOAT.save(floating);
        Settings.GLASS_TAB_BAR_HAPTICS.save(false);
        Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.save(false);
        Settings.GLASS_TAB_BAR_SLIDE.save(false);
        Settings.GLASS_TAB_BAR_LIQUID.save(liquid);
        Settings.GLASS_TAB_BAR_KEEP_SIZE.save(true);
        Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.save(false);
        Settings.GLASS_TAB_BAR_HOLD_LENS.save(false);
        Settings.GLASS_TAB_BAR_SHRINK_ON_SCROLL.save(false);
        Settings.GLASS_TAB_BAR_MATERIAL.save(false);
        Settings.GLASS_TAB_BAR_REFRACT.save(false);
        Settings.GLASS_TAB_BAR_REELS_BEHIND.save(false);
        Settings.GLASS_TAB_BAR_TAP_SOUND.save(false);
    }

    /**
     * tuxmanxd's switches from #987: the glass with blur, floating, hide on scroll, the slide, haptics and the liquid
     * look; Keep size, Search in the pill, the lens, Material, refraction, shrink on scroll and Reels behind off.
     */
    private static void tuxmanxdsSwitches() {
        glass(true, true);
        Settings.GLASS_TAB_BAR_HAPTICS.save(true);
        Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.save(true);
        Settings.GLASS_TAB_BAR_SLIDE.save(true);
        Settings.GLASS_TAB_BAR_KEEP_SIZE.save(false);
    }

    /**
     * #997: on Instagram's newer bar each icon, and the capsule round the open tab, sits in the pill's middle over
     * three-button and gesture navigation, with the liquid look and without. Instagram sets its tabs at the bottom
     * of its bar again after the glass centered them, and pads them up from the navigation bar by its own amount.
     */
    @Test
    public void iconsSitInThePillsMiddleOnInstagramsPaddedBar() {
        for (boolean liquid : new boolean[]{false, true}) {
            for (int[] nav : new int[][]{{THREE_BUTTON, 0}, {GESTURE, GESTURE_EXTRA}}) {
                glass(true, liquid);
                String where = (liquid ? "liquid" : "plain") + ", navigation bar " + nav[0] + " + " + nav[1];
                try (Bar host = new Bar(1080, NEW_BAR, true, nav[0], nav[1], 24, TABS)) {
                    host.apply();
                    assertEquals(where + ": Instagram's bar and the room under the pill", NEW_BAR + nav[0],
                            host.bar.getHeight());
                    RectF pill = host.pill();
                    assertEquals(where + ": the pill as tall as the tabs, not the whole bar", TAB, pill.height(), 1f);
                    assertEquals(where + ": pill bottom", NEW_BAR - nav[1] - GAP, pill.bottom, 0.5f);
                    assertTabsInTheMiddle(where, host, pill);
                    assertIconsFit(where, host);
                }
                GlassTabBar.resetForTests();
            }
        }
    }

    /**
     * #1024: the [TAB BAR] report says which of Instagram's bars the glass took the bar for, and what Instagram was last
     * told for the navigation bar, so a report from a phone shows when a bar is laid out as the other one.
     */
    @Test
    public void theReportNamesTheBarAndTheNavigationBarsAnswer() {
        for (boolean padded : new boolean[]{true, false}) {
            glass(true, false);
            try (Bar host = new Bar(1080, padded ? NEW_BAR : OLD_BAR, padded, THREE_BUTTON, 0, 24, TABS)) {
                host.apply();
                String text = String.join("\n", GlassTabBar.tabBarReport(host.activity));
                assertTrue(text, text.contains(", Instagram's " + (padded ? "newer" : "older") + " bar "));
                assertTrue(text, text.contains("\nnavigation bar: answered 0 for " + THREE_BUTTON + " px, given 0 px, sheets keep "
                        + THREE_BUTTON + " px, keyboard down"));
            }
            GlassTabBar.resetForTests();
        }
    }

    /** Instagram 460's own enum for the bar's style, as MainTabUtil.applyTabBarStyle tags the bar with it. */
    private enum BarStyle { FLOATING, FIXED }

    /**
     * #1024: the [TAB BAR] report names the bar Instagram's tag says and the one the layout was guessed as, with the glass
     * on and with it off (a report with the glass off printed no kind at all), and a tag that disagrees goes in the log
     * once. Instagram's older bar, unpadded, guesses older, here tagged FLOATING.
     */
    @Test
    public void theReportNamesTheTagsKindAndTheGuessWithTheGlassOnAndOff() {
        int styleId = 0x7f0b03f0;
        String said = "Tab bar: guessed older but Instagram's tag says newer (FLOATING)";
        try {
            for (boolean on : new boolean[]{true, false}) {
                if (on) glass(true, false);
                else Settings.GLASS_TAB_BAR.save(false);
                try (Bar host = new Bar(1080, OLD_BAR, false, THREE_BUTTON, 0, 24, TABS)) {
                    GlassTabBar.idForTests(TabBarGeometry.STYLE_TAG, styleId);
                    TabBarGeometry.resetInsetsForTests();
                    host.bar.setTag(styleId, BarStyle.FLOATING);
                    ShadowLog.reset();
                    host.apply();
                    List<String> lines = GlassTabBar.tabBarReport(host.activity);
                    String text = String.join("\n", lines);
                    assertEquals(text, "kind: Instagram's tag says newer (FLOATING), guessed older", lines.get(1));
                    assertEquals(text, on, !lines.get(2).equals("glass: not on this bar"));
                    GlassTabBar.tabBarReport(host.activity);
                    assertEquals((on ? "glass on: " : "glass off: ") + text, 1, logged(said));

                    host.bar.setTag(styleId, BarStyle.FIXED);
                    lines = GlassTabBar.tabBarReport(host.activity);
                    assertEquals("kind: Instagram's tag says older (FIXED), guessed older", lines.get(1));
                    host.bar.setTag(styleId, null);
                    lines = GlassTabBar.tabBarReport(host.activity);
                    assertEquals("kind: Instagram's tag not on the bar, guessed older", lines.get(1));
                }
                GlassTabBar.resetForTests();
            }
        } finally {
            GlassTabBar.idForTests(TabBarGeometry.STYLE_TAG, null);
            TabBarGeometry.resetInsetsForTests();
        }
    }

    private static int logged(String text) {
        int count = 0;
        for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.contains(text)) count++;
        }
        return count;
    }

    /** #997: Instagram's older bar, 48 dp under a floating pill, keeps its tabs where they were. */
    @Test
    public void theOldBarKeepsItsTabsWhereTheyWere() {
        glass(true, false);
        try (Bar host = new Bar(1080, OLD_BAR, false, THREE_BUTTON, 0, 24, TABS)) {
            host.apply();
            assertEquals("the bar and the room under the pill", OLD_BAR + THREE_BUTTON, host.bar.getHeight());
            RectF pill = host.pill();
            assertEquals("pill top", GAP, pill.top, 0.5f);
            assertEquals("pill bottom", OLD_BAR - GAP, pill.bottom, 0.5f);
            for (View tab : host.tabs()) {
                assertEquals(tab.getContentDescription() + " top", 0, tab.getTop());
                assertEquals(tab.getContentDescription() + " bottom", OLD_BAR, tab.getBottom());
            }
            assertIconsFit("older bar", host);
        }
    }

    /**
     * #997, #1015: a docked pill over Instagram's newer bar, which runs on under the navigation bar and grows by
     * it once the window's insets come, after the glass went on. The bar keeps Instagram's height, the pill wraps the
     * tabs above the navigation bar, and the tabs sit in its middle.
     */
    @Test
    public void aDockedPillOnInstagramsPaddedBarStaysAboveTheNavigationBar() {
        for (int[] nav : new int[][]{{THREE_BUTTON, 0}, {GESTURE, GESTURE_EXTRA}}) {
            glass(false, false);
            String where = "docked, navigation bar " + nav[0] + " + " + nav[1];
            try (Bar host = new Bar(1080, NEW_BAR, true, nav[0], nav[1], 24, TABS)) {
                host.apply();
                assertEquals(where + ": Instagram's own height", NEW_BAR + nav[0], host.bar.getHeight());
                RectF pill = host.pill();
                assertEquals(where + ": the pill as tall as the tabs", TAB, pill.height(), 1f);
                assertEquals(where + ": pill bottom, above the navigation bar", NEW_BAR - nav[1] - GAP, pill.bottom, 0.5f);
                assertTabsInTheMiddle(where, host, pill);
                assertIconsFit(where, host);
            }
            GlassTabBar.resetForTests();
        }
    }

    /**
     * #1019: under a floating pill a Reels viewer stops at the pill's top on Instagram's newer bar as on its older one,
     * over both kinds of navigation. On the newer bar it stopped at the top of the room Instagram keeps above its
     * tabs, a band of black over the pill.
     */
    @Test
    public void aReelStopsAtThePillsTopOnEitherBar() {
        for (boolean padded : new boolean[]{true, false}) {
            for (int[] nav : new int[][]{{THREE_BUTTON, 0}, {GESTURE, GESTURE_EXTRA}}) {
                glass(true, false);
                String where = (padded ? "newer" : "older") + " bar, navigation bar " + nav[0] + " + " + nav[1];
                try (Bar host = new Bar(1080, padded ? NEW_BAR : OLD_BAR, padded, nav[0], padded ? nav[1] : 0, 24, TABS)) {
                    View viewer = host.reelsViewer();
                    host.apply();
                    RectF pill = host.pill();
                    int margin = ((ViewGroup.MarginLayoutParams) viewer.getLayoutParams()).bottomMargin;
                    assertEquals(where + ": the reel stops a gap above the pill " + pill.toShortString() + " in a bar "
                            + host.bar.getHeight() + " tall", host.bar.getHeight() - (pill.top - GAP), margin, 1f);
                }
                GlassTabBar.resetForTests();
            }
        }
    }

    /**
     * #997: every Tab bar height, Slim to Extra tall, on Instagram's newer bar over both kinds of navigation,
     * with five tabs and with Tab order and Hide the Reels tab's four: the bar is that height plus the room under
     * the pill, and every icon sits in the pill's middle and inside the capsule.
     */
    @Test
    public void everyHeightCentersTheIconsOnInstagramsPaddedBar() {
        String[][] lists = {TABS, {"profile_tab", "search_tab", "direct_tab", "feed_tab"}};
        for (GlassHeight height : GlassHeight.values()) {
            for (int[] nav : new int[][]{{THREE_BUTTON, 0}, {GESTURE, GESTURE_EXTRA}}) {
                for (String[] names : lists) {
                    glass(true, false);
                    Settings.GLASS_TAB_BAR_HEIGHT.save(height);
                    String where = height + ", navigation bar " + nav[0] + " + " + nav[1] + ", " + names.length + " tabs";
                    try (Bar host = new Bar(1080, NEW_BAR, true, nav[0], nav[1], 24, names)) {
                        host.apply();
                        assertEquals(where + ": the bar's height", NEW_BAR + extraPx(height, host.density)
                                + nav[0], host.bar.getHeight());
                        RectF pill = host.pill();
                        assertTabsInTheMiddle(where, host, pill);
                        assertIconsFit(where, host);
                    }
                    GlassTabBar.resetForTests();
                }
            }
        }
    }

    /**
     * #1062: an Extra tall or Tall pill on Instagram's newer bar keeps its height after Instagram's bar is given the
     * navigation bar's real height and counts it in its own, as on the way back from Reels, floating or docked.
     * The cap on a tall bar took the extra away once the navigation bar was counted in.
     */
    @Test
    public void aTallPillKeepsItsHeightWhenInstagramsBarCountsTheNavigationBar() {
        for (GlassHeight height : new GlassHeight[]{GlassHeight.TALL, GlassHeight.EXTRA_TALL}) {
            for (boolean floating : new boolean[]{true, false}) {
                glass(floating, false);
                Settings.GLASS_TAB_BAR_HEIGHT.save(height);
                String where = height + (floating ? ", floating" : ", docked");
                try (Bar host = new Bar(1080, NEW_BAR, true, GESTURE, GESTURE_EXTRA, 24, TABS)) {
                    host.apply();
                    float tall = TAB + extraPx(height, host.density);
                    assertEquals(where + ": the pill on Home", tall, host.pill().height(), 1f);
                    // Reels and back: Instagram's bar is answered the real height and keeps it.
                    host.controller.pause();
                    host.instagram(GlassTabBar.navBarHeight(host.nav));
                    host.controller.resume();
                    for (int i = 0; i < 4; i++) host.settle();
                    assertEquals(where + ": the pill back on Home", tall, host.pill().height(), 1f);
                    assertTrue(where + ": above the navigation bar", host.pill().bottom <= host.bar.getHeight() - GESTURE);
                }
                GlassTabBar.resetForTests();
            }
        }
    }

    /**
     * #1062 again: back on Home a floating pill has Instagram answered 0 for the navigation bar, while
     * Instagram's newer bar keeps the height it took with the real one, and takes it again. Read from the 0, the
     * bar counted no navigation bar, so the cap took a Tall or Extra tall pill's extra away and only the standard
     * height ever showed.
     */
    @Test
    public void aTallPillTakesItsHeightWhenInstagramsBarCountsTheNavigationBarItWasntGiven() {
        for (GlassHeight height : new GlassHeight[]{GlassHeight.TALL, GlassHeight.EXTRA_TALL}) {
            glass(true, false);
            Settings.GLASS_TAB_BAR_HEIGHT.save(height);
            try (Bar host = new Bar(1080, NEW_BAR, true, GESTURE, GESTURE_EXTRA, 24, TABS)) {
                host.apply();
                float tall = TAB + extraPx(height, host.density);
                host.controller.pause();
                host.instagram(GlassTabBar.navBarHeight(host.nav));
                host.controller.resume();
                assertEquals(height + ": Home's answer", 0, GlassTabBar.navBarHeight(host.nav));
                for (int i = 0; i < 4; i++) host.settle();
                assertEquals(height + ": the pill under a 0 answer", tall, host.pill().height(), 1f);
                // Instagram lays its bar out again at the height it had.
                host.instagram(host.nav);
                for (int i = 0; i < 4; i++) host.settle();
                assertEquals(height + ": the pill once Instagram lays its bar out again", tall, host.pill().height(), 1f);
                assertTrue(height + ": above the navigation bar", host.pill().bottom <= host.bar.getHeight() - GESTURE);
            }
            GlassTabBar.resetForTests();
        }
    }

    /**
     * #1256: a newer bar of 79 dp round its 48 dp tabs is past the 72 dp cap on a tall bar by itself, so a Tall
     * or Extra tall pill came out Standard. The cap holds the tabs' part now, so each height adds its extra.
     */
    @Test
    public void aTallPillGrowsOnInstagramsTallerBar() {
        for (GlassHeight height : new GlassHeight[]{GlassHeight.STANDARD, GlassHeight.TALL, GlassHeight.EXTRA_TALL}) {
            glass(true, false);
            Settings.GLASS_TAB_BAR_HEIGHT.save(height);
            try (Bar host = new Bar(1080, TALL_BAR, true, GESTURE, GESTURE_EXTRA, 24, TABS)) {
                host.apply();
                assertEquals(height + ": the pill", TAB + extraPx(height, host.density), host.pill().height(), 1f);
                assertEquals(height + ": the bar", TALL_BAR + extraPx(height, host.density) + GESTURE, host.bar.getHeight());
            }
            GlassTabBar.resetForTests();
        }
    }

    /** What a height adds to the tabs' part of the bar, where the cap on a tall bar doesn't reach it. */
    private static int extraPx(GlassHeight height, float density) {
        return GlassTabBar.barHeightPx(height, Math.round(TAB), density) - Math.round(TAB);
    }

    /**
     * #997 (HaythamJamil, Material You): every tint, Material You's wallpaper colours and a custom one included,
     * and the Material look, leave the pill and the tabs exactly where Instagram's own tint has them on the newer bar.
     */
    @Test
    public void everyTintLeavesThePillAndTheTabsWhereTheyAre() {
        Map<String, String> reference = null;
        List<String> looks = new ArrayList<>();
        for (GlassTint tint : GlassTint.values()) looks.add(tint.name());
        looks.add("MATERIAL");
        for (String look : looks) {
            glass(true, false);
            boolean material = look.equals("MATERIAL");
            Settings.GLASS_TAB_BAR_MATERIAL.save(material);
            Settings.GLASS_TAB_BAR_TINT.save(material ? GlassTint.INSTAGRAM : GlassTint.valueOf(look));
            Settings.GLASS_TAB_BAR_TINT_CUSTOM.save("#3366FF");
            try (Bar host = new Bar(1080, NEW_BAR, true, THREE_BUTTON, 0, 24, TABS)) {
                host.apply();
                Map<String, String> bounds = new LinkedHashMap<>();
                bounds.put("bar", host.bar.getWidth() + "x" + host.bar.getHeight());
                bounds.put("pill", host.pill().toShortString());
                for (View tab : host.tabs()) {
                    bounds.put(String.valueOf(tab.getContentDescription()), tab.getLeft() + "+" + tab.getTranslationX()
                            + "," + tab.getTop() + "," + tab.getRight() + "," + tab.getBottom());
                }
                if (reference == null) reference = bounds;
                else assertEquals(look + ": the same bounds as Instagram's tint", reference, bounds);
                assertTabsInTheMiddle(look, host, host.pill());
                assertIconsFit(look, host);
            }
            GlassTabBar.resetForTests();
        }
    }

    /**
     * #1015: with the glass off, Instagram's newer bar keeps its own height, padding, gravity and tab places under
     * every other tab bar switch: Tab icon size at its largest with the full-size Reels icon, hide as you scroll,
     * the slide, Slim and Extra tall (which only the glass reads), and Tab order's and Hide the Reels tab's lists.
     * The icons grow about their own middles.
     */
    @Test
    public void withTheGlassOffInstagramsPaddedBarKeepsItsOwnLayout() {
        String[][] lists = {TABS, {"profile_tab", "search_tab", "direct_tab", "feed_tab"}};
        for (int[] nav : new int[][]{{THREE_BUTTON, 0}, {GESTURE, GESTURE_EXTRA}}) {
            for (GlassHeight height : new GlassHeight[]{GlassHeight.SLIM, GlassHeight.EXTRA_TALL}) {
                for (String[] names : lists) {
                    Settings.GLASS_TAB_BAR.save(false);
                    Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.save(true);
                    Settings.GLASS_TAB_BAR_SLIDE.save(true);
                    Settings.GLASS_TAB_BAR_HEIGHT.save(height);
                    Settings.TAB_ICON_SIZE.save(TabIconSize.PERCENT_150);
                    Settings.FULL_SIZE_REELS_ICON.save(true);
                    String where = "glass off, " + height + ", navigation bar " + nav[0] + " + " + nav[1] + ", "
                            + names.length + " tabs";
                    try (Bar host = new Bar(1080, NEW_BAR, true, nav[0], nav[1], 24, names)) {
                        host.apply();
                        assertFalse(where + ": no glass", GlassTabBar.wearsGlass(host.bar));
                        assertEquals(where + ": Instagram's height", NEW_BAR + nav[0], host.bar.getHeight());
                        assertEquals(where + ": Instagram's padding under the tabs", nav[0] + nav[1],
                                host.bar.getPaddingBottom());
                        assertEquals(where + ": Instagram's gravity", Gravity.BOTTOM,
                                host.bar.getGravity() & Gravity.VERTICAL_GRAVITY_MASK);
                        int bottom = host.bar.getHeight() - nav[0] - nav[1];
                        for (View tab : host.tabs()) {
                            String which = where + ", " + tab.getContentDescription();
                            assertEquals(which + ": at the bottom of Instagram's room", bottom, tab.getBottom());
                            RectF icon = host.drawn(host.icon(tab));
                            assertEquals(which + ": its icon in its middle", (tab.getTop() + tab.getBottom()) / 2f,
                                    icon.centerY(), NEAR);
                            float grown = "clips_tab".contentEquals(tab.getContentDescription())
                                    ? 1.5f * TabIcons.REELS_BOOST : 1.5f;
                            if (host.icon(tab) instanceof ImageView && ((ImageView) host.icon(tab)).getDrawable() instanceof GradientDrawable) {
                                assertEquals(which + ": drawn bigger", host.dp(24) * grown, icon.height(), 1f);
                            }
                        }
                    }
                    GlassTabBar.resetForTests();
                    TabIcons.resetForTests();
                }
            }
        }
    }

    /**
     * #987: tuxmanxd's 1080x2400 at 420 dpi with his switches, on Instagram's newer bar over his 63 px gesture bar
     * and on its older one. At every Tab bar height, every Tab icon size with the full-size Reels icon and without,
     * and icons Instagram draws at 24 dp or at 44 dp, every icon stays inside the capsule round the open tab and in
     * the pill's middle. An icon that fits at Instagram's size is left at it.
     */
    @Test
    @Config(qualifiers = "en-rUS-w411dp-h914dp-420dpi")
    public void tuxmanxdsIconsFitTheCapsuleAtEverySize() {
        int[][] bars = {{168, 1, 63, 10}, {126, 0, 63, 0}};
        for (int[] kind : bars) {
            for (GlassHeight height : GlassHeight.values()) {
                for (int iconDp : new int[]{24, 44}) {
                    tuxmanxdsSwitches();
                    Settings.GLASS_TAB_BAR_HEIGHT.save(height);
                    Settings.TAB_ICON_SIZE.resetToDefault();
                    Settings.FULL_SIZE_REELS_ICON.resetToDefault();
                    try (Bar host = new Bar(1080, kind[0], kind[1] == 1, kind[2], kind[3], iconDp, TABS)) {
                        host.apply();
                        RectF pill = host.pill();
                        for (TabIconSize size : TabIconSize.values()) {
                            for (boolean reels : new boolean[]{false, true}) {
                                Settings.TAB_ICON_SIZE.save(size);
                                Settings.FULL_SIZE_REELS_ICON.save(reels);
                                host.settle();
                                host.settle();
                                String where = (kind[1] == 1 ? "newer" : "older") + " bar, " + height + ", " + iconDp
                                        + " dp icons, " + size + (reels ? ", full-size Reels" : "");
                                assertTabsInTheMiddle(where, host, pill);
                                assertIconsFit(where, host);
                                if (size == TabIconSize.INSTAGRAM && !reels) {
                                    float room = host.capsule().height();
                                    for (View tab : host.tabs()) {
                                        View icon = host.icon(tab);
                                        if (!(icon instanceof ImageView) || !(((ImageView) icon).getDrawable() instanceof GradientDrawable)) continue;
                                        float stock = host.dp(iconDp);
                                        if (stock > room) continue;
                                        assertEquals(where + ", " + tab.getContentDescription() + ": left at Instagram's size",
                                                stock, host.drawn(icon).height(), 0.5f);
                                    }
                                }
                            }
                        }
                    }
                    GlassTabBar.resetForTests();
                    TabIcons.resetForTests();
                }
            }
        }
    }

    /** Every tab's middle at the pill's. */
    private static void assertTabsInTheMiddle(String where, Bar host, RectF pill) {
        for (View tab : host.tabs()) {
            float middle = tab.getTop() + tab.getTranslationY() + tab.getHeight() / 2f;
            assertEquals(where + ", " + tab.getContentDescription() + " at " + tab.getTop() + " to " + tab.getBottom()
                    + ", pill " + pill.toShortString() + ": in the pill's middle", pill.centerY(), middle, NEAR);
        }
    }

    /** The capsule in the pill's middle, and every icon drawn in its middle and inside the capsule. */
    private static void assertIconsFit(String where, Bar host) {
        RectF pill = host.pill();
        RectF capsule = host.capsule();
        assertEquals(where + ": the capsule " + capsule.toShortString() + " in the pill's middle " + pill.toShortString(),
                pill.centerY(), capsule.centerY(), NEAR);
        for (View tab : host.tabs()) {
            RectF icon = host.drawn(host.icon(tab));
            String which = where + ", " + tab.getContentDescription() + " drawn at " + icon.toShortString() + ", pill "
                    + pill.toShortString() + ", capsule " + capsule.toShortString();
            assertEquals(which + ": in the pill's middle", pill.centerY(), icon.centerY(), NEAR);
            // A tab an odd number of pixels tall puts its icon's middle half a pixel off the capsule's, so an icon as
            // tall as the capsule may stand out by that half pixel plus float error on one side.
            assertTrue(which + ": inside the capsule", icon.top >= capsule.top - 0.75f && icon.bottom <= capsule.bottom + 0.75f);
        }
    }

    /**
     * A tab bar built the way Instagram builds its newer one (#997, [padded]): its tabs as tall as their content,
     * at least 48 dp, at the bottom of what its padding leaves, the padding covering the window's navigation bar
     * [nav] and [extra] more, and its height 64 dp plus the navigation bar it was answered. Or its older one: tabs
     * 48 dp tall in the middle of a bar of that height, no padding. Icons [iconDp] tall, Profile's picture a little
     * bigger.
     */
    private static final class Bar implements AutoCloseable {
        private static final int FIRST_ID = 0x7f0b0350;
        private static final int ROOT_HEIGHT = 1200;
        final ActivityController<Activity> controller;
        final Activity activity;
        final FrameLayout root;
        final LinearLayout bar;
        final float density;
        final int width;
        final int barPx;
        final boolean padded;
        final int nav;
        final int extra;
        private final Map<String, Integer> ids = new LinkedHashMap<>();
        private final Map<View, View> icons = new LinkedHashMap<>();
        private final GlassTabBar.Watcher watcher = new GlassTabBar.Watcher();

        Bar(int width, int barPx, boolean padded, int nav, int extra, int iconDp, String... names) {
            GlassTabBar.animationsOnForTests = false;
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
            this.width = width;
            this.barPx = barPx;
            this.padded = padded;
            this.nav = nav;
            this.extra = extra;
            controller = Robolectric.buildActivity(Activity.class).setup();
            activity = controller.get();
            density = activity.getResources().getDisplayMetrics().density;
            root = new FrameLayout(activity);
            root.setBackgroundColor(0xff0c1014);
            bar = new LinearLayout(activity);
            bar.setId(id(GlassTabBar.TAB_BAR));
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setBackgroundColor(Color.BLACK);
            bar.setGravity((padded ? Gravity.BOTTOM : Gravity.CENTER_VERTICAL) | Gravity.START);
            if (padded) bar.setPadding(dp(20), 0, dp(20), 0);
            for (String name : names) addTab(name, iconDp);
            bar.getChildAt(0).setSelected(true);
            root.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, barPx, Gravity.BOTTOM));
            activity.setContentView(root);
            activity.getApplication().registerActivityLifecycleCallbacks(watcher);
            layout();
        }

        int dp(int value) {
            return Math.round(value * density);
        }

        int id(String name) {
            Integer known = ids.get(name);
            if (known != null) return known;
            int made = FIRST_ID + ids.size();
            ids.put(name, made);
            GlassTabBar.idForTests(name, made);
            TabIcons.idForTests(activity, name, made);
            return made;
        }

        private void addTab(String name, int iconDp) {
            FrameLayout tab = new FrameLayout(activity);
            tab.setId(id(name));
            tab.setContentDescription(name);
            View icon;
            if (name.equals("profile_tab")) {
                ImageView avatar = new ImageView(activity);
                avatar.setId(id("tab_avatar"));
                avatar.setImageDrawable(new ColorDrawable(0xff8a8a8a));
                FrameLayout container = new FrameLayout(activity);
                container.addView(avatar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
                tab.addView(container, new FrameLayout.LayoutParams(dp(iconDp + 6), dp(iconDp + 6), Gravity.CENTER));
                icon = avatar;
            } else {
                ImageView image = new ImageView(activity);
                image.setId(id(GlassTabBar.TAB_ICON));
                GradientDrawable picture = new GradientDrawable();
                picture.setColor(Color.WHITE);
                picture.setSize(dp(iconDp), dp(iconDp));
                image.setImageDrawable(picture);
                tab.addView(image, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
                icon = image;
            }
            icons.put(tab, icon);
            if (padded) {
                tab.setMinimumHeight(dp(48));
                bar.addView(tab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            } else {
                bar.addView(tab, new LinearLayout.LayoutParams(0, dp(48), 1f));
            }
        }

        List<View> tabs() {
            return new ArrayList<>(icons.keySet());
        }

        View icon(View tab) {
            return icons.get(tab);
        }

        /** A Reels viewer filling the screen behind the bar, the way Instagram's Reels tab holds its reels. */
        View reelsViewer() {
            FrameLayout viewer = new FrameLayout(activity);
            viewer.setId(id(GlassTabBar.REELS_ROOT));
            root.addView(viewer, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            layout();
            return viewer;
        }

        /**
         * The glass goes on as the activity comes to the front, Instagram is answered for the navigation bar and
         * lays its bar out for that answer, and the frames settle. Tab icon size watches the frames.
         */
        void apply() {
            controller.pause().resume();
            TabIcons.watch(activity);
            settle();
            instagram(GlassTabBar.navBarHeight(nav));
            for (int i = 0; i < 4; i++) settle();
        }

        /**
         * What Instagram's newer bar does with an [answered] navigation bar: its height counts the answer, its
         * padding the window's own navigation bar and its extra, and its tabs go to its bottom again. Its older
         * bar does nothing.
         */
        void instagram(int answered) {
            if (!padded) return;
            ViewGroup.LayoutParams params = bar.getLayoutParams();
            params.height = barPx + answered;
            bar.setLayoutParams(params);
            bar.setPadding(dp(20), 0, dp(20), nav + extra);
            bar.setGravity(Gravity.BOTTOM | Gravity.START);
        }

        RectF pill() {
            RectF pill = new RectF();
            assertTrue("the pill has bounds", ReflectionHelpers.callInstanceMethod(bar.getBackground(), "pillBounds",
                    ReflectionHelpers.ClassParameter.from(RectF.class, pill)));
            return pill;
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

        /** Where [icon] draws, in the bar: its picture through the image's matrix, or the whole view, and every move up to the bar. */
        RectF drawn(View icon) {
            RectF rect;
            Drawable picture = icon instanceof ImageView ? ((ImageView) icon).getDrawable() : null;
            if (picture != null && picture.getIntrinsicHeight() > 0) {
                rect = new RectF(picture.getBounds());
                ((ImageView) icon).getImageMatrix().mapRect(rect);
                rect.offset(icon.getPaddingLeft(), icon.getPaddingTop());
            } else {
                rect = new RectF(0, 0, icon.getWidth(), icon.getHeight());
            }
            for (View at = icon; at != bar; at = (View) at.getParent()) {
                at.getMatrix().mapRect(rect);
                View parent = (View) at.getParent();
                rect.offset(at.getLeft() - parent.getScrollX(), at.getTop() - parent.getScrollY());
            }
            return rect;
        }

        /** One frame as a phone draws it: the pre-draw, the window's pass and the test's layout, then the next pre-draw. */
        void settle() {
            ViewTreeObserver tree = bar.getViewTreeObserver();
            tree.dispatchOnPreDraw();
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            layout();
            tree.dispatchOnGlobalLayout();
            tree.dispatchOnPreDraw();
            layout();
        }

        void layout() {
            ShadowLooper.idleMainLooper();
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(ROOT_HEIGHT, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, width, ROOT_HEIGHT);
        }

        @Override public void close() {
            controller.close();
            activity.getApplication().unregisterActivityLifecycleCallbacks(watcher);
            for (String name : ids.keySet()) GlassTabBar.idForTests(name, null);
        }
    }
}
