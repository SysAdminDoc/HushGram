/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A story ring opens the story (#823): a tap on the picture at the top of a profile with a story ring
 * opens the story whenever Instagram has it, where Instagram sometimes opens the picture instead.
 *
 * <p>Instagram picks what a tap on that picture does from the profile header's state. Before the
 * header has the account's story, which on a slow connection is most of the time, that state says
 * the picture even while the ring shows. Instagram then has a second look in its own store of
 * stories and opens the story it finds there, but only where a server flag allows it. The patch
 * passes that one read of the flag through {@link #storyFirst}, which answers yes while the switch
 * is on. Instagram's own checks stay: with no ring, or no story in the store, the tap opens the
 * picture as before, and a long press is never touched.
 *
 * <p>For an account you don't follow, the store holds the story the ring was drawn from with none
 * of its stories loaded yet, and Instagram calls that empty and opens the picture (#823, again).
 * The patch passes that one check through {@link #nothingLoaded}, which answers no while the switch
 * is on, so the tap opens the story and the viewer loads it, the way it does from the row at the
 * top of Home.
 *
 * <p>A live ring went to the picture too (#823, a third time): Instagram skips the look in its store
 * when the ring's state is LIVE, and the store holds a live under its broadcast, so a look by the
 * account finds nothing. With the switch on, {@link #liveRing} lets a live ring through to the look,
 * and {@link #lookForLive} has the tap ask the store for the account's newest live when the look by
 * account comes back empty. Both only read what Instagram already holds.
 *
 * <p>A picture that turns between the photo and the account's avatar went to the avatar or the
 * picture whenever the avatar showed (#823, a fourth time): Instagram sends a tap on that side to
 * the avatar before any of the above runs. With the switch on and a story or a live behind the ring,
 * {@link #coinSide} hands the tap the photo's side, so it goes on to the story like any other.
 *
 * <p>That picture still opened the picture on either side (#823, a fifth time): its tap keeps the
 * header from the first time Instagram drew the profile, and a redraw before the avatar has loaded
 * doesn't hand it the newer one, so the tap goes on reading the ring as it was before the profile
 * loaded, with no story. Instagram hands every header it builds to {@link #coinBound}, and with the
 * switch on {@link #coinHeader} gives the tap the account's newest one.
 */
public final class ProfileRingTap {
    static final String ROUTE = FamilyNames.PROFILE_PICTURE;

    /** Counted when the switch turned Instagram's no into a look for the story. Fixed text. */
    static final String COUNT_STORY_FIRST = "ring taps that looked for the story";

    /** Counted when the switch opened a story Instagram had found with nothing loaded yet. Fixed text. */
    static final String COUNT_NOT_LOADED = "ring taps that opened a story not loaded yet";

    /** Counted when the switch let a live ring through to the look for the story. Fixed text. */
    static final String COUNT_LIVE_RING = "live rings that looked for the live";

    /** Counted when the store had no story and the switch looked for the account's live instead. Fixed text. */
    static final String COUNT_LOOKED_FOR_LIVE = "ring taps that looked for a live";

    /** Counted when the switch sent a tap on the avatar side of a turning picture on to the story. Fixed text. */
    static final String COUNT_AVATAR_SIDE = "taps on the avatar side that went to the story";

    /** Counted when the switch gave a turning picture's tap the account's newer header. Fixed text. */
    static final String COUNT_NEWER_HEADER = "taps on a turning picture that read the newer header";

    /** What Instagram names a ring's state with no story behind it, and the start of its badge kinds' names. */
    static final String NO_STORY = "NO_REELS";

    /** How many accounts' headers {@link #HEADERS} keeps, the newest used last. */
    static final int HEADERS_KEPT = 16;

    /** The newest header Instagram built for each account, by the account's id, held weakly. */
    private static final Map<String, WeakReference<Object>> HEADERS = new LinkedHashMap<String, WeakReference<Object>>(HEADERS_KEPT, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, WeakReference<Object>> eldest) {
            return size() > HEADERS_KEPT;
        }
    };

    private static volatile boolean logged;

    private ProfileRingTap() {
    }

    /**
     * Injected right after the profile picture tap reads Instagram's flag for opening a stored story
     * first, with its answer as an int (non-zero is yes). Answers true while the switch is on, and
     * Instagram's answer otherwise: before the settings are ready, while paused, or when anything goes
     * wrong. Never throws.
     */
    public static boolean storyFirst(int enabled) {
        try {
            HookStatus.invoked(ROUTE);
            if (enabled != 0) return true;
            if (!Utils.settingsReady() || HushgramPause.isPaused() || !Settings.RING_TAP_OPENS_STORY.get()) return false;
            HookStatus.counted(ROUTE, COUNT_STORY_FIRST);
            if (!logged) {
                logged = true;
                Logger.printDebug(() -> "Profile ring tap: looking for the story before the picture");
            }
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "ring tap", failure);
            return enabled != 0;
        }
    }

    /**
     * Injected right after the profile picture tap asks whether the story it found in Instagram's
     * store has nothing loaded, with that answer as an int (non-zero is yes, and Instagram opens the
     * picture). Answers no while the switch is on, so the story opens and loads, and Instagram's
     * answer otherwise: before the settings are ready, while paused, or when anything goes wrong.
     * Never throws.
     */
    public static boolean nothingLoaded(int empty) {
        try {
            if (empty == 0) return false;
            if (!Utils.settingsReady() || HushgramPause.isPaused() || !Settings.RING_TAP_OPENS_STORY.get()) return true;
            HookStatus.counted(ROUTE, COUNT_NOT_LOADED);
            Logger.printDebug(() -> "Profile ring tap: opening a story not loaded yet");
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "ring tap", failure);
            return empty != 0;
        }
    }

    /**
     * Injected right before the profile picture tap compares the ring's state with LIVE, where a match
     * opens the picture without a look in the store, with the state and LIVE as Instagram holds them.
     * Answers LIVE, so Instagram's test stands, unless the state is LIVE (the same object, as Instagram
     * compares them) and the switch is on: then null, which no state matches, so the tap goes on to
     * look for the account's live. Never throws.
     */
    public static Integer liveRing(Integer state, Integer live) {
        try {
            if (state == null || state != live) return live;
            if (!Utils.settingsReady() || HushgramPause.isPaused() || !Settings.RING_TAP_OPENS_STORY.get()) return live;
            HookStatus.counted(ROUTE, COUNT_LIVE_RING);
            Logger.printDebug(() -> "Profile ring tap: a live ring looks for the live");
            return null;
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "ring tap", failure);
            return live;
        }
    }

    /**
     * Injected where the profile picture tap found no story for the account in Instagram's store,
     * which holds a live under its broadcast rather than the account. True while the switch is on, and
     * the tap then asks the store for the account's newest live and opens it, or the picture as before
     * when there's none. False before the settings are ready, while paused, or when anything goes
     * wrong. Never throws.
     */
    public static boolean lookForLive() {
        try {
            if (!Utils.settingsReady() || HushgramPause.isPaused() || !Settings.RING_TAP_OPENS_STORY.get()) return false;
            HookStatus.counted(ROUTE, COUNT_LOOKED_FOR_LIVE);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "ring tap", failure);
            return false;
        }
    }

    /**
     * Injected in the tap on a profile picture that turns between the photo and the account's
     * avatar, right before Instagram compares the side showing with the photo's side, with the side
     * showing, the photo's side and the ring's state as Instagram holds them. Instagram sends only the
     * photo's side on to the ring's tap; on the avatar's side it opens the avatar or the picture
     * without a look for the story. Answers the photo's side while the switch is on and the ring has a
     * story or a live behind it, so the tap goes on to the story, and the side showing otherwise:
     * before the settings are ready, while paused, with no story on the ring, or when anything goes
     * wrong. Never throws.
     */
    public static Object coinSide(Object side, Object photo, Object state) {
        try {
            if (side == photo || photo == null || !hasStory(state)) return side;
            if (!Utils.settingsReady() || HushgramPause.isPaused() || !Settings.RING_TAP_OPENS_STORY.get()) return side;
            HookStatus.counted(ROUTE, COUNT_AVATAR_SIDE);
            Logger.printDebug(() -> "Profile ring tap: the avatar side of the picture opens the story");
            return photo;
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "ring tap", failure);
            return side;
        }
    }

    /**
     * Injected right before the profile header's constructor returns, with the account's id (the
     * header ring's) and the header. Keeps the header as that account's newest, for
     * {@link #coinHeader}. Reads nothing else and never throws.
     */
    public static void coinBound(Object id, Object header) {
        try {
            if (!(id instanceof String) || header == null) return;
            synchronized (HEADERS) {
                HEADERS.put((String) id, new WeakReference<>(header));
            }
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "ring tap", failure);
        }
    }

    /**
     * Injected in the tap on a picture that turns between the photo and the account's avatar, right
     * before {@link #coinSide}, with the id of the account on the header the tap holds and that
     * header. The tap holds the header from the first time Instagram drew the profile, which can be
     * from before the profile loaded. Answers the account's newest header while the switch is on and
     * one is kept, so the tap reads the ring as the profile shows it now, and the header it holds
     * otherwise: before the settings are ready, while paused, or when anything goes wrong. Never throws.
     */
    public static Object coinHeader(Object id, Object header) {
        try {
            if (!(id instanceof String) || header == null) return header;
            if (!Utils.settingsReady() || HushgramPause.isPaused() || !Settings.RING_TAP_OPENS_STORY.get()) return header;
            WeakReference<Object> kept;
            synchronized (HEADERS) {
                kept = HEADERS.get(id);
            }
            Object newest = kept == null ? null : kept.get();
            if (newest == null || newest == header || newest.getClass() != header.getClass()) return header;
            HookStatus.counted(ROUTE, COUNT_NEWER_HEADER);
            return newest;
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "ring tap", failure);
            return header;
        }
    }

    /**
     * Whether a ring in this state, one of Instagram's named ring states, has a story or a live behind
     * it: every state but NO_REELS and its badge kinds, which Instagram draws with no ring.
     */
    static boolean hasStory(Object state) {
        return state instanceof Enum && !((Enum<?>) state).name().startsWith(NO_STORY);
    }
}
