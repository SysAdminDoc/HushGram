/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;

/**
 * Instagram's paused icon, its play glyph on a round dark backing in the middle of a video, for the pauses HushGram
 * makes where Instagram draws none (#926): a tap on a feed video, and a tap on a reel above its comments. The Reels
 * tab draws this icon with Litho when a tap pauses a reel, out of reach of either pause; this draws it from the same
 * glyph and backing color at the same sizes, in the overlay of a view the video sits in, so it moves with the video.
 *
 * <p>One icon shows at a time. Before each frame its host draws, it asks its {@link Spot} where it goes and whether
 * the video plays, and goes the first time the video plays again or isn't there any more, so a play Instagram starts
 * on its own takes it away as surely as a tap does. It also goes when its host leaves the window, and on
 * {@link #hide}. Everything here runs on the main thread, as the taps that call it do.
 */
public final class PausedIcon {
    /** What an icon asks before each frame its host draws. */
    public interface Spot {
        /** The box in the host's own coordinates the icon goes in the middle of, or null once the video isn't there. */
        @Nullable
        Rect where();

        /** Whether the video plays. */
        boolean playing();
    }

    /** The backing's diameter, the Reels tab's. */
    static final int BACKING_DP = 64;

    /** The glyph's side inside it. */
    static final int GLYPH_DP = 24;

    /** Instagram's play glyph, the one its Reels tab shows paused. */
    static final String GLYPH = "instagram_play_filled_24";

    /** Instagram's half black the Reels tab's backing is filled with, and its value where that's missing. */
    static final String BACKING_COLOR = "bds_black_50_transparent";
    static final int BACKING_FALLBACK = 0x80000000;

    /**
     * How long a video may still say it plays after a pause before that counts as playing again: a player that pauses
     * a moment after it's asked would otherwise take the icon away as it came.
     */
    static final long SETTLE_MS = 1000;

    @Nullable
    private static Shown shown;

    private PausedIcon() { }

    /** Shows the icon over [host] where [spot] says, in place of any icon showing. Never throws. */
    public static void show(@Nullable View host, @Nullable Spot spot) {
        try {
            hide();
            if (!(host instanceof ViewGroup) || spot == null || !host.isAttachedToWindow()) return;
            Context context = host.getContext();
            Drawable icon = new Icon(context);
            Shown now = new Shown((ViewGroup) host, spot, icon);
            if (!now.place()) return;
            shown = now;
            now.attach();
            Logger.printDebug(() -> "Paused icon: shown over " + host.getClass().getSimpleName());
        } catch (Throwable failure) {
            Logger.printException(() -> "Paused icon: couldn't show it", failure);
        }
    }

    /** Takes the icon away, when one shows. Never throws. */
    public static void hide() {
        Shown was = shown;
        shown = null;
        if (was == null) return;
        try {
            was.detach();
        } catch (Throwable failure) {
            Logger.printException(() -> "Paused icon: couldn't take it away", failure);
        }
    }

    /** The icon showing, for tests. */
    @Nullable
    static Drawable showing() {
        Shown now = shown;
        return now == null ? null : now.icon;
    }

    /** An icon over its host, until its spot or its host says otherwise. */
    private static final class Shown implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        final ViewGroup host;
        final Spot spot;
        final Drawable icon;
        final long since = SystemClock.uptimeMillis();
        @Nullable ViewTreeObserver observer;
        boolean seenPaused;

        Shown(ViewGroup host, Spot spot, Drawable icon) {
            this.host = host;
            this.spot = spot;
            this.icon = icon;
        }

        void attach() {
            host.getOverlay().add(icon);
            observer = host.getViewTreeObserver();
            observer.addOnPreDrawListener(this);
            host.addOnAttachStateChangeListener(this);
            host.invalidate();
        }

        void detach() {
            host.getOverlay().remove(icon);
            ViewTreeObserver registered = observer;
            if (registered != null && registered.isAlive()) registered.removeOnPreDrawListener(this);
            else host.getViewTreeObserver().removeOnPreDrawListener(this);
            host.removeOnAttachStateChangeListener(this);
            host.invalidate();
        }

        /** Puts the icon in the middle of the spot's box. False when the video isn't there or plays again. */
        boolean place() {
            Rect box = spot.where();
            if (box == null || box.isEmpty()) return false;
            if (spot.playing()) {
                if (seenPaused || SystemClock.uptimeMillis() - since > SETTLE_MS) return false;
            } else {
                seenPaused = true;
            }
            int side = Math.min(Math.round(BACKING_DP * host.getResources().getDisplayMetrics().density),
                Math.min(box.width(), box.height()));
            int left = box.centerX() - side / 2;
            int top = box.centerY() - side / 2;
            Rect bounds = icon.getBounds();
            if (bounds.left != left || bounds.top != top || bounds.width() != side) {
                icon.setBounds(left, top, left + side, top + side);
                if (observer != null) host.invalidate();
            }
            return true;
        }

        @Override
        public boolean onPreDraw() {
            try {
                if (shown == this && !place()) {
                    hide();
                    Logger.printDebug(() -> "Paused icon: the video played again or went");
                }
            } catch (Throwable failure) {
                hide();
                Logger.printException(() -> "Paused icon: couldn't place it", failure);
            }
            return true;
        }

        @Override
        public void onViewAttachedToWindow(@NonNull View view) { }

        @Override
        public void onViewDetachedFromWindow(@NonNull View view) {
            if (shown == this) hide();
        }
    }

    /** Instagram's play glyph in white, on a round backing of its half black filling the bounds. */
    static final class Icon extends Drawable {
        private final Paint backing = new Paint(Paint.ANTI_ALIAS_FLAG);
        @Nullable private final Drawable glyph;
        private final int glyphSide;

        Icon(Context context) {
            Resources resources = context.getResources();
            String pkg = Utils.resourcePackage(context);
            int color = resources.getIdentifier(BACKING_COLOR, "color", pkg);
            backing.setColor(color == 0 ? BACKING_FALLBACK : context.getColor(color));
            int id = resources.getIdentifier(GLYPH, "drawable", pkg);
            Drawable found = id == 0 ? null : context.getDrawable(id);
            glyph = found == null ? null : found.mutate();
            if (glyph != null) glyph.setColorFilter(new PorterDuffColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN));
            glyphSide = Math.round(GLYPH_DP * resources.getDisplayMetrics().density);
        }

        /** Whether Instagram's glyph was found, for tests. */
        boolean hasGlyph() {
            return glyph != null;
        }

        @Override
        protected void onBoundsChange(@NonNull Rect bounds) {
            if (glyph == null) return;
            int side = Math.min(glyphSide, Math.min(bounds.width(), bounds.height()));
            int left = bounds.centerX() - side / 2;
            int top = bounds.centerY() - side / 2;
            glyph.setBounds(left, top, left + side, top + side);
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect bounds = getBounds();
            canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), Math.min(bounds.width(), bounds.height()) / 2f, backing);
            if (glyph != null) glyph.draw(canvas);
        }

        @Override
        public void setAlpha(int alpha) {
            backing.setAlpha(alpha);
            if (glyph != null) glyph.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter filter) {
            backing.setColorFilter(filter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
