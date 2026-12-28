/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.view.View;

import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;

/**
 * The media frames Inset rounded media has drawn a little smaller (#1003), with the scale each had, so
 * the switch going off can put every one back. Part of the Rounded post corners patch.
 *
 * <p>A rounded frame fills the screen from edge to edge, so only its corners were cut and the rounded
 * shape sat against the screen's sides. Inset scales the frame down about its middle, the same amount
 * across and down so the picture keeps its shape and nothing more is cropped, until a gap as wide as
 * the corner shows on its left and right. That's a scale on the view, not a new layout: Instagram
 * measures and lays the frame out as before, and the view system maps each touch through the scale,
 * so a tap, a double tap like, a carousel swipe and a video's buttons land where they're drawn.
 *
 * <p>A frame whose scale Instagram set itself (an animation, say) is left alone, and one it changes
 * after it was inset is Instagram's again. Frames are held weakly. Main thread only.
 */
final class InsetFrames {
    /** What a frame had before it was inset, and the scale it was given. */
    private static final class Kept {
        final float scaleX;
        final float scaleY;
        final boolean pivotSet;
        final float pivotX;
        final float pivotY;
        float given = 1f;

        Kept(View view) {
            scaleX = view.getScaleX();
            scaleY = view.getScaleY();
            pivotSet = view.isPivotSet();
            pivotX = view.getPivotX();
            pivotY = view.getPivotY();
        }
    }

    private final Map<View, Kept> kept = new WeakHashMap<>();

    /** Whether frames are inset now: the switch on, HushGram not paused, the settings read. */
    static boolean wanted() {
        return Utils.settingsReady() && Settings.INSET_ROUNDED_MEDIA.get();
    }

    /** The gap on each side, in pixels: as wide as the corner Corner size picks. */
    static float margin(View view) {
        return Settings.ROUNDED_CORNER_SIZE.get().dp * view.getResources().getDisplayMetrics().density;
    }

    /**
     * The scale that leaves [margin] pixels free on each side of a frame [width] pixels wide, or 1 when
     * the frame isn't laid out yet or is too narrow to give up that much.
     */
    static float scaleFor(int width, float margin) {
        if (width <= 0 || margin <= 0 || width <= 8 * margin) return 1f;
        return (width - 2 * margin) / width;
    }

    /**
     * Scales [view] about its middle so [margin] pixels show on its left and right. False when nothing
     * changed: it already has that scale, it isn't laid out, or its scale is Instagram's.
     */
    boolean inset(View view, float margin) {
        Kept before = kept.get(view);
        if (before != null && (view.getScaleX() != before.given || view.getScaleY() != before.given)) {
            // Instagram scaled it since: it's Instagram's again.
            kept.remove(view);
            return false;
        }
        float scale = scaleFor(view.getWidth(), margin);
        if (before == null) {
            if (scale == 1f || view.getScaleX() != 1f || view.getScaleY() != 1f) return false;
            before = new Kept(view);
            kept.put(view, before);
        }
        // The middle is set rather than left to the default, which a pivot Instagram set would replace.
        float middleX = view.getWidth() / 2f;
        float middleY = view.getHeight() / 2f;
        if (!view.isPivotSet() || view.getPivotX() != middleX) view.setPivotX(middleX);
        if (view.getPivotY() != middleY) view.setPivotY(middleY);
        if (before.given == scale) return false;
        before.given = scale;
        view.setScaleX(scale);
        view.setScaleY(scale);
        return true;
    }

    /** Puts [view] back to the scale it had, if it was inset. */
    void putBack(View view) {
        Kept before = kept.remove(view);
        if (before != null) restore(view, before);
    }

    /** Gives every frame inset so far its scale back, and forgets them. */
    void putBack() {
        for (Map.Entry<View, Kept> entry : new ArrayList<>(kept.entrySet())) {
            View view = entry.getKey();
            if (view != null) restore(view, entry.getValue());
        }
        kept.clear();
    }

    private static void restore(View view, Kept before) {
        // Only what this changed goes back: a scale Instagram set since stays.
        if (view.getScaleX() == before.given) view.setScaleX(before.scaleX);
        if (view.getScaleY() == before.given) view.setScaleY(before.scaleY);
        if (before.pivotSet) {
            view.setPivotX(before.pivotX);
            view.setPivotY(before.pivotY);
        } else {
            view.resetPivot();
        }
    }

    boolean isEmpty() {
        return kept.isEmpty();
    }

    int size() {
        return kept.size();
    }

    /** Forgets every frame without touching it. Tests only. */
    void clear() {
        kept.clear();
    }
}
