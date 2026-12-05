/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.profile.GridJump;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.ScreenColors;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * "Jump a profile's posts to a date" on a profile's Reels tab (#1007).
 *
 * <p>Instagram names each tile of the Reels grid by its reel's id as it binds it, the reel's own
 * number then its author's ({@code 3100_7}), and that number holds the time the reel was made in its
 * top bits. So each reel's date is read off its tile, with no lookup. The Reels tab pages by a cursor
 * Instagram keeps, with no way to start at a date, so the jump drags the grid on most of a screen at
 * a time, as Find the reel you came from does, and Instagram loads each next page itself the way a
 * finger's drag makes it.
 *
 * <p>The first reel made on or before the picked day is brought on screen and marked with its date.
 * The grid ending first lands on the oldest reel. A Stop looking button near the bottom shows the
 * month the grid has reached and stops it where it is. Leaving the tab, or the switch going off,
 * stops it without a word. Up to {@link ReelOrigin#PINNED_MAX} pinned reels sit first, out of date
 * order: one is passed over while a reel after it is newer.
 *
 * <p>Everything fails closed: a member missing or anything thrown stops the jump and leaves the grid
 * where it is.
 */
public final class ReelsJump {
    /** Counted as a jump starts, lands on a reel, reaches the oldest one, finds none, is stopped, is left or runs out of time. */
    static final String STARTED = "reels jump started";
    static final String LANDED = "reels jump landed";
    static final String OLDEST = "reels jump reached the oldest reel";
    static final String EMPTY = "reels jump found no reels";
    static final String STOPPED = "reels jump stopped";
    static final String LEFT = "reels jump left";
    static final String RAN_OUT = "reels jump ran out of time";
    static final String JUMP = "reels jump";

    /** How long a jump may go before it stops where it got to. A tap again goes on from there. */
    static final long GIVE_UP_MS = 5 * 60 * 1000;

    /** How many drags up the grid's top may take, at most, before the jump starts from where it got. */
    static final int TOP_STEPS = 400;

    private static final Object LOCK = new Object();
    private static Jump running;

    private ReelsJump() {
    }

    /**
     * Whether [tab]'s grid is on screen now: the Reels tab is the one up, not the neighbor Instagram
     * keeps resumed beside the tab showing. Never throws.
     */
    public static boolean showing(Object tab) {
        try {
            if (tab == null || !Boolean.TRUE.equals(tab.getClass().getMethod("isResumed").invoke(tab))) return false;
            Field grid = gridField(tab);
            Object list = grid == null ? null : grid.get(tab);
            return list instanceof ViewGroup && onScreen((ViewGroup) list, new Rect());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_GRID_JUMP, JUMP, failure);
            return false;
        }
    }

    /**
     * Starts the jump on [tab]'s grid to the reels made on or before [until], in place of any jump or
     * reel search going on. [screen] is the profile's activity, where the button goes. Never throws.
     */
    public static void start(Object tab, Activity screen, long until, BooleanSupplier on) {
        try {
            Field grid = gridField(tab);
            if (grid == null) return;
            Jump jump = new Jump(tab, grid, screen, until, on);
            synchronized (LOCK) {
                if (running != null) running.end();
                running = jump;
            }
            ReelOrigin.giveWay();
            HookStatus.counted(FamilyNames.PROFILE_GRID_JUMP, STARTED);
            jump.handler.post(jump);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_GRID_JUMP, JUMP, failure);
        }
    }

    /** Ends the jump going on, if any, and takes its button down. */
    static void stop() {
        synchronized (LOCK) {
            if (running != null) running.end();
            running = null;
        }
    }

    /** The jump's button, for tests: null while none is up. */
    static TextView buttonForTests() {
        synchronized (LOCK) {
            return running == null ? null : running.button;
        }
    }

    /** When the reel a tile is named for was made, or -1 for a name that doesn't start with its number. */
    static long madeAt(String name) {
        if (name == null) return -1;
        int end = name.indexOf('_');
        if (end < 0) end = name.length();
        if (end == 0 || end > 19) return -1;
        long number = 0;
        for (int at = 0; at < end; at++) {
            char digit = name.charAt(at);
            if (digit < '0' || digit > '9') return -1;
            number = number * 10 + (digit - '0');
            if (number < 0) return -1;
        }
        return GridJump.madeAt(number);
    }

    /**
     * Where in the reels seen so far, in the grid's order with their times, the jump lands: the first
     * reel made on or before [until] that isn't a pinned one out of order, or -1 while none is. A reel
     * among the first [pinned] counts as pinned while one after it is newer, so it waits for the reels
     * after it before it's taken, unless the grid has [ended].
     */
    static int landing(List<Long> times, long until, int pinned, boolean ended) {
        for (int at = 0; at < times.size(); at++) {
            long made = times.get(at);
            if (made > until) continue;
            if (at < pinned) {
                if (!ended && times.size() <= pinned) return -1;
                boolean newerAfter = false;
                for (int after = at + 1; after < times.size(); after++) {
                    if (times.get(after) > made) {
                        newerAfter = true;
                        break;
                    }
                }
                if (newerAfter) continue;
            }
            return at;
        }
        return -1;
    }

    /** The tab's one grid field, or null after reporting it missing. */
    private static Field gridField(Object tab) {
        Field found = null;
        int candidates = 0;
        for (Field field : tab.getClass().getDeclaredFields()) {
            if (!ReelOrigin.GRID_TYPE.equals(field.getType().getName())) continue;
            found = field;
            candidates++;
        }
        if (candidates > 1) {
            HookStatus.ambiguous(FamilyNames.PROFILE_GRID_JUMP, "field", tab.getClass().getName(), ReelOrigin.GRID_TYPE, candidates);
            return null;
        }
        if (found == null) {
            HookStatus.missingMember(FamilyNames.PROFILE_GRID_JUMP, "field", tab.getClass().getName(), ReelOrigin.GRID_TYPE);
            return null;
        }
        found.setAccessible(true);
        return found;
    }

    /**
     * The tab's view whose class is named [simpleName], as 457 keeps its empty state and its first
     * page's shimmer beside the grid, or null. Only a hint, so nothing is reported.
     */
    private static View viewNamed(Object tab, String simpleName) {
        try {
            for (Field field : tab.getClass().getDeclaredFields()) {
                if (!simpleName.equals(field.getType().getSimpleName())) continue;
                field.setAccessible(true);
                Object view = field.get(tab);
                return view instanceof View ? (View) view : null;
            }
        } catch (Throwable ignored) {
            // A hint the jump does without.
        }
        return null;
    }

    private static boolean onScreen(ViewGroup list, Rect area) {
        return list.isShown() && list.getGlobalVisibleRect(area) && !area.isEmpty();
    }

    /** The reels bound under [view] with their times, in the order they show: by row, then across. */
    private static List<Tile> tiles(View list) {
        List<Tile> found = new ArrayList<>();
        collect(list, found);
        int[] where = new int[2];
        for (Tile tile : found) {
            tile.view.getLocationOnScreen(where);
            tile.top = where[1];
            tile.left = where[0];
        }
        // A stable sort, so tiles not laid out yet keep the order they're held in.
        Collections.sort(found, (a, b) -> a.top != b.top ? Integer.compare(a.top, b.top) : Integer.compare(a.left, b.left));
        return found;
    }

    private static void collect(View view, List<Tile> found) {
        String name = ReelOrigin.nameOf(view);
        long made = madeAt(name);
        if (made >= 0) {
            found.add(new Tile(view, name, made));
            return;
        }
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), found);
    }

    private static final class Tile {
        final View view;
        final String name;
        final long made;
        int top;
        int left;

        Tile(View view, String name, long made) {
            this.view = view;
            this.name = name;
            this.made = made;
        }
    }

    /** The month and year of [millis], as the phone writes them. */
    static String month(Context context, long millis) {
        return DateUtils.formatDateTime(context, millis,
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_YEAR | DateUtils.FORMAT_NO_MONTH_DAY);
    }

    /** The day, month and year of [millis], as the phone writes them short. */
    static String day(Context context, long millis) {
        return DateUtils.formatDateTime(context, millis,
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_YEAR | DateUtils.FORMAT_ABBREV_MONTH);
    }

    /**
     * Takes the grid to its top, then drags it on most of a screen at a time, reading the reels as
     * they're bound, until one lands, the grid ends, the time runs out or Stop looking is tapped.
     */
    private static final class Jump implements Runnable {
        final Handler handler = new Handler(Looper.getMainLooper());
        private final WeakReference<Object> tab;
        private final Field grid;
        private final WeakReference<Activity> screen;
        private final long until;
        private final BooleanSupplier on;
        private final Rect area = new Rect();
        /** The reels seen, in the grid's order, and their times. */
        private final List<String> names = new ArrayList<>();
        private final List<Long> times = new ArrayList<>();
        private final Set<String> seen = new HashSet<>();
        /** The button while it's up, touched only on the main thread. */
        TextView button;
        private boolean ended;
        /** Whether the start was placed, and whether the layout manager was just asked for the top. */
        private boolean placed;
        private boolean goingUp;
        private long started;
        private long endSince;
        private long dragged;
        private long unnamedSince;
        /** How many reels had been seen when the grid last ended, so a new one coming in starts the wait again. */
        private int endSeen;
        /** Whether the last drag left the grid where it was, though the grid said more lay below. */
        private boolean stuck;
        private String shownMonth;

        Jump(Object tab, Field grid, Activity screen, long until, BooleanSupplier on) {
            this.tab = new WeakReference<>(tab);
            this.grid = grid;
            this.screen = new WeakReference<>(screen);
            this.until = until;
            this.on = on;
        }

        @Override public void run() {
            try {
                synchronized (LOCK) {
                    if (running != this) return;
                }
                Object tab = this.tab.get();
                Object found = tab == null ? null : grid.get(tab);
                if (!on.getAsBoolean() || !(found instanceof ViewGroup) || !onScreen((ViewGroup) found, area)
                        || !Boolean.TRUE.equals(tab.getClass().getMethod("isResumed").invoke(tab))) {
                    finish(LEFT);
                    return;
                }
                ViewGroup list = (ViewGroup) found;
                long now = SystemClock.uptimeMillis();
                if (started == 0) started = now;
                if (!placed) {
                    placed = true;
                    if (toTop(list)) {
                        // Read once the grid has laid its top out.
                        handler.postDelayed(this, ReelOrigin.WAIT_MS);
                        return;
                    }
                } else if (goingUp) {
                    goingUp = false;
                    // The layout manager's scroll didn't take: by the grid's own scroll instead.
                    if (list.canScrollVertically(-1)) scrollUp(list);
                }
                List<Tile> bound = tiles(list);
                if (bound.isEmpty()) {
                    // Nothing named yet: the first page's placeholders, or an empty tab.
                    View empty = viewNamed(tab, "IgdsEmptyState");
                    View shimmer = viewNamed(tab, "ShimmerFrameLayout");
                    boolean waiting = (shimmer != null && shimmer.isShown()) || ReelOrigin.loading(list);
                    if (unnamedSince == 0) unnamedSince = now;
                    if ((empty != null && empty.isShown())
                            || now - unnamedSince >= (waiting ? ReelOrigin.FIRST_PAGE_MS : ReelOrigin.END_WAIT_MS)) {
                        finish(EMPTY);
                        Utils.showToastShort(L10n.t(list.getContext(), "No reels on this profile"));
                        return;
                    }
                    handler.postDelayed(this, ReelOrigin.WAIT_MS);
                    return;
                }
                unnamedSince = 0;
                for (Tile tile : bound) {
                    if (seen.add(tile.name)) {
                        names.add(tile.name);
                        times.add(tile.made);
                    }
                }
                int at = landing(times, until, ReelOrigin.PINNED_MAX, false);
                if (at >= 0) {
                    land(list, names.get(at), times.get(at));
                    return;
                }
                putButtonUp(list);
                if (now - started >= GIVE_UP_MS) {
                    finish(RAN_OUT);
                    Utils.showToastShort(L10n.t(list.getContext(), "Stopped there, that took too long"));
                    return;
                }
                if (list.canScrollVertically(1) && !stuck) {
                    // A drag that moves nothing at the loaded end, while the next page loads, is the end
                    // for now, not a step (#30).
                    int before = ReelOrigin.offset(list);
                    ReelOrigin.drag(list);
                    dragged = now;
                    if (ReelOrigin.offset(list) != before) {
                        endSince = 0;
                    } else {
                        stuck = true;
                    }
                } else {
                    // At the end: more reels coming in start the wait again.
                    if (endSince == 0) {
                        endSince = now;
                        endSeen = names.size();
                    } else if (names.size() != endSeen) {
                        endSince = now;
                        endSeen = names.size();
                        stuck = false;
                    } else if (now - endSince >= (ReelOrigin.loading(list) ? ReelOrigin.LOAD_WAIT_MS : ReelOrigin.END_WAIT_MS)) {
                        int oldest = landing(times, until, ReelOrigin.PINNED_MAX, true);
                        if (oldest < 0) oldest = names.size() - 1;
                        land(list, names.get(oldest), times.get(oldest));
                        if (times.get(oldest) > until) {
                            HookStatus.counted(FamilyNames.PROFILE_GRID_JUMP, OLDEST);
                            Utils.showToastShort(L10n.t(list.getContext(), "That's their oldest reel"));
                        }
                        return;
                    }
                    if (now - dragged >= ReelOrigin.NUDGE_MS) {
                        int before = ReelOrigin.offset(list);
                        ReelOrigin.drag(list);
                        dragged = now;
                        if (ReelOrigin.offset(list) != before) {
                            stuck = false;
                            endSince = 0;
                        }
                    }
                }
                handler.postDelayed(this, ReelOrigin.STEP_MS);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.PROFILE_GRID_JUMP, JUMP, failure);
                finish(null);
            }
        }

        /**
         * Where the jump starts. A grid at its top starts there. A grid scrolled down whose first reel
         * on screen is newer than the day goes on from there, since every reel above it is newer
         * still, pinned ones aside. Otherwise it's sent back to its top through its layout manager,
         * whose names Instagram keeps, and true says to read it after a frame.
         */
        private boolean toTop(ViewGroup list) throws ReflectiveOperationException {
            if (!list.canScrollVertically(-1)) return false;
            List<Tile> bound = tiles(list);
            if (!bound.isEmpty() && bound.get(0).made > until) return false;
            try {
                Object manager = list.getClass().getMethod("getLayoutManager").invoke(list);
                if (manager != null) {
                    manager.getClass().getMethod("scrollToPosition", int.class).invoke(manager, 0);
                    goingUp = true;
                    return true;
                }
            } catch (NoSuchMethodException missing) {
                HookStatus.missingMember(FamilyNames.PROFILE_GRID_JUMP, "method", list.getClass().getName(), "grid scroll to top");
            }
            scrollUp(list);
            return false;
        }

        /** Scrolls the grid up to its top a screen or more at a time, by its own scroll. */
        private void scrollUp(ViewGroup list) throws ReflectiveOperationException {
            for (int step = 0; step < TOP_STEPS && list.canScrollVertically(-1); step++) {
                list.scrollBy(0, -Math.max(list.getHeight(), ReelOrigin.offset(list)));
            }
        }

        /** Brings the reel named [name] on screen, marked with its day, and ends the jump. */
        private void land(ViewGroup list, String name, long made) {
            View tile = ReelOrigin.tile(list, name);
            finish(LANDED);
            if (tile != null) ReelOrigin.show(tile, day(list.getContext(), made));
        }

        /** Stop looking: the grid stays where it got to. */
        private void tapped() {
            synchronized (LOCK) {
                if (running != this) return;
            }
            finish(STOPPED);
        }

        /** Ends the jump, counted as [why] unless it's null, and takes the button down. */
        private void finish(String why) {
            synchronized (LOCK) {
                if (running == this) running = null;
            }
            end();
            if (why != null) HookStatus.counted(FamilyNames.PROFILE_GRID_JUMP, why);
        }

        /** Stops this jump's steps and takes its button down, on the main thread. */
        void end() {
            ended = true;
            handler.removeCallbacks(this);
            if (Looper.myLooper() == Looper.getMainLooper()) {
                takeButtonDown();
            } else {
                handler.post(this::takeButtonDown);
            }
        }

        /**
         * Puts the button up near the bottom of the profile's screen, reading Stop looking over the
         * month the grid has reached, or relabels it.
         */
        private void putButtonUp(View list) {
            if (ended) return;
            Activity activity = screen.get();
            View content = activity == null ? null : activity.findViewById(android.R.id.content);
            if (!(content instanceof FrameLayout)) return;
            Context context = list.getContext();
            String month = month(context, times.get(times.size() - 1));
            if (button == null) {
                button = ReelOrigin.button(context, this::tapped);
                ScreenColors.styleAction(button, false);
                ((FrameLayout) content).addView(button, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
            }
            if (!month.equals(shownMonth)) {
                shownMonth = month;
                button.setText(L10n.t(context, "Stop looking") + "\n" + month);
            }
            int margin = ReelOrigin.buttonMargin(content);
            ViewGroup.LayoutParams place = button.getLayoutParams();
            if (place instanceof ViewGroup.MarginLayoutParams && ((ViewGroup.MarginLayoutParams) place).bottomMargin != margin) {
                ((ViewGroup.MarginLayoutParams) place).bottomMargin = margin;
                button.setLayoutParams(place);
            }
        }

        private void takeButtonDown() {
            TextView up = button;
            button = null;
            if (up != null && up.getParent() instanceof ViewGroup) ((ViewGroup) up.getParent()).removeView(up);
        }
    }
}
