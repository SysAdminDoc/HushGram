/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.InputStream;
import java.util.Collections;
import java.util.Map;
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
 * styles there are, so the cycle stays as it was. These places:
 * <ul>
 *   <li>{@link #cardWidth}: the share of the story's width a feed post's card takes, picked where the
 *   composer sizes the sticker. Reels and Instagram's other sizes keep theirs.</li>
 *   <li>{@link #cornerRadius}: the card's corner radius, read once as the drawable is built.</li>
 *   <li>{@link #cardShadow}: a soft shadow drawn under the card right before Instagram draws the
 *   card itself, in each style that draws it flat. The style with Instagram's own shadow is left
 *   alone.</li>
 *   <li>{@link #namePaint}: the name under or above the card in a semibold face, where
 *   Instagram thickens its regular face, with a soft shadow under it. With "Your font on shared posts"
 *   on, the face is the font file picked for it at that weight, or the first of your story fonts until
 *   one is picked, as before it had a file of its own.</li>
 *   <li>{@link #nameSize} and {@link #nameBuilt}: where the sticker's constructor returns. Instagram
 *   gives the name its size and its own shadow after {@link #namePaint}, so the iOS size goes in
 *   through the name's own setter there, which lays it out again, and the look's shadow goes back on.
 *   The Name size slider scales that size from half the iOS size to half again (#1284).
 *   A build where the patch can't place these keeps Instagram's size and shadow.</li>
 *   <li>{@link #avatar} and {@link #avatarRing}: in place of the sticker's draws of the post owner's
 *   profile picture and the ring one style draws around it, so Hide the picture on shared posts can
 *   leave them out (#1064). That switch works with or without the look.</li>
 * </ul>
 *
 * <p>The Shadow strength slider scales both shadows' darkness, from none to three times the look.
 * The card's shadow reads it as each card is drawn. The name's is set as the sticker is built, and
 * set again as a card is drawn only when the slider or the density has moved since, so a sticker made
 * before a change follows it and nothing else on the name's paint is touched.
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
    /**
     * The Name size slider's range, in percent of {@link #NAME_SCALE}'s iOS size (#1284): half of it to half again,
     * which is 40% to 120% of Instagram's size.
     */
    static final int LEAST_NAME_SIZE = 50;
    static final int MOST_NAME_SIZE = 150;
    /**
     * How far the shadow under the name blurs, in dp. Tight and a little low, as iOS draws it, so the
     * name reads as lifted off a light story rather than wrapped in a glow (#968).
     */
    static final float NAME_SHADOW_DP = 1.5f;
    /** How far the shadow sits below the name, in dp. */
    static final float NAME_SHADOW_DROP_DP = 1f;
    /** How dark the name's shadow is, of 255: close to iOS's darkest under the name at this blur. */
    static final int NAME_SHADOW_ALPHA = 0xC0;
    /** Shadow strength for the look as measured, in percent; the slider goes from none to three times it. */
    static final int FULL_STRENGTH = 100;
    static final int MOST_STRENGTH = 300;

    /** What's counted for each card made wider, card rounded, shadow drawn and name set semibold. */
    static final String WIDENED = "feed post card made wider";
    static final String ROUNDED = "card corners set";
    static final String SHADOWED = "card shadow drawn";
    static final String NAMED = "name set in semibold";
    static final String NAME_SHADOWED = "name shadow set";
    static final String NAME_SIZED = "name set to the iOS size";
    static final String NAME_FINISHED = "name shadow set after Instagram's";
    static final String NAME_FONT = "name set in your story font";
    static final String NAME_OWN_FONT = "name set in your shared post font";
    /** What's counted for each draw of the picture or its ring left out (#1064). */
    static final String AVATAR_HIDDEN = "shared post picture left out";

    /** Where the hooks are counted when one throws. */
    static final String WIDTH_HOOK = "shared post width";
    static final String CORNER_HOOK = "shared post corners";
    static final String SHADOW_HOOK = "shared post shadow";
    static final String NAME_HOOK = "shared post name";
    static final String NAME_SIZE_HOOK = "shared post name size";
    static final String NAME_BUILT_HOOK = "shared post name shadow";
    static final String AVATAR_HOOK = "shared post picture";

    /** The folder in Instagram's own files where the font picked for shared posts is kept, and its name there. */
    static final String DIRECTORY = "hushgram-shared-post-font";
    static final String FILE = "font";

    /** The shadow's paint for the last density and opacity drawn at; never changed once made. */
    private static volatile ShadowPaint shadow;

    /** The names' paints the look has set, each with the {@link #shadowKey} of the shadow it last set there. */
    private static final Map<Paint, Long> NAMES = Collections.synchronizedMap(new WeakHashMap<>());

    /** The names' paints the look has sized, each with the size it answered, so none is shrunk twice. */
    private static final Map<Paint, Float> SIZED = Collections.synchronizedMap(new WeakHashMap<>());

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
     * in [cardPaint]. Sets the names' shadows again when the slider has moved since they were set, then
     * draws the card's soft shadow first, under it, as faded as the card is. Never throws.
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
     * shared posts" on, and casts a soft shadow under it. Instagram sets the name's size and its own
     * shadow after this, so {@link #nameSize} and {@link #nameBuilt} finish the name. Never throws.
     */
    public static void namePaint(Paint paint) {
        try {
            HookStatus.invoked(FamilyNames.SHARED_POST_LOOK);
            if (paint == null || !on()) return;
            Typeface base = paint.getTypeface();
            if (base == null) base = Typeface.DEFAULT;
            Typeface semibold = Typeface.create(base, NAME_WEIGHT, base.isItalic());
            Typeface own = null;
            Typeface ours = null;
            if (Settings.IOS_SHARED_POST_FONT.get()) {
                own = font();
                ours = own != null ? Fonts.styled(own, semibold) : StoryFonts.stickerFont(semibold);
            }
            paint.setTypeface(ours != null ? ours : semibold);
            paint.setFakeBoldText(false);
            float density = density();
            int alpha = nameShadowAlpha(strength());
            Long before = NAMES.put(paint, shadowKey(alpha, density));
            HookStatus.counted(FamilyNames.SHARED_POST_LOOK, NAMED);
            if (ours != null) HookStatus.counted(FamilyNames.SHARED_POST_LOOK, own != null ? NAME_OWN_FONT : NAME_FONT);
            if (shadeName(paint, alpha, density, hadShadow(before))) {
                HookStatus.counted(FamilyNames.SHARED_POST_LOOK, NAME_SHADOWED);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARED_POST_LOOK, NAME_HOOK, failure);
        }
    }

    /**
     * Injected where the sticker's constructor returns, once Instagram has given the name [paint] its
     * own size (#968). Answers the size the sticker then lays the name out at through the name's own
     * setter: the iOS size, 80% of Instagram's, scaled by the Name size slider (#1284), or Instagram's as
     * it is while the look is off. A size the look already set is answered as it is, so a name is never
     * shrunk twice. The slider shows on the next sticker built. Never throws.
     */
    public static float nameSize(Paint paint) {
        if (paint == null) return 0f;
        float size = paint.getTextSize();
        try {
            HookStatus.invoked(FamilyNames.SHARED_POST_LOOK);
            if (!on()) return size;
            Float set = SIZED.get(paint);
            if (set != null && set == size) return size;
            float ios = size * nameScale(nameSizePercent());
            SIZED.put(paint, ios);
            HookStatus.counted(FamilyNames.SHARED_POST_LOOK, NAME_SIZED);
            return ios;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARED_POST_LOOK, NAME_SIZE_HOOK, failure);
            return size;
        }
    }

    /**
     * Injected where the sticker's constructor returns, right after {@link #nameSize}. Instagram sets
     * its own shadow on the name after {@link #namePaint} has run, so this sets the look's again at
     * the slider's strength. At 0% it takes off only a shadow the look set, as {@link #namePaint} does.
     * Never throws.
     */
    public static void nameBuilt(Paint paint) {
        try {
            HookStatus.invoked(FamilyNames.SHARED_POST_LOOK);
            if (paint == null || !on()) return;
            float density = density();
            int alpha = nameShadowAlpha(strength());
            Long before = NAMES.put(paint, shadowKey(alpha, density));
            if (shadeName(paint, alpha, density, hadShadow(before))) {
                HookStatus.counted(FamilyNames.SHARED_POST_LOOK, NAME_FINISHED);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARED_POST_LOOK, NAME_BUILT_HOOK, failure);
        }
    }

    /**
     * Injected in place of each of the sticker's draws of the post owner's profile picture [picture]
     * (#1064). Draws it as Instagram would, unless Hide the picture on shared posts is on. The name
     * isn't moved, so it stays where it was. Never throws: a failed check draws the picture.
     */
    public static void avatar(Canvas canvas, Bitmap picture, @Nullable Rect from, RectF to, Paint paint) {
        if (hidesAvatar()) return;
        canvas.drawBitmap(picture, from, to, paint);
    }

    /**
     * Injected in place of the ring the sticker draws around the profile picture in the style that
     * rings it (#1064). Drawn as Instagram would, unless Hide the picture on shared posts is on.
     */
    public static void avatarRing(Canvas canvas, float x, float y, float radius, Paint paint) {
        if (hidesAvatar()) return;
        canvas.drawCircle(x, y, radius, paint);
    }

    /** Whether the picture and its ring are left off, counted each time. Off, paused, unread or failing: no. */
    static boolean hidesAvatar() {
        try {
            HookStatus.invoked(FamilyNames.SHARED_POST_LOOK);
            if (!Utils.settingsReady() || !Settings.HIDE_SHARED_POST_AVATAR.get()) return false;
            HookStatus.counted(FamilyNames.SHARED_POST_LOOK, AVATAR_HIDDEN);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARED_POST_LOOK, AVATAR_HOOK, failure);
            return false;
        }
    }

    /** The card's share of the story's width: the iOS share for Instagram's feed post default, any other as it is. */
    static float width(float stock) {
        return stock == STOCK_WIDTH ? WIDTH : stock;
    }

    /**
     * The share of Instagram's size the name takes with the Name size slider at [percent] of the iOS size (#1284),
     * the slider's range kept: 0.8 at 100, 0.4 at 50, 1.2 at 150.
     */
    static float nameScale(int percent) {
        int kept = Math.max(LEAST_NAME_SIZE, Math.min(MOST_NAME_SIZE, percent));
        return NAME_SCALE * kept / 100f;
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

    /** The name shadow the look sets at [alpha] and [density], as one value: the opacity high, the density's bits low. */
    static long shadowKey(int alpha, float density) {
        return ((long) alpha << 32) | (Float.floatToRawIntBits(density) & 0xffffffffL);
    }

    /** Whether the look had set a shadow on a name before, from the {@link #shadowKey} it kept, or null. */
    private static boolean hadShadow(@Nullable Long key) {
        return key != null && (key >>> 32) > 0;
    }

    /**
     * Sets the look's shadow on the name's [paint] at [alpha]. At 0 it takes off only a shadow the look
     * set itself ([hadOne]), so a shadow Instagram set stays. Answers whether one is set.
     */
    private static boolean shadeName(Paint paint, int alpha, float density, boolean hadOne) {
        if (alpha <= 0) {
            if (hadOne) paint.clearShadowLayer();
            return false;
        }
        paint.setShadowLayer(nameShadowBlur(density), 0f, nameShadowDrop(density), Color.argb(alpha, 0, 0, 0));
        return true;
    }

    /** Sets again the shadow of every name the look has set whose slider strength or density has moved since. */
    private static void shadeNames(float density) {
        int alpha = nameShadowAlpha(strength());
        long key = shadowKey(alpha, density);
        synchronized (NAMES) {
            for (Map.Entry<Paint, Long> name : NAMES.entrySet()) {
                Long before = name.getValue();
                if (before != null && before == key) continue;
                shadeName(name.getKey(), alpha, density, hadShadow(before));
                name.setValue(key);
            }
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
        SIZED.clear();
        font = null;
        fontMark = null;
    }

    /** The Shadow strength slider's percent, kept within its range. */
    static int strength() {
        Integer saved = Settings.IOS_SHARED_POST_SHADOW.get();
        if (saved == null) return FULL_STRENGTH;
        return Math.max(0, Math.min(MOST_STRENGTH, saved));
    }

    /** The Name size slider's percent of the iOS size (#1284), the look's own 100 while it's unread. */
    static int nameSizePercent() {
        Integer saved = Settings.IOS_SHARED_POST_NAME_SIZE.get();
        return saved == null ? 100 : saved;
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
