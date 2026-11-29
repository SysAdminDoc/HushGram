/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.feed.FeedDoubleTapSkip;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * What the story tap hooks answer (#887): Stop story side taps keeps the story on a side tap, a tap
 * in the middle pauses and plays on with Tap the middle to pause, a double tap on a side of a video
 * story skips with Double tap to skip on stories while a single one moves once the wait is over, and
 * everything off, paused or broken lets the tap move the way Instagram has it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class StoryTapsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final BooleanSupplier THROWS = () -> {
        throw new IllegalStateException("settings went away");
    };

    /** How wide the story is on screen, from x 0. */
    private static final int WIDTH = 720;
    private static final float LEFT = 60f;
    private static final float MIDDLE = 360f;
    private static final float RIGHT = 660f;

    private ActivityController<Activity> controller;
    private final Object viewer = new Object();
    private final Stand stand = new Stand();

    /** The viewer as the stubs reach it: a video at [position] of [duration], and its two handlers. */
    static final class Stand implements StoryTaps.Story {
        final List<String> calls = new ArrayList<>();
        View showing;
        int position = 4_000;
        int duration = 15_000;

        @Override public View view(Object of) { return showing; }
        @Override public int position(Object of) { return position; }
        @Override public int duration(Object of) { return duration; }

        @Override public boolean seekTo(Object of, int positionMs) {
            calls.add("seek " + positionMs);
            position = positionMs;
            return true;
        }

        @Override public boolean pause(Object of, String reason) {
            calls.add("pause " + reason);
            return true;
        }

        @Override public boolean resume(Object of) {
            calls.add("resume");
            return true;
        }

        /** The stub calls the handler with nulls, and the handler asks the hook as it does for a tap. */
        @Override public boolean forward(Object of) {
            if (StoryTaps.keepsForwardTap(of, null, null)) calls.add("forward");
            return true;
        }

        @Override public boolean back(Object of) {
            if (StoryTaps.keepsBackTap(of, null, null)) calls.add("back");
            return true;
        }
    }

    @Before
    public void clean() {
        reset();
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        Activity activity = controller.get();
        FrameLayout container = new FrameLayout(activity);
        View story = new View(activity);
        container.addView(story, new FrameLayout.LayoutParams(WIDTH, 1280));
        activity.setContentView(container, new ViewGroup.LayoutParams(WIDTH, 1280));
        stand.showing = story;
        idle(0);
        StoryTaps.storyForTests(stand);
    }

    @After
    public void restore() {
        reset();
        controller.pause().stop().destroy();
    }

    private static void reset() {
        Settings.STOP_STORY_SIDE_TAPS.resetToDefault();
        Settings.STORY_MIDDLE_TAP_PAUSE.resetToDefault();
        Settings.STORY_DOUBLE_TAP_SKIP.resetToDefault();
        Settings.STORY_DOUBLE_TAP_SKIP_SECONDS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        StoryTaps.resetForTests();
        FeedDoubleTapSkip.resetForTests();
    }

    private static void idle(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    /** Moves the clock [ms] with nothing run, since the arrows' fade drives frames that move it further. */
    private static void later(long ms) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(ms));
    }

    /** A tap at screen x [x], through the handler Instagram's delegate picks for it: back on the left third, forward otherwise. */
    private boolean tap(float x) {
        return x < WIDTH / 3f ? StoryTaps.keepsBackTap(viewer, x, 640f) : StoryTaps.keepsForwardTap(viewer, x, 640f);
    }

    private static String report() {
        List<String> lines = HookStatus.report();
        StringBuilder all = new StringBuilder();
        for (String line : lines) all.append(line).append('\n');
        return all.toString();
    }

    /** Off to start: the tap moves the way Instagram has it, and the call is counted. */
    @Test
    public void offToStartLetsTheTapMove() {
        assertFalse(Settings.STOP_STORY_SIDE_TAPS.get());
        assertTrue(tap(RIGHT));
        assertTrue(tap(MIDDLE));
        assertTrue(tap(LEFT));
        assertTrue("Instagram's own move", StoryTaps.keepsForwardTap(viewer, null, null));
        String report = report();
        assertTrue(report, report.contains(FamilyNames.STORY_SWIPE_REPLY + ": invoked 4"));
        assertTrue("nothing paused or skipped: " + stand.calls, stand.calls.isEmpty());
    }

    /** On, every tap keeps the story, and a change applies at the next tap. */
    @Test
    public void onKeepsTheStory() {
        Settings.STOP_STORY_SIDE_TAPS.save(true);
        assertFalse(tap(RIGHT));
        assertFalse(tap(LEFT));
        assertFalse(tap(MIDDLE));
        Settings.STOP_STORY_SIDE_TAPS.save(false);
        assertTrue("a change applies at the next tap", tap(RIGHT));
    }

    /** Paused, a saved switch lets taps move until HushGram is back on. */
    @Test
    public void pausedLetsTheTapMove() {
        Settings.STOP_STORY_SIDE_TAPS.save(true);
        Settings.STORY_MIDDLE_TAP_PAUSE.save(true);
        Settings.STORY_DOUBLE_TAP_SKIP.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue(tap(RIGHT));
        assertTrue(tap(MIDDLE));
        assertTrue("the saved choice is kept", Settings.STOP_STORY_SIDE_TAPS.savedValue());
        assertTrue("nothing paused or held: " + stand.calls, stand.calls.isEmpty());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertFalse(tap(LEFT));
    }

    /** Before the settings are ready the switches can't be read, so the tap stays Instagram's. */
    @Test
    public void beforeTheSettingsAreReadyTheTapMoves() {
        Settings.STOP_STORY_SIDE_TAPS.save(true);
        Settings.STORY_MIDDLE_TAP_PAUSE.save(true);
        SettingsContextRule.withoutContext(() -> {
            assertTrue(tap(RIGHT));
            assertTrue(tap(MIDDLE));
        });
    }

    /** A switch that throws lets the tap move and says the hook threw. */
    @Test
    public void aThrowingSwitchLetsTheTapMoveAndIsReported() {
        assertTrue(StoryTaps.tapped(viewer, RIGHT, 1, THROWS));
        String missing = HookStatus.missing(FamilyNames.STORY_SWIPE_REPLY).toString();
        assertTrue(missing, missing.contains("'" + StoryTaps.TAP + "'"));
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }

    /** A tap in the middle pauses with a pause mark, the next plays on with a play mark, and side taps still move. */
    @Test
    public void aMiddleTapPausesAndTheNextPlaysOn() {
        Settings.STORY_MIDDLE_TAP_PAUSE.save(true);
        assertFalse("the story stays", tap(MIDDLE));
        assertEquals(List.of("pause " + StoryTaps.PAUSE_REASON), stand.calls);
        StoryTaps.Mark mark = StoryTaps.markForTests();
        assertNotNull("a pause mark shows", mark);
        assertTrue(mark.pause);
        assertTrue(report(), report().contains(StoryTaps.COUNT_PAUSES));

        stand.position += 3;
        assertFalse(tap(MIDDLE));
        assertEquals(List.of("pause " + StoryTaps.PAUSE_REASON, "resume"), stand.calls);
        assertFalse("a play mark shows", StoryTaps.markForTests().pause);
        idle(StoryTaps.MARK_MS);
        assertNull("the mark goes", StoryTaps.markForTests());

        assertTrue("a side tap still moves", tap(RIGHT));
    }

    /** A story played on some other way, a hold let go say, pauses again at the next tap in the middle. */
    @Test
    public void aStoryThatPlayedOnPausesAgain() {
        Settings.STORY_MIDDLE_TAP_PAUSE.save(true);
        assertFalse(tap(MIDDLE));
        stand.position += StoryTaps.STILL_MS * 4;
        assertFalse(tap(MIDDLE));
        assertEquals(List.of("pause " + StoryTaps.PAUSE_REASON, "pause " + StoryTaps.PAUSE_REASON), stand.calls);
        assertTrue(StoryTaps.markForTests().pause);
    }

    /** A double tap on the right of a video skips ahead by Skip length, flashes the arrows there and never moves the story. */
    @Test
    public void aDoubleTapOnTheRightSkipsAheadAndNeverMoves() {
        Settings.STORY_DOUBLE_TAP_SKIP.save(true);
        assertFalse("held", tap(RIGHT));
        idle(100);
        assertFalse(tap(RIGHT));
        assertEquals(List.of("pause " + StoryTaps.PAUSE_REASON, "seek 14000", "resume"), stand.calls);
        FeedDoubleTapSkip.Flash arrows = FeedDoubleTapSkip.flashForTests();
        assertNotNull(arrows);
        assertEquals(1, arrows.side);
        assertEquals(10, arrows.seconds);
        idle(StoryTaps.DOUBLE_TAP_MS * 3);
        assertFalse("no move after a double tap: " + stand.calls, stand.calls.contains("forward"));
        assertTrue(report(), report().contains(StoryTaps.COUNT_SKIPS));
    }

    /** Every quick tap after a double tap skips again, and a skip back stays inside the video. */
    @Test
    public void quickTapsKeepSkippingInsideTheVideo() {
        Settings.STORY_DOUBLE_TAP_SKIP.save(true);
        Settings.STORY_DOUBLE_TAP_SKIP_SECONDS.save(2);
        stand.position = 3_000;
        assertFalse(tap(LEFT));
        later(100);
        assertFalse(tap(LEFT));
        later(200);
        assertFalse(tap(LEFT));
        assertEquals(List.of("pause " + StoryTaps.PAUSE_REASON, "seek 1000", "resume",
                "pause " + StoryTaps.PAUSE_REASON, "seek 0", "resume"), stand.calls);
        assertEquals("the arrows add up", 4, FeedDoubleTapSkip.flashForTests().seconds);
        idle(StoryTaps.DOUBLE_TAP_MS * 3);
        assertFalse(stand.calls.contains("back"));
        assertEquals(0, StoryTaps.target(500, -1, 15_000, 2_000));
        assertEquals(14_999, StoryTaps.target(14_000, 1, 15_000, 10_000));
    }

    /** A single side tap on a video waits, then moves through the viewer's own handler, once. */
    @Test
    public void aSingleSideTapMovesOnceTheWaitIsOver() {
        Settings.STORY_DOUBLE_TAP_SKIP.save(true);
        assertFalse(tap(RIGHT));
        assertTrue("nothing yet", stand.calls.isEmpty());
        idle(StoryTaps.DOUBLE_TAP_MS);
        assertEquals(List.of("forward"), stand.calls);
        assertFalse(tap(LEFT));
        idle(StoryTaps.DOUBLE_TAP_MS);
        assertEquals(List.of("forward", "back"), stand.calls);
    }

    /** Taps on two sides are two single taps: the first moves before the second is held. */
    @Test
    public void aTapOnTheOtherSideLetsTheFirstGo() {
        Settings.STORY_DOUBLE_TAP_SKIP.save(true);
        assertFalse(tap(RIGHT));
        idle(100);
        assertFalse(tap(LEFT));
        assertEquals(List.of("forward"), stand.calls);
        idle(StoryTaps.DOUBLE_TAP_MS);
        assertEquals(List.of("forward", "back"), stand.calls);
    }

    /** A photo has nothing to skip, so its side taps move at once. */
    @Test
    public void aPhotoMovesAtOnce() {
        Settings.STORY_DOUBLE_TAP_SKIP.save(true);
        stand.duration = -1;
        assertTrue(tap(RIGHT));
        assertTrue(stand.calls.isEmpty());
    }

    /** With side taps stopped a held tap never moves, and a double tap still skips. */
    @Test
    public void stoppedSideTapsStillSkip() {
        Settings.STOP_STORY_SIDE_TAPS.save(true);
        Settings.STORY_DOUBLE_TAP_SKIP.save(true);
        assertFalse(tap(RIGHT));
        idle(StoryTaps.DOUBLE_TAP_MS * 2);
        assertTrue("kept: " + stand.calls, stand.calls.isEmpty());
        assertFalse(tap(RIGHT));
        idle(100);
        assertFalse(tap(RIGHT));
        assertTrue(stand.calls.toString(), stand.calls.contains("seek 14000"));
    }

    /** A story that ended while the tap was held isn't moved past as well. */
    @Test
    public void aStoryThatMovedOnMeanwhileIsntMovedAgain() {
        Settings.STORY_DOUBLE_TAP_SKIP.save(true);
        stand.position = 14_800;
        assertFalse(tap(RIGHT));
        stand.position = 0;
        stand.duration = 9_000;
        idle(StoryTaps.DOUBLE_TAP_MS);
        assertTrue(stand.calls.toString(), stand.calls.isEmpty());
    }

    /** A held tap lets go before a middle tap pauses, so the taps act in order. */
    @Test
    public void aMiddleTapLetsAHeldTapGoFirst() {
        Settings.STORY_DOUBLE_TAP_SKIP.save(true);
        Settings.STORY_MIDDLE_TAP_PAUSE.save(true);
        assertFalse(tap(RIGHT));
        assertFalse(tap(MIDDLE));
        assertEquals(List.of("forward", "pause " + StoryTaps.PAUSE_REASON), stand.calls);
    }

    /** The viewer going drops a held tap and the pause, so nothing moves a viewer that's gone. */
    @Test
    public void theViewerGoingDropsAHeldTap() {
        Settings.STORY_DOUBLE_TAP_SKIP.save(true);
        assertFalse(tap(RIGHT));
        StoryTaps.viewerPaused(viewer);
        idle(StoryTaps.DOUBLE_TAP_MS * 2);
        assertTrue(stand.calls.toString(), stand.calls.isEmpty());
    }

    /** A move the extension makes itself goes through the handler as Instagram's would. */
    @Test
    public void ownMovesGoThroughEvenWithSideTapsStopped() {
        Settings.STOP_STORY_SIDE_TAPS.save(true);
        assertTrue(StoryTaps.move(viewer, 1));
        assertTrue(StoryTaps.move(viewer, -1));
        assertEquals(List.of("forward", "back"), stand.calls);
        assertFalse("and a tap is still kept", tap(RIGHT));
    }
}
