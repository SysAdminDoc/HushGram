/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.RenderNode;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import app.hushgram.extension.instagram.misc.BlurCheckForTests;
import app.hushgram.extension.instagram.misc.GlassTabBar;

/** The blur under the seek bar and the carousel's arrows. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 33)
public class FrostedBackdropTest {
    @After
    public void restore() {
        BlurCheckForTests.reset();
    }

    /** What's under the overlay is recorded, unless a blur draws nothing on the phone (#1210). */
    @Test
    public void nothingIsRecordedWhereABlurDrawsNothing() {
        assertTrue(recorded(true));
        assertFalse(recorded(false));
    }

    /**
     * The overlay's backdrop is what's drawn before it in its parent: a recording is made once, made again when the
     * overlay moves or after {@link GlassTabBar#RECORD_EVERY_MS} for what comes and goes under it, and not in
     * between. Drawn on a hardware canvas it says so; let go, nothing is drawn until the next recording.
     */
    @Test
    public void theBackdropIsRecordedWhenTheOverlayMovesOrItIsDue() {
        BlurCheckForTests.draws(true);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout post = new FrameLayout(activity);
        Counted photo = new Counted(activity);
        View overlay = new View(activity);
        post.addView(photo, new FrameLayout.LayoutParams(400, 400));
        post.addView(overlay, new FrameLayout.LayoutParams(200, 60));
        layout(post);
        FrostedBackdrop backdrop = new FrostedBackdrop("Test", "backdrop", "test-backdrop");
        RectF shape = new RectF(0, 0, 200, 60);
        assertFalse("nothing to draw before a recording", draw(backdrop, shape));

        backdrop.record(overlay, 1_000L);
        assertTrue(backdrop.recorded());
        assertEquals("the photo under it recorded", 1, photo.drawn);
        backdrop.record(overlay, 1_000L + GlassTabBar.RECORD_EVERY_MS - 1);
        assertEquals("not again before it's due", 1, photo.drawn);
        overlay.setTranslationY(100f);
        backdrop.record(overlay, 1_000L + GlassTabBar.RECORD_EVERY_MS - 1);
        assertEquals("again once the overlay moved", 2, photo.drawn);
        backdrop.record(overlay, 1_000L + 2 * GlassTabBar.RECORD_EVERY_MS);
        assertEquals("again once it's due", 3, photo.drawn);
        assertTrue("drawn on a hardware canvas", draw(backdrop, shape));

        backdrop.release();
        assertFalse(backdrop.recorded());
        assertFalse("let go, nothing to draw", draw(backdrop, shape));
    }

    /** An overlay drawn first in its parent, or with no size yet, has nothing under it to record. */
    @Test
    public void anOverlayWithNothingUnderItIsNotRecorded() {
        BlurCheckForTests.draws(true);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout post = new FrameLayout(activity);
        View overlay = new View(activity);
        View photo = new View(activity);
        post.addView(overlay, new FrameLayout.LayoutParams(200, 60));
        post.addView(photo, new FrameLayout.LayoutParams(400, 400));
        layout(post);
        FrostedBackdrop backdrop = new FrostedBackdrop("Test", "backdrop", "test-backdrop");
        backdrop.record(overlay, 1_000L);
        assertFalse("first in its parent", backdrop.recorded());
        View unsized = new View(activity);
        post.addView(unsized);
        backdrop.record(unsized, 2_000L);
        assertFalse("no size yet", backdrop.recorded());
    }

    private static void layout(FrameLayout post) {
        post.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        post.layout(0, 0, 400, 400);
    }

    /** Draws [backdrop] into a hardware recording, and says whether it drew. */
    private static boolean draw(FrostedBackdrop backdrop, RectF shape) {
        RenderNode node = new RenderNode("test-overlay");
        node.setPosition(0, 0, 200, 60);
        Canvas canvas = node.beginRecording();
        try {
            return backdrop.draw(canvas, shape, 12f);
        } finally {
            node.endRecording();
            node.discardDisplayList();
        }
    }

    /** A photo that counts how often it's drawn. */
    private static final class Counted extends View {
        int drawn;

        Counted(Context context) {
            super(context);
            setBackgroundColor(Color.RED);
        }

        @Override
        public void draw(Canvas canvas) {
            drawn++;
            super.draw(canvas);
        }
    }

    private static boolean recorded(boolean draws) {
        BlurCheckForTests.draws(draws);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout post = new FrameLayout(activity);
        View photo = new View(activity);
        photo.setBackgroundColor(Color.RED);
        View overlay = new View(activity);
        post.addView(photo, new FrameLayout.LayoutParams(400, 400));
        post.addView(overlay, new FrameLayout.LayoutParams(200, 60));
        post.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        post.layout(0, 0, 400, 400);
        FrostedBackdrop backdrop = new FrostedBackdrop("Test", "backdrop", "test-backdrop");
        backdrop.record(overlay, 1_000L);
        return backdrop.recorded();
    }
}
