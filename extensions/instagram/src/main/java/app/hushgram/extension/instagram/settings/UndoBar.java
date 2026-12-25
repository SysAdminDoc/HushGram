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
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.ui.Dim;

/**
 * A message with Undo under a page, as a snackbar is: after Reset to defaults (#970) under the
 * settings, and after a history list's clear there or under the list's own page. The rows stay
 * where they are when it comes and goes. It goes by itself after {@link SettingsDialog#UNDO_SHOWN_MS},
 * longer when the phone's accessibility settings ask for more time to act.
 */
final class UndoBar {
    final LinearLayout view;
    private final TextView message;
    private final TextView undo;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final Runnable expires = this::hide;
    /** What a bar that goes without its Undo tapped does then, or null. */
    @Nullable private Runnable gone;

    UndoBar(Context context, ScreenColors palette) {
        view = new LinearLayout(context);
        view.setId(SettingsDialog.UNDO_ID);
        view.setOrientation(LinearLayout.HORIZONTAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPaddingRelative(Dim.dp(16), Dim.dp(4), Dim.dp(4), Dim.dp(4));
        view.setMinimumHeight(Dim.dp(56));
        message = new TextView(context);
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        message.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        // Said when it comes in, as a snackbar is.
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        view.addView(message, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        undo = new TextView(context);
        undo.setId(SettingsDialog.UNDO_ACTION_ID);
        undo.setText(L10n.t(context, "Undo"));
        undo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        undo.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        undo.setGravity(Gravity.CENTER);
        undo.setMinWidth(Dim.dp(64));
        undo.setMinimumWidth(Dim.dp(64));
        undo.setMinHeight(Dim.dp(48));
        undo.setMinimumHeight(Dim.dp(48));
        undo.setPaddingRelative(Dim.dp(16), 0, Dim.dp(16), 0);
        undo.setFocusable(true);
        undo.setClickable(true);
        undo.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        view.addView(undo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        paint(palette);
        view.setVisibility(View.GONE);
    }

    void paint(ScreenColors palette) {
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(palette.rows);
        surface.setCornerRadius(Dim.dp(ScreenColors.CARD_RADIUS_DP));
        surface.setStroke(Math.max(1, Dim.dp(1)), palette.flat ? palette.outline : palette.divider);
        view.setBackground(surface);
        view.setElevation(Dim.dp(4));
        message.setTextColor(palette.title);
        undo.setTextColor(ScreenColors.dimmedWhenDisabled(palette.heading));
        GradientDrawable focus = new GradientDrawable();
        focus.setColor(Color.TRANSPARENT);
        focus.setCornerRadius(Dim.dp(12));
        focus.setStroke(Dim.dp(2), palette.interactionOutline(Color.TRANSPARENT));
        undo.setBackground(new RippleDrawable(ScreenColors.interactionRipple(palette.heading), focus, null).mutate());
    }

    /**
     * Shows [text] with Undo; a tap on Undo takes the bar away and runs [then]. When the bar goes
     * any other way, by the time running out, a leave or another bar in its place, [otherwise] runs.
     */
    void show(CharSequence text, Runnable then, @Nullable Runnable otherwise) {
        hide();
        message.setText(text);
        gone = otherwise;
        undo.setOnClickListener(tapped -> {
            gone = null;
            hide();
            then.run();
        });
        view.setVisibility(View.VISIBLE);
        int shown = SettingsDialog.UNDO_SHOWN_MS;
        AccessibilityManager accessibility = view.getContext().getSystemService(AccessibilityManager.class);
        if (accessibility != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            shown = accessibility.getRecommendedTimeoutMillis(SettingsDialog.UNDO_SHOWN_MS,
                    AccessibilityManager.FLAG_CONTENT_TEXT | AccessibilityManager.FLAG_CONTENT_CONTROLS);
        }
        timer.postDelayed(expires, shown);
    }

    /** Takes the bar away, if it's there. */
    void hide() {
        timer.removeCallbacks(expires);
        Runnable then = gone;
        gone = null;
        if (view.getVisibility() != View.GONE) {
            view.setVisibility(View.GONE);
            undo.setOnClickListener(null);
        }
        if (then != null) then.run();
    }

    boolean shown() {
        return view.getVisibility() == View.VISIBLE;
    }
}
