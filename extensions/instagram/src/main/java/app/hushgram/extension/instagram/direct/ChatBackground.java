/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ImageFormat;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.hardware.HardwareBuffer;
import android.media.AudioAttributes;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.feed.LikePicture;
import app.hushgram.extension.instagram.misc.HeaderPicture;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Chat background (#949): a picture or GIF of your own behind a chat's messages, the same one in every chat,
 * and a chat you give one of its own shows that one instead.
 *
 * <p>No part of Instagram's code changes. {@link GlassChat}'s watcher calls {@link #check} before each frame,
 * with or without the glass. It finds the chat's list of messages by the id Instagram's own code looks it up
 * by ({@link GlassChat#MESSAGE_LIST}, near {@link GlassChat#CHAT}), or the Compose list Instagram 460 draws some
 * chats' messages in while that one is hidden ({@link GlassChat#LAZY_LIST}), and gives the list a background of ours,
 * {@link Cover}: whatever background the list had, then the picture filling the list's bounds from its middle
 * (cropped, never stretched), then a light veil in the chat's own light or dark, so the messages and the times
 * under them stay readable. A background stays put while the messages scroll over it, and the glass of
 * Glass in chats blurs it like anything else under the top bar and the message bar. A GIF plays while the chat
 * shows and stops when it goes.
 *
 * <p>A short video ({@link Video}) plays muted and looped behind the messages while the chat is on screen, one
 * player at a time, and its player is let go when the chat closes or Instagram leaves the front. It never asks
 * for audio focus. Android 10 or newer plays it, and when the player can't, its first frame shows as a still.
 *
 * <p>The files are picked in HushGram's settings and kept as they came in Instagram's files, at most
 * {@link #MAX_MEGABYTES} for a picture, the way the heart picture is, and {@link #MAX_VIDEO_MEGABYTES} for a video,
 * which is copied in chunks and played from its copy, never read whole: nothing is uploaded or fetched. Which chat is on
 * screen comes from the chat's id that Lock messages reads as a chat opens, so a build without that patch
 * shows the picture for every chat only. The picture is decoded off the main thread, at most
 * {@link #DECODE_PX} on its longer side, and only the one on screen is kept decoded.
 *
 * <p>Off, paused, nothing picked, a copy that's missing or won't decode, or anything thrown: the list gets its
 * own background back and the chat is as Instagram draws it.
 */
public final class ChatBackground {
    static final String HOOK = "chat background";
    static final String READ = "chat background read";
    static final String COUNT_SHOWN = "chats shown with a background picture";

    /** The largest file taken, the same as the heart picture's. */
    public static final int MAX_MEGABYTES = LikePicture.MAX_MEGABYTES;
    /**
     * The largest video taken: the header picture's limit, the largest a picked picture may be. A video is
     * copied in chunks and played from its copy, so unlike a chat picture it's never held in memory whole.
     */
    public static final int MAX_VIDEO_MEGABYTES = HeaderPicture.MAX_MEGABYTES;
    static final long MAX_VIDEO_BYTES = MAX_VIDEO_MEGABYTES * 1024L * 1024L;
    /** The decoded picture's longer side at most, in pixels: about a phone screen's height. */
    static final int DECODE_PX = 1440;
    /** The copy for every chat, in Instagram's files folder. A chat's own adds its account and id. */
    static final String NAME = "hushgram-chat-background";
    /** The veil over the picture: darker on a dark chat, lighter on a light one. */
    static final int VEIL_DARK = 0x4d000000;
    static final int VEIL_LIGHT = 0x40ffffff;
    /** How often the list is looked for while none is known, so a feed isn't searched every frame. */
    static final long SEARCH_EVERY_MS = GlassChat.SEARCH_EVERY_MS;
    /** The key of the picture for every chat. A chat's own is its account, a tab and its id. */
    static final String EVERY_CHAT = "";

    private static final Object lock = new Object();
    /** The list of messages last found, and when it was last looked for. */
    private static WeakReference<View> list = new WeakReference<>(null);
    private static long searchedAt = -SEARCH_EVERY_MS;
    /** The views given a {@link Cover}, so each gets its own background back. Main thread only. */
    private static final Map<View, Boolean> dressed = new WeakHashMap<>();
    /** The decoded picture and the key it's for, or null until it's read. */
    @Nullable private static volatile Shown shown;
    /** Goes up each time a picture changes or goes, so a read started before it is let go. */
    private static int generation;
    /** The key being read, and the key and generation whose read failed, so a broken file isn't read every frame. */
    @Nullable private static String reading;
    @Nullable private static String failedKey;
    private static int failedGeneration = -1;
    /** The list waiting for a read, drawn again once it's done. */
    private static WeakReference<View> waiting = new WeakReference<>(null);
    /** The chats' own pictures as last parsed, with the text they came from. */
    @Nullable private static volatile Parsed parsed;
    private static boolean counted;

    private ChatBackground() {
    }

    private static final class Shown {
        final String key;
        final Drawable picture;

        Shown(String key, Drawable picture) {
            this.key = key;
            this.picture = picture;
        }
    }

    private static final class Parsed {
        final String raw;
        final List<ChatList.Row> rows;

        Parsed(String raw, List<ChatList.Row> rows) {
            this.raw = raw;
            this.rows = rows;
        }
    }

    /** Whether a picture is wanted behind chats now: the switch is on and HushGram is ready and not paused. */
    static boolean on() {
        return Utils.settingsReady() && Settings.CHAT_BACKGROUND.get();
    }

    /** Looks before a frame for the chat's list of messages, and gives it the picture or takes it off. Never throws. */
    static void check(Activity activity) {
        try {
            if (!on()) {
                restore();
                return;
            }
            View known = list.get();
            if (known == null || !known.isAttachedToWindow() || !known.isShown()) {
                if (known != null) restore();
                long now = SystemClock.uptimeMillis();
                if (now - searchedAt < SEARCH_EVERY_MS) {
                    GlassChat.lookAgainSoon();
                    return;
                }
                searchedAt = now;
                known = find(activity);
                if (known == null) return;
                list = new WeakReference<>(known);
                HookStatus.invoked(FamilyNames.GLASS_CHAT);
            }
            dress(known);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_CHAT, HOOK, failure);
            try {
                restore();
            } catch (Throwable ignored) {
                // Already reporting the first failure.
            }
        }
    }

    /** The list of messages of the chat the activity shows, or null when it shows none. */
    @Nullable
    static View find(Activity activity) {
        int chat = GlassChat.id(activity, GlassChat.CHAT);
        if (chat == 0) return null;
        View root = activity.findViewById(chat);
        if (root == null || !root.isShown()) return null;
        // The Compose list Instagram 460 draws some chats' messages in, when the old list is hidden (#1249).
        return GlassChat.shownList(activity, root);
    }

    /** Gives [view] the picture the chat on screen wants, once it's read, or its own background back. */
    private static void dress(View view) {
        String key = wanted();
        Drawable picture = key == null ? null : ready(view, key);
        if (picture == null) {
            undress(view);
            return;
        }
        int veil = night(view) ? VEIL_DARK : VEIL_LIGHT;
        Drawable now = view.getBackground();
        if (now instanceof Cover && ((Cover) now).picture == picture && ((Cover) now).veil == veil) return;
        Drawable theirs = now instanceof Cover ? ((Cover) now).under : now;
        if (now instanceof Cover) stop(((Cover) now).picture, picture);
        view.setBackground(new Cover(picture, theirs, veil));
        dressed.put(view, Boolean.TRUE);
        if (picture instanceof Animatable) ((Animatable) picture).start();
        if (!counted) {
            counted = true;
            HookStatus.counted(FamilyNames.GLASS_CHAT, COUNT_SHOWN);
            Logger.printInfo(() -> "Chat background: shown behind the messages");
        }
    }

    /** Gives [view] back the background it had before ours. */
    private static void undress(View view) {
        Drawable now = view.getBackground();
        if (now instanceof Cover) {
            stop(((Cover) now).picture, null);
            view.setBackground(((Cover) now).under);
        }
        dressed.remove(view);
    }

    /** Stops [picture] playing, unless it's [kept], the one going on next. */
    private static void stop(Drawable picture, @Nullable Drawable kept) {
        if (picture != kept && picture instanceof Animatable) ((Animatable) picture).stop();
    }

    /** Every list given the picture gets its own background back. Never throws. */
    static void restore() {
        if (dressed.isEmpty()) return;
        for (View view : new ArrayList<>(dressed.keySet())) {
            try {
                undress(view);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.GLASS_CHAT, HOOK, failure);
            }
        }
        dressed.clear();
    }

    /** The activity left the front: the lists get their own backgrounds back, and the next one is looked for afresh. */
    static void forget() {
        restore();
        list = new WeakReference<>(null);
        searchedAt = -SEARCH_EVERY_MS;
        counted = false;
    }

    /**
     * The key of the picture the chat on screen shows: its own when it has one, else the one for every chat,
     * else null for none.
     */
    @Nullable
    static String wanted() {
        String account = ChatLocks.currentAccount();
        String id = ChatLocks.current();
        if (hasOwn(account, id)) return key(account, id);
        return Settings.CHAT_BACKGROUND_PICTURE.get().isEmpty() ? null : EVERY_CHAT;
    }

    private static boolean night(View view) {
        return (view.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    /** The decoded picture for [key], or null while it's read, with [view] drawn again once it is. */
    @Nullable
    private static Drawable ready(View view, String key) {
        Shown kept = shown;
        if (kept != null && kept.key.equals(key)) return kept.picture;
        read(view, key);
        return null;
    }

    /** Starts reading the copy for [key] in the background, unless it's being read or turned down already. */
    private static void read(View view, String key) {
        int asked;
        synchronized (lock) {
            if (key.equals(reading) || (key.equals(failedKey) && failedGeneration == generation)) return;
            reading = key;
            asked = generation;
        }
        waiting = new WeakReference<>(view);
        Context context = view.getContext().getApplicationContext();
        boolean started = Utils.runOnBackgroundThread(() -> decodeFor(context, key, asked));
        if (!started) {
            synchronized (lock) {
                reading = null;
            }
        }
    }

    private static void decodeFor(Context context, String key, int asked) {
        Drawable decoded = null;
        try {
            File copy = file(context, key);
            if (copy.isFile()) {
                decoded = isVideo(copy) ? Video.read(copy) : LikePicture.decode(copy, DECODE_PX);
            } else {
                Logger.printInfo(() -> "Chat background: the saved copy is missing, so the chat stays as it was");
            }
        } catch (IOException | RuntimeException | OutOfMemoryError failure) {
            // The class only: a decoder's message can carry the file's details.
            Logger.printInfo(() -> "Chat background: the saved copy won't decode (" + failure.getClass().getSimpleName()
                    + "), so the chat stays as it was");
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_CHAT, READ, failure);
        }
        Drawable kept = decoded;
        synchronized (lock) {
            if (key.equals(reading)) reading = null;
            if (asked != generation) return;
            if (kept == null) {
                failedKey = key;
                failedGeneration = asked;
                return;
            }
            shown = new Shown(key, kept);
        }
        Utils.runOnMainThread(() -> {
            View view = waiting.get();
            if (view != null) view.invalidate();
        });
    }

    /** A picture was picked or taken off: what was read is let go, and the chat reads its copy again. */
    public static void changed() {
        synchronized (lock) {
            generation++;
            failedKey = null;
            failedGeneration = -1;
            shown = null;
        }
    }

    /** The copy for every chat. */
    public static File everyChatFile(Context context) {
        return file(context, EVERY_CHAT);
    }

    /** The copy for one chat of one account. */
    public static File chatFile(Context context, String account, String id) {
        return file(context, key(account, id));
    }

    static File file(Context context, String key) {
        if (key.isEmpty()) return new File(context.getFilesDir(), NAME);
        StringBuilder name = new StringBuilder(NAME).append('-');
        for (int at = 0; at < key.length(); at++) {
            char c = key.charAt(at);
            boolean plain = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
            name.append(c == '\t' ? '-' : plain ? c : '_');
        }
        return new File(context.getFilesDir(), name.toString());
    }

    static String key(String account, String id) {
        return account + "\t" + id;
    }

    private static boolean empty(@Nullable String text) {
        return text == null || text.isEmpty();
    }

    /** The chats given a picture of their own, parsed again only when the text changed. */
    private static List<ChatList.Row> rows() {
        String raw = Settings.CHAT_BACKGROUND_CHATS.get();
        Parsed kept = parsed;
        if (kept == null || !kept.raw.equals(raw)) {
            kept = new Parsed(raw, Collections.unmodifiableList(ChatList.parse(raw)));
            parsed = kept;
        }
        return kept.rows;
    }

    /** Whether chat [id] of [account] has a picture of its own. Never for an account or chat that isn't known. */
    public static boolean hasOwn(@Nullable String account, @Nullable String id) {
        if (empty(account) || empty(id)) return false;
        for (ChatList.Row row : rows()) {
            if (account.equals(row.account) && id.equals(row.id)) return true;
        }
        return false;
    }

    /** The chats of [account] with a picture of their own, oldest first. */
    public static List<ChatLocks.Chat> chats(@Nullable String account) {
        return ChatList.shown(rows(), account);
    }

    /** Puts chat [id] of [account] on the list of chats with their own picture, under [name]. False when it didn't save. */
    public static boolean give(String account, String id, @Nullable String name) {
        return Settings.CHAT_BACKGROUND_CHATS.save(ChatList.format(ChatList.added(rows(), account, id, name)));
    }

    /** Takes chat [id] of [account] off that list. False when it didn't save. */
    public static boolean takeBack(String account, String id) {
        return Settings.CHAT_BACKGROUND_CHATS.save(ChatList.format(ChatList.removed(rows(), account, id)));
    }

    /** The last chat that was on screen, signed in to [account], whether or not it has a picture, or null. */
    @Nullable
    public static ChatLocks.Chat lastChat(@Nullable String account) {
        return ChatLocks.lastOpenedUnless(account, (owner, id) -> false);
    }

    /** The largest box of a [width] by [height] picture's shape that covers [bounds], on its middle. */
    static Rect crop(Rect bounds, int width, int height) {
        if (width <= 0 || height <= 0 || bounds.isEmpty()) return new Rect(bounds);
        float scale = Math.max(bounds.width() / (float) width, bounds.height() / (float) height);
        int w = Math.round(width * scale);
        int h = Math.round(height * scale);
        int left = bounds.left + (bounds.width() - w) / 2;
        int top = bounds.top + (bounds.height() - h) / 2;
        return new Rect(left, top, left + w, top + h);
    }

    /** Whether the copy [file] is a video, by its first bytes. Anything else is read as a picture. */
    static boolean isVideo(File file) {
        byte[] head = new byte[12];
        int count = 0;
        try (InputStream input = new FileInputStream(file)) {
            while (count < head.length) {
                int read = input.read(head, count, head.length - count);
                if (read < 0) break;
                count += read;
            }
        } catch (IOException failure) {
            return false;
        }
        return looksLikeVideo(head, count);
    }

    /**
     * Whether a file starting with [count] bytes of [head] is a video: an MP4, MOV or 3GP (an ISO media file,
     * "ftyp" at its fifth byte) whose brand isn't one of HEIF's or AVIF's pictures, or a WebM or MKV.
     */
    public static boolean looksLikeVideo(byte[] head, int count) {
        if (count >= 4 && (head[0] & 0xff) == 0x1a && (head[1] & 0xff) == 0x45 && (head[2] & 0xff) == 0xdf
                && (head[3] & 0xff) == 0xa3) return true;
        if (count < 12 || head[4] != 'f' || head[5] != 't' || head[6] != 'y' || head[7] != 'p') return false;
        String brand = new String(head, 8, 4, StandardCharsets.US_ASCII);
        switch (brand) {
            case "heic": case "heix": case "heim": case "heis": case "hevc": case "hevx":
            case "mif1": case "msf1": case "avif": case "avis":
                return false;
            default:
                return true;
        }
    }

    /**
     * Copies a picked video from [input] to [target] in chunks and closes [input], the way
     * {@link LikePicture#keepAsItCame} keeps a picture: at most {@link #MAX_VIDEO_BYTES}, and only when Android
     * reads a first frame from it. It's written beside [target] first, [choice] saves, then one rename puts it
     * in place, so a refused file, a name that won't save and a copy that can't move in all leave [target] and
     * the name as they were. Reading stops one chunk past the limit, so a stream that never ends is turned down too.
     */
    public static void keepVideo(@Nullable InputStream input, File target, HeaderPicture.Choice choice)
            throws HeaderPicture.Refused {
        if (input == null) throw new HeaderPicture.Refused(HeaderPicture.Refusal.UNREADABLE, "No stream to read");
        File partial = new File(target.getParentFile(), target.getName() + ".part");
        boolean kept = false;
        try {
            long total = 0;
            try (FileOutputStream output = new FileOutputStream(partial)) {
                byte[] buffer = new byte[64 * 1024];
                while (true) {
                    int count;
                    try {
                        count = input.read(buffer);
                    } catch (IOException | RuntimeException error) {
                        throw new HeaderPicture.Refused(HeaderPicture.Refusal.UNREADABLE, error.getClass().getSimpleName());
                    }
                    if (count == -1) break;
                    total += count;
                    if (total > MAX_VIDEO_BYTES) {
                        throw new HeaderPicture.Refused(HeaderPicture.Refusal.TOO_LARGE, "Larger than " + MAX_VIDEO_BYTES + " bytes");
                    }
                    output.write(buffer, 0, count);
                }
            } catch (IOException error) {
                // The class only: a message can carry a path.
                throw new HeaderPicture.Refused(HeaderPicture.Refusal.NOT_SAVED, error.getClass().getSimpleName());
            }
            if (total == 0 || !isVideo(partial)) {
                throw new HeaderPicture.Refused(HeaderPicture.Refusal.NOT_A_PICTURE, "Not a video");
            }
            Facts facts;
            try {
                facts = Video.facts(partial);
            } catch (IOException | RuntimeException error) {
                facts = null;
            }
            if (facts == null) throw new HeaderPicture.Refused(HeaderPicture.Refusal.NOT_A_PICTURE, "No first frame");
            facts.still.recycle();
            boolean saved;
            try {
                saved = choice.save();
            } catch (RuntimeException failure) {
                saved = false;
            }
            if (!saved) throw new HeaderPicture.Refused(HeaderPicture.Refusal.NOT_SAVED, "The video's name couldn't be saved");
            try {
                Files.move(partial.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException | RuntimeException failure) {
                try {
                    choice.undo();
                } catch (RuntimeException ignored) {
                    // The name stays the new one, and the copy the old one. Picking again mends it.
                }
                throw new HeaderPicture.Refused(HeaderPicture.Refusal.NOT_SAVED, failure.getClass().getSimpleName());
            }
            kept = true;
        } finally {
            try {
                input.close();
            } catch (IOException | RuntimeException ignored) {
                // Every byte wanted was read, or the copy was already turned down.
            }
            // A leftover that won't go is written over by the next pick.
            if (!kept) partial.delete();
        }
    }

    /** What a video's copy gives before it plays: its first frame upright, and how its player's frames stand. */
    static final class Facts {
        final Bitmap still;
        /** Degrees the player's frames turn clockwise to stand upright. */
        final int rotation;
        /** The size the player's frames come in, before they turn. */
        final int width;
        final int height;

        Facts(Bitmap still, int rotation, int width, int height) {
            this.still = still;
            this.rotation = rotation;
            this.width = width;
            this.height = height;
        }
    }

    /** One video playing for {@link Video}: let go with {@link #release}. */
    interface Playback {
        void release();
    }

    /** Starts a video's copy playing for a {@link Video}, muted and looped, or throws when it can't. Swapped in tests. */
    interface Player {
        Playback play(File file, Video video) throws Exception;
    }

    static final Player PLATFORM = (file, video) -> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw new IOException("Android 10 or newer plays a video here");
        return new Platform(file, video);
    };
    static volatile Player player = PLATFORM;

    /**
     * Sets [media] up to play [path] the way a chat background plays: muted, looped, as a movie. Nothing here
     * or after asks for audio focus, so whatever else plays keeps playing.
     */
    static void configure(MediaPlayer media, String path) throws IOException {
        media.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
        media.setVolume(0f, 0f);
        media.setLooping(true);
        media.setDataSource(path);
    }

    /**
     * The phone's player: a MediaPlayer drawing into an ImageReader, whose frames become bitmaps over the
     * frame's own memory with no copy. The frame drawn and the one before stay open, since the renderer may
     * still be reading the older one. Main thread.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    static final class Platform implements Playback, ImageReader.OnImageAvailableListener {
        private final Video video;
        private final MediaPlayer media;
        private final ImageReader reader;
        @Nullable private Image drawn;
        @Nullable private Image before;
        private boolean released;
        private boolean showing;

        Platform(File file, Video video) throws IOException {
            this.video = video;
            reader = ImageReader.newInstance(Math.max(1, video.frameWidth), Math.max(1, video.frameHeight),
                    ImageFormat.PRIVATE, 4, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE);
            MediaPlayer made;
            try {
                made = new MediaPlayer();
            } catch (RuntimeException failure) {
                reader.close();
                throw failure;
            }
            media = made;
            try {
                reader.setOnImageAvailableListener(this, new Handler(Looper.getMainLooper()));
                configure(media, file.getPath());
                media.setSurface(reader.getSurface());
                media.setOnPreparedListener(prepared -> {
                    if (!released) prepared.start();
                });
                media.setOnErrorListener((failed, what, extra) -> {
                    Logger.printInfo(() -> "Chat background: the video's player stopped (" + what + ", " + extra + ")");
                    video.failed(this);
                    return true;
                });
                media.prepareAsync();
            } catch (IOException | RuntimeException failure) {
                release();
                throw failure;
            }
        }

        @Override
        public void onImageAvailable(ImageReader source) {
            Image image;
            try {
                image = source.acquireLatestImage();
            } catch (RuntimeException failure) {
                return;
            }
            if (image == null) return;
            if (released) {
                image.close();
                return;
            }
            Bitmap frame = null;
            String why = "no buffer";
            try {
                HardwareBuffer buffer = image.getHardwareBuffer();
                if (buffer != null) {
                    frame = Bitmap.wrapHardwareBuffer(buffer, null);
                    buffer.close();
                }
            } catch (RuntimeException failure) {
                why = failure.getClass().getSimpleName();
            }
            if (frame == null) {
                image.close();
                String reason = why;
                Logger.printInfo(() -> "Chat background: the video's frames can't be drawn here (" + reason
                        + "), so its first frame shows");
                video.failed(this);
                return;
            }
            Rect crop = image.getCropRect();
            if (before != null) before.close();
            before = drawn;
            drawn = image;
            if (!showing) {
                showing = true;
                Logger.printInfo(() -> "Chat background: the video's frames are showing behind the messages");
            }
            video.showFrame(this, frame, crop);
        }

        @Override
        public void release() {
            if (released) return;
            released = true;
            try {
                media.release();
            } catch (RuntimeException ignored) {
                // Going anyway.
            }
            reader.setOnImageAvailableListener(null, null);
            if (drawn != null) drawn.close();
            if (before != null) before.close();
            drawn = null;
            before = null;
            reader.close();
        }
    }

    /**
     * A chat background video: its first frame until frames come, then the player's latest frame, turned
     * upright and filling its bounds. Playing it ({@link #start}) starts a player and stops any other video's
     * first, so one player plays at a time; {@link #stop} lets it go. A player that fails is let go and the first
     * frame stays. A frame over the player's memory draws only on a hardware canvas; anything else gets the still.
     */
    static final class Video extends Drawable implements Animatable {
        /** The one video playing now. Main thread only. */
        @Nullable private static Video playing;

        final File file;
        final Bitmap still;
        final int rotation;
        final int frameWidth;
        final int frameHeight;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        @Nullable private Playback playback;
        @Nullable private Bitmap frame;
        @Nullable private Rect frameCrop;

        Video(File file, Facts facts) {
            this.file = file;
            this.still = facts.still;
            this.rotation = facts.rotation;
            this.frameWidth = facts.width;
            this.frameHeight = facts.height;
        }

        /** The video in [copy] with its first frame read, or a throw when it gives none. Off the main thread. */
        static Video read(File copy) throws IOException {
            if (copy.length() > MAX_VIDEO_BYTES) throw new IOException("Larger than " + MAX_VIDEO_BYTES + " bytes");
            Facts facts = facts(copy);
            if (facts == null) throw new IOException("No first frame");
            return new Video(copy, facts);
        }

        /** [copy]'s first frame, at most {@link #DECODE_PX} on its longer side, and its frames' turn and size, or null. */
        @Nullable
        static Facts facts(File copy) throws IOException {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(copy.getPath());
                if (!"yes".equals(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO))) return null;
                int width = number(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                int height = number(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                int rotation = ((number(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)) % 360) + 360) % 360;
                boolean turned = rotation % 180 != 0;
                int upright = turned ? height : width;
                int tall = turned ? width : height;
                Bitmap still;
                if (Math.max(upright, tall) > DECODE_PX) {
                    float scale = DECODE_PX / (float) Math.max(upright, tall);
                    still = retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            Math.max(1, Math.round(upright * scale)), Math.max(1, Math.round(tall * scale)));
                } else {
                    still = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                }
                if (still == null || still.getWidth() == 0 || still.getHeight() == 0) return null;
                if (width <= 0 || height <= 0) {
                    width = turned ? still.getHeight() : still.getWidth();
                    height = turned ? still.getWidth() : still.getHeight();
                }
                return new Facts(still, rotation, width, height);
            } catch (RuntimeException failure) {
                throw new IOException(failure.getClass().getSimpleName());
            } finally {
                try {
                    retriever.release();
                } catch (IOException | RuntimeException ignored) {
                    // Read already.
                }
            }
        }

        private static int number(@Nullable String text) {
            if (text == null) return 0;
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException failure) {
                return 0;
            }
        }

        @Override
        public void start() {
            if (playback != null) return;
            Video other = playing;
            if (other != null && other != this) other.stop();
            playing = this;
            try {
                playback = player.play(file, this);
                Logger.printInfo(() -> "Chat background: a video plays behind the messages, muted");
            } catch (Throwable failure) {
                playback = null;
                playing = null;
                Logger.printInfo(() -> "Chat background: the video won't play (" + failure.getClass().getSimpleName()
                        + "), so its first frame shows");
            }
        }

        @Override
        public void stop() {
            Playback was = playback;
            playback = null;
            frame = null;
            frameCrop = null;
            if (playing == this) playing = null;
            if (was != null) {
                try {
                    was.release();
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.GLASS_CHAT, HOOK, failure);
                }
            }
            invalidateSelf();
        }

        @Override
        public boolean isRunning() {
            return playback != null;
        }

        /**
         * [from]'s newest frame and the part of it that's picture ([crop], null for all of it), drawn from the next
         * draw, unless [from] has been let go since. Main thread.
         */
        void showFrame(Playback from, Bitmap next, @Nullable Rect crop) {
            if (playback != from) return;
            frame = next;
            frameCrop = crop == null || crop.isEmpty() ? null : crop;
            invalidateSelf();
        }

        /** Whether a player's frame is what draws now, rather than the first frame. */
        boolean showsFrame() {
            return frame != null;
        }

        /** [from] failed: it's let go, and the first frame shows as a still. Main thread. */
        void failed(Playback from) {
            if (playback == from) stop();
            else from.release();
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;
            Bitmap shown = frame;
            if (shown != null && (canvas.isHardwareAccelerated() || shown.getConfig() != Bitmap.Config.HARDWARE)) {
                int saved = canvas.save();
                try {
                    canvas.translate(bounds.exactCenterX(), bounds.exactCenterY());
                    canvas.rotate(rotation);
                    boolean turned = rotation % 180 != 0;
                    float width = turned ? bounds.height() : bounds.width();
                    float height = turned ? bounds.width() : bounds.height();
                    canvas.drawBitmap(shown, frameCrop, new RectF(-width / 2, -height / 2, width / 2, height / 2), paint);
                } finally {
                    canvas.restoreToCount(saved);
                }
                return;
            }
            canvas.drawBitmap(still, null, bounds, paint);
        }

        @Override public int getIntrinsicWidth() {
            return still.getWidth();
        }

        @Override public int getIntrinsicHeight() {
            return still.getHeight();
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.OPAQUE;
        }

        /** Stops whatever plays and puts the phone's player back, for a test. */
        static void resetForTests() {
            Video now = playing;
            if (now != null) now.stop();
            playing = null;
            player = PLATFORM;
        }
    }

    /** [picture] stands in for the decoded copy of [key]. */
    static void showForTests(String key, @Nullable Drawable picture) {
        synchronized (lock) {
            shown = picture == null ? null : new Shown(key, picture);
        }
    }

    static void resetForTests() {
        forget();
        changed();
        Video.resetForTests();
        synchronized (lock) {
            reading = null;
        }
        waiting = new WeakReference<>(null);
        parsed = null;
    }

    /**
     * The list's background while it shows the picture: the background it had, the picture covering its
     * bounds from the middle, then the veil. A GIF's frames come through as this drawable's own.
     */
    static final class Cover extends Drawable implements Drawable.Callback {
        final Drawable picture;
        @Nullable final Drawable under;
        final int veil;
        private final Paint paint = new Paint();

        Cover(Drawable picture, @Nullable Drawable under, int veil) {
            this.picture = picture;
            this.under = under;
            this.veil = veil;
            paint.setColor(veil);
            picture.setCallback(this);
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;
            if (under != null) {
                under.setBounds(bounds);
                under.draw(canvas);
            }
            int saved = canvas.save();
            try {
                canvas.clipRect(bounds);
                picture.setBounds(crop(bounds, picture.getIntrinsicWidth(), picture.getIntrinsicHeight()));
                picture.draw(canvas);
            } finally {
                canvas.restoreToCount(saved);
            }
            if (Color.alpha(veil) != 0) canvas.drawRect(bounds, paint);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override public void invalidateDrawable(@NonNull Drawable who) {
            invalidateSelf();
        }

        @Override public void scheduleDrawable(@NonNull Drawable who, @NonNull Runnable what, long when) {
            scheduleSelf(what, when);
        }

        @Override public void unscheduleDrawable(@NonNull Drawable who, @NonNull Runnable what) {
            unscheduleSelf(what);
        }
    }
}
