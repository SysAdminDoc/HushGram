/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.preference.Preference;

/**
 * The coloured tiles the main page's rows lead with (#970): a rounded square per category, in the
 * colours of the redesign StarDust-rs drew, with the row's glyph in white over it. A category
 * page's large tile is the same colour. The glyph says nothing the title doesn't, so a screen
 * reader skips the tile.
 */
final class CategoryTiles {
    /** A row's tile, and how far its glyph sits in from the tile's edge. */
    static final int TILE_DP = 30;
    static final int GLYPH_INSET_DP = 6;
    static final int RADIUS_DP = 8;
    /** The tile at the start of a category's page, the size of the home page's logo. */
    static final int HERO_TILE_DP = SettingsHeader.LOGO_DP;
    static final int HERO_INSET_DP = 10;
    static final int HERO_RADIUS_DP = 12;

    // Sampled from the middle of each tile of the redesign's main page.
    static final int INDIGO = 0xFF6C6AE8;
    static final int PURPLE = 0xFFB661E1;
    static final int GREEN = 0xFF46CC68;
    static final int CYAN = 0xFF44B4E8;
    static final int TEAL = 0xFF42B7CC;
    static final int PINK = 0xFFFF4064;
    static final int RED = 0xFFFF4C42;
    static final int ORANGE = 0xFFFF9E17;
    static final int GREY = 0xFF98989C;

    private CategoryTiles() {
    }

    /**
     * The tile colour [preference] wears on the main page, or 0 for a row that keeps its line icon:
     * a category's row while it opens the category, the two view switches, and the rows that end
     * the page. If your account gets suspended wears red, like the risk marks.
     */
    static int color(Preference preference) {
        if (preference instanceof HushgramPreferenceFragment.Heading) {
            HushgramPreferenceFragment.Heading heading = (HushgramPreferenceFragment.Heading) preference;
            if (!heading.collapsible) return 0;
            return HushgramPreferenceFragment.SUSPENDED_KEY.equals(heading.getKey()) ? RED : of(heading);
        }
        String key = preference.getKey();
        if (HushgramPreferenceFragment.VIEW_TOGGLE_KEY.equals(key) || HushgramPreferenceFragment.GRID_TOGGLE_KEY.equals(key)) {
            return GREY;
        }
        if (HushgramPreferenceFragment.REPORT_ROW_KEY.equals(key)) return ORANGE;
        if (HushgramPreferenceFragment.SUPPORT_ROW_KEY.equals(key)) return PINK;
        return 0;
    }

    /** [heading]'s colour, by its icon. Two categories draw the clock, told apart by their group. */
    static int of(HushgramPreferenceFragment.Heading heading) {
        return forCategory(heading.icon, heading.group);
    }

    static int forCategory(String icon, int group) {
        if (SettingsIcons.PRIVACY.equals(icon)) return INDIGO;
        if (SettingsIcons.AI.equals(icon)) return PURPLE;
        if (SettingsIcons.CHATS.equals(icon)) return GREEN;
        if (SettingsIcons.FEED.equals(icon)) return CYAN;
        if (SettingsIcons.EXPLORE.equals(icon)) return TEAL;
        if (SettingsIcons.REELS.equals(icon)) return PINK;
        if (SettingsIcons.STORIES.equals(icon)) return PURPLE;
        if (SettingsIcons.NETWORK.equals(icon)) return TEAL;
        if (SettingsIcons.COMMENTS.equals(icon)) return CYAN;
        if (SettingsIcons.PERSON.equals(icon)) return INDIGO;
        if (SettingsIcons.NOTIFICATIONS.equals(icon)) return RED;
        // Viewing history is purple among the content; Version warnings is indigo with the app's own.
        if (SettingsIcons.UPDATES.equals(icon)) return group == CategoryGroups.HUSHGRAM ? INDIGO : PURPLE;
        if (SettingsIcons.PLAYBACK.equals(icon)) return ORANGE;
        if (SettingsIcons.STORAGE.equals(icon) || SettingsIcons.DOWNLOADS.equals(icon)
                || SettingsIcons.BATTERY.equals(icon)) return GREEN;
        if (SettingsIcons.LAYOUT.equals(icon) || SettingsIcons.TAB_BAR.equals(icon)) return INDIGO;
        // Not in the redesign, which came before it: glass reads as the light blue.
        if (SettingsIcons.LIQUID_GLASS.equals(icon)) return CYAN;
        if (SettingsIcons.SETTINGS.equals(icon) || SettingsIcons.BUILD.equals(icon)) return INDIGO;
        if (SettingsIcons.TOOLS.equals(icon)) return TEAL;
        if (SettingsIcons.PAUSE.equals(icon)) return GREEN;
        return GREY;
    }

    /** A rounded square of [color] with [radiusDp] corners, as big as the view it's drawn behind. */
    static Drawable tile(Context context, int color, int radiusDp) {
        GradientDrawable tile = new GradientDrawable();
        tile.setColor(color);
        tile.setCornerRadius(radiusDp * context.getResources().getDisplayMetrics().density);
        return tile;
    }

    /** A row's tile. */
    static Drawable tile(Context context, int color) {
        return tile(context, color, RADIUS_DP);
    }
}
