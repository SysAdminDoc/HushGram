/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.content.Context;
import android.graphics.Bitmap;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import app.hushgram.extension.instagram.settings.ClearedFiles;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * The viewing history (#228): a list, kept only on this phone, of the posts, reels, stories and
 * profiles that came up on screen, newest first, so something seen while scrolling can be found
 * again. It's off until the switch is on, and off stops recording at once.
 *
 * <p>It reads only what Instagram already loaded for the screen: the media's id, who posted it and
 * the address of a small copy of its picture, or the profile's name and picture. It sends nothing
 * anywhere and reads nothing about other accounts. The history page fetches a row's picture from
 * Meta's media servers, as Instagram does, and keeps a copy in the app's cache. The list holds the
 * newest {@link #MAX_ENTRIES} rows, or the rows of the days Keep history for picks up to
 * {@link #CEILING} (#228), in one small file in the app's own storage, and it's left out of the
 * settings backup.
 */
public final class ViewingHistory {
    /** What an entry is. */
    public enum Kind { POST, REEL, STORY, PROFILE }

    /** One row of the list. */
    public static final class Row {
        public final long time;
        public final Kind kind;
        /** The media's id, or the profile's name. */
        public final String id;
        /** Who posted it, or the profile's name; empty when unknown. */
        public final String owner;
        /** The address of a small copy of its picture, or of the profile's picture; empty when unknown. */
        public final String picture;

        Row(long time, Kind kind, String id, String owner) {
            this(time, kind, id, owner, "");
        }

        Row(long time, Kind kind, String id, String owner, String picture) {
            this.time = time;
            this.kind = kind;
            this.id = id;
            this.owner = owner;
            this.picture = picture;
        }
    }

    /** Reads a picture's sizes off what Instagram loaded. The patched {@link InstagramMedia}; tests swap it. */
    interface Sizes {
        @Nullable Object versions(Object media);

        @Nullable List<?> pages(Object media);

        @Nullable List<?> candidates(Object versions);

        @Nullable String url(Object candidate);

        int width(Object candidate);

        @Nullable Object profilePicture(Object user);
    }

    static final Sizes PATCHED = new Sizes() {
        @Override public Object versions(Object media) {
            return InstagramMedia.imageVersions(media);
        }

        @Override public List<?> pages(Object media) {
            return InstagramMedia.carouselMedia(media);
        }

        @Override public List<?> candidates(Object versions) {
            return InstagramMedia.imageCandidates(versions);
        }

        @Override public String url(Object candidate) {
            return InstagramMedia.candidateUrl(candidate);
        }

        @Override public int width(Object candidate) {
            return InstagramMedia.candidateWidth(candidate);
        }

        @Override public Object profilePicture(Object user) {
            return InstagramMedia.profilePicture(user);
        }
    };

    static Sizes sizes = PATCHED;

    /** Fetches a picture. {@link PictureFetch}; tests swap it. */
    interface Fetch {
        @Nullable Bitmap fetch(Context context, String url, int size);
    }

    static Fetch fetch = PictureFetch::fetch;

    /**
     * The size a row's picture is chosen and kept at: the smallest Instagram lists that's at least
     * this wide, about a grid tile's width on a phone (#773).
     */
    static final int THUMB_PX = 320;

    /**
     * The rows whose small kept copy was fetched again at a grid tile's size since Instagram
     * started, by kind and id, so a picture that's only that small to begin with is fetched once.
     */
    private static final java.util.Set<String> FETCHED_BIGGER = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** The most rows kept with no time limit, the start. The oldest go first. */
    static final int MAX_ENTRIES = 500;

    /**
     * The most rows kept under a time limit (#228), whatever the days, so the file, the page and the
     * kept pictures stay small. The oldest go first.
     */
    static final int CEILING = 2000;

    static final long DAY = 24L * 60 * 60 * 1000;

    /** The same thing coming up again within this long isn't a new row. */
    static final long SAME_AGAIN_MS = 60_000L;

    private static final String DIRECTORY = "hushgram-viewing";
    private static final String FILE = "history.tsv";
    private static final String FAMILY = FamilyNames.VIDEO_DOWNLOAD;

    private static final Object LOCK = new Object();
    /** Newest first. */
    private static final ArrayList<Row> ROWS = new ArrayList<>();
    private static File loadedFrom;

    private ViewingHistory() {
    }

    /** Whether the switch is on. Off until the settings are ready. Never throws. */
    public static boolean on() {
        try {
            return Utils.settingsReady() && Settings.VIEWING_HISTORY.get();
        } catch (Throwable failure) {
            return false;
        }
    }

    // What the patched binders hand over. Each does nothing while the switch is off and never throws.

    /** A post's media came up in the feed. */
    public static void post(@Nullable Object media) {
        media(Kind.POST, media);
    }

    /** A reel's media came up in Reels. */
    public static void reel(@Nullable Object media) {
        media(Kind.REEL, media);
    }

    /** A story's media came up in the story viewer. */
    public static void story(@Nullable Object media) {
        media(Kind.STORY, media);
    }

    /** A profile opened, with its User. */
    public static void profile(@Nullable Object user) {
        try {
            if (user == null || !on()) return;
            String name = InstagramMedia.username(user);
            if (name == null || name.trim().isEmpty()) return;
            add(Utils.getContext(), Kind.PROFILE, name.trim(), name.trim(), profilePicture(user), System.currentTimeMillis());
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "viewing history profile", failure);
        }
    }

    private static void media(Kind kind, @Nullable Object media) {
        try {
            if (media == null || !on()) return;
            String id = InstagramMedia.mediaId(media);
            if (id == null || id.trim().isEmpty()) return;
            Object user = InstagramMedia.owner(media);
            String owner = user == null ? null : InstagramMedia.username(user);
            add(Utils.getContext(), kind, id.trim(), owner == null ? "" : owner.trim(), picture(media), System.currentTimeMillis());
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "viewing history " + kind.name().toLowerCase(java.util.Locale.ROOT), failure);
        }
    }

    /**
     * The address of [media]'s picture at about {@link #THUMB_PX} across: a reel's or a story's
     * cover, a post's photo, or a carousel's first page. Empty when Instagram listed none. Never throws.
     */
    static String picture(@Nullable Object media) {
        try {
            if (media == null) return "";
            Object versions = sizes.versions(media);
            if (versions == null) {
                List<?> pages = sizes.pages(media);
                Object first = pages == null || pages.isEmpty() ? null : pages.get(0);
                if (first != null) versions = sizes.versions(first);
            }
            return versions == null ? "" : smallest(sizes.candidates(versions));
        } catch (Throwable failure) {
            return "";
        }
    }

    /** The address of the picture [user]'s profile shows, or empty. Never throws. */
    static String profilePicture(@Nullable Object user) {
        try {
            Object shown = user == null ? null : sizes.profilePicture(user);
            String url = shown == null ? null : sizes.url(shown);
            return url == null ? "" : url.trim();
        } catch (Throwable failure) {
            return "";
        }
    }

    /**
     * Of [candidates], the address of the narrowest at least {@link #THUMB_PX} across, else the
     * widest, else the last one listed when none says how wide it is.
     */
    static String smallest(@Nullable List<?> candidates) {
        if (candidates == null) return "";
        String fits = null;
        int fitsWidth = 0;
        String widest = null;
        int widestWidth = 0;
        String last = null;
        for (Object candidate : candidates) {
            if (candidate == null) continue;
            String url = sizes.url(candidate);
            if (url == null || url.trim().isEmpty()) continue;
            url = url.trim();
            int width = sizes.width(candidate);
            last = url;
            if (width >= THUMB_PX && (fits == null || width < fitsWidth)) {
                fits = url;
                fitsWidth = width;
            }
            if (width > widestWidth) {
                widest = url;
                widestWidth = width;
            }
        }
        if (fits != null) return fits;
        if (widest != null) return widest;
        return last == null ? "" : last;
    }

    static void add(@Nullable Context context, Kind kind, String id, String owner, long now) {
        add(context, kind, id, owner, "", now);
    }

    /**
     * The days Keep history for picks, 0 for the newest {@link #MAX_ENTRIES} whatever their age, or -1
     * while the settings can't be read, when nothing is dropped for age and only {@link #CEILING} holds.
     */
    static int keptDays() {
        try {
            return Utils.settingsReady() ? Math.max(0, Settings.VIEWING_HISTORY_DAYS.get()) : -1;
        } catch (Throwable failure) {
            return -1;
        }
    }

    /**
     * The most rows kept with no time limit: {@link #MAX_ENTRIES}, or the 1,000 or 2,000 a Newest
     * choice of Keep history for saves as that number below zero, never past {@link #CEILING} (#228).
     * {@link #CEILING} while the settings can't be read.
     */
    static int keptRows() {
        try {
            if (!Utils.settingsReady()) return CEILING;
            int value = Settings.VIEWING_HISTORY_DAYS.get();
            return value < 0 ? Math.min(CEILING, Math.max(MAX_ENTRIES, -value)) : MAX_ENTRIES;
        } catch (Throwable failure) {
            return CEILING;
        }
    }

    /**
     * Drops into [dropped] the rows Keep history for no longer keeps at [now]: those older than its days,
     * then the oldest past {@link #CEILING}, or past {@link #keptRows} with no time limit (#228). A row
     * from later than [now], after the phone's clock went back, stays. Hold {@link #LOCK}.
     */
    private static void prune(long now, List<Row> dropped) {
        int days = keptDays();
        if (days > 0) {
            long oldest = now - days * DAY;
            for (java.util.Iterator<Row> rows = ROWS.iterator(); rows.hasNext(); ) {
                Row row = rows.next();
                if (row.time >= oldest) continue;
                dropped.add(row);
                rows.remove();
            }
        }
        int most = days == 0 ? keptRows() : CEILING;
        while (ROWS.size() > most) dropped.add(ROWS.remove(ROWS.size() - 1));
    }

    /**
     * Puts a row at the top unless the same thing was put there within {@link #SAME_AGAIN_MS}, drops
     * what Keep history for no longer keeps and writes the file off the calling thread. The same
     * thing seen again later moves up to the top, so it shows once, with the newer picture address
     * when it came with one, since Instagram's addresses stop working after a while.
     */
    static void add(@Nullable Context context, Kind kind, String id, String owner, String picture, long now) {
        if (context == null) return;
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        List<Row> dropped = new ArrayList<>();
        synchronized (LOCK) {
            load(application);
            String keptPicture = picture;
            for (int at = 0; at < ROWS.size(); at++) {
                Row row = ROWS.get(at);
                if (row.kind != kind || !row.id.equals(id)) continue;
                if (at == 0 && now - row.time < SAME_AGAIN_MS) return;
                if (keptPicture.isEmpty()) keptPicture = row.picture;
                ROWS.remove(at);
                break;
            }
            ROWS.add(0, new Row(now, kind, id, owner, keptPicture));
            prune(now, dropped);
        }
        Utils.runOnBackgroundThread(() -> {
            save(application);
            for (Row gone : dropped) forgetPicture(application, gone);
        });
    }

    /** The rows, newest first, without what Keep history for no longer keeps. */
    public static List<Row> entries(Context context) {
        return entries(context, System.currentTimeMillis());
    }

    /**
     * The rows at [now], newest first. Rows Keep history for no longer keeps go first, and the file
     * and their pictures follow off the calling thread, so a list nobody adds to still ages.
     */
    static List<Row> entries(Context context, long now) {
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        List<Row> dropped = new ArrayList<>();
        List<Row> rows;
        synchronized (LOCK) {
            load(application);
            prune(now, dropped);
            rows = Collections.unmodifiableList(new ArrayList<>(ROWS));
        }
        if (!dropped.isEmpty()) {
            Utils.runOnBackgroundThread(() -> {
                save(application);
                for (Row gone : dropped) forgetPicture(application, gone);
            });
        }
        return rows;
    }

    /** How many rows are kept. */
    public static int count(Context context) {
        return entries(context).size();
    }

    /** Forgets every row and deletes the file. Answers whether it's gone. */
    public static boolean clear(Context context) {
        if (context == null) return false;
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        synchronized (LOCK) {
            try {
                File file = file(application);
                ROWS.clear();
                loadedFrom = file;
                File work = new File(file.getParentFile(), FILE + ".tmp");
                if (work.exists() && !work.delete()) return false;
                FETCHED_BIGGER.clear();
                boolean pictures = forgetPictures(application);
                return (!file.exists() || file.delete()) && pictures;
            } catch (Throwable failure) {
                HookStatus.threw(FAMILY, "viewing history clear", failure);
                return false;
            }
        }
    }

    /**
     * {@link #clear}, keeping the file in memory and the pictures aside so Undo can put the list
     * back. Null when it couldn't be read or wasn't cleared, and then nothing changed or the clear
     * is final.
     */
    @Nullable
    public static ClearedFiles clearForUndo(Context context) {
        if (context == null) return null;
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        synchronized (LOCK) {
            ClearedFiles held;
            try {
                // A row just added is written off the calling thread; what's read is what Undo brings back.
                if (file(application).equals(loadedFrom)) save(application);
                held = ClearedFiles.of(file(application));
            } catch (IOException | RuntimeException failure) {
                HookStatus.threw(FAMILY, "viewing history clear", failure);
                return null;
            }
            held.setAside(pictures(application));
            if (clear(application)) return held;
            // What couldn't be cleared stays, with its pictures.
            held.putBack();
            ROWS.clear();
            loadedFrom = null;
            return null;
        }
    }

    /** Undo after {@link #clearForUndo}: the list and its pictures as they were at the clear. */
    public static boolean putBack(Context context, ClearedFiles held) {
        if (context == null) return false;
        synchronized (LOCK) {
            boolean back = held.putBack();
            // Read again from what's on disk now.
            ROWS.clear();
            loadedFrom = null;
            return back;
        }
    }

    /**
     * Takes [kind] [id] off the list, writes the file and deletes its picture off the calling
     * thread. Answers whether it was on the list.
     */
    public static boolean remove(@Nullable Context context, Kind kind, String id) {
        if (context == null) return false;
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        Row gone = null;
        synchronized (LOCK) {
            load(application);
            for (int at = 0; at < ROWS.size(); at++) {
                Row row = ROWS.get(at);
                if (row.kind != kind || !row.id.equals(id)) continue;
                gone = ROWS.remove(at);
                break;
            }
        }
        if (gone == null) return false;
        Row removed = gone;
        Utils.runOnBackgroundThread(() -> {
            save(application);
            forgetPicture(application, removed);
        });
        return true;
    }

    /** The account [row] is of: a profile's own name, else who posted it. Empty when unknown. */
    public static String account(Row row) {
        return row.kind == Kind.PROFILE ? row.id : row.owner;
    }

    /** Whether [row] is [name]'s, in any case: something they posted, or their profile. */
    public static boolean of(Row row, @Nullable String name) {
        return name != null && !name.isEmpty() && account(row).equalsIgnoreCase(name);
    }

    /**
     * Takes every row of [name]'s off the list (#228), writes the file and deletes their pictures
     * off the calling thread. Answers how many went.
     */
    public static int removeAll(@Nullable Context context, @Nullable String name) {
        if (context == null || name == null || name.isEmpty()) return 0;
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        List<Row> gone = new ArrayList<>();
        synchronized (LOCK) {
            load(application);
            for (java.util.Iterator<Row> rows = ROWS.iterator(); rows.hasNext(); ) {
                Row row = rows.next();
                if (!of(row, name)) continue;
                gone.add(row);
                rows.remove();
            }
        }
        if (gone.isEmpty()) return 0;
        Utils.runOnBackgroundThread(() -> {
            save(application);
            for (Row row : gone) forgetPicture(application, row);
        });
        return gone.size();
    }

    private static File file(Context application) {
        return new File(new File(application.getFilesDir(), DIRECTORY), FILE);
    }

    /** The folder of the rows' pictures, in the app's cache, which Android may empty when space runs low. */
    static File pictures(Context application) {
        return new File(application.getCacheDir(), DIRECTORY);
    }

    /** Where [row]'s picture is kept once fetched. */
    static File pictureFile(Context application, Row row) {
        String name = row.kind.name().toLowerCase(java.util.Locale.ROOT) + "-" + row.id.replaceAll("[^A-Za-z0-9._-]", "_");
        return new File(pictures(application), name + ".jpg");
    }

    /**
     * [row]'s picture, [size] pixels across or a little more: the copy kept on the phone, or else
     * fetched from its address and kept, while the row is still in the list. Instagram's addresses
     * stop working after some days, so the copy is what keeps an older row's picture. The copy is
     * kept at least {@link #THUMB_PX} across where the picture is that big, so the grid's tiles and
     * the list's small pictures both come from it (#773). A copy kept smaller, by a version that
     * kept the list's size, is fetched again once at the grid's size while its address works. Null
     * when there's none. Blocks on the network: call it on a worker thread. Never throws.
     */
    @Nullable
    public static Bitmap picture(Context context, Row row, int size) {
        try {
            Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            File kept = pictureFile(application, row);
            boolean small = kept.isFile() && PictureFetch.side(kept) < Math.min(size, THUMB_PX);
            if (kept.isFile() && !(small && !row.picture.isEmpty() && FETCHED_BIGGER.add(row.kind.name() + "\t" + row.id))) {
                Bitmap bitmap = PictureFetch.decode(kept, size);
                if (bitmap != null) return bitmap;
            }
            Bitmap fetched = row.picture.isEmpty() ? null : fetch.fetch(application, row.picture, Math.max(size, THUMB_PX));
            if (fetched == null) return kept.isFile() ? PictureFetch.decode(kept, size) : null;
            synchronized (LOCK) {
                if (holds(row)) keep(kept, fetched);
            }
            // Kept at the grid's size, but a small picture in the list needn't hold all of it.
            if (Math.min(fetched.getWidth(), fetched.getHeight()) / 2 >= size && kept.isFile()) {
                Bitmap shown = PictureFetch.decode(kept, size);
                if (shown != null) return shown;
            }
            return fetched;
        } catch (Throwable failure) {
            Logger.printDebug(() -> "A viewing history picture wasn't shown: " + failure);
            return null;
        }
    }

    private static boolean holds(Row wanted) {
        for (Row row : ROWS) {
            if (row.kind == wanted.kind && row.id.equals(wanted.id)) return true;
        }
        return false;
    }

    private static void keep(File file, Bitmap bitmap) throws IOException {
        File folder = file.getParentFile();
        if (!folder.mkdirs() && !folder.isDirectory()) return;
        File work = new File(folder, file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(work)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)) return;
        }
        Files.move(work.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private static void forgetPicture(Context application, Row row) {
        File kept = pictureFile(application, row);
        if (kept.exists() && !kept.delete()) Logger.printDebug(() -> "A viewing history picture stayed: " + kept);
    }

    /** Deletes every kept picture. Answers whether they're gone. */
    private static boolean forgetPictures(Context application) {
        File[] kept = pictures(application).listFiles();
        if (kept == null) return true;
        boolean gone = true;
        for (File file : kept) {
            if (file.exists() && !file.delete()) gone = false;
        }
        return gone;
    }

    private static void load(Context application) {
        File file = file(application);
        if (file.equals(loadedFrom)) return;
        loadedFrom = file;
        ROWS.clear();
        // Pictures an earlier run's clear set aside for Undo, when it stopped before Undo or a leave.
        ClearedFiles.dropLeftover(pictures(application));
        try {
            if (!file.isFile()) return;
            for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                String[] part = line.split("\t", -1);
                // Four columns before the pictures came (#228), five since.
                if (part.length != 4 && part.length != 5) continue;
                try {
                    Kind kind = Kind.valueOf(part[1]);
                    if (part[2].isEmpty()) continue;
                    ROWS.add(new Row(Long.parseLong(part[0]), kind, part[2], part[3], part.length == 5 ? part[4] : ""));
                } catch (IllegalArgumentException skip) {
                    // A line that isn't one of ours is left out.
                }
                // Up to the most any choice keeps. What the choice drops goes on the next add or read.
                if (ROWS.size() >= CEILING) break;
            }
        } catch (IOException | RuntimeException failure) {
            HookStatus.threw(FAMILY, "viewing history read", failure);
        }
    }

    private static void save(Context application) {
        synchronized (LOCK) {
            try {
                File file = file(application);
                File folder = file.getParentFile();
                if (!folder.mkdirs() && !folder.isDirectory()) return;
                StringBuilder text = new StringBuilder();
                for (Row row : ROWS) {
                    text.append(row.time).append('\t').append(row.kind.name()).append('\t')
                            .append(clean(row.id)).append('\t').append(clean(row.owner)).append('\t')
                            .append(clean(row.picture)).append('\n');
                }
                File work = new File(folder, FILE + ".tmp");
                Files.write(work.toPath(), text.toString().getBytes(StandardCharsets.UTF_8));
                Files.move(work.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException | RuntimeException failure) {
                HookStatus.threw(FAMILY, "viewing history write", failure);
            }
        }
    }

    private static String clean(String text) {
        return text.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    /** Forgets what this process holds, as a new process would. */
    public static void forgetForTests() {
        synchronized (LOCK) {
            ROWS.clear();
            loadedFrom = null;
            FETCHED_BIGGER.clear();
        }
    }
}
