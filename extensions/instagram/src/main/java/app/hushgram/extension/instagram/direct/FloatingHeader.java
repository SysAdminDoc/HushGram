/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import app.hushgram.extension.instagram.download.FeedDownloadButton;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * HushGram's header buttons in Instagram's newer chat header (#1214).
 *
 * <p>Some accounts get a floating header: the picture and name centered in a pill, a three-dot button on the
 * right, drawn in Compose. It has no row of call buttons, so the eye of Choose Seen in each chat, the check mark
 * and the chat history button had nowhere to go. Instagram puts the header in a frame inside the chat's header
 * bar ({@link #HEADER}), the ComposeView first, and for each button it shows adds a plain view the button's size,
 * moved to where the button is, to anchor its menus. Ours go in that frame, the same size, left of the leftmost
 * of those, the first one placed nearest Instagram's buttons. They move with them before every draw.
 */
final class FloatingHeader {
    /** The id name of a chat's header bar, which holds the floating header's frame. */
    static final String HEADER = "direct_thread_header";
    /** What the class drawing the floating header is called, as Instagram's build keeps it. */
    static final String COMPOSE = "ComposeView";
    /** Counted for each of our buttons put in a floating header. */
    static final String PLACED = "buttons put in the floating chat header";
    /** What our buttons' tags start with, so Instagram's anchors are told from ours. */
    private static final String OURS = "hushgram_";
    /** The size a button gets before Instagram has shown one of its own. */
    private static final int BUTTON_DP = 44;
    private static final int GLYPH_DP = 24;

    private FloatingHeader() {
    }

    /** The floating header's frame in the chat [root] is in, or null in a chat with Instagram's older header. */
    @Nullable
    static FrameLayout find(View root) {
        View header = ChatPager.nearest(root, HEADER);
        return header instanceof ViewGroup ? frameIn((ViewGroup) header) : null;
    }

    /** The floating header's frame in the chat's header [bar], or null when the bar holds Instagram's older header. */
    @Nullable
    static FrameLayout frameIn(ViewGroup bar) {
        for (int i = 0; i < bar.getChildCount(); i++) {
            View child = bar.getChildAt(i);
            if (child instanceof FrameLayout && isFrame((FrameLayout) child)) return (FrameLayout) child;
        }
        return null;
    }

    /** Whether [button] of ours sits in a floating header. */
    static boolean holds(View button) {
        ViewParent parent = button.getParent();
        return parent instanceof FrameLayout && isFrame((FrameLayout) parent);
    }

    private static boolean isFrame(FrameLayout frame) {
        return frame.getChildCount() > 0 && frame.getChildAt(0).getClass().getName().endsWith(COMPOSE);
    }

    /**
     * Makes a button showing [glyph], tagged [tag], in [frame], left of Instagram's buttons and the ones of ours
     * already there, and counts it against [family].
     */
    static ImageView add(FrameLayout frame, Drawable glyph, String description, String tag, View.OnClickListener tap,
                         View.OnAttachStateChangeListener keep, String family) {
        Context context = frame.getContext();
        ImageView made = new ImageView(context);
        made.setImageDrawable(glyph);
        made.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        made.setImageTintList(ColorStateList.valueOf(FeedDownloadButton.iconColor(context)));
        TypedValue ripple = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true) && ripple.resourceId != 0) {
            made.setBackgroundResource(ripple.resourceId);
        }
        made.setContentDescription(description);
        made.setTag(tag);
        made.setOnClickListener(tap);
        made.addOnAttachStateChangeListener(keep);
        made.addOnAttachStateChangeListener(new Follow(made));
        int size = dp(context, BUTTON_DP);
        // Top left like Instagram's own anchors, whose moves are from the frame's left edge in either direction.
        frame.addView(made, new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.LEFT));
        HookStatus.counted(family, PLACED);
        lay(frame);
        return made;
    }

    /**
     * Lines our buttons in [frame] up left of Instagram's leftmost one, each its size, the first of ours nearest.
     * A button of ours that's hidden takes no room. Before Instagram shows a button of its own, ours stay invisible.
     */
    static void lay(FrameLayout frame) {
        View leftmost = null;
        List<View> ours = new ArrayList<>(2);
        for (int i = 1; i < frame.getChildCount(); i++) {
            View child = frame.getChildAt(i);
            if (isOurs(child)) {
                ours.add(child);
                continue;
            }
            ViewGroup.LayoutParams params = child.getLayoutParams();
            if (child.getClass() != View.class || params == null || params.width <= 0 || params.height <= 0) continue;
            if (leftmost == null || child.getTranslationX() < leftmost.getTranslationX()) leftmost = child;
        }
        if (ours.isEmpty()) return;
        if (leftmost == null) {
            // Invisible, not just see-through, so nothing of ours takes a tap meant for the back button.
            for (View button : ours) {
                if (button.getVisibility() == View.VISIBLE) button.setVisibility(View.INVISIBLE);
            }
            return;
        }
        int width = leftmost.getLayoutParams().width;
        int height = leftmost.getLayoutParams().height;
        float left = leftmost.getTranslationX();
        for (View button : ours) {
            // Only this hides a button of ours as invisible; ChatHeaderFit shows or takes it away.
            if (button.getVisibility() == View.INVISIBLE) button.setVisibility(View.VISIBLE);
            if (button.getVisibility() == View.GONE) continue;
            ViewGroup.LayoutParams params = button.getLayoutParams();
            if (params.width != width || params.height != height) {
                params.width = width;
                params.height = height;
                button.setLayoutParams(params);
                int pad = Math.max(0, (Math.min(width, height) - dp(button.getContext(), GLYPH_DP)) / 2);
                button.setPadding(pad, pad, pad, pad);
            }
            left -= width;
            if (button.getTranslationX() != left) button.setTranslationX(left);
            if (button.getTranslationY() != leftmost.getTranslationY()) button.setTranslationY(leftmost.getTranslationY());
        }
    }

    private static boolean isOurs(View child) {
        Object tag = child.getTag();
        return tag instanceof String && ((String) tag).startsWith(OURS);
    }

    private static int dp(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    /** Lays the frame out again before each draw while [button] is in it, since Instagram moves its buttons as Compose lays the header out. */
    private static final class Follow implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
        private final View button;

        Follow(View button) {
            this.button = button;
        }

        @Override public void onViewAttachedToWindow(View v) {
            v.getViewTreeObserver().addOnPreDrawListener(this);
        }

        @Override public void onViewDetachedFromWindow(View v) {
            v.getViewTreeObserver().removeOnPreDrawListener(this);
        }

        @Override public boolean onPreDraw() {
            try {
                ViewParent parent = button.getParent();
                if (parent instanceof FrameLayout) lay((FrameLayout) parent);
            } catch (Throwable t) {
                Logger.printDebug(() -> "Floating chat header: laying our buttons out failed, " + t);
            }
            return true;
        }
    }
}
