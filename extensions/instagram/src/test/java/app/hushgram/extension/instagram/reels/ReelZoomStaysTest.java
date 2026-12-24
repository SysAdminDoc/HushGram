/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * #1233: with Keep the zoom on, a lift ending a reel's zoom keeps it zoomed, a drag on it keeps it
 * still, and a tap or a cancel lets it go. A finger landing on a kept zoom is told to the handler.
 * A zoom outside the Reels pager, feed's, springs back as Instagram has it, and so does every zoom
 * with the switch off or HushGram paused.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelZoomStaysTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final int PAGER_ID = 0x7f0b0cb5;
    private static final long LONG = ReelZoomStays.TAP_MS + 200;
    private static final long SHORT = ReelZoomStays.TAP_MS - 100;

    /** Stands in for Instagram's zoom overlay, its views in renamed fields. */
    public static final class Overlay {
        public static View A00;
        public Object A0Q = "ZOOMING";
        public View A0M;
        public View A0N;

        Overlay(View zoomed) {
            A0M = zoomed;
        }
    }

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        ReelZoomStays.resetForTests();
        ReelZoomStays.idForTests(context, PAGER_ID);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.REEL_ZOOM_STAYS.save(true);
    }

    @After
    public void reset() {
        Settings.REEL_ZOOM_STAYS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ReelZoomStays.resetForTests();
    }

    @Test
    public void aLiftEndingAReelZoomKeepsIt() {
        Overlay overlay = new Overlay(reelView());
        assertTrue("a pinch's lift keeps the zoom", ReelZoomStays.keep(event(MotionEvent.ACTION_UP, LONG), overlay));
        assertTrue("a quick pinch's lift keeps it too", ReelZoomStays.keep(event(MotionEvent.ACTION_UP, SHORT), new Overlay(reelView())));
    }

    @Test
    public void aDragOnAKeptZoomKeepsItAndATapLetsItGo() {
        Overlay overlay = new Overlay(reelView());
        assertTrue(ReelZoomStays.keep(event(MotionEvent.ACTION_UP, LONG), overlay));
        assertTrue("a drag's lift keeps it", ReelZoomStays.keep(event(MotionEvent.ACTION_UP, LONG), overlay));
        assertFalse("a tap lets it go", ReelZoomStays.keep(event(MotionEvent.ACTION_UP, SHORT), overlay));
        assertFalse("and it isn't kept any more", ReelZoomStays.landed(event(MotionEvent.ACTION_DOWN, 0), overlay));
        assertTrue("the next pinch's lift keeps it again", ReelZoomStays.keep(event(MotionEvent.ACTION_UP, SHORT), overlay));
    }

    @Test
    public void aCancelLetsItGo() {
        Overlay overlay = new Overlay(reelView());
        assertTrue(ReelZoomStays.keep(event(MotionEvent.ACTION_UP, LONG), overlay));
        assertFalse("the pager taking the swipe springs it back", ReelZoomStays.keep(event(MotionEvent.ACTION_CANCEL, LONG), overlay));
        assertFalse("and it isn't kept any more", ReelZoomStays.landed(event(MotionEvent.ACTION_DOWN, 0), overlay));
    }

    @Test
    public void aFingerLandingOnAKeptZoomIsTold() {
        Overlay overlay = new Overlay(reelView());
        assertFalse("not before a lift kept it", ReelZoomStays.landed(event(MotionEvent.ACTION_DOWN, 0), overlay));
        assertTrue(ReelZoomStays.keep(event(MotionEvent.ACTION_UP, LONG), overlay));
        assertTrue("a finger landing on it", ReelZoomStays.landed(event(MotionEvent.ACTION_DOWN, 0), overlay));
        assertFalse("a move isn't a landing", ReelZoomStays.landed(event(MotionEvent.ACTION_MOVE, 40), overlay));
        assertFalse("another overlay isn't kept", ReelZoomStays.landed(event(MotionEvent.ACTION_DOWN, 0), new Overlay(reelView())));
        Settings.REEL_ZOOM_STAYS.save(false);
        assertFalse("nor with the switch off", ReelZoomStays.landed(event(MotionEvent.ACTION_DOWN, 0), overlay));
    }

    @Test
    public void aZoomOutsideReelsSpringsBack() {
        FrameLayout feed = new FrameLayout(context);
        View photo = new View(context);
        feed.addView(photo);
        assertFalse("feed's zoom goes back", ReelZoomStays.keep(event(MotionEvent.ACTION_UP, LONG), new Overlay(photo)));
        assertFalse("and an overlay with no view", ReelZoomStays.keep(event(MotionEvent.ACTION_UP, LONG), new Overlay(null)));
    }

    @Test
    public void offOrPausedEveryZoomSpringsBack() {
        Settings.REEL_ZOOM_STAYS.save(false);
        assertFalse("off", ReelZoomStays.keep(event(MotionEvent.ACTION_UP, LONG), new Overlay(reelView())));
        Settings.REEL_ZOOM_STAYS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", ReelZoomStays.keep(event(MotionEvent.ACTION_UP, LONG), new Overlay(reelView())));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertFalse("no touch", ReelZoomStays.keep(null, new Overlay(reelView())));
        assertFalse("no overlay", ReelZoomStays.keep(event(MotionEvent.ACTION_UP, LONG), null));
        assertFalse("no touch landing", ReelZoomStays.landed(null, new Overlay(reelView())));
    }

    /** A reel's view, a few layers down in the Reels pager. */
    private View reelView() {
        FrameLayout pager = new FrameLayout(context);
        pager.setId(PAGER_ID);
        FrameLayout page = new FrameLayout(context);
        FrameLayout media = new FrameLayout(context);
        View video = new View(context);
        pager.addView(page);
        page.addView(media);
        media.addView(video);
        return video;
    }

    /** A touch [action] [held] ms after its finger went down. */
    private static MotionEvent event(int action, long held) {
        return MotionEvent.obtain(1_000L, 1_000L + held, action, 10f, 10f, 0);
    }
}
