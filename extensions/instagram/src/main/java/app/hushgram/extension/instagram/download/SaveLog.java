/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.content.Context;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.io.OutputStreamWriter;
import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * The Download log (#1116): every save HushGram started lately and how it ended, saved, saved in
 * lower quality or failed, with the account, where it came from (a post, a reel, a story, a comment
 * or a sound, #1169), the quality it asked for and when. The Downloads page lists it.
 *
 * <p>A save that failed or came out lower can be run again from its row while Instagram is still
 * running: the save keeps what it needs to start over in memory ({@link #retry}). After a restart
 * that's gone, and the row opens its post instead when it knows one.
 *
 * <p>The log is a small file in HushGram's private folder, beside what Skip what's already saved
 * keeps, holding at most {@link #MAX_ENTRIES} saves, the oldest going first. It isn't a setting, so
 * a settings backup leaves it out, and nothing of it goes in the diagnostic report. Clear on the page
 * deletes it. A damaged line is skipped. Nothing here can fail a save.
 */
public final class SaveLog {
    private SaveLog() {}

    /** Where a save came from, the way the page's tabs sort them. */
    public enum Kind {
        POST('p'), REEL('r'), STORY('s'), COMMENT('c'), AUDIO('a'), OTHER('o');

        final char code;

        Kind(char code) {
            this.code = code;
        }

        static Kind of(char code) {
            for (Kind kind : values()) if (kind.code == code) return kind;
            return OTHER;
        }

        /** A post or a reel by what Instagram calls [media]'s product, or a story's. Never throws. */
        static Kind ofMedia(Object media) {
            try {
                String product = media == null ? null : InstagramMedia.productType(media);
                if ("clips".equals(product)) return REEL;
                if ("story".equals(product)) return STORY;
            } catch (Throwable ignored) {
                // A post, then.
            }
            return POST;
        }
    }

    /** How a save ended. A save cancelled or skipped as already saved isn't logged. */
    public enum Status {
        SAVED('s'), LOWER('l'), FAILED('f');

        final char code;

        Status(char code) {
            this.code = code;
        }

        static Status of(char code) {
            for (Status status : values()) if (status.code == code) return status;
            return null;
        }
    }

    /**
     * What the page shows of the log: everything, one way of ending, or one kind. QUEUE shows only the
     * saves running or waiting now (#792), so no entry of the log matches it.
     */
    public enum Filter {
        ALL, FAILED, LOWER, POST, REEL, STORY, COMMENT, AUDIO, QUEUE;

        public boolean matches(Entry entry) {
            switch (this) {
                case ALL: return true;
                case QUEUE: return false;
                case FAILED: return entry.status == Status.FAILED;
                case LOWER: return entry.status == Status.LOWER;
                case POST: return entry.kind == Kind.POST;
                case REEL: return entry.kind == Kind.REEL;
                case STORY: return entry.kind == Kind.STORY;
                case COMMENT: return entry.kind == Kind.COMMENT;
                default: return entry.kind == Kind.AUDIO;
            }
        }
    }

    /** One save. Strings are never null; an empty one is unknown. */
    public static final class Entry {
        public final long id;
        public final Kind kind;
        public final Status status;
        /** The account it's from, without the @. */
        public final String owner;
        /** The post's shortcode, which opens it again. */
        public final String shortcode;
        /** The quality the save asked for, as Download quality names it ("720p"), for a video. */
        public final String quality;
        /** Where it was saved. */
        public final String where;
        /** Why it failed, for a failed one. */
        public final String reason;

        Entry(long id, Kind kind, Status status, String owner, String shortcode, String quality, String where,
                String reason) {
            this.id = id;
            this.kind = kind;
            this.status = status;
            this.owner = clean(owner);
            this.shortcode = clean(shortcode);
            this.quality = clean(quality);
            this.where = clean(where);
            this.reason = clean(reason);
        }

        /** When it ended, in milliseconds since 1970. */
        public long time() {
            return id >> ID_BITS;
        }

        /** Whether its save can run again now, in this process. */
        public boolean retryable() {
            synchronized (LOCK) {
                return RETRY.containsKey(id);
            }
        }
    }

    /** Watches the log for a save written down or a clear. */
    public interface Watcher {
        void changed();
    }

    static final String FILE = "log.tsv";
    static final int MAX_ENTRIES = 300;
    /** The longest field kept: a reason or a folder past it is cut. */
    private static final int MAX_FIELD = 300;
    /** An id is the time with a count in its low bits, so two saves ending in one millisecond differ. */
    private static final int ID_BITS = 8;

    private static final Object LOCK = new Object();
    /** Oldest first. Null until read. */
    private static List<Entry> entries;
    private static long lastId;
    private static final Map<Long, Runnable> RETRY = new HashMap<>();
    private static final List<Watcher> WATCHERS = new CopyOnWriteArrayList<>();

    public static void watch(Watcher watcher) {
        WATCHERS.add(watcher);
    }

    public static void unwatch(Watcher watcher) {
        WATCHERS.remove(watcher);
    }

    /**
     * Where a save of [details] that saves [saved] is filed: a comment's and a sound's go under
     * Comments and Audio whatever they're from, then the post, reel or story the details name, and
     * anything else, such as a profile picture or a chat's photo, under Other.
     */
    static Kind kindOf(PostDetails details, @Nullable DownloadHistory.Kind saved) {
        if (details != null && details.comment) return Kind.COMMENT;
        if (saved == DownloadHistory.Kind.AUDIO) return Kind.AUDIO;
        if (details == null || details.profile || details.from == null) return Kind.OTHER;
        return details.from;
    }

    /**
     * Writes down a save of [details] that ended as [status], asking for [quality] (null for a
     * photo), saved to [where] or failing for [reason]. [retry] starts it again, held while
     * Instagram runs, for a save that failed or came out lower. Never throws.
     */
    static void add(Context application, Kind kind, Status status, @Nullable PostDetails details,
            @Nullable DownloadQuality quality, @Nullable String where, @Nullable String reason, @Nullable Runnable retry) {
        try {
            if (application == null || status == null) return;
            synchronized (LOCK) {
                load(application);
                long id = Math.max(System.currentTimeMillis() << ID_BITS, lastId + 1);
                lastId = id;
                Entry entry = new Entry(id, kind, status, details == null ? null : details.owner,
                        details == null ? null : details.shortcode, quality == null ? null : quality.fileValue,
                        status == Status.FAILED ? null : where, status == Status.FAILED ? reason : null);
                entries.add(entry);
                if (retry != null && status != Status.SAVED) RETRY.put(id, retry);
                while (entries.size() > MAX_ENTRIES) RETRY.remove(entries.remove(0).id);
                try {
                    if (entries.size() == MAX_ENTRIES) rewrite(application);
                    else append(application, line(entry));
                } catch (IOException failure) {
                    HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "download log write", failure);
                }
            }
            told();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "download log", failure);
        }
    }

    /** Every save in the log, the newest first. Reads the file the first time. Never throws. */
    public static List<Entry> all(Context context) {
        try {
            Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            synchronized (LOCK) {
                load(application);
                List<Entry> newest = new ArrayList<>(entries);
                Collections.reverse(newest);
                return newest;
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "download log read", failure);
            return Collections.emptyList();
        }
    }

    /** The saves of [all] that [filter] shows, in order. */
    public static List<Entry> matching(List<Entry> all, Filter filter) {
        if (filter == null || filter == Filter.ALL) return all;
        List<Entry> shown = new ArrayList<>();
        for (Entry entry : all) if (filter.matches(entry)) shown.add(entry);
        return shown;
    }

    /**
     * Starts [entry]'s save again, once: answers false when it can't be, since Instagram restarted
     * after it or it didn't fail. Never throws.
     */
    public static boolean retry(Entry entry) {
        Runnable again;
        synchronized (LOCK) {
            again = entry == null ? null : RETRY.remove(entry.id);
        }
        if (again == null) return false;
        try {
            again.run();
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "download log retry", failure);
            return false;
        } finally {
            told();
        }
    }

    /** Forgets every save in the log and deletes its file. Answers whether it's gone. Never throws. */
    public static boolean clear(Context context) {
        try {
            Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            boolean gone;
            synchronized (LOCK) {
                entries = new ArrayList<>();
                RETRY.clear();
                File file = file(application);
                gone = !file.exists() || file.delete();
            }
            told();
            return gone;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "download log clear", failure);
            return false;
        }
    }

    /** Back to how a fresh process finds it, the file left as it is. */
    static void forgetForTests() {
        synchronized (LOCK) {
            entries = null;
            lastId = 0;
            RETRY.clear();
        }
    }

    private static void told() {
        for (Watcher watcher : WATCHERS) {
            try {
                watcher.changed();
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "download log watcher", failure);
            }
        }
    }

    static File file(Context application) {
        return new File(new File(application.getFilesDir(), DownloadHistory.DIRECTORY), FILE);
    }

    /** Reads the file into [entries] once per process. A missing or unreadable file is an empty log. */
    private static void load(Context application) {
        if (entries != null) return;
        entries = new ArrayList<>();
        File file = file(application);
        if (!file.isFile() || file.length() > 4L * 1024 * 1024) return;
        try (Reader in = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8);
             BufferedReader lines = new BufferedReader(in)) {
            String line;
            while ((line = lines.readLine()) != null) {
                Entry entry = read(line);
                if (entry != null) {
                    entries.add(entry);
                    lastId = Math.max(lastId, entry.id);
                }
            }
        } catch (IOException | RuntimeException failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "download log load", failure);
        }
        while (entries.size() > MAX_ENTRIES) entries.remove(0);
    }

    /** One line: id, kind, status, account, shortcode, quality, where, reason, tab separated. */
    static String line(Entry entry) {
        return entry.id + "\t" + entry.kind.code + "\t" + entry.status.code + "\t" + entry.owner + "\t" + entry.shortcode
                + "\t" + entry.quality + "\t" + entry.where + "\t" + entry.reason;
    }

    @Nullable
    static Entry read(String line) {
        String[] fields = line.split("\t", -1);
        if (fields.length != 8 || fields[1].length() != 1 || fields[2].length() != 1) return null;
        Status status = Status.of(fields[2].charAt(0));
        if (status == null) return null;
        try {
            long id = Long.parseLong(fields[0]);
            if (id <= 0) return null;
            return new Entry(id, Kind.of(fields[1].charAt(0)), status, fields[3], fields[4], fields[5], fields[6], fields[7]);
        } catch (NumberFormatException damaged) {
            return null;
        }
    }

    /** [value] on one line with no tab, cut to {@link #MAX_FIELD}, or empty for null. */
    private static String clean(@Nullable String value) {
        if (value == null) return "";
        String flat = value.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
        return flat.length() > MAX_FIELD ? flat.substring(0, MAX_FIELD) : flat;
    }

    private static void append(Context application, String line) throws IOException {
        File file = file(application);
        File folder = file.getParentFile();
        if (folder != null && !folder.mkdirs() && !folder.isDirectory()) throw new IOException("the log folder could not be made");
        try (Writer out = new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
            out.write(line);
            out.write('\n');
        }
    }

    /** The whole log written afresh, at the limit, so the file never grows past it. */
    private static void rewrite(Context application) throws IOException {
        File file = file(application);
        File folder = file.getParentFile();
        if (folder != null && !folder.mkdirs() && !folder.isDirectory()) throw new IOException("the log folder could not be made");
        File work = new File(folder, FILE + ".tmp");
        try (Writer out = new OutputStreamWriter(new FileOutputStream(work), StandardCharsets.UTF_8)) {
            for (Entry entry : entries) {
                out.write(line(entry));
                out.write('\n');
            }
        }
        if (!work.renameTo(file)) {
            if (!file.delete() || !work.renameTo(file)) {
                work.delete();
                throw new IOException("the log could not be replaced");
            }
        }
    }
}
