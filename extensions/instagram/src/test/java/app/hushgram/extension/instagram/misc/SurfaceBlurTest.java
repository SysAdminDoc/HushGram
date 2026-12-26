/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.RectF;
import android.view.BlurRegion;
import android.view.RoundedRectBlurRegion;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * #1209: from Android 17 the pill blurs a reel's SurfaceView in that view itself, with a rounded region of the pill's
 * shape in the SurfaceView's coordinates, set through Android's own {@code SurfaceView.setBlurRegions}.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 37)
public class SurfaceBlurTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private Activity activity;
    private FrameLayout root;
    /** A reel's video, 400 by 800 at the window's top left. */
    private SurfaceView reel;
    /** The bar, 400 by 100, 700 down: its pill runs 20 to 380 across and 10 to 90 down it. */
    private View bar;
    private final float[] pill = {20, 10, 380, 90, 40};
    private SurfaceBlur.Watcher originalWatcher;
    /** The views watched for the screen's blur, what each change runs, and how many watches were stopped. */
    private final List<View> watched = new ArrayList<>();
    private final List<Runnable> changes = new ArrayList<>();
    private final AtomicInteger stopped = new AtomicInteger();

    @Before
    public void lay() {
        originalWatcher = SurfaceBlur.watcher;
        SurfaceBlur.watcher = (view, changed) -> {
            watched.add(view);
            changes.add(changed);
            return stopped::incrementAndGet;
        };
        HookStatus.clear();
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        root = new FrameLayout(activity);
        reel = new SurfaceView(activity);
        root.addView(reel, new FrameLayout.LayoutParams(400, 800));
        bar = new View(activity);
        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(400, 100);
        barParams.topMargin = 700;
        root.addView(bar, barParams);
        activity.setContentView(root);
        ShadowLooper.idleMainLooper();
        assertEquals("laid out", 700, bar.getTop());
        assertEquals(800, reel.getHeight());
    }

    @After
    public void restore() {
        SurfaceBlur.watcher = originalWatcher;
        HookStatus.clear();
    }

    private static RoundedRectBlurRegion only(SurfaceView view) {
        List<BlurRegion> regions = view.getBlurRegions();
        assertEquals(regions.toString(), 1, regions.size());
        return (RoundedRectBlurRegion) regions.get(0);
    }

    @Test
    public void theReelUnderThePillIsBlurredInItsOwnViewInThePillsShape() {
        assertTrue(SurfaceBlur.available());
        SurfaceBlur blur = new SurfaceBlur();
        AtomicInteger asked = new AtomicInteger();
        assertEquals(1, blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> {
            asked.incrementAndGet();
            return true;
        }));
        assertEquals("the screen is asked once", 1, asked.get());
        RoundedRectBlurRegion region = only(reel);
        assertEquals(new RectF(20, 710, 380, 790), region.getBounds());
        float[] radii = new float[8];
        Arrays.fill(radii, 40f);
        assertArrayEquals(radii, region.getCornerRadii(), 0f);
        assertEquals(24f, region.getBlurRadius(), 0f);
        assertEquals("fully blurred", 1f, region.getAlpha(), 0f);
        assertTrue(blur.any());
    }

    /** The region follows the pill as it slides and shrinks, and a frame that changes nothing sets nothing again. */
    @Test
    public void theRegionFollowsThePillAndAnUnchangedFrameSetsNothing() {
        SurfaceBlur blur = new SurfaceBlur();
        blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> true);
        List<BlurRegion> first = reel.getBlurRegions();
        blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> true);
        assertSame("nothing changed, nothing set", first, reel.getBlurRegions());

        bar.setTranslationY(30);
        blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> true);
        assertNotSame(first, reel.getBlurRegions());
        assertEquals("slid down with the bar", new RectF(20, 740, 380, 820), only(reel).getBounds());

        bar.setTranslationY(0);
        bar.setPivotX(200);
        bar.setPivotY(50);
        bar.setScaleX(0.5f);
        bar.setScaleY(0.5f);
        blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> true);
        RoundedRectBlurRegion shrunk = only(reel);
        assertEquals("shrunk round the bar's middle", new RectF(110, 730, 290, 770), shrunk.getBounds());
        assertEquals("and its corners with it", 20f, shrunk.getCornerRadii()[0], 0f);
    }

    /** A reel the pill has left, or the bar gone, has the blur taken off, and the screen isn't asked for it. */
    @Test
    public void aReelThePillHasLeftHasTheBlurTakenOff() {
        SurfaceBlur blur = new SurfaceBlur();
        blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> true);
        only(reel);
        bar.setTranslationY(200);
        AtomicInteger asked = new AtomicInteger();
        assertEquals(0, blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> {
            asked.incrementAndGet();
            return true;
        }));
        assertEquals("nothing lies over a reel", 0, asked.get());
        assertTrue("taken off", reel.getBlurRegions().isEmpty());
        assertFalse(blur.any());

        bar.setTranslationY(0);
        blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> true);
        only(reel);
        blur.clear();
        assertTrue("cleared with the bar", reel.getBlurRegions().isEmpty());
    }

    /** Where the screen won't blur now, the reel is still counted under the pill but nothing is set on it. */
    @Test
    public void whereTheScreenWontBlurNothingIsSet() {
        SurfaceBlur blur = new SurfaceBlur();
        blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> true);
        only(reel);
        assertEquals("still under the pill", 1, blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> false));
        assertTrue("what was set came off", reel.getBlurRegions().isEmpty());
        assertFalse(blur.any());
    }

    /**
     * The liquid look's pill and Search's circle each get a region of their own, and only the SurfaceView a shape lies
     * over gets any: one hidden, or in another window, gets none.
     */
    @Test
    public void eachShapeOverAReelGetsARegionAndOtherReelsNone() {
        SurfaceView above = new SurfaceView(activity);
        root.addView(above, 0, new FrameLayout.LayoutParams(400, 300));
        SurfaceView hidden = new SurfaceView(activity);
        hidden.setVisibility(View.INVISIBLE);
        root.addView(hidden, 0, new FrameLayout.LayoutParams(400, 800));
        Activity other = Robolectric.buildActivity(Activity.class).setup().get();
        SurfaceView elsewhere = new SurfaceView(other);
        other.setContentView(elsewhere, new FrameLayout.LayoutParams(400, 800));
        ShadowLooper.idleMainLooper();
        float[] liquid = {20, 10, 300, 90, 40, 310, 10, 390, 90, 40};
        SurfaceBlur blur = new SurfaceBlur();
        assertEquals(1, blur.keep(bar, Arrays.asList(reel, above, hidden, elsewhere), liquid, 2, 24f, () -> true));
        List<BlurRegion> regions = reel.getBlurRegions();
        assertEquals(2, regions.size());
        assertEquals(new RectF(20, 710, 300, 790), ((RoundedRectBlurRegion) regions.get(0)).getBounds());
        assertEquals(new RectF(310, 710, 390, 790), ((RoundedRectBlurRegion) regions.get(1)).getBounds());
        assertTrue("the pill doesn't reach it", above.getBlurRegions().isEmpty());
        assertTrue("not shown", hidden.getBlurRegions().isEmpty());
        assertTrue("another window", elsewhere.getBlurRegions().isEmpty());
        assertEquals("no shapes, none", 0, blur.keep(bar, Collections.singletonList(reel), liquid, 0, 24f, () -> true));
        assertTrue(reel.getBlurRegions().isEmpty());
    }

    /**
     * #1209: Android holds a window's own blur back while window blurs are off, but not a SurfaceView's regions, and a
     * playing video draws no frame of the window. So while a shape lies over a video the screen's blur is watched, and
     * each change asks the bar for a frame, which works the regions out again. One watch serves every frame, and it stops
     * once nothing lies under the pill or the bar is gone.
     */
    @Test
    public void whileAShapeLiesOverAVideoTheScreensBlurIsWatched() {
        SurfaceBlur blur = new SurfaceBlur();
        assertEquals(1, blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> true));
        blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> true);
        assertEquals("one watch for every frame", Collections.singletonList(bar), watched);
        assertEquals(0, stopped.get());

        ShadowLooper.idleMainLooper();
        shadowOf(bar).clearWasInvalidated();
        changes.get(0).run();
        assertTrue("a change asks the bar for a frame", shadowOf(bar).wasInvalidated());

        bar.setTranslationY(200);
        assertEquals(0, blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> true));
        assertEquals("nothing lies under the pill", 1, stopped.get());
        blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> true);
        assertEquals("stopped once", 1, stopped.get());

        bar.setTranslationY(0);
        blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> true);
        assertEquals("watched anew", 2, watched.size());
        blur.clear();
        assertEquals("the bar gone", 2, stopped.get());
        blur.clear();
        assertEquals(2, stopped.get());
    }

    /**
     * #1209: where the screen won't blur now, a video under the pill is still watched for, so its blur comes back when
     * the screen blurs again: it lies under the pill but has no regions.
     */
    @Test
    public void whereTheScreenWontBlurAVideoUnderThePillIsStillWatched() {
        SurfaceBlur blur = new SurfaceBlur();
        boolean[] blurs = {false};
        assertEquals(1, blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> blurs[0]));
        assertTrue(blur.lies(reel));
        assertFalse(blur.blurs(reel));
        assertTrue(reel.getBlurRegions().isEmpty());
        assertEquals(1, watched.size());

        blurs[0] = true;
        changes.get(0).run();
        blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> blurs[0]);
        assertTrue(blur.blurs(reel));
        only(reel);
        assertEquals("the same watch", 1, watched.size());
    }

    /**
     * #1209: any video on a SurfaceView under the pill gets its regions, a feed post's as well as a reel's, and the glass
     * asks which ones have them, so it copies no frames of those. One the pill doesn't reach neither lies under it nor
     * has any.
     */
    @Test
    public void aFeedVideoUnderThePillIsBlurredInItsOwnViewToo() {
        SurfaceView feed = new SurfaceView(activity);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(400, 225);
        params.topMargin = 600;
        root.addView(feed, 1, params);
        SurfaceView above = new SurfaceView(activity);
        root.addView(above, 1, new FrameLayout.LayoutParams(400, 225));
        ShadowLooper.idleMainLooper();
        SurfaceBlur blur = new SurfaceBlur();
        assertEquals(2, blur.keep(bar, Arrays.asList(reel, feed, above), pill, 1, 24f, () -> true));
        assertEquals("the pill's top in the feed video", new RectF(20, 110, 380, 190), only(feed).getBounds());
        assertTrue(blur.blurs(feed));
        assertTrue(blur.lies(feed));
        assertTrue(blur.blurs(reel));
        assertFalse("the pill doesn't reach it", blur.lies(above));
        assertFalse(blur.blurs(above));
        assertTrue(above.getBlurRegions().isEmpty());
    }

    /** A watch that can't start leaves the blur working, is reported once and isn't tried again until wanted anew. */
    @Test
    public void aWatchThatCantStartLeavesTheBlurWorking() {
        AtomicInteger tried = new AtomicInteger();
        SurfaceBlur.watcher = (view, changed) -> {
            tried.incrementAndGet();
            throw new IllegalStateException("no window manager");
        };
        SurfaceBlur blur = new SurfaceBlur();
        assertEquals(1, blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> true));
        only(reel);
        blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> true);
        assertEquals("not tried every frame", 1, tried.get());
        assertEquals(Collections.singletonList("a working 'screen blur watch' hook (it threw java.lang.IllegalStateException)"),
                HookStatus.missing(FamilyNames.GLASS_TAB_BAR));
        blur.clear();
        blur.keep(bar, Collections.singletonList(reel), pill, 1, 24f, () -> true);
        assertEquals("wanted anew", 2, tried.get());
    }
}
