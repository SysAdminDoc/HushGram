/*
 * Forked from:
 * https://github.com/andrewliang25/morphe-patches/blob/5db2e57e133aede5297c48b419168cf30fd89953/extensions/extension/src/main/java/app/andrewliang/extension/DashSave.java
 * Copyright 2026 Andrew Liang (GPL-3.0).
 *
 * Modified for Hushfacebook (Facebook), 2026.
 * Modified for HushGram (Instagram), 2026.
 * The ranking of a manifest's pictures, the walk down them when a join fails and the AV1 join retry
 * are Hiiva's, from PR #1058: https://github.com/SysAdminDoc/HushGram/pull/1058
 */
package app.hushgram.extension.instagram.download;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.Build;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;

/**
 * Saves one DASH video track and one audio track as one MP4 file.
 *
 * <p>A DASH manifest keeps the picture and the sound in two files. One plain fetch gets each file.
 * Then {@code MediaMuxer} copies the samples of both into one file, or {@link Mp4Join} does for a
 * picture the muxer won't write ({@link #ownWriter}). Neither decodes or encodes them again. So the
 * file has the quality that the player streams, and the join takes less than a second. Only a save
 * that converts a VP9 or AV1 picture to H.264 for other apps encodes it ({@link VideoConvert}).
 *
 * <p>The two tracks and the result go into the cache of the app first, because the muxer must seek
 * in its files. Only the finished file goes into the gallery, through the same
 * {@link Downloader.Sink} as all other saves. So an error at any step leaves nothing in the gallery,
 * and the files in the cache are removed whatever happens.
 */
final class DashSave {

    private DashSave() {}

    /** The source every event of a DASH save carries in the diagnostic report. */
    private static final String SOURCE = "DashSave";

    private static final String CACHE_FOLDER = "hushgram-save";

    /** A file older than this is from a save that the system stopped. */
    private static final long STALE_MS = 60L * 60L * 1000L;

    private static final int DEFAULT_SAMPLE_BUFFER = 2 * 1024 * 1024;

    /** The largest sample a join makes room for. A 1080p key frame runs to a megabyte or two. */
    private static final int MAX_SAMPLE_BUFFER = 16 * 1024 * 1024;

    /** Space the work files leave free on their storage, whatever the running saves want. */
    static final long KEEP_FREE = 128L * 1024L * 1024L;

    /** The free space a test says the work folder's storage has. Never set on a phone. */
    static volatile java.util.function.LongSupplier usableForTests;

    private static volatile Boolean canWriteAv1;

    /**
     * Whether this device can save an AV1 track: whether it has an AV1 decoder, without which it
     * can't play the file. The muxer writes AV1 into an MP4 from Android 14, and {@link Mp4Join}
     * before that.
     */
    static boolean canWriteAv1() {
        if (canWriteAv1 == null) canWriteAv1 = hasAv1Decoder();
        return canWriteAv1;
    }

    private static boolean hasAv1Decoder() {
        try {
            for (MediaCodecInfo codec : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (codec.isEncoder()) continue;
                for (String type : codec.getSupportedTypes()) {
                    if ("video/av01".equalsIgnoreCase(type)) return true;
                }
            }
        } catch (Throwable ignored) {
            // No codec list, so no decoder.
        }

        return false;
    }

    /** Whether this device has a decoder that takes [track]'s picture at its size. */
    static boolean plays(DashManifest.Track track) {
        String type = track.codecs.startsWith("vp09") ? MediaFormat.MIMETYPE_VIDEO_VP9
            : track.codecs.startsWith("av01") ? "video/av01"
            : track.codecs.startsWith("avc") ? MediaFormat.MIMETYPE_VIDEO_AVC : null;
        if (type == null) return false;
        try {
            for (MediaCodecInfo codec : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (codec.isEncoder()) continue;
                for (String supported : codec.getSupportedTypes()) {
                    if (type.equalsIgnoreCase(supported) && codec.getCapabilitiesForType(supported)
                            .getVideoCapabilities().isSizeSupported(track.width, track.height)) return true;
                }
            }
        } catch (Throwable ignored) {
            // No codec list to ask, so no word that it plays.
        }
        return false;
    }

    /**
     * The folder every save works in, created and cleared of what a stopped save left, or
     * {@code null} when the cache can't hold one.
     */
    static File workFolder(Context application) {
        File folder = new File(application.getCacheDir(), CACHE_FOLDER);
        // mkdirs() answers false when another save made the folder a moment ago, so it only
        // failed if the folder still isn't there.
        if (!folder.mkdirs() && !folder.isDirectory()) return null;
        removeStale(folder);
        return folder;
    }

    /**
     * Download [video] and [audio], join them, and write the result to [sink], reporting each
     * track's fetch to [progress] and stopping when it's cancelled. This blocks and never throws.
     * [audio] is {@code null} for a video with no sound. Both tracks go through the same checks as
     * a single file, so nothing reaches the gallery unless both are Meta's media.
     *
     * <p>[maxBytes] holds the two tracks together, the way it holds a single file: the sound gets
     * what the picture left of it, and the joined file is held to it too. So what reaches the
     * gallery is never over the cap, whichever way it was saved.
     */
    static Downloader.Result save(
        Context application,
        DashManifest.Track video,
        DashManifest.Track audio,
        Downloader.Sink sink,
        MediaUrlPolicy policy,
        long maxBytes,
        Downloader.Progress progress
    ) {
        return save(application, video, audio, false, false, sink, policy, maxBytes, progress);
    }

    /**
     * As above. With [convert], the fetched picture is converted to H.264 ({@link VideoConvert})
     * before the join. A conversion that fails ends the save with its reason, or with [orAsItIs],
     * the picture already fetched is joined as it is.
     */
    static Downloader.Result save(
        Context application,
        DashManifest.Track video,
        DashManifest.Track audio,
        boolean convert,
        boolean orAsItIs,
        Downloader.Sink sink,
        MediaUrlPolicy policy,
        long maxBytes,
        Downloader.Progress progress
    ) {
        return save(application, video, audio, null, convert, orAsItIs, sink, policy, maxBytes, progress);
    }

    /**
     * As above. With [soundFrom] and no [audio], the sound is the one in the single file at
     * [soundFrom], fetched whole: the join takes its sound track and leaves its picture (#236, #242).
     * On the [convert] path a conversion that fails ends the save, since only the converted picture is
     * joined with that sound; with [convert] off the picture is joined as it is, with no transcode.
     */
    static Downloader.Result save(
        Context application,
        DashManifest.Track video,
        DashManifest.Track audio,
        String soundFrom,
        boolean convert,
        boolean orAsItIs,
        Downloader.Sink sink,
        MediaUrlPolicy policy,
        long maxBytes,
        Downloader.Progress progress
    ) {
        String soundUrl = audio != null ? audio.url : soundFrom;
        File videoFile = null;
        File audioFile = null;
        File converted = null;
        File joined = null;

        try {
            File folder = workFolder(application);
            if (folder == null) return Downloader.Result.fail(Downloader.Status.WRITE_ERROR, "no cache folder");

            videoFile = File.createTempFile("video", ".mp4", folder);
            Downloader.Result result;
            if (soundUrl == null) {
                result = fetchWork(video.url, Downloader.Kind.VIDEO, videoFile, policy, maxBytes, progress,
                    video.segments);
            } else {
                audioFile = File.createTempFile("audio", ".mp4", folder);
                result = fetchTogether(video.url, video.segments, videoFile, soundUrl,
                    audio != null ? audio.segments : null, audio != null ? Downloader.Kind.AUDIO : Downloader.Kind.VIDEO,
                    audioFile, policy, maxBytes, progress);
            }
            if (!result.ok()) return result;

            boolean isH264 = false;
            if (convert) {
                if (progress.cancelled()) {
                    return Downloader.Result.fail(Downloader.Status.CANCELLED, "cancelled before the conversion");
                }
                converted = File.createTempFile("converted", ".mp4", folder);
                result = VideoConvert.convert(videoFile, converted, video.bandwidth, video.hdr, progress);
                if (result.ok()) {
                    // The picture is in the converted file now, which grows no more.
                    videoFile = discard(videoFile);
                    videoFile = converted;
                    converted = null;
                    holdTo(videoFile, videoFile.length());
                    isH264 = true;
                } else if (!orAsItIs || audio == null && soundFrom != null || result.status == Downloader.Status.CANCELLED) {
                    return result;
                } else {
                    Downloader.Result failed = result;
                    MediaSave.failure(() -> "the conversion ended with " + failed + ", joining the picture as it is",
                        null);
                    converted = discard(converted);
                }
            }

            if (progress.cancelled()) return Downloader.Result.fail(Downloader.Status.CANCELLED, "cancelled before the join");
            joined = File.createTempFile("joined", ".mp4", folder);
            // The joined file is about the size of the two tracks, with boxes of its own on top.
            long tracks = videoFile.length() + (audioFile == null ? 0 : audioFile.length());
            long room = tracks + tracks / 16 + JOIN_BOXES;
            if (reserve(joined, room) < room) {
                return Downloader.Result.noRoom("not enough free space to join the tracks");
            }
            String mime = MkvJoin.wanted() ? joinMkv(videoFile, audioFile, joined, progress) : MP4;
            if (mime == null) return cancelledJoining();
            if (MP4.equals(mime)) {
                if (!joinMp4(videoFile, audioFile, joined, isH264 ? "avc1" : video.codecs,
                        audio == null ? "" : audio.codecs, Build.VERSION.SDK_INT, progress)) {
                    return cancelledJoining();
                }
            }
            // The tracks are in the joined file now. Kept, they'd sit beside it and the gallery's
            // copy of it: the video on the phone four times over.
            videoFile = discard(videoFile);
            audioFile = discard(audioFile);
            // Joining writes boxes of its own, so the file itself is held to the cap as well.
            if (joined.length() > maxBytes) {
                return Downloader.Result.fail(Downloader.Status.TOO_LARGE,
                    "the joined file is " + joined.length() + " bytes, more than " + maxBytes);
            }

            Downloader.Result published = Downloader.publish(joined, mime, sink, progress);
            if (published.ok()) {
                String holds = savedFormat(joined);
                MediaSave.info(() -> "the saved file holds " + holds);
            }
            return published;
        } catch (Throwable t) {
            // A cancel can end the join in a failure of its own, a muxer stopped with no sample
            // for one. It's still the person's cancel.
            if (progress.cancelled()) return cancelledJoining();
            Logger.diagnosticError(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "the DASH save failed", t);
            return Downloader.Result.fail(Downloader.Status.BUILD_ERROR, "the tracks could not be joined");
        } finally {
            discard(videoFile);
            discard(audioFile);
            discard(converted);
            discard(joined);
        }
    }

    /**
     * Whether a picture of [codecs] is joined by {@link Mp4Join} on Android [sdk], rather than by
     * MediaMuxer: VP9, which the muxer never writes into an MP4, and AV1 before Android 14, when the
     * muxer learned it. H.264, H.265 and AV1 from Android 14 keep the muxer, as every save did.
     */
    static boolean ownWriter(String codecs, int sdk) {
        return codecs.startsWith("vp09") || (codecs.startsWith("av01") && sdk < 34);
    }

    /** Keep the original codec configuration, including xHE-AAC's audio sample description. */
    static boolean joinMp4(File video, File audio, File out, String codecs, String audioCodecs, int sdk,
            Downloader.Progress progress) throws IOException {
        if (DashManifest.isXheAac(audioCodecs)) {
            MediaSave.info(() -> "joining the tracks without MediaMuxer to preserve the original xHE-AAC sound");
            return Mp4Join.join(video, audio, out, progress);
        }
        if (ownWriter(codecs, sdk)) {
            String codec = codecs.startsWith("vp09") ? "VP9" : "AV1 before Android 14";
            MediaSave.info(() -> "joining the tracks without MediaMuxer, which can't write " + codec
                    + " into an MP4");
            return Mp4Join.join(video, audio, out, progress);
        }
        try {
            return join(video, audio, out, progress);
        } catch (IOException | RuntimeException nativeFailure) {
            if (progress.cancelled()) return false;
            if (!codecs.startsWith("av01")) throw nativeFailure;
            MediaSave.info(() -> "MediaMuxer could not join AV1; retrying the original tracks with the MP4 writer");
            try {
                // Mp4Join replaces the partial output and preserves the source av1C box verbatim.
                return Mp4Join.join(video, audio, out, progress);
            } catch (IOException | RuntimeException retryFailure) {
                retryFailure.addSuppressed(nativeFailure);
                throw retryFailure;
            }
        }
    }

    // ---------------------------------------------------------------- work files

    /** Room a join keeps for the boxes it writes beside the samples. */
    private static final long JOIN_BOXES = 1024L * 1024L;

    /**
     * The work files of the running saves, each with the size it may grow to. Up to three saves run
     * at once, each with up to two tracks and a joined file. A file listed here is one a save is
     * still using, and cleanup of old files leaves it alone.
     */
    private static final Map<String, Long> WORK = new HashMap<>();

    /**
     * Makes [file] a work file of a running save, which may grow to the answer: at most [wanted],
     * and no more than the storage has free beyond {@link #KEEP_FREE} and what the other work files
     * may still grow by. The file stays the save's until {@link #discard}.
     */
    static long reserve(File file, long wanted) {
        synchronized (WORK) {
            long growing = 0;
            for (Map.Entry<String, Long> other : WORK.entrySet()) {
                growing += Math.max(0L, other.getValue() - new File(other.getKey()).length());
            }
            java.util.function.LongSupplier forTests = usableForTests;
            long usable = forTests != null ? forTests.getAsLong() : file.getParentFile().getUsableSpace();
            long granted = Math.max(0L, Math.min(wanted, usable - KEEP_FREE - growing));
            WORK.put(file.getAbsolutePath(), granted);
            return granted;
        }
    }

    /** [file] won't grow past [size], so it claims no more than that. */
    private static void holdTo(File file, long size) {
        synchronized (WORK) {
            Long granted = WORK.get(file.getAbsolutePath());
            if (granted != null && size >= 0 && size < granted) WORK.put(file.getAbsolutePath(), size);
        }
    }

    /** Whether a running save still uses [file]. Cleanup of work files leaves such a file alone. */
    static boolean inUse(File file) {
        synchronized (WORK) {
            return WORK.containsKey(file.getAbsolutePath());
        }
    }

    /** Deletes [file] and gives up its claim. Answers null, for the variable that held it. */
    static File discard(File file) {
        if (file == null) return null;
        synchronized (WORK) {
            WORK.remove(file.getAbsolutePath());
        }
        Downloader.delete(file);
        return null;
    }

    /**
     * Fetches [url] into the work file [into], which may grow to [cap] as far as the free space
     * allows ({@link #reserve}). A fetch the free space held below the cap fails for want of room,
     * not as a file too large to save. The caller discards [into].
     */
    static Downloader.Result fetchWork(String url, Downloader.Kind kind, File into, MediaUrlPolicy policy, long cap,
            Downloader.Progress progress) {
        return fetchWork(url, kind, into, policy, cap, progress, null);
    }

    /** As above, for a DASH track: in the [segments] Instagram's player asks for, when there are any. */
    static Downloader.Result fetchWork(String url, Downloader.Kind kind, File into, MediaUrlPolicy policy, long cap,
            Downloader.Progress progress, Downloader.Segments segments) {
        long room = reserve(into, cap);
        if (room <= 0 && cap > 0) {
            return Downloader.Result.noRoom("not enough free space for a work file");
        }
        Downloader.Result result = Downloader.fetch(url, kind, into, policy, room, new Downloader.Progress() {
            private boolean sized;

            @Override
            public void transferred(long done, long total) {
                // The first report comes once the answer has begun, with its announced size.
                if (!sized) holdTo(into, total);
                sized = true;
                progress.transferred(done, total);
            }

            @Override
            public void reading(Runnable close) {
                progress.reading(close);
            }

            @Override
            public boolean cancelled() {
                return progress.cancelled();
            }
        }, segments);
        // Fetched, it grows no more, whatever size was announced or not.
        holdTo(into, into.length());
        if (result.status == Downloader.Status.TOO_LARGE && room < cap) {
            return Downloader.Result.noRoom("not enough free space for a work file over " + room + " bytes");
        }
        return result;
    }

    /**
     * Fetches the picture and the sound on a connection each, so a save takes about as long as its
     * larger track rather than both in a row (#493). The sound starts once the picture's answer has
     * said how long it is, since its share of [maxBytes] is what that leaves. A picture of no stated
     * length is fetched first, with the sound after it. The first track to fail ends the other and is
     * the answer. Both fetches are over when this returns, so the caller can discard their files.
     */
    private static Downloader.Result fetchTogether(String pictureUrl, Downloader.Segments pictureSegments,
            File pictureFile, String soundUrl, Downloader.Segments soundSegments, Downloader.Kind soundKind,
            File soundFile, MediaUrlPolicy policy, long maxBytes, Downloader.Progress progress) {
        TwoTracks tracks = new TwoTracks(progress, (pictureSize, sound) ->
            fetchWork(soundUrl, soundKind, soundFile, policy, maxBytes - pictureSize, sound, soundSegments));
        Downloader.Result picture;
        try {
            picture = fetchWork(pictureUrl, Downloader.Kind.VIDEO, pictureFile, policy, maxBytes, tracks.picture,
                pictureSegments);
        } catch (Throwable failure) {
            picture = TwoTracks.failed(failure);
        }
        return tracks.finish(picture, pictureFile.length());
    }

    /** One save's picture and sound fetches, told to its progress as one count and stopped as one. */
    private static final class TwoTracks {
        interface SoundFetch {
            Downloader.Result fetch(long pictureSize, Downloader.Progress sound);
        }

        private final Downloader.Progress progress;
        private final SoundFetch fetchSound;
        final Track picture = new Track();
        private final Track sound = new Track();
        private volatile boolean stopped;
        private volatile Thread soundThread;
        private boolean soundAsked;
        private Downloader.Result failure;

        TwoTracks(Downloader.Progress progress, SoundFetch fetchSound) {
            this.progress = progress;
            this.fetchSound = fetchSound;
        }

        static Downloader.Result failed(Throwable failure) {
            return Downloader.Result.fail(Downloader.Status.NETWORK_ERROR,
                "the fetch failed: " + failure.getClass().getSimpleName()).because(Downloader.Trouble.of(failure))
                .thrown(failure);
        }

        /** Waits for the sound, or fetches it now if it never started. Answers how the pair went. */
        Downloader.Result finish(Downloader.Result pictureResult, long pictureSize) {
            ended(pictureResult, false);
            Thread running = soundThread;
            if (running != null) {
                await(running);
            } else if (pictureResult.ok()) {
                synchronized (this) {
                    picture.heard = true;
                    picture.done = pictureSize;
                    picture.total = pictureSize;
                }
                ended(soundResult(pictureSize), true);
            }
            synchronized (this) {
                return failure != null ? failure : pictureResult;
            }
        }

        private static void await(Thread thread) {
            boolean interrupted = false;
            while (true) {
                try {
                    thread.join();
                    break;
                } catch (InterruptedException again) {
                    interrupted = true;
                }
            }
            if (interrupted) Thread.currentThread().interrupt();
        }

        private Downloader.Result soundResult(long pictureSize) {
            try {
                return fetchSound.fetch(pictureSize, sound);
            } catch (Throwable thrown) {
                return failed(thrown);
            }
        }

        /** The picture's length is known, so the sound can start. Without a thread it waits its turn. */
        private void startSound(long pictureSize) {
            Thread thread = new Thread(() -> ended(soundResult(pictureSize), true), "hushgram-save-sound");
            thread.setDaemon(true);
            try {
                thread.start();
                soundThread = thread;
            } catch (Throwable noThread) {
                MediaSave.failure(() -> "could not fetch the sound beside the picture", noThread);
            }
        }

        /** Takes a finished track's [result]. The first real failure ends the other track. */
        private void ended(Downloader.Result result, boolean soundFailed) {
            if (result.ok()) return;
            synchronized (this) {
                // The track this pair stopped says it was cancelled, which is no news.
                if (stopped && result.status == Downloader.Status.CANCELLED) return;
                if (failure == null) failure = soundFailed ? result.fromSoundFetch() : result;
                stopped = true;
            }
            closeBoth();
        }

        private void closeBoth() {
            Runnable closePicture, closeSound;
            synchronized (this) {
                closePicture = picture.close;
                closeSound = sound.close;
            }
            if (closePicture != null) closePicture.run();
            if (closeSound != null) closeSound.run();
        }

        /** Both tracks' bytes so far, and their whole length once every started track has said its own. */
        private void tell() {
            long done = picture.done + sound.done;
            boolean unknown = picture.total < 0 || (sound.heard && sound.total < 0);
            progress.transferred(done, unknown ? -1 : picture.total + (sound.heard ? sound.total : 0));
        }

        private final class Track implements Downloader.Progress {
            boolean heard;
            long done;
            long total = -1;
            Runnable close;

            @Override
            public void transferred(long done, long total) {
                boolean start = false;
                synchronized (TwoTracks.this) {
                    heard = true;
                    this.done = done;
                    this.total = total;
                    tell();
                    if (this == picture && total >= 0 && !soundAsked && !stopped) {
                        soundAsked = true;
                        start = true;
                    }
                }
                if (start) startSound(total);
            }

            @Override
            public void reading(Runnable close) {
                synchronized (TwoTracks.this) {
                    this.close = close;
                }
                // Told every time, so a cancel that came first still closes this new connection.
                progress.reading(TwoTracks.this::closeBoth);
                if (stopped) close.run();
            }

            @Override
            public boolean cancelled() {
                return stopped || progress.cancelled();
            }
        }
    }

    // ---------------------------------------------------------------- internals

    private static Downloader.Result cancelledJoining() {
        return Downloader.Result.fail(Downloader.Status.CANCELLED, "cancelled during the join");
    }

    private static final String MP4 = "video/mp4";

    /**
     * Joins the tracks into an MKV for {@code Save videos as MKV} (#547). Answers the MKV's MIME
     * when it's written, null when the person cancelled, and the MP4's when the MKV writer can't
     * take a track, so the caller joins an MP4 into the same file instead.
     */
    static String joinMkv(File video, File audio, File joined, Downloader.Progress progress) {
        try {
            if (!MkvJoin.join(video, audio, joined, progress)) return null;
            MediaSave.info(() -> "joined the tracks into an MKV");
            return MkvJoin.MIME;
        } catch (IOException e) {
            if (progress.cancelled()) return null;
            MediaSave.failure(() -> "could not save the video as an MKV, so it's saved as an MP4", e);
            return MP4;
        }
    }

    /**
     * Copy the samples of both files into [out], in order of time. Answers false when [progress]
     * was cancelled first.
     *
     * <p>Each step writes the sample that comes first in time, from either track. A file with all
     * of the video before all of the sound also plays. But a player must then seek across the whole
     * file to start, and some players refuse that.
     *
     * <p>Cancel is read before every sample, between one native read and write and the next. A
     * native call that blocks isn't interrupted, so a cancel waits for that one call at most. Under
     * Robolectric (DashJoinTest) a minute of 720p, 4,384 samples, joined in 37 to 66 ms, and a
     * cancel half way ended the join within 1 ms. A phone's time per sample isn't measured yet.
     */
    private static boolean join(File video, File audio, File out, Downloader.Progress progress) throws IOException {
        MediaExtractor videoIn = null;
        MediaExtractor audioIn = null;
        MediaMuxer muxer = null;
        boolean started = false;
        Throwable failure = null;

        try {
            videoIn = new MediaExtractor();
            videoIn.setDataSource(video.getPath());
            if (audio != null) {
                audioIn = new MediaExtractor();
                audioIn.setDataSource(audio.getPath());
            }
            if (progress.cancelled()) return false;
            progress.joining();

            muxer = new MediaMuxer(out.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);

            int bufferSize = DEFAULT_SAMPLE_BUFFER;

            MediaFormat videoFormat = selectTrack(videoIn, "video/");
            if (videoFormat == null) throw new IOException("the video file holds no video track");
            int videoTrack = muxer.addTrack(videoFormat);
            bufferSize = Math.max(bufferSize, maxInputSize(videoFormat, "video"));

            int audioTrack = -1;
            if (audioIn != null) {
                MediaFormat audioFormat = selectTrack(audioIn, "audio/");
                if (audioFormat == null) throw new IOException("the audio file holds no audio track");
                audioTrack = muxer.addTrack(audioFormat);
                bufferSize = Math.max(bufferSize, maxInputSize(audioFormat, "audio"));
            }

            muxer.start();
            started = true;

            ByteBuffer buffer = ByteBuffer.allocate(bufferSize);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

            // An AAC track with an edit list starts before zero: MediaExtractor reports its
            // priming frames at negative times, and MediaMuxer refuses a negative presentation
            // time. A loop that ended a track at its first negative time copied no sound at all.
            // So a track ends only on an empty read, and both tracks shift by the one lead-in, so
            // the gap between the picture and the sound survives the shift.
            long videoTime = videoIn.getSampleTime();
            long audioTime = audioIn == null ? Long.MAX_VALUE : audioIn.getSampleTime();
            long leadIn = Math.min(0L, Math.min(videoTime, audioIn == null ? 0L : audioTime));

            boolean videoDone = false;
            boolean audioDone = audioIn == null;

            while (!videoDone || !audioDone) {
                if (progress.cancelled()) return false;
                boolean takeVideo = !videoDone && (audioDone || videoTime <= audioTime);
                MediaExtractor from = takeVideo ? videoIn : audioIn;
                int track = takeVideo ? videoTrack : audioTrack;

                buffer.clear();
                int size = from.readSampleData(buffer, 0);
                if (size < 0) {
                    if (takeVideo) videoDone = true; else audioDone = true;
                    continue;
                }

                info.offset = 0;
                info.size = size;
                info.presentationTimeUs = (takeVideo ? videoTime : audioTime) - leadIn;
                info.flags = (from.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                    ? MediaCodec.BUFFER_FLAG_KEY_FRAME
                    : 0;

                muxer.writeSampleData(track, buffer, info);

                boolean more = from.advance();
                long next = more ? from.getSampleTime() : Long.MAX_VALUE;
                if (takeVideo) {
                    videoTime = next;
                    if (!more) videoDone = true;
                } else {
                    audioTime = next;
                    if (!more) audioDone = true;
                }
            }
            return true;
        } catch (Throwable t) {
            failure = t;
            throw t;
        } finally {
            // Each one is released whatever the one before it did. A muxer that failed to stop used
            // to skip both extractors, and its failure took the place of the one that came first.
            Throwable closing = failure;
            if (muxer != null) {
                if (started) closing = attempt(closing, muxer::stop);
                closing = attempt(closing, muxer::release);
            }
            if (videoIn != null) closing = attempt(closing, videoIn::release);
            if (audioIn != null) closing = attempt(closing, audioIn::release);
            if (failure == null && closing != null) {
                throw new IOException("the joined file could not be finished: " + closing.getClass().getSimpleName(),
                    closing);
            }
        }
    }

    /**
     * Runs [step], and answers the failure to report: [failure] when there was one, with the step's
     * own added to it, else the step's.
     */
    static Throwable attempt(Throwable failure, Runnable step) {
        try {
            step.run();
        } catch (Throwable t) {
            if (failure == null) return t;
            failure.addSuppressed(t);
        }
        return failure;
    }

    // ---------------------------------------------------------------- what a saved file holds

    /** The most tracks a saved file's report line describes. */
    private static final int MAX_DESCRIBED_TRACKS = 4;

    /**
     * The short side of the first video track [file] holds, in pixels, or 0 when it has none or the
     * phone can't read it. What a save's "lower" note is weighed against: the file that actually
     * reached the gallery, never a label read off its address or a track's own declared size.
     */
    static int savedVideoShortSide(File file) {
        MediaExtractor extractor = null;
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(file.getPath());
            MediaFormat format = selectTrack(extractor, "video/");
            if (format == null) return 0;
            Integer width = number(format, MediaFormat.KEY_WIDTH);
            Integer height = number(format, MediaFormat.KEY_HEIGHT);
            return width == null || height == null ? 0 : Math.min(width, height);
        } catch (Throwable t) {
            return 0;
        } finally {
            if (extractor != null) attempt(null, extractor::release);
        }
    }

    /**
     * What [file] holds, read back from the file itself: each track's codec and profile, its size or
     * its sample rate and channels, and its duration. Reports like #11 and #14 can't be settled from
     * a candidate's address, its quality label or an MP4 type. What the file doesn't say is
     * "unknown", never a guess: an AAC track names the object type its header declares, which for
     * HE-AAC with implicit signalling is the LC core. Only codec facts go in, cut to a fixed size,
     * and never an address, a path, a name or an id.
     */
    static String savedFormat(File file) {
        MediaExtractor extractor = null;
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(file.getPath());
            int count = extractor.getTrackCount();
            if (count <= 0) return "no track the phone could read";
            StringBuilder tracks = new StringBuilder();
            for (int i = 0; i < Math.min(count, MAX_DESCRIBED_TRACKS); i++) {
                if (tracks.length() > 0) tracks.append(", ");
                tracks.append(describe(extractor.getTrackFormat(i)));
            }
            if (count > MAX_DESCRIBED_TRACKS) tracks.append(", ").append(count - MAX_DESCRIBED_TRACKS).append(" more track(s)");
            return tracks.toString();
        } catch (Throwable t) {
            return "nothing the phone could read (" + t.getClass().getSimpleName() + ")";
        } finally {
            if (extractor != null) attempt(null, extractor::release);
        }
    }

    private static String describe(MediaFormat format) {
        String mime = token(text(format, MediaFormat.KEY_MIME));
        StringBuilder track = new StringBuilder(mime == null ? "a track of unknown type" : mime);
        String codecs = token(text(format, MediaFormat.KEY_CODECS_STRING));
        if (codecs != null) track.append(" (").append(codecs).append(')');
        if (mime != null && mime.startsWith("video/")) {
            track.append(' ').append(videoProfile(mime, number(format, MediaFormat.KEY_PROFILE)));
            Integer width = number(format, MediaFormat.KEY_WIDTH);
            Integer height = number(format, MediaFormat.KEY_HEIGHT);
            track.append(' ').append(width == null || height == null ? "size unknown" : width + "x" + height);
        } else if (mime != null && mime.startsWith("audio/")) {
            if (mime.equals("audio/mp4a-latm")) {
                Integer type = number(format, MediaFormat.KEY_AAC_PROFILE);
                if (type == null) type = number(format, MediaFormat.KEY_PROFILE);
                track.append(' ').append(type == null ? "AAC object type unknown" : "AAC object type " + type + aacName(type));
            }
            Integer rate = number(format, MediaFormat.KEY_SAMPLE_RATE);
            Integer channels = number(format, MediaFormat.KEY_CHANNEL_COUNT);
            track.append(' ').append(rate == null ? "rate unknown" : rate + " Hz");
            track.append(' ').append(channels == null ? "channels unknown" : channels + " ch");
        }
        Long duration = null;
        try {
            if (format.containsKey(MediaFormat.KEY_DURATION)) duration = format.getLong(MediaFormat.KEY_DURATION);
        } catch (Throwable ignored) {
            // Stored as something other than a long: unknown.
        }
        track.append(' ').append(duration == null || duration < 0 ? "duration unknown"
            : String.format(Locale.US, "%.2f s", duration / 1_000_000.0));
        return track.toString();
    }

    /** The profile of a video track, named where it's one of the common ones. */
    private static String videoProfile(String mime, Integer profile) {
        if (profile == null) return "profile unknown";
        String name = null;
        switch (mime) {
            case "video/avc":
                if (profile == MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline) name = "Baseline";
                else if (profile == MediaCodecInfo.CodecProfileLevel.AVCProfileConstrainedBaseline) name = "Constrained Baseline";
                else if (profile == MediaCodecInfo.CodecProfileLevel.AVCProfileMain) name = "Main";
                else if (profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh) name = "High";
                else if (profile == MediaCodecInfo.CodecProfileLevel.AVCProfileConstrainedHigh) name = "Constrained High";
                break;
            case "video/hevc":
                if (profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain) name = "Main";
                else if (profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10) name = "Main 10";
                break;
            case "video/av01":
                if (profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain8) name = "Main 8-bit";
                else if (profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10) name = "Main 10-bit";
                break;
            default:
                break;
        }
        return "profile " + (name == null ? String.valueOf(profile) : name + " (" + profile + ")");
    }

    /** The name of the AAC object type a track declares, for the common ones. */
    private static String aacName(int type) {
        if (type == MediaCodecInfo.CodecProfileLevel.AACObjectLC) return " (LC)";
        if (type == MediaCodecInfo.CodecProfileLevel.AACObjectHE) return " (HE-AAC)";
        if (type == MediaCodecInfo.CodecProfileLevel.AACObjectHE_PS) return " (HE-AAC v2)";
        if (type == MediaCodecInfo.CodecProfileLevel.AACObjectXHE) return " (xHE-AAC)";
        return "";
    }

    private static String text(MediaFormat format, String key) {
        try {
            return format.containsKey(key) ? format.getString(key) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Integer number(MediaFormat format, String key) {
        try {
            return format.containsKey(key) ? format.getInteger(key) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** [value] as a codec token of at most 40 characters, or null when it's anything else. */
    private static String token(String value) {
        if (value == null) return null;
        String token = value.trim().toLowerCase(Locale.US);
        return token.matches("[a-z0-9][a-z0-9./+-]{0,39}") ? token : null;
    }

    /** Select the first track of [kind] and return its format, or {@code null}. */
    static MediaFormat selectTrack(MediaExtractor extractor, String kind) {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            MediaFormat format = extractor.getTrackFormat(i);
            String mime = format.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(kind)) {
                extractor.selectTrack(i);
                return format;
            }
        }
        return null;
    }

    /**
     * The largest sample [format]'s track declares, or 0. The file says so itself, and the buffer
     * used to be allocated at whatever it said, so a track over {@link #MAX_SAMPLE_BUFFER} fails the
     * join and the save goes on to the single file.
     */
    static int maxInputSize(MediaFormat format, String kind) throws IOException {
        int declared;
        try {
            declared = format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)
                ? format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                : 0;
        } catch (Throwable t) {
            return 0;
        }
        if (declared > MAX_SAMPLE_BUFFER) {
            throw new IOException("the " + kind + " track declares samples of " + declared + " bytes, more than the "
                + MAX_SAMPLE_BUFFER + " a join holds");
        }
        return declared;
    }

    private static void removeStale(File folder) {
        File[] files = folder.listFiles();
        if (files == null) return;

        long now = System.currentTimeMillis();
        for (File file : files) {
            // A running save still owns its older files: a picture can wait an hour on its sound.
            if (now - file.lastModified() > STALE_MS && !inUse(file)) Downloader.delete(file);
        }
    }
}
