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
import android.view.View;
import android.widget.AbsListView;
import android.widget.ListView;

import androidx.annotation.Nullable;

import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.instagram.direct.ChatAccounts;
import app.hushgram.extension.instagram.direct.ChatBackground;
import app.hushgram.extension.instagram.direct.ChatLocks;
import app.hushgram.extension.instagram.direct.MessagesLock;
import app.hushgram.extension.instagram.direct.PinLock;
import app.hushgram.extension.instagram.direct.ShortcutChat;
import app.hushgram.extension.instagram.explore.SearchDates;
import app.hushgram.extension.instagram.misc.CustomIcon;
import app.hushgram.extension.instagram.stories.SharedPostLook;
import app.hushgram.extension.instagram.stories.StoryEmoji;
import app.hushgram.extension.instagram.stories.StoryFonts;
import app.hushgram.extension.instagram.misc.EmojiChoice;
import app.hushgram.extension.instagram.misc.EmojiFonts;
import app.hushgram.extension.instagram.misc.FontChoice;
import app.hushgram.extension.instagram.misc.Fonts;
import app.hushgram.extension.instagram.download.FileNameTemplate;
import app.hushgram.extension.instagram.download.SaveControl;
import app.hushgram.extension.instagram.download.SaveLeftovers;
import app.hushgram.extension.instagram.download.SaveTree;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.Setting;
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
public final class HushgramPreferenceFragment extends PageNavigationAndLock {
    /** The English of the row listing what Pause can't reach, and its key in {@link L10n}. */
    static final String STAYS_WHILE_PAUSED = "Stays in while paused";
    /** Framework fragment callbacks run on the main thread. Never reuse a code across pages. */
    private static int documentSequence = PICK_FONT;

    {
        // The rows look settings up by key (Setting.getSettingFromPath), which finds only settings
        // already built: build them all, as reading any one did while Settings was one class.
        Settings.buildAll();
    }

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
        // The rows features register from their own folders, at the end of the categories they name.
        RegisteredFamily.addRowsTo(screen, context);
        CategoryGroups.arrange(screen);
        groupLabels.clear();
        for (int group = 0; group < CategoryGroups.COUNT; group++) groupLabels.add(CategoryGroups.label(context, group));

        // Outside every category, like Support HushGram below it. Every row counts toward the
        // switches it lists, the ones a folded category or a search keeps off the screen too.
        Row bug = report = new Row(context);
        bug.setKey(REPORT_ROW_KEY);
        bug.setTitle(L10n.t("Report a problem"));
        bug.setSummary(L10n.t("Opens a GitHub report with your versions and settings filled in. Add what happened."));
        bug.explained = bug.getSummary();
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
        List<RegisteredFamily> registered = RegisteredFamily.inThisBuild();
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
                if (Settings.HIDDEN_TAB_BADGES.key.equals(key)) aliases.append(" badge badges dot dots count notification");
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
                if (Settings.DOWNLOAD_PROGRESS_RING.key.equals(key)) aliases.append(" ring circle spinner percent");
                // The log's Saving now tab is the download queue (#792).
                if (DOWNLOAD_LOG_ROW.equals(key)) {
                    aliases.append(' ').append(L10n.t("Saving now")).append(" queue waiting running cancel history");
                }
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
                if (Settings.FEED_CAPTION_IN_PLACE.key.equals(key) || Settings.REEL_CAPTION_IN_PLACE.key.equals(key)) {
                    aliases.append(" caption captions more expand inline comments");
                }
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
                    belongs |= family == PatchFamily.ROUNDED_POST_CORNERS && (Settings.ROUNDED_CORNER_SIZE.key.equals(key)
                            || Settings.INSET_ROUNDED_MEDIA.key.equals(key));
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
                    belongs |= family == PatchFamily.SHARED_POST_LOOK && (Settings.IOS_SHARED_POST_SHADOW.key.equals(key)
                            || Settings.IOS_SHARED_POST_NAME_SIZE.key.equals(key));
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
                    belongs |= family == PatchFamily.REEL_DOWNLOAD && Settings.TRANSCRIPT_IN_REEL_MENU.key.equals(key);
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
                            || Settings.HOME_HEADER_BUTTONS_SIDE.key.equals(key)
                            || Settings.HIDDEN_TAB_BADGES.key.equals(key));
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
                    belongs |= family == PatchFamily.POST_PRIORITY && Settings.POST_PRIORITY_ACCOUNTS.key.equals(key);
                    belongs |= family == PatchFamily.SWITCHER_ACCOUNTS
                            && (Settings.SWITCHER_HIDDEN_ACCOUNTS.key.equals(key) || SHOW_HIDDEN_ACCOUNTS_ROW.equals(key));
                    belongs |= family == PatchFamily.VOICE_CHANGER && Settings.VOICE_CHANGER_VOICE.key.equals(key);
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
                            || family == PatchFamily.VIDEO_DOWNLOAD) && (Settings.DOWNLOAD_BUTTON_TICK.key.equals(key)
                            || Settings.DOWNLOAD_PROGRESS_RING.key.equals(key));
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
                // A registered family's patch name finds its switches, as an enum family's does above.
                for (RegisteredFamily family : registered) {
                    if (family.switches.stream().anyMatch(setting -> setting.key.equals(key))) {
                        aliases.append(' ').append(family.patchName);
                    }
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

    @Override protected void updateUIToSettingValues() {
        restoreSearchRows();
        try { super.updateUIToSettingValues(); } finally { showGhostMode(); filterSettings(); }
    }

    @Override protected void updateUIAvailability() {
        availabilityRefreshesForTests++;
        restoreSearchRows();
        try { super.updateUIAvailability(); } finally { showGhostMode(); showLikePicture(); showChatBackground(); filterSettings(); }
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

    @Override
    protected void onRestartPendingChanged() {
        Preference card = statusCard;
        Context context = getContext();
        if (card != null && context != null) showStatus(card, context);
        showRestart();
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

    @Override
    protected CharSequence initializationErrorTitle(@Nullable Context context) {
        return L10n.t(context, "HushGram settings couldn't open");
    }
}
