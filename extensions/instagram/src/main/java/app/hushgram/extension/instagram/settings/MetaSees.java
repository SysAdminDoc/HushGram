/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.preference.Preference;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.settings.Setting;

/**
 * The red "!" on a switch Meta can see, with a red last line under it that says so (Matt,
 * 2026-12-03). A switch gets it only when its hook stops, holds back, fakes or adds something
 * Instagram sends to Meta's servers. One that only changes what this phone shows (hiding ads or
 * rows, the layout, colours, saving media already loaded) gets nothing. A choice gets it the same
 * way when one of its values does, and its first value is the one that sends nothing (#1136).
 *
 * <p>Painted as the row binds, in the leading icon's place, so the row's own summary and the words
 * a search looks through stay as they were: a search for "suspended" finds the section on what to
 * do, not every marked switch. The title's end is left to the new-row dot and the "i".
 */
final class MetaSees {
    /** Ghost mode's row has no setting of its own, so it carries this in its extras instead. */
    static final String EXTRA = "hushgram_meta_sees";

    /**
     * The name of the category a row comes from, in its extras while it shows on Settings Meta can
     * see (#1094), where it goes on a line under the red one.
     */
    static final String WHERE = "hushgram_meta_sees_where";

    /** The switches Meta can see, in the order the diagnostic report names them (#1208, #1252). */
    static final List<Setting<?>> SETTINGS = Collections.unmodifiableList(Arrays.<Setting<?>>asList(
            // Each holds back a seen, viewed or watched record Instagram would send.
            Settings.VIEW_STORIES_ANONYMOUSLY,
            Settings.VIEW_LIVE_ANONYMOUSLY,
            Settings.READ_WITHOUT_SEEN_RECEIPT,
            Settings.SEEN_PER_CHAT,
            Settings.VIEW_DM_MEDIA_ANONYMOUSLY,
            Settings.DONT_SEND_FEED_VIEW_HISTORY,
            Settings.DONT_SEND_REEL_WATCH_HISTORY,
            // Typing, presence, screenshot and Blend reports, and saved searches, held back or changed.
            Settings.HIDE_TYPING,
            Settings.HIDE_ACTIVE_STATUS,
            Settings.HIDE_SCREENSHOTS,
            Settings.HIDE_BLEND_VISITS,
            Settings.DONT_SAVE_RECENT_SEARCHES,
            Settings.SEARCH_ON_SUBMIT,
            // View-once media asked for again as if it were kept.
            Settings.KEEP_IN_CHAT,
            // A made-up location, screen size or decoder list in what Instagram sends.
            Settings.SPOOF_LOCATION,
            Settings.ASK_FOR_LARGER_PHOTOS,
            Settings.FULL_SIZE_COVERS,
            Settings.SAVE_PHOTOS_AT_FULL_SIZE,
            Settings.ASK_FOR_VP9,
            // Requests nobody tapped for: translations, follow checks, dated and sorted pages, declines.
            Settings.AUTO_TRANSLATE_COMMENTS,
            Settings.MARK_FOLLOWING_LIST,
            Settings.PROFILE_GRID_JUMP,
            Settings.PROFILE_REEL_SORT,
            Settings.CALL_BLOCK_DECLINE,
            // Reels asked for under another screen's name: liked reels as the list a tagged ad opens (#1143).
            Settings.SWIPE_LIKED_REELS,
            // Server test answers faked, so Instagram asks for features this account isn't given.
            Settings.INBOX_TABS,
            Settings.SPLIT_NOTES_ROW,
            Settings.SHOW_REELS_FRIENDS_TAB,
            Settings.REELS_START_ON_FOLLOWING,
            Settings.INTERESTED_EVERYWHERE,
            // A GIF you favorite from a comment, put in Instagram's favorites on Meta's servers (#1136).
            Settings.FAVORITE_GIFS_PLACE));

    /** The switches Meta can see, by setting key. */
    static final Set<String> KEYS = keys(SETTINGS);

    /** The red on the dark looks: Material's error tone 60, which reads on the black and charcoal pages. */
    static final int DARK_RED = 0xFFFF5449;

    private MetaSees() {
    }

    private static Set<String> keys(List<Setting<?>> settings) {
        Set<String> keys = new HashSet<>();
        for (Setting<?> setting : settings) keys.add(setting.key);
        return Collections.unmodifiableSet(keys);
    }

    /** Marks [row], one with no setting key of its own, as a switch Meta can see. */
    static Preference mark(Preference row) {
        row.getExtras().putBoolean(EXTRA, true);
        return row;
    }

    /** Whether [row] is a switch Meta can see. */
    static boolean marked(Preference row) {
        String key = row.getKey();
        if (key != null && (KEYS.contains(key) || RegisteredFamily.metaSeesKey(key))) return true;
        Bundle extras = row.peekExtras();
        return extras != null && extras.getBoolean(EXTRA, false);
    }

    /** Shows [category] under [row]'s red line, or with null takes it off again. */
    static void placeIn(Preference row, @Nullable CharSequence category) {
        if (category != null) {
            row.getExtras().putCharSequence(WHERE, category);
            return;
        }
        Bundle extras = row.peekExtras();
        if (extras != null) extras.remove(WHERE);
    }

    /** The category named under [row]'s red line, or null where its own category shows it. */
    @Nullable static CharSequence where(Preference row) {
        Bundle extras = row.peekExtras();
        return extras == null ? null : extras.getCharSequence(WHERE);
    }

    /** The red for [colors]: its own error red on a light look, a brighter one on a dark look. */
    static int red(ScreenColors colors) {
        return colors.light ? colors.error : DARK_RED;
    }

    /** What a marked switch risks, in full: what a screen reader hears, and the help sheet. */
    static String line() {
        return L10n.t("Meta can see this. Using it can get your account suspended.");
    }

    /**
     * The red line under a marked switch on its category's page, after a red "!" (the 2026-12-28
     * redesign): the risk notice and the help say the rest, and the whole sentence under every
     * one of a dozen rows read as a wall of red.
     */
    static String shortLine() {
        return L10n.t("Meta can see this.");
    }

    /**
     * What a screen reader hears as [row]'s summary: its own, then the line when it's marked, then
     * the category it's in on Settings Meta can see.
     */
    static CharSequence spoken(Preference row, @Nullable CharSequence summary) {
        if (!marked(row)) return summary;
        CharSequence said = TextUtils.isEmpty(summary) ? line() : TextUtils.concat(summary, "\n", line());
        CharSequence where = where(row);
        return TextUtils.isEmpty(where) ? said : TextUtils.concat(said, "\n", where);
    }

    /**
     * Paints the red line, led by a small red "!", on a marked row, or on Settings Meta can see the
     * category it's in, since that page says what they risk once over them all. The risk notice at
     * the top of the page and the row that opens Settings Meta can see wear the "!" as their icon.
     * Any other row is left as it was bound.
     */
    static void paint(View row, Preference preference, ScreenColors colors) {
        String key = preference.getKey();
        boolean notice = HushgramPreferenceFragment.RISK_NOTICE_KEY.equals(key)
                || HushgramPreferenceFragment.META_PAGE_KEY.equals(key);
        boolean marked = !notice && marked(preference);
        if (!notice && !marked) return;
        int red = red(colors);
        int shown = preference.isEnabled() ? red : ScreenColors.half(red);
        if (notice) {
            ImageView icon = row.findViewById(android.R.id.icon);
            if (icon != null) {
                icon.setImageTintList(null);
                icon.setImageDrawable(new Bang(shown, dp(row, 24)));
                icon.setVisibility(View.VISIBLE);
            }
            return;
        }
        TextView summary = row.findViewById(android.R.id.summary);
        if (summary == null) return;
        // Android hides an empty summary without clearing it, so a hidden one's text is another row's.
        CharSequence own = summary.getVisibility() == View.VISIBLE ? summary.getText() : null;
        summary.setText(withLine(own, shown, where(preference)));
        summary.setVisibility(View.VISIBLE);
    }

    /**
     * Leaves only the red line, and the category's name under it if there is one, in [summary] when
     * the row's description goes behind its "i". Answers false for a summary with no line, which
     * the caller hides as before.
     */
    static boolean keepOnlyLine(TextView summary) {
        CharSequence text = summary.getText();
        if (!(text instanceof Spanned)) return false;
        Spanned spanned = (Spanned) text;
        Line[] lines = spanned.getSpans(0, spanned.length(), Line.class);
        if (lines.length == 0) return false;
        int start = spanned.getSpanStart(lines[0]);
        if (start > 0) summary.setText(spanned.subSequence(start, spanned.length()));
        summary.setVisibility(View.VISIBLE);
        return true;
    }

    /**
     * [own] with the red line after it, on a line of its own, or with [where], the category's name,
     * there instead on Settings Meta can see. A line already there isn't doubled, nor a name.
     */
    static CharSequence withLine(@Nullable CharSequence own, int color, @Nullable CharSequence where) {
        CharSequence base = own;
        if (own instanceof Spanned) {
            Spanned spanned = (Spanned) own;
            Line[] lines = spanned.getSpans(0, spanned.length(), Line.class);
            if (lines.length > 0) {
                int start = spanned.getSpanStart(lines[0]);
                base = spanned.subSequence(0, Math.max(0, start - 1));
            }
        }
        SpannableStringBuilder text = new SpannableStringBuilder();
        if (!TextUtils.isEmpty(base)) text.append(base).append('\n');
        int start = text.length();
        if (!TextUtils.isEmpty(where)) {
            text.append(where);
            text.setSpan(new Where(), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            return text;
        }
        text.append(BANG).append(' ').append(shortLine());
        text.setSpan(new Line(color), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new BangSpan(color), start, start + BANG.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    /** The character the red "!" is drawn over, so the text still reads right copied or spoken. */
    static final String BANG = "!";

    private static int dp(View view, int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                view.getResources().getDisplayMetrics()));
    }

    /** The red line's colour, a type of its own so the line can be found again. */
    static class Line extends ForegroundColorSpan {
        Line(int color) {
            super(color);
        }
    }

    /**
     * The category's name on Settings Meta can see, found as the line is but drawn in the summary's
     * own colour, which dims with its row.
     */
    static final class Where extends Line {
        Where() {
            super(0);
        }

        @Override
        public void updateDrawState(android.text.TextPaint paint) {
        }
    }

    /** The red "!" in its ring, as tall as the letters beside it, over {@link #BANG}. */
    static final class BangSpan extends android.text.style.ReplacementSpan {
        final int color;

        BangSpan(int color) {
            this.color = color;
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, @Nullable Paint.FontMetricsInt metrics) {
            return Math.round(paint.getTextSize());
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom,
                         Paint paint) {
            int size = Math.round(paint.getTextSize());
            int middle = Math.round(y + (paint.ascent() + paint.descent()) / 2);
            Bang bang = new Bang(color, size);
            bang.setBounds(Math.round(x), middle - size / 2, Math.round(x) + size, middle - size / 2 + size);
            bang.draw(canvas);
        }
    }

    /** Material's error outline: a ring with an "!" in it, in one colour. */
    static final class Bang extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int size;

        Bang(int color, int size) {
            this.size = size;
            paint.setColor(color);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        int color() {
            return paint.getColor();
        }

        @Override
        public int getIntrinsicWidth() {
            return size;
        }

        @Override
        public int getIntrinsicHeight() {
            return size;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            // In the 24 by 24 grid Material draws it on: a ring 2 wide at radius 9, a bar from 7 to 13
            // and a dot at 16.
            float unit = Math.min(bounds.width(), bounds.height()) / 24f;
            float x = bounds.exactCenterX();
            float y = bounds.exactCenterY();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * unit);
            canvas.drawCircle(x, y, 9 * unit, paint);
            canvas.drawLine(x, y - 4 * unit, x, y, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(x, y + 4 * unit, 1.2f * unit, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter filter) {
            paint.setColorFilter(filter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
