/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Let the screen sleep when a reel stops" patch (#777, #973).
 *
 * <p>The Reels viewer keeps the screen on for as long as it's open: as it resumes it adds
 * FLAG_KEEP_SCREEN_ON to its activity's window, and it only clears it again as it pauses. On top
 * of that, Instagram's video player takes a screen wake lock of its own while it plays and keeps it
 * for a while after. A reel you paused, one that reached its end with looping off, or one stuck
 * loading keeps the phone awake until you leave. The patch tells {@link #keepAwake} each time the
 * viewer is about to add or clear that flag, {@link #started} each time a video player starts, and
 * makes the player's wake locks through {@link #newWakeLock}. While the viewer wants the screen on
 * and the switch is on, a check every {@link #CHECK_MS} asks each player that started whether it
 * plays, and where it is. One answering "playing" from the same position for {@link #STALL_MS}
 * counts as stopped. When none plays, the flag comes off and the players' screen wake locks are let
 * go of, so the phone's own screen timeout runs from your last touch. The flag goes back on the
 * moment a player plays again, and when the switch goes off. The viewer clearing the flag itself ends the checks, and a paused player's screen lock
 * goes then too, unless a video starts right away.
 *
 * <p>Nothing changes before a player has been seen, so a reel on some player this doesn't know
 * keeps the screen on as before. A wake lock that leaves the screen alone is never touched. Nothing
 * is requested or sent.
 */
public final class ReelScreenSleep {
    /** The step counted each time the flag comes off. */
    static final String STEP = "let the screen sleep";

    /** The step counted each time the flag goes back on for a playing video. */
    static final String WOKE = "kept the screen on again";

    /** The step counted each time a player's own screen wake lock is let go of. */
    static final String LOCK_STEP = "let go of a player's screen lock";

    static final int KEEP_SCREEN_ON = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;

    /** How often the check runs while the viewer wants the screen on, in milliseconds. */
    static final long CHECK_MS = 2_000L;

    /** How soon after a player starts the check runs, once its start has gone through. */
    static final long STARTED_MS = 500L;

    /**
     * How long a player that answers "playing" may keep one position before it counts as stopped.
     * A reel that reaches its end with looping off stops there while its player still answers
     * "playing" (#973), and a reel stuck loading sits the same way.
     */
    static final long STALL_MS = 6_000L;

    /** The wake lock levels that keep the screen on: dim, bright and full. */
    @SuppressWarnings("deprecation")
    private static final int[] SCREEN_LEVELS = {
            PowerManager.SCREEN_DIM_WAKE_LOCK, PowerManager.SCREEN_BRIGHT_WAKE_LOCK, PowerManager.FULL_WAKE_LOCK,
    };

    /** The low bits of a newWakeLock argument that hold the level; the rest are flags. */
    private static final int LEVEL_MASK = 0xffff;

    /** How many times a reference-counted lock is let go of at most, once per time it was taken. */
    private static final int MAX_RELEASES = 8;

    private static final Object LOCK = new Object();

    /** Every player that started lately. Weak, so a player Instagram lets go of goes too. */
    private static final Map<Object, Boolean> players = new WeakHashMap<>();

    /** Each playing player's last position and the uptime it was first seen there. */
    private static final Map<Object, long[]> progress = new WeakHashMap<>();

    /** The screen wake locks the players made. Weak, so a lock Instagram drops goes too. */
    private static final Map<PowerManager.WakeLock, Boolean> screenLocks = new WeakHashMap<>();

    /** The window the viewer wants kept on, or null while it doesn't. */
    @Nullable
    private static volatile WeakReference<Window> awake;

    /** Whether this took the flag off {@link #awake}, so it's ours to give back. */
    private static boolean letGo;

    @Nullable
    private static Handler main;

    private static final Runnable CHECK = ReelScreenSleep::check;

    private static final Runnable LET_GO = ReelScreenSleep::afterTheViewer;

    /** Stands in for {@link #playing} in tests, where no patch fills it. */
    @Nullable
    static Predicate<Object> playingForTests;

    /** Stands in for the switch in tests. */
    @Nullable
    static BooleanSupplier switchForTests;

    /** Stands in for {@link #position} in tests. */
    @Nullable
    static ToIntFunction<Object> positionForTests;

    private ReelScreenSleep() {
    }

    // ---- Stubs the patch fills ----

    /** Whether [player], an IgVideoPlayerImpl, is playing. The patch writes the body; false unpatched. */
    public static boolean playing(Object player) {
        return false;
    }

    /** [player]'s playback position in milliseconds, or -1 when it isn't known. The patch writes the body; -1 unpatched. */
    public static int position(Object player) {
        return -1;
    }

    // ---- Hooks ----

    /**
     * In the Reels viewer's keep-awake helper, right after it gets its activity's window and before
     * it adds or clears FLAG_KEEP_SCREEN_ON on it. [keep] is non-zero when it's about to add it.
     * Never throws.
     */
    public static void keepAwake(@Nullable Window window, int keep) {
        try {
            HookStatus.invoked(FamilyNames.REEL_SCREEN_SLEEP);
            if (window == null) return;
            Handler handler = handler();
            handler.removeCallbacks(CHECK);
            handler.removeCallbacks(LET_GO);
            synchronized (LOCK) {
                // Instagram is about to set the flag itself either way, so nothing is ours to give back.
                letGo = false;
                awake = keep != 0 ? new WeakReference<>(window) : null;
            }
            if (keep != 0) {
                handler.postDelayed(CHECK, CHECK_MS);
            } else if (on()) {
                // With the flag gone, a paused player's screen lock is all that keeps the screen on.
                handler.postDelayed(LET_GO, STARTED_MS);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_SCREEN_SLEEP, "keep awake", failure);
        }
    }

    /** At the top of IgVideoPlayerImpl's playInternal, each time [player] starts playing. Never throws. */
    public static void started(@Nullable Object player) {
        try {
            HookStatus.invoked(FamilyNames.REEL_SCREEN_SLEEP);
            if (player == null) return;
            synchronized (LOCK) {
                players.put(player, Boolean.TRUE);
                progress.remove(player);
            }
            Handler handler = handler();
            // A video starting as the viewer lets go may be taking one of those locks.
            handler.removeCallbacks(LET_GO);
            if (awake == null) return;
            handler.removeCallbacks(CHECK);
            handler.postDelayed(CHECK, STARTED_MS);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_SCREEN_SLEEP, "player start", failure);
        }
    }

    /**
     * In place of PowerManager.newWakeLock where IgVideoPlayerImpl makes its own wake lock, and
     * where the wake lock manager its Groot player makes does. The lock is made as Instagram asks,
     * its exceptions included, and one that keeps the screen on is remembered.
     */
    public static PowerManager.WakeLock newWakeLock(PowerManager power, int levelAndFlags, String tag) {
        PowerManager.WakeLock lock = power.newWakeLock(levelAndFlags, tag);
        try {
            HookStatus.invoked(FamilyNames.REEL_SCREEN_SLEEP);
            if (lock != null && keepsTheScreenOn(levelAndFlags)) {
                synchronized (LOCK) {
                    screenLocks.put(lock, Boolean.TRUE);
                }
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_SCREEN_SLEEP, "wake lock", failure);
        }
        return lock;
    }

    // ---- The check ----

    /** Whether the switch is on: the settings are read and it's on, which a pause answers off. */
    private static boolean on() {
        BooleanSupplier forTests = switchForTests;
        if (forTests != null) return forTests.getAsBoolean();
        return Utils.settingsReady() && Settings.REEL_SCREEN_SLEEP.get();
    }

    private static Handler handler() {
        synchronized (LOCK) {
            if (main == null) main = new Handler(Looper.getMainLooper());
            return main;
        }
    }

    /** Runs on the main thread while the viewer wants the screen on. */
    static void check() {
        try {
            WeakReference<Window> ref = awake;
            Window window = ref != null ? ref.get() : null;
            if (window == null || !window.getDecorView().isAttachedToWindow()) {
                forget();
                return;
            }
            if (!on()) {
                // Off: the flag goes back if this took it, and nothing more is checked until the
                // viewer resumes again.
                if (giveBack()) window.addFlags(KEEP_SCREEN_ON);
                return;
            }
            List<Object> started = startedPlayers();
            boolean seen = !started.isEmpty();
            boolean any = false;
            long now = SystemClock.uptimeMillis();
            // Every player is asked, so each one's position stays current.
            for (Object player : started) {
                if (plays(player, now)) any = true;
            }
            if (any) {
                if (giveBack()) {
                    window.addFlags(KEEP_SCREEN_ON);
                    HookStatus.counted(FamilyNames.REEL_SCREEN_SLEEP, WOKE);
                    Logger.printInfo(() -> "Reel screen sleep: a video plays, keeping the screen on");
                }
            } else if (seen) {
                if (take()) {
                    window.clearFlags(KEEP_SCREEN_ON);
                    HookStatus.counted(FamilyNames.REEL_SCREEN_SLEEP, STEP);
                    Logger.printInfo(() -> "Reel screen sleep: nothing plays, the screen can sleep");
                }
                letGoOfScreenLocks();
            }
            if (awake == ref) handler().postDelayed(CHECK, CHECK_MS);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_SCREEN_SLEEP, STEP, failure);
        }
    }

    /**
     * Runs on the main thread a moment after the viewer clears its flag, with the switch on: a
     * paused player's screen lock goes, unless a player plays. Never throws.
     */
    static void afterTheViewer() {
        try {
            if (awake != null || !on()) return;
            for (Object player : startedPlayers()) {
                if (isPlaying(player)) return;
            }
            letGoOfScreenLocks();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_SCREEN_SLEEP, LOCK_STEP, failure);
        }
    }

    /**
     * Whether [player] plays: it answers "playing", and its position, when known, moved within
     * {@link #STALL_MS}. A player that doesn't play is forgotten until it starts again.
     */
    private static boolean plays(Object player, long now) {
        if (!isPlaying(player)) {
            synchronized (LOCK) {
                progress.remove(player);
            }
            return false;
        }
        int at = positionOf(player);
        if (at < 0) return true;
        synchronized (LOCK) {
            long[] last = progress.get(player);
            if (last == null || last[0] != at) {
                progress.put(player, new long[] {at, now});
                return true;
            }
            return now - last[1] < STALL_MS;
        }
    }

    private static boolean isPlaying(Object player) {
        Predicate<Object> forTests = playingForTests;
        return forTests != null ? forTests.test(player) : playing(player);
    }

    private static int positionOf(Object player) {
        ToIntFunction<Object> forTests = positionForTests;
        return forTests != null ? forTests.applyAsInt(player) : position(player);
    }

    /** Whether a newWakeLock level keeps the screen on. */
    private static boolean keepsTheScreenOn(int levelAndFlags) {
        int level = levelAndFlags & LEVEL_MASK;
        for (int screen : SCREEN_LEVELS) {
            if (level == screen) return true;
        }
        return false;
    }

    /**
     * Lets go of each player's screen lock still held. Instagram lets go of its locks only while
     * they're held, so its own release later does nothing.
     */
    private static void letGoOfScreenLocks() {
        List<PowerManager.WakeLock> locks;
        synchronized (LOCK) {
            locks = new ArrayList<>(screenLocks.keySet());
        }
        for (PowerManager.WakeLock lock : locks) {
            try {
                if (!lock.isHeld()) continue;
                for (int i = 0; i < MAX_RELEASES && lock.isHeld(); i++) lock.release();
                HookStatus.counted(FamilyNames.REEL_SCREEN_SLEEP, LOCK_STEP);
                Logger.printInfo(() -> "Reel screen sleep: nothing plays, a player's screen lock goes");
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_SCREEN_SLEEP, LOCK_STEP, failure);
            }
        }
    }

    private static List<Object> startedPlayers() {
        synchronized (LOCK) {
            return new ArrayList<>(players.keySet());
        }
    }

    /** Marks the flag as taken; false when this already had it. */
    private static boolean take() {
        synchronized (LOCK) {
            if (letGo) return false;
            letGo = true;
            return true;
        }
    }

    /** Marks the flag as given back; false when this didn't have it. */
    private static boolean giveBack() {
        synchronized (LOCK) {
            if (!letGo) return false;
            letGo = false;
            return true;
        }
    }

    private static void forget() {
        synchronized (LOCK) {
            awake = null;
            letGo = false;
        }
    }

    /** Back to how a fresh process starts, for tests. */
    static void resetForTests() {
        synchronized (LOCK) {
            if (main != null) {
                main.removeCallbacks(CHECK);
                main.removeCallbacks(LET_GO);
            }
            main = null;
            players.clear();
            progress.clear();
            screenLocks.clear();
            awake = null;
            letGo = false;
        }
        playingForTests = null;
        switchForTests = null;
        positionForTests = null;
    }
}
