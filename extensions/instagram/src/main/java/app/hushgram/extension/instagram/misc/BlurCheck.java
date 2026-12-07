/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.HardwareRenderer;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.annotation.VisibleForTesting;

import java.nio.ByteBuffer;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Whether a blur drawn the way the glass tab bar draws its own shows anything on this phone (#1083). On an S25 Ultra
 * with Android 17 the pill came out see-through and sharp, or as its rim alone over a dark screen: the blurred
 * backdrop drew nothing, and the light tint meant for over a blur let the screen through. So once per process a small
 * solid square is drawn off screen through the same chain of effects the bar's backdrop uses, a color filter and a
 * blur, and read back. When nothing comes back, the bar draws the firmer frosted tint it uses with the blur off, which
 * still reads as glass. A check that can't finish (no reader, a throw) leaves the blur on, as it always was.
 * Main thread.
 */
public final class BlurCheck {
    static final String COUNT_NO_BLUR = "blur drew nothing here, frosted tint instead";
    /** The square drawn, in pixels; the middle one is read back. */
    static final int SIZE = 8;
    /** How long the read back waits for the frame, in milliseconds. */
    static final long WAIT_MS = 100L;

    /** The answer once known: null before the check. */
    @Nullable private static Boolean answer;
    /** For tests: the answer a real check would give, since Robolectric draws nothing on the GPU. */
    @Nullable private static Boolean forTests;

    private BlurCheck() {
    }

    /**
     * Whether the glass may draw its blur: true below Android 12 (there's no blur to check there, and the bar
     * already draws its tint) and whenever the check can't tell. Never throws.
     */
    public static boolean blurDraws() {
        Boolean known = answer;
        if (known != null) return known;
        boolean draws = true;
        try {
            if (forTests != null) draws = forTests;
            // Robolectric has no GPU to draw on, so there's nothing to check under it.
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !"robolectric".equals(Build.FINGERPRINT)) {
                Boolean seen = Probe.drawsSomething();
                draws = seen == null || seen;
            }
        } catch (Throwable failure) {
            Logger.printDebug(() -> "Glass blur check could not finish: " + failure);
        }
        answer = draws;
        if (!draws) {
            HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_NO_BLUR);
            Logger.printInfo(() -> "Glass blur draws nothing on this phone (sdk " + Build.VERSION.SDK_INT
                    + "), the glass uses its frosted tint");
        }
        return draws;
    }

    /** For tests: what the check finds, null for a real one, and forgets the last answer. */
    @VisibleForTesting
    static void setForTests(@Nullable Boolean draws) {
        forTests = draws;
        answer = null;
    }

    /** The off-screen draw, kept apart so nothing older than Android 12 loads it. */
    @RequiresApi(Build.VERSION_CODES.S)
    static final class Probe {
        private Probe() {
        }

        /** Whether the square came back with color in its middle, or null when it couldn't be read. */
        @Nullable
        static Boolean drawsSomething() {
            ImageReader reader = ImageReader.newInstance(SIZE, SIZE, PixelFormat.RGBA_8888, 1,
                    HardwareBuffer.USAGE_GPU_COLOR_OUTPUT | HardwareBuffer.USAGE_CPU_READ_OFTEN);
            HardwareRenderer renderer = new HardwareRenderer();
            try {
                RenderNode square = new RenderNode("hushgram-blur-check");
                square.setPosition(0, 0, SIZE, SIZE);
                ColorMatrix saturate = new ColorMatrix();
                saturate.setSaturation(1.2f);
                square.setRenderEffect(RenderEffect.createChainEffect(
                        RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(saturate)),
                        RenderEffect.createBlurEffect(2f, 2f, Shader.TileMode.CLAMP)));
                RecordingCanvas inside = square.beginRecording(SIZE, SIZE);
                try {
                    inside.drawColor(Color.RED);
                } finally {
                    square.endRecording();
                }
                // Drawn inside another node, as the bar's backdrop is drawn inside the bar's background.
                RenderNode root = new RenderNode("hushgram-blur-check-root");
                root.setPosition(0, 0, SIZE, SIZE);
                RecordingCanvas outside = root.beginRecording(SIZE, SIZE);
                try {
                    outside.drawRenderNode(square);
                } finally {
                    root.endRecording();
                }
                renderer.setContentRoot(root);
                renderer.setSurface(reader.getSurface());
                renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
                Image image = acquire(reader);
                if (image == null) return null;
                try {
                    Image.Plane plane = image.getPlanes()[0];
                    ByteBuffer pixels = plane.getBuffer();
                    int at = (SIZE / 2) * plane.getRowStride() + (SIZE / 2) * plane.getPixelStride();
                    int red = pixels.get(at) & 0xff;
                    int alpha = pixels.get(at + 3) & 0xff;
                    return red > 0x40 && alpha > 0x40;
                } finally {
                    image.close();
                }
            } finally {
                renderer.destroy();
                reader.close();
            }
        }

        /** The frame drawn, waiting up to {@link #WAIT_MS} for it, or null when it didn't come (or the wait was cut short). */
        @Nullable
        private static Image acquire(ImageReader reader) {
            long until = System.currentTimeMillis() + WAIT_MS;
            Image image = reader.acquireLatestImage();
            while (image == null && System.currentTimeMillis() < until) {
                try {
                    Thread.sleep(5L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return reader.acquireLatestImage();
                }
                image = reader.acquireLatestImage();
            }
            return image;
        }
    }
}
