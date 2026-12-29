/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.net.Uri;
import android.util.Base64;
import android.view.View;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Pattern;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Keyboard GIFs and stickers in chats (#643): a moving GIF picked in the keyboard goes into the chat
 * as Instagram's own GIF message, the kind its GIF picker sends, which plays in the chat without a tap.
 *
 * <p>Instagram sends a GIF message by its provider's id, not its file: the server fetches the GIF
 * itself. Gboard and other keyboards hand the GIF's web address with the file
 * ({@code InputContentInfo.getLinkUri()}), and the id is in it: a Tenor address
 * ({@code media.tenor.com/<key>/<name>.gif}) carries a 16 letter key whose first eight bytes are the
 * Tenor post id, which Instagram names {@code tenor:<id>}; a Giphy address
 * ({@code media.giphy.com/media/<id>/giphy.gif}) carries Giphy's id, which Instagram uses as it is.
 * See {@link #idOf}.
 *
 * <p>Each chat screen makes one object that sends the GIFs and stickers its picker hands it. The patch
 * hands each one to {@link #sender} as it's made, and writes {@link #chatView} and
 * {@link #sendAnimated} so the extension can find the one whose chat holds the message box and send
 * through it, with the same source names the picker gives. That sends to the chat on screen by
 * Instagram's own sending, and HushGram makes no request of its own.
 *
 * <p>Without an id, or for a sticker, the picture goes into the same chat as a short video through
 * that sender's video send, the one Instagram's gallery uses ({@link #video}): the patch writes
 * {@link #clipOf}, which has Instagram describe the video file the way its gallery does, and
 * {@link #sendVideo}, which hands that to the send with a fresh client context.
 *
 * <p>Without exactly one sender whose chat is on screen holding the box, or on a build the patch
 * couldn't fit, the picture goes on to Instagram's send screen, as before ({@link KeyboardMedia}).
 */
public final class KeyboardGifMessage {
    static final String COUNT_SENT = "keyboard GIFs sent as GIF messages";
    static final String COUNT_VIDEOS_SENT = "keyboard GIFs and stickers sent as videos";
    static final String COUNT_SENDERS = "chat GIF senders seen";

    /** The most senders kept; each chat screen makes one, and only the open chat's is ever used. */
    static final int KEPT = 8;

    /** A Tenor media key: eight bytes of post id, then four of format, in URL-safe Base64. */
    private static final Pattern TENOR_KEY = Pattern.compile("[A-Za-z0-9_-]{16}");
    private static final Pattern GIPHY_ID = Pattern.compile("[A-Za-z0-9]{6,40}");

    private static final List<WeakReference<Object>> senders = new ArrayList<>();
    private static final Random random = new Random();

    /** The chat view of a sender's screen while it's showing, or null. Tests stand in. */
    interface Views {
        @Nullable
        View of(Object sender);
    }

    static volatile Views views = KeyboardGifMessage::chatView;

    /** Sends a GIF through a sender. Tests stand in. */
    interface Sends {
        boolean send(Object sender, String id, String url, int width, int height, String clientContext);
    }

    static volatile Sends sends = KeyboardGifMessage::sendAnimated;

    /** Has Instagram describe a video file for a sender's chat. Tests stand in. */
    interface Clips {
        @Nullable
        Object of(Object sender, String path, int lengthMs);
    }

    static volatile Clips clips = KeyboardGifMessage::clipOf;

    /** Sends a described video through a sender. Tests stand in. */
    interface Videos {
        boolean send(Object sender, Object clip, String path, String clientContext);
    }

    static volatile Videos videos = KeyboardGifMessage::sendVideo;

    private KeyboardGifMessage() {
    }

    /** Injected right after a chat screen makes the object its GIF and sticker picker sends through. Never throws. */
    public static void sender(@Nullable Object sender) {
        try {
            if (sender == null) return;
            synchronized (senders) {
                prune();
                if (senders.size() >= KEPT) senders.remove(0);
                senders.add(new WeakReference<>(sender));
            }
            HookStatus.counted(FamilyNames.KEYBOARD_MEDIA, COUNT_SENDERS);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.KEYBOARD_MEDIA, KeyboardMedia.HOOK + " GIF sender", failure);
        }
    }

    /**
     * The view of [sender]'s chat screen while that screen is resumed, else null. The patch writes the
     * body, a read of the screen the sender holds; null here, unpatched, and on a build it couldn't fit.
     */
    @Nullable
    public static View chatView(Object sender) {
        return null;
    }

    /**
     * Sends a GIF message through [sender], Instagram's own GIF send for its chat: the provider [id],
     * the GIF's [url] and size for the message shown while it sends, and a fresh [clientContext]. The
     * patch writes the body; false here, unpatched, and on a build it couldn't fit. True once handed over.
     */
    public static boolean sendAnimated(Object sender, String id, String url, int width, int height, String clientContext) {
        return false;
    }

    /**
     * Instagram's description of the video file at [path], [lengthMs] long, the clip its gallery hands
     * its video send, read with [sender]'s account (it reads the file's size, turn and colors). Off the
     * main thread. The patch writes the body; null here, unpatched, and on a build it couldn't fit.
     */
    @Nullable
    public static Object clipOf(Object sender, String path, int lengthMs) {
        return null;
    }

    /**
     * Sends [clip], made by {@link #clipOf} of the file at [path], through [sender]'s video send for its
     * chat, as the gallery does: no reply, no caption, no upload made yet, and a fresh [clientContext].
     * The patch writes the body; false here, unpatched, and on a build it couldn't fit. True once handed over.
     */
    public static boolean sendVideo(Object sender, Object clip, String path, String clientContext) {
        return false;
    }

    /**
     * The one sender whose showing chat holds [box], to send a video through later, or null. On the
     * main thread. Never throws.
     */
    @Nullable
    static Object videoSenderFor(View box) {
        try {
            return senderFor(box);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.KEYBOARD_MEDIA, KeyboardMedia.HOOK + " video sender", failure);
            return null;
        }
    }

    /**
     * Sends the video [clip] of the file at [path] through [sender] while its chat is still the one on
     * screen holding [box]. On the main thread. False, so the picture goes to the send screen, when that
     * chat closed, the patch couldn't fit, or the send throws. Never throws.
     */
    static boolean video(View box, Object sender, Object clip, String path) {
        try {
            if (senderFor(box) != sender) {
                Logger.printDebug(() -> "Keyboard media: the chat closed before its video was ready");
                return false;
            }
            if (!videos.send(sender, clip, path, clientContext())) {
                Logger.printDebug(() -> "Keyboard media: the video message couldn't be handed over");
                return false;
            }
            HookStatus.counted(FamilyNames.KEYBOARD_MEDIA, COUNT_VIDEOS_SENT);
            Logger.printDebug(() -> "Keyboard media: sent a video message to the chat on screen");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.KEYBOARD_MEDIA, KeyboardMedia.HOOK + " video message", failure);
            return false;
        }
    }

    /**
     * The id Instagram's GIF message takes for the GIF at the keyboard's web address [link]: for Tenor
     * {@code tenor:} and the post id read from the media key, for Giphy the id in the path. Null for
     * any other address, an old Tenor address with no key, or none.
     */
    @Nullable
    static String idOf(@Nullable Uri link) {
        if (link == null) return null;
        String scheme = link.getScheme();
        if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) return null;
        String host = link.getHost();
        if (host == null) return null;
        host = host.toLowerCase(Locale.ROOT);
        List<String> path = link.getPathSegments();
        if (host.equals("tenor.com") || host.endsWith(".tenor.com") || host.endsWith(".tenor.co")) return tenorId(path);
        if (host.endsWith(".giphy.com")) return giphyId(path);
        return null;
    }

    /** {@code tenor:} and the post id from a media path, {@code <key>/<name>} or {@code m/<key>/<name>}. */
    @Nullable
    private static String tenorId(List<String> path) {
        int at = path.size() == 3 && path.get(0).equals("m") ? 1 : path.size() == 2 ? 0 : -1;
        if (at < 0 || !TENOR_KEY.matcher(path.get(at)).matches()) return null;
        byte[] key = Base64.decode(path.get(at), Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
        if (key.length != 12) return null;
        long post = 0;
        for (int i = 0; i < 8; i++) post = (post << 8) | (key[i] & 0xFF);
        return post == 0 ? null : "tenor:" + Long.toUnsignedString(post);
    }

    /**
     * Giphy's id from a media path: {@code media/<id>/<file>}, {@code media/v1.<token>/<id>/<file>},
     * or i.giphy.com's {@code <id>.gif}.
     */
    @Nullable
    private static String giphyId(List<String> path) {
        String id = null;
        if (path.size() == 3 && path.get(0).equals("media")) id = path.get(1);
        else if (path.size() == 4 && path.get(0).equals("media") && path.get(1).startsWith("v1.")) id = path.get(2);
        else if (path.size() == 1 && path.get(0).endsWith(".gif")) id = path.get(0).substring(0, path.get(0).length() - 4);
        return id != null && GIPHY_ID.matcher(id).matches() ? id : null;
    }

    /**
     * Sends the GIF [id] at [url], [width] by [height], to the chat whose screen holds [box], through
     * Instagram's own GIF send. On the main thread. False, so the GIF goes on as a video, when no one
     * showing chat holds the box, the patch couldn't fit, or the send throws. Never throws.
     */
    static boolean send(View box, String id, String url, int width, int height) {
        try {
            Object sender = senderFor(box);
            if (sender == null) {
                Logger.printDebug(() -> "Keyboard media: no chat on screen to send the GIF message through");
                return false;
            }
            if (!sends.send(sender, id, url, width, height, clientContext())) {
                Logger.printDebug(() -> "Keyboard media: the GIF message couldn't be handed over");
                return false;
            }
            HookStatus.counted(FamilyNames.KEYBOARD_MEDIA, COUNT_SENT);
            Logger.printDebug(() -> "Keyboard media: sent a " + (id.startsWith("tenor:") ? "Tenor" : "Giphy") + " GIF message");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.KEYBOARD_MEDIA, KeyboardMedia.HOOK + " GIF message", failure);
            return false;
        }
    }

    /** The one sender whose showing chat holds [box], or null for none or more than one. */
    @Nullable
    static Object senderFor(View box) {
        List<Object> live = new ArrayList<>();
        synchronized (senders) {
            prune();
            for (WeakReference<Object> held : senders) {
                Object sender = held.get();
                if (sender != null) live.add(sender);
            }
        }
        Object found = null;
        for (Object sender : live) {
            View chat = views.of(sender);
            if (chat == null || !within(box, chat)) continue;
            if (found != null && found != sender) return null;
            found = sender;
        }
        return found;
    }

    /** Whether [view] is [root] or sits inside it. */
    private static boolean within(View view, View root) {
        for (Object at = view; at instanceof View; at = ((View) at).getParent()) {
            if (at == root) return true;
        }
        return false;
    }

    /** A message's client context the way Instagram makes one: the time in its high bits, random low bits, never negative. */
    static String clientContext() {
        long low;
        synchronized (random) {
            low = random.nextInt() & 0x3FFFFF;
        }
        return String.valueOf(((System.currentTimeMillis() << 22) | low) & Long.MAX_VALUE);
    }

    private static void prune() {
        for (Iterator<WeakReference<Object>> it = senders.iterator(); it.hasNext(); ) {
            if (it.next().get() == null) it.remove();
        }
    }

    static void resetForTests() {
        synchronized (senders) {
            senders.clear();
        }
        views = KeyboardGifMessage::chatView;
        sends = KeyboardGifMessage::sendAnimated;
        clips = KeyboardGifMessage::clipOf;
        videos = KeyboardGifMessage::sendVideo;
    }
}
