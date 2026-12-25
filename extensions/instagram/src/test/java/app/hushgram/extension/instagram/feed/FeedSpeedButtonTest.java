/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.drawable.ColorDrawable;
import android.os.Looper;
import android.view.Gravity;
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
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Speed button on feed videos (#976): the button sits beside the sound button of the video playing, a tap's pick goes
 * on that video alone and the next video plays at normal speed, ads get none, and the switch off shows none.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class FeedSpeedButtonTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private ActivityController<Activity> controller;
    private LinearLayout list;
    private final Object player = new Object();
    private final Stand stand = new Stand();
    private Menu menu;

    /** The player as the stubs reach it: the cover it shows, its post, the speeds set and whether the post is an ad. */
    private static final class Stand implements FeedSpeedButton.Feed {
        View cover;
        Object media = new Object();
        boolean ad;
        boolean takes = true;
        int reads;
        final List<Float> speeds = new ArrayList<>();

        @Override public View view(Object of) {
            reads++;
            return cover;
        }

        @Override public Object media(Object of) {
            return media;
        }

        @Override public boolean setSpeed(Object of, float speed) {
            speeds.add(speed);
            return takes;
        }

        @Override public Object adDetailsOf(Object of) {
            return ad ? new Object() : null;
        }
    }

    /** The menu as a tap opens it: the speed it checks and where a pick goes. */
    private static final class Menu implements FeedSpeedButton.Menus {
        float playing = -1f;
        FeedSpeedButton.Chosen chosen;
        int shown;

        @Override public void show(View anchor, float checked, FeedSpeedButton.Chosen pick) {
            shown++;
            playing = checked;
            chosen = pick;
        }
    }

    /**
     * A feed post as Instagram lays it out (#794): the video's frame two levels under the post, and beside it a row
     * along the video's bottom holding the sound button in a group of its own at the end.
     */
    private static final class Post {
        final FrameLayout root;
        final FrameLayout frame;
        final View cover;
        final View icon;

        Post(Activity activity, int soundId) {
            root = new FrameLayout(activity);
            FrameLayout holder = new FrameLayout(activity);
            frame = new FrameLayout(activity);
            cover = new View(activity);
            frame.addView(cover, new FrameLayout.LayoutParams(720, 400));
            holder.addView(frame, new FrameLayout.LayoutParams(720, 400));
            root.addView(holder, new FrameLayout.LayoutParams(720, 400));
            FrameLayout overlay = new FrameLayout(activity);
            FrameLayout row = new FrameLayout(activity);
            FrameLayout soundGroup = new FrameLayout(activity);
            LinearLayout padded = new LinearLayout(activity);
            icon = new View(activity);
            icon.setId(soundId);
            padded.addView(icon, new LinearLayout.LayoutParams(36, 36));
            soundGroup.addView(padded, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            row.addView(soundGroup, new FrameLayout.LayoutParams(116, 88, Gravity.END));
            overlay.addView(row, new FrameLayout.LayoutParams(720, 88, Gravity.BOTTOM));
            root.addView(overlay, new FrameLayout.LayoutParams(720, 400));
        }
    }

    @Before
    public void prepare() {
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        Activity activity = controller.get();
        FeedSpeedButton.resetForTests();
        FeedSpeedButton.feedForTests(stand);
        menu = new Menu();
        FeedSpeedButton.menusForTests(menu);
        FeedSpeedButton.glyphsForTests(context -> new ColorDrawable(0xFFFFFFFF));
        list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        activity.setContentView(list, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.FEED_SPEED_BUTTON.resetToDefault();
        HookStatus.clear();
    }

    @After
    public void restore() {
        FeedSpeedButton.resetForTests();
        FeedSeekBar.resetForTests();
        Settings.FEED_SPEED_BUTTON.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        if (controller != null) controller.close();
    }

    private Post post() {
        int sound = View.generateViewId();
        FeedSpeedButton.idForTests(controller.get(), FeedSeekBar.SOUND_BUTTON, sound);
        Post post = new Post(controller.get(), sound);
        list.addView(post.root, new LinearLayout.LayoutParams(720, 400));
        stand.cover = post.cover;
        idle();
        return post;
    }

    private static FrameLayout.LayoutParams buttonAt() {
        View button = FeedSpeedButton.buttonForTests();
        assertNotNull("the video has a button", button);
        return (FrameLayout.LayoutParams) button.getLayoutParams();
    }

    /** With the switch off nothing is read and nothing shows. */
    @Test
    public void theSwitchOffShowsNothingAndReadsNothing() {
        post();
        FeedSpeedButton.progress(player);
        idle();
        assertNull(FeedSpeedButton.buttonForTests());
        assertEquals("no read with the switch off", 0, stand.reads);
    }

    /**
     * The button goes in the video's frame right over the cover, as tall as the sound button and level with it, a gap
     * before it toward the middle, and TalkBack calls it Playback speed.
     */
    @Test
    public void theButtonSitsBesideTheSoundButtonLevelWithIt() {
        Settings.FEED_SPEED_BUTTON.save(true);
        Post post = post();
        FeedSpeedButton.progress(player);
        idle();
        View button = FeedSpeedButton.buttonForTests();
        assertNotNull(button);
        assertSame("in the video's frame", post.frame, button.getParent());
        assertEquals("right over the cover", post.frame.indexOfChild(post.cover) + 1, post.frame.indexOfChild(button));
        FrameLayout.LayoutParams at = buttonAt();
        // The sound group is 116 wide at the end, the icon 36 in its middle: from 644 to 680, and 26 down the 88 row.
        assertEquals("as tall as the sound button", 36, at.height);
        assertEquals(36, at.width);
        assertEquals("level with it", 312 + 26, at.topMargin);
        assertEquals("a gap before it", 644 - FeedSpeedButton.GAP_DP - 36, at.leftMargin);
        assertEquals(Gravity.TOP | Gravity.LEFT, at.gravity);
        assertEquals("Playback speed", button.getContentDescription().toString());
    }

    /** A video without a sound button showing gets the button in its bottom end corner. */
    @Test
    public void withoutASoundButtonItSitsInTheBottomEndCorner() {
        Settings.FEED_SPEED_BUTTON.save(true);
        Post post = post();
        post.icon.setVisibility(View.GONE);
        idle();
        FeedSpeedButton.progress(player);
        idle();
        FrameLayout.LayoutParams at = buttonAt();
        int size = FeedSpeedButton.SIZE_DP;
        assertEquals(size, at.width);
        assertEquals(720 - FeedSpeedButton.CORNER_DP - size, at.leftMargin);
        assertEquals(400 - FeedSpeedButton.CORNER_DP - size, at.topMargin);
    }

    /**
     * A tap opens the speeds with normal checked, and a pick goes on that video: TalkBack says it, and the next tap
     * checks it. Once the player has another video it plays at normal speed again, and that one's menu checks normal.
     */
    @Test
    public void aPickGoesOnThatVideoAloneAndTheNextOnePlaysAtNormalSpeed() {
        Settings.FEED_SPEED_BUTTON.save(true);
        post();
        FeedSpeedButton.progress(player);
        idle();
        View button = FeedSpeedButton.buttonForTests();
        assertTrue(button.performClick());
        assertEquals("one menu", 1, menu.shown);
        assertEquals("normal checked", 1f, menu.playing, 0f);
        menu.chosen.chose(1.5f);
        assertEquals("the pick went on the video", List.of(1.5f), stand.speeds);
        assertEquals("Playback speed, 1.5x", button.getContentDescription().toString());
        assertNull("a pick that took shows no toast", ShadowToast.getTextOfLatestToast());
        assertEquals(1L, HookStatus.count(FamilyNames.FEED_HOLD_FAST, FeedSpeedButton.COUNT_PICKED));
        button.performClick();
        assertEquals("the pick checked", 1.5f, menu.playing, 0f);

        FeedSpeedButton.progress(player);
        assertEquals("the same video keeps its pick", List.of(1.5f), stand.speeds);
        stand.media = new Object();
        FeedSpeedButton.progress(player);
        assertEquals("the next video plays at normal speed", List.of(1.5f, 1f), stand.speeds);
        assertEquals(1L, HookStatus.count(FamilyNames.FEED_HOLD_FAST, FeedSpeedButton.COUNT_BACK));
        assertEquals("Playback speed", button.getContentDescription().toString());
        button.performClick();
        assertEquals("normal checked on the next video", 1f, menu.playing, 0f);
        FeedSpeedButton.progress(player);
        assertEquals("put back once", 2, stand.speeds.size());
    }

    /** A pick that didn't take, or a video that moved on while the menu was open, says the speed didn't change. */
    @Test
    public void aPickThatDidntTakeSaysSo() {
        Settings.FEED_SPEED_BUTTON.save(true);
        post();
        FeedSpeedButton.progress(player);
        idle();
        View button = FeedSpeedButton.buttonForTests();
        button.performClick();
        stand.takes = false;
        menu.chosen.chose(2f);
        idle();
        assertEquals("Speed didn't change", ShadowToast.getTextOfLatestToast());
        assertEquals("nothing kept", 1f, FeedSpeedButton.playing(player, stand.media), 0f);

        ShadowToast.reset();
        stand.takes = true;
        button.performClick();
        stand.media = new Object();
        menu.chosen.chose(2f);
        idle();
        assertEquals("Speed didn't change", ShadowToast.getTextOfLatestToast());
        assertTrue("no speed set on the other video", stand.speeds.size() == 1);
    }

    /** A held press for 2x sets the speed itself, so the pick is forgotten and nothing is put back after it. */
    @Test
    public void aHeldPressForgetsThePick() {
        Settings.FEED_SPEED_BUTTON.save(true);
        post();
        FeedSpeedButton.progress(player);
        idle();
        FeedSpeedButton.buttonForTests().performClick();
        menu.chosen.chose(0.5f);
        FeedHoldSpeed.pressed(new AtomicBoolean(false));
        assertEquals("normal after the hold", 1f, FeedSpeedButton.playing(player, stand.media), 0f);
        stand.media = new Object();
        FeedSpeedButton.progress(player);
        assertEquals("nothing put back", List.of(0.5f), stand.speeds);
    }

    /** An ad gets no button, and a button already on the player's video goes when its post turns out to be an ad. */
    @Test
    public void adsGetNoButton() {
        Settings.FEED_SPEED_BUTTON.save(true);
        post();
        stand.ad = true;
        FeedSpeedButton.progress(player);
        idle();
        assertNull(FeedSpeedButton.buttonForTests());
        stand.ad = false;
        FeedSpeedButton.progress(player);
        assertNotNull(FeedSpeedButton.buttonForTests());
        stand.ad = true;
        FeedSpeedButton.progress(player);
        assertNull(FeedSpeedButton.buttonForTests());
    }

    /**
     * The button goes with the switch turned off, and on its own once the player's video leaves the screen, at the
     * next tick. A pick still goes back to normal on the next video with the switch off.
     */
    @Test
    public void theButtonGoesWithTheSwitchOffOrTheVideoOffTheScreen() {
        Settings.FEED_SPEED_BUTTON.save(true);
        Post post = post();
        FeedSpeedButton.progress(player);
        idle();
        View button = FeedSpeedButton.buttonForTests();
        button.performClick();
        menu.chosen.chose(2f);
        Settings.FEED_SPEED_BUTTON.save(false);
        FeedSpeedButton.progress(player);
        assertNull(FeedSpeedButton.buttonForTests());
        assertNull("out of the frame", button.getParent());
        stand.media = new Object();
        FeedSpeedButton.progress(player);
        assertEquals("put back with the switch off", List.of(2f, 1f), stand.speeds);

        Settings.FEED_SPEED_BUTTON.save(true);
        FeedSpeedButton.progress(player);
        assertNotNull(FeedSpeedButton.buttonForTests());
        post.root.setVisibility(View.GONE);
        tick();
        assertNull("off the screen, it goes at the next tick", FeedSpeedButton.buttonForTests());
    }

    /** Paused, HushGram shows no button. */
    @Test
    public void pausedShowsNoButton() {
        Settings.FEED_SPEED_BUTTON.save(true);
        post();
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        FeedSpeedButton.progress(player);
        idle();
        assertNull(FeedSpeedButton.buttonForTests());
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void tick() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FeedSpeedButton.TICK_MS));
    }
}
