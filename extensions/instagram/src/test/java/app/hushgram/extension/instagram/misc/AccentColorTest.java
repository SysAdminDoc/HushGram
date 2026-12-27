/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Parcel;
import android.util.TypedValue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Which colors Accent color swaps, into what, and when it leaves Instagram's blue alone. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class AccentColorTest {
    /** Instagram's blue_5 and Prism's indigo, the two fills. */
    private static final int BLUE = 0xff0095f6;
    private static final int INDIGO = 0xff4a5df9;
    /** Prism's pressed indigo, its dim one and the bright links on a light and a dark screen. */
    private static final int PRESSED = 0xff3b52e7;
    private static final int DIM = 0xff232e67;
    private static final int LINK_LIGHT = 0xff3849da;
    private static final int LINK_DARK = 0xff8593ff;
    /** Prism's dark background and white: never touched. */
    private static final int PRISM_BLACK = 0xff0c1014;
    private static final int WHITE = 0xffffffff;
    /** The older theme's links: blue_8 on a light screen, and blue_1, its pale blue, on a dark one. */
    private static final int CLASSIC_LINK = 0xff00376b;
    private static final int PALE_BLUE = 0xffe0f1ff;

    private static final int[] ENABLED = {android.R.attr.state_enabled};
    private static final int[] PRESSED_STATE = {android.R.attr.state_enabled, android.R.attr.state_pressed};
    private static final int[] DISABLED = {-android.R.attr.state_enabled};
    private static final int[] SELECTED = {android.R.attr.state_enabled, android.R.attr.state_selected};

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @Before
    public void prepare() {
        Settings.ACCENT_COLOR.resetToDefault();
        Settings.ACCENT_HUE.resetToDefault();
        Settings.ACCENT_CUSTOM.resetToDefault();
        MaterialYou.reset();
        AccentColor.verifiedBadgeIdForTests = null;
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @After
    public void restore() {
        prepare();
    }

    /** Off to start, so a patched Instagram keeps its blue until the switch goes on. */
    @Test
    public void offToStartInstagramsBlueGoesThrough() {
        assertEquals(Boolean.FALSE, Settings.ACCENT_COLOR.defaultValue);
        assertEquals(AccentHue.PURPLE, Settings.ACCENT_HUE.defaultValue);
        assertTrue("colors on screen keep theirs until a restart", Settings.ACCENT_COLOR.rebootApp);
        assertTrue("colors on screen keep theirs until a restart", Settings.ACCENT_HUE.rebootApp);
        assertEquals(BLUE, AccentColor.color(BLUE));
        ColorStateList button = button();
        assertSame(button, AccentColor.list(button));
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 2, 0 found, 0 missing"), HookStatus.report());
    }

    /** Each accent blue becomes the shade playing its part, keeping its alpha, and each swap is counted. */
    @Test
    public void eachAccentBlueBecomesItsShade() {
        Settings.ACCENT_COLOR.save(true);
        AccentHue purple = AccentHue.PURPLE;
        assertEquals(0xff7638fa, AccentColor.color(BLUE));
        assertEquals(0xff7638fa, AccentColor.color(INDIGO));
        assertEquals("a see-through step keeps its alpha", 0x4d7638fa, AccentColor.color(0x4d0095f6));
        assertEquals(0xff000000 | purple.pressed, AccentColor.color(PRESSED));
        assertEquals(0xff000000 | purple.dim, AccentColor.color(DIM));
        assertEquals(0xff5806e0, AccentColor.color(LINK_LIGHT));
        assertEquals(0xff5806e0, AccentColor.color(0xff3143e3));
        assertEquals(0xffa07cfd, AccentColor.color(LINK_DARK));
        assertEquals(0xffa07cfd, AccentColor.color(0xff85a1ff));
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 9, 0 found, 0 missing. Counted: "
                + AccentColor.COLOR + " 9"), HookStatus.report());
    }

    /**
     * #8 on 451: a Compose palette's color holds its ARGB in the high 32 bits. Each accent blue
     * becomes its shade there, keeping its alpha. Grays, colors in other color spaces (something in
     * the low bits) and everything with the switch off go through.
     */
    @Test
    public void aComposePalettesBlueBecomesItsShade() {
        long link = 0xff85a1ffL << 32;
        assertEquals(link, AccentColor.composeColor(link));
        Settings.ACCENT_COLOR.save(true);
        HookStatus.clear();
        assertEquals(0xffa07cfdL << 32, AccentColor.composeColor(link));
        assertEquals(0xff7638faL << 32, AccentColor.composeColor(0xff4a5df9L << 32));
        assertEquals("a see-through step keeps its alpha", 0x4d7638faL << 32, AccentColor.composeColor(0x4d4a5df9L << 32));
        assertEquals(0xff737373L << 32, AccentColor.composeColor(0xff737373L << 32));
        long otherSpace = (0xff85a1ffL << 32) | 0x3f;
        assertEquals(otherSpace, AccentColor.composeColor(otherSpace));
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 5, 0 found, 0 missing. Counted: "
                + AccentColor.COMPOSE + " 3"), HookStatus.report());
    }

    /**
     * A read through the theme and then Instagram's own Resources passes two hooks, so a color
     * already swapped comes back as it is, every shade of every color picked.
     */
    @Test
    public void aSwappedColorComesBackAsItIs() {
        Settings.ACCENT_COLOR.save(true);
        for (AccentHue hue : AccentHue.values()) {
            if (hue == AccentHue.BLUE || hue == AccentHue.WALLPAPER || hue == AccentHue.CUSTOM) continue;
            Settings.ACCENT_HUE.save(hue);
            for (int shade : new int[] {hue.fill, hue.pressed, hue.dim, hue.linkOnLight, hue.linkOnDark, hue.pale}) {
                int color = 0xff000000 | shade;
                assertEquals(hue + " " + Integer.toHexString(color), color, AccentColor.color(color));
            }
        }
    }

    /**
     * #8 on 451: the dark screen's link (#708dff, seen on the S22's captions and mentions), the
     * indigo fills of badges, dots and strong buttons, and a selected pill's pale backgrounds.
     */
    @Test
    public void theNewerIndigoShadesTakeTheColor() {
        Settings.ACCENT_COLOR.save(true);
        AccentHue purple = AccentHue.PURPLE;
        assertEquals(0xff000000 | purple.linkOnDark, AccentColor.color(0xff708dff));
        for (int fill : new int[] {0xff5c77ff, 0xff5465fe, 0xff4150f7}) {
            assertEquals(Integer.toHexString(fill), 0xff000000 | purple.fill, AccentColor.color(fill));
        }
        for (int pale : new int[] {0xffeff1ff, 0xffebf1ff, 0xffdbdfff, 0xffccddff}) {
            assertEquals(Integer.toHexString(pale), 0xff000000 | purple.pale, AccentColor.color(pale));
        }
        assertEquals("a see-through link keeps its alpha", 0x99000000 | purple.linkOnDark, AccentColor.color(0x99708dff));
    }

    /** #187: Home's "Older posts" link over its suggested posts is Prism's indigo_02 on a dark screen. */
    @Test
    public void theOlderPostsLinkTakesTheColor() {
        Settings.ACCENT_COLOR.save(true);
        AccentHue purple = AccentHue.PURPLE;
        assertEquals(AccentColor.Role.LINK_ON_DARK, AccentColor.role(0xff7595ff));
        assertEquals(0xff000000 | purple.linkOnDark, AccentColor.color(0xff7595ff));
        assertEquals("its indigo_01 neighbor is a faded button, not a link", AccentColor.Role.PALE, AccentColor.role(0xffa1bbff));
    }

    /**
     * #1238: 460's indigo Follow button on a profile, as its light screen's list has it, takes the color in
     * every state: pressed indigo_04, faded indigo_01 and Instagram's indigo. Prism's strong and weak links
     * on both screens and its weaker button on a dark one go along.
     */
    @Test
    public void theIndigoFollowButtonTakesTheColorInEveryState() {
        Settings.ACCENT_COLOR.save(true);
        AccentHue purple = AccentHue.PURPLE;
        ColorStateList follow = new ColorStateList(new int[][] {PRESSED_STATE, DISABLED, {}},
                new int[] {0xff4d64ff, 0xffa1bbff, INDIGO});
        ColorStateList swapped = AccentColor.list(follow);
        assertEquals(0xff000000 | purple.pressed, swapped.getColorForState(PRESSED_STATE, 0));
        assertEquals(0xff000000 | purple.pale, swapped.getColorForState(DISABLED, 0));
        assertEquals(0xff000000 | purple.fill, swapped.getDefaultColor());
        for (int link : new int[] {0xff2536d0, 0xff1f28ad}) {
            assertEquals(Integer.toHexString(link), 0xff000000 | purple.linkOnLight, AccentColor.color(link));
        }
        for (int link : new int[] {0xffa3bcff, 0xffb8cdff}) {
            assertEquals(Integer.toHexString(link), 0xff000000 | purple.linkOnDark, AccentColor.color(link));
        }
        assertEquals(0xff000000 | purple.dim, AccentColor.color(0xff18208b));
    }

    /** No other color changes: text, backgrounds, grays and Instagram's other pale blues stay as they are. */
    @Test
    public void everyOtherColorGoesThrough() {
        Settings.ACCENT_COLOR.save(true);
        for (int color : new int[] {WHITE, 0xff000000, PRISM_BLACK, 0xffaddfff, 0xff0095f7, 0x00000000, 0xffed4956}) {
            assertEquals(Integer.toHexString(color), color, AccentColor.color(color));
        }
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 7, 0 found, 0 missing"), HookStatus.report());
    }

    /**
     * #8: the older theme's text links (mentions, hashtags, bio links) take the color too, blue_8 as
     * the link on a light screen, and its pale blue, a link on a dark screen and a selected pill on
     * a light one, as the color's pale shade. Each keeps its alpha.
     */
    @Test
    public void theOlderThemesLinksAndPaleBlueTakeTheColor() {
        Settings.ACCENT_COLOR.save(true);
        AccentHue purple = AccentHue.PURPLE;
        assertEquals(0xff000000 | purple.linkOnLight, AccentColor.color(CLASSIC_LINK));
        assertEquals(0xff000000 | purple.pale, AccentColor.color(PALE_BLUE));
        assertEquals(0x80000000 | purple.pale, AccentColor.color(0x80e0f1ff));
        assertEquals("the fill most of the way to white", 0xeee7fe, purple.pale);
        assertEquals("the same step from Instagram's blue lands within a shade of its pale blue, #e0f1ff",
                0xe0f2fe, AccentHue.towardWhite(0x0095f6, 0.878f));
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 3, 0 found, 0 missing. Counted: "
                + AccentColor.COLOR + " 3"), HookStatus.report());
    }

    /**
     * #8: the value read hands over what an attribute resolves to. A color, the way mentions,
     * hashtags and links get theirs, swaps like any other read. The same bits as a number, a size or
     * a reference go through untouched, and so does a value with no TypedValue.
     */
    @Test
    public void aThemeValueSwapsOnlyWhenItsAColor() {
        Settings.ACCENT_COLOR.save(true);
        AccentHue purple = AccentHue.PURPLE;
        assertEquals(0xff000000 | purple.linkOnLight, AccentColor.value(CLASSIC_LINK, typed(TypedValue.TYPE_INT_COLOR_ARGB8, CLASSIC_LINK)));
        assertEquals(0xff000000 | purple.linkOnDark, AccentColor.value(0xff85a1ff, typed(TypedValue.TYPE_INT_COLOR_RGB8, 0xff85a1ff)));
        assertEquals(0xff7638fa, AccentColor.value(BLUE, typed(TypedValue.TYPE_INT_COLOR_ARGB4, BLUE)));
        assertEquals(WHITE, AccentColor.value(WHITE, typed(TypedValue.TYPE_INT_COLOR_ARGB8, WHITE)));
        for (int type : new int[] {TypedValue.TYPE_INT_DEC, TypedValue.TYPE_INT_HEX, TypedValue.TYPE_DIMENSION,
                TypedValue.TYPE_REFERENCE, TypedValue.TYPE_STRING, TypedValue.TYPE_INT_BOOLEAN, TypedValue.TYPE_NULL}) {
            assertEquals("type " + type, CLASSIC_LINK, AccentColor.value(CLASSIC_LINK, typed(type, CLASSIC_LINK)));
        }
        assertEquals(BLUE, AccentColor.value(BLUE, null));
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 4, 0 found, 0 missing. Counted: "
                + AccentColor.COLOR + " 3"), HookStatus.report());

        Settings.ACCENT_COLOR.save(false);
        assertEquals("off, Instagram's own", CLASSIC_LINK, AccentColor.value(CLASSIC_LINK, typed(TypedValue.TYPE_INT_COLOR_ARGB8, CLASSIC_LINK)));
        Settings.ACCENT_COLOR.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused, Instagram's own", CLASSIC_LINK, AccentColor.value(CLASSIC_LINK, typed(TypedValue.TYPE_INT_COLOR_ARGB8, CLASSIC_LINK)));
    }

    /** Every color picked swaps, and Instagram blue picked leaves the stock blue. */
    @Test
    public void eachColorPickedAndInstagramBlue() {
        Settings.ACCENT_COLOR.save(true);
        for (AccentHue hue : AccentHue.values()) {
            if (hue == AccentHue.WALLPAPER || hue == AccentHue.CUSTOM) continue;
            Settings.ACCENT_HUE.save(hue);
            int swapped = AccentColor.color(INDIGO);
            if (hue == AccentHue.BLUE) {
                assertEquals(INDIGO, swapped);
                ColorStateList button = button();
                assertSame(button, AccentColor.list(button));
            } else {
                assertEquals(hue.name(), 0xff000000 | hue.fill, swapped);
            }
        }
    }

    /**
     * #187: Material You gives each part the wallpaper palette's tone, keeping the alpha. Before
     * Android 12 there's no palette, so Instagram's blue goes through.
     */
    @Test
    public void materialYouTakesTheWallpapersTones() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.WALLPAPER);
        ColorStateList button = button();
        if (!MaterialYou.available()) {
            assertNull(AccentColor.picked());
            assertEquals(BLUE, AccentColor.color(BLUE));
            assertSame(button, AccentColor.list(button));
            return;
        }
        Context context = RuntimeEnvironment.getApplication();
        // #1223: the role tokens from Android 14, the accent family's steps on 12 and 13.
        int[] system = MaterialYou.colors(Build.VERSION.SDK_INT);
        int fill = context.getColor(system[0]) & 0xffffff;
        int pressed = context.getColor(system[1]) & 0xffffff;
        assertEquals(0xff000000 | fill, AccentColor.color(BLUE));
        assertEquals(0xff000000 | fill, AccentColor.color(INDIGO));
        assertEquals("a see-through step keeps its alpha", 0x4d000000 | fill, AccentColor.color(0x4d0095f6));
        assertEquals(0xff000000 | pressed, AccentColor.color(PRESSED));
        assertEquals(context.getColor(system[2]) | 0xff000000, AccentColor.color(DIM));
        assertEquals(context.getColor(system[3]) | 0xff000000, AccentColor.color(LINK_LIGHT));
        assertEquals(context.getColor(system[4]) | 0xff000000, AccentColor.color(LINK_DARK));
        assertEquals(context.getColor(system[5]) | 0xff000000, AccentColor.color(PALE_BLUE));
        assertEquals(PRISM_BLACK, AccentColor.color(PRISM_BLACK));
        assertEquals(0xff000000 | pressed, AccentColor.list(button).getColorForState(PRESSED_STATE, 0));
    }

    /**
     * #1223: Android 14 and newer take the scheme's role tokens, so a theme or contrast setting that
     * moves them moves the accent too. Android 12 and 13 keep the first accent family's steps, older
     * Android has no palette, and from Android 17 the glass of the bars takes inverse primary, the
     * primary made to stand out against the bar under it.
     */
    @Test
    public void eachAndroidBandTakesItsOwnSystemColors() {
        assertNull("no palette before Android 12", MaterialYou.colors(30));
        int[] tones = {
                android.R.color.system_accent1_500, android.R.color.system_accent1_600, android.R.color.system_accent1_800,
                android.R.color.system_accent1_600, android.R.color.system_accent1_200, android.R.color.system_accent1_50,
        };
        assertArrayEquals(tones, MaterialYou.colors(31));
        assertArrayEquals(tones, MaterialYou.colors(33));
        int[] roles = {
                android.R.color.system_primary_light, android.R.color.system_on_primary_fixed_variant,
                android.R.color.system_primary_container_dark, android.R.color.system_primary_light,
                android.R.color.system_primary_dark, android.R.color.system_primary_container_light,
        };
        assertArrayEquals(roles, MaterialYou.colors(34));
        assertArrayEquals(roles, MaterialYou.colors(37));

        assertEquals(0, MaterialYou.glass(30, true));
        assertEquals(android.R.color.system_accent1_700, MaterialYou.glass(33, true));
        assertEquals(android.R.color.system_accent1_200, MaterialYou.glass(33, false));
        assertEquals(android.R.color.system_primary_container_dark, MaterialYou.glass(34, true));
        assertEquals(android.R.color.system_primary_fixed_dim, MaterialYou.glass(36, false));
        assertEquals(android.R.color.system_inverse_primary_dark, MaterialYou.glass(37, true));
        assertEquals(android.R.color.system_inverse_primary_light, MaterialYou.glass(37, false));

        // As the phone reads them: the bar's own color before Android 12, the band's system color after.
        Context context = RuntimeEnvironment.getApplication();
        int dark = GlassTabBar.glassColor(context, Color.BLACK, GlassTint.WALLPAPER, null);
        int light = GlassTabBar.glassColor(context, Color.WHITE, GlassTint.WALLPAPER, null);
        if (!MaterialYou.available()) {
            assertEquals(Color.BLACK, dark);
            assertEquals(Color.WHITE, light);
            return;
        }
        assertEquals(context.getColor(MaterialYou.glass(Build.VERSION.SDK_INT, true)) | 0xff000000, dark);
        assertEquals(context.getColor(MaterialYou.glass(Build.VERSION.SDK_INT, false)) | 0xff000000, light);
    }

    /**
     * #435: the shades are read through Instagram's Resources, whose color reads come back through
     * {@link AccentColor#color}. A wallpaper tone that's one of Instagram's blues asked for the shades
     * again, until the stack ran out. On a phone that can end inside native code, as a crash at launch.
     */
    @Test
    public void aWallpaperToneThatIsAnAccentBlueDoesNotAskForTheShadesAgain() {
        if (!MaterialYou.available()) return;
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.WALLPAPER);
        HookedResources resources = hookedResources(INDIGO);
        Utils.setContext(contextWith(resources));

        assertEquals(INDIGO, AccentColor.color(BLUE));

        assertEquals("a tone is read without reading the tones again", 1, resources.deepest);
        assertEquals("the six tones are read once", 6, resources.reads);
        assertEquals(List.of(), HookStatus.missing(FamilyNames.ACCENT_COLOR));
    }

    /** A later read takes the palette as it is now, and not through the shades the last read kept. */
    @Test
    public void aNewWallpapersTonesAreReadAsTheyAre() {
        if (!MaterialYou.available()) return;
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.WALLPAPER);
        HookedResources resources = hookedResources(INDIGO);
        Context context = contextWith(resources);
        MaterialYou.read(context);

        resources.tone = LINK_DARK;
        int[] shades = MaterialYou.read(context);

        for (int shade : shades) assertEquals(LINK_DARK & 0xffffff, shade);
    }

    /**
     * White text on each fill reads at least as well as on Instagram's own blue, and each link
     * shade reads well on its screen, white for a light one and Prism's black for a dark one.
     */
    @Test
    public void everyColorStaysReadable() {
        double stock = contrast(WHITE, BLUE);
        for (AccentHue hue : AccentHue.values()) {
            // Material You's tones are the phone's, read as Instagram runs.
            if (hue == AccentHue.BLUE || hue == AccentHue.WALLPAPER || hue == AccentHue.CUSTOM) continue;
            assertTrue(hue + ": white on its fill",contrast(WHITE, 0xff000000 | hue.fill) >= 3.9);
            assertTrue(hue + ": white on its fill against stock", contrast(WHITE, 0xff000000 | hue.fill) > stock);
            assertTrue(hue + ": white on it held down", contrast(WHITE, 0xff000000 | hue.pressed) >= 3.9);
            assertTrue(hue + ": its link on white", contrast(WHITE, 0xff000000 | hue.linkOnLight) >= 5.0);
            assertTrue(hue + ": its link on black", contrast(PRISM_BLACK, 0xff000000 | hue.linkOnDark) >= 5.0);
            assertTrue(hue + ": its pale link on black", contrast(0xff000000, 0xff000000 | hue.pale) >= 5.0);
            assertTrue(hue + ": its link on its pale pill", contrast(0xff000000 | hue.pale, 0xff000000 | hue.linkOnLight) >= 4.5);
            assertNotEquals(hue + ": a color of its own", BLUE & 0xffffff, hue.fill);
        }
    }

    /**
     * A button's list keeps each state: held down takes the pressed shade, disabled the faded fill
     * at the same alpha, selected keeps its white, and the rest the fill. The same list comes back
     * for the same list asked about again.
     */
    @Test
    public void aListKeepsItsStates() {
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        ColorStateList stock = button();
        ColorStateList swapped = AccentColor.list(stock);

        assertNotEquals(stock, swapped);
        assertTrue(swapped.isStateful());
        assertEquals(0xff000000 | AccentHue.TEAL.pressed, swapped.getColorForState(PRESSED_STATE, 0));
        assertEquals(0x4d000000 | AccentHue.TEAL.fill, swapped.getColorForState(DISABLED, 0));
        assertEquals(WHITE, swapped.getColorForState(SELECTED, 0));
        assertEquals(0xff000000 | AccentHue.TEAL.fill, swapped.getColorForState(ENABLED, 0));
        assertEquals(0xff000000 | AccentHue.TEAL.fill, swapped.getDefaultColor());
        assertEquals("the stock list is left as it was", INDIGO, stock.getColorForState(ENABLED, 0));
        assertSame(swapped, AccentColor.list(stock));

        Settings.ACCENT_HUE.save(AccentHue.ORANGE);
        assertEquals("a new pick swaps it again", 0xff000000 | AccentHue.ORANGE.fill,
                AccentColor.list(stock).getColorForState(ENABLED, 0));
        assertEquals(List.of(FamilyNames.ACCENT_COLOR + ": invoked 3, 0 found, 0 missing. Counted: "
                + AccentColor.LIST + " 3"), HookStatus.report());
    }

    /** A list's states and colors read back as it holds them, and a copy of its colors is free to change. */
    @Test
    public void aListReadsBackItsStatesAndColors() {
        ColorStateList stock = button();
        AccentColor.Read read = AccentColor.read(stock);
        assertEquals(4, read.states.length);
        assertArrayEquals(PRESSED_STATE, read.states[0]);
        assertEquals(0, read.states[3].length);
        assertArrayEquals(new int[] {PRESSED, 0x4d4a5df9, WHITE, INDIGO}, read.colors);
        read.colors[3] = WHITE;
        assertEquals(INDIGO, stock.getDefaultColor());
    }

    /**
     * #727: a phone's own build can write more into a list's parcel after its colors, and the list
     * still reads. One that doesn't hold a color for each state doesn't.
     */
    @Test
    public void aParcelWithMoreAfterTheColorsStillReads() {
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeInt(2);
            parcel.writeIntArray(DISABLED);
            parcel.writeIntArray(new int[0]);
            parcel.writeIntArray(new int[] {0x4d4a5df9, INDIGO});
            parcel.writeInt(1);
            parcel.writeLong(42L);
            parcel.setDataPosition(0);
            AccentColor.Read read = AccentColor.read(parcel);
            assertArrayEquals(DISABLED, read.states[0]);
            assertEquals(0, read.states[1].length);
            assertArrayEquals(new int[] {0x4d4a5df9, INDIGO}, read.colors);

            parcel.setDataPosition(0);
            parcel.setDataSize(0);
            parcel.writeInt(3);
            parcel.writeIntArray(DISABLED);
            parcel.writeIntArray(new int[0]);
            parcel.writeIntArray(new int[] {0x4d4a5df9, INDIGO});
            parcel.setDataPosition(0);
            assertNull("three states and two colors", AccentColor.read(parcel));

            parcel.setDataPosition(0);
            parcel.setDataSize(0);
            parcel.writeInt(-1);
            parcel.setDataPosition(0);
            assertNull(AccentColor.read(parcel));
        } finally {
            parcel.recycle();
        }
    }

    /** A list with no accent blue in it, a plain color list and a subclass come back as they were. */
    @Test
    public void listsWithoutBlueComeBackAsTheyWere() {
        Settings.ACCENT_COLOR.save(true);
        ColorStateList gray = new ColorStateList(new int[][] {DISABLED, {}}, new int[] {0x4d737373, 0xff737373});
        assertSame(gray, AccentColor.list(gray));
        assertSame(gray, AccentColor.list(gray));
        ColorStateList plain = ColorStateList.valueOf(WHITE);
        assertSame(plain, AccentColor.list(plain));
        ColorStateList blue = ColorStateList.valueOf(BLUE);
        assertEquals(0xff7638fa, AccentColor.list(blue).getDefaultColor());
        ColorStateList subclass = new ColorStateList(new int[][] {{}}, new int[] {BLUE}) {
        };
        assertSame(subclass, AccentColor.list(subclass));
        assertSame(null, AccentColor.list(null));
    }

    /** A view built in blue takes the color through its constructor, and anything else keeps its own list (#187). */
    @Test
    public void aTextViewBuiltInBlueTakesTheColor() {
        Settings.ACCENT_COLOR.save(true);
        android.widget.TextView view = new android.widget.TextView(RuntimeEnvironment.getApplication());
        view.setTextColor(button());
        AccentColor.text(view);
        assertEquals(0xff7638fa, view.getTextColors().getColorForState(ENABLED, 0));

        ColorStateList gray = new ColorStateList(new int[][] {DISABLED, {}}, new int[] {0x4d737373, 0xff737373});
        view.setTextColor(gray);
        AccentColor.text(view);
        assertSame(gray, view.getTextColors());

        Settings.ACCENT_COLOR.save(false);
        ColorStateList blue = button();
        view.setTextColor(blue);
        AccentColor.text(view);
        assertSame("the switch off leaves Instagram's blue", blue, view.getTextColors());

        AccentColor.text(null);
    }

    /** An image view tinted blue in its layout, as a profile's verified badge is, takes the color; no tint or a gray one stays (#187). */
    @Test
    public void anImageViewTintedBlueTakesTheColor() {
        Settings.ACCENT_COLOR.save(true);
        android.widget.ImageView view = new android.widget.ImageView(RuntimeEnvironment.getApplication());
        AccentColor.image(view);
        assertNull("no tint stays no tint", view.getImageTintList());

        view.setImageTintList(ColorStateList.valueOf(BLUE));
        AccentColor.image(view);
        assertEquals(0xff7638fa, view.getImageTintList().getDefaultColor());

        ColorStateList gray = new ColorStateList(new int[][] {DISABLED, {}}, new int[] {0x4d737373, 0xff737373});
        view.setImageTintList(gray);
        AccentColor.image(view);
        assertSame(gray, view.getImageTintList());

        Settings.ACCENT_COLOR.save(false);
        ColorStateList blue = ColorStateList.valueOf(BLUE);
        view.setImageTintList(blue);
        AccentColor.image(view);
        assertSame("the switch off leaves Instagram's blue", blue, view.getImageTintList());

        AccentColor.image(null);
    }

    /**
     * The verified badge by a profile's name has its blue drawn in, with no tint, so it takes the
     * picked fill laid over it; the switch off or another image view leaves it alone (#187, #721).
     */
    @Test
    public void theTopBarVerifiedBadgeTakesTheFill() {
        int badgeId = 0x7f0b00f7;
        AccentColor.verifiedBadgeIdForTests = badgeId;
        android.widget.ImageView badge = new android.widget.ImageView(RuntimeEnvironment.getApplication());
        badge.setId(badgeId);
        android.widget.ImageView other = new android.widget.ImageView(RuntimeEnvironment.getApplication());
        other.setId(0x7f0b00f3);

        AccentColor.image(badge);
        assertNull("the switch off leaves the badge blue", badge.getColorFilter());

        Settings.ACCENT_COLOR.save(true);
        AccentColor.image(badge);
        AccentColor.image(other);
        assertEquals(new android.graphics.PorterDuffColorFilter(0xff7638fa, android.graphics.PorterDuff.Mode.SRC_IN), badge.getColorFilter());
        assertNull("only the badge", other.getColorFilter());
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(AccentColor.BADGES + " 1"));

        Settings.ACCENT_HUE.save(AccentHue.BLUE);
        android.widget.ImageView blue = new android.widget.ImageView(RuntimeEnvironment.getApplication());
        blue.setId(badgeId);
        AccentColor.image(blue);
        assertNull("Instagram's blue picked leaves it as it is", blue.getColorFilter());
    }

    /**
     * #1238: the + badge on Your story has blue_5 drawn in, so its matrix turns blue_5 into the fill and
     * keeps white, black and grays, and the soft edge between the blue and the white + becomes the same
     * blend of the fill and white. Alpha is kept, and a gray has no blue to turn.
     */
    @Test
    public void theStoryBadgeMatrixTurnsBlueIntoTheFillAndKeepsWhite() {
        int fill = 0xff7638fa;
        float[] matrix = AccentColor.recolor(BLUE, fill);
        assertColor(fill, applied(matrix, BLUE));
        assertColor(WHITE, applied(matrix, WHITE));
        assertColor(0xff000000, applied(matrix, 0xff000000));
        assertColor(0xff808080, applied(matrix, 0xff808080));
        assertColor(blend(fill, WHITE, 0.4), applied(matrix, blend(BLUE, WHITE, 0.4)));
        assertColor(blend(fill, 0xff000000, 0.7), applied(matrix, blend(BLUE, 0xff000000, 0.7)));
        assertArrayEquals("alpha kept", new float[] {0, 0, 0, 1, 0}, Arrays.copyOfRange(matrix, 15, 20), 0f);
        for (int row = 0; row < 3; row++) assertEquals("no offset", 0f, matrix[row * 5 + 4], 0f);
        float[] identity = new ColorMatrix().getArray();
        assertArrayEquals(identity, AccentColor.recolor(0xff808080, fill), 0f);
        assertArrayEquals(identity, AccentColor.recolor(BLUE, BLUE), 1e-6f);
    }

    /**
     * #1238: Instagram's loader hands the badge over and it takes a filter made for the picked fill, a
     * custom typed color's fill or the wallpaper's, after being made its own copy. The switch off, blue
     * picked or no badge leave it as it is.
     */
    @Test
    public void theStoryBadgeTakesThePickedFill() {
        Badge off = new Badge();
        AccentColor.storyBadge(off);
        assertEquals("the switch off leaves the badge blue", List.of(), off.calls);
        AccentColor.storyBadge(null);

        Settings.ACCENT_COLOR.save(true);
        Badge badge = new Badge();
        AccentColor.storyBadge(badge);
        assertEquals("made its own copy, then filtered", List.of("mutate", "filter"), badge.calls);
        assertArrayEquals(AccentColor.recolor(BLUE, 0xff7638fa), matrixOf(badge), 0f);
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(AccentColor.STORY_BADGES + " 1"));

        Badge downloaded = new Badge();
        downloaded.copy = new Badge();
        AccentColor.storyBadge(downloaded);
        assertArrayEquals("a badge whose copy is the drawable it wraps takes the filter itself",
                AccentColor.recolor(BLUE, 0xff7638fa), matrixOf(downloaded), 0f);

        Settings.ACCENT_HUE.save(AccentHue.CUSTOM);
        Settings.ACCENT_CUSTOM.save("#4A6B82");
        Badge custom = new Badge();
        AccentColor.storyBadge(custom);
        assertArrayEquals(AccentColor.recolor(BLUE, 0xff000000 | CustomAccent.shades(0x4a6b82)[0]), matrixOf(custom), 0f);

        Settings.ACCENT_HUE.save(AccentHue.WALLPAPER);
        Badge wallpaper = new Badge();
        AccentColor.storyBadge(wallpaper);
        if (MaterialYou.available()) {
            assertArrayEquals(AccentColor.recolor(BLUE, AccentColor.swap(BLUE, AccentHue.WALLPAPER)), matrixOf(wallpaper), 0f);
        } else {
            assertEquals("no wallpaper palette before Android 12", List.of(), wallpaper.calls);
        }

        Settings.ACCENT_HUE.save(AccentHue.BLUE);
        Badge blue = new Badge();
        AccentColor.storyBadge(blue);
        assertEquals("Instagram's blue picked leaves it as it is", List.of(), blue.calls);
    }

    /** A badge that throws is left to Instagram, and the hook says so. */
    @Test
    public void aStoryBadgeThatThrowsIsLeftAlone() {
        Settings.ACCENT_COLOR.save(true);
        Badge broken = new Badge();
        broken.broken = true;
        AccentColor.storyBadge(broken);
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains("story badge"));
    }

    /** Paused, not ready yet or Instagram blue picked: the stock blue, in a color and in a list. */
    @Test
    public void pausedUnreadyAndBlueLeaveInstagramsBlue() {
        Settings.ACCENT_COLOR.save(true);
        ColorStateList button = button();
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(BLUE, AccentColor.color(BLUE));
        assertSame(button, AccentColor.list(button));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> {
            assertEquals(BLUE, AccentColor.color(BLUE));
            assertSame(button, AccentColor.list(button));
        });

        Settings.ACCENT_HUE.save(AccentHue.BLUE);
        assertEquals(BLUE, AccentColor.color(BLUE));
        assertSame(button, AccentColor.list(button));

        Settings.ACCENT_HUE.save(AccentHue.PINK);
        assertEquals(0xffd6005a, AccentColor.color(BLUE));
        assertFalse(button == AccentColor.list(button));
    }

    /** A badge as Instagram's loader hands it over, keeping what's done to it. */
    private static final class Badge extends Drawable {
        final List<String> calls = new ArrayList<>();
        Drawable copy = this;
        ColorFilter filter;
        boolean broken;

        @Override
        public Drawable mutate() {
            calls.add("mutate");
            return copy;
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            if (broken) throw new IllegalStateException("recycled");
            calls.add("filter");
            filter = colorFilter;
        }

        @Override
        public void draw(Canvas canvas) {
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** The matrix of the filter the badge was given. */
    private static float[] matrixOf(Badge badge) {
        assertTrue(String.valueOf(badge.filter), badge.filter instanceof ColorMatrixColorFilter);
        ColorMatrix matrix = new ColorMatrix();
        ((ColorMatrixColorFilter) badge.filter).getColorMatrix(matrix);
        return matrix.getArray();
    }

    /** [color] through a color matrix, as a color filter draws it. */
    private static int applied(float[] m, int color) {
        int[] in = {(color >> 16) & 0xff, (color >> 8) & 0xff, color & 0xff, (color >>> 24) & 0xff};
        int[] out = new int[4];
        for (int row = 0; row < 4; row++) {
            float value = m[row * 5 + 4];
            for (int column = 0; column < 4; column++) value += m[row * 5 + column] * in[column];
            out[row] = Math.max(0, Math.min(255, Math.round(value)));
        }
        return out[3] << 24 | out[0] << 16 | out[1] << 8 | out[2];
    }

    /** [share] of [first] and the rest of [second], channel by channel. */
    private static int blend(int first, int second, double share) {
        int color = 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            double value = share * ((first >> shift) & 0xff) + (1 - share) * ((second >> shift) & 0xff);
            color |= (int) Math.round(value) << shift;
        }
        return color;
    }

    /** Two colors one apart at most in each channel. */
    private static void assertColor(int expected, int actual) {
        for (int shift = 0; shift <= 24; shift += 8) {
            int difference = Math.abs(((expected >> shift) & 0xff) - ((actual >> shift) & 0xff));
            assertTrue(String.format("#%08x, not #%08x", actual, expected), difference <= 1);
        }
    }

    /** Instagram's Resources as the patch leaves them: each color read passes through the hook. */
    private static final class HookedResources extends Resources {
        int tone;
        int reads;
        int depth;
        int deepest;

        HookedResources(Resources base, int tone) {
            super(base.getAssets(), base.getDisplayMetrics(), base.getConfiguration());
            this.tone = tone;
        }

        @Override
        public int getColor(int id, Resources.Theme theme) {
            reads++;
            deepest = Math.max(deepest, ++depth);
            try {
                return AccentColor.color(tone);
            } finally {
                depth--;
            }
        }
    }

    private static HookedResources hookedResources(int tone) {
        return new HookedResources(RuntimeEnvironment.getApplication().getResources(), tone);
    }

    private static Context contextWith(Resources resources) {
        return new ContextWrapper(RuntimeEnvironment.getApplication()) {
            @Override
            public Resources getResources() {
                return resources;
            }
        };
    }

    /** A TypedValue as Theme.resolveAttribute fills it: its type and its data. */
    private static TypedValue typed(int type, int data) {
        TypedValue value = new TypedValue();
        value.type = type;
        value.data = data;
        return value;
    }

    /** A Prism primary button's list: pressed, disabled, selected white and the fill for the rest. */
    private static ColorStateList button() {
        return new ColorStateList(new int[][] {PRESSED_STATE, DISABLED, SELECTED, {}},
                new int[] {PRESSED, 0x4d4a5df9, WHITE, INDIGO});
    }

    /** The WCAG contrast of two opaque colors. */
    private static double contrast(int first, int second) {
        double a = luminance(first);
        double b = luminance(second);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static double luminance(int color) {
        return 0.2126 * channel(color >> 16) + 0.7152 * channel(color >> 8) + 0.0722 * channel(color);
    }

    private static double channel(int value) {
        double c = (value & 0xff) / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
