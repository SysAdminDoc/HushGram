/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;

/**
 * The Clear all button on Instagram's Notifications page (#1291), and the cover a clear puts over the page.
 * <p>
 * The page is drawn by Compose from a list Instagram builds, and nothing on the phone builds that list again
 * without asking Instagram's server for it, which a local clear won't do. So a tap keeps the account's line
 * ({@link ClearedNotifications#clear}) and covers the page with an All caught up note and Undo, and the cover comes
 * off once the list is built again (the next reply, a pull to refresh, the page opened again), now without the
 * cleared rows. Leaving the page takes the cover with it. A long press brings the cleared rows back.
 * <p>
 * Both sit in the window's content view over the page's place on screen, not in the page, whose container may only
 * take fragments' views. They follow the page each frame and go when it does.
 */
final class ClearAllButton {
    /** The button's tag. */
    static final String TAG = "hushgram_clear_all";

    /** The cover's tag. */
    static final String COVER_TAG = "hushgram_clear_all_cover";

    /** How long the cover stays once the list is built again, so the new list is on screen first. */
    static final long COVER_LINGER_MS = 400;

    /** Instagram's blue, for Undo. */
    private static final int BLUE = 0xFF0095F6;

    private ClearAllButton() {
    }

    /** Puts the button over [page], the Notifications page's view, from when it's in a window until it leaves. */
    static Placement attach(View page, String account) {
        Placement placement = new Placement(page, account);
        page.addOnAttachStateChangeListener(placement);
        if (page.isAttachedToWindow()) placement.onViewAttachedToWindow(page);
        return placement;
    }

    /** The button and, after a clear, its cover, kept over the page's place on screen while the page is there. */
    static final class Placement implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
        final View page;
        final String account;
        @Nullable TextView button;
        @Nullable View cover;
        @Nullable private ViewGroup host;
        @Nullable private ViewTreeObserver watched;
        /** The passes of the list when the cover went up, and the line before the clear, for Undo. */
        private int coverPass;
        private double before = ClearedNotifications.NONE;
        private final Runnable passed = this::passed;
        private final int[] pageAt = new int[2];
        private final int[] hostAt = new int[2];

        Placement(View page, String account) {
            this.page = page;
            this.account = account;
        }

        @Override
        public void onViewAttachedToWindow(View view) {
            if (button != null) return;
            ViewGroup content = view.getRootView().findViewById(android.R.id.content);
            if (content == null) return;
            host = content;
            button = button(view.getContext());
            button.setOnClickListener(tapped -> clear());
            button.setOnLongClickListener(held -> showCleared());
            content.addView(button, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            watched = view.getViewTreeObserver();
            watched.addOnPreDrawListener(this);
            place();
        }

        @Override
        public void onViewDetachedFromWindow(View view) {
            if (watched != null && watched.isAlive()) watched.removeOnPreDrawListener(this);
            watched = null;
            removeCover();
            if (host != null && button != null) host.removeView(button);
            button = null;
            host = null;
        }

        @Override
        public boolean onPreDraw() {
            place();
            return true;
        }

        /** Puts the button at the page's bottom end, and the cover on the page, or hides them while it's hidden. */
        void place() {
            if (button == null || host == null) return;
            boolean shown = page.isShown() && page.getWidth() > 0 && ClearedNotifications.on();
            show(button, shown && cover == null);
            if (cover != null) show(cover, shown);
            if (!shown) return;
            page.getLocationInWindow(pageAt);
            host.getLocationInWindow(hostAt);
            float left = pageAt[0] - hostAt[0];
            float top = pageAt[1] - hostAt[1];
            int margin = dp(page.getContext(), 16);
            // Kept above the navigation bar when the page runs under it.
            int lift = 0;
            WindowInsets insets = page.getRootWindowInsets();
            if (insets != null) {
                int windowBottom = page.getRootView().getHeight() - insets.getSystemWindowInsetBottom();
                lift = Math.max(0, pageAt[1] + page.getHeight() - windowBottom);
            }
            boolean rightToLeft = page.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            float x = rightToLeft ? left + margin : left + page.getWidth() - margin - button.getWidth();
            float y = top + page.getHeight() - margin - lift - button.getHeight();
            move(button, x, y);
            if (cover != null) {
                move(cover, left, top);
                ViewGroup.LayoutParams size = cover.getLayoutParams();
                if (size.width != page.getWidth() || size.height != page.getHeight()) {
                    size.width = page.getWidth();
                    size.height = page.getHeight();
                    cover.setLayoutParams(size);
                }
            }
        }

        /** Keeps the account's line at the newest notification there and covers the page until the list is built again. */
        void clear() {
            if (host == null) return;
            Context context = page.getContext();
            Double was = ClearedNotifications.clear(context, account);
            if (was == null) {
                Utils.showToastShort(L10n.t("Nothing new to clear."));
                return;
            }
            before = was;
            removeCover();
            cover = cover(context, this::undo);
            host.addView(cover, page.getWidth(), page.getHeight());
            coverPass = ClearedNotifications.passes();
            ClearedNotifications.afterPass = passed;
            place();
        }

        /** After a pass of the list: once one has gone through since the clear, the cover comes off a moment later. */
        private void passed() {
            View up = cover;
            if (up == null || ClearedNotifications.passes() <= coverPass) return;
            if (ClearedNotifications.afterPass == passed) ClearedNotifications.afterPass = null;
            Utils.runOnMainThreadDelayed(() -> {
                if (cover == up) removeCover();
            }, COVER_LINGER_MS);
        }

        /** Puts the line back and takes the cover off. The rows are still on the page unless the list was built again. */
        void undo() {
            ClearedNotifications.undo(page.getContext(), account, before);
            boolean rebuilt = ClearedNotifications.passes() > coverPass;
            removeCover();
            if (rebuilt) Utils.showToastShort(L10n.t("They come back when the page reloads."));
        }

        /** Forgets the account's line, so the cleared rows come back with the next list. */
        boolean showCleared() {
            boolean had = ClearedNotifications.showCleared(page.getContext(), account);
            removeCover();
            Utils.showToastShort(had
                    ? L10n.t("They come back when the page reloads.")
                    : L10n.t("Nothing cleared to bring back."));
            return true;
        }

        private void removeCover() {
            if (ClearedNotifications.afterPass == passed) ClearedNotifications.afterPass = null;
            if (cover != null && host != null) host.removeView(cover);
            cover = null;
            place();
        }
    }

    /** The button: Clear all on a pill in Instagram's grey, with Show cleared notifications as its long press. */
    static TextView button(Context context) {
        TextView button = new TextView(context);
        button.setTag(TAG);
        String label = L10n.t("Clear all");
        button.setText(label);
        button.setContentDescription(label);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setTextColor(ink(context));
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(context, 40));
        button.setPadding(dp(context, 18), dp(context, 9), dp(context, 18), dp(context, 9));
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(context, 100));
        pill.setColor(night(context) ? 0xFF262626 : 0xFFEFEFEF);
        button.setBackground(pill);
        button.setElevation(dp(context, 4));
        button.setClickable(true);
        button.setLongClickable(true);
        button.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK,
                        L10n.t("Show cleared notifications")));
            }
        });
        return button;
    }

    /** The cover: the page's background with All caught up, a line under it and Undo, taking every touch. */
    static View cover(Context context, Runnable undo) {
        FrameLayout cover = new FrameLayout(context);
        cover.setTag(COVER_TAG);
        cover.setBackgroundColor(night(context) ? Color.BLACK : Color.WHITE);
        cover.setClickable(true);
        cover.setFocusable(true);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        int ink = ink(context);
        TextView title = new TextView(context);
        title.setText(L10n.t("All caught up"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(ink);
        title.setGravity(Gravity.CENTER);
        column.addView(title);
        TextView line = new TextView(context);
        line.setText(L10n.t("New notifications show up here as they come in."));
        line.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        line.setTextColor((ink & 0x00FFFFFF) | 0xA6000000);
        line.setGravity(Gravity.CENTER);
        line.setPadding(0, dp(context, 6), 0, dp(context, 12));
        column.addView(line);
        TextView again = new TextView(context);
        again.setText(L10n.t("Undo"));
        again.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        again.setTypeface(Typeface.DEFAULT_BOLD);
        again.setTextColor(BLUE);
        again.setGravity(Gravity.CENTER);
        again.setMinHeight(dp(context, 48));
        again.setMinWidth(dp(context, 96));
        again.setPadding(dp(context, 16), 0, dp(context, 16), 0);
        again.setClickable(true);
        again.setOnClickListener(tapped -> undo.run());
        again.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
            }
        });
        column.addView(again);
        int side = dp(context, 32);
        column.setPadding(side, 0, side, 0);
        cover.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return cover;
    }

    private static void show(View view, boolean shown) {
        int visibility = shown ? View.VISIBLE : View.GONE;
        if (view.getVisibility() != visibility) view.setVisibility(visibility);
    }

    private static void move(View view, float x, float y) {
        if (Math.abs(view.getTranslationX() - x) > 0.5f) view.setTranslationX(x);
        if (Math.abs(view.getTranslationY() - y) > 0.5f) view.setTranslationY(y);
    }

    /** The theme's main text color, or white or black for the night mode in use. */
    private static int ink(Context context) {
        TypedArray read = context.obtainStyledAttributes(new int[]{android.R.attr.textColorPrimary});
        try {
            ColorStateList colors = read.getColorStateList(0);
            if (colors != null) return colors.getDefaultColor();
        } finally {
            read.recycle();
        }
        return night(context) ? Color.WHITE : Color.BLACK;
    }

    private static boolean night(Context context) {
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
