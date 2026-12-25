/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.app.ApplicationStartInfo;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.annotation.VisibleForTesting;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;

/**
 * What started Instagram's processes lately, how they ended, how long the main one stayed up with
 * Instagram behind, and the jobs Instagram has queued, for the [BACKGROUND WORK] part of the
 * diagnostic report (#341). A report a person sends after a day of normal use can then name what
 * keeps Instagram running or moving data with the screen off.
 *
 * <p>It only reads what Android keeps about the app's own processes and jobs, and changes none of
 * it. What started a process is kept by Android 15 and up, how a process ended by Android 11 and
 * up; older versions get one line saying so. The one thing kept here is a short note per run of
 * the main process (its pid, when it started and how long Instagram was in front), so an ended
 * run's time behind can be told from its time in front. Those notes, the last {@link #KEPT_RUNS},
 * live in a file of their own, out of Export, written with apply() when a run starts and each
 * time Instagram goes behind.
 *
 * <p>The report names Android's reasons in words, and a job, service or receiver by its short
 * class name. Nothing from an intent's extras or data, no account and nobody's id is read.
 */
public final class ProcessHistory {
    /** A start of one of Instagram's processes, as Android 15 and up keep it. */
    static final class Start {
        /** When, by the wall clock, or 0 when not known. */
        final long time;
        final int reason;
        final int type;
        final int pid;
        /** Whether it was the main process, the one HushGram runs in. */
        final boolean main;
        /** The short class name of what it was started for, a broadcast's action, or null. */
        @Nullable final String what;

        Start(long time, int reason, int type, int pid, boolean main, @Nullable String what) {
            this.time = time;
            this.reason = reason;
            this.type = type;
            this.pid = pid;
            this.main = main;
            this.what = what;
        }
    }

    /** How one of Instagram's processes ended, as Android 11 and up keep it. */
    static final class End {
        final long time;
        final int pid;
        final int reason;
        final int importance;
        /** "main" for the main process, else the part of its name after the colon, as ":mqtt". */
        final String process;
        /**
         * Android's own words on the exit, read only for {@link ProcessHistory#MEMORY_LIMITER_MARK} and never put
         * in the report, or null.
         */
        @Nullable final String description;

        End(long time, int pid, int reason, int importance, String process) {
            this(time, pid, reason, importance, process, null);
        }

        End(long time, int pid, int reason, int importance, String process, @Nullable String description) {
            this.time = time;
            this.pid = pid;
            this.reason = reason;
            this.importance = importance;
            this.process = process;
            this.description = description;
        }
    }

    /**
     * {@code ApplicationExitInfo.REASON_MEMORY_LIMITER}, added in SDK 37.2 for Android 17 QPR2; the
     * extension builds against an older SDK.
     */
    static final int REASON_MEMORY_LIMITER = 17;
    /**
     * What Android 17.0 and QPR1 put in the description of a memory-limiter kill, which they record
     * as {@code REASON_OTHER}, as in "MemoryLimiter:AnonSwap".
     */
    static final String MEMORY_LIMITER_MARK = "MemoryLimiter:";
    /** How the report names a memory-limiter kill, whichever way Android recorded it. */
    static final String OVER_MEMORY_LIMIT = "over Android's memory limit";

    /** What the report reads from Android. Tests hand in their own. */
    interface Platform {
        long now();
        long elapsed();
        int pid();
        /** When this process started, on the {@link #elapsed} clock. */
        long processStartElapsed();
        /** Called on Android 15 and up only. */
        List<Start> starts() throws Exception;
        /** Called on Android 11 and up only. */
        List<End> ends() throws Exception;
        List<JobInfo> jobs() throws Exception;
    }

    /** The newest starts the report lists. */
    static final int LISTED_STARTS = 20;
    /** The newest ends the report lists. */
    static final int LISTED_ENDS = 10;
    /** The most queued jobs the report lists one by one. */
    static final int LISTED_JOBS = 30;
    /** The main process's runs whose notes are kept. */
    static final int KEPT_RUNS = 10;
    /** How long the tallies look back. */
    static final long DAY_MS = 24L * 60 * 60 * 1000;
    /** How long after the last activity pauses Instagram counts as behind, so a switch between screens isn't. */
    static final long SETTLE_MS = 2_000L;

    /** The runs' notes, apart from the settings Export writes out. */
    static final String FILE = "hushgram_process_history";
    static final String RUNS = "runs";

    /** A job service a Battery switch stops, with the switch's name on the Battery page. */
    static final class Cover {
        final String service;
        final String title;
        final BooleanSupplier on;

        Cover(String service, String title, BooleanSupplier on) {
            this.service = service;
            this.title = title;
            this.on = on;
        }
    }

    /** The job services a Battery switch stops: names from {@link Heartbeat} and the Stop background wake-ups patch. */
    static final List<Cover> COVERS = Collections.unmodifiableList(java.util.Arrays.asList(
            new Cover("com.instagram.jobscheduler.bgfetch.scheduler.IgBgFetchSchedulerService",
                    "Stop background feed refresh", () -> Settings.STOP_BACKGROUND_FETCH.get()),
            new Cover("com.instagram.gallery.scanner.MediaScannerJobService",
                    "Stop background photo scans", () -> Settings.STOP_GALLERY_SCAN.get()),
            new Cover("com.instagram.util.offline.BackgroundPrefetchJobService",
                    "Stop feed downloads after you leave", () -> Settings.STOP_LEAVE_PREFETCH.get())));

    private static final Object LOCK = new Object();
    /** A note on one run of the main process. */
    static final class Run {
        final int pid;
        final long start;
        long front;
        boolean shown;

        Run(int pid, long start, long front, boolean shown) {
            this.pid = pid;
            this.start = start;
            this.front = front;
            this.shown = shown;
        }
    }

    /** This run's note, once {@link #begin} made it. */
    @Nullable private static Run current;
    /** Earlier runs' notes, oldest first, with this one last. */
    private static final List<Run> runs = new ArrayList<>();
    /** When Instagram last came in front, on the elapsed clock, or -1 while it's behind. */
    private static long frontSince = -1L;
    /** When the last activity paused, while waiting to see whether another resumes. */
    private static long pausedAt;
    private static boolean behindPending;
    @Nullable private static Handler main;

    private static final Platform REAL = new RealPlatform();
    private static volatile Platform platform = REAL;

    private static final Runnable BEHIND = ProcessHistory::settleBehind;

    private ProcessHistory() {
    }

    /** Notes this run of the main process. Once per process; never throws. */
    public static void begin() {
        try {
            Platform on = platform;
            synchronized (LOCK) {
                if (current != null) return;
                long start = on.now() - Math.max(0L, on.elapsed() - on.processStartElapsed());
                current = new Run(on.pid(), start, 0L, false);
                runs.clear();
                for (Run saved : load()) {
                    if (saved.pid != current.pid) runs.add(saved);
                }
                runs.add(current);
                while (runs.size() > KEPT_RUNS) runs.remove(0);
            }
            save();
        } catch (Throwable failure) {
            Logger.printException(() -> "Background work: could not note this run", failure);
        }
    }

    /** One of Instagram's activities resumed with none resumed before it. Main thread; never throws. */
    static void front() {
        try {
            boolean first;
            synchronized (LOCK) {
                if (current == null) return;
                first = !current.shown;
                current.shown = true;
                if (behindPending) {
                    behindPending = false;
                    handler().removeCallbacks(BEHIND);
                } else if (frontSince < 0L) {
                    frontSince = platform.elapsed();
                }
            }
            if (first) save();
        } catch (Throwable failure) {
            Logger.printException(() -> "Background work: could not note Instagram coming in front", failure);
        }
    }

    /** Instagram's last resumed activity paused. Behind once nothing resumes for a moment. Main thread; never throws. */
    static void behind() {
        try {
            synchronized (LOCK) {
                if (current == null || frontSince < 0L || behindPending) return;
                pausedAt = platform.elapsed();
                behindPending = true;
            }
            handler().postDelayed(BEHIND, SETTLE_MS);
        } catch (Throwable failure) {
            Logger.printException(() -> "Background work: could not note Instagram going behind", failure);
        }
    }

    private static void settleBehind() {
        synchronized (LOCK) {
            if (!behindPending || current == null) return;
            behindPending = false;
            if (frontSince >= 0L) current.front += Math.max(0L, pausedAt - frontSince);
            frontSince = -1L;
        }
        save();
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

    /** The saved notes, oldest first. A note that doesn't read is left out. */
    private static List<Run> load() {
        List<Run> loaded = new ArrayList<>();
        SharedPreferences saved = store();
        String text = saved == null ? null : saved.getString(RUNS, null);
        if (text == null || text.isEmpty()) return loaded;
        for (String entry : text.split(";")) {
            String[] parts = entry.split(",");
            if (parts.length != 4) continue;
            try {
                loaded.add(new Run(Integer.parseInt(parts[0]), Long.parseLong(parts[1]),
                        Math.max(0L, Long.parseLong(parts[2])), "1".equals(parts[3])));
            } catch (NumberFormatException ignored) {
                // A note from a damaged file is dropped; the rest still read.
            }
        }
        while (loaded.size() > KEPT_RUNS) loaded.remove(0);
        return loaded;
    }

    private static void save() {
        try {
            SharedPreferences saved = store();
            if (saved == null) return;
            StringBuilder text = new StringBuilder();
            synchronized (LOCK) {
                for (Run run : runs) {
                    if (text.length() > 0) text.append(';');
                    text.append(run.pid).append(',').append(run.start).append(',').append(run.front)
                            .append(',').append(run.shown ? '1' : '0');
                }
            }
            saved.edit().putString(RUNS, text.toString()).apply();
        } catch (Throwable failure) {
            Logger.printException(() -> "Background work: could not save the run notes", failure);
        }
    }

    /** The report's lines. Never throws: a part that can't be read says so in one line. */
    static List<String> lines() {
        return linesFrom(platform);
    }

    private static List<String> linesFrom(Platform on) {
        List<String> lines = new ArrayList<>();
        long now = on.now();
        List<Run> notes;
        Run here;
        long frontNow;
        synchronized (LOCK) {
            notes = new ArrayList<>();
            for (Run run : runs.isEmpty() ? load() : runs) notes.add(new Run(run.pid, run.start, run.front, run.shown));
            here = current == null ? null : new Run(current.pid, current.start, current.front, current.shown);
            frontNow = frontSince >= 0L ? Math.max(0L, on.elapsed() - frontSince) : 0L;
        }
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT);
        if (here != null) {
            long alive = Math.max(0L, now - here.start);
            lines.add("This run of Instagram: started " + format.format(new Date(here.start)) + ", up "
                    + duration(alive) + ", " + duration(Math.min(alive, here.front + frontNow)) + " of it in front");
        }

        List<Start> starts = null;
        if (Build.VERSION.SDK_INT >= 35) {
            try {
                starts = on.starts();
                if (starts == null) starts = new ArrayList<>();
            } catch (Throwable failure) {
                lines.add("What started Instagram: couldn't read it (" + failure.getClass().getSimpleName() + ")");
            }
        } else {
            lines.add("What started Instagram: this Android version doesn't keep it (Android 15 and up do)");
        }

        List<JobInfo> jobs = null;
        String jobsFailure = null;
        try {
            jobs = on.jobs();
            if (jobs == null) jobs = new ArrayList<>();
        } catch (Throwable failure) {
            jobsFailure = failure.getClass().getSimpleName();
        }

        if (starts != null) addStarts(lines, starts, jobs, now, format);

        List<End> ends = null;
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                ends = on.ends();
                if (ends == null) ends = new ArrayList<>();
            } catch (Throwable failure) {
                lines.add("How Instagram's runs ended: couldn't read it (" + failure.getClass().getSimpleName() + ")");
            }
        } else {
            lines.add("How Instagram's runs ended: this Android version doesn't keep it (Android 11 and up do)");
        }
        if (ends != null) addEnds(lines, ends, starts, notes, now, format);

        if (jobsFailure != null) {
            lines.add("Jobs queued now: couldn't read them (" + jobsFailure + ")");
        } else {
            addJobs(lines, jobs);
        }
        return lines;
    }

    private static void addStarts(List<String> lines, List<Start> all, @Nullable List<JobInfo> jobs, long now,
                                  SimpleDateFormat format) {
        List<Start> starts = new ArrayList<>();
        for (Start start : all) {
            if (start != null && start.main) starts.add(start);
        }
        starts.sort((a, b) -> Long.compare(b.time, a.time));
        if (starts.isEmpty()) {
            lines.add("What started Instagram: Android has kept no starts yet");
            return;
        }
        int listed = Math.min(LISTED_STARTS, starts.size());
        lines.add("What started Instagram, newest first (" + listed + " of " + starts.size() + "):");
        for (int i = 0; i < listed; i++) {
            Start start = starts.get(i);
            StringBuilder line = new StringBuilder("  ").append(start.time > 0L ? format.format(new Date(start.time)) : "time not kept")
                    .append(", ").append(startReason(start.reason));
            if (start.what != null && !start.what.isEmpty()) line.append(' ').append(start.what);
            String type = startType(start.type);
            if (type != null) line.append(", ").append(type);
            lines.add(line.toString());
        }
        Map<String, Integer> tally = new LinkedHashMap<>();
        Map<String, Integer> byJob = new LinkedHashMap<>();
        for (Start start : starts) {
            if (start.time <= 0L || now - start.time > DAY_MS || start.time > now) continue;
            tally.merge(startReason(start.reason), 1, Integer::sum);
            if (start.reason == ApplicationStartInfo.START_REASON_JOB && start.what != null) {
                byJob.merge(start.what, 1, Integer::sum);
            }
        }
        lines.add("Starts in the last 24 hours: " + (tally.isEmpty() ? "none" : joinTally(tally, null)));
        if (!byJob.isEmpty()) lines.add("Jobs that started Instagram in the last 24 hours: " + joinTally(byJob, jobs));
    }

    /** "job 5, push 3", biggest first; a job's network need, when one is queued, after its count. */
    private static String joinTally(Map<String, Integer> tally, @Nullable List<JobInfo> jobs) {
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(tally.entrySet());
        entries.sort((a, b) -> b.getValue() != a.getValue().intValue()
                ? Integer.compare(b.getValue(), a.getValue()) : a.getKey().compareTo(b.getKey()));
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, Integer> entry : entries) {
            if (text.length() > 0) text.append(", ");
            text.append(entry.getKey()).append(' ').append(entry.getValue());
            if (jobs != null) {
                String network = networkOfQueued(entry.getKey(), jobs);
                if (network != null) text.append(" (").append(network).append(')');
            }
        }
        return text.toString();
    }

    @Nullable
    private static String networkOfQueued(String shortName, List<JobInfo> jobs) {
        for (JobInfo job : jobs) {
            ComponentName service = job == null ? null : job.getService();
            if (service != null && shortName.equals(shortName(service.getClassName()))) return network(job);
        }
        return null;
    }

    private static void addEnds(List<String> lines, List<End> all, @Nullable List<Start> starts, List<Run> notes,
                                long now, SimpleDateFormat format) {
        List<End> ends = new ArrayList<>();
        for (End end : all) {
            if (end != null) ends.add(end);
        }
        ends.sort((a, b) -> Long.compare(b.time, a.time));
        if (ends.isEmpty()) {
            lines.add("How Instagram's runs ended: Android has kept none yet");
        } else {
            int listed = Math.min(LISTED_ENDS, ends.size());
            lines.add("How Instagram's runs ended, newest first (" + listed + " of " + ends.size() + "):");
            for (int i = 0; i < listed; i++) {
                End end = ends.get(i);
                StringBuilder line = new StringBuilder("  ").append(format.format(new Date(end.time))).append(", ")
                        .append(end.process).append(", ").append(exitReason(end.reason, end.description));
                String state = importance(end.importance);
                if (state != null) line.append(", ").append(state);
                long start = startOf(end, starts, notes);
                if (start > 0L) {
                    line.append(", up ").append(duration(end.time - start));
                    Run note = "main".equals(end.process) ? noteOf(end, notes) : null;
                    if (note != null) {
                        line.append(note.shown ? ", " + duration(Math.min(note.front, end.time - start)) + " of it in front"
                                : ", never shown");
                    }
                }
                lines.add(line.toString());
            }
        }

        // The main process's time behind over the last day, from the runs whose start is known.
        int counted = 0;
        int neverShown = 0;
        int unknown = 0;
        long up = 0L;
        long behind = 0L;
        for (End end : ends) {
            if (!"main".equals(end.process) || now - end.time > DAY_MS || end.time > now) continue;
            long start = startOf(end, starts, notes);
            if (start <= 0L) {
                unknown++;
                continue;
            }
            long lived = end.time - start;
            Run note = noteOf(end, notes);
            counted++;
            up += lived;
            behind += note == null ? lived : Math.max(0L, lived - note.front);
            if (note != null && !note.shown) neverShown++;
        }
        if (counted > 0 || unknown > 0) {
            StringBuilder line = new StringBuilder("Runs that ended in the last 24 hours: ").append(counted + unknown);
            if (counted > 0) {
                line.append(", up ").append(duration(up)).append(" in all, ").append(duration(behind))
                        .append(" of it with Instagram behind");
                if (neverShown > 0) line.append(", ").append(neverShown).append(" never shown");
            }
            if (unknown > 0) line.append(", ").append(unknown).append(" with no start time kept");
            lines.add(line.toString());
        }
    }

    /** When [end]'s process started, from a start Android kept or a note on a main run, or 0. */
    private static long startOf(End end, @Nullable List<Start> starts, List<Run> notes) {
        if ("main".equals(end.process)) {
            Run note = noteOf(end, notes);
            if (note != null) return note.start;
        }
        if (starts != null) {
            long best = 0L;
            for (Start start : starts) {
                if (start == null || start.pid != end.pid || start.time <= 0L || start.time > end.time) continue;
                if (start.main != "main".equals(end.process)) continue;
                if (start.time > best) best = start.time;
            }
            return best;
        }
        return 0L;
    }

    /** The note on the main run [end] ended, by its pid and a start before the end. */
    @Nullable
    private static Run noteOf(End end, List<Run> notes) {
        Run found = null;
        for (Run run : notes) {
            if (run.pid == end.pid && run.start > 0L && run.start <= end.time && (found == null || run.start > found.start)) {
                found = run;
            }
        }
        return found;
    }

    private static void addJobs(List<String> lines, @Nullable List<JobInfo> all) {
        List<JobInfo> jobs = new ArrayList<>();
        if (all != null) {
            for (JobInfo job : all) {
                if (job != null && job.getService() != null) jobs.add(job);
            }
        }
        jobs.sort((a, b) -> shortName(a.getService().getClassName()).compareTo(shortName(b.getService().getClassName())));
        if (jobs.isEmpty()) {
            lines.add("Jobs queued now: none");
            return;
        }
        lines.add("Jobs queued now (" + jobs.size() + "):");
        int listed = Math.min(LISTED_JOBS, jobs.size());
        for (int i = 0; i < listed; i++) lines.add("  " + jobLine(jobs.get(i)));
        if (jobs.size() > listed) lines.add("  and " + (jobs.size() - listed) + " more");
    }

    /** "IgBgFetchSchedulerService, periodic every 6 h, any network (Battery: Stop background feed refresh, on)". */
    static String jobLine(JobInfo job) {
        String className = job.getService().getClassName();
        StringBuilder line = new StringBuilder(shortName(className));
        if (job.isPeriodic()) {
            line.append(", periodic every ").append(duration(job.getIntervalMillis()));
        } else {
            line.append(", one-off");
            if (job.getMinLatencyMillis() > 0L) line.append(", waits at least ").append(duration(job.getMinLatencyMillis()));
        }
        String network = network(job);
        if (network != null) line.append(", ").append(network);
        if (job.isRequireCharging()) line.append(", while charging");
        if (job.isRequireDeviceIdle()) line.append(", while the phone is idle");
        String cover = cover(className);
        if (cover != null) line.append(" (Battery: ").append(cover).append(')');
        return line.toString();
    }

    /** The Battery switch that stops [className]'s jobs and whether it's on, or null for none. */
    @Nullable
    static String cover(String className) {
        for (Cover cover : COVERS) {
            if (!cover.service.equals(className)) continue;
            if (!PatchFamily.STOP_HEARTBEAT.inBuild()) return cover.title + ", not in this build";
            boolean on;
            try {
                on = Utils.settingsReady() && cover.on.getAsBoolean();
            } catch (Throwable failure) {
                on = false;
            }
            return cover.title + (on ? ", on" : ", off");
        }
        return null;
    }

    @Nullable
    private static String network(JobInfo job) {
        switch (job.getNetworkType()) {
            case JobInfo.NETWORK_TYPE_ANY: return "any network";
            case JobInfo.NETWORK_TYPE_UNMETERED: return "unmetered network";
            case JobInfo.NETWORK_TYPE_NOT_ROAMING: return "network not roaming";
            case JobInfo.NETWORK_TYPE_CELLULAR: return "mobile data";
            case JobInfo.NETWORK_TYPE_NONE: return null;
            default: return "network of kind " + job.getNetworkType();
        }
    }

    /** The class name after its package: a report names code, never a package that reads like a host. */
    static String shortName(String className) {
        if (className == null) return "";
        int dot = className.lastIndexOf('.');
        return dot < 0 ? className : className.substring(dot + 1);
    }

    /** Android 15's start reasons in words, read from the SDK's own constants. */
    static String startReason(int reason) {
        switch (reason) {
            case ApplicationStartInfo.START_REASON_ALARM: return "alarm";
            case ApplicationStartInfo.START_REASON_BACKUP: return "backup";
            case ApplicationStartInfo.START_REASON_BOOT_COMPLETE: return "boot";
            case ApplicationStartInfo.START_REASON_BROADCAST: return "broadcast";
            case ApplicationStartInfo.START_REASON_CONTENT_PROVIDER: return "content provider";
            case ApplicationStartInfo.START_REASON_JOB: return "job";
            case ApplicationStartInfo.START_REASON_LAUNCHER: return "launcher";
            case ApplicationStartInfo.START_REASON_LAUNCHER_RECENTS: return "recent apps";
            case ApplicationStartInfo.START_REASON_OTHER: return "other";
            case ApplicationStartInfo.START_REASON_PUSH: return "push";
            case ApplicationStartInfo.START_REASON_SERVICE: return "service";
            case ApplicationStartInfo.START_REASON_START_ACTIVITY: return "activity";
            default: return "reason " + reason;
        }
    }

    @Nullable
    static String startType(int type) {
        switch (type) {
            case ApplicationStartInfo.START_TYPE_COLD: return "cold";
            case ApplicationStartInfo.START_TYPE_WARM: return "warm";
            case ApplicationStartInfo.START_TYPE_HOT: return "hot";
            default: return null;
        }
    }

    /**
     * An exit's reason in words, with a memory-limiter kill named as one: from Android 17 QPR2 by its
     * own reason, before that by the mark in the description of a {@code REASON_OTHER} (#1065).
     */
    static String exitReason(int reason, @Nullable String description) {
        if (reason == ApplicationExitInfo.REASON_OTHER && description != null
                && description.contains(MEMORY_LIMITER_MARK)) {
            return OVER_MEMORY_LIMIT;
        }
        return exitReason(reason);
    }

    /** Android 11's exit reasons in words, read from the SDK's own constants. */
    static String exitReason(int reason) {
        switch (reason) {
            case REASON_MEMORY_LIMITER: return OVER_MEMORY_LIMIT;
            case ApplicationExitInfo.REASON_EXIT_SELF: return "exited itself";
            case ApplicationExitInfo.REASON_SIGNALED: return "signaled";
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "low memory";
            case ApplicationExitInfo.REASON_CRASH: return "crash";
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "native crash";
            case ApplicationExitInfo.REASON_ANR: return "not responding";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: return "failed to start";
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE: return "permission change";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "too much battery or memory";
            case ApplicationExitInfo.REASON_USER_REQUESTED: return "closed by you";
            case ApplicationExitInfo.REASON_USER_STOPPED: return "force stopped";
            case ApplicationExitInfo.REASON_DEPENDENCY_DIED: return "a process it needed ended";
            case ApplicationExitInfo.REASON_OTHER: return "ended by Android";
            case ApplicationExitInfo.REASON_FREEZER: return "freezer";
            case ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE: return "app turned off or on";
            case ApplicationExitInfo.REASON_PACKAGE_UPDATED: return "app updated";
            case ApplicationExitInfo.REASON_UNKNOWN: return "reason unknown";
            default: return "reason " + reason;
        }
    }

    /** What the process was doing when it ended, from its importance then. */
    @Nullable
    static String importance(int importance) {
        if (importance <= 0) return null;
        if (importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return "was in front";
        if (importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE) return "was running a foreground service";
        if (importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) return "was visible";
        if (importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE) return "was doing something you'd notice";
        if (importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE) return "was running a service";
        // 325 is Android's "in front with the screen off", a level its SDK no longer names.
        if (importance <= 325) return "was in front with the screen off";
        if (importance < ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED) return "was in the background";
        if (importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED) return "was cached";
        return "was gone";
    }

    /** "under a minute", "15 min", "1 h 12 min", "2 d 3 h". */
    static String duration(long ms) {
        long minutes = Math.max(0L, ms) / 60_000L;
        if (minutes < 1L) return "under a minute";
        if (minutes < 60L) return minutes + " min";
        long hours = minutes / 60L;
        if (hours < 48L) return hours + " h" + (minutes % 60L == 0L ? "" : " " + minutes % 60L + " min");
        return hours / 24L + " d" + (hours % 24L == 0L ? "" : " " + hours % 24L + " h");
    }

    /** Hands the report a platform of the test's own, or the real one back with null. */
    @VisibleForTesting
    static void usePlatformForTests(@Nullable Platform fake) {
        platform = fake == null ? REAL : fake;
    }

    /** Back to a fresh process with no run noted. The file is left as it is. */
    @VisibleForTesting
    static void forgetForTests() {
        synchronized (LOCK) {
            if (main != null) main.removeCallbacks(BEHIND);
            current = null;
            runs.clear();
            frontSince = -1L;
            pausedAt = 0L;
            behindPending = false;
            main = null;
        }
    }

    /** Reads Android's own records of the app's processes and jobs. */
    private static final class RealPlatform implements Platform {
        @Override public long now() { return System.currentTimeMillis(); }
        @Override public long elapsed() { return SystemClock.elapsedRealtime(); }
        @Override public int pid() { return Process.myPid(); }
        @Override public long processStartElapsed() { return Process.getStartElapsedRealtime(); }

        @Override
        public List<Start> starts() {
            return Build.VERSION.SDK_INT >= 35 ? startsSince35() : new ArrayList<>();
        }

        @RequiresApi(35)
        private static List<Start> startsSince35() {
            List<Start> starts = new ArrayList<>();
            Context context = Utils.getContext();
            ActivityManager manager = context == null ? null : context.getSystemService(ActivityManager.class);
            if (manager == null) throw new IllegalStateException("no activity manager");
            String packageName = context.getPackageName();
            long now = System.currentTimeMillis();
            long nanos = SystemClock.elapsedRealtimeNanos();
            for (ApplicationStartInfo info : manager.getHistoricalProcessStartReasons(0)) {
                // The start's own times are on the clock that counts from boot, in nanoseconds.
                Map<Integer, Long> stamps = info.getStartupTimestamps();
                Long at = stamps == null ? null : stamps.get(ApplicationStartInfo.START_TIMESTAMP_FORK);
                if (at == null && stamps != null) at = stamps.get(ApplicationStartInfo.START_TIMESTAMP_LAUNCH);
                long time = at == null || at <= 0L || at > nanos ? 0L : now - (nanos - at) / 1_000_000L;
                Intent intent = info.getIntent();
                String what = null;
                if (intent != null) {
                    ComponentName component = intent.getComponent();
                    what = shortName(component != null ? component.getClassName() : intent.getAction());
                }
                starts.add(new Start(time, info.getReason(), info.getStartType(), info.getPid(),
                        packageName.equals(info.getProcessName()), what));
            }
            return starts;
        }

        @Override
        public List<End> ends() {
            return Build.VERSION.SDK_INT >= 30 ? endsSince30() : new ArrayList<>();
        }

        @RequiresApi(30)
        private static List<End> endsSince30() {
            List<End> ends = new ArrayList<>();
            Context context = Utils.getContext();
            ActivityManager manager = context == null ? null : context.getSystemService(ActivityManager.class);
            if (manager == null) throw new IllegalStateException("no activity manager");
            String packageName = context.getPackageName();
            for (ApplicationExitInfo info : manager.getHistoricalProcessExitReasons(packageName, 0, 0)) {
                String name = info.getProcessName();
                String process = name == null || name.equals(packageName) ? "main"
                        : name.startsWith(packageName + ":") ? name.substring(packageName.length()) : "other";
                ends.add(new End(info.getTimestamp(), info.getPid(), info.getReason(), info.getImportance(), process,
                        info.getDescription()));
            }
            return ends;
        }

        @Override
        public List<JobInfo> jobs() {
            Context context = Utils.getContext();
            JobScheduler scheduler = context == null ? null : context.getSystemService(JobScheduler.class);
            if (scheduler == null) throw new IllegalStateException("no job scheduler");
            return scheduler.getAllPendingJobs();
        }
    }
}
