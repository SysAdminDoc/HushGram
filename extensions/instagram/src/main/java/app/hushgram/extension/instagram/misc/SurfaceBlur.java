/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.graphics.Matrix;
import android.graphics.RectF;
import android.os.Build;
import android.view.BlurRegion;
import android.view.RoundedRectBlurRegion;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.ChecksSdkIntAtLeast;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * The glass tab bar's blur over a reel playing on a SurfaceView, from Android 17 (#1209).
 *
 * <p>A SurfaceView's picture is a layer of its own behind the window, which the glass can't record, and it's the only
 * view Instagram renders HDR on. So the glass kept every reel on a TextureView, and the reel's HDR went with it.
 * Android 17 lets a SurfaceView blur parts of its own picture ({@code SurfaceView.setBlurRegions}, a
 * {@code RoundedRectBlurRegion} for each shape). The pill gives each reel's SurfaceView it lies over a region of the
 * pill's own shape, in that view's coordinates, and leaves the reel's place clear in its backdrop, as it does for every
 * Reels viewer (#222). Its tint then lies over the reel blurred by the screen itself, and the reel keeps its SurfaceView
 * and its HDR ({@link app.hushgram.extension.instagram.media.VideoSurface}). The regions are worked out again each
 * frame, so they follow the pill as it slides, shrinks or hides, and come off a SurfaceView it no longer lies over.
 * Where the screen doesn't blur now, as with battery saver on or on a phone without blurs, none is set. Main thread.
 */
public final class SurfaceBlur {
    /** The first Android, 17, a SurfaceView blurs parts of its own picture on. */
    public static final int SDK = Build.VERSION_CODES.CINNAMON_BUN;

    /** How many numbers describe one shape: its left, top, right and bottom, and its corners' radius. */
    static final int SHAPE = 5;

    /**
     * Whether the screen blurs now for the window [view] is in, as Android tells apps whose windows blur: no with
     * battery saver on, on a phone without blurs or with window blurs turned off. Swapped in tests.
     */
    static volatile Predicate<View> screenBlurs = SurfaceBlur::windowsBlur;

    /** Each SurfaceView given regions, with the numbers they were made from, so a frame that changes nothing sets nothing. */
    private final WeakHashMap<SurfaceView, float[]> given = new WeakHashMap<>();
    private final Matrix toSurface = new Matrix();
    private final Matrix fromSurface = new Matrix();
    private final RectF mapped = new RectF();

    /** Whether this Android blurs parts of a SurfaceView's own picture. */
    @ChecksSdkIntAtLeast(api = SDK)
    public static boolean available() {
        return Build.VERSION.SDK_INT >= SDK;
    }

    /**
     * Gives each of [surfaces] a region for each of [shapes] that lies over it, blurred [blurPx], and takes the
     * regions off every SurfaceView given some before that gets none now. [shapes] holds [count] shapes of
     * {@link #SHAPE} numbers each, in [from]'s coordinates. [canBlur] is asked once a shape lies over one, and while
     * it answers no, nothing is given and what was given comes off. Returns how many of [surfaces] a shape lies over.
     */
    @RequiresApi(SDK)
    int keep(View from, Collection<? extends SurfaceView> surfaces, float[] shapes, int count, float blurPx,
            BooleanSupplier canBlur) {
        Map<SurfaceView, float[]> wanted = new IdentityHashMap<>();
        int under = 0;
        Boolean blurs = null;
        for (SurfaceView surface : surfaces) {
            float[] regions = regionsIn(from, surface, shapes, count, blurPx);
            if (regions == null) continue;
            under++;
            if (blurs == null) blurs = canBlur.getAsBoolean();
            if (blurs) wanted.put(surface, regions);
        }
        List<SurfaceView> off = new ArrayList<>();
        for (Iterator<SurfaceView> it = given.keySet().iterator(); it.hasNext(); ) {
            SurfaceView surface = it.next();
            if (wanted.containsKey(surface)) continue;
            it.remove();
            off.add(surface);
        }
        for (SurfaceView surface : off) set(surface, null);
        for (Map.Entry<SurfaceView, float[]> entry : wanted.entrySet()) {
            if (Arrays.equals(given.get(entry.getKey()), entry.getValue())) continue;
            given.put(entry.getKey(), entry.getValue());
            set(entry.getKey(), entry.getValue());
        }
        return under;
    }

    /** Takes the regions off every SurfaceView given some. */
    void clear() {
        if (given.isEmpty()) return;
        List<SurfaceView> off = new ArrayList<>(given.keySet());
        given.clear();
        for (SurfaceView surface : off) set(surface, null);
    }

    /** Whether any SurfaceView has regions from this now. */
    boolean any() {
        return !given.isEmpty();
    }

    /**
     * The regions [shapes] make in [surface], {@link #SHAPE} numbers for each shape that lies over it, in whole pixels,
     * and the blur's radius last. Null when none lies over it, it isn't shown, or [from] isn't in its window.
     */
    @Nullable
    @RequiresApi(SDK)
    float[] regionsIn(View from, SurfaceView surface, float[] shapes, int count, float blurPx) {
        int width = surface.getWidth();
        int height = surface.getHeight();
        if (count <= 0 || width <= 0 || height <= 0 || !surface.isShown() || from.getRootView() != surface.getRootView()) {
            return null;
        }
        toSurface.reset();
        from.transformMatrixToGlobal(toSurface);
        fromSurface.reset();
        surface.transformMatrixToLocal(fromSurface);
        toSurface.postConcat(fromSurface);
        float[] made = new float[count * SHAPE + 1];
        int kept = 0;
        for (int i = 0; i < count; i++) {
            int at = i * SHAPE;
            mapped.set(shapes[at], shapes[at + 1], shapes[at + 2], shapes[at + 3]);
            if (mapped.isEmpty()) continue;
            toSurface.mapRect(mapped);
            if (!mapped.intersects(0, 0, width, height)) continue;
            int to = kept * SHAPE;
            made[to] = Math.round(mapped.left);
            made[to + 1] = Math.round(mapped.top);
            made[to + 2] = Math.round(mapped.right);
            made[to + 3] = Math.round(mapped.bottom);
            made[to + 4] = Math.round(toSurface.mapRadius(shapes[at + 4]));
            kept++;
        }
        if (kept == 0) return null;
        float[] regions = Arrays.copyOf(made, kept * SHAPE + 1);
        regions[kept * SHAPE] = Math.round(blurPx);
        return regions;
    }

    /** {@code WindowManager.isCrossWindowBlurEnabled} for [view]'s window, on Android 12 and newer. */
    private static boolean windowsBlur(View view) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false;
        WindowManager windows = view.getContext().getSystemService(WindowManager.class);
        return windows != null && windows.isCrossWindowBlurEnabled();
    }

    /** Gives [surface] the regions [regions] holds ({@link #regionsIn}), or takes its regions off with null. */
    private static void set(SurfaceView surface, @Nullable float[] regions) {
        if (Build.VERSION.SDK_INT < SDK) return;
        surface.setBlurRegions(regions == null ? Collections.<BlurRegion>emptyList() : blurRegions(regions));
    }

    /** A rounded region for each shape in [regions] ({@link #regionsIn}), each blurred the radius it ends with. */
    @RequiresApi(SDK)
    static List<BlurRegion> blurRegions(float[] regions) {
        int count = (regions.length - 1) / SHAPE;
        float blur = regions[regions.length - 1];
        List<BlurRegion> made = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int at = i * SHAPE;
            RoundedRectBlurRegion region = new RoundedRectBlurRegion();
            region.setBounds(new RectF(regions[at], regions[at + 1], regions[at + 2], regions[at + 3]));
            region.setCornerRadii(regions[at + 4]);
            region.setBlurRadius(blur);
            made.add(region);
        }
        return made;
    }
}
