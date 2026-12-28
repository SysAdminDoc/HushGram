/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.content.Context;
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
 * below the heart, or {@link #REELS_LIKE_BUTTON} beside a reel, the nearest one. Where none shows (a feed
 * post whose buttons Instagram draws in its newer look, a heart somewhere else), the heart plays as it was.
 * Only what's on screen is drawn: nothing is liked, sent or stored. With the switch off or HushGram paused
 * the heart is drawn as it was.
 */
public final class LikeHeartFlight {
    /** The Like button under a feed post. */
    static final String FEED_LIKE_BUTTON = FeedSaveRow.LIKE_BUTTON;
    /** The Like button beside a reel. */
    static final String REELS_LIKE_BUTTON = "clips_ufi_like_button";

    /** How long after it starts playing the heart has popped and starts to fly. */
    static final long POP_MS = 450L;
    /** How long the flight takes. */
    static final long FLY_MS = 380L;
    /** How long after it starts playing the heart's own draws stay hidden, past the end of its animation. */
    static final long HIDE_MS = 2_500L;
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
        if (host == null || !host.isAttachedToWindow() || host.getWidth() <= 0 || host.getHeight() <= 0) return;
        RectF shown = shownIn(host, drawable, canvas);
        if (shown == null) return;
        int[] at = new int[2];
        host.getLocationInWindow(at);
        Target target = likeButton(host, at[0] + shown.centerX(), at[1] + shown.centerY());
        if (target == null) return;
        Bitmap picture = picture(drawable, shown);
        if (picture == null) return;
        Flight next = new Flight(target.container, host, target.button, shown, picture);
        flight = next;
        state = LAUNCHING;
        target.container.post(next::attach);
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

    /** The Like button the heart at ([x], [y]) in the window flies to, with the view holding both, or null. */
    @Nullable
    private static Target likeButton(View host, float x, float y) {
        Context context = host.getContext();
        String owner = Utils.resourcePackage(context);
        int feed = ids.resolve(host.getResources(), owner, FEED_LIKE_BUTTON, false);
        int reels = ids.resolve(host.getResources(), owner, REELS_LIKE_BUTTON, false);
        if (feed == 0 && reels == 0) return null;
        ViewParent parent = host.getParent();
        List<View> found = new ArrayList<>();
        int[] at = new int[2];
        for (int level = 0; level < ANCESTORS && parent instanceof ViewGroup; level++, parent = parent.getParent()) {
            found.clear();
            collect((ViewGroup) parent, feed, reels, found);
            View best = null;
            float nearest = Float.MAX_VALUE;
            for (View button : found) {
                button.getLocationInWindow(at);
                float bx = at[0] + button.getWidth() / 2f;
                float by = at[1] + Math.min(button.getWidth(), button.getHeight()) / 2f;
                // A feed post's Like button sits under its photo; the one above is the post before's.
                if (button.getId() == feed && by <= y) continue;
                float distance = (bx - x) * (bx - x) + (by - y) * (by - y);
                if (distance < nearest) {
                    nearest = distance;
                    best = button;
                }
            }
            if (best != null) return new Target((ViewGroup) parent, best);
        }
        return null;
    }

    /** Adds each shown view under [group] with the id [feed] or [reels] to [found]. */
    private static void collect(ViewGroup group, int feed, int reels, List<View> found) {
        for (int index = 0; index < group.getChildCount(); index++) {
            View child = group.getChildAt(index);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;
            int id = child.getId();
            boolean likeButton = (feed != 0 && id == feed) || (reels != 0 && id == reels);
            if (id != View.NO_ID && likeButton && child.isShown() && child.getWidth() > 0 && child.getHeight() > 0) {
                found.add(child);
            }
            if (child instanceof ViewGroup) collect((ViewGroup) child, feed, reels, found);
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

    /** A view holding the heart's view and the Like button it flies to. */
    private static final class Target {
        final ViewGroup container;
        final View button;

        Target(ViewGroup container, View button) {
            this.container = container;
            this.button = button;
        }
    }

    /** The picture of the heart on its way, drawn in the overlay of the view holding the heart and the button. */
    static final class Flight extends Drawable {
        private final ViewGroup container;
        private final WeakReference<View> host;
        private final WeakReference<View> button;
        /** Where the heart showed in its view. */
        private final RectF start;
        private final Bitmap picture;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final int[] at = new int[2];
        private final int[] origin = new int[2];
        /** Where the button's middle was last seen, in the container, and the size the heart lands at. */
        private final PointF landing = new PointF(Float.NaN, Float.NaN);
        private float landedScale = 0.2f;
        private long startedAt;
        private boolean attached;
        private boolean finished;

        Flight(ViewGroup container, View host, View button, RectF start, Bitmap picture) {
            this.container = container;
            this.host = new WeakReference<>(host);
            this.button = new WeakReference<>(button);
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
                invalidateSelf();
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
                float side = Math.min(to.getWidth(), to.getHeight());
                landing.set(at[0] - origin[0] + to.getWidth() / 2f, at[1] - origin[1] + side / 2f);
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
        String owner = Utils.resourcePackage(context);
        ids.putForTests(owner, FEED_LIKE_BUTTON, feed);
        ids.putForTests(owner, REELS_LIKE_BUTTON, reels);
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
        hidden = null;
        flight = null;
        ids.clear();
    }
}
