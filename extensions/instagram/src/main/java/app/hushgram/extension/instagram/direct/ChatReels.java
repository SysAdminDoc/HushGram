/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewTreeObserver;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToIntFunction;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Helper for the "Swipe through a chat's reels" patch (#350).
 *
 * <p>Instagram already knows how to chain the reels shared in a chat, behind a server test. With
 * the test on, a reel opened from a chat takes the chat's other shared reels along into the Reels
 * viewer, so swiping up goes through the ones shared there before Instagram's suggested reels, and
 * Back still lands in the chat. The patch answers the test's one read through {@link #chain(int)}.
 *
 * <p>The viewer gets a chat's reels one of two ways: handed all of them when it opens, then asking
 * for more past them, which are suggested reels, or paging a source with two sides, the chat's own
 * shared reels and then Instagram's suggested ones. Near its last reel it also puts in reels
 * Instagram keeps cached for the Reels tab, without asking the server. The patch asks
 * {@link #stop()} before a viewer opened from a chat asks for more, and before it asks for that
 * second side, and {@link #stopCached(Object)} before a cached reel goes in, so with the second
 * switch on it ends after the chat's reels (#390). The viewer also puts a loading placeholder
 * after the reels it adds, for the next ones to replace, which {@link #placeholder(Object, int)}
 * leaves out there, so the last page is the chat's last reel and not a gray one that never loads.
 * Paging the two-sided source, the viewer asks for more of the chat's own reels the same way it asks
 * for suggested ones, so the patch lets that request through for that source and leaves the stop to
 * the second side's. Pulling down at the top loads fresh reels, suggested ones, wherever the viewer's
 * config allows it, so the patch asks {@link #refresh(Object)} at every read of that permission, and
 * past the chat's last reel {@link ChatReelsExit} takes a swipe up back to the chat.
 *
 * <p>The patch also asks {@link #open(Object, View)} first on every tap on media in a chat. On a slow
 * phone a shared post or reel takes a while to open, and each tap while it loads starts another
 * open, so the viewers stack and Back has to close each one (#390).
 *
 * <p>The reply bar under a reel from a chat answers the message that shared it, but Instagram only
 * keeps the tapped reel's. {@link #collected(Object, Object, Object)} remembers each message's reply
 * info, chat by chat, as Instagram goes through the chat's messages, and {@link #replyTo(Object, Object, Object, int)} and
 * {@link #replyInfo(Object, Object, Object)} hand the bar the one for the reel on screen (#488).
 * {@link #received(Object, Object, Object)} also hands each message to {@link ChatReelsNotice}, chat by
 * chat, whose banner says when the other person wrote after the reel on screen (#489).
 *
 * <p>With "Only received reels" on, {@link #inChain(Object, Object)} leaves the reels you sent out of
 * the chain's own filter, all but the one tapped, and {@link #leaveOutSent(List, Object)} out of the
 * viewer's pages (#460, #979). With debug logging on, {@link #chainLooked(List, List)} and the
 * viewer's first page say what the chain held and what the viewer was given, and
 * {@link #viewerAsked(List)} whether the viewer asked for the chain at all, which Instagram's viewer
 * doesn't in a chat with disappearing messages on.
 *
 * <p>Those lines come from the chat's local chain only. Instagram 460 first tries to build the chain
 * at the tap ("DirectReshareChainAtTap.build" in the opener, while its chat reels test and a second
 * server test both say yes), keeps it in its reshare chain store and hands the viewer the store's id
 * (ClipsViewerDirectData's directReshareChainId). Once that build finds the tapped reel, the opener
 * never looks the local chain up ({@link #chainLooked(List, List)}), the viewer's sync takes its reels
 * from the store without asking for the chain ({@link #viewerAsked(List)}), and the store's pager puts
 * the chain's reels in one at a time, each a "direct_reshare:" placeholder through the adapter's insert
 * of one reel ({@link #insertsReel(Object, Object)}) that the fetched reel replaces later, rather than
 * through the page ways {@link #leaveOutSent(List, Object)} reads. That's the way the accounts checked
 * so far take, so none of the three has logged there. The opener still goes to the local chain when
 * the build is off or fails, for a message it skips, or in a chat with disappearing messages on, so all
 * three stay. With "Only received reels" on, {@link #chainDirection(long)} covers the store's pages.
 *
 * <p>Instagram 460 can also split a chat's chain by who sent the tapped reel, behind a server test of its
 * own, and the viewer pages the chat's reels from the server by that split. {@link #chainDirection(long)}
 * keeps the chain the whole chat's while the switch is on, and with "Only received reels" on too holds it
 * to the reels you received, so the server's pages leave out the ones you sent (D#1253).
 */
public final class ChatReels {
    /** The product type name Instagram gives a reel's media. */
    private static final String REEL_PRODUCT = "clips";

    /** How long a repeat tap on a message waits at most for the first tap's viewer, in ms. */
    static final long OPENING_MS = 10_000;

    /** How many reels the viewer sent in chats are remembered at most. */
    static final int SENT_KEPT = 500;

    /** How long a repeat tap's note that the viewer is on its way stays the only one, in ms: a short toast's time. */
    static final long OPENING_NOTE_MS = 2_000;
    /** What a repeat tap's note that the viewer is on its way is counted as in the diagnostic report. */
    static final String COUNT_STILL_OPENING = "said a chat's media is still opening";
    /**
     * Instagram's answer to its own test of splitting a chat's chain of reels by who sent the tapped one, for
     * the whole chat: anything but {@link #CHAIN_RECEIVED_ONLY} and {@link #CHAIN_BY_TAP}.
     */
    static final long CHAIN_WHOLE = 0L;
    /** That test's answer chaining a reel you received with the received ones only, and opening a reel you sent alone. */
    static final long CHAIN_RECEIVED_ONLY = 1L;
    /** That test's answer chaining a reel you sent with the sent ones only, and a reel you received with the received ones. */
    static final long CHAIN_BY_TAP = 2L;
    /** What a tap whose chain Instagram would have split by sender, kept whole, is counted as in the diagnostic report. */
    static final String SPLIT_KEPT_WHOLE = "chain split by sender kept whole";
    /** What a tap whose chain holds only the reels you received, with "Only received reels" on, is counted as. */
    static final String SPLIT_RECEIVED = "chain held to the reels you received";

    /** Instagram's last answer to its test of splitting a chat's chain by sender, for the debug log. */
    private static volatile long instagramSplits = CHAIN_WHOLE;

    /** The message whose viewer is on its way, or null, and when it was tapped. */
    @Nullable private static volatile Object opening;
    private static volatile long openedAt;
    /** When a repeat tap last said the viewer is on its way, for the message opening now. */
    private static volatile long notedAt = -OPENING_NOTE_MS;
    /**
     * The message the chat's opener was last handed, as {@link #opened(Object, Function)} read it, or
     * null. It stays until the next tap, since the viewer takes in the chat's reels long after the tap.
     */
    @Nullable private static volatile Tapped lastTapped;
    /** What a tapped reel you sent, kept in its viewer, is counted as in the diagnostic report. */
    static final String TAPPED_SENT = "tapped reel you sent kept in its viewer";
    /** What a page kept whole, since leaving out the reels you sent would empty its viewer, is counted as. */
    static final String KEPT_WHOLE = "page kept whole so its viewer isn't empty";
    /** What a reel you sent, left out of a viewer's page, is counted as in the diagnostic report. */
    static final String SENT_PAGE = "sent reel left out of a page";
    /** What a reel you sent, left out of the chat's chain, is counted as in the diagnostic report, once per reel. */
    static final String SENT_CHAIN = "sent reel left out of the chain";
    /** What a chat's viewer whose first page holds more than one reel is counted as in the diagnostic report. */
    static final String GIVEN_CHAIN = "viewer given the chat's chain";
    /** What a chat's viewer whose first page holds one reel is counted as in the diagnostic report. */
    static final String GIVEN_ALONE = "viewer given the tapped reel alone";
    /** What a chat's viewer asking for the chat's chain of reels is counted as in the diagnostic report. */
    static final String ASKED = "viewer asked for the chat's chain";
    /**
     * What a chat's viewer whose first page came without asking for the chain, in a chat with
     * disappearing messages on, is counted as in the diagnostic report: Instagram's viewer doesn't take
     * a chat's chain there.
     */
    static final String SHUT_DISAPPEARING = "chain shut in a chat with disappearing messages";
    /** The media pks (see {@link #pkOf(String)}) of reels the viewer sent in chats, oldest first. */
    private static final Map<String, Boolean> SENT = new LinkedHashMap<String, Boolean>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > SENT_KEPT;
        }
    };
    /** The item ids of messages the viewer sent that are out of the chain, oldest first. */
    private static final Map<String, Boolean> LEFT_OUT = new LinkedHashMap<String, Boolean>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > SENT_KEPT;
        }
    };
    /** The application the activity watcher is registered on. */
    @Nullable private static Application watched;

    /** How many viewers are remembered at most as having had their chat's own reels. */
    static final int VIEWERS_KEPT = 8;
    /** What a reel left out of a page past the chat's own is counted as in the diagnostic report. */
    static final String PAST_CHAT = "suggested reel left out after the chat's";
    /** The ClipsViewerConfigs of viewers whose pages have had their chat's own reels, newest last. */
    private static final List<WeakReference<Object>> HAD_CHATS_REEL = new ArrayList<>();
    /** The ClipsViewerConfigs of chat viewers handed at least one reel, newest last. */
    private static final List<WeakReference<Object>> SHOWN = new ArrayList<>();
    /** Whether a page cut to the chat's reels has been logged in this process. */
    private static volatile boolean pastLogged;
    private static volatile boolean insertLogged;

    /** How many chats keep their reels' messages for the reply bar at most. */
    static final int CHATS_KEPT = 4;
    /** How many reels of one chat keep their messages for the reply bar at most. */
    static final int REPLIES_KEPT = 500;
    /** How many of one reel's messages are kept at most. */
    static final int MESSAGES_KEPT = 50;
    /** What a reply built from the message a swiped reel came with is counted as in the diagnostic report. */
    static final String CARRIED = "reply bar given the message a swiped reel came with";
    /** Whether that's been logged in this process. */
    private static volatile boolean carriedLogged;
    /** The taps on media in a chat that went on to open, counted. */
    private static volatile int taps;
    /** The chats whose messages' reply infos are remembered, the one collected from last at the end. */
    private static final List<ChatReplies> CHATS = new ArrayList<>();
    /** The chat the last tap's viewer answers from, once Instagram's info named it, or null. Guarded by {@link #CHATS}. */
    @Nullable private static ChatReplies viewerChat;
    /** The tap {@link #viewerChat} was named after. Guarded by {@link #CHATS}. */
    private static int viewerTap = -1;
    /** Instagram's own answer to the chat reels test, a server test it reads once a session: yes chains a chat's reels without the switch. */
    private static volatile boolean instagramChains;

    /** How long after a shared comment's tap the next activity counts as the viewer it opened (#662). */
    static final long COMMENT_MS = 5_000;
    /** No shared comment's tap waiting for its viewer. */
    private static final long NO_COMMENT = Long.MIN_VALUE;
    /** When a comment shared in a chat, on a reel, was tapped, until the next activity takes it as its viewer. */
    private static volatile long commentAt = NO_COMMENT;
    /** The Reels viewer a shared comment's tap opened, while it's there. */
    @Nullable private static volatile WeakReference<Activity> commentViewer;
    /** The activity created or resumed last, the one on top. */
    @Nullable private static volatile WeakReference<Activity> top;

    private ChatReels() {
    }

    /**
     * The chat reels test: Instagram's answer ([answer] nonzero for yes), or yes while the switch is
     * on. Instagram's answer while the switch is off, HushGram is paused or the settings aren't
     * ready, and for the viewer a shared comment's tap opens ({@link #commentTapped()}). Never throws.
     */
    public static boolean chain(int answer) {
        boolean instagram = answer != 0;
        try {
            if (instagramChains != instagram) {
                instagramChains = instagram;
                Logger.printDebug(() -> "Instagram's own chat reels test: " + (instagram ? "on" : "off"));
            }
            HookStatus.invoked(FamilyNames.CHAT_REELS);
            return instagram || (Utils.settingsReady() && Settings.SWIPE_CHAT_REELS.get() && !onACommentsViewer());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels flag", failure);
            return instagram;
        }
    }

    /**
     * Instagram's test of splitting a chat's chain of reels by who sent the tapped reel, which the opener of a
     * reel shared in a chat reads as a number ([answer]): {@link #CHAIN_RECEIVED_ONLY} chains a reel you
     * received with the received ones only and opens a reel you sent alone, {@link #CHAIN_BY_TAP} chains a reel
     * you sent with the sent ones only, anything else the whole chat. The opener puts whose reels to show in the
     * viewer's chat data, and on 460 the viewer pages the chat's reels from the server with it (the request takes
     * "all", "sent" or "received", LX/0Mzu;->BCk on 386614099), so those pages hold only the reels it names.
     * <p>
     * With "Only received reels" on ({@link #onlyReceived()}) the answer is {@link #CHAIN_RECEIVED_ONLY}: a reel
     * you received opens on itself and swipes through the other person's reels alone, and a reel you sent opens
     * by itself. Kept whole, the server's pages held the reels you sent too and nothing on 460 took them out, so
     * a received reel swiped into your own and a sent one into nothing but your own (D#1253, S22 pass 7). With
     * only Swipe through a chat's reels on the chain is the whole chat's, {@link #CHAIN_WHOLE}, as the switch
     * says: split by the tapped reel, a reel you sent swiped through your own reels only. Instagram's answer
     * while the switch is off, HushGram is paused, before the settings are ready, for the viewer a shared
     * comment's tap opens and on any failure. Never throws.
     */
    public static long chainDirection(long answer) {
        try {
            if (instagramSplits != answer) {
                instagramSplits = answer;
                Logger.printDebug(() -> "Instagram's own test of splitting a chat's reels by sender: " + answer);
            }
            HookStatus.invoked(FamilyNames.CHAT_REELS);
            if (!Utils.settingsReady() || HushgramPause.isPaused()) return answer;
            if (!Settings.SWIPE_CHAT_REELS.get() || onACommentsViewer()) return answer;
            if (onlyReceived()) {
                HookStatus.counted(FamilyNames.CHAT_REELS, SPLIT_RECEIVED);
                Logger.printDebug(() -> "Chat reels: the chain holds only the reels you received, so a reel you sent opens by itself");
                return CHAIN_RECEIVED_ONLY;
            }
            if (answer == CHAIN_RECEIVED_ONLY || answer == CHAIN_BY_TAP) HookStatus.counted(FamilyNames.CHAT_REELS, SPLIT_KEPT_WHOLE);
            return CHAIN_WHOLE;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels chain split", failure);
            return answer;
        }
    }

    /**
     * Told as a tap on a comment shared in a chat, on a reel, goes on to open a Reels viewer with only
     * that reel (#662). Instagram's opener asks the chat reels test for it like for a shared reel, and
     * with the chain the viewer opens on the chat's shared reels, which the comment's reel isn't one
     * of, so it starts on a reel the comment isn't on. The test keeps Instagram's answer from this tap
     * through the viewer it opens, the next activity within {@link #COMMENT_MS}, for as long as that
     * viewer is on top. Never throws.
     */
    public static void commentTapped() {
        try {
            commentAt = SystemClock.uptimeMillis();
            commentViewer = null;
            watchActivities();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "shared comment tap", failure);
        }
    }

    /** Whether the chat reels test is being read for a shared comment's viewer: on its way, or on top. */
    private static boolean onACommentsViewer() {
        if (commentPending()) return true;
        Activity viewer = commentViewer == null ? null : commentViewer.get();
        WeakReference<Activity> onTop = top;
        return viewer != null && onTop != null && viewer == onTop.get();
    }

    /** Whether a shared comment's tap is within {@link #COMMENT_MS} and its viewer isn't there yet; forgets an older one. */
    private static boolean commentPending() {
        long at = commentAt;
        if (at == NO_COMMENT) return false;
        long since = SystemClock.uptimeMillis() - at;
        if (since >= 0 && since <= COMMENT_MS) return true;
        commentAt = NO_COMMENT;
        return false;
    }

    /** Forgets a shared comment's tap and its viewer, for tests. */
    public static void forgetComment() {
        commentAt = NO_COMMENT;
        commentViewer = null;
        top = null;
    }

    /**
     * Whether the viewer of a chat's reels skips asking for suggested reels once the chat's own run
     * out: yes while the switch is on. No while it's off, HushGram is paused or the settings aren't
     * ready, so Instagram goes on to its suggestions. Never throws.
     */
    public static boolean stop() {
        try {
            HookStatus.invoked(FamilyNames.CHAT_REELS);
            return Utils.settingsReady() && Settings.STOP_AFTER_CHAT_REELS.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels end", failure);
            return false;
        }
    }

    /**
     * Whether [message], one of the chat's messages Instagram registers for its chain of reels, joins
     * the chat's list of them: yes, every message. The chain's own filter leaves out a reel the viewer
     * sent while "Only received reels" is on ({@link #inChain(Object, Object)}), so the reel just
     * tapped is in the list at its own place even when you sent it. Turned away here, a tapped reel you
     * sent was missing from the list, Instagram's opener couldn't find it there and the viewer got that
     * reel alone (#979). With the switch on, a sent message's reel, read from the media it shares and
     * from [wrapper], the message's wrapper, is remembered for {@link #leaveOutSent(List, Object)}, or
     * forgotten when it's the one tapped. [chat], the chat's collector, keeps the message's note for
     * {@link ChatReelsNotice} with that chat's. Who sent the message is read as
     * {@link #isViewers(Object, Object)} reads it. Never throws.
     */
    public static boolean received(@Nullable Object message, @Nullable Object wrapper, @Nullable Object chat) {
        boolean sent;
        String id;
        try {
            HookStatus.invoked(FamilyNames.CHAT_REELS);
            if (message == null || !Utils.settingsReady() || HushgramPause.isPaused()) return true;
            ChatReelsNotice.note(message, wrapper, chat);
            if (!onlyReceived()) return true;
            boolean flagged = sentByViewer(message);
            sent = flagged || bySender(message, wrapper);
            id = sent ? itemId(message) : null;
            if (sent && !flagged) toldBySender(id);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels sender", failure);
            return true;
        }
        if (sent) remember(message, wrapper, id);
        return true;
    }

    /**
     * Whether [message], one of a chat's messages the chain's own filter is asked about, stays in the
     * chain: 0 to leave it out, for a message the account [chain], the chat's chain, was made for sent
     * while "Only received reels" is on, unless it's the one just tapped ({@link #isTapped(String)}). 1
     * for any other message, with the switch off, while HushGram is paused, before the settings are
     * ready and on any failure. Instagram's lookup of the chain's reels, the opener's search for the
     * tapped message in it and the opener's list of the chain's keys all ask that filter, so a reel you
     * sent is out of all three alike, and the one you tapped is in all three at its own place (#979).
     * Who sent the message is read as {@link #isViewers(Object, Object)} reads it, with the chain's
     * account for the wrapper's. Never throws.
     */
    public static int inChain(@Nullable Object message, @Nullable Object chain) {
        try {
            HookStatus.invoked(FamilyNames.CHAT_REELS);
            if (message == null || !Utils.settingsReady() || HushgramPause.isPaused() || !onlyReceived()) return 1;
            if (!sentByViewer(message) && !(chain != null && sentBy(senderId(message), chainViewerId(chain)))) return 1;
            return received(true, itemId(message)) ? 1 : 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels chain filter", failure);
            return 1;
        }
    }

    /** Stub: the patch writes this, answering the user id of the account [chain], a chat's chain of reels, was made for, or null. */
    @Nullable
    public static String chainViewerId(Object chain) {
        return null;
    }

    /**
     * Whether the viewer sent [message], held by [wrapper]: its sent-by-you flag says so, or its sender
     * is the account [wrapper] was made for. Instagram itself tells a message you sent by its user_id
     * matching the signed-in account, and sets the flag only on some of a message's copies. The one it
     * makes for a reel you've just sent has none, so the flag alone took that reel for one you received
     * until the chat was opened again (#738). A message whose sender or account can't be read goes by
     * the flag alone.
     */
    static boolean isViewers(Object message, @Nullable Object wrapper) {
        return sentByViewer(message) || bySender(message, wrapper);
    }

    /** Whether [message]'s sender is the account [wrapper], its wrapper, was made for. */
    private static boolean bySender(Object message, @Nullable Object wrapper) {
        return wrapper != null && sentBy(senderId(message), viewerId(wrapper));
    }

    /** Whether [sender], a message's user id, is [viewer], the signed-in account's. No when either is missing. */
    static boolean sentBy(@Nullable String sender, @Nullable String viewer) {
        return sender != null && !sender.isEmpty() && sender.equals(viewer);
    }

    /** Notes that the message with item [id] was told as one the viewer sent by its sender, without its flag. */
    private static void toldBySender(@Nullable String id) {
        HookStatus.counted(FamilyNames.CHAT_REELS, "sent reel told by its sender");
        Logger.printDebug(() -> "Chat reels: message " + id + " has no sent-by-you flag, but you sent it");
    }

    /**
     * The test behind {@link #inChain(Object, Object)}, for a message the viewer sent or not and its
     * item id. A sent message's id is remembered while it's out of the chain, and counted as
     * {@link #SENT_CHAIN} the first time it goes out, however often the chain asks.
     */
    static boolean received(boolean sent, @Nullable String id) {
        if (!sent) return true;
        if (isTapped(id)) {
            leftOut(id, false);
            return true;
        }
        if (leftOut(id, true)) HookStatus.counted(FamilyNames.CHAT_REELS, SENT_CHAIN);
        return false;
    }

    /**
     * Remembers [id], a sent message's item id, as left out of the chain, or forgets it once it's in.
     * Whether that changed anything: a message newly out, or one back in. A missing id always counts.
     */
    private static boolean leftOut(@Nullable String id, boolean out) {
        if (id == null || id.isEmpty()) return out;
        synchronized (LEFT_OUT) {
            if (out) return LEFT_OUT.put(id, Boolean.TRUE) == null;
            return LEFT_OUT.remove(id) != null;
        }
    }

    /** Whether the message with item [id] is one {@link #inChain(Object, Object)} last left out. */
    private static boolean isLeftOut(@Nullable String id) {
        if (id == null || id.isEmpty()) return false;
        synchronized (LEFT_OUT) {
            return LEFT_OUT.containsKey(id);
        }
    }

    /**
     * The opener's read of whether the chat's chain was already rebuilt for a tap, [built] nonzero for
     * yes. On 460 the opener reads it only when it opens a reel by itself from a notification, not on a
     * tap in the chat (LX/0Ei1;->A01 on 386614099, beside its notificationControl trace). No when the tapped message is one left out of the chain, so Instagram rebuilds
     * it as at a first open (#979). A tapped reel you sent no longer needs that: every message is in
     * the chat's list and the chain's filter lets the tapped one in ({@link #inChain(Object, Object)}).
     * [built] with the switch off, while HushGram is paused, before the settings are ready and on any
     * failure. Never throws.
     */
    public static int rebuilt(int built) {
        try {
            HookStatus.invoked(FamilyNames.CHAT_REELS);
            if (built == 0 || !Utils.settingsReady() || HushgramPause.isPaused()) return built;
            if (!onlyReceived() || !tappedLeftOut()) return built;
            HookStatus.counted(FamilyNames.CHAT_REELS, "chain rebuilt for a tapped sent reel");
            Logger.printDebug(() -> "Chat reels: the tapped reel you sent was out of the chain, rebuilding it");
            return 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels rebuild", failure);
            return built;
        }
    }

    /**
     * Whether "Only received reels" applies: it and its parent, Swipe through a chat's reels, both on.
     * A chat whose own chain Instagram builds with the parent off keeps the reels you sent, as Instagram
     * would; the child alone left them out, and a tap on one opened the chain's first reel (#979).
     */
    static boolean onlyReceived() {
        return Settings.SWIPE_CHAT_REELS.get() && Settings.ONLY_RECEIVED_CHAT_REELS.get();
    }

    /** Whether the message just tapped is one left out of the chain. */
    private static boolean tappedLeftOut() {
        if (opening == null && lastTapped == null) return false;
        synchronized (LEFT_OUT) {
            for (String id : LEFT_OUT.keySet()) {
                if (isTapped(id)) return true;
            }
        }
        return false;
    }

    /**
     * Remembers the reel of [message], one the viewer sent with item [id], held by [wrapper], or forgets
     * it when it's the one tapped: by the media the message shares and by the media of its wrapper's reel
     * item. The shared media covers a message whose wrapper answers no reel item, which left a reel you
     * sent unremembered, back in the server's next page (#738); 460's wrapper answers one from the
     * message's media (LX/02Xu;->A0T on 386614099).
     */
    private static void remember(Object message, @Nullable Object wrapper, @Nullable String id) {
        try {
            rememberSent(sharedMediaId(message), id);
            Object reel = wrapper == null ? null : reel(wrapper);
            rememberSent(reel == null ? null : mediaId(reel), id);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels sent media", failure);
        }
    }

    /** Remembers [media], the reel of a message the viewer sent with item [id], or forgets it when that message is the one tapped. */
    static void rememberSent(@Nullable String media, @Nullable String id) {
        if (media == null || media.isEmpty()) return;
        String pk = pkOf(media);
        boolean tapped = isTapped(id);
        synchronized (SENT) {
            if (tapped) SENT.remove(pk);
            else SENT.put(pk, Boolean.TRUE);
        }
    }

    /**
     * [media], a media id, by its pk: the part before the owner's id in a reel item's "pk_owner", or all
     * of it when it has none, like the id a message keeps of the media it shares. The owner is whoever
     * posted the reel, so a page's reel posted by the viewer isn't taken for one they sent.
     */
    static String pkOf(String media) {
        int cut = media.indexOf('_');
        return cut > 0 ? media.substring(0, cut) : media;
    }

    /**
     * The reels to add to a viewer whose config is [config], its ClipsViewerConfig, out of [items], a
     * page of them. A viewer opened from a chat pages the chat's reels from the server too, past the
     * opener, and merges each page in through its update or an insert rather than its add, so while
     * "Only received reels" is on the reels the viewer sent there, as remembered by
     * {@link #received(Object, Object, Object)}, are left out of the page whichever way it comes in.
     * While "Stop after the chat's reels" is on, a reel that isn't the chat's own (it carries no message
     * of the chat, {@link #carriesMessage(Object)}, and isn't one the chat's loaded messages hold) is left
     * out once the viewer has had one of the chat's: a suggested reel still came in after the chat's
     * last one on a way past the patch's other stops (#804). [items] for any other viewer, with both
     * switches off, while HushGram is paused, before the settings are ready and on any failure. Never
     * throws.
     */
    @Nullable
    public static List<?> leaveOutSent(@Nullable List<?> items, @Nullable Object config) {
        return pageOf(items, config, ChatReels::mediaId, ChatReels::carriesMessage);
    }

    /** {@link #leaveOutSent(List, Object)} for a viewer whose reels all carry their message, reading each reel's media id with [ids]. */
    @Nullable
    static List<?> leaveOutSent(@Nullable List<?> items, @Nullable Object config, Function<Object, String> ids) {
        return pageOf(items, config, ids, item -> 1);
    }

    /**
     * {@link #leaveOutSent(List, Object)}, reading each reel's media id with [ids] and with [carries]
     * whether it carries its message in the chat: 1 yes, 0 no, and anything else when that can't be
     * read, which keeps every reel the chat's. A page that would leave a viewer with no reel at all
     * because of the ones you sent comes in whole, so a viewer never opens empty: a tap on a
     * reel you sent that Instagram's opener can't find in the chain opens a page of that one reel,
     * and leaving it out showed a black viewer (#979). A chat viewer's first page is also counted and
     * logged ({@link #firstPage(List, Object, Function)}).
     */
    @Nullable
    static List<?> pageOf(@Nullable List<?> items, @Nullable Object config, Function<Object, String> ids, ToIntFunction<Object> carries) {
        return taken(items, config, ids, carries, true);
    }

    /** {@link #pageOf}, for a [page] of reels or one reel put in at a position. */
    @Nullable
    private static List<?> taken(@Nullable List<?> items, @Nullable Object config, Function<Object, String> ids, ToIntFunction<Object> carries,
                                 boolean page) {
        try {
            HookStatus.invoked(FamilyNames.CHAT_REELS);
            if (items == null || items.isEmpty() || !viewsChat(config)) return items;
            if (!Utils.settingsReady() || HushgramPause.isPaused()) return items;
            List<?> kept = leftFrom(items, config, ids, carries);
            if (!kept.isEmpty()) {
                if (page && !viewerIn(SHOWN, config)) firstPage(kept, config, ids);
                markViewer(SHOWN, config, true);
            }
            return kept;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels page", failure);
            return items;
        }
    }

    /**
     * Counts [page], the first page a chat's viewer is given, while "Swipe through a chat's reels" is on:
     * {@link #GIVEN_CHAIN} when it holds more than one reel, {@link #GIVEN_ALONE} when it holds one, as
     * when Instagram's opener couldn't find the tapped reel in the chain and opened it alone. A page that
     * came without the viewer asking for the chain ({@link #viewerAsked(List)}), from [config], a chat
     * with disappearing messages on, is also counted as {@link #SHUT_DISAPPEARING}: on 460 Instagram's
     * viewer doesn't ask there, so it holds the tapped reel alone whatever the chat reels test says. With
     * debug logging on, says so ({@link #firstPageLine(List, Tapped, boolean, Function)}).
     */
    private static void firstPage(List<?> page, @Nullable Object config, Function<Object, String> ids) {
        if (!Settings.SWIPE_CHAT_REELS.get()) return;
        boolean chain = page.size() > 1;
        HookStatus.counted(FamilyNames.CHAT_REELS, chain ? GIVEN_CHAIN : GIVEN_ALONE);
        Tapped tapped = lastTapped;
        boolean shut = (tapped == null || tapped.asked < 0) && disappearing(config);
        if (shut) HookStatus.counted(FamilyNames.CHAT_REELS, SHUT_DISAPPEARING);
        Logger.printDebug(() -> firstPageLine(page, tapped, shut, ids));
    }

    /**
     * {@link #firstPage(List, Object, Function)}'s line for [page], with [tapped] the last tap, [shut]
     * whether the page came without asking for the chain in a chat with disappearing messages on, and
     * [ids] the page's media ids: how many reels the viewer's own page holds, where the tapped one is,
     * and the way the page came, after the viewer asked for the chat's chain and how many reels that
     * handed it, or without asking and why when that's known. Counts and positions only. Never throws.
     */
    static String firstPageLine(List<?> page, @Nullable Tapped tapped, boolean shut, Function<Object, String> ids) {
        int size = page.size();
        int asked = tapped == null ? -1 : tapped.asked;
        String route;
        if (asked >= 0) {
            route = "after asking for the chat's chain, which handed it " + asked + (asked == 1 ? " reel" : " reels");
        } else if (shut) {
            route = "without asking for the chat's chain, which Instagram's viewer doesn't do in a chat with disappearing messages on";
        } else {
            route = "without asking for the chat's chain";
        }
        return "Chat reels: the viewer's first page holds " + size + (size == 1 ? " reel" : " reels")
            + ", the tapped one " + tappedIn(page, tapped, ids) + ", so it was given "
            + (size > 1 ? "the chat's chain" : "the tapped reel alone") + ", " + route;
    }

    /**
     * Notes, with "Swipe through a chat's reels" on, how many reels [chain] holds, the ones the Reels
     * viewer was handed when it asked for the chat's chain, right as the ask answers, on the last tap
     * ({@link Tapped#asked}), counts it as {@link #ASKED} and, with debug logging on, says how many. Off,
     * paused or before the settings are read it does nothing. On 460 the viewer's sync
     * with the reel it was opened on asks only when Instagram's chat reels test says yes and the chat
     * has no disappearing messages on, and goes on with the tapped reel alone when the chain hands it
     * none. The viewer's first page then says which way it came (#979). Never throws.
     */
    public static void viewerAsked(@Nullable List<?> chain) {
        try {
            HookStatus.invoked(FamilyNames.CHAT_REELS);
            if (!Utils.settingsReady() || HushgramPause.isPaused() || !Settings.SWIPE_CHAT_REELS.get()) return;
            int size = chain == null ? 0 : chain.size();
            Tapped tapped = lastTapped;
            if (tapped != null) tapped.asked = size;
            HookStatus.counted(FamilyNames.CHAT_REELS, ASKED);
            Logger.printDebug(() -> "Chat reels: the viewer asked for the chat's chain and was handed " + size
                + (size == 1 ? " reel" : " reels") + (size == 0 ? ", so it goes on with the tapped reel alone" : ""));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels viewer's ask", failure);
        }
    }

    /** Whether [config]'s chat has disappearing messages on, through {@link #disappearingChat(Object)}; false on any failure. */
    private static boolean disappearing(@Nullable Object config) {
        if (config == null) return false;
        try {
            return disappearingChat(config);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels disappearing messages", failure);
            return false;
        }
    }

    /**
     * Stub: the patch writes this, answering whether the chat a Reels viewer's config [config] holds has
     * disappearing messages on, false when it holds none. On 460 that's the ClipsViewerDirectData field
     * its toString still labels isCutoverOrDm, which the opener fills from the chat's disappearing
     * messages mode; the one labelled isDisappearingMessage is the tapped message's own timer.
     */
    public static boolean disappearingChat(Object config) {
        return false;
    }

    /**
     * Where [tapped]'s reel is in [reels], read by [ids], their media ids: "at index N", "not in it", or
     * why that can't be told. Never throws.
     */
    static String tappedIn(List<?> reels, @Nullable Tapped tapped, Function<Object, String> ids) {
        if (tapped == null) return "unknown, with no tap noted";
        if (tapped.pks.isEmpty()) return "unknown, with no media id read at the tap";
        try {
            for (int i = 0; i < reels.size(); i++) {
                Object reel = reels.get(i);
                String media = reel == null ? null : ids.apply(reel);
                if (media != null && !media.isEmpty() && tapped.pks.contains(pkOf(media))) return "at index " + i;
            }
            return "not in it";
        } catch (Throwable failure) {
            return "unknown, its reels unreadable";
        }
    }

    /**
     * [items], a page of the chat viewer whose ClipsViewerConfig is [config], with {@link #pageOf}'s
     * leave-outs, each counted once the page is settled. A page they'd empty while the viewer has had
     * no reel yet comes in whole, counted as {@link #KEPT_WHOLE}.
     */
    private static List<?> leftFrom(List<?> items, Object config, Function<Object, String> ids, ToIntFunction<Object> carries) {
        boolean sent = onlyReceived() && anySent();
        boolean stop = Settings.STOP_AFTER_CHAT_REELS.get();
        if (!sent && !stop) return items;
        boolean past = stop && hadChatsReel(config);
        boolean had = false;
        List<Object> kept = null;
        List<String> reasons = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            Object item = items.get(i);
            String left = null;
            if (sent && isSent(item == null ? null : ids.apply(item))) {
                left = SENT_PAGE;
            } else if (stop) {
                int carried = item == null ? 0 : carries.applyAsInt(item);
                if (carried != 0 && carried != 1) {
                    stop = false;
                } else if (carried == 1 || (item != null && remembersReel(ids.apply(item)))) {
                    past = true;
                    had = true;
                } else if (past) {
                    left = PAST_CHAT;
                }
            }
            if (left == null) {
                if (kept != null) kept.add(item);
                continue;
            }
            if (kept == null) kept = new ArrayList<>(items.subList(0, i));
            reasons.add(left);
        }
        if (had) markChatsReel(config, true);
        if (kept == null) return items;
        if (kept.isEmpty() && !viewerIn(SHOWN, config)) {
            HookStatus.counted(FamilyNames.CHAT_REELS, KEPT_WHOLE);
            int size = items.size();
            String why = String.join(", ", reasons);
            Logger.printDebug(() -> "Chat reels: leaving out " + why + " would open the viewer on nothing, so the page keeps its "
                + size + (size == 1 ? " reel" : " reels"));
            return items;
        }
        for (String reason : reasons) HookStatus.counted(FamilyNames.CHAT_REELS, reason);
        if (reasons.contains(PAST_CHAT) && !pastLogged) {
            pastLogged = true;
            Logger.printDebug(() -> "Chat reels: a page past the chat's reels was cut to them");
        }
        return kept;
    }

    /**
     * Whether the adapter of a viewer whose ClipsViewerConfig is [config] puts in [item], one reel at
     * a position: 1 yes, 0 to leave it out. The adapter's inserts of one reel (insertItem,
     * insertItemGranular and the one for a capability) go past its add, update and insert of a page,
     * so a reel coming in one at a time is asked the way a page's reels are
     * ({@link #leaveOutSent(List, Object)}): with "Stop after the chat's reels" on, a suggested reel
     * put in after the chat's last one is left out (#804). 1 for any other viewer, with both switches
     * off, while HushGram is paused, before the settings are ready and on any failure. Never throws.
     */
    public static int insertsReel(@Nullable Object item, @Nullable Object config) {
        return insertOf(item, config, ChatReels::mediaId, ChatReels::carriesMessage);
    }

    /** {@link #insertsReel(Object, Object)}, reading the reel's media id with [ids] and with [carries] whether it carries its message. */
    static int insertOf(@Nullable Object item, @Nullable Object config, Function<Object, String> ids, ToIntFunction<Object> carries) {
        if (item == null) return 1;
        List<?> kept = taken(Collections.singletonList(item), config, ids, carries, false);
        if (kept == null || !kept.isEmpty()) return 1;
        if (!insertLogged) {
            insertLogged = true;
            Logger.printDebug(() -> "Chat reels: a reel put in at a position was left out");
        }
        return 0;
    }

    /** Whether any reel is remembered as sent by the viewer in a chat. */
    private static boolean anySent() {
        synchronized (SENT) {
            return !SENT.isEmpty();
        }
    }

    /** Whether the viewer's chat (see {@link #viewersChat(String)}) remembers a message holding the reel [media]. */
    static boolean remembersReel(@Nullable String media) {
        if (media == null) return false;
        synchronized (CHATS) {
            ChatReplies chat = viewersChat(null);
            return chat != null && chat.reels.containsKey(media);
        }
    }

    /** Whether the viewer whose ClipsViewerConfig is [config] has had one of its chat's own reels in a page. */
    static boolean hadChatsReel(@Nullable Object config) {
        return viewerIn(HAD_CHATS_REEL, config);
    }

    /** Remembers that the viewer whose ClipsViewerConfig is [config] has had one of its chat's own reels, or forgets it. */
    static void markChatsReel(@Nullable Object config, boolean had) {
        markViewer(HAD_CHATS_REEL, config, had);
    }

    /** Whether [viewers], ClipsViewerConfigs held weakly, holds [config]. Lets go of the ones gone. */
    private static boolean viewerIn(List<WeakReference<Object>> viewers, @Nullable Object config) {
        synchronized (viewers) {
            for (int i = viewers.size() - 1; i >= 0; i--) {
                Object held = viewers.get(i).get();
                if (held == null) viewers.remove(i);
                else if (held == config) return true;
            }
            return false;
        }
    }

    /** Puts [config], a ClipsViewerConfig, last in [viewers], or takes it out, keeping at most {@link #VIEWERS_KEPT}. */
    private static void markViewer(List<WeakReference<Object>> viewers, @Nullable Object config, boolean in) {
        if (config == null) return;
        synchronized (viewers) {
            for (int i = viewers.size() - 1; i >= 0; i--) {
                Object held = viewers.get(i).get();
                if (held == null || held == config) viewers.remove(i);
            }
            if (!in) return;
            viewers.add(new WeakReference<>(config));
            while (viewers.size() > VIEWERS_KEPT) viewers.remove(0);
        }
    }

    /** Forgets every viewer that had its chat's reels or any reel, for tests. */
    static void forgetViewers() {
        synchronized (HAD_CHATS_REEL) {
            HAD_CHATS_REEL.clear();
        }
        synchronized (SHOWN) {
            SHOWN.clear();
        }
        pastLogged = false;
        insertLogged = false;
    }

    /**
     * Stub: the patch writes this, answering whether [item], a reel a viewer adds, carries the id of
     * the chat message it was shared with: 1 yes, 0 no. -1 while unwritten, which keeps every reel the
     * chat's (#804).
     */
    public static int carriesMessage(Object item) {
        return -1;
    }

    /** Whether [media] is a reel remembered as sent by the viewer in a chat, matched by its pk. */
    static boolean isSent(@Nullable String media) {
        if (media == null || media.isEmpty()) return false;
        synchronized (SENT) {
            return SENT.containsKey(pkOf(media));
        }
    }

    /** Forgets every reel remembered as sent, every sent message left out of the chain and the last tap, for tests. */
    static void forgetSent() {
        lastTapped = null;
        synchronized (SENT) {
            SENT.clear();
        }
        synchronized (LEFT_OUT) {
            LEFT_OUT.clear();
        }
    }

    /**
     * Whether the message just tapped is the one with item [id]: the chat's opener was last handed it
     * ({@link #opened(Object, Function)}), or one of the public text fields of the MessageIdentifier
     * the tap was handed is [id]. 460's MessageIdentifier keeps the item id in one of its two id fields
     * (public A00 and A01 on all four builds) and has no toString of its own, so reading its text never
     * found the id and the reel you'd tapped was left out of the chain when you'd sent it (#979). Never
     * throws.
     */
    static boolean isTapped(@Nullable String id) {
        if (id == null || id.isEmpty()) return false;
        Tapped last = lastTapped;
        if (last != null && id.equals(last.id)) return true;
        return noteNames(id);
    }

    /** Whether the tap's own note ({@link #open(Object, View)}), while it's there, names the message with item [id]. */
    private static boolean noteNames(String id) {
        Object tapped = opening;
        if (tapped == null) return false;
        try {
            for (Field field : tapped.getClass().getFields()) {
                if (field.getType() == String.class && !Modifier.isStatic(field.getModifiers()) && id.equals(field.get(tapped))) {
                    return true;
                }
            }
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels tapped message", failure);
            return false;
        }
    }

    /** Stub: the patch writes this, answering [message]'s sent-by-you flag (is_sent_by_viewer). */
    public static boolean sentByViewer(Object message) {
        return false;
    }

    /** Stub: the patch writes this, answering the user id of [message]'s sender (its user_id), or null. */
    @Nullable
    public static String senderId(Object message) {
        return null;
    }

    /** Stub: the patch writes this, answering the user id of the account [wrapper], a message's wrapper, was made for, or null. */
    @Nullable
    public static String viewerId(Object wrapper) {
        return null;
    }

    /** Stub: the patch writes this, answering [message]'s item id. */
    @Nullable
    public static String itemId(Object message) {
        return null;
    }

    /**
     * Stub: the patch writes this, answering the id of the media [message] shares, its
     * original_media_igid, or null. Left a stub on a build whose messages keep none.
     */
    @Nullable
    public static String sharedMediaId(Object message) {
        return null;
    }

    /** Stub: the patch writes this, answering the reel item of [wrapper], a message's wrapper, or null. */
    @Nullable
    public static Object reel(Object wrapper) {
        return null;
    }

    /** Stub: the patch writes this, answering the media id of [reel], a reel item, or null. */
    @Nullable
    public static String mediaId(Object reel) {
        return null;
    }

    /**
     * Remembers [info], the reply info Instagram just built for one of a chat's messages, the one in
     * [wrapper], so a reel swiped to from that chat gets the reply bar and reactions for its own message
     * (#488). [chat] is the chat's collector, which Instagram runs the chat's messages through as the
     * chat loads, before any tap, and the opener runs again only one of its ways in (#658), so the
     * replies are kept chat by chat rather than tap by tap. Instagram keeps only the tapped reel's info
     * and asks for it by position, so past the first reel its bar hid and a reaction quoted the tapped
     * message. Nothing while the chat's reels aren't chained (see {@link #chaining()}), HushGram is
     * paused or the settings aren't ready, and nothing is ever sent. Never throws.
     */
    public static void collected(@Nullable Object info, @Nullable Object wrapper, @Nullable Object chat) {
        try {
            HookStatus.invoked(FamilyNames.CHAT_REELS);
            if (info == null || wrapper == null || chat == null || !Utils.settingsReady() || HushgramPause.isPaused()) return;
            if (!chaining()) return;
            Object reel = reel(wrapper);
            if (reel != null) rememberReply(chat, mediaId(reel), messageOf(info), info);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels reply", failure);
        }
    }

    /** Remembers [info] as the reply info of [message], a message in [chat] holding the reel [media]. */
    static void rememberReply(Object chat, @Nullable String media, @Nullable String message, Object info) {
        if (media == null || message == null || message.isEmpty()) return;
        synchronized (CHATS) {
            Map<String, Map<String, Object>> reels = chatOf(chat).reels;
            Map<String, Object> messages = reels.remove(media);
            if (messages == null) messages = new Kept<>(MESSAGES_KEPT);
            messages.remove(message);
            messages.put(message, info);
            reels.put(media, messages);
        }
    }

    /**
     * [chat]'s remembered replies, new ones when it has none, moved to the end as the chat collected
     * from last. Chats that are gone and the oldest past {@link #CHATS_KEPT} are let go. Guarded by
     * {@link #CHATS}.
     */
    private static ChatReplies chatOf(Object chat) {
        ChatReplies found = null;
        for (int i = CHATS.size() - 1; i >= 0; i--) {
            Object held = CHATS.get(i).chat.get();
            if (held != null && held != chat) continue;
            ChatReplies replies = CHATS.remove(i);
            if (held != null) found = replies;
        }
        if (found == null) found = new ChatReplies(chat);
        CHATS.add(found);
        while (CHATS.size() > CHATS_KEPT) CHATS.remove(0);
        return found;
    }

    /**
     * The reply info for the reel at [position] of [adapter], a viewer's adapter, when the reply bar
     * updates for that page: [instagram], Instagram's own, or the info of the reel's own message in the
     * chat (see {@link #reply(String, String)}). [instagram] for any viewer but a chat's ([config] is its
     * ClipsViewerConfig, see {@link #viewsChat(Object)}), while the chat's reels aren't chained, while
     * HushGram is paused, before the settings are ready and on any failure. Never throws.
     */
    @Nullable
    public static Object replyTo(@Nullable Object instagram, @Nullable Object config, @Nullable Object adapter, int position) {
        try {
            HookStatus.invoked(FamilyNames.CHAT_REELS);
            if (adapter == null || position < 0 || !replies(config)) return instagram;
            if (position >= count(adapter)) return instagram;
            Object own = ownReply(instagram, item(adapter, position));
            if (own == null) return instagram;
            HookStatus.counted(FamilyNames.CHAT_REELS, "reply bar given a swiped reel's message");
            return own;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels reply bar", failure);
            return instagram;
        }
    }

    /**
     * The reply info a reply typed or a reaction sent on [item], the reel on screen, quotes:
     * [instagram], Instagram's own, or the info of the reel's own message in the chat (see
     * {@link #reply(String, String)}). [instagram] for any viewer but a chat's ([config] is its
     * ClipsViewerConfig, see {@link #viewsChat(Object)}), while the chat's reels aren't chained, while
     * HushGram is paused, before the settings are ready and on any failure. Never throws.
     */
    @Nullable
    public static Object replyInfo(@Nullable Object instagram, @Nullable Object config, @Nullable Object item) {
        try {
            HookStatus.invoked(FamilyNames.CHAT_REELS);
            if (!replies(config)) return instagram;
            Object own = ownReply(instagram, item);
            if (own == null) return instagram;
            HookStatus.counted(FamilyNames.CHAT_REELS, "reply moved to a swiped reel's message");
            return own;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels reply", failure);
            return instagram;
        }
    }

    /** Whether a viewer whose ClipsViewerConfig is [config] gets its reels' own messages on the reply bar. */
    static boolean replies(@Nullable Object config) {
        return viewsChat(config) && Utils.settingsReady() && !HushgramPause.isPaused() && chaining();
    }

    /**
     * Whether a chat's reels are chained, so a reel swiped to needs its own message on the reply bar:
     * the switch is on, or Instagram's own chat reels test said yes, which chains them with the switch
     * off and has the same wrong-message reply bar (#662). A shared comment's viewer isn't chained by the
     * switch, so it keeps Instagram's own answer there too.
     */
    static boolean chaining() {
        return instagramChains || (Settings.SWIPE_CHAT_REELS.get() && !onACommentsViewer());
    }

    /**
     * The info of [item]'s own message in the chat in place of [instagram], or null to keep Instagram's:
     * the one remembered as the chat loaded (see {@link #reply(String, String)}), or else the one built
     * from the message the reel itself carries ({@link #carried(String, Object, Function)}). A reel paged
     * in past the chat's loaded messages has none remembered, and Instagram's own lookup misses it too,
     * so its quick reactions did nothing (#804).
     */
    @Nullable
    private static Object ownReply(@Nullable Object instagram, @Nullable Object item) {
        if (item == null) return null;
        String quoted = instagram == null ? null : messageOf(instagram);
        String media = mediaId(item);
        Object remembered = reply(media, quoted);
        if (remembered != null || remembers(media, quoted)) return remembered;
        return carried(quoted, ownMessage(item), ChatReels::messageOf);
    }

    /**
     * [built], the reply info for the message a reel carries, in place of Instagram's quoting [quoted],
     * or null to keep Instagram's: when nothing was built, it names no message, or it names the one
     * Instagram already quotes. [messages] reads an info's message.
     */
    @Nullable
    static Object carried(@Nullable String quoted, @Nullable Object built, Function<Object, String> messages) {
        if (built == null) return null;
        String own = messages.apply(built);
        if (own == null || own.isEmpty() || own.equals(quoted)) return null;
        HookStatus.counted(FamilyNames.CHAT_REELS, CARRIED);
        if (!carriedLogged) {
            carriedLogged = true;
            Logger.printDebug(() -> "Chat reels: a swiped reel's reply bar answers the message the reel came with");
        }
        return built;
    }

    /** Whether the viewer's chat remembers [quoted], Instagram's message, as one of the reel [media]'s own. */
    static boolean remembers(@Nullable String media, @Nullable String quoted) {
        if (media == null || quoted == null) return false;
        synchronized (CHATS) {
            ChatReplies chat = viewersChat(quoted);
            Map<String, Object> messages = chat == null ? null : chat.reels.get(media);
            return messages != null && messages.containsKey(quoted);
        }
    }

    /**
     * The reply info of a message holding the reel [media] in the viewer's chat (see
     * {@link #viewersChat(String)}), the one remembered last, or null to keep Instagram's: when the chat
     * has none, or when [instagram], the message Instagram's info quotes, is one of them already.
     */
    @Nullable
    static Object reply(@Nullable String media, @Nullable String instagram) {
        if (media == null) return null;
        synchronized (CHATS) {
            ChatReplies chat = viewersChat(instagram);
            Map<String, Object> messages = chat == null ? null : chat.reels.get(media);
            if (messages == null || messages.isEmpty()) return null;
            if (instagram != null && messages.containsKey(instagram)) return null;
            Object last = null;
            for (Object info : messages.values()) last = info;
            return last;
        }
    }

    /**
     * The chat the last tap's viewer answers from: the one holding [instagram], the message Instagram's
     * own info quotes, which then stands for the rest of that tap, or else the one that stood earlier in
     * the tap, or else the chat collected from last. Null with no chat remembered. Guarded by
     * {@link #CHATS}.
     */
    @Nullable
    private static ChatReplies viewersChat(@Nullable String instagram) {
        int tap = taps;
        if (instagram != null) {
            for (int i = CHATS.size() - 1; i >= 0; i--) {
                ChatReplies chat = CHATS.get(i);
                if (!chat.holds(instagram)) continue;
                viewerChat = chat;
                viewerTap = tap;
                return chat;
            }
        }
        ChatReplies named = viewerChat;
        if (named != null && viewerTap == tap && CHATS.contains(named)) return named;
        return CHATS.isEmpty() ? null : CHATS.get(CHATS.size() - 1);
    }

    /**
     * The collector of the chat the last tap's viewer answers from (see {@link #viewersChat(String)}),
     * for {@link ChatReelsNotice}, or null with no chat remembered.
     */
    @Nullable
    static Object viewersChat() {
        synchronized (CHATS) {
            ChatReplies chat = viewersChat(null);
            return chat == null ? null : chat.chat.get();
        }
    }

    /** Forgets every remembered reply, for tests. */
    static void forgetReplies() {
        synchronized (CHATS) {
            CHATS.clear();
            viewerChat = null;
            viewerTap = -1;
        }
    }

    /** One chat's reply infos, by the reel's media id and then the message, oldest first, with the chat's collector held weakly. */
    private static final class ChatReplies {
        final WeakReference<Object> chat;
        final Map<String, Map<String, Object>> reels = new Kept<>(REPLIES_KEPT);

        ChatReplies(Object chat) {
            this.chat = new WeakReference<>(chat);
        }

        /** Whether [message] is one of this chat's remembered messages. */
        boolean holds(String message) {
            for (Map<String, Object> messages : reels.values()) {
                if (messages.containsKey(message)) return true;
            }
            return false;
        }
    }

    /** Counts a tap on media in a chat that goes on to open, for tests and {@link #open(Object, View)}. */
    static void tapped() {
        taps++;
    }

    /**
     * Stub: the patch writes this, answering the reply info for the message [item], a reel the viewer
     * holds, came with in the chat, built from the message id, sender and time the reel carries as
     * Instagram's Reels data source builds it, or null when it carries none (#804).
     */
    @Nullable
    public static Object ownMessage(Object item) {
        return null;
    }

    /** Stub: the patch writes this, answering the message [info], a reply info, quotes. */
    @Nullable
    public static String messageOf(Object info) {
        return null;
    }

    /** Stub: the patch writes this, answering how many reels [adapter], a viewer's adapter, holds. */
    public static int count(Object adapter) {
        return 0;
    }

    /** Stub: the patch writes this, answering the reel item at [position] of [adapter], a viewer's adapter, or null. */
    @Nullable
    public static Object item(Object adapter, int position) {
        return null;
    }

    /** A map dropping its eldest entry past [limit] entries. */
    private static final class Kept<V> extends LinkedHashMap<String, V> {
        private final int limit;

        Kept(int limit) {
            this.limit = limit;
        }

        @Override protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
            return size() > limit;
        }
    }

    /**
     * Whether the viewer skips putting in one of Instagram's cached reels: yes while the switch is on
     * and [config], the viewer's ClipsViewerConfig, is a chat's ({@link #viewsChat(Object)}). No for
     * any other viewer, and while the switch is off, HushGram is paused or the settings aren't ready.
     * Never throws.
     */
    public static boolean stopCached(Object config) {
        return viewsChat(config) && stop();
    }

    /**
     * Whether a reel opened from a chat that has a Blend goes through the chat's other shared reels
     * before the Blend's (#804). Instagram's viewer otherwise pages only the Blend's reels for such a
     * chat. Yes while the switch is on, for a chat's viewer ({@link #isChat(Object, String)}), opened
     * from [source], its ClipsViewerSource, holding the chat with the id [thread]. No while HushGram is
     * paused, the settings aren't ready, or a shared comment's tap opened the viewer, which keeps
     * Instagram's own answer. Never throws.
     */
    public static boolean blendAfterChat(@Nullable Object source, @Nullable String thread) {
        try {
            HookStatus.invoked(FamilyNames.CHAT_REELS);
            if (!isChat(source, thread)) return false;
            if (!Utils.settingsReady() || HushgramPause.isPaused()) return false;
            if (!Settings.SWIPE_CHAT_REELS.get() || onACommentsViewer()) return false;
            HookStatus.counted(FamilyNames.CHAT_REELS, "chat's reels before its Blend");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels before a Blend", failure);
            return false;
        }
    }

    /** Whether [config], a Reels viewer's ClipsViewerConfig, is a chat's ({@link ViewerChat#holdsChat(Object, String)}). Never throws. */
    static boolean viewsChat(@Nullable Object config) {
        return ViewerChat.holdsChat(config, FamilyNames.CHAT_REELS);
    }

    /** Whether a viewer opened from [source] holding the chat with the id [thread] is that chat's ({@link ViewerChat#isChat(Object, String)}). */
    static boolean isChat(@Nullable Object source, @Nullable String thread) {
        return ViewerChat.isChat(source, thread);
    }

    /**
     * Whether a Reels viewer Instagram lets load fresh reels at a pull down still may: no while
     * {@link #stopCached(Object)} is yes for [config], the viewer's ClipsViewerConfig, since the fresh
     * reels are suggested ones and they'd take the chat's place (#390). Yes for any other viewer, and
     * while the switch is off, HushGram is paused or the settings aren't ready. Never throws.
     */
    public static boolean refresh(Object config) {
        return !stopCached(config);
    }

    /**
     * Whether the viewer puts its loading placeholder after the reels it adds: Instagram's [ghost]
     * (nonzero for yes), except no while {@link #stopCached(Object)} is yes for [config], the viewer's
     * ClipsViewerConfig, since nothing would replace it. Never throws.
     */
    public static boolean placeholder(Object config, int ghost) {
        return ghost != 0 && !stopCached(config);
    }

    /**
     * Whether a tap on [message]'s media in a chat goes on to Instagram's open. No for a repeat tap
     * on the same message until the first tap's viewer covers the chat: an activity pauses, the
     * chat's window loses focus or [view], the tapped bubble, leaves it, or {@link #OPENING_MS} pass.
     * Such a tap says the viewer is on its way ({@link #stillOpening}). Yes for any other message,
     * while HushGram is paused, before the settings are ready and on any failure. Never throws.
     */
    public static boolean open(@Nullable Object message, @Nullable View view) {
        try {
            HookStatus.invoked(FamilyNames.CHAT_REELS);
            if (message == null || !Utils.settingsReady() || HushgramPause.isPaused()) return true;
            long now = SystemClock.uptimeMillis();
            if (message.equals(opening) && now - openedAt < OPENING_MS) {
                HookStatus.counted(FamilyNames.CHAT_REELS, "repeat tap on a chat's media");
                stillOpening(now);
                return false;
            }
            opening = message;
            openedAt = now;
            notedAt = -OPENING_NOTE_MS;
            tapped();
            ChatReelsNotice.opened(view);
            watch(message, view);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat media tap", failure);
            return true;
        }
    }

    /**
     * Says the first tap's viewer is on its way, on a repeat tap that waits for it (#1125). Instagram can take
     * seconds to fetch media shared in a chat and shows nothing meanwhile, so the first tap looked lost and the
     * next one seemed to be what opened it. At most once every {@link #OPENING_NOTE_MS}, so a quick run of taps
     * shows one note.
     */
    private static void stillOpening(long now) {
        if (now - notedAt < OPENING_NOTE_MS) return;
        notedAt = now;
        HookStatus.counted(FamilyNames.CHAT_REELS, COUNT_STILL_OPENING);
        Utils.showToastShort(L10n.t("Opening..."));
    }

    /**
     * Whether a tap on media shared in a chat goes on to open it, handed [wrapper], the tapped message's
     * wrapper, once Instagram has looked it up (#810). No for a reel while "Don't open reels from chats"
     * is on, as {@link #isReel(String, String)} reads it from {@link #sharedProduct(Object)} and
     * {@link #shareLink(Object)}, with a short note that reels from chats are off. Yes for anything else,
     * with the switch off, while HushGram is paused, before the settings are ready, for a missing wrapper
     * and on any failure. A message that goes on to open is noted as the one tapped
     * ({@link #opened(Object, Function)}). Never throws.
     */
    public static boolean mayOpen(@Nullable Object wrapper) {
        boolean open = mayOpen(wrapper, ChatReels::sharedProduct, ChatReels::shareLink);
        opened(open ? wrapper : null, ChatReels::openedMessage);
        return open;
    }

    /**
     * Notes the message in [wrapper], read through [messages], which the chat's opener goes on to open,
     * as the one tapped ({@link #isTapped(String)}) until the next tap, and takes its reel off the ones
     * you sent while "Only received reels" applies, so the chain and the viewer's pages keep it. The
     * tap's own note ({@link #open(Object, View)}) goes once the bubble leaves the chat's window or an
     * activity pauses, and Instagram can run its opener after that, once the media is fetched, so it
     * found no tapped message, left a reel you'd sent out and opened an empty viewer (#979). The opener
     * looks the tapped message up in the chain after this, which asks the chain's filter
     * ({@link #inChain(Object, Object)}). The tapped reel's media pks are kept for the chain's and the
     * viewer's lines ({@link #chainLooked(List, List)}). The previous tap's reel goes back on the ones
     * you sent; a null [wrapper] only does that. Never throws.
     */
    static void opened(@Nullable Object wrapper, Function<Object, Object> messages) {
        try {
            Tapped before = lastTapped;
            lastTapped = null;
            putBack(before);
            if (wrapper == null || !Utils.settingsReady() || HushgramPause.isPaused()) return;
            Object message = messages.apply(wrapper);
            if (message == null) return;
            String id = itemId(message);
            List<String> pks = mediaPks(message, wrapper);
            if (!onlyReceived()) {
                lastTapped = new Tapped(id, pks, Collections.emptyList());
                return;
            }
            boolean sent = isViewers(message, wrapper);
            List<String> back = new ArrayList<>(2);
            for (String pk : pks) {
                boolean was;
                synchronized (SENT) {
                    was = SENT.remove(pk) != null;
                }
                if (was || sent) back.add(pk);
            }
            lastTapped = new Tapped(id, pks, back);
            if (!sent) return;
            HookStatus.counted(FamilyNames.CHAT_REELS, TAPPED_SENT);
            String note = opening == null ? "gone" : id != null && noteNames(id) ? "naming it" : "naming another message";
            int media = back.size();
            Logger.printDebug(() -> "Chat reels: the reel you tapped is one you sent (item " + id + ", " + media
                + " media ids), so its viewer keeps it; the tap's own note was " + note);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels opened message", failure);
        }
    }

    /** Puts [tapped]'s reel back on the ones you sent, once the next tap comes. */
    private static void putBack(@Nullable Tapped tapped) {
        if (tapped == null || tapped.back.isEmpty()) return;
        synchronized (SENT) {
            for (String pk : tapped.back) SENT.put(pk, Boolean.TRUE);
        }
    }

    /**
     * The media pks of the reel [message] shares, read from the media it shares and from [wrapper]'s
     * reel, each once. As many as could be read when one read fails.
     */
    private static List<String> mediaPks(Object message, Object wrapper) {
        List<String> pks = new ArrayList<>(2);
        try {
            addPk(pks, sharedMediaId(message));
            Object reel = reel(wrapper);
            addPk(pks, reel == null ? null : mediaId(reel));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels tapped media", failure);
        }
        return pks;
    }

    /** Adds [media]'s pk to [pks] when it has one that isn't there yet. */
    private static void addPk(List<String> pks, @Nullable String media) {
        if (media == null || media.isEmpty()) return;
        String pk = pkOf(media);
        if (!pks.contains(pk)) pks.add(pk);
    }

    /**
     * A message the chat's opener went on to open: its item id, its reel's media pks, the ones of them
     * taken off the reels you sent for it, how often the chain was looked up since, and how many reels
     * the viewer was handed when it asked for the chat's chain since, or -1 while it hasn't asked.
     */
    static final class Tapped {
        @Nullable final String id;
        final List<String> pks;
        final List<String> back;
        volatile int looks;
        volatile int asked = -1;

        Tapped(@Nullable String id, List<String> pks, List<String> back) {
            this.id = id;
            this.pks = pks;
            this.back = back;
        }
    }

    /**
     * Logs, with debug logging on, a lookup of the chat's chain of reels: [entries], the chat's list of
     * the messages Instagram registered for it, and [reels], the reels the lookup handed out. Says how
     * many reel messages the list holds, how many of them you sent were left out
     * ({@link #inChain(Object, Object)}), how many reels were handed out and where the tapped one is.
     * Counts and positions only. Never throws.
     */
    public static void chainLooked(@Nullable List<?> reels, @Nullable List<?> entries) {
        try {
            HookStatus.invoked(FamilyNames.CHAT_REELS);
            if (reels == null || entries == null || !Utils.settingsReady() || HushgramPause.isPaused()) return;
            Tapped tapped = lastTapped;
            int look = tapped == null ? 0 : ++tapped.looks;
            Logger.printDebug(() -> chainLine(reels, entries, tapped, look, ChatReels::chainMessage, ChatReels::mediaId));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reels chain lookup", failure);
        }
    }

    /**
     * {@link #chainLooked(List, List)}'s line for [reels] and [entries], with [tapped] the last tap and
     * [look] the lookups since it, reading each entry's message with [messages] and each reel's media
     * id with [ids]. Never throws.
     */
    static String chainLine(List<?> reels, List<?> entries, @Nullable Tapped tapped, int look,
                            Function<Object, Object> messages, Function<Object, String> ids) {
        try {
            int total = entries.size();
            int out = 0;
            boolean listed = false;
            String tappedId = tapped == null ? null : tapped.id;
            for (Object entry : entries) {
                Object message = entry == null ? null : messages.apply(entry);
                String id = message == null ? null : itemId(message);
                if (isLeftOut(id)) out++;
                if (id != null && id.equals(tappedId)) listed = true;
            }
            int given = reels.size();
            int others = Math.max(0, total - out - given);
            String where = tappedIn(reels, tapped, ids);
            return "Chat reels: chain lookup " + (tapped == null ? "with no tap noted" : look + " since the tap") + ": "
                + total + " reel messages in the chat's list, " + out + " you sent left out, " + given
                + " handed out, " + others + " others not handed out, the tapped reel " + where
                + (tapped == null ? "" : listed ? " (its message is in the list)" : " (its message isn't in the list)");
        } catch (Throwable failure) {
            return "Chat reels: chain lookup with an unreadable list";
        }
    }

    /** Stub: the patch writes this, answering the message [entry], an entry of the chat's list of reel messages, holds. */
    @Nullable
    public static Object chainMessage(Object entry) {
        return null;
    }

    /** Stub: the patch writes this, answering the message [wrapper], a message's wrapper the chat's opener looked up, holds, or null. */
    @Nullable
    public static Object openedMessage(Object wrapper) {
        return null;
    }

    /** {@link #mayOpen(Object)}, reading the share's product type name with [products] and its link with [links]. */
    static boolean mayOpen(@Nullable Object wrapper, Function<Object, String> products, Function<Object, String> links) {
        try {
            HookStatus.invoked(FamilyNames.CHAT_REELS);
            if (wrapper == null || !Utils.settingsReady() || HushgramPause.isPaused() || !Settings.BLOCK_CHAT_REELS.get()) {
                return true;
            }
            if (!isReel(products.apply(wrapper), links.apply(wrapper))) return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_REELS, "chat reel open", failure);
            return true;
        }
        covered();
        HookStatus.counted(FamilyNames.CHAT_REELS, "reel from a chat kept closed");
        Utils.showToastShort(L10n.t("Reels from chats are off"));
        return false;
    }

    /**
     * Whether a share in a chat is a reel, the way Instagram's own opener tells: [product], the shared
     * media's product type name, is a reel's, or with no media, [link], the address of the share's first
     * card, starts its path with reel or reels.
     */
    static boolean isReel(@Nullable String product, @Nullable String link) {
        if (product != null) return REEL_PRODUCT.equals(product);
        if (link == null || link.isEmpty()) return false;
        List<String> path = Uri.parse(link).getPathSegments();
        if (path == null || path.isEmpty()) return false;
        String first = path.get(0);
        return "reel".equals(first) || "reels".equals(first);
    }

    /** Stub: the patch writes this, answering the product type name of the media shared in [wrapper], a message's wrapper, or null. */
    @Nullable
    public static String sharedProduct(Object wrapper) {
        return null;
    }

    /** Stub: the patch writes this, answering the link of the first share card in [wrapper]'s message, or null. */
    @Nullable
    public static String shareLink(Object wrapper) {
        return null;
    }

    /** The viewer covers the chat, or the chat is gone, so the next tap opens again. */
    static void covered() {
        opening = null;
    }

    private static void watch(Object message, @Nullable View view) {
        watchActivities();
        if (view == null) return;
        Cover cover = new Cover(message, view);
        view.addOnAttachStateChangeListener(cover);
        view.getViewTreeObserver().addOnWindowFocusChangeListener(cover);
    }

    /** Registers {@link Watcher} on the application once. */
    private static void watchActivities() {
        Context context = Utils.getContext();
        Context app = context == null ? null : context.getApplicationContext();
        if (app instanceof Application && app != watched) {
            ((Application) app).registerActivityLifecycleCallbacks(new Watcher());
            watched = (Application) app;
        }
    }

    /** Clears [message]'s open once its bubble's window loses focus or the bubble leaves it, then stops listening. */
    private static final class Cover implements View.OnAttachStateChangeListener, ViewTreeObserver.OnWindowFocusChangeListener {
        private final Object message;
        private final View view;

        Cover(Object message, View view) {
            this.message = message;
            this.view = view;
        }

        @Override public void onWindowFocusChanged(boolean hasFocus) {
            if (!hasFocus) done();
        }

        @Override public void onViewDetachedFromWindow(@NonNull View v) {
            done();
        }

        @Override public void onViewAttachedToWindow(@NonNull View v) { }

        private void done() {
            try {
                if (opening == message) covered();
                view.removeOnAttachStateChangeListener(this);
                ViewTreeObserver observer = view.getViewTreeObserver();
                if (observer.isAlive()) observer.removeOnWindowFocusChangeListener(this);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.CHAT_REELS, "chat media tap cover", failure);
            }
        }
    }

    /**
     * Clears a tap's open when any activity pauses. The replies stay: Instagram goes through a chat's
     * messages once as it loads, so a viewer closing and the next tap in the same chat still need them.
     * Also keeps which activity is on top, and takes the first one created after a shared comment's
     * tap as the viewer it opened, until that one goes (#662).
     */
    private static final class Watcher implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityPaused(@NonNull Activity activity) {
            covered();
        }

        @Override public void onActivityResumed(@NonNull Activity activity) {
            top = new WeakReference<>(activity);
        }

        @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) {
            try {
                top = new WeakReference<>(activity);
                if (!commentPending()) return;
                commentAt = NO_COMMENT;
                commentViewer = new WeakReference<>(activity);
                Logger.printDebug(() -> "Chat reels: a shared comment's viewer opened, it shows the comment's reel without the chat's");
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.CHAT_REELS, "shared comment viewer", failure);
            }
        }

        @Override public void onActivityDestroyed(@NonNull Activity activity) {
            WeakReference<Activity> viewer = commentViewer;
            if (viewer != null && viewer.get() == activity) commentViewer = null;
            WeakReference<Activity> onTop = top;
            if (onTop != null && onTop.get() == activity) top = null;
        }

        @Override public void onActivityStarted(@NonNull Activity activity) { }
        @Override public void onActivityStopped(@NonNull Activity activity) { }
        @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle state) { }
    }
}
