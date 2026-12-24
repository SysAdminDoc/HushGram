/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** #1126: the finger that long pressed a reel slides onto a row of Instagram's long press menu and lifts to pick it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class LongPressSheetSlideTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final List<String> ran = new ArrayList<>();
    private final List<Integer> reelSaw = new ArrayList<>();
    private View captions;
    private View autoScrollRow;
    private Switch autoScroll;
    private View fastSpeed;
    private View speedRow;

    @Before
    public void clean() {
        Settings.REEL_LONG_PRESS_SLIDE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        LongPressSheetSlide.forget();
        LongPressButtons.forget();
        ReelTapAndVolume.forget();
        ReelLongPress.forget();
    }

    @After
    public void restore() {
        LongPressSheetSlide.forget();
        LongPressButtons.forget();
        ReelTapAndVolume.forget();
        ReelLongPress.forget();
        Settings.REEL_LONG_PRESS_SLIDE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    private static ActivityController<Activity> screen() {
        return Robolectric.buildActivity(Activity.class).setup().visible();
    }

    /** A touch on [activity] as Instagram's activity takes it: the touch hook first, then the screen's views. */
    private static void finger(Activity activity, long down, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        try {
            ReelTapAndVolume.touch(activity, event);
            activity.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    /** The middle of [view] on the screen. */
    private static float[] middle(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return new float[]{at[0] + view.getWidth() / 2f, at[1] + view.getHeight() / 2f};
    }

    /** The reel filling the screen, taking every touch, as the reel view under a long press does. */
    private void reel(Activity activity) {
        View reelView = new View(activity);
        reelView.setOnTouchListener((view, event) -> {
            reelSaw.add(event.getActionMasked());
            return true;
        });
        activity.setContentView(reelView);
        ShadowLooper.idleMainLooper();
    }

    /**
     * The menu as 460's builds it, at the bottom of the screen: a plain row (its label inside), a switch row whose
     * click flips its switch, and the speed row whose choices each take their own click.
     */
    private View sheet(Activity activity) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout plain = new LinearLayout(activity);
        TextView label = new TextView(activity);
        label.setText("Captions");
        plain.addView(label);
        plain.setOnClickListener(view -> ran.add("captions"));
        root.addView(plain, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 60));
        captions = plain;

        LinearLayout toggle = new LinearLayout(activity);
        TextView toggleLabel = new TextView(activity);
        toggleLabel.setText("Auto scroll");
        toggle.addView(toggleLabel, new LinearLayout.LayoutParams(0, 60, 1f));
        Switch flip = new Switch(activity);
        flip.setOnCheckedChangeListener((button, on) -> ran.add("auto scroll " + on));
        toggle.addView(flip, new LinearLayout.LayoutParams(80, 60));
        toggle.setOnClickListener(view -> flip.toggle());
        root.addView(toggle, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 60));
        autoScrollRow = toggle;
        autoScroll = flip;

        LinearLayout speed = new LinearLayout(activity);
        for (String choice : Arrays.asList("0.5x", "1x", "2x")) {
            TextView pill = new TextView(activity);
            pill.setText(choice);
            pill.setOnClickListener(view -> ran.add("speed " + choice));
            speed.addView(pill, new LinearLayout.LayoutParams(0, 60, 1f));
            if (choice.equals("2x")) fastSpeed = pill;
        }
        root.addView(speed, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 60));
        speedRow = speed;

        activity.addContentView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        ShadowLooper.idleMainLooper();
        LongPressSheetSlide.sheetShown(root);
        return root;
    }

    /** The long press: a finger down above the menu, and the menu coming up under it while it stays down. */
    private long longPress(Activity activity) {
        long down = SystemClock.uptimeMillis();
        finger(activity, down, MotionEvent.ACTION_DOWN, 160, 150);
        sheet(activity);
        return down;
    }

    /** Sliding onto a plain row marks it, nothing runs before the lift, and the lift runs that row's click once. */
    @Test
    public void slidingOntoARowAndLiftingPicksIt() {
        Settings.REEL_LONG_PRESS_SLIDE.save(true);
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            reel(activity);
            long down = longPress(activity);
            float[] on = middle(captions);
            finger(activity, down, MotionEvent.ACTION_MOVE, on[0], on[1]);
            assertTrue("marked under the finger", captions.isPressed());
            assertTrue("nothing runs before the lift", ran.isEmpty());
            finger(activity, down, MotionEvent.ACTION_UP, on[0], on[1]);
            assertFalse("unmarked once lifted", captions.isPressed());
            ShadowLooper.idleMainLooper();
            assertEquals(Collections.singletonList("captions"), ran);
        }
    }

    /** The lift picks the row the finger ends on, not the one it slid over, and only that one shows pressed. */
    @Test
    public void theLiftPicksTheRowTheFingerEndsOn() {
        Settings.REEL_LONG_PRESS_SLIDE.save(true);
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            reel(activity);
            long down = longPress(activity);
            float[] first = middle(captions);
            float[] last = middle(autoScrollRow);
            finger(activity, down, MotionEvent.ACTION_MOVE, first[0], first[1]);
            finger(activity, down, MotionEvent.ACTION_MOVE, 20, last[1]);
            assertFalse("left behind", captions.isPressed());
            assertTrue(autoScrollRow.isPressed());
            finger(activity, down, MotionEvent.ACTION_UP, 20, last[1]);
            ShadowLooper.idleMainLooper();
            assertEquals("the switch row's click flips its switch", Collections.singletonList("auto scroll true"), ran);
            assertTrue(autoScroll.isChecked());
        }
    }

    /** Lifted on the switch itself, which takes no click of its own, the row's click flips it, as a tap there does. */
    @Test
    public void liftingOnTheSwitchFlipsItThroughItsRow() {
        Settings.REEL_LONG_PRESS_SLIDE.save(true);
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            reel(activity);
            long down = longPress(activity);
            float[] on = middle(autoScroll);
            finger(activity, down, MotionEvent.ACTION_MOVE, on[0], on[1]);
            finger(activity, down, MotionEvent.ACTION_UP, on[0], on[1]);
            ShadowLooper.idleMainLooper();
            assertEquals(Collections.singletonList("auto scroll true"), ran);
        }
    }

    /** A speed choice is a row of its own: lifted on 2x, 2x is picked, not the speed row around it. */
    @Test
    public void liftingOnASpeedChoicePicksIt() {
        Settings.REEL_LONG_PRESS_SLIDE.save(true);
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            reel(activity);
            long down = longPress(activity);
            float[] on = middle(fastSpeed);
            finger(activity, down, MotionEvent.ACTION_MOVE, on[0], on[1]);
            assertTrue(fastSpeed.isPressed());
            assertFalse(speedRow.isPressed());
            finger(activity, down, MotionEvent.ACTION_UP, on[0], on[1]);
            ShadowLooper.idleMainLooper();
            assertEquals(Collections.singletonList("speed 2x"), ran);
        }
    }

    /** Slid and lifted off the rows, over the reel above the menu, nothing is picked. */
    @Test
    public void liftingOffTheRowsPicksNothing() {
        Settings.REEL_LONG_PRESS_SLIDE.save(true);
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            reel(activity);
            long down = longPress(activity);
            float[] on = middle(captions);
            finger(activity, down, MotionEvent.ACTION_MOVE, on[0], on[1]);
            finger(activity, down, MotionEvent.ACTION_MOVE, 160, 200);
            assertFalse("unmarked off the rows", captions.isPressed());
            finger(activity, down, MotionEvent.ACTION_UP, 160, 200);
            ShadowLooper.idleMainLooper();
            assertTrue(ran.isEmpty());
        }
    }

    /** Lifted where it went down, with no slide, nothing is picked and the reel gets its own lift, as before. */
    @Test
    public void liftingWithoutASlidePicksNothing() {
        Settings.REEL_LONG_PRESS_SLIDE.save(true);
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            reel(activity);
            long down = longPress(activity);
            finger(activity, down, MotionEvent.ACTION_MOVE, 161, 151);
            finger(activity, down, MotionEvent.ACTION_UP, 161, 151);
            ShadowLooper.idleMainLooper();
            assertTrue(ran.isEmpty());
            assertEquals(Arrays.asList(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP), reelSaw);
        }
    }

    /** Once the finger slides, the reel under the menu gets a cancel and none of the later moves, so the reels don't scroll. */
    @Test
    public void theSlideIsTakenFromTheReel() {
        Settings.REEL_LONG_PRESS_SLIDE.save(true);
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            reel(activity);
            long down = longPress(activity);
            finger(activity, down, MotionEvent.ACTION_MOVE, 161, 151);
            float[] on = middle(captions);
            finger(activity, down, MotionEvent.ACTION_MOVE, on[0], on[1]);
            finger(activity, down, MotionEvent.ACTION_UP, on[0], on[1]);
            ShadowLooper.idleMainLooper();
            assertEquals(Arrays.asList(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL), reelSaw);
            assertEquals(Collections.singletonList("captions"), ran);
        }
    }

    /** With the switch off, a slide onto a row and a lift pick nothing and the reel keeps the whole gesture. */
    @Test
    public void switchedOffASlidePicksNothing() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            reel(activity);
            long down = longPress(activity);
            float[] on = middle(captions);
            finger(activity, down, MotionEvent.ACTION_MOVE, on[0], on[1]);
            assertFalse(captions.isPressed());
            finger(activity, down, MotionEvent.ACTION_UP, on[0], on[1]);
            ShadowLooper.idleMainLooper();
            assertTrue(ran.isEmpty());
            assertFalse(reelSaw.contains(MotionEvent.ACTION_CANCEL));
        }
    }

    /** A menu that comes up after the finger lifted isn't followed: the next finger's slide over it picks nothing. */
    @Test
    public void aMenuOpenedWithNoFingerDownIsLeftForTaps() {
        Settings.REEL_LONG_PRESS_SLIDE.save(true);
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            reel(activity);
            long first = SystemClock.uptimeMillis();
            finger(activity, first, MotionEvent.ACTION_DOWN, 160, 150);
            finger(activity, first, MotionEvent.ACTION_UP, 160, 150);
            sheet(activity);
            float[] on = middle(captions);
            finger(activity, first, MotionEvent.ACTION_MOVE, on[0], on[1]);
            finger(activity, first, MotionEvent.ACTION_UP, on[0], on[1]);
            ShadowLooper.idleMainLooper();
            assertTrue(ran.isEmpty());
        }
    }

    /** A gesture taken away ends the slide: the lift picks nothing. */
    @Test
    public void aCancelEndsTheSlide() {
        Settings.REEL_LONG_PRESS_SLIDE.save(true);
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            reel(activity);
            long down = longPress(activity);
            float[] on = middle(captions);
            finger(activity, down, MotionEvent.ACTION_MOVE, on[0], on[1]);
            finger(activity, down, MotionEvent.ACTION_CANCEL, on[0], on[1]);
            assertFalse(captions.isPressed());
            finger(activity, down, MotionEvent.ACTION_UP, on[0], on[1]);
            ShadowLooper.idleMainLooper();
            assertTrue(ran.isEmpty());
        }
    }
}
