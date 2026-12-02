/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Looper;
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

    /**
     * #706: a finger on the pause button, on its backing or just past its edge, is on it; one further out, or on the
     * paused icon, or with nothing showing, isn't.
     */
    @Test
    public void aFingerOnThePauseButtonIsOnIt() {
        assertFalse("nothing shows", PausedIcon.buttonHas(200, 150));
        spot.playing = true;
        PausedIcon.showButton(host, spot, 3000);
        int[] at = new int[2];
        host.getLocationOnScreen(at);
        float density = activity.getResources().getDisplayMetrics().density;
        float edge = PausedIcon.BACKING_DP * density / 2f;
        float slop = PausedIcon.BUTTON_SLOP_DP * density;
        float x = at[0] + 200;
        float y = at[1] + 150;
        assertTrue("its middle", PausedIcon.buttonHas(x, y));
        assertTrue("just past its edge", PausedIcon.buttonHas(x + edge + slop - 1, y));
        assertFalse("further out", PausedIcon.buttonHas(x + edge + slop + 2, y));
        assertFalse("off the corner", PausedIcon.buttonHas(x + edge, y + edge));
        assertFalse("in the box's corner", PausedIcon.buttonHas(at[0] + 5, at[1] + 5));

        spot.playing = false;
        PausedIcon.show(host, spot);
        assertFalse("the paused icon is no button", PausedIcon.buttonHas(x, y));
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

    /** #706: the pause button draws Instagram's pause glyph over a video that plays, and says it's the button. */
    @Test
    public void thePauseButtonShowsOverAVideoThatPlays() {
        spot.playing = true;
        PausedIcon.showButton(host, spot, 3000);
        assertTrue(PausedIcon.buttonShowing());
        assertEquals(PausedIcon.PAUSE_GLYPH, ((PausedIcon.Icon) PausedIcon.showing()).glyphName);
        assertEquals(200, PausedIcon.showing().getBounds().centerX());
        ShadowSystemClock.advanceBy(Duration.ofMillis(PausedIcon.SETTLE_MS + 1));
        frame();
        assertTrue("a video that plays keeps it past the paused icon's moment", PausedIcon.buttonShowing());

        PausedIcon.show(host, spot);
        assertFalse("the paused icon isn't the button", PausedIcon.buttonShowing());
        assertEquals(PausedIcon.GLYPH, ((PausedIcon.Icon) PausedIcon.showing()).glyphName);
        PausedIcon.hideButton();
        assertNotNull("taking the button away leaves the paused icon", PausedIcon.showing());
    }

    /** #706: the button goes when its time is up, even on a still frame that draws nothing, and its callback goes with it. */
    @Test
    public void thePauseButtonGoesWhenItsTimeIsUp() {
        spot.playing = true;
        PausedIcon.showButton(host, spot, 3000);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2999));
        assertTrue(PausedIcon.buttonShowing());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
        assertFalse("its time is up", PausedIcon.buttonShowing());
        assertNull(PausedIcon.showing());

        PausedIcon.showButton(host, spot, 3000);
        spot.playing = false;
        PausedIcon.show(host, spot);
        Object paused = PausedIcon.showing();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(3000));
        assertSame("the button's time leaves the icon after it alone", paused, PausedIcon.showing());
    }

    /** #706: the button goes the first frame the video isn't playing, and a button with no time never shows. */
    @Test
    public void thePauseButtonGoesWhenTheVideoStops() {
        spot.playing = true;
        PausedIcon.showButton(host, spot, 3000);
        spot.playing = false;
        frame();
        assertNull(PausedIcon.showing());
        PausedIcon.showButton(host, spot, 0);
        assertNull("no time", PausedIcon.showing());
        spot.playing = false;
        PausedIcon.showButton(host, spot, 3000);
        assertNull("a video that isn't playing gets no button", PausedIcon.showing());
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
