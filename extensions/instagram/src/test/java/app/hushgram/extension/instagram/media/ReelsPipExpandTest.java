/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.util.Collections;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Keep reels playing out of the window (#1089): as Instagram's reels window opens full screen
 * again, the reel behind it plays on when the window's video played, and stays as Instagram leaves
 * it otherwise. Driven through the release, pause and start hooks and the activity's own lifecycle.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelsPipExpandTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final Object reel = new Object();
    private final Object window = new Object();
    private SettingsPauseForTests.Players players;
    private ActivityController<Screen> controller;
    private Screen screen;

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        players = SettingsPauseForTests.install();
        ReelsPipButtons.resetForTests();
        BackgroundPlay.interactiveForTests = true;
        BackgroundPlay.watch(RuntimeEnvironment.getApplication());
        Settings.REELS_PIP_KEEP_PLAYING.save(true);
        controller = Robolectric.buildActivity(Screen.class).setup();
        screen = controller.get();
    }

    @After
    public void restore() {
        ReelsPipButtons.resetForTests();
        SettingsPauseForTests.forget();
        Settings.REELS_PIP_KEEP_PLAYING.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** The window's video plays as you open it full screen: the reel behind it plays on. */
    @Test
    public void theReelPlaysOnAsTheWindowOpensFullScreen() {
        intoTheWindow();

        expand();

        assertTrue("the reel plays on", players.isPlaying(reel));
        assertEquals(Collections.singletonList(reel), players.played);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(ReelsPipExpand.COUNT_PLAYED + " 1"));
    }

    /** Off to start: the reel stays paused as Instagram leaves it. */
    @Test
    public void offLeavesItAsInstagramDoes() {
        Settings.REELS_PIP_KEEP_PLAYING.resetToDefault();
        intoTheWindow();

        expand();

        assertFalse(players.isPlaying(reel));
        assertTrue(players.played.isEmpty());
    }

    /** HushGram paused leaves it as Instagram does too. */
    @Test
    public void pausedLeavesItAsInstagramDoes() {
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        intoTheWindow();

        expand();

        assertTrue(players.played.isEmpty());
    }

    /** A video paused from the window's Pause button stays paused. */
    @Test
    public void pausedInTheWindowStaysPaused() {
        intoTheWindow();
        ReelsPipButtons.pauseTapped();
        assertFalse(players.isPlaying(window));

        expand();

        assertFalse(players.isPlaying(reel));
        assertTrue(players.played.isEmpty());
    }

    /** A window paused for another app's sound stays paused too. */
    @Test
    public void pausedForAnotherAppsSoundStaysPaused() {
        intoTheWindow();
        BackgroundPlay.hold(window, "pip_audio_focus_loss");
        players.stop(window);

        expand();

        assertTrue(players.played.isEmpty());
    }

    /** Instagram pausing the window's video itself on the way out still counts as playing. */
    @Test
    public void instagramsOwnPauseOnTheWayOutStillCounts() {
        intoTheWindow();
        players.pause(window);

        expand();

        assertTrue(players.isPlaying(reel));
    }

    /** A window closed with its X: Instagram never comes back full screen, and nothing plays. */
    @Test
    public void aClosedWindowPlaysNothing() {
        intoTheWindow();

        BackgroundPlay.releasing(window, ReelsPipExpand.EXIT_REASON);
        players.stop(window);
        screen.pip = false;
        controller.stop();
        idleFor(ReelsPipExpand.LAST_CHECK_MS);

        assertTrue(players.played.isEmpty());
    }

    /** You pause the reel yourself in the first moments back: it stays paused. */
    @Test
    public void yourOwnPauseRightAfterStays() {
        intoTheWindow();
        BackgroundPlay.releasing(window, ReelsPipExpand.EXIT_REASON);
        players.stop(window);
        screen.pip = false;
        controller.resume();
        idleFor(ReelsPipExpand.CHECKS_MS[0]);
        assertTrue(players.isPlaying(reel));

        BackgroundPlay.hold(reel, "single_tap_paused");
        players.stop(reel);
        idleFor(ReelsPipExpand.LAST_CHECK_MS);

        assertFalse("your pause stays", players.isPlaying(reel));
        assertEquals(1, players.played.size());
    }

    /** Instagram pausing the reel again as it settles: it plays on once more. */
    @Test
    public void instagramsLaterPauseIsPlayedThrough() {
        intoTheWindow();
        BackgroundPlay.releasing(window, ReelsPipExpand.EXIT_REASON);
        players.stop(window);
        screen.pip = false;
        controller.resume();
        idleFor(ReelsPipExpand.CHECKS_MS[0]);

        players.pause(reel);
        idleFor(ReelsPipExpand.LAST_CHECK_MS);

        assertTrue(players.isPlaying(reel));
    }

    /** After the window's Next went to another reel, the reel behind is the old one: nothing plays. */
    @Test
    public void afterNextInTheWindowNothingPlays() {
        intoTheWindow();
        assertEquals(0, ReelsPipStills.skip(new Intent(ReelsPipStills.ACTION_NEXT)));

        expand();

        assertTrue(players.played.isEmpty());

        // The next window starts afresh.
        players.start(reel);
        intoTheWindow();
        expand();
        assertTrue(players.isPlaying(reel));
    }

    /** A reel behind the window that Instagram let go isn't played, nor one already playing again. */
    @Test
    public void aReleasedOrPlayingReelIsLeftAlone() {
        intoTheWindow();
        BackgroundPlay.releasing(reel, "fragment_destroyed");

        expand();

        assertTrue(players.played.isEmpty());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(ReelsPipExpand.COUNT_NONE + " 1"));

        intoTheWindow();
        BackgroundPlay.releasing(window, ReelsPipExpand.EXIT_REASON);
        players.stop(window);
        screen.pip = false;
        controller.resume();
        players.start(reel);
        idleFor(ReelsPipExpand.LAST_CHECK_MS);
        assertTrue("Instagram played it itself", players.isPlaying(reel));
        assertTrue("so no play of ours", players.played.isEmpty());
    }

    /** The viewer's reel plays, Instagram's screen goes into its window, and the window's player starts. */
    private void intoTheWindow() {
        if (!players.isPlaying(reel)) players.start(reel);
        screen.pip = true;
        controller.pause();
        players.pause(reel);
        players.start(window);
    }

    /** The window's expand arrow: Instagram lets the window's player go and resumes its screen. */
    private void expand() {
        BackgroundPlay.releasing(window, ReelsPipExpand.EXIT_REASON);
        players.stop(window);
        screen.pip = false;
        controller.resume();
        idleFor(ReelsPipExpand.LAST_CHECK_MS);
    }

    private static void idleFor(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    /** A screen the test can put in picture in picture. */
    public static final class Screen extends Activity {
        boolean pip;

        @Override
        public boolean isInPictureInPictureMode() {
            return pip;
        }
    }
}
