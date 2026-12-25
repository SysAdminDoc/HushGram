/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.content.Context;
import android.content.res.Resources;

import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.StringSetting;

/**
 * Text color, Link color and Divider color (#1223): colors typed for parts of the theme, none to start,
 * each going only where the accent color already goes.
 *
 * <p>Text color takes the place of the icons' shade in the text style Text in the accent color lays on,
 * and in the gray text style at the same 70% with Gray text on too. Link color takes the place of the
 * picked color's link shades: in the theme through the patch's link style, which points the link shades'
 * attributes at colors of its own, and in the color hooks through {@link AccentColor#answer}. HushGram's
 * own reads of the link shade, the icons' among them, keep it. Divider color goes onto Instagram's
 * separator and divider attributes on each theme the accent color goes onto.
 *
 * <p>The patch adds a color for each, named after {@link #PREFIX} and holding a stand-in, and
 * {@link CustomAccent} gives them the typed colors through the same resource table a typed accent color
 * takes. So like that one they need Android 11 or newer, and a change shows after a restart.
 */
public final class AccentParts {
    /** What every color the patch adds for a part is named after, as the patch's PART_COLOR_PREFIX has it. */
    static final String PREFIX = CustomAccent.PREFIX + "part_";

    /** The patch's styles for each part. */
    static final String TEXT_STYLE = "HushGramPartText";
    static final String SUBTEXT_STYLE = "HushGramPartSubtext";
    static final String LINK_STYLE = "HushGramPartLink";
    static final String DIVIDER_STYLE = "HushGramPartDivider";

    /** What's counted each time a part's style goes onto a theme. */
    static final String TEXT = "themes given the typed text color";
    static final String SUBTEXT = "themes given the typed text color for gray text";
    static final String LINK = "themes given the typed link color";
    static final String DIVIDERS = "themes given the typed divider color";

    /** What's counted when a part's color is typed but the colors can't load here (Android 10 and older, or none listed). */
    static final String KEPT = "themes keeping their parts' colors, the typed colors can't load";

    /** What's counted when a part's color is typed but the build has no style for it. */
    static final String MISSING = "themes keeping a part's color, its style is missing";

    private AccentParts() {
    }

    /** The color typed for text without alpha, or null for none. */
    @Nullable
    public static Integer text() {
        return typed(Settings.ACCENT_TEXT_COLOR);
    }

    /** The color typed for links without alpha, or null for none. */
    @Nullable
    public static Integer link() {
        return typed(Settings.ACCENT_LINK_COLOR);
    }

    /** The color typed for dividers without alpha, or null for none. */
    @Nullable
    public static Integer divider() {
        return typed(Settings.ACCENT_DIVIDER_COLOR);
    }

    @Nullable
    private static Integer typed(StringSetting setting) {
        String color = CustomAccent.normalize(setting.get());
        return color == null ? null : Integer.parseInt(color.substring(1), 16);
    }

    /** Whether [name] is one of the colors the patch adds for a part. */
    static boolean named(String name) {
        return name.startsWith(PREFIX);
    }

    /**
     * The color the patch's part color [name] takes, with its alpha, or null for a name that isn't a
     * part's or a part with no color typed. The patch names them, after {@link #PREFIX}: {@code text};
     * {@code subtext}, the text color at {@link CustomAccent#SUBTEXT_ALPHA}; {@code divider}; and
     * {@code link_on_light_<alpha>} and {@code link_on_dark_<alpha>}, the link color with the alpha of the
     * link shade it stands for.
     */
    @Nullable
    static Integer colorFor(String name) {
        if (!named(name)) return null;
        String rest = name.substring(PREFIX.length());
        Integer text = text();
        if (rest.equals("text")) return text == null ? null : 0xff000000 | text;
        if (rest.equals("subtext")) return text == null ? null : CustomAccent.SUBTEXT_ALPHA << 24 | text;
        Integer divider = divider();
        if (rest.equals("divider")) return divider == null ? null : 0xff000000 | divider;
        if (!rest.startsWith("link_on_light_") && !rest.startsWith("link_on_dark_")) return null;
        Integer link = link();
        String alpha = rest.substring(rest.lastIndexOf('_') + 1);
        if (link == null || alpha.length() != 2) return null;
        int high = Character.digit(alpha.charAt(0), 16);
        int low = Character.digit(alpha.charAt(1), 16);
        return high < 0 || low < 0 ? null : (high * 16 + low) << 24 | link;
    }

    /**
     * Lays the typed parts' styles onto [context]'s theme after the accent color's: Text color's only
     * where [textLaid] says Text in the accent color's style went on, and its gray text one only where
     * [subtextLaid] says the gray text style did. Gives the assets the typed colors first, through the
     * patch's custom colors [customNames], and leaves the theme when they can't take them. Counts each.
     */
    static void apply(Context context, boolean textLaid, boolean subtextLaid, @Nullable String customNames) {
        boolean text = textLaid && text() != null;
        boolean link = link() != null;
        boolean divider = divider() != null;
        if (!text && !link && !divider) return;
        if (!CustomAccent.loadParts(context, customNames)) {
            HookStatus.counted(FamilyNames.ACCENT_COLOR, KEPT);
            return;
        }
        Resources resources = context.getResources();
        Resources.Theme theme = context.getTheme();
        String app = Utils.resourcePackage(context);
        if (text) lay(resources, theme, app, TEXT_STYLE, TEXT);
        if (text && subtextLaid) lay(resources, theme, app, SUBTEXT_STYLE, SUBTEXT);
        if (link) lay(resources, theme, app, LINK_STYLE, LINK);
        if (divider) lay(resources, theme, app, DIVIDER_STYLE, DIVIDERS);
    }

    private static void lay(Resources resources, Resources.Theme theme, String app, String style, String counted) {
        int id = AccentTheme.id(resources, style, "style", app);
        if (id == 0) {
            HookStatus.counted(FamilyNames.ACCENT_COLOR, MISSING);
            return;
        }
        theme.applyStyle(id, true);
        HookStatus.counted(FamilyNames.ACCENT_COLOR, counted);
    }
}
