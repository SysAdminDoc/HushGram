/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Hide the Explore grid" patch.
 *
 * <p>The Search tab's grid comes from Instagram's topical Explore pages, read from the server (or
 * its copy of the last one) by one parser. The patch asks {@link #hide} as that parser finishes a
 * page, and while the switch is on it empties the page's sections and marks it the last, so the
 * grid stays empty and nothing more is fetched. The load more row state the Explore fragment hands
 * its grid adapter is noted when the adapter's built, and {@link #loadMoreRow} hides that row's
 * button on the empty grid. Search, recent searches and search results come from other requests and
 * stay. With the grid kept, Hide tall reels in Explore takes the sections built around a tall reel
 * out of each page instead, and Hide wide videos in Explore the wide video sections ({@link #drop}).
 */
public final class ExploreGrid {
    /** The Explore fragments' load more row states. Their classes keep Object's identity equals. */
    private static final Map<Object, Boolean> EXPLORE_STATES = Collections.synchronizedMap(new WeakHashMap<>());

    private ExploreGrid() {
    }

    /**
     * Injected where Instagram finishes reading an Explore page, with the page's sections. Answers
     * true while Hide the Explore grid is on, and false otherwise, or when anything goes wrong.
     * With the grid kept, it counts the page's layouts ({@link #countLayouts}), and with Hide tall
     * reels in Explore or Hide wide videos in Explore on it takes those sections out of [sections]
     * itself ({@link #drop}) and answers false. Never throws, and never waits for the settings:
     * before they're ready the page stays.
     */
    public static boolean hide(List<?> sections) {
        try {
            HookStatus.invoked(FamilyNames.EXPLORE_GRID);
            if (!Utils.settingsReady()) return false;
            if (!Settings.HIDE_EXPLORE_GRID.get()) {
                countLayouts(sections);
                boolean tall = Settings.HIDE_EXPLORE_TALL_REELS.get();
                boolean wide = Settings.HIDE_EXPLORE_WIDE_VIDEOS.get();
                if (tall || wide) drop(sections, tall, wide);
                return false;
            }
            int count = sections == null ? 0 : sections.size();
            Logger.printDebug(() -> "Explore: emptied a page of " + count + " sections");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPLORE_GRID, "explore page", failure);
            return false;
        }
    }

    /** What the diagnostic report counts when a page loses its tall reels. */
    static final String DROPPED_TALL = "Explore tall reel sections left out";

    /** What the diagnostic report counts for each wide video section a page loses (#985). */
    static final String DROPPED_WIDE = "Explore wide video sections left out";

    /**
     * The Diagnostics line that counts each Explore page and the layout of each of its sections, so
     * a report names the layouts someone else's grid carries, and what the two switches took out.
     */
    static final String ROUTE = "Explore grid";

    /** Why sections left, on {@link #ROUTE}'s line. */
    static final String TALL_REASON = "tall reel";
    static final String WIDE_REASON = "wide video";

    /**
     * The start of the names of Instagram's Explore layouts built around a tall reel, one tile wide
     * and two rows tall: ONE_BY_TWO_LEFT, ONE_BY_TWO_RIGHT, ONE_BY_TWO_CENTER, ONE_BY_TWO_ROW and
     * their forms with an ad or a fallback. The layouts are constants of an enum that keeps the
     * server's names on every build (457: "ONE_BY_TWO_LEFT" for "one_by_two_left").
     */
    static final String TALL_LAYOUT = "ONE_BY_TWO";

    /**
     * Instagram's Explore layouts for a wide video (#985): one the whole width of the grid, and one
     * two tiles wide and a row tall on either side. Instagram's own code on 457 keeps these three
     * apart from the grid layouts as one set, in the method that finds where a page's grid goes on.
     * The tall, square and grid layouts (MEDIA_GRID, DYNAMIC_GRID, TWO_BY_TWO_RIGHT and the like)
     * and FULL_WIDTH_WITH_NESTED, a full-width section holding other sections, aren't among them.
     */
    static final Set<String> WIDE_LAYOUTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "FULL_WIDTH", "TWO_BY_ONE_LEFT", "TWO_BY_ONE_RIGHT")));

    /** The enum fields of each section class, found once per class. */
    private static final Map<Class<?>, List<Field>> LAYOUT_FIELDS = new ConcurrentHashMap<>();

    /**
     * Counts [sections] as one page on {@link #ROUTE}, with the layout of each section that names
     * one, before either switch decides anything, so a page nothing left still shows on the line.
     */
    static void countLayouts(List<?> sections) throws IllegalAccessException {
        if (sections == null) return;
        FeedFilterCounters.sawList(ROUTE, sections.size());
        for (Object section : sections) {
            String layout = layoutOf(section);
            if (layout != null) FeedFilterCounters.sawKind(ROUTE, layout);
        }
    }

    /**
     * Takes the sections Instagram lays out around a tall reel ([tall], Hide tall reels in Explore,
     * #880) and its wide video sections ([wide], Hide wide videos in Explore, #985) out of
     * [sections]. Each section of an Explore page fills its own block of the grid and names its
     * layout, so taking a whole section out leaves the blocks around it as they were and the grid
     * closes up. The few posts sharing a tall reel's block go with it. A page whose sections would
     * all go keeps them, since Explore shows its loading placeholder for a page with nothing in it.
     * Answers how many went. Throws only what the list throws, which {@link #hide} catches.
     */
    static int drop(List<?> sections, boolean tall, boolean wide) throws IllegalAccessException {
        if (sections == null || sections.isEmpty()) return 0;
        int going = 0;
        for (Object section : sections) {
            if (tall && isTall(section) || wide && isWide(section)) going++;
        }
        if (going == 0) return 0;
        if (going == sections.size()) {
            int kept = going;
            Logger.printDebug(() -> "Explore: kept a page of " + kept + " sections that would all go, so it isn't left empty");
            return 0;
        }
        int tallGone = 0;
        int wideGone = 0;
        for (Iterator<?> each = sections.iterator(); each.hasNext(); ) {
            Object section = each.next();
            if (tall && isTall(section)) {
                each.remove();
                tallGone++;
            } else if (wide && isWide(section)) {
                String layout = layoutOf(section);
                each.remove();
                wideGone++;
                HookStatus.counted(FamilyNames.EXPLORE_GRID, DROPPED_WIDE);
                Logger.printDebug(() -> "Explore: left out a wide video section, layout " + layout);
            }
        }
        int left = sections.size();
        if (tallGone > 0) {
            int dropped = tallGone;
            HookStatus.counted(FamilyNames.EXPLORE_GRID, DROPPED_TALL);
            FeedFilterCounters.removed(ROUTE, tallGone, TALL_REASON);
            Logger.printDebug(() -> "Explore: left out " + dropped + " tall reel sections, " + left + " sections stay");
        }
        if (wideGone > 0) FeedFilterCounters.removed(ROUTE, wideGone, WIDE_REASON);
        return tallGone + wideGone;
    }

    /** Whether [section] is laid out around a tall reel: one of its enum fields holds a {@link #TALL_LAYOUT} layout. */
    static boolean isTall(Object section) throws IllegalAccessException {
        if (section == null) return false;
        for (Field field : layoutFields(section.getClass())) {
            Object layout = field.get(section);
            if (layout instanceof Enum && ((Enum<?>) layout).name().startsWith(TALL_LAYOUT)) return true;
        }
        return false;
    }

    /** Whether [section] is a wide video's: one of its enum fields holds one of the {@link #WIDE_LAYOUTS}. */
    static boolean isWide(Object section) throws IllegalAccessException {
        if (section == null) return false;
        for (Field field : layoutFields(section.getClass())) {
            Object layout = field.get(section);
            if (layout instanceof Enum && WIDE_LAYOUTS.contains(((Enum<?>) layout).name())) return true;
        }
        return false;
    }

    /** The name of [section]'s layout, its first enum field that holds one, or null. */
    static String layoutOf(Object section) throws IllegalAccessException {
        if (section == null) return null;
        for (Field field : layoutFields(section.getClass())) {
            Object layout = field.get(section);
            if (layout instanceof Enum) return ((Enum<?>) layout).name();
        }
        return null;
    }

    private static List<Field> layoutFields(Class<?> type) {
        List<Field> known = LAYOUT_FIELDS.get(type);
        if (known != null) return known;
        List<Field> found = new ArrayList<>();
        for (Class<?> at = type; at != null && at != Object.class; at = at.getSuperclass()) {
            for (Field field : at.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || !Enum.class.isAssignableFrom(field.getType())) continue;
                field.setAccessible(true);
                found.add(field);
            }
        }
        LAYOUT_FIELDS.put(type, found);
        return found;
    }

    /**
     * Injected right after the Explore fragment builds its grid adapter, with the load more row
     * state it hands that adapter. The adapter's type also draws other grids, a location's page
     * among them, so the state is what marks Explore's row. Held weakly. Never throws.
     */
    public static void track(Object state) {
        try {
            if (state != null) EXPLORE_STATES.put(state, Boolean.TRUE);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPLORE_GRID, "explore row", failure);
        }
    }

    /**
     * Injected where a load more button binds and asks whether to show itself, with the row's state
     * and Instagram's answer, non-zero for yes. Instagram shows the row, a "+" that fetches one more
     * page, on any empty grid, so for Explore's state this answers 0 while Hide the Explore grid is
     * on, and the button hides itself. Every other list gets Instagram's answer. Never throws.
     */
    public static int loadMoreRow(Object state, int show) {
        try {
            if (show == 0 || state == null || !EXPLORE_STATES.containsKey(state)) return show;
            HookStatus.invoked(FamilyNames.EXPLORE_GRID);
            if (!Utils.settingsReady() || !Settings.HIDE_EXPLORE_GRID.get()) return show;
            return 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPLORE_GRID, "load more row", failure);
            return show;
        }
    }
}
