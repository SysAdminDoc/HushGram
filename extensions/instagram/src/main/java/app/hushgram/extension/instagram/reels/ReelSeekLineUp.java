/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.view.View;
import android.view.ViewParent;
import android.widget.SeekBar;

import androidx.annotation.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;

/**
 * Line up the seek bar (#914): a reel's seek bar gets rounded ends and the same gap on each side, starting
 * where the reel's name and caption start, and the time label ({@link ReelTimeLabel}) moves to its right end.
 *
 * <p>The bar keeps its full width, so a drag that starts in a gap still seeks: only its padding at the sides
 * changes, and Android draws the track and moves the handle inside that padding. The gap is how far the
 * reel's name row starts from the reel's edge on screen: the row, whose start is the profile picture's ring
 * and the caption's start, else the caption, else the picture itself, which sits inside its ring. It's
 * measured once laid out and kept, since clear mode hides them; {@link #GAP_DP} until then, Instagram's own
 * margin there. On the right that ends the bar at the edge of the button column, which Instagram keeps as
 * far in.
 *
 * <p>Instagram's own track has square ends. Unless a look of ours already draws the track rounded (the
 * bigger bar, the DM look) or a seek bar shape draws it, it's swapped for a rounded line as thick as
 * Instagram's and in its colors.
 *
 * <p>Off, paused, on an ad or on a bar outside a reel, the bar gets Instagram's padding and track back.
 * Padding Instagram sets after ours is taken as its own. Main thread.
 */
final class ReelSeekLineUp {
    /** The gap at each end before a profile picture has been measured: Instagram's margin for it, in dp. */
    static final float GAP_DP = 16f;
    /** Instagram's track's thickness when it has no bounds yet, and the most taken from them, in dp. */
    static final float THICKNESS_DP = 2f;
    static final float MAX_THICKNESS_DP = 4f;
    /** Instagram's track color behind the played part when it can't be read: white at about a third. */
    static final int TRACK_COLOR = 0x4DFFFFFF;
    /** The reel's profile picture, inside its ring: what the reel holding the bar is found by. */
    static final String AVATAR = "clips_author_profile_pic";
    /** The reel's name row, starting with the picture's ring, and its caption: their start is the bar's. */
    static final String AUTHOR_ROW = "clips_author_info_component";
    static final String CAPTION = "clips_caption_component";
    /** Where the bar's start is taken from, first one shown first. */
    private static final String[] STARTS = {AUTHOR_ROW, CAPTION, AVATAR};
    /** How many parents up from the bar the reel holding the profile picture is looked for. */
    private static final int PAGE_REACH = 12;

    /** What each bar had from Instagram and what was written over it. Weak: a bar that goes takes it along. */
    private static final Map<SeekBar, Held> HELD = new WeakHashMap<>();
    /** The last gap measured, in pixels, or -1 before one. */
    private static int knownGap = -1;
    private static final int[] AT = new int[2];

    private static final class Held {
        int instagramsLeft;
        int instagramsRight;
        /** The padding written at each end, or -1 while the bar has Instagram's. */
        int wroteLeft = -1;
        int wroteRight = -1;
        @Nullable Drawable instagramsTrack;
        @Nullable LayerDrawable track;
    }

    private ReelSeekLineUp() {
    }

    /** Whether the switch is on. */
    static boolean on() {
        return Utils.settingsReady() && Settings.REEL_SEEK_LINE_UP.get();
    }

    /** Whether [bar] has the gaps now, so its time label goes to the end of its track. */
    static boolean lined(SeekBar bar) {
        Held held = HELD.get(bar);
        return held != null && held.wroteLeft >= 0 && bar.getPaddingLeft() == held.wroteLeft
                && bar.getPaddingRight() == held.wroteRight;
    }

    /**
     * Lines [bar] up while [on], with a rounded track of ours when [ownTrack] (no other look or shape draws
     * it), and gives Instagram's padding and track back otherwise.
     */
    static void apply(SeekBar bar, boolean on, boolean ownTrack) {
        Held held = HELD.get(bar);
        if (!on) {
            if (held != null) restore(bar, held);
            return;
        }
        int width = bar.getWidth();
        if (width <= 0) return;
        if (held == null) {
            held = new Held();
            HELD.put(bar, held);
        }
        if (held.wroteLeft < 0 || bar.getPaddingLeft() != held.wroteLeft || bar.getPaddingRight() != held.wroteRight) {
            // The first look, or Instagram padded the bar again since: what it has now is Instagram's.
            held.instagramsLeft = bar.getPaddingLeft();
            held.instagramsRight = bar.getPaddingRight();
        }
        View page = pageOf(bar);
        int[] ends = ends(bar, page, gap(bar, page));
        boolean refit = false;
        if (ends[0] != bar.getPaddingLeft() || ends[1] != bar.getPaddingRight()) {
            bar.setPadding(ends[0], bar.getPaddingTop(), ends[1], bar.getPaddingBottom());
            refit = true;
        }
        held.wroteLeft = ends[0];
        held.wroteRight = ends[1];
        Drawable now = bar.getProgressDrawable();
        if (ownTrack) {
            if (now != null && now != held.track && !rounded(now)) {
                held.instagramsTrack = now;
                held.track = roundedLike(bar, now);
                // A new track is sized and the handle placed for the padding as it is now.
                bar.setProgressDrawable(held.track);
                refit = false;
            }
        } else if (held.track != null && now == held.track) {
            bar.setProgressDrawable(held.instagramsTrack);
            held.track = null;
            held.instagramsTrack = null;
            refit = false;
        }
        if (refit) refit(bar);
    }

    /**
     * The track to keep as Instagram's when another look takes [bar]'s track over from [now]: Instagram's own
     * while [now] is the rounded line of ours, which then lets go of it, and [now] otherwise.
     */
    static Drawable instagrams(SeekBar bar, Drawable now) {
        Held held = HELD.get(bar);
        if (held == null || held.track == null || now != held.track) return now;
        Drawable instagrams = held.instagramsTrack;
        held.track = null;
        held.instagramsTrack = null;
        return instagrams;
    }

    private static void restore(SeekBar bar, Held held) {
        if (held.track != null && bar.getProgressDrawable() == held.track) bar.setProgressDrawable(held.instagramsTrack);
        held.track = null;
        held.instagramsTrack = null;
        if (held.wroteLeft >= 0 && bar.getPaddingLeft() == held.wroteLeft && bar.getPaddingRight() == held.wroteRight) {
            bar.setPadding(held.instagramsLeft, bar.getPaddingTop(), held.instagramsRight, bar.getPaddingBottom());
            refit(bar);
        }
        HELD.remove(bar);
    }

    /**
     * Android sizes the track and places the handle for new padding only when the bar changes size or gets a
     * new track, so they're fitted here: the track as wide as the room between the padding, as AbsSeekBar
     * makes it, and the handle placed again the way AbsSeekBar does for a change of direction.
     */
    private static void refit(SeekBar bar) {
        Drawable track = bar.getProgressDrawable();
        if (track != null) {
            Rect bounds = track.getBounds();
            int width = Math.max(0, bar.getWidth() - bar.getPaddingLeft() - bar.getPaddingRight());
            track.setBounds(bounds.left, bounds.top, bounds.left + width, bounds.bottom);
        }
        bar.onRtlPropertiesChanged(bar.getLayoutDirection());
        bar.invalidate();
    }

    /**
     * The padding at the left and right that puts [bar]'s track [gap] in from each side of [page], its reel, or
     * of the bar itself when there's no page to go by.
     */
    static int[] ends(SeekBar bar, @Nullable View page, int gap) {
        int width = bar.getWidth();
        int left = gap;
        int right = gap;
        if (page != null && page.getWidth() > 0) {
            page.getLocationInWindow(AT);
            int pageLeft = AT[0];
            int pageRight = pageLeft + page.getWidth();
            bar.getLocationInWindow(AT);
            left = pageLeft + gap - AT[0];
            right = AT[0] + width - (pageRight - gap);
        }
        int most = width / 4;
        return new int[] {Math.max(0, Math.min(most, left)), Math.max(0, Math.min(most, right))};
    }

    /**
     * How far in from the edge of [page], [bar]'s reel, its name row starts on screen (else its caption, else
     * its profile picture), from the left, or the right in a right-to-left layout: measured when one shows,
     * else the last one measured, else {@link #GAP_DP}.
     */
    static int gap(SeekBar bar, @Nullable View page) {
        if (page != null) {
            for (String name : STARTS) {
                int measured = startOf(bar, page, name);
                if (measured >= 0) {
                    knownGap = measured;
                    break;
                }
            }
        }
        if (knownGap >= 0) return knownGap;
        return Math.round(GAP_DP * bar.getResources().getDisplayMetrics().density);
    }

    /**
     * How far in from [page]'s start the view called [name] in it starts on screen, or -1 when there's none
     * shown or it starts too far in to be the reel's start.
     */
    private static int startOf(SeekBar bar, View page, String name) {
        int id = FullScreenBars.id(bar.getContext(), name);
        View view = id == 0 ? null : page.findViewById(id);
        if (view == null || view.getWidth() <= 0 || !view.isShown()) return -1;
        view.getLocationInWindow(AT);
        int left = AT[0];
        int right = left + view.getWidth();
        page.getLocationInWindow(AT);
        int measured = bar.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                ? AT[0] + page.getWidth() - right
                : left - AT[0];
        return measured >= 0 && measured < page.getWidth() / 4 ? measured : -1;
    }

    /** The nearest view above [bar] that holds the reel's profile picture, or null. */
    @Nullable
    static View pageOf(SeekBar bar) {
        int id = FullScreenBars.id(bar.getContext(), AVATAR);
        if (id == 0) return null;
        ViewParent parent = bar.getParent();
        for (int i = 0; i < PAGE_REACH && parent instanceof View; i++) {
            View view = (View) parent;
            if (view.findViewById(id) != null) return view;
            parent = view.getParent();
        }
        return null;
    }

    /** Whether [track] already draws a rounded line: one of ours, the bigger bar's or the DM look's. */
    private static boolean rounded(Drawable track) {
        return track instanceof LayerDrawable
                && ((LayerDrawable) track).findDrawableByLayerId(android.R.id.progress) instanceof ReelTimeLabel.Pill;
    }

    /** A rounded line as thick as Instagram's [track] on [bar], in its colors. */
    private static LayerDrawable roundedLike(SeekBar bar, Drawable track) {
        float density = bar.getResources().getDisplayMetrics().density;
        int height = track.getBounds().height();
        float thickness = height > 0
                ? Math.max(density, Math.min(MAX_THICKNESS_DP * density, height))
                : THICKNESS_DP * density;
        Drawable behind = track instanceof LayerDrawable
                ? ((LayerDrawable) track).findDrawableByLayerId(android.R.id.background) : null;
        Drawable played = track instanceof LayerDrawable
                ? ((LayerDrawable) track).findDrawableByLayerId(android.R.id.progress) : null;
        int behindColor = tinted(bar.getProgressBackgroundTintList(), colorOf(behind, TRACK_COLOR));
        int playedColor = tinted(bar.getProgressTintList(), colorOf(played, Color.WHITE));
        return ReelTimeLabel.track(thickness, behindColor, playedColor);
    }

    private static int tinted(@Nullable ColorStateList tint, int color) {
        return tint == null ? color : tint.getDefaultColor();
    }

    /** The color [drawable] paints, looking through the wrappers Android puts around a track's layers, or [fallback]. */
    static int colorOf(@Nullable Drawable drawable, int fallback) {
        for (int i = 0; i < 4 && drawable != null; i++) {
            if (drawable instanceof ColorDrawable) return ((ColorDrawable) drawable).getColor();
            if (drawable instanceof GradientDrawable) {
                ColorStateList color = ((GradientDrawable) drawable).getColor();
                return color == null ? fallback : color.getDefaultColor();
            }
            if (drawable instanceof ShapeDrawable) return ((ShapeDrawable) drawable).getPaint().getColor();
            if (!(drawable instanceof DrawableWrapper)) break;
            drawable = ((DrawableWrapper) drawable).getDrawable();
        }
        return fallback;
    }

    /** Forgets the measured gap. For tests. */
    static void forgetForTests() {
        knownGap = -1;
    }
}
