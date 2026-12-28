/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Writes each tab's name under its icon with Tab names on (#1038), the way YouTube's bar does.
 *
 * <p>The name is the one Instagram gives the tab for screen readers, in Instagram's language, up to its first
 * comma, which leaves out a count Instagram adds after it. It's drawn on the tab's own overlay, so no part of
 * Instagram's layout changes: the tab's views move up together, badges with their icon, just enough for the icon
 * and its name to sit in the middle of the tab, and the name goes under the icon. A tab too short for both draws
 * its name smaller, down to {@link #MIN_TEXT_SP}. A name too wide for its tab ends in an ellipsis. The open tab's
 * name is bold. The name takes the icon's color: the glass's when the glass recolors the icons, the icon's own
 * tint, the other icons' tint for Profile's picture, or the screen's text color.
 *
 * <p>{@link TabIcons} runs it on each frame after it sizes the icons, so the name sits under an icon of any size.
 * Turning it off, a pause, or anything thrown puts every tab back as Instagram left it.
 */
public final class TabNames {
    /** How big a name is drawn, in sp. */
    static final float TEXT_SP = 11f;
    /** The smallest a name gets in a short tab, in sp. */
    static final float MIN_TEXT_SP = 8f;
    /** The room between an icon and its name, in dp. */
    static final float GAP_DP = 2f;
    /** The room kept at each side of a name, in dp. */
    static final float SIDE_DP = 2f;
    static final String COUNT_NAMED = "tab names written";
    /** The most tabs looked at on one bar. */
    private static final int MAX_TABS = 10;
    /** What ends a tab's name in what Instagram says for it: a comma in the scripts Instagram writes in, or a new line. */
    private static final String ENDS = ",\u060c\u3001\uff0c\n";

    /** The names drawn here, by tab. */
    private static final WeakHashMap<View, Name> named = new WeakHashMap<>();
    /** The views moved up here, and how far. */
    private static final WeakHashMap<View, Float> lifted = new WeakHashMap<>();
    /** The tabs told not to clip here, so a badge moved up with its icon isn't cut off. */
    private static final WeakHashMap<ViewGroup, Boolean> unclipped = new WeakHashMap<>();

    private TabNames() {
    }

    /** Whether the names are written now: false while the settings aren't read, while paused, or with the switch off. */
    static boolean on() {
        if (!Utils.settingsReady() || HushgramPause.isPaused()) return false;
        return Settings.TAB_NAMES.get();
    }

    /**
     * Writes each tab's name on [bar] under its icon (the view [iconId], or [avatarId] on Profile) while [on], in
     * [color] or, at 0, the icon's own; else puts every tab back. Answers whether a tab changed.
     */
    static boolean apply(ViewGroup bar, int iconId, int avatarId, int color, boolean on) {
        if (!on) return putBack();
        boolean changed = false;
        int count = Math.min(bar.getChildCount(), MAX_TABS);
        int others = color != 0 ? 0 : firstTint(bar, iconId, avatarId);
        for (int i = 0; i < count; i++) changed |= name(bar.getChildAt(i), iconId, avatarId, color, others);
        return changed;
    }

    private static boolean name(View tab, int iconId, int avatarId, int color, int others) {
        View icon = TabIcons.iconOf(tab, iconId, avatarId);
        String text = icon == null || tab.getVisibility() != View.VISIBLE ? "" : nameOf(tab, icon);
        float[] span = text.isEmpty() ? null : drawnSpan(tab, icon);
        if (span == null || tab.getWidth() <= 0 || tab.getHeight() <= 0 || !(tab instanceof ViewGroup)) return forget(tab);
        ViewGroup group = (ViewGroup) tab;
        Name name = named.get(tab);
        boolean changed = false;
        if (name == null) {
            name = new Name();
            named.put(tab, name);
            tab.getOverlay().add(name);
            changed = true;
        }
        float density = tab.getResources().getDisplayMetrics().density;
        float size = sp(tab, TEXT_SP);
        boolean selected = tab.isSelected() || icon.isSelected();
        TextPaint paint = name.paint;
        // Measured as drawn, so the next frame finds the same place.
        paint.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        paint.setTextSize(size);
        Paint.FontMetrics metrics = paint.getFontMetrics();
        float gap = GAP_DP * density;
        float iconTall = span[1] - span[0];
        float textTall = metrics.descent - metrics.ascent;
        float room = tab.getHeight();
        if (iconTall + gap + textTall > room) {
            // A short tab: the name gets smaller, as far as it stays readable.
            size = Math.max(sp(tab, MIN_TEXT_SP), size * Math.max(0f, room - iconTall - gap) / textTall);
            paint.setTextSize(size);
            metrics = paint.getFontMetrics();
            textTall = metrics.descent - metrics.ascent;
        }
        float lift = lift(span[0], iconTall, gap + textTall, room);
        float baseline = span[1] + lift + gap - metrics.ascent;
        int shade = color != 0 ? color : iconColor(icon, others);
        changed |= name.set(text, shade, size, selected, tab.getWidth() - 2f * SIDE_DP * density, tab.getWidth() / 2f,
                baseline, tab.getWidth(), tab.getHeight());
        for (int i = 0; i < group.getChildCount(); i++) changed |= move(group.getChildAt(i), lift);
        if (lift != 0f && group.getClipChildren() && !unclipped.containsKey(group)) {
            unclipped.put(group, Boolean.TRUE);
            group.setClipChildren(false);
            changed = true;
        }
        if (changed) HookStatus.counted(FamilyNames.REELS_TAB, COUNT_NAMED);
        return changed;
    }

    /**
     * How far up (as a translation, so 0 or less) an icon whose drawing starts [top] into a tab [room] tall and is
     * [iconTall] tall moves so it and a name [nameTall] under it sit in the middle of the tab. Never down, and never
     * more than the name takes.
     */
    static float lift(float top, float iconTall, float nameTall, float room) {
        float blockTop = Math.max(0f, (room - iconTall - nameTall) / 2f);
        return Math.max(-nameTall, Math.min(0f, blockTop - top));
    }

    /** What Instagram says for [tab] (or its [icon]) to a screen reader, up to its first comma. Empty when it says nothing. */
    static String nameOf(View tab, View icon) {
        CharSequence said = tab.getContentDescription();
        if (TextUtils.isEmpty(said)) said = icon.getContentDescription();
        if (said == null) return "";
        String text = said.toString();
        for (int i = 0; i < text.length(); i++) {
            if (ENDS.indexOf(text.charAt(i)) >= 0) {
                text = text.substring(0, i);
                break;
            }
        }
        return text.trim();
    }

    /**
     * The top and bottom of what [icon] draws, in [tab]'s coordinates as laid out: its picture where it has one,
     * at the size {@link TabIcons} gives it, else the whole view, with the view's own scale. Moves given here don't
     * count. Null when [icon] isn't under [tab].
     */
    @Nullable
    static float[] drawnSpan(View tab, View icon) {
        float top = 0f;
        View at = icon;
        while (at != tab) {
            top += at.getTop();
            ViewParent parent = at.getParent();
            if (!(parent instanceof View)) return null;
            at = (View) parent;
        }
        RectF drawn;
        if (icon instanceof ImageView && TabIcons.hasPicture((ImageView) icon)) {
            ImageView image = (ImageView) icon;
            Drawable picture = image.getDrawable();
            drawn = new RectF(0, 0, picture.getIntrinsicWidth(), picture.getIntrinsicHeight());
            Matrix placing = TabIcons.placement(image, image.getScaleType(), image.getImageMatrix());
            placing.mapRect(drawn);
            drawn.offset(image.getPaddingLeft(), image.getPaddingTop());
        } else {
            drawn = new RectF(0, 0, icon.getWidth(), icon.getHeight());
        }
        float pivot = icon.getPivotY();
        float scale = icon.getScaleY();
        return new float[]{top + pivot + (drawn.top - pivot) * scale, top + pivot + (drawn.bottom - pivot) * scale};
    }

    /**
     * [icon]'s own color for its state: its tint where it has one, else [others], the color of the bar's other
     * icons, so Profile's picture gets the name color the rest have (white on Reels, #1038), else the screen's
     * text color.
     */
    static int iconColor(View icon, int others) {
        int tint = tintOf(icon);
        if (tint != 0) return tint;
        return others != 0 ? others : textColor(icon.getContext());
    }

    /** [icon]'s tint for its state, or 0 when it has none. */
    static int tintOf(@Nullable View icon) {
        if (icon instanceof ImageView) {
            ColorStateList tint = ((ImageView) icon).getImageTintList();
            if (tint != null) return tint.getColorForState(icon.getDrawableState(), tint.getDefaultColor());
        }
        return 0;
    }

    /** The tint of the first tab icon on [bar] that has one, or 0 when none does. */
    static int firstTint(ViewGroup bar, int iconId, int avatarId) {
        int count = Math.min(bar.getChildCount(), MAX_TABS);
        for (int i = 0; i < count; i++) {
            int tint = tintOf(TabIcons.iconOf(bar.getChildAt(i), iconId, avatarId));
            if (tint != 0) return tint;
        }
        return 0;
    }

    /** The screen's main text color, or white at night and black by day when the theme has none. */
    static int textColor(Context context) {
        TypedValue value = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.textColorPrimary, value, true)) {
            if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                return value.data;
            }
            if (value.resourceId != 0) {
                try {
                    return context.getColorStateList(value.resourceId).getDefaultColor();
                } catch (RuntimeException missing) {
                    // The day or night color below.
                }
            }
        }
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES ? Color.WHITE : Color.BLACK;
    }

    private static float sp(View view, float sp) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, view.getResources().getDisplayMetrics());
    }

    /**
     * Moves [view] [by] up, or back with [by] at 0. A move nobody here made is someone else's and stays, as does
     * the view, until it's back at 0. Answers whether it changed.
     */
    private static boolean move(View view, float by) {
        Float given = lifted.get(view);
        float now = view.getTranslationY();
        if (given != null && now != given) {
            lifted.remove(view);
            given = null;
        }
        if (given == null && now != 0f) return false;
        if (by == 0f) lifted.remove(view);
        else lifted.put(view, by);
        if (now == by) return false;
        view.setTranslationY(by);
        return true;
    }

    /** Takes [tab]'s name off and moves its views back. Answers whether it changed. */
    private static boolean forget(View tab) {
        Name name = named.remove(tab);
        boolean changed = false;
        if (name != null) {
            tab.getOverlay().remove(name);
            changed = true;
        }
        if (tab instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) tab;
            for (int i = 0; i < group.getChildCount(); i++) changed |= moveBack(group.getChildAt(i));
            if (unclipped.remove(group) != null && !group.getClipChildren()) {
                group.setClipChildren(true);
                changed = true;
            }
        }
        return changed;
    }

    private static boolean moveBack(View view) {
        Float given = lifted.remove(view);
        if (given == null || view.getTranslationY() != given) return false;
        view.setTranslationY(0f);
        return true;
    }

    /** Takes every name written here off and moves every tab's views back. Answers whether one changed. */
    static boolean putBack() {
        if (named.isEmpty() && lifted.isEmpty() && unclipped.isEmpty()) return false;
        boolean changed = false;
        for (Map.Entry<View, Name> each : new ArrayList<>(named.entrySet())) {
            View tab = each.getKey();
            if (tab == null) continue;
            tab.getOverlay().remove(each.getValue());
            changed = true;
        }
        named.clear();
        for (View view : new ArrayList<>(lifted.keySet())) {
            if (view != null) changed |= moveBack(view);
        }
        lifted.clear();
        for (ViewGroup group : new ArrayList<>(unclipped.keySet())) {
            if (group == null || group.getClipChildren()) continue;
            group.setClipChildren(true);
            changed = true;
        }
        unclipped.clear();
        return changed;
    }

    /** The name drawn on [tab] here, for tests, or null. */
    @Nullable
    static CharSequence shownForTests(View tab) {
        Name name = named.get(tab);
        return name == null ? null : name.shown;
    }

    /** The paint [tab]'s name is drawn with, for tests, or null. */
    @Nullable
    static TextPaint paintForTests(View tab) {
        Name name = named.get(tab);
        return name == null ? null : name.paint;
    }

    /** Where [tab]'s name sits on its line, for tests. */
    static float baselineForTests(View tab) {
        Name name = named.get(tab);
        return name == null ? Float.NaN : name.baseline;
    }

    /** One tab's name, drawn centered on the tab's overlay. */
    static final class Name extends Drawable {
        final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        CharSequence shown = "";
        private String text = "";
        private float wide = -1f;
        private float size = -1f;
        private int color;
        private boolean bold;
        float x;
        float baseline;

        Name() {
            paint.setTextAlign(Paint.Align.CENTER);
        }

        /** Takes what's drawn and where. Answers whether it changed. */
        boolean set(String text, int color, float size, boolean bold, float wide, float x, float baseline, int width,
                    int height) {
            boolean changed = !text.equals(this.text) || this.color != color || this.size != size
                    || this.bold != bold || this.wide != wide || this.x != x || this.baseline != baseline
                    || getBounds().width() != width || getBounds().height() != height;
            if (!changed) return false;
            paint.setColor(color);
            paint.setTextSize(size);
            paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            this.text = text;
            this.color = color;
            this.bold = bold;
            this.size = size;
            this.wide = wide;
            this.x = x;
            this.baseline = baseline;
            shown = TextUtils.ellipsize(text, paint, Math.max(0f, wide), TextUtils.TruncateAt.END);
            setBounds(0, 0, width, height);
            invalidateSelf();
            return true;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            if (shown.length() == 0) return;
            canvas.drawText(shown, 0, shown.length(), x, baseline, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter filter) {
            paint.setColorFilter(filter);
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
