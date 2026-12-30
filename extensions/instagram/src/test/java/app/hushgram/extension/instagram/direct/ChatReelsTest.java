/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static app.hushgram.extension.instagram.direct.ViewerConfigs.BLEND;
import static app.hushgram.extension.instagram.direct.ViewerConfigs.CHAT;
import static app.hushgram.extension.instagram.direct.ViewerConfigs.CHATS_BLEND;
import static app.hushgram.extension.instagram.direct.ViewerConfigs.CLIPS_TAB;
import static app.hushgram.extension.instagram.direct.ViewerConfigs.NO_CHAT;
import static app.hushgram.extension.instagram.direct.ViewerConfigs.SEARCH;
import static app.hushgram.extension.instagram.direct.ViewerConfigs.THREAD;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.shadows.ShadowToast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.ToIntFunction;

import app.hushgram.extension.instagram.direct.ViewerConfigs.Source;
import app.hushgram.extension.instagram.reels.ReelScrolling;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** What the chat reels hook answers (#350). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ChatReelsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.SWIPE_CHAT_REELS.save(true);
        HookStatus.clear();
        ChatReels.forgetComment();
        ViewerConfigs.install();
    }

    @After
    public void restore() {
        Settings.SWIPE_CHAT_REELS.resetToDefault();
        Settings.STOP_AFTER_CHAT_REELS.resetToDefault();
        Settings.ONLY_RECEIVED_CHAT_REELS.resetToDefault();
        Settings.BLOCK_CHAT_REELS.resetToDefault();
        Settings.PLAY_ONE_REEL.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        ChatReels.covered();
        ChatReels.forgetSent();
        ChatReels.forgetComment();
        ChatReels.forgetReplies();
        ChatReels.forgetViewers();
        ViewerConfigs.reset();
    }

    /** Whether a test reel carries its chat message: yes for one named "c...", no for any other. */
    private static final ToIntFunction<Object> CARRIES = item -> String.valueOf(item).startsWith("c") ? 1 : 0;

    /** The patch is in Manager's default selection, so its switch starts off. */
    @Test
    public void theSwitchStartsOff() {
        Settings.SWIPE_CHAT_REELS.resetToDefault();
        assertFalse(Settings.SWIPE_CHAT_REELS.get());
        assertFalse("off to start, Instagram's no stands", ChatReels.chain(0));
    }

    /** With the switch on, the chat reels test says yes whatever Instagram's server said. */
    @Test
    public void onEveryChatChainsItsReels() {
        assertTrue("the server said no", ChatReels.chain(0));
        assertTrue("the server said yes", ChatReels.chain(1));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
    }

    /** Off, paused or before the settings are read, the test keeps Instagram's answer. */
    @Test
    public void offPausedAndUnreadyKeepInstagramsAnswer() {
        Settings.SWIPE_CHAT_REELS.save(false);
        assertFalse("off", ChatReels.chain(0));
        assertTrue("off, Instagram's own yes", ChatReels.chain(1));
        Settings.SWIPE_CHAT_REELS.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", ChatReels.chain(0));
        assertTrue("paused, Instagram's own yes", ChatReels.chain(1));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> {
            assertFalse("no context", ChatReels.chain(0));
            assertTrue("no context, Instagram's own yes", ChatReels.chain(1));
        });
        SettingsContextRule.beforeThePauseIsDecided(() -> {
            assertFalse("pause undecided", ChatReels.chain(0));
            assertTrue("pause undecided, Instagram's own yes", ChatReels.chain(1));
        });

        assertTrue("back on", ChatReels.chain(0));
    }

    /**
     * D#1253: Instagram 460 can split a chat's chain by who sent the tapped reel, and its viewer pages the chat's
     * reels from the server by that split. Swipe through a chat's reels alone keeps the chain the whole chat's
     * and counts the split it undid. With Only received reels on too, the chain holds only the reels you received
     * whatever Instagram answers, so a reel you sent opens by itself: kept whole, the server's pages held your own
     * reels and nothing took them out (S22 pass 7).
     */
    @Test
    public void theChainIsTheWholeChatsOrOnlyTheReceivedOnesWithOnlyReceivedReels() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(false);
        assertEquals("received only", ChatReels.CHAIN_WHOLE, ChatReels.chainDirection(ChatReels.CHAIN_RECEIVED_ONLY));
        assertEquals("by the tapped reel", ChatReels.CHAIN_WHOLE, ChatReels.chainDirection(ChatReels.CHAIN_BY_TAP));
        assertEquals("already whole", ChatReels.CHAIN_WHOLE, ChatReels.chainDirection(ChatReels.CHAIN_WHOLE));
        assertEquals(2, HookStatus.count(FamilyNames.CHAT_REELS, ChatReels.SPLIT_KEPT_WHOLE));

        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        assertEquals("whole", ChatReels.CHAIN_RECEIVED_ONLY, ChatReels.chainDirection(ChatReels.CHAIN_WHOLE));
        assertEquals("by the tapped reel", ChatReels.CHAIN_RECEIVED_ONLY, ChatReels.chainDirection(ChatReels.CHAIN_BY_TAP));
        assertEquals("already received only", ChatReels.CHAIN_RECEIVED_ONLY, ChatReels.chainDirection(ChatReels.CHAIN_RECEIVED_ONLY));
        assertEquals(3, HookStatus.count(FamilyNames.CHAT_REELS, ChatReels.SPLIT_RECEIVED));
        assertEquals("nothing more kept whole", 2, HookStatus.count(FamilyNames.CHAT_REELS, ChatReels.SPLIT_KEPT_WHOLE));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
    }

    /** Off, paused or before the settings are read, the split stays Instagram's. */
    @Test
    public void offPausedAndUnreadyKeepInstagramsSplit() {
        Settings.SWIPE_CHAT_REELS.save(false);
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        assertEquals("off", ChatReels.CHAIN_BY_TAP, ChatReels.chainDirection(ChatReels.CHAIN_BY_TAP));
        Settings.SWIPE_CHAT_REELS.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", ChatReels.CHAIN_BY_TAP, ChatReels.chainDirection(ChatReels.CHAIN_BY_TAP));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() ->
                assertEquals("no context", ChatReels.CHAIN_BY_TAP, ChatReels.chainDirection(ChatReels.CHAIN_BY_TAP)));
        assertEquals("nothing counted", 0, HookStatus.count(FamilyNames.CHAT_REELS, ChatReels.SPLIT_KEPT_WHOLE));
        assertEquals("nothing held", 0, HookStatus.count(FamilyNames.CHAT_REELS, ChatReels.SPLIT_RECEIVED));
        assertEquals("back on", ChatReels.CHAIN_RECEIVED_ONLY, ChatReels.chainDirection(ChatReels.CHAIN_BY_TAP));
        Settings.ONLY_RECEIVED_CHAT_REELS.save(false);
        assertEquals("back on, every sender", ChatReels.CHAIN_WHOLE, ChatReels.chainDirection(ChatReels.CHAIN_BY_TAP));
    }

    /** The stop starts off, so the viewer goes on to Instagram's suggested reels (#390). */
    @Test
    public void theStopStartsOff() {
        assertFalse(Settings.STOP_AFTER_CHAT_REELS.get());
        assertFalse("off to start, the suggestions come", ChatReels.stop());
    }

    /** On, the viewer stops after the chat's reels, whether or not the swipe switch is on. */
    @Test
    public void onTheViewerStopsAfterTheChatsReels() {
        Settings.STOP_AFTER_CHAT_REELS.save(true);
        assertTrue(ChatReels.stop());
        Settings.SWIPE_CHAT_REELS.save(false);
        assertTrue("Instagram's own chain stops too", ChatReels.stop());
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
    }

    /** Off, paused or before the settings are read, the viewer goes on to the suggestions. */
    @Test
    public void offPausedAndUnreadyGoOnToTheSuggestions() {
        Settings.STOP_AFTER_CHAT_REELS.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", ChatReels.stop());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertFalse("no context", ChatReels.stop()));
        SettingsContextRule.beforeThePauseIsDecided(() -> assertFalse("pause undecided", ChatReels.stop()));

        assertTrue("back on", ChatReels.stop());
        Settings.STOP_AFTER_CHAT_REELS.save(false);
        assertFalse("off", ChatReels.stop());
    }

    /** Only received reels starts off, and a sent reel leaves the chain only with it on (#460). */
    @Test
    public void aSentReelLeavesTheChainOnlyWithOnlyReceivedOn() {
        assertFalse(Settings.ONLY_RECEIVED_CHAT_REELS.get());
        assertTrue("off, an unsent message", ChatReels.received(new Object(), new Object(), new Object()));
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        assertTrue("on, a message the stub says wasn't sent", ChatReels.received(new Object(), new Object(), new Object()));
        assertTrue("null", ChatReels.received(null, null, null));
        assertTrue("a received reel", ChatReels.received(false, "a1"));
        assertFalse("a sent reel", ChatReels.received(true, "a1"));
        assertFalse("a sent reel with no id", ChatReels.received(true, null));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
    }

    /**
     * The reel just tapped stays in the chain even when you sent it. 457's MessageIdentifier has no
     * text of its own, only its id fields, so the tapped one is known by those (#979).
     */
    @Test
    public void theTappedReelStaysEvenWhenSent() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        assertTrue(ChatReels.open(new Identifier("a1", "6912"), null));
        assertTrue("the tapped one", ChatReels.received(true, "a1"));
        assertFalse("another sent one", ChatReels.received(true, "b2"));
        assertFalse("not by a class field", ChatReels.received(true, Identifier.SHARED));
        assertFalse("no id", ChatReels.received(true, ""));
        ChatReels.covered();
        assertFalse("after the viewer opened", ChatReels.received(true, "a1"));
    }

    /**
     * A tap on a reel you sent, left out of the chain, has Instagram rebuild the chain as at a chat's
     * first tap, which lets the tapped reel in, so the viewer opens on it and not the chain's first
     * reel. A tap on any other reel, or one already back in, keeps Instagram's answer (#979).
     */
    @Test
    public void aTapOnASentReelOutOfTheChainRebuildsIt() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        assertFalse("left out", ChatReels.received(true, "a1"));
        assertFalse("left out", ChatReels.received(true, "b2"));
        assertEquals("nothing tapped", 1, ChatReels.rebuilt(1));
        assertTrue(ChatReels.open(new Identifier("a1", "6912"), null));
        assertEquals("the tapped reel is out of the chain", 0, ChatReels.rebuilt(1));
        assertEquals("not rebuilt yet stays so", 0, ChatReels.rebuilt(0));
        assertTrue("the rebuild lets it in", ChatReels.received(true, "a1"));
        assertFalse("the others stay out", ChatReels.received(true, "b2"));
        assertEquals("back in, no second rebuild", 1, ChatReels.rebuilt(1));
        ChatReels.covered();
        assertTrue(ChatReels.open(new Identifier("c3", "6913"), null));
        assertEquals("a reel never left out", 1, ChatReels.rebuilt(1));
        ChatReels.covered();
        assertTrue(ChatReels.open(new Identifier("b2", "6914"), null));
        assertEquals("another left out", 0, ChatReels.rebuilt(1));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
    }

    /** Off, paused or before the settings are read, a tap never has the chain rebuilt. */
    @Test
    public void offPausedAndUnreadyNeverRebuildTheChain() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        assertFalse(ChatReels.received(true, "a1"));
        assertTrue(ChatReels.open(new Identifier("a1", "6912"), null));
        Settings.ONLY_RECEIVED_CHAT_REELS.save(false);
        assertEquals("off", 1, ChatReels.rebuilt(1));
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", 1, ChatReels.rebuilt(1));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertEquals("no context", 1, ChatReels.rebuilt(1)));

        assertEquals("back on", 0, ChatReels.rebuilt(1));
    }

    /**
     * Only received reels is a child of Swipe through a chat's reels. With the parent off, a chain
     * Instagram builds on its own keeps the reels you sent and a tap never has it rebuilt, and a
     * server page keeps them too, whatever the child was left at (#979).
     */
    @Test
    public void onlyReceivedReadsItsParentToo() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        assertFalse("both on, a sent reel is left out", ChatReels.received(true, "a1"));
        assertTrue(ChatReels.open(new Identifier("a1", "6912"), null));
        ChatReels.rememberSent("m1", "b2");
        Settings.SWIPE_CHAT_REELS.save(false);
        assertEquals("the parent off, no rebuild", 1, ChatReels.rebuilt(1));
        List<String> items = Arrays.asList("m0", "m1");
        assertSame("the parent off, the page stands", items, ChatReels.leaveOutSent(items, CHAT, String::valueOf));
        Settings.SWIPE_CHAT_REELS.save(true);
        assertEquals("the parent back on", 0, ChatReels.rebuilt(1));
        assertEquals(Collections.singletonList("m0"), page(CHAT, "m0", "m1"));
    }

    /**
     * Shaped like 457's MessageIdentifier: a Parcelable with two public text fields, the message's
     * item id and its client context, and no text of its own past Object's.
     */
    public static final class Identifier {
        /** A class field, which never names the tapped message. */
        public static final String SHARED = "s9";
        public String context;
        public String item;

        Identifier(String item, String context) {
            this.item = item;
            this.context = context;
        }
    }

    /** Off, paused or before the settings are read, every message joins the chain. */
    @Test
    public void pausedAndUnreadyKeepEveryMessage() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue("paused", ChatReels.received(new Object(), new Object(), new Object()));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertTrue("no context", ChatReels.received(new Object(), new Object(), new Object())));
    }

    /**
     * The copy of a reel you'd just sent, and of one that came in live while the chat was open, has no
     * sent-by-you flag, so the flag alone took it for one you received and it joined the chain. Its
     * sender is the signed-in account, which is how Instagram tells it too, so its reel is kept out of
     * the server's pages and the chain's filter leaves it out (#738, #979). Every message still joins
     * the chat's list, so the one you tap is there to find.
     */
    @Test
    @Config(shadows = Messages.class)
    public void aReelYouSentWithoutTheFlagIsToldByItsSender() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        Chain chain = new Chain("7");
        Message mine = new Message("a1", "7", false);
        assertTrue("yours, no flag, joins the list", ChatReels.received(mine, new Wrapper("7", "m1"), new Object()));
        assertEquals("and the chain leaves it out", 0, ChatReels.inChain(mine, chain));
        assertTrue("its reel is left out of the server's pages", ChatReels.isSent("m1"));
        assertEquals("the next page leaves it out", Collections.singletonList("m0"), page(CHAT, "m0", "m1"));

        Message theirs = new Message("b2", "8", false);
        assertTrue("theirs", ChatReels.received(theirs, new Wrapper("7", "m2"), new Object()));
        assertEquals("theirs stays in the chain", 1, ChatReels.inChain(theirs, chain));
        assertFalse("their reel isn't remembered", ChatReels.isSent("m2"));
        Message flagged = new Message("c3", "7", true);
        assertTrue("flagged, account unknown", ChatReels.received(flagged, new Wrapper(null, "m3"), new Object()));
        assertTrue("remembered by its flag", ChatReels.isSent("m3"));
        assertEquals("and out by its flag", 0, ChatReels.inChain(flagged, new Chain(null)));
        assertTrue("no account to compare", ChatReels.received(new Message("d4", "7", false), new Wrapper(null, "m4"), new Object()));
        assertFalse(ChatReels.isSent("m4"));
        assertEquals(1, ChatReels.inChain(new Message("d4", "7", false), new Chain(null)));
        assertTrue("no sender", ChatReels.received(new Message("e5", null, false), new Wrapper("7", "m5"), new Object()));
        assertEquals(1, ChatReels.inChain(new Message("e5", null, false), chain));
        assertTrue("an empty sender", ChatReels.received(new Message("f6", "", false), new Wrapper("", "m6"), new Object()));
        assertEquals(1, ChatReels.inChain(new Message("f6", "", false), new Chain("")));
        assertTrue("no wrapper", ChatReels.received(new Message("g7", "7", false), null, new Object()));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
    }

    /**
     * On 457 the wrapper answers no reel item for any message, so a reel you sent was never remembered
     * and came back in the server's next page, whose ids are "pk_owner". The message keeps the id of the
     * media it shares, its pk, so that's remembered, wrapper or not, and a page's reel with that pk is
     * left out. A reel posted by you that you didn't send stays (#738).
     */
    @Test
    @Config(shadows = Messages.class)
    public void aReelYouSentIsKnownByTheMediaItShares() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        assertTrue("yours", ChatReels.received(new Message("a1", "7", false, "3701"), new Wrapper("7", null), new Object()));
        assertTrue("by its pk", ChatReels.isSent("3701_4788"));
        assertEquals("the next page leaves it out", Arrays.asList("3700_4788", "3702_7"),
                page(CHAT, "3700_4788", "3701_4788", "3702_7"));
        assertTrue("flagged, no wrapper", ChatReels.received(new Message("b2", "7", true, "3703"), null, new Object()));
        assertTrue("remembered without a wrapper", ChatReels.isSent("3703_99"));

        assertTrue("theirs", ChatReels.received(new Message("c3", "8", false, "3704"), new Wrapper("7", null), new Object()));
        assertFalse("their reel isn't remembered", ChatReels.isSent("3704_8"));
        assertFalse("a reel posted by you isn't one you sent", ChatReels.isSent("3702_7"));

        // A reel item's own id keys by its pk too, and the tapped message forgets its media.
        ChatReels.rememberSent("3705_4788", "e5");
        assertTrue("an item's id, by its pk", ChatReels.isSent("3705"));
        assertTrue(ChatReels.open(new Identifier("f6", "6912"), null));
        assertTrue("the tapped one", ChatReels.received(new Message("f6", "7", true, "3701"), new Wrapper("7", null), new Object()));
        assertFalse("is forgotten", ChatReels.isSent("3701_4788"));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
    }

    /** A sender is the signed-in account only when both are read and match. */
    @Test
    public void aSenderIsTheAccountOnlyWhenBothMatch() {
        assertTrue(ChatReels.sentBy("7", "7"));
        assertFalse(ChatReels.sentBy("7", "8"));
        assertFalse(ChatReels.sentBy("7", null));
        assertFalse(ChatReels.sentBy(null, "7"));
        assertFalse(ChatReels.sentBy(null, null));
        assertFalse(ChatReels.sentBy("", ""));
    }

    /**
     * One of Instagram's direct messages, as the bridges read it: its item id, sender, sent-by-you flag
     * and the id of the media it shares.
     */
    static final class Message {
        final String id;
        final String sender;
        final boolean flagged;
        final String shared;

        Message(String id, String sender, boolean flagged) {
            this(id, sender, flagged, null);
        }

        Message(String id, String sender, boolean flagged, String shared) {
            this.id = id;
            this.sender = sender;
            this.flagged = flagged;
            this.shared = shared;
        }
    }

    /** A message's wrapper, as the bridges read it: the account it was made for, its reel's media id and its message. */
    static final class Wrapper {
        final String viewer;
        final String media;
        final Message message;

        Wrapper(String viewer, String media) {
            this(viewer, media, null);
        }

        Wrapper(String viewer, String media, Message message) {
            this.viewer = viewer;
            this.media = media;
            this.message = message;
        }
    }

    /**
     * The bridges the patch writes, reading {@link Message} and {@link Wrapper}; the wrapper stands in
     * for its reel too, and one without a media id has none, as on 457.
     */
    @Implements(value = ChatReels.class, isInAndroidSdk = false)
    public static class Messages {
        @Implementation protected static boolean sentByViewer(Object message) {
            return message instanceof Message && ((Message) message).flagged;
        }

        @Implementation protected static String senderId(Object message) {
            return message instanceof Message ? ((Message) message).sender : null;
        }

        @Implementation protected static String itemId(Object message) {
            return message instanceof Message ? ((Message) message).id : null;
        }

        @Implementation protected static String viewerId(Object wrapper) {
            return wrapper instanceof Wrapper ? ((Wrapper) wrapper).viewer : null;
        }

        @Implementation protected static String sharedMediaId(Object message) {
            return message instanceof Message ? ((Message) message).shared : null;
        }

        @Implementation protected static Object reel(Object wrapper) {
            return wrapper instanceof Wrapper && ((Wrapper) wrapper).media == null ? null : wrapper;
        }

        @Implementation protected static String mediaId(Object reel) {
            return reel instanceof Wrapper ? ((Wrapper) reel).media : null;
        }

        @Implementation protected static Object openedMessage(Object wrapper) {
            return wrapper instanceof Wrapper ? ((Wrapper) wrapper).message : null;
        }

        @Implementation protected static String chainViewerId(Object chain) {
            return chain instanceof Chain ? ((Chain) chain).viewer : null;
        }

        @Implementation protected static boolean disappearingChat(Object config) {
            return config instanceof ViewerConfigs.Config && ((ViewerConfigs.Config) config).disappearing;
        }
    }

    /** A chat's chain of reels, as its filter's bridge reads it: the account it was made for. */
    static final class Chain {
        final String viewer;

        Chain(String viewer) {
            this.viewer = viewer;
        }
    }

    /** How often [what] was counted for the chat reels family in the diagnostic report, 0 when never. */
    private static long counted(String what) {
        for (String line : HookStatus.report()) {
            int at = line.indexOf(what + " ");
            if (!line.startsWith(FamilyNames.CHAT_REELS) || at < 0) continue;
            int from = at + what.length() + 1;
            int to = from;
            while (to < line.length() && Character.isDigit(line.charAt(to))) to++;
            return Long.parseLong(line.substring(from, to));
        }
        return 0;
    }

    /**
     * With Only received reels on, the chain's own filter leaves out the reels you sent, told by their
     * flag or by their sender being the chain's account, and lets the tapped one in at its own place, so
     * Instagram's opener finds it in the chain and the viewer opens on it with the chat's other reels.
     * Each reel left out is counted once, and again once it's back out after the next tap (#979).
     */
    @Test
    @Config(shadows = Messages.class)
    public void theChainsFilterLeavesOutTheReelsYouSentButTheTappedOne() {
        Chain chain = new Chain("7");
        Message mine = new Message("a1", "7", false, "3701");
        Message flagged = new Message("b2", "8", true, "3702");
        Message theirs = new Message("c3", "8", false, "3703");
        assertEquals("off, yours stays", 1, ChatReels.inChain(mine, chain));
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        assertEquals("yours, by its sender", 0, ChatReels.inChain(mine, chain));
        assertEquals("yours, by its flag", 0, ChatReels.inChain(flagged, chain));
        assertEquals("theirs", 1, ChatReels.inChain(theirs, chain));
        assertEquals("asked again", 0, ChatReels.inChain(mine, chain));
        assertEquals("counted once per reel", 2, counted(ChatReels.SENT_CHAIN));

        assertTrue(ChatReels.mayOpen(new Wrapper("7", null, mine)));
        assertEquals("the tapped one is in", 1, ChatReels.inChain(mine, chain));
        assertEquals("the other one you sent stays out", 0, ChatReels.inChain(flagged, chain));
        assertTrue(ChatReels.mayOpen(new Wrapper("7", null, theirs)));
        assertEquals("out again after the next tap", 0, ChatReels.inChain(mine, chain));
        assertEquals("and counted again", 3, counted(ChatReels.SENT_CHAIN));

        assertEquals("no chain, its sender can't be told", 1, ChatReels.inChain(new Message("d4", "7", false), null));
        assertEquals("no chain, flagged", 0, ChatReels.inChain(new Message("e5", "8", true), null));
        assertEquals("a chain with no account", 1, ChatReels.inChain(new Message("f6", "7", false), new Chain(null)));
        assertEquals("no message", 1, ChatReels.inChain(null, chain));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
    }

    /**
     * D#1253: with Only received reels and Play only the reel you opened both on, Only received reels wins in
     * a chat. Play only the reel you opened leaves a chat's viewer to Swipe through a chat's reels, so it
     * swipes and auto scrolls, Instagram's split by sender holds the chain to the reels you received, and in
     * a chat where both people shared reels the chain and the server's pages hold the other person's reels
     * and the one tapped, whoever sent it.
     */
    @Test
    @Config(shadows = Messages.class)
    public void onlyReceivedReelsWinsOverPlayOnlyTheReelYouOpenedInAChat() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        Settings.PLAY_ONE_REEL.save(true);
        Object pager = new Object();
        assertEquals("the chat's viewer keeps its swipe", 1, ReelScrolling.pager(pager, Source.DIRECT, null));
        assertEquals("and gets it back when Instagram asks", 1, ReelScrolling.userInput(pager, 1));
        assertEquals("its auto scroll moves on", 1, ReelScrolling.autoScroll(Source.DIRECT, null));
        assertEquals("a whole chain holds the received reels", ChatReels.CHAIN_RECEIVED_ONLY,
                ChatReels.chainDirection(ChatReels.CHAIN_WHOLE));
        assertEquals("a split by the tapped reel too", ChatReels.CHAIN_RECEIVED_ONLY, ChatReels.chainDirection(ChatReels.CHAIN_BY_TAP));

        Chain chain = new Chain("7");
        Message theirs = new Message("t1", "8", false, "3801");
        Message mine = new Message("m1", "7", false, "3802");
        Message theirsToo = new Message("t2", "8", false, "3803");
        Message mineFlagged = new Message("m2", "7", true, "3804");
        List<Message> chat = Arrays.asList(theirs, mine, theirsToo, mineFlagged);
        for (Message each : chat) {
            assertTrue(each.id + " joins the chat's list", ChatReels.received(each, new Wrapper("7", null), new Object()));
        }

        assertTrue(ChatReels.mayOpen(new Wrapper("7", null, theirs)));
        assertEquals("their reel tapped, the chain", Arrays.asList(1, 0, 1, 0), chainAnswers(chat, chain));
        assertEquals("their reel tapped, a page", Arrays.asList("3801", "3803"), page(CHAT, "3801", "3802", "3803", "3804"));

        assertTrue(ChatReels.mayOpen(new Wrapper("7", null, mine)));
        assertEquals("your reel tapped, the chain", Arrays.asList(1, 1, 1, 0), chainAnswers(chat, chain));
        assertEquals("your reel tapped, a page", Arrays.asList("3801", "3802", "3803"), page(CHAT, "3801", "3802", "3803", "3804"));

        assertTrue(ChatReels.mayOpen(new Wrapper("7", null, theirsToo)));
        assertEquals("the next tap puts yours back out", Arrays.asList(1, 0, 1, 0), chainAnswers(chat, chain));
        assertEquals("and out of a page", Arrays.asList("3801", "3803"), page(CHAT, "3801", "3802", "3803", "3804"));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
        assertTrue(HookStatus.missing(FamilyNames.REEL_SCROLLING).toString(), HookStatus.missing(FamilyNames.REEL_SCROLLING).isEmpty());
    }

    /** What the chain's filter answers for each of [chat]'s messages, in order. */
    private static List<Integer> chainAnswers(List<Message> chat, Chain chain) {
        List<Integer> answers = new ArrayList<>();
        for (Message each : chat) answers.add(ChatReels.inChain(each, chain));
        return answers;
    }

    /** Off, paused or before the settings are read, every message stays in the chain. */
    @Test
    @Config(shadows = Messages.class)
    public void offPausedAndUnreadyKeepEveryMessageInTheChain() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        Message mine = new Message("a1", "7", true);
        Chain chain = new Chain("7");
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", 1, ChatReels.inChain(mine, chain));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertEquals("no context", 1, ChatReels.inChain(mine, chain)));
        Settings.SWIPE_CHAT_REELS.save(false);
        assertEquals("the parent off", 1, ChatReels.inChain(mine, chain));
        Settings.SWIPE_CHAT_REELS.save(true);
        assertEquals("back on", 0, ChatReels.inChain(mine, chain));
    }

    /**
     * With debug logging on, each lookup of the chat's chain says how many reel messages the chat's
     * list held, how many you sent were left out, how many reels it handed out and where the tapped one
     * is, by counts and positions alone (#979).
     */
    @Test
    @Config(shadows = Messages.class)
    public void theChainsLineSaysWhatTheListHeldAndWhereTheTappedReelIs() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        Chain chain = new Chain("7");
        Message tapped = new Message("b2", "7", false, "3701");
        List<Message> messages = Arrays.asList(new Message("a1", "8", false, "3700"), tapped,
            new Message("c3", "7", false, "3702"), new Message("d4", "8", false, "3703"), new Message("e5", "8", false, "3704"));
        assertTrue(ChatReels.mayOpen(new Wrapper("7", "3701_7", tapped)));
        for (Message message : messages) ChatReels.inChain(message, chain);
        ChatReels.Tapped tap = new ChatReels.Tapped("b2", Collections.singletonList("3701"), Collections.emptyList());

        String line = ChatReels.chainLine(Arrays.asList("3700_8", "3701_7", "3703_8"), messages, tap, 1, m -> m, String::valueOf);
        assertEquals("Chat reels: chain lookup 1 since the tap: 5 reel messages in the chat's list, 1 you sent left out, 3 handed out, "
            + "1 others not handed out, the tapped reel at index 1 (its message is in the list)", line);
        assertFalse("no ids", line.contains("b2") || line.contains("3701"));
        assertEquals("Chat reels: chain lookup 2 since the tap: 5 reel messages in the chat's list, 1 you sent left out, 2 handed out, "
                + "2 others not handed out, the tapped reel not in it (its message is in the list)",
            ChatReels.chainLine(Arrays.asList("3700_8", "3703_8"), messages, tap, 2, m -> m, String::valueOf));

        ChatReels.Tapped elsewhere = new ChatReels.Tapped("z9", Collections.singletonList("3709"), Collections.emptyList());
        assertTrue(ChatReels.chainLine(Collections.emptyList(), messages, elsewhere, 1, m -> m, String::valueOf)
            .endsWith("0 handed out, 4 others not handed out, the tapped reel not in it (its message isn't in the list)"));
        assertEquals("Chat reels: chain lookup with no tap noted: 0 reel messages in the chat's list, 0 you sent left out, 0 handed out, "
                + "0 others not handed out, the tapped reel unknown, with no tap noted",
            ChatReels.chainLine(Collections.emptyList(), Collections.emptyList(), null, 0, m -> m, String::valueOf));
        ChatReels.Tapped unread = new ChatReels.Tapped("b2", Collections.emptyList(), Collections.emptyList());
        assertTrue(ChatReels.chainLine(Collections.singletonList("3701_7"), messages, unread, 1, m -> m, String::valueOf)
            .contains("the tapped reel unknown, with no media id read at the tap"));
        assertTrue(ChatReels.chainLine(Collections.singletonList("3701_7"), messages, tap, 1, m -> m, reel -> {
            throw new IllegalStateException("not a reel");
        }).contains("the tapped reel unknown, its reels unreadable"));
        assertEquals("Chat reels: chain lookup with an unreadable list", ChatReels.chainLine(Collections.emptyList(), messages, tap, 1, m -> {
            throw new IllegalStateException("not an entry");
        }, String::valueOf));
    }

    /**
     * A chat viewer's first page is counted as the chat's chain when it holds more than one reel and as
     * the tapped reel alone when it holds one, so the report tells which the viewer got. Later pages, a
     * reel put in on its own, other viewers and the switch off aren't counted (#979).
     */
    @Test
    public void aChatViewersFirstPageIsCountedAsTheChainOrTheTappedReelAlone() {
        assertEquals(Arrays.asList("m0", "m1"), page(CHAT, "m0", "m1"));
        assertEquals("a chain", 1, counted(ChatReels.GIVEN_CHAIN));
        assertEquals(Collections.singletonList("m2"), page(CHAT, "m2"));
        assertEquals("only the first page", 1, counted(ChatReels.GIVEN_CHAIN));
        assertEquals(0, counted(ChatReels.GIVEN_ALONE));

        ViewerConfigs.Config single = new ViewerConfigs.Config(Source.DIRECT, THREAD);
        assertEquals(Collections.singletonList("m3"), page(single, "m3"));
        assertEquals("one reel alone", 1, counted(ChatReels.GIVEN_ALONE));

        ViewerConfigs.Config inserted = new ViewerConfigs.Config(Source.DIRECT, THREAD);
        assertEquals(1, ChatReels.insertOf("m4", inserted, String::valueOf, item -> 1));
        assertEquals(Arrays.asList("m5", "m6"), page(inserted, "m5", "m6"));
        assertEquals("a reel put in on its own came first", 1, counted(ChatReels.GIVEN_CHAIN));
        assertEquals(1, counted(ChatReels.GIVEN_ALONE));

        List<String> tab = Arrays.asList("m7", "m8");
        assertSame(tab, ChatReels.leaveOutSent(tab, CLIPS_TAB, String::valueOf));
        Settings.SWIPE_CHAT_REELS.save(false);
        page(new ViewerConfigs.Config(Source.DIRECT, THREAD), "m9", "m10");
        assertEquals("the Reels tab and the switch off", 1, counted(ChatReels.GIVEN_CHAIN));
    }

    /**
     * On 457 the Reels viewer asks for the chat's chain only when Instagram's chat reels test says yes
     * and the chat has no disappearing messages on, and otherwise opens on the tapped reel alone. With
     * debug logging on, the ask says how many reels the chain handed it, and the viewer's first page
     * how many reels the viewer's own page holds and which way it came. A first page that came without
     * the ask in a chat with disappearing messages on is counted under a name of its own, once a
     * viewer; one after the ask, or without it in any other chat, isn't. No line names an id (#979).
     */
    @Test
    @Config(shadows = Messages.class)
    public void theFirstPageSaysWhetherTheViewerAskedForTheChain() {
        BaseSettings.DEBUG.save(true);
        try {
            ViewerConfigs.Config disappearing = new ViewerConfigs.Config(Source.DIRECT, THREAD, true);
            assertTrue(ChatReels.mayOpen(new Wrapper("7", "3701_8", new Message("a1", "8", false, "3701"))));
            ShadowLog.reset();
            assertEquals(Collections.singletonList("3701_8"), page(disappearing, "3701_8"));
            assertEquals("the tapped reel alone", 1, counted(ChatReels.GIVEN_ALONE));
            assertEquals("shut by the chat's disappearing messages", 1, counted(ChatReels.SHUT_DISAPPEARING));
            assertEquals(Collections.singletonList("Chat reels: the viewer's first page holds 1 reel, the tapped one at index 0, so it "
                + "was given the tapped reel alone, without asking for the chat's chain, which Instagram's viewer doesn't do in a chat "
                + "with disappearing messages on"), viewerLines());
            page(disappearing, "3702_8");
            assertEquals("a later page isn't counted again", 1, counted(ChatReels.SHUT_DISAPPEARING));
            assertEquals("nothing asked", 0, counted(ChatReels.ASKED));

            assertTrue(ChatReels.mayOpen(new Wrapper("7", "3703_8", new Message("b2", "8", false, "3703"))));
            ShadowLog.reset();
            page(new ViewerConfigs.Config(Source.DIRECT, THREAD), "3703_8");
            assertEquals("another chat the viewer didn't ask", 2, counted(ChatReels.GIVEN_ALONE));
            assertEquals("isn't counted as shut", 1, counted(ChatReels.SHUT_DISAPPEARING));
            assertEquals(Collections.singletonList("Chat reels: the viewer's first page holds 1 reel, the tapped one at index 0, so it "
                + "was given the tapped reel alone, without asking for the chat's chain"), viewerLines());

            assertTrue(ChatReels.mayOpen(new Wrapper("7", "3705_8", new Message("c3", "8", false, "3705"))));
            Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
            ChatReels.rememberSent("3707_4788", "d4");
            ShadowLog.reset();
            ChatReels.viewerAsked(Arrays.asList("3704_8", "3705_8", "3706_8", "3707_4788"));
            assertEquals("the ask is counted", 1, counted(ChatReels.ASKED));
            assertEquals("the viewer's own page leaves out the reel you sent", Arrays.asList("3704_8", "3705_8", "3706_8"),
                page(new ViewerConfigs.Config(Source.DIRECT, THREAD, true), "3704_8", "3705_8", "3706_8", "3707_4788"));
            assertEquals("a chain", 1, counted(ChatReels.GIVEN_CHAIN));
            assertEquals("a viewer that asked isn't counted as shut", 1, counted(ChatReels.SHUT_DISAPPEARING));
            assertEquals(Arrays.asList("Chat reels: the viewer asked for the chat's chain and was handed 4 reels",
                "Chat reels: the viewer's first page holds 3 reels, the tapped one at index 1, so it was given the chat's chain, after "
                    + "asking for the chat's chain, which handed it 4 reels"), viewerLines());

            assertTrue(ChatReels.mayOpen(new Wrapper("7", "3708_8", new Message("e5", "8", false, "3708"))));
            ShadowLog.reset();
            ChatReels.viewerAsked(Collections.emptyList());
            page(new ViewerConfigs.Config(Source.DIRECT, THREAD), "3708_8");
            assertEquals(Arrays.asList("Chat reels: the viewer asked for the chat's chain and was handed 0 reels, so it goes on with "
                    + "the tapped reel alone",
                "Chat reels: the viewer's first page holds 1 reel, the tapped one at index 0, so it was given the tapped reel alone, "
                    + "after asking for the chat's chain, which handed it 0 reels"), viewerLines());
            assertEquals(2, counted(ChatReels.ASKED));
            for (String line : viewerLines()) assertFalse("no ids: " + line, line.contains("370") || line.contains(THREAD));
            assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
        } finally {
            BaseSettings.DEBUG.resetToDefault();
        }
    }

    /**
     * The viewer's ask is neither counted nor noted on the tap with the switch off, while paused or
     * before the settings are read, and an ask with no list read is an ask of none (#979).
     */
    @Test
    @Config(shadows = Messages.class)
    public void theViewersAskIsCountedOnlyWithTheSwitchOn() {
        assertTrue(ChatReels.mayOpen(new Wrapper("7", "3701_8", new Message("a1", "8", false, "3701"))));
        Settings.SWIPE_CHAT_REELS.save(false);
        ChatReels.viewerAsked(Collections.singletonList("m0"));
        Settings.SWIPE_CHAT_REELS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        ChatReels.viewerAsked(Collections.singletonList("m0"));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> ChatReels.viewerAsked(Collections.singletonList("m0")));
        assertEquals("off, paused and unready", 0, counted(ChatReels.ASKED));
        page(new ViewerConfigs.Config(Source.DIRECT, THREAD, true), "3701_8");
        assertEquals("nor noted on the tap", 1, counted(ChatReels.SHUT_DISAPPEARING));

        assertTrue(ChatReels.mayOpen(new Wrapper("7", "3702_8", new Message("b2", "8", false, "3702"))));
        ChatReels.viewerAsked(null);
        assertEquals("no list read is an ask of none", 1, counted(ChatReels.ASKED));
        page(new ViewerConfigs.Config(Source.DIRECT, THREAD, true), "3702_8");
        assertEquals("asked since the tap, so not shut", 1, counted(ChatReels.SHUT_DISAPPEARING));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
    }

    /** The debug lines the viewer's ask and its first page wrote since the last {@link ShadowLog#reset()}. */
    private static List<String> viewerLines() {
        List<String> lines = new ArrayList<>();
        for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.startsWith("Chat reels: the viewer")) lines.add(item.msg);
        }
        return lines;
    }

    /**
     * On the phone a tap on a reel you sent opened a viewer holding that reel alone: the chat's list
     * of reel messages was built when the chat loaded, before the tap, without the reels you sent, so
     * Instagram's opener couldn't find the tapped one in the chain and opened it by itself. On a plain
     * tap the opener never asks whether to rebuild the chain; it only does from a notification. Every
     * message now joins the list, and the chain's filter, which the opener's search asks after the tap,
     * lets the tapped reel in and leaves the chat's other reels you sent out. The next tap puts it back
     * on the ones you sent (#979).
     */
    @Test
    @Config(shadows = Messages.class)
    public void theOpenerFindsTheTappedReelYouSentInTheChain() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        Object chat = new Object();
        Chain chain = new Chain("17841400000000001");
        Message tapped = new Message("32885327491205430148297081766215680", "17841400000000001", true, "3701239551235861249");
        Message other = new Message("32885327491205430148297081766215681", "17841400000000001", false, "3702239551235861249");
        Wrapper tappedWrapper = new Wrapper("17841400000000001", null, tapped);
        Wrapper otherWrapper = new Wrapper("17841400000000001", null, other);
        assertTrue("the chat's list takes the reel you sent", ChatReels.received(tapped, tappedWrapper, chat));
        assertTrue("and the other one", ChatReels.received(other, otherWrapper, chat));
        assertEquals("the chain leaves the reel you sent out", 0, ChatReels.inChain(tapped, chain));
        assertEquals("and the other one", 0, ChatReels.inChain(other, chain));

        assertTrue(ChatReels.open(new Identifier(tapped.id, "6992311042387925871"), null));
        ChatReels.covered();
        assertTrue("the opener goes on", ChatReels.mayOpen(tappedWrapper));
        assertEquals("its search of the chain finds the tapped reel", 1, ChatReels.inChain(tapped, chain));
        assertEquals("and leaves the other one you sent out", 0, ChatReels.inChain(other, chain));
        assertEquals("a notification's rebuild isn't needed", 1, ChatReels.rebuilt(1));
        assertEquals("the viewer's page keeps the tapped reel and leaves the other out",
            Arrays.asList("3700239551235861249_8", "3701239551235861249_4788"),
            page(CHAT, "3700239551235861249_8", "3701239551235861249_4788", "3702239551235861249_4788"));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("tapped reel you sent kept in its viewer"));
        assertEquals(report, 2, counted(ChatReels.SENT_CHAIN));
        assertEquals(report, 1, counted(ChatReels.GIVEN_CHAIN));

        Message received = new Message("32885327491205430148297081766215682", "17841400000000002", false, "3703239551235861249");
        assertTrue("the next tap", ChatReels.mayOpen(new Wrapper("17841400000000001", null, received)));
        assertTrue("puts the earlier one back on the ones you sent", ChatReels.isSent("3701239551235861249_4788"));
        assertEquals("and it's out of the chain again", 0, ChatReels.inChain(tapped, chain));
        assertEquals("a received reel is in", 1, ChatReels.inChain(received, chain));
        assertEquals("a received reel needs no rebuild", 1, ChatReels.rebuilt(1));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
    }

    /** The opener's note keeps nothing back while paused, before the settings are read, unpatched or with Only received reels off. */
    @Test
    @Config(shadows = Messages.class)
    public void theOpenersNoteLeavesTheSentReelsAloneWhenItCantTell() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        Message tapped = new Message("a1", "7", true, "3701");
        Wrapper wrapper = new Wrapper("7", null, tapped);
        assertTrue(ChatReels.received(tapped, wrapper, new Object()));
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue("paused", ChatReels.mayOpen(wrapper));
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertTrue("no context", ChatReels.mayOpen(wrapper)));
        assertTrue("no message read", ChatReels.mayOpen(new Wrapper("7", null, null)));
        assertTrue("still one you sent", ChatReels.isSent("3701_4788"));
        assertEquals("and no rebuild", 1, ChatReels.rebuilt(1));

        Settings.ONLY_RECEIVED_CHAT_REELS.save(false);
        assertTrue("off", ChatReels.mayOpen(wrapper));
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        assertTrue("kept as sent while it was off", ChatReels.isSent("3701_4788"));
        assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains("tapped reel you sent kept in its viewer"));
    }

    /**
     * A page that leaving out the reels you sent would empty comes in whole, counted, while its viewer
     * has had no reel yet, so a viewer never opens on nothing. Once the viewer has a reel, a later page
     * of only reels you sent still stays out, and a reel put in on its own does the same (#979).
     */
    @Test
    public void aViewerNeverOpensOnNothing() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        ChatReels.rememberSent("m1", "a1");
        ChatReels.rememberSent("m2", "b2");
        assertEquals("a first page of only reels you sent", Arrays.asList("m1", "m2"), page(CHAT, "m1", "m2"));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("page kept whole so its viewer isn't empty"));
        assertFalse("nothing counted as left out", report.contains("sent reel left out of a page"));
        assertEquals("a later page of only reels you sent", Collections.emptyList(), page(CHAT, "m1"));
        assertEquals("a later page's received reel", Collections.singletonList("m0"), page(CHAT, "m1", "m0"));

        ViewerConfigs.Config single = new ViewerConfigs.Config(Source.DIRECT, THREAD);
        assertEquals("a reel you sent put in on its own into an empty viewer", 1, ChatReels.insertOf("m1", single, String::valueOf, item -> 1));
        assertEquals("then another one you sent stays out", 0, ChatReels.insertOf("m2", single, String::valueOf, item -> 1));

        Settings.STOP_AFTER_CHAT_REELS.save(true);
        ViewerConfigs.Config stopped = new ViewerConfigs.Config(Source.DIRECT, THREAD);
        assertEquals("the chat's reel first", Collections.singletonList("c1"), stopPage(stopped, "c1", "m1"));
        assertEquals("then suggested and sent reels stay out", Collections.emptyList(), stopPage(stopped, "s1", "m2"));
    }

    /** A page of a chat's reels from the server, read by media id: the item itself here. */
    private static List<?> page(Object source, String... media) {
        return ChatReels.leaveOutSent(Arrays.asList(media), source, String::valueOf);
    }

    /**
     * The chat's reels the viewer pages from the server leave out the ones you sent, once the opener
     * has seen them, only from a chat and only with the switch on (#460).
     */
    @Test
    public void aServerPageLeavesOutTheReelsYouSentOnlyFromAChatWithTheSwitchOn() {
        ChatReels.rememberSent("m1", "a1");
        List<String> items = Arrays.asList("m0", "m1", "m2");
        assertSame("off, the page stands", items, ChatReels.leaveOutSent(items, CHAT, String::valueOf));

        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        assertEquals(Arrays.asList("m0", "m2"), page(CHAT, "m0", "m1", "m2"));
        assertEquals("a page of only sent reels", Collections.emptyList(), page(CHAT, "m1"));
        assertEquals("a sent reel first", Collections.singletonList("m2"), page(CHAT, "m1", "m2"));
        assertSame("the Reels tab", items, ChatReels.leaveOutSent(items, CLIPS_TAB, String::valueOf));
        assertSame("no config", items, ChatReels.leaveOutSent(items, null, String::valueOf));
        List<String> received = Arrays.asList("m0", "m2");
        assertSame("nothing you sent", received, ChatReels.leaveOutSent(received, CHAT, String::valueOf));
        assertSame("no page", null, ChatReels.leaveOutSent(null, CHAT, String::valueOf));
        assertEquals("a null item stays", Arrays.asList(null, "m2"),
            ChatReels.leaveOutSent(Arrays.asList(null, "m1", "m2"), CHAT, String::valueOf));
        assertSame("items with no media", items, ChatReels.leaveOutSent(items, CHAT, item -> null));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
    }

    /** The reel you tapped is forgotten as sent, so a page holding it keeps it; other sent ones go. */
    @Test
    public void theTappedReelStaysInAServerPageEvenWhenSent() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        ChatReels.rememberSent("m1", "a1");
        ChatReels.rememberSent("m2", "b2");
        assertTrue(ChatReels.open(new Identifier("a1", "6912"), null));
        ChatReels.rememberSent("m1", "a1");
        ChatReels.covered();
        assertEquals(Arrays.asList("m0", "m1"), page(CHAT, "m0", "m1", "m2"));
    }

    /** Paused, before the settings are read or on a failure, the page stands. */
    @Test
    public void pausedUnreadyAndFailingPagesStand() {
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        ChatReels.rememberSent("m1", "a1");
        List<String> items = Arrays.asList("m0", "m1");
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame("paused", items, ChatReels.leaveOutSent(items, CHAT, String::valueOf));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertSame("no context", items, ChatReels.leaveOutSent(items, CHAT, String::valueOf)));
        assertSame("a failing read", items, ChatReels.leaveOutSent(items, CHAT, item -> {
            throw new IllegalStateException("no media");
        }));
        assertTrue("the stub's page stands", ChatReels.leaveOutSent(items, CHAT) == items);
    }

    /** [media] as a page of [config]'s viewer, where a reel named "c..." carries its chat message and any other doesn't. */
    private static List<?> stopPage(Object config, String... media) {
        return ChatReels.pageOf(Arrays.asList(media), config, String::valueOf, CARRIES);
    }

    /**
     * With "Stop after the chat's reels" on, a suggested reel that comes in past the chat's own is left
     * out of that page and of the viewer's later ones, whichever way it comes in (#804).
     */
    @Test
    public void theStopLeavesSuggestedReelsOutPastTheChatsOwn() {
        List<String> items = Arrays.asList("c1", "s1");
        assertSame("off, the page stands", items, ChatReels.pageOf(items, CHAT, String::valueOf, item -> 0));

        Settings.STOP_AFTER_CHAT_REELS.save(true);
        assertEquals(Arrays.asList("c1", "c2"), stopPage(CHAT, "c1", "c2", "s1", "s2"));
        assertEquals("a later page of suggested reels", Collections.emptyList(), stopPage(CHAT, "s3"));
        assertEquals("a later page's own reel", Collections.singletonList("c3"), stopPage(CHAT, "s4", "c3"));
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(ChatReels.PAST_CHAT));

        ViewerConfigs.Config other = new ViewerConfigs.Config(Source.DIRECT, THREAD);
        assertEquals("another viewer, before its chat's reels", Arrays.asList("s1", "c1"), stopPage(other, "s1", "c1", "s2"));
        assertEquals("a Blend's viewer holding the chat", Collections.singletonList("c1"), stopPage(CHATS_BLEND, "c1", "s1"));
        List<String> tab = Arrays.asList("c1", "s1");
        assertSame("the Reels tab", tab, ChatReels.pageOf(tab, CLIPS_TAB, String::valueOf, CARRIES));
        assertSame("a search", tab, ChatReels.pageOf(tab, SEARCH, String::valueOf, CARRIES));
        assertEquals("a null item past the chat's", Collections.singletonList("c1"), stopPage(CHAT, "c1", null));
    }

    /**
     * The chat's own reels always pass the stop: the ones carrying their message, the ones the chat's
     * loaded messages hold (the reels the viewer opened with), and the ones you sent, which "Only
     * received reels" alone leaves out (#804).
     */
    @Test
    public void theChatsOwnReelsAlwaysPassTheStop() {
        Settings.STOP_AFTER_CHAT_REELS.save(true);
        Object chat = new Object();
        ChatReels.rememberReply(chat, "r1", "a1", "info a1");
        ChatReels.rememberReply(chat, "r2", "a2", "info a2");
        ChatReels.rememberSent("c9", "b9");
        ChatReels.rememberSent("r2", "a2");
        assertEquals("received and sent, carried and remembered", Arrays.asList("r1", "c1", "r2", "c9"),
            stopPage(CHAT, "r1", "c1", "s1", "r2", "c9", "s2"));
        assertEquals("remembered ones alone", Arrays.asList("r1", "r2"), stopPage(new ViewerConfigs.Config(Source.DIRECT, THREAD), "r1", "r2"));

        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        assertEquals("only received leaves out the sent ones", Arrays.asList("r1", "c1"), stopPage(CHAT, "r1", "c1", "s1", "r2", "c9", "s2"));
    }


    /** An unwritten bridge, a failing read, a pause or the stubs keep the page. */
    @Test
    public void theStopKeepsThePageWhenItCantTell() {
        Settings.STOP_AFTER_CHAT_REELS.save(true);
        List<String> items = Arrays.asList("c1", "s1");
        assertSame("an unwritten bridge", items, ChatReels.pageOf(items, CHAT, String::valueOf, item -> -1));
        assertSame("a failing bridge", items, ChatReels.pageOf(items, CHAT, String::valueOf, item -> {
            throw new IllegalStateException("not a reel");
        }));
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame("paused", items, ChatReels.pageOf(items, CHAT, String::valueOf, CARRIES));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertTrue("the stubs' page stands", ChatReels.leaveOutSent(items, CHAT) == items);
        assertEquals("nothing was had while it couldn't tell", Collections.singletonList("s1"), stopPage(CHAT, "s1"));
    }

    /**
     * A reel the adapter puts in on its own at a position is asked the way a page's reels are: past
     * the chat's own reels a suggested one stays out, and the chat's own, carried, remembered or sent,
     * still go in (#804).
     */
    @Test
    public void aReelPutInOnItsOwnIsAskedTheWayAPageIs() {
        assertEquals("off, it goes in", 1, ChatReels.insertOf("s1", CHAT, String::valueOf, CARRIES));

        Settings.STOP_AFTER_CHAT_REELS.save(true);
        assertEquals("a suggested reel before the chat's", 1, ChatReels.insertOf("s1", CHAT, String::valueOf, CARRIES));
        assertEquals("the chat's reel", 1, ChatReels.insertOf("c1", CHAT, String::valueOf, CARRIES));
        assertEquals("a suggested reel after it", 0, ChatReels.insertOf("s2", CHAT, String::valueOf, CARRIES));
        assertEquals("the chat's next reel", 1, ChatReels.insertOf("c2", CHAT, String::valueOf, CARRIES));
        assertEquals("a null reel", 1, ChatReels.insertOf(null, CHAT, String::valueOf, CARRIES));
        assertEquals("the Reels tab", 1, ChatReels.insertOf("s3", CLIPS_TAB, String::valueOf, CARRIES));
        assertEquals("a search", 1, ChatReels.insertOf("s3", SEARCH, String::valueOf, CARRIES));
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(ChatReels.PAST_CHAT));

        ViewerConfigs.Config paged = new ViewerConfigs.Config(Source.DIRECT, THREAD);
        assertEquals(Collections.singletonList("c1"), stopPage(paged, "c1", "s1"));
        assertEquals("after a page of the chat's", 0, ChatReels.insertOf("s2", paged, String::valueOf, CARRIES));

        Object chat = new Object();
        ChatReels.rememberReply(chat, "r1", "a1", "info a1");
        ChatReels.rememberSent("r2", "a2");
        ChatReels.rememberReply(chat, "r2", "a2", "info a2");
        ViewerConfigs.Config remembered = new ViewerConfigs.Config(Source.DIRECT, THREAD);
        assertEquals("a remembered reel", 1, ChatReels.insertOf("r1", remembered, String::valueOf, CARRIES));
        assertEquals("a remembered one you sent", 1, ChatReels.insertOf("r2", remembered, String::valueOf, CARRIES));
        assertEquals("then a suggested one", 0, ChatReels.insertOf("s1", remembered, String::valueOf, CARRIES));

        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        assertEquals("only received leaves out the one you sent", 0, ChatReels.insertOf("r2", remembered, String::valueOf, CARRIES));
        assertEquals("and keeps the received one", 1, ChatReels.insertOf("r1", remembered, String::valueOf, CARRIES));
    }

    /** An unwritten bridge, a failing read, a pause or the stubs put the reel in. */
    @Test
    public void aReelPutInOnItsOwnGoesInWhenItCantTell() {
        Settings.STOP_AFTER_CHAT_REELS.save(true);
        assertEquals(Collections.singletonList("c1"), stopPage(CHAT, "c1"));
        assertEquals("an unwritten bridge", 1, ChatReels.insertOf("s1", CHAT, String::valueOf, item -> -1));
        assertEquals("a failing bridge", 1, ChatReels.insertOf("s1", CHAT, String::valueOf, item -> {
            throw new IllegalStateException("not a reel");
        }));
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", 1, ChatReels.insertOf("s1", CHAT, String::valueOf, CARRIES));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertEquals("the stubs", 1, ChatReels.insertsReel("s1", CHAT));
        assertEquals("no config", 1, ChatReels.insertsReel("s1", null));
        assertEquals("back on, it stays out", 0, ChatReels.insertOf("s1", CHAT, String::valueOf, CARRIES));
    }

    /** Only the latest sent reels are remembered. */
    @Test
    public void onlyTheLatestSentReelsAreRemembered() {
        for (int i = 0; i <= ChatReels.SENT_KEPT; i++) ChatReels.rememberSent("m" + i, "a" + i);
        assertFalse("the oldest", ChatReels.isSent("m0"));
        assertTrue("the second oldest", ChatReels.isSent("m1"));
        assertTrue("the newest", ChatReels.isSent("m" + ChatReels.SENT_KEPT));
    }

    /** A cached reel is skipped only in a viewer opened from a chat, and only with the stop on (#390). */
    @Test
    public void aCachedReelIsSkippedOnlyAfterAChatsReels() {
        assertFalse("off to start, the cached reel goes in", ChatReels.stopCached(CHAT));
        Settings.STOP_AFTER_CHAT_REELS.save(true);
        assertTrue("a chat's viewer", ChatReels.stopCached(CHAT));
        assertFalse("the Reels tab", ChatReels.stopCached(CLIPS_TAB));
        assertFalse("search in chats", ChatReels.stopCached(SEARCH));
        assertFalse("no config", ChatReels.stopCached(null));
        assertFalse("not a config", ChatReels.stopCached(Source.DIRECT));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", ChatReels.stopCached(CHAT));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertTrue("back on", ChatReels.stopCached(CHAT));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
    }

    /** A pull down refreshes everywhere but a chat's viewer with the stop on, where it would bring suggestions (#390). */
    @Test
    public void aPullDownRefreshesEverywhereButAChatsViewer() {
        assertTrue("off to start, Instagram refreshes", ChatReels.refresh(CHAT));
        Settings.STOP_AFTER_CHAT_REELS.save(true);
        assertFalse("a chat's viewer", ChatReels.refresh(CHAT));
        assertTrue("the Reels tab", ChatReels.refresh(CLIPS_TAB));
        assertTrue("search in chats", ChatReels.refresh(SEARCH));
        assertTrue("no config", ChatReels.refresh(null));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue("paused", ChatReels.refresh(CHAT));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertTrue("no context", ChatReels.refresh(CHAT)));
        assertFalse("back on", ChatReels.refresh(CHAT));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
    }

    /** The loading placeholder is left out only after a chat's reels with the stop on, never added (#390). */
    @Test
    public void thePlaceholderIsLeftOutOnlyAfterAChatsReels() {
        assertTrue("off to start, Instagram's placeholder stays", ChatReels.placeholder(CHAT, 1));
        Settings.STOP_AFTER_CHAT_REELS.save(true);
        assertFalse("a chat's viewer", ChatReels.placeholder(CHAT, 1));
        assertTrue("the Reels tab", ChatReels.placeholder(CLIPS_TAB, 1));
        assertTrue("search in chats", ChatReels.placeholder(SEARCH, 1));
        assertTrue("no config", ChatReels.placeholder(null, 1));
        for (Object config : new Object[] {CHAT, CLIPS_TAB, null}) {
            assertFalse("Instagram asked for none: " + config, ChatReels.placeholder(config, 0));
        }

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue("paused", ChatReels.placeholder(CHAT, 1));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertTrue("no context", ChatReels.placeholder(CHAT, 1)));
        assertFalse("back on", ChatReels.placeholder(CHAT, 1));
    }

    /** A message as Instagram hands it: equal to another tap's, never the same object. */
    private static Object message(String id) {
        return new StringBuilder(id).toString();
    }

    /** A repeat tap on a chat's media while its viewer loads is dropped and counted, whatever the switches (#390). */
    @Test
    public void aRepeatTapWaitsForTheFirstViewer() {
        Settings.SWIPE_CHAT_REELS.save(false);
        assertTrue("the first tap", ChatReels.open(message("m1"), null));
        assertFalse("the second tap", ChatReels.open(message("m1"), null));
        assertFalse("a third", ChatReels.open(message("m1"), null));
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains("repeat tap on a chat's media"));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());

        assertTrue("another message", ChatReels.open(message("m2"), null));
        assertFalse("the other message again", ChatReels.open(message("m2"), null));
    }

    /**
     * #1125: Instagram shows nothing while it fetches a reel shared in a chat, so the first tap looked lost. A
     * repeat tap that waits for the first tap's viewer says it's opening, once for a quick run of taps and again
     * once that note has gone. The first tap and a paused HushGram say nothing.
     */
    @Test
    public void aRepeatTapSaysTheViewerIsOnItsWay() {
        ShadowToast.reset();
        assertTrue("the first tap", ChatReels.open(message("m1"), null));
        shadowOf(Looper.getMainLooper()).idle();
        assertNull("the first tap opens without a note", ShadowToast.getTextOfLatestToast());

        assertFalse("the second tap", ChatReels.open(message("m1"), null));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Opening...", ShadowToast.getTextOfLatestToast());
        assertFalse("a third tap right after", ChatReels.open(message("m1"), null));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("one note for a quick run of taps", 1, ShadowToast.shownToastCount());
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(ChatReels.COUNT_STILL_OPENING + " 1"));

        ShadowSystemClock.advanceBy(ChatReels.OPENING_NOTE_MS, TimeUnit.MILLISECONDS);
        assertFalse("still loading", ChatReels.open(message("m1"), null));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("another note once the first has gone", 2, ShadowToast.shownToastCount());

        assertTrue("another message opens", ChatReels.open(message("m2"), null));
        assertFalse("and its own repeat tap", ChatReels.open(message("m2"), null));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("says so at once", 3, ShadowToast.shownToastCount());

        ChatReels.covered();
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue(ChatReels.open(message("m3"), null));
        assertTrue("paused, every tap opens", ChatReels.open(message("m3"), null));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("and says nothing", 3, ShadowToast.shownToastCount());
        PauseForTests.resume();
    }

    /** A viewer that never shows doesn't hold the message forever. */
    @Test
    public void aRepeatTapOpensOnceTheWaitIsOver() {
        assertTrue(ChatReels.open(message("m1"), null));
        ShadowSystemClock.advanceBy(ChatReels.OPENING_MS - 1, TimeUnit.MILLISECONDS);
        assertFalse("still loading", ChatReels.open(message("m1"), null));
        ShadowSystemClock.advanceBy(2, TimeUnit.MILLISECONDS);
        assertTrue("past the wait", ChatReels.open(message("m1"), null));
    }

    /** A share is a reel the way Instagram's opener tells: its media's product type, or with no media its card's link. */
    @Test
    public void aShareIsAReelByItsProductTypeOrItsLink() {
        assertTrue("a reel's media", ChatReels.isReel("clips", null));
        assertFalse("a post's media", ChatReels.isReel("feed", null));
        assertFalse("a carousel's media", ChatReels.isReel("carousel_container", "https://www.instagram.com/reel/abc/"));
        assertTrue("no media, a reel link", ChatReels.isReel(null, "https://www.instagram.com/reel/abc/"));
        assertTrue("no media, a reels link", ChatReels.isReel(null, "https://www.instagram.com/reels/abc/"));
        assertFalse("no media, a post link", ChatReels.isReel(null, "https://www.instagram.com/p/abc/"));
        assertFalse("no media, a profile named reel later on", ChatReels.isReel(null, "https://www.instagram.com/someone/reel/"));
        assertFalse("no media, a site with no path", ChatReels.isReel(null, "https://www.instagram.com"));
        assertFalse("nothing to go by", ChatReels.isReel(null, null));
        assertFalse("an empty link", ChatReels.isReel(null, ""));
    }

    /** With Don't open reels from chats on, a tapped reel stays shut with a note, and a photo or post opens (#810). */
    @Test
    public void aReelFromAChatStaysShutWhileTheSwitchIsOn() {
        ShadowToast.reset();
        Object wrapper = new Object();
        assertTrue("off to start", ChatReels.mayOpen(wrapper, w -> "clips", w -> null));
        assertNull("nothing said while it opens", ShadowToast.getTextOfLatestToast());

        Settings.BLOCK_CHAT_REELS.save(true);
        assertTrue("a shared post opens", ChatReels.mayOpen(wrapper, w -> "feed", w -> null));
        assertTrue("a link to a post opens", ChatReels.mayOpen(wrapper, w -> null, w -> "https://www.instagram.com/p/abc/"));
        assertTrue("a missing wrapper opens", ChatReels.mayOpen(null, w -> "clips", w -> null));
        assertFalse("a shared reel stays shut", ChatReels.mayOpen(wrapper, w -> "clips", w -> null));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Reels from chats are off", ShadowToast.getTextOfLatestToast());
        assertFalse("a reel's link stays shut", ChatReels.mayOpen(wrapper, w -> null, w -> "https://www.instagram.com/reel/abc/"));
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains("reel from a chat kept closed"));

        assertTrue("a broken read opens", ChatReels.mayOpen(wrapper, w -> { throw new IllegalStateException("gone"); }, w -> null));
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue("paused, a reel opens", ChatReels.mayOpen(wrapper, w -> "clips", w -> null));
        PauseForTests.resume();
        Settings.BLOCK_CHAT_REELS.save(false);
        assertTrue("switched back off, a reel opens", ChatReels.mayOpen(wrapper, w -> "clips", w -> null));
        assertTrue("unpatched, the bridges answer nothing and it opens", ChatReels.mayOpen(wrapper));
    }

    /** A tap the switch keeps shut lets the next tap on that message through to the switch again, not the repeat-tap wait. */
    @Test
    public void aShutReelDoesntHoldTheNextTap() {
        Settings.BLOCK_CHAT_REELS.save(true);
        Object message = message("m1");
        assertTrue("the tap", ChatReels.open(message, null));
        assertFalse("its reel stays shut", ChatReels.mayOpen(new Object(), w -> "clips", w -> null));
        assertTrue("tapping it again asks again", ChatReels.open(message, null));
    }

    /** The viewer is an activity of its own, so the chat's pausing means it's up and Back opens it again. */
    @Test
    public void theViewersActivityLetsTheNextTapOpen() {
        ActivityController<Activity> chat = Robolectric.buildActivity(Activity.class).setup();
        assertTrue(ChatReels.open(message("m1"), null));
        assertFalse("loading", ChatReels.open(message("m1"), null));
        chat.pause();
        assertTrue("the viewer is up", ChatReels.open(message("m1"), null));
    }

    /**
     * A shared comment's tap opens a viewer with only the comment's reel. Chained, it opened on the
     * chat's first unread reel instead (#662), so from the tap through that viewer the test keeps
     * Instagram's answer, and once the viewer goes the next shared reel chains again.
     */
    @Test
    public void aSharedCommentsViewerShowsTheCommentsReel() {
        ActivityController<Activity> chat = Robolectric.buildActivity(Activity.class).setup();
        assertTrue("a shared reel chains", ChatReels.chain(0));

        ChatReels.commentTapped();
        assertFalse("the opener asks for the comment's reel", ChatReels.chain(0));
        assertFalse("the reply bar answers the comment's message", ChatReels.chaining());
        assertTrue("Instagram's own yes stands", ChatReels.chain(1));
        assertTrue("and the reply bar follows it", ChatReels.chaining());
        assertFalse(ChatReels.chain(0));

        chat.pause();
        ActivityController<Activity> viewer = Robolectric.buildActivity(Activity.class).setup();
        ShadowSystemClock.advanceBy(ChatReels.COMMENT_MS * 3, TimeUnit.MILLISECONDS);
        assertFalse("the viewer pages its reels long after the tap", ChatReels.chain(0));

        viewer.pause();
        ActivityController<Activity> profile = Robolectric.buildActivity(Activity.class).setup();
        assertTrue("a screen over the viewer is the switch's again", ChatReels.chain(0));
        profile.pause().stop().destroy();
        viewer.resume();
        assertFalse("back on the comment's viewer", ChatReels.chain(0));

        viewer.pause().stop().destroy();
        chat.resume();
        assertTrue("the viewer's gone, so the next shared reel chains", ChatReels.chain(0));
        assertTrue(ChatReels.chaining());
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
    }

    /**
     * A chat with a Blend pages its own shared reels first (#804): yes for a chat's viewer with the
     * chat's id while the switch is on, and no for any other viewer, a chat without an id, the switch
     * off, paused or unready settings, so Instagram's Blend source stays.
     */
    @Test
    public void aChatWithABlendGoesThroughItsOwnReelsFirst() {
        assertTrue("a chat with an id", ChatReels.blendAfterChat(Source.DIRECT, THREAD));
        assertFalse("a search's viewer", ChatReels.blendAfterChat(Source.DIRECT_SEARCH, THREAD));
        assertFalse("the Reels tab", ChatReels.blendAfterChat(Source.CLIPS_TAB, THREAD));
        assertFalse("no source", ChatReels.blendAfterChat(null, THREAD));
        assertFalse("not an enum", ChatReels.blendAfterChat("DIRECT", THREAD));
        assertFalse("no id", ChatReels.blendAfterChat(Source.DIRECT, null));
        assertFalse("an empty id", ChatReels.blendAfterChat(Source.DIRECT, ""));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());

        Settings.SWIPE_CHAT_REELS.save(false);
        assertFalse("off", ChatReels.blendAfterChat(Source.DIRECT, THREAD));
        Settings.SWIPE_CHAT_REELS.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", ChatReels.blendAfterChat(Source.DIRECT, THREAD));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() ->
                assertFalse("no context", ChatReels.blendAfterChat(Source.DIRECT, THREAD)));
        assertTrue("back on", ChatReels.blendAfterChat(Source.DIRECT, THREAD));
    }

    /**
     * Once Instagram has loaded a chat's Blend, a reel tapped in that chat opens as the Blend's, still
     * holding the chat (#804). It goes through the chat's own reels first too: yes for the Blend's
     * viewer with the chat's id, no without one or with the switch off, so a Blend opened anywhere else
     * stays Instagram's.
     */
    @Test
    public void aReelTappedInAChatWhoseBlendLoadedStillGoesThroughTheChatsReelsFirst() {
        assertTrue("a Blend's viewer holding the chat", ChatReels.blendAfterChat(Source.BLEND, THREAD));
        assertFalse("a Blend's viewer without a chat", ChatReels.blendAfterChat(Source.BLEND, null));
        assertFalse("an empty id", ChatReels.blendAfterChat(Source.BLEND, ""));
        assertFalse("not an enum", ChatReels.blendAfterChat("BLEND", THREAD));

        Settings.SWIPE_CHAT_REELS.save(false);
        assertFalse("off", ChatReels.blendAfterChat(Source.BLEND, THREAD));
        Settings.SWIPE_CHAT_REELS.save(true);
    }

    /**
     * Once Instagram has loaded a chat's Blend, a reel tapped in that chat opens as the Blend's, still
     * holding the chat, and everything keyed on a chat's viewer reads it as the chat's (#804): its
     * cached reels, pull down and loading placeholder stop after the chat's reels with the stop on, and
     * its pages leave out the reels you sent. A Blend opened anywhere else holds no chat and stays
     * Instagram's, as does a chat's viewer holding none.
     */
    @Test
    public void aReelTappedInAChatThatOpenedAsItsBlendIsStillTheChatsViewer() {
        Settings.STOP_AFTER_CHAT_REELS.save(true);
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        ChatReels.rememberSent("m1", "a1");
        List<String> items = Arrays.asList("m0", "m1", "m2");

        assertTrue("a chat's viewer, as before", ChatReels.stopCached(CHAT));
        assertTrue("the chat's Blend's viewer skips the cached reel", ChatReels.stopCached(CHATS_BLEND));
        assertFalse("and doesn't refresh", ChatReels.refresh(CHATS_BLEND));
        assertFalse("and puts no placeholder after its reels", ChatReels.placeholder(CHATS_BLEND, 1));
        assertEquals("and leaves out the reel you sent", Arrays.asList("m0", "m2"), page(CHATS_BLEND, "m0", "m1", "m2"));

        assertFalse("a Blend opened outside a chat keeps its cached reel", ChatReels.stopCached(BLEND));
        assertTrue("and refreshes", ChatReels.refresh(BLEND));
        assertTrue("and keeps its placeholder", ChatReels.placeholder(BLEND, 1));
        assertSame("and its pages", items, ChatReels.leaveOutSent(items, BLEND, String::valueOf));

        assertFalse("a chat's source holding no chat", ChatReels.stopCached(NO_CHAT));
        assertSame(items, ChatReels.leaveOutSent(items, NO_CHAT, String::valueOf));
        assertTrue(HookStatus.missing(FamilyNames.CHAT_REELS).toString(), HookStatus.missing(FamilyNames.CHAT_REELS).isEmpty());
    }

    /** A config the patch's bridges can't read is no chat's viewer, and the page and cached reel stand. */
    @Test
    public void aConfigThatCantBeReadIsNoChatsViewer() {
        Settings.STOP_AFTER_CHAT_REELS.save(true);
        ViewerChat.readConfigsWith(config -> {
            throw new ClassCastException("not a config");
        }, config -> config);
        assertFalse(ChatReels.stopCached(CHAT));
        assertTrue(ChatReels.refresh(CHAT));
        ViewerConfigs.reset();
        assertFalse("the stubs answer nothing", ChatReels.stopCached(CHAT));
    }

    /** The viewer a shared comment's tap opens keeps Instagram's Blend, as it keeps Instagram's chain answer (#662). */
    @Test
    public void aSharedCommentsViewerKeepsInstagramsBlend() {
        Robolectric.buildActivity(Activity.class).setup();
        ChatReels.commentTapped();
        assertFalse(ChatReels.blendAfterChat(Source.DIRECT, THREAD));
    }

    /** A comment's tap that opens nothing within the wait lets go, and the next viewer chains as before. */
    @Test
    public void aSharedCommentsTapWithNoViewerLetsGo() {
        Robolectric.buildActivity(Activity.class).setup();
        ChatReels.commentTapped();
        ShadowSystemClock.advanceBy(ChatReels.COMMENT_MS + 1, TimeUnit.MILLISECONDS);
        assertTrue("past the wait", ChatReels.chain(0));
        Robolectric.buildActivity(Activity.class).setup();
        assertTrue("a later viewer isn't the comment's", ChatReels.chain(0));
    }

    /** A viewer pushed in the chat's place takes the bubble off the screen, which lets the next tap open. */
    @Test
    public void theBubbleLeavingLetsTheNextTapOpen() {
        Activity chat = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout thread = new FrameLayout(chat);
        View bubble = new View(chat);
        thread.addView(bubble);
        chat.setContentView(thread);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue("the bubble is on the screen", bubble.isAttachedToWindow());

        assertTrue(ChatReels.open(message("m1"), bubble));
        assertFalse("loading", ChatReels.open(message("m1"), bubble));
        thread.removeView(bubble);
        assertTrue("the viewer is up", ChatReels.open(message("m1"), bubble));
    }

    /** Paused, before the settings are read and for no message, every tap opens. */
    @Test
    public void pausedUnreadyAndNoMessageAlwaysOpen() {
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue("paused", ChatReels.open(message("m1"), null));
        assertTrue("paused, again", ChatReels.open(message("m1"), null));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> {
            assertTrue("no context", ChatReels.open(message("m1"), null));
            assertTrue("no context, again", ChatReels.open(message("m1"), null));
        });
        assertTrue("no message", ChatReels.open(null, null));
        assertTrue("no message, again", ChatReels.open(null, null));

        assertTrue("back on", ChatReels.open(message("m1"), null));
        assertFalse("back on, again", ChatReels.open(message("m1"), null));
    }
}
