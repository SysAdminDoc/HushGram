/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for Filter search results by date (#898), a switch of the "Hide the Explore grid" patch.
 *
 * <p>Instagram's keyword search has no date filter, and the server picks what it sends. A results
 * page is a list of units, and the grid of posts and reels is one of them. Its builder copies the
 * unit's posts into a new list before it makes a tile of each, and the patch hands that list to
 * {@link #keep}, which takes out the posts Instagram dates outside the From day through the To day.
 * The For you tab of a keyword search gets its items another way, from the search repository, built
 * into sections, and the patch hands those to {@link #keepSections} as their builder answers them.
 * So this filters what Instagram sent back: a search can come back short, or with no posts at all.
 * Accounts, tags and places have no date and stay, and so does a post that doesn't say when it was
 * posted. The patch fills {@link SearchDateReader} with Instagram's own read of a post's taken_at.
 *
 * <p>Each day is saved as yyyy-MM-dd, or blank for today, so both ends start on today and stay on
 * it from one day to the next. The range runs from the start of the earlier day to the end of the
 * later one in the phone's time zone, whichever way round they were picked.
 *
 * <p>The hook fails open: with the switch off, HushGram paused, the settings not read yet or
 * anything thrown, every post Instagram sent stays.
 */
public final class SearchDates {
    /** The diagnostic counter route for the posts left out of search results. */
    static final String ROUTE = "Search dates";

    static final String POSTS = "search posts";

    private static final Pattern DAY = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})");

    private SearchDates() {
    }

    /**
     * Injected after Instagram copies a results grid unit's posts into its own new list, before it
     * makes their tiles. Takes the posts dated outside the range out of that list while the switch is
     * on, and leaves it alone otherwise. Never throws.
     */
    public static void keep(List<?> posts) {
        keepDated(posts, SearchDateReader::takenAt);
    }

    /**
     * Injected right before the builder of a keyword search's For you tab answers the sections the
     * tab shows: rows of the grid, and rows of accounts, audio, tags and places. Answers a copy
     * without each section holding a post dated outside the range while the switch is on, and the
     * list Instagram built otherwise. Never throws.
     */
    public static List<?> keepSections(List<?> sections) {
        return keptSections(sections, SearchDateReader::sectionTiles, SearchDateReader::tileTakenAt);
    }

    /**
     * [keepSections] with [tilesOf] reading a section's tiles and [takenAt] a tile's date, so a test
     * can stand in for the filled reader. Instagram works out each tile's place in its section when
     * it builds the section, so a section goes whole or stays whole: one holding any post dated
     * outside the range goes with all its posts, and one with no dated post (a row of accounts)
     * stays.
     */
    static List<?> keptSections(List<?> sections, Function<Object, List<?>> tilesOf, Function<Object, Long> takenAt) {
        if (sections == null || sections.isEmpty()) return sections;
        try {
            HookStatus.invoked(FamilyNames.EXPLORE_GRID);
            FeedFilterCounters.sawList(ROUTE, sections.size());
            if (!switchedOn()) return sections;
            long[] range = range(Settings.SEARCH_DATE_FROM.get(), Settings.SEARCH_DATE_TO.get(),
                    System.currentTimeMillis(), TimeZone.getDefault());
            List<Object> kept = new ArrayList<>(sections.size());
            int dated = 0;
            int removed = 0;
            for (Object section : sections) {
                List<?> tiles = section == null ? null : tilesOf.apply(section);
                int posts = 0;
                boolean goes = false;
                if (tiles != null) {
                    for (Object tile : tiles) {
                        Long seconds = tile == null ? null : takenAt.apply(tile);
                        if (seconds == null || seconds <= 0) continue;
                        posts++;
                        goes |= outside(seconds, range[0], range[1]);
                    }
                }
                dated += posts;
                if (goes) {
                    removed += posts;
                } else {
                    kept.add(section);
                }
            }
            int left = removed;
            int of = dated;
            Logger.printDebug(() -> "Search dates: left out " + left + " of the " + of + " dated posts in "
                    + sections.size() + " For you sections");
            if (removed == 0) return sections;
            FeedFilterCounters.removed(ROUTE, removed, POSTS);
            return kept;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPLORE_GRID, POSTS, failure);
            return sections;
        }
    }

    /** Whether [seconds] dates a post outside the range from [startMs] up to [endMs]. */
    private static boolean outside(long seconds, long startMs, long endMs) {
        long at = seconds * 1000L;
        return at < startMs || at >= endMs;
    }

    /**
     * [keep] with [takenAt] reading each post's date, so a test can stand in for the filled reader.
     * Answers how many posts went.
     */
    static int keepDated(List<?> posts, Function<Object, Long> takenAt) {
        if (posts == null || posts.isEmpty()) return 0;
        try {
            HookStatus.invoked(FamilyNames.EXPLORE_GRID);
            FeedFilterCounters.sawList(ROUTE, posts.size());
            if (!switchedOn()) return 0;
            long[] range = range(Settings.SEARCH_DATE_FROM.get(), Settings.SEARCH_DATE_TO.get(),
                    System.currentTimeMillis(), TimeZone.getDefault());
            int removed = keepWithin(posts, range[0], range[1], takenAt);
            if (removed == 0) return 0;
            FeedFilterCounters.removed(ROUTE, removed, POSTS);
            Logger.printDebug(() -> "Search dates: left out " + removed + " of the posts Instagram sent");
            return removed;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPLORE_GRID, POSTS, failure);
            return 0;
        }
    }

    /**
     * Takes out of [posts] each one [takenAt] dates (in seconds) before [startMs] or at or after
     * [endMs], and answers how many went. Every post is read before any goes, so a read that throws
     * leaves the list as it was. A null post, or one with no date, stays.
     */
    static int keepWithin(List<?> posts, long startMs, long endMs, Function<Object, Long> takenAt) {
        Object[] all = posts.toArray();
        boolean[] out = new boolean[all.length];
        int removed = 0;
        for (int i = 0; i < all.length; i++) {
            if (all[i] == null) continue;
            Long seconds = takenAt.apply(all[i]);
            if (seconds == null || seconds <= 0 || !outside(seconds, startMs, endMs)) continue;
            out[i] = true;
            removed++;
        }
        for (int i = all.length - 1; i >= 0; i--) {
            if (out[i]) posts.remove(i);
        }
        return removed;
    }

    /**
     * The start of the earlier of [from] and [to] and the start of the day after the later one, in
     * milliseconds in [zone]. A blank or unreadable day is the day [nowMs] falls on.
     */
    static long[] range(String from, String to, long nowMs, TimeZone zone) {
        long first = startOfDay(from, nowMs, zone);
        long last = startOfDay(to, nowMs, zone);
        if (last < first) {
            long swap = first;
            first = last;
            last = swap;
        }
        Calendar end = Calendar.getInstance(zone, Locale.US);
        end.setTimeInMillis(last);
        end.add(Calendar.DAY_OF_MONTH, 1);
        return new long[] {first, end.getTimeInMillis()};
    }

    private static long startOfDay(String saved, long nowMs, TimeZone zone) {
        Calendar day = parse(saved, zone);
        if (day == null) {
            day = Calendar.getInstance(zone, Locale.US);
            day.setTimeInMillis(nowMs);
            day.set(Calendar.HOUR_OF_DAY, 0);
            day.set(Calendar.MINUTE, 0);
            day.set(Calendar.SECOND, 0);
            day.set(Calendar.MILLISECOND, 0);
        }
        return day.getTimeInMillis();
    }

    /** [saved] as the start of its day in [zone], or null when it's blank or not a real yyyy-MM-dd day. */
    public static Calendar parse(String saved, TimeZone zone) {
        if (saved == null) return null;
        Matcher match = DAY.matcher(saved);
        if (!match.matches()) return null;
        int year = Integer.parseInt(match.group(1));
        int month = Integer.parseInt(match.group(2));
        int day = Integer.parseInt(match.group(3));
        if (year < 2010 || month < 1 || month > 12 || day < 1) return null;
        Calendar calendar = Calendar.getInstance(zone, Locale.US);
        calendar.clear();
        calendar.setLenient(false);
        calendar.set(year, month - 1, 1);
        if (day > calendar.getActualMaximum(Calendar.DAY_OF_MONTH)) return null;
        calendar.set(Calendar.DAY_OF_MONTH, day);
        return calendar;
    }

    /** The saved form of a day picked as [year], [month] (0 for January) and [day]. */
    public static String day(int year, int month, int day) {
        return String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day);
    }

    /** Whether [text] may be saved as a day: blank, for today, or a real yyyy-MM-dd day. */
    public static boolean isDay(String text) {
        return text != null && (text.isEmpty() || parse(text, TimeZone.getDefault()) != null);
    }

    /** What a From or To row shows for [saved]: Today, or the day in the language's medium date. */
    public static String label(String saved) {
        Calendar day = parse(saved, TimeZone.getDefault());
        if (day == null) return L10n.t("Today");
        DateFormat format = DateFormat.getDateInstance(DateFormat.MEDIUM, L10n.locale());
        return format.format(day.getTime());
    }

    static boolean switchedOn() {
        return Utils.settingsReady() && Settings.FILTER_SEARCH_BY_DATE.get();
    }
}
