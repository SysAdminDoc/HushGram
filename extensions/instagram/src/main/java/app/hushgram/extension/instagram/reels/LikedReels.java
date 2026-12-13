/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Swipe through liked reels (#1143): a reel opened from Your activity > Likes swipes on through the
 * reels the Likes grid has loaded, in the grid's order, and stops at the last one.
 *
 * <p>Instagram opens a reel tapped in Likes in the Reels viewer as a liked one (FEED_LIKED) with only
 * that reel's id, so the next swipe is a reel Instagram picks. The patch hands this class the viewer's
 * builder just before it's built, with the activity and the Likes screen's Bloks context. When the
 * switch is on, {@link LikedGrid} reads the reels the grid has loaded and the builder is made again as
 * the viewer Instagram opens a fixed list of reels with (TAGGED_MEDIA_VIEWER, the one a tagged ad's
 * reels open in), on the tapped reel, with the reels from it on. Photos and carousels in Likes open as
 * before, and anything that can't be read in order leaves Instagram's own viewer as it was.
 *
 * <p>The patch writes the bridges reading the builder's reel and making the list viewer.
 */
public final class LikedReels {
    /** Counted for each reel opened with the liked reels after it, in the grid's order. */
    static final String OPENED = "opened liked reels in order";

    /** Counted for each reel left in Instagram's own viewer, the grid's reels not readable in order. */
    static final String FELL_BACK = "fell back";

    /** How the builder's reel is read and the list viewer made: the bridges, or a test's. */
    private static volatile Function<Object, String> tappedIds = LikedReels::viewerMediaId;
    private static volatile BiFunction<Object, List<String>, Object> viewers = LikedReels::likedViewer;

    private LikedReels() {
    }

    /**
     * Injected where the Likes screen builds the Reels viewer for a reel it opens, with the viewer's
     * [builder], the [activity] it opens over and the screen's Bloks [context]. Answers a builder of
     * the list viewer paging through the grid's reels from the tapped one, or [builder] as it was.
     */
    public static Object opened(Object builder, Object activity, Object context) {
        if (builder == null || !Settings.SWIPE_LIKED_REELS.get()) return builder;
        try {
            HookStatus.invoked(FamilyNames.LIKED_REELS_SWIPE);
            String tapped = tappedIds.apply(builder);
            if (tapped == null || tapped.isEmpty()) return fellBack(builder, "the tapped reel has no id");
            LikedGrid.Found found = LikedGrid.read(LikedGrid.roots(activity, context), tapped);
            if (found == null) return fellBack(builder, "the grid's reels couldn't be read in order");
            Object liked = viewers.apply(builder, found.ids);
            if (liked == null) return fellBack(builder, "the list viewer couldn't be made");
            HookStatus.counted(FamilyNames.LIKED_REELS_SWIPE, OPENED);
            Logger.printDebug(() -> "Liked reels: found " + found.total + " reels, started at " + (found.start + 1)
                    + ", paging through " + found.ids.size() + " (" + found.where + ")");
            return liked;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.LIKED_REELS_SWIPE, "liked reels viewer", failure);
            HookStatus.counted(FamilyNames.LIKED_REELS_SWIPE, FELL_BACK);
            return builder;
        }
    }

    private static Object fellBack(Object builder, String why) {
        HookStatus.counted(FamilyNames.LIKED_REELS_SWIPE, FELL_BACK);
        Logger.printDebug(() -> "Liked reels: Instagram's viewer opens, " + why);
        return builder;
    }

    /** The id of the reel the viewer [builder] builds opens on. The patch writes it. */
    public static String viewerMediaId(Object builder) {
        return null;
    }

    /**
     * A new builder of the list viewer (TAGGED_MEDIA_VIEWER) on [builder]'s session and reel, paging
     * through [ids], the first of them the tapped reel. The patch writes it.
     */
    public static Object likedViewer(Object builder, List<String> ids) {
        return null;
    }

    /** Reads with [tappedIds] and makes viewers with [viewers] in place of the bridges, for tests. */
    static void readWith(Function<Object, String> tappedIds, BiFunction<Object, List<String>, Object> viewers) {
        LikedReels.tappedIds = tappedIds;
        LikedReels.viewers = viewers;
    }

    /** Puts the bridges back after {@link #readWith}. */
    static void readWithBridges() {
        readWith(LikedReels::viewerMediaId, LikedReels::likedViewer);
    }
}
