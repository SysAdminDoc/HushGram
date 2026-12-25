/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** The strip of tabs down a tablet's side takes the bar's color under the theme (#1250). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class SideTabBarTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final int PAGE = 0xff0c1014;
    private static final int REELS = 0xff000000;

    @Before
    public void reset() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @After
    public void restore() {
        Settings.GLASS_TAB_BAR.resetToDefault();
        Settings.GLASS_TAB_BAR_LIQUID.resetToDefault();
        Settings.GLASS_TAB_BAR_TINT.resetToDefault();
        Settings.GLASS_TAB_BAR_TINT_CUSTOM.resetToDefault();
        Settings.ACCENT_COLOR.resetToDefault();
        Settings.ACCENT_HUE.resetToDefault();
        Settings.ACCENT_BACKGROUNDS.resetToDefault();
        Settings.CLASSIC_COLORS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /**
     * The strip takes the bar's color, and keeps it when Instagram sets its page color again as Reels closes.
     * The Reels tab's own color shows as Instagram set it.
     */
    @Test
    public void theStripKeepsTheBarsColorThroughInstagramsRepaints() {
        View rail = new View(context());
        rail.setBackgroundColor(0xff25292e);

        SideTabBar.paint(rail, PAGE, 0xff123456);

        assertEquals(0xff123456, color(rail));
        rail.setBackgroundColor(REELS);
        assertEquals("Reels' own color", REELS, color(rail));
        rail.setBackgroundColor(PAGE);
        assertEquals("the page color answers the bar's", 0xff123456, color(rail));
        assertTrue(rail.getBackground() instanceof SideTabBar.Strip);
    }

    /** With the page as the bar's color the strip is the page, and a parent that isn't the strip's layout keeps its own. */
    @Test
    public void aParentThatIsntTheStripsLayoutKeepsItsColor() {
        FrameLayout parent = new FrameLayout(context());
        ColorDrawable own = new ColorDrawable(Color.WHITE);
        parent.setBackground(own);
        View rail = new View(context());
        parent.addView(rail);

        SideTabBar.paint(rail, PAGE, PAGE);

        assertEquals(PAGE, color(rail));
        assertSame(own, parent.getBackground());
    }

    /** Glass tab bar with a tint gives the strip the glass's color; Instagram's own tint or the glass off give none. */
    @Test
    public void theGlassTintColorsTheStrip() {
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        Settings.GLASS_TAB_BAR_TINT.save(GlassTint.DARK);
        assertEquals(Integer.valueOf(GlassTabBar.GLASS_DARK), SideTabBar.glassColor(context(), PAGE));
        Settings.GLASS_TAB_BAR_TINT.save(GlassTint.CUSTOM);
        Settings.GLASS_TAB_BAR_TINT_CUSTOM.save("#336699");
        assertEquals(Integer.valueOf(0xff336699), SideTabBar.glassColor(context(), PAGE));
        Settings.GLASS_TAB_BAR_TINT.save(GlassTint.AMOLED);
        assertEquals(Integer.valueOf(Color.BLACK), SideTabBar.glassColor(context(), PAGE));
        assertEquals("AMOLED black over a light page is frosted white", Integer.valueOf(Color.WHITE),
                SideTabBar.glassColor(context(), Color.WHITE));
        Settings.GLASS_TAB_BAR_TINT.save(GlassTint.INSTAGRAM);
        assertNull(SideTabBar.glassColor(context(), PAGE));
        Settings.GLASS_TAB_BAR_TINT.save(GlassTint.DARK);
        Settings.GLASS_TAB_BAR.save(false);
        assertNull(SideTabBar.glassColor(context(), PAGE));
    }

    /**
     * Classic colors paints the page for Accent color, and so do the accent's backgrounds; Pure black only in a
     * dark theme, and nothing without one of them in.
     */
    @Test
    @Config(qualifiers = "notnight")
    public void theStripFollowsWhicheverPatchPaintsThePage() {
        assertNull(SideTabBar.backgrounds(context(), true, true));
        Settings.CLASSIC_COLORS.save(true);
        assertEquals(FamilyNames.ACCENT_COLOR, SideTabBar.backgrounds(context(), true, false));
        assertNull("Classic colors is Accent color's", SideTabBar.backgrounds(context(), false, false));
        Settings.CLASSIC_COLORS.save(false);
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_BACKGROUNDS.save(true);
        assertEquals(FamilyNames.ACCENT_COLOR, SideTabBar.backgrounds(context(), true, false));
        Settings.ACCENT_HUE.save(AccentHue.BLUE);
        assertNull("Instagram's blue paints no backgrounds", SideTabBar.backgrounds(context(), true, false));
        Settings.ACCENT_HUE.save(AccentHue.PURPLE);
        Settings.ACCENT_BACKGROUNDS.save(false);
        assertNull(SideTabBar.backgrounds(context(), true, false));
    }

    @Test
    @Config(qualifiers = "night")
    public void pureBlackPaintsTheStripInADarkTheme() {
        assertEquals(FamilyNames.PURE_BLACK, SideTabBar.backgrounds(context(), false, true));
        assertNull(SideTabBar.backgrounds(context(), false, false));
    }

    /** No page color in the theme, HushGram paused or none of the patches in leaves the strip as Instagram made it. */
    @Test
    @Config(qualifiers = "night")
    public void withoutAPageColorTheStripIsLeftAlone() {
        View rail = new View(context());
        rail.setBackgroundColor(0xff25292e);
        assertNull(SideTabBar.pageColor(context()));
        SideTabBar.rail(rail, true, true, true);
        assertEquals(0xff25292e, color(rail));
        assertFalse(rail.getBackground() instanceof SideTabBar.Strip);
        SideTabBar.rail(rail, false, false, false);
        SideTabBar.rail(null, true, true, true);
        assertEquals(0, HookStatus.count(FamilyNames.PURE_BLACK, SideTabBar.PAINTED));
    }

    private static int color(View view) {
        return ((ColorDrawable) view.getBackground()).getColor();
    }

    private static Context context() {
        return RuntimeEnvironment.getApplication();
    }
}
