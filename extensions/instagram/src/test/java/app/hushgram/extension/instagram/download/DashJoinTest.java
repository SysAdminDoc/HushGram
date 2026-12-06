/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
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
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowMediaMuxer;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.URL;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/**
 * The join of a DASH save, sample by sample. Robolectric's own extractor hands a whole track over
 * as one sample, so these tests describe each track as a run of real-sized samples, and a muxer
 * that can fail where a phone's can: writing a sample, stopping, or being released.
 *
 * <p>The normal case here is a minute of 720p at 30 frames a second, 1,800 picture samples of
 * 5 KB, beside 2,584 AAC frames of 370 bytes: the size of a saved reel.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, shadows = {DashJoinTest.Samples.class, DashJoinTest.FaultyMuxer.class})
public class DashJoinTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private static final int PICTURES = 1_800;
    private static final int SOUNDS = 2_584;

    private LocalServer server;
    private MediaUrlPolicy policy;
    private Context context;
    private DashManifest.Track video;
    private DashManifest.Track audio;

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
        byte[] body = mp4(1_000);
        server.serve("/v.mp4", 200, "video/mp4", body, body.length);
        server.serve("/a.mp4", 200, "audio/mp4", body, body.length);
        video = new DashManifest.Track("video/mp4", "avc1.64001f", 1280, 720, 1_200_000, server.origin() + "/v.mp4");
        audio = new DashManifest.Track("audio/mp4", "mp4a.40.2", 0, 0, 128_000, server.origin() + "/a.mp4");
        Samples.reset();
        FaultyMuxer.reset();
        LogBufferManager.clearLogBuffer();
        SaveLeftovers.forgetSweepForTests();
    }

    @After
    public void tearDown() throws IOException {
        server.close();
        Samples.reset();
        FaultyMuxer.reset();
        MediaSave.policyForTests = null;
        LogBufferManager.clearLogBuffer();
    }

    private static byte[] mp4(int size) {
        byte[] body = new byte[size];
        byte[] head = { 0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'm', 'p', '4', '2' };
        System.arraycopy(head, 0, body, 0, head.length);
        return body;
    }

    private int workFiles() {
        String[] left = DashSave.workFolder(context).list();
        return left == null ? 0 : left.length;
    }

    /** Cancelled once [when] says so, and remembers when it first did. */
    private static final class CancelWhen implements Downloader.Progress {
        final BooleanSupplier when;
        volatile long cancelledAt;

        CancelWhen(BooleanSupplier when) {
            this.when = when;
        }

        @Override public void transferred(long done, long total) {
        }

        @Override public void reading(Runnable close) {
        }

        @Override public boolean cancelled() {
            if (cancelledAt != 0) return true;
            if (!when.getAsBoolean()) return false;
            cancelledAt = System.nanoTime();
            return true;
        }
    }

    /** Records whether the gallery was ever asked for a row, and the work files there were then. */
    private final class Gallery implements Downloader.Sink {
        boolean opened;
        int workFilesAtOpen = -1;

        @Override public OutputStream open(String mime) {
            opened = true;
            workFilesAtOpen = workFiles();
            return new NullStream();
        }

        @Override public void commit() {
        }

        @Override public void abandon() {
        }
    }

    private static final class NullStream extends OutputStream {
        @Override public void write(int b) {
        }

        @Override public void write(byte[] bytes, int offset, int length) {
        }
    }

    @Test
    public void aNormalJoinCopiesEverySampleAndReleasesEverything() {
        long started = System.nanoTime();
        Gallery gallery = new Gallery();
        Downloader.Result result = DashSave.save(context, video, audio, gallery, policy, Downloader.MAX_BYTES,
                Downloader.SILENT);
        long tookMs = (System.nanoTime() - started) / 1_000_000;

        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        assertEquals(PICTURES + SOUNDS, FaultyMuxer.writes.get());
        assertEquals("both extractors", 2, Samples.released.get());
        assertEquals("the extractor that read the joined file back", 1, Samples.readBack.get());
        assertEquals(1, FaultyMuxer.released.get());
        assertEquals(0, workFiles());
        // Read back from the joined file: these tracks declare no profile and no duration, and
        // unknown is what the report says of them.
        String report = LogBufferManager.buildExportText();
        assertTrue(report, report.contains("the saved file holds video/avc profile unknown 1280x720 duration unknown, "
                + "audio/mp4a-latm AAC object type unknown 44100 Hz 2 ch duration unknown"));
        System.out.println("DashJoinTest: a " + (PICTURES + SOUNDS) + "-sample join took " + tookMs + " ms");
    }

    /** How far a save said it got, and what it had done when it first knew the whole length. */
    private static final class Counted implements Downloader.Progress {
        volatile long done;
        volatile long total = -1;
        volatile long doneWhenSized = -1;
        volatile Runnable close;
        volatile boolean cancelled;

        @Override public void transferred(long done, long total) {
            if (total >= 0 && doneWhenSized < 0) doneWhenSized = done;
            this.done = done;
            this.total = total;
        }

        @Override public void reading(Runnable close) {
            this.close = close;
        }

        @Override public boolean cancelled() {
            return cancelled;
        }
    }

    /** Lets the save's fetches reach this test's servers, whichever port they're on. */
    private static MediaUrlPolicy anyLocalPort() {
        return new MediaUrlPolicy(host -> new InetAddress[] { InetAddress.getByName("10.9.8.7") }) {
            @Override
            Refusal refusal(URL url) {
                return url.getHost().equals("127.0.0.1") ? null : super.refusal(url);
            }
        };
    }

    private static DashManifest.Track pictureAt(LocalServer on, String path) {
        return new DashManifest.Track("video/mp4", "avc1.64001f", 1280, 720, 1_200_000, on.origin() + path);
    }

    private static DashManifest.Track soundAt(LocalServer on, String path) {
        return new DashManifest.Track("audio/mp4", "mp4a.40.2", 0, 0, 128_000, on.origin() + path);
    }

    /** The save of [picture] and [sound], already running on a thread of its own. */
    private FutureTask<Downloader.Result> saving(DashManifest.Track picture, DashManifest.Track sound, long maxBytes,
            Downloader.Progress progress) {
        FutureTask<Downloader.Result> save = new FutureTask<>(() ->
                DashSave.save(context, picture, sound, new Gallery(), anyLocalPort(), maxBytes, progress));
        Thread thread = new Thread(save, "dash-save-test");
        thread.setDaemon(true);
        thread.start();
        return save;
    }

    private static void waitUntil(String what, BooleanSupplier met) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!met.getAsBoolean()) {
            assertTrue(what, System.nanoTime() < deadline);
            Thread.sleep(10);
        }
    }

    /** The picture and the sound come at once, and the notification counts them as one file (#493). */
    @Test
    public void theSoundComesWhileThePictureIsStillOnItsWay() throws Exception {
        long pictureLength = 200_000;
        byte[] soundBody = mp4(5_000);
        CountDownLatch release = new CountDownLatch(1);
        server.serveHeld("/held.mp4", "video/mp4", mp4(1_000), pictureLength, 64_000, release);
        Counted progress = new Counted();
        try (LocalServer second = new LocalServer()) {
            second.serve("/sound.mp4", "audio/mp4", soundBody);
            FutureTask<Downloader.Result> save = saving(pictureAt(server, "/held.mp4"),
                    soundAt(second, "/sound.mp4"), Downloader.MAX_BYTES, progress);
            try {
                waitUntil("the sound wasn't asked for while the picture came", () -> second.hits("/sound.mp4") == 1);
                waitUntil("the two tracks weren't counted as one, total " + progress.total,
                        () -> progress.total == pictureLength + soundBody.length);
            } finally {
                release.countDown();
            }
            Downloader.Result result = save.get(30, TimeUnit.SECONDS);
            assertEquals(result.toString(), Downloader.Status.OK, result.status);
            assertEquals(pictureLength + soundBody.length, progress.done);
            assertEquals(pictureLength + soundBody.length, progress.total);
            assertEquals(0, workFiles());
        }
    }

    /** A sound that can't be had ends the picture's wait, and the sound's failure is the reason given. */
    @Test
    public void aSoundThatFailsEndsThePictureAndIsTheReasonGiven() throws Exception {
        // These tests' JDK can't close a connection under a waiting read, so the read ends at this.
        Downloader.readTimeoutMs = 1_500;
        CountDownLatch release = new CountDownLatch(1);
        server.serveHeld("/held.mp4", "video/mp4", mp4(1_000), 200_000, 64_000, release);
        try (LocalServer second = new LocalServer()) {
            second.serve("/gone.mp4", 403, "text/plain", new byte[] { 'n', 'o' }, 2);
            Downloader.Result result = saving(pictureAt(server, "/held.mp4"), soundAt(second, "/gone.mp4"),
                    Downloader.MAX_BYTES, new Counted()).get(15, TimeUnit.SECONDS);
            assertEquals(result.toString(), Downloader.Status.EXPIRED, result.status);
            assertTrue(result.soundFetchFailed);
            assertEquals(0, workFiles());
        } finally {
            release.countDown();
            Downloader.readTimeoutMs = 20_000;
        }
    }

    /** A cancel with both tracks on their way ends the save as cancelled, with no file left. */
    @Test
    public void aCancelStopsBothTracks() throws Exception {
        Downloader.readTimeoutMs = 1_500;
        CountDownLatch release = new CountDownLatch(1);
        server.serveHeld("/held.mp4", "video/mp4", mp4(1_000), 200_000, 64_000, release);
        Counted progress = new Counted();
        try (LocalServer second = new LocalServer()) {
            second.serveHeld("/sound.mp4", "audio/mp4", mp4(1_000), 100_000, 64_000, release);
            FutureTask<Downloader.Result> save = saving(pictureAt(server, "/held.mp4"),
                    soundAt(second, "/sound.mp4"), Downloader.MAX_BYTES, progress);
            waitUntil("the two tracks never both came", () -> progress.total == 300_000);
            progress.cancelled = true;
            progress.close.run();
            Downloader.Result result = save.get(15, TimeUnit.SECONDS);
            assertEquals(result.toString(), Downloader.Status.CANCELLED, result.status);
            assertEquals(0, workFiles());
        } finally {
            release.countDown();
            Downloader.readTimeoutMs = 20_000;
        }
    }

    /** With no stated length there's no telling what the picture leaves, so the sound waits for it. */
    @Test
    public void aPictureOfNoStatedLengthComesBeforeTheSound() throws Exception {
        byte[] body = mp4(1_000);
        server.serve("/unsized.mp4", 200, "video/mp4", body, -1);
        Counted progress = new Counted();
        Downloader.Result result = saving(pictureAt(server, "/unsized.mp4"), audio, Downloader.MAX_BYTES, progress)
                .get(30, TimeUnit.SECONDS);
        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        assertTrue("the sound began at " + progress.doneWhenSized, progress.doneWhenSized >= body.length);
        assertEquals(2L * body.length, progress.total);
    }

    /** The two tracks together are held to the cap, with both fetched at once as well. */
    @Test
    public void thePairIsHeldToTheCapTogether() throws Exception {
        Downloader.Result result = saving(video, audio, 1_500, new Counted()).get(30, TimeUnit.SECONDS);
        assertEquals(result.toString(), Downloader.Status.TOO_LARGE, result.status);
        assertEquals(0, workFiles());
    }

    /**
     * Cancel is read before every sample. It used to be read once, before the join, so a Cancel
     * pressed while a long video was joined wrote the whole file before anything stopped.
     */
    @Test
    public void aCancelDuringTheJoinStopsBeforeTheNextSampleAndRemovesTheOutput() {
        CancelWhen progress = new CancelWhen(() -> FaultyMuxer.writes.get() >= 1_000);
        Gallery gallery = new Gallery();

        Downloader.Result result = DashSave.save(context, video, audio, gallery, policy, Downloader.MAX_BYTES, progress);
        long afterCancelMs = (System.nanoTime() - progress.cancelledAt) / 1_000_000;

        assertEquals(result.toString(), Downloader.Status.CANCELLED, result.status);
        assertEquals("samples were written after the cancel", 1_000, FaultyMuxer.writes.get());
        assertFalse("a cancelled join reached the gallery", gallery.opened);
        assertEquals("a cancelled join left its output", 0, workFiles());
        assertEquals("both extractors", 2, Samples.released.get());
        assertEquals(1, FaultyMuxer.released.get());
        System.out.println("DashJoinTest: the join ended " + afterCancelMs + " ms after Cancel");
    }

    /**
     * The tracks go once they're joined. They used to stay until the gallery had its copy, so a
     * save held the picture, the sound, the joined file and the gallery's copy all at once.
     */
    @Test
    public void onlyTheJoinedFileIsLeftWhileTheGalleryCopiesIt() {
        Gallery gallery = new Gallery();

        Downloader.Result result = DashSave.save(context, video, audio, gallery, policy, Downloader.MAX_BYTES,
                Downloader.SILENT);

        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        assertEquals("work files while the gallery copied", 1, gallery.workFilesAtOpen);
    }

    /**
     * A track can declare any sample size, and the join allocated a buffer of whatever it said. One
     * that declares more than a join holds fails at once, and the save takes the single file.
     */
    @Test
    public void aTrackDeclaringHugeSamplesFallsBackToTheSingleFile() {
        Samples.maxInputSize = 1_500_000_000;
        byte[] single = mp4(4_096);
        server.serve("/single.mp4", 200, "video/mp4", single, single.length);
        MediaSave.policyForTests = policy;
        MediaSaveTest.Gallery rows = Robolectric.setupContentProvider(MediaSaveTest.Gallery.class, MediaStore.AUTHORITY);
        ByteArrayOutputStream published = new ByteArrayOutputStream();
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(rows.videoUri(1), published);

        Downloader.Result result = MediaSave.dashJob(context, video, audio, server.origin() + "/single.mp4")
                .run(new MediaStoreWriter(context, true), Downloader.SILENT);

        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        assertArrayEquals("the single file wasn't what reached the gallery", single, published.toByteArray());
        assertEquals(0, FaultyMuxer.writes.get());
        String report = LogBufferManager.buildExportText();
        assertTrue(report, report.contains("declares samples of 1500000000 bytes"));
        assertFalse(report, report.contains("heap space"));
        assertTrue(report, report.contains("Saved in place of the manifest's tracks because the DASH save ended with "
                + "BUILD_ERROR (the tracks could not be joined)"));
        assertEquals(0, workFiles());
    }

    /**
     * A VP9 picture never reaches the muxer, which refuses VP9 in an MP4 on every Android version: the
     * join writes the MP4 itself, and the gallery gets the VP9 picture and its sound in one plain MP4.
     */
    @Test
    public void aVp9PictureIsJoinedWithoutTheMuxer() {
        FragmentedMp4ForTests picture = FragmentedMp4ForTests.picture("vp09", 1080, 1920, 15_360);
        FragmentedMp4ForTests.Fragment frames = picture.fragment(0L);
        for (int i = 0; i < 60; i++) {
            frames.add(i == 0 ? 4_000 : 600, 512, i == 0 ? FragmentedMp4ForTests.SYNC : FragmentedMp4ForTests.NON_SYNC, 0);
        }
        FragmentedMp4ForTests sound = FragmentedMp4ForTests.sound(44_100);
        sound.edits = new long[][] {{0, 1_024, 0x00010000}};
        FragmentedMp4ForTests.Fragment frames2 = sound.fragment(0L);
        for (int i = 0; i < 88; i++) frames2.add(200, 1_024, FragmentedMp4ForTests.SYNC, 0);
        byte[] pictureFile = picture.build();
        byte[] soundFile = sound.build();
        server.serve("/vp9.mp4", 200, "video/mp4", pictureFile, pictureFile.length);
        server.serve("/sound.mp4", 200, "audio/mp4", soundFile, soundFile.length);
        DashManifest.Track vp9 = new DashManifest.Track("video/mp4", "vp09.00.40.08", 1080, 1920, 711_000,
                server.origin() + "/vp9.mp4");
        DashManifest.Track aac = new DashManifest.Track("audio/mp4", "mp4a.40.2", 0, 0, 64_000,
                server.origin() + "/sound.mp4");
        Kept gallery = new Kept();

        Downloader.Result result = DashSave.save(context, vp9, aac, gallery, policy, Downloader.MAX_BYTES,
                Downloader.SILENT);

        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        assertEquals("the muxer was asked to write VP9", 0, FaultyMuxer.writes.get());
        PlainMp4ForTests.Movie saved = PlainMp4ForTests.read(gallery.bytes.toByteArray());
        assertEquals(java.util.Arrays.asList("ftyp", "moov", "mdat"), saved.topLevel);
        assertEquals("vp09", saved.tracks.get(0).sampleEntry);
        assertEquals(60, saved.tracks.get(0).count());
        assertEquals("mp4a", saved.tracks.get(1).sampleEntry);
        assertEquals(88, saved.tracks.get(1).count());
        assertEquals(0, workFiles());
        String report = LogBufferManager.buildExportText();
        assertTrue(report, report.contains("joining the tracks without MediaMuxer, which can't write VP9 into an MP4"));
    }

    /**
     * With only xHE-AAC in the manifest, a VP9 picture's sound is the single file's: a plain MP4 with
     * a smaller picture of its own. The join takes the sound out of it, and the gallery gets the VP9
     * picture with that sound, not the single file in its place (#496).
     */
    @Test
    public void aVp9PictureTakesTheSoundOfTheSingleFile() {
        FragmentedMp4ForTests picture = FragmentedMp4ForTests.picture("vp09", 1080, 1920, 15_360);
        FragmentedMp4ForTests.Fragment frames = picture.fragment(0L);
        for (int i = 0; i < 60; i++) {
            frames.add(i == 0 ? 4_000 : 600, 512, i == 0 ? FragmentedMp4ForTests.SYNC : FragmentedMp4ForTests.NON_SYNC, 0);
        }
        FragmentedMp4ForTests smaller = FragmentedMp4ForTests.picture("avc1", 720, 1280, 15_360);
        FragmentedMp4ForTests.Fragment its = smaller.fragment(0L);
        for (int i = 0; i < 60; i++) {
            its.add(i == 0 ? 2_000 : 300, 512, i == 0 ? FragmentedMp4ForTests.SYNC : FragmentedMp4ForTests.NON_SYNC, 0);
        }
        FragmentedMp4ForTests sound = FragmentedMp4ForTests.sound(44_100);
        sound.edits = new long[][] {{0, 1_024, 0x00010000}};
        FragmentedMp4ForTests.Fragment frames2 = sound.fragment(0L);
        for (int i = 0; i < 88; i++) frames2.add(200, 1_024, FragmentedMp4ForTests.SYNC, 0);
        byte[] pictureFile = picture.build();
        byte[] single = FragmentedMp4ForTests.plain(false, false, smaller, sound);
        server.serve("/vp9.mp4", 200, "video/mp4", pictureFile, pictureFile.length);
        server.serve("/single.mp4", 200, "video/mp4", single, single.length);
        DashManifest.Track vp9 = new DashManifest.Track("video/mp4", "vp09.00.40.08", 1080, 1920, 711_000,
                server.origin() + "/vp9.mp4");
        MediaSave.policyForTests = policy;
        MediaSaveTest.Gallery rows = Robolectric.setupContentProvider(MediaSaveTest.Gallery.class, MediaStore.AUTHORITY);
        ByteArrayOutputStream published = new ByteArrayOutputStream();
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(rows.videoUri(1), published);

        Downloader.Result result = MediaSave.dashJob(context, vp9, null,
                MediaSave.Rendition.of(server.origin() + "/single.mp4"), DownloadQuality.BEST, false, null, true)
                .run(new MediaStoreWriter(context, true), Downloader.SILENT);

        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        PlainMp4ForTests.Movie saved = PlainMp4ForTests.read(published.toByteArray());
        assertEquals(2, saved.tracks.size());
        assertEquals("vp09", saved.tracks.get(0).sampleEntry);
        assertEquals(60, saved.tracks.get(0).count());
        assertEquals("mp4a", saved.tracks.get(1).sampleEntry);
        assertEquals(88, saved.tracks.get(1).count());
        assertEquals("fetched once, as the sound", 1, server.hits("/single.mp4"));
        assertEquals("the muxer was asked to write VP9", 0, FaultyMuxer.writes.get());
        String report = LogBufferManager.buildExportText();
        assertFalse(report, report.contains("BUILD_ERROR"));
        assertEquals(0, workFiles());
    }

    /**
     * With {@code Save videos as MKV} on, a VP9 picture and its sound reach the gallery as one
     * Matroska file, named .mkv and typed video/x-matroska, written without the muxer (#547).
     */
    @Test
    public void aSaveAsMkvReachesTheGalleryAsAnMkv() {
        FragmentedMp4ForTests picture = FragmentedMp4ForTests.picture("vp09", 1080, 1920, 15_360);
        FragmentedMp4ForTests.Fragment frames = picture.fragment(0L);
        for (int i = 0; i < 60; i++) {
            frames.add(i == 0 ? 4_000 : 600, 512, i == 0 ? FragmentedMp4ForTests.SYNC : FragmentedMp4ForTests.NON_SYNC, 0);
        }
        FragmentedMp4ForTests sound = FragmentedMp4ForTests.sound(44_100);
        sound.edits = new long[][] {{0, 1_024, 0x00010000}};
        FragmentedMp4ForTests.Fragment frames2 = sound.fragment(0L);
        for (int i = 0; i < 88; i++) frames2.add(200, 1_024, FragmentedMp4ForTests.SYNC, 0);
        byte[] pictureFile = picture.build();
        byte[] soundFile = sound.build();
        byte[] single = mp4(4_096);
        server.serve("/vp9.mp4", 200, "video/mp4", pictureFile, pictureFile.length);
        server.serve("/sound.mp4", 200, "audio/mp4", soundFile, soundFile.length);
        server.serve("/single.mp4", 200, "video/mp4", single, single.length);
        DashManifest.Track vp9 = new DashManifest.Track("video/mp4", "vp09.00.40.08", 1080, 1920, 711_000,
                server.origin() + "/vp9.mp4");
        DashManifest.Track aac = new DashManifest.Track("audio/mp4", "mp4a.40.2", 0, 0, 64_000,
                server.origin() + "/sound.mp4");
        MediaSave.policyForTests = policy;
        MediaSaveTest.Gallery rows = Robolectric.setupContentProvider(MediaSaveTest.Gallery.class, MediaStore.AUTHORITY);
        ByteArrayOutputStream published = new ByteArrayOutputStream();
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(rows.videoUri(1), published);
        Settings.SAVE_VIDEOS_AS_MKV.save(true);
        try {
            Downloader.Result result = MediaSave.dashJob(context, vp9, aac, server.origin() + "/single.mp4")
                    .run(new MediaStoreWriter(context, true), Downloader.SILENT);

            assertEquals(result.toString(), Downloader.Status.OK, result.status);
            byte[] saved = published.toByteArray();
            assertArrayEquals("the gallery wasn't sent a Matroska file",
                    new byte[] {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3}, java.util.Arrays.copyOf(saved, 4));
            ContentValues row = rows.rows.get(1L);
            assertEquals("video/x-matroska", row.getAsString(MediaStore.MediaColumns.MIME_TYPE));
            String name = row.getAsString(MediaStore.MediaColumns.DISPLAY_NAME);
            assertTrue(name, name.endsWith(".mkv"));
            assertEquals("the muxer was asked to write VP9", 0, FaultyMuxer.writes.get());
            assertEquals("the single file was fetched in its place", 0, server.hits("/single.mp4"));
            String report = LogBufferManager.buildExportText();
            assertTrue(report, report.contains("joined the tracks into an MKV"));
            assertFalse(report, report.contains("BUILD_ERROR"));
            assertEquals(0, workFiles());
        } finally {
            Settings.SAVE_VIDEOS_AS_MKV.resetToDefault();
        }
    }

    /**
     * A pair the MKV can't be written from is saved as the MP4 it always was, by the join it always
     * had, and the report says why.
     */
    @Test
    public void aPairTheMkvCantHoldIsSavedAsAnMp4() {
        byte[] single = mp4(4_096);
        server.serve("/single.mp4", 200, "video/mp4", single, single.length);
        MediaSave.policyForTests = policy;
        MediaSaveTest.Gallery rows = Robolectric.setupContentProvider(MediaSaveTest.Gallery.class, MediaStore.AUTHORITY);
        ByteArrayOutputStream published = new ByteArrayOutputStream();
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(rows.videoUri(1), published);
        Settings.SAVE_VIDEOS_AS_MKV.save(true);
        try {
            Downloader.Result result = MediaSave.dashJob(context, video, audio, server.origin() + "/single.mp4")
                    .run(new MediaStoreWriter(context, true), Downloader.SILENT);

            assertEquals(result.toString(), Downloader.Status.OK, result.status);
            assertEquals("the muxer didn't join the pair", PICTURES + SOUNDS, FaultyMuxer.writes.get());
            ContentValues row = rows.rows.get(1L);
            assertEquals("video/mp4", row.getAsString(MediaStore.MediaColumns.MIME_TYPE));
            String name = row.getAsString(MediaStore.MediaColumns.DISPLAY_NAME);
            assertTrue(name, name.endsWith(".mp4"));
            assertEquals(0, server.hits("/single.mp4"));
            String report = LogBufferManager.buildExportText();
            assertTrue(report, report.contains("could not save the video as an MKV, so it's saved as an MP4"));
            assertEquals(0, workFiles());
        } finally {
            Settings.SAVE_VIDEOS_AS_MKV.resetToDefault();
        }
    }

    /** Only VP9, and AV1 before Android 14, skip the muxer. Every other picture keeps the join it always had. */
    @Test
    public void onlyVp9AndAv1BeforeAndroid14SkipTheMuxer() {
        assertTrue(DashSave.ownWriter("vp09.00.40.08", 36));
        assertTrue(DashSave.ownWriter("vp09.00.21.08", 30));
        assertTrue(DashSave.ownWriter("av01.0.08m.08", 33));
        assertFalse(DashSave.ownWriter("av01.0.08m.08", 34));
        assertFalse(DashSave.ownWriter("avc1.64001f", 30));
        assertFalse(DashSave.ownWriter("hvc1.1.6.l93.90", 30));
    }

    @Test
    public void av1MuxerStopFailureRetriesWithOriginalTracks() throws IOException {
        FragmentedMp4ForTests picture = FragmentedMp4ForTests.picture("av01", 1080, 1920, 15_360);
        picture.fragment(0L).add(3000, 512, FragmentedMp4ForTests.SYNC, 0)
                .add(500, 512, FragmentedMp4ForTests.NON_SYNC, 0);
        FragmentedMp4ForTests sound = Mp4JoinTest.aacSound();
        File folder = DashSave.workFolder(context);
        File videoFile = File.createTempFile("video", ".mp4", folder);
        File audioFile = File.createTempFile("audio", ".mp4", folder);
        File joined = File.createTempFile("joined", ".mp4", folder);
        try {
            java.nio.file.Files.write(videoFile.toPath(), picture.build());
            java.nio.file.Files.write(audioFile.toPath(), sound.build());
            FaultyMuxer.failStop = true;

            assertTrue(DashSave.joinMp4(videoFile, audioFile, joined, "av01.0.08m.10", "mp4a.40.2", 35,
                    Downloader.SILENT));

            PlainMp4ForTests.Movie movie = PlainMp4ForTests.read(java.nio.file.Files.readAllBytes(joined.toPath()));
            assertEquals(2, movie.tracks.size());
            assertEquals("av01", movie.tracks.get(0).sampleEntry);
            assertArrayEquals(picture.sampleDescriptions(), movie.tracks.get(0).sampleDescriptions);
            assertEquals(2, movie.tracks.get(0).count());
            assertArrayEquals(picture.content(0), movie.tracks.get(0).sample(movie.file, 0));
            assertEquals("mp4a", movie.tracks.get(1).sampleEntry);
            assertEquals(sound.samples().size(), movie.tracks.get(1).count());
            assertEquals(2, Samples.released.get());
            assertEquals(1, FaultyMuxer.released.get());
        } finally {
            videoFile.delete();
            audioFile.delete();
            joined.delete();
        }
    }

    @Test
    public void xheAudioKeepsItsOriginalSampleDescriptionAndSamples() throws IOException {
        FragmentedMp4ForTests picture = FragmentedMp4ForTests.picture("avc1", 720, 1280, 15_360);
        picture.fragment(0L).add(3000, 512, FragmentedMp4ForTests.SYNC, 0);
        FragmentedMp4ForTests sound = Mp4JoinTest.aacSound();
        // A synthetic ES descriptor with an escaped audio object type 42 (USAC), rather than
        // AAC-LC. The samples are test patterns, not decodable audio: this checks exact copying.
        sound.audioEsds = new byte[] {0, 0, 0, 0, 3, 26, 0, 1, 0, 4, 18, 0x40, 0x15, 0, 0, 0,
                0, 1, (byte) 0xF4, 0, 0, 1, (byte) 0xF4, 0, 5, 3, (byte) 0xF9, 0x40, 0x40, 6, 1, 2};
        File folder = DashSave.workFolder(context);
        File videoFile = File.createTempFile("video", ".mp4", folder);
        File audioFile = File.createTempFile("audio", ".mp4", folder);
        File joined = File.createTempFile("joined", ".mp4", folder);
        try {
            java.nio.file.Files.write(videoFile.toPath(), picture.build());
            java.nio.file.Files.write(audioFile.toPath(), sound.build());
            FaultyMuxer.failStop = true;
            assertTrue(DashSave.joinMp4(videoFile, audioFile, joined, "avc1.64001f", "mp4a.40.42", 35,
                    Downloader.SILENT));
            PlainMp4ForTests.Movie movie = PlainMp4ForTests.read(java.nio.file.Files.readAllBytes(joined.toPath()));
            assertEquals(2, movie.tracks.size());
            assertArrayEquals(sound.sampleDescriptions(), movie.tracks.get(1).sampleDescriptions);
            assertEquals(sound.samples().size(), movie.tracks.get(1).count());
            assertArrayEquals(sound.content(0), movie.tracks.get(1).sample(movie.file, 0));
            assertEquals(0, FaultyMuxer.writes.get());
        } finally {
            videoFile.delete();
            audioFile.delete();
            joined.delete();
        }
    }

    @Test
    public void anUnavailableBestTrackTriesTheNextDashTrackBeforeTheProgressiveFile() {
        FragmentedMp4ForTests picture = FragmentedMp4ForTests.picture("vp09", 1080, 1920, 15_360);
        picture.fragment(0L).add(3000, 512, FragmentedMp4ForTests.SYNC, 0);
        FragmentedMp4ForTests sound = Mp4JoinTest.aacSound();
        byte[] videoBytes = picture.build();
        byte[] audioBytes = sound.build();
        byte[] single = mp4(4096);
        server.serve("/best.mp4", 404, "video/mp4", new byte[0], 0);
        server.serve("/next.mp4", 200, "video/mp4", videoBytes, videoBytes.length);
        server.serve("/sound.mp4", 200, "audio/mp4", audioBytes, audioBytes.length);
        server.serve("/single.mp4", 200, "video/mp4", single, single.length);
        DashManifest.Track best = new DashManifest.Track("video/mp4", "vp09.00.40.08", 1080, 1920,
                2_000_000, server.origin() + "/best.mp4", 1080);
        DashManifest.Track next = new DashManifest.Track("video/mp4", "vp09.00.40.08", 1080, 1920,
                1_500_000, server.origin() + "/next.mp4", 1080);
        DashManifest.Track audio = new DashManifest.Track("audio/mp4", "mp4a.40.2", 0, 0,
                128_000, server.origin() + "/sound.mp4");
        List<DashManifest.Track> tracks = Arrays.asList(next, best, audio);
        MediaSave.Rendition fallback = new MediaSave.Rendition(server.origin() + "/single.mp4", 720, 1280, 0);
        MediaSave.DashChoice choice = MediaSave.DashChoice.of(tracks, Collections.singletonList(fallback),
                DownloadQuality.BEST, false, true, null);
        assertEquals(best, choice.taken.video);
        MediaSave.policyForTests = policy;
        MediaSaveTest.Gallery rows = Robolectric.setupContentProvider(MediaSaveTest.Gallery.class, MediaStore.AUTHORITY);
        ByteArrayOutputStream published = new ByteArrayOutputStream();
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(rows.videoUri(1), published);
        Downloader.Result result = MediaSave.saveOriginalDash(context, tracks, choice, DownloadQuality.BEST,
                true, new MediaStoreWriter(context, true), Downloader.SILENT);
        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        assertTrue("a lower-bitrate substitute is not a full-quality save", result.lower);
        assertEquals(1, server.hits("/best.mp4"));
        assertEquals(1, server.hits("/next.mp4"));
        assertEquals(0, server.hits("/single.mp4"));
        PlainMp4ForTests.Movie movie = PlainMp4ForTests.read(published.toByteArray());
        assertEquals("vp09", movie.tracks.get(0).sampleEntry);
        assertArrayEquals(picture.content(0), movie.tracks.get(0).sample(movie.file, 0));
        assertEquals(0, workFiles());
    }

    @Test
    public void aProgressiveFileWaitsForEveryPreferredDashCandidate() {
        retryRankedTracksBeforeFile(true);
    }

    @Test
    public void aProgressiveFileWinsAfterThePreferredDashCandidatesFail() {
        retryRankedTracksBeforeFile(false);
    }

    private void retryRankedTracksBeforeFile(boolean lastPreferredWorks) {
        FragmentedMp4ForTests picture = FragmentedMp4ForTests.picture("vp09", 1080, 1920, 15_360);
        picture.fragment(0L).add(3000, 512, FragmentedMp4ForTests.SYNC, 0);
        byte[] single = mp4(4096);
        server.serve("/best.mp4", 403, "text/plain", new byte[0], 0);
        server.serve("/av1.mp4", 403, "text/plain", new byte[0], 0);
        if (lastPreferredWorks) {
            server.serve("/vp9.mp4", "video/mp4", picture.build());
        } else {
            server.serve("/vp9.mp4", 403, "text/plain", new byte[0], 0);
        }
        server.serve("/lower.mp4", "video/mp4", picture.build());
        server.serve("/sound.mp4", "audio/mp4", Mp4JoinTest.aacSound().build());
        server.serve("/single.mp4", "video/mp4", single);
        DashManifest.Track best = new DashManifest.Track("video/mp4", "vp09.00.40.08", 1080, 1920,
                2_500_000, server.origin() + "/best.mp4", 1080);
        DashManifest.Track av1 = new DashManifest.Track("video/mp4", "av01.0.08m.08", 1080, 1920,
                1_800_000, server.origin() + "/av1.mp4", 1080);
        DashManifest.Track vp9 = new DashManifest.Track("video/mp4", "vp09.00.40.08", 1080, 1920,
                2_000_000, server.origin() + "/vp9.mp4", 1080);
        DashManifest.Track lower = new DashManifest.Track("video/mp4", "vp09.00.40.08", 1080, 1920,
                1_500_000, server.origin() + "/lower.mp4", 1080);
        DashManifest.Track audio = new DashManifest.Track("audio/mp4", "mp4a.40.2", 0, 0,
                128_000, server.origin() + "/sound.mp4");
        List<DashManifest.Track> tracks = Arrays.asList(lower, av1, audio, vp9, best);
        MediaSave.Rendition fallback = new MediaSave.Rendition(server.origin() + "/single.mp4", 1080, 1920, 1_900_000);
        assertEquals(Arrays.asList(best, av1, vp9, lower),
                DashManifest.rankedVideos(tracks, true, DownloadQuality.BEST, false));
        MediaSave.DashChoice choice = MediaSave.DashChoice.of(tracks, Collections.singletonList(fallback),
                DownloadQuality.BEST, false, true);
        assertEquals(best, choice.taken.video);
        MediaSave.policyForTests = policy;
        MediaSaveTest.Gallery rows = Robolectric.setupContentProvider(MediaSaveTest.Gallery.class, MediaStore.AUTHORITY);
        ByteArrayOutputStream published = new ByteArrayOutputStream();
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(rows.videoUri(1), published);
        Downloader.Result result = MediaSave.saveOriginalDash(context, tracks, choice, DownloadQuality.BEST,
                true, new MediaStoreWriter(context, true), Downloader.SILENT);
        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        assertEquals(1, server.hits("/best.mp4"));
        assertEquals(1, server.hits("/av1.mp4"));
        assertEquals(1, server.hits("/vp9.mp4"));
        assertEquals(0, server.hits("/lower.mp4"));
        assertEquals(lastPreferredWorks ? 0 : 1, server.hits("/single.mp4"));
        if (lastPreferredWorks) {
            PlainMp4ForTests.Movie movie = PlainMp4ForTests.read(published.toByteArray());
            assertEquals("vp09", movie.tracks.get(0).sampleEntry);
            assertArrayEquals(picture.content(0), movie.tracks.get(0).sample(movie.file, 0));
        } else {
            assertArrayEquals(single, published.toByteArray());
        }
        assertEquals(0, workFiles());
    }

    @Test
    public void anExpiredAudioUrlRetriesTheSamePictureWithAnotherUrlOfTheSameCodec() {
        retryExpiredSound(false);
    }

    @Test
    public void anExpiredAudioUrlIsNotUsedAgainWithTheNextPicture() {
        retryExpiredSound(true);
    }

    private void retryExpiredSound(boolean brokenBestPicture) {
        FragmentedMp4ForTests picture = FragmentedMp4ForTests.picture("vp09", 1080, 1920, 15_360);
        picture.fragment(0L).add(3000, 512, FragmentedMp4ForTests.SYNC, 0);
        FragmentedMp4ForTests sound = Mp4JoinTest.aacSound();
        server.serve("/best.mp4", "video/mp4", brokenBestPicture ? mp4(4096) : picture.build());
        server.serve("/next.mp4", "video/mp4", picture.build());
        server.serve("/expired.mp4", 403, "text/plain", new byte[0], 0);
        server.serve("/alternate.mp4", "audio/mp4", sound.build());
        server.serve("/single.mp4", "video/mp4", mp4(4096));
        DashManifest.Track best = new DashManifest.Track("video/mp4", "vp09.00.40.08", 1080, 1920,
                2_000_000, server.origin() + "/best.mp4", 1080);
        DashManifest.Track next = new DashManifest.Track("video/mp4", "vp09.00.40.08", 1080, 1920,
                1_500_000, server.origin() + "/next.mp4", 1080);
        DashManifest.Track expired = new DashManifest.Track("audio/mp4", "mp4a.40.2", 0, 0,
                128_000, server.origin() + "/expired.mp4");
        DashManifest.Track alternate = new DashManifest.Track("audio/mp4", "mp4a.40.2", 0, 0,
                96_000, server.origin() + "/alternate.mp4");
        List<DashManifest.Track> tracks = Arrays.asList(best, next, expired, alternate);
        MediaSave.DashChoice choice = MediaSave.DashChoice.of(tracks, Collections.emptyList(),
                DownloadQuality.BEST, false, true, null);
        assertEquals(best, choice.taken.video);
        assertEquals(expired, choice.taken.audio);
        MediaSave.policyForTests = policy;
        MediaSaveTest.Gallery rows = Robolectric.setupContentProvider(MediaSaveTest.Gallery.class, MediaStore.AUTHORITY);
        ByteArrayOutputStream published = new ByteArrayOutputStream();
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(rows.videoUri(1), published);
        Downloader.Result result = MediaSave.saveOriginalDash(context, tracks, choice, DownloadQuality.BEST,
                true, new MediaStoreWriter(context, true), Downloader.SILENT);
        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        assertTrue("the substitute sound has a lower bitrate", result.lower);
        assertEquals(1, server.hits("/expired.mp4"));
        assertEquals(2, server.hits("/best.mp4"));
        assertEquals(brokenBestPicture ? 1 : 0, server.hits("/next.mp4"));
        assertEquals(brokenBestPicture ? 2 : 1, server.hits("/alternate.mp4"));
        assertEquals(0, server.hits("/single.mp4"));
        PlainMp4ForTests.Movie movie = PlainMp4ForTests.read(published.toByteArray());
        assertEquals(2, movie.tracks.size());
        assertArrayEquals(picture.content(0), movie.tracks.get(0).sample(movie.file, 0));
        assertArrayEquals(sound.content(0), movie.tracks.get(1).sample(movie.file, 0));
        assertEquals(0, workFiles());
    }

    /**
     * A conversion to H.264 runs after both tracks are down and before the join (#236). Robolectric
     * has no codecs, so it fails the way a phone without a fitting decoder does: a build error that
     * says so, nothing joined or sent to the gallery, and no work file left.
     */
    @Test
    public void aConversionTheCodecsCantDoEndsTheSaveCleanly() {
        Gallery gallery = new Gallery();
        Downloader.Result result = DashSave.save(context, video, audio, true, false, gallery, policy,
                Downloader.MAX_BYTES, Downloader.SILENT);

        assertEquals(result.toString(), Downloader.Status.BUILD_ERROR, result.status);
        assertTrue(result.toString(), result.toString().contains("could not be converted to H.264: the phone has no "
                + "decoder of video/avc"));
        assertFalse("a failed conversion reached the gallery", gallery.opened);
        assertEquals("the muxer joined a picture that was never converted", 0, FaultyMuxer.writes.get());
        assertEquals("a failed conversion left its work files", 0, workFiles());
        String report = LogBufferManager.buildExportText();
        assertTrue(report, report.contains("the picture was not converted to H.264: the phone has no decoder of video/avc"));
    }

    private Downloader.Result runConverting(DashManifest.Track picture, DashManifest.Pick instead) {
        MediaSave.policyForTests = policy;
        MediaSaveTest.Gallery rows = Robolectric.setupContentProvider(MediaSaveTest.Gallery.class, MediaStore.AUTHORITY);
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(rows.videoUri(1), new ByteArrayOutputStream());
        return MediaSave.dashJob(context, picture, audio, null, DownloadQuality.BEST, true, instead)
                .run(new MediaStoreWriter(context, true), Downloader.SILENT);
    }

    /**
     * When the conversion fails and the save would fall back to the same picture, it joins the one
     * it already fetched: nothing is fetched twice.
     */
    @Test
    public void aFailedConversionJoinsThePictureItFetched() {
        Downloader.Result result = runConverting(video, new DashManifest.Pick(video, audio));

        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        assertEquals(PICTURES + SOUNDS, FaultyMuxer.writes.get());
        String report = LogBufferManager.buildExportText();
        assertTrue(report, report.contains("the conversion ended with BUILD_ERROR (the picture could not be converted "
                + "to H.264: the phone has no decoder of video/avc"));
        assertTrue(report, report.contains(", joining the picture as it is"));
        assertFalse("the same tracks were saved again", report.contains("saving the tracks as they are"));
        assertEquals(0, workFiles());
    }

    /**
     * When the conversion of the full size fails, the save takes the H.264 pair it would have
     * without it, so the person still gets a file other apps can open, only smaller.
     */
    @Test
    public void aFailedConversionSavesTheH264PairInstead() {
        byte[] body = mp4(1_000);
        server.serve("/full.mp4", 200, "video/mp4", body, body.length);
        DashManifest.Track full = new DashManifest.Track("video/mp4", "avc1.640028", 1920, 1080, 3_000_000,
                server.origin() + "/full.mp4");

        Downloader.Result result = runConverting(full, new DashManifest.Pick(video, audio));

        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        assertEquals(PICTURES + SOUNDS, FaultyMuxer.writes.get());
        String report = LogBufferManager.buildExportText();
        assertTrue(report, report.contains("the DASH save ended with BUILD_ERROR (the picture could not be converted "
                + "to H.264: the phone has no decoder of video/avc"));
        assertTrue(report, report.contains("saving the tracks as they are: video/mp4 avc1.64001f 1280x720 1200kbps"));
        assertFalse(report, report.contains("joining the picture as it is"));
        assertEquals(0, workFiles());
    }

    /**
     * With only xHE-AAC in the manifest, the converted picture's sound is the single file's (#236):
     * that file is fetched as the sound, never the manifest's sound. A whole file can't be joined as
     * it is, so a conversion that fails saves the single file in its place, even when the picture
     * itself is what a failed conversion would otherwise join as it is.
     */
    @Test
    public void theSingleFilesSoundIsFetchedForAConvertedPicture() {
        byte[] single = mp4(4_096);
        server.serve("/single.mp4", 200, "video/mp4", single, single.length);
        MediaSave.policyForTests = policy;
        MediaSaveTest.Gallery rows = Robolectric.setupContentProvider(MediaSaveTest.Gallery.class, MediaStore.AUTHORITY);
        ByteArrayOutputStream published = new ByteArrayOutputStream();
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(rows.videoUri(1), published);

        Downloader.Result result = MediaSave.dashJob(context, video, null,
                MediaSave.Rendition.of(server.origin() + "/single.mp4"), DownloadQuality.BEST, true,
                new DashManifest.Pick(video, null), true)
                .run(new MediaStoreWriter(context, true), Downloader.SILENT);

        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        assertArrayEquals("the single file wasn't what reached the gallery", single, published.toByteArray());
        assertEquals("fetched as the sound, then as the file saved in the picture's place", 2,
                server.hits("/single.mp4"));
        assertEquals(0, server.hits("/a.mp4"));
        assertEquals("the muxer joined a picture that was never converted", 0, FaultyMuxer.writes.get());
        String report = LogBufferManager.buildExportText();
        assertTrue(report, report.contains("the DASH save ended with BUILD_ERROR (the picture could not be converted "
                + "to H.264: the phone has no decoder of video/avc"));
        assertFalse(report, report.contains("joining the picture as it is"));
        assertEquals(0, workFiles());
    }

    /** Keeps what the gallery was sent. */
    private static final class Kept implements Downloader.Sink {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        @Override public OutputStream open(String mime) {
            return bytes;
        }

        @Override public void commit() {
        }

        @Override public void abandon() {
        }
    }

    /** A cancel that lands once the last sample is written still wins over publication. */
    @Test
    public void aCancelAfterTheLastSampleLeavesNoGalleryRow() {
        CancelWhen progress = new CancelWhen(() -> FaultyMuxer.stops.get() > 0);
        Gallery gallery = new Gallery();

        Downloader.Result result = DashSave.save(context, video, audio, gallery, policy, Downloader.MAX_BYTES, progress);

        assertEquals(result.toString(), Downloader.Status.CANCELLED, result.status);
        assertFalse("a save cancelled before publication opened a gallery row", gallery.opened);
        assertEquals(0, workFiles());
    }

    /**
     * HushGram's settings cancel a save the way its notification does: SaveControl.cancel on a
     * save they list, here while it's listed as joining. The join stops at its next sample.
     */
    @Test
    public void aCancelFromTheSettingsListStopsTheJoin() throws Exception {
        java.util.List<SaveControl.Phase> seen = new java.util.ArrayList<>();
        FaultyMuxer.afterWrite = () -> {
            if (FaultyMuxer.writes.get() != 1_000) return;
            for (SaveControl.Running save : SaveControl.running()) {
                seen.add(save.phase);
                SaveControl.cancel(save.id);
            }
        };

        String report = runOnTheWorker();

        assertEquals("the save wasn't listed as joining", java.util.Collections.singletonList(SaveControl.Phase.JOINING),
                seen);
        assertEquals("samples were written after the cancel", 1_000, FaultyMuxer.writes.get());
        assertTrue("a cancelled save is still listed", SaveControl.running().isEmpty());
        assertTrue(report, report.contains("save finished: CANCELLED (cancelled during the join)"));
        assertEquals("both extractors", 2, Samples.released.get());
    }

    /** A muxer that can't stop used to skip both extractors, and hid the failure that came first. */
    @Test
    public void aMuxerThatFailsToStopStillReleasesBothExtractors() throws Exception {
        FaultyMuxer.failStop = true;
        String report = runOnTheWorker();

        assertEquals("both extractors", 2, Samples.released.get());
        assertEquals(1, FaultyMuxer.released.get());
        assertTrue(report, report.contains("DashSave | ERROR | the DASH save failed"));
        assertTrue(report, report.contains("save finished: BUILD_ERROR (the tracks could not be joined)"));
    }

    @Test
    public void aMuxerThatFailsToReleaseStillReleasesBothExtractors() throws Exception {
        FaultyMuxer.failRelease = true;
        runOnTheWorker();

        assertEquals("both extractors", 2, Samples.released.get());
    }

    @Test
    public void theFirstFailureIsTheOneReported() throws Exception {
        FaultyMuxer.failWriteAt = 5;
        FaultyMuxer.failStop = true;
        String report = runOnTheWorker();

        assertTrue(report, report.contains("Exception: " + FaultyMuxer.WRITE_FAILED));
        assertFalse(report, report.contains("Exception: " + FaultyMuxer.STOP_FAILED));
        assertEquals("both extractors", 2, Samples.released.get());
        assertEquals(1, FaultyMuxer.released.get());
    }

    /**
     * The save as a tap runs it, on its worker with its notification. Its job and notification are
     * gone after it, however it ended.
     */
    private String runOnTheWorker() throws InterruptedException {
        MediaSave.policyForTests = policy;
        Thread worker = MediaSave.start(context, true, MediaSave.dashJob(context, video, audio, null));
        worker.join(30_000);
        assertFalse("the save never finished", worker.isAlive());
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        NotificationManager manager = context.getSystemService(NotificationManager.class);
        for (Notification shown : Shadows.shadowOf(manager).getAllNotifications()) {
            assertFalse("the failed save's notification stayed up", SaveControl.CHANNEL.equals(shown.getChannelId()));
        }
        assertEquals(0, MediaSave.savesInFlight());
        assertEquals("a failed join left its work files", 0, workFiles());
        return LogBufferManager.buildExportText();
    }

    /**
     * An extractor over a run of samples: the picture file or the sound file, by the name the
     * save gives its work file. Counts every release.
     */
    @Implements(MediaExtractor.class)
    public static class Samples {
        static final AtomicInteger released = new AtomicInteger();
        /** Releases of extractors that read a joined file back for the report. */
        static final AtomicInteger readBack = new AtomicInteger();
        /** The largest sample each track declares, or 0 to declare none. */
        static volatile int maxInputSize;

        private boolean picture;
        /** A joined file: the picture's track, then the sound's. */
        private boolean joined;
        private boolean selected;
        private int at;

        static void reset() {
            released.set(0);
            readBack.set(0);
            maxInputSize = 0;
        }

        @Implementation
        protected void setDataSource(String path) throws IOException {
            String name = new File(path).getName();
            if (name.startsWith("video")) picture = true;
            else if (name.startsWith("joined")) joined = true;
            else if (!name.startsWith("audio")) throw new IOException("not a track: " + name);
        }

        @Implementation
        protected int getTrackCount() {
            return joined ? 2 : 1;
        }

        @Implementation
        protected MediaFormat getTrackFormat(int index) {
            MediaFormat format = picture || (joined && index == 0)
                    ? MediaFormat.createVideoFormat("video/avc", 1280, 720)
                    : MediaFormat.createAudioFormat("audio/mp4a-latm", 44_100, 2);
            if (maxInputSize > 0) format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxInputSize);
            return format;
        }

        @Implementation
        protected void selectTrack(int index) {
            selected = true;
        }

        private int count() {
            return picture ? PICTURES : SOUNDS;
        }

        @Implementation
        protected int readSampleData(ByteBuffer buffer, int offset) {
            if (!selected || at >= count()) return -1;
            int size = picture ? 5_000 : 370;
            buffer.position(offset);
            buffer.put(new byte[size]);
            return size;
        }

        @Implementation
        protected boolean advance() {
            at++;
            return at < count();
        }

        @Implementation
        protected long getSampleTime() {
            if (at >= count()) return -1;
            return picture ? at * 33_333L : at * 23_220L;
        }

        @Implementation
        protected int getSampleFlags() {
            return picture && at % 30 == 0 ? MediaExtractor.SAMPLE_FLAG_SYNC : 0;
        }

        @Implementation
        protected void release() {
            (joined ? readBack : released).incrementAndGet();
        }
    }

    /** Robolectric's muxer, which can be told to fail a write, the stop or the release. */
    @Implements(MediaMuxer.class)
    public static class FaultyMuxer extends ShadowMediaMuxer {
        static final String WRITE_FAILED = "a sample could not be written";
        static final String STOP_FAILED = "the muxer could not stop";
        static final AtomicInteger writes = new AtomicInteger();
        static final AtomicInteger stops = new AtomicInteger();
        static final AtomicInteger released = new AtomicInteger();
        /**
         * The muxers this test made. A muxer whose release failed keeps its native handle, and its
         * finalizer releases it again during some later test.
         */
        static final java.util.Set<Long> made = java.util.concurrent.ConcurrentHashMap.newKeySet();
        static volatile int failWriteAt = -1;
        static volatile boolean failStop;
        static volatile boolean failRelease;
        /** Run after each sample is written, on the save's thread. */
        static volatile Runnable afterWrite;

        static void reset() {
            writes.set(0);
            stops.set(0);
            released.set(0);
            made.clear();
            failWriteAt = -1;
            failStop = false;
            failRelease = false;
            afterWrite = null;
        }

        @Implementation
        protected static long nativeSetup(java.io.FileDescriptor fd, int format) throws IOException {
            long handle = ShadowMediaMuxer.nativeSetup(fd, format);
            made.add(handle);
            return handle;
        }

        @Implementation
        protected static void nativeWriteSampleData(long nativeObject, int trackIndex, ByteBuffer byteBuf,
                int offset, int size, long presentationTimeUs, int flags) {
            if (writes.get() == failWriteAt) throw new IllegalStateException(WRITE_FAILED);
            ShadowMediaMuxer.nativeWriteSampleData(nativeObject, trackIndex, byteBuf, offset, size,
                    presentationTimeUs, flags);
            writes.incrementAndGet();
            Runnable after = afterWrite;
            if (after != null) after.run();
        }

        @Implementation
        protected static void nativeStop(long nativeObject) {
            stops.incrementAndGet();
            // Robolectric's stop closes the output file, which Windows can't delete while it's open.
            ShadowMediaMuxer.nativeStop(nativeObject);
            if (failStop) throw new IllegalStateException(STOP_FAILED);
        }

        @Implementation
        protected static void nativeRelease(long nativeObject) {
            ReleasingMuxer.closeUnstopped(nativeObject);
            if (made.contains(nativeObject)) released.incrementAndGet();
            if (failRelease) throw new IllegalStateException("the muxer could not be released");
        }
    }
}
