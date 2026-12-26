/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.hushgram.extension.instagram.misc.LikedFeed;
import app.hushgram.extension.instagram.misc.LikesShortcut;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;

/**
 * The HushGram settings row on Instagram's own Settings and activity screen, for a launcher that
 * shows no shortcuts on a long press. Instagram draws that screen in Compose from a list its
 * server sends, so the row can't join the list. It sits above it instead, in the colours of
 * Instagram's light or dark theme, and opens the same screen the launcher shortcut does.
 */
final class SettingsScreenRow {
    /** The key Instagram's settings screen keeps the screen it shows under, an enum. */
    static final String SCREEN_ID = "screen_id";
    /** That enum's name for the top screen, Settings and activity. An enum's name is kept. */
    static final String MAIN_SETTINGS_SCREEN = "MAIN_SETTINGS_SCREEN";
    static final String TAG = "hushgram_settings_row";
    /** The Likes row's tag (#1030). */
    static final String LIKES_TAG = "hushgram_likes_row";
    /** The Likes feed row's tag (#1120). */
    static final String LIKED_FEED_TAG = "hushgram_liked_feed_row";

    private SettingsScreenRow() {
    }

    /** Whether [arguments] are those of the top settings screen rather than one opened from it. */
    @SuppressWarnings("deprecation") // The typed getSerializable is Android 13 and newer.
    static boolean isMainScreen(Bundle arguments) {
        if (arguments == null) return false;
        Object screen = arguments.getSerializable(SCREEN_ID);
        return screen instanceof Enum && MAIN_SETTINGS_SCREEN.equals(((Enum<?>) screen).name());
    }

    /**
     * [screen] under the row, in a column that takes [screen]'s place, or [screen] as it came when
     * it's already in a layout of its own.
     */
    static View above(View screen) {
        return above(screen, true, false, false);
    }

    /**
     * [screen] under the HushGram settings row when [settings], then the Likes row when [likes] (#1030)
     * and the Likes feed row when [likedFeed] (#1120), each with a line under it, in a column that takes
     * [screen]'s place. [screen] as it came when it's already in a layout of its own or no row goes in.
     */
    static View above(View screen, boolean settings, boolean likes, boolean likedFeed) {
        if (screen.getParent() != null || (!settings && !likes && !likedFeed)) return screen;
        Context context = screen.getContext();
        Colors colors = Colors.of(context);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(colors.background);
        if (settings) addWithLine(column, row(context, colors), colors);
        if (likes) addWithLine(column, likesRow(context, colors), colors);
        if (likedFeed) addWithLine(column, likedFeedRow(context, colors), colors);
        column.addView(screen, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return column;
    }

    private static void addWithLine(LinearLayout column, View row, Colors colors) {
        column.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View divider = new View(column.getContext());
        divider.setBackgroundColor(colors.divider);
        column.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
    }

    /** The Likes row: a heart, Likes, and the chevron, opening Your activity's Likes screen. */
    private static View likesRow(Context context, Colors colors) {
        LinearLayout row = frame(context, colors, LIKES_TAG);
        ImageView heart = new ImageView(context);
        int size = dp(context, 28);
        heart.setImageDrawable(new Heart(colors.title, dp(context, 2)));
        heart.setPadding(dp(context, 3), dp(context, 3), dp(context, 3), dp(context, 3));
        heart.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams heartSize = new LinearLayout.LayoutParams(size, size);
        heartSize.setMarginEnd(dp(context, 16));
        row.addView(heart, heartSize);
        finish(row, L10n.t(context, "Likes"), colors);
        row.setOnClickListener(tapped -> {
            Activity activity = activityOf(tapped.getContext());
            if (activity == null) Logger.printInfo(() -> "Likes row: no activity behind the row's context");
            LikesShortcut.open(activity);
        });
        return row;
    }

    /** The Likes feed row: a heart in a post's frame, Likes feed, and the chevron, opening Instagram's liked feed. */
    private static View likedFeedRow(Context context, Colors colors) {
        LinearLayout row = frame(context, colors, LIKED_FEED_TAG);
        ImageView icon = new ImageView(context);
        int size = dp(context, 28);
        icon.setImageDrawable(new FeedHeart(colors.title, dp(context, 2)));
        icon.setPadding(dp(context, 3), dp(context, 3), dp(context, 3), dp(context, 3));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams iconSize = new LinearLayout.LayoutParams(size, size);
        iconSize.setMarginEnd(dp(context, 16));
        row.addView(icon, iconSize);
        finish(row, L10n.t(context, "Likes feed"), colors);
        row.setOnClickListener(tapped -> {
            Activity activity = activityOf(tapped.getContext());
            if (activity == null) Logger.printInfo(() -> "Likes feed row: no activity behind the row's context");
            LikedFeed.open(activity);
        });
        return row;
    }

    /** A row's frame: full width, 56dp tall at least, Instagram's padding and a ripple. */
    private static LinearLayout frame(Context context, Colors colors, String tag) {
        LinearLayout row = new LinearLayout(context);
        row.setTag(tag);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(context, 56));
        row.setPaddingRelative(dp(context, 16), dp(context, 8), dp(context, 16), dp(context, 8));
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(ScreenColors.half(colors.summary)),
                null, new ColorDrawable(0xFFFFFFFF)));
        row.setClickable(true);
        row.setFocusable(true);
        return row;
    }

    /** [title] and the chevron after the row's icon. */
    private static void finish(LinearLayout row, CharSequence label, Colors colors) {
        Context context = row.getContext();
        TextView title = new TextView(context);
        title.setText(label);
        title.setTextColor(colors.title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        // Wraps rather than running off the row at a large text size or in a long translation.
        row.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView chevron = new ImageView(context);
        chevron.setImageDrawable(new ScreenColors.Chevron(colors.summary, dp(context, 2)));
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(chevron, new LinearLayout.LayoutParams(dp(context, 16), dp(context, 24)));
    }

    private static View row(Context context, Colors colors) {
        LinearLayout row = frame(context, colors, TAG);

        ImageView mark = new ImageView(context);
        int size = dp(context, 28);
        Bitmap drawn = SettingsEntry.mark(size, 0, 0.5f);
        mark.setImageDrawable(new BitmapDrawable(context.getResources(), drawn));
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams markSize = new LinearLayout.LayoutParams(size, size);
        markSize.setMarginEnd(dp(context, 16));
        row.addView(mark, markSize);
        finish(row, L10n.t(context, "HushGram settings"), colors);

        row.setOnClickListener(tapped -> {
            Activity activity = activityOf(tapped.getContext());
            if (activity == null) {
                Logger.printInfo(() -> "Settings row: no activity behind the row's context");
                return;
            }
            SettingsEntry.open(activity);
        });
        return row;
    }

    static Activity activityOf(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    /** A heart outline the colour of the row's text, drawn so the row needs nothing from Instagram's APK. */
    static final class Heart extends Drawable {
        final int color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final Matrix fit = new Matrix();

        Heart(int color, float stroke) {
            this.color = color;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;
            // A 24 unit heart, fitted inside the stroke so no edge is cut.
            float inset = paint.getStrokeWidth() / 2;
            float scale = Math.min(bounds.width() - 2 * inset, bounds.height() - 2 * inset) / 24f;
            float left = bounds.exactCenterX() - 12 * scale;
            float top = bounds.exactCenterY() - 12 * scale;
            path.reset();
            path.moveTo(12, 21);
            path.cubicTo(5, 16, 1.5f, 12.5f, 1.5f, 8.5f);
            path.cubicTo(1.5f, 5.4f, 3.9f, 3, 7, 3);
            path.cubicTo(9.1f, 3, 11, 4.2f, 12, 6);
            path.cubicTo(13, 4.2f, 14.9f, 3, 17, 3);
            path.cubicTo(20.1f, 3, 22.5f, 5.4f, 22.5f, 8.5f);
            path.cubicTo(22.5f, 12.5f, 19, 16, 12, 21);
            path.close();
            fit.setScale(scale, scale);
            fit.postTranslate(left, top);
            path.transform(fit);
            canvas.drawPath(path, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            paint.setColorFilter(filter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** A post's rounded frame with a heart in it, the colour of the row's text, for the Likes feed row. */
    static final class FeedHeart extends Drawable {
        final int color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Heart heart;
        private final RectF frame = new RectF();

        FeedHeart(int color, float stroke) {
            this.color = color;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setColor(color);
            heart = new Heart(color, stroke);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;
            float inset = paint.getStrokeWidth() / 2;
            frame.set(bounds.left + inset, bounds.top + inset, bounds.right - inset, bounds.bottom - inset);
            float corner = Math.min(bounds.width(), bounds.height()) / 5f;
            canvas.drawRoundRect(frame, corner, corner, paint);
            int pad = Math.min(bounds.width(), bounds.height()) / 4;
            heart.setBounds(bounds.left + pad, bounds.top + pad, bounds.right - pad, bounds.bottom - pad);
            heart.draw(canvas);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            heart.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            paint.setColorFilter(filter);
            heart.setColorFilter(filter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics()));
    }

    /**
     * The page, text and line colours of the screen the row joins, read from Instagram's theme, or
     * Instagram's own light and dark values when its theme leaves one out.
     */
    static final class Colors {
        final int background;
        final int title;
        final int summary;
        final int divider;

        private Colors(int background, int title, int summary, int divider) {
            this.background = background;
            this.title = title;
            this.summary = summary;
            this.divider = divider;
        }

        static Colors of(Context context) {
            int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            boolean dark = night == Configuration.UI_MODE_NIGHT_YES;
            return new Colors(
                    themeColor(context, android.R.attr.colorBackground, dark ? 0xFF000000 : 0xFFFFFFFF),
                    themeColor(context, android.R.attr.textColorPrimary, dark ? 0xFFF5F5F5 : 0xFF0C1014),
                    themeColor(context, android.R.attr.textColorSecondary, dark ? 0xFFA8A8A8 : 0xFF737373),
                    dark ? 0xFF262626 : 0xFFDBDBDB);
        }

        private static int themeColor(Context context, int attribute, int fallback) {
            TypedArray theme = context.obtainStyledAttributes(new int[]{attribute});
            try {
                return theme.getColor(0, fallback);
            } finally {
                theme.recycle();
            }
        }
    }
}
