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
import android.graphics.Bitmap;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;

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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Keep playing in the background: which pauses are held, and what ends a session (#497). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class BackgroundPlayTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final Object player = new Object();
    private final Object other = new Object();
    private final Object third = new Object();
    private final Players players = new Players();
    private ActivityController<Screen> controller;
    private Screen screen;

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.KEEP_PLAYING_IN_BACKGROUND.save(true);
        HookStatus.clear();
        BackgroundPlay.resetForTests();
        BackgroundPlay.serviceForTests = true;
        BackgroundPlay.controlForTests = players;
        controller = Robolectric.buildActivity(Screen.class).setup();
        screen = controller.get();
    }

    @After
    public void restore() {
        BackgroundPlay.resetForTests();
        Settings.KEEP_PLAYING_IN_BACKGROUND.resetToDefault();
        Settings.KEEP_WINDOW_PLAYING_SCREEN_OFF.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** Leaving with a video playing with sound holds that player's pause and stop, and no other's. */
    @Test
    public void leavingHoldsTheAudiblePlayer() {
        playing(player, 1f);
        assertFalse("nothing is held before you leave", BackgroundPlay.hold(player, "fragment_paused"));

        BackgroundPlay.leaving(screen);

        assertEquals(BackgroundPlay.Phase.LEAVING, BackgroundPlay.phase());
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        assertTrue("a stop is held too", BackgroundPlay.hold(player, null));
        assertFalse(BackgroundPlay.hold(other, "fragment_paused"));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(FamilyNames.BACKGROUND_PLAY));
    }

    /** The newest player playing with sound is the one kept; a muted one never is. */
    @Test
    public void theMutedVideoIsPassedOver() {
        playing(other, 1f);
        playing(player, 0f);

        BackgroundPlay.leaving(screen);

        assertTrue(BackgroundPlay.hold(other, "fragment_paused"));
        assertFalse(BackgroundPlay.hold(player, "fragment_paused"));
    }

    /** Leaving with only muted or paused videos keeps nothing. */
    @Test
    public void silenceKeepsNothing() {
        playing(player, 0f);
        BackgroundPlay.started(other);

        BackgroundPlay.leaving(screen);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
    }

    /** With no volume seen yet, the phone's music stream says whether it has sound. */
    @Test
    public void noVolumeYetAsksTheAudioManager() {
        BackgroundPlay.started(player);
        players.playing.add(player);
        BackgroundPlay.musicActiveForTests = false;
        BackgroundPlay.leaving(screen);
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());

        BackgroundPlay.musicActiveForTests = true;
        BackgroundPlay.leaving(screen);
        assertEquals(BackgroundPlay.Phase.LEAVING, BackgroundPlay.phase());
    }

    /** Off, leaving keeps nothing, and turning it off mid-session lets the next pause through. */
    @Test
    public void offKeepsNothing() {
        playing(player, 1f);
        Settings.KEEP_PLAYING_IN_BACKGROUND.save(false);
        BackgroundPlay.leaving(screen);
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());

        Settings.KEEP_PLAYING_IN_BACKGROUND.save(true);
        BackgroundPlay.leaving(screen);
        Settings.KEEP_PLAYING_IN_BACKGROUND.save(false);

        assertFalse(BackgroundPlay.hold(player, "fragment_paused"));
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
    }

    /** Turned off while the video plays on in the background, Instagram's next pause goes through. */
    @Test
    public void offInTheBackgroundLetsThePauseThrough() {
        background(player);

        Settings.KEEP_PLAYING_IN_BACKGROUND.save(false);

        assertFalse(BackgroundPlay.hold(player, "fragment_paused"));
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertTrue("the pause is Instagram's own, not the extension's", players.calls.isEmpty());
    }

    /** Picture in picture is Instagram's own way of playing on: no session starts, and one under way ends. */
    @Test
    public void pictureInPictureEndsIt() {
        playing(player, 1f);
        screen.pip = true;
        BackgroundPlay.leaving(screen);
        assertEquals("nothing is held leaving into picture in picture", BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());

        screen.pip = false;
        leaveWith(player);
        screen.pip = true;
        assertFalse("the pause on the way into picture in picture goes through", BackgroundPlay.hold(player, "fragment_paused"));
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());

        screen.pip = false;
        leaveWith(player);
        screen.pip = true;
        BackgroundPlay.stopped(screen);
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(0, BackgroundPlay.serviceStartsForTests);

        screen.pip = false;
        BackgroundPlay.resumed(screen);
        leaveWith(player);
        BackgroundPlay.paused(screen);
        screen.pip = true;
        BackgroundPlay.watchdog(screen);
        assertEquals("the watchdog drops a leave that went to picture in picture", BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertTrue("picture in picture keeps playing, so nothing is paused", players.calls.isEmpty());
    }

    /** A pause for the audio focus (a call, another app's sound) always goes through. */
    @Test
    public void anAudioFocusPauseGoesThrough() {
        leaveWith(player);

        assertFalse(BackgroundPlay.hold(player, "audio_focus_loss"));
        assertFalse(BackgroundPlay.hold(player, "AUDIO_FOCUS_LOSS_TRANSIENT"));
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
    }

    /** In the background, a call's focus pause leaves the notification up as paused, and Play picks it up again. */
    @Test
    public void anAudioFocusPauseInTheBackgroundStaysPaused() {
        background(player);

        assertFalse(BackgroundPlay.hold(player, "audio_focus_loss"));
        players.playing.remove(player);

        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
        assertTrue(BackgroundPlay.active());
        assertFalse(BackgroundPlay.heldPlaying());
        BackgroundPlay.playFromNotification();
        assertTrue(BackgroundPlay.heldPlaying());
    }

    /** The screen stopping with the video still going starts the notification's service. */
    @Test
    public void theScreenStoppingStartsTheService() {
        leaveWith(player);

        BackgroundPlay.stopped(screen);

        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
        assertEquals(1, BackgroundPlay.serviceStartsForTests);
        assertTrue(BackgroundPlay.active());
        assertTrue(BackgroundPlay.heldPlaying());
    }

    /** A video Instagram stopped some other way as it left (or muted) gets no service. */
    @Test
    public void aVideoStoppedOrMutedOnTheWayOutEndsIt() {
        leaveWith(player);
        players.playing.remove(player);
        BackgroundPlay.stopped(screen);
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());

        leaveWith(player);
        BackgroundPlay.volume(player, 0f);
        BackgroundPlay.stopped(screen);
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(0, BackgroundPlay.serviceStartsForTests);
        assertEquals("the muted video is paused, not left running silent", List.of("pause"), players.calls);
    }

    /** Another screen of the app stopping changes nothing. */
    @Test
    public void onlyTheVideosScreenCounts() {
        leaveWith(player);

        BackgroundPlay.stopped(Robolectric.buildActivity(Activity.class).setup().get());

        assertEquals(BackgroundPlay.Phase.LEAVING, BackgroundPlay.phase());
        assertEquals(0, BackgroundPlay.serviceStartsForTests);
    }

    /** Coming back to the same screen ends the session with the video still playing. */
    @Test
    public void comingBackLeavesItPlaying() {
        background(player);

        BackgroundPlay.resumed(screen);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertTrue(players.calls.isEmpty());
        assertTrue(players.playing.contains(player));
    }

    /** Another Instagram screen opening over the video pauses it, as Instagram meant to. */
    @Test
    public void anotherScreenPausesIt() {
        background(player);

        BackgroundPlay.resumed(Robolectric.buildActivity(Activity.class).setup().get());

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(List.of("pause"), players.calls);
        assertEquals("the extension's own pause isn't held", List.of(false), players.heldOwnPause);
    }

    /**
     * The Reels viewer releasing the held player as its fragment stops keeps it playing; another
     * player's release goes through. Stop in the notification then pauses it and lets the release
     * through with Instagram's own reason, which isn't held a second time.
     */
    @Test
    public void aHeldReleaseGoesThroughWhenTheSessionEnds() {
        background(player);
        assertFalse("another player's release goes through", BackgroundPlay.releasing(other, "fragment_stopped"));
        assertTrue(BackgroundPlay.releasing(player, "fragment_stopped"));
        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
        assertTrue("a held release leaves the video playing", players.calls.isEmpty());
        assertTrue(players.playing.contains(player));

        BackgroundPlay.stopFromNotification();

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(List.of("pause", "release fragment_stopped"), players.calls);
        assertEquals("the extension's own release isn't held", List.of(false), players.heldOwnRelease);
    }

    /**
     * Coming back to Instagram after a held release lets it through as the screen starts, before
     * its fragments start their players again, and leaves the video unpaused. A screen starting
     * with no release held, or another screen, changes nothing.
     */
    @Test
    public void comingBackLetsAHeldReleaseThrough() {
        background(player);
        BackgroundPlay.restarted(screen);
        assertEquals("nothing held, nothing to end", BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());

        assertTrue(BackgroundPlay.releasing(player, "fragment_stopped"));
        BackgroundPlay.restarted(Robolectric.buildActivity(Activity.class).setup().get());
        assertEquals("another screen", BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());

        BackgroundPlay.restarted(screen);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(List.of("release fragment_stopped"), players.calls);
        assertEquals(List.of(false), players.heldOwnRelease);
    }

    /** The screen closing ends it with a pause. */
    @Test
    public void closingEndsIt() {
        background(player);
        BackgroundPlay.destroyed(screen);
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(List.of("pause"), players.calls);
    }

    /** A mute in the background pauses it, and the sound coming back soon plays it again. */
    @Test
    public void aMuteInTheBackgroundPausesUntilTheSoundComesBack() {
        background(player);

        BackgroundPlay.volume(player, 0f);
        idle();
        assertEquals(List.of("pause"), players.calls);
        assertEquals(List.of(false), players.heldOwnPause);
        assertFalse(BackgroundPlay.heldPlaying());

        BackgroundPlay.volume(player, 1f);
        idle();
        assertEquals(List.of("pause", "play"), players.calls);
        assertTrue(BackgroundPlay.heldPlaying());
        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
    }

    /** The notification's Pause, Play and Stop act on the held video; Stop ends the session. */
    @Test
    public void theNotificationsButtons() {
        background(player);

        BackgroundPlay.pauseFromNotification();
        assertFalse(BackgroundPlay.heldPlaying());
        assertEquals(List.of(false), players.heldOwnPause);
        BackgroundPlay.playFromNotification();
        assertTrue(BackgroundPlay.heldPlaying());
        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());

        BackgroundPlay.stopFromNotification();
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(List.of("pause", "play", "pause"), players.calls);
        assertFalse(BackgroundPlay.hold(player, "fragment_paused"));
    }

    /** A reel moving on by itself in the background hands the session to the next one. */
    @Test
    public void theNextReelTakesOver() {
        background(player);
        players.playing.remove(player);

        BackgroundPlay.started(other);
        players.playing.add(other);
        idle();

        BackgroundPlay.pauseFromNotification();
        assertFalse(players.playing.contains(other));
        assertTrue(BackgroundPlay.hold(other, "fragment_paused"));
    }

    /**
     * A story that ended in the background hands the viewer to the next one, whose player parks its
     * start since the hidden screen has it paused: once Instagram pauses the one that ended, the
     * parked start plays, and once it starts it takes the session over and the old one is paused.
     * The held player's own parked start plays too.
     */
    @Test
    public void aStoryReadyInTheBackgroundPlays() {
        background(player);
        idle();
        players.playing.remove(player);
        assertTrue("the viewer moves off the story that ended", BackgroundPlay.hold(player, "fragment_paused"));

        BackgroundPlay.storyPrepared(other, new Object());
        assertTrue("posted, not run inside Instagram's callback", players.calls.isEmpty());
        idle();
        assertEquals(List.of(other), players.played);
        assertTrue(players.playing.contains(other));

        BackgroundPlay.started(other);
        idle();
        assertTrue("the next story holds the session", BackgroundPlay.hold(other, "fragment_paused"));
        assertEquals("the one it moved on from is paused", List.of(player), players.pausedPlayers);

        players.playing.remove(other);
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals("the held one's own parked start", List.of(other, other), players.played);
    }

    /**
     * Instagram binds the story after the next one ahead of time, and its player parks its start
     * too: only the first story ready takes over from the held one that ended. Once that one holds
     * the session and ends in turn, the one after it takes over.
     */
    @Test
    public void onlyOneStoryTakesOverAHeldOneThatEnded() {
        background(player);
        idle();
        players.playing.remove(player);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));

        BackgroundPlay.storyPrepared(other, new Object());
        BackgroundPlay.storyPrepared(third, new Object());
        idle();
        assertEquals(List.of(other), players.played);
        assertTrue(players.playing.contains(other));
        assertFalse("the one bound ahead stays parked", players.playing.contains(third));

        BackgroundPlay.started(other);
        idle();
        // Its callback came long ago, so the service's check plays it once the viewer moves on.
        players.playing.remove(other);
        assertTrue(BackgroundPlay.hold(other, "fragment_paused"));
        BackgroundPlay.tick();
        assertEquals("the one after takes over from the next", List.of(other, third), players.played);
        assertTrue(players.playing.contains(third));
    }

    /**
     * #497: the next story's start lands between the held one's pause and the check that pause
     * posted, and plays nothing. The story keeps its place in line until that start is read, so
     * the check plays it ahead of the one bound after it.
     */
    @Test
    public void aStartThatPlaysNothingBeforeTheHeldOnesCheckKeepsItsTurn() {
        background(player);
        idle();
        players.playing.remove(player);
        BackgroundPlay.storyPrepared(other, new Object());
        BackgroundPlay.storyPrepared(third, new Object());
        idle();
        assertEquals("the held one may only be loading", List.of(), players.played);

        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        BackgroundPlay.started(other);
        idle();
        assertEquals("the first in line goes first", List.of(other), players.played);
        assertTrue(players.playing.contains(other));
        assertFalse(players.playing.contains(third));
    }

    /**
     * After Pause in the notification, a start of the held story that plays nothing, as one Tap to
     * play holds back, leaves the Pause standing: once the held one counts as stalled, no waiting
     * story plays.
     */
    @Test
    public void aHeldStartThatPlaysNothingLeavesPauseStanding() {
        background(player);
        idle();
        BackgroundPlay.pauseFromNotification();
        assertFalse(players.playing.contains(player));
        BackgroundPlay.storyPrepared(other, new Object());
        idle();

        BackgroundPlay.started(player);
        idle();
        BackgroundPlay.pausedSinceForTests(SystemClock.uptimeMillis() - BackgroundPlay.STALLED_MS);
        BackgroundPlay.tick();
        idle();
        assertEquals("nothing plays while paused", List.of(), players.played);
    }

    /** The held story's start that played nothing parks again before it's read: it still waits its turn. */
    @Test
    public void aStartParkedAgainBeforeItsReadStillWaits() {
        background(player);
        idle();
        players.playing.remove(player);

        BackgroundPlay.started(player);
        BackgroundPlay.storyPrepared(player, new Object());
        idle();
        assertEquals("its parked start plays", List.of(player), players.played);
    }

    /**
     * After a pause for the audio focus, Instagram starts the held story again itself, and it reads
     * as playing only after its start was read: two checks that see it playing end that pause.
     */
    @Test
    public void aHeldStoryPlayingAgainOnItsOwnEndsAPause() {
        background(player);
        idle();
        assertFalse(BackgroundPlay.hold(player, "audio_focus_loss"));
        players.playing.remove(player);
        BackgroundPlay.started(player);
        idle();
        players.playing.add(player);
        BackgroundPlay.tick();
        BackgroundPlay.tick();

        players.playing.remove(player);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals("the next story plays", List.of(other), players.played);
    }

    /** A Pause that lands a moment late still stands through the one check that sees the video playing. */
    @Test
    public void aPauseThatLandsLateStillStands() {
        background(player);
        idle();
        BackgroundPlay.tick();
        BackgroundPlay.pauseFromNotification();
        players.playing.add(player);
        BackgroundPlay.tick();

        players.playing.remove(player);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals("nothing plays while paused", List.of(), players.played);
    }

    /**
     * A waiting story whose start plays before the held one's check runs takes over once its start
     * is read, and the check plays none beside it.
     */
    @Test
    public void aWaitingStoryThatStartsPlayingKeepsTheRestWaiting() {
        background(player);
        idle();
        players.playing.remove(player);
        BackgroundPlay.storyPrepared(other, new Object());
        BackgroundPlay.storyPrepared(third, new Object());
        idle();

        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        players.playing.add(other);
        BackgroundPlay.started(other);
        idle();
        assertEquals("none started beside it", List.of(), players.played);
        assertFalse(players.playing.contains(third));
        assertTrue("the hold moved to it", BackgroundPlay.hold(other, "fragment_paused"));
    }

    /**
     * Stories ready while the held one still plays wait for their turn, the first ready first. The
     * service's check doesn't start one while the held story may only be loading; once Instagram
     * pauses the held one in the background, the viewer has moved on and the first waiting one plays.
     */
    @Test
    public void aStoryReadyWhileTheHeldOnePlaysWaitsForItsTurn() {
        background(player);
        BackgroundPlay.storyPrepared(other, new Object());
        BackgroundPlay.storyPrepared(third, new Object());
        idle();
        assertEquals("the held one still plays", List.of(), players.calls);

        players.playing.remove(player);
        BackgroundPlay.tick();
        assertEquals("it may only be loading", List.of(), players.calls);

        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        BackgroundPlay.tick();
        assertEquals(List.of(other), players.played);
        assertTrue("the first ready goes first", players.playing.contains(other));
        assertFalse(players.playing.contains(third));
        BackgroundPlay.tick();
        assertEquals("one at a time", List.of(other), players.played);
    }

    /** A held story that hasn't played for a while hands over at the check with no pause from Instagram. */
    @Test
    public void aStalledStoryHandsOverToTheWaitingOne() {
        background(player);
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        players.playing.remove(player);
        BackgroundPlay.tick();
        assertEquals(List.of(), players.calls);

        BackgroundPlay.pausedSinceForTests(SystemClock.uptimeMillis() - BackgroundPlay.STALLED_MS);
        BackgroundPlay.tick();
        assertEquals(List.of("play"), players.calls);
        assertTrue(players.playing.contains(other));
    }

    /**
     * A story played to take over that doesn't start keeps the others waiting for the settle time,
     * then gives way and is paused, and the next waiting one takes over.
     */
    @Test
    public void aTakerThatNeverStartsGivesWayAfterTheSettleTime() {
        background(player);
        idle();
        players.playing.remove(player);
        players.stuck.add(other);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        BackgroundPlay.storyPrepared(other, new Object());
        BackgroundPlay.storyPrepared(third, new Object());
        idle();
        assertEquals("only one takes over", List.of(other), players.played);
        BackgroundPlay.tick();
        assertEquals("it still has time to start", List.of(other), players.played);

        idleFor(BackgroundPlay.TAKEOVER_SETTLE_MS);
        BackgroundPlay.tick();
        assertEquals(List.of(other, third), players.played);
        assertEquals("the one that gave way is paused", List.of(other), players.pausedPlayers);
        assertTrue(players.playing.contains(third));
    }

    /**
     * While the story taking over plays and before its start moved the hold, the held one's own
     * parked start doesn't play beside it: the hold moves to the one playing, and the old one's
     * start is dropped.
     */
    @Test
    public void theHeldStoryDoesntPlayBesideTheOneTakingOver() {
        background(player);
        idle();
        players.playing.remove(player);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        idle();
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals(List.of(other), players.played);

        BackgroundPlay.storyPrepared(player, new Object());
        idle();
        assertEquals(List.of(other), players.played);
        assertTrue("the one playing holds the session", BackgroundPlay.hold(other, "fragment_paused"));
        assertFalse(BackgroundPlay.hold(player, "fragment_paused"));
        players.playing.remove(other);
        idle();
        BackgroundPlay.tick();
        assertEquals("the old one doesn't play again", List.of(other), players.played);
    }

    /**
     * Pause in the notification, then Play on a story that had ended: it doesn't start again, so the
     * story that got ready meanwhile plays at the check.
     */
    @Test
    public void playAfterPauseMovesOnFromAStoryThatEnded() {
        background(player);
        BackgroundPlay.pauseFromNotification();
        BackgroundPlay.tick();
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals(List.of("pause"), players.calls);

        players.stuck.add(player);
        BackgroundPlay.playFromNotification();
        assertEquals(List.of("pause", "play"), players.calls);
        BackgroundPlay.pausedSinceForTests(SystemClock.uptimeMillis() - BackgroundPlay.STALLED_MS);
        BackgroundPlay.tick();
        assertEquals(List.of("pause", "play", "play"), players.calls);
        assertTrue(players.playing.contains(other));
    }

    /**
     * A story that loses audio focus is muted rather than paused, through its volume: Play from the
     * notification ends that mute, so the next story that gets ready plays.
     */
    @Test
    public void playFromTheNotificationEndsAMuteForTheNextStory() {
        background(player);
        BackgroundPlay.volume(player, 0f);
        idle();
        assertEquals(List.of("pause"), players.calls);

        BackgroundPlay.playFromNotification();
        assertEquals(List.of("pause", "play"), players.calls);
        players.playing.remove(player);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals("the next story plays", List.of(player, other), players.played);
    }

    /**
     * A story getting ready plays nothing with no start parked, outside a session or before
     * Instagram is hidden, while the held video still plays, when it's another kind of player, when
     * it already plays, or with the switch off.
     */
    @Test
    public void aStoryReadyIsLeftAloneOutsideAStoppedSession() {
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        leaveWith(player);
        players.playing.remove(player);
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals("not before Instagram is hidden", List.of(), players.calls);

        players.playing.add(player);
        BackgroundPlay.stopped(screen);
        players.playing.remove(player);
        BackgroundPlay.storyPrepared(other, null);
        idle();
        assertEquals("nothing parked", List.of(), players.calls);
        players.playing.add(player);
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals("the held one still plays", List.of(), players.calls);
        BackgroundPlay.end(false, "test");

        background(player);
        idle();
        players.calls.clear();
        players.playing.remove(player);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        BackgroundPlay.storyPrepared(new StringBuilder(), new Object());
        players.playing.add(third);
        BackgroundPlay.storyPrepared(third, new Object());
        idle();
        assertEquals("another kind of player, or one already playing", List.of(), players.calls);

        Settings.KEEP_PLAYING_IN_BACKGROUND.save(false);
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals("the switch is off", List.of(), players.calls);
    }

    /**
     * The notification's Pause, a lost audio focus or a mute keeps a story that gets ready
     * meanwhile paused. Play, or Instagram starting the held video again, lets the next one play.
     */
    @Test
    public void aStoryReadyStaysPausedAfterAPauseOnPurpose() {
        background(player);
        BackgroundPlay.pauseFromNotification();
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals("the notification's Pause", List.of("pause"), players.calls);
        BackgroundPlay.playFromNotification();
        players.playing.remove(player);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals("after Play", List.of(player, other), players.played);
        BackgroundPlay.end(false, "test");

        players.calls.clear();
        players.played.clear();
        players.playing.clear();
        background(player);
        assertFalse(BackgroundPlay.hold(player, "audio_focus_loss"));
        players.playing.remove(player);
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals("a lost audio focus", List.of(), players.calls);
        BackgroundPlay.started(player);
        players.playing.add(player);
        idle();
        players.playing.remove(player);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals("once Instagram plays it again", List.of(other), players.played);
        BackgroundPlay.end(false, "test");

        players.calls.clear();
        players.playing.clear();
        background(player);
        BackgroundPlay.volume(player, 0f);
        idle();
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals("a mute", List.of("pause"), players.calls);
    }

    /**
     * A held story that stops for a moment while it loads keeps the session: a story getting ready
     * meanwhile waits, its callback included. Once Instagram pauses the held one, the viewer moved on
     * and the first one waiting plays.
     */
    @Test
    public void aHeldStoryThatIsOnlyLoadingKeepsTheSession() {
        background(player);
        idle();
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        players.playing.remove(player);
        BackgroundPlay.storyPrepared(third, new Object());
        idle();
        BackgroundPlay.tick();
        assertEquals("it may only be loading", List.of(), players.played);

        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        idle();
        assertEquals("the pause plays the first one waiting", List.of(other), players.played);
    }

    /**
     * A held story that stalled with no pause from Instagram is paused as the next one takes over,
     * so it doesn't play on beside it once it loads.
     */
    @Test
    public void theStoryItMovesOnFromIsPaused() {
        background(player);
        idle();
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        players.playing.remove(player);
        BackgroundPlay.pausedSinceForTests(SystemClock.uptimeMillis() - BackgroundPlay.STALLED_MS);
        BackgroundPlay.tick();
        assertEquals(List.of(other), players.played);

        BackgroundPlay.started(other);
        idle();
        assertEquals(List.of(player), players.pausedPlayers);
        assertTrue(BackgroundPlay.hold(other, "fragment_paused"));
    }

    /**
     * Play in the notification and the sound coming back within the mute's limit each give the held
     * story its time to start: a long pause before them doesn't count as a stall.
     */
    @Test
    public void playAndTheSoundComingBackGiveTheStoryTimeToStart() {
        background(player);
        idle();
        BackgroundPlay.storyPrepared(other, new Object());
        BackgroundPlay.pauseFromNotification();
        BackgroundPlay.pausedSinceForTests(SystemClock.uptimeMillis() - BackgroundPlay.STALLED_MS);
        players.stuck.add(player);
        BackgroundPlay.playFromNotification();
        BackgroundPlay.tick();
        assertEquals("after Play", List.of(player), players.played);

        BackgroundPlay.volume(player, 0f);
        idle();
        BackgroundPlay.pausedSinceForTests(SystemClock.uptimeMillis() - BackgroundPlay.STALLED_MS);
        BackgroundPlay.volume(player, 1f);
        idle();
        BackgroundPlay.tick();
        assertEquals("after the sound came back", List.of(player, player), players.played);
    }

    /**
     * A mute longer than the limit leaves the session paused when the sound comes back, so no
     * waiting story plays by itself; Play then moves on to the story the viewer is on.
     */
    @Test
    public void aLongMuteKeepsTheSessionPaused() {
        background(player);
        idle();
        BackgroundPlay.storyPrepared(other, new Object());
        BackgroundPlay.volume(player, 0f);
        idle();
        assertEquals(List.of(player), players.pausedPlayers);

        idleFor(BackgroundPlay.MUTE_RESUME_MS + 1);
        BackgroundPlay.volume(player, 1f);
        idle();
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        idle();
        BackgroundPlay.pausedSinceForTests(SystemClock.uptimeMillis() - BackgroundPlay.STALLED_MS);
        BackgroundPlay.tick();
        assertEquals("nothing plays", List.of(), players.played);

        BackgroundPlay.playFromNotification();
        assertEquals("Play moves on to the story waiting", List.of(other), players.played);
    }

    /**
     * A story that gave way and starts late, while the one after it plays, is paused: one story at
     * a time. The one playing still takes the session over once its own start comes.
     */
    @Test
    public void aTakerThatStartsLateIsPausedBesideTheOneAfterIt() {
        background(player);
        idle();
        players.playing.remove(player);
        players.stuck.add(other);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        BackgroundPlay.storyPrepared(other, new Object());
        BackgroundPlay.storyPrepared(third, new Object());
        idle();
        idleFor(BackgroundPlay.TAKEOVER_SETTLE_MS);
        BackgroundPlay.tick();
        assertEquals(List.of(other, third), players.played);

        players.stuck.remove(other);
        players.playing.add(other);
        BackgroundPlay.started(other);
        idle();
        assertFalse("the late start is paused", players.playing.contains(other));
        assertTrue(players.playing.contains(third));

        BackgroundPlay.started(third);
        idle();
        assertTrue(BackgroundPlay.hold(third, "fragment_paused"));
        assertFalse(BackgroundPlay.hold(other, "fragment_paused"));
    }

    /**
     * #497: the held story plays again before the one taking over from it started. That one is
     * paused and waits first in line, a start it still had coming is paused back into line, and its
     * turn comes once the held one stops.
     */
    @Test
    public void aHeldStoryThatPlaysAgainSendsTheOneTakingOverBackInLine() {
        players.startsOnPlay = true;
        background(player);
        idle();
        players.playing.remove(player);
        players.stuck.add(other);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals(List.of(other), players.played);

        players.playing.add(player);
        BackgroundPlay.started(player);
        idle();
        assertEquals("the one taking over waits", List.of(other), players.pausedPlayers);

        players.stuck.remove(other);
        players.playing.add(other);
        BackgroundPlay.started(other);
        idle();
        assertEquals("its late start is paused", List.of(other, other), players.pausedPlayers);
        assertTrue(players.playing.contains(player));
        assertFalse(players.playing.contains(other));

        players.playing.remove(player);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        idle();
        assertEquals("its turn comes once the held one stops", List.of(other, other), players.played);
        assertTrue(players.playing.contains(other));
        assertTrue("and it holds the session", BackgroundPlay.hold(other, "fragment_paused"));
        assertFalse(BackgroundPlay.hold(player, "fragment_paused"));
    }

    /**
     * #497: a held story that was only slow plays again, and then the story played to take over from
     * it starts. That start is paused, so the two never play at once, and it plays once the held one
     * stops.
     */
    @Test
    public void aStoryTakingOverThatStartsBesideTheHeldOneWaitsItsTurn() {
        players.startsOnPlay = true;
        background(player);
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        players.playing.remove(player);
        BackgroundPlay.tick();
        players.stuck.add(other);
        BackgroundPlay.pausedSinceForTests(SystemClock.uptimeMillis() - BackgroundPlay.STALLED_MS);
        BackgroundPlay.tick();
        assertEquals("the stalled one hands over", List.of(other), players.played);

        players.playing.add(player);
        players.stuck.remove(other);
        players.playing.add(other);
        BackgroundPlay.started(other);
        idle();
        assertEquals("the one taking over waits", List.of(other), players.pausedPlayers);
        assertTrue(players.playing.contains(player));
        assertTrue("the held one keeps the session", BackgroundPlay.hold(player, "fragment_paused"));
        idle();
        assertEquals("nothing plays beside it", List.of(other), players.played);

        players.playing.remove(player);
        BackgroundPlay.tick();
        idle();
        assertEquals("its turn comes once the held one stops", List.of(other, other), players.played);
        assertTrue(players.playing.contains(other));
        assertTrue(BackgroundPlay.hold(other, "fragment_paused"));
    }

    /**
     * #497: a late start of the video the session moved on from, one that was only slow to load, is
     * paused while the one that took over plays. Once that one stops, a start of the old one takes over.
     */
    @Test
    public void aLateStartOfTheVideoMovedOnFromIsPausedWhileTheNewOnePlays() {
        background(player);
        idle();
        players.playing.remove(player);
        BackgroundPlay.started(other);
        players.playing.add(other);
        idle();
        assertEquals("the one it moved on from is paused", List.of(player), players.pausedPlayers);

        players.playing.add(player);
        BackgroundPlay.started(player);
        idle();
        assertEquals("its late start is paused too", List.of(player, player), players.pausedPlayers);
        assertFalse(players.playing.contains(player));
        assertTrue(players.playing.contains(other));

        players.playing.remove(other);
        players.playing.add(player);
        BackgroundPlay.started(player);
        idle();
        assertTrue("it takes over once the other stops", BackgroundPlay.hold(player, "fragment_paused"));
    }

    /**
     * #497: the story sent back in line starts late while Pause in the notification holds the
     * session. It's paused and keeps its turn, so after Play it plays once the held one stops.
     */
    @Test
    public void aWaitingStoryStartingAfterPauseKeepsItsTurn() {
        players.startsOnPlay = true;
        background(player);
        idle();
        players.playing.remove(player);
        players.stuck.add(other);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        players.playing.add(player);
        BackgroundPlay.started(player);
        idle();
        assertEquals("sent back in line", List.of(other), players.pausedPlayers);

        BackgroundPlay.pauseFromNotification();
        players.stuck.remove(other);
        players.playing.add(other);
        BackgroundPlay.started(other);
        idle();
        assertFalse("nothing plays while paused", players.playing.contains(other));

        BackgroundPlay.playFromNotification();
        idle();
        assertTrue(players.playing.contains(player));
        assertFalse(players.playing.contains(other));

        players.playing.remove(player);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        idle();
        assertEquals("its turn comes once the held one stops", List.of(other, player, other), players.played);
        assertTrue(players.playing.contains(other));
    }

    /**
     * #497: a late start of the story sent back in line that plays nothing, as one Tap to play holds
     * back, leaves it waiting first in line, so it still plays once the held one stops.
     */
    @Test
    public void aWaitingStoryWhoseStartPlaysNothingKeepsItsTurn() {
        players.startsOnPlay = true;
        background(player);
        idle();
        players.playing.remove(player);
        players.stuck.add(other);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        players.playing.add(player);
        BackgroundPlay.started(player);
        idle();
        assertEquals(List.of(other), players.pausedPlayers);

        BackgroundPlay.started(other);
        idle();
        assertEquals("nothing else is paused", List.of(other), players.pausedPlayers);

        players.stuck.remove(other);
        players.playing.remove(player);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        idle();
        assertEquals("its turn comes once the held one stops", List.of(other, other), players.played);
        assertTrue(players.playing.contains(other));
    }

    /**
     * #497: a start of the held story that plays nothing, as one Tap to play holds back, isn't the
     * held one playing again: the story taking over from it isn't paused, and takes over once it starts.
     */
    @Test
    public void aHeldStartThatPlaysNothingLeavesTheStoryTakingOverToGoOn() {
        players.startsOnPlay = true;
        background(player);
        idle();
        players.playing.remove(player);
        players.stuck.add(other);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertEquals(List.of(other), players.played);

        BackgroundPlay.started(player);
        idle();
        assertEquals("the one taking over isn't paused", List.of(), players.pausedPlayers);

        players.stuck.remove(other);
        players.playing.add(other);
        BackgroundPlay.started(other);
        idle();
        assertTrue(players.playing.contains(other));
        assertTrue("it takes the session over", BackgroundPlay.hold(other, "fragment_paused"));
    }

    /**
     * #497: Play in the notification, once Instagram had moved off the held story, plays the story
     * after it, and that's a tap, so Tap to play lets its start through.
     */
    @Test
    public void playThatMovesOnToTheNextStoryIsATapOnIt() {
        Settings.TAP_TO_PLAY.save(true);
        try {
            background(player);
            idle();
            BackgroundPlay.storyPrepared(other, new Object());
            idle();
            BackgroundPlay.pauseFromNotification();
            assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
            idle();
            assertEquals("nothing plays while paused", List.of(), players.played);

            BackgroundPlay.playFromNotification();
            assertEquals(List.of(other), players.played);
            assertTrue("the story after it is armed", TapToPlay.armed(other));
            assertFalse(TapToPlay.armed(player));
        } finally {
            Settings.TAP_TO_PLAY.resetToDefault();
            TapToPlay.forget();
        }
    }

    /**
     * #497: a video that starts while the held one is paused for a mute is paused too and doesn't
     * take the session over, and the held one plays again when the sound comes back.
     */
    @Test
    public void aVideoStartingDuringAMuteIsPaused() {
        background(player);
        idle();
        BackgroundPlay.volume(player, 0f);
        idle();
        assertEquals(List.of(player), players.pausedPlayers);

        players.playing.add(other);
        BackgroundPlay.started(other);
        idle();
        assertEquals("it doesn't take over", List.of(player, other), players.pausedPlayers);
        assertFalse(players.playing.contains(other));
        assertTrue("the muted one keeps the session", BackgroundPlay.hold(player, "fragment_paused"));

        BackgroundPlay.volume(player, 1f);
        idle();
        assertEquals(List.of(player), players.played);
    }

    /**
     * Pause in the notification while a story takes over pauses that one too, and keeps a start it
     * still had coming paused; Play goes on with it. Stop pauses it as it ends the session.
     */
    @Test
    public void pauseAndStopDuringATakeoverStopTheOneTakingOver() {
        background(player);
        idle();
        players.playing.remove(player);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        idle();
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        assertTrue(players.playing.contains(other));

        BackgroundPlay.pauseFromNotification();
        assertFalse("Pause stops the one taking over", players.playing.contains(other));
        players.playing.add(other);
        BackgroundPlay.started(other);
        idle();
        assertFalse("its start coming after Pause is paused", players.playing.contains(other));

        BackgroundPlay.playFromNotification();
        assertEquals("Play goes on with it", List.of(other, other), players.played);
        assertTrue(players.playing.contains(other));

        BackgroundPlay.stopFromNotification();
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertFalse("Stop stops it too", players.playing.contains(other));
    }

    /**
     * Once the hold moved on, the old story's own parked start never plays again, and neither does
     * the held one's once Instagram moved off it: the story after it does.
     */
    @Test
    public void theStoryItMovedOnFromDoesntPlayAgain() {
        background(player);
        idle();
        BackgroundPlay.storyPrepared(player, new Object());
        idle();
        players.playing.remove(player);
        BackgroundPlay.started(other);
        players.playing.add(other);
        idle();
        assertTrue("the next story holds the session", BackgroundPlay.hold(other, "fragment_paused"));
        players.playing.remove(other);
        idle();
        BackgroundPlay.tick();
        assertEquals(List.of(), players.played);
        BackgroundPlay.end(false, "test");

        players.playing.clear();
        background(player);
        idle();
        BackgroundPlay.storyPrepared(player, new Object());
        BackgroundPlay.storyPrepared(other, new Object());
        idle();
        players.playing.remove(player);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        idle();
        BackgroundPlay.tick();
        assertEquals("the story after it plays, not the one that ended", List.of(other), players.played);
    }

    /**
     * The pause or stop the screen's own fragments give the held story as Instagram goes to the
     * background isn't the viewer moving off it, so a story ready while it loads still waits.
     */
    @Test
    public void theScreensOwnStopIsntTheViewerMovingOn() {
        background(player);
        assertTrue("held through the screen's stop", BackgroundPlay.hold(player, "fragment_stopped"));
        idle();
        BackgroundPlay.storyPrepared(other, new Object());
        players.playing.remove(player);
        idle();
        BackgroundPlay.tick();
        assertEquals("it may only be loading", List.of(), players.played);
    }

    /** A story ready as Instagram leaves, before its screen stopped, waits its turn like the rest. */
    @Test
    public void aStoryReadyAsInstagramLeavesWaitsItsTurn() {
        leaveWith(player);
        BackgroundPlay.storyPrepared(other, new Object());
        BackgroundPlay.stopped(screen);
        idle();
        assertEquals(List.of(), players.played);

        players.playing.remove(player);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        idle();
        assertEquals(List.of(other), players.played);
    }

    /**
     * A release held for a reel goes through on that reel as the next one takes over in the
     * background, so its decoder doesn't wait for the session's end. The new one, the reel on screen
     * when you come back, keeps playing, and coming back releases nothing a second time.
     */
    @Test
    public void aReplacedReelIsReleasedAsTheNextTakesOver() {
        background(player);
        assertTrue(BackgroundPlay.releasing(player, "fragment_stopped"));
        players.playing.remove(player);
        BackgroundPlay.started(other);
        players.playing.add(other);

        idle();

        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
        assertEquals("released as the next took over", List.of(player), players.released);
        assertEquals(List.of("release fragment_stopped"), players.calls);
        assertTrue(players.playing.contains(other));

        BackgroundPlay.restarted(screen);
        assertEquals("nothing held, so the screen starts in the session", BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
        BackgroundPlay.resumed(screen);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(List.of(player), players.released);
        assertEquals(List.of("release fragment_stopped"), players.calls);
        assertTrue("the reel on screen keeps playing", players.playing.contains(other));
    }

    /**
     * With two reels each held in turn, the first one's release goes through as the second takes
     * over, and Stop pauses the second and lets its own release through. Instagram asking a replaced
     * one's release again lets it through then, and Stop releases nothing more.
     */
    @Test
    public void eachHeldReleaseGoesThroughOnItsOwnPlayer() {
        background(player);
        assertTrue(BackgroundPlay.releasing(player, "fragment_stopped"));
        players.playing.remove(player);
        BackgroundPlay.started(other);
        players.playing.add(other);
        idle();
        assertTrue(BackgroundPlay.releasing(other, "fragment_destroyed"));

        BackgroundPlay.stopFromNotification();

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(List.of(player, other), players.released);
        assertEquals(List.of("release fragment_stopped", "pause", "release fragment_destroyed"), players.calls);

        players.calls.clear();
        players.released.clear();
        background(third);
        assertTrue(BackgroundPlay.releasing(third, "fragment_stopped"));
        players.playing.remove(third);
        BackgroundPlay.started(player);
        players.playing.add(player);
        idle();
        assertEquals(List.of(third), players.released);
        assertFalse("a release asked again for the old one goes through now", BackgroundPlay.releasing(third, "destroy"));

        BackgroundPlay.stopFromNotification();

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals("not released by the end", List.of(third), players.released);
        assertEquals(List.of("release fragment_stopped", "pause"), players.calls);
    }

    /**
     * A release Instagram asks for while one of ours goes through, here from inside the pause Stop
     * passes on, goes through then, and the one held earlier for that player is dropped with it.
     */
    @Test
    public void aReleaseAskedWhileOursGoesThroughIsTheOnlyOne() {
        background(player);
        assertTrue(BackgroundPlay.releasing(player, "fragment_stopped"));
        players.releaseOnPause = true;

        BackgroundPlay.stopFromNotification();

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals("released once", List.of(player), players.released);
        assertEquals(List.of("release paused", "pause"), players.calls);
    }

    /**
     * Instagram letting the new held player go while the replaced one's release goes through, as one
     * screen's players go together, holds that release too: the new one plays on, and the session's
     * end pauses it and releases it once.
     */
    @Test
    public void aHeldPlayerLetGoWhileTheReplacedOneGoesThroughKeepsPlaying() {
        background(player);
        assertTrue(BackgroundPlay.releasing(player, "fragment_stopped"));
        players.playing.remove(player);
        BackgroundPlay.started(other);
        players.playing.add(other);
        players.releasesWith.put(player, other);

        idle();

        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
        assertEquals(List.of(player), players.released);
        assertTrue("the new one plays on", players.playing.contains(other));

        BackgroundPlay.stopFromNotification();

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals("each released once", List.of(player, other), players.released);
        assertEquals(List.of("release fragment_stopped", "pause", "release along"), players.calls);
    }

    /**
     * Instagram asking the held player's release again once the switch is off, or once it went to
     * picture in picture, ends the session with that release as the only one.
     */
    @Test
    public void aReleaseThatEndsTheSessionIsTheOnlyOne() {
        background(player);
        assertTrue(BackgroundPlay.releasing(player, "fragment_stopped"));
        Settings.KEEP_PLAYING_IN_BACKGROUND.save(false);

        players.release(player, "destroy");

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals("released once", List.of(player), players.released);
        assertEquals(List.of("release destroy"), players.calls);

        Settings.KEEP_PLAYING_IN_BACKGROUND.save(true);
        players.calls.clear();
        players.released.clear();
        background(other);
        assertTrue(BackgroundPlay.releasing(other, "fragment_stopped"));
        screen.pip = true;

        players.release(other, "destroy");

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals("released once in picture in picture", List.of(other), players.released);
        assertEquals(List.of("release destroy"), players.calls);
    }

    /**
     * With the switch off, Instagram releasing the player that took over ends the session. The
     * release held for it, the one its replaced player's release brought on, is dropped, so
     * Instagram's own call is the only release it gets.
     */
    @Test
    public void aReleaseThatEndsTheSessionDropsTheOneTheReplacedPlayerBroughtOn() {
        background(player);
        assertTrue(BackgroundPlay.releasing(player, "fragment_stopped"));
        players.playing.remove(player);
        BackgroundPlay.started(other);
        players.playing.add(other);
        players.releasesWith.put(player, other);
        idle();
        Settings.KEEP_PLAYING_IN_BACKGROUND.save(false);

        players.release(other, "destroy");

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals("each released once", List.of(player, other), players.released);
        assertEquals(List.of("release fragment_stopped", "release destroy"), players.calls);
    }

    /**
     * With the switch off, Instagram pausing the player that took over ends the session, and the
     * release its replaced player's release brought on goes through: the pause returns at once, as
     * nothing is left to pause.
     */
    @Test
    public void aPauseThatEndsTheSessionSkipsAPlayerTheEndReleased() {
        background(player);
        assertTrue(BackgroundPlay.releasing(player, "fragment_stopped"));
        players.playing.remove(player);
        BackgroundPlay.started(other);
        players.playing.add(other);
        players.releasesWith.put(player, other);
        idle();
        Settings.KEEP_PLAYING_IN_BACKGROUND.save(false);

        players.pause(other);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(List.of(player, other), players.released);
        assertEquals("no pause on the released player", List.of("release fragment_stopped", "release along"), players.calls);
    }

    /**
     * A pause that ends the session on a held player whose release the end lets through returns at
     * once, and a pause on a player with no release held still goes through.
     */
    @Test
    public void aPauseThatEndsTheSessionSkipsAReleasedPlayer() {
        background(player);
        assertTrue(BackgroundPlay.releasing(player, "fragment_stopped"));
        Settings.KEEP_PLAYING_IN_BACKGROUND.save(false);

        players.pause(player);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(List.of(player), players.released);
        assertEquals("no pause on the released player", List.of("release fragment_stopped"), players.calls);

        Settings.KEEP_PLAYING_IN_BACKGROUND.save(true);
        players.calls.clear();
        players.released.clear();
        background(other);
        assertTrue(BackgroundPlay.releasing(other, "fragment_stopped"));
        screen.pip = true;

        players.pause(other);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(List.of(other), players.released);
        assertEquals("no pause in picture in picture either", List.of("release fragment_stopped"), players.calls);

        screen.pip = false;
        players.calls.clear();
        players.released.clear();
        background(third);
        Settings.KEEP_PLAYING_IN_BACKGROUND.save(false);

        players.pause(third);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(List.of(), players.released);
        assertEquals("a player with nothing held is paused", List.of("pause"), players.calls);
    }

    /** A session left paused for the limit ends by itself; a playing one doesn't. */
    @Test
    public void aLongPauseEnds() {
        background(player);
        BackgroundPlay.pausedSinceForTests(SystemClock.uptimeMillis() - BackgroundPlay.PAUSED_LIMIT_MS);
        BackgroundPlay.tick();
        assertEquals("still playing", BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());

        players.playing.remove(player);
        BackgroundPlay.tick();
        assertEquals("the pause just began", BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());

        BackgroundPlay.pausedSinceForTests(SystemClock.uptimeMillis() - BackgroundPlay.PAUSED_LIMIT_MS);
        BackgroundPlay.tick();
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
    }

    /** A leave hint with the screen still in front after the watchdog drops the session. */
    @Test
    public void theWatchdogDropsASessionThatStayed() {
        BackgroundPlay.resumed(screen);
        leaveWith(player);

        BackgroundPlay.watchdog(screen);
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());

        leaveWith(player);
        BackgroundPlay.paused(screen);
        BackgroundPlay.watchdog(screen);
        assertEquals("the screen did go", BackgroundPlay.Phase.LEAVING, BackgroundPlay.phase());
    }

    /** Swiped away from recents, or the service gone, ends it with the video paused. */
    @Test
    public void swipedAwayEndsIt() {
        background(player);
        BackgroundPlay.taskRemoved();
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());

        background(player);
        BackgroundPlay.serviceGone();
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(List.of("pause", "pause"), players.calls);
    }

    /** The screen going off, through the real activity callbacks, then coming back. */
    @Test
    public void theScreenGoingOffKeepsItPlaying() {
        BackgroundPlay.watch(RuntimeEnvironment.getApplication());
        playing(player, 1f);
        BackgroundPlay.interactiveForTests = false;

        controller.pause();
        assertEquals(BackgroundPlay.Phase.LEAVING, BackgroundPlay.phase());
        assertEquals("started as the screen paused", 1, BackgroundPlay.serviceStartsForTests);
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        controller.stop();
        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
        assertEquals("before the screen stopped, and only then", 1, screen.startsBeforeStop);
        assertEquals(1, BackgroundPlay.serviceStartsForTests);

        BackgroundPlay.interactiveForTests = true;
        controller.start().resume();
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertTrue(players.calls.isEmpty());
    }

    /**
     * Android 17's audio hardening: an app that targets it, as Instagram 460 does, plays on from the
     * background only with a media service it started while it could be seen. Leaving through the
     * real callbacks starts the service as the screen pauses, before it stops, and once only.
     */
    @Test
    public void leavingStartsTheServiceWhileTheScreenStillShows() {
        BackgroundPlay.watch(RuntimeEnvironment.getApplication());
        playing(player, 1f);
        BackgroundPlay.interactiveForTests = true;

        BackgroundPlay.leaving(screen);
        assertEquals("the leave hint comes before Instagram's own window may open", 0, BackgroundPlay.serviceStartsForTests);
        controller.pause();
        assertEquals(1, BackgroundPlay.serviceStartsForTests);
        assertTrue("the notification shows while Instagram still leaves", BackgroundPlay.shown());
        assertFalse(BackgroundPlay.active());

        controller.stop();
        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
        assertEquals("started before the screen stopped", 1, screen.startsBeforeStop);
        assertEquals("and only then", 1, BackgroundPlay.serviceStartsForTests);
        assertTrue(BackgroundPlay.shown());
    }

    /**
     * Android 18 limits the memory of an app that plays media with no screen showing. The pictures
     * HushGram keeps only for its own screens go as a session reaches the background, not while it
     * still leaves, and a session that never got there keeps them.
     */
    @Test
    public void theBackgroundEmptiesThePicturesOnlyScreensShow() {
        LruCache<String, Bitmap> pictures = new LruCache<>(4);
        BackgroundPlay.emptiedInTheBackground(pictures);
        pictures.put("a", Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888));

        leaveWith(player);
        players.playing.remove(player);
        BackgroundPlay.stopped(screen);
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals("a session that never reached the background keeps them", 1, pictures.size());

        leaveWith(player);
        assertEquals(1, pictures.size());
        BackgroundPlay.stopped(screen);
        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
        assertEquals(0, pictures.size());
        assertTrue("it plays on: " + players.calls, players.calls.isEmpty());
    }

    /** A screen pausing into picture in picture starts no service: the window plays on by itself. */
    @Test
    public void aScreenPausingIntoTheWindowStartsNoService() {
        BackgroundPlay.watch(RuntimeEnvironment.getApplication());
        playing(player, 1f);
        BackgroundPlay.interactiveForTests = true;
        BackgroundPlay.leaving(screen);
        screen.pip = true;

        controller.pause();
        BackgroundPlay.watchdog(screen);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(0, BackgroundPlay.serviceStartsForTests);
        assertFalse(BackgroundPlay.shown());
    }

    /**
     * Keep the window playing with the screen off (#497): a video in the picture in picture window
     * plays on as the screen goes off, its service started before the screen stops, and the screen
     * coming back on ends the session with the window still playing. It needs only its own switch.
     */
    @Test
    @Config(sdk = 37)
    public void theWindowKeepsPlayingWithTheScreenOff() {
        Settings.KEEP_PLAYING_IN_BACKGROUND.save(false);
        Settings.KEEP_WINDOW_PLAYING_SCREEN_OFF.save(true);
        try {
            BackgroundPlay.watch(RuntimeEnvironment.getApplication());
            playing(player, 1f);
            BackgroundPlay.interactiveForTests = true;
            screen.pip = true;
            controller.pause();
            assertEquals("going into the window keeps nothing", BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());

            BackgroundPlay.interactiveForTests = false;
            controller.stop();
            assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
            assertEquals("one start, while the window still showed", 1, BackgroundPlay.serviceStartsForTests);
            assertTrue("the stop's pause is held", BackgroundPlay.hold(player, "fragment_paused"));
            assertTrue(BackgroundPlay.keepsWindow(screen));

            BackgroundPlay.interactiveForTests = true;
            controller.start();
            assertTrue("the screen's start pauses it, and that's held too", BackgroundPlay.hold(player, "fragment_started"));
            assertTrue(BackgroundPlay.keepsWindow(screen));
            idleFor(BackgroundPlay.WAKE_SETTLE_MS);
            assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
            assertFalse(BackgroundPlay.keepsWindow(screen));
            assertTrue("it plays on in the window: " + players.calls, players.calls.isEmpty());
        } finally {
            Settings.KEEP_WINDOW_PLAYING_SCREEN_OFF.resetToDefault();
        }
    }

    /** The screen back on over the window: a video that paused anyway, some way no hook saw, plays again. */
    @Test
    @Config(sdk = 37)
    public void aWindowVideoThatPausedAsTheScreenCameBackPlaysAgain() {
        windowWithTheScreenOff();

        BackgroundPlay.interactiveForTests = true;
        controller.start();
        players.playing.remove(player);
        idleFor(BackgroundPlay.WAKE_SETTLE_MS);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(List.of("play"), players.calls);
        assertEquals(List.of(player), players.played);
    }

    /**
     * The screen back on over the window, as a phone does it (#497): the window's screen starts,
     * resumes for a moment still in the window, and pauses again. Its resume doesn't end the
     * session, so every pause on the way is held, and the video plays on once that settles.
     */
    @Test
    @Config(sdk = 37)
    public void theWindowsResumeAsTheScreenComesBackKeepsItPlaying() {
        windowWithTheScreenOff();

        BackgroundPlay.interactiveForTests = true;
        controller.start().resume();
        assertEquals("the resume in the window keeps the session", BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
        assertTrue(BackgroundPlay.hold(player, "fragment_resumed"));
        controller.pause();
        assertTrue("the pause after it is held too", BackgroundPlay.hold(player, "fragment_paused"));
        idleFor(BackgroundPlay.WAKE_SETTLE_MS);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertTrue("it plays on in the window: " + players.calls, players.calls.isEmpty());
    }

    /**
     * The screen back on over the window (#497): Instagram's Reels viewer resuming behind the window
     * takes the audio focus, and the window's video would pause for it. That focus is Instagram's
     * own, so the pause is held and the video plays on.
     */
    @Test
    @Config(sdk = 37)
    public void aFocusPauseAsTheScreenComesBackIsHeld() {
        windowWithTheScreenOff();

        BackgroundPlay.interactiveForTests = true;
        controller.start().resume();
        assertTrue("the focus pause is held", BackgroundPlay.hold(player, "pip_audio_focus_loss"));
        idleFor(BackgroundPlay.WAKE_SETTLE_MS);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertTrue("it plays on in the window: " + players.calls, players.calls.isEmpty());
    }

    /**
     * The screen turned off a second after the window opened (#497): Instagram's Reels viewer behind
     * the window takes the audio focus about then, and the window's video would pause for it as if
     * you paused it. That focus is Instagram's own, so the pause is held and the video plays on.
     */
    @Test
    @Config(sdk = 37)
    public void aFocusPauseJustAfterTheWindowOpensIsHeld() {
        windowWithTheScreenOff();
        idleFor(BackgroundPlay.OPEN_SETTLE_MS / 2);

        assertTrue("the focus pause is held", BackgroundPlay.hold(player, "pip_audio_focus_loss"));
        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
        assertTrue(BackgroundPlay.keepsWindow(screen));
        assertTrue("it plays on in the window: " + players.calls, players.calls.isEmpty());

        BackgroundPlay.interactiveForTests = true;
        controller.start();
        players.playing.remove(player);
        idleFor(BackgroundPlay.WAKE_SETTLE_MS);
        assertEquals("not a pause on purpose, so it plays again as the screen comes back", List.of(player), players.played);
    }

    /** The window opened full screen as the screen came back on: its resume ends the session at once, playing. */
    @Test
    @Config(sdk = 37)
    public void aWindowOpenedFullScreenAsTheScreenCameBackEndsAtOnce() {
        windowWithTheScreenOff();

        BackgroundPlay.interactiveForTests = true;
        controller.start();
        screen.pip = false;
        controller.resume();

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertFalse(BackgroundPlay.hold(player, "fragment_resumed"));
        idleFor(BackgroundPlay.WAKE_SETTLE_MS);
        assertTrue("nothing paused it: " + players.calls, players.calls.isEmpty());
    }

    /** One another app's audio focus paused stays paused when the screen comes back on. */
    @Test
    @Config(sdk = 37)
    public void aWindowVideoPausedOnPurposeStaysPaused() {
        windowWithTheScreenOff();
        // Past the moments after the window opened, when the focus is Instagram's own.
        idleFor(BackgroundPlay.OPEN_SETTLE_MS);
        assertFalse("a pause for the audio focus goes through", BackgroundPlay.hold(player, "audio_focus_loss"));
        players.playing.remove(player);

        BackgroundPlay.interactiveForTests = true;
        controller.start();
        idleFor(BackgroundPlay.WAKE_SETTLE_MS);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertTrue("not played again: " + players.calls, players.played.isEmpty());
    }

    /**
     * The window closed while the screen came back on: its pause was held, so its video is paused
     * then. And a screen gone dark again before then keeps the session as it was.
     */
    @Test
    @Config(sdk = 37)
    public void aWindowClosedAsTheScreenCameBackPausesAndADarkScreenKeepsIt() {
        windowWithTheScreenOff();
        BackgroundPlay.interactiveForTests = true;
        controller.start();
        BackgroundPlay.interactiveForTests = false;
        idleFor(BackgroundPlay.WAKE_SETTLE_MS);
        assertEquals("dark again, it holds on", BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
        assertTrue(BackgroundPlay.keepsWindow(screen));
        assertTrue(players.calls.isEmpty());

        BackgroundPlay.interactiveForTests = true;
        controller.stop().start();
        assertTrue(BackgroundPlay.hold(player, "fragment_paused"));
        screen.pip = false;
        idleFor(BackgroundPlay.WAKE_SETTLE_MS);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(List.of("pause"), players.calls);
    }

    /** A video playing in the picture in picture window, held as the screen goes off with the window's switch on. */
    private void windowWithTheScreenOff() {
        Settings.KEEP_PLAYING_IN_BACKGROUND.save(false);
        Settings.KEEP_WINDOW_PLAYING_SCREEN_OFF.save(true);
        BackgroundPlay.watch(RuntimeEnvironment.getApplication());
        playing(player, 1f);
        BackgroundPlay.interactiveForTests = true;
        screen.pip = true;
        controller.pause();
        BackgroundPlay.interactiveForTests = false;
        controller.stop();
        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
        assertTrue(BackgroundPlay.keepsWindow(screen));
    }

    /** With the window's switch off, the screen going off over the window keeps nothing, as before. */
    @Test
    @Config(sdk = 37)
    public void theWindowsSwitchOffKeepsNothing() {
        BackgroundPlay.watch(RuntimeEnvironment.getApplication());
        playing(player, 1f);
        BackgroundPlay.interactiveForTests = true;
        screen.pip = true;
        controller.pause();
        BackgroundPlay.interactiveForTests = false;
        controller.stop();

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(0, BackgroundPlay.serviceStartsForTests);
        assertFalse(BackgroundPlay.hold(player, "fragment_paused"));
    }

    /** A pause with the screen on, like scrolling to another tab, keeps nothing. */
    @Test
    public void aPauseWithTheScreenOnKeepsNothing() {
        BackgroundPlay.watch(RuntimeEnvironment.getApplication());
        playing(player, 1f);
        BackgroundPlay.interactiveForTests = true;

        controller.pause();

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertFalse(BackgroundPlay.hold(player, "fragment_paused"));
    }

    /**
     * A spring that sets off in the background is stepped about once a frame, so a story's slide to
     * the next one ends with Instagram hidden, and for {@link SpringSteps#KEEP_MS} only.
     */
    @Test
    public void aSpringInTheBackgroundGetsFrames() {
        background(player);
        Frames frames = new Frames();

        BackgroundPlay.springMoving(frames);
        idleFor(100);

        assertTrue("stepped about every 16 ms: " + frames.steps, frames.steps >= 5 && frames.steps <= 7);
        idleFor(SpringSteps.KEEP_MS);
        int stepped = frames.steps;
        idleFor(500);
        assertEquals("no steps past the keep", stepped, frames.steps);
        assertEquals(0, SpringSteps.keptForTests());
        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
    }

    /** With no session, or the switch off, a spring is Instagram's alone. */
    @Test
    public void aSpringOutsideASessionIsLeftAlone() {
        Frames frames = new Frames();
        BackgroundPlay.springMoving(frames);
        idleFor(100);
        assertEquals(0, frames.steps);

        background(player);
        Settings.KEEP_PLAYING_IN_BACKGROUND.save(false);
        BackgroundPlay.springMoving(frames);
        idleFor(100);
        assertEquals(0, frames.steps);
        assertEquals(0, SpringSteps.keptForTests());
    }

    /** While Instagram is still leaving it still draws, so the steps wait for it to be hidden. */
    @Test
    public void aSpringSetOffAsYouLeaveIsSteppedOnceHidden() {
        leaveWith(player);
        Frames frames = new Frames();
        BackgroundPlay.springMoving(frames);
        idleFor(100);
        assertEquals("the screen's own frames step it", 0, frames.steps);

        BackgroundPlay.stopped(screen);
        idleFor(100);
        assertTrue(String.valueOf(frames.steps), frames.steps >= 5);
    }

    /**
     * A slide that set off with Instagram on screen and still moves as you leave is stepped once
     * Instagram is hidden, so it ends and the next story plays.
     */
    @Test
    public void aSpringMovingAsYouLeaveIsSteppedOnceHidden() {
        Frames frames = new Frames();
        BackgroundPlay.springMoving(frames);
        idleFor(100);
        assertEquals("on screen, Instagram's own frames move it", 0, frames.steps);

        background(player);
        idleFor(100);

        assertTrue("stepped once hidden: " + frames.steps, frames.steps >= 5);
        idleFor(SpringSteps.KEEP_MS);
        assertEquals(0, SpringSteps.keptForTests());
    }

    /** One that set off more than {@link SpringSteps#KEEP_MS} before you left has come to rest, and isn't stepped. */
    @Test
    public void aSpringSetOffLongBeforeYouLeftIsLeftAlone() {
        Frames frames = new Frames();
        BackgroundPlay.springMoving(frames);
        idleFor(SpringSteps.KEEP_MS + 100);

        background(player);
        idleFor(100);

        assertEquals(0, frames.steps);
        assertEquals(0, SpringSteps.keptForTests());
    }

    /** With the switch off, a spring that set off before you left is Instagram's alone. */
    @Test
    public void aSpringSetOffWithTheSwitchOffIsntCarriedOn() {
        Settings.KEEP_PLAYING_IN_BACKGROUND.save(false);
        Frames frames = new Frames();
        BackgroundPlay.springMoving(frames);
        Settings.KEEP_PLAYING_IN_BACKGROUND.save(true);

        background(player);
        idleFor(100);

        assertEquals(0, frames.steps);
    }

    /** Coming back ends the steps with the session: the screen's frames take over. */
    @Test
    public void comingBackStopsTheSteps() {
        background(player);
        Frames frames = new Frames();
        BackgroundPlay.springMoving(frames);
        idleFor(50);
        assertTrue(frames.steps > 0);

        BackgroundPlay.resumed(screen);
        idle();
        int stepped = frames.steps;
        idleFor(200);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(stepped, frames.steps);
        assertEquals(0, SpringSteps.keptForTests());
    }

    /**
     * A step that throws is dropped and reported, and its frame goes back to the screen, so the system
     * isn't left started with no frame coming. The other springs keep going.
     */
    @Test
    public void aThrowingStepIsDropped() {
        background(player);
        Frames frames = new Frames();
        int[] thrown = {0};
        int[] screenFrames = {0};
        BackgroundPlay.springMoving((android.view.Choreographer.FrameCallback) time -> {
            if (thrown[0] == 0) {
                thrown[0]++;
                throw new IllegalStateException("test");
            }
            screenFrames[0]++;
        });
        BackgroundPlay.springMoving(frames);
        idleFor(100);

        assertEquals("stepped once, then dropped", 1, thrown[0]);
        assertEquals("its frame went back to the screen, once", 1, screenFrames[0]);
        assertTrue(frames.steps >= 5);
        assertEquals(1, SpringSteps.keptForTests());
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains("spring step"));
    }

    /** A looper like Rebound's, which asks the screen for its next frame last, keeps moving on the screen's frames after a step throws. */
    @Test
    public void aLooperWhoseStepThrowsStillGetsFrames() {
        background(player);
        SpringLooper looper = new SpringLooper();
        looper.throwNext = true;

        BackgroundPlay.springMoving(looper);
        idleFor(100);

        assertEquals(0, SpringSteps.keptForTests());
        assertEquals("the screen's frames carry it on to rest", SpringLooper.REST_AFTER, looper.steps);
    }

    /** A spring that sets itself off again on each step stops being stepped after {@link SpringSteps#RUN_MS}. */
    @Test
    public void aSpringThatKeepsSettingItselfOffStopsAfterARun() {
        background(player);
        Frames frames = new Frames();
        frames.onStep = () -> BackgroundPlay.springMoving(frames);

        BackgroundPlay.springMoving(frames);
        idleFor(SpringSteps.RUN_MS - 500);
        assertEquals("still stepped past the keep", 1, SpringSteps.keptForTests());
        idleFor(1_000);
        int stepped = frames.steps;
        idleFor(500);

        assertEquals("no steps past the run", stepped, frames.steps);
        assertEquals(0, SpringSteps.keptForTests());
        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
    }

    /**
     * Stories that end one after another set the viewer's springs off from outside a step, and each
     * start begins a new run, so a slide set off just before a run would end still finishes.
     */
    @Test
    public void aStartFromOutsideAStepBeginsANewRun() {
        background(player);
        Frames frames = new Frames();

        BackgroundPlay.springMoving(frames);
        for (int story = 0; story < 4; story++) {
            idleFor(2_000);
            BackgroundPlay.springMoving(frames);
        }
        idleFor(SpringSteps.RUN_MS - 8_000 - 200);
        BackgroundPlay.springMoving(frames);
        idleFor(400);
        int stepped = frames.steps;
        idleFor(100);

        assertTrue("still stepped past the first run's end: " + stepped + " then " + frames.steps, frames.steps > stepped);
        idleFor(SpringSteps.KEEP_MS);
        assertEquals(0, SpringSteps.keptForTests());
    }

    /**
     * A looper that asks the screen for its next frame and then throws gets that frame once, not twice,
     * so its springs still come to rest on the step they would have.
     */
    @Test
    public void aLooperThatPostsThenThrowsGetsOneFrame() {
        background(player);
        SpringLooper looper = new SpringLooper();
        looper.throwNext = true;
        looper.postBeforeThrow = true;

        BackgroundPlay.springMoving(looper);
        idleFor(100);

        assertEquals(0, SpringSteps.keptForTests());
        assertEquals("one frame a step, to rest", SpringLooper.REST_AFTER, looper.steps);
    }

    /**
     * A start one system's step makes for another carries on the stepping system's run, so a spring
     * whose own run began long ago still moves when a fresh slide sets it off (#497).
     */
    @Test
    public void aStartFromAnotherSystemsStepTakesThatSystemsRun() {
        background(player);
        Frames old = new Frames();
        boolean[] restarting = {true};
        old.onStep = () -> {
            if (restarting[0]) BackgroundPlay.springMoving(old);
        };
        BackgroundPlay.springMoving(old);
        idleFor(SpringSteps.RUN_MS - 300);
        restarting[0] = false;

        Frames slide = new Frames();
        slide.onStep = () -> {
            if (slide.steps == 1) BackgroundPlay.springMoving(old);
        };
        BackgroundPlay.springMoving(slide);
        idleFor(600);
        int stepped = old.steps;
        idleFor(100);

        assertTrue("still stepped past its own run's end: " + stepped + " then " + old.steps, old.steps > stepped);
    }

    /** Two springs that keep setting each other off share one run, and stop after {@link SpringSteps#RUN_MS}. */
    @Test
    public void twoSpringsSettingEachOtherOffStopAfterARun() {
        background(player);
        Frames first = new Frames();
        Frames second = new Frames();
        first.onStep = () -> BackgroundPlay.springMoving(second);
        second.onStep = () -> BackgroundPlay.springMoving(first);

        BackgroundPlay.springMoving(first);
        idleFor(SpringSteps.RUN_MS + 500);
        int stepped = first.steps + second.steps;
        idleFor(500);

        assertEquals("no steps past the run", stepped, first.steps + second.steps);
        assertEquals(0, SpringSteps.keptForTests());
    }

    /**
     * A spring that sets itself off again on each frame the screen gives Instagram's own looper, as on
     * a phone that still sends a hidden app frames, stops being stepped {@link SpringSteps#RUN_MS}
     * after the last start made outside any frame, and stays stopped while those frames go on.
     */
    @Test
    public void aSpringThatKeepsSettingItselfOffOnTheScreensFramesStopsAfterARun() {
        background(player);
        Frames frames = new Frames();
        frames.onStep = () -> BackgroundPlay.springMoving(frames);

        BackgroundPlay.springMoving(frames);
        screenFrames(frames, 4_000);
        // The viewer moves on to the next story: a start from outside any frame begins a new run.
        BackgroundPlay.springMoving(frames);
        screenFrames(frames, SpringSteps.RUN_MS - 500);
        assertEquals("still stepped inside the new run", 1, SpringSteps.keptForTests());
        screenFrames(frames, 1_000);
        int stepped = SpringSteps.stepsForTests;
        screenFrames(frames, 2_000);

        assertEquals("no steps past the run while the screen's frames go on", stepped, SpringSteps.stepsForTests);
        assertEquals(0, SpringSteps.keptForTests());
        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
    }

    /**
     * A step that throws still ends as a step, so the next start from outside one begins a new run
     * rather than taking on the run of the system that threw.
     */
    @Test
    public void aStartAfterAThrowingStepBeginsANewRun() {
        background(player);
        Frames thrower = new Frames();
        int[] throwOn = {-1};
        thrower.onStep = () -> {
            if (thrower.steps == throwOn[0]) throw new IllegalStateException("test");
            if (throwOn[0] < 0) BackgroundPlay.springMoving(thrower);
        };
        BackgroundPlay.springMoving(thrower);
        idleFor(SpringSteps.RUN_MS - 300);
        throwOn[0] = thrower.steps + 1;
        idleFor(450);
        assertEquals(0, SpringSteps.keptForTests());

        Frames slide = new Frames();
        BackgroundPlay.springMoving(slide);
        idleFor(100);

        assertTrue("the slide was stepped: " + slide.steps, slide.steps > 0);
    }

    /** A step that ends the session is the last one: the other springs aren't stepped after it. */
    @Test
    public void aStepThatEndsTheSessionIsTheLast() {
        background(player);
        Frames first = new Frames();
        Frames second = new Frames();
        first.onStep = () -> BackgroundPlay.resumed(screen);
        second.onStep = first.onStep;

        BackgroundPlay.springMoving(first);
        BackgroundPlay.springMoving(second);
        idleFor(100);

        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
        assertEquals(1, first.steps + second.steps);
        assertEquals(0, SpringSteps.keptForTests());
    }

    /** No hook throws into Instagram, whatever it's handed. */
    @Test
    public void nullsAreHarmless() {
        BackgroundPlay.springMoving(null);
        BackgroundPlay.springMoving(new Object());
        BackgroundPlay.started(null);
        BackgroundPlay.storyPrepared(null, null);
        BackgroundPlay.storyPrepared(null, new Object());
        BackgroundPlay.volume(null, 1f);
        assertFalse(BackgroundPlay.releasing(null, null));
        BackgroundPlay.restarted(null);
        BackgroundPlay.leaving(null);
        assertFalse(BackgroundPlay.hold(null, null));
        BackgroundPlay.pauseFromNotification();
        BackgroundPlay.playFromNotification();
        BackgroundPlay.tick();
        assertEquals(BackgroundPlay.Phase.IDLE, BackgroundPlay.phase());
    }

    private void playing(Object video, float volume) {
        BackgroundPlay.started(video);
        BackgroundPlay.volume(video, volume);
        players.playing.add(video);
    }

    private void leaveWith(Object video) {
        playing(video, 1f);
        BackgroundPlay.leaving(screen);
        assertEquals(BackgroundPlay.Phase.LEAVING, BackgroundPlay.phase());
    }

    private void background(Object video) {
        leaveWith(video);
        BackgroundPlay.stopped(screen);
        assertEquals(BackgroundPlay.Phase.BACKGROUND, BackgroundPlay.phase());
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void idleFor(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms));
    }

    /** For [ms], a frame every 100 ms from the screen to [frames], run as Instagram's own looper runs it. */
    private static void screenFrames(Frames frames, long ms) {
        for (long passed = 0; passed < ms; passed += 100) {
            frames.doFrame(System.nanoTime());
            idleFor(100);
        }
    }

    /** A spring system's frame callback that counts its steps, and runs [onStep] on each. */
    private static final class Frames implements android.view.Choreographer.FrameCallback {
        int steps;
        Runnable onStep;

        @Override
        public void doFrame(long frameTimeNanos) {
            steps++;
            if (onStep != null) onStep.run();
        }
    }

    /**
     * A started spring looper the way Rebound runs one: a step asks the screen for the next frame last,
     * until its springs come to rest after {@link #REST_AFTER} steps. Robolectric's screen frames can come
     * with no time passing, so one that never rested would keep idleFor from ever returning.
     */
    private static final class SpringLooper implements android.view.Choreographer.FrameCallback {
        static final int REST_AFTER = 5;
        int steps;
        boolean throwNext;
        boolean postBeforeThrow;

        @Override
        public void doFrame(long frameTimeNanos) {
            steps++;
            if (throwNext) {
                throwNext = false;
                if (postBeforeThrow) android.view.Choreographer.getInstance().postFrameCallback(this);
                throw new IllegalStateException("test");
            }
            if (steps < REST_AFTER) android.view.Choreographer.getInstance().postFrameCallback(this);
        }
    }

    /** A screen the test can put in picture in picture. */
    public static final class Screen extends Activity {
        boolean pip;
        /** The service starts counted as the screen began to stop, while it still showed. */
        int startsBeforeStop = -1;

        @Override
        public boolean isInPictureInPictureMode() {
            return pip;
        }

        @Override
        protected void onStop() {
            startsBeforeStop = BackgroundPlay.serviceStartsForTests;
            super.onStop();
        }
    }

    /** Players the test plays and pauses. Its pause asks the hook first, as the patched one does. */
    private static final class Players implements BackgroundPlay.Control {
        final Set<Object> playing = new HashSet<>();
        final List<String> calls = new ArrayList<>();
        final List<Boolean> heldOwnPause = new ArrayList<>();
        final List<Boolean> heldOwnRelease = new ArrayList<>();
        final List<Object> released = new ArrayList<>();
        /** Each player played, and each one whose pause went through, in order. */
        final List<Object> played = new ArrayList<>();
        final List<Object> pausedPlayers = new ArrayList<>();
        /** Whether a pause lets the player go too, as Instagram's can while its screen is going away. */
        boolean releaseOnPause;
        /** For a player, another Instagram lets go along with it, as one screen's players go together. */
        final Map<Object, Object> releasesWith = new HashMap<>();

        @Override
        public boolean playing(Object player) {
            return playing.contains(player);
        }

        /** Asks the hook first and, like the patched release, returns at once when it holds it. */
        @Override
        public void release(Object player, String reason) {
            boolean heldIt = BackgroundPlay.releasing(player, reason);
            heldOwnRelease.add(heldIt);
            if (heldIt) return;
            playing.remove(player);
            released.add(player);
            calls.add("release " + reason);
            Object along = releasesWith.remove(player);
            if (along != null) release(along, "along");
        }

        @Override
        public void pause(Object player) {
            boolean heldIt = BackgroundPlay.hold(player, BackgroundPlay.PAUSE_REASON);
            heldOwnPause.add(heldIt);
            if (heldIt) return;
            if (releaseOnPause) release(player, "paused");
            playing.remove(player);
            pausedPlayers.add(player);
            calls.add("pause");
        }

        /** Players whose play does nothing, as a story that ended or never loaded. */
        final Set<Object> stuck = new HashSet<>();
        /** Whether a play that starts the player calls the start hook, as the patched start does. */
        boolean startsOnPlay;

        @Override
        public void play(Object player) {
            played.add(player);
            calls.add("play");
            if (stuck.contains(player)) return;
            playing.add(player);
            if (startsOnPlay) BackgroundPlay.started(player);
        }
    }
}
