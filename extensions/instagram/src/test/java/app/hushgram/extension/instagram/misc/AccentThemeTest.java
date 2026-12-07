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
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RectShape;
import android.os.Build;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.ImageView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class AccentThemeTest {
    /** A package of its own, so the resource numbers looked up for the app in another test aren't reused. */
    private static final String THEMED = "app.hushgram.test.themed";

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @Before
    public void prepare() {
        Settings.ACCENT_COLOR.resetToDefault();
        Settings.ACCENT_HUE.resetToDefault();
        Settings.ACCENT_BADGES.resetToDefault();
        Settings.ACCENT_ICONS.resetToDefault();
        Settings.ACCENT_TEXT.resetToDefault();
        Settings.ACCENT_SUBTEXT.resetToDefault();
        Settings.ACCENT_REELS.resetToDefault();
        Settings.ACCENT_REEL_TEXT.resetToDefault();
        Settings.ACCENT_PILLS.resetToDefault();
        Settings.ACCENT_RINGS.resetToDefault();
        Settings.ACCENT_RINGS_SOLID.resetToDefault();
        Settings.ACCENT_BACKGROUNDS.resetToDefault();
        Settings.CLASSIC_COLORS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @After
    public void restore() {
        prepare();
    }

    /**
     * Each style is named for the attribute, the part its blue plays and the blue's alpha, the way the
     * patch names the ones it adds (AccentThemeTest on the patch side holds the same names).
     */
    @Test
    public void eachBlueNamesItsStyle() {
        assertEquals("HushGramAccent_igds_color_link_link_on_dark_ff", AccentTheme.styleFor("igds_color_link", color(0xff85a1ff)));
        assertEquals("HushGramAccent_igds_color_link_link_on_light_ff", AccentTheme.styleFor("igds_color_link", color(0xff3143e3)));
        assertEquals("HushGramAccent_igds_color_primary_button_indigo_fill_ff",
                AccentTheme.styleFor("igds_color_primary_button_indigo", color(0xff4a5df9)));
        assertEquals("HushGramAccent_igds_color_selected_text_background_fill_4d",
                AccentTheme.styleFor("igds_color_selected_text_background", color(0x4d0095f6)));
        assertEquals("HushGramAccent_android_textColorLink_pale_b3", AccentTheme.styleFor("android:textColorLink", color(0xb3e0f1ff)));
        assertEquals("HushGramAccentPalette_PURPLE", AccentTheme.paletteStyle(AccentHue.PURPLE));
        assertEquals("Material You's, which the patch adds on its own", "HushGramAccentPalette_WALLPAPER",
                AccentTheme.paletteStyle(AccentHue.WALLPAPER));
        assertEquals("HushGramAccentBadge_WALLPAPER", AccentTheme.badgeStyle(AccentHue.WALLPAPER));
    }

    /** An attribute holding a gray, a color list's file or a size has no style. */
    @Test
    public void anythingButABlueHasNoStyle() {
        assertNull(AccentTheme.styleFor("igds_color_secondary_text", color(0xff737373)));
        TypedValue file = new TypedValue();
        file.type = TypedValue.TYPE_STRING;
        file.data = 0xff4a5df9;
        assertNull("a color list's file", AccentTheme.styleFor("igds_color_link", file));
        TypedValue size = new TypedValue();
        size.type = TypedValue.TYPE_DIMENSION;
        size.data = 0xff4a5df9;
        assertNull(AccentTheme.styleFor("igds_color_link", size));
    }

    /** The patch works the same shades out of the fill, and holds these. */
    @Test
    public void theWorkedOutShadesAreThePatchs() {
        assertEquals(0x6430d5, AccentHue.PURPLE.pressed);
        assertEquals(0x351971, AccentHue.PURPLE.dim);
        assertEquals(0xeee7fe, AccentHue.PURPLE.pale);
    }

    /** Off, the theme is left alone and nothing's counted. On without the patch's styles, it's counted and left alone. */
    @Test
    public void withoutTheSwitchOrTheStylesTheThemeStaysInstagrams() {
        Context context = RuntimeEnvironment.getApplication();
        AccentTheme.apply(context);
        assertEquals(List.of(), HookStatus.report());

        Settings.ACCENT_COLOR.save(true);
        AccentTheme.apply(null);
        AccentTheme.apply(context);
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.MISSING + " 1"),
                HookStatus.report());

        Settings.ACCENT_HUE.save(AccentHue.BLUE);
        HookStatus.clear();
        AccentTheme.apply(context);
        assertEquals("Instagram's own blue picked", List.of(), HookStatus.report());
    }

    /**
     * With the styles there but no listed attribute set on the theme, nothing goes on and that's counted.
     * Without the list the patch writes in, it's counted as missing.
     */
    @Test
    public void aThemeWithNoBlueIsCountedAndLeftAlone() {
        Settings.ACCENT_COLOR.save(true);
        Context app = RuntimeEnvironment.getApplication();
        Resources listed = new Resources(app.getAssets(), app.getResources().getDisplayMetrics(), app.getResources().getConfiguration()) {
            @Override
            public int getIdentifier(String name, String type, String defPackage) {
                if (!THEMED.equals(defPackage)) return 0;
                if (type.equals("style") && name.equals(AccentTheme.paletteStyle(AccentHue.PURPLE))) return 0x7f990001;
                // Attributes no theme sets, so none resolves.
                if (type.equals("attr")) return name.equals("igds_color_link") ? 0x7f990003 : 0x7f990004;
                return 0;
            }
        };
        Context context = new ContextWrapper(app) {
            @Override
            public Resources getResources() {
                return listed;
            }

            @Override
            public String getPackageName() {
                return THEMED;
            }
        };
        AccentTheme.apply(context, "igds_color_link igds_color_primary_button_indigo");
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.NO_BLUE + " 1"),
                HookStatus.report());

        HookStatus.clear();
        AccentTheme.apply(context);
        assertEquals("the patch's list never written in", List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: "
                + AccentTheme.MISSING + " 1"), HookStatus.report());
    }

    /**
     * With Badges in the accent color on, the picked color's badge style goes on even on a theme with
     * no blue, and its absence is counted (#315). Off, it's never looked up.
     */
    @Test
    public void theBadgeStyleGoesOnWithItsSwitch() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        assertEquals("HushGramAccentBadge_TEAL", AccentTheme.badgeStyle(AccentHue.TEAL));
        int[] badgeLookups = {0};
        Context context = themed(THEMED + ".badges", (name, type) -> {
            if (type.equals("style") && name.equals(AccentTheme.paletteStyle(AccentHue.TEAL))) return android.R.style.TextAppearance;
            if (type.equals("style") && name.equals(AccentTheme.badgeStyle(AccentHue.TEAL))) {
                badgeLookups[0]++;
                return android.R.style.TextAppearance_Small;
            }
            return type.equals("attr") ? 0x7f990005 : 0;
        });
        AccentTheme.apply(context, "igds_color_link");
        assertEquals("off", 0, badgeLookups[0]);
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.NO_BLUE + " 1"),
                HookStatus.report());

        Settings.ACCENT_BADGES.save(true);
        HookStatus.clear();
        AccentTheme.apply(context, "igds_color_link");
        assertEquals(1, badgeLookups[0]);
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.NO_BLUE + " 1, "
                + AccentTheme.BADGES + " 1"), HookStatus.report());

        HookStatus.clear();
        Context bare = themed(THEMED + ".nobadges", (name, type) -> type.equals("style")
                && name.equals(AccentTheme.paletteStyle(AccentHue.TEAL)) ? android.R.style.TextAppearance : 0);
        AccentTheme.apply(bare, "igds_color_link");
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.NO_BLUE + " 1, "
                + AccentTheme.BADGES_MISSING + " 1"), HookStatus.report());
    }

    @Test
    public void theIconStyleGoesOnWithItsSwitchInTheThemesShade() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        assertEquals("HushGramAccentIcons_TEAL_light", AccentTheme.iconStyle(AccentHue.TEAL, false));
        assertEquals("HushGramAccentIcons_TEAL_dark", AccentTheme.iconStyle(AccentHue.TEAL, true));
        List<String> asked = new ArrayList<>();
        Ids ids = (name, type) -> {
            if (type.equals("style") && name.equals(AccentTheme.paletteStyle(AccentHue.TEAL))) return android.R.style.TextAppearance;
            if (type.equals("style") && name.startsWith("HushGramAccentIcons_")) {
                asked.add(name);
                return android.R.style.TextAppearance_Small;
            }
            if (type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE)) return android.R.attr.colorForeground;
            return type.equals("attr") ? 0x7f990005 : 0;
        };
        Context light = new ContextThemeWrapper(themed(THEMED + ".icons.light", ids), android.R.style.Theme_Material_Light);
        AccentTheme.apply(light, "igds_color_link");
        assertEquals("off", List.of(), asked);

        Settings.ACCENT_ICONS.save(true);
        HookStatus.clear();
        AccentTheme.apply(light, "igds_color_link");
        assertEquals(List.of(AccentTheme.iconStyle(AccentHue.TEAL, false)), asked);
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.NO_BLUE + " 1, "
                + AccentTheme.ICONS + " 1"), HookStatus.report());

        Context dark = new ContextThemeWrapper(themed(THEMED + ".icons.dark", ids), android.R.style.Theme_Material);
        AccentTheme.apply(dark, "igds_color_link");
        assertEquals(List.of(AccentTheme.iconStyle(AccentHue.TEAL, false), AccentTheme.iconStyle(AccentHue.TEAL, true)), asked);

        HookStatus.clear();
        Context bare = themed(THEMED + ".noicons", (name, type) -> type.equals("style")
                && name.equals(AccentTheme.paletteStyle(AccentHue.TEAL)) ? android.R.style.TextAppearance : 0);
        AccentTheme.apply(bare, "igds_color_link");
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.NO_BLUE + " 1, "
                + AccentTheme.ICONS_MISSING + " 1"), HookStatus.report());
    }

    /**
     * Text in the accent color sits under Icons in the accent color (#187): its style goes on right after
     * the icon style, in the same shade for the theme, and only with both switches on. A build with icon
     * styles but no text styles says so.
     */
    @Test
    public void theTextStyleGoesOnAfterTheIconStyleInTheSameShade() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        assertEquals("HushGramAccentText_TEAL_light", AccentTheme.textStyle(AccentHue.TEAL, false));
        assertEquals("HushGramAccentText_TEAL_dark", AccentTheme.textStyle(AccentHue.TEAL, true));
        List<String> asked = new ArrayList<>();
        Ids ids = (name, type) -> {
            if (type.equals("style") && name.equals(AccentTheme.paletteStyle(AccentHue.TEAL))) return android.R.style.TextAppearance;
            if (type.equals("style") && (name.startsWith("HushGramAccentIcons_") || name.startsWith("HushGramAccentText_"))) {
                asked.add(name);
                return android.R.style.TextAppearance_Small;
            }
            if (type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE)) return android.R.attr.colorForeground;
            return type.equals("attr") ? 0x7f990005 : 0;
        };
        Context light = new ContextThemeWrapper(themed(THEMED + ".text.light", ids), android.R.style.Theme_Material_Light);
        Settings.ACCENT_TEXT.save(true);
        AccentTheme.apply(light, "igds_color_link");
        assertEquals("icons off, so no text either", List.of(), asked);

        Settings.ACCENT_ICONS.save(true);
        Settings.ACCENT_TEXT.save(false);
        AccentTheme.apply(light, "igds_color_link");
        assertEquals("text off", List.of(AccentTheme.iconStyle(AccentHue.TEAL, false)), asked);

        Settings.ACCENT_TEXT.save(true);
        HookStatus.clear();
        AccentTheme.apply(light, "igds_color_link");
        // Each style's number is looked up once, so the icon style isn't asked for again.
        assertEquals(List.of(AccentTheme.iconStyle(AccentHue.TEAL, false), AccentTheme.textStyle(AccentHue.TEAL, false)), asked);
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.NO_BLUE + " 1, "
                + AccentTheme.ICONS + " 1, " + AccentTheme.TEXT + " 1"), HookStatus.report());

        Context dark = new ContextThemeWrapper(themed(THEMED + ".text.dark", ids), android.R.style.Theme_Material);
        AccentTheme.apply(dark, "igds_color_link");
        assertEquals(List.of(AccentTheme.iconStyle(AccentHue.TEAL, false), AccentTheme.textStyle(AccentHue.TEAL, false),
                AccentTheme.iconStyle(AccentHue.TEAL, true), AccentTheme.textStyle(AccentHue.TEAL, true)), asked);

        HookStatus.clear();
        Context older = new ContextThemeWrapper(themed(THEMED + ".text.older", (name, type) -> {
            if (type.equals("style") && name.equals(AccentTheme.paletteStyle(AccentHue.TEAL))) return android.R.style.TextAppearance;
            if (type.equals("style") && name.startsWith("HushGramAccentIcons_")) return android.R.style.TextAppearance_Small;
            return type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE) ? android.R.attr.colorForeground : 0;
        }), android.R.style.Theme_Material_Light);
        AccentTheme.apply(older, "igds_color_link");
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.NO_BLUE + " 1, "
                + AccentTheme.ICONS + " 1, " + AccentTheme.TEXT_MISSING + " 1"), HookStatus.report());
    }

    /**
     * Gray text in the accent color sits under Text in the accent color (#8): its style goes on right
     * after the text style, in the theme's shade, and only with the text switch on too. A build with text
     * styles but no gray text styles says so.
     */
    @Test
    public void theGrayTextStyleGoesOnAfterTheTextStyle() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_ICONS.save(true);
        assertEquals("HushGramAccentSubtext_TEAL_light", AccentTheme.subtextStyle(AccentHue.TEAL, false));
        assertEquals("HushGramAccentSubtext_TEAL_dark", AccentTheme.subtextStyle(AccentHue.TEAL, true));
        List<String> asked = new ArrayList<>();
        Ids ids = (name, type) -> {
            if (type.equals("style") && name.equals(AccentTheme.paletteStyle(AccentHue.TEAL))) return android.R.style.TextAppearance;
            if (type.equals("style") && (name.startsWith("HushGramAccentIcons_") || name.startsWith("HushGramAccentText_")
                    || name.startsWith("HushGramAccentSubtext_"))) {
                asked.add(name);
                return android.R.style.TextAppearance_Small;
            }
            if (type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE)) return android.R.attr.colorForeground;
            return type.equals("attr") ? 0x7f990005 : 0;
        };
        Context light = new ContextThemeWrapper(themed(THEMED + ".subtext.light", ids), android.R.style.Theme_Material_Light);
        Settings.ACCENT_SUBTEXT.save(true);
        AccentTheme.apply(light, "igds_color_link");
        assertEquals("text off, so no gray text either", List.of(AccentTheme.iconStyle(AccentHue.TEAL, false)), asked);

        Settings.ACCENT_TEXT.save(true);
        HookStatus.clear();
        AccentTheme.apply(light, "igds_color_link");
        assertEquals(List.of(AccentTheme.iconStyle(AccentHue.TEAL, false), AccentTheme.textStyle(AccentHue.TEAL, false),
                AccentTheme.subtextStyle(AccentHue.TEAL, false)), asked);
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.NO_BLUE + " 1, "
                + AccentTheme.ICONS + " 1, " + AccentTheme.TEXT + " 1, " + AccentTheme.SUBTEXT + " 1"), HookStatus.report());

        Context dark = new ContextThemeWrapper(themed(THEMED + ".subtext.dark", ids), android.R.style.Theme_Material);
        AccentTheme.apply(dark, "igds_color_link");
        assertEquals(AccentTheme.subtextStyle(AccentHue.TEAL, true), asked.get(asked.size() - 1));

        HookStatus.clear();
        Context older = new ContextThemeWrapper(themed(THEMED + ".subtext.older", (name, type) -> {
            if (type.equals("style") && name.equals(AccentTheme.paletteStyle(AccentHue.TEAL))) return android.R.style.TextAppearance;
            if (type.equals("style") && (name.startsWith("HushGramAccentIcons_") || name.startsWith("HushGramAccentText_"))) {
                return android.R.style.TextAppearance_Small;
            }
            return type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE) ? android.R.attr.colorForeground : 0;
        }), android.R.style.Theme_Material_Light);
        AccentTheme.apply(older, "igds_color_link");
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.NO_BLUE + " 1, "
                + AccentTheme.ICONS + " 1, " + AccentTheme.TEXT + " 1, " + AccentTheme.SUBTEXT_MISSING + " 1"), HookStatus.report());
    }

    /** The ring style goes on with its switch, and a build without one says so (#187). */
    @Test
    public void theRingStyleGoesOnWithItsSwitch() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        assertEquals("HushGramAccentRings_TEAL", AccentTheme.ringStyle(AccentHue.TEAL));
        assertEquals("HushGramAccentRings_WALLPAPER", AccentTheme.ringStyle(AccentHue.WALLPAPER));
        List<String> asked = new ArrayList<>();
        Ids ids = (name, type) -> {
            if (type.equals("style") && name.equals(AccentTheme.paletteStyle(AccentHue.TEAL))) return android.R.style.TextAppearance;
            if (type.equals("style") && (name.startsWith("HushGramAccentRings_") || name.startsWith("HushGramAccentRingsSolid_"))) {
                asked.add(name);
                return android.R.style.TextAppearance_Small;
            }
            return type.equals("attr") ? 0x7f990005 : 0;
        };
        Context context = new ContextThemeWrapper(themed(THEMED + ".rings", ids), android.R.style.Theme_Material_Light);
        AccentTheme.apply(context, "igds_color_link");
        assertEquals("off", List.of(), asked);

        Settings.ACCENT_RINGS.save(true);
        HookStatus.clear();
        AccentTheme.apply(context, "igds_color_link");
        assertEquals(List.of("HushGramAccentRings_TEAL"), asked);
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.NO_BLUE + " 1, "
                + AccentTheme.RINGS + " 1"), HookStatus.report());

        // Solid story rings swaps in the style with every stop at the fill (#519).
        assertEquals("HushGramAccentRingsSolid_TEAL", AccentTheme.solidRingStyle(AccentHue.TEAL));
        Settings.ACCENT_RINGS_SOLID.save(true);
        asked.clear();
        AccentTheme.apply(context, "igds_color_link");
        assertEquals(List.of("HushGramAccentRingsSolid_TEAL"), asked);
        Settings.ACCENT_RINGS.save(false);
        asked.clear();
        AccentTheme.apply(context, "igds_color_link");
        assertEquals("solid alone does nothing with the rings off", List.of(), asked);
        Settings.ACCENT_RINGS.save(true);
        Settings.ACCENT_RINGS_SOLID.save(false);

        HookStatus.clear();
        Context bare = themed(THEMED + ".norings", (name, type) -> type.equals("style")
                && name.equals(AccentTheme.paletteStyle(AccentHue.TEAL)) ? android.R.style.TextAppearance : 0);
        AccentTheme.apply(bare, "igds_color_link");
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.NO_BLUE + " 1, "
                + AccentTheme.RINGS_MISSING + " 1"), HookStatus.report());
    }

    /**
     * The background style goes on with its switch in the theme's own shade, a theme whose background
     * isn't a solid color of its own keeps it, and a build without the style says so (#187).
     */
    @Test
    public void theBackgroundStyleGoesOnWithItsSwitchInTheThemesShade() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        assertEquals("HushGramAccentBackgrounds_TEAL_light", AccentTheme.backgroundStyle(AccentHue.TEAL, false));
        assertEquals("HushGramAccentBackgrounds_TEAL_dark", AccentTheme.backgroundStyle(AccentHue.TEAL, true));
        List<String> asked = new ArrayList<>();
        Ids ids = (name, type) -> {
            if (type.equals("style") && name.equals(AccentTheme.paletteStyle(AccentHue.TEAL))) return android.R.style.TextAppearance;
            if (type.equals("style") && name.startsWith("HushGramAccentBackgrounds_")) {
                asked.add(name);
                return android.R.style.TextAppearance_Small;
            }
            if (type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE)) return android.R.attr.colorForeground;
            if (type.equals("attr") && name.equals(AccentTheme.BACKGROUND_ATTRIBUTE)) return android.R.attr.colorBackground;
            return type.equals("attr") ? 0x7f990005 : 0;
        };
        Context light = new ContextThemeWrapper(themed(THEMED + ".backgrounds.light", ids), android.R.style.Theme_Material_Light);
        assertTrue("the light theme's background reads as its own", AccentTheme.paintsItsOwnBackground(light.getTheme(), android.R.attr.colorBackground));
        AccentTheme.apply(light, "igds_color_link");
        assertEquals("off", List.of(), asked);

        Settings.ACCENT_BACKGROUNDS.save(true);
        HookStatus.clear();
        AccentTheme.apply(light, "igds_color_link");
        assertEquals(List.of(AccentTheme.backgroundStyle(AccentHue.TEAL, false)), asked);
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.NO_BLUE + " 1, "
                + AccentTheme.BACKGROUNDS + " 1"), HookStatus.report());

        Context dark = new ContextThemeWrapper(themed(THEMED + ".backgrounds.dark", ids), android.R.style.Theme_Material);
        AccentTheme.apply(dark, "igds_color_link");
        assertEquals(List.of(AccentTheme.backgroundStyle(AccentHue.TEAL, false), AccentTheme.backgroundStyle(AccentHue.TEAL, true)), asked);

        HookStatus.clear();
        Context bare = themed(THEMED + ".nobackgrounds", (name, type) -> type.equals("style")
                && name.equals(AccentTheme.paletteStyle(AccentHue.TEAL)) ? android.R.style.TextAppearance : 0);
        AccentTheme.apply(bare, "igds_color_link");
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.NO_BLUE + " 1, "
                + AccentTheme.BACKGROUNDS_MISSING + " 1"), HookStatus.report());
    }

    /**
     * Classic colors' style goes on with Accent color off, in the theme's own shade, and after the picked
     * color's backgrounds when both are on, so it wins over them (#639).
     */
    @Test
    public void theClassicStyleGoesOnWithItsSwitchInTheThemesShade() {
        assertEquals("HushGramClassicBackgrounds_light", AccentTheme.classicStyle(false));
        assertEquals("HushGramClassicBackgrounds_dark", AccentTheme.classicStyle(true));
        List<String> asked = new ArrayList<>();
        Ids ids = (name, type) -> {
            if (type.equals("style") && name.equals(AccentTheme.paletteStyle(AccentHue.TEAL))) return android.R.style.TextAppearance;
            if (type.equals("style") && (name.startsWith("HushGramClassicBackgrounds_") || name.startsWith("HushGramAccentBackgrounds_"))) {
                asked.add(name);
                return android.R.style.TextAppearance_Small;
            }
            if (type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE)) return android.R.attr.colorForeground;
            if (type.equals("attr") && name.equals(AccentTheme.BACKGROUND_ATTRIBUTE)) return android.R.attr.colorBackground;
            return type.equals("attr") ? 0x7f990005 : 0;
        };
        Context light = new ContextThemeWrapper(themed(THEMED + ".classic.light", ids), android.R.style.Theme_Material_Light);
        AccentTheme.apply(light, "igds_color_link");
        assertEquals("off", List.of(), asked);
        assertEquals(List.of(), HookStatus.report());

        Settings.CLASSIC_COLORS.save(true);
        AccentTheme.apply(light, "igds_color_link");
        assertEquals("with Accent color off", List.of(AccentTheme.classicStyle(false)), asked);
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.CLASSIC + " 1"),
                HookStatus.report());

        asked.clear();
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_BACKGROUNDS.save(true);
        HookStatus.clear();
        Context dark = new ContextThemeWrapper(themed(THEMED + ".classic.dark", ids), android.R.style.Theme_Material);
        AccentTheme.apply(dark, "igds_color_link");
        assertEquals("the classic style goes on last", List.of(AccentTheme.backgroundStyle(AccentHue.TEAL, true),
                AccentTheme.classicStyle(true)), asked);
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.NO_BLUE + " 1, "
                + AccentTheme.BACKGROUNDS + " 1, " + AccentTheme.CLASSIC + " 1"), HookStatus.report());
    }

    /**
     * Classic colors lays nothing on a theme painting no solid background of its own, says so on a build
     * without its styles, and looks nothing up while HushGram is paused (#639).
     */
    @Test
    public void theClassicStyleKeepsAViewersBackgroundAndStaysOffWhilePaused() {
        Settings.CLASSIC_COLORS.save(true);
        Context viewer = new ContextThemeWrapper(themed(THEMED + ".classic.viewer", (name, type) -> {
            if (type.equals("style") && name.startsWith("HushGramClassicBackgrounds_")) return android.R.style.TextAppearance_Small;
            if (type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE)) return android.R.attr.colorForeground;
            return type.equals("attr") && name.equals(AccentTheme.BACKGROUND_ATTRIBUTE) ? android.R.attr.windowFrame : 0;
        }), android.R.style.Theme_Material);
        AccentTheme.apply(viewer, null);
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.BACKGROUNDS_KEPT + " 1"),
                HookStatus.report());

        HookStatus.clear();
        AccentTheme.apply(themed(THEMED + ".classic.missing", (name, type) -> 0), null);
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 1, 0 found, 0 missing. Counted: " + AccentTheme.CLASSIC_MISSING + " 1"),
                HookStatus.report());

        HookStatus.clear();
        List<String> asked = new ArrayList<>();
        Context light = new ContextThemeWrapper(themed(THEMED + ".classic.paused", (name, type) -> {
            asked.add(type + "/" + name);
            if (type.equals("style")) return android.R.style.TextAppearance_Small;
            if (type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE)) return android.R.attr.colorForeground;
            return type.equals("attr") && name.equals(AccentTheme.BACKGROUND_ATTRIBUTE) ? android.R.attr.colorBackground : 0;
        }), android.R.style.Theme_Material_Light);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        AccentTheme.apply(light, null);
        assertEquals(List.of(), asked);
        assertEquals(List.of(), HookStatus.report());

        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        AccentTheme.apply(light, null);
        assertTrue("resumed, " + asked, asked.contains("style/" + AccentTheme.classicStyle(false)));
    }

    /**
     * With Accent color off, Classic colors on a dark theme hands that theme's surfaces to Compose's
     * dark grays, so the message list and search field match the page around them (#639, #577).
     */
    @Test
    public void classicColorsHandsADarkThemesSurfacesToCompose() {
        Settings.CLASSIC_COLORS.save(true);
        AccentTheme.darkSurfacesForTests(null);
        try {
            Context dark = new ContextThemeWrapper(themed(THEMED + ".classic.compose", (name, type) -> {
                if (type.equals("style") && name.startsWith("HushGramClassicBackgrounds_")) return android.R.style.TextAppearance_Small;
                if (type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE)) return android.R.attr.colorForeground;
                return type.equals("attr") && name.startsWith("igds_color_") ? android.R.attr.colorBackground : 0;
            }), android.R.style.Theme_Material);
            long raised = (long) 0xff191c1f << 32;
            assertEquals("before a classic theme is seen", raised, AccentTheme.composeSurface(raised));

            AccentTheme.apply(dark, null);

            TypedValue page = new TypedValue();
            assertTrue(dark.getTheme().resolveAttribute(android.R.attr.colorBackground, page, true));
            assertTrue("a page color unlike Compose's own", (page.data & 0xffffff) != 0x191c1f);
            assertEquals((long) (0xff000000 | page.data & 0xffffff) << 32, AccentTheme.composeSurface(raised));
        } finally {
            AccentTheme.darkSurfacesForTests(null);
        }
    }

    /**
     * Classic colors on a light theme hands that theme's page to Compose's white, so the message list
     * and its search field match the off-white View screens, and the dark grays a light screen writes
     * its text with stay (#639).
     */
    @Test
    public void classicColorsHandsALightThemesPageToCompose() {
        Settings.CLASSIC_COLORS.save(true);
        AccentTheme.darkSurfacesForTests(null);
        AccentTheme.lightSurfacesForTests(null);
        try {
            Context light = new ContextThemeWrapper(themed(THEMED + ".classic.compose.light", (name, type) -> {
                if (type.equals("style") && name.startsWith("HushGramClassicBackgrounds_")) return android.R.style.TextAppearance_Small;
                if (type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE)) return android.R.attr.colorForeground;
                if (type.equals("attr") && name.equals("igds_color_secondary_background")) return android.R.attr.colorForeground;
                return type.equals("attr") && name.startsWith("igds_color_") ? android.R.attr.colorBackground : 0;
            }), android.R.style.Theme_Material_Light);
            long white = (long) 0xffffffff << 32;
            long text = (long) 0xff0c1014 << 32;
            assertEquals("before a classic theme is seen", white, AccentTheme.composeSurface(white));

            AccentTheme.apply(light, null);

            TypedValue page = new TypedValue();
            assertTrue(light.getTheme().resolveAttribute(android.R.attr.colorBackground, page, true));
            TypedValue top = new TypedValue();
            assertTrue(light.getTheme().resolveAttribute(android.R.attr.colorForeground, top, true));
            assertTrue("a page color unlike Compose's own", (page.data & 0xffffff) != 0xffffff);
            assertTrue("a top shade unlike the page", (top.data & 0xffffff) != (page.data & 0xffffff));
            assertEquals((long) (0xff000000 | page.data & 0xffffff) << 32, AccentTheme.composeSurface(white));
            assertEquals("the search field takes the top shade", (long) (0xff000000 | top.data & 0xffffff) << 32,
                    AccentTheme.composeSurface((long) 0xfff0f2f5 << 32));
            assertEquals("the text", text, AccentTheme.composeSurface(text));
        } finally {
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);
        }
    }

    /**
     * Instagram builds its Compose palettes once, on a thread of its own as it starts and before the
     * first screen's theme is styled, so with Classic colors on the grays come straight from the
     * classic styles (#528). Both kinds do, whatever Instagram's Dark mode shows then: it switches
     * without a restart, and palettes built on a light screen kept the dark one's Messages rows,
     * Settings' header and its loading page black (#683).
     */
    @Test
    public void composeReadsTheClassicStyleBeforeAnyScreenIsStyled() {
        Settings.CLASSIC_COLORS.save(true);
        AccentTheme.darkSurfacesForTests(null);
        AccentTheme.lightSurfacesForTests(null);
        String pkg = THEMED + ".classic.early";
        SharedPreferences prefs = RuntimeEnvironment.getApplication().getSharedPreferences(pkg + "_preferences", Context.MODE_PRIVATE);
        try {
            Context app = themed(pkg, (name, type) -> {
                if (type.equals("style") && name.equals("HushGramClassicBackgrounds_dark")) return android.R.style.Theme_Material;
                if (type.equals("style") && name.equals("HushGramClassicBackgrounds_light")) return android.R.style.Theme_Material_Light;
                return type.equals("attr") && name.startsWith("igds_color_") ? android.R.attr.colorBackground : 0;
            });
            long black = (long) 0xff000000 << 32;
            long white = (long) 0xffffffff << 32;
            long darkPage = (long) (0xff000000 | page(app, android.R.style.Theme_Material)) << 32;
            long lightPage = (long) (0xff000000 | page(app, android.R.style.Theme_Material_Light)) << 32;
            assertTrue("page colors unlike Compose's own", darkPage != black && lightPage != white);

            prefs.edit().putInt(AccentTheme.DARK_MODE_KEY, AccentTheme.DARK_MODE_ON).commit();
            assertEquals("Dark mode on", darkPage, AccentTheme.composeSurface(black, app));
            assertEquals("a light screen's white with Dark mode on", lightPage, AccentTheme.composeSurface(white, app));
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);

            prefs.edit().putInt(AccentTheme.DARK_MODE_KEY, AccentTheme.DARK_MODE_OFF).commit();
            assertEquals("a dark screen's black with Dark mode off", darkPage, AccentTheme.composeSurface(black, app));
            assertEquals("Dark mode off", lightPage, AccentTheme.composeSurface(white, app));
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);

            prefs.edit().clear().commit();
            assertEquals("the system's light mode", darkPage, AccentTheme.composeSurface(black, app));
            assertEquals("the system's light mode", lightPage, AccentTheme.composeSurface(white, app));
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);

            Settings.CLASSIC_COLORS.save(false);
            prefs.edit().putInt(AccentTheme.DARK_MODE_KEY, AccentTheme.DARK_MODE_ON).commit();
            assertEquals("Classic colors off", black, AccentTheme.composeSurface(black, app));
        } finally {
            prefs.edit().clear().commit();
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);
        }
    }

    /**
     * Instagram can start with no screen at all (a push, a sync job), and then builds its Compose
     * palettes long before a theme is styled. With Material You picked, the dark grays came back as
     * Instagram's own, so the Messages rows and search field stayed black until a force stop (#187).
     * Its backgrounds' style points at the wallpaper's own tones, so it's read like a fixed color's.
     * Before Android 12 there's no wallpaper palette and the color isn't picked at all.
     */
    @Test
    public void composeReadsMaterialYousBackgroundsBeforeAnyScreenIsStyled() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.WALLPAPER);
        Settings.ACCENT_BACKGROUNDS.save(true);
        MaterialYou.reset();
        AccentTheme.darkSurfacesForTests(null);
        AccentTheme.lightSurfacesForTests(null);
        String pkg = THEMED + ".wallpaper.early";
        SharedPreferences prefs = RuntimeEnvironment.getApplication().getSharedPreferences(pkg + "_preferences", Context.MODE_PRIVATE);
        try {
            Context app = themed(pkg, (name, type) -> {
                if (type.equals("style") && name.equals("HushGramAccentBackgrounds_WALLPAPER_dark")) return android.R.style.Theme_Material;
                return type.equals("attr") && name.startsWith("igds_color_") ? android.R.attr.colorBackground : 0;
            });
            long black = (long) 0xff000000 << 32;
            long darkPage = (long) (0xff000000 | page(app, android.R.style.Theme_Material)) << 32;
            assertTrue("a page color unlike Compose's own", darkPage != black);

            prefs.edit().putInt(AccentTheme.DARK_MODE_KEY, AccentTheme.DARK_MODE_ON).commit();
            assertEquals(MaterialYou.available() ? darkPage : black, AccentTheme.composeSurface(black, app));
            AccentTheme.darkSurfacesForTests(null);

            prefs.edit().putInt(AccentTheme.DARK_MODE_KEY, AccentTheme.DARK_MODE_OFF).commit();
            assertEquals("a light screen's text", black, AccentTheme.composeSurface(black, app));
        } finally {
            prefs.edit().clear().commit();
            MaterialYou.reset();
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);
        }
    }

    /**
     * The same start with a typed color picked: its backgrounds' style holds stand-ins until the
     * color's table is in the assets, so the read loads the table first (#187). Without it (no color
     * names, or Android 10 and older) Instagram's grays stay, as a styled screen keeps its theme then.
     */
    @Test
    public void composeReadsATypedColorsBackgroundsBeforeAnyScreenIsStyled() {
        CustomAccent.Installer realInstaller = CustomAccent.installer;
        List<byte[]> installed = new ArrayList<>();
        CustomAccent.installer = (resources, table) -> installed.add(table);
        CustomAccent.forget();
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.CUSTOM);
        Settings.ACCENT_CUSTOM.save("#4A6B82");
        Settings.ACCENT_BACKGROUNDS.save(true);
        AccentTheme.darkSurfacesForTests(null);
        String pkg = THEMED + ".custom.early";
        String names = "hushgram_accent_custom_background_dark_base";
        SharedPreferences prefs = RuntimeEnvironment.getApplication().getSharedPreferences(pkg + "_preferences", Context.MODE_PRIVATE);
        try {
            Context app = themed(pkg, (name, type) -> {
                if (type.equals("style") && name.equals("HushGramAccentBackgrounds_CUSTOM_dark")) return android.R.style.Theme_Material;
                if (type.equals("color") && name.equals(names)) return 0x7f060101;
                return type.equals("attr") && name.startsWith("igds_color_") ? android.R.attr.colorBackground : 0;
            });
            prefs.edit().putInt(AccentTheme.DARK_MODE_KEY, AccentTheme.DARK_MODE_ON).commit();

            assertNull("without the patch's color names", AccentTheme.styledSurfaces(app, true, null));
            int[] surfaces = AccentTheme.styledSurfaces(app, true, names);
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                assertNull(surfaces);
                assertTrue(installed.isEmpty());
                return;
            }
            assertEquals("the typed color's table first", 1, installed.size());
            assertEquals(page(app, android.R.style.Theme_Material), surfaces[0] & 0xffffff);
        } finally {
            prefs.edit().clear().commit();
            CustomAccent.installer = realInstaller;
            CustomAccent.forget();
            Settings.ACCENT_CUSTOM.resetToDefault();
            AccentTheme.darkSurfacesForTests(null);
        }
    }

    /**
     * Backgrounds in the accent color on a light theme hands that theme's page to Compose's white too,
     * so the Messages rows and the search band match the tinted page around them instead of staying
     * white, and the dark grays a light screen writes its text with stay (#187).
     */
    @Test
    public void accentBackgroundsHandALightThemesPageToCompose() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_BACKGROUNDS.save(true);
        AccentTheme.darkSurfacesForTests(null);
        AccentTheme.lightSurfacesForTests(null);
        try {
            Context light = new ContextThemeWrapper(themed(THEMED + ".accent.compose.light", (name, type) -> {
                if (type.equals("style") && name.equals(AccentTheme.paletteStyle(AccentHue.TEAL))) return android.R.style.TextAppearance;
                if (type.equals("style") && name.startsWith("HushGramAccentBackgrounds_")) return android.R.style.TextAppearance_Small;
                if (type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE)) return android.R.attr.colorForeground;
                if (type.equals("attr") && name.equals("igds_color_secondary_background")) return android.R.attr.colorForeground;
                return type.equals("attr") && name.startsWith("igds_color_") ? android.R.attr.colorBackground : 0;
            }), android.R.style.Theme_Material_Light);
            long white = (long) 0xffffffff << 32;
            long text = (long) 0xff0c1014 << 32;

            AccentTheme.apply(light, "igds_color_link");

            TypedValue page = new TypedValue();
            assertTrue(light.getTheme().resolveAttribute(android.R.attr.colorBackground, page, true));
            TypedValue top = new TypedValue();
            assertTrue(light.getTheme().resolveAttribute(android.R.attr.colorForeground, top, true));
            assertTrue("a page color unlike Compose's own", (page.data & 0xffffff) != 0xffffff);
            assertEquals((long) (0xff000000 | page.data & 0xffffff) << 32, AccentTheme.composeSurface(white));
            assertEquals("the search band takes the top shade", (long) (0xff000000 | top.data & 0xffffff) << 32,
                    AccentTheme.composeSurface((long) 0xfff0f2f5 << 32));
            assertEquals("the text", text, AccentTheme.composeSurface(text));

            Settings.ACCENT_BACKGROUNDS.save(false);
            assertEquals("backgrounds off", white, AccentTheme.composeSurface(white));
        } finally {
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);
        }
    }

    /**
     * The same before any screen is styled, as Instagram builds its palettes on a start with no screen:
     * the picked color's light style is read while the app will show a light screen, and only then,
     * since a dark one's white labels over media would take it (#187).
     */
    @Test
    public void composeReadsTheAccentsLightBackgroundsBeforeAnyScreenIsStyled() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_BACKGROUNDS.save(true);
        AccentTheme.darkSurfacesForTests(null);
        AccentTheme.lightSurfacesForTests(null);
        String pkg = THEMED + ".accent.light.early";
        SharedPreferences prefs = RuntimeEnvironment.getApplication().getSharedPreferences(pkg + "_preferences", Context.MODE_PRIVATE);
        try {
            Context app = themed(pkg, (name, type) -> {
                if (type.equals("style") && name.equals("HushGramAccentBackgrounds_TEAL_light")) return android.R.style.Theme_Material_Light;
                return type.equals("attr") && name.startsWith("igds_color_") ? android.R.attr.colorBackground : 0;
            });
            long white = (long) 0xffffffff << 32;
            long black = (long) 0xff000000 << 32;
            long lightPage = (long) (0xff000000 | page(app, android.R.style.Theme_Material_Light)) << 32;
            assertTrue("a page color unlike Compose's own", lightPage != white);

            prefs.edit().putInt(AccentTheme.DARK_MODE_KEY, AccentTheme.DARK_MODE_OFF).commit();
            assertEquals("Dark mode off", lightPage, AccentTheme.composeSurface(white, app));
            assertEquals("a light screen's text", black, AccentTheme.composeSurface(black, app));
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);

            prefs.edit().putInt(AccentTheme.DARK_MODE_KEY, AccentTheme.DARK_MODE_ON).commit();
            assertEquals("a dark screen's white", white, AccentTheme.composeSurface(white, app));
        } finally {
            prefs.edit().clear().commit();
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);
        }
    }

    /**
     * Instagram's dark Compose scheme is built once from the palettes, and after a light start they hold
     * Instagram's black, since a light screen writes its text in those grays. A live switch to dark then
     * kept the Messages rows black under the accent's page (#683). The scheme's own reads take the dark
     * style's shades whichever screen shows, without keeping them for the palettes or Pure black.
     */
    @Test
    public void theDarkSchemeTakesTheAccentsDarkBackgroundsWhicheverScreenShows() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_BACKGROUNDS.save(true);
        AccentTheme.darkSurfacesForTests(null);
        AccentTheme.lightSurfacesForTests(null);
        AccentTheme.schemeSurfacesForTests();
        String pkg = THEMED + ".accent.dark.scheme";
        SharedPreferences prefs = RuntimeEnvironment.getApplication().getSharedPreferences(pkg + "_preferences", Context.MODE_PRIVATE);
        try {
            Context app = themed(pkg, (name, type) -> {
                if (type.equals("style") && name.equals("HushGramAccentBackgrounds_TEAL_dark")) return android.R.style.Theme_Material;
                return type.equals("attr") && name.startsWith("igds_color_") ? android.R.attr.colorBackground : 0;
            });
            long black = (long) 0xff000000 << 32;
            long white = (long) 0xffffffff << 32;
            long darkPage = (long) (0xff000000 | page(app, android.R.style.Theme_Material)) << 32;
            assertTrue("a page color unlike Compose's own", darkPage != black);

            prefs.edit().putInt(AccentTheme.DARK_MODE_KEY, AccentTheme.DARK_MODE_OFF).commit();
            assertEquals("the palette keeps a light screen's text", black, AccentTheme.composeSurface(black, app));
            assertEquals("Dark mode off", darkPage, AccentTheme.schemeSurface(black, true, app));
            assertEquals("a see-through black keeps its alpha", darkPage & 0x00ffffff00000000L | (long) 0x80000000 << 32,
                    AccentTheme.schemeSurface((long) 0x80000000 << 32, true, app));
            assertEquals("V2's darkest gray", darkPage, AccentTheme.schemeSurface((long) 0xff0c1014 << 32, true, app));
            assertEquals("not a dark gray", white, AccentTheme.schemeSurface(white, true, app));
            assertFalse("nothing kept for Pure black", AccentTheme.paintsSurfaces());

            prefs.edit().putInt(AccentTheme.DARK_MODE_KEY, AccentTheme.DARK_MODE_ON).commit();
            assertEquals("Dark mode on", darkPage, AccentTheme.schemeSurface(black, true, app));

            AccentTheme.darkSurfacesForTests(new int[]{0xff101820, 0xff182030, 0xff203040});
            assertEquals("a styled dark theme's page", (long) 0xff101820 << 32, AccentTheme.schemeSurface(black, true, app));
            assertEquals("a styled dark theme's raised shade", (long) 0xff182030 << 32,
                    AccentTheme.schemeSurface((long) 0xff191c1f << 32, true, app));
            assertEquals("already the accent's", (long) 0xff101820 << 32, AccentTheme.schemeSurface((long) 0xff101820 << 32, true, app));
            AccentTheme.darkSurfacesForTests(null);

            Settings.ACCENT_BACKGROUNDS.save(false);
            assertEquals("backgrounds off", black, AccentTheme.schemeSurface(black, true, app));
        } finally {
            prefs.edit().clear().commit();
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);
            AccentTheme.schemeSurfacesForTests();
        }
    }

    /**
     * The other way round: after a dark start the palettes hold Instagram's white, and the light Compose
     * scheme built from them kept the Messages rows white on the accent's light page after a live switch
     * to light. Its reads of the white page and the search gray take the light style's shades whichever
     * screen shows.
     */
    @Test
    public void theLightSchemeTakesTheAccentsLightBackgroundsWhicheverScreenShows() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_BACKGROUNDS.save(true);
        AccentTheme.darkSurfacesForTests(null);
        AccentTheme.lightSurfacesForTests(null);
        AccentTheme.schemeSurfacesForTests();
        String pkg = THEMED + ".accent.light.scheme";
        SharedPreferences prefs = RuntimeEnvironment.getApplication().getSharedPreferences(pkg + "_preferences", Context.MODE_PRIVATE);
        try {
            Context app = themed(pkg, (name, type) -> {
                if (type.equals("style") && name.equals("HushGramAccentBackgrounds_TEAL_light")) return android.R.style.Theme_Material_Light;
                return type.equals("attr") && name.startsWith("igds_color_") ? android.R.attr.colorBackground : 0;
            });
            long black = (long) 0xff000000 << 32;
            long white = (long) 0xffffffff << 32;
            long lightPage = (long) (0xff000000 | page(app, android.R.style.Theme_Material_Light)) << 32;
            assertTrue("a page color unlike Compose's own", lightPage != white);

            prefs.edit().putInt(AccentTheme.DARK_MODE_KEY, AccentTheme.DARK_MODE_ON).commit();
            assertEquals("the palette keeps a dark screen's white", white, AccentTheme.composeSurface(white, app));
            assertEquals("Dark mode on", lightPage, AccentTheme.schemeSurface(white, false, app));
            assertEquals("a see-through white keeps its alpha", lightPage & 0x00ffffff00000000L | (long) 0x80000000 << 32,
                    AccentTheme.schemeSurface((long) 0x80ffffff << 32, false, app));
            assertEquals("V2's search gray", lightPage, AccentTheme.schemeSurface((long) 0xfff3f5f7 << 32, false, app));
            assertEquals("not a light fill", black, AccentTheme.schemeSurface(black, false, app));
            assertEquals("nothing kept for the palettes", white, AccentTheme.composeSurface(white, app));

            prefs.edit().putInt(AccentTheme.DARK_MODE_KEY, AccentTheme.DARK_MODE_OFF).commit();
            assertEquals("Dark mode off", lightPage, AccentTheme.schemeSurface(white, false, app));

            AccentTheme.lightSurfacesForTests(new int[]{0xfff0f8f8, 0xffe8f0f0, 0xffe0e8e8});
            assertEquals("a styled light theme's page", (long) 0xfff0f8f8 << 32, AccentTheme.schemeSurface(white, false, app));
            assertEquals("a styled light theme's search gray", (long) 0xffe0e8e8 << 32,
                    AccentTheme.schemeSurface((long) 0xfff0f2f5 << 32, false, app));
            AccentTheme.lightSurfacesForTests(null);

            Settings.ACCENT_BACKGROUNDS.save(false);
            assertEquals("backgrounds off", white, AccentTheme.schemeSurface(white, false, app));
        } finally {
            prefs.edit().clear().commit();
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);
            AccentTheme.schemeSurfacesForTests();
        }
    }

    /** The RGB of the window background [style] gives a theme of [context]'s resources. */
    private static int page(Context context, int style) {
        Resources.Theme theme = context.getResources().newTheme();
        theme.applyStyle(style, true);
        TypedValue value = new TypedValue();
        assertTrue(theme.resolveAttribute(android.R.attr.colorBackground, value, true));
        return value.data & 0xffffff;
    }

    /**
     * Meta's own menus, the account switcher among them: its blues take the picked fill on either
     * screen, its dark grays the dark theme's shades with the accent backgrounds on, its white page and
     * wash the light theme's with Classic colors on, and its text grays stay (#187).
     */
    @Test
    public void metasMenuColorsTakeTheAccent() {
        int[] dark = {0xff101820, 0xff182030, 0xff203040};
        int[] light = {0xfffafafa, 0xfff0f0f0, 0xffe8e8e8};
        AccentTheme.darkSurfacesForTests(dark);
        AccentTheme.lightSurfacesForTests(light);
        try {
            assertEquals("the switch off", 0xff0064e0, AccentTheme.dspLight(0xff0064e0));
            assertEquals("the switch off", 0xff1f1f20, AccentTheme.dspDark(0xff1f1f20));

            Settings.ACCENT_COLOR.save(true);
            Settings.ACCENT_HUE.save(AccentHue.PINK);
            int fill = 0xff000000 | AccentHue.PINK.fill & 0xffffff;
            assertEquals(fill, AccentTheme.dspLight(0xff0064e0));
            assertEquals(fill, AccentTheme.dspDark(0xff0082fb));
            assertEquals("the blue's own alpha", 0x80000000 | fill & 0xffffff, AccentTheme.dspDark(0x800082fb));
            assertEquals("backgrounds off", 0xff1f1f20, AccentTheme.dspDark(0xff1f1f20));
            assertEquals("a light page with backgrounds off", 0xffffffff, AccentTheme.dspLight(0xffffffff));

            Settings.ACCENT_BACKGROUNDS.save(true);
            assertEquals("the menu", dark[1], AccentTheme.dspDark(0xff1f1f20));
            assertEquals("the wash", dark[2], AccentTheme.dspDark(0xff28292b));
            assertEquals("a scrim keeps its alpha", 0xb2000000 | dark[1] & 0xffffff, AccentTheme.dspDark(0xb21f1f20));
            assertEquals("the light text gray", 0xffd1d3d5, AccentTheme.dspDark(0xffd1d3d5));
            assertEquals("a dark gray on a light screen is text", 0xff28292b, AccentTheme.dspLight(0xff28292b));
            assertEquals("a light page with the backgrounds", light[0], AccentTheme.dspLight(0xffffffff));

            Settings.CLASSIC_COLORS.save(true);
            assertEquals(light[0], AccentTheme.dspLight(0xffffffff));
            assertEquals(light[2], AccentTheme.dspLight(0xfff3f4f5));
            assertEquals("the white page's share of a see-through white", 0x33000000 | light[0] & 0xffffff, AccentTheme.dspLight(0x33ffffff));

            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertEquals("paused", 0xff0064e0, AccentTheme.dspLight(0xff0064e0));
        } finally {
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);
        }
    }

    /**
     * The colors a Bloks screen gets from Instagram's server as light and dark pairs, the profile
     * dashboard card's among them: its blues take the picked color's shades, and with Text in the
     * accent color on under Icons, Prism's primary text (#0c1014 light, #f8f9f9 dark) takes the link
     * shade. With Gray text on under it, Prism's gray text (#686f78 light, #a2a9b4 dark), the card's
     * "N views in the last 30 days", takes the link shade at the gray text styles' alpha. Each stays
     * with its switch off, on the other screen or paused (#8).
     */
    @Test
    public void bloksColorsTakeTheAccent() {
        assertEquals("the switch off", 0xff4a5df9, AccentTheme.bloksLight(0xff4a5df9));
        assertEquals("the switch off", 0xff686f78, AccentTheme.bloksLight(0xff686f78));

        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.PINK);
        int fill = 0xff000000 | AccentHue.PINK.fill & 0xffffff;
        int linkOnLight = AccentHue.PINK.linkOnLight & 0xffffff;
        int linkOnDark = AccentHue.PINK.linkOnDark & 0xffffff;
        assertEquals("Prism's indigo", fill, AccentTheme.bloksLight(0xff4a5df9));
        assertEquals("the indigo's own alpha", 0x80000000 | fill & 0xffffff, AccentTheme.bloksDark(0x804a5df9));
        assertEquals("Prism's pale indigo", 0xff000000 | AccentHue.PINK.pale & 0xffffff, AccentTheme.bloksLight(0xffebf1ff));
        assertEquals("Meta's blue", fill, AccentTheme.bloksLight(0xff0064e0));
        assertEquals("text off", 0xff0c1014, AccentTheme.bloksLight(0xff0c1014));

        Settings.ACCENT_TEXT.save(true);
        assertEquals("icons off", 0xff0c1014, AccentTheme.bloksLight(0xff0c1014));
        Settings.ACCENT_ICONS.save(true);
        assertEquals(0xff000000 | linkOnLight, AccentTheme.bloksLight(0xff0c1014));
        assertEquals(0xff000000 | linkOnDark, AccentTheme.bloksDark(0xfff8f9f9));
        assertEquals("the dark text kept for a dark screen", 0xff0c1014, AccentTheme.bloksDark(0xff0c1014));
        assertEquals("gray text off", 0xff686f78, AccentTheme.bloksLight(0xff686f78));
        assertEquals("gray text off", 0xffa2a9b4, AccentTheme.bloksDark(0xffa2a9b4));

        Settings.ACCENT_SUBTEXT.save(true);
        assertEquals(0xb3000000 | linkOnLight, AccentTheme.bloksLight(0xff686f78));
        assertEquals(0xb3000000 | linkOnDark, AccentTheme.bloksDark(0xffa2a9b4));
        assertEquals("its own alpha scaled", 0x59000000 | linkOnLight, AccentTheme.bloksLight(0x80686f78));
        assertEquals("the light gray kept for a dark screen", 0xffa2a9b4, AccentTheme.bloksLight(0xffa2a9b4));
        assertEquals("the dark gray kept for a light screen", 0xff686f78, AccentTheme.bloksDark(0xff686f78));
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(AccentTheme.BLOKS));

        Settings.ACCENT_TEXT.save(false);
        assertEquals("text off with gray text on", 0xff686f78, AccentTheme.bloksLight(0xff686f78));
        Settings.ACCENT_TEXT.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", 0xff686f78, AccentTheme.bloksLight(0xff686f78));
        assertEquals("paused", 0xff4a5df9, AccentTheme.bloksLight(0xff4a5df9));
    }

    /**
     * A Bloks screen's page and card grays, white and #f0f2f5 on a light screen, #0c1014 and #25292e on
     * a dark one, take the painted shades with Backgrounds in the accent color or Classic colors on, as
     * Instagram's own screens do. See-through grays and the text grays stay (#8).
     */
    @Test
    public void bloksBackgroundsTakeThePaintedShades() {
        int[] dark = {0xff101820, 0xff182030, 0xff203040};
        int[] light = {0xfffafafa, 0xfff0f0f0, 0xffe8e8e8};
        AccentTheme.darkSurfacesForTests(dark);
        AccentTheme.lightSurfacesForTests(light);
        try {
            Settings.ACCENT_COLOR.save(true);
            Settings.ACCENT_HUE.save(AccentHue.PINK);
            assertEquals("backgrounds off", 0xfff0f2f5, AccentTheme.bloksLight(0xfff0f2f5));
            assertEquals("backgrounds off", 0xff25292e, AccentTheme.bloksDark(0xff25292e));

            Settings.ACCENT_BACKGROUNDS.save(true);
            assertEquals("the page", light[0], AccentTheme.bloksLight(0xffffffff));
            assertEquals("the card", light[2], AccentTheme.bloksLight(0xfff0f2f5));
            assertEquals("the page", dark[0], AccentTheme.bloksDark(0xff0c1014));
            assertEquals("the card", dark[2], AccentTheme.bloksDark(0xff25292e));
            assertEquals("a see-through card gray", 0x4c25292e, AccentTheme.bloksDark(0x4c25292e));
            assertEquals("a see-through black", 0x4d000000, AccentTheme.bloksDark(0x4d000000));
            assertEquals("a light screen's text", 0xff0c1014, AccentTheme.bloksLight(0xff0c1014));
            assertEquals("a gray text", 0xffa2a9b4, AccentTheme.bloksDark(0xffa2a9b4));

            Settings.ACCENT_BACKGROUNDS.save(false);
            Settings.ACCENT_COLOR.save(false);
            Settings.CLASSIC_COLORS.save(true);
            assertEquals("Classic colors alone", dark[2], AccentTheme.bloksDark(0xff25292e));
            assertEquals("Classic colors alone", light[0], AccentTheme.bloksLight(0xffffffff));
            assertEquals("no color picked", 0xff4a5df9, AccentTheme.bloksLight(0xff4a5df9));
        } finally {
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);
        }
    }

    /**
     * The account switcher's card and button outlines, Meta's #3d4f5c and #445664 on a dark screen and
     * #dde2e8 and #ccd3db on a light one, take a faint shade of the picked color with the accent
     * backgrounds on: a fifth of the way from the surface under them to the link shade. Its Add account
     * button's fill, Meta's near black on a dark screen and #f1f4f7 on a light one, takes the page and
     * the wash. A see-through near black and the same grays kept for the other screen stay (#187).
     */
    @Test
    public void metasOutlinesAndButtonFillsTakeTheAccent() {
        int[] dark = {0xff101820, 0xff182030, 0xff203040};
        int[] light = {0xfffafafa, 0xfff0f0f0, 0xffe8e8e8};
        AccentTheme.darkSurfacesForTests(dark);
        AccentTheme.lightSurfacesForTests(light);
        try {
            Settings.ACCENT_COLOR.save(true);
            Settings.ACCENT_HUE.save(AccentHue.PINK);
            assertEquals("backgrounds off", 0xff3d4f5c, AccentTheme.dspDark(0xff3d4f5c));
            assertEquals("backgrounds off", 0xffdde2e8, AccentTheme.dspLight(0xffdde2e8));
            assertEquals("backgrounds off", 0xff0a1317, AccentTheme.dspDark(0xff0a1317));

            Settings.ACCENT_BACKGROUNDS.save(true);
            int darkLine = fifthOfTheWay(dark[1], AccentHue.PINK.linkOnDark);
            int lightLine = fifthOfTheWay(light[0], AccentHue.PINK.linkOnLight);
            assertEquals("the cards' outline", darkLine, AccentTheme.dspDark(0xff3d4f5c));
            assertEquals("the button's outline", darkLine, AccentTheme.dspDark(0xff445664));
            assertEquals("an outline keeps its alpha", 0x80000000 | darkLine & 0xffffff, AccentTheme.dspDark(0x803d4f5c));
            assertEquals("the cards' outline", lightLine, AccentTheme.dspLight(0xffdde2e8));
            assertEquals("the button's outline", lightLine, AccentTheme.dspLight(0xffccd3db));
            assertEquals("Add account's fill", dark[0], AccentTheme.dspDark(0xff0a1317));
            assertEquals("Add account's fill", light[2], AccentTheme.dspLight(0xfff1f4f7));
            assertEquals("a see-through near black", 0x260a1317, AccentTheme.dspDark(0x260a1317));
            assertEquals("near black on a light screen is text", 0xff0a1317, AccentTheme.dspLight(0xff0a1317));
            assertEquals("a light outline gray on a dark screen is text", 0xffdde2e8, AccentTheme.dspDark(0xffdde2e8));
            assertEquals("a dark outline gray on a light screen", 0xff445664, AccentTheme.dspLight(0xff445664));

            Settings.ACCENT_COLOR.save(false);
            assertEquals("Accent color off", 0xff3d4f5c, AccentTheme.dspDark(0xff3d4f5c));
        } finally {
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);
        }
    }

    /** The opaque shade a fifth of the way from [from] to [to], each channel rounded. */
    private static int fifthOfTheWay(int from, int to) {
        int color = 0xff000000;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int start = from >> shift & 0xff;
            int end = to >> shift & 0xff;
            color |= Math.round(start + (end - start) / 5f) << shift;
        }
        return color;
    }

    /**
     * An opened chat's default background, a bottom layer of Instagram's page black (or white on a light
     * screen) and a strip of the header's black behind the status bar, takes the painted page shade, the
     * strip as a copy of its shape, and a chat theme of its own keeps its look (#528).
     */
    @Test
    public void aChatsPageBlackBackgroundTakesThePageShade() {
        int[] dark = {0xff101b2d, 0xff182030, 0xff203040};
        int[] light = {0xfffafafa, 0xfff0f0f0, 0xffe8e8e8};
        AccentTheme.darkSurfacesForTests(dark);
        AccentTheme.lightSurfacesForTests(light);
        try {
            LayerDrawable off = chat(0xff000000);
            AccentTheme.chatBackground(off);
            assertEquals("the switches off", List.of(0xff000000, 0xff000000), colors(off));

            Settings.CLASSIC_COLORS.save(true);
            LayerDrawable black = chat(0xff000000);
            ShapeDrawable strip = (ShapeDrawable) black.getDrawable(1);
            Drawable above = black.getDrawable(2);
            AccentTheme.chatBackground(black);
            assertEquals(List.of(dark[0], dark[0]), colors(black));
            assertEquals("the strip kept for the next chat", 0xff000000, strip.getPaint().getColor());
            // Android 9 clones the shape with the copy and later versions share it.
            assertEquals("the strip's shape", strip.getShape().getClass(), ((ShapeDrawable) black.getDrawable(1)).getShape().getClass());
            assertEquals("the chat's own layer above them", above, black.getDrawable(2));
            LayerDrawable instagramsBlack = chat(0xff0c1014);
            AccentTheme.chatBackground(instagramsBlack);
            assertEquals(List.of(dark[0], dark[0]), colors(instagramsBlack));
            LayerDrawable white = chat(0xffffffff);
            AccentTheme.chatBackground(white);
            assertEquals(List.of(light[0], light[0]), colors(white));
            for (int own : new int[] {0xff3a1f5d, 0x80000000, 0xff191c1f}) {
                LayerDrawable themed = chat(own);
                AccentTheme.chatBackground(themed);
                assertEquals("a chat theme's own color", List.of(own, own), colors(themed));
            }
            Drawable gradient = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xff000000, 0xff3a1f5d});
            LayerDrawable pictured = new LayerDrawable(new Drawable[] {gradient});
            AccentTheme.chatBackground(pictured);
            assertEquals("a gradient", gradient, pictured.getDrawable(0));
            AccentTheme.chatBackground(new ColorDrawable(0xff000000));
            AccentTheme.chatBackground(new LayerDrawable(new Drawable[0]));
            AccentTheme.chatBackground(null);

            Settings.CLASSIC_COLORS.save(false);
            Settings.ACCENT_COLOR.save(true);
            Settings.ACCENT_HUE.save(AccentHue.PINK);
            Settings.ACCENT_BACKGROUNDS.save(true);
            LayerDrawable accent = chat(0xff000000);
            AccentTheme.chatBackground(accent);
            assertEquals("the accent's backgrounds", List.of(dark[0], dark[0]), colors(accent));
            LayerDrawable lightAccent = chat(0xffffffff);
            AccentTheme.chatBackground(lightAccent);
            assertEquals("a light page with the accent's backgrounds", List.of(light[0], light[0]), colors(lightAccent));

            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            LayerDrawable paused = chat(0xff000000);
            AccentTheme.chatBackground(paused);
            assertEquals("paused", List.of(0xff000000, 0xff000000), colors(paused));
        } finally {
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);
        }
    }

    /**
     * An opened chat's header row, given the default theme's plain black or white, takes the page shade
     * after Instagram sets it, and a theme's own header color stays (#528).
     */
    @Test
    public void aChatsPageBlackHeaderTakesThePageShade() {
        int[] dark = {0xff101b2d, 0xff182030, 0xff203040};
        int[] light = {0xfffafafa, 0xfff0f0f0, 0xffe8e8e8};
        AccentTheme.darkSurfacesForTests(dark);
        AccentTheme.lightSurfacesForTests(light);
        try {
            View header = new View(RuntimeEnvironment.getApplication());
            header.setBackgroundColor(0xff000000);
            AccentTheme.chatHeader(header);
            assertEquals("the switches off", 0xff000000, ((ColorDrawable) header.getBackground()).getColor());

            Settings.CLASSIC_COLORS.save(true);
            AccentTheme.chatHeader(header);
            assertEquals(dark[0], ((ColorDrawable) header.getBackground()).getColor());
            header.setBackgroundColor(0xffffffff);
            AccentTheme.chatHeader(header);
            assertEquals(light[0], ((ColorDrawable) header.getBackground()).getColor());
            header.setBackgroundColor(0xff3a1f5d);
            AccentTheme.chatHeader(header);
            assertEquals("a chat theme's own header", 0xff3a1f5d, ((ColorDrawable) header.getBackground()).getColor());
            Drawable gradient = new GradientDrawable();
            header.setBackground(gradient);
            AccentTheme.chatHeader(header);
            assertEquals("a gradient", gradient, header.getBackground());
            AccentTheme.chatHeader(null);
        } finally {
            AccentTheme.darkSurfacesForTests(null);
            AccentTheme.lightSurfacesForTests(null);
        }
    }

    /**
     * A chat's background the way Instagram builds it: the theme's color, a strip of the header's color
     * behind the status bar, and a layer of the chat's own.
     */
    private static LayerDrawable chat(int color) {
        ShapeDrawable strip = new ShapeDrawable(new RectShape());
        strip.getPaint().setColor(color);
        return new LayerDrawable(new Drawable[] {new ColorDrawable(color), strip, new GradientDrawable()});
    }

    /** The colors of a chat's page and of its strip. */
    private static List<Integer> colors(LayerDrawable layers) {
        return List.of(((ColorDrawable) layers.getDrawable(0)).getColor(), ((ShapeDrawable) layers.getDrawable(1)).getPaint().getColor());
    }

    /** An attribute the theme doesn't hold, one holding a size or one that isn't opaque isn't a background of its own (#187). */
    @Test
    public void onlyASolidColorIsABackgroundOfItsOwn() {
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), android.R.style.Theme_Material);
        Resources.Theme theme = context.getTheme();
        assertTrue(AccentTheme.paintsItsOwnBackground(theme, android.R.attr.colorForeground));
        assertFalse("holds a size", AccentTheme.paintsItsOwnBackground(theme, android.R.attr.listPreferredItemHeight));
        assertFalse("not in the theme", AccentTheme.paintsItsOwnBackground(theme, 0x7f990099));
        assertFalse("see-through", AccentTheme.paintsItsOwnBackground(theme, android.R.attr.windowFrame));
    }

    /**
     * Home's newer header takes the icon color its theme holds for its heart and Create buttons with
     * both switches on (#8), and keeps its own with either off, paused, or no icon attribute.
     */
    @Test
    public void homesNewerHeaderTakesTheThemesIconColor() {
        Context light = new ContextThemeWrapper(themed(THEMED + ".header", (name, type) ->
                type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE) ? android.R.attr.colorForeground : 0),
                android.R.style.Theme_Material_Light);
        TypedValue held = new TypedValue();
        assertTrue(light.getTheme().resolveAttribute(android.R.attr.colorForeground, held, true));
        int own = 0xfff5f5f5;
        assertFalse("the theme's icon color differs from the header's own", held.data == own);

        assertEquals("off", own, AccentTheme.headerIcons(light, own));
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        assertEquals("icons off", own, AccentTheme.headerIcons(light, own));
        Settings.ACCENT_ICONS.save(true);
        assertEquals(held.data, AccentTheme.headerIcons(light, own));
        assertEquals("no context", own, AccentTheme.headerIcons(null, own));
        Context bare = new ContextThemeWrapper(themed(THEMED + ".header.bare", (name, type) -> 0), android.R.style.Theme_Material_Light);
        assertEquals("no icon attribute", own, AccentTheme.headerIcons(bare, own));
        assertEquals("already the icon color, not counted", held.data, AccentTheme.headerIcons(light, held.data));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", own, AccentTheme.headerIcons(light, own));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.HEADER_ICONS + " 1"));
    }

    /**
     * The theme Litho's resource resolver keeps takes the picked color's icon style with both switches
     * on, so the feed's post buttons read the accent (#724). Each theme is looked at once, one already
     * holding the style's color isn't counted, a viewer's keeps its own, a build without the styles says
     * so, and with either switch off, paused or no context nothing changes.
     */
    @Test
    public void lithosThemeTakesTheIconStyleOnce() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Ids ids = (name, type) -> {
            if (type.equals("style") && name.startsWith("HushGramAccentIcons_TEAL_")) return android.R.style.Theme_Material;
            if (type.equals("attr") && (name.equals(AccentTheme.ICON_ATTRIBUTE) || name.equals(AccentTheme.GLYPH_ATTRIBUTE))) {
                return android.R.attr.colorForeground;
            }
            return type.equals("attr") && name.equals(AccentTheme.BACKGROUND_ATTRIBUTE) ? android.R.attr.colorBackground : 0;
        };
        int accent = foreground(new ContextThemeWrapper(RuntimeEnvironment.getApplication(), android.R.style.Theme_Material));
        Context light = new ContextThemeWrapper(themed(THEMED + ".litho", ids), android.R.style.Theme_Material_Light);
        int own = foreground(light);
        assertFalse("the light theme's icon color differs from the style's", own == accent);

        AccentTheme.lithoIcons(light);
        assertEquals("icons off", own, foreground(light));
        Settings.ACCENT_ICONS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        AccentTheme.lithoIcons(light);
        assertEquals("paused", own, foreground(light));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        AccentTheme.lithoIcons(null);
        assertEquals("nothing counted yet", List.of(), HookStatus.report());

        AccentTheme.lithoIcons(light);
        assertEquals(accent, foreground(light));
        light.getTheme().applyStyle(android.R.style.Theme_Material_Light, true);
        AccentTheme.lithoIcons(light);
        assertEquals("looked at once", own, foreground(light));
        Context another = new ContextThemeWrapper(themed(THEMED + ".litho", ids), android.R.style.Theme_Material_Light);
        AccentTheme.lithoIcons(another);
        assertEquals("another tree's theme", accent, foreground(another));

        Context dark = new ContextThemeWrapper(themed(THEMED + ".litho", ids), android.R.style.Theme_Material);
        AccentTheme.lithoIcons(dark);
        assertEquals("already the dark style's color", accent, foreground(dark));
        Context viewer = new ContextThemeWrapper(themed(THEMED + ".litho.viewer", (name, type) ->
                type.equals("attr") && name.equals(AccentTheme.BACKGROUND_ATTRIBUTE) ? android.R.attr.textColorPrimary : ids.of(name, type)),
                android.R.style.Theme_Material_Light);
        AccentTheme.lithoIcons(viewer);
        assertEquals("over media", own, foreground(viewer));
        AccentTheme.lithoIcons(new ContextThemeWrapper(themed(THEMED + ".litho.missing", (name, type) -> 0),
                android.R.style.Theme_Material_Light));

        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.LITHO_ICONS + " 2"));
        assertTrue(report, report.contains(AccentTheme.ICONS_MISSING + " 1"));
    }

    /** A Litho theme that takes the icon style takes the text style in the same shade with Text in the accent color on (#187). */
    @Test
    public void lithosThemeTakesTheTextStyleWithTheIconStyle() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_ICONS.save(true);
        List<String> asked = new ArrayList<>();
        Ids ids = (name, type) -> {
            if (type.equals("style") && name.startsWith("HushGramAccentIcons_TEAL_")) return android.R.style.Theme_Material;
            if (type.equals("style") && name.startsWith("HushGramAccentText_TEAL_")) {
                asked.add(name);
                return android.R.style.TextAppearance_Small;
            }
            if (type.equals("attr") && (name.equals(AccentTheme.ICON_ATTRIBUTE) || name.equals(AccentTheme.GLYPH_ATTRIBUTE))) {
                return android.R.attr.colorForeground;
            }
            return type.equals("attr") && name.equals(AccentTheme.BACKGROUND_ATTRIBUTE) ? android.R.attr.colorBackground : 0;
        };
        AccentTheme.lithoIcons(new ContextThemeWrapper(themed(THEMED + ".litho.text", ids), android.R.style.Theme_Material_Light));
        assertEquals("text off", List.of(), asked);
        Settings.ACCENT_TEXT.save(true);
        AccentTheme.lithoIcons(new ContextThemeWrapper(themed(THEMED + ".litho.text", ids), android.R.style.Theme_Material_Light));
        assertEquals(List.of(AccentTheme.textStyle(AccentHue.TEAL, false)), asked);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.LITHO_ICONS + " 2"));
        assertTrue(report, report.contains(AccentTheme.TEXT + " 1"));
    }

    /**
     * The repost button's animation, black or white in its file, takes the icon color through an
     * SRC_IN layer once the Litho theme it loads on carries the icon style (#724), and the layer is
     * closed when it's done drawing. Off, paused, over media, on a theme without the style, for any
     * other animation or after a load that failed, it draws as Instagram's.
     */
    @Test
    public void theRepostAnimationTakesTheIconColorWhereTheThemeHasIt() {
        int repost = 0x7f120105;
        int unrepost = 0x7f120113;
        int other = 0x7f120200;
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Ids ids = (name, type) -> {
            if (type.equals("style") && name.startsWith("HushGramAccentIcons_TEAL_")) return android.R.style.Theme_Material;
            if (type.equals("attr") && (name.equals(AccentTheme.ICON_ATTRIBUTE) || name.equals(AccentTheme.GLYPH_ATTRIBUTE))) {
                return android.R.attr.colorForeground;
            }
            if (type.equals("attr") && name.equals(AccentTheme.BACKGROUND_ATTRIBUTE)) return android.R.attr.colorBackground;
            if (type.equals("raw") && name.equals("repost_light")) return repost;
            return type.equals("raw") && name.equals("unrepost_dark") ? unrepost : 0;
        };
        int accent = foreground(new ContextThemeWrapper(RuntimeEnvironment.getApplication(), android.R.style.Theme_Material));
        Context light = new ContextThemeWrapper(themed(THEMED + ".repost", ids), android.R.style.Theme_Material_Light);

        assertNull("icons off", layer(light, repost));
        Settings.ACCENT_ICONS.save(true);
        assertNull("the theme hasn't the icon style", layer(light, repost));
        AccentTheme.lithoIcons(light);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertNull("paused", layer(light, repost));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertNull("another animation", layer(light, other));
        assertNull("no context", layer(null, repost));

        PorterDuffColorFilter tint = new PorterDuffColorFilter(accent, PorterDuff.Mode.SRC_IN);
        assertEquals("repost", tint, layer(light, repost));
        assertEquals("unrepost", tint, layer(light, unrepost));
        Context dark = new ContextThemeWrapper(themed(THEMED + ".repost", ids), android.R.style.Theme_Material);
        assertEquals("a dark theme already in the dark style's color", tint, layer(dark, unrepost));
        Context viewer = new ContextThemeWrapper(themed(THEMED + ".repost.viewer", (name, type) ->
                type.equals("attr") && name.equals(AccentTheme.BACKGROUND_ATTRIBUTE) ? android.R.attr.textColorPrimary : ids.of(name, type)),
                android.R.style.Theme_Material);
        assertNull("over media", layer(viewer, repost));

        AccentTheme.repostAnimation(light, repost);
        AccentTheme.repostAnimation((Drawable) null);
        Animation late = new Animation();
        AccentTheme.repostAnimation(late);
        Layers canvas = new Layers();
        AccentTheme.repostDraw(late, canvas);
        assertNull("a load that failed leaves nothing for the next one", canvas.paint);

        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.REPOST_ICONS + " 3"));
    }

    /**
     * Loads [raw] on [context] the way the patched Keyframes loader does, draws the animation it hands
     * back, and returns the color filter of the layer it was drawn in, null when it wasn't. A layer is
     * checked to reach a quarter past the icon and to be closed again.
     */
    private static ColorFilter layer(Context context, int raw) {
        AccentTheme.repostAnimation(context, raw);
        Animation animation = new Animation();
        animation.setBounds(0, 0, 24, 24);
        AccentTheme.repostAnimation(animation);
        Layers canvas = new Layers();
        AccentTheme.repostDraw(animation, canvas);
        AccentTheme.repostDrawn(animation, canvas);
        if (canvas.paint == null) {
            assertEquals("nothing to close", -1, canvas.restoredTo);
            return null;
        }
        assertEquals(List.of(-6f, -6f, 30f, 30f), canvas.bounds);
        assertEquals("closed", canvas.saved, canvas.restoredTo);
        return canvas.paint.getColorFilter();
    }

    /** A Keyframes animation as the loader hands it back, drawing nothing here. */
    private static final class Animation extends Drawable {
        @Override public void draw(Canvas canvas) { }
        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter colorFilter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** A canvas that keeps the layer opened on it and the save count it's put back to. */
    private static final class Layers extends Canvas {
        Paint paint;
        List<Float> bounds;
        final int saved = 7;
        int restoredTo = -1;

        @Override
        public int saveLayer(float left, float top, float right, float bottom, Paint layerPaint) {
            paint = layerPaint;
            bounds = List.of(left, top, right, bottom);
            return saved;
        }

        @Override
        public void restoreToCount(int count) {
            restoredTo = count;
        }
    }

    /** The plain color [context]'s theme holds for {@code android:colorForeground}. */
    private static int foreground(Context context) {
        TypedValue value = new TypedValue();
        assertTrue(context.getTheme().resolveAttribute(android.R.attr.colorForeground, value, true));
        return value.data;
    }

    /**
     * A tab's icon told Reels' white takes the picked color's shade for a dark screen, and told the
     * dark text color Instagram resets to after Reels takes its shade for a light one, alpha kept, with
     * both switches on (#663). Either switch off or paused leaves the color as told, and a missing
     * unselected color stays missing.
     */
    @Test
    public void tabIconsTakeThePickedShadeForTheColorTheyreTold() {
        int white = 0xffffffff;
        int dark = 0xff0c1014;
        int faded = 0x99ffffff;
        assertEquals("off", white, AccentTheme.tabIcons(white));
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        assertEquals("icons off", white, AccentTheme.tabIcons(white));
        Settings.ACCENT_ICONS.save(true);

        int onDark = 0xff000000 | AccentColor.swap(0xff85a1ff, AccentHue.TEAL);
        int onLight = 0xff000000 | AccentColor.swap(0xff3143e3, AccentHue.TEAL);
        assertFalse("the two shades differ", onDark == onLight);
        assertEquals("white on the black Reels bar", onDark, AccentTheme.tabIcons(white));
        assertEquals("the text color after Reels", onLight, AccentTheme.tabIcons(dark));
        assertEquals("alpha kept", (faded & 0xff000000) | (onDark & 0xffffff), AccentTheme.tabIcons(faded));
        assertEquals("boxed", Integer.valueOf(onLight), AccentTheme.tabIcons(Integer.valueOf(dark)));
        assertNull("no unselected color", AccentTheme.tabIcons((Integer) null));
        assertEquals("already the shade, not counted", onDark, AccentTheme.tabIcons(onDark));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", white, AccentTheme.tabIcons(white));
        assertEquals("paused, boxed", Integer.valueOf(dark), AccentTheme.tabIcons(Integer.valueOf(dark)));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.TAB_ICONS + " 4"));
    }

    /**
     * A reel's button column reads Instagram's white for its counts over the video, and with Reel
     * buttons in the accent color on that white becomes the picked color's shade for a dark screen, the
     * dark text color of its look under the video the shade for a light one, alpha kept (#187). The
     * switch off, Accent color off or paused leaves the color as read, and the icons switch alone
     * doesn't reach the column.
     */
    @Test
    public void reelButtonsTakeThePickedShadeForTheColorTheColumnReads() {
        int white = 0xffffffff;
        int dark = 0xff0c1014;
        int faded = 0x99ffffff;
        Settings.ACCENT_REELS.save(true);
        assertEquals("accent off", white, AccentTheme.reelButtons(white));
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_REELS.save(false);
        Settings.ACCENT_ICONS.save(true);
        assertEquals("reel buttons off", white, AccentTheme.reelButtons(white));
        Settings.ACCENT_REELS.save(true);

        int onDark = 0xff000000 | AccentColor.swap(0xff85a1ff, AccentHue.TEAL);
        int onLight = 0xff000000 | AccentColor.swap(0xff3143e3, AccentHue.TEAL);
        assertEquals("white over the video", onDark, AccentTheme.reelButtons(white));
        assertEquals("the text color under the video", onLight, AccentTheme.reelButtons(dark));
        assertEquals("alpha kept", (faded & 0xff000000) | (onDark & 0xffffff), AccentTheme.reelButtons(faded));
        assertEquals("already the shade, not counted", onDark, AccentTheme.reelButtons(onDark));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", white, AccentTheme.reelButtons(white));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.REEL_BUTTONS + " 3"));
    }

    /**
     * Over the video the column builds no filter for its icons, so they draw the white they're made in.
     * With Reel buttons in the accent color on it gets one that multiplies by the picked color's shade
     * for a dark screen: white turns into that shade, black stays black and a see-through pixel stays
     * see-through, and every icon shares it until the color changes (#187). A filter Instagram built is
     * kept, and the switch off or paused leaves none.
     */
    @Test
    public void reelIconsTakeAFilterOfThePickedShadeOverTheVideo() {
        ColorFilter own = new PorterDuffColorFilter(0xff123456, PorterDuff.Mode.SRC_IN);
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        assertNull("reel buttons off", AccentTheme.reelButtons((ColorFilter) null));
        Settings.ACCENT_REELS.save(true);
        assertTrue("Instagram's own kept", own == AccentTheme.reelButtons(own));

        ColorFilter teal = AccentTheme.reelButtons((ColorFilter) null);
        int shade = AccentColor.swap(0xff85a1ff, AccentHue.TEAL);
        assertTrue("a multiplying filter", teal instanceof android.graphics.LightingColorFilter);
        assertEquals("by the shade", shade & 0xffffff, ((android.graphics.LightingColorFilter) teal).getColorMultiply());
        assertEquals("adding nothing", 0, ((android.graphics.LightingColorFilter) teal).getColorAdd());
        assertTrue("shared", teal == AccentTheme.reelButtons((ColorFilter) null));
        Settings.ACCENT_HUE.save(AccentHue.ORANGE);
        ColorFilter orange = AccentTheme.reelButtons((ColorFilter) null);
        assertEquals("a new one for a new color", AccentColor.swap(0xff85a1ff, AccentHue.ORANGE) & 0xffffff,
                ((android.graphics.LightingColorFilter) orange).getColorMultiply());

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertNull("paused", AccentTheme.reelButtons((ColorFilter) null));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.REEL_BUTTONS + " 3"));
    }

    /**
     * A reel's author name and caption are drawn in the white Instagram reads for text over the video,
     * and with Reel names and captions in the accent color on that white becomes the picked color's
     * shade for a dark screen, the dark text color the shade for a light one, alpha kept (#1005). The
     * switch off, Accent color off or paused leaves the color as read, and Reel buttons alone doesn't
     * reach the text.
     */
    @Test
    public void reelTextTakesThePickedShadeForTheColorItReads() {
        int white = 0xffffffff;
        int dark = 0xff0c1014;
        int faded = 0xb3ffffff;
        Settings.ACCENT_REEL_TEXT.save(true);
        assertEquals("accent off", white, AccentTheme.reelText(white));
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_REEL_TEXT.save(false);
        Settings.ACCENT_REELS.save(true);
        assertEquals("reel text off", white, AccentTheme.reelText(white));
        Settings.ACCENT_REEL_TEXT.save(true);

        int onDark = 0xff000000 | AccentColor.swap(0xff85a1ff, AccentHue.TEAL);
        int onLight = 0xff000000 | AccentColor.swap(0xff3143e3, AccentHue.TEAL);
        assertEquals("white over the video", onDark, AccentTheme.reelText(white));
        assertEquals("the text color under the video", onLight, AccentTheme.reelText(dark));
        assertEquals("alpha kept", (faded & 0xff000000) | (onDark & 0xffffff), AccentTheme.reelText(faded));
        assertEquals("already the shade, not counted", onDark, AccentTheme.reelText(onDark));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", white, AccentTheme.reelText(white));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.REEL_TEXT + " 3"));
    }

    /**
     * A screen's top bar and a profile's tabs are told Instagram's text and icon color, or a gray for a
     * tab you aren't on, and with Icons in the accent color on that becomes the picked color's shade for
     * a dark screen when it reads light and for a light one when it reads dark (#187). The gray keeps
     * 60% of its alpha, so the tab you're on stands out. A color of its own and a see-through one stay,
     * and the switch off, Accent color off or paused leaves every color as told.
     */
    @Test
    public void topBarIconsAndProfileTabsTakeThePickedShade() {
        int white = 0xfff5f5f5;
        int dark = 0xff0c1014;
        int grayOnDark = 0xffa8a8a8;
        int grayOnLight = 0xff737373;
        int red = 0xffff3040;
        assertEquals("off", white, AccentTheme.barIcons(white));
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        assertEquals("icons off", white, AccentTheme.barIcons(white));
        Settings.ACCENT_ICONS.save(true);

        int onDark = 0xff000000 | AccentColor.swap(0xff85a1ff, AccentHue.TEAL);
        int onLight = 0xff000000 | AccentColor.swap(0xff3143e3, AccentHue.TEAL);
        assertEquals("white on a dark screen", onDark, AccentTheme.barIcons(white));
        assertEquals("near black on a light screen", onLight, AccentTheme.barIcons(dark));
        assertEquals("a tab you aren't on, dark", 0x99000000 | (onDark & 0xffffff), AccentTheme.barIcons(grayOnDark));
        assertEquals("a tab you aren't on, light", 0x99000000 | (onLight & 0xffffff), AccentTheme.barIcons(grayOnLight));
        assertEquals("the bookmark's own alpha kept", 0xb3000000 | (onDark & 0xffffff), AccentTheme.barIcons(0xb3ffffff));
        assertEquals("a red of its own stays", red, AccentTheme.barIcons(red));
        assertEquals("see-through stays", 0, AccentTheme.barIcons(0));
        assertEquals("already the shade, not counted", onDark, AccentTheme.barIcons(onDark));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", white, AccentTheme.barIcons(white));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.BAR_ICONS + " 5"));
    }

    /**
     * A chat composer's voice, gallery, sticker and + buttons are told the chat theme's white or black,
     * and with Icons in the accent color on they take the picked color's shade the way a top bar's icons
     * do (#187). The camera button on its own accent circle, another view's button, a view with no id,
     * a framework id or a name the app doesn't have keep what they're told, as do a red, see-through, a
     * shade already picked, the switch off and a pause.
     */
    @Test
    public void aChatComposersButtonsTakeThePickedShade() throws Exception {
        java.lang.reflect.Method hook = AccentTheme.class.getMethod("composerIcon", View.class, int.class);
        Context app = RuntimeEnvironment.getApplication();
        Map<Integer, String> names = new HashMap<>();
        names.put(0x7f0e0001, "row_thread_composer_voice");
        names.put(0x7f0e0002, "row_thread_composer_button_gallery");
        names.put(0x7f0e0003, "row_thread_composer_button_sticker");
        names.put(0x7f0e0004, "row_thread_composer_button_overflow");
        names.put(0x7f0e0005, "row_thread_composer_button_overflow_left_aligned");
        names.put(0x7f0e0006, "row_thread_composer_button_camera");
        names.put(0x7f0e0007, "thread_header_button");
        names.put(0x01020001, "row_thread_composer_voice");
        Resources resources = new Resources(app.getAssets(), app.getResources().getDisplayMetrics(), app.getResources().getConfiguration()) {
            @Override
            public String getResourceEntryName(int id) {
                String name = names.get(id);
                if (name == null) throw new NotFoundException("no name for " + Integer.toHexString(id));
                return name;
            }
        };
        Context context = new ContextWrapper(app) {
            @Override
            public Resources getResources() {
                return resources;
            }
        };
        ColorButton voice = new ColorButton(context, 0x7f0e0001, hook);
        int white = 0xffffffff;
        int black = 0xff000000;
        voice.setNormalColor(white);
        assertEquals("off", white, voice.normal);
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        voice.setNormalColor(white);
        assertEquals("icons off", white, voice.normal);
        Settings.ACCENT_ICONS.save(true);

        int onDark = 0xff000000 | AccentColor.swap(0xff85a1ff, AccentHue.TEAL);
        int onLight = 0xff000000 | AccentColor.swap(0xff3143e3, AccentHue.TEAL);
        voice.setNormalColor(white);
        voice.setActiveColor(white);
        assertEquals("the voice button", onDark, voice.normal);
        assertEquals("the voice button, pressed", onDark, voice.active);
        for (int id = 0x7f0e0002; id <= 0x7f0e0005; id++) {
            ColorButton button = new ColorButton(context, id, hook);
            button.setNormalColor(white);
            assertEquals(names.get(id), onDark, button.normal);
        }
        ColorButton sticker = new ColorButton(context, 0x7f0e0003, hook);
        sticker.setNormalColor(black);
        assertEquals("black on a light chat", onLight, sticker.normal);

        for (int id : new int[] {0x7f0e0006, 0x7f0e0007, View.NO_ID, 0x01020001, 0x7f0e0009}) {
            ColorButton other = new ColorButton(context, id, hook);
            other.setNormalColor(white);
            assertEquals("kept: " + Integer.toHexString(id), white, other.normal);
        }
        voice.setNormalColor(0xffff3040);
        assertEquals("a red of its own", 0xffff3040, voice.normal);
        voice.setNormalColor(0);
        assertEquals("see-through", 0, voice.normal);
        voice.setNormalColor(onDark);
        assertEquals("already the shade", onDark, voice.normal);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        voice.setNormalColor(white);
        assertEquals("paused", white, voice.normal);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.ACCENT_ICONS.save(false);
        voice.setNormalColor(white);
        assertEquals("icons off again", white, voice.normal);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.BAR_ICONS + " 7"));
    }

    /** A tab icon view whose color setters hand their color to the composer hook first, as the patched view's do. */
    private static final class ColorButton extends ImageView {
        private final java.lang.reflect.Method hook;
        int normal;
        int active;

        ColorButton(Context context, int id, java.lang.reflect.Method hook) {
            super(context);
            this.hook = hook;
            setId(id);
        }

        void setNormalColor(int color) throws Exception {
            normal = (int) hook.invoke(null, this, color);
        }

        void setActiveColor(int color) throws Exception {
            active = (int) hook.invoke(null, this, color);
        }
    }

    /**
     * A story's like, comment and share icons are tinted white over the story, and with Icons in the
     * accent color on each white in the tint takes the picked color's link shade for a dark screen,
     * keeping its alpha (#187). No tint (a liked heart), a red, a dark color, the switch off and a pause
     * answer null, which leaves the icon as it is.
     */
    @Test
    public void storyButtonsTakeThePickedShade() {
        int[][] states = {{android.R.attr.state_selected}, {-android.R.attr.state_enabled}, {}};
        ColorStateList white = new ColorStateList(states, new int[] {0xffffffff, 0x4dffffff, 0xfff5f5f5});
        assertNull("off", AccentTheme.storyButton(white));
        assertFalse(AccentTheme.storyButtonsOn());
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        assertNull("icons off", AccentTheme.storyButton(white));
        assertFalse(AccentTheme.storyButtonsOn());
        Settings.ACCENT_ICONS.save(true);
        assertTrue(AccentTheme.storyButtonsOn());

        int shade = AccentColor.swap(0xff85a1ff, AccentHue.TEAL) & 0xffffff;
        ColorStateList tinted = AccentTheme.storyButton(white);
        assertEquals("the white it's drawn in", 0xff000000 | shade, tinted.getDefaultColor());
        assertEquals("selected", 0xff000000 | shade,
                tinted.getColorForState(new int[] {android.R.attr.state_selected, android.R.attr.state_enabled}, 0));
        assertEquals("disabled keeps its alpha", 0x4d000000 | shade, tinted.getColorForState(new int[0], 0));
        assertNull("no tint, a liked heart", AccentTheme.storyButton(null));
        assertNull("a red of its own", AccentTheme.storyButton(ColorStateList.valueOf(0xffff3040)));
        assertNull("a dark color", AccentTheme.storyButton(ColorStateList.valueOf(0xff0c1014)));
        assertNull("see-through", AccentTheme.storyButton(ColorStateList.valueOf(0x00ffffff)));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertNull("paused", AccentTheme.storyButton(white));
        assertFalse(AccentTheme.storyButtonsOn());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.STORY_BUTTONS + " 1"));
    }

    /**
     * A Compose search bar's search icon takes the picked shade with Icons in the accent color on,
     * whether its color is handed over as it's read or Compose's icon wrapper reads the default one
     * for it, which only the icon named right before takes; every other icon the wrapper draws keeps
     * its color (#187). A color in another space, a red, the switch off and a pause keep theirs.
     */
    @Test
    public void searchBarIconsTakeThePickedShade() {
        AccentTheme.searchIconForTests();
        long gray = (long) 0xffa8a8a8 << 32;
        long white = (long) 0xfff5f5f5 << 32;
        assertEquals("off", gray, AccentTheme.searchIcon(gray));
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        assertEquals("icons off", gray, AccentTheme.searchIcon(gray));
        Settings.ACCENT_ICONS.save(true);

        assertEquals("the gray, dimmer", (long) AccentTheme.barIcons(0xffa8a8a8) << 32, AccentTheme.searchIcon(gray));
        assertEquals("a white", (long) AccentTheme.barIcons(0xfff5f5f5) << 32, AccentTheme.searchIcon(white));
        assertTrue("a shade of its own", AccentTheme.searchIcon(white) != white);
        long red = (long) 0xffff3040 << 32;
        assertEquals("a red of its own", red, AccentTheme.searchIcon(red));
        long otherSpace = white | 0x12L;
        assertEquals("another color space", otherSpace, AccentTheme.searchIcon(otherSpace));

        assertEquals("any other icon keeps the default", white, AccentTheme.defaultIcon(white));
        AccentTheme.searchIconNext();
        assertEquals("the search icon named", AccentTheme.searchIcon(white), AccentTheme.defaultIcon(white));
        assertEquals("and only that one", white, AccentTheme.defaultIcon(white));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", gray, AccentTheme.searchIcon(gray));
        AccentTheme.searchIconNext();
        assertEquals("paused, named", white, AccentTheme.defaultIcon(white));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.SEARCH_ICONS + " 5"));
    }

    /**
     * The top bar's filter maker and its back arrow's setColorFilter(int) go through the extension,
     * which gives them Instagram's own SRC_ATOP filter of the color with Icons in the accent color off,
     * and of the picked shade with it on, one filter kept per color (#187).
     */
    @Test
    public void theTopBarsFiltersAndBackArrowTakeThePickedShade() {
        int white = 0xfff5f5f5;
        ColorFilter own = AccentTheme.barIconFilter(white);
        assertTrue("Instagram's filter with the switch off", atop(white, own));
        assertTrue("kept per color", own == AccentTheme.barIconFilter(white));
        android.widget.ImageView back = new android.widget.ImageView(RuntimeEnvironment.getApplication());
        AccentTheme.setBarIconColor(back, white);
        assertTrue("the back arrow as Instagram tints it", atop(white, back.getColorFilter()));

        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_ICONS.save(true);
        int onDark = 0xff000000 | AccentColor.swap(0xff85a1ff, AccentHue.TEAL);
        ColorFilter teal = AccentTheme.barIconFilter(white);
        assertTrue("the picked shade's filter", atop(onDark, teal));
        assertTrue("shared", teal == AccentTheme.barIconFilter(white));
        AccentTheme.setBarIconColor(back, white);
        assertTrue("the back arrow in the picked shade", atop(onDark, back.getColorFilter()));
    }

    /** Whether [filter] is a SRC_ATOP PorterDuffColorFilter of [color], as the top bar's maker makes. */
    private static boolean atop(int color, ColorFilter filter) {
        return filters(color, PorterDuff.Mode.SRC_ATOP, filter);
    }

    /** Whether [filter] is a PorterDuffColorFilter of [color] in [mode], read through its hidden getters. */
    private static boolean filters(int color, PorterDuff.Mode mode, ColorFilter filter) {
        if (!(filter instanceof PorterDuffColorFilter)) return false;
        try {
            Object held = PorterDuffColorFilter.class.getMethod("getColor").invoke(filter);
            Object kind = PorterDuffColorFilter.class.getMethod("getMode").invoke(filter);
            return Integer.valueOf(color).equals(held) && mode == kind;
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    /**
     * The Search tab's Saved bookmark takes the icon color its theme holds with Icons in the accent color
     * on, laid over the color its drawable carries (#187). Off, or a theme with no icon color, leaves it.
     */
    @Test
    public void theSearchTabsSavedBookmarkTakesTheThemesIconColor() {
        Context light = new ContextThemeWrapper(themed(THEMED + ".search", (name, type) ->
                type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE) ? android.R.attr.colorForeground : 0),
                android.R.style.Theme_Material_Light);
        TypedValue held = new TypedValue();
        assertTrue(light.getTheme().resolveAttribute(android.R.attr.colorForeground, held, true));
        android.widget.ImageView bookmark = new android.widget.ImageView(light);
        AccentTheme.searchSaved(bookmark);
        assertNull("off", bookmark.getColorFilter());
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_ICONS.save(true);
        AccentTheme.searchSaved(bookmark);
        assertTrue("the theme's icon color", filters(held.data, PorterDuff.Mode.SRC_IN, bookmark.getColorFilter()));
        android.widget.ImageView bare = new android.widget.ImageView(
                new ContextThemeWrapper(themed(THEMED + ".search.bare", (name, type) -> 0), android.R.style.Theme_Material_Light));
        AccentTheme.searchSaved(bare);
        assertNull("no icon attribute", bare.getColorFilter());
        AccentTheme.searchSaved(null);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.BAR_ICONS + " 1"));
    }

    /**
     * An icon tinted with Instagram's text color, a follow list's sort arrows or the comment composer's
     * GIF button, takes the icon color its theme holds with Icons in the accent color on, each state
     * keeping its alpha, and other colors stay (#187). The same goes for one color and for a tab strip's
     * line, whose 0 stays 0. Off, or a theme holding one color for both, leaves them.
     */
    @Test
    public void iconsInTheTextColorTakeTheThemesIconColor() {
        Context light = new ContextThemeWrapper(themed(THEMED + ".texticons", (name, type) -> {
            if (!type.equals("attr")) return 0;
            if (name.equals(AccentTheme.ICON_ATTRIBUTE)) return android.R.attr.colorForeground;
            return name.equals(AccentTheme.TEXT_ICON_ATTRIBUTE) ? android.R.attr.colorAccent : 0;
        }), android.R.style.Theme_Material_Light);
        TypedValue icon = new TypedValue();
        assertTrue(light.getTheme().resolveAttribute(android.R.attr.colorForeground, icon, true));
        TypedValue text = new TypedValue();
        assertTrue(light.getTheme().resolveAttribute(android.R.attr.colorAccent, text, true));
        int textColor = text.data;
        int iconRgb = icon.data & 0xffffff;
        assertTrue("two colors to tell apart", (textColor & 0xffffff) != iconRgb && textColor >>> 24 == 0xff && icon.data >>> 24 == 0xff);
        int other = 0xff123456;
        int[][] states = {{android.R.attr.state_pressed}, {android.R.attr.state_enabled}, {}};
        int[] pressed = {android.R.attr.state_pressed};
        int[] enabled = {android.R.attr.state_enabled};
        android.widget.ImageView arrows = new android.widget.ImageView(light);
        arrows.setImageTintList(new ColorStateList(states, new int[] {0x80000000 | (textColor & 0xffffff), textColor, other}));
        AccentColor.image(arrows);
        assertEquals("off", textColor, arrows.getImageTintList().getColorForState(enabled, 0));
        assertEquals("off", textColor, AccentTheme.textIcon(light, textColor));
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_ICONS.save(true);

        AccentColor.image(arrows);

        ColorStateList tint = arrows.getImageTintList();
        assertEquals("the pressed state's alpha kept", 0x80000000 | iconRgb, tint.getColorForState(pressed, 0));
        assertEquals("the icon color", 0xff000000 | iconRgb, tint.getColorForState(enabled, 0));
        assertEquals("another color stays", other, tint.getColorForState(new int[0], 0));
        assertEquals("one color", 0xff000000 | iconRgb, AccentTheme.textIcon(light, textColor));
        assertEquals("one color with its alpha", 0x33000000 | iconRgb, AccentTheme.textIcon(light, 0x33000000 | (textColor & 0xffffff)));
        assertEquals("another color", other, AccentTheme.textIcon(light, other));
        View strip = new View(light);
        assertEquals("a tab strip's line", 0xff000000 | iconRgb, AccentTheme.tabIndicator(strip, textColor));
        assertEquals("a line with no color of its own", 0, AccentTheme.tabIndicator(strip, 0));
        android.widget.ImageView plain = new android.widget.ImageView(light);
        AccentTheme.textIcons(plain);
        assertNull("no tint", plain.getImageTintList());

        Context same = new ContextThemeWrapper(themed(THEMED + ".texticons.same", (name, type) -> type.equals("attr")
                && (name.equals(AccentTheme.ICON_ATTRIBUTE) || name.equals(AccentTheme.TEXT_ICON_ATTRIBUTE)) ? android.R.attr.colorForeground : 0),
                android.R.style.Theme_Material_Light);
        android.widget.ImageView kept = new android.widget.ImageView(same);
        kept.setImageTintList(ColorStateList.valueOf(icon.data));
        AccentTheme.textIcons(kept);
        assertEquals("one color for both", icon.data, kept.getImageTintList().getDefaultColor());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.TEXT_ICONS));
    }

    /**
     * A menu row's icon, a reel's three-dot menu among them, is given the icon color its theme holds in
     * place of Instagram's text color with Icons in the accent color on, and any other color, a red
     * row's included, as it was told (#187). Off, it's given the color it was told. A missing icon
     * throws as Instagram's own call would.
     */
    @Test
    public void menuIconsInTheTextColorTakeTheThemesIconColor() {
        Context light = new ContextThemeWrapper(themed(THEMED + ".menuicons", (name, type) -> {
            if (!type.equals("attr")) return 0;
            if (name.equals(AccentTheme.ICON_ATTRIBUTE)) return android.R.attr.colorForeground;
            return name.equals(AccentTheme.TEXT_ICON_ATTRIBUTE) ? android.R.attr.colorAccent : 0;
        }), android.R.style.Theme_Material_Light);
        TypedValue icon = new TypedValue();
        assertTrue(light.getTheme().resolveAttribute(android.R.attr.colorForeground, icon, true));
        TypedValue text = new TypedValue();
        assertTrue(light.getTheme().resolveAttribute(android.R.attr.colorAccent, text, true));
        int textColor = text.data;
        int iconColor = 0xff000000 | icon.data;
        assertTrue("two colors to tell apart", (textColor & 0xffffff) != (iconColor & 0xffffff));
        int red = 0xffed4956;
        android.widget.ImageView row = new android.widget.ImageView(light);
        AccentTheme.menuIcon(row, textColor);
        assertTrue("off", atop(textColor, row.getColorFilter()));

        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_ICONS.save(true);
        AccentTheme.menuIcon(row, textColor);
        assertTrue("the icon color", atop(iconColor, row.getColorFilter()));
        AccentTheme.menuIcon(row, red);
        assertTrue("a red row stays red", atop(red, row.getColorFilter()));
        org.junit.Assert.assertThrows(NullPointerException.class, () -> AccentTheme.menuIcon(null, textColor));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.TEXT_ICONS));
    }

    /**
     * Instagram's prism chips, the filters under a search among them (#187): with Filters in the accent
     * color on, the fill their background reads comes back as Saved's filters' look, the one you're on
     * filled with the picked color, a pressed one keeping Instagram's color and the others clear, their
     * outline the link shade for the screen, and the labels follow, the link shade or a color that reads
     * on the fill once it's the one you're on. The switch off, paused or nothing to give answer
     * Instagram's own and leave the labels.
     */
    @Test
    public void prismChipsTakeThePickedColorWithTheFiltersSwitch() {
        Ids ids = (name, type) -> type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE) ? android.R.attr.colorForeground : 0;
        Context light = new ContextThemeWrapper(themed(THEMED + ".prism", ids), android.R.style.Theme_Material_Light);
        int gray = 0xff737373;
        int[] selected = {android.R.attr.state_selected};
        int[] pressed = {android.R.attr.state_pressed};
        ColorStateList stock = new ColorStateList(new int[][] {selected, pressed, {}}, new int[] {0xff111111, 0xff222222, 0xff333333});
        android.widget.LinearLayout chip = chip(light, gray);
        android.widget.TextView label = (android.widget.TextView) chip.getChildAt(0);
        android.widget.TextView inner = (android.widget.TextView) ((android.view.ViewGroup) chip.getChildAt(1)).getChildAt(0);
        assertSame("off", stock, AccentTheme.prismFill(light, stock));
        assertEquals("off", gray, AccentTheme.prismStroke(light, gray));
        AccentTheme.prismChip(chip);
        assertEquals("off", gray, label.getCurrentTextColor());
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        assertSame("the filters' switch off", stock, AccentTheme.prismFill(light, stock));
        assertEquals("the filters' switch off", gray, AccentTheme.prismStroke(light, gray));
        AccentTheme.prismChip(chip);
        assertEquals("the filters' switch off", gray, label.getCurrentTextColor());
        Settings.ACCENT_PILLS.save(true);

        int onLight = 0xff000000 | AccentColor.swap(0xff3143e3, AccentHue.TEAL);
        int fill = 0xff000000 | AccentColor.swap(0xff4a5df9, AccentHue.TEAL);
        int onFill = AccentTheme.readsLight(fill) ? 0xff000000 : 0xffffffff;
        ColorStateList fills = AccentTheme.prismFill(light, stock);
        assertEquals("the one you're on filled", fill, fills.getColorForState(selected, 1));
        assertEquals("a pressed one keeps Instagram's", 0xff222222, fills.getColorForState(pressed, 1));
        assertEquals("the others clear", 0, fills.getColorForState(new int[0], 1));
        assertEquals("the outline", onLight, AccentTheme.prismStroke(light, gray));
        AccentTheme.prismChip(chip);
        assertEquals("the others' label", onLight, label.getCurrentTextColor());
        assertEquals("a label further in", onLight, inner.getCurrentTextColor());
        label.setSelected(true);
        assertEquals("the selected label reads on the fill", onFill, label.getCurrentTextColor());

        Context dark = new ContextThemeWrapper(themed(THEMED + ".prism", ids), android.R.style.Theme_Material);
        int onDark = 0xff000000 | AccentColor.swap(0xff85a1ff, AccentHue.TEAL);
        assertEquals("the dark screen's outline", onDark, AccentTheme.prismStroke(dark, gray));
        android.widget.LinearLayout night = chip(dark, gray);
        AccentTheme.prismChip(night);
        assertEquals("the dark screen's label", onDark, ((android.widget.TextView) night.getChildAt(0)).getCurrentTextColor());

        assertSame("no context", stock, AccentTheme.prismFill(null, stock));
        assertNull("nothing to give", AccentTheme.prismFill(light, null));
        assertEquals("no context", gray, AccentTheme.prismStroke(null, gray));
        AccentTheme.prismChip(null);
        AccentTheme.prismChip(new View(light));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        android.widget.LinearLayout paused = chip(light, gray);
        assertSame("paused", stock, AccentTheme.prismFill(light, stock));
        assertEquals("paused", gray, AccentTheme.prismStroke(light, gray));
        AccentTheme.prismChip(paused);
        assertEquals("paused", gray, ((android.widget.TextView) paused.getChildAt(0)).getCurrentTextColor());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.PRISM_CHIPS));
    }

    /** A prism chip as Instagram builds one: a label in [color], and another inside a frame. */
    private static android.widget.LinearLayout chip(Context context, int color) {
        android.widget.LinearLayout chip = new android.widget.LinearLayout(context);
        chip.addView(filter(context, color));
        android.widget.FrameLayout frame = new android.widget.FrameLayout(context);
        frame.addView(filter(context, color));
        chip.addView(frame);
        return chip;
    }

    /**
     * Saved's filters (#187): with Filters in the accent color on, their background comes back as two
     * pills in the picked color, the others bordered in its link shade for the screen and the one you're
     * on filled, and the title follows the tab: the link shade, or a color that reads on the fill once
     * it's the one you're on. Another background, the switch off or paused answer Instagram's own and
     * leave the title as it was.
     */
    @Test
    public void savedsFiltersTakeThePickedColorWithTheirSwitch() {
        int tabs = 0x7f081a36;
        Ids ids = (name, type) -> {
            if (type.equals("drawable") && name.equals(AccentTheme.SAVED_TAB)) return tabs;
            return type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE) ? android.R.attr.colorForeground : 0;
        };
        Context light = new ContextThemeWrapper(themed(THEMED + ".filters", ids), android.R.style.Theme_Material_Light);
        int gray = 0xff737373;
        Drawable stock = new ColorDrawable(0xff222222);
        android.widget.TextView tab = filter(light, gray);
        assertSame("off", stock, AccentTheme.savedFilter(stock, tab, tabs));
        assertEquals("off", gray, tab.getCurrentTextColor());
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        assertSame("the filters' switch off", stock, AccentTheme.savedFilter(stock, tab, tabs));
        assertEquals("the filters' switch off", gray, tab.getCurrentTextColor());
        Settings.ACCENT_PILLS.save(true);

        float density = light.getResources().getDisplayMetrics().density;
        int onLight = 0xff000000 | AccentColor.swap(0xff3143e3, AccentHue.TEAL);
        int fill = 0xff000000 | AccentColor.swap(0xff4a5df9, AccentHue.TEAL);
        int onFill = AccentTheme.readsLight(fill) ? 0xff000000 : 0xffffffff;
        Drawable pills = AccentTheme.savedFilter(stock, tab, tabs);
        assertTrue("a pill for each state", pills instanceof android.graphics.drawable.StateListDrawable);
        GradientDrawable others = pill(pills, new int[0]);
        assertEquals("the others' border", onLight, shadow(others).getStrokeColor());
        assertEquals("Instagram's border width", Math.max(1, Math.round(AccentTheme.PILL_STROKE_DP * density)), shadow(others).getStrokeWidth());
        assertEquals("round at their height", AccentTheme.CHIP_RADIUS_DP * density, others.getCornerRadius(), 0.01f);
        GradientDrawable picked = pill(pills, new int[] {android.R.attr.state_selected});
        assertEquals("the selected fill", fill, shadow(picked).getLastSetColor());
        assertEquals("round too", AccentTheme.CHIP_RADIUS_DP * density, picked.getCornerRadius(), 0.01f);
        assertEquals("the others' title", onLight, tab.getCurrentTextColor());
        tab.setSelected(true);
        assertEquals("the selected title reads on the fill", onFill, tab.getCurrentTextColor());

        Context dark = new ContextThemeWrapper(themed(THEMED + ".filters", ids), android.R.style.Theme_Material);
        android.widget.TextView night = filter(dark, gray);
        int onDark = 0xff000000 | AccentColor.swap(0xff85a1ff, AccentHue.TEAL);
        assertEquals("the dark screen's border", onDark, shadow(pill(AccentTheme.savedFilter(stock, night, tabs), new int[0])).getStrokeColor());
        assertEquals("the dark screen's title", onDark, night.getCurrentTextColor());

        android.widget.TextView other = filter(light, gray);
        assertSame("another background", stock, AccentTheme.savedFilter(stock, other, 0x7f080001));
        assertEquals("another background", gray, other.getCurrentTextColor());
        assertSame("no tab", stock, AccentTheme.savedFilter(stock, null, tabs));
        assertNull("nothing to give", AccentTheme.savedFilter(null, filter(light, gray), tabs));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        android.widget.TextView paused = filter(light, gray);
        assertSame("paused", stock, AccentTheme.savedFilter(stock, paused, tabs));
        assertEquals("paused", gray, paused.getCurrentTextColor());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.PILLS + " 2"));
    }

    /**
     * The chip with only an icon before Explore's chips is outlined in the gray its prism chips read, and
     * with Filters in the accent color on each shape of its background, every state and through a
     * wrapper too, takes the outline the chips beside it get at Instagram's width for it (#187). The
     * switch off, a pause or a background with no shape leaves it as it is.
     */
    @Test
    public void exploresIconChipTakesTheChipsOutline() {
        Ids ids = (name, type) -> {
            if (type.equals("dimen") && name.equals(AccentTheme.PILL_BORDER)) return android.R.dimen.app_icon_size;
            return type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE) ? android.R.attr.colorForeground : 0;
        };
        Context dark = new ContextThemeWrapper(themed(THEMED + ".explore", ids), android.R.style.Theme_Material);
        int gray = 0xff363636;
        View pill = new View(dark);
        pill.setBackground(outlined(gray));
        AccentTheme.explorePill(pill);
        assertEquals("off", gray, shadow(pill(pill.getBackground(), new int[0])).getStrokeColor());
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        AccentTheme.explorePill(pill);
        assertEquals("the filters' switch off", gray, shadow(pill(pill.getBackground(), new int[0])).getStrokeColor());
        Settings.ACCENT_PILLS.save(true);

        int onDark = 0xff000000 | AccentColor.swap(0xff85a1ff, AccentHue.TEAL);
        int width = dark.getResources().getDimensionPixelSize(android.R.dimen.app_icon_size);
        AccentTheme.explorePill(pill);
        GradientDrawable rest = pill(pill.getBackground(), new int[0]);
        assertEquals("the chips' outline", onDark, shadow(rest).getStrokeColor());
        assertEquals("Instagram's width", width, shadow(rest).getStrokeWidth());
        assertEquals("pressed too", onDark, shadow(pill(pill.getBackground(), new int[] {android.R.attr.state_pressed})).getStrokeColor());

        View wrapped = new View(dark);
        wrapped.setBackground(new android.graphics.drawable.InsetDrawable(outlined(gray), 2));
        AccentTheme.explorePill(wrapped);
        Drawable inner = ((android.graphics.drawable.InsetDrawable) wrapped.getBackground()).getDrawable();
        assertEquals("through a wrapper", onDark, shadow(pill(inner, new int[0])).getStrokeColor());
        Drawable flat = new ColorDrawable(gray);
        View plain = new View(dark);
        plain.setBackground(flat);
        AccentTheme.explorePill(plain);
        assertSame("no shape, nothing to outline", flat, plain.getBackground());
        AccentTheme.explorePill(null);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        View paused = new View(dark);
        paused.setBackground(outlined(gray));
        AccentTheme.explorePill(paused);
        assertEquals("paused", gray, shadow(pill(paused.getBackground(), new int[0])).getStrokeColor());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.PRISM_CHIPS + " 2"));
    }

    /** A chip's background as Instagram's resources hold one: a shape for pressed and one for the rest, each outlined in [color]. */
    private static Drawable outlined(int color) {
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        for (int[] state : new int[][] {{android.R.attr.state_pressed}, {}}) {
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(0);
            shape.setStroke(2, color);
            states.addState(state, shape);
        }
        return states;
    }

    /** A filter as Instagram builds one: a title in [color]. */
    private static android.widget.TextView filter(Context context, int color) {
        android.widget.TextView tab = new android.widget.TextView(context);
        tab.setTextColor(color);
        return tab;
    }

    /** The shape [pills] draws in [state]. */
    private static GradientDrawable pill(Drawable pills, int[] state) {
        pills.setState(state);
        return (GradientDrawable) pills.getCurrent();
    }

    /** What [shape] was last given, read through Robolectric's record of it. */
    private static org.robolectric.shadows.ShadowGradientDrawable shadow(GradientDrawable shape) {
        return (org.robolectric.shadows.ShadowGradientDrawable) org.robolectric.shadow.api.Shadow.extract(shape);
    }

    /**
     * The Messages folder chip's unread dot, which Compose paints red from a palette in the code, takes
     * the picked color's fill with both switches on, alpha kept (#671). Either switch off or paused
     * leaves it red, and a color outside sRGB comes back opaque in the fill.
     */
    @Test
    public void theFolderChipsDotTakesThePickedFill() {
        long red = (long) 0xffff3040 << 32;
        long faded = (long) 0x80ff3040 << 32;
        assertEquals("off", red, AccentTheme.composeBadge(red));
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        assertEquals("badges off", red, AccentTheme.composeBadge(red));
        Settings.ACCENT_BADGES.save(true);

        int fill = AccentColor.swap(0xff4a5df9, AccentHue.TEAL) & 0xffffff;
        assertFalse("teal's fill isn't the red", fill == 0xff3040);
        assertEquals("the dot", (long) (0xff000000 | fill) << 32, AccentTheme.composeBadge(red));
        assertEquals("alpha kept", (long) (0x80000000 | fill) << 32, AccentTheme.composeBadge(faded));
        assertEquals("outside sRGB", (long) (0xff000000 | fill) << 32, AccentTheme.composeBadge(red | 7));
        assertEquals("already the fill, not counted", (long) (0xff000000 | fill) << 32,
                AccentTheme.composeBadge((long) (0xff000000 | fill) << 32));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", red, AccentTheme.composeBadge(red));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.COMPOSE_BADGES + " 3"));
    }

    /**
     * Home's older header bakes the primary text color into each icon, so each one gets the theme's
     * icon color laid over it with both switches on (#8), and none with either off, paused, or no icon
     * attribute.
     */
    @Test
    public void homesOlderHeaderLaysTheThemesIconColorOverEachIcon() {
        Context light = new ContextThemeWrapper(themed(THEMED + ".older", (name, type) ->
                type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE) ? android.R.attr.colorForeground : 0),
                android.R.style.Theme_Material_Light);
        TypedValue held = new TypedValue();
        assertTrue(light.getTheme().resolveAttribute(android.R.attr.colorForeground, held, true));
        Icon icon = new Icon();

        AccentTheme.headerIcon(light, icon);
        assertNull("off", icon.filter);
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        AccentTheme.headerIcon(light, icon);
        assertNull("icons off", icon.filter);
        Settings.ACCENT_ICONS.save(true);
        AccentTheme.headerIcon(null, icon);
        assertNull("no context", icon.filter);
        AccentTheme.headerIcon(new ContextThemeWrapper(themed(THEMED + ".older.bare", (name, type) -> 0),
                android.R.style.Theme_Material_Light), icon);
        assertNull("no icon attribute", icon.filter);
        AccentTheme.headerIcon(light, null);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        AccentTheme.headerIcon(light, icon);
        assertNull("paused", icon.filter);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        AccentTheme.headerIcon(light, icon);
        assertEquals(new PorterDuffColorFilter(held.data, PorterDuff.Mode.SRC_IN), icon.filter);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.HEADER_ICONS + " 1"));
    }

    /** A drawable that keeps the color filter it's given, as Instagram's header icon hands it to its glyph. */
    private static final class Icon extends Drawable {
        ColorFilter filter;

        @Override public void setColorFilter(ColorFilter colorFilter) { filter = colorFilter; }
        @Override public void draw(Canvas canvas) { }
        @Override public void setAlpha(int alpha) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /**
     * Paused, the icon style never goes on with both switches on, so the glyph colors it also sets
     * (#8) stay Instagram's, and nothing is looked up or counted.
     */
    @Test
    public void pausedTheIconStyleNeverGoesOn() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_ICONS.save(true);
        List<String> asked = new ArrayList<>();
        Context light = new ContextThemeWrapper(themed(THEMED + ".icons.paused", (name, type) -> {
            asked.add(type + "/" + name);
            if (type.equals("style")) return android.R.style.TextAppearance_Small;
            return type.equals("attr") && name.equals(AccentTheme.ICON_ATTRIBUTE) ? android.R.attr.colorForeground : 0;
        }), android.R.style.Theme_Material_Light);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        AccentTheme.apply(light, "igds_color_link");
        assertEquals(List.of(), asked);
        assertEquals(List.of(), HookStatus.report());

        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        AccentTheme.apply(light, "igds_color_link");
        assertTrue("resumed, " + asked, asked.contains("style/" + AccentTheme.iconStyle(AccentHue.TEAL, false)));
    }

    @Test
    public void aThemeIsDarkWhenItsIconColorReadsLight() {
        Context app = RuntimeEnvironment.getApplication();
        Resources.Theme light = app.getResources().newTheme();
        light.applyStyle(android.R.style.Theme_Material_Light, true);
        Resources.Theme dark = app.getResources().newTheme();
        dark.applyStyle(android.R.style.Theme_Material, true);
        assertFalse(AccentTheme.dark(app, light, android.R.attr.colorForeground));
        assertTrue(AccentTheme.dark(app, dark, android.R.attr.colorForeground));
        assertFalse("day, nothing held", AccentTheme.dark(app, light, 0x7f990005));
        RuntimeEnvironment.setQualifiers("+night");
        assertTrue("night, nothing held", AccentTheme.dark(app, light, 0x7f990005));

        assertTrue(AccentTheme.readsLight(0xffffffff));
        assertFalse(AccentTheme.readsLight(0xff0c1014));
        // A theme styled twice keeps its shade: the dark one still reads as a dark theme's.
        for (AccentHue hue : AccentHue.values()) {
            if (hue == AccentHue.BLUE || hue == AccentHue.WALLPAPER || hue == AccentHue.CUSTOM) continue;
            assertTrue(hue.name(), AccentTheme.readsLight(hue.linkOnDark));
            assertFalse(hue.name(), AccentTheme.readsLight(hue.linkOnLight));
        }
    }

    /**
     * The default secondary button, Edit profile's and Share profile's, takes the color its theme points
     * the other secondary buttons at once that's one of the patch's (#187), and keeps its own fill while
     * the theme holds Instagram's, with no context or no attribute.
     */
    @Test
    public void theDefaultSecondaryButtonTakesTheThemesShadeOnceItsThePatchs() {
        Context ours = new ContextThemeWrapper(named(THEMED + ".buttons", "hushgram_accent_teal_background_dark_top"),
                android.R.style.Theme_Material);
        TypedValue held = new TypedValue();
        assertTrue(ours.getTheme().resolveAttribute(android.R.attr.colorBackground, held, false));
        assertEquals("the theme points at a color", TypedValue.TYPE_REFERENCE, held.type);
        int fill = 0x7f060355;

        assertEquals(held.data, AccentTheme.secondaryButtonFill(ours, fill));
        assertEquals("already that color, not counted", held.data, AccentTheme.secondaryButtonFill(ours, held.data));
        Context instagrams = new ContextThemeWrapper(named(THEMED + ".buttons.stock", "igds_prism_secondary_button_background"),
                android.R.style.Theme_Material);
        assertEquals("Instagram's own color", fill, AccentTheme.secondaryButtonFill(instagrams, fill));
        assertEquals("no context", fill, AccentTheme.secondaryButtonFill(null, fill));
        Context bare = new ContextThemeWrapper(themed(THEMED + ".buttons.bare", (name, type) -> 0), android.R.style.Theme_Material);
        assertEquals("no attribute", fill, AccentTheme.secondaryButtonFill(bare, fill));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(AccentTheme.SECONDARY_BUTTONS + " 1"));
    }

    /**
     * The app's context under [pkg], whose resources answer {@code android:colorBackground} for
     * {@link AccentTheme#SECONDARY_BUTTON_ATTRIBUTE} and name every resource [entry].
     */
    private static Context named(String pkg, String entry) {
        Context app = RuntimeEnvironment.getApplication();
        Resources resources = new Resources(app.getAssets(), app.getResources().getDisplayMetrics(), app.getResources().getConfiguration()) {
            @Override
            public int getIdentifier(String name, String type, String defPackage) {
                return pkg.equals(defPackage) && type.equals("attr") && name.equals(AccentTheme.SECONDARY_BUTTON_ATTRIBUTE)
                        ? android.R.attr.colorBackground : 0;
            }

            @Override
            public String getResourceEntryName(int resid) {
                return entry;
            }
        };
        return new ContextWrapper(app) {
            @Override
            public Resources getResources() {
                return resources;
            }

            @Override
            public String getPackageName() {
                return pkg;
            }
        };
    }

    /** Answers a resource's number by name and type for {@link #themed}. */
    private interface Ids {
        int of(String name, String type);
    }

    /** The app's context under [pkg], whose resources answer only [ids] for that package. */
    private static Context themed(String pkg, Ids ids) {
        Context app = RuntimeEnvironment.getApplication();
        Resources resources = new Resources(app.getAssets(), app.getResources().getDisplayMetrics(), app.getResources().getConfiguration()) {
            @Override
            public int getIdentifier(String name, String type, String defPackage) {
                return pkg.equals(defPackage) ? ids.of(name, type) : 0;
            }
        };
        return new ContextWrapper(app) {
            @Override
            public Resources getResources() {
                return resources;
            }

            @Override
            public String getPackageName() {
                return pkg;
            }
        };
    }

    private static TypedValue color(int argb) {
        TypedValue value = new TypedValue();
        value.type = TypedValue.TYPE_INT_COLOR_ARGB8;
        value.data = argb;
        return value;
    }
}
