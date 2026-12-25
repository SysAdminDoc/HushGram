/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.time.Duration;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/**
 * #992: a reel's long press sheet opening by itself right after a swipe to the next reel. The reel's
 * GestureDetector posts its long press when a finger goes down, and only a move, a lift or a cancel
 * it sees takes it back. Here the reels pager takes the swipe and the reel loses the cancel it gets
 * in its place, so the detector never hears the gesture end, the way the reporters' long press fires
 * half a second after the finger lifted. The activity hands every touch to the touch hook first, as
 * the patched IgFragmentActivity does, and the listener asks {@link ReelLongPress#stale} first, as the
 * patch makes Instagram's reel listener and its subclass do.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelLongPressTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** The reel's screen: every touch goes to the touch hook before any view, as IgFragmentActivity's does once patched. */
    public static final class Host extends Activity {
        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            ReelTapAndVolume.touch(this, event);
            return super.dispatchTouchEvent(event);
        }
    }

    /** The reel's touch listener: its long press opens the sheet, after the question the patch puts first. */
    static class Listener extends GestureDetector.SimpleOnGestureListener {
        int sheets;

        @Override
        public boolean onDown(MotionEvent event) {
            return true;
        }

        @Override
        public void onLongPress(MotionEvent event) {
            if (ReelLongPress.stale(this, event)) return;
            sheets++;
        }
    }

    /** The subclass the Reels tab uses: its own long press asks, opens the sheet through its handlers, then calls the listener's. */
    static final class SheetListener extends Listener {
        int handled;

        @Override
        public void onLongPress(MotionEvent event) {
            if (ReelLongPress.stale(this, event)) return;
            handled++;
            super.onLongPress(event);
        }
    }

    /** A reel handing its touches to the listener's detector, which loses the cancel the pager sends it. */
    static final class Reel extends View {
        private final GestureDetector detector;

        Reel(Context context, Listener listener) {
            super(context);
            detector = new GestureDetector(context, listener);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) return true;
            detector.onTouchEvent(event);
            return true;
        }
    }

    /** The reels pager: a drag past the touch slop is its own, and the reel under it gets a cancel. */
    static final class Pager extends FrameLayout {
        private final int slop;
        private float downY;
        private boolean dragging;

        Pager(Context context) {
            super(context);
            slop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downY = event.getY();
                dragging = false;
                return false;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE && Math.abs(event.getY() - downY) > slop) dragging = true;
            return dragging;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            return true;
        }
    }

    private Host host;
    private SheetListener listener;
    private Reel reel;
    private float x;
    private float bottom;
    private float height;

    @Before
    public void open() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        ReelLongPress.forget();
        host = Robolectric.buildActivity(Host.class).setup().get();
        Pager pager = new Pager(host);
        listener = new SheetListener();
        reel = new Reel(host, listener);
        pager.addView(reel, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        host.setContentView(pager);
        idle(50);
        int[] at = new int[2];
        reel.getLocationInWindow(at);
        assertTrue("the reel is laid out", reel.getHeight() > 100);
        x = at[0] + reel.getWidth() / 2f;
        height = reel.getHeight();
        bottom = at[1] + height * 0.85f;
    }

    @After
    public void restore() {
        ReelLongPress.forget();
        LongPressButtons.reelForTests(null);
        Settings.REEL_HOLD_TO_PAUSE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        BaseSettings.DEBUG.resetToDefault();
        PauseForTests.resume();
        HookStatus.clear();
        LogBufferManager.clearLogBuffer();
    }

    /**
     * The swipe to the next reel: the finger goes down, moves well past the slop as the pager takes the
     * drag, and lifts. The reel's detector never hears it end, and with the main looper idle for 1.5 s
     * its long press still comes, after the lift. No sheet opens, and the count says why.
     */
    @Test
    public void aLongPressAfterTheSwipeLiftedOpensNothing() {
        long down = swipeAndLift();
        idle(1500);

        assertEquals("the subclass's sheet", 0, listener.handled);
        assertEquals("the listener's sheet", 0, listener.sheets);
        assertEquals("the gesture ended", down + 48, ReelLongPress.endOf(down));
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(ReelLongPress.NO_FINGER + " 1"));
    }

    /** The same swipe ended by a cancel, as when the screen takes the gesture away, opens nothing either. */
    @Test
    public void aLongPressAfterACancelledSwipeOpensNothing() {
        long down = SystemClock.uptimeMillis();
        send(down, down, MotionEvent.ACTION_DOWN, bottom);
        send(down, down + 16, MotionEvent.ACTION_MOVE, bottom - height * 0.2f);
        send(down, down + 32, MotionEvent.ACTION_CANCEL, bottom - height * 0.4f);
        idle(1500);

        assertEquals(0, listener.handled);
        assertEquals(0, listener.sheets);
    }

    /** A finger held still on a reel still opens the sheet, once through the subclass and once through the listener. */
    @Test
    public void aFingerHeldStillStillOpensTheSheet() {
        BaseSettings.DEBUG.save(true);
        LogBufferManager.clearLogBuffer();
        long down = SystemClock.uptimeMillis();
        send(down, down, MotionEvent.ACTION_DOWN, bottom);
        idle(700);

        assertEquals(1, listener.handled);
        assertEquals(1, listener.sheets);
        assertEquals(ReelLongPress.STILL_DOWN, ReelLongPress.endOf(down));
        String report = HookStatus.report().toString();
        assertFalse(report, report.contains(ReelLongPress.NO_FINGER));
        assertFalse(report, report.contains(ReelLongPress.MOVED));
        String log = LogBufferManager.buildExportText();
        // The subclass and the listener it calls ask about one long press, which logs once.
        assertEquals(log, 1, occurrences(log, "Reel long press: from "));
        assertTrue(log, log.contains("GestureDetector"));
        assertTrue(log, log.contains(", a finger was down"));
        send(down, down + 800, MotionEvent.ACTION_UP, bottom);
    }

    /** A swipe that lifted and then a new finger held still: the new one's long press opens the sheet. */
    @Test
    public void aHeldPressAfterASwipeStillOpens() {
        swipeAndLift();
        idle(1500);
        assertEquals(0, listener.handled);

        long down = SystemClock.uptimeMillis();
        send(down, down, MotionEvent.ACTION_DOWN, bottom);
        idle(700);

        assertEquals(1, listener.handled);
        assertEquals(1, listener.sheets);
        send(down, down + 800, MotionEvent.ACTION_UP, bottom);
    }

    /** A slow swipe whose finger is still down when the long press comes, far from where it went down, opens nothing. */
    @Test
    public void aLongPressDuringASlowSwipeOpensNothing() {
        long down = SystemClock.uptimeMillis();
        send(down, down, MotionEvent.ACTION_DOWN, bottom);
        send(down, down + 16, MotionEvent.ACTION_MOVE, bottom - height * 0.2f);
        send(down, down + 32, MotionEvent.ACTION_MOVE, bottom - height * 0.4f);
        idle(1500);

        assertEquals(0, listener.handled);
        assertEquals(0, listener.sheets);
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(ReelLongPress.MOVED + " 1"));
        send(down, down + 1600, MotionEvent.ACTION_UP, bottom - height * 0.4f);
    }

    /** A touch the screen never saw, handed to the reel straight, keeps Instagram's long press. */
    @Test
    public void aTouchTheScreenNeverSawKeepsItsLongPress() {
        long down = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, bottom, 0);
        reel.dispatchTouchEvent(event);
        event.recycle();
        idle(700);

        assertEquals(1, listener.handled);
        assertEquals(ReelLongPress.NEVER_SEEN, ReelLongPress.endOf(down));
    }

    /**
     * Paused, HushGram leaves the late long press to Instagram without counting it or a debug line,
     * so a paused start reads as stock (#991).
     */
    @Test
    public void pausedItLeavesItToInstagramSilently() {
        BaseSettings.DEBUG.save(true);
        LogBufferManager.clearLogBuffer();
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        swipeAndLift();
        idle(1500);

        assertEquals(1, listener.handled);
        assertEquals(1, listener.sheets);
        assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains(ReelLongPress.NO_FINGER));
        String log = LogBufferManager.buildExportText();
        assertFalse(log, log.contains("Reel long press"));
    }

    /** Debug logging names who fired the late long press and that no finger was down. */
    @Test
    public void debugLoggingNamesWhoFiredItAndThatNoFingerWasDown() {
        BaseSettings.DEBUG.save(true);
        LogBufferManager.clearLogBuffer();
        swipeAndLift();
        idle(1500);

        String log = LogBufferManager.buildExportText();
        assertEquals(log, 1, occurrences(log, "Reel long press: from "));
        assertTrue(log, log.contains("GestureDetector"));
        assertTrue(log, log.contains("no finger was down (lifted "));
        assertTrue(log, log.contains(", dropped"));
    }

    /** Who fired it is the three calls under the listener's long presses, as class and method. */
    @Test
    public void whoSkipsItsOwnFramesAndTheLongPresses() {
        StackTraceElement[] stack = {
                new StackTraceElement("dalvik.system.VMStack", "getThreadStackTrace", null, -2),
                new StackTraceElement("java.lang.Thread", "getStackTrace", null, 1),
                new StackTraceElement(ReelLongPress.class.getName() + "$$ExternalSyntheticLambda1", "buildMessageString", null, 2),
                new StackTraceElement("app.hushgram.extension.shared.Logger", "printDebug", null, 3),
                new StackTraceElement(ReelLongPress.class.getName(), "stale", null, 4),
                new StackTraceElement("X.0Ikq", "onLongPress", null, 5),
                new StackTraceElement("X.0Ijz", "onLongPress", null, 6),
                new StackTraceElement("android.view.GestureDetector", "dispatchLongPress", null, 7),
                new StackTraceElement("android.view.GestureDetector$GestureHandler", "handleMessage", null, 8),
                new StackTraceElement("android.os.Handler", "dispatchMessage", null, 9),
                new StackTraceElement("android.os.Looper", "loop", null, 10),
        };
        assertEquals("GestureDetector.dispatchLongPress < GestureDetector$GestureHandler.handleMessage < Handler.dispatchMessage",
                ReelLongPress.who(stack));
        assertEquals("an unknown caller", ReelLongPress.who(new StackTraceElement[0]));
    }

    /**
     * #187: a held long press that went on to Instagram is the one a sheet showing now follows, until a
     * second has passed or a new finger went down; a long press that was dropped never is.
     */
    @Test
    public void aSheetFollowsOnlyTheLongPressThatWentOn() {
        assertFalse("nothing pressed yet", ReelLongPress.pressing());
        long down = SystemClock.uptimeMillis();
        send(down, down, MotionEvent.ACTION_DOWN, bottom);
        idle(700);
        assertEquals(1, listener.sheets);
        assertTrue("the held press's sheet", ReelLongPress.pressing());
        send(down, down + 700, MotionEvent.ACTION_UP, bottom);
        assertTrue("a lift right after still leaves the sheet that press's", ReelLongPress.pressing());
        idle(ReelLongPress.SHEET_FOLLOWS_MS);
        assertFalse("a sheet a second later comes from something else", ReelLongPress.pressing());

        long second = SystemClock.uptimeMillis();
        send(second, second, MotionEvent.ACTION_DOWN, bottom);
        idle(700);
        assertTrue(ReelLongPress.pressing());
        send(second, second + 700, MotionEvent.ACTION_UP, bottom);
        long tap = SystemClock.uptimeMillis() + 1;
        send(tap, tap, MotionEvent.ACTION_DOWN, bottom);
        assertFalse("a new finger went down since", ReelLongPress.pressing());
        send(tap, tap + 50, MotionEvent.ACTION_UP, bottom);
        idle(100);

        swipeAndLift();
        idle(1500);
        assertEquals("the swipe's long press was dropped", 2, listener.sheets);
        assertFalse("so no sheet follows it", ReelLongPress.pressing());
    }

    /** The reel on screen for Hold a reel to pause it: plays until paused, counting its pauses and plays. */
    static final class HeldReel implements LongPressButtons.Reel {
        final Object controller = new Object();
        int playing = 1;
        int pauses;
        int resumes;

        @Override
        public Object controller() {
            return controller;
        }

        @Override
        public int playing(Object controller) {
            return playing;
        }

        @Override
        public void pause(Object controller) {
            pauses++;
            playing = 0;
        }

        @Override
        public void resume(Object controller) {
            resumes++;
            playing = 1;
        }
    }

    /**
     * Hold a reel to pause it: a finger held still on a playing reel pauses it through the reel's own pause and
     * Instagram's long press never runs, so no sheet comes and none is taken for that press's. The lift plays it again.
     */
    @Test
    public void aHoldPausesAPlayingReelUntilTheFingerLifts() {
        HeldReel held = holdToPause();
        BaseSettings.DEBUG.save(true);
        LogBufferManager.clearLogBuffer();
        long down = SystemClock.uptimeMillis();
        send(down, down, MotionEvent.ACTION_DOWN, bottom);
        idle(700);

        assertEquals("the subclass's long press", 0, listener.handled);
        assertEquals("the listener's sheet", 0, listener.sheets);
        assertEquals(1, held.pauses);
        assertEquals("still held", 0, held.resumes);
        assertFalse("no sheet follows a held press", ReelLongPress.pressing());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(ReelLongPress.HELD + " 1"));
        assertFalse(report, report.contains(ReelLongPress.NO_FINGER));

        send(down, down + 2000, MotionEvent.ACTION_UP, bottom);
        assertEquals(1, held.resumes);
        String log = LogBufferManager.buildExportText();
        assertTrue(log, log.contains("a finger was down on a playing reel, paused until it lifts"));
        assertTrue(log, log.contains("Reel hold: the finger lifted, the reel plays again"));

        // The next hold pauses it again, and its own lift plays it again.
        long next = SystemClock.uptimeMillis() + 10;
        send(next, next, MotionEvent.ACTION_DOWN, bottom);
        idle(700);
        assertEquals(2, held.pauses);
        send(next, next + 900, MotionEvent.ACTION_UP, bottom);
        assertEquals(2, held.resumes);
    }

    /** A hold the screen takes away ends with a cancel, which plays the reel again too. */
    @Test
    public void aCancelledHoldPlaysTheReelAgain() {
        HeldReel held = holdToPause();
        long down = SystemClock.uptimeMillis();
        send(down, down, MotionEvent.ACTION_DOWN, bottom);
        idle(700);
        assertEquals(1, held.pauses);

        send(down, down + 1000, MotionEvent.ACTION_CANCEL, bottom);
        assertEquals(1, held.resumes);
        assertEquals(0, listener.sheets);
    }

    /** A paused reel's hold is Instagram's long press, and its lift plays nothing. */
    @Test
    public void aPausedReelKeepsInstagramsLongPress() {
        HeldReel held = holdToPause();
        held.playing = 0;
        long down = SystemClock.uptimeMillis();
        send(down, down, MotionEvent.ACTION_DOWN, bottom);
        idle(700);

        assertEquals(1, listener.handled);
        assertEquals(1, listener.sheets);
        assertEquals(0, held.pauses);
        send(down, down + 800, MotionEvent.ACTION_UP, bottom);
        assertEquals(0, held.resumes);
    }

    /** With the switch off, a hold on a playing reel is Instagram's long press. */
    @Test
    public void theSwitchStartsOffAndOffAHoldIsInstagrams() {
        assertFalse(Settings.REEL_HOLD_TO_PAUSE.get());
        HeldReel held = new HeldReel();
        LongPressButtons.reelForTests(held);
        long down = SystemClock.uptimeMillis();
        send(down, down, MotionEvent.ACTION_DOWN, bottom);
        idle(700);

        assertEquals(1, listener.sheets);
        assertEquals(0, held.pauses);
        send(down, down + 800, MotionEvent.ACTION_UP, bottom);
        assertEquals(0, held.resumes);
    }

    /** A reel something else played during the hold, or one whose end never came here, isn't played again. */
    @Test
    public void onlyTheHoldsOwnLiftPlaysAReelItStillHolds() {
        HeldReel held = holdToPause();
        long down = SystemClock.uptimeMillis();
        send(down, down, MotionEvent.ACTION_DOWN, bottom);
        idle(700);
        held.playing = 1;
        send(down, down + 800, MotionEvent.ACTION_UP, bottom);
        assertEquals("it already played", 0, held.resumes);

        long lost = SystemClock.uptimeMillis() + 10;
        send(lost, lost, MotionEvent.ACTION_DOWN, bottom);
        idle(700);
        assertEquals(2, held.pauses);
        // Its lift never reached the screen, and a new finger goes down and lifts.
        long tap = SystemClock.uptimeMillis() + 10;
        send(tap, tap, MotionEvent.ACTION_DOWN, bottom);
        send(tap, tap + 50, MotionEvent.ACTION_UP, bottom);
        send(lost, tap + 60, MotionEvent.ACTION_UP, bottom);
        assertEquals(0, held.resumes);
    }

    private HeldReel holdToPause() {
        HeldReel held = new HeldReel();
        LongPressButtons.reelForTests(held);
        Settings.REEL_HOLD_TO_PAUSE.save(true);
        return held;
    }

    /** A null event or one with no gesture is left alone and never throws. */
    @Test
    public void nothingToCheckIsLeftAlone() {
        assertFalse(ReelLongPress.stale(null, null));
        assertFalse(ReelLongPress.stale(new Object(), null));
        ReelLongPress.finger(null, null);
        ReelLongPress.finger(host, null);
    }

    /** The finger goes down low on the reel, the pager takes the drag upward, and it lifts 48 ms later. */
    private long swipeAndLift() {
        long down = SystemClock.uptimeMillis();
        send(down, down, MotionEvent.ACTION_DOWN, bottom);
        send(down, down + 16, MotionEvent.ACTION_MOVE, bottom - height * 0.2f);
        send(down, down + 32, MotionEvent.ACTION_MOVE, bottom - height * 0.4f);
        send(down, down + 48, MotionEvent.ACTION_UP, bottom - height * 0.6f);
        return down;
    }

    private void send(long down, long when, int action, float y) {
        MotionEvent event = MotionEvent.obtain(down, when, action, x, y, 0);
        host.dispatchTouchEvent(event);
        event.recycle();
    }

    private static void idle(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    private static int occurrences(String text, String part) {
        int count = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + part.length())) count++;
        return count;
    }
}
