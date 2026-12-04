/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;
import kotlin.jvm.functions.Function1;

/**
 * Keep clear mode on: clear mode you turn on for a reel is handed to each next reel through
 * Instagram's own turn-on, once per reel, until you leave it yourself. A swipe that snaps back keeps
 * it on its reel. A viewer that closes, a page with no exit button and anything that fails end it.
 * Off, paused or unready, every reel is as Instagram has it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelClearModeTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** The reasons Instagram's handler is given, named as Instagram 450 and 456 name them. */
    private enum Reason { EXIT_BUTTON, OVERFLOW_MENU, REELS_VIEWER_SWIPE_OR_EXIT, PINCH_TO_ZOOM_IN, PINCH_TO_ZOOM_OUT }

    /** The pager's scroll states, named as Instagram 452 names them. */
    private enum Scroll { IDLE, DRAGGING, SETTLING }

    private static final class Reel {
        final String id;

        Reel(String id) {
            this.id = id;
        }
    }

    /**
     * Stands in for Instagram's Reels viewer: the reel its pager is on, and a turn-on that does what
     * the patched handler does. Its action passes the pager's reel through the hook and acts on it
     * unless it comes back null, and the handler's own hook runs after.
     */
    private static final class FakeViewer implements ReelClearMode.Viewer {
        final Object handler = new Object();
        final List<String> turnedOn = new ArrayList<>();
        final List<Runnable> posted = new ArrayList<>();
        /** The Reels pager, on screen while {@link #pagerShown}. */
        final Object pager = new Object();
        boolean pagerShown = true;
        RuntimeException showingFailure;
        Reel page;
        long now = 10_000;
        int asked;
        RuntimeException enterFailure;
        /** A reel whose id can't be read. */
        Reel unreadable;

        /** The handlers asked to turn clear mode on, in order. */
        final List<Object> askedHandlers = new ArrayList<>();
        /** Another viewer's handler and the reel its own pager is on, when a test opens more than one. */
        final Map<Object, Reel> pageOf = new IdentityHashMap<>();

        @Override
        public void enter(Object handler, Object source) {
            asked++;
            askedHandlers.add(handler);
            if (enterFailure != null) throw enterFailure;
            Reel own = pageOf.get(handler);
            if (own == null) {
                act(handler, source);
                return;
            }
            Reel was = page;
            page = own;
            try {
                act(handler, source);
            } finally {
                page = was;
            }
        }

        /** The patched turn-on: the action a 456 handler holds where it holds one, else the hooked one. */
        @SuppressWarnings("unchecked")
        void act(Object handler, Object source) {
            Object action = actions.get(handler);
            if (action == null) turnOn(handler, source);
            else ((Function1<Object, Object>) action).invoke(source);
        }

        void turnOn(Object handler, Object source) {
            Object reel = ReelClearMode.current(page);
            if (reel != null) turnedOn.add(((Reel) reel).id + " " + source);
            ReelClearMode.entered(handler, source);
        }

        @Override
        public String id(Object item) {
            if (item == unreadable) throw new IllegalStateException("the reel changed");
            return ((Reel) item).id;
        }

        @Override
        public void post(Runnable work) {
            posted.add(work);
        }

        /** While set, a first try waits in {@link #fading} for its test to run it. */
        boolean holdFade;
        final List<Runnable> fading = new ArrayList<>();

        @Override
        public void afterFadeMoved(Runnable work) {
            if (holdFade) fading.add(work);
            else work.run();
        }

        @Override
        public long now() {
            return now;
        }

        @Override
        public boolean showing(Object pager) {
            if (showingFailure != null) throw showingFailure;
            return pager == this.pager && pagerShown;
        }

        /** The handler's menu row reason, or null for a handler without one. */
        Object menuReason = Reason.OVERFLOW_MENU;

        @Override
        public Object reason(Object handler) {
            return menuReason;
        }

        /** Reasons this handler's build doesn't have, by name. */
        final List<String> missingReasons = new ArrayList<>();

        @Override
        public Object reason(Object handler, String name) {
            if (ReelClearMode.MENU.equals(name)) return reason(handler);
            if (missingReasons.contains(name)) return null;
            return Reason.valueOf(name);
        }

        /** The turn-offs asked for, as the reel's id and the reason. */
        final List<String> leaves = new ArrayList<>();
        /** While set, the handler's turn-off has no action, so it runs nothing and its hook isn't reached. */
        boolean leaveRunsNothing;

        @Override
        public void leave(Object handler, Object item, Object reason) {
            leaves.add(((Reel) item).id + " " + reason);
            if (!leaveRunsNothing) ReelClearMode.left(handler, item, reason);
        }

        /** The turn-on action each handler holds, as Instagram 456's handler holds one. */
        final Map<Object, Object> actions = new IdentityHashMap<>();
        RuntimeException setActionFailure;

        @Override
        public Object action(Object handler) {
            return actions.get(handler);
        }

        @Override
        public void setAction(Object handler, Object action) {
            if (setActionFailure != null) throw setActionFailure;
            actions.put(handler, action);
        }

        void runPosted() {
            List<Runnable> work = new ArrayList<>(posted);
            posted.clear();
            for (Runnable each : work) each.run();
        }

        /** Work put off, in order, with how long each was put off for. */
        final List<Runnable> delayed = new ArrayList<>();
        final List<Long> delays = new ArrayList<>();

        @Override
        public void later(Runnable work, long delay) {
            delayed.add(work);
            delays.add(delay);
        }

        void runDelayed() {
            List<Runnable> work = new ArrayList<>(delayed);
            delayed.clear();
            delays.clear();
            for (Runnable each : work) each.run();
        }

        /** The pages given their buttons back, in order, through the page's own setter. */
        final List<Object> shownAgain = new ArrayList<>();
        Object failsToShow;

        @Override
        public void showButtons(Object page) {
            if (page == failsToShow) throw new IllegalStateException("the page went away");
            shownAgain.add(page);
            // The setter the hook sits in, asked to show the buttons.
            ReelClearMode.chrome(page, 1f, 0f);
        }
    }

    private FakeViewer viewer;

    @Before
    public void start() {
        ReelClearMode.forget();
        viewer = new FakeViewer();
        ReelClearMode.access = viewer;
        Settings.KEEP_REEL_CLEAR_MODE.save(true);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @After
    public void restore() {
        Settings.KEEP_REEL_CLEAR_MODE.resetToDefault();
        Settings.START_REEL_CLEAR_MODE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ReelClearMode.forget();
        HookStatus.clear();
    }

    /** A reel whose exit button Instagram built, as it does for every reel it draws. */
    private static Reel reel(String id) {
        Reel reel = new Reel(id);
        ReelClearMode.built(reel);
        return reel;
    }

    /** You turn clear mode on for the reel on screen, from the menu. */
    private void tapClearMode() {
        viewer.turnOn(viewer.handler, Reason.OVERFLOW_MENU);
    }

    /** A swipe that lands on [next], after which [old]'s exit button leaves the screen. */
    private void swipe(Reel old, Reel next) {
        viewer.page = next;
        ReelClearMode.paged();
        viewer.runPosted();
        ReelClearMode.left(viewer.handler, old, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
    }

    private static boolean counted(int times) {
        return HookStatus.report().toString().contains(ReelClearMode.CARRIED + " " + times);
    }

    private static boolean kept(int times) {
        return HookStatus.report().toString().contains(ReelClearMode.KEPT + " " + times);
    }

    /** A swipe from [reel] that takes its exit button off the screen and snaps back without landing. */
    private void snapBack(Reel reel) {
        viewer.page = reel;
        ReelClearMode.settled(viewer.pager, Scroll.DRAGGING);
        ReelClearMode.left(viewer.handler, reel, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        ReelClearMode.settled(viewer.pager, Scroll.SETTLING);
        viewer.now += 300;
        ReelClearMode.settled(viewer.pager, Scroll.IDLE);
    }

    /** Whether the hook named [hook] was reported as having thrown. */
    private static boolean reported(String hook) {
        return HookStatus.missing(FamilyNames.REEL_DECLUTTER).toString().contains("'" + hook + "' hook (it threw");
    }

    @Test
    public void clearModeYouTurnOnCarriesToEveryNextReel() {
        assertFalse("starts off", Settings.KEEP_REEL_CLEAR_MODE.defaultValue);
        Reel first = reel("reel 0");
        viewer.page = first;
        tapClearMode();
        assertTrue(ReelClearMode.wanted());
        assertEquals("your own turn-on is Instagram's alone", 0, viewer.asked);

        Reel old = first;
        List<String> expected = new ArrayList<>(Collections.singletonList("reel 0 OVERFLOW_MENU"));
        for (int i = 1; i <= 10; i++) {
            Reel next = reel("reel " + i);
            swipe(old, next);
            expected.add("reel " + i + " OVERFLOW_MENU");
            old = next;
        }

        assertEquals("each next reel is turned on with the reason your own tap gave", expected, viewer.turnedOn);
        assertEquals("Instagram is asked once for each reel", 10, viewer.asked);
        assertTrue(HookStatus.report().toString(), counted(10));
        assertTrue(ReelClearMode.wanted());
        assertEquals("reels started in clear mode", ReelClearMode.CARRIED);
    }

    /**
     * Instagram's fade only writes the top bar while its spring moves. Turned on in the same moment
     * it was turned off, the spring doesn't, and the top bar stays on the next reel.
     */
    @Test
    public void theNextReelsTurnOnWaitsForTheFadeToMove() {
        Reel first = reel("first");
        Reel second = reel("second");
        viewer.page = first;
        tapClearMode();
        viewer.holdFade = true;

        viewer.page = second;
        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        assertEquals("not in the same moment as the turn-off", 0, viewer.asked);
        assertEquals(1, viewer.fading.size());
        assertTrue(ReelClearMode.wanted());

        viewer.fading.remove(0).run();
        assertEquals(1, viewer.asked);
        assertEquals(Arrays.asList("first OVERFLOW_MENU", "second OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(HookStatus.report().toString(), counted(1));
    }

    /** You leave clear mode, or turn it on again, while the first try waits: the try does nothing. */
    @Test
    public void aFirstTryThatWaitedLeavesAloneWhatYouDidSince() {
        Reel first = reel("first");
        Reel second = reel("second");
        viewer.page = first;
        tapClearMode();
        viewer.holdFade = true;

        viewer.page = second;
        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        ReelClearMode.left(viewer.handler, second, Reason.EXIT_BUTTON);
        assertFalse(ReelClearMode.wanted());
        viewer.fading.remove(0).run();
        assertEquals("you left it", 0, viewer.asked);

        tapClearMode();
        ReelClearMode.left(viewer.handler, second, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        Runnable stale = viewer.fading.remove(0);
        ReelClearMode.forget();
        ReelClearMode.access = viewer;
        Settings.KEEP_REEL_CLEAR_MODE.save(true);
        stale.run();
        assertEquals("everything was forgotten", 0, viewer.asked);
    }

    /** The switch goes off while the first try waits: nothing is asked for, and nothing is wanted after. */
    @Test
    public void aFirstTryThatWaitedAsksNothingWithTheSwitchOff() {
        Reel first = reel("first");
        viewer.page = first;
        tapClearMode();
        viewer.holdFade = true;

        viewer.page = reel("second");
        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        Settings.KEEP_REEL_CLEAR_MODE.save(false);
        viewer.fading.remove(0).run();

        assertEquals(0, viewer.asked);
        assertFalse(ReelClearMode.wanted());
    }

    /** The exit button and the menu are your own way out: the next reels show their buttons, however many follow. */
    @Test
    public void leavingClearModeYourselfEndsItForTheNextReels() {
        for (Reason way : new Reason[]{Reason.EXIT_BUTTON, Reason.OVERFLOW_MENU}) {
            ReelClearMode.forget();
            ReelClearMode.access = viewer;
            viewer.turnedOn.clear();
            viewer.asked = 0;
            Reel first = reel(way + " 1");
            Reel second = reel(way + " 2");
            Reel third = reel(way + " 3");
            viewer.page = first;
            tapClearMode();
            swipe(first, second);
            assertEquals(way.name(), 1, viewer.asked);

            ReelClearMode.left(viewer.handler, second, way);
            assertFalse(way.name(), ReelClearMode.wanted());
            // Instagram reports the exit button gone as well, once it stops drawing it.
            ReelClearMode.left(viewer.handler, second, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
            swipe(second, third);

            assertEquals(way + ": nothing was asked for after you left", 1, viewer.asked);
            assertEquals(Arrays.asList(way + " 1 OVERFLOW_MENU", way + " 2 OVERFLOW_MENU"), viewer.turnedOn);
            assertFalse(ReelClearMode.wanted());
        }
    }

    /**
     * A reel's exit button can leave the screen before the swipe lands. The pager still names that
     * reel then, so the turn-on is held back and tried once more on the pager's next page.
     */
    @Test
    public void aSwipeThatHasntLandedWaitsForThePagersNextPageOnce() {
        Reel first = reel("first");
        Reel second = reel("second");
        viewer.page = first;
        tapClearMode();

        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        assertEquals("asked once, and held back", 1, viewer.asked);
        assertEquals("the reel that just left clear mode isn't put back in it", 1, viewer.turnedOn.size());
        assertTrue(ReelClearMode.waiting());

        viewer.page = second;
        viewer.now += 400;
        ReelClearMode.paged();
        assertEquals("not before Instagram is done with the page", 1, viewer.asked);
        assertEquals(1, viewer.posted.size());
        ReelClearMode.paged();
        assertEquals("one try for one page", 1, viewer.posted.size());
        viewer.runPosted();

        assertEquals(Arrays.asList("first OVERFLOW_MENU", "second OVERFLOW_MENU"), viewer.turnedOn);
        assertEquals(2, viewer.asked);
        assertFalse(ReelClearMode.waiting());
        assertTrue(ReelClearMode.wanted());
        assertTrue(HookStatus.report().toString(), counted(1));

        // It carries on from the second reel as from any other.
        Reel third = reel("third");
        swipe(second, third);
        assertEquals("third OVERFLOW_MENU", viewer.turnedOn.get(2));
    }

    /** A page report that still names the same reel ends it: there is one more try, not a loop. */
    @Test
    public void aSecondTryOnTheSameReelEndsIt() {
        Reel first = reel("first");
        viewer.page = first;
        tapClearMode();
        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        assertTrue(ReelClearMode.waiting());

        ReelClearMode.paged();
        viewer.runPosted();

        assertEquals("asked twice in all", 2, viewer.asked);
        assertEquals(Collections.singletonList("first OVERFLOW_MENU"), viewer.turnedOn);
        assertFalse(ReelClearMode.wanted());
        assertFalse(ReelClearMode.waiting());
        ReelClearMode.paged();
        viewer.runPosted();
        assertEquals("and never again", 2, viewer.asked);
    }

    /**
     * A swipe back takes the exit button off the screen and can snap back without landing. The pager
     * reports no page then, so once it comes to rest the same reel is put back in clear mode, after
     * Instagram is done with the change, and it carries on from there (#233).
     */
    @Test
    public void aSwipeThatSnapsBackKeepsTheSameReelInClearMode() {
        Reel first = reel("first");
        Reel second = reel("second");
        viewer.page = first;
        tapClearMode();

        ReelClearMode.settled(viewer.pager, Scroll.DRAGGING);
        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        assertEquals("asked once, and held back", 1, viewer.asked);
        assertTrue(ReelClearMode.waiting());
        // The reel before it builds its button as the drag shows it, which tries again in vain.
        reel("before");
        viewer.runPosted();
        assertEquals(2, viewer.asked);
        ReelClearMode.settled(viewer.pager, Scroll.SETTLING);
        assertTrue("settling isn't rest", viewer.posted.isEmpty());

        viewer.now += 300;
        ReelClearMode.settled(viewer.pager, Scroll.IDLE);
        assertEquals("not before Instagram is done with the change", 2, viewer.asked);
        ReelClearMode.settled(viewer.pager, Scroll.IDLE);
        assertEquals("one try", 1, viewer.posted.size());
        viewer.runPosted();

        assertEquals(Arrays.asList("first OVERFLOW_MENU", "first OVERFLOW_MENU"), viewer.turnedOn);
        assertEquals(3, viewer.asked);
        assertTrue(ReelClearMode.wanted());
        assertFalse(ReelClearMode.waiting());
        assertTrue(HookStatus.report().toString(), kept(1));
        assertFalse("it wasn't carried to another reel", HookStatus.report().toString().contains(ReelClearMode.CARRIED));
        assertEquals("back in clear mode, a reset keeps its buttons hidden", 0f, ReelClearMode.chrome(new Object(), 1f, 0f), 0f);

        swipe(first, second);
        assertEquals("second OVERFLOW_MENU", viewer.turnedOn.get(2));
        assertTrue(counted(1));
        assertEquals("reels kept in clear mode after a swipe snapped back", ReelClearMode.KEPT);
    }

    /**
     * A swipe that lands reports its page before the pager comes to rest, and a page whose exit
     * button comes late goes on waiting for it. Neither puts the reel that left back in clear mode.
     */
    @Test
    public void aSwipeThatLandsIsntTakenForASnapBack() {
        Reel first = reel("first");
        Reel second = reel("second");
        Reel late = new Reel("late");
        viewer.page = first;
        tapClearMode();

        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        viewer.page = second;
        ReelClearMode.paged();
        ReelClearMode.settled(viewer.pager, Scroll.IDLE);
        assertEquals("the page's try is the only one", 1, viewer.posted.size());
        viewer.runPosted();
        ReelClearMode.settled(viewer.pager, Scroll.IDLE);
        assertTrue("nothing waits, so rest asks for nothing", viewer.posted.isEmpty());
        assertEquals(Arrays.asList("first OVERFLOW_MENU", "second OVERFLOW_MENU"), viewer.turnedOn);

        // The page landed before its button was built: rest asks for nothing, the button's try does.
        ReelClearMode.left(viewer.handler, second, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        viewer.page = late;
        ReelClearMode.paged();
        viewer.runPosted();
        assertTrue(ReelClearMode.waiting());
        viewer.now += 200;
        ReelClearMode.settled(viewer.pager, Scroll.IDLE);
        assertTrue("a rest after a page asks for nothing", viewer.posted.isEmpty());
        assertEquals("the reel that left isn't put back", 2, viewer.turnedOn.size());
        assertTrue("the late page still waits for its button", ReelClearMode.waiting());
        viewer.now += 200;
        ReelClearMode.built(late);
        viewer.runPosted();

        assertEquals(Arrays.asList("first OVERFLOW_MENU", "second OVERFLOW_MENU", "late OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(HookStatus.report().toString(), counted(2));
        assertFalse(HookStatus.report().toString().contains(ReelClearMode.KEPT));
    }

    /**
     * A page reported while the reel waits means the swipe landed, through every try after it. A
     * rest once the page's try waited on a late button doesn't put the reel that left back, even
     * when Instagram's turn-on would still read that reel.
     */
    @Test
    public void aRestAfterAPageWithALateButtonLeavesTheReelThatLeftOut() {
        Reel first = reel("first");
        Reel late = new Reel("late");
        viewer.page = first;
        tapClearMode();

        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        viewer.page = late;
        ReelClearMode.paged();
        viewer.runPosted();
        assertTrue("the page's try waits for its button", ReelClearMode.waiting());

        viewer.page = first;
        viewer.now += 200;
        ReelClearMode.settled(viewer.pager, Scroll.IDLE);
        assertTrue("the swipe landed, so rest asks for nothing", viewer.posted.isEmpty());
        viewer.runPosted();
        assertEquals("the reel that left isn't put back", Collections.singletonList("first OVERFLOW_MENU"), viewer.turnedOn);

        viewer.page = late;
        viewer.now += 200;
        ReelClearMode.built(late);
        viewer.runPosted();
        assertEquals(Arrays.asList("first OVERFLOW_MENU", "late OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(HookStatus.report().toString(), counted(1));
        assertFalse(HookStatus.report().toString().contains(ReelClearMode.KEPT));
    }

    /**
     * A swipe can report its page before the reel's exit button leaves, so no page comes while it
     * waits. A first try that finds another reel on the pager means the swipe landed all the same.
     */
    @Test
    public void aRestAfterATryFoundAnotherReelLeavesTheReelThatLeftOut() {
        Reel first = reel("first");
        Reel late = new Reel("late");
        viewer.page = first;
        tapClearMode();

        viewer.page = late;
        ReelClearMode.paged();
        assertTrue("nothing waits yet, so the page asks for nothing", viewer.posted.isEmpty());
        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        assertEquals(1, viewer.asked);
        assertTrue("the first try waits for the next reel's button", ReelClearMode.waiting());

        viewer.page = first;
        viewer.now += 200;
        ReelClearMode.settled(viewer.pager, Scroll.IDLE);
        assertTrue("the swipe landed, so rest asks for nothing", viewer.posted.isEmpty());
        viewer.runPosted();
        assertEquals("the reel that left isn't put back", Collections.singletonList("first OVERFLOW_MENU"), viewer.turnedOn);

        viewer.page = late;
        viewer.now += 200;
        ReelClearMode.built(late);
        viewer.runPosted();
        assertEquals(Arrays.asList("first OVERFLOW_MENU", "late OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(HookStatus.report().toString(), counted(1));
        assertFalse(HookStatus.report().toString().contains(ReelClearMode.KEPT));
    }

    /**
     * Leaving Reels takes the exit button away too. A pager at rest off screen, a wait that ran out,
     * a state short of rest, no pager and no wait at all put nothing back in clear mode.
     */
    @Test
    public void aPagerOffScreenOrAWaitRunOutPutsNothingBack() {
        Reel first = reel("first");
        ReelClearMode.settled(viewer.pager, Scroll.IDLE);
        assertTrue("with nothing waiting, rest asks for nothing", viewer.posted.isEmpty());
        viewer.page = first;
        tapClearMode();
        ReelClearMode.settled(viewer.pager, Scroll.IDLE);
        assertTrue("nor while the reel is still in clear mode", viewer.posted.isEmpty());

        viewer.pagerShown = false;
        snapBack(first);
        viewer.runPosted();
        assertEquals("tried, and held back", 2, viewer.asked);
        assertEquals(Collections.singletonList("first OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue("the wait goes on", ReelClearMode.waiting());

        viewer.pagerShown = true;
        ReelClearMode.settled(null, Scroll.IDLE);
        ReelClearMode.settled(viewer.pager, null);
        ReelClearMode.settled(viewer.pager, Reason.OVERFLOW_MENU);
        assertTrue("no pager or no rest asks for nothing", viewer.posted.isEmpty());

        viewer.now += ReelClearMode.RETRY_WINDOW_MS;
        ReelClearMode.settled(viewer.pager, Scroll.IDLE);
        viewer.runPosted();
        assertEquals("the wait ran out", 2, viewer.asked);
        assertEquals(1, viewer.turnedOn.size());
        assertFalse(ReelClearMode.wanted());
        assertFalse(ReelClearMode.waiting());
        assertFalse(HookStatus.report().toString().contains(ReelClearMode.KEPT));
    }

    /** Turned off before the pager comes to rest, or a pager check that throws, forgets clear mode, and the throw is reported. */
    @Test
    public void aSnapBackWhileOffOrAThrowingCheckForgetsClearMode() {
        Reel first = reel("first");
        viewer.page = first;
        tapClearMode();
        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        Settings.KEEP_REEL_CLEAR_MODE.save(false);
        ReelClearMode.settled(viewer.pager, Scroll.IDLE);
        viewer.runPosted();
        assertFalse(ReelClearMode.wanted());
        assertFalse(ReelClearMode.waiting());
        assertEquals(1, viewer.asked);

        Settings.KEEP_REEL_CLEAR_MODE.save(true);
        tapClearMode();
        viewer.showingFailure = new IllegalStateException("the pager changed");
        snapBack(first);
        viewer.runPosted();
        assertFalse(ReelClearMode.wanted());
        assertTrue(HookStatus.missing(FamilyNames.REEL_DECLUTTER).toString(), reported("clear mode retry"));
        assertEquals("nothing was turned on but your own taps", Arrays.asList("first OVERFLOW_MENU", "first OVERFLOW_MENU"), viewer.turnedOn);
        assertEquals(2, viewer.asked);
    }

    /** The patch's own check asks the pager view: shown, attached and mostly in view. */
    @Test
    public void thePatchedCheckAsksThePagerView() {
        assertFalse("not a view", ReelClearMode.PATCHED.showing(new Object()));
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        View pager = new View(activity);
        assertFalse("not on screen yet", ReelClearMode.PATCHED.showing(pager));
        activity.setContentView(pager, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ShadowLooper.idleMainLooper();
        assertTrue("laid out", pager.getWidth() > 0 && pager.getHeight() > 0);
        assertTrue("on screen", ReelClearMode.PATCHED.showing(pager));

        pager.setTranslationX(pager.getWidth() * 0.4f);
        assertTrue("mostly in view", ReelClearMode.PATCHED.showing(pager));
        pager.setTranslationX(pager.getWidth() * 0.6f);
        assertFalse("mostly off to the side", ReelClearMode.PATCHED.showing(pager));
        pager.setTranslationX(0f);
        pager.setVisibility(View.GONE);
        assertFalse("hidden", ReelClearMode.PATCHED.showing(pager));
    }

    /**
     * Closing the viewer takes the exit button off the screen too, with the pager still on its
     * reel. Nothing is turned on, and a viewer opened later starts as Instagram starts it.
     */
    @Test
    public void closingTheViewerCarriesNothingIntoTheNextOne() {
        Reel first = reel("first");
        viewer.page = first;
        tapClearMode();
        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        assertEquals(1, viewer.turnedOn.size());

        viewer.now += ReelClearMode.RETRY_WINDOW_MS + 1;
        Reel elsewhere = reel("elsewhere");
        viewer.page = elsewhere;
        ReelClearMode.paged();
        viewer.runPosted();

        assertEquals("the wait ran out, so the other viewer's page gets nothing", 1, viewer.asked);
        assertEquals(Collections.singletonList("first OVERFLOW_MENU"), viewer.turnedOn);
        assertFalse(ReelClearMode.wanted());
        assertFalse(ReelClearMode.waiting());
        assertEquals(3_000, ReelClearMode.RETRY_WINDOW_MS);
    }

    /**
     * A page Instagram built no exit button for could never leave clear mode again, so it isn't put
     * in it, and once the wait for its button runs out the next reels show their buttons.
     */
    @Test
    public void aPageWithNoExitButtonEndsItWhenTheWaitRunsOut() {
        Reel first = reel("first");
        Reel card = new Reel("a card with no exit button");
        Reel after = reel("after");
        viewer.page = first;
        tapClearMode();

        swipe(first, card);
        assertEquals("Instagram was asked, and found nothing to turn on", 1, viewer.asked);
        assertTrue("its button may still be coming", ReelClearMode.waiting());

        viewer.now += 1_000;
        ReelClearMode.paged();
        viewer.runPosted();
        assertEquals("tried again, and the card still has no button", 2, viewer.asked);
        assertEquals(Collections.singletonList("first OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue("the wait keeps its first end", ReelClearMode.waiting());

        viewer.now += ReelClearMode.RETRY_WINDOW_MS;
        swipe(card, after);
        assertEquals(2, viewer.asked);
        assertEquals(1, viewer.turnedOn.size());
        assertFalse(ReelClearMode.wanted());
        assertFalse(ReelClearMode.waiting());
    }

    /** A card swiped past while its wait still runs hands clear mode to the reel after it. */
    @Test
    public void aReelRightAfterACardStillGetsClearMode() {
        Reel first = reel("first");
        Reel card = new Reel("a card with no exit button");
        Reel after = reel("after");
        viewer.page = first;
        tapClearMode();

        swipe(first, card);
        viewer.now += 1_500;
        swipe(card, after);

        assertEquals(Arrays.asList("first OVERFLOW_MENU", "after OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(ReelClearMode.wanted());
        assertFalse(ReelClearMode.waiting());
    }

    /**
     * Instagram builds the buttons of reels further on while a swipe is still landing. That isn't
     * the swipe landing: the wait goes on, and the page it lands on gets clear mode (#233).
     */
    @Test
    public void aButtonBuiltWhileTheSwipeLandsDoesntEndTheWait() {
        Reel first = reel("first");
        Reel second = reel("second");
        viewer.page = first;
        tapClearMode();
        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        assertEquals(1, viewer.asked);

        viewer.now += 100;
        reel("third");
        viewer.runPosted();
        assertEquals("tried, and the pager is still on the reel that left", 2, viewer.asked);
        assertTrue(ReelClearMode.wanted());
        assertTrue(ReelClearMode.waiting());

        viewer.now += 300;
        viewer.page = second;
        ReelClearMode.paged();
        viewer.runPosted();

        assertEquals(Arrays.asList("first OVERFLOW_MENU", "second OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(ReelClearMode.wanted());
        assertFalse(ReelClearMode.waiting());
        assertTrue(HookStatus.report().toString(), counted(1));
    }

    /**
     * A swipe can land before its reel's exit button is built, after the old button already left.
     * The page's try waits on, and the button gets clear mode when it comes (#233).
     */
    @Test
    public void aButtonBuiltAfterItsPageLandedStillGetsClearMode() {
        Reel first = reel("first");
        Reel late = new Reel("late");
        viewer.page = first;
        tapClearMode();
        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);

        viewer.now += 300;
        viewer.page = late;
        ReelClearMode.paged();
        viewer.runPosted();
        assertEquals("tried on the page, which has no button yet", 2, viewer.asked);
        assertTrue(ReelClearMode.waiting());

        viewer.now += 400;
        ReelClearMode.built(late);
        viewer.runPosted();

        assertEquals(Arrays.asList("first OVERFLOW_MENU", "late OVERFLOW_MENU"), viewer.turnedOn);
        assertEquals(3, viewer.asked);
        assertTrue(ReelClearMode.wanted());
        assertFalse(ReelClearMode.waiting());
    }

    /**
     * The next reel's exit button can be built after its swipe lands and the old button leaves. The
     * turn-on is held back and given to the reel once its button is built (#233).
     */
    @Test
    public void aReelWhoseExitButtonComesLateStillGetsClearMode() {
        Reel first = reel("first");
        Reel late = new Reel("late");
        viewer.page = first;
        tapClearMode();

        swipe(first, late);
        assertEquals(1, viewer.asked);
        assertTrue(ReelClearMode.wanted());
        assertTrue(ReelClearMode.waiting());

        viewer.now += 200;
        ReelClearMode.built(late);
        assertEquals("not before Instagram is done with the button", 1, viewer.asked);
        ReelClearMode.built(new Reel("another"));
        assertEquals("one try", 1, viewer.posted.size());
        viewer.runPosted();

        assertEquals(Arrays.asList("first OVERFLOW_MENU", "late OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(ReelClearMode.wanted());
        assertFalse(ReelClearMode.waiting());
        assertTrue(HookStatus.report().toString(), counted(1));
    }

    /** A button built after the wait is over is no reason to turn clear mode on for that page. */
    @Test
    public void aButtonBuiltAfterTheWaitIsOverAsksForNothing() {
        Reel first = reel("first");
        Reel late = new Reel("late");
        viewer.page = first;
        tapClearMode();
        swipe(first, late);

        viewer.now += ReelClearMode.RETRY_WINDOW_MS + 1;
        ReelClearMode.built(late);
        viewer.runPosted();

        assertEquals(1, viewer.asked);
        assertEquals(1, viewer.turnedOn.size());
    }

    /** A reel that left the screen in a clear mode you didn't ask for through the handler hands nothing on. */
    @Test
    public void onlyTheReelYouPutInClearModeHandsItOn() {
        Reel first = reel("first");
        Reel other = reel("other");
        Reel next = reel("next");
        viewer.page = first;
        tapClearMode();

        viewer.page = next;
        ReelClearMode.left(viewer.handler, other, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        assertEquals(0, viewer.asked);
        assertTrue("the reel you asked for is still in it", ReelClearMode.wanted());

        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        assertEquals(1, viewer.asked);
        assertEquals("next OVERFLOW_MENU", viewer.turnedOn.get(1));
    }

    /** Before any turn-on, a reel leaving the screen asks for nothing, and Instagram's turn-on gets its reel as it is. */
    @Test
    public void withoutATurnOnOfYoursNothingIsAsked() {
        Reel first = reel("first");
        Reel second = reel("second");
        assertSame(first, ReelClearMode.current(first));
        assertNull(ReelClearMode.current(null));

        swipe(first, second);
        ReelClearMode.paged();
        viewer.runPosted();

        assertEquals(0, viewer.asked);
        assertFalse(ReelClearMode.wanted());
        assertTrue(viewer.posted.isEmpty());

        // A turn-on that found no reel on the pager turned nothing on.
        viewer.page = null;
        tapClearMode();
        assertFalse(ReelClearMode.wanted());
        assertTrue(viewer.turnedOn.isEmpty());
    }

    /** Off to start, paused and before the settings are read, every reel is as Instagram has it and nothing is counted. */
    @Test
    public void offPausedAndUnreadyLeaveEveryReelAsInstagramHasIt() {
        Reel first = reel("first");
        Reel second = reel("second");
        Reel third = reel("third");

        Settings.KEEP_REEL_CLEAR_MODE.resetToDefault();
        viewer.page = first;
        tapClearMode();
        assertFalse("off to start", ReelClearMode.wanted());
        swipe(first, second);
        assertEquals("off asks for nothing", 0, viewer.asked);

        // Turned off between a turn-on and the swipe, nothing is carried.
        Settings.KEEP_REEL_CLEAR_MODE.save(true);
        viewer.page = first;
        tapClearMode();
        assertTrue(ReelClearMode.wanted());
        Settings.KEEP_REEL_CLEAR_MODE.save(false);
        swipe(first, second);
        assertEquals(0, viewer.asked);
        assertFalse(ReelClearMode.wanted());

        Settings.KEEP_REEL_CLEAR_MODE.save(true);
        viewer.page = first;
        tapClearMode();
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        swipe(first, second);
        assertEquals("paused asks for nothing", 0, viewer.asked);
        assertFalse("and forgets, so a resume brings nothing back", ReelClearMode.wanted());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        swipe(second, third);
        assertEquals(0, viewer.asked);

        SettingsContextRule.withoutContext(() -> {
            viewer.page = first;
            tapClearMode();
            assertFalse("unready", ReelClearMode.wanted());
            swipe(first, second);
        });
        assertEquals("unready asks for nothing", 0, viewer.asked);
        assertFalse("nothing was counted", HookStatus.report().toString().contains(ReelClearMode.CARRIED));

        viewer.page = first;
        tapClearMode();
        swipe(first, second);
        assertEquals("and on again once resumed and ready", 1, viewer.asked);
        assertTrue(counted(1));
    }

    /** A turn-on that throws, or a reel that can't be read, forgets clear mode, is reported and asks no more. */
    @Test
    public void aThrowingTurnOnOrReaderForgetsClearModeAndIsReported() {
        Reel first = reel("first");
        Reel second = reel("second");
        Reel third = reel("third");
        viewer.page = first;
        tapClearMode();

        viewer.enterFailure = new IllegalStateException("the handler changed");
        swipe(first, second);
        assertEquals(1, viewer.asked);
        assertFalse(ReelClearMode.wanted());
        assertTrue(HookStatus.missing(FamilyNames.REEL_DECLUTTER).toString(), reported("clear mode off"));
        viewer.enterFailure = null;
        swipe(second, third);
        assertEquals("a failed turn-on isn't tried again", 1, viewer.asked);
        assertEquals(Collections.singletonList("first OVERFLOW_MENU"), viewer.turnedOn);

        // A reel whose id can't be read while Instagram turns clear mode on for you stays Instagram's.
        HookStatus.clear();
        viewer.page = first;
        viewer.unreadable = first;
        assertSame("your own turn-on still gets its reel", first, ReelClearMode.current(first));
        ReelClearMode.entered(viewer.handler, Reason.OVERFLOW_MENU);
        assertFalse(ReelClearMode.wanted());
        assertTrue(HookStatus.missing(FamilyNames.REEL_DECLUTTER).toString(), reported("clear mode reel"));

        // One that can't be read while a turn-on is being carried gets no clear mode.
        viewer.unreadable = null;
        tapClearMode();
        assertTrue(ReelClearMode.wanted());
        viewer.page = second;
        viewer.unreadable = second;
        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        viewer.unreadable = null;
        assertEquals("Instagram was asked, and its turn-on was held back", 2, viewer.asked);
        assertFalse(ReelClearMode.wanted());
        assertEquals("nothing was turned on for a reel that couldn't be read", 2, viewer.turnedOn.size());
        swipe(second, third);
        assertEquals(2, viewer.turnedOn.size());
    }

    /** A reel in clear mode draws no seek bar while the switch is on, and every other reel keeps Instagram's answer (#277). */
    @Test
    public void aReelInClearModeDrawsNoSeekBarWhileTheSwitchIsOn() {
        assertFalse("in clear mode, no seek bar", ReelClearMode.scrubber(1, 1));
        assertTrue("out of it, Instagram's yes stands", ReelClearMode.scrubber(1, 0));
        assertFalse("Instagram's no stands", ReelClearMode.scrubber(0, 1));
        assertFalse(ReelClearMode.scrubber(0, 0));
        assertTrue("any non-zero is yes", ReelClearMode.scrubber(2, 0));
        assertFalse(ReelClearMode.scrubber(2, -1));
        assertTrue("nothing wanted is needed", !ReelClearMode.wanted() && !ReelClearMode.scrubber(1, 1));

        Settings.KEEP_REEL_CLEAR_MODE.save(false);
        assertTrue("off, Instagram's seek bar stays", ReelClearMode.scrubber(1, 1));
        Settings.KEEP_REEL_CLEAR_MODE.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue("paused, it stays", ReelClearMode.scrubber(1, 1));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertTrue("unready, it stays", ReelClearMode.scrubber(1, 1)));
        assertFalse("and goes again once resumed and ready", ReelClearMode.scrubber(1, 1));
    }

    /**
     * Each reel page writes the alpha its buttons share, and Instagram resets it to shown when it
     * binds a page, the next one ahead of a swipe included. While clear mode is wanted, any page
     * keeping or raising its alpha is hidden instead, so the next reel never shows its buttons before
     * its turn-on lands, waiting for it included (#233, #740). Instagram's fade out goes through, and
     * off, paused, unready or after your own way out, Instagram's writes stand.
     */
    @Test
    public void whileClearModeIsWantedEveryReelPageKeepsItsButtonsHidden() {
        Object onScreen = new Object();
        Object ahead = new Object();
        Reel first = reel("first");
        Reel second = reel("second");
        Reel third = reel("third");
        assertEquals("before any turn-on, Instagram's reset stands", 1f, ReelClearMode.chrome(onScreen, 1f, 0f), 0f);
        assertEquals("and nothing is remembered", 0, ReelClearMode.hiddenPages());

        viewer.page = first;
        tapClearMode();
        assertEquals("the fade out goes through", 0.4f, ReelClearMode.chrome(onScreen, 0.4f, 0.5f), 0f);
        assertEquals("to its end", 0f, ReelClearMode.chrome(onScreen, 0f, 0.1f), 0f);
        assertEquals("a reset to shown keeps the buttons hidden", 0f, ReelClearMode.chrome(onScreen, 1f, 0f), 0f);
        assertEquals("so does a raise short of shown", 0f, ReelClearMode.chrome(onScreen, 0.6f, 0f), 0f);
        assertEquals("the next page, bound shown ahead of the swipe, is hidden too", 0f, ReelClearMode.chrome(ahead, 1f, 1f), 0f);
        assertEquals("both are remembered once", 2, ReelClearMode.hiddenPages());

        swipe(first, second);
        assertEquals("the reel clear mode is carried to keeps it", 0f, ReelClearMode.chrome(ahead, 1f, 0f), 0f);

        // The pager still names the reel that left, so it waits for the next page.
        ReelClearMode.left(viewer.handler, second, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        assertTrue(ReelClearMode.waiting());
        assertEquals("the buttons stay hidden while the next reel waits", 0f, ReelClearMode.chrome(onScreen, 1f, 0f), 0f);
        viewer.page = third;
        ReelClearMode.paged();
        viewer.runPosted();
        assertEquals("and the reel it lands on keeps it", 0f, ReelClearMode.chrome(onScreen, 1f, 0f), 0f);

        Settings.KEEP_REEL_CLEAR_MODE.save(false);
        assertEquals("off, Instagram's reset stands", 1f, ReelClearMode.chrome(onScreen, 1f, 0f), 0f);
        Settings.KEEP_REEL_CLEAR_MODE.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused, it stands", 1f, ReelClearMode.chrome(onScreen, 1f, 0f), 0f);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertEquals("unready, it stands", 1f, ReelClearMode.chrome(onScreen, 1f, 0f), 0f));
        assertEquals("and is held again once on, resumed and ready", 0f, ReelClearMode.chrome(onScreen, 1f, 0f), 0f);

        ReelClearMode.left(viewer.handler, third, Reason.EXIT_BUTTON);
        assertEquals("leaving clear mode yourself, Instagram's fade back in goes through", 1f, ReelClearMode.chrome(onScreen, 1f, 0.9f), 0f);
        assertEquals("and so does a reset", 1f, ReelClearMode.chrome(onScreen, 1f, 0f), 0f);
    }

    /**
     * Leaving clear mode yourself gives the pages hidden for it their buttons back a moment later,
     * through each page's own setter, except a page Instagram wrote since, like the one its fade back
     * in runs on, or one it hid itself (#740).
     */
    @Test
    public void leavingClearModeGivesTheHiddenPagesTheirButtonsBack() {
        Object onScreen = new Object();
        Object ahead = new Object();
        Object behind = new Object();
        Object inClearMode = new Object();
        Reel first = reel("first");
        viewer.page = first;
        tapClearMode();
        for (Object page : Arrays.asList(onScreen, ahead, behind, inClearMode)) {
            assertEquals(0f, ReelClearMode.chrome(page, 1f, 1f), 0f);
        }
        assertEquals("Instagram's own clear mode on a page is Instagram's", 0f, ReelClearMode.chrome(inClearMode, 0f, 0f), 0f);
        assertEquals(3, ReelClearMode.hiddenPages());
        assertTrue("nothing is put off while it's wanted", viewer.delayed.isEmpty());

        ReelClearMode.left(viewer.handler, first, Reason.EXIT_BUTTON);
        assertEquals("put off once", 1, viewer.delayed.size());
        assertEquals(Long.valueOf(ReelClearMode.SHOW_AGAIN_MS), viewer.delays.get(0));
        assertTrue("not right away", viewer.shownAgain.isEmpty());
        assertEquals("Instagram's fade back in goes through", 0.5f, ReelClearMode.chrome(onScreen, 0.5f, 0f), 0f);

        viewer.runDelayed();
        assertEquals("the pages Instagram didn't write get their buttons back", Arrays.asList(ahead, behind), viewer.shownAgain);
        assertEquals(0, ReelClearMode.hiddenPages());
        assertTrue("and nothing more is put off", viewer.delayed.isEmpty());
    }

    /** Clear mode wanted again before the buttons come back keeps the pages hidden, until it isn't. */
    @Test
    public void clearModeWantedAgainBeforeTheButtonsComeBackKeepsThemHidden() {
        Object ahead = new Object();
        Reel first = reel("first");
        viewer.page = first;
        tapClearMode();
        assertEquals(0f, ReelClearMode.chrome(ahead, 1f, 1f), 0f);
        ReelClearMode.left(viewer.handler, first, Reason.EXIT_BUTTON);
        ReelClearMode.left(viewer.handler, first, Reason.EXIT_BUTTON);
        assertEquals("put off once however many times it's left", 1, viewer.delayed.size());

        tapClearMode();
        viewer.runDelayed();
        assertTrue("wanted again, nothing comes back", viewer.shownAgain.isEmpty());
        assertEquals("and the page stays remembered", 1, ReelClearMode.hiddenPages());

        ReelClearMode.left(viewer.handler, first, Reason.EXIT_BUTTON);
        viewer.runDelayed();
        assertEquals(Collections.singletonList(ahead), viewer.shownAgain);
    }

    /**
     * A wait for the next reel that nothing ends, no page, rest or button after it ran out, ends on
     * its own just past the window, and the pages hidden for it get their buttons back (#740). A wait
     * that ended in time leaves clear mode as it is.
     */
    @Test
    public void aWaitNothingEndsGivesTheNextReelsTheirButtonsBack() {
        Object ahead = new Object();
        Reel first = reel("first");
        Reel second = reel("second");
        viewer.page = first;
        tapClearMode();
        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        assertTrue(ReelClearMode.waiting());
        assertEquals(0f, ReelClearMode.chrome(ahead, 1f, 1f), 0f);
        assertEquals("the end of the wait is put off", 1, viewer.delayed.size());
        assertEquals(Long.valueOf(ReelClearMode.RETRY_WINDOW_MS + 1), viewer.delays.get(0));

        viewer.now += ReelClearMode.RETRY_WINDOW_MS + 1;
        viewer.runDelayed();
        assertFalse("it ran out", ReelClearMode.wanted());
        assertFalse(ReelClearMode.waiting());
        viewer.runDelayed();
        assertEquals(Collections.singletonList(ahead), viewer.shownAgain);

        // Wanted again, and this wait ends in time with the next reel in clear mode.
        viewer.shownAgain.clear();
        tapClearMode();
        ReelClearMode.left(viewer.handler, first, Reason.REELS_VIEWER_SWIPE_OR_EXIT);
        assertTrue(ReelClearMode.waiting());
        viewer.page = second;
        ReelClearMode.paged();
        viewer.runPosted();
        assertFalse(ReelClearMode.waiting());
        viewer.now += ReelClearMode.RETRY_WINDOW_MS + 1;
        viewer.runDelayed();
        assertTrue("a wait that ended leaves it wanted", ReelClearMode.wanted());
        assertTrue(viewer.shownAgain.isEmpty());
    }

    /**
     * A Reels viewer set up while clear mode is wanted in another one shows its reels' buttons: the
     * clear mode went with the viewer it was in (#740). The same viewer set up again keeps it.
     */
    @Test
    public void anotherViewerWhileClearModeIsWantedShowsItsReelsButtons() {
        Object ahead = new Object();
        Reel first = reel("first");
        viewer.page = first;
        ReelClearMode.ready(viewer.handler);
        tapClearMode();
        assertEquals(0f, ReelClearMode.chrome(ahead, 1f, 1f), 0f);

        ReelClearMode.ready(viewer.handler);
        assertTrue("the same viewer keeps it", ReelClearMode.wanted());
        assertTrue(viewer.delayed.isEmpty());

        ReelClearMode.ready(new Object());
        assertFalse("another viewer doesn't", ReelClearMode.wanted());
        assertEquals(1f, ReelClearMode.chrome(new Object(), 1f, 1f), 0f);
        viewer.runDelayed();
        assertEquals(Collections.singletonList(ahead), viewer.shownAgain);
    }

    /** At most HIDDEN_PAGES pages are remembered, the oldest going first, and one that fails is skipped. */
    @Test
    public void hiddenPagesAreCappedAndOneThatFailsIsSkipped() {
        Reel first = reel("first");
        viewer.page = first;
        tapClearMode();
        List<Object> pages = new ArrayList<>();
        for (int i = 0; i <= ReelClearMode.HIDDEN_PAGES; i++) {
            Object page = new Object();
            pages.add(page);
            assertEquals(0f, ReelClearMode.chrome(page, 1f, 1f), 0f);
        }
        assertEquals(ReelClearMode.HIDDEN_PAGES, ReelClearMode.hiddenPages());

        viewer.failsToShow = pages.get(1);
        ReelClearMode.left(viewer.handler, first, Reason.EXIT_BUTTON);
        viewer.runDelayed();
        List<Object> expected = new ArrayList<>(pages.subList(2, pages.size()));
        assertEquals("the oldest went, and the one that failed is skipped", expected, viewer.shownAgain);
        assertTrue(reported("clear mode buttons back"));
        assertEquals(0, ReelClearMode.hiddenPages());
    }

    private static boolean started(int times) {
        return HookStatus.report().toString().contains(ReelClearMode.STARTED + " " + times);
    }

    /** Stands in for Instagram's handler: its turn-on takes the reason enum, its other methods don't. */
    @SuppressWarnings("unused")
    private static final class StockHandler {
        void A00(Object action) {
        }

        void A01(Reason reason) {
        }
    }

    /** A handler whose only enum parameter names no menu row. */
    @SuppressWarnings("unused")
    private static final class OtherHandler {
        void A01(Scroll state) {
        }
    }

    /** Stands in for Instagram 456's handler: no turn-on, and its turn-off takes the reel, then the reason. */
    @SuppressWarnings("unused")
    private static final class Handler456 {
        void A01(Object item, Reason reason) {
        }
    }

    @Test
    public void theMenuReasonIsTheHandlersOwnEnumConstant() {
        assertSame(Reason.OVERFLOW_MENU, ReelClearMode.PATCHED.reason(new StockHandler()));
        assertSame("456 names it in its turn-off", Reason.OVERFLOW_MENU, ReelClearMode.PATCHED.reason(new Handler456()));
        assertNull("no enum parameter names one", ReelClearMode.PATCHED.reason(new OtherHandler()));
        assertNull("no enum parameter at all", ReelClearMode.PATCHED.reason(new Object()));
    }

    /** Instagram 456's turn-on action: reads the pager's reel through the hook and acts on it unless it's null. */
    private final class Action456 implements Function1<Object, Object> {
        final Object answer = new Object();
        final List<String> wantedWhenRun = new ArrayList<>();

        @Override
        public Object invoke(Object reason) {
            wantedWhenRun.add(String.valueOf(ReelClearMode.wanted()));
            Object reel = ReelClearMode.current(viewer.page);
            if (reel != null) viewer.turnedOn.add(((Reel) reel).id + " " + reason);
            return answer;
        }
    }

    /**
     * Instagram 456 has no turn-on to hook: its callers run the action the handler holds. The
     * viewer's setup wraps that action once, so your own turn-on is heard after Instagram's ran, and
     * clear mode carries through the same action.
     */
    @Test
    public void on456TheHandlersActionIsWrappedOnceAndCarriesClearMode() {
        Action456 stock = new Action456();
        viewer.actions.put(viewer.handler, stock);
        ReelClearMode.ready(viewer.handler);
        Object wrapped = viewer.actions.get(viewer.handler);
        assertTrue("wrapped", wrapped instanceof ReelClearMode.TurnOn);
        assertSame(stock, ((ReelClearMode.TurnOn) wrapped).action);
        ReelClearMode.ready(viewer.handler);
        assertSame("set up again, it isn't wrapped twice", wrapped, viewer.actions.get(viewer.handler));

        Reel first = reel("reel 0");
        viewer.page = first;
        @SuppressWarnings("unchecked")
        Object answer = ((Function1<Object, Object>) wrapped).invoke(Reason.OVERFLOW_MENU);
        assertSame("Instagram's answer goes back to its caller", stock.answer, answer);
        assertEquals("Instagram's action ran first", Collections.singletonList("false"), stock.wantedWhenRun);
        assertTrue("then the turn-on was heard", ReelClearMode.wanted());

        Reel second = reel("reel 1");
        swipe(first, second);
        assertEquals(Arrays.asList("reel 0 OVERFLOW_MENU", "reel 1 OVERFLOW_MENU"), viewer.turnedOn);
        assertEquals("asked once, through the same action", 1, viewer.asked);
        assertTrue(HookStatus.report().toString(), counted(1));
        assertTrue(ReelClearMode.wanted());
    }

    @Test
    public void aHandlerWithoutAnActionOrOneThatCantBeSetIsLeftAlone() {
        ReelClearMode.ready(viewer.handler);
        assertFalse("before 456 there's no action to wrap", viewer.actions.containsKey(viewer.handler));

        Object other = new Object();
        viewer.actions.put(other, "not an action");
        ReelClearMode.ready(other);
        assertEquals("not a Function1, left as it is", "not an action", viewer.actions.get(other));

        Object third = new Object();
        Action456 stock = new Action456();
        viewer.actions.put(third, stock);
        viewer.setActionFailure = new IllegalStateException("the field changed");
        ReelClearMode.ready(third);
        assertSame("a failure leaves Instagram's action as it was", stock, viewer.actions.get(third));
        assertTrue(reported("clear mode turn-on"));
    }

    /** Start every reel in clear mode (#138): the first reel with an exit button gets it with no tap. */
    @Test
    public void startEveryReelPutsTheFirstReelWithAButtonInClearModeAndCarriesIt() {
        assertFalse("starts off", Settings.START_REEL_CLEAR_MODE.defaultValue);
        Settings.START_REEL_CLEAR_MODE.save(true);
        Reel first = new Reel("reel 0");
        viewer.page = first;
        ReelClearMode.ready(viewer.handler);
        assertTrue(ReelClearMode.starting());

        ReelClearMode.paged();
        viewer.runPosted();
        assertEquals("tried once", 1, viewer.asked);
        assertEquals("a reel with no exit button yet could never leave it, so it waits", Collections.emptyList(), viewer.turnedOn);
        assertFalse(ReelClearMode.wanted());
        assertTrue(ReelClearMode.starting());

        ReelClearMode.built(first);
        viewer.runPosted();
        assertEquals(Collections.singletonList("reel 0 OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(ReelClearMode.wanted());
        assertTrue(started(1));
        ReelClearMode.paged();
        viewer.runPosted();
        assertEquals("nothing more is asked while it's on", 2, viewer.asked);

        Reel second = reel("reel 1");
        swipe(first, second);
        assertEquals("carried like your own", Arrays.asList("reel 0 OVERFLOW_MENU", "reel 1 OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(counted(1));
        assertTrue(started(1));
    }

    @Test
    public void leavingItYourselfStopsTheStartingUntilAnotherViewer() {
        Settings.START_REEL_CLEAR_MODE.save(true);
        Reel first = reel("reel 0");
        viewer.page = first;
        ReelClearMode.ready(viewer.handler);
        ReelClearMode.paged();
        viewer.runPosted();
        assertTrue(ReelClearMode.wanted());

        ReelClearMode.left(viewer.handler, first, Reason.EXIT_BUTTON);
        assertFalse(ReelClearMode.wanted());
        assertFalse(ReelClearMode.starting());
        Reel second = reel("reel 1");
        viewer.page = second;
        ReelClearMode.paged();
        viewer.runPosted();
        assertEquals("the next reels show their buttons", Collections.singletonList("reel 0 OVERFLOW_MENU"), viewer.turnedOn);

        ReelClearMode.ready(viewer.handler);
        assertFalse("the same viewer set up again doesn't start it", ReelClearMode.starting());
        Object another = new Object();
        ReelClearMode.ready(another);
        assertTrue("another viewer does", ReelClearMode.starting());
        ReelClearMode.paged();
        viewer.runPosted();
        assertEquals(Arrays.asList("reel 0 OVERFLOW_MENU", "reel 1 OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(started(2));
    }

    @Test
    public void anotherViewerForgetsTheClearModeOfTheOneBefore() {
        Settings.START_REEL_CLEAR_MODE.save(true);
        Reel first = reel("reel 0");
        viewer.page = first;
        ReelClearMode.ready(viewer.handler);
        ReelClearMode.paged();
        viewer.runPosted();
        assertTrue(ReelClearMode.wanted());

        // Reels closed with no turn-off, and opened again.
        Reel again = reel("reel 5");
        viewer.page = again;
        ReelClearMode.ready(new Object());
        assertFalse("what the old viewer was in went with it", ReelClearMode.wanted());
        ReelClearMode.paged();
        viewer.runPosted();
        assertEquals(Arrays.asList("reel 0 OVERFLOW_MENU", "reel 5 OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(ReelClearMode.wanted());
    }

    /**
     * #991: paused, the Reels viewer's setup leaves the handler's turn-on action as Instagram made
     * it, with both clear mode switches on, and nothing is kept to start.
     */
    @Test
    public void pausedTheHandlersActionStaysInstagrams() {
        Settings.START_REEL_CLEAR_MODE.save(true);
        Action456 stock = new Action456();
        viewer.actions.put(viewer.handler, stock);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        ReelClearMode.ready(viewer.handler);
        assertSame("a paused start wrapped Instagram's action", stock, viewer.actions.get(viewer.handler));
        assertFalse(ReelClearMode.starting());
    }

    @Test
    public void offPausedOrUnreadyNothingIsStarted() {
        Reel first = reel("reel 0");
        viewer.page = first;
        ReelClearMode.ready(viewer.handler);
        assertFalse("its own switch off", ReelClearMode.starting());
        ReelClearMode.paged();
        viewer.runPosted();
        assertEquals(0, viewer.asked);

        Settings.START_REEL_CLEAR_MODE.save(true);
        Settings.KEEP_REEL_CLEAR_MODE.save(false);
        ReelClearMode.ready(viewer.handler);
        assertFalse("Keep clear mode on off", ReelClearMode.starting());
        Settings.KEEP_REEL_CLEAR_MODE.save(true);

        ReelClearMode.ready(viewer.handler);
        assertTrue(ReelClearMode.starting());
        Settings.START_REEL_CLEAR_MODE.save(false);
        ReelClearMode.paged();
        viewer.runPosted();
        assertEquals("turned off before the try", 0, viewer.asked);
        assertFalse(ReelClearMode.starting());

        Settings.START_REEL_CLEAR_MODE.save(true);
        ReelClearMode.ready(viewer.handler);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        ReelClearMode.paged();
        viewer.runPosted();
        assertEquals("paused", 0, viewer.asked);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> ReelClearMode.ready(viewer.handler));
        assertFalse("unready", ReelClearMode.starting());
        assertTrue(viewer.turnedOn.isEmpty());
        assertFalse(started(1));
    }

    @Test
    public void aHandlerWithNoMenuReasonOrATurnOnThatThrowsStartsNothing() {
        Settings.START_REEL_CLEAR_MODE.save(true);
        Reel first = reel("reel 0");
        viewer.page = first;
        viewer.menuReason = null;
        ReelClearMode.ready(viewer.handler);
        ReelClearMode.paged();
        viewer.runPosted();
        assertEquals(0, viewer.asked);
        assertFalse(ReelClearMode.starting());

        viewer.menuReason = Reason.OVERFLOW_MENU;
        viewer.enterFailure = new IllegalStateException("the handler changed");
        ReelClearMode.ready(new Object());
        ReelClearMode.paged();
        viewer.runPosted();
        assertEquals(1, viewer.asked);
        assertTrue(reported("clear mode start"));
        assertFalse(ReelClearMode.starting());
        assertFalse(ReelClearMode.wanted());
        ReelClearMode.paged();
        viewer.runPosted();
        assertEquals("not tried again", 1, viewer.asked);
    }

    // ------------------------------------------------------------------ the Full screen icon (#480)

    private static boolean fullScreens(int times) {
        return HookStatus.report().toString().contains(ReelClearMode.FULL_SCREEN + " " + times);
    }

    @Test
    public void theFullScreenIconPutsItsReelInClearModeAndKeepCarriesIt() {
        Reel first = reel("reel 0");
        viewer.page = first;
        ReelClearMode.ready(viewer.handler);
        assertTrue(ReelClearMode.fullScreen(first));
        assertEquals("Instagram's turn-on, with its menu row's reason", List.of("reel 0 OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(HookStatus.report().toString(), fullScreens(1));
        assertTrue("Keep clear mode on carries it like your own", ReelClearMode.wanted());

        Reel second = reel("reel 1");
        swipe(first, second);
        assertEquals(List.of("reel 0 OVERFLOW_MENU", "reel 1 OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(counted(1));
    }

    @Test
    public void withKeepOffTheIconPutsOnlyItsReelInClearMode() {
        Settings.KEEP_REEL_CLEAR_MODE.save(false);
        Reel first = reel("reel 0");
        viewer.page = first;
        ReelClearMode.ready(viewer.handler);
        assertTrue(ReelClearMode.fullScreen(first));
        assertEquals(List.of("reel 0 OVERFLOW_MENU"), viewer.turnedOn);
        assertFalse(ReelClearMode.wanted());

        swipe(first, reel("reel 1"));
        assertEquals("the next reel shows its buttons", 1, viewer.asked);
        assertEquals(1, viewer.turnedOn.size());
    }

    @Test
    public void theIconLandsOnlyOnTheReelItWasTappedOnNewestViewerFirst() {
        Reel tapped = reel("tapped");
        Reel other = reel("other");
        Object older = new Object();
        Object newer = new Object();
        viewer.pageOf.put(older, tapped);
        viewer.pageOf.put(newer, other);
        ReelClearMode.ready(older);
        ReelClearMode.ready(newer);

        assertTrue(ReelClearMode.fullScreen(tapped));
        assertEquals("the newest viewer is asked first, then the one showing the reel", List.of(newer, older), viewer.askedHandlers);
        assertEquals("only the tapped reel went into clear mode", List.of("tapped OVERFLOW_MENU"), viewer.turnedOn);

        viewer.askedHandlers.clear();
        ReelClearMode.ready(older);
        assertTrue(ReelClearMode.fullScreen(tapped));
        assertEquals("a viewer opened again is the newest", List.of(older), viewer.askedHandlers);

        Reel gone = reel("gone");
        assertFalse("no viewer shows a reel scrolled away from", ReelClearMode.fullScreen(gone));
        assertEquals(2, viewer.turnedOn.size());
    }

    @Test
    public void noViewerNoReasonPausedOrFailingDoesNothing() {
        Reel first = reel("reel 0");
        viewer.page = first;
        assertFalse("no viewer yet", ReelClearMode.fullScreen(first));
        assertFalse(ReelClearMode.fullScreen(null));
        assertEquals(0, viewer.asked);

        ReelClearMode.ready(viewer.handler);
        viewer.menuReason = null;
        assertFalse("a handler with no menu row reason isn't asked", ReelClearMode.fullScreen(first));
        assertEquals(0, viewer.asked);

        viewer.menuReason = Reason.OVERFLOW_MENU;
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(ReelClearMode.fullScreen(first));
        assertEquals(0, viewer.asked);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        viewer.enterFailure = new IllegalStateException("the handler changed");
        assertFalse(ReelClearMode.fullScreen(first));
        assertTrue(reported("full screen icon"));
        assertFalse(ReelClearMode.wanted());

        // What failed left nothing behind: your own turn-on still works as Instagram's.
        viewer.enterFailure = null;
        tapClearMode();
        assertEquals(List.of("reel 0 OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(ReelClearMode.wanted());
    }

    // ------------------------------------------------------------------ a pinch (#744)

    private static boolean pinchedIn(int times) {
        return HookStatus.report().toString().contains(ReelClearMode.PINCHED_IN + " " + times);
    }

    private static boolean pinchedOut(int times) {
        return HookStatus.report().toString().contains(ReelClearMode.PINCHED_OUT + " " + times);
    }

    @Test
    public void aPinchPutsItsReelInClearModeAndASecondTakesItOut() {
        Reel first = reel("reel 0");
        viewer.page = first;
        ReelClearMode.ready(viewer.handler);
        assertTrue(ReelClearMode.pinched(first));
        assertEquals("Instagram's turn-on, with the pinch's reason", List.of("reel 0 PINCH_TO_ZOOM_IN"), viewer.turnedOn);
        assertTrue(HookStatus.report().toString(), pinchedIn(1));
        assertTrue("Keep clear mode on carries it like your own", ReelClearMode.wanted());

        assertTrue(ReelClearMode.pinched(first));
        assertEquals("the handler that put it in takes it out", List.of("reel 0 PINCH_TO_ZOOM_OUT"), viewer.leaves);
        assertEquals("nothing else turned on", 1, viewer.turnedOn.size());
        assertTrue(HookStatus.report().toString(), pinchedOut(1));
        assertFalse("leaving it by a pinch forgets Keep clear mode on", ReelClearMode.wanted());

        assertTrue(ReelClearMode.pinched(first));
        assertEquals("a third pinch puts it back", List.of("reel 0 PINCH_TO_ZOOM_IN", "reel 0 PINCH_TO_ZOOM_IN"), viewer.turnedOn);
        assertTrue(pinchedIn(2));
    }

    @Test
    public void aPinchTakesOutAReelYouPutInClearModeOrKeepCarriedTo() {
        Reel first = reel("reel 0");
        viewer.page = first;
        ReelClearMode.ready(viewer.handler);
        tapClearMode();
        assertTrue(ReelClearMode.pinched(first));
        assertEquals("from the menu", List.of("reel 0 PINCH_TO_ZOOM_OUT"), viewer.leaves);
        assertFalse(ReelClearMode.wanted());

        tapClearMode();
        Reel second = reel("reel 1");
        swipe(first, second);
        assertEquals(List.of("reel 0 OVERFLOW_MENU", "reel 0 OVERFLOW_MENU", "reel 1 OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(ReelClearMode.pinched(second));
        assertEquals("carried to", List.of("reel 0 PINCH_TO_ZOOM_OUT", "reel 1 PINCH_TO_ZOOM_OUT"), viewer.leaves);
        assertFalse(ReelClearMode.wanted());
    }

    @Test
    public void withKeepOffASwipeEndsItSoTheNextReelsPinchTurnsItOn() {
        Settings.KEEP_REEL_CLEAR_MODE.save(false);
        Reel first = reel("reel 0");
        viewer.page = first;
        ReelClearMode.ready(viewer.handler);
        assertTrue(ReelClearMode.pinched(first));
        assertFalse("Keep clear mode on is off", ReelClearMode.wanted());

        Reel second = reel("reel 1");
        swipe(first, second);
        assertEquals("the next reel shows its buttons", 1, viewer.turnedOn.size());
        assertTrue(ReelClearMode.pinched(second));
        assertEquals("a reel that isn't in it gets turned on", List.of("reel 0 PINCH_TO_ZOOM_IN", "reel 1 PINCH_TO_ZOOM_IN"), viewer.turnedOn);
        assertTrue("nothing was turned off", viewer.leaves.isEmpty());

        // A reel other than the one in clear mode is put in it too, not taken out.
        Reel third = reel("reel 2");
        viewer.page = third;
        assertTrue(ReelClearMode.pinched(third));
        assertEquals("reel 2 PINCH_TO_ZOOM_IN", viewer.turnedOn.get(2));
        assertTrue(viewer.leaves.isEmpty());
    }

    @Test
    public void aTurnOffThatRunsNothingLeavesTheNextPinchToTurnItOn() {
        Reel first = reel("reel 0");
        viewer.page = first;
        ReelClearMode.ready(viewer.handler);
        tapClearMode();
        viewer.leaveRunsNothing = true;
        assertFalse("Instagram's own write goes through", ReelClearMode.pinched(first));
        assertEquals(List.of("reel 0 PINCH_TO_ZOOM_OUT"), viewer.leaves);
        assertFalse(pinchedOut(1));

        assertTrue(ReelClearMode.pinched(first));
        assertEquals(List.of("reel 0 OVERFLOW_MENU", "reel 0 PINCH_TO_ZOOM_IN"), viewer.turnedOn);
        assertEquals("not asked to turn off again", 1, viewer.leaves.size());
    }

    @Test
    public void aBuildWithoutThePinchsReasonsUsesTheMenuAndTheExitButtons() {
        viewer.missingReasons.addAll(List.of(ReelClearMode.PINCH_IN, ReelClearMode.PINCH_OUT));
        Reel first = reel("reel 0");
        viewer.page = first;
        ReelClearMode.ready(viewer.handler);
        assertTrue(ReelClearMode.pinched(first));
        assertEquals(List.of("reel 0 OVERFLOW_MENU"), viewer.turnedOn);
        assertTrue(ReelClearMode.pinched(first));
        assertEquals(List.of("reel 0 EXIT_BUTTON"), viewer.leaves);

        viewer.missingReasons.add(ReelClearMode.EXIT_BUTTON);
        assertTrue(ReelClearMode.pinched(first));
        assertFalse("no reason to turn it off with: Instagram's own write goes through", ReelClearMode.pinched(first));
        assertEquals(1, viewer.leaves.size());
    }

    @Test
    public void noViewerPausedUnreadyOrFailingThePinchIsInstagrams() {
        Reel first = reel("reel 0");
        viewer.page = first;
        assertFalse("no viewer yet", ReelClearMode.pinched(first));
        assertFalse(ReelClearMode.pinched(null));
        assertEquals(0, viewer.asked);

        ReelClearMode.ready(viewer.handler);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", ReelClearMode.pinched(first));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertFalse("unready", ReelClearMode.pinched(first)));
        assertEquals(0, viewer.asked);

        Reel unreadable = reel("unreadable");
        viewer.unreadable = unreadable;
        assertFalse(ReelClearMode.pinched(unreadable));
        assertTrue(reported("pinch for clear mode"));
        assertEquals(0, viewer.asked);
    }

    /**
     * The hook in place of the pinch's write: with Pinch for clear mode on, the pinch goes through
     * the handler. Off, nothing is asked and the write goes through as Instagram has it.
     */
    @Test
    public void thePinchsWriteGoesThroughTheHandlerOnlyWithTheSwitchOn() {
        try {
            Reel first = reel("reel 0");
            viewer.page = first;
            ReelClearMode.ready(viewer.handler);
            Object target = new Object();
            ReelPinchClearMode.turn(target, first, 1);
            assertEquals("off, nothing is asked", 0, viewer.asked);

            Settings.PINCH_CLEAR_MODE.save(true);
            ReelPinchClearMode.turn(target, first, 1);
            assertEquals(List.of("reel 0 PINCH_TO_ZOOM_IN"), viewer.turnedOn);
            ReelPinchClearMode.turn(target, first, 0);
            assertEquals(List.of("reel 0 PINCH_TO_ZOOM_OUT"), viewer.leaves);
            ReelPinchClearMode.turn(target, null, 1);
            assertEquals("no reel asks nothing", 1, viewer.turnedOn.size());
        } finally {
            Settings.PINCH_CLEAR_MODE.resetToDefault();
        }
    }

    /** Builds whose pinch writes through the store's static write (386214562, 386214575) go the same way through {@link ReelPinchClearMode#write}. */
    @Test
    public void theStaticWriteOfAPinchGoesThroughTheHandlerToo() {
        try {
            Reel first = reel("reel 0");
            viewer.page = first;
            ReelClearMode.ready(viewer.handler);
            Object key = new Object();
            Object store = new Object();
            ReelPinchClearMode.write(first, key, store, Boolean.TRUE, 1);
            assertEquals("off, nothing is asked", 0, viewer.asked);

            Settings.PINCH_CLEAR_MODE.save(true);
            ReelPinchClearMode.write(first, key, store, Boolean.TRUE, 1);
            assertEquals(List.of("reel 0 PINCH_TO_ZOOM_IN"), viewer.turnedOn);
            ReelPinchClearMode.write(first, key, store, Boolean.FALSE, 1);
            assertEquals(List.of("reel 0 PINCH_TO_ZOOM_OUT"), viewer.leaves);
            ReelPinchClearMode.write(null, key, store, Boolean.TRUE, 1);
            assertEquals("no reel asks nothing", 1, viewer.turnedOn.size());
        } finally {
            Settings.PINCH_CLEAR_MODE.resetToDefault();
        }
    }

    /**
     * Always show seek bar in clear mode (#480) keeps the bar on a reel in clear mode with Keep clear
     * mode on. It can't invent one Instagram wouldn't draw, and paused the bar stays anyway.
     */
    @Test
    public void theSeekBarStaysInClearModeWithItsSwitchOn() {
        try {
            assertFalse("starts off", Settings.CLEAR_MODE_SEEK_BAR.defaultValue);
            assertFalse("off, Keep clear mode on takes it away", ReelClearMode.scrubber(1, 1));

            Settings.CLEAR_MODE_SEEK_BAR.save(true);
            assertTrue("on, it stays", ReelClearMode.scrubber(1, 1));
            assertTrue("out of clear mode, Instagram's yes stands", ReelClearMode.scrubber(1, 0));
            assertFalse("Instagram's no stands", ReelClearMode.scrubber(0, 1));

            Settings.KEEP_REEL_CLEAR_MODE.save(false);
            assertTrue("with Keep clear mode on off, it stays", ReelClearMode.scrubber(1, 1));
            Settings.KEEP_REEL_CLEAR_MODE.save(true);

            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertTrue("paused, it stays", ReelClearMode.scrubber(1, 1));
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
            assertFalse("nothing threw", reported("clear mode seek bar"));
        } finally {
            Settings.CLEAR_MODE_SEEK_BAR.resetToDefault();
        }
    }

    /**
     * Don't vibrate in clear mode (#480): the buzz Instagram plays drawing a reel's exit button is
     * skipped only with its switch on, whatever Keep clear mode on says, and plays while paused or
     * unready.
     */
    @Test
    public void theExitButtonsBuzzIsSkippedOnlyWithItsSwitchOn() {
        try {
            assertFalse("starts off", Settings.QUIET_REEL_CLEAR_MODE.defaultValue);
            assertFalse("off plays the buzz", ReelClearMode.quiet());

            Settings.QUIET_REEL_CLEAR_MODE.save(true);
            assertTrue(ReelClearMode.quiet());
            Settings.KEEP_REEL_CLEAR_MODE.save(false);
            assertTrue("clear mode you turn on yourself is quiet too", ReelClearMode.quiet());
            Settings.KEEP_REEL_CLEAR_MODE.save(true);

            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertFalse("paused plays the buzz", ReelClearMode.quiet());
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();

            SettingsContextRule.withoutContext(() -> assertFalse("unready plays the buzz", ReelClearMode.quiet()));
            assertTrue("and quiet again once resumed and ready", ReelClearMode.quiet());
            assertFalse("nothing threw", reported("clear mode vibration"));
        } finally {
            Settings.QUIET_REEL_CLEAR_MODE.resetToDefault();
        }
    }
}
