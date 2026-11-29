/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.function.Function;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** What Filter search results by date (#898) keeps of the posts a results grid unit carries. */
@RunWith(RobolectricTestRunner.class)
public class SearchDatesTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final TimeZone NEW_YORK = TimeZone.getTimeZone("America/New_York");
    private static final long HOUR = 60L * 60 * 1000;

    /** A result post, dated the way Instagram's taken_at answers for it (seconds, or null). */
    static final class Post {
        final Long takenAt;

        Post(Long takenAt) {
            this.takenAt = takenAt;
        }
    }

    /** Stands in for Instagram's read of taken_at, which the patch puts in the reader. */
    private static final Function<Object, Long> DATED = post -> post instanceof Post ? ((Post) post).takenAt : null;

    private TimeZone zone;

    @Before
    public void start() {
        zone = TimeZone.getDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.FILTER_SEARCH_BY_DATE.resetToDefault();
        Settings.SEARCH_DATE_FROM.resetToDefault();
        Settings.SEARCH_DATE_TO.resetToDefault();
        HookStatus.clear();
        FeedFilterCounters.snapshotAndClear();
    }

    @After
    public void restore() {
        TimeZone.setDefault(zone);
        Settings.FILTER_SEARCH_BY_DATE.resetToDefault();
        Settings.SEARCH_DATE_FROM.resetToDefault();
        Settings.SEARCH_DATE_TO.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    private static long at(TimeZone zone, int year, int month, int day, int hour, int minute) {
        Calendar calendar = Calendar.getInstance(zone, Locale.US);
        calendar.clear();
        calendar.set(year, month - 1, day, hour, minute);
        return calendar.getTimeInMillis();
    }

    private static Post postedAt(long ms) {
        return new Post(ms / 1000);
    }

    /** Both ends blank (as they start) is the whole of today in the phone's time zone, and only today. */
    @Test
    public void bothBlankIsToday() {
        long now = at(NEW_YORK, 2026, 11, 28, 23, 59);
        assertArrayEquals(new long[] {at(NEW_YORK, 2026, 11, 28, 0, 0), at(NEW_YORK, 2026, 11, 29, 0, 0)},
                SearchDates.range("", "", now, NEW_YORK));
        assertArrayEquals(new long[] {at(NEW_YORK, 2026, 11, 28, 0, 0), at(NEW_YORK, 2026, 11, 29, 0, 0)},
                SearchDates.range(null, null, now, NEW_YORK));
    }

    /** The range runs from the start of the earlier day through the end of the later one, either way round. */
    @Test
    public void theRangeCoversBothDaysWholeEitherWayRound() {
        long now = at(NEW_YORK, 2026, 11, 28, 12, 0);
        long[] range = {at(NEW_YORK, 2026, 11, 2, 0, 0), at(NEW_YORK, 2026, 11, 6, 0, 0)};
        assertArrayEquals(range, SearchDates.range("2026-11-02", "2026-11-05", now, NEW_YORK));
        assertArrayEquals("picked the wrong way round", range, SearchDates.range("2026-11-05", "2026-11-02", now, NEW_YORK));
        assertArrayEquals("From to today", new long[] {at(NEW_YORK, 2026, 11, 2, 0, 0), at(NEW_YORK, 2026, 11, 29, 0, 0)},
                SearchDates.range("2026-11-02", "", now, NEW_YORK));
    }

    /** The day the clocks go back is 25 hours long, and all of it is kept. */
    @Test
    public void aDayTheClocksChangeIsKeptWhole() {
        long[] range = SearchDates.range("2026-11-01", "2026-11-01", at(NEW_YORK, 2026, 11, 28, 12, 0), NEW_YORK);
        assertEquals(25 * HOUR, range[1] - range[0]);
        long[] spring = SearchDates.range("2026-03-08", "2026-03-08", at(NEW_YORK, 2026, 11, 28, 12, 0), NEW_YORK);
        assertEquals(23 * HOUR, spring[1] - spring[0]);
    }

    /** Only a real yyyy-MM-dd day from 2010 on reads as a day; anything else counts as today. */
    @Test
    public void onlyARealDayIsADay() {
        assertEquals(at(NEW_YORK, 2026, 11, 28, 0, 0), SearchDates.parse("2026-11-28", NEW_YORK).getTimeInMillis());
        assertEquals(at(NEW_YORK, 2028, 2, 29, 0, 0), SearchDates.parse("2028-02-29", NEW_YORK).getTimeInMillis());
        for (String bad : Arrays.asList("", "2026-02-29", "2026-04-31", "2026-13-01", "2026-00-10", "2026-11-00",
                "2009-12-31", "26-11-28", "2026-1-5", "2026/11/28", " 2026-11-28", "today")) {
            assertNull(bad, SearchDates.parse(bad, NEW_YORK));
        }
        long now = at(NEW_YORK, 2026, 11, 28, 12, 0);
        assertArrayEquals(SearchDates.range("", "", now, NEW_YORK), SearchDates.range("2026-02-30", "x", now, NEW_YORK));
        assertTrue(SearchDates.isDay(""));
        assertTrue(SearchDates.isDay("2026-11-28"));
        assertFalse(SearchDates.isDay("2026-02-29"));
        assertFalse(SearchDates.isDay(null));
        assertFalse(SearchDates.isDay("tomorrow"));
    }

    /** The calendar's pick is saved as yyyy-MM-dd, with its month counted from 0. */
    @Test
    public void aPickedDayIsSavedAsYearMonthDay() {
        assertEquals("2026-11-28", SearchDates.day(2026, 10, 28));
        assertEquals("2010-01-05", SearchDates.day(2010, 0, 5));
        assertTrue(SearchDates.isDay(SearchDates.day(2026, 1, 28)));
    }

    /** A row shows Today for a blank day and the day itself in the medium date of the language otherwise. */
    @Test
    public void aRowShowsTodayOrTheDay() {
        TimeZone.setDefault(NEW_YORK);
        assertEquals("Today", SearchDates.label(""));
        assertEquals("Today", SearchDates.label("2026-02-30"));
        assertEquals("Nov 28, 2026", SearchDates.label("2026-11-28"));
    }

    /**
     * Posts dated inside the range stay in Instagram's order; one before it, or from the first moment
     * of the day after, goes. A null post, one without a date and one dated 0 stay.
     */
    @Test
    public void postsOutsideTheRangeGoAndTheRestStayInOrder() {
        long start = at(NEW_YORK, 2026, 11, 2, 0, 0);
        long end = at(NEW_YORK, 2026, 11, 6, 0, 0);
        Post first = postedAt(start);
        Post last = postedAt(end - 1000);
        Post undated = new Post(null);
        Post zero = new Post(0L);
        Post before = postedAt(start - 1000);
        Post after = postedAt(end);
        List<Object> posts = new ArrayList<>(Arrays.asList(before, first, null, undated, after, zero, last, "a tag"));

        assertEquals(2, SearchDates.keepWithin(posts, start, end, DATED));

        assertEquals(Arrays.asList(first, null, undated, zero, last, "a tag"), posts);
    }

    /** Every post is read before any goes, so a read that throws leaves the list as it was. */
    @Test
    public void aReadThatThrowsLeavesTheListWhole() {
        long start = at(NEW_YORK, 2026, 11, 2, 0, 0);
        Post old = postedAt(start - HOUR);
        Post broken = new Post(1L);
        List<Object> posts = new ArrayList<>(Arrays.asList(old, broken));
        List<Object> before = new ArrayList<>(posts);
        assertThrows(IllegalStateException.class, () -> SearchDates.keepWithin(posts, start, start + 24 * HOUR, post -> {
            if (post == broken) throw new IllegalStateException("read");
            return DATED.apply(post);
        }));
        assertEquals(before, posts);
    }

    private List<Object> week(Map<String, Post> named) {
        TimeZone here = TimeZone.getDefault();
        named.put("before", postedAt(at(here, 2026, 11, 1, 23, 59)));
        named.put("first", postedAt(at(here, 2026, 11, 2, 0, 0)));
        named.put("middle", postedAt(at(here, 2026, 11, 3, 12, 0)));
        named.put("after", postedAt(at(here, 2026, 11, 4, 0, 0)));
        return new ArrayList<>(Arrays.asList(named.get("before"), named.get("first"), named.get("middle"), named.get("after")));
    }

    /** It starts off, and off every post stays while the hook still counts as reached. */
    @Test
    public void theSwitchStartsOffAndEveryPostStays() {
        assertFalse(Settings.FILTER_SEARCH_BY_DATE.get());
        assertEquals("", Settings.SEARCH_DATE_FROM.get());
        assertEquals("", Settings.SEARCH_DATE_TO.get());
        Settings.SEARCH_DATE_FROM.save("2026-11-02");
        Settings.SEARCH_DATE_TO.save("2026-11-03");
        List<Object> posts = week(new HashMap<>());
        List<Object> before = new ArrayList<>(posts);
        SearchDates.keepDated(posts, DATED);
        assertEquals(before, posts);
        assertTrue(HookStatus.missing(FamilyNames.EXPLORE_GRID).toString(), HookStatus.missing(FamilyNames.EXPLORE_GRID).isEmpty());
    }

    /** On, only the posts from the From day through the To day stay, and what went is counted. */
    @Test
    public void onOnlyThePickedDaysStay() {
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        Settings.SEARCH_DATE_FROM.save("2026-11-02");
        Settings.SEARCH_DATE_TO.save("2026-11-03");
        Map<String, Post> named = new HashMap<>();
        List<Object> posts = week(named);

        SearchDates.keepDated(posts, DATED);

        assertEquals(Arrays.asList(named.get("first"), named.get("middle")), posts);
        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains(SearchDates.ROUTE));
        assertTrue(report, report.contains("2 removed"));
        assertTrue(HookStatus.missing(FamilyNames.EXPLORE_GRID).toString(), HookStatus.missing(FamilyNames.EXPLORE_GRID).isEmpty());
    }

    /** Before the patch fills the reader no post has a date, so the real hook keeps them all. */
    @Test
    public void anUnfilledReaderKeepsEverything() {
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        Settings.SEARCH_DATE_FROM.save("2026-11-02");
        Settings.SEARCH_DATE_TO.save("2026-11-03");
        List<Object> posts = week(new HashMap<>());
        List<Object> before = new ArrayList<>(posts);
        assertNull(SearchDateReader.takenAt(posts.get(0)));
        SearchDates.keep(posts);
        assertEquals(before, posts);
    }

    /** Paused, or before the settings are read, every post stays. */
    @Test
    public void pausedAndUnreadyKeepEveryPost() {
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        Settings.SEARCH_DATE_FROM.save("2026-11-02");
        Settings.SEARCH_DATE_TO.save("2026-11-03");
        List<Object> posts = week(new HashMap<>());
        List<Object> before = new ArrayList<>(posts);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        SearchDates.keepDated(posts, DATED);
        assertEquals("paused", before, posts);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> SearchDates.keepDated(posts, DATED));
        assertEquals("no context", before, posts);

        SearchDates.keepDated(posts, DATED);
        assertEquals("back on", 2, posts.size());
    }

    /** A read that throws keeps every post and is reported; null and empty lists pass untouched. */
    @Test
    public void aThrowFailsOpenAndIsReported() {
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        Settings.SEARCH_DATE_FROM.save("2026-11-02");
        Settings.SEARCH_DATE_TO.save("2026-11-03");
        List<Object> posts = week(new HashMap<>());
        List<Object> before = new ArrayList<>(posts);
        SearchDates.keepDated(posts, post -> {
            throw new IllegalStateException("read");
        });
        assertEquals(before, posts);
        String missing = HookStatus.missing(FamilyNames.EXPLORE_GRID).toString();
        assertTrue(missing, missing.contains("'" + SearchDates.POSTS + "'"));

        SearchDates.keep(null);
        List<Object> empty = new ArrayList<>();
        SearchDates.keep(empty);
        assertTrue(empty.isEmpty());
    }

    /** An item of the For you tab: a post (or an account, a tag), as tall and as wide as it says in its section. */
    static final class Tile {
        final Object post;
        final int tall;
        final int wide;

        Tile(Object post) {
            this(post, 1, 1);
        }

        Tile(Object post, int tall, int wide) {
            this.post = post;
            this.tall = tall;
            this.wide = wide;
        }
    }

    /** Instagram's place for a tile in its section. */
    static final class Cell {
        final int row;
        final int column;

        Cell(int row, int column) {
            this.row = row;
            this.column = column;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Cell && ((Cell) other).row == row && ((Cell) other).column == column;
        }

        @Override
        public int hashCode() {
            return row * 31 + column;
        }

        @Override
        public String toString() {
            return "(" + row + ", " + column + ")";
        }
    }

    /**
     * A section of the For you tab: its tiles at their places and how many rows it's tall, the way
     * the tab's section builder holds them, with the layout it was made from. Made like Instagram
     * makes one, which refuses no tiles or a place missing for one.
     */
    static final class Section {
        final String layout;
        final List<Object> tiles;
        final Map<Object, Object> cells;
        final int rows;

        Section(String layout, List<Object> tiles, Map<Object, Object> cells, int rows) {
            if (tiles != null && (tiles.isEmpty() || tiles.size() != cells.size())) throw new IllegalStateException("Check failed.");
            this.layout = layout;
            this.tiles = tiles;
            this.cells = cells;
            this.rows = rows;
        }

        Cell at(Object tile) {
            return (Cell) cells.get(tile);
        }
    }

    /** [tiles] laid out [columns] across, left to right and top to bottom, the way Instagram lays out a plain block of the grid. */
    private static Section grid(String layout, int columns, Object... tiles) {
        Map<Object, Object> cells = new LinkedHashMap<>();
        for (int i = 0; i < tiles.length; i++) cells.put(tiles[i], new Cell(i / columns, i % columns));
        return new Section(layout, Arrays.asList(tiles), cells, (tiles.length + columns - 1) / columns);
    }

    /** [tiles] at the places given after each, [rows] tall. */
    private static Section placed(String layout, int rows, Object... tilesAndCells) {
        List<Object> tiles = new ArrayList<>();
        Map<Object, Object> cells = new LinkedHashMap<>();
        for (int i = 0; i < tilesAndCells.length; i += 2) {
            tiles.add(tilesAndCells[i]);
            cells.put(tilesAndCells[i], tilesAndCells[i + 1]);
        }
        return new Section(layout, tiles, cells, rows);
    }

    /** Stands in for the readers and the makers the patch fills. */
    static class Model implements SearchDates.Sections {
        @Override
        public List<?> tiles(Object section) {
            return section instanceof Section ? ((Section) section).tiles : null;
        }

        @Override
        public Long takenAt(Object tile) {
            return tile instanceof Tile ? DATED.apply(((Tile) tile).post) : null;
        }

        @Override
        public int[] place(Object section, Object tile) {
            Cell cell = ((Section) section).at(tile);
            if (cell == null) throw new IllegalStateException("not in its section");
            Tile sized = tile instanceof Tile ? (Tile) tile : new Tile(tile);
            return new int[] {cell.row, cell.column, sized.tall, sized.wide};
        }

        @Override
        public Object cell(int row, int column) {
            return new Cell(row, column);
        }

        @Override
        public Object section(Object like, List<Object> tiles, Map<Object, Object> cells, int rows) {
            return new Section(((Section) like).layout, tiles, cells, rows);
        }
    }

    private static final Model MODEL = new Model();

    /** What [section] holds, each tile with its place, as "post@(row, column)", then its rows. */
    private static String laidOut(Object section, Map<String, Post> named) {
        Section made = (Section) section;
        StringBuilder text = new StringBuilder(made.layout).append(':');
        for (Object tile : made.tiles) {
            Object post = tile instanceof Tile ? ((Tile) tile).post : tile;
            String name = String.valueOf(post);
            for (Map.Entry<String, Post> entry : named.entrySet()) {
                if (entry.getValue() == post) name = entry.getKey();
            }
            text.append(' ').append(name).append('@').append(made.at(tile));
        }
        return text.append(" rows ").append(made.rows).toString();
    }

    private static void pickTheFirstTwoDays() {
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        Settings.SEARCH_DATE_FROM.save("2026-11-02");
        Settings.SEARCH_DATE_TO.save("2026-11-03");
    }

    /**
     * The week's posts as For you sections, in a list Instagram won't let anyone change: a row of
     * accounts, a row inside the picked days, a mixed row with one post before them, a row after
     * them, and a section that holds no tiles.
     */
    private List<Object> sections(Map<String, Post> named) {
        week(named);
        return Collections.unmodifiableList(Arrays.asList(
                grid("accounts", 2, "an account", "another account"),
                grid("in", 2, new Tile(named.get("first")), new Tile(named.get("middle"))),
                grid("mixed", 2, new Tile(named.get("before")), new Tile(named.get("first"))),
                grid("out", 2, new Tile(named.get("after"))),
                new Section("empty", null, null, 0)));
    }

    /** Off, the builder answers Instagram's own list, and the hook still counts as reached. */
    @Test
    public void sectionsOffAnswerTheSameList() {
        Settings.SEARCH_DATE_FROM.save("2026-11-02");
        Settings.SEARCH_DATE_TO.save("2026-11-03");
        List<Object> sections = sections(new HashMap<>());
        assertSame(sections, SearchDates.keptSections(sections, MODEL));
        assertTrue(HookStatus.missing(FamilyNames.EXPLORE_GRID).toString(), HookStatus.missing(FamilyNames.EXPLORE_GRID).isEmpty());
    }

    /**
     * On, the builder answers a copy: a section with every post in the picked days stays as it is,
     * and so do the accounts and the empty section; the mixed row is made again with only its post
     * in range, moved up to the start of the row; the row with none in range goes. Instagram's list
     * stays whole.
     */
    @Test
    public void sectionsOnAnswerAFilteredCopyAndInstagramsListStays() {
        pickTheFirstTwoDays();
        Map<String, Post> named = new HashMap<>();
        List<Object> sections = sections(named);
        List<Object> before = new ArrayList<>(sections);

        List<?> kept = SearchDates.keptSections(sections, MODEL);

        assertEquals(4, kept.size());
        assertSame(before.get(0), kept.get(0));
        assertSame(before.get(1), kept.get(1));
        assertEquals("mixed: first@(0, 0) rows 1", laidOut(kept.get(2), named));
        assertSame(before.get(4), kept.get(3));
        assertEquals(before, sections);
        assertEquals("the stock row keeps both", "mixed: before@(0, 0) first@(0, 1) rows 1", laidOut(before.get(2), named));
        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains("2 removed"));
    }

    /** A row of three with its middle post out of range keeps the other two, side by side from the start of the row. */
    @Test
    public void aMixedRowKeepsEveryPostInRangeClosedUp() {
        pickTheFirstTwoDays();
        Map<String, Post> named = new HashMap<>();
        week(named);
        Section row = grid("row", 3, new Tile(named.get("first")), new Tile(named.get("after")), new Tile(named.get("middle")));

        List<?> kept = SearchDates.keptSections(Collections.singletonList(row), MODEL);

        assertEquals(1, kept.size());
        assertEquals("row: first@(0, 0) middle@(0, 1) rows 1", laidOut(kept.get(0), named));
    }

    /** A block two across and three down keeps its three posts in range in order, packed into two rows. */
    @Test
    public void aMixedBlockPacksItsPostsInRangeIntoFewerRows() {
        pickTheFirstTwoDays();
        Map<String, Post> named = new HashMap<>();
        week(named);
        Post second = postedAt(at(TimeZone.getDefault(), 2026, 11, 2, 9, 0));
        named.put("second", second);
        Section block = grid("block", 2,
                new Tile(named.get("first")), new Tile(named.get("before")),
                new Tile(named.get("after")), new Tile(named.get("middle")),
                new Tile(second), new Tile(named.get("before")));

        List<?> kept = SearchDates.keptSections(Collections.singletonList(block), MODEL);

        assertEquals("block: first@(0, 0) middle@(0, 1) second@(1, 0) rows 2", laidOut(kept.get(0), named));
        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains("3 removed"));
    }

    /**
     * A block with a tile two rows tall beside four small ones keeps the tall tile two rows tall: the
     * small ones that stay fill in around it. With the tall one gone, the small ones fill the rows.
     */
    @Test
    public void aTallTileKeepsItsTwoRows() {
        pickTheFirstTwoDays();
        Map<String, Post> named = new HashMap<>();
        week(named);
        Tile tall = new Tile(named.get("first"), 2, 1);
        Tile out = new Tile(named.get("after"));
        Tile a = new Tile(named.get("middle"));
        Tile b = new Tile(named.get("first"));
        Tile c = new Tile(named.get("middle"));
        Section hero = placed("hero", 2,
                tall, new Cell(0, 0), out, new Cell(0, 1), a, new Cell(0, 2), b, new Cell(1, 1), c, new Cell(1, 2));

        Section kept = (Section) SearchDates.keptSections(Collections.singletonList(hero), MODEL).get(0);

        assertEquals(Arrays.asList(tall, a, b, c), kept.tiles);
        assertEquals(new Cell(0, 0), kept.at(tall));
        assertEquals(new Cell(0, 1), kept.at(a));
        assertEquals(new Cell(0, 2), kept.at(b));
        assertEquals("the tall tile still fills the first column of the second row", new Cell(1, 1), kept.at(c));
        assertEquals(2, kept.rows);

        Tile gone = new Tile(named.get("before"), 2, 1);
        Section smallOnly = (Section) SearchDates.keptSections(Collections.singletonList(placed("hero", 2,
                gone, new Cell(0, 0), a, new Cell(0, 1), b, new Cell(0, 2), c, new Cell(1, 1), out, new Cell(1, 2))), MODEL).get(0);
        assertEquals(Arrays.asList(a, b, c), smallOnly.tiles);
        assertEquals(new Cell(0, 0), smallOnly.at(a));
        assertEquals(new Cell(0, 1), smallOnly.at(b));
        assertEquals(new Cell(0, 2), smallOnly.at(c));
        assertEquals(1, smallOnly.rows);
    }

    /** A tile as wide as the grid keeps a row to itself, and the posts after it start on the next one. */
    @Test
    public void aWholeRowTileKeepsItsRow() {
        pickTheFirstTwoDays();
        Map<String, Post> named = new HashMap<>();
        week(named);
        Tile header = new Tile("a header", 1, -1);
        Section block = placed("block", 2,
                header, new Cell(0, 0),
                new Tile(named.get("after")), new Cell(1, 0),
                new Tile(named.get("first")), new Cell(1, 1),
                new Tile(named.get("middle")), new Cell(1, 2));

        List<?> kept = SearchDates.keptSections(Collections.singletonList(block), MODEL);

        assertEquals("block: a header@(0, 0) first@(1, 0) middle@(1, 1) rows 2", laidOut(kept.get(0), named));
    }

    /** A section whose dated posts are all out of range keeps a tile with no date, which never goes. */
    @Test
    public void aTileWithNoDateKeepsItsSection() {
        pickTheFirstTwoDays();
        Map<String, Post> named = new HashMap<>();
        week(named);
        Section row = grid("row", 3, new Tile(named.get("before")), new Tile(new Post(null)), new Tile(named.get("after")));

        List<?> kept = SearchDates.keptSections(Collections.singletonList(row), MODEL);

        assertEquals(1, kept.size());
        assertEquals(1, ((Section) kept.get(0)).tiles.size());
        assertEquals(new Cell(0, 0), ((Section) kept.get(0)).at(((Section) kept.get(0)).tiles.get(0)));
    }

    /** Picked the other way round, the days still cover the same range. */
    @Test
    public void sectionsTakeTheDaysEitherWayRound() {
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        Settings.SEARCH_DATE_FROM.save("2026-11-03");
        Settings.SEARCH_DATE_TO.save("2026-11-02");
        Map<String, Post> named = new HashMap<>();
        List<Object> sections = sections(named);
        List<?> kept = SearchDates.keptSections(sections, MODEL);
        assertEquals(4, kept.size());
        assertEquals("mixed: first@(0, 0) rows 1", laidOut(kept.get(2), named));
    }

    /** On with every post in range, the builder answers Instagram's own list. */
    @Test
    public void sectionsAllInRangeAnswerTheSameList() {
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        Settings.SEARCH_DATE_FROM.save("2026-11-01");
        Settings.SEARCH_DATE_TO.save("2026-11-04");
        List<Object> sections = sections(new HashMap<>());
        assertSame(sections, SearchDates.keptSections(sections, MODEL));
    }

    /** Before the patch fills the readers and makers, no section has tiles, so the real hook answers Instagram's list. */
    @Test
    public void unfilledReadersKeepEverySection() {
        pickTheFirstTwoDays();
        List<Object> sections = sections(new HashMap<>());
        Object tile = ((Section) sections.get(1)).tiles.get(0);
        assertNull(SearchDateReader.sectionTiles(sections.get(1)));
        assertNull(SearchDateReader.tileTakenAt(tile));
        assertNull(SearchDateReader.tilePlace(sections.get(1), tile));
        assertNull(SearchDateReader.cell(0, 0));
        assertNull(SearchDateReader.section(sections.get(1), Collections.singletonList(tile), Collections.emptyMap(), 1));
        assertSame(sections, SearchDates.keepSections(sections));
    }

    /**
     * A read that throws, or a section Instagram won't make, answers Instagram's list and is
     * reported; null and empty lists pass untouched.
     */
    @Test
    public void aSectionThrowFailsOpenAndIsReported() {
        pickTheFirstTwoDays();
        List<Object> sections = sections(new HashMap<>());
        assertSame(sections, SearchDates.keptSections(sections, new Model() {
            @Override
            public Long takenAt(Object tile) {
                throw new IllegalStateException("read");
            }
        }));
        String missing = HookStatus.missing(FamilyNames.EXPLORE_GRID).toString();
        assertTrue(missing, missing.contains("'" + SearchDates.POSTS + "'"));

        HookStatus.clear();
        assertSame(sections, SearchDates.keptSections(sections, new Model() {
            @Override
            public Object section(Object like, List<Object> tiles, Map<Object, Object> cells, int rows) {
                return new Section("refused", tiles, Collections.emptyMap(), rows);
            }
        }));
        missing = HookStatus.missing(FamilyNames.EXPLORE_GRID).toString();
        assertTrue(missing, missing.contains("'" + SearchDates.POSTS + "'"));

        assertNull(SearchDates.keepSections(null));
        List<Object> empty = new ArrayList<>();
        assertSame(empty, SearchDates.keepSections(empty));
    }
}
