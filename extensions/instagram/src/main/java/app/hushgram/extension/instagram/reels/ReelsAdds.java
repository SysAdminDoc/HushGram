/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * When a Reels tab filter keeps a reel it would take out, by where the list comes in (#921).
 *
 * <p>A page at the network join stays whole when every reel on it would go, so the viewer always has
 * a reel to show. The viewer's data source adds lists too, and tells how many items it holds already.
 * It drops the placeholder it shows while a page loads before it adds, so the first add, which brings
 * the tab's head pages in, comes while it holds nothing: that add keeps its first reel, the one the
 * tab opens on, and loses the other matches. The next add comes while it holds that reel alone and is
 * judged whole, but stays as it came when it would lose every reel. Later adds lose every match.
 * {@link LowViewReels} works the same way.
 *
 * <p>An add that loses every reel leaves the tab on Instagram's loading placeholder, and Instagram
 * asks for more only as you scroll, so the tab stood there until the user scrolled back. Such an add
 * has the viewer asked for its next page instead ({@link #emptied}), the same load the scroll runs,
 * through the viewer Instagram keeps on screen for each account. That's the Friends tab's route
 * ({@link FriendLanePicks}, #503), and its stubs live here so every filter shares them.
 *
 * <p>A strict filter can lose every reel of page after page: on a phone at 10,000 likes, eight adds
 * in a row lost both their reels within half a minute. Once a viewer's asks in a row are spent, the
 * next add that would lose every reel stays whole and the count starts over, so the tab shows a few
 * reels the filter would take out rather than standing on the placeholder (#934).
 */
public final class ReelsAdds {
    /** What a filter's page hook passes as the held count: a page at the network join, not an add. */
    static final int PAGE = -1;

    /** The kind counted for a page left whole because every reel in it matched. */
    static final String PAGE_KEPT = "page kept whole";

    /** The kind counted for the reel a viewer opens on, kept though it matched. */
    static final String OPENING_KEPT = "opening reel kept";

    /** The kind counted for an add left whole because every reel in it matched while the viewer held only the reel it opened on. */
    static final String ADD_KEPT = "add kept behind the opening reel";

    /** The kind counted for an add that lost every reel, so the viewer was asked for its next page. */
    static final String ASKED = "next page asked for";

    /** The kind counted for an add kept whole because it would lose every reel after {@link #MOST_ASKS} asks in a row. */
    static final String ASKS_SPENT = "add kept whole after too many asks in a row";

    /**
     * How many asks in a row, each within {@link #STREAK_MS} of the one before, one viewer gets. A tab
     * where every page loses every reel stops asking there rather than loading page after page on its
     * own, and keeps the next such add whole so the tab never stands on the placeholder.
     */
    static final int MOST_ASKS = 8;

    /** How long after the last ask a viewer's asks start over. */
    static final long STREAK_MS = 30_000;

    /** How long after an add that lost every reel the viewer is asked, so the load it came from is done. */
    static final long ASK_AFTER_MS = 300;

    /** Asks a viewer for its next page; the patch-filled stubs below outside tests. */
    interface Pager {
        /**
         * Has the viewer showing [module] asked for its next page a moment from now, [family] and
         * [name] naming the filter asking. False when this build can't.
         */
        boolean ask(String module, String family, String name);
    }

    static final Pager PAGER = (module, family, name) -> {
        if (!(viewerRegistries() instanceof Map)) return false;
        Utils.runOnMainThreadDelayed(() -> nextPage(module, family, name), ASK_AFTER_MS);
        return true;
    };

    /** The pager {@link #emptied} asks through; tests swap it and put {@link #PAGER} back. */
    static volatile Pager pager = PAGER;

    /** The clock the asks in a row are timed by, in milliseconds; tests swap it. */
    static volatile LongSupplier clock = () -> System.nanoTime() / 1_000_000L;

    /** Each viewer's asks in a row, by module name. Guarded by itself. */
    private static final Map<String, long[]> STREAKS = new HashMap<>();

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

    /**
     * A filter is taking every reel out of a list the viewer showing [module] adds while it holds
     * [held] items, [behindOpening] for an add rather than a reel inserted on its own. An add while it
     * holds two or more has the viewer asked for its next page, up to {@link #MOST_ASKS} in a row; the
     * one after those is kept whole instead, and the count starts over. Anything else asks nothing.
     * True when the filter should leave the add as it came. Counted under [route]; [family] and [name]
     * name the filter. Never throws.
     */
    static boolean emptied(int held, boolean behindOpening, String module, String route, String family, String name) {
        if (!behindOpening || held < 2 || module == null) return false;
        try {
            long now = clock.getAsLong();
            int asked;
            synchronized (STREAKS) {
                long[] streak = STREAKS.get(module);
                if (streak == null) STREAKS.put(module, streak = new long[2]);
                if (now - streak[1] > STREAK_MS) streak[0] = 0;
                if (streak[0] >= MOST_ASKS) {
                    streak[0] = 0;
                    FeedFilterCounters.sawKind(route, ASKS_SPENT);
                    Logger.printDebug(() -> name + ": an add lost every reel, " + MOST_ASKS + " asks in a row already, keeping it whole");
                    return true;
                }
                asked = (int) ++streak[0];
                streak[1] = now;
            }
            if (!pager.ask(module, family, name)) {
                synchronized (STREAKS) {
                    long[] streak = STREAKS.get(module);
                    if (streak != null && streak[0] > 0) streak[0]--;
                }
                Logger.printDebug(() -> name + ": an add lost every reel, and this build can't ask the viewer for more");
                return false;
            }
            FeedFilterCounters.sawKind(route, ASKED);
            Logger.printDebug(() -> name + ": an add lost every reel, asking the viewer for its next page (" + asked + " in a row)");
        } catch (Throwable failure) {
            HookStatus.threw(family, name + " next page", failure);
        }
        return false;
    }

    /** Forgets every viewer's asks in a row, as a restart does, for tests. */
    static void forgetAsks() {
        synchronized (STREAKS) {
            STREAKS.clear();
        }
    }

    /**
     * Has the viewer showing [module] load its next page, the way it does as you near the end.
     * Instagram keeps, for each account, the one Reels viewer on screen, and this asks it only when the
     * data source behind it is [module]'s. True once it's been asked. Runs on the main thread, where the
     * viewer keeps its own state. [family] and [name] name the filter asking. Never throws.
     */
    static boolean nextPage(String module, String family, String name) {
        try {
            Object registries = viewerRegistries();
            Object lock = viewerRegistriesLock();
            if (!(registries instanceof Map) || lock == null || module == null) return false;
            List<Object> found;
            synchronized (lock) {
                found = new ArrayList<>(((Map<?, ?>) registries).values());
            }
            for (Object registry : found) {
                Object context = registry == null ? null : viewerContext(registry);
                if (context == null || !module.equals(viewerModule(context))) continue;
                if (loadNextPage(context)) {
                    Logger.printDebug(() -> name + ": asked the " + module + " viewer for its next page");
                    return true;
                }
            }
            Logger.printDebug(() -> name + ": no " + module + " viewer on screen to ask for its next page");
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(family, name + " next page", failure);
            return false;
        }
    }

    /** Filled in by the patch: Instagram's map of each account's Reels viewer registry, or null. */
    public static Object viewerRegistries() {
        return null;
    }

    /** Filled in by the patch: the lock Instagram holds around that map, or null. */
    public static Object viewerRegistriesLock() {
        return null;
    }

    /** Filled in by the patch: the viewer a registry holds as the one on screen, or null. */
    public static Object viewerContext(Object registry) {
        return null;
    }

    /** Filled in by the patch: the module name of the data source behind a viewer, or null for any other. */
    public static String viewerModule(Object context) {
        return null;
    }

    /** Filled in by the patch: runs the viewer's own load of its next page. False when it has none. */
    public static boolean loadNextPage(Object context) {
        return false;
    }
}
