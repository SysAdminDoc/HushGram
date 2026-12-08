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

import androidx.annotation.Nullable;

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

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * What the shared reel tap hook answers (#1067): off to start the reel opens, on a tap pauses the
 * story with the pause mark and the next plays it on, the same pause a tap in the middle makes, and a
 * paused HushGram, settings not read yet, a controller off the story viewer, a player the stubs can't
 * reach or anything thrown opens the reel the way Instagram has it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class StoryReelShareTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final int WIDTH = 720;
    private static final float MIDDLE = 360f;

    private ActivityController<Activity> controller;
    /** The story's sticker controller, as the patch hands it over. */
    private final Object sticker = new Object();
    private final Object viewer = new Object();
    private final StoryTapsTest.Stand stand = new StoryTapsTest.Stand();
    private final Kept kept = new Kept();

    /** The controller's fragment as the stubs reach it: [fragment], and whether it's the story viewer. */
    private static final class Kept implements StoryReelShare.Reel {
        Object fragment;
        boolean story = true;
        RuntimeException failure;

        @Override public Object viewer(Object of) {
            if (failure != null) throw failure;
            return fragment;
        }

        @Override public boolean isStoryViewer(@Nullable Object of) {
            return story && of != null;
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
        kept.fragment = viewer;
        StoryReelShare.reelForTests(kept);
    }

    @After
    public void restore() {
        reset();
        controller.pause().stop().destroy();
    }

    private static void reset() {
        Settings.STORY_REEL_SHARE_PAUSE.resetToDefault();
        Settings.STORY_MIDDLE_TAP_PAUSE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        StoryTaps.resetForTests();
        StoryReelShare.reelForTests(null);
    }

    private static void idle(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    private static String report() {
        StringBuilder all = new StringBuilder();
        for (String line : HookStatus.report()) all.append(line).append('\n');
        return all.toString();
    }

    /** Off to start: the reel opens, nothing pauses, and the call is counted. */
    @Test
    public void offToStartTheReelOpens() {
        assertFalse(Settings.STORY_REEL_SHARE_PAUSE.get());
        assertFalse("the reel opens", StoryReelShare.pausesInstead(sticker));
        assertTrue("nothing paused: " + stand.calls, stand.calls.isEmpty());
        assertNull(StoryTaps.markForTests());
        assertTrue(report(), report().contains(FamilyNames.STORY_SWIPE_REPLY + ": invoked 1"));
    }

    /** On, a tap on the shared reel pauses the story with a pause mark, the next plays it on, and a change applies at the next tap. */
    @Test
    public void onATapPausesTheStoryAndTheNextPlaysOn() {
        Settings.STORY_REEL_SHARE_PAUSE.save(true);
        assertTrue("the reel stays closed", StoryReelShare.pausesInstead(sticker));
        assertEquals(List.of("pause " + StoryTaps.PAUSE_REASON), stand.calls);
        StoryTaps.Mark mark = StoryTaps.markForTests();
        assertNotNull("a pause mark shows", mark);
        assertTrue(mark.pause);
        assertTrue(report(), report().contains(StoryTaps.COUNT_PAUSES));

        stand.position += 3;
        assertTrue(StoryReelShare.pausesInstead(sticker));
        assertEquals(List.of("pause " + StoryTaps.PAUSE_REASON, "resume"), stand.calls);
        assertFalse("a play mark shows", StoryTaps.markForTests().pause);

        Settings.STORY_REEL_SHARE_PAUSE.save(false);
        assertFalse("a change applies at the next tap", StoryReelShare.pausesInstead(sticker));
        assertEquals(2, stand.calls.size());
    }

    /** The shared reel and the middle of the story pause the same way, so a tap on either plays on what the other paused. */
    @Test
    public void aTapInTheMiddlePlaysOnWhatTheReelPaused() {
        Settings.STORY_REEL_SHARE_PAUSE.save(true);
        Settings.STORY_MIDDLE_TAP_PAUSE.save(true);
        assertTrue(StoryReelShare.pausesInstead(sticker));
        stand.position += 3;
        assertFalse("the story stays", StoryTaps.keepsForwardTap(viewer, MIDDLE, 640f));
        assertEquals(List.of("pause " + StoryTaps.PAUSE_REASON, "resume"), stand.calls);
        stand.position += 3;
        assertFalse(StoryTaps.keepsForwardTap(viewer, MIDDLE, 640f));
        assertTrue(StoryReelShare.pausesInstead(sticker));
        assertEquals(List.of("pause " + StoryTaps.PAUSE_REASON, "resume", "pause " + StoryTaps.PAUSE_REASON, "resume"), stand.calls);
    }

    /** Paused, a saved switch lets the reel open until HushGram is back on. */
    @Test
    public void pausedTheReelOpens() {
        Settings.STORY_REEL_SHARE_PAUSE.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(StoryReelShare.pausesInstead(sticker));
        assertTrue("the saved choice is kept", Settings.STORY_REEL_SHARE_PAUSE.savedValue());
        assertTrue("nothing paused: " + stand.calls, stand.calls.isEmpty());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertTrue(StoryReelShare.pausesInstead(sticker));
    }

    /** Before the settings are ready the switch can't be read, so the reel opens. */
    @Test
    public void beforeTheSettingsAreReadyTheReelOpens() {
        Settings.STORY_REEL_SHARE_PAUSE.save(true);
        SettingsContextRule.withoutContext(() -> assertFalse(StoryReelShare.pausesInstead(sticker)));
        assertTrue(stand.calls.isEmpty());
    }

    /** A controller whose fragment is gone, or isn't the story viewer, or no controller at all, opens the reel. */
    @Test
    public void offTheStoryViewerTheReelOpens() {
        Settings.STORY_REEL_SHARE_PAUSE.save(true);
        assertFalse("no controller", StoryReelShare.pausesInstead(null));
        kept.story = false;
        assertFalse("another fragment", StoryReelShare.pausesInstead(sticker));
        kept.story = true;
        kept.fragment = null;
        assertFalse("the fragment is gone", StoryReelShare.pausesInstead(sticker));
        assertTrue("nothing paused: " + stand.calls, stand.calls.isEmpty());
    }

    /** Without Seek bar on stories' player stubs nothing can pause, so the reel opens. */
    @Test
    public void aPlayerThatCantPauseLetsTheReelOpen() {
        Settings.STORY_REEL_SHARE_PAUSE.save(true);
        StoryTaps.storyForTests(new StoryTaps.Story() {
            @Override public View view(Object of) { return stand.showing; }
            @Override public int position(Object of) { return StorySeekReader.NOT_PATCHED; }
            @Override public int duration(Object of) { return StorySeekReader.NOT_PATCHED; }
            @Override public boolean seekTo(Object of, int positionMs) { return false; }
            @Override public boolean pause(Object of, String reason) { return false; }
            @Override public boolean resume(Object of) { return false; }
            @Override public boolean forward(Object of) { return false; }
            @Override public boolean back(Object of) { return false; }
        });
        assertFalse(StoryReelShare.pausesInstead(sticker));
        assertNull("no mark", StoryTaps.markForTests());
    }

    /** A stub that throws lets the reel open and says the hook threw. */
    @Test
    public void aThrowingStubLetsTheReelOpenAndIsReported() {
        Settings.STORY_REEL_SHARE_PAUSE.save(true);
        kept.failure = new IllegalStateException("the verifier took the stub");
        assertFalse(StoryReelShare.pausesInstead(sticker));
        String missing = HookStatus.missing(FamilyNames.STORY_SWIPE_REPLY).toString();
        assertTrue(missing, missing.contains("'" + StoryReelShare.TAP + "'"));
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }
}
