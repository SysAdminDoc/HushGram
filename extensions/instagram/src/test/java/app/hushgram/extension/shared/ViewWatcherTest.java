/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.view.ViewTreeObserver;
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

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import app.hushgram.extension.instagram.feed.CommentEmojiRow;
import app.hushgram.extension.instagram.feed.ReelCorners;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.stories.StoryProgressBar;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** One activity's frames shared by every helper: one listener of each kind, each member told of its own layouts. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ViewWatcherTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private ActivityController<Activity> controller;
    private Activity activity;
    private FrameLayout root;
    private final List<Member> members = new ArrayList<>();

    /** A member that notes what each pre-draw told it, and asks for a redraw when told to. */
    private final class Member implements ViewWatcher.Member {
        final List<Boolean> laidOut = new ArrayList<>();
        boolean wanted = true;
        boolean redraw;
        boolean leaveInPreDraw;
        boolean follows;

        Member() {
            members.add(this);
        }

        @Override
        public boolean wanted() {
            return wanted;
        }

        @Override
        public boolean followsScrolls() {
            return follows;
        }

        @Override
        public boolean preDraw(Activity owner, boolean laidOut) {
            this.laidOut.add(laidOut);
            if (leaveInPreDraw) ViewWatcher.leave(owner, this);
            return redraw;
        }
    }

    @Before
    public void prepare() {
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = controller.get();
        root = new FrameLayout(activity);
        activity.setContentView(root);
        shadowOf(Looper.getMainLooper()).idle();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @After
    public void restore() {
        for (Member member : members) ViewWatcher.leave(activity, member);
        CommentEmojiRow.resetForTests();
        ReelCorners.resetForTests();
        StoryProgressBar.resetForTests();
        Settings.HIDE_COMMENT_EMOJI_ROW.resetToDefault();
        Settings.ROUNDED_REEL_CORNERS.resetToDefault();
        Settings.THICKER_STORY_BAR.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    private ViewTreeObserver tree() {
        return activity.getWindow().getDecorView().getViewTreeObserver();
    }

    /** How many listeners the window's observer holds in [field], one of its listener lists. */
    private int listeners(String field) throws Exception {
        Field list = ViewTreeObserver.class.getDeclaredField(field);
        list.setAccessible(true);
        Object held = list.get(tree());
        if (held == null) return 0;
        Method size = held.getClass().getDeclaredMethod("size");
        size.setAccessible(true);
        return (Integer) size.invoke(held);
    }

    private int preDraws() throws Exception {
        return listeners("mOnPreDrawListeners");
    }

    private int layouts() throws Exception {
        return listeners("mOnGlobalLayoutListeners");
    }

    /** One frame's pre-draw on the window. True when a listener canceled the frame. */
    private boolean frame() {
        return tree().dispatchOnPreDraw();
    }

    /** Tells the window something in it scrolled, as Android does while it draws the frame after a scroll. */
    private void scrolled() throws Exception {
        Method dispatch = ViewTreeObserver.class.getDeclaredMethod("dispatchOnScrollChanged");
        dispatch.setAccessible(true);
        dispatch.invoke(tree());
    }

    @Test
    public void aScrollCountsAsALayoutOnlyForAMemberThatFollowsScrolls() throws Exception {
        int scrolls = listeners("mOnScrollChangedListeners");
        Member follower = new Member();
        follower.follows = true;
        Member still = new Member();
        ViewWatcher.join(activity, follower);
        ViewWatcher.join(activity, still);
        assertEquals(scrolls + 1, listeners("mOnScrollChangedListeners"));
        frame();

        scrolled();
        frame();
        frame();

        assertEquals(List.of(true, true, false), follower.laidOut);
        assertEquals(List.of(true, false, false), still.laidOut);
        ViewWatcher.leave(activity, follower);
        ViewWatcher.leave(activity, still);
        assertEquals(scrolls, listeners("mOnScrollChangedListeners"));
    }

    @Test
    public void aScrollAsksForOneMoreFrameSoAListThatStoppedThereIsLookedAt() throws Exception {
        View decor = activity.getWindow().getDecorView();
        Member still = new Member();
        ViewWatcher.join(activity, still);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        shadowOf(decor).clearWasInvalidated();
        scrolled();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        assertFalse("with no member following scrolls, no frame is asked for", shadowOf(decor).wasInvalidated());

        Member follower = new Member();
        follower.follows = true;
        ViewWatcher.join(activity, follower);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        shadowOf(decor).clearWasInvalidated();
        scrolled();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));

        assertTrue("one more frame is asked for", shadowOf(decor).wasInvalidated());
    }

    @Test
    public void threeMembersShareOneListenerOfEachKindUntilTheLastLeaves() throws Exception {
        int preDraws = preDraws();
        int layouts = layouts();
        Member first = new Member();
        Member second = new Member();
        Member third = new Member();

        ViewWatcher.join(activity, first);
        ViewWatcher.join(activity, second);
        ViewWatcher.join(activity, third);
        ViewWatcher.join(activity, second);

        assertEquals(preDraws + 1, preDraws());
        assertEquals(layouts + 1, layouts());
        assertTrue(ViewWatcher.listening(activity, first));
        assertTrue(ViewWatcher.listening(activity, third));

        ViewWatcher.leave(activity, first);
        ViewWatcher.leave(activity, third);
        assertEquals("one member left keeps the listeners", preDraws + 1, preDraws());
        assertFalse(ViewWatcher.joined(activity, first));
        assertTrue(ViewWatcher.listening(activity, second));

        ViewWatcher.leave(activity, second);
        assertEquals(preDraws, preDraws());
        assertEquals(layouts, layouts());
        assertFalse(ViewWatcher.joined(activity, second));
    }

    @Test
    public void eachMemberHearsOfALayoutOnceAndFromItsFirstFrame() {
        Member early = new Member();
        ViewWatcher.join(activity, early);
        frame();
        frame();

        Member late = new Member();
        ViewWatcher.join(activity, late);
        frame();
        tree().dispatchOnGlobalLayout();
        frame();
        frame();

        assertEquals(List.of(true, false, false, true, false), early.laidOut);
        assertEquals(List.of(true, true, false), late.laidOut);
    }

    @Test
    public void anyMemberThatChangedTheScreenCancelsTheFrameAndOthersStillRun() {
        Member quiet = new Member();
        Member changer = new Member();
        Member after = new Member();
        ViewWatcher.join(activity, quiet);
        ViewWatcher.join(activity, changer);
        ViewWatcher.join(activity, after);

        assertFalse(frame());
        changer.redraw = true;
        assertTrue(frame());
        assertEquals(2, quiet.laidOut.size());
        assertEquals(2, after.laidOut.size());
    }

    @Test
    public void aMemberLeavingInItsOwnPreDrawLeavesTheOthersListening() throws Exception {
        int preDraws = preDraws();
        Member leaving = new Member();
        Member staying = new Member();
        leaving.leaveInPreDraw = true;
        ViewWatcher.join(activity, leaving);
        ViewWatcher.join(activity, staying);

        frame();
        frame();

        assertEquals(1, leaving.laidOut.size());
        assertEquals(2, staying.laidOut.size());
        assertTrue(ViewWatcher.listening(activity, staying));
        assertEquals(preDraws + 1, preDraws());

        staying.leaveInPreDraw = true;
        frame();
        assertEquals(preDraws, preDraws());
    }

    @Test
    public void aWindowNotYetAttachedIsWaitedForAndAMemberNoLongerWantedIsDropped() throws Exception {
        controller.pause().stop().destroy();
        controller = Robolectric.buildActivity(Activity.class).create();
        activity = controller.get();
        View decor = activity.getWindow().getDecorView();
        assertFalse(decor.isAttachedToWindow());
        Member wanted = new Member();
        Member unwanted = new Member();
        ViewWatcher.join(activity, wanted);
        ViewWatcher.join(activity, unwanted);
        assertTrue(ViewWatcher.joined(activity, wanted));
        assertFalse(ViewWatcher.listening(activity, wanted));
        unwanted.wanted = false;

        controller.start().resume().visible();
        shadowOf(Looper.getMainLooper()).idle();

        assertTrue(decor.isAttachedToWindow());
        assertTrue(ViewWatcher.listening(activity, wanted));
        assertFalse(ViewWatcher.joined(activity, unwanted));
    }

    private static final int REPEATS = 2000;

    /** The bytes this thread makes running [work] [REPEATS] times, or -1 where the JVM can't count them. */
    private static long allocated(Runnable work) throws Exception {
        Object threads = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null);
        Class<?> counting = Class.forName("com.sun.management.ThreadMXBean");
        if (!counting.isInstance(threads) || !(Boolean) counting.getMethod("isThreadAllocatedMemorySupported").invoke(threads)) {
            return -1;
        }
        counting.getMethod("setThreadAllocatedMemoryEnabled", boolean.class).invoke(threads, true);
        Method bytes = counting.getMethod("getThreadAllocatedBytes", long.class);
        long thread = Thread.currentThread().getId();
        for (int i = 0; i < REPEATS; i++) work.run();
        long before = (Long) bytes.invoke(threads, thread);
        for (int i = 0; i < REPEATS; i++) work.run();
        return (Long) bytes.invoke(threads, thread) - before;
    }

    @Test
    public void aKnownViewIdIsAnsweredWithNothingMade() throws Exception {
        ResourceIdCache ids = new ResourceIdCache();
        String pkg = Utils.resourcePackage(activity);
        ids.putForTests(pkg, "row_feed_follow", 0x7f0b1234);
        assertEquals(0x7f0b1234, ids.resolve(activity.getResources(), pkg, "row_feed_follow", false));

        long made = allocated(() -> ids.resolve(activity.getResources(), pkg, "row_feed_follow", false));
        org.junit.Assume.assumeTrue(made >= 0);
        // A key built per lookup made a string of at least 40 bytes each time.
        assertTrue("bytes made for " + REPEATS + " lookups: " + made, made < REPEATS * 8L);
    }

    /** A member that does nothing in its frames, so what a frame makes is the watcher's own. */
    private static final class Quiet implements ViewWatcher.Member {
        @Override public boolean wanted() {
            return true;
        }

        @Override public boolean preDraw(Activity owner, boolean laidOut) {
            return false;
        }

        @Override public boolean followsScrolls() {
            return true;
        }
    }

    @Test
    public void aFrameGoesThroughItsMembersWithNothingMade() throws Exception {
        Runnable preDraw = () -> tree().dispatchOnPreDraw();
        long bare = allocated(preDraw);
        org.junit.Assume.assumeTrue(bare >= 0);
        Quiet[] quiet = {new Quiet(), new Quiet(), new Quiet()};
        for (Quiet member : quiet) ViewWatcher.join(activity, member);
        try {
            long watched = allocated(preDraw);
            // A copy of the members per frame made a list and its array, at least 56 bytes each time.
            assertTrue("bytes made by " + REPEATS + " frames: " + watched + ", " + bare + " with no member",
                    watched - bare < REPEATS * 8L);
        } finally {
            for (Quiet member : quiet) ViewWatcher.leave(activity, member);
        }
    }

    @Test
    public void theThreeViewHelpersOnTogetherAddOnePreDrawListener() throws Exception {
        int preDraws = preDraws();
        int layouts = layouts();
        Settings.HIDE_COMMENT_EMOJI_ROW.save(true);
        Settings.ROUNDED_REEL_CORNERS.save(true);
        Settings.THICKER_STORY_BAR.save(true);

        CommentEmojiRow.switchChanged(activity);
        ReelCorners.switchChanged(activity);
        StoryProgressBar.switchChanged(activity);
        shadowOf(Looper.getMainLooper()).idle();

        assertTrue(CommentEmojiRow.listeningForTests(activity));
        assertTrue(ReelCorners.listeningForTests(activity));
        assertTrue(StoryProgressBar.listeningForTests(activity));
        assertEquals(preDraws + 1, preDraws());
        assertEquals(layouts + 1, layouts());
        assertFalse("nothing to change, so the frame is drawn", frame());

        Settings.ROUNDED_REEL_CORNERS.save(false);
        frame();
        assertFalse(ReelCorners.listeningForTests(activity));
        assertTrue(StoryProgressBar.listeningForTests(activity));
        assertEquals(preDraws + 1, preDraws());

        Settings.HIDE_COMMENT_EMOJI_ROW.save(false);
        Settings.THICKER_STORY_BAR.save(false);
        frame();
        assertEquals("the last helper off takes the listener with it", preDraws, preDraws());
        assertEquals(layouts, layouts());
    }
}
