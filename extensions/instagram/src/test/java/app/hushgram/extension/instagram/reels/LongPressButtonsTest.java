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
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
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
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        LongPressButtons.forget();
    }

    @After
    public void restore() {
        LongPressButtons.forget();
        Settings.REEL_LONG_PRESS_BUTTONS.resetToDefault();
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

    /** Where Instagram takes Back through callbacks, one over Instagram's own closes them, and it's let go after. */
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
        try (ActivityController<Activity> controller = screen()) {
            Activity activity = controller.get();
            Object before = topCallback(activity);
            LongPressButtons.Overlay overlay = open(activity, 160, 400);
            Object top = topCallback(activity);
            assertNotSame("over Instagram's own", before, top);
            ((android.window.OnBackInvokedCallback) top).onBackInvoked();
            assertTrue(ran.isEmpty());
            assertEquals(1, closed);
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

    /** With the stubs as the patch finds them, the rows can't be read, so there are no buttons and the sheet stays. */
    @Test
    public void anUnreadSheetHasNoButtons() {
        assertNull(LongPressButtons.buttons(new Object(), RuntimeEnvironment.getApplication()));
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
