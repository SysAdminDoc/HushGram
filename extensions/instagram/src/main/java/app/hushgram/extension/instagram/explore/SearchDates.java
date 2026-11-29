/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
     * What a For you section is to the filter, read and made the way Instagram reads and makes one:
     * the patch fills {@link SearchDateReader} with that, and a test stands in for it.
     */
    interface Sections {
        /** The section's tiles, or null for anything that isn't a section. */
        List<?> tiles(Object section);

        /** The taken_at of the post a tile holds, in seconds, or null when it holds none or doesn't say. */
        Long takenAt(Object tile);

        /** A tile's row and column in its section, then the rows it's tall and the columns it's wide (-1 for all). */
        int[] place(Object section, Object tile);

        /** Instagram's place for a tile at a row and a column. */
        Object cell(int row, int column);

        /** A new section with the layout and search context of the one it's [like], holding [tiles] at their [cells]. */
        Object section(Object like, List<Object> tiles, Map<Object, Object> cells, int rows);
    }

    /** The {@link Sections} the patch fills in. */
    private static final class FilledSections implements Sections {
        @Override
        public List<?> tiles(Object section) {
            return SearchDateReader.sectionTiles(section);
        }

        @Override
        public Long takenAt(Object tile) {
            return SearchDateReader.tileTakenAt(tile);
        }

        @Override
        public int[] place(Object section, Object tile) {
            return SearchDateReader.tilePlace(section, tile);
        }

        @Override
        public Object cell(int row, int column) {
            return SearchDateReader.cell(row, column);
        }

        @Override
        public Object section(Object like, List<Object> tiles, Map<Object, Object> cells, int rows) {
            return SearchDateReader.section(like, tiles, cells, rows);
        }
    }

    /**
     * Injected right before the builder of a keyword search's For you tab answers the sections the
     * tab shows: blocks of the grid, and rows of accounts, audio, tags and places. Answers a copy with
     * the posts dated outside the range taken out of each section while the switch is on, and the
     * list Instagram built otherwise. Never throws.
     */
    public static List<?> keepSections(List<?> sections) {
        return keptSections(sections, new FilledSections());
    }

    /**
     * [keepSections] reading and making sections through [read], so a test can stand in for the
     * filled reader. A section holding no post dated outside the range stays as it is, a row of
     * accounts with no dated post included. One holding some is made again with only its other tiles,
     * laid out the way Instagram lays out a section ({@link #packed}), and one left with no tile at
     * all goes.
     */
    static List<?> keptSections(List<?> sections, Sections read) {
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
                List<?> tiles = section == null ? null : read.tiles(section);
                if (tiles == null || tiles.isEmpty()) {
                    kept.add(section);
                    continue;
                }
                List<Object> stay = new ArrayList<>(tiles.size());
                for (Object tile : tiles) {
                    Long seconds = tile == null ? null : read.takenAt(tile);
                    if (seconds != null && seconds > 0) {
                        dated++;
                        if (outside(seconds, range[0], range[1])) continue;
                    }
                    stay.add(tile);
                }
                removed += tiles.size() - stay.size();
                if (stay.size() == tiles.size()) {
                    kept.add(section);
                } else if (!stay.isEmpty()) {
                    kept.add(packed(section, tiles, stay, read));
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

    /**
     * [section] made again holding only [stay], some of its [tiles], laid out the way Instagram packs
     * a section's tiles: in order, each in the first place far enough along that's free for it, a
     * tile as wide as the grid on a row to itself, so the posts that stay close up with no gap. The
     * grid is as many columns wide as the section's widest row reached, and the section as many rows
     * tall as its tiles now reach.
     */
    static Object packed(Object section, List<?> tiles, List<Object> stay, Sections read) {
        int columns = 1;
        for (Object tile : tiles) {
            int[] place = read.place(section, tile);
            columns = Math.max(columns, place[1] + Math.max(1, place[3]));
        }
        Map<Object, Object> cells = new LinkedHashMap<>();
        Set<Integer> taken = new HashSet<>();
        int next = 0;
        int rows = 0;
        for (Object tile : stay) {
            int[] place = read.place(section, tile);
            int tall = Math.max(1, place[2]);
            int wide = place[3] == -1 || place[3] > columns ? columns : Math.max(1, place[3]);
            while (true) {
                int row = next / columns;
                int column = next % columns;
                if (column + wide <= columns && free(taken, row, column, tall, wide, columns)) {
                    for (int r = row; r < row + tall; r++) {
                        for (int c = column; c < column + wide; c++) taken.add(r * columns + c);
                    }
                    cells.put(tile, read.cell(row, column));
                    rows = Math.max(rows, row + tall);
                    next = row * columns + column + wide;
                    break;
                }
                next++;
            }
        }
        return read.section(section, stay, cells, rows);
    }

    private static boolean free(Set<Integer> taken, int row, int column, int tall, int wide, int columns) {
        for (int r = row; r < row + tall; r++) {
            for (int c = column; c < column + wide; c++) {
                if (taken.contains(r * columns + c)) return false;
            }
        }
        return true;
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
