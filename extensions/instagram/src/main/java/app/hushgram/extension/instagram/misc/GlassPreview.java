/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;

/**
 * A sample of the glass tab bar for the settings page (#391): the pill on its own, with nothing drawn behind it,
 * in the look, tint and outline the rows under it hold. Its tabs wear Instagram's own icons, found by name in the
 * app it runs in, with Home picked under the highlight. While Tint intensity is dragged its row feeds the value in
 * here ({@link #live}), so the sample moves with the thumb and the saved value follows on release. The glass takes
 * the color picked under Tint color (#875), as the bar does, and the icons the shade that reads on it. With the
 * liquid look on, Search sits in a glass circle of its own, as on the bar. Nothing here throws.
 */
public final class GlassPreview extends View {
    /** The slider that feeds the sample while it's dragged. */
    public static final int TINT = 0;

    /** The sample's height, inside the row's padding. */
    public static final int STAGE_DP = 72;
    /** The pill's height, centered in the sample. */
    public static final int PILL_DP = 56;
    /** How far the highlight keeps inside the pill, above and below. */
    static final int HIGHLIGHT_INSET_DP = 6;
    /** The widest the highlight is drawn, however much of the pill a tab has. */
    static final int HIGHLIGHT_MAX_DP = 64;
    static final int ICON_DP = 24;
    /** A tab with none of its icons in the app is a dot this size. */
    static final float DOT_DP = 4.5f;

    /** Instagram's tabs in its order, each by the names its icon has had, the picked Home filled. */
    private static final String[][] TABS = {
            {"instagram_home_pano_filled_24", "instagram_home_filled_24"},
            {"instagram_reels_pano_outline_24", "instagram_reels_outline_24"},
            {"instagram_direct_pano_outline_24", "instagram_direct_outline_24"},
            {"instagram_search_pano_outline_24", "instagram_search_outline_24"},
            {"instagram_user_circle_pano_outline_24", "instagram_user_circle_outline_24"}};
    private static final int SEARCH = 3;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path glassShape = new Path();
    private final RectF pill = new RectF();
    private final RectF circle = new RectF();
    private final RectF capsule = new RectF();
    private final RectF edge = new RectF();
    private final float density;
    private int live = -1;
    private int base = 0xff000000;
    private boolean apart;
    @Nullable private Drawable[] icons;

    public GlassPreview(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setContentDescription(app.hushgram.extension.shared.L10n.t("Preview of the tab bar"));
    }

    /** The color the bar sits on, which says whether the sample's glass is dark or light. */
    public void setBase(int color) {
        base = color | 0xff000000;
        invalidate();
    }

    /** The color the sample's glass sits on. */
    public int base() {
        return base;
    }

    /** Draws Tint intensity ([slider] {@link #TINT}) at [value] until released with -1, ahead of the saved value. */
    public void live(int slider, int value) {
        if (slider != TINT) return;
        live = value;
        invalidate();
    }

    /** The tint strength in percent the sample draws with. */
    public int tintPercent() {
        return live >= 0 ? live : Settings.GLASS_TAB_BAR_OPACITY.get();
    }

    /**
     * The tint the sample draws with: the one picked under Tint color (#875), where AMOLED black turns frosted white
     * over a light page, as on the bar (#1001).
     */
    private GlassTint tint() {
        return GlassTabBar.tintOver(GlassTabBar.tintPicked(), base);
    }

    /** The color the sample's glass is made from, under the tint picked under Tint color (#875). */
    public int glass() {
        GlassTint tint = tint();
        return GlassTabBar.glassColor(getContext(), base, tint,
                tint == GlassTint.CUSTOM ? Settings.GLASS_TAB_BAR_TINT_CUSTOM.get() : null);
    }

    /** The tint over the pill: the bar's frosted one, since nothing is drawn behind the sample to blur. */
    public int pillTint() {
        return GlassTabBar.glassFill(glass(), tint() == GlassTint.AMOLED, false, tintPercent() / 100f);
    }

    /** Whether Search sits in a circle of its own beside the pill, as the liquid look puts it. */
    static boolean searchApart() {
        return Settings.GLASS_TAB_BAR_LIQUID.get() && !Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.get();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        setMeasuredDimension(width, Math.round(STAGE_DP * density) + getPaddingTop() + getPaddingBottom());
    }

    /**
     * The sample keeps inside the row's padding, which the settings page sets to its card's text column, so the
     * card shows all round it (#391). The pill runs across that column and sits in the middle of the row's height.
     */
    @Override
    protected void onDraw(Canvas canvas) {
        int width = getWidth() - getPaddingLeft() - getPaddingRight();
        int height = getHeight() - getPaddingTop() - getPaddingBottom();
        if (width <= 0 || height <= 0) return;
        int saved = canvas.save();
        try {
            canvas.translate(getPaddingLeft(), getPaddingTop());
            arrange(width, height);
            drawSample(canvas);
        } catch (Throwable failure) {
            Logger.printDebug(() -> "Glass preview: could not draw: " + failure);
        } finally {
            canvas.restoreToCount(saved);
            paint.setShader(null);
        }
    }

    /**
     * Lays the pill, Search's circle when it has one, and the highlight out in a [width] by [height] sample. The
     * tabs share the pill evenly and the highlight is centered on the first, so it lines up whatever the width.
     */
    private void arrange(int width, int height) {
        float tall = PILL_DP * density;
        float top = (height - tall) / 2f;
        apart = searchApart();
        float right = width;
        if (apart) {
            circle.set(width - tall, top, width, top + tall);
            right = circle.left - GlassTabBar.SEARCH_GAP_DP * density;
        }
        pill.set(0, top, right, top + tall);
        float slot = pill.width() / tabsInPill();
        float inset = HIGHLIGHT_INSET_DP * density;
        float wide = Math.max(0f, Math.min(slot - inset, HIGHLIGHT_MAX_DP * density));
        float first = tabCenter(0, slot);
        capsule.set(first - wide / 2f, top + inset, first + wide / 2f, top + tall - inset);
    }

    private int tabsInPill() {
        return apart ? TABS.length - 1 : TABS.length;
    }

    /** The middle of the [shown]th tab in the pill, the tabs [slot] apart. */
    private float tabCenter(int shown, float slot) {
        return pill.left + slot * (shown + 0.5f);
    }

    private void drawSample(Canvas canvas) {
        float round = pill.height() / 2f;
        glassShape.rewind();
        glassShape.addRoundRect(pill, round, round, Path.Direction.CW);
        if (apart) glassShape.addOval(circle, Path.Direction.CW);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        float marker = capsule.height() / 2f;
        int icon;
        if (GlassTabBar.material()) {
            // The Material look (#720): the pill solid in the bar's surface color, its marker, no sheen or edge.
            boolean dark = GlassTabBar.isDark(base);
            int[] colors = GlassTabBar.materialColors(getContext(), dark);
            int surface = colors[0];
            paint.setColor((surface & 0x00ffffff) | (GlassTabBar.scaledAlpha(Color.alpha(surface), tintPercent() / 100f) << 24));
            canvas.drawPath(glassShape, paint);
            paint.setColor(colors[1]);
            canvas.drawRoundRect(capsule, marker, marker, paint);
            icon = dark ? Color.WHITE : GlassTabBar.ICON_ON_LIGHT;
        } else {
            int glass = glass();
            paint.setColor(pillTint());
            canvas.drawPath(glassShape, paint);
            boolean dark = GlassTabBar.isDark(glass);
            // AMOLED black has no sheen, as on the bar (#875).
            if (tint() != GlassTint.AMOLED) {
                // A shader is drawn at the paint color's alpha, so it starts from opaque rather than the tint's.
                // It thins with Tint intensity as the bar's does, so the sample is even top to bottom at 0 (#875).
                int sheen = dark ? 0x30ffffff : 0x66ffffff;
                int scaled = GlassTabBar.scaledAlpha(Color.alpha(sheen), Math.min(1f, tintPercent() / 100f));
                paint.setColor(0xffffffff);
                paint.setShader(new LinearGradient(0, pill.top, 0, pill.bottom, (sheen & 0x00ffffff) | (scaled << 24),
                        0x00ffffff, Shader.TileMode.CLAMP));
                canvas.drawPath(glassShape, paint);
                paint.setShader(null);
            }
            paint.setColor(GlassTabBar.highlight(glass));
            canvas.drawRoundRect(capsule, marker, marker, paint);
            if (GlassTabBar.outlined()) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, density));
                paint.setColor(GlassTabBar.edge(glass));
                outline(canvas, pill);
                if (apart) outline(canvas, circle);
                outline(canvas, capsule);
                paint.setStyle(Paint.Style.FILL);
            }
            icon = dark ? Color.WHITE : GlassTabBar.ICON_ON_LIGHT;
        }
        drawTabs(canvas, icon);
    }

    /** A thin line just inside [shape]'s rounded edge. */
    private void outline(Canvas canvas, RectF shape) {
        edge.set(shape);
        edge.inset(density / 2f, density / 2f);
        canvas.drawRoundRect(edge, edge.height() / 2f, edge.height() / 2f, paint);
    }

    /** Each tab's icon in [color], spread evenly along the pill, and Search in its circle when it has one. */
    private void drawTabs(Canvas canvas, int color) {
        float slot = pill.width() / tabsInPill();
        int shown = 0;
        for (int tab = 0; tab < TABS.length; tab++) {
            if (apart && tab == SEARCH) continue;
            drawTab(canvas, tab, tabCenter(shown, slot), pill.centerY(), color);
            shown++;
        }
        if (apart) drawTab(canvas, SEARCH, circle.centerX(), circle.centerY(), color);
    }

    private void drawTab(Canvas canvas, int tab, float x, float y, int color) {
        Drawable glyph = icon(tab);
        if (glyph == null) {
            paint.setColor(color);
            canvas.drawCircle(x, y, DOT_DP * density, paint);
            return;
        }
        float half = ICON_DP * density / 2f;
        glyph.setBounds(Math.round(x - half), Math.round(y - half), Math.round(x + half), Math.round(y + half));
        glyph.setTint(color);
        glyph.draw(canvas);
    }

    /** [tab]'s icon from the app the sample runs in, looked up once, or null where it has none of the names. */
    @Nullable
    private Drawable icon(int tab) {
        Drawable[] found = icons;
        if (found == null) {
            found = new Drawable[TABS.length];
            Context context = getContext();
            String owner = Utils.resourcePackage(context);
            for (int at = 0; at < TABS.length; at++) {
                for (String name : TABS[at]) {
                    int id = context.getResources().getIdentifier(name, "drawable", owner);
                    Drawable drawable = id == 0 ? null : context.getDrawable(id);
                    if (drawable == null) continue;
                    found[at] = drawable.mutate();
                    break;
                }
            }
            icons = found;
        }
        return found[tab];
    }
}
