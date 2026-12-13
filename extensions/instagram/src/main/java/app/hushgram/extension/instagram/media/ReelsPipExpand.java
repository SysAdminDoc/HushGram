/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import android.app.Activity;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Keeps a reel playing as Instagram's picture in picture window for reels opens full screen again
 * (#1089).
 *
 * <p>The window is Instagram's own: its content, ClipsPiPFragment, plays the reel on a player of its
 * own, while the Reels viewer behind it keeps the player Instagram paused as the window opened. When
 * the window goes, on its expand arrow or its close, Instagram releases the window's player with
 * {@link #EXIT_REASON} and shows the viewer again, its reel still paused. The "Keep playing in the
 * background" release hook hands every release to {@link #releasing}. With the switch on and the
 * window's video playing right then, the reel behind it, the newest player that started before the
 * window's and wasn't let go since, plays again once Instagram's screen is back full screen, checked
 * a few times in the first {@link #LAST_CHECK_MS} while Instagram settles.
 *
 * <p>A video paused in the window, from its Pause button or for another app's sound, stays paused,
 * and so does the reel when you pause it yourself in the first moments back ({@link #paused}).
 * Instagram 458 plays the reel on by itself after Expand, paused in the window or not: its viewer
 * lets its player go as the window opens and starts one again once full screen, so no reel waits
 * behind the window ({@link #COUNT_NONE}). With the window's video paused, whatever plays once the
 * screen is full screen again is paused at the same checks ({@link #stayPaused}). A
 * window closed with its X never comes back full screen, so nothing plays then. After the window's
 * Previous or Next went to another reel ({@link #moved}), Instagram scrolls the viewer to it, and the
 * player behind is the old reel's, so nothing plays either.
 *
 * <p>Every hook runs on the main thread and never throws into Instagram.
 */
public final class ReelsPipExpand {
    /** The reason Instagram's window releases its player with as it goes. */
    static final String EXIT_REASON = "PIP_EXIT_REQUESTED";
    /** When the reel behind the window is looked at after the window's release, in ms. */
    static final long[] CHECKS_MS = {400, 1_000, 2_000};
    static final long LAST_CHECK_MS = CHECKS_MS[CHECKS_MS.length - 1];
    /** A pause of the window's own video this soon before its release is Instagram's, on the way out. */
    static final long PAUSE_ON_EXIT_MS = 1_000;
    static final String HOOK = "reels window expand";
    static final String COUNT_PLAYED = "reels played on as the window opened full screen";
    static final String COUNT_NONE = "no reel behind the window to play on";
    static final String COUNT_KEPT_PAUSED = "reels kept paused as the window opened full screen";

    private static final Object LOCK = new Object();
    /** The reel behind the window, waiting to play on, and which expand it's for. */
    @Nullable
    private static WeakReference<Object> behind;
    private static int expand;
    /** Whether the window's video was paused as it went, so what plays once full screen is paused. */
    private static boolean keepPaused;
    /** Whether the window went to another reel or page since it opened. */
    private static boolean moved;
    /** Players Instagram let go since they last started. */
    private static final Set<Object> released = Collections.newSetFromMap(new WeakHashMap<>());
    /** The last pause asked of any player: which, why and when. */
    @Nullable
    private static WeakReference<Object> lastPaused;
    @Nullable
    private static String lastPauseReason;
    private static long lastPauseAt;

    private ReelsPipExpand() {
    }

    // ---- From BackgroundPlay's and ReelsPipStills' hooks ----

    /** From {@link BackgroundPlay#started}: a player that starts is in use again. */
    static void started(Object player) {
        synchronized (LOCK) {
            released.remove(player);
        }
    }

    /**
     * From {@link BackgroundPlay#hold}, at the top of each pause and stop, with Instagram's reason.
     * The reel waiting to play on that you pause yourself stays paused.
     */
    static void paused(Object player, @Nullable String reason) {
        try {
            if (player == null) return;
            synchronized (LOCK) {
                lastPaused = new WeakReference<>(player);
                lastPauseReason = reason;
                lastPauseAt = SystemClock.uptimeMillis();
                if (behind == null || behind.get() != player || !yours(reason)) return;
                behind = null;
            }
            Logger.printDebug(() -> "ReelsPipExpand: you paused the reel, it stays paused (" + reason + ")");
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
        }
    }

    /**
     * From {@link BackgroundPlay#releasing}, at the top of each release, with Instagram's reason.
     * The window's own release, while its video plays, picks the reel behind it to play on.
     */
    static void releasing(Object player, @Nullable String reason) {
        try {
            if (player == null) return;
            boolean wasMoved;
            int which;
            synchronized (LOCK) {
                released.add(player);
                if (behind != null && behind.get() == player) behind = null;
                if (!EXIT_REASON.equalsIgnoreCase(reason)) return;
                wasMoved = moved;
                moved = false;
                behind = null;
                keepPaused = false;
                which = ++expand;
            }
            if (!on()) return;
            HookStatus.invoked(FamilyNames.BACKGROUND_PLAY);
            if (!windowPlaying(player)) {
                synchronized (LOCK) {
                    if (which != expand) return;
                    keepPaused = true;
                }
                Logger.printDebug(() -> "ReelsPipExpand: the window's video was paused, the reel stays paused");
                for (int i = 0; i < CHECKS_MS.length; i++) {
                    boolean last = i == CHECKS_MS.length - 1;
                    Utils.runOnMainThreadDelayed(() -> stayPaused(which, last), CHECKS_MS[i]);
                }
                return;
            }
            if (wasMoved) {
                Logger.printDebug(() -> "ReelsPipExpand: the window went to another reel, Instagram shows that one");
                return;
            }
            Object reel = null;
            List<Object> recent = BackgroundPlay.recentPlayers();
            synchronized (LOCK) {
                for (Object candidate : recent) {
                    if (candidate == player || released.contains(candidate)) continue;
                    reel = candidate;
                    break;
                }
                if (reel == null) {
                    HookStatus.counted(FamilyNames.BACKGROUND_PLAY, COUNT_NONE);
                    return;
                }
                if (which != expand) return;
                behind = new WeakReference<>(reel);
            }
            for (int i = 0; i < CHECKS_MS.length; i++) {
                boolean last = i == CHECKS_MS.length - 1;
                Utils.runOnMainThreadDelayed(() -> check(which, last), CHECKS_MS[i]);
            }
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
        }
    }

    /** From {@link BackgroundPlay#paused}: a screen went into picture in picture, a new window. */
    static void windowOpened() {
        synchronized (LOCK) {
            moved = false;
            behind = null;
            keepPaused = false;
            expand++;
        }
    }

    /** From {@link ReelsPipStills#skip}: the window's Previous or Next was tapped. */
    static void moved() {
        synchronized (LOCK) {
            moved = true;
        }
    }

    // ---- The reel behind ----

    /** Plays the reel behind the window, once Instagram's screen shows full screen and nothing else plays. */
    private static void check(int which, boolean last) {
        try {
            Object reel;
            synchronized (LOCK) {
                if (which != expand || behind == null) return;
                reel = behind.get();
                if (reel == null || released.contains(reel)) {
                    behind = null;
                    return;
                }
                if (last) behind = null;
            }
            if (!on()) return;
            Activity screen = BackgroundPlay.resumedNow();
            if (screen == null || inPictureInPicture(screen)) {
                if (last) Logger.printDebug(() -> "ReelsPipExpand: Instagram didn't come back full screen");
                return;
            }
            if (BackgroundPlay.playingNow(reel)) return;
            for (Object other : BackgroundPlay.recentPlayers()) {
                if (other != reel && BackgroundPlay.playingNow(other)) {
                    synchronized (LOCK) {
                        if (which == expand) behind = null;
                    }
                    Logger.printDebug(() -> "ReelsPipExpand: another video plays, the reel stays as it is");
                    return;
                }
            }
            BackgroundPlay.playAgain(reel);
            HookStatus.counted(FamilyNames.BACKGROUND_PLAY, COUNT_PLAYED);
            Logger.printInfo(() -> "ReelsPipExpand: played the reel on as the window opened full screen");
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
        }
    }

    /**
     * After a window paused as it went: pauses what Instagram plays on once its screen shows full
     * screen again, at each check, since Instagram 458 starts the viewer's reel by itself.
     */
    private static void stayPaused(int which, boolean last) {
        try {
            synchronized (LOCK) {
                if (which != expand || !keepPaused) return;
                if (last) keepPaused = false;
            }
            if (!on()) return;
            Activity screen = BackgroundPlay.resumedNow();
            if (screen == null || inPictureInPicture(screen)) {
                if (last) Logger.printDebug(() -> "ReelsPipExpand: Instagram didn't come back full screen");
                return;
            }
            for (Object player : BackgroundPlay.recentPlayers()) {
                synchronized (LOCK) {
                    if (released.contains(player)) continue;
                }
                if (!BackgroundPlay.playingNow(player)) continue;
                BackgroundPlay.pauseUnderSettings(player);
                HookStatus.counted(FamilyNames.BACKGROUND_PLAY, COUNT_KEPT_PAUSED);
                Logger.printInfo(() -> "ReelsPipExpand: paused the reel Instagram played on, as the window's video was paused");
            }
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
        }
    }

    /**
     * Whether the window's video plays as it goes: it plays now, or Instagram paused it in the moment
     * before, for no reason of yours. Pause in the window shows Play then.
     */
    private static boolean windowPlaying(Object player) {
        if (BackgroundPlay.playingNow(player)) return true;
        if (ReelsPipButtons.showsPlay()) return false;
        synchronized (LOCK) {
            return lastPaused != null && lastPaused.get() == player && !yours(lastPauseReason)
                    && SystemClock.uptimeMillis() - lastPauseAt < PAUSE_ON_EXIT_MS;
        }
    }

    /**
     * Whether a pause is yours, or for something outside Instagram: a tap or a press, another app's
     * sound, or the window tucked to the screen's edge.
     */
    private static boolean yours(@Nullable String reason) {
        if (reason == null) return false;
        String lower = reason.toLowerCase(Locale.ROOT);
        return lower.contains("tap") || lower.contains("press") || lower.contains("focus") || lower.contains("stash");
    }

    private static boolean inPictureInPicture(Activity screen) {
        try {
            return screen.isInPictureInPictureMode();
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean on() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.REELS_PIP_KEEP_PLAYING.get();
    }

    /** Forgets every window, player and pause. For tests. */
    static void resetForTests() {
        synchronized (LOCK) {
            behind = null;
            expand++;
            moved = false;
            keepPaused = false;
            released.clear();
            lastPaused = null;
            lastPauseReason = null;
            lastPauseAt = 0;
        }
    }
}
