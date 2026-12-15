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

import androidx.annotation.Nullable;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.misc.Fonts;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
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
 *   <li>{@link #namePaint}: the name under or above the card in a semibold face at the iOS size, where
 *   Instagram thickens its regular face, with a soft shadow under it. With "Your font on shared posts"
 *   on, the face is the font file picked for it at that weight.</li>
 * </ul>
 *
 * <p>The Shadow strength slider scales both shadows' darkness, from none to three times the look.
 * The card's shadow reads it as each card is drawn, and so does the name's: Instagram can set its
 * own shadow on the name's paint after the sticker is built, so each draw sets the look's back.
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
    /**
     * The name's size against Instagram's. Measured at the same screen width, the name is about 3.1% of
     * it tall on Android and 2.5% on iOS (#968).
     */
    static final float NAME_SCALE = 0.8f;
    /** How far the shadow under the name blurs, in dp. Soft, so white text on a light story doesn't look embossed. */
    static final float NAME_SHADOW_DP = 4f;
    /** How far the shadow sits below the name, in dp. */
    static final float NAME_SHADOW_DROP_DP = 0.5f;
    /** How dark the name's shadow is, of 255. */
    static final int NAME_SHADOW_ALPHA = 0x55;
    /** Shadow strength for the look as measured, in percent; the slider goes from none to three times it. */
    static final int FULL_STRENGTH = 100;
    static final int MOST_STRENGTH = 300;

    /** What's counted for each card made wider, card rounded, shadow drawn and name set semibold. */
    static final String WIDENED = "feed post card made wider";
    static final String ROUNDED = "card corners set";
    static final String SHADOWED = "card shadow drawn";
    static final String NAMED = "name set in semibold";
    static final String NAME_SHADOWED = "name shadow set";
    static final String NAME_FONT = "name set in your shared post font";

    /** Where the hooks are counted when one throws. */
    static final String WIDTH_HOOK = "shared post width";
    static final String CORNER_HOOK = "shared post corners";
    static final String SHADOW_HOOK = "shared post shadow";
    static final String NAME_HOOK = "shared post name";

    /** The folder in Instagram's own files where the font picked for shared posts is kept, and its name there. */
    static final String DIRECTORY = "hushgram-shared-post-font";
    static final String FILE = "font";

    /** The shadow's paint for the last density and opacity drawn at; never changed once made. */
    private static volatile ShadowPaint shadow;

    /** The names' paints the look has set, so each card drawn can set their shadow again. */
    private static final Set<Paint> NAMES = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    /** The picked font as last loaded, and the kept file's size and time it was read at. */
    @Nullable
    private static volatile Typeface font;
    @Nullable
    private static volatile String fontMark;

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
     * in [cardPaint]. Sets the names' shadows at the slider's strength again, then draws the card's
     * soft shadow first, under it, as faded as the card is. Never throws.
     */
    public static void cardShadow(Canvas canvas, Path card, Paint cardPaint) {
        try {
            HookStatus.invoked(FamilyNames.SHARED_POST_LOOK);
            if (canvas == null || card == null || cardPaint == null || !on() || card.isEmpty()) return;
            float density = density();
            shadeNames(density);
            int alpha = shadowAlphaAt(cardPaint.getAlpha(), strength());
            if (alpha <= 0) return;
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
     * a semibold face in its place, the font picked for shared posts at that weight with "Your font on
     * shared posts" on, makes the name the iOS size and casts a soft shadow under it. Never throws.
     */
    public static void namePaint(Paint paint) {
        try {
            HookStatus.invoked(FamilyNames.SHARED_POST_LOOK);
            if (paint == null || !on()) return;
            Typeface base = paint.getTypeface();
            if (base == null) base = Typeface.DEFAULT;
            Typeface semibold = Typeface.create(base, NAME_WEIGHT, base.isItalic());
            Typeface picked = Settings.IOS_SHARED_POST_FONT.get() ? font() : null;
            Typeface ours = picked != null ? Fonts.styled(picked, semibold) : null;
            paint.setTypeface(ours != null ? ours : semibold);
            paint.setFakeBoldText(false);
            paint.setTextSize(paint.getTextSize() * NAME_SCALE);
            HookStatus.counted(FamilyNames.SHARED_POST_LOOK, NAMED);
            if (ours != null) HookStatus.counted(FamilyNames.SHARED_POST_LOOK, NAME_FONT);
            NAMES.add(paint);
            if (shadeName(paint, density())) HookStatus.counted(FamilyNames.SHARED_POST_LOOK, NAME_SHADOWED);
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

    /** The shadow's opacity under a card drawn at [cardAlpha], both of 255, at the look's own strength. */
    static int shadowAlpha(int cardAlpha) {
        return shadowAlphaAt(cardAlpha, FULL_STRENGTH);
    }

    /** The same at [percent] of the look's strength, never past 255. */
    static int shadowAlphaAt(int cardAlpha, int percent) {
        int card = Math.max(0, Math.min(255, cardAlpha));
        return Math.min(255, SHADOW_ALPHA * card * Math.max(0, percent) / (255 * FULL_STRENGTH));
    }

    /** The name's shadow's opacity, of 255, at [percent] of the look's strength. */
    static int nameShadowAlpha(int percent) {
        return Math.min(255, NAME_SHADOW_ALPHA * Math.max(0, percent) / FULL_STRENGTH);
    }

    /** How far the name's shadow blurs, in pixels, at [density]. */
    static float nameShadowBlur(float density) {
        return NAME_SHADOW_DP * density;
    }

    /** How far the name's shadow sits below it, in pixels, at [density]. */
    static float nameShadowDrop(float density) {
        return NAME_SHADOW_DROP_DP * density;
    }

    /** Sets the look's shadow on the name's [paint] at the slider's strength, or none at 0%. Answers whether one is set. */
    private static boolean shadeName(Paint paint, float density) {
        int alpha = nameShadowAlpha(strength());
        if (alpha <= 0) {
            paint.clearShadowLayer();
            return false;
        }
        paint.setShadowLayer(nameShadowBlur(density), 0f, nameShadowDrop(density), Color.argb(alpha, 0, 0, 0));
        return true;
    }

    /** Sets every name the look has set its shadow again, in case Instagram set its own since or the slider moved. */
    private static void shadeNames(float density) {
        List<Paint> names;
        synchronized (NAMES) {
            if (NAMES.isEmpty()) return;
            names = new ArrayList<>(NAMES);
        }
        for (Paint name : names) {
            if (name != null) shadeName(name, density);
        }
    }

    /** The font picked for shared posts as a Typeface, read again when it's replaced, or null without one that loads. */
    @Nullable
    static Typeface font() {
        Context context = Utils.getContext();
        if (context == null) return null;
        File file = kept(context);
        if (!Fonts.readyForRead(file.getParentFile()) || !file.isFile()) return null;
        String mark = file.length() + "x" + file.lastModified();
        Typeface known = font;
        if (known != null && mark.equals(fontMark)) return known;
        try {
            Typeface loaded = Fonts.load(file);
            if (loaded == null) return null;
            font = loaded;
            fontMark = mark;
            return loaded;
        } catch (Exception failure) {
            Logger.printInfo(() -> "Shared post look: the kept font didn't load", failure);
            return null;
        }
    }

    /** Where the font picked for shared posts is kept. */
    static File kept(Context context) {
        return new File(new File(context.getFilesDir(), DIRECTORY), FILE);
    }

    /**
     * Copies a picked file into Instagram's storage in place of the one kept before, if it's a font
     * that loads. Answers false, keeping what was there, otherwise. Off the main thread.
     */
    public static boolean store(Context context, InputStream input) {
        return Fonts.keep(input, kept(context));
    }

    /** A private stage that does not replace the font kept for shared posts. */
    @Nullable
    public static Fonts.Prepared prepare(Context context, InputStream input) {
        return Fonts.prepare(input, kept(context).getParentFile());
    }

    public static boolean prepareInstall(Context context, Fonts.Prepared prepared) {
        return prepared.prepareTarget(kept(context));
    }

    /** Takes back what this process read and set, for a test. */
    static void resetForTests() {
        NAMES.clear();
        font = null;
        fontMark = null;
    }

    /** The Shadow strength slider's percent, kept within its range. */
    static int strength() {
        Integer saved = Settings.IOS_SHARED_POST_SHADOW.get();
        if (saved == null) return FULL_STRENGTH;
        return Math.max(0, Math.min(MOST_STRENGTH, saved));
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
