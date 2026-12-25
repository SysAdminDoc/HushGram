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
 * bottom sheet route for it. The More menu also opens as a half sheet that drags up to the whole
 * screen, and its listener's pause check is told the reel stays playing. Off, paused, unpatched or
 * failing, every sheet is Instagram's.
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
        RuntimeException capFailure;
        final List<String> calls = new ArrayList<>();
        final List<Object> handed = new ArrayList<>();
        final List<Object> capped = new ArrayList<>();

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
        public void cap(Object builder, float height) {
            if (capFailure != null) throw capFailure;
            calls.add("cap " + height);
            capped.add(builder);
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
        // Opens at the comments' height and can still be dragged up to the whole screen, since the
        // menu's rows don't scroll inside a sheet stopped there and the last ones were out of reach (#1060).
        assertEquals(List.of("pin " + ReelAboveSheets.HEIGHT, "cap 1.0"), pins.calls);
        assertEquals("the menu's builder gets the viewer's tap handler and listener", viewersSetUp(), pins.handed);
        assertEquals("and is sized by the screen, not its rows", List.of(pins.builder), pins.capped);
        String line = statusLine();
        assertNotNull(line);
        assertTrue(line, line.contains(ReelAboveSheets.MORE + " 1"));
    }

    @Test
    public void onlyTheMoreMenuIsCapped() {
        openLikes(pins.likesList);
        openShare(0);
        assertEquals(2, pins.calls.size());
        assertTrue("Likes and plays and Share keep their own sizing", pins.capped.isEmpty());
    }

    @Test
    public void theReelKeepsPlayingAboveAMoreMenuOpenedUnderIt() {
        openMore();
        assertEquals("one past any screen, which the check plays the reel for",
                Integer.MAX_VALUE, ReelAboveSheets.moreSheetTop(pins.helper, 120));
        assertEquals("as the sheet moves", Integer.MAX_VALUE, ReelAboveSheets.moreSheetTop(pins.helper, 0));
        assertEquals("another viewer's helper", 120, ReelAboveSheets.moreSheetTop(new Object(), 120));
        assertEquals("no helper", 120, ReelAboveSheets.moreSheetTop(null, 120));
    }

    /**
     * #1060: the viewer's sheet listener the More menu gets pauses the reel once the menu's sheet is all
     * the way open, which a short menu is as it shows. Right after the menu opens under the reel, a
     * sheet's pause is kept from the reel and every other reason still pauses it.
     */
    @Test
    public void aSheetsPauseRightAfterTheMoreMenuOpensKeepsTheReelPlaying() {
        assertFalse("no menu yet", ReelAboveSheets.morePausing("bottom_sheet"));
        openMore();
        assertTrue("all the way open", ReelAboveSheets.morePausing("bottom_sheet"));
        assertTrue("past the height threshold", ReelAboveSheets.morePausing("bottom_sheet_height_threshold_reached"));
        assertFalse("a tap on the reel", ReelAboveSheets.morePausing("single_tap_paused"));
        assertFalse("the app leaving the screen", ReelAboveSheets.morePausing("fragment_paused"));
        assertFalse("a hide picked from the menu", ReelAboveSheets.morePausing("hide"));
        assertFalse("no reason", ReelAboveSheets.morePausing(null));
        String line = statusLine();
        assertNotNull(line);
        assertTrue(line, line.contains(ReelAboveSheets.KEPT_PLAYING + " 2"));

        ShadowLooper.idleMainLooper(ReelAboveSheets.MORE_PLAYING_MS + 50L, TimeUnit.MILLISECONDS);
        assertFalse("a drag up to the whole screen later pauses it", ReelAboveSheets.morePausing("bottom_sheet"));
    }

    /** #1060: a More menu that didn't open under the reel, and a later one that didn't, leave its pauses to Instagram. */
    @Test
    public void aMoreMenuThatDidntOpenUnderTheReelKeepsItsPauses() {
        ReelAboveSheets.moreOpening(new Object(), activity, pins.helper);
        assertFalse("a menu with no builder", ReelAboveSheets.morePausing("bottom_sheet"));
        openMore();
        ReelAboveSheets.moreOpening(null, activity, pins.helper);
        assertFalse("a menu after the one that opened under the reel", ReelAboveSheets.morePausing("bottom_sheet"));
    }

    @Test
    public void aMoreMenuThatDidntOpenUnderTheReelPausesAsInstagramHasIt() {
        assertEquals("no menu yet", 120, ReelAboveSheets.moreSheetTop(pins.helper, 120));
        ReelAboveSheets.moreOpening(new Object(), activity, pins.helper);
        assertEquals("a menu with no builder", 120, ReelAboveSheets.moreSheetTop(pins.helper, 120));

        openMore();
        pins.listening = false;
        openMore();
        assertEquals("the helper's latest menu didn't pin", 120, ReelAboveSheets.moreSheetTop(pins.helper, 120));

        pins.listening = true;
        openMore();
        ReelAboveSheets.moreOpening(null, activity, pins.helper);
        assertEquals("nor did a menu after it", 120, ReelAboveSheets.moreSheetTop(pins.helper, 120));
    }

    @Test
    public void aMoreMenuOpenedUnderTheReelGrowsNoHigherThanItOpens() {
        assertEquals("no menu yet", 0.9, ReelAboveSheets.moreGrowing(pins.menu, 0.9), 0.0);
        openMore();
        assertEquals("a long menu fitting its rows", ReelAboveSheets.HEIGHT, ReelAboveSheets.moreGrowing(pins.menu, 0.9), 0.0);
        assertEquals("the whole screen", ReelAboveSheets.HEIGHT, ReelAboveSheets.moreGrowing(pins.menu, 1.0), 0.0);
        assertEquals("a short menu keeps its height", 0.4, ReelAboveSheets.moreGrowing(pins.menu, 0.4), 0.0);
        assertEquals("put back to none", 0.0, ReelAboveSheets.moreGrowing(pins.menu, 0.0), 0.0);
        assertEquals("another menu", 0.9, ReelAboveSheets.moreGrowing(new Object(), 0.9), 0.0);
        assertEquals("no menu", 0.9, ReelAboveSheets.moreGrowing(null, 0.9), 0.0);

        ReelAboveSheets.moreOpening(pins.menu, activity, new Object());
        assertEquals("the latest menu didn't open under the reel", 0.9, ReelAboveSheets.moreGrowing(pins.menu, 0.9), 0.0);
    }

    @Test
    public void aMoreMenuWithItsOwnListenerKeepsItAndTheViewersGoesOnTheContainer() {
        pins.own = new Object();
        ReelAboveSheets.moreOpening(pins.menu, new ContextWrapper(new ContextWrapper(activity)), pins.helper);
        assertEquals(List.of("pin " + ReelAboveSheets.HEIGHT, "add", "cap 1.0"), pins.calls);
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

        Settings.REEL_ABOVE_SHEETS.save(true);
        openMore();
        Settings.REEL_ABOVE_SHEETS.save(false);
        assertEquals("a menu opened under the reel before the switch went off", 120, ReelAboveSheets.moreSheetTop(pins.helper, 120));
        assertEquals("it grows as Instagram has it", 0.9, ReelAboveSheets.moreGrowing(pins.menu, 0.9), 0.0);
        assertFalse("and its sheet pauses the reel", ReelAboveSheets.morePausing("bottom_sheet"));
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
            assertEquals(reason.name(), 120, ReelAboveSheets.moreSheetTop(pins.helper, 120));
            assertEquals(reason.name(), 0.9, ReelAboveSheets.moreGrowing(pins.menu, 0.9), 0.0);
            PauseForTests.resume();
        }
        openLikes(pins.likesList);
        openMore();
        openShare(0);
        assertEquals("likes, more and its cap, share", 4, pins.calls.size());
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused after the menu opened", 120, ReelAboveSheets.moreSheetTop(pins.helper, 120));
        assertFalse("its sheet pauses the reel", ReelAboveSheets.morePausing("bottom_sheet"));
    }

    @Test
    public void unpatchedStubsLeaveEverySheetAsItIs() {
        ReelAboveSheets.forget();
        openLikes(pins.likesList);
        openMore();
        assertEquals("no route change", 0, openShare(0));
        openShare(1);
        assertEquals("the reel pauses as Instagram has it", 120, ReelAboveSheets.moreSheetTop(pins.helper, 120));
        assertFalse("for its sheet too", ReelAboveSheets.morePausing("bottom_sheet"));
        assertTrue(pins.calls.isEmpty());
        assertTrue(HookStatus.missing(FamilyNames.REEL_ABOVE_COMMENTS).isEmpty());
    }

    @Test
    public void aCapThatFailsIsReportedAndTheReelPausesAsInstagramHasIt() {
        pins.capFailure = new IllegalStateException("the cap failed");
        openMore();
        assertEquals(120, ReelAboveSheets.moreSheetTop(pins.helper, 120));
        List<String> missing = HookStatus.missing(FamilyNames.REEL_ABOVE_COMMENTS);
        assertEquals(missing.toString(), 1, missing.size());
        assertTrue(missing.toString(), missing.get(0).startsWith("a working 'more menu' hook (it threw "));
        String line = statusLine();
        assertTrue(String.valueOf(line), line == null || !line.contains(ReelAboveSheets.MORE));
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
