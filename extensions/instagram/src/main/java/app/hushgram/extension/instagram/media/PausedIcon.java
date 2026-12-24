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
 *
 * <p>{@link #showButton} shows Instagram's pause glyph on the same backing over a video that plays (#706), the button a
 * tap on it pauses the video with. It goes after the time it's given, the first time the video isn't playing or isn't
 * there any more, and the same other ways the paused icon goes. The Reels tab's taps, which reach the reel through the
 * button since it's no view, ask {@link #buttonHas} whether a finger landed on it.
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

    /** How far past the pause button's backing a finger may land and still be on the button. */
    static final int BUTTON_SLOP_DP = 8;

    /** Instagram's play glyph, the one its Reels tab shows paused. */
    static final String GLYPH = "instagram_play_filled_24";

    /** Instagram's pause glyph, which {@link #showButton} draws over a video that plays. */
    static final String PAUSE_GLYPH = "instagram_pause_filled_24";

    /** Instagram's sound on and sound off glyphs for the speaker above the pause button (#706), newest name first. */
    static final String[] SOUND_ON_GLYPHS = {"basel_icons_svg_sound_on", "instagram_volume_filled_24"};
    static final String[] SOUND_OFF_GLYPHS = {"basel_icons_svg_sound_off", "instagram_volume_off_filled_24"};

    /** The room between the speaker's backing and the pause button's, in dp. */
    static final int SPEAKER_GAP_DP = 16;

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
        show(host, spot, 0);
    }

    /**
     * Shows the pause button over [host] where [spot] says, in place of any icon showing, for [lasts] milliseconds
     * while the video plays (#706). Never throws.
     */
    public static void showButton(@Nullable View host, @Nullable Spot spot, long lasts) {
        if (lasts > 0) show(host, spot, lasts);
    }

    /**
     * Shows the pause button as {@link #showButton(View, Spot, long)} does, with a speaker button above it reading
     * [soundOn], the way a paused reel shows Instagram's own sound button (#706). Never throws.
     */
    public static void showButton(@Nullable View host, @Nullable Spot spot, long lasts, boolean soundOn) {
        if (lasts <= 0) return;
        show(host, spot, lasts);
        Shown now = shown;
        try {
            if (now != null && now.lasts > 0) now.addSpeaker(soundOn);
        } catch (Throwable failure) {
            Logger.printException(() -> "Pause button: couldn't add the speaker", failure);
        }
    }

    /**
     * Whether a speaker shows with the pause button and the screen point [x], [y] is on it, with the pause button's
     * slop (#706). Never throws.
     */
    public static boolean speakerHas(float x, float y) {
        Shown now = shown;
        return now != null && now.lasts > 0 && now.speaker != null && has(now, now.speaker, x, y);
    }

    /** Turns the speaker showing with the pause button to read [soundOn], when one shows. Never throws. */
    public static void speakerReads(boolean soundOn) {
        Shown now = shown;
        try {
            if (now != null && now.speaker != null) now.addSpeaker(soundOn);
        } catch (Throwable failure) {
            Logger.printException(() -> "Pause button: couldn't turn the speaker", failure);
        }
    }

    /** Whether the screen point [x], [y] is on [icon] over [now]'s host, or no more than the slop past its edge. */
    private static boolean has(Shown now, Drawable icon, float x, float y) {
        try {
            Rect bounds = icon.getBounds();
            if (bounds.isEmpty()) return false;
            int[] at = new int[2];
            now.host.getLocationOnScreen(at);
            float dx = x - (at[0] + bounds.exactCenterX());
            float dy = y - (at[1] + bounds.exactCenterY());
            float reach = bounds.width() / 2f + BUTTON_SLOP_DP * now.host.getResources().getDisplayMetrics().density;
            return dx * dx + dy * dy <= reach * reach;
        } catch (Throwable failure) {
            return false;
        }
    }

    /** The first of [names] Instagram has as a drawable, or the first of them. */
    static String glyphOf(Context context, String[] names) {
        Resources resources = context.getResources();
        String pkg = Utils.resourcePackage(context);
        for (String name : names) {
            if (resources.getIdentifier(name, "drawable", pkg) != 0) return name;
        }
        return names[0];
    }

    /** The speaker showing with the pause button, for tests. */
    @Nullable
    static Drawable speakerShowing() {
        Shown now = shown;
        return now == null ? null : now.speaker;
    }

    /** Whether the icon showing is the pause button. */
    public static boolean buttonShowing() {
        Shown now = shown;
        return now != null && now.lasts > 0;
    }

    /** Takes the pause button away, when it's the icon showing. Never throws. */
    public static void hideButton() {
        if (buttonShowing()) hide();
    }

    /**
     * Whether the pause button shows and the screen point [x], [y] is on it: inside its backing, or no more than
     * {@link #BUTTON_SLOP_DP} past its edge, for a tap that tells a press on the button from one beside it (#706).
     * Never throws.
     */
    public static boolean buttonHas(float x, float y) {
        Shown now = shown;
        return now != null && now.lasts > 0 && has(now, now.icon, x, y);
    }

    /** The paused icon with no [lasts], the pause button for that long. */
    private static void show(@Nullable View host, @Nullable Spot spot, long lasts) {
        try {
            hide();
            if (!(host instanceof ViewGroup) || spot == null || !host.isAttachedToWindow()) return;
            Context context = host.getContext();
            Drawable icon = new Icon(context, lasts > 0 ? PAUSE_GLYPH : GLYPH);
            Shown now = new Shown((ViewGroup) host, spot, icon, lasts);
            if (!now.place()) return;
            shown = now;
            now.attach();
            String what = lasts > 0 ? "Pause button" : "Paused icon";
            Logger.printDebug(() -> what + ": shown over " + host.getClass().getSimpleName());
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

    /**
     * An icon over its host, until its spot or its host says otherwise. A pause button ([lasts] above 0) also goes once
     * its time is up, by a callback posted on its host as well, since a still frame draws nothing.
     */
    private static final class Shown implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener,
            Runnable {
        final ViewGroup host;
        final Spot spot;
        final Drawable icon;
        final long lasts;
        final long since = SystemClock.uptimeMillis();
        @Nullable ViewTreeObserver observer;
        boolean seenPaused;
        /** The speaker above the pause button, or null (#706). */
        @Nullable Drawable speaker;

        Shown(ViewGroup host, Spot spot, Drawable icon, long lasts) {
            this.host = host;
            this.spot = spot;
            this.icon = icon;
            this.lasts = lasts;
        }

        void attach() {
            host.getOverlay().add(icon);
            observer = host.getViewTreeObserver();
            observer.addOnPreDrawListener(this);
            host.addOnAttachStateChangeListener(this);
            if (lasts > 0) host.postDelayed(this, lasts);
            host.invalidate();
        }

        /** Puts a speaker reading [soundOn] above the pause button, in place of one showing. */
        void addSpeaker(boolean soundOn) {
            Drawable was = speaker;
            Drawable now = new Icon(host.getContext(), glyphOf(host.getContext(), soundOn ? SOUND_ON_GLYPHS : SOUND_OFF_GLYPHS));
            if (was != null) {
                host.getOverlay().remove(was);
                now.setBounds(was.getBounds());
            }
            speaker = now;
            host.getOverlay().add(now);
            place();
            host.invalidate();
        }

        void detach() {
            host.getOverlay().remove(icon);
            if (speaker != null) host.getOverlay().remove(speaker);
            ViewTreeObserver registered = observer;
            if (registered != null && registered.isAlive()) registered.removeOnPreDrawListener(this);
            else host.getViewTreeObserver().removeOnPreDrawListener(this);
            host.removeOnAttachStateChangeListener(this);
            host.removeCallbacks(this);
            host.invalidate();
        }

        /** The pause button's time is up. */
        @Override
        public void run() {
            if (shown != this) return;
            hide();
            Logger.printDebug(() -> "Pause button: its time is up");
        }

        /**
         * Puts the icon in the middle of the spot's box. False when the video isn't there or plays again, or for the
         * pause button, when its time is up or the video isn't playing.
         */
        boolean place() {
            Rect box = spot.where();
            if (box == null || box.isEmpty()) return false;
            if (lasts > 0) {
                if (SystemClock.uptimeMillis() - since >= lasts || !spot.playing()) return false;
            } else if (spot.playing()) {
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
            Drawable sound = speaker;
            if (sound != null) {
                // Above the pause button, or below it where the box leaves no room above.
                int gap = Math.round(SPEAKER_GAP_DP * host.getResources().getDisplayMetrics().density);
                int above = top - gap - side;
                int at = above >= box.top ? above : top + side + gap;
                Rect was = sound.getBounds();
                if (was.left != left || was.top != at || was.width() != side) {
                    sound.setBounds(left, at, left + side, at + side);
                    if (observer != null) host.invalidate();
                }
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

    /** Instagram's play or pause glyph in white, on a round backing of its half black filling the bounds. */
    static final class Icon extends Drawable {
        private final Paint backing = new Paint(Paint.ANTI_ALIAS_FLAG);
        @Nullable private final Drawable glyph;
        private final int glyphSide;
        /** The glyph's drawable name, for tests. */
        final String glyphName;

        Icon(Context context, String glyphName) {
            this.glyphName = glyphName;
            Resources resources = context.getResources();
            String pkg = Utils.resourcePackage(context);
            int color = resources.getIdentifier(BACKING_COLOR, "color", pkg);
            backing.setColor(color == 0 ? BACKING_FALLBACK : context.getColor(color));
            int id = resources.getIdentifier(glyphName, "drawable", pkg);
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
