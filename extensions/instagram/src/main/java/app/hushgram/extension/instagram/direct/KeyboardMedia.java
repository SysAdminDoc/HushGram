/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.os.Bundle;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.InputContentInfo;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Supplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.ResourceIdCache;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the Keyboard GIFs and stickers in chats patch (#643): a GIF or sticker picked in the
 * keyboard (Gboard, SwiftKey, Samsung Keyboard) while writing in a chat goes to that chat.
 *
 * <p>A keyboard hands a picture only to a text field whose EditorInfo lists the kinds of picture it
 * takes. Instagram's message box lists none, so keyboards say it can't take images. The patch hands
 * the field, the EditorInfo and the InputConnection its onCreateInputConnection made to
 * {@link #connection} right before they go to the keyboard. While the switch is on, for a chat's
 * message box alone ({@link #MESSAGE_BOX}), the info lists GIF, PNG and WebP pictures and the
 * connection comes back wrapped, so a picture the keyboard commits is taken here instead of refused.
 *
 * <p>A picture taken is checked by its first bytes, read through the keyboard's content address with
 * the read permission the keyboard grants for it, to really be a GIF, PNG or WebP. Then Instagram's
 * own screen for media shared into a chat from another app opens with that same address, naming the
 * chat on screen when Lock messages read its id, so that screen only asks whether to send it there.
 * Without the id it lets you pick the chat. That screen copies the picture in through the address, so
 * the keyboard's permission is held for {@link #HOLD_MS} and released after. It never takes a file
 * Instagram owns (its copy refuses one, "Attempted to retrieve internal file", and the screen spins
 * with nothing to send), which is why the picture goes in as the keyboard's own file and not a copy
 * of ours (#643). It also turns away an address without a share pass Instagram issued for it in the
 * last ten minutes, unless the address is another app's it may read, so Instagram issues one first
 * ({@link #issueMediaToken}), as its own QR code share does. Nothing offered there is sent until you
 * tap Send, through Instagram's own sending, and HushGram makes no request of its own.
 *
 * <p>A GIF the keyboard gives a Tenor or Giphy web address for goes straight into the chat holding the
 * box as Instagram's own GIF message, the kind its GIF picker sends, which plays in the chat
 * ({@link KeyboardGifMessage}); no send screen opens. Anything else (Samsung Keyboard hands its GIFs
 * and stickers over with no address at all, #643) goes straight into that chat as a short video:
 * Instagram sends a shared GIF as a still photo and plays only video in a chat, so the picture is made
 * into an MP4 in Instagram's cache ({@link KeyboardGifVideo#makeFile}), a GIF's frames or a still
 * picture held for three seconds, and handed to the chat's own video send, the one its gallery uses.
 *
 * <p>Only when that can't happen (no chat on screen holding the box, no video made, a build the patch
 * couldn't fit, or a send that doesn't go, each logged) does the picture go to the send screen as
 * before: an animated GIF as an MP4 in a pending MediaStore item no gallery shows, deleted once the
 * screen has had {@link #HOLD_MS} with it, which opens the screen's chat picker since its sheet for a
 * named chat takes no video; a still GIF, a PNG or a WebP as it is, to the chat on screen.
 *
 * <p>Everything else stays Instagram's: other text fields, the keyboard's text, and pictures of other
 * kinds, which go on to Instagram's own connection. Anything thrown leaves the box as Instagram made
 * it, and a picture that couldn't be read or offered is said with a toast.
 */
public final class KeyboardMedia {
    static final String HOOK = "keyboard media";
    static final String COUNT_BOXES = "message boxes offered GIFs and stickers";
    static final String COUNT_TAKEN = "keyboard GIFs and stickers taken";
    static final String COUNT_OPENED = "send screens opened";
    static final String COUNT_REFUSED = "keyboard pictures refused";
    static final String COUNT_VIDEOS = "keyboard GIFs offered as videos";

    /** A chat's message box, the field Fit the message box knows too. */
    static final String MESSAGE_BOX = "row_thread_composer_edittext";

    static final String GIF = "image/gif";
    static final String PNG = "image/png";
    static final String WEBP = "image/webp";
    /** The kinds of picture the message box tells the keyboard it takes. */
    static final List<String> TYPES = Arrays.asList(GIF, PNG, WEBP);

    /** Instagram's screen for media shared into a chat from another app. */
    static final String SEND_SCREEN = "com.instagram.direct.share.handler.DirectExternalMediaShareActivity";
    /** The extra Android's sharing shortcuts name a chat with (Intent.EXTRA_SHORTCUT_ID), which that screen reads. */
    static final String CHAT_EXTRA = "android.intent.extra.shortcut.ID";
    /**
     * How long the keyboard's read permission is held once the send screen opens, the life of
     * Instagram's share pass, so the screen can copy the picture in. Released when it's up.
     */
    static final long HOLD_MS = 10L * 60 * 1000;

    private static final ResourceIdCache ids = new ResourceIdCache();

    /** Starts [intent] from [context]. Tests stand in to see what went. */
    interface Starter {
        void start(Context context, Intent intent);
    }

    static volatile Starter starter = Context::startActivity;

    /** The id of the chat on screen, as Lock messages read it, or null. Tests stand in. */
    static volatile Supplier<String> chat = ChatLocks::current;

    /** Has Instagram issue its share pass for the picture's address on the send screen's intent. Tests stand in. */
    static volatile BiPredicate<Intent, Uri> pass = KeyboardMedia::issueMediaToken;

    /** Makes an animated GIF into a video Instagram plays in the chat. Tests stand in. */
    interface VideoMaker {
        /** The video's address, or null to offer the GIF as it is. Off the main thread. */
        @Nullable
        Uri make(Context context, Uri gif);
    }

    static volatile VideoMaker video = KeyboardGifVideo::make;

    /** Makes a picture into a video file in Instagram's cache for the chat's video send. Tests stand in. */
    interface VideoFileMaker {
        /** The video made, or null when none could be. Off the main thread. */
        @Nullable
        KeyboardGifVideo.Made make(Context context, Uri picture);
    }

    static volatile VideoFileMaker videoFile = KeyboardGifVideo::makeFile;

    private KeyboardMedia() {
    }

    /**
     * Has Instagram issue its share pass for [address] on [send]: a random token it keeps with the
     * address and the time, put on the intent as an extra, which its send screen asks of an address
     * before taking it. True once issued. The patch writes the body, a call to Instagram's issuer;
     * false here, unpatched, and on a build the patch couldn't fit.
     */
    public static boolean issueMediaToken(Intent send, Uri address) {
        return false;
    }

    /** Whether the switch is on, HushGram isn't paused and the settings are read. */
    static boolean wanted() {
        return Utils.settingsReady() && Settings.KEYBOARD_MEDIA.get();
    }

    /**
     * Injected right before the message box's onCreateInputConnection returns, with the field, the
     * EditorInfo it filled in and the connection it made. Answers the connection to give the keyboard:
     * Instagram's own, or for a chat's message box while the switch is on, one that takes the
     * keyboard's GIFs and stickers. Never throws.
     */
    public static InputConnection connection(@Nullable Object field, @Nullable EditorInfo info,
                                             @Nullable InputConnection connection) {
        try {
            if (connection == null || info == null || !(field instanceof TextView) || !wanted()) return connection;
            TextView box = (TextView) field;
            if (!isMessageBox(box)) return connection;
            Taker taker = new Taker(connection, box);
            info.contentMimeTypes = withOurTypes(info.contentMimeTypes);
            HookStatus.invoked(FamilyNames.KEYBOARD_MEDIA);
            HookStatus.counted(FamilyNames.KEYBOARD_MEDIA, COUNT_BOXES);
            return taker;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.KEYBOARD_MEDIA, HOOK, failure);
            return connection;
        }
    }

    /** Whether [box] is a chat's message box, by its id. */
    static boolean isMessageBox(TextView box) {
        Context context = box.getContext();
        int id = ids.resolve(context.getResources(), Utils.resourcePackage(context), MESSAGE_BOX, false);
        if (id == 0) {
            HookStatus.missingViewId(FamilyNames.KEYBOARD_MEDIA, MESSAGE_BOX);
            return false;
        }
        HookStatus.recoveredViewId(FamilyNames.KEYBOARD_MEDIA, MESSAGE_BOX);
        return box.getId() == id;
    }

    /** [types] with {@link #TYPES} added to the end, each once. */
    static String[] withOurTypes(@Nullable String[] types) {
        List<String> all = new ArrayList<>();
        if (types != null) all.addAll(Arrays.asList(types));
        for (String type : TYPES) if (!all.contains(type)) all.add(type);
        return all.toArray(new String[0]);
    }

    /** The first of {@link #TYPES} [description] offers, or null when it offers none of them. */
    @Nullable
    static String typeOf(@Nullable ClipDescription description) {
        if (description == null) return null;
        for (String type : TYPES) if (description.hasMimeType(type)) return type;
        return null;
    }

    /** The connection a chat's message box gives the keyboard while the switch is on. */
    static final class Taker extends InputConnectionWrapper {
        private final WeakReference<TextView> box;

        Taker(InputConnection target, TextView box) {
            super(target, false);
            this.box = new WeakReference<>(box);
        }

        @Override
        public boolean commitContent(InputContentInfo content, int flags, Bundle opts) {
            try {
                TextView field = box.get();
                if (field == null || content == null || typeOf(content.getDescription()) == null || !wanted()) {
                    return super.commitContent(content, flags, opts);
                }
                return take(field, content, flags);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.KEYBOARD_MEDIA, HOOK, failure);
                return false;
            }
        }
    }

    /**
     * Takes the keyboard's picture from [box]: checks its kind off the main thread, then sends a GIF
     * with a Tenor or Giphy address as Instagram's own GIF message to the chat holding the box
     * ({@link KeyboardGifMessage}). Anything else, or a GIF that can't go that way, goes on to
     * {@link #sendOrOffer}. False, with a toast, for an address that isn't another app's content.
     */
    static boolean take(TextView box, InputContentInfo content, int flags) {
        Context context = box.getContext();
        Uri address = content.getContentUri();
        if (address == null || !ContentResolver.SCHEME_CONTENT.equals(address.getScheme()) || ours(context, address)) {
            refuse(context);
            return false;
        }
        boolean granted = (flags & InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION) != 0;
        if (granted) content.requestPermission();
        String thread = chat.get();
        Uri link = content.getLinkUri();
        String id = KeyboardGifMessage.idOf(link);
        // The chat on screen now, while the keyboard hands the picture over, is the one it goes to.
        Object sender = KeyboardGifMessage.videoSenderFor(box);
        WeakReference<TextView> field = new WeakReference<>(box);
        boolean queued = Utils.runOnBackgroundThread(() -> {
            byte[] head = null;
            try {
                head = headAt(context, address);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.KEYBOARD_MEDIA, HOOK + " read", failure);
            }
            String kind = head == null ? null : kindOf(head, head.length);
            if (GIF.equals(kind) && id == null) {
                // Samsung Keyboard commits its Giphy GIFs with no link (#643), so they take the video route.
                Logger.printDebug(() -> "Keyboard media: a GIF came with "
                        + (link == null ? "no link" : "a link from " + link.getHost())
                        + ", from " + address.getAuthority() + " named " + address.getLastPathSegment());
            }
            int[] size = GIF.equals(kind) && id != null ? gifSize(head) : null;
            if (size == null) {
                sendOrOffer(context, content, address, granted, thread, kind, field, sender);
                return;
            }
            Utils.runOnMainThread(() -> {
                TextView now = field.get();
                if (now != null && KeyboardGifMessage.send(now, id, link.toString(), size[0], size[1])) {
                    if (granted) release(content);
                    return;
                }
                if (!Utils.runOnBackgroundThread(() -> sendOrOffer(context, content, address, granted, thread, kind, field, sender))) {
                    if (granted) release(content);
                    refuse(context);
                }
            });
        });
        if (!queued) {
            if (granted) release(content);
            refuse(context);
            return false;
        }
        HookStatus.counted(FamilyNames.KEYBOARD_MEDIA, COUNT_TAKEN);
        return true;
    }

    /**
     * Off the main thread: makes the picture of [kind] into a video in Instagram's cache and sends it
     * into the chat of [sender], the one on screen when the keyboard handed it over, through that chat's
     * own video send ({@link KeyboardGifMessage#video}). When no chat was on screen, no video could be
     * made, Instagram gave no clip of it, or the send doesn't go, the log says which and the picture goes
     * to {@link #offerFrom} instead, so a pick is never lost.
     */
    private static void sendOrOffer(Context context, InputContentInfo content, Uri address, boolean granted,
                                    @Nullable String thread, @Nullable String kind, WeakReference<TextView> field,
                                    @Nullable Object sender) {
        if (kind == null) {
            offerFrom(context, content, address, granted, thread, null);
            return;
        }
        if (sender == null) {
            Logger.printDebug(() -> "Keyboard media: no chat on screen to send the video through, so the send screen opens");
            offerFrom(context, content, address, granted, thread, kind);
            return;
        }
        KeyboardGifVideo.Made made = null;
        try {
            made = videoFile.make(context, address);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.KEYBOARD_MEDIA, HOOK + " read", failure);
        }
        if (made == null) {
            Logger.printDebug(() -> "Keyboard media: no video could be made of the " + kind + ", so the send screen opens");
            offerFrom(context, content, address, granted, thread, kind);
            return;
        }
        Object clip = null;
        try {
            clip = KeyboardGifMessage.clips.of(sender, made.file.getPath(), made.lengthMs);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.KEYBOARD_MEDIA, HOOK + " video clip", failure);
        }
        KeyboardGifVideo.Made video = made;
        if (clip == null) {
            Logger.printDebug(() -> "Keyboard media: Instagram gave no clip of the video, so the send screen opens");
            dropFile(video);
            offerFrom(context, content, address, granted, thread, kind);
            return;
        }
        Object described = clip;
        Utils.runOnMainThread(() -> {
            TextView now = field.get();
            if (now != null && KeyboardGifMessage.video(now, sender, described, video.file.getPath())) {
                if (granted) release(content);
                return;
            }
            Logger.printDebug(() -> "Keyboard media: the video didn't go to the chat, so the send screen opens");
            if (!Utils.runOnBackgroundThread(() -> {
                dropFile(video);
                offerFrom(context, content, address, granted, thread, kind);
            })) {
                if (granted) release(content);
                refuse(context);
            }
        });
    }

    /** Deletes a video made for the chat's send that went another way. */
    private static void dropFile(KeyboardGifVideo.Made video) {
        if (!video.file.delete() && video.file.exists()) {
            Logger.printDebug(() -> "Keyboard media: a video that wasn't sent stayed until the day's sweep");
        }
    }

    /**
     * Off the main thread: makes an animated GIF into a video, then offers the video, or else the
     * keyboard's address, on Instagram's send screen, holding what it offered while the screen
     * copies it in.
     */
    private static void offerFrom(Context context, InputContentInfo content, Uri address, boolean granted,
                                  @Nullable String thread, @Nullable String kind) {
        Uri made = null;
        try {
            if (GIF.equals(kind)) made = video.make(context, address);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.KEYBOARD_MEDIA, HOOK + " read", failure);
        }
        Uri clip = made;
        String type = clip != null ? KeyboardGifVideo.MP4 : kind;
        // The send screen's sheet for a named chat takes only pictures and text and closes on a
        // video, so a video goes to its chat picker instead, with the recent chats on top.
        String to = clip != null ? null : thread;
        Utils.runOnMainThread(() -> {
            boolean offered = offer(context, clip != null ? clip : address, type, to);
            if (clip != null) {
                // The video is made, so the keyboard's file isn't needed; the video goes once the screen has had it.
                if (granted) release(content);
                if (offered) HookStatus.counted(FamilyNames.KEYBOARD_MEDIA, COUNT_VIDEOS);
                Runnable forget = () -> Utils.runOnBackgroundThread(() -> KeyboardGifVideo.forget(context, clip));
                if (offered) Utils.runOnMainThreadDelayed(forget, HOLD_MS);
                else forget.run();
                return;
            }
            if (!granted) return;
            if (offered) Utils.runOnMainThreadDelayed(() -> release(content), HOLD_MS);
            else release(content);
        });
    }

    /** Whether [address] is served by Instagram itself, whose own files never go out this way. */
    private static boolean ours(Context context, Uri address) {
        String host = address.getAuthority();
        if (host == null) return true;
        ProviderInfo provider = context.getPackageManager().resolveContentProvider(host, 0);
        return provider != null && context.getPackageName().equals(provider.packageName);
    }

    private static void release(InputContentInfo content) {
        try {
            content.releasePermission();
        } catch (RuntimeException failure) {
            Logger.printDebug(() -> "Keyboard media: the keyboard's permission was already gone");
        }
    }

    /** Up to the first 12 bytes at [address], which say what kind of picture it is, or null when it can't be opened. */
    @Nullable
    static byte[] headAt(Context context, Uri address) throws IOException {
        try (InputStream in = context.getContentResolver().openInputStream(address)) {
            if (in == null) return null;
            byte[] head = new byte[12];
            return Arrays.copyOf(head, readUpTo(in, head));
        }
    }

    /** A GIF's width and height from its header's logical screen size, or null when either is 0 or [head] is short. */
    @Nullable
    static int[] gifSize(byte[] head) {
        if (head.length < 10) return null;
        int width = (head[6] & 0xFF) | (head[7] & 0xFF) << 8;
        int height = (head[8] & 0xFF) | (head[9] & 0xFF) << 8;
        return width == 0 || height == 0 ? null : new int[]{width, height};
    }

    /** Reads until [into] is full or the stream ends. Answers how many bytes came. */
    private static int readUpTo(InputStream in, byte[] into) throws IOException {
        int got = 0;
        while (got < into.length) {
            int read = in.read(into, got, into.length - got);
            if (read == -1) break;
            got += read;
        }
        return got;
    }

    /** The kind of picture [head]'s first [got] bytes start, or null for anything else. */
    @Nullable
    static String kindOf(byte[] head, int got) {
        if (got >= 6 && head[0] == 'G' && head[1] == 'I' && head[2] == 'F' && head[3] == '8'
                && (head[4] == '7' || head[4] == '9') && head[5] == 'a') return GIF;
        if (got >= 8 && (head[0] & 0xFF) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G'
                && head[4] == 0x0D && head[5] == 0x0A && head[6] == 0x1A && head[7] == 0x0A) return PNG;
        if (got >= 12 && head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F'
                && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P') return WEBP;
        return null;
    }

    /**
     * Opens Instagram's send screen with the keyboard's [address], a picture of [type], naming
     * [thread] when it's known, from the chat's activity under [context] (a message box's context is
     * often a theme wrapper around it). A picture that isn't one of the three, a share pass Instagram
     * didn't issue, or a screen that won't open, is said with a toast. True once the screen is opened.
     * Never throws.
     */
    static boolean offer(Context context, Uri address, @Nullable String type, @Nullable String thread) {
        try {
            if (type == null) {
                refuse(context);
                return false;
            }
            Activity host = ChatReelsExit.activityOf(context);
            if (host != null && (host.isFinishing() || host.isDestroyed())) {
                Logger.printDebug(() -> "Keyboard media: the chat closed before its picture was ready");
                return false;
            }
            Intent send = new Intent(Intent.ACTION_SEND).setClassName(context.getPackageName(), SEND_SCREEN)
                    .setType(type).putExtra(Intent.EXTRA_STREAM, address)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(ClipData.newRawUri("", address));
            if (thread != null && !thread.isEmpty()) send.putExtra(CHAT_EXTRA, thread);
            if (!pass.test(send, address)) {
                Logger.printDebug(() -> "Keyboard media: Instagram issued no share pass for the picture");
                refuse(context);
                return false;
            }
            if (host == null) send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            starter.start(host != null ? host : context, send);
            HookStatus.counted(FamilyNames.KEYBOARD_MEDIA, COUNT_OPENED);
            Logger.printDebug(() -> "Keyboard media: offered a " + type + " from " + address.getAuthority()
                    + (thread == null ? " with no chat named" : " to the chat on screen"));
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.KEYBOARD_MEDIA, HOOK + " send screen", failure);
            sayFailed(context);
            return false;
        }
    }

    private static void refuse(Context context) {
        HookStatus.counted(FamilyNames.KEYBOARD_MEDIA, COUNT_REFUSED);
        sayFailed(context);
    }

    private static void sayFailed(Context context) {
        Utils.showToastShort(L10n.t(context, "Couldn't add this GIF or sticker"));
    }

    /** Tests give the message box an id of their own, since a test app has none of Instagram's. */
    static void idForTests(Context context, int id) {
        ids.putForTests(Utils.resourcePackage(context), MESSAGE_BOX, id);
    }

    static void resetForTests() {
        ids.clear();
        starter = Context::startActivity;
        chat = ChatLocks::current;
        pass = KeyboardMedia::issueMediaToken;
        video = KeyboardGifVideo::make;
        videoFile = KeyboardGifVideo::makeFile;
        KeyboardGifMessage.resetForTests();
    }
}
