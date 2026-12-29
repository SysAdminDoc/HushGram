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
import android.preference.TwoStatePreference;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.ListAdapter;
import android.widget.ListView;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import app.hushgram.extension.instagram.direct.OnlineHistory;
import app.hushgram.extension.instagram.misc.HeaderPicture;
import app.hushgram.extension.instagram.stories.StoryViewers;
import app.hushgram.extension.instagram.misc.Fonts;
import app.hushgram.extension.instagram.profile.SentRequests;
import app.hushgram.extension.instagram.download.SaveTree;
import app.hushgram.extension.instagram.download.ProfileHistory;
import app.hushgram.extension.instagram.download.ViewingHistory;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.EnumSetting;
import app.hushgram.extension.shared.settings.StringSetting;
import app.hushgram.extension.shared.settings.preference.AbstractPreferenceFragment;

/**
 * The history rows with their Clear rows, the risk notice, the suspended account section, resetting a page,
 * Settings Meta can see, restarting, and the save folders and pictures: a layer of {@link
 * HushgramPreferenceFragment}, which extends it through the layers below, so these members are still the
 * fragment's to every caller. Split from the fragment by topic; a member that a layer above uses sits up
 * there with it.
 */
@SuppressWarnings("deprecation")
abstract class HistoryAndMetaPage extends LockAndChatRows {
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
    /** Settings Meta can see, between Import and If your account gets suspended (#1094). */
    private static final int META_ORDER = Integer.MAX_VALUE / 2 - 3;
    static final String VIEWING_HISTORY_ROW = "hushgram_viewing_history_row";
    static final String PROFILE_HISTORY_ROW = "hushgram_profile_history_row";
    static final String ONLINE_HISTORY_ROW = "hushgram_online_history_row";
    static final String STORY_VIEWERS_ROW = "hushgram_story_viewers_row";
    /** The row listing the follow requests still waiting, and the row that forgets them. */
    static final String SENT_REQUESTS_ROW = "hushgram_sent_requests_row";
    static final int PICK_SAVE_FOLDER = 0x4850;
    static final int PICK_COMMENT_FOLDER = 0x4860;
    static final int PICK_CHAT_PHOTO_FOLDER = 0x4861;
    static final int PICK_CHAT_VIDEO_FOLDER = 0x4862;
    static final int PICK_CHAT_VOICE_FOLDER = 0x4863;
    /** Set while Reset to defaults or its Undo saves, so a second tap waits for the first. */
    boolean resetting;
    /** The last expanded section, used to return to it after a restart. */
    @Nullable String lastCategory;
    /** Where the list of categories was when a page opened, for Back to put it there again. */
    int overviewPosition = -1;
    int overviewTop;
    @Nullable Row headerPicture;
    @Nullable Row removeHeaderPicture;

    /** The list where it was when a page opened, or else at [anchor], the row that opened it. */
    void backToOverview(@Nullable Preference anchor) {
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
    void holdFocusForPage() {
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
    void toPageTop(ListView list) {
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
    void focusPage() {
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
    void saveForReset(Map<Setting<?>, Object> values, PreferenceCategory page, boolean undo, int kept,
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
    static StringSetting folderPlace(int request) {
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

    static final String CUSTOM_ICON_KEY = "hushgram_custom_icon";
    static final String HEADER_PICTURE_KEY = "hushgram_header_picture_row";
    static final String REMOVE_HEADER_PICTURE_KEY = "hushgram_remove_header_picture";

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

    /**
     * Copies the picked picture into Instagram's files off the main thread. The name is saved before
     * the copy moves in and put back if it can't, so the row and the copy never disagree.
     */
    void keepHeaderPicture(@Nullable Uri uri) {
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
    void dismissRiskNotice() {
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
    Heading suspendedSection(Context context, PreferenceScreen screen) {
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
    void buildMetaPage(Context context) {
        Row entry = metaEntry = new Row(context);
        entry.setKey(META_PAGE_KEY);
        entry.setTitle(L10n.t("Settings Meta can see"));
        entry.setSummary(L10n.t("Every switch with the red ! in one list, each with the category it's in."));
        entry.explained = entry.getSummary();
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
        // It acts the moment it's tapped, with Undo under the page, so no chevron.
        off.actsAtOnce = true;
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
    void openMeta() {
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
    boolean closeMeta() {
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
    final AbstractPreferenceFragment.RestartFeedbackPresenter restartFeedback = (shown, message) -> {
        ListView list = listView();
        if (restartActionAvailable() && list != null) {
            list.announceForAccessibility(message);
        } else {
            Utils.showToastLong(message.toString());
        }
    };

    /** The Material theme every row and dialog on this screen is built with: the light one under the light look. */
    static Context themed(Context base) {
        return new ContextThemeWrapper(base, ScreenColors.themeFor(base));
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
}
