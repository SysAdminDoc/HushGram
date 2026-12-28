/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.TouchDelegate;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.TextView;

import androidx.annotation.Nullable;

/**
 * A switch row's description behind a small badge at the end of its title (#130), for a shorter
 * page: a "?" in a round badge since the redesign (#970). A tap on it shows the description in the
 * help sheet; the rest of the row still flips the switch. Off, or with a screen reader exploring by
 * touch, the description stays under the title as before. The row keeps it as its summary
 * throughout, for search and for a screen reader.
 */
final class DescriptionInfo {
    /** The title's tag while it carries the "i", so a recycled row can be put back. */
    static final String TAG = "hushgram_description_info";
    /** Set while a search is on: a row found by a word of its description shows that word. */
    static volatile boolean searching;
    /** The least a finger's target is each way, Android's 48 dp. */
    static final int TARGET_DP = 48;

    private DescriptionInfo() {
    }

    /** Puts [description] behind the "i" on [row], or the row back as Android drew it. */
    static void bind(View row, @Nullable CharSequence description) {
        bind(row, description, null);
    }

    /**
     * Puts [description] behind the "?" on [row] whose setting is [key], or the row back as Android drew it. A
     * row with a picture of what it changes keeps its "?" with descriptions shown under the titles too, and on
     * a row of choices, which has no description, so the picture stays a tap away; the row's own text stays in
     * sight then.
     */
    static void bind(View row, @Nullable CharSequence description, @Nullable String key) {
        bind(row, description, description, key);
    }

    /**
     * The same, with [sheet] as the text the help sheet shows under the picture. A greyed-out row passes no
     * [description], so its line stays in sight to say why it rests, and still has its picture and that line
     * a tap away: the picture is how a user learns what turning its parent off would give.
     */
    static void bind(View row, @Nullable CharSequence description, @Nullable CharSequence sheet,
                     @Nullable String key) {
        bind(row, description, sheet, key, false);
    }

    /**
     * A row that holds a value, a slider, a row of choices or a text row, keeps that value in sight under its
     * title and has what it changes behind its "?" (#1146), with descriptions under the titles too, the way a
     * row with a picture keeps its "?". [help] is {@link ValueHelp#of}'s answer for the row.
     */
    static void bindValue(View row, @Nullable CharSequence help, @Nullable String key) {
        bind(row, null, help, key, true);
    }

    @SuppressLint("ClickableViewAccessibility") // A screen reader keeps the description shown instead.
    private static void bind(View row, @Nullable CharSequence description, @Nullable CharSequence sheet,
                             @Nullable String key, boolean value) {
        TextView title = row.findViewById(android.R.id.title);
        TextView summary = row.findViewById(android.R.id.summary);
        if (title == null || summary == null) return;
        boolean behind = wanted(row.getContext(), description);
        boolean pictured = pictured(row.getContext(), key) || value && helped(row.getContext(), sheet);
        if (!behind && !pictured) {
            if (TAG.equals(title.getTag())) {
                title.setCompoundDrawablesRelative(null, null, null, null);
                title.setTag(null);
            }
            // Also on a reused row the new-row dot was just painted on: the tap it kept would show
            // the description of the row this view showed before.
            title.setOnTouchListener(null);
            if (row.getTouchDelegate() instanceof Reach) row.setTouchDelegate(null);
            return;
        }
        // Android's own bind shows the summary again on the next bind, so hiding it here is undone
        // for a row that no longer wants it. A switch Meta can see keeps its red line in sight.
        if (behind && !MetaSees.keepOnlyLine(summary)) summary.setVisibility(View.GONE);
        // A little under the title's letters, so a larger font size grows it along with them.
        int size = Math.max(dp(title, 16), Math.round(title.getTextSize() * 0.9f));
        ScreenColors colors = ScreenColors.current();
        Mark mark = new Mark(Mark.fill(colors), colors.summary, size);
        mark.setBounds(0, 0, size, size);
        Drawable dot = title.getCompoundDrawablesRelative()[2];
        if (dot != null && NewRowDots.TAG.equals(title.getTag())) {
            // A new row keeps its dot, its spacing, its tag and its "New" label, with the "i" after.
            title.setCompoundDrawablesRelative(null, null, new Beside(dot, mark, dp(title, 6)), null);
        } else {
            title.setCompoundDrawablesRelative(null, null, mark, null);
            title.setCompoundDrawablePadding(dp(title, 6));
            title.setTag(TAG);
        }
        if (pictured && !title.isEnabled()) keepTappable(title);
        title.setOnTouchListener((view, event) -> {
            if (!onMark((TextView) view, event.getX())) return false;
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                show(view.getContext(), title.getText(), sheet, key);
            }
            return true;
        });
        // The title is one line of text high, so the row hands it a touch near the mark too. A greyed-out
        // row stays disabled, so it's drawn and read as greyed, and never asks a delegate: its "?" takes
        // the title's own touches only.
        if (row instanceof ViewGroup && row.isEnabled()) row.setTouchDelegate(new Reach((ViewGroup) row, title));
        else if (row.getTouchDelegate() instanceof Reach) row.setTouchDelegate(null);
    }

    /**
     * A disabled view never hears its touch listener, and a greyed-out row's bind disables its title with it,
     * so its "?" would open nothing. The title alone takes touches again, keeping the greyed color it has;
     * a touch off the "?" still does nothing, as on the rest of the row. The row's next bind sets it back.
     */
    private static void keepTappable(TextView title) {
        title.setTextColor(title.getTextColors().getColorForState(new int[0], title.getCurrentTextColor()));
        title.setEnabled(true);
    }

    /**
     * Whether a row for [key] shows its "?" for the picture alone. A screen reader exploring by touch reads
     * the row's text instead, as with the descriptions, and a search shows the rows as Android drew them.
     */
    static boolean pictured(Context context, @Nullable String key) {
        if (searching || !SettingPictures.has(key)) return false;
        AccessibilityManager accessibility = context.getSystemService(AccessibilityManager.class);
        return accessibility == null || !accessibility.isTouchExplorationEnabled();
    }

    /**
     * Whether a row that holds a value shows its [help] behind a "?" now. As with a picture, a screen reader
     * exploring by touch reads the row's text instead, and a search shows the rows as Android drew them.
     */
    static boolean helped(Context context, @Nullable CharSequence help) {
        if (searching || TextUtils.isEmpty(help)) return false;
        AccessibilityManager accessibility = context.getSystemService(AccessibilityManager.class);
        return accessibility == null || !accessibility.isTouchExplorationEnabled();
    }

    /** Whether a row with [description] shows it behind the "i" now. */
    static boolean wanted(Context context, @Nullable CharSequence description) {
        if (TextUtils.isEmpty(description) || searching || !Settings.DESCRIPTIONS_BEHIND_INFO.savedValue()) return false;
        AccessibilityManager accessibility = context.getSystemService(AccessibilityManager.class);
        return accessibility == null || !accessibility.isTouchExplorationEnabled();
    }

    /** Whether [x] in [title] falls on its "i", with a finger's width of give before it. */
    static boolean onMark(TextView title, float x) {
        Drawable end = title.getCompoundDrawablesRelative()[2];
        if (end == null) return false;
        // Beside a new row's dot, the "i" keeps the same room it has alone.
        int reach = end instanceof Beside
                ? ((Beside) end).second.getBounds().width() + ((Beside) end).gap + dp(title, 12)
                : end.getBounds().width() + title.getCompoundDrawablePadding() + dp(title, 12);
        boolean rtl = title.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        return rtl ? x <= title.getPaddingLeft() + reach : x >= title.getWidth() - title.getPaddingRight() - reach;
    }

    /**
     * Where a touch opens the "?" on [row]: the mark's own reach on [title], grown to at least
     * {@link #TARGET_DP} each way around the mark, and never past the title's column into the switch.
     * In [row]'s coordinates; empty with no mark or before the row is laid out.
     */
    static Rect target(ViewGroup row, TextView title) {
        Rect area = new Rect();
        Drawable end = title.getCompoundDrawablesRelative()[2];
        if (end == null || title.getWidth() == 0 || title.getParent() == null) return area;
        Drawable mark = end instanceof Beside ? ((Beside) end).second : end;
        int reach = end instanceof Beside
                ? ((Beside) end).second.getBounds().width() + ((Beside) end).gap + dp(title, 12)
                : end.getBounds().width() + title.getCompoundDrawablePadding() + dp(title, 12);
        boolean rtl = title.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        int least = dp(title, TARGET_DP);
        int side = mark.getBounds().width();
        int middleX = rtl ? title.getPaddingLeft() + side / 2 : title.getWidth() - title.getPaddingRight() - side / 2;
        int middleY = (title.getCompoundPaddingTop() + title.getHeight() - title.getCompoundPaddingBottom()) / 2;
        if (rtl) area.set(title.getPaddingLeft(), 0, title.getPaddingLeft() + reach, title.getHeight());
        else area.set(title.getWidth() - title.getPaddingRight() - reach, 0, title.getWidth() - title.getPaddingRight(), title.getHeight());
        area.union(middleX - least / 2, middleY - least / 2, middleX + least - least / 2, middleY + least - least / 2);
        row.offsetDescendantRectToMyCoords(title, area);
        // The title's column ends where the switch starts: the area stays on this side of it, as wide.
        View column = (View) title.getParent();
        Rect columnArea = new Rect(0, 0, column.getWidth(), column.getHeight());
        if (column != row) row.offsetDescendantRectToMyCoords(column, columnArea);
        int wide = area.width();
        if (!rtl && area.right > columnArea.right) area.set(columnArea.right - wide, area.top, columnArea.right, area.bottom);
        if (rtl && area.left < columnArea.left) area.set(columnArea.left, area.top, columnArea.left + wide, area.bottom);
        // A touch above or below the row is the next row's, so the area stays inside a row tall enough.
        if (area.height() <= row.getHeight()) {
            if (area.top < 0) area.offset(0, -area.top);
            if (area.bottom > row.getHeight()) area.offset(0, row.getHeight() - area.bottom);
        }
        return area;
    }

    /**
     * Hands a touch in {@link #target}'s area to the title as if the finger were on the mark, so a
     * tap a little above, below or beside the "?" opens it too. A touch elsewhere stays the row's.
     */
    static final class Reach extends TouchDelegate {
        private final ViewGroup row;
        private final TextView title;
        private final int slop;
        private boolean held;

        Reach(ViewGroup row, TextView title) {
            super(new Rect(), title);
            this.row = row;
            this.title = title;
            slop = ViewConfiguration.get(row.getContext()).getScaledTouchSlop();
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            Rect area = target(row, title);
            int x = (int) event.getX(), y = (int) event.getY();
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) held = area.contains(x, y);
            if (!held) return false;
            area.inset(-slop, -slop);
            boolean on = area.contains(x, y);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) held = false;
            MotionEvent sent = MotionEvent.obtain(event);
            Drawable end = title.getCompoundDrawablesRelative()[2];
            Drawable mark = end instanceof Beside ? ((Beside) end).second : end;
            int side = mark == null ? 0 : mark.getBounds().width();
            boolean rtl = title.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            float markX = rtl ? title.getPaddingLeft() + side / 2f : title.getWidth() - title.getPaddingRight() - side / 2f;
            // Off the area by now, the finger lands nowhere on the title, so nothing opens.
            if (on) sent.setLocation(markX, title.getHeight() / 2f);
            else sent.setLocation(-title.getWidth(), -title.getHeight());
            title.dispatchTouchEvent(sent);
            sent.recycle();
            return true;
        }
    }

    /** The description in the help sheet from the bottom of the screen (#970). */
    static AlertDialog show(Context context, CharSequence title, CharSequence description) {
        return show(context, title, description, null);
    }

    /** The help sheet for [key]'s row: its picture, when it has one, over [description]. */
    static AlertDialog show(Context context, CharSequence title, @Nullable CharSequence description,
                            @Nullable String key) {
        return HelpSheet.show(context, title, description, key);
    }

    private static int dp(View view, int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                view.getResources().getDisplayMetrics()));
    }

    /**
     * A new row's dot and its "i" side by side at the end of the title, the dot first (#689). Both
     * share the title's one end slot, so the "i" alone used to take the dot's place.
     */
    static final class Beside extends Drawable {
        final Drawable first;
        final Drawable second;
        final int gap;

        Beside(Drawable first, Drawable second, int gap) {
            this.first = first;
            this.second = second;
            this.gap = gap;
            setBounds(0, 0, first.getBounds().width() + gap + second.getBounds().width(),
                    Math.max(first.getBounds().height(), second.getBounds().height()));
        }

        @Override
        public int getIntrinsicWidth() {
            return getBounds().width();
        }

        @Override
        public int getIntrinsicHeight() {
            return getBounds().height();
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            // The title hands its reading direction on, so right to left puts the "i" on the left.
            boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            Drawable left = rtl ? second : first;
            Drawable right = rtl ? first : second;
            place(canvas, left, bounds.left, bounds);
            place(canvas, right, bounds.right - right.getBounds().width(), bounds);
        }

        private static void place(Canvas canvas, Drawable drawable, int left, Rect bounds) {
            Rect own = drawable.getBounds();
            int saved = canvas.save();
            canvas.translate(left - own.left, bounds.top + (bounds.height() - own.height()) / 2f - own.top);
            drawable.draw(canvas);
            canvas.restoreToCount(saved);
        }

        @Override
        public void setAlpha(int alpha) {
            first.setAlpha(alpha);
            second.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter filter) {
            first.setColorFilter(filter);
            second.setColorFilter(filter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * A small round badge with a "?" in it (#970): the heading blue on a disc of that blue a quarter
     * strength over the row's card, 5:1 or more in every look.
     */
    static final class Mark extends Drawable {
        /** The "?" it shows. */
        static final String GLYPH = "?";
        final int fill;
        final int color;
        private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint letter = new Paint(Paint.ANTI_ALIAS_FLAG);

        Mark(int fill, int color, int size) {
            this.fill = fill;
            this.color = color;
            disc.setStyle(Paint.Style.FILL);
            disc.setColor(fill);
            letter.setColor(color);
            letter.setTextAlign(Paint.Align.CENTER);
            letter.setTextSize(size * 0.66f);
            letter.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        }

        /**
         * The disc's colour in [colors]: their title colour at 12% over the card the rows sit on, a
         * neutral grey rather than the blue badge it was, faint enough that the summary-grey ? on
         * it reads at 4.5:1 or better in every look.
         */
        static int fill(ScreenColors colors) {
            return blend(colors.title, colors.rows, 0.12f);
        }

        static int blend(int over, int under, float amount) {
            int r = Math.round(Color.red(over) * amount + Color.red(under) * (1 - amount));
            int g = Math.round(Color.green(over) * amount + Color.green(under) * (1 - amount));
            int b = Math.round(Color.blue(over) * amount + Color.blue(under) * (1 - amount));
            return Color.rgb(r, g, b);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            float x = bounds.exactCenterX();
            float y = bounds.exactCenterY();
            canvas.drawCircle(x, y, Math.min(bounds.width(), bounds.height()) / 2f, disc);
            Paint.FontMetrics metrics = letter.getFontMetrics();
            canvas.drawText(GLYPH, x, y - (metrics.ascent + metrics.descent) / 2, letter);
        }

        @Override
        public void setAlpha(int alpha) {
            disc.setAlpha(alpha);
            letter.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter filter) {
            disc.setColorFilter(filter);
            letter.setColorFilter(filter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
