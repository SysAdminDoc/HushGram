/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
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
import java.util.ArrayList;
import java.util.List;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Endless carousel (#1009): a swipe past a carousel post's last page slides on to its first, and one
 * back from the first slides on to the last, as one page's slide in the swipe's direction: the pager
 * goes round the way Instagram lets some carousels go round, then takes one step through its own
 * animated page change, the one Carousel arrows taps make, so the dots, the page number and a video's
 * playback follow. The pager here hands each touch to the extension first in onInterceptTouchEvent and
 * onTouchEvent, as the patch has Instagram's do, and Android's own dispatch decides which of them sees
 * each event.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class CarouselEndlessTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final int WIDTH = 720, HEIGHT = 900;

    /** Instagram's carousel pager as the patch leaves it: the page getters, and each touch handed over first. */
    public static class TouchPager extends CarouselArrowsTest.FakePager {
        boolean reversed;
        /** How far past its page the pager's offset sits, as while it springs back from a swipe past an end. */
        float past;
        /** Whether the pager goes round, its first page again after its last, as Instagram's carousel mode does. */
        boolean looping;

        public TouchPager(Context context) {
            super(context);
        }

        public boolean getReverseLayout() {
            return reversed;
        }

        public boolean getCarouselModeEnabled() {
            return looping;
        }

        public void setCarouselModeEnabled(boolean on) {
            looping = on;
        }

        public float getCurrentOffset() {
            return at + loop + past;
        }

        /** Going round, Instagram's pager has no first or last offset. */
        public float getMinimumOffset() {
            return looping ? -Float.MAX_VALUE : loop;
        }

        public float getMaximumOffset() {
            return looping ? Float.MAX_VALUE : loop + (pages == null ? 0 : pages.getCount() - 1);
        }

        /** Whether a lifted swipe turns the pager itself, as Instagram's does after the hook has seen the lift. */
        boolean swipes;
        float downX;

        /**
         * Shows raw place [raw] as Instagram's pager does: going round, any place, onto the page it falls
         * on; otherwise held to the carousel's own pages, as its page change clamps the target.
         */
        void moveTo(int raw) {
            int count = pages.getCount();
            if (looping) {
                at = Math.floorMod(raw, count);
                loop = raw - at;
            } else {
                at = Math.max(0, Math.min(count - 1, raw - loop));
            }
        }

        /** Instagram binds the post again, as when it scrolls back into view: its own mode, the page kept. */
        void rebind() {
            looping = false;
            loop = 0;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            CarouselEndless.intercepted(this, event);
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            CarouselEndless.touched(this, event);
            if (!swipes) return true;
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = event.getX();
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP && Math.abs(event.getX() - downX) > getWidth() * CarouselEndless.SHARE) {
                int step = (event.getX() < downX) != reversed ? 1 : -1;
                // At an end page a pager that doesn't go round only springs back.
                if (looping || (at + step >= 0 && at + step < pages.getCount())) moveTo(at + loop + step);
            }
            return true;
        }
    }

    /** The main tabs' pager over the feed: it takes a sideways drag past twice the touch slop, as ViewPager2 does, unless a child asked it not to. */
    public static class TabPager extends FrameLayout {
        final int slop;
        float downX;
        boolean took;

        public TabPager(Context context) {
            super(context);
            slop = 2 * ViewConfiguration.get(context).getScaledTouchSlop();
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = event.getX();
                took = false;
            } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE && Math.abs(event.getX() - downX) > slop) {
                took = true;
                return true;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            return true;
        }
    }

    private ActivityController<Activity> controller;
    private Activity activity;
    private TabPager tabs;
    private TouchPager pager;
    private int frameId;
    private final List<Integer> turned = new ArrayList<>();
    /** Turns asked for while the pager sat past an end page, which Instagram's settle puts back on that page. */
    private final List<Integer> lost = new ArrayList<>();
    /** Whether the pager went round at each turn asked for. */
    private final List<Boolean> round = new ArrayList<>();

    @Before
    public void prepare() {
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = controller.get();
        CarouselArrows.resetForTests();
        CarouselEndless.resetForTests();
        frameId = View.generateViewId();
        CarouselArrows.idForTests(activity, frameId);
        CarouselArrows.turnForTests((carousel, page) -> {
            assertTrue(carousel == pager);
            if (pager.past != 0) {
                lost.add(page);
            } else {
                turned.add(page);
                round.add(pager.looping);
            }
        });
        pager = new TouchPager(activity);
        page(pager, false);
        page(pager, false);
        tabs = new TabPager(activity);
        tabs.addView(pager, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        activity.setContentView(tabs);
        idle();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.CAROUSEL_ENDLESS.save(true);
        HookStatus.clear();
    }

    @After
    public void restore() {
        CarouselArrows.resetForTests();
        CarouselEndless.resetForTests();
        Settings.CAROUSEL_ENDLESS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    /** A carousel page as Instagram builds it, its photo frame two levels in; [takesTouches] makes it keep a finger, as a photo's double tap does. */
    private void page(FrameLayout parent, boolean takesTouches) {
        FrameLayout page = new FrameLayout(activity);
        FrameLayout zoom = new FrameLayout(activity);
        FrameLayout frame = new FrameLayout(activity);
        frame.setId(frameId);
        frame.setClickable(takesTouches);
        zoom.addView(frame, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        page.addView(zoom, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        parent.addView(page, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    /** The main thread [millis] on, running what was posted for then. */
    private static void later(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    /** One finger from x [from] to x [to] across the middle of the pager, lifted there, and the frame after it. */
    private void swipe(float from, float to) {
        swipe(from, to, HEIGHT / 2f, HEIGHT / 2f);
    }

    private void swipe(float from, float to, float fromY, float toY) {
        long down = SystemClock.uptimeMillis();
        pager.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, from, fromY, 0));
        pager.dispatchTouchEvent(MotionEvent.obtain(down, down + 30, MotionEvent.ACTION_MOVE, (from * 2 + to) / 3, (fromY * 2 + toY) / 3, 0));
        pager.dispatchTouchEvent(MotionEvent.obtain(down, down + 60, MotionEvent.ACTION_MOVE, (from + to * 2) / 3, (fromY + toY * 2) / 3, 0));
        pager.dispatchTouchEvent(MotionEvent.obtain(down, down + 90, MotionEvent.ACTION_UP, to, toY, 0));
        idle();
    }

    /** One finger dragged from x [from] to x [to] two pixels at a time, as a phone reports a swipe, through the tabs' pager. */
    private void slowSwipe(float from, float to) {
        long down = SystemClock.uptimeMillis();
        float y = HEIGHT / 2f;
        tabs.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, from, y, 0));
        float step = to < from ? -2 : 2;
        int moves = (int) (Math.abs(to - from) / 2);
        for (int i = 1; i <= moves; i++) {
            tabs.dispatchTouchEvent(MotionEvent.obtain(down, down + i, MotionEvent.ACTION_MOVE, from + step * i, y, 0));
        }
        tabs.dispatchTouchEvent(MotionEvent.obtain(down, down + moves + 1, MotionEvent.ACTION_UP, to, y, 0));
        idle();
    }

    private static String report() {
        return String.join("\n", HookStatus.report());
    }

    @Test
    public void aSwipePastTheLastPageSlidesToTheFirst() {
        pager.at = 2;
        swipe(600, 200);
        assertEquals("one page on from page 2, the first page of the pager's next round", List.of(3), turned);
        assertTrue(report(), report().contains(CarouselEndless.COUNT + " 1"));
    }

    @Test
    public void aSwipeBackFromTheFirstPageSlidesToTheLast() {
        pager.at = 0;
        swipe(150, 550);
        assertEquals("one page back from page 0, the last page of the round before", List.of(-1), turned);
    }

    /**
     * On the phone the wrap slid back through every page between, with a blink (#1009). It now goes
     * round the way Instagram lets some carousels go round, then asks for one animated step in the
     * swipe's direction, never the far end's page and never an instant jump.
     */
    @Test
    public void aWrapAsksForOneSmoothStepNeverAJump() {
        pager.pages = CarouselArrowsTest.pages(5);
        pager.at = 4;
        swipe(600, 200);
        assertEquals("one step on, not a slide back across four pages", List.of(5), turned);
        assertEquals("going round when the step was asked for", List.of(true), round);

        CarouselEndless.resetForTests();
        turned.clear();
        round.clear();
        pager.looping = false;
        pager.at = 0;
        swipe(150, 550);
        assertEquals("one step back, not a slide on across four pages", List.of(-1), turned);
        assertEquals(List.of(true), round);
    }

    /**
     * Two and three page carousels wrapped the wrong way or not at all on the phone (#1009): the wrap
     * asked for the far end's page, which from a two page carousel's last page is one step back, and
     * from a three page one's two steps back through the middle. Swiped onward twice round and back
     * twice round, each carousel shows every page in turn, and each wrap HushGram asks for is one step
     * in the swipe's direction with the pager going round. Without Instagram binding the post again
     * the pager then goes round by itself; bound again after every swipe, each wrap is asked for anew.
     */
    @Test
    public void shortCarouselsWrapBothWaysAgainAndAgain() {
        for (int count = 2; count <= 3; count++) {
            for (boolean rebinds : new boolean[]{false, true}) {
                String which = count + " pages" + (rebinds ? ", bound again after each swipe" : "");
                CarouselEndless.resetForTests();
                pager.pages = CarouselArrowsTest.pages(count);
                pager.at = 0;
                pager.loop = 0;
                pager.looping = false;
                pager.swipes = true;
                List<Integer> steps = new ArrayList<>();
                List<Boolean> going = new ArrayList<>();
                CarouselArrows.turnForTests((carousel, raw) -> {
                    steps.add(raw - pager.getCurrentRawDataIndex());
                    going.add(pager.looping);
                    pager.moveTo(raw);
                });
                List<Integer> shown = new ArrayList<>(), expected = new ArrayList<>();
                for (int i = 0; i < 2 * count; i++) {
                    swipe(600, 200);
                    later(CarouselEndless.FRAME);
                    shown.add(pager.at);
                    expected.add((i + 1) % count);
                    if (rebinds) pager.rebind();
                }
                List<Integer> onward = new ArrayList<>(steps);
                steps.clear();
                for (int i = 0; i < 2 * count; i++) {
                    swipe(150, 550);
                    later(CarouselEndless.FRAME);
                    shown.add(pager.at);
                    expected.add(Math.floorMod(-(i + 1), count));
                    if (rebinds) pager.rebind();
                }
                assertEquals(which, expected, shown);
                // Onward, past the last page twice; back, past the first page twice, when bound again each time.
                assertEquals(which, rebinds ? List.of(1, 1) : List.of(1), onward);
                assertEquals(which, rebinds ? List.of(-1, -1) : List.of(), steps);
                assertFalse(which, going.contains(false));
            }
        }
    }

    /** A carousel that already goes round, Instagram's own or one wrapped before, moves past its end by itself. */
    @Test
    public void aCarouselGoingRoundIsLeftToTheSwipe() {
        pager.looping = true;
        pager.at = 2;
        swipe(600, 200);
        pager.at = 0;
        swipe(150, 550);
        assertEquals(List.of(), turned);
    }

    /** A pager without the way to go round still wraps, by sliding to the far end as before. */
    @Test
    public void aPagerThatCannotGoRoundSlidesToTheFarEnd() {
        tabs.removeView(pager);
        FarPager far = new FarPager(activity);
        page(far, false);
        page(far, false);
        tabs.addView(far, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        idle();
        List<Integer> asked = new ArrayList<>();
        CarouselArrows.turnForTests((carousel, page) -> asked.add(page));
        far.at = 2;
        long down = SystemClock.uptimeMillis();
        far.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, 600, 450, 0));
        far.dispatchTouchEvent(MotionEvent.obtain(down, down + 30, MotionEvent.ACTION_MOVE, 400, 450, 0));
        far.dispatchTouchEvent(MotionEvent.obtain(down, down + 60, MotionEvent.ACTION_UP, 200, 450, 0));
        idle();
        assertEquals(List.of(0), asked);
        assertTrue(report(), report().contains("setCarouselModeEnabled"));
    }

    /** A pager from a build without Instagram's carousel mode: the page getters and the touches, nothing to go round with. */
    public static class FarPager extends CarouselArrowsTest.FakePager {
        public FarPager(Context context) {
            super(context);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            CarouselEndless.intercepted(this, event);
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            CarouselEndless.touched(this, event);
            return true;
        }
    }

    /**
     * On the phone a swipe past the last page left the pager there every time (#1009): its offset sat
     * past the last page after the lift, and each frame of Instagram's settle put the turn's target
     * back on that page. The wrap waits for the pager to spring back inside its pages, then turns it.
     */
    @Test
    public void aWrapWaitsForThePagerToSpringBackFromPastTheLastPage() {
        pager.at = 2;
        pager.past = 0.3f;
        swipe(600, 200);
        assertEquals("no turn while the pager sits past its last page", List.of(), lost);
        assertEquals(List.of(), turned);
        pager.past = 0;
        later(CarouselEndless.FRAME);
        assertEquals(List.of(3), turned);
        assertEquals(List.of(), lost);
        assertTrue(report(), report().contains(CarouselEndless.COUNT + " 1"));
    }

    @Test
    public void aWrapWaitsForThePagerToSpringBackFromBeforeTheFirstPage() {
        pager.at = 0;
        pager.past = -0.25f;
        swipe(150, 550);
        later(CarouselEndless.FRAME * 3);
        assertEquals(List.of(), turned);
        pager.past = 0;
        later(CarouselEndless.FRAME);
        assertEquals(List.of(-1), turned);
        assertEquals(List.of(), lost);
    }

    /** A pager that never comes back inside its pages stays on its page, and the report says so. */
    @Test
    public void aPagerThatNeverSpringsBackIsLeftOnItsPage() {
        pager.at = 2;
        pager.past = 0.3f;
        swipe(600, 200);
        later(CarouselEndless.FRAME * (CarouselEndless.LOOKS + 4));
        assertEquals(List.of(), lost);
        assertEquals(List.of(), turned);
        assertTrue(report(), report().contains(CarouselEndless.COUNT_GAVE_UP + " 1"));
        assertFalse(report(), report().contains(CarouselEndless.COUNT));
    }

    /** A finger put down while the pager springs back is a new gesture: the wrap waiting gives way to it. */
    @Test
    public void aNewTouchCallsOffAWrapStillWaiting() {
        pager.at = 2;
        pager.past = 0.3f;
        swipe(600, 200);
        long down = SystemClock.uptimeMillis();
        pager.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, 400, 400, 0));
        pager.past = 0;
        later(CarouselEndless.FRAME * 4);
        assertEquals(List.of(), turned);
        assertEquals(List.of(), lost);
    }

    /**
     * In Home the main tabs' pager sits over the feed and takes a sideways drag Instagram's pager lets
     * go at an end page. A drag past the end stays with the carousel and wraps it; one inside the
     * carousel, which the fake pager here doesn't claim, still goes to the tabs.
     */
    @Test
    public void aSwipePastTheEndStaysWithTheCarouselOverTheTabs() {
        pager.at = 2;
        slowSwipe(600, 200);
        assertFalse("the tabs left the swipe alone", tabs.took);
        assertEquals(List.of(3), turned);

        turned.clear();
        pager.looping = false;
        pager.at = 1;
        slowSwipe(600, 200);
        assertTrue("a swipe in the middle isn't claimed", tabs.took);
        assertEquals(List.of(), turned);
    }

    /** A carousel that loops counts its pages from further on: the turn names the pager's own count. */
    @Test
    public void theTurnUsesThePagersOwnCount() {
        pager.at = 2;
        pager.loop = 30;
        swipe(600, 200);
        assertEquals(List.of(33), turned);
    }

    /** The page's photo keeping the finger, for its double tap: the pager still sees the swipe on its way. */
    @Test
    public void aSwipeOverAPhotoThatKeepsTheFingerStillWraps() {
        pager.removeAllViews();
        page(pager, true);
        page(pager, true);
        idle();
        pager.at = 2;
        swipe(600, 200);
        assertEquals(List.of(3), turned);
    }

    /** A right-to-left carousel runs the other way: its last page is passed with a swipe to the right. */
    @Test
    public void aReversedCarouselWrapsTheOtherWay() {
        pager.reversed = true;
        pager.at = 2;
        swipe(150, 550);
        assertEquals(List.of(3), turned);
        turned.clear();
        pager.looping = false;
        swipe(600, 200);
        assertEquals("a swipe the other way is Instagram's", List.of(), turned);
    }

    @Test
    public void aSwipeInsideTheCarouselIsInstagrams() {
        pager.at = 1;
        swipe(600, 200);
        swipe(150, 550);
        pager.at = 2;
        swipe(150, 550);
        pager.at = 0;
        swipe(600, 200);
        assertEquals(List.of(), turned);
    }

    /** A tap, a double tap's taps, a short nudge or a scroll of the feed down the page move nothing. */
    @Test
    public void tapsNudgesAndFeedScrollsMoveNothing() {
        pager.at = 2;
        swipe(360, 360);
        swipe(360, 362);
        swipe(400, 360);
        swipe(400, 300, 100, 800);
        assertEquals(List.of(), turned);
    }

    /** A pager that moved to another page during the swipe already did what the swipe asked. */
    @Test
    public void aPagerThatMovedDuringTheSwipeIsLeftAlone() {
        pager.at = 2;
        long down = SystemClock.uptimeMillis();
        pager.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, 600, 400, 0));
        pager.dispatchTouchEvent(MotionEvent.obtain(down, down + 30, MotionEvent.ACTION_MOVE, 300, 400, 0));
        pager.at = 1;
        pager.dispatchTouchEvent(MotionEvent.obtain(down, down + 60, MotionEvent.ACTION_UP, 200, 400, 0));
        idle();
        assertEquals(List.of(), turned);
    }

    /** Two fingers zoom the photo; they never wrap the carousel. */
    @Test
    public void aPinchIsLeftAlone() {
        pager.at = 2;
        long down = SystemClock.uptimeMillis();
        pager.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, 600, 400, 0));
        MotionEvent.PointerProperties[] fingers = {new MotionEvent.PointerProperties(), new MotionEvent.PointerProperties()};
        fingers[0].id = 0;
        fingers[1].id = 1;
        MotionEvent.PointerCoords[] at = {new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()};
        at[0].x = 600;
        at[0].y = 400;
        at[1].x = 300;
        at[1].y = 500;
        pager.dispatchTouchEvent(MotionEvent.obtain(down, down + 20, MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                2, fingers, at, 0, 0, 1f, 1f, 0, 0, 0, 0));
        pager.dispatchTouchEvent(MotionEvent.obtain(down, down + 60, MotionEvent.ACTION_UP, 200, 400, 0));
        idle();
        assertEquals(List.of(), turned);
    }

    /** A one-page post has nowhere to wrap to. */
    @Test
    public void aOnePagePostDoesNothing() {
        pager.pages = CarouselArrowsTest.pages(1);
        pager.at = 0;
        swipe(600, 200);
        swipe(150, 550);
        assertEquals(List.of(), turned);
    }

    /** A pager holding no carousel page, the story viewer's say, is never wrapped. */
    @Test
    public void aPagerWithoutAPostsPageIsLeftAlone() {
        pager.removeAllViews();
        pager.addView(new FrameLayout(activity), new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        idle();
        pager.at = 2;
        swipe(600, 200);
        assertEquals(List.of(), turned);
    }

    @Test
    public void offOrPausedNothingWraps() {
        pager.at = 2;
        Settings.CAROUSEL_ENDLESS.save(false);
        swipe(600, 200);
        Settings.CAROUSEL_ENDLESS.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        swipe(600, 200);
        assertEquals(List.of(), turned);
    }
}
