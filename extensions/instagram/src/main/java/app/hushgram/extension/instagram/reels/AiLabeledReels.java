/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import app.hushgram.extension.instagram.feed.FeedSuggestions;
import app.hushgram.extension.instagram.misc.OpenedLink;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Hide AI-labeled reels" patch (#174).
 *
 * <p>It filters the same pages as {@link PaidPartnershipReels}: each page the Reels viewer's network
 * callback takes, already turned into clips items, with the viewer's module name. Only the Reels
 * tab's pages are filtered (see {@link PaidPartnershipReels#PICKED_BY_INSTAGRAM}), so a reel the user
 * opened from search, a profile, Saved or a message still plays.
 *
 * <p>A reel goes when its post's own AI label, the ai_label_info Instagram parsed from the page,
 * says to show the label and carries its text: should_read_attribution_label is TRUE and
 * attribution_label_text isn't empty. That's the test Instagram 451 makes before it shows the AI
 * label under a reel and logs it as "ai_content". This follows what the server attributes to the
 * post, not whether this account's rollout shows the label, so a reel whose label is held back
 * for this account, or whose creator is an AI account with its own label, goes too.
 *
 * <p>Everything else stays: a post with no label info, a label that doesn't say to show itself or
 * has no text, an item that isn't a reel. A label object alone, or the flag alone, isn't proof. No
 * caption, label text or picture is read for meaning, and AI content Instagram didn't label still
 * shows.
 *
 * <p>Hide AI-labeled posts on Home, under the same switch, takes the posts carrying that label out
 * of Home and the chain of posts Explore opens, by the same test ({@link #feedItem}). It also leaves
 * a story carrying the label out of its account's stories ({@link #story}), and the tiles carrying
 * it out of Explore's grid sections ({@link #labeledPost}, read by
 * {@link app.hushgram.extension.instagram.explore.ExploreGrid}).
 *
 * <p>A page where every reel would go keeps every item, so the viewer always has a reel to show,
 * and the report counts it. The viewer's data source adds those pages and inserts reels on its own,
 * so the same test runs there through {@link #added} and {@link #single}, keeping the reel the tab
 * opens on ({@link ReelsAdds}). Off, paused, before the settings are read, or when anything throws,
 * the list comes back as it came, the same list.
 */
public final class AiLabeledReels {
    /** The diagnostic counter route: the pages seen, and the items taken out of them. */
    static final String ROUTE = "AI-labeled reels";

    /** The counter route of the lists the viewer's data source adds. */
    static final String ADDED_ROUTE = "AI-labeled reels added";

    /** The counter route of the reels the viewer's adapter inserts one at a time. */
    static final String INSERTED_ROUTE = "AI-labeled reels inserted";

    /** The counter route of the posts the feed item helper reads, Home's and Explore's chain among them. */
    static final String FEED_ROUTE = "AI-labeled posts";

    /** The counter route of the stories an account's story list leaves out. */
    static final String STORY_ROUTE = "AI-labeled stories";

    /** The reason, and kind, of an item whose post carries Instagram's AI label. */
    static final String LABELED = "AI label";

    /** The kind counted for a page left whole because every reel in it matched. */
    static final String PAGE_KEPT = ReelsAdds.PAGE_KEPT;

    /** Reads what decides an item; the patch-filled stubs below outside tests. */
    interface Reader {
        /** The item's post, or null for anything that isn't a Reels item carrying one. */
        Object media(Object item);

        /** The post's ai_label_info, or null when it has none. */
        Object labelInfo(Object media);

        /** The label's should_read_attribution_label, or null when it doesn't say. */
        Boolean readsLabel(Object info);

        /** The label's attribution_label_text, or null when it has none. */
        String labelText(Object info);
    }

    private static final Reader PATCHED = new Reader() {
        @Override
        public Object media(Object item) {
            return AiLabeledReels.media(item);
        }

        @Override
        public Object labelInfo(Object media) {
            return AiLabeledReels.labelInfo(media);
        }

        @Override
        public Boolean readsLabel(Object info) {
            return AiLabeledReels.readsLabel(info);
        }

        @Override
        public String labelText(Object info) {
            return AiLabeledReels.labelText(info);
        }
    };

    private AiLabeledReels() {
    }

    /**
     * Injected where the Reels viewer's network callback takes a page, with the viewer's module
     * name. Answers a new list without the AI-labeled reels while the switch is on and the page is
     * for the Reels tab, and [items] itself when the viewer is any other, when nothing goes, when
     * every reel would, when the switch is off or paused, or when anything goes wrong. Never throws.
     */
    public static List<?> page(List<?> items, String module) {
        return page(items, module, PATCHED, AiLabeledReels::switchedOn);
    }

    static List<?> page(List<?> items, String module, Reader reader, BooleanSupplier on) {
        return filtered(items, module, ReelsAdds.PAGE, reader, on, ROUTE, "reels page", false);
    }

    /**
     * Injected first thing where the Reels viewer's data source adds a list, with its module name and
     * [held], how many items it holds already. Answers the list without its AI-labeled reels, keeping
     * the first reel while the viewer holds nothing and a list that would lose every reel while it
     * holds one ({@link ReelsAdds}), and [items] itself whenever {@link #page} would. A later add that
     * loses every reel has the viewer asked for its next page. Never throws.
     */
    public static List<?> added(List<?> items, String module, int held) {
        return added(items, module, held, PATCHED, AiLabeledReels::switchedOn);
    }

    static List<?> added(List<?> items, String module, int held, Reader reader, BooleanSupplier on) {
        return filtered(items, module, ReelsAdds.added(held), reader, on, ADDED_ROUTE, "reels items added", true);
    }

    /**
     * Injected first thing where the Reels viewer's adapter inserts one reel, with the data source's
     * module name and [held]. Answers 1 when the reel is AI-labeled and goes, so the insert answers
     * false as it does for a position it can't take, and 0 to let it in, the reel the viewer opens on
     * included. Never throws.
     */
    public static int single(Object item, String module, int held) {
        return single(item, module, held, PATCHED, AiLabeledReels::switchedOn);
    }

    static int single(Object item, String module, int held, Reader reader, BooleanSupplier on) {
        if (item == null) return 0;
        List<?> kept = filtered(Collections.singletonList(item), module, ReelsAdds.added(held), reader, on, INSERTED_ROUTE,
                "reels item inserted", false);
        return kept != null && kept.isEmpty() ? 1 : 0;
    }

    /**
     * [items] without the AI-labeled reels, counted under [route]; [where] names the hook when it
     * throws. [held] is {@link ReelsAdds#PAGE} for a page, or how many items the viewer holds already,
     * with [wholeBehindOpening] for a list add (see {@link ReelsAdds}).
     */
    private static List<?> filtered(List<?> items, String module, int held, Reader reader, BooleanSupplier on,
            String route, String where, boolean wholeBehindOpening) {
        if (items == null) return null;
        try {
            HookStatus.invoked(FamilyNames.AI_LABELED_REELS);
            if (!PaidPartnershipReels.pickedByInstagram(module)) return items;
            int size = items.size();
            FeedFilterCounters.sawList(route, size);
            if (size == 0 || !on.getAsBoolean()) return items;

            boolean[] labeled = new boolean[size];
            int matched = 0;
            int reels = 0;
            int at = 0;
            for (Object item : items) {
                if (at >= size) return items;
                Object media = item == null ? null : reader.media(item);
                boolean firstReel = media != null && reels == 0;
                if (media != null) reels++;
                boolean goes = media != null && labeled(media, reader);
                if (goes && ReelsAdds.keepsOpening(held, firstReel, route, "AI-labeled reels")) goes = false;
                if (goes && OpenedLink.keeps(media, route, "AI-labeled reels")) goes = false;
                if (goes) {
                    matched++;
                    FeedFilterCounters.sawKind(route, LABELED);
                }
                labeled[at++] = goes;
            }
            // A list that changed size while it was read isn't one this can rebuild.
            if (at != size) return items;
            if (matched == 0) return items;
            if (matched == reels) {
                if (ReelsAdds.keepsWhole(held, size, wholeBehindOpening, route, "AI-labeled reels")) return items;
                if (ReelsAdds.emptied(held, wholeBehindOpening, module, route, FamilyNames.AI_LABELED_REELS, "AI-labeled reels")) {
                    return items;
                }
            }

            List<Object> kept = new ArrayList<>(size - matched);
            at = 0;
            for (Object item : items) {
                if (!labeled[at++]) kept.add(item);
            }
            FeedFilterCounters.removed(route, matched, LABELED);
            int left = kept.size();
            int removed = matched;
            Logger.printDebug(() -> "AI-labeled reels: took " + removed + " of " + size + " reels out, " + left + " left");
            return kept;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.AI_LABELED_REELS, where, failure);
            return items;
        }
    }

    /**
     * Whether the post carrying [media] has Instagram's AI label: label info that says to show the
     * label, with text to show. Anything missing or unknown answers false.
     */
    static boolean labeled(Object media, Reader reader) {
        Object info = reader.labelInfo(media);
        if (info == null || !Boolean.TRUE.equals(reader.readsLabel(info))) return false;
        String text = reader.labelText(info);
        return text != null && text.length() != 0;
    }

    /** Whether the switch is on, read only once the settings are; false while paused. */
    static boolean switchedOn() {
        return Utils.settingsReady() && Settings.HIDE_AI_LABELED_REELS.get();
    }

    /**
     * Injected at each return of Instagram's feed item parse helper, which reads Home's posts, the
     * chain of posts Explore opens and the other feeds. Answers null for an item whose post carries
     * Instagram's AI label, by the same test {@link #page} makes, while Hide AI-labeled reels and
     * Hide AI-labeled posts on Home are both on, and [item] itself otherwise: an item with no post,
     * a post without the label, the switches off or paused, or anything thrown. Home asks for its
     * next page when a page comes out short ({@link app.hushgram.extension.instagram.feed.HomeNextPage}).
     * Never throws.
     */
    public static Object feedItem(Object item) {
        return feedItem(item, AiLabeledReels::feedPost, PATCHED, AiLabeledReels::postsSwitchedOn);
    }

    static Object feedItem(Object item, Function<Object, Object> postOf, Reader reader, BooleanSupplier on) {
        if (item == null) return null;
        try {
            HookStatus.invoked(FamilyNames.AI_LABELED_REELS);
            if (!on.getAsBoolean()) return item;
            Object post = postOf.apply(item);
            if (post == null || !labeled(post, reader)) return item;
            if (OpenedLink.keeps(post, FEED_ROUTE, "AI-labeled posts")) return item;
            FeedFilterCounters.removed(FEED_ROUTE, 1, LABELED);
            FeedSuggestions.followingTook(LABELED);
            Logger.printDebug(() -> "AI-labeled posts: took a post out of a feed");
            return null;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.AI_LABELED_REELS, "feed item", failure);
            return item;
        }
    }

    /** Whether both switches are on, read only once the settings are; false while paused. */
    static boolean postsSwitchedOn() {
        return switchedOn() && Settings.HIDE_AI_LABELED_POSTS.get();
    }

    /**
     * Injected in the loop where Instagram builds an account's stories from its posts, with each
     * post as the loop takes it. Answers 1 for a story carrying Instagram's AI label, by the same
     * test {@link #page} makes, while Hide AI-labeled reels and Hide AI-labeled posts on Home are both
     * on, and the loop then leaves it out the way it leaves out a story it doesn't show, noting its
     * time so the ring's seen state stays right. Answers 0 otherwise, and for the story a link just
     * opened ({@link OpenedLink#keepsStory}). Never throws.
     */
    public static int story(Object media) {
        return story(media, PATCHED, AiLabeledReels::postsSwitchedOn);
    }

    static int story(Object media, Reader reader, BooleanSupplier on) {
        if (media == null) return 0;
        try {
            HookStatus.invoked(FamilyNames.AI_LABELED_REELS);
            if (!on.getAsBoolean() || !labeled(media, reader)) return 0;
            if (OpenedLink.keepsStory(media, STORY_ROUTE, "AI-labeled stories")) return 0;
            FeedFilterCounters.removed(STORY_ROUTE, 1, LABELED);
            Logger.printDebug(() -> "AI-labeled posts: left a story out");
            return 1;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.AI_LABELED_REELS, "story", failure);
            return 0;
        }
    }

    /**
     * Whether Explore's grid leaves out its posts carrying Instagram's AI label: Hide AI-labeled
     * reels and Hide AI-labeled posts on Home both on. Read only once the settings are; false while
     * paused. Never throws.
     */
    public static boolean hidesLabeledPosts() {
        try {
            return postsSwitchedOn();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.AI_LABELED_REELS, "explore switch", failure);
            return false;
        }
    }

    /**
     * Whether an Explore grid tile's post carries Instagram's AI label, by the same test
     * {@link #page} makes. False for null, before the patch fills the label stubs, or when
     * anything throws. Never throws.
     */
    public static boolean labeledPost(Object media) {
        if (media == null) return false;
        try {
            return labeled(media, PATCHED);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.AI_LABELED_REELS, "explore tile", failure);
            return false;
        }
    }

    /**
     * The post a feed item carries, or null for an item with none. The patch writes the body, which
     * reads the item's post field. Null as built.
     */
    public static Object feedPost(Object item) {
        return null;
    }

    /**
     * The post a Reels item carries, or null for anything else. The patch writes the body, which
     * checks the item is Instagram's clips item and reads its one post field. Null as built.
     */
    public static Object media(Object item) {
        return null;
    }

    /**
     * A post's ai_label_info, or null when it has none. The patch writes the body, which calls the
     * post's getter for that field. Null as built.
     */
    public static Object labelInfo(Object media) {
        return null;
    }

    /**
     * A label's should_read_attribution_label, or null when it doesn't say. The patch writes the
     * body, which calls the label's getter for that field. Null as built.
     */
    public static Boolean readsLabel(Object info) {
        return null;
    }

    /**
     * A label's attribution_label_text, or null when it has none. The patch writes the body, which
     * calls the label's getter for that field. Null as built.
     */
    public static String labelText(Object info) {
        return null;
    }
}
