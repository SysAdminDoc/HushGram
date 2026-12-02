/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import app.hushgram.extension.instagram.misc.AccentHue;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Carousel arrows (#417): a back and a next arrow over each feed carousel, shown where they lead somewhere, and a tap turns the page. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class CarouselArrowsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final int WIDTH = 720, HEIGHT = 900, HEADER = 120, FOOTER = 80;
    private static final String FAMILY = "Carousel arrows";

    /** A carousel's pages, as many as asked for. */
    static BaseAdapter pages(int count) {
        return new BaseAdapter() {
            @Override public int getCount() {
                return count;
            }
            @Override public Object getItem(int position) {
                return null;
            }
            @Override public long getItemId(int position) {
                return position;
            }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                return null;
            }
        };
    }

    /** Instagram's pager as far as the helper sees it: the page getters 453's ReboundViewPager keeps by name. */
    public static class FakePager extends FrameLayout {
        int at;
        /** How far the pager's own count is from the page shown, as in a carousel that loops. */
        int loop;
        BaseAdapter pages = pages(3);

        public FakePager(Context context) {
            super(context);
        }

        public int getCurrentDataIndex() {
            return pages == null ? -1 : at;
        }

        public int getCurrentRawDataIndex() {
            return at + loop;
        }

        public Adapter getAdapter() {
            return pages;
        }
    }

    /** A pager with the page getters but no adapter getter. */
    public static class OldPager extends FrameLayout {
        public OldPager(Context context) {
            super(context);
        }

        public int getCurrentDataIndex() {
            return 0;
        }

        public int getCurrentRawDataIndex() {
            return 0;
        }
    }

    private ActivityController<Activity> controller;
    private Activity activity;
    private FrameLayout root;
    private LinearLayout column;
    private FrameLayout footer;
    private View instagramDots;
    private FakePager pager;
    private int frameId;
    private final List<Integer> turned = new ArrayList<>();

    @Before
    public void prepare() {
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = controller.get();
        CarouselArrows.resetForTests();
        frameId = View.generateViewId();
        CarouselArrows.idForTests(activity, frameId);
        int dotsId = View.generateViewId();
        CarouselArrows.dotsIdForTests(activity, dotsId);
        CarouselArrows.turnForTests((carousel, page) -> {
            assertTrue(carousel == pager);
            turned.add(page);
        });

        // The post: a frame layout holding a column with the header above the carousel.
        root = new FrameLayout(activity);
        column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(new View(activity), new LinearLayout.LayoutParams(WIDTH, HEADER));
        pager = new FakePager(activity);
        column.addView(pager, new LinearLayout.LayoutParams(WIDTH, HEIGHT));
        root.addView(column, new FrameLayout.LayoutParams(WIDTH, HEADER + HEIGHT));
        page(pager);
        page(pager);
        // The feed's next row holds Instagram's own dots, centered under the carousel, as 453 lays out a post's buttons.
        LinearLayout feed = new LinearLayout(activity);
        feed.setOrientation(LinearLayout.VERTICAL);
        feed.addView(root, new LinearLayout.LayoutParams(WIDTH, HEADER + HEIGHT));
        footer = new FrameLayout(activity);
        instagramDots = new View(activity);
        instagramDots.setId(dotsId);
        footer.addView(instagramDots, new FrameLayout.LayoutParams(60, 12, Gravity.CENTER));
        feed.addView(footer, new LinearLayout.LayoutParams(WIDTH, FOOTER));
        activity.setContentView(feed);
        shadowOf(Looper.getMainLooper()).idle();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.CAROUSEL_ARROWS.resetToDefault();
        Settings.CAROUSEL_DOTS_PILL.resetToDefault();
        Settings.CAROUSEL_PILL_LOOK.resetToDefault();
        HookStatus.clear();
    }

    /** A carousel page as 453 builds it: the page, its zoom container, then the photo frame. */
    private FrameLayout page(FrameLayout parent) {
        FrameLayout page = new FrameLayout(activity);
        FrameLayout zoom = new FrameLayout(activity);
        FrameLayout frame = new FrameLayout(activity);
        frame.setId(frameId);
        zoom.addView(frame);
        page.addView(zoom);
        parent.addView(page, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        return page;
    }

    @After
    public void restore() {
        CarouselArrows.resetForTests();
        FeedSeekBar.resetForTests();
        Settings.FEED_SEEK_BAR.resetToDefault();
        Settings.FEED_SEEK_TIME.resetToDefault();
        Settings.CAROUSEL_ARROWS.resetToDefault();
        Settings.CAROUSEL_ARROWS_SWAPPED.resetToDefault();
        Settings.CAROUSEL_DOTS_PILL.resetToDefault();
        Settings.CAROUSEL_PILL_LOOK.resetToDefault();
        Settings.CAROUSEL_HIDE_NUMBER.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    /** Runs a frame's pre-draw through the window's observer, which a row out of the window has no part in. True when the frame is held back. */
    private boolean frame() {
        return activity.getWindow().getDecorView().getViewTreeObserver().dispatchOnPreDraw();
    }

    /** Lays the screen out and draws a frame, as after a swipe. */
    private void settle() {
        shadowOf(Looper.getMainLooper()).idle();
        frame();
    }

    private float density() {
        return activity.getResources().getDisplayMetrics().density;
    }

    private boolean shows(View arrow) {
        return arrow.getVisibility() == View.VISIBLE;
    }

    private View back() {
        return CarouselArrows.backForTests(pager);
    }

    private View next() {
        return CarouselArrows.nextForTests(pager);
    }

    private void on() {
        Settings.CAROUSEL_ARROWS.save(true);
        CarouselArrows.watch(activity);
        assertFalse("no frame is held back for the arrows", frame());
    }

    @Test
    public void offToStartLeavesCarouselsAlone() {
        assertFalse(Settings.CAROUSEL_ARROWS.get());

        CarouselArrows.watch(activity);
        frame();

        assertFalse(CarouselArrows.listeningForTests(activity));
        assertEquals(0, CarouselArrows.withArrowsForTests());
        assertEquals(1, root.getChildCount());
    }

    @Test
    public void theFirstPageShowsOnlyNextOverTheCarouselsRightEdgeHalfwayDown() {
        on();
        settle();

        assertEquals(1, CarouselArrows.withArrowsForTests());
        assertEquals("both arrows sit in the post's frame layout", 3, root.getChildCount());
        assertTrue(back().getParent() == root && next().getParent() == root);
        assertFalse(shows(back()));
        assertTrue(shows(next()));
        assertEquals("Previous page", back().getContentDescription().toString());
        assertEquals("Next page", next().getContentDescription().toString());
        assertTrue(next().isClickable());

        float d = density(), touch = CarouselArrows.TOUCH * d;
        float inset = (CarouselArrows.MARGIN - (CarouselArrows.TOUCH - CarouselArrows.BUTTON) / 2) * d;
        float top = HEADER + HEIGHT / 2f - touch / 2;
        assertEquals(Math.round(touch), next().getWidth());
        assertEquals(Math.round(WIDTH - inset - touch), next().getLeft() + next().getTranslationX(), 0f);
        assertEquals(Math.round(top), next().getTop() + next().getTranslationY(), 0f);
        assertEquals(Math.round(inset), back().getLeft() + back().getTranslationX(), 0f);
        assertEquals(Math.round(top), back().getTop() + back().getTranslationY(), 0f);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("Counted: " + CarouselArrows.COUNT_SHOWN + " 1"));
        assertTrue(HookStatus.missing(FAMILY).toString(), HookStatus.missing(FAMILY).isEmpty());

        assertFalse("nor on the next frame", frame());
        settle();
        assertEquals("a carousel gets its arrows once", 3, root.getChildCount());
    }

    /** Next arrow on the left (#981): next sits over the left edge, back over the right, and each still goes its own way. */
    @Test
    public void nextArrowOnTheLeftTradesTheTwoPlacesAndKeepsWhereEachGoes() {
        Settings.CAROUSEL_ARROWS_SWAPPED.save(true);
        on();
        pager.at = 1;
        pager.loop = 300;
        settle();

        float d = density(), touch = CarouselArrows.TOUCH * d;
        float inset = (CarouselArrows.MARGIN - (CarouselArrows.TOUCH - CarouselArrows.BUTTON) / 2) * d;
        float top = HEADER + HEIGHT / 2f - touch / 2;
        assertEquals(Math.round(inset), next().getLeft() + next().getTranslationX(), 0f);
        assertEquals(Math.round(WIDTH - inset - touch), back().getLeft() + back().getTranslationX(), 0f);
        assertEquals(Math.round(top), next().getTop() + next().getTranslationY(), 0f);
        assertEquals(Math.round(top), back().getTop() + back().getTranslationY(), 0f);
        assertEquals("Next page", next().getContentDescription().toString());

        assertTrue(next().performClick());
        assertTrue(back().performClick());
        assertEquals(Arrays.asList(302, 300), turned);

        Settings.CAROUSEL_ARROWS_SWAPPED.save(false);
        settle();
        assertEquals("off again, next goes back to the right", Math.round(WIDTH - inset - touch),
                next().getLeft() + next().getTranslationX(), 0f);
        assertEquals(Math.round(inset), back().getLeft() + back().getTranslationX(), 0f);
    }

    @Test
    public void theArrowsFollowTheCarouselsPage() {
        on();

        pager.at = 1;
        assertFalse(frame());
        assertTrue("a middle page shows both", shows(back()) && shows(next()));

        pager.at = 2;
        assertFalse(frame());
        assertTrue("the last page shows back only", shows(back()) && !shows(next()));

        pager.at = 0;
        assertFalse(frame());
        assertTrue(!shows(back()) && shows(next()));
    }

    @Test
    public void aCarouselOfOnePageShowsNeither() {
        pager.pages = pages(1);

        on();

        assertNotNull(back());
        assertFalse(shows(back()));
        assertFalse(shows(next()));
    }

    @Test
    public void aCarouselWithNoPagesYetShowsNeither() {
        pager.pages = null;

        Settings.CAROUSEL_ARROWS.save(true);
        CarouselArrows.watch(activity);
        frame();

        assertFalse(shows(back()));
        assertFalse(shows(next()));
    }

    @Test
    public void aTapTurnsThePagerOnePageThroughItsOwnCount() {
        on();
        pager.at = 1;
        pager.loop = 300;
        frame();

        assertTrue(next().performClick());
        assertTrue(back().performClick());

        assertEquals(Arrays.asList(302, 300), turned);
    }

    @Test
    public void aTapPastEitherEndTurnsNothing() {
        on();

        back().performClick();
        pager.at = 2;
        next().performClick();

        assertTrue(turned.toString(), turned.isEmpty());
    }

    @Test
    public void aTurnThatThrowsIsReportedAndTheScreenStays() {
        CarouselArrows.turnForTests((carousel, page) -> {
            throw new IllegalStateException("refused");
        });
        on();

        next().performClick();

        assertTrue(shows(next()));
        String missing = HookStatus.missing(FAMILY).toString();
        assertTrue(missing, missing.contains("'carousel arrows tap' hook (it threw java.lang.IllegalStateException)"));
    }

    @Test
    public void aCarouselThatLeavesTheWindowLosesItsArrows() {
        on();

        root.removeView(column);
        frame();

        assertEquals(0, CarouselArrows.withArrowsForTests());
        assertEquals(0, root.getChildCount());
    }

    /**
     * #425: the feed reuses a row it scrolled away, so a carousel keeps its arrows and pill for the row's
     * return. Adding them again would lay the whole feed out each time, and no frame is held back either
     * way. Instagram's dots are its own while the row is gone.
     */
    @Test
    public void aRowScrolledOutAndBackAddsNothingAndLaysNothingOut() {
        Settings.CAROUSEL_ARROWS.save(true);
        pillOn();
        settle();
        View arrow = next();
        CarouselArrows.Pill held = pill();
        assertEquals(0f, instagramDots.getAlpha(), 0f);
        ViewGroup feed = (ViewGroup) root.getParent();

        feed.removeView(root);
        assertFalse(frame());
        settle();

        assertEquals("the row keeps both arrows and the pill", 4, root.getChildCount());
        assertEquals(1, CarouselArrows.withArrowsForTests());
        assertEquals(1f, instagramDots.getAlpha(), 0f);

        feed.addView(root, 0, new LinearLayout.LayoutParams(WIDTH, HEADER + HEIGHT));
        settle();
        assertFalse(frame());

        assertSame(arrow, next());
        assertSame(held, pill());
        assertEquals(4, root.getChildCount());
        assertFalse("nothing asked for another layout", root.isLayoutRequested());
        assertTrue(shows(next()) && shows(pill()));
        assertEquals(0f, instagramDots.getAlpha(), 0f);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("Counted: " + CarouselArrows.COUNT_SHOWN + " 1"));
    }

    /** A row the feed isn't holding at the moment still loses its arrows when the switch goes off. */
    @Test
    public void offTakesTheArrowsOffARowOutOfTheWindow() {
        on();
        settle();
        ((ViewGroup) root.getParent()).removeView(root);
        settle();
        assertEquals(3, root.getChildCount());

        Settings.CAROUSEL_ARROWS.save(false);
        frame();

        assertEquals(0, CarouselArrows.withArrowsForTests());
        assertEquals(1, root.getChildCount());
    }

    /** The arrows lead back through their host to the carousel, so what remembers them must not keep every row scrolled past. */
    @Test
    public void aRowNothingElseHoldsCanBeCollected() throws InterruptedException {
        on();
        settle();
        ((ViewGroup) root.getParent()).removeView(root);
        settle();
        WeakReference<View> row = new WeakReference<>(pager);
        pager = null;
        root = null;
        column = null;

        for (int i = 0; i < 40 && row.get() != null; i++) {
            System.gc();
            Thread.sleep(25);
            frame();
        }

        assertNull("the arrows kept a row nothing else holds", row.get());
    }

    /** The arrows stay as long as their host holds them, however often memory is reclaimed in between. */
    @Test
    public void arrowsOnAKeptRowSurviveACollection() throws InterruptedException {
        on();
        settle();
        View arrow = next();
        for (int i = 0; i < 5; i++) {
            System.gc();
            Thread.sleep(10);
            settle();
        }

        assertSame(arrow, next());
        assertEquals(3, root.getChildCount());
    }

    /** Each class is asked about once and remembered, so the answers must stay each class's own. */
    @Test
    public void dotsAreKnownByClassEveryTimeAndOnlyThoseAre() {
        View dots = new CirclePageIndicator(activity);
        View other = new View(activity);
        for (int i = 0; i < 2; i++) {
            assertTrue(CarouselArrows.isDots(dots, 0));
            assertFalse(CarouselArrows.isDots(other, 0));
        }
    }

    @Test
    public void offTakesEveryArrowAway() {
        on();

        Settings.CAROUSEL_ARROWS.save(false);
        frame();

        assertFalse(CarouselArrows.listeningForTests(activity));
        assertEquals(0, CarouselArrows.withArrowsForTests());
        assertEquals(1, root.getChildCount());
        assertNull(back());
    }

    @Test
    public void pausedReadsAsOff() {
        Settings.CAROUSEL_ARROWS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);

        CarouselArrows.watch(activity);
        frame();

        assertFalse(CarouselArrows.listeningForTests(activity));
        assertEquals(1, root.getChildCount());
    }

    @Test
    public void flippingTheSwitchUnderSettingsShowsArrowsWithoutAResume() {
        CarouselArrows.watch(activity);
        assertFalse(CarouselArrows.listeningForTests(activity));

        Settings.CAROUSEL_ARROWS.save(true);
        CarouselArrows.switchChanged(activity);
        shadowOf(Looper.getMainLooper()).idle();
        frame();

        assertTrue(CarouselArrows.listeningForTests(activity));
        assertTrue(shows(next()));
    }

    /** A carousel whose pages on screen are all videos is found by the video page frame. */
    @Test
    public void aCarouselShowingOnlyVideosGetsArrowsToo() {
        int videoId = View.generateViewId();
        CarouselArrows.videoIdForTests(activity, videoId);
        pager.removeAllViews();
        frameId = videoId;
        page(pager);
        shadowOf(Looper.getMainLooper()).idle();

        on();

        assertTrue(shows(next()));
    }

    @Test
    public void aPagerWithoutItsAdapterGetterIsLeftAloneAndSaysSo() {
        column.removeView(pager);
        OldPager old = new OldPager(activity);
        column.addView(old, new LinearLayout.LayoutParams(WIDTH, HEIGHT));
        page(old);
        shadowOf(Looper.getMainLooper()).idle();
        Settings.CAROUSEL_ARROWS.save(true);

        CarouselArrows.watch(activity);
        assertFalse(frame());

        assertEquals(0, CarouselArrows.withArrowsForTests());
        assertEquals(1, root.getChildCount());
        String missing = HookStatus.missing(FAMILY).toString();
        assertTrue(missing, missing.contains("getAdapter"));
    }

    /** A page frame with no pager above it is left as it is. */
    @Test
    public void aFrameWithoutAKnownPagerIsLeftAlone() {
        column.removeView(pager);
        FrameLayout plain = new FrameLayout(activity);
        column.addView(plain, new LinearLayout.LayoutParams(WIDTH, HEIGHT));
        page(plain);
        shadowOf(Looper.getMainLooper()).idle();
        Settings.CAROUSEL_ARROWS.save(true);

        CarouselArrows.watch(activity);
        assertFalse(frame());

        assertEquals(0, CarouselArrows.withArrowsForTests());
        assertTrue(HookStatus.missing(FAMILY).toString(), HookStatus.missing(FAMILY).isEmpty());
    }

    private CarouselArrows.Pill pill() {
        return CarouselArrows.pillForTests(pager);
    }

    private void pillOn() {
        Settings.CAROUSEL_DOTS_PILL.save(true);
        CarouselArrows.watch(activity);
        assertFalse("no frame is held back for the pill", frame());
    }

    /** #419: the page dots move onto a round pill over the bottom middle of the carousel, and Instagram's own fade out. */
    @Test
    public void thePillShowsThePageOverTheCarouselsBottomAndInstagramsDotsFade() {
        pillOn();
        settle();

        assertEquals(1, CarouselArrows.withArrowsForTests());
        assertNull("the arrows' switch is off", back());
        assertEquals("the pill sits in the post's frame layout", 2, root.getChildCount());
        assertTrue(pill().getParent() == root);
        assertTrue(shows(pill()));
        assertEquals(0, pill().at);
        assertEquals(3, pill().count);
        assertFalse(pill().isClickable());
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, pill().getImportantForAccessibility());

        float d = density();
        int wide = CarouselArrows.Pill.widest(d);
        assertEquals(wide, pill().getWidth());
        assertEquals(Math.round(CarouselArrows.PILL_HEIGHT * d), pill().getHeight());
        assertEquals(Math.round(WIDTH / 2f - wide / 2f), pill().getLeft() + pill().getTranslationX(), 0f);
        assertEquals(Math.round(HEADER + HEIGHT - (CarouselArrows.PILL_MARGIN + CarouselArrows.PILL_HEIGHT) * d),
                pill().getTop() + pill().getTranslationY(), 0f);
        assertEquals(0f, instagramDots.getAlpha(), 0f);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("Counted: " + CarouselArrows.COUNT_PILLS + " 1"));
        assertFalse(report, report.contains(CarouselArrows.COUNT_SHOWN));
        assertTrue(HookStatus.missing(FAMILY).toString(), HookStatus.missing(FAMILY).isEmpty());

        assertFalse("nor on the next frame", frame());
    }

    /** #471: a feed seek bar along the bottom of a carousel's video goes where the pill sat, so the pill moves above it. */
    @Test
    public void thePillGoesAboveTheFeedSeekBarOnTheCarouselsVideo() {
        FrameLayout photo = (FrameLayout) ((ViewGroup) ((ViewGroup) pager.getChildAt(0)).getChildAt(0)).getChildAt(0);
        View cover = new View(activity);
        photo.addView(cover, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        Object player = new Object();
        FeedSeekBar.playerForTests(new FeedSeekBar.Player() {
            @Override public View view(Object of) { return of == player ? cover : null; }
            @Override public boolean seekTo(Object of, int positionMs) { return true; }
            @Override public boolean pause(Object of) { return true; }
            @Override public boolean play(Object of) { return true; }
        });
        Settings.FEED_SEEK_BAR.save(true);
        FeedSeekBar.progress(player, 1000, 5000);
        pillOn();
        settle();

        View bar = FeedSeekBar.shownBar();
        assertNotNull(bar);
        assertTrue("the bar sits in the carousel's photo frame", bar.getParent() == photo);
        float d = density();
        float barTop = HEADER + HEIGHT - Math.round(FeedSeekBar.HEIGHT_DP * d);
        assertEquals(barTop - (CarouselArrows.PILL_OVER_BAR + CarouselArrows.PILL_HEIGHT) * d,
                pill().getTop() + pill().getTranslationY(), 1f);
        assertTrue("the pill clears the bar", pill().getTop() + pill().getTranslationY() + pill().getHeight() <= barTop);

        Settings.FEED_SEEK_BAR.save(false);
        FeedSeekBar.progress(player, 2000, 5000);
        settle();
        assertNull("the bar hides with its switch", FeedSeekBar.shownBar());
        assertEquals(Math.round(HEADER + HEIGHT - (CarouselArrows.PILL_MARGIN + CarouselArrows.PILL_HEIGHT) * d),
                pill().getTop() + pill().getTranslationY(), 1f);
    }

    /** #711: the time over the feed seek bar's middle is part of the bar, so the pill goes above the time too. */
    @Test
    public void thePillGoesAboveTheTimeOverTheFeedSeekBar() {
        FrameLayout photo = (FrameLayout) ((ViewGroup) ((ViewGroup) pager.getChildAt(0)).getChildAt(0)).getChildAt(0);
        View cover = new View(activity);
        photo.addView(cover, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        Object player = new Object();
        FeedSeekBar.playerForTests(new FeedSeekBar.Player() {
            @Override public View view(Object of) { return of == player ? cover : null; }
            @Override public boolean seekTo(Object of, int positionMs) { return true; }
            @Override public boolean pause(Object of) { return true; }
            @Override public boolean play(Object of) { return true; }
        });
        Settings.FEED_SEEK_BAR.save(true);
        Settings.FEED_SEEK_TIME.save(true);
        FeedSeekBar.progress(player, 1000, 5000);
        pillOn();
        settle();

        View time = FeedSeekBar.shownTime();
        assertNotNull(time);
        assertTrue("the time sits in the carousel's photo frame", time.getParent() == photo);
        Rect at = new Rect(0, 0, time.getWidth(), time.getHeight());
        root.offsetDescendantRectToMyCoords(time, at);
        float d = density();
        float barTop = HEADER + HEIGHT - Math.round(FeedSeekBar.HEIGHT_DP * d);
        assertTrue("the time has a size", at.height() > 0 && at.width() > 0);
        assertTrue("the time sits over the bar", at.bottom <= barTop);
        assertEquals(at.top - (CarouselArrows.PILL_OVER_BAR + CarouselArrows.PILL_HEIGHT) * d,
                pill().getTop() + pill().getTranslationY(), 1f);

        Settings.FEED_SEEK_TIME.save(false);
        FeedSeekBar.progress(player, 2000, 5000);
        settle();
        assertNull("the time goes with its switch", FeedSeekBar.shownTime());
        assertEquals("and the pill sits just over the bar again", barTop - (CarouselArrows.PILL_OVER_BAR + CarouselArrows.PILL_HEIGHT) * d,
                pill().getTop() + pill().getTranslationY(), 1f);
    }

    /**
     * #450: Peek shrinks each page about its middle, which leaves room under the pages. The pill sits in
     * that room, so the seek bar on a video, drawn shrunk with its page, no longer lifts it, and it stays
     * at one height on the carousel's photos and videos. It jumped up on every video page before.
     */
    @Test
    public void underPeekThePillSitsBelowThePagesAtOneHeightOnPhotosAndVideos() {
        pillUnderPeek(HEIGHT);
    }

    /**
     * #450: a square carousel's room under its pages is just the pill's height plus its gaps, and the rounding
     * in Peek's page width and the drawn bounds left it a fraction short at densities like tvdpi, 420 and 440
     * dpi, so the pill went back over the pages and jumped above the seek bar on videos.
     */
    @Test
    @Config(qualifiers = "tvdpi")
    public void aSquareCarouselUnderPeekKeepsThePillUnderThePages() {
        pager.getLayoutParams().height = WIDTH;
        for (int i = 0; i < pager.getChildCount(); i++) pager.getChildAt(i).getLayoutParams().height = WIDTH;
        column.getLayoutParams().height = HEADER + WIDTH;
        root.getLayoutParams().height = HEADER + WIDTH;
        root.requestLayout();
        shadowOf(Looper.getMainLooper()).idle();
        float d = density();
        float scale = Math.round(WIDTH - (CarouselPeek.INSET + CarouselPeek.GAP + CarouselPeek.PEEK) * d) / (float) WIDTH;
        assertTrue("the room is a fraction short of the pill's at this density",
                (1 - scale) * WIDTH / 2 < (CarouselArrows.PILL_HEIGHT + 2 * CarouselArrows.PILL_OVER_BAR) * d);
        pillUnderPeek(WIDTH);
    }

    /** Peek's pages over a carousel [tall] pixels high: the pill sits in the room under them on a video and a photo alike. */
    private void pillUnderPeek(int tall) {
        float d = density();
        float scale = Math.round(WIDTH - (CarouselPeek.INSET + CarouselPeek.GAP + CarouselPeek.PEEK) * d) / (float) WIDTH;
        for (int i = 0; i < pager.getChildCount(); i++) {
            View page = pager.getChildAt(i);
            page.setPivotX(CarouselPeek.INSET * d / (1 - scale));
            page.setPivotY(tall / 2f);
            page.setScaleX(scale);
            page.setScaleY(scale);
        }
        FrameLayout photo = (FrameLayout) ((ViewGroup) ((ViewGroup) pager.getChildAt(0)).getChildAt(0)).getChildAt(0);
        View cover = new View(activity);
        photo.addView(cover, new FrameLayout.LayoutParams(WIDTH, tall));
        Object player = new Object();
        FeedSeekBar.playerForTests(new FeedSeekBar.Player() {
            @Override public View view(Object of) { return of == player ? cover : null; }
            @Override public boolean seekTo(Object of, int positionMs) { return true; }
            @Override public boolean pause(Object of) { return true; }
            @Override public boolean play(Object of) { return true; }
        });
        Settings.FEED_SEEK_BAR.save(true);
        FeedSeekBar.progress(player, 1000, 5000);
        pillOn();
        settle();

        assertNotNull("a video page shows its seek bar", FeedSeekBar.shownBar());
        float bottom = HEADER + tall;
        float room = (1 - scale) * tall / 2;
        float onVideo = pill().getTop() + pill().getTranslationY();
        assertEquals("centered in the room under the pages", bottom - (room + CarouselArrows.PILL_HEIGHT * d) / 2, onVideo, 1f);
        assertTrue("under the bar as drawn", onVideo >= bottom - room - 0.5f);
        assertTrue("inside the carousel", onVideo + pill().getHeight() <= bottom + 0.5f);

        Settings.FEED_SEEK_BAR.save(false);
        FeedSeekBar.progress(player, 2000, 5000);
        settle();
        assertNull(FeedSeekBar.shownBar());
        assertEquals("a photo page's pill sits where a video page's does", onVideo,
                pill().getTop() + pill().getTranslationY(), 0f);
    }

    @Test
    public void thePillFollowsTheCarouselsPage() {
        pillOn();

        pager.at = 2;
        assertFalse(frame());
        assertEquals(2, pill().at);

        pager.at = 1;
        assertFalse(frame());
        assertEquals(1, pill().at);
        assertFalse(frame());
    }

    /** Sends the pill [action] at [x], [y] in its own coordinates. True when it takes the touch. */
    private boolean touch(int action, float x, float y) {
        return touch(pill(), action, x, y);
    }

    private static boolean touch(View view, int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
        try {
            return view.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    /**
     * What the post's column, standing in for the feed's list beside the pill and arrows in their host, is
     * given to scroll by: each touch as its action and its height in the column.
     */
    private List<String> feedTouches() {
        List<String> fed = new ArrayList<>();
        column.setOnTouchListener((view, event) -> {
            fed.add(MotionEvent.actionToString(event.getActionMasked()) + " " + Math.round(event.getY()));
            return true;
        });
        return fed;
    }

    /** The height in the post's column of [y] on [view]. */
    private int inColumn(View view, float y) {
        return Math.round(view.getY() + y - column.getY());
    }

    private float middle() {
        return pill().getWidth() / 2f;
    }

    private float pitch() {
        return (CarouselArrows.DOT + CarouselArrows.DOT_GAP) * density();
    }

    /** #651: holding the pill and sliding along it turns a page for each dot's width, through the pager's own count. */
    @Test
    public void slidingAlongThePillTurnsAPageForEachDot() {
        pillOn();
        settle();
        pager.loop = 300;
        float x = middle(), y = pill().getHeight() / 2f;

        assertTrue(touch(MotionEvent.ACTION_DOWN, x, y));
        assertTrue(touch(MotionEvent.ACTION_MOVE, x + 2 * pitch(), y));
        assertTrue(touch(MotionEvent.ACTION_MOVE, x + 2.2f * pitch(), y));
        assertTrue(touch(MotionEvent.ACTION_MOVE, x + pitch(), y));
        assertTrue("back to the page showing, which a pager still sliding away from counts as showing",
                touch(MotionEvent.ACTION_MOVE, x, y));
        assertTrue(touch(MotionEvent.ACTION_UP, x, y));

        assertEquals(Arrays.asList(302, 301, 300), turned);
        assertTrue(HookStatus.missing(FAMILY).toString(), HookStatus.missing(FAMILY).isEmpty());
    }

    @Test
    public void aSlidePastEitherEndStopsOnTheEndPage() {
        pillOn();
        settle();
        float x = middle(), y = pill().getHeight() / 2f;

        touch(MotionEvent.ACTION_DOWN, x, y);
        touch(MotionEvent.ACTION_MOVE, x + 10 * pitch(), y);
        touch(MotionEvent.ACTION_MOVE, x + 12 * pitch(), y);
        touch(MotionEvent.ACTION_MOVE, x - 5 * pitch(), y);
        touch(MotionEvent.ACTION_UP, x - 5 * pitch(), y);

        assertEquals(Arrays.asList(2, 0), turned);
    }

    /** A short sideways move counts once the pill's been held; before that it's taken for a wobble. */
    @Test
    public void holdingThePillStartsTheSlideBeforeTheFingerMoves() {
        pillOn();
        settle();
        float x = middle(), y = pill().getHeight() / 2f;
        int slop = ViewConfiguration.get(activity).getScaledTouchSlop();
        assertEquals("a slop's move is over half a dot", 1, Math.round(slop / pitch()));

        touch(MotionEvent.ACTION_DOWN, x, y);
        touch(MotionEvent.ACTION_MOVE, x + slop, y);
        assertTrue(turned.toString(), turned.isEmpty());

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 50));
        touch(MotionEvent.ACTION_MOVE, x + slop, y);
        touch(MotionEvent.ACTION_UP, x + slop, y);

        assertEquals(Arrays.asList(1), turned);
    }

    /**
     * The feed's list sits beside the pill in its host on a phone, not above it, so letting a touch go never
     * reached it and a scroll that started on the pill stuck. It gets the touch from where it went down.
     */
    @Test
    public void aTouchThatHeadsUpOrDownGoesToTheFeedFromWhereItWentDown() {
        pillOn();
        settle();
        List<String> fed = feedTouches();
        float x = middle(), y = pill().getHeight() / 2f;
        int slop = ViewConfiguration.get(activity).getScaledTouchSlop();

        assertTrue(touch(MotionEvent.ACTION_DOWN, x, y));
        assertTrue(touch(MotionEvent.ACTION_MOVE, x + slop / 2f, y - 3 * slop));
        assertTrue(touch(MotionEvent.ACTION_MOVE, x + 3 * pitch(), y - 6 * slop));
        assertTrue(touch(MotionEvent.ACTION_UP, x + 3 * pitch(), y - 6 * slop));

        assertEquals(Arrays.asList("ACTION_DOWN " + inColumn(pill(), y), "ACTION_MOVE " + inColumn(pill(), y - 3 * slop),
                "ACTION_MOVE " + inColumn(pill(), y - 6 * slop), "ACTION_UP " + inColumn(pill(), y - 6 * slop)), fed);
        assertTrue(turned.toString(), turned.isEmpty());
    }

    @Test
    public void aSlideAlongThePillIsNotGivenToTheFeed() {
        pillOn();
        settle();
        List<String> fed = feedTouches();
        float x = middle(), y = pill().getHeight() / 2f;
        int slop = ViewConfiguration.get(activity).getScaledTouchSlop();

        // Two dots' move: the slop is over one on some screens.
        touch(MotionEvent.ACTION_DOWN, x, y);
        touch(MotionEvent.ACTION_MOVE, x + 2 * pitch(), y);
        touch(MotionEvent.ACTION_MOVE, x + 2 * pitch(), y - 3 * slop);
        touch(MotionEvent.ACTION_UP, x + 2 * pitch(), y - 3 * slop);

        assertTrue(fed.toString(), fed.isEmpty());
        assertEquals(Arrays.asList(2), turned);
    }

    /** A scroll the pill gave the feed goes on when the carousel's row leaves, the pill hidden till the finger lifts. */
    @Test
    public void aScrollGivenToTheFeedGoesOnWhenTheCarouselsRowLeaves() {
        pillOn();
        settle();
        List<String> fed = feedTouches();
        CarouselArrows.Pill pill = pill();
        float x = middle(), y = pill.getHeight() / 2f;
        int slop = ViewConfiguration.get(activity).getScaledTouchSlop();
        touch(MotionEvent.ACTION_DOWN, x, y);
        touch(MotionEvent.ACTION_MOVE, x, y - 3 * slop);

        column.removeView(pager);
        frame();
        assertTrue("still in its host", pill.getParent() == root);
        assertFalse(shows(pill));
        assertTrue(touch(pill, MotionEvent.ACTION_MOVE, x, y - 9 * slop));
        assertTrue(touch(pill, MotionEvent.ACTION_UP, x, y - 9 * slop));
        frame();

        assertEquals(Arrays.asList("ACTION_DOWN", "ACTION_MOVE", "ACTION_MOVE", "ACTION_UP"), actions(fed));
        assertTrue("gone once the finger's up", pill.getParent() == null);
    }

    private static List<String> actions(List<String> fed) {
        List<String> actions = new ArrayList<>();
        for (String touch : fed) actions.add(touch.substring(0, touch.indexOf(' ')));
        return actions;
    }

    /** #417's arrows sit beside the feed's list too, so a scroll that starts on one goes to it, and a tap still turns. */
    @Test
    public void aScrollThatStartsOnAnArrowGoesToTheFeed() {
        on();
        settle();
        List<String> fed = feedTouches();
        View next = next();
        float x = next.getWidth() / 2f, y = next.getHeight() / 2f;
        int slop = ViewConfiguration.get(activity).getScaledTouchSlop();

        assertTrue(touch(next, MotionEvent.ACTION_DOWN, x, y));
        assertTrue(touch(next, MotionEvent.ACTION_MOVE, x, y + 3 * slop));
        assertFalse("no longer pressed", next.isPressed());
        assertTrue(touch(next, MotionEvent.ACTION_UP, x, y + 3 * slop));
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(Arrays.asList("ACTION_DOWN " + inColumn(next, y), "ACTION_MOVE " + inColumn(next, y + 3 * slop),
                "ACTION_UP " + inColumn(next, y + 3 * slop)), fed);
        assertTrue(turned.toString(), turned.isEmpty());

        fed.clear();
        touch(next, MotionEvent.ACTION_DOWN, x, y);
        touch(next, MotionEvent.ACTION_UP, x, y);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(fed.toString(), fed.isEmpty());
        assertEquals(Arrays.asList(1), turned);
    }

    @Test
    public void aTouchBesideTheDrawnPillIsLeftForTheCarousel() {
        pillOn();
        settle();
        float side = (pill().getWidth() - CarouselArrows.Pill.wide(3, density())) / 2f;
        assertTrue("the view is wider than three dots' pill", side > 2);

        assertFalse(touch(MotionEvent.ACTION_DOWN, side - 2, pill().getHeight() / 2f));

        pager.pages = pages(1);
        assertFalse(frame());
        assertFalse("a carousel of one page has none to slide to", touch(MotionEvent.ACTION_DOWN, middle(), 1));
    }

    @Test
    public void aSlideThatThrowsIsReportedAndThePillStays() {
        CarouselArrows.turnForTests((carousel, page) -> {
            throw new IllegalStateException("refused");
        });
        pillOn();
        settle();
        float x = middle(), y = pill().getHeight() / 2f;

        touch(MotionEvent.ACTION_DOWN, x, y);
        touch(MotionEvent.ACTION_MOVE, x + 2 * pitch(), y);
        touch(MotionEvent.ACTION_UP, x + 2 * pitch(), y);

        assertTrue(shows(pill()));
        String missing = HookStatus.missing(FAMILY).toString();
        assertTrue(missing, missing.contains("'carousel arrows scrub' hook (it threw java.lang.IllegalStateException)"));
    }

    /** #471: Pill look's choice reaches the pill on the next frame, and a frosted pill still shows the page. */
    @Test
    public void thePillTakesPillLook() {
        pillOn();
        settle();
        assertEquals("solid to start, as the pill always was", OverlayLook.SOLID, pill().look);

        Settings.CAROUSEL_PILL_LOOK.save(OverlayLook.SEE_THROUGH);
        assertFalse(frame());
        assertEquals(OverlayLook.SEE_THROUGH, pill().look);

        Settings.CAROUSEL_PILL_LOOK.save(OverlayLook.FROSTED);
        assertFalse("the glass holds no frame back", frame());
        assertEquals(OverlayLook.FROSTED, pill().look);
        pager.at = 1;
        assertFalse(frame());
        assertTrue(shows(pill()));
        assertEquals(1, pill().at);

        Settings.CAROUSEL_PILL_LOOK.save(OverlayLook.SOLID);
        assertFalse(frame());
        assertEquals(OverlayLook.SOLID, pill().look);
    }

    @Test
    public void eachPillLookHasItsShadeAndDots() {
        assertEquals(CarouselArrows.Pill.BACK, CarouselArrows.Pill.back(OverlayLook.SOLID, false));
        assertEquals(CarouselArrows.Pill.SEE_THROUGH_BACK, CarouselArrows.Pill.back(OverlayLook.SEE_THROUGH, false));
        assertEquals(CarouselArrows.Pill.FROST_TINT, CarouselArrows.Pill.back(OverlayLook.FROSTED, true));
        assertEquals("a frosted pill with no blur to draw is see-through",
                CarouselArrows.Pill.SEE_THROUGH_BACK, CarouselArrows.Pill.back(OverlayLook.FROSTED, false));
        assertEquals(CarouselArrows.Pill.DARK, CarouselArrows.Pill.otherDot(OverlayLook.SOLID));
        assertEquals(CarouselArrows.Pill.LIGHT_DOT, CarouselArrows.Pill.otherDot(OverlayLook.SEE_THROUGH));
        assertEquals(CarouselArrows.Pill.LIGHT_DOT, CarouselArrows.Pill.otherDot(OverlayLook.FROSTED));
        assertEquals("dots only has nothing behind its dots", 0, CarouselArrows.Pill.back(OverlayLook.DOTS_ONLY, false));
        assertEquals(CarouselArrows.Pill.LIGHT_DOT, CarouselArrows.Pill.otherDot(OverlayLook.DOTS_ONLY));
    }

    /**
     * #187: the dot for the page showing takes the color Accent color picked, Instagram's blue with none, and
     * Dots only draws the dots with no pill behind them, each over its shadow.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void thePageDotTakesTheAccentColorAndDotsOnlyDropsThePill() {
        CarouselArrows.Pill pill = new CarouselArrows.Pill(activity);
        float density = activity.getResources().getDisplayMetrics().density;
        int width = CarouselArrows.Pill.widest(density), height = Math.round(CarouselArrows.PILL_HEIGHT * density);
        pill.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        pill.layout(0, 0, width, height);
        pill.showing(1, 3);
        float left = (width - CarouselArrows.Pill.wide(3, density)) / 2f;
        float step = (CarouselArrows.DOT + CarouselArrows.DOT_GAP) * density;
        int middle = height / 2;
        int first = Math.round(left + (CarouselArrows.PILL_PAD + CarouselArrows.DOT / 2) * density);
        int showing = Math.round(first + step);
        // Just inside the pill's round end, past the reach of the first dot's shadow.
        int pillOnly = Math.round(left + density);
        try {
            assertEquals("Instagram's blue with no color picked", CarouselArrows.Pill.BLUE, drawn(pill, showing, middle));
            assertEquals(CarouselArrows.Pill.DARK, drawn(pill, first, middle));
            assertTrue("the light pill is behind its dots", Color.alpha(drawn(pill, pillOnly, middle)) > 0x80);

            Settings.ACCENT_COLOR.save(true);
            Settings.ACCENT_HUE.save(AccentHue.GREEN);
            assertEquals(0xff000000 | AccentHue.GREEN.fill, drawn(pill, showing, middle));
            assertEquals("only the page showing takes it", CarouselArrows.Pill.DARK, drawn(pill, first, middle));

            pill.look(OverlayLook.DOTS_ONLY);
            int bare = drawn(pill, pillOnly, middle);
            assertEquals("no pill behind the dots: " + Integer.toHexString(bare), 0, Color.alpha(bare));
            assertEquals(0xff000000 | AccentHue.GREEN.fill, drawn(pill, showing, middle));
            int other = drawn(pill, first, middle);
            assertTrue("a white dot: " + Integer.toHexString(other),
                    Color.red(other) > 0xc0 && Color.green(other) > 0xc0 && Color.blue(other) > 0xc0);
            int shadow = drawn(pill, Math.round(first - (CarouselArrows.DOT / 2 + 1) * density), middle);
            assertTrue("each dot sits on a shadow: " + Integer.toHexString(shadow),
                    Color.alpha(shadow) > 0 && Color.red(shadow) < 0x80);

            Settings.ACCENT_COLOR.save(false);
            assertEquals(CarouselArrows.Pill.BLUE, drawn(pill, showing, middle));
        } finally {
            Settings.ACCENT_COLOR.resetToDefault();
            Settings.ACCENT_HUE.resetToDefault();
        }
    }

    /** The colour [pill] draws at [x], [y]. */
    private static int drawn(View pill, int x, int y) {
        Bitmap bitmap = Bitmap.createBitmap(pill.getWidth(), pill.getHeight(), Bitmap.Config.ARGB_8888);
        pill.draw(new Canvas(bitmap));
        return bitmap.getPixel(x, y);
    }

    @Test
    public void aCarouselOfOnePageShowsNoPillAndKeepsItsDots() {
        pager.pages = pages(1);

        Settings.CAROUSEL_DOTS_PILL.save(true);
        CarouselArrows.watch(activity);
        frame();

        assertNotNull(pill());
        assertFalse(shows(pill()));
        assertEquals(1f, instagramDots.getAlpha(), 0f);
    }

    /** Instagram setting its dots back while the pill shows only lasts until the next frame. */
    @Test
    public void dotsInstagramShowsAgainFadeOnTheNextFrame() {
        pillOn();

        instagramDots.setAlpha(1f);

        assertFalse(frame());
        assertEquals(0f, instagramDots.getAlpha(), 0f);
    }

    /** Dots further under the carousel than a post's own button row belong to another post. */
    @Test
    public void dotsFarUnderTheCarouselAreLeftAlone() {
        footer.getLayoutParams().height = 600;
        ((FrameLayout.LayoutParams) instagramDots.getLayoutParams()).gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        footer.requestLayout();
        shadowOf(Looper.getMainLooper()).idle();

        pillOn();

        assertTrue(shows(pill()));
        assertEquals(1f, instagramDots.getAlpha(), 0f);
    }

    /** #527: the pill's frame closes the band Instagram keeps over a carousel's buttons for its dots, and off opens it. */
    @Test
    public void thePillClosesTheGapOverTheButtonsAndOffOpensIt() {
        LinearLayout feed = (LinearLayout) footer.getParent();
        feed.removeView(footer);
        DotsGapTest.RecyclerView list = new DotsGapTest.RecyclerView(activity);
        list.addView(footer, new FrameLayout.LayoutParams(WIDTH, FOOTER));
        feed.addView(list, new LinearLayout.LayoutParams(WIDTH, FOOTER));
        ((FrameLayout.LayoutParams) instagramDots.getLayoutParams()).gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        View like = new View(activity);
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(40, FOOTER - 8);
        under.topMargin = 8;
        footer.addView(like, under);
        shadowOf(Looper.getMainLooper()).idle();

        pillOn();
        settle();

        assertEquals(0f, instagramDots.getAlpha(), 0f);
        assertEquals("pulled up by the band over the like button", -8, footer.getTop());

        Settings.CAROUSEL_DOTS_PILL.save(false);
        frame();
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(0, footer.getTop());
        assertEquals(1f, instagramDots.getAlpha(), 0f);
    }

    @Test
    public void offTakesThePillAwayAndBringsInstagramsDotsBack() {
        pillOn();
        assertEquals(0f, instagramDots.getAlpha(), 0f);

        Settings.CAROUSEL_DOTS_PILL.save(false);
        frame();

        assertFalse(CarouselArrows.listeningForTests(activity));
        assertEquals(0, CarouselArrows.withArrowsForTests());
        assertEquals(1, root.getChildCount());
        assertEquals(1f, instagramDots.getAlpha(), 0f);
    }

    @Test
    public void aCarouselThatLeavesTheWindowGivesItsDotsBack() {
        pillOn();

        root.removeView(column);
        frame();

        assertEquals(0, CarouselArrows.withArrowsForTests());
        assertEquals(0, root.getChildCount());
        assertEquals(1f, instagramDots.getAlpha(), 0f);
    }

    @Test
    public void bothSwitchesGiveACarouselItsArrowsAndAPill() {
        Settings.CAROUSEL_ARROWS.save(true);
        pillOn();

        assertEquals(4, root.getChildCount());
        assertTrue(shows(next()) && shows(pill()));
        assertFalse(shows(back()));
    }

    /** Turning the pill on under carousels already holding arrows swaps in a pill and arrows, with no resume. */
    @Test
    public void thePillFlippedOnUnderArrowsJoinsThemWithoutAResume() {
        on();
        settle();

        Settings.CAROUSEL_DOTS_PILL.save(true);
        CarouselArrows.switchChanged(activity);
        for (int i = 0; i < 3; i++) settle();

        assertNotNull(pill());
        assertTrue(shows(pill()) && shows(next()));
        assertEquals(4, root.getChildCount());
        assertEquals(0f, instagramDots.getAlpha(), 0f);

        Settings.CAROUSEL_ARROWS.save(false);
        for (int i = 0; i < 3; i++) settle();

        assertNull(back());
        assertTrue(shows(pill()));
        assertEquals(2, root.getChildCount());
    }

    /** Past seven pages the dots slide with the page, kept in the middle until an end is reached. */
    @Test
    public void aLongCarouselsDotsSlideWithItsPage() {
        assertEquals(0, CarouselArrows.Pill.first(1, 3));
        assertEquals(0, CarouselArrows.Pill.first(6, 7));
        assertEquals(0, CarouselArrows.Pill.first(2, 10));
        assertEquals(2, CarouselArrows.Pill.first(5, 10));
        assertEquals(3, CarouselArrows.Pill.first(9, 10));
        assertEquals(13, CarouselArrows.Pill.first(19, 20));
    }

    /** Instagram's page dots as 453 draws them: a CirclePageIndicator with no id. */
    public static class CirclePageIndicator extends View {
        public CirclePageIndicator(Context context) {
            super(context);
        }
    }

    /** #419 on a phone: 453's feed row holds the dots with no id, so they fade by their class, and come back. */
    @Test
    public void dotsWithNoIdFadeByTheirClass() {
        footer.removeView(instagramDots);
        View dots = new CirclePageIndicator(activity);
        footer.addView(dots, new FrameLayout.LayoutParams(60, 12, Gravity.CENTER));
        shadowOf(Looper.getMainLooper()).idle();

        pillOn();
        settle();

        assertTrue(shows(pill()));
        assertEquals(0f, dots.getAlpha(), 0f);

        Settings.CAROUSEL_DOTS_PILL.save(false);
        frame();

        assertEquals(1f, dots.getAlpha(), 0f);
    }

    /** With the switch off, dots of that class are never touched. */
    @Test
    public void dotsWithNoIdStayWithThePillOff() {
        footer.removeView(instagramDots);
        View dots = new CirclePageIndicator(activity);
        footer.addView(dots, new FrameLayout.LayoutParams(60, 12, Gravity.CENTER));
        shadowOf(Looper.getMainLooper()).idle();

        on();
        settle();

        assertTrue(shows(next()));
        assertEquals(1f, dots.getAlpha(), 0f);
    }

    /** A build without Instagram's dots id still shows the pill, and says the dots couldn't be found. */
    @Test
    public void withoutTheDotsIdThePillShowsAndSaysSo() {
        CarouselArrows.resetForTests();
        CarouselArrows.idForTests(activity, frameId);

        pillOn();

        assertTrue(shows(pill()));
        assertEquals(1f, instagramDots.getAlpha(), 0f);
        String missing = HookStatus.missing(FAMILY).toString();
        assertTrue(missing, missing.contains(CarouselArrows.DOTS));
    }

    /** Instagram's page number over the carousel, with an id the test app can resolve. */
    private View number() {
        int id = View.generateViewId();
        CarouselNumber.idForTests(activity, CarouselNumber.NAMES[0], id);
        View number = new View(activity);
        number.setId(id);
        root.addView(number, new FrameLayout.LayoutParams(60, 30, Gravity.TOP | Gravity.END));
        shadowOf(Looper.getMainLooper()).idle();
        return number;
    }

    private void laidOut() {
        activity.getWindow().getDecorView().getViewTreeObserver().dispatchOnGlobalLayout();
        frame();
    }

    private void numberOff() {
        Settings.CAROUSEL_HIDE_NUMBER.save(true);
        CarouselArrows.watch(activity);
        laidOut();
    }

    @Test
    public void theNumberGoesWithOnlyItsSwitchOnAndTheCarouselGetsNothingElse() {
        View number = number();

        numberOff();

        assertEquals(View.GONE, number.getVisibility());
        assertEquals(0, CarouselArrows.withArrowsForTests());
    }

    @Test
    public void theNumberInstagramShowsAgainGoesOnTheNextLayout() {
        View number = number();
        numberOff();

        number.setVisibility(View.VISIBLE);
        laidOut();

        assertEquals(View.GONE, number.getVisibility());
    }

    @Test
    public void theNumberStaysWhileItsSwitchIsOff() {
        View number = number();

        on();
        laidOut();

        assertEquals(View.VISIBLE, number.getVisibility());
    }

    @Test
    public void turningTheSwitchOffBringsTheNumberBackAsItStood() {
        View number = number();
        number.setVisibility(View.INVISIBLE);
        numberOff();
        assertEquals(View.GONE, number.getVisibility());

        Settings.CAROUSEL_HIDE_NUMBER.save(false);
        frame();

        assertEquals(View.INVISIBLE, number.getVisibility());
        assertFalse(CarouselArrows.listeningForTests(activity));
    }

    @Test
    public void turningItOffUnderTheArrowsBringsTheNumberBack() {
        View number = number();
        Settings.CAROUSEL_HIDE_NUMBER.save(true);
        on();
        laidOut();
        assertEquals(View.GONE, number.getVisibility());

        Settings.CAROUSEL_HIDE_NUMBER.save(false);
        laidOut();

        assertEquals(View.VISIBLE, number.getVisibility());
        assertTrue(shows(next()));
    }

    /** The feed's number: its text alone in a host with no id, which draws the dark pill behind it. */
    private FrameLayout numberInPill(int width) {
        int id = View.generateViewId();
        CarouselNumber.idForTests(activity, CarouselNumber.NAMES[1], id);
        FrameLayout pill = new FrameLayout(activity);
        View number = new View(activity);
        number.setId(id);
        pill.addView(number, new FrameLayout.LayoutParams(36, 30, Gravity.CENTER));
        root.addView(pill, new FrameLayout.LayoutParams(width, 56, Gravity.TOP | Gravity.END));
        settle();
        return pill;
    }

    @Test
    public void theEmptyPillGoesWithItsNumberAndComesBackWithIt() {
        FrameLayout pill = numberInPill(80);

        numberOff();

        assertEquals(View.GONE, pill.getChildAt(0).getVisibility());
        assertEquals(View.INVISIBLE, pill.getVisibility());

        Settings.CAROUSEL_HIDE_NUMBER.save(false);
        frame();

        assertEquals(View.VISIBLE, pill.getVisibility());
    }

    @Test
    public void aHostThatLosesItsNumberIsReadyForTheRowThatGetsItNext() {
        FrameLayout pill = numberInPill(80);
        numberOff();
        assertEquals(View.INVISIBLE, pill.getVisibility());

        pill.removeViewAt(0);

        assertEquals(View.VISIBLE, pill.getVisibility());
    }

    @Test
    public void aParentHoldingMoreThanTheNumberStays() {
        FrameLayout pill = numberInPill(80);
        pill.addView(new View(activity));

        numberOff();

        assertEquals(View.GONE, pill.getChildAt(0).getVisibility());
        assertEquals(View.VISIBLE, pill.getVisibility());
    }

    @Test
    public void aWideWrapperAroundOnlyTheNumberStays() {
        FrameLayout wrapper = numberInPill(WIDTH);

        numberOff();

        assertEquals(View.GONE, wrapper.getChildAt(0).getVisibility());
        assertEquals(View.VISIBLE, wrapper.getVisibility());
    }

    @Test
    public void aBuildWithoutAnyNumberIdSaysSoAndArrowsStillShow() {
        Settings.CAROUSEL_HIDE_NUMBER.save(true);
        on();
        laidOut();

        assertTrue(HookStatus.missing(FAMILY).toString(), HookStatus.missing(FAMILY).toString().contains(CarouselNumber.NAMES[0]));
        assertTrue(shows(next()));
    }

    @Test
    public void aBuildWithoutTheFrameIdShowsNothingAndSaysSo() {
        CarouselArrows.resetForTests();
        Settings.CAROUSEL_ARROWS.save(true);

        CarouselArrows.watch(activity);
        frame();

        assertEquals(0, CarouselArrows.withArrowsForTests());
        assertFalse(HookStatus.missing(FAMILY).toString(), HookStatus.missing(FAMILY).isEmpty());
    }
}
