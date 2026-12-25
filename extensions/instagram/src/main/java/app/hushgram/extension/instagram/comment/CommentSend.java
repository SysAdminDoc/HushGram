/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

import kotlin.jvm.functions.Function0;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Send in a chat in a selected comment's menu (#1244): opens the share sheet of the post the comment
 * is on, with the comment's text already in the message box. Nothing goes out until you pick someone
 * and tap Send.
 *
 * <p>The menu's own Share sends the comment itself, and Instagram leaves it out of the menu for a
 * comment with a GIF or photo. The row asks the comment screen for that same Share, so the sheet opens
 * the way Instagram opens it, but first notes the comment ({@link #arm}). When the sheet's builder
 * hands the sheet its arguments ({@link #sheet}), the comment is taken out of them, so the sheet shares
 * the post the way the post's own Share does. When the sheet reads its pre-fill ({@link #prefill}), it
 * gets the comment's text. A sheet opened any other way is left as it is. Never throws.
 */
public final class CommentSend {
    private CommentSend() {}

    /** How long after a tap the sheet it opens may take the comment out of its arguments. */
    static final long ARMED_FOR_MS = 10_000;
    /** How long after a tap the sheet it opened may take the comment's text. */
    static final long FILL_FOR_MS = 30_000;
    /** The class of the comment card the comment's own Share puts on top of the sheet. */
    static final String COMMENT_CARD = "DirectPendingLayeredXma";
    /** The kind of share the sheet's arguments name for a comment, and the one a post's Share names. */
    static final String COMMENT_SHARE = "comment_reshare";
    static final String POST_SHARE = "media_share";

    static final String COUNT_AS_POST = "comment sent as its post";
    static final String COUNT_FILLED = "comment text put in the message box";

    /** The menu being drawn now, handed over first thing by its renderer. */
    private static volatile WeakReference<Object> menu = new WeakReference<>(null);
    /** The comment the last tap is sending, until its sheet takes it. Guarded by the class. */
    private static Pending pending;

    interface NativeRows {
        String text(Object comment);
        String id(Object comment);
        Object row(Object callback);
        Object callback(Object row);
    }

    interface Opener {
        boolean open(Object renderer);
    }

    private static final NativeRows NATIVE = new NativeRows() {
        public String text(Object comment) { return CommentMenuNative.originalText(comment); }
        public String id(Object comment) { return CommentSendNative.id(comment); }
        public Object row(Object callback) { return CommentAuthorNative.newRow(callback); }
        public Object callback(Object row) { return CommentAuthorNative.callback(row); }
    };

    private static final Opener SHARE = renderer -> CommentSendNative.share(renderer) != 0;

    /** Whether the switch is on and HushGram isn't paused. Never throws. */
    static boolean on() {
        try {
            return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.COMMENT_MENU_SEND.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_COPY, "send in a chat switch", failure);
            return false;
        }
    }

    /** Injected first thing in the comment menu's renderer, which hands itself over. */
    public static void menu(Object renderer) {
        try {
            menu = new WeakReference<>(renderer);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_COPY, "send in a chat menu", failure);
        }
    }

    /** Adds Send in a chat to a selected comment's menu rows, or takes it off when it no longer applies. */
    public static List<?> rows(List<?> rows, Object comment, Context context) {
        return rows(rows, comment, context, NATIVE, menu.get(), SHARE);
    }

    static List<?> rows(List<?> rows, Object comment, Context context, NativeRows nativeRows, Object renderer, Opener opener) {
        try {
            if (rows == null || context == null || comment == null) return rows;
            boolean wanted = on() && renderer != null;
            boolean has = false;
            for (Object row : rows) {
                if (nativeRows.callback(row) instanceof SendAction) has = true;
            }
            if (!wanted && !has) return rows;
            String text = wanted ? nativeRows.text(comment) : null;
            String id = text == null || text.trim().isEmpty() ? null : nativeRows.id(comment);
            boolean offer = id != null && !id.isEmpty();
            if (!offer && !has) return rows;
            List<Object> result = new ArrayList<>(rows.size() + 1);
            for (Object row : rows) {
                if (!(nativeRows.callback(row) instanceof SendAction)) result.add(row);
            }
            if (offer) {
                Object send = nativeRows.row(new SendAction(id, text, context, renderer, opener));
                if (send != null) result.add(send);
            }
            return result;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_COPY, "send in a chat", failure);
            return rows;
        }
    }

    /** Whether [callback] belongs to a Send in a chat row, for the menu's label hook. */
    static boolean isSend(Object callback) {
        return callback instanceof SendAction;
    }

    /** Notes the comment a tap is sending, so the sheet it opens shares its post instead. */
    static synchronized void arm(String id, String text, long now) {
        pending = new Pending(id, text, now);
    }

    static synchronized void disarm() {
        pending = null;
    }

    /**
     * Injected right after the share sheet's builder hands a new sheet its arguments. Within a few
     * seconds of a tap on Send in a chat, a sheet carrying that comment is changed into its post's:
     * the comment and its card come out of the arguments, and the kind of share they name becomes the
     * post share the feed's own Share names for a post. Every other sheet is left as it is.
     */
    public static void sheet(Bundle arguments) {
        sheet(arguments, SystemClock.elapsedRealtime());
    }

    @SuppressWarnings("deprecation")
    static void sheet(Bundle arguments, long now) {
        try {
            Pending armed;
            synchronized (CommentSend.class) {
                armed = pending;
                if (armed != null && (armed.converted || now - armed.at > ARMED_FOR_MS)) {
                    if (!armed.converted) pending = null;
                    return;
                }
            }
            if (armed == null || arguments == null) return;
            List<String> comment = new ArrayList<>();
            List<String> card = new ArrayList<>();
            List<String> type = new ArrayList<>();
            for (String key : arguments.keySet()) {
                Object value = arguments.get(key);
                if (armed.id.equals(value)) comment.add(key);
                else if (COMMENT_SHARE.equals(value)) type.add(key);
                else if (value != null && value.getClass().getName().endsWith(COMMENT_CARD)) card.add(key);
            }
            // Only the comment's own Share sheet: its comment and its kind, each exactly once.
            if (comment.size() != 1 || type.size() != 1) return;
            arguments.remove(comment.get(0));
            for (String key : card) arguments.remove(key);
            arguments.putString(type.get(0), POST_SHARE);
            synchronized (CommentSend.class) {
                if (pending == armed) armed.converted = true;
            }
            HookStatus.counted(FamilyNames.COMMENT_COPY, COUNT_AS_POST);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_COPY, "send in a chat sheet", failure);
        }
    }

    /**
     * Injected right after the share sheet reads the text it puts in its message box. The sheet a
     * tap on Send in a chat opened gets the comment's text, after any text it already had; every
     * other sheet keeps its own. Answers [stock] when there is nothing to add or anything goes wrong.
     */
    public static String prefill(String stock) {
        return prefill(stock, SystemClock.elapsedRealtime());
    }

    static String prefill(String stock, long now) {
        try {
            Pending armed;
            synchronized (CommentSend.class) {
                armed = pending;
                if (armed == null || !armed.converted) return stock;
                pending = null;
            }
            if (now - armed.at > FILL_FOR_MS) return stock;
            HookStatus.counted(FamilyNames.COMMENT_COPY, COUNT_FILLED);
            return stock == null || stock.isEmpty() ? armed.text : stock + "\n" + armed.text;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_COPY, "send in a chat text", failure);
            return stock;
        }
    }

    /** The comment a tap is sending, and whether its sheet has been changed into the post's yet. */
    static final class Pending {
        final String id;
        final String text;
        final long at;
        boolean converted;

        Pending(String id, String text, long at) {
            this.id = id;
            this.text = text;
            this.at = at;
        }
    }

    /** Holds the comment's id and text, the short-lived menu's context and its renderer, weakly. */
    public static final class SendAction implements Function0<Object> {
        final String id;
        final String text;
        final Context context;
        final WeakReference<Object> renderer;
        final Opener opener;

        SendAction(String id, String text, Context context, Object renderer, Opener opener) {
            this.id = id;
            this.text = text;
            this.context = context;
            this.renderer = new WeakReference<>(renderer);
            this.opener = opener;
        }

        /** Instagram ignores this result, then dismisses its menu using the stock callback. */
        @Override public Object invoke() {
            try {
                if (!on()) return null;
                arm(id, text, SystemClock.elapsedRealtime());
                if (opener.open(renderer.get())) return null;
                disarm();
            } catch (Throwable failure) {
                disarm();
                HookStatus.threw(FamilyNames.COMMENT_COPY, "send in a chat open", failure);
            }
            try {
                Utils.showToastShort(L10n.t(context, "Couldn't open the share sheet"));
            } catch (Throwable feedback) {
                HookStatus.threw(FamilyNames.COMMENT_COPY, "send in a chat feedback", feedback);
            }
            return null;
        }
    }
}
