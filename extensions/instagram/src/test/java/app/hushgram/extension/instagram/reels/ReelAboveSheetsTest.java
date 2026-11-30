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
import android.content.ContextWrapper;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Keep the reel above other sheets (#939): a reel's Likes and plays list, More menu and Share sheet
 * get the comments' media-pinned set up, with the listener and tap handler of the clips viewer whose
 * buttons the hide, the More helper or the share opener hand over, and the Share sheet takes its
 * bottom sheet route for it. Off, paused, unpatched or failing, every sheet is Instagram's.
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
        final Object helper = new Object();
        final Object menu = new Object();
        final Object opener = new Object();
        final Object shareSheet = new Object();
        /** The listener the builder already has. */
        Object own;
        /** Whether the viewer's helper has its listener. */
        boolean listening = true;
        RuntimeException failure;
        RuntimeException readFailure;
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
            return pinner == this.pinner && listening ? listener : null;
        }

        @Override
        public Object tap(Object pinner) {
            return pinner == this.pinner ? tap : null;
        }

        @Override
        public Object builder(Object sheet) {
            return sheet == likesSheet || sheet == shareSheet ? builder : null;
        }

        @Override
        public Object moreChrome(Object helper) {
            return helper == this.helper ? chrome : null;
        }

        @Override
        public Object moreBuilder(Object menu) {
            return menu == this.menu ? builder : null;
        }

        @Override
        public Object shareChrome(Object opener) {
            if (readFailure != null) throw readFailure;
            return opener == this.opener ? chrome : null;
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

    private void openMore() {
        ReelAboveSheets.moreOpening(pins.menu, activity, pins.helper);
    }

    /** The share opener's run: its first instruction, the route check on Instagram's [answer], and the show when the route is the bottom sheet's. */
    private int openShare(int answer) {
        ReelAboveSheets.shareStarting(pins.opener);
        int route = ReelAboveSheets.shareRoute(answer);
        if (route != 0) ReelAboveSheets.shareOpening(pins.shareSheet, activity);
        return route;
    }

    private List<Object> viewersSetUp() {
        return List.of(pins.builder, pins.tap, pins.listener);
    }

    @Test
    public void likesAndPlaysOpensUnderTheReelLikeTheComments() {
        openLikes(pins.likesList);
        assertEquals(List.of("pin " + ReelAboveSheets.HEIGHT), pins.calls);
        assertEquals("the builder gets the viewer's tap handler and listener", viewersSetUp(), pins.handed);
        assertEquals("the comments' height", 0.6f, ReelAboveSheets.HEIGHT, 0f);
        String line = statusLine();
        assertNotNull(line);
        assertTrue(line, line.contains(ReelAboveSheets.LIKES + " 1"));
    }

    @Test
    public void theMoreMenuOpensUnderTheReelWithTheHelpersViewer() {
        openMore();
        assertEquals(List.of("pin " + ReelAboveSheets.HEIGHT), pins.calls);
        assertEquals("the menu's builder gets the viewer's tap handler and listener", viewersSetUp(), pins.handed);
        String line = statusLine();
        assertNotNull(line);
        assertTrue(line, line.contains(ReelAboveSheets.MORE + " 1"));
    }

    @Test
    public void aMoreMenuWithItsOwnListenerKeepsItAndTheViewersGoesOnTheContainer() {
        pins.own = new Object();
        ReelAboveSheets.moreOpening(pins.menu, new ContextWrapper(new ContextWrapper(activity)), pins.helper);
        assertEquals(List.of("pin " + ReelAboveSheets.HEIGHT, "add"), pins.calls);
        assertEquals("the menu's own listener stays, and the viewer's goes on the container of the activity the context wraps",
                Arrays.asList(pins.builder, pins.tap, null, activity, pins.listener), pins.handed);
    }

    @Test
    public void aMoreMenuWithItsOwnListenerAndNoActivityStaysAsItIs() {
        pins.own = new Object();
        ReelAboveSheets.moreOpening(pins.menu, activity.getApplicationContext(), pins.helper);
        ReelAboveSheets.moreOpening(pins.menu, null, pins.helper);
        assertTrue("no container to put the viewer's listener on", pins.calls.isEmpty());

        pins.own = null;
        ReelAboveSheets.moreOpening(pins.menu, activity.getApplicationContext(), pins.helper);
        assertEquals("with no listener of its own the menu needs no activity", viewersSetUp(), pins.handed);
    }

    @Test
    public void theShareSheetTakesTheBottomSheetRouteAndOpensUnderTheReel() {
        assertEquals("the bottom sheet's route", 1, openShare(0));
        assertEquals(List.of("pin " + ReelAboveSheets.HEIGHT), pins.calls);
        assertEquals("the share sheet's builder gets the viewer's tap handler and listener", viewersSetUp(), pins.handed);
        String line = statusLine();
        assertNotNull(line);
        assertTrue(line, line.contains(ReelAboveSheets.SHARE + " 1"));

        assertEquals("Instagram's own choice of the bottom sheet", 1, openShare(1));
        assertEquals("opens under the reel too", 2, pins.calls.size());
    }

    @Test
    public void aShareOpenerWhoseViewerCantPinKeepsInstagramsRoute() {
        assertEquals("no opener seen", 0, ReelAboveSheets.shareRoute(0));
        ReelAboveSheets.shareStarting(null);
        assertEquals("a null opener", 0, ReelAboveSheets.shareRoute(0));
        ReelAboveSheets.shareStarting(new Object());
        assertEquals("an opener with no viewer buttons", 0, ReelAboveSheets.shareRoute(0));
        pins.listening = false;
        assertEquals("a viewer with no sheet listener", 0, openShare(0));
        assertEquals("still Instagram's choice", 1, openShare(1));
        assertTrue(pins.calls.isEmpty());
    }

    @Test
    public void theShareOpenerIsUsedOnceAndOnlyByItsOwnShow() {
        ReelAboveSheets.shareOpening(pins.shareSheet, activity);
        assertTrue("no opener seen", pins.calls.isEmpty());
        openShare(0);
        ReelAboveSheets.shareOpening(pins.shareSheet, activity);
        assertEquals("the second show has no opener", 1, pins.calls.size());
    }

    @Test
    public void anotherListThePresenterShowsStaysAsItIs() {
        openLikes(new Object());
        assertTrue(pins.calls.isEmpty());
    }

    @Test
    public void aLikesSheetWithNoHideRightBeforeItStaysAsItIs() {
        ReelAboveSheets.likesOpening(pins.likesSheet, activity, pins.likesList);
        assertTrue("no hide", pins.calls.isEmpty());

        ReelAboveSheets.chromeHiding(pins.chrome);
        ShadowLooper.idleMainLooper(ReelAboveSheets.CHROME_MS + 50L, TimeUnit.MILLISECONDS);
        ReelAboveSheets.likesOpening(pins.likesSheet, activity, pins.likesList);
        assertTrue("a hide too long ago", pins.calls.isEmpty());

        openLikes(pins.likesList);
        ReelAboveSheets.likesOpening(pins.likesSheet, activity, pins.likesList);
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
        ReelAboveSheets.moreOpening(new Object(), activity, pins.helper);
        assertTrue("a menu with no builder", pins.calls.isEmpty());
        ReelAboveSheets.moreOpening(pins.menu, activity, new Object());
        assertTrue("a helper with no viewer buttons", pins.calls.isEmpty());
        ReelAboveSheets.shareStarting(pins.opener);
        ReelAboveSheets.shareOpening(new Object(), activity);
        assertTrue("a share sheet with no builder", pins.calls.isEmpty());

        ReelAboveSheets.chromeHiding(null);
        ReelAboveSheets.likesOpening(pins.likesSheet, activity, pins.likesList);
        ReelAboveSheets.chromeHiding(pins.chrome);
        ReelAboveSheets.likesOpening(null, activity, pins.likesList);
        ReelAboveSheets.chromeHiding(pins.chrome);
        ReelAboveSheets.likesOpening(pins.likesSheet, null, pins.likesList);
        ReelAboveSheets.chromeHiding(pins.chrome);
        ReelAboveSheets.likesOpening(pins.likesSheet, activity, null);
        ReelAboveSheets.moreOpening(null, activity, pins.helper);
        ReelAboveSheets.moreOpening(pins.menu, activity, null);
        ReelAboveSheets.shareStarting(pins.opener);
        ReelAboveSheets.shareOpening(null, activity);
        ReelAboveSheets.shareStarting(pins.opener);
        ReelAboveSheets.shareOpening(pins.shareSheet, null);
        assertTrue("nulls", pins.calls.isEmpty());
        assertTrue(HookStatus.missing(FamilyNames.REEL_ABOVE_COMMENTS).isEmpty());
    }

    @Test
    public void offEverySheetIsInstagrams() {
        assertFalse("the switch starts off", Settings.REEL_ABOVE_SHEETS.defaultValue);
        Settings.REEL_ABOVE_SHEETS.save(false);
        openLikes(pins.likesList);
        openMore();
        assertEquals(0, openShare(0));
        assertEquals(1, openShare(1));
        assertTrue(pins.calls.isEmpty());
    }

    @Test
    public void pausedEverySheetIsInstagrams() {
        for (HushgramPause.Reason reason : new HushgramPause.Reason[] {
                HushgramPause.Reason.SWITCH, HushgramPause.Reason.CRASH_LOOP}) {
            PauseForTests.pause(reason);
            openLikes(pins.likesList);
            openMore();
            assertEquals(reason.name(), 0, openShare(0));
            assertEquals(reason.name(), 1, openShare(1));
            assertTrue(reason.name(), pins.calls.isEmpty());
            PauseForTests.resume();
        }
        openLikes(pins.likesList);
        openMore();
        openShare(0);
        assertEquals(3, pins.calls.size());
    }

    @Test
    public void unpatchedStubsLeaveEverySheetAsItIs() {
        ReelAboveSheets.forget();
        openLikes(pins.likesList);
        openMore();
        assertEquals("no route change", 0, openShare(0));
        openShare(1);
        assertTrue(pins.calls.isEmpty());
        assertTrue(HookStatus.missing(FamilyNames.REEL_ABOVE_COMMENTS).isEmpty());
    }

    @Test
    public void aFailureIsReportedAndTheSheetIsInstagrams() {
        pins.failure = new IllegalStateException("the builder failed");
        openLikes(pins.likesList);
        openMore();
        openShare(0);
        pins.readFailure = new IllegalStateException("the opener failed");
        assertEquals("the route stays Instagram's", 0, openShare(0));
        List<String> missing = HookStatus.missing(FamilyNames.REEL_ABOVE_COMMENTS);
        assertEquals(missing.toString(), 4, missing.size());
        String[] hooks = {"likes sheet", "more menu", "share sheet", "share route"};
        for (int at = 0; at < hooks.length; at++) {
            assertTrue(missing.toString(), missing.get(at).startsWith("a working '" + hooks[at] + "' hook (it threw "));
        }
        assertTrue(pins.calls.isEmpty());
    }
}
