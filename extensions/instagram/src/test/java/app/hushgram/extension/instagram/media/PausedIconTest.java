/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;

import android.app.Activity;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowSystemClock;

import java.time.Duration;

/**
 * Instagram's paused icon over a video (#926): the Reels tab's size, in the middle of the box its spot gives, gone the
 * moment the video plays again, the spot loses it or its host leaves the window, and never there for a video that
 * plays from the start once the player has had its moment to pause.
 */
@RunWith(RobolectricTestRunner.class)
public class PausedIconTest {
    private Activity activity;
    private FrameLayout host;

    /** A spot whose box and player state each test moves. */
    private static final class Spot implements PausedIcon.Spot {
        Rect box = new Rect(0, 0, 400, 300);
        boolean playing;

        @Override
        public Rect where() {
            return box == null ? null : new Rect(box);
        }

        @Override
        public boolean playing() {
            return playing;
        }
    }

    private final Spot spot = new Spot();

    @Before
    public void start() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        host = new FrameLayout(activity);
        activity.setContentView(host, new ViewGroup.LayoutParams(400, 300));
    }

    @After
    public void restore() {
        PausedIcon.hide();
    }

    private void frame() {
        host.getViewTreeObserver().dispatchOnPreDraw();
    }

    @Test
    public void itTakesTheReelsTabsSizeInTheMiddleOfItsBox() {
        PausedIcon.show(host, spot);
        Rect bounds = PausedIcon.showing().getBounds();
        int side = Math.round(PausedIcon.BACKING_DP * activity.getResources().getDisplayMetrics().density);
        assertEquals(side, bounds.width());
        assertEquals(side, bounds.height());
        assertEquals(200, bounds.centerX());
        assertEquals(150, bounds.centerY());

        spot.box = new Rect(100, 0, 300, 40);
        frame();
        assertEquals("it follows its box", 200, PausedIcon.showing().getBounds().centerX());
        assertEquals("it follows its box", 20, PausedIcon.showing().getBounds().centerY());
        assertEquals("never bigger than its box", 40, PausedIcon.showing().getBounds().width());
    }

    @Test
    public void aPlayAfterThePauseTakesItAway() {
        spot.playing = false;
        PausedIcon.show(host, spot);
        frame();
        assertNotNull(PausedIcon.showing());
        spot.playing = true;
        frame();
        assertNull(PausedIcon.showing());
    }

    @Test
    public void aPlayerStillPlayingAMomentAfterThePauseKeepsItUntilItsMomentIsUp() {
        spot.playing = true;
        PausedIcon.show(host, spot);
        assertNotNull("the player hasn't had its moment yet", PausedIcon.showing());
        frame();
        assertNotNull(PausedIcon.showing());
        ShadowSystemClock.advanceBy(Duration.ofMillis(PausedIcon.SETTLE_MS + 1));
        frame();
        assertNull("a video still playing after its moment never paused", PausedIcon.showing());
    }

    @Test
    public void aSpotThatLosesTheVideoTakesItAway() {
        PausedIcon.show(host, spot);
        spot.box = null;
        frame();
        assertNull(PausedIcon.showing());
    }

    @Test
    public void aHostLeavingTheWindowTakesItAway() {
        PausedIcon.show(host, spot);
        ((ViewGroup) host.getParent()).removeView(host);
        assertNull(PausedIcon.showing());
    }

    @Test
    public void oneIconAtATime() {
        PausedIcon.show(host, spot);
        Object first = PausedIcon.showing();
        PausedIcon.show(host, spot);
        assertNotSame(first, PausedIcon.showing());
        PausedIcon.hide();
        assertNull(PausedIcon.showing());
    }

    @Test
    public void nothingShowsWhereItCantDraw() {
        PausedIcon.show(new View(activity), spot);
        assertNull("not a view group", PausedIcon.showing());
        PausedIcon.show(new FrameLayout(activity), spot);
        assertNull("not in a window", PausedIcon.showing());
        spot.box = null;
        PausedIcon.show(host, spot);
        assertNull("no box", PausedIcon.showing());
    }
}
