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

    /** An item of the For you tab holding a post, the way the tab's setter reads one. */
    static final class Tile {
        final Post post;

        Tile(Post post) {
            this.post = post;
        }
    }

    /** A section of the For you tab: a row of tiles, the way the tab's section builder holds them. */
    static final class Section {
        final List<Object> tiles;

        Section(Object... tiles) {
            this.tiles = tiles == null ? null : Arrays.asList(tiles);
        }
    }

    /** Stands in for the tile reader the patch fills: a tile's post, dated. */
    private static final Function<Object, Long> TILE_DATED = tile -> tile instanceof Tile ? DATED.apply(((Tile) tile).post) : null;

    /** Stands in for the section reader the patch fills: a section's tiles. */
    private static final Function<Object, List<?>> TILES = section -> section instanceof Section ? ((Section) section).tiles : null;

    /**
     * The week's posts as For you sections, in a list Instagram won't let anyone change: a row of
     * accounts, a row inside the picked days, a row with one post before them, a row after them, and
     * a section that holds no tiles.
     */
    private List<Object> sections(Map<String, Post> named) {
        week(named);
        return Collections.unmodifiableList(Arrays.asList(
                new Section("an account", "another account"),
                new Section(new Tile(named.get("first")), new Tile(named.get("middle"))),
                new Section(new Tile(named.get("before")), new Tile(named.get("first"))),
                new Section(new Tile(named.get("after"))),
                new Section((Object[]) null)));
    }

    /** Off, the builder answers Instagram's own list, and the hook still counts as reached. */
    @Test
    public void sectionsOffAnswerTheSameList() {
        Settings.SEARCH_DATE_FROM.save("2026-11-02");
        Settings.SEARCH_DATE_TO.save("2026-11-03");
        List<Object> sections = sections(new HashMap<>());
        assertSame(sections, SearchDates.keptSections(sections, TILES, TILE_DATED));
        assertTrue(HookStatus.missing(FamilyNames.EXPLORE_GRID).toString(), HookStatus.missing(FamilyNames.EXPLORE_GRID).isEmpty());
    }

    /**
     * On, the builder answers a copy without each section holding a post outside the picked days,
     * whole, so its in range post goes too; the accounts and the empty section stay, and
     * Instagram's list stays whole.
     */
    @Test
    public void sectionsOnAnswerAFilteredCopyAndInstagramsListStays() {
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        Settings.SEARCH_DATE_FROM.save("2026-11-02");
        Settings.SEARCH_DATE_TO.save("2026-11-03");
        List<Object> sections = sections(new HashMap<>());
        List<Object> before = new ArrayList<>(sections);

        List<?> kept = SearchDates.keptSections(sections, TILES, TILE_DATED);

        assertEquals(Arrays.asList(before.get(0), before.get(1), before.get(4)), kept);
        assertEquals(before, sections);
        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains("3 removed"));
    }

    /** Picked the other way round, the days still cover the same range. */
    @Test
    public void sectionsTakeTheDaysEitherWayRound() {
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        Settings.SEARCH_DATE_FROM.save("2026-11-03");
        Settings.SEARCH_DATE_TO.save("2026-11-02");
        List<Object> sections = sections(new HashMap<>());
        assertEquals(Arrays.asList(sections.get(0), sections.get(1), sections.get(4)),
                SearchDates.keptSections(sections, TILES, TILE_DATED));
    }

    /** On with every post in range, the builder answers Instagram's own list. */
    @Test
    public void sectionsAllInRangeAnswerTheSameList() {
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        Settings.SEARCH_DATE_FROM.save("2026-11-01");
        Settings.SEARCH_DATE_TO.save("2026-11-04");
        List<Object> sections = sections(new HashMap<>());
        assertSame(sections, SearchDates.keptSections(sections, TILES, TILE_DATED));
    }

    /** Before the patch fills the readers no section has tiles and no tile a date, so the real hook answers Instagram's list. */
    @Test
    public void unfilledReadersKeepEverySection() {
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        Settings.SEARCH_DATE_FROM.save("2026-11-02");
        Settings.SEARCH_DATE_TO.save("2026-11-03");
        List<Object> sections = sections(new HashMap<>());
        assertNull(SearchDateReader.sectionTiles(sections.get(1)));
        assertNull(SearchDateReader.tileTakenAt(((Section) sections.get(1)).tiles.get(0)));
        assertSame(sections, SearchDates.keepSections(sections));
    }

    /** A read that throws answers Instagram's list and is reported; null and empty lists pass untouched. */
    @Test
    public void aSectionThrowFailsOpenAndIsReported() {
        Settings.FILTER_SEARCH_BY_DATE.save(true);
        Settings.SEARCH_DATE_FROM.save("2026-11-02");
        Settings.SEARCH_DATE_TO.save("2026-11-03");
        List<Object> sections = sections(new HashMap<>());
        assertSame(sections, SearchDates.keptSections(sections, TILES, tile -> {
            throw new IllegalStateException("read");
        }));
        String missing = HookStatus.missing(FamilyNames.EXPLORE_GRID).toString();
        assertTrue(missing, missing.contains("'" + SearchDates.POSTS + "'"));

        assertNull(SearchDates.keepSections(null));
        List<Object> empty = new ArrayList<>();
        assertSame(empty, SearchDates.keepSections(empty));
    }
}
