/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.download;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.service.notification.StatusBarNotification;

import java.io.File;
import java.io.IOException;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;

/**
 * A running save as the person saving sees it: a notification that shows how far it has got and
 * has a Cancel button, for as long as the save runs.
 *
 * <p>A save used to say "Saving..." when it started and nothing more until it ended, so a large
 * video looked stuck and nothing could stop one. The notification goes when the save ends, and the
 * toast that says how it ended stays as it was. A save that went well then leaves another, on a
 * channel of its own, that opens the file with a tap and stays until it's tapped or swiped away.
 *
 * <p>Cancel is a broadcast to a receiver registered in Instagram's process, not a component added to
 * its manifest, since a patch that adds one changes what other apps can reach. From Android 13 the
 * receiver isn't exported. Below that a receiver registered at run time always is, so every Cancel
 * carries a token this process made up, and a broadcast without it is ignored.
 *
 * <p>With Instagram's notifications off, or this channel switched off, a save shows a toast at each
 * end and no notification, and the first toast says where to cancel it. HushGram's settings are
 * to list every running save under Downloads, with what it's doing and a Cancel of its own
 * ({@link #running}, {@link #watch}), so a save can be stopped either way. The latest carousel's
 * counts stay in memory for the settings to show in full. A running save keeps the name its
 * notification shows, the file's or the account's (#1196), which goes with it, and Instagram's ids of
 * its media, for the ring on their Download icons (#792). No address is kept, and none of it reaches
 * a report.
 */
public final class SaveControl {

    private SaveControl() {}

    static final String ACTION_CANCEL = "app.hushgram.extension.instagram.CANCEL_SAVE";
    static final String EXTRA_ID = "app.hushgram.extension.instagram.SAVE_ID";
    static final String EXTRA_TOKEN = "app.hushgram.extension.instagram.SAVE_TOKEN";
    static final String CHANNEL = "hushgram_saves";
    /** Every notification here is posted under this tag, so its id can't replace one of Instagram's. */
    static final String TAG = "hushgram-save";
    /** The channel of the notification a save that went well leaves, which opens the file with a tap. */
    static final String SAVED_CHANNEL = "hushgram_saved";
    /** That notification's tag, apart from {@link #TAG}, so {@link #removeStale} leaves it up. */
    static final String SAVED_TAG = "hushgram-saved";
    /**
     * The root Instagram's own FileProvider gives the whole of the shared storage, where Android 9
     * saves its files ({@code external-path name="sdcard_root" path="/"} in 460's provider paths).
     */
    static final String SHARED_STORAGE_ROOT = "sdcard_root";

    /** Unguessable, and new in every process. */
    private static final String TOKEN = UUID.randomUUID().toString();

    /** The shortest gap between two updates of a notification. The system drops faster ones anyway. */
    private static final long UPDATE_GAP_NANOS = 500_000_000L;

    /**
     * The gap between two progress updates of one save's notification while [moving] saves'
     * notifications show progress. Android sheds an app's updates past five a second ("Shedding
     * events"), and three saves at one update each half second made six, so a shed update could
     * leave a notification behind its save (#792). The saves share two a second between them.
     */
    static long progressGapNanos(int moving) {
        return UPDATE_GAP_NANOS * Math.max(1, moving);
    }

    /** How many saves' notifications show progress now: posted, and not waiting their turn. */
    static int savesMoving() {
        int moving = 0;
        for (Save save : RUNNING.values()) {
            if (save.manager != null && save.phase != Phase.WAITING) moving++;
        }
        return moving;
    }

    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);
    private static final Map<Integer, Save> RUNNING = new ConcurrentHashMap<>();
    private static final Set<Watcher> WATCHERS = new CopyOnWriteArraySet<>();
    private static volatile MediaSave.BatchResult lastBatch;

    /** What a running save is doing. WAITING is a save in line behind the ones running (#792). */
    public enum Phase { WAITING, DOWNLOADING, CONVERTING, JOINING, SAVING }

    /**
     * Told when a save starts, moves on to its next phase or ends, and at most twice a second while
     * it downloads. On the save's own thread, or the one that cancelled it.
     */
    public interface Watcher {
        void savesChanged();
    }

    public static void watch(Watcher watcher) {
        WATCHERS.add(watcher);
    }

    public static void unwatch(Watcher watcher) {
        WATCHERS.remove(watcher);
    }

    /** The latest carousel's counts in this process, cleared when another batch is admitted. */
    public static String batchOutcome() {
        MediaSave.BatchResult result = lastBatch;
        return result == null ? null : result.message(Utils.getContext());
    }

    static void batchFinished(MediaSave.BatchResult result) {
        lastBatch = result;
        tell();
    }

    static void tell() {
        for (Watcher watcher : WATCHERS) {
            try {
                watcher.savesChanged();
            } catch (Throwable t) {
                MediaSave.failure(() -> "could not tell the settings about a save", t);
            }
        }
    }

    /** One running save as the settings list it: its number, kind, phase and bytes so far. */
    public static final class Running {
        public final int id;
        public final boolean video;
        /** A sound recording, such as a voice message, rather than a photo or a video. */
        public final boolean audio;
        public final Phase phase;
        public final long done;
        public final long total;
        /** How much of the picture is converted to H.264 so far, or -1 when it isn't known. */
        public final int converted;
        /** Zero for an individual save, otherwise the bounded carousel's page count. */
        public final int batchPages;
        public final int batchPage;
        /** What its notification calls it, the file's name or the account, or null for neither (#1196). */
        public final String label;

        Running(Save save) {
            id = save.id;
            label = save.label;
            video = save.video;
            audio = save.audio;
            phase = save.phase;
            done = save.done;
            total = save.total;
            converted = save.converted;
            batchPages = save.batchPages;
            batchPage = save.batchPage;
        }
    }

    /**
     * Whether another save runs or waits its turn beside the one asking, which still counts as
     * running until it ends.
     */
    static boolean othersRunning() {
        return RUNNING.size() > 1;
    }

    /** No ids, for a save that doesn't know Instagram's id of its media. */
    static final String[] NO_MEDIA = new String[0];

    /** What {@link #progressOf} answers while how far a save has got can't be told. */
    static final float UNKNOWN = -1f;

    /**
     * How far the oldest save shown now of any of the media Instagram knows by [ids] has got, from 0
     * to 1, for the ring on that media's Download icon (#792): 0 while it waits its turn,
     * {@link #UNKNOWN} while it can't be told, and NaN when none of them is being saved. Never throws.
     */
    static float progressOf(String[] ids) {
        try {
            if (ids == null || ids.length == 0 || RUNNING.isEmpty()) return Float.NaN;
            Save found = null;
            for (Save save : RUNNING.values()) {
                if ((found == null || save.id < found.id) && save.shown() && save.of(ids)) found = save;
            }
            return found == null ? Float.NaN : found.progress();
        } catch (Throwable failure) {
            return Float.NaN;
        }
    }

    /** Instagram's id of a media without the owner's id it can carry after an underscore. */
    static String bare(String id) {
        int cut = id.indexOf('_');
        return cut > 0 ? id.substring(0, cut) : id;
    }

    /** The saves running now, oldest first. */
    public static List<Running> running() {
        List<Running> running = new ArrayList<>();
        for (Save save : RUNNING.values()) running.add(new Running(save));
        running.sort((one, other) -> Integer.compare(one.id, other.id));
        return running;
    }

    /** What [save] is doing, and how far it has got while it downloads or converts, in the phone's language. */
    public static String status(Running save) {
        String phase;
        switch (save.phase) {
            case WAITING:
                phase = L10n.t("Waiting for the saves before it");
                break;
            case CONVERTING:
                phase = L10n.t("Converting to H.264");
                break;
            case JOINING:
                phase = L10n.t("Joining the picture and sound");
                break;
            case SAVING:
                phase = L10n.t("Copying to the gallery");
                break;
            default:
                phase = L10n.t("Downloading");
        }
        String progress = save.phase == Phase.DOWNLOADING ? progressText(save.done, save.total)
                : save.phase == Phase.CONVERTING && save.converted >= 0
                ? NumberFormat.getPercentInstance(L10n.locale()).format(save.converted / 100.0) : null;
        String text = progress == null ? phase : phase + "\n" + progress;
        return save.batchPages == 0 ? text
                : L10n.f("Page %1$d of %2$d", save.batchPage, save.batchPages) + "\n" + text;
    }

    /** The stable kind of the logical save, even when a carousel moves between photos and videos. */
    public static String title(Running save) {
        return save.batchPages > 0 ? L10n.t("Saving a carousel")
                : save.audio ? L10n.t("Saving a voice message")
                : save.video ? L10n.t("Saving a video") : L10n.t("Saving a photo");
    }

    public static String cancelDescription(Running save) {
        return save.batchPages > 0 ? L10n.t("Cancel saving this carousel")
                : save.audio ? L10n.t("Cancel saving this voice message")
                : save.video ? L10n.t("Cancel saving this video") : L10n.t("Cancel saving this photo");
    }
    /** The application the receiver is registered on: one per process, and one per test. */
    private static Context listeningOn;

    /**
     * Starts watching a save, and shows its notification when one can be shown. Never throws.
     * The save says what media it's of with {@link Save#media}, for the ring on its Download icon.
     */
    static Save begin(Context application, boolean video) {
        return begin(application, video, 0);
    }

    static Save begin(Context application, boolean video, int pages) {
        return begin(application, video, false, pages, true);
    }

    /** A save of a sound recording, which its notification and the settings list call a voice message. */
    static Save beginAudio(Context application) {
        return begin(application, false, true, 0, true);
    }

    /**
     * As above. With [shown] false the notification and the settings list's line wait for
     * {@link Save#reveal}: a save that may turn out to be of something already saved, which then
     * says only that.
     */
    static Save begin(Context application, boolean video, boolean audio, int pages, boolean shown) {
        NotificationManager manager = notifications(application);
        Save save = new Save(application, NEXT_ID.getAndIncrement(), video, audio, pages, manager);
        if (pages > 0) lastBatch = null;
        RUNNING.put(save.id, save);
        if (save.manager != null) listen(application);
        if (shown) save.reveal();
        return save;
    }

    /**
     * Takes down the notifications of saves that aren't running in this process, and answers how
     * many went. Android leaves a notification up when it ends the process that posted it, so a
     * save it stopped half way stayed on screen, ongoing, with a Cancel nothing answered, until a
     * later process happened to reuse its number.
     */
    static int removeStale(Context application) {
        try {
            NotificationManager manager = application.getSystemService(NotificationManager.class);
            if (manager == null) return 0;
            int removed = 0;
            for (StatusBarNotification shown : manager.getActiveNotifications()) {
                if (!TAG.equals(shown.getTag()) || RUNNING.containsKey(shown.getId())) continue;
                manager.cancel(TAG, shown.getId());
                removed++;
            }
            return removed;
        } catch (Throwable t) {
            MediaSave.failure(() -> "could not take down a stopped save's notification", t);
            return -1;
        }
    }

    /** Cancels the save numbered [id], from its notification or the settings. Answers whether one was running. */
    public static boolean cancel(int id) {
        Save save = RUNNING.get(id);
        if (save == null) return false;
        save.cancel();
        return true;
    }

    /** The Cancel broadcast for save [id], as the notification's button sends it. For tests. */
    static Intent cancelIntent(Context application, int id) {
        return new Intent(ACTION_CANCEL)
            .setPackage(application.getPackageName())
            .putExtra(EXTRA_ID, id)
            .putExtra(EXTRA_TOKEN, TOKEN);
    }

    /** Instagram's notification service, when this channel may post, else {@code null}. */
    private static NotificationManager notifications(Context application) {
        try {
            NotificationManager manager = application.getSystemService(NotificationManager.class);
            if (manager == null || !manager.areNotificationsEnabled()) return null;

            NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
            if (channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
                // The person switched this channel off in Instagram's notification settings.
                return null;
            }
            String name = L10n.t(application, "HushGram saves");
            if (channel == null || !name.contentEquals(channel.getName())) {
                // Creating it again renames it in the phone's current language and changes
                // nothing the person set for it.
                NotificationChannel named = new NotificationChannel(CHANNEL, name, NotificationManager.IMPORTANCE_LOW);
                named.setDescription(L10n.t(application,
                    "How far a photo or video you're saving has got, with a button to cancel it"));
                named.setShowBadge(false);
                manager.createNotificationChannel(named);
            }
            return manager;
        } catch (Throwable t) {
            MediaSave.failure(() -> "could not reach the notification service", t);
            return null;
        }
    }

    /** Instagram's notification service, when the channel of finished saves may post, else {@code null}. */
    private static NotificationManager savedNotifications(Context application) {
        NotificationManager manager = application.getSystemService(NotificationManager.class);
        if (manager == null || !manager.areNotificationsEnabled()) return null;
        NotificationChannel channel = manager.getNotificationChannel(SAVED_CHANNEL);
        if (channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) return null;
        String name = L10n.t(application, "HushGram finished saves");
        if (channel == null || !name.contentEquals(channel.getName())) {
            NotificationChannel named = new NotificationChannel(SAVED_CHANNEL, name, NotificationManager.IMPORTANCE_LOW);
            named.setDescription(L10n.t(application, "A photo or video you saved, to open with a tap"));
            named.setShowBadge(false);
            manager.createNotificationChannel(named);
        }
        return manager;
    }

    /**
     * Android 9's saved [file] as Instagram's own FileProvider hands it out, the way Open with hands
     * over its file, since a file:// address may not leave the app. That provider shares the whole of
     * the shared storage as {@link #SHARED_STORAGE_ROOT}. Null without the provider, or for a file
     * outside the shared storage.
     */
    static Uri shared(Context application, File file) {
        if (file == null) return null;
        String provider = TextGrab.authority.of(application);
        if (provider == null) {
            MediaSave.info(() -> "saved file's notification: Instagram's FileProvider wasn't found");
            return null;
        }
        try {
            String root = Environment.getExternalStorageDirectory().getCanonicalPath() + File.separator;
            String path = file.getCanonicalPath();
            if (!path.startsWith(root)) {
                MediaSave.info(() -> "saved file's notification: the file is outside the shared storage");
                return null;
            }
            Uri.Builder address = new Uri.Builder().scheme("content").authority(provider).appendPath(SHARED_STORAGE_ROOT);
            for (String part : path.substring(root.length()).split(Pattern.quote(File.separator))) {
                address.appendPath(part);
            }
            return address.build();
        } catch (IOException | RuntimeException unreadable) {
            MediaSave.failure(() -> "could not tell the saved file's shared address", unreadable);
            return null;
        }
    }

    private static synchronized void listen(Context application) {
        if (listeningOn == application) return;
        try {
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    try {
                        if (intent == null || !TOKEN.equals(intent.getStringExtra(EXTRA_TOKEN))) return;
                        int id = intent.getIntExtra(EXTRA_ID, -1);
                        if (cancel(id)) MediaSave.info(() -> "save " + id + " cancelled from its notification");
                    } catch (Throwable t) {
                        MediaSave.failure(() -> "could not cancel a save", t);
                    }
                }
            };
            IntentFilter filter = new IntentFilter(ACTION_CANCEL);
            if (Build.VERSION.SDK_INT >= 33) {
                application.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                application.registerReceiver(receiver, filter);
            }
            listeningOn = application;
        } catch (Throwable t) {
            MediaSave.failure(() -> "could not listen for Cancel", t);
        }
    }

    /**
     * "4.2 MB of 100 MB", "12 MB so far", or {@code null} before any byte. The sentence is in
     * the phone's language and the numbers are written its way.
     */
    public static String progressText(long done, long total) {
        if (done <= 0) return null;
        return total > 0
            ? L10n.f("%1$s of %2$s", megabytes(done), megabytes(total))
            : L10n.f("%1$s so far", megabytes(done));
    }

    private static String megabytes(long bytes) {
        double megabytes = bytes / (1024.0 * 1024.0);
        Locale locale = L10n.locale();
        return megabytes < 10
            ? String.format(locale, "%.1f MB", megabytes)
            : String.format(locale, "%d MB", Math.round(megabytes));
    }

    /** One save: how far it has got, whether it was cancelled, and its notification. */
    static final class Save implements Downloader.Progress {
        final int id;
        final NotificationManager manager;
        private final Context application;
        private volatile boolean video;
        private final boolean audio;
        private final int batchPages;
        private volatile int batchPage;
        private final PendingIntent cancel;

        private volatile boolean cancelled;
        private volatile Phase phase = Phase.DOWNLOADING;
        private volatile long done;
        private volatile long total = -1;
        private volatile int converted = -1;
        /** When the watchers were last told how far this save has got. */
        private long toldAt;
        /** Closes the connection the save is reading, handed over by Downloader. */
        private volatile Runnable closeReading;
        /** When the notification last changed; set by the first show, which begin() makes. */
        private long shownAt;
        private int shownPercent = -2;
        private boolean ended;
        /** Written under this save's lock, and read without it for the ring on a Download icon. */
        private volatile boolean revealed;
        /** Instagram's ids of the media saved, each without an owner's id, a carousel's every page. */
        private volatile String[] media = NO_MEDIA;
        /** Whether it waited its turn behind running saves ({@link #waiting}) before it started. */
        private volatile boolean waited;
        /** What the notification calls the save, set before it's shown: see {@link MediaSave#label}. */
        volatile String label;
        /** The account the media is from, or null, set with [label]. */
        volatile String owner;
        /**
         * The file a save that went well published, on Android 9 that file itself, its MIME and
         * where it went, until it ends. A carousel keeps its first page saved.
         */
        private String savedItem;
        private File savedFile;
        private String savedMime;
        private String savedWhere;

        Save(Context application, int id, boolean video, NotificationManager manager) {
            this(application, id, video, 0, manager);
        }

        Save(Context application, int id, boolean video, int pages, NotificationManager manager) {
            this(application, id, video, false, pages, manager);
        }

        Save(Context application, int id, boolean video, boolean audio, int pages, NotificationManager manager) {
            this.application = application;
            this.id = id;
            this.video = video;
            this.audio = audio;
            batchPages = pages;
            batchPage = pages == 0 ? 0 : 1;
            PendingIntent button = null;
            if (manager != null) {
                try {
                    // Its own request code, so two saves' buttons are two intents, not one updated.
                    button = PendingIntent.getBroadcast(application, id, cancelIntent(application, id),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                } catch (Throwable t) {
                    MediaSave.failure(() -> "could not make the Cancel button", t);
                }
            }
            this.cancel = button;
            this.manager = button == null ? null : manager;
        }

        /**
         * The save waits its turn behind the ones running, and its line says so. With [notify] its
         * notification says so too. One further back in line posts none until its turn comes
         * ({@link #started}), so a long line can't use up Instagram's notifications. For a save
         * not shown yet, which this reveals.
         */
        void waiting(boolean notify) {
            phase = Phase.WAITING;
            waited = true;
            if (notify) {
                reveal();
                return;
            }
            synchronized (this) {
                if (revealed) return;
                revealed = true;
            }
            tell();
        }

        /** Whether it waited its turn in line before it started. */
        boolean waited() {
            return waited;
        }

        /**
         * Instagram's ids of the media this save is of, a carousel's pages each, so their Download
         * icons ring while it runs (#792). Null and empty ids are left out.
         */
        void media(String... ids) {
            List<String> kept = new ArrayList<>();
            if (ids != null) {
                for (String id : ids) if (id != null && !id.isEmpty()) kept.add(bare(id));
            }
            media = kept.toArray(new String[0]);
            tell();
        }

        /** Whether its line shows: it started, or it waits in line, rather than checking it's needed at all. */
        boolean shown() {
            return revealed;
        }

        /** Whether it saves any of the media [ids] names. */
        boolean of(String[] ids) {
            for (String mine : media) {
                for (String id : ids) if (id != null && mine.equals(bare(id))) return true;
            }
            return false;
        }

        /**
         * How far it has got, 0 to 1: the download's bytes, then the conversion's share, and the
         * whole of it while it joins or copies. A carousel counts its pages. 0 while it waits its
         * turn, {@link #UNKNOWN} while the size isn't known.
         */
        float progress() {
            float page;
            switch (phase) {
                case WAITING:
                    return 0f;
                case DOWNLOADING:
                    page = total > 0 ? Math.min(1f, (float) done / total) : UNKNOWN;
                    break;
                case CONVERTING:
                    page = converted >= 0 ? Math.min(1f, converted / 100f) : UNKNOWN;
                    break;
                default:
                    page = 1f;
            }
            if (batchPages <= 0) return page;
            return Math.min(1f, (batchPage - 1 + Math.max(0f, page)) / batchPages);
        }

        /** Its turn came: it starts downloading. */
        void started() {
            if (phase != Phase.WAITING) return;
            phase = Phase.DOWNLOADING;
            tell();
            show(-1, 0, -1);
        }

        /** The next page keeps the same Cancel identity, with fresh phase and byte progress. */
        void page(int number, boolean video) {
            batchPage = number;
            this.video = video;
            phase = Phase.DOWNLOADING;
            done = 0;
            total = -1;
            closeReading = null;
            tell();
            show(-1, 0, -1);
        }

        @Override
        public void transferred(long done, long total) {
            this.done = done;
            this.total = total;
            long now = System.nanoTime();
            // A download after a failed join is the single file, fetched from the start.
            if (phase != Phase.DOWNLOADING || now - toldAt >= UPDATE_GAP_NANOS) {
                phase = Phase.DOWNLOADING;
                toldAt = now;
                tell();
            }
            if (manager == null) return;
            int percent = total > 0 ? (int) Math.min(100L, done * 100L / total) : -1;
            long sinceShown = System.nanoTime() - shownAt;
            if (sinceShown < UPDATE_GAP_NANOS) return;
            if (percent >= 0 && percent == shownPercent) return;
            if (sinceShown < progressGapNanos(savesMoving())) return;
            show(percent, done, total);
        }

        @Override
        public void reading(Runnable close) {
            closeReading = close;
            // A cancel that came before this connection existed ends it now.
            if (cancelled) close(close);
        }

        @Override
        public boolean cancelled() {
            return cancelled;
        }

        @Override
        public void joining() {
            phase = Phase.JOINING;
            tell();
            show(-1, 0, -1);
        }

        @Override
        public void converting(int percent) {
            converted = percent;
            long now = System.nanoTime();
            boolean began = phase != Phase.CONVERTING;
            if (began || now - toldAt >= UPDATE_GAP_NANOS) {
                phase = Phase.CONVERTING;
                toldAt = now;
                tell();
            }
            if (manager == null) return;
            if (!began && (now - shownAt < UPDATE_GAP_NANOS || percent == shownPercent)) return;
            if (!began && now - shownAt < progressGapNanos(savesMoving())) return;
            show(percent, 0, -1);
        }

        @Override
        public void saving() {
            phase = Phase.SAVING;
            tell();
            show(-1, 0, -1);
        }

        /**
         * Stops the save. On Android, closing its connection ends a read that's waiting at once.
         * Checked with app_process on the API 36 emulator, 2026-09-25, against a server that sent
         * the headers and then nothing: over plain HTTP disconnect() returned in 0 ms and the read
         * threw "Socket closed" 6 ms later. Over HTTPS through Conscrypt (TLS 1.3, the path every
         * save takes) disconnect() ended the read within 1 ms in eight of nine runs and 12.5 ms in
         * the ninth. Closing the response stream from another thread instead threw "Unbalanced
         * enter/exit" and left the read waiting out its whole 20 s timeout, which is why the
         * closer is disconnect() (see Downloader). The notification goes straight away either
         * way, so the person sees the cancel take.
         */
        void cancel() {
            cancelled = true;
            Runnable close = closeReading;
            if (close != null) close(close);
            end();
        }

        /** The save is over, however it ended, and its notification goes. */
        /** Shows the notification and tells the settings list, once. */
        void reveal() {
            synchronized (this) {
                if (revealed) return;
                revealed = true;
            }
            show(-1, 0, -1);
            tell();
        }

        /**
         * The save went well into the gallery entry [item], on Android 9 the [file] it names, of
         * [mime], and [where] says where it went. As it ends, it leaves a notification that opens
         * the file with a tap. A carousel leaves one, for the first page it saved: a viewer opens
         * one file, not a list.
         */
        synchronized void saved(String item, File file, String mime, String where) {
            if (batchPages > 0 && savedItem != null) return;
            savedItem = item;
            savedFile = file;
            savedMime = mime;
            savedWhere = where;
        }

        void end() {
            String item;
            File file;
            String mime;
            String where;
            synchronized (this) {
                ended = true;
                item = cancelled ? null : savedItem;
                file = savedFile;
                mime = savedMime;
                where = savedWhere;
                savedItem = null;
                savedFile = null;
            }
            if (RUNNING.remove(id) != null) tell();
            if (manager != null) {
                try {
                    manager.cancel(TAG, id);
                } catch (Throwable t) {
                    MediaSave.failure(() -> "could not remove the save's notification", t);
                }
            }
            if (item != null) leave(item, file, mime, where);
        }

        /**
         * Leaves a notification for the saved [item], of [mime], that opens it in the gallery or
         * another viewer with a tap, says [where] it went, and goes when tapped or swiped away.
         * On Android 9 [item] is the [saved] file's own file:// address. Never throws.
         */
        private void leave(String item, File saved, String mime, String where) {
            try {
                // Android 9 saves a file of its own, and a file:// address may not leave the app.
                Uri address = item.startsWith("file:") ? shared(application, saved) : Uri.parse(item);
                if (address == null) return;
                NotificationManager shade = savedNotifications(application);
                if (shade == null) return;
                Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(address, mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                // Numbered by the file, so a later process's saves can't replace this one.
                int number = item.hashCode();
                PendingIntent open = PendingIntent.getActivity(application, number, view,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                String kind = batchPages > 0 ? L10n.t(application, "Carousel saved")
                    : audio ? L10n.t(application, "Voice message saved")
                    : video ? L10n.t(application, "Video saved") : L10n.t(application, "Photo saved");
                // A file's name is the title, with the kind beside Instagram's name. The account,
                // when known, is in the text, which says where the file went.
                String named = label;
                String from = owner;
                boolean file = named != null && (from == null || !named.equals("@" + from));
                Notification.Builder builder = new Notification.Builder(application, SAVED_CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(file ? named : kind)
                    .setSubText(file ? kind : null)
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .setCategory(Notification.CATEGORY_STATUS);
                if (where != null) builder.setContentText(where);
                shade.notify(SAVED_TAG, number, builder.build());
            } catch (Throwable t) {
                MediaSave.failure(() -> "could not leave the saved file's notification", t);
            }
        }

        synchronized void show(int percent, long done, long total) {
            if (manager == null || ended) return;
            shownAt = System.nanoTime();
            shownPercent = percent;
            try {
                // With a name to show, what's being saved goes beside Instagram's name in the header,
                // and with a file's name, the account it's from goes there too (#1196).
                String named = label;
                String from = owner;
                if (from != null && (from.isEmpty() || named == null || named.equals("@" + from))) from = null;
                if (from != null) from = L10n.isolate(from);
                String kind = batchPages > 0 ? L10n.t(application, "Saving a carousel")
                    : audio ? from != null ? L10n.f(application, "Saving a voice message from @%1$s", from)
                        : L10n.t(application, "Saving a voice message")
                    : video ? from != null ? L10n.f(application, "Saving a video from @%1$s", from)
                        : L10n.t(application, "Saving a video")
                    : from != null ? L10n.f(application, "Saving a photo from @%1$s", from)
                        : L10n.t(application, "Saving a photo");
                Notification.Builder builder = new Notification.Builder(application, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle(named == null ? kind : named)
                    .setSubText(named == null ? null : kind)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .setCategory(Notification.CATEGORY_PROGRESS)
                    .setProgress(100, Math.max(0, percent), percent < 0)
                    // The catalog's Cancel, in the language of the title above it.
                    .addAction(new Notification.Action.Builder((Icon) null,
                        L10n.t(application, "Cancel"), cancel).build());
                String text = batchPages > 0 ? status(new Running(this))
                    : phase == Phase.WAITING ? L10n.t(application, "Waiting for the saves before it")
                    : phase == Phase.CONVERTING ? L10n.t(application, "Converting to H.264") : progressText(done, total);
                if (text != null) builder.setContentText(text);
                manager.notify(TAG, id, builder.build());
            } catch (Throwable t) {
                MediaSave.failure(() -> "could not show the save's progress", t);
            }
        }

        /**
         * Closing the connection is what ends a read waiting on the network. It's done off the
         * thread that asked, since a Cancel arrives on the one that draws Instagram.
         */
        private static void close(Runnable close) {
            Thread closer = new Thread(() -> {
                try {
                    close.run();
                } catch (Throwable ignored) {
                    // The read ends on its own at the timeout, and the flag stops it then.
                }
            }, "hushgram-save-cancel");
            closer.setDaemon(true);
            closer.start();
        }
    }
}
