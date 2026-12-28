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

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Supplier;

import app.hushgram.extension.instagram.download.TextGrab;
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
 * <p>A picture taken is read through the keyboard's content address, with the read permission the
 * keyboard grants for it (released once read), checked by its first bytes to really be a GIF, PNG
 * or WebP, and copied into Instagram's cache. Then Instagram's own screen for media shared into a
 * chat from another app opens with the copy, offered through Instagram's FileProvider, naming the
 * chat on screen when Lock messages read its id, so that screen only asks whether to send it there.
 * Without the id it lets you pick the chat. That screen turns away a file served by Instagram's own
 * FileProvider (its "unsupported file type" toast) unless the intent carries a share pass Instagram
 * issued for that address in the last ten minutes, as its own QR code share does, so Instagram
 * issues one for the copy first ({@link #issueMediaToken}). Nothing is sent until you tap Send there,
 * through Instagram's own sending, and HushGram makes no request of its own.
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
    /** The cache-path name Instagram's FileProvider gives its cache folder. */
    static final String CACHE_ROOT = "cache";
    /** Where the copies go in Instagram's cache. */
    static final String FOLDER = "hushgram-keyboard";
    /** A picture past this is refused rather than copied. */
    static final long MOST_BYTES = 50L * 1024 * 1024;
    /** Copies kept, newest first, so one still on the send screen isn't taken away. */
    static final int KEPT = 6;

    private static final ResourceIdCache ids = new ResourceIdCache();
    private static final AtomicInteger copies = new AtomicInteger();

    /** Starts [intent] from [context]. Tests stand in to see what went. */
    interface Starter {
        void start(Context context, Intent intent);
    }

    static volatile Starter starter = Context::startActivity;

    /** The authority of Instagram's FileProvider. Tests stand in, since a test app has none. */
    static volatile Function<Context, String> authority = TextGrab::fileProvider;

    /** The id of the chat on screen, as Lock messages read it, or null. Tests stand in. */
    static volatile Supplier<String> chat = ChatLocks::current;

    /** Has Instagram issue its share pass for a copy on the send screen's intent. Tests stand in. */
    static volatile BiPredicate<Intent, Uri> pass = KeyboardMedia::issueMediaToken;

    private KeyboardMedia() {
    }

    /**
     * Has Instagram issue its share pass for [copy] on [send]: a random token it keeps with the
     * address and the time, put on the intent as an extra, which its send screen asks of a file
     * served by Instagram's own FileProvider before taking it. True once issued. The patch writes the
     * body, a call to Instagram's issuer; false here, unpatched, and on a build the patch couldn't fit.
     */
    public static boolean issueMediaToken(Intent send, Uri copy) {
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
                return take(field.getContext(), content, flags);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.KEYBOARD_MEDIA, HOOK, failure);
                return false;
            }
        }
    }

    /**
     * Takes the keyboard's picture: copies it into the cache off the main thread, then offers the copy
     * on Instagram's send screen. False, with a toast, for an address that isn't another app's content.
     */
    static boolean take(Context context, InputContentInfo content, int flags) {
        Uri address = content.getContentUri();
        if (address == null || !ContentResolver.SCHEME_CONTENT.equals(address.getScheme()) || ours(context, address)) {
            refuse(context);
            return false;
        }
        boolean granted = (flags & InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION) != 0;
        if (granted) content.requestPermission();
        String thread = chat.get();
        boolean queued = Utils.runOnBackgroundThread(() -> {
            Taken taken = null;
            try {
                taken = copy(context, address);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.KEYBOARD_MEDIA, HOOK + " copy", failure);
            } finally {
                if (granted) release(content);
            }
            Taken copied = taken;
            Utils.runOnMainThread(() -> offer(context, copied, thread));
        });
        if (!queued) {
            if (granted) release(content);
            refuse(context);
            return false;
        }
        HookStatus.counted(FamilyNames.KEYBOARD_MEDIA, COUNT_TAKEN);
        return true;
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

    /** A copy in the cache and the kind of picture its bytes say it is. */
    static final class Taken {
        final File file;
        final String type;

        Taken(File file, String type) {
            this.file = file;
            this.type = type;
        }
    }

    /**
     * Copies the picture at [address] into {@link #FOLDER} in the cache. Null when it isn't a GIF, PNG
     * or WebP by its first bytes, is larger than {@link #MOST_BYTES} or can't be opened.
     */
    @Nullable
    static Taken copy(Context context, Uri address) throws IOException {
        File folder = new File(context.getCacheDir(), FOLDER);
        if (!folder.mkdirs() && !folder.isDirectory()) throw new IOException("no folder at " + folder);
        prune(folder);
        File part = new File(folder, "taking-" + System.nanoTime() + "-" + copies.incrementAndGet());
        try (InputStream in = context.getContentResolver().openInputStream(address)) {
            if (in == null) return null;
            byte[] head = new byte[12];
            int got = readUpTo(in, head);
            String type = kindOf(head, got);
            if (type == null) return null;
            try (OutputStream out = new FileOutputStream(part)) {
                out.write(head, 0, got);
                long total = got;
                byte[] buffer = new byte[64 * 1024];
                for (int read; (read = in.read(buffer)) != -1; ) {
                    total += read;
                    if (total > MOST_BYTES) return null;
                    out.write(buffer, 0, read);
                }
            }
            File done = new File(folder, "keyboard-" + System.currentTimeMillis() + "-" + copies.incrementAndGet()
                    + extensionOf(type));
            if (!part.renameTo(done)) return null;
            return new Taken(done, type);
        } finally {
            if (part.exists() && !part.delete()) Logger.printDebug(() -> "Keyboard media: a part copy stayed behind");
        }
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

    private static String extensionOf(String type) {
        switch (type) {
            case GIF:
                return ".gif";
            case PNG:
                return ".png";
            default:
                return ".webp";
        }
    }

    /** Keeps the newest {@link #KEPT} copies, less one for the copy about to come, and deletes the rest. */
    private static void prune(File folder) {
        File[] files = folder.listFiles();
        if (files == null || files.length < KEPT) return;
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = KEPT - 1; i < files.length; i++) {
            if (!files[i].delete()) Logger.printDebug(() -> "Keyboard media: an old copy stayed behind");
        }
    }

    /**
     * Opens Instagram's send screen with [taken], naming [thread] when it's known, from the chat's
     * activity under [context] (a message box's context is often a theme wrapper around it). A copy
     * that didn't come, a share pass Instagram didn't issue, or a screen that won't open, is said
     * with a toast. Never throws.
     */
    static void offer(Context context, @Nullable Taken taken, @Nullable String thread) {
        try {
            if (taken == null) {
                refuse(context);
                return;
            }
            Activity host = ChatReelsExit.activityOf(context);
            if (host != null && (host.isFinishing() || host.isDestroyed())) {
                Logger.printDebug(() -> "Keyboard media: the chat closed before its picture was ready");
                return;
            }
            String provider = authority.apply(context);
            if (provider == null) {
                refuse(context);
                return;
            }
            Uri copy = new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(provider)
                    .appendPath(CACHE_ROOT).appendPath(FOLDER).appendPath(taken.file.getName()).build();
            Intent send = new Intent(Intent.ACTION_SEND).setClassName(context.getPackageName(), SEND_SCREEN)
                    .setType(taken.type).putExtra(Intent.EXTRA_STREAM, copy)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(ClipData.newRawUri("", copy));
            if (thread != null && !thread.isEmpty()) send.putExtra(CHAT_EXTRA, thread);
            if (!pass.test(send, copy)) {
                Logger.printDebug(() -> "Keyboard media: Instagram issued no share pass for the copy");
                refuse(context);
                return;
            }
            if (host == null) send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            starter.start(host != null ? host : context, send);
            HookStatus.counted(FamilyNames.KEYBOARD_MEDIA, COUNT_OPENED);
            Logger.printDebug(() -> "Keyboard media: offered a " + taken.type + (thread == null ? " with no chat named" : " to the chat on screen"));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.KEYBOARD_MEDIA, HOOK + " send screen", failure);
            sayFailed(context);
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
        authority = TextGrab::fileProvider;
        chat = ChatLocks::current;
        pass = KeyboardMedia::issueMediaToken;
    }
}
