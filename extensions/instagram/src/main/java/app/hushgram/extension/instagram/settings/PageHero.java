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
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.hushgram.extension.shared.L10n;

/**
 * The top of a category's own page (#970): the category's tile, large, its name, the line on what
 * it's for, and What is this?, which opens the help sheet with a little more. It stands in for the
 * page's heading row and names the page, so the bar over it leaves HushGram's name to the main page.
 */
final class PageHero {
    /** Tags of its parts, for the tests. */
    static final String TAG = "hushgram_page_hero";
    static final String TILE = "hushgram_page_hero_tile";
    static final String TITLE = "hushgram_page_hero_title";
    static final String INTRO = "hushgram_page_hero_intro";
    static final String MORE = "hushgram_page_hero_more";

    private PageHero() {
    }

    /** A new hero for [heading], filled in. */
    static View create(Context context, HushgramPreferenceFragment.Heading heading) {
        LinearLayout column = new LinearLayout(context);
        column.setTag(TAG);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setPaddingRelative(dp(context, 24), dp(context, 12), dp(context, 24), dp(context, 8));

        ImageView tile = new ImageView(context);
        tile.setTag(TILE);
        tile.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int inset = dp(context, 15);
        tile.setPadding(inset, inset, inset, inset);
        // The name under it says the same.
        tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int size = dp(context, CategoryTiles.HERO_TILE_DP);
        column.addView(tile, new LinearLayout.LayoutParams(size, size));

        TextView title = new TextView(context);
        title.setTag(TITLE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setGravity(Gravity.CENTER);
        title.setAccessibilityHeading(true);
        LinearLayout.LayoutParams titleSpace = wide();
        titleSpace.topMargin = dp(context, 14);
        column.addView(title, titleSpace);

        TextView intro = new TextView(context);
        intro.setTag(INTRO);
        intro.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        intro.setGravity(Gravity.CENTER);
        intro.setLineSpacing(dp(context, 2), 1);
        LinearLayout.LayoutParams introSpace = wide();
        introSpace.topMargin = dp(context, 6);
        column.addView(intro, introSpace);

        TextView more = link(context, L10n.t("What is this?"), MORE);
        LinearLayout.LayoutParams moreSpace = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        moreSpace.topMargin = dp(context, 2);
        column.addView(more, moreSpace);
        bind(column, heading);
        return column;
    }

    /** Fills [hero] in for [heading], in the colours on show. */
    static void bind(View hero, HushgramPreferenceFragment.Heading heading) {
        Context context = hero.getContext();
        ScreenColors colors = ScreenColors.current();
        ImageView tile = hero.findViewWithTag(TILE);
        tile.setImageDrawable(SettingsIcons.icon(context, heading.icon, Color.WHITE));
        tile.setBackground(CategoryTiles.tile(context, CategoryTiles.of(heading), CategoryTiles.HERO_RADIUS_DP));
        TextView title = hero.findViewWithTag(TITLE);
        title.setText(heading.getTitle());
        title.setTextColor(colors.title);
        TextView intro = hero.findViewWithTag(INTRO);
        intro.setText(heading.intro);
        intro.setTextColor(colors.summary);
        intro.setVisibility(TextUtils.isEmpty(heading.intro) ? View.GONE : View.VISIBLE);
        TextView more = hero.findViewWithTag(MORE);
        paintLink(more, colors);
        more.setOnClickListener(tapped -> HelpSheet.show(tapped.getContext(), heading.getTitle(), moreText(heading)));
        hero.setBackground(null);
    }

    /**
     * What What is this? shows: the category's line, then how the page works. The "?" line only
     * while descriptions sit behind it, and the reset line only on a page that has Reset to defaults.
     */
    static CharSequence moreText(HushgramPreferenceFragment.Heading heading) {
        StringBuilder text = new StringBuilder();
        if (!TextUtils.isEmpty(heading.intro)) text.append(heading.intro);
        if (Settings.DESCRIPTIONS_BEHIND_INFO.savedValue()) {
            if (text.length() > 0) text.append("\n\n");
            text.append(L10n.t("Tap the ? next to a setting to read what it does."));
        }
        if (heading.resettable) {
            if (text.length() > 0) text.append("\n\n");
            text.append(L10n.t("Reset to defaults, at the bottom of the page, puts its switches and choices back "
                    + "the way HushGram comes. Undo then brings yours back."));
        }
        return text.toString();
    }

    private static LinearLayout.LayoutParams wide() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /**
     * A text button in the look's accent, 48dp tall, that a screen reader calls a button: What is
     * this? here, and Got it on the risk notice. {@link #paintLink} gives it the look's colours.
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
