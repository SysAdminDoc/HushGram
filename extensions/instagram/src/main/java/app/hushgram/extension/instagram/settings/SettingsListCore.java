/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.preference.DialogPreference;
import android.preference.EditTextPreference;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;
import android.preference.TwoStatePreference;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.io.InputStream;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import app.hushgram.extension.instagram.direct.MessagesLock;
import app.hushgram.extension.instagram.direct.PinLock;
import app.hushgram.extension.instagram.media.ResumePlayback;
import app.hushgram.extension.instagram.stories.StoryPriority;
import app.hushgram.extension.instagram.misc.EmojiFonts;
import app.hushgram.extension.instagram.misc.Fonts;
import app.hushgram.extension.instagram.reels.CaptionLanguage;
import app.hushgram.extension.instagram.reels.CaptionWordReels;
import app.hushgram.extension.instagram.reels.CaptionWordStats;
import app.hushgram.extension.instagram.download.SaveControl;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.IntegerSetting;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.preference.ExportDiagnosticReportPreference;
import app.hushgram.extension.shared.settings.preference.ExportStatus;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/**
 * The list itself: the order of its rows, search, which page shows, the backup and status rows, the
 * settings lock and resuming, with the switch, slider, word list and account list rows: a layer of {@link
 * HushgramPreferenceFragment}, which extends it through the layers below, so these members are still the
 * fragment's to every caller. Split from the fragment by topic; a member that a layer above uses sits up
 * there with it.
 */
@SuppressWarnings("deprecation")
abstract class SettingsListCore extends SettingsRowBasics {
    /** Patch health, under Export diagnostic report: it only reads, so the lock leaves it open. */
    static final String PATCH_HEALTH_ROW_KEY = "hushgram_patch_health_row";
    /**
     * Export and Import HushGram settings, which the Settings backup category builds. On the home
     * page they sit at the bottom, over If your account gets suspended and Support HushGram (#984,
     * #970). A search or the category's own page shows them in the category, as before.
     */
    static final String EXPORT_ROW_KEY = "hushgram_export_configuration";
    static final String IMPORT_ROW_KEY = "hushgram_import_configuration";
    /**
     * Their orders in the category, with the Date and Undo rows' around them, so its own page keeps
     * its order. On the home page placeHomeRows gives the two the bottom orders below.
     */
    static final int EXPORT_ORDER = -28;
    static final int IMPORT_ORDER = -26;
    /** The list switch under Search, for the long list (#970). */
    static final int VIEW_TOGGLE_ORDER = -45;
    private static final int BOTTOM_VIEW_TOGGLE_ORDER = Integer.MAX_VALUE / 2 - 8;
    private static final int BOTTOM_EXPORT_ORDER = Integer.MAX_VALUE / 2 - 5;
    private static final int BOTTOM_IMPORT_ORDER = Integer.MAX_VALUE / 2 - 4;
    static final String SAVED_PROFILES_ROW = "hushgram_saved_profiles_row";
    static final String SAVED_COMMENTS_ROW = "hushgram_saved_comments_row";
    /** The row that lists the font files added for story text. */
    static final String STORY_FONTS_ROW = "hushgram_story_fonts_row";

    /** The first row, which says whether HushGram runs now and whether the next start changes that. */
    @Nullable
    Preference statusCard;
    boolean resumingFromOverview;

    @Nullable Row clearPositions;
    private boolean changingPositions;
    final Handler undoRefresh = new Handler(Looper.getMainLooper());
    final Runnable refreshUndo = () -> {
        showClearPositions();
        showConfiguration();
    };
    int documentRequest;
    @Nullable String configurationExportToken;
    boolean changingConfiguration;
    /** Last operation's receipt lasts for this process, including closing/reopening settings. */
    @Nullable static volatile String importFeedback;
    @Nullable Row exportConfiguration;
    @Nullable ExportRow exportDiagnostics;
    @Nullable Row importConfiguration;
    @Nullable Row undoConfiguration;
    @Nullable Row resetAllConfiguration;
    /** Lock these settings (#301), and the rows it greyed out while the settings are locked. */
    @Nullable Row settingsLock;
    final Set<Preference> lockedRows = new HashSet<>();
    private boolean lockHolds, showingLock, refolding;
    final Handler lockRefresh = new Handler(Looper.getMainLooper());
    final Runnable lockTick = this::showLock;
    /** The About section, whose rows stay open while the settings are locked. */
    @Nullable PreferenceCategory about;

    String searchQuery = "";
    /**
     * Whether the bar's search button opened the field on a category's page, where it otherwise
     * folds away (the 2026-12-28 redesign). [searchOpenedOn] is the page it was opened on, so
     * another page starts folded again.
     */
    boolean searchOpened;
    @Nullable private Object searchOpenedOn;
    @Nullable SearchRow search;
    @Nullable Row noSearchResults;
    /** The home page's last row, which opens the Ko-fi page in a browser. */
    @Nullable Row support;
    /** Report a problem, right above Support HushGram. */
    @Nullable Row report;
    /** Reset to defaults, a category page's last card (#970). */
    @Nullable Row resetRow;
    /** The page whose Undo is offered under the list, or null. */
    @Nullable PreferenceCategory undoPage;
    final Map<Preference, String> searchAliases = new HashMap<>();
    /** The order each section and row was built with, kept while a search has it further down. */
    private final Map<Preference, Integer> builtOrders = new HashMap<>();
    /** Past every section's and row's own order, and far short of the rows that close the page. */
    private static final int RANKED_LATER = 100_000;
    /** Stable category keys, retained while search temporarily reveals other settings. */
    final Set<String> expandedCategories = new java.util.LinkedHashSet<>();
    /** The category on its own page while Categories on their own page is on (#525), else null. */
    @Nullable String pageCategory;
    /** The button at the top that switches between the list of categories and one long list. */
    @Nullable Row viewToggle;
    /** Under it, while the categories are listed: switches them between rows and a grid of tiles (#494). */
    @Nullable Row gridToggle;
    /** The tiles, one row of the page, while the grid is on and nothing is searched. */
    @Nullable CategoryGrid categoryGrid;
    /**
     * The chips: one for each group over the list of categories, one for each category of the group
     * on a category's own page (#642). A copy stays over the top while they're scrolled off (#650).
     */
    @Nullable CategoryStrip categoryStrip;
    /** Each group's name, which the list of categories shows over its first one. */
    final List<CategoryGroups.Label> groupLabels = new ArrayList<>();
    /** The group whose chip was picked, which the list of categories shows alone, or -1 for all. */
    int shownGroup = -1;
    /** HushGram's name over the page while the black or the light look is on (#455, #762). */
    @Nullable Preference header;
    /** The risk notice, under the header. The home page's, like the status card. */
    @Nullable Preference riskNotice;
    /** If your account gets suspended, and its rows, kept apart from the categories above it. */
    @Nullable Heading suspended;
    final List<Preference> suspendedRows = new ArrayList<>();
    /** Whether a tap has opened it. */
    boolean suspendedOpen;
    /**
     * Settings Meta can see (#1094): its row on the home page, and the heading of its page, which
     * holds the marked rows themselves while it shows. Kept apart from the categories, like the
     * section above, so it's never a tile or a chip.
     */
    @Nullable Row metaEntry;
    /** Whether that page shows. */
    boolean metaShown;
    /**
     * What's new (#1176): its row under Search on the home page while this update added rows, which
     * opens the same page as Settings Meta can see, listing those rows instead.
     */
    @Nullable Row whatsNewEntry;

    /** The Downloads section, where the running saves are listed, or null when no download patch is in. */
    @Nullable
    PreferenceCategory downloads;
    @Nullable PreferenceCategory recovery;
    @Nullable Row lastCarouselSave;

    /** The rows of the saves running now, by save number. */
    final Map<Integer, SaveRow> saveRows = new HashMap<>();

    /** Puts the chips' pinned copy over the list, in place of an earlier build's. */
    void attachPinnedStrip() {
        ListView list = listView();
        if (list == null || categoryStrip == null || !(list.getParent() instanceof android.widget.FrameLayout)) return;
        android.widget.FrameLayout hold = (android.widget.FrameLayout) list.getParent();
        View pinned = categoryStrip.pinned(hold.getContext());
        if (pinned.getParent() == hold) return;
        for (int i = hold.getChildCount() - 1; i >= 0; i--) {
            if (CategoryStrip.PINNED_TAG.equals(hold.getChildAt(i).getTag())) hold.removeViewAt(i);
        }
        if (pinned.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) pinned.getParent()).removeView(pinned);
        hold.addView(pinned, new android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP));
        showPinnedStrip();
    }

    /**
     * Shows the chips' copy over the top of the list while the strip itself has scrolled off it, so
     * the other categories stay a tap away down a long page (#650). Invisible rather than gone, so
     * a scroll doesn't lay the page out again.
     */
    void showPinnedStrip() {
        ListView list = listView();
        View pinned = categoryStrip == null ? null : categoryStrip.pinnedIfMade();
        if (list == null || pinned == null) return;
        View row = null;
        boolean off = false;
        if (getPreferenceScreen() != null && categoryStrip.getParent() == getPreferenceScreen()) {
            int first = list.getFirstVisiblePosition();
            for (int at = 0; at < list.getCount() && at < first + list.getChildCount(); at++) {
                if (list.getItemAtPosition(at) != categoryStrip) continue;
                row = at < first ? null : list.getChildAt(at - first);
                off = at < first || row != null && row.getTop() < list.getPaddingTop();
                break;
            }
        }
        boolean shown = pinned.getVisibility() == View.VISIBLE;
        // It takes over where the strip was scrolled sideways to.
        if (off && !shown && row != null) pinned.setScrollX(row.getScrollX());
        if (off != shown) pinned.setVisibility(off ? View.VISIBLE : View.INVISIBLE);
    }

    static String iconOf(PreferenceCategory group) {
        return group instanceof Heading ? ((Heading) group).icon : SettingsIcons.SETTINGS;
    }

    /** Whether the page lists its categories. A choice about the page, so Pause doesn't turn it off. */
    static boolean categoryPages() {
        return Settings.CATEGORY_PAGES.savedValue();
    }

    /** Whether a tapped category opens on a page of its own (#525). */
    static boolean ownPages() {
        return categoryPages() && Settings.CATEGORY_OWN_PAGE.savedValue();
    }

    /** The category showing on its own page, or null while the list (or a search) shows. */
    @Nullable PreferenceCategory shownPage() {
        if (pageCategory == null || !ownPages()) return null;
        for (PreferenceCategory group : searchableRows.keySet()) {
            if (pageCategory.equals(group.getKey())) return group;
        }
        return null;
    }

    @Nullable ListView listView() {
        View view = getView();
        return view == null ? null : view.findViewById(android.R.id.list);
    }

    /** Binds the rows on show again, for a choice about how every row looks. */
    void rebindRows() {
        ListView list = listView();
        if (list != null) list.invalidateViews();
    }

    /**
     * The bar's title: the search while there is one, the page's name on a category's page, else
     * HushGram's logo and name. HushGram's name, like the risk notice, is the main page's alone
     * (Matt, 2026-12-03); a category's page is named in the bar next to Back since the 2026-12-28
     * redesign, and the main page's name moved up into the bar beside Back after its review.
     */
    void showTitle() {
        if (!(getParentFragment() instanceof SettingsDialog)) return;
        boolean searching = !searchText(searchQuery).trim().isEmpty();
        PreferenceCategory page = searching ? null : pageOnShow();
        ((SettingsDialog) getParentFragment()).showTitle(searching ? L10n.t("Search settings") : null,
                true, page == null ? null : page.getTitle());
    }

    /** The category or Settings Meta can see on its own page, or null on the home page. */
    @Nullable PreferenceCategory pageOnShow() {
        if (metaShown && metaSection != null) return metaSection;
        return shownPage();
    }

    /**
     * Whether the search field folds away: with nothing typed, until the bar's search button opens
     * it, on the main page too since the 2026-12-28 review (its field took 54 dp over the rows).
     */
    boolean searchFolded() {
        PreferenceCategory page = pageOnShow();
        if (page != searchOpenedOn) {
            searchOpened = false;
            searchOpenedOn = null;
        }
        return searchQuery.isEmpty() && !searchOpened;
    }

    /** Folds an opened search with nothing typed in it away again. Answers whether one was open. */
    boolean foldSearch() {
        if (!searchOpened || !searchQuery.isEmpty()) return false;
        searchOpened = false;
        searchOpenedOn = null;
        rebindRows();
        return true;
    }

    /** The bar's search button: the field opens at the top of the page with the keyboard up. */
    void openSearch() {
        searchOpened = true;
        searchOpenedOn = pageOnShow();
        rebindRows();
        ListView list = listView();
        if (list == null) return;
        list.post(() -> {
            list.setSelection(0);
            list.post(() -> {
                View found = list.findViewWithTag("hushgram-settings-search");
                if (!(found instanceof EditText) || !found.requestFocus()) return;
                android.view.inputmethod.InputMethodManager keys = (android.view.inputmethod.InputMethodManager)
                        found.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
                if (keys != null) keys.showSoftInput(found, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            });
        });
    }

    /** Keeps the screen's Restart now bar in step with what waits on a restart. */
    void showRestart() {
        if (getParentFragment() instanceof SettingsDialog) {
            ((SettingsDialog) getParentFragment()).showRestart(restartActionAvailable());
        }
    }

    /**
     * The settings Reset to defaults puts back on [page] (#970): its switches, its lists' choices
     * and its sliders, in the page's order. Pause and diagnostics, the backup, Set when you patched
     * and About have none. Left as they are: the locks and their PIN's choices, the choices that
     * stand for a file (a font, an emoji file, a picture), how long the viewing history keeps what
     * it saved, and every text, list of words or accounts you typed in.
     */
    List<Setting<?>> resettable(PreferenceCategory page) {
        List<Setting<?>> settings = new ArrayList<>();
        String icon = iconOf(page);
        if (page == recovery || page == about || SettingsIcons.TOOLS.equals(icon) || SettingsIcons.BUILD.equals(icon)) {
            return settings;
        }
        List<Preference> rows = searchableRows.get(page);
        if (rows == null) return settings;
        Map<String, Setting<?>> eligible = ConfigurationBackup.eligible();
        for (Preference row : rows) addResettable(row, eligible, settings);
        return settings;
    }

    private static void addResettable(Preference row, Map<String, Setting<?>> eligible, List<Setting<?>> into) {
        if (row instanceof PreferenceGroup) {
            PreferenceGroup group = (PreferenceGroup) row;
            for (int i = 0; i < group.getPreferenceCount(); i++) addResettable(group.getPreference(i), eligible, into);
            return;
        }
        Setting<?> setting = row.getKey() == null ? null : eligible.get(row.getKey());
        if (setting == null || into.contains(setting) || ConfigurationBackup.keptByReset(setting)) return;
        Object fallback = setting.defaultValue;
        boolean choice = fallback instanceof Boolean || fallback instanceof Enum || fallback instanceof Integer
                || fallback instanceof Float || fallback instanceof String && row instanceof ListPreference;
        boolean control = row instanceof TwoStatePreference || row instanceof ListPreference || row instanceof SliderRow;
        if (choice && control) into.add(setting);
    }

    /**
     * Puts [row] in [group], taking it out of the group it was in first. A group only checks its
     * own list, so a row added to a second one would stay listed in the first.
     */
    static void moveInto(PreferenceGroup group, Preference row) {
        PreferenceGroup from = row.getParent();
        if (from == group) return;
        if (from != null) from.removePreference(row);
        group.addPreference(row);
    }

    /** Export and Import, which sit on the home page itself (#984, #970). */
    private static boolean leadsHome(Preference row) {
        String key = row.getKey();
        return EXPORT_ROW_KEY.equals(key) || IMPORT_ROW_KEY.equals(key);
    }

    void searchSettings(String query) {
        boolean starting = searchText(searchQuery).trim().isEmpty();
        searchQuery = query == null ? "" : query;
        filterSettings();
        if (starting && !searchText(searchQuery).trim().isEmpty()) searchToTop();
    }

    /**
     * A search that starts puts its field at the top of the list, so what it finds comes up right
     * under it. Below the status card and the sign-in notice the field sat two thirds of the way
     * down the screen: the matches came up behind the keyboard, and with it closed one and a half
     * of them showed (S25, 2026-10-13). Later keystrokes leave the list where the reader put it.
     */
    private void searchToTop() {
        ListView list = listView();
        Preference field = search;
        if (list == null || field == null) return;
        // After the adapter has caught up with the rows the search left on the screen.
        list.post(() -> {
            android.widget.ListAdapter rows = list.getAdapter();
            if (rows == null) return;
            for (int at = 0; at < rows.getCount(); at++) {
                if (rows.getItem(at) == field) {
                    list.setSelectionFromTop(at, 0);
                    return;
                }
            }
        });
    }

    void filterSettings() {
        PreferenceScreen screen = getPreferenceScreen();
        if (screen == null || search == null || screen.findPreference(search.getKey()) != search) return;
        String normalized = searchText(searchQuery).trim();
        String[] terms = normalized.isEmpty() ? new String[0] : normalized.split("\\s+");
        String[][] needs = SearchWords.needs(terms);
        boolean pages = categoryPages();
        // Settings Meta can see holds its rows while it shows with no search. Anything else gives
        // them back to their categories first, before a search ranks them (#1094).
        boolean metaPage = metaShown && metaSection != null && terms.length == 0;
        if (!metaPage) leaveMetaPage();
        NewRowDots.searching(terms.length > 0);
        if (DescriptionInfo.searching != terms.length > 0) {
            DescriptionInfo.searching = terms.length > 0;
            rebindRows();
        }
        rankForSearch(needs);
        // Search reveals matching rows without changing the sections the person expanded.
        boolean listing = pages && terms.length == 0;
        // A category on its own page shows Search and its own rows, nothing of the home page (#525).
        // A search from there keeps the home page's rows off too, so the field stays put as it starts.
        // Settings Meta can see is such a page too, in either view, and a search from it the same.
        PreferenceCategory under = metaShown && metaSection != null ? metaSection : pages ? shownPage() : null;
        PreferenceCategory page = listing || metaPage ? under : null;
        boolean own = listing && ownPages();
        // The home page with no search: Export and Import sit on it, at the bottom (#984, #970).
        boolean home = under == null && terms.length == 0;
        placeHomeRows(home, pages);
        // A look's grid tiles show their titles alone (#455, #762, #797).
        boolean named = Settings.SETTINGS_BLACK_LOOK.savedValue() || Settings.SETTINGS_LIGHT_LOOK.savedValue()
                || Settings.SETTINGS_FOLLOW_DARK_MODE.savedValue() || Settings.SETTINGS_INSTAGRAM_LOOK.savedValue();
        for (Preference top : new Preference[]{header, riskNotice, statusCard, viewToggle, gridToggle, search}) {
            if (top == null) continue;
            // The header, with HushGram's name, heads the home page in every look (#970). The header
            // and the risk notice stay while searching, and the search scrolls them off: taking a row
            // off above the field moved the field's place in the list mid-word, and a hardware
            // keyboard's next key was dropped.
            boolean hidden = under != null && top != search || (top == statusCard ? !HushgramPause.isPaused()
                    : top == gridToggle && !listing);
            if (hidden) {
                if (top.getParent() == screen) screen.removePreference(top);
            } else if (top.getParent() != screen) screen.addPreference(top);
        }
        // After the header's turn, since the bar leaves HushGram's name to it.
        showTitle();
        if (viewToggle != null) {
            CharSequence label = pages ? L10n.t("Show all settings as a list") : L10n.t("Show settings by category");
            if (!label.equals(viewToggle.getTitle())) {
                viewToggle.setTitle(label);
                // A list for the long list, stacked cards for the categories: what a tap shows.
                mark(viewToggle, pages ? SettingsIcons.MENU : SettingsIcons.FEED);
            }
        }
        if (gridToggle != null) {
            boolean grid = Settings.CATEGORY_GRID.savedValue();
            CharSequence label = grid ? L10n.t("Show categories as rows") : L10n.t("Show categories as a grid");
            if (!label.equals(gridToggle.getTitle())) {
                gridToggle.setTitle(label);
                mark(gridToggle, grid ? SettingsIcons.MENU : SettingsIcons.LAYOUT);
            }
        }
        // Tiles stand in for the folded sections' headings, so those headings stay off the page.
        boolean gridOn = listing && page == null && Settings.CATEGORY_GRID.savedValue();
        // The groups with something to show, which get a chip each over the list of categories (#642).
        boolean[] offered = new boolean[CategoryGroups.COUNT];
        for (Map.Entry<PreferenceCategory, List<Preference>> section : searchableRows.entrySet()) {
            PreferenceCategory group = section.getKey();
            if (!section.getValue().isEmpty() || group == recovery || group == downloads) {
                offered[CategoryGroups.of(group)] = true;
            }
        }
        // A group whose categories all went away shows every group again.
        if (shownGroup >= 0 && (shownGroup >= CategoryGroups.COUNT || !offered[shownGroup])) shownGroup = -1;
        int[] listedIn = new int[CategoryGroups.COUNT];
        // A category's own page ends with Reset to defaults while it has something to put back (#970).
        boolean resets = page != null && !resettable(page).isEmpty();
        List<Heading> tiles = new ArrayList<>();
        List<Heading> chips = new ArrayList<>();
        int matches = 0;
        for (Map.Entry<PreferenceCategory, List<Preference>> section : searchableRows.entrySet()) {
            PreferenceCategory group = section.getKey();
            // Pause, the lock and an interrupted save stay in reach: their section opens and can't fold,
            // and stays open after, so unlocking doesn't fold the row just tapped.
            boolean held = listing && page == null && group == recovery && recoveryHeldOpen();
            if (held) expandedCategories.add(group.getKey());
            // Another group than the picked one's: off the list, its tiles and the page's chips. A
            // search looks through every group.
            boolean outside = listing && shownGroup >= 0 && CategoryGroups.of(group) != shownGroup
                    && !held && group != page;
            // On their own pages the list keeps every category folded, and the inline choices wait
            // for the switch to go off again.
            boolean expanded = page != null ? group == page
                    : !listing || held || !own && expandedCategories.contains(group.getKey());
            boolean filled = false;
            for (Preference row : section.getValue()) {
                // Export and Import sit on the home page, one row each: moved there, never copied.
                // Anywhere else they're back in their category like its other rows.
                if (leadsHome(row)) {
                    if (home) {
                        if (row.getParent() != screen) moveInto(screen, row);
                        continue;
                    }
                    if (row.getParent() == screen) screen.removePreference(row);
                }
                String text = searchText(group.getTitle()) + " " + searchText(row.getTitle()) + " "
                        + searchText(row.getSummary()) + " " + searchText(searchAliases.get(row));
                boolean match = SearchWords.holdsAll(text, needs);
                if (match) matches++;
                filled |= match || group == recovery;
                if (expanded && (match || group == recovery)) {
                    if (row.getParent() != group) group.addPreference(row);
                } else if (row.getParent() == group) group.removePreference(row);
            }
            // Keep live row objects. A query never hides a running save's Cancel button.
            if (group == downloads) {
                for (SaveRow save : saveRows.values()) {
                    filled = true;
                    if (expanded && save.getParent() != group) group.addPreference(save);
                    else if (!expanded && save.getParent() == group) group.removePreference(save);
                }
                if (lastCarouselSave != null && SaveControl.batchOutcome() != null) {
                    filled = true;
                    if (expanded && lastCarouselSave.getParent() != group) group.addPreference(lastCarouselSave);
                    else if (!expanded && lastCarouselSave.getParent() == group) group.removePreference(lastCarouselSave);
                }
            }
            if (group instanceof Heading) {
                Heading heading = (Heading) group;
                heading.display(listing && !held && page == null, expanded, named);
                // Its own page opens with its tile and name in one row: the hero (#970).
                heading.showHero(group == page);
            }
            boolean tile = gridOn && filled && group instanceof Heading && !outside;
            if (tile) tiles.add((Heading) group);
            if (page != null && filled && group instanceof Heading && !outside) chips.add((Heading) group);
            if (filled && !outside && !(tile && !expanded) && (page == null || group == page)) {
                listedIn[CategoryGroups.of(group)]++;
                if (group.getParent() != screen) screen.addPreference(group);
            } else if (group.getParent() == screen) screen.removePreference(group);
        }
        // A group's name over its first category, while they're listed as rows and every group shows.
        boolean labelled = listing && page == null && !gridOn && shownGroup < 0;
        for (CategoryGroups.Label label : groupLabels) {
            if (labelled && listedIn[label.group] > 0) {
                if (label.getParent() != screen) screen.addPreference(label);
            } else if (label.getParent() == screen) screen.removePreference(label);
        }
        if (categoryGrid != null) {
            if (!tiles.isEmpty()) {
                categoryGrid.show(tiles);
                if (categoryGrid.getParent() != screen) screen.addPreference(categoryGrid);
            } else if (categoryGrid.getParent() == screen) screen.removePreference(categoryGrid);
        }
        if (categoryStrip != null) {
            // The list's group chips went with the redesign (#970): each group's name heads its own
            // card. A category's page keeps its chips, which move sideways, never deeper. Settings
            // Meta can see is no category, so it has none (#1094).
            boolean shown = page instanceof Heading && page != metaSection && chips.size() > 1;
            if (shown) categoryStrip.show(chips, (Heading) page);
            if (shown) {
                if (categoryStrip.getParent() != screen) screen.addPreference(categoryStrip);
            } else if (categoryStrip.getParent() == screen) screen.removePreference(categoryStrip);
            attachPinnedStrip();
            showPinnedStrip();
        }
        // Settings Meta can see (#1094): its page under Search, the way a category's opens, and on
        // the home page the row that opens it, while the build has a switch for it to list.
        if (metaSection != null) {
            if (page == metaSection) {
                // On the screen first: a group takes rows only once it has the screen's PreferenceManager.
                if (metaSection.getParent() != screen) screen.addPreference(metaSection);
                // The same page lists What's new (#1176), under its own name.
                metaSection.setTitle(whatsNewShown ? L10n.t("What's new") : L10n.t("Settings Meta can see"));
                metaSection.icon = whatsNewShown ? SettingsIcons.UPDATES : SettingsIcons.PRIVACY;
                fillMetaPage(metaSection);
                metaSection.display(false, true, named);
                metaSection.showHero(true);
            } else if (metaSection.getParent() == screen) screen.removePreference(metaSection);
        }
        if (metaEntry != null) {
            if (home && anyMetaRow()) {
                if (metaEntry.getParent() != screen) screen.addPreference(metaEntry);
            } else if (metaEntry.getParent() == screen) screen.removePreference(metaEntry);
        }
        if (whatsNewEntry != null) {
            // It leaves once its list has been opened (#1176).
            if (home && !NewRowDots.whatsNewOpened() && anyWhatsNew()) {
                if (whatsNewEntry.getParent() != screen) screen.addPreference(whatsNewEntry);
            } else if (whatsNewEntry.getParent() == screen) screen.removePreference(whatsNewEntry);
        }
        // Actions below the categories remain on the same page.
        Row[] loose = {report, support};
        String[] looseAliases = {" github bug issue", " ko-fi kofi donate coffee"};
        for (int i = 0; i < loose.length; i++) {
            Row row = loose[i];
            if (row == null) continue;
            String text = searchText(row.getTitle()) + " " + searchText(row.getSummary()) + looseAliases[i];
            boolean match = SearchWords.holdsAll(text, needs);
            boolean shown = match && page == null;
            if (terms.length > 0 && match) matches++;
            if (shown) {
                if (row.getParent() != screen) screen.addPreference(row);
            } else if (row.getParent() == screen) screen.removePreference(row);
        }
        // If your account gets suspended, right above Support HushGram: open in place after a tap on its
        // heading, and in a search, its rows that match. Never a tile, a chip or a page of its own.
        if (suspended != null) {
            boolean open = !listing || suspendedOpen;
            String heading = searchText(suspended.getTitle()) + " " + searchText(suspended.getSummary());
            boolean filled = false;
            for (Preference row : suspendedRows) {
                String text = heading + " " + searchText(row.getTitle()) + " " + searchText(row.getSummary())
                        + " banned ban suspended suspension disabled disable appeal locked account help";
                boolean match = SearchWords.holdsAll(text, needs);
                if (terms.length > 0 && match) matches++;
                filled |= match;
                if (open && match) {
                    if (row.getParent() != suspended) suspended.addPreference(row);
                } else if (row.getParent() == suspended) suspended.removePreference(row);
            }
            suspended.display(listing, open, named);
            if (filled && page == null) {
                if (suspended.getParent() != screen) screen.addPreference(suspended);
            } else if (suspended.getParent() == screen) screen.removePreference(suspended);
        }
        if (resetRow != null) {
            if (resets) {
                if (resetRow.getParent() != screen) screen.addPreference(resetRow);
            } else if (resetRow.getParent() == screen) screen.removePreference(resetRow);
        }
        // An Undo belongs to the page it put back; another page, or a search, lets it go.
        if (undoPage != null && undoPage != page) {
            undoPage = null;
            if (getParentFragment() instanceof SettingsDialog) ((SettingsDialog) getParentFragment()).hideUndo();
        }
        // removePreference notifies even when absent. No-op changes mustn't rebind live Cancel.
        if (terms.length > 0 && matches == 0) {
            if (noSearchResults.getParent() != screen) screen.addPreference(noSearchResults);
        } else if (noSearchResults.getParent() == screen) screen.removePreference(noSearchResults);
        // Last, after every row that sets its own state has: a locked page greys them all again.
        showLock();
    }

    /**
     * Lock these settings (#301): what the lock's row says now, and while the settings are locked,
     * every row that changes something greyed out. When they open, the rows it greyed come back and
     * each row's own rules run again. While a wait or the open time runs, it runs again within a
     * minute, so the page opens and locks on time.
     */
    void showLock() {
        if (showingLock) return;
        showingLock = true;
        try {
            lockRefresh.removeCallbacks(lockTick);
            SettingsLock.forgetSpentAsk();
            SettingsLock.State state = SettingsLock.state();
            if (settingsLock != null) showLockRow(settingsLock, state);
            lockHolds = state == SettingsLock.State.LOCKED || state == SettingsLock.State.WAITING;
            if (lockHolds) {
                for (Preference row : everyRow()) holdLocked(row);
                holdLocked(resetRow);
                closeMutatingDialogs();
            } else if (!lockedRows.isEmpty()) {
                for (Preference row : lockedRows) row.setEnabled(true);
                lockedRows.clear();
                if (getPreferenceScreen() != null) updateUIAvailability();
                setResumeControlsEnabled(!resumingFromOverview);
                showClearPositions();
                showConfiguration();
            }
            long left = SettingsLock.left();
            if (left > 0 && isResumed()) lockRefresh.postDelayed(lockTick, Math.min(left, 60_000L));
        } finally {
            showingLock = false;
        }
        // The lock can close on its own clock, and a save can stop while the page is away: refold.
        // Only the list folds it. On its own page it never folds, so there is nothing to compare,
        // and one refold settles it: a second pass would only spin. Folded to a tile in grid mode,
        // or outside the group the chips picked, it's off the list but still folded, so it counts.
        if (!refolding && recovery instanceof Heading && categoryPages()
                && shownPage() == null && searchQuery.trim().isEmpty()
                && ((Heading) recovery).collapsible == recoveryHeldOpen()) {
            refolding = true;
            try {
                filterSettings();
            } finally {
                refolding = false;
            }
        }
    }

    /** Greys out [row] while the settings are locked, unless it changes nothing or it's the lock itself. */
    void holdLocked(@Nullable Preference row) {
        if (!lockHolds || row == null || !row.isEnabled() || !lockable(row)) return;
        row.setEnabled(false);
        lockedRows.add(row);
    }

    /**
     * Whether the lock greys [row] out. The lock's own row, both exports, Patch health, Debug logging,
     * clearing the diagnostic data and the About rows stay open: none of them changes how Instagram acts.
     */
    boolean lockable(Preference row) {
        if (row == settingsLock || row == exportConfiguration || row == exportDiagnostics
                || row instanceof ClearRow || !row.isSelectable()) return false;
        String key = row.getKey();
        if (BaseSettings.DEBUG.key.equals(key) || PATCH_HEALTH_ROW_KEY.equals(key)) return false;
        // Switching Pause off only brings every switch back, so it stays open while paused.
        if (BaseSettings.PAUSED.key.equals(key) && BaseSettings.PAUSED.savedValue()) return false;
        List<Preference> aboutRows = about == null ? null : searchableRows.get(about);
        return aboutRows == null || !aboutRows.contains(row);
    }

    /** Native Save may already be posted when its page closes. An approval received later may not. */
    static boolean allowMutation(Preference row, boolean needsLivePage) {
        HushgramPreferenceFragment owner = mutationOwner(row);
        if (needsLivePage && mutationOwners.containsKey(row)
                && (owner == null || !owner.isAdded() || owner.getView() == null
                || owner.getActivity() == null || owner.getActivity().isFinishing()
                || owner.getActivity().isDestroyed() || !owner.everyRow().contains(row))) return false;
        boolean exempt = owner != null ? !owner.lockable(row)
                : BaseSettings.DEBUG.key.equals(row.getKey())
                || (BaseSettings.PAUSED.key.equals(row.getKey()) && BaseSettings.PAUSED.savedValue());
        if (!SettingsLock.locked() || exempt) return true;
        sayLocked();
        if (owner != null) Utils.runOnMainThread(() -> {
            if (owner.getView() != null) owner.showLock();
        });
        return false;
    }

    boolean allowMutation() {
        if (!SettingsLock.locked()) return true;
        sayLocked();
        Utils.runOnMainThread(() -> { if (getView() != null) showLock(); });
        return false;
    }

    /**
     * Puts what a search is most likely after first: a row whose title holds every term comes
     * before the rows that only mention it, and a section with such a row before the others.
     * "Start tab" used to list most of the Tab bar page ahead of Start tab itself, since each
     * summary there says "Restart Instagram" (S25, 2026-10-13). What matches stays as it was,
     * anywhere in a word, because German and Korean write compounds as one word. Rows only ever
     * move down, so Search stays first, and with no terms everything is back where it was built.
     */
    private void rankForSearch(String[][] needs) {
        if (needs.length == 0) {
            restoreOrders();
            return;
        }
        for (Map.Entry<PreferenceCategory, List<Preference>> section : searchableRows.entrySet()) {
            boolean named = SearchWords.holdsAll(searchText(section.getKey().getTitle()), needs);
            for (Preference row : section.getValue()) {
                boolean inTitle = SearchWords.holdsAll(searchText(row.getTitle()), needs);
                named |= inTitle;
                rank(row, !inTitle);
            }
            rank(section.getKey(), !named);
        }
    }

    /**
     * Puts back every order a search moved. It goes by what was moved, not by what a search can
     * still find, so a row that left the search doesn't keep its moved place.
     */
    void restoreOrders() {
        for (Map.Entry<Preference, Integer> moved : builtOrders.entrySet()) {
            if (moved.getKey().getOrder() != moved.getValue()) moved.getKey().setOrder(moved.getValue());
        }
        builtOrders.clear();
    }

    /**
     * Where the view switches and Export and Import go on the home page (#970). With the categories
     * showing, the switches sit at the bottom under Report a problem; the long list keeps its switch
     * under Search. Export and Import go to the bottom of the home page, over If your account gets
     * suspended (#984); off the home page they keep their category's order.
     */
    private void placeHomeRows(boolean home, boolean pages) {
        if (viewToggle != null) reorder(viewToggle, pages ? BOTTOM_VIEW_TOGGLE_ORDER : VIEW_TOGGLE_ORDER);
        if (exportConfiguration != null) reorder(exportConfiguration, home ? BOTTOM_EXPORT_ORDER : EXPORT_ORDER);
        if (importConfiguration != null) reorder(importConfiguration, home ? BOTTOM_IMPORT_ORDER : IMPORT_ORDER);
    }

    /**
     * Gives [row] the order [order], keeping a search's ranking of it: a ranked row stays ranked. A
     * row on the screen goes back in at its new place at once, since a group only sorts its rows
     * when it adds one or the list redraws.
     */
    private void reorder(Preference row, int order) {
        Integer built = builtOrders.get(row);
        int now = order;
        if (built != null) {
            if (row.getOrder() != built) now = order + RANKED_LATER;
            builtOrders.put(row, order);
        }
        if (row.getOrder() == now) return;
        PreferenceGroup in = row.getParent();
        if (in != null) in.removePreference(row);
        row.setOrder(now);
        if (in != null) in.addPreference(row);
    }

    private void rank(Preference item, boolean later) {
        Integer built = builtOrders.get(item);
        if (built == null) {
            if (!later) return;
            built = item.getOrder();
            builtOrders.put(item, built);
        }
        int order = later ? built + RANKED_LATER : built;
        if (item.getOrder() != order) item.setOrder(order);
    }

    /** Every row in the categories, on the screen or kept off it by a folded category or a search. */
    List<Preference> everyRow() {
        List<Preference> rows = new ArrayList<>();
        for (List<Preference> section : searchableRows.values()) rows.addAll(section);
        return rows;
    }

    void showConfiguration() {
        refreshFontRows();
        boolean busy = changingConfiguration || documentRequest != 0 || ExportStatus.CONFIGURATION.active() || Fonts.importActive();
        showSaveTree(busy);
        if (exportConfiguration != null) {
            exportConfiguration.setEnabled(!busy);
            ExportStatus.State state = ExportStatus.CONFIGURATION.state();
            if (state != null) exportConfiguration.setSummary(state.message);
        }
        if (exportDiagnostics != null) {
            ExportStatus.State state = ExportStatus.DIAGNOSTICS.state();
            exportDiagnostics.setEnabled(state == null || !state.active);
            if (state != null) exportDiagnostics.setSummary(state.message);
        }
        if (importConfiguration != null) importConfiguration.setEnabled(!busy);
        if (resetAllConfiguration != null) resetAllConfiguration.setEnabled(!busy);
        if (importConfiguration != null && importFeedback != null) importConfiguration.setSummary(importFeedback);
        if (undoConfiguration != null) {
            Row row = undoConfiguration;
            long token = ConfigurationBackup.undoToken();
            long deadline = ConfigurationBackup.undoDeadline(token);
            row.setEnabled(!busy && deadline != 0);
            row.setSummary(deadline != 0
                    ? L10n.f("Undo is available until %1$s. Restarting Instagram discards Undo.",
                    DateFormat.getTimeInstance(DateFormat.MEDIUM, L10n.locale(row.getContext())).format(
                            new Date(System.currentTimeMillis() + Math.max(0, deadline - SystemClock.elapsedRealtime()))))
                    : L10n.t("No settings import to undo."));
            row.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                @Override public boolean onPreferenceClick(Preference preference) {
                    if (isResumed() && undoConfiguration == row && row.isEnabled()
                            && row.getOnPreferenceClickListener() == this) changeConfiguration(null, token);
                    return true;
                }
            });
        }
        scheduleUndoExpiry();
        filterSettings();
    }

    private void refreshFontRows() {
        boolean busy = Fonts.importActive() || documentRequest != 0;
        for (String key : new String[]{Settings.FONT.key, Settings.STORY_FONTS.key, Settings.STORY_EMOJI.key, STORY_FONTS_ROW,
                Settings.EMOJI_FONT.key, Settings.IOS_SHARED_POST_FONT.key}) {
            Preference row = findPreference(key);
            if (row == null) continue;
            Setting<?> setting = Setting.getSettingFromPath(key);
            if (setting == null) row.setEnabled(!busy);
            else updatePreferenceAvailability(row, setting);
            if (busy) row.setEnabled(false);
            holdLocked(row);
        }
    }

    void exportConfiguration(Uri uri) {
        String token = configurationExportToken;
        if (!ExportStatus.CONFIGURATION.start(token, L10n.t("Exporting HushGram settings..."))) return;
        Context context = getContext();
        if (context == null) {
            ExportStatus.CONFIGURATION.finish(token, L10n.t("Couldn't export HushGram settings. Try another file."));
            return;
        }
        Context application = context.getApplicationContext();
        final Context app = application == null ? context : application;
        showConfiguration();
        if (!Utils.runOnBackgroundThread(() -> {
            try {
                writeConfiguration(app.getContentResolver(), uri, ConfigurationBackup.export());
                ExportStatus.CONFIGURATION.finish(token, L10n.t("HushGram settings exported."));
                Utils.showToastLong(L10n.t("HushGram settings exported."));
            } catch (Exception failure) {
                Logger.printInfo(() -> "Configuration export failed");
                ExportStatus.CONFIGURATION.finish(token, L10n.t("Couldn't export HushGram settings. Try another file."));
                Utils.showToastLong(L10n.t("Couldn't export HushGram settings. Try another file."));
            } finally {
                // An Error past the catch still ends the export, or every settings action stays busy until a restart.
                if (ExportStatus.CONFIGURATION.finish(token, L10n.t("Couldn't export HushGram settings. Try another file."))) {
                    Utils.showToastLong(L10n.t("Couldn't export HushGram settings. Try another file."));
                }
            }
        })) {
            ExportStatus.CONFIGURATION.finish(token, L10n.t("Couldn't start that. Try again."));
            configurationQueueFull();
        }
    }

    /** Undo always remains Undo, even if its expiration callback hasn't reached the screen yet. */
    void changeConfiguration(@Nullable Uri uri, long token) {
        if (changingConfiguration || ExportStatus.CONFIGURATION.active()) return;
        // A file or an Undo arriving after the settings locked again (#301) changes nothing.
        if (SettingsLock.locked()) {
            showConfiguration();
            sayLocked();
            return;
        }
        // These settings can outlast the unlock that opened them, and the file picker's own screen
        // is a leave that can lock again. A file or an Undo arriving while locked waits for a new
        // unlock; a cancel changes nothing.
        if (MessagesLock.locked()) {
            // The picker's request is spent, so the rows are offered again whatever the answer.
            showConfiguration();
            Activity activity = getActivity();
            if (activity != null) MessagesLock.confirmThen(activity, () -> changeConfiguration(uri, token));
            return;
        }
        boolean undo = uri == null;
        Context context = getContext();
        if (context == null) return;
        changingConfiguration = true;
        showConfiguration();
        if (!Utils.runOnBackgroundThread(() -> {
            byte[] document = null;
            try {
                ConfigurationBackup.Result result;
                if (undo) result = ConfigurationBackup.undo(token, HushgramPreferenceFragment::asyncChangesAllowed);
                else {
                    byte[] bytes;
                    try (java.io.InputStream input = context.getContentResolver().openInputStream(uri)) {
                        bytes = ConfigurationBackup.read(input);
                    }
                    document = bytes;
                    // A provider can fail while closing. Finish all document I/O before values
                    // change, so the failure verdict can truthfully say nothing was applied.
                    result = ConfigurationBackup.restore(bytes, HushgramPreferenceFragment::asyncChangesAllowed);
                }
                if (result == null) showImportFeedback(L10n.t("Undo has expired."));
                else {
                    String message = configurationReceipt(undo, result);
                    // A file or an Undo owes the same restart as flipping each row by hand, so Restart now
                    // shows for it too, and an Undo back to what's running takes it away again. The
                    // receipt asks for a restart only while one is owed, not for every restart choice
                    // the file touched.
                    Utils.runOnMainThread(() -> {
                        boolean owed = false;
                        for (var changed : result.before.entrySet()) owed |= noteRestartPending(changed.getKey(), changed.getValue());
                        showImportFeedback(owed ? message + " " + L10n.t("Restart Instagram to apply these choices.") : message);
                        // The list's row read the accounts when the page opened.
                        Preference saved = result.profiles > 0 && isAdded() ? findPreference(SAVED_PROFILES_ROW) : null;
                        if (saved != null) readSavedProfiles(saved);
                        Preference comments = result.comments > 0 && isAdded() ? findPreference(SAVED_COMMENTS_ROW) : null;
                        if (comments != null) readSavedComments(comments);
                    });
                }
            } catch (ConfigurationBackup.Held held) {
                showImportFeedback(heldMessage());
            } catch (Setting.BatchFailed failure) {
                showImportFeedback(failure.restored
                        ? L10n.t("Couldn't save the settings. The previous values were restored.")
                        : undo ? L10n.t("Undo couldn't fully restore the settings. Check the shown values. Undo has "
                                + "been used up.")
                        : L10n.t("Couldn't save or fully restore the settings. Check the shown values and try Undo."));
            } catch (Exception failure) {
                Logger.printInfo(() -> "Configuration import failed before applying settings");
                // A file of Instagram's flags is the likeliest mix-up (#825), so it's named.
                showImportFeedback(ConfigurationBackup.isFlagsFile(document)
                        ? L10n.t("That's a file of Instagram flags. Nothing changed.")
                        : L10n.t("Couldn't use that file. Your settings haven't changed."));
            } finally { configurationFinished(); }
        })) configurationQueueFull();
    }

    /** Android limits toasts to two lines. Keep complete import/rollback/restart feedback readable. */
    void showImportFeedback(String message) {
        importFeedback = message;
        Utils.showToastLong(message);
        Utils.runOnMainThread(() -> {
            showConfiguration();
        });
    }

    void configurationQueueFull() {
        changingConfiguration = false;
        showConfiguration();
        Utils.showToastLong(L10n.t("Couldn't start that. Try again."));
    }

    void configurationFinished() {
        Utils.runOnMainThread(() -> {
            changingConfiguration = false;
            if (isAdded() && getPreferenceScreen() != null) updateUIToSettingValues();
            showConfiguration();
        });
    }

    /** Clear remains available when playback is off or paused; it never reads media identities. */
    void showClearPositions() {
        Row row = clearPositions;
        if (row == null) return;
        long token = ResumePlayback.undoHistoryToken();
        long deadline = ResumePlayback.undoHistoryDeadline(token);
        boolean undo = deadline != 0;
        row.setEnabled(!changingPositions);
        row.setTitle(changingPositions ? L10n.t("Updating remembered positions...")
                : undo ? L10n.t("Undo cleared positions") : L10n.t("Clear remembered positions"));
        row.setSummary(undo
                ? L10n.f("Undo is available until %1$s.",
                DateFormat.getTimeInstance(DateFormat.MEDIUM, L10n.locale(row.getContext())).format(
                        new Date(System.currentTimeMillis() + Math.max(0, deadline - SystemClock.elapsedRealtime()))))
                : L10n.t("HushGram remembers where you stopped in up to 200 videos for 30 days. Tap to clear them "
                        + "from this device."));
        row.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
            @Override public boolean onPreferenceClick(Preference preference) {
                if (isResumed() && clearPositions == row && row.isEnabled()
                        && row.getOnPreferenceClickListener() == this) changePositions(token);
                return true;
            }
        });
        scheduleUndoExpiry();
        filterSettings();
    }

    /** Reopening only schedules the remainder of the original monotonic deadline. */
    private void scheduleUndoExpiry() {
        undoRefresh.removeCallbacks(refreshUndo);
        if (!isResumed()) return;
        long configuration = ConfigurationBackup.undoDeadline(ConfigurationBackup.undoToken());
        long positions = ResumePlayback.undoHistoryDeadline(ResumePlayback.undoHistoryToken());
        long next = configuration == 0 ? positions : positions == 0 ? configuration : Math.min(configuration, positions);
        if (next != 0) undoRefresh.postDelayed(refreshUndo, Math.max(0, next - SystemClock.elapsedRealtime()));
    }

    /** Disk commits run on the existing worker, with immediate feedback and no confirmation. */
    private void changePositions(long token) {
        if (changingPositions || !allowMutation()) return;
        // Honor the action the row offered. An expired Undo must never become another clear
        // while its delayed refresh is still waiting on the main thread.
        boolean undo = token != 0;
        changingPositions = true;
        showClearPositions();
        if (!Utils.runOnBackgroundThread(() -> {
            try {
                if (!asyncChangesAllowed()) {
                    Utils.showToastLong(heldMessage());
                    return;
                }
                if (undo) {
                    boolean restored = ResumePlayback.undoHistory(token);
                    Utils.showToastShort(restored ? L10n.t("Remembered playback positions restored.")
                            : L10n.t("Undo has expired."));
                } else {
                    ResumePlayback.clearHistory();
                    Utils.showToastShort(L10n.t("You cleared the remembered playback positions."));
                }
            } catch (Exception failure) {
                Logger.printException(() -> "Could not update resume history", failure);
                Utils.showToastLong(L10n.t("Couldn't update remembered playback positions."));
            } finally {
                Utils.runOnMainThread(() -> {
                    changingPositions = false;
                    showClearPositions();
                });
            }
        })) {
            changingPositions = false;
            showClearPositions();
            Utils.showToastLong(L10n.t("Couldn't update remembered playback positions."));
        }
    }

    /** Inline input. Its query is local to this page and never becomes a stored setting. */
    final class SearchRow extends Preference {
        SearchRow(Context context) { super(context); }

        @Override protected View onCreateView(android.view.ViewGroup parent) {
            Context context = getContext();
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            int touch = Math.round(48 * context.getResources().getDisplayMetrics().density);
            float density = context.getResources().getDisplayMetrics().density;
            int inset = Math.round(ScreenColors.CARD_SIDE_DP * density);
            int gap = Math.round(4 * density);
            paint(row);
            row.setAddStatesFromChildren(true);
            row.setPaddingRelative(inset + Math.round(14 * density), gap, inset + Math.round(4 * density), gap);
            row.setMinimumHeight(touch + 2 * gap);
            // Its children own the accessible actions; the row only anchors ListView selection.
            row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            // Legacy ListView refocuses a row during layout. Keep focus on its typing field.
            row.setDescendantFocusability(android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS);
            EditText field = new EditText(context);
            field.setTag("hushgram-settings-search");
            field.setSaveEnabled(false);
            field.setSingleLine(true);
            field.setTextSize(16);
            ScreenColors.styleField(field);
            // The whole search row owns the surface, including its clear action.
            field.setBackground(null);
            field.setPaddingRelative(0, Math.round(10 * density), 0, Math.round(10 * density));
            field.setHint(L10n.t("Search settings"));
            field.setContentDescription(L10n.t("Search settings"));
            // The hint and the query start by the magnifier, on the right in a right-to-left layout.
            field.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            field.setCompoundDrawablePadding(Math.round(12 * context.getResources().getDisplayMetrics().density));
            field.setMinimumHeight(touch);
            field.setText(searchQuery);
            SearchFocus focus = new SearchFocus(this, row);
            field.setAccessibilityDelegate(focus);
            row.addOnAttachStateChangeListener(focus);
            row.addView(field, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            Button clear = new Button(context);
            clear.setTag(SEARCH_CLEAR);
            clear.setText("");
            clear.setAllCaps(false);
            clear.setTextSize(24);
            int crossSize = Math.round(20 * density);
            clear.setContentDescription(L10n.t("Clear search"));
            clear.setTooltipText(L10n.t("Clear search"));
            int crossPadding = (touch - crossSize) / 2;
            clear.setPaddingRelative(crossPadding, 0, crossPadding, 0);
            clear.setMinimumWidth(touch);
            clear.setMinimumHeight(touch);
            clear.setEnabled(!searchQuery.isEmpty());
            clear.setVisibility(searchQuery.isEmpty() ? View.INVISIBLE : View.VISIBLE);
            clear.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    if (!SearchFocus.canAct(SearchRow.this, row, host)) {
                        info.setEnabled(false);
                        info.setClickable(false);
                        info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
                    }
                }

                @Override public boolean performAccessibilityAction(View host, int action, Bundle arguments) {
                    if (action == AccessibilityNodeInfo.ACTION_CLICK
                            && !SearchFocus.canAct(SearchRow.this, row, host)) return false;
                    return super.performAccessibilityAction(host, action, arguments);
                }
            });
            clear.setOnClickListener(view -> {
                if (SearchFocus.canAct(this, row, view)) field.setText("");
            });
            row.addView(clear, new LinearLayout.LayoutParams(touch, LinearLayout.LayoutParams.WRAP_CONTENT));
            field.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
                @Override public void afterTextChanged(Editable text) {
                    // A bind that only puts the search back into this field starts no new search.
                    if (!searchQuery.contentEquals(text) && SearchFocus.canAct(SearchRow.this, row, field)) {
                        searchSettings(text.toString());
                    }
                    clear.setEnabled(text.length() > 0);
                    clear.setVisibility(text.length() == 0 ? View.INVISIBLE : View.VISIBLE);
                }
            });
            paintSearch(row);
            return row;
        }

        /**
         * The query, its placeholder, the magnifier at the field's start and the clear cross, in the
         * colours on show, so a flip of Light settings page repaints them with the card (#762).
         */
        private void paintSearch(View row) {
            ScreenColors colors = ScreenColors.current();
            Context context = row.getContext();
            int size = Math.round(20 * context.getResources().getDisplayMetrics().density);
            View found = row.findViewWithTag("hushgram-settings-search");
            if (found instanceof EditText) {
                EditText field = (EditText) found;
                field.setTextColor(colors.title);
                field.setHintTextColor(ScreenColors.dimmedWhenDisabled(colors.hint));
                field.setHighlightColor(ScreenColors.half(colors.accent));
                // A magnifier at the field's start, as every row starts with an icon. A screen reader
                // already hears the field's name, and a compound drawable isn't read.
                android.graphics.drawable.Drawable glass = SettingsIcons.icon(context, SettingsIcons.SEARCH, colors.summary);
                glass.setBounds(0, 0, size, size);
                field.setCompoundDrawablesRelative(glass, null, null, null);
            }
            View clear = row.findViewWithTag(SEARCH_CLEAR);
            if (clear instanceof Button) {
                ((Button) clear).setTextColor(colors.heading);
                android.graphics.drawable.Drawable cross = SettingsIcons.icon(context, SettingsIcons.CLOSE, colors.heading);
                cross.setBounds(0, 0, size, size);
                ((Button) clear).setCompoundDrawablesRelative(cross, null, null, null);
                ScreenColors.styleIconAction(clear);
            }
        }

        /**
         * The field in the colours on show: filled like the cards, with no edge (#970) but the heading
         * blue's while it has focus. Instagram's flat look keeps its outline, since its fill is the
         * page's. The row keeps the fill in its tag, so a bind while typing keeps its drawable.
         */
        private void paint(View row) {
            ScreenColors colors = ScreenColors.current();
            row.setTag(colors.rows);
            float density = row.getResources().getDisplayMetrics().density;
            int inset = Math.round(ScreenColors.CARD_SIDE_DP * density);
            int gap = Math.round(4 * density);
            android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
            for (boolean focused : new boolean[]{true, false}) {
                android.graphics.drawable.GradientDrawable surface = new android.graphics.drawable.GradientDrawable();
                surface.setColor(colors.rows);
                surface.setCornerRadius(Math.round(ScreenColors.CARD_RADIUS_DP * density));
                if (focused) surface.setStroke(Math.max(1, Math.round(2 * density)), colors.heading);
                else if (colors.flat) surface.setStroke(Math.round(density), colors.outline);
                states.addState(focused ? new int[]{android.R.attr.state_focused} : new int[]{},
                        new android.graphics.drawable.InsetDrawable(surface, inset, gap, inset, gap));
            }
            // An inset background sets the view's padding to its insets. Keep the row's own.
            int start = row.getPaddingStart(), top = row.getPaddingTop();
            int end = row.getPaddingEnd(), bottom = row.getPaddingBottom();
            row.setBackground(states);
            row.setPaddingRelative(start, top, end, bottom);
        }

        /**
         * A flip of Black settings page repaints the card each row view was built with (#455). The list
         * keeps more than one view of this row, so the colour is read off the view, not the row.
         */
        @Override protected void onBindView(View view) {
            super.onBindView(view);
            // The list keeps more than one view of this row, and a search ended by Back cleared only
            // the field it found: the one on screen came back still showing the old words (S25,
            // 2026-12-03). Each bind puts the search as it stands into the field it shows.
            View found = view.findViewWithTag("hushgram-settings-search");
            if (found instanceof EditText && !searchQuery.contentEquals(((EditText) found).getText())) {
                EditText field = (EditText) found;
                field.setText(searchQuery);
                field.setSelection(searchQuery.length());
            }
            if (fold(view, searchFolded())) return;
            if (Integer.valueOf(ScreenColors.current().rows).equals(view.getTag())) return;
            paint(view);
            paintSearch(view);
        }

        /**
         * Folds [view] to nothing while [folded], so a category's page starts with its tabs and rows,
         * and puts it back as built otherwise. Answers whether it's folded. A folded view drops its
         * paint, so the one that opens is painted afresh.
         */
        private boolean fold(View view, boolean folded) {
            if (!(view instanceof LinearLayout)) return false;
            LinearLayout row = (LinearLayout) view;
            View field = row.findViewWithTag("hushgram-settings-search");
            View clear = row.findViewWithTag(SEARCH_CLEAR);
            if (folded) {
                if (field != null) field.setVisibility(View.GONE);
                if (clear != null) clear.setVisibility(View.GONE);
                row.setBackground(null);
                row.setTag(null);
                row.setPadding(0, 0, 0, 0);
                row.setMinimumHeight(0);
                return true;
            }
            float density = row.getResources().getDisplayMetrics().density;
            int inset = Math.round(ScreenColors.CARD_SIDE_DP * density);
            int gap = Math.round(4 * density);
            int touch = Math.round(48 * density);
            if (field != null) field.setVisibility(View.VISIBLE);
            if (clear != null) clear.setVisibility(searchQuery.isEmpty() ? View.INVISIBLE : View.VISIBLE);
            row.setPaddingRelative(inset + Math.round(14 * density), gap, inset + Math.round(4 * density), gap);
            row.setMinimumHeight(touch + 2 * gap);
            return false;
        }
    }

    /**
     * The first row: whether HushGram is on, and why not when it isn't. Paused by safe mode or the
     * marker file, a tap turns it back on from the next start.
     */
    Preference statusCard(Context context) {
        Row card = new Row(context);
        card.setKey("hushgram_status");
        card.setPersistent(false);
        card.setEnabled(!resumingFromOverview);
        boolean paused = HushgramPause.isPaused();
        ScreenColors palette = ScreenColors.current();
        card.setIcon(SettingsIcons.icon(context, paused ? SettingsIcons.PAUSE : SettingsIcons.PATCHED,
                paused ? palette.summary : palette.heading));
        statusCard = card;
        if (!paused) {
            card.setTitle(L10n.t("HushGram is on"));
            card.setSelectable(false);
            showStatus(card, context);
            return card;
        }
        card.setTitle(L10n.t("HushGram is paused"));
        showStatus(card, context);
        // A tap acts at once, taking the pause off the next start, and the card says so in words.
        card.actsAtOnce = true;
        card.setOnPreferenceClickListener(p -> {
            resumeFromOverview();
            return true;
        });
        return card;
    }

    void resumeFromOverview() {
        Context context = getContext();
        Activity activity = getActivity();
        if (resumingFromOverview || context == null || statusCard == null || getView() == null
                || activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        Context application = context.getApplicationContext();
        Context storage = application == null ? context : application;
        resumingFromOverview = true;
        setResumeControlsEnabled(false);
        if (!Utils.runOnBackgroundThread(() -> {
            HushgramPause.Reason kept = null;
            try { kept = HushgramPause.turnBackOn(storage); }
            catch (RuntimeException failure) {
                Logger.printInfo(() -> "HushGram pause recovery failed", failure);
            } finally {
                HushgramPause.Reason still = kept;
                Utils.runOnMainThread(() -> resumeFromOverviewFinished(still));
            }
        })) resumeFromOverviewFinished(null);
    }

    private void setResumeControlsEnabled(boolean enabled) {
        if (statusCard != null) statusCard.setEnabled(enabled);
        Preference pause = findPreference(BaseSettings.PAUSED.key);
        if (pause != null) pause.setEnabled(enabled && BaseSettings.PAUSED.isAvailable());
        holdLocked(pause);
    }

    private void resumeFromOverviewFinished(@Nullable HushgramPause.Reason still) {
        resumingFromOverview = false;
        Context context = getContext();
        Activity activity = getActivity();
        if (context == null || statusCard == null || getView() == null || activity == null
                || activity.isFinishing() || activity.isDestroyed()) return;
        setResumeControlsEnabled(true);
        // The switch shows what was kept. Setting it to off here would write off through the
        // preference itself when the store had just refused to.
        Preference pause = findPreference(BaseSettings.PAUSED.key);
        if (pause != null) syncSettingWithPreference(pause, BaseSettings.PAUSED, true);
        if (still == HushgramPause.Reason.MARKER_FILE) {
            String file = L10n.isolate(HushgramPause.MARKER_FILE_NAME);
            String folder = L10n.isolate(markerFolder(context.getPackageName()));
            String left = L10n.f("The file %1$s couldn't be removed. Delete it from %2$s to turn HushGram back on.",
                    file, folder);
            statusCard.setSummary(left);
            Utils.showToastLong(left);
            return;
        }
        if (still != HushgramPause.Reason.NONE) {
            Utils.showToastLong(L10n.t("Couldn't turn HushGram back on. Try again."));
        }
        showStatus(statusCard, context);
        showRestart();
    }

    /**
     * Whether Restart now is offered. Pausing HushGram or turning it back on changes what the next
     * start runs, so that alone offers it (#146: flipping Pause offered nothing to tap). While the
     * pause holds through the next start too, a restart applies nothing and the bar stays off.
     */
    boolean restartActionAvailable() {
        Context context = getContext();
        if (context == null) return false;
        boolean pausedNext = HushgramPause.pausesNextStart(context);
        if (pausedNext != HushgramPause.isPaused()) return true;
        return !pausedNext && (RestartNow.owed() || Fonts.restartPending() || EmojiFonts.restartPending());
    }

    /**
     * Closes every dialog this page has open over itself: its lists and notes, a row's choices or
     * text box, and Set a PIN. The lock's cover over the settings goes in the settings' own window,
     * under these, so once the lock is back they'd still show what they show (the hidden chats, by
     * name) and still take a tap. Closed like a tap outside them, nothing in them is saved.
     */
    void closeDialogs() {
        for (Dialog dialog : new ArrayList<>(shownDialogs)) dialog.dismiss();
        shownDialogs.clear();
        mutatingDialogs.clear();
        PinLock.closeNew();
        PreferenceScreen screen = getPreferenceScreen();
        if (screen != null) closeRowDialogs(screen);
    }

    private void closeMutatingDialogs() {
        for (Dialog dialog : new ArrayList<>(mutatingDialogs)) dialog.dismiss();
        mutatingDialogs.clear();
        PinLock.closeNew();
        for (Preference row : everyRow()) {
            if (!lockable(row) || !(row instanceof DialogPreference)) continue;
            Dialog dialog = ((DialogPreference) row).getDialog();
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
        }
    }

    private static void closeRowDialogs(PreferenceGroup group) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference row = group.getPreference(i);
            if (row instanceof PreferenceGroup) closeRowDialogs((PreferenceGroup) row);
            if (!(row instanceof DialogPreference)) continue;
            Dialog dialog = ((DialogPreference) row).getDialog();
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
        }
    }

    /** A switch row, which a screen reader calls a switch and reads as on or off. */
    static final class Toggle extends SwitchPreference {
        Toggle(Context context) {
            super(context);
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            // A greyed-out row's line says why, so it stays in sight; one with a picture keeps its "?" for it.
            // One that names the switch to turn on first has its own description behind its "?".
            if (!isEnabled() && ScreenColors.restingLine(this) != getSummary()) {
                DescriptionInfo.bindResting(view, getSummary(), getKey());
            } else {
                DescriptionInfo.bind(view, isEnabled() ? getSummary() : null, getSummary(), getKey());
            }
            view.setAccessibilityDelegate(new RowSemantics(this, Switch.class));
        }
    }

    /**
     * The words Hide reels by caption words looks for, typed with commas or new lines between them,
     * as Hushfeed's Blocked caption words are, so a list from there pastes in as it is.
     */
    static WordsRow blockedWordsRow(Context context) {
        WordsRow row = new WordsRow(context);
        row.setKey(Settings.REELS_BLOCKED_WORDS.key);
        row.setTitle(L10n.t("Blocked words"));
        row.setDialogTitle(L10n.t("Blocked words"));
        row.setDialogMessage(L10n.t("Words or phrases, with a comma or a new line between them. Capital letters don't "
                + "matter, a hashtag works too, and an @name hides that account's posts."));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setMaxLines(6);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ConfigurationBackup.MAX_WORDS_TEXT)});
        row.setText(Settings.REELS_BLOCKED_WORDS.savedValue());
        return row;
    }

    /**
     * The languages Hide reels in other languages keeps, typed as codes or names with commas or new
     * lines between them. Its summary names what was understood and any piece that wasn't (#495).
     */
    static WordsRow keptLanguagesRow(Context context) {
        WordsRow row = new WordsRow(context) {
            @Override String summaryFor(String text) {
                return CaptionLanguage.summary(text);
            }
        };
        row.setKey(Settings.REELS_KEPT_LANGUAGES.key);
        row.setTitle(L10n.t("Languages to keep"));
        row.setDialogTitle(L10n.t("Languages to keep"));
        row.setDialogMessage(L10n.t("Language codes or names, with a comma or a new line between them, like en, "
                + "Hindi or Español. Leave it empty to keep your phone's languages."));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setMaxLines(4);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ConfigurationBackup.MAX_WORDS_TEXT)});
        row.setText(Settings.REELS_KEPT_LANGUAGES.savedValue());
        return row;
    }

    /**
     * The languages Translate comments automatically leaves alone, typed like Languages to keep. Its
     * summary names what was understood and any piece that wasn't (#920).
     */
    static WordsRow skipLanguagesRow(Context context) {
        WordsRow row = new WordsRow(context) {
            @Override String summaryFor(String text) {
                return CaptionLanguage.leftAloneSummary(text);
            }
        };
        row.setKey(Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.key);
        row.setTitle(L10n.t("Languages to leave alone"));
        row.setDialogTitle(L10n.t("Languages to leave alone"));
        row.setDialogMessage(L10n.t("Language codes or names, with a comma or a new line between them, like en, "
                + "Hindi or Español. Comments in these stay as written. Leave it empty to translate every language."));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setMaxLines(4);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ConfigurationBackup.MAX_WORDS_TEXT)});
        row.setText(Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.savedValue());
        return row;
    }

    /**
     * What the blocked words row says under its title: how many words it holds, or that it has none,
     * and on a line of its own how much they've hidden once they've hidden anything (#807). With
     * Blocked words as regular expressions on, a line names each entry matched as plain words (#883).
     */
    static String blockedWordsSummary(String stored) {
        return blockedWordsSummary(stored, Settings.CAPTION_WORDS_AS_PATTERNS.savedValue());
    }

    static String blockedWordsSummary(String stored, boolean patterns) {
        int count = CaptionWordReels.words(stored).size();
        String words = count == 0 ? L10n.t("No words yet")
                : L10n.quantity(count, "%1$d word", "%1$d words", count);
        List<String> plain = patterns ? CaptionWordReels.notPatterns(stored) : null;
        if (plain != null && !plain.isEmpty()) words += "\n" + L10n.f("Matched as plain words: %1$s", L10n.join(plain));
        String hidden = CaptionWordStats.summary();
        return hidden == null ? words : words + "\n" + hidden;
    }

    /**
     * The blocked words' row. Its summary follows its text, whoever sets it: the person, the shared
     * page syncing it from the setting, or an import.
     */
    static class WordsRow extends EditTextPreference {
        WordsRow(Context context) {
            super(context);
        }

        /** What the row says under its title for [text]. */
        String summaryFor(String text) {
            return blockedWordsSummary(text);
        }

        @Override protected View onCreateDialogView() { return editDialogBody(this); }

        @Override protected void onBindDialogView(View view) {
            getEditText().setText(getText());
        }

        @Override
        public void setText(String text) {
            super.setText(text);
            setSummary(summaryFor(text));
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }

        /** Its edit dialog takes the screen's colours, as the other rows' dialogs do. */
        @Override
        protected void showDialog(Bundle state) {
            super.showDialog(state);
            if (getDialog() instanceof AlertDialog) ScreenColors.dialog((AlertDialog) getDialog());
            fitAboveKeyboard(getDialog());
        }
    }

    /** The usernames Stories priority puts first, one to a line (#451). */
    static AccountsRow priorityAccountsRow(Context context) {
        AccountsRow row = new AccountsRow(context);
        row.setKey(Settings.STORY_PRIORITY_ACCOUNTS.key);
        row.setTitle(L10n.t("Priority accounts"));
        row.setDialogTitle(L10n.t("Priority accounts"));
        row.setDialogMessage(L10n.t("Usernames, one on each line. The first line goes first. To rank them, put a number "
                + "from 1 to 10 after a name, like anna 2. Lower numbers go first, and a name without a number counts "
                + "as 5. A leading @ and capital letters don't matter."));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setMaxLines(8);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ConfigurationBackup.MAX_WORDS_TEXT)});
        row.names = StoryPriority::ranked;
        row.setText(Settings.STORY_PRIORITY_ACCOUNTS.savedValue());
        return row;
    }

    /** The usernames Post priority puts first, typed the way Stories priority's are (#1279). */
    static AccountsRow postPriorityAccountsRow(Context context) {
        AccountsRow row = new AccountsRow(context);
        row.setKey(Settings.POST_PRIORITY_ACCOUNTS.key);
        row.setTitle(L10n.t("Priority accounts"));
        row.setDialogTitle(L10n.t("Priority accounts"));
        row.setDialogMessage(L10n.t("Usernames, one on each line. The first line goes first. To rank them, put a number "
                + "from 1 to 10 after a name, like anna 2. Lower numbers go first, and a name without a number counts "
                + "as 5. A leading @ and capital letters don't matter."));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setMaxLines(8);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ConfigurationBackup.MAX_WORDS_TEXT)});
        row.names = StoryPriority::ranked;
        row.setText(Settings.POST_PRIORITY_ACCOUNTS.savedValue());
        return row;
    }

    /** The people Call blocker's list reads, one to a line (#578). */
    static AccountsRow callBlockAccountsRow(Context context) {
        AccountsRow row = new AccountsRow(context);
        row.setKey(Settings.CALL_BLOCK_ACCOUNTS.key);
        row.setTitle(L10n.t("Your call list"));
        row.setDialogTitle(L10n.t("Your call list"));
        row.setDialogMessage(L10n.t("Usernames, one on each line. A leading @ and capital letters don't matter."));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setMaxLines(8);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ConfigurationBackup.MAX_WORDS_TEXT)});
        row.setText(Settings.CALL_BLOCK_ACCOUNTS.savedValue());
        return row;
    }

    /**
     * The people whose stories never put you on their viewer lists, one to a line, with View stories
     * anonymously off (#1217). A list, not a switch, so it carries no red mark of its own
     * ({@link MetaSees} marks switches only). It sits in View stories anonymously's marked group.
     */
    static AccountsRow storyViewsHiddenFromRow(Context context) {
        AccountsRow row = new AccountsRow(context);
        row.whenEmpty = L10n.t("No one yet");
        row.setKey(Settings.STORY_VIEWS_HIDDEN_FROM.key);
        row.setTitle(L10n.t("Hide my views from"));
        row.setDialogTitle(L10n.t("Hide my views from"));
        row.setDialogMessage(L10n.t("Usernames, one on each line. Their stories won't show you on the viewer list, "
                + "even with View stories anonymously off. A leading @ and capital letters don't matter."));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setMaxLines(8);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ConfigurationBackup.MAX_WORDS_TEXT)});
        row.setText(Settings.STORY_VIEWS_HIDDEN_FROM.savedValue());
        return row;
    }

    /**
     * The usernames Hide accounts from the switcher keeps out, one to a line (#1277). The list names
     * them, so it opens only after [askFirst] says yes.
     */
    static AccountsRow switcherHiddenAccountsRow(Context context, java.util.function.Consumer<Runnable> askFirst) {
        AccountsRow row = new AccountsRow(context);
        row.askFirst = askFirst;
        row.setKey(Settings.SWITCHER_HIDDEN_ACCOUNTS.key);
        row.setTitle(L10n.t("Hidden accounts"));
        row.setDialogTitle(L10n.t("Hidden accounts"));
        row.setDialogMessage(L10n.t("Usernames, one on each line. A leading @ and capital letters don't matter."));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setMaxLines(8);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ConfigurationBackup.MAX_WORDS_TEXT)});
        row.setText(Settings.SWITCHER_HIDDEN_ACCOUNTS.savedValue());
        return row;
    }

    /** The key of the row that lets the switcher's hidden accounts back in for a while. */
    static final String SHOW_HIDDEN_ACCOUNTS_ROW = "hushgram_show_hidden_accounts_row";

    /** Show hidden accounts (#1277): [tapped] asks the PIN or the phone's lock, then lets them in for 5 minutes. */
    static Row showHiddenAccountsRow(Context context, Runnable tapped) {
        Row row = new Row(context);
        row.actsAtOnce = true;
        row.setKey(SHOW_HIDDEN_ACCOUNTS_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("Show hidden accounts"));
        row.setSummary(L10n.t("After your PIN or phone lock, the hidden accounts show in the switcher for 5 minutes."));
        row.setOnPreferenceClickListener(preference -> {
            tapped.run();
            return true;
        });
        return row;
    }

    /** What an accounts row says under its title: how many accounts [listed] holds, or that it has none. */
    static String accountsSummary(List<String> listed) {
        int count = listed.size();
        return count == 0 ? L10n.t("No accounts yet")
                : L10n.quantity(count, "%1$d account", "%1$d accounts", count);
    }

    /**
     * The priority accounts' row, a list typed in a multi-line dialog. Its summary follows its text,
     * whoever sets it: the person, the shared page syncing it from the setting, or an import.
     */
    static final class AccountsRow extends EditTextPreference {
        /** What the summary says while the list holds no one, when that isn't No accounts yet. */
        @Nullable String whenEmpty;

        /** Handed what opens the list, for a list that asks before it shows the names it holds; null opens it at once. */
        @Nullable java.util.function.Consumer<Runnable> askFirst;

        /**
         * How the summary splits the list into names: the way the feature reading the list does, so the count is the
         * names it acts on. The priority lists split as their sorter does, at spaces too (#1271); null for one to a line.
         */
        @Nullable java.util.function.Function<String, List<String>> names;

        AccountsRow(Context context) {
            super(context);
        }

        @Override
        protected void onClick() {
            java.util.function.Consumer<Runnable> ask = askFirst;
            if (ask == null) super.onClick();
            else ask.accept(super::onClick);
        }

        @Override protected View onCreateDialogView() { return editDialogBody(this); }

        @Override protected void onBindDialogView(View view) {
            getEditText().setText(getText());
        }

        @Override
        public void setText(String text) {
            super.setText(text);
            java.util.function.Function<String, List<String>> split = names;
            List<String> listed = split != null ? split.apply(text) : StoryPriority.accounts(text);
            setSummary(whenEmpty != null && listed.isEmpty() ? whenEmpty : accountsSummary(listed));
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }

        /** Its edit dialog takes the screen's colours and shrinks to fit above the keyboard, as the other rows' dialogs do. */
        @Override
        protected void showDialog(Bundle state) {
            super.showDialog(state);
            if (getDialog() instanceof AlertDialog) ScreenColors.dialog((AlertDialog) getDialog());
            fitAboveKeyboard(getDialog());
        }
    }

    /**
     * A number setting's row with a slider under its summary (#391). The slider saves as it's let go, as the
     * row's text, so the page syncs, restores and backs it up as it does a text row, and the summary follows
     * the slider while it moves. The row itself opens nothing: the slider is the control.
     */
    static final class SliderRow extends EditTextPreference {
        private static final String SLIDER = "hushgram_slider";
        final IntegerSetting setting;
        /** How far one notch of the slider moves the value. */
        final int step;
        private final String format;
        /** Told the value as the thumb moves, and -1 once it's let go, by a row that shows the change (#391). */
        @Nullable java.util.function.IntConsumer live;
        /** Why the slider is greyed out, shown in place of its value, or null while it can be used. */
        @Nullable private String reason;
        /** What the summary says for 0 on a slider whose 0 turns it off, or null to show 0 as a number. */
        @Nullable String zero;

        SliderRow(Context context, IntegerSetting setting, int step, String format) {
            super(context);
            this.setting = setting;
            this.step = step;
            this.format = format;
            setKey(setting.key);
            setSelectable(false);
        }

        /**
         * Shows [reason] as the summary while the slider is greyed out, and the value again once it's
         * null, the way the rows of choices that wait on a switch say which one.
         */
        void showSummary(@Nullable String reason) {
            this.reason = reason;
            setSummary(reason != null ? reason : label(valueOf(getText())));
        }

        /** [text] as a value inside the setting's range, or its default when it isn't a number. */
        int valueOf(@Nullable String text) {
            try {
                int value = Integer.parseInt(text == null ? "" : text.trim());
                return Math.max(setting.minimum(), Math.min(setting.maximum(), value));
            } catch (NumberFormatException notANumber) {
                return setting.defaultValue;
            }
        }

        /** The value at the slider's [progress], a {@link #step} a notch from the start of the range. */
        int valueAt(int progress) {
            return Math.max(setting.minimum(), Math.min(setting.maximum(), setting.minimum() + progress * step));
        }

        int progressOf(int value) {
            return Math.round((value - setting.minimum()) / (float) step);
        }

        /**
         * What the summary says for [value], marking the one the bar has always had. Digits follow
         * Instagram's language, as every other row's do, and not the phone's, which can differ.
         */
        String label(int value) {
            if (value == 0 && zero != null) return zero;
            String amount = String.format(L10n.locale(), format, value);
            return value == setting.defaultValue ? L10n.f("%1$s (standard)", amount) : amount;
        }

        @Override
        public void setText(String text) {
            super.setText(text);
            setSummary(reason != null ? reason : label(valueOf(text)));
        }

        /** Saves [value] as the row's text, through the page's listener as any other row's change goes. */
        void choose(int value) {
            String text = String.valueOf(value);
            if (text.equals(getText())) return;
            if (callChangeListener(text)) setText(text);
        }

        @Override
        protected void onClick() {
            // The slider is the control, so there's no dialog to open.
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            SeekBar slider = slider(view);
            if (slider == null) return;
            TextView summary = view.findViewById(android.R.id.summary);
            // Under the title when the number sits at the end of its line, else under the reason.
            if (summary != null && slider.getLayoutParams() instanceof RelativeLayout.LayoutParams) {
                RelativeLayout.LayoutParams below = (RelativeLayout.LayoutParams) slider.getLayoutParams();
                below.addRule(RelativeLayout.BELOW, ScreenColors.atEnd(summary) ? android.R.id.title : android.R.id.summary);
                slider.setLayoutParams(below);
            }
            ScreenColors colors = ScreenColors.current();
            slider.setProgressTintList(ScreenColors.dimmedWhenDisabled(colors.accent));
            slider.setThumbTintList(ScreenColors.dimmedWhenDisabled(colors.accent));
            slider.setOnSeekBarChangeListener(null);
            slider.setMax(progressOf(setting.maximum()));
            slider.setProgress(progressOf(valueOf(getText())));
            slider.setEnabled(isEnabled());
            slider.setContentDescription(getTitle());
            describe(slider, label(valueOf(getText())));
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                private boolean dragging;

                @Override
                public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    String shown = label(valueAt(progress));
                    if (summary != null) summary.setText(shown);
                    describe(bar, shown);
                    if (live != null) live.accept(valueAt(progress));
                    // A key or a screen reader moves it a notch at a time without a drag, so each notch saves.
                    if (!dragging) choose(valueAt(progress));
                }

                @Override
                public void onStartTrackingTouch(SeekBar bar) {
                    dragging = true;
                }

                @Override
                public void onStopTrackingTouch(SeekBar bar) {
                    dragging = false;
                    choose(valueAt(bar.getProgress()));
                    if (live != null) live.accept(-1);
                }
            });
        }

        /** A screen reader reads the value as the summary shows it, not as a share of the slider. */
        private static void describe(SeekBar slider, String shown) {
            if (Build.VERSION.SDK_INT >= 30) slider.setStateDescription(shown);
            else if (slider instanceof ValueSlider) ((ValueSlider) slider).shown = shown;
        }

        /** The row's slider, made under its summary the first time the row's view is bound. */
        @Nullable
        private SeekBar slider(View view) {
            View made = view.findViewWithTag(SLIDER);
            if (made instanceof SeekBar) return (SeekBar) made;
            TextView summary = view.findViewById(android.R.id.summary);
            if (summary == null || !(summary.getParent() instanceof android.view.ViewGroup)) return null;
            android.view.ViewGroup parent = (android.view.ViewGroup) summary.getParent();
            SeekBar slider = new ValueSlider(getContext());
            slider.setTag(SLIDER);
            if (parent instanceof RelativeLayout) {
                RelativeLayout.LayoutParams below = new RelativeLayout.LayoutParams(-1, -2);
                below.addRule(RelativeLayout.BELOW, android.R.id.summary);
                parent.addView(slider, below);
            } else {
                parent.addView(slider, parent.indexOfChild(summary) + 1, new android.view.ViewGroup.LayoutParams(-1, -2));
            }
            return slider;
        }
    }

    /**
     * A slider that tells a screen reader its value as the row shows it on Android 9 and 10, which
     * have no state description. The value goes in the node's extras under AndroidX's key for one,
     * which TalkBack reads in place of the slider's percent ("18 dp", not "45 percent").
     */
    static final class ValueSlider extends SeekBar {
        static final String STATE_DESCRIPTION_KEY = "androidx.view.accessibility.AccessibilityNodeInfoCompat.STATE_DESCRIPTION_KEY";
        @Nullable String shown;

        ValueSlider(Context context) {
            super(context);
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            if (Build.VERSION.SDK_INT < 30 && shown != null) info.getExtras().putCharSequence(STATE_DESCRIPTION_KEY, shown);
        }
    }

    final class ExportRow extends ExportDiagnosticReportPreference {
        ExportRow(Context context) {
            super(context);
            Preference.OnPreferenceClickListener open = getOnPreferenceClickListener();
            setOnPreferenceClickListener(row -> {
                Activity activity = getActivity();
                if (row.isEnabled() && SettingsListCore.this.getView() != null && activity != null
                        && !activity.isFinishing() && !activity.isDestroyed()) {
                    open.onPreferenceClick(row);
                }
                return true;
            });
        }

        /** The two choices as cards, each saying what it does under its name. */
        @Override
        protected ListAdapter choices(Context dialogContext) {
            return new ChoiceCards(ScreenColors.current(),
                    new CharSequence[]{L10n.t(getContext(), "Copy quick report"),
                            L10n.t(getContext(), "Save full report")},
                    new CharSequence[]{L10n.t(getContext(), "Copy a short report to the clipboard."),
                            L10n.f(getContext(), "Save the full report in %1$s.",
                                    L10n.isolate(LogBufferManager.reportFolder(getContext())))});
        }

        /** The cards bring their own spacing and ripple, so the list draws no divider of its own. */
        @Override
        protected void onDialogCreated(AlertDialog dialog) {
            ListView list = dialog.getListView();
            if (list != null) {
                list.setDivider(null);
                list.setSelector(new ColorDrawable(Color.TRANSPARENT));
            }
            ScreenColors.dialog(dialog);
            shownDialogs.add(dialog);
            dialog.setOnDismissListener(shownDialogs::remove);
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
            view.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        }
    }
}
