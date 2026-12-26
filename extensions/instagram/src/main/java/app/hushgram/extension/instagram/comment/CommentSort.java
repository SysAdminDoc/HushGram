/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Sort comments by likes (#994). Instagram orders a post's comments its own way, and its comment
 * request takes no order a person can pick. With the switch on, the comments already loaded in a
 * sheet are put in order of their likes, the most liked first, with pinned comments ahead of the
 * rest. Nothing more is loaded or asked of Instagram: the comments come in as they always do, page
 * by page as the list scrolls, and each new page joins the order.
 *
 * <p>Instagram hands each comment to {@link #comment} as it makes the comment's row, which keeps the
 * comment's likes, whether it's pinned and the comment it replies to, under its id. A row keeps its
 * comment's id as its key. Before the sheet's list of rows is kept, {@link #rows} cuts it into
 * threads: a comment's row, then the rows of its replies and of its View replies line, whose key
 * starts with the comment's id. Rows that are none of these, the caption or a header among them,
 * stay where they are, and the threads between two of them are sorted among themselves. The sort
 * is stable, so comments with as many likes keep Instagram's order.
 *
 * <p>Giveaway odds (#1053) rides on the same two calls: each comment and each list of rows goes
 * to {@link CommentOdds} as well, which counts them while its own switch is on.
 */
public final class CommentSort {
    private static final String HOOK = "comment order";

    /** How many comments' facts are kept, the oldest read first going when there are more. */
    static final int KEPT = 4000;

    private CommentSort() {}

    /** What the sort knows of one comment. */
    static final class Facts {
        final int likes;
        final boolean pinned;
        @Nullable final String parent;

        Facts(int likes, boolean pinned, @Nullable String parent) {
            this.likes = likes;
            this.pinned = pinned;
            this.parent = parent;
        }
    }

    /** What the sort reads off Instagram's objects. */
    interface Reader {
        @Nullable String pk(Object comment);

        @Nullable Integer likes(Object comment);

        @Nullable Boolean pinned(Object comment);

        @Nullable String parent(Object comment);

        @Nullable String key(Object row);
    }

    private static final Reader NATIVE = new Reader() {
        public String pk(Object comment) { return CommentSortNative.pk(comment); }
        public Integer likes(Object comment) { return CommentSortNative.likes(comment); }
        public Boolean pinned(Object comment) { return CommentSortNative.pinned(comment); }
        public String parent(Object comment) { return CommentSortNative.parent(comment); }
        public String key(Object row) { return CommentSortNative.key(row); }
    };

    private static final Map<String, Facts> FACTS = new LinkedHashMap<String, Facts>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Facts> eldest) {
            return size() > KEPT;
        }
    };

    /** Whether the switch is on and HushGram isn't paused. Never throws. */
    static boolean on() {
        try {
            return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.COMMENT_SORT_LIKES.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_SEARCH, HOOK, failure);
            return false;
        }
    }

    /** Handed each comment as Instagram makes its row in a comments list. Never throws. */
    public static void comment(Object comment) {
        try {
            if (comment == null) return;
            if (on()) remember(comment, NATIVE);
            CommentOdds.comment(comment);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_SEARCH, HOOK, failure);
        }
    }

    /** Handed a comments sheet's rows before the sheet keeps them; answers them in order of likes. Never throws. */
    public static List<?> rows(List<?> rows) {
        try {
            HookStatus.invoked(FamilyNames.COMMENT_SEARCH);
            CommentOdds.rows(rows);
            if (rows == null || rows.size() < 2 || !on()) return rows;
            return sorted(rows, NATIVE);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_SEARCH, HOOK, failure);
            return rows;
        }
    }

    static void remember(Object comment, Reader reader) {
        String pk = reader.pk(comment);
        if (pk == null || pk.isEmpty()) return;
        Integer likes = reader.likes(comment);
        Boolean pinned = reader.pinned(comment);
        String parent = reader.parent(comment);
        Facts facts = new Facts(likes == null ? 0 : likes, Boolean.TRUE.equals(pinned),
                parent == null || parent.isEmpty() || parent.equals(pk) ? null : parent);
        synchronized (FACTS) {
            FACTS.put(pk, facts);
        }
    }

    /** One comment's row with the rows of its replies and its View replies line. */
    private static final class Thread {
        final String pk;
        final Facts facts;
        final List<Object> rows = new ArrayList<>(2);

        Thread(String pk, Facts facts) {
            this.pk = pk;
            this.facts = facts;
        }
    }

    /** Pinned first, then the most likes. */
    private static final Comparator<Thread> ORDER = (a, b) -> {
        if (a.facts.pinned != b.facts.pinned) return a.facts.pinned ? -1 : 1;
        return Integer.compare(b.facts.likes, a.facts.likes);
    };

    /** [rows] with each run of threads sorted, or [rows] itself when that leaves them as they were. */
    static List<?> sorted(List<?> rows, Reader reader) {
        List<Object> out = new ArrayList<>(rows.size());
        List<Thread> run = new ArrayList<>();
        Thread open = null;
        for (Object row : rows) {
            String key = row == null ? null : reader.key(row);
            Facts facts = key == null ? null : factsOf(key);
            if (facts != null && facts.parent == null) {
                open = new Thread(key, facts);
                open.rows.add(row);
                run.add(open);
                continue;
            }
            if (open != null && key != null
                    && (facts != null ? open.pk.equals(facts.parent) : key.startsWith(open.pk + "_"))) {
                open.rows.add(row);
                continue;
            }
            flush(run, out);
            open = null;
            out.add(row);
        }
        flush(run, out);
        for (int i = 0; i < out.size(); i++) {
            if (out.get(i) != rows.get(i)) return out;
        }
        return rows;
    }

    private static void flush(List<Thread> run, List<Object> out) {
        if (run.size() > 1) Collections.sort(run, ORDER);
        for (Thread thread : run) out.addAll(thread.rows);
        run.clear();
    }

    @Nullable
    private static Facts factsOf(String key) {
        synchronized (FACTS) {
            return FACTS.get(key);
        }
    }

    static void resetForTests() {
        synchronized (FACTS) {
            FACTS.clear();
        }
    }

    static int keptForTests() {
        synchronized (FACTS) {
            return FACTS.size();
        }
    }
}
