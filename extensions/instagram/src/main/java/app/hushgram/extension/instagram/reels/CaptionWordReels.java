/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.misc.OpenedLink;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Hide reels by caption words" patch (#192).
 *
 * <p>It filters the same pages as {@link PaidPartnershipReels} and {@link AiLabeledReels}: each page
 * the Reels viewer's network callback takes, already turned into clips items, with the viewer's
 * module name. Only the Reels tab's pages are filtered, so a reel the user opened from search, a
 * profile, Saved or a message still plays.
 *
 * <p>The list is the words and phrases typed under the switch, split at commas and new lines, as
 * Hushfeed's Blocked caption words are, so a list from there pastes in as it is. A reel goes when
 * its caption, the post's own words with their hashtags, holds one of them, whatever the case. An
 * {@code @name} in the list also takes out that account's own reels, the author read through the
 * post's user and its username (#807). A reel with no caption from an account not named stays.
 * With Blocked words as regular expressions on, each entry is matched as a pattern instead
 * ({@link CaptionWordPatterns}, #883). With Also on Home on, Home's posts are matched against the same list
 * ({@link app.hushgram.extension.instagram.feed.FeedSuggestions#homeItem}), with Also in comments
 * on, so is each comment in a post's comments as its row is built ({@link #dropsComment}), and with
 * Also in search on, so are the posts in the Explore grid and under search results
 * ({@link CaptionWordSearch}).
 *
 * <p>A page where every reel would go keeps every item, so the viewer always has a reel to show,
 * and the report counts it. The viewer's data source adds those pages and inserts reels on its own,
 * so the same test runs there through {@link #added} and {@link #single}, keeping the reel the tab
 * opens on ({@link ReelsAdds}). Off, paused, with an empty list, before the settings are read, or
 * when anything throws, the list comes back as it came, the same list.
 */
public final class CaptionWordReels {
    /** The diagnostic counter route: the pages seen, and the items taken out of them. */
    static final String ROUTE = "Caption word reels";

    /** The diagnostic counter route for comments left out of a post's comments (#807). */
    static final String COMMENT_ROUTE = "Caption word comments";

    /** The reason, and kind, of an item whose caption holds a blocked word. */
    static final String BLOCKED = "blocked word";

    /** The reason, and kind, of an item whose caption is in a language that isn't kept (#495). */
    static final String OTHER_LANGUAGE = "other language";

    /** The counter route of the lists the viewer's data source adds. */
    static final String ADDED_ROUTE = "Caption word reels added";

    /** The counter route of the reels the viewer's adapter inserts one at a time. */
    static final String INSERTED_ROUTE = "Caption word reels inserted";

    /** The kind counted for a page left whole because every reel in it matched. */
    static final String PAGE_KEPT = ReelsAdds.PAGE_KEPT;

    /** Reads what decides an item; the patch-filled stub and the caption bridges outside tests. */
    interface Reader {
        /** The item's post, or null for anything that isn't a Reels item carrying one. */
        Object media(Object item);

        /** The post's caption text, or null when it has none. */
        String caption(Object media);

        /** The username of whoever posted it, or null when it can't be read (#807). */
        default String author(Object media) {
            return null;
        }
    }

    static final Reader PATCHED = new Reader() {
        @Override
        public Object media(Object item) {
            return CaptionWordReels.media(item);
        }

        @Override
        public String caption(Object media) {
            Object caption = InstagramMedia.caption(media);
            return caption == null ? null : InstagramMedia.captionText(caption);
        }

        @Override
        public String author(Object media) {
            Object owner = InstagramMedia.owner(media);
            return owner == null ? null : InstagramMedia.username(owner);
        }
    };

    /** The last list read and the words it splits into, so a page doesn't split it again. */
    private static volatile WordList parsed;

    /**
     * The words of one stored list, which also reads that list as patterns for Blocked words as
     * regular expressions (#883), the first time they're asked for.
     */
    static final class WordList extends AbstractList<String> {
        final String stored;
        private final List<String> words;
        private volatile CaptionWordPatterns patterns;

        WordList(String stored, List<String> words) {
            this.stored = stored;
            this.words = words;
        }

        @Override
        public String get(int index) {
            return words.get(index);
        }

        @Override
        public int size() {
            return words.size();
        }

        CaptionWordPatterns patterns() {
            CaptionWordPatterns known = patterns;
            if (known == null) {
                known = CaptionWordPatterns.of(stored);
                patterns = known;
            }
            return known;
        }
    }

    private CaptionWordReels() {
    }

    /**
     * Injected where the Reels viewer's network callback takes a page, with the viewer's module
     * name. Answers a new list without the reels whose caption holds a blocked word while the switch
     * is on and the page is for the Reels tab, and [items] itself when the viewer is any other, when
     * nothing goes, when every reel would, when the switch is off, paused or has no words, or when
     * anything goes wrong. Never throws.
     */
    public static List<?> page(List<?> items, String module) {
        return page(items, module, PATCHED, CaptionWordReels::wordsWhenOn, CaptionLanguage::ruleWhenOn);
    }

    static List<?> page(List<?> items, String module, Reader reader, Supplier<List<String>> words) {
        return page(items, module, reader, words, () -> null);
    }

    static List<?> page(List<?> items, String module, Reader reader, Supplier<List<String>> words,
                        Supplier<CaptionLanguage.Rule> language) {
        return filtered(items, module, ReelsAdds.PAGE, reader, words, language, ROUTE, "reels page", false);
    }

    /**
     * Injected first thing where the Reels viewer's data source adds a list, with its module name and
     * [held], how many items it holds already. Answers the list without the reels {@link #page} would
     * take out, keeping the first reel while the viewer holds nothing and a list that would lose every
     * reel while it holds one ({@link ReelsAdds}). A later add that loses every reel has the viewer
     * asked for its next page. Never throws.
     */
    public static List<?> added(List<?> items, String module, int held) {
        return added(items, module, held, PATCHED, CaptionWordReels::wordsWhenOn, CaptionLanguage::ruleWhenOn);
    }

    static List<?> added(List<?> items, String module, int held, Reader reader, Supplier<List<String>> words,
                         Supplier<CaptionLanguage.Rule> language) {
        return filtered(items, module, ReelsAdds.added(held), reader, words, language, ADDED_ROUTE,
                "reels items added", true);
    }

    /**
     * Injected first thing where the Reels viewer's adapter inserts one reel, with the data source's
     * module name and [held]. Answers 1 when the reel goes, so the insert answers false as it does for
     * a position it can't take, and 0 to let it in, the reel the viewer opens on included. Never throws.
     */
    public static int single(Object item, String module, int held) {
        return single(item, module, held, PATCHED, CaptionWordReels::wordsWhenOn, CaptionLanguage::ruleWhenOn);
    }

    static int single(Object item, String module, int held, Reader reader, Supplier<List<String>> words,
                      Supplier<CaptionLanguage.Rule> language) {
        if (item == null) return 0;
        List<?> kept = filtered(Collections.singletonList(item), module, ReelsAdds.added(held), reader, words, language,
                INSERTED_ROUTE, "reels item inserted", false);
        return kept != null && kept.isEmpty() ? 1 : 0;
    }

    /**
     * [items] without the reels whose caption or author matches, counted under [route]; [where] names
     * the hook when it throws. [held] is {@link ReelsAdds#PAGE} for a page, or how many items the
     * viewer holds already, with [wholeBehindOpening] for a list add (see {@link ReelsAdds}).
     */
    private static List<?> filtered(List<?> items, String module, int held, Reader reader, Supplier<List<String>> words,
                                    Supplier<CaptionLanguage.Rule> language, String route, String where,
                                    boolean wholeBehindOpening) {
        if (items == null) return null;
        try {
            HookStatus.invoked(FamilyNames.CAPTION_WORD_REELS);
            if (!PaidPartnershipReels.pickedByInstagram(module)) return items;
            int size = items.size();
            FeedFilterCounters.sawList(route, size);
            if (size == 0) return items;
            List<String> blocked = words.get();
            CaptionLanguage.Rule other = language.get();
            if (blocked.isEmpty() && other == null) return items;
            boolean accounts = namesAccounts(blocked);

            boolean[] goes = new boolean[size];
            Object[] blockedMedia = new Object[size];
            String[] blockedCaption = new String[size];
            int matched = 0;
            int foreign = 0;
            int reels = 0;
            int at = 0;
            for (Object item : items) {
                if (at >= size) return items;
                Object media = item == null ? null : reader.media(item);
                boolean firstReel = media != null && reels == 0;
                if (media != null) reels++;
                String caption = media == null ? null : reader.caption(media);
                boolean hit = holdsAny(caption, blocked)
                        || accounts && media != null && postedByAny(reader.author(media), blocked);
                boolean foreignHit = !hit && other != null && other.isOther(caption);
                if ((hit || foreignHit) && (ReelsAdds.keepsOpening(held, firstReel, route, "Caption word reels")
                        || OpenedLink.keeps(media, route, "Caption word reels"))) {
                    hit = false;
                    foreignHit = false;
                }
                if (hit) {
                    matched++;
                    blockedMedia[at] = media;
                    blockedCaption[at] = caption;
                    FeedFilterCounters.sawKind(route, BLOCKED);
                } else if (foreignHit) {
                    matched++;
                    foreign++;
                    FeedFilterCounters.sawKind(route, OTHER_LANGUAGE);
                }
                goes[at++] = hit || foreignHit;
            }
            // A list that changed size while it was read isn't one this can rebuild.
            if (at != size) return items;
            if (matched == 0) return items;
            if (matched == reels) {
                if (ReelsAdds.keepsWhole(held, size, wholeBehindOpening, route, "Caption word reels")) return items;
                if (ReelsAdds.emptied(held, wholeBehindOpening, module, route, FamilyNames.CAPTION_WORD_REELS, "Caption word reels")) {
                    return items;
                }
            }

            List<Object> kept = new ArrayList<>(size - matched);
            at = 0;
            for (Object item : items) {
                if (!goes[at++]) kept.add(item);
            }
            for (int i = 0; i < size; i++) {
                if (blockedMedia[i] != null) {
                    CaptionWordStats.hidden(accounts ? reader.author(blockedMedia[i]) : null, blockedCaption[i]);
                }
            }
            if (matched - foreign > 0) FeedFilterCounters.removed(route, matched - foreign, BLOCKED);
            if (foreign > 0) FeedFilterCounters.removed(route, foreign, OTHER_LANGUAGE);
            int left = kept.size();
            int removed = matched;
            int languages = foreign;
            Logger.printDebug(() -> "Caption word reels: took " + removed + " of " + size + " reels out ("
                    + languages + " in another language), " + left + " left");
            return kept;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CAPTION_WORD_REELS, where, failure);
            return items;
        }
    }

    /**
     * Whether [caption] holds one of [words], which are already lower case. No caption holds nothing.
     * With Blocked words as regular expressions on, the stored list's entries are matched as
     * patterns instead (#883).
     */
    public static boolean holdsAny(String caption, List<String> words) {
        if (caption == null || caption.isEmpty()) return false;
        if (words instanceof WordList && patternsOn()) return ((WordList) words).patterns().holdsAny(caption);
        String text = caption.toLowerCase(Locale.ROOT);
        for (String word : words) {
            if (text.contains(word)) return true;
        }
        return false;
    }

    /** Whether [words], already lower case, name an account: an @ and at least one more character (#807). */
    public static boolean namesAccounts(List<String> words) {
        for (String word : words) {
            if (word.length() > 1 && word.charAt(0) == '@') return true;
        }
        return false;
    }

    /**
     * Whether [author], a username, is one of the accounts [words] name as {@code @name}, whatever the
     * case and with or without its own @ (#807). An unknown author is nobody's.
     */
    public static boolean postedByAny(String author, List<String> words) {
        if (author == null) return false;
        String name = author.trim().toLowerCase(Locale.ROOT);
        if (name.startsWith("@")) name = name.substring(1);
        if (name.isEmpty()) return false;
        for (String word : words) {
            if (word.length() == name.length() + 1 && word.charAt(0) == '@' && word.endsWith(name)) return true;
        }
        return false;
    }

    /**
     * The words in a stored list, lower case: split at commas and new lines, each one trimmed, the
     * empty ones and repeats left out, in the order they were typed.
     */
    public static List<String> words(String stored) {
        if (stored == null || stored.trim().isEmpty()) return Collections.emptyList();
        List<String> words = new ArrayList<>();
        for (String piece : stored.split("[,\\n\\r]")) {
            String word = piece.trim().toLowerCase(Locale.ROOT);
            if (!word.isEmpty() && !words.contains(word)) words.add(word);
        }
        return Collections.unmodifiableList(words);
    }

    /** The words of the stored list, split again only when the list changes. */
    static WordList cached(String stored) {
        WordList known = parsed;
        if (known != null && Objects.equals(known.stored, stored)) return known;
        WordList words = new WordList(stored, words(stored));
        parsed = words;
        return words;
    }

    /** Whether Blocked words as regular expressions is on (#883): off while paused and before the settings are read. */
    static boolean patternsOn() {
        return Utils.settingsReady() && Settings.CAPTION_WORDS_AS_PATTERNS.get();
    }

    /**
     * The entries of [stored] that Blocked words as regular expressions matches as plain words, as
     * typed: those that aren't a valid pattern or could keep the matcher busy (#883).
     */
    public static List<String> notPatterns(String stored) {
        return cached(stored).patterns().notPatterns;
    }

    /** The blocked words while the switch is on, read only once the settings are; none while paused or off. */
    static List<String> wordsWhenOn() {
        if (!Utils.settingsReady() || !Settings.HIDE_CAPTION_WORD_REELS.get()) return Collections.emptyList();
        return cached(Settings.REELS_BLOCKED_WORDS.get());
    }

    /**
     * The blocked words Home's posts are matched against: the list while the switch and its Also on
     * Home are both on, and none while either is off, while paused or before the settings are read.
     */
    public static List<String> homeWordsWhenOn() {
        if (!Utils.settingsReady() || !Settings.HIDE_CAPTION_WORD_HOME.get()) return Collections.emptyList();
        return wordsWhenOn();
    }

    /**
     * The blocked words a post's comments are matched against (#807): the list while the switch and
     * its Also in comments are both on, and none while either is off, while paused or before the
     * settings are read.
     */
    static List<String> commentWordsWhenOn() {
        if (!Utils.settingsReady() || !Settings.HIDE_CAPTION_WORD_COMMENTS.get()) return Collections.emptyList();
        return wordsWhenOn();
    }

    /**
     * The blocked words the Explore grid's and search results' posts are matched against (#807): the
     * list while the switch and its Also in search are both on, and none while either is off, while
     * paused or before the settings are read.
     */
    static List<String> searchWordsWhenOn() {
        if (!Utils.settingsReady() || !Settings.HIDE_CAPTION_WORD_SEARCH.get()) return Collections.emptyList();
        return wordsWhenOn();
    }

    /**
     * Asked first thing as each comment's row is built (#807): whether the comment's words and
     * author are read at all. Never throws.
     */
    public static boolean commentsOn() {
        try {
            return !commentWordsWhenOn().isEmpty();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CAPTION_WORD_REELS, "comment rows", failure);
            return false;
        }
    }

    /**
     * Whether a comment gets no row in a post's comments (#807): [text], its words, hold one from the
     * list, or the list names [user], who wrote it, with an @name. A reply is a row of its own, and a
     * hidden comment's replies go with it. No while Also in comments is off and on any failure. Never
     * throws.
     */
    public static boolean dropsComment(String text, Object user) {
        return dropsComment(text, user, InstagramMedia::username, CaptionWordReels::commentWordsWhenOn);
    }

    static boolean dropsComment(String text, Object user, Function<Object, String> username,
                                Supplier<List<String>> words) {
        try {
            List<String> blocked = words.get();
            if (blocked.isEmpty()) return false;
            boolean hit = holdsAny(text, blocked)
                    || user != null && namesAccounts(blocked) && postedByAny(username.apply(user), blocked);
            if (!hit) return false;
            CaptionWordStats.hidden(user != null && namesAccounts(blocked) ? username.apply(user) : null, text);
            FeedFilterCounters.removed(COMMENT_ROUTE, 1, BLOCKED);
            Logger.printDebug(() -> "Caption word comments: left a comment out of a post's comments");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CAPTION_WORD_REELS, "comment row", failure);
            return false;
        }
    }

    /**
     * The post a Reels item carries, or null for anything else. The patch writes the body, which
     * checks the item is Instagram's clips item and reads its one post field. Null as built.
     */
    public static Object media(Object item) {
        return null;
    }
}
