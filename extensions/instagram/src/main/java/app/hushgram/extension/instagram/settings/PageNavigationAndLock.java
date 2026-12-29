/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;
import android.preference.TwoStatePreference;
import android.text.Layout;
import android.text.util.Linkify;
import android.util.TypedValue;
import android.view.View;
import android.widget.EditText;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import app.hushgram.extension.instagram.direct.ChatLocks;
import app.hushgram.extension.instagram.direct.MessagesLock;
import app.hushgram.extension.instagram.direct.PinLock;
import app.hushgram.extension.instagram.download.SaveControl;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.Setting;

/**
 * Opening, switching and closing category pages, opening the settings lock, support, and the keys and
 * orders of the fragment's own rows: a layer of {@link HushgramPreferenceFragment}, which extends it
 * through the layers below, so these members are still the fragment's to every caller. Split from the
 * fragment by topic; a member that a layer above uses sits up there with it.
 */
@SuppressWarnings("deprecation")
abstract class PageNavigationAndLock extends PicturesAndPickers {
    /** The repository as a link, and as a person reads it. */
    static final String SOURCE_URL = "https://github.com/SysAdminDoc/HushGram";
    static final String SOURCE_ADDRESS = SOURCE_URL.substring(SOURCE_URL.indexOf("://") + 3);
    /** Where Support HushGram goes: the maintainer's Ko-fi page. */
    static final String SUPPORT_URL = "https://ko-fi.com/X8K126YVER";
    static final String SUPPORT_ADDRESS = SUPPORT_URL.substring(SUPPORT_URL.indexOf("://") + 3);
    /** The key of Support HushGram, the settings home's last row. */
    static final String SUPPORT_ROW_KEY = "action_support_hushgram";
    /** The row under the last category, closing its card, that opens a filled-in bug report on GitHub. */
    static final String REPORT_ROW_KEY = "action_report_problem";
    /**
     * The two view switches, which share one small card. While the categories show it sits at the
     * bottom of the home page, under Report a problem; the long list keeps it right under Search,
     * so the way back to the categories never sits under every setting (#970).
     */
    static final String VIEW_TOGGLE_KEY = "hushgram_view_toggle";
    static final String GRID_TOGGLE_KEY = "hushgram_grid_toggle";
    /** Reset to defaults, the last card on a category's own page (#970). */
    static final String RESET_ROW_KEY = "hushgram_reset_page";
    /** Lock these settings (#301), right under Pause HushGram. */
    static final String LOCK_ROW_KEY = "hushgram_settings_lock_row";
    /** The row in About that shows the risk notice again, after Got it took it off the top (D#966). */
    static final String RISK_AGAIN_KEY = "hushgram_risk_notice_again";
    /**
     * Set by tests that count the home page's rows from Search down, written before the notice
     * came first. The page always shows it.
     */
    static boolean riskNoticeOffForTests;
    static final int DATE_IN_NAME_ORDER = -27;
    static final int UNDO_ORDER = -25;
    static final int RESET_ALL_ORDER = -24;
    /** Settings per account (#1199), last on the Settings backup page. */
    static final int PER_ACCOUNT_ORDER = -23;
    static final String RESET_ALL_ROW_KEY = "hushgram_reset_all_settings";
    /**
     * The bottom of the home page (#970): the last category's card with Report a problem closing it,
     * then the view switches' card, then Export and Import's, then If your account gets suspended
     * (Integer.MAX_VALUE / 2 - 1) and Support HushGram, each on its own.
     * Native Preference.compareTo subtracts orders, so they stay under Integer.MAX_VALUE / 2.
     */
    static final int REPORT_ORDER = Integer.MAX_VALUE / 2 - 10;
    static final int BOTTOM_GRID_TOGGLE_ORDER = Integer.MAX_VALUE / 2 - 7;
    static final String CLEAR_MEDIA_CACHE_NOW = "hushgram_clear_media_cache_now";
    static final String CLEAR_DOWNLOAD_HISTORY = "hushgram_clear_download_history";
    /** The row that opens the Download log (#1116). */
    static final String DOWNLOAD_LOG_ROW = "hushgram_download_log_row";
    static final String CLEAR_VIEWING_HISTORY = "hushgram_clear_viewing_history";
    static final String CLEAR_PROFILE_HISTORY = "hushgram_clear_profile_history";
    static final String CLEAR_ONLINE_HISTORY = "hushgram_clear_online_history";
    static final String CLEAR_STORY_VIEWERS = "hushgram_clear_story_viewers";
    static final String CLEAR_UNFOLLOWERS = "hushgram_clear_unfollowers";
    /** The row that saves the usernames your own Following list last loaded (#1254). */
    static final String EXPORT_FOLLOWING = "hushgram_export_following";
    static final String CLEAR_SENT_REQUESTS = "hushgram_clear_sent_requests";
    static final String GHOST_PICKS_ROW = "hushgram_ghost_picks_row";
    /** Stable category keys. Keep the old prefix for saved restart and recreation state. */
    static final String CATEGORY_ROW_KEY = "hushgram_category_page_";
    static final int EXPORT_CONFIGURATION = 0x4847;
    static final int IMPORT_CONFIGURATION = 0x4848;
    static final int PICK_ICON_PICTURE = 0x4852;
    static final int PICK_HEADER_PICTURE = 0x4853;
    static final int PICK_SETTINGS_LOGO = 0x4854;
    static final int PICK_LIKE_PICTURE = 0x4855;
    static final int PICK_CHAT_BACKGROUND = 0x4856;
    int documentCode;
    long fontRequestRevision = -1;
    final Runnable exportChanges = this::showConfiguration;
    final Runnable fontChanges = () -> {
        if (getView() == null || !isAdded()) return;
        updateUIToSettingValues();
        showConfiguration();
        showRestart();
    };
    /** The row choosing the tab whose long press turns Ghost mode (#255). */
    @Nullable NavigationRow ghostTab;
    @Nullable String restoredCategory;
    int restoredPosition = -1;
    int restoredTop;
    @Nullable ChatLocks.Chat pickingChat;
    @Nullable String pickingAccount;

    /** Keeps the rows in step with the saves while the page is showing. Saves tell it from their own thread. */
    final SaveControl.Watcher saves = () -> Utils.runOnMainThread(this::showSaves);

    /**
     * The list of categories shows [group] alone, or every one for -1 (#642). The list's group chips
     * called it until the redesign (#970) gave each group its own card; the strip can still show
     * them, and a page's chips still keep to the picked group.
     */
    void pickGroup(int group) {
        if (shownGroup == group || shownPage() != null || !searchText(searchQuery).trim().isEmpty()) return;
        View pinned = categoryStrip == null ? null : categoryStrip.pinnedIfMade();
        boolean fromPinned = pinned != null && pinned.getVisibility() == View.VISIBLE;
        shownGroup = group;
        filterSettings();
        if (categoryGrid != null) categoryGrid.refresh();
        ListView list = listView();
        // Picked from the copy deep down the list: the chips go to the top, the group's categories under them.
        if (list != null && fromPinned) list.post(() -> {
            if (list != listView()) return;
            for (int i = 0; i < list.getCount(); i++) {
                if (list.getItemAtPosition(i) == categoryStrip) {
                    list.setSelectionFromTop(i, 0);
                    return;
                }
            }
        });
    }

    /** Opens [group] alone, remembering where the list was for Back. */
    private void openPage(PreferenceCategory group) {
        ListView list = listView();
        View first = list == null ? null : list.getChildAt(0);
        overviewPosition = list == null ? -1 : list.getFirstVisiblePosition();
        overviewTop = first == null ? 0 : first.getTop() - list.getPaddingTop();
        pageCategory = group.getKey();
        lastCategory = pageCategory;
        focusPage();
        holdFocusForPage();
        filterSettings();
        if (list != null) list.post(() -> {
            if (list == listView()) toPageTop(list);
        });
    }

    /**
     * A chip under Search put [section] on the page in place of the one showing (#642). The list's
     * place is the one kept when the first page opened, so Back still lands where the reader was.
     */
    void switchPage(Heading section) {
        PreferenceCategory shown = shownPage();
        if (shown == null || shown == section || !searchText(searchQuery).trim().isEmpty()) return;
        NewRowDots.left(shown);
        pageCategory = section.getKey();
        lastCategory = pageCategory;
        focusPage();
        holdFocusForPage();
        filterSettings();
        ListView list = listView();
        if (list != null) list.post(() -> {
            if (list == listView()) toPageTop(list);
        });
    }

    /** Back from a category's own page: the list again, where it was. False when no page shows. */
    private boolean closePage() {
        PreferenceCategory group = shownPage();
        if (group == null) return false;
        pageCategory = null;
        if (group.getKey().equals(lastCategory)) lastCategory = null;
        NewRowDots.left(group);
        focusPage();
        filterSettings();
        if (categoryGrid != null) categoryGrid.refresh();
        backToOverview(group);
        return true;
    }

    /**
     * Categories on their own page was flipped from [entry], the Settings entry section. Turned on,
     * that section becomes the page the switch is on. Turned off, it stays open where it was.
     */
    void ownPagesChanged(PreferenceCategory entry) {
        boolean listing = categoryPages() && searchQuery.trim().isEmpty();
        if (Settings.CATEGORY_OWN_PAGE.savedValue()) {
            if (listing && expandedCategories.contains(entry.getKey())) {
                pageCategory = entry.getKey();
                lastCategory = pageCategory;
            } else {
                pageCategory = null;
                lastCategory = null;
            }
            overviewPosition = -1;
        } else if (pageCategory != null) {
            expandedCategories.add(pageCategory);
            lastCategory = pageCategory;
            pageCategory = null;
        }
        filterSettings();
        if (categoryGrid != null) categoryGrid.refresh();
    }

    /** Expand in place. Keep the visible anchor instead of scrolling to the top of settings. */
    void toggleCategory(PreferenceCategory group) {
        if (!categoryPages() || !searchQuery.trim().isEmpty()) return;
        if (ownPages()) {
            openPage(group);
            return;
        }
        ListView list = listView();
        int position = list == null ? -1 : list.getFirstVisiblePosition();
        Object anchor = list == null || position < 0 || position >= list.getCount()
                ? null : list.getItemAtPosition(position);
        View first = list == null ? null : list.getChildAt(0);
        int top = first == null ? 0 : first.getTop() - list.getPaddingTop();
        if (expandedCategories.remove(group.getKey())) {
            NewRowDots.left(group);
            if (group.getKey().equals(lastCategory)) lastCategory = null;
        } else {
            expandedCategories.add(group.getKey());
            lastCategory = group.getKey();
        }
        focusPage();
        filterSettings();
        if (list != null && anchor != null) {
            list.post(() -> {
                if (list != listView()) return;
                for (int i = 0; i < list.getCount(); i++) {
                    if (list.getItemAtPosition(i) == anchor) {
                        list.setSelectionFromTop(i, top);
                        break;
                    }
                }
            });
        }
    }

    /**
     * Runs [change], then puts the list back where [anchor] was on the screen, so a switch near the
     * top doesn't move the page under the finger.
     */
    void keepingScroll(Runnable change, Preference anchor) {
        ListView list = listView();
        android.widget.ListAdapter before = list == null ? null : list.getAdapter();
        int at = -1;
        if (before != null) {
            for (int i = 0; i < before.getCount(); i++) if (before.getItem(i) == anchor) { at = i; break; }
        }
        int top = 0;
        if (at >= 0) {
            View row = list.getChildAt(at - list.getFirstVisiblePosition());
            top = row == null ? 0 : row.getTop() - list.getPaddingTop();
            if (row == null) at = -1;
        }
        change.run();
        if (list == null || at < 0) return;
        int kept = top;
        list.post(() -> {
            if (list != listView()) return;
            for (int i = 0; i < list.getCount(); i++) {
                if (list.getItemAtPosition(i) == anchor) {
                    list.setSelectionFromTop(i, kept);
                    return;
                }
            }
        });
    }

    /**
     * A tile was tapped: its section opens on this page, below the tiles, and any other one folds,
     * as if each had a page of its own. The tile of the section already open only scrolls to it.
     */
    void openFromGrid(Heading section) {
        if (!categoryPages() || !Settings.CATEGORY_GRID.savedValue() || !searchQuery.trim().isEmpty()) return;
        if (ownPages()) {
            openPage(section);
            return;
        }
        String key = section.getKey();
        if (!expandedCategories.contains(key)) {
            for (PreferenceCategory other : searchableRows.keySet()) {
                if (other != section && !other.getKey().equals(key) && expandedCategories.remove(other.getKey())) {
                    NewRowDots.left(other);
                }
            }
            expandedCategories.add(key);
        }
        lastCategory = key;
        focusPage();
        filterSettings();
        if (categoryGrid != null) categoryGrid.refresh();
        ListView list = listView();
        if (list == null) return;
        list.post(() -> {
            if (list != listView()) return;
            for (int i = 0; i < list.getCount(); i++) {
                if (list.getItemAtPosition(i) == section) {
                    list.setSelectionFromTop(i, 0);
                    return;
                }
            }
        });
    }

    /**
     * Back clears a search first, then leaves Settings Meta can see or a category's own page.
     * Expanded sections do not add a navigation level.
     */
    boolean closeCategory() {
        return endSearch() || foldOpenSearch() || closeMeta() || closePage();
    }

    /**
     * Back with the search field opened and nothing typed folds it away, on the main page and on a
     * category's page alike; the next Back leaves the page.
     */
    private boolean foldOpenSearch() {
        if (!foldSearch()) return false;
        showTitle();
        return true;
    }

    /**
     * Back during a search ends it on the page it started from, as the field's own clear does.
     * From a category's page Back used to drop the category under the search instead: the matches
     * stayed, and the status card and the list switch came in above the field (S25, 2026-10-13).
     */
    private boolean endSearch() {
        if (searchText(searchQuery).trim().isEmpty()) return false;
        View view = getView();
        EditText field = view == null ? null : view.findViewWithTag("hushgram-settings-search");
        // On the screen the field's watcher filters and puts its clear button away. Scrolled off
        // it there is no field, and the next one is built from the query.
        if (field != null) field.setText("");
        if (!searchQuery.isEmpty()) searchSettings("");
        // The field the bar's search button opened folds away with it: device pass 3 (2026-12-28) found an
        // empty, focused field left above the tabs, so leaving the page took a third Back.
        if (foldSearch()) showTitle();
        // The list's other views of the field take the cleared search as they bind again.
        rebindRows();
        ListView list = listView();
        if (list != null) list.post(() -> list.setSelection(0));
        return true;
    }

    /**
     * Reset to defaults (#970): the page's switches and choices go back to how HushGram comes, at
     * once and without a question, and Undo under the page puts each one back. Saved as one batch,
     * as an import is, so no row's own tap runs: none opens a picker or asks for a PIN. A change
     * that waits on a restart offers Restart now as a flip of its row does.
     */
    void resetPage() {
        PreferenceCategory page = shownPage();
        if (page == null || resetting || getContext() == null || !allowMutation()) return;
        Map<Setting<?>, Object> defaults = new LinkedHashMap<>();
        for (Setting<?> setting : resettable(page)) {
            if (!java.util.Objects.equals(setting.savedValue(), setting.defaultValue)) defaults.put(setting, setting.defaultValue);
        }
        if (defaults.isEmpty()) {
            Utils.showToastShort(L10n.t("This page is already at its defaults."));
            return;
        }
        saveForReset(defaults, page, false, 0, L10n.t("This page is back to its defaults."));
    }

    void restoreSearchRows() {
        PreferenceScreen screen = getPreferenceScreen();
        if (screen == null || search == null || screen.findPreference(search.getKey()) != search) return;
        for (Map.Entry<PreferenceCategory, List<Preference>> section : searchableRows.entrySet()) {
            PreferenceCategory group = section.getKey();
            if (group.getParent() != screen) screen.addPreference(group);
            for (Preference row : section.getValue()) if (row.getParent() != group) moveInto(group, row);
        }
    }

    /** How many times a page redid its whole list's availability, so tests can count the passes. */
    static int availabilityRefreshesForTests;

    /** The row under Ghost mode that opens the list of switches it turns (#251). */
    Row ghostPicksRow(Context context) {
        Row row = new Row(context);
        row.setKey(GHOST_PICKS_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("Switches Ghost mode turns"));
        row.setOnPreferenceClickListener(tapped -> {
            pickGhostMode();
            return true;
        });
        return row;
    }

    /**
     * Ghost mode's row. It keeps no value: a tap saves the new value to each switch it turns, through
     * that switch's own row when the page has one, so each row shows its new state, and a toast
     * says what happened.
     */
    SwitchPreference ghostModeRow(Context context) {
        SwitchPreference row = new Toggle(context);
        row.setPersistent(false);
        row.setTitle(L10n.t("Ghost mode"));
        row.setSummary(L10n.t("Turns the switches that keep what you do to yourself on or off in one go, like View "
                + "stories anonymously and Hide that you're typing. Each one keeps its own switch."));
        row.setOnPreferenceChangeListener((preference, value) -> {
            boolean on = Boolean.TRUE.equals(value);
            GhostMode.endTimer();
            List<BooleanSetting> picked = GhostMode.picked(ghostSwitches);
            for (BooleanSetting setting : picked) {
                Preference own = findPreference(setting.key);
                if (own instanceof TwoStatePreference && own.isPersistent()) ((TwoStatePreference) own).setChecked(on);
                else setting.save(on);
            }
            showGhostMode();
            Utils.showToastShort(GhostMode.message(picked, on,
                    L10n.t("Ghost mode partly changed. Check the switches below.")));
            return false;
        });
        row.setChecked(GhostMode.on(GhostMode.picked(ghostSwitches)));
        mark(row, SettingsIcons.HIDDEN);
        // Every switch it turns is one Meta can see. No key: a key with no setting is logged as a fault.
        MetaSees.mark(row);
        return row;
    }

    /**
     * The page of the settings showing [row], as a restart comes back to it: a category's key, or
     * "" for the top of the list. Null when [row] isn't on settings that are open.
     */
    @Nullable
    static String pageHolding(@Nullable Preference row) {
        HushgramPreferenceFragment owner = row == null ? null : mutationOwner(row);
        return owner == null || !owner.isAdded() ? null : owner.currentPage();
    }

    /** Whether the viewing history page may take a row off its list now. The settings lock holds it, as it holds Clear. */
    static boolean viewingHistoryChangeAllowed(Preference row) {
        return allowMutation(row, false);
    }

    /** Whether the Saved profiles page may change its list now, an account or a folder. The settings lock holds it too. */
    static boolean savedProfilesChangeAllowed(Preference row) {
        return allowMutation(row, false);
    }

    /** Whether the Sent follow requests page may take an account off its list now. The settings lock holds it, as it holds Clear. */
    static boolean sentRequestsChangeAllowed(Preference row) {
        return allowMutation(row, false);
    }

    /** Whether the Saved comments page may take a comment off its list now. The settings lock holds it too. */
    static boolean savedCommentsChangeAllowed(Preference row) {
        return allowMutation(row, false);
    }

    /**
     * A tap on the lock's row. Off or open, it offers the waits, the phone's lock and the HushGram
     * PIN (discussion #1085), with the lock's own choice marked (and while open, turning the lock
     * off). Locked, it asks the phone's lock or the PIN when the lock opens that way, else starts the
     * wait. Waiting, it says when the settings open and offers to stop the wait, which keeps them
     * locked.
     */
    void tapLock() {
        Context context = getContext();
        if (context == null) return;
        SettingsLock.State state = SettingsLock.state();
        if (state == SettingsLock.State.LOCKED) {
            if (!askToOpen(getActivity())) {
                if (SettingsLock.ask()) Utils.showToastLong(L10n.f("These settings open at %1$s, for 10 minutes.", lockTime(context)));
                else changeFailed();
            }
            showLock();
            return;
        }
        if (state == SettingsLock.State.WAITING) {
            show(new AlertDialog.Builder(themed(context))
                    .setTitle(L10n.t("Unlock asked"))
                    .setMessage(L10n.f("These settings open at %1$s, for 10 minutes.", lockTime(context)))
                    .setPositiveButton(L10n.t("Stop the wait"), (shown, which) -> {
                        if (SettingsLock.stopWait()) Utils.showToastLong(L10n.t("Wait stopped. These settings stay locked."));
                        else changeFailed();
                        showLock();
                    })
                    .setNegativeButton(L10n.t("Keep waiting"), null), false);
            return;
        }
        boolean open = state == SettingsLock.State.OPEN;
        int[] waits = SettingsLock.WAITS;
        int phoneLock = waits.length;
        int pin = waits.length + 1;
        CharSequence[] names = new CharSequence[waits.length + 2 + (open ? 1 : 0)];
        for (int i = 0; i < waits.length; i++) names[i] = waitName(waits[i]);
        names[phoneLock] = L10n.t("Phone lock");
        names[pin] = L10n.t("HushGram PIN");
        if (open) names[pin + 1] = L10n.t("Turn the lock off");
        show(new AlertDialog.Builder(themed(context))
                .setTitle(L10n.t("Lock these settings"))
                .setSingleChoiceItems(names, open ? lockChoice() : -1, (shown, which) -> {
                    shown.dismiss();
                    if (which == pin && !PinLock.isSet()) {
                        // The PIN to open them with is set first. Cancel it and nothing locks.
                        Activity activity = getActivity();
                        if (activity == null) return;
                        PinLock.promptNew(activity, saved -> {
                            if (saved) lockWith(0, SettingsLock.Unlock.PIN);
                            showLock();
                        });
                        return;
                    }
                    if (which < waits.length) lockWith(waits[which], SettingsLock.Unlock.WAIT);
                    else if (which == phoneLock) lockWith(0, SettingsLock.Unlock.PHONE_LOCK);
                    else if (which == pin) lockWith(0, SettingsLock.Unlock.PIN);
                    else if (SettingsLock.off()) Utils.showToastLong(L10n.t("Lock turned off"));
                    else changeFailed();
                    showLock();
                })
                .setNegativeButton(L10n.t("Cancel"), null), false);
    }

    /** The place of the lock's own choice in the lock's list: its wait, then the phone's lock, then the PIN. */
    private static int lockChoice() {
        switch (SettingsLock.unlock()) {
            case PHONE_LOCK:
                return SettingsLock.WAITS.length;
            case PIN:
                return SettingsLock.WAITS.length + 1;
            default:
                for (int i = 0; i < SettingsLock.WAITS.length; i++) {
                    if (SettingsLock.WAITS[i] == SettingsLock.hours()) return i;
                }
                return -1;
        }
    }

    private static void lockWith(int hours, SettingsLock.Unlock unlock) {
        if (SettingsLock.lock(hours, unlock)) Utils.showToastLong(L10n.t("Settings locked"));
        else if (SettingsLock.locked()) sayLocked();
        else changeFailed();
    }

    /**
     * Asks the phone's lock or the HushGram PIN when the lock opens that way, and opens the settings
     * on a yes. Answers false, asking nothing, when the lock opens with the wait, or the phone has no
     * screen lock or no PIN is set, so the wait starts instead.
     */
    private boolean askToOpen(@Nullable Activity activity) {
        SettingsLock.Unlock unlock = SettingsLock.unlock();
        if (activity == null || unlock == SettingsLock.Unlock.WAIT) return false;
        Runnable opened = () -> {
            if (SettingsLock.openNow()) Utils.showToastLong(L10n.t("Settings are open"));
            else changeFailed();
            showLock();
        };
        if (unlock == SettingsLock.Unlock.PIN) {
            if (!PinLock.isSet()) return false;
            PinLock.ask(activity, opened, () -> { });
            return true;
        }
        return MessagesLock.askForSettings(activity, opened, () -> { });
    }

    private static void changeFailed() {
        Utils.showToastLong(L10n.t("Couldn't finish that change. Showing what's saved."));
    }

    /** The Ko-fi page, for a browser, in a task of its own so it never opens inside Instagram's. */
    static Intent supportIntent() {
        return new Intent(Intent.ACTION_VIEW, Uri.parse(SUPPORT_URL))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** Opens the Ko-fi page, or says no app here can, as Source code and issues does. */
    static void openSupport(Context context) {
        try {
            context.startActivity(supportIntent());
        } catch (ActivityNotFoundException | SecurityException missing) {
            // No browser, or none switched on. Uncaught, Android's exception closed Instagram.
            Logger.printInfo(() -> "No app opened the support link");
            // The address in a toast of its own: after the sentence it ran to a third line.
            Utils.showToastLong(L10n.t("No app can open this link."));
            Utils.showToastLong(SUPPORT_ADDRESS);
        }
    }

    /**
     * The notice itself stays in English, as the licence texts it carries are: a translation of
     * the GPL is not the licence.
     */
    void showNotice(Context context) {
        TextView text = new TextView(context);
        // NOTICE is hard-wrapped for a source file. Reflow prose on a narrow screen while keeping
        // blank lines, headings, lists and the generated notice itself intact.
        String notice = LicenseNotice.TEXT.replaceAll("(?<=[\\p{L}.,;])\\n(?=\\p{L})", " ")
                .replaceAll("(?m)^(  .+?) {2,}(https?://[^\\n]+)$", "$1\n$2\n");
        text.setText(notice);
        text.setTextIsSelectable(true);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        text.setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY);
        int pad = Math.round(16 * context.getResources().getDisplayMetrics().density);
        text.setPadding(pad, pad, pad, pad);
        text.setLineSpacing(Math.round(2 * context.getResources().getDisplayMetrics().density), 1.04f);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(text);
        text.setTextColor(ScreenColors.current().summary);
        text.setLinkTextColor(ScreenColors.current().heading);
        Linkify.addLinks(text, Linkify.WEB_URLS);
        show(new AlertDialog.Builder(context)
                .setTitle(L10n.t("Licenses"))
                .setView(scroll)
                .setPositiveButton(L10n.t("OK"), null), false);
    }
}
