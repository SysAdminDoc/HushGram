/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.content.Context;
import android.text.format.DateUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.lang.ref.WeakReference;
import java.util.Calendar;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Show a story's exact time" patch.
 *
 * <p>Instagram labels a story with how long ago it went up ("3h") through one method of the story
 * item. That method takes the time the story was posted, in seconds by the phone's clock, and hands
 * it to Instagram's relative formatter. The patch asks {@link #label} first, with that time, and
 * the method answers the label it gets back, or goes on to Instagram's own when it gets null.
 *
 * <p>{@link Settings#STORY_TIME_MODE} picks what the label says: the date and time, the time left
 * before the story expires a day after it went up, or only the time of day it went up. A story
 * that's already a day old has no time left, so that mode shows the date and time for it, and the
 * time of day alone reads right only for a story posted today, so that mode shows the date and
 * time for one posted on an earlier day.
 *
 * <p>Both story headers ask the story item for its label. One of them picks a second relative
 * formatter instead while one of Instagram's server flags is on, so the patch passes that flag's
 * answer through {@link #relativeHeader}, which answers off while the exact time is shown.
 *
 * <p>{@link Settings#STORY_TIME_ABOVE_NAME} puts the time on its own line above the name (#1052).
 * Instagram draws the name and the time as one Compose row while another server flag says so, and
 * that row can't be rearranged, so the patch passes that flag through {@link #composeRow}, which
 * answers off while the time goes above the name. The header then binds its name and time views,
 * and right after it binds the time, {@link #placeTime} moves the time out of the name's line to
 * just above it, and back once the choice is off. Instagram reads that flag once a session.
 */
public final class StoryTime {
    /** What the diagnostic report counts each time a story's time went above its name. */
    static final String ABOVE = "story times put above the name";

    /** What it counts each time a header was laid out in a way the time can't go above the name in. */
    static final String MISSED = "story headers laid out another way";

    /** Where each time this moved came from, for putting it back. */
    private static final Map<View, Home> MOVED = new WeakHashMap<>();

    private static volatile boolean loggedMiss;

    /**
     * Where a moved time came from: its line, its place and layout there, and the column made to
     * hold it above the line where the line's box wasn't a column already. The line and the column
     * are held weakly, since each leads back to the time.
     */
    private static final class Home {
        final WeakReference<ViewGroup> line;
        final int index;
        final ViewGroup.LayoutParams params;
        @Nullable final WeakReference<LinearLayout> column;
        @Nullable final ViewGroup.LayoutParams lineParams;
        final int lineHeight;

        Home(ViewGroup line, int index, ViewGroup.LayoutParams params, @Nullable LinearLayout column,
                @Nullable ViewGroup.LayoutParams lineParams, int lineHeight) {
            this.line = new WeakReference<>(line);
            this.index = index;
            this.params = params;
            this.column = column == null ? null : new WeakReference<>(column);
            this.lineParams = lineParams;
            this.lineHeight = lineHeight;
        }
    }
    /** The date, with the month short, and the time. The year shows only for another year. */
    public static final int FORMAT = DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_MONTH;

    /** How long a story stays up, in milliseconds. */
    static final long DAY = 24L * 60 * 60 * 1000;

    private static final long MINUTE = 60L * 1000;

    /** Past this many seconds, the time in milliseconds no longer fits a long. */
    private static final long LAST_SECOND = Long.MAX_VALUE / 1000L;

    private StoryTime() {
    }

    /** Whether the exact time is shown: the settings are read and the switch is on, which a pause answers off. */
    private static boolean on() {
        return Utils.settingsReady() && Settings.SHOW_STORY_TIME.get();
    }

    /**
     * Injected in the story item's time label, in front of Instagram's own formatting, with the time
     * the story was posted in seconds. Answers the time the way the chosen mode says, in the phone's
     * language, time zone and 12 or 24-hour setting, while the switch is on. Answers null, for
     * Instagram's own label, while it's off, HushGram is paused, the settings aren't ready or the
     * time isn't one. Never throws.
     */
    @Nullable
    public static String label(long seconds) {
        try {
            HookStatus.invoked(FamilyNames.STORY_TIME);
            if (seconds <= 0 || seconds > LAST_SECOND || !on()) return null;
            Context context = Utils.getContext();
            return context == null ? null
                    : text(context, Settings.STORY_TIME_MODE.get(), seconds * 1000L, System.currentTimeMillis());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_TIME, "story time label", failure);
            return null;
        }
    }

    /**
     * What a story posted at [posted] says at [now], both in milliseconds, in [mode]. A story the
     * clock says went up later than now, which a phone clock a little behind the server's can
     * give, counts as just posted.
     */
    static String text(Context context, @Nullable StoryTimeMode mode, long posted, long now) {
        long age = Math.max(0L, now - posted);
        if (mode == StoryTimeMode.TIME_LEFT && age < DAY) return timeLeft(DAY - age);
        if (mode == StoryTimeMode.TIME_POSTED && age < DAY && sameDay(posted, Math.max(now, posted))) {
            return DateUtils.formatDateTime(context, posted, DateUtils.FORMAT_SHOW_TIME);
        }
        return DateUtils.formatDateTime(context, posted, FORMAT);
    }

    /** Whether [one] and [other], in milliseconds, fall on the same day by the phone's clock and time zone. */
    static boolean sameDay(long one, long other) {
        Calendar first = Calendar.getInstance();
        first.setTimeInMillis(one);
        Calendar second = Calendar.getInstance();
        second.setTimeInMillis(other);
        return first.get(Calendar.ERA) == second.get(Calendar.ERA) && first.get(Calendar.YEAR) == second.get(Calendar.YEAR)
                && first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR);
    }

    /**
     * [left] milliseconds as hours and minutes left, rounded up to the minute, so the last seconds
     * still say a minute rather than none.
     */
    static String timeLeft(long left) {
        long minutes = (left + MINUTE - 1) / MINUTE;
        long hours = minutes / 60;
        return hours > 0 ? L10n.f("%1$dh %2$dm left", hours, minutes % 60)
                : L10n.quantity(minutes, "1m left", "%1$dm left", minutes);
    }

    /**
     * Injected right after a story header reads the server flag that has it format the time with
     * its second relative formatter, with the flag's answer as an int. Answers off while the exact
     * time is shown, so the header asks the story item for its label, and Instagram's answer
     * otherwise. Never throws.
     */
    public static boolean relativeHeader(int answer) {
        boolean instagram = answer != 0;
        try {
            return instagram && !on();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_TIME, "story header flag", failure);
            return instagram;
        }
    }

    /** Whether the time goes above the name: the exact time is shown and the choice of above the name is on. */
    private static boolean aboveName() {
        return on() && Settings.STORY_TIME_ABOVE_NAME.get();
    }

    /**
     * Injected right after the story header's config reads the server flag that has the header draw
     * the name and the time as one Compose row, with the flag's answer as an int. Answers off while
     * the time goes above the name, so the header binds its name and time views, and Instagram's
     * answer otherwise. Never throws.
     */
    public static boolean composeRow(int answer) {
        boolean instagram = answer != 0;
        try {
            return instagram && !aboveName();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_TIME, "story header compose row flag", failure);
            return instagram;
        }
    }

    /**
     * Injected where the story header has just bound [time], its time view, with what it says.
     * While the time goes above the name, the view moves out of the name's line to its own line
     * right above it, without the start padding that spaced it from the name, and it goes back to
     * its place in the line once the choice is off. A header laid out some other way is left as it
     * is. Never throws.
     */
    public static void placeTime(@Nullable View time) {
        try {
            if (time == null) return;
            Home home = MOVED.get(time);
            if (home != null && time.getParent() == home.line.get()) {
                // Something put it back in the line: it's looked at as new.
                MOVED.remove(time);
                home = null;
            }
            if (!aboveName()) {
                if (home != null) putBack(time, home);
                return;
            }
            if (home == null) {
                home = moveUp(time);
                if (home == null) return;
                MOVED.put(time, home);
                HookStatus.counted(FamilyNames.STORY_TIME, ABOVE);
            }
            time.setPadding(0, time.getPaddingTop(), time.getPaddingRight(), time.getPaddingBottom());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_TIME, "story time above the name", failure);
        }
    }

    /**
     * Moves [time] from the row it shares with the name to a line of its own above that row: into
     * the row's box right before it when the box is a column, or else into a new column taking the
     * row's place in the box, the time first. A box placing its lines by each other's ids would lose
     * its hold on the row, so that one is left alone. Null when it's left alone.
     */
    @Nullable
    private static Home moveUp(View time) {
        ViewParent parent = time.getParent();
        if (!(parent instanceof LinearLayout) || ((LinearLayout) parent).getOrientation() != LinearLayout.HORIZONTAL) {
            return missed("the time isn't in a row");
        }
        LinearLayout line = (LinearLayout) parent;
        ViewParent up = line.getParent();
        if (!(up instanceof ViewGroup)) return missed("the name's row has no box");
        ViewGroup box = (ViewGroup) up;
        int index = line.indexOfChild(time);
        ViewGroup.LayoutParams params = time.getLayoutParams();
        int at = box.indexOfChild(line);
        if (box instanceof LinearLayout && ((LinearLayout) box).getOrientation() == LinearLayout.VERTICAL) {
            line.removeView(time);
            box.addView(time, at, wrap());
            return new Home(line, index, params, null, null, 0);
        }
        if (box instanceof RelativeLayout || placesByIds(box)) return missed("the name's box places its lines by each other");
        ViewGroup.LayoutParams lineParams = line.getLayoutParams();
        int lineHeight = lineParams.height;
        LinearLayout column = new LinearLayout(box.getContext());
        column.setOrientation(LinearLayout.VERTICAL);
        line.removeView(time);
        box.removeViewAt(at);
        column.addView(time, wrap());
        column.addView(line, new LinearLayout.LayoutParams(
                lineParams.width == ViewGroup.LayoutParams.MATCH_PARENT ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        // The row's place in the box now holds two lines, so it takes what they need.
        lineParams.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        box.addView(column, at, lineParams);
        return new Home(line, index, params, column, lineParams, lineHeight);
    }

    /** Puts [time] back in its line at its place there, and the line back in its box if a column was made for them. */
    private static void putBack(View time, Home home) {
        MOVED.remove(time);
        ViewGroup line = home.line.get();
        if (line == null) return;
        ViewParent now = time.getParent();
        if (now instanceof ViewGroup) ((ViewGroup) now).removeView(time);
        LinearLayout column = home.column == null ? null : home.column.get();
        if (column != null && line.getParent() == column && home.lineParams != null) {
            ViewParent box = column.getParent();
            column.removeView(line);
            home.lineParams.height = home.lineHeight;
            if (box instanceof ViewGroup) {
                ViewGroup holder = (ViewGroup) box;
                int at = holder.indexOfChild(column);
                holder.removeView(column);
                holder.addView(line, at, home.lineParams);
            }
        }
        line.addView(time, Math.min(Math.max(home.index, 0), line.getChildCount()), home.params);
    }

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /** Whether [box] is a ConstraintLayout, which places its children by each other's ids. */
    private static boolean placesByIds(ViewGroup box) {
        for (Class<?> type = box.getClass(); type != null; type = type.getSuperclass()) {
            if (type.getName().endsWith("ConstraintLayout")) return true;
        }
        return false;
    }

    @Nullable
    private static Home missed(String why) {
        HookStatus.counted(FamilyNames.STORY_TIME, MISSED);
        if (!loggedMiss) {
            loggedMiss = true;
            Logger.printDebug(() -> "Story time stays beside the name: " + why);
        }
        return null;
    }

    @VisibleForTesting
    static void resetForTests() {
        MOVED.clear();
        loggedMiss = false;
    }
}
