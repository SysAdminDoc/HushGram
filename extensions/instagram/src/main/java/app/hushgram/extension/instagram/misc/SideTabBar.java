/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewParent;

import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * The strip down the side of a tablet's screen that holds the tabs (#1250), for Accent color, Pure black
 * dark mode and Glass tab bar.
 *
 * <p>On a big screen Instagram moves its tabs off the bar along the bottom onto a strip down the side, which
 * it inflates the first time the window is big. Instagram paints the bar and the strip the theme's page
 * color itself, but only when the Reels tab opens or closes. Until then the strip keeps its layout's own
 * color, so it stood out from a page Backgrounds in the accent color, Classic colors or Pure black painted.
 * As the strip is inflated it takes the color the bar along the bottom has: the theme's page color, or the
 * glass's color under Tint color with Glass tab bar on. Instagram's own later repaints keep going through,
 * and its page color keeps the glass's color, so the strip stays matched after a visit to Reels.
 *
 * <p>Changes nothing while none of those is painting, HushGram is paused, the settings aren't ready or
 * anything is thrown.
 */
public final class SideTabBar {
    /** The theme attribute Instagram paints its tab bar and the strip with, Prism's page color. */
    static final String PAGE = "igds_color_background_primary";

    /** The strip's layout root, which holds the strip and its shadow. */
    static final String CONTAINER = "ls_vertical_nav_bar_container";

    /** Counted each time a strip takes the bar's color. */
    static final String PAINTED = "Side tab bar given the tab bar's color";

    private SideTabBar() {
    }

    /**
     * Injected right after Instagram finds the strip in its freshly inflated layout, with the strip. Gives it,
     * and a solid background on the layout root around it, the bar's color. Never throws.
     */
    public static void rail(@Nullable View rail) {
        rail(rail, SettingsStatus.glassTabBar(), SettingsStatus.accentColor(), SettingsStatus.pureBlack());
    }

    /** {@link #rail(View)} with which of the three patches are in, [glass], [accent] and [pureBlack]. */
    static void rail(@Nullable View rail, boolean glass, boolean accent, boolean pureBlack) {
        String family = glass ? FamilyNames.GLASS_TAB_BAR : accent ? FamilyNames.ACCENT_COLOR : FamilyNames.PURE_BLACK;
        try {
            if (rail == null || !Utils.settingsReady() || !(glass || accent || pureBlack)) return;
            Context context = rail.getContext();
            Integer page = pageColor(context);
            if (page == null) return;
            Integer tinted = glass ? glassColor(context, page) : null;
            if (tinted == null) {
                family = backgrounds(context, accent, pureBlack);
                if (family == null) return;
            }
            HookStatus.invoked(family);
            paint(rail, page, tinted == null ? page : tinted);
            HookStatus.counted(family, PAINTED);
        } catch (Throwable failure) {
            HookStatus.threw(family, "side tab bar", failure);
        }
    }

    /**
     * Gives [rail] a {@link Strip} of [bar] over a page of [page], and the same to its parent when that's the
     * strip's layout root with a solid color of its own.
     */
    static void paint(View rail, int page, int bar) {
        rail.setBackground(new Strip(page, bar));
        ViewParent parent = rail.getParent();
        if (!(parent instanceof View)) return;
        View root = (View) parent;
        int container = AccentTheme.id(root.getResources(), CONTAINER, "id", Utils.resourcePackage(root.getContext()));
        if (container == 0 || root.getId() != container) return;
        Drawable background = root.getBackground();
        if (background instanceof ColorDrawable && ((ColorDrawable) background).getAlpha() == 0xff) {
            root.setBackground(new Strip(page, bar));
        }
    }

    /**
     * The glass's color under the picked tint over a page of [page] with Glass tab bar on, or null for
     * Instagram's own tint or the glass off.
     */
    @Nullable
    static Integer glassColor(Context context, int page) {
        if (!Settings.GLASS_TAB_BAR.get()) return null;
        GlassTint tint = GlassTabBar.tintOver(GlassTabBar.tintNow(), page);
        if (tint == null || tint == GlassTint.INSTAGRAM) return null;
        String custom = tint == GlassTint.CUSTOM ? Settings.GLASS_TAB_BAR_TINT_CUSTOM.get() : null;
        return GlassTabBar.glassColor(context, page, tint, custom) | 0xff000000;
    }

    /**
     * The patch painting the page for [context], whose color the strip then takes, or null for none:
     * Accent color while Backgrounds in the accent color or Classic colors is on ([accent] in), and Pure
     * black in a dark theme ([pureBlack] in).
     */
    @Nullable
    static String backgrounds(Context context, boolean accent, boolean pureBlack) {
        if (accent && (Settings.CLASSIC_COLORS.get() || (AccentColor.picked() != null && Settings.ACCENT_BACKGROUNDS.get()))) {
            return FamilyNames.ACCENT_COLOR;
        }
        boolean dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        return pureBlack && dark ? FamilyNames.PURE_BLACK : null;
    }

    /** The opaque color [context]'s theme holds for {@link #PAGE}, or null for none. */
    @Nullable
    static Integer pageColor(Context context) {
        Resources resources = context.getResources();
        int attribute = AccentTheme.id(resources, PAGE, "attr", Utils.resourcePackage(context));
        if (attribute == 0) return null;
        TypedArray values = context.getTheme().obtainStyledAttributes(new int[] {attribute});
        try {
            if (!values.hasValue(0)) return null;
            int color = values.getColor(0, 0);
            return color >>> 24 == 0xff ? color : null;
        } finally {
            values.recycle();
        }
    }

    /**
     * The strip's background: a plain color that answers Instagram's page color, which its code sets the strip
     * back to as the Reels tab closes, with the bar's color. Every other color, such as the Reels tab's own,
     * shows as Instagram set it. View.setBackgroundColor sets the color on a plain color background in place,
     * so the strip keeps this one.
     */
    static final class Strip extends ColorDrawable {
        private final int page;
        private final int bar;

        Strip(int page, int bar) {
            super();
            this.page = page;
            this.bar = bar;
            super.setColor(bar);
        }

        @Override
        public void setColor(int color) {
            super.setColor(color == page ? bar : color);
        }
    }
}
