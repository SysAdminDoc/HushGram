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
}
