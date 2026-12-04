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
 *
 * <p>The same part counts what the Battery switches stopped (#341), through {@link #acted}, in a
 * second file kept the same way, and ends with {@link ProcessHistory}'s lines: what started
 * Instagram, how its runs ended and the jobs it has queued. Clear diagnostic data empties both
 * files' counts, and its Undo puts them back.
 */
public final class BackgroundWork {
    /** A kind of HushGram's repeating work, or a Battery switch's hook, as the report names it. */
    public static final class Source {
        /** Its key in the counts' file. */
        final String key;
        /** Its name in the report. */
        final String name;
        /**
         * Whether it stops behind; otherwise it's work that goes on and is only counted. For a
         * Battery switch's hook, whether it stops something; otherwise it answers for Instagram.
         */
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

    /** Stop the background heartbeat: an alarm Instagram didn't set. */
    public static final Source HEARTBEAT_ALARM = new Source("heartbeat_alarm", "Heartbeat alarm", true);
    /** Stop the analytics upload alarm: an alarm Instagram didn't set. */
    public static final Source UPLOAD_ALARM = new Source("upload_alarm", "Analytics upload alarm", true);
    /** Stop background feed refresh: a queueing it stopped, or a queued job it ended at its start. */
    public static final Source BACKGROUND_FETCH = new Source("background_fetch", "Background feed refresh", true);
    /** Stop background photo scans, the same way. */
    public static final Source PHOTO_SCAN = new Source("photo_scan", "Background photo scan", true);
    /** Stop feed downloads after you leave, the same way. */
    public static final Source FEED_DOWNLOAD = new Source("feed_download", "Feed download after you leave", true);
    /** Let Instagram close after account checks: a check it answered for Instagram. */
    public static final Source ACCOUNT_CHECK = new Source("account_check", "Account check", false);

    /** The Battery switches' hooks, in the report's order, counted in front and behind alike. */
    static final Source[] BATTERY = {
            HEARTBEAT_ALARM, UPLOAD_ALARM, BACKGROUND_FETCH, PHOTO_SCAN, FEED_DOWNLOAD, ACCOUNT_CHECK,
    };

    /** The counts' own file, apart from the settings Export writes out. */
    static final String FILE = "hushgram_background_work";
    /** The Battery switches' counts' own file, kept the same way. */
    static final String BATTERY_FILE = "hushgram_battery_counts";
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
            List<String> lines = report();
            lines.addAll(batteryReport());
            lines.addAll(BackgroundHelpers.lines());
            lines.addAll(ProcessHistory.lines());
            return lines;
        }

        @Override
        public Object clear() {
            return clearCounts();
        }

        @Override
        public void restore(Object cleared) {
            restoreCounts(cleared);
        }
    };

    /** The counts of one file: how often each of its sources counted, and when each last did. */
    private static final class Tally {
        final String file;
        final Source[] sources;
        final long[] counts;
        final long[] lasts;
        /** When counting started, or 0 before the first count. */
        long since;
        boolean loaded;
        boolean flushPosted;
        final Runnable flush = () -> flush(this);

        Tally(String file, Source[] sources) {
            this.file = file;
            this.sources = sources;
            this.counts = new long[sources.length];
            this.lasts = new long[sources.length];
        }

        int indexOf(Source source) {
            for (int i = 0; i < sources.length; i++) {
                if (sources[i] == source) return i;
            }
            return -1;
        }

        boolean empty() {
            for (long count : counts) {
                if (count != 0L) return false;
            }
            return true;
        }

        void forget() {
            for (int i = 0; i < sources.length; i++) {
                counts[i] = 0L;
                lasts[i] = 0L;
            }
            since = 0L;
            loaded = false;
            flushPosted = false;
        }
    }

    /** What Clear diagnostic data took out of both files, for its Undo. */
    private static final class Cleared {
        final long[] behind;
        final long[] behindLasts;
        final long behindSince;
        final long[] battery;
        final long[] batteryLasts;
        final long batterySince;

        Cleared(Tally behind, Tally battery) {
            this.behind = behind.counts.clone();
            this.behindLasts = behind.lasts.clone();
            this.behindSince = behind.since;
            this.battery = battery.counts.clone();
            this.batteryLasts = battery.lasts.clone();
            this.batterySince = battery.since;
        }
    }

    private static final Object LOCK = new Object();
    /** How many of Instagram's activities are resumed. */
    private static int resumed;
    /** Whether an activity callback has come yet; before one, nothing is held back. */
    private static boolean known;
    @Nullable private static Application watching;
    /** The loops that stopped behind, each run again once an activity resumes. */
    private static final List<Runnable> parked = new ArrayList<>();
    /** HushGram's work with Instagram behind (#890). */
    private static final Tally BEHIND = new Tally(FILE, SOURCES);
    /** What the Battery switches stopped (#341). */
    private static final Tally SWITCHES = new Tally(BATTERY_FILE, BATTERY);
    @Nullable private static Handler main;

    private BackgroundWork() {
    }

    /** Starts following Instagram's activities, and notes this run for the report. Once per application; never throws. */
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
            ProcessHistory.begin();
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
        count(BEHIND, source);
        return false;
    }

    /** Counts a run of [source], work that goes on behind, when Instagram is behind. Any thread; never throws. */
    public static void ran(Source source) {
        if (inFront()) return;
        count(BEHIND, source);
    }

    /**
     * Counts a Battery switch's hook stopping or answering something, in front or behind: one of
     * {@link #BATTERY}, anything else is left out. Any thread; never throws.
     */
    public static void acted(Source source) {
        count(SWITCHES, source);
    }

    private static void count(Tally tally, Source source) {
        try {
            int at = tally.indexOf(source);
            if (at < 0) return;
            long now = System.currentTimeMillis();
            synchronized (LOCK) {
                load(tally);
                if (tally.counts[at] < MAX_COUNT) tally.counts[at]++;
                tally.lasts[at] = now;
                if (tally.since == 0L) tally.since = now;
                if (tally.flushPosted) return;
                tally.flushPosted = true;
            }
            handler().postDelayed(tally.flush, FLUSH_MS);
        } catch (Throwable failure) {
            Logger.printException(() -> "Background work: could not count a run", failure);
        }
    }

    private static Handler handler() {
        synchronized (LOCK) {
            if (main == null) main = new Handler(Looper.getMainLooper());
            return main;
        }
    }

    @Nullable
    private static SharedPreferences store(Tally tally) {
        Context context = Utils.getContext();
        return context == null ? null : context.getSharedPreferences(tally.file, Context.MODE_PRIVATE);
    }

    /** Adds what an earlier process saved to what this one counted, once. Under LOCK. */
    private static void load(Tally tally) {
        if (tally.loaded) return;
        SharedPreferences saved = store(tally);
        if (saved == null) return;
        tally.loaded = true;
        for (int i = 0; i < tally.sources.length; i++) {
            String key = tally.sources[i].key;
            tally.counts[i] = Math.min(MAX_COUNT, tally.counts[i] + Math.max(0L, saved.getLong(key + ".count", 0L)));
            tally.lasts[i] = Math.max(tally.lasts[i], saved.getLong(key + ".last", 0L));
        }
        long first = saved.getLong(SINCE, 0L);
        if (first > 0L && (tally.since == 0L || first < tally.since)) tally.since = first;
    }

    /** Writes both files' counts. Never throws. */
    static void flush() {
        flush(BEHIND);
        flush(SWITCHES);
    }

    private static void flush(Tally tally) {
        try {
            SharedPreferences.Editor editor;
            synchronized (LOCK) {
                tally.flushPosted = false;
                load(tally);
                SharedPreferences saved = store(tally);
                if (saved == null || !tally.loaded) return;
                editor = saved.edit().putLong(SINCE, tally.since);
                for (int i = 0; i < tally.sources.length; i++) {
                    editor.putLong(tally.sources[i].key + ".count", tally.counts[i])
                            .putLong(tally.sources[i].key + ".last", tally.lasts[i]);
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
            load(BEHIND);
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT);
            if (BEHIND.since == 0L) {
                lines.add("nothing has run with Instagram in the background");
                return lines;
            }
            lines.add("counted since " + format.format(new Date(BEHIND.since)));
            for (int i = 0; i < SOURCES.length; i++) {
                if (BEHIND.counts[i] == 0L) continue;
                Source source = SOURCES[i];
                lines.add(source.name + ": " + (source.stops ? "stopped " : "ran ") + BEHIND.counts[i]
                        + times(BEHIND.counts[i]) + " with Instagram behind, last "
                        + format.format(new Date(BEHIND.lasts[i])));
            }
        }
        return lines;
    }

    /** The Battery switches' lines: when counting started, then each hook that stopped or answered something. */
    static List<String> batteryReport() {
        List<String> lines = new ArrayList<>();
        synchronized (LOCK) {
            load(SWITCHES);
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT);
            if (SWITCHES.since == 0L) {
                lines.add("Battery switches: nothing stopped yet");
                return lines;
            }
            lines.add("Battery switches, counted since " + format.format(new Date(SWITCHES.since)) + ":");
            for (int i = 0; i < BATTERY.length; i++) {
                if (SWITCHES.counts[i] == 0L) continue;
                Source source = BATTERY[i];
                lines.add("  " + source.name + ": " + (source.stops ? "stopped " : "answered ") + SWITCHES.counts[i]
                        + times(SWITCHES.counts[i]) + ", last " + format.format(new Date(SWITCHES.lasts[i])));
            }
        }
        return lines;
    }

    private static String times(long count) {
        return count == 1L ? " time" : " times";
    }

    /** Empties both files' counts for Clear diagnostic data, handing back what Undo puts back, or null with none. */
    @Nullable
    static Object clearCounts() {
        Cleared cleared;
        synchronized (LOCK) {
            load(BEHIND);
            load(SWITCHES);
            if (BEHIND.empty() && SWITCHES.empty()) return null;
            cleared = new Cleared(BEHIND, SWITCHES);
            for (Tally tally : new Tally[]{BEHIND, SWITCHES}) {
                boolean loaded = tally.loaded;
                tally.forget();
                tally.loaded = loaded;
            }
        }
        flush();
        return cleared;
    }

    /** Adds back what {@link #clearCounts} took to what was counted since, and writes both files. */
    static void restoreCounts(Object saved) {
        if (!(saved instanceof Cleared)) return;
        Cleared cleared = (Cleared) saved;
        synchronized (LOCK) {
            add(BEHIND, cleared.behind, cleared.behindLasts, cleared.behindSince);
            add(SWITCHES, cleared.battery, cleared.batteryLasts, cleared.batterySince);
        }
        flush();
    }

    private static void add(Tally tally, long[] counts, long[] lasts, long since) {
        load(tally);
        for (int i = 0; i < tally.sources.length && i < counts.length; i++) {
            tally.counts[i] = Math.min(MAX_COUNT, tally.counts[i] + counts[i]);
            tally.lasts[i] = Math.max(tally.lasts[i], lasts[i]);
        }
        if (since > 0L && (tally.since == 0L || since < tally.since)) tally.since = since;
    }

    /** How many times [source] ran or stopped behind, or a Battery switch's hook acted, for tests. */
    @VisibleForTesting
    public static long countForTests(Source source) {
        synchronized (LOCK) {
            int at = BEHIND.indexOf(source);
            if (at >= 0) return BEHIND.counts[at];
            at = SWITCHES.indexOf(source);
            return at < 0 ? 0L : SWITCHES.counts[at];
        }
    }

    /** How many loops wait for Instagram to come back, for tests. */
    @VisibleForTesting
    public static int parkedForTests() {
        synchronized (LOCK) {
            return parked.size();
        }
    }

    /** Back to a fresh process with no counts read yet, for tests. The files are left as they are. */
    @VisibleForTesting
    public static void forgetForTests() {
        synchronized (LOCK) {
            if (main != null) {
                main.removeCallbacks(BEHIND.flush);
                main.removeCallbacks(SWITCHES.flush);
            }
            resumed = 0;
            known = false;
            watching = null;
            parked.clear();
            BEHIND.forget();
            SWITCHES.forget();
            main = null;
        }
        ProcessHistory.forgetForTests();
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
                if (resumed != 1) return;
                again = new ArrayList<>(parked);
                parked.clear();
            }
            ProcessHistory.front();
            if (again.isEmpty()) return;
            Handler handler = handler();
            for (Runnable each : again) handler.post(each);
        }

        @Override
        public void onActivityPaused(@NonNull Activity activity) {
            boolean last;
            synchronized (LOCK) {
                if (watching != app) return;
                known = true;
                last = resumed == 1;
                if (resumed > 0) resumed--;
            }
            if (last) ProcessHistory.behind();
        }

        @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) { }
        @Override public void onActivityStarted(@NonNull Activity activity) { }
        @Override public void onActivityStopped(@NonNull Activity activity) { }
        @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle state) { }
        @Override public void onActivityDestroyed(@NonNull Activity activity) { }
    }
}
