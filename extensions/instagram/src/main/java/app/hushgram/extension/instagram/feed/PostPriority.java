/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.stories.StoryPriority;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Post priority" patch (#1279).
 *
 * <p>The user keeps a list of usernames, typed the way Stories priority's list is ({@link StoryPriority#ranked}).
 * When a page of Home arrives, each new post from an account on the list moves to the top of that page, in the
 * order of the list, and everything else keeps the order Instagram sent. A post is new for a day after it was
 * posted ({@link #NEW_FOR_MS}), while you haven't liked it and it hasn't been moved up before, so a post is put
 * first once and Instagram's own placement applies to it after that. Ads and the rows that aren't a post of their
 * own (suggested accounts and posts, story rows, the caught up card) keep the slot they came in.
 *
 * <p>Only what the page already holds moves: nothing is asked of Instagram, and an account on the list with no
 * new post in the page changes nothing. Following and Favorites, which are in time order, keep their order.
 *
 * <p>The patch hands the page's list to {@link #order} right before Home's feed response parser keeps it, after
 * every filter has had its say about each item. Off, paused, an empty list, settings that aren't ready or anything
 * that throws give the list back as it came.
 */
public final class PostPriority {
    /** The count of posts put first, in the diagnostics report. */
    static final String MOVED = "posts put first";

    private static final String HOOK = "post priority";

    /** How long after it was posted a post counts as new. */
    static final long NEW_FOR_MS = 24L * 60 * 60 * 1000;

    /** A post dated up to this far after the phone's clock still counts, for a clock running a little slow. */
    static final long AHEAD_MS = 60L * 60 * 1000;

    /** The preferences file holding the posts already put first. Only this class writes it. */
    static final String FILE = "hushgram_post_priority";

    /** The key holding them: each post's id and when it was posted, in milliseconds, oldest first. */
    static final String KEY = "moved";

    /** How many posts put first are remembered at most. Each is forgotten anyway once it's no longer new. */
    static final int REMEMBERED = 500;

    /** Reads what decides a feed item; the patch-filled stubs outside tests. */
    interface Reader {
        /** The post the item carries in its own post field, or null for a row that isn't one. */
        @Nullable
        Object post(Object item);

        /** Whether the post is an ad. */
        boolean ad(Object post);

        /** The username of whoever posted it, or null. */
        @Nullable
        String account(Object post);

        /** When it was posted, in seconds since 1970, or null. */
        @Nullable
        Long postedAt(Object post);

        /** Whether you've liked it. */
        boolean likedIt(Object post);

        /** Its id, or null. */
        @Nullable
        String id(Object post);
    }

    /** The posts already put first. */
    interface Memory {
        boolean moved(String id);

        /** Remembers each of [posts], an id with when it was posted in milliseconds, at [now]. */
        void remember(Map<String, Long> posts, long now);
    }

    /** Now, in milliseconds. Tests stand in. */
    static volatile LongSupplier clock = System::currentTimeMillis;

    /** Where the posts put first are kept. Tests stand in. */
    static volatile Memory memory = new StoredMemory();

    /** The feed of Home a page is for, as {@link FeedSuggestions#homeFeed} tells it. Tests stand in. */
    static volatile Supplier<String> feed = FeedSuggestions::homeFeed;

    private static final Reader STUBS = new Reader() {
        @Override
        public Object post(Object item) {
            return itemPost(item);
        }

        @Override
        public boolean ad(Object post) {
            return sponsored(post) != 0;
        }

        @Override
        public String account(Object post) {
            return author(post);
        }

        @Override
        public Long postedAt(Object post) {
            return takenAt(post);
        }

        @Override
        public boolean likedIt(Object post) {
            return liked(post) != 0;
        }

        @Override
        public String id(Object post) {
            return mediaId(post);
        }
    };

    private PostPriority() {
    }

    /**
     * Put by the patch on the list of a page of Home, right before Home's feed response parser keeps it. Answers
     * [items] itself unless the page needs reordering, and a new list otherwise. Never throws.
     */
    public static List<Object> order(List<Object> items) {
        return orderWith(items, PostPriority::accountsWhenOn, STUBS, clock.getAsLong(), memory, feed);
    }

    static List<Object> orderWith(List<Object> items, Supplier<List<String>> accounts, Reader reader, long now,
            Memory moved, Supplier<String> feedOf) {
        try {
            if (items == null || items.size() < 2) return items;
            List<String> wanted = accounts.get();
            if (wanted.isEmpty()) return items;
            HookStatus.invoked(FamilyNames.POST_PRIORITY);
            String shown = feedOf.get();
            if (FollowingFeed.FOLLOWING.equals(shown) || FollowingFeed.FAVORITES.equals(shown)) return items;

            int size = items.size();
            int[] slots = new int[size];
            int count = 0;
            // The new posts from accounts on the list, with their place on it, and the rest of the posts.
            List<Object> first = new ArrayList<>();
            List<Integer> places = new ArrayList<>();
            List<Object> rest = new ArrayList<>();
            List<Object> posts = new ArrayList<>();
            Map<String, Long> putFirst = new LinkedHashMap<>();
            for (int index = 0; index < size; index++) {
                Object item = items.get(index);
                if (item == null) continue;
                Object post = reader.post(item);
                if (post == null || reader.ad(post)) continue;
                slots[count++] = index;
                posts.add(item);
                int place = place(post, wanted, reader, now, moved);
                String id = place < 0 ? null : reader.id(post);
                if (id == null || putFirst.containsKey(id)) {
                    rest.add(item);
                    continue;
                }
                putFirst.put(id, reader.postedAt(post) * 1000L);
                // By the list's order; two posts of one account stay in the order they came.
                int at = first.size();
                while (at > 0 && places.get(at - 1) > place) at--;
                first.add(at, item);
                places.add(at, place);
            }
            if (first.isEmpty()) return items;
            // Put first, even where it already was: from now on Instagram places it.
            moved.remember(putFirst, now);
            List<Object> sequence = new ArrayList<>(first);
            sequence.addAll(rest);
            if (sameOrder(sequence, posts)) return items;
            List<Object> ordered = new ArrayList<>(items);
            for (int index = 0; index < count; index++) ordered.set(slots[index], sequence.get(index));
            for (int index = 0; index < first.size(); index++) HookStatus.counted(FamilyNames.POST_PRIORITY, MOVED);
            int put = first.size();
            Logger.printDebug(() -> "Post priority: " + put + " new posts put first in a page of Home");
            return ordered;
        } catch (Throwable failure) {
            try {
                HookStatus.threw(FamilyNames.POST_PRIORITY, HOOK, failure);
            } catch (Throwable ignored) {
                // There is nowhere left to report a diagnostic failure.
            }
            return items;
        }
    }

    /**
     * The place on [wanted] of the account that posted [post] when the post is new: posted within
     * {@link #NEW_FOR_MS} of [now], not liked, and not put first before. -1 otherwise.
     */
    private static int place(Object post, List<String> wanted, Reader reader, long now, Memory moved) {
        String account = reader.account(post);
        if (account == null) return -1;
        int place = wanted.indexOf(account.trim().toLowerCase(Locale.ROOT));
        if (place < 0) return -1;
        Long posted = reader.postedAt(post);
        if (posted == null || posted <= 0) return -1;
        long age = now - posted * 1000L;
        if (age > NEW_FOR_MS || age < -AHEAD_MS) return -1;
        if (reader.likedIt(post)) return -1;
        String id = reader.id(post);
        return id == null || moved.moved(id) ? -1 : place;
    }

    private static boolean sameOrder(List<Object> one, List<Object> other) {
        for (int index = 0; index < one.size(); index++) {
            if (one.get(index) != other.get(index)) return false;
        }
        return true;
    }

    /** The list while the switch is on, read only once the settings are; empty while off or paused. */
    static List<String> accountsWhenOn() {
        if (!Utils.settingsReady() || !Settings.POST_PRIORITY.get()) return Collections.emptyList();
        return StoryPriority.ranked(Settings.POST_PRIORITY_ACCOUNTS.get());
    }

    /** The posts put first, kept in {@link #FILE} so a post isn't moved up again after a restart. */
    static final class StoredMemory implements Memory {
        private final Object lock = new Object();

        /** Each post's id and when it was posted, oldest put first first. Null until read. Guarded by {@link #lock}. */
        @Nullable
        private LinkedHashMap<String, Long> posts;

        /** The file, or a test's own. Null until Instagram has a context. Guarded by {@link #lock}. */
        @Nullable
        private SharedPreferences store;

        StoredMemory() {
        }

        StoredMemory(SharedPreferences store) {
            this.store = store;
        }

        @Override
        public boolean moved(String id) {
            synchronized (lock) {
                return read().containsKey(id);
            }
        }

        @Override
        public void remember(Map<String, Long> fresh, long now) {
            synchronized (lock) {
                LinkedHashMap<String, Long> all = read();
                for (Map.Entry<String, Long> post : fresh.entrySet()) {
                    all.remove(post.getKey());
                    all.put(post.getKey(), post.getValue());
                }
                // A post that's no longer new can't be put first again, so it needn't be remembered.
                Iterator<Map.Entry<String, Long>> each = all.entrySet().iterator();
                while (each.hasNext()) {
                    if (now - each.next().getValue() > NEW_FOR_MS) each.remove();
                }
                each = all.entrySet().iterator();
                while (all.size() > REMEMBERED && each.hasNext()) {
                    each.next();
                    each.remove();
                }
                SharedPreferences file = file();
                if (file == null) return;
                StringBuilder written = new StringBuilder();
                for (Map.Entry<String, Long> post : all.entrySet()) {
                    if (written.length() > 0) written.append(' ');
                    written.append(post.getKey()).append(':').append(post.getValue());
                }
                file.edit().putString(KEY, written.toString()).apply();
            }
        }

        /** The posts, read from the file the first time. Guarded by {@link #lock}. */
        private LinkedHashMap<String, Long> read() {
            if (posts != null) return posts;
            LinkedHashMap<String, Long> found = new LinkedHashMap<>();
            SharedPreferences file = file();
            String stored = file == null ? null : file.getString(KEY, null);
            if (stored != null) {
                for (String entry : stored.split(" ")) {
                    int colon = entry.lastIndexOf(':');
                    if (colon <= 0) continue;
                    try {
                        found.put(entry.substring(0, colon), Long.parseLong(entry.substring(colon + 1)));
                    } catch (NumberFormatException ignored) {
                        // A broken entry is left out; the post may be put first once more.
                    }
                }
            }
            // Before Instagram has a context there's no file yet, and what this run puts first still counts.
            posts = found;
            return found;
        }

        /** The preferences file, or null before Instagram has a context. Guarded by {@link #lock}. */
        @Nullable
        private SharedPreferences file() {
            if (store != null) return store;
            Context context = Utils.getContext();
            if (context == null) return null;
            store = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
            return store;
        }
    }

    // ------------------------------------------------------------------ what the patch fills in

    /** Filled by the patch: the post in a feed item's own post field, or null. Null as built. */
    public static Object itemPost(Object item) {
        return null;
    }

    /** Filled by the patch: 1 when a post carries ad details, 0 otherwise. 0 as built. */
    public static int sponsored(Object post) {
        return 0;
    }

    /** Filled by the patch: the username of a post's user, or null. Null as built. */
    public static String author(Object post) {
        return null;
    }

    /** Filled by the patch: a post's taken_at, in seconds since 1970, or null. Null as built. */
    public static Long takenAt(Object post) {
        return null;
    }

    /** Filled by the patch: 1 when a post's has_liked says so, 0 otherwise. 0 as built. */
    public static int liked(Object post) {
        return 0;
    }

    /** Filled by the patch: a post's id, or null. Null as built. */
    public static String mediaId(Object post) {
        return null;
    }
}
