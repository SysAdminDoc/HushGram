/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.util.Base64;

import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

import kotlin.jvm.functions.Function0;

import org.json.JSONArray;
import org.json.JSONObject;

import app.hushgram.extension.instagram.download.CommentGifViewer;
import app.hushgram.extension.instagram.download.CommentPhotoDownload;
import app.hushgram.extension.instagram.download.FavoriteGifPicker;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Favorite comment GIFs (#931). A comment GIF's menu gets Add to favorite GIFs, or Remove from
 * favorite GIFs once it's one, and the full screen GIF gets the same as a button. Any comment's menu
 * then gets Reply with a favorite GIF, which lists them and sends the one tapped as a reply through
 * Instagram's own Reply and GIF send, the way Reply with a comment's GIF sends a comment's GIF.
 *
 * <p>Each favorite is kept in HushGram's own files: the GIF's send model,
 * written out the way Send saved GIFs as GIFs keeps one, its name and a small still of it for the
 * list. A GIF is known by its Giphy id when its files carry one, so the same GIF from another comment
 * is the same favorite. At most {@link #MOST} are kept, and nothing is dropped to make room. Where
 * favorite GIFs go can add Instagram's own favorites too (#1136, {@link CommentGifInstagram}).
 */
public final class CommentGifFavorites {
    private CommentGifFavorites() {}

    static final String DIRECTORY = "hushgram-favorite-gifs";
    static final int MOST = 100;
    /** The longest side of a favorite's still, in pixels. */
    static final int STILL = 192;
    private static final String RECORD = ".json";
    private static final String PREVIEW = ".still";

    // What the diagnostic report counts, fixed text only.
    static final String ADDED = "favorite GIF added";
    static final String REMOVED = "favorite GIF removed";
    static final String FULL = "favorite GIFs full";
    static final String UNREADABLE = "favorite GIF unreadable";
    static final String LISTED = "favorite GIFs listed";

    /** What the rows and the full screen read of a comment, so tests can stand in for Instagram. */
    interface Reads {
        /** The GIF [comment] carries of its own, never a sticker, or null. */
        Object gif(Object comment);
        List<CommentPhotoDownload.GifFile> files(Object gif);
        @Nullable String name(Object gif);
        /** [gif]'s send model, or null. */
        Object info(Object gif);
        Object row(Object callback);
        Object callback(Object row);
    }

    /** Where a new favorite's still comes from. */
    interface Stills {
        /** A small still of the first of [addresses] that fetches, as a picture file's bytes, or null. Blocking. */
        @Nullable byte[] fetch(Context application, List<String> addresses);
    }

    private static final Reads NATIVE = new Reads() {
        public Object gif(Object comment) { return CommentPhoto.gif(comment); }
        public List<CommentPhotoDownload.GifFile> files(Object gif) { return CommentPhoto.gifFiles(gif); }
        public String name(Object gif) {
            Object title = CommentPhotoNative.gifTitle(gif);
            return title instanceof String ? (String) title : null;
        }
        public Object info(Object gif) { return CommentGifReplyNative.info(gif); }
        public Object row(Object callback) { return CommentAuthorNative.newRow(callback); }
        public Object callback(Object row) { return CommentAuthorNative.callback(row); }
    };

    private static final Stills STILLS = (application, addresses) -> shrink(CommentGifViewer.fetchPicture(application, addresses));

    /** Whether the switch is on and HushGram isn't paused. Never throws. */
    static boolean on() {
        try {
            return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.FAVORITE_COMMENT_GIFS.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_PHOTO, "favorite GIFs switch", failure);
            return false;
        }
    }

    // ----- The GIF a comment carries -----

    /**
     * A comment's GIF as it would be kept: its key, name, still addresses and send model, and the
     * GIF itself, read again only if Instagram's favorites get it too.
     */
    static final class Candidate {
        final String key;
        @Nullable final String name;
        final List<String> addresses;
        final byte[] parcel;
        @Nullable final Object gif;

        Candidate(String key, @Nullable String name, List<String> addresses, byte[] parcel) {
            this(key, name, addresses, parcel, null);
        }

        Candidate(String key, @Nullable String name, List<String> addresses, byte[] parcel, @Nullable Object gif) {
            this.key = key;
            this.name = name;
            this.addresses = addresses;
            this.parcel = parcel;
            this.gif = gif;
        }
    }

    /** [comment]'s own GIF as a favorite would keep it, or null when it has none or it can't be kept. */
    @Nullable
    static Candidate candidate(Object comment, Reads reads) {
        Object gif = comment == null ? null : reads.gif(comment);
        if (gif == null) return null;
        byte[] parcel = CommentGifStore.marshal(reads.info(gif));
        if (parcel == null || parcel.length == 0) return null;
        List<CommentPhotoDownload.GifFile> files = reads.files(gif);
        String name = reads.name(gif);
        name = name == null || name.trim().isEmpty() ? null : name.trim();
        return new Candidate(key(identity(files, parcel)), name, addresses(files), parcel, gif);
    }

    /**
     * What makes two comments' GIFs the same favorite: the Giphy id in a Giphy file's address,
     * else the path of Instagram's own copy without its signed query, else the send model itself.
     */
    static String identity(@Nullable List<CommentPhotoDownload.GifFile> files, byte[] parcel) {
        List<String> all = addresses(files);
        for (String address : all) {
            Uri uri = Uri.parse(address);
            String host = uri.getHost();
            List<String> segments = uri.getPathSegments();
            if (host != null && (host.equals("giphy.com") || host.endsWith(".giphy.com"))
                    && segments.size() >= 3 && "media".equals(segments.get(0))) {
                return "giphy " + segments.get(segments.size() - 2);
            }
        }
        for (String address : all) {
            String path = Uri.parse(address).getPath();
            if (path != null && !path.isEmpty()) return "path " + path;
        }
        return "model " + Base64.encodeToString(parcel, Base64.NO_WRAP);
    }

    /** Each of [files]' WebP addresses, then each of their GIF addresses, without repeats. */
    static List<String> addresses(@Nullable List<CommentPhotoDownload.GifFile> files) {
        List<String> addresses = new ArrayList<>();
        if (files == null) return addresses;
        for (boolean webp : new boolean[]{ true, false }) {
            for (CommentPhotoDownload.GifFile file : files) {
                String address = file == null ? null : webp ? file.webpAddress() : file.gifAddress();
                if (address != null && !address.isEmpty() && !addresses.contains(address)) addresses.add(address);
            }
        }
        return addresses;
    }

    /** [identity]'s SHA-256 as hex, a file name with nothing in it from the GIF. */
    static String key(String identity) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    // ----- The kept favorites -----

    /** One kept favorite. */
    static final class Kept implements FavoriteGifPicker.Entry {
        final File folder;
        final String key;
        @Nullable final String name;
        final List<String> addresses;
        final byte[] parcel;
        final long added;

        Kept(File folder, String key, @Nullable String name, List<String> addresses, byte[] parcel, long added) {
            this.folder = folder;
            this.key = key;
            this.name = name;
            this.addresses = addresses;
            this.parcel = parcel;
            this.added = added;
        }

        @Override public String name() { return name; }

        @Override public byte[] preview() {
            try {
                File still = new File(folder, key + PREVIEW);
                return still.isFile() && still.length() <= 1024 * 1024 ? read(still) : null;
            } catch (IOException unreadable) {
                return null;
            }
        }
    }

    static File folder(Context context) {
        return new File(context.getFilesDir(), DIRECTORY);
    }

    /** Whether [key] is a favorite. */
    static boolean has(Context context, String key) {
        return new File(folder(context), key + RECORD).isFile();
    }

    /** Whether any favorite is kept. */
    static boolean any(Context context) {
        String[] names = folder(context).list();
        if (names == null) return false;
        for (String name : names) {
            if (name.endsWith(RECORD)) return true;
        }
        return false;
    }

    /** Every favorite that reads back, newest first. A record that doesn't read is left out. */
    static List<Kept> list(Context context) {
        File folder = folder(context);
        List<Kept> kept = new ArrayList<>();
        File[] files = folder.listFiles();
        if (files == null) return kept;
        for (File file : files) {
            String name = file.getName();
            if (!name.endsWith(RECORD)) continue;
            Kept one = read(folder, name.substring(0, name.length() - RECORD.length()), file);
            if (one != null) kept.add(one);
        }
        kept.sort((a, b) -> a.added != b.added ? Long.compare(b.added, a.added) : a.key.compareTo(b.key));
        return kept;
    }

    @Nullable
    private static Kept read(File folder, String key, File file) {
        try {
            JSONObject record = new JSONObject(new String(read(file), StandardCharsets.UTF_8));
            byte[] parcel = Base64.decode(record.getString("parcel"), Base64.NO_WRAP);
            if (parcel.length == 0) return null;
            List<String> addresses = new ArrayList<>();
            JSONArray kept = record.optJSONArray("addresses");
            for (int at = 0; kept != null && at < kept.length(); at++) {
                String address = kept.optString(at, null);
                if (address != null) addresses.add(address);
            }
            String name = record.isNull("name") ? null : record.optString("name", null);
            return new Kept(folder, key, name, addresses, parcel, record.optLong("added", 0));
        } catch (Exception unreadable) {
            return null;
        }
    }

    /** Keeps [candidate]. False when {@link #MOST} are kept already. Throws on a file it can't write. */
    static boolean add(Context context, Candidate candidate, long now) throws IOException {
        File folder = folder(context);
        if (!folder.mkdirs() && !folder.isDirectory()) throw new IOException("no folder for favorite GIFs");
        if (!has(context, candidate.key)) {
            int count = 0;
            String[] names = folder.list();
            for (String name : names == null ? new String[0] : names) {
                if (name.endsWith(RECORD)) count++;
            }
            if (count >= MOST) return false;
        }
        JSONObject record = new JSONObject();
        try {
            record.put("name", candidate.name == null ? JSONObject.NULL : candidate.name);
            record.put("addresses", new JSONArray(candidate.addresses));
            record.put("parcel", Base64.encodeToString(candidate.parcel, Base64.NO_WRAP));
            record.put("added", now);
        } catch (org.json.JSONException unwritable) {
            throw new IOException(unwritable);
        }
        write(folder, candidate.key + RECORD, record.toString().getBytes(StandardCharsets.UTF_8));
        return true;
    }

    /** Takes [key] out of the favorites, its still too. Answers whether it was one. */
    static boolean remove(Context context, String key) {
        File folder = folder(context);
        new File(folder, key + PREVIEW).delete();
        return new File(folder, key + RECORD).delete();
    }

    /** Keeps [still] for [key], when it's still a favorite. */
    static void keepStill(Context context, String key, byte[] still) throws IOException {
        if (still == null || still.length == 0 || !has(context, key)) return;
        write(folder(context), key + PREVIEW, still);
    }

    private static void write(File folder, String name, byte[] bytes) throws IOException {
        File work = new File(folder, name + ".tmp");
        try (FileOutputStream out = new FileOutputStream(work)) {
            out.write(bytes);
            out.getFD().sync();
        }
        File kept = new File(folder, name);
        if (!work.renameTo(kept)) {
            work.delete();
            throw new IOException("a favorite GIF's file wasn't kept");
        }
    }

    private static byte[] read(File file) throws IOException {
        long length = file.length();
        if (length > 4L * 1024 * 1024) throw new IOException("a favorite GIF's file is too big");
        byte[] bytes = new byte[(int) length];
        try (InputStream in = new FileInputStream(file)) {
            int at = 0;
            while (at < bytes.length) {
                int read = in.read(bytes, at, bytes.length - at);
                if (read < 0) throw new IOException("a favorite GIF's file ended early");
                at += read;
            }
        }
        return bytes;
    }

    /** [picture] as a small JPEG still, its longest side {@link #STILL} at most, or null. Never throws. */
    @Nullable
    static byte[] shrink(@Nullable byte[] picture) {
        if (picture == null) return null;
        try {
            Bitmap still = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(picture)),
                    (decoder, info, source) -> {
                        int width = info.getSize().getWidth();
                        int height = info.getSize().getHeight();
                        int longest = Math.max(width, height);
                        if (longest > STILL) {
                            decoder.setTargetSize(Math.max(1, width * STILL / longest), Math.max(1, height * STILL / longest));
                        }
                        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    });
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!still.compress(Bitmap.CompressFormat.JPEG, 85, out)) return null;
            return out.toByteArray();
        } catch (Throwable unreadable) {
            return null;
        }
    }

    // ----- Adding and removing -----

    /**
     * Adds [candidate] to the favorites, or takes it out when it's one, says which in a toast and,
     * for a new one, fetches its still in the background. With Where favorite GIFs go on Instagram's
     * too, a new one also goes to Instagram's favorites, and the toast says when it couldn't. Taking
     * one out leaves Instagram's favorites as they are. Answers whether it's a favorite after.
     * Never throws.
     */
    static boolean toggle(Context context, Candidate candidate, Stills stills) {
        return toggle(context, candidate, stills, CommentGifInstagram.NATIVE);
    }

    static boolean toggle(Context context, Candidate candidate, Stills stills, CommentGifInstagram.Reads instagram) {
        Context application = context.getApplicationContext() == null ? context : context.getApplicationContext();
        boolean was = false;
        try {
            was = has(application, candidate.key);
            if (was) {
                remove(application, candidate.key);
                HookStatus.counted(FamilyNames.COMMENT_PHOTO, REMOVED);
                Utils.showToastShort(L10n.t(context, "Removed from favorite GIFs"));
                return false;
            }
            if (!add(application, candidate, System.currentTimeMillis())) {
                HookStatus.counted(FamilyNames.COMMENT_PHOTO, FULL);
                Utils.showToastShort(L10n.t(context, "No room for more favorite GIFs"));
                return false;
            }
            HookStatus.counted(FamilyNames.COMMENT_PHOTO, ADDED);
            CommentGifInstagram.Outcome outcome = null;
            if (CommentGifInstagram.wanted(instagram)) {
                outcome = candidate.gif == null ? CommentGifInstagram.Outcome.CANT
                        : CommentGifInstagram.add(context, candidate.gif, instagram);
            }
            Utils.showToastShort(outcome == null || outcome == CommentGifInstagram.Outcome.SENT
                    ? L10n.t(context, "Added to favorite GIFs")
                    : L10n.t(context, "Added to favorite GIFs but not to Instagram's"));
            Utils.runOnBackgroundThread(() -> {
                try {
                    keepStill(application, candidate.key, stills.fetch(application, candidate.addresses));
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.COMMENT_PHOTO, "favorite GIF still", failure);
                }
            });
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_PHOTO, "favorite GIF", failure);
            try {
                Utils.showToastShort(L10n.t(context, "Couldn't update favorite GIFs"));
            } catch (Throwable feedback) {
                HookStatus.threw(FamilyNames.COMMENT_PHOTO, "favorite GIF feedback", feedback);
            }
            return was;
        }
    }

    /**
     * The full screen GIF's Favorite button for [comment]'s GIF, or null when the switch is off or
     * the GIF can't be kept. Never throws.
     */
    @Nullable
    public static CommentGifViewer.Favorite toggleFor(Context context, Object comment) {
        return toggleFor(context, comment, NATIVE, STILLS);
    }

    @Nullable
    static CommentGifViewer.Favorite toggleFor(Context context, Object comment, Reads reads, Stills stills) {
        try {
            if (context == null || comment == null || !on()) return null;
            Candidate candidate = candidate(comment, reads);
            if (candidate == null) return null;
            Context application = context.getApplicationContext() == null ? context : context.getApplicationContext();
            return new CommentGifViewer.Favorite() {
                @Override public boolean isFavorite() {
                    try {
                        return has(application, candidate.key);
                    } catch (Throwable failure) {
                        HookStatus.threw(FamilyNames.COMMENT_PHOTO, "favorite GIF read", failure);
                        return false;
                    }
                }

                @Override public void toggle(Context tapped) {
                    if (on()) CommentGifFavorites.toggle(tapped, candidate, stills);
                }
            };
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_PHOTO, "favorite GIF button", failure);
            return null;
        }
    }

    // ----- The menu's rows -----

    /** Adds Add to or Remove from favorite GIFs and Reply with a favorite GIF to a selected comment's menu. */
    public static List<?> rows(List<?> rows, Object comment, Context context) {
        return rows(rows, comment, context, NATIVE, STILLS, CommentGifReply.composer());
    }

    static List<?> rows(List<?> rows, Object comment, Context context, Reads reads, Stills stills,
                        CommentGifReply.Composer composer) {
        try {
            if (rows == null || context == null || comment == null) return rows;
            boolean wanted = on();
            boolean has = false;
            for (Object row : rows) {
                if (owned(reads.callback(row))) has = true;
            }
            if (!wanted && !has) return rows;
            List<Object> result = new ArrayList<>(rows.size() + 2);
            for (Object row : rows) {
                if (!owned(reads.callback(row))) result.add(row);
            }
            if (!wanted) return result;
            Context files = context.getApplicationContext() == null ? context : context.getApplicationContext();
            Candidate candidate = candidate(comment, reads);
            if (candidate != null) {
                Object row = reads.row(new FavoriteAction(candidate, has(files, candidate.key), context, stills));
                if (row != null) result.add(row);
            }
            CommentGifReply.Selection selection = CommentGifReply.selectionFor(comment);
            if (selection != null && any(files)) {
                Object row = reads.row(new PickAction(selection, context, composer));
                if (row != null) result.add(row);
            }
            return result;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_PHOTO, "favorite GIF rows", failure);
            return rows;
        }
    }

    private static boolean owned(Object callback) {
        return callback instanceof FavoriteAction || callback instanceof PickAction;
    }

    /** The label [callback]'s row shows, or null when it isn't one of these rows, for the menu's label hook. */
    @Nullable
    static String labelOf(Object callback, Context context) {
        if (callback instanceof FavoriteAction) {
            return ((FavoriteAction) callback).favorite
                    ? L10n.t(context, "Remove from favorite GIFs") : L10n.t(context, "Add to favorite GIFs");
        }
        if (callback instanceof PickAction) return L10n.t(context, "Reply with a favorite GIF");
        return null;
    }

    /** Add to or Remove from favorite GIFs. Instagram ignores the result, then dismisses its menu. */
    public static final class FavoriteAction implements Function0<Object> {
        final Candidate candidate;
        /** Whether the GIF was a favorite when the menu was made, which picks the row's label. */
        final boolean favorite;
        final Context context;
        final Stills stills;

        FavoriteAction(Candidate candidate, boolean favorite, Context context, Stills stills) {
            this.candidate = candidate;
            this.favorite = favorite;
            this.context = context;
            this.stills = stills;
        }

        @Override public Object invoke() {
            try {
                if (on()) toggle(context, candidate, stills);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.COMMENT_PHOTO, "favorite GIF row", failure);
            }
            return null;
        }
    }

    /** Reply with a favorite GIF: opens the list once Instagram's menu has gone. */
    public static final class PickAction implements Function0<Object> {
        final CommentGifReply.Selection selection;
        final Context context;
        final CommentGifReply.Composer composer;

        PickAction(CommentGifReply.Selection selection, Context context, CommentGifReply.Composer composer) {
            this.selection = selection;
            this.context = context;
            this.composer = composer;
        }

        @Override public Object invoke() {
            try {
                if (!on()) return null;
                Activity activity = CommentGifReply.activity(context);
                if (activity == null) {
                    CommentGifReply.failed(context);
                    return null;
                }
                // The menu dismisses itself after this returns: the list opens after it, not under it.
                Utils.runOnMainThread(() -> open(activity, selection, composer));
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.COMMENT_PHOTO, "favorite GIF list", failure);
                CommentGifReply.failed(context);
            }
            return null;
        }
    }

    /** Opens the favorites over [activity], each sent as a reply to [selection]'s comment when tapped. */
    static boolean open(Activity activity, CommentGifReply.Selection selection, CommentGifReply.Composer composer) {
        List<Kept> kept = list(activity.getApplicationContext());
        if (kept.isEmpty()) return false;
        HookStatus.counted(FamilyNames.COMMENT_PHOTO, LISTED);
        return FavoriteGifPicker.open(activity, kept, new FavoriteGifPicker.Choices() {
            @Override public boolean send(FavoriteGifPicker.Entry entry) {
                return CommentGifFavorites.send(activity, selection, (Kept) entry, composer);
            }

            @Override public boolean remove(FavoriteGifPicker.Entry entry) {
                boolean removed = CommentGifFavorites.remove(activity.getApplicationContext(), ((Kept) entry).key);
                if (removed) {
                    HookStatus.counted(FamilyNames.COMMENT_PHOTO, REMOVED);
                    Utils.showToastShort(L10n.t(activity, "Removed from favorite GIFs"));
                }
                return removed;
            }
        });
    }

    /**
     * Sends [favorite] as a reply to [selection]'s comment, its send model read back through the
     * comment screen's own classes. A model this Instagram can't read back sends nothing.
     */
    static boolean send(Activity activity, CommentGifReply.Selection selection, Kept favorite, CommentGifReply.Composer composer) {
        try {
            if (!on()) return false;
            Object screen = selection.screen.get();
            if (screen == null) {
                CommentGifReply.failed(activity);
                return false;
            }
            Object info = CommentGifStore.unmarshal(favorite.parcel, screen.getClass().getClassLoader());
            if (info == null) {
                HookStatus.counted(FamilyNames.COMMENT_PHOTO, UNREADABLE);
                CommentGifReply.failed(activity);
                return false;
            }
            return CommentGifReply.send(selection, screen, activity, info, activity, composer);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_PHOTO, "send favorite GIF", failure);
            CommentGifReply.failed(activity);
            return false;
        }
    }
}
