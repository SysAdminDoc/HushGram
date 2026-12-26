/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Helper for the "Keep in chat" patch.
 *
 * <p>A photo or video message carries a view mode: "once" (view once), "replayable" (allow replay)
 * or "permanent" (Keep in chat). Instagram reads it to decide whether the message shows in the chat
 * or as a tap-to-view bubble that's gone after you've looked. The patch hands the view mode to
 * {@link #viewMode} as each message's media is read, so while the switch is on the first two read
 * as Keep in chat.
 *
 * <p>That has to leave the ones you sent alone. A view once photo you sent has no picture on your
 * side, so as "permanent" Instagram draws an empty bubble where its own sent bubble belongs (#114).
 * The media is read before the message says who sent it (the order of the keys isn't fixed), so
 * {@link #viewMode} remembers the mode it replaced, and {@link #messageRead} puts it back once the
 * message turns out to be yours. Instagram itself tells a message you sent by its user_id matching
 * the signed-in account and never reads is_sent_by_viewer to draw a chat, and the copy of a view
 * once photo you'd just sent didn't have that flag set, so the flag alone left it kept. The flag
 * still counts when it's there. A message whose sender can't be told is treated as one you
 * received and stays kept in the chat.
 *
 * <p>Some readers parse without an account. One of those goes by the account the other readers
 * have had, but only while they've all had the same one. With two accounts signed in it could be
 * reading for either, and a view once photo one of them sent the other could pass for one you sent
 * on the other's side, so opening it there would use it up. From the second account on, a reader
 * without one can't tell, and the photo stays kept as one you received.
 *
 * <p>Instagram saves its messages to a cache with the view mode they hold, and reads them back the
 * next time the chat opens. {@link #storedViewMode} hands the cache the mode the server sent for a
 * media this class rewrote, so the cache keeps Instagram's own mode and the next read decides again.
 * Without it a "permanent" written there could never be told apart from a real one.
 *
 * <p>A message in Instagram's older raven_media format carries its view mode on the message itself,
 * and Instagram's post-processing makes the photo or video media from it after the message is read.
 * {@link #migrated} gives that media the same answer (#871).
 *
 * <p>The hooks fail open: with the switch off, HushGram paused, the settings not read yet or
 * anything thrown, Instagram gets the view mode the server sent.
 */
public final class KeepInChat {
    /** The step a failed switch read is reported under. */
    static final String SWITCH = "switch read";
    /** The step a failed read of a message's sender is reported under. */
    static final String SENDER = "sent by you";
    /** The step a failed cache write is reported under. */
    static final String SAVE = "cache write";
    /** The step a failed read for a chat's long-press menu is reported under. */
    static final String KEPT = "kept media check";

    /** Counted for each photo or video you sent that got its own view mode back. */
    static final String GAVE_BACK = "gave a photo or video you sent its own bubble";
    /**
     * Counted when a message's sender was read but not the account it was read for: its reader had
     * none, and readers haven't had exactly one account to go by.
     */
    static final String NO_VIEWER = "couldn't tell who's signed in";
    /** Counted each time a kept photo or video went to the cache with the view mode it came with. */
    static final String SAVED = "saved a kept photo or video with its own view mode";
    /**
     * Counted for each kept photo or video given its own view mode back because its link ran out. The
     * two counts tell apart, in a report from a phone, why kept photos went after a restart (#871).
     */
    static final String EXPIRED = "gave a kept photo or video whose link ran out Instagram's own bubble";
    /** Counted for each kept photo or video given its own view mode back because it came with no picture. */
    static final String BLANK = "gave a kept photo or video that came with no picture Instagram's own bubble";
    /** Counted for each photo or video in a reply's quote given the view mode it came with back. */
    static final String QUOTED = "gave a reply's quote of a view once photo or video Instagram's own look";
    /** The step a failed read of a reply's quote is reported under. */
    static final String QUOTE = "reply quote";
    /** Counted for each photo or video kept in the chat that came in Instagram's older raven_media format (#871). */
    static final String OLDER = "kept a photo or video that came in the older format";
    /** The step a failed read of a message made from the older format is reported under. */
    static final String MIGRATED = "older format";

    static final String ONCE = "once";
    static final String REPLAYABLE = "replayable";
    static final String PERMANENT = "permanent";

    /**
     * Each media this class rewrote to "permanent" and the mode it came with, until Instagram drops
     * the media or it turns out to be one you sent. Weak keys, so the cache can still ask for the
     * mode however long Instagram keeps the message. The patch refuses a media class with its own
     * equals or hashCode, so this is a lookup by the object itself.
     */
    private static final Map<Object, String> rewritten = Collections.synchronizedMap(new WeakHashMap<>());

    /** Guards {@link #firstViewer} and {@link #severalViewers}, which change together. */
    private static final Object VIEWERS = new Object();
    /** The id of the account this thread's post-processing of a message is for, from {@link #processing}. */
    private static final ThreadLocal<String> processedFor = new ThreadLocal<>();
    /** The id of the first account a message's reader had in this process, or null before one. */
    private static String firstViewer;
    /** Whether a message's reader has had an account other than {@link #firstViewer}. */
    private static boolean severalViewers;

    private static volatile boolean logged;

    private KeepInChat() {
    }

    /**
     * Called with the view mode of each photo or video message as Instagram reads it, and the media
     * object that's about to hold it. Returns "permanent" for view once and replayable media while
     * the switch is on, and the mode it was given otherwise. Never throws.
     */
    public static String viewMode(String mode, Object media) {
        return viewMode(mode, media, KeepInChat::switchedOn);
    }

    static String viewMode(String mode, Object media, BooleanSupplier on) {
        if (!ONCE.equals(mode) && !REPLAYABLE.equals(mode)) {
            return mode;
        }
        try {
            HookStatus.invoked(FamilyNames.KEEP_IN_CHAT);
            if (!on.getAsBoolean()) {
                return mode;
            }
            if (media != null) {
                rewritten.put(media, mode);
            }
            if (!logged) {
                logged = true;
                Logger.printDebug(() -> "Keep in chat: kept a " + mode + " photo or video in the chat");
            }
            return PERMANENT;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.KEEP_IN_CHAT, SWITCH, t);
            return mode;
        }
    }

    /**
     * Called with a message and the reader parsing it each time one of its photo or video media,
     * its sent-by-you flag or its sender has been read. Once the media and either of the other two
     * are in, the media of a message you sent gets the view mode it came with back. Never throws.
     */
    public static void messageRead(Object message, Object reader) {
        messageRead(message, reader, MESSAGE_STUBS);
    }

    static void messageRead(Object message, Object reader, Message stubs) {
        try {
            if (message == null || rewritten.isEmpty()) {
                return;
            }
            Object visual = stubs.visualMedia(message);
            Object item = stubs.itemMedia(message);
            if (!isRewritten(visual) && !isRewritten(item)) {
                return;
            }
            giveBackIfGone(visual, stubs);
            giveBackIfGone(item, stubs);
            if (!isRewritten(visual) && !isRewritten(item)) {
                return;
            }
            if (!isYours(message, reader, stubs)) {
                return;
            }
            restore(visual, stubs, GAVE_BACK);
            restore(item, stubs, GAVE_BACK);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.KEEP_IN_CHAT, SENDER, t);
        }
    }

    /**
     * A kept [media] whose picture can't load any more gets its own view mode back: its link has run
     * out (Instagram's own check of url_expire_at_secs), or it came with no picture at all. Kept in the
     * chat, Instagram drew such a photo as an empty box that never filled in, after a restart most of
     * all (#1041). Instagram renews the link only when its own view once viewer opens the photo, so
     * keeping the picture would take a request the bubble never makes. Its own bubble says what it is.
     *
     * <p>Nothing of this class outlives the process: after a restart Instagram reads its cache back,
     * which holds the mode the server sent, and this decides again. A kept photo that's gone after a
     * restart went here, or never came back from the server (#871). The debug log says which.
     */
    private static void giveBackIfGone(Object media, Message stubs) {
        if (!isRewritten(media)) return;
        if (stubs.linkExpired(media)) {
            restore(media, stubs, EXPIRED);
            Logger.printDebug(() -> "Keep in chat: a kept photo or video's link ran out, so it shows Instagram's own bubble");
        } else if (stubs.picture(media) == null) {
            restore(media, stubs, BLANK);
            Logger.printDebug(() -> "Keep in chat: a kept photo or video came with no picture, so it shows Instagram's own bubble");
        }
    }

    /**
     * Called with each reply's quote of a message as Instagram reads it. The photo or video it quotes
     * gets the view mode it came with back: kept in the chat, a reply quoting a view once photo showed
     * an empty box that never loaded, since the quote doesn't carry the photo itself (#1041). Instagram's
     * own quote shows it as a view once photo. Answers [quote] itself. Never throws.
     */
    public static Object quoteRead(Object quote) {
        readQuote(quote, MESSAGE_STUBS);
        return quote;
    }

    static void readQuote(Object quote, Message stubs) {
        try {
            if (quote == null || rewritten.isEmpty()) {
                return;
            }
            restore(stubs.quotedMedia(quote, 0), stubs, QUOTED);
            restore(stubs.quotedMedia(quote, 1), stubs, QUOTED);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.KEEP_IN_CHAT, QUOTE, t);
        }
    }

    /**
     * Called as Instagram's post-processing of a message starts, with the account (a UserSession) it
     * processes the message for. {@link #migrated} reads that account later in the same pass, which
     * runs on one thread. Never throws.
     */
    public static void processing(Object session) {
        try {
            processedFor.set(MESSAGE_STUBS.accountId(session));
        } catch (Throwable t) {
            processedFor.remove();
            HookStatus.threw(FamilyNames.KEEP_IN_CHAT, MIGRATED, t);
        }
    }

    /**
     * Called with a message whose photo or video Instagram's post-processing has just made from its
     * older raven_media format. That media takes the message's own view mode and never passes
     * through {@link #viewMode}, so a view once photo that came that way stayed a tap-to-view bubble
     * until the chat was read again (#871). Here it gets the same answer: kept in the chat while the
     * switch is on, unless the message is one you sent, by the check {@link #messageRead} makes with
     * the account {@link #processing} was handed, or its picture can't show. Never throws.
     */
    public static void migrated(Object message) {
        migrated(message, processedFor.get(), MESSAGE_STUBS, KeepInChat::switchedOn);
    }

    static void migrated(Object message, String account, Message stubs, BooleanSupplier on) {
        try {
            if (message == null) {
                return;
            }
            Object media = stubs.visualMedia(message);
            if (media == null || isRewritten(media)) {
                return;
            }
            String mode = stubs.viewModeOf(media);
            if (!ONCE.equals(mode) && !REPLAYABLE.equals(mode)) {
                return;
            }
            if (!on.getAsBoolean() || isYours(message, () -> account, stubs)) {
                return;
            }
            String kept = viewMode(mode, media, on);
            if (!PERMANENT.equals(kept)) {
                return;
            }
            stubs.setViewMode(media, kept);
            HookStatus.counted(FamilyNames.KEEP_IN_CHAT, OLDER);
            giveBackIfGone(media, stubs);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.KEEP_IN_CHAT, MIGRATED, t);
        }
    }

    /**
     * Whether [message] is one the signed-in account sent: its own flag says so, or its sender is
     * the account [reader] is reading for (or, when the reader has no account, the one account
     * readers have had, if they've only had one).
     */
    private static boolean isYours(Object message, Object reader, Message stubs) {
        return isYours(message, () -> stubs.viewerId(reader), stubs);
    }

    /** [isYours] with the signed-in account's id read from [account], asked only once the sender is known. */
    private static boolean isYours(Object message, Supplier<String> account, Message stubs) {
        if (stubs.sentByYou(message)) {
            return true;
        }
        String sender = stubs.senderId(message);
        if (sender == null || sender.isEmpty()) {
            return false;
        }
        String viewer = account.get();
        if (viewer != null && !viewer.isEmpty()) {
            sawViewer(viewer);
        } else {
            viewer = onlyViewer();
        }
        if (viewer == null) {
            HookStatus.counted(FamilyNames.KEEP_IN_CHAT, NO_VIEWER);
            return false;
        }
        return sender.equals(viewer);
    }

    /** Notes [viewer], the account a message's reader had. */
    private static void sawViewer(String viewer) {
        synchronized (VIEWERS) {
            if (firstViewer == null) {
                firstViewer = viewer;
            } else if (!firstViewer.equals(viewer)) {
                severalViewers = true;
            }
        }
    }

    /** The one account readers have had in this process, or null with none or more than one. */
    private static String onlyViewer() {
        synchronized (VIEWERS) {
            return severalViewers ? null : firstViewer;
        }
    }

    /**
     * Called with the view mode a photo or video message's media holds as Instagram writes it to
     * its cache, and the media. Returns the mode the server sent for one this class kept in the
     * chat, and the mode it was given otherwise. Never throws.
     */
    public static String storedViewMode(String mode, Object media) {
        try {
            if (media == null || !PERMANENT.equals(mode)) {
                return mode;
            }
            String original = rewritten.get(media);
            if (original == null) {
                return mode;
            }
            HookStatus.counted(FamilyNames.KEEP_IN_CHAT, SAVED);
            return original;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.KEEP_IN_CHAT, SAVE, t);
            return mode;
        }
    }

    /**
     * Whether [message] holds a photo or video this class turned from view once or replayable to
     * "permanent" in memory, through either of its media. Instagram's own Save goes by
     * "permanent", so a chat's long-press menu asks this before it offers Save, and Save stays off
     * such a message. Never throws: a read that fails answers yes, so Save stays off then too.
     */
    public static boolean keptInChat(Object message) {
        return keptInChat(message, MESSAGE_STUBS);
    }

    static boolean keptInChat(Object message, Message stubs) {
        if (message == null || rewritten.isEmpty()) {
            return false;
        }
        try {
            return keptMedia(stubs.visualMedia(message)) || keptMedia(stubs.itemMedia(message));
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.KEEP_IN_CHAT, KEPT, t);
            return true;
        }
    }

    /**
     * Whether [media], a photo or video message's media, is one this class turned to "permanent"
     * and hasn't given its own view mode back. Never throws.
     */
    public static boolean keptMedia(Object media) {
        return isRewritten(media);
    }

    private static boolean isRewritten(Object media) {
        return media != null && rewritten.containsKey(media);
    }

    private static void restore(Object media, Message stubs, String counted) {
        if (media == null) {
            return;
        }
        String mode = rewritten.remove(media);
        if (mode != null) {
            stubs.setViewMode(media, mode);
            HookStatus.counted(FamilyNames.KEEP_IN_CHAT, counted);
        }
    }

    static void clearRemembered() {
        rewritten.clear();
        processedFor.remove();
        synchronized (VIEWERS) {
            firstViewer = null;
            severalViewers = false;
        }
    }

    private static boolean switchedOn() {
        return Utils.settingsReady() && Settings.KEEP_IN_CHAT.get();
    }

    /** Filled in by the patch: whether [message], one of Instagram's direct messages, says it was sent by the signed-in account. */
    public static boolean sentByYou(Object message) {
        return false;
    }

    /** Filled in by the patch: the user id of [message]'s sender (its user_id), or null. */
    public static String senderId(Object message) {
        return null;
    }

    /** Filled in by the patch: the user id of the account [reader], the reader parsing a message, reads for, or null. */
    public static String viewerId(Object reader) {
        return null;
    }

    /** Filled in by the patch: the photo or video media in [message]'s visual_media, or null. */
    public static Object visualMedia(Object message) {
        return null;
    }

    /** Filled in by the patch: the photo or video media in [message]'s message_item_dict, or null. */
    public static Object itemMedia(Object message) {
        return null;
    }

    /** Filled in by the patch: sets the view mode of [media], a photo or video media. */
    public static void setViewMode(Object media, String mode) {
    }

    /** Filled in by the patch: whether the link to [media]'s picture has run out, by Instagram's own check. */
    public static boolean linkExpired(Object media) {
        return false;
    }

    /** Filled in by the patch: the picture [media], a photo or video media, holds, or null. */
    public static Object picture(Object media) {
        return media;
    }

    /** Filled in by the patch: the first (0) or second (1) photo or video media of [quote], a reply's quote, or null. */
    public static Object quotedMedia(Object quote, int which) {
        return null;
    }

    /** Filled in by the patch: the view mode [media], a photo or video media, holds. */
    public static String viewModeOf(Object media) {
        return null;
    }

    /** Filled in by the patch: the user id of [session], the account Instagram processes a message for, or null. */
    public static String accountId(Object session) {
        return null;
    }

    /** What this class reads from and writes to a message. {@link #MESSAGE_STUBS} is the patch's; tests stand in. */
    interface Message {
        boolean sentByYou(Object message);

        String senderId(Object message);

        String viewerId(Object reader);

        Object visualMedia(Object message);

        Object itemMedia(Object message);

        void setViewMode(Object media, String mode);

        /** Whether [media]'s link has run out. A stand-in without pictures has none that do. */
        default boolean linkExpired(Object media) {
            return false;
        }

        /** [media]'s picture, or null. A stand-in without pictures answers the media itself. */
        default Object picture(Object media) {
            return media;
        }

        /** A reply's quote's photo or video media, the first (0) or second (1). */
        default Object quotedMedia(Object quote, int which) {
            return null;
        }

        /** The view mode [media] holds. */
        default String viewModeOf(Object media) {
            return null;
        }

        /** The user id of [session], the account a message is processed for, or null. */
        default String accountId(Object session) {
            return null;
        }
    }

    private static final Message MESSAGE_STUBS = new Message() {
        @Override
        public boolean sentByYou(Object message) {
            return KeepInChat.sentByYou(message);
        }

        @Override
        public String senderId(Object message) {
            return KeepInChat.senderId(message);
        }

        @Override
        public String viewerId(Object reader) {
            return KeepInChat.viewerId(reader);
        }

        @Override
        public Object visualMedia(Object message) {
            return KeepInChat.visualMedia(message);
        }

        @Override
        public Object itemMedia(Object message) {
            return KeepInChat.itemMedia(message);
        }

        @Override
        public void setViewMode(Object media, String mode) {
            KeepInChat.setViewMode(media, mode);
        }

        @Override
        public boolean linkExpired(Object media) {
            return KeepInChat.linkExpired(media);
        }

        @Override
        public Object picture(Object media) {
            return KeepInChat.picture(media);
        }

        @Override
        public Object quotedMedia(Object quote, int which) {
            return KeepInChat.quotedMedia(quote, which);
        }

        @Override
        public String viewModeOf(Object media) {
            return KeepInChat.viewModeOf(media);
        }

        @Override
        public String accountId(Object session) {
            return KeepInChat.accountId(session);
        }
    };
}
