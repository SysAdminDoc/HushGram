/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;
import android.provider.DocumentsContract;
import android.preference.TwoStatePreference;
import android.text.Layout;
import android.text.InputFilter;
import android.text.util.Linkify;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.AbsListView;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

import app.hushgram.extension.instagram.direct.ChatAccounts;
import app.hushgram.extension.instagram.direct.ChatBackground;
import app.hushgram.extension.instagram.direct.ChatLocks;
import app.hushgram.extension.instagram.direct.MessageBox;
import app.hushgram.extension.instagram.direct.MessagesLock;
import app.hushgram.extension.instagram.direct.OnlineHistory;
import app.hushgram.extension.instagram.direct.PinLock;
import app.hushgram.extension.instagram.direct.ShortcutChat;
import app.hushgram.extension.instagram.explore.SearchDates;
import app.hushgram.extension.instagram.feed.LikePicture;
import app.hushgram.extension.instagram.feed.HeaderLine;
import app.hushgram.extension.instagram.feed.MenuItems;
import app.hushgram.extension.instagram.feed.PeekItems;
import app.hushgram.extension.instagram.comment.CommentMenuItems;
import app.hushgram.extension.instagram.misc.CustomIcon;
import app.hushgram.extension.instagram.misc.HeaderPicture;
import app.hushgram.extension.instagram.stories.SharedPostLook;
import app.hushgram.extension.instagram.stories.StoryEmoji;
import app.hushgram.extension.instagram.stories.StoryFonts;
import app.hushgram.extension.instagram.stories.StoryViewers;
import app.hushgram.extension.instagram.profile.ProfileTabs;
import app.hushgram.extension.instagram.misc.EmojiChoice;
import app.hushgram.extension.instagram.misc.EmojiFonts;
import app.hushgram.extension.instagram.misc.FontChoice;
import app.hushgram.extension.instagram.misc.Fonts;
import app.hushgram.extension.instagram.profile.SentRequests;
import app.hushgram.extension.instagram.download.FileNameTemplate;
import app.hushgram.extension.instagram.download.ReelSpeedButton;
import app.hushgram.extension.instagram.download.SaveControl;
import app.hushgram.extension.instagram.download.SaveLeftovers;
import app.hushgram.extension.instagram.download.SaveTree;
import app.hushgram.extension.instagram.download.ProfileHistory;
import app.hushgram.extension.instagram.download.ViewingHistory;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.EnumSetting;
import app.hushgram.extension.shared.settings.StringSetting;
import app.hushgram.extension.shared.settings.preference.AbstractPreferenceFragment;
import app.hushgram.extension.shared.settings.preference.ExportStatus;

/**
 * The preference list, built in code rather than from an XML resource so the bundle adds no
 * resources to Instagram. A switch appears only when its patch is in this build
 * ({@link PatchFamily}); a patch that works entirely at patch time gets a line saying so, and what
 * Pause can't reach is listed under the Pause switch. Switches are keyed by their setting, which is
 * how the shared fragment keeps them in sync with stored values. Every word is read from
 * {@link L10n} in the phone's language; the product names and the address stay as they are.
 */
@SuppressWarnings("deprecation")
public final class HushgramPreferenceFragment extends LockAndChatRows {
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
    /** The English of the row listing what Pause can't reach, and its key in {@link L10n}. */
    static final String STAYS_WHILE_PAUSED = "Stays in while paused";
    /** The row in About that shows the risk notice again, after Got it took it off the top (D#966). */
    static final String RISK_AGAIN_KEY = "hushgram_risk_notice_again";
    /** If your account gets suspended, the section above Support HushGram, and its link's key. */
    static final String SUSPENDED_KEY = "hushgram_if_suspended";
    static final String SUSPENDED_HELP_KEY = "hushgram_if_suspended_help";
    /**
     * Settings Meta can see (#1094): the row over If your account gets suspended that opens a page of
     * every switch with the red "!", and that page's heading. The row shows only when there's one.
     */
    static final String META_PAGE_KEY = "hushgram_meta_sees_page";
    static final String META_SECTION_KEY = "hushgram_meta_sees_section";
    /** What's new (#1176): the row near the top of the home page that lists the rows this update added. */
    static final String WHATS_NEW_KEY = "hushgram_whats_new";
    /** Turn all of these off, the first row of Settings Meta can see (#1094). */
    static final String META_OFF_KEY = "hushgram_meta_sees_off";
    /** Instagram's help page on a suspended or disabled account and how to appeal. */
    static final String SUSPENDED_HELP_URL = "https://help.instagram.com/366993040048856";
    static final String SUSPENDED_HELP_ADDRESS = SUSPENDED_HELP_URL.substring(SUSPENDED_HELP_URL.indexOf("://") + 3);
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
    private static final int REPORT_ORDER = Integer.MAX_VALUE / 2 - 10;
    private static final int BOTTOM_GRID_TOGGLE_ORDER = Integer.MAX_VALUE / 2 - 7;
    /** Settings Meta can see, between Import and If your account gets suspended (#1094). */
    private static final int META_ORDER = Integer.MAX_VALUE / 2 - 3;
    static final String CLEAR_MEDIA_CACHE_NOW = "hushgram_clear_media_cache_now";
    static final String CLEAR_DOWNLOAD_HISTORY = "hushgram_clear_download_history";
    /** The row that opens the Download log (#1116). */
    static final String DOWNLOAD_LOG_ROW = "hushgram_download_log_row";
    static final String VIEWING_HISTORY_ROW = "hushgram_viewing_history_row";
    static final String CLEAR_VIEWING_HISTORY = "hushgram_clear_viewing_history";
    static final String PROFILE_HISTORY_ROW = "hushgram_profile_history_row";
    static final String CLEAR_PROFILE_HISTORY = "hushgram_clear_profile_history";
    static final String ONLINE_HISTORY_ROW = "hushgram_online_history_row";
    static final String CLEAR_ONLINE_HISTORY = "hushgram_clear_online_history";
    static final String STORY_VIEWERS_ROW = "hushgram_story_viewers_row";
    static final String CLEAR_STORY_VIEWERS = "hushgram_clear_story_viewers";
    static final String CLEAR_UNFOLLOWERS = "hushgram_clear_unfollowers";
    /** The row that saves the usernames your own Following list last loaded (#1254). */
    static final String EXPORT_FOLLOWING = "hushgram_export_following";
    /** The row listing the follow requests still waiting, and the row that forgets them. */
    static final String SENT_REQUESTS_ROW = "hushgram_sent_requests_row";
    static final String CLEAR_SENT_REQUESTS = "hushgram_clear_sent_requests";
    static final String GHOST_PICKS_ROW = "hushgram_ghost_picks_row";
    /** Stable category keys. Keep the old prefix for saved restart and recreation state. */
    static final String CATEGORY_ROW_KEY = "hushgram_category_page_";
    private static final int EXPORT_CONFIGURATION = 0x4847;
    private static final int IMPORT_CONFIGURATION = 0x4848;
    private static final int PICK_FONT = 0x484d;
    private static final int PICK_STORY_FONT = 0x484e;
    private static final int PICK_STORY_EMOJI = 0x484f;
    private static final int PICK_SAVE_FOLDER = 0x4850;
    private static final int PICK_COMMENT_FOLDER = 0x4860;
    private static final int PICK_CHAT_PHOTO_FOLDER = 0x4861;
    private static final int PICK_CHAT_VIDEO_FOLDER = 0x4862;
    private static final int PICK_CHAT_VOICE_FOLDER = 0x4863;
    private static final int PICK_EMOJI = 0x4851;
    private static final int PICK_ICON_PICTURE = 0x4852;
    private static final int PICK_HEADER_PICTURE = 0x4853;
    private static final int PICK_SETTINGS_LOGO = 0x4854;
    private static final int PICK_LIKE_PICTURE = 0x4855;
    private static final int PICK_CHAT_BACKGROUND = 0x4856;
    private static final int PICK_SHARED_POST_FONT = 0x4857;
    /** Framework fragment callbacks run on the main thread. Never reuse a code across pages. */
    private static int documentSequence = PICK_FONT;
    private int documentCode;
    private long fontRequestRevision = -1;
    private final Runnable exportChanges = this::showConfiguration;
    private final Runnable fontChanges = () -> {
        if (getView() == null || !isAdded()) return;
        updateUIToSettingValues();
        showConfiguration();
        showRestart();
    };
    /** Ghost mode's switch, and the switches it turns, both set once the page is built. */
    @Nullable SwitchPreference ghostMode;
    List<BooleanSetting> ghostSwitches = new ArrayList<>();
    /** The row under Ghost mode that picks which switches it turns (#251), and each switch's title by key. */
    @Nullable Row ghostPicks;
    private final Map<String, CharSequence> ghostNames = new HashMap<>();
    /** The row choosing the tab whose long press turns Ghost mode (#255). */
    @Nullable NavigationRow ghostTab;
    /** Set while Reset to defaults or its Undo saves, so a second tap waits for the first. */
    private boolean resetting;
    /** The last expanded section, used to return to it after a restart. */
    @Nullable private String lastCategory;
    /** Where the list of categories was when a page opened, for Back to put it there again. */
    private int overviewPosition = -1;
    private int overviewTop;
    @Nullable private String restoredCategory;
    private int restoredPosition = -1;
    private int restoredTop;
    @Nullable Row headerPicture;
    @Nullable Row removeHeaderPicture;
    @Nullable Row likePicture;
    @Nullable Row removeLikePicture;
    /** Chat background's rows (#949), and the chat and account a picture being picked is for: null for every chat. */
    @Nullable Row chatBackground;
    @Nullable Row chatBackgroundHere;
    @Nullable Row removeChatBackground;
    @Nullable private ChatLocks.Chat pickingChat;
    @Nullable private String pickingAccount;

    /** Keeps the rows in step with the saves while the page is showing. Saves tell it from their own thread. */
    private final SaveControl.Watcher saves = () -> Utils.runOnMainThread(this::showSaves);

    @Override
    public void onCreate(Bundle state) {
        if (state != null) {
            restoredCategory = state.getString("hushgram_open_category");
            List<String> expanded = state.getStringArrayList("hushgram_expanded_categories");
            if (expanded != null) expandedCategories.addAll(expanded);
            restoredPosition = state.getInt("hushgram_category_position", -1);
            restoredTop = state.getInt("hushgram_category_top", 0);
            shownGroup = state.getInt("hushgram_category_group", -1);
            suspendedOpen = state.getBoolean("hushgram_suspended_open", false);
            metaShown = state.getBoolean("hushgram_meta_page", false);
            whatsNewShown = state.getBoolean("hushgram_whats_new_page", false);
            documentRequest = state.getInt("hushgram_document_request", 0);
            // Older saved pages used the operation itself as their Android request code.
            documentCode = state.getInt("hushgram_document_code", documentRequest);
            fontRequestRevision = state.getLong("hushgram_font_revision", -1);
            if (isFontRequest(documentRequest) && !Fonts.importProcess().equals(state.getString("hushgram_font_process"))) {
                fontRequestRevision = fontSetting(documentRequest).savedRevision();
            }
            documentSequence = Math.max(documentSequence,
                    Math.max(documentCode, state.getInt("hushgram_document_sequence", 0)));
            configurationExportToken = state.getString("hushgram_configuration_export");
            if (documentRequest == EXPORT_CONFIGURATION) {
                ExportStatus.State current = ExportStatus.CONFIGURATION.state();
                if (current == null) {
                    // The process restarted with a still-pending Android picker, not export history.
                    configurationExportToken = ExportStatus.CONFIGURATION.begin(
                            L10n.t("Choose a file for the settings export."), true);
                } else if (!current.active || !current.choosing || !current.token.equals(configurationExportToken)) {
                    // This saved bundle predates a result already claimed by the original page.
                    documentRequest = 0;
                    documentCode = 0;
                }
            }
        } else if (getParentFragment() instanceof SettingsDialog) {
            // Keep the old restart marker compatible by expanding its section on the main page.
            restoredCategory = ((SettingsDialog) getParentFragment()).startPage();
        }
        super.onCreate(state);
    }

    @Override
    public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("hushgram_document_request", documentRequest);
        state.putInt("hushgram_document_code", documentCode);
        state.putLong("hushgram_font_revision", fontRequestRevision);
        state.putString("hushgram_font_process", Fonts.importProcess());
        state.putInt("hushgram_document_sequence", documentSequence);
        state.putString("hushgram_configuration_export", configurationExportToken);
        state.putStringArrayList("hushgram_expanded_categories", new ArrayList<>(expandedCategories));
        state.putInt("hushgram_category_group", shownGroup);
        state.putBoolean("hushgram_suspended_open", suspendedOpen);
        state.putBoolean("hushgram_meta_page", metaShown);
        state.putBoolean("hushgram_whats_new_page", whatsNewShown);
        if (lastCategory != null) state.putString("hushgram_open_category", lastCategory);
        ListView list = listView();
        boolean searching = !searchQuery.trim().isEmpty();
        View first = list == null ? null : list.getChildAt(0);
        state.putInt("hushgram_category_position", searching || list == null ? 0 : list.getFirstVisiblePosition());
        state.putInt("hushgram_category_top", searching || first == null ? 0 : first.getTop() - list.getPaddingTop());
    }

    @Override
    public View onCreateView(android.view.LayoutInflater inflater, android.view.ViewGroup container,
                             Bundle savedInstanceState) {
        View root = super.onCreateView(inflater, container, savedInstanceState);
        ListView list = root == null ? null : root.findViewById(android.R.id.list);
        // The search field keeps the focus while its typing filters the rows (TypingFocusHold).
        if (list != null) TypingFocusHold.around(list);
        return root;
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        ListView list = view.findViewById(android.R.id.list);
        if (list != null) {
            // Our saved position belongs to the restored page, not the previous search results.
            list.setSaveEnabled(false);
            list.setItemsCanFocus(true);
            list.setDivider(null);
            list.setDividerHeight(0);
            list.setBackgroundColor(ScreenColors.current().background);
            // The last row ends with room under it instead of on the gesture bar, and the room
            // scrolls with the rows.
            list.setClipToPadding(false);
            list.setPaddingRelative(list.getPaddingStart(), list.getPaddingTop(), list.getPaddingEnd(),
                    Math.round(24 * list.getResources().getDisplayMetrics().density));
            // A layout calls this too, so the bar learns when the header comes and goes as well as scrolls.
            list.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
                @Override public void onScrollStateChanged(android.widget.AbsListView view, int state) {
                }

                @Override public void onScroll(android.widget.AbsListView view, int first, int count, int total) {
                    showTitle();
                    showPinnedStrip();
                }
            });
        }
        attachPinnedStrip();
        showTitle();
    }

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

    @Override public void onViewStateRestored(Bundle state) {
        super.onViewStateRestored(state);
        focusPage();
        ListView list = listView();
        if (list != null && restoredPosition >= 0) {
            int position = restoredPosition, top = restoredTop;
            restoredPosition = -1;
            list.post(() -> {
                if (list == listView()) list.setSelectionFromTop(position, top);
            });
        } else if (list != null && categoryPages() && lastCategory != null && shownPage() == null) {
            String category = lastCategory;
            list.post(() -> {
                if (list != listView()) return;
                for (int i = 0; i < list.getCount(); i++) {
                    Object item = list.getItemAtPosition(i);
                    if (item instanceof Heading && category.equals(((Heading) item).getKey())) {
                        list.setSelectionFromTop(i, 0);
                        break;
                    }
                }
            });
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        AbstractPreferenceFragment.setRestartFeedbackPresenter(restartFeedback);
        showRestart();
        ExportStatus.CONFIGURATION.watch(exportChanges);
        ExportStatus.DIAGNOSTICS.watch(exportChanges);
        Fonts.watchImports(fontChanges);
        SaveControl.watch(saves);
        SaveLeftovers.showInterrupted(getContext());
        showSaves();
        showClearPositions();
        showConfiguration();
        showLock();
    }

    @Override
    public void onPause() {
        ExportStatus.CONFIGURATION.unwatch(exportChanges);
        ExportStatus.DIAGNOSTICS.unwatch(exportChanges);
        Fonts.unwatchImports(fontChanges);
        SaveControl.unwatch(saves);
        undoRefresh.removeCallbacks(refreshUndo);
        lockRefresh.removeCallbacks(lockTick);
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        AbstractPreferenceFragment.clearRestartFeedbackPresenter(restartFeedback);
        undoRefresh.removeCallbacks(refreshUndo);
        lockRefresh.removeCallbacks(lockTick);
        for (Dialog dialog : new ArrayList<>(shownDialogs)) dialog.dismiss();
        shownDialogs.clear();
        mutatingDialogs.clear();
        Fonts.unwatchImports(fontChanges);
        if (newPinOwner.get() == this) PinLock.closeNew();
        clearPositions = null;
        exportDiagnostics = null;
        exportConfiguration = importConfiguration = undoConfiguration = resetAllConfiguration = null;
        recovery = null;
        interruptedSaves = null;
        // The rows outlive this view, and a search left on them would be read as how they were built.
        restoreOrders();
        if (!categoryPages()) NewRowDots.leftEverything();
        else for (PreferenceCategory group : searchableRows.keySet()) {
            if (expandedCategories.contains(group.getKey())) NewRowDots.left(group);
        }
        super.onDestroyView();
    }

    @Override public void onDestroy() {
        Activity activity = getActivity();
        boolean removed = isRemoving() || (getParentFragment() != null && getParentFragment().isRemoving());
        if (documentRequest == EXPORT_CONFIGURATION && (removed || (activity != null && activity.isFinishing()))) {
            ExportStatus.CONFIGURATION.finish(configurationExportToken, L10n.t("Settings export canceled."));
        }
        NewRowDots.stop();
        DescriptionInfo.searching = false;
        super.onDestroy();
    }

    @Override
    protected void initialize() {
        // Loads the switches before the shared fragment syncs them to the screen.
        Settings.HIDE_ADS.get();

        // Every row inflates with the theme of the context it was built with. Instagram's activity
        // theme can be light or dark, and the wrong one's text would vanish on this screen's page.
        ScreenColors.shown = null;
        Context context = themed(getContext());
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(context);
        screen.setKey(SCREEN_KEY);
        setPreferenceScreen(screen);
        searchableRows.clear();
        searchAliases.clear();
        // The rows are built again, so the old ones' greying is no longer anyone's to undo.
        lockedRows.clear();

        viewToggle = new Row(context);
        viewToggle.setKey(VIEW_TOGGLE_KEY);
        viewToggle.setPersistent(false);
        viewToggle.setOnPreferenceClickListener(tapped -> {
            Preference own = findPreference(Settings.CATEGORY_PAGES.key);
            if (own == null ? !allowMutation() : !allowMutation(own, true)) return true;
            if (own instanceof TwoStatePreference) {
                ((TwoStatePreference) own).setChecked(!Settings.CATEGORY_PAGES.savedValue());
            } else {
                Settings.CATEGORY_PAGES.save(!Settings.CATEGORY_PAGES.savedValue());
                filterSettings();
            }
            return true;
        });
        gridToggle = new Row(context);
        gridToggle.setKey(GRID_TOGGLE_KEY);
        gridToggle.setPersistent(false);
        gridToggle.setOnPreferenceClickListener(tapped -> {
            if (!allowMutation()) return true;
            keepingScroll(() -> {
                Settings.CATEGORY_GRID.save(!Settings.CATEGORY_GRID.savedValue());
                filterSettings();
            }, gridToggle);
            return true;
        });
        categoryGrid = new CategoryGrid(context, this::openFromGrid);
        // Before the first section, after the notice and recovery notes above it.
        categoryGrid.setOrder(-10);
        categoryStrip = new CategoryStrip(context, this::switchPage, this::pickGroup);
        // Right over the categories it picks from, under the toggles; on a category's page, right
        // under Search, the only other row the page has above its own.
        categoryStrip.setOrder(-20);
        header = new SettingsHeader(context);
        header.setOrder(-60);
        Preference status = statusCard(context);
        status.setOrder(-40);
        screen.addPreference(status);
        // The risk notice comes first, under the header, then Search and, in the long list, the list
        // switch; recovery follows them. Got it takes the notice off for good.
        riskNotice = null;
        if (!riskNoticeOffForTests && !Settings.RISK_NOTICE_DISMISSED.savedValue()) {
            Preference notice = riskNotice = riskNotice(context, this::dismissRiskNotice, this::openMeta,
                    () -> metaSection != null && anyMetaRow());
            notice.setOrder(-55);
            screen.addPreference(notice);
        }
        // filterSettings moves both to the bottom while the categories show.
        viewToggle.setOrder(VIEW_TOGGLE_ORDER);
        screen.addPreference(viewToggle);
        gridToggle.setOrder(BOTTOM_GRID_TOGGLE_ORDER);
        search = new SearchRow(context);
        search.setOrder(-50);
        search.setKey("hushgram_settings_search");
        search.setTitle(L10n.t("Search settings"));
        search.setPersistent(false);
        // ListView skips non-selectable rows when restoring or resetting its position outside
        // touch mode. Search contains real controls, so it must remain a selectable row.
        screen.addPreference(search);
        noSearchResults = new Row(context);
        noSearchResults.setPersistent(false);
        noSearchResults.setSelectable(false);
        noSearchResults.setKey("hushgram_settings_search_empty");
        noSearchResults.setOrder(-1);
        noSearchResults.setTitle(L10n.t("No matching settings"));
        noSearchResults.setSummary(L10n.t("Try another word. Settings only appear for patches included in this install."));
        mark(noSearchResults, SettingsIcons.SEARCH);
        // The export row below reads this; registering twice keeps one.
        PatchFamily.registerDiagnostics();
        Set<PatchFamily> build = PatchFamily.inThisBuild();
        // Everyday controls first; settings access and upkeep follow them. Built in this order, since
        // some read rows an earlier one made, and each claimed for its group as it's built (#642).
        PrivacyCategory.add(this, screen, context, build);
        CategoryGroups.claim(screen, CategoryGroups.PRIVACY);
        FeedCategory.add(this, screen, context, build);
        CategoryGroups.claim(screen, CategoryGroups.CONTENT);
        MetaAiCategory.add(this, screen, context, build);
        CategoryGroups.claim(screen, CategoryGroups.PRIVACY);
        ExploreCategory.add(this, screen, context, build);
        CategoryGroups.claim(screen, CategoryGroups.CONTENT);
        MessagesCategory.add(this, screen, context, build);
        CategoryGroups.claim(screen, CategoryGroups.PRIVACY);
        ReelsCategory.add(this, screen, context, build);
        StoriesCategory.add(this, screen, context, build);
        CategoryGroups.claim(screen, CategoryGroups.CONTENT);
        PlaybackCategory.add(this, screen, context, build);
        CategoryGroups.claim(screen, CategoryGroups.MEDIA);
        SharingCategory.add(this, screen, context, build);
        CommentsCategory.add(this, screen, context, build);
        ProfilesCategory.add(this, screen, context, build);
        CategoryGroups.claim(screen, CategoryGroups.CONTENT);
        LayoutCategory.add(this, screen, context, build);
        TabBarCategory.add(this, screen, context, build);
        LiquidGlassCategory.add(screen, context, build);
        CategoryGroups.claim(screen, CategoryGroups.LOOK);
        NotificationsCategory.add(this, screen, context, build);
        CategoryGroups.claim(screen, CategoryGroups.CONTENT);
        StorageCategory.add(this, screen, context, build);
        DownloadsCategory.add(this, screen, context, build);
        CategoryGroups.claim(screen, CategoryGroups.MEDIA);
        ViewingHistoryCategory.add(this, screen, context, build);
        CategoryGroups.claim(screen, CategoryGroups.CONTENT);
        BatteryCategory.add(this, screen, context, build);
        CategoryGroups.claim(screen, CategoryGroups.MEDIA);
        UpdatesCategory.add(this, screen, context, build);
        EntryCategory.add(this, screen, context, build);
        PatchTimeCategory.add(this, screen, context, build);
        BackupCategory.add(this, screen, context, build);
        PauseCategory.add(this, screen, context, build);
        AboutCategory.add(this, screen, context, build);
        CategoryGroups.claim(screen, CategoryGroups.HUSHGRAM);
        CategoryGroups.arrange(screen);
        groupLabels.clear();
        for (int group = 0; group < CategoryGroups.COUNT; group++) groupLabels.add(CategoryGroups.label(context, group));

        // Outside every category, like Support HushGram below it. Every row counts toward the
        // switches it lists, the ones a folded category or a search keeps off the screen too.
        Row bug = report = new Row(context);
        bug.setKey(REPORT_ROW_KEY);
        bug.setTitle(L10n.t("Report a problem"));
        bug.setSummary(L10n.t("Opens a GitHub report with your versions and settings filled in. Add what happened."));
        bug.setPersistent(false);
        // Closing the last category's card, over the bottom rows and If your account gets suspended.
        bug.setOrder(REPORT_ORDER);
        bug.setOnPreferenceClickListener(p -> {
            ReportProblemForm.open(p.getContext(), everyRow());
            return true;
        });
        mark(bug, SettingsIcons.BUG);

        // Outside every category, so no category section, count or saved setting changes. filterSettings
        // puts it last on the home page and in a search it matches.
        Row donate = support = new Row(context);
        donate.setKey(SUPPORT_ROW_KEY);
        // Its name alone, with no line under it.
        donate.setTitle(L10n.t("Support HushGram"));
        donate.setPersistent(false);
        // Native Preference.compareTo subtracts orders, so leave room for negative header orders.
        donate.setOrder(Integer.MAX_VALUE / 2);
        donate.setOnPreferenceClickListener(p -> {
            openSupport(p.getContext());
            return true;
        });
        mark(donate, SettingsIcons.OPENING);

        // Outside every category too: filterSettings puts it under the rows of a category's own page.
        Row reset = resetRow = new Row(context);
        reset.setKey(RESET_ROW_KEY);
        reset.setTitle(L10n.t("Reset to defaults"));
        reset.setPersistent(false);
        reset.actsAtOnce = true;
        reset.setOrder(Integer.MAX_VALUE / 2 - 2);
        reset.setOnPreferenceClickListener(p -> {
            resetPage();
            return true;
        });
        Set<String> categoryKeys = new HashSet<>();
        for (int i = 0; i < screen.getPreferenceCount(); i++) {
            Preference section = screen.getPreference(i);
            if (!(section instanceof PreferenceCategory)) continue;
            PreferenceCategory group = (PreferenceCategory) section;
            List<Preference> rows = new ArrayList<>();
            for (int j = 0; j < group.getPreferenceCount(); j++) {
                Preference row = group.getPreference(j);
                rows.add(row);
                String key = row.getKey();
                mutationOwners.put(row, new WeakReference<>(this));
                Preference.OnPreferenceChangeListener change = row.getOnPreferenceChangeListener();
                row.setOnPreferenceChangeListener((preference, value) -> allowMutation(preference, false)
                        && (change == null || change.onPreferenceChange(preference, value)));
                StringBuilder aliases = new StringBuilder(
                        row == ghostMode || row == ghostPicks || row == ghostTab ? "ghost mode " : "");
                for (BooleanSetting setting : ghostSwitches) {
                    if (setting.key.equals(key) && row.getTitle() != null) ghostNames.put(key, row.getTitle());
                }
                aliases.append(row == clearPositions
                        ? L10n.t("Clear remembered positions")
                        : row.getTitle() == null ? "" : row.getTitle().toString());
                // Its title follows the lock's state, so the words for every state find it.
                if (row == settingsLock) aliases.append(' ').append(L10n.t("Lock these settings"))
                        .append(' ').append(L10n.t("Ask to unlock")).append(" lock focus cooldown wait timer");
                if (L10n.t("Pure black dark mode").equals(row.getTitle())
                        || L10n.t("Pure black dark mode isn't in this build").equals(row.getTitle())) {
                    aliases.append(" amoled oled black theme");
                }
                if (Settings.SETTINGS_BLACK_LOOK.key.equals(key)) aliases.append(" amoled oled dark theme layout");
                if (Settings.SETTINGS_LIGHT_LOOK.key.equals(key)) aliases.append(" white bright day theme layout");
                if (Settings.SETTINGS_FOLLOW_DARK_MODE.key.equals(key)) aliases.append(" system auto automatic night day light theme layout");
                if (Settings.SETTINGS_INSTAGRAM_LOOK.key.equals(key)) aliases.append(" native stock official plain flat theme layout");
                if (Settings.SETTINGS_MATERIAL_SWITCHES.key.equals(key)) aliases.append(" material you m3 toggle android style theme");
                if (NotificationsCategory.movedFromProfiles(key)) aliases.append(' ').append(L10n.t("Profiles"));
                // Liquid glass gathered these from other categories (#912), whose names still find them.
                String glassFrom = LiquidGlassCategory.movedFrom(key);
                if (glassFrom != null) aliases.append(' ').append(L10n.t(glassFrom)).append(" glass blur");
                if (Settings.HIDE_REELS_TAB.key.equals(key) || Settings.SHOW_REELS_TAB.key.equals(key)) {
                    aliases.append(' ').append(L10n.t("Reels"));
                }
                if (Settings.TAB_ORDER.key.equals(key)) {
                    aliases.append(' ').append(L10n.t("Show and reorder tabs")).append(" reorder rearrange move");
                }
                // A build without Hide the Reels tab says where Tab order and Activity on the bar come from (#971).
                if (TabBarCategory.TABS_HINT_ROW.equals(key)) {
                    aliases.append(' ').append(L10n.t("Tab order")).append(' ').append(L10n.t("Show the Activity tab"))
                            .append(" tab order activity reorder");
                }
                if (Settings.VIEW_DM_MEDIA_ANONYMOUSLY.key.equals(key)) aliases.append(' ').append(L10n.t("Ads and privacy"));
                // These sat under Ads and privacy until they got a category of their own (#228).
                if (Settings.VIEWING_HISTORY.key.equals(key) || VIEWING_HISTORY_ROW.equals(key)
                        || CLEAR_VIEWING_HISTORY.equals(key)) {
                    aliases.append(' ').append(L10n.t("Ads and privacy"));
                }
                if (Settings.REMOVE_BUILD_EXPIRED_POPUP.key.equals(key)) aliases.append(' ').append(L10n.t("Updates"));
                if (Settings.DOWNLOAD_BUTTON_TICK.key.equals(key)) aliases.append(" haptic haptics feedback");
                if (Settings.DOWNLOAD_QUIET.key.equals(key)) aliases.append(" toast toasts popup popups silent message messages");
                // The line under names and what's on it (#771).
                if (Settings.HIDE_FEED_HEADER_LINE.key.equals(key) || Settings.HIDE_REEL_HEADER_LINE.key.equals(key)
                        || Settings.FEED_HEADER_LINE_HIDDEN.key.equals(key) || Settings.REEL_HEADER_LINE_HIDDEN.key.equals(key)) {
                    aliases.append(" song music audio place location suggested suggestion suggestions label labels");
                }
                if (Settings.HIDE_FEED_HASHTAGS.key.equals(key) || Settings.HIDE_REEL_HASHTAGS.key.equals(key)) {
                    aliases.append(" hashtag hashtags tag tags caption");
                }
                if (Settings.REEL_CAPTION_LINES.key.equals(key)) aliases.append(" caption captions lines more expand");
                if (Settings.REEL_HOLD_TO_PAUSE.key.equals(key)) aliases.append(" press long press hold stop freeze still");
                // Discussion #1168: "more" on a caption, opened in place or in the comments.
                if (Settings.FEED_CAPTION_IN_PLACE.key.equals(key)) aliases.append(" caption captions more expand inline comments");
                if (Settings.SWIPE_SAVED_REELS.key.equals(key)) {
                    aliases.append(' ').append(L10n.t("Saved")).append(" saved collection collections bookmark");
                }
                // Search in Saved sits under Profiles, so Saved's own words find it (#1098).
                if (Settings.SAVED_LOADED_SEARCH.key.equals(key)) {
                    aliases.append(' ').append(L10n.t("Saved")).append(" saved collection collections bookmark bookmarks find");
                }
                // Instagram's Likes page sits in Your activity (#1143).
                if (Settings.SWIPE_LIKED_REELS.key.equals(key)) {
                    aliases.append(' ').append(L10n.t("Likes")).append(" liked likes like heart activity");
                }
                // Instagram's Saved page is the bookmark, and it holds the collections (discussion #988).
                if (Settings.SAVED_TAB_TARGET.key.equals(key)) {
                    aliases.append(' ').append(L10n.t("Saved")).append(" saved collection collections bookmark bookmarks");
                }
                // The shortcut chat is one of your messages (discussion #988).
                if (Settings.SHORTCUT_CHAT_TAB_TARGET.key.equals(key)) {
                    aliases.append(' ').append(L10n.t("Messages")).append(" chat chats dm dms direct message");
                }
                // The speed icon's rows answer the words its request used (#990).
                if (Settings.SPEED_ON_BUTTON.key.equals(key) || Settings.SPEED_BUTTON_STEPS.key.equals(key)
                        || Settings.SPEED_STEP_LIST.key.equals(key)) {
                    aliases.append(" speed playback");
                }
                // Instagram's menu calls clear mode Full screen (#480).
                if (Settings.KEEP_REEL_CLEAR_MODE.key.equals(key) || Settings.START_REEL_CLEAR_MODE.key.equals(key)
                        || Settings.QUIET_REEL_CLEAR_MODE.key.equals(key) || Settings.CLEAR_MODE_SEEK_BAR.key.equals(key)
                        || Settings.PINCH_CLEAR_MODE.key.equals(key) || Settings.HIDE_CLEAR_MODE_EXIT_BUTTON.key.equals(key)) {
                    aliases.append(' ').append(L10n.t("Full screen")).append(" fullscreen");
                }
                for (PatchFamily family : build) {
                    boolean belongs = family.switches.stream().anyMatch(setting -> setting.key.equals(key));
                    belongs |= family == PatchFamily.STORY_RING && (Settings.STORY_RING_SCALE.key.equals(key)
                            || Settings.STORY_RING_COLOR.key.equals(key) || Settings.STORY_RING_THICKNESS.key.equals(key)
                            || Settings.STORY_RING_CUSTOM.key.equals(key) || Settings.STORY_RING_CUSTOM_END.key.equals(key));
                    belongs |= family == PatchFamily.ROUNDED_POST_CORNERS && Settings.ROUNDED_CORNER_SIZE.key.equals(key);
                    belongs |= family == PatchFamily.EXPLORE_GRID && (Settings.SEARCH_DATE_FROM.key.equals(key)
                            || Settings.SEARCH_DATE_TO.key.equals(key));
                    belongs |= family == PatchFamily.AMBIENT_LIGHT && (Settings.AMBIENT_LIGHT_SPREAD.key.equals(key)
                            || Settings.AMBIENT_LIGHT_SPEED.key.equals(key) || Settings.AMBIENT_LIGHT_BLEND.key.equals(key));
                    belongs |= family == PatchFamily.STORY_PROGRESS_BAR && Settings.STORY_BAR_THICKNESS.key.equals(key);
                    belongs |= family == PatchFamily.STORIES_TRAY && Settings.TRAY_BADGE.key.equals(key);
                    belongs |= family == PatchFamily.REEL_TAP_AND_VOLUME && Settings.REEL_TAP_CHOICE.key.equals(key);
                    belongs |= family == PatchFamily.REEL_DECLUTTER && (Settings.BURN_IN_GUARD.key.equals(key)
                            || Settings.REEL_ROW_LOWER.key.equals(key) || Settings.BURN_IN_WAIT.key.equals(key) || Settings.BURN_IN_STAY_DIM.key.equals(key)
                            || Settings.BURN_IN_LIGHT_WHEN_PAUSED.key.equals(key)
                            || Settings.BURN_IN_STORIES.key.equals(key) || Settings.BURN_IN_DIM_HEART.key.equals(key)
                            || Settings.START_REEL_CLEAR_MODE.key.equals(key));
                    belongs |= family == PatchFamily.REEL_SCROLLING && (Settings.SCROLL_BREAK.key.equals(key)
                            || Settings.SCROLL_BREAK_LENGTH.key.equals(key) || Settings.SCROLL_BREAK_DAILY.key.equals(key)
                            || Settings.REEL_CAP_COUNT.key.equals(key) || Settings.REEL_CAP_BREAK.key.equals(key));
                    belongs |= family == PatchFamily.PLAYBACK_QUALITY && (Settings.PLAYBACK_QUALITY.key.equals(key)
                            || Settings.PLAYBACK_QUALITY_STEPS_DOWN.key.equals(key));
                    belongs |= family == PatchFamily.PLAYBACK_QUALITY && Settings.QUALITY_TAB_TARGET.key.equals(key);
                    belongs |= family == PatchFamily.TAP_TO_PLAY && (Settings.TAP_TO_PLAY_SCOPE.key.equals(key)
                            || Settings.TAP_TO_PLAY_AUTO_SCROLL_WAITS.key.equals(key));
                    belongs |= family == PatchFamily.STORY_TIME && Settings.STORY_TIME_MODE.key.equals(key);
                    belongs |= family == PatchFamily.STORY_MENTIONS && Settings.STORY_MENTIONS_LOOK.key.equals(key);
                    belongs |= (family == PatchFamily.STORY_SEEN || family == PatchFamily.STORY_DOWNLOAD)
                            && Settings.STORY_BUTTONS_PLACE.key.equals(key);
                    belongs |= family == PatchFamily.STORY_SEEN && Settings.STORY_VIEWS_HIDDEN_FROM.key.equals(key);
                    belongs |= family == PatchFamily.CAROUSEL_ARROWS && Settings.CAROUSEL_PILL_LOOK.key.equals(key);
                    belongs |= family == PatchFamily.FEED_SEEK_BAR && (Settings.FEED_SEEK_BAR_LOOK.key.equals(key)
                            || Settings.SEEK_BAR_SHAPE.key.equals(key)
                            || Settings.FEED_SEEK_SHAPE.key.equals(key)
                            || Settings.FEED_DOUBLE_TAP_SKIP_SECONDS.key.equals(key)
                            || Settings.FEED_SEEK_TIME.key.equals(key) || Settings.FEED_SEEK_TIME_LEFT.key.equals(key)
                            || Settings.FEED_SEEK_TIME_UNDER_TAGS.key.equals(key)
                            || Settings.FEED_SEEK_TIME_TOP.key.equals(key)
                            || Settings.FEED_HIDE_COUNTDOWN.key.equals(key)
                            || Settings.FEED_SEEK_SKIP_MUSIC_PHOTOS.key.equals(key) || Settings.SEEK_PREVIEW.key.equals(key)
                            || Settings.FEED_SEEK_BAR_ON_EDGE.key.equals(key) || Settings.FEED_SKIP_ARROWS.key.equals(key));
                    belongs |= family == PatchFamily.REEL_DOUBLE_TAP_SKIP
                            && Settings.DOUBLE_TAP_SKIP_REELS_SECONDS.key.equals(key);
                    belongs |= family == PatchFamily.REEL_SEEK_BAR && Settings.REEL_SEEK_GESTURE_GAP.key.equals(key);
                    belongs |= family == PatchFamily.FEED_AUTO_SCROLL && Settings.FEED_AUTO_SCROLL_SECONDS.key.equals(key);
                    belongs |= family == PatchFamily.FEED_SUGGESTIONS && Settings.HOME_POST_MAX_DAYS.key.equals(key);
                    belongs |= family == PatchFamily.EXPAND_CAPTIONS && (Settings.CAPTION_LINES.key.equals(key)
                            || Settings.REEL_CAPTION_LINES.key.equals(key));
                    belongs |= family == PatchFamily.FEED_HEADER_LINE && (Settings.FEED_HEADER_LINE_HIDDEN.key.equals(key)
                            || Settings.REEL_HEADER_LINE_HIDDEN.key.equals(key));
                    belongs |= family == PatchFamily.MEDIA_CACHE && (Settings.MEDIA_CACHE_LIMIT_MB.key.equals(key)
                            || CLEAR_MEDIA_CACHE_NOW.equals(key) || StorageCategory.SPACE_USED.equals(key));
                    belongs |= family == PatchFamily.STORY_SWIPE_REPLY
                            && Settings.STORY_DOUBLE_TAP_SKIP_SECONDS.key.equals(key);
                    belongs |= family == PatchFamily.STORY_SEEK_BAR && (Settings.STORY_SEEK_BAR_LOOK.key.equals(key)
                            || Settings.STORY_SEEK_BAR_POSITION.key.equals(key)
                            || Settings.STORY_SEEK_TIME.key.equals(key) || Settings.STORY_SEEK_TIME_LEFT.key.equals(key));
                    belongs |= family == PatchFamily.REEL_POST_TIME && (Settings.REEL_POST_TIME_SECONDS.key.equals(key)
                            || Settings.REEL_POST_TIME_AGO.key.equals(key));
                    belongs |= family == PatchFamily.FRIENDSHIP_STATUS && Settings.FOLLOW_LABEL_PLACE.key.equals(key);
                    belongs |= family == PatchFamily.PROFILE_REEL_SORT && Settings.PROFILE_LOADED_ORDER.key.equals(key);
                    belongs |= family == PatchFamily.COMMENT_PHOTO && Settings.FAVORITE_GIFS_PLACE.key.equals(key);
                    belongs |= family == PatchFamily.FULL_SCREEN_BARS && (Settings.FULL_SCREEN_HIDES.key.equals(key)
                            || Settings.REEL_TAB_BAR_GAP.key.equals(key));
                    belongs |= family == PatchFamily.STORY_REPLY_BOX && Settings.STORY_COMMENT_LINE.key.equals(key);
                    belongs |= family == PatchFamily.STORY_BUTTONS_ROOM && Settings.STORY_CONTROLS_SPACING.key.equals(key);
                    belongs |= family == PatchFamily.GLASS_TAB_BAR && (Settings.GLASS_TAB_BAR_HAPTIC_STYLE.key.equals(key)
                            || Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH.key.equals(key)
                            || Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME.key.equals(key));
                    belongs |= family == PatchFamily.GLASS_TAB_BAR && (Settings.GLASS_TAB_BAR_OPACITY.key.equals(key) || Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.key.equals(key)
                            || Settings.GLASS_TAB_BAR_BLUR_RADIUS.key.equals(key)
                            || Settings.GLASS_TAB_BAR_HEIGHT.key.equals(key) || Settings.GLASS_TAB_BAR_LIFT.key.equals(key)
                            || Settings.GLASS_TAB_BAR_CORNERS.key.equals(key) || Settings.GLASS_TAB_BAR_REELS_HIDE.key.equals(key)
                            || Settings.GLASS_TAB_BAR_TINT.key.equals(key) || Settings.GLASS_TAB_BAR_TINT_CUSTOM.key.equals(key)
                            || Settings.GLASS_TAB_BAR_SIDE_MARGIN.key.equals(key)
                            || Settings.GLASS_TAB_BAR_PILL_SIDE.key.equals(key)
                            || Settings.GLASS_TAB_BAR_SATURATION.key.equals(key));
                    belongs |= family == PatchFamily.SHARED_POST_LOOK && Settings.IOS_SHARED_POST_SHADOW.key.equals(key);
                    belongs |= family == PatchFamily.GLASS_CHAT && (Settings.GLASS_CHAT_TOP_BAR_OPACITY.key.equals(key)
                            || Settings.GLASS_CHAT_BOX_OPACITY.key.equals(key));
                    belongs |= family == PatchFamily.VIDEO_DOWNLOAD && (Settings.HOLD_TO_DOWNLOAD.key.equals(key)
                            || Settings.HOLD_FINGERS.key.equals(key) || Settings.HOLD_TIME.key.equals(key)
                            || Settings.FEED_DOWNLOAD_BUTTON.key.equals(key) || Settings.FEED_DOWNLOAD_ALL_PAGES.key.equals(key)
                            || Settings.DOWNLOAD_CHOOSE_PAGES.key.equals(key) || Settings.MUSIC_PHOTOS_AS_PHOTOS.key.equals(key));
                    belongs |= family == PatchFamily.REEL_DOWNLOAD && Settings.REEL_DOWNLOAD_BUTTON.key.equals(key);
                    belongs |= family == PatchFamily.REEL_DOWNLOAD && Settings.FEED_DOWNLOAD_ALL_PAGES.key.equals(key);
                    belongs |= family == PatchFamily.REEL_DOWNLOAD && Settings.REEL_DOWNLOAD_BUTTON_ASKS.key.equals(key);
                    belongs |= family == PatchFamily.REEL_DOWNLOAD && Settings.REEL_NOT_INTERESTED_BUTTON.key.equals(key);
                    belongs |= family == PatchFamily.REEL_DOWNLOAD && Settings.REEL_INTERESTED_BUTTON.key.equals(key);
                    belongs |= family == PatchFamily.REEL_DOWNLOAD && Settings.REEL_BLOCK_BUTTON.key.equals(key);
                    belongs |= family == PatchFamily.REEL_DOWNLOAD && Settings.TEXT_BUTTON_ON_REELS.key.equals(key);
                    belongs |= family == PatchFamily.REEL_DOWNLOAD && Settings.WHOLE_REEL_IN_REEL_MENU.key.equals(key);
                    belongs |= family == PatchFamily.REEL_DOWNLOAD && Settings.REEL_DONT_SUGGEST.key.equals(key);
                    belongs |= family == PatchFamily.FEED_HOLD_FAST && Settings.FEED_SPEED_BUTTON.key.equals(key);
                    belongs |= (family == PatchFamily.STORY_DOWNLOAD || family == PatchFamily.FULL_SCREEN_BARS)
                            && Settings.WHOLE_STORY_IN_STORY_MENU.key.equals(key);
                    belongs |= (family == PatchFamily.REEL_DOWNLOAD || family == PatchFamily.KEEP_REEL_SPEED)
                            && (Settings.SPEED_BUTTON_ON_REELS.key.equals(key) || Settings.SPEED_IN_REEL_MENU.key.equals(key)
                            || Settings.SPEED_ON_BUTTON.key.equals(key) || Settings.SPEED_BUTTON_STEPS.key.equals(key)
                            || Settings.SPEED_STEP_LIST.key.equals(key));
                    belongs |= (family == PatchFamily.REEL_DOWNLOAD || family == PatchFamily.REEL_AUTO_SCROLL)
                            && Settings.AUTO_SCROLL_IN_REEL_MENU.key.equals(key);
                    belongs |= (family == PatchFamily.REEL_DOWNLOAD || family == PatchFamily.REEL_DECLUTTER)
                            && Settings.FULL_SCREEN_BUTTON_ON_REELS.key.equals(key);
                    belongs |= (family == PatchFamily.REEL_DOWNLOAD || family == PatchFamily.REEL_TAP_AND_VOLUME)
                            && (Settings.MUTE_BUTTON_ON_REELS.key.equals(key) || Settings.MUTE_BUTTON_IN_CLEAR_MODE.key.equals(key)
                            || Settings.PLAY_PAUSE_BUTTON_ON_REELS.key.equals(key));
                    belongs |= family == PatchFamily.REEL_DOWNLOAD && (Settings.HIDE_SOUND_REELS.key.equals(key)
                            || HIDDEN_SOUNDS_ROW.equals(key) || Settings.HIDE_SOUND_HOME.key.equals(key));
                    belongs |= family == PatchFamily.ACCENT_COLOR && (Settings.ACCENT_HUE.key.equals(key)
                            || Settings.ACCENT_CUSTOM.key.equals(key) || Settings.ACCENT_TEXT_COLOR.key.equals(key)
                            || Settings.ACCENT_LINK_COLOR.key.equals(key) || Settings.ACCENT_DIVIDER_COLOR.key.equals(key));
                    belongs |= family == PatchFamily.FONT && (Settings.FONT.key.equals(key)
                            || Settings.TEXT_SIZE.key.equals(key));
                    belongs |= family == PatchFamily.HEADER_TEXT && (Settings.HEADER_TEXT_CENTER.key.equals(key)
                            || Settings.HEADER_TEXT_FONT.key.equals(key));
                    belongs |= family == PatchFamily.EMOJI_STYLE && Settings.EMOJI_FONT.key.equals(key);
                    belongs |= family == PatchFamily.STORY_FONTS && STORY_FONTS_ROW.equals(key);
                    belongs |= family == PatchFamily.APP_ICON && Settings.APP_ICON.key.equals(key);
                    belongs |= family == PatchFamily.SETTINGS_ROWS && Settings.HIDDEN_SETTINGS_ROWS.key.equals(key);
                    belongs |= family == PatchFamily.NOTIFICATION_GROUPS && Settings.MUTED_NOTIFICATION_CHANNELS.key.equals(key);
                    belongs |= family == PatchFamily.PROFILE_SUGGESTIONS && Settings.HIDDEN_NOTIFICATION_KINDS.key.equals(key);
                    belongs |= family == PatchFamily.SHARE_SHEET && Settings.HIDDEN_SHARE_SHEET_BUTTONS.key.equals(key);
                    belongs |= family == PatchFamily.PROFILE_TABS && (Settings.HIDDEN_PROFILE_TABS.key.equals(key)
                            || Settings.HIDDEN_OWN_PROFILE_TABS.key.equals(key));
                    belongs |= family == PatchFamily.MESSAGE_BOX && Settings.HIDDEN_MESSAGE_BOX_BUTTONS.key.equals(key);
                    belongs |= family == PatchFamily.ASK_BEFORE_CALL && Settings.CHAT_HEADER_MENU.key.equals(key);
                    belongs |= family == PatchFamily.MENU_ITEMS
                            && (Settings.HIDDEN_MENU_ITEMS.key.equals(key) || Settings.MENU_ORDER.key.equals(key));
                    belongs |= family == PatchFamily.COMMENT_TRANSLATE && Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.key.equals(key);
                    belongs |= family == PatchFamily.REELS_TAB
                            && (Settings.START_TAB.key.equals(key) || Settings.TAB_ORDER.key.equals(key)
                            || Settings.TAB_ICON_SIZE.key.equals(key)
                            || Settings.HOME_HEADER_BUTTONS_SIDE.key.equals(key));
                    belongs |= family == PatchFamily.TAB_BAR_LAYOUT && Settings.TAB_BAR_LAYOUT.key.equals(key);
                    belongs |= family == PatchFamily.SWIPE_TO_CREATE && Settings.HOME_SWIPE_OPENS.key.equals(key);
                    belongs |= family == PatchFamily.LIKE_ANIMATION && Settings.LIKE_ANIMATION.key.equals(key);
                    belongs |= family == PatchFamily.CAPTION_WORD_REELS && (Settings.REELS_BLOCKED_WORDS.key.equals(key)
                            || Settings.CAPTION_WORDS_AS_PATTERNS.key.equals(key)
                            || Settings.HIDE_CAPTION_WORD_HOME.key.equals(key)
                            || Settings.HIDE_CAPTION_WORD_COMMENTS.key.equals(key)
                            || Settings.HIDE_CAPTION_WORD_SEARCH.key.equals(key)
                            || Settings.REELS_KEPT_LANGUAGES.key.equals(key) || Settings.HIDE_OTHER_LANGUAGE_HOME.key.equals(key));
                    belongs |= family == PatchFamily.LOW_VIEW_REELS
                            && (Settings.MIN_REEL_VIEWS.key.equals(key) || Settings.MIN_REEL_LIKES.key.equals(key)
                            || Settings.MAX_REEL_VIEWS.key.equals(key) || Settings.MIN_REEL_LIKES_PER_1000.key.equals(key)
                            || Settings.MAX_REEL_LIKES.key.equals(key) || Settings.MIN_REEL_COMMENTS.key.equals(key)
                            || Settings.MAX_REEL_COMMENTS.key.equals(key) || Settings.MIN_REEL_SHARES.key.equals(key)
                            || Settings.MAX_REEL_SHARES.key.equals(key) || Settings.MIN_REEL_SAVES.key.equals(key)
                            || Settings.MAX_REEL_SAVES.key.equals(key)
                            || Settings.MIN_REEL_COMMENTS_PER_1000.key.equals(key) || Settings.MIN_REEL_SECONDS.key.equals(key)
                            || Settings.MAX_REEL_SECONDS.key.equals(key) || Settings.MAX_REEL_AGE_DAYS.key.equals(key)
                            || Settings.REELS_NEWEST_FIRST.key.equals(key) || Settings.HIDE_LOW_VIEW_HOME.key.equals(key));
                    belongs |= family == PatchFamily.STORY_UPLOAD_QUALITY && (Settings.UPLOAD_QUALITY_APPLIES_TO.key.equals(key)
                            || Settings.UPLOAD_VIDEO_BITRATE.key.equals(key) || Settings.UPLOAD_VIDEO_RESOLUTION.key.equals(key)
                            || Settings.UPLOAD_FRAME_RATE.key.equals(key) || Settings.UPLOAD_PHOTO_QUALITY.key.equals(key)
                            || Settings.UPLOAD_PHOTO_SIZE.key.equals(key));
                    belongs |= family == PatchFamily.STORY_PRIORITY && Settings.STORY_PRIORITY_ACCOUNTS.key.equals(key);
                    belongs |= family == PatchFamily.CALL_BLOCKER
                            && (Settings.CALL_BLOCK_MODE.key.equals(key) || Settings.CALL_BLOCK_ACCOUNTS.key.equals(key)
                            || Settings.CALL_BLOCK_DECLINE.key.equals(key));
                    belongs |= family == PatchFamily.MESSAGES_LOCK
                            && (Settings.LOCK_AGAIN.key.equals(key) || LOCKED_CHATS_ROW.equals(key)
                            || LOCKED_COLLECTIONS_ROW.equals(key) || HIDDEN_CHATS_ROW.equals(key) || PINNED_CHATS_ROW.equals(key) || Settings.UNLOCK_WITH.key.equals(key)
                            || CHANGE_PIN_ROW.equals(key));
                    belongs |= family == PatchFamily.RESUME_LONG_VIDEOS && row == clearPositions;
                    belongs |= (family == PatchFamily.REEL_DOWNLOAD || family == PatchFamily.STORY_DOWNLOAD
                            || family == PatchFamily.VIDEO_DOWNLOAD || family == PatchFamily.PROFILE_PICTURE
                            || family == PatchFamily.VOICE_MESSAGE)
                            && (Settings.DOWNLOAD_QUALITY.key.equals(key)
                            || Settings.SAVE_FOLDER.key.equals(key) || Settings.FILENAME_TEMPLATE.key.equals(key)
                            || Settings.DOWNLOAD_COMPATIBLE.key.equals(key) || Settings.DOWNLOAD_CONVERT.key.equals(key)
                            || DOWNLOAD_LOG_ROW.equals(key) || Settings.DOWNLOAD_QUIET.key.equals(key));
                    belongs |= family == PatchFamily.COMMENT_PHOTO && (Settings.COMMENT_SAVE_FOLDER.key.equals(key)
                            || Settings.COMMENT_SAVE_TREE.key.equals(key) || COMMENTS_WITH_SAVES.equals(key));
                    belongs |= family == PatchFamily.DM_MEDIA && (Settings.CHAT_PHOTO_SAVE_TREE.key.equals(key)
                            || CHAT_PHOTOS_BACK.equals(key) || Settings.CHAT_VIDEO_SAVE_TREE.key.equals(key)
                            || CHAT_VIDEOS_BACK.equals(key));
                    belongs |= family == PatchFamily.VOICE_MESSAGE
                            && (Settings.CHAT_VOICE_SAVE_TREE.key.equals(key) || CHAT_VOICE_BACK.equals(key));
                    belongs |= (family == PatchFamily.REEL_DOWNLOAD || family == PatchFamily.STORY_DOWNLOAD)
                            && (Settings.DOWNLOAD_SKIP_SAVED.key.equals(key) || CLEAR_DOWNLOAD_HISTORY.equals(key));
                    belongs |= (family == PatchFamily.REEL_DOWNLOAD || family == PatchFamily.STORY_DOWNLOAD
                            || family == PatchFamily.VIDEO_DOWNLOAD) && Settings.DOWNLOAD_BUTTON_TICK.key.equals(key);
                    // The feed post's Download icon takes the dot too (#792).
                    belongs |= (family == PatchFamily.REEL_DOWNLOAD || family == PatchFamily.STORY_DOWNLOAD
                            || family == PatchFamily.VIDEO_DOWNLOAD) && Settings.DOWNLOAD_SAVED_MARK.key.equals(key);
                    belongs |= family == PatchFamily.VIDEO_DOWNLOAD && CLEAR_DOWNLOAD_HISTORY.equals(key);
                    belongs |= family == PatchFamily.VIDEO_DOWNLOAD && (Settings.VIEWING_HISTORY.key.equals(key)
                            || Settings.VIEWING_HISTORY_DAYS.key.equals(key)
                            || VIEWING_HISTORY_ROW.equals(key) || CLEAR_VIEWING_HISTORY.equals(key));
                    belongs |= family == PatchFamily.PROFILE_PICTURE
                            && (PROFILE_HISTORY_ROW.equals(key) || CLEAR_PROFILE_HISTORY.equals(key)
                            || Settings.PROFILE_HISTORY_ACCOUNTS.key.equals(key)
                            || SAVED_PROFILES_ROW.equals(key) || Settings.SAVED_PROFILES_TAB_TARGET.key.equals(key));
                    belongs |= family == PatchFamily.ONLINE_HISTORY
                            && (ONLINE_HISTORY_ROW.equals(key) || CLEAR_ONLINE_HISTORY.equals(key));
                    belongs |= family == PatchFamily.STORY_VIEWERS
                            && (STORY_VIEWERS_ROW.equals(key) || CLEAR_STORY_VIEWERS.equals(key));
                    belongs |= family == PatchFamily.SENT_FOLLOW_REQUESTS
                            && (SENT_REQUESTS_ROW.equals(key) || CLEAR_SENT_REQUESTS.equals(key));
                    belongs |= family == PatchFamily.COMMENT_COPY && SAVED_COMMENTS_ROW.equals(key);
                    belongs |= family == PatchFamily.FOLLOWING_FEED && Settings.FAVORITES_TAB_TARGET.key.equals(key);
                    belongs |= family == PatchFamily.RESTORE_TRUST && L10n.t("Instagram accepts this build").equals(row.getTitle());
                    belongs |= family == PatchFamily.REMOVE_AD_ID && L10n.t("Advertising ID removed").equals(row.getTitle());
                    belongs |= family == PatchFamily.PURE_BLACK && L10n.t("Pure black dark mode").equals(row.getTitle());
                    belongs |= family == PatchFamily.VERSION_CODE && L10n.t("No Play Store updates").equals(row.getTitle());
                    belongs |= family == PatchFamily.GMS_CORE_SUPPORT
                            && L10n.t("Google services go through microG-RE").equals(row.getTitle());
                    if (!belongs) continue;
                    aliases.append(' ').append(family.patchName);
                    if (family == PatchFamily.FOLLOWING_FEED) aliases.append(" following home feed");
                    if (family == PatchFamily.GMS_CORE_SUPPORT) aliases.append(" microg gms push notifications play services");
                    if (Settings.REEL_AUTO_ADVANCE.key.equals(key)) aliases.append(" auto advance autoloop loop next reels");
                    if (Settings.AUTO_SCROLL_IN_REEL_MENU.key.equals(key)) aliases.append(" auto advance three dots menu toggle reels");
                    if (Settings.STOP_VIDEO_LOOPING.key.equals(key)) aliases.append(" autoloop loop replay repeat reels");
                    if (Settings.RESUME_FEED_VIDEOS.key.equals(key)) aliases.append(" resume continue position scroll back");
                    if (Settings.RESUME_REELS.key.equals(key)) aliases.append(" resume continue position swipe back restart");
                    if (Settings.SOUND_BUTTON_ON_REEL.key.equals(key)) aliases.append(" mute audio volume");
                    if (Settings.COMMENTS_UNDER_REEL.key.equals(key)) aliases.append(" gap space sheet wide horizontal");
                    if (Settings.HIDE_EXPLORE_WIDE_VIDEOS.key.equals(key)) aliases.append(" horizontal landscape long videos");
                    if (Settings.HOLD_STORY_FAST_SIDES.key.equals(key)) aliases.append(" sides edges left right middle");
                    if (Settings.REEL_ABOVE_SHEETS.key.equals(key)) aliases.append(" options three dots send half");
                    if (Settings.HIDE_REEL_SOCIAL_FOOTER.key.equals(key)) aliases.append(" liked by followed by others commented faces");
                    if (Settings.HIDDEN_MENU_ITEMS.key.equals(key)) aliases.append(" copy username copy text story menu");
                    if (Settings.MENU_ORDER.key.equals(key)) aliases.append(" menu order rearrange reorder three dots move up down");
                    if (Settings.HIDE_SEARCH_RECENT_STORIES.key.equals(key)) aliases.append(" recent stories search circles");
                    if (Settings.STORY_BUTTONS_PLACE.key.equals(key)) aliases.append(" mark as seen download three dots story menu bottom thumb header");
                    if (Settings.STORY_MENTIONS_LOOK.key.equals(key)) aliases.append(" mentions three dots story menu");
                    if (Settings.KEEP_PLAYING_IN_BACKGROUND.key.equals(key)) {
                        aliases.append(" background audio minimized screen off notification music");
                    }
                    if (family == PatchFamily.REEL_DECLUTTER || family == PatchFamily.REEL_DOWNLOAD
                            || family == PatchFamily.REEL_WATCH_HISTORY || family == PatchFamily.REELS_TAB
                            || family == PatchFamily.KEEP_REEL_SPEED || family == PatchFamily.REEL_LINKS
                            || family == PatchFamily.TAP_TO_PLAY || family == PatchFamily.REEL_ABOVE_COMMENTS
                            || family == PatchFamily.PLAYBACK_QUALITY || family == PatchFamily.RESUME_LONG_VIDEOS
                            || family == PatchFamily.REEL_TAP_AND_VOLUME || family == PatchFamily.BACKGROUND_PLAY
                            || Settings.TURN_OFF_DOUBLE_TAP_LIKE_ON_REELS.key.equals(key)) aliases.append(" reels");
                }
                searchAliases.put(row, aliases.toString());
                if (row.getIcon() == null) mark(row, SettingsIcons.forKey(key, iconOf(group)));
            }
            searchableRows.put(group, rows);
            // A category's key is its icon, which two can share (Viewing history and Version warnings both
            // draw the history clock). A shared key opened the first one's page for both, so a later one
            // gets a numbered key and every earlier key stays as it was.
            String categoryKey = CATEGORY_ROW_KEY + iconOf(group);
            for (int n = 2; !categoryKeys.add(categoryKey); n++) categoryKey = CATEGORY_ROW_KEY + iconOf(group) + "_" + n;
            group.setKey(categoryKey);
            mark(group, iconOf(group));
            group.setOnPreferenceClickListener(tapped -> {
                toggleCategory(group);
                return true;
            });
        }
        // After the categories are walked, so it isn't taken for one of them.
        suspended = suspendedSection(context, screen);
        buildMetaPage(context);
        // After every row is known: a first open counts them all as seen, so a fresh install has no dots.
        NewRowDots.start(context, searchableRows);
        Set<String> available = new HashSet<>();
        for (PreferenceCategory group : searchableRows.keySet()) {
            available.add(group.getKey());
            NewRowDots.opens(group, group);
        }
        expandedCategories.retainAll(available);
        if (restoredCategory != null && available.contains(restoredCategory)) {
            // On their own pages, the category comes back as the page it was.
            if (ownPages()) pageCategory = restoredCategory;
            else expandedCategories.add(restoredCategory);
            lastCategory = restoredCategory;
        } else if (restoredCategory != null) restoredPosition = -1;
        restoredCategory = null;
        filterSettings();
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
    private void switchPage(Heading section) {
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

    /** The list where it was when a page opened, or else at [anchor], the row that opened it. */
    private void backToOverview(@Nullable Preference anchor) {
        ListView list = listView();
        int position = overviewPosition, top = overviewTop;
        overviewPosition = -1;
        if (list != null) list.post(() -> {
            if (list != listView()) return;
            if (position >= 0) {
                list.setSelectionFromTop(position, top);
                return;
            }
            for (int i = 0; i < list.getCount(); i++) {
                if (list.getItemAtPosition(i) == anchor) {
                    list.setSelectionFromTop(i, 0);
                    return;
                }
            }
        });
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
    private void toggleCategory(PreferenceCategory group) {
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
    private void keepingScroll(Runnable change, Preference anchor) {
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
    private void openFromGrid(Heading section) {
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
        return endSearch() || closeMeta() || closePage();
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
        // The list's other views of the field take the cleared search as they bind again.
        rebindRows();
        ListView list = listView();
        if (list != null) list.post(() -> list.setSelection(0));
        return true;
    }

    /**
     * Black or Light settings page shows at once: the header, the category lines, every row's
     * colours, and the page, bar and Restart now around them (#455, #762).
     */
    void applyLook() {
        ListView list = listView();
        if (list != null) list.setBackgroundColor(ScreenColors.current().background);
        if (getParentFragment() instanceof SettingsDialog) ((SettingsDialog) getParentFragment()).repaint();
        filterSettings();
        rebindRows();
    }

    /**
     * Outside touch mode the list hands the focus to the row it selects, and on a page that's Search
     * first: a keyboard or TalkBack landed in the field and it was spoken first (API 28 under a
     * keyboard, 2026-11-14). The page holds the focus itself while it comes in, and
     * {@link #toPageTop} gives it to a row once the page's rows are there.
     */
    private void holdFocusForPage() {
        View view = getView();
        if (view == null || view.isInTouchMode()) return;
        view.setFocusable(true);
        view.requestFocus();
    }

    /**
     * A page shows from its top. Outside touch mode the first row past Search takes the selection
     * and the focus the page held, set at the list's foot: the list fills the rows above it and
     * slides them back to the top, so the page shows from Search as in touch mode.
     */
    private void toPageTop(ListView list) {
        if (list.isInTouchMode()) {
            list.setSelection(0);
            return;
        }
        int first = search == null ? -1 : firstRowPast(list, search);
        list.requestFocus();
        View body = getView();
        if (body != null) FocusRest.on(body);
        if (first < 0) {
            list.setSelection(0);
            return;
        }
        int room = list.getHeight() - list.getPaddingTop() - list.getPaddingBottom();
        list.setSelectionFromTop(first, Math.max(0, room - 1));
        // Rows above it taller than the screen leave it at the foot: it moves up into view.
        list.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                list.getViewTreeObserver().removeOnPreDrawListener(this);
                View row = list.getSelectedView();
                if (row == null || list.getSelectedItemPosition() != first
                        || row.getBottom() <= list.getHeight() - list.getPaddingBottom()) return true;
                list.setSelectionFromTop(first, Math.max(0, room - row.getHeight()));
                return false;
            }
        });
    }

    /** The first row past [field] the list can select, when [field] is the first it could. */
    private static int firstRowPast(ListView list, Preference field) {
        android.widget.ListAdapter adapter = list.getAdapter();
        if (adapter == null) return -1;
        boolean past = false;
        for (int i = 0; i < adapter.getCount(); i++) {
            if (adapter.getItem(i) == field) {
                past = true;
            } else if (adapter.isEnabled(i)) {
                return past ? i : -1;
            }
        }
        return -1;
    }

    /** Page entry shouldn't focus the search field or move a restored viewport to show it. */
    private void focusPage() {
        View view = getView();
        if (!(view instanceof android.view.ViewGroup)) return;
        android.view.ViewGroup body = (android.view.ViewGroup) view;
        FocusRest.on(body);
        body.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        // PreferenceFragment posts focusableViewAvailable(list) after binding. Keep initial
        // focus here; explicit focus on Search and its controls still works normally. Under a
        // keyboard the rest steps aside and this lands on the rows.
        body.setDescendantFocusability(android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        body.requestFocus();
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

    /** Undo after Reset to defaults: each setting back to [before], unless it was changed again since. */
    private void undoReset(PreferenceCategory page, Map<Setting<?>, Object> before, Map<Setting<?>, Object> reset) {
        if (resetting || !allowMutation()) return;
        Map<Setting<?>, Object> back = new LinkedHashMap<>();
        int kept = 0;
        for (Map.Entry<Setting<?>, Object> entry : before.entrySet()) {
            Setting<?> setting = entry.getKey();
            if (java.util.Objects.equals(setting.savedValue(), reset.get(setting))) back.put(setting, entry.getValue());
            else kept++;
        }
        if (back.isEmpty()) {
            Utils.showToastShort(L10n.t("Restored. Your newer changes stay."));
            return;
        }
        saveForReset(back, page, true, kept, null);
    }

    /** Saves [values] off the main thread as one batch, then shows them and what comes next. */
    private void saveForReset(Map<Setting<?>, Object> values, PreferenceCategory page, boolean undo, int kept,
                              @Nullable String done) {
        Map<Setting<?>, Object> before = new LinkedHashMap<>();
        for (Setting<?> setting : values.keySet()) before.put(setting, setting.savedValue());
        resetting = true;
        // What the app runs with, so a change that waits on a restart still owes one.
        for (Map.Entry<Setting<?>, Object> entry : before.entrySet()) {
            AbstractPreferenceFragment.noteRunningValue(entry.getKey(), entry.getValue());
        }
        if (!Utils.runOnBackgroundThread(() -> {
            String failure = null;
            try {
                // The lock can close while the batch waits for its thread.
                if (SettingsLock.locked()) failure = heldMessage();
                else Setting.saveAll(values);
            } catch (IOException failed) {
                // A batch that fails puts back what it can; the rows then show what's saved.
                Logger.printInfo(() -> "Reset to defaults couldn't save", failed);
                failure = L10n.t("Couldn't finish that change. Showing what's saved.");
            }
            String outcome = failure;
            Utils.runOnMainThread(() -> resetSaved(page, before, values, undo, kept, outcome, done));
        })) {
            resetting = false;
            Utils.showToastLong(L10n.t("Couldn't start that. Try again."));
        }
    }

    private void resetSaved(PreferenceCategory page, Map<Setting<?>, Object> before, Map<Setting<?>, Object> saved,
                            boolean undo, int kept, @Nullable String failure, @Nullable String done) {
        resetting = false;
        for (Map.Entry<Setting<?>, Object> entry : before.entrySet()) noteRestartPending(entry.getKey(), entry.getValue());
        if (!isAdded()) return;
        // What a flip of these rows does besides saving: the page's look, the app icon's shortcut,
        // the profile menu's long press.
        Context context = getContext();
        if (context != null && (before.containsKey(Settings.SETTINGS_SHORTCUT) || before.containsKey(Settings.PAUSE_SHORTCUT))) {
            SettingsEntry.shortcutSwitchChanged(context);
        }
        if (before.containsKey(Settings.PROFILE_MENU_LONG_PRESS)) ProfileMenuPress.applyChoice();
        updateUIToSettingValues();
        applyLook();
        showRestart();
        SettingsDialog screen = getParentFragment() instanceof SettingsDialog ? (SettingsDialog) getParentFragment() : null;
        if (failure != null) {
            undoPage = null;
            if (screen != null) screen.hideUndo();
            Utils.showToastLong(failure);
        } else if (undo) {
            undoPage = null;
            if (screen != null) screen.hideUndo();
            // Two lines at most in every language, so the count of kept choices stays out.
            Utils.showToastShort(kept == 0 ? L10n.t("Settings restored.") : L10n.t("Restored. Your newer changes stay."));
        } else {
            String message = done != null ? done : L10n.t("This page is back to its defaults.");
            if (screen == null) {
                Utils.showToastShort(message);
                return;
            }
            undoPage = page;
            screen.showUndo(message, () -> undoReset(page, before, saved));
        }
    }

    /** Hidden rows still participate in the shared preference synchronization contract. */
    @Override public Preference findPreference(CharSequence key) {
        Preference visible = super.findPreference(key);
        if (visible != null || key == null) return visible;
        for (List<Preference> rows : searchableRows.values()) {
            for (Preference row : rows) if (key.toString().equals(row.getKey())) return row;
        }
        return null;
    }

    /**
     * A plain row tied to a setting (Tab order) shows its own summary and saves its own value, so
     * there's nothing to sync. The shared sync would log every one as a patch error each time
     * settings opens and on every tap.
     */
    @Override
    protected void syncSettingWithPreference(Preference pref, Setting<?> setting, boolean applySettingToPreference) {
        if (pref instanceof Row) return;
        super.syncSettingWithPreference(pref, setting, applySettingToPreference);
    }

    private void restoreSearchRows() {
        PreferenceScreen screen = getPreferenceScreen();
        if (screen == null || search == null || screen.findPreference(search.getKey()) != search) return;
        for (Map.Entry<PreferenceCategory, List<Preference>> section : searchableRows.entrySet()) {
            PreferenceCategory group = section.getKey();
            if (group.getParent() != screen) screen.addPreference(group);
            for (Preference row : section.getValue()) if (row.getParent() != group) moveInto(group, row);
        }
    }

    @Override protected void updateUIToSettingValues() {
        restoreSearchRows();
        try { super.updateUIToSettingValues(); } finally { showGhostMode(); filterSettings(); }
    }

    /** How many times a page redid its whole list's availability, so tests can count the passes. */
    static int availabilityRefreshesForTests;

    @Override protected void updateUIAvailability() {
        availabilityRefreshesForTests++;
        restoreSearchRows();
        try { super.updateUIAvailability(); } finally { showGhostMode(); showLikePicture(); showChatBackground(); filterSettings(); }
    }

    /**
     * Ghost mode shows on only while every switch it turns is on, whichever way they got there, and
     * the row under it names the ones it turns.
     */
    private void showGhostMode() {
        List<BooleanSetting> picked = GhostMode.picked(ghostSwitches);
        SwitchPreference row = ghostMode;
        if (row != null) row.setChecked(GhostMode.on(picked));
        Row picks = ghostPicks;
        if (picks == null) return;
        if (picked.size() == ghostSwitches.size()) {
            picks.setSummary(L10n.t("All of them. Tap to leave some out, and Ghost mode leaves those as you set them."));
            return;
        }
        StringBuilder names = new StringBuilder();
        for (BooleanSetting setting : picked) {
            if (names.length() > 0) names.append(", ");
            names.append(ghostName(setting));
        }
        picks.setSummary(L10n.f("%1$s. The others stay as you set them.", names.toString()));
    }

    /** [setting]'s title as its own row shows it. */
    private CharSequence ghostName(BooleanSetting setting) {
        CharSequence name = ghostNames.get(setting.key);
        if (name != null) return name;
        Preference own = findPreference(setting.key);
        return own == null || own.getTitle() == null ? setting.key : own.getTitle();
    }

    /** The row under Reels that opens the list of speeds a tap on the speed icon steps through (#990). */
    Row speedStepsRow(Context context) {
        Row row = new Row(context);
        row.setKey(Settings.SPEED_STEP_LIST.key);
        row.setPersistent(false);
        row.setTitle(L10n.t("Speeds to step through"));
        row.setSummary(speedStepsSummary(Settings.SPEED_STEP_LIST.savedValue()));
        row.setOnPreferenceClickListener(tapped -> {
            pickSpeedSteps(row);
            return true;
        });
        return row;
    }

    /**
     * The row under Hide the line under names, on reels with [reels], that opens the list of what that line
     * loses (#771). It rests, greyed, while its switch is off.
     */
    Row headerLineRow(Context context, boolean reels) {
        StringSetting setting = reels ? Settings.REEL_HEADER_LINE_HIDDEN : Settings.FEED_HEADER_LINE_HIDDEN;
        Row row = new Row(context);
        row.setKey(setting.key);
        row.setPersistent(false);
        row.setTitle(L10n.t("What to hide under names"));
        row.setSummary(headerLineSummary(setting.savedValue()));
        row.setOnPreferenceClickListener(tapped -> {
            pickHeaderLine(row, setting);
            return true;
        });
        return row;
    }

    /** The speeds [saved] picks, for the row's summary: the ones a tap steps through. */
    static String speedStepsSummary(String saved) {
        List<String> labels = new ArrayList<>();
        for (float speed : ReelSpeedButton.stepsOf(saved)) labels.add(L10n.isolate(ReelSpeedButton.labelOf(speed)));
        String speeds = String.join(", ", labels);
        return L10n.f("A tap goes through %1$s, then starts over.", speeds);
    }

    /**
     * The menu's speeds, ticked while a tap on the speed icon steps through them. A change saves at
     * once. At least two stay ticked, so a tap always has somewhere to go.
     */
    void pickSpeedSteps(Row row) {
        Context context = getActivity();
        if (context == null) return;
        float[] speeds = ReelSpeedButton.offered();
        List<Float> picked = new ArrayList<>();
        for (float speed : ReelSpeedButton.stepsOf(Settings.SPEED_STEP_LIST.savedValue())) picked.add(speed);
        CharSequence[] labels = new CharSequence[speeds.length];
        boolean[] ticked = new boolean[speeds.length];
        for (int i = 0; i < speeds.length; i++) {
            labels[i] = ReelSpeedButton.labelOf(speeds[i]);
            ticked[i] = picked.contains(speeds[i]);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Speeds to step through"));
        builder.setMultiChoiceItems(labels, ticked, (dialog, which, on) -> {
            Float speed = speeds[which];
            if (!allowMutation(row, true)) {
                setChecked((AlertDialog) dialog, which, picked.contains(speed));
                return;
            }
            if (!on && picked.size() <= 2 && picked.contains(speed)) {
                ticked[which] = true;
                setChecked((AlertDialog) dialog, which, true);
                Utils.showToastShort(L10n.t("Keep at least two speeds."));
                return;
            }
            picked.remove(speed);
            if (on) picked.add(speed);
            Settings.SPEED_STEP_LIST.save(ReelSpeedButton.join(ReelSpeedButton.parse(ReelSpeedButton.join(picked))));
            row.setSummary(speedStepsSummary(Settings.SPEED_STEP_LIST.savedValue()));
        });
        show(builder.setPositiveButton(L10n.t("OK"), null));
    }

    /** What the line under names loses with [saved] picked, for the row's summary. */
    static String headerLineSummary(String saved) {
        Set<String> picked = HeaderLine.parse(saved);
        List<String> labels = new ArrayList<>();
        for (String name : HeaderLine.OFFERED) {
            if (picked.contains(name)) labels.add(L10n.isolate(headerLineLabel(name)));
        }
        if (labels.isEmpty()) {
            return L10n.t("Nothing picked. One label stays on the line by itself, and Sponsored and Paid partnership stay.");
        }
        String joined = String.join(", ", labels);
        return L10n.f("Takes off: %1$s. A label you leave shows by itself, and Sponsored and Paid partnership stay.", joined);
    }

    /** What the list under names calls the group [name]. */
    static String headerLineLabel(String name) {
        switch (name) {
            case HeaderLine.SONG:
                return L10n.t("Song");
            case HeaderLine.PLACE:
                return L10n.t("Place");
            case HeaderLine.SUGGESTED:
                return L10n.t("Suggested for you and similar");
            default:
                return L10n.t("Other labels");
        }
    }

    /**
     * Each group the line under names can lose, ticked while it goes (#771). A change saves at once and
     * shows as headers are built again. Sponsored and Paid partnership aren't listed: they always stay.
     */
    void pickHeaderLine(Row row, StringSetting setting) {
        Context context = getActivity();
        if (context == null) return;
        Set<String> picked = new LinkedHashSet<>(HeaderLine.parse(setting.savedValue()));
        List<String> names = HeaderLine.OFFERED;
        CharSequence[] labels = new CharSequence[names.size()];
        boolean[] checked = new boolean[names.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = headerLineLabel(names.get(i));
            checked[i] = picked.contains(names.get(i));
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("What to hide under names"));
        builder.setMultiChoiceItems(labels, checked, (dialog, which, on) -> {
            if (!allowMutation(row, true)) {
                setChecked((AlertDialog) dialog, which, picked.contains(names.get(which)));
                return;
            }
            if (on) picked.add(names.get(which));
            else picked.remove(names.get(which));
            setting.save(HeaderLine.join(picked));
            row.setSummary(headerLineSummary(setting.savedValue()));
        });
        show(builder.setPositiveButton(L10n.t("OK"), null));
    }

    /** The row under Messages that opens the list of message box buttons to show (#217). */
    Row messageBoxRow(Context context) {
        Row row = new Row(context);
        row.setKey(Settings.HIDDEN_MESSAGE_BOX_BUTTONS.key);
        row.setPersistent(false);
        row.setTitle(L10n.t("Buttons in the message box"));
        row.setSummary(messageBoxSummary(Settings.HIDDEN_MESSAGE_BOX_BUTTONS.savedValue()));
        row.setOnPreferenceClickListener(tapped -> {
            pickMessageBoxButtons(row);
            return true;
        });
        return row;
    }

    /** What the buttons left off in [saved] do, for the row's summary, with the plus menu switch as saved. */
    static String messageBoxSummary(String saved) {
        return messageBoxSummary(saved, PatchFamily.PLUS_MENU.inBuild() && Settings.MOVE_TO_PLUS_MENU.savedValue());
    }

    /**
     * The summary for [saved] with Gallery and microphone in the plus menu [moved] or not. Moved, the
     * bar leaves Gallery and Voice message out whatever's ticked here ({@link MessageBox}), so the
     * summary says where they went rather than calling them shown or left off.
     */
    static String messageBoxSummary(String saved, boolean moved) {
        Set<String> hidden = MessageBox.parse(saved);
        List<String> labels = new ArrayList<>();
        for (String name : MessageBox.OFFERED) {
            if (moved && ("GALLERY".equals(name) || "VOICE_MESSAGE".equals(name))) continue;
            if (hidden.contains(name)) labels.add(L10n.isolate(messageBoxLabel(name)));
        }
        if (labels.isEmpty()) {
            return moved
                    ? L10n.t("Gallery and Voice message are in the plus menu while Gallery and microphone in the plus "
                            + "menu is on. The text box and Send always stay.")
                    : L10n.t("Every button in the message box shows. Untick the ones you don't use. The text box and Send always stay.");
        }
        String left = String.join(", ", labels);
        return moved
                ? L10n.f("Left off the message box: %1$s. Gallery and Voice message are in the plus menu while Gallery "
                        + "and microphone in the plus menu is on. The text box and Send stay.", left)
                : L10n.f("Left off the message box: %1$s. The text box and Send stay.", left);
    }

    /** What the message box list calls the button Instagram names [name]. */
    static String messageBoxLabel(String name) {
        switch (name) {
            case "GALLERY":
                return L10n.t("Gallery");
            case "STICKER":
                return L10n.t("Stickers");
            default:
                return L10n.t("Voice message");
        }
    }

    /**
     * Each button Instagram can show in a chat's message box, ticked while it shows. A change saves
     * at once and shows the next time a chat opens. The text box and Send aren't listed.
     */
    void pickMessageBoxButtons(Row row) {
        Context context = getActivity();
        if (context == null) return;
        Set<String> hidden = new LinkedHashSet<>(MessageBox.parse(Settings.HIDDEN_MESSAGE_BOX_BUTTONS.savedValue()));
        List<String> names = MessageBox.OFFERED;
        CharSequence[] labels = new CharSequence[names.size()];
        boolean[] shown = new boolean[names.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = messageBoxLabel(names.get(i));
            shown[i] = !hidden.contains(names.get(i));
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Buttons in the message box"));
        builder.setMultiChoiceItems(labels, shown, (dialog, which, on) -> {
            if (!allowMutation(row, true)) {
                setChecked((AlertDialog) dialog, which, !hidden.contains(names.get(which)));
                return;
            }
            if (on) hidden.remove(names.get(which));
            else hidden.add(names.get(which));
            Settings.HIDDEN_MESSAGE_BOX_BUTTONS.save(MessageBox.join(hidden));
            row.setSummary(messageBoxSummary(Settings.HIDDEN_MESSAGE_BOX_BUTTONS.savedValue()));
        });
        AlertDialog dialog = show(builder.setNeutralButton(L10n.t("Show all"), null)
                .setPositiveButton(L10n.t("OK"), null));
        if (dialog == null) return;
        // A click listener of its own, so Show all ticks every button without closing the list.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(tapped -> {
            if (!allowMutation(row, true)) return;
            hidden.clear();
            Settings.HIDDEN_MESSAGE_BOX_BUTTONS.save("");
            row.setSummary(messageBoxSummary(""));
            for (int i = 0; i < names.size(); i++) dialog.getListView().setItemChecked(i, true);
        });
    }

    /**
     * The From or To row under Filter search results by date (#898): it shows its day, Today while
     * it's blank, and a tap opens a calendar on that day. Today in the calendar puts it back on today,
     * which moves on with the date.
     */
    Row searchDateRow(Context context, StringSetting setting, String title) {
        Row row = new Row(context);
        row.setKey(setting.key);
        row.setPersistent(false);
        row.setTitle(title);
        row.setSummary(SearchDates.label(setting.savedValue()));
        row.setOnPreferenceClickListener(tapped -> {
            pickSearchDate(row, setting);
            return true;
        });
        return row;
    }

    /** The first day the calendar offers: Instagram's first year. */
    private static final int FIRST_SEARCH_YEAR = 2010;

    private void pickSearchDate(Row row, StringSetting setting) {
        Calendar shown = SearchDates.parse(setting.savedValue(), TimeZone.getDefault());
        if (shown == null) shown = Calendar.getInstance();
        DatePickerDialog dialog = new DatePickerDialog(row.getContext(), (picker, year, month, day) -> {
            if (!allowMutation(row, true)) return;
            setting.save(SearchDates.day(year, month, day));
            row.setSummary(SearchDates.label(setting.savedValue()));
        }, shown.get(Calendar.YEAR), shown.get(Calendar.MONTH), shown.get(Calendar.DAY_OF_MONTH));
        Calendar first = Calendar.getInstance();
        first.clear();
        first.set(FIRST_SEARCH_YEAR, Calendar.JANUARY, 1);
        dialog.getDatePicker().setMinDate(first.getTimeInMillis());
        dialog.getDatePicker().setMaxDate(System.currentTimeMillis());
        dialog.setButton(AlertDialog.BUTTON_NEUTRAL, L10n.t("Today"), (shownDialog, which) -> {
            if (!allowMutation(row, true)) return;
            setting.save("");
            row.setSummary(SearchDates.label(""));
        });
        showPicker(dialog);
    }

    /** Shows a dialog built whole, like a calendar, the way {@link #show(AlertDialog.Builder)} shows the rest. */
    @Nullable
    private AlertDialog showPicker(AlertDialog dialog) {
        Activity activity = getActivity();
        if (getView() == null || activity == null || activity.isFinishing() || activity.isDestroyed()) return null;
        dialog.show();
        ScreenColors.dialog(dialog);
        shownDialogs.add(dialog);
        mutatingDialogs.add(dialog);
        dialog.setOnDismissListener(shownDialog -> {
            shownDialogs.remove(dialog);
            mutatingDialogs.remove(dialog);
        });
        return dialog;
    }

    /** The row under Feed that opens the list of items to keep in the three-dot menus (#697, #707). */
    Row menuItemsRow(Context context) {
        Row row = new Row(context);
        row.setKey(Settings.HIDDEN_MENU_ITEMS.key);
        row.setPersistent(false);
        row.setTitle(L10n.t("Items in the three-dot menus"));
        row.setSummary(menuItemsSummary(Settings.HIDDEN_MENU_ITEMS.savedValue()));
        row.setOnPreferenceClickListener(tapped -> {
            pickMenuItems(row);
            return true;
        });
        return row;
    }

    /** What the items left out in [saved] do, for the row's summary. */
    static String menuItemsSummary(String saved) {
        Set<String> hidden = MenuItems.parse(saved);
        List<String> labels = new ArrayList<>();
        for (String name : MenuItems.OFFERED) {
            if (hidden.contains(name)) labels.add(L10n.isolate(menuItemLabel(name)));
        }
        if (labels.isEmpty()) {
            return L10n.t("Every item shows. Untick the ones you don't want in the menus behind the three dots on "
                    + "posts, reels and stories.");
        }
        String left = String.join(", ", labels);
        return L10n.f("Left off the three-dot menus: %1$s.", left);
    }

    /** What the three-dot menu list calls the item the setting names [name]. */
    static String menuItemLabel(String name) {
        switch (name) {
            case "REPORT":
                return L10n.t("Report");
            case "MUTE":
                return L10n.t("Mute");
            case "UNFOLLOW":
                return L10n.t("Unfollow");
            case "NOT_INTERESTED":
                return L10n.t("Not interested");
            case "INTERESTED":
                return L10n.t("Interested");
            case "WHY":
                return L10n.t("Why you're seeing this post");
            case "PLAYBACK_SPEED":
                return L10n.t("Playback speed");
            case "REMIX":
                return L10n.t("Remix and sequence");
            case "REFERENCE":
                return L10n.t("Use as reference");
            case "TEMPLATE":
                return L10n.t("Use template");
            case "GET_EDITS":
                return L10n.t("Get Edits");
            case "LOOP":
                return L10n.t("Loop this video");
            case "SAVE":
                return L10n.t("Save");
            case "DOWNLOAD":
                return L10n.t("Download");
            case "DOWNLOAD_PHOTO":
                return L10n.t("Download as photo");
            case "DOWNLOAD_VIDEO":
                return L10n.t("Download as video");
            case "DOWNLOAD_COVER":
                return L10n.t("Download cover");
            case "DETAILS":
                return L10n.t("Details");
            case "ABOUT":
                return L10n.t("About this account");
            case "BLOCK":
                return L10n.t("Block");
            case "HIDE_ACCOUNT":
                return L10n.t("Hide posts from this account");
            case "AI_INFO":
                return L10n.t("AI info");
            case "META_AI":
                return L10n.t("Meta AI rows");
            case "STORY_LOOP":
                return L10n.t("Loop this story");
            case "PRIORITY":
                return L10n.t("Add to Stories priority");
            case "COPY_USERNAME":
                return L10n.t("Copy username");
            case "COPY_TEXT":
                return L10n.t("Copy text");
            case "STORY_LINKS":
                return L10n.t("Links");
            case "STORY_WHOLE":
                return L10n.t("Show the whole story");
            case "HIGHLIGHT_COVER":
                return L10n.t("View the cover");
            case "FULL_REEL":
                return L10n.t("Watch full reel");
            default:
                return L10n.t("Playback");
        }
    }

    /**
     * Each item the three-dot menus can leave out, ticked while it shows. A change saves at once and
     * shows the next time a menu opens.
     */
    void pickMenuItems(Row row) {
        Context context = getActivity();
        if (context == null) return;
        Set<String> hidden = new LinkedHashSet<>(MenuItems.parse(Settings.HIDDEN_MENU_ITEMS.savedValue()));
        List<String> names = MenuItems.OFFERED;
        CharSequence[] labels = new CharSequence[names.size()];
        boolean[] shown = new boolean[names.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = menuItemLabel(names.get(i));
            shown[i] = !hidden.contains(names.get(i));
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Items in the three-dot menus"));
        builder.setMultiChoiceItems(labels, shown, (dialog, which, on) -> {
            if (!allowMutation(row, true)) {
                setChecked((AlertDialog) dialog, which, !hidden.contains(names.get(which)));
                return;
            }
            if (on) hidden.remove(names.get(which));
            else hidden.add(names.get(which));
            Settings.HIDDEN_MENU_ITEMS.save(MenuItems.join(hidden));
            row.setSummary(menuItemsSummary(Settings.HIDDEN_MENU_ITEMS.savedValue()));
        });
        AlertDialog dialog = show(builder.setNeutralButton(L10n.t("Show all"), null)
                .setPositiveButton(L10n.t("OK"), null));
        if (dialog == null) return;
        // A click listener of its own, so Show all ticks every item without closing the list.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(tapped -> {
            if (!allowMutation(row, true)) return;
            hidden.clear();
            Settings.HIDDEN_MENU_ITEMS.save("");
            row.setSummary(menuItemsSummary(""));
            for (int i = 0; i < names.size(); i++) dialog.getListView().setItemChecked(i, true);
        });
    }

    /** The row under Comments that opens the list of items to keep in the menu you get holding a comment (#1114). */
    Row commentMenuItemsRow(Context context) {
        Row row = new Row(context);
        row.setKey(Settings.HIDDEN_COMMENT_MENU_ITEMS.key);
        row.setPersistent(false);
        row.setTitle(L10n.t("Items in the comment menu"));
        row.setSummary(commentMenuItemsSummary(Settings.HIDDEN_COMMENT_MENU_ITEMS.savedValue()));
        row.setOnPreferenceClickListener(tapped -> {
            pickCommentMenuItems(row);
            return true;
        });
        return row;
    }

    /** What the items left out in [saved] do, for the comment menu row's summary. */
    static String commentMenuItemsSummary(String saved) {
        Set<String> hidden = CommentMenuItems.parse(saved);
        List<String> labels = new ArrayList<>();
        for (String name : CommentMenuItems.OFFERED) {
            if (hidden.contains(name)) labels.add(L10n.isolate(commentMenuItemLabel(name)));
        }
        if (labels.isEmpty()) {
            return L10n.t("Every item shows. Untick the ones you don't want in the menu you get when you hold a comment.");
        }
        String left = String.join(", ", labels);
        return L10n.f("Left off the comment menu: %1$s.", left);
    }

    /** What the comment menu list calls the item the setting names [name]. */
    static String commentMenuItemLabel(String name) {
        switch (name) {
            case "SHARE":
                return L10n.t("Share");
            case "REPORT":
                return L10n.t("Report");
            case "BLOCK":
                return L10n.t("Block");
            case "COPY_TEXT":
                return L10n.t("Copy text");
            default:
                return L10n.t("Select text");
        }
    }

    /**
     * Each item the comment menu can leave out, ticked while it shows. A change saves at once and
     * shows the next time the menu opens.
     */
    void pickCommentMenuItems(Row row) {
        Context context = getActivity();
        if (context == null) return;
        Set<String> hidden = new LinkedHashSet<>(CommentMenuItems.parse(Settings.HIDDEN_COMMENT_MENU_ITEMS.savedValue()));
        List<String> names = CommentMenuItems.OFFERED;
        CharSequence[] labels = new CharSequence[names.size()];
        boolean[] shown = new boolean[names.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = commentMenuItemLabel(names.get(i));
            shown[i] = !hidden.contains(names.get(i));
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Items in the comment menu"));
        builder.setMultiChoiceItems(labels, shown, (dialog, which, on) -> {
            if (!allowMutation(row, true)) {
                setChecked((AlertDialog) dialog, which, !hidden.contains(names.get(which)));
                return;
            }
            if (on) hidden.remove(names.get(which));
            else hidden.add(names.get(which));
            Settings.HIDDEN_COMMENT_MENU_ITEMS.save(CommentMenuItems.join(hidden));
            row.setSummary(commentMenuItemsSummary(Settings.HIDDEN_COMMENT_MENU_ITEMS.savedValue()));
        });
        AlertDialog dialog = show(builder.setNeutralButton(L10n.t("Show all"), null)
                .setPositiveButton(L10n.t("OK"), null));
        if (dialog == null) return;
        // A click listener of its own, so Show all ticks every item without closing the list.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(tapped -> {
            if (!allowMutation(row, true)) return;
            hidden.clear();
            Settings.HIDDEN_COMMENT_MENU_ITEMS.save("");
            row.setSummary(commentMenuItemsSummary(""));
            for (int i = 0; i < names.size(); i++) dialog.getListView().setItemChecked(i, true);
        });
    }

    /** The row under Feed, below Ask before a like, that opens the list of items to keep when you hold a grid post (#603). */
    Row peekItemsRow(Context context) {
        Row row = new Row(context);
        row.setKey(Settings.HIDDEN_PEEK_ITEMS.key);
        row.setPersistent(false);
        row.setTitle(L10n.t("Items when you hold a grid post"));
        row.setSummary(peekItemsSummary(Settings.HIDDEN_PEEK_ITEMS.savedValue()));
        row.setOnPreferenceClickListener(tapped -> {
            pickPeekItems(row);
            return true;
        });
        return row;
    }

    /** What the items left out in [saved] do, for the row's summary. */
    static String peekItemsSummary(String saved) {
        Set<String> hidden = PeekItems.parse(saved);
        List<String> labels = new ArrayList<>();
        for (String name : PeekItems.OFFERED) {
            if (hidden.contains(name)) labels.add(L10n.isolate(peekItemLabel(name)));
        }
        if (labels.isEmpty()) {
            return L10n.t("Every item shows. Untick the ones you don't want under a post you hold in a grid.");
        }
        String left = String.join(", ", labels);
        return L10n.f("Left off when you hold a grid post: %1$s.", left);
    }

    /** What the list calls the item the setting names [name]. */
    static String peekItemLabel(String name) {
        switch (name) {
            case "LIKE":
                return L10n.t("Like");
            case "SHARE":
                return L10n.t("Share");
            default:
                return L10n.t("Report");
        }
    }

    /**
     * Each item the menu under a held grid post can leave out, ticked while it shows. A change saves at
     * once and shows the next time you hold a post.
     */
    void pickPeekItems(Row row) {
        Context context = getActivity();
        if (context == null) return;
        Set<String> hidden = new LinkedHashSet<>(PeekItems.parse(Settings.HIDDEN_PEEK_ITEMS.savedValue()));
        List<String> names = PeekItems.OFFERED;
        CharSequence[] labels = new CharSequence[names.size()];
        boolean[] shown = new boolean[names.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = peekItemLabel(names.get(i));
            shown[i] = !hidden.contains(names.get(i));
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Items when you hold a grid post"));
        builder.setMultiChoiceItems(labels, shown, (dialog, which, on) -> {
            if (!allowMutation(row, true)) {
                setChecked((AlertDialog) dialog, which, !hidden.contains(names.get(which)));
                return;
            }
            if (on) hidden.remove(names.get(which));
            else hidden.add(names.get(which));
            Settings.HIDDEN_PEEK_ITEMS.save(PeekItems.join(hidden));
            row.setSummary(peekItemsSummary(Settings.HIDDEN_PEEK_ITEMS.savedValue()));
        });
        AlertDialog dialog = show(builder.setNeutralButton(L10n.t("Show all"), null)
                .setPositiveButton(L10n.t("OK"), null));
        if (dialog == null) return;
        // A click listener of its own, so Show all ticks every item without closing the list.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(tapped -> {
            if (!allowMutation(row, true)) return;
            hidden.clear();
            Settings.HIDDEN_PEEK_ITEMS.save("");
            row.setSummary(peekItemsSummary(""));
            for (int i = 0; i < names.size(); i++) dialog.getListView().setItemChecked(i, true);
        });
    }

    /** The row under Feed, below the items, that opens the list to put the three-dot menus' items in your order (#1016). */
    Row menuOrderRow(Context context) {
        Row row = new Row(context);
        row.setKey(Settings.MENU_ORDER.key);
        row.setPersistent(false);
        row.setTitle(L10n.t("Menu order"));
        row.setSummary(menuOrderSummary(Settings.MENU_ORDER.savedValue()));
        row.setOnPreferenceClickListener(tapped -> {
            pickMenuOrder(row);
            return true;
        });
        return row;
    }

    /** What the order in [saved] puts first in each menu, for the row's summary. */
    static String menuOrderSummary(String saved) {
        String posts = menuOrderLabels(MenuItems.postOrder(saved));
        String stories = menuOrderLabels(MenuItems.storyOrder(saved));
        if (posts.isEmpty() && stories.isEmpty()) {
            return L10n.t("Put the items of the three-dot menus in your own order. Right now every menu keeps Instagram's order.");
        }
        List<String> parts = new ArrayList<>();
        if (!posts.isEmpty()) parts.add(L10n.f("Posts and reels start with %1$s.", posts));
        if (!stories.isEmpty()) parts.add(L10n.f("Stories start with %1$s.", stories));
        return String.join(" ", parts);
    }

    /** [names], items of the three-dot menus, as the list calls them, one after the other. */
    private static String menuOrderLabels(List<String> names) {
        List<String> labels = new ArrayList<>();
        for (String name : names) labels.add(L10n.isolate(menuItemLabel(name)));
        return String.join(", ", labels);
    }

    /**
     * Moves [name] in [chosen], the items one part of Menu order puts first, and answers whether it
     * moved. Up on an item not put first yet adds it after the others; down on the last one sends it
     * back to Instagram's order. The first can't go up, nor an item not put first go down.
     */
    static boolean moveMenuItem(List<String> chosen, String name, boolean up) {
        int at = chosen.indexOf(name);
        if (up) {
            if (at == 0) return false;
            if (at < 0) chosen.add(name);
            else java.util.Collections.swap(chosen, at, at - 1);
            return true;
        }
        if (at < 0) return false;
        if (at == chosen.size() - 1) chosen.remove(at);
        else java.util.Collections.swap(chosen, at, at + 1);
        return true;
    }

    /** One part of Menu order's list as it shows: [chosen] first, then the rest of [offered] in its order. */
    static List<String> menuOrderShown(List<String> chosen, List<String> offered) {
        List<String> shown = new ArrayList<>(chosen);
        for (String name : offered) {
            if (!shown.contains(name)) shown.add(name);
        }
        return shown;
    }

    /**
     * Menu order's list (#1016): a part for posts and reels and one for stories, each with the items
     * put first at the top, in their order, and the rest under them, which keep Instagram's order.
     * Up and down beside an item save at once and show the next time a menu opens. Reset puts every
     * menu back in Instagram's order without closing the list.
     */
    void pickMenuOrder(Row row) {
        Context context = getActivity();
        if (context == null) return;
        String saved = Settings.MENU_ORDER.savedValue();
        List<String> posts = new ArrayList<>(MenuItems.postOrder(saved));
        List<String> stories = new ArrayList<>(MenuItems.storyOrder(saved));
        int inset = Math.round(20 * context.getResources().getDisplayMetrics().density);
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setLayoutDirection(L10n.rightToLeft(context) ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        list.setPaddingRelative(inset, inset / 2, inset / 2, inset / 2);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(list);
        fillMenuOrder(list, row, posts, stories);
        AlertDialog dialog = show(new AlertDialog.Builder(context)
                .setTitle(L10n.t("Menu order"))
                .setView(scroll)
                .setNeutralButton(L10n.t("Reset"), null)
                .setPositiveButton(L10n.t("OK"), null));
        if (dialog == null) return;
        // A click listener of its own, so Reset puts every menu back without closing the list.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(tapped -> {
            if (!allowMutation(row, true)) return;
            posts.clear();
            stories.clear();
            Settings.MENU_ORDER.save("");
            row.setSummary(menuOrderSummary(""));
            fillMenuOrder(list, row, posts, stories);
        });
    }

    /** Fills [list] afresh with Menu order's two parts, [posts] and [stories] the items each puts first. */
    private static void fillMenuOrder(LinearLayout list, Row row, List<String> posts, List<String> stories) {
        list.removeAllViews();
        TextView intro = new TextView(list.getContext());
        intro.setText(L10n.t("Move an item up to put it first. The items you haven't moved keep Instagram's order after them."));
        intro.setTextSize(14);
        intro.setTextColor(ScreenColors.current().summary);
        list.addView(intro);
        addMenuOrderPart(list, row, false, posts, stories);
        addMenuOrderPart(list, row, true, posts, stories);
    }

    /** The heading of one part of Menu order's list and a line for each of its items, with up and down. */
    private static void addMenuOrderPart(LinearLayout list, Row row, boolean storyPart, List<String> posts, List<String> stories) {
        Context context = list.getContext();
        ScreenColors colors = ScreenColors.current();
        float density = context.getResources().getDisplayMetrics().density;
        List<String> chosen = storyPart ? stories : posts;
        List<String> shown = menuOrderShown(chosen, storyPart ? MenuItems.STORY_ORDER : MenuItems.POST_ORDER);
        TextView heading = new TextView(context);
        heading.setText(storyPart ? L10n.t("Stories") : L10n.t("Posts and reels"));
        heading.setTextSize(14);
        heading.setTypeface(heading.getTypeface(), android.graphics.Typeface.BOLD);
        heading.setTextColor(colors.accent);
        heading.setPaddingRelative(0, Math.round(16 * density), 0, Math.round(4 * density));
        heading.setAccessibilityHeading(true);
        list.addView(heading);
        int side = Math.round(48 * density);
        for (int i = 0; i < shown.size(); i++) {
            String name = shown.get(i);
            boolean placed = i < chosen.size();
            if (i == chosen.size() && i > 0) {
                TextView rest = new TextView(context);
                rest.setText(L10n.t("Then in Instagram's order"));
                rest.setTextSize(13);
                rest.setTextColor(colors.summary);
                rest.setPaddingRelative(0, Math.round(8 * density), 0, Math.round(4 * density));
                list.addView(rest);
            }
            LinearLayout item = new LinearLayout(context);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(android.view.Gravity.CENTER_VERTICAL);
            item.setMinimumHeight(Math.round(52 * density));
            TextView label = new TextView(context);
            label.setText(menuItemLabel(name));
            label.setTextSize(16);
            label.setTextColor(colors.title);
            item.addView(label, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            item.addView(menuOrderButton(list, row, posts, stories, storyPart, name, true, !placed || i > 0),
                    new LinearLayout.LayoutParams(side, side));
            item.addView(menuOrderButton(list, row, posts, stories, storyPart, name, false, placed),
                    new LinearLayout.LayoutParams(side, side));
            list.addView(item);
        }
    }

    /** Up or down beside [name] in Menu order's list, which moves it and saves at once. */
    private static ImageView menuOrderButton(LinearLayout list, Row row, List<String> posts, List<String> stories,
            boolean storyPart, String name, boolean up, boolean enabled) {
        Context context = list.getContext();
        ImageView button = new ImageView(context);
        // The settings' back arrow turned to point up or down. It's mirrored right to left, so there it turns the other way.
        button.setImageDrawable(SettingsIcons.icon(context, SettingsIcons.BACK, ScreenColors.current().accent));
        button.setRotation(up != (list.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) ? 90 : -90);
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int inset = Math.round(12 * context.getResources().getDisplayMetrics().density);
        button.setPadding(inset, inset, inset, inset);
        String label = menuItemLabel(name);
        String said = up ? L10n.f("Move %1$s up", label) : L10n.f("Move %1$s down", label);
        button.setContentDescription(said);
        button.setTag(menuOrderTag(storyPart, name, up));
        button.setEnabled(enabled);
        TypedValue ripple = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
                && ripple.resourceId != 0) {
            button.setBackgroundResource(ripple.resourceId);
        }
        button.setOnClickListener(tapped -> moveInMenuOrder(list, row, posts, stories, storyPart, name, up));
        return button;
    }

    private static String menuOrderTag(boolean storyPart, String name, boolean up) {
        return (storyPart ? MenuItems.STORY_MARK : "") + name + (up ? "+up" : "+down");
    }

    /**
     * Moves [name] in its part of Menu order's list, saves the order and builds the list again. A
     * screen reader's focus goes to the moved item's button that can still be pressed, and it hears
     * where the item landed.
     */
    private static void moveInMenuOrder(LinearLayout list, Row row, List<String> posts, List<String> stories,
            boolean storyPart, String name, boolean up) {
        List<String> chosen = storyPart ? stories : posts;
        if (!allowMutation(row, true) || !moveMenuItem(chosen, name, up)) return;
        Settings.MENU_ORDER.save(MenuItems.joinOrder(posts, stories));
        row.setSummary(menuOrderSummary(Settings.MENU_ORDER.savedValue()));
        fillMenuOrder(list, row, posts, stories);
        List<String> shown = menuOrderShown(chosen, storyPart ? MenuItems.STORY_ORDER : MenuItems.POST_ORDER);
        View again = list.findViewWithTag(menuOrderTag(storyPart, name, up));
        if (again == null || !again.isEnabled()) again = list.findViewWithTag(menuOrderTag(storyPart, name, !up));
        if (again != null) again.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        list.announceForAccessibility(L10n.f("%1$s is now %2$d of %3$d", menuItemLabel(name), shown.indexOf(name) + 1, shown.size()));
    }

    /** The row under Profiles that opens the list of tabs to show on your own profile (#296). */
    Row ownProfileTabsRow(Context context) {
        return profileTabsRow(context, true);
    }

    /** The row under Profiles that opens the list of tabs to show on other people's profiles (#254, #296). */
    Row otherProfileTabsRow(Context context) {
        return profileTabsRow(context, false);
    }

    private Row profileTabsRow(Context context, boolean own) {
        Row row = new Row(context);
        row.setKey(own ? Settings.HIDDEN_OWN_PROFILE_TABS.key : Settings.HIDDEN_PROFILE_TABS.key);
        row.setPersistent(false);
        row.setTitle(profileTabsTitle(own));
        row.setSummary(profileTabsSummary(own, savedProfileTabs(own)));
        row.setOnPreferenceClickListener(tapped -> {
            pickProfileTabs(row, own);
            return true;
        });
        return row;
    }

    /** The row's and the list's title, for your own profile when [own], else other people's. */
    static String profileTabsTitle(boolean own) {
        return own ? L10n.t("Tabs on your profile") : L10n.t("Tabs on other profiles");
    }

    /** What the user picked to leave off your own profile when [own], else off other people's. */
    static String savedProfileTabs(boolean own) {
        return own ? ProfileTabs.savedForOwn() : Settings.HIDDEN_PROFILE_TABS.savedValue();
    }

    /** What the tabs left off in [saved] do, for the row's summary, on your own profile when [own]. */
    static String profileTabsSummary(boolean own, String saved) {
        Set<String> hidden = ProfileTabs.parse(saved);
        if (hidden.isEmpty()) {
            return own
                    ? L10n.t("Every tab shows on your profile. Untick the ones you don't want. The grid of posts always stays.")
                    : L10n.t("Every tab shows on other people's profiles. Untick the ones you don't want. The grid of posts always stays.");
        }
        List<String> labels = new ArrayList<>();
        for (String key : ProfileTabs.OFFERED) {
            if (hidden.contains(key)) labels.add(L10n.isolate(profileTabLabel(key)));
        }
        String left = String.join(", ", labels);
        return own
                ? L10n.f("Left off your profile: %1$s. The grid of posts stays.", left)
                : L10n.f("Left off other profiles: %1$s. The grid of posts stays.", left);
    }

    /** What the profile tabs list calls the tab Instagram keys [key]. */
    static String profileTabLabel(String key) {
        switch (key) {
            case "profile_fan_club_grid":
                return L10n.t("Subscriptions");
            case "profile_clips":
                return L10n.t("Reels");
            case "profile_reposts":
                return L10n.t("Reposts");
            default:
                return L10n.t("Tagged");
        }
    }

    /**
     * Each tab Instagram can show on a profile, ticked while it shows, for your own profile when
     * [own], else other people's. A change saves at once and shows the next time a profile opens.
     * The grid of posts isn't listed, since it's what stays.
     */
    void pickProfileTabs(Row row, boolean own) {
        Context context = getActivity();
        if (context == null) return;
        Set<String> hidden = new LinkedHashSet<>(ProfileTabs.parse(savedProfileTabs(own)));
        List<String> keys = ProfileTabs.OFFERED;
        CharSequence[] names = new CharSequence[keys.size()];
        boolean[] checked = new boolean[keys.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = profileTabLabel(keys.get(i));
            checked[i] = !hidden.contains(keys.get(i));
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(profileTabsTitle(own));
        builder.setMultiChoiceItems(names, checked, (dialog, which, on) -> {
            if (!allowMutation(row, true)) {
                setChecked((AlertDialog) dialog, which, !hidden.contains(keys.get(which)));
                return;
            }
            if (on) hidden.remove(keys.get(which));
            else hidden.add(keys.get(which));
            if (own) ProfileTabs.saveOwn(hidden);
            else ProfileTabs.saveOthers(hidden);
            row.setSummary(profileTabsSummary(own, savedProfileTabs(own)));
        });
        show(builder.setPositiveButton(L10n.t("OK"), null));
    }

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
     * Each ghost switch with a check on the ones Ghost mode turns. A change saves at once, and the
     * Ghost mode row, the Home button and the inbox long press all follow it. The last check can't
     * come off, since Ghost mode would have nothing to turn.
     */
    void pickGhostMode() {
        Context context = getActivity();
        List<BooleanSetting> switches = ghostSwitches;
        if (context == null || switches.isEmpty()) return;
        Set<String> picked = new LinkedHashSet<>();
        for (BooleanSetting setting : GhostMode.picked(switches)) picked.add(setting.key);
        CharSequence[] names = new CharSequence[switches.size()];
        boolean[] checked = new boolean[switches.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = ghostName(switches.get(i));
            checked[i] = picked.contains(switches.get(i).key);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Switches Ghost mode turns"));
        builder.setMultiChoiceItems(names, checked, (dialog, which, on) -> {
            String key = switches.get(which).key;
            if (!allowMutation()) {
                setChecked((AlertDialog) dialog, which, picked.contains(key));
                return;
            }
            if (!on && picked.size() == 1 && picked.contains(key)) {
                checked[which] = true;
                setChecked((AlertDialog) dialog, which, true);
                Utils.showToastShort(L10n.t("Ghost mode needs at least one switch to turn."));
                return;
            }
            if (on) picked.add(key);
            else picked.remove(key);
            GhostMode.pick(switches, picked);
            showGhostMode();
        });
        show(builder.setPositiveButton(L10n.t("OK"), null));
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

    void pickConfiguration(boolean importing) {
        if (documentRequest != 0 || changingConfiguration || ExportStatus.CONFIGURATION.active()) return;
        if (importing && SettingsLock.locked()) {
            sayLocked();
            return;
        }
        if (documentSequence == Integer.MAX_VALUE) {
            Utils.showToastLong(L10n.t("Couldn't start that. Try again."));
            return;
        }
        if (!importing) {
            configurationExportToken = ExportStatus.CONFIGURATION.begin(L10n.t("Choose a file for the settings export."), true);
            if (configurationExportToken == null) return;
        }
        documentRequest = importing ? IMPORT_CONFIGURATION : EXPORT_CONFIGURATION;
        documentCode = ++documentSequence;
        showConfiguration();
        // A settings file that came through a chat or a download often carries some other type, or none,
        // and a picker filtered to JSON greys it out. Import takes any file; the reader refuses one that
        // isn't a settings file. Export still names the file's type, so it's saved as JSON.
        Intent picker = new Intent(importing ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(importing ? "*/*" : "application/json");
        if (!importing) picker.putExtra(Intent.EXTRA_TITLE,
                ConfigurationBackup.fileName(new Date(), Settings.DATE_SETTINGS_EXPORT.savedValue()));
        try {
            startActivityForResult(picker, documentCode);
        } catch (ActivityNotFoundException | SecurityException failure) {
            documentRequest = 0;
            documentCode = 0;
            fontRequestRevision = -1;
            if (!importing) ExportStatus.CONFIGURATION.finish(configurationExportToken,
                    L10n.t("There's no file picker. Your settings haven't changed."));
            showConfiguration();
            Utils.showToastLong(L10n.t("There's no file picker. Your settings haven't changed."));
        }
    }

    @Override
    public void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != documentCode) return;
        int request = documentRequest;
        if (isFontRequest(request)) {
            long revision = fontRequestRevision;
            documentRequest = 0;
            documentCode = 0;
            fontRequestRevision = -1;
            showConfiguration();
            if (result == Activity.RESULT_OK) keepPickedFont(request, data == null ? null : data.getData(), revision);
            return;
        }
        if (request == PICK_ICON_PICTURE) {
            documentRequest = 0;
            documentCode = 0;
            showConfiguration();
            if (result == Activity.RESULT_OK) CustomIcon.edit(getActivity(), data == null ? null : data.getData());
            return;
        }
        if (request == PICK_HEADER_PICTURE) {
            documentRequest = 0;
            documentCode = 0;
            // Canceled: nothing to do and nothing to say.
            if (result == Activity.RESULT_OK) keepHeaderPicture(data == null ? null : data.getData());
            return;
        }
        if (request == PICK_LIKE_PICTURE) {
            documentRequest = 0;
            documentCode = 0;
            // Canceled: nothing to do and nothing to say.
            if (result == Activity.RESULT_OK) keepLikePicture(data == null ? null : data.getData());
            return;
        }
        if (request == PICK_CHAT_BACKGROUND) {
            documentRequest = 0;
            documentCode = 0;
            ChatLocks.Chat chat = pickingChat;
            String account = pickingAccount;
            pickingChat = null;
            pickingAccount = null;
            // Canceled: nothing to do and nothing to say.
            if (result == Activity.RESULT_OK) keepChatBackground(data == null ? null : data.getData(), chat, account);
            return;
        }
        if (request == PICK_SETTINGS_LOGO) {
            documentRequest = 0;
            documentCode = 0;
            // Canceled: the logo stays as it was, with nothing to say.
            if (result == Activity.RESULT_OK) keepSettingsLogo(data == null ? null : data.getData());
            return;
        }
        StringSetting folderPlace = folderPlace(request);
        if (folderPlace != null) {
            documentRequest = 0;
            documentCode = 0;
            if (result == Activity.RESULT_OK) keepSaveFolder(data == null ? null : data.getData(), folderPlace);
            showConfiguration();
            return;
        }
        if (request != EXPORT_CONFIGURATION && request != IMPORT_CONFIGURATION) return;
        documentRequest = 0;
        documentCode = 0;
        if (request == EXPORT_CONFIGURATION) {
            ExportStatus.State current = ExportStatus.CONFIGURATION.state();
            if (current == null || !current.active || !current.choosing || !current.token.equals(configurationExportToken)) {
                showConfiguration();
                return;
            }
        }
        if (result != Activity.RESULT_OK) {
            if (request == EXPORT_CONFIGURATION) ExportStatus.CONFIGURATION.finish(
                    configurationExportToken, L10n.t("Settings export canceled."));
            showConfiguration();
            return;
        }
        Uri uri = data == null ? null : data.getData();
        if (uri == null || !"content".equals(uri.getScheme())) {
            if (request == EXPORT_CONFIGURATION) ExportStatus.CONFIGURATION.finish(configurationExportToken,
                    L10n.t("Couldn't use that file. Your settings haven't changed."));
            Utils.showToastLong(L10n.t("Couldn't use that file. Your settings haven't changed."));
            showConfiguration();
            return;
        }
        if (request == IMPORT_CONFIGURATION) changeConfiguration(uri, 0);
        else exportConfiguration(uri);
    }

    /**
     * Opens Android's file picker for a font file, for [request]: the Font row's or Your story fonts'.
     * Nothing changes until a file is picked and loads as a font.
     */
    private void pickFont(int request) {
        if (documentRequest != 0 || changingConfiguration || ExportStatus.CONFIGURATION.active() || Fonts.importActive()) return;
        if (!allowMutation()) return;
        if (documentSequence == Integer.MAX_VALUE) {
            Utils.showToastLong(L10n.t("Couldn't start that. Try again."));
            return;
        }
        fontRequestRevision = fontSetting(request).savedRevision();
        documentRequest = request;
        documentCode = ++documentSequence;
        showConfiguration();
        // Few file providers give .ttf and .otf a type, so the file itself is checked instead.
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try {
            startActivityForResult(picker, documentCode);
        } catch (ActivityNotFoundException | SecurityException failure) {
            documentRequest = 0;
            documentCode = 0;
            fontRequestRevision = -1;
            showConfiguration();
            Utils.showToastLong(L10n.t("There's no file picker. Your settings haven't changed."));
        }
    }

    /** Choose a folder (#333): Android's folder picker, starting in the folder picked before. */
    Row saveTreeRow(Context context) {
        Row row = new Row(context);
        row.setKey(Settings.SAVE_TREE.key);
        row.setPersistent(false);
        row.actsAtOnce = true;
        row.setTitle(L10n.t("Choose a folder"));
        row.setOnPreferenceClickListener(p -> {
            pickSaveFolder(PICK_SAVE_FOLDER, Settings.SAVE_TREE);
            return true;
        });
        saveTree = row;
        return row;
    }

    /** Choose a folder, for media saved from comments alone (#959). */
    Row commentTreeRow(Context context) {
        Row row = new Row(context);
        row.setKey(Settings.COMMENT_SAVE_TREE.key);
        row.setPersistent(false);
        row.actsAtOnce = true;
        row.setTitle(L10n.t("Choose a comment media folder"));
        row.setOnPreferenceClickListener(p -> {
            pickSaveFolder(PICK_COMMENT_FOLDER, Settings.COMMENT_SAVE_TREE);
            return true;
        });
        commentTree = row;
        return row;
    }

    /** Forgets the folder picked for comment media, there only while one is picked. */
    Row commentsWithSavesRow(Context context) {
        Row row = new Row(context);
        row.setKey(COMMENTS_WITH_SAVES);
        row.setPersistent(false);
        row.actsAtOnce = true;
        row.setTitle(L10n.t("Stop using that folder for comments"));
        row.setSummary(L10n.t("Comment media goes with your other saves again."));
        row.setOnPreferenceClickListener(p -> {
            if (!allowMutation() || !SaveTree.picked(Settings.COMMENT_SAVE_TREE)) return true;
            SaveTree.forget(p.getContext(), Settings.COMMENT_SAVE_TREE);
            showConfiguration();
            Utils.showToastShort(L10n.t("Comment media goes with your other saves again."));
            return true;
        });
        commentsWithSaves = row;
        return row;
    }

    static final String COMMENTS_WITH_SAVES = "hushgram_comments_with_saves";

    /** The rows that stop using a chat folder (#1264), one per kind. */
    static final String CHAT_PHOTOS_BACK = "hushgram_chat_photos_back";
    static final String CHAT_VIDEOS_BACK = "hushgram_chat_videos_back";
    static final String CHAT_VOICE_BACK = "hushgram_chat_voice_back";

    /** Choose a folder for one kind of save from a chat, [place]: its photos, its videos or voice messages (#1264). */
    Row chatTreeRow(Context context, StringSetting place) {
        Row row = new Row(context);
        row.setKey(place.key);
        row.setPersistent(false);
        row.actsAtOnce = true;
        row.setTitle(place == Settings.CHAT_PHOTO_SAVE_TREE ? L10n.t("Choose a chat photos folder")
                : place == Settings.CHAT_VIDEO_SAVE_TREE ? L10n.t("Choose a chat videos folder")
                : L10n.t("Choose a voice messages folder"));
        int request = place == Settings.CHAT_PHOTO_SAVE_TREE ? PICK_CHAT_PHOTO_FOLDER
                : place == Settings.CHAT_VIDEO_SAVE_TREE ? PICK_CHAT_VIDEO_FOLDER : PICK_CHAT_VOICE_FOLDER;
        row.setOnPreferenceClickListener(p -> {
            pickSaveFolder(request, place);
            return true;
        });
        chatTrees.computeIfAbsent(place, kind -> new Row[2])[0] = row;
        return row;
    }

    /** Forgets the folder picked for [place], there only while one is picked. */
    Row chatBackRow(Context context, StringSetting place) {
        Row row = new Row(context);
        row.setKey(place == Settings.CHAT_PHOTO_SAVE_TREE ? CHAT_PHOTOS_BACK
                : place == Settings.CHAT_VIDEO_SAVE_TREE ? CHAT_VIDEOS_BACK : CHAT_VOICE_BACK);
        row.setPersistent(false);
        row.actsAtOnce = true;
        row.setTitle(place == Settings.CHAT_PHOTO_SAVE_TREE ? L10n.t("Stop using that folder for chat photos")
                : place == Settings.CHAT_VIDEO_SAVE_TREE ? L10n.t("Stop using that folder for chat videos")
                : L10n.t("Stop using that folder for voice messages"));
        row.setSummary(place == Settings.CHAT_PHOTO_SAVE_TREE ? L10n.t("Chat photos go where they used to.")
                : place == Settings.CHAT_VIDEO_SAVE_TREE ? L10n.t("Chat videos go where they used to.")
                : L10n.t("Voice messages go where they used to."));
        row.setOnPreferenceClickListener(p -> {
            if (!allowMutation() || !SaveTree.picked(place)) return true;
            SaveTree.forget(p.getContext(), place);
            showConfiguration();
            Utils.showToastShort(place == Settings.CHAT_PHOTO_SAVE_TREE ? L10n.t("Chat photos go where they used to.")
                    : place == Settings.CHAT_VIDEO_SAVE_TREE ? L10n.t("Chat videos go where they used to.")
                    : L10n.t("Voice messages go where they used to."));
            return true;
        });
        chatTrees.computeIfAbsent(place, kind -> new Row[2])[1] = row;
        return row;
    }

    /** The folder setting a folder picker's [request] is for, or null for another picker's. */
    @Nullable
    private static StringSetting folderPlace(int request) {
        switch (request) {
            case PICK_SAVE_FOLDER: return Settings.SAVE_TREE;
            case PICK_COMMENT_FOLDER: return Settings.COMMENT_SAVE_TREE;
            case PICK_CHAT_PHOTO_FOLDER: return Settings.CHAT_PHOTO_SAVE_TREE;
            case PICK_CHAT_VIDEO_FOLDER: return Settings.CHAT_VIDEO_SAVE_TREE;
            case PICK_CHAT_VOICE_FOLDER: return Settings.CHAT_VOICE_SAVE_TREE;
            default: return null;
        }
    }

    /** Use Movies and Pictures: forgets the picked folder, there only while one is picked. */
    Row galleryFoldersRow(Context context) {
        Row row = new Row(context);
        row.setKey(GALLERY_FOLDERS);
        row.setPersistent(false);
        row.actsAtOnce = true;
        row.setTitle(L10n.t("Use Movies and Pictures"));
        row.setSummary(L10n.t("Stop using the folder you picked. Saves go back to Movies and Pictures."));
        row.setOnPreferenceClickListener(p -> {
            if (!allowMutation() || !SaveTree.picked()) return true;
            SaveTree.forget(p.getContext());
            showConfiguration();
            Utils.showToastShort(L10n.t("Saves go to Movies and Pictures again."));
            return true;
        });
        galleryFolders = row;
        return row;
    }

    static final String GALLERY_FOLDERS = "hushgram_gallery_folders";

    /** The Custom app icon row (#442): Android's picture picker, then the framing dialog. */
    Row customIconRow(Context context) {
        Row row = new Row(context);
        row.setKey(CUSTOM_ICON_KEY);
        row.setPersistent(false);
        row.actsAtOnce = true;
        row.setTitle(L10n.t("Custom app icon"));
        row.setSummary(L10n.t("Pick a picture, frame it and add it to your home screen as a shortcut to Instagram."));
        row.setOnPreferenceClickListener(p -> {
            pickIconPicture();
            return true;
        });
        return row;
    }

    static final String CUSTOM_ICON_KEY = "hushgram_custom_icon";
    static final String HEADER_PICTURE_KEY = "hushgram_header_picture_row";
    static final String REMOVE_HEADER_PICTURE_KEY = "hushgram_remove_header_picture";

    /** The Home header picture row (#454): Android's picture picker, then a shrunk copy in Instagram's files. */
    Row headerPictureRow(Context context) {
        Row row = new Row(context);
        row.setKey(HEADER_PICTURE_KEY);
        row.setPersistent(false);
        row.actsAtOnce = true;
        row.setTitle(L10n.t("Home header picture"));
        row.setOnPreferenceClickListener(p -> {
            pickPicture(PICK_HEADER_PICTURE);
            return true;
        });
        headerPicture = row;
        return row;
    }

    /** Remove the header picture: forgets the picture, there only while one is picked. */
    Row removeHeaderPictureRow(Context context) {
        Row row = new Row(context);
        row.setKey(REMOVE_HEADER_PICTURE_KEY);
        row.setPersistent(false);
        row.actsAtOnce = true;
        row.setTitle(L10n.t("Remove the header picture"));
        row.setSummary(L10n.t("The top of Home goes back to your header text, or to Instagram's logo."));
        row.setOnPreferenceClickListener(p -> {
            if (!allowMutation()) return true;
            removeHeaderPicture(p.getContext().getApplicationContext());
            return true;
        });
        removeHeaderPicture = row;
        showHeaderPicture();
        return row;
    }

    /** What the two picture rows say and allow now, for a picked picture or none. */
    void showHeaderPicture() {
        Row choose = headerPicture;
        if (choose != null) {
            String name = Settings.HEADER_PICTURE.savedValue();
            choose.setSummary(name.isEmpty()
                    ? L10n.t("Pick a picture to show at the top of Home, in place of Instagram's logo or your text.")
                    : L10n.f("The top of Home shows %1$s. Tap to pick another.", L10n.isolate(name)));
        }
        if (removeHeaderPicture != null) removeHeaderPicture.setEnabled(!Settings.HEADER_PICTURE.savedValue().isEmpty());
    }

    /** Opens Android's file picker for a picture, for [request]: the Home header's or the settings logo's. */
    private void pickPicture(int request) {
        if (documentRequest != 0 || changingConfiguration || ExportStatus.CONFIGURATION.active() || Fonts.importActive()) return;
        if (!allowMutation()) return;
        if (documentSequence == Integer.MAX_VALUE) {
            Utils.showToastLong(L10n.t("Couldn't start that. Try again."));
            return;
        }
        documentRequest = request;
        documentCode = ++documentSequence;
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        // A chat background may be a short video too (#949).
        if (request == PICK_CHAT_BACKGROUND) {
            picker.setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
        }
        try {
            startActivityForResult(picker, documentCode);
        } catch (ActivityNotFoundException | SecurityException failure) {
            documentRequest = 0;
            documentCode = 0;
            Utils.showToastLong(L10n.t("There's no file picker. Your settings haven't changed."));
        }
    }

    /**
     * Copies the picked picture into Instagram's files off the main thread. The name is saved before
     * the copy moves in and put back if it can't, so the row and the copy never disagree.
     */
    private void keepHeaderPicture(@Nullable Uri uri) {
        Activity activity = getActivity();
        if (uri == null || activity == null) return;
        Context context = activity.getApplicationContext();
        Utils.runOnBackgroundThread(() -> {
            String said;
            try {
                String name = pictureName(context, uri);
                String before = Settings.HEADER_PICTURE.savedValue();
                HeaderPicture.copy(context.getContentResolver().openInputStream(uri), HeaderPicture.file(context),
                        new HeaderPicture.Choice() {
                            @Override
                            public boolean save() {
                                return Settings.HEADER_PICTURE.save(name);
                            }

                            @Override
                            public void undo() {
                                Settings.HEADER_PICTURE.save(before);
                            }
                        });
                said = L10n.t("Header picture set.");
            } catch (HeaderPicture.Refused refused) {
                Logger.printInfo(() -> "Header picture refused: " + refused.reason);
                said = headerPictureRefusal(refused.reason);
            } catch (Exception failure) {
                // The class only: a provider's message can carry the document's name or address.
                Logger.printInfo(() -> "Header picture unreadable: " + failure.getClass().getSimpleName());
                said = headerPictureRefusal(HeaderPicture.Refusal.UNREADABLE);
            }
            String result = said;
            Utils.runOnMainThread(() -> {
                showHeaderPicture();
                Utils.showToastShort(result);
            });
        });
    }

    /** Stops naming the picture, then takes its copy away, off the main thread. */
    private void removeHeaderPicture(Context context) {
        Utils.runOnBackgroundThread(() -> {
            boolean saved = Settings.HEADER_PICTURE.save("");
            if (saved) {
                HeaderPicture.forget();
                File copy = HeaderPicture.file(context);
                if (copy.exists() && !copy.delete()) Logger.printInfo(() -> "The header picture copy couldn't be removed");
            }
            Utils.runOnMainThread(() -> {
                showHeaderPicture();
                Utils.showToastShort(saved ? L10n.t("Header picture removed.") : L10n.t("Couldn't start that. Try again."));
            });
        });
    }

    static final String LIKE_PICTURE_KEY = "hushgram_like_picture_row";
    static final String REMOVE_LIKE_PICTURE_KEY = "hushgram_remove_like_picture";

    /**
     * The Heart picture row (#937): Android's picture picker, then the file kept as it came in
     * Instagram's files, so a GIF keeps its frames. It waits for Change the like animation, as the
     * animation's list does, and its summary says the picture wins over a picked animation.
     */
    Row likePictureRow(Context context) {
        Row row = new Row(context);
        row.setKey(LIKE_PICTURE_KEY);
        row.setPersistent(false);
        row.actsAtOnce = true;
        row.setTitle(L10n.t("Heart picture"));
        row.setOnPreferenceClickListener(p -> {
            pickPicture(PICK_LIKE_PICTURE);
            return true;
        });
        likePicture = row;
        return row;
    }

    /** Remove the heart picture: forgets the picture, there only while one is picked. */
    Row removeLikePictureRow(Context context) {
        Row row = new Row(context);
        row.setKey(REMOVE_LIKE_PICTURE_KEY);
        row.setPersistent(false);
        row.actsAtOnce = true;
        row.setTitle(L10n.t("Remove the heart picture"));
        row.setSummary(L10n.t("The heart goes back to the animation picked above, or to Instagram's own."));
        row.setOnPreferenceClickListener(p -> {
            if (!allowMutation()) return true;
            removeLikePicture(p.getContext().getApplicationContext());
            return true;
        });
        removeLikePicture = row;
        showLikePicture();
        return row;
    }

    /**
     * What the two heart picture rows say and allow now. Neither is keyed to a setting, so the
     * page's own availability pass leaves them to this, run with it.
     */
    void showLikePicture() {
        boolean available = Settings.LIKE_PICTURE.isAvailable();
        String name = Settings.LIKE_PICTURE.savedValue();
        Row choose = likePicture;
        if (choose != null) {
            choose.setEnabled(available);
            if (!available) {
                choose.setSummary(L10n.t("Turn on Change the like animation to use this choice."));
            } else if (name.isEmpty()) {
                choose.setSummary(L10n.t("Pick a picture or GIF from your phone to pop up in place of the heart when you double tap a post."));
            } else {
                choose.setSummary(L10n.f("%1$s pops up in place of the heart, even with an animation picked above. Tap to pick another.",
                        L10n.isolate(name)));
            }
        }
        if (removeLikePicture != null) removeLikePicture.setEnabled(available && !name.isEmpty());
    }

    /**
     * Copies the picked picture into Instagram's files off the main thread. The name is saved before
     * the copy moves in and put back if it can't, so the row and the copy never disagree.
     */
    private void keepLikePicture(@Nullable Uri uri) {
        Activity activity = getActivity();
        if (uri == null || activity == null) return;
        Context context = activity.getApplicationContext();
        Utils.runOnBackgroundThread(() -> {
            String said;
            try {
                String name = pictureName(context, uri);
                String before = Settings.LIKE_PICTURE.savedValue();
                LikePicture.copy(context.getContentResolver().openInputStream(uri), LikePicture.file(context),
                        new HeaderPicture.Choice() {
                            @Override
                            public boolean save() {
                                return Settings.LIKE_PICTURE.save(name);
                            }

                            @Override
                            public void undo() {
                                Settings.LIKE_PICTURE.save(before);
                            }
                        });
                said = L10n.t("Heart picture set.");
            } catch (HeaderPicture.Refused refused) {
                Logger.printInfo(() -> "Heart picture refused: " + refused.reason);
                said = likePictureRefusal(refused.reason);
            } catch (Exception failure) {
                // The class only: a provider's message can carry the document's name or address.
                Logger.printInfo(() -> "Heart picture unreadable: " + failure.getClass().getSimpleName());
                said = likePictureRefusal(HeaderPicture.Refusal.UNREADABLE);
            }
            String result = said;
            Utils.runOnMainThread(() -> {
                showLikePicture();
                Utils.showToastShort(result);
            });
        });
    }

    /** Stops naming the picture, then takes its copy away, off the main thread. */
    private void removeLikePicture(Context context) {
        Utils.runOnBackgroundThread(() -> {
            boolean saved = Settings.LIKE_PICTURE.save("");
            if (saved) {
                LikePicture.changed();
                File copy = LikePicture.file(context);
                if (copy.exists() && !copy.delete()) Logger.printInfo(() -> "The heart picture copy couldn't be removed");
            }
            Utils.runOnMainThread(() -> {
                showLikePicture();
                Utils.showToastShort(saved ? L10n.t("Heart picture removed.") : L10n.t("Couldn't start that. Try again."));
            });
        });
    }

    /** One short sentence per refusal, each fitting a toast: the header picture's, with the heart picture's own limit. */
    static String likePictureRefusal(HeaderPicture.Refusal reason) {
        if (reason == HeaderPicture.Refusal.TOO_LARGE) return L10n.f("That picture is over %1$d MB.", LikePicture.MAX_MEGABYTES);
        return headerPictureRefusal(reason);
    }

    static final String CHAT_BACKGROUND_KEY = "hushgram_chat_background_row";
    static final String CHAT_BACKGROUND_HERE_KEY = "hushgram_chat_background_here_row";
    static final String REMOVE_CHAT_BACKGROUND_KEY = "hushgram_remove_chat_background";

    /**
     * The picture behind every chat (#949): Android's file picker for a picture or a short video, then the file
     * kept as it came in Instagram's files, so a GIF keeps its frames. It waits for Chat background, as its
     * other rows do.
     */
    Row chatBackgroundRow(Context context) {
        Row row = new Row(context);
        row.setKey(CHAT_BACKGROUND_KEY);
        row.setPersistent(false);
        row.actsAtOnce = true;
        row.setTitle(L10n.t("Picture for every chat"));
        row.setOnPreferenceClickListener(p -> {
            pickingChat = null;
            pickingAccount = null;
            pickPicture(PICK_CHAT_BACKGROUND);
            return true;
        });
        chatBackground = row;
        return row;
    }

    /**
     * The picture for one chat: the chat you opened last on the account in front, as Locked chats offers
     * it. Its picture shows there in place of the one for every chat.
     */
    Row chatBackgroundHereRow(Context context) {
        Row row = new Row(context);
        row.setKey(CHAT_BACKGROUND_HERE_KEY);
        row.setPersistent(false);
        row.actsAtOnce = true;
        row.setTitle(L10n.t("Picture for the chat you opened last"));
        row.setOnPreferenceClickListener(p -> {
            String account = ChatAccounts.active();
            ChatLocks.Chat chat = ChatBackground.lastChat(account);
            if (chat == null) return true;
            pickingChat = chat;
            pickingAccount = account;
            pickPicture(PICK_CHAT_BACKGROUND);
            return true;
        });
        chatBackgroundHere = row;
        return row;
    }

    /** Takes a chat background off: a list of them, and a tap takes that one off at once. */
    Row removeChatBackgroundRow(Context context) {
        Row row = new Row(context);
        row.setKey(REMOVE_CHAT_BACKGROUND_KEY);
        row.setPersistent(false);
        row.setTitle(L10n.t("Remove a chat background"));
        row.setSummary(L10n.t("Pick the one to take off. A chat with its own picture goes back to the one for every chat."));
        row.setOnPreferenceClickListener(p -> {
            showChatBackgrounds();
            return true;
        });
        removeChatBackground = row;
        showChatBackground();
        return row;
    }

    /**
     * What the chat background rows say and allow now. None is keyed to a setting, so the page's own
     * availability pass leaves them to this, run with it.
     */
    void showChatBackground() {
        boolean available = Settings.CHAT_BACKGROUND_PICTURE.isAvailable();
        String name = Settings.CHAT_BACKGROUND_PICTURE.savedValue();
        String waits = L10n.t("Turn on Chat background to use this choice.");
        Row every = chatBackground;
        if (every != null) {
            every.setEnabled(available);
            if (!available) {
                every.setSummary(waits);
            } else if (name.isEmpty()) {
                every.setSummary(L10n.t("Pick a picture, GIF or short video from your phone to show behind the messages in every chat."));
            } else {
                every.setSummary(L10n.f("%1$s shows behind the messages in every chat. Tap to pick another.",
                        L10n.isolate(name)));
            }
        }
        String account = ChatAccounts.active();
        Row here = chatBackgroundHere;
        if (here != null) {
            ChatLocks.Chat last = ChatBackground.lastChat(account);
            here.setEnabled(available && last != null);
            if (!available) {
                here.setSummary(waits);
            } else if (last == null) {
                here.setSummary(L10n.t("Open a chat in Instagram, then come back here to give it a picture of its own."));
            } else if (ChatBackground.hasOwn(account, last.id)) {
                here.setSummary(L10n.f("%1$s has a picture of its own. Tap to pick another.", L10n.isolate(last.name)));
            } else {
                here.setSummary(L10n.f("Pick a picture, GIF or short video just for %1$s. It shows there in place of the one for every chat.",
                        L10n.isolate(last.name)));
            }
        }
        if (removeChatBackground != null) {
            removeChatBackground.setEnabled(available && (!name.isEmpty() || !ChatBackground.chats(account).isEmpty()));
        }
    }

    /**
     * Copies the picked picture or video into Instagram's files off the main thread, for every chat or for
     * [chat] of [account]. Its first bytes say which it is. The name is saved before the copy moves in and
     * put back if it can't, so the rows and the copy never disagree.
     */
    private void keepChatBackground(@Nullable Uri uri, @Nullable ChatLocks.Chat chat, @Nullable String account) {
        Activity activity = getActivity();
        if (uri == null || activity == null || (chat != null && account == null)) return;
        Context context = activity.getApplicationContext();
        Utils.runOnBackgroundThread(() -> {
            String said;
            boolean[] video = {false};
            try {
                if (chat == null) {
                    String name = pictureName(context, uri);
                    String before = Settings.CHAT_BACKGROUND_PICTURE.savedValue();
                    keepChatBackgroundFile(context.getContentResolver().openInputStream(uri),
                            ChatBackground.everyChatFile(context), video, new HeaderPicture.Choice() {
                                @Override
                                public boolean save() {
                                    return Settings.CHAT_BACKGROUND_PICTURE.save(name);
                                }

                                @Override
                                public void undo() {
                                    Settings.CHAT_BACKGROUND_PICTURE.save(before);
                                }
                            });
                    said = L10n.t("Chat background set.");
                } else {
                    boolean had = ChatBackground.hasOwn(account, chat.id);
                    keepChatBackgroundFile(context.getContentResolver().openInputStream(uri),
                            ChatBackground.chatFile(context, account, chat.id), video, new HeaderPicture.Choice() {
                                @Override
                                public boolean save() {
                                    return ChatBackground.give(account, chat.id, chat.name);
                                }

                                @Override
                                public void undo() {
                                    if (!had) ChatBackground.takeBack(account, chat.id);
                                }
                            });
                    said = L10n.f("%1$s has its own background now.", L10n.isolate(chat.name));
                }
                ChatBackground.changed();
            } catch (HeaderPicture.Refused refused) {
                Logger.printInfo(() -> "Chat background refused: " + refused.reason + (video[0] ? " (video)" : ""));
                said = chatBackgroundRefusal(refused.reason, video[0]);
            } catch (Exception failure) {
                // The class only: a provider's message can carry the document's name or address.
                Logger.printInfo(() -> "Chat background unreadable: " + failure.getClass().getSimpleName());
                said = chatBackgroundRefusal(HeaderPicture.Refusal.UNREADABLE, video[0]);
            }
            String result = said;
            Utils.runOnMainThread(() -> {
                showChatBackground();
                Utils.showToastShort(result);
            });
        });
    }

    /**
     * Keeps the picked file from [input] as [target]: a video, by its first bytes, in chunks under the video
     * limit, anything else as a picture. [video] says afterwards which it was taken for.
     */
    private static void keepChatBackgroundFile(@Nullable InputStream input, File target, boolean[] video,
            HeaderPicture.Choice choice) throws HeaderPicture.Refused {
        if (input == null) throw new HeaderPicture.Refused(HeaderPicture.Refusal.UNREADABLE, "No stream to read");
        BufferedInputStream buffered = new BufferedInputStream(input);
        byte[] head = new byte[12];
        int count = 0;
        try {
            buffered.mark(head.length);
            while (count < head.length) {
                int read = buffered.read(head, count, head.length - count);
                if (read < 0) break;
                count += read;
            }
            buffered.reset();
        } catch (IOException | RuntimeException failure) {
            try {
                buffered.close();
            } catch (IOException ignored) {
                // Turned down already.
            }
            throw new HeaderPicture.Refused(HeaderPicture.Refusal.UNREADABLE, failure.getClass().getSimpleName());
        }
        video[0] = ChatBackground.looksLikeVideo(head, count);
        if (video[0]) {
            ChatBackground.keepVideo(buffered, target, choice);
        } else {
            LikePicture.keepAsItCame(buffered, target, choice);
        }
    }

    /** One short sentence per refusal of a chat background, each fitting a toast: a video's own, or a picture's. */
    static String chatBackgroundRefusal(HeaderPicture.Refusal reason, boolean video) {
        if (!video) {
            return reason == HeaderPicture.Refusal.NOT_A_PICTURE
                    ? L10n.t("That isn't a picture or video.")
                    : likePictureRefusal(reason);
        }
        switch (reason) {
            case NOT_A_PICTURE:
                return L10n.t("Android can't play that video.");
            case TOO_LARGE:
                return L10n.f("That video is over %1$d MB.", ChatBackground.MAX_VIDEO_MEGABYTES);
            case NOT_SAVED:
                return L10n.t("Couldn't save the video.");
            default:
                return L10n.t("Couldn't read that video.");
        }
    }

    /**
     * The chat backgrounds set on the account in front: the one for every chat first, then each chat's own.
     * A tap takes that one off at once.
     */
    private void showChatBackgrounds() {
        Context context = getActivity();
        if (context == null) return;
        String account = ChatAccounts.active();
        List<ChatLocks.Chat> chats = ChatBackground.chats(account);
        boolean every = !Settings.CHAT_BACKGROUND_PICTURE.savedValue().isEmpty();
        List<CharSequence> names = new ArrayList<>();
        if (every) names.add(L10n.t("Every chat"));
        for (ChatLocks.Chat chat : chats) names.add(chat.name);
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Remove a chat background"));
        if (names.isEmpty()) {
            builder.setMessage(L10n.t("No chat has a background picture."));
        } else {
            builder.setItems(names.toArray(new CharSequence[0]), (dialog, which) -> {
                if (!allowMutation()) return;
                ChatLocks.Chat chat = every && which == 0 ? null : chats.get(which - (every ? 1 : 0));
                removeChatBackground(context.getApplicationContext(), chat, account);
            });
        }
        show(builder.setNegativeButton(L10n.t("Close"), null));
    }

    /** Takes the picture for every chat, or [chat]'s own, off, then its copy away, off the main thread. */
    private void removeChatBackground(Context context, @Nullable ChatLocks.Chat chat, @Nullable String account) {
        Utils.runOnBackgroundThread(() -> {
            boolean saved = chat == null ? Settings.CHAT_BACKGROUND_PICTURE.save("")
                    : account != null && ChatBackground.takeBack(account, chat.id);
            if (saved) {
                ChatBackground.changed();
                File copy = chat == null ? ChatBackground.everyChatFile(context)
                        : ChatBackground.chatFile(context, account, chat.id);
                if (copy.exists() && !copy.delete()) Logger.printInfo(() -> "A chat background copy couldn't be removed");
            }
            Utils.runOnMainThread(() -> {
                showChatBackground();
                Utils.showToastShort(saved ? L10n.t("Chat background removed.") : L10n.t("Couldn't start that. Try again."));
            });
        });
    }

    static final String RESET_SETTINGS_HEADER_KEY = "hushgram_reset_settings_header";

    /**
     * The logo at the top of this page (#872): HushGram's, Instagram's icon, or a picture of yours.
     * Your picture opens Android's file picker each time it's picked, and saves only once the
     * picture is kept, so a canceled picker leaves the logo as it was.
     */
    ChoiceRow<SettingsHeader.Logo> settingsLogoRow(Context context) {
        SettingsHeader.Logo[] logos = SettingsHeader.Logo.values();
        String[] summaries = {
                L10n.t("HushGram's logo shows at the top of this page."),
                L10n.t("Instagram's icon shows at the top of this page."),
                L10n.t("Your picture shows at the top of this page. Pick Your picture again to change it."),
        };
        String[] labels = {
                L10n.t("HushGram's logo"),
                L10n.t("Instagram's icon"),
                L10n.t("Your picture"),
        };
        ChoiceRow<SettingsHeader.Logo> row = new ChoiceRow<>(context, Settings.SETTINGS_HEADER_LOGO, logos, summaries, null);
        fill(row, Settings.SETTINGS_HEADER_LOGO, logos, labels, L10n.t("Settings page logo"));
        row.setOnPreferenceChangeListener((preference, value) -> {
            if (SettingsHeader.Logo.PICTURE.name().equals(value)) {
                pickPicture(PICK_SETTINGS_LOGO);
                return false;
            }
            // Posted, so the header draws with the value this change saves.
            Utils.runOnMainThread(this::headerChanged);
            return true;
        });
        return row;
    }

    /** The name at the top of this page (#872), saved cleaned. Blank shows HushGram. */
    SettingsNameRow settingsNameRow(Context context) {
        SettingsNameRow row = new SettingsNameRow(context);
        row.setKey(Settings.SETTINGS_HEADER_NAME.key);
        row.setTitle(L10n.t("Settings page name"));
        row.setDialogTitle(L10n.t("Settings page name"));
        // The main page, by name: in category view this row sits on Settings entry's own page, whose
        // top says Settings entry, so "this page" read as a name that never showed (#951).
        row.setDialogMessage(L10n.f("A name of your own at the top of HushGram's main page, in place of HushGram. "
                + "Up to %1$d characters. Leave it blank for HushGram.", SettingsHeader.MAX_NAME));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setSingleLine(true);
        field.setHint(SettingsHeader.DEFAULT_NAME);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(SettingsHeader.MAX_NAME * 2)});
        row.setText(Settings.SETTINGS_HEADER_NAME.savedValue());
        row.setOnPreferenceChangeListener((preference, value) -> {
            // Posted, so the header and the bar show the name this change saves.
            Utils.runOnMainThread(this::headerChanged);
            return true;
        });
        return row;
    }

    /** Puts HushGram's logo and name back at the top of this page and forgets a picked picture. */
    Row resetSettingsHeaderRow(Context context) {
        Row row = new Row(context);
        row.setKey(RESET_SETTINGS_HEADER_KEY);
        row.setPersistent(false);
        row.actsAtOnce = true;
        row.setTitle(L10n.t("Reset the settings page header"));
        row.setSummary(L10n.t("Puts HushGram's logo and name back at the top of this page."));
        row.setOnPreferenceClickListener(p -> {
            if (!allowMutation()) return true;
            Context app = p.getContext().getApplicationContext();
            Utils.runOnBackgroundThread(() -> {
                boolean saved = SettingsHeader.reset(app);
                Utils.runOnMainThread(() -> {
                    headerChanged();
                    Utils.showToastShort(saved ? L10n.t("Settings page header reset.") : L10n.t("Couldn't start that. Try again."));
                });
            });
            return true;
        });
        return row;
    }

    /** Keeps the picked picture as the settings logo off the main thread, then draws the header again. */
    private void keepSettingsLogo(@Nullable Uri uri) {
        Activity activity = getActivity();
        if (uri == null || activity == null) return;
        Context context = activity.getApplicationContext();
        Utils.runOnBackgroundThread(() -> {
            String refused = null;
            try {
                SettingsHeader.keepPicture(context, context.getContentResolver().openInputStream(uri));
            } catch (HeaderPicture.Refused refusal) {
                Logger.printInfo(() -> "Settings logo refused: " + refusal.reason);
                refused = headerPictureRefusal(refusal.reason);
            } catch (Exception failure) {
                // The class only: a provider's message can carry the document's name or address.
                Logger.printInfo(() -> "Settings logo unreadable: " + failure.getClass().getSimpleName());
                refused = headerPictureRefusal(HeaderPicture.Refusal.UNREADABLE);
            }
            String said = refused;
            Utils.runOnMainThread(() -> {
                headerChanged();
                if (said == null) Utils.showToastShort(L10n.t("Settings page logo set."));
                else Utils.showToastShort(said);
            });
        });
    }

    /** The header's name or logo changed: draw it again, and the bar's name with it (#872). */
    void headerChanged() {
        if (header instanceof SettingsHeader) ((SettingsHeader) header).refresh();
        showTitle();
    }

    /** One short sentence per refusal, each fitting a toast. */
    static String headerPictureRefusal(HeaderPicture.Refusal reason) {
        switch (reason) {
            case NOT_A_PICTURE:
                return L10n.t("That isn't a picture.");
            case TOO_LARGE:
                return L10n.f("That picture is over %1$d MB.", HeaderPicture.MAX_MEGABYTES);
            case NOT_SAVED:
                return L10n.t("Couldn't save the picture.");
            default:
                return L10n.t("Couldn't read that picture.");
        }
    }

    /** The picked file's name as its app gives it, or "picture" when it gives none. */
    static String pictureName(Context context, Uri uri) {
        try (android.database.Cursor cursor = context.getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String name = cursor.getString(0);
                if (name != null && !name.trim().isEmpty()) return name.trim();
            }
        } catch (RuntimeException failure) {
            // The plain name below.
        }
        return "picture";
    }

    private void pickIconPicture() {
        if (documentRequest != 0 || changingConfiguration || ExportStatus.CONFIGURATION.active() || Fonts.importActive()) return;
        if (documentSequence == Integer.MAX_VALUE) {
            Utils.showToastLong(L10n.t("Couldn't start that. Try again."));
            return;
        }
        documentRequest = PICK_ICON_PICTURE;
        documentCode = ++documentSequence;
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        try {
            startActivityForResult(picker, documentCode);
        } catch (ActivityNotFoundException | SecurityException failure) {
            documentRequest = 0;
            documentCode = 0;
            Utils.showToastLong(L10n.t("There's no file picker. Your settings haven't changed."));
        }
    }

    private void pickSaveFolder(int request, StringSetting place) {
        if (documentRequest != 0 || changingConfiguration || ExportStatus.CONFIGURATION.active() || Fonts.importActive()) return;
        if (!allowMutation()) return;
        if (documentSequence == Integer.MAX_VALUE) {
            Utils.showToastLong(L10n.t("Couldn't start that. Try again."));
            return;
        }
        documentRequest = request;
        documentCode = ++documentSequence;
        showConfiguration();
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        Uri current = SaveTree.saved(place);
        if (current != null) picker.putExtra(DocumentsContract.EXTRA_INITIAL_URI, SaveTree.root(current));
        try {
            startActivityForResult(picker, documentCode);
        } catch (ActivityNotFoundException | SecurityException failure) {
            documentRequest = 0;
            documentCode = 0;
            showConfiguration();
            Utils.showToastLong(L10n.t("There's no file picker. Your settings haven't changed."));
        }
    }

    /** The picker's answer [tree]: kept, and said where saves go now, or said it couldn't be. */
    private void keepSaveFolder(@Nullable Uri tree, StringSetting place) {
        Context context = getContext();
        if (context == null || !allowMutation()) return;
        if (!SaveTree.keep(context, tree, place)) {
            Utils.showToastLong(L10n.t("Couldn't use that folder. Saves go where they did."));
            return;
        }
        Utils.showToastShort(L10n.f("Folder set to %1$s.", L10n.isolate(SaveTree.label(context, tree))));
    }

    private static boolean isFontRequest(int request) {
        return request == PICK_FONT || request == PICK_STORY_FONT || request == PICK_STORY_EMOJI || request == PICK_EMOJI
                || request == PICK_SHARED_POST_FONT;
    }

    private static Setting<?> fontSetting(int request) {
        return request == PICK_FONT ? Settings.FONT : request == PICK_STORY_FONT ? Settings.STORY_FONTS
                : request == PICK_EMOJI ? Settings.EMOJI_FONT : request == PICK_SHARED_POST_FONT ? Settings.IOS_SHARED_POST_FONT
                : Settings.STORY_EMOJI;
    }

    /** UNREACHED: an emoji pack that couldn't be downloaded, or wasn't the exact file it names. */
    private enum FontVerdict { SAVED, INVALID, UNREACHED, HELD, STALE, SAVE_FAILED }

    private static final class FontResult {
        final int request;
        final FontVerdict verdict;
        @Nullable final String name;

        FontResult(int request, FontVerdict verdict, @Nullable String name) {
            this.request = request;
            this.verdict = verdict;
            this.name = name;
        }
    }

    /** The provider owns no live file. Its successful close precedes every installation. */
    private void keepPickedFont(int request, @Nullable Uri uri, long revision) {
        Context context = getContext();
        if (context == null || !allowMutation()) return;
        if (uri == null || !"content".equals(uri.getScheme())) {
            fontFinished(new FontResult(request, FontVerdict.INVALID, null));
            return;
        }
        if (MessagesLock.locked()) {
            Activity activity = getActivity();
            if (activity != null) MessagesLock.confirmThen(activity, () -> keepPickedFont(request, uri, revision));
            return;
        }
        long token = Fonts.beginImport();
        if (token == 0) {
            Utils.showToastLong(L10n.t("Couldn't start that. Try again."));
            return;
        }
        Context application = context.getApplicationContext() == null ? context : context.getApplicationContext();
        long expectedRevision = revision < 0 ? fontSetting(request).savedRevision() : revision;
        showConfiguration();
        if (!Utils.runOnBackgroundThread(() -> {
            Fonts.Prepared prepared = null;
            FontResult result;
            try {
                String shown = null;
                try (java.io.InputStream input = application.getContentResolver().openInputStream(uri)) {
                    if (input != null) {
                        prepared = request == PICK_FONT ? Fonts.prepare(application, input)
                                : request == PICK_STORY_FONT ? StoryFonts.prepare(application, input)
                                : request == PICK_EMOJI ? EmojiFonts.prepare(application, input)
                                : request == PICK_SHARED_POST_FONT ? SharedPostLook.prepare(application, input)
                                : StoryEmoji.prepare(application, input);
                        if (request == PICK_STORY_FONT) shown = shownName(application, uri);
                    }
                }
                result = prepared == null ? new FontResult(request, FontVerdict.INVALID, null)
                        : installPickedFont(application, request, EmojiChoice.FILE, token, expectedRevision, prepared, shown);
            } catch (Exception failure) {
                Logger.printInfo(() -> "Font: couldn't finish reading the picked file", failure);
                result = new FontResult(request, FontVerdict.INVALID, null);
            } finally {
                if (prepared != null) prepared.close();
                Fonts.finishImport(token);
            }
            FontResult finished = result;
            Utils.runOnMainThread(() -> fontFinished(finished));
        })) {
            Fonts.finishImport(token);
            showConfiguration();
            Utils.showToastLong(L10n.t("Couldn't start that. Try again."));
        }
    }

    /** [emoji] is what the Emoji pack row saves for PICK_EMOJI: the pack downloaded, or FILE for a picked file. */
    private static FontResult installPickedFont(Context context, int request, EmojiChoice emoji, long token, long revision,
                                                Fonts.Prepared prepared, @Nullable String shown) {
        if (!asyncChangesAllowed()) return new FontResult(request, FontVerdict.HELD, null);
        if (request == PICK_STORY_FONT) {
            synchronized (StoryFonts.class) {
                String name = StoryFonts.prepareInstall(context, prepared, shown);
                return name == null ? new FontResult(request, FontVerdict.INVALID, null)
                        : commitPickedFont(request, emoji, token, revision, prepared, name);
            }
        }
        boolean ready = request == PICK_FONT ? Fonts.prepareInstall(context, prepared)
                : request == PICK_EMOJI ? EmojiFonts.prepareInstall(context, prepared)
                : request == PICK_SHARED_POST_FONT ? SharedPostLook.prepareInstall(context, prepared)
                : StoryEmoji.prepareInstall(context, prepared);
        return ready ? commitPickedFont(request, emoji, token, revision, prepared, null)
                : new FontResult(request, FontVerdict.INVALID, null);
    }

    /** Authorization and the setting revision are read again at the actual transaction boundary. */
    private static FontResult commitPickedFont(int request, EmojiChoice emoji, long token, long revision,
                                               Fonts.Prepared prepared, @Nullable String name) {
        synchronized (Setting.class) {
            if (!asyncChangesAllowed()) return new FontResult(request, FontVerdict.HELD, null);
            Setting<?> setting = fontSetting(request);
            if (!Fonts.ownsImport(token) || setting.savedRevision() != revision) {
                return new FontResult(request, FontVerdict.STALE, null);
            }
            if (!prepared.recordSetting(setting, request == PICK_FONT ? FontChoice.FILE : request == PICK_EMOJI ? emoji : true)) {
                return new FontResult(request, FontVerdict.SAVE_FAILED, null);
            }
            if (!prepared.install()) {
                prepared.rollback();
                return new FontResult(request, FontVerdict.SAVE_FAILED, null);
            }
            Object before = setting.savedValue();
            AbstractPreferenceFragment.noteRunningValue(setting, before);
            boolean saved = request == PICK_FONT ? Settings.FONT.save(FontChoice.FILE)
                    : request == PICK_STORY_FONT ? Settings.STORY_FONTS.save(true)
                    : request == PICK_EMOJI ? Settings.EMOJI_FONT.save(emoji)
                    : request == PICK_SHARED_POST_FONT ? Settings.IOS_SHARED_POST_FONT.save(true) : Settings.STORY_EMOJI.save(true);
            if (!saved) {
                prepared.rollback();
                return new FontResult(request, FontVerdict.SAVE_FAILED, null);
            }
            if (!prepared.accept()) {
                if (prepared.rollback()) {
                    // This live transaction still owns Setting.class; no later choice can be lost.
                    boolean restored = request == PICK_FONT ? Settings.FONT.save((FontChoice) before)
                            : request == PICK_STORY_FONT ? Settings.STORY_FONTS.save((Boolean) before)
                            : request == PICK_EMOJI ? Settings.EMOJI_FONT.save((EmojiChoice) before)
                            : request == PICK_SHARED_POST_FONT ? Settings.IOS_SHARED_POST_FONT.save((Boolean) before)
                            : Settings.STORY_EMOJI.save((Boolean) before);
                    if (!restored) Logger.printException(() -> "Font: couldn't restore the previous choice");
                }
                return new FontResult(request, FontVerdict.SAVE_FAILED, null);
            }
            if (request == PICK_FONT) Fonts.fileInstalled();
            else if (request == PICK_STORY_FONT) StoryFonts.installed();
            else if (request == PICK_EMOJI) EmojiFonts.installed();
            return new FontResult(request, FontVerdict.SAVED, name);
        }
    }

    private void fontFinished(FontResult result) {
        if (result.verdict == FontVerdict.HELD) Utils.showToastLong(heldMessage());
        else if (result.verdict == FontVerdict.STALE || result.verdict == FontVerdict.SAVE_FAILED) {
            Utils.showToastShort(L10n.t("Couldn't finish that change. Showing what's saved."));
        } else if (result.verdict == FontVerdict.UNREACHED) {
            Utils.showToastLong(L10n.t("Couldn't download the emoji. Try again."));
        } else if (result.verdict == FontVerdict.INVALID) {
            Utils.showToastLong(result.request == PICK_FONT || result.request == PICK_SHARED_POST_FONT
                    ? L10n.t("That file isn't a usable font. Yours didn't change.")
                    : result.request == PICK_STORY_FONT
                    ? L10n.t("That file isn't a usable font. Nothing was added.")
                    : result.request == PICK_EMOJI
                    ? L10n.t("No color emoji in that file. Nothing changed.")
                    : L10n.t("That file isn't a usable font. Emoji didn't change."));
        } else if (result.request == PICK_EMOJI) {
            Utils.showToastLong(L10n.t("Emoji saved. Restart Instagram to see them."));
        } else if (result.request == PICK_FONT) {
            Utils.showToastLong(L10n.t("Font saved. Restart Instagram to see it."));
        } else if (result.request == PICK_SHARED_POST_FONT) {
            Utils.showToastLong(L10n.t("Font saved for shared posts."));
        } else if (result.request == PICK_STORY_FONT) {
            Utils.showToastLong(L10n.f("Added %1$s. Pick it in the story text editor.",
                    L10n.isolate(result.name)));
            if (isAdded() && getView() != null && !Fonts.importActive() && documentRequest == 0 && asyncChangesAllowed()) showStoryFonts();
        } else Utils.showToastLong(L10n.t("Emoji font saved. Emoji in story text draw in it."));
        if (getView() != null && isAdded()) {
            updateUIToSettingValues();
            showConfiguration();
            showRestart();
        }
    }

    /**
     * Reset all settings (#1091): every setting a backup carries goes back to its default at once,
     * with no question, saved as one batch as an import is. Undo shows under the page, and the
     * Undo row takes it back as it does an import.
     */
    void resetAllSettings() {
        if (changingConfiguration || ExportStatus.CONFIGURATION.active() || getContext() == null || !allowMutation()) return;
        // As an import does: a chat lock that came back asks for a new unlock first.
        if (MessagesLock.locked()) {
            Activity activity = getActivity();
            if (activity != null) MessagesLock.confirmThen(activity, this::resetAllSettings);
            return;
        }
        changingConfiguration = true;
        showConfiguration();
        if (!Utils.runOnBackgroundThread(() -> {
            try {
                ConfigurationBackup.Result result = ConfigurationBackup.resetAll(HushgramPreferenceFragment::asyncChangesAllowed);
                long token = result.before.isEmpty() ? 0 : ConfigurationBackup.undoToken();
                Utils.runOnMainThread(() -> resetAllSaved(result, token));
            } catch (ConfigurationBackup.Held held) {
                showImportFeedback(heldMessage());
            } catch (Setting.BatchFailed failure) {
                showImportFeedback(failure.restored
                        ? L10n.t("Couldn't save the settings. The previous values were restored.")
                        : L10n.t("Couldn't save or fully restore the settings. Check the shown values and try Undo."));
            } catch (Exception failure) {
                Logger.printInfo(() -> "Reset all settings couldn't save", failure);
                Utils.showToastLong(L10n.t("Couldn't finish that change. Showing what's saved."));
            } finally { configurationFinished(); }
        })) configurationQueueFull();
    }

    /** What a flip of the reset rows does besides saving, then Undo under the page. */
    private void resetAllSaved(ConfigurationBackup.Result result, long token) {
        for (var changed : result.before.entrySet()) noteRestartPending(changed.getKey(), changed.getValue());
        if (result.before.isEmpty()) {
            Utils.showToastShort(L10n.t("Every setting is already at its default."));
            return;
        }
        String message = L10n.t("All settings are back to their defaults.");
        if (!isAdded()) {
            Utils.showToastShort(message);
            return;
        }
        Context context = getContext();
        if (context != null && (result.before.containsKey(Settings.SETTINGS_SHORTCUT)
                || result.before.containsKey(Settings.PAUSE_SHORTCUT))) {
            SettingsEntry.shortcutSwitchChanged(context);
        }
        if (result.before.containsKey(Settings.PROFILE_MENU_LONG_PRESS)) ProfileMenuPress.applyChoice();
        updateUIToSettingValues();
        applyLook();
        showRestart();
        SettingsDialog screen = getParentFragment() instanceof SettingsDialog ? (SettingsDialog) getParentFragment() : null;
        if (screen == null) {
            Utils.showToastShort(message);
            return;
        }
        undoPage = shownPage();
        screen.showUndo(message, () -> changeConfiguration(null, token));
    }

    /**
     * Lists each save running now at the top of Downloads, and takes a finished one away. The
     * notification was the only way to follow or stop a save, and with Instagram's notifications or
     * the saves channel off there wasn't one. A row that stays is changed in place.
     */
    void showSaves() {
        int stopped = SaveLeftovers.interruptedCount();
        if (stopped > 0 && recovery != null && interruptedSaves == null) {
            interruptedSaves = new Row(recovery.getContext());
            interruptedSaves.setKey("hushgram_interrupted_saves");
            interruptedSaves.setPersistent(false);
            interruptedSaves.setSelectable(false);
            interruptedSaves.setOrder(Integer.MIN_VALUE / 2);
            interruptedSaves.setTitle(L10n.quantity(stopped,
                    "A save was interrupted", "%1$d saves were interrupted"));
            interruptedSaves.setSummary(L10n.t("Reopen the media and save again."));
            recovery.addPreference(mark(interruptedSaves, SettingsIcons.DOWNLOADS));
        }
        PreferenceCategory group = downloads;
        if (group == null) return;
        String outcome = SaveControl.batchOutcome();
        if (outcome != null) {
            if (lastCarouselSave == null) {
                lastCarouselSave = new Row(group.getContext());
                lastCarouselSave.setKey("hushgram_last_carousel_save");
                lastCarouselSave.setPersistent(false);
                lastCarouselSave.setSelectable(false);
                lastCarouselSave.setOrder(Integer.MIN_VALUE / 4);
                lastCarouselSave.setTitle(L10n.t("Last carousel save"));
                mark(lastCarouselSave, SettingsIcons.DOWNLOADS);
            }
            lastCarouselSave.setSummary(outcome);
            if (lastCarouselSave.getParent() != group) group.addPreference(lastCarouselSave);
        } else if (lastCarouselSave != null && lastCarouselSave.getParent() == group) {
            group.removePreference(lastCarouselSave);
        }
        List<SaveControl.Running> running = SaveControl.running();
        Set<Integer> now = new HashSet<>();
        for (SaveControl.Running save : running) now.add(save.id);
        for (java.util.Iterator<Map.Entry<Integer, SaveRow>> rows = saveRows.entrySet().iterator(); rows.hasNext(); ) {
            Map.Entry<Integer, SaveRow> row = rows.next();
            if (now.contains(row.getKey())) continue;
            group.removePreference(row.getValue());
            rows.remove();
        }
        for (SaveControl.Running save : running) {
            SaveRow row = saveRows.get(save.id);
            if (row != null) {
                row.show(save);
                continue;
            }
            row = new SaveRow(group.getContext(), save);
            saveRows.put(save.id, row);
            group.addPreference(row);
        }
        filterSettings();
    }

    /**
     * The risk notice again, from its row in About (D#966): the same title and words in a dialog. Reading it
     * changes nothing, so a notice Got it took off stays off the top.
     */
    void showRiskNotice(Context context) {
        show(new AlertDialog.Builder(context)
                .setTitle(L10n.t("Your account could get banned"))
                .setMessage(riskText())
                .setPositiveButton(L10n.t("OK"), null), false);
    }

    /**
     * Got it on the risk notice: it leaves the page now and stays off on every later open. If your
     * account gets suspended, near the bottom, still says what to do.
     */
    private void dismissRiskNotice() {
        Settings.RISK_NOTICE_DISMISSED.save(true);
        Preference notice = riskNotice;
        riskNotice = null;
        PreferenceScreen screen = getPreferenceScreen();
        if (notice != null && screen != null && notice.getParent() == screen) screen.removePreference(notice);
        if (screen != null) filterSettings();
    }

    /**
     * If your account gets suspended, just above Support HushGram: what to do and how to appeal,
     * opened in place with a tap on its heading. Kept apart from the categories, so it's never a tile,
     * a chip or a page of its own, and filterSettings shows it as the rows below the categories.
     */
    private Heading suspendedSection(Context context, PreferenceScreen screen) {
        Heading section = new Heading(context);
        section.setTitle(L10n.t("If your account gets suspended"));
        section.icon = SettingsIcons.ABOUT;
        section.intro = L10n.t("What to do and how to appeal");
        section.setKey(SUSPENDED_KEY);
        // Right above Support HushGram, below Report a problem.
        section.setOrder(Integer.MAX_VALUE / 2 - 1);
        mark(section, SettingsIcons.ABOUT);
        section.setOnPreferenceClickListener(tapped -> {
            toggleSuspended();
            return true;
        });
        screen.addPreference(section);
        suspendedRows.clear();
        // Text with no title, each with an icon like every row in a category, so they line up. The check goes
        // outside the patched app (#1208, #1252): piko's maintainers saw it done in a patched app before every
        // ban they know of (piko #2251), which is what they saw, not a proven cause. A search for selfie shows
        // that row alone, so it names the place itself.
        String[][] steps = {
                {SettingsIcons.PHONE, L10n.t("Sign in at instagram.com in a browser or in the official Instagram app, "
                        + "and follow the steps on the suspension screen. The notice says how long you have to appeal, "
                        + "usually 180 days.")},
                {SettingsIcons.PERSON, L10n.t("If Instagram asks for a video selfie or a photo of your ID, do it in the "
                        + "official Instagram app or a browser, not in HushGram. The people behind piko, another "
                        + "Instagram mod, say every banned account they've seen did this check in the patched app. "
                        + "That's what they saw, not a proven cause.")},
                {SettingsIcons.BLOCK, L10n.t("Don't make a new account while you wait, and ignore anyone who offers to get "
                        + "your account back for money.")},
                {SettingsIcons.SETTINGS, L10n.t("When you're back in, turn off the switches marked with a red ! if you'd "
                        + "rather not risk it again.")},
                {SettingsIcons.UPDATES, L10n.t("To lower the risk from the start, try a spare account first. Installing "
                        + "updates over the top with the same signing key keeps Instagram's data and your sign-in, and on "
                        + "a rooted phone a Root Mount install keeps the sign-in you already have.")},
        };
        for (String[] step : steps) {
            Preference row = info(context, null, step[1]);
            suspendedRows.add(mark(row, step[0]));
        }
        Row help = new Row(context);
        help.setKey(SUSPENDED_HELP_KEY);
        help.setTitle(L10n.t("Open Instagram's help page"));
        help.setSummary(SUSPENDED_HELP_ADDRESS);
        help.setPersistent(false);
        help.setOnPreferenceClickListener(p -> {
            openSuspendedHelp(p.getContext());
            return true;
        });
        mark(help, SettingsIcons.OPENING);
        suspendedRows.add(help);
        // Orders of their own, so a row a search added first doesn't stay ahead of the others.
        for (int i = 0; i < suspendedRows.size(); i++) suspendedRows.get(i).setOrder(i);
        return section;
    }

    /**
     * Settings Meta can see (#1094): a row on the home page, over If your account gets suspended,
     * and the page it opens. The page lists the switches {@link MetaSees} marks, the same rows as in
     * their categories, moved there while it shows, each with its category's name under its red line.
     */
    private void buildMetaPage(Context context) {
        Row entry = metaEntry = new Row(context);
        entry.setKey(META_PAGE_KEY);
        entry.setTitle(L10n.t("Settings Meta can see"));
        entry.setSummary(L10n.t("Every switch with the red ! in one list, each with the category it's in."));
        entry.setPersistent(false);
        entry.setOrder(META_ORDER);
        // MetaSees paints its red "!" over this as it binds.
        mark(entry, SettingsIcons.PRIVACY);
        entry.setOnPreferenceClickListener(tapped -> {
            openMeta();
            return true;
        });
        Heading section = metaSection = new Heading(context);
        section.setKey(META_SECTION_KEY);
        section.setTitle(L10n.t("Settings Meta can see"));
        section.icon = SettingsIcons.PRIVACY;
        section.setOrder(META_ORDER);
        // First on the page: every switch on it that's on goes off at once, and Undo puts them back.
        Row off = metaOff = new Row(context);
        off.setKey(META_OFF_KEY);
        off.setTitle(L10n.t("Turn all of these off"));
        off.setSummary(L10n.t("Every switch on this page that's on goes off at once. Undo puts them back."));
        off.setPersistent(false);
        off.setOrder(0);
        mark(off, SettingsIcons.BLOCK);
        off.setOnPreferenceClickListener(tapped -> {
            turnMetaOff();
            return true;
        });
        // What's new (#1176): right under Search, over the status card and the categories.
        Row news = whatsNewEntry = new Row(context);
        news.setKey(WHATS_NEW_KEY);
        news.setTitle(L10n.t("What's new"));
        news.setSummary(L10n.t("The settings this update added, in one list. Gone once you open it."));
        news.setPersistent(false);
        news.setOrder(-45);
        mark(news, SettingsIcons.UPDATES);
        news.setOnPreferenceClickListener(tapped -> {
            openBorrowedPage(true);
            return true;
        });
    }

    /**
     * Turn all of these off (#1094): every marked switch on Settings Meta can see that's on goes off,
     * and a marked choice goes back to its first value, the one that sends nothing (#1136). Saved as
     * one batch the way Reset to defaults saves, with Undo under the page to put them back.
     */
    void turnMetaOff() {
        Heading section = metaSection;
        if (section == null || resetting || getContext() == null || !allowMutation()) return;
        Map<Setting<?>, Object> off = new LinkedHashMap<>();
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            Preference row = section.getPreference(i);
            if (!MetaSees.marked(row) || row.getKey() == null) continue;
            Setting<?> setting = Setting.getSettingFromPath(row.getKey());
            if (setting == null) continue;
            if (row instanceof TwoStatePreference) {
                if (Boolean.TRUE.equals(setting.savedValue())) off.put(setting, Boolean.FALSE);
            } else if (setting instanceof EnumSetting && !setting.defaultValue.equals(setting.savedValue())) {
                off.put(setting, setting.defaultValue);
            }
        }
        if (off.isEmpty()) {
            Utils.showToastShort(L10n.t("Every switch here is already off."));
            return;
        }
        saveForReset(off, section, false, 0, L10n.t("Every switch Meta can see is off."));
    }

    /** Opens Settings Meta can see, remembering where the list was for Back. */
    private void openMeta() {
        openBorrowedPage(false);
    }

    /** Opens What's new when [news], else Settings Meta can see, remembering where the list was for Back. */
    private void openBorrowedPage(boolean news) {
        if (metaSection == null || !searchText(searchQuery).trim().isEmpty()) return;
        // Rows the other list left on the page go back to their categories first.
        if (metaShown && whatsNewShown != news) {
            metaShown = false;
            leaveMetaPage();
        }
        whatsNewShown = news;
        if (news) NewRowDots.openedWhatsNew();
        ListView list = listView();
        View first = list == null ? null : list.getChildAt(0);
        overviewPosition = list == null ? -1 : list.getFirstVisiblePosition();
        overviewTop = first == null ? 0 : first.getTop() - list.getPaddingTop();
        metaShown = true;
        focusPage();
        holdFocusForPage();
        filterSettings();
        if (list != null) list.post(() -> {
            if (list == listView()) toPageTop(list);
        });
    }

    /** Back from Settings Meta can see: the list again, where it was. False when it doesn't show. */
    private boolean closeMeta() {
        if (!metaShown) return false;
        metaShown = false;
        Row entry = whatsNewShown ? whatsNewEntry : metaEntry;
        focusPage();
        filterSettings();
        whatsNewShown = false;
        backToOverview(entry);
        return true;
    }

    /** Opens or folds If your account gets suspended, keeping the row tapped where it was. */
    private void toggleSuspended() {
        if (!categoryPages() || !searchQuery.trim().isEmpty()) return;
        suspendedOpen = !suspendedOpen;
        ListView list = listView();
        Heading section = suspended;
        int top = 0;
        if (list != null && section != null) {
            for (int i = 0; i < list.getChildCount(); i++) {
                int at = list.getFirstVisiblePosition() + i;
                if (at < list.getCount() && list.getItemAtPosition(at) == section) {
                    top = list.getChildAt(i).getTop() - list.getPaddingTop();
                    break;
                }
            }
        }
        filterSettings();
        int kept = top;
        if (list != null && section != null) list.post(() -> {
            if (list != listView()) return;
            for (int i = 0; i < list.getCount(); i++) {
                if (list.getItemAtPosition(i) == section) {
                    list.setSelectionFromTop(i, kept);
                    return;
                }
            }
        });
    }

    /** Instagram's help page on appeals, for a browser, in a task of its own like the Ko-fi page. */
    static Intent suspendedHelpIntent() {
        return new Intent(Intent.ACTION_VIEW, Uri.parse(SUSPENDED_HELP_URL))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** Opens Instagram's help page, or says no app here can, as Support HushGram does. */
    static void openSuspendedHelp(Context context) {
        try {
            context.startActivity(suspendedHelpIntent());
        } catch (ActivityNotFoundException | SecurityException missing) {
            Logger.printInfo(() -> "No app opened the suspension help link");
            Utils.showToastLong(L10n.t("No app can open this link."));
            Utils.showToastLong(SUSPENDED_HELP_ADDRESS);
        }
    }

    /**
     * The screen's Restart now. A save or an export still running keeps Instagram up and says so.
     * Instagram comes back with the screen open on this page.
     */
    void restartNow() {
        if (Fonts.importActive()) {
            Utils.showToastLong(L10n.t("Still saving or exporting. Restart once it's done."));
            return;
        }
        Activity activity = getActivity();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        switch (RestartNow.restart(activity, currentPage())) {
            case BUSY:
                Utils.showToastLong(L10n.t(activity, "Still saving or exporting. Restart once it's done."));
                break;
            case FAILED:
                Utils.showToastLong(L10n.t(activity, "Couldn't restart Instagram. Close it and open it again."));
                break;
            default:
                break;
        }
    }

    /** The last expanded section to reveal after restarting, or the top of the main list. */
    String currentPage() {
        if (ownPages()) return shownPage() != null ? pageCategory : "";
        return categoryPages() && expandedCategories.contains(lastCategory) ? lastCategory : "";
    }

    /**
     * The shared fragment's "restart to apply" feedback while this page is up. When the screen shows
     * its Restart now bar (#146), the bar is what to tap, so a screen reader hears the message and
     * no toast covers the page. Otherwise (HushGram paused now and at the next start too, so a
     * restart would apply nothing) the toast still says it, since nothing on the screen does.
     */
    private final AbstractPreferenceFragment.RestartFeedbackPresenter restartFeedback = (shown, message) -> {
        ListView list = listView();
        if (restartActionAvailable() && list != null) {
            list.announceForAccessibility(message);
        } else {
            Utils.showToastLong(message.toString());
        }
    };

    @Override
    protected void onRestartPendingChanged() {
        Preference card = statusCard;
        Context context = getContext();
        if (card != null && context != null) showStatus(card, context);
        showRestart();
    }

    /** The Material theme every row and dialog on this screen is built with: the light one under the light look. */
    static Context themed(Context base) {
        return new ContextThemeWrapper(base, ScreenColors.themeFor(base));
    }

    /** The recovery page draws on the same page as the rows, so it gets the same theme. */
    @Override
    protected Context pageContext(Activity activity) {
        return themed(activity);
    }

    @Override
    protected ErrorActionStyler errorActionStyler() {
        return ScreenColors::recoveryAction;
    }

    @Override
    protected void styleInitializationMessage(View row) {
        ScreenColors.recoveryMessage(row);
    }

    /** The row that opens the list of font files the story text editor shows alongside Instagram's own. */
    Row storyFontsRow(Context context) {
        Row row = new Row(context);
        row.setKey(STORY_FONTS_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("Your story fonts"));
        row.setSummary(L10n.t("Add .ttf or .otf files from your phone. Uncheck one to take it out."));
        row.setOnPreferenceClickListener(tapped -> {
            showStoryFonts();
            return true;
        });
        return row;
    }

    /**
     * The font files added for story text, each with a check. The unchecked ones are taken out when
     * OK is tapped, and Cancel keeps them all. Add a font file opens the file picker.
     */
    void showStoryFonts() {
        Context context = getActivity();
        if (context == null) return;
        List<String> names = StoryFonts.names(context);
        boolean[] keep = new boolean[names.size()];
        Arrays.fill(keep, true);
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Your story fonts"));
        if (names.isEmpty()) {
            builder.setMessage(L10n.t("No fonts added yet. Add a .ttf or .otf file and it shows up in the story "
                    + "text editor alongside Instagram's fonts."));
        } else {
            CharSequence[] shown = new CharSequence[names.size()];
            for (int i = 0; i < shown.length; i++) shown[i] = L10n.isolate(names.get(i));
            builder.setMultiChoiceItems(shown, keep, (dialog, which, checked) -> keep[which] = checked);
        }
        show(builder.setNeutralButton(L10n.t("Add a font file"), (dialog, which) -> pickFont(PICK_STORY_FONT))
                .setNegativeButton(L10n.t("Cancel"), null)
                .setPositiveButton(L10n.t("OK"), (dialog, which) -> {
                    if (!allowMutation()) return;
                    boolean removed = false;
                    for (int i = 0; i < keep.length; i++) {
                        if (!keep[i]) removed |= StoryFonts.remove(context, names.get(i));
                    }
                    if (removed) Utils.showToastShort(L10n.t("Removed from your story fonts"));
                }));
    }

    /**
     * The switch for emoji in story text drawn from a font file (#275). Turning it on opens the file
     * picker, and it shows on only once a picked file loads as a font. Off, Instagram's emoji return.
     */
    SwitchPreference storyEmojiRow(Context context) {
        SwitchPreference row = toggle(context, Settings.STORY_EMOJI, L10n.t("Emoji font in story text"),
                L10n.t("Emoji you type in story text draw from an emoji font file you pick. Turning it on asks for "
                        + "the file. Off, Instagram's emoji come back."));
        row.setOnPreferenceChangeListener((preference, value) -> {
            if (!Boolean.TRUE.equals(value)) return true;
            pickFont(PICK_STORY_EMOJI);
            return false;
        });
        return row;
    }

    /**
     * The switch for the name on a shared post drawn in a font file of its own (#968), apart from Your
     * story fonts. Turning it on opens the file picker, and it shows on only once a picked file loads
     * as a font. Off, the name is the look's semibold Instagram face.
     */
    SwitchPreference sharedPostFontRow(Context context) {
        SwitchPreference row = toggle(context, Settings.IOS_SHARED_POST_FONT, L10n.t("Your font on shared posts"),
                L10n.t("The name on a post you share to your story uses a font file you pick. Turning it on asks for "
                        + "the file. Your phone draws it into the story, so viewers see that font too."));
        row.setOnPreferenceChangeListener((preference, value) -> {
            if (!Boolean.TRUE.equals(value)) return true;
            pickFont(PICK_SHARED_POST_FONT);
            return false;
        });
        return row;
    }

    /**
     * The row with the newest of what the viewing history kept. Read off the main thread, so it
     * says so until it's read. Tapping it opens the whole list on a page of its own.
     */
    static Preference viewingHistoryRow(Context context) {
        Row row = new Row(context);
        row.setKey(VIEWING_HISTORY_ROW);
        row.setPersistent(false);
        // Its category is Viewing history, so the row says what it holds.
        row.setTitle(L10n.t("Recently seen"));
        row.setSummary(L10n.t("Reading the list…"));
        row.setOnPreferenceClickListener(tapped -> {
            ViewingHistoryPage.open(tapped.getContext(), tapped);
            return true;
        });
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!Utils.runOnBackgroundThread(() -> {
            String summary = viewingHistorySummary(ViewingHistory.entries(application), System.currentTimeMillis());
            Utils.runOnMainThread(() -> row.setSummary(summary));
        })) {
            row.setSummary(viewingHistorySummary(ViewingHistory.entries(application), System.currentTimeMillis()));
        }
        // The history clock: the list holds posts, reels and stories as well as people.
        return mark(row, SettingsIcons.UPDATES);
    }

    /** Forgets the viewing history off the main thread, says so, and empties [list]. */
    static void clearViewingHistory(Preference row, Preference list) {
        clearViewingHistory(row, list, null, null);
    }

    /**
     * {@link #clearViewingHistory(Preference, Preference)}, running [after] once it's gone and again
     * after Undo, which shows on [bar] when the list's own page has one, else under the settings.
     */
    static void clearViewingHistory(Preference row, Preference list, @Nullable Runnable after, @Nullable UndoBar bar) {
        if (!allowMutation(row, true)) return;
        Context context = row.getContext();
        if (!Utils.runOnBackgroundThread(() -> {
            if (!asyncChangesAllowed()) {
                Utils.showToastLong(heldMessage());
                return;
            }
            ClearedFiles cleared = ViewingHistory.clearForUndo(context);
            Utils.runOnMainThread(() -> {
                ViewingHistoryPage.forgetPictures();
                if (cleared != null) {
                    list.setSummary(viewingHistorySummary(java.util.Collections.emptyList(), System.currentTimeMillis()));
                    if (after != null) after.run();
                    offerUndo(row, bar, L10n.t("Viewing history cleared."), cleared, ViewingHistory::putBack, () -> {
                        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
                        readSummary(list, () -> viewingHistorySummary(ViewingHistory.entries(application), System.currentTimeMillis()));
                        if (after != null) after.run();
                    });
                } else {
                    Utils.showToastLong(L10n.t("Couldn't clear the viewing history. Try again."));
                }
            });
        })) {
            Utils.showToastLong(L10n.t("Couldn't clear the viewing history. Try again."));
        }
    }

    /** How many of the newest profile changes the settings row shows. Its page has them all. */
    static final int PROFILE_HISTORY_SHOWN = 3;

    /**
     * The row with the newest usernames, bios and pictures the profile history saw replaced. Read
     * off the main thread, so it says so until it's read. Tapping it opens them all on a page.
     */
    static Preference profileHistoryRow(Context context) {
        Row row = new Row(context);
        row.setKey(PROFILE_HISTORY_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("Profile changes"));
        row.setSummary(L10n.t("Reading the list…"));
        row.setOnPreferenceClickListener(tapped -> {
            ProfileHistoryPage.open(tapped.getContext(), tapped);
            return true;
        });
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!Utils.runOnBackgroundThread(() -> {
            String summary = profileHistorySummary(ProfileHistory.past(application), System.currentTimeMillis());
            Utils.runOnMainThread(() -> row.setSummary(summary));
        })) {
            row.setSummary(profileHistorySummary(ProfileHistory.past(application), System.currentTimeMillis()));
        }
        return mark(row, SettingsIcons.UPDATES);
    }

    /** What the profile history row says for [changes], newest first, at [now]. */
    static String profileHistorySummary(List<ProfileHistory.Past> changes, long now) {
        if (changes.isEmpty()) {
            return L10n.t("Nothing here yet. With Keep profile history on, the old usernames, bios and pictures "
                    + "of profiles you open show up here.");
        }
        StringBuilder text = new StringBuilder();
        int shown = 0;
        for (ProfileHistory.Past change : changes) {
            if (shown == PROFILE_HISTORY_SHOWN) break;
            text.append('@').append(change.username).append(": ").append(profileChangeLabel(change, now)).append('\n');
            shown++;
        }
        text.append(L10n.f("Tap to see all %1$d, or search them.", changes.size()));
        return text.toString().trim();
    }

    /** What [change] was and when it was replaced, without whose it was. */
    static String profileChangeLabel(ProfileHistory.Past change, long now) {
        String ago = android.text.format.DateUtils.getRelativeTimeSpanString(change.until, now,
                android.text.format.DateUtils.MINUTE_IN_MILLIS).toString();
        switch (change.entry.field) {
            case USERNAME: return L10n.f("Was @%1$s, %2$s", change.entry.value, ago);
            case PICTURE: return L10n.f("Old profile picture, %s", ago);
            default: return L10n.f("Old bio, %s", ago);
        }
    }

    /** How many of the newest online changes the settings row names. Its page has them all. */
    static final int ONLINE_HISTORY_SHOWN = 3;

    /**
     * The row with the newest times people in your messages came online or went offline. Read off
     * the main thread, so it says so until it's read. Tapping it opens them all on a page.
     */
    static Preference onlineHistoryRow(Context context) {
        Row row = new Row(context);
        row.setKey(ONLINE_HISTORY_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("Online history"));
        row.setSummary(L10n.t("Reading the list…"));
        row.setOnPreferenceClickListener(tapped -> {
            OnlineHistoryPage.open(tapped.getContext(), tapped);
            return true;
        });
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!Utils.runOnBackgroundThread(() -> {
            String summary = onlineHistorySummary(OnlineHistory.events(application), System.currentTimeMillis());
            Utils.runOnMainThread(() -> row.setSummary(summary));
        })) {
            row.setSummary(onlineHistorySummary(OnlineHistory.events(application), System.currentTimeMillis()));
        }
        return mark(row, SettingsIcons.UPDATES);
    }

    /** What the online history row says for [events], newest first, at [now]. */
    static String onlineHistorySummary(List<OnlineHistory.Event> events, long now) {
        if (events.isEmpty()) {
            return L10n.t("Nothing here yet. With Keep online history on, the times people in your messages "
                    + "come online and go offline show up here.");
        }
        StringBuilder text = new StringBuilder();
        int shown = 0;
        for (OnlineHistory.Event event : events) {
            if (shown == ONLINE_HISTORY_SHOWN) break;
            text.append(onlineName(event)).append(": ").append(onlineChangeLabel(event, now)).append('\n');
            shown++;
        }
        text.append(L10n.f("Tap to see all %1$d, or search them.", events.size()));
        return text.toString().trim();
    }

    /** Who [event] is about: their username, or a stand-in when Instagram never gave it. */
    static String onlineName(OnlineHistory.Event event) {
        return event.username.isEmpty() ? L10n.t("Unknown account") : "@" + event.username;
    }

    /** Whether [event] came online or went offline, and how long ago, without whose it was. */
    static String onlineChangeLabel(OnlineHistory.Event event, long now) {
        String ago = android.text.format.DateUtils.getRelativeTimeSpanString(event.time, now,
                android.text.format.DateUtils.MINUTE_IN_MILLIS).toString();
        return event.online ? L10n.f("Came online, %s", ago) : L10n.f("Went offline, %s", ago);
    }

    /** Forgets the online history off the main thread, says so, and empties [list]. */
    static void clearOnlineHistory(Preference row, Preference list) {
        clearOnlineHistory(row, list, null, null);
    }

    /**
     * {@link #clearOnlineHistory(Preference, Preference)}, running [after] once it's gone and again
     * after Undo, which shows on [bar] when the list's own page has one, else under the settings.
     */
    static void clearOnlineHistory(Preference row, Preference list, @Nullable Runnable after, @Nullable UndoBar bar) {
        if (!allowMutation(row, true)) return;
        Context context = row.getContext();
        if (!Utils.runOnBackgroundThread(() -> {
            if (!asyncChangesAllowed()) {
                Utils.showToastLong(heldMessage());
                return;
            }
            ClearedFiles cleared = OnlineHistory.clearForUndo(context);
            Utils.runOnMainThread(() -> {
                if (cleared != null) {
                    list.setSummary(onlineHistorySummary(java.util.Collections.emptyList(), System.currentTimeMillis()));
                    if (after != null) after.run();
                    offerUndo(row, bar, L10n.t("Online history cleared."), cleared, OnlineHistory::putBack, () -> {
                        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
                        readSummary(list, () -> onlineHistorySummary(OnlineHistory.events(application), System.currentTimeMillis()));
                        if (after != null) after.run();
                    });
                } else {
                    Utils.showToastLong(L10n.t("Couldn't clear the online history. Try again."));
                }
            });
        })) {
            Utils.showToastLong(L10n.t("Couldn't clear the online history. Try again."));
        }
    }

    /**
     * The row saying how many of your stories have their viewers kept, and since when. Read off the
     * main thread, so it says so until it's read. Tapping it opens them on a page.
     */
    static Preference storyViewersRow(Context context) {
        Row row = new Row(context);
        row.setKey(STORY_VIEWERS_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("Story viewers"));
        row.setSummary(L10n.t("Reading the list…"));
        row.setOnPreferenceClickListener(tapped -> {
            StoryViewersPage.open(tapped.getContext(), tapped);
            return true;
        });
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!Utils.runOnBackgroundThread(() -> {
            String summary = storyViewersSummary(application, StoryViewers.summary(application, 0, java.util.Collections.emptyMap()));
            Utils.runOnMainThread(() -> row.setSummary(summary));
        })) {
            row.setSummary(storyViewersSummary(application, StoryViewers.summary(application, 0, java.util.Collections.emptyMap())));
        }
        return mark(row, SettingsIcons.UPDATES);
    }

    /** What the story viewers row says for [kept]. */
    static String storyViewersSummary(Context context, StoryViewers.Summary kept) {
        if (kept.stories.isEmpty()) {
            return L10n.t("Nothing here yet. With Keep story viewers on, open who viewed one of your stories "
                    + "in Instagram and the list is kept here.");
        }
        int flags = android.text.format.DateUtils.FORMAT_SHOW_DATE | android.text.format.DateUtils.FORMAT_ABBREV_MONTH;
        int count = kept.stories.size();
        return L10n.quantity(context, count,
                "%1$d story kept since %2$s. Tap to see who viewed it and who has no view recorded.",
                "%1$d stories kept since %2$s. Tap to see who viewed each one and who has no view recorded.",
                count, android.text.format.DateUtils.formatDateTime(context, kept.since, flags));
    }

    /** Forgets the story viewers off the main thread, says so, and empties [list]. */
    static void clearStoryViewers(Preference row, Preference list) {
        clearStoryViewers(row, list, null, null);
    }

    /**
     * {@link #clearStoryViewers(Preference, Preference)}, running [after] once they're gone and again
     * after Undo, which shows on [bar] when the list's own page has one, else under the settings.
     */
    static void clearStoryViewers(Preference row, Preference list, @Nullable Runnable after, @Nullable UndoBar bar) {
        if (!allowMutation(row, true)) return;
        Context context = row.getContext();
        if (!Utils.runOnBackgroundThread(() -> {
            if (!asyncChangesAllowed()) {
                Utils.showToastLong(heldMessage());
                return;
            }
            ClearedFiles cleared = StoryViewers.clearForUndo(context);
            Utils.runOnMainThread(() -> {
                if (cleared != null) {
                    list.setSummary(storyViewersSummary(context, StoryViewers.summary(context, 0, java.util.Collections.emptyMap())));
                    if (after != null) after.run();
                    offerUndo(row, bar, L10n.t("Story viewers cleared."), cleared, StoryViewers::putBack, () -> {
                        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
                        readSummary(list, () -> storyViewersSummary(application,
                                StoryViewers.summary(application, 0, java.util.Collections.emptyMap())));
                        if (after != null) after.run();
                    });
                } else {
                    Utils.showToastLong(L10n.t("Couldn't clear the story viewers. Try again."));
                }
            });
        })) {
            Utils.showToastLong(L10n.t("Couldn't clear the story viewers. Try again."));
        }
    }

    /**
     * The row naming the newest saved accounts. Read off the main thread, so it says so until it's
     * read. Tapping it opens them all on a page.
     */
    static Preference savedProfilesRow(Context context) {
        Row row = new Row(context);
        row.setKey(SAVED_PROFILES_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("Your saved profiles"));
        row.setSummary(L10n.t("Reading the list…"));
        row.setOnPreferenceClickListener(tapped -> {
            SavedProfilesPage.open(tapped.getContext(), tapped);
            return true;
        });
        readSavedProfiles(row);
        return mark(row, SettingsIcons.PERSON);
    }

    /**
     * The row showing the newest saved comments (#1243). Read off the main thread, so it says so until
     * it's read. Tapping it opens them all on a page.
     */
    static Preference savedCommentsRow(Context context) {
        Row row = new Row(context);
        row.setKey(SAVED_COMMENTS_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("Your saved comments"));
        row.setSummary(L10n.t("Reading the list…"));
        row.setOnPreferenceClickListener(tapped -> {
            SavedCommentsPage.open(tapped.getContext(), tapped);
            return true;
        });
        readSavedComments(row);
        return mark(row, SettingsIcons.COMMENTS);
    }

    /** How many of the newest waiting requests the settings row names. Its page has them all. */
    static final int SENT_REQUESTS_SHOWN = 3;

    /**
     * The row naming the newest follow requests still waiting, for the account signed in. Read off
     * the main thread, so it says so until it's read. Tapping it opens them all on a page.
     */
    static Preference sentRequestsRow(Context context) {
        Row row = new Row(context);
        row.setKey(SENT_REQUESTS_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("Your sent requests"));
        row.setSummary(L10n.t("Reading the list…"));
        row.setOnPreferenceClickListener(tapped -> {
            SentRequestsPage.open(tapped.getContext(), tapped);
            return true;
        });
        readSentRequests(row);
        return mark(row, SettingsIcons.PERSON);
    }

    /** Names the newest waiting requests on [row], read off the main thread. */
    static void readSentRequests(Preference row) {
        if (!Utils.runOnBackgroundThread(() -> {
            String summary = sentRequestsSummary(SentRequests.all(SentRequests.shownOwner()));
            Utils.runOnMainThread(() -> row.setSummary(summary));
        })) {
            row.setSummary(sentRequestsSummary(SentRequests.all(SentRequests.shownOwner())));
        }
    }

    /** What the Your sent requests row says for [requests], newest first. */
    static String sentRequestsSummary(List<SentRequests.Request> requests) {
        if (requests.isEmpty()) {
            return L10n.t("No requests waiting. With Sent follow requests on, a request you send, or one whose "
                    + "follow button you see, shows up here.");
        }
        StringBuilder text = new StringBuilder();
        int shown = 0;
        for (SentRequests.Request request : requests) {
            if (shown == SENT_REQUESTS_SHOWN) break;
            text.append('@').append(request.username).append('\n');
            shown++;
        }
        text.append(L10n.f("Tap to see all %1$d, or search them.", requests.size()));
        return text.toString().trim();
    }

    /** Forgets every account's waiting requests off the main thread, says so, and empties [list]. */
    static void clearSentRequests(Preference row, Preference list) {
        if (!allowMutation(row, true)) return;
        if (!Utils.runOnBackgroundThread(() -> {
            if (!asyncChangesAllowed()) {
                Utils.showToastLong(heldMessage());
                return;
            }
            ClearedFiles cleared = SentRequests.clearForUndo();
            Utils.runOnMainThread(() -> {
                if (cleared != null) {
                    list.setSummary(sentRequestsSummary(java.util.Collections.emptyList()));
                    offerUndo(row, null, L10n.t("Sent requests cleared."), cleared,
                            (context, held) -> SentRequests.putBack(held), () -> readSentRequests(list));
                } else {
                    Utils.showToastLong(L10n.t("Couldn't clear the sent requests. Try again."));
                }
            });
        })) {
            Utils.showToastLong(L10n.t("Couldn't clear the sent requests. Try again."));
        }
    }

    /** Forgets the profile history off the main thread, says so, and empties [list]. */
    static void clearProfileHistory(Preference row, Preference list) {
        clearProfileHistory(row, list, null, null);
    }

    /**
     * {@link #clearProfileHistory(Preference, Preference)}, running [after] once it's gone and again
     * after Undo, which shows on [bar] when the list's own page has one, else under the settings.
     */
    static void clearProfileHistory(Preference row, Preference list, @Nullable Runnable after, @Nullable UndoBar bar) {
        if (!allowMutation(row, true)) return;
        Context context = row.getContext();
        if (!Utils.runOnBackgroundThread(() -> {
            if (!asyncChangesAllowed()) {
                Utils.showToastLong(heldMessage());
                return;
            }
            ClearedFiles cleared = ProfileHistory.clearForUndo(context);
            Utils.runOnMainThread(() -> {
                ProfileHistoryPage.forgetPictures();
                if (cleared != null) {
                    list.setSummary(profileHistorySummary(java.util.Collections.emptyList(), System.currentTimeMillis()));
                    if (after != null) after.run();
                    offerUndo(row, bar, L10n.t("Profile history cleared."), cleared, ProfileHistory::putBack, () -> {
                        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
                        readSummary(list, () -> profileHistorySummary(ProfileHistory.past(application), System.currentTimeMillis()));
                        if (after != null) after.run();
                    });
                } else {
                    Utils.showToastLong(L10n.t("Couldn't clear the profile history. Try again."));
                }
            });
        })) {
            Utils.showToastLong(L10n.t("Couldn't clear the profile history. Try again."));
        }
    }

    /**
     * Instagram's font, the phone's or a font file (#166, #5). Choosing A font file opens the file
     * picker, and the choice is kept only once a picked file loads as a font.
     */
    FontRow fontRow(Context context) {
        FontRow row = new FontRow(context);
        row.setKey(Settings.FONT.key);
        row.setTitle(L10n.t("Font"));
        row.setDialogTitle(L10n.t("Font"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        FontChoice[] choices = FontChoice.values();
        CharSequence[] entries = new CharSequence[choices.length];
        CharSequence[] values = new CharSequence[choices.length];
        for (int i = 0; i < choices.length; i++) {
            entries[i] = fontLabel(choices[i]);
            values[i] = choices[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.FONT.savedValue().name());
        row.setOnPreferenceChangeListener((preference, value) -> {
            if (!FontChoice.FILE.name().equals(value)) return true;
            pickFont(PICK_FONT);
            return false;
        });
        return row;
    }

    /**
     * Where Instagram's emoji draw from (#166): the phone's, a free pack or an emoji font file.
     * Choosing a pack downloads it, and choosing a file opens the file picker. Either is kept only
     * once the font has color emoji, and until then the row keeps what it had.
     */
    EmojiRow emojiRow(Context context) {
        EmojiRow row = new EmojiRow(context);
        row.setKey(Settings.EMOJI_FONT.key);
        row.setTitle(L10n.t("Emoji pack"));
        row.setDialogTitle(L10n.t("Emoji pack"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EmojiChoice[] choices = EmojiChoice.values();
        CharSequence[] entries = new CharSequence[choices.length];
        CharSequence[] values = new CharSequence[choices.length];
        for (int i = 0; i < choices.length; i++) {
            entries[i] = emojiLabel(choices[i]);
            values[i] = choices[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.EMOJI_FONT.savedValue().name());
        row.setOnPreferenceChangeListener((preference, value) -> {
            EmojiChoice choice = emojiChoice(String.valueOf(value));
            if (choice == EmojiChoice.FILE) {
                pickFont(PICK_EMOJI);
                return false;
            }
            if (!choice.pack()) return true;
            downloadEmoji(choice);
            return false;
        });
        return row;
    }

    /**
     * Downloads [choice]'s pack off the main thread and keeps it the way a picked file is kept, then
     * saves the choice. The row keeps what it had until then. Choosing the pack already kept does nothing.
     */
    private void downloadEmoji(EmojiChoice choice) {
        Context context = getContext();
        if (context == null || documentRequest != 0 || changingConfiguration || ExportStatus.CONFIGURATION.active()
                || Fonts.importActive()) return;
        if (!allowMutation() || EmojiFonts.keeps(context, choice)) return;
        if (MessagesLock.locked()) {
            Activity activity = getActivity();
            if (activity != null) MessagesLock.confirmThen(activity, () -> downloadEmoji(choice));
            return;
        }
        long token = Fonts.beginImport();
        if (token == 0) {
            Utils.showToastLong(L10n.t("Couldn't start that. Try again."));
            return;
        }
        Context application = context.getApplicationContext() == null ? context : context.getApplicationContext();
        long revision = Settings.EMOJI_FONT.savedRevision();
        Utils.showToastShort(L10n.t("Downloading the emoji..."));
        showConfiguration();
        if (!Utils.runOnBackgroundThread(() -> {
            Fonts.Prepared prepared = null;
            FontResult result;
            try {
                prepared = EmojiFonts.download(application, choice);
                result = prepared == null ? new FontResult(PICK_EMOJI, FontVerdict.UNREACHED, null)
                        : installPickedFont(application, PICK_EMOJI, choice, token, revision, prepared, null);
            } catch (Exception failure) {
                Logger.printInfo(() -> "Emoji: couldn't keep the " + choice + " pack", failure);
                result = new FontResult(PICK_EMOJI, FontVerdict.UNREACHED, null);
            } finally {
                if (prepared != null) prepared.close();
                Fonts.finishImport(token);
            }
            FontResult finished = result;
            Utils.runOnMainThread(() -> fontFinished(finished));
        })) {
            Fonts.finishImport(token);
            showConfiguration();
            Utils.showToastLong(L10n.t("Couldn't start that. Try again."));
        }
    }

    @Override
    protected void updatePreferenceAvailability(Preference preference, Setting<?> setting) {
        super.updatePreferenceAvailability(preference, setting);
        if ((setting == Settings.FONT || setting == Settings.STORY_FONTS || setting == Settings.STORY_EMOJI
                || setting == Settings.EMOJI_FONT || setting == Settings.IOS_SHARED_POST_FONT)
                && (Fonts.importActive() || documentRequest != 0)) {
            preference.setEnabled(false);
        }
        if (resumingFromOverview && setting == BaseSettings.PAUSED) preference.setEnabled(false);
        // The shortcut chat's tab waits, greyed, until a chat is picked on the account in front (discussion #988).
        if (setting == Settings.SHORTCUT_CHAT_TAB_TARGET && !ShortcutChat.isSet()) preference.setEnabled(false);
        if (setting == Settings.SETTINGS_SHORTCUT || setting == Settings.SETTINGS_LOGO_PRESS
                || setting == Settings.HIDE_MENU_ROW) {
            // The last way into HushGram still on stays on, greyed out under a line saying why.
            boolean last = SettingsEntry.isLastWayIn(setting);
            if (last) preference.setEnabled(false);
            preference.setSummary(last ? L10n.t("The last way into these settings stays on.") : wayInSummary(setting));
        } else if (setting == Settings.FILL_REEL_SCREEN) {
            // Show the whole reel wins over it, and with descriptions behind the info button nothing said so (#755).
            preference.setSummary(Settings.FIT_REEL_SCREEN.savedValue()
                    ? L10n.t("Turn off Show the whole reel to use this choice.")
                    : ReelsCategory.fillSummary());
        } else if (setting == Settings.FEED_SEEK_TIME_TOP) {
            // Time under the tags button wins over it, so the row says which switch to turn off (#788).
            preference.setSummary(Settings.FEED_SEEK_TIME_UNDER_TAGS.savedValue()
                    ? L10n.t("Turn off Time under the tags button to use this choice.")
                    : FeedCategory.timeTopSummary());
        } else if (setting == Settings.SEARCH_DATE_FROM || setting == Settings.SEARCH_DATE_TO) {
            // A restored backup changes the day under the row, so it shows the one now saved (#898).
            preference.setSummary(SearchDates.label(((StringSetting) setting).savedValue()));
        } else if (setting == Settings.HIDDEN_MESSAGE_BOX_BUTTONS) {
            // Gallery and microphone in the plus menu changes what the bar shows, so its flip redoes this.
            preference.setSummary(messageBoxSummary(Settings.HIDDEN_MESSAGE_BOX_BUTTONS.savedValue()));
        } else if (setting == Settings.SPEED_STEP_LIST) {
            // A restored backup changes the speeds under the row, so it lists the ones now saved (#990).
            preference.setSummary(speedStepsSummary(Settings.SPEED_STEP_LIST.savedValue()));
        } else if (setting == Settings.FEED_HEADER_LINE_HIDDEN || setting == Settings.REEL_HEADER_LINE_HIDDEN) {
            // A restored backup changes the pick under the row, so it shows the one now saved (#771).
            preference.setSummary(headerLineSummary(((StringSetting) setting).savedValue()));
        } else if (preference instanceof FileNameRow) {
            // Name saves by account and post time leaves the template only the saves it can't name.
            preference.setSummary(fileNameSummary(FileNameTemplate.sanitize(((FileNameRow) preference).getText())));
        } else if (preference instanceof FolderRow) {
            // One album for photos and videos moves the videos, so the folder rows say where they go now.
            ((FolderRow) preference).showWhere();
        } else if (preference instanceof SliderRow) {
            ((SliderRow) preference).showSummary(setting.isAvailable() ? null : sliderReason(setting));
        } else if (preference instanceof PlaybackQualityRow) {
            ((PlaybackQualityRow) preference).showSummary();
        } else if (preference instanceof TapToPlayScopeRow) {
            ((TapToPlayScopeRow) preference).showSummary();
        } else if (preference instanceof CallBlockModeRow) {
            ((CallBlockModeRow) preference).showSummary();
        } else if (preference instanceof ReelTapChoiceRow) {
            ((ReelTapChoiceRow) preference).showSummary();
        } else if (preference instanceof BurnInGuardRow) {
            ((BurnInGuardRow) preference).showSummary();
        } else if (preference instanceof BurnInWaitRow) {
            ((BurnInWaitRow) preference).showSummary();
        } else if (preference instanceof HistoryDaysRow) {
            ((HistoryDaysRow) preference).showSummary();
        } else if (preference instanceof ScrollBreakRow) {
            ((ScrollBreakRow) preference).showSummary();
        } else if (preference instanceof StoryTimeModeRow) {
            ((StoryTimeModeRow) preference).showSummary();
        } else if (preference instanceof StoryMentionsLookRow) {
            ((StoryMentionsLookRow) preference).showSummary();
        } else if (preference instanceof ChoiceRow) {
            ((ChoiceRow<?>) preference).showSummary();
        } else if (preference instanceof FollowLabelPlaceRow) {
            ((FollowLabelPlaceRow) preference).showSummary();
        } else if (preference instanceof HiddenBarsRow) {
            ((HiddenBarsRow) preference).showSummary();
        } else if (preference instanceof StartTabRow) {
            ((StartTabRow) preference).showSummary();
        } else if (preference instanceof HomeSwipeRow) {
            ((HomeSwipeRow) preference).showSummary();
        } else if (preference instanceof TabBarLayoutRow) {
            ((TabBarLayoutRow) preference).showSummary();
        } else if (preference instanceof FontRow) {
            ((FontRow) preference).showSummary();
        } else if (preference instanceof EmojiRow) {
            ((EmojiRow) preference).showSummary();
        } else if (preference instanceof LockDelayRow) {
            ((LockDelayRow) preference).showSummary();
        } else if (preference instanceof UnlockWithRow) {
            ((UnlockWithRow) preference).showSummary();
        } else if (preference instanceof StoryRingRow) {
            ((StoryRingRow) preference).showSummary();
        } else if (preference instanceof StoryRingColorRow) {
            ((StoryRingColorRow) preference).showSummary();
        } else if (preference instanceof StoryRingThicknessRow) {
            ((StoryRingThicknessRow) preference).showSummary();
        } else if (preference instanceof StoryRingCustomRow) {
            ((StoryRingCustomRow) preference).showSummary();
        } else if (preference instanceof GlassTintCustomRow) {
            ((GlassTintCustomRow) preference).showSummary();
        } else if (preference instanceof LikeAnimationRow) {
            ((LikeAnimationRow) preference).showSummary();
        } else if (preference instanceof GlassReelsHideRow) {
            ((GlassReelsHideRow) preference).showSummary();
        } else if (preference instanceof AppIconRow) {
            ((AppIconRow) preference).showSummary();
        } else if (preference instanceof SettingsLanguageRow) {
            ((SettingsLanguageRow) preference).showSummary();
        }
        holdLocked(preference);
    }

    /** The quality rows' and the ring size's summaries are sentences of their own rather than the chosen entry. */
    @Override
    protected void updateListPreferenceSummary(ListPreference listPreference, Setting<?> setting) {
        if (listPreference instanceof NavigationRow) {
            ((NavigationRow) listPreference).showSummary();
        } else if (listPreference instanceof QualityRow) {
            ((QualityRow) listPreference).showSummary();
        } else if (listPreference instanceof PlaybackQualityRow) {
            ((PlaybackQualityRow) listPreference).showSummary();
        } else if (listPreference instanceof TapToPlayScopeRow) {
            ((TapToPlayScopeRow) listPreference).showSummary();
        } else if (listPreference instanceof CallBlockModeRow) {
            ((CallBlockModeRow) listPreference).showSummary();
        } else if (listPreference instanceof ReelTapChoiceRow) {
            ((ReelTapChoiceRow) listPreference).showSummary();
        } else if (listPreference instanceof StoryTimeModeRow) {
            ((StoryTimeModeRow) listPreference).showSummary();
        } else if (listPreference instanceof StoryMentionsLookRow) {
            ((StoryMentionsLookRow) listPreference).showSummary();
        } else if (listPreference instanceof HistoryDaysRow) {
            ((HistoryDaysRow) listPreference).showSummary();
        } else if (listPreference instanceof ChoiceRow) {
            ((ChoiceRow<?>) listPreference).showSummary();
        } else if (listPreference instanceof FollowLabelPlaceRow) {
            ((FollowLabelPlaceRow) listPreference).showSummary();
        } else if (listPreference instanceof HiddenBarsRow) {
            ((HiddenBarsRow) listPreference).showSummary();
        } else if (listPreference instanceof StartTabRow) {
            ((StartTabRow) listPreference).showSummary();
        } else if (listPreference instanceof HomeSwipeRow) {
            ((HomeSwipeRow) listPreference).showSummary();
        } else if (listPreference instanceof TabBarLayoutRow) {
            ((TabBarLayoutRow) listPreference).showSummary();
        } else if (listPreference instanceof FontRow) {
            ((FontRow) listPreference).showSummary();
        } else if (listPreference instanceof EmojiRow) {
            ((EmojiRow) listPreference).showSummary();
        } else if (listPreference instanceof LockDelayRow) {
            ((LockDelayRow) listPreference).showSummary();
        } else if (listPreference instanceof UnlockWithRow) {
            ((UnlockWithRow) listPreference).showSummary();
        } else if (listPreference instanceof StoryRingRow) {
            ((StoryRingRow) listPreference).showSummary();
        } else if (listPreference instanceof StoryRingColorRow) {
            ((StoryRingColorRow) listPreference).showSummary();
        } else if (listPreference instanceof StoryRingThicknessRow) {
            ((StoryRingThicknessRow) listPreference).showSummary();
        } else if (listPreference instanceof LikeAnimationRow) {
            ((LikeAnimationRow) listPreference).showSummary();
        } else if (listPreference instanceof GlassReelsHideRow) {
            ((GlassReelsHideRow) listPreference).showSummary();
        } else if (listPreference instanceof AppIconRow) {
            ((AppIconRow) listPreference).showSummary();
        } else if (listPreference instanceof SettingsLanguageRow) {
            ((SettingsLanguageRow) listPreference).showSummary();
        } else {
            super.updateListPreferenceSummary(listPreference, setting);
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

    @Override
    protected CharSequence initializationErrorTitle(@Nullable Context context) {
        return L10n.t(context, "HushGram settings couldn't open");
    }
}
