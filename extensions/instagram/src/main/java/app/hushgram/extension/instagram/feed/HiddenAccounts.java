/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ToIntFunction;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Hidden accounts, under Hide suggested posts: the usernames whose posts Home and its Following
 * feed leave out ({@link FeedSuggestions#homeItem}), kept for each signed-in account.
 *
 * <p>The list is {@link Settings#HIDDEN_ACCOUNTS}, a line for each name: the id of the account it
 * was hidden for, a tab, and the username. Nothing else in HushGram keeps anything per account, and
 * Home's reads don't say whose Home they are, so the patch tells this class instead: first thing in
 * the constructor of Home's cache source, which Instagram makes once for each signed-in session, it
 * hands over that session ({@link #homeSession}). Its account is the one whose names Home leaves
 * out and the one settings shows and edits, and it's saved ({@link Settings#FEED_ACCOUNT}) so a
 * restart that opens settings before Home still edits that account's list. A name added before any
 * account was seen is kept with an empty id, hides nothing, and goes to the first account seen.
 *
 * <p>Two switches under the list keep one kind of a hidden account's posts in Home (#1056): its
 * reels and videos, or its photos and carousels, by the post's media_type ({@link #keepsKind}).
 *
 * <p>A username is matched the way Instagram writes them, in lower case, trimmed and without a
 * leading @. While HushGram is paused the list reads empty, so every post shows, and settings still
 * shows what you chose.
 */
public final class HiddenAccounts {
    /** Why a post from a hidden account was taken out, on Home's post types route. */
    static final String HIDDEN = "hidden account";

    /** The report's count of posts Hidden accounts took out of Home. */
    static final String REMOVED = "hidden account posts removed";

    /** The report's count of posts from hidden accounts kept for their kind, a reel or a photo (#1056). */
    static final String KEPT_BY_KIND = "hidden account posts kept for their kind";

    /** The report's count of posts from hidden accounts kept in Favorites. */
    static final String KEPT_IN_FAVORITES = "hidden account posts kept in Favorites";

    /** The longest username Instagram allows. */
    static final int MAX_LENGTH = 30;

    /** The request parameter naming the feed a page of Home is asked for. */
    static final String PAGINATION_SOURCE = "pagination_source";

    /** Favorites' paging source, its feed type's server value. */
    static final String FAVORITES = "favorites";

    /** Following's paging source, its feed type's server value. */
    static final String FOLLOWING_SOURCE = "following";

    /** The paging source of the last request for a page of Home, null for For you's. Tests clear it. */
    @Nullable
    private static volatile String lastSource;

    /** What the log last said about a request for a page of Home, so it's said again only when that changes. Tests clear it. */
    @Nullable
    private static volatile String loggedRequest;

    /** The account Home's cache source was last made for in this run. Null before one is. Tests clear it. */
    @Nullable
    static volatile String account;

    /** Held while the saved list is read, changed and saved back, so two edits never lose one another. */
    private static final Object EDIT = new Object();

    /** The names hidden for the account that last read them, kept until the list or the account changes. */
    private static volatile Snapshot snapshot;

    private HiddenAccounts() {
    }

    /** A parsed list and what it was parsed from. */
    private static final class Snapshot {
        final String text;
        final String account;
        final Set<String> names;

        Snapshot(String text, String account, Set<String> names) {
            this.text = text;
            this.account = account;
            this.names = names;
        }
    }

    /**
     * Whether a post from a hidden account stays because the page being read is Favorites' and
     * Keep hidden accounts in Favorites is on (#601). Favorites only holds accounts you picked.
     */
    static boolean keptInFavorites() {
        return Utils.settingsReady() && Settings.HIDDEN_IN_FAVORITES.get() && FAVORITES.equals(lastSource);
    }

    /**
     * Whether a post from a hidden account stays for its kind (#1056): a reel or video, by the post's
     * media_type, while Keep hidden accounts' reels is on, and a photo or carousel while Keep hidden
     * accounts' photos and carousels is on. Any other kind, a type that can't be read, or neither
     * switch on, and the post goes as it always did. Never throws.
     */
    static boolean keepsKind(Object item, ToIntFunction<Object> typeOf) {
        try {
            if (!Utils.settingsReady()) return false;
            boolean reels = Settings.HIDDEN_KEEP_REELS.get();
            boolean posts = Settings.HIDDEN_KEEP_POSTS.get();
            if (!reels && !posts) return false;
            int type = typeOf.applyAsInt(item);
            if (type == FeedSuggestions.VIDEO) return reels;
            return posts && (type == FeedSuggestions.PHOTO || type == FeedSuggestions.CAROUSEL);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_SUGGESTIONS, HIDDEN, failure);
            return false;
        }
    }

    /** Whether the page of Home being read is Favorites', as the last request for one said. */
    static boolean onFavorites() {
        return FAVORITES.equals(lastSource);
    }

    /** The paging source of the last request for a page of Home, or null for For you's first pages and before any. */
    @Nullable
    static String homeSource() {
        return lastSource;
    }

    /**
     * Injected where Instagram has built the parameters of a request for a page of Home, For you,
     * Following and Favorites alike, just before it copies them into the request. Notes the paging
     * source they carry, Favorites' when Home is on Favorites and none on For you. Home asks for one
     * page at a time, so the page parsed next is that request's. Never throws.
     */
    public static void homeRequest(@Nullable Map<?, ?> params) {
        try {
            Object source = params == null ? null : params.get(PAGINATION_SOURCE);
            lastSource = source instanceof String ? (String) source : null;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_SUGGESTIONS, "home request source", failure);
        }
    }

    /**
     * Injected in its place on builds whose request builder gets the paging source worked out as one
     * value and adds it to the request by itself (458), right before that add: the value is the
     * source, and none for For you. Instagram leaves a missing source out of the request, so anything
     * that isn't text reads as none here too. Never throws.
     */
    public static void homeRequestSource(@Nullable Object source) {
        try {
            lastSource = source instanceof String ? (String) source : null;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_SUGGESTIONS, "home request source", failure);
        }
    }

    /**
     * Injected in the same builder after {@link #homeRequest}, where it reads the request's extra
     * parameters. On 454 that's where Favorites' paging source rides when Home is on Favorites, so
     * a source found here wins over none in the parameters. The request's source is settled then,
     * and the log says which feed it leaves for each time that changes. Never throws.
     */
    public static void homeRequestExtras(@Nullable Map<?, ?> extras) {
        try {
            Object source = extras == null ? null : extras.get(PAGINATION_SOURCE);
            if (source instanceof String) lastSource = (String) source;
            noteRequest(lastSource, FollowingFeed.screenUp());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_SUGGESTIONS, "home request extras", failure);
        }
    }

    /**
     * Logs the feed a request for a page of Home leaves for, its paging [source], each time that or
     * whether one of Instagram's screens is up ([screen]) changes: Instagram asks for the top of
     * Home while it starts, before its first screen, and again once Home is up (#643).
     */
    private static void noteRequest(@Nullable String source, boolean screen) {
        String said = (source == null ? "with no paging source (For you)" : "for " + source)
                + (screen ? "" : ", while no Instagram screen is up");
        if (said.equals(loggedRequest)) return;
        loggedRequest = said;
        Logger.printDebug(() -> "Hidden accounts: Home's request leaves " + said);
    }

    /**
     * Injected first thing in the constructor of Home's cache source, with the session it's made
     * for. Keeps that session's account as the signed-in one, and saves it when the settings are
     * ready. Never waits for them and never throws.
     */
    public static void homeSession(Object session) {
        homeSession(session, HiddenAccounts::accountOf);
    }

    static void homeSession(Object session, Function<Object, String> idOf) {
        try {
            HookStatus.invoked(FamilyNames.FEED_SUGGESTIONS);
            if (session == null) return;
            String id = idOf.apply(session);
            if (id == null || id.isEmpty()) return;
            account = id;
            if (Utils.settingsReady()) {
                if (!id.equals(Settings.FEED_ACCOUNT.savedValue())) Settings.FEED_ACCOUNT.save(id);
                adoptPending(id);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_SUGGESTIONS, "home account", failure);
        }
    }

    /** Gives the names kept before any account was seen to [id], the first account seen. */
    private static void adoptPending(String id) {
        synchronized (EDIT) {
            String text = Settings.HIDDEN_ACCOUNTS.savedValue();
            if (text == null || text.isEmpty()) return;
            StringBuilder adopted = new StringBuilder();
            boolean any = false;
            for (String line : lines(text)) {
                String[] entry = entry(line);
                if (entry != null && entry[0].isEmpty()) {
                    line = id + "\t" + entry[1];
                    any = true;
                }
                if (adopted.length() > 0) adopted.append('\n');
                adopted.append(line);
            }
            if (any) Settings.HIDDEN_ACCOUNTS.save(adopted.toString());
        }
    }

    /**
     * The id of the account [session], Instagram's UserSession, is signed in to. The patch writes
     * the body, which calls the session's getUserId(). Null as built.
     */
    public static String accountOf(Object session) {
        return null;
    }

    /**
     * The username of whoever posted [media], a Media, or null when it doesn't say. The patch writes
     * the body, which reads the post's user and that user's username. Null as built.
     */
    public static String authorOfPost(Object media) {
        return null;
    }

    /** The signed-in account: Home's this run, else the one saved last, else "" when none has been seen. */
    static String current() {
        String id = account;
        if (id != null) return id;
        try {
            return Utils.settingsReady() ? Settings.FEED_ACCOUNT.savedValue() : "";
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_SUGGESTIONS, "saved account", failure);
            return "";
        }
    }

    /**
     * {@link #current()} for the download history, which keeps each account's saves apart: the
     * signed-in account's id, or "" when none has been seen. Never throws.
     */
    public static String signedInAccount() {
        return current();
    }

    /**
     * The names Home leaves out now: none while HushGram is paused or its settings aren't ready.
     * Parsed once per change of the list or the account. Never throws.
     */
    static Set<String> hidden() {
        try {
            if (!Utils.settingsReady()) return Collections.emptySet();
            String text = Settings.HIDDEN_ACCOUNTS.get();
            if (text == null || text.isEmpty()) return Collections.emptySet();
            String id = current();
            if (id.isEmpty()) return Collections.emptySet();
            Snapshot last = snapshot;
            if (last != null && last.text.equals(text) && last.account.equals(id)) return last.names;
            Set<String> names = Collections.unmodifiableSet(new LinkedHashSet<>(namesFor(text, id)));
            snapshot = new Snapshot(text, id, names);
            return names;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_SUGGESTIONS, "hidden accounts", failure);
            return Collections.emptySet();
        }
    }

    /** Whether [username], a post's author, is on the list Home leaves out now. */
    static boolean hides(@Nullable String username) {
        if (username == null) return false;
        Set<String> names = hidden();
        return !names.isEmpty() && names.contains(username.toLowerCase(Locale.ROOT));
    }

    /** The names hidden for the signed-in account as you chose them, paused or not, in the order added. */
    public static List<String> saved() {
        try {
            if (!Utils.settingsReady()) return Collections.emptyList();
            return namesFor(Settings.HIDDEN_ACCOUNTS.savedValue(), current());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_SUGGESTIONS, "hidden accounts", failure);
            return Collections.emptyList();
        }
    }

    /**
     * Hides the posts of [typed], a username as someone typed it, for the signed-in account. Answers
     * the name as kept, or null when [typed] isn't a username. A name already on the list is
     * answered as it is and isn't added twice.
     */
    @Nullable
    public static String add(String typed) {
        String name = username(typed);
        if (name == null || !Utils.settingsReady()) return null;
        synchronized (EDIT) {
            String id = current();
            String text = Settings.HIDDEN_ACCOUNTS.savedValue();
            if (namesFor(text, id).contains(name)) return name;
            String line = id + "\t" + name;
            Settings.HIDDEN_ACCOUNTS.save(text == null || text.isEmpty() ? line : text + "\n" + line);
        }
        Logger.printDebug(() -> "Hidden accounts: added a name");
        return name;
    }

    /** Shows [name]'s posts again for the signed-in account. */
    public static void remove(String name) {
        if (name == null || !Utils.settingsReady()) return;
        String wanted = name.toLowerCase(Locale.ROOT);
        synchronized (EDIT) {
            String id = current();
            StringBuilder kept = new StringBuilder();
            for (String line : lines(Settings.HIDDEN_ACCOUNTS.savedValue())) {
                String[] entry = entry(line);
                if (entry != null && entry[1].equals(wanted) && entry[0].equals(id)) continue;
                if (kept.length() > 0) kept.append('\n');
                kept.append(line);
            }
            Settings.HIDDEN_ACCOUNTS.save(kept.toString());
        }
        Logger.printDebug(() -> "Hidden accounts: removed a name");
    }

    /**
     * [typed] as a username: trimmed, without a leading @, in lower case. Null when what's left is
     * empty, longer than Instagram allows or has anything but letters, digits, dots and underscores.
     */
    @Nullable
    static String username(@Nullable String typed) {
        if (typed == null) return null;
        String name = typed.trim();
        while (name.startsWith("@")) name = name.substring(1).trim();
        name = name.toLowerCase(Locale.ROOT);
        if (name.isEmpty() || name.length() > MAX_LENGTH) return null;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.' || c == '_')) return null;
        }
        return name;
    }

    /** The names [text] keeps for [id] alone, each once, in the order added. */
    static List<String> namesFor(@Nullable String text, String id) {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (String line : lines(text)) {
            String[] entry = entry(line);
            if (entry != null && entry[0].equals(id)) names.add(entry[1]);
        }
        return new ArrayList<>(names);
    }

    private static List<String> lines(@Nullable String text) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) return lines;
        for (String line : text.split("\n")) {
            if (!line.trim().isEmpty()) lines.add(line);
        }
        return lines;
    }

    /** A line's account id and username, or null for a line that isn't one. */
    @Nullable
    private static String[] entry(String line) {
        int tab = line.indexOf('\t');
        String id = tab < 0 ? "" : line.substring(0, tab).trim();
        String name = username(tab < 0 ? line : line.substring(tab + 1));
        return name == null ? null : new String[] {id, name};
    }

    /** Forgets the account and the parsed list. Tests only, settings' tests included. */
    public static void resetForTests() {
        account = null;
        snapshot = null;
        lastSource = null;
        loggedRequest = null;
    }
}
