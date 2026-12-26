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
        ExploreModel.reader = ExploreModel.PATCHED;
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
        FULL_WIDTH, TWO_BY_ONE_LEFT, TWO_BY_ONE_RIGHT, FULL_WIDTH_WITH_NESTED, DYNAMIC_GRID, MEDIA_GRID_WITH_AD,
        DYNAMIC_GRID_WITH_AD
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

    /** ExploreGrid's ITEM_ROUTE, spelled out so these tests also run against the grid before #985. */
    private static final String ITEMS = "Explore grid items";

    /** Stands in for a grid section's content, 457's LX/087C: its grid's items and the item its ad takes the place of. */
    static final class StockContent {
        final List<Object> medias = new ArrayList<>();
        Integer adSlot;
    }

    /** Stands in for an Explore item, 457's LX/087G, holding its post. */
    static final class StockItem {
        final String name;
        final StockMedia media;

        StockItem(String name, StockMedia media) {
            this.name = name;
            this.media = media;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** Stands in for a post, with what Media's getters answer. */
    static final class StockMedia {
        final Integer type;
        final Integer width;
        final Integer height;
        final String product;
        final String title;
        final Double seconds;
        /** Whether the post carries Instagram's AI label, as AiLabeledReels reads it. */
        boolean aiLabel;

        StockMedia(Integer type, Integer width, Integer height, String product, String title, Double seconds) {
            this.type = type;
            this.width = width;
            this.height = height;
            this.product = product;
            this.title = title;
            this.seconds = seconds;
        }
    }

    /** A post like [base] carrying Instagram's AI label. */
    private static StockMedia aiLabeled(StockMedia base) {
        StockMedia labeled = new StockMedia(base.type, base.width, base.height, base.product, base.title, base.seconds);
        labeled.aiLabel = true;
        return labeled;
    }

    private static StockMedia video(int width, int height) {
        return new StockMedia(2, width, height, "feed", null, 20.0);
    }

    private static StockMedia photo(int width, int height) {
        return new StockMedia(1, width, height, "feed", null, null);
    }

    private static StockMedia reel(int width, int height) {
        return new StockMedia(2, width, height, "clips", null, 30.0);
    }

    private static final StockMedia WIDE = video(1920, 1080);
    private static final StockMedia SQUARE = video(1080, 1080);
    private static final StockMedia TALL = video(1080, 1920);
    private static final StockMedia PHOTO = photo(1080, 1350);

    /** Stands in for a grid section, 457's LX/06CV: its item info, its content and its layout. */
    static final class StockGridSection {
        final Object info = new Object();
        final StockContent content = new StockContent();
        final StockLayout layout;

        StockGridSection(StockLayout layout) {
            this.layout = layout;
        }

        @Override
        public String toString() {
            return layout.name() + content.medias;
        }
    }

    /** A grid section of [medias], each item named by its place, with its ad in place of item [ad] when it isn't null. */
    private static StockGridSection grid(StockLayout layout, Integer ad, StockMedia... medias) {
        StockGridSection section = new StockGridSection(layout);
        for (int i = 0; i < medias.length; i++) section.content.medias.add(new StockItem(String.valueOf(i), medias[i]));
        section.content.adSlot = ad;
        return section;
    }

    /** Reads the stand-ins the way the patch's bridges read Instagram's classes. */
    static final class StockReader implements ExploreModel.Reader {
        @Override
        public Class<?> contentType() {
            return StockContent.class;
        }

        @Override
        public List<?> items(Object content) {
            return ((StockContent) content).medias;
        }

        @Override
        public Integer adSlot(Object content) {
            return ((StockContent) content).adSlot;
        }

        @Override
        public void setAdSlot(Object content, Integer slot) {
            ((StockContent) content).adSlot = slot;
        }

        @Override
        public Object media(Object item) {
            return ((StockItem) item).media;
        }

        @Override
        public Integer mediaType(Object media) {
            return ((StockMedia) media).type;
        }

        @Override
        public Integer width(Object media) {
            return ((StockMedia) media).width;
        }

        @Override
        public Integer height(Object media) {
            return ((StockMedia) media).height;
        }

        @Override
        public String productType(Object media) {
            return ((StockMedia) media).product;
        }

        @Override
        public String longformTitle(Object media) {
            return ((StockMedia) media).title;
        }

        @Override
        public Double duration(Object media) {
            return ((StockMedia) media).seconds;
        }

        @Override
        public boolean aiLabeled(Object media) {
            return ((StockMedia) media).aiLabel;
        }
    }

    /** The report's line for [route], or "" when it has none. */
    private static String line(String route) {
        for (String line : FeedFilterCounters.report()) {
            if (line.startsWith(route + ": ")) return line;
        }
        return "";
    }

    /** Runs [check] on a kept grid with Hide wide videos in Explore set to [wide], the stand-in reader in, and the counters clear. */
    private static void withWideSwitch(boolean wide, Runnable check) {
        Settings.HIDE_EXPLORE_GRID.save(false);
        Settings.HIDE_EXPLORE_WIDE_VIDEOS.save(wide);
        ExploreModel.reader = new StockReader();
        FeedFilterCounters.clear();
        try {
            check.run();
        } finally {
            Settings.HIDE_EXPLORE_WIDE_VIDEOS.resetToDefault();
            Settings.HIDE_EXPLORE_GRID.save(true);
            ExploreModel.reader = ExploreModel.PATCHED;
            FeedFilterCounters.clear();
        }
    }

    /**
     * Runs [check] on a kept grid with Hide AI-labeled reels on and Hide AI-labeled posts on Home set
     * to [posts], the wide switch off, the stand-in reader in, and the counters clear.
     */
    private static void withLabelSwitch(boolean posts, Runnable check) {
        Settings.HIDE_EXPLORE_GRID.save(false);
        Settings.HIDE_AI_LABELED_REELS.save(true);
        Settings.HIDE_AI_LABELED_POSTS.save(posts);
        ExploreModel.reader = new StockReader();
        FeedFilterCounters.clear();
        try {
            check.run();
        } finally {
            Settings.HIDE_AI_LABELED_REELS.resetToDefault();
            Settings.HIDE_AI_LABELED_POSTS.resetToDefault();
            Settings.HIDE_EXPLORE_GRID.save(true);
            ExploreModel.reader = ExploreModel.PATCHED;
            FeedFilterCounters.clear();
        }
    }

    /**
     * #174: with Hide AI-labeled posts on Home, a grid section's posts carrying Instagram's AI label
     * leave it, and so do the posts at its end that keep its last row full. A section laid out around
     * a tall reel keeps its tiles.
     */
    @Test
    public void aiLabeledPostsLeaveAGridSection() {
        withLabelSwitch(true, () -> {
            StockGridSection grid = grid(StockLayout.MEDIA_GRID, null,
                    PHOTO, aiLabeled(PHOTO), SQUARE, PHOTO, aiLabeled(reel(1080, 1920)), TALL, PHOTO);
            StockGridSection tall = grid(StockLayout.ONE_BY_TWO_LEFT, null, aiLabeled(PHOTO), PHOTO, PHOTO);
            List<Object> sections = new ArrayList<>(Arrays.asList(grid, tall));

            assertFalse(ExploreGrid.hide(sections));
            assertEquals("[MEDIA_GRID[0, 2, 3, 5], ONE_BY_TWO_LEFT[0, 1, 2]]", sections.toString());
            String items = line(ITEMS);
            assertTrue(items, items.startsWith(ITEMS + ": 1 lists, 7 items, 3 removed"));
            assertTrue(items, items.contains("AI label 2") && items.contains("row fill 1"));
        });
    }

    /** #174: a grid section whose posts all carry the label goes whole, counted on the page's line. */
    @Test
    public void aGridSectionOfOnlyAiLabeledPostsGoesWhole() {
        withLabelSwitch(true, () -> {
            List<Object> sections = new ArrayList<>(Arrays.asList(
                    grid(StockLayout.MEDIA_GRID_WITH_AD, 1, aiLabeled(PHOTO), PHOTO, aiLabeled(SQUARE)),
                    grid(StockLayout.DYNAMIC_GRID, null, PHOTO, SQUARE, TALL)));

            assertFalse(ExploreGrid.hide(sections));
            assertEquals("[DYNAMIC_GRID[0, 1, 2]]", sections.toString());
            String page = line(ExploreGrid.ROUTE);
            assertTrue(page, page.contains("1 removed") && page.contains("Removed: AI label 1"));
        });
    }

    /** #174: with only Hide AI-labeled reels on, Explore's labeled posts stay. */
    @Test
    public void withOnlyTheReelsSwitchLabeledPostsStay() {
        withLabelSwitch(false, () -> {
            StockGridSection grid = grid(StockLayout.MEDIA_GRID, null, aiLabeled(PHOTO), PHOTO, aiLabeled(SQUARE));
            List<Object> sections = new ArrayList<>(Arrays.asList(grid, new StockSection(StockLayout.ONE_BY_TWO_LEFT)));

            assertFalse(ExploreGrid.hide(sections));
            assertEquals("[MEDIA_GRID[0, 1, 2], ONE_BY_TWO_LEFT]", sections.toString());
            String items = line(ITEMS);
            assertTrue(items, items.startsWith(ITEMS + ": 1 lists, 3 items, 0 removed"));
        });
    }

    /**
     * #985: a wide video among a grid section's square tiles leaves the section, and so do the posts
     * at its end that make what left whole rows, so the grid closes up with its last row as full as
     * it came. A reel shot wide stays.
     */
    @Test
    public void wideVideosLeaveAGridSectionAndItClosesUp() {
        withWideSwitch(true, () -> {
            StockGridSection grid = grid(StockLayout.MEDIA_GRID, null,
                    SQUARE, PHOTO, WIDE, photo(1080, 1080), TALL, WIDE, PHOTO, reel(1920, 1080), PHOTO);
            List<Object> sections = new ArrayList<>(Arrays.asList(grid, new StockSection(StockLayout.ONE_BY_TWO_LEFT)));

            assertFalse(ExploreGrid.hide(sections));
            assertEquals("[MEDIA_GRID[0, 1, 3, 4, 6, 7], ONE_BY_TWO_LEFT]", sections.toString());
            String items = line(ITEMS);
            assertTrue(items, items.startsWith(ITEMS + ": 1 lists, 9 items, 3 removed"));
            assertTrue(items, items.contains("wide video 2") && items.contains("row fill 1"));
            String page = line(ExploreGrid.ROUTE);
            assertTrue("no section left the page: " + page, page.startsWith(ExploreGrid.ROUTE + ": 1 lists, 2 items, 0 removed"));
        });
    }

    /** #985: the item an ad takes the place of never leaves, and the ad's place moves down past the items that left before it. */
    @Test
    public void theAdKeepsItsTileAndMovesUp() {
        withWideSwitch(true, () -> {
            StockGridSection grid = grid(StockLayout.MEDIA_GRID_WITH_AD, 4, SQUARE, WIDE, TALL, PHOTO, WIDE, PHOTO);
            List<Object> sections = new ArrayList<>(Arrays.asList(grid, new StockSection(StockLayout.TWO_BY_TWO_RIGHT)));

            assertFalse(ExploreGrid.hide(sections));
            assertEquals("[MEDIA_GRID_WITH_AD[0, 2, 4], TWO_BY_TWO_RIGHT]", sections.toString());
            assertEquals("the ad's place follows its item", Integer.valueOf(2), grid.content.adSlot);
            String items = line(ITEMS);
            assertTrue(items, items.contains("3 removed") && items.contains("wide video 1") && items.contains("row fill 2"));
        });
    }

    /** #985: a grid section left with nothing but its ad's place goes whole, and the page's line counts it with the wide sections. */
    @Test
    public void aGridSectionOfOnlyWideVideosGoesWhole() {
        withWideSwitch(true, () -> {
            List<Object> sections = new ArrayList<>(Arrays.asList(
                    grid(StockLayout.MEDIA_GRID, null, WIDE, WIDE, WIDE),
                    grid(StockLayout.MEDIA_GRID_WITH_AD, 2, WIDE, WIDE, PHOTO),
                    grid(StockLayout.DYNAMIC_GRID, null, PHOTO, SQUARE, TALL)));

            assertFalse(ExploreGrid.hide(sections));
            assertEquals("[DYNAMIC_GRID[0, 1, 2]]", sections.toString());
            String page = line(ExploreGrid.ROUTE);
            assertTrue(page, page.contains("2 removed") && page.contains("Removed: wide video 2"));
            String items = line(ITEMS);
            assertTrue(items, items.startsWith(ITEMS + ": 3 lists, 9 items, 5 removed") && items.contains("wide video 5"));
        });
    }

    /**
     * #985: with the switch off nothing leaves, and the grid items' line counts each mark a post
     * carries: wide (a video or not), a long video's title, over three minutes, and its product type,
     * by Instagram's name when it's a plain word.
     */
    @Test
    public void itemMarksAreCountedWithTheSwitchOff() {
        withWideSwitch(false, () -> {
            StockGridSection grid = grid(StockLayout.MEDIA_GRID, null,
                    WIDE, photo(1080, 566), new StockMedia(2, null, null, "igtv", "A long one", 600.0),
                    reel(1080, 1920), new StockMedia(2, 1080, 1080, "Not a Word!", null, 10.0));
            List<Object> sections = new ArrayList<>(Arrays.asList(grid, new StockSection(StockLayout.ONE_BY_TWO_LEFT)));

            assertFalse(ExploreGrid.hide(sections));
            assertEquals("[MEDIA_GRID[0, 1, 2, 3, 4], ONE_BY_TWO_LEFT]", sections.toString());
            String items = line(ITEMS);
            assertTrue(items, items.startsWith(ITEMS + ": 1 lists, 5 items, 0 removed"));
            for (String mark : new String[]{"landscape video 1", "landscape 1", "long form 1", "over 3 min 1",
                    "product feed 2", "product igtv 1", "product clips 1", "product other 1"}) {
                assertTrue(mark + " in " + items, items.contains(mark));
            }
            assertFalse("only fixed words and plain product names: " + items, items.contains("A long one") || items.contains("Not a Word"));
            String page = line(ExploreGrid.ROUTE);
            assertTrue("the layouts keep their own line: " + page, page.contains("Kinds: MEDIA_GRID 1, ONE_BY_TWO_LEFT 1"));
        });
    }

    /** #985: a page whose grid would leave whole keeps it, items and all, as a page of only wide sections does. */
    @Test
    public void aPageOfOnlyAWideGridStaysWhole() {
        withWideSwitch(true, () -> {
            List<Object> alone = new ArrayList<>(Arrays.asList(grid(StockLayout.MEDIA_GRID, null, WIDE, WIDE, WIDE)));
            assertFalse(ExploreGrid.hide(alone));
            assertEquals("[MEDIA_GRID[0, 1, 2]]", alone.toString());

            List<Object> withWide = new ArrayList<>(Arrays.asList(
                    grid(StockLayout.DYNAMIC_GRID, null, WIDE, WIDE, WIDE), new StockSection(StockLayout.FULL_WIDTH)));
            assertFalse(ExploreGrid.hide(withWide));
            assertEquals("[DYNAMIC_GRID[0, 1, 2], FULL_WIDTH]", withWide.toString());
        });
    }

    /** #985: reels shot wide, wide photos and carousels, square and tall videos, and a video of no known size stay. */
    @Test
    public void reelsPhotosAndSquareOrTallVideosStay() {
        withWideSwitch(true, () -> {
            StockGridSection grid = grid(StockLayout.DYNAMIC_GRID_WITH_AD, 1,
                    reel(1920, 1080), photo(1920, 1080), new StockMedia(8, 1920, 1080, "carousel_container", null, null),
                    SQUARE, TALL, new StockMedia(2, null, null, "feed", null, 15.0));
            List<Object> sections = new ArrayList<>(Arrays.asList(grid, new StockSection(StockLayout.ONE_BY_TWO_LEFT)));

            assertFalse(ExploreGrid.hide(sections));
            assertEquals(6, grid.content.medias.size());
            assertEquals(Integer.valueOf(1), grid.content.adSlot);
            String items = line(ITEMS);
            assertTrue(items, items.startsWith(ITEMS + ": 1 lists, 6 items, 0 removed"));
        });
    }

    /**
     * #985: on a build whose items the patch couldn't read, the bridges answer null, so a grid
     * section stays whole with its wide videos, the wide sections still leave, and no item is counted.
     */
    @Test
    public void anUnreadBuildKeepsEveryItem() {
        withWideSwitch(true, () -> {
            ExploreModel.reader = ExploreModel.PATCHED;
            List<Object> sections = new ArrayList<>(Arrays.asList(
                    grid(StockLayout.MEDIA_GRID, null, WIDE, PHOTO, PHOTO), new StockSection(StockLayout.FULL_WIDTH)));

            assertFalse(ExploreGrid.hide(sections));
            assertEquals("[MEDIA_GRID[0, 1, 2]]", sections.toString());
            assertEquals("", line(ITEMS));
        });
    }
}
