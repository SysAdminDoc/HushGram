/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.net.Uri;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.misc.OpenedLink;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Which reels a page keeps by their AI label, and that the page comes back as it came whenever the hook can't decide. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class AiLabeledReelsTest {
    /** A post's ai_label_info: should_read_attribution_label and attribution_label_text, as Instagram parsed them. */
    static final class Label {
        final Boolean reads;
        final String text;

        Label(Boolean reads, String text) {
            this.reads = reads;
            this.text = text;
        }
    }

    /** A reel's post, with its label info, which can be null. */
    static final class Post {
        final Label label;

        Post(Label label) {
            this.label = label;
        }
    }

    /** A Reels item carrying a post, which can be null. */
    static final class Clip {
        final Post post;

        Clip(Post post) {
            this.post = post;
        }
    }

    /** Reads a Clip the way the patch-filled stubs read Instagram's item, counting each read. */
    static class Reader implements AiLabeledReels.Reader {
        final AtomicInteger reads = new AtomicInteger();

        @Override
        public Object media(Object item) {
            reads.incrementAndGet();
            return item instanceof Clip ? ((Clip) item).post : null;
        }

        @Override
        public Object labelInfo(Object media) {
            return ((Post) media).label;
        }

        @Override
        public Boolean readsLabel(Object info) {
            return ((Label) info).reads;
        }

        @Override
        public String labelText(Object info) {
            return ((Label) info).text;
        }
    }

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final Reader reader = new Reader();

    /** The For you lane's module name, as the Reels tab's viewer hands it over. */
    private static final String REELS_TAB = "clips_viewer_clips_tab";

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.HIDE_AI_LABELED_REELS.save(true);
        HookStatus.clear();
        FeedFilterCounters.clear();
    }

    @After
    public void restore() {
        Settings.HIDE_AI_LABELED_REELS.resetToDefault();
        Settings.HIDE_AI_LABELED_POSTS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        FeedFilterCounters.clear();
    }

    private List<?> page(List<?> items) {
        return page(items, REELS_TAB);
    }

    private List<?> page(List<?> items, String module) {
        return AiLabeledReels.page(items, module, reader, AiLabeledReels::switchedOn);
    }

    private static Clip clip(Boolean reads, String text) {
        return new Clip(new Post(new Label(reads, text)));
    }

    /** On, a reel whose label says to show itself and has text goes, and is counted. */
    @Test
    public void reelsWithInstagramsAiLabelAreTakenOut() {
        Clip plain = new Clip(new Post(null));
        Clip labeled = clip(true, "AI info");
        Clip other = clip(true, "Info IA");
        Clip last = clip(false, "AI info");
        List<Clip> items = Arrays.asList(plain, labeled, other, last);

        List<?> kept = page(items);

        assertEquals(Arrays.asList(plain, last), kept);
        assertNotSame(items, kept);
        assertEquals("the page handed in is left as it was", 4, items.size());
        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains("AI-labeled reels: 1 lists, 4 items, 2 removed"));
        assertTrue(report, report.contains("AI label 2"));
        assertTrue(HookStatus.missing(FamilyNames.AI_LABELED_REELS).toString(),
                HookStatus.missing(FamilyNames.AI_LABELED_REELS).isEmpty());
    }

    /** The reel a link just opened stays though it's labeled, and the other labeled reels still go. */
    @Test
    public void theReelALinkOpenedStays() {
        Clip opened = clip(true, "AI info");
        Clip labeled = clip(true, "AI info");
        Clip plain = new Clip(new Post(null));
        OpenedLink.useForTests(media -> media == opened.post ? "3456789012345678901_77" : "3456789012345678902_77", null);
        try {
            OpenedLink.openForTests(Uri.parse("https://www.instagram.com/reel/" + code("3456789012345678901") + "/"));

            assertEquals(Arrays.asList(opened, plain), page(Arrays.asList(opened, labeled, plain)));
            String report = FeedFilterCounters.report().toString();
            assertTrue(report, report.contains(OpenedLink.KEPT));

            OpenedLink.openForTests(Uri.parse("https://www.instagram.com/someone/"));
            assertEquals("a link to no post forgets the reel", Collections.singletonList(plain), page(Arrays.asList(opened, labeled, plain)));
        } finally {
            OpenedLink.useForTests(null, null);
        }
    }

    /** The post a link just opened stays on Home though it's labeled, and other labeled posts still go. */
    @Test
    public void thePostALinkOpenedStaysOnHome() {
        Settings.HIDE_AI_LABELED_POSTS.save(true);
        Clip opened = clip(true, "AI info");
        Clip labeled = clip(true, "AI info");
        OpenedLink.useForTests(media -> media == opened.post ? "3456789012345678901_77" : "3456789012345678902_77", null);
        try {
            OpenedLink.openForTests(Uri.parse("https://www.instagram.com/p/" + code("3456789012345678901") + "/"));
            assertSame(opened, feedItem(opened));
            assertNull(feedItem(labeled));
            String report = FeedFilterCounters.report().toString();
            assertTrue(report, report.contains(OpenedLink.KEPT));
        } finally {
            OpenedLink.useForTests(null, null);
        }
    }

    /**
     * The story a stories link just opened shows though it's labeled, its account's other labeled
     * stories still go, and the held story keeps no post or reel, its own pk's included.
     */
    @Test
    public void theStoryALinkOpenedShows() {
        Settings.HIDE_AI_LABELED_POSTS.save(true);
        Clip opened = clip(true, "AI info");
        Clip labeled = clip(true, "AI info");
        Clip plain = new Clip(new Post(null));
        OpenedLink.useForTests(media -> media == opened.post ? "3456789012345678901_77" : "3456789012345678902_77", null);
        try {
            OpenedLink.openForTests(Uri.parse("https://www.instagram.com/stories/someone/3456789012345678901/?igsh=abc"));
            assertEquals(0, story(opened.post));
            assertEquals(1, story(labeled.post));
            String report = FeedFilterCounters.report().toString();
            assertTrue(report, report.contains("AI-labeled stories: 0 lists, 0 items, 1 removed"));
            assertTrue(report, report.contains(OpenedLink.KEPT));

            assertNull("a held story keeps no post", feedItem(opened));
            assertEquals("nor a reel", Collections.singletonList(plain), page(Arrays.asList(opened, labeled, plain)));

            OpenedLink.openForTests(Uri.parse("https://www.instagram.com/p/" + code("3456789012345678901") + "/"));
            assertEquals("a post's link keeps no story", 1, story(opened.post));
        } finally {
            OpenedLink.useForTests(null, null);
        }
    }

    /** The shortcode of the media pk [pk], as Instagram writes it in a link. */
    static String code(String pk) {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        StringBuilder code = new StringBuilder();
        for (long number = Long.parseLong(pk); number > 0; number /= 64) code.insert(0, alphabet.charAt((int) (number % 64)));
        return code.toString();
    }

    /**
     * Only the flag and the text together count. The flag alone, the text alone, a label object
     * with neither, no label, no post and anything that isn't a reel all stay.
     */
    @Test
    public void unknownOrPartialLabelsStay() {
        Clip flagOnly = clip(true, null);
        Clip emptyText = clip(true, "");
        Clip textOnly = clip(null, "AI info");
        Clip notRead = clip(false, "AI info");
        Clip bare = clip(null, null);
        Clip noLabel = new Clip(new Post(null));
        Clip noPost = new Clip(null);
        Object card = "a suggestion card";
        Clip labeled = clip(true, "AI info");
        List<Object> items = Arrays.asList(flagOnly, emptyText, textOnly, notRead, bare, noLabel, noPost, card, null, labeled);

        assertEquals(Arrays.asList(flagOnly, emptyText, textOnly, notRead, bare, noLabel, noPost, card, null), page(items));

        List<Object> nothingMatches = Arrays.asList(flagOnly, emptyText, textOnly, notRead, bare, noLabel, noPost, card);
        assertSame(nothingMatches, page(nothingMatches));
        assertFalse(AiLabeledReels.labeled(flagOnly.post, reader));
        assertTrue(AiLabeledReels.labeled(labeled.post, reader));
    }

    /** A page where every reel would go comes back whole, so the viewer has a reel to show, and that's counted. */
    @Test
    public void aPageWhereEveryReelMatchesIsKeptWhole() {
        List<Clip> items = Arrays.asList(clip(true, "AI info"), clip(true, "KI-Info"));
        assertSame(items, page(items));
        List<Object> withCard = Arrays.asList("a suggestion card", clip(true, "AI info"), new Clip(null));
        assertSame(withCard, page(withCard));

        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains("AI-labeled reels: 2 lists, 5 items, 0 removed"));
        assertTrue(report, report.contains("page kept whole 2"));
    }

    /** Off, paused or before the settings are read, the page comes back as it came, read by nothing. */
    @Test
    public void offPausedAndUnreadyKeepEveryReel() {
        List<Clip> items = Arrays.asList(clip(true, "AI info"), clip(false, null));

        Settings.HIDE_AI_LABELED_REELS.save(false);
        assertSame(items, page(items));
        Settings.HIDE_AI_LABELED_REELS.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(items, page(items));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertSame(items, page(items)));

        assertEquals("a reel was read while the switch was off", 0, reader.reads.get());
        assertEquals(Collections.singletonList(items.get(1)), page(items));
    }

    /** A reader or a switch that throws leaves the page as it came and says which hook threw. */
    @Test
    public void aThrowingReaderOrSwitchKeepsThePageAndIsReported() {
        List<Clip> items = Arrays.asList(clip(true, "AI info"), clip(false, null));
        AiLabeledReels.Reader broken = new Reader() {
            @Override
            public Boolean readsLabel(Object info) {
                throw new ClassCastException("Label cannot be cast to XDTAILabelInfo");
            }
        };

        assertSame(items, AiLabeledReels.page(items, REELS_TAB, broken, () -> true));
        assertSame(items, AiLabeledReels.page(items, REELS_TAB, reader, () -> {
            throw new IllegalStateException("settings went away");
        }));

        String missing = HookStatus.missing(FamilyNames.AI_LABELED_REELS).toString();
        assertTrue(missing, missing.contains("'reels page'"));
        assertTrue(missing, missing.contains(ClassCastException.class.getName()));
        assertEquals(0, reader.reads.get());
    }

    /** Every Reels tab lane is filtered. A viewer the user opened on something they chose gets its page as it came. */
    @Test
    public void onlyTheReelsTabIsFiltered() {
        for (String lane : PaidPartnershipReels.PICKED_BY_INSTAGRAM) {
            Clip plain = clip(false, null);
            assertEquals(lane, Collections.singletonList(plain), page(Arrays.asList(plain, clip(true, "AI info")), lane));
        }
        int reads = reader.reads.get();
        List<Clip> items = Arrays.asList(clip(true, "AI info"), clip(false, null));
        for (String module : new String[]{"clips_viewer_serp_top_clips_unit", "clips_viewer_clips_profile",
                "clips_viewer_audio_page", "clips_viewer_feed_saved_collections_clips", "clips_viewer_direct", "", null}) {
            assertSame(String.valueOf(module), items, page(items, module));
        }
        assertEquals("a reel the user went to was read", reads, reader.reads.get());
    }

    private List<?> added(List<?> items, int held) {
        return AiLabeledReels.added(items, REELS_TAB, held, reader, AiLabeledReels::switchedOn);
    }

    private int single(Object item, String module, int held) {
        return AiLabeledReels.single(item, module, held, reader, AiLabeledReels::switchedOn);
    }

    /**
     * The page filter keeps an all-labeled head page whole, and the data source adds it while it holds
     * nothing. That add keeps the reel the tab opens on and loses the other labeled reels, so the head
     * of the tab isn't all AI-labeled reels.
     */
    @Test
    public void theFirstAddKeepsOnlyTheReelTheTabOpensOn() {
        Clip opening = clip(true, "AI info");
        Clip next = clip(true, "AI info");
        Clip plain = clip(false, null);
        assertEquals(Arrays.asList(opening, plain), added(Arrays.asList(opening, next, plain), 0));
        assertEquals(Arrays.asList(opening), added(Arrays.asList(opening, next), 0));
        assertEquals("a card ahead of it isn't the reel the tab opens on",
                Arrays.asList("a card", opening), added(Arrays.asList("a card", opening, next), 0));
        List<?> alone = Arrays.asList(opening);
        assertSame("a lone opening reel stays", alone, added(alone, 0));

        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains(ReelsAdds.OPENING_KEPT));
        assertTrue(report, report.contains(AiLabeledReels.ADDED_ROUTE));
        assertFalse(report, report.contains(ReelsAdds.PAGE_KEPT));
    }

    /**
     * Behind the opening reel the next add is judged whole, its first reel too, unless it would lose
     * every reel, which would leave the tab on Instagram's loading placeholder. A viewer holding more
     * loses every labeled reel, and a reel inserted on its own goes unless it's the one the tab opens on.
     */
    @Test
    public void theAddBehindTheOpeningReelLosesItsMatchesUnlessNoneWouldStay() {
        Clip next = clip(true, "AI info");
        Clip after = clip(true, "KI-Info");
        Clip plain = clip(false, null);
        assertEquals(Arrays.asList(plain), added(Arrays.asList(next, after, plain), 1));

        List<?> matching = Arrays.asList(next, after, "placeholder");
        assertSame("an add that would lose every reel stays", matching, added(matching, 1));
        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains(ReelsAdds.ADD_KEPT));
        assertFalse(report, report.contains(ReelsAdds.OPENING_KEPT));

        assertEquals(Arrays.asList("placeholder"), added(matching, 2));
        assertEquals(1, single(next, REELS_TAB, 1));
        assertEquals("the reel the tab opens on is let in", 0, single(next, REELS_TAB, 0));
        assertEquals(0, single(plain, REELS_TAB, 3));
        assertEquals("another viewer inserts as it would", 0, single(next, "clips_viewer_clips_profile", 3));
        assertEquals(0, single(null, REELS_TAB, 3));
    }

    /**
     * A later add that loses every labeled reel would leave the tab on Instagram's loading placeholder,
     * so the viewer is asked for its next page, once. An add that keeps a reel, matches nothing, comes
     * while the viewer holds the opening reel or nothing, a lone insert and another viewer never ask (#921).
     */
    @Test
    public void anAddLosingEveryReelAsksTheViewerForItsNextPage() {
        List<String> asked = new ArrayList<>();
        ReelsAdds.pager = (module, family, name) -> asked.add(module + "|" + family);
        ReelsAdds.forgetAsks();
        try {
            Clip next = clip(true, "AI info");
            Clip plain = clip(false, null);
            assertEquals(Arrays.asList("placeholder"), added(Arrays.asList(next, clip(true, "KI-Info"), "placeholder"), 2));
            assertEquals(Collections.singletonList(REELS_TAB + "|" + FamilyNames.AI_LABELED_REELS), asked);

            assertEquals(Arrays.asList(plain), added(Arrays.asList(next, plain), 5));
            List<?> clean = Arrays.asList(plain);
            assertSame(clean, added(clean, 5));
            List<?> behindOpening = Arrays.asList(next);
            assertSame(behindOpening, added(behindOpening, 1));
            added(Arrays.asList(next, next), 0);
            assertEquals(1, single(next, REELS_TAB, 5));
            AiLabeledReels.added(Arrays.asList(next), "clips_viewer_clips_profile", 5, reader, () -> true);
            assertEquals("nothing else asks", 1, asked.size());
            String report = FeedFilterCounters.report().toString();
            assertTrue(report, report.contains(ReelsAdds.ASKED + " 1"));
        } finally {
            ReelsAdds.pager = ReelsAdds.PAGER;
            ReelsAdds.forgetAsks();
        }
    }

    /** Off, another viewer or a throwing reader, an add comes back as it came; the stubs as built keep every reel. */
    @Test
    public void addsKeepEveryReelWhenTheFilterCantDecide() {
        List<Clip> items = Arrays.asList(clip(true, "AI info"), clip(false, null));
        Settings.HIDE_AI_LABELED_REELS.save(false);
        assertSame(items, added(items, 4));
        assertEquals(0, single(items.get(0), REELS_TAB, 4));
        Settings.HIDE_AI_LABELED_REELS.save(true);
        assertSame(items, AiLabeledReels.added(items, "clips_viewer_clips_profile", 4, reader, () -> true));
        assertSame(items, AiLabeledReels.added(items, REELS_TAB, 4));
        assertEquals(0, AiLabeledReels.single(items.get(0), REELS_TAB, 4));
        assertNull(AiLabeledReels.added(null, REELS_TAB, 4));

        AiLabeledReels.Reader broken = new Reader() {
            @Override
            public Object labelInfo(Object media) {
                throw new ClassCastException("Post cannot be cast to Media");
            }
        };
        assertSame(items, AiLabeledReels.added(items, REELS_TAB, 4, broken, () -> true));
        assertEquals(0, AiLabeledReels.single(items.get(0), REELS_TAB, 4, broken, () -> true));
        String missing = HookStatus.missing(FamilyNames.AI_LABELED_REELS).toString();
        assertTrue(missing, missing.contains("'reels items added'"));
        assertTrue(missing, missing.contains("'reels item inserted'"));
    }

    /** Reads a feed item's post the way the patch-filled feedPost reads Instagram's, counting each read. */
    private final AtomicInteger postReads = new AtomicInteger();

    private final Function<Object, Object> postOf = item -> {
        postReads.incrementAndGet();
        return item instanceof Clip ? ((Clip) item).post : null;
    };

    private Object feedItem(Object item) {
        return AiLabeledReels.feedItem(item, postOf, reader, AiLabeledReels::postsSwitchedOn);
    }

    /**
     * With both switches on, a feed post whose label says to show itself and has text goes, and is
     * counted. A post with a partial label or none, and an item with no post, stay as they came.
     */
    @Test
    public void feedPostsWithInstagramsAiLabelAreTakenOut() {
        Settings.HIDE_AI_LABELED_POSTS.save(true);
        Clip labeled = clip(true, "AI info");
        assertNull(feedItem(labeled));
        for (Object stays : Arrays.asList(clip(true, ""), clip(null, "AI info"), clip(false, "AI info"),
                new Clip(new Post(null)), new Clip(null), "a suggestion card")) {
            assertSame(stays, feedItem(stays));
        }
        assertNull(feedItem(null));

        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains("AI-labeled posts: 0 lists, 0 items, 1 removed"));
        assertTrue(report, report.contains("AI label 1"));
        assertTrue(HookStatus.missing(FamilyNames.AI_LABELED_REELS).toString(),
                HookStatus.missing(FamilyNames.AI_LABELED_REELS).isEmpty());
    }

    /** Either switch off, paused or before the settings are read, a feed post stays, read by nothing. */
    @Test
    public void feedPostsStayUnlessBothSwitchesAreOn() {
        Clip labeled = clip(true, "AI info");
        assertSame("the posts' switch starts off", labeled, feedItem(labeled));

        Settings.HIDE_AI_LABELED_POSTS.save(true);
        Settings.HIDE_AI_LABELED_REELS.save(false);
        assertSame(labeled, feedItem(labeled));
        Settings.HIDE_AI_LABELED_REELS.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(labeled, feedItem(labeled));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertSame(labeled, feedItem(labeled)));

        assertEquals("a post was read while a switch was off", 0, postReads.get());
        assertNull(feedItem(labeled));
    }

    /** A reader that throws keeps the post and says which hook threw; the stubs as built keep every post. */
    @Test
    public void aThrowingFeedReaderKeepsThePostAndIsReported() {
        Settings.HIDE_AI_LABELED_POSTS.save(true);
        Clip labeled = clip(true, "AI info");
        Function<Object, Object> broken = item -> {
            throw new ClassCastException("Clip cannot be cast to the feed item");
        };

        assertSame(labeled, AiLabeledReels.feedItem(labeled, broken, reader, () -> true));
        String missing = HookStatus.missing(FamilyNames.AI_LABELED_REELS).toString();
        assertTrue(missing, missing.contains("'feed item'"));
        assertTrue(missing, missing.contains(ClassCastException.class.getName()));

        assertSame(labeled, AiLabeledReels.feedItem(labeled));
        assertNull(AiLabeledReels.feedPost(labeled));
    }

    private int story(Object post) {
        return AiLabeledReels.story(post, reader, AiLabeledReels::postsSwitchedOn);
    }

    /**
     * With both switches on, a story whose post carries the label is left out of its account's
     * stories (1), and counted. A partial label or none, and no post, stay (0).
     */
    @Test
    public void storiesWithInstagramsAiLabelAreLeftOut() {
        Settings.HIDE_AI_LABELED_POSTS.save(true);
        assertEquals(1, story(clip(true, "AI info").post));
        for (Post stays : Arrays.asList(clip(true, "").post, clip(null, "AI info").post, clip(false, "AI info").post, new Post(null))) {
            assertEquals(0, story(stays));
        }
        assertEquals(0, story(null));

        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains("AI-labeled stories: 0 lists, 0 items, 1 removed"));
        assertTrue(report, report.contains("AI label 1"));
        assertTrue(HookStatus.missing(FamilyNames.AI_LABELED_REELS).toString(),
                HookStatus.missing(FamilyNames.AI_LABELED_REELS).isEmpty());
    }

    /** Either switch off, paused or before the settings are read, a story stays; a throwing reader keeps it and says so. */
    @Test
    public void storiesStayUnlessBothSwitchesAreOn() {
        Post labeled = clip(true, "AI info").post;
        assertEquals("the posts' switch starts off", 0, story(labeled));
        assertFalse(AiLabeledReels.hidesLabeledPosts());

        Settings.HIDE_AI_LABELED_POSTS.save(true);
        Settings.HIDE_AI_LABELED_REELS.save(false);
        assertEquals(0, story(labeled));
        assertFalse(AiLabeledReels.hidesLabeledPosts());
        Settings.HIDE_AI_LABELED_REELS.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(0, story(labeled));
        assertFalse(AiLabeledReels.hidesLabeledPosts());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertEquals(0, story(labeled)));
        assertTrue(AiLabeledReels.hidesLabeledPosts());
        assertEquals(1, story(labeled));

        Reader broken = new Reader() {
            @Override
            public Object labelInfo(Object media) {
                throw new ClassCastException("Post cannot be cast to Media");
            }
        };
        assertEquals(0, AiLabeledReels.story(labeled, broken, () -> true));
        String missing = HookStatus.missing(FamilyNames.AI_LABELED_REELS).toString();
        assertTrue(missing, missing.contains("'story'"));
    }

    /** The stubs as built read no label, so the patch's story hook and Explore's grid keep every post. */
    @Test
    public void unpatchedStoriesAndExploreTilesStay() {
        Settings.HIDE_AI_LABELED_POSTS.save(true);
        Post labeled = clip(true, "AI info").post;
        assertEquals(0, AiLabeledReels.story(labeled));
        assertFalse(AiLabeledReels.labeledPost(labeled));
        assertFalse(AiLabeledReels.labeledPost(null));
        assertEquals(0, AiLabeledReels.story(null));
    }

    /** A null page stays null, an empty one comes back as it came, and the stubs as built keep every reel. */
    @Test
    public void nullEmptyAndUnpatchedPagesStay() {
        assertNull(AiLabeledReels.page(null, REELS_TAB));
        List<Clip> empty = Collections.emptyList();
        assertSame(empty, page(empty));

        List<Clip> items = Arrays.asList(clip(true, "AI info"), clip(false, null));
        assertSame(items, AiLabeledReels.page(items, REELS_TAB));
        assertNull(AiLabeledReels.media(items.get(0)));
        assertNull(AiLabeledReels.labelInfo(items.get(0).post));
        assertNull(AiLabeledReels.readsLabel(items.get(0).post.label));
        assertNull(AiLabeledReels.labelText(items.get(0).post.label));
    }
}
