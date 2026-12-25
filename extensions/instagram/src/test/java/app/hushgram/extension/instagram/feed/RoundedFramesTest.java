/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Outline;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The frames a rounding switch cuts (#363, #456, #522): rounded at their own size or around what their children
 * show, followed as the children move, and put back as Instagram had them. A reel's frame is the same whichever tab
 * bar sits under it: the Reels viewer's margin above the bar, or none behind a floating pill, only changes its size.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class RoundedFramesTest {
    private Activity activity;

    @Before
    public void prepare() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
    }

    /** A frame [width] by [height] holding a [videoHeight] tall video in its middle, laid out. */
    private Frame frame(int width, int height, int videoHeight) {
        Frame frame = new Frame(activity);
        View video = new View(activity);
        frame.addView(video, new FrameLayout.LayoutParams(width, videoHeight, Gravity.CENTER));
        frame.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        frame.layout(0, 0, width, height);
        return frame;
    }

    private static Outline outline(View view) {
        Outline outline = new Outline();
        view.getOutlineProvider().getOutline(view, outline);
        return outline;
    }

    private static Rect rect(Outline outline) {
        Rect rect = new Rect();
        assertTrue(outline.getRect(rect));
        return rect;
    }

    /**
     * A reel's frame, laid out above Instagram's older bar (a viewer 135 px short of a 2000 px window) or running on
     * behind a floating pill (the whole window), is rounded around its wide video, not at the screen's corners.
     */
    @Test
    public void aReelIsRoundedAroundItsVideoWhateverTheBarLeavesIt() {
        for (int height : new int[] {2000 - 135, 2000}) {
            FrameLayout frame = frame(1080, height, 608);
            RoundedFrames rounded = new RoundedFrames(true);
            assertTrue(rounded.round(frame, 24f));
            Outline outline = outline(frame);
            int top = (height - 608) / 2;
            assertEquals("frame " + height, new Rect(0, top, 1080, top + 608), rect(outline));
            assertEquals(24f, outline.getRadius(), 0f);
            assertTrue(frame.getClipToOutline());
        }
    }

    /** Posts and stories are rounded at their own size, whatever their children cover. */
    @Test
    public void aFrameRoundedAtItsSizeIgnoresItsChildren() {
        FrameLayout frame = frame(1080, 1350, 608);
        RoundedFrames rounded = new RoundedFrames();
        rounded.round(frame, 30f);
        assertEquals(new Rect(0, 0, 1080, 1350), rect(outline(frame)));
    }

    /**
     * Each child counts where it's drawn (#522): moved and scaled about its pivot. One drawn past the frame is cut to
     * it, and a frame whose children show nothing is rounded whole.
     */
    @Test
    public void childrenCountWhereTheyAreDrawn() {
        FrameLayout frame = frame(1000, 2000, 500);
        View video = frame.getChildAt(0);
        assertEquals(new Rect(0, 750, 1000, 1250), RoundedFrames.shown(frame));
        video.setTranslationY(-400f);
        assertEquals("slid up for the comments", new Rect(0, 350, 1000, 850), RoundedFrames.shown(frame));
        video.setTranslationY(0f);
        video.setPivotX(500f);
        video.setPivotY(250f);
        video.setScaleX(0.5f);
        video.setScaleY(0.5f);
        assertEquals("scaled about its middle", new Rect(250, 875, 750, 1125), RoundedFrames.drawn(video));
        video.setScaleX(1f);
        video.setScaleY(1f);
        video.setTranslationY(-1000f);
        assertEquals("cut to the frame", new Rect(0, 0, 1000, 250), RoundedFrames.shown(frame));
        video.setVisibility(View.INVISIBLE);
        assertEquals("nothing shown: the whole frame", new Rect(0, 0, 1000, 2000), RoundedFrames.shown(frame));
        View plain = new View(activity);
        plain.layout(0, 0, 40, 30);
        assertEquals("a view with no children", new Rect(0, 0, 40, 30), RoundedFrames.shown(plain));
    }

    /**
     * Rounding a frame again at the same radius changes nothing and asks for its outline again only once its video
     * moved, which {@link RoundedFrames#followChildren} does for every frame before it's drawn. A new radius goes on.
     */
    @Test
    public void aRoundedFrameFollowsItsVideoAndTakesANewRadius() {
        Frame frame = frame(1000, 2000, 500);
        activity.setContentView(frame, new FrameLayout.LayoutParams(1000, 2000));
        frame.layout(0, 0, 1000, 2000);
        RoundedFrames rounded = new RoundedFrames(true);
        rounded.round(frame, 24f);
        outline(frame);
        ViewOutlineProvider given = frame.getOutlineProvider();
        int asked = frame.asked;
        assertFalse("the same radius again", rounded.round(frame, 24f));
        assertSame(given, frame.getOutlineProvider());
        rounded.followChildren();
        assertEquals("nothing moved, nothing asked", asked, frame.asked);
        frame.getChildAt(0).setTranslationY(-300f);
        rounded.followChildren();
        assertEquals("the video moved", asked + 1, frame.asked);
        assertEquals(new Rect(0, 450, 1000, 950), rect(outline(frame)));
        assertTrue("a new radius", rounded.round(frame, 40f));
        assertEquals(40f, outline(frame).getRadius(), 0f);
        assertEquals(1, rounded.size());
    }

    /** A frame that counts how often its outline is asked for again. */
    private static final class Frame extends FrameLayout {
        int asked;

        Frame(Context context) {
            super(context);
        }

        @Override
        public void invalidateOutline() {
            asked++;
            super.invalidateOutline();
        }
    }

    /** Putting back gives each frame Instagram's outline provider and clipping and forgets it. */
    @Test
    public void putBackRestoresInstagramsOutlineAndClipping() {
        FrameLayout clipped = frame(400, 800, 400);
        clipped.setOutlineProvider(ViewOutlineProvider.BOUNDS);
        clipped.setClipToOutline(true);
        FrameLayout open = frame(400, 800, 400);
        open.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        open.setClipToOutline(false);
        RoundedFrames rounded = new RoundedFrames();
        rounded.round(clipped, 12f);
        rounded.round(open, 12f);
        assertTrue(open.getClipToOutline());
        assertEquals(2, rounded.size());
        rounded.putBack();
        assertSame(ViewOutlineProvider.BOUNDS, clipped.getOutlineProvider());
        assertTrue(clipped.getClipToOutline());
        assertSame(ViewOutlineProvider.BACKGROUND, open.getOutlineProvider());
        assertFalse(open.getClipToOutline());
        assertTrue(rounded.isEmpty());
    }
}
