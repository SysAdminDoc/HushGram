/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.function.BiFunction;
import java.util.function.Function;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Swipe through saved reels (#983): a reel opened in the Reels viewer from the feed of your saved
 * posts, All posts or a collection's Saved posts, swipes on through the reels saved there and stops
 * at the last one, the way the Saved reels tab's viewer does.
 *
 * <p>Saved > All posts and a collection's Saved posts open a vertical feed of the saved items, where a
 * reel plays inline. Its Watch more reels, and a tap that opens the reel, build the Reels viewer as
 * any feed post's (where it was opened SAVE_COLLECTION, the module feed_contextual_saved_collections,
 * the feed's ranking token, auto advance and the Watch more reels action), so that viewer starts on a
 * reel Instagram picks and every swipe is another of its picks. The Saved reels tab instead opens
 * CLIPS_SAVED_TAB with the collection's id, which pages through the collection's saved reels. Every
 * feed post builds its viewer through one factory, so the patch hands this class the factory's
 * fragment as it starts ({@link #opening(Object)}) and the builder it made as it answers
 * ({@link #opened(Object)}), and a viewer opened from the saved feed is built again as the Saved
 * reels tab's, on the same reel, with the id of the collection the feed shows.
 *
 * <p>The patch writes the bridges reading the builder, the fragment's saved feed config and its
 * collection, and building the saved viewer.
 */
public final class SavedReels {
    /** The name of Instagram's viewer source for a reel opened from the saved feed. */
    static final String SAVED_FEED_SOURCE = "SAVE_COLLECTION";

    /** The analytics module of the feed All posts and a collection's Saved posts open. */
    static final String SAVED_FEED_MODULE = "feed_contextual_saved_collections";

    /** The id, and the type's name, of All posts, the collection of everything saved. */
    static final String ALL_POSTS = "ALL_MEDIA_AUTO_COLLECTION";

    /** Counted for each viewer built again as the Saved reels tab's. */
    static final String REOPENED = "viewer reopened as saved";

    /** Counted for each viewer from the saved feed left as Instagram built it, for want of the collection's id. */
    static final String NO_COLLECTION = "saved feed viewer left alone, no collection id";

    /** The fragment the factory was handed, from its start to its answer, on the thread building the viewer. */
    private static final ThreadLocal<WeakReference<Object>> OPENING = new ThreadLocal<>();

    /** How a builder, a fragment and a saved feed config are read and the saved viewer built: the bridges, or a test's. */
    private static volatile Function<Object, Object> sources = SavedReels::viewerSource;
    private static volatile Function<Object, String> modules = SavedReels::viewerModule;
    private static volatile Function<Object, Object> feeds = SavedReels::feedConfig;
    private static volatile Function<Object, String> ids = SavedReels::collectionId;
    private static volatile Function<Object, Object> types = SavedReels::collectionType;
    private static volatile BiFunction<Object, String, Object> viewers = SavedReels::savedViewer;

    private SavedReels() {
    }

    /**
     * Injected at the start of the factory every feed post builds its Reels viewer with, with the
     * fragment it was handed, which the factory's later code writes over.
     */
    public static void opening(Object fragment) {
        if (fragment == null || !Settings.SWIPE_SAVED_REELS.get()) {
            OPENING.remove();
            return;
        }
        OPENING.set(new WeakReference<>(fragment));
    }

    /**
     * Injected where that factory answers the viewer's builder. A builder for a reel opened from the
     * saved feed comes back as the Saved reels tab's on the same reel, with the feed's collection;
     * any other comes back as it was.
     */
    public static Object opened(Object builder) {
        WeakReference<Object> held = OPENING.get();
        OPENING.remove();
        if (builder == null || !Settings.SWIPE_SAVED_REELS.get()) return builder;
        try {
            HookStatus.invoked(FamilyNames.SAVED_REELS_SWIPE);
            if (!SAVED_FEED_SOURCE.equals(nameOf(sources.apply(builder)))) return builder;
            if (!SAVED_FEED_MODULE.equals(modules.apply(builder))) return builder;
            Object fragment = held == null ? null : held.get();
            Object feed = fragment == null ? null : feeds.apply(fragment);
            String collection = feed == null ? null : ids.apply(feed);
            if (isEmpty(collection) && feed != null && ALL_POSTS.equals(nameOf(types.apply(feed)))) {
                collection = ALL_POSTS;
            }
            if (isEmpty(collection)) {
                HookStatus.counted(FamilyNames.SAVED_REELS_SWIPE, NO_COLLECTION);
                Logger.printDebug(() -> "Saved reels: a reel from the saved feed keeps Instagram's viewer, "
                        + "its collection's id isn't there");
                return builder;
            }
            Object saved = viewers.apply(builder, collection);
            if (saved == null) return builder;
            HookStatus.counted(FamilyNames.SAVED_REELS_SWIPE, REOPENED);
            String shown = collection;
            Logger.printDebug(() -> "Saved reels: a reel from the saved feed opens as the Saved reels tab's, "
                    + "collection " + shown);
            return saved;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SAVED_REELS_SWIPE, "saved reels viewer", failure);
            return builder;
        }
    }

    /** The name of [constant] when it's an enum's, or null. */
    @Nullable
    private static String nameOf(@Nullable Object constant) {
        return constant instanceof Enum ? ((Enum<?>) constant).name() : null;
    }

    private static boolean isEmpty(@Nullable String text) {
        return text == null || text.isEmpty();
    }

    /** Where the viewer [builder] builds was opened, its ClipsViewerSource. The patch writes it. */
    public static Object viewerSource(Object builder) {
        return null;
    }

    /** The analytics module name [builder] keeps for its viewer. The patch writes it. */
    public static String viewerModule(Object builder) {
        return null;
    }

    /** The contextual feed config in [fragment]'s arguments, or null. The patch writes it. */
    public static Object feedConfig(Object fragment) {
        return null;
    }

    /** The id of the collection [feed] shows when it's the saved feed's config, or null. The patch writes it. */
    public static String collectionId(Object feed) {
        return null;
    }

    /** The type of the collection [feed] shows when it's the saved feed's config, or null. The patch writes it. */
    public static Object collectionType(Object feed) {
        return null;
    }

    /**
     * A new builder of the Saved reels tab's viewer (CLIPS_SAVED_TAB) on [builder]'s reel and session,
     * paging through [collection] with no grid of its own. The patch writes it.
     */
    public static Object savedViewer(Object builder, String collection) {
        return null;
    }

    /** Reads with [sources] to [viewers] in place of the bridges, for tests. */
    static void readWith(Function<Object, Object> sources, Function<Object, String> modules, Function<Object, Object> feeds,
            Function<Object, String> ids, Function<Object, Object> types, BiFunction<Object, String, Object> viewers) {
        SavedReels.sources = sources;
        SavedReels.modules = modules;
        SavedReels.feeds = feeds;
        SavedReels.ids = ids;
        SavedReels.types = types;
        SavedReels.viewers = viewers;
    }

    /** Puts the bridges back after {@link #readWith}. */
    static void readWithBridges() {
        readWith(SavedReels::viewerSource, SavedReels::viewerModule, SavedReels::feedConfig, SavedReels::collectionId,
                SavedReels::collectionType, SavedReels::savedViewer);
    }
}
