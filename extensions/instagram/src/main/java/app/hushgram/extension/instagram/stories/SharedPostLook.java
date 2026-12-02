/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "iOS look for shared posts" patch: a post shared to your story gets the card the
 * iPhone app draws for it, in the story composer and so on the story you post (#968).
 *
 * <p>Instagram draws the shared post as one sticker drawable per style, and a tap on the sticker
 * cycles through them. The patch changes what each style is built and drawn with, never which
 * styles there are, so the cycle stays as it was. Four places:
 * <ul>
 *   <li>{@link #cardWidth}: the share of the story's width a feed post's card takes, picked where the
 *   composer sizes the sticker. Reels and Instagram's other sizes keep theirs.</li>
 *   <li>{@link #cornerRadius}: the card's corner radius, read once as the drawable is built.</li>
 *   <li>{@link #cardShadow}: a soft shadow drawn under the card right before Instagram draws the
 *   card itself, in each style that draws it flat. The style with Instagram's own shadow is left
 *   alone.</li>
 *   <li>{@link #namePaint}: the name under or above the card in a semibold face, where Instagram
 *   thickens its regular face.</li>
 * </ul>
 *
 * <p>Nothing here asks Instagram for anything. Every hook fails open: off, paused, the settings
 * not read yet, or anything thrown, and Instagram's own values and drawing go through.
 */
public final class SharedPostLook {
    // The iOS look, measured on the iPhone app's story of a shared post (#968). Tune these here.

    /** Share of the story's width a feed post's card takes in Instagram's composer. */
    static final float STOCK_WIDTH = 0.8f;
    /** Share of the story's width the card takes on iOS. */
    static final float WIDTH = 0.89f;
    /** Instagram's corner radius for the card, in dp. */
    static final float STOCK_CORNER_DP = 12f;
    /** The card's corner radius on iOS, in dp. */
    static final float CORNER_DP = 10f;
    /** How far the shadow under the card blurs, in dp. */
    static final float SHADOW_DP = 6f;
    /** How far the shadow sits below the card, in dp. */
    static final float SHADOW_DROP_DP = 1.5f;
    /** How dark the shadow is at its darkest, of 255, under a card drawn at full opacity. */
    static final int SHADOW_ALPHA = 0x30;
    /** The weight of the name's face; 600 is semibold. */
    static final int NAME_WEIGHT = 600;

    /** What's counted for each card made wider, card rounded, shadow drawn and name set semibold. */
    static final String WIDENED = "feed post card made wider";
    static final String ROUNDED = "card corners set";
    static final String SHADOWED = "card shadow drawn";
    static final String NAMED = "name set in semibold";

    /** Where the hooks are counted when one throws. */
    static final String WIDTH_HOOK = "shared post width";
    static final String CORNER_HOOK = "shared post corners";
    static final String SHADOW_HOOK = "shared post shadow";
    static final String NAME_HOOK = "shared post name";

    /** The shadow's paint for the last density and opacity drawn at; never changed once made. */
    private static volatile ShadowPaint shadow;

    private SharedPostLook() {
    }

    /**
     * Injected where the story composer picks the share of the story's width a shared post's card
     * takes, right after Instagram loads its 0.8 for a feed post. Answers the iOS share instead.
     * Never throws.
     */
    public static float cardWidth(float stock) {
        try {
            HookStatus.invoked(FamilyNames.SHARED_POST_LOOK);
            if (!on()) return stock;
            float width = width(stock);
            if (width != stock) HookStatus.counted(FamilyNames.SHARED_POST_LOOK, WIDENED);
            return width;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARED_POST_LOOK, WIDTH_HOOK, failure);
            return stock;
        }
    }

    /**
     * Injected where the shared post's sticker keeps its card's corner radius, in pixels, as it's
     * built. Answers the iOS radius. Never throws.
     */
    public static float cornerRadius(float stock) {
        try {
            HookStatus.invoked(FamilyNames.SHARED_POST_LOOK);
            if (!on()) return stock;
            HookStatus.counted(FamilyNames.SHARED_POST_LOOK, ROUNDED);
            return corner(stock);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARED_POST_LOOK, CORNER_HOOK, failure);
            return stock;
        }
    }

    /**
     * Injected right before the shared post's sticker draws its card [card] with the post's picture
     * in [cardPaint]. Draws the card's soft shadow first, under it, as faded as the card is.
     * Never throws.
     */
    public static void cardShadow(Canvas canvas, Path card, Paint cardPaint) {
        try {
            HookStatus.invoked(FamilyNames.SHARED_POST_LOOK);
            if (canvas == null || card == null || cardPaint == null || !on() || card.isEmpty()) return;
            int alpha = shadowAlpha(cardPaint.getAlpha());
            if (alpha <= 0) return;
            float density = density();
            Paint paint = shadowPaint(density, alpha);
            int saved = canvas.save();
            try {
                canvas.translate(0f, shadowDrop(density));
                canvas.drawPath(card, paint);
            } finally {
                canvas.restoreToCount(saved);
            }
            HookStatus.counted(FamilyNames.SHARED_POST_LOOK, SHADOWED);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARED_POST_LOOK, SHADOW_HOOK, failure);
        }
    }

    /**
     * Injected right after the shared post's sticker makes its name's paint [paint] fake bold. Sets
     * a semibold face in its place. Never throws.
     */
    public static void namePaint(Paint paint) {
        try {
            HookStatus.invoked(FamilyNames.SHARED_POST_LOOK);
            if (paint == null || !on()) return;
            Typeface base = paint.getTypeface();
            if (base == null) base = Typeface.DEFAULT;
            paint.setTypeface(Typeface.create(base, NAME_WEIGHT, base.isItalic()));
            paint.setFakeBoldText(false);
            HookStatus.counted(FamilyNames.SHARED_POST_LOOK, NAMED);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARED_POST_LOOK, NAME_HOOK, failure);
        }
    }

    /** The card's share of the story's width: the iOS share for Instagram's feed post default, any other as it is. */
    static float width(float stock) {
        return stock == STOCK_WIDTH ? WIDTH : stock;
    }

    /** The corner radius in pixels for Instagram's [stock] one, which is 12 dp at the screen's density. */
    static float corner(float stock) {
        return stock * CORNER_DP / STOCK_CORNER_DP;
    }

    /** How far the shadow blurs, in pixels, at [density]. */
    static float shadowBlur(float density) {
        return SHADOW_DP * density;
    }

    /** How far the shadow sits below the card, in pixels, at [density]. */
    static float shadowDrop(float density) {
        return SHADOW_DROP_DP * density;
    }

    /** The shadow's opacity under a card drawn at [cardAlpha], both of 255. */
    static int shadowAlpha(int cardAlpha) {
        return SHADOW_ALPHA * Math.max(0, Math.min(255, cardAlpha)) / 255;
    }

    /** The screen's density, from Instagram's resources, or the system's before they're known. */
    static float density() {
        Context context = Utils.getContext();
        Resources resources = context != null ? context.getResources() : Resources.getSystem();
        return resources.getDisplayMetrics().density;
    }

    private static Paint shadowPaint(float density, int alpha) {
        ShadowPaint last = shadow;
        if (last != null && last.density == density && last.alpha == alpha) return last.paint;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(alpha, 0, 0, 0));
        paint.setMaskFilter(new BlurMaskFilter(shadowBlur(density), BlurMaskFilter.Blur.NORMAL));
        shadow = new ShadowPaint(density, alpha, paint);
        return paint;
    }

    private static boolean on() {
        return Utils.settingsReady() && Settings.IOS_SHARED_POST_LOOK.get();
    }

    private static final class ShadowPaint {
        final float density;
        final int alpha;
        final Paint paint;

        ShadowPaint(float density, int alpha, Paint paint) {
            this.density = density;
            this.alpha = alpha;
            this.paint = paint;
        }
    }
}
