/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

import app.hushgram.extension.instagram.direct.SeenChoices.Choice;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * When the chat seen receipt is held back, when Instagram sends it, and how a chat marked read by
 * hand lets its own receipt through. Runtime decisions only: the other person seeing Seen, or not,
 * needs a check with two accounts on a phone.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ThreadSeenTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final BooleanSupplier THROWS = () -> {
        throw new IllegalStateException("settings went away");
    };
    private static final BooleanSupplier ON = () -> true;
    private static final BooleanSupplier OFF = () -> false;

    /** Instagram's own Mark as read, and another row of the same menu. */
    private static final Object MARK = new Object();
    private static final Object UNREAD = new Object();

    /** Two accounts signed in on one phone. */
    private static final Session SESSION = new Session("a1");
    private static final Session OTHER = new Session("a2");

    /** The chat store of the first account. */
    private static final Store STORE = new Store(SESSION);

    private final long[] now = {5_000L};
    private final LongSupplier clock = () -> now[0];
    private FakeChats chats;

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(true);
        HookStatus.clear();
        ThreadSeen.forgetMarks();
        ShadowToast.reset();
        chats = new FakeChats();
    }

    @After
    public void restore() {
        Settings.READ_WITHOUT_SEEN_RECEIPT.resetToDefault();
        Settings.KEEP_CHATS_UNREAD.resetToDefault();
        Settings.VIEW_DM_MEDIA_ANONYMOUSLY.resetToDefault();
        Settings.SEEN_PER_CHAT.resetToDefault();
        Settings.MARK_SEEN_ON_REPLY.resetToDefault();
        Settings.MARK_SEEN_ON_REACTION.resetToDefault();
        Settings.MARK_READ_IN_CHAT.resetToDefault();
        MessagesLock.resetForTests();
        Settings.LOCK_MESSAGES.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        ThreadSeen.forgetMarks();
    }

    /** Under the messages lock a chat isn't read yet, so it isn't recorded seen either, whatever the switches say (#649). */
    @Test
    public void aLockedChatStaysUnread() {
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        Settings.LOCK_MESSAGES.save(true);
        Receipt receipt = receipt("t1", "m1");
        assertFalse("without the lock's patch in", ThreadSeen.keepUnread(receipt, STORE, ThreadSeen::keepsUnread, chats, clock));

        MessagesLock.watch(RuntimeEnvironment.getApplication());
        assertTrue(ThreadSeen.keepUnread(receipt, STORE, ThreadSeen::keepsUnread, chats, clock));
        assertTrue(ThreadSeen.hold(receipt, SESSION, ThreadSeen::switchedOn, chats, clock));

        MessagesLock.openForTests();
        assertFalse(ThreadSeen.keepUnread(receipt, STORE, ThreadSeen::keepsUnread, chats, clock));
        assertFalse(ThreadSeen.hold(receipt, SESSION, ThreadSeen::switchedOn, chats, clock));
        assertTrue(chats.sent.isEmpty());
        assertNothingReported();
    }

    @Test
    public void withTheSwitchOnTheReceiptIsHeld() {
        assertTrue(ThreadSeen.hold(null, null));
        assertTrue(ThreadSeen.hold(receipt("t1", "m1"), SESSION));
        assertNothingReported();
    }

    @Test
    public void offToStartAndOffSendTheReceipt() {
        Settings.READ_WITHOUT_SEEN_RECEIPT.resetToDefault();
        assertFalse(Settings.READ_WITHOUT_SEEN_RECEIPT.defaultValue);
        assertFalse(ThreadSeen.hold(null, null));
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        assertFalse(ThreadSeen.hold(null, null));
    }

    /** The view-once switch is a separate choice in both directions. */
    @Test
    public void viewOnceMediaIsAnIndependentChoice() {
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        Settings.VIEW_DM_MEDIA_ANONYMOUSLY.save(true);
        assertFalse(ThreadSeen.hold(null, null));
        Settings.VIEW_DM_MEDIA_ANONYMOUSLY.save(false);
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(true);
        assertTrue(ThreadSeen.hold(null, null));
        assertFalse(VisualSeen.hold());
    }

    @Test
    public void pausedAndUnreadySendTheReceipt() {
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(ThreadSeen.hold(null, null));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertFalse(ThreadSeen.hold(null, null)));
        SettingsContextRule.beforeThePauseIsDecided(() -> assertFalse(ThreadSeen.hold(null, null)));

        assertTrue(ThreadSeen.hold(null, null));
    }

    @Test
    public void aThrowingSwitchSendsTheReceiptAndIsReported() {
        assertFalse(ThreadSeen.hold(null, null, THROWS));

        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains("'" + ThreadSeen.SWITCH + "'"));
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }

    @Test
    public void aLongPressOffersMarkAsReadOnceWhileTheSwitchIsOn() {
        List<Object> rows = new ArrayList<>(Collections.singletonList(UNREAD));
        ThreadSeen.offerMarkRead(rows, MARK);
        ThreadSeen.offerMarkRead(rows, MARK);
        assertEquals(List.of(UNREAD, MARK), rows);

        List<Object> empty = new ArrayList<>();
        ThreadSeen.offerMarkRead(empty, null);
        ThreadSeen.offerMarkRead(null, MARK);
        assertTrue(empty.isEmpty());
        assertNothingReported();
    }

    @Test
    public void offPausedAndUnreadyOfferNoRow() {
        List<Object> rows = new ArrayList<>();
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        ThreadSeen.offerMarkRead(rows, MARK);
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        ThreadSeen.offerMarkRead(rows, MARK);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> ThreadSeen.offerMarkRead(rows, MARK));
        SettingsContextRule.beforeThePauseIsDecided(() -> ThreadSeen.offerMarkRead(rows, MARK));
        assertTrue(rows.isEmpty());

        ThreadSeen.offerMarkRead(rows, MARK);
        assertEquals(List.of(MARK), rows);
    }

    @Test
    public void aThrowingSwitchOffersNoRowAndIsReported() {
        List<Object> rows = new ArrayList<>();
        ThreadSeen.offerMarkRead(rows, MARK, THROWS);
        assertTrue(rows.isEmpty());
        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains("'" + ThreadSeen.ROW + "'"));
    }

    @Test
    public void markAsReadSendsThatChatsReceiptThroughInstagram() {
        Key key = new Key("t1");
        assertTrue(mark(MARK, chat("m1", "s1"), key));
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
        assertEquals(List.of(key), chats.cleared);
        assertEquals("Marked as read", toast());

        assertFalse("the marked message's receipt goes through", hold(receipt("t1", "m1")));
        assertEquals(Set.of(ReadMarks.key("a1", "t1", "m1")), marksOnFile().keySet());
        assertNothingReported();
    }

    @Test
    public void onlyTheMarkedChatsReceiptGoesThrough() {
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        assertTrue(hold(receipt("t2", "m1")));
        assertTrue(hold(null));
        assertFalse(hold(receipt("t1", "m1")));
        assertTrue(hold(receipt("t2", "m2")));
    }

    /**
     * Instagram tries a receipt again when it fails, and after a restart reads it back from its
     * queue as a new object. The mark isn't used up, so every try goes through.
     */
    @Test
    public void aReceiptLetThroughGoesThroughAgainWhenInstagramRetriesIt() {
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        Receipt sent = receipt("t1", "m1");
        assertFalse(hold(sent));
        assertFalse(hold(sent));
        assertFalse(hold(receipt("t1", "m1")));
        assertEquals("marking it read sends it once", 1, chats.sent.size());
    }

    /** A message that arrives after the chat was marked read has a receipt of its own, which stays held. */
    @Test
    public void aNewerMessageInAMarkedChatStaysHeld() {
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        assertTrue(hold(receipt("t1", "m2")));
        assertFalse(hold(receipt("t1", "m1")));

        assertTrue(mark(MARK, chat("m2", "s1"), new Key("t1")));
        assertFalse(hold(receipt("t1", "m2")));
        assertFalse(hold(receipt("t1", "m1")));
    }

    /** With two accounts on the phone, a chat marked read on one doesn't let the other's receipt through. */
    @Test
    public void aMarkCountsOnlyForTheAccountItWasMadeOn() {
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        assertTrue(ThreadSeen.hold(receipt("t1", "m1"), OTHER, ON, chats, clock));
        assertTrue(ThreadSeen.hold(receipt("t1", "m1"), new Session(null), ON, chats, clock));
        assertTrue(ThreadSeen.hold(receipt("t1", "m1"), null, ON, chats, clock));
        assertFalse(hold(receipt("t1", "m1")));

        assertTrue(ThreadSeen.markRead(MARK, MARK, OTHER, chat("m1", "s1"), new Key("t1"), ON, chats, clock));
        assertFalse(ThreadSeen.hold(receipt("t1", "m1"), OTHER, ON, chats, clock));
        assertEquals(List.of("a1:t1/m1/s1", "a2:t1/m1/s1"), chats.sent);
        assertEquals(2, marksOnFile().size());
    }

    /** Instagram keeps a queued receipt across a restart and sends it later, so the mark is kept on file for it. */
    @Test
    public void aMarkOutlivesARestart() {
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        ThreadSeen.restartForTests();
        assertFalse(hold(receipt("t1", "m1")));
        assertTrue(hold(receipt("t1", "m2")));
        assertEquals(1, marksOnFile().size());

        now[0] += ReadMarks.KEEP_MS + 1;
        ThreadSeen.restartForTests();
        assertTrue("a mark past its day is dropped when the file is read", hold(receipt("t1", "m1")));
        assertTrue(marksOnFile().isEmpty());
    }

    /** A mark lasts a day, long enough for a receipt Instagram sends once it's back online, and no longer. */
    @Test
    public void aMarkLastsADay() {
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        now[0] += ReadMarks.KEEP_MS;
        assertFalse(hold(receipt("t1", "m1")));
        now[0] += 1;
        assertTrue(hold(receipt("t1", "m1")));
        assertTrue("its entry on file goes with it", marksOnFile().isEmpty());

        assertTrue(mark(MARK, chat("m2", "s1"), new Key("t1")));
        now[0] -= ReadMarks.KEEP_MS + 1;
        assertTrue("a clock set back by more than a day doesn't keep a mark longer", hold(receipt("t1", "m2")));
    }

    /** At most 200 marks are kept, and the oldest goes first, on file too. */
    @Test
    public void onlyTheNewestMarksAreKept() {
        for (int message = 0; message <= ReadMarks.MAX_MARKS; message++) {
            now[0]++;
            ThreadSeen.markReadTogether(SESSION, "t1", "m" + message, ON, chats, clock);
        }
        assertTrue("the oldest is gone", hold(receipt("t1", "m0")));
        assertFalse(hold(receipt("t1", "m1")));
        assertFalse(hold(receipt("t1", "m" + ReadMarks.MAX_MARKS)));
        assertEquals(ReadMarks.MAX_MARKS, marksOnFile().size());

        ThreadSeen.restartForTests();
        assertTrue(hold(receipt("t1", "m0")));
        assertFalse(hold(receipt("t1", "m1")));
        assertEquals(ReadMarks.MAX_MARKS, marksOnFile().size());
    }

    /** A file with more marks than are kept, or a value that isn't a time, is put right when it's read. */
    @Test
    public void aFileWithTooManyOrBrokenMarksIsCleanedWhenRead() {
        SharedPreferences.Editor edit = file().edit();
        for (int message = 0; message <= ReadMarks.MAX_MARKS; message++) {
            edit.putLong(ReadMarks.key("a1", "t1", "m" + message), now[0] + message);
        }
        edit.putString(ReadMarks.key("a1", "t1", "broken"), "not a time");
        edit.commit();
        ThreadSeen.restartForTests();

        assertTrue(hold(receipt("t1", "m0")));
        assertFalse(hold(receipt("t1", "m1")));
        assertTrue(hold(receipt("t1", "broken")));
        assertEquals(ReadMarks.MAX_MARKS, marksOnFile().size());
    }

    @Test
    public void markingAChatAgainKeepsItsMarkForAnotherDay() {
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        now[0] += ReadMarks.KEEP_MS - 1;
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        now[0] += ReadMarks.KEEP_MS - 1;
        assertFalse(hold(receipt("t1", "m1")));
        assertEquals(List.of("a1:t1/m1/s1", "a1:t1/m1/s1"), chats.sent);
    }

    @Test
    public void otherRowsAndTheSwitchOffLeaveTheTapToInstagram() {
        Key key = new Key("t1");
        assertFalse(mark(UNREAD, chat("m1", "s1"), key));
        assertFalse(mark(null, chat("m1", "s1"), key));
        assertFalse(ThreadSeen.markRead(MARK, MARK, SESSION, chat("m1", "s1"), key, OFF, chats, clock));
        assertTrue(chats.sent.isEmpty());
        assertTrue(chats.cleared.isEmpty());
        assertTrue(hold(receipt("t1", "m1")));
    }

    @Test
    public void offPausedAndUnreadyLeaveTheTapToInstagram() {
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        assertFalse(tap());
        assertFalse(ThreadSeen.markRead(MARK, MARK, SESSION, chat("m1", "s1"), new Key("t1")));
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(tap());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertFalse(tap()));
        SettingsContextRule.beforeThePauseIsDecided(() -> assertFalse(tap()));
        assertTrue(chats.sent.isEmpty());
        assertTrue(chats.cleared.isEmpty());
        assertTrue(hold(receipt("t1", "m1")));
        assertTrue(ThreadSeen.hold(receipt("t1", "m1"), SESSION));
    }

    /** A chat whose message, ids or account can't be read is told so, and no mark is kept for it. */
    @Test
    public void aChatWithNothingToMarkIsToldSo() {
        assertTrue(mark(MARK, new Chat(null), new Key("t1")));
        assertTrue(mark(MARK, chat("", "s1"), new Key("t1")));
        assertTrue(mark(MARK, chat("m1", null), new Key("t1")));
        assertTrue(mark(MARK, chat("m1", "s1"), new Key(null)));
        assertTrue(ThreadSeen.markRead(MARK, MARK, new Session(null), chat("m1", "s1"), new Key("t1"), ON, chats, clock));
        assertEquals("Couldn't mark as read", toast());
        assertTrue(chats.sent.isEmpty());
        assertTrue(chats.cleared.isEmpty());
        assertTrue(hold(receipt("t1", "m1")));
        assertTrue(marksOnFile().isEmpty());
    }

    /** Unpatched bridges answer nothing, which reads the same as a chat with nothing to mark. */
    @Test
    public void unpatchedBridgesMarkNothing() {
        assertTrue(ThreadSeen.markRead(MARK, MARK, SESSION, new Object(), new Object()));
        assertEquals("Couldn't mark as read", toast());
        ThreadSeen.markReadTogether(SESSION, new Object(), "t1", "m1", "s1");
        assertTrue(marksOnFile().isEmpty());
        assertTrue(ThreadSeen.hold(new Object(), SESSION));
        assertNothingReported();
    }

    /** A chat preview's Mark as read sends the receipt for the ids it read, and says so when it can't. */
    @Test
    public void aPreviewMarksItsChatReadUpToTheMessageItShows() {
        Key key = new Key("t1");
        assertEquals(ThreadSeen.MARK_SENT, ThreadSeen.markChat(SESSION, key, "m1", "s1", chats, clock));
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
        assertEquals(List.of(key), chats.cleared);
        assertEquals("Marked as read", toast());
        assertFalse(hold(receipt("t1", "m1")));

        ShadowToast.reset();
        assertEquals(ThreadSeen.MARK_NOTHING, ThreadSeen.markChat(SESSION, new Key("t2"), null, "s1", chats, clock));
        assertEquals(ThreadSeen.MARK_NOTHING, ThreadSeen.markChat(SESSION, new Key("t2"), "m2", null, chats, clock));
        assertEquals("Couldn't mark as read", toast());

        chats.sendThrows = true;
        assertEquals(ThreadSeen.MARK_FAILED, ThreadSeen.markChat(SESSION, new Key("t3"), "m3", "s1", chats, clock));
        assertTrue(hold(receipt("t3", "m3")));
        assertEquals(1, chats.sent.size());
    }

    /** Unpatched, the preview's Mark as read sends nothing and reports it didn't. */
    @Test
    public void unpatchedPreviewMarkSendsNothing() {
        assertFalse(ThreadSeen.canMarkRead(SESSION, new Key("t1")));
        assertFalse(ThreadSeen.markReadNow(SESSION, new Key("t1"), "m1", "s1"));
        assertTrue(marksOnFile().isEmpty());
    }

    /** #13: a chat's preview offers Mark as read where that chat holds its receipts, whatever the switch says. */
    @Test
    public void thePreviewMarksAChatReadWhereItsOwnChoiceHoldsIt() {
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        assertFalse("no choices, so the switch decides",
                ThreadSeen.canMarkRead(SESSION, new Key("t1"), ThreadSeen::switchedOn, chats));
        choose("t1", Choice.HOLD);
        choose("t2", Choice.SEND);
        assertTrue(ThreadSeen.canMarkRead(SESSION, new Key("t1"), ThreadSeen::switchedOn, chats));
        assertFalse("t3 follows the switch", ThreadSeen.canMarkRead(SESSION, new Key("t3"), ThreadSeen::switchedOn, chats));
        assertFalse("t1 on another account follows the switch",
                ThreadSeen.canMarkRead(OTHER, new Key("t1"), ThreadSeen::switchedOn, chats));
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(true);
        assertFalse("t2 sends Seen anyway", ThreadSeen.canMarkRead(SESSION, new Key("t2"), ThreadSeen::switchedOn, chats));
        assertTrue(ThreadSeen.canMarkRead(SESSION, new Key("t3"), ThreadSeen::switchedOn, chats));
        assertNothingReported();

        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        chats.accountThrows = true;
        assertFalse("an account that can't be read follows the switch",
                ThreadSeen.canMarkRead(SESSION, new Key("t1"), ThreadSeen::switchedOn, chats));
        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains("'" + ThreadSeen.CHOICE + "'"));
    }

    @Test
    public void aFailedSendTakesItsMarkBackAndIsReported() {
        chats.sendThrows = true;
        assertFalse(mark(MARK, chat("m1", "s1"), new Key("t1")));
        assertEquals("Couldn't mark as read", toast());
        chats.sendThrows = false;
        assertTrue(hold(receipt("t1", "m1")));
        assertTrue(marksOnFile().isEmpty());
        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains("'" + ThreadSeen.MARK + "'"));
    }

    /** A failed send for a message already marked read leaves the earlier mark, which a queued receipt may still need. */
    @Test
    public void aFailedSendKeepsAnEarlierMarkForTheSameMessage() {
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        chats.sendThrows = true;
        assertFalse(mark(MARK, chat("m1", "s1"), new Key("t1")));
        chats.sendThrows = false;
        assertFalse(hold(receipt("t1", "m1")));
    }

    @Test
    public void aFailedUnreadClearStillSendsAndIsReported() {
        chats.clearThrows = true;
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
        assertEquals("Marked as read", toast());
        assertFalse(hold(receipt("t1", "m1")));
        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains("'" + ThreadSeen.MARK + "'"));
    }

    /** While a mark is kept, a receipt whose chat, message or account can't be read stays held rather than going out unasked. */
    @Test
    public void anUnreadableReceiptStaysHeldWhileAMarkIsKept() {
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        assertTrue(hold(new Object()));
        assertTrue(hold(receipt("t1", null)));
        assertTrue(hold(receipt(null, "m1")));
        chats.keyThrows = true;
        assertTrue(hold(receipt("t1", "m1")));
        chats.keyThrows = false;
        chats.messageThrows = true;
        assertTrue(hold(receipt("t1", "m1")));
        chats.messageThrows = false;
        chats.accountThrows = true;
        assertTrue(hold(receipt("t1", "m1")));
        chats.accountThrows = false;

        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains("'" + ThreadSeen.PASS + "'"));
        assertFalse(hold(receipt("t1", "m1")));
    }

    /** With no mark kept, receipts are held without reading them at all. */
    @Test
    public void withNoMarkKeptReceiptsAreNotRead() {
        chats.keyThrows = true;
        chats.messageThrows = true;
        chats.accountThrows = true;
        assertTrue(ThreadSeen.hold(receipt("t1", "m1"), SESSION, ON, () -> false, OFF, OFF, chats, clock));
        assertNothingReported();
    }

    /** Off, a mark made before keeps nothing back: every receipt goes, and the mark waits. */
    @Test
    public void theSwitchOffSendsEveryReceiptAndKeepsTheMark() {
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        assertFalse(ThreadSeen.hold(receipt("t2", "m2"), SESSION, OFF, chats, clock));
        assertFalse(ThreadSeen.hold(receipt("t1", "m1"), SESSION, OFF, chats, clock));
        assertFalse(hold(receipt("t1", "m1")));
        assertTrue(hold(receipt("t2", "m2")));
    }

    /** Chats picked together and marked read with Instagram's own Mark as read let their receipts through, as a long press does. */
    @Test
    public void chatsMarkedReadTogetherLetTheirReceiptsThrough() {
        ThreadSeen.markReadTogether(SESSION, "t1", "m1", ON, chats, clock);
        ThreadSeen.markReadTogether(SESSION, "t2", "m2", ON, chats, clock);
        assertFalse(hold(receipt("t1", "m1")));
        assertFalse(hold(receipt("t2", "m2")));
        assertTrue(hold(receipt("t3", "m3")));
        assertTrue("a newer message stays held", hold(receipt("t1", "m4")));
        assertTrue(ThreadSeen.hold(receipt("t1", "m1"), OTHER, ON, chats, clock));
        assertTrue("Instagram's own sender sends them", chats.sent.isEmpty());
        assertNothingReported();

        ThreadSeen.restartForTests();
        assertFalse(hold(receipt("t2", "m2")));
    }

    @Test
    public void offPausedAndUnreadyMarkNothingTogether() {
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        together();
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        together();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(this::together);
        SettingsContextRule.beforeThePauseIsDecided(this::together);
        ThreadSeen.markReadTogether(SESSION, "t1", "", ON, chats, clock);
        ThreadSeen.markReadTogether(SESSION, null, "m1", ON, chats, clock);
        ThreadSeen.markReadTogether(new Session(null), "t1", "m1", ON, chats, clock);
        assertTrue(marksOnFile().isEmpty());
        assertTrue(hold(receipt("t1", "m1")));
        assertNothingReported();
    }

    @Test
    public void aThrowingSwitchOrAccountMarksNothingTogetherAndIsReported() {
        ThreadSeen.markReadTogether(SESSION, "t1", "m1", THROWS, chats, clock);
        chats.accountThrows = true;
        ThreadSeen.markReadTogether(SESSION, "t2", "m2", ON, chats, clock);
        chats.accountThrows = false;
        assertTrue(hold(receipt("t1", "m1")));
        assertTrue(hold(receipt("t2", "m2")));
        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains("'" + ThreadSeen.TOGETHER + "'"));
    }

    @Test
    public void withBothSwitchesOnAnOpenedChatStaysUnread() {
        assertTrue(Settings.KEEP_CHATS_UNREAD.defaultValue);
        assertTrue("with nothing marked read, nothing is read off the receipt", ThreadSeen.keepUnread(null, null));
        assertTrue(keep(receipt("t1", "m1")));
        assertTrue(ThreadSeen.keepUnread(receipt("t1", "m1"), STORE, ThreadSeen::keepsUnread, chats, clock));
        assertNothingReported();
    }

    @Test
    public void aChatMarkedReadClearsAndANewerMessageStaysUnread() {
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        assertFalse("Mark as read clears the chat it marked", keep(receipt("t1", "m1")));
        assertTrue("a newer message in the same chat stays unread", keep(receipt("t1", "m2")));
        assertTrue(keep(receipt("t2", "m1")));
        assertTrue("a mark on one account leaves the other's chats unread",
                ThreadSeen.keepUnread(receipt("t1", "m1"), new Store(OTHER), ON, chats, clock));

        ThreadSeen.restartForTests();
        assertFalse("the mark outlives a restart, as the receipt it lets through does", keep(receipt("t1", "m1")));
        assertTrue(keep(receipt("t1", "m2")));

        now[0] += ReadMarks.KEEP_MS + 1;
        assertTrue("once the mark is past its age, the chat is kept unread again", keep(receipt("t1", "m1")));
        assertNothingReported();
    }

    @Test
    public void chatsMarkedReadTogetherClearToo() {
        ThreadSeen.markReadTogether(SESSION, "t1", "m1", ON, chats, clock);
        assertFalse(keep(receipt("t1", "m1")));
        assertTrue(keep(receipt("t3", "m3")));
        assertNothingReported();
    }

    @Test
    public void offTheSubSwitchOffPausedAndUnreadyClearTheChat() {
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        assertFalse("with receipts sent, the chat clears as it always has", ThreadSeen.keepUnread(null, null));
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(true);

        Settings.KEEP_CHATS_UNREAD.save(false);
        assertFalse(ThreadSeen.keepUnread(null, null));
        assertTrue("the receipt is still held", ThreadSeen.hold(null, null));
        Settings.KEEP_CHATS_UNREAD.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(ThreadSeen.keepUnread(null, null));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertFalse(ThreadSeen.keepUnread(null, null)));
        SettingsContextRule.beforeThePauseIsDecided(() -> assertFalse(ThreadSeen.keepUnread(null, null)));

        assertTrue(ThreadSeen.keepUnread(null, null));
        assertNothingReported();
    }

    @Test
    public void aReceiptOrStoreThatCantBeReadClearsTheChat() {
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        assertFalse(keep(null));
        assertFalse(keep(receipt(null, "m2")));
        assertFalse(keep(receipt("t1", "")));
        assertFalse(ThreadSeen.keepUnread(receipt("t1", "m2"), null, ON, chats, clock));
        assertFalse(ThreadSeen.keepUnread(receipt("t1", "m2"), new Store(new Session(null)), ON, chats, clock));
        assertNothingReported();
    }

    @Test
    public void aThrowingSwitchOrStoreClearsTheChatAndIsReported() {
        assertFalse(ThreadSeen.keepUnread(receipt("t1", "m1"), STORE, THROWS, chats, clock));
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        chats.storeThrows = true;
        assertFalse(keep(receipt("t1", "m2")));
        chats.storeThrows = false;
        chats.keyThrows = true;
        assertFalse(keep(receipt("t1", "m2")));
        chats.keyThrows = false;
        assertTrue(keep(receipt("t1", "m2")));

        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains("'" + ThreadSeen.UNREAD + "'"));
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }

    /** #186: with Keep chats unread here off, a chat opened while its receipt is held reads as read until a newer message. */
    @Test
    public void withKeepUnreadOffAnOpenedChatStaysReadUntilANewerMessage() {
        Settings.KEEP_CHATS_UNREAD.save(false);
        assertTrue("the receipt is still held", hold(receipt("t1", "m1")));
        assertTrue("the chat opened while m1 was newest reads as read", read(summary("t1", "m1")));
        assertFalse("a newer message lets Instagram decide", read(summary("t1", "m2")));
        assertFalse("another chat isn't kept", read(summary("t2", "m1")));
        assertFalse("another account's chat isn't kept",
                ThreadSeen.readHere(summary("t1", "m1"), OTHER, ThreadSeen::readsHere, chats));

        assertTrue(hold(receipt("t1", "m2")));
        assertTrue("opened again, the chat reads as read up to its new newest message", read(summary("t1", "m2")));
        assertFalse(read(summary("t1", "m1")));
        assertNothingReported();
    }

    /** #186: a refresh asks Instagram's seen check about the message opened here, which must answer seen. */
    @Test
    public void theMessageOpenedHereIsSeenOnThatAccountOnly() {
        Settings.KEEP_CHATS_UNREAD.save(false);
        assertFalse("nothing kept yet", seen(summary("t1", "m1"), "a1", "m1"));
        assertTrue(hold(receipt("t1", "m1")));
        assertTrue("the message opened here is seen, whatever the summary's newest", seen(summary("t1", "m2"), "a1", "m1"));
        assertFalse("a newer message isn't", seen(summary("t1", "m2"), "a1", "m2"));
        assertFalse("another person's seen state is Instagram's", seen(summary("t1", "m1"), "a2", "m1"));
        assertFalse("another chat isn't kept", seen(summary("t2", "m1"), "a1", "m1"));
        assertFalse(seen(null, "a1", "m1"));
        assertFalse(seen(summary(null, "m1"), "a1", "m1"));
        assertFalse(seen(summary("t1", "m1"), null, "m1"));
        assertFalse(seen(summary("t1", "m1"), "a1", null));
        assertFalse(seen(summary("t1", "m1"), "", ""));

        Settings.KEEP_CHATS_UNREAD.save(true);
        assertFalse("with chats kept unread, Instagram decides", seen(summary("t1", "m1"), "a1", "m1"));
        Settings.KEEP_CHATS_UNREAD.save(false);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(seen(summary("t1", "m1"), "a1", "m1"));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertTrue(seen(summary("t1", "m1"), "a1", "m1"));
        assertFalse("as built, Instagram's summary can't be read", ThreadSeen.seenHere(summary("t1", "m1"), "a1", "m1"));
        assertNothingReported();

        assertFalse(ThreadSeen.seenHere(summary("t1", "m1"), "a1", "m1", THROWS, chats));
        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains("'" + ThreadSeen.READ + "'"));
    }

    @Test
    public void withKeepUnreadOnNoChatIsKeptRead() {
        assertTrue(hold(receipt("t1", "m1")));
        assertEquals(0, ThreadSeen.openedForTests());
        assertFalse(read(summary("t1", "m1")));
        assertNothingReported();
    }

    @Test
    public void aChatMarkedReadIsntKeptRead() {
        Settings.KEEP_CHATS_UNREAD.save(false);
        assertTrue(mark(MARK, chat("m1", "s1"), new Key("t1")));
        assertFalse("its receipt goes through", hold(receipt("t1", "m1")));
        assertEquals(0, ThreadSeen.openedForTests());
        assertNothingReported();
    }

    @Test
    public void offKeepUnreadOnPausedAndUnreadyLetInstagramDecide() {
        Settings.KEEP_CHATS_UNREAD.save(false);
        assertTrue(hold(receipt("t1", "m1")));
        assertTrue(ThreadSeen.readHere(summary("t1", "m1"), SESSION, ThreadSeen::readsHere, chats));

        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        assertFalse(read(summary("t1", "m1")));
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(true);

        Settings.KEEP_CHATS_UNREAD.save(true);
        assertFalse("with chats kept unread, Instagram decides", read(summary("t1", "m1")));
        Settings.KEEP_CHATS_UNREAD.save(false);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(read(summary("t1", "m1")));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertFalse(read(summary("t1", "m1"))));
        SettingsContextRule.beforeThePauseIsDecided(() -> assertFalse(read(summary("t1", "m1"))));

        assertTrue(read(summary("t1", "m1")));
        assertFalse("as built, Instagram's summary can't be read", ThreadSeen.readHere(summary("t1", "m1"), SESSION));
        assertNothingReported();
    }

    @Test
    public void aSummaryOrAccountThatCantBeReadLetsInstagramDecide() {
        Settings.KEEP_CHATS_UNREAD.save(false);
        assertTrue(hold(receipt("t1", "m1")));
        assertFalse(read(null));
        assertFalse(read(new Object()));
        assertFalse(read(summary(null, "m1")));
        assertFalse(read(summary("t1", null)));
        assertFalse(read(summary("t1", "")));
        assertFalse(ThreadSeen.readHere(summary("t1", "m1"), new Session(null), ThreadSeen::readsHere, chats));
        assertFalse(ThreadSeen.readHere(summary("t1", "m1"), null, ThreadSeen::readsHere, chats));
        assertNothingReported();
    }

    @Test
    public void aThrowIsReportedAndLetsInstagramDecide() {
        assertFalse(ThreadSeen.readHere(summary("t1", "m1"), SESSION, THROWS, chats));
        Settings.KEEP_CHATS_UNREAD.save(false);
        assertTrue(hold(receipt("t1", "m1")));
        chats.summaryThrows = true;
        assertFalse(read(summary("t1", "m1")));
        chats.summaryThrows = false;
        assertTrue(read(summary("t1", "m1")));

        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains("'" + ThreadSeen.READ + "'"));
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }

    @Test
    public void aChatThatCantBeKeptStillHasItsReceiptHeld() {
        Settings.KEEP_CHATS_UNREAD.save(false);
        assertTrue(ThreadSeen.hold(receipt("t1", "m1"), SESSION, ON, THROWS, chats, clock));
        chats.accountThrows = true;
        assertTrue(hold(receipt("t1", "m1")));
        chats.accountThrows = false;
        assertTrue(hold(receipt(null, "m1")));
        assertTrue(hold(receipt("t1", null)));
        assertTrue(ThreadSeen.hold(receipt("t1", "m1"), new Session(null), ON, chats, clock));
        assertEquals(0, ThreadSeen.openedForTests());

        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains("'" + ThreadSeen.READ + "'"));
    }

    @Test
    public void aChatKeptReadOutlivesARestart() {
        Settings.KEEP_CHATS_UNREAD.save(false);
        assertTrue(hold(receipt("t1", "m1")));
        assertEquals(Collections.singleton(ReadHere.key("a1", "t1")), openedOnFile().keySet());
        ThreadSeen.restartForTests();
        assertTrue(read(summary("t1", "m1")));
        assertFalse(read(summary("t1", "m2")));
    }

    /** At most 500 chats are kept, and the one opened longest ago goes first, on file too. */
    @Test
    public void onlyTheChatsOpenedLastAreKeptRead() {
        Settings.KEEP_CHATS_UNREAD.save(false);
        for (int thread = 0; thread <= ReadHere.MAX_CHATS; thread++) {
            now[0]++;
            assertTrue(hold(receipt("t" + thread, "m1")));
        }
        assertFalse("the one opened longest ago is gone", read(summary("t0", "m1")));
        assertTrue(read(summary("t1", "m1")));
        assertTrue(read(summary("t" + ReadHere.MAX_CHATS, "m1")));
        assertEquals(ReadHere.MAX_CHATS, openedOnFile().size());

        ThreadSeen.restartForTests();
        assertFalse(read(summary("t0", "m1")));
        assertTrue(read(summary("t1", "m1")));
        assertEquals(ReadHere.MAX_CHATS, ThreadSeen.openedForTests());
    }

    /** A file with more chats than are kept, or a value that isn't a time and a message, is put right when it's read. */
    @Test
    public void aFileWithTooManyOrBrokenChatsIsCleanedWhenRead() {
        SharedPreferences.Editor edit = openedFile().edit();
        for (int thread = 0; thread <= ReadHere.MAX_CHATS; thread++) {
            edit.putString(ReadHere.key("a1", "t" + thread), (now[0] + thread) + "/m1");
        }
        edit.putString(ReadHere.key("a1", "words"), "not a time/m1");
        edit.putString(ReadHere.key("a1", "empty"), "7/");
        edit.putLong(ReadHere.key("a1", "number"), 7L);
        edit.commit();
        ThreadSeen.restartForTests();
        Settings.KEEP_CHATS_UNREAD.save(false);

        assertFalse(read(summary("t0", "m1")));
        assertTrue(read(summary("t1", "m1")));
        assertFalse(read(summary("words", "m1")));
        assertEquals(ReadHere.MAX_CHATS, openedOnFile().size());
    }

    @Test
    public void aChatViewedHereMovesTheDividersCursorToWhatWasViewed() {
        Settings.KEEP_CHATS_UNREAD.save(false);
        assertTrue(hold(receipt("t1", "m3")));
        Reader reader = new Reader(SESSION, "m1", "m1", "m2", "m3", "m4");
        move(reader, "t1");
        assertEquals("the newest message viewed here", "m3", reader.cursor.at());
        assertNothingReported();
    }

    @Test
    public void aCursorAlreadyAtOrPastWhatWasViewedStaysPut() {
        Settings.KEEP_CHATS_UNREAD.save(false);
        assertTrue(hold(receipt("t1", "m2")));
        Reader same = new Reader(SESSION, "m2", "m1", "m2", "m3");
        move(same, "t1");
        assertEquals("m2", same.cursor.at());
        Reader past = new Reader(SESSION, "m3", "m1", "m2", "m3");
        move(past, "t1");
        assertEquals("the cursor never moves back", "m3", past.cursor.at());
    }

    @Test
    public void aCursorMissingFromTheLoadedItemsMovesToWhatWasViewed() {
        Settings.KEEP_CHATS_UNREAD.save(false);
        assertTrue(hold(receipt("t1", "m2")));
        Reader reader = new Reader(SESSION, "m0", "m1", "m2", "m3");
        move(reader, "t1");
        assertEquals("m2", reader.cursor.at());
    }

    @Test
    public void aChatNotViewedHereOrNotLoadedKeepsTheServersCursor() {
        Settings.KEEP_CHATS_UNREAD.save(false);
        assertTrue(hold(receipt("t1", "m3")));
        Reader other = new Reader(SESSION, "m1", "m1", "m2", "m3");
        move(other, "t2");
        assertEquals("a chat nothing was viewed in", "m1", other.cursor.at());
        Reader account = new Reader(OTHER, "m1", "m1", "m2", "m3");
        move(account, "t1");
        assertEquals("another account's chat", "m1", account.cursor.at());
        Reader unloaded = new Reader(SESSION, "m1", "m1", "m2");
        move(unloaded, "t1");
        assertEquals("the viewed message isn't among the loaded items", "m1", unloaded.cursor.at());
        Reader none = new Reader(SESSION, "m1", "m1", "m2", "m3");
        none.items = null;
        move(none, "t1");
        assertEquals("m1", none.cursor.at());
    }

    @Test
    public void theCursorStaysWithTheSwitchOffKeepUnreadOnPausedAndUnready() {
        Settings.KEEP_CHATS_UNREAD.save(false);
        assertTrue(hold(receipt("t1", "m3")));
        Reader reader = new Reader(SESSION, "m1", "m1", "m2", "m3");

        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        move(reader, "t1");
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(true);

        Settings.KEEP_CHATS_UNREAD.save(true);
        move(reader, "t1");
        Settings.KEEP_CHATS_UNREAD.save(false);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        move(reader, "t1");
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> move(reader, "t1"));
        assertFalse("none of those moved it", reader.cursor.moved);
        move(reader, "t1");
        assertEquals("m3", reader.cursor.at());
    }

    @Test
    public void aReaderThatCantBeReadNeverThrowsAndLeavesTheCursor() {
        Settings.KEEP_CHATS_UNREAD.save(false);
        assertTrue(hold(receipt("t1", "m3")));
        Reader reader = new Reader(SESSION, "m1", "m1", "m2", "m3");
        chats.cursorThrows = true;
        move(reader, "t1");
        assertEquals("m1", reader.cursor.at());
        ThreadSeen.localCursor(reader, null, new Key("t1"));
        assertEquals("as built, Instagram's cursor can't be moved", "m1", reader.cursor.at());
        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }

    private void move(Reader reader, String thread) {
        ThreadSeen.localCursor(reader, new Key(thread), ThreadSeen::readsHere, chats);
    }

    private boolean read(Object summary) {
        return ThreadSeen.readHere(summary, SESSION, ThreadSeen::readsHere, chats);
    }

    private boolean seen(Object summary, String account, String message) {
        return ThreadSeen.seenHere(summary, account, message, ThreadSeen::readsHere, chats);
    }

    private boolean keep(Object receipt) {
        return ThreadSeen.keepUnread(receipt, STORE, ON, chats, clock);
    }

    private boolean mark(Object chosen, Object thread, Object key) {
        return ThreadSeen.markRead(chosen, MARK, SESSION, thread, key, ON, chats, clock);
    }

    /** A tap on Mark as read with the switch read as the hook reads it. */
    private boolean tap() {
        return ThreadSeen.markRead(MARK, MARK, SESSION, chat("m1", "s1"), new Key("t1"), ThreadSeen::switchedOn, chats, clock);
    }

    /** Chat t1 marked read with others, with the switch read as the hook reads it. */
    private void together() {
        ThreadSeen.markReadTogether(SESSION, "t1", "m1", ThreadSeen::switchedOn, chats, clock);
    }

    private boolean hold(Object receipt) {
        return ThreadSeen.hold(receipt, SESSION, ON, chats, clock);
    }

    private static void assertNothingReported() {
        assertTrue(HookStatus.missing(FamilyNames.THREAD_SEEN).toString(),
                HookStatus.missing(FamilyNames.THREAD_SEEN).isEmpty());
    }

    private static SharedPreferences file() {
        return RuntimeEnvironment.getApplication().getSharedPreferences(ReadMarks.FILE, Context.MODE_PRIVATE);
    }

    private static Map<String, ?> marksOnFile() {
        return file().getAll();
    }

    private static SharedPreferences openedFile() {
        return RuntimeEnvironment.getApplication().getSharedPreferences(ReadHere.FILE, Context.MODE_PRIVATE);
    }

    private static Map<String, ?> openedOnFile() {
        return openedFile().getAll();
    }

    private static Chat chat(String message, String sender) {
        return new Chat(new Message(message, sender));
    }

    private static Summary summary(String thread, String newest) {
        return new Summary(thread, newest);
    }

    /** Holds a receipt with Mark a chat seen when you reply on, as the hook does. */
    private boolean holdForReply(Receipt receipt, Session session) {
        return ThreadSeen.hold(receipt, session, ON, () -> false, ON, chats, clock);
    }

    @Test
    public void aReplyLetsTheHeldReceiptThrough() {
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        assertTrue(chats.sent.isEmpty());
        ThreadSeen.replied(SESSION, new Composer("t1"), true, ON, chats, clock);
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
        assertEquals("the chat's unread mark comes off", 1, chats.cleared.size());
        assertNothingReported();
        ThreadSeen.replied(SESSION, new Composer("t1"), true, ON, chats, clock);
        assertEquals("a second reply sends nothing more", 1, chats.sent.size());
    }

    @Test
    public void theNewestHeldReceiptIsTheOneAReplySends() {
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        assertTrue(holdForReply(receipt("t1", "m2", "s2"), SESSION));
        ThreadSeen.replied(SESSION, new Composer("t1"), true, ON, chats, clock);
        assertEquals(List.of("a1:t1/m2/s2"), chats.sent);
    }

    @Test
    public void aReplyOnlyTouchesItsOwnChatAndAccount() {
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        ThreadSeen.replied(SESSION, new Composer("t2"), true, ON, chats, clock);
        ThreadSeen.replied(OTHER, new Composer("t1"), true, ON, chats, clock);
        assertTrue(chats.sent.isEmpty());
        ThreadSeen.replied(SESSION, new Composer("t1"), true, ON, chats, clock);
        assertEquals(1, chats.sent.size());
    }

    @Test
    public void aMessageThatDidNotGoOrASwitchedOffReplyLeavesItHeld() {
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        ThreadSeen.replied(SESSION, new Composer("t1"), false, ON, chats, clock);
        ThreadSeen.replied(SESSION, new Composer("t1"), true, OFF, chats, clock);
        assertTrue(chats.sent.isEmpty());
        ThreadSeen.replied(SESSION, new Composer("t1"), true, ON, chats, clock);
        assertEquals("still held until a reply that went", 1, chats.sent.size());
    }

    @Test
    public void withTheSwitchOffNothingIsRememberedToSend() {
        assertTrue(ThreadSeen.hold(receipt("t1", "m1"), SESSION, ON, () -> false, OFF, chats, clock));
        ThreadSeen.replied(SESSION, new Composer("t1"), true, ON, chats, clock);
        assertTrue(chats.sent.isEmpty());
    }

    @Test
    public void aReceiptWithNoReadableSenderStaysHeld() {
        assertTrue(holdForReply(new Receipt("t1", "m1", null), SESSION));
        ThreadSeen.replied(SESSION, new Composer("t1"), true, ON, chats, clock);
        assertTrue(chats.sent.isEmpty());
    }

    @Test
    public void aComposerWhoseChatCantBeReadSendsNothing() {
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        ThreadSeen.replied(SESSION, new Object(), true, ON, chats, clock);
        ThreadSeen.replied(SESSION, null, true, ON, chats, clock);
        assertTrue(chats.sent.isEmpty());
        ThreadSeen.replied(SESSION, new Composer("t1"), true, ON, chats, clock);
        assertEquals(1, chats.sent.size());
    }

    @Test
    public void aFailedSendKeepsTheReceiptForTheNextReply() {
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        chats.sendThrows = true;
        ThreadSeen.replied(SESSION, new Composer("t1"), true, ON, chats, clock);
        assertTrue(chats.sent.isEmpty());
        chats.sendThrows = false;
        HookStatus.clear();
        ThreadSeen.replied(SESSION, new Composer("t1"), true, ON, chats, clock);
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
    }

    /**
     * Instagram queues a chat's receipt once, and a chat already recorded seen here isn't queued again after it
     * restarts, so a reply then let nothing go (#1287). The receipt held before is kept on file: the reply sends it,
     * the hold lets that one through when it comes back, and nothing more goes.
     */
    @Test
    public void aReplyAfterARestartSendsTheHeldReceiptOnceThroughTheHold() {
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        ThreadSeen.restartProcessForTests();
        ThreadSeen.replied(SESSION, new Composer("t1"), true, ON, chats, clock);
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
        assertTrue("with no key, the unread mark is left as it is", chats.cleared.isEmpty());
        assertFalse("the receipt the reply queued goes through the hold", holdForReply(receipt("t1", "m1"), SESSION));
        ThreadSeen.restartProcessForTests();
        ThreadSeen.replied(SESSION, new Composer("t1"), true, ON, chats, clock);
        ThreadSeen.sentFrom(SESSION, sent("t1"), true, ON, chats, clock);
        assertEquals("a later reply sends nothing more", 1, chats.sent.size());
        assertNothingReported();
    }

    /** Kept over a restart, a held receipt goes only with something sent into its chat, on its account (#1287). */
    @Test
    public void aReceiptKeptOverARestartGoesOnlyWithAReplyIntoItsChat() {
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        assertTrue(ThreadSeen.hold(receipt("t2", "m2"), SESSION, ON, () -> false, OFF, chats, clock));
        ThreadSeen.restartProcessForTests();
        ThreadSeen.replied(SESSION, new Composer("t2"), true, ON, chats, clock);
        ThreadSeen.replied(OTHER, new Composer("t1"), true, ON, chats, clock);
        ThreadSeen.replied(SESSION, new Composer("t1"), false, ON, chats, clock);
        ThreadSeen.replied(SESSION, new Composer("t1"), true, OFF, chats, clock);
        ThreadSeen.sentFrom(SESSION, new Object(), true, ON, chats, clock);
        assertTrue("no reply into that chat sends nothing", chats.sent.isEmpty());
        ThreadSeen.sentFrom(SESSION, sent("t1"), true, ON, chats, clock);
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
        assertEquals("a sent message has its chat's key, so the unread mark comes off", 1, chats.cleared.size());
        assertNothingReported();
    }

    /** A GIF, a sticker, a photo, a voice message or the heart, queued for [threads] (#922). */
    private static Sent sent(String... threads) {
        List<Object> keys = new ArrayList<>();
        for (String thread : threads) keys.add(new Key(thread));
        return new Sent(keys);
    }

    @Test
    public void somethingSentLetsTheHeldReceiptThroughAsAReplyDoes() {
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        ThreadSeen.sentFrom(SESSION, sent("t1"), true, ON, chats, clock);
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
        assertEquals("the chat's unread mark comes off", 1, chats.cleared.size());
        assertNothingReported();
        ThreadSeen.sentFrom(SESSION, sent("t1"), true, ON, chats, clock);
        ThreadSeen.replied(SESSION, new Composer("t1"), true, ON, chats, clock);
        assertEquals("the next send and the composer's own answer send nothing more", 1, chats.sent.size());
    }

    @Test
    public void somethingSentOnlyTouchesTheChatsItGoesToOnItsAccount() {
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        assertTrue(holdForReply(receipt("t3", "m3"), SESSION));
        ThreadSeen.sentFrom(SESSION, sent("t2"), true, ON, chats, clock);
        ThreadSeen.sentFrom(OTHER, sent("t1"), true, ON, chats, clock);
        assertTrue(chats.sent.isEmpty());
        ThreadSeen.sentFrom(SESSION, sent("t1", "t3"), true, ON, chats, clock);
        assertEquals("one share to two chats lets both go", List.of("a1:t1/m1/s1", "a1:t3/m3/s1"), chats.sent);
        assertNothingReported();
    }

    @Test
    public void aTaskTheQueueDidNotTakeOrThatIsNoMessageLeavesItHeld() {
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        ThreadSeen.sentFrom(SESSION, sent("t1"), false, ON, chats, clock);
        ThreadSeen.sentFrom(SESSION, new Object(), true, ON, chats, clock);
        ThreadSeen.sentFrom(SESSION, null, true, ON, chats, clock);
        assertTrue("a reaction or a seen receipt in the queue isn't a reply", chats.sent.isEmpty());
        assertNothingReported();
        ThreadSeen.sentFrom(SESSION, sent("t1"), true, ON, chats, clock);
        assertEquals(1, chats.sent.size());
    }

    @Test
    public void withTheReplySwitchOffSomethingSentLeavesItHeld() {
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        ThreadSeen.sentFrom(SESSION, sent("t1"), true, OFF, chats, clock);
        assertTrue(chats.sent.isEmpty());
        assertTrue(ThreadSeen.hold(receipt("t2", "m2"), SESSION, ON, () -> false, OFF, chats, clock));
        ThreadSeen.sentFrom(SESSION, sent("t2"), true, ON, chats, clock);
        assertTrue("a receipt held with the switch off isn't a reply's to send", chats.sent.isEmpty());
        assertNothingReported();
    }

    @Test
    public void somethingSentWhoseChatsOrAccountCantBeReadLeavesItHeld() {
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        ThreadSeen.sentFrom(SESSION, new Sent(null), true, ON, chats, clock);
        ThreadSeen.sentFrom(SESSION, new Sent(List.of(new Object())), true, ON, chats, clock);
        ThreadSeen.sentFrom(new Object(), sent("t1"), true, ON, chats, clock);
        assertTrue(chats.sent.isEmpty());
        assertNothingReported();
        chats.sentThrows = true;
        ThreadSeen.sentFrom(SESSION, sent("t1"), true, ON, chats, clock);
        assertTrue(chats.sent.isEmpty());
        assertFalse("a task that can't be read is reported", HookStatus.missing(FamilyNames.THREAD_SEEN).isEmpty());
        chats.sentThrows = false;
        HookStatus.clear();
        ThreadSeen.sentFrom(SESSION, sent("t1"), true, ON, chats, clock);
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
    }

    @Test
    public void aFailedSendKeepsTheReceiptForTheNextThingSent() {
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        chats.sendThrows = true;
        ThreadSeen.sentFrom(SESSION, sent("t1"), true, ON, chats, clock);
        assertTrue(chats.sent.isEmpty());
        chats.sendThrows = false;
        HookStatus.clear();
        ThreadSeen.sentFrom(SESSION, sent("t1"), true, ON, chats, clock);
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
    }

    @Test
    public void theHookAsBuiltSendsNothingAndNeverThrows() {
        Settings.MARK_SEEN_ON_REPLY.save(true);
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        ThreadSeen.sent(SESSION, sent("t1"), 1);
        ThreadSeen.sent(null, null, 0);
        assertNothingReported();
        ThreadSeen.sentFrom(SESSION, sent("t1"), true, ON, chats, clock);
        assertEquals("without the patch's bridges nothing counts as sent, so the receipt was still held",
                List.of("a1:t1/m1/s1"), chats.sent);
    }

    /** Holds a receipt with only Mark a chat seen when you react on (#772). */
    private boolean holdForReaction(Receipt receipt, Session session) {
        return ThreadSeen.hold(receipt, session, ON, () -> false, OFF, OFF, ON, chats, clock);
    }

    private void react(Session session, String thread, String item, String sender, boolean created, BooleanSupplier on) {
        ThreadSeen.reacted(session, new Key(thread), sender == null ? null : new Message(item, sender), item, created, on,
                chats, clock);
    }

    @Test
    public void aReactionToTheHeldMessageLetsItsReceiptGo() {
        assertTrue(holdForReaction(receipt("t1", "m1"), SESSION));
        assertTrue(chats.sent.isEmpty());
        react(SESSION, "t1", "m1", "s1", true, ON);
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
        assertEquals("the chat's unread mark comes off", 1, chats.cleared.size());
        assertFalse("nothing left held", ThreadSeen.hasHeld("a1", "t1", 0));
        assertNothingReported();
    }

    @Test
    public void aReactionToAnOlderMessageMarksTheChatSeenUpToItAlone() {
        assertTrue(holdForReaction(receipt("t1", "m2"), SESSION));
        react(SESSION, "t1", "m1", "s1", true, ON);
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
        assertTrue("the chat stays unread", chats.cleared.isEmpty());
        assertTrue("the newer message's receipt stays held", ThreadSeen.hasHeld("a1", "t1", 0));
        assertFalse("the older message's own receipt goes through",
                holdForReaction(receipt("t1", "m1"), SESSION));
        assertTrue("the newer one is still held back", holdForReaction(receipt("t1", "m2"), SESSION));
        assertNothingReported();
    }

    @Test
    public void aReactionWithNothingHeldStillMarksSeenUpToIt() {
        react(SESSION, "t1", "m1", "s2", true, ON);
        assertEquals(List.of("a1:t1/m1/s2"), chats.sent);
        assertTrue(chats.cleared.isEmpty());
        assertFalse(holdForReaction(new Receipt("t1", "m1", "s2"), SESSION));
    }

    @Test
    public void aReactionInAnotherChatLeavesThisOneHeld() {
        assertTrue(holdForReaction(receipt("t1", "m1"), SESSION));
        react(SESSION, "t2", "m9", "s2", true, ON);
        assertEquals(List.of("a1:t2/m9/s2"), chats.sent);
        assertTrue(ThreadSeen.hasHeld("a1", "t1", 0));
    }

    @Test
    public void ownMessagesTakenBackReactionsAndASwitchedOffReactionSendNothing() {
        assertTrue(holdForReaction(receipt("t1", "m2"), SESSION));
        react(SESSION, "t1", "m1", "a1", true, ON);
        react(SESSION, "t1", "m1", "s1", false, ON);
        react(SESSION, "t1", "m2", "s1", false, ON);
        react(SESSION, "t1", "m1", "s1", true, OFF);
        react(SESSION, "t1", "m1", null, true, ON);
        react(SESSION, "t1", "", "s1", true, ON);
        ThreadSeen.reacted(SESSION, new Object(), new Message("m1", "s1"), "m1", true, ON, chats, clock);
        assertTrue(chats.sent.isEmpty());
        assertTrue(ThreadSeen.hasHeld("a1", "t1", 0));
        assertNothingReported();
    }

    @Test
    public void theReactionSwitchDecidesWhenTheHookAsks() {
        assertTrue(holdForReaction(receipt("t1", "m1"), SESSION));
        react(SESSION, "t1", "m1", "s1", true, ThreadSeen::marksOnReaction);
        assertTrue("off to start", chats.sent.isEmpty());
        Settings.MARK_SEEN_ON_REACTION.save(true);
        react(SESSION, "t1", "m1", "s1", true, ThreadSeen::marksOnReaction);
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
    }

    @Test
    public void aFailedReactionSendTakesItsMarkBack() {
        chats.sendThrows = true;
        react(SESSION, "t1", "m1", "s1", true, ON);
        assertTrue(chats.sent.isEmpty());
        assertTrue("the receipt is held back again", holdForReaction(receipt("t1", "m1"), SESSION));
        chats.sendThrows = false;
        HookStatus.clear();
        react(SESSION, "t1", "m1", "s1", true, ON);
        assertEquals("the held receipt goes on the next reaction", List.of("a1:t1/m1/s1"), chats.sent);
    }

    @Test
    public void aReceiptHeldWithEveryLetGoSwitchOffIsntKept() {
        assertTrue(ThreadSeen.hold(receipt("t1", "m1"), SESSION, ON, () -> false, OFF, OFF, OFF, chats, clock));
        assertFalse(ThreadSeen.hasHeld("a1", "t1", 0));
    }

    /** Holds a receipt with Mark a chat seen when you reply off and the header's check mark on (#458). */
    private boolean holdForButton(Receipt receipt, Session session) {
        return ThreadSeen.hold(receipt, session, ON, () -> false, OFF, ON, chats, clock);
    }

    @Test
    public void theCheckMarkSendsTheOpenChatsHeldReceipt() {
        assertTrue(holdForButton(receipt("t1", "m1"), SESSION));
        assertTrue(chats.sent.isEmpty());
        assertTrue(ThreadSeen.hasHeld("a1", "t1", 0));
        assertTrue(ThreadSeen.markOpenChatRead("a1", "t1", 0, chats, clock));
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
        assertEquals("the chat's unread mark comes off", 1, chats.cleared.size());
        assertEquals("Marked as read", toast());
        assertFalse("nothing left to send once it went", ThreadSeen.hasHeld("a1", "t1", 0));
        assertNothingReported();
    }

    @Test
    public void theCheckMarkOnlyTouchesTheOpenChatAndAccount() {
        assertTrue(holdForButton(receipt("t1", "m1"), SESSION));
        assertFalse(ThreadSeen.hasHeld("a1", "t2", 0));
        assertFalse(ThreadSeen.hasHeld("a2", "t1", 0));
        assertFalse(ThreadSeen.markOpenChatRead("a1", "t2", 0, chats, clock));
        assertEquals("Nothing to mark as read", toast());
        assertFalse(ThreadSeen.markOpenChatRead("a2", "t1", 0, chats, clock));
        assertTrue(chats.sent.isEmpty());
        assertTrue("an unknown account still finds the chat", ThreadSeen.hasHeld(null, "t1", 0));
        assertNothingReported();
    }

    @Test
    public void withTheChatUnknownTheNewestReceiptHeldSinceItOpenedCounts() {
        now[0] = 1_000L;
        assertTrue(holdForButton(receipt("t1", "m1"), SESSION));
        now[0] = 6_000L;
        assertFalse("held before the chat came up", ThreadSeen.hasHeld(null, null, 5_000L));
        assertTrue(holdForButton(receipt("t2", "m2"), SESSION));
        assertTrue(holdForButton(receipt("t3", "m3"), OTHER));
        now[0] = 7_000L;
        assertTrue("held again, so it's the newest", holdForButton(receipt("t2", "m4"), SESSION));
        assertTrue(ThreadSeen.hasHeld(null, null, 5_000L));
        assertTrue(ThreadSeen.markOpenChatRead(null, "", 5_000L, chats, clock));
        assertEquals(List.of("a1:t2/m4/s1"), chats.sent);
        assertTrue("the others stay held", ThreadSeen.hasHeld("a2", "t3", 0));
        assertTrue(ThreadSeen.hasHeld("a1", "t1", 0));
    }

    @Test
    public void withBothSwitchesOffNothingIsKeptForTheCheckMark() {
        assertTrue(ThreadSeen.hold(receipt("t1", "m1"), SESSION, ON, () -> false, OFF, OFF, chats, clock));
        assertFalse(ThreadSeen.hasHeld("a1", "t1", 0));
        assertFalse(ThreadSeen.markOpenChatRead("a1", "t1", 0, chats, clock));
        assertTrue("the receipt is still held back", chats.sent.isEmpty());
    }

    @Test
    public void aReceiptKeptOnlyForTheCheckMarkIsntSentByAReply() {
        assertTrue(holdForButton(receipt("t1", "m1"), SESSION));
        ThreadSeen.replied(SESSION, new Composer("t1"), true, ON, chats, clock);
        assertTrue(chats.sent.isEmpty());
        assertTrue(ThreadSeen.hasHeld("a1", "t1", 0));
    }

    @Test
    public void aReplyOrALongPressMarkAsReadTakesTheCheckMarkAway() {
        assertTrue(holdForReply(receipt("t1", "m1"), SESSION));
        ThreadSeen.replied(SESSION, new Composer("t1"), true, ON, chats, clock);
        assertFalse(ThreadSeen.hasHeld("a1", "t1", 0));

        assertTrue(holdForButton(receipt("t2", "m2"), SESSION));
        assertTrue(ThreadSeen.markRead(MARK, MARK, SESSION, chat("m2", "s1"), new Key("t2"), ON, chats, clock));
        assertFalse(ThreadSeen.hasHeld("a1", "t2", 0));
        assertNothingReported();
    }

    @Test
    public void aFailedSendKeepsTheCheckMarkForAnotherTap() {
        assertTrue(holdForButton(receipt("t1", "m1"), SESSION));
        chats.sendThrows = true;
        assertFalse(ThreadSeen.markOpenChatRead("a1", "t1", 0, chats, clock));
        assertEquals("Couldn't mark as read", toast());
        assertTrue(chats.sent.isEmpty());
        assertTrue(ThreadSeen.hasHeld("a1", "t1", 0));
        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains("'" + ThreadSeen.OPEN_CHAT + "'"));

        chats.sendThrows = false;
        HookStatus.clear();
        assertTrue(ThreadSeen.markOpenChatRead("a1", "t1", 0, chats, clock));
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
    }

    /** A chat the check mark can't read still has its receipt held, and the check mark's step says why. */
    @Test
    public void aChatTheCheckMarkCantReadIsReportedAsTheCheckMarks() {
        chats.keyThrows = true;
        assertTrue(holdForButton(receipt("t1", "m1"), SESSION));
        assertFalse(ThreadSeen.hasHeld("a1", "t1", 0));
        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains("'" + ThreadSeen.OPEN_CHAT + "'"));
        assertFalse(missing, missing.contains("'" + ThreadSeen.REPLY + "'"));
    }

    /** #13: a chat's own choice from the eye in its header, whichever way the switch is. */
    @Test
    public void aChatHoldsOrSendsByItsOwnChoiceWhateverTheSwitch() {
        choose("t1", Choice.HOLD);
        choose("t2", Choice.SEND);

        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        assertTrue("t1 holds by its own choice", held(receipt("t1", "m1"), SESSION));
        assertFalse("t3 follows the switch", held(receipt("t3", "m1"), SESSION));
        assertFalse("the choice is the first account's alone", held(receipt("t1", "m1"), OTHER));

        Settings.READ_WITHOUT_SEEN_RECEIPT.save(true);
        assertFalse("t2 sends by its own choice", held(receipt("t2", "m2"), SESSION));
        assertTrue(held(receipt("t1", "m3"), SESSION));
        assertTrue(held(receipt("t3", "m3"), SESSION));
        assertTrue(held(receipt("t2", "m2"), OTHER));

        assertEquals(Choice.HOLD, ThreadSeen.choiceOf("a1", "t1"));
        assertEquals(Choice.SEND, ThreadSeen.choiceOf("a1", "t2"));
        assertEquals(Choice.SWITCH, ThreadSeen.choiceOf("a1", "t3"));
        assertEquals(Choice.SWITCH, ThreadSeen.choiceOf("a2", "t1"));
        assertTrue("choosing sends nothing by itself", chats.sent.isEmpty());
        assertNothingReported();
    }

    @Test
    public void withChoosingOffPausedOrUnreadyEveryChatFollowsTheSwitch() {
        choose("t1", Choice.HOLD);
        choose("t2", Choice.SEND);

        Settings.SEEN_PER_CHAT.save(false);
        assertTrue("t2 follows the switch", held(receipt("t2", "m1"), SESSION));
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        assertFalse("t1 follows the switch", held(receipt("t1", "m1"), SESSION));
        assertEquals("the choices wait for the switch to come back", Choice.HOLD, ThreadSeen.choiceOf("a1", "t1"));
        Settings.SEEN_PER_CHAT.save(true);
        assertTrue(held(receipt("t1", "m2"), SESSION));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused, nothing is held", held(receipt("t1", "m3"), SESSION));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertFalse(held(receipt("t1", "m3"), SESSION)));
        SettingsContextRule.beforeThePauseIsDecided(() -> assertFalse(held(receipt("t1", "m3"), SESSION)));

        assertTrue(held(receipt("t1", "m3"), SESSION));
        assertNothingReported();
    }

    @Test
    public void aChatThatCantBeToldApartFollowsTheSwitch() {
        choose("t1", Choice.HOLD);
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        assertFalse("no session", held(receipt("t1", "m1"), null));
        assertFalse("no account", held(receipt("t1", "m1"), new Session(null)));
        assertFalse("no chat", held(receipt(null, "m1"), SESSION));

        assertFalse(ThreadSeen.choose(null, "t2", Choice.HOLD, clock));
        assertFalse(ThreadSeen.choose("a1", "", Choice.HOLD, clock));
        assertFalse(ThreadSeen.choose("a1", "t2", null, clock));
        assertEquals(Choice.SWITCH, ThreadSeen.choiceOf(null, "t1"));
        assertEquals(Choice.SWITCH, ThreadSeen.choiceOf("a1", null));
        assertEquals(Choice.SWITCH, ThreadSeen.choiceOf("a1", "t2"));
        assertNothingReported();

        chats.accountThrows = true;
        assertFalse("an account that can't be read follows the switch", held(receipt("t1", "m2"), SESSION));
        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains("'" + ThreadSeen.CHOICE + "'"));
        assertFalse(missing, missing.contains("'" + ThreadSeen.SWITCH + "'"));
    }

    /** The other way round: with the switch on, a chat set to Send that can't be told apart stays held. */
    @Test
    public void aSendChatThatCantBeToldApartStaysHeldWhileTheSwitchIsOn() {
        choose("t1", Choice.SEND);
        assertFalse(held(receipt("t1", "m1"), SESSION));
        assertTrue("no session", held(receipt("t1", "m2"), null));
        assertTrue("no account", held(receipt("t1", "m2"), new Session(null)));
        assertTrue("no chat", held(receipt(null, "m2"), SESSION));
        assertNothingReported();

        chats.accountThrows = true;
        assertTrue("an account that can't be read stays held", held(receipt("t1", "m3"), SESSION));
        String missing = HookStatus.missing(FamilyNames.THREAD_SEEN).toString();
        assertTrue(missing, missing.contains("'" + ThreadSeen.CHOICE + "'"));
    }

    @Test
    public void choosingSendLetsNoHeldReceiptGoAndHidesTheCheckMark() {
        Settings.MARK_READ_IN_CHAT.save(true);
        Settings.SEEN_PER_CHAT.save(true);
        assertTrue(held(receipt("t1", "m1"), SESSION));
        assertTrue("kept for the check mark", ThreadSeen.hasHeld("a1", "t1", 0));
        assertTrue(ThreadSeen.showsButton("a1", "t1"));
        assertTrue(ThreadSeen.holdsHere("a1", "t1"));

        choose("t1", Choice.SEND);
        assertTrue("choosing sends nothing by itself", chats.sent.isEmpty());
        assertTrue("the receipt already held stays held", ThreadSeen.hasHeld("a1", "t1", 0));
        assertFalse(ThreadSeen.showsButton("a1", "t1"));
        assertFalse(ThreadSeen.holdsHere("a1", "t1"));
        assertFalse("the next receipt goes out", held(receipt("t1", "m2"), SESSION));
        assertTrue("another chat still follows the switch", ThreadSeen.holdsHere("a1", "t2"));

        choose("t1", Choice.SWITCH);
        assertTrue(ThreadSeen.showsButton("a1", "t1"));
        assertTrue(ThreadSeen.holdsHere("a1", "t1"));
        assertTrue("a chat back on the switch isn't kept", choicesOnFile().isEmpty());
        assertNothingReported();
    }

    @Test
    public void aChatHeldByItsOwnChoiceGetsTheCheckMarkAndAReply() {
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        Settings.MARK_SEEN_ON_REPLY.save(true);
        Settings.MARK_READ_IN_CHAT.save(true);
        choose("t1", Choice.HOLD);
        choose("t2", Choice.HOLD);
        assertTrue(held(receipt("t1", "m1"), SESSION));
        assertTrue(held(receipt("t2", "m2"), SESSION));
        assertTrue("the check mark shows in a chat held by its own choice", ThreadSeen.showsButton("a1", "t1"));
        assertFalse("and not in one that follows the switch", ThreadSeen.showsButton("a1", "t3"));

        ThreadSeen.replied(SESSION, new Composer("t1"), true, ThreadSeen::marksOnReply, chats, clock);
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
        assertTrue(ThreadSeen.markOpenChatRead("a1", "t2", 0, chats, clock));
        assertEquals(List.of("a1:t1/m1/s1", "a1:t2/m2/s1"), chats.sent);
        assertEquals("Marked as read", toast());
        assertEquals(2, chats.cleared.size());
        assertNothingReported();
    }

    @Test
    public void aChatHeldByItsOwnChoiceStaysUnreadOrReadHereAsItsSwitchSays() {
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        Settings.KEEP_CHATS_UNREAD.save(true);
        choose("t1", Choice.HOLD);
        choose("t2", Choice.SEND);
        assertTrue("t1 stays unread on this phone", unread(receipt("t1", "m1"), STORE));
        assertFalse("t3 follows the switch", unread(receipt("t3", "m1"), STORE));
        assertFalse("on another account t1 follows the switch", unread(receipt("t1", "m1"), new Store(OTHER)));
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(true);
        assertFalse("t2 sends Seen, so it clears", unread(receipt("t2", "m1"), STORE));
        assertTrue(unread(receipt("t3", "m1"), STORE));

        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        Settings.KEEP_CHATS_UNREAD.save(false);
        assertTrue(held(receipt("t1", "m1"), SESSION));
        assertFalse(held(receipt("t3", "m1"), SESSION));
        assertTrue("t1 reads as read here", read(summary("t1", "m1")));
        assertTrue(seen(summary("t1", "m1"), "a1", "m1"));
        assertFalse(read(summary("t3", "m1")));
        Reader reader = new Reader(SESSION, "m0", "m0", "m1");
        move(reader, "t1");
        assertEquals("the divider follows what was viewed here", "m1", reader.cursor.at());

        choose("t1", Choice.SWITCH);
        assertFalse("back on the switch, the chat is Instagram's again", read(summary("t1", "m1")));
        assertNothingReported();
    }

    @Test
    public void markAsReadIsOfferedAndWorksInAChatHeldByItsOwnChoice() {
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        List<Object> rows = new ArrayList<>();
        ThreadSeen.offerMarkRead(rows, MARK);
        assertTrue("no chat holds yet", rows.isEmpty());
        choose("t2", Choice.SEND);
        ThreadSeen.offerMarkRead(rows, MARK);
        assertTrue("a chat that sends Seen doesn't need it", rows.isEmpty());
        choose("t1", Choice.HOLD);
        ThreadSeen.offerMarkRead(rows, MARK);
        assertEquals(List.of(MARK), rows);

        assertFalse("t3 follows the switch, so Instagram's own row runs",
                ThreadSeen.markRead(MARK, MARK, SESSION, chat("m3", "s1"), new Key("t3"), ThreadSeen::switchedOn, chats, clock));
        assertTrue(ThreadSeen.markRead(MARK, MARK, SESSION, chat("m1", "s1"), new Key("t1"), ThreadSeen::switchedOn, chats, clock));
        assertEquals(List.of("a1:t1/m1/s1"), chats.sent);
        assertFalse("t2 sends Seen anyway",
                ThreadSeen.markRead(MARK, MARK, SESSION, chat("m2", "s1"), new Key("t2"), ThreadSeen::switchedOn, chats, clock));
        assertEquals(1, chats.sent.size());
        assertNothingReported();
    }

    @Test
    public void chatsMarkedReadTogetherLetAHeldChatsReceiptThrough() {
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        choose("t1", Choice.HOLD);
        ThreadSeen.markReadTogether(SESSION, "t1", "m1", ThreadSeen::switchedOn, chats, clock);
        ThreadSeen.markReadTogether(SESSION, "t2", "m2", ThreadSeen::switchedOn, chats, clock);
        assertEquals(Set.of(ReadMarks.key("a1", "t1", "m1")), marksOnFile().keySet());
        assertFalse("the receipt it queued goes through", held(receipt("t1", "m1"), SESSION));
        assertTrue("a newer one is held", held(receipt("t1", "m2"), SESSION));
        assertNothingReported();
    }

    @Test
    public void aChatsChoiceOutlivesARestart() {
        choose("t1", Choice.HOLD);
        now[0]++;
        choose("t2", Choice.SEND);
        assertEquals("5000/HOLD", choicesOnFile().get(ReadHere.key("a1", "t1")));
        assertEquals("5001/SEND", choicesOnFile().get(ReadHere.key("a1", "t2")));

        ThreadSeen.restartForTests();
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        assertTrue(held(receipt("t1", "m1"), SESSION));
        assertEquals(Choice.SEND, ThreadSeen.choiceOf("a1", "t2"));
        assertEquals(2, choicesOnFile().size());
    }

    /** A chat held from the main process stays held where another of Instagram's processes sends a receipt. */
    @Test
    public void anotherProcessHoldsAChatHeldInTheMainOneAndWritesNothing() {
        choose("t1", Choice.HOLD);
        // Settings take writes only in the main process, so the switch is set before leaving it.
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(false);
        ApplicationInfo info = RuntimeEnvironment.getApplication().getApplicationInfo();
        String main = info.processName;
        try {
            info.processName = RuntimeEnvironment.getApplication().getPackageName() + ":mqtt";
            ThreadSeen.restartForTests();
            assertTrue(held(receipt("t1", "m1"), SESSION));
            assertFalse("another chat follows the switch", held(receipt("t3", "m1"), SESSION));

            assertTrue(ThreadSeen.choose("a1", "t2", Choice.HOLD, clock));
            assertTrue("a choice made there lasts in that process", held(receipt("t2", "m1"), SESSION));
            assertEquals("but only the main process writes the file",
                    Set.of(ReadHere.key("a1", "t1")), choicesOnFile().keySet());
        } finally {
            info.processName = main;
            ThreadSeen.restartForTests();
        }
        assertNothingReported();
    }

    /** Gives [thread] on the first account [choice] from the eye in its header, with Choose Seen in each chat on. */
    private void choose(String thread, Choice choice) {
        Settings.SEEN_PER_CHAT.save(true);
        assertTrue(ThreadSeen.choose("a1", thread, choice, clock));
    }

    /** A receipt asked about with the switches read as the hook reads them. */
    private boolean held(Receipt receipt, Session session) {
        return ThreadSeen.hold(receipt, session, ThreadSeen::switchedOn, chats, clock);
    }

    /** A receipt's state reported to [store], with both switches read as the hook reads them. */
    private boolean unread(Receipt receipt, Store store) {
        return ThreadSeen.keepUnread(receipt, store, ThreadSeen::keepsUnread, chats, clock);
    }

    private static Map<String, ?> choicesOnFile() {
        return RuntimeEnvironment.getApplication().getSharedPreferences(SeenChoices.FILE, Context.MODE_PRIVATE).getAll();
    }

    private static Receipt receipt(String thread, String message, String sender) {
        return new Receipt(thread, message, sender);
    }

    private static Receipt receipt(String thread, String message) {
        return new Receipt(thread, message);
    }

    private static String toast() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return String.valueOf(ShadowToast.getTextOfLatestToast());
    }

    static final class Session {
        final String account;

        Session(String account) {
            this.account = account;
        }
    }

    private static final class Store {
        final Session session;

        Store(Session session) {
            this.session = session;
        }
    }

    /** The account's cursor in a chat, where its New Messages divider is worked out from. */
    private static final class Cursor {
        String id;
        boolean moved;

        Cursor(String id) {
            this.id = id;
        }

        String at() {
            return id;
        }
    }

    private static final class Item {
        final String id;

        Item(String id) {
            this.id = id;
        }
    }

    /** Instagram's reader of the cursor: a session, the cursor and the chat's items, oldest first. */
    private static final class Reader {
        final Session session;
        final Cursor cursor;
        List<Item> items = new ArrayList<>();

        Reader(Session session, String at, String... ids) {
            this.session = session;
            this.cursor = new Cursor(at);
            for (String id : ids) items.add(new Item(id));
        }
    }

    private static final class Key {
        final String thread;

        Key(String thread) {
            this.thread = thread;
        }
    }

    static final class Receipt {
        final String thread;
        final String message;
        final String sender;

        Receipt(String thread, String message) {
            this(thread, message, "s1");
        }

        Receipt(String thread, String message, String sender) {
            this.thread = thread;
            this.message = message;
            this.sender = sender;
        }
    }

    /** The object a chat's composer keeps its chat in. */
    private static final class Composer {
        final String thread;

        Composer(String thread) {
            this.thread = thread;
        }
    }

    /** A message Instagram's mutation queue takes to send, with the keys of the chats it goes to. */
    private static final class Sent {
        final List<?> chats;

        Sent(List<?> chats) {
            this.chats = chats;
        }
    }

    private static final class Message {
        final String id;
        final String sender;

        Message(String id, String sender) {
            this.id = id;
            this.sender = sender;
        }
    }

    private static final class Chat {
        final Message last;

        Chat(Message last) {
            this.last = last;
        }
    }

    /** An inbox row's summary: its chat and the id of its newest message. */
    private static final class Summary {
        final String thread;
        final String newest;

        Summary(String thread, String newest) {
            this.thread = thread;
            this.newest = newest;
        }
    }

    /**
     * Instagram's chats as these tests keep them: a session names its account, a receipt its chat
     * and message, a key its chat, a chat its last message, and a summary its chat and newest message.
     */
    static final class FakeChats implements ThreadSeen.Chats {
        final List<String> sent = new ArrayList<>();
        final List<Object> cleared = new ArrayList<>();
        boolean sendThrows;
        boolean clearThrows;
        boolean keyThrows;
        boolean messageThrows;
        boolean accountThrows;
        boolean storeThrows;
        boolean summaryThrows;
        boolean cursorThrows;
        boolean sentThrows;

        @Override
        public Object cursorOf(Object reader) {
            if (cursorThrows) throw new IllegalStateException("the reader went away");
            return ((Reader) reader).cursor;
        }

        @Override
        public Object cursorSession(Object reader) {
            return ((Reader) reader).session;
        }

        @Override
        public List<?> cursorItems(Object reader, Object key) {
            return ((Reader) reader).items;
        }

        @Override
        public String cursorItem(Object cursor) {
            return ((Cursor) cursor).id;
        }

        @Override
        public void moveCursor(Object cursor, String item) {
            Cursor moved = (Cursor) cursor;
            moved.id = item;
            moved.moved = true;
        }

        @Override
        public Object chatKey(Object thread) {
            return thread instanceof Summary ? new Key(((Summary) thread).thread) : null;
        }

        @Override
        public String newestMessage(Object thread) {
            if (summaryThrows) throw new IllegalStateException("the summary went away");
            return thread instanceof Summary ? ((Summary) thread).newest : null;
        }

        @Override
        public Object storeSession(Object store) {
            if (storeThrows) throw new IllegalStateException("the store went away");
            return store instanceof Store ? ((Store) store).session : null;
        }

        @Override
        public String accountId(Object session) {
            if (accountThrows) throw new IllegalStateException("signed out");
            return session instanceof Session ? ((Session) session).account : null;
        }

        @Override
        public String threadId(Object key) {
            return key instanceof Key ? ((Key) key).thread : null;
        }

        @Override
        public Object receiptKey(Object receipt) {
            if (keyThrows) throw new IllegalStateException("Required value was null.");
            return receipt instanceof Receipt ? new Key(((Receipt) receipt).thread) : null;
        }

        @Override
        public String receiptSender(Object receipt) {
            return receipt instanceof Receipt ? ((Receipt) receipt).sender : null;
        }

        @Override
        public String composerThread(Object source) {
            return source instanceof Composer ? ((Composer) source).thread : null;
        }

        @Override
        public List<?> sentChats(Object task) {
            if (sentThrows) throw new ClassCastException("not a message");
            return task instanceof Sent ? ((Sent) task).chats : null;
        }

        @Override
        public String receiptMessage(Object receipt) {
            if (messageThrows) throw new ClassCastException("not a receipt");
            return receipt instanceof Receipt ? ((Receipt) receipt).message : null;
        }

        @Override
        public Object lastMessage(Object thread) {
            return thread instanceof Chat ? ((Chat) thread).last : null;
        }

        @Override
        public String messageId(Object message) {
            return message instanceof Item ? ((Item) message).id : ((Message) message).id;
        }

        @Override
        public String senderId(Object message) {
            return ((Message) message).sender;
        }

        @Override
        public void sendSeen(Object session, String thread, String message, String sender) {
            if (sendThrows) throw new IllegalStateException("the queue went away");
            sent.add(accountId(session) + ":" + thread + "/" + message + "/" + sender);
        }

        @Override
        public void clearUnread(Object session, Object key) {
            if (clearThrows) throw new IllegalStateException("the store went away");
            assertTrue(session instanceof Session);
            cleared.add(key);
        }
    }
}
