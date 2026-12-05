/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.profile.GridJump;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * "Jump a profile's posts to a date" on a profile's Reels tab (#1007): each reel's day read off its
 * tile's name, and the grid dragged on page by page to the first reel made on or before the day. That
 * 457 names its Reels tiles by the reel's id is NativeFindReelOriginTest's; how the drags feel needs a
 * phone.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelsJumpTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final BooleanSupplier ON = () -> true;
    private static final BooleanSupplier OFF = () -> false;
    /** Where media ids start counting, as GridJump has it. */
    private static final long EPOCH = 1314220021721L;
    /** A real media id, from a photo posted late in September 2026, as GridJumpTest has it. */
    private static final long REAL_ID = 3996319772513417509L;
    private static final String AUTHOR = "7";
    /** The reel Find the reel you came from looks for, in no grid here. */
    private static final String HELD_REEL = "3100_" + AUTHOR;
    /** Each tab made in a test, until it ends: the jump holds its tab only weakly. */
    private static final List<Object> TABS = new ArrayList<>();

    /** A profile's Reels tab as the extension sees 457's: its grid, whether it's resumed, and what Find the reel reads. */
    public static final class Tab {
        public RecyclerView grid;
        public boolean resumed = true;
        private final Activity activity;
        private final Bundle arguments = new Bundle();

        Tab(Activity activity, RecyclerView grid) {
            this.activity = activity;
            this.grid = grid;
            arguments.putString(ReelOrigin.USER_KEY, AUTHOR);
            TABS.add(this);
        }

        public boolean isResumed() {
            return resumed;
        }

        public Activity getActivity() {
            return activity;
        }

        public Bundle getArguments() {
            return arguments;
        }

        public Object getParentFragment() {
            return null;
        }
    }

    /** 457's tab also holds its empty state and the shimmer over its first page, beside the grid. */
    public static final class TabWithStates {
        public RecyclerView grid;
        public IgdsEmptyState empty;
        public ShimmerFrameLayout shimmer;

        TabWithStates(RecyclerView grid) {
            this.grid = grid;
            TABS.add(this);
        }

        public boolean isResumed() {
            return true;
        }
    }

    /** Named as Instagram's empty state and Facebook's shimmer are, which is all the jump reads of them. */
    public static final class IgdsEmptyState extends FrameLayout {
        public IgdsEmptyState(Context context) {
            super(context);
        }
    }

    public static final class ShimmerFrameLayout extends FrameLayout {
        public ShimmerFrameLayout(Context context) {
            super(context);
        }
    }

    /** The grid with its layout manager, by the names Instagram keeps. */
    public static final class Grid extends RecyclerView {
        public final Manager manager = new Manager(this);

        public Grid(Context context) {
            super(context);
        }

        public Manager getLayoutManager() {
            return manager;
        }
    }

    /** Sends the grid straight to a row, as LinearLayoutManager's scrollToPosition does, with no scrollBy. */
    public static final class Manager {
        public final List<Integer> asked = new ArrayList<>();
        private final RecyclerView grid;

        Manager(RecyclerView grid) {
            this.grid = grid;
        }

        public void scrollToPosition(int position) {
            asked.add(position);
            ReflectionHelpers.setField(grid, "offset", position / RecyclerView.PER_ROW * RecyclerView.ROW);
            grid.bind();
        }
    }

    /** A tile of the grid, noting each time it's asked onto the screen. */
    static final class Tile extends View {
        final List<String> shown;

        Tile(Context context, List<String> shown) {
            super(context);
            this.shown = shown;
        }

        @Override public boolean requestRectangleOnScreen(Rect rectangle, boolean immediate) {
            shown.add(ReelOrigin.nameOf(this));
            return super.requestRectangleOnScreen(rectangle, immediate);
        }
    }

    /** A reel as the extension sees 457's Media. */
    public static final class Reel {
        private final String id;

        Reel(String id) {
            this.id = id;
        }

        public String getId() {
            return id;
        }
    }

    private final List<ActivityController<Activity>> controllers = new ArrayList<>();
    private final List<String> shown = new ArrayList<>();
    private final List<Tile> made = new ArrayList<>();
    private Activity profile;
    private RecyclerView grid;

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.PROFILE_GRID_JUMP.save(true);
        HookStatus.clear();
        ReelsJump.stop();
        ReelOrigin.forget();
    }

    @After
    public void restore() {
        ReelsJump.stop();
        ReelOrigin.forget();
        TABS.clear();
        for (ActivityController<Activity> controller : controllers) controller.pause().stop().destroy();
        Settings.PROFILE_GRID_JUMP.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @Test
    public void aReelsIdHoldsItsDay() {
        long made = ReelsJump.madeAt(REAL_ID + "_" + AUTHOR);
        assertEquals(GridJump.madeAt(REAL_ID), made);
        assertEquals((REAL_ID >>> 23) + EPOCH, made);
        Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        utc.setTimeInMillis(made);
        assertEquals(2026, utc.get(Calendar.YEAR));
        assertEquals(Calendar.SEPTEMBER, utc.get(Calendar.MONTH));
        assertEquals("an id without its author", made, ReelsJump.madeAt(String.valueOf(REAL_ID)));
        long noon = noon(2019, Calendar.APRIL, 2);
        assertEquals("the id's shard bits don't move its day", noon, ReelsJump.madeAt(id(noon)));
    }

    @Test
    public void namesThatArentAReelsIdHaveNoDay() {
        for (String name : Arrays.asList(null, "", "_7", "abc_7", "12a_7", "-5_7", "12345678901234567890_7", "9999999999999999999_7")) {
            assertEquals(String.valueOf(name), -1, ReelsJump.madeAt(name));
        }
    }

    @Test
    public void theLandingIsTheFirstReelOnOrBeforeTheDay() {
        assertEquals(-1, ReelsJump.landing(times(), 100, 0, false));
        assertEquals(0, ReelsJump.landing(times(9, 8, 7, 6), 100, 3, false));
        assertEquals(2, ReelsJump.landing(times(9, 8, 7, 6), 7, 3, false));
        assertEquals("a reel between days: the next older one", 2, ReelsJump.landing(times(9, 8, 6, 5), 7, 0, false));
        assertEquals("none yet", -1, ReelsJump.landing(times(9, 8, 7, 6), 5, 3, false));
        assertEquals("none yet, the grid ended", -1, ReelsJump.landing(times(9, 8, 7, 6), 5, 3, true));
    }

    /** Up to three pinned reels sit first, out of date order: one is passed over while a reel after it is newer. */
    @Test
    public void pinnedReelsArePassedOver() {
        assertEquals(5, ReelsJump.landing(times(1, 2, 3, 9, 8, 4), 5, 3, false));
        assertEquals("a pinned reel newer than the day changes nothing", 2, ReelsJump.landing(times(20, 9, 4, 3), 5, 3, false));
        assertEquals("only the first three can be pinned", 4, ReelsJump.landing(times(1, 2, 3, 9, 4, 8), 5, 3, false));
        assertEquals("a short tab waits for its next reels", -1, ReelsJump.landing(times(9, 4), 5, 3, false));
        assertEquals("unless it's ended", 1, ReelsJump.landing(times(9, 4), 5, 3, true));
        assertEquals("a reel older than every one after it is no pinned reel", 0, ReelsJump.landing(times(4, 3, 2, 1), 5, 3, false));
    }

    /** The day falls between two reels on the grid's third page: the next older reel, brought on screen and marked with its day. */
    @Test
    public void aDayBetweenPagesLandsOnTheNextOlderReel() {
        List<Long> times = everyOtherDay(60);
        open(false, names(times.subList(0, 12)));
        pagesOf(names(times), 300);
        long until = endOfDay(daysBefore(times.get(30), 1));
        assertTrue(times.get(31) <= until && times.get(30) > until);

        ReelsJump.start(tab(), profile, until, ON);
        idleUntilLanded(30);
        assertEquals(drags(), List.of(id(times.get(31))), shown);
        // Read while the mark is up: it fades after Find the reel's few seconds.
        assertEquals(ReelsJump.day(profile, times.get(31)), mark(tile(id(times.get(31)))).label);
        assertTrue("every drag went down the grid", !grid.drags.isEmpty() && grid.drags.stream().allMatch(by -> by > 0));
        assertTrue("never scrolled", grid.scrolls.isEmpty());
        assertTrue("it waited for Instagram's pages", grid.reels.size() >= 36);
        assertNull(ReelsJump.buttonForTests());
        assertEquals("the button went with the jump", 1, content().getChildCount());
        assertNull("no toast", ShadowToast.getTextOfLatestToast());
        assertEquals(1, HookStatus.count(FamilyNames.PROFILE_GRID_JUMP, ReelsJump.STARTED));
        assertEquals(1, HookStatus.count(FamilyNames.PROFILE_GRID_JUMP, ReelsJump.LANDED));
        assertEquals(0, HookStatus.count(FamilyNames.PROFILE_GRID_JUMP, ReelsJump.OLDEST));
        assertTrue(HookStatus.missing(FamilyNames.PROFILE_GRID_JUMP).toString(), HookStatus.missing(FamilyNames.PROFILE_GRID_JUMP).isEmpty());
    }

    /** A day before the oldest reel: the grid runs out, the oldest reel is the one shown, and a toast says why. */
    @Test
    public void aDayBeforeTheOldestReelLandsOnTheOldest() {
        List<Long> times = everyOtherDay(30);
        open(false, names(times.subList(0, 12)));
        pagesOf(names(times), 300);

        ReelsJump.start(tab(), profile, endOfDay(daysBefore(times.get(29), 9)), ON);
        idleSeconds(30);
        assertEquals(List.of(id(times.get(29))), shown);
        assertEquals("That's their oldest reel", ShadowToast.getTextOfLatestToast());
        assertNull(ReelsJump.buttonForTests());
        assertEquals(1, HookStatus.count(FamilyNames.PROFILE_GRID_JUMP, ReelsJump.OLDEST));
        assertEquals(1, HookStatus.count(FamilyNames.PROFILE_GRID_JUMP, ReelsJump.LANDED));
    }

    /** Today, or any day after the newest reel: the top reel, without a drag. */
    @Test
    public void aDayAfterTheNewestReelLandsOnTheTopReel() {
        List<Long> times = everyOtherDay(12);
        open(false, names(times));

        ReelsJump.start(tab(), profile, endOfDay(daysBefore(times.get(0), -10)), ON);
        idleSeconds(2);
        assertEquals(List.of(id(times.get(0))), shown);
        assertTrue(grid.drags.isEmpty());
        assertTrue(grid.scrolls.isEmpty());
        assertNull(ShadowToast.getTextOfLatestToast());
    }

    /** Pinned reels at the top, older than the day, are passed over for the reels in date order. */
    @Test
    public void pinnedReelsAtTheTopArePassedOver() {
        List<Long> times = new ArrayList<>(Arrays.asList(noon(2021, Calendar.JANUARY, 1), noon(2022, Calendar.MAY, 1),
                noon(2023, Calendar.MARCH, 3)));
        List<Long> dated = everyOtherDay(36);
        times.addAll(dated);
        open(false, names(times.subList(0, 12)));
        pagesOf(names(times), 300);

        ReelsJump.start(tab(), profile, endOfDay(daysBefore(dated.get(20), 1)), ON);
        idleSeconds(30);
        assertEquals(List.of(id(dated.get(21))), shown);
    }

    /** A tab with no reels, its empty state up: a toast at once, and nothing moved. */
    @Test
    public void anEmptyTabSaysSo() {
        open(false, new ArrayList<>());
        TabWithStates tab = new TabWithStates(grid);
        tab.empty = new IgdsEmptyState(profile);
        content().addView(tab.empty, new FrameLayout.LayoutParams(1080, 400));
        layout();

        ReelsJump.start(tab, profile, endOfDay(noon(2024, Calendar.MAY, 5)), ON);
        idleSeconds(1);
        assertEquals("No reels on this profile", ShadowToast.getTextOfLatestToast());
        assertTrue(shown.isEmpty());
        assertTrue(grid.drags.isEmpty());
        assertNull(ReelsJump.buttonForTests());
        assertEquals(1, HookStatus.count(FamilyNames.PROFILE_GRID_JUMP, ReelsJump.EMPTY));
    }

    /** No empty state to read: the tab is taken as empty once nothing comes for a few seconds. */
    @Test
    public void aTabThatNeverFillsSaysSoAfterAWait() {
        open(false, new ArrayList<>());

        ReelsJump.start(tab(), profile, endOfDay(noon(2024, Calendar.MAY, 5)), ON);
        idleSeconds(3);
        assertNull(ShadowToast.getTextOfLatestToast());
        idleSeconds(2);
        assertEquals("No reels on this profile", ShadowToast.getTextOfLatestToast());
        assertTrue(grid.drags.isEmpty());
    }

    /** The first page's shimmer is waited out, past the few seconds an empty tab gets. */
    @Test
    public void theFirstPagesShimmerIsWaitedFor() {
        List<Long> times = everyOtherDay(12);
        open(false, new ArrayList<>());
        TabWithStates tab = new TabWithStates(grid);
        tab.shimmer = new ShimmerFrameLayout(profile);
        content().addView(tab.shimmer, new FrameLayout.LayoutParams(1080, 400));
        layout();
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            tab.shimmer.setVisibility(View.GONE);
            grid.reels.addAll(names(times));
            grid.bind();
        }, 6000);

        ReelsJump.start(tab, profile, endOfDay(daysBefore(times.get(3), 1)), ON);
        idleSeconds(5);
        assertNull(ShadowToast.getTextOfLatestToast());
        idleSeconds(5);
        assertEquals(List.of(id(times.get(4))), shown);
        assertNull(ShadowToast.getTextOfLatestToast());
    }

    /**
     * While the grid is dragged, Stop looking is up with the month the grid has reached under it. A
     * tap ends the jump where the grid is, with no toast and no scroll back.
     */
    @Test
    public void stopLookingShowsTheMonthAndStopsWhereItIs() {
        List<Long> times = everyOtherDay(240);
        open(false, names(times.subList(0, 12)));
        pagesOf(names(times), 300);
        Set<String> months = new HashSet<>();
        for (long time : times) months.add(ReelsJump.month(profile, time));

        ReelsJump.start(tab(), profile, endOfDay(noon(2012, Calendar.JANUARY, 1)), ON);
        idleSeconds(1);
        TextView button = ReelsJump.buttonForTests();
        assertNotNull("up while the grid is dragged", button);
        assertSame(content(), button.getParent());
        String[] lines = button.getText().toString().split("\n");
        assertEquals(2, lines.length);
        assertEquals("Stop looking", lines[0]);
        assertTrue(lines[1] + " in " + months, months.contains(lines[1]));
        idleSeconds(4);
        String later = button.getText().toString().split("\n")[1];
        assertNotEquals("the month moves on with the grid", lines[1], later);
        assertTrue(months.contains(later));

        int row = grid.firstRow();
        int moved = grid.drags.size();
        assertTrue(button.performClick());
        idleSeconds(5);
        assertEquals("no drag after the tap", moved, grid.drags.size());
        assertEquals("the grid stays where it was stopped", row, grid.firstRow());
        assertTrue(grid.scrolls.isEmpty());
        assertNull(button.getParent());
        assertNull(ReelsJump.buttonForTests());
        assertTrue(shown.isEmpty());
        assertNull("no toast", ShadowToast.getTextOfLatestToast());
        assertEquals(1, HookStatus.count(FamilyNames.PROFILE_GRID_JUMP, ReelsJump.STOPPED));
    }

    /** Leaving the tab, turning the switch off or the grid going stops the jump without a word. */
    @Test
    public void leavingTheTabOrTurningTheSwitchOffStopsQuietly() {
        List<Long> times = everyOtherDay(240);
        open(false, names(times.subList(0, 12)));
        pagesOf(names(times), 300);
        Tab tab = tab();
        long until = endOfDay(noon(2012, Calendar.JANUARY, 1));

        ReelsJump.start(tab, profile, until, ON);
        idleSeconds(1);
        assertNotNull(ReelsJump.buttonForTests());
        tab.resumed = false;
        idleSeconds(1);
        int moved = grid.drags.size();
        idleSeconds(3);
        assertEquals(moved, grid.drags.size());
        assertNull(ReelsJump.buttonForTests());
        assertEquals(1, HookStatus.count(FamilyNames.PROFILE_GRID_JUMP, ReelsJump.LEFT));

        tab.resumed = true;
        boolean[] on = {true};
        ReelsJump.start(tab, profile, until, () -> on[0]);
        idleSeconds(1);
        assertNotNull(ReelsJump.buttonForTests());
        on[0] = false;
        idleSeconds(1);
        assertNull(ReelsJump.buttonForTests());
        assertEquals(2, HookStatus.count(FamilyNames.PROFILE_GRID_JUMP, ReelsJump.LEFT));

        ReelsJump.start(tab, profile, until, ON);
        idleSeconds(1);
        grid.setVisibility(View.GONE);
        idleSeconds(1);
        assertNull(ReelsJump.buttonForTests());
        assertEquals(3, HookStatus.count(FamilyNames.PROFILE_GRID_JUMP, ReelsJump.LEFT));
        assertTrue(shown.isEmpty());
        assertNull("no toast", ShadowToast.getTextOfLatestToast());
    }

    /** A grid scrolled down past the day goes back to its top through its layout manager first. */
    @Test
    public void aGridScrolledPastTheDayGoesBackToItsTopFirst() {
        List<Long> times = everyOtherDay(36);
        Grid list = (Grid) open(true, names(times));
        list.scrollBy(0, 5 * RecyclerView.ROW);
        list.scrolls.clear();
        assertEquals(5, list.firstRow());

        ReelsJump.start(tab(), profile, endOfDay(daysBefore(times.get(4), 1)), ON);
        idleSeconds(2);
        assertEquals(List.of(0), list.manager.asked);
        assertEquals(List.of(id(times.get(5))), shown);
        assertEquals(0, list.firstRow());
        assertTrue(list.drags.isEmpty());
        assertTrue(list.scrolls.isEmpty());
    }

    /** A grid scrolled down to reels still newer than the day goes on from there. */
    @Test
    public void aGridScrolledDownToNewerReelsGoesOnFromThere() {
        List<Long> times = everyOtherDay(36);
        Grid list = (Grid) open(true, names(times));
        list.scrollBy(0, 5 * RecyclerView.ROW);
        list.scrolls.clear();

        ReelsJump.start(tab(), profile, endOfDay(daysBefore(times.get(25), 1)), ON);
        idleSeconds(5);
        assertTrue(list.manager.asked.isEmpty());
        assertEquals(List.of(id(times.get(26))), shown);
        assertTrue(list.firstRow() > 5);
        assertTrue(list.scrolls.isEmpty());
    }

    /** A grid whose layout manager can't be reached scrolls back to its top by its own scroll, and that's reported. */
    @Test
    public void withoutItsLayoutManagerTheGridScrollsUpByItself() {
        List<Long> times = everyOtherDay(36);
        open(false, names(times));
        grid.scrollBy(0, 5 * RecyclerView.ROW);
        grid.scrolls.clear();

        ReelsJump.start(tab(), profile, endOfDay(daysBefore(times.get(4), 1)), ON);
        idleSeconds(2);
        assertEquals(List.of(-5 * RecyclerView.ROW), grid.scrolls);
        assertEquals(List.of(id(times.get(5))), shown);
        String missing = HookStatus.missing(FamilyNames.PROFILE_GRID_JUMP).toString();
        assertTrue(missing, missing.contains("grid scroll to top"));
    }

    /** A jump that never gets there stops after five minutes where it got to, and says so. */
    @Test
    public void aJumpThatTakesTooLongStopsWhereItGot() {
        open(false, names(hourly(noon(2026, Calendar.JUNE, 1), 0, 12)));
        // Plain tiles, kept by no list: five minutes of drags bind many thousands.
        grid.tiles = id -> new View(profile);
        int[] page = {1};
        grid.atEnd = () -> grid.reels.addAll(names(hourly(noon(2026, Calendar.JUNE, 1), 12 * page[0]++, 12)));

        ReelsJump.start(tab(), profile, endOfDay(noon(2012, Calendar.JANUARY, 1)), ON);
        idleSeconds(ReelsJump.GIVE_UP_MS / 1000 - 5);
        assertNull(ShadowToast.getTextOfLatestToast());
        assertNotNull(ReelsJump.buttonForTests());
        idleSeconds(10);
        assertEquals("Stopped there, that took too long", ShadowToast.getTextOfLatestToast());
        assertNull(ReelsJump.buttonForTests());
        assertEquals(0, HookStatus.count(FamilyNames.PROFILE_GRID_JUMP, ReelsJump.LANDED));
        assertTrue("never scrolled back", grid.scrolls.isEmpty());
        assertTrue("at a drag's pace: " + grid.drags.size(), grid.drags.size() <= ReelsJump.GIVE_UP_MS / ReelOrigin.STEP_MS + 1);
        assertEquals(1, HookStatus.count(FamilyNames.PROFILE_GRID_JUMP, ReelsJump.RAN_OUT));
        int moved = grid.drags.size();
        idleSeconds(2);
        assertEquals(moved, grid.drags.size());
    }

    /** Find the reel you came from, dragging the same grid, gives way to a jump, so the two never drag at once. */
    @Test
    public void aJumpTakesOverFromFindTheReel() {
        List<Long> times = everyOtherDay(240);
        ReelOrigin.opening(new Reel(HELD_REEL), ON);
        open(false, names(times.subList(0, 12)));
        pagesOf(names(times), 300);
        Tab tab = tab();
        ReelOrigin.reelsTabResumed(tab, ON, OFF);
        idleSeconds(1);
        assertNotNull("Find the reel is looking", ReelOrigin.buttonForTests());

        ReelsJump.start(tab, profile, endOfDay(daysBefore(times.get(40), 1)), ON);
        assertNull(ReelOrigin.buttonForTests());
        assertNull(ReelOrigin.heldForTests());
        assertEquals(1, HookStatus.count(FamilyNames.REEL_ORIGIN, ReelOrigin.STOPPED));
        idleSeconds(30);
        assertEquals(List.of(id(times.get(41))), shown);
        assertEquals("just the grid on the screen", 1, content().getChildCount());
    }

    /** The jump takes the Reels tab only while its grid is the one on screen, not the neighbor Instagram keeps resumed. */
    @Test
    public void showingIsTheReelsGridOnScreen() {
        open(false, names(everyOtherDay(12)));
        Tab tab = tab();
        assertTrue(ReelsJump.showing(tab));
        assertFalse(ReelsJump.showing(null));

        Tab neighbor = new Tab(profile, new RecyclerView(profile));
        assertFalse("a grid off the screen", ReelsJump.showing(neighbor));

        tab.resumed = false;
        assertFalse(ReelsJump.showing(tab));
        tab.resumed = true;
        grid.setVisibility(View.GONE);
        assertFalse(ReelsJump.showing(tab));
        grid.setVisibility(View.VISIBLE);
        assertTrue(ReelsJump.showing(tab));
    }

    /** Opens the profile's screen with its Reels grid holding [reels], with its layout manager or without. */
    private RecyclerView open(boolean withManager, List<String> reels) {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        controllers.add(controller);
        profile = controller.get();
        FrameLayout root = new FrameLayout(profile);
        grid = withManager ? new Grid(profile) : new RecyclerView(profile);
        grid.tiles = id -> {
            Tile tile = new Tile(profile, shown);
            made.add(tile);
            return tile;
        };
        grid.reels.addAll(reels);
        root.addView(grid, new FrameLayout.LayoutParams(1080, RecyclerView.ROW * RecyclerView.SHOWN_ROWS));
        profile.setContentView(root);
        grid.bind();
        layout();
        return grid;
    }

    private Tab tab() {
        return new Tab(profile, grid);
    }

    /** Instagram loads the next page of [all] a moment after a drag ends at the grid's end, as a phone does. */
    private void pagesOf(List<String> all, long delay) {
        Handler main = new Handler(Looper.getMainLooper());
        grid.atEnd = () -> main.postDelayed(() -> {
            int from = grid.reels.size();
            if (from >= all.size()) return;
            grid.reels.addAll(all.subList(from, Math.min(all.size(), from + 12)));
            grid.bind();
        }, delay);
    }

    /** The profile screen's content, where the button goes. */
    private FrameLayout content() {
        return profile.findViewById(android.R.id.content);
    }

    private String drags() {
        return HookStatus.report() + " drags " + grid.drags + " reels " + grid.reels.size();
    }

    /** The last tile made for [id]. */
    private Tile tile(String id) {
        for (int at = made.size() - 1; at >= 0; at--) {
            if (id.equals(made.get(at).getTransitionName())) return made.get(at);
        }
        throw new AssertionError("no tile for " + id);
    }

    /** The mark on [tile]'s overlay. */
    private static ReelOrigin.Mark mark(View tile) {
        Object group = ReflectionHelpers.getField(tile.getOverlay(), "mOverlayViewGroup");
        List<?> drawables = ReflectionHelpers.getField(group, "mDrawables");
        assertNotNull("nothing on the tile", drawables);
        assertEquals(1, drawables.size());
        return (ReelOrigin.Mark) drawables.get(0);
    }

    /** A reel made at [millis], named as 457 names its tile: the reel's id, shard bits and all, then its author's. */
    private static String id(long millis) {
        return (((millis - EPOCH) << 23) | 4321) + "_" + AUTHOR;
    }

    private static List<String> names(List<Long> times) {
        List<String> names = new ArrayList<>();
        for (long time : times) names.add(id(time));
        return names;
    }

    private static List<Long> times(long... values) {
        List<Long> times = new ArrayList<>();
        for (long value : values) times.add(value);
        return times;
    }

    /** [count] reels, newest first, one every other day back from June 1st, 2026 at noon. */
    private static List<Long> everyOtherDay(int count) {
        List<Long> times = new ArrayList<>();
        long first = noon(2026, Calendar.JUNE, 1);
        for (int at = 0; at < count; at++) times.add(daysBefore(first, 2 * at));
        return times;
    }

    /** [count] reels an hour apart, the first [skip] hours before [from]. */
    private static List<Long> hourly(long from, int skip, int count) {
        List<Long> times = new ArrayList<>();
        for (int at = 0; at < count; at++) times.add(from - (skip + at) * 3_600_000L);
        return times;
    }

    private static long noon(int year, int month, int day) {
        Calendar at = Calendar.getInstance();
        at.clear();
        at.set(year, month, day, 12, 0, 0);
        return at.getTimeInMillis();
    }

    private static long daysBefore(long millis, int days) {
        Calendar at = Calendar.getInstance();
        at.setTimeInMillis(millis);
        at.add(Calendar.DAY_OF_MONTH, -days);
        return at.getTimeInMillis();
    }

    private static long endOfDay(long millis) {
        Calendar at = Calendar.getInstance();
        at.setTimeInMillis(millis);
        at.set(Calendar.HOUR_OF_DAY, 23);
        at.set(Calendar.MINUTE, 59);
        at.set(Calendar.SECOND, 59);
        at.set(Calendar.MILLISECOND, 999);
        return at.getTimeInMillis();
    }

    /** Lets [seconds] pass on the main thread, running what comes due. */
    private static void idleSeconds(long seconds) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds));
    }

    /** Lets up to [seconds] pass on the main thread a tenth of a second at a time, stopping once the jump lands. */
    private static void idleUntilLanded(long seconds) {
        for (long step = 0; step < seconds * 10
                && HookStatus.count(FamilyNames.PROFILE_GRID_JUMP, ReelsJump.LANDED) == 0; step++) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        }
    }

    private void layout() {
        ShadowLooper.idleMainLooper();
        View decor = profile.getWindow().getDecorView();
        decor.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, 1080, 1920);
    }
}
