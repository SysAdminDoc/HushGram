/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import java.text.DateFormat;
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

    /** [keep] with [takenAt] reading each post's date, so a test can stand in for the filled reader. */
    static void keepDated(List<?> posts, Function<Object, Long> takenAt) {
        if (posts == null || posts.isEmpty()) return;
        try {
            HookStatus.invoked(FamilyNames.EXPLORE_GRID);
            FeedFilterCounters.sawList(ROUTE, posts.size());
            if (!switchedOn()) return;
            long[] range = range(Settings.SEARCH_DATE_FROM.get(), Settings.SEARCH_DATE_TO.get(),
                    System.currentTimeMillis(), TimeZone.getDefault());
            int removed = keepWithin(posts, range[0], range[1], takenAt);
            if (removed == 0) return;
            FeedFilterCounters.removed(ROUTE, removed, POSTS);
            Logger.printDebug(() -> "Search dates: left out " + removed + " of the posts Instagram sent");
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPLORE_GRID, POSTS, failure);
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
            if (seconds == null || seconds <= 0) continue;
            long at = seconds * 1000L;
            if (at >= startMs && at < endMs) continue;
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
