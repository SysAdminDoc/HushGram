/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.function.LongSupplier;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.reels.ReelsTab;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;

/**
 * The post or reel a link just opened, which the filters then leave in.
 *
 * <p>A link to a reel or a post, from a browser or another app, comes to Instagram's URL launcher,
 * and the patch hands the launcher to {@link #launched} first thing in its onCreate. Instagram 460
 * then sends a reel link to the Reels tab with the reel first (an
 * {@code instagram://clips_home?short_url=} link), and on some accounts puts a post link's post at
 * the top of Home's feed. The filters read both places, so a reel Hide AI-labeled reels or Hide seen
 * reels takes out, or a post Hide videos takes out of Home, never showed. Each filter asks
 * {@link #keeps} about a post it would take out, and leaves it in when it's the one the link named,
 * for {@link #KEEP_MS} after the link came. Every other post is filtered as before.
 *
 * <p>The clips_home link's handler hands its link to {@link #inTab} as it reads whether the reel
 * opens on the Reels tab. While Hide the Reels tab or Favorites on the Reels tab sends that tab to
 * Home, the answer becomes no, which is Instagram's own route for a link whose reel opens over Home,
 * so the reel isn't lost with the tab.
 *
 * <p>A post is told by its shortcode, the media pk written in the URL alphabet, so the link's code
 * is all that's kept, and never logged. A private post's link carries a longer code that starts with
 * the post's own.
 *
 * <p>A link to a story, stories then the account's name then the story's media pk, is kept the same
 * way, as that pk's code, and only {@link #keepsStory} answers for it: Hide AI-labeled posts on Home
 * leaves that one story in its account's stories, and no post, reel or other story is kept for it.
 */
public final class OpenedLink {
    /** How long after a link came the item it named is left in, in milliseconds. */
    static final long KEEP_MS = 120_000L;

    /** The kind counted on a filter's route for the post it left in. */
    public static final String KEPT = "opened from a link";

    /** The shortest code taken as a post's: older posts have ten letters, newer ones eleven. */
    static final int SHORTEST_CODE = 8;

    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

    private static final Set<String> WEB_HOSTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "instagram.com", "www.instagram.com", "m.instagram.com", "instagr.am", "www.instagr.am")));

    /** The path parts a post's or a reel's code follows. */
    private static final Set<String> ITEM_PATHS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "p", "reel", "reels", "tv")));

    /** The path part a story's link starts with, before the account's name and the story's pk. */
    private static final String STORIES_PATH = "stories";

    /** What follows stories in a highlight's link, whose number isn't a story's pk. */
    private static final String HIGHLIGHTS_PATH = "highlights";

    /** A link's code, when it came, and whether it named a story rather than a post or a reel. */
    private static final class Held {
        final String code;
        final long at;
        final boolean story;

        Held(String code, long at, boolean story) {
            this.code = code;
            this.at = at;
            this.story = story;
        }
    }

    @Nullable
    private static volatile Held held;

    private static volatile Function<Object, String> idOf = InstagramMedia::mediaId;

    private static volatile LongSupplier clock = SystemClock::uptimeMillis;

    private OpenedLink() {
    }

    /**
     * Injected first thing in the URL launcher's onCreate. Keeps the code of the post, reel or story
     * its link names, or forgets the last one for a link that names none. Never throws.
     */
    public static void launched(@Nullable Activity activity) {
        try {
            Intent intent = activity == null ? null : activity.getIntent();
            boolean named = read(intent == null ? null : intent.getData());
            if (named) Logger.printDebug(() -> "Opened link: a link opened a post, a reel or a story");
        } catch (Throwable failure) {
            Logger.printException(() -> "Opened link: the launch link read failed", failure);
        }
    }

    /** Keeps the code of the post, reel or story [link] names, or forgets the last one; whether it named one. */
    private static boolean read(@Nullable Uri link) {
        String story = storyCodeIn(link);
        if (story != null) {
            held = new Held(story, clock.getAsLong(), true);
            return true;
        }
        String code = codeIn(link);
        hold(code);
        return code != null;
    }

    /**
     * Handed Instagram's answer to whether a clips_home link opens its reel on the Reels tab, 1 for
     * yes, with the link. Keeps the code of the reel the link names. Answers 0 when the link names a
     * reel and the Reels tab is sent to Home ({@link ReelsTab#linkOverHome}), so the reel opens over
     * Home, and the answer as it came otherwise. Never throws.
     */
    public static int inTab(int inTab, @Nullable Uri link) {
        try {
            if (link == null || !link.isHierarchical()) return inTab;
            String code = codeIn(link);
            if (code != null) hold(code);
            if (inTab == 0) return inTab;
            String list = link.getQueryParameter("media_list");
            if (code == null && (list == null || list.isEmpty())) return inTab;
            if (!ReelsTab.linkOverHome()) return inTab;
            Logger.printDebug(() -> "Opened link: the Reels tab is away, so the link's reel opens over Home");
            return 0;
        } catch (Throwable failure) {
            Logger.printException(() -> "Opened link: the reel link read failed", failure);
            return inTab;
        }
    }

    /** Whether a link opened a post or a reel within {@link #KEEP_MS}, a story's link not counted. Never throws. */
    public static boolean active() {
        Held link = held;
        return link != null && !link.story && fresh(link);
    }

    /**
     * Whether [media] is the post or reel a link opened within {@link #KEEP_MS}, which [filter] then
     * leaves in, counted on [route]. False after a story's link, for null and when anything goes
     * wrong. Never throws.
     */
    public static boolean keeps(@Nullable Object media, String route, String filter) {
        Held link = held;
        if (link == null || link.story || media == null) return false;
        try {
            return fresh(link) && left(link, idOf.apply(media), route, filter);
        } catch (Throwable failure) {
            Logger.printException(() -> "Opened link: the post's id read failed", failure);
            return false;
        }
    }

    /** {@link #keeps} for a post known by its media id, or by the media pk alone. Never throws. */
    public static boolean keepsId(@Nullable String mediaId, String route, String filter) {
        Held link = held;
        if (link == null || link.story || mediaId == null) return false;
        try {
            return fresh(link) && left(link, mediaId, route, filter);
        } catch (Throwable failure) {
            Logger.printException(() -> "Opened link: the post's id read failed", failure);
            return false;
        }
    }

    /**
     * Whether [media] is the story a link opened within {@link #KEEP_MS}, which [filter] then leaves
     * in, counted on [route]. Only that story, by its whole pk: no other story of its account, and
     * false after a post's or a reel's link, for null and when anything goes wrong. Never throws.
     */
    public static boolean keepsStory(@Nullable Object media, String route, String filter) {
        Held link = held;
        if (link == null || !link.story || media == null) return false;
        try {
            if (!fresh(link) || !link.code.equals(codeOfId(idOf.apply(media)))) return false;
            FeedFilterCounters.sawKind(route, KEPT);
            Logger.printDebug(() -> filter + ": left in the story a link opened");
            return true;
        } catch (Throwable failure) {
            Logger.printException(() -> "Opened link: the story's id read failed", failure);
            return false;
        }
    }

    private static boolean left(Held link, @Nullable String mediaId, String route, String filter) {
        if (!names(link.code, codeOfId(mediaId))) return false;
        FeedFilterCounters.sawKind(route, KEPT);
        Logger.printDebug(() -> filter + ": left in the post a link opened");
        return true;
    }

    private static boolean fresh(Held link) {
        long age = clock.getAsLong() - link.at;
        return age >= 0 && age <= KEEP_MS;
    }

    private static void hold(@Nullable String code) {
        held = code == null ? null : new Held(code, clock.getAsLong(), false);
    }

    /**
     * The code of the story [link] names: an Instagram web link to stories, the account's name, then
     * the story's media pk. Null for any other link, a highlight's among them, whose number isn't a
     * story's.
     */
    @Nullable
    static String storyCodeIn(@Nullable Uri link) {
        if (link == null || !link.isHierarchical()) return null;
        String scheme = lower(link.getScheme());
        if (!"http".equals(scheme) && !"https".equals(scheme)) return null;
        String host = lower(link.getHost());
        if (host == null || !WEB_HOSTS.contains(host)) return null;
        List<String> path = link.getPathSegments();
        if (path == null || path.size() < 3 || !STORIES_PATH.equals(lower(path.get(0)))) return null;
        if (HIGHLIGHTS_PATH.equals(lower(path.get(1)))) return null;
        String code = codeOfId(path.get(2));
        return code == null || code.length() < SHORTEST_CODE ? null : code;
    }

    /**
     * The code of the post or reel [link] names: the code after p, reel, reels or tv in an Instagram
     * web link, also behind a name as profiles share them, or a clips_home or media link's short_url,
     * media_id or id. Null for any other link, a share link among them, whose code only Instagram's
     * server can read.
     */
    @Nullable
    static String codeIn(@Nullable Uri link) {
        if (link == null || !link.isHierarchical()) return null;
        String scheme = lower(link.getScheme());
        String host = lower(link.getHost());
        if ("http".equals(scheme) || "https".equals(scheme)) {
            if (host == null || !WEB_HOSTS.contains(host)) return null;
            List<String> path = link.getPathSegments();
            if (path == null || path.isEmpty() || "share".equals(lower(path.get(0)))) return null;
            for (int at = 0; at < 2 && at + 1 < path.size(); at++) {
                if (ITEM_PATHS.contains(lower(path.get(at)))) return code(path.get(at + 1));
            }
            return null;
        }
        if (!"instagram".equals(scheme) || host == null) return null;
        String code = code(link.getQueryParameter("short_url"));
        if (code != null) return code;
        String id = link.getQueryParameter("media_id");
        if (id == null && ("media".equals(host) || host.startsWith("clips_home"))) id = link.getQueryParameter("id");
        return codeOfId(id);
    }

    /** [text] when it reads as a post's code, else null. */
    @Nullable
    static String code(@Nullable String text) {
        if (text == null) return null;
        String code = text.trim();
        if (code.length() < SHORTEST_CODE || code.length() > 64) return null;
        for (int at = 0; at < code.length(); at++) {
            if (ALPHABET.indexOf(code.charAt(at)) < 0) return null;
        }
        return code;
    }

    /**
     * The code of the post whose media id, {@code <media pk>_<owner's pk>}, or media pk alone, is
     * [mediaId], or null when it isn't one.
     */
    @Nullable
    static String codeOfId(@Nullable String mediaId) {
        if (mediaId == null) return null;
        int cut = mediaId.indexOf('_');
        String pk = (cut < 0 ? mediaId : mediaId.substring(0, cut)).trim();
        if (pk.isEmpty() || pk.length() > 19) return null;
        for (int at = 0; at < pk.length(); at++) {
            char digit = pk.charAt(at);
            if (digit < '0' || digit > '9') return null;
        }
        long number;
        try {
            number = Long.parseLong(pk);
        } catch (NumberFormatException tooLarge) {
            return null;
        }
        if (number <= 0) return null;
        StringBuilder code = new StringBuilder(11);
        while (number > 0) {
            code.append(ALPHABET.charAt((int) (number % 64)));
            number /= 64;
        }
        return code.reverse().toString();
    }

    /** Whether the code a link carried, [linked], names the post whose own code is [code]. */
    static boolean names(String linked, @Nullable String code) {
        if (code == null || code.length() < SHORTEST_CODE) return false;
        return linked.equals(code) || linked.length() > code.length() && linked.startsWith(code);
    }

    @Nullable
    private static String lower(@Nullable String text) {
        return text == null ? null : text.toLowerCase(Locale.ROOT);
    }

    /**
     * Reads a post's media id with [ids] and the time with [time], for tests, each back to Instagram's
     * own with null, and forgets the link.
     */
    public static void useForTests(@Nullable Function<Object, String> ids, @Nullable LongSupplier time) {
        idOf = ids != null ? ids : InstagramMedia::mediaId;
        clock = time != null ? time : SystemClock::uptimeMillis;
        held = null;
    }

    /** Keeps [link]'s code as a launch does, for tests. */
    public static void openForTests(@Nullable Uri link) {
        read(link);
    }
}
