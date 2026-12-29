/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.ResourceIdCache;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Change the like animation" patch's Fly the heart to Like switch (#1280).
 *
 * <p>The way Instagram does it on iPhone: once the heart a double tap pops up has popped
 * ({@link #POP_MS}), it flies to the post's Like button and shrinks into it. {@link LikeHeartGrowth}
 * hands on what the patch tells it: which heart started playing ({@link #played}) and each draw of a
 * heart ({@link #begin}, {@link #end}). At the first draw after the pop, the heart as it looks then is
 * drawn once into a picture, and the picture flies in the overlay of the nearest view holding both the
 * heart and a Like button, so it can leave the heart's own view. From then on the heart's own draws are
 * clipped away until its animation is over ({@link #HIDE_MS}).
 *
 * <p>The Like button is Instagram's own view: {@link #FEED_LIKE_BUTTON} under a feed post, the nearest one
 * below the heart, or {@link #REELS_LIKE_BUTTON} beside a reel, the nearest one. Only a button inside the
 * window counts, so the reel on the page laid out beside Home never pulls a heart off the side.
 *
 * <p>Some accounts get Instagram's newer look, where neither id is there (#1280). Beside a reel the Like
 * button is then a component named {@link #REELS_COMPONENT_LIKE_BUTTON}, taken only inside the column of
 * buttons {@link #REELS_COMPONENT_BUTTONS}, since other screens use that name too. Under a feed post the
 * whole row of buttons is one view Compose draws in ({@link #COMPOSE_VIEW}), with no view for Like at all:
 * the row is the nearest such view below the heart that is as wide as a row and no taller, and Like sits
 * at its start, {@link #ROW_LIKE_START_DP} in and {@link #ROW_LIKE_BOTTOM_DP} up from its bottom, the dots
 * of a carousel taking the room above it. The ids come first, so the older look is found as before.
 *
 * <p>Where no Like button shows (a heart somewhere else), the heart plays as it was. Only what's on screen
 * is drawn: nothing is liked, sent or stored. With the switch off or HushGram paused the heart is drawn as
 * it was.
 */
public final class LikeHeartFlight {
    /** The Like button under a feed post. */
    static final String FEED_LIKE_BUTTON = FeedSaveRow.LIKE_BUTTON;
    /** The Like button beside a reel. */
    static final String REELS_LIKE_BUTTON = "clips_ufi_like_button";
    /** The Like button beside a reel in Instagram's newer look, a component (#1280). */
    static final String REELS_COMPONENT_LIKE_BUTTON = "like_button";
    /** The column of buttons beside a reel in the newer look, the only place {@link #REELS_COMPONENT_LIKE_BUTTON} is taken. */
    static final String REELS_COMPONENT_BUTTONS = "clips_ufi_component";
    /** What the view Compose draws in is called. Instagram's build keeps the name. */
    static final String COMPOSE_VIEW = "AndroidComposeView";

    /** In the newer feed look, how far in from the row's start the middle of Like is. */
    static final int ROW_LIKE_START_DP = 24;
    /** And how far up from the row's bottom, which leaves room above it for a carousel's dots. */
    static final int ROW_LIKE_BOTTOM_DP = 23;
    /** The size of the Like icon there. */
    static final int ROW_LIKE_DP = 24;
    /** The tallest a row of buttons under a post is taken to be. */
    private static final int ROW_TALLEST_DP = 96;

    /** How long after it starts playing the heart has popped and starts to fly. */
    static final long POP_MS = 450L;
    /** How long the flight takes. */
    static final long FLY_MS = 380L;
    /** How long after it starts playing the heart's own draws stay hidden, past the end of its animation. */
    static final long HIDE_MS = 2_500L;
    /** How long past the pop the heart's view is asked to draw again, should nothing else draw it. */
    private static final long NUDGE_MS = 20L;
    /** The share of the flight at whose end the heart has faded into the button. */
    private static final float FADE_FROM = 0.8f;
    /** How much bigger than the heart the picture of it is, for Grow the heart's larger steps. */
    private static final float ROOM = 2f;
    /** The largest side of the picture, in pixels. */
    private static final int LARGEST = 2_048;
    /** How many parents up from the heart's view a Like button is looked for. */
    private static final int ANCESTORS = 12;
    /** The share of the Like button's smaller side the heart shrinks to. */
    private static final float LANDED = 0.7f;

    static final String COUNT_FLOWN = "hearts flown to Like";
    static final String DRAW = "heart flight";

    private static final int IDLE = 0;
    private static final int WAITING = 1;
    private static final int LAUNCHING = 2;
    private static final int FLYING = 3;

    private static final ResourceIdCache ids = new ResourceIdCache();

    private static LongSupplier clock = SystemClock::uptimeMillis;
    private static WeakReference<Object> heart = new WeakReference<>(null);
    private static long playedAt;
    private static int state = IDLE;
    /** True while the heart is drawn into the picture, so that draw is left alone. */
    private static boolean capturing;
    /** Whether the played heart's view has been asked to draw again after the pop. */
    private static boolean nudged;
    /** The canvas {@link #begin} clipped and {@link #end} gives back, or null. */
    @Nullable
    private static Canvas hidden;
    @Nullable
    private static Flight flight;

    private LikeHeartFlight() {
    }

    /** Whether the switch is on and HushGram is ready and not paused. */
    static boolean enabled() {
        return Utils.settingsReady() && Settings.FLY_LIKE_HEART.get();
    }

    /** From {@link LikeHeartGrowth#played}, with a heart that started playing. Never throws. */
    static void played(@Nullable Object drawable) {
        try {
            if (drawable == null || !enabled()) return;
            tap(drawable, clock.getAsLong());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.LIKE_ANIMATION, DRAW, failure);
        }
    }

    /** [drawable] started playing at [now]: it flies once it has popped. */
    static void tap(Object drawable, long now) {
        heart = new WeakReference<>(drawable);
        playedAt = now;
        state = WAITING;
        nudged = false;
    }

    /**
     * From {@link LikeHeartGrowth#begin}, first, with a heart and the canvas it draws on: sends the
     * played heart off once it has popped, and clips its own draw away while it's flying. Never throws.
     */
    static void begin(@Nullable Object drawable, @Nullable Canvas canvas) {
        if (capturing) return;
        hidden = null;
        try {
            if (canvas == null || !(drawable instanceof Drawable) || state == IDLE || drawable != heart.get()) return;
            long now = clock.getAsLong();
            if (now - playedAt > HIDE_MS) {
                state = IDLE;
                return;
            }
            if (state == WAITING && now - playedAt < POP_MS && !nudged) {
                // A heart whose view only scales and fades, as the reels' view does, isn't drawn again by itself, so
                // the view is asked for a draw once the heart has popped, and the flight starts in it.
                nudged = true;
                View host = hostOf((Drawable) drawable);
                if (host != null) host.postInvalidateDelayed(POP_MS - (now - playedAt) + NUDGE_MS);
            }
            if (state == WAITING && now - playedAt >= POP_MS) launch((Drawable) drawable, canvas);
            if (state != FLYING) return;
            canvas.save();
            hidden = canvas;
            canvas.clipRect(0, 0, 0, 0);
        } catch (Throwable failure) {
            state = IDLE;
            HookStatus.threw(FamilyNames.LIKE_ANIMATION, DRAW, failure);
        }
    }

    /** From {@link LikeHeartGrowth#end}, last: gives back what {@link #begin} clipped. Never throws. */
    static void end() {
        if (capturing) return;
        try {
            Canvas canvas = hidden;
            hidden = null;
            if (canvas != null) canvas.restore();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.LIKE_ANIMATION, DRAW, failure);
        }
    }

    /**
     * Finds the heart's view and the Like button, draws the heart into a picture and posts the flight
     * onto the overlay of the view holding both. Anything missing leaves the heart as it was.
     */
    private static void launch(Drawable drawable, Canvas canvas) {
        state = IDLE;
        View host = hostOf(drawable);
        if (host == null) {
            stays("the heart isn't in a view");
            return;
        }
        if (!host.isAttachedToWindow() || host.getWidth() <= 0 || host.getHeight() <= 0) {
            stays("the heart's view isn't showing");
            return;
        }
        RectF shown = shownIn(host, drawable, canvas);
        if (shown == null) {
            stays("the heart has no size");
            return;
        }
        int[] at = new int[2];
        host.getLocationInWindow(at);
        Target target = likeButton(host, at[0] + shown.centerX(), at[1] + shown.centerY());
        if (target == null) {
            stays("no Like button shows near the heart");
            return;
        }
        Bitmap picture = picture(drawable, shown);
        if (picture == null) {
            stays("the heart is too big to picture");
            return;
        }
        Flight next = new Flight(target.container, host, target.button, target.row, shown, picture);
        flight = next;
        state = LAUNCHING;
        target.container.post(next::attach);
    }

    /** Logs, with Debug logging on, why the heart [why] plays where it is. */
    private static void stays(String why) {
        Logger.printDebug(() -> "Fly the heart: " + why + ", so it plays in place");
    }

    /** The view [drawable] draws into, through any drawables wrapping it, or null. */
    @Nullable
    private static View hostOf(Drawable drawable) {
        Object callback = drawable.getCallback();
        for (int level = 0; level < 4 && callback instanceof Drawable; level++) callback = ((Drawable) callback).getCallback();
        return callback instanceof View ? (View) callback : null;
    }

    /**
     * Where the heart shows in [host]'s own space: its bounds through the canvas's matrix on a hardware
     * canvas, which starts at the view, or the bounds themselves, or the bounds' size in the middle of
     * the view when neither falls inside it.
     */
    @Nullable
    @SuppressWarnings("deprecation")
    private static RectF shownIn(View host, Drawable drawable, Canvas canvas) {
        Rect bounds = drawable.getBounds();
        if (bounds.width() <= 0 || bounds.height() <= 0) return null;
        RectF inside = new RectF(0, 0, host.getWidth(), host.getHeight());
        if (canvas.isHardwareAccelerated()) {
            Matrix matrix = canvas.getMatrix();
            RectF mapped = new RectF(bounds);
            matrix.mapRect(mapped);
            if (mapped.width() > 0 && mapped.height() > 0 && inside.contains(mapped.centerX(), mapped.centerY())) return mapped;
        }
        RectF plain = new RectF(bounds);
        if (inside.contains(plain.centerX(), plain.centerY())) return plain;
        plain.offsetTo(inside.centerX() - plain.width() / 2f, inside.centerY() - plain.height() / 2f);
        return plain;
    }

    /**
     * The Like button the heart at ([x], [y]) in the window flies to, with the view holding both, or null.
     * Each parent up from the heart's view is searched for the buttons' ids first, then for the newer feed
     * look's row of buttons; the first parent holding either decides.
     */
    @Nullable
    private static Target likeButton(View host, float x, float y) {
        Resources resources = host.getResources();
        String owner = Utils.resourcePackage(host.getContext());
        Ids known = new Ids(
                ids.resolve(resources, owner, FEED_LIKE_BUTTON, false),
                ids.resolve(resources, owner, REELS_LIKE_BUTTON, false),
                ids.resolve(resources, owner, REELS_COMPONENT_LIKE_BUTTON, false),
                ids.resolve(resources, owner, REELS_COMPONENT_BUTTONS, false));
        float tallest = ROW_TALLEST_DP * resources.getDisplayMetrics().density;
        ViewParent parent = host.getParent();
        List<View> found = new ArrayList<>();
        List<View> rows = new ArrayList<>();
        for (int level = 0; level < ANCESTORS && parent instanceof ViewGroup; level++, parent = parent.getParent()) {
            ViewGroup group = (ViewGroup) parent;
            found.clear();
            rows.clear();
            collect(group, known, false, found, rows);
            View best = nearest(found, false, known.feed, x, y);
            if (best != null) return new Target(group, best, false);
            List<View> fitting = new ArrayList<>();
            for (View each : rows) {
                if (each.getWidth() * 2 >= group.getWidth() && each.getHeight() <= tallest) fitting.add(each);
            }
            View row = nearest(fitting, true, 0, x, y);
            if (row != null) return new Target(group, row, true);
        }
        return null;
    }

    /**
     * Of [candidates], the one whose landing spot is nearest the heart at ([x], [y]) in the window, among
     * those inside the window, so not on a page laid out beside the one showing; a feed button ([feed]) or
     * a row of buttons only below the heart, since the one above is the post before's. Null when none is left.
     */
    @Nullable
    private static View nearest(List<View> candidates, boolean rows, int feed, float x, float y) {
        View best = null;
        float nearest = Float.MAX_VALUE;
        int[] at = new int[2];
        PointF spot = new PointF();
        for (View button : candidates) {
            button.getLocationInWindow(at);
            View window = button.getRootView();
            if (at[0] >= window.getWidth() || at[1] >= window.getHeight()
                    || at[0] + button.getWidth() <= 0 || at[1] + button.getHeight() <= 0) continue;
            landingOn(button, rows, spot);
            float bx = at[0] + spot.x;
            float by = at[1] + spot.y;
            // A feed post's Like button sits under its photo; the one above is the post before's.
            if ((rows || (feed != 0 && button.getId() == feed)) && by <= y) continue;
            float distance = (bx - x) * (bx - x) + (by - y) * (by - y);
            if (distance < nearest) {
                nearest = distance;
                best = button;
            }
        }
        return best;
    }

    /**
     * Adds each shown view under [group] with one of the Like buttons' ids to [found], the reels component
     * one only inside the column of reel buttons ([inReelButtons] once there), and each view Compose draws
     * in to [rows].
     */
    private static void collect(ViewGroup group, Ids known, boolean inReelButtons, List<View> found, List<View> rows) {
        for (int index = 0; index < group.getChildCount(); index++) {
            View child = group.getChildAt(index);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;
            int id = child.getId();
            boolean likeButton = id != View.NO_ID && ((known.feed != 0 && id == known.feed)
                    || (known.reels != 0 && id == known.reels)
                    || (inReelButtons && known.reelsComponent != 0 && id == known.reelsComponent));
            boolean shown = child.isShown() && child.getWidth() > 0 && child.getHeight() > 0;
            if (likeButton && shown) found.add(child);
            if (shown && COMPOSE_VIEW.equals(child.getClass().getSimpleName())) rows.add(child);
            if (child instanceof ViewGroup) {
                boolean column = inReelButtons || (known.reelButtons != 0 && id == known.reelButtons);
                collect((ViewGroup) child, known, column, found, rows);
            }
        }
    }

    /**
     * Where on [button] the heart lands, in its own space: [out] gets the middle and the answer is the size
     * it lands at. A Like button's square top, or in a newer feed look's [row] of buttons the Like icon at
     * the row's start (its end in a right-to-left language), the middle of the row when it's that short.
     */
    static float landingOn(View button, boolean row, PointF out) {
        if (row) {
            float density = button.getResources().getDisplayMetrics().density;
            float in = ROW_LIKE_START_DP * density;
            float x = button.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? button.getWidth() - in : in;
            out.set(x, Math.max(button.getHeight() / 2f, button.getHeight() - ROW_LIKE_BOTTOM_DP * density));
            return ROW_LIKE_DP * density;
        }
        float side = Math.min(button.getWidth(), button.getHeight());
        out.set(button.getWidth() / 2f, side / 2f);
        return side;
    }

    /** The Like buttons' ids in this build, 0 for one it doesn't declare. */
    private static final class Ids {
        final int feed;
        final int reels;
        final int reelsComponent;
        final int reelButtons;

        Ids(int feed, int reels, int reelsComponent, int reelButtons) {
            this.feed = feed;
            this.reels = reels;
            this.reelsComponent = reelsComponent;
            this.reelButtons = reelButtons;
        }
    }

    /** The heart as it looks now, drawn once into a picture [ROOM] times its size with it in the middle, or null. */
    @Nullable
    private static Bitmap picture(Drawable drawable, RectF shown) {
        int width = Math.round(shown.width() * ROOM);
        int height = Math.round(shown.height() * ROOM);
        if (width <= 0 || height <= 0 || width > LARGEST || height > LARGEST) return null;
        Bitmap picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas paper = new Canvas(picture);
        Rect bounds = drawable.getBounds();
        paper.translate(width / 2f, height / 2f);
        paper.scale(shown.width() / bounds.width(), shown.height() / bounds.height());
        paper.translate(-bounds.exactCenterX(), -bounds.exactCenterY());
        // Through the patched draw, so Grow the heart and a heart picture show in it too.
        capturing = true;
        try {
            drawable.draw(paper);
        } finally {
            capturing = false;
        }
        return picture;
    }

    /** A view holding the heart's view and the Like button it flies to, or the newer feed look's [row] holding Like. */
    private static final class Target {
        final ViewGroup container;
        final View button;
        final boolean row;

        Target(ViewGroup container, View button, boolean row) {
            this.container = container;
            this.button = button;
            this.row = row;
        }
    }

    /** The picture of the heart on its way, drawn in the overlay of the view holding the heart and the button. */
    static final class Flight extends Drawable {
        private final ViewGroup container;
        private final WeakReference<View> host;
        private final WeakReference<View> button;
        /** Whether the button is the newer feed look's row of buttons, with Like at its start. */
        private final boolean row;
        /** Where the heart showed in its view. */
        private final RectF start;
        private final Bitmap picture;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final int[] at = new int[2];
        private final int[] origin = new int[2];
        private final PointF spot = new PointF();
        /** Where the button's middle was last seen, in the container, and the size the heart lands at. */
        private final PointF landing = new PointF(Float.NaN, Float.NaN);
        private float landedScale = 0.2f;
        private long startedAt;
        private boolean attached;
        private boolean finished;

        Flight(ViewGroup container, View host, View button, boolean row, RectF start, Bitmap picture) {
            this.container = container;
            this.host = new WeakReference<>(host);
            this.button = new WeakReference<>(button);
            this.row = row;
            this.start = new RectF(start);
            this.picture = picture;
        }

        /** Posted by {@link #launch}: puts the flight on the overlay, unless another heart took its place. */
        void attach() {
            try {
                if (flight != this || state != LAUNCHING || !container.isAttachedToWindow()) {
                    if (flight == this) state = IDLE;
                    return;
                }
                setBounds(0, 0, Math.max(1, container.getWidth()), Math.max(1, container.getHeight()));
                container.getOverlay().add(this);
                attached = true;
                startedAt = clock.getAsLong();
                state = FLYING;
                HookStatus.counted(FamilyNames.LIKE_ANIMATION, COUNT_FLOWN);
                Logger.printDebug(() -> "Fly the heart: flying to the Like button" + (row ? " in the row" : ""));
                invalidateSelf();
                // The heart's own view draws it once more, clipped away, so only the flight shows.
                View from = host.get();
                if (from != null) from.invalidate();
            } catch (Throwable failure) {
                state = IDLE;
                HookStatus.threw(FamilyNames.LIKE_ANIMATION, DRAW, failure);
            }
        }

        /** How far along the flight is at [now], from 0 to 1. */
        float progress(long now) {
            return Math.max(0f, Math.min(1f, (now - startedAt) / (float) FLY_MS));
        }

        /** The heart's middle in the container at [now]: from where it popped to the button, faster in the middle. */
        PointF where(long now) {
            float eased = ease(progress(now));
            View from = host.get();
            container.getLocationInWindow(origin);
            float sx = start.centerX();
            float sy = start.centerY();
            if (from != null) {
                from.getLocationInWindow(at);
                sx += at[0] - origin[0];
                sy += at[1] - origin[1];
            }
            View to = button.get();
            if (to != null && to.isShown()) {
                to.getLocationInWindow(at);
                float side = landingOn(to, row, spot);
                landing.set(at[0] - origin[0] + spot.x, at[1] - origin[1] + spot.y);
                float size = Math.max(start.width(), start.height());
                if (size > 0) landedScale = Math.max(0.05f, Math.min(1f, side * LANDED / size));
            }
            float ex = Float.isNaN(landing.x) ? sx : landing.x;
            float ey = Float.isNaN(landing.y) ? sy : landing.y;
            return new PointF(sx + (ex - sx) * eased, sy + (ey - sy) * eased);
        }

        private static float ease(float t) {
            return t * t * (3f - 2f * t);
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            try {
                long now = clock.getAsLong();
                float done = progress(now);
                PointF middle = where(now);
                float scale = 1f + (landedScale - 1f) * ease(done);
                paint.setAlpha(done < FADE_FROM ? 255 : Math.round(255 * (1f - (done - FADE_FROM) / (1f - FADE_FROM))));
                canvas.save();
                canvas.translate(middle.x, middle.y);
                // The picture holds the heart at the size it showed, so it's drawn at its own size times the flight's.
                canvas.scale(scale, scale);
                canvas.drawBitmap(picture, -picture.getWidth() / 2f, -picture.getHeight() / 2f, paint);
                canvas.restore();
                if (done < 1f) invalidateSelf();
                else finish();
            } catch (Throwable failure) {
                finish();
                HookStatus.threw(FamilyNames.LIKE_ANIMATION, DRAW, failure);
            }
        }

        /** Takes the flight off the overlay after this frame. The heart's own draws stay hidden until {@link #HIDE_MS}. */
        private void finish() {
            if (finished) return;
            finished = true;
            container.post(() -> {
                try {
                    if (attached) container.getOverlay().remove(this);
                    attached = false;
                    if (flight == this) flight = null;
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.LIKE_ANIMATION, DRAW, failure);
                }
            });
        }

        boolean attachedForTests() {
            return attached;
        }

        ViewGroup containerForTests() {
            return container;
        }

        @Override
        public void setAlpha(int alpha) {
            // The flight fades on its own.
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    @Nullable
    static Flight flightForTests() {
        return flight;
    }

    static void likeButtonsForTests(Context context, int feed, int reels) {
        likeButtonsForTests(context, feed, reels, 0, 0);
    }

    static void likeButtonsForTests(Context context, int feed, int reels, int reelsComponent, int reelButtons) {
        String owner = Utils.resourcePackage(context);
        ids.putForTests(owner, FEED_LIKE_BUTTON, feed);
        ids.putForTests(owner, REELS_LIKE_BUTTON, reels);
        ids.putForTests(owner, REELS_COMPONENT_LIKE_BUTTON, reelsComponent);
        ids.putForTests(owner, REELS_COMPONENT_BUTTONS, reelButtons);
    }

    static void clockForTests(@Nullable LongSupplier replacement) {
        clock = replacement == null ? SystemClock::uptimeMillis : replacement;
    }

    static void resetForTests() {
        clock = SystemClock::uptimeMillis;
        heart = new WeakReference<>(null);
        playedAt = 0L;
        state = IDLE;
        capturing = false;
        nudged = false;
        hidden = null;
        flight = null;
        ids.clear();
    }
}
