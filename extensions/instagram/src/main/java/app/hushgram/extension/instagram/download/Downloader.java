/*
 * Forked from:
 * https://github.com/andrewliang25/morphe-patches/blob/5db2e57e133aede5297c48b419168cf30fd89953/extensions/extension/src/main/java/app/andrewliang/extension/Downloader.java
 * Copyright 2026 Andrew Liang (GPL-3.0).
 *
 * Modified for Hushfacebook (Facebook), 2026.
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.download;

import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLProtocolException;

import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;

/**
 * Fetches one address into a file in the cache, checks what arrived, and only then hands it to a
 * {@link Sink}.
 *
 * <p>Holds no Android type, for the same reason as {@link RenditionPicker}: everything here can be
 * run against a local web server under plain JUnit. {@link Sink} is what keeps it that way. The
 * real sink writes through MediaStore. A test sink writes to an array.
 *
 * <p>The shape of this class comes from one measured fact. An address of Facebook carries an
 * {@code oh} and an {@code oe} parameter, the server signs them, and they stop working after a few
 * hours. So there is no queue and no scheduler in here, and the only retries are the ones a fetch
 * the network cut off or stalled partway gets straight away, while its address is seconds old
 * (#546, #792). The fetch starts when the user taps and either finishes or reports why not. That
 * is also why this feature does not use
 * {@code DownloadManager}, which is otherwise the obvious choice. That class queues, and a queued
 * fetch of an address with hours to live is the one thing that cannot be allowed.
 *
 * <p>The address itself comes out of Facebook's objects by reflection, so nothing about it or its
 * answer is trusted. Every hop goes through {@link MediaUrlPolicy}; the answer has to say it is a
 * picture or a video and start like one; and it lands in the cache, whole and checked, before the
 * gallery hears of it. A refused or broken fetch never creates a gallery entry, pending or not.
 */
final class Downloader {

    private Downloader() {}

    /** The source a resume's line carries in the diagnostic report. */
    private static final String SOURCE = "Downloader";

    /** What happened, in the terms that the message to the user needs. */
    enum Status {
        /** The file is written and published. */
        OK,
        /** The server refused the signature. The address is too old to use. */
        EXPIRED,
        /** The server answered, and not with the file. */
        HTTP_ERROR,
        /** The fetch never completed. */
        NETWORK_ERROR,
        /** The bytes arrived incomplete, or they cannot be stored. */
        WRITE_ERROR,
        /**
         * There was nothing to save, or what arrived couldn't be made into one file (tracks that
         * wouldn't join, a photo's music that couldn't be read). Checking the connection or the
         * storage won't help, so the message doesn't ask for it.
         */
        BUILD_ERROR,
        /** The address, a redirect or the answer is not a media file from Meta. */
        REFUSED,
        /** The file is bigger than a save will hold. */
        TOO_LARGE,
        /** The person saving stopped it. */
        CANCELLED
    }

    /**
     * What a failed fetch ran into, as far as the failure shows. A blocked file server, a slow one
     * and a dropped connection all read "check your connection" before, so someone whose Instagram
     * loaded fine had nothing to go on (#1239).
     */
    enum Trouble {
        /** Nothing beyond the status. */
        UNKNOWN,
        /** The phone's lookup has no address for the file server. */
        NOT_FOUND,
        /** The lookup answers with an address that can't be the file server's, or nothing there takes the connection. */
        BLOCKED,
        /** The server answered as someone other than Meta, or the secure connection was turned down. */
        NOT_SECURE,
        /** No answer, or no more of one, within the timeout. */
        TIMED_OUT,
        /** The connection ended early. */
        DROPPED;

        /** What [failure] says of the network, from its kind alone: its text can hold the address. */
        static Trouble of(Throwable failure) {
            if (failure instanceof UnknownHostException) return NOT_FOUND;
            if (failure instanceof SocketTimeoutException) return TIMED_OUT;
            if (failure instanceof ConnectException || failure instanceof NoRouteToHostException) return BLOCKED;
            if (failure instanceof SSLProtocolException) return DROPPED;
            if (failure instanceof SSLException) return NOT_SECURE;
            return failure instanceof IOException ? DROPPED : UNKNOWN;
        }
    }

    /**
     * How a running save says how far it has got, and learns that it was cancelled. Pure Java
     * like the rest of this class: {@link SaveControl} turns it into a notification, and a test
     * can drive it without one.
     */
    interface Progress {
        /** Bytes of the file being fetched so far, and its announced length or -1. Called often. */
        void transferred(long done, long total);

        /**
         * How to close the connection about to be read. A cancel closes it, which is what ends a
         * read that's waiting on the network; a flag alone is only seen between reads. A closer
         * rather than the connection, so only this class touches the network.
         */
        void reading(Runnable close);

        /** Whether the person saving asked to stop. */
        boolean cancelled();

        /** The fetched tracks are being joined into one file. */
        default void joining() {
        }

        /**
         * The fetched picture is being converted to H.264, [percent] of it so far, or -1 when its
         * length isn't known.
         */
        default void converting(int percent) {
        }

        /** The finished file is being copied into the gallery. */
        default void saving() {
        }
    }

    /** No one is watching and nothing can cancel. */
    static final Progress SILENT = new Progress() {
        @Override
        public void transferred(long done, long total) {
        }

        @Override
        public void reading(Runnable close) {
        }

        @Override
        public boolean cancelled() {
            return false;
        }
    };

    /**
     * [progress] told of a second fetch of the same save as the continuation of one that moved
     * [before] bytes. A DASH save fetches its picture and then its sound, and told of each on its
     * own, its notification started over at the sound track and gave that track's size as the
     * whole save's.
     */
    static Progress after(long before, Progress progress) {
        return new Progress() {
            @Override
            public void transferred(long done, long total) {
                progress.transferred(before + done, total < 0 ? -1 : before + total);
            }

            @Override
            public void reading(Runnable close) {
                progress.reading(close);
            }

            @Override
            public boolean cancelled() {
                return progress.cancelled();
            }

            @Override
            public void joining() {
                progress.joining();
            }

            @Override
            public void converting(int percent) {
                progress.converting(percent);
            }

            @Override
            public void saving() {
                progress.saving();
            }
        };
    }

    /** A cancel seen between two reads of a body. */
    private static final class Cancelled extends IOException {
        Cancelled() {
            super("cancelled");
        }
    }

    /** The cache file couldn't be opened or written: the phone's storage, not the network. */
    private static final class StorageFailure extends IOException {
        StorageFailure(IOException cause) {
            super(cause);
        }
    }

    /**
     * The file in the cache a fetch lands in, with each of its failures told apart from the
     * network's. A full or unwritable cache used to reach the person saving as a network failure.
     */
    private static final class CacheFile extends OutputStream {
        private final OutputStream file;

        /** [append] goes on from the bytes a cut-off try left, rather than starting the file over. */
        CacheFile(File into, boolean append) throws StorageFailure {
            try {
                file = new FileOutputStream(into, append);
            } catch (IOException e) {
                throw new StorageFailure(e);
            }
        }

        @Override
        public void write(int value) throws IOException {
            write(new byte[] { (byte) value }, 0, 1);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            try {
                file.write(bytes, offset, length);
            } catch (IOException e) {
                throw new StorageFailure(e);
            }
        }

        @Override
        public void close() throws IOException {
            try {
                file.close();
            } catch (IOException e) {
                throw new StorageFailure(e);
            }
        }
    }

    /** What a save expects to get. The answer has to say so and look it. */
    enum Kind { VIDEO, AUDIO, IMAGE }

    /** A status, and for anything but OK a reason fit for the log (never the address). */
    static final class Result {
        final Status status;
        final String reason;
        /** The type of what was fetched, once it is known to be one. */
        final String mime;
        /**
         * The saved picture is below the best one the manifest offered within the quality setting,
         * the one Facebook's player can show, so the person saving is told.
         */
        final boolean lower;
        /**
         * A failure for want of free space on the phone: a work file or the joined file had no room
         * beyond what a save leaves free ({@code DashSave.KEEP_FREE}) (#348).
         */
        final boolean noRoom;
        /**
         * With [lower], the save fell back to a smaller picture because the phone's storage was low,
         * so the person saving is told storage was the reason (#348).
         */
        final boolean lowStorage;
        /**
         * The answer had begun and the network ended it early: a read the connection dropped, a
         * TLS record that broke (SSLProtocolException on a Redmi Note 7, #546), a body shorter
         * than it announced, or a read that timed out after part of the body came (#792). Another
         * fetch straight away, from the byte it reached, can finish it.
         */
        final boolean cutOff;
        /** The sound fetch, rather than the picture fetch or the join, ended a DASH attempt. */
        final boolean soundFetchFailed;
        /** What the network did to a failed fetch, never null (#1239). */
        final Trouble trouble;
        /** The host a failed fetch asked, for telling a server that can't be reached from one file on it, or null. */
        final String host;
        /** The answer's HTTP status for one the server sent in place of the file, or 0. */
        final int code;
        /** The simple class name of what was thrown, for the list of failed saves (#1239), or null. */
        final String thrown;

        private Result(Status status, String reason, String mime, boolean lower, boolean noRoom, boolean lowStorage,
                boolean cutOff, boolean soundFetchFailed) {
            this(status, reason, mime, lower, noRoom, lowStorage, cutOff, soundFetchFailed, Trouble.UNKNOWN, null, 0, null);
        }

        private Result(Status status, String reason, String mime, boolean lower, boolean noRoom, boolean lowStorage,
                boolean cutOff, boolean soundFetchFailed, Trouble trouble, String host, int code, String thrown) {
            this.status = status;
            this.reason = reason;
            this.mime = mime;
            this.lower = lower;
            this.noRoom = noRoom;
            this.lowStorage = lowStorage;
            this.cutOff = cutOff;
            this.soundFetchFailed = soundFetchFailed;
            this.trouble = trouble;
            this.host = host;
            this.code = code;
            this.thrown = thrown;
        }

        static Result ok(String mime) {
            return new Result(Status.OK, null, mime, false, false, false, false, false);
        }

        static Result fail(Status status, String reason) {
            return new Result(status, reason, null, false, false, false, false, false);
        }

        /** A fetch the network ended partway (#546). */
        static Result cutOff(Status status, String reason) {
            return new Result(status, reason, null, false, false, false, true, false);
        }

        /** A write failure for want of free space (#348). */
        static Result noRoom(String reason) {
            return new Result(Status.WRITE_ERROR, reason, null, false, true, false, false, false);
        }

        /** An answer of [code] in place of the file. */
        static Result answered(Status status, int code) {
            return new Result(status, "the server answered " + code, null, false, false, false, false, false,
                    Trouble.UNKNOWN, null, code, null);
        }

        /** This failure, with what the network did to it. */
        Result because(Trouble trouble) {
            return new Result(status, reason, mime, lower, noRoom, lowStorage, cutOff, soundFetchFailed, trouble, host, code, thrown);
        }

        /** This failure, thrown as [failure]: only its class is kept, as its text can hold the address. */
        Result thrown(Throwable failure) {
            return new Result(status, reason, mime, lower, noRoom, lowStorage, cutOff, soundFetchFailed, trouble, host, code,
                    failure == null ? null : failure.getClass().getSimpleName());
        }

        /**
         * This failure, with the host it asked. The report gets the CDN's own domain, which is what
         * a blocklist or a firewall names, and never the whole host: that names the city it's in.
         */
        Result at(String host) {
            String domain = MediaUrlPolicy.domain(host);
            boolean says = domain != null && status == Status.NETWORK_ERROR && reason != null;
            return new Result(status, says ? reason + ", at " + domain : reason, mime, lower, noRoom, lowStorage, cutOff,
                    soundFetchFailed, trouble, host, code, thrown);
        }

        /** Retain which fetch failed without putting either signed address in the result. */
        Result fromSoundFetch() {
            return new Result(status, reason, mime, lower, noRoom, lowStorage, cutOff, true, trouble, host, code, thrown);
        }

        /** This result, told that the saved picture is below the manifest's. */
        Result lower() {
            return new Result(status, reason, mime, true, noRoom, lowStorage, cutOff, soundFetchFailed, trouble, host, code, thrown);
        }

        /** This result, told that the saved picture is below the manifest's because storage was low. */
        Result lowerForStorage() {
            return new Result(status, reason, mime, true, noRoom, true, cutOff, soundFetchFailed, trouble, host, code, thrown);
        }

        /** This later try's failure, try [number] of the fetch, with the first try's reason for the log. */
        Result after(Result first, int number) {
            String which = number == 2 ? "a second" : number == 3 ? "a third" : number == 4 ? "a fourth" : "try " + number;
            return new Result(status, reason + ", on " + which + (number <= 4 ? " try" : "") + " after " + first.reason,
                    mime, lower, noRoom, lowStorage, cutOff, soundFetchFailed, trouble, host, code, thrown);
        }

        boolean ok() {
            return status == Status.OK;
        }

        @Override
        public String toString() {
            return reason == null ? status.name() : status + " (" + reason + ")";
        }
    }

    /**
     * Where the finished bytes go.
     *
     * <p>{@link #open} is called once, on the worker thread, and only after the whole file has
     * arrived and passed every check. Nothing is created before that, so a refused or broken fetch
     * leaves nothing behind.
     */
    interface Sink {
        OutputStream open(String mime) throws IOException;

        void commit() throws IOException;

        void abandon();
    }

    /** Headers and the already-opened response stream, claimed by exactly one fetch worker. */
    static final class Prepared implements AutoCloseable {
        final HttpURLConnection connection;
        private final DownloadPreparation owner;
        int code;
        String type;
        long length;
        /** The Content-Range of a 206, the answer to a fetch that goes on from a cut-off. */
        String range;
        InputStream stream;
        private boolean closed;

        Prepared(HttpURLConnection connection, DownloadPreparation owner) {
            this.connection = connection;
            this.owner = owner;
        }

        void disconnect() {
            try { connection.disconnect(); } catch (Throwable ignored) { /* The worker still closes its stream. */ }
        }

        @Override public void close() throws IOException {
            if (closed) return;
            closed = true;
            try {
                if (stream != null) stream.close();
            } finally {
                disconnect();
                owner.closed(this);
            }
        }

        void closeQuietly() {
            try { close(); } catch (Throwable ignored) { /* Preserve the result that required cleanup. */ }
        }
    }

    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 20_000;

    /**
     * The read timeout. A test shortens it: the JDK's connection can't be closed under a read
     * that's waiting, so there a cancelled read ends only at the timeout. Android's can, and a
     * cancel ends it at once (see SaveControl.Save.cancel).
     */
    static volatile int readTimeoutMs = READ_TIMEOUT_MS;
    private static final int BUFFER = 64 * 1024;
    static final long MAX_BYTES = 512L * 1024L * 1024L;
    private static final int MAX_REDIRECTS = 5;

    /** The most of an error answer's body that's read, and the longest spent reading it. */
    private static final int DRAIN_BYTES = 64 * 1024;
    private static final long DRAIN_NANOS = 3_000_000_000L;

    /**
     * Enough of the start of a file to tell a container from a page, and to read the first twelve
     * compatible brands of an ftyp box. At 32 bytes only four fit, and an image can list miaf and a
     * profile or two before the brand that names its coding.
     */
    private static final int HEAD = 64;

    private static final String AVIF = "image/avif";
    private static final String HEIC = "image/heic";
    private static final String HEIF = "image/heif";

    /**
     * Fetch [url] into [into], reporting to [progress] and stopping with CANCELLED when it says so.
     * [maxBytes] is the most the file may hold. Blocking. Never throws. On anything but OK, [into]
     * is deleted. The file is asked for whole, in one request with no Range, which is how
     * Instagram's own video source asks for a file it reads from the start.
     */
    static Result fetch(String url, Kind kind, File into, MediaUrlPolicy policy, long maxBytes, Progress progress) {
        return fetch(url, kind, into, policy, maxBytes, progress, null);
    }

    /**
     * As above, for a DASH track whose manifest says where its index is: with [segments], the file
     * is asked for the way Instagram's player asks for it ({@link Segments}), and without, whole.
     *
     * <p>Each request carries Instagram's own User-Agent ({@link AppUserAgent}), the string its
     * network stack sends, and no other header but a Range. Nothing is guessed: a captured address
     * was fetched from an unrelated machine with no header at all and answered 200, so a made-up
     * {@code User-Agent} or {@code Referer} could only make a refusal more likely, while the app's
     * own is what the file server sees from the app's player all along. A build where it can't be
     * read sends none, as saves did before (piko #2304).
     *
     * <p>A fetch the network cut off or stalled partway ({@link Result#cutOff}) is made again at
     * once. A phone whose TLS dropped a long read saved the 720p file in place of a 1080p 60 fps
     * track the next try would have fetched (#546), and on a slow link a read that waited out its
     * timeout halfway did the same, or failed the save (#792). The next try asks for the rest with
     * {@code Range: bytes=N-} from the byte the last one reached, and keeps the 206 only when it
     * goes on from that byte of a file of the same length; a server that answers 200 instead
     * sends the file over from the start. It goes on only while each try gets further than the
     * one before. A try that gets less than {@link #PROGRESS_FLOOR} further counts toward
     * {@link #MAX_TRIES}, and one that keeps the file moving doesn't: on a slow link that cut a
     * read every half minute, four tries in all gave up a 1080p track that was still coming
     * (#792). {@link #MAX_ALL_TRIES} ends the fetch however far each try gets. A connection that
     * ended before the answer began gets one more try too: a kept one the server had closed does
     * that on its first use (#1239). A refusal, an error answer, a server that can't be found, an
     * answer that never starts or a cancel is never tried again. A fetch in segments gives each
     * segment these tries of its own: a cut-off asks for the rest of that segment.
     */
    static Result fetch(String url, Kind kind, File into, MediaUrlPolicy policy, long maxBytes, Progress progress,
            Segments segments) {
        Partial partial = new Partial();
        Result result = segments == null
            ? fetchRange(url, kind, into, policy, maxBytes, progress, partial, -1)
            : fetchSegments(url, kind, into, policy, maxBytes, progress, partial, segments);
        String agent = partial.agent;
        int requests = partial.requests;
        long largest = partial.largest;
        Logger.diagnosticDebug(DiagnosticCategory.DOWNLOADS, SOURCE, () -> (requests == 1 ? "one request" : requests
            + " requests") + (largest > 0 ? ", in ranges of up to " + largest + " bytes" : ", for the whole file")
            + (agent != null ? ", as " + AppUserAgent.product(agent) : ", with no User-Agent"));
        if (result.ok()) return result;
        delete(into);
        return result.status == Status.CANCELLED ? result : result.at(MediaUrlPolicy.host(url));
    }

    /**
     * The bytes from [partial.kept] up to and including [end], or to the end of the file when [end]
     * is -1, with the tries above. Leaves [into] as far as it got for the caller to delete.
     */
    private static Result fetchRange(String url, Kind kind, File into, MediaUrlPolicy policy, long maxBytes,
            Progress progress, Partial partial, long end) {
        partial.end = end;
        partial.number = 1;
        long began = partial.kept;
        Result first = fetchOnce(url, kind, into, policy, maxBytes, progress, partial);
        Result result = first;
        int slow = partial.kept - began < PROGRESS_FLOOR ? 1 : 0;
        while (result.cutOff && slow < MAX_TRIES && partial.number < MAX_ALL_TRIES && !progress.cancelled()) {
            long reached = partial.kept;
            partial.number++;
            result = fetchOnce(url, kind, into, policy, maxBytes, progress, partial);
            if (result.ok() || result.status == Status.CANCELLED) break;
            result = result.after(first, partial.number);
            // A try that got no further than the last won't be helped by another.
            if (partial.kept <= reached) break;
            if (partial.kept - reached < PROGRESS_FLOOR) slow++;
        }
        return result;
    }

    /**
     * A DASH track in the ranges Instagram's player asks for: its initialization and its index in
     * one request, then one request for each segment the index names. A file the index doesn't
     * fully account for gets its remaining bytes in one more request, and a server that answers a
     * range with the whole file ends it there, whole.
     */
    private static Result fetchSegments(String url, Kind kind, File into, MediaUrlPolicy policy, long maxBytes,
            Progress progress, Partial partial, Segments segments) {
        Result result = fetchRange(url, kind, into, policy, maxBytes, progress, partial, segments.indexEnd);
        if (!result.ok() || whole(into, partial)) return result;
        List<long[]> parts = segments.parts(into, partial.expected);
        if (parts != null) {
            for (long[] part : parts) {
                if (progress.cancelled()) return cancelled();
                partial.kept = into.length();
                result = fetchRange(url, kind, into, policy, maxBytes, progress, partial, part[1]);
                if (!result.ok() || whole(into, partial)) return result;
            }
            // Of a file whose length no answer gave, the index's segments are all there is to ask for.
            if (partial.expected < 0) return result;
        }
        if (progress.cancelled()) return cancelled();
        partial.kept = into.length();
        return fetchRange(url, kind, into, policy, maxBytes, progress, partial, -1);
    }

    /** Whether [into] holds the whole of a file of known length. */
    private static boolean whole(File into, Partial partial) {
        return partial.expected >= 0 && into.length() >= partial.expected;
    }

    /**
     * Where a DASH track's index is, as its manifest's {@code SegmentBase} says: the
     * {@code Initialization} range from the file's first byte to [initEnd], and the {@code sidx}
     * box that lists the segments from [indexStart] to [indexEnd]. Instagram's player (ExoPlayer's
     * DASH source under HeroPlayer) asks for the two in one request when one follows the other,
     * and then for each segment the box names in a request of its own, so a save asks the same.
     */
    static final class Segments {
        final long initEnd;
        final long indexStart;
        final long indexEnd;

        /** The most segments a fetch asks for one by one; a longer list is fetched as the rest at once. */
        static final int MAX_PARTS = 10_000;

        private Segments(long initEnd, long indexStart, long indexEnd) {
            this.initEnd = initEnd;
            this.indexStart = indexStart;
            this.indexEnd = indexEnd;
        }

        /**
         * The segments of a track whose initialization is [initialization] and whose index is
         * [index], each a manifest's {@code first-last} range, or null unless the initialization
         * starts the file and the index follows it at once, the only layout Meta's manifests use.
         */
        static Segments of(String initialization, String index) {
            long[] init = byteRange(initialization);
            long[] sidx = byteRange(index);
            if (init == null || sidx == null || init[0] != 0 || sidx[0] != init[1] + 1) return null;
            if (sidx[1] - sidx[0] + 1 > MAX_INDEX) return null;
            return new Segments(init[1], sidx[0], sidx[1]);
        }

        /** The largest index read: twelve bytes a segment, and past ten thousand segments it isn't used. */
        private static final long MAX_INDEX = 32L + 12L * MAX_PARTS;

        /** A manifest's {@code first-last} byte range, or null. */
        private static long[] byteRange(String text) {
            if (text == null) return null;
            int dash = text.indexOf('-');
            if (dash <= 0) return null;
            try {
                long first = Long.parseLong(text.substring(0, dash).trim());
                long last = Long.parseLong(text.substring(dash + 1).trim());
                return first >= 0 && last >= first ? new long[] { first, last } : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }

        /**
         * The first and last byte of each segment the index in [file] names, in order, or null when
         * it names none this can follow: the box isn't a {@code sidx}, lists other indexes, leaves a
         * gap after itself, or runs past the [whole] file.
         */
        List<long[]> parts(File file, long whole) {
            byte[] box = new byte[(int) (indexEnd - indexStart + 1)];
            if (file.length() < indexEnd + 1) return null;
            try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
                in.seek(indexStart);
                in.readFully(box);
            } catch (IOException e) {
                return null;
            }
            return sidx(box, indexStart, whole);
        }

        /** The segments the {@code sidx} box [box], found at byte [at] of a file of [whole] bytes, names. */
        static List<long[]> sidx(byte[] box, long at, long whole) {
            java.nio.ByteBuffer in = java.nio.ByteBuffer.wrap(box);
            try {
                long size = in.getInt() & 0xFFFFFFFFL;
                if (size < 32 || size > box.length || !ascii(box, 4, 4).equals("sidx")) return null;
                in.position(8);
                int version = in.get() & 0xFF;
                in.position(12);
                in.getInt(); // the stream it indexes
                in.getInt(); // its timescale
                long firstOffset;
                if (version == 0) {
                    in.getInt(); // the earliest presentation time
                    firstOffset = in.getInt() & 0xFFFFFFFFL;
                } else if (version == 1) {
                    in.getLong();
                    firstOffset = in.getLong();
                } else {
                    return null;
                }
                in.getShort();
                int count = in.getShort() & 0xFFFF;
                if (count == 0 || count > MAX_PARTS || in.position() + 12L * count > size) return null;
                long start = at + size + firstOffset;
                // The segments have to start right after the box, where the fetch has got to.
                if (firstOffset < 0 || start != at + box.length) return null;
                List<long[]> parts = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    int reference = in.getInt();
                    in.getInt(); // its duration
                    in.getInt(); // where it may start playing
                    // The top bit marks an index of indexes, which a single-file track doesn't have.
                    if (reference < 0) return null;
                    long length = reference & 0x7FFFFFFFL;
                    if (length == 0) return null;
                    long end = start + length - 1;
                    if (whole >= 0 && end >= whole) return null;
                    parts.add(new long[] { start, end });
                    start = end + 1;
                }
                return parts;
            } catch (java.nio.BufferUnderflowException e) {
                return null;
            }
        }
    }

    /** The most tries of one fetch that each get less than {@link #PROGRESS_FLOOR} further (#792). */
    static final int MAX_TRIES = 4;

    /**
     * How much further a try has to get for it not to count toward {@link #MAX_TRIES}. A save's
     * tracks on a 600 kbit link shared six ways got about 250 KB a try between cut-offs.
     */
    static final long PROGRESS_FLOOR = 64 * 1024;

    /**
     * The most tries one fetch makes, however far each gets: enough for a 16 MB track at the
     * 250 KB a try above, and an end for a server that cuts every answer short.
     */
    static final int MAX_ALL_TRIES = 64;

    /**
     * What one try of a fetch leaves for the next: how far the cache file got, and what the first
     * bytes of the file were found to be, which a 206 from the middle of it can't show again.
     */
    private static final class Partial {
        /** Bytes in the cache file the next try can ask the rest after, or 0 to start over. */
        long kept;
        /** The length the whole file was announced as, or -1. */
        long expected = -1;
        String declared;
        String sniffed;
        /** Where this try began writing into the cache file, once it has opened it. */
        long from = -1;
        /** Which try of the range being fetched this is, from 1. */
        int number;
        /** The last byte the range being fetched asks for, or -1 for the rest of the file. */
        long end = -1;
        /** The User-Agent the last request carried, or null, for the report. */
        String agent;
        /** How many requests the fetch made, a redirect's hops counting as one, and the most bytes one asked for by range. */
        int requests;
        long largest;
    }

    private static Result fetchOnce(String url, Kind kind, File into, MediaUrlPolicy policy, long maxBytes,
            Progress progress, Partial partial) {
        partial.from = -1;
        Result result = tryOnce(url, kind, into, policy, maxBytes, progress, partial);
        // Only what a cut-off left can be gone on from: anything else starts over, or ends the fetch.
        // A try cut off before it wrote anything left the file as the try before it did.
        long have = !result.cutOff ? 0 : partial.from >= 0 ? into.length() : partial.kept;
        partial.kept = have > 0 && (partial.expected < 0 || have < partial.expected) ? have : 0;
        if (partial.kept == 0 && !result.ok()) delete(into);
        return result;
    }

    private static Result tryOnce(String url, Kind kind, File into, MediaUrlPolicy policy, long maxBytes,
            Progress progress, Partial partial) {
        boolean reading = false;
        Result result = null;
        try {
            Object opened = connect(url, kind, policy, maxBytes, progress, partial);
            if (opened instanceof Result) return (Result) opened;
            reading = true;
            try (Prepared response = (Prepared) opened) {
                result = receive(response, kind, into, maxBytes, progress, partial);
            }
            // Closing the response is part of the fetch. A close failure must not keep cache bytes.
            return result;
        } catch (IOException e) {
            if (progress.cancelled()) return cancelled();
            if (result != null && !result.ok()) return result;
            if (e instanceof StorageFailure) {
                return Result.fail(Status.WRITE_ERROR, "the cache could not hold the file: "
                    + e.getCause().getClass().getSimpleName()).thrown(e.getCause());
            }
            String why = "the fetch failed: " + e.getClass().getSimpleName();
            // A timeout is a stall partway only once this try's bytes had begun to come (#792): an
            // answer that went quiet before any of its body isn't fetched again.
            boolean stalled = e instanceof SocketTimeoutException && partial.from >= 0 && into.length() > partial.from;
            // Only a failure before the body was all in is a cut. A close that fails after it isn't.
            boolean cut = result == null
                && ((reading && (!(e instanceof SocketTimeoutException) || stalled)) || e instanceof SSLProtocolException
                    || (!reading && endedEarly(e)));
            return (cut ? Result.cutOff(Status.NETWORK_ERROR, why) : Result.fail(Status.NETWORK_ERROR, why))
                    .because(Trouble.of(e)).thrown(e);
        } catch (Throwable t) {
            if (progress.cancelled()) return cancelled();
            if (result != null && !result.ok()) return result;
            return Result.fail(Status.NETWORK_ERROR, "the fetch failed: " + t.getClass().getSimpleName()).thrown(t);
        }
    }

    /** Whether [e] is a connection that was made and then ended before its answer began. */
    private static boolean endedEarly(IOException e) {
        return e instanceof EOFException || (e instanceof SocketException && !(e instanceof ConnectException)
                && !(e instanceof NoRouteToHostException));
    }

    private static Result receive(Prepared response, Kind kind, File into, long maxBytes, Progress progress,
            Partial partial) throws IOException {
        if (progress.cancelled()) return cancelled();
        int code = response.code;
        if (code == 401 || code == 403 || code == 410) {
            drain(response, progress);
            if (progress.cancelled()) return cancelled();
            return Result.answered(Status.EXPIRED, code);
        }
        if (code == 206 && (partial.kept > 0 || partial.end >= 0)) {
            return ranged(response, kind, into, maxBytes, progress, partial);
        }
        // Only 200 names a complete file, whatever length a partial answer gives. A server that
        // answers a Range with 200 sends the whole file again, and it's taken from the start.
        if (code != 200) {
            drain(response, progress);
            if (progress.cancelled()) return cancelled();
            return Result.answered(Status.HTTP_ERROR, code);
        }
        String declared = mimeOf(response.type);
        if (!declaresKind(declared, kind)) {
            return Result.fail(Status.REFUSED, "the server sent " + (declared == null ? "no type" : declared)
                + ", not " + kind.name().toLowerCase(Locale.US));
        }
        long expected = response.length;
        if (expected > maxBytes) {
            return Result.fail(Status.TOO_LARGE, "the server announced " + expected + " bytes, more than " + maxBytes);
        }
        partial.expected = expected;
        return start(response.stream, kind, into, maxBytes, progress, partial, declared, expected, expected);
    }

    /**
     * The first bytes of the file, from [in], written to a new cache file once they look like a
     * [kind]: the whole of it, or with a range its first [target] bytes, of [expected] in all.
     */
    private static Result start(InputStream in, Kind kind, File into, long maxBytes, Progress progress, Partial partial,
            String declared, long expected, long target) throws IOException {
        byte[] head = new byte[HEAD];
        int headLength = readHead(in, head);
        if (headLength == 0) return Result.fail(Status.WRITE_ERROR, "the body was empty").because(Trouble.DROPPED);
        String sniffed = sniff(kind, head, headLength);
        if (sniffed == null) {
            return Result.fail(Status.REFUSED, "the body does not start like a " + kind.name().toLowerCase(Locale.US) + " file");
        }
        partial.declared = declared;
        partial.sniffed = sniffed;
        long total;
        try (OutputStream out = new CacheFile(into, false)) {
            partial.from = 0;
            out.write(head, 0, headLength);
            progress.transferred(headLength, expected);
            total = headLength + copy(in, out, maxBytes - headLength, headLength, expected, progress);
        }
        return checked(total, target, maxBytes, kind, partial);
    }

    /**
     * A 206: the bytes from [partial.kept] a range asked for, appended to the ones before them, or
     * the start of the file when none came before. A 206 that doesn't go on from that byte, stops
     * short of or past the byte asked for, or gives the whole file another length, is part of
     * something else, so it ends the fetch rather than joining bytes that don't belong together.
     */
    private static Result ranged(Prepared response, Kind kind, File into, long maxBytes, Progress progress,
            Partial partial) throws IOException {
        long from = partial.kept;
        long[] range = contentRange(response.range);
        long whole = partial.expected;
        if (range == null || range[0] != from || !endsAsAsked(range, partial.end)
                || (range[2] >= 0 && whole >= 0 && range[2] != whole)) {
            return Result.fail(Status.HTTP_ERROR, "the server went on with "
                + (response.range == null ? "no stated range" : response.range) + ", not from byte " + from
                + (partial.end >= 0 ? " to " + partial.end : "") + (whole >= 0 ? " of " + whole : ""));
        }
        String declared = mimeOf(response.type);
        if (!declaresKind(declared, kind)) {
            return Result.fail(Status.REFUSED, "the server sent " + (declared == null ? "no type" : declared)
                + ", not " + kind.name().toLowerCase(Locale.US));
        }
        long expected = whole >= 0 ? whole : range[2];
        if (expected > maxBytes) {
            return Result.fail(Status.TOO_LARGE, "the server announced " + expected + " bytes, more than " + maxBytes);
        }
        partial.expected = expected;
        // A range's answer is done at its own last byte; the rest of the file at the file's end.
        long target = partial.end >= 0 ? range[1] + 1 : expected;
        if (from == 0) return start(response.stream, kind, into, maxBytes, progress, partial, declared, expected, target);
        // A resume that worked left no trace in the report before, so a save that went on from a
        // cut-off read the same as one that never had any (#792).
        int number = partial.number;
        if (number > 1) {
            Logger.diagnosticDebug(DiagnosticCategory.DOWNLOADS, SOURCE,
                () -> "resumed at byte " + from + (expected >= 0 ? " of " + expected : "") + ", try " + number);
        }
        long total;
        try (OutputStream out = new CacheFile(into, true)) {
            partial.from = from;
            total = from + copy(response.stream, out, maxBytes - from, from, expected, progress);
        }
        return checked(total, target, maxBytes, kind, partial);
    }

    /**
     * Whether [range] ends where a request for bytes up to [end] should: at [end], or the file's
     * last byte when the file ends first, and at the file's last byte when [end] is -1.
     */
    private static boolean endsAsAsked(long[] range, long end) {
        if (end < 0) return range[2] < 0 || range[1] == range[2] - 1;
        return range[1] == (range[2] >= 0 ? Math.min(end, range[2] - 1) : end);
    }

    /** A body of [total] bytes, all in, which should be [target]: whether it's the file, and as what type. */
    private static Result checked(long total, long target, long maxBytes, Kind kind, Partial partial) {
        if (total > maxBytes) return Result.fail(Status.TOO_LARGE, "the body ran past " + maxBytes + " bytes");
        if (target >= 0 && total != target) {
            String why = "the body was " + total + " of " + target + " bytes";
            return total < target ? Result.cutOff(Status.WRITE_ERROR, why).because(Trouble.DROPPED)
                    : Result.fail(Status.WRITE_ERROR, why).because(Trouble.DROPPED);
        }
        // Name the checked bytes. DASH audio keeps its specific declared container for the join.
        String declared = partial.declared;
        String sniffed = partial.sniffed;
        if (kind == Kind.AUDIO && isSpecific(declared)) return Result.ok(declared);
        if (HEIF.equals(sniffed) && isHeifType(declared)) return Result.ok(declared);
        return Result.ok(sniffed);
    }

    /**
     * The first byte, last byte and whole length a {@code Content-Range: bytes a-b/n} header
     * names, with -1 for an unknown length ({@code /*}), or null for anything else.
     */
    static long[] contentRange(String header) {
        if (header == null) return null;
        String value = header.trim();
        if (!value.regionMatches(true, 0, "bytes ", 0, 6)) return null;
        value = value.substring(6).trim();
        int dash = value.indexOf('-');
        int slash = value.indexOf('/');
        if (dash <= 0 || slash <= dash + 1) return null;
        try {
            long first = Long.parseLong(value.substring(0, dash).trim());
            long last = Long.parseLong(value.substring(dash + 1, slash).trim());
            String length = value.substring(slash + 1).trim();
            long whole = length.equals("*") ? -1 : Long.parseLong(length);
            if (first < 0 || last < first || (whole >= 0 && last >= whole)) return null;
            return new long[] { first, last, whole };
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Copy a finished, checked [file] into [sink] as [mime]. If anything fails once the sink is
     * open, the entry is removed again, and a cancel before the commit leaves no row.
     */
    static Result publish(File file, String mime, Sink sink, Progress progress) {
        boolean committed = false;

        try (InputStream in = new FileInputStream(file)) {
            if (progress.cancelled()) return cancelled();
            progress.saving();
            OutputStream out = sink.open(mime);

            byte[] buffer = new byte[BUFFER];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                if (progress.cancelled()) return cancelled();
            }
            out.flush();

            if (progress.cancelled()) return cancelled();
            sink.commit();
            committed = true;
            return Result.ok(mime);
        } catch (Throwable t) {
            return Result.fail(Status.WRITE_ERROR, "the gallery refused the file: " + t.getClass().getSimpleName())
                    .thrown(t);
        } finally {
            // Anything not committed is abandoned, even when open() itself threw: the gallery's
            // open inserts its pending row before it asks for a stream, so a failure there has
            // already left one. Removing it here, rather than at each failure, is what makes it
            // impossible to leave one behind through a path nobody thought of. abandon() does
            // nothing on a sink that created nothing.
            if (!committed) {
                try {
                    sink.abandon();
                } catch (Throwable ignored) {
                    // Cleaning up must never replace the real failure.
                }
            }
        }
    }

    /**
     * Open [url], following redirects by hand and holding every hop to [policy]. Answers the
     * connection, or the {@link Result} that ends the fetch.
     *
     * <p>{@code HttpURLConnection} follows a redirect only while the protocol stays the same, and
     * quietly hands back the 3xx when it changes. Facebook redirects between hosts, so leaving
     * this to the default means an occasional unexplained failure, and it would also skip the
     * policy on the hop.
     */
    private static Object connect(String url, Kind kind, MediaUrlPolicy policy, long maxBytes, Progress progress,
            Partial partial) throws IOException {
        // Includes policy discovery and URLConnection's own proxy/DNS/header/stream callbacks.
        long from = partial.kept;
        long end = partial.end;
        String agent = AppUserAgent.header();
        partial.agent = agent;
        partial.requests++;
        if (end >= 0) partial.largest = Math.max(partial.largest, end - from + 1);
        return DownloadPreparation.await(progress, (long) CONNECT_TIMEOUT_MS + readTimeoutMs,
                owner -> connectNow(url, kind, policy, maxBytes, owner, from, end, agent));
    }

    /**
     * [from] above 0 asks for the file from that byte on, the rest after a cut-off (#792), and an
     * [end] of 0 or more asks for the bytes up to that one, a segment of a DASH track. [agent], when
     * there is one, goes on every request as its User-Agent, redirects' included.
     */
    private static Object connectNow(String url, Kind kind, MediaUrlPolicy policy, long maxBytes,
            DownloadPreparation progress, long from, long end, String agent) throws IOException {
        boolean ranged = from > 0 || end >= 0;
        URL current;
        try {
            current = new URL(url);
        } catch (MalformedURLException e) {
            return Result.fail(Status.REFUSED, "the address is not well formed");
        }
        Set<String> visited = new HashSet<>();
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (progress.cancelled()) return cancelled();
            MediaUrlPolicy.Refusal refusal = policy.refusal(current);
            if (progress.cancelled()) return cancelled();
            if (refusal != null) {
                return Result.fail(refusal.network ? Status.NETWORK_ERROR : Status.REFUSED,
                    (hop == 0 ? "the address: " : "redirect " + hop + ": ") + refusal.reason).because(refusal.trouble);
            }
            if (!visited.add(current.toExternalForm())) {
                return Result.fail(Status.HTTP_ERROR, "redirect " + hop + " loops back to an address already fetched");
            }
            Prepared response = new Prepared((HttpURLConnection) current.openConnection(), progress);
            boolean handedBack = false;
            String location;
            try {
                progress.reading(response);
                if (progress.cancelled()) return cancelled();
                HttpURLConnection connection = response.connection;
                connection.setRequestMethod("GET");
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(readTimeoutMs);
                connection.setUseCaches(false);
                if (agent != null) connection.setRequestProperty("User-Agent", agent);
                if (ranged) connection.setRequestProperty("Range", "bytes=" + from + "-" + (end >= 0 ? end : ""));
                connection.connect();
                if (progress.cancelled()) return cancelled();
                int code = connection.getResponseCode();
                if (progress.cancelled()) return cancelled();
                response.code = code;
                if (code != 301 && code != 302 && code != 303 && code != 307 && code != 308) {
                    if (code == 200 || (code == 206 && ranged)) {
                        response.type = connection.getContentType();
                        response.length = connection.getContentLengthLong();
                        if (code == 206) response.range = connection.getHeaderField("Content-Range");
                        if (progress.cancelled()) return cancelled();
                        if (declaresKind(mimeOf(response.type), kind) && response.length <= maxBytes) {
                            response.stream = connection.getInputStream();
                        }
                    } else response.stream = connection.getErrorStream();
                    if (progress.cancelled()) return cancelled();
                    handedBack = true;
                    return response;
                }
                location = connection.getHeaderField("Location");
                response.stream = connection.getErrorStream();
                drain(response, progress);
            } finally {
                if (!handedBack) response.closeQuietly();
            }
            if (location == null || location.isEmpty()) {
                return Result.fail(Status.HTTP_ERROR, "a redirect named no address");
            }
            try {
                current = new URL(current, location);
            } catch (MalformedURLException e) {
                return Result.fail(Status.HTTP_ERROR, "redirect " + (hop + 1) + " is not well formed");
            }
        }
        return Result.fail(Status.HTTP_ERROR, "more than " + MAX_REDIRECTS + " redirects");
    }

    /** Whether the server's type claims [kind]. A generic binary type is left to the sniff. */
    private static boolean declaresKind(String mime, Kind kind) {
        if (mime == null) return false;
        if (!isSpecific(mime)) return true;
        switch (kind) {
            case VIDEO:
                return mime.startsWith("video/");
            case AUDIO:
                // A DASH sound track is an MP4 file, and a server can call it that.
                return mime.startsWith("audio/") || mime.equals("video/mp4");
            default:
                return mime.startsWith("image/");
        }
    }

    /** A type that names what the bytes are, rather than "some bytes". */
    private static boolean isSpecific(String mime) {
        return mime != null && !mime.equals("application/octet-stream") && !mime.equals("binary/octet-stream");
    }

    /** One of the types a HEIF file can be: AVIF, HEIC or HEIF itself. */
    private static boolean isHeifType(String mime) {
        return AVIF.equals(mime) || HEIC.equals(mime) || HEIF.equals(mime);
    }

    /**
     * The type these first bytes are, if they are a [kind] at all, else {@code null}.
     *
     * <p>An error page, a login wall or a JSON answer sent with a media type starts with text, and
     * no container does. A picture asked for as a video is refused too: saved into Movies with a
     * video name, it looks like a success and isn't.
     */
    static String sniff(Kind kind, byte[] head, int length) {
        String box = length >= 8 && boxSizeFits(head) ? ascii(head, 4, 4) : null;
        boolean isoMedia = box != null && (box.equals("ftyp") || box.equals("styp") || box.equals("moov")
            || box.equals("mdat") || box.equals("free") || box.equals("skip") || box.equals("wide")
            || box.equals("sidx") || box.equals("moof"));
        String brand = isoMedia && box.equals("ftyp") && length >= 12 ? ascii(head, 8, 4) : "";
        boolean imageBrand = isAvifBrand(brand) || isHeicBrand(brand)
            || brand.equals("mif1") || brand.equals("msf1");

        switch (kind) {
            case VIDEO:
                if (isoMedia && !imageBrand) {
                    if (brand.equals("qt  ")) return "video/quicktime";
                    if (brand.startsWith("3gp")) return "video/3gpp";
                    return "video/mp4";
                }
                if (starts(head, length, 0x1A, 0x45, 0xDF, 0xA3)) return "video/webm";
                return null;
            case AUDIO:
                return isoMedia && !imageBrand ? "audio/mp4" : null;
            default:
                if (starts(head, length, 0xFF, 0xD8, 0xFF)) return "image/jpeg";
                if (starts(head, length, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) return "image/png";
                if (length >= 6 && (ascii(head, 0, 6).equals("GIF87a") || ascii(head, 0, 6).equals("GIF89a"))) return "image/gif";
                if (length >= 12 && ascii(head, 0, 4).equals("RIFF") && ascii(head, 8, 4).equals("WEBP")) return "image/webp";
                if (imageBrand) return imageType(brand, head, length);
                return null;
        }
    }

    /**
     * The type of a HEIF-family image, from its ftyp box. An AVIF or HEIC major brand names the
     * coding. mif1 and msf1 only say "a HEIF image" (or sequence), and the compatible brands after
     * them say how it's coded: an AVIF encoder can put mif1 first and list avif later, and read by
     * its first brand alone such a file saved as .heic. One that lists neither is a HEIF of some
     * other coding, and {@link #fetch} keeps a declared AVIF, HEIC or HEIF type for it.
     */
    private static String imageType(String major, byte[] head, int length) {
        if (isAvifBrand(major)) return AVIF;
        if (isHeicBrand(major)) return HEIC;
        // The compatible brands run from the 17th byte to the end of the box: past the size, the
        // name, the major brand and its version.
        long size = boxSize(head);
        long end = size == 0 ? length : Math.min(size, length);
        for (int at = 16; at + 4 <= end; at += 4) {
            String compatible = ascii(head, at, 4);
            if (isAvifBrand(compatible)) return AVIF;
            if (isHeicBrand(compatible)) return HEIC;
        }
        return HEIF;
    }

    /** An AV1 image or image sequence. */
    private static boolean isAvifBrand(String brand) {
        return brand.equals("avif") || brand.equals("avis");
    }

    /** An HEVC image or image sequence, the plain and the extended profiles. */
    private static boolean isHeicBrand(String brand) {
        return brand.equals("heic") || brand.equals("heix") || brand.equals("hevc") || brand.equals("hevx");
    }

    /**
     * Whether the first four bytes can be the size of an ISO media box: 0 (it runs to the end of
     * the file), 1 (a 64-bit size follows its name), or at least its own 8-byte header and at most
     * the cap. Four printable characters read as a size over 512 MB, so text that spells a box
     * name in its fifth to eighth bytes, as "The free trial has ended" does, isn't a container.
     */
    private static boolean boxSizeFits(byte[] head) {
        long size = boxSize(head);
        return size == 0 || size == 1 || (size >= 8 && size <= MAX_BYTES);
    }

    /** The size the first four bytes give an ISO media box, read as unsigned. */
    private static long boxSize(byte[] head) {
        return ((head[0] & 0xFFL) << 24) | ((head[1] & 0xFFL) << 16) | ((head[2] & 0xFFL) << 8)
            | (head[3] & 0xFFL);
    }

    private static boolean starts(byte[] head, int length, int... signature) {
        if (length < signature.length) return false;
        for (int i = 0; i < signature.length; i++) {
            if ((head[i] & 0xFF) != signature[i]) return false;
        }
        return true;
    }

    private static String ascii(byte[] bytes, int from, int count) {
        char[] chars = new char[count];
        for (int i = 0; i < count; i++) chars[i] = (char) (bytes[from + i] & 0xFF);
        return new String(chars);
    }

    /** Fill [head] as far as the body allows. Answers how many bytes came. */
    private static int readHead(InputStream in, byte[] head) throws IOException {
        int filled = 0;
        while (filled < head.length) {
            int read = in.read(head, filled, head.length - filled);
            if (read < 0) break;
            filled += read;
        }
        return filled;
    }

    /**
     * Copy the rest of the body across. Stops one byte past [allowed], so the caller can tell a
     * body that ran over from one that fit exactly. [already] bytes came before this, out of
     * [expected] (or -1), which is what [progress] is told.
     */
    private static long copy(InputStream in, OutputStream out, long allowed, long already, long expected,
            Progress progress) throws IOException {
        byte[] buffer = new byte[BUFFER];
        long total = 0;

        int read;
        while ((read = in.read(buffer)) > 0) {
            out.write(buffer, 0, read);
            total += read;
            if (total > allowed) break;
            progress.transferred(already + total, expected);
            if (progress.cancelled()) throw new Cancelled();
        }

        out.flush();
        return total;
    }

    private static Result cancelled() {
        return Result.fail(Status.CANCELLED, "the person saving cancelled it");
    }

    /** The type that the server gave, lowercased and without its parameters. */
    private static String mimeOf(String contentType) {
        if (contentType == null) return null;

        String mime = contentType;
        int cut = mime.indexOf(';');
        if (cut >= 0) mime = mime.substring(0, cut);

        mime = mime.trim().toLowerCase(Locale.US);
        return mime.isEmpty() ? null : mime;
    }

    /**
     * Read and close the error body, so the connection can go back to the pool: at most
     * [DRAIN_BYTES] of it, for at most [DRAIN_NANOS], and nothing past a cancel. An error page that
     * never ended used to hold its save, and one of the three save slots, for as long as it went
     * on. A read that's waiting ends at the read timeout, or on a cancel, which closes the
     * connection ({@link Progress#reading}). A redirect has no error body, so none of it is read.
     */
    private static void drain(Prepared response, Progress progress) {
        InputStream stream = response.stream;
        if (stream == null) return;
        try {
            byte[] buffer = new byte[4096];
            long until = System.nanoTime() + DRAIN_NANOS;
            int left = DRAIN_BYTES;
            int read;
            while (left > 0 && System.nanoTime() - until < 0 && !progress.cancelled()
                    && (read = stream.read(buffer, 0, Math.min(buffer.length, left))) > 0) {
                left -= read;
            }
        } catch (Throwable ignored) {
            // The response's owner closes this stream, including when the drain failed.
        }
    }

    static void delete(File file) {
        if (file == null) return;
        try {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        } catch (Throwable ignored) {
            // The next save removes a file that stays, or the system clears the cache.
        }
    }
}
