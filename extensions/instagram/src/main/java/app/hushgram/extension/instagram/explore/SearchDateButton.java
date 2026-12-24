/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import java.util.Calendar;
import java.util.TimeZone;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.ResourceIdCache;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * A calendar button on the top bar of search results, for the Date button on search results switch
 * (#898).
 *
 * <p>Instagram builds a results screen's top bar each time the screen comes up, in the screen's own
 * call that sets the bar up. The patch hands the bar to {@link #configure} first thing in that call
 * and calls {@link #configured} right before each of its returns, so the button goes on once
 * Instagram's search box and its own buttons are there. It goes on through the stub
 * {@link #addButton}, which the patch writes to call the bar's own setter for its one icon button on
 * the right, so the button takes Instagram's spot, size and tint, and the bar clears it again when
 * the next screen sets the bar up. The icon is Instagram's calendar, filled while Filter search
 * results by date is on.
 *
 * <p>A tap opens a calendar for the From day, on the day the From row under Filter search results
 * by date shows, with Any date to turn the filter off. Picking a day opens one for the To day, with
 * Today. Picking that saves both days to the settings the rows show and turns the filter on. The
 * results on the screen were filtered as they came in, so a toast says to search again.
 *
 * <p>With the switch off, HushGram paused or the settings not read yet, the bar stays as Instagram
 * builds it, and a tap while paused does nothing. Nothing in here throws.
 */
public final class SearchDateButton {
    private SearchDateButton() { }

    static final String ROUTE = FamilyNames.EXPLORE_GRID;
    static final String PLACED = "Search date button placed";
    static final String NOT_PLACED = "Search date button not placed";
    static final String PICKED = "Search dates picked";
    static final String CLEARED = "Search dates cleared";

    /** Instagram's calendar glyphs, for the filter off and on, the filled one falling back to the outline. */
    static final String OUTLINE = "instagram_calendar_outline_24";
    static final String FILLED = "instagram_calendar_filled_24";

    /** The first day the calendars offer: Instagram's first year, as the From and To rows have it. */
    static final int FIRST_YEAR = 2010;

    /** The More button of the bottom search bar some accounts' results have in place of the top bar (#898). */
    static final String BOTTOM_MORE = "bottom_bar_more_button";
    static final String BOTTOM_PLACED = "Search date button placed in the bottom bar";
    static final String BOTTOM_NOT_PLACED = "Search date button not placed in the bottom bar";
    /** The tag on the bottom bar's calendar, so a later look doesn't add a second one. */
    static final String BOTTOM_TAG = "hushgram_search_date_bottom";
    /** When the bottom bar is looked for after a set up, in milliseconds. */
    static final long[] BOTTOM_LOOKS = {0, 300, 1200};

    private static final ResourceIdCache ids = new ResourceIdCache();

    /** How the stub puts a button on a bar, so a test can stand in for the patched one. */
    interface Adder {
        @Nullable
        Object add(Object bar, View.OnClickListener tap, int icon);
    }

    /** A stand in for the patched stub in tests, or null for the real one. */
    @Nullable
    static volatile Adder addForTests;

    /** The bar whose set up is running, from {@link #configure} to {@link #configured}. Main thread only. */
    @Nullable
    private static Object configuring;

    /** Called first thing as a results screen sets up its top bar [bar]. Notes the bar. Never throws. */
    public static void configure(Object bar) {
        configuring = bar;
    }

    /**
     * Called right before the results screen's bar set up returns: puts the calendar on the bar noted
     * by {@link #configure} while the switch is on. Never throws.
     */
    public static void configured() {
        Object bar = configuring;
        configuring = null;
        try {
            if (bar == null || !wanted()) return;
            HookStatus.invoked(ROUTE);
            Object button = add(bar, SearchDateButton::press, icon(Utils.getContext()));
            if (!(button instanceof View)) {
                HookStatus.counted(ROUTE, NOT_PLACED);
                return;
            }
            View top = (View) button;
            top.setContentDescription(L10n.t("Filter search results by date"));
            HookStatus.counted(ROUTE, PLACED);
            // Some accounts get results with the search box at the bottom, and Instagram hides the top bar
            // there, button and all (#898). Its stub can inflate after this set up, so it's looked for a few times.
            Handler main = new Handler(Looper.getMainLooper());
            for (long delay : BOTTOM_LOOKS) main.postDelayed(() -> intoBottomBar(top), delay);
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "search date button", failure);
            Logger.printException(() -> "Explore: could not put the date button on the search results bar", failure);
        }
    }

    /**
     * While the top bar holding [top] is hidden and the results' bottom search bar shows, puts a
     * calendar in that bar's row, right before its More button, sized and padded like it (#898). Once
     * per row: a second look finds it by its tag. A row that isn't a plain horizontal row is left as
     * it is and counted, so a report says which kind it was. Never throws.
     */
    static void intoBottomBar(View top) {
        try {
            if (!wanted() || top.isShown()) return;
            Context context = top.getContext();
            String owner = Utils.resourcePackage(context);
            int moreId = ids.resolve(context.getResources(), owner, BOTTOM_MORE, true);
            if (moreId == 0) return;
            View more = top.getRootView().findViewById(moreId);
            if (more == null || !(more.getParent() instanceof ViewGroup)) return;
            ViewGroup row = (ViewGroup) more.getParent();
            if (!row.isShown() || row.findViewWithTag(BOTTOM_TAG) != null) return;
            if (!(row instanceof LinearLayout) || ((LinearLayout) row).getOrientation() != LinearLayout.HORIZONTAL
                    || !(more.getLayoutParams() instanceof LinearLayout.LayoutParams)) {
                HookStatus.counted(ROUTE, BOTTOM_NOT_PLACED + " (" + row.getClass().getSimpleName() + ")");
                return;
            }
            ImageView calendar = new ImageView(more.getContext());
            calendar.setTag(BOTTOM_TAG);
            calendar.setImageResource(icon(context));
            if (more instanceof ImageView) {
                ImageView like = (ImageView) more;
                calendar.setScaleType(like.getScaleType());
                calendar.setImageTintList(like.getImageTintList());
                calendar.setColorFilter(like.getColorFilter());
            }
            calendar.setPadding(more.getPaddingLeft(), more.getPaddingTop(), more.getPaddingRight(), more.getPaddingBottom());
            Drawable background = more.getBackground();
            Drawable.ConstantState state = background != null ? background.getConstantState() : null;
            if (state != null) calendar.setBackground(state.newDrawable(more.getResources()).mutate());
            calendar.setContentDescription(L10n.t("Filter search results by date"));
            calendar.setOnClickListener(SearchDateButton::press);
            row.addView(calendar, row.indexOfChild(more), new LinearLayout.LayoutParams((LinearLayout.LayoutParams) more.getLayoutParams()));
            HookStatus.counted(ROUTE, BOTTOM_PLACED);
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "search date button in the bottom bar", failure);
        }
    }

    /** Tests give the bottom bar's More button an id of their own, since a test app has none of Instagram's. */
    static void idForTests(Context context, String name, int id) {
        ids.putForTests(Utils.resourcePackage(context), name, id);
    }

    static void resetForTests() {
        ids.clear();
    }

    private static boolean wanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.SEARCH_DATE_BUTTON.get();
    }

    @Nullable
    private static Object add(Object bar, View.OnClickListener tap, int icon) {
        Adder stand = addForTests;
        return stand != null ? stand.add(bar, tap, icon) : addButton(bar, tap, icon);
    }

    /**
     * Puts an icon button showing the drawable [icon] on Instagram's top bar [bar], calling [tap] when
     * it's tapped, the way Instagram's own screens put theirs, and answers the button. A stub: the patch
     * writes its body. Answers null unpatched or when [bar] isn't Instagram's bar.
     */
    @Nullable
    public static Object addButton(Object bar, View.OnClickListener tap, int icon) {
        return null;
    }

    /** Instagram's calendar, filled while the filter is on, or Android's own when this build has neither. */
    static int icon(@Nullable Context context) {
        if (context != null) {
            String owner = Utils.resourcePackage(context);
            String[] names = Settings.FILTER_SEARCH_BY_DATE.get() ? new String[]{FILLED, OUTLINE} : new String[]{OUTLINE};
            for (String name : names) {
                int id = context.getResources().getIdentifier(name, "drawable", owner);
                if (id != 0) return id;
            }
        }
        return android.R.drawable.ic_menu_my_calendar;
    }

    /** The tap: asks for the From day. Does nothing while paused, and goes away with the switch off. Never throws. */
    static void press(View view) {
        try {
            if (!Utils.settingsReady() || HushgramPause.isPaused()) return;
            if (!Settings.SEARCH_DATE_BUTTON.get()) {
                view.setVisibility(View.GONE);
                return;
            }
            Activity activity = activityOf(view.getContext());
            if (activity == null || activity.isFinishing()) return;
            askFrom(activity);
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "search date button tap", failure);
            Logger.printException(() -> "Explore: the search date button's tap failed", failure);
        }
    }

    /** The From calendar, on the From row's day, with Any date to turn the filter off. */
    static DatePickerDialog askFrom(Context context) {
        DatePickerDialog dialog = calendar(context, Settings.SEARCH_DATE_FROM.savedValue(), firstDay(),
                (picker, year, month, day) -> askTo(context, SearchDates.day(year, month, day)));
        dialog.setTitle(L10n.t("From"));
        dialog.setButton(AlertDialog.BUTTON_NEUTRAL, L10n.t("Any date"), (shown, which) -> anyDate());
        dialog.show();
        return dialog;
    }

    /** The To calendar, on the To row's day and no earlier than [from], with Today. Never throws. */
    @Nullable
    static DatePickerDialog askTo(Context context, String from) {
        try {
            if (!wanted()) return null;
            Calendar start = SearchDates.parse(from, TimeZone.getDefault());
            long earliest = start != null ? start.getTimeInMillis() : firstDay();
            DatePickerDialog dialog = calendar(context, Settings.SEARCH_DATE_TO.savedValue(), earliest,
                    (picker, year, month, day) -> picked(from, SearchDates.day(year, month, day)));
            dialog.setTitle(L10n.t("To"));
            dialog.setButton(AlertDialog.BUTTON_NEUTRAL, L10n.t("Today"), (shown, which) -> picked(from, ""));
            dialog.show();
            return dialog;
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "search date calendar", failure);
            Logger.printException(() -> "Explore: the To calendar didn't open", failure);
            return null;
        }
    }

    /** A calendar from [earliest] to today, opening on [saved] (blank for today) or the nearest day it offers. */
    private static DatePickerDialog calendar(Context context, String saved, long earliest,
                                             DatePickerDialog.OnDateSetListener picked) {
        Calendar shown = SearchDates.parse(saved, TimeZone.getDefault());
        if (shown == null) shown = Calendar.getInstance();
        DatePickerDialog dialog = new DatePickerDialog(context, picked,
                shown.get(Calendar.YEAR), shown.get(Calendar.MONTH), shown.get(Calendar.DAY_OF_MONTH));
        long now = System.currentTimeMillis();
        dialog.getDatePicker().setMinDate(Math.min(earliest, now));
        dialog.getDatePicker().setMaxDate(now);
        return dialog;
    }

    private static long firstDay() {
        Calendar first = Calendar.getInstance();
        first.clear();
        first.set(FIRST_YEAR, Calendar.JANUARY, 1);
        return first.getTimeInMillis();
    }

    /** Both days picked: saves them, turns the filter on and says to search again. Never throws. */
    static void picked(String from, String to) {
        try {
            if (!wanted()) return;
            Settings.SEARCH_DATE_FROM.save(from);
            Settings.SEARCH_DATE_TO.save(to);
            Settings.FILTER_SEARCH_BY_DATE.save(true);
            HookStatus.counted(ROUTE, PICKED);
            Utils.showToastShort(L10n.t("Search again to see the change."));
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "search dates", failure);
        }
    }

    /** Any date: turns the filter off, keeping the days, and says to search again. Never throws. */
    static void anyDate() {
        try {
            if (!wanted()) return;
            Settings.FILTER_SEARCH_BY_DATE.save(false);
            HookStatus.counted(ROUTE, CLEARED);
            Utils.showToastShort(L10n.t("Search again to see the change."));
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "search dates", failure);
        }
    }

    /** The activity [context] is, or wraps, or null. */
    @Nullable
    private static Activity activityOf(@Nullable Context context) {
        Context at = context;
        for (int depth = 0; at != null && depth < 16; depth++) {
            if (at instanceof Activity) return (Activity) at;
            if (!(at instanceof ContextWrapper)) return null;
            at = ((ContextWrapper) at).getBaseContext();
        }
        return null;
    }
}
