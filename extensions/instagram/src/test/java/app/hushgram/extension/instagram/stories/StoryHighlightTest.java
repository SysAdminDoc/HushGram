/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.widget.ImageView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

import app.hushgram.extension.instagram.download.StoryDownload;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/** Highlight cover and details (#1035): which cover sizes it picks, the rows it adds, and when it adds none. */
@RunWith(RobolectricTestRunner.class)
public class StoryHighlightTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** A size of the cover, as Instagram's model holds it. */
    private static final class Size {
        final String url;
        final int width;
        final int height;

        Size(String url, int width, int height) {
            this.url = url;
            this.width = width;
            this.height = height;
        }
    }

    /** What Instagram sent for a reel: the cover's two sizes, the count and the two times. */
    private static final class Response {
        boolean hasCover = true;
        Size full;
        Size cropped;
        Integer count;
        Integer made;
        Long newest;
    }

    /** Reads a [Response] held in a map from reel to response, the way the patch's stubs read the real one. */
    private static final class Reads implements StoryHighlight.Reads {
        final Map<Object, Response> reels = new HashMap<>();
        final Map<Object, Object> menus = new HashMap<>();
        boolean throwing;

        @Override public Object menuReel(Object menu) { return menus.get(menu); }
        @Override public Object response(Object reel) {
            if (throwing) throw new IllegalStateException("boom");
            return reels.get(reel);
        }
        @Override public Object cover(Object response) { return ((Response) response).hasCover ? response : null; }
        @Override public Object croppedCover(Object cover) { return ((Response) cover).cropped; }
        @Override public Object fullCover(Object cover) { return ((Response) cover).full; }
        @Override public String coverUrl(Object size) { return ((Size) size).url; }
        @Override public int coverWidth(Object size) { return ((Size) size).width; }
        @Override public int coverHeight(Object size) { return ((Size) size).height; }
        @Override public Integer storyCount(Object response) { return ((Response) response).count; }
        @Override public Integer madeAt(Object response) { return ((Response) response).made; }
        @Override public Long newestAt(Object response) { return ((Response) response).newest; }
    }

    private final Reads reads = new Reads();
    private final Object reel = new Object();

    @Before
    public void prepare() {
        HookStatus.clear();
    }

    @After
    public void restore() {
        Settings.STORY_HIGHLIGHT_COVER.resetToDefault();
        HookStatus.clear();
    }

    private Response highlight() {
        Response response = new Response();
        response.full = new Size("https://scontent.cdninstagram.com/full.jpg", 1080, 1920);
        response.cropped = new Size("https://scontent.cdninstagram.com/cropped.jpg", 150, 150);
        response.count = 5;
        response.made = 1_700_000_000;
        response.newest = 1_733_000_000L;
        reads.reels.put(reel, response);
        return response;
    }

    private static DateFormat utc() {
        DateFormat dates = DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.US);
        dates.setTimeZone(TimeZone.getTimeZone("UTC"));
        return dates;
    }

    private static List<String> labels(List<StoryDownload.Row> rows) {
        List<String> labels = new ArrayList<>();
        for (StoryDownload.Row row : rows) labels.add(row.label);
        return labels;
    }

    @Test
    public void theCoverListsTheWholePictureFirstThenTheSquareTheProfileShows() {
        highlight();

        StoryHighlight.Facts facts = StoryHighlight.read(reel, reads);

        assertNotNull(facts);
        assertEquals(2, facts.cover.size());
        assertEquals("https://scontent.cdninstagram.com/full.jpg", facts.cover.get(0).url);
        assertEquals(1080, facts.cover.get(0).width);
        assertEquals(1920, facts.cover.get(0).height);
        assertEquals("https://scontent.cdninstagram.com/cropped.jpg", facts.cover.get(1).url);
        assertEquals(150, facts.cover.get(1).width);
        assertEquals(5, facts.count);
        assertEquals("seconds become milliseconds", 1_700_000_000_000L, facts.made);
        assertEquals(1_733_000_000_000L, facts.newest);
    }

    @Test
    public void aCoverWithOnlyTheSquareOrOneAddressTwiceKeepsOneSize() {
        Response response = highlight();
        response.full = null;
        StoryHighlight.Facts facts = StoryHighlight.read(reel, reads);
        assertNotNull(facts);
        assertEquals(1, facts.cover.size());
        assertEquals("https://scontent.cdninstagram.com/cropped.jpg", facts.cover.get(0).url);

        response.full = new Size(response.cropped.url, 150, 150);
        assertEquals(1, StoryHighlight.read(reel, reads).cover.size());
    }

    @Test
    public void aReelWithoutACoverIsNoHighlight() {
        assertNull("nothing sent for the reel", StoryHighlight.read(reel, reads));
        assertNull("no reel", StoryHighlight.read(null, reads));
        Response response = highlight();
        response.hasCover = false;
        assertNull("a reel of someone's stories has no cover", StoryHighlight.read(reel, reads));
        response.hasCover = true;
        response.full = new Size("", 0, 0);
        response.cropped = new Size(null, 150, 150);
        assertNull("a cover with no address has nothing to open", StoryHighlight.read(reel, reads));
    }

    @Test
    public void aReadThatThrowsAnswersNothingAndIsCounted() {
        highlight();
        reads.throwing = true;

        assertNull(StoryHighlight.read(reel, reads));
        assertTrue(String.join("\n", HookStatus.report()), String.join("\n", HookStatus.report()).contains("highlight details"));
    }

    @Test
    public void theRowsAreViewTheCoverThenAGreyedLineForEachThingInstagramSaid() {
        highlight();
        StoryHighlight.Facts facts = StoryHighlight.read(reel, reads);
        List<String> viewed = new ArrayList<>();

        List<StoryDownload.Row> rows = StoryHighlight.rows(facts, () -> viewed.add("cover"), utc());

        List<String> expected = new ArrayList<>();
        expected.add("View the cover");
        expected.add("Stories: 5");
        expected.add("Created: Nov 14, 2023");
        expected.add("Newest story: Nov 30, 2024");
        assertEquals(expected, labels(rows));
        assertNotNull(rows.get(0).run);
        rows.get(0).run.run();
        assertEquals(1, viewed.size());
        for (int at = 1; at < rows.size(); at++) assertNull(rows.get(at).label + " can be picked", rows.get(at).run);
    }

    @Test
    public void whatInstagramDidntSendGetsNoLine() {
        Response response = highlight();
        response.count = null;
        response.made = 0;
        StoryHighlight.Facts facts = StoryHighlight.read(reel, reads);

        List<StoryDownload.Row> rows = StoryHighlight.rows(facts, () -> { }, utc());

        List<String> expected = new ArrayList<>();
        expected.add("View the cover");
        expected.add("Newest story: Nov 30, 2024");
        assertEquals(expected, labels(rows));
    }

    /**
     * The reporter's follow-up on #1035: the cover without the Download button. A highlight's three-dot
     * menu holds the model of the reel it opened on, which reads the same highlight, while a menu on
     * someone's stories, with the switch off, or before the patch wrote the stub, gets no row.
     */
    @Test
    public void aHighlightsMenuReadsTheCoverWithoutTheButton() {
        highlight();
        Object menu = new Object();
        reads.menus.put(menu, reel);
        assertNull("the switch starts off", StoryHighlight.inMenu(menu, reads));

        Settings.STORY_HIGHLIGHT_COVER.save(true);
        StoryHighlight.Facts facts = StoryHighlight.inMenu(menu, reads);
        assertNotNull(facts);
        assertEquals("https://scontent.cdninstagram.com/full.jpg", facts.cover.get(0).url);
        Object storiesMenu = new Object();
        reads.menus.put(storiesMenu, new Object());
        assertNull("a reel of someone's stories has no cover", StoryHighlight.inMenu(storiesMenu, reads));
        assertNull(StoryHighlight.inMenu(null, reads));
        assertNull("the patch's stub answers nothing before it's written", StoryHighlight.menuLabel(menu));

        assertTrue(StoryHighlight.isMenuLabel("View the cover"));
        assertFalse(StoryHighlight.isMenuLabel("Copy text"));
        assertEquals("Items and Menu order know the row", "HIGHLIGHT_COVER", StoryDownload.menuItemOf("View the cover", null));
        assertTrue(app.hushgram.extension.instagram.feed.MenuItems.STORY_ORDER.contains("HIGHLIGHT_COVER"));
    }

    @Test
    public void millisecondsStayAsTheyAre() {
        assertEquals(1_733_000_000_000L, StoryHighlight.millis(1_733_000_000L));
        assertEquals(1_733_000_000_000L, StoryHighlight.millis(1_733_000_000_000L));
        assertEquals(0, StoryHighlight.millis(0));
        assertEquals(0, StoryHighlight.millis(-5));
    }

    @Test
    public void theSwitchStartsOffAndThenAddsNoRows() {
        assertEquals(Boolean.FALSE, Settings.STORY_HIGHLIGHT_COVER.defaultValue);
        assertFalse(StoryHighlight.on());
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        try {
            ImageView button = new ImageView(controller.get());
            assertTrue(StoryHighlight.rows(reel, button, new Object()).isEmpty());
            assertTrue("the patch's stubs answer nothing before they're written",
                    StoryHighlight.read(reel, StoryHighlight.PATCHED) == null);
        } finally {
            controller.pause().stop().destroy();
        }
    }
}
