/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LightingColorFilter;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableContainer;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * The theme half of the "Accent color" patch (#8). Some of Instagram's blues never pass the color
 * reads {@link AccentColor} hooks: an XML style that takes a color from a theme attribute, such as a
 * bio link's or the Activity tab's Follow buttons', is read by the framework through TypedArray. So
 * the patch adds theme styles, and this lays the picked color's onto each activity's theme right
 * after Instagram lays its own overrides on.
 *
 * <p>The patch lists every theme attribute Instagram's styles set to one of its accent blues, and
 * adds a style for each blue it found there (an attribute, the part its blue plays and the blue's
 * alpha) that points the attribute at a shade attribute, plus a style per color setting every shade.
 * Here each listed attribute is resolved as the theme holds it now, so a dark theme's link takes the
 * dark link shade and a light one's the light shade, and the styles for the blues found go on along
 * with the picked color's. An attribute holding anything else is left alone.
 *
 * <p>Material You's styles point at Android 12's wallpaper colors (#187). A plain color can't give a
 * system color another alpha, so the patch gives it opaque shades only, and a blue with alpha is left
 * for the color hooks.
 *
 * <p>A typed color's styles (#520) point at colors the patch added with stand-in values, which
 * {@link CustomAccent} gives the typed color's shades before the styles go on. On Android 10 and
 * older it can't, so the theme is left alone there.
 *
 * <p>With {@link Settings#ACCENT_BADGES} on, the picked color's badge style goes on too (#315). It
 * points {@code igds_color_icon_badge}, the red of the dots and counts on Instagram's icons, at the
 * picked fill. The red delete buttons read other attributes, so they stay red. The feed's liked heart
 * reads this one through the tint list its binder builds, so it takes the picked fill too (#519). The
 * tab bar's badges come from a theme wrapper Instagram builds off the main thread and styles with its
 * theme util, so they take the color through that hook rather than the activity's.
 *
 * <p>With {@link Settings#ACCENT_ICONS} on, the picked color's icon style goes on as well (#8). It
 * points {@code igds_color_primary_icon}, which Instagram's glyphs read and its themes tie to the
 * primary text color, at the picked link shade for the theme: the light shade on a light theme, the
 * dark one on a dark theme. It points the glyph attributes Instagram's themes color on their own at
 * the same shade: {@code glyphColorPrimary} (the top bar's heart, the back and overflow buttons, the
 * post buttons), {@code glyphColorSecondaryActive} (the selected profile tab) and
 * {@code feedSaveActiveColor} (the saved bookmark). Text keeps its own color, the unselected tabs stay
 * gray and the liked heart keeps the badge color. The wordmark is tinted with the primary text color, so it stays
 * too. Litho trees, the feed's post buttons among them, read their icon colors from the theme of the
 * context they're built on, which isn't always one the overrides or the theme util reached, so the
 * icon style also goes onto each such theme as Litho takes it up ({@link #lithoIcons}, #724). Many
 * icons are tinted with {@code igds_color_text_and_icon_primary}, the color text shares, which the
 * icon style leaves alone: the patch hands their tints and colors to {@link #textIcons},
 * {@link #textIcon} and {@link #tabIndicator}, which answer the theme's icon color for that one (#187).
 *
 * <p>With {@link Settings#ACCENT_TEXT} on under it, the picked color's text style goes on after the
 * icon style, wherever that does (#187). It points {@code igds_color_primary_text} and
 * {@code igds_color_text_and_icon_primary} at the same link shade, so names, captions and titles take
 * it. Secondary text stays gray unless {@link Settings#ACCENT_SUBTEXT} is on under it too, which lays
 * the gray text style on after it: {@code igds_color_secondary_text} and
 * {@code igds_color_text_and_icon_secondary} at the link shade with about 70% alpha (#8).
 *
 * <p>With {@link Settings#ACCENT_PILLS} on, Saved's filters take the picked color through
 * {@link #savedFilter} as each gets its background (#187): the outlined ones a border and title in the
 * link shade, the selected one the picked fill. The prism chips under a search take the same look
 * through {@link #prismFill}, {@link #prismStroke} and {@link #prismChip}.
 *
 * <p>With {@link Settings#ACCENT_REELS} on, the buttons beside a reel and their counts take the picked
 * color (#187). The column reads one color for its counts, white over the video, and builds its buttons
 * with no color filter for their white icons there, so the color goes through {@link #reelButtons(int)}
 * as the column reads it and each button's filter through {@link #reelButtons(ColorFilter)} as the
 * column builds the button.
 *
 * <p>With {@link Settings#ACCENT_REEL_TEXT} on, a reel's author name and caption take the picked color
 * (#1005). The reel viewer builds that text itself, in a color resolved from its own theme, so the
 * color goes through {@link #reelText(int)} right before the text or its style takes it.
 *
 * <p>With {@link Settings#ACCENT_RINGS} on, the picked color's ring style goes on (#187). It points the
 * {@code igds_color_gradient_*} attributes Instagram's story rings read at the picked shades. Other
 * things read those gradient colors too, a few pink highlights among them, and change with the rings.
 * With {@link Settings#ACCENT_RINGS_SOLID} on too, the solid ring style goes on in its place, every
 * stop at the picked fill, so a ring is one color (#519).
 *
 * <p>With {@link Settings#ACCENT_BACKGROUNDS} on, the picked color's background style goes on as well
 * (#187): the theme's screens, panels, cards and menus take a very dark or very light shade of it, for
 * a dark theme or a light one, and text stays readable on it as it is. A viewer's theme keeps its own
 * (see {@link #paintsItsOwnBackground}). Laid on at run time, it wins over Pure black dark mode.
 *
 * <p>With {@link Settings#CLASSIC_COLORS} on, whatever the accent switches say, the classic style goes
 * on last (#639): Instagram's older look, a navy screen with charcoal panels on a dark theme and an
 * off-white one on a light theme. It sets the same attributes as the accent backgrounds, so it wins over
 * them and over Pure black, and a viewer's theme keeps its own the same way. Compose's dark grays take
 * its shades through {@link #composeSurface} as they take the accent backgrounds', and on a light theme
 * so do Compose's white page and its search fields' gray.
 *
 * <p>Home's newer header tints its heart and Create buttons with a color it reads from the primary text
 * color's resource as it's built, so no attribute reaches them. With Icons in the accent color on, the
 * patch hands that color to {@link #headerIcons} as the header keeps it, which answers the icon color the
 * theme holds instead (#8). Home's older header bakes that color into each icon as it builds it, so the
 * patch hands each icon to {@link #headerIcon}, which lays the theme's icon color over it.
 *
 * <p>Fails open: with the switch off, Instagram blue picked, HushGram paused, the resources missing or
 * anything thrown, the theme stays Instagram's. Classic colors fails apart from the accent color, with
 * its own switch. A change shows on screens opened after a restart.
 */
public final class AccentTheme {
    /** What's counted each time the picked color goes onto a theme. */
    static final String APPLIED = "themes given the accent color";

    /** What's counted when the patch's styles or its list of attributes aren't in the app, so the theme is left alone. */
    static final String MISSING = "themes left blue, the accent styles are missing";

    /**
     * What's counted when Custom is picked but its colors can't take the typed color here (Android 10
     * and older, or the patch listed none), so the theme stays Instagram's and only the hooks recolor.
     */
    static final String CUSTOM_KEPT = "themes left blue, the custom color can't load";

    /** What's counted when a theme holds none of the blues the patch made styles for. */
    static final String NO_BLUE = "themes with no accent blue";

    /** What's counted each time the badges take the picked color, with Badges in the accent color on. */
    static final String BADGES = "themes given accent badges";

    /** What's counted when Badges in the accent color is on but the patch added no badge style, so badges stay red. */
    static final String BADGES_MISSING = "themes left with red badges, the badge styles are missing";

    /** What's counted each time the icons take the picked color, with Icons in the accent color on. */
    static final String ICONS = "themes given accent icons";

    /** What's counted when Icons in the accent color is on but the patch added no icon style, so icons keep their color. */
    static final String ICONS_MISSING = "themes left with Instagram's icon color, the icon styles are missing";

    /** What's counted each time Home's newer header takes the picked icon color for its buttons. */
    static final String HEADER_ICONS = "Home header icons given the accent color";

    /** What's counted each time a tab's icon is told a color and takes the picked one instead (#663). */
    static final String TAB_ICONS = "Tab icons given the accent color";

    /** What's counted each time a reel's button column takes the picked color for its counts or icons (#187). */
    static final String REEL_BUTTONS = "Reel buttons given the accent color";

    /** What's counted each time a reel's name or caption takes the picked color (#1005). */
    static final String REEL_TEXT = "Reel names and captions given the accent color";

    /** What's counted each time a top bar's icon, a profile tab or the Search tab's Saved bookmark takes the picked color (#187). */
    static final String BAR_ICONS = "Top bar and profile tab icons given the accent color";

    /** What's counted each time an icon in Instagram's text color takes the theme's icon color instead (#187). */
    static final String TEXT_ICONS = "Icons in the text color given the accent color";

    /** The theme attribute Instagram's text and many of its icons share, the second of the patch's TEXT_ATTRIBUTES. */
    static final String TEXT_ICON_ATTRIBUTE = "igds_color_text_and_icon_primary";

    /** Counted each time the text style goes onto a theme. */
    static final String TEXT = "themes given accent text";

    /** Counted when Text in the accent color is on but the build has no text styles. */
    static final String TEXT_MISSING = "themes left with Instagram's text color, the text styles are missing";

    /** Counted each time the gray text style goes onto a theme. */
    static final String SUBTEXT = "themes given accent gray text";

    /** Counted when Gray text in the accent color is on but the build has no gray text styles. */
    static final String SUBTEXT_MISSING = "themes left with Instagram's gray text, the gray text styles are missing";

    /** Counted each time one of Saved's filters takes the accent. */
    static final String PILLS = "Saved filters given the accent color";

    /**
     * The background Saved's filters are given: a selector of two pills, the one you're on filled with
     * Instagram's secondary button color and the others outlined 1.25dp in its stroke color.
     */
    static final String SAVED_TAB = "saved_tab_background";

    /** The corner radius of those pills, round at their height. */
    static final String CHIP_RADIUS = "igds_chip_radius";

    /** The outlined pill's border width, as Instagram draws it. */
    static final float PILL_STROKE_DP = 1.25f;

    /** {@link #CHIP_RADIUS} as Instagram 457 has it, for a build without it. */
    static final float CHIP_RADIUS_DP = 99f;

    /** How far apart a color's channels can be for {@link #barIcons(int)} to take it for a gray. */
    static final int NEUTRAL_SPREAD = 0x18;

    /**
     * The brightness range {@link #barIcons(int)} reads as a tab you aren't on: Instagram's secondary
     * icon gray, #737373 on a light screen and #a8a8a8 on a dark one, and not its near black or white.
     */
    static final int SECONDARY_LOW = 0x50;
    static final int SECONDARY_HIGH = 0xd0;

    /** The filters {@link #barIconFilter(int)} made, one per color, as the top bar's own maker keeps them. */
    private static final Map<Integer, ColorFilter> BAR_FILTERS = new HashMap<>();

    /** What's counted each time a theme a Litho tree reads its colors from takes the icon style (#724). */
    static final String LITHO_ICONS = "Litho themes given accent icons";

    /** What's counted each time a repost button's animation takes the picked icon color (#724). */
    static final String REPOST_ICONS = "Repost buttons given the accent color";

    /**
     * The raw animations the repost button under a post plays, whichever way it's turning. Instagram's
     * black, or white in dark mode, is in the file, so no theme color or tint reaches them (#724).
     */
    static final String[] REPOST_ANIMATIONS = {"repost_light", "repost_dark", "unrepost_light", "unrepost_dark"};

    /** The color the animation loading on this thread takes, from {@link #repostAnimation(Context, int)}. */
    private static final ThreadLocal<Integer> REPOST_PENDING = new ThreadLocal<>();

    /** The paint each repost animation given the accent color is drawn through, by the drawable. */
    private static final Map<Drawable, Paint> REPOST_PAINTS = new WeakHashMap<>();

    /** The layer {@link #repostDraw} opened on this thread, which {@link #repostDrawn} closes. */
    private static final ThreadLocal<RepostLayer> REPOST_LAYER = new ThreadLocal<>();

    /** The glyph attribute the feed's post buttons read through Litho, the first of the patch's GLYPH_ATTRIBUTES. */
    static final String GLYPH_ATTRIBUTE = "glyphColorPrimary";

    /**
     * The themes {@link #lithoIcons} looked at last, as weak references, told apart by identity since a
     * theme's equals compares the styles laid on it. Litho takes the same few themes up over and over.
     */
    private static final Object[] SETTLED = new Object[16];

    /** The slot of {@link #SETTLED} the next theme goes in. */
    private static int settledNext;

    /** Instagram's link on a dark screen and on a light one, which {@link AccentColor#swap} turns into the picked color's. */
    private static final int LINK_ON_DARK = 0xff85a1ff;
    private static final int LINK_ON_LIGHT = 0xff3143e3;

    /** Instagram's fill blue, which {@link AccentColor#swap} turns into the picked color's fill, the shade the badge styles hold. */
    private static final int FILL = 0xff4a5df9;

    /** What's counted each time a Compose badge, the Messages folder chip's unread dot, takes the picked color (#671). */
    static final String COMPOSE_BADGES = "Compose badges given the accent color";

    /** What's counted each time the story rings take the picked color, with Story rings in the accent color on. */
    static final String RINGS = "themes given accent story rings";

    /** What's counted when Story rings in the accent color is on but the patch added no ring style, so rings keep Instagram's gradient. */
    static final String RINGS_MISSING = "themes left with Instagram's story rings, the ring styles are missing";

    /** What's counted each time the backgrounds take the picked color, with Backgrounds in the accent color on. */
    static final String BACKGROUNDS = "themes given accent backgrounds";

    /** What's counted when a theme keeps its background because it isn't a solid color of its own, as a viewer's does. */
    static final String BACKGROUNDS_KEPT = "themes keeping their own background, a viewer's or a see-through one";

    /** What's counted when Backgrounds in the accent color is on but the patch added no background style, so backgrounds stay. */
    static final String BACKGROUNDS_MISSING = "themes left with Instagram's backgrounds, the background styles are missing";

    /** What's counted each time a theme takes Instagram's older look, with Classic colors on (#639). */
    static final String CLASSIC = "themes given classic colors";

    /** What's counted when Classic colors is on but the patch added no classic style, so backgrounds stay. */
    static final String CLASSIC_MISSING = "themes left with Instagram's backgrounds, the classic styles are missing";

    /** The theme attribute Instagram's icons read, the patch's ICON_ATTRIBUTE. */
    static final String ICON_ATTRIBUTE = "igds_color_primary_icon";

    /** The theme attribute Instagram's screens paint themselves with, the patch's BACKGROUND_ATTRIBUTE. */
    static final String BACKGROUND_ATTRIBUTE = "igds_color_primary_background";

    /** What's counted each time one of the Compose palettes' dark grays takes an accent background's shade. */
    static final String SURFACES = "Compose surfaces given accent backgrounds";

    /** What's counted each time a color of Meta's own menus, the account switcher's among them, takes an accent shade (#187). */
    static final String DSP = "Meta menu colors given the accent";

    /** What's counted each time a color a Bloks screen got from Instagram's server, the profile dashboard card's among them, takes an accent shade (#8). */
    static final String BLOKS = "Bloks colors given the accent";

    /** What's counted each time a gray secondary button, Edit profile and Share profile among them, takes an accent background's shade (#187). */
    static final String SECONDARY_BUTTONS = "Secondary buttons given accent backgrounds";

    /** What's counted each time an opened chat's black or white background or header takes the page shade (#528). */
    static final String CHAT_BACKGROUNDS = "Chat backgrounds and headers given the page shade";

    /** The key Instagram keeps its Dark mode choice under in its default preferences, -1 for the system's. */
    static final String DARK_MODE_KEY = "dark_mode_toggle_setting";

    /** {@link #DARK_MODE_KEY}'s value for Dark mode on, and for off. */
    static final int DARK_MODE_ON = 2, DARK_MODE_OFF = 1;

    /** The theme attribute Instagram's other secondary buttons read their fill from, the first of the patch's SECONDARY_BUTTONS. */
    static final String SECONDARY_BUTTON_ATTRIBUTE = "igds_color_secondary_button_panavision";

    /** The start of the names of the colors the patch adds, the backgrounds' shades among them. */
    static final String OWN_COLORS = "hushgram_";

    /** The theme attributes holding the page, raised and top background shades, the patch's BACKGROUND_ATTRIBUTES steps. */
    private static final String[] SURFACE_ATTRIBUTES = {
            BACKGROUND_ATTRIBUTE, "igds_color_elevated_background", "igds_color_secondary_background",
    };

    /** The shades {@link #SURFACE_ATTRIBUTES} last held on a dark theme given the accent backgrounds, or null for none yet. */
    @Nullable
    private static volatile int[] darkSurfaces;

    /** The shades {@link #SURFACE_ATTRIBUTES} last held on a light theme given Classic colors or the accent backgrounds, or null for none yet. */
    @Nullable
    private static volatile int[] lightSurfaces;

    /** Resource numbers by type and name, 0 for none. They don't change while the app runs. */
    private static final Map<String, Integer> IDS = new HashMap<>();

    private AccentTheme() {
    }

    /**
     * Injected at each return of the method laying Instagram's overrides over [context]'s theme, and of
     * its theme util, which also styles contexts of Instagram's own making such as the tab bar's (#315).
     * Never throws.
     */
    public static void apply(Context context) {
        apply(context, attributes(), customColors());
    }

    /**
     * Filled in by the patch: every theme attribute it made styles for, space separated, or null. It's
     * written into the code because Instagram answers its string resources from its own string packs by
     * number, so a string the patch added would read back as one of Instagram's.
     */
    @Nullable
    public static String attributes() {
        return null;
    }

    /**
     * Filled in by the patch: the names of the colors it added for {@link AccentHue#CUSTOM}, space
     * separated, or null. {@link CustomAccent} gives them the typed color's shades.
     */
    @Nullable
    public static String customColors() {
        return null;
    }

    /** {@link #apply(Context)} with the attributes the patch listed, and no custom colors. */
    static void apply(Context context, @Nullable String listed) {
        apply(context, listed, null);
    }

    /**
     * {@link #apply(Context)} with the attributes and the custom colors the patch listed: the picked
     * color's styles, then Classic colors', each failing on its own.
     */
    static void apply(Context context, @Nullable String listed, @Nullable String customNames) {
        if (context == null) return;
        boolean invoked = false;
        try {
            AccentHue hue = AccentColor.picked();
            if (hue != null) {
                HookStatus.invoked(FamilyNames.ACCENT_COLOR);
                invoked = true;
                applyAccent(context, hue, listed, customNames);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "theme", failure);
        }
        try {
            if (Utils.settingsReady() && Settings.CLASSIC_COLORS.get()) {
                if (!invoked) HookStatus.invoked(FamilyNames.ACCENT_COLOR);
                applyClassic(context);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "classic colors", failure);
        }
    }

    /**
     * Lays Instagram's older look onto [context]'s theme with Classic colors on (#639): the classic
     * style for a dark theme or a light one, after the picked color's backgrounds so it wins over them,
     * unless the theme is a viewer's or a see-through one.
     */
    private static void applyClassic(Context context) {
        Resources resources = context.getResources();
        Resources.Theme theme = context.getTheme();
        String app = Utils.resourcePackage(context);
        int attr = id(resources, BACKGROUND_ATTRIBUTE, "attr", app);
        int icon = id(resources, ICON_ATTRIBUTE, "attr", app);
        boolean dark = icon != 0 && dark(context, theme, icon);
        int classic = attr == 0 || icon == 0 ? 0 : id(resources, classicStyle(dark), "style", app);
        if (classic == 0) {
            HookStatus.counted(FamilyNames.ACCENT_COLOR, CLASSIC_MISSING);
        } else if (!paintsItsOwnBackground(theme, attr)) {
            HookStatus.counted(FamilyNames.ACCENT_COLOR, BACKGROUNDS_KEPT);
        } else {
            theme.applyStyle(classic, true);
            HookStatus.counted(FamilyNames.ACCENT_COLOR, CLASSIC);
            rememberSurfaces(resources, theme, app, dark);
        }
    }

    /** Lays [hue]'s styles onto [context]'s theme, for the attributes and the custom colors the patch listed. */
    private static void applyAccent(Context context, AccentHue hue, @Nullable String listed, @Nullable String customNames) {
        Resources resources = context.getResources();
        Resources.Theme theme = context.getTheme();
        String app = Utils.resourcePackage(context);
        int palette = id(resources, paletteStyle(hue), "style", app);
        if (palette == 0 || listed == null || listed.isEmpty()) {
            HookStatus.counted(FamilyNames.ACCENT_COLOR, MISSING);
            return;
        }
        // The custom styles hold stand-ins until the typed color's table is in the assets, so
        // without it (Android 10 and older, or no names) the theme stays and the hooks do the rest.
        if (hue == AccentHue.CUSTOM && !CustomAccent.load(context, customNames)) {
            HookStatus.counted(FamilyNames.ACCENT_COLOR, CUSTOM_KEPT);
            return;
        }
        boolean wallpaper = hue == AccentHue.WALLPAPER;
        if (wallpaper) MaterialYou.read(context);
        List<Integer> styles = new ArrayList<>();
        TypedValue value = new TypedValue();
        for (String attribute : listed.split(" ")) {
            int attr = attribute.startsWith("android:")
                    ? id(resources, attribute.substring("android:".length()), "attr", "android")
                    : id(resources, attribute, "attr", app);
            if (attr == 0 || !theme.resolveAttribute(attr, value, true)) continue;
            // Material You's palette has opaque shades only, so a see-through blue keeps its
            // attribute and the color hooks swap it as it's read.
            if (wallpaper && value.data >>> 24 != 0xff) continue;
            String style = styleFor(attribute, value);
            int styleId = style == null ? 0 : id(resources, style, "style", app);
            if (styleId != 0) styles.add(styleId);
        }
        if (styles.isEmpty()) {
            HookStatus.counted(FamilyNames.ACCENT_COLOR, NO_BLUE);
            Logger.printDebug(() -> "Accent color: no accent blue on " + context.getClass().getName() + "'s theme, "
                    + held(resources, theme, listed, app));
        } else {
            theme.applyStyle(palette, true);
            for (int style : styles) theme.applyStyle(style, true);
            HookStatus.counted(FamilyNames.ACCENT_COLOR, APPLIED);
            Logger.printDebug(() -> "Accent color: " + styles.size() + " styles on " + context.getClass().getName() + "'s theme");
        }
        if (Settings.ACCENT_BADGES.get()) {
            int badges = id(resources, badgeStyle(hue), "style", app);
            if (badges == 0) {
                HookStatus.counted(FamilyNames.ACCENT_COLOR, BADGES_MISSING);
            } else {
                theme.applyStyle(badges, true);
                HookStatus.counted(FamilyNames.ACCENT_COLOR, BADGES);
            }
        }
        int text = 0;
        if (Settings.ACCENT_ICONS.get()) {
            int attr = id(resources, ICON_ATTRIBUTE, "attr", app);
            boolean dark = attr != 0 && dark(context, theme, attr);
            int icons = attr == 0 ? 0 : id(resources, iconStyle(hue, dark), "style", app);
            if (icons == 0) {
                HookStatus.counted(FamilyNames.ACCENT_COLOR, ICONS_MISSING);
            } else {
                theme.applyStyle(icons, true);
                HookStatus.counted(FamilyNames.ACCENT_COLOR, ICONS);
                text = applyText(resources, theme, app, hue, dark);
            }
        }
        if (Settings.ACCENT_RINGS.get()) {
            int rings = id(resources, Settings.ACCENT_RINGS_SOLID.get() ? solidRingStyle(hue) : ringStyle(hue), "style", app);
            if (rings == 0) {
                HookStatus.counted(FamilyNames.ACCENT_COLOR, RINGS_MISSING);
            } else {
                theme.applyStyle(rings, true);
                HookStatus.counted(FamilyNames.ACCENT_COLOR, RINGS);
                // Most rings take their colors from Instagram's default ring, not the theme (#528).
                AccentRings.remember(resources, theme, app);
            }
        }
        if (Settings.ACCENT_BACKGROUNDS.get()) {
            int attr = id(resources, BACKGROUND_ATTRIBUTE, "attr", app);
            int icon = id(resources, ICON_ATTRIBUTE, "attr", app);
            boolean dark = icon != 0 && dark(context, theme, icon);
            int backgrounds = attr == 0 || icon == 0 ? 0 : id(resources, backgroundStyle(hue, dark), "style", app);
            if (backgrounds == 0) {
                HookStatus.counted(FamilyNames.ACCENT_COLOR, BACKGROUNDS_MISSING);
            } else if (!paintsItsOwnBackground(theme, attr)) {
                HookStatus.counted(FamilyNames.ACCENT_COLOR, BACKGROUNDS_KEPT);
            } else {
                theme.applyStyle(backgrounds, true);
                HookStatus.counted(FamilyNames.ACCENT_COLOR, BACKGROUNDS);
                rememberSurfaces(resources, theme, app, dark);
            }
        }
        // The colors typed for parts go on last, over the accent color's (#1223).
        AccentParts.apply(context, text >= 1, text >= 2, customNames);
    }

    /**
     * Keeps the shades [theme] now holds for {@link #SURFACE_ATTRIBUTES} as a [dark] theme's or a light
     * one's, leaving the last ones if any can't be read.
     */
    private static void rememberSurfaces(Resources resources, Resources.Theme theme, String app, boolean dark) {
        int[] surfaces = surfacesOf(resources, theme, app);
        if (surfaces == null) return;
        if (dark) {
            darkSurfaces = surfaces;
        } else {
            lightSurfaces = surfaces;
        }
    }

    /** The shades [theme] holds for {@link #SURFACE_ATTRIBUTES}, or null if any can't be read. */
    @Nullable
    private static int[] surfacesOf(Resources resources, Resources.Theme theme, String app) {
        int[] surfaces = new int[SURFACE_ATTRIBUTES.length];
        TypedValue value = new TypedValue();
        for (int step = 0; step < surfaces.length; step++) {
            int attr = id(resources, SURFACE_ATTRIBUTES[step], "attr", app);
            if (attr == 0 || !theme.resolveAttribute(attr, value, true)
                    || value.type < TypedValue.TYPE_FIRST_COLOR_INT || value.type > TypedValue.TYPE_LAST_COLOR_INT) {
                return null;
            }
            surfaces[step] = value.data;
        }
        return surfaces;
    }

    /** Sets what {@link #rememberSurfaces} keeps for a dark theme, for tests. */
    static void darkSurfacesForTests(@Nullable int[] surfaces) {
        darkSurfaces = surfaces;
    }

    /** Sets what {@link #rememberSurfaces} keeps for a light theme, for tests. */
    static void lightSurfacesForTests(@Nullable int[] surfaces) {
        lightSurfaces = surfaces;
    }

    /**
     * Injected at the end of the set-up of Instagram's Compose palettes, once for each gray a dark
     * screen paints itself with (#577) and each white or gray fill a light one does (#639). Compose
     * screens such as the message list take those from the code, not the theme, so {@link #apply}
     * alone leaves their rows and search field near-black under a colored page, or white beside an
     * off-white one. With Classic colors on, or Backgrounds in the accent color on and a dark theme
     * seen, answers a dark gray as the same shade the theme's own backgrounds hold, keeping the
     * alpha. With Classic colors on, or Backgrounds in the accent color on and a light theme seen, does
     * the same for the white page and the search field's gray, so the Messages rows and search band
     * stopped showing white on a tinted page (#187; see {@link #styledSurfaces}). The white labels and icons
     * Compose draws over colored fills and media share that field, so they take the page shade too
     * (#fafafa against #ffffff, too slight to see). The light grays a dark screen writes its text
     * with aren't among either. Answers [value] itself for any other color. Never throws.
     */
    public static long composeSurface(long value) {
        return composeSurface(value, null);
    }

    /**
     * {@link #composeSurface(long)}, reading the shades from the styles through [context] (the app's when
     * null) when no theme has been styled yet. See {@link #styledSurfaces}.
     */
    static long composeSurface(long value, @Nullable Context context) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            if ((value & 0xffffffffL) != 0) return value;
            int argb = (int) (value >>> 32);
            int step = surfaceStep(argb & 0xffffff);
            boolean dark = step >= 0;
            if (!dark) step = lightStep(argb & 0xffffff);
            if (step < 0) return value;
            int[] surfaces = dark ? paintedSurfaces() : paintedLightSurfaces();
            if (surfaces == null) surfaces = styledSurfaces(context, dark);
            if (surfaces == null) return value;
            HookStatus.counted(FamilyNames.ACCENT_COLOR, SURFACES);
            return (long) (argb & 0xff000000 | surfaces[step] & 0xffffff) << 32;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "Compose surface", failure);
            return value;
        }
    }

    /**
     * The shades a [dark] theme or a light one takes from Classic colors' style, or from the picked
     * color's backgrounds, read from the style alone through [context] (the app's when null) and kept as
     * {@link #rememberSurfaces} keeps a styled theme's. Instagram builds its Compose palettes on a thread
     * of its own as it starts, while the first screen's theme is still being styled, so the first grays
     * they asked for were answered as Instagram's own and the Messages rows stayed black all session
     * (#528). Classic colors' shades come for both kinds of screen, whichever shows then: Instagram
     * switches between dark and light without a restart (a dark mode schedule, the quick settings
     * tile), and palettes built on a light screen kept the dark one's Messages rows, Settings' header
     * and its loading page black until the next start (#683). A light screen writing its text in the
     * dark grays takes Classic's navy then, as it already did after a start in dark mode. The picked
     * color's backgrounds come only for the kind of screen the app will show, dark or light, since a
     * dark style's tints would color a light screen's text. Material You's and a typed color's come too: a start with no screen
     * (a push, a sync job) builds the palettes with nothing styled at all, and they kept the Messages
     * rows black until a force stop (#187). Material You's style points at the wallpaper's tones, and a
     * typed color's table is loaded first, with Instagram's grays kept when it can't be. Null when none
     * of that holds or the style can't be read.
     */
    @Nullable
    static int[] styledSurfaces(@Nullable Context context, boolean dark) {
        return styledSurfaces(context, dark, customColors());
    }

    /** {@link #styledSurfaces(Context, boolean)} with the custom colors the patch listed. */
    @Nullable
    static int[] styledSurfaces(@Nullable Context context, boolean dark, @Nullable String customNames) {
        if (!Utils.settingsReady()) return null;
        Context app = context != null ? context : Utils.getContext();
        if (app == null) return null;
        Resources resources = app.getResources();
        String style = surfaceStyle(app, dark, customNames, false);
        if (style == null) return null;
        String pkg = Utils.resourcePackage(app);
        int id = id(resources, style, "style", pkg);
        if (id == 0) return null;
        Resources.Theme theme = resources.newTheme();
        theme.applyStyle(id, true);
        rememberSurfaces(resources, theme, pkg, dark);
        return dark ? paintedSurfaces() : paintedLightSurfaces();
    }

    /**
     * The style a [dark] theme or a light one takes its shades from: Classic colors' for either, or the
     * picked color's backgrounds, which only for the kind of screen the app will show unless [whicheverShows].
     * Null when none of that holds.
     */
    @Nullable
    private static String surfaceStyle(Context app, boolean dark, @Nullable String customNames, boolean whicheverShows) {
        if (Settings.CLASSIC_COLORS.get()) return classicStyle(dark);
        if (!Settings.ACCENT_BACKGROUNDS.get() || !whicheverShows && showsDark(app) != dark) return null;
        AccentHue hue = AccentColor.picked();
        // A typed color's style holds stand-ins until its table is in the assets, as in applyAccent.
        if (hue == AccentHue.CUSTOM && !CustomAccent.load(app, customNames)) hue = null;
        return hue == null ? null : backgroundStyle(hue, dark);
    }

    /** The style and shades {@link #schemeSurface} last read while no theme of that kind was styled, or null. */
    @Nullable
    private static volatile Object[] schemeSurfaces;

    /**
     * Injected after each read of a dark gray in the set-up of Instagram's dark Compose color scheme,
     * the one its dark screens' message list, search band and headers take their fills from. That
     * scheme is built once, from the palettes as they stood, and {@link #composeSurface} gives the
     * palettes the picked color's dark backgrounds only when a dark screen shows, since a light one
     * writes its text in those grays. Instagram switches to dark without a restart (a dark mode
     * schedule, the quick settings tile), so after a light start the scheme kept Instagram's black
     * under a colored page and the Messages rows showed black until the next start (#683). This
     * scheme only ever paints a dark screen, so a dark gray is answered as the dark theme's shade
     * whichever screen shows, read from the style without keeping it while no dark theme is styled.
     * Keeps the alpha. Answers [value] itself for any other color, with the switches off or anything
     * thrown.
     */
    public static long darkSchemeSurface(long value) {
        return schemeSurface(value, true, null);
    }

    /**
     * {@link #darkSchemeSurface} for the light Compose color scheme's reads of the white page and the
     * search fields' gray: after a dark start the palettes hold Instagram's white, and a live switch to
     * light kept the Messages rows white on the accent's light page until the next start.
     */
    public static long lightSchemeSurface(long value) {
        return schemeSurface(value, false, null);
    }

    /** {@link #darkSchemeSurface(long)} or, when not [dark], {@link #lightSchemeSurface(long)}, reading the style through [context] (the app's when null). */
    static long schemeSurface(long value, boolean dark, @Nullable Context context) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            if ((value & 0xffffffffL) != 0) return value;
            int argb = (int) (value >>> 32);
            int step = dark ? surfaceStep(argb & 0xffffff) : lightStep(argb & 0xffffff);
            if (step < 0) return value;
            int[] surfaces = dark ? paintedSurfaces() : paintedLightSurfaces();
            if (surfaces == null) surfaces = unstyledSurfaces(context, dark);
            if (surfaces == null) return value;
            HookStatus.counted(FamilyNames.ACCENT_COLOR, SURFACES);
            return (long) (argb & 0xff000000 | surfaces[step] & 0xffffff) << 32;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, dark ? "Compose dark scheme" : "Compose light scheme", failure);
            return value;
        }
    }

    /** The shades the [dark] style or the light one holds for {@link #SURFACE_ATTRIBUTES}, read through [context] and not kept, or null. */
    @Nullable
    private static int[] unstyledSurfaces(@Nullable Context context, boolean dark) {
        if (!Utils.settingsReady()) return null;
        Context app = context != null ? context : Utils.getContext();
        if (app == null) return null;
        String style = surfaceStyle(app, dark, customColors(), true);
        if (style == null) return null;
        String pkg = Utils.resourcePackage(app);
        String key = pkg + "/" + style;
        Object[] last = schemeSurfaces;
        if (last != null && key.equals(last[0])) return (int[]) last[1];
        Resources resources = app.getResources();
        int id = id(resources, style, "style", pkg);
        if (id == 0) return null;
        Resources.Theme theme = resources.newTheme();
        theme.applyStyle(id, true);
        int[] surfaces = surfacesOf(resources, theme, pkg);
        if (surfaces != null) schemeSurfaces = new Object[]{key, surfaces};
        return surfaces;
    }

    /** Forgets what {@link #schemeSurface} read, for tests. */
    static void schemeSurfacesForTests() {
        schemeSurfaces = null;
    }

    /**
     * Instagram's own Dark mode choice, kept in its default preferences under {@link #DARK_MODE_KEY}:
     * {@link #DARK_MODE_ON} or {@link #DARK_MODE_OFF}, else the system's. Each screen lays it on as it
     * opens, so the app's configuration still holds the system's while the palettes are built.
     */
    static boolean showsDark(Context app) {
        int mode = app.getSharedPreferences(app.getPackageName() + "_preferences", Context.MODE_PRIVATE).getInt(DARK_MODE_KEY, -1);
        if (mode == DARK_MODE_ON) return true;
        if (mode == DARK_MODE_OFF) return false;
        return (app.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * Injected at the start of the constructor of Meta's design system color, with the color it keeps
     * for a light screen. Meta's own menus in Instagram, the account switcher among them, build their
     * colors from tables in the code and not from Instagram's theme, so they kept Meta's blue (#187).
     * Answers Meta's blues as the picked color's fill, and with Classic colors or Backgrounds in the
     * accent color on, Meta's white page and gray washes as the shades Instagram's light theme holds,
     * and its outline grays as a faint shade of the picked color ({@link #dspOutline}). Keeps the
     * alpha. Answers [color] for any other color, with the switches off, HushGram paused or anything
     * thrown.
     */
    public static int dspLight(int color) {
        return dspColor(color, false);
    }

    /**
     * The same as {@link #dspLight} for the color kept for a dark screen. With Classic colors or
     * Backgrounds in the accent color on, Meta's dark grays (its near black, the menu's #1f1f20 and the
     * raised ones) take the shades Instagram's dark theme holds, as {@link #composeSurface} gives
     * Compose's, and its outline grays a faint shade of the picked color.
     */
    public static int dspDark(int color) {
        return dspColor(color, true);
    }

    private static int dspColor(int color, boolean dark) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            int rgb = color & 0xffffff;
            if (rgb == META_BLUE_ON_LIGHT || rgb == META_BLUE_ON_DARK) {
                AccentHue hue = AccentColor.picked();
                if (hue == null) return color;
                HookStatus.counted(FamilyNames.ACCENT_COLOR, DSP);
                return color & 0xff000000 | AccentColor.swap(FILL, hue) & 0xffffff;
            }
            int step = dark ? dspDarkStep(rgb) : dspLightStep(rgb);
            int[] surfaces = dark ? paintedSurfaces() : paintedLightSurfaces();
            if (step == DSP_OUTLINE) return dspOutline(color, dark, surfaces);
            if (rgb == META_DARK_PAGE && color >>> 24 != 0xff) return color;
            if (step < 0 || surfaces == null) return color;
            HookStatus.counted(FamilyNames.ACCENT_COLOR, DSP);
            return color & 0xff000000 | surfaces[step] & 0xffffff;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "Meta menu color", failure);
            return color;
        }
    }

    /** What {@link #dspDarkStep} and {@link #dspLightStep} answer for one of Meta's outline grays. */
    private static final int DSP_OUTLINE = -2;

    /** How far an outline goes from the surface under it toward the picked color's link shade. */
    static final float DSP_OUTLINE_SHARE = 0.2f;

    /**
     * Meta's near black, which fills its dark menus' round buttons, the account switcher's Add account
     * among them. See-through, it's a shadow or a pressed row's wash and stays.
     */
    private static final int META_DARK_PAGE = 0x0a1317;

    /**
     * Meta's outline grays, around the account switcher's cards and its Accounts Center button (#187),
     * as the shade {@link #DSP_OUTLINE_SHARE} of the way from the painted surface Meta's menus sit on
     * (the raised one on a dark screen, the page on a light one) to the picked color's link shade. The
     * line stays about as faint as Meta's, in the picked color. Keeps the alpha. Answers [color] with
     * no color picked or the surfaces not painted.
     */
    private static int dspOutline(int color, boolean dark, @Nullable int[] surfaces) {
        AccentHue hue = AccentColor.picked();
        if (hue == null || surfaces == null) return color;
        int link = AccentColor.swap(dark ? LINK_ON_DARK : LINK_ON_LIGHT, hue);
        int line = GlassTabBar.blend(surfaces[dark ? 1 : 0], link, DSP_OUTLINE_SHARE);
        HookStatus.counted(FamilyNames.ACCENT_COLOR, DSP);
        return color & 0xff000000 | line & 0xffffff;
    }

    /** Meta's blue on a light screen and on a dark one. */
    private static final int META_BLUE_ON_LIGHT = 0x0064e0, META_BLUE_ON_DARK = 0x0082fb;

    /**
     * Injected where a Bloks screen reads one of its themed colors for a light screen, with the color
     * it parsed (#8). Bloks screens, the profile's dashboard card among them, get each color from
     * Instagram's server as a pair of hex colors, one for a light screen and one for a dark one, so no
     * theme style or color table reaches them. Answers Instagram's blues as the picked color's shades.
     * With Text in the accent color on under Icons, Prism's primary text takes the link shade the text
     * styles hold, and with Gray text on under it, Prism's gray text the gray text shade. With Classic
     * colors or Backgrounds in the accent color on, the page and card grays take the painted shades.
     * Meta's own colors go on to {@link #dspLight}. Keeps the alpha, and see-through grays stay.
     * Answers [color] for any other color, with the switches off, HushGram paused or anything thrown.
     */
    public static int bloksLight(int color) {
        return bloksColor(color, false);
    }

    /** The same as {@link #bloksLight} for the color a Bloks screen reads for a dark screen (#8). */
    public static int bloksDark(int color) {
        return bloksColor(color, true);
    }

    private static int bloksColor(int color, boolean dark) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            int rgb = color & 0xffffff;
            AccentHue hue = AccentColor.picked();
            if (hue != null) {
                if (AccentColor.role(color) != AccentColor.Role.NONE) {
                    int swapped = AccentColor.answer(color, hue);
                    if (swapped != color) HookStatus.counted(FamilyNames.ACCENT_COLOR, BLOKS);
                    return swapped;
                }
                if (Settings.ACCENT_ICONS.get() && Settings.ACCENT_TEXT.get()) {
                    // Text color, when one is typed, in place of the icons' shade, as the text styles have it (#1223).
                    Integer typedText = AccentParts.text();
                    int link = typedText != null ? typedText : AccentColor.swap(dark ? LINK_ON_DARK : LINK_ON_LIGHT, hue) & 0xffffff;
                    if (rgb == (dark ? PRISM_TEXT_ON_DARK : PRISM_TEXT_ON_LIGHT)) {
                        HookStatus.counted(FamilyNames.ACCENT_COLOR, BLOKS);
                        return color & 0xff000000 | link;
                    }
                    if (Settings.ACCENT_SUBTEXT.get() && rgb == (dark ? PRISM_GRAY_TEXT_ON_DARK : PRISM_GRAY_TEXT_ON_LIGHT)) {
                        HookStatus.counted(FamilyNames.ACCENT_COLOR, BLOKS);
                        return (color >>> 24) * SUBTEXT_ALPHA / 0xff << 24 | link;
                    }
                }
            }
            if (color >>> 24 == 0xff) {
                int step = dark ? surfaceStep(rgb) : lightStep(rgb);
                int[] surfaces = dark ? paintedSurfaces() : paintedLightSurfaces();
                if (step >= 0 && surfaces != null) {
                    HookStatus.counted(FamilyNames.ACCENT_COLOR, BLOKS);
                    return 0xff000000 | surfaces[step] & 0xffffff;
                }
            }
            return dspColor(color, dark);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "Bloks color", failure);
            return color;
        }
    }

    /** Prism's primary text on a light screen and on a dark one, as Bloks screens get it (#8). */
    private static final int PRISM_TEXT_ON_LIGHT = 0x0c1014, PRISM_TEXT_ON_DARK = 0xf8f9f9;

    /**
     * Prism's gray text, gray_0900 on a light screen and gray_0700 on a dark one, the colors Instagram's
     * gray text attributes hold, as Bloks screens get it: the profile dashboard card's "N views in the
     * last 30 days" line among them (#8).
     */
    private static final int PRISM_GRAY_TEXT_ON_LIGHT = 0x686f78, PRISM_GRAY_TEXT_ON_DARK = 0xa2a9b4;

    /** The alpha the gray text styles give the link shade, as the patch's SUBTEXT_ALPHA. */
    private static final int SUBTEXT_ALPHA = 0xb3;

    /**
     * Injected where an opened chat hands its background to the view behind the messages, with the
     * layers Instagram built from the chat's theme (#528). The default theme paints the page a plain
     * black, or white on a light screen, and the strip behind the status bar the header's black, both
     * taken from the chat theme and not from Instagram's theme, so Classic colors and Backgrounds in the
     * accent color left the chat black under a colored page. With either painting, each plain layer of
     * Instagram's page black takes the dark page shade, and each white one the light page shade, the
     * way {@link #composeSurface} answers Compose's. The strip's shape is
     * copied, not changed, since Instagram keeps it for the next chat. A chat theme of its own (a
     * gradient, a picture or another color) keeps its look. Changes nothing with the switches off,
     * HushGram paused or anything thrown.
     */
    public static void chatBackground(@Nullable Drawable background) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            if (!(background instanceof LayerDrawable)) return;
            LayerDrawable layers = (LayerDrawable) background;
            boolean painted = false;
            for (int i = 0; i < layers.getNumberOfLayers(); i++) {
                Drawable shaded = shaded(layers.getDrawable(i));
                if (shaded == null) continue;
                layers.setDrawable(i, shaded);
                painted = true;
            }
            if (painted) HookStatus.counted(FamilyNames.ACCENT_COLOR, CHAT_BACKGROUNDS);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "chat background", failure);
        }
    }

    /** A copy of a plain color or a solid shape in [layer] holding the page shade {@link #chatShade} gives its color, or null for none. */
    @Nullable
    private static Drawable shaded(@Nullable Drawable layer) {
        if (layer instanceof ColorDrawable) {
            int color = ((ColorDrawable) layer).getColor();
            int shade = chatShade(color);
            return shade == color ? null : new ColorDrawable(shade);
        }
        if (!(layer instanceof ShapeDrawable)) return null;
        Paint paint = ((ShapeDrawable) layer).getPaint();
        int shade = chatShade(paint.getColor());
        Drawable.ConstantState state = layer.getConstantState();
        if (shade == paint.getColor() || paint.getShader() != null || state == null) return null;
        Drawable copy = state.newDrawable().mutate();
        if (!(copy instanceof ShapeDrawable) || copy == layer) return null;
        ((ShapeDrawable) copy).getPaint().setColor(shade);
        return copy;
    }

    /**
     * Injected right after an opened chat's header row takes the header color of the chat's theme, with
     * the header (#528). The default theme's header is a plain black, or white on a light screen, so
     * it stayed black over a colored page. Gives a plain background of Instagram's page black or white
     * the page shade, as {@link #chatBackground} does the strip above it. Changes nothing with the
     * switches off, HushGram paused or anything thrown.
     */
    public static void chatHeader(@Nullable View header) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            if (header == null || !(header.getBackground() instanceof ColorDrawable)) return;
            int color = ((ColorDrawable) header.getBackground()).getColor();
            int shade = chatShade(color);
            if (shade == color) return;
            header.setBackgroundColor(shade);
            HookStatus.counted(FamilyNames.ACCENT_COLOR, CHAT_BACKGROUNDS);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "chat header", failure);
        }
    }

    /**
     * The opaque page shade an opaque chat background of Instagram's page black or white takes while
     * the backgrounds are painted, or [color] itself.
     */
    static int chatShade(int color) {
        if (color >>> 24 != 0xff) return color;
        int rgb = color & 0xffffff;
        int[] surfaces = surfaceStep(rgb) == 0 ? paintedSurfaces() : lightStep(rgb) == 0 ? paintedLightSurfaces() : null;
        return surfaces == null ? color : 0xff000000 | surfaces[0] & 0xffffff;
    }

    /**
     * Which of {@link #SURFACE_ATTRIBUTES} a dark gray of Meta's stands for, or -1: its near black as
     * the page, its menus' surface raised like Instagram's sheets, and the raised and wash grays over
     * it. Its outline grays answer {@link #DSP_OUTLINE}. The light grays it writes text with aren't
     * among them.
     */
    private static int dspDarkStep(int rgb) {
        switch (rgb) {
            case META_DARK_PAGE:
                return 0;
            case 0x1f1f20:
                return 1;
            case 0x323435:
            case 0x28292b:
                return 2;
            case 0x3d4f5c:
            case 0x445664:
                return DSP_OUTLINE;
            default:
                return -1;
        }
    }

    /**
     * Which of {@link #SURFACE_ATTRIBUTES} a light fill of Meta's stands for, or -1: the white page and
     * the gray washes. Its outline grays answer {@link #DSP_OUTLINE}.
     */
    private static int dspLightStep(int rgb) {
        switch (rgb) {
            case 0xffffff:
                return 0;
            case 0xf3f4f5:
            case 0xf1f4f7:
                return 2;
            case 0xdde2e8:
            case 0xccd3db:
                return DSP_OUTLINE;
            default:
                return -1;
        }
    }

    /**
     * Injected where the Messages inbox's folder chip (Primary, Requests) paints its unread dot, with
     * the color Instagram's Compose palette holds for it, [value] (#671). Compose takes its colors from
     * palettes written into the code, so the badge style {@link #apply} lays on the theme never reaches
     * the dot. With Badges in the accent color on, answers the picked color's fill, the shade the badge
     * styles hold, keeping [value]'s alpha when it's an sRGB color. Answers [value] with the switch off,
     * HushGram paused or anything thrown.
     */
    public static long composeBadge(long value) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            AccentHue hue = AccentColor.picked();
            if (hue == null || !Settings.ACCENT_BADGES.get()) return value;
            // An sRGB Compose color holds its ARGB in the high 32 bits and nothing in the low ones.
            int alpha = (value & 0xffffffffL) == 0 ? (int) (value >>> 32) & 0xff000000 : 0xff000000;
            long badge = (long) (alpha | AccentColor.swap(FILL, hue) & 0xffffff) << 32;
            if (badge != value) HookStatus.counted(FamilyNames.ACCENT_COLOR, COMPOSE_BADGES);
            return badge;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "Compose badge", failure);
            return value;
        }
    }

    /**
     * The shades {@link #rememberSurfaces} kept, while Classic colors or Backgrounds in the accent color
     * is painting with them, or null.
     */
    @Nullable
    private static int[] paintedSurfaces() {
        int[] surfaces = darkSurfaces;
        if (surfaces == null) return null;
        if (Utils.settingsReady() && Settings.CLASSIC_COLORS.get()) return surfaces;
        return AccentColor.picked() == null || !Settings.ACCENT_BACKGROUNDS.get() ? null : surfaces;
    }

    /**
     * The shades {@link #rememberSurfaces} kept from a light theme, while Classic colors or Backgrounds in
     * the accent color is painting with them, or null.
     */
    @Nullable
    private static int[] paintedLightSurfaces() {
        int[] surfaces = lightSurfaces;
        if (surfaces == null || !Utils.settingsReady()) return null;
        if (Settings.CLASSIC_COLORS.get()) return surfaces;
        return AccentColor.picked() == null || !Settings.ACCENT_BACKGROUNDS.get() ? null : surfaces;
    }

    /**
     * Whether Classic colors or Backgrounds in the accent color is painting a dark theme's surfaces. Pure black's fills ask
     * first: Material You's neutral shades are gray enough to pass for Instagram's own dark gray, and
     * would otherwise go black on a colored page (#577).
     */
    static boolean paintsSurfaces() {
        return paintedSurfaces() != null;
    }

    /** The opaque shade a raised sheet has while the accent's backgrounds are painting, or [otherwise]. */
    static int raisedSurface(int otherwise) {
        int[] surfaces = paintedSurfaces();
        return surfaces == null ? otherwise : 0xff000000 | surfaces[1];
    }

    /** Which of {@link #SURFACE_ATTRIBUTES} a dark gray of Instagram's stands for, or -1. Black is Pure black's page. */
    private static int surfaceStep(int rgb) {
        switch (rgb) {
            case 0x000000:
            case 0x0c1014:
                return 0;
            case 0x191c1f:
                return 1;
            case 0x212328:
            case 0x25292e:
            case 0x2b3036:
                return 2;
            default:
                return -1;
        }
    }

    /**
     * Which of {@link #SURFACE_ATTRIBUTES} a light fill of Instagram's stands for, or -1: the white page,
     * and the gray its search fields take from either palette (#639).
     */
    private static int lightStep(int rgb) {
        switch (rgb) {
            case 0xffffff:
                return 0;
            case 0xf3f5f7:
            case 0xf0f2f5:
                return 2;
            default:
                return -1;
        }
    }

    /**
     * Whether [theme] holds a solid color of its own for its background [attribute]. A viewer's theme
     * points it at another attribute, the media background, or at a see-through color, and what's
     * behind it has to keep showing, so those keep their own.
     */
    static boolean paintsItsOwnBackground(Resources.Theme theme, int attribute) {
        TypedValue value = new TypedValue();
        if (!theme.resolveAttribute(attribute, value, false) || value.type == TypedValue.TYPE_ATTRIBUTE) return false;
        return theme.resolveAttribute(attribute, value, true)
                && value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT
                && value.data >>> 24 == 0xff;
    }

    /**
     * Injected where Home's newer header keeps the color it tints its heart and Create buttons with,
     * [color], read from the primary text color (#8). With Icons in the accent color on, answers the
     * color [context]'s theme holds for {@link #ICON_ATTRIBUTE}, the picked link shade once
     * {@link #apply(Context)} has laid the icon style on. Answers [color] with the switch off, HushGram
     * paused, no plain color there or anything thrown.
     */
    public static int headerIcons(Context context, int color) {
        try {
            Integer icons = iconColor(context);
            if (icons == null || icons == color) return color;
            HookStatus.counted(FamilyNames.ACCENT_COLOR, HEADER_ICONS);
            return icons;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "header icons", failure);
            return color;
        }
    }

    /**
     * Injected after Home's older header builds each icon, [icon], for the heart and the plain buttons
     * (#8). That header bakes the primary text color into the icon's bitmap as it's made, so with Icons
     * in the accent color on this lays the color [context]'s theme holds for {@link #ICON_ATTRIBUTE}
     * over it. The badge on the heart has its own paint and stays as it is. Leaves the icon alone with
     * the switch off, HushGram paused, no plain color there or anything thrown.
     */
    public static void headerIcon(Context context, Drawable icon) {
        try {
            Integer color = icon == null ? null : iconColor(context);
            if (color == null) return;
            icon.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
            HookStatus.counted(FamilyNames.ACCENT_COLOR, HEADER_ICONS);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "header icon", failure);
        }
    }

    /**
     * Injected right after each load of the fill Instagram's button styles give its default secondary
     * button, [fill], a color resource's number, in light and in dark (#187). That fill is a color of Instagram's own rather than a theme
     * attribute, so Edit profile and Share profile kept Prism's gray over the backgrounds in the accent
     * color. Answers the color [context]'s theme points {@link #SECONDARY_BUTTON_ATTRIBUTE} at once
     * Backgrounds in the accent color or Classic colors have pointed it at one of the patch's shades, the
     * top step the other secondary buttons already take. Answers [fill] while the theme holds
     * Instagram's own color there, with no context or anything thrown.
     */
    public static int secondaryButtonFill(Context context, int fill) {
        try {
            if (context == null) return fill;
            Resources resources = context.getResources();
            int attr = id(resources, SECONDARY_BUTTON_ATTRIBUTE, "attr", Utils.resourcePackage(context));
            TypedValue value = new TypedValue();
            if (attr == 0 || !context.getTheme().resolveAttribute(attr, value, false)
                    || value.type != TypedValue.TYPE_REFERENCE || value.data == 0 || value.data == fill
                    || !resources.getResourceEntryName(value.data).startsWith(OWN_COLORS)) {
                return fill;
            }
            HookStatus.counted(FamilyNames.ACCENT_COLOR, SECONDARY_BUTTONS);
            return value.data;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "secondary buttons", failure);
            return fill;
        }
    }

    /**
     * Injected at the start of the method each of Instagram's tab buttons recolors its icon with, for
     * the color it's told to use, [color] (#663). Opening Reels tells every tab a white for the black
     * bar and leaving it tells them the theme's text color, and neither is the icon color the theme
     * holds, so with Icons in the accent color on the bar went white on Reels and stayed white after.
     * Answers the picked color's link shade for a dark screen when [color] reads light and its shade
     * for a light screen when it reads dark, the shades the icon styles hold, with [color]'s alpha.
     * Answers [color] with the switch off, HushGram paused or anything thrown.
     */
    public static int tabIcons(int color) {
        try {
            AccentHue hue = AccentColor.picked();
            if (hue == null || !Settings.ACCENT_ICONS.get()) return color;
            int shade = AccentColor.swap(readsLight(color) ? LINK_ON_DARK : LINK_ON_LIGHT, hue);
            int icons = (color & 0xff000000) | (shade & 0xffffff);
            if (icons != color) HookStatus.counted(FamilyNames.ACCENT_COLOR, TAB_ICONS);
            return icons;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "tab icons", failure);
            return color;
        }
    }

    /**
     * Injected at the end of the constructor of Litho's resource resolver, which keeps [context]'s theme
     * for every color its tree reads from a theme attribute (#724). The feed's post buttons read
     * {@link #GLYPH_ATTRIBUTE} there, and the context a tree is built on isn't always one the overrides
     * or the theme util reached, so with Icons in the accent color on they stayed black. Lays the picked
     * color's icon style for a dark or a light theme onto that theme when the glyph color it holds isn't
     * the style's yet. A viewer's or a see-through theme keeps its own, since its icons sit over media
     * (see {@link #paintsItsOwnBackground}). Each theme is looked at once. Leaves it alone with either
     * switch off, HushGram paused, the styles missing or anything thrown.
     */
    public static void lithoIcons(Context context) {
        try {
            if (context == null) return;
            AccentHue hue = AccentColor.picked();
            if (hue == null || !Settings.ACCENT_ICONS.get()) return;
            Resources.Theme theme = context.getTheme();
            if (theme == null || !firstLook(theme)) return;
            Resources resources = context.getResources();
            String app = Utils.resourcePackage(context);
            int icon = id(resources, ICON_ATTRIBUTE, "attr", app);
            int glyph = id(resources, GLYPH_ATTRIBUTE, "attr", app);
            boolean dark = icon != 0 && glyph != 0 && dark(context, theme, icon);
            int style = icon == 0 || glyph == 0 ? 0 : id(resources, iconStyle(hue, dark), "style", app);
            if (style == 0) {
                HookStatus.counted(FamilyNames.ACCENT_COLOR, ICONS_MISSING);
                return;
            }
            int background = id(resources, BACKGROUND_ATTRIBUTE, "attr", app);
            if (background != 0 && overMedia(theme, background)) return;
            if (themeColor(theme, glyph) == styleColor(theme, style, glyph)) return;
            theme.applyStyle(style, true);
            HookStatus.counted(FamilyNames.ACCENT_COLOR, LITHO_ICONS);
            applyText(resources, theme, app, hue, dark);
            Logger.printDebug(() -> "Accent color: icons on the Litho theme of " + context.getClass().getName());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "Litho icons", failure);
        }
    }

    /** Whether {@link #lithoIcons} hasn't looked at [theme] lately, remembering it when it hasn't. */
    private static boolean firstLook(Resources.Theme theme) {
        synchronized (SETTLED) {
            for (Object slot : SETTLED) {
                if (slot != null && ((WeakReference<?>) slot).get() == theme) return false;
            }
            SETTLED[settledNext] = new WeakReference<>(theme);
            settledNext = (settledNext + 1) % SETTLED.length;
            return true;
        }
    }

    /** Whether [theme] holds a background [attribute] that isn't a solid color of its own, as a viewer's does. */
    private static boolean overMedia(Resources.Theme theme, int attribute) {
        TypedValue value = new TypedValue();
        return theme.resolveAttribute(attribute, value, false) && !paintsItsOwnBackground(theme, attribute);
    }

    /** The color [theme] holds for [attribute], 0 for none. */
    private static int themeColor(Resources.Theme theme, int attribute) {
        TypedArray values = theme.obtainStyledAttributes(new int[] {attribute});
        try {
            return values.getColor(0, 0);
        } finally {
            values.recycle();
        }
    }

    /** The color [style] gives [attribute], resolved in [theme], 0 for none. */
    private static int styleColor(Resources.Theme theme, int style, int attribute) {
        TypedArray values = theme.obtainStyledAttributes(style, new int[] {attribute});
        try {
            return values.getColor(0, 0);
        } finally {
            values.recycle();
        }
    }

    /**
     * Called as Instagram's Keyframes loader starts on the raw animation [resource]: notes the color
     * the animation takes when it's one of the repost button's, for {@link #repostAnimation(Drawable)}.
     * That's the picked icon color, and only where [context]'s theme already holds it for its icons,
     * so the button matches comment, share and save next to it, and Reels and other screens over
     * media keep Instagram's white.
     */
    public static void repostAnimation(Context context, int resource) {
        REPOST_PENDING.remove();
        try {
            if (context == null || resource == 0) return;
            AccentHue hue = AccentColor.picked();
            if (hue == null || !Settings.ACCENT_ICONS.get()) return;
            Resources resources = context.getResources();
            String app = Utils.resourcePackage(context);
            if (!repostRaw(resources, resource, app)) return;
            Resources.Theme theme = context.getTheme();
            int icon = id(resources, ICON_ATTRIBUTE, "attr", app);
            if (theme == null || icon == 0) return;
            int background = id(resources, BACKGROUND_ATTRIBUTE, "attr", app);
            if (background != 0 && overMedia(theme, background)) return;
            int style = id(resources, iconStyle(hue, dark(context, theme, icon)), "style", app);
            if (style == 0) return;
            int color = styleColor(theme, style, icon);
            if (color == 0 || themeColor(theme, icon) != color) return;
            REPOST_PENDING.set(color);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "Repost animation", failure);
        }
    }

    /** Whether [resource] is one of the {@link #REPOST_ANIMATIONS}. */
    private static boolean repostRaw(Resources resources, int resource, String app) {
        for (String name : REPOST_ANIMATIONS) {
            if (id(resources, name, "raw", app) == resource) return true;
        }
        return false;
    }

    /**
     * Called with the [animation] Instagram's Keyframes loader hands back, null when the file didn't
     * load: gives it the color {@link #repostAnimation(Context, int)} noted for it, if any.
     */
    public static void repostAnimation(Drawable animation) {
        try {
            Integer color = REPOST_PENDING.get();
            REPOST_PENDING.remove();
            if (color == null || animation == null) return;
            Paint paint = new Paint();
            paint.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
            synchronized (REPOST_PAINTS) {
                REPOST_PAINTS.put(animation, paint);
            }
            HookStatus.counted(FamilyNames.ACCENT_COLOR, REPOST_ICONS);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "Repost animation", failure);
        }
    }

    /**
     * Called as a Keyframes [animation] starts drawing on [canvas]: one given a color draws into a
     * layer that lays that color over everything it draws, keeping its shape and its motion. The
     * layer reaches a quarter of the icon past its bounds, for an animation that steps outside them.
     */
    public static void repostDraw(Drawable animation, Canvas canvas) {
        try {
            if (animation == null || canvas == null) return;
            Paint paint;
            synchronized (REPOST_PAINTS) {
                if (REPOST_PAINTS.isEmpty()) return;
                paint = REPOST_PAINTS.get(animation);
            }
            if (paint == null) return;
            Rect bounds = animation.getBounds();
            if (bounds.isEmpty()) return;
            float x = bounds.width() / 4f;
            float y = bounds.height() / 4f;
            int count = canvas.saveLayer(bounds.left - x, bounds.top - y, bounds.right + x, bounds.bottom + y, paint);
            REPOST_LAYER.set(new RepostLayer(animation, canvas, count));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "Repost animation", failure);
        }
    }

    /** Called as a Keyframes [animation] is done drawing on [canvas]: closes the layer {@link #repostDraw} opened. */
    public static void repostDrawn(Drawable animation, Canvas canvas) {
        try {
            RepostLayer layer = REPOST_LAYER.get();
            if (layer == null || layer.animation != animation || layer.canvas != canvas) return;
            REPOST_LAYER.remove();
            canvas.restoreToCount(layer.count);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "Repost animation", failure);
        }
    }

    /** A layer {@link #repostDraw} opened: the animation drawing, its canvas and the save count to go back to. */
    private static final class RepostLayer {
        final Drawable animation;
        final Canvas canvas;
        final int count;

        RepostLayer(Drawable animation, Canvas canvas, int count) {
            this.animation = animation;
            this.canvas = canvas;
            this.count = count;
        }
    }

    /**
     * Injected at the return of the method a reel's button column reads its color with, for the color
     * it read, [color] (#187): the white Instagram writes the counts in over the video, or the theme's
     * text color in the column's look under the video, which also tints its icons. With Reel buttons in
     * the accent color on, answers the picked color's link shade for a dark screen when [color] reads
     * light and its shade for a light screen when it reads dark, with [color]'s alpha, as
     * {@link #tabIcons(int)} does for the tab bar. Answers [color] with the switch off, HushGram paused
     * or anything thrown.
     */
    public static int reelButtons(int color) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            AccentHue hue = AccentColor.picked();
            if (hue == null || !Settings.ACCENT_REELS.get()) return color;
            int shade = AccentColor.swap(readsLight(color) ? LINK_ON_DARK : LINK_ON_LIGHT, hue);
            int buttons = (color & 0xff000000) | (shade & 0xffffff);
            if (buttons != color) HookStatus.counted(FamilyNames.ACCENT_COLOR, REEL_BUTTONS);
            return buttons;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "reel buttons", failure);
            return color;
        }
    }

    /**
     * Injected where a reel's button column builds each of its buttons, for the color filter the button
     * is built with, [filter] (#187). Over the video the column builds them with none, so their icons
     * keep the white they're drawn in. With Reel buttons in the accent color on, answers a filter that
     * multiplies what an icon draws by the picked color's link shade for a dark screen: white turns into
     * that shade, the dark shadow under an icon stays dark and a liked heart's red stays a red. A filter
     * Instagram built is kept, since it's made from {@link #reelButtons(int)}'s answer. Answers [filter]
     * with the switch off, HushGram paused or anything thrown.
     */
    @Nullable
    public static ColorFilter reelButtons(@Nullable ColorFilter filter) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            if (filter != null) return filter;
            AccentHue hue = AccentColor.picked();
            if (hue == null || !Settings.ACCENT_REELS.get()) return null;
            int shade = AccentColor.swap(LINK_ON_DARK, hue) & 0xffffff;
            ReelFilter known = reelFilter;
            if (known == null || known.shade != shade) {
                known = new ReelFilter(shade, new LightingColorFilter(shade, 0));
                reelFilter = known;
            }
            HookStatus.counted(FamilyNames.ACCENT_COLOR, REEL_BUTTONS);
            return known.filter;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "reel button icons", failure);
            return filter;
        }
    }

    /** The filter {@link #reelButtons(ColorFilter)} last made, kept with its shade so each icon shares it. */
    @Nullable
    private static volatile ReelFilter reelFilter;

    /** A filter multiplying by [shade], an RGB with no alpha. */
    private static final class ReelFilter {
        final int shade;
        final ColorFilter filter;

        ReelFilter(int shade, ColorFilter filter) {
            this.shade = shade;
            this.filter = filter;
        }
    }

    /**
     * Injected right before a reel's author name or caption takes its text color, for that color,
     * [color] (#1005): white over the video, or the theme's text color where the reel sits on a page.
     * With Reel names and captions in the accent color on, answers the picked color's link shade for a
     * dark screen when [color] reads light and its shade for a light screen when it reads dark, with
     * [color]'s alpha, as {@link #reelButtons(int)} does for the buttons beside it. A Custom color is
     * made lighter or darker the same way. Answers [color] with the switch off, HushGram paused or
     * anything thrown.
     */
    public static int reelText(int color) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            AccentHue hue = AccentColor.picked();
            if (hue == null || !Settings.ACCENT_REEL_TEXT.get()) return color;
            int shade = AccentColor.swap(readsLight(color) ? LINK_ON_DARK : LINK_ON_LIGHT, hue);
            int text = (color & 0xff000000) | (shade & 0xffffff);
            if (text != color) HookStatus.counted(FamilyNames.ACCENT_COLOR, REEL_TEXT);
            return text;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "reel names and captions", failure);
            return color;
        }
    }

    /** Counted each time a story's like, comment or share icon takes the picked color (#187). */
    static final String STORY_BUTTONS = "Story buttons given the accent color";

    /**
     * Whether a story's like, comment and share icons take the picked color: Icons in the accent color
     * on, a color picked and HushGram not paused (#187). Asked as any activity resumes, so it reads no
     * switch before the settings are. Answers false on anything thrown.
     */
    public static boolean storyButtonsOn() {
        try {
            return AccentColor.picked() != null && Settings.ACCENT_ICONS.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "story buttons", failure);
            return false;
        }
    }

    /**
     * The tint for a story's like, comment or share icon, for the one Instagram gave it, [tint] (#187).
     * The icons sit over the story in white, which no theme reaches, so with {@link #storyButtonsOn} each
     * white or light gray in [tint] takes the picked color's link shade for a dark screen, keeping its
     * alpha, the way a reel's buttons do. Answers null, leaving the icon as it is, for no tint (a liked
     * heart has none and keeps Instagram's red), a list of its own kind, no such color, the switch off,
     * HushGram paused or anything thrown.
     */
    @Nullable
    public static ColorStateList storyButton(@Nullable ColorStateList tint) {
        try {
            // A subclass may draw its own way, so only a plain list is rebuilt.
            if (tint == null || tint.getClass() != ColorStateList.class || !storyButtonsOn()) return null;
            AccentHue hue = AccentColor.picked();
            AccentColor.Read read = hue == null ? null : AccentColor.read(tint);
            if (read == null) return null;
            int shade = AccentColor.swap(LINK_ON_DARK, hue) & 0xffffff;
            boolean changed = false;
            for (int i = 0; i < read.colors.length; i++) {
                int color = read.colors[i];
                if (color >>> 24 == 0 || !neutral(color) || !readsLight(color)) continue;
                read.colors[i] = (color & 0xff000000) | shade;
                changed |= read.colors[i] != color;
            }
            if (!changed) return null;
            HookStatus.counted(FamilyNames.ACCENT_COLOR, STORY_BUTTONS);
            return new ColorStateList(read.states, read.colors);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "story buttons", failure);
            return null;
        }
    }

    /** {@link #tabIcons(int)} for the color a tab is told to use while it isn't selected, which comes boxed. Null stays null. */
    @Nullable
    public static Integer tabIcons(@Nullable Integer color) {
        if (color == null) return null;
        int icons = tabIcons(color.intValue());
        return icons == color ? color : Integer.valueOf(icons);
    }

    /**
     * Injected where a screen's top bar colors its back arrow and buttons, and where a profile's
     * Posts, Reels, Reposts and Tagged tabs are told their colors, for that color, [color] (#187). Both
     * read Instagram's text and icon color, or a gray for a tab you aren't on, rather than the icon
     * color the theme holds, so with Icons in the accent color on they stayed white or black. Answers
     * the picked color's link shade for a dark screen when [color] reads light and its shade for a light
     * screen when it reads dark, as {@link #tabIcons(int)} does. A gray in between keeps 60% of its
     * alpha, so the tabs you aren't on stay dimmer than the one you are. A color of its own, like a red
     * or Instagram's blue, and a see-through one are left as they are. Answers [color] with the switch
     * off, HushGram paused or anything thrown.
     */
    public static int barIcons(int color) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            int icons = iconShade(color);
            if (icons != color) HookStatus.counted(FamilyNames.ACCENT_COLOR, BAR_ICONS);
            return icons;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "bar icons", failure);
            return color;
        }
    }

    /**
     * Injected right before the reply bar under a reel, photo or video you open in a chat makes the icon color
     * of the chat's theme, [color], into the filter its voice, gallery, sticker and + buttons share (#187). The
     * default theme's is white over the media, which no icon style reaches. Answers {@link #barIcons(int)}'s
     * answer, the picked color's light shade for white, so the buttons follow Icons in the accent color and stay
     * readable over the media. The bar's text keeps its white. Answers [color] with the switch off, HushGram
     * paused, a theme's own color or anything thrown.
     */
    public static int replyBarIcons(int color) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            int icons = iconShade(color);
            if (icons != color) HookStatus.counted(FamilyNames.ACCENT_COLOR, BAR_ICONS);
            return icons;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "reply bar icons", failure);
            return color;
        }
    }

    /** Counted each time a tab's icon on Instagram's newer tab bar takes the picked color (#187). */
    static final String NEWER_TAB_ICONS = "Newer tab bar icons given the accent color";

    /**
     * The tint for a tab's icon on Instagram's newer tab bar, for the one its layout gave it, [tint] (#187).
     * That bar's icons aren't the image view {@link #tabIcons(int)}'s colors reach: they take their tint from
     * the theme, so with Icons in the accent color on they stayed white or black, selected or not. Each
     * neutral color in [tint] takes the picked color's shade as {@link #barIcons(int)} answers it, so the tab
     * you're on and the others keep their difference ({@link AccentTabIcons}). Answers null, leaving the icon
     * as it is, for no tint, a list of its own kind, no neutral color, the switch off, HushGram paused or
     * anything thrown.
     */
    @Nullable
    static ColorStateList newerTabIcon(@Nullable ColorStateList tint) {
        try {
            if (tint == null || tint.getClass() != ColorStateList.class) return null;
            if (AccentColor.picked() == null || !Settings.ACCENT_ICONS.get()) return null;
            AccentColor.Read read = AccentColor.read(tint);
            if (read == null) return null;
            boolean changed = false;
            for (int i = 0; i < read.colors.length; i++) {
                int color = read.colors[i];
                read.colors[i] = iconShade(color);
                changed |= read.colors[i] != color;
            }
            if (!changed) return null;
            HookStatus.counted(FamilyNames.ACCENT_COLOR, NEWER_TAB_ICONS);
            return new ColorStateList(read.states, read.colors);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "newer tab icons", failure);
            return null;
        }
    }

    /**
     * The one color the glass draws the tab icons in, for the white or near black it picked for its shade,
     * [color] (#875): the picked color's shade for that with Icons in the accent color on, so the glass
     * doesn't put the icons back to white or black (#187). Answers [color] with the switch off, HushGram
     * paused or anything thrown.
     */
    static int glassTabIcons(int color) {
        try {
            return iconShade(color);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "glass tab icons", failure);
            return color;
        }
    }

    /** {@link #barIcons(int)}'s answer to [color], uncounted. Throws what the settings do. */
    private static int iconShade(int color) {
        AccentHue hue = AccentColor.picked();
        int alpha = color >>> 24;
        if (hue == null || alpha == 0 || !neutral(color) || !Settings.ACCENT_ICONS.get()) return color;
        int shade = AccentColor.swap(readsLight(color) ? LINK_ON_DARK : LINK_ON_LIGHT, hue);
        int brightness = brightness(color);
        if (brightness >= SECONDARY_LOW && brightness <= SECONDARY_HIGH) alpha = alpha * 3 / 5;
        return (alpha << 24) | (shade & 0xffffff);
    }

    /** Counted each time a search bar's search icon takes the picked color (#187). */
    static final String SEARCH_ICONS = "Search bar icons given the accent color";

    /** Whether the next icon Compose draws in its default color is a search bar's search icon. */
    private static volatile boolean searchIconNext;

    /**
     * Injected right before a Compose search bar, your messages' among them, draws its own search icon
     * in the default icon color, which Compose's icon wrapper reads inside (#187). Names that icon to
     * {@link #defaultIcon(long)}, the next read.
     */
    public static void searchIconNext() {
        searchIconNext = true;
    }

    /**
     * Injected where Compose's icon wrapper reads the color for an icon given none of its own, [value]
     * (#187). Answers {@link #searchIcon(long)}'s answer for the one icon {@link #searchIconNext()}
     * named, and [value] itself for every other icon, which costs one read of a flag.
     */
    public static long defaultIcon(long value) {
        if (!searchIconNext) return value;
        searchIconNext = false;
        return searchIcon(value);
    }

    /**
     * Injected where a Compose search bar, your messages' among them, takes the color it draws the
     * search icon its theme names in, [value] (#187). That gray never comes from the icon style, so
     * with Icons in the accent color on it stayed gray. Answers {@link #barIcons(int)}'s shade as a
     * Compose color. A color in a space other than sRGB, one of its own, the switch off, HushGram
     * paused or anything thrown answers [value].
     */
    public static long searchIcon(long value) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            if ((value & 0xffffffffL) != 0) return value;
            int color = (int) (value >>> 32);
            int icons = iconShade(color);
            if (icons == color) return value;
            HookStatus.counted(FamilyNames.ACCENT_COLOR, SEARCH_ICONS);
            return (long) icons << 32;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "search icon", failure);
            return value;
        }
    }

    /** Forgets a search icon named but never drawn, for tests. */
    static void searchIconForTests() {
        searchIconNext = false;
    }

    /**
     * Injected in place of the top bar's own maker of the color filter it lays on its buttons, which
     * keeps one SRC_ATOP filter per color (#187). Answers the same kind of filter for
     * {@link #barIcons(int)}'s answer to [color], kept the same way, so with the switch off the bar gets
     * the filter it always did.
     */
    public static ColorFilter barIconFilter(int color) {
        int icons = barIcons(color);
        synchronized (BAR_FILTERS) {
            ColorFilter filter = BAR_FILTERS.get(icons);
            if (filter == null) {
                filter = new PorterDuffColorFilter(icons, PorterDuff.Mode.SRC_ATOP);
                BAR_FILTERS.put(icons, filter);
            }
            return filter;
        }
    }

    /**
     * Injected in place of the top bar's ImageView.setColorFilter(int) on its back arrow (#187): lays
     * {@link #barIcons(int)}'s answer to [color] on [view] the way that call does.
     */
    public static void setBarIconColor(ImageView view, int color) {
        view.setColorFilter(barIcons(color));
    }

    /** The ids of a chat composer's buttons that {@link #composerIcon(View, int)} colors, by their resource names. */
    static final List<String> COMPOSER_BUTTONS = Arrays.asList(
            "row_thread_composer_voice",
            "row_thread_composer_button_gallery",
            "row_thread_composer_button_sticker",
            "row_thread_composer_button_overflow",
            "row_thread_composer_button_overflow_left_aligned");

    /** Whether each view id seen names one of {@link #COMPOSER_BUTTONS}. */
    private static final Map<Integer, Boolean> COMPOSER_IDS = new HashMap<>();

    /**
     * Injected where Instagram's tab icon view is told its normal or its active color, [color], with the
     * view (#187). A chat's composer hands its voice, gallery, sticker and + buttons the icon colors of
     * the chat's theme this way, white or black for the default theme, which no icon style reaches, so
     * with Icons in the accent color on they stayed white or black. Answers {@link #barIcons(int)}'s
     * answer for those buttons and [color] for every other view, the camera button on its own accent
     * circle among them. Answers [color] with the switch off, HushGram paused or anything thrown.
     */
    public static int composerIcon(View view, int color) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            if (view == null || color == 0) return color;
            int icons = iconShade(color);
            if (icons == color || !composerButton(view)) return color;
            HookStatus.counted(FamilyNames.ACCENT_COLOR, BAR_ICONS);
            return icons;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "composer icon", failure);
            return color;
        }
    }

    /** Whether [view]'s id is one of the app's own naming one of {@link #COMPOSER_BUTTONS}. */
    private static boolean composerButton(View view) {
        int id = view.getId();
        if (id >>> 24 != 0x7f) return false;
        synchronized (COMPOSER_IDS) {
            Boolean known = COMPOSER_IDS.get(id);
            if (known != null) return known;
        }
        boolean button;
        try {
            button = COMPOSER_BUTTONS.contains(view.getResources().getResourceEntryName(id));
        } catch (Resources.NotFoundException missing) {
            button = false;
        }
        synchronized (COMPOSER_IDS) {
            COMPOSER_IDS.put(id, button);
        }
        return button;
    }

    /**
     * Injected right after the Search tab's top bar makes its Saved bookmark, [view] (#187). The
     * bookmark's drawable carries Instagram's text and icon color, so with Icons in the accent color on
     * this lays the color [view]'s theme holds for {@link #ICON_ATTRIBUTE} over it. Leaves it alone with
     * the switch off, HushGram paused, no plain color there or anything thrown.
     */
    public static void searchSaved(ImageView view) {
        try {
            Integer color = view == null ? null : iconColor(view.getContext());
            if (color == null) return;
            view.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
            HookStatus.counted(FamilyNames.ACCENT_COLOR, BAR_ICONS);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "search saved", failure);
        }
    }

    /**
     * Injected after an image view lays the tint it was given on itself: at the end of Instagram's image
     * view constructors through {@link AccentColor#image}, and where its tab icon view builds its tint
     * (#187). Instagram tints many icons with {@link #TEXT_ICON_ATTRIBUTE}, the color its text shares,
     * so the icon style never reached them: a follow list's sort arrows, the comment composer's GIF,
     * gift and mention buttons, the switches in a reel's menu. With Icons in the accent color on, each
     * color of [view]'s tint matching what its theme holds for that attribute takes the theme's icon
     * color instead, keeping its alpha. Leaves [view] as it is with the switch off, HushGram paused, no
     * tint, a theme holding the same color for both (Text in the accent color on, or a viewer's own) or
     * anything thrown.
     */
    public static void textIcons(ImageView view) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            ColorStateList tint = view == null ? null : view.getImageTintList();
            // A subclass may draw its own way, so only a plain list is rebuilt.
            if (tint == null || tint.getClass() != ColorStateList.class) return;
            int[] colors = textAndIconColors(view.getContext());
            if (colors == null) return;
            AccentColor.Read read = AccentColor.read(tint);
            if (read == null) return;
            boolean changed = false;
            for (int i = 0; i < read.colors.length; i++) {
                int icon = textToIcon(read.colors[i], colors);
                changed |= icon != read.colors[i];
                read.colors[i] = icon;
            }
            if (!changed) return;
            view.setImageTintList(new ColorStateList(read.states, read.colors));
            HookStatus.counted(FamilyNames.ACCENT_COLOR, TEXT_ICONS);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "text icons", failure);
        }
    }

    /**
     * Injected where a drawable or view takes the color [context]'s theme holds for
     * {@link #TEXT_ICON_ATTRIBUTE} for an icon (#187): the badged icons a profile's top bar and other
     * bars draw, the bell, the Threads icon and the menu among them. Answers the theme's icon color for
     * [color] the way {@link #textIcons} does for a tint, and [color] itself with the switch off,
     * HushGram paused, any other color or anything thrown.
     */
    public static int textIcon(Context context, int color) {
        return iconForText(context, color, "text icon");
    }

    /**
     * Injected where a tab strip, [tabs], reads the color of the line under its selected tab as it draws
     * it (#187). The follow lists and other tab strips color that line with Instagram's text and icon
     * color, so it stayed white or black. Answers {@link #textIcon}'s answer for [color] in [tabs]'
     * context, and 0, which draws the line's own color, as it is.
     */
    public static int tabIndicator(View tabs, int color) {
        if (color == 0 || tabs == null) return color;
        return iconForText(tabs.getContext(), color, "tab indicator");
    }

    /**
     * Injected in place of each ImageView.setColorFilter(int) in the method laying out the rows of
     * Instagram's menus, a reel's three-dot menu among them, for a row's icon, [view] (#187). The rows
     * color their icons with Instagram's text and icon color, so they stayed white or black. Gives
     * [view] {@link #textIcon}'s answer for [color] in its context. A missing view throws as the call
     * it stands in for did.
     */
    public static void menuIcon(ImageView view, int color) {
        int icon = view == null ? color : iconForText(view.getContext(), color, "menu icon");
        view.setColorFilter(icon);
    }

    /** Counted each time a prism chip's fill, outline or label takes the picked color (#187). */
    static final String PRISM_CHIPS = "Chips given the accent color";

    /**
     * Injected where the background of Instagram's prism chips reads its fill for each state, [fill],
     * from [context]'s theme (#187): the filters under a search among them. With
     * {@link Settings#ACCENT_PILLS} on, answers Saved's filters' look: the chip you're on filled with
     * the picked color and the others left clear for {@link #prismStroke}'s outline, a pressed one
     * keeping Instagram's color. Answers [fill] itself with the switch off, HushGram paused or anything
     * thrown.
     */
    public static ColorStateList prismFill(Context context, ColorStateList fill) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            AccentHue hue = AccentColor.picked();
            if (context == null || fill == null || hue == null || !Settings.ACCENT_PILLS.get()) return fill;
            int picked = 0xff000000 | AccentColor.swap(FILL, hue);
            int pressed = fill.getColorForState(new int[] {android.R.attr.state_pressed}, fill.getDefaultColor());
            HookStatus.counted(FamilyNames.ACCENT_COLOR, PRISM_CHIPS);
            return new ColorStateList(
                    new int[][] {{android.R.attr.state_selected}, {android.R.attr.state_pressed}, {}},
                    new int[] {picked, pressed, 0});
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "prism fill", failure);
            return fill;
        }
    }

    /**
     * Injected where the background of Instagram's prism chips reads the color it outlines a chip
     * you're not on with, [color], from [context]'s theme (#187). With {@link Settings#ACCENT_PILLS}
     * on, answers the shade of the picked color Saved's filters are outlined in. Answers [color] itself
     * with the switch off, HushGram paused or anything thrown.
     */
    public static int prismStroke(Context context, int color) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            AccentHue hue = AccentColor.picked();
            if (context == null || hue == null || !Settings.ACCENT_PILLS.get()) return color;
            HookStatus.counted(FamilyNames.ACCENT_COLOR, PRISM_CHIPS);
            return pillLink(context, hue);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "prism stroke", failure);
            return color;
        }
    }

    /**
     * Injected as one of Instagram's prism chips, [chip], is built and each time it's selected or not
     * (#187). With {@link Settings#ACCENT_PILLS} on, its labels read as Saved's filters' do: black or
     * white on the picked fill of the chip you're on, whichever reads, and the outline's shade on the
     * others. Never throws.
     */
    public static void prismChip(View chip) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            AccentHue hue = AccentColor.picked();
            if (!(chip instanceof ViewGroup) || hue == null || !Settings.ACCENT_PILLS.get()) return;
            int fill = 0xff000000 | AccentColor.swap(FILL, hue);
            ColorStateList labels = new ColorStateList(
                    new int[][] {{android.R.attr.state_selected}, {}},
                    new int[] {readsLight(fill) ? 0xff000000 : 0xffffffff, pillLink(chip.getContext(), hue)});
            if (colorLabels((ViewGroup) chip, labels)) HookStatus.counted(FamilyNames.ACCENT_COLOR, PRISM_CHIPS);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "prism chip", failure);
        }
    }

    /** Gives every TextView under [group] [labels], answering whether there was one. */
    private static boolean colorLabels(ViewGroup group, ColorStateList labels) {
        boolean any = false;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof TextView) {
                ((TextView) child).setTextColor(labels);
                any = true;
            } else if (child instanceof ViewGroup) {
                any |= colorLabels((ViewGroup) child, labels);
            }
        }
        return any;
    }

    /** The width Instagram outlines its chips with, by the name its text chips' background reads it under. */
    static final String PILL_BORDER = "afi_segmented_pill_border_width";

    /**
     * Injected as Explore makes the holder of the chip with only an icon before its chips, with the
     * view carrying the chip's outlined background, [pill] (#187). That background is a shape from
     * Instagram's resources, outlined in the gray its prism chips read, so it stayed gray beside chips in
     * the accent color. With {@link Settings#ACCENT_PILLS} on, gives each shape in it, for every state,
     * the outline {@link #prismStroke} gives those chips at Instagram's width for it. Leaves [pill] as
     * it is with the switch off, HushGram paused, no shape there or anything thrown.
     */
    public static void explorePill(View pill) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            AccentHue hue = AccentColor.picked();
            Drawable background = pill == null ? null : pill.getBackground();
            if (background == null || hue == null || !Settings.ACCENT_PILLS.get()) return;
            Context context = pill.getContext();
            Resources resources = context.getResources();
            int border = id(resources, PILL_BORDER, "dimen", Utils.resourcePackage(context));
            int width = border != 0 ? resources.getDimensionPixelSize(border)
                    : Math.max(1, Math.round(PILL_STROKE_DP * resources.getDisplayMetrics().density));
            Drawable own = background.mutate();
            if (!outline(own, width, pillLink(context, hue))) return;
            if (own != background) pill.setBackground(own);
            HookStatus.counted(FamilyNames.ACCENT_COLOR, PRISM_CHIPS);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "explore pill", failure);
        }
    }

    /**
     * Gives each shape in [drawable], through the state lists, layers and wrappers holding it, an outline
     * [width] wide in [color]. Answers whether there was one.
     */
    private static boolean outline(Drawable drawable, int width, int color) {
        if (drawable instanceof GradientDrawable) {
            ((GradientDrawable) drawable).setStroke(width, color);
            return true;
        }
        boolean any = false;
        if (drawable instanceof LayerDrawable) {
            LayerDrawable layers = (LayerDrawable) drawable;
            for (int i = 0; i < layers.getNumberOfLayers(); i++) {
                Drawable layer = layers.getDrawable(i);
                if (layer != null) any |= outline(layer, width, color);
            }
        } else if (drawable instanceof DrawableContainer
                && drawable.getConstantState() instanceof DrawableContainer.DrawableContainerState) {
            DrawableContainer.DrawableContainerState states = (DrawableContainer.DrawableContainerState) drawable.getConstantState();
            Drawable[] children = states.getChildren();
            for (int i = 0; i < states.getChildCount() && i < children.length; i++) {
                if (children[i] != null) any |= outline(children[i], width, color);
            }
        } else if (drawable instanceof DrawableWrapper) {
            Drawable inner = ((DrawableWrapper) drawable).getDrawable();
            any = inner != null && outline(inner, width, color);
        }
        return any;
    }

    /** The shade of [hue] Saved's filters are outlined in and label the ones you're not on with, for [context]'s theme. */
    private static int pillLink(Context context, AccentHue hue) {
        Resources resources = context.getResources();
        boolean dark = dark(context, context.getTheme(), id(resources, ICON_ATTRIBUTE, "attr", Utils.resourcePackage(context)));
        return 0xff000000 | AccentColor.swap(dark ? LINK_ON_DARK : LINK_ON_LIGHT, hue);
    }

    /** {@link #textIcon}'s answer, apart from the hooks so each has only the patch calling it. */
    private static int iconForText(@Nullable Context context, int color, String hook) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            int[] colors = textAndIconColors(context);
            if (colors == null) return color;
            int icon = textToIcon(color, colors);
            if (icon != color) HookStatus.counted(FamilyNames.ACCENT_COLOR, TEXT_ICONS);
            return icon;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, hook, failure);
            return color;
        }
    }

    /**
     * What [context]'s theme holds for {@link #TEXT_ICON_ATTRIBUTE} and for {@link #ICON_ATTRIBUTE},
     * with Icons in the accent color on, or null with the switch off, HushGram paused, either missing,
     * a see-through text color or both the same color.
     */
    @Nullable
    private static int[] textAndIconColors(@Nullable Context context) {
        Integer icon = iconColor(context);
        if (icon == null) return null;
        int attr = id(context.getResources(), TEXT_ICON_ATTRIBUTE, "attr", Utils.resourcePackage(context));
        if (attr == 0) return null;
        int text = themeColor(context.getTheme(), attr);
        if (text >>> 24 == 0 || (text & 0xffffff) == (icon & 0xffffff)) return null;
        return new int[] {text, icon};
    }

    /** [color] in [colors]' icon color, its alpha kept, when it's [colors]' text color; otherwise [color]. */
    private static int textToIcon(int color, int[] colors) {
        if ((color & 0xffffff) != (colors[0] & 0xffffff)) return color;
        int alpha = (color >>> 24) * (colors[1] >>> 24) / 0xff;
        return (alpha << 24) | (colors[1] & 0xffffff);
    }

    /**
     * Injected where one of Saved's filters, [tab], is about to be given [background], the drawable
     * Instagram just loaded for the id [id] (#187); the answer is given in its place. Saved's filters
     * along the top (All, Collections, Reels and the rest) are tabs whose background is
     * {@link #SAVED_TAB}: a selector filling the one you're on with Instagram's secondary button color
     * and outlining the others in its stroke color, which other borders share, so no style can reach
     * them alone. With Filters in the accent color on, the answer is the same two pills in the picked
     * color: the outlined ones bordered in its link shade for the screen, the selected one filled
     * with its fill. The tab's title follows, in the link shade, or white on the fill (black on a
     * light one). Any other background, the switch off, HushGram paused or anything thrown answers
     * [background] and leaves the tab as it is.
     */
    public static Drawable savedFilter(Drawable background, View tab, int id) {
        try {
            HookStatus.invoked(FamilyNames.ACCENT_COLOR);
            AccentHue hue = AccentColor.picked();
            if (background == null || tab == null || id == 0 || hue == null || !Settings.ACCENT_PILLS.get()) return background;
            Context context = tab.getContext();
            Resources resources = context.getResources();
            String app = Utils.resourcePackage(context);
            if (id != id(resources, SAVED_TAB, "drawable", app)) return background;
            float density = resources.getDisplayMetrics().density;
            int round = id(resources, CHIP_RADIUS, "dimen", app);
            float radius = round != 0 ? resources.getDimension(round) : CHIP_RADIUS_DP * density;
            // Without the icon attribute, the screen's night mode decides.
            boolean dark = dark(context, context.getTheme(), id(resources, ICON_ATTRIBUTE, "attr", app));
            int link = 0xff000000 | AccentColor.swap(dark ? LINK_ON_DARK : LINK_ON_LIGHT, hue);
            int fill = 0xff000000 | AccentColor.swap(FILL, hue);
            GradientDrawable picked = new GradientDrawable();
            picked.setCornerRadius(radius);
            picked.setColor(fill);
            GradientDrawable others = new GradientDrawable();
            others.setCornerRadius(radius);
            others.setColor(0);
            others.setStroke(Math.max(1, Math.round(PILL_STROKE_DP * density)), link);
            StateListDrawable pills = new StateListDrawable();
            pills.addState(new int[] {android.R.attr.state_selected}, picked);
            pills.addState(new int[0], others);
            if (tab instanceof TextView) {
                TextView title = (TextView) tab;
                ColorStateList titles = new ColorStateList(
                        new int[][] {{android.R.attr.state_selected}, {}},
                        new int[] {readsLight(fill) ? 0xff000000 : 0xffffffff, link});
                title.setTextColor(titles);
                for (Drawable icon : title.getCompoundDrawablesRelative()) {
                    if (icon == null) continue;
                    title.setCompoundDrawableTintList(titles);
                    break;
                }
            }
            HookStatus.counted(FamilyNames.ACCENT_COLOR, PILLS);
            return pills;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ACCENT_COLOR, "saved filter", failure);
            return background;
        }
    }

    /** Whether [rgb] is a gray, its channels no more than {@link #NEUTRAL_SPREAD} apart. */
    static boolean neutral(int rgb) {
        int red = (rgb >> 16) & 0xff;
        int green = (rgb >> 8) & 0xff;
        int blue = rgb & 0xff;
        return Math.max(red, Math.max(green, blue)) - Math.min(red, Math.min(green, blue)) <= NEUTRAL_SPREAD;
    }

    /** [rgb]'s weighted brightness, 0 to 255, the one {@link #readsLight} reads. */
    private static int brightness(int rgb) {
        return (299 * ((rgb >> 16) & 0xff) + 587 * ((rgb >> 8) & 0xff) + 114 * (rgb & 0xff)) / 1000;
    }

    /**
     * The plain color [context]'s theme holds for {@link #ICON_ATTRIBUTE} with Icons in the accent color
     * on, or null with the switch off, HushGram paused, no context or no plain color there.
     */
    @Nullable
    private static Integer iconColor(@Nullable Context context) {
        if (context == null || AccentColor.picked() == null || !Settings.ACCENT_ICONS.get()) return null;
        int attr = id(context.getResources(), ICON_ATTRIBUTE, "attr", Utils.resourcePackage(context));
        TypedValue value = new TypedValue();
        if (attr == 0 || !context.getTheme().resolveAttribute(attr, value, true)
                || value.type < TypedValue.TYPE_FIRST_COLOR_INT || value.type > TypedValue.TYPE_LAST_COLOR_INT) {
            return null;
        }
        return value.data;
    }

    /**
     * The name of the style pointing [attribute] at the shade for the blue [value] holds, or null when
     * it holds no color or no accent blue. The patch names its styles the same way.
     */
    static String styleFor(String attribute, TypedValue value) {
        if (value.type < TypedValue.TYPE_FIRST_COLOR_INT || value.type > TypedValue.TYPE_LAST_COLOR_INT) return null;
        AccentColor.Role role = AccentColor.role(value.data);
        if (role == AccentColor.Role.NONE) return null;
        return "HushGramAccent_" + attribute.replace(':', '_') + "_" + role.name().toLowerCase(Locale.ROOT)
                + String.format(Locale.ROOT, "_%02x", value.data >>> 24);
    }

    /** What each listed attribute holds on [theme], as type and data, for the debug log. */
    private static String held(Resources resources, Resources.Theme theme, String listed, String app) {
        StringBuilder held = new StringBuilder();
        TypedValue value = new TypedValue();
        for (String attribute : listed.split(" ")) {
            int attr = attribute.startsWith("android:")
                    ? resources.getIdentifier(attribute.substring("android:".length()), "attr", "android")
                    : resources.getIdentifier(attribute, "attr", app);
            if (held.length() > 0) held.append(", ");
            held.append(attribute).append('=');
            if (attr == 0) held.append("no attribute");
            else if (!theme.resolveAttribute(attr, value, true)) held.append("unset");
            else held.append(value.type).append('/').append(Integer.toHexString(value.data));
        }
        return held.toString();
    }

    /** The style setting every shade attribute to [hue]'s colors. */
    static String paletteStyle(AccentHue hue) {
        return "HushGramAccentPalette_" + hue.name();
    }

    /** The style pointing Instagram's badge attribute at [hue]'s fill (#315). */
    static String badgeStyle(AccentHue hue) {
        return "HushGramAccentBadge_" + hue.name();
    }

    /** The style pointing Instagram's icon attribute at [hue]'s link shade for a dark theme or a light one (#8). */
    static String iconStyle(AccentHue hue, boolean dark) {
        return "HushGramAccentIcons_" + hue.name() + (dark ? "_dark" : "_light");
    }

    /** The style pointing Instagram's primary text attributes at [hue]'s link shade for a dark theme or a light one (#187). */
    static String textStyle(AccentHue hue, boolean dark) {
        return "HushGramAccentText_" + hue.name() + (dark ? "_dark" : "_light");
    }

    /** The style pointing Instagram's gray text attributes at [hue]'s softer link shade for a dark theme or a light one (#8). */
    static String subtextStyle(AccentHue hue, boolean dark) {
        return "HushGramAccentSubtext_" + hue.name() + (dark ? "_dark" : "_light");
    }

    /**
     * Lays [hue]'s text style for a [dark] theme or a light one onto [theme] right after its icon style
     * with Text in the accent color on (#187), counting it, or counting it missing on a build without
     * the text styles. With Gray text in the accent color on under it, the gray text style follows
     * (#8), counted the same way. Answers how many went on, for Text color's styles to follow (#1223).
     */
    private static int applyText(Resources resources, Resources.Theme theme, String app, AccentHue hue, boolean dark) {
        if (!Settings.ACCENT_TEXT.get()) return 0;
        int text = id(resources, textStyle(hue, dark), "style", app);
        if (text == 0) {
            HookStatus.counted(FamilyNames.ACCENT_COLOR, TEXT_MISSING);
            return 0;
        }
        theme.applyStyle(text, true);
        HookStatus.counted(FamilyNames.ACCENT_COLOR, TEXT);
        if (!Settings.ACCENT_SUBTEXT.get()) return 1;
        int subtext = id(resources, subtextStyle(hue, dark), "style", app);
        if (subtext == 0) {
            HookStatus.counted(FamilyNames.ACCENT_COLOR, SUBTEXT_MISSING);
            return 1;
        }
        theme.applyStyle(subtext, true);
        HookStatus.counted(FamilyNames.ACCENT_COLOR, SUBTEXT);
        return 2;
    }

    /** The style pointing the gradient Instagram's story rings read at [hue]'s shades (#187). */
    static String ringStyle(AccentHue hue) {
        return "HushGramAccentRings_" + hue.name();
    }

    /** The style pointing every stop of that gradient at [hue]'s fill, for Solid story rings (#519). */
    static String solidRingStyle(AccentHue hue) {
        return "HushGramAccentRingsSolid_" + hue.name();
    }

    /** The style pointing Instagram's background attributes at [hue]'s shades for a dark theme or a light one (#187). */
    static String backgroundStyle(AccentHue hue, boolean dark) {
        return "HushGramAccentBackgrounds_" + hue.name() + (dark ? "_dark" : "_light");
    }

    /** The style pointing Instagram's background attributes at its older look for a dark theme or a light one (#639). */
    static String classicStyle(boolean dark) {
        return dark ? "HushGramClassicBackgrounds_dark" : "HushGramClassicBackgrounds_light";
    }

    /**
     * Whether [theme] is a dark one: the icon color it holds, Instagram's primary text color, reads
     * light. Every color's dark icon shade reads light too and its light one dark, so a theme styled
     * twice keeps its shade. Without a plain color there, the screen's night mode decides.
     */
    static boolean dark(Context context, Resources.Theme theme, int iconAttribute) {
        TypedValue value = new TypedValue();
        if (theme.resolveAttribute(iconAttribute, value, true)
                && value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
            return readsLight(value.data);
        }
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Whether [rgb] is a light color, by its weighted brightness. */
    static boolean readsLight(int rgb) {
        int red = (rgb >> 16) & 0xff;
        int green = (rgb >> 8) & 0xff;
        int blue = rgb & 0xff;
        return 299 * red + 587 * green + 114 * blue > 127_500;
    }

    static int id(Resources resources, String name, String type, String app) {
        String key = type + "/" + app + ":" + name;
        synchronized (IDS) {
            Integer known = IDS.get(key);
            if (known != null) return known;
        }
        int found = resources.getIdentifier(name, type, app);
        synchronized (IDS) {
            IDS.put(key, found);
        }
        return found;
    }
}
