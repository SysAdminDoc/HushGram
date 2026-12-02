/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.feed.LikePicture;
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
 * by ({@link GlassChat#MESSAGE_LIST}, near {@link GlassChat#CHAT}) and gives the list a background of ours,
 * {@link Cover}: whatever background the list had, then the picture filling the list's bounds from its middle
 * (cropped, never stretched), then a light veil in the chat's own light or dark, so the messages and the times
 * under them stay readable. A background stays put while the messages scroll over it, and the glass of
 * Glass in chats blurs it like anything else under the top bar and the message bar. A GIF plays while the chat
 * shows and stops when it goes.
 *
 * <p>The files are picked in HushGram's settings and kept as they came in Instagram's files, at most
 * {@link #MAX_MEGABYTES}, the way the heart picture is: nothing is uploaded or fetched. Which chat is on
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
        int messages = GlassChat.id(activity, GlassChat.MESSAGE_LIST);
        if (chat == 0 || messages == 0) return null;
        View root = activity.findViewById(chat);
        if (root == null || !root.isShown()) return null;
        View found = GlassChat.nearest(root, messages);
        return found != null && found.isShown() ? found : null;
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
                decoded = LikePicture.decode(copy, DECODE_PX);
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

    /** [picture] stands in for the decoded copy of [key]. */
    static void showForTests(String key, @Nullable Drawable picture) {
        synchronized (lock) {
            shown = picture == null ? null : new Shown(key, picture);
        }
    }

    static void resetForTests() {
        forget();
        changed();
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
