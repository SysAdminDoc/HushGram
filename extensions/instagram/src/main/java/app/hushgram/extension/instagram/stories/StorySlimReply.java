/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.feed.GlassTopBar;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;

/**
 * Slimmer reply bar on stories (#1145): the Send message box at the bottom of other people's stories
 * loses its outlined box, its words get a little bigger and grayer, and a small message icon sits in
 * front of them. Like, Share and everything else stay as they are.
 *
 * <p>{@link StoryReplyBox}'s keeper hands each box it finds here before the frame draws, while the
 * switch is on and the reply box isn't hidden. The first text in the box, its hint, takes the look.
 * A box with the glass of Glass reply box on stories keeps its glass, and a box holding the focus,
 * where a reply is being typed, gets Instagram's look back until it lets go. With the switch off or
 * HushGram paused, each box gets back what it had, unless Instagram changed it since.
 */
final class StorySlimReply {
    /** How much larger the words get. */
    static final float TEXT_SCALE = 1.1f;
    /** How much of the words' color shows, of 255: about 60%. */
    static final int TEXT_ALPHA = 153;
    /** The icon's side and the gap after it, in dp. */
    static final int ICON_DP = 20;
    static final int GAP_DP = 8;
    /** How far into the box the first text is looked for. */
    private static final int DEPTH = 4;

    /** Each box given the look, with what it had before. Weakly, as Instagram drops a story's views as it pages. */
    private static final Map<View, Saved> SLIMMED = new WeakHashMap<>();

    private StorySlimReply() {
    }

    /** Whether the switch is on. Reads off while paused or before the settings are read. */
    static boolean on() {
        return Utils.settingsReady() && Settings.SLIM_STORY_REPLY_BAR.get();
    }

    /** What a box and its words had before the look. */
    private static final class Saved {
        @Nullable final Drawable background;
        final WeakReference<TextView> words;
        final float textSize;
        @Nullable final ColorStateList textColors;
        @Nullable final ColorStateList hintColors;
        final Drawable[] drawables;
        final int padding;

        Saved(View box, @Nullable TextView words) {
            background = box.getBackground();
            this.words = new WeakReference<>(words);
            textSize = words == null ? 0f : words.getTextSize();
            textColors = words == null ? null : words.getTextColors();
            hintColors = words == null ? null : words.getHintTextColors();
            drawables = words == null ? new Drawable[4] : words.getCompoundDrawablesRelative();
            padding = words == null ? 0 : words.getCompoundDrawablePadding();
        }
    }

    /** Gives each of [boxes] the look, or Instagram's back while it holds the focus. */
    static void slim(List<WeakReference<View>> boxes) {
        for (WeakReference<View> held : boxes) {
            View box = held.get();
            if (box != null) slim(box);
        }
    }

    static void slim(View box) {
        if (box.hasFocus()) {
            unslim(box);
            return;
        }
        Saved saved;
        synchronized (SLIMMED) {
            saved = SLIMMED.get(box);
            if (saved == null) {
                saved = new Saved(box, wordsOf(box));
                SLIMMED.put(box, saved);
            }
        }
        if (box.getBackground() != null && !GlassTopBar.boxShowing(box)) box.setBackground(null);
        TextView words = saved.words.get();
        if (words == null) return;
        Drawable[] now = words.getCompoundDrawablesRelative();
        if (!(now[0] instanceof Icon)) {
            float density = words.getResources().getDisplayMetrics().density;
            words.setCompoundDrawablesRelative(new Icon(density), now[1], now[2], now[3]);
            words.setCompoundDrawablePadding(Math.round(GAP_DP * density));
        }
        float size = saved.textSize * TEXT_SCALE;
        if (size > 0f && words.getTextSize() != size) words.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        if (saved.textColors != null && words.getTextColors() == saved.textColors) {
            words.setTextColor(saved.textColors.withAlpha(TEXT_ALPHA));
        }
        if (saved.hintColors != null && words.getHintTextColors() == saved.hintColors) {
            words.setHintTextColor(saved.hintColors.withAlpha(TEXT_ALPHA));
        }
    }

    /** Puts back what each box given the look had. */
    static void unslimAll() {
        List<View> boxes;
        synchronized (SLIMMED) {
            if (SLIMMED.isEmpty()) return;
            boxes = new ArrayList<>(SLIMMED.keySet());
        }
        for (View box : boxes) {
            if (box != null) unslim(box);
        }
    }

    /** Puts back what [box] had, where Instagram hasn't changed it since. */
    static void unslim(View box) {
        Saved saved;
        synchronized (SLIMMED) {
            saved = SLIMMED.remove(box);
        }
        if (saved == null) return;
        if (box.getBackground() == null && saved.background != null) box.setBackground(saved.background);
        TextView words = saved.words.get();
        if (words == null) return;
        Drawable[] now = words.getCompoundDrawablesRelative();
        if (now[0] instanceof Icon) {
            words.setCompoundDrawablesRelative(saved.drawables[0], now[1], now[2], now[3]);
            words.setCompoundDrawablePadding(saved.padding);
        }
        if (saved.textSize > 0f && words.getTextSize() == saved.textSize * TEXT_SCALE) {
            words.setTextSize(TypedValue.COMPLEX_UNIT_PX, saved.textSize);
        }
        if (saved.textColors != null) words.setTextColor(saved.textColors);
        if (saved.hintColors != null) words.setHintTextColor(saved.hintColors);
    }

    /** The first text shown in [box], at most {@link #DEPTH} levels down, or null. */
    @Nullable
    static TextView wordsOf(View box) {
        ArrayDeque<View> level = new ArrayDeque<>();
        level.add(box);
        for (int depth = 0; depth <= DEPTH && !level.isEmpty(); depth++) {
            ArrayDeque<View> next = new ArrayDeque<>();
            for (View view : level) {
                if (view instanceof TextView && view.getVisibility() == View.VISIBLE) return (TextView) view;
                if (!(view instanceof ViewGroup)) continue;
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) next.add(group.getChildAt(i));
            }
            level = next;
        }
        return null;
    }

    static void forgetForTests() {
        synchronized (SLIMMED) {
            SLIMMED.clear();
        }
    }

    /** A speech bubble's square: a rounded outline with two lines of text in it, white like the buttons beside it. */
    static final class Icon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF square = new RectF();
        private final int side;

        Icon(float density) {
            side = Math.round(ICON_DP * density);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(1.6f * density);
            paint.setColor(0xFFFFFFFF);
            setBounds(0, 0, side, side);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            float unit = bounds.width() / 24f;
            square.set(bounds.left + 2.5f * unit, bounds.top + 3.5f * unit, bounds.left + 21.5f * unit, bounds.top + 20.5f * unit);
            canvas.drawRoundRect(square, 5 * unit, 5 * unit, paint);
            canvas.drawLine(bounds.left + 7.5f * unit, bounds.top + 9.5f * unit, bounds.left + 16.5f * unit, bounds.top + 9.5f * unit, paint);
            canvas.drawLine(bounds.left + 7.5f * unit, bounds.top + 14.5f * unit, bounds.left + 12.5f * unit, bounds.top + 14.5f * unit, paint);
        }

        @Override
        public int getIntrinsicWidth() {
            return side;
        }

        @Override
        public int getIntrinsicHeight() {
            return side;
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
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
