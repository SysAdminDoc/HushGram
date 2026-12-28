/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Outline;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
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

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * What Rounded post corners does with a feed post's media frame: on, the frame gets a rounded outline
 * of the chosen size and clips to it, once; off, paused or before the settings are ready it stays as
 * Instagram made it, and a frame rounded before goes back to Instagram's own outline provider and
 * clipping the next time a holder is made.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class RoundedCornersTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private ActivityController<Activity> controller;
    private Frame frame;
    private final Object holder = new Object();
    private final Object otherHolder = new Object();

    /** Instagram's own outline provider, which a stock frame keeps. */
    private static final ViewOutlineProvider STOCK = new ViewOutlineProvider() {
        @Override public void getOutline(View view, Outline outline) {
            outline.setRect(0, 0, view.getWidth(), view.getHeight());
        }
    };

    /** A frame that counts how often it is given an outline provider. */
    private static final class Frame extends FrameLayout {
        int providerCalls;

        Frame(Activity activity) {
            super(activity);
        }

        @Override public void setOutlineProvider(ViewOutlineProvider provider) {
            providerCalls++;
            super.setOutlineProvider(provider);
        }
    }

    @Before public void prepare() {
        controller = Robolectric.buildActivity(Activity.class).setup();
        frame = new Frame(controller.get());
        frame.setOutlineProvider(STOCK);
        frame.providerCalls = 0;
        frame.setClipToOutline(false);
        controller.get().setContentView(frame);
        frame.layout(0, 0, 400, 300);
        RoundedCorners.forgetForTests();
        RoundedCorners.frames = holderKept -> holderKept == holder ? frame : null;
        reset();
    }

    @After public void close() {
        if (controller != null) controller.close();
        RoundedCorners.forgetForTests();
        reset();
    }

    private static void reset() {
        Settings.ROUNDED_POST_CORNERS.resetToDefault();
        Settings.ROUNDED_CORNER_SIZE.resetToDefault();
        Settings.INSET_ROUNDED_MEDIA.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    private float density() {
        return frame.getResources().getDisplayMetrics().density;
    }

    private float radiusOf(View view) {
        Outline outline = new Outline();
        view.getOutlineProvider().getOutline(view, outline);
        assertFalse("an outline", outline.isEmpty());
        return outline.getRadius();
    }

    private void assertStock() {
        assertSame("Instagram's outline provider", STOCK, frame.getOutlineProvider());
        assertFalse("not clipping", frame.getClipToOutline());
        assertEquals("nothing set on it", 0, frame.providerCalls);
        assertEquals(0, RoundedCorners.roundedForTests());
    }

    /** One tap at ([x], [y]) in [parent]'s own coordinates, down then up; whether a view took the down. */
    private static boolean tap(ViewGroup parent, float x, float y) {
        MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(0, 10, MotionEvent.ACTION_UP, x, y, 0);
        try {
            boolean taken = parent.dispatchTouchEvent(down);
            parent.dispatchTouchEvent(up);
            return taken;
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    /**
     * Inset rounded media (#1003): the post is drawn smaller about its middle, the same amount across and down,
     * so a gap as wide as the corner shows at its left and right and it stays centered. A tap on the picture
     * still reaches the frame through the scale and one in the gap doesn't, and turning it off puts the scale back
     * with the corners kept.
     */
    @Test
    public void insetCentersThePostWithAGapAtEachSideAndTapsStillLand() {
        Settings.ROUNDED_POST_CORNERS.save(true);
        Settings.INSET_ROUNDED_MEDIA.save(true);
        RoundedCorners.made(holder);

        float margin = CornerSize.SMALL.dp * density();
        float scale = (400 - 2 * margin) / 400;
        assertEquals(scale, frame.getScaleX(), 0.0001f);
        assertEquals("as much down as across, so nothing more is cropped", scale, frame.getScaleY(), 0.0001f);
        float[] corners = {0, 0, 400, 300};
        frame.getMatrix().mapPoints(corners);
        assertEquals("a gap as wide as the corner at the left", margin, corners[0], 0.5f);
        assertEquals("and at the right", 400 - margin, corners[2], 0.5f);
        assertEquals("centered top to bottom", 300 - corners[3], corners[1], 0.5f);
        assertTrue("still rounded", frame.getClipToOutline());
        assertEquals(1, RoundedCorners.insetForTests());

        int[] touches = {0};
        frame.setOnTouchListener((view, event) -> {
            touches[0]++;
            return true;
        });
        ViewGroup parent = (ViewGroup) frame.getParent();
        assertTrue("a tap on the picture reaches it", tap(parent, 200, 150));
        assertEquals(2, touches[0]);
        tap(parent, margin / 2, 150);
        assertEquals("a tap in the gap doesn't", 2, touches[0]);

        Settings.INSET_ROUNDED_MEDIA.save(false);
        RoundedCorners.laidOut(frame);
        assertEquals(1f, frame.getScaleX(), 0f);
        assertEquals(1f, frame.getScaleY(), 0f);
        assertEquals(0, RoundedCorners.insetForTests());
        assertTrue("the corners stay", frame.getClipToOutline());
    }

    @Test
    public void itStartsOffAndLeavesTheFrameAsInstagramMadeIt() {
        RoundedCorners.made(holder);
        assertStock();
        assertTrue("nothing was counted", HookStatus.report().isEmpty());
    }

    @Test
    public void onTheFrameGetsARoundedOutlineAndClipsToIt() {
        Settings.ROUNDED_POST_CORNERS.save(true);
        RoundedCorners.made(holder);
        assertTrue(frame.getClipToOutline());
        assertNotSame(STOCK, frame.getOutlineProvider());
        assertEquals(CornerSize.SMALL.dp * density(), radiusOf(frame), 0.01f);
        assertEquals(1, RoundedCorners.roundedForTests());
    }

    @Test
    public void theRadiusFollowsTheChoice() {
        Settings.ROUNDED_POST_CORNERS.save(true);
        Settings.ROUNDED_CORNER_SIZE.save(CornerSize.LARGE);
        RoundedCorners.made(holder);
        assertEquals(CornerSize.LARGE.dp * density(), radiusOf(frame), 0.01f);

        Settings.ROUNDED_CORNER_SIZE.save(CornerSize.SMALL);
        RoundedCorners.made(holder);
        assertEquals("a new choice reaches a frame made again", CornerSize.SMALL.dp * density(), radiusOf(frame), 0.01f);
        assertEquals(1, RoundedCorners.roundedForTests());
    }

    @Test
    public void aFrameAlreadyRoundedToTheChoiceIsNotTouchedTwice() {
        Settings.ROUNDED_POST_CORNERS.save(true);
        RoundedCorners.made(holder);
        ViewOutlineProvider ours = frame.getOutlineProvider();
        assertEquals(1, frame.providerCalls);
        RoundedCorners.made(holder);
        RoundedCorners.made(holder);
        assertEquals(1, frame.providerCalls);
        assertSame(ours, frame.getOutlineProvider());
    }

    @Test
    public void turnedOffTheNextHolderPutsInstagramsOutlineAndClippingBack() {
        frame.setClipToOutline(true);
        frame.providerCalls = 0;
        Settings.ROUNDED_POST_CORNERS.save(true);
        RoundedCorners.made(holder);
        assertNotSame(STOCK, frame.getOutlineProvider());

        Settings.ROUNDED_POST_CORNERS.save(false);
        RoundedCorners.made(otherHolder);
        assertSame(STOCK, frame.getOutlineProvider());
        assertTrue("Instagram's own clipping is back, not simply off", frame.getClipToOutline());
        assertEquals(0, RoundedCorners.roundedForTests());

        RoundedCorners.made(otherHolder);
        assertEquals("nothing left to put back", 2, frame.providerCalls);
    }

    @Test
    public void aFrameInstagramDidNotClipGoesBackUnclipped() {
        Settings.ROUNDED_POST_CORNERS.save(true);
        RoundedCorners.made(holder);
        assertTrue(frame.getClipToOutline());
        Settings.ROUNDED_POST_CORNERS.save(false);
        RoundedCorners.made(otherHolder);
        assertSame(STOCK, frame.getOutlineProvider());
        assertFalse(frame.getClipToOutline());
    }

    @Test
    public void pausedLeavesAFrameStockAndBringsARoundedOneBack() {
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        Settings.ROUNDED_POST_CORNERS.save(true);
        RoundedCorners.made(holder);
        assertStock();
        assertTrue("the choice is kept while paused", Settings.ROUNDED_POST_CORNERS.savedValue());
        assertTrue("nothing was counted", HookStatus.report().isEmpty());
        PauseForTests.resume();

        RoundedCorners.made(holder);
        assertTrue(frame.getClipToOutline());
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        RoundedCorners.made(otherHolder);
        assertSame(STOCK, frame.getOutlineProvider());
        assertFalse(frame.getClipToOutline());
    }

    @Test
    public void beforeTheSettingsAreReadyTheFrameStaysStock() {
        Settings.ROUNDED_POST_CORNERS.save(true);
        SettingsContextRule.withoutContext(() -> RoundedCorners.made(holder));
        assertStock();
        assertTrue("nothing was counted", HookStatus.report().isEmpty());
    }

    @Test
    public void aHolderWithoutAFrameOrAReadThatThrowsLeavesThingsAlone() {
        Settings.ROUNDED_POST_CORNERS.save(true);
        RoundedCorners.made(otherHolder);
        assertStock();
        RoundedCorners.frames = ignored -> new Object();
        RoundedCorners.made(holder);
        assertStock();
        RoundedCorners.frames = ignored -> {
            throw new IllegalStateException("no frame");
        };
        RoundedCorners.made(holder);
        assertStock();
        assertFalse("the failure was reported", HookStatus.report().isEmpty());
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(FamilyNames.ROUNDED_POST_CORNERS));
    }

    /**
     * A reel in the feed as Instagram 454 lays it out: a host the reel's size holding the video's
     * container (and the frame inside that) with the shadow and the name row over its top (#571).
     */
    @Test
    public void theViewOverAReelInTheFeedIsRoundedWithItsFrame() {
        Activity activity = controller.get();
        FrameLayout post = new FrameLayout(activity);
        FrameLayout host = new FrameLayout(activity);
        FrameLayout video = new FrameLayout(activity);
        View shadow = new View(activity);
        View names = new View(activity);
        ((FrameLayout) frame.getParent()).removeView(frame);
        video.addView(frame);
        host.addView(video);
        host.addView(shadow);
        host.addView(names);
        post.addView(host);
        activity.setContentView(post);
        post.layout(0, 0, 400, 500);
        host.layout(0, 100, 400, 400);
        video.layout(0, 0, 400, 300);
        shadow.layout(0, 0, 400, 80);
        names.layout(0, 0, 400, 40);

        Settings.ROUNDED_POST_CORNERS.save(true);
        RoundedCorners.made(holder);
        frame.layout(0, 0, 400, 300);
        assertSame("the host holding the shadow, not the post around it", host, RoundedCorners.cover(frame));
        assertTrue(host.getClipToOutline());
        assertEquals(CornerSize.SMALL.dp * density(), radiusOf(host), 0.01f);
        assertFalse("the video's own container holds the frame alone", video.getClipToOutline());
        assertEquals(2, RoundedCorners.roundedForTests());

        Settings.ROUNDED_POST_CORNERS.save(false);
        RoundedCorners.made(otherHolder);
        assertFalse("off, the host goes back", host.getClipToOutline());
        assertEquals(0, RoundedCorners.roundedForTests());
    }

    @Test
    public void aFrameWithoutAViewItsSizeAroundItRoundsAlone() {
        Settings.ROUNDED_POST_CORNERS.save(true);
        RoundedCorners.made(holder);
        frame.layout(0, 0, 400, 300);
        assertNull(RoundedCorners.cover(frame));
        assertEquals(1, RoundedCorners.roundedForTests());
    }

    @Test
    public void theOutlineFollowsTheFramesSize() {
        Settings.ROUNDED_POST_CORNERS.save(true);
        RoundedCorners.made(holder);
        frame.layout(0, 0, 0, 0);
        Outline empty = new Outline();
        frame.getOutlineProvider().getOutline(frame, empty);
        assertTrue("no size, no outline", empty.isEmpty());
        frame.layout(0, 0, 200, 150);
        Outline outline = new Outline();
        frame.getOutlineProvider().getOutline(frame, outline);
        assertFalse(outline.isEmpty());
        assertEquals(CornerSize.SMALL.dp * density(), outline.getRadius(), 0.01f);
    }
}
