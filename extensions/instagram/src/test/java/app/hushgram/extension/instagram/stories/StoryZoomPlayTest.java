/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.ViewConfiguration;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLog;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** When a pinch's pause is skipped: switch on, not paused, and the story not held first. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class StoryZoomPlayTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @Before
    public void start() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        StoryZoomPlay.reset();
        // A finger stays down unless a test lifts it, so no test reads the shared touch clock.
        StoryStuckHold.fingersForTests(true);
    }

    @After
    public void restore() {
        StoryStuckHold.resetForTests();
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        StoryZoomPlay.reset();
    }

    @Test
    public void offTheStoryPausesForAPinchAsInstagramDoes() {
        assertFalse(Settings.KEEP_STORIES_PLAYING_ON_ZOOM.get());
        assertFalse(StoryZoomPlay.keepPlaying());
    }

    @Test
    public void onAPinchOnAPlayingStoryDoesNotPauseIt() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        assertTrue(StoryZoomPlay.keepPlaying());
    }

    @Test
    public void aStoryHeldFirstStaysPausedForTheZoom() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        StoryZoomPlay.paused(StoryZoomPlay.HOLD);
        assertFalse(StoryZoomPlay.keepPlaying());
        StoryZoomPlay.resumed();
        assertTrue(StoryZoomPlay.keepPlaying());
    }

    /**
     * On 453 a story held still keeps the pause its first finger made until the finger lifts, so a
     * pinch starting past the touch and hold delay after that pause is a pinch on a held story.
     */
    @Test
    public void aStoryHeldPastTheTouchAndHoldDelayStaysPaused() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        StoryZoomPlay.paused(StoryZoomPlay.TAP);
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout());
        assertFalse(StoryZoomPlay.keepPlaying());
        StoryZoomPlay.resumed();
        assertTrue(StoryZoomPlay.keepPlaying());
    }

    @Test
    public void aPinchRightAfterItsFirstFingerKeepsPlaying() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        StoryZoomPlay.paused(StoryZoomPlay.TAP);
        SystemClock.sleep(40);
        assertTrue(StoryZoomPlay.keepPlaying());
    }

    /** A tap that moved to the next story gets no resume; the pinch's own first finger replaces it. */
    @Test
    public void thePinchsOwnTapReplacesAnOldOne() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        StoryZoomPlay.paused(StoryZoomPlay.TAP);
        SystemClock.sleep(60_000);
        StoryZoomPlay.paused(StoryZoomPlay.TAP);
        SystemClock.sleep(40);
        assertTrue(StoryZoomPlay.keepPlaying());
    }

    /**
     * Leaving the viewer pauses it, and the next story plays without a resume, so that pause never
     * gets cleared. Counted as a hold, it kept every pinch after the first visit paused.
     */
    @Test
    public void leavingTheViewerIsNotAHold() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        StoryZoomPlay.paused("fragment_paused");
        assertTrue(StoryZoomPlay.keepPlaying());
        StoryZoomPlay.paused("dialog");
        assertTrue(StoryZoomPlay.keepPlaying());
    }

    /** The diagnostic report says which way each pinch went, so a report shows a hold that stuck. */
    @Test
    public void theReportCountsEachPinch() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        StoryZoomPlay.keepPlaying();
        StoryZoomPlay.paused(StoryZoomPlay.HOLD);
        StoryZoomPlay.keepPlaying();
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(StoryZoomPlay.KEPT + " 1"));
        assertTrue(report, report.contains(StoryZoomPlay.LEFT_HELD + " 1"));
    }

    @Test
    public void thePinchsOwnPauseIsNotAHold() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        StoryZoomPlay.paused(StoryZoomPlay.PINCH);
        assertTrue(StoryZoomPlay.keepPlaying());
    }

    /**
     * A pinch's moving fingers read as a drag to the viewer's resume, which won't play a story being
     * dragged. Only the resume the kept pinch asks for hears "not dragging".
     */
    @Test
    public void theKeptPinchsResumeGetsPastTheDragCheck() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        assertEquals(1, StoryZoomPlay.dragging(1));
        assertTrue(StoryZoomPlay.keepPlaying());
        assertEquals(0, StoryZoomPlay.dragging(1));
        assertEquals(0, StoryZoomPlay.dragging(0));
        StoryZoomPlay.pinchResumed();
        assertEquals(1, StoryZoomPlay.dragging(1));
    }

    /**
     * #1012: after a pinch, the lifted fingers can still read as a drag to the viewer, which turned down
     * every later resume until the story was opened again. From the pinch until the next finger
     * lands, a drag read while no finger is down is answered "not dragging", and counted.
     */
    @Test
    public void afterAPinchLiftedFingersAreNotADrag() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        StoryStuckHold.fingersForTests(false);
        assertEquals("no pinch yet", 1, StoryZoomPlay.dragging(1));
        StoryStuckHold.fingersForTests(true);
        assertTrue(StoryZoomPlay.keepPlaying());
        StoryZoomPlay.pinchResumed();
        assertEquals("fingers still down", 1, StoryZoomPlay.dragging(1));
        StoryStuckHold.fingersForTests(false);
        assertEquals("fingers lifted", 0, StoryZoomPlay.dragging(1));
        assertEquals(0, StoryZoomPlay.dragging(0));
        assertTrue(String.join("\n", HookStatus.report()), String.join("\n", HookStatus.report())
                .contains(StoryZoomPlay.UNSTUCK + " 1"));

        StoryZoomPlay.paused(StoryZoomPlay.TAP);
        assertEquals("a new touch starts over", 1, StoryZoomPlay.dragging(1));
    }

    @Test
    public void aHeldStorysPinchLeavesTheDragCheckAlone() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        StoryZoomPlay.paused(StoryZoomPlay.HOLD);
        assertFalse(StoryZoomPlay.keepPlaying());
        assertEquals(1, StoryZoomPlay.dragging(1));
    }

    /**
     * #991: with the switch off, or with HushGram paused, the viewer's pauses go by without a line in
     * the log or a note of a hold that a later pinch would read.
     */
    @Test
    public void offOrPausedTheViewersPausesAreNotNoted() {
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        try {
            StoryZoomPlay.paused(StoryZoomPlay.HOLD);
            Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
            assertTrue("a hold noted with the switch off", StoryZoomPlay.keepPlaying());

            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            StoryZoomPlay.paused(StoryZoomPlay.TAP);
            StoryZoomPlay.paused(StoryZoomPlay.HOLD);
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
            assertTrue("a hold noted while paused", StoryZoomPlay.keepPlaying());
            for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
                assertFalse(item.msg, item.msg != null && item.msg.contains("Story paused"));
            }

            StoryZoomPlay.paused(StoryZoomPlay.HOLD);
            assertFalse("on and not paused, a hold still counts", StoryZoomPlay.keepPlaying());
        } finally {
            BaseSettings.DEBUG.resetToDefault();
        }
    }

    @Test
    public void pausedHushgramLeavesInstagramsPauseAlone() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(StoryZoomPlay.keepPlaying());
    }
}
