/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/**
 * The [FAILED SAVES] section of the diagnostic report (#1239): the last {@link #MAX} saves that
 * ended without a file, oldest first, each with when it ended, the file server it asked, how it
 * ended and what was thrown. Instagram loading fine while every save fails is a blocked or slow
 * file server, and this is what tells the two apart without Debug logging.
 *
 * <p>A line never holds an address, a path or a query. The host is cut to the media domain of
 * Meta's it is on, as a blocklist names it: the whole host names the city its server is in. It is
 * written without its dot, since the report takes Meta's domains out of every line. Only the class
 * of what was thrown is kept, as its message can hold the address.
 *
 * <p>Kept in memory only, so it is gone when Instagram restarts. Clear diagnostic data empties it.
 */
public final class FailedSaves {
    private FailedSaves() {}

    /** How many failed saves the report lists. */
    static final int MAX = 5;

    /** The column heading above the lines. */
    static final String HEADING = "time | host | status | exception, oldest first";

    private static final ArrayDeque<String> LINES = new ArrayDeque<>();

    /** The section, registered with the others when the settings open. */
    public static final LogBufferManager.ReportSection SECTION = new LogBufferManager.ReportSection() {
        @Override
        public String title() {
            return "FAILED SAVES";
        }

        @Override
        public List<String> lines() {
            List<String> lines = new ArrayList<>();
            synchronized (LINES) {
                if (LINES.isEmpty()) return lines;
                lines.add(HEADING);
                lines.addAll(LINES);
            }
            return lines;
        }

        @Override
        public Object clear() {
            synchronized (LINES) {
                if (LINES.isEmpty()) return null;
                List<String> cleared = new ArrayList<>(LINES);
                LINES.clear();
                return cleared;
            }
        }

        @Override
        public void restore(Object cleared) {
            if (!(cleared instanceof List)) return;
            synchronized (LINES) {
                List<String> since = new ArrayList<>(LINES);
                LINES.clear();
                for (Object line : (List<?>) cleared) if (line instanceof String) LINES.addLast((String) line);
                LINES.addAll(since);
                while (LINES.size() > MAX) LINES.pollFirst();
            }
        }
    };

    /** Keeps [result] when it is a failure, dropping the oldest past {@link #MAX}. Never throws. */
    static void add(Downloader.Result result) {
        try {
            if (result == null || result.ok() || result.status == Downloader.Status.CANCELLED) return;
            keep(line(result, System.currentTimeMillis()));
        } catch (Throwable ignored) {
            // The list is for the report. Nothing here can fail a save.
        }
    }

    /** Keeps a save that [failure] ended before it had a result. Never throws. */
    static void stopped(Throwable failure) {
        try {
            keep(utc(System.currentTimeMillis()) + " | none | STOPPED | "
                    + (failure == null ? "none" : failure.getClass().getSimpleName()));
        } catch (Throwable ignored) {
            // As above.
        }
    }

    private static void keep(String line) {
        synchronized (LINES) {
            LINES.addLast(line);
            while (LINES.size() > MAX) LINES.pollFirst();
        }
    }

    /** [result]'s line, as it ended at [time]. */
    static String line(Downloader.Result result, long time) {
        StringBuilder status = new StringBuilder(result.status.name());
        if (result.trouble != Downloader.Trouble.UNKNOWN) status.append(", ").append(result.trouble.name());
        if (result.code > 0) status.append(", HTTP ").append(result.code);
        return utc(time) + " | " + host(result.host) + " | " + status + " | "
                + (result.thrown == null ? "none" : result.thrown);
    }

    /** The media domain [host] is on without its dot (cdninstagram, fbcdn, fbsbx), or what's known of it. */
    static String host(String host) {
        if (host == null) return "none";
        String domain = MediaUrlPolicy.domain(host);
        return domain == null ? "another host" : domain.substring(0, domain.indexOf('.'));
    }

    private static String utc(long time) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(time));
    }

    static void clearForTests() {
        synchronized (LINES) {
            LINES.clear();
        }
    }
}
