/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;

/**
 * When a Reels tab filter keeps a reel it would take out, by where the list comes in (#921).
 *
 * <p>A page at the network join stays whole when every reel on it would go, so the viewer always has
 * a reel to show. The viewer's data source adds lists too, and tells how many items it holds already.
 * It drops the placeholder it shows while a page loads before it adds, so the first add, which brings
 * the tab's head pages in, comes while it holds nothing: that add keeps its first reel, the one the
 * tab opens on, and loses the other matches. The next add comes while it holds that reel alone and is
 * judged whole, but stays as it came when it would lose every reel: emptied, it leaves the tab on
 * Instagram's loading placeholder, which asks for no more pages until the user scrolls back to it.
 * Later adds lose every match. {@link LowViewReels} works the same way.
 */
final class ReelsAdds {
    /** What a filter's page hook passes as the held count: a page at the network join, not an add. */
    static final int PAGE = -1;

    /** The kind counted for a page left whole because every reel in it matched. */
    static final String PAGE_KEPT = "page kept whole";

    /** The kind counted for the reel a viewer opens on, kept though it matched. */
    static final String OPENING_KEPT = "opening reel kept";

    /** The kind counted for an add left whole because every reel in it matched while the viewer held only the reel it opened on. */
    static final String ADD_KEPT = "add kept behind the opening reel";

    private ReelsAdds() {
    }

    /**
     * Whether a matching reel stays because it's the one the viewer opens on: [firstReel], the first
     * reel of an add while the viewer holds nothing, [held] 0. Counted under [route], logged as [name].
     */
    static boolean keepsOpening(int held, boolean firstReel, String route, String name) {
        if (held != 0 || !firstReel) return false;
        FeedFilterCounters.sawKind(route, OPENING_KEPT);
        Logger.printDebug(() -> name + ": kept the first reel added, the one the viewer opens on");
        return true;
    }

    /**
     * Whether a list of [size] items where every reel matched stays whole: a page ([held] {@link #PAGE}),
     * or with [behindOpening] an add while the viewer holds only the reel it opened on, [held] 1.
     * Counted under [route], logged as [name].
     */
    static boolean keepsWhole(int held, int size, boolean behindOpening, String route, String name) {
        if (held == PAGE) {
            FeedFilterCounters.sawKind(route, PAGE_KEPT);
            Logger.printDebug(() -> name + ": kept a page of " + size + " where every reel matched");
            return true;
        }
        if (!behindOpening || held != 1) return false;
        FeedFilterCounters.sawKind(route, ADD_KEPT);
        Logger.printDebug(() -> name + ": kept all " + size + " items added, the viewer holds only the reel it opened on");
        return true;
    }

    /** [held] as an add's: the data source's own count, never read as a page. */
    static int added(int held) {
        return Math.max(held, 0);
    }
}
