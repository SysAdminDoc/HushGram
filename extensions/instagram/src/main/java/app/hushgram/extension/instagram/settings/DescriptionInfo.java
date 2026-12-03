/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.preference.ListPreference;
import android.preference.Preference;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.accessibility.AccessibilityManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import app.hushgram.extension.shared.L10n;

/**
 * A row's description behind a help button, a small question mark (#130), for a shorter page. The
 * button sits in the row's widget frame just before its switch or chevron, so the buttons of all
 * the rows line up whatever their titles are; a tap on it shows the description and the rest of the
 * row works as before. Off, or with a screen reader exploring by touch, the description stays under
 * the title as before.
 */
final class DescriptionInfo {
    /** The help button's tag, so a recycled row's button can be found and taken off. */
    static final String BUTTON_TAG = "hushgram_description_info";
    /** Where a row keeps its description, in its extras. */
    private static final String DESCRIPTION_KEY = "hushgram_description";
    /** Set while a search is on: a row found by a word of its description shows that word. */
    static volatile boolean searching;

    private DescriptionInfo() {
    }

    /**
     * Gives [row] its description: the summary it shows, and what its ? button shows while descriptions
     * sit behind it. Anything else the row's summary says later, such as a count or what to turn on
     * first ([note]), stays under the title.
     */
    static void describe(Preference row, CharSequence description, @Nullable CharSequence note) {
        row.getExtras().putCharSequence(DESCRIPTION_KEY, description);
        row.setSummary(note != null ? note : description);
    }

    static void describe(Preference row, CharSequence description) {
        describe(row, description, null);
    }

    /**
     * Puts [preference]'s description behind the help button on [row], or the row back as Android
     * drew it. What the summary says besides the description stays in its place, and so does the
     * name of a row of choices.
     */
    static void bind(View row, Preference preference) {
        TextView title = row.findViewById(android.R.id.title);
        TextView summary = row.findViewById(android.R.id.summary);
        View found = row.findViewById(android.R.id.widget_frame);
        if (title == null || summary == null || !(found instanceof LinearLayout)) return;
        LinearLayout frame = (LinearLayout) found;
        View button = frame.findViewWithTag(BUTTON_TAG);
        CharSequence description = describing(preference);
        if (!wanted(row.getContext(), description)) {
            if (button != null) {
                frame.removeView(button);
                // Preference hides an empty frame only when it builds the row, which a recycled row skips.
                if (frame.getChildCount() == 0) frame.setVisibility(View.GONE);
            }
            return;
        }
        // Android's own bind shows the summary again on the next bind, so changing it here is undone
        // for a row that no longer wants it.
        CharSequence shown = preference.getSummary();
        if (TextUtils.equals(shown, description)) {
            shown = preference instanceof ListPreference ? ((ListPreference) preference).getEntry() : null;
        }
        summary.setText(shown);
        summary.setVisibility(TextUtils.isEmpty(shown) ? View.GONE : View.VISIBLE);

        // The southstar21 help button: a 22 dp circle, as tall as the title's letters once those pass 22 dp
        // so a larger font size still grows it. It is 48 dp wide to tap and as tall as a switch, so it
        // makes no row taller.
        int size = Math.max(dp(row, 22), Math.round(title.getTextSize()));
        int across = dp(row, 13);
        int along = dp(row, 5);
        ImageView help = button instanceof ImageView ? (ImageView) button : new ImageView(row.getContext());
        if (button == null) {
            help.setTag(BUTTON_TAG);
            help.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33808080), null, null));
            frame.addView(help, 0, new LinearLayout.LayoutParams(0, 0));
        }
        help.setContentDescription(preference.getTitle() + ", " + L10n.t("What is this?"));
        help.setPadding(across, along, across, along);
        help.setImageDrawable(new Mark(!ScreenColors.current().light, size));
        ViewGroup.LayoutParams square = help.getLayoutParams();
        square.width = size + 2 * across;
        square.height = size + 2 * along;
        help.setLayoutParams(square);
        // Android lays the frame out as a column, for the one widget it holds; the button is beside it.
        frame.setOrientation(LinearLayout.HORIZONTAL);
        // A greyed-out row disables its views, and what it does is still worth reading.
        help.setEnabled(true);
        help.setOnClickListener(v -> show(v.getContext(), preference.getTitle(), description));
        frame.setVisibility(View.VISIBLE);
    }

    /** What [preference] says about itself, or null when it has no description to put behind a button. */
    @Nullable
    private static CharSequence describing(Preference preference) {
        CharSequence given = preference.getExtras().getCharSequence(DESCRIPTION_KEY);
        if (given != null) return TextUtils.isEmpty(preference.getSummary()) ? null : given;
        // A row nobody described says what it does in its summary, until a greyed-out row's line says why.
        boolean says = preference instanceof HushgramPreferenceFragment.Toggle
                || preference instanceof HushgramPreferenceFragment.DescribedChoice;
        return says && preference.isEnabled() ? preference.getSummary() : null;
    }

    /** Whether a row with [description] shows it behind the help button now. */
    private static boolean wanted(Context context, @Nullable CharSequence description) {
        if (TextUtils.isEmpty(description) || searching || !Settings.DESCRIPTIONS_BEHIND_INFO.savedValue()) return false;
        AccessibilityManager accessibility = context.getSystemService(AccessibilityManager.class);
        return accessibility == null || !accessibility.isTouchExplorationEnabled();
    }

    /** The southstar21 help sheet: a card with round top corners at the foot of the screen, and Got it. */
    static Dialog show(Context context, CharSequence title, CharSequence description) {
        ScreenColors palette = ScreenColors.current();
        Context themed = HushgramPreferenceFragment.themed(context);
        Dialog sheet = new Dialog(themed, palette.light
                ? android.R.style.Theme_DeviceDefault_Light_Dialog_NoActionBar
                : android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        LinearLayout content = new LinearLayout(themed);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(content, 20), dp(content, 10), dp(content, 20), dp(content, 20));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(palette.card);
        float radius = dp(content, 24);
        shape.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        content.setBackground(shape);

        View handle = new View(themed);
        GradientDrawable handleShape = new GradientDrawable();
        handleShape.setColor(palette.tertiary());
        handleShape.setCornerRadius(dp(content, 3));
        handle.setBackground(handleShape);
        LinearLayout.LayoutParams handleSpace = new LinearLayout.LayoutParams(dp(content, 36), dp(content, 5));
        handleSpace.gravity = Gravity.CENTER_HORIZONTAL;
        handleSpace.bottomMargin = dp(content, 14);
        content.addView(handle, handleSpace);

        TextView name = new TextView(themed);
        name.setText(title);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(palette.title);
        content.addView(name);

        TextView body = new TextView(themed);
        body.setText(description);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        body.setTextColor(palette.title);
        body.setLineSpacing(0, 1.2f);
        body.setPadding(0, dp(content, 14), 0, dp(content, 18));
        content.addView(body);

        TextView done = new TextView(themed);
        done.setText(L10n.t("Got it"));
        done.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        done.setTypeface(Typeface.DEFAULT_BOLD);
        done.setTextColor(Color.WHITE);
        done.setGravity(Gravity.CENTER);
        done.setMinHeight(dp(content, 48));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(ScreenColors.ACCENT);
        pill.setCornerRadius(dp(content, 24));
        done.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), pill, null));
        done.setOnClickListener(v -> sheet.dismiss());
        content.addView(done, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        sheet.setContentView(content);
        Window window = sheet.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.BOTTOM);
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setWindowAnimations(android.R.style.Animation_InputMethod);
            window.setDimAmount(0.4f);
        }
        sheet.setCanceledOnTouchOutside(true);
        sheet.show();
        return sheet;
    }

    private static int dp(View view, int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                view.getResources().getDisplayMetrics()));
    }

    /** The help button: a soft accent disc with a bold accent question mark, as southstar21 draws it. */
    static final class Mark extends Drawable {
        private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint letter = new Paint(Paint.ANTI_ALIAS_FLAG);

        Mark(boolean dark, int size) {
            disc.setColor((ScreenColors.ACCENT & 0x00FFFFFF) | (dark ? 0x40000000 : 0x24000000));
            letter.setColor(ScreenColors.ACCENT);
            letter.setTextAlign(Paint.Align.CENTER);
            letter.setTextSize(size * 13f / 22f);
            letter.setTypeface(Typeface.DEFAULT_BOLD);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            float x = bounds.exactCenterX();
            float y = bounds.exactCenterY();
            canvas.drawCircle(x, y, bounds.width() / 2f, disc);
            Paint.FontMetrics metrics = letter.getFontMetrics();
            canvas.drawText("?", x, y - (metrics.ascent + metrics.descent) / 2, letter);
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
