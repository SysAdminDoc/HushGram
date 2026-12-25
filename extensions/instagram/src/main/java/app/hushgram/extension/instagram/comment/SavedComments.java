/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.regex.Pattern;

import kotlin.jvm.functions.Function0;

import app.hushgram.extension.instagram.download.ExternalDownload;
import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.download.SavedProfiles;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.SavedCommentsPage;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Saved comments (#1243): Save comment in the menu you get holding a comment keeps the comment's text,
 * who wrote it, a link to the post it's under and when it went up, on a list on this phone. The Saved
 * comments page in HushGram settings shows them again, to copy or take off the list. Only what the
 * comment menu already holds is kept: nothing is fetched and Instagram is told nothing. A comment's
 * photo or GIF isn't kept, and a comment with no text gets no row.
 *
 * <p>The list holds at most {@link #MAX_COMMENTS} comments, newest first, in one small file in the
 * app's own storage. A comment is kept once, by Instagram's id for it where this build reads one,
 * else by its text, author and post. A settings file carries it, as it carries Saved profiles, and
 * an import adds it back ({@link #backup}, {@link #merge}). The diagnostic report never holds it.
 *
 * <p>A comment can sit in one folder, named by the user, the way Saved profiles keeps its folders
 * (#1243). A folder is only a name its comments share, so it's there while something is in it
 * ({@link #folders}). Once there are folders, Save comment asks which one, the folder the newest
 * saved comment went into first ({@link #lastFolder}), and without a screen to ask on it saves
 * straight into that one. Nothing of it leaves the phone.
 */
public final class SavedComments {
    private SavedComments() {}

    /** One saved comment. */
    public static final class Saved {
        /** Instagram's id for the comment, or empty when this build couldn't read one. */
        public final String id;
        public final String text;
        /** Who wrote it, or empty. */
        public final String username;
        /** The link of the post it's under, or empty. */
        public final String link;
        /** When it went up, in milliseconds, or 0 when this build couldn't read it. */
        public final long posted;
        /** When it was saved, or 0 before it is. */
        public final long time;
        /** The folder it's in, cleaned as {@link SavedProfiles#folderName} cleans one, or empty for none. */
        public final String folder;

        Saved(String id, String text, String username, String link, long posted, long time) {
            this(id, text, username, link, posted, time, "");
        }

        Saved(String id, String text, String username, String link, long posted, long time, @Nullable String folder) {
            this.id = id;
            this.text = text;
            this.username = username;
            this.link = link;
            this.posted = posted;
            this.time = time;
            this.folder = SavedProfiles.folderName(folder);
        }

        /** This comment saved at [now]. */
        Saved savedAt(long now) {
            return new Saved(id, text, username, link, posted, now, folder);
        }

        /** This comment in folder [other] instead of its own, or in none when it's empty. */
        public Saved in(@Nullable String other) {
            return new Saved(id, text, username, link, posted, time, other);
        }

        /** Whether it's in folder [name], whatever its case. */
        public boolean isIn(@Nullable String name) {
            return name != null && !name.isEmpty() && folder.equalsIgnoreCase(name);
        }

        /** Whether this is [other]: the same id, or the same text, author and post when either id is unknown. */
        boolean same(Saved other) {
            if (!id.isEmpty() && !other.id.isEmpty()) return id.equals(other.id);
            return text.equals(other.text) && username.equalsIgnoreCase(other.username) && link.equals(other.link);
        }
    }

    /** Reads what the comment menu holds. The patched natives; tests swap them. */
    interface NativeRows {
        @Nullable String text(Object comment);
        @Nullable String username(Object comment);
        @Nullable String id(Object comment);
        @Nullable String mediaId(Object comment);
        @Nullable Long posted(Object comment);
        @Nullable Object row(Object callback);
        @Nullable Object callback(Object row);
    }

    private static final NativeRows NATIVE = new NativeRows() {
        public String text(Object comment) { return CommentMenuNative.originalText(comment); }
        public String username(Object comment) {
            Object author = CommentAuthorNative.author(comment);
            return author == null ? null : InstagramMedia.username(author);
        }
        public String id(Object comment) { return SavedCommentNative.id(comment); }
        public String mediaId(Object comment) { return SavedCommentNative.mediaId(comment); }
        public Long posted(Object comment) { return SavedCommentNative.posted(comment); }
        public Object row(Object callback) { return CommentAuthorNative.newRow(callback); }
        public Object callback(Object row) { return CommentAuthorNative.callback(row); }
    };

    public static final int MAX_COMMENTS = 2000;
    /** Longer than any comment Instagram takes. A longer text is cut there. */
    static final int MAX_TEXT = 4000;
    /** Below this a posting time is in seconds, the way Instagram keeps a comment's. */
    static final long SECONDS_BELOW = 100_000_000_000L;

    static final String HOOK = "save comment";
    static final String COUNT_SAVED = "comments saved";

    /** What {@link #save} answers. */
    static final int SAVED = 0, ALREADY = 1, FULL = 2;

    private static final String DIRECTORY = "hushgram-saved";
    private static final String FILE = "comments.json";
    private static final Object LOCK = new Object();
    private static final List<Saved> COMMENTS = new ArrayList<>();
    @Nullable private static File loadedFrom;

    /** Whether the switch is on and HushGram isn't paused. Never throws. */
    public static boolean on() {
        try {
            return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.SAVE_COMMENTS.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_COPY, "save comment switch", failure);
            return false;
        }
    }

    /** Adds Save comment to a selected comment's menu rows, or takes it off when it no longer applies. */
    public static List<?> rows(List<?> rows, Object comment, Context context) {
        return rows(rows, comment, context, NATIVE);
    }

    static List<?> rows(List<?> rows, Object comment, Context context, NativeRows nativeRows) {
        try {
            if (rows == null || context == null || comment == null) return rows;
            boolean wanted = on();
            boolean has = false;
            for (Object row : rows) {
                if (nativeRows.callback(row) instanceof SaveAction) has = true;
            }
            if (!wanted && !has) return rows;
            Saved saved = wanted ? read(comment, nativeRows) : null;
            if (saved == null && !has) return rows;
            List<Object> result = new ArrayList<>(rows.size() + 1);
            for (Object row : rows) {
                if (!(nativeRows.callback(row) instanceof SaveAction)) result.add(row);
            }
            if (saved != null) {
                Object save = nativeRows.row(new SaveAction(saved, context));
                if (save != null) result.add(save);
            }
            return result;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_COPY, HOOK, failure);
            return rows;
        }
    }

    /** What would be kept of [comment], or null when it has no text. Not saved yet. */
    @Nullable
    static Saved read(Object comment, NativeRows nativeRows) {
        String text = nativeRows.text(comment);
        if (text == null || text.trim().isEmpty()) return null;
        if (text.length() > MAX_TEXT) text = text.substring(0, MAX_TEXT);
        String link = ExternalDownload.linkOfId(nativeRows.mediaId(comment), false);
        return new Saved(trimmed(nativeRows.id(comment)), text, trimmed(nativeRows.username(comment)),
                link == null ? "" : link, millis(nativeRows.posted(comment)), 0);
    }

    /** [posted] in milliseconds, from seconds as Instagram keeps a comment's time, or 0 when unknown. */
    static long millis(@Nullable Long posted) {
        if (posted == null || posted <= 0) return 0;
        return posted < SECONDS_BELOW ? posted * 1000 : posted;
    }

    /** Whether [callback] belongs to a Save comment row, for the menu's label hook. */
    static boolean isSave(@Nullable Object callback) {
        return callback instanceof SaveAction;
    }

    /**
     * Puts [saved] first on the list, unless it's on the list already, then writes the file off the
     * main thread. Answers {@link #SAVED}, {@link #ALREADY} or {@link #FULL}.
     */
    static int save(Context context, Saved saved) {
        Context application = application(context);
        synchronized (LOCK) {
            load(application);
            for (Saved kept : COMMENTS) {
                if (kept.same(saved)) return ALREADY;
            }
            if (COMMENTS.size() >= MAX_COMMENTS) return FULL;
            // Spelled as the folder on the list is, so "Funny" and "funny" stay one folder.
            COMMENTS.add(0, saved.in(existing(saved.folder, null)));
        }
        persist(application);
        return SAVED;
    }

    /** Whether [saved] is on the list already. */
    static boolean has(Context context, Saved saved) {
        Context application = application(context);
        synchronized (LOCK) {
            load(application);
            for (Saved kept : COMMENTS) {
                if (kept.same(saved)) return true;
            }
            return false;
        }
    }

    /** How folder [typed] is spelled on the list, cleaned as a typed name is, or empty for none. */
    static String folderNamed(Context context, @Nullable String typed) {
        Context application = application(context);
        synchronized (LOCK) {
            load(application);
            return existing(SavedProfiles.folderName(typed), null);
        }
    }

    /** The folders [comments] are in, each once whatever its case, alphabetically. */
    public static List<String> folders(List<Saved> comments) {
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Saved saved : comments) {
            if (!saved.folder.isEmpty()) names.add(saved.folder);
        }
        return new ArrayList<>(names);
    }

    /** The folder the newest saved comment of [comments] went into, empty for none or with none saved. */
    public static String lastFolder(List<Saved> comments) {
        Saved newest = null;
        for (Saved saved : comments) {
            if (newest == null || saved.time > newest.time) newest = saved;
        }
        return newest == null ? "" : newest.folder;
    }

    /** The comments of [comments] in [folder], whatever its case, or all of them for null, in their order. */
    public static List<Saved> inFolder(List<Saved> comments, @Nullable String folder) {
        if (folder == null) return comments;
        List<Saved> kept = new ArrayList<>();
        for (Saved saved : comments) {
            if (saved.isIn(folder)) kept.add(saved);
        }
        return kept;
    }

    /**
     * Puts [saved] in [folder], cleaned as a typed name is, or in none when it's empty. A name that
     * differs only in case from a folder in use is that folder. Answers the comment as it's saved
     * now, or null when it isn't saved.
     */
    @Nullable
    public static Saved moveTo(Context context, Saved saved, @Nullable String folder) {
        Context application = application(context);
        Saved moved;
        synchronized (LOCK) {
            load(application);
            int at = indexOf(saved);
            if (at < 0) return null;
            String name = existing(SavedProfiles.folderName(folder), null);
            if (COMMENTS.get(at).folder.equals(name)) return COMMENTS.get(at);
            moved = COMMENTS.get(at).in(name);
            COMMENTS.set(at, moved);
        }
        persist(application);
        return moved;
    }

    /**
     * Puts every comment in folder [from] in [to] instead, cleaned as a typed name is: a rename, or
     * with [to] empty, the folder taken away and its comments kept. Renamed onto another folder's
     * name, the two become that one. Answers the folder they're in now, empty for none.
     */
    public static String renameFolder(Context context, String from, @Nullable String to) {
        Context application = application(context);
        String name;
        boolean moved = false;
        synchronized (LOCK) {
            load(application);
            name = existing(SavedProfiles.folderName(to), from);
            for (int at = 0; at < COMMENTS.size(); at++) {
                Saved saved = COMMENTS.get(at);
                if (!saved.isIn(from) || saved.folder.equals(name)) continue;
                COMMENTS.set(at, saved.in(name));
                moved = true;
            }
        }
        if (moved) persist(application);
        return name;
    }

    /** Must hold LOCK. Where [saved] is on the list, the same comment saved at the same time, or -1. */
    private static int indexOf(Saved saved) {
        for (int at = 0; at < COMMENTS.size(); at++) {
            if (COMMENTS.get(at).same(saved) && COMMENTS.get(at).time == saved.time) return at;
        }
        return -1;
    }

    /** Must hold LOCK. How folder [name] is spelled on the list, other than folder [except], or [name] when none is. */
    private static String existing(String name, @Nullable String except) {
        if (name.isEmpty()) return name;
        for (Saved saved : COMMENTS) {
            if (saved.folder.equalsIgnoreCase(name) && (except == null || !saved.folder.equalsIgnoreCase(except))) {
                return saved.folder;
            }
        }
        return name;
    }

    /** Takes [saved] off the list. Answers whether it was on it. */
    public static boolean remove(Context context, Saved saved) {
        Context application = application(context);
        synchronized (LOCK) {
            load(application);
            int at = indexOf(saved);
            if (at < 0) return false;
            COMMENTS.remove(at);
        }
        persist(application);
        return true;
    }

    /** Every saved comment, the newest first. */
    public static List<Saved> all(Context context) {
        Context application = application(context);
        synchronized (LOCK) {
            load(application);
            return Collections.unmodifiableList(new ArrayList<>(COMMENTS));
        }
    }

    /** The comments of [comments] whose text or author holds [query], an at sign before it or not, in their order. */
    public static List<Saved> matching(List<Saved> comments, @Nullable String query) {
        String wanted = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (wanted.isEmpty()) return comments;
        String name = wanted.startsWith("@") ? wanted.substring(1) : wanted;
        List<Saved> found = new ArrayList<>();
        for (Saved saved : comments) {
            if (saved.text.toLowerCase(Locale.ROOT).contains(wanted)
                    || (!name.isEmpty() && saved.username.toLowerCase(Locale.ROOT).contains(name))) {
                found.add(saved);
            }
        }
        return found;
    }

    /**
     * The list for a settings file, newest first: each comment's id, text, author, post link, posting
     * time, when it was saved and its folder, as the list's own file keeps them. Empty when nothing
     * is saved.
     */
    public static JSONArray backup(Context context) throws JSONException {
        JSONArray comments = new JSONArray();
        for (Saved saved : all(context)) comments.put(entry(saved));
        return comments;
    }

    /** [saved] as the list's file and a settings file keep it. */
    private static JSONObject entry(Saved saved) throws JSONException {
        JSONObject entry = new JSONObject().put("id", saved.id).put("text", saved.text)
                .put("username", saved.username).put("link", saved.link)
                .put("posted", saved.posted).put("time", saved.time);
        if (!saved.folder.isEmpty()) entry.put("folder", saved.folder);
        return entry;
    }

    /**
     * The comment [entry] of a settings file describes, or null when the list couldn't have saved it:
     * no text or a text over {@link #MAX_TEXT} characters, an id or author Instagram wouldn't give, or
     * a time of another shape. A post link of another shape than the ones Save comment writes, or a
     * folder that isn't text, is dropped and the comment kept, and a folder name is cleaned as a typed
     * one is. Fields this build doesn't know are left alone, so a file from a newer HushGram still
     * brings its comments.
     */
    @Nullable
    public static Saved fromBackup(JSONObject entry) {
        Object text = entry.opt("text");
        if (!(text instanceof String) || ((String) text).trim().isEmpty() || ((String) text).length() > MAX_TEXT) return null;
        String id = textOf(entry, "id");
        String username = textOf(entry, "username");
        String link = textOf(entry, "link");
        if (id == null || !id.matches("[A-Za-z0-9_]{0,64}") || username == null
                || !username.matches("[A-Za-z0-9._]{0,30}") || link == null) return null;
        Long posted = timeOf(entry, "posted");
        Long time = timeOf(entry, "time");
        if (posted == null || time == null) return null;
        if (!link.matches(LINK_SHAPE)) link = "";
        Object folder = entry.opt("folder");
        return new Saved(id, (String) text, username, link, posted, time, folder instanceof String ? (String) folder : "");
    }

    /** The post links Save comment writes: a post's address on Instagram's site, by its shortcode. */
    static final String LINK_SHAPE = Pattern.quote("https://www.instagram.com/p/") + "[A-Za-z0-9_-]{1,64}/";

    /**
     * What a tap on [saved] opens: the comment itself on its post when its id and post are known,
     * by the comment link Instagram's app opens at the comment, else its post's link, or empty when
     * the post isn't known either. Nothing is asked of Instagram's servers to build it.
     */
    public static String commentLink(Saved saved) {
        if (!saved.id.matches("[0-9]{1,30}") || !saved.link.matches(LINK_SHAPE)) return saved.link;
        // Spelled as Instagram's own route for it is, with no slash before the question mark.
        return saved.link.substring(0, saved.link.length() - 1) + "?comment_id=" + saved.id;
    }

    /** [entry]'s text under [key], empty when it has none, or null when it's something else. */
    @Nullable
    private static String textOf(JSONObject entry, String key) {
        if (!entry.has(key)) return "";
        Object value = entry.opt(key);
        return value instanceof String ? (String) value : null;
    }

    /** [entry]'s time under [key], 0 when it has none, or null when it's another shape or before 1970. */
    @Nullable
    private static Long timeOf(JSONObject entry, String key) {
        Object value = entry.opt(key);
        if (value == null) return 0L;
        if (!(value instanceof Integer) && !(value instanceof Long)) return null;
        long time = ((Number) value).longValue();
        return time < 0 ? null : time;
    }

    /** What {@link #merge} changed, for Undo: the comments it added and the ones here it put in the file's folder. */
    public static final class Merged {
        public final List<Saved> added = new ArrayList<>();
        /** Each as {@link #merge} left it, all of them in no folder before. */
        public final List<Saved> filed = new ArrayList<>();

        public boolean isEmpty() {
            return added.isEmpty() && filed.isEmpty();
        }
    }

    /**
     * Puts the comments of [comments], read from a settings file, on the list where they aren't on it
     * already, while there's room, each with the time it was saved and its folder, and keeps the list
     * newest first. A comment already here keeps its folder, and one in no folder goes into the file's.
     * Undo takes back what it changed ({@link #takeBack}).
     */
    public static Merged merge(Context context, List<Saved> comments) {
        Context application = application(context);
        Merged merged = new Merged();
        synchronized (LOCK) {
            load(application);
            for (Saved saved : comments) {
                // Spelled as the folder on this phone is, so "Funny" and "funny" stay one folder.
                Saved spelled = saved.in(existing(saved.folder, null));
                int here = -1;
                for (int at = 0; at < COMMENTS.size() && here < 0; at++) {
                    if (COMMENTS.get(at).same(spelled)) here = at;
                }
                if (here >= 0) {
                    Saved before = COMMENTS.get(here);
                    if (!before.folder.isEmpty() || spelled.folder.isEmpty()) continue;
                    Saved filed = before.in(spelled.folder);
                    COMMENTS.set(here, filed);
                    merged.filed.add(filed);
                    continue;
                }
                if (COMMENTS.size() >= MAX_COMMENTS) continue;
                COMMENTS.add(spelled);
                merged.added.add(spelled);
            }
            if (merged.isEmpty()) return merged;
            // A stable sort, so comments saved at the same moment keep their order.
            Collections.sort(COMMENTS, (one, other) -> Long.compare(other.time, one.time));
        }
        persist(application);
        return merged;
    }

    /**
     * Takes what [merged] changed back, each comment only while it's still as {@link #merge} left it:
     * the ones added go off the list and the ones filed go back to no folder. Undo after an import.
     * Answers how many went off.
     */
    public static int takeBack(Context context, Merged merged) {
        Context application = application(context);
        int gone = 0;
        boolean unfiled = false;
        synchronized (LOCK) {
            load(application);
            for (Saved saved : merged.added) {
                int at = indexOf(saved);
                if (at < 0 || !COMMENTS.get(at).folder.equals(saved.folder)) continue;
                COMMENTS.remove(at);
                gone++;
            }
            for (Saved saved : merged.filed) {
                int at = indexOf(saved);
                if (at < 0 || !COMMENTS.get(at).folder.equals(saved.folder)) continue;
                COMMENTS.set(at, COMMENTS.get(at).in(""));
                unfiled = true;
            }
        }
        if (gone > 0 || unfiled) persist(application);
        return gone;
    }

    /** Writes the file off the main thread. With no worker free, it's written here, so a change is never lost. */
    private static void persist(Context application) {
        if (!Utils.runOnBackgroundThread(() -> write(application))) write(application);
    }

    private static File file(Context application) {
        return new File(new File(application.getFilesDir(), DIRECTORY), FILE);
    }

    private static void load(Context application) {
        File file = file(application);
        if (file.equals(loadedFrom)) return;
        loadedFrom = file;
        COMMENTS.clear();
        try {
            if (!file.isFile()) return;
            JSONArray comments = new JSONArray(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            for (int at = 0; at < comments.length() && COMMENTS.size() < MAX_COMMENTS; at++) {
                JSONObject entry = comments.optJSONObject(at);
                if (entry == null) continue;
                String text = entry.optString("text");
                if (text.trim().isEmpty()) continue;
                COMMENTS.add(new Saved(entry.optString("id").trim(), text, entry.optString("username").trim(),
                        entry.optString("link").trim(), entry.optLong("posted"), entry.optLong("time"),
                        entry.optString("folder")));
            }
        } catch (IOException | JSONException | RuntimeException failure) {
            HookStatus.threw(FamilyNames.COMMENT_COPY, "saved comments read", failure);
        }
    }

    private static void write(Context application) {
        synchronized (LOCK) {
            try {
                File file = file(application);
                File folder = file.getParentFile();
                if (!folder.mkdirs() && !folder.isDirectory()) return;
                JSONArray comments = new JSONArray();
                for (Saved saved : COMMENTS) comments.put(entry(saved));
                File work = new File(folder, FILE + ".tmp");
                Files.write(work.toPath(), comments.toString().getBytes(StandardCharsets.UTF_8));
                Files.move(work.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException | JSONException | RuntimeException failure) {
                HookStatus.threw(FamilyNames.COMMENT_COPY, "saved comments write", failure);
            }
        }
    }

    private static Context application(Context context) {
        return context.getApplicationContext() != null ? context.getApplicationContext() : context;
    }

    private static String trimmed(@Nullable String text) {
        return text == null ? "" : text.trim();
    }

    /** Forgets what this process holds, as a new process would. */
    static void forgetForTests() {
        synchronized (LOCK) {
            COMMENTS.clear();
            loadedFrom = null;
        }
    }

    /** Deletes the list's file, for a test that starts from nothing. */
    static void clearForTests(Context context) {
        Context application = application(context);
        synchronized (LOCK) {
            COMMENTS.clear();
            loadedFrom = null;
            File file = file(application);
            if (file.exists() && !file.delete()) throw new IllegalStateException("the saved comments file stayed");
        }
    }

    /** Holds what's kept of the comment and the short-lived menu's context. */
    public static final class SaveAction implements Function0<Object> {
        final Saved saved;
        final Context context;

        SaveAction(Saved saved, Context context) {
            this.saved = saved;
            this.context = context;
        }

        /**
         * Instagram ignores this result, then dismisses its menu using the stock callback. Once there
         * are folders it asks which one over the comment's screen, and with no screen to ask on it
         * saves straight into the folder the newest saved comment went into.
         */
        @Override public Object invoke() {
            try {
                if (!on()) return null;
                if (has(context, saved)) {
                    Utils.showToastShort(L10n.t(context, "Already in your saved comments"));
                    return null;
                }
                List<Saved> all = all(context);
                List<String> folders = folders(all);
                Activity activity = folders.isEmpty() ? null : activityOf(context);
                if (activity == null || activity.isFinishing()) {
                    saveIn(lastFolder(all));
                } else {
                    SavedCommentsPage.chooseFolder(activity, L10n.t(context, "Save to folder"), folders,
                            lastFolder(all), null, this::saveIn);
                }
            } catch (Throwable failure) {
                feedback(failure);
            }
            return null;
        }

        /** Saves the comment in [folder], or in none when it's empty, and says so. */
        void saveIn(String folder) {
            try {
                if (!on()) return;
                String name = folderNamed(context, folder);
                switch (save(context, saved.in(name).savedAt(System.currentTimeMillis()))) {
                    case SAVED:
                        HookStatus.counted(FamilyNames.COMMENT_COPY, COUNT_SAVED);
                        Utils.showToastShort(name.isEmpty() ? L10n.t(context, "Comment saved")
                                : L10n.f(context, "Comment saved to %s", name));
                        break;
                    case ALREADY:
                        Utils.showToastShort(L10n.t(context, "Already in your saved comments"));
                        break;
                    default:
                        Utils.showToastShort(L10n.t(context, "Your saved comments are full"));
                        break;
                }
            } catch (Throwable failure) {
                feedback(failure);
            }
        }

        private void feedback(Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_COPY, HOOK, failure);
            try {
                Utils.showToastShort(L10n.t(context, "Couldn't save the comment"));
            } catch (Throwable feedback) {
                HookStatus.threw(FamilyNames.COMMENT_COPY, "save comment feedback", feedback);
            }
        }
    }

    /** The activity [context] belongs to, to ask which folder over, or null. */
    @Nullable
    private static Activity activityOf(@Nullable Context context) {
        for (int depth = 0; context != null && depth < 8; depth++) {
            if (context instanceof Activity) return (Activity) context;
            if (!(context instanceof ContextWrapper)) return null;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }
}
