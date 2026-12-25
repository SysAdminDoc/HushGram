/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.annotation.TargetApi;
import android.content.Context;
import android.os.Build;

import androidx.annotation.Nullable;

import app.hushgram.extension.shared.Utils;

/**
 * Material You's shades for the "Accent color" patch (#187, #264): {@link AccentHue#WALLPAPER} takes
 * the phone's wallpaper palette in place of a fixed color.
 *
 * <p>Each part an accent blue plays takes the tone nearest the blue's own. On Android 12 and 13 that's
 * a step of the first accent family: tone 50 fills a button (white text on it reads at about 4.5 to 1,
 * better than on Instagram's blue), tone 40 is the fill held down and the link on a light screen, tone
 * 20 the dim fill on a dark one, tone 80 the link on a dark screen and tone 95 the pale pill. Android 14
 * names the scheme's roles (#1223), and a theme or contrast setting moves them off those steps, so
 * there each part takes its role: primary fills a button and links on a light screen, primary's dark
 * one links on a dark screen, the containers are the dim fill and the pale pill, and the fixed variant
 * one step under primary is the fill held down. The patch's theme styles point at the same system
 * colors, values-v31 and values-v34, so both halves agree.
 *
 * <p>The tones are read again each time an activity's theme gets the accent, so a new wallpaper shows
 * once Instagram opens a screen after a restart, as every color change does. Before Android 12 there
 * is no palette, and the wallpaper choice leaves Instagram's blue.
 */
public final class MaterialYou {
    /** The system color each part takes, in {@link AccentColor.Role}'s order after NONE. */
    @TargetApi(Build.VERSION_CODES.S)
    private static final class Tones {
        static final int[] COLORS = {
                android.R.color.system_accent1_500, // fill
                android.R.color.system_accent1_600, // pressed
                android.R.color.system_accent1_800, // dim
                android.R.color.system_accent1_600, // link on a light screen
                android.R.color.system_accent1_200, // link on a dark screen
                android.R.color.system_accent1_50, // pale
        };
    }

    /** The role token each part takes on Android 14 and newer, in the same order. */
    @TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private static final class Roles {
        static final int[] COLORS = {
                android.R.color.system_primary_light, // fill
                android.R.color.system_on_primary_fixed_variant, // pressed
                android.R.color.system_primary_container_dark, // dim
                android.R.color.system_primary_light, // link on a light screen
                android.R.color.system_primary_dark, // link on a dark screen
                android.R.color.system_primary_container_light, // pale
        };
    }

    /** The shades last read, without alpha, or null before the first read. */
    @Nullable
    private static volatile int[] shades;

    /** Set while this thread is in {@link #read}. */
    private static final ThreadLocal<Boolean> READING = new ThreadLocal<>();

    private MaterialYou() {
    }

    /** Whether this Android has a wallpaper palette. */
    public static boolean available() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
    }

    /**
     * The system colors the parts take on Android [sdk], in {@link AccentColor.Role}'s order after NONE:
     * the role tokens from Android 14, the first accent family's steps on 12 and 13, and null before.
     */
    @Nullable
    static int[] colors(int sdk) {
        if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return Roles.COLORS.clone();
        return sdk >= Build.VERSION_CODES.S ? Tones.COLORS.clone() : null;
    }

    /**
     * The system color the glass of the bars takes under the wallpaper's tint on Android [sdk], over a
     * dark bar or a light one, or 0 before Android 12. A deep tone sits under the light icons of a dark
     * bar and a pale one under the dark icons of a light bar. Android 17 names the primary meant for the
     * other surface, inverse primary, for exactly that contrast. Android 14 to 16 take the dark scheme's
     * container and the fixed dim tone, and 12 and 13 the accent family's steps 700 and 200.
     */
    @TargetApi(Build.VERSION_CODES.CINNAMON_BUN)
    public static int glass(int sdk, boolean overDark) {
        if (sdk >= Build.VERSION_CODES.CINNAMON_BUN) {
            return overDark ? android.R.color.system_inverse_primary_dark : android.R.color.system_inverse_primary_light;
        }
        if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return overDark ? android.R.color.system_primary_container_dark : android.R.color.system_primary_fixed_dim;
        }
        if (sdk >= Build.VERSION_CODES.S) {
            return overDark ? android.R.color.system_accent1_700 : android.R.color.system_accent1_200;
        }
        return 0;
    }

    /**
     * The wallpaper's shade for each part, in {@link AccentColor.Role}'s order after NONE, or null before
     * Android 12 or when they can't be read. The first ask reads them from the app.
     */
    @Nullable
    static int[] shades() {
        int[] known = shades;
        if (known != null || !available()) return known;
        return read(Utils.getContext());
    }

    /** Reads the shades from [context]'s resources and keeps them. Null when they can't be read. */
    @Nullable
    static int[] read(@Nullable Context context) {
        int[] colors = colors(Build.VERSION.SDK_INT);
        if (context == null || colors == null) return null;
        READING.set(Boolean.TRUE);
        try {
            int[] read = new int[colors.length];
            for (int i = 0; i < read.length; i++) read[i] = context.getColor(colors[i]) & 0xffffff;
            shades = read;
            return read;
        } finally {
            READING.remove();
        }
    }

    /**
     * Whether this thread is asking for a tone. Instagram's Resources hand it to {@link AccentColor#color}
     * like any other color, and a wallpaper can give a tone that's one of Instagram's blues (#435).
     */
    static boolean reading() {
        return READING.get() != null;
    }

    /** Forgets the shades read, for tests. */
    static void reset() {
        shades = null;
    }
}
