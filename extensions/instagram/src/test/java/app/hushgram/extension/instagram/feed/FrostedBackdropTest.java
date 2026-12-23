/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Color;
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
