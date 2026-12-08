/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.SeekBar;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * #1012: the seek bar, the middle tap's pause and a pinch could leave a video story paused until the
 * story was opened again. Instagram's resume asks its checks once and drops the request when one
 * holds, and nothing asks again. The stand-in here turns down as many resumes as a test asks for,
 * so the story stays where it was, as on the phone. Each sequence ends with the story playing unless
 * the user's last act paused it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class StoryStuckHoldTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private ActivityController<Activity> controller;
    private FrameLayout viewerView;
    private final Object viewer = new Object();
    private final Video video = new Video();

    /** The story's video, and the viewer's own pause and resume, as the patch's stubs reach them. */
    private final class Video implements StorySeekBar.Player, StoryTaps.Story {
        int duration = 15_000;
        /** Where the video stands while paused, or where it was when it last started playing. */
        int at = 3_000;
        /** When it last started playing, in uptime ms, or -1 while paused. */
        long since = -1;
        /** How many of the next resumes one of Instagram's checks turns down. */
        int turnDown;
        final List<String> calls = new ArrayList<>();

        boolean playing() {
            return since >= 0;
        }

        void play() {
            if (since < 0) since = SystemClock.uptimeMillis();
        }

        void stop() {
            at = position(viewer);
            since = -1;
        }

        @Override public View view(Object of) { return of == viewer ? viewerView : null; }
        @Override public int duration(Object of) { return duration; }

        @Override public int position(Object of) {
            return since < 0 ? at : (int) Math.min(duration, at + SystemClock.uptimeMillis() - since);
        }

        @Override public boolean seekTo(Object of, int positionMs) {
            calls.add("seek " + positionMs);
            at = positionMs;
            if (since >= 0) since = SystemClock.uptimeMillis();
            return true;
        }

        /** The viewer's pause, with the patch's call first thing in it. */
        @Override public boolean pause(Object of, String reason) {
            instagramPauses(reason);
            return true;
        }

        /** The viewer's resume: a check that holds drops it, once for each one asked for. */
        @Override public boolean resume(Object of) {
            calls.add("resume");
            if (turnDown > 0) {
                turnDown--;
                return true;
            }
            play();
            return true;
        }

        @Override public boolean forward(Object of) { return false; }
        @Override public boolean back(Object of) { return false; }
    }

    @Before
    public void prepare() {
        reset();
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        Activity activity = controller.get();
        int composerId = View.generateViewId();
        StorySeekBar.composerIdForTests(activity, composerId);
        viewerView = new FrameLayout(activity);
        View composer = new View(activity);
        composer.setId(composerId);
        viewerView.addView(composer, new FrameLayout.LayoutParams(720, 120, Gravity.BOTTOM));
        activity.setContentView(viewerView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        idle(0);
        StorySeekBar.playerForTests(video);
        StoryTaps.storyForTests(video);
        StoryStuckHold.fingersForTests(false);
        video.play();
    }

    @After
    public void restore() {
        reset();
        controller.pause().stop().destroy();
    }

    private static void reset() {
        StorySeekBar.resetForTests();
        StoryTaps.resetForTests();
        StoryStuckHold.resetForTests();
        StoryZoomPlay.reset();
        Settings.STORY_SEEK_BAR.resetToDefault();
        Settings.STORY_MIDDLE_TAP_PAUSE.resetToDefault();
        Settings.STORY_REEL_SHARE_PAUSE.resetToDefault();
        Settings.STORY_DOUBLE_TAP_SKIP.resetToDefault();
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    private static void idle(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    /** Long enough for any look at the story to have run its course. */
    private static void settle() {
        idle(StoryStuckHold.CHECK_MS * 4);
    }

    /** Instagram's own pause, which goes through the same viewer method as HushGram's. */
    private void instagramPauses(String reason) {
        StoryStuckHold.paused(viewer, reason);
        video.calls.add("pause " + reason);
        video.stop();
    }

    private void middleTap() {
        assertFalse("the tap stays on the story", StoryTaps.tapped(viewer, viewerView.getWidth() / 2f, 1, () -> false));
    }

    /** The bar over the story, once a tick has shown it and the frame has laid it out. */
    private SeekBar bar() {
        StorySeekBar.resumed(viewer);
        idle(StorySeekBar.TICK_MS);
        SeekBar bar = StorySeekBar.barForTests();
        assertNotNull("the story has a bar", bar);
        return bar;
    }

    private static void drag(SeekBar bar, int to) {
        SeekBar.OnSeekBarChangeListener listener = shadowOf(bar).getOnSeekBarChangeListener();
        listener.onStartTrackingTouch(bar);
        bar.setProgress(to);
        listener.onStopTrackingTouch(bar);
    }

    /** A pinch: the first finger's pause, the pinch's own, and its end's resume, turned down while a finger still counts as a drag. */
    private void stuckPinch() {
        StoryStuckHold.fingersForTests(true);
        instagramPauses("tapped");
        instagramPauses(StoryZoomPlay.PINCH);
        video.turnDown = 1;
        video.resume(viewer);
        StoryStuckHold.fingersForTests(false);
    }

    /** How many stories the diagnostic report says were played on after a stuck hold. */
    private static int stuck() {
        Matcher count = Pattern.compile(Pattern.quote(StoryStuckHold.COUNT) + " (\\d+)").matcher(String.join("\n", HookStatus.report()));
        return count.find() ? Integer.parseInt(count.group(1)) : 0;
    }

    private static MotionEvent touch(long down, long at, int action, float x, float y) {
        return MotionEvent.obtain(down, at, action, x, y, 0);
    }

    /**
     * Pause then seek: the middle tap paused the story, a drag lands near that spot, and the resume
     * at the drag's end is turned down. The story plays on, and the next middle tap pauses it.
     */
    @Test
    public void pauseThenSeekEndsPlaying() {
        Settings.STORY_SEEK_BAR.save(true);
        Settings.STORY_MIDDLE_TAP_PAUSE.save(true);
        SeekBar bar = bar();
        middleTap();
        assertFalse("the middle tap paused it", video.playing());
        video.turnDown = 1;
        // A place well inside the story: one within a look of its end is left for the story to end on its own.
        drag(bar, 6_000);
        assertEquals("[pause long_pressed, pause long_pressed, seek 6000, resume]", video.calls.toString());
        assertFalse("the drag's own resume was turned down", video.playing());

        settle();
        assertTrue("played on after the stuck hold", video.playing());
        assertEquals(1, stuck());
        middleTap();
        assertFalse("the next middle tap pauses it", video.playing());
        settle();
        assertFalse("and it stays paused", video.playing());
    }

    /** Seek then zoom: a pinch after a seek, whose end's resume is turned down, plays on once the fingers lift. */
    @Test
    public void seekThenZoomEndsPlayingOnceTheFingersLift() {
        Settings.STORY_SEEK_BAR.save(true);
        drag(bar(), 9_000);
        assertTrue("the seek played on", video.playing());

        StoryStuckHold.fingersForTests(true);
        instagramPauses("tapped");
        instagramPauses(StoryZoomPlay.PINCH);
        video.turnDown = 1;
        video.resume(viewer);
        settle();
        assertFalse("nothing plays the story under the fingers", video.playing());
        assertEquals(0, stuck());

        StoryStuckHold.fingersForTests(false);
        settle();
        assertTrue("played on after the fingers lifted", video.playing());
        assertEquals(1, stuck());
    }

    /**
     * Keep stories playing while zooming on (#1012): the pinch's own pause is skipped and the viewer's
     * resume runs in its place. When one of Instagram's checks turns that resume down, the story
     * plays on once the fingers lift, instead of staying on its first finger's pause for good.
     */
    @Test
    public void aKeptPinchTurnedDownPlaysOnOnceTheFingersLift() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        StorySeekBar.resumed(viewer);
        StoryStuckHold.fingersForTests(true);
        instagramPauses("tapped");
        assertTrue("the pinch is kept playing", StoryZoomPlay.keepPlaying());
        video.turnDown = 1;
        video.resume(viewer);
        StoryZoomPlay.pinchResumed();
        settle();
        assertFalse("nothing plays the story under the fingers", video.playing());
        assertEquals(0, stuck());

        StoryStuckHold.fingersForTests(false);
        settle();
        assertTrue("played on after the fingers lifted", video.playing());
        assertEquals(1, stuck());
    }

    /** A kept pinch whose resume plays the story is left alone, and a pause after it holds. */
    @Test
    public void aKeptPinchThatPlaysOnIsLeftAlone() {
        Settings.KEEP_STORIES_PLAYING_ON_ZOOM.save(true);
        Settings.STORY_MIDDLE_TAP_PAUSE.save(true);
        StorySeekBar.resumed(viewer);
        StoryStuckHold.fingersForTests(true);
        instagramPauses("tapped");
        assertTrue(StoryZoomPlay.keepPlaying());
        video.resume(viewer);
        StoryZoomPlay.pinchResumed();
        StoryStuckHold.fingersForTests(false);
        settle();
        assertTrue(video.playing());
        assertEquals("[pause tapped, resume]", video.calls.toString());
        assertEquals(0, stuck());

        middleTap();
        settle();
        assertFalse("the user's pause holds", video.playing());
    }

    /** With every story switch off a kept pinch can't happen, and nothing is armed. */
    @Test
    public void withTheSwitchesOffNothingLooksAfterAPinch() {
        StorySeekBar.resumed(viewer);
        StoryStuckHold.fingersForTests(true);
        instagramPauses("tapped");
        assertFalse(StoryZoomPlay.keepPlaying());
        StoryStuckHold.pinchKept();
        video.turnDown = 1;
        video.resume(viewer);
        StoryStuckHold.fingersForTests(false);
        settle();
        assertFalse(video.playing());
        assertEquals(0, stuck());
    }

    /** Zoom then pause: a stuck pinch plays on, and a middle tap pause after it stays paused. */
    @Test
    public void zoomThenPauseStaysPaused() {
        Settings.STORY_MIDDLE_TAP_PAUSE.save(true);
        StorySeekBar.resumed(viewer);
        stuckPinch();
        settle();
        assertTrue("the pinch played on", video.playing());
        assertEquals(1, stuck());

        middleTap();
        settle();
        assertFalse("the user's pause holds", video.playing());
        assertEquals(1, stuck());
    }

    /**
     * Tap a shared reel to pause plays on with the middle tap's resume, so with only that switch on a
     * play on one of Instagram's checks turned down is still looked at and plays (#1067).
     */
    @Test
    public void aSharedReelTapsTurnedDownPlayOnEndsPlaying() {
        Settings.STORY_REEL_SHARE_PAUSE.save(true);
        StorySeekBar.resumed(viewer);
        assertTrue(StoryTaps.reelShareTapped(viewer));
        assertFalse("the tap paused it", video.playing());
        video.turnDown = 1;
        assertTrue(StoryTaps.reelShareTapped(viewer));
        assertFalse("the play on was turned down", video.playing());

        settle();
        assertTrue("played on after the stuck hold", video.playing());
        assertEquals(1, stuck());
    }

    /** A pause right after a stuck pinch, before anything looked, is the user's: the story stays paused. */
    @Test
    public void aPauseBeforeTheLookKeepsTheStoryPaused() {
        Settings.STORY_MIDDLE_TAP_PAUSE.save(true);
        StorySeekBar.resumed(viewer);
        stuckPinch();
        middleTap();
        settle();
        assertFalse(video.playing());
        assertEquals(0, stuck());
    }

    /** A drag the story's pager takes over gets a cancel, whose resume lands while the pager is still paging. */
    @Test
    public void aDragCancelledMidwayEndsPlaying() {
        Settings.STORY_SEEK_BAR.save(true);
        SeekBar bar = bar();
        idle(16);
        assertTrue("the bar is laid out", bar.getWidth() > 0);
        float y = bar.getHeight() / 2f;
        long down = SystemClock.uptimeMillis();
        bar.dispatchTouchEvent(touch(down, down, MotionEvent.ACTION_DOWN, bar.getWidth() / 2f, y));
        assertFalse("the drag paused it", video.playing());
        bar.dispatchTouchEvent(touch(down, down + 40, MotionEvent.ACTION_MOVE, bar.getWidth() * 0.7f, y));
        video.turnDown = 1;
        bar.dispatchTouchEvent(touch(down, down + 80, MotionEvent.ACTION_CANCEL, bar.getWidth() * 0.7f, y));
        assertTrue(video.calls.toString(), video.calls.contains("resume"));
        assertFalse("the cancel's resume was turned down", video.playing());

        settle();
        assertTrue("played on after the stuck hold", video.playing());
        assertEquals(1, stuck());
    }

    /**
     * The story changing mid-drag: the next story isn't moved to where the old one was dragged, and it
     * plays even when the drag's end resume is turned down.
     */
    @Test
    public void theStoryChangingMidDragEndsPlaying() {
        Settings.STORY_SEEK_BAR.save(true);
        SeekBar bar = bar();
        SeekBar.OnSeekBarChangeListener listener = shadowOf(bar).getOnSeekBarChangeListener();
        listener.onStartTrackingTouch(bar);
        bar.setProgress(12_000);
        video.duration = 8_000;
        video.at = 0;
        video.since = -1;
        video.turnDown = 1;
        listener.onStopTrackingTouch(bar);
        assertFalse(video.calls.toString(), video.calls.contains("seek 12000"));

        settle();
        assertTrue("the new story plays", video.playing());
        assertEquals(1, stuck());
    }

    /** A story that plays on by itself is never resumed again, and nothing is counted. */
    @Test
    public void aStoryThatPlaysOnIsLeftAlone() {
        Settings.STORY_SEEK_BAR.save(true);
        drag(bar(), 9_000);
        settle();
        assertTrue(video.playing());
        assertEquals("one resume, the drag's", 1, video.calls.stream().filter("resume"::equals).count());
        assertEquals(0, stuck());
    }

    /** With every story switch off, Instagram's own pinch is left as Instagram has it. */
    @Test
    public void withTheSwitchesOffAPinchIsLeftAlone() {
        StorySeekBar.resumed(viewer);
        stuckPinch();
        settle();
        assertFalse(video.playing());
        assertEquals(0, stuck());
    }

    /** A viewer that went away is never resumed. */
    @Test
    public void aViewerThatWentAwayIsLeftAlone() {
        Settings.STORY_SEEK_BAR.save(true);
        StorySeekBar.resumed(viewer);
        stuckPinch();
        StorySeekBar.paused(viewer);
        settle();
        assertFalse(video.playing());
        assertEquals(0, stuck());
    }
}
