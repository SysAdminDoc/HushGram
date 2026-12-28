/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.hushgram.extension.shared.L10n;

/**
 * The top of a category's own page, under its tabs. Since the 2026-12-28 redesign the bar over the
 * page names it, next to Back, so this row holds no tile or name of its own: it's the room between
 * the tabs and the first card. Settings Meta can see says here, once, what every switch on it risks,
 * in place of a red line under each one. Before that it was the category's tile and name, centred
 * (#970), and before that a 190 dp column.
 */
final class PageHero {
    /** Tags of its parts, for the tests. */
    static final String TAG = "hushgram_page_hero";
    static final String NOTE = "hushgram_page_hero_note";
    /** The room over and under the row. */
    static final int TOP_DP = 4;
    static final int BOTTOM_DP = 6;

    private PageHero() {
    }

    /** A new hero for [heading], filled in. */
    static View create(Context context, HushgramPreferenceFragment.Heading heading) {
        LinearLayout row = new LinearLayout(context);
        row.setTag(TAG);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPaddingRelative(0, dp(context, TOP_DP), 0, dp(context, BOTTOM_DP));
        TextView note = new TextView(context);
        note.setTag(NOTE);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, ScreenColors.SUMMARY_SP);
        note.setLineSpacing(dp(context, 2), 1);
        note.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        row.addView(note, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bind(row, heading);
        return row;
    }

    /** Whether [heading] is Settings Meta can see, rather than What's new on the same page. */
    static boolean metaPage(HushgramPreferenceFragment.Heading heading) {
        return HistoryAndMetaPage.META_SECTION_KEY.equals(heading.getKey()) && SettingsIcons.PRIVACY.equals(heading.icon);
    }

    /** What Settings Meta can see says over its switches. */
    static String metaNote() {
        return L10n.t("Meta can see when these are on. Using them can get your account suspended.");
    }

    /** Fills [hero] in for [heading], in the colours on show. */
    static void bind(View hero, HushgramPreferenceFragment.Heading heading) {
        Context context = hero.getContext();
        ScreenColors colors = ScreenColors.current();
        TextView note = hero.findViewWithTag(NOTE);
        boolean meta = metaPage(heading);
        note.setText(meta ? metaNote() : null);
        note.setTextColor(MetaSees.red(colors));
        note.setVisibility(meta ? View.VISIBLE : View.GONE);
        int side = dp(context, colors.flat ? ScreenColors.FLAT_SIDE_DP : ScreenColors.LABEL_SIDE_DP);
        hero.setPaddingRelative(side, dp(context, meta ? 8 : TOP_DP), side, dp(context, meta ? 12 : BOTTOM_DP));
        hero.setBackground(null);
    }

    /**
     * A text button in the look's accent, 48dp tall, that a screen reader calls a button: Got it on
     * the risk notice. {@link #paintLink} gives it the look's colours.
     */
    static TextView link(Context context, CharSequence text, String tag) {
        TextView link = new TextView(context);
        link.setTag(tag);
        link.setText(text);
        link.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        link.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        link.setGravity(Gravity.CENTER);
        link.setMinHeight(dp(context, 48));
        link.setMinimumHeight(dp(context, 48));
        link.setPaddingRelative(dp(context, 16), 0, dp(context, 16), 0);
        link.setFocusable(true);
        link.setClickable(true);
        // A screen reader calls it a button, which is what a tap on it does.
        link.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        return link;
    }

    /** [link] in [colors]: the accent, a ripple and a focus outline. */
    static void paintLink(TextView link, ScreenColors colors) {
        link.setTextColor(ScreenColors.dimmedWhenDisabled(colors.heading));
        GradientDrawable focus = new GradientDrawable();
        focus.setCornerRadius(dp(link.getContext(), 12));
        focus.setColor(Color.TRANSPARENT);
        focus.setStroke(dp(link.getContext(), 2), colors.interactionOutline(Color.TRANSPARENT));
        link.setBackground(new RippleDrawable(ScreenColors.interactionRipple(colors.heading), focus, null).mutate());
    }

    private static int dp(Context context, int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics()));
    }
}
