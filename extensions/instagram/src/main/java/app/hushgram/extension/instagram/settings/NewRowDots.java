/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.Setting;

/**
 * A small dot beside a setting this build added since the settings were last opened, and beside
 * the row that opens the category it's in, so a long page shows what's new (#274).
 *
 * <p>There is no list of which release added what. The keys of the rows the person has already been
 * shown are kept in a file of their own, apart from the settings, so a backup neither exports nor
 * imports them. The first time the settings open with none stored, every row there now counts as
 * seen: a fresh install never shows a dot. A row whose key isn't in the set is new. Leaving an
 * expanded category (or closing the settings) adds the new rows whose dot came on screen, so a dot
 * shows for the visit that reveals it and is gone by the next, and one further down the page waits
 * until it's scrolled to. With the categories off, the one long list is the page.
 *
 * <p>The rows that are new as a build's settings first open are also kept as What's new's list
 * until the patches change, so the home page can list them after their dots are gone (#1176). Its
 * row leaves once that list has been opened.
 *
 * <p>Only rows that are a saved setting count. A row that comes and goes on its own would
 * otherwise read as new each time it came back. Anything that goes wrong shows no dot.
 */
final class NewRowDots {
    static final String FILE = "hushgram_new_dots";
    static final String SEEN = "seen";
    /** The rows that were new when this build's settings first opened, which What's new lists (#1176). */
    static final String WHATS_NEW = "whats_new";
    /** The patches version that list was made for. Another version starts a new list. */
    static final String WHATS_NEW_FOR = "whats_new_for";
    /** The patches version whose list has been opened, so its row is gone. */
    static final String WHATS_NEW_OPENED = "whats_new_opened";
    /** Marks the dot's tag on a title, so a test can find it. */
    static final String TAG = "hushgram_new_dot";

    /** The page showing now, which the rows ask while they bind. Null when there is none. */
    @Nullable private static volatile NewRowDots current;

    private final SharedPreferences store;
    private final Set<String> seen = new HashSet<>();
    /**
     * What's new (#1176): the keys that were new as this build's settings first opened, kept until
     * the patches change. Seeing a row takes its dot off but leaves it on this list.
     */
    private final Set<String> whatsNew = new HashSet<>();
    /** Whether this build's What's new list has been opened, which takes its row off the home page. */
    private boolean whatsNewOpened;
    /**
     * The new rows whose dot has been drawn on this visit. Leaving a page counts only these as
     * seen, so a new row further down that never came on screen keeps its dot, and its category's,
     * for the next visit (#689).
     */
    private final Set<String> drawn = new HashSet<>();
    /** Each category opener row and the category it opens. */
    private final Map<Preference, PreferenceCategory> openers = new HashMap<>();
    private final Map<PreferenceCategory, List<Preference>> pages;
    /** A search lists rows from every category, so none of them is shown as new there. */
    private boolean searching;

    /** Reads what's been seen, or marks everything in [pages] seen when nothing is stored yet. */
    private NewRowDots(Context context, Map<PreferenceCategory, List<Preference>> pages) {
        this.pages = pages;
        store = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
        Set<String> stored = null;
        try {
            stored = store.getStringSet(SEEN, null);
        } catch (RuntimeException unreadable) {
            // A value of another kind is no set: start again, as on a first open.
        }
        if (stored != null) {
            seen.addAll(stored);
        } else {
            for (List<Preference> rows : pages.values()) addKeys(rows);
            save();
        }
        listWhatsNew(pages);
    }

    /**
     * Makes What's new's list the first time this build's settings open, from the rows that are new
     * then, and reads the kept one after. A fresh install's first open has none, since every row
     * there counts as seen.
     */
    private void listWhatsNew(Map<PreferenceCategory, List<Preference>> pages) {
        String build = Utils.getPatchesReleaseVersion();
        String listedFor = null;
        Set<String> listed = null;
        try {
            listedFor = store.getString(WHATS_NEW_FOR, null);
            listed = store.getStringSet(WHATS_NEW, null);
        } catch (RuntimeException unreadable) {
            // Another kind of value: make the list again.
        }
        if (build.equals(listedFor) && listed != null) {
            whatsNew.addAll(listed);
            try {
                whatsNewOpened = build.equals(store.getString(WHATS_NEW_OPENED, null));
            } catch (RuntimeException unreadable) {
                // Another kind of value: the row shows until it's opened again.
            }
            return;
        }
        for (List<Preference> rows : pages.values()) {
            for (Preference row : rows) if (isNew(row)) whatsNew.add(row.getKey());
        }
        try {
            store.edit().putString(WHATS_NEW_FOR, build).putStringSet(WHATS_NEW, new HashSet<>(whatsNew))
                    .remove(WHATS_NEW_OPENED).apply();
        } catch (RuntimeException ignored) {
            // Made again next time.
        }
    }

    /** Whether [row] is on What's new's list for the page showing now. */
    static boolean onWhatsNew(Preference row) {
        NewRowDots dots = current;
        return dots != null && counts(row) && dots.whatsNew.contains(row.getKey());
    }

    /** Whether this build's What's new list has been opened, so its row stays off the home page. */
    static boolean whatsNewOpened() {
        NewRowDots dots = current;
        return dots != null && dots.whatsNewOpened;
    }

    /** What's new's list has been opened: its row leaves, and stays gone until the patches change. */
    static void openedWhatsNew() {
        NewRowDots dots = current;
        if (dots == null || dots.whatsNewOpened) return;
        dots.whatsNewOpened = true;
        try {
            dots.store.edit().putString(WHATS_NEW_OPENED, Utils.getPatchesReleaseVersion()).apply();
        } catch (RuntimeException ignored) {
            // The row comes back next time.
        }
    }

    /** Starts the dots for a page built from [pages], or none when that can't be done. */
    static void start(Context context, Map<PreferenceCategory, List<Preference>> pages) {
        try {
            current = new NewRowDots(context, pages);
        } catch (RuntimeException unavailable) {
            current = null;
        }
    }

    /** The page is gone: its rows no longer ask. */
    static void stop() {
        current = null;
    }

    /** Remembers which category [opener] opens, so it shows a dot while that category has a new row. */
    static void opens(Preference opener, PreferenceCategory category) {
        NewRowDots dots = current;
        if (dots != null) dots.openers.put(opener, category);
    }

    /** Whether a search is on, which shows no dots. */
    static void searching(boolean on) {
        NewRowDots dots = current;
        if (dots != null) dots.searching = on;
    }

    /** The person has been through [category]'s page: its rows are no longer new. */
    static void left(PreferenceCategory category) {
        try {
            NewRowDots dots = current;
            if (dots == null || dots.searching) return;
            List<Preference> rows = dots.pages.get(category);
            if (rows != null) dots.leave(rows);
        } catch (RuntimeException ignored) {
            // The dot stays a visit longer.
        }
    }

    /** The settings are closing with every row on one list (or none open): all that was listed is seen. */
    static void leftEverything() {
        try {
            NewRowDots dots = current;
            if (dots == null || dots.searching) return;
            for (List<Preference> rows : dots.pages.values()) dots.leave(rows);
        } catch (RuntimeException ignored) {
            // The dots stay a visit longer.
        }
    }

    private static boolean counts(Preference row) {
        String key = row.getKey();
        return key != null && Setting.getSettingFromPath(key) != null;
    }

    private void addKeys(List<Preference> rows) {
        for (Preference row : rows) if (counts(row)) seen.add(row.getKey());
    }

    private void leave(List<Preference> rows) {
        int before = seen.size();
        for (Preference row : rows) {
            if (counts(row) && drawn.contains(row.getKey())) seen.add(row.getKey());
        }
        if (seen.size() != before) save();
    }

    private void save() {
        try {
            store.edit().putStringSet(SEEN, new HashSet<>(seen)).apply();
        } catch (RuntimeException ignored) {
            // The dot comes back next time.
        }
    }

    private boolean isNew(Preference row) {
        return counts(row) && !seen.contains(row.getKey());
    }

    private boolean fresh(Preference row) {
        if (searching) return false;
        if (row instanceof HushgramPreferenceFragment.Heading
                && ((HushgramPreferenceFragment.Heading) row).expanded) return false;
        PreferenceCategory category = openers.get(row);
        if (category != null) {
            List<Preference> rows = pages.get(category);
            if (rows == null) return false;
            for (Preference each : rows) if (isNew(each)) return true;
            return false;
        }
        return isNew(row);
    }

    /** Paints [row]'s dot, or takes the old one off, as the page that is showing says. */
    static void paint(View row, Preference preference, int accent) {
        TextView title = row.findViewById(android.R.id.title);
        if (title != null) paintTitle(title, preference, accent);
    }

    /** The same for a [title] that isn't under Android's title id, like a category chip's name. */
    static void paintTitle(TextView title, Preference preference, int accent) {
        boolean fresh = false;
        try {
            NewRowDots dots = current;
            fresh = dots != null && dots.fresh(preference);
            if (fresh && counts(preference)) dots.drawn.add(preference.getKey());
        } catch (RuntimeException failed) {
            // No dot.
        }
        paint(title, fresh, accent);
    }

    /**
     * Puts the dot after [title] when [fresh], and takes any earlier one off. The dot is part of the
     * title's text line, so it follows the reading direction, wraps with the title at a large text
     * size and can't leave the row.
     */
    private static void paint(TextView title, boolean fresh, int accent) {
        try {
            boolean had = TAG.equals(title.getTag());
            if (!fresh) {
                if (had) {
                    title.setCompoundDrawablesRelative(null, null, null, null);
                    title.setTag(null);
                    title.setContentDescription(null);
                }
                return;
            }
            float density = title.getResources().getDisplayMetrics().density;
            int size = Math.round(8 * density);
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(accent);
            dot.setBounds(0, 0, size, size);
            title.setCompoundDrawablesRelative(null, null, dot, null);
            title.setCompoundDrawablePadding(Math.round(8 * density));
            title.setTag(TAG);
            title.setContentDescription(title.getText() + ", " + L10n.t("New"));
        } catch (RuntimeException ignored) {
            // No dot.
        }
    }
}
