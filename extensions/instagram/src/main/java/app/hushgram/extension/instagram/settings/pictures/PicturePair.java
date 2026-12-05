/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings.pictures;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * What a visual setting does, as two small phone sketches side by side: the setting off (or at one end of its
 * choices) and on (or at the other), each with its label under it. The sketches come from {@link Sketches}.
 * <p>
 * Nothing in here knows the app it runs in. The colors come in a {@link Palette}, Instagram's own icons through
 * {@link Icons}, and a sketch that fails is handed to a callback, so another app copies this file,
 * {@link Sketches}, {@link ReelSketches} and {@link GlassSketches} as they are and writes one adapter that builds
 * the palette and the strings.
 * <p>
 * Sized in dp, so it scales with the screen's density. In a right-to-left layout the pair is mirrored as a
 * whole: the first frame sits on the right, as its label does, and each sketch reads the other way. Drawing
 * never throws: a sketch that fails is reported once and the whole block hides, so whatever holds it shows
 * without it.
 */
public final class PicturePair extends LinearLayout {
    /** One phone's width, bezel included, in dp. */
    public static final int PHONE_DP = 84;
    /** The most room each half of the pair takes, in dp: a phone and the space round it. */
    public static final int HALF_DP = 112;
    /** The gap between a phone and its label, in dp. */
    static final int LABEL_GAP_DP = 6;

    /** Finds one of an app's own icons by its names, the first it has, or null when it has none. */
    public interface Icons {
        @Nullable
        Drawable find(String[] names);
    }

    /** The colors a picture is drawn in, all opaque. */
    public static final class Palette {
        /** The phone's screen, behind everything a sketch draws. */
        public final int screen;
        /** The phone's bezel round the screen. */
        public final int edge;
        /** Quiet blocks: photos, cards, a reel's video. */
        public final int block;
        /** Quiet bars: the tab bar and pill, the band round a bar. */
        public final int bar;
        /** Quiet marks: lines of text, icons, rings, avatars on a block. */
        public final int line;
        /** The part the setting changes. */
        public final int accent;
        /** The labels under the frames. */
        public final int label;
        /** The color picked for the app's own accent, for the pictures of that choice. */
        public final int picked;

        public Palette(int screen, int edge, int block, int bar, int line, int accent, int label) {
            this(screen, edge, block, bar, line, accent, label, accent);
        }

        public Palette(int screen, int edge, int block, int bar, int line, int accent, int label, int picked) {
            this.screen = screen | 0xff000000;
            this.edge = edge | 0xff000000;
            this.block = block | 0xff000000;
            this.bar = bar | 0xff000000;
            this.line = line | 0xff000000;
            this.accent = accent | 0xff000000;
            this.label = label | 0xff000000;
            this.picked = picked | 0xff000000;
        }

        /** [over] laid on [under] at [amount], 0 to 1. */
        public static int blend(int over, int under, float amount) {
            int r = Math.round(Color.red(over) * amount + Color.red(under) * (1 - amount));
            int g = Math.round(Color.green(over) * amount + Color.green(under) * (1 - amount));
            int b = Math.round(Color.blue(over) * amount + Color.blue(under) * (1 - amount));
            return Color.rgb(r, g, b);
        }
    }

    private final Frames frames;
    private final TextView first;
    private final TextView second;

    /**
     * The pair for [sketch] in [palette], [offLabel] under the first frame and [onLabel] under the second, read
     * by a screen reader as [description]. [icons] finds the app's tab icons (null draws plain shapes), and
     * [failed] hears of a sketch that throws, once.
     */
    public PicturePair(Context context, Sketches.Sketch sketch, Palette palette, @Nullable Icons icons,
            CharSequence offLabel, CharSequence onLabel, CharSequence description,
            @Nullable Consumer<Throwable> failed) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        // One stop for a screen reader: the description says both frames and their labels.
        setContentDescription(description);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setScreenReaderFocusable(true);
        frames = new Frames(context, sketch, palette, icons, failed);
        frames.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(frames, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(HORIZONTAL);
        labels.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        first = label(context, offLabel, palette.label);
        second = label(context, onLabel, palette.label);
        labels.addView(first, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        labels.addView(second, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LayoutParams under = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        under.topMargin = dp(context, LABEL_GAP_DP);
        addView(labels, under);
    }

    private static TextView label(Context context, CharSequence text, int color) {
        TextView label = new TextView(context);
        label.setText(text);
        label.setTextColor(color);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        label.setGravity(Gravity.CENTER);
        return label;
    }

    /** The label under the first frame and the one under the second, for the tests. */
    public TextView firstLabel() {
        return first;
    }

    public TextView secondLabel() {
        return second;
    }

    /** The view that draws the two frames, for the tests. */
    public View frames() {
        return frames;
    }

    /** Whether its sketch threw, which hides the pair. */
    public boolean failed() {
        return frames.failed;
    }

    /** No wider than two halves, centered by whatever holds it, so the labels stay under their phones. */
    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int most = dp(getContext(), HALF_DP * 2);
        if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED || MeasureSpec.getSize(widthSpec) > most) {
            widthSpec = MeasureSpec.makeMeasureSpec(most, MeasureSpec.EXACTLY);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    static int dp(Context context, float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics()));
    }

    /**
     * Draws [sketch]'s frame, the setting [on] or off, as a whole phone filling [bounds]'s width, in [palette].
     * For the frames view and the tests; it throws what the sketch throws.
     */
    public static void drawPhone(Canvas canvas, RectF bounds, Sketches.Sketch sketch, boolean on, Palette palette,
            @Nullable Icons icons) {
        Phone phone = new Phone(canvas, bounds, palette, icons);
        int saved = canvas.save();
        try {
            phone.body();
            sketch.drawer.draw(phone, on);
        } finally {
            canvas.restoreToCount(saved);
        }
    }

    /** A phone's height for [width], bezel included. */
    public static float phoneHeight(float width) {
        return width * Phone.OUTER_HEIGHT / Phone.OUTER_WIDTH;
    }

    /** The two phones, each centered in its half of the width. */
    static final class Frames extends View {
        private final Sketches.Sketch sketch;
        private final Palette palette;
        @Nullable private final Icons icons;
        @Nullable private final Consumer<Throwable> failedHere;
        private final RectF phone = new RectF();
        boolean failed;

        Frames(Context context, Sketches.Sketch sketch, Palette palette, @Nullable Icons icons,
                @Nullable Consumer<Throwable> failed) {
            super(context);
            this.sketch = sketch;
            this.palette = palette;
            this.icons = icons == null ? null : new Remembered(icons);
            this.failedHere = failed;
        }

        private float phoneWidth(int width) {
            float half = width / 2f;
            return Math.max(0, Math.min(dp(getContext(), PHONE_DP), half - dp(getContext(), 8)));
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED) width = dp(getContext(), HALF_DP * 2);
            setMeasuredDimension(width, Math.round(phoneHeight(phoneWidth(width))));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (failed) return;
            float wide = phoneWidth(getWidth());
            if (wide <= 0) return;
            int saved = canvas.save();
            try {
                // Right to left mirrors the pair: Off on the right, as its label is, and each sketch turned round.
                if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) canvas.scale(-1, 1, getWidth() / 2f, 0);
                float half = getWidth() / 2f;
                for (int frame = 0; frame < 2; frame++) {
                    float center = half * frame + half / 2f;
                    phone.set(center - wide / 2f, 0, center + wide / 2f, phoneHeight(wide));
                    drawPhone(canvas, phone, sketch, frame == 1, palette, icons);
                }
            } catch (Throwable failure) {
                failed = true;
                if (failedHere != null) failedHere.accept(failure);
                // Hidden after this draw, so the sheet shows the rest without it.
                post(() -> {
                    if (getParent() instanceof View) ((View) getParent()).setVisibility(GONE);
                });
            } finally {
                canvas.restoreToCount(saved);
            }
        }
    }

    /** Looks an icon up once, then hands the same one back. */
    private static final class Remembered implements Icons {
        private final Icons from;
        private final Map<String, Drawable> found = new HashMap<>();
        private final Map<String, Boolean> missing = new HashMap<>();

        Remembered(Icons from) {
            this.from = from;
        }

        @Nullable
        @Override
        public Drawable find(String[] names) {
            String first = names[0];
            Drawable known = found.get(first);
            if (known != null || missing.containsKey(first)) return known;
            Drawable icon = from.find(names);
            if (icon == null) {
                missing.put(first, Boolean.TRUE);
                return null;
            }
            Drawable own = icon.mutate();
            found.put(first, own);
            return own;
        }
    }

    /**
     * One phone a sketch draws on. Its screen is {@link #WIDTH} by {@link #HEIGHT} units, whatever size it's drawn
     * at, with (0, 0) at the screen's top left; everything outside the screen is cut off. The shapes below are the
     * whole kit: blocks, lines of text, circles and rings, and the bars of a phone and of Instagram. Each takes
     * its color, so a sketch draws the part its setting changes in {@link #accent} and the rest in the quiet
     * {@link #block}, {@link #bar} and {@link #line}.
     */
    public static final class Phone {
        /** The screen's size, in units. */
        public static final float WIDTH = 84;
        public static final float HEIGHT = 168;
        /** The bezel round the screen, in units. */
        static final float BEZEL = 3;
        static final float OUTER_WIDTH = WIDTH + BEZEL * 2;
        static final float OUTER_HEIGHT = HEIGHT + BEZEL * 2;
        /** The status bar's and the navigation bar's heights, and Instagram's tab bar's. */
        public static final float STATUS = 8;
        public static final float NAVIGATION = 8;
        public static final float TAB_BAR = 12;

        /** Instagram's tabs in its order, each by the names its icon has had, as the glass tab bar's sample has them. */
        static final String[][] TABS = {
                {"instagram_home_pano_filled_24", "instagram_home_filled_24"},
                {"instagram_reels_pano_outline_24", "instagram_reels_outline_24"},
                {"instagram_direct_pano_outline_24", "instagram_direct_outline_24"},
                {"instagram_search_pano_outline_24", "instagram_search_outline_24"},
                {"instagram_user_circle_pano_outline_24", "instagram_user_circle_outline_24"}};
        public static final int HOME = 0;
        public static final int REELS = 1;
        public static final int MESSAGES = 2;
        public static final int SEARCH = 3;
        public static final int PROFILE = 4;
        /** Every tab, and every tab but Search. */
        public static final int[] ALL_TABS = {0, 1, 2, 3, 4};
        public static final int[] TABS_BUT_SEARCH = {0, 1, 2, 4};

        /** Instagram's own blue, on its Follow buttons and links, which an accent color replaces. */
        public static final int INSTAGRAM_BLUE = 0xFF0095F6;
        /** Instagram's red, on the dots and counts of its badges. */
        public static final int INSTAGRAM_RED = 0xFFFF3040;
        /** Instagram's story ring, a sweep through its orange, pink and purple and back. */
        public static final int[] RING_GRADIENT = {0xFFFA7E1E, 0xFFD62976, 0xFF962FBF, 0xFFFA7E1E};

        public final int screen;
        public final int block;
        public final int bar;
        public final int line;
        public final int accent;
        /** The accent laid faintly on the screen: a changed surface that's still a surface. */
        public final int soft;
        /** The color picked for the app's own accent. */
        public final int picked;
        private final Canvas canvas;
        private final RectF outer;
        private final RectF inner = new RectF();
        private final RectF scratch = new RectF();
        private final Path path = new Path();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Palette palette;
        @Nullable private final Icons icons;
        private final float scale;

        Phone(Canvas canvas, RectF bounds, Palette palette, @Nullable Icons icons) {
            this.canvas = canvas;
            this.palette = palette;
            this.icons = icons;
            scale = bounds.width() / OUTER_WIDTH;
            outer = new RectF(bounds.left, bounds.top, bounds.right, bounds.top + OUTER_HEIGHT * scale);
            screen = palette.screen;
            block = palette.block;
            bar = palette.bar;
            line = palette.line;
            accent = palette.accent;
            soft = Palette.blend(palette.accent, palette.screen, 0.35f);
            picked = palette.picked;
        }

        /** The bezel and the screen, which everything after is cut to. */
        void body() {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(palette.edge);
            canvas.drawRoundRect(outer, 12 * scale, 12 * scale, paint);
            inner.set(outer.left + BEZEL * scale, outer.top + BEZEL * scale,
                    outer.right - BEZEL * scale, outer.bottom - BEZEL * scale);
            paint.setColor(palette.screen);
            canvas.drawRoundRect(inner, 9 * scale, 9 * scale, paint);
            path.rewind();
            path.addRoundRect(inner, 9 * scale, 9 * scale, Path.Direction.CW);
            canvas.clipPath(path);
        }

        private float x(float units) {
            return inner.left + units * scale;
        }

        private float y(float units) {
            return inner.top + units * scale;
        }

        // The kit's shapes, in screen units.

        /** A block from ([left], [top]) to ([right], [bottom]) with [round] corners. */
        public void rect(float left, float top, float right, float bottom, float round, int color) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            scratch.set(x(left), y(top), x(right), y(bottom));
            canvas.drawRoundRect(scratch, round * scale, round * scale, paint);
        }

        /** The accent laid over what's already drawn from [top] to [bottom], so it shows through. */
        public void tint(float top, float bottom) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((accent & 0x00ffffff) | 0x66000000);
            canvas.drawRect(x(0), y(top), x(WIDTH), y(bottom), paint);
        }

        /** A line of text [wide] long starting at [left], centered on [middle]. */
        public void text(float left, float middle, float wide, int color) {
            rect(left, middle - 1.2f, left + wide, middle + 1.2f, 1.2f, color);
        }

        public void circle(float centerX, float centerY, float radius, int color) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            canvas.drawCircle(x(centerX), y(centerY), radius * scale, paint);
        }

        /** A ring [thick] wide whose outside is [radius]. */
        public void ring(float centerX, float centerY, float radius, float thick, int color) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(thick * scale);
            paint.setColor(color);
            canvas.drawCircle(x(centerX), y(centerY), (radius - thick / 2f) * scale, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        /** A ring like {@link #ring} that sweeps through [colors] the way round, starting at its bottom left. */
        public void gradientRing(float centerX, float centerY, float radius, float thick, int[] colors) {
            SweepGradient sweep = new SweepGradient(x(centerX), y(centerY), colors, null);
            Matrix turn = new Matrix();
            turn.setRotate(135, x(centerX), y(centerY));
            sweep.setLocalMatrix(turn);
            paint.setShader(sweep);
            try {
                ring(centerX, centerY, radius, thick, Color.BLACK);
            } finally {
                paint.setShader(null);
            }
        }

        /**
         * Frosted glass over what's drawn, from [solid], where it's thickest, to [clear], where it's gone: it
         * washes what's under it toward the screen with the accent laid in, so the shapes show soft through it
         * and the edge has no line. Either may be the higher one.
         */
        public void frost(float solid, float clear) {
            int glass = Palette.blend(accent, screen, 0.28f) & 0x00ffffff;
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(0, y(solid), 0, y(clear), glass | 0xd8000000, glass,
                    Shader.TileMode.CLAMP));
            try {
                canvas.drawRect(x(0), y(Math.min(solid, clear)), x(WIDTH), y(Math.max(solid, clear)), paint);
            } finally {
                paint.setShader(null);
            }
        }

        /** Frosted glass of even strength from [top] to [bottom], with a hard edge: a glass bar or box. */
        public void glass(float top, float bottom) {
            glass(0, top, WIDTH, bottom, 0);
        }

        /** The same glass over a block from ([left], [top]) to ([right], [bottom]) with [round] corners. */
        public void glass(float left, float top, float right, float bottom, float round) {
            rect(left, top, right, bottom, round, (Palette.blend(accent, screen, 0.28f) & 0x00ffffff) | 0xd8000000);
        }

        /** A soft round glow of [color] on ([centerX], [centerY]) fading out by [radius]: a blurred shape. */
        public void glow(float centerX, float centerY, float radius, int color) {
            int rgb = color & 0x00ffffff;
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new RadialGradient(x(centerX), y(centerY), radius * scale,
                    new int[]{rgb | 0xd0000000, rgb | 0x80000000, rgb}, new float[]{0, 0.5f, 1},
                    Shader.TileMode.CLAMP));
            try {
                canvas.drawCircle(x(centerX), y(centerY), radius * scale, paint);
            } finally {
                paint.setShader(null);
            }
        }

        /** A rounded outline [thick] wide just inside the block it would be. */
        public void outline(float left, float top, float right, float bottom, float round, float thick, int color) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(thick * scale);
            paint.setColor(color);
            float half = thick / 2f;
            scratch.set(x(left + half), y(top + half), x(right - half), y(bottom - half));
            canvas.drawRoundRect(scratch, round * scale, round * scale, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        /** A small chevron pointing down, its point at ([centerX], [tip]). */
        public void chevronDown(float centerX, float tip, int color) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.4f * scale);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(color);
            path.rewind();
            path.moveTo(x(centerX - 4), y(tip - 3.5f));
            path.lineTo(x(centerX), y(tip));
            path.lineTo(x(centerX + 4), y(tip - 3.5f));
            canvas.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setStrokeCap(Paint.Cap.BUTT);
        }

        // The phone's own bars.

        /** The status bar across the top: a band in the accent with the clock and icons on it when [changed]. */
        public void statusBar(boolean changed) {
            int marks = changed ? screen : line;
            if (changed) rect(0, 0, WIDTH, STATUS, 0, accent);
            text(7, STATUS / 2f, 8, marks);
            circle(66, STATUS / 2f, 1.2f, marks);
            circle(70, STATUS / 2f, 1.2f, marks);
            rect(73, STATUS / 2f - 1.4f, 79, STATUS / 2f + 1.4f, 0.6f, marks);
        }

        /** The navigation bar across the bottom, its gesture line on it: a band in the accent when [changed]. */
        public void navigationBar(boolean changed) {
            if (changed) rect(0, HEIGHT - NAVIGATION, WIDTH, HEIGHT, 0, accent);
            else rect(0, HEIGHT - NAVIGATION, WIDTH, HEIGHT, 0, screen);
            gestureLine(HEIGHT - NAVIGATION / 2f, changed ? screen : line);
        }

        /** The gesture line alone, centered on [middle]. */
        public void gestureLine(float middle, int color) {
            text(WIDTH / 2f - 13, middle, 26, color);
        }

        // Instagram's screens.

        /** Home's top bar from [top]: the logo and two buttons. */
        public void topBar(float top) {
            text(6, top + 5, 22, line);
            circle(66, top + 5, 2, line);
            circle(76, top + 5, 2, line);
        }

        /**
         * Feed posts from [top] down to [bottom], each a header (an avatar and a name), a photo, the buttons
         * and two lines of caption.
         */
        public void feed(float top, float bottom) {
            int saved = canvas.save();
            canvas.clipRect(x(0), y(top), x(WIDTH), y(bottom));
            for (float post = top; post < bottom; post += 72) {
                circle(7, post + 5, 3, block);
                text(13, post + 5, 22, line);
                rect(0, post + 10, WIDTH, post + 54, 0, block);
                circle(6, post + 59, 1.8f, line);
                circle(13, post + 59, 1.8f, line);
                circle(20, post + 59, 1.8f, line);
                text(4, post + 64, 56, line);
                text(4, post + 68, 36, line);
            }
            canvas.restoreToCount(saved);
        }

        /** The status bar, Home's top bar, and posts down to [bottom]. */
        public void home(float bottom) {
            statusBar(false);
            topBar(STATUS);
            feed(STATUS + 11, bottom);
        }

        /**
         * A reel from [top] to [bottom]: its video as a block, the buttons down its right side and its author and
         * caption at the bottom left, all above [over].
         */
        public void reel(float top, float bottom, float over) {
            rect(0, top, WIDTH, bottom, 0, block);
            for (int button = 0; button < 4; button++) circle(77, over - 6 - button * 9, 2.2f, line);
            circle(6, over - 13, 2.6f, line);
            text(11, over - 13, 18, line);
            text(4, over - 7, 50, line);
        }

        /** Explore's grid of tiles from [top] to [bottom], three across. */
        public void grid(float top, float bottom) {
            int saved = canvas.save();
            canvas.clipRect(x(0), y(top), x(WIDTH), y(bottom));
            float tile = (WIDTH - 2) / 3f;
            for (float row = top; row < bottom; row += tile + 1) {
                for (int column = 0; column < 3; column++) {
                    float left = column * (tile + 1);
                    rect(left, row, left + tile, row + tile, 0, block);
                }
            }
            canvas.restoreToCount(saved);
        }

        /** A search box across the top from [top]. */
        public void searchBox(float top) {
            rect(4, top + 1, WIDTH - 4, top + 8, 3.5f, block);
        }

        /** The chats list from [top] to [bottom]: a heading, then a photo and two lines a chat. */
        public void chats(float top, float bottom) {
            int saved = canvas.save();
            canvas.clipRect(x(0), y(top), x(WIDTH), y(bottom));
            text(6, top + 5, 26, line);
            for (float row = top + 16; row < bottom + 8; row += 16) {
                circle(10, row, 5.5f, block);
                text(20, row - 2.5f, 30, line);
                text(20, row + 2.5f, 44, block);
            }
            canvas.restoreToCount(saved);
        }

        /** The stories row centered on [middle]: [count] photos of [radius] in rings of [ring]. */
        public void stories(float middle, float radius, int count, int ring) {
            stories(middle, radius, count, new int[]{ring}, 1);
        }

        /**
         * The stories row centered on [middle]: [count] photos of [radius] in rings [thick] times Instagram's
         * width, of one color or sweeping through [ring]'s colors when it has more.
         */
        public void stories(float middle, float radius, int count, int[] ring, float thick) {
            float step = radius * 2 + 4;
            float width = Math.max(1.1f, radius * 0.18f) * thick;
            for (int story = 0; story < count; story++) {
                float center = 4 + radius + story * step;
                if (ring.length == 1) ring(center, middle, radius, width, ring[0]);
                else gradientRing(center, middle, radius, width, ring);
                circle(center, middle, Math.min(radius * 0.72f, radius - width - 0.6f), block);
            }
        }

        /** Instagram's own tab bar from [top]: a flat band with its tabs, in the accent when [changed]. */
        public void tabBar(float top, boolean changed) {
            rect(0, top, WIDTH, top + TAB_BAR, 0, changed ? soft : bar);
            tabs(0, WIDTH, top + TAB_BAR / 2f, ALL_TABS, changed ? accent : line, -1, 0);
        }

        /**
         * [shown] of Instagram's tabs spread evenly from [left] to [right] on [middle], in [color], the tab
         * [marked] in [markedColor]. Each is Instagram's own icon where the app has it, or a plain shape.
         */
        public void tabs(float left, float right, float middle, int[] shown, int color, int marked, int markedColor) {
            tabs(left, right, middle, shown, color, marked, markedColor, 1);
        }

        /** The same tabs drawn [size] times Instagram's size. */
        public void tabs(float left, float right, float middle, int[] shown, int color, int marked, int markedColor,
                float size) {
            float slot = (right - left) / shown.length;
            for (int at = 0; at < shown.length; at++) {
                tab(shown[at], left + slot * (at + 0.5f), middle, shown[at] == marked ? markedColor : color, size);
            }
        }

        /** Instagram's [tab] icon centered on ([centerX], [centerY]) in [color]. */
        public void tab(int tab, float centerX, float centerY, int color) {
            tab(tab, centerX, centerY, color, 1);
        }

        /** The same icon [size] times Instagram's size. */
        public void tab(int tab, float centerX, float centerY, int color, float size) {
            Drawable icon = icons == null ? null : icons.find(TABS[tab]);
            if (icon != null) {
                float half = 3.2f * size * scale;
                icon.setBounds(Math.round(x(centerX) - half), Math.round(y(centerY) - half),
                        Math.round(x(centerX) + half), Math.round(y(centerY) + half));
                icon.setTint(color);
                icon.draw(canvas);
                return;
            }
            if (tab != SEARCH) {
                circle(centerX, centerY, 1.6f * size, color);
                return;
            }
            // A magnifying glass where the app has no Search icon.
            ring(centerX - 0.6f * size, centerY - 0.6f * size, 2.2f * size, 0.8f * size, color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(0.9f * size * scale);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(color);
            canvas.drawLine(x(centerX + 0.9f * size), y(centerY + 0.9f * size), x(centerX + 2.4f * size),
                    y(centerY + 2.4f * size), paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setStrokeCap(Paint.Cap.BUTT);
        }

        /**
         * A floating pill from ([left], [top]) to ([right], [bottom]) with [round] corners holding [shown] tabs:
         * in the accent when [changed], else a quiet glass one with a thin rim.
         */
        public void pill(float left, float top, float right, float bottom, float round, boolean changed, int[] shown) {
            pill(left, top, right, bottom, round, changed, shown, -1);
        }

        /** The same quiet pill with its tab [marked] in the accent: the one tab a setting moves. */
        public void pill(float left, float top, float right, float bottom, float round, boolean changed, int[] shown,
                int marked) {
            rect(left, top, right, bottom, round, changed ? soft : bar);
            outline(left, top, right, bottom, round, 0.7f, changed ? accent : line);
            tabs(left, right, (top + bottom) / 2f, shown, changed ? accent : line, marked, accent);
        }
    }
}
