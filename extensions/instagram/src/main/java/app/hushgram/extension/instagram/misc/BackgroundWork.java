/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/**
 * Whether Instagram is in front, for HushGram's repeating work, and how often that work ran with
 * Instagram in the background (#890).
 *
 * <p>A stopped activity keeps its views attached, and a dialog over it keeps its own window shown, so
 * a loop posted on one of their views, or on the main thread, goes on with Instagram in the background
 * unless it looks. Instagram is in front while one of its activities is resumed. A loop that only keeps
 * something on screen up to date asks {@link #mayRun} before each run: behind, it stops there, and
 * it runs again once an activity resumes. Work the person started that has to go on behind (a save,
 * background play, older messages loading) keeps going to its end and is only counted, through
 * {@link #ran}.
 *
 * <p>The counts make the [BACKGROUND WORK] part of the diagnostic report: per source, how many times
 * it ran or stopped with Instagram behind, and when it last did. They're kept in a file of their
 * own, so they last across restarts and stay out of Export, and they're written once a minute at
 * most, after a count that isn't saved yet. Until the first activity callback, as in a process that
 * hasn't shown Instagram yet, nothing is held back.
 */
public final class BackgroundWork {
    /** A kind of HushGram's repeating work, as the report names it. */
    public static final class Source {
        /** Its key in the counts' file. */
        final String key;
        /** Its name in the report. */
        final String name;
        /** Whether it stops behind; otherwise it's work that goes on and is only counted. */
        final boolean stops;

        Source(String key, String name, boolean stops) {
            this.key = key;
            this.name = name;
            this.stops = stops;
        }
    }

    /** Feed seek bar's tick, which follows the video under it. */
    public static final Source FEED_SEEK_BAR = new Source("feed_seek_bar", "Feed seek bar", true);
    /** The slider of a video opened full screen from a post. */
    public static final Source FULL_SCREEN_VIDEO = new Source("full_screen_video", "Full screen video slider", true);
    /** Search blocked accounts loading the rest of the list. */
    public static final Source BLOCKED_SEARCH = new Source("blocked_search", "Blocked accounts search", true);
    /** Select all ticking the tiles of Your activity. */
    public static final Source SELECT_ALL = new Source("select_all", "Select all in Your activity", true);
    /** The call recording pill's timer; the recording itself goes on behind until the call ends. */
    public static final Source CALL_RECORDING = new Source("call_recording", "Call recording timer", true);
    /** Background play's check on what plays. */
    public static final Source BACKGROUND_PLAY = new Source("background_play", "Background play", false);
    /** Load older messages, or a chat export loading its chat. */
    public static final Source OLDER_MESSAGES = new Source("older_messages", "Loading older messages", false);
    /** A save that ended with Instagram behind. */
    public static final Source SAVES = new Source("saves", "Saves", false);
    /** Trim the media cache, as Instagram goes behind. */
    public static final Source MEDIA_CACHE = new Source("media_cache", "Media cache trim", false);

    /** Every source, in the report's order. Nothing else is counted, so the file stays this size. */
    static final Source[] SOURCES = {
            FEED_SEEK_BAR, FULL_SCREEN_VIDEO, BLOCKED_SEARCH, SELECT_ALL,
            CALL_RECORDING, BACKGROUND_PLAY, OLDER_MESSAGES, SAVES, MEDIA_CACHE,
    };

    /** The counts' own file, apart from the settings Export writes out. */
    static final String FILE = "hushgram_background_work";
    private static final String SINCE = "since";
    /** How long after an unsaved count the counts are written. */
    static final long FLUSH_MS = 60_000L;
    /** The highest a count goes. */
    static final long MAX_COUNT = 999_999_999L;

    /** The [BACKGROUND WORK] part of the diagnostic report. */
    public static final LogBufferManager.ReportSection SECTION = new LogBufferManager.ReportSection() {
        @Override
        public String title() {
            return "BACKGROUND WORK";
        }

        @Override
        public List<String> lines() {
            return report();
        }
    };

    private static final Object LOCK = new Object();
    /** How many of Instagram's activities are resumed. */
    private static int resumed;
    /** Whether an activity callback has come yet; before one, nothing is held back. */
    private static boolean known;
    @Nullable private static Application watching;
    /** The loops that stopped behind, each run again once an activity resumes. */
    private static final List<Runnable> parked = new ArrayList<>();
    private static final long[] counts = new long[SOURCES.length];
    private static final long[] lasts = new long[SOURCES.length];
    /** When counting started, or 0 before the first count. */
    private static long since;
    private static boolean loaded;
    private static boolean flushPosted;
    @Nullable private static Handler main;

    private static final Runnable FLUSH = BackgroundWork::flush;

    private BackgroundWork() {
    }

    /** Starts following Instagram's activities. Once per application; never throws. */
    public static void install(Context context) {
        try {
            Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            if (!(application instanceof Application)) return;
            Application app = (Application) application;
            synchronized (LOCK) {
                if (watching == app) return;
                watching = app;
                resumed = 0;
                known = false;
                parked.clear();
            }
            app.registerActivityLifecycleCallbacks(new Watcher(app));
        } catch (Throwable failure) {
            Logger.printException(() -> "Background work: could not follow Instagram's activities", failure);
        }
    }

    /** Whether one of Instagram's activities is resumed, or none has said yet. */
    public static boolean inFront() {
        synchronized (LOCK) {
            return !known || resumed > 0;
        }
    }

    /**
     * Asked by a loop of [source] before each run. True with Instagram in front. Behind, the run is
     * counted and false comes back: the loop stops there, and [restart] is run on the main thread
     * once an activity resumes, to start it again. Never throws.
     */
    public static boolean mayRun(Source source, Runnable restart) {
        synchronized (LOCK) {
            if (!known || resumed > 0) return true;
            boolean waiting = false;
            for (Runnable each : parked) {
                if (each == restart) {
                    waiting = true;
                    break;
                }
            }
            if (!waiting && restart != null) parked.add(restart);
        }
        count(source);
        return false;
    }

    /** Counts a run of [source], work that goes on behind, when Instagram is behind. Any thread; never throws. */
    public static void ran(Source source) {
        if (inFront()) return;
        count(source);
    }

    private static void count(Source source) {
        try {
            int at = indexOf(source);
            if (at < 0) return;
            long now = System.currentTimeMillis();
            synchronized (LOCK) {
                load();
                if (counts[at] < MAX_COUNT) counts[at]++;
                lasts[at] = now;
                if (since == 0L) since = now;
                if (flushPosted) return;
                flushPosted = true;
            }
            handler().postDelayed(FLUSH, FLUSH_MS);
        } catch (Throwable failure) {
            Logger.printException(() -> "Background work: could not count a run", failure);
        }
    }

    private static int indexOf(Source source) {
        for (int i = 0; i < SOURCES.length; i++) {
            if (SOURCES[i] == source) return i;
        }
        return -1;
    }

    private static Handler handler() {
        synchronized (LOCK) {
            if (main == null) main = new Handler(Looper.getMainLooper());
            return main;
        }
    }

    @Nullable
    private static SharedPreferences store() {
        Context context = Utils.getContext();
        return context == null ? null : context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Adds what an earlier process saved to what this one counted, once. Under LOCK. */
    private static void load() {
        if (loaded) return;
        SharedPreferences saved = store();
        if (saved == null) return;
        loaded = true;
        for (int i = 0; i < SOURCES.length; i++) {
            counts[i] = Math.min(MAX_COUNT, counts[i] + Math.max(0L, saved.getLong(SOURCES[i].key + ".count", 0L)));
            lasts[i] = Math.max(lasts[i], saved.getLong(SOURCES[i].key + ".last", 0L));
        }
        long first = saved.getLong(SINCE, 0L);
        if (first > 0L && (since == 0L || first < since)) since = first;
    }

    /** Writes the counts to their file. Never throws. */
    static void flush() {
        try {
            SharedPreferences.Editor editor;
            synchronized (LOCK) {
                flushPosted = false;
                load();
                SharedPreferences saved = store();
                if (saved == null || !loaded) return;
                editor = saved.edit().putLong(SINCE, since);
                for (int i = 0; i < SOURCES.length; i++) {
                    editor.putLong(SOURCES[i].key + ".count", counts[i]).putLong(SOURCES[i].key + ".last", lasts[i]);
                }
            }
            editor.apply();
        } catch (Throwable failure) {
            Logger.printException(() -> "Background work: could not save the counts", failure);
        }
    }

    /** The report's lines: when counting started, then each source that ran or stopped behind. */
    static List<String> report() {
        List<String> lines = new ArrayList<>();
        synchronized (LOCK) {
            load();
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT);
            if (since == 0L) {
                lines.add("nothing has run with Instagram in the background");
                return lines;
            }
            lines.add("counted since " + format.format(new Date(since)));
            for (int i = 0; i < SOURCES.length; i++) {
                if (counts[i] == 0L) continue;
                Source source = SOURCES[i];
                lines.add(source.name + ": " + (source.stops ? "stopped " : "ran ") + counts[i]
                        + (counts[i] == 1L ? " time" : " times") + " with Instagram behind, last "
                        + format.format(new Date(lasts[i])));
            }
        }
        return lines;
    }

    /** How many times [source] ran or stopped behind, for tests. */
    @VisibleForTesting
    public static long countForTests(Source source) {
        synchronized (LOCK) {
            int at = indexOf(source);
            return at < 0 ? 0L : counts[at];
        }
    }

    /** How many loops wait for Instagram to come back, for tests. */
    @VisibleForTesting
    public static int parkedForTests() {
        synchronized (LOCK) {
            return parked.size();
        }
    }

    /** Back to a fresh process with no counts read yet, for tests. The file is left as it is. */
    @VisibleForTesting
    public static void forgetForTests() {
        synchronized (LOCK) {
            if (main != null) main.removeCallbacks(FLUSH);
            resumed = 0;
            known = false;
            watching = null;
            parked.clear();
            for (int i = 0; i < SOURCES.length; i++) {
                counts[i] = 0L;
                lasts[i] = 0L;
            }
            since = 0L;
            loaded = false;
            flushPosted = false;
            main = null;
        }
    }

    /**
     * Counts Instagram's resumed activities, and starts the stopped loops again as the first one resumes.
     * One that no longer watches, after a test forgot it, leaves the state alone.
     */
    private static final class Watcher implements Application.ActivityLifecycleCallbacks {
        private final Application app;

        Watcher(Application app) {
            this.app = app;
        }

        @Override
        public void onActivityResumed(@NonNull Activity activity) {
            List<Runnable> again;
            synchronized (LOCK) {
                if (watching != app) return;
                known = true;
                resumed++;
                if (resumed != 1 || parked.isEmpty()) return;
                again = new ArrayList<>(parked);
                parked.clear();
            }
            Handler handler = handler();
            for (Runnable each : again) handler.post(each);
        }

        @Override
        public void onActivityPaused(@NonNull Activity activity) {
            synchronized (LOCK) {
                if (watching != app) return;
                known = true;
                if (resumed > 0) resumed--;
            }
        }

        @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) { }
        @Override public void onActivityStarted(@NonNull Activity activity) { }
        @Override public void onActivityStopped(@NonNull Activity activity) { }
        @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle state) { }
        @Override public void onActivityDestroyed(@NonNull Activity activity) { }
    }
}
