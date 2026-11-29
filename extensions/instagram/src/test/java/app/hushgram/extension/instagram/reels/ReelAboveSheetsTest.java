/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Keep the reel above other sheets (#939): a reel's Likes and plays list and More menu get the
 * comments' media-pinned set up, with the listener and tap handler of the viewer that hid its
 * buttons for them, and the Share sheet's own checks for its media-pinned mode pass. Off, paused,
 * unpatched or failing, every sheet is Instagram's.
 */
@RunWith(RobolectricTestRunner.class)
public class ReelAboveSheetsTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** Stands in for Instagram's sheets and clips viewer, and writes down what's set on a builder. */
    private static final class FakePins implements ReelAboveSheets.Pins {
        final Object chrome = new Object();
        final Object viewer = new Object();
        final Object pinner = new Object();
        final Object listener = new Object();
        final Object tap = new Object();
        final Object builder = new Object();
        final Object likesSheet = new Object();
        final Object likesList = new Object();
        final Object menu = new Object();
        final Object menuSheet = new Object();
        /** The listener the builder already has, as the More menu's does. */
        Object own;
        RuntimeException failure;
        final List<String> calls = new ArrayList<>();
        final List<Object> handed = new ArrayList<>();

        @Override
        public Object viewer(Object chrome) {
            return chrome == this.chrome ? viewer : null;
        }

        @Override
        public Object pinner(Object viewer) {
            return viewer == this.viewer ? pinner : null;
        }

        @Override
        public Object listener(Object pinner) {
            return pinner == this.pinner ? listener : null;
        }

        @Override
        public Object tap(Object pinner) {
            return pinner == this.pinner ? tap : null;
        }

        @Override
        public Object builder(Object sheet) {
            return sheet == likesSheet || sheet == menuSheet ? builder : null;
        }

        @Override
        public Object built(Object menu) {
            return menu == this.menu ? menuSheet : null;
        }

        @Override
        public Object listenerIn(Object builder) {
            return builder == this.builder ? own : null;
        }

        @Override
        public void pin(Object builder, Object tap, Object listener, float height) {
            if (failure != null) throw failure;
            calls.add("pin " + height);
            handed.add(builder);
            handed.add(tap);
            handed.add(listener);
        }

        @Override
        public void add(Object activity, Object listener) {
            calls.add("add");
            handed.add(activity);
            handed.add(listener);
        }

        @Override
        public boolean likes(Object fragment) {
            return fragment == likesList;
        }
    }

    private FakePins pins;
    private Activity activity;

    @Before
    public void start() {
        ReelAboveSheets.forget();
        pins = new FakePins();
        ReelAboveSheets.access = pins;
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        HookStatus.clear();
        Settings.REEL_ABOVE_SHEETS.save(true);
    }

    @After
    public void restore() {
        PauseForTests.resume();
        Settings.REEL_ABOVE_SHEETS.resetToDefault();
        ReelAboveSheets.forget();
        HookStatus.clear();
    }

    private static String statusLine() {
        for (String line : HookStatus.report()) {
            if (line.startsWith(FamilyNames.REEL_ABOVE_COMMENTS + ":")) return line;
        }
        return null;
    }

    private void openLikes(Object fragment) {
        ReelAboveSheets.chromeHiding(pins.chrome);
        ReelAboveSheets.likesOpening(pins.likesSheet, activity, fragment);
    }

    private void openMenu() {
        ReelAboveSheets.chromeHiding(pins.chrome);
        ReelAboveSheets.optionsOpening(pins.menu, activity);
    }

    @Test
    public void likesAndPlaysOpensUnderTheReelLikeTheComments() {
        openLikes(pins.likesList);
        assertEquals(List.of("pin " + ReelAboveSheets.HEIGHT), pins.calls);
        assertEquals("the builder gets the viewer's tap handler and listener",
                List.of(pins.builder, pins.tap, pins.listener), pins.handed);
        assertEquals("the comments' height", 0.6f, ReelAboveSheets.HEIGHT, 0f);
        String line = statusLine();
        assertNotNull(line);
        assertTrue(line, line.contains(ReelAboveSheets.LIKES + " 1"));
    }

    @Test
    public void theMoreMenuKeepsItsListenerAndTheViewersGoesOnTheContainer() {
        pins.own = new Object();
        openMenu();
        assertEquals(List.of("pin " + ReelAboveSheets.HEIGHT, "add"), pins.calls);
        List<Object> expected = new ArrayList<>();
        expected.add(pins.builder);
        expected.add(pins.tap);
        expected.add(null);
        expected.add(activity);
        expected.add(pins.listener);
        assertEquals("the menu's own listener stays, and the viewer's goes on the activity's container", expected, pins.handed);
        String line = statusLine();
        assertTrue(line, line.contains(ReelAboveSheets.OPTIONS + " 1"));
    }

    @Test
    public void aMoreMenuWithNoListenerGetsTheViewers() {
        openMenu();
        assertEquals(List.of("pin " + ReelAboveSheets.HEIGHT), pins.calls);
        assertEquals(List.of(pins.builder, pins.tap, pins.listener), pins.handed);
    }

    @Test
    public void anotherListThePresenterShowsStaysAsItIs() {
        openLikes(new Object());
        assertTrue(pins.calls.isEmpty());
    }

    @Test
    public void aSheetWithNoHideRightBeforeItStaysAsItIs() {
        ReelAboveSheets.likesOpening(pins.likesSheet, activity, pins.likesList);
        ReelAboveSheets.optionsOpening(pins.menu, activity);
        assertTrue("no hide", pins.calls.isEmpty());

        ReelAboveSheets.chromeHiding(pins.chrome);
        ShadowLooper.idleMainLooper(ReelAboveSheets.CHROME_MS + 50L, TimeUnit.MILLISECONDS);
        ReelAboveSheets.likesOpening(pins.likesSheet, activity, pins.likesList);
        assertTrue("a hide too long ago", pins.calls.isEmpty());

        openLikes(pins.likesList);
        ReelAboveSheets.likesOpening(pins.likesSheet, activity, pins.likesList);
        ReelAboveSheets.optionsOpening(pins.menu, activity);
        assertEquals("a hide is used once", 1, pins.calls.size());
    }

    @Test
    public void whatIsntThereLeavesTheSheetAsItIs() {
        ReelAboveSheets.chromeHiding(new Object());
        ReelAboveSheets.likesOpening(pins.likesSheet, activity, pins.likesList);
        assertTrue("buttons of no viewer", pins.calls.isEmpty());
        ReelAboveSheets.chromeHiding(pins.chrome);
        ReelAboveSheets.likesOpening(new Object(), activity, pins.likesList);
        assertTrue("a sheet with no builder", pins.calls.isEmpty());
        ReelAboveSheets.chromeHiding(pins.chrome);
        ReelAboveSheets.optionsOpening(new Object(), activity);
        assertTrue("a menu with no sheet", pins.calls.isEmpty());
        ReelAboveSheets.chromeHiding(null);
        ReelAboveSheets.likesOpening(pins.likesSheet, activity, pins.likesList);
        ReelAboveSheets.chromeHiding(pins.chrome);
        ReelAboveSheets.likesOpening(null, activity, pins.likesList);
        ReelAboveSheets.chromeHiding(pins.chrome);
        ReelAboveSheets.likesOpening(pins.likesSheet, null, pins.likesList);
        ReelAboveSheets.chromeHiding(pins.chrome);
        ReelAboveSheets.likesOpening(pins.likesSheet, activity, null);
        ReelAboveSheets.chromeHiding(pins.chrome);
        ReelAboveSheets.optionsOpening(null, activity);
        ReelAboveSheets.chromeHiding(pins.chrome);
        ReelAboveSheets.optionsOpening(pins.menu, null);
        assertTrue("nulls", pins.calls.isEmpty());
        assertTrue(HookStatus.missing(FamilyNames.REEL_ABOVE_COMMENTS).isEmpty());
    }

    @Test
    public void theShareSheetsOwnChecksPassWhileOn() {
        assertEquals(1, ReelAboveSheets.shareGate(0));
        assertEquals(1, ReelAboveSheets.shareGate(1));
        String line = statusLine();
        assertTrue(line, line.contains(ReelAboveSheets.SHARE + " 1"));
    }

    @Test
    public void offEverySheetIsInstagrams() {
        assertFalse("the switch starts off", Settings.REEL_ABOVE_SHEETS.defaultValue);
        Settings.REEL_ABOVE_SHEETS.save(false);
        openLikes(pins.likesList);
        openMenu();
        assertTrue(pins.calls.isEmpty());
        assertEquals(0, ReelAboveSheets.shareGate(0));
        assertEquals(1, ReelAboveSheets.shareGate(1));
    }

    @Test
    public void pausedEverySheetIsInstagrams() {
        for (HushgramPause.Reason reason : new HushgramPause.Reason[] {
                HushgramPause.Reason.SWITCH, HushgramPause.Reason.CRASH_LOOP}) {
            PauseForTests.pause(reason);
            openLikes(pins.likesList);
            openMenu();
            assertTrue(reason.name(), pins.calls.isEmpty());
            assertEquals(reason.name(), 0, ReelAboveSheets.shareGate(0));
            PauseForTests.resume();
        }
        openLikes(pins.likesList);
        assertEquals(1, pins.calls.size());
    }

    @Test
    public void unpatchedStubsLeaveEverySheetAsItIs() {
        ReelAboveSheets.forget();
        ReelAboveSheets.chromeHiding(pins.chrome);
        ReelAboveSheets.likesOpening(pins.likesSheet, activity, pins.likesList);
        ReelAboveSheets.chromeHiding(pins.chrome);
        ReelAboveSheets.optionsOpening(pins.menu, activity);
        assertTrue(pins.calls.isEmpty());
        assertTrue(HookStatus.missing(FamilyNames.REEL_ABOVE_COMMENTS).isEmpty());
    }

    @Test
    public void aFailureIsReportedAndTheSheetIsInstagrams() {
        pins.failure = new IllegalStateException("the builder failed");
        openLikes(pins.likesList);
        assertTrue(HookStatus.missing(FamilyNames.REEL_ABOVE_COMMENTS).get(0)
                .startsWith("a working 'likes sheet' hook (it threw "));
        openMenu();
        assertTrue(HookStatus.missing(FamilyNames.REEL_ABOVE_COMMENTS).toString(),
                HookStatus.missing(FamilyNames.REEL_ABOVE_COMMENTS).get(1).startsWith("a working 'More menu' hook (it threw "));
        assertTrue(pins.calls.isEmpty());
    }
}
