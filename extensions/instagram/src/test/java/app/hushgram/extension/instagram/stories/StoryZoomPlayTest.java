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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLog;

import app.hushgram.extension.instagram.media.TapToPlayForTests;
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
        // No touch on the clock unless a test puts one there.
        TapToPlayForTests.forget();
    }

    @After
    public void restore() {
        TapToPlayForTests.forget();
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
     * One finger held still past the touch and hold delay, then a second one to zoom: the story was
     * held first, so it stays paused for the zoom.
     */
    @Test
    public void aHoldThenASecondFingerStaysPaused() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        long delay = ViewConfiguration.getLongPressTimeout();
        StoryZoomPlay.paused(StoryZoomPlay.TAP);
        SystemClock.sleep(delay + 150);
        TapToPlayForTests.twoFingersDown(delay + 150, 50);
        assertFalse(StoryZoomPlay.keepPlaying());
        TapToPlayForTests.lift();
        StoryZoomPlay.resumed();
        TapToPlayForTests.twoFingersDown(80, 40);
        assertTrue("the next pinch", StoryZoomPlay.keepPlaying());
    }

    @Test
    public void aPinchRightAfterItsFirstFingerKeepsPlaying() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        StoryZoomPlay.paused(StoryZoomPlay.TAP);
        SystemClock.sleep(40);
        TapToPlayForTests.twoFingersDown(40, 10);
        assertTrue(StoryZoomPlay.keepPlaying());
    }

    /**
     * #1012: the viewer's pinch pause comes when its scale detector begins, once the fingers are far
     * enough apart, so two fingers that land together and spread slowly start the pinch long after the
     * first finger's pause. Both landed together, so it's a pinch, not a hold.
     */
    @Test
    public void aSlowSpreadAfterBothFingersLandedKeepsPlaying() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        StoryZoomPlay.paused(StoryZoomPlay.TAP);
        SystemClock.sleep(40);
        TapToPlayForTests.twoFingersDown(40, 0);
        SystemClock.sleep(600);
        assertTrue(StoryZoomPlay.keepPlaying());
        assertTrue(String.join("\n", HookStatus.report()), String.join("\n", HookStatus.report())
                .contains(StoryZoomPlay.KEPT + " 1"));
    }

    /** A hold that moved to the next story got no resume: its pause doesn't hold a quick pinch later. */
    @Test
    public void anOldHoldDoesNotHoldANewPinch() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        StoryZoomPlay.paused(StoryZoomPlay.HOLD);
        SystemClock.sleep(5_000);
        StoryZoomPlay.paused(StoryZoomPlay.TAP);
        TapToPlayForTests.twoFingersDown(0, 0);
        SystemClock.sleep(700);
        assertTrue(StoryZoomPlay.keepPlaying());
    }

    /**
     * Without Tap to play's touch clock nothing says when the second finger landed, and when the pinch
     * starts is no guide, so only a long press pause counts as a hold.
     */
    @Test
    public void withoutTheTouchClockALatePinchStillKeepsPlaying() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        StoryZoomPlay.paused(StoryZoomPlay.TAP);
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 300);
        assertTrue(StoryZoomPlay.keepPlaying());
        StoryZoomPlay.paused(StoryZoomPlay.HOLD);
        assertFalse(StoryZoomPlay.keepPlaying());
    }

    /** The log line says how long after the first finger the pinch began and the second finger landed. */
    @Test
    public void theLogSaysWhenEachFingerLanded() {
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        try {
            Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
            // The test clock starts near 0, and a touch can't land before it did.
            SystemClock.sleep(640);
            TapToPlayForTests.twoFingersDown(640, 600);
            assertTrue(StoryZoomPlay.keepPlaying());
            List<String> all = new ArrayList<>();
            List<String> lines = new ArrayList<>();
            for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
                all.add(item.tag + ": " + item.msg);
                if (item.msg != null && item.msg.startsWith("Pinch on a story")) lines.add(item.msg);
            }
            assertEquals(String.join("\n", all), Collections.singletonList("Pinch on a story: kept playing, pinch began "
                    + "640 ms after the first finger, second finger after 40 ms"), lines);
        } finally {
            BaseSettings.DEBUG.resetToDefault();
        }
    }

    /**
     * A kept pinch's resume that one of the viewer's checks turned down before its drag check is
     * counted, so a report shows a kept pinch that still left the story paused.
     */
    @Test
    public void aKeptPinchsResumeTurnedDownEarlyIsCounted() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        assertTrue(StoryZoomPlay.keepPlaying());
        assertEquals(0, StoryZoomPlay.dragging(1));
        StoryZoomPlay.pinchResumed();
        assertFalse(String.join("\n", HookStatus.report()).contains(StoryZoomPlay.TURNED_DOWN));
        assertTrue(StoryZoomPlay.keepPlaying());
        StoryZoomPlay.pinchResumed();
        assertTrue(String.join("\n", HookStatus.report()), String.join("\n", HookStatus.report())
                .contains(StoryZoomPlay.TURNED_DOWN + " 1"));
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
