/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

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
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Hide the line under names (#771): a feed post header keeps only Sponsored and Paid partnership. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class HeaderLineTest {
    /** Label kinds named the way Instagram's enum names them on 456. */
    enum Kind {
        LOCATION, CLIPS_AUDIO_ATTRIBUTION, MUSIC_ATTRIBUTION, SPONSORED, ORGANIC_BRANDED_CONTENT, MEDIA_TOPIC, BASEL_ATTRIBUTION,
        GEN_AI_ATTRIBUTION, AIGM_ACCOUNT_LABEL, DOLBY_ATMOS_ATTRIBUTION, CARRERA_TOPIC_ATTRIBUTION
    }

    /** The caption pill kinds, named the way 457's enum names them. */
    enum PillKind {
        NONE, BYOA_TRANSLATE, BYOA_TRANSLATED, PRODUCER_VIEW_TRANSLATIONS, PRODUCER_TRANSLATIONS_FAILED, META_AI_TRANSLATED,
        META_AI_TRANSLATE
    }

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.HIDE_FEED_HEADER_LINE.save(true);
        HookStatus.clear();
    }

    @After
    public void restore() {
        Settings.FEED_HEADER_LINE_HIDDEN.resetToDefault();
        Settings.REEL_HEADER_LINE_HIDDEN.resetToDefault();
        Settings.HIDE_FEED_HEADER_LINE.resetToDefault();
        Settings.HIDE_REEL_HEADER_LINE.resetToDefault();
        Settings.HIDE_AI_HEADER_LABELS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @Test
    public void startsOff() {
        Settings.HIDE_FEED_HEADER_LINE.resetToDefault();
        List<Kind> kinds = Arrays.asList(Kind.MUSIC_ATTRIBUTION, Kind.LOCATION);
        assertSame(kinds, HeaderLine.kinds(kinds));
    }

    /** The song and the place both go, so the post gets the name-only header and nothing slides. */
    @Test
    public void theSongAndThePlaceLeaveSoNothingSlides() {
        List<Kind> kinds = Arrays.asList(Kind.CLIPS_AUDIO_ATTRIBUTION, Kind.LOCATION, Kind.MEDIA_TOPIC, Kind.BASEL_ATTRIBUTION);

        List<?> kept = HeaderLine.kinds(kinds);

        assertEquals(Collections.emptyList(), kept);
        assertEquals("the list handed in is left alone", Kind.LOCATION, kinds.get(1));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(HeaderLine.COUNT_HIDDEN));
        assertTrue(HookStatus.missing(FamilyNames.FEED_HEADER_LINE).toString(),
                HookStatus.missing(FamilyNames.FEED_HEADER_LINE).isEmpty());
    }

    /**
     * #771: with Place left out of the pick, the place stays on the line on its own, so it stays put
     * instead of taking turns with the song. An ad keeps its Sponsored beside it, and with the line
     * shown, the pick does nothing.
     */
    @Test
    public void aPlaceLeftOutOfThePickStaysOnItsOwn() {
        Settings.FEED_HEADER_LINE_HIDDEN.save("SONG,SUGGESTED,OTHER");

        assertEquals(Collections.singletonList(Kind.LOCATION),
                HeaderLine.kinds(Arrays.asList(Kind.CLIPS_AUDIO_ATTRIBUTION, Kind.LOCATION, Kind.MEDIA_TOPIC)));
        assertEquals(Arrays.asList(Kind.SPONSORED, Kind.LOCATION),
                HeaderLine.kinds(Arrays.asList(Kind.SPONSORED, Kind.MUSIC_ATTRIBUTION, Kind.LOCATION)));
        assertEquals("a post with no place gets the name alone", Collections.emptyList(),
                HeaderLine.kinds(Arrays.asList(Kind.MUSIC_ATTRIBUTION, Kind.BASEL_ATTRIBUTION)));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(HeaderLine.COUNT_LEFT));

        Settings.HIDE_FEED_HEADER_LINE.save(false);
        List<Kind> kinds = Arrays.asList(Kind.MUSIC_ATTRIBUTION, Kind.LOCATION);
        assertSame("on its own it does nothing", kinds, HeaderLine.kinds(kinds));
    }

    /**
     * #771: each group takes its own kinds, the song with Dolby Atmos, "Suggested for you" with the
     * topic lines, and Other the rest. Of the kinds a pick leaves, only the first stays, so the line
     * never slides, and the cut ones are counted.
     */
    @Test
    public void eachGroupTakesItsOwnKindsAndOneLeftStaysPut() {
        Settings.FEED_HEADER_LINE_HIDDEN.save(HeaderLine.SUGGESTED);
        assertEquals(Collections.singletonList(Kind.LOCATION), HeaderLine.kinds(Arrays.asList(
                Kind.MEDIA_TOPIC, Kind.CARRERA_TOPIC_ATTRIBUTION, Kind.LOCATION, Kind.BASEL_ATTRIBUTION)));

        Settings.FEED_HEADER_LINE_HIDDEN.save(HeaderLine.SONG);
        assertEquals(Collections.singletonList(Kind.BASEL_ATTRIBUTION), HeaderLine.kinds(Arrays.asList(
                Kind.CLIPS_AUDIO_ATTRIBUTION, Kind.MUSIC_ATTRIBUTION, Kind.DOLBY_ATMOS_ATTRIBUTION, Kind.BASEL_ATTRIBUTION)));

        Settings.FEED_HEADER_LINE_HIDDEN.save(HeaderLine.OTHER);
        assertEquals(Collections.singletonList(Kind.MUSIC_ATTRIBUTION), HeaderLine.kinds(Arrays.asList(
                Kind.BASEL_ATTRIBUTION, Kind.MUSIC_ATTRIBUTION, Kind.LOCATION)));

        HookStatus.clear();
        Settings.FEED_HEADER_LINE_HIDDEN.save("");
        assertEquals("nothing picked, the first label stays alone", Arrays.asList(Kind.SPONSORED, Kind.MUSIC_ATTRIBUTION),
                HeaderLine.kinds(Arrays.asList(Kind.SPONSORED, Kind.MUSIC_ATTRIBUTION, Kind.LOCATION, Kind.MEDIA_TOPIC)));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(HeaderLine.COUNT_ONE_LEFT));
        assertTrue(report, report.contains(HeaderLine.COUNT_LEFT));
        List<Kind> single = Collections.singletonList(Kind.LOCATION);
        assertSame("one label alone already stays put", single, HeaderLine.kinds(single));
    }

    /** #771: a kind that isn't Instagram's enum stays and is counted, so Diagnostics shows a changed list. */
    @Test
    public void aKindThatIsntAnEnumStaysAndIsCounted() {
        List<?> kept = HeaderLine.kinds(Arrays.asList(Kind.MUSIC_ATTRIBUTION, "a new label"));
        assertEquals(Collections.singletonList("a new label"), kept);
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(HeaderLine.COUNT_UNKNOWN));
    }

    /** #771: the saved pick reads back without blanks, repeats or names it doesn't offer, in the list's order. */
    @Test
    public void thePickReadsBackInTheListsOrder() {
        assertEquals(Arrays.asList(HeaderLine.PLACE, HeaderLine.SONG),
                Arrays.asList(HeaderLine.parse(" PLACE,SONG,,BOGUS,SONG").toArray()));
        assertEquals("SONG,PLACE", HeaderLine.join(HeaderLine.parse("PLACE,SONG")));
        assertTrue(HeaderLine.parse(null).isEmpty());
        assertEquals(HeaderLine.ALL, HeaderLine.join(new java.util.HashSet<>(HeaderLine.OFFERED)));
        assertEquals("every group picked to start", HeaderLine.ALL, Settings.FEED_HEADER_LINE_HIDDEN.defaultValue);
        assertEquals(HeaderLine.ALL, Settings.REEL_HEADER_LINE_HIDDEN.defaultValue);
    }

    /** An ad keeps Sponsored and a paid partnership its label, in their order, and the rest goes. */
    @Test
    public void disclosuresStay() {
        List<Kind> kinds = Arrays.asList(Kind.SPONSORED, Kind.MUSIC_ATTRIBUTION, Kind.ORGANIC_BRANDED_CONTENT, Kind.LOCATION);

        List<?> kept = HeaderLine.kinds(kinds);

        assertEquals(Arrays.asList(Kind.SPONSORED, Kind.ORGANIC_BRANDED_CONTENT), kept);
        assertNotSame(kinds, kept);
    }

    /** A list of disclosures only, or of things that aren't Instagram's kinds, comes back as the same list. */
    @Test
    public void nothingToTakeIsTheSameList() {
        List<Kind> ad = Collections.singletonList(Kind.SPONSORED);
        assertSame(ad, HeaderLine.kinds(ad));
        List<Object> unknown = Arrays.asList("not a kind", 7);
        assertSame(unknown, HeaderLine.kinds(unknown));
    }

    /** Off, paused or before the settings are read, every label stays. */
    @Test
    public void offPausedAndUnreadyKeepEveryLabel() {
        List<Kind> kinds = Arrays.asList(Kind.MUSIC_ATTRIBUTION, Kind.LOCATION);

        Settings.HIDE_FEED_HEADER_LINE.save(false);
        assertSame(kinds, HeaderLine.kinds(kinds));
        Settings.HIDE_FEED_HEADER_LINE.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(kinds, HeaderLine.kinds(kinds));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertSame(kinds, HeaderLine.kinds(kinds)));
        assertEquals(Collections.emptyList(), HeaderLine.kinds(kinds));
    }

    /** A switch that throws keeps the labels and says which hook threw. */
    @Test
    public void aThrowingSwitchKeepsTheLabelsAndIsReported() {
        List<Kind> kinds = Arrays.asList(Kind.MUSIC_ATTRIBUTION, Kind.LOCATION);

        assertSame(kinds, HeaderLine.kinds(kinds, () -> {
            throw new IllegalStateException("broken switch");
        }));

        String missing = HookStatus.missing(FamilyNames.FEED_HEADER_LINE).toString();
        assertTrue(missing, missing.contains(HeaderLine.HOOK));
    }

    @Test
    public void nullAndEmptyStayAsTheyCame() {
        assertNull(HeaderLine.kinds(null));
        List<Kind> none = Collections.emptyList();
        assertSame(none, HeaderLine.kinds(none));
    }

    /** A reel line's kinds, named the way Instagram 456 names them. */
    enum ReelKind {
        MUSIC, SUGGESTED_IN_TOPIC, AIGM_ACCOUNT_LABEL, SPONSORED_LABEL, PAID_PARTNERSHIP, TRANSLATED_WITH_AI, LOCAL_BUSINESS,
        PUBLIC_ACCOUNT_FOLLOWERS, EDITS_ATTRIBUTION
    }

    /** Stand-ins for the reel line's shapes on 456: an interface, an empty object, one label, a sliding line. */
    interface ReelLine { }

    static final class NoLine implements ReelLine { }

    static final class Song implements ReelLine {
        final Object state = "song state";
    }

    static final class Partnership implements ReelLine {
        final Object state = "paid partnership state";
    }

    /** One AI label alone, its toString opening the way 457's AI-generated content label's does. */
    static final class AiInfo implements ReelLine {
        final Object media = "a reel";

        @Override
        public String toString() {
            return "AIGMMediaLabel(media=" + media + ")";
        }
    }

    /** A single song label, its toString opening the way 457's Music line's does. */
    static final class MusicLine implements ReelLine {
        @Override
        public String toString() {
            return "Music(song=a song)";
        }
    }

    /** A single place label, its toString opening the way 457's LocalBusiness line's does. */
    static final class PlaceLine implements ReelLine {
        @Override
        public String toString() {
            return "LocalBusiness(name=a cafe)";
        }
    }

    /** A single suggestion label, its toString opening the way 457's PublicAccountFollowers line's does. */
    static final class FollowersLine implements ReelLine {
        @Override
        public String toString() {
            return "PublicAccountFollowers(count=3)";
        }
    }

    /** 460's Translated with AI label: no toString of its own, as Redex left it. */
    static final class TranslatedLine implements ReelLine {
        final Object state = "translated state";
    }

    /** 460's Music label, with no toString either. */
    static final class BareMusicLine implements ReelLine {
        final Object state = "song state";
    }

    static final class Turn {
        final ReelKind kind;
        final Object line;

        Turn(ReelKind kind, Object line) {
            this.kind = kind;
            this.line = line;
        }
    }

    static final class Sliding implements ReelLine {
        static final Object SHARED = "a static field isn't read";
        final Object state = "cyclic state";
        final List<Turn> turns;

        Sliding(Turn... turns) {
            this.turns = Arrays.asList(turns);
        }
    }

    private final NoLine noLine = new NoLine();

    private void reelOn() {
        Settings.HIDE_REEL_HEADER_LINE.save(true);
    }

    @Test
    public void theReelSwitchStartsOffAndIsItsOwn() {
        Settings.HIDE_REEL_HEADER_LINE.resetToDefault();
        Song song = new Song();
        assertSame("the feed switch doesn't touch reels", song, HeaderLine.reelLine(song, noLine));
        Settings.HIDE_FEED_HEADER_LINE.save(false);
        reelOn();
        assertSame("and the reel switch works alone", noLine, HeaderLine.reelLine(song, noLine));
    }

    /** A reel's song line becomes Instagram's empty line, so the name sits alone. */
    @Test
    public void aReelsSongBecomesTheEmptyLine() {
        reelOn();
        assertSame(noLine, HeaderLine.reelLine(new Song(), noLine));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(HeaderLine.COUNT_REEL_HIDDEN));
        assertTrue(HookStatus.missing(FamilyNames.FEED_HEADER_LINE).toString(),
                HookStatus.missing(FamilyNames.FEED_HEADER_LINE).isEmpty());
    }

    /** The song and "Suggested for you" taking turns stop sliding, with nothing left. */
    @Test
    public void aSlidingLineWithoutADisclosureBecomesTheEmptyLine() {
        reelOn();
        Sliding sliding = new Sliding(new Turn(ReelKind.MUSIC, new Song()), new Turn(ReelKind.SUGGESTED_IN_TOPIC, new Song()),
                new Turn(ReelKind.AIGM_ACCOUNT_LABEL, new Song()));
        assertSame(noLine, HeaderLine.reelLine(sliding, noLine));
    }

    /** A paid partnership's turn is all that stays of a sliding line, as a line of its own. */
    @Test
    public void aSlidingLineKeepsItsPaidPartnershipTurn() {
        reelOn();
        Partnership partnership = new Partnership();
        Sliding sliding = new Sliding(new Turn(ReelKind.MUSIC, new Song()), new Turn(ReelKind.PAID_PARTNERSHIP, partnership));

        assertSame(partnership, HeaderLine.reelLine(sliding, noLine));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(HeaderLine.COUNT_REEL_KEPT));
    }

    /** A disclosure turn showing something that isn't a reel line can't stand in for one, so the line goes. */
    @Test
    public void aDisclosureTurnThatIsntALineIsntKept() {
        reelOn();
        Sliding sliding = new Sliding(null, new Turn(ReelKind.SPONSORED_LABEL, "not a line"), new Turn(ReelKind.MUSIC, new Song()));
        assertSame(noLine, HeaderLine.reelLine(sliding, noLine));
        assertTrue(HeaderLine.sameKind(new Song(), noLine));
        assertTrue(!HeaderLine.sameKind("text", noLine) && !HeaderLine.sameKind(null, noLine)
                && !HeaderLine.sameKind(new Song(), new Object()));
    }

    @Test
    public void theEmptyLineAndNullStayAsTheyCame() {
        reelOn();
        assertSame(noLine, HeaderLine.reelLine(noLine, noLine));
        assertNull(HeaderLine.reelLine(null, noLine));
        Song song = new Song();
        assertSame("with no empty line to give, the line stays", song, HeaderLine.reelLine(song, null));
    }

    /** Off, paused or before the settings are read, a reel keeps its line. */
    @Test
    public void offPausedAndUnreadyKeepTheReelLine() {
        Song song = new Song();
        Settings.HIDE_REEL_HEADER_LINE.save(false);
        assertSame(song, HeaderLine.reelLine(song, noLine));
        reelOn();

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(song, HeaderLine.reelLine(song, noLine));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertSame(song, HeaderLine.reelLine(song, noLine)));
        assertSame(noLine, HeaderLine.reelLine(song, noLine));
    }

    /** #787: with only the AI switch on, a post keeps its song and place and loses its AI labels. */
    @Test
    public void aPostLosesOnlyItsAiLabels() {
        Settings.HIDE_FEED_HEADER_LINE.save(false);
        List<Kind> kinds = Arrays.asList(Kind.MUSIC_ATTRIBUTION, Kind.GEN_AI_ATTRIBUTION, Kind.LOCATION, Kind.AIGM_ACCOUNT_LABEL);
        assertSame("off to start", kinds, HeaderLine.kinds(kinds));

        Settings.HIDE_AI_HEADER_LABELS.save(true);
        assertEquals(Arrays.asList(Kind.MUSIC_ATTRIBUTION, Kind.LOCATION), HeaderLine.kinds(kinds));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(HeaderLine.COUNT_AI_HIDDEN));
        List<Kind> plain = Arrays.asList(Kind.MUSIC_ATTRIBUTION, Kind.LOCATION);
        assertSame("no AI label, the same list", plain, HeaderLine.kinds(plain));

        Settings.HIDE_FEED_HEADER_LINE.save(true);
        assertEquals("the whole line's switch still takes everything", Collections.emptyList(), HeaderLine.kinds(kinds));
    }

    /** #787: a reel whose line is an AI label alone gets Instagram's empty line; a song alone stays. */
    @Test
    public void aReelsAiLabelAloneBecomesTheEmptyLine() {
        AiInfo label = new AiInfo();
        assertSame("off to start", label, HeaderLine.reelLine(label, noLine));
        Settings.HIDE_AI_HEADER_LABELS.save(true);

        assertSame(noLine, HeaderLine.reelLine(label, noLine));
        Song song = new Song();
        assertSame(song, HeaderLine.reelLine(song, noLine));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(HeaderLine.COUNT_AI_HIDDEN));
    }

    /**
     * #787: 460's reel labels have no toString, so a single label's kind comes from the table the patch writes. A
     * Translated with AI label goes with the AI switch, and a song stays while the reel pick leaves songs out. A class
     * named for kinds that disagree is told by its shape again.
     */
    @Test
    public void aReelsLabelIsToldByTheKindThePatchNamedForItsClass() {
        HeaderLine.kindsForTests(TranslatedLine.class.getName() + "=TRANSLATED_WITH_AI;" + BareMusicLine.class.getName()
                + "=MUSIC;" + Song.class.getName() + "=TRANSLATED_WITH_AI;" + Song.class.getName() + "=MUSIC");
        try {
            TranslatedLine translated = new TranslatedLine();
            assertSame("off to start", translated, HeaderLine.reelLine(translated, noLine));
            Settings.HIDE_AI_HEADER_LABELS.save(true);
            assertSame(noLine, HeaderLine.reelLine(translated, noLine));
            BareMusicLine song = new BareMusicLine();
            assertSame("a song isn't an AI label", song, HeaderLine.reelLine(song, noLine));
            Song unsure = new Song();
            assertSame("kinds that disagree name nothing", unsure, HeaderLine.reelLine(unsure, noLine));

            Settings.HIDE_AI_HEADER_LABELS.save(false);
            reelOn();
            Settings.REEL_HEADER_LINE_HIDDEN.save("SUGGESTED,OTHER");
            assertSame("a song stays when songs aren't picked", song, HeaderLine.reelLine(song, noLine));
            assertSame("Translated with AI is Other", noLine, HeaderLine.reelLine(translated, noLine));
            Settings.REEL_HEADER_LINE_HIDDEN.save(HeaderLine.SONG);
            assertSame(noLine, HeaderLine.reelLine(song, noLine));
        } finally {
            HeaderLine.kindsForTests(null);
        }
    }

    /** #787: a sliding line with an AI turn keeps its first other turn, on its own; one without stays as it came. */
    @Test
    public void aSlidingLineLosesItsAiTurns() {
        Settings.HIDE_AI_HEADER_LABELS.save(true);
        Song song = new Song();
        Sliding labeled = new Sliding(new Turn(ReelKind.AIGM_ACCOUNT_LABEL, new AiInfo()), new Turn(ReelKind.MUSIC, song),
                new Turn(ReelKind.SUGGESTED_IN_TOPIC, new Song()));
        assertSame(song, HeaderLine.reelLine(labeled, noLine));

        Sliding onlyAi = new Sliding(new Turn(ReelKind.AIGM_ACCOUNT_LABEL, new AiInfo()), new Turn(ReelKind.TRANSLATED_WITH_AI, new Song()));
        assertSame(noLine, HeaderLine.reelLine(onlyAi, noLine));

        Sliding plain = new Sliding(new Turn(ReelKind.MUSIC, new Song()), new Turn(ReelKind.SUGGESTED_IN_TOPIC, new Song()));
        assertSame(plain, HeaderLine.reelLine(plain, noLine));
    }

    /** #787: the whole line's reel switch wins over the AI one, and paused or unread the AI switch leaves the line. */
    @Test
    public void theAiSwitchStepsAsideForTheLineAndThePause() {
        Settings.HIDE_AI_HEADER_LABELS.save(true);
        Song song = new Song();
        reelOn();
        assertSame(noLine, HeaderLine.reelLine(song, noLine));
        Settings.HIDE_REEL_HEADER_LINE.save(false);

        AiInfo label = new AiInfo();
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(label, HeaderLine.reelLine(label, noLine));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertSame(label, HeaderLine.reelLine(label, noLine)));
        assertSame(noLine, HeaderLine.reelLine(label, noLine));
    }

    /**
     * #771: a reel's single label stays when its group is left out of the reel's own pick, counted as
     * left, and goes when its group is in it. The feed's pick doesn't touch reels.
     */
    @Test
    public void aReelsLabelFollowsTheReelPick() {
        reelOn();
        Settings.FEED_HEADER_LINE_HIDDEN.save("");
        Settings.REEL_HEADER_LINE_HIDDEN.save("SUGGESTED,OTHER");
        MusicLine song = new MusicLine();
        PlaceLine place = new PlaceLine();

        assertSame(song, HeaderLine.reelLine(song, noLine));
        assertSame(place, HeaderLine.reelLine(place, noLine));
        assertSame(noLine, HeaderLine.reelLine(new FollowersLine(), noLine));
        assertSame("an unknown label is Other", noLine, HeaderLine.reelLine(new Song(), noLine));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(HeaderLine.COUNT_REEL_LEFT));

        Settings.REEL_HEADER_LINE_HIDDEN.save(HeaderLine.SONG);
        assertSame(noLine, HeaderLine.reelLine(song, noLine));
        assertSame(place, HeaderLine.reelLine(place, noLine));
    }

    /**
     * #771: a sliding reel line stops sliding: its disclosure turn first, or else its first turn the
     * pick leaves alone, on its own.
     */
    @Test
    public void aSlidingReelLineKeepsItsFirstTurnOutsideThePick() {
        reelOn();
        Settings.REEL_HEADER_LINE_HIDDEN.save("SONG,SUGGESTED,OTHER");
        PlaceLine place = new PlaceLine();
        Sliding sliding = new Sliding(new Turn(ReelKind.MUSIC, new MusicLine()), new Turn(ReelKind.PUBLIC_ACCOUNT_FOLLOWERS, new FollowersLine()),
                new Turn(ReelKind.EDITS_ATTRIBUTION, new Song()), new Turn(ReelKind.LOCAL_BUSINESS, place));
        assertSame(place, HeaderLine.reelLine(sliding, noLine));

        Settings.REEL_HEADER_LINE_HIDDEN.save("");
        MusicLine song = new MusicLine();
        Sliding withSong = new Sliding(new Turn(ReelKind.MUSIC, song), new Turn(ReelKind.LOCAL_BUSINESS, new PlaceLine()));
        assertSame("nothing picked, the first turn stays alone", song, HeaderLine.reelLine(withSong, noLine));
        Partnership partnership = new Partnership();
        Sliding paid = new Sliding(new Turn(ReelKind.MUSIC, new MusicLine()), new Turn(ReelKind.PAID_PARTNERSHIP, partnership));
        assertSame("a disclosure turn comes first", partnership, HeaderLine.reelLine(paid, noLine));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(HeaderLine.COUNT_REEL_KEPT));
    }

    /** #771 and #787: with the reel line's switch on and nothing picked, an AI label still goes with the AI switch. */
    @Test
    public void anAiLabelGoesWhateverTheReelPick() {
        reelOn();
        Settings.REEL_HEADER_LINE_HIDDEN.save("");
        Settings.HIDE_AI_HEADER_LABELS.save(true);
        assertSame(noLine, HeaderLine.reelLine(new AiInfo(), noLine));
        MusicLine song = new MusicLine();
        Sliding labeled = new Sliding(new Turn(ReelKind.AIGM_ACCOUNT_LABEL, new AiInfo()), new Turn(ReelKind.MUSIC, song));
        assertSame(song, HeaderLine.reelLine(labeled, noLine));
    }

    /** A switch that throws keeps the reel's line and says which hook threw. */
    @Test
    public void aThrowingReelSwitchKeepsTheLineAndIsReported() {
        Song song = new Song();
        assertSame(song, HeaderLine.reelLine(song, noLine, () -> {
            throw new IllegalStateException("broken switch");
        }));
        String missing = HookStatus.missing(FamilyNames.FEED_HEADER_LINE).toString();
        assertTrue(missing, missing.contains(HeaderLine.REEL_HOOK));
    }

    /**
     * #787: with Hide AI labels under names on, a caption's "Translate with AI" offer goes and is counted. Its
     * "Translated with AI" pill, the plain translate pills and the creator's own stay, and with the switch off the
     * offer stays too.
     */
    @Test
    public void aCaptionLosesOnlyItsTranslateWithAiOffer() {
        assertFalse("off to start", HeaderLine.dropsPill(PillKind.META_AI_TRANSLATE));
        Settings.HIDE_AI_HEADER_LABELS.save(true);

        assertTrue(HeaderLine.dropsPill(PillKind.META_AI_TRANSLATE));
        for (PillKind kind : PillKind.values()) {
            if (kind != PillKind.META_AI_TRANSLATE) assertFalse(kind.name(), HeaderLine.dropsPill(kind));
        }
        assertFalse("not a pill kind", HeaderLine.dropsPill("META_AI_TRANSLATE"));
        assertFalse("nothing", HeaderLine.dropsPill(null));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(HeaderLine.COUNT_TRANSLATE_HIDDEN));
    }

    /** #787: paused, or before the settings are read, the offer stays. */
    @Test
    public void theTranslateOfferStaysPausedOrUnread() {
        Settings.HIDE_AI_HEADER_LABELS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(HeaderLine.dropsPill(PillKind.META_AI_TRANSLATE));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertFalse(HeaderLine.dropsPill(PillKind.META_AI_TRANSLATE)));
        assertTrue(HeaderLine.dropsPill(PillKind.META_AI_TRANSLATE));
    }

    /** A switch that throws keeps the offer and says which hook threw. */
    @Test
    public void aThrowingPillSwitchKeepsTheOfferAndIsReported() {
        assertFalse(HeaderLine.dropsPill(PillKind.META_AI_TRANSLATE, () -> {
            throw new IllegalStateException("broken switch");
        }));
        String missing = HookStatus.missing(FamilyNames.FEED_HEADER_LINE).toString();
        assertTrue(missing, missing.contains(HeaderLine.PILL_HOOK));
    }
}
