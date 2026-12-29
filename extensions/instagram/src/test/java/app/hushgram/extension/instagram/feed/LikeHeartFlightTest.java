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

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PointF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.FrameLayout;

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
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Fly the heart to Like (#1280): once the double tap heart has popped it flies, in the overlay of the post,
 * from where it showed to the post's Like button, and the heart's own draws are clipped away meanwhile.
 * With the switch off or no Like button showing, the heart is drawn as it was.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LikeHeartFlightTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private final AtomicLong now = new AtomicLong(10_000L);
    private final Drawable heart = new ColorDrawable(0xffff0000);
    private FrameLayout post;
    private View media;
    private View like;

    /** What the heart's draw does to the canvas it's handed. */
    private static final class Recording extends Canvas {
        final List<String> calls = new ArrayList<>();

        @Override
        public int save() {
            calls.add("save");
            return 1;
        }

        @Override
        public void restore() {
            calls.add("restore");
        }

        @Override
        public boolean clipRect(int left, int top, int right, int bottom) {
            calls.add("clip " + left + " " + top + " " + right + " " + bottom);
            return false;
        }
    }

    @Before
    public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.FLY_LIKE_HEART.save(true);
        HookStatus.clear();
        LikeHeartFlight.resetForTests();
        LikeHeartFlight.clockForTests(now::get);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        post = new FrameLayout(activity);
        media = new View(activity);
        like = new View(activity);
        like.setId(View.generateViewId());
        post.addView(media, new FrameLayout.LayoutParams(200, 200));
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(40, 40);
        under.leftMargin = 10;
        under.topMargin = 210;
        post.addView(like, under);
        activity.setContentView(post);
        ShadowLooper.idleMainLooper();
        LikeHeartFlight.likeButtonsForTests(activity, like.getId(), 0);
        heart.setBounds(50, 50, 150, 150);
        heart.setCallback(media);
    }

    @After
    public void restore() {
        LikeHeartFlight.resetForTests();
        Settings.FLY_LIKE_HEART.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** One draw of the heart after [millis] more, through the hooks: what it did to the canvas. */
    private List<String> drawAfter(long millis) {
        now.addAndGet(millis);
        Recording canvas = new Recording();
        LikeHeartFlight.begin(heart, canvas);
        LikeHeartFlight.end();
        return canvas.calls;
    }

    @Test
    public void theSwitchStartsOffAndNeedsNoRestart() {
        assertEquals(Boolean.FALSE, Settings.FLY_LIKE_HEART.defaultValue);
        assertFalse(Settings.FLY_LIKE_HEART.rebootApp);
    }

    @Test
    public void afterThePopTheHeartFliesIntoTheLikeButton() {
        LikeHeartFlight.played(heart);
        assertEquals("the pop is Instagram's", Collections.emptyList(), drawAfter(100));
        assertEquals("the frame that sends it off still draws it", Collections.emptyList(), drawAfter(LikeHeartFlight.POP_MS));
        ShadowLooper.idleMainLooper();

        LikeHeartFlight.Flight flight = LikeHeartFlight.flightForTests();
        assertNotNull("the heart is on its way", flight);
        assertTrue(flight.attachedForTests());
        assertSame("in the post's overlay", post, flight.containerForTests());
        assertEquals("its own draw is clipped away", Arrays.asList("save", "clip 0 0 0 0", "restore"), drawAfter(16));

        long started = now.get() - 16;
        PointF from = flight.where(started);
        assertEquals("it leaves from where it popped", 100f, from.x, 0.5f);
        assertEquals(100f, from.y, 0.5f);
        PointF halfway = flight.where(started + LikeHeartFlight.FLY_MS / 2);
        assertTrue("on the way down", halfway.y > 100f && halfway.y < 230f);
        PointF landed = flight.where(started + LikeHeartFlight.FLY_MS);
        assertEquals("into the Like button's middle", 30f, landed.x, 0.5f);
        assertEquals(230f, landed.y, 0.5f);

        now.set(started + LikeHeartFlight.FLY_MS);
        flight.draw(new Recording());
        ShadowLooper.idleMainLooper();
        assertFalse("landed and taken off the overlay", flight.attachedForTests());
        assertNull(LikeHeartFlight.flightForTests());
        assertEquals("the rest of its animation stays hidden", Arrays.asList("save", "clip 0 0 0 0", "restore"), drawAfter(16));
        assertEquals("then it's Instagram's again", Collections.emptyList(), drawAfter(LikeHeartFlight.HIDE_MS));
    }

    /** A view that only scales and fades its heart, as the reels' view does: it counts what asks it to draw again. */
    private static final class Redrawn extends View {
        int invalidated;

        Redrawn(Context context) {
            super(context);
        }

        @Override
        public void invalidate() {
            invalidated++;
            super.invalidate();
        }
    }

    /**
     * #1280: with no animation picked the heart is Instagram's plain one, which the patch hands to
     * {@link LikeHeartGrowth#plainPlayed}. It flies too, its view is asked to draw it once it has popped, since a view
     * that only scales it wouldn't, and again when the flight starts, so the clipped draw takes its place.
     */
    @Test
    public void thePlainHeartFliesAndItsViewIsAskedToDrawIt() {
        Redrawn shown = new Redrawn(post.getContext());
        post.addView(shown, 0, new FrameLayout.LayoutParams(200, 200));
        ShadowLooper.idleMainLooper();
        heart.setCallback(shown);

        LikeHeartGrowth.plainPlayed(heart);
        assertEquals("the pop is Instagram's", Collections.emptyList(), drawAfter(100));
        int beforePop = shown.invalidated;
        ShadowLooper.idleMainLooper(LikeHeartFlight.POP_MS, TimeUnit.MILLISECONDS);
        assertTrue("asked to draw once the heart has popped", shown.invalidated > beforePop);

        assertEquals("the frame that sends it off still draws it", Collections.emptyList(), drawAfter(LikeHeartFlight.POP_MS));
        int beforeFlight = shown.invalidated;
        ShadowLooper.idleMainLooper();
        LikeHeartFlight.Flight flight = LikeHeartFlight.flightForTests();
        assertNotNull("the plain heart is on its way", flight);
        assertTrue(flight.attachedForTests());
        assertTrue("asked to draw it clipped away", shown.invalidated > beforeFlight);
        assertEquals(Arrays.asList("save", "clip 0 0 0 0", "restore"), drawAfter(16));
    }

    @Test
    public void offOrWithoutALikeButtonTheHeartIsLeftAlone() {
        Settings.FLY_LIKE_HEART.save(false);
        LikeHeartFlight.played(heart);
        assertEquals(Collections.emptyList(), drawAfter(LikeHeartFlight.POP_MS + 16));
        ShadowLooper.idleMainLooper();
        assertNull(LikeHeartFlight.flightForTests());
        assertEquals(Collections.emptyList(), drawAfter(16));

        Settings.FLY_LIKE_HEART.save(true);
        like.setVisibility(View.GONE);
        LikeHeartFlight.played(heart);
        assertEquals(Collections.emptyList(), drawAfter(LikeHeartFlight.POP_MS + 16));
        ShadowLooper.idleMainLooper();
        assertNull("no Like button, no flight", LikeHeartFlight.flightForTests());
        assertEquals(Collections.emptyList(), drawAfter(16));

        like.setVisibility(View.VISIBLE);
        like.layout(10, 0, 50, 40);
        LikeHeartFlight.played(heart);
        assertEquals(Collections.emptyList(), drawAfter(LikeHeartFlight.POP_MS + 16));
        ShadowLooper.idleMainLooper();
        assertNull("a feed Like button above the heart is the post before's", LikeHeartFlight.flightForTests());
    }

    /** Stands in for the view Compose draws in: only its name tells it apart. */
    private static final class AndroidComposeView extends View {
        AndroidComposeView(Context context) {
            super(context);
        }
    }

    /** Sends the heart off and answers the flight once it's on the overlay of [post]. */
    private LikeHeartFlight.Flight flown() {
        LikeHeartFlight.played(heart);
        drawAfter(100);
        drawAfter(LikeHeartFlight.POP_MS);
        ShadowLooper.idleMainLooper();
        LikeHeartFlight.Flight flight = LikeHeartFlight.flightForTests();
        assertNotNull("the heart is on its way", flight);
        assertSame(post, flight.containerForTests());
        return flight;
    }

    @Test
    public void inTheNewerFeedLookTheHeartFliesToLikeAtTheStartOfTheRow() {
        // The account on the device (#1280): no row_feed_button_like, the row of buttons is one Compose view.
        post.removeView(like);
        Context context = post.getContext();
        float density = context.getResources().getDisplayMetrics().density;
        View before = new AndroidComposeView(context);
        post.addView(before, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, Math.round(46 * density)));
        // 66dp: a carousel's dots above the buttons, as in the device's dump.
        int tall = Math.round(66 * density);
        View row = new AndroidComposeView(context);
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, tall);
        under.topMargin = 200;
        post.addView(row, under);
        ShadowLooper.idleMainLooper();
        LikeHeartFlight.likeButtonsForTests(context, 0, 0);

        LikeHeartFlight.Flight flight = flown();
        PointF landed = flight.where(now.get() + LikeHeartFlight.FLY_MS);
        assertEquals("into Like at the start of the row under the photo, not the post before's",
                LikeHeartFlight.ROW_LIKE_START_DP * density, landed.x, 0.5f);
        assertEquals(200 + tall - LikeHeartFlight.ROW_LIKE_BOTTOM_DP * density, landed.y, 0.5f);
    }

    @Test
    public void besideAReelInTheNewerLookTheHeartFliesToTheLikeInTheColumnOfButtons() {
        post.removeView(like);
        Context context = post.getContext();
        // Another screen's view by the same name, nearer the heart but outside the reel's column of buttons.
        View stray = new View(context);
        stray.setId(View.generateViewId());
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(40, 40);
        under.leftMargin = 10;
        under.topMargin = 210;
        post.addView(stray, under);
        FrameLayout column = new FrameLayout(context);
        column.setId(View.generateViewId());
        View reelLike = new View(context);
        reelLike.setId(stray.getId());
        column.addView(reelLike, new FrameLayout.LayoutParams(40, 40));
        FrameLayout.LayoutParams beside = new FrameLayout.LayoutParams(40, 150);
        beside.leftMargin = 250;
        beside.topMargin = 50;
        post.addView(column, beside);
        ShadowLooper.idleMainLooper();
        LikeHeartFlight.likeButtonsForTests(context, 0, 0, stray.getId(), column.getId());

        LikeHeartFlight.Flight flight = flown();
        PointF landed = flight.where(now.get() + LikeHeartFlight.FLY_MS);
        assertEquals("into the reel's Like component", 270f, landed.x, 0.5f);
        assertEquals(70f, landed.y, 0.5f);
    }
}
