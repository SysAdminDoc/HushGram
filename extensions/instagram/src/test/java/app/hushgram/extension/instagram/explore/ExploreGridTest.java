/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;

/** When Hide the Explore grid empties an Explore page and hides its load more row. */
@RunWith(RobolectricTestRunner.class)
public class ExploreGridTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @Before
    public void switchOn() {
        Settings.HIDE_EXPLORE_GRID.save(true);
    }

    @After
    public void switchBack() {
        Settings.HIDE_EXPLORE_GRID.resetToDefault();
    }

    @Test
    public void aPageIsEmptiedWhileTheSwitchIsOn() {
        assertTrue(ExploreGrid.hide(Arrays.asList("section", "section")));
        assertTrue(ExploreGrid.hide(Collections.emptyList()));
        assertTrue(ExploreGrid.hide(null));
    }

    @Test
    public void withTheSwitchOffThePageStays() {
        Settings.HIDE_EXPLORE_GRID.save(false);
        try {
            assertFalse(ExploreGrid.hide(Arrays.asList("section", "section")));
        } finally {
            Settings.HIDE_EXPLORE_GRID.save(true);
        }
    }

    /** With the switch on, Explore's load more row hides and any other list keeps its own. */
    @Test
    public void onlyExploresLoadMoreRowGoes() {
        Object explore = new Object();
        Object location = new Object();
        ExploreGrid.track(explore);

        assertEquals(0, ExploreGrid.loadMoreRow(explore, 1));
        assertEquals(0, ExploreGrid.loadMoreRow(explore, 0));
        assertEquals(1, ExploreGrid.loadMoreRow(location, 1));
        assertEquals(0, ExploreGrid.loadMoreRow(location, 0));
        assertEquals(1, ExploreGrid.loadMoreRow(null, 1));
    }

    @Test
    public void withTheSwitchOffExploreKeepsItsRow() {
        Object explore = new Object();
        ExploreGrid.track(explore);
        Settings.HIDE_EXPLORE_GRID.save(false);
        try {
            assertEquals(1, ExploreGrid.loadMoreRow(explore, 1));
            assertEquals(0, ExploreGrid.loadMoreRow(explore, 0));
        } finally {
            Settings.HIDE_EXPLORE_GRID.save(true);
        }
    }

    /** Stands in for Instagram's Explore layouts, an enum keeping the server's names. */
    enum StockLayout {
        MEDIA_GRID, ONE_BY_TWO_LEFT, ONE_BY_TWO_RIGHT_WITH_AD, TWO_BY_TWO_RIGHT, MEMORY_GRID_ONE_BY_TWO_LEFT,
        FULL_WIDTH, TWO_BY_ONE_LEFT, TWO_BY_ONE_RIGHT, FULL_WIDTH_WITH_NESTED, DYNAMIC_GRID
    }

    /** Stands in for an Explore page's section, DiscoverySection: its item info, content and layout. */
    static final class StockSection {
        final Object info = new Object();
        final Object content = new Object();
        final StockLayout layout;

        StockSection(StockLayout layout) {
            this.layout = layout;
        }

        @Override
        public String toString() {
            return layout.name();
        }
    }

    private static List<Object> page(StockLayout... layouts) {
        List<Object> sections = new ArrayList<>();
        for (StockLayout layout : layouts) sections.add(new StockSection(layout));
        return sections;
    }

    /** #880: with Hide tall reels in Explore on, the sections built around a tall reel leave the page and the rest stay in order. */
    @Test
    public void tallReelSectionsLeaveThePage() {
        Settings.HIDE_EXPLORE_GRID.save(false);
        Settings.HIDE_EXPLORE_TALL_REELS.save(true);
        try {
            List<Object> sections = page(StockLayout.MEDIA_GRID, StockLayout.ONE_BY_TWO_LEFT, StockLayout.TWO_BY_TWO_RIGHT,
                    StockLayout.ONE_BY_TWO_RIGHT_WITH_AD, StockLayout.MEMORY_GRID_ONE_BY_TWO_LEFT, StockLayout.MEDIA_GRID);

            assertFalse(ExploreGrid.hide(sections));
            assertEquals("[MEDIA_GRID, TWO_BY_TWO_RIGHT, MEMORY_GRID_ONE_BY_TWO_LEFT, MEDIA_GRID]", sections.toString());
        } finally {
            Settings.HIDE_EXPLORE_TALL_REELS.resetToDefault();
            Settings.HIDE_EXPLORE_GRID.save(true);
        }
    }

    @Test
    public void withTheTallSwitchOffEverySectionStays() {
        Settings.HIDE_EXPLORE_GRID.save(false);
        try {
            List<Object> sections = page(StockLayout.MEDIA_GRID, StockLayout.ONE_BY_TWO_LEFT);
            assertFalse(ExploreGrid.hide(sections));
            assertEquals("[MEDIA_GRID, ONE_BY_TWO_LEFT]", sections.toString());
        } finally {
            Settings.HIDE_EXPLORE_GRID.save(true);
        }
    }

    /** A page of nothing but tall reels keeps them: an empty page leaves Explore on its loading placeholder. */
    @Test
    public void aPageOfOnlyTallReelsStaysWhole() {
        Settings.HIDE_EXPLORE_GRID.save(false);
        Settings.HIDE_EXPLORE_TALL_REELS.save(true);
        try {
            List<Object> sections = page(StockLayout.ONE_BY_TWO_LEFT, StockLayout.ONE_BY_TWO_RIGHT_WITH_AD);
            assertFalse(ExploreGrid.hide(sections));
            assertEquals(2, sections.size());
        } finally {
            Settings.HIDE_EXPLORE_TALL_REELS.resetToDefault();
            Settings.HIDE_EXPLORE_GRID.save(true);
        }
    }

    /** Sections the code can't read, and a list Instagram made fixed, stay as they are. Nothing throws. */
    @Test
    public void oddSectionsAndFixedListsStay() {
        Settings.HIDE_EXPLORE_GRID.save(false);
        Settings.HIDE_EXPLORE_TALL_REELS.save(true);
        try {
            List<Object> strangers = new ArrayList<>(Arrays.asList("section", null, 7));
            assertFalse(ExploreGrid.hide(strangers));
            assertEquals(3, strangers.size());

            List<Object> fixed = Collections.unmodifiableList(page(StockLayout.MEDIA_GRID, StockLayout.ONE_BY_TWO_LEFT));
            assertFalse(ExploreGrid.hide(fixed));
            assertEquals(2, fixed.size());
        } finally {
            Settings.HIDE_EXPLORE_TALL_REELS.resetToDefault();
            Settings.HIDE_EXPLORE_GRID.save(true);
        }
    }

    /** Hide the Explore grid wins: the page is emptied whole and its sections aren't sorted first. */
    @Test
    public void hidingTheGridWinsOverTheTallSwitch() {
        Settings.HIDE_EXPLORE_TALL_REELS.save(true);
        Settings.HIDE_EXPLORE_WIDE_VIDEOS.save(true);
        try {
            List<Object> sections = page(StockLayout.MEDIA_GRID, StockLayout.ONE_BY_TWO_LEFT, StockLayout.FULL_WIDTH);
            assertTrue(ExploreGrid.hide(sections));
            assertEquals(3, sections.size());
        } finally {
            Settings.HIDE_EXPLORE_TALL_REELS.resetToDefault();
            Settings.HIDE_EXPLORE_WIDE_VIDEOS.resetToDefault();
        }
    }

    /** #985: with Hide wide videos in Explore on, the wide video sections leave the page and the rest stay in order. */
    @Test
    public void wideVideoSectionsLeaveThePage() {
        Settings.HIDE_EXPLORE_GRID.save(false);
        Settings.HIDE_EXPLORE_WIDE_VIDEOS.save(true);
        FeedFilterCounters.clear();
        try {
            List<Object> sections = page(StockLayout.MEDIA_GRID, StockLayout.FULL_WIDTH, StockLayout.TWO_BY_TWO_RIGHT,
                    StockLayout.TWO_BY_ONE_LEFT, StockLayout.ONE_BY_TWO_LEFT, StockLayout.FULL_WIDTH_WITH_NESTED,
                    StockLayout.TWO_BY_ONE_RIGHT, StockLayout.DYNAMIC_GRID);

            assertFalse(ExploreGrid.hide(sections));
            assertEquals("tall reels and nested sections stay with only the wide switch on",
                    "[MEDIA_GRID, TWO_BY_TWO_RIGHT, ONE_BY_TWO_LEFT, FULL_WIDTH_WITH_NESTED, DYNAMIC_GRID]",
                    sections.toString());
            String line = String.join("\n", FeedFilterCounters.report());
            assertTrue(line, line.startsWith(ExploreGrid.ROUTE + ": 1 lists, 8 items, 3 removed"));
            assertTrue(line, line.contains("Removed: wide video 3"));
            assertTrue("every layout the page held is named", line.contains("FULL_WIDTH 1") && line.contains("TWO_BY_ONE_LEFT 1")
                    && line.contains("TWO_BY_ONE_RIGHT 1") && line.contains("MEDIA_GRID 1"));
        } finally {
            Settings.HIDE_EXPLORE_WIDE_VIDEOS.resetToDefault();
            Settings.HIDE_EXPLORE_GRID.save(true);
            FeedFilterCounters.clear();
        }
    }

    /** With the wide switch off nothing leaves, and the page's layouts are still counted for a report. */
    @Test
    public void withTheWideSwitchOffWideVideosStayAndAreCounted() {
        Settings.HIDE_EXPLORE_GRID.save(false);
        FeedFilterCounters.clear();
        try {
            List<Object> sections = page(StockLayout.MEDIA_GRID, StockLayout.FULL_WIDTH, StockLayout.FULL_WIDTH);
            assertFalse(ExploreGrid.hide(sections));
            assertEquals("[MEDIA_GRID, FULL_WIDTH, FULL_WIDTH]", sections.toString());
            String line = String.join("\n", FeedFilterCounters.report());
            assertTrue(line, line.startsWith(ExploreGrid.ROUTE + ": 1 lists, 3 items, 0 removed"));
            assertTrue(line, line.contains("Kinds: FULL_WIDTH 2, MEDIA_GRID 1"));
        } finally {
            Settings.HIDE_EXPLORE_GRID.save(true);
            FeedFilterCounters.clear();
        }
    }

    /** Both switches on take both kinds out, and the line says how many went for each. */
    @Test
    public void bothSwitchesTakeBothKinds() {
        Settings.HIDE_EXPLORE_GRID.save(false);
        Settings.HIDE_EXPLORE_TALL_REELS.save(true);
        Settings.HIDE_EXPLORE_WIDE_VIDEOS.save(true);
        FeedFilterCounters.clear();
        try {
            List<Object> sections = page(StockLayout.ONE_BY_TWO_LEFT, StockLayout.MEDIA_GRID, StockLayout.TWO_BY_ONE_RIGHT,
                    StockLayout.ONE_BY_TWO_RIGHT_WITH_AD, StockLayout.TWO_BY_TWO_RIGHT);
            assertFalse(ExploreGrid.hide(sections));
            assertEquals("[MEDIA_GRID, TWO_BY_TWO_RIGHT]", sections.toString());
            String line = String.join("\n", FeedFilterCounters.report());
            assertTrue(line, line.contains("5 items, 3 removed"));
            assertTrue(line, line.contains("Removed: tall reel 2, wide video 1"));
        } finally {
            Settings.HIDE_EXPLORE_TALL_REELS.resetToDefault();
            Settings.HIDE_EXPLORE_WIDE_VIDEOS.resetToDefault();
            Settings.HIDE_EXPLORE_GRID.save(true);
            FeedFilterCounters.clear();
        }
    }

    /** A page of nothing but wide videos keeps them, the way a page of only tall reels does. */
    @Test
    public void aPageOfOnlyWideVideosStaysWhole() {
        Settings.HIDE_EXPLORE_GRID.save(false);
        Settings.HIDE_EXPLORE_WIDE_VIDEOS.save(true);
        try {
            List<Object> sections = page(StockLayout.FULL_WIDTH, StockLayout.TWO_BY_ONE_LEFT);
            assertFalse(ExploreGrid.hide(sections));
            assertEquals(2, sections.size());
            List<Object> mixed = page(StockLayout.FULL_WIDTH, StockLayout.ONE_BY_TWO_LEFT);
            assertFalse(ExploreGrid.hide(mixed));
            assertEquals("the tall switch is off, so the tall reel holds the page", "[ONE_BY_TWO_LEFT]", mixed.toString());
        } finally {
            Settings.HIDE_EXPLORE_WIDE_VIDEOS.resetToDefault();
            Settings.HIDE_EXPLORE_GRID.save(true);
        }
    }

    /** Only the three wide layouts count as wide: no near name or nested full-width section. */
    @Test
    public void onlyTheThreeWideLayoutsAreWide() throws Exception {
        assertTrue(ExploreGrid.isWide(new StockSection(StockLayout.FULL_WIDTH)));
        assertTrue(ExploreGrid.isWide(new StockSection(StockLayout.TWO_BY_ONE_LEFT)));
        assertTrue(ExploreGrid.isWide(new StockSection(StockLayout.TWO_BY_ONE_RIGHT)));
        for (StockLayout other : new StockLayout[]{StockLayout.FULL_WIDTH_WITH_NESTED, StockLayout.MEDIA_GRID,
                StockLayout.DYNAMIC_GRID, StockLayout.TWO_BY_TWO_RIGHT, StockLayout.ONE_BY_TWO_LEFT}) {
            assertFalse(other.name(), ExploreGrid.isWide(new StockSection(other)));
        }
        assertFalse(ExploreGrid.isWide("section"));
        assertFalse(ExploreGrid.isWide(null));
    }
}
