/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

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
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.reels.ReelAutoScroll;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Stop videos looping: the loop flag Instagram's video player hands its engine (#248, #175), and Loop this video (#610). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class StopLoopingTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** The id the Reels viewer's frame has in these tests. */
    private static final int VIEWER_ID = 0x7f0b0c8a;

    private final Object player = new Object();
    private ActivityController<Activity> controller;

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.STOP_VIDEO_LOOPING.save(true);
        StopLooping.autoScrollsForTests = false;
        StopLooping.reelsForTests = false;
        HookStatus.clear();
    }

    @After
    public void restore() {
        StopLooping.autoScrollsForTests = null;
        StopLooping.reelsForTests = null;
        StopLooping.forget();
        if (controller != null) controller.close();
        Built.stopLooping = true;
        Built.menuItems = false;
        Settings.HIDDEN_MENU_ITEMS.resetToDefault();
        Settings.STOP_VIDEO_LOOPING.resetToDefault();
        Settings.REPLAY_BUTTON.resetToDefault();
        Settings.REEL_AUTO_ADVANCE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** On, a video Instagram would loop plays once, and one it wouldn't loop stays that way. */
    @Test
    public void onAVideoPlaysOnce() {
        assertFalse(StopLooping.loop(player, 1));
        assertFalse(StopLooping.loop(player, 0));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(FamilyNames.STOP_LOOPING));
    }

    /** A nonzero flag of any value counts as Instagram's yes: the register can hold an int. */
    @Test
    public void anyNonzeroFlagIsAYes() {
        Settings.STOP_VIDEO_LOOPING.save(false);
        assertTrue(StopLooping.loop(player, 1));
        assertTrue(StopLooping.loop(player, 0x100));
        assertTrue(StopLooping.loop(player, -1));
    }

    /** Off, the engine gets Instagram's flag either way. */
    @Test
    public void offInstagramDecides() {
        Settings.STOP_VIDEO_LOOPING.save(false);
        assertTrue(StopLooping.loop(player, 1));
        assertFalse(StopLooping.loop(player, 0));
    }

    /** Paused, the engine gets Instagram's flag. */
    @Test
    public void pausedInstagramDecides() {
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue(StopLooping.loop(player, 1));
        assertFalse(StopLooping.loop(player, 0));
    }

    /**
     * While auto scroll moves Reels on, a reel in the Reels viewer still loops, since the scroller
     * waits for the loop. A video anywhere else still stops.
     */
    @Test
    public void autoScrollKeepsReelsLooping() {
        StopLooping.autoScrollsForTests = true;
        StopLooping.reelsForTests = true;
        assertTrue(StopLooping.loop(player, 1));
        assertFalse(StopLooping.loop(player, 0));

        StopLooping.reelsForTests = false;
        assertFalse(StopLooping.loop(player, 1));

        StopLooping.autoScrollsForTests = false;
        StopLooping.reelsForTests = true;
        assertFalse(StopLooping.loop(player, 1));
    }

    /**
     * Without Keep Reels auto scroll on in the build, nothing says Reels moves on by itself, so Move
     * on's saved switch alone doesn't count. The unpatched reels stub answers no.
     */
    @Test
    public void unpatchedBuildNeverKeepsTheLoop() {
        StopLooping.autoScrollsForTests = null;
        StopLooping.reelsForTests = null;
        Settings.REEL_AUTO_ADVANCE.save(true);
        assertFalse(StopLooping.autoScrolls());
        assertFalse(StopLooping.reels(player));
        assertFalse(StopLooping.loop(player, 1));
    }

    /**
     * Loop this video (#610): a video looped from its menu loops in each player playing it, even
     * where Instagram wouldn't loop it, and the players playing it are handed their flag again at
     * once. Stop looping this video takes it off the same way. Other videos still play once.
     */
    @Test
    @Config(shadows = {Built.class, Posts.class})
    public void aVideoLoopedFromItsMenuLoops() {
        Players players = new Players();
        StopLooping.access = players;
        Object looped = new Object();
        Object other = new Object();
        Object later = new Object();
        players.playing.put(looped, "3711_99");
        players.playing.put(other, "4802");
        players.playing.put(later, "3711");
        assertFalse(StopLooping.loop(looped, 1));
        assertFalse(StopLooping.loop(other, 1));

        assertFalse(StopLooping.looping("3711_42"));
        assertEquals(Boolean.TRUE, StopLooping.toggle("3711_42"));
        assertTrue(StopLooping.looping("3711_42"));
        assertEquals("only the player playing it is handed its flag again", List.of(looped), players.relooped);
        assertTrue(StopLooping.loop(looped, 1));
        assertTrue("whatever Instagram's flag says", StopLooping.loop(looped, 0));
        assertTrue("a player that starts it later loops it too", StopLooping.loop(later, 0));
        assertFalse("another video still plays once", StopLooping.loop(other, 1));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(StopLooping.LOOPED));

        players.relooped.clear();
        assertEquals(Boolean.FALSE, StopLooping.toggle("3711_42"));
        assertFalse(StopLooping.looping("3711_42"));
        assertEquals(List.of(looped, later), sorted(players.relooped, looped, later));
        assertFalse(StopLooping.loop(looped, 1));
        assertTrue(String.join("\n", HookStatus.report()).contains(StopLooping.UNLOOPED));
    }

    /**
     * A video that already stopped on its last frame plays again from the start when it's looped
     * from its menu, since a new flag alone doesn't move it (#610). One still playing, paused partway
     * or whose length isn't known is only handed its flag, and taking the loop off restarts nothing.
     */
    @Test
    @Config(shadows = {Built.class, Posts.class})
    public void anEndedVideoPlaysAgainWhenLooped() {
        Players players = new Players();
        StopLooping.access = players;
        Object ended = new Object();
        Object nearlyEnded = new Object();
        Object partway = new Object();
        Object unknown = new Object();
        Object elsewhere = new Object();
        for (Object one : List.of(ended, nearlyEnded, partway, unknown)) players.playing.put(one, "3711");
        players.playing.put(elsewhere, "4802");
        players.at.put(ended, new int[] {31_000, 31_000});
        players.at.put(nearlyEnded, new int[] {31_000 - StopLooping.END_MS, 31_000});
        players.at.put(partway, new int[] {12_000, 31_000});
        players.at.put(elsewhere, new int[] {9_000, 9_000});
        for (Object one : List.of(ended, nearlyEnded, partway, unknown, elsewhere)) StopLooping.loop(one, 1);

        assertEquals(Boolean.TRUE, StopLooping.toggle("3711_42"));
        assertEquals(List.of(ended, nearlyEnded), sorted(players.restarted, ended, nearlyEnded));
        assertEquals("each player showing it still gets its flag", 4, players.relooped.size());

        players.restarted.clear();
        assertEquals(Boolean.FALSE, StopLooping.toggle("3711_42"));
        assertTrue("taking the loop off restarts nothing", players.restarted.isEmpty());

        assertTrue(StopLooping.ended(ended));
        assertFalse(StopLooping.ended(partway));
        assertFalse("no length, no end", StopLooping.ended(unknown));
        assertEquals("the unpatched stub knows no length", -1, StopLooping.PATCHED.length(ended));
    }

    /** With the switch off, paused, or for media without an ID, the row changes nothing. */
    @Test
    @Config(shadows = {Built.class, Posts.class})
    public void aLoopNeedsTheSwitchAndAnId() {
        Players players = new Players();
        StopLooping.access = players;
        assertNull(StopLooping.toggle(new Object()));
        assertNull(StopLooping.toggle(" _5"));

        Settings.STOP_VIDEO_LOOPING.save(false);
        assertNull(StopLooping.toggle("3711_42"));
        assertFalse(StopLooping.offersRow(false));

        Settings.STOP_VIDEO_LOOPING.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertNull(StopLooping.toggle("3711_42"));
        assertTrue(players.relooped.isEmpty());
    }

    /**
     * The row is offered with the patch in the build and its switch on. A reel's menu leaves it out
     * while auto scroll keeps Reels looping anyway, and a feed menu keeps it.
     */
    @Test
    @Config(shadows = Built.class)
    public void theRowNeedsThePatchAndItsSwitch() {
        assertTrue(StopLooping.offersRow(false));
        assertTrue(StopLooping.offersRow(true));
        StopLooping.autoScrollsForTests = true;
        assertFalse(StopLooping.offersRow(true));
        assertTrue(StopLooping.offersRow(false));
        Built.stopLooping = false;
        assertFalse(StopLooping.offersRow(false));
    }

    /**
     * Auto scroll left on once isn't auto scroll moving Reels on now (#829). With Keep Reels auto
     * scroll on's switch off and Instagram's own check answering off, a reel in the Reels viewer stops
     * at its end and its menu offers Loop this video, though the last choice remembered is on. Once
     * the check answers on, the reel loops for the scroller and the row goes again.
     */
    @Test
    @Config(shadows = Built.class)
    public void aRememberedAutoScrollAloneDoesNotKeepReelsLooping() {
        StopLooping.autoScrollsForTests = null;
        StopLooping.reelsForTests = true;
        Built.reelAutoScroll = true;
        Settings.KEEP_REEL_AUTO_SCROLL.save(false);
        Settings.REEL_AUTO_SCROLL_ON.save(true);
        ReelAutoScroll.forgetForTests();
        try {
            assertFalse("Instagram's answer is off", ReelAutoScroll.answer(0));
            assertFalse(StopLooping.autoScrolls());
            assertFalse(StopLooping.loop(player, 1));
            assertTrue(StopLooping.offersRow(true));

            assertTrue("Instagram's answer is on", ReelAutoScroll.answer(1));
            assertTrue(StopLooping.autoScrolls());
            assertTrue(StopLooping.loop(player, 1));
            assertFalse(StopLooping.offersRow(true));
        } finally {
            Built.reelAutoScroll = false;
            ReelAutoScroll.forgetForTests();
            Settings.KEEP_REEL_AUTO_SCROLL.resetToDefault();
            Settings.REEL_AUTO_SCROLL_ON.resetToDefault();
        }
    }

    /** Unticking Loop this video in Three-dot menu items leaves the row off reels and feed videos (#707). */
    @Test
    @Config(shadows = Built.class)
    public void threeDotMenuItemsCanLeaveTheRowOut() {
        Settings.HIDDEN_MENU_ITEMS.save("LOOP");
        assertTrue("without Three-dot menu items in the build the saved list does nothing", StopLooping.offersRow(true));
        Built.menuItems = true;
        assertFalse(StopLooping.offersRow(true));
        assertFalse(StopLooping.offersRow(false));
        Settings.HIDDEN_MENU_ITEMS.save("REPORT,REMIX");
        assertTrue(StopLooping.offersRow(true));
        assertTrue(StopLooping.offersRow(false));
    }

    /** A media ID or a video source's ID, joined to its owner's or not, comes down to the media's own number. */
    @Test
    public void theNumberIsTheIdBeforeTheOwner() {
        assertEquals("3711", StopLooping.number("3711_42"));
        assertEquals("3711", StopLooping.number("3711"));
        assertEquals("3711", StopLooping.number(" 3711 _42"));
        assertNull(StopLooping.number(null));
        assertNull(StopLooping.number(""));
        assertNull(StopLooping.number("_42"));
    }

    // ------------------------------------------------------------------ Replay button at the end (#1071)

    /**
     * A screen like a feed post's: a frame holding a column that holds the 300 by 200 video, 20 from
     * the left and 100 down, so the frame is the nearest one above the video. Answers the frame.
     */
    private FrameLayout screenWith(View video) {
        controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        FrameLayout frame = new FrameLayout(activity);
        LinearLayout column = new LinearLayout(activity);
        column.setPadding(20, 100, 0, 0);
        column.addView(video, new LinearLayout.LayoutParams(300, 200));
        frame.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        activity.setContentView(frame, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ShadowLooper.idleMainLooper();
        assertTrue("the video is laid out", video.isAttachedToWindow() && video.getWidth() == 300);
        return frame;
    }

    private Players endedOnScreen(View video) {
        Settings.REPLAY_BUTTON.save(true);
        Players players = new Players();
        players.views.put(player, video);
        StopLooping.access = players;
        return players;
    }

    private static int size(View view) {
        return Math.round(StopLooping.REPLAY_SIZE * view.getResources().getDisplayMetrics().density);
    }

    /**
     * A video that played to its end gets a round button over its middle in the nearest frame above
     * it, named Replay for a screen reader, and it's counted.
     */
    @Test
    public void aVideoThatEndsGetsTheButtonOverItsMiddle() {
        View video = new View(RuntimeEnvironment.getApplication());
        FrameLayout frame = screenWith(video);
        endedOnScreen(video);
        StopLooping.playedToEnd(player);
        ShadowLooper.idleMainLooper();

        View button = StopLooping.Replay.of(player);
        assertNotNull(button);
        assertSame("in the frame", frame, button.getParent());
        int size = size(button);
        assertEquals(size, button.getLayoutParams().width);
        assertEquals(size, button.getLayoutParams().height);
        assertEquals("over the middle across", 20 + 150 - size / 2f, button.getTranslationX(), 0.01f);
        assertEquals("and down", 100 + 100 - size / 2f, button.getTranslationY(), 0.01f);
        assertEquals("Replay", button.getContentDescription().toString());
        assertTrue(button.isClickable());
        assertTrue(String.join("\n", HookStatus.report()).contains(StopLooping.REPLAY_SHOWN));
    }

    /** A tap plays the video again from the start through the player and takes the button away. */
    @Test
    public void aTapPlaysItAgainAndTheButtonGoes() {
        View video = new View(RuntimeEnvironment.getApplication());
        FrameLayout frame = screenWith(video);
        Players players = endedOnScreen(video);
        StopLooping.playedToEnd(player);
        ShadowLooper.idleMainLooper();
        View button = StopLooping.Replay.of(player);
        assertTrue(button.performClick());
        ShadowLooper.idleMainLooper();

        assertEquals(List.of(player), players.restarted);
        assertNull(StopLooping.Replay.of(player));
        assertEquals("off the screen", 1, frame.getChildCount());
        assertTrue(String.join("\n", HookStatus.report()).contains(StopLooping.REPLAYED));
    }

    /**
     * On a reel the button goes in the Reels viewer's own frame, above the overlay Instagram 458 lays
     * over each reel, which takes every tap on it for its pause: a tap on the button replays the reel
     * and Instagram's overlay never sees it.
     */
    @Test
    public void onAReelATapReachesTheButtonAboveInstagramsOverlay() {
        controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        FrameLayout viewer = new FrameLayout(activity);
        viewer.setId(VIEWER_ID);
        StopLooping.viewerIdForTests(activity, VIEWER_ID);
        FrameLayout reel = new FrameLayout(activity);
        FrameLayout videoFrame = new FrameLayout(activity);
        View video = new View(activity);
        videoFrame.addView(video, filling());
        reel.addView(videoFrame, filling());
        int[] overlayTouches = {0};
        View overlay = new View(activity);
        overlay.setOnTouchListener((touched, event) -> {
            overlayTouches[0]++;
            return true;
        });
        reel.addView(overlay, filling());
        viewer.addView(reel, filling());
        activity.setContentView(viewer, filling());
        ShadowLooper.idleMainLooper();
        assertTrue("the reel is laid out", video.isAttachedToWindow() && video.getWidth() > 0);
        Players players = endedOnScreen(video);
        StopLooping.playedToEnd(player);
        ShadowLooper.idleMainLooper();
        View button = StopLooping.Replay.of(player);
        assertNotNull(button);
        float x = button.getTranslationX() + size(button) / 2f, y = button.getTranslationY() + size(button) / 2f;

        tap(viewer, x, y);
        ShadowLooper.idleMainLooper();

        assertEquals("the tap replayed the reel", List.of(player), players.restarted);
        assertEquals("Instagram's overlay never saw it", 0, overlayTouches[0]);
        assertNull(StopLooping.Replay.of(player));
        assertEquals("the viewer's frame held the button", 1, viewer.getChildCount());
    }

    private static FrameLayout.LayoutParams filling() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    /** A finger down and up at [x], [y] in [root], handed through the views the way Android hands a tap. */
    private static void tap(ViewGroup root, float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, x, y, 0);
        try {
            root.dispatchTouchEvent(down);
            root.dispatchTouchEvent(up);
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    /** The player starting a video again, from anywhere, takes its button away. */
    @Test
    public void theNextLoopFlagTakesTheButtonAway() {
        View video = new View(RuntimeEnvironment.getApplication());
        FrameLayout frame = screenWith(video);
        endedOnScreen(video);
        StopLooping.playedToEnd(player);
        ShadowLooper.idleMainLooper();
        assertNotNull(StopLooping.Replay.of(player));

        StopLooping.loop(player, 1);
        ShadowLooper.idleMainLooper();
        assertNull(StopLooping.Replay.of(player));
        assertEquals(1, frame.getChildCount());
    }

    /** A second end of the same player keeps one button, not two. */
    @Test
    public void endingTwiceKeepsOneButton() {
        View video = new View(RuntimeEnvironment.getApplication());
        FrameLayout frame = screenWith(video);
        endedOnScreen(video);
        StopLooping.playedToEnd(player);
        StopLooping.playedToEnd(player);
        ShadowLooper.idleMainLooper();
        assertEquals("the column and one button", 2, frame.getChildCount());
    }

    /** The video scrolling off the screen, or out of the window, takes its button away on the next frame. */
    @Test
    public void theVideoLeavingTakesTheButtonAway() {
        View video = new View(RuntimeEnvironment.getApplication());
        FrameLayout frame = screenWith(video);
        endedOnScreen(video);
        StopLooping.playedToEnd(player);
        ShadowLooper.idleMainLooper();
        StopLooping.ReplayButton button = (StopLooping.ReplayButton) StopLooping.Replay.of(player);

        video.setVisibility(View.GONE);
        button.onPreDraw();
        assertNull(StopLooping.Replay.of(player));
        assertEquals(1, frame.getChildCount());
    }

    /** The button keeps to the video's middle as the screen scrolls. */
    @Test
    public void theButtonFollowsTheVideo() {
        View video = new View(RuntimeEnvironment.getApplication());
        screenWith(video);
        endedOnScreen(video);
        StopLooping.playedToEnd(player);
        ShadowLooper.idleMainLooper();
        StopLooping.ReplayButton button = (StopLooping.ReplayButton) StopLooping.Replay.of(player);
        float y = button.getTranslationY();

        ((View) video.getParent()).offsetTopAndBottom(-40);
        button.onPreDraw();
        assertEquals(y - 40, button.getTranslationY(), 0.01f);
    }

    /** With the switch off, Stop videos looping off or HushGram paused, an ended video gets nothing. */
    @Test
    public void offOrPausedNothingShows() {
        View video = new View(RuntimeEnvironment.getApplication());
        FrameLayout frame = screenWith(video);
        endedOnScreen(video);

        Settings.REPLAY_BUTTON.save(false);
        StopLooping.playedToEnd(player);
        ShadowLooper.idleMainLooper();
        assertNull(StopLooping.Replay.of(player));

        Settings.REPLAY_BUTTON.save(true);
        Settings.STOP_VIDEO_LOOPING.save(false);
        StopLooping.playedToEnd(player);
        ShadowLooper.idleMainLooper();
        assertNull("it waits for Stop videos looping", StopLooping.Replay.of(player));

        Settings.STOP_VIDEO_LOOPING.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        StopLooping.playedToEnd(player);
        ShadowLooper.idleMainLooper();
        assertNull(StopLooping.Replay.of(player));
        assertEquals(1, frame.getChildCount());
    }

    /** An ended video with no view on screen, or an unpatched build's empty view, is counted and gets nothing. */
    @Test
    public void noVideoOnScreenIsCounted() {
        Settings.REPLAY_BUTTON.save(true);
        StopLooping.access = new Players();
        StopLooping.playedToEnd(player);
        ShadowLooper.idleMainLooper();
        assertNull(StopLooping.Replay.of(player));
        assertTrue(String.join("\n", HookStatus.report()).contains(StopLooping.REPLAY_NO_VIEW));

        StopLooping.access = StopLooping.PATCHED;
        assertNull("the unpatched stub has no view", StopLooping.view(player));
        StopLooping.playedToEnd(player);
        ShadowLooper.idleMainLooper();
        assertNull(StopLooping.Replay.of(player));
    }

    /** Nothing reaches the hook, a null player included, that makes it throw. */
    @Test
    public void aNullPlayerDoesNothing() {
        Settings.REPLAY_BUTTON.save(true);
        StopLooping.playedToEnd(null);
        ShadowLooper.idleMainLooper();
        assertFalse(String.join("\n", HookStatus.report()).contains("replay button"));
    }

    /** [seen] in the order of [order], since players are kept in no order. */
    private static List<Object> sorted(List<Object> seen, Object... order) {
        List<Object> sorted = new ArrayList<>();
        for (Object one : order) if (seen.contains(one)) sorted.add(one);
        assertEquals("handed more than once, or one not asked for: " + seen, seen.size(), sorted.size());
        return sorted;
    }

    /** Players, the media ID each plays and where each is in it, standing in for the patch's readers. */
    private static final class Players implements StopLooping.Player {
        final Map<Object, String> playing = new IdentityHashMap<>();
        final Map<Object, int[]> at = new IdentityHashMap<>();
        final List<Object> relooped = new ArrayList<>();
        final List<Object> restarted = new ArrayList<>();

        @Override
        public String videoId(Object player) {
            return playing.get(player);
        }

        @Override
        public void reloop(Object player) {
            relooped.add(player);
        }

        @Override
        public int position(Object player) {
            int[] where = at.get(player);
            return where == null ? -1 : where[0];
        }

        @Override
        public int length(Object player) {
            int[] where = at.get(player);
            return where == null ? -1 : where[1];
        }

        @Override
        public void restart(Object player) {
            restarted.add(player);
        }

        final Map<Object, View> views = new IdentityHashMap<>();

        @Override
        public View view(Object player) {
            return views.get(player);
        }
    }

    /** This build has Stop videos looping, as the patch writes its status method. */
    @Implements(value = SettingsStatus.class, isInAndroidSdk = false)
    public static class Built {
        static boolean stopLooping = true;
        static boolean menuItems;
        static boolean reelAutoScroll;

        @Implementation protected static boolean stopLooping() { return stopLooping; }

        @Implementation protected static boolean menuItems() { return menuItems; }

        @Implementation protected static boolean reelAutoScroll() { return reelAutoScroll; }
    }

    /** A post here is its media ID, as a String. */
    @Implements(value = InstagramMedia.class, isInAndroidSdk = false)
    public static class Posts {
        @Implementation protected static String mediaId(Object media) { return media instanceof String ? (String) media : null; }
    }
}
