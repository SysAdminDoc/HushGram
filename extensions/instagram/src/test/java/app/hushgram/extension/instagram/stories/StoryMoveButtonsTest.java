/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.Gravity;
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

import java.time.Duration;
import java.util.List;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Previous and next story buttons (#887): with the switch on, the viewer coming on screen puts a
 * button on each edge of its story, a tap moves the story through the viewer's own handler even with
 * side taps stopped, and the viewer going takes them off. Off or paused, no buttons.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class StoryMoveButtonsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private ActivityController<Activity> controller;
    private FrameLayout container;
    private View story;
    private final Object viewer = new Object();
    private final StoryTapsTest.Stand stand = new StoryTapsTest.Stand();

    @Before
    public void prepare() {
        reset();
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        Activity activity = controller.get();
        container = new FrameLayout(activity);
        story = new View(activity);
        container.addView(story, new FrameLayout.LayoutParams(720, 1280));
        activity.setContentView(container, new ViewGroup.LayoutParams(720, 1280));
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
        Settings.STORY_MOVE_BUTTONS.resetToDefault();
        Settings.STOP_STORY_SIDE_TAPS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        StoryMoveButtons.resetForTests();
        StoryTaps.resetForTests();
    }

    private static void idle(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    /** Off to start, the viewer coming on screen adds nothing. */
    @Test
    public void offToStartAddsNoButtons() {
        StoryTaps.viewerResumed(viewer);
        assertNull(StoryMoveButtons.buttonForTests(-1));
        assertNull(StoryMoveButtons.buttonForTests(1));
        assertEquals(1, container.getChildCount());
    }

    /** On, a button goes on each edge, halfway down, and both come off when the viewer goes. */
    @Test
    public void onPutsAButtonOnEachEdgeUntilTheViewerGoes() {
        Settings.STORY_MOVE_BUTTONS.save(true);
        StoryTaps.viewerResumed(viewer);
        StoryMoveButtons.Button back = StoryMoveButtons.buttonForTests(-1);
        StoryMoveButtons.Button forward = StoryMoveButtons.buttonForTests(1);
        assertNotNull(back);
        assertNotNull(forward);
        assertSame(container, back.getParent());
        assertEquals(Gravity.CENTER_VERTICAL | Gravity.LEFT, ((FrameLayout.LayoutParams) back.getLayoutParams()).gravity);
        assertEquals(Gravity.CENTER_VERTICAL | Gravity.RIGHT, ((FrameLayout.LayoutParams) forward.getLayoutParams()).gravity);
        assertEquals("Previous story", back.getContentDescription().toString());
        assertEquals("Next story", forward.getContentDescription().toString());

        StoryTaps.viewerResumed(viewer);
        assertEquals("a second resume adds no more", 3, container.getChildCount());

        StoryTaps.viewerPaused(viewer);
        assertNull(StoryMoveButtons.buttonForTests(-1));
        assertEquals(1, container.getChildCount());
    }

    /** A tap on either button moves the story that way, with side taps stopped too. */
    @Test
    public void aButtonMovesTheStoryWithSideTapsStopped() {
        Settings.STORY_MOVE_BUTTONS.save(true);
        Settings.STOP_STORY_SIDE_TAPS.save(true);
        StoryTaps.viewerResumed(viewer);
        assertTrue(StoryMoveButtons.buttonForTests(1).performClick());
        assertTrue(StoryMoveButtons.buttonForTests(-1).performClick());
        assertEquals(List.of("forward", "back"), stand.calls);
    }

    /** A viewer without its view yet gets one more look a moment later. */
    @Test
    public void aViewerWithoutAViewYetGetsAnotherLook() {
        Settings.STORY_MOVE_BUTTONS.save(true);
        stand.showing = null;
        StoryTaps.viewerResumed(viewer);
        assertNull(StoryMoveButtons.buttonForTests(1));
        stand.showing = story;
        idle(StoryMoveButtons.RETRY_MS);
        assertNotNull(StoryMoveButtons.buttonForTests(1));
    }

    /** Paused, a saved switch adds no buttons. */
    @Test
    public void pausedAddsNoButtons() {
        Settings.STORY_MOVE_BUTTONS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        StoryTaps.viewerResumed(viewer);
        assertNull(StoryMoveButtons.buttonForTests(1));
    }
}
