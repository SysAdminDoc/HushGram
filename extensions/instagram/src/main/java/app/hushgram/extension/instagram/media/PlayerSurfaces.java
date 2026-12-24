/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceView;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Where the video a SurfaceView shows really is, for the copies the glass and the Lens buttons make of it
 * (#462, #583, #801).
 *
 * <p>Instagram's Groot player can play a SurfaceView's video into a Surface it makes from a SurfaceControl
 * of its own, set under the SurfaceView's. The SurfaceView's own surface then never gets a frame, so a
 * PixelCopy of the SurfaceView fails: the glass kept a frame from long ago or none, and Lens got a black
 * reel. The patch hands each such Surface here, with its SurfaceView, the moment the player makes it,
 * and {@link #copy} reads that one first.
 *
 * <p>The player sizes its buffer to cover the SurfaceView and centers it there, so the view shows the
 * middle of the frame. From Android 14 a copy learns the frame's size and takes just that middle; before
 * that a copy has no way to learn it and stretches the whole frame over the view.
 */
public final class PlayerSurfaces {
    /** How long a frame size learned from a whole copy is trusted before the next copy learns it again. */
    static final long SIZE_FOR_MS = 1000;

    private static final Map<SurfaceView, WeakReference<Surface>> DRAWN = new WeakHashMap<>();
    private static final Map<Surface, Size> SIZES = new WeakHashMap<>();
    private static final Paint FILTER = new Paint(Paint.FILTER_BITMAP_FLAG);

    private static final class Size {
        final int width;
        final int height;
        final long learnedAt;

        Size(int width, int height, long learnedAt) {
            this.width = width;
            this.height = height;
            this.learnedAt = learnedAt;
        }
    }

    private PlayerSurfaces() {
    }

    /**
     * Injected right after Instagram's Groot listener sets the Surface its player draws [view]'s video
     * into. Never throws.
     */
    public static void drawsInto(@Nullable SurfaceView view, @Nullable Surface surface) {
        try {
            if (view == null) return;
            synchronized (DRAWN) {
                if (surface == null) DRAWN.remove(view);
                else DRAWN.put(view, new WeakReference<>(surface));
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "player surface", failure);
        }
    }

    /** The Surface the player draws [view]'s video into, while it's valid, or null. */
    @Nullable
    static Surface player(SurfaceView view) {
        WeakReference<Surface> held;
        synchronized (DRAWN) {
            held = DRAWN.get(view);
        }
        Surface surface = held == null ? null : held.get();
        return surface != null && surface.isValid() ? surface : null;
    }

    /** Whether [view] has a valid surface to copy its video from, the player's or its own. */
    public static boolean hasFrame(SurfaceView view) {
        return player(view) != null || own(view) != null;
    }

    @Nullable
    private static Surface own(SurfaceView view) {
        Surface surface = view.getHolder().getSurface();
        return surface != null && surface.isValid() ? surface : null;
    }

    /**
     * Copies what [view] shows into [into], which has [view]'s shape, and tells [done] through [main]
     * whether it worked. PixelCopy may throw for a surface that went away since the check.
     */
    public static void copy(SurfaceView view, Bitmap into, Handler main, Consumer<Boolean> done) {
        Surface player = player(view);
        if (player != null && Build.VERSION.SDK_INT >= 34) {
            copyShown(player, view.getWidth(), view.getHeight(), into, main, done);
            return;
        }
        Surface source = player != null ? player : own(view);
        if (source == null) {
            done.accept(false);
            return;
        }
        PixelCopy.request(source, into, result -> done.accept(result == PixelCopy.SUCCESS), main);
    }

    @RequiresApi(34)
    private static void copyShown(Surface player, int width, int height, Bitmap into, Handler main, Consumer<Boolean> done) {
        Size size;
        synchronized (SIZES) {
            size = SIZES.get(player);
        }
        long now = SystemClock.uptimeMillis();
        if (size != null && now - size.learnedAt < SIZE_FOR_MS) {
            PixelCopy.request(PixelCopy.Request.Builder.ofSurface(player)
                            .setSourceRect(shownPart(size.width, size.height, width, height))
                            .setDestinationBitmap(into).build(),
                    main::post, result -> done.accept(result.getStatus() == PixelCopy.SUCCESS));
            return;
        }
        PixelCopy.request(PixelCopy.Request.Builder.ofSurface(player).build(), main::post, result -> {
            Bitmap frame = result.getStatus() == PixelCopy.SUCCESS ? result.getBitmap() : null;
            if (frame == null) {
                done.accept(false);
                return;
            }
            boolean drawn = false;
            try {
                int[] picture = unpadded(frame);
                synchronized (SIZES) {
                    SIZES.put(player, new Size(picture[0], picture[1], SystemClock.uptimeMillis()));
                }
                drawShown(frame, picture[0], picture[1], width, height, into);
                drawn = true;
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "player surface", failure);
            } finally {
                frame.recycle();
            }
            done.accept(drawn);
        });
    }

    /** Draws the part of [frame] a [width] by [height] view shows over the whole of [into]. */
    static void drawShown(Bitmap frame, int width, int height, Bitmap into) {
        drawShown(frame, frame.getWidth(), frame.getHeight(), width, height, into);
    }

    /** {@link #drawShown(Bitmap, int, int, Bitmap)} for a frame whose picture is its top left [pictureWidth] by [pictureHeight]. */
    static void drawShown(Bitmap frame, int pictureWidth, int pictureHeight, int width, int height, Bitmap into) {
        Rect shown = shownPart(pictureWidth, pictureHeight, width, height);
        new Canvas(into).drawBitmap(frame, shown, new Rect(0, 0, into.getWidth(), into.getHeight()), FILTER);
    }

    /** The most columns or rows of a decoder's padding {@link #unpadded} looks for at a frame's right and bottom. */
    static final int MOST_PADDING = 64;

    /** The rows or columns {@link #unpadded} reads across a frame to tell padding from the picture. */
    static final int PADDING_PROBES = 9;

    /**
     * The width and height of [frame]'s picture without the decoder's padding at its right and bottom edges (#1148).
     * A decoder lays a video out in a buffer rounded up to its own block size and marks the picture inside it,
     * and on some phones a copy of the player's surface came back with that unwritten padding on: all zero, which
     * as YUV reads as a deep green. The glow and the blurs took it in at the reel's right edge, so the corners there
     * shone green whenever the reel was dark. A column or row counts as padding when every pixel read across it is
     * that green, and at most {@link #MOST_PADDING} of each are taken off.
     */
    static int[] unpadded(Bitmap frame) {
        int width = frame.getWidth();
        int height = frame.getHeight();
        int right = width;
        while (right > 1 && width - right < MOST_PADDING && paddingColumn(frame, right - 1, height)) right--;
        int bottom = height;
        while (bottom > 1 && height - bottom < MOST_PADDING && paddingRow(frame, bottom - 1, right)) bottom--;
        return new int[]{right, bottom};
    }

    private static boolean paddingColumn(Bitmap frame, int x, int height) {
        for (int i = 0; i < PADDING_PROBES; i++) {
            if (!zeroYuv(frame.getPixel(x, (int) ((long) (height - 1) * i / (PADDING_PROBES - 1))))) return false;
        }
        return true;
    }

    private static boolean paddingRow(Bitmap frame, int y, int width) {
        for (int i = 0; i < PADDING_PROBES; i++) {
            if (!zeroYuv(frame.getPixel((int) ((long) (width - 1) * i / (PADDING_PROBES - 1)), y))) return false;
        }
        return true;
    }

    /** Whether [color] is what an all-zero YUV pixel turns into, about 0, 135, 0, by either range's conversion. */
    static boolean zeroYuv(int color) {
        int red = (color >> 16) & 0xFF;
        int green = (color >> 8) & 0xFF;
        int blue = color & 0xFF;
        return red <= 16 && blue <= 16 && green >= 120 && green <= 150;
    }

    /**
     * The part of a [frameWidth] by [frameHeight] frame a [width] by [height] view shows, the frame
     * scaled to cover the view and centered on it, as Instagram's player places it. The whole frame
     * when the view has no size yet.
     */
    static Rect shownPart(int frameWidth, int frameHeight, int width, int height) {
        if (width <= 0 || height <= 0 || frameWidth <= 0 || frameHeight <= 0) return new Rect(0, 0, Math.max(frameWidth, 0), Math.max(frameHeight, 0));
        double scale = Math.max((double) width / frameWidth, (double) height / frameHeight);
        int shownWidth = (int) Math.min(frameWidth, Math.max(1, Math.round(width / scale)));
        int shownHeight = (int) Math.min(frameHeight, Math.max(1, Math.round(height / scale)));
        int left = (frameWidth - shownWidth) / 2;
        int top = (frameHeight - shownHeight) / 2;
        return new Rect(left, top, left + shownWidth, top + shownHeight);
    }

    static void resetForTests() {
        synchronized (DRAWN) {
            DRAWN.clear();
        }
        synchronized (SIZES) {
            SIZES.clear();
        }
    }
}
