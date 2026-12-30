/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowWindowOnBackInvokedDispatcher;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** #943: the round buttons a long press on a reel shows in place of Instagram's sheet, and when the sheet stays. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class LongPressButtonsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final List<String> ran = new ArrayList<>();
    private int closed;

    @Before
    public void clean() {
        Settings.REEL_LONG_PRESS_BUTTONS.resetToDefault();
        Settings.REEL_NO_LONG_PRESS_MENU.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        LongPressButtons.forget();
        ReelTapAndVolume.forget();
        ReelLongPress.forget();
    }

    @After
    public void restore() {
        LongPressButtons.forget();
        ReelTapAndVolume.forget();
        ReelLongPress.forget();
        Settings.REEL_LONG_PRESS_BUTTONS.resetToDefault();
        Settings.REEL_NO_LONG_PRESS_MENU.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** Captions, Speed with three choices and 1x picked, and Auto scroll on, as 457's sheet has them. */
    private List<LongPressButtons.Button> sheet() {
        return Arrays.asList(
                new LongPressButtons.Button("Captions", 0, false, null, -1, (view, choice) -> ran.add("captions")),
                new LongPressButtons.Button("Speed", 0, false, Arrays.asList("0.5x", "1x", "2x"), 1,
                        (view, choice) -> ran.add("speed " + choice)),
                new LongPressButtons.Button("Auto scroll", 0, true, null, -1, (view, choice) -> ran.add("auto scroll")));
    }

    private LongPressButtons.Overlay open(Activity activity, float x, float y) {
        LongPressButtons.Overlay overlay = LongPressButtons.open(activity, sheet(), x, y, () -> closed++);
        ShadowLooper.idleMainLooper();
        return overlay;
    }

    private static ActivityController<Activity> screen() {
        return Robolectric.buildActivity(Activity.class).setup().visible();
    }

    /** The buttons come up over the reel, one per row in the sheet's order, the switch that's on marked so. */
    @Test
    public void theSheetsRowsComeUpAsButtonsOverTheReel() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            LongPressButtons.Overlay overlay = open(activity, 160, 400);
            assertSame(overlay, LongPressButtons.showing());
            assertSame(activity.getWindow().getDecorView(), overlay.getParent());
            List<View> buttons = overlay.buttonViews();
            assertEquals(3, buttons.size());
            assertEquals("Captions", buttons.get(0).getContentDescription().toString());
            assertEquals("Speed", buttons.get(1).getContentDescription().toString());
            assertEquals("Auto scroll", buttons.get(2).getContentDescription().toString());
            assertFalse(buttons.get(0).isSelected());
            assertTrue("Auto scroll is on", buttons.get(2).isSelected());
            for (View button : buttons) {
                assertTrue(button + " is inside the screen", button.getLeft() >= 0 && button.getRight() <= overlay.getWidth());
                assertTrue(button + " is above the finger", centerY(button) < 400);
            }
            assertEquals("nothing closed yet", 0, closed);
        }
    }

    /**
     * With the finger near the top there's no room above it, so the buttons go under it, each one wholly below the
     * finger. A ring above pushed down to the screen's edge would still sit under the finger.
     */
    @Test
    public void nearTheTopTheButtonsGoUnderTheFinger() {
        try (ActivityController<Activity> controller = screen()) {
            LongPressButtons.Overlay overlay = open(controller.get(), 160, 40);
            for (View button : overlay.buttonViews()) assertTrue(button + " is under the finger", topOnScreen(button) > 40);
        }
    }

    /**
     * On a 720x1600 screen at density 320 a press at (200,280) put View fullscreen and Speed over each other, and in
     * the arc above the finger the Translations disc covered the end of the Closed Captions label. There, at the four
     * corners and in the middle, with the five buttons of 457's sheet and with a sixth whose label takes two lines, no
     * disc or label of one button comes within a pixel of another's, and every one of them is on the screen.
     */
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    public void nearTheTopAndInTheCornersNoButtonCoversAnother() {
        int[][] presses = {{200, 280}, {0, 0}, {719, 0}, {0, 1599}, {719, 1599}, {360, 800}};
        List<LongPressButtons.Button> five = Arrays.asList(
                new LongPressButtons.Button("View fullscreen", 0, false, null, -1, (view, choice) -> ran.add("fullscreen")),
                new LongPressButtons.Button("Speed", 0, false, Arrays.asList("0.5x", "1x", "1.5x", "2x"), 1,
                        (view, choice) -> ran.add("speed " + choice)),
                new LongPressButtons.Button("Auto scroll", 0, false, null, -1, (view, choice) -> ran.add("auto scroll")),
                new LongPressButtons.Button("Closed Captions", 0, true, null, -1, (view, choice) -> ran.add("captions")),
                new LongPressButtons.Button("Translations", 0, false, null, -1, (view, choice) -> ran.add("translations")));
        List<LongPressButtons.Button> six = new ArrayList<>(five);
        six.add(new LongPressButtons.Button("Automatische Untertitel und Uebersetzungen fuer jedes Reel", 0, false, null, -1,
                (view, choice) -> ran.add("long")));
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            for (List<LongPressButtons.Button> buttons : Arrays.asList(five, six)) {
                for (int[] press : presses) {
                    LongPressButtons.Overlay overlay = LongPressButtons.open(activity, buttons, press[0], press[1], () -> closed++);
                    ShadowLooper.idleMainLooper();
                    String where = buttons.size() + " buttons, a press at (" + press[0] + "," + press[1] + ")";
                    int[] screenAt = new int[2];
                    overlay.getLocationOnScreen(screenAt);
                    List<int[]> parts = new ArrayList<>();
                    List<Integer> owners = new ArrayList<>();
                    for (int i = 0; i < overlay.buttonViews().size(); i++) {
                        ViewGroup column = (ViewGroup) overlay.buttonViews().get(i);
                        assertEquals(where, 2, column.getChildCount());
                        for (int child = 0; child < 2; child++) {
                            View part = column.getChildAt(child);
                            int[] at = new int[2];
                            part.getLocationOnScreen(at);
                            int[] r = {at[0], at[1], at[0] + part.getWidth(), at[1] + part.getHeight()};
                            assertTrue(where + ": " + part + " has a size", part.getWidth() > 0 && part.getHeight() > 0);
                            assertTrue(where + ": " + rect(r) + " is on the screen", r[0] >= screenAt[0] && r[1] >= screenAt[1]
                                    && r[2] <= screenAt[0] + overlay.getWidth() && r[3] <= screenAt[1] + overlay.getHeight());
                            parts.add(r);
                            owners.add(i);
                        }
                    }
                    for (int a = 0; a < parts.size(); a++) {
                        for (int b = a + 1; b < parts.size(); b++) {
                            if (owners.get(a).equals(owners.get(b))) continue;
                            assertFalse(where + ": " + rect(parts.get(a)) + " of button " + owners.get(a) + " and " + rect(parts.get(b))
                                    + " of button " + owners.get(b) + " touch", LongPressRing.near(parts.get(a), parts.get(b), 1));
                        }
                    }
                    overlay.dismiss();
                }
            }
        }
    }

    private static String rect(int[] r) {
        return "[" + r[0] + "," + r[1] + "][" + r[2] + "," + r[3] + "]";
    }

    /** A tap on a button does what its row does, then the buttons go and the sheet is closed, once. */
    @Test
    public void aTapOnAButtonRunsItsRowThenCloses() {
        try (ActivityController<Activity> controller = screen()) {
            LongPressButtons.Overlay overlay = open(controller.get(), 160, 400);
            overlay.buttonViews().get(0).performClick();
            assertEquals(Arrays.asList("captions"), ran);
            assertEquals("closed once", 1, closed);
            assertNull("gone from the screen", overlay.getParent());
            assertNull(LongPressButtons.showing());
            assertTrue(overlay.done());
            overlay.buttonViews().get(2).performClick();
            assertEquals("a gone button does nothing", Arrays.asList("captions"), ran);
            assertEquals(1, closed);
        }
    }

    /** Speed shows its choices with the picked one marked, and a tap on one picks it and closes. */
    @Test
    public void speedShowsItsChoicesAndATapPicksOne() {
        try (ActivityController<Activity> controller = screen()) {
            LongPressButtons.Overlay overlay = open(controller.get(), 160, 400);
            overlay.buttonViews().get(1).performClick();
            ShadowLooper.idleMainLooper();
            ViewGroup choices = (ViewGroup) overlay.choices();
            assertNotNull("the choices show", choices);
            assertEquals(3, choices.getChildCount());
            assertEquals("2x", ((TextView) choices.getChildAt(2)).getText().toString());
            assertTrue("1x is picked", choices.getChildAt(1).isSelected());
            assertFalse(choices.getChildAt(2).isSelected());
            assertEquals("still open", 0, closed);
            assertTrue(ran.isEmpty());

            choices.getChildAt(2).performClick();
            assertEquals(Arrays.asList("speed 2"), ran);
            assertEquals(1, closed);
            assertNull(overlay.getParent());
        }
    }

    /** A second tap on Speed takes its choices away again and leaves the buttons up. */
    @Test
    public void aSecondTapOnSpeedHidesItsChoices() {
        try (ActivityController<Activity> controller = screen()) {
            LongPressButtons.Overlay overlay = open(controller.get(), 160, 400);
            overlay.buttonViews().get(1).performClick();
            View choices = overlay.choices();
            assertNotNull(choices);
            overlay.buttonViews().get(1).performClick();
            assertNull(overlay.choices());
            assertNull(choices.getParent());
            assertEquals(0, closed);
            assertSame(overlay, LongPressButtons.showing());
        }
    }

    /** A tap off the buttons only closes them and the sheet. */
    @Test
    public void aTapOffTheButtonsOnlyCloses() {
        try (ActivityController<Activity> controller = screen()) {
            LongPressButtons.Overlay overlay = open(controller.get(), 160, 400);
            overlay.performClick();
            assertTrue(ran.isEmpty());
            assertEquals(1, closed);
            assertNull(overlay.getParent());
        }
    }

    /** Back only closes them. */
    @Test
    public void backOnlyCloses() {
        try (ActivityController<Activity> controller = screen()) {
            LongPressButtons.Overlay overlay = open(controller.get(), 160, 400);
            assertTrue(overlay.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)));
            assertEquals("not on the press", 0, closed);
            assertTrue(overlay.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)));
            assertTrue(ran.isEmpty());
            assertEquals(1, closed);
            assertNull(overlay.getParent());
        }
    }

    /**
     * Where Instagram takes Back through callbacks, one over Instagram's own closes them and plays the reel
     * again, and it's let go after.
     */
    @Config(sdk = 37)
    @Test
    public void backThroughTheWindowsCallbackCloses() {
        ReflectionHelpers.callStaticMethod(ShadowWindowOnBackInvokedDispatcher.class, "setEnablePredictiveBack",
                ReflectionHelpers.ClassParameter.from(boolean.class, true));
        android.content.pm.ApplicationInfo app = RuntimeEnvironment.getApplication().getApplicationInfo();
        int target = app.targetSdkVersion;
        app.targetSdkVersion = 37;
        ReflectionHelpers.callInstanceMethod(app, "setEnableOnBackInvokedCallback",
                ReflectionHelpers.ClassParameter.from(boolean.class, true));
        FakeReel reel = new FakeReel(new ArrayList<>());
        LongPressButtons.reelForTests(reel);
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            Object before = topCallback(activity);
            LongPressButtons.Overlay overlay = open(activity, 160, 400);
            assertEquals(Arrays.asList("pause"), reel.calls);
            Object top = topCallback(activity);
            assertNotSame("over Instagram's own", before, top);
            ((android.window.OnBackInvokedCallback) top).onBackInvoked();
            assertTrue(ran.isEmpty());
            assertEquals(1, closed);
            assertEquals("played again", Arrays.asList("pause", "resume"), reel.calls);
            assertNull(overlay.getParent());
            assertNotSame("let go", top, topCallback(activity));
        } finally {
            ShadowWindowOnBackInvokedDispatcher.reset();
            app.targetSdkVersion = target;
            ReflectionHelpers.callInstanceMethod(app, "setEnableOnBackInvokedCallback",
                    ReflectionHelpers.ClassParameter.from(boolean.class, false));
        }
    }

    /** Taken off the screen any other way, they still close the sheet, so the reel doesn't stay paused. */
    @Test
    public void takenOffAnyOtherWayTheSheetStillCloses() {
        try (ActivityController<Activity> controller = screen()) {
            LongPressButtons.Overlay overlay = open(controller.get(), 160, 400);
            ((ViewGroup) overlay.getParent()).removeView(overlay);
            assertEquals(1, closed);
            assertNull(LongPressButtons.showing());
        }
    }

    /** A row whose action throws still closes, and the failure is reported, not thrown into Instagram. */
    @Test
    public void aRowThatThrowsStillCloses() {
        try (ActivityController<Activity> controller = screen()) {
            List<LongPressButtons.Button> buttons = Arrays.asList(new LongPressButtons.Button("Report", 0, false, null, -1,
                    (view, choice) -> {
                        throw new IllegalStateException("gone");
                    }));
            LongPressButtons.Overlay overlay = LongPressButtons.open(controller.get(), buttons, 160, 400, () -> closed++);
            ShadowLooper.idleMainLooper();
            overlay.buttonViews().get(0).performClick();
            assertEquals(1, closed);
            assertNull(overlay.getParent());
        }
    }

    /** A second long press while the buttons show closes the first set before the new one comes up. */
    @Test
    public void aSecondSetClosesTheFirst() {
        try (ActivityController<Activity> controller = screen()) {
            LongPressButtons.Overlay first = open(controller.get(), 160, 400);
            LongPressButtons.Overlay second = open(controller.get(), 160, 400);
            assertEquals(1, closed);
            assertNull(first.getParent());
            assertSame(second, LongPressButtons.showing());
        }
    }

    /**
     * The hook leaves the sheet to Instagram with the switch off, paused, before the settings are
     * ready, and when the sheet can't be read (here the stubs the patch fills answer nothing).
     */
    @Test
    public void theSheetStaysWhenOffPausedOrUnread() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            Object presenter = new Object();
            assertFalse("Settings.REEL_LONG_PRESS_BUTTONS starts off", Settings.REEL_LONG_PRESS_BUTTONS.get());
            assertFalse("off", LongPressButtons.show(presenter, activity));
            assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains(LongPressButtons.KEPT));

            Settings.REEL_LONG_PRESS_BUTTONS.save(true);
            assertFalse("no presenter", LongPressButtons.show(null, activity));
            assertFalse("no Context", LongPressButtons.show(presenter, null));
            assertFalse("unread", LongPressButtons.show(presenter, activity));
            assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(LongPressButtons.KEPT));
            assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains(LongPressButtons.SHOWN));

            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            HookStatus.clear();
            assertFalse("paused", LongPressButtons.show(presenter, activity));
            assertTrue("the saved choice is kept", Settings.REEL_LONG_PRESS_BUTTONS.savedValue());
            assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains(LongPressButtons.KEPT));
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();

            SettingsContextRule.withoutContext(() -> assertFalse("not ready", LongPressButtons.show(presenter, activity)));
            assertNull(LongPressButtons.showing());
        }
    }

    /**
     * #1267: Instagram's server can widen the edge where a hold plays a reel at 2x to the whole screen, and both
     * the 2x and the long press sheet ask the edge test, so the buttons never come. With the switch on, a hold in
     * the middle third of the screen is the buttons', so the test answers no edge there, counted once per hold
     * however often Instagram asks; the outer thirds keep Instagram's answer. Off, paused or before the settings
     * are ready, every hold keeps it.
     */
    @Test
    public void aHoldInTheMiddleThirdIsTheButtonsNotTwoX() {
        int width = RuntimeEnvironment.getApplication().getResources().getDisplayMetrics().widthPixels;
        assertTrue("a screen to measure", width > 30);
        float middle = width / 2f;
        assertFalse("Settings.REEL_LONG_PRESS_BUTTONS starts off", Settings.REEL_LONG_PRESS_BUTTONS.get());
        assertFalse("off", LongPressButtons.middleHold(middle));

        Settings.REEL_LONG_PRESS_BUTTONS.save(true);
        LongPressButtons.fingerDown(middle, 400);
        assertTrue("the middle", LongPressButtons.middleHold(middle));
        assertTrue("just inside the middle third", LongPressButtons.middleHold(width / 3f + 1));
        assertTrue("just inside its other side", LongPressButtons.middleHold(width * 2 / 3f - 1));
        assertEquals("one hold, counted once", 1, HookStatus.count(FamilyNames.REEL_TAP_AND_VOLUME, LongPressButtons.MIDDLE));
        assertFalse("the left third", LongPressButtons.middleHold(width / 3f - 1));
        assertFalse("the right third", LongPressButtons.middleHold(width * 2 / 3f + 1));
        assertFalse("the left edge", LongPressButtons.middleHold(0));
        assertFalse("the right edge", LongPressButtons.middleHold(width));
        assertFalse("no x", LongPressButtons.middleHold(Float.NaN));
        LongPressButtons.fingerUp(middle, 400);
        LongPressButtons.fingerDown(middle, 400);
        assertTrue("the next hold", LongPressButtons.middleHold(middle));
        assertEquals("the next hold counts too", 2, HookStatus.count(FamilyNames.REEL_TAP_AND_VOLUME, LongPressButtons.MIDDLE));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", LongPressButtons.middleHold(middle));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertFalse("not ready", LongPressButtons.middleHold(middle)));
    }

    /**
     * #187: with No menu on a long press on, the sheet a reel's long press opens stays shut, with Floating
     * buttons off or with buttons it can't draw, and the count says so. Off, paused, before the settings
     * are ready, or a sheet that comes long after the long press (the three dots) opens as before.
     */
    @Test
    public void noMenuKeepsTheLongPressSheetShut() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            Object presenter = new Object();
            long down = SystemClock.uptimeMillis();
            MotionEvent press = MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, 160, 400, 0);
            try {
                ReelLongPress.finger(activity, press);
                assertFalse("the finger is down, so the long press goes on", ReelLongPress.stale(new Object(), press));

                assertFalse("Settings.REEL_NO_LONG_PRESS_MENU starts off", Settings.REEL_NO_LONG_PRESS_MENU.get());
                assertFalse("off", LongPressButtons.show(presenter, activity));
                assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains(LongPressButtons.SHUT));

                Settings.REEL_NO_LONG_PRESS_MENU.save(true);
                assertTrue("on, the sheet stays shut", LongPressButtons.show(presenter, activity));
                assertNull("and no buttons come up", LongPressButtons.showing());
                assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(LongPressButtons.SHUT + " 1"));

                Settings.REEL_LONG_PRESS_BUTTONS.save(true);
                assertTrue("buttons it can't draw leave it shut too", LongPressButtons.show(presenter, activity));
                assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(LongPressButtons.KEPT));

                BaseSettings.PAUSED.save(true);
                PauseForTests.pause(HushgramPause.Reason.SWITCH);
                assertFalse("paused", LongPressButtons.show(presenter, activity));
                BaseSettings.PAUSED.save(false);
                PauseForTests.resume();

                SettingsContextRule.withoutContext(() -> assertFalse("not ready", LongPressButtons.show(presenter, activity)));

                idle(ReelLongPress.SHEET_FOLLOWS_MS + 1);
                assertFalse("a sheet long after the long press opens", LongPressButtons.show(presenter, activity));
            } finally {
                press.recycle();
            }
        }
    }

    /** With the stubs as the patch finds them, the rows can't be read, so there are no buttons and the sheet stays. */
    @Test
    public void anUnreadSheetHasNoButtons() {
        assertNull(LongPressButtons.buttons(new Object(), RuntimeEnvironment.getApplication()));
    }

    // ------------------------------------------------------------------ the reel under them (#943)

    /**
     * The Reels controller's reel: whether it plays, and each pause and resume made of it, written into [calls]
     * beside what the rows and the sheet do. Its resume starts the reel through maybeResumePlayer, as
     * Instagram's does, so the hook there sees it.
     */
    private static final class FakeReel implements LongPressButtons.Reel {
        final Object controller = new Object();
        final List<String> calls;
        boolean present = true;
        int playing = 1;

        FakeReel(List<String> calls) {
            this.calls = calls;
        }

        @Override
        public Object controller() {
            return present ? controller : null;
        }

        @Override
        public int playing(Object asked) {
            assertSame(controller, asked);
            return playing;
        }

        @Override
        public void pause(Object asked) {
            assertSame(controller, asked);
            calls.add("pause");
            playing = 0;
        }

        @Override
        public void resume(Object asked) {
            assertSame(controller, asked);
            calls.add("resume");
            ReelTapAndVolume.resuming(controller);
            playing = 1;
        }
    }

    private static void idle(long millis) {
        ShadowLooper.idleMainLooper(millis, TimeUnit.MILLISECONDS);
    }

    /** A reel playing under the buttons, its calls written into [ran]. */
    private FakeReel playingReel() {
        FakeReel reel = new FakeReel(ran);
        LongPressButtons.reelForTests(reel);
        return reel;
    }

    /** The buttons over [activity], the sheet's close written into [ran]. */
    private LongPressButtons.Overlay openOver(Activity activity) {
        LongPressButtons.Overlay overlay = LongPressButtons.open(activity, sheet(), 160, 400, () -> ran.add("sheet closed"));
        ShadowLooper.idleMainLooper();
        return overlay;
    }

    /** The reel holds still while the buttons show, and a tap off them closes them and plays it again. */
    @Test
    public void theReelHoldsStillUnderTheButtonsAndATapOffPlaysItAgain() {
        FakeReel reel = playingReel();
        try (ActivityController<Activity> controller = screen()) {
            LongPressButtons.Overlay overlay = openOver(controller.get());
            assertEquals("paused as the buttons come up", Arrays.asList("pause"), ran);
            assertEquals(0, reel.playing);
            ShadowLooper.idleMainLooper();
            assertEquals("paused once", Arrays.asList("pause"), ran);

            overlay.performClick();
            ShadowLooper.idleMainLooper();
            assertEquals("closed, then played again", Arrays.asList("pause", "sheet closed", "resume"), ran);
            assertEquals(1, reel.playing);
            assertNull(LongPressButtons.showing());
        }
    }

    /** Back closes the buttons and plays the reel again. */
    @Test
    public void backPlaysTheReelAgain() {
        FakeReel reel = playingReel();
        try (ActivityController<Activity> controller = screen()) {
            LongPressButtons.Overlay overlay = openOver(controller.get());
            assertTrue(overlay.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)));
            assertEquals("not on the press", Arrays.asList("pause"), ran);
            assertTrue(overlay.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)));
            ShadowLooper.idleMainLooper();
            assertEquals(Arrays.asList("pause", "sheet closed", "resume"), ran);
            assertEquals(1, reel.playing);
        }
    }

    /** A button runs its row while the reel is still, then the buttons close and the reel plays again. */
    @Test
    public void aButtonRunsItsRowThenTheReelPlaysAgain() {
        playingReel();
        try (ActivityController<Activity> controller = screen()) {
            openOver(controller.get()).buttonViews().get(0).performClick();
            ShadowLooper.idleMainLooper();
            assertEquals(Arrays.asList("pause", "captions", "sheet closed", "resume"), ran);
        }
    }

    /**
     * A speed choice and Auto scroll are made while the reel is still and the reel plays again after, so it
     * plays at the speed picked and with Auto scroll as set; showing Speed's choices keeps it still.
     */
    @Test
    public void aSpeedChoiceOrAutoScrollIsMadeBeforeTheReelPlaysAgain() {
        FakeReel reel = playingReel();
        try (ActivityController<Activity> controller = screen()) {
            LongPressButtons.Overlay overlay = openOver(controller.get());
            overlay.buttonViews().get(1).performClick();
            ShadowLooper.idleMainLooper();
            assertEquals("still held while the choices show", Arrays.asList("pause"), ran);
            ((ViewGroup) overlay.choices()).getChildAt(2).performClick();
            ShadowLooper.idleMainLooper();
            assertEquals(Arrays.asList("pause", "speed 2", "sheet closed", "resume"), ran);

            ran.clear();
            openOver(controller.get()).buttonViews().get(2).performClick();
            ShadowLooper.idleMainLooper();
            assertEquals(Arrays.asList("pause", "auto scroll", "sheet closed", "resume"), ran);
            assertEquals(1, reel.playing);
        }
    }

    /** Taken off the screen any other way, the reel plays again too, unless Instagram's screen is going with them. */
    @Test
    public void takenOffAnyOtherWayTheReelPlaysAgainUnlessTheScreenGoes() {
        playingReel();
        try (ActivityController<Activity> controller = screen()) {
            LongPressButtons.Overlay overlay = openOver(controller.get());
            ((ViewGroup) overlay.getParent()).removeView(overlay);
            assertEquals(Arrays.asList("pause", "sheet closed", "resume"), ran);

            ran.clear();
            overlay = openOver(controller.get());
            controller.get().finish();
            ((ViewGroup) overlay.getParent()).removeView(overlay);
            assertEquals("not played on a screen that's going", Arrays.asList("pause", "sheet closed"), ran);
        }
    }

    /**
     * Home and back with the buttons up: Instagram starts the reel again as its screen comes back, and the
     * buttons pause it again once Instagram is done, and once more if its player starts a moment later. A tap
     * off them then plays it, and that start isn't paused.
     */
    @Test
    public void homeAndBackKeepsTheReelStillUntilTheButtonsClose() {
        FakeReel reel = playingReel();
        try (ActivityController<Activity> controller = screen()) {
            LongPressButtons.Overlay overlay = openOver(controller.get());
            controller.pause().stop();
            controller.start().resume();
            ShadowLooper.idleMainLooper();
            assertSame("the buttons are still up", overlay, LongPressButtons.showing());

            reel.playing = 1;
            ReelTapAndVolume.resuming(reel.controller);
            assertEquals("Instagram's start goes first", Arrays.asList("pause"), ran);
            ShadowLooper.idleMainLooper();
            assertEquals("then it's paused again", Arrays.asList("pause", "pause"), ran);
            assertEquals(0, reel.playing);

            reel.playing = 1;
            idle(LongPressButtons.HOLD_AGAIN_LOOK_MS);
            assertEquals("a late start is paused too", Arrays.asList("pause", "pause", "pause"), ran);
            idle(LongPressButtons.HOLD_AGAIN_LOOK_MS);
            assertEquals("a still reel is left as it is", Arrays.asList("pause", "pause", "pause"), ran);

            overlay.performClick();
            idle(LongPressButtons.HOLD_AGAIN_LOOK_MS * 2);
            assertEquals(Arrays.asList("pause", "pause", "pause", "sheet closed", "resume"), ran);
            assertEquals(1, reel.playing);
        }
    }

    /** Another reel starting under the buttons isn't theirs to pause, and the one they hold plays again after. */
    @Test
    public void anotherReelStartingIsLeftAlone() {
        playingReel();
        try (ActivityController<Activity> controller = screen()) {
            LongPressButtons.Overlay overlay = openOver(controller.get());
            ReelTapAndVolume.resuming(new Object());
            idle(LongPressButtons.HOLD_AGAIN_LOOK_MS * 2);
            assertEquals(Arrays.asList("pause"), ran);
            overlay.performClick();
            assertEquals(Arrays.asList("pause", "sheet closed", "resume"), ran);
        }
    }

    /** A reel paused before the long press isn't paused or played by the buttons; it stays paused after them. */
    @Test
    public void aReelPausedAlreadyStaysPaused() {
        FakeReel reel = playingReel();
        reel.playing = 0;
        try (ActivityController<Activity> controller = screen()) {
            openOver(controller.get()).performClick();
            ShadowLooper.idleMainLooper();
            assertEquals(Arrays.asList("sheet closed"), ran);
            assertEquals(0, reel.playing);

            ran.clear();
            openOver(controller.get()).buttonViews().get(0).performClick();
            assertEquals(Arrays.asList("captions", "sheet closed"), ran);
            assertEquals(0, reel.playing);
        }
    }

    /** With no reel started since Instagram did, or one with no player, the buttons still show and nothing is paused. */
    @Test
    public void withNoReelOrNoPlayerNothingIsPaused() {
        FakeReel reel = playingReel();
        reel.present = false;
        try (ActivityController<Activity> controller = screen()) {
            LongPressButtons.Overlay overlay = openOver(controller.get());
            assertSame(overlay, LongPressButtons.showing());
            overlay.performClick();
            assertEquals(Arrays.asList("sheet closed"), ran);

            ran.clear();
            reel.present = true;
            reel.playing = -1;
            openOver(controller.get()).performClick();
            assertEquals(Arrays.asList("sheet closed"), ran);
        }
    }

    /** A second long press while the buttons show hands the still reel to the new set, which plays it again when it closes. */
    @Test
    public void aSecondSetKeepsTheReelStill() {
        playingReel();
        try (ActivityController<Activity> controller = screen()) {
            openOver(controller.get());
            LongPressButtons.Overlay second = openOver(controller.get());
            ShadowLooper.idleMainLooper();
            assertEquals("the first set closes without playing it", Arrays.asList("pause", "sheet closed"), ran);
            second.performClick();
            assertEquals(Arrays.asList("pause", "sheet closed", "sheet closed", "resume"), ran);
        }
    }

    /**
     * Where the patch couldn't fill the controller's calls, the buttons ask the stubs as they ship, which tell
     * of no player, so the reel is left as Instagram has it and nothing is reported broken.
     */
    @Test
    public void withTheStubsAsTheyShipTheReelIsLeftAlone() {
        LongPressButtons.reelForTests(null);
        Object instagrams = new Object();
        ReelTapAndVolume.resuming(instagrams);
        try (ActivityController<Activity> controller = screen()) {
            assertSame(instagrams, ReelTapAndVolume.controller());
            LongPressButtons.Overlay overlay = openOver(controller.get());
            ReelTapAndVolume.resuming(instagrams);
            ShadowLooper.idleMainLooper();
            overlay.performClick();
            assertEquals(Arrays.asList("sheet closed"), ran);
            assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains("long press"));
        }
    }

    /** Paused HushGram keeps Instagram's sheet: no buttons, and the reel is left to Instagram, starts included. */
    @Test
    public void pausedHushGramLeavesTheReelToInstagram() {
        FakeReel reel = playingReel();
        Settings.REEL_LONG_PRESS_BUTTONS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try (ActivityController<Activity> controller = screen()) {
            assertFalse("Instagram's sheet", LongPressButtons.show(new Object(), controller.get()));
            assertNull(LongPressButtons.showing());
            ReelTapAndVolume.resuming(reel.controller);
            idle(LongPressButtons.HOLD_AGAIN_LOOK_MS * 2);
            assertTrue(ran.toString(), ran.isEmpty());
            assertEquals(1, reel.playing);
        }
    }

    // ------------------------------------------------------------------ sliding onto a button (#1061)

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

    /**
     * The finger that long pressed stays down, slides onto a button and lifts there: the button is marked while the
     * finger is on it, and the lift runs its row and closes the buttons, once.
     */
    @Test
    public void slidingOntoAButtonAndLiftingRunsIt() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            long down = SystemClock.uptimeMillis();
            finger(activity, down, MotionEvent.ACTION_DOWN, 160, 400);
            LongPressButtons.Overlay overlay = open(activity, 160, 400);
            View captions = overlay.buttonViews().get(0);
            float[] on = middle(captions);
            finger(activity, down, MotionEvent.ACTION_MOVE, on[0], on[1]);
            assertTrue("marked under the finger", captions.isPressed());
            assertFalse(overlay.buttonViews().get(2).isPressed());
            assertTrue("nothing runs before the lift", ran.isEmpty());

            finger(activity, down, MotionEvent.ACTION_UP, on[0], on[1]);
            ShadowLooper.idleMainLooper();
            assertEquals(Arrays.asList("captions"), ran);
            assertEquals("closed once", 1, closed);
            assertNull(LongPressButtons.showing());
        }
    }

    /** Sliding over one button onto another marks only the one under the finger, and the lift runs that one. */
    @Test
    public void theLiftRunsTheButtonTheFingerEndsOn() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            long down = SystemClock.uptimeMillis();
            finger(activity, down, MotionEvent.ACTION_DOWN, 160, 400);
            LongPressButtons.Overlay overlay = open(activity, 160, 400);
            View captions = overlay.buttonViews().get(0);
            View autoScroll = overlay.buttonViews().get(2);
            float[] first = middle(captions);
            float[] last = middle(autoScroll);
            finger(activity, down, MotionEvent.ACTION_MOVE, first[0], first[1]);
            finger(activity, down, MotionEvent.ACTION_MOVE, last[0], last[1]);
            assertFalse("left behind", captions.isPressed());
            assertTrue(autoScroll.isPressed());
            finger(activity, down, MotionEvent.ACTION_UP, last[0], last[1]);
            ShadowLooper.idleMainLooper();
            assertEquals(Arrays.asList("auto scroll"), ran);
            assertEquals(1, closed);
        }
    }

    /** Sliding off the buttons and lifting runs nothing and closes them. */
    @Test
    public void liftingOffTheButtonsAfterASlideRunsNothingAndCloses() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            long down = SystemClock.uptimeMillis();
            finger(activity, down, MotionEvent.ACTION_DOWN, 160, 400);
            LongPressButtons.Overlay overlay = open(activity, 160, 400);
            float[] on = middle(overlay.buttonViews().get(0));
            finger(activity, down, MotionEvent.ACTION_MOVE, on[0], on[1]);
            float offX = 160;
            float offY = overlay.getHeight() - 4;
            for (View button : overlay.buttonViews()) {
                float[] at = middle(button);
                assertTrue(button + " is away from where the finger lifts",
                        Math.abs(at[0] - offX) > button.getWidth() / 2f || Math.abs(at[1] - offY) > button.getHeight() / 2f);
            }
            finger(activity, down, MotionEvent.ACTION_MOVE, offX, offY);
            assertFalse("unmarked off the buttons", overlay.buttonViews().get(0).isPressed());
            finger(activity, down, MotionEvent.ACTION_UP, offX, offY);
            ShadowLooper.idleMainLooper();
            assertTrue("no row ran", ran.isEmpty());
            assertEquals("closed once", 1, closed);
            assertNull(LongPressButtons.showing());
        }
    }

    /** A long press lifted where it went down, with no slide, leaves the buttons up for a tap, as before. */
    @Test
    public void liftingWithoutASlideKeepsTheButtonsForATap() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            long down = SystemClock.uptimeMillis();
            finger(activity, down, MotionEvent.ACTION_DOWN, 160, 400);
            LongPressButtons.Overlay overlay = open(activity, 160, 400);
            finger(activity, down, MotionEvent.ACTION_MOVE, 161, 401);
            finger(activity, down, MotionEvent.ACTION_UP, 161, 401);
            ShadowLooper.idleMainLooper();
            assertSame(overlay, LongPressButtons.showing());
            assertEquals(0, closed);
            assertTrue(ran.isEmpty());

            overlay.buttonViews().get(0).performClick();
            assertEquals(Arrays.asList("captions"), ran);
            assertEquals(1, closed);
        }
    }

    /** Sliding onto Speed and lifting shows its choices; a slide onto one of them and a lift picks it. */
    @Test
    public void slidingPicksASpeedChoice() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            long down = SystemClock.uptimeMillis();
            finger(activity, down, MotionEvent.ACTION_DOWN, 160, 400);
            LongPressButtons.Overlay overlay = open(activity, 160, 400);
            float[] speed = middle(overlay.buttonViews().get(1));
            finger(activity, down, MotionEvent.ACTION_MOVE, speed[0], speed[1]);
            finger(activity, down, MotionEvent.ACTION_UP, speed[0], speed[1]);
            ShadowLooper.idleMainLooper();
            ViewGroup choices = (ViewGroup) overlay.choices();
            assertNotNull("the choices show", choices);
            assertEquals("still open", 0, closed);
            choices.getChildAt(2).performClick();
            assertEquals(Arrays.asList("speed 2"), ran);
            assertEquals(1, closed);
        }
    }

    /**
     * Once the finger slides, Instagram's views under the buttons get a cancel for it and none of its later moves, so
     * the reels under them don't scroll with it.
     */
    @Test
    public void theSlideIsTakenFromTheReelUnderTheButtons() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            List<Integer> seen = new ArrayList<>();
            View reelView = new View(activity);
            reelView.setOnTouchListener((view, event) -> {
                seen.add(event.getActionMasked());
                return true;
            });
            activity.setContentView(reelView);
            ShadowLooper.idleMainLooper();
            long down = SystemClock.uptimeMillis();
            finger(activity, down, MotionEvent.ACTION_DOWN, 160, 400);
            LongPressButtons.Overlay overlay = open(activity, 160, 400);
            finger(activity, down, MotionEvent.ACTION_MOVE, 161, 401);
            assertEquals("a move inside the slop still goes to the reel",
                    Arrays.asList(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE), seen);
            float[] on = middle(overlay.buttonViews().get(0));
            finger(activity, down, MotionEvent.ACTION_MOVE, on[0], on[1]);
            finger(activity, down, MotionEvent.ACTION_UP, on[0], on[1]);
            ShadowLooper.idleMainLooper();
            assertEquals(Arrays.asList(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL), seen);
            assertEquals(Arrays.asList("captions"), ran);
        }
    }

    /** A second finger ends the slide: the lift runs nothing and the buttons stay for a tap. */
    @Test
    public void aSecondFingerEndsTheSlide() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            long down = SystemClock.uptimeMillis();
            finger(activity, down, MotionEvent.ACTION_DOWN, 160, 400);
            LongPressButtons.Overlay overlay = open(activity, 160, 400);
            float[] on = middle(overlay.buttonViews().get(0));
            finger(activity, down, MotionEvent.ACTION_MOVE, on[0], on[1]);
            finger(activity, down, MotionEvent.ACTION_CANCEL, on[0], on[1]);
            assertFalse(overlay.buttonViews().get(0).isPressed());
            finger(activity, down, MotionEvent.ACTION_UP, on[0], on[1]);
            ShadowLooper.idleMainLooper();
            assertTrue(ran.isEmpty());
            assertSame(overlay, LongPressButtons.showing());
        }
    }

    /**
     * After the long press lifted, a new finger's tap on a button runs it once, the way a tap always did, and a new
     * finger's slide from off the buttons onto one is no pick.
     */
    @Test
    public void aNewFingerAfterTheLiftTapsAsBefore() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            long first = SystemClock.uptimeMillis();
            finger(activity, first, MotionEvent.ACTION_DOWN, 160, 400);
            LongPressButtons.Overlay overlay = open(activity, 160, 400);
            finger(activity, first, MotionEvent.ACTION_UP, 160, 400);
            float[] on = middle(overlay.buttonViews().get(2));
            long second = SystemClock.uptimeMillis();
            finger(activity, second, MotionEvent.ACTION_DOWN, on[0], on[1]);
            finger(activity, second, MotionEvent.ACTION_MOVE, on[0] + 1, on[1] + 1);
            finger(activity, second, MotionEvent.ACTION_UP, on[0] + 1, on[1] + 1);
            ShadowLooper.idleMainLooper();
            assertEquals("run once", Arrays.asList("auto scroll"), ran);
            assertEquals(1, closed);
        }
    }

    /** With the buttons up and no finger down, a new finger that goes down off them and slides onto one picks nothing. */
    @Test
    public void aNewFingersSlideIsNoPick() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            long first = SystemClock.uptimeMillis();
            finger(activity, first, MotionEvent.ACTION_DOWN, 160, 400);
            LongPressButtons.Overlay overlay = open(activity, 160, 400);
            finger(activity, first, MotionEvent.ACTION_UP, 160, 400);
            float[] on = middle(overlay.buttonViews().get(0));
            long second = SystemClock.uptimeMillis();
            MotionEvent press = MotionEvent.obtain(second, second, MotionEvent.ACTION_DOWN, 20, 20, 0);
            ReelTapAndVolume.touch(activity, press);
            press.recycle();
            MotionEvent move = MotionEvent.obtain(second, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, on[0], on[1], 0);
            ReelTapAndVolume.touch(activity, move);
            move.recycle();
            assertFalse("a new finger marks nothing", overlay.buttonViews().get(0).isPressed());
            MotionEvent lift = MotionEvent.obtain(second, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, on[0], on[1], 0);
            ReelTapAndVolume.touch(activity, lift);
            lift.recycle();
            ShadowLooper.idleMainLooper();
            assertTrue(ran.isEmpty());
            assertSame(overlay, LongPressButtons.showing());
        }
    }

    // ------------------------------------------------------------------ Instagram's pause and mute icons (#1061)

    /**
     * Instagram's pause and mute icons, there when the buttons come up or put up after, draw nothing while the buttons
     * show, and draw as before once they close.
     */
    @Test
    public void instagramsPauseAndMuteIconsHideWhileTheButtonsShow() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            FrameLayout reel = new FrameLayout(activity);
            View icons = new View(activity);
            icons.setId(View.generateViewId());
            View pause = new View(activity);
            pause.setId(View.generateViewId());
            View other = new View(activity);
            other.setId(View.generateViewId());
            reel.addView(icons, new FrameLayout.LayoutParams(100, 100));
            reel.addView(other, new FrameLayout.LayoutParams(100, 100));
            activity.setContentView(reel);
            LongPressButtons.iconIdForTests(activity, LongPressButtons.PAUSE_AND_MUTE, icons.getId());
            LongPressButtons.iconIdForTests(activity, LongPressButtons.PAUSE_ICON, pause.getId());
            LongPressButtons.iconIdForTests(activity, LongPressButtons.MUTE_ICON, 0);
            Rect kept = new Rect(1, 2, 3, 4);
            other.setClipBounds(kept);

            LongPressButtons.Overlay overlay = open(activity, 160, 400);
            assertEquals("the icons draw nothing", new Rect(), icons.getClipBounds());
            assertEquals("other views are left alone", kept, other.getClipBounds());

            // Instagram puts its pause icon up after the pause the buttons make.
            reel.addView(pause, new FrameLayout.LayoutParams(100, 100));
            activity.getWindow().getDecorView().getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(new Rect(), pause.getClipBounds());

            overlay.performClick();
            assertNull("the icons draw again", icons.getClipBounds());
            assertNull(pause.getClipBounds());
            assertEquals(kept, other.getClipBounds());
            reel.removeView(pause);
            reel.addView(pause);
            activity.getWindow().getDecorView().getViewTreeObserver().dispatchOnPreDraw();
            assertNull("nothing is hidden once they close", pause.getClipBounds());
        }
    }

    /** Sliding onto a button scales it to MARKED_SCALE, dims neighbors, and restores all on cancel. */
    @Test
    public void slidingDimsNeighborsAndRestoresOnCancel() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            long down = SystemClock.uptimeMillis();
            finger(activity, down, MotionEvent.ACTION_DOWN, 160, 400);
            LongPressButtons.Overlay overlay = open(activity, 160, 400);
            View first = overlay.buttonViews().get(0);
            View second = overlay.buttonViews().get(1);
            float[] onFirst = middle(first);
            finger(activity, down, MotionEvent.ACTION_MOVE, onFirst[0], onFirst[1]);

            assertEquals(LongPressButtons.MARKED_SCALE, first.getScaleX(), 0.01f);
            assertEquals(1f, first.getAlpha(), 0.01f);
            assertEquals(LongPressButtons.UNMARKED_ALPHA, second.getAlpha(), 0.01f);

            finger(activity, down, MotionEvent.ACTION_CANCEL, onFirst[0], onFirst[1]);
            assertEquals(1f, first.getScaleX(), 0.01f);
            assertEquals(1f, second.getAlpha(), 0.01f);
        }
    }

    /** Hovering on Speed while sliding opens its choices automatically; dragging to another button hides them. */
    @Test
    public void hoveringOnSpeedOpensChoicesAndDraggingAwayHidesThem() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            long down = SystemClock.uptimeMillis();
            finger(activity, down, MotionEvent.ACTION_DOWN, 160, 400);
            LongPressButtons.Overlay overlay = open(activity, 160, 400);
            float[] speed = middle(overlay.buttonViews().get(1));
            finger(activity, down, MotionEvent.ACTION_MOVE, speed[0], speed[1]);
            assertNull("not opened immediately", overlay.choices());

            ShadowLooper.idleMainLooper(LongPressButtons.SPEED_HOVER_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
            assertNotNull("opened after hovering", overlay.choices());

            float[] captions = middle(overlay.buttonViews().get(0));
            finger(activity, down, MotionEvent.ACTION_MOVE, captions[0], captions[1]);
            assertNull("hidden when sliding onto another button", overlay.choices());
        }
    }

    /** Radial hit-testing picks the closest button disc center inside the radius and null outside. */
    @Test
    public void nearestWithinRadiusFindsClosestButtonDisc() {
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            View a = new View(activity);
            a.layout(0, 0, 40, 40);
            View b = new View(activity);
            b.layout(100, 0, 140, 40);
            List<View> buttons = Arrays.asList(a, b);

            assertSame(a, LongPressButtons.Overlay.nearestWithinRadius(buttons, 50f, 20f, 48f));
            assertSame(b, LongPressButtons.Overlay.nearestWithinRadius(buttons, 90f, 20f, 48f));
            assertNull(LongPressButtons.Overlay.nearestWithinRadius(buttons, 200f, 200f, 48f));
        }
    }

    private static float centerY(View view) {
        return topOnScreen(view) + view.getHeight() / 2f;
    }

    private static int topOnScreen(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return at[1];
    }

    /** The callback a Back on [activity]'s window goes to now. */
    private static Object topCallback(Activity activity) {
        Object root = ReflectionHelpers.callInstanceMethod(activity.getWindow().getDecorView(), "getViewRootImpl");
        Object dispatcher = ReflectionHelpers.callInstanceMethod(root, "getOnBackInvokedDispatcher");
        return ReflectionHelpers.callInstanceMethod(dispatcher, "getTopCallback");
    }
}
