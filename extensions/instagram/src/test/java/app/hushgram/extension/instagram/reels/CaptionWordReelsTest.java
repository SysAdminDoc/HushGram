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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Which reels a page keeps by the words in their captions, and that the page comes back as it came whenever the hook can't decide. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class CaptionWordReelsTest {
    /** A reel's post, with its caption text, which can be null. */
    static final class Post {
        final String caption;
        final String author;

        Post(String caption) {
            this(caption, "someone");
        }

        Post(String caption, String author) {
            this.caption = caption;
            this.author = author;
        }
    }

    /** A Reels item carrying a post, which can be null. */
    static final class Clip {
        final Post post;

        Clip(Post post) {
            this.post = post;
        }
    }

    /** Reads a Clip the way the patch-filled stub and the caption bridges read Instagram's item, counting each read. */
    static class Reader implements CaptionWordReels.Reader {
        final AtomicInteger reads = new AtomicInteger();
        final AtomicInteger authors = new AtomicInteger();

        @Override
        public Object media(Object item) {
            reads.incrementAndGet();
            return item instanceof Clip ? ((Clip) item).post : null;
        }

        @Override
        public String caption(Object media) {
            return ((Post) media).caption;
        }

        @Override
        public String author(Object media) {
            authors.incrementAndGet();
            return ((Post) media).author;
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
        Settings.HIDE_CAPTION_WORD_REELS.save(true);
        Settings.REELS_BLOCKED_WORDS.save("spoiler, #ad\ngiveaway");
        HookStatus.clear();
        FeedFilterCounters.clear();
    }

    @After
    public void restore() {
        Settings.HIDE_OTHER_LANGUAGE_REELS.resetToDefault();
        Settings.REELS_KEPT_LANGUAGES.resetToDefault();
        CaptionLanguage.forget();
        Settings.HIDE_CAPTION_WORD_REELS.resetToDefault();
        Settings.HIDE_CAPTION_WORD_COMMENTS.resetToDefault();
        Settings.REELS_BLOCKED_WORDS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        FeedFilterCounters.clear();
    }

    /**
     * #807: with Also in comments on, a comment holding a word from the list gets no row, and so does
     * one an @name on the list wrote, whatever the case. Others keep theirs, without an @name in the
     * list no author is read, and a failure keeps the comment.
     */
    @Test
    public void aCommentWithABlockedWordOrByANamedAccountGetsNoRow() {
        List<String> words = CaptionWordReels.words("spoiler, @CNN");
        Object cnn = new Object();
        Object other = new Object();
        java.util.function.Function<Object, String> names = user -> user == cnn ? "cnn" : "someone";
        assertTrue(CaptionWordReels.dropsComment("Huge SPOILER ahead", other, names, () -> words));
        assertTrue(CaptionWordReels.dropsComment("great clip", cnn, names, () -> words));
        assertFalse(CaptionWordReels.dropsComment("great clip", other, names, () -> words));
        assertFalse("no words and nobody", CaptionWordReels.dropsComment(null, null, names, () -> words));
        assertFalse("Also in comments off", CaptionWordReels.dropsComment("spoiler", cnn, names, Collections::emptyList));
        AtomicInteger reads = new AtomicInteger();
        assertFalse(CaptionWordReels.dropsComment("great clip", cnn, user -> {
            reads.incrementAndGet();
            return "cnn";
        }, () -> CaptionWordReels.words("spoiler")));
        assertEquals("without an @name the author isn't read", 0, reads.get());
        assertFalse("a failure keeps it", CaptionWordReels.dropsComment("great clip", cnn, user -> {
            throw new IllegalStateException("no bridge");
        }, () -> words));
        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains("Caption word comments"));
    }

    /** #807: comments are read only with Also in comments and its switch both on, and not while paused. */
    @Test
    public void commentsAreReadOnlyWithAlsoInCommentsOn() {
        assertFalse("off to start", CaptionWordReels.commentsOn());
        Settings.HIDE_CAPTION_WORD_COMMENTS.save(true);
        assertTrue(CaptionWordReels.commentsOn());
        assertTrue(CaptionWordReels.dropsComment("a giveaway", null));
        Settings.HIDE_CAPTION_WORD_REELS.save(false);
        assertFalse("waits for its switch", CaptionWordReels.commentsOn());
        assertFalse(CaptionWordReels.dropsComment("a giveaway", null));
        Settings.HIDE_CAPTION_WORD_REELS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", CaptionWordReels.commentsOn());
    }

    private List<?> page(List<?> items) {
        return page(items, REELS_TAB);
    }

    private List<?> page(List<?> items, String module) {
        return CaptionWordReels.page(items, module, reader, CaptionWordReels::wordsWhenOn);
    }

    private static Clip clip(String caption) {
        return new Clip(new Post(caption));
    }

    /** On, a reel whose caption holds a word from the list goes, whatever its case, and is counted. */
    @Test
    public void reelsWhoseCaptionHoldsABlockedWordAreTakenOut() {
        Clip plain = clip("Sunset at the lake");
        Clip spoiler = clip("Big SPOILER for the finale");
        Clip tagged = clip("New drop #Ad #summer");
        Clip giveaway = clip("Giveaway time, tag a friend");
        Clip noCaption = clip(null);
        List<Clip> items = Arrays.asList(plain, spoiler, tagged, giveaway, noCaption);

        List<?> kept = page(items);

        assertEquals(Arrays.asList(plain, noCaption), kept);
        assertNotSame(items, kept);
        assertEquals("the page handed in is left as it was", 5, items.size());
        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains("Caption word reels: 1 lists, 5 items, 3 removed"));
        assertTrue(report, report.contains("blocked word 3"));
        assertTrue(HookStatus.missing(FamilyNames.CAPTION_WORD_REELS).toString(),
                HookStatus.missing(FamilyNames.CAPTION_WORD_REELS).isEmpty());
    }

    /**
     * #807: an @name in the list takes out that account's own reels, whatever the case and caption,
     * and still takes out a reel whose caption mentions it. Other accounts' reels stay, a name that's
     * only the start of another doesn't match, and without any @name no author is read.
     */
    @Test
    public void anAtNameTakesOutThatAccountsReels() {
        Settings.REELS_BLOCKED_WORDS.save("spoiler\n@Clickbait.Daily");
        Clip theirs = new Clip(new Post("Sunset at the lake", "clickbait.daily"));
        Clip theirsNoCaption = new Clip(new Post(null, "ClickBait.Daily"));
        Clip mention = new Clip(new Post("Thanks @clickbait.daily for this", "fan"));
        Clip longer = new Clip(new Post("a cat", "clickbait.daily2"));
        Clip shorter = new Clip(new Post("a dog", "clickbait.dail"));
        Clip nobody = new Clip(new Post("a bird", null));
        List<Clip> items = Arrays.asList(theirs, theirsNoCaption, mention, longer, shorter, nobody);

        assertEquals(Arrays.asList(longer, shorter, nobody), page(items));
        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains("blocked word 3"));

        reader.authors.set(0);
        Settings.REELS_BLOCKED_WORDS.save("spoiler");
        assertSame(items, page(items));
        assertEquals("no @name, no author read", 0, reader.authors.get());

        assertFalse("a lone @ names nobody", CaptionWordReels.namesAccounts(CaptionWordReels.words("spoiler, @")));
        assertTrue(CaptionWordReels.postedByAny("@ClickBait.Daily ", CaptionWordReels.words("@clickbait.daily")));
        assertFalse(CaptionWordReels.postedByAny("", CaptionWordReels.words("@clickbait.daily")));
        assertFalse(CaptionWordReels.postedByAny("clickbait.daily", CaptionWordReels.words("clickbait.daily")));
    }

    /**
     * The list splits at commas and new lines, as Hushfeed's does, so a list from there pastes in.
     * Pieces are trimmed and lower case, the empty ones and repeats are left out, and a phrase stays
     * one piece.
     */
    @Test
    public void theListSplitsAtCommasAndNewLines() {
        assertEquals(Arrays.asList("spoiler", "#ad", "giveaway"), CaptionWordReels.words("spoiler, #ad\ngiveaway"));
        assertEquals(Arrays.asList("link in bio", "crypto"),
                CaptionWordReels.words("  Link in Bio ,\r\n\r\nCRYPTO,, crypto ,\n"));
        assertEquals(Collections.emptyList(), CaptionWordReels.words(""));
        assertEquals(Collections.emptyList(), CaptionWordReels.words(" ,\n, "));
        assertEquals(Collections.emptyList(), CaptionWordReels.words(null));

        assertTrue(CaptionWordReels.holdsAny("Check the LINK IN BIO", CaptionWordReels.words("link in bio")));
        assertFalse(CaptionWordReels.holdsAny("link, in bio", CaptionWordReels.words("link in bio")));
        assertFalse(CaptionWordReels.holdsAny(null, CaptionWordReels.words("crypto")));
        assertFalse(CaptionWordReels.holdsAny("", CaptionWordReels.words("crypto")));
    }

    /** A changed list is split again on the next page, and the same list isn't. */
    @Test
    public void aChangedListIsReadOnTheNextPage() {
        Clip cat = clip("my cat");
        Clip dog = clip("my dog");
        List<Clip> items = Arrays.asList(cat, dog);

        Settings.REELS_BLOCKED_WORDS.save("cat");
        assertEquals(Collections.singletonList(dog), page(items));
        assertSame(CaptionWordReels.wordsWhenOn(), CaptionWordReels.wordsWhenOn());

        Settings.REELS_BLOCKED_WORDS.save("dog");
        assertEquals(Collections.singletonList(cat), page(items));
    }

    /** No post, anything that isn't a reel and a null item all stay, and a page with no match comes back as it came. */
    @Test
    public void itemsWithoutACaptionStay() {
        Clip noPost = new Clip(null);
        Object card = "a spoiler card";
        Clip spoiler = clip("spoiler");
        Clip plain = clip("lake");
        List<Object> items = Arrays.asList(noPost, card, null, spoiler, plain);

        assertEquals(Arrays.asList(noPost, card, null, plain), page(items));

        List<Object> nothingMatches = Arrays.asList(noPost, card, plain);
        assertSame(nothingMatches, page(nothingMatches));
    }

    /** A page where every reel would go comes back whole, so the viewer has a reel to show, and that's counted. */
    @Test
    public void aPageWhereEveryReelMatchesIsKeptWhole() {
        List<Clip> items = Arrays.asList(clip("spoiler"), clip("giveaway"));
        assertSame(items, page(items));
        List<Object> withCard = Arrays.asList("a suggestion card", clip("#ad"), new Clip(null));
        assertSame(withCard, page(withCard));

        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains("Caption word reels: 2 lists, 5 items, 0 removed"));
        assertTrue(report, report.contains("page kept whole 2"));
    }

    /** Off, paused, with an empty list or before the settings are read, the page comes back as it came, read by nothing. */
    @Test
    public void offPausedEmptyAndUnreadyKeepEveryReel() {
        List<Clip> items = Arrays.asList(clip("spoiler"), clip("lake"));

        Settings.HIDE_CAPTION_WORD_REELS.save(false);
        assertSame(items, page(items));
        Settings.HIDE_CAPTION_WORD_REELS.save(true);

        Settings.REELS_BLOCKED_WORDS.save(" , ");
        assertSame(items, page(items));
        Settings.REELS_BLOCKED_WORDS.save("spoiler");

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(items, page(items));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertSame(items, page(items)));

        assertEquals("a reel was read while the switch was off", 0, reader.reads.get());
        assertEquals(Collections.singletonList(items.get(1)), page(items));
    }

    /** A reader or a list that throws leaves the page as it came and says which hook threw. */
    @Test
    public void aThrowingReaderOrListKeepsThePageAndIsReported() {
        List<Clip> items = Arrays.asList(clip("spoiler"), clip("lake"));
        CaptionWordReels.Reader broken = new Reader() {
            @Override
            public String caption(Object media) {
                throw new ClassCastException("Post cannot be cast to Media");
            }
        };

        assertSame(items, CaptionWordReels.page(items, REELS_TAB, broken, () -> Collections.singletonList("spoiler")));
        assertSame(items, CaptionWordReels.page(items, REELS_TAB, reader, () -> {
            throw new IllegalStateException("settings went away");
        }));

        String missing = HookStatus.missing(FamilyNames.CAPTION_WORD_REELS).toString();
        assertTrue(missing, missing.contains("'reels page'"));
        assertTrue(missing, missing.contains(ClassCastException.class.getName()));
        assertEquals(0, reader.reads.get());
    }

    /** Every Reels tab lane is filtered. A viewer the user opened on something they chose gets its page as it came. */
    @Test
    public void onlyTheReelsTabIsFiltered() {
        for (String lane : PaidPartnershipReels.PICKED_BY_INSTAGRAM) {
            Clip plain = clip("lake");
            assertEquals(lane, Collections.singletonList(plain), page(Arrays.asList(plain, clip("spoiler")), lane));
        }
        int reads = reader.reads.get();
        List<Clip> items = Arrays.asList(clip("spoiler"), clip("lake"));
        for (String module : new String[]{"clips_viewer_serp_top_clips_unit", "clips_viewer_clips_profile",
                "clips_viewer_audio_page", "clips_viewer_feed_saved_collections_clips", "clips_viewer_direct", "", null}) {
            assertSame(String.valueOf(module), items, page(items, module));
        }
        assertEquals("a reel the user went to was read", reads, reader.reads.get());
    }

    private List<?> languagePage(List<?> items) {
        return CaptionWordReels.page(items, REELS_TAB, reader, CaptionWordReels::wordsWhenOn, CaptionLanguage::ruleWhenOn);
    }

    private void languageOn() {
        Settings.REELS_BLOCKED_WORDS.resetToDefault();
        Settings.HIDE_CAPTION_WORD_REELS.resetToDefault();
        Settings.HIDE_OTHER_LANGUAGE_REELS.save(true);
        Settings.REELS_KEPT_LANGUAGES.save("en");
        CaptionLanguage.forget();
    }

    private void languageOff() {
        Settings.HIDE_OTHER_LANGUAGE_REELS.resetToDefault();
        Settings.REELS_KEPT_LANGUAGES.resetToDefault();
        CaptionLanguage.forget();
    }

    /** With Hide reels in other languages on, a Devanagari reel among English ones is the only one to go, and it is counted. */
    @Test
    public void aReelInAnotherLanguageIsTakenOut() {
        languageOn();
        try {
            Clip english = clip("A calm walk through the old town");
            Clip hindi = clip(CaptionLanguageTest.devanagari(30));
            Clip noCaption = clip(null);
            Clip tiny = clip(CaptionLanguageTest.devanagari(4));
            List<Clip> items = Arrays.asList(english, hindi, noCaption, tiny);

            List<?> kept = languagePage(items);

            assertEquals(Arrays.asList(english, noCaption, tiny), kept);
            String report = FeedFilterCounters.report().toString();
            assertTrue(report, report.contains("Caption word reels: 1 lists, 4 items, 1 removed"));
            assertTrue(report, report.contains("other language 1"));
        } finally {
            languageOff();
        }
    }

    /** A page where every reel is in another language comes back whole and is counted. */
    @Test
    public void aPageOfOnlyOtherLanguagesIsKeptWhole() {
        languageOn();
        try {
            List<Clip> items = Arrays.asList(clip(CaptionLanguageTest.devanagari(30)), clip(CaptionLanguageTest.devanagari(40)));
            assertSame(items, languagePage(items));
            assertTrue(FeedFilterCounters.report().toString().contains("page kept whole 1"));
        } finally {
            languageOff();
        }
    }

    /** Off, paused or with nothing understood, the page comes back as the same list. */
    @Test
    public void theLanguageRuleOffKeepsThePageAsItCame() {
        Settings.HIDE_CAPTION_WORD_REELS.resetToDefault();
        Settings.REELS_BLOCKED_WORDS.resetToDefault();
        List<Clip> items = Arrays.asList(clip("lake"), clip(CaptionLanguageTest.devanagari(30)));
        assertSame("off", items, languagePage(items));

        languageOn();
        try {
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertSame("paused", items, languagePage(items));
            PauseForTests.resume();
            Settings.REELS_KEPT_LANGUAGES.save("nonsense");
            CaptionLanguage.forget();
            assertSame("nothing understood", items, languagePage(items));
        } finally {
            languageOff();
        }
    }

    /** The word list and the language rule work in one pass, each counted under its own kind. */
    @Test
    public void wordsAndLanguageShareOnePass() {
        languageOn();
        Settings.HIDE_CAPTION_WORD_REELS.save(true);
        Settings.REELS_BLOCKED_WORDS.save("spoiler");
        try {
            Clip plain = clip("Quiet morning by the river");
            Clip spoiler = clip("Big spoiler ahead");
            Clip hindi = clip(CaptionLanguageTest.devanagari(30));
            assertEquals(Collections.singletonList(plain), languagePage(Arrays.asList(plain, spoiler, hindi)));
            String report = FeedFilterCounters.report().toString();
            assertTrue(report, report.contains("blocked word 1"));
            assertTrue(report, report.contains("other language 1"));
            assertTrue(report, report.contains("2 removed"));
        } finally {
            languageOff();
        }
    }

    private List<?> added(List<?> items, int held) {
        return CaptionWordReels.added(items, REELS_TAB, held, reader, CaptionWordReels::wordsWhenOn, CaptionLanguage::ruleWhenOn);
    }

    private int single(Object item, String module, int held) {
        return CaptionWordReels.single(item, module, held, reader, CaptionWordReels::wordsWhenOn, CaptionLanguage::ruleWhenOn);
    }

    /**
     * The page filter keeps a head page of matching reels whole, and the data source adds it while it
     * holds nothing. That add keeps the reel the tab opens on and loses the other matches, so the head
     * of the tab isn't the reels the user asked to hide.
     */
    @Test
    public void theFirstAddKeepsOnlyTheReelTheTabOpensOn() {
        Clip opening = clip("Big SPOILER");
        Clip next = clip("giveaway time");
        Clip lake = clip("lake");
        assertEquals(Arrays.asList(opening, lake), added(Arrays.asList(opening, next, lake), 0));
        assertEquals(Arrays.asList(opening), added(Arrays.asList(opening, next), 0));
        assertEquals("a card ahead of it isn't the reel the tab opens on",
                Arrays.asList("a card", opening), added(Arrays.asList("a card", opening, next), 0));
        List<?> alone = Arrays.asList(opening);
        assertSame("a lone opening reel stays", alone, added(alone, 0));

        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains(ReelsAdds.OPENING_KEPT));
        assertTrue(report, report.contains(CaptionWordReels.ADDED_ROUTE + ": 4 lists, 9 items, 3 removed"));
        assertFalse(report, report.contains(ReelsAdds.PAGE_KEPT));
    }

    /** A reel in another language is kept the same way when it's the one the tab opens on. */
    @Test
    public void theFirstAddKeepsAnOpeningReelInAnotherLanguage() {
        languageOn();
        try {
            Clip opening = clip(CaptionLanguageTest.devanagari(30));
            Clip next = clip(CaptionLanguageTest.devanagari(40));
            Clip english = clip("A calm walk through the old town");
            assertEquals(Arrays.asList(opening, english), added(Arrays.asList(opening, next, english), 0));
            String report = FeedFilterCounters.report().toString();
            assertTrue(report, report.contains("other language 1"));
            assertTrue(report, report.contains(ReelsAdds.OPENING_KEPT));
        } finally {
            languageOff();
        }
    }

    /**
     * Behind the opening reel the next add is judged whole, its first reel too, unless it would lose
     * every reel, which would leave the tab on Instagram's loading placeholder. A viewer holding more
     * loses every match, and a reel inserted on its own goes unless it's the one the tab opens on.
     */
    @Test
    public void theAddBehindTheOpeningReelLosesItsMatchesUnlessNoneWouldStay() {
        Clip next = clip("spoiler");
        Clip after = clip("#ad");
        Clip lake = clip("lake");
        assertEquals(Arrays.asList(lake), added(Arrays.asList(next, after, lake), 1));

        List<?> matching = Arrays.asList(next, after, "placeholder");
        assertSame("an add that would lose every reel stays", matching, added(matching, 1));
        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains(ReelsAdds.ADD_KEPT));
        assertFalse(report, report.contains(ReelsAdds.OPENING_KEPT));

        assertEquals(Arrays.asList("placeholder"), added(matching, 2));
        assertEquals(1, single(next, REELS_TAB, 1));
        assertEquals("the reel the tab opens on is let in", 0, single(next, REELS_TAB, 0));
        assertEquals(0, single(lake, REELS_TAB, 3));
        assertEquals("another viewer inserts as it would", 0, single(next, "clips_viewer_clips_profile", 3));
        assertEquals(0, single(null, REELS_TAB, 3));
    }

    /**
     * A later add that loses every reel to the words would leave the tab on Instagram's loading
     * placeholder, so the viewer is asked for its next page, once. An add that keeps a reel, matches
     * nothing, comes while the viewer holds the opening reel or nothing, a lone insert and another
     * viewer never ask (#921).
     */
    @Test
    public void anAddLosingEveryReelAsksTheViewerForItsNextPage() {
        List<String> asked = new ArrayList<>();
        ReelsAdds.pager = (module, family, name) -> asked.add(module + "|" + family);
        ReelsAdds.forgetAsks();
        try {
            Clip next = clip("spoiler");
            Clip lake = clip("lake");
            assertEquals(Arrays.asList("placeholder"), added(Arrays.asList(next, clip("#ad"), "placeholder"), 2));
            assertEquals(Collections.singletonList(REELS_TAB + "|" + FamilyNames.CAPTION_WORD_REELS), asked);

            assertEquals(Arrays.asList(lake), added(Arrays.asList(next, lake), 5));
            List<?> clean = Arrays.asList(lake);
            assertSame(clean, added(clean, 5));
            List<?> behindOpening = Arrays.asList(next);
            assertSame(behindOpening, added(behindOpening, 1));
            added(Arrays.asList(next, next), 0);
            assertEquals(1, single(next, REELS_TAB, 5));
            assertSame(behindOpening, CaptionWordReels.added(behindOpening, "clips_viewer_clips_profile", 5, reader,
                    CaptionWordReels::wordsWhenOn, CaptionLanguage::ruleWhenOn));
            assertEquals("nothing else asks", 1, asked.size());
            String report = FeedFilterCounters.report().toString();
            assertTrue(report, report.contains(ReelsAdds.ASKED + " 1"));
        } finally {
            ReelsAdds.pager = ReelsAdds.PAGER;
            ReelsAdds.forgetAsks();
        }
    }

    /** Off, another viewer or a throwing reader, an add comes back as it came; the stub as built keeps every reel. */
    @Test
    public void addsKeepEveryReelWhenTheFilterCantDecide() {
        List<Clip> items = Arrays.asList(clip("spoiler"), clip("lake"));
        Settings.HIDE_CAPTION_WORD_REELS.save(false);
        assertSame(items, added(items, 4));
        assertEquals(0, single(items.get(0), REELS_TAB, 4));
        Settings.HIDE_CAPTION_WORD_REELS.save(true);
        assertSame(items, CaptionWordReels.added(items, "clips_viewer_clips_profile", 4, reader,
                CaptionWordReels::wordsWhenOn, () -> null));
        assertSame(items, CaptionWordReels.added(items, REELS_TAB, 4));
        assertEquals(0, CaptionWordReels.single(items.get(0), REELS_TAB, 4));
        assertNull(CaptionWordReels.added(null, REELS_TAB, 4));

        CaptionWordReels.Reader broken = new Reader() {
            @Override
            public String caption(Object media) {
                throw new ClassCastException("Post cannot be cast to Media");
            }
        };
        assertSame(items, CaptionWordReels.added(items, REELS_TAB, 4, broken, CaptionWordReels::wordsWhenOn, () -> null));
        assertEquals(0, CaptionWordReels.single(items.get(0), REELS_TAB, 4, broken, CaptionWordReels::wordsWhenOn, () -> null));
        String missing = HookStatus.missing(FamilyNames.CAPTION_WORD_REELS).toString();
        assertTrue(missing, missing.contains("'reels items added'"));
        assertTrue(missing, missing.contains("'reels item inserted'"));
    }

    /** A null page stays null, an empty one comes back as it came, and the stub as built keeps every reel. */
    @Test
    public void nullEmptyAndUnpatchedPagesStay() {
        assertNull(CaptionWordReels.page(null, REELS_TAB));
        List<Clip> empty = Collections.emptyList();
        assertSame(empty, page(empty));

        List<Clip> items = Arrays.asList(clip("spoiler"), clip("lake"));
        assertSame(items, CaptionWordReels.page(items, REELS_TAB));
        assertNull(CaptionWordReels.media(items.get(0)));
    }
}
