/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** What Keep in chat tells Instagram a photo or video message's view mode is, and when it leaves it alone. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class KeepInChatTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final BooleanSupplier THROWS = () -> {
        throw new IllegalStateException("settings went away");
    };

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.KEEP_IN_CHAT.save(true);
        HookStatus.clear();
        KeepInChat.clearRemembered();
    }

    @After
    public void restore() {
        Settings.KEEP_IN_CHAT.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        KeepInChat.clearRemembered();
    }

    /** The JSON reader Instagram parses a message with, standing in. */
    private static final Object READER = new Object();

    /** A message and its two media, standing in for Instagram's objects. */
    private static final class FakeMessage implements KeepInChat.Message {
        final Object visual = new Object();
        final Object item = new Object();
        final Map<Object, String> modes = new HashMap<>();
        boolean sent;
        boolean throwsOnRead;
        /** Whether reading its media throws, as for a message of another class. */
        boolean throwsOnMedia;
        /** The message's user_id, null until the parser has read it. */
        String sender;
        /** The id of the account the reader reads for, null for a reader with no account. */
        String viewer = "42";
        /** Media whose picture's link has run out. */
        final Set<Object> expired = new HashSet<>();
        /** Media that came with no picture. */
        final Set<Object> noPicture = new HashSet<>();
        /** Whether reading a reply's quote throws. */
        boolean throwsOnQuote;
        /** The view mode its visual media came with from the older raven_media format, before anything set one. */
        String olderMode;

        @Override
        public String viewModeOf(Object media) {
            if (modes.containsKey(media)) return modes.get(media);
            return media == visual ? olderMode : null;
        }

        @Override
        public boolean linkExpired(Object media) {
            return expired.contains(media);
        }

        @Override
        public Object picture(Object media) {
            return noPicture.contains(media) ? null : new Object();
        }

        /** Standing in for a reply's quote too: its two media are this message's. */
        @Override
        public Object quotedMedia(Object quote, int which) {
            if (throwsOnQuote) throw new ClassCastException("not a quote");
            return which == 0 ? visual : item;
        }

        @Override
        public boolean sentByYou(Object message) {
            if (throwsOnRead) throw new IllegalStateException("field went away");
            return sent;
        }

        @Override
        public String senderId(Object message) {
            return sender;
        }

        @Override
        public String viewerId(Object reader) {
            assertTrue("the reader the parser was given", reader == READER);
            return viewer;
        }

        @Override
        public Object visualMedia(Object message) {
            if (throwsOnMedia) throw new ClassCastException("not a message");
            return visual;
        }

        @Override
        public Object itemMedia(Object message) {
            return item;
        }

        @Override
        public void setViewMode(Object media, String mode) {
            modes.put(media, mode);
        }
    }

    @Test
    public void aViewOncePhotoYouSentKeepsItsModeWhicheverKeyComesFirst() {
        // The media is read first, then the message says it was sent by you.
        FakeMessage mine = new FakeMessage();
        assertEquals("permanent", KeepInChat.viewMode("once", mine.visual));
        mine.sent = true;
        KeepInChat.messageRead(mine, READER, mine);
        assertEquals("once", mine.modes.get(mine.visual));

        // The flag first: the message call after the media finds both.
        FakeMessage replay = new FakeMessage();
        replay.sent = true;
        assertEquals("permanent", KeepInChat.viewMode("replayable", replay.item));
        KeepInChat.messageRead(replay, READER, replay);
        assertEquals("replayable", replay.modes.get(replay.item));

        // A second call after the last store does nothing more.
        mine.modes.clear();
        KeepInChat.messageRead(mine, READER, mine);
        assertTrue(mine.modes.isEmpty());
    }

    @Test
    public void mediaYouReceiveAndMessagesWithNoFlagStayKept() {
        FakeMessage theirs = new FakeMessage();
        assertEquals("permanent", KeepInChat.viewMode("once", theirs.visual));
        KeepInChat.messageRead(theirs, READER, theirs);
        assertTrue("not sent by you: nothing restored", theirs.modes.isEmpty());

        // Media that was never rewritten (a mode Instagram keeps, or a media from before the switch) is never touched.
        FakeMessage sentOld = new FakeMessage();
        sentOld.sent = true;
        assertEquals("permanent", KeepInChat.viewMode("permanent", sentOld.visual));
        KeepInChat.messageRead(sentOld, READER, sentOld);
        assertTrue(sentOld.modes.isEmpty());
    }

    /**
     * #114: the copy of a view once photo you've just sent has no is_sent_by_viewer, and Instagram
     * tells it's yours by its user_id. Whichever comes first, the media or the user_id, the photo
     * gets its own mode back once both are in, and the report counts it.
     */
    @Test
    public void aViewOncePhotoYouSentWithoutTheFlagIsToldByItsSender() {
        FakeMessage mine = new FakeMessage();
        assertEquals("permanent", KeepInChat.viewMode("once", mine.visual));
        KeepInChat.messageRead(mine, READER, mine);
        assertTrue("no sender read yet: nothing restored", mine.modes.isEmpty());
        mine.sender = "42";
        KeepInChat.messageRead(mine, READER, mine);
        assertEquals("once", mine.modes.get(mine.visual));

        // The user_id first, then the media in message_item_dict.
        FakeMessage replay = new FakeMessage();
        replay.sender = "42";
        assertEquals("permanent", KeepInChat.viewMode("replayable", replay.item));
        KeepInChat.messageRead(replay, READER, replay);
        assertEquals("replayable", replay.modes.get(replay.item));

        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(KeepInChat.GAVE_BACK + " 2"));
        assertTrue(HookStatus.missing(FamilyNames.KEEP_IN_CHAT).toString(), HookStatus.missing(FamilyNames.KEEP_IN_CHAT).isEmpty());
    }

    @Test
    public void aViewOncePhotoSomeoneElseSentStaysKept() {
        FakeMessage theirs = new FakeMessage();
        theirs.sender = "7";
        assertEquals("permanent", KeepInChat.viewMode("once", theirs.visual));
        KeepInChat.messageRead(theirs, READER, theirs);
        assertTrue(theirs.modes.isEmpty());
        String report = HookStatus.report().toString();
        assertFalse(report, report.contains(KeepInChat.GAVE_BACK));
        assertFalse(report, report.contains(KeepInChat.NO_VIEWER));
    }

    /** A reader with no account goes by the one account readers have had, and with none the photo stays kept and is counted. */
    @Test
    public void aReaderWithNoAccountGoesByTheOnlyAccountSeen() {
        FakeMessage unknown = new FakeMessage();
        unknown.viewer = null;
        unknown.sender = "42";
        assertEquals("permanent", KeepInChat.viewMode("once", unknown.visual));
        KeepInChat.messageRead(unknown, READER, unknown);
        assertTrue("no account seen yet: stays kept", unknown.modes.isEmpty());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(KeepInChat.NO_VIEWER + " 1"));

        // A reader with the account comes along (someone else's message), and the next one without it goes by it.
        FakeMessage theirs = new FakeMessage();
        theirs.sender = "7";
        assertEquals("permanent", KeepInChat.viewMode("once", theirs.visual));
        KeepInChat.messageRead(theirs, READER, theirs);
        KeepInChat.messageRead(unknown, READER, unknown);
        assertEquals("once", unknown.modes.get(unknown.visual));
        assertTrue(theirs.modes.isEmpty());
    }

    /**
     * Two accounts signed in, B's messages read and then A's: a reader with no account could be
     * reading for either, so a view once photo A sent B isn't taken as sent by you. It stays kept,
     * so B opening it doesn't use it up, and it's counted. Readers with an account still tell their
     * own, and once cleared, one account is enough to go by again.
     */
    @Test
    public void withTwoAccountsAReaderWithNoAccountCantTell() {
        FakeMessage forB = new FakeMessage();
        forB.viewer = "7";
        forB.sender = "9";
        assertEquals("permanent", KeepInChat.viewMode("once", forB.visual));
        KeepInChat.messageRead(forB, READER, forB);
        FakeMessage forA = new FakeMessage();
        forA.sender = "9";
        assertEquals("permanent", KeepInChat.viewMode("once", forA.visual));
        KeepInChat.messageRead(forA, READER, forA);

        FakeMessage fromAToB = new FakeMessage();
        fromAToB.viewer = null;
        fromAToB.sender = "42";
        assertEquals("permanent", KeepInChat.viewMode("once", fromAToB.visual));
        KeepInChat.messageRead(fromAToB, READER, fromAToB);
        assertTrue("could be B's: stays kept", fromAToB.modes.isEmpty());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(KeepInChat.NO_VIEWER + " 1"));

        // A's own reader tells A's photo, and seeing A again doesn't make A the only account.
        FakeMessage mine = new FakeMessage();
        mine.sender = "42";
        assertEquals("permanent", KeepInChat.viewMode("once", mine.visual));
        KeepInChat.messageRead(mine, READER, mine);
        assertEquals("once", mine.modes.get(mine.visual));
        KeepInChat.messageRead(fromAToB, READER, fromAToB);
        assertTrue("still could be B's", fromAToB.modes.isEmpty());
        assertTrue(forA.modes.isEmpty());
        assertTrue(forB.modes.isEmpty());

        KeepInChat.clearRemembered();
        HookStatus.clear();
        FakeMessage theirs = new FakeMessage();
        theirs.sender = "7";
        assertEquals("permanent", KeepInChat.viewMode("once", theirs.visual));
        KeepInChat.messageRead(theirs, READER, theirs);
        FakeMessage unknown = new FakeMessage();
        unknown.viewer = null;
        unknown.sender = "42";
        assertEquals("permanent", KeepInChat.viewMode("once", unknown.visual));
        KeepInChat.messageRead(unknown, READER, unknown);
        assertEquals("one account again", "once", unknown.modes.get(unknown.visual));
        assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains(KeepInChat.NO_VIEWER));
    }

    /**
     * Instagram writes each message to its cache with the view mode its media holds. A kept one is
     * written with the mode the server sent, so the next read decides again; anything else is
     * written as it is.
     */
    @Test
    public void theCacheGetsTheViewModeTheServerSent() {
        FakeMessage theirs = new FakeMessage();
        theirs.sender = "7";
        assertEquals("permanent", KeepInChat.viewMode("replayable", theirs.visual));
        KeepInChat.messageRead(theirs, READER, theirs);
        assertEquals("replayable", KeepInChat.storedViewMode("permanent", theirs.visual));
        assertEquals("written again, the same", "replayable", KeepInChat.storedViewMode("permanent", theirs.visual));

        FakeMessage mine = new FakeMessage();
        mine.sender = "42";
        assertEquals("permanent", KeepInChat.viewMode("once", mine.visual));
        KeepInChat.messageRead(mine, READER, mine);
        assertEquals("given back already", "once", KeepInChat.storedViewMode("once", mine.visual));

        Object permanent = new Object();
        assertEquals("permanent", KeepInChat.viewMode("permanent", permanent));
        assertEquals("a real Keep in chat media", "permanent", KeepInChat.storedViewMode("permanent", permanent));
        assertEquals("permanent", KeepInChat.storedViewMode("permanent", null));
        assertNull(KeepInChat.storedViewMode(null, theirs.visual));

        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(KeepInChat.SAVED + " 2"));
    }

    @Test
    public void withTheSwitchOffTheCacheGetsWhatItWasGiven() {
        Settings.KEEP_IN_CHAT.resetToDefault();
        Object media = new Object();
        assertEquals("once", KeepInChat.viewMode("once", media));
        assertEquals("once", KeepInChat.storedViewMode("once", media));
        assertEquals("permanent", KeepInChat.storedViewMode("permanent", media));
        assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains(KeepInChat.SAVED));
    }

    @Test
    public void withTheSwitchOffNothingIsRememberedOrRestored() {
        Settings.KEEP_IN_CHAT.resetToDefault();
        FakeMessage mine = new FakeMessage();
        mine.sent = true;
        assertEquals("once", KeepInChat.viewMode("once", mine.visual));
        KeepInChat.messageRead(mine, READER, mine);
        assertTrue(mine.modes.isEmpty());
    }

    /**
     * A chat's long-press menu asks before it offers Save: a message holding a photo or video kept
     * in the chat, through either of its media, is one Save stays off.
     */
    @Test
    public void theSaveMenuIsToldWhichMessagesHoldAKeptPhotoOrVideo() {
        FakeMessage untouched = new FakeMessage();
        untouched.throwsOnMedia = true;
        assertFalse("nothing kept yet, so nothing read", KeepInChat.keptInChat(untouched, untouched));
        untouched.throwsOnMedia = false;

        FakeMessage visual = new FakeMessage();
        assertEquals("permanent", KeepInChat.viewMode("once", visual.visual));
        assertTrue(KeepInChat.keptInChat(visual, visual));
        assertTrue(KeepInChat.keptMedia(visual.visual));

        FakeMessage item = new FakeMessage();
        assertEquals("permanent", KeepInChat.viewMode("replayable", item.item));
        assertTrue(KeepInChat.keptInChat(item, item));

        assertFalse("media Keep in chat never touched", KeepInChat.keptInChat(untouched, untouched));
        assertFalse(KeepInChat.keptMedia(untouched.visual));
        assertFalse(KeepInChat.keptMedia(null));
        assertFalse(KeepInChat.keptInChat(null, visual));

        // A photo you sent gets its own view mode back, and with it Instagram's own answer.
        visual.sent = true;
        KeepInChat.messageRead(visual, READER, visual);
        assertFalse(KeepInChat.keptInChat(visual, visual));
        assertFalse(KeepInChat.keptMedia(visual.visual));
    }

    /** With the switch off nothing is kept, so the menu keeps Instagram's own answer. */
    @Test
    public void withTheSwitchOffTheSaveMenuFindsNothingKept() {
        Settings.KEEP_IN_CHAT.resetToDefault();
        FakeMessage theirs = new FakeMessage();
        assertEquals("once", KeepInChat.viewMode("once", theirs.visual));
        assertFalse(KeepInChat.keptInChat(theirs, theirs));
    }

    /** A message whose media can't be read while something is kept is treated as kept, and reported. */
    @Test
    public void aMessageTheSaveMenuCantReadKeepsSaveOff() {
        assertEquals("permanent", KeepInChat.viewMode("once", new Object()));
        FakeMessage other = new FakeMessage();
        other.throwsOnMedia = true;
        assertTrue(KeepInChat.keptInChat(other, other));
        String missing = HookStatus.missing(FamilyNames.KEEP_IN_CHAT).toString();
        assertTrue(missing, missing.contains("'" + KeepInChat.KEPT + "'"));
    }

    @Test
    public void aMessageThatCantBeReadIsReportedAndLeftKept() {
        FakeMessage mine = new FakeMessage();
        assertEquals("permanent", KeepInChat.viewMode("once", mine.visual));
        mine.throwsOnRead = true;
        KeepInChat.messageRead(mine, READER, mine);
        assertTrue(mine.modes.isEmpty());
        String missing = HookStatus.missing(FamilyNames.KEEP_IN_CHAT).toString();
        assertTrue(missing, missing.contains("'" + KeepInChat.SENDER + "'"));
        KeepInChat.messageRead(null, READER, mine);
    }

    /**
     * #871: across a restart this class keeps nothing. The cache gets the mode the server sent, and
     * the copy Instagram reads back from it is kept again while its link holds. One whose link ran
     * out by then gets Instagram's own bubble and is counted as such.
     */
    @Test
    public void aKeptPhotoReadBackFromTheCacheAfterARestartIsDecidedAgain() {
        FakeMessage before = new FakeMessage();
        before.sender = "7";
        assertEquals("permanent", KeepInChat.viewMode("once", before.visual));
        KeepInChat.messageRead(before, READER, before);
        String cached = KeepInChat.storedViewMode("permanent", before.visual);
        assertEquals("once", cached);

        KeepInChat.clearRemembered();
        FakeMessage stillShows = new FakeMessage();
        stillShows.sender = "7";
        assertEquals("permanent", KeepInChat.viewMode(cached, stillShows.visual));
        KeepInChat.messageRead(stillShows, READER, stillShows);
        assertTrue("kept again", stillShows.modes.isEmpty());
        assertTrue(KeepInChat.keptInChat(stillShows, stillShows));

        KeepInChat.clearRemembered();
        FakeMessage ranOut = new FakeMessage();
        ranOut.sender = "7";
        ranOut.expired.add(ranOut.visual);
        assertEquals("permanent", KeepInChat.viewMode(cached, ranOut.visual));
        KeepInChat.messageRead(ranOut, READER, ranOut);
        assertEquals("once", ranOut.modes.get(ranOut.visual));
        assertFalse(KeepInChat.keptInChat(ranOut, ranOut));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(KeepInChat.EXPIRED + " 1"));
        assertFalse(report, report.contains(KeepInChat.BLANK));
    }

    /**
     * #1041: a kept photo or video whose link has run out, or that came with no picture, gets its
     * own view mode back, so Instagram draws its own bubble instead of an empty box that never
     * loads. One that still shows stays kept.
     */
    @Test
    public void aKeptPhotoThatCantShowAnyMoreGetsInstagramsOwnBubble() {
        FakeMessage ranOut = new FakeMessage();
        ranOut.sender = "7";
        assertEquals("permanent", KeepInChat.viewMode("once", ranOut.visual));
        ranOut.expired.add(ranOut.visual);
        KeepInChat.messageRead(ranOut, READER, ranOut);
        assertEquals("once", ranOut.modes.get(ranOut.visual));

        FakeMessage blank = new FakeMessage();
        blank.sender = "7";
        assertEquals("permanent", KeepInChat.viewMode("replayable", blank.item));
        blank.noPicture.add(blank.item);
        KeepInChat.messageRead(blank, READER, blank);
        assertEquals("replayable", blank.modes.get(blank.item));

        FakeMessage showing = new FakeMessage();
        showing.sender = "7";
        assertEquals("permanent", KeepInChat.viewMode("once", showing.visual));
        KeepInChat.messageRead(showing, READER, showing);
        assertTrue("a photo that still shows stays kept", showing.modes.isEmpty());

        String report = HookStatus.report().toString();
        // #871: a report from a phone tells the two apart.
        assertTrue(report, report.contains(KeepInChat.EXPIRED + " 1"));
        assertTrue(report, report.contains(KeepInChat.BLANK + " 1"));
        assertFalse(report, report.contains(KeepInChat.GAVE_BACK));
    }

    /**
     * #1041: a reply's quote of a kept view once photo showed an empty box. The photo or video it
     * quotes gets the mode it came with back, so Instagram's own quote shows. The hook answers the
     * quote itself, and a quote it can't read is reported and left alone.
     */
    @Test
    public void aReplysQuoteOfAKeptPhotoGetsInstagramsOwnLook() {
        Object quote = new Object();
        FakeMessage quoted = new FakeMessage();
        assertEquals("permanent", KeepInChat.viewMode("once", quoted.visual));
        assertEquals("permanent", KeepInChat.viewMode("replayable", quoted.item));
        KeepInChat.readQuote(quote, quoted);
        assertEquals("once", quoted.modes.get(quoted.visual));
        assertEquals("replayable", quoted.modes.get(quoted.item));

        quoted.modes.clear();
        KeepInChat.readQuote(quote, quoted);
        assertTrue("read again, nothing more", quoted.modes.isEmpty());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(KeepInChat.QUOTED + " 2"));

        assertSame(quote, KeepInChat.quoteRead(quote));
        assertNull(KeepInChat.quoteRead(null));

        FakeMessage unreadable = new FakeMessage();
        assertEquals("permanent", KeepInChat.viewMode("once", unreadable.visual));
        unreadable.throwsOnQuote = true;
        KeepInChat.readQuote(quote, unreadable);
        assertTrue(unreadable.modes.isEmpty());
        String missing = HookStatus.missing(FamilyNames.KEEP_IN_CHAT).toString();
        assertTrue(missing, missing.contains("'" + KeepInChat.QUOTE + "'"));
    }

    private static final BooleanSupplier ON = () -> true;
    private static final BooleanSupplier OFF = () -> false;

    /**
     * #871: a view once or replayable photo that comes in Instagram's older raven_media format gets
     * its media from Instagram's post-processing, past the media parser. It's kept in the chat as it
     * arrives, counted, and goes to the cache with the mode it came with, as one the parser read does.
     */
    @Test
    public void aPhotoInTheOlderFormatIsKeptAsItArrives() {
        FakeMessage once = new FakeMessage();
        once.sender = "7";
        once.olderMode = "once";
        KeepInChat.migrated(once, "42", once, ON);
        assertEquals("permanent", once.modes.get(once.visual));
        assertTrue(KeepInChat.keptInChat(once, once));
        assertEquals("the cache gets the mode it came with", "once", KeepInChat.storedViewMode("permanent", once.visual));

        FakeMessage replay = new FakeMessage();
        replay.olderMode = "replayable";
        KeepInChat.migrated(replay, "42", replay, ON);
        assertEquals("no sender read: kept", "permanent", replay.modes.get(replay.visual));
        assertEquals("replayable", KeepInChat.storedViewMode("permanent", replay.visual));

        // Read again in the same pass: already kept, nothing more.
        once.modes.clear();
        KeepInChat.migrated(once, "42", once, ON);
        assertTrue(once.modes.isEmpty());

        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(KeepInChat.OLDER + " 2"));
        assertTrue(HookStatus.missing(FamilyNames.KEEP_IN_CHAT).toString(), HookStatus.missing(FamilyNames.KEEP_IN_CHAT).isEmpty());
    }

    /**
     * #871: one you sent in the older format keeps Instagram's own bubble, by its is_sent_by_viewer
     * or by its user_id matching the account the post-processing is for (#114). Someone else's stays kept.
     */
    @Test
    public void aPhotoYouSentInTheOlderFormatKeepsItsOwnBubble() {
        FakeMessage flagged = new FakeMessage();
        flagged.sent = true;
        flagged.olderMode = "once";
        KeepInChat.migrated(flagged, "42", flagged, ON);
        assertTrue(flagged.modes.isEmpty());
        assertFalse(KeepInChat.keptInChat(flagged, flagged));

        FakeMessage bySender = new FakeMessage();
        bySender.sender = "42";
        bySender.olderMode = "replayable";
        KeepInChat.migrated(bySender, "42", bySender, ON);
        assertTrue(bySender.modes.isEmpty());
        assertFalse(KeepInChat.keptMedia(bySender.visual));

        FakeMessage theirs = new FakeMessage();
        theirs.sender = "7";
        theirs.olderMode = "once";
        KeepInChat.migrated(theirs, "42", theirs, ON);
        assertEquals("permanent", theirs.modes.get(theirs.visual));

        // With no account handed over, it goes by the one account seen, as the parser's check does.
        FakeMessage noAccount = new FakeMessage();
        noAccount.sender = "42";
        noAccount.olderMode = "once";
        KeepInChat.migrated(noAccount, null, noAccount, ON);
        assertTrue("the account seen is 42", noAccount.modes.isEmpty());

        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(KeepInChat.OLDER + " 1"));
        assertFalse(report, report.contains(KeepInChat.NO_VIEWER));
    }

    /** With the switch off, or a mode Keep in chat leaves alone, the older format's photo keeps the mode it came with. */
    @Test
    public void withTheSwitchOffAPhotoInTheOlderFormatIsLeftAlone() {
        FakeMessage off = new FakeMessage();
        off.sender = "7";
        off.olderMode = "once";
        KeepInChat.migrated(off, "42", off, OFF);
        assertTrue(off.modes.isEmpty());
        assertFalse(KeepInChat.keptInChat(off, off));

        FakeMessage permanent = new FakeMessage();
        permanent.sender = "7";
        permanent.olderMode = "permanent";
        KeepInChat.migrated(permanent, "42", permanent, ON);
        assertTrue(permanent.modes.isEmpty());

        FakeMessage none = new FakeMessage();
        none.sender = "7";
        KeepInChat.migrated(none, "42", none, ON);
        assertTrue(none.modes.isEmpty());
        KeepInChat.migrated(null, "42", none, ON);

        // Unpatched, the stubs read nothing, and the hooks change nothing.
        KeepInChat.processing(new Object());
        KeepInChat.migrated(new Object());
        assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains(KeepInChat.OLDER));
        assertTrue(HookStatus.missing(FamilyNames.KEEP_IN_CHAT).toString(), HookStatus.missing(FamilyNames.KEEP_IN_CHAT).isEmpty());
    }

    /** #1041 for the older format: a photo whose link ran out, or that came with no picture, gets Instagram's own bubble. */
    @Test
    public void aPhotoInTheOlderFormatThatCantShowGetsInstagramsOwnBubble() {
        FakeMessage ranOut = new FakeMessage();
        ranOut.sender = "7";
        ranOut.olderMode = "once";
        ranOut.expired.add(ranOut.visual);
        KeepInChat.migrated(ranOut, "42", ranOut, ON);
        assertEquals("once", ranOut.modes.get(ranOut.visual));
        assertFalse(KeepInChat.keptInChat(ranOut, ranOut));

        FakeMessage blank = new FakeMessage();
        blank.sender = "7";
        blank.olderMode = "replayable";
        blank.noPicture.add(blank.visual);
        KeepInChat.migrated(blank, "42", blank, ON);
        assertEquals("replayable", blank.modes.get(blank.visual));

        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(KeepInChat.EXPIRED + " 1"));
        assertTrue(report, report.contains(KeepInChat.BLANK + " 1"));
    }

    /** A message in the older format that can't be read, or a switch that throws, is reported and left as it came. */
    @Test
    public void aMessageInTheOlderFormatThatCantBeReadIsReported() {
        FakeMessage other = new FakeMessage();
        other.throwsOnMedia = true;
        KeepInChat.migrated(other, "42", other, ON);
        assertTrue(other.modes.isEmpty());

        FakeMessage throwing = new FakeMessage();
        throwing.sender = "7";
        throwing.olderMode = "once";
        KeepInChat.migrated(throwing, "42", throwing, THROWS);
        assertTrue(throwing.modes.isEmpty());
        assertFalse(KeepInChat.keptMedia(throwing.visual));

        String missing = HookStatus.missing(FamilyNames.KEEP_IN_CHAT).toString();
        assertTrue(missing, missing.contains("'" + KeepInChat.MIGRATED + "'"));
    }

    @Test
    public void withTheSwitchOnViewOnceAndReplayableStayInChat() {
        assertEquals("permanent", KeepInChat.viewMode("once", new Object()));
        assertEquals("permanent", KeepInChat.viewMode("replayable", new Object()));
        assertTrue(HookStatus.missing(FamilyNames.KEEP_IN_CHAT).toString(), HookStatus.missing(FamilyNames.KEEP_IN_CHAT).isEmpty());

        assertEquals("permanent", KeepInChat.viewMode("permanent", new Object()));
        assertEquals("a mode Instagram adds later", "later", KeepInChat.viewMode("later", new Object()));
        assertNull(KeepInChat.viewMode(null, new Object()));
    }

    @Test
    public void offPausedUnreadyAndThrowingLeaveItToInstagram() {
        Settings.KEEP_IN_CHAT.resetToDefault();
        assertFalse(Settings.KEEP_IN_CHAT.get());
        assertEquals("once", KeepInChat.viewMode("once", new Object()));
        Settings.KEEP_IN_CHAT.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("replayable", KeepInChat.viewMode("replayable", new Object()));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertEquals("once", KeepInChat.viewMode("once", new Object())));
        assertEquals("permanent", KeepInChat.viewMode("once", new Object()));

        assertEquals("once", KeepInChat.viewMode("once", new Object(), THROWS));
        String missing = HookStatus.missing(FamilyNames.KEEP_IN_CHAT).toString();
        assertTrue(missing, missing.contains("'" + KeepInChat.SWITCH + "'"));
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }
}
