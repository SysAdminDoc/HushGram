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
import android.content.Context;
import android.net.Uri;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.SwitchPreference;
import android.text.InputFilter;
import android.util.TypedValue;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

import app.hushgram.extension.instagram.direct.ChatAccounts;
import app.hushgram.extension.instagram.direct.ChatBackground;
import app.hushgram.extension.instagram.direct.ChatLocks;
import app.hushgram.extension.instagram.direct.MessageBox;
import app.hushgram.extension.instagram.direct.MessagesLock;
import app.hushgram.extension.instagram.explore.SearchDates;
import app.hushgram.extension.instagram.feed.LikePicture;
import app.hushgram.extension.instagram.feed.HeaderLine;
import app.hushgram.extension.instagram.feed.MenuItems;
import app.hushgram.extension.instagram.feed.PeekItems;
import app.hushgram.extension.instagram.comment.CommentMenuItems;
import app.hushgram.extension.instagram.misc.HeaderPicture;
import app.hushgram.extension.instagram.stories.SharedPostLook;
import app.hushgram.extension.instagram.stories.StoryEmoji;
import app.hushgram.extension.instagram.stories.StoryFonts;
import app.hushgram.extension.instagram.profile.ProfileTabs;
import app.hushgram.extension.instagram.misc.EmojiChoice;
import app.hushgram.extension.instagram.misc.EmojiFonts;
import app.hushgram.extension.instagram.misc.FontChoice;
import app.hushgram.extension.instagram.misc.Fonts;
import app.hushgram.extension.instagram.download.ReelSpeedButton;
import app.hushgram.extension.instagram.download.SaveControl;
import app.hushgram.extension.instagram.download.SaveLeftovers;
import app.hushgram.extension.instagram.download.SaveTree;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.StringSetting;
import app.hushgram.extension.shared.settings.preference.AbstractPreferenceFragment;
import app.hushgram.extension.shared.settings.preference.ExportStatus;

/**
 * The like picture, chat background and settings header pictures, picked fonts, Reset all, and the pickers
 * that choose several things (Ghost mode, speed steps, the line under names, menus, tabs): a layer of
 * {@link HushgramPreferenceFragment}, which extends it through the layers below, so these members are still
 * the fragment's to every caller. Split from the fragment by topic; a member that a layer above uses sits
 * up there with it.
 */
@SuppressWarnings("deprecation")
abstract class PicturesAndPickers extends HistoryAndMetaPage {
    static final int PICK_FONT = 0x484d;
    static final int PICK_STORY_FONT = 0x484e;
    static final int PICK_STORY_EMOJI = 0x484f;
    static final int PICK_EMOJI = 0x4851;
    static final int PICK_SHARED_POST_FONT = 0x4857;
    /** Ghost mode's switch, and the switches it turns, both set once the page is built. */
    @Nullable SwitchPreference ghostMode;
    List<BooleanSetting> ghostSwitches = new ArrayList<>();
    /** The row under Ghost mode that picks which switches it turns (#251), and each switch's title by key. */
    @Nullable Row ghostPicks;
    final Map<String, CharSequence> ghostNames = new HashMap<>();
    @Nullable Row likePicture;
    @Nullable Row removeLikePicture;
    /** Chat background's rows (#949), and the chat and account a picture being picked is for: null for every chat. */
    @Nullable Row chatBackground;
    @Nullable Row chatBackgroundHere;
    @Nullable Row removeChatBackground;

    /**
     * Ghost mode shows on only while every switch it turns is on, whichever way they got there, and
     * the row under it names the ones it turns.
     */
    void showGhostMode() {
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
    void keepLikePicture(@Nullable Uri uri) {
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
    void keepChatBackground(@Nullable Uri uri, @Nullable ChatLocks.Chat chat, @Nullable String account) {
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
    void keepSettingsLogo(@Nullable Uri uri) {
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

    /** The picker's answer [tree]: kept, and said where saves go now, or said it couldn't be. */
    void keepSaveFolder(@Nullable Uri tree, StringSetting place) {
        Context context = getContext();
        if (context == null || !allowMutation()) return;
        if (!SaveTree.keep(context, tree, place)) {
            Utils.showToastLong(L10n.t("Couldn't use that folder. Saves go where they did."));
            return;
        }
        Utils.showToastShort(L10n.f("Folder set to %1$s.", L10n.isolate(SaveTree.label(context, tree))));
    }

    static boolean isFontRequest(int request) {
        return request == PICK_FONT || request == PICK_STORY_FONT || request == PICK_STORY_EMOJI || request == PICK_EMOJI
                || request == PICK_SHARED_POST_FONT;
    }

    static Setting<?> fontSetting(int request) {
        return request == PICK_FONT ? Settings.FONT : request == PICK_STORY_FONT ? Settings.STORY_FONTS
                : request == PICK_EMOJI ? Settings.EMOJI_FONT : request == PICK_SHARED_POST_FONT ? Settings.IOS_SHARED_POST_FONT
                : Settings.STORY_EMOJI;
    }

    /** UNREACHED: an emoji pack that couldn't be downloaded, or wasn't the exact file it names. */
    enum FontVerdict { SAVED, INVALID, UNREACHED, HELD, STALE, SAVE_FAILED }

    static final class FontResult {
        final int request;
        final FontVerdict verdict;
        @Nullable final String name;

        FontResult(int request, FontVerdict verdict, @Nullable String name) {
            this.request = request;
            this.verdict = verdict;
            this.name = name;
        }
    }

    /** [emoji] is what the Emoji pack row saves for PICK_EMOJI: the pack downloaded, or FILE for a picked file. */
    static FontResult installPickedFont(Context context, int request, EmojiChoice emoji, long token, long revision,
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
}
