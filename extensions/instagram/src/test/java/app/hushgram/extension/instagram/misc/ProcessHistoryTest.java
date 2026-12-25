/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.app.ApplicationStartInfo;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.os.Looper;
import android.os.PersistableBundle;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivityManager;

import java.text.SimpleDateFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.PatchFamilyForTests;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.DiagnosticRedactor;

/**
 * The background work part's account of Instagram's processes (#341): what started them on Android 15
 * and up, how they ended on Android 11 and up, how long this run stayed up and in front, and the jobs
 * Instagram has queued with the Battery switch that stops each. A list Android can't give is one line,
 * never a throw.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 30, 37})
public class ProcessHistoryTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final long MINUTE = 60_000L;
    private static final long HOUR = 60 * MINUTE;
    private static final String FETCH = "com.instagram.jobscheduler.bgfetch.scheduler.IgBgFetchSchedulerService";
    private static final String SCAN = "com.instagram.gallery.scanner.MediaScannerJobService";
    /** An account name planted where Instagram could keep one, which the report must never carry. */
    private static final String ACCOUNT = "hushgram_tester";

    private Context context;
    private long now;

    /** Android as a test hands it over: lists it keeps, or a failure for each. */
    private static final class Fake implements ProcessHistory.Platform {
        long now;
        long elapsed = 10 * HOUR;
        int pid = 4242;
        long processStart = 10 * HOUR - 30 * MINUTE;
        final List<ProcessHistory.Start> starts = new ArrayList<>();
        final List<ProcessHistory.End> ends = new ArrayList<>();
        final List<JobInfo> jobs = new ArrayList<>();
        RuntimeException failure;

        Fake(long now) {
            this.now = now;
        }

        void pass(long ms) {
            now += ms;
            elapsed += ms;
        }

        @Override public long now() { return now; }
        @Override public long elapsed() { return elapsed; }
        @Override public int pid() { return pid; }
        @Override public long processStartElapsed() { return processStart; }

        @Override
        public List<ProcessHistory.Start> starts() {
            if (failure != null) throw failure;
            return starts;
        }

        @Override
        public List<ProcessHistory.End> ends() {
            if (failure != null) throw failure;
            return ends;
        }

        @Override
        public List<JobInfo> jobs() {
            if (failure != null) throw failure;
            return jobs;
        }
    }

    @Before
    public void prepare() {
        context = RuntimeEnvironment.getApplication();
        now = System.currentTimeMillis();
        ProcessHistory.forgetForTests();
        ProcessHistory.usePlatformForTests(null);
        saved().edit().clear().commit();
    }

    @After
    public void restore() {
        ProcessHistory.forgetForTests();
        ProcessHistory.usePlatformForTests(null);
        saved().edit().clear().commit();
        Settings.STOP_BACKGROUND_FETCH.resetToDefault();
        PatchFamilyForTests.reset();
        context.getSystemService(JobScheduler.class).cancelAll();
    }

    private android.content.SharedPreferences saved() {
        return context.getSharedPreferences(ProcessHistory.FILE, Context.MODE_PRIVATE);
    }

    private Fake fake() {
        Fake fake = new Fake(now);
        ProcessHistory.usePlatformForTests(fake);
        return fake;
    }

    private static String at(long time) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date(time));
    }

    private JobInfo job(int id, String service, boolean periodic, int network) {
        JobInfo.Builder builder = new JobInfo.Builder(id, new ComponentName(context, service))
                .setRequiredNetworkType(network);
        if (periodic) {
            builder.setPeriodic(6 * HOUR);
        } else {
            builder.setMinimumLatency(10 * MINUTE).setRequiresCharging(true);
        }
        PersistableBundle extras = new PersistableBundle();
        extras.putString("username", ACCOUNT);
        return builder.setExtras(extras).build();
    }

    private static int indexOfStart(List<String> lines, String start) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith(start)) return i;
        }
        return -1;
    }

    private static String lineStarting(List<String> lines, String start) {
        int at = indexOfStart(lines, start);
        assertTrue(start + " in " + lines, at >= 0);
        return lines.get(at);
    }

    /**
     * Android 15 and up: the newest twenty of the main process's starts, newest first, the push
     * process's left out, then a tally of the last day's by reason and of the jobs among them.
     */
    @Test @Config(sdk = 37)
    public void startsAreListedNewestFirstCutToTwentyWithADayTally() {
        Fake fake = fake();
        for (int i = 0; i < 10; i++) {
            fake.starts.add(new ProcessHistory.Start(now - (i + 1) * HOUR, ApplicationStartInfo.START_REASON_JOB,
                    ApplicationStartInfo.START_TYPE_COLD, 100 + i, true, "IgBgFetchSchedulerService"));
        }
        for (int i = 0; i < 5; i++) {
            fake.starts.add(new ProcessHistory.Start(now - (i + 1) * HOUR - 30 * MINUTE,
                    ApplicationStartInfo.START_REASON_PUSH, ApplicationStartInfo.START_TYPE_COLD, 200 + i, true, null));
        }
        for (int i = 0; i < 3; i++) {
            fake.starts.add(new ProcessHistory.Start(now - (i + 1) * 2 * HOUR - 10 * MINUTE,
                    ApplicationStartInfo.START_REASON_LAUNCHER, ApplicationStartInfo.START_TYPE_WARM, 300 + i, true, null));
        }
        for (int i = 0; i < 7; i++) {
            fake.starts.add(new ProcessHistory.Start(now - 2 * 24 * HOUR - i * HOUR,
                    ApplicationStartInfo.START_REASON_ALARM, ApplicationStartInfo.START_TYPE_COLD, 400 + i, true, null));
        }
        fake.starts.add(new ProcessHistory.Start(now - MINUTE, ApplicationStartInfo.START_REASON_BOOT_COMPLETE,
                ApplicationStartInfo.START_TYPE_COLD, 999, false, null));
        fake.jobs.add(job(7, FETCH, true, JobInfo.NETWORK_TYPE_ANY));

        List<String> lines = ProcessHistory.lines();
        int first = indexOfStart(lines, "What started Instagram, newest first (20 of 25):");
        assertTrue(lines.toString(), first >= 0);
        assertEquals("  " + at(now - HOUR) + ", job IgBgFetchSchedulerService, cold", lines.get(first + 1));
        assertEquals("  " + at(now - HOUR - 30 * MINUTE) + ", push, cold", lines.get(first + 2));
        assertEquals("twenty listed, then the tally", "Starts in the last 24 hours: job 10, push 5, launcher 3",
                lines.get(first + 21));
        assertEquals("Jobs that started Instagram in the last 24 hours: IgBgFetchSchedulerService 10 (any network)",
                lines.get(first + 22));
        for (String line : lines) assertFalse("the push process's boot start", line.contains("boot"));
    }

    /** Android 15 and up with nothing kept yet, and no job queued: one line each. */
    @Test @Config(sdk = 37)
    public void emptyListsSaySo() {
        fake();
        List<String> lines = ProcessHistory.lines();
        assertTrue(lines.toString(), lines.contains("What started Instagram: Android has kept no starts yet"));
        assertTrue(lines.toString(), lines.contains("How Instagram's runs ended: Android has kept none yet"));
        assertTrue(lines.toString(), lines.contains("Jobs queued now: none"));
    }

    /** A list Android refuses is one line naming the failure, and the rest of the report still comes. */
    @Test @Config(sdk = 37)
    public void aListThatThrowsIsOneLine() {
        Fake fake = fake();
        fake.failure = new SecurityException("no");
        List<String> lines = ProcessHistory.lines();
        assertEquals(List.of(
                "What started Instagram: couldn't read it (SecurityException)",
                "How Instagram's runs ended: couldn't read it (SecurityException)",
                "Jobs queued now: couldn't read them (SecurityException)"), lines);
    }

    /** Below Android 11 neither list is kept, and the report says so instead of reading them. */
    @Test @Config(sdk = 28)
    public void olderAndroidKeepsNeitherList() {
        Fake fake = fake();
        fake.failure = new IllegalStateException("never asked");
        List<String> lines = ProcessHistory.lines();
        assertTrue(lines.toString(), lines.contains(
                "What started Instagram: this Android version doesn't keep it (Android 15 and up do)"));
        assertTrue(lines.toString(), lines.contains(
                "How Instagram's runs ended: this Android version doesn't keep it (Android 11 and up do)"));
    }

    /**
     * Android 11 and up: how runs ended, from the activity manager, newest ten of them, with how long
     * a main run was up and in front when its note says, and a day's summary of the time behind.
     */
    @Test @Config(sdk = 30)
    public void endsComeFromTheActivityManagerWithEachRunsTimeUp() {
        long started = now - 3 * HOUR;
        saved().edit().putString(ProcessHistory.RUNS, "5101," + started + "," + (5 * MINUTE) + ",1").commit();
        ActivityManager manager = context.getSystemService(ActivityManager.class);
        for (int i = 0; i < 12; i++) {
            shadowOf(manager).addApplicationExitInfo(ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
                    .setProcessName(i == 1 ? context.getPackageName() + ":mqtt" : context.getPackageName())
                    .setPid(5101 + i)
                    .setReason(i == 0 ? ApplicationExitInfo.REASON_LOW_MEMORY : ApplicationExitInfo.REASON_OTHER)
                    .setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED)
                    .setTimestamp(now - 2 * HOUR - i * HOUR)
                    .build());
        }

        List<String> lines = ProcessHistory.lines();
        int first = indexOfStart(lines, "How Instagram's runs ended, newest first (10 of 12):");
        assertTrue(lines.toString(), first >= 0);
        assertEquals("  " + at(now - 2 * HOUR) + ", main, low memory, was cached, up 1 h, 5 min of it in front",
                lines.get(first + 1));
        assertEquals("  " + at(now - 3 * HOUR) + ", :mqtt, ended by Android, was cached", lines.get(first + 2));
        assertEquals("Runs that ended in the last 24 hours: 11, up 1 h in all, 55 min of it with Instagram behind,"
                + " 10 with no start time kept", lines.get(first + 11));
    }

    /**
     * Android 17 ends a process over its memory limit (#1065): from QPR2 with reason 17, before that
     * as REASON_OTHER with "MemoryLimiter:AnonSwap" in its description. Both read as over the limit,
     * the description itself stays out, and every other reason, 18 and a plain REASON_OTHER among
     * them, reads as before.
     */
    @Test @Config(sdk = {30, 37})
    public void memoryLimiterExitsReadAsOverAndroidsMemoryLimit() {
        ActivityManager manager = context.getSystemService(ActivityManager.class);
        int[] reasons = {17, ApplicationExitInfo.REASON_OTHER, ApplicationExitInfo.REASON_OTHER, 18,
                ApplicationExitInfo.REASON_LOW_MEMORY};
        String[] descriptions = {null, "MemoryLimiter:AnonSwap", "killed for some other cause",
                "MemoryLimiter:AnonSwap", "MemoryLimiter:AnonSwap"};
        for (int i = 0; i < reasons.length; i++) {
            shadowOf(manager).addApplicationExitInfo(ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
                    .setProcessName(context.getPackageName())
                    .setPid(6100 + i)
                    .setReason(reasons[i])
                    .setDescription(descriptions[i])
                    .setTimestamp(now - (i + 1) * HOUR)
                    .build());
        }

        List<String> lines = ProcessHistory.lines();
        int first = indexOfStart(lines, "How Instagram's runs ended, newest first (5 of 5):");
        assertTrue(lines.toString(), first >= 0);
        assertEquals("  " + at(now - HOUR) + ", main, over Android's memory limit", lines.get(first + 1));
        assertEquals("  " + at(now - 2 * HOUR) + ", main, over Android's memory limit", lines.get(first + 2));
        assertEquals("  " + at(now - 3 * HOUR) + ", main, ended by Android", lines.get(first + 3));
        assertEquals("  " + at(now - 4 * HOUR) + ", main, reason 18", lines.get(first + 4));
        assertEquals("  " + at(now - 5 * HOUR) + ", main, low memory", lines.get(first + 5));
        for (String line : lines) {
            assertFalse(line, line.contains("AnonSwap"));
            assertFalse(line, line.contains("other cause"));
        }
    }

    /**
     * Each queued job with its timing, network and charging needs, and the Battery switch that stops
     * it: on or off, or not in this build.
     */
    @Test @Config(sdk = 30)
    public void queuedJobsNameTheirNeedsAndTheSwitchThatStopsThem() {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        scheduler.schedule(job(7, FETCH, true, JobInfo.NETWORK_TYPE_ANY));
        scheduler.schedule(job(8, SCAN, false, JobInfo.NETWORK_TYPE_UNMETERED));
        scheduler.schedule(job(9, "com.instagram.other.SomeJobService", false, JobInfo.NETWORK_TYPE_NONE));

        PatchFamilyForTests.carry(PatchFamily.STOP_HEARTBEAT);
        List<String> lines = ProcessHistory.lines();
        int first = indexOfStart(lines, "Jobs queued now (3):");
        assertTrue(lines.toString(), first >= 0);
        assertEquals("  IgBgFetchSchedulerService, periodic every 6 h, any network"
                + " (Battery: Stop background feed refresh, off)", lines.get(first + 1));
        assertEquals("  MediaScannerJobService, one-off, waits at least 10 min, unmetered network, while charging"
                + " (Battery: Stop background photo scans, off)", lines.get(first + 2));
        assertEquals("  SomeJobService, one-off, waits at least 10 min, while charging", lines.get(first + 3));

        Settings.STOP_BACKGROUND_FETCH.save(true);
        assertTrue(lineStarting(ProcessHistory.lines(), "  IgBgFetchSchedulerService").endsWith(
                "(Battery: Stop background feed refresh, on)"));

        PatchFamilyForTests.carry(PatchFamily.SAVED_ON_PROFILE);
        assertTrue(lineStarting(ProcessHistory.lines(), "  IgBgFetchSchedulerService").endsWith(
                "(Battery: Stop background feed refresh, not in this build)"));
    }

    /**
     * This run is noted as it starts, its time in front counted once nothing has resumed for a moment,
     * and the note outlives a restart for the next run's report.
     */
    @Test @Config(sdk = 30)
    public void thisRunIsNotedAndOutlivesARestart() {
        Fake fake = fake();
        ProcessHistory.begin();
        ProcessHistory.front();
        fake.pass(5 * MINUTE);
        ProcessHistory.behind();
        ProcessHistory.front();
        fake.pass(MINUTE);
        ProcessHistory.behind();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ProcessHistory.SETTLE_MS));
        fake.pass(10 * MINUTE);

        long started = now - 30 * MINUTE;
        assertEquals("This run of Instagram: started " + at(started) + ", up 46 min, 6 min of it in front",
                ProcessHistory.lines().get(0));
        assertEquals("4242," + started + "," + (6 * MINUTE) + ",1", saved().getString(ProcessHistory.RUNS, null));

        ProcessHistory.forgetForTests();
        Fake next = fake();
        next.now = now + HOUR;
        next.pid = 4343;
        next.processStart = next.elapsed;
        ProcessHistory.begin();
        assertEquals("4242," + started + "," + (6 * MINUTE) + ",1;4343," + (now + HOUR) + ",0,0",
                saved().getString(ProcessHistory.RUNS, null));
        next.ends.add(new ProcessHistory.End(now + 50 * MINUTE, 4242, ApplicationExitInfo.REASON_USER_REQUESTED,
                ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED, "main"));
        assertTrue(ProcessHistory.lines().contains("  " + at(now + 50 * MINUTE)
                + ", main, closed by you, was cached, up 1 h 20 min, 6 min of it in front"));
    }

    /** No account name reaches the report, wherever Instagram keeps one, and every line comes through redaction whole. */
    @Test @Config(sdk = 37)
    public void theReportHoldsNoAccountNameAndSurvivesRedaction() {
        Fake fake = fake();
        ProcessHistory.begin();
        fake.starts.add(new ProcessHistory.Start(now - HOUR, ApplicationStartInfo.START_REASON_JOB,
                ApplicationStartInfo.START_TYPE_COLD, 100, true, "IgBgFetchSchedulerService"));
        fake.ends.add(new ProcessHistory.End(now - 30 * MINUTE, 100, ApplicationExitInfo.REASON_FREEZER,
                ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE, "main"));
        fake.jobs.add(job(7, FETCH, true, JobInfo.NETWORK_TYPE_ANY));
        fake.jobs.add(job(8, SCAN, false, JobInfo.NETWORK_TYPE_CELLULAR));

        List<String> lines = ProcessHistory.lines();
        assertTrue(lines.toString(), lines.size() > 8);
        for (String line : lines) {
            assertFalse(line, line.contains(ACCOUNT));
            assertEquals(line, DiagnosticRedactor.redact(line));
        }
        assertTrue(lines.toString(), lines.contains("  " + at(now - 30 * MINUTE)
                + ", main, freezer, was running a service, up 30 min"));
    }
}
