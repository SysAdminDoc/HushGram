/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ContentProvider;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Looper;
import android.provider.MediaStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/**
 * A save the person can watch and stop: from the moment it starts, a notification with how far it
 * has got and a Cancel button; gone when the save ends; and after a cancel, or after Android ended
 * the process half way, nothing left in the cache or the gallery.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class SaveProgressTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private static final long MIB = 1024L * 1024L;

    /** An ftyp box the sniff reads as an MP4 video; the made-up bytes that follow don't matter. */
    private static final byte[] MP4_HEAD = {
        0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'm', 'p', '4', '2',
        0, 0, 0, 0, 'm', 'p', '4', '2', 'i', 's', 'o', 'm',
    };

    private final CountDownLatch release = new CountDownLatch(1);
    private LocalServer server;
    private MediaUrlPolicy policy;
    private Context context;
    private Gallery gallery;
    private final CountingStream published = new CountingStream();

    @Before
    public void setUp() throws IOException {
        server = new LocalServer();
        int port = server.port();
        policy = new MediaUrlPolicy(host -> new InetAddress[] { InetAddress.getByName("10.9.8.7") }) {
            @Override
            Refusal refusal(URL url) {
                if (url.getHost().equals("127.0.0.1") && url.getPort() == port) return null;
                return super.refusal(url);
            }
        };
        context = RuntimeEnvironment.getApplication();
        context.getApplicationInfo().targetSdkVersion = 37;
        // A save of one file reads its policy through MediaSave, as every save does.
        MediaSave.policyForTests = policy;
        gallery = Robolectric.setupContentProvider(Gallery.class, MediaStore.AUTHORITY);
        LogBufferManager.clearLogBuffer();
        // Every save here is the first of its process, as a save after a restart would be.
        SaveLeftovers.forgetSweepForTests();
    }

    @After
    public void tearDown() throws Exception {
        release.countDown();
        server.close();
        MediaSave.policyForTests = null;
        LogBufferManager.clearLogBuffer();
        app.hushgram.extension.shared.Utils.awaitBackgroundTasksForTests();
        SaveLeftovers.forgetSweepForTests();
    }

    /** A save on the feature's own worker, as a tap starts one, of [path] into the gallery. */
    private Thread save(String path) {
        return save(path, new CompletableFuture<>());
    }

    /** The same, completing [ended] with the save's result as it ends. */
    private Thread save(String path, CompletableFuture<Downloader.Result> ended) {
        MediaSave.Job job = MediaSave.fileJob(context, server.origin() + path, Downloader.Kind.VIDEO);
        return MediaSave.start(context, true, (writer, progress) -> {
            Downloader.Result result = job.run(writer, progress);
            ended.complete(result);
            return result;
        });
    }

    private void finish(Thread worker) throws InterruptedException {
        worker.join(30_000);
        assertFalse("the save never finished", worker.isAlive());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static NotificationManager notifications() {
        return RuntimeEnvironment.getApplication().getSystemService(NotificationManager.class);
    }

    /** The save's notification, or null when none is showing. */
    private static Notification saveNotification() {
        for (Notification shown : Shadows.shadowOf(notifications()).getAllNotifications()) {
            if (SaveControl.CHANNEL.equals(shown.getChannelId())) return shown;
        }
        return null;
    }

    /** The notification a save that went well left to open its file, or null. */
    private static Notification savedNotification() {
        for (android.service.notification.StatusBarNotification up : notifications().getActiveNotifications()) {
            if (SaveControl.SAVED_TAG.equals(up.getTag())) return up.getNotification();
        }
        return null;
    }

    private static Notification waitForNotification(Predicate<Notification> wanted, String what)
            throws InterruptedException {
        long until = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < until) {
            Notification shown = saveNotification();
            if (shown != null && wanted.test(shown)) return shown;
            Thread.sleep(50);
        }
        throw new AssertionError("the notification never showed " + what + ": " + describe(saveNotification()));
    }

    private static String describe(Notification shown) {
        if (shown == null) return "none";
        return shown.extras.getCharSequence(Notification.EXTRA_TITLE) + " | "
                + shown.extras.getCharSequence(Notification.EXTRA_TEXT) + " | "
                + shown.extras.getInt(Notification.EXTRA_PROGRESS) + "/" + shown.extras.getInt(Notification.EXTRA_PROGRESS_MAX)
                + (shown.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE) ? " indeterminate" : "");
    }

    private static boolean moving(Notification shown) {
        return !shown.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
                && shown.extras.getInt(Notification.EXTRA_PROGRESS) > 0;
    }

    private int workFiles() {
        String[] left = DashSave.workFolder(context).list();
        return left == null ? 0 : left.length;
    }

    private static int saveId(Notification shown) {
        Intent sent = Shadows.shadowOf(shown.actions[0].actionIntent).getSavedIntent();
        return sent.getIntExtra(SaveControl.EXTRA_ID, -1);
    }

    /** A save that holds until [gate] opens, noting its [number] in [began] as it starts. */
    private static MediaSave.Job held(int number, List<Integer> began, CountDownLatch gate) {
        return (writer, progress) -> {
            began.add(number);
            try {
                gate.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Downloader.Result.fail(Downloader.Status.BUILD_ERROR, "held by the test");
        };
    }

    private static void waitFor(java.util.function.BooleanSupplier done, java.util.function.Supplier<String> what)
            throws InterruptedException {
        long until = System.currentTimeMillis() + 20_000;
        while (!done.getAsBoolean()) {
            if (System.currentTimeMillis() > until) throw new AssertionError(what.get());
            Thread.sleep(20);
        }
    }

    private static int waitingNotifications() {
        int waiting = 0;
        for (Notification shown : Shadows.shadowOf(notifications()).getAllNotifications()) {
            CharSequence text = shown.extras.getCharSequence(Notification.EXTRA_TEXT);
            if (text != null && "Waiting for the saves before it".contentEquals(text)) waiting++;
        }
        return waiting;
    }

    /**
     * A tap while three saves ran failed with Download failed, so a quick run of taps lost saves.
     * It waits its turn now: its toast and notification say so and name the account, it starts
     * when a save before it ends, in the order it was asked for, and a Cancel while it waits stops
     * it before it fetches anything (#792).
     */
    @Test
    public void aSavePastTheRunningOnesWaitsItsTurnInOrder() throws Exception {
        int total = MediaSave.MAX_IN_FLIGHT + 3;
        List<Integer> began = java.util.Collections.synchronizedList(new ArrayList<>());
        List<CountDownLatch> gates = new ArrayList<>();
        List<Thread> workers = new ArrayList<>();
        try {
            for (int number = 0; number < total; number++) {
                CountDownLatch gate = new CountDownLatch(1);
                gates.add(gate);
                workers.add(MediaSave.start(context, true, PostDetails.of(null, "poster" + number, null),
                        held(number, began, gate)));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals("save " + number + "'s toast",
                        number < MediaSave.MAX_IN_FLIGHT
                                ? "Saving from @" + L10n.isolate("poster" + number) + "..."
                                : "Queued: @" + L10n.isolate("poster" + number),
                        ShadowToast.getTextOfLatestToast());
            }
            for (Thread worker : workers) assertNotNull("a save past the running ones was refused", worker);
            waitFor(() -> began.size() == MediaSave.MAX_IN_FLIGHT, () -> "the first three never started: " + began);
            assertEquals("waiting", 3, MediaSave.savesQueued());
            assertEquals("each waiting save's notification says it waits", 3, waitingNotifications());

            List<SaveControl.Running> listed = SaveControl.running();
            assertEquals(total, listed.size());
            assertEquals("Downloads lists the last one as waiting", SaveControl.Phase.WAITING, listed.get(total - 1).phase);
            assertEquals("Waiting for the saves before it", SaveControl.status(listed.get(total - 1)));
            assertTrue(SaveControl.cancel(listed.get(total - 1).id));

            // The first save ends: the oldest waiting one takes its turn, and the next still waits.
            gates.get(0).countDown();
            waitFor(() -> began.contains(3), () -> "the first waiting save never started: " + began);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertFalse("a save that said Queued said it started too", ShadowToast.showedToast(
                    "Saving from @" + L10n.isolate("poster3") + "..."));
            Thread.sleep(300);
            assertFalse("the second waiting save started out of turn: " + began, began.contains(4));
            gates.get(1).countDown();
            waitFor(() -> began.contains(4), () -> "the second waiting save never started: " + began);
        } finally {
            for (CountDownLatch gate : gates) gate.countDown();
        }
        for (Thread worker : workers) finish(worker);
        assertFalse("the save cancelled while it waited still ran: " + began, began.contains(5));
        assertEquals(total - 1, began.size());
        assertEquals(0, MediaSave.savesInFlight());
    }

    /**
     * A save waiting its turn is listed like a running one, so the next start says it stopped if
     * Android ends Instagram first, and it's crossed off once it starts or is cancelled (#792).
     */
    @Test
    public void aWaitingSaveIsListedUntilItsTurnComes() throws Exception {
        int total = MediaSave.MAX_IN_FLIGHT + 2;
        List<Integer> began = java.util.Collections.synchronizedList(new ArrayList<>());
        CountDownLatch gate = new CountDownLatch(1);
        List<Thread> workers = new ArrayList<>();
        try {
            for (int number = 0; number < total; number++) {
                workers.add(MediaSave.start(context, true, held(number, began, gate)));
            }
            waitFor(() -> began.size() == MediaSave.MAX_IN_FLIGHT, () -> "the first three never started: " + began);
            app.hushgram.extension.shared.Utils.awaitBackgroundTasksForTests();
            assertEquals("the waiting saves aren't listed", total, activeJobs().size());
            assertTrue(SaveControl.cancel(SaveControl.running().get(total - 1).id));
        } finally {
            gate.countDown();
        }
        for (Thread worker : workers) finish(worker);
        assertEquals(total - 1, began.size());
        assertTrue("a save's place on the list outlived it", activeJobs().isEmpty());
    }

    private java.util.Set<String> activeJobs() {
        return context.getSharedPreferences("hushgram_saves", Context.MODE_PRIVATE)
                .getStringSet("active_jobs", new java.util.HashSet<>());
    }

    /**
     * Past the running saves and a full line, a tap says the line is full instead of saving. The
     * line was twenty long, and a person saving many in a row filled it (#792): now the hundredth
     * waits and the hundred and first is refused, with its toast and log line. A waiting save's
     * worker is made but doesn't start before its turn, each one is on the list and in Downloads,
     * and only the first twenty post a notification, so the line leaves Instagram room for its own.
     */
    @Test
    public void aSavePastAFullLineSaysSo() throws Exception {
        assertEquals(100, MediaSave.MAX_QUEUED);
        CountDownLatch gate = new CountDownLatch(1);
        List<Integer> began = java.util.Collections.synchronizedList(new ArrayList<>());
        List<Thread> workers = new ArrayList<>();
        int admitted = MediaSave.MAX_IN_FLIGHT + 100;
        try {
            for (int number = 0; number < admitted; number++) {
                Thread worker = MediaSave.start(context, true, held(number, began, gate));
                assertNotNull("save " + number + " was refused", worker);
                workers.add(worker);
                // Taps come one at a time: each waiting save's place goes on the list before the next.
                app.hushgram.extension.shared.Utils.awaitBackgroundTasksForTests();
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("the hundredth waits", "Queued", ShadowToast.getTextOfLatestToast());
            assertEquals(100, MediaSave.savesQueued());
            waitFor(() -> began.size() == MediaSave.MAX_IN_FLIGHT, () -> "the first three never started: " + began);
            int started = 0;
            for (Thread worker : workers) if (worker.getState() != Thread.State.NEW) started++;
            assertEquals("a waiting save's worker started before its turn", MediaSave.MAX_IN_FLIGHT, started);
            assertEquals("waiting saves with a notification", MediaSave.MAX_WAITING_SHOWN, waitingNotifications());
            assertEquals("save notifications in all", MediaSave.MAX_IN_FLIGHT + MediaSave.MAX_WAITING_SHOWN,
                    saveNotifications());
            List<SaveControl.Running> listed = SaveControl.running();
            assertEquals("Downloads lists every save", admitted, listed.size());
            assertEquals("Downloads lists the hundredth as waiting", SaveControl.Phase.WAITING,
                    listed.get(admitted - 1).phase);
            assertEquals("a waiting save isn't on the list", admitted, activeJobs().size());

            LogBufferManager.clearLogBuffer();
            assertNull("the hundred and first started", MediaSave.start(context, true, held(-1, began, gate)));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("Not saved: 100 saves are already waiting", ShadowToast.getTextOfLatestToast());
            String report = LogBufferManager.buildExportText();
            assertTrue(report, report.contains("save not queued: 100 already waiting"));
            assertEquals(100, MediaSave.savesQueued());
        } finally {
            gate.countDown();
            drained(workers);
        }
        for (Thread worker : workers) finish(worker);
        assertFalse("the refused save ran", began.contains(-1));
        assertEquals(admitted, began.size());
        assertEquals(0, MediaSave.savesInFlight());
    }

    /**
     * A full line drains to empty in the order it was asked for, with never more than three saves
     * running. The save at the back waited while its address expired: it fails the way any save of
     * an expired address does, with its toast and log line, and the line is free again (#792).
     */
    @Test
    public void aFullLineDrainsInOrderWithThreeRunning() throws Exception {
        int total = MediaSave.MAX_IN_FLIGHT + 100;
        int last = total - 1;
        byte[] refusal = "<html>URL signature expired</html>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        server.serve("/expired.mp4", 403, "text/html", refusal, refusal.length);
        List<Integer> began = java.util.Collections.synchronizedList(new ArrayList<>());
        AtomicInteger running = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        CountDownLatch[] gates = new CountDownLatch[total];
        CompletableFuture<Downloader.Result> expired = new CompletableFuture<>();
        List<Thread> workers = new ArrayList<>();
        try {
            for (int number = 0; number < total; number++) {
                MediaSave.Job job;
                if (number == last) {
                    job = MediaSave.fileJob(context, server.origin() + "/expired.mp4", Downloader.Kind.VIDEO);
                } else {
                    gates[number] = new CountDownLatch(1);
                    job = held(number, new ArrayList<>(), gates[number]);
                }
                workers.add(MediaSave.start(context, true,
                        counted(number, began, running, most, job, number == last ? expired : null)));
                app.hushgram.extension.shared.Utils.awaitBackgroundTasksForTests();
            }
            for (Thread worker : workers) assertNotNull("a save in a full line was refused", worker);
            assertEquals(100, MediaSave.savesQueued());
            waitFor(() -> began.size() == MediaSave.MAX_IN_FLIGHT, () -> "the first three never started: " + began);
            int firstUnshown = SaveControl.running().get(MediaSave.MAX_IN_FLIGHT + MediaSave.MAX_WAITING_SHOWN).id;
            assertNull("a save past the first twenty waiting posted a notification",
                    Shadows.shadowOf(notifications()).getNotification(SaveControl.TAG, firstUnshown));

            // One at a time, oldest first, so the next to start is known.
            for (int number = 0; number < last; number++) {
                int before = began.size();
                gates[number].countDown();
                if (before < total) waitFor(() -> began.size() > before, () -> "the line stopped: " + began);
                if (number == MediaSave.MAX_WAITING_SHOWN) {
                    assertNotNull("a save that waited without a notification got none on its turn",
                            Shadows.shadowOf(notifications()).getNotification(SaveControl.TAG, firstUnshown));
                }
            }
        } finally {
            for (CountDownLatch gate : gates) if (gate != null) gate.countDown();
            drained(workers);
        }
        for (Thread worker : workers) finish(worker);

        // The first three start together, each on its own worker, so which of them gets going first
        // is up to the threads. Every save after them starts on its turn, in the order asked.
        assertEquals("not every save started: " + began, total, began.size());
        java.util.Set<Integer> together = new java.util.HashSet<>();
        for (int number = 0; number < MediaSave.MAX_IN_FLIGHT; number++) together.add(number);
        assertEquals("the first saves to start", together,
                new java.util.HashSet<>(began.subList(0, MediaSave.MAX_IN_FLIGHT)));
        List<Integer> asked = new ArrayList<>();
        for (int number = MediaSave.MAX_IN_FLIGHT; number < total; number++) asked.add(number);
        assertEquals("the waiting saves started out of order", asked,
                new ArrayList<>(began.subList(MediaSave.MAX_IN_FLIGHT, total)));
        assertEquals("more than three saves ran at once", MediaSave.MAX_IN_FLIGHT, most.get());
        assertEquals(Downloader.Status.EXPIRED, expired.get(20, TimeUnit.SECONDS).status);
        String report = LogBufferManager.buildExportText();
        assertTrue(report, report.contains("MediaSave | ERROR | save finished: EXPIRED (the server answered 403)"));
        // Every result toast waits its turn with Android, the last one's too.
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMinutes(10));
        assertTrue("the expired save's toast never showed",
                ShadowToast.showedToast("Link expired. Reopen the item and try again."));

        assertEquals(0, MediaSave.savesInFlight());
        assertEquals(0, MediaSave.savesQueued());
        assertTrue("Downloads still lists a save", SaveControl.running().isEmpty());
        assertTrue("a save's place on the list outlived it", activeJobs().isEmpty());
        assertNull("a notification outlived its save: " + describe(saveNotification()), saveNotification());
        List<Integer> after = java.util.Collections.synchronizedList(new ArrayList<>());
        Thread next = MediaSave.start(context, true, held(0, after, new CountDownLatch(0)));
        assertEquals("a tap after the line drained waited", 0, MediaSave.savesQueued());
        finish(next);
        assertEquals(1, after.size());
    }

    /**
     * Runs [job] as save [number], noting in [began] when it starts and in [most] the most saves
     * running at once, and completing [ended], when there is one, with its result.
     */
    private static MediaSave.Job counted(int number, List<Integer> began, AtomicInteger running, AtomicInteger most,
            MediaSave.Job job, CompletableFuture<Downloader.Result> ended) {
        return (writer, progress) -> {
            began.add(number);
            most.accumulateAndGet(running.incrementAndGet(), Math::max);
            try {
                Downloader.Result result = job.run(writer, progress);
                if (ended != null) ended.complete(result);
                return result;
            } finally {
                running.decrementAndGet();
            }
        };
    }

    /**
     * Waits for every save in [workers] to end, the refused ones (null) left out, so a test that
     * fails partway still leaves the line empty for the next one. It asserts nothing, so the
     * failure that brought it here is the one reported.
     */
    private static void drained(List<Thread> workers) throws InterruptedException {
        for (Thread worker : workers) if (worker != null) worker.join(30_000);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static int saveNotifications() {
        int shown = 0;
        for (Notification notification : Shadows.shadowOf(notifications()).getAllNotifications()) {
            if (SaveControl.CHANNEL.equals(notification.getChannelId())) shown++;
        }
        return shown;
    }

    @Test
    @Config(sdk = {28, 30, 37})
    public void aSaveShowsItsProgressAtOnceAndCancelStopsIt() throws Exception {
        cancelFromTheNotification();
    }

    /** From Android 13 the receiver isn't exported: the button still reaches it. */
    @Test
    @Config(sdk = {34, 37})
    public void cancelReachesTheSaveOnAndroid14Too() throws Exception {
        cancelFromTheNotification();
    }

    private void cancelFromTheNotification() throws Exception {
        server.serveGenerated("/big.mp4", "video/mp4", MP4_HEAD, 100 * MIB, 4 * MIB, release);
        Thread worker = save("/big.mp4");

        // Straight away, before a byte arrives: nothing queues a save.
        Notification started = saveNotification();
        assertNotNull("no notification when the save started", started);
        assertEquals("Saving a video", String.valueOf(started.extras.getCharSequence(Notification.EXTRA_TITLE)));
        assertEquals(1, started.actions.length);
        assertEquals("Cancel", String.valueOf(started.actions[0].title));

        // Then how far it has got, against the 100 MiB the server announced.
        Notification moving = waitForNotification(SaveProgressTest::moving, "progress");
        String text = String.valueOf(moving.extras.getCharSequence(Notification.EXTRA_TEXT));
        assertTrue(text, text.endsWith(" of 100 MB"));
        assertEquals(100, moving.extras.getInt(Notification.EXTRA_PROGRESS_MAX));

        // A Cancel without this process's token is somebody else's broadcast and changes nothing.
        int id = saveId(moving);
        context.sendBroadcast(new Intent(SaveControl.ACTION_CANCEL).setPackage(context.getPackageName())
                .putExtra(SaveControl.EXTRA_ID, id));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        Thread.sleep(400);
        assertTrue("a Cancel with no token stopped the save", worker.isAlive());

        // The button.
        moving.actions[0].actionIntent.send();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        finish(worker);

        assertEquals("Save canceled", ShadowToast.getTextOfLatestToast());
        assertNull("the notification outlived the save: " + describe(saveNotification()), saveNotification());
        assertEquals("a cancelled save made a gallery row", 0, gallery.inserts.size());
        assertEquals("a cancelled save left work files", 0, workFiles());
        String report = LogBufferManager.buildExportText();
        assertTrue(report, report.contains("save " + id + " cancelled from its notification"));
        assertTrue(report, report.contains("save finished: CANCELLED"));
        assertFalse("a cancel was logged as an error:\n" + report, report.contains("ERROR | save finished: CANCELLED"));
    }

    /**
     * Each save's button stops that save. Given one request code for every button, Android updates
     * the one intent to the newest save's number, and the first notification's Cancel stops the
     * second save while the first goes on.
     */
    @Test
    public void cancelOnOneOfTwoSavesStopsThatOne() throws Exception {
        server.serveGenerated("/one.mp4", "video/mp4", MP4_HEAD, 16 * MIB, MIB, release);
        server.serveGenerated("/two.mp4", "video/mp4", MP4_HEAD, 16 * MIB, MIB, release);
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(gallery.videoUri(1), published);
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(gallery.videoUri(2), published);
        CompletableFuture<Downloader.Result> firstEnded = new CompletableFuture<>();
        CompletableFuture<Downloader.Result> secondEnded = new CompletableFuture<>();
        Thread first = save("/one.mp4", firstEnded);
        Thread second = save("/two.mp4", secondEnded);
        List<Integer> ids = new ArrayList<>();
        for (android.service.notification.StatusBarNotification up : notifications().getActiveNotifications()) {
            if (SaveControl.TAG.equals(up.getTag())) ids.add(up.getId());
        }
        java.util.Collections.sort(ids);
        assertEquals("two saves, two notifications: " + ids, 2, ids.size());
        Notification firstShown = Shadows.shadowOf(notifications()).getNotification(SaveControl.TAG, ids.get(0));
        assertEquals("the first save's button names another save", (int) ids.get(0), saveId(firstShown));
        assertEquals((int) ids.get(1),
                saveId(Shadows.shadowOf(notifications()).getNotification(SaveControl.TAG, ids.get(1))));

        firstShown.actions[0].actionIntent.send();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(shown(SaveControl.TAG, ids.get(0)));
        assertTrue("the second save's notification went with the first", shown(SaveControl.TAG, ids.get(1)));

        // The server sends everything it held back, so a save that Cancel didn't stop runs to the
        // end and saves. What decides the test is how each save ended, not how soon: a join of a
        // fixed length once failed a save that did stop, only later than a busy machine allowed.
        release.countDown();
        assertEquals("Cancel on the first save's notification didn't stop it",
                Downloader.Status.CANCELLED, firstEnded.get(60, TimeUnit.SECONDS).status);
        assertEquals("Cancel on the first save's notification stopped the second",
                Downloader.Status.OK, secondEnded.get(60, TimeUnit.SECONDS).status);
        finish(first);
        finish(second);
    }

    /**
     * A Cancel pressed as the save opens its connection. Its close came before the connection
     * existed and closed nothing, on the JDK and on Android alike, so the save went on to wait for
     * an answer for as long as the read timeout allowed. The test server answers one connection at
     * a time, and here it's busy with another fetch, the way it was when two saves ran at once and
     * the second got in first.
     */
    @Test
    public void aCancelAsTheConnectionOpensStopsASaveTheServerHasNotAnswered() throws Exception {
        server.serveHeld("/busy.mp4", "video/mp4", MP4_HEAD, 2 * MIB, MIB, release);
        server.serveGenerated("/late.mp4", "video/mp4", MP4_HEAD, 2 * MIB, Long.MAX_VALUE, null);
        // No read timeout: a save that waits for the answer waits until the server is free.
        Downloader.readTimeoutMs = 0;
        File other = File.createTempFile("busy", ".part", context.getCacheDir());
        Thread busy = new Thread(() -> Downloader.fetch(server.origin() + "/busy.mp4", Downloader.Kind.VIDEO, other,
                policy, Downloader.MAX_BYTES, Downloader.SILENT));
        busy.setDaemon(true);
        try {
            busy.start();
            long until = System.currentTimeMillis() + 20_000;
            while (server.hits("/busy.mp4") == 0 && System.currentTimeMillis() < until) Thread.sleep(20);
            assertEquals("the server never took the other fetch", 1, server.hits("/busy.mp4"));

            CompletableFuture<Downloader.Result> ended = new CompletableFuture<>();
            MediaSave.Job job = MediaSave.fileJob(context, server.origin() + "/late.mp4", Downloader.Kind.VIDEO);
            Thread worker = MediaSave.start(context, true, (writer, progress) -> {
                SaveControl.Save save = (SaveControl.Save) progress;
                CountDownLatch closed = new CountDownLatch(1);
                Downloader.Result result = job.run(writer, new Downloader.Progress() {
                    @Override public void transferred(long done, long total) {
                        save.transferred(done, total);
                    }

                    // Cancel is pressed here, and its close runs before the connection opens.
                    @Override public void reading(Runnable close) {
                        save.reading(() -> {
                            close.run();
                            closed.countDown();
                        });
                        SaveControl.cancel(save.id);
                        try {
                            closed.await(20, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }

                    @Override public boolean cancelled() {
                        return save.cancelled();
                    }
                });
                ended.complete(result);
                return result;
            });

            assertEquals("a save cancelled as its connection opened waited for the server",
                    Downloader.Status.CANCELLED, ended.get(30, TimeUnit.SECONDS).status);
            finish(worker);
            assertEquals("Save canceled", ShadowToast.getTextOfLatestToast());
            assertEquals(0, gallery.inserts.size());
        } finally {
            release.countDown();
            busy.join(30_000);
            Downloader.readTimeoutMs = 20_000;
            Downloader.delete(other);
        }
    }

    /**
     * From Android 13 the Cancel receiver is registered as not exported. Instagram targets a newer
     * Android than 14, where a receiver registered with no flag throws, and every Cancel button
     * then did nothing.
     *
     * <p>Android 13 itself is checked by setting SDK_INT here rather than with an sdk 33 config:
     * that sandbox is ColdStartHooksTest's alone, and a class that shares it sets the context
     * before that test runs.
     */
    @Test
    @Config(sdk = 34)
    public void fromAndroid13TheCancelReceiverIsNotExported() {
        assertEquals(java.util.Collections.singletonList(Context.RECEIVER_NOT_EXPORTED), receiverRegistrations());
        int sdk = android.os.Build.VERSION.SDK_INT;
        try {
            org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build.VERSION.class, "SDK_INT", 33);
            assertEquals(java.util.Collections.singletonList(Context.RECEIVER_NOT_EXPORTED), receiverRegistrations());
        } finally {
            org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build.VERSION.class, "SDK_INT", sdk);
        }
    }

    @Test @Config(sdk = 37)
    public void onAndroid17TheCancelReceiverIsNotExported() {
        assertEquals(37, android.os.Build.VERSION.SDK_INT);
        assertEquals(java.util.Collections.singletonList(Context.RECEIVER_NOT_EXPORTED), receiverRegistrations());
    }

    /** Below Android 13 there's no flag to give, and the token keeps other apps' broadcasts out. */
    @Test
    @Config(sdk = {28, 30})
    public void belowAndroid13TheCancelReceiverIsRegisteredWithNoFlag() {
        assertEquals(java.util.Collections.singletonList(-1), receiverRegistrations());
    }

    /** The flags each receiver a save registers is given, -1 for a registration with none. */
    private List<Integer> receiverRegistrations() {
        List<Integer> flags = new ArrayList<>();
        Context recording = new android.content.ContextWrapper(context) {
            @Override
            public Intent registerReceiver(android.content.BroadcastReceiver receiver, android.content.IntentFilter filter) {
                flags.add(-1);
                return super.registerReceiver(receiver, filter);
            }

            @Override
            public Intent registerReceiver(android.content.BroadcastReceiver receiver, android.content.IntentFilter filter,
                    int given) {
                flags.add(given);
                return super.registerReceiver(receiver, filter, given);
            }
        };
        SaveControl.begin(recording, true).end();
        return flags;
    }

    @Test
    @Config(sdk = {30, 37})
    public void aFinishedSaveTakesItsNotificationAwayAndLeavesNoRowPending() throws Exception {
        long size = 8 * MIB;
        server.serveGenerated("/whole.mp4", "video/mp4", MP4_HEAD, size, Long.MAX_VALUE, null);
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(gallery.videoUri(1), published);

        finish(save("/whole.mp4"));

        assertEquals("Saved to " + L10n.isolate("Movies/Instagram"), ShadowToast.getTextOfLatestToast());
        assertNull("the notification outlived the save", saveNotification());
        assertEquals(size, published.count.get());
        assertEquals(Integer.valueOf(0), gallery.rows.get(1L).getAsInteger(MediaStore.MediaColumns.IS_PENDING));
        assertTrue("a published row is still on the pending list", pendingList().isEmpty());
        assertEquals(0, workFiles());
    }

    /**
     * A save that went well leaves a notification on a channel of its own, which opens the file in
     * a viewer with a tap and goes when tapped or swiped. With Save quietly on it leaves none.
     */
    @Test
    @Config(sdk = {30, 37})
    public void aFinishedSaveLeavesANotificationThatOpensTheFile() throws Exception {
        server.serveGenerated("/whole.mp4", "video/mp4", MP4_HEAD, 256 * 1024, Long.MAX_VALUE, null);
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(gallery.videoUri(1), published);

        finish(save("/whole.mp4"));

        assertNull("the progress notification outlived the save", saveNotification());
        Notification left = savedNotification();
        assertNotNull("no notification to open the save", left);
        assertEquals(SaveControl.SAVED_CHANNEL, left.getChannelId());
        assertEquals("Video saved", String.valueOf(left.extras.getCharSequence(Notification.EXTRA_TITLE)));
        assertEquals("Saved to " + L10n.isolate("Movies/Instagram"),
                String.valueOf(left.extras.getCharSequence(Notification.EXTRA_TEXT)));
        assertTrue("it stays after a tap", (left.flags & Notification.FLAG_AUTO_CANCEL) != 0);
        assertEquals("it can't be swiped away", 0, left.flags & Notification.FLAG_ONGOING_EVENT);
        assertTrue(Shadows.shadowOf(left.contentIntent).isActivityIntent());
        Intent open = Shadows.shadowOf(left.contentIntent).getSavedIntent();
        assertEquals(Intent.ACTION_VIEW, open.getAction());
        assertEquals(gallery.videoUri(1), open.getData());
        assertEquals("video/mp4", open.getType());
        assertTrue("the viewer can't read it", (open.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        NotificationChannel channel = notifications().getNotificationChannel(SaveControl.SAVED_CHANNEL);
        assertEquals("HushGram finished saves", String.valueOf(channel.getName()));
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.getImportance());
        // The next start's sweep of stopped saves leaves it.
        assertEquals(0, SaveControl.removeStale(context));
        assertNotNull(savedNotification());

        notifications().cancelAll();
        Settings.DOWNLOAD_QUIET.save(true);
        try {
            Shadows.shadowOf(context.getContentResolver()).registerOutputStream(gallery.videoUri(2), published);
            finish(save("/whole.mp4"));
            assertEquals(Integer.valueOf(0), gallery.rows.get(2L).getAsInteger(MediaStore.MediaColumns.IS_PENDING));
            assertNull("Save quietly left a notification", savedNotification());
        } finally {
            Settings.DOWNLOAD_QUIET.resetToDefault();
        }
    }

    /**
     * The notification says whose save it is, or the file's name when the template gives one that
     * doesn't wait for the clock with the account in its header, and the toast at the end names the
     * account too (#1196, #1115).
     */
    @Test
    public void aSaveNamesItsAccountOrFileWhileItRunsAndWhenItEnds() throws Exception {
        PostDetails post = new PostDetails("101", "natgeo", new java.util.Date(1_780_000_000_000L));
        server.serveGenerated("/big.mp4", "video/mp4", MP4_HEAD, 100 * MIB, 4 * MIB, release);
        MediaSave.Job job = MediaSave.fileJob(context, server.origin() + "/big.mp4", Downloader.Kind.VIDEO);
        Thread worker = MediaSave.start(context, true, post, job);
        assertEquals("@natgeo", String.valueOf(saveNotification().extras.getCharSequence(Notification.EXTRA_TITLE)));
        assertEquals("Saving a video",
                String.valueOf(saveNotification().extras.getCharSequence(Notification.EXTRA_SUB_TEXT)));
        assertTrue(SaveControl.cancel(SaveControl.running().get(0).id));
        finish(worker);
        assertNull("a cancelled save left a notification to open", savedNotification());

        Settings.FILENAME_TEMPLATE.save("{owner}_{video_id}");
        assertEquals("natgeo_101", MediaSave.label(true, false, post));
        // Under a file's name the header names the account it's from as well.
        worker = MediaSave.start(context, true, post, job);
        assertEquals("natgeo_101", String.valueOf(saveNotification().extras.getCharSequence(Notification.EXTRA_TITLE)));
        assertEquals("Saving a video from @" + L10n.isolate("natgeo"),
                String.valueOf(saveNotification().extras.getCharSequence(Notification.EXTRA_SUB_TEXT)));
        assertTrue(SaveControl.cancel(SaveControl.running().get(0).id));
        finish(worker);
        Settings.FILENAME_TEMPLATE.save("a name that's far too long for one line of it {video_id}");
        assertEquals("@natgeo", MediaSave.label(true, false, post));
        assertNull(MediaSave.label(true, false, PostDetails.NONE));

        String folder = L10n.isolate("Movies/Instagram");
        assertEquals("Saved from @" + L10n.isolate("natgeo") + " to " + folder,
                MediaSave.savedText(context, "natgeo", "Movies/Instagram"));
        assertEquals("Saved to " + folder, MediaSave.savedText(context, null, "Movies/Instagram"));
        // A long name gives way, and the message keeps to the 68 characters two lines hold.
        String cut = MediaSave.savedText(context, "a.photographer.with.a.long.name", "Pictures/Instagram Saves");
        assertEquals("Saved from @" + L10n.isolate("a.photographer.with.a.long.\u2026") + " to "
                + L10n.isolate("Pictures/Instagram Saves"), cut);
        assertEquals(68, cut.length() - 4);
    }

    @Test
    public void withNotificationsOffASaveRunsWithItsToasts() throws Exception {
        Shadows.shadowOf(notifications()).setNotificationsEnabled(false);
        server.serveGenerated("/whole.mp4", "video/mp4", MP4_HEAD, 256 * 1024, Long.MAX_VALUE, null);
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(gallery.videoUri(1), published);

        Thread worker = save("/whole.mp4");
        assertNull("a notification was posted with notifications off", saveNotification());
        finish(worker);

        assertEquals("Saved to " + L10n.isolate("Movies/Instagram"), ShadowToast.getTextOfLatestToast());
        assertEquals(0, Shadows.shadowOf(notifications()).getAllNotifications().size());
    }

    /**
     * A save that can't show its notification says where else it can be cancelled as it starts:
     * with Instagram's notifications off, or with only the saves channel switched off. With its
     * notification showing, the start says only that it's saving.
     */
    @Test
    public void aSaveWithNoNotificationSaysWhereToCancelIt() throws Exception {
        String elsewhere = "Saving... You can cancel from Downloads in HushGram settings.";
        assertEquals("Saving...", startMessage());

        Shadows.shadowOf(notifications()).setNotificationsEnabled(false);
        assertEquals(elsewhere, startMessage());

        Shadows.shadowOf(notifications()).setNotificationsEnabled(true);
        notifications().createNotificationChannel(new NotificationChannel(SaveControl.CHANNEL, "HushGram saves",
                NotificationManager.IMPORTANCE_NONE));
        assertEquals(elsewhere, startMessage());
    }

    /** What a save says as it starts. It runs until that's been read, then ends cancelled. */
    private String startMessage() throws InterruptedException {
        ShadowToast.reset();
        CountDownLatch read = new CountDownLatch(1);
        Thread worker = MediaSave.start(context, true, (writer, progress) -> {
            try {
                read.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Downloader.Result.fail(Downloader.Status.CANCELLED, "cancelled");
        });
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        String said = ShadowToast.getTextOfLatestToast();
        read.countDown();
        finish(worker);
        return said;
    }

    /**
     * What a process Android ended mid-save leaves: work files, a row still pending, and a row it
     * had published but not yet crossed off. The next process's first save removes the first two
     * and keeps the finished file; a later save in the same process doesn't sweep again.
     */
    @Test
    public void whatAStoppedSaveLeftIsRemovedByTheNextOne() throws Exception {
        File folder = DashSave.workFolder(context);
        assertTrue(new File(folder, "video1.part").createNewFile());
        assertTrue(new File(folder, "joined2.mp4").createNewFile());
        Uri pending = row(1);
        Uri finished = row(0);
        SaveLeftovers.pending(context, pending);
        SaveLeftovers.pending(context, finished);
        // Retire an allocated id so it cannot be reused by the next save. A hard-coded 42 can
        // equal the process counter after other tests, replacing this notice before the sweep.
        SaveControl.Save stopped = SaveControl.begin(context, true);
        int stoppedId = stopped.id;
        stopped.end();
        // The stopped save's notification, which Android leaves up when it ends the process, and
        // one of Instagram's own under another tag, which isn't this sweep's to touch.
        notifications().notify(SaveControl.TAG, stoppedId, new Notification.Builder(context, SaveControl.CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Saving a video")
                .setOngoing(true).build());
        notifications().notify("instagram", stoppedId, new Notification.Builder(context, "instagram")
                .setSmallIcon(android.R.drawable.stat_notify_chat).setContentTitle("A message").build());

        server.serveGenerated("/next.mp4", "video/mp4", MP4_HEAD, 64 * 1024, Long.MAX_VALUE, null);
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(gallery.videoUri(3), published);
        finish(save("/next.mp4"));

        assertFalse("the pending row a stopped save left is still there", gallery.rows.containsKey(ContentUris.parseId(pending)));
        assertTrue("a finished file was taken for a leftover", gallery.rows.containsKey(ContentUris.parseId(finished)));
        assertEquals(0, workFiles());
        assertTrue(pendingList().isEmpty());
        assertFalse("the stopped save's notification is still up", shown(SaveControl.TAG, stoppedId));
        assertTrue("Instagram's own notification was taken down", shown("instagram", stoppedId));
        String report = LogBufferManager.buildExportText();
        assertTrue(report, report.contains("removed what a stopped save left: 2 work file(s), 1 pending gallery "
                + "row(s), 1 notification(s)"));

        // Once per process: a file there now belongs to this process's own saves.
        assertTrue(new File(folder, "video9.part").createNewFile());
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(gallery.videoUri(4), published);
        finish(save("/next.mp4"));
        assertTrue("a second save in the same process swept again", new File(folder, "video9.part").exists());
    }

    /**
     * Android ended Instagram in the middle of a save, and Instagram is opened again with no save
     * after it. Its start ({@link SaveLeftovers#sweepAfterStart}, which the application's start
     * calls) removes what that save left, on a worker: the start doesn't wait on the
     * gallery, a save tapped meanwhile waits for the sweep, and that save's own notification and
     * work file stay, through a second start too. A finished file, the rest of the cache and a
     * start in another of Instagram's processes are left alone.
     */
    @Test
    @Config(sdk = {30, 37})
    public void startingInstagramRemovesWhatAStoppedSaveLeft() throws Exception {
        File folder = DashSave.workFolder(context);
        File partial = new File(folder, "video1.part");
        File joined = new File(folder, "joined2.mp4");
        assertTrue(partial.createNewFile());
        assertTrue(joined.createNewFile());
        File unrelated = new File(context.getCacheDir(), "image_cache.bin");
        assertTrue(unrelated.createNewFile());
        Uri pending = row(1);
        Uri finished = row(0);
        SaveLeftovers.pending(context, pending);
        SaveLeftovers.pending(context, finished);
        SaveControl.Save stopped = SaveControl.begin(context, true);
        int stoppedId = stopped.id;
        stopped.end();
        notifications().notify(SaveControl.TAG, stoppedId, new Notification.Builder(context, SaveControl.CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Saving a video")
                .setOngoing(true).build());

        // A start in another of Instagram's processes leaves it all: only the main one saves.
        android.content.pm.ApplicationInfo info = context.getApplicationInfo();
        String mainProcess = info.processName;
        info.processName = context.getPackageName() + ":adnw";
        try {
            SaveLeftovers.sweepAfterStart(context);
            app.hushgram.extension.shared.Utils.awaitBackgroundTasksForTests();
        } finally {
            info.processName = mainProcess;
        }
        assertTrue("a start in another process swept", gallery.rows.containsKey(ContentUris.parseId(pending)));
        assertTrue(partial.exists());

        gallery.holdDeletes = new CountDownLatch(1);
        long before = System.nanoTime();
        SaveLeftovers.sweepAfterStart(context);
        long tookMs = (System.nanoTime() - before) / 1_000_000;
        assertTrue("starting Instagram left what the stopped save left",
                gallery.deleteAsked.await(10, java.util.concurrent.TimeUnit.SECONDS));
        assertTrue("Instagram's start waited " + tookMs + " ms on the gallery", tookMs < 2_000);

        server.serveGenerated("/next.mp4", "video/mp4", MP4_HEAD, 100 * MIB, 4 * MIB, release);
        Thread worker = save("/next.mp4");
        int runningId = -1;
        for (android.service.notification.StatusBarNotification up : notifications().getActiveNotifications()) {
            if (SaveControl.TAG.equals(up.getTag()) && up.getId() != stoppedId) runningId = up.getId();
        }
        assertNotEquals("the new save showed no notification", -1, runningId);
        Thread.sleep(300);
        assertEquals("a save tapped during the sweep didn't wait for it", 0, server.hits("/next.mp4"));

        gallery.holdDeletes.countDown();
        long until = System.currentTimeMillis() + 20_000;
        while (server.hits("/next.mp4") == 0 && System.currentTimeMillis() < until) Thread.sleep(50);
        assertEquals("the save never went on after the sweep", 1, server.hits("/next.mp4"));

        assertFalse("the pending row a stopped save left is still there", gallery.rows.containsKey(ContentUris.parseId(pending)));
        assertTrue("a finished file was taken for a leftover", gallery.rows.containsKey(ContentUris.parseId(finished)));
        assertFalse(partial.exists());
        assertFalse(joined.exists());
        assertTrue("a cache file of Instagram's was removed", unrelated.exists());
        assertTrue(pendingList().isEmpty());
        assertFalse("the stopped save's notification is still up", shown(SaveControl.TAG, stoppedId));
        assertTrue("the running save's notification was taken for a leftover", shown(SaveControl.TAG, runningId));
        String report = LogBufferManager.buildExportText();
        assertTrue(report, report.contains("removed what a stopped save left: 2 work file(s), 1 pending gallery "
                + "row(s), 1 notification(s)"));

        // A second start in the same process sweeps nothing: what's there now is the running save's.
        until = System.currentTimeMillis() + 20_000;
        while (workFiles() == 0 && System.currentTimeMillis() < until) Thread.sleep(50);
        assertEquals(1, workFiles());
        SaveLeftovers.sweepAfterStart(context);
        app.hushgram.extension.shared.Utils.awaitBackgroundTasksForTests();
        assertEquals("a second start took the running save's work file", 1, workFiles());
        assertTrue("a second start took the running save's notification", shown(SaveControl.TAG, runningId));

        assertTrue(SaveControl.cancel(runningId));
        finish(worker);
        assertEquals(0, workFiles());
    }

    /** Whether a notification with [tag] and [id] is up. */
    private static boolean shown(String tag, int id) {
        for (android.service.notification.StatusBarNotification up : notifications().getActiveNotifications()) {
            if (tag.equals(up.getTag()) && up.getId() == id) return true;
        }
        return false;
    }
    /** A row as a stopped save's writer would have left it. */
    private Uri row(int pendingFlag) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, "IG_VID_20260925_010203.mp4");
        values.put(MediaStore.MediaColumns.IS_PENDING, pendingFlag);
        return context.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
    }

    private java.util.Set<String> pendingList() {
        return context.getSharedPreferences("hushgram_saves", Context.MODE_PRIVATE)
                .getStringSet("pending_rows", new java.util.HashSet<>());
    }

    /** A cancel while the finished file is copied into the gallery removes the row it opened. */
    @Test
    public void aCancelDuringTheCopyIntoTheGalleryLeavesNoRow() throws IOException {
        File file = File.createTempFile("whole", ".mp4", DashSave.workFolder(context));
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(new byte[512 * 1024]);
        }
        AtomicInteger asked = new AtomicInteger();
        Downloader.Progress cancelsOnceCopying = new Downloader.Progress() {
            @Override public void transferred(long done, long total) {
            }

            @Override public void reading(Runnable close) {
            }

            // The first ask is before the gallery opens; the second is after the first block.
            @Override public boolean cancelled() {
                return asked.incrementAndGet() > 1;
            }
        };
        RecordingSink sink = new RecordingSink();

        Downloader.Result result = Downloader.publish(file, "video/mp4", sink, cancelsOnceCopying);

        assertEquals(result.toString(), Downloader.Status.CANCELLED, result.status);
        assertTrue("the gallery was never opened, so nothing was tested", sink.opened);
        assertTrue("the opened row was left behind", sink.abandoned);
        assertFalse(sink.committed);
        assertTrue(file.delete());
    }

    /**
     * A DASH save that's cancelled stays cancelled. It used to be a failed DASH save like any other,
     * and the single file behind it started the save over.
     */
    @Test
    public void aCancelledDashSaveDoesNotFallBackToTheSingleFile() throws Exception {
        MediaSave.policyForTests = policy;
        server.serveGenerated("/track.mp4", "video/mp4", MP4_HEAD, 50 * MIB, 2 * MIB, release);
        server.serveGenerated("/single.mp4", "video/mp4", MP4_HEAD, 64 * 1024, Long.MAX_VALUE, null);
        DashManifest.Track track = new DashManifest.Track("video/mp4", "avc1.64001f", 1920, 1080, 4_000_000,
                server.origin() + "/track.mp4");

        Thread worker = MediaSave.start(context, true,
                MediaSave.dashJob(context, track, null, server.origin() + "/single.mp4"));
        Notification moving = waitForNotification(SaveProgressTest::moving, "progress");
        assertTrue(SaveControl.cancel(saveId(moving)));
        finish(worker);

        assertEquals("Save canceled", ShadowToast.getTextOfLatestToast());
        assertEquals("the single file was fetched after the cancel", 0, server.hits("/single.mp4"));
        // The fallback would reuse the cancelled progress and stop before a request, so the log
        // is what shows whether it was tried at all.
        String report = LogBufferManager.buildExportText();
        assertFalse("a cancelled DASH save went on to the single file:\n" + report,
                report.contains("the DASH save ended with"));
        assertEquals(0, gallery.inserts.size());
        assertEquals(0, workFiles());
    }

    /**
     * The flag alone stops a fetch between two reads, with no connection closed under it: the
     * close is what ends a read that's waiting, and each is tested apart from the other.
     */
    @Test
    public void aCancelSeenBetweenReadsStopsTheFetchAndDeletesItsFile() throws IOException {
        server.serveGenerated("/two.mp4", "video/mp4", MP4_HEAD, 2 * MIB, Long.MAX_VALUE, null);
        AtomicInteger reads = new AtomicInteger();
        AtomicInteger closers = new AtomicInteger();
        Downloader.Progress cancelsAfterThreeReads = new Downloader.Progress() {
            @Override public void transferred(long done, long total) {
                reads.incrementAndGet();
            }

            @Override public void reading(Runnable close) {
                if (close != null) closers.incrementAndGet();
            }

            @Override public boolean cancelled() {
                return reads.get() >= 3;
            }
        };
        File into = File.createTempFile("video", ".part", DashSave.workFolder(context));

        Downloader.Result result = Downloader.fetch(server.origin() + "/two.mp4", Downloader.Kind.VIDEO, into, policy,
                Downloader.MAX_BYTES, cancelsAfterThreeReads);

        assertEquals(result.toString(), Downloader.Status.CANCELLED, result.status);
        assertFalse("a cancelled fetch left its file", into.exists());
        assertTrue("the fetch read on long after the cancel: " + reads.get(), reads.get() < 10);
        // What a cancel needs to end a read waiting on the network, on Android.
        assertEquals("the fetch never handed over a way to close its connection", 1, closers.get());
    }

    /**
     * A read waiting on a server that went quiet sees no flag. On Android the cancel closes the
     * connection under it and it ends at once; the JDK these tests run on waits out the read
     * timeout instead, so it's short here. Either way the notification goes the moment Cancel is
     * pressed, and the save ends cancelled, not as a network failure.
     */
    @Test
    public void aCancelDuringAStalledReadTakesTheNotificationAwayAtOnce() throws Exception {
        Downloader.readTimeoutMs = 2_000;
        try {
            server.serveHeld("/quiet.mp4", "video/mp4", MP4_HEAD, 10 * MIB, MIB, release);
            Thread worker = save("/quiet.mp4");
            Notification started = saveNotification();
            assertNotNull(started);
            Thread.sleep(700);
            assertTrue("the save ended before the server went quiet", worker.isAlive());

            assertTrue(SaveControl.cancel(saveId(started)));
            assertNull("the notification stayed after Cancel", saveNotification());
            finish(worker);

            assertEquals("Save canceled", ShadowToast.getTextOfLatestToast());
            assertEquals(0, workFiles());
            String report = LogBufferManager.buildExportText();
            assertTrue(report, report.contains("save finished: CANCELLED"));
        } finally {
            Downloader.readTimeoutMs = 20_000;
        }
    }

    /** A save begun unshown, one that may be skipped, posts nothing until it's revealed, and then once. */
    @Test
    public void anUnshownSavePostsItsNotificationOnlyWhenRevealed() {
        SaveControl.Save save = SaveControl.begin(context, true, false, 0, false);
        try {
            assertNull("posted before it was known to go ahead", saveNotification());
            save.reveal();
            assertNotNull(saveNotification());
            save.reveal();
            assertEquals(1, Shadows.shadowOf(notifications()).getAllNotifications().size());
        } finally {
            save.end();
        }
        assertNull(saveNotification());
    }

    /**
     * Three saves moving at once updated their notifications six times a second between them, past
     * the five Android takes from one app before it sheds updates (#792). They share two a second.
     */
    @Test
    public void savesMovingAtOnceShareTwoUpdatesASecond() throws Exception {
        assertEquals(500_000_000L, SaveControl.progressGapNanos(0));
        assertEquals(500_000_000L, SaveControl.progressGapNanos(1));
        assertEquals(1_500_000_000L, SaveControl.progressGapNanos(3));
        SaveControl.Save one = SaveControl.begin(context, true);
        SaveControl.Save two = SaveControl.begin(context, true);
        SaveControl.Save three = SaveControl.begin(context, true);
        SaveControl.Save queued = SaveControl.begin(context, true);
        try {
            queued.waiting(true);
            assertEquals("a save waiting its turn shows no progress", 3, SaveControl.savesMoving());
            Thread.sleep(1_600);
            one.transferred(10, 100);
            assertEquals(10, progressOf(one));
            Thread.sleep(700);
            one.transferred(50, 100);
            assertEquals("updated again inside its share of the rate", 10, progressOf(one));
            Thread.sleep(900);
            one.transferred(70, 100);
            assertEquals(70, progressOf(one));

            two.end();
            three.end();
            Thread.sleep(600);
            one.transferred(90, 100);
            assertEquals("alone, it goes back to two updates a second", 90, progressOf(one));
        } finally {
            one.end();
            two.end();
            three.end();
            queued.end();
        }
    }

    private static int progressOf(SaveControl.Save save) {
        Notification shown = Shadows.shadowOf(notifications()).getNotification(SaveControl.TAG, save.id);
        assertNotNull("no notification for save " + save.id, shown);
        return shown.extras.getInt(Notification.EXTRA_PROGRESS);
    }

    /** Cancel closes the connection being read, and one opened after the cancel as soon as it's handed over. */
    @Test
    public void cancelClosesTheConnectionTheSaveIsReading() throws Exception {
        SaveControl.Save save = SaveControl.begin(context, true);
        Probe before = new Probe();
        save.reading(before);

        assertTrue(SaveControl.cancel(save.id));
        assertTrue("cancel left the connection open", before.closed.await(5, java.util.concurrent.TimeUnit.SECONDS));

        Probe after = new Probe();
        save.reading(after);
        assertTrue("a connection handed over after the cancel stayed open",
                after.closed.await(5, java.util.concurrent.TimeUnit.SECONDS));
        save.end();
    }

    /** A connection's closer that only records being run. */
    private static final class Probe implements Runnable {
        final CountDownLatch closed = new CountDownLatch(1);

        @Override public void run() {
            closed.countDown();
        }
    }

    /** The writer lists its row as soon as it's inserted, and crosses it off once it's settled. */
    @Test
    public void theWriterListsItsRowWhileItIsPending() throws IOException {
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(gallery.videoUri(1), published);
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(gallery.videoUri(2), published);

        MediaStoreWriter kept = new MediaStoreWriter(context, true);
        kept.open("video/mp4");
        assertEquals(java.util.Collections.singleton(gallery.videoUri(1).toString()), pendingList());
        kept.commit();
        assertTrue(pendingList().isEmpty());

        MediaStoreWriter dropped = new MediaStoreWriter(context, true);
        dropped.open("video/mp4");
        assertEquals(java.util.Collections.singleton(gallery.videoUri(2).toString()), pendingList());
        dropped.abandon();
        assertTrue(pendingList().isEmpty());
        assertFalse(gallery.rows.containsKey(2L));
    }

    @Test
    public void aPendingRowTheGalleryRefusesToDeleteStaysOnTheRetryList() throws IOException {
        Uri row = gallery.videoUri(1);
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(row, published);
        MediaStoreWriter writer = new MediaStoreWriter(context, true);
        writer.open("video/mp4");
        gallery.refuseDeletion = true;

        writer.abandon();

        assertTrue("the failed deletion took the row off the retry list", pendingList().contains(row.toString()));
        assertTrue("the test gallery removed the row", gallery.rows.containsKey(1L));
        gallery.refuseDeletion = false;
        SaveLeftovers.sweepOnce(context);
        assertFalse("a later sweep did not remove the row", gallery.rows.containsKey(1L));
        assertTrue(pendingList().isEmpty());
    }

    @Test
    @Config(sdk = {30, 37})
    public void aPendingRowSweepRetriesAfterTheGalleryThrows() {
        Uri row = row(1);
        SaveLeftovers.pending(context, row);
        gallery.throwOnDelete = true;

        SaveLeftovers.sweepOnce(context);

        assertTrue("the failed sweep forgot the row", pendingList().contains(row.toString()));
        assertTrue(gallery.rows.containsKey(ContentUris.parseId(row)));
        gallery.throwOnDelete = false;
        SaveLeftovers.forgetSweepForTests();
        SaveLeftovers.sweepOnce(context);
        assertFalse("the next process did not remove the row", gallery.rows.containsKey(ContentUris.parseId(row)));
        assertTrue(pendingList().isEmpty());
    }

    @Test
    public void progressTextSaysHowMuchOfHowMuch() {
        assertNull(SaveControl.progressText(0, 100 * MIB));
        assertEquals("4.2 MB of 100 MB", SaveControl.progressText((long) (4.2 * MIB), 100 * MIB));
        assertEquals("12 MB so far", SaveControl.progressText(12 * MIB, -1));
    }

    /** Counts what the gallery was given, so a large save needs no array of its size. */
    static final class CountingStream extends OutputStream {
        final java.util.concurrent.atomic.AtomicLong count = new java.util.concurrent.atomic.AtomicLong();

        @Override public void write(int b) {
            count.incrementAndGet();
        }

        @Override public void write(byte[] bytes, int offset, int length) {
            count.addAndGet(length);
        }
    }

    private static final class RecordingSink implements Downloader.Sink {
        boolean opened;
        boolean committed;
        boolean abandoned;

        @Override public OutputStream open(String mime) {
            opened = true;
            return new CountingStream();
        }

        @Override public void commit() {
            committed = true;
        }

        @Override public void abandon() {
            abandoned = true;
        }
    }

    /** MediaStore's video table, as a save and the leftover sweep use it. */
    public static final class Gallery extends ContentProvider {
        /** Read on the test's thread while a sweep deletes from it on a worker. */
        final Map<Long, ContentValues> rows = new java.util.concurrent.ConcurrentHashMap<>();
        final List<Uri> inserts = new ArrayList<>();
        boolean refuseDeletion;
        boolean throwOnDelete;
        boolean securityOnDelete;
        int queryFailure;
        Uri lastQuery;
        /** While set, a deletion waits for it: a gallery that's slow while Instagram starts. */
        volatile CountDownLatch holdDeletes;
        final CountDownLatch deleteAsked = new CountDownLatch(1);
        private long nextId = 1;

        Uri videoUri(long id) {
            return ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id);
        }

        @Override public boolean onCreate() {
            return true;
        }

        @Override public Uri insert(Uri uri, ContentValues values) {
            long id = nextId++;
            rows.put(id, new ContentValues(values));
            Uri item = ContentUris.withAppendedId(uri, id);
            inserts.add(item);
            return item;
        }

        @Override public Cursor query(Uri uri, String[] projection, String selection,
                String[] selectionArgs, String sortOrder) {
            lastQuery = uri;
            if (queryFailure == 1) throw new SecurityException("query unavailable");
            if (queryFailure == 2) return null;
            String[] columns = projection == null ? new String[0] : projection;
            if (queryFailure == 3) columns = new String[]{"_id"};
            MatrixCursor cursor = new MatrixCursor(columns);
            String last = uri.getLastPathSegment();
            if (last != null && last.matches("[0-9]+")) {
                ContentValues row = rows.get(ContentUris.parseId(uri));
                if (row != null) {
                    Object[] values = new Object[columns.length];
                    for (int i = 0; i < columns.length; i++) values[i] = queryFailure == 4 ? null : row.get(columns[i]);
                    cursor.addRow(values);
                }
            }
            return cursor;
        }

        @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
            ContentValues row = rows.get(ContentUris.parseId(uri));
            if (row == null) return 0;
            row.putAll(values);
            return 1;
        }

        /** Honours the one selection the sweep uses, the way MediaStore does for a row named by id. */
        @Override public int delete(Uri uri, String selection, String[] selectionArgs) {
            deleteAsked.countDown();
            CountDownLatch hold = holdDeletes;
            if (hold != null) {
                try {
                    hold.await(20, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (throwOnDelete) throw new IllegalStateException("gallery unavailable");
            if (securityOnDelete) throw new SecurityException("has no access to this URI");
            if (refuseDeletion) return 0;
            long id = ContentUris.parseId(uri);
            ContentValues row = rows.get(id);
            if (row == null) return 0;
            if ((MediaStore.MediaColumns.IS_PENDING + "=1").equals(selection)
                    && !Integer.valueOf(1).equals(row.getAsInteger(MediaStore.MediaColumns.IS_PENDING))) {
                return 0;
            }
            rows.remove(id);
            return 1;
        }

        @Override public String getType(Uri uri) {
            return "video/mp4";
        }
    }
}
