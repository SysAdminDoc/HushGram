/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import android.content.Context;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import kotlin.jvm.functions.Function0;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Translate in a selected comment's menu (#944). The menu's comment and the row that shows it are
 * Instagram's own, so the comment rows Translate comments automatically sees are noted by what they
 * say while Instagram offers to translate them ({@link AutoTranslate#shown}), and the menu gets
 * Translate while a row showing the selected comment's text still offers it. A tap asks the way a
 * tap on See translation under that row does ({@link AutoTranslateNative#translate}), so nothing
 * goes anywhere Instagram's own link doesn't send it. Rows are held weakly and read again before
 * every use, since Instagram binds a row to another comment as the list scrolls.
 */
public final class CommentTranslate {
    private CommentTranslate() {}

    /** How many comment rows are kept by their text; past that the one noted longest ago goes. */
    static final int MAX_ROWS = 64;

    interface MenuRows {
        String text(Object comment);
        Object row(Object callback);
        Object callback(Object row);
    }

    private static final MenuRows NATIVE = new MenuRows() {
        public String text(Object comment) { return CommentMenuNative.originalText(comment); }
        public Object row(Object callback) { return CommentAuthorNative.newRow(callback); }
        public Object callback(Object row) { return CommentAuthorNative.callback(row); }
    };

    private static final Map<String, WeakReference<Object>> ROWS = new LinkedHashMap<String, WeakReference<Object>>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, WeakReference<Object>> eldest) {
            return size() > MAX_ROWS;
        }
    };

    /** Whether the switch is on and HushGram isn't paused. Never throws. */
    static boolean on() {
        try {
            return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.COMMENT_MENU_TRANSLATE.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_COPY, "comment translate switch", failure);
            return false;
        }
    }

    /**
     * From {@link AutoTranslate#shown}, before its own switch: keeps [row] by its comment's text
     * while Instagram offers to translate it as written. Any thread. Never throws.
     */
    static void noted(Object row) {
        try {
            if (row == null || !on()) return;
            AutoTranslate.Reads host = AutoTranslate.reads;
            Object comment = host.comment(row);
            if (comment == null || !offered(host, comment)) return;
            String text = host.text(comment);
            if (text == null || text.isEmpty()) return;
            synchronized (ROWS) {
                ROWS.put(text, new WeakReference<>(row));
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_COPY, "comment translate note", failure);
        }
    }

    /** Whether Instagram offers to translate [comment] and it still shows as written. */
    private static boolean offered(AutoTranslate.Reads host, Object comment) {
        Object state = host.state(comment);
        return state instanceof Enum
                && AutoTranslate.ORIGINAL.equals(AutoTranslate.stateName(((Enum<?>) state).name()));
    }

    /** The row on hand showing [text] as written with See translation under it, or null. */
    static Object rowFor(String text) {
        if (text == null || text.isEmpty()) return null;
        WeakReference<Object> kept;
        synchronized (ROWS) {
            kept = ROWS.get(text);
        }
        Object row = kept == null ? null : kept.get();
        if (row == null) return null;
        AutoTranslate.Reads host = AutoTranslate.reads;
        Object comment = host.comment(row);
        if (comment == null || !text.equals(host.text(comment)) || !offered(host, comment)) return null;
        return row;
    }

    /** Adds Translate to a selected comment's menu rows, or takes it off when it no longer applies. */
    public static List<?> rows(List<?> rows, Object comment, Context context) {
        return rows(rows, comment, context, NATIVE);
    }

    static List<?> rows(List<?> rows, Object comment, Context context, MenuRows menuRows) {
        try {
            if (rows == null || context == null || comment == null) return rows;
            boolean wanted = on();
            boolean has = false;
            for (Object row : rows) {
                if (menuRows.callback(row) instanceof TranslateAction) has = true;
            }
            if (!wanted && !has) return rows;
            String text = wanted ? menuRows.text(comment) : null;
            boolean offer = text != null && rowFor(text) != null;
            if (!offer && !has) return rows;
            List<Object> result = new ArrayList<>(rows.size() + 1);
            for (Object row : rows) {
                if (!(menuRows.callback(row) instanceof TranslateAction)) result.add(row);
            }
            if (offer) {
                Object translate = menuRows.row(new TranslateAction(text, context));
                if (translate != null) result.add(translate);
            }
            return result;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_COPY, "comment translate", failure);
            return rows;
        }
    }

    /** Whether [callback] belongs to a Translate row, for the menu's label hook. */
    static boolean isTranslate(Object callback) {
        return callback instanceof TranslateAction;
    }

    /** Holds the selected comment's text and the short-lived menu's context. */
    public static final class TranslateAction implements Function0<Object> {
        final String text;
        final Context context;

        TranslateAction(String text, Context context) {
            this.text = text;
            this.context = context;
        }

        /** Instagram ignores this result, then dismisses its menu using the stock callback. Main thread. */
        @Override public Object invoke() {
            try {
                if (!on()) return null;
                Object row = rowFor(text);
                if (row != null && AutoTranslate.reads.translate(row) == 1) return null;
                Utils.showToastShort(L10n.t(context, "Couldn't translate the comment"));
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.COMMENT_COPY, "comment translate ask", failure);
            }
            return null;
        }
    }

    /** Forgets every row. For tests. */
    static void resetForTests() {
        synchronized (ROWS) {
            ROWS.clear();
        }
    }
}
