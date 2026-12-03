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

/**
 * The top of a category's own page (#970): the category's tile at the start and its name beside it,
 * one compact row like the home page's {@link SettingsHeader}. It stands in for the page's heading
 * row and names the page, so the bar over it leaves HushGram's name to the main page. The column it
 * replaced, a large tile over the name, the category's line and What is this?, took about 190 dp.
 */
final class PageHero {
    /** Tags of its parts, for the tests. */
    static final String TAG = "hushgram_page_hero";
    static final String TILE = "hushgram_page_hero_tile";
    static final String TITLE = "hushgram_page_hero_title";

    private PageHero() {
    }

    /** A new hero for [heading], filled in. */
    static View create(Context context, HushgramPreferenceFragment.Heading heading) {
        LinearLayout row = new LinearLayout(context);
        row.setTag(TAG);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(0, dp(context, 12), 0, dp(context, 8));

        ImageView tile = new ImageView(context);
        tile.setTag(TILE);
        tile.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int inset = dp(context, CategoryTiles.HERO_INSET_DP);
        tile.setPadding(inset, inset, inset, inset);
        // The name beside it says the same.
        tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int size = dp(context, CategoryTiles.HERO_TILE_DP);
        LinearLayout.LayoutParams tileSpace = new LinearLayout.LayoutParams(size, size);
        tileSpace.setMarginEnd(dp(context, SettingsHeader.LOGO_GAP_DP));
        row.addView(tile, tileSpace);

        TextView title = new TextView(context);
        title.setTag(TITLE);
        // As the home page's name: plain bold on one line, a long name ending in an ellipsis.
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        title.setAccessibilityHeading(true);
        row.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bind(row, heading);
        return row;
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
        // The home page's sides in the look on show, so the tile lines up with its logo.
        int side = dp(context, SettingsHeader.sideDp(colors));
        hero.setPaddingRelative(side, hero.getPaddingTop(), side, hero.getPaddingBottom());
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
