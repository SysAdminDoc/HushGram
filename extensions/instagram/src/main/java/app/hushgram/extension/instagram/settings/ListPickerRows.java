/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.hardware.biometrics.BiometricManager;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.SwitchPreference;
import android.preference.TwoStatePreference;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import androidx.annotation.Nullable;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;

import app.hushgram.extension.instagram.direct.CallVoice;
import app.hushgram.extension.instagram.direct.HeaderMenu;
import app.hushgram.extension.instagram.direct.LockDelay;
import app.hushgram.extension.instagram.direct.MessagesLock;
import app.hushgram.extension.instagram.direct.PinLock;
import app.hushgram.extension.instagram.feed.CaptionLines;
import app.hushgram.extension.instagram.feed.FeedSeekShape;
import app.hushgram.extension.instagram.feed.OverlayLook;
import app.hushgram.extension.instagram.feed.SeekShape;
import app.hushgram.extension.instagram.misc.NotificationGroups;
import app.hushgram.extension.instagram.misc.SettingsRows;
import app.hushgram.extension.instagram.share.ShareSheetActions;
import app.hushgram.extension.instagram.stories.StoryButtonsPlace;
import app.hushgram.extension.instagram.stories.StorySeekBarPosition;
import app.hushgram.extension.instagram.stories.StoryCommentLine;
import app.hushgram.extension.instagram.stories.StoryControlsSpacing;
import app.hushgram.extension.instagram.stories.StoryRingColor;
import app.hushgram.extension.instagram.stories.StoryRingSize;
import app.hushgram.extension.instagram.stories.StoryRingThickness;
import app.hushgram.extension.instagram.stories.StoryMentionsLook;
import app.hushgram.extension.instagram.stories.StoryTimeMode;
import app.hushgram.extension.instagram.profile.FollowLabelPlace;
import app.hushgram.extension.instagram.profile.NotificationKinds;
import app.hushgram.extension.instagram.misc.CustomAccent;
import app.hushgram.extension.instagram.reels.HiddenBars;
import app.hushgram.extension.instagram.reels.HomeButtonsSide;
import app.hushgram.extension.instagram.reels.TabBadges;
import app.hushgram.extension.instagram.feed.HomeSwipe;
import app.hushgram.extension.instagram.reels.TabBarLayoutChoice;
import app.hushgram.extension.instagram.reels.TabOrder;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.EnumSetting;
import app.hushgram.extension.shared.settings.preference.AbstractPreferenceFragment;

/**
 * Rows that open a list to pick from (share sheet buttons, Instagram's settings rows, notification channels
 * and kinds, tab order, the chat header menu) and the story and seek bar look rows: a layer of {@link
 * HushgramPreferenceFragment}, which extends it through the layers below, so these members are still the
 * fragment's to every caller. Split from the fragment by topic; a member that a layer above uses sits up
 * there with it.
 */
@SuppressWarnings("deprecation")
abstract class ListPickerRows extends LookAndGlassRows {
    /** A deferred callback must save successfully before it presents a new value. */
    static <T> boolean saveDeferred(Preference row, Setting<T> setting, T value) {
        if (!allowMutation(row, true)) return false;
        Object before = setting.savedValue();
        AbstractPreferenceFragment.noteRunningValue(setting, before);
        boolean saved = setting.save(value);
        boolean persistent = row.isPersistent();
        row.setPersistent(false);
        try {
            if (row instanceof TwoStatePreference) ((TwoStatePreference) row).setChecked(Boolean.TRUE.equals(setting.savedValue()));
            else if (row instanceof ListPreference) ((ListPreference) row).setValue(setting.savedValue().toString());
        } finally {
            row.setPersistent(persistent);
        }
        if (!saved) Utils.showToastShort(L10n.t("Couldn't finish that change. Showing what's saved."));
        else {
            HushgramPreferenceFragment owner = mutationOwner(row);
            if (owner != null) owner.noteRestartPending(setting, before);
        }
        return saved;
    }

    /**
     * A lock's switch. Turning it off while Instagram is locked asks the phone's lock first, so the
     * switch can't be used to get around it.
     */
    static SwitchPreference lockToggle(Context context, BooleanSetting setting, String title, String summary) {
        SwitchPreference row = toggle(context, setting, title, summary);
        row.setOnPreferenceChangeListener((preference, value) -> {
            Activity activity = activityOf(preference.getContext());
            if (Boolean.TRUE.equals(value)) {
                MessagesLock.openUntilLeft();
                return true;
            }
            if (PinLock.protects()) {
                // With a PIN, turning a lock off always asks it, and with nothing to ask it stays on.
                if (activity != null) {
                    MessagesLock.confirmPinThen(activity, () -> saveDeferred(preference, setting, false));
                }
                return false;
            }
            if (!MessagesLock.locked() || activity == null) return true;
            MessagesLock.confirmThen(activity, () -> saveDeferred(preference, setting, false));
            return false;
        });
        return row;
    }

    /**
     * How long after you leave Instagram the locks lock again; its summary says what the choice does.
     * With a PIN behind the locks, a longer wait weakens them, so it asks the PIN every time, as
     * switching a lock off does, even in a session already unlocked (audit 2026-10-12). Nothing is
     * saved until the PIN is right, and a shorter wait takes effect at once.
     */
    static LockDelayRow lockDelayRow(Context context) {
        LockDelayRow row = new LockDelayRow(context);
        row.setKey(Settings.LOCK_AGAIN.key);
        row.setTitle(L10n.t("Lock again"));
        row.setDialogTitle(L10n.t("Lock again"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        LockDelay[] delays = LockDelay.values();
        CharSequence[] entries = new CharSequence[delays.length];
        CharSequence[] values = new CharSequence[delays.length];
        for (int i = 0; i < delays.length; i++) {
            entries[i] = lockDelayLabel(delays[i]);
            values[i] = delays[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.LOCK_AGAIN.savedValue().name());
        row.setOnPreferenceChangeListener((preference, value) -> {
            LockDelay target = LockDelayRow.delayOf(value);
            LockDelayRow delayRow = (LockDelayRow) preference;
            if (target.millis <= LockDelayRow.delayOf(delayRow.getValue()).millis || !PinLock.protects()) return true;
            Activity activity = activityOf(preference.getContext());
            if (activity != null) MessagesLock.confirmPinThen(activity, () -> saveDeferred(delayRow, Settings.LOCK_AGAIN, target));
            return false;
        });
        return row;
    }

    /** Why Fingerprint or face only can't be chosen, from BiometricManager's [state]. */
    static String noBiometrics(int state) {
        if (state == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
            return L10n.t("Add a fingerprint or face in your phone's settings first.");
        }
        if (state == BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE) {
            return L10n.t("This phone has no fingerprint or face unlock to use.");
        }
        return L10n.t("Your phone won't let HushGram use your fingerprint or face right now. Check its fingerprint and face settings.");
    }

    /** What the list calls [delay]. */
    static String lockDelayLabel(LockDelay delay) {
        switch (delay) {
            case ONE_MINUTE: return L10n.t("After 1 minute");
            case FIVE_MINUTES: return L10n.t("After 5 minutes");
            case FIFTEEN_MINUTES: return L10n.t("After 15 minutes");
            case ONE_HOUR: return L10n.t("After 1 hour");
            default: return L10n.t("Right away");
        }
    }

    @Nullable
    static Activity activityOf(Context context) {
        for (Context at = context; at != null; at = at instanceof android.content.ContextWrapper
                ? ((android.content.ContextWrapper) at).getBaseContext() : null) {
            if (at instanceof Activity) return (Activity) at;
        }
        return null;
    }

    /** The row that opens the list of the share sheet's round buttons. Its summary names the ones left off. */
    Row shareSheetButtonsRow(Context context) {
        Row row = new Row(context);
        row.setKey(Settings.HIDDEN_SHARE_SHEET_BUTTONS.key);
        row.setPersistent(false);
        row.setTitle(L10n.t("Buttons on the share sheet"));
        row.setSummary(shareSheetButtonsSummary(Settings.HIDDEN_SHARE_SHEET_BUTTONS.savedValue()));
        row.setOnPreferenceClickListener(tapped -> {
            showShareSheetButtons(row);
            return true;
        });
        return row;
    }

    /** What the buttons left off in [saved] mean, for the row's summary. */
    static String shareSheetButtonsSummary(String saved) {
        Set<String> hidden = ShareSheetActions.hidden(saved);
        if (hidden.isEmpty()) return L10n.t("Every button under the people on the share sheet shows. Untick the ones you don't use.");
        List<String> labels = new ArrayList<>();
        for (String action : ShareSheetActions.ACTIONS) {
            if (hidden.contains(action)) labels.add(L10n.isolate(shareSheetButtonLabel(action)));
        }
        String left = String.join(", ", labels);
        return L10n.f("Left off the share sheet: %1$s.", left);
    }

    /** What the list calls the share sheet button Instagram names [action]. */
    static String shareSheetButtonLabel(String action) {
        switch (action) {
            case "add_to_your_story":
                return L10n.t("Add to story");
            case "system_share_sheet":
                return L10n.t("Share to");
            case "whatsapp":
                return L10n.t("WhatsApp");
            case "copy_link":
                return L10n.t("Copy link");
            case "meta_ai":
                return L10n.t("Meta AI");
            case "download_media":
                return L10n.t("Download");
            case "user_sms":
                return L10n.t("SMS");
            case "messenger":
                return L10n.t("Messenger");
            case "facebook":
                return L10n.t("Facebook");
            case "snapchat":
                return L10n.t("Snapchat");
            case "twitter":
                return L10n.t("X");
            case "barcelona":
                return L10n.t("Threads");
            case "add_to_channel":
                return L10n.t("Add to channel");
            case "save":
                return L10n.t("Save");
            case "qr_code":
                return L10n.t("QR code");
            case "whatsapp_status":
                return L10n.t("WhatsApp status");
            case "reply_to_author":
                return L10n.t("Reply to author (posts and reels)");
            case "watch_on_tv":
                return L10n.t("Watch on TV");
            case "profile_card_download":
                return L10n.t("Download profile card (on profiles)");
            case "line":
                return L10n.t("LINE");
            case "kakaotalk":
                return L10n.t("KakaoTalk");
            case "discord":
                return L10n.t("Discord");
            default:
                return L10n.t("Band");
        }
    }

    /**
     * Every share sheet button with a check, ticked while it shows. A change saves at once, so the
     * next share sheet Instagram opens has the row without the buttons left unticked. A button an
     * Instagram update adds to the row isn't listed, and shows.
     */
    void showShareSheetButtons(Row row) {
        Context context = getActivity();
        if (context == null) return;
        Set<String> hidden = new LinkedHashSet<>(ShareSheetActions.hidden(Settings.HIDDEN_SHARE_SHEET_BUTTONS.savedValue()));
        List<String> actions = ShareSheetActions.ACTIONS;
        CharSequence[] names = new CharSequence[actions.size()];
        boolean[] shown = new boolean[actions.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = shareSheetButtonLabel(actions.get(i));
            shown[i] = !hidden.contains(actions.get(i));
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Buttons on the share sheet"));
        builder.setMultiChoiceItems(names, shown, (dialog, which, on) -> {
            if (!allowMutation(row, true)) {
                setChecked((AlertDialog) dialog, which, !hidden.contains(actions.get(which)));
                return;
            }
            if (on) hidden.remove(actions.get(which));
            else hidden.add(actions.get(which));
            Settings.HIDDEN_SHARE_SHEET_BUTTONS.save(ShareSheetActions.join(hidden));
            row.setSummary(shareSheetButtonsSummary(Settings.HIDDEN_SHARE_SHEET_BUTTONS.savedValue()));
        });
        AlertDialog dialog = show(builder.setNeutralButton(L10n.t("Show all"), null)
                .setPositiveButton(L10n.t("OK"), null));
        if (dialog == null) return;
        // A click listener of its own, so Show all ticks every button without closing the list.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(tapped -> {
            if (!allowMutation(row, true)) return;
            hidden.clear();
            Settings.HIDDEN_SHARE_SHEET_BUTTONS.save("");
            row.setSummary(shareSheetButtonsSummary(""));
            for (int i = 0; i < actions.size(); i++) dialog.getListView().setItemChecked(i, true);
        });
    }

    /** The row that opens the list of rows on Instagram's own settings screen. Its summary says how many are left off. */
    Row settingsRowsRow(Context context) {
        Row row = new Row(context);
        row.setKey(Settings.HIDDEN_SETTINGS_ROWS.key);
        row.setPersistent(false);
        row.setTitle(L10n.t("Rows in Instagram's settings"));
        row.setSummary(settingsRowsSummary(Settings.HIDDEN_SETTINGS_ROWS.savedValue()));
        row.setOnPreferenceClickListener(tapped -> {
            showSettingsRows(row);
            return true;
        });
        return row;
    }

    /** What the rows left off in [saved] mean, for the row's summary. */
    static String settingsRowsSummary(String saved) {
        int hidden = SettingsRows.parse(saved).size();
        if (hidden == 0) return L10n.t("Every row of Instagram's Settings and activity shows. Untick the ones you don't use.");
        return L10n.quantity(hidden, "%1$d row is left off Instagram's Settings and activity.",
                "%1$d rows are left off Instagram's Settings and activity.", hidden);
    }

    /**
     * The rows Instagram's Settings and activity has shown on this phone, each with a check, ticked
     * while it shows, in Instagram's own words. A change saves at once and shows the next time that
     * screen opens. Until the screen has opened once there's nothing to list, and the list says so.
     */
    void showSettingsRows(Row row) {
        Context context = getActivity();
        if (context == null) return;
        List<String[]> rows = SettingsRows.offered();
        Set<String> hidden = SettingsRows.parse(Settings.HIDDEN_SETTINGS_ROWS.savedValue());
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Rows in Instagram's settings"));
        if (rows.isEmpty()) {
            show(builder.setMessage(L10n.t("Open Settings and activity in Instagram once, then come back here. Its rows "
                    + "show up in this list to untick.")).setPositiveButton(L10n.t("OK"), null));
            return;
        }
        CharSequence[] names = new CharSequence[rows.size()];
        boolean[] shown = new boolean[rows.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = rows.get(i)[1];
            shown[i] = !hidden.contains(rows.get(i)[0]);
        }
        builder.setMultiChoiceItems(names, shown, (dialog, which, on) -> {
            if (!allowMutation(row, true)) {
                setChecked((AlertDialog) dialog, which, !hidden.contains(rows.get(which)[0]));
                return;
            }
            if (on) hidden.remove(rows.get(which)[0]);
            else hidden.add(rows.get(which)[0]);
            Settings.HIDDEN_SETTINGS_ROWS.save(SettingsRows.join(hidden));
            row.setSummary(settingsRowsSummary(Settings.HIDDEN_SETTINGS_ROWS.savedValue()));
        });
        AlertDialog dialog = show(builder.setNeutralButton(L10n.t("Show all"), null)
                .setPositiveButton(L10n.t("OK"), null));
        if (dialog == null) return;
        // A click listener of its own, so Show all ticks every row without closing the list.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(tapped -> {
            if (!allowMutation(row, true)) return;
            hidden.clear();
            Settings.HIDDEN_SETTINGS_ROWS.save("");
            row.setSummary(settingsRowsSummary(""));
            for (int i = 0; i < rows.size(); i++) dialog.getListView().setItemChecked(i, true);
        });
    }

    /** The row that opens the list of Instagram's notification types to mute. Its summary says how many are. */
    Row mutedChannelsRow(Context context) {
        Row row = new Row(context);
        row.setKey(Settings.MUTED_NOTIFICATION_CHANNELS.key);
        row.setPersistent(false);
        row.setTitle(L10n.t("Mute notification types"));
        row.setSummary(mutedChannelsSummary(Settings.MUTED_NOTIFICATION_CHANNELS.savedValue()));
        row.setOnPreferenceClickListener(tapped -> {
            showMutedChannels(row);
            return true;
        });
        return row;
    }

    /** What the notification types muted in [saved] mean, for the row's summary. */
    static String mutedChannelsSummary(String saved) {
        int muted = NotificationGroups.mutedChannels(saved).size();
        if (muted == 0) {
            return L10n.t("Stops the notification types you tick, even ones Instagram's own notification settings can't turn off.");
        }
        return L10n.quantity(muted, "%1$d notification type is muted.", "%1$d notification types are muted.", muted);
    }

    /**
     * Instagram's notification channels on this phone, each with a check, ticked while muted, in
     * Instagram's own words. A change saves at once and holds back the next notification on that
     * channel. Until Instagram has set its channels up there's nothing to list, and the list says so.
     */
    void showMutedChannels(Row row) {
        Context context = getActivity();
        if (context == null) return;
        Set<String> muted = NotificationGroups.mutedChannels(Settings.MUTED_NOTIFICATION_CHANNELS.savedValue());
        List<String[]> channels = NotificationGroups.offeredChannels(context, muted);
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Mute notification types"));
        if (channels.isEmpty()) {
            show(builder.setMessage(L10n.t("Instagram hasn't set up its notification types on this phone yet. Open "
                    + "Instagram once, then come back here.")).setPositiveButton(L10n.t("OK"), null));
            return;
        }
        CharSequence[] names = new CharSequence[channels.size()];
        boolean[] ticked = new boolean[channels.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = channels.get(i)[1];
            ticked[i] = muted.contains(channels.get(i)[0]);
        }
        // The dialog keeps [ticked] and re-applies its checks at each layout, so every change to a check changes it too.
        builder.setMultiChoiceItems(names, ticked, (dialog, which, on) -> {
            if (!allowMutation(row, true)) {
                ticked[which] = muted.contains(channels.get(which)[0]);
                setChecked((AlertDialog) dialog, which, ticked[which]);
                return;
            }
            if (on) muted.add(channels.get(which)[0]);
            else muted.remove(channels.get(which)[0]);
            Settings.MUTED_NOTIFICATION_CHANNELS.save(NotificationGroups.joinChannels(muted));
            row.setSummary(mutedChannelsSummary(Settings.MUTED_NOTIFICATION_CHANNELS.savedValue()));
        });
        AlertDialog dialog = show(builder.setNeutralButton(L10n.t("Unmute all"), null)
                .setPositiveButton(L10n.t("OK"), null));
        if (dialog == null) return;
        // A click listener of its own, so Unmute all clears every check without closing the list.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(tapped -> {
            if (!allowMutation(row, true)) return;
            muted.clear();
            Settings.MUTED_NOTIFICATION_CHANNELS.save("");
            row.setSummary(mutedChannelsSummary(""));
            for (int i = 0; i < channels.size(); i++) {
                ticked[i] = false;
                dialog.getListView().setItemChecked(i, false);
            }
        });
    }

    /** The row that opens the list of notification kinds to take off your notifications (#756). Its summary says how many are. */
    Row hiddenKindsRow(Context context) {
        Row row = new Row(context);
        row.setKey(Settings.HIDDEN_NOTIFICATION_KINDS.key);
        row.setPersistent(false);
        row.setTitle(L10n.t("Hide notifications by type"));
        row.setSummary(hiddenKindsSummary(Settings.HIDDEN_NOTIFICATION_KINDS.savedValue()));
        row.setOnPreferenceClickListener(tapped -> {
            showHiddenKinds(row);
            return true;
        });
        return row;
    }

    /** What the notification kinds hidden in [saved] mean, for the row's summary. */
    static String hiddenKindsSummary(String saved) {
        int hidden = NotificationKinds.parse(saved).size();
        if (hidden == 0) {
            return L10n.t("Takes the kinds of notifications you tick off the Notifications page. The list fills in "
                    + "as Instagram sends them.");
        }
        return L10n.quantity(hidden, "%1$d kind of notification is hidden.", "%1$d kinds of notification are hidden.", hidden);
    }

    /**
     * The kinds of notification this phone has seen, each with a check, ticked while hidden, with a line
     * from one of them and the server's name for the kind. A change saves at once and shows on the next
     * load of the notifications. Until the notifications have loaded once there's nothing to list, and the
     * list says so.
     */
    void showHiddenKinds(Row row) {
        Context context = getActivity();
        if (context == null) return;
        Set<String> hidden = NotificationKinds.parse(Settings.HIDDEN_NOTIFICATION_KINDS.savedValue());
        List<String[]> kinds = NotificationKinds.offered(context, hidden);
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Hide notifications by type"));
        if (kinds.isEmpty()) {
            show(builder.setMessage(L10n.t("No notifications seen yet. Open your notifications in Instagram once, "
                    + "then come back here.")).setPositiveButton(L10n.t("OK"), null));
            return;
        }
        CharSequence[] names = new CharSequence[kinds.size()];
        boolean[] ticked = new boolean[kinds.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = kinds.get(i)[1];
            ticked[i] = hidden.contains(kinds.get(i)[0]);
        }
        // The dialog keeps [ticked] and re-applies its checks at each layout, so every change to a check changes it too.
        builder.setMultiChoiceItems(names, ticked, (dialog, which, on) -> {
            if (!allowMutation(row, true)) {
                ticked[which] = hidden.contains(kinds.get(which)[0]);
                setChecked((AlertDialog) dialog, which, ticked[which]);
                return;
            }
            if (on) hidden.add(kinds.get(which)[0]);
            else hidden.remove(kinds.get(which)[0]);
            Settings.HIDDEN_NOTIFICATION_KINDS.save(NotificationKinds.join(hidden));
            row.setSummary(hiddenKindsSummary(Settings.HIDDEN_NOTIFICATION_KINDS.savedValue()));
        });
        AlertDialog dialog = show(builder.setNeutralButton(L10n.t("Show all"), null)
                .setPositiveButton(L10n.t("OK"), null));
        if (dialog == null) return;
        // A click listener of its own, so Show all clears every check without closing the list.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(tapped -> {
            if (!allowMutation(row, true)) return;
            hidden.clear();
            Settings.HIDDEN_NOTIFICATION_KINDS.save("");
            row.setSummary(hiddenKindsSummary(""));
            for (int i = 0; i < kinds.size(); i++) {
                ticked[i] = false;
                dialog.getListView().setItemChecked(i, false);
            }
        });
    }

    /** The row that opens the list of tabs whose badge stays off. Its summary names the tabs picked. */
    Row tabBadgesRow(Context context) {
        Row row = new Row(context);
        row.setKey(Settings.HIDDEN_TAB_BADGES.key);
        row.setPersistent(false);
        row.setTitle(L10n.t("Hide badges on tabs"));
        row.setSummary(tabBadgesSummary(Settings.HIDDEN_TAB_BADGES.savedValue()));
        row.setOnPreferenceClickListener(tapped -> {
            showTabBadges(row);
            return true;
        });
        return row;
    }

    /** What the tabs picked in [saved] mean, for the row's summary. */
    static String tabBadgesSummary(String saved) {
        List<String> picked = TabBadges.parse(saved);
        if (picked.isEmpty()) {
            return L10n.t("Takes the dot or count off each tab you tick. Notifications still come. "
                    + "Restart Instagram to see the change.");
        }
        List<String> labels = new ArrayList<>();
        for (String name : picked) labels.add(L10n.isolate(tabLabel(name)));
        String tabs = String.join(", ", labels);
        return L10n.f("Badges stay off %1$s. Restart Instagram to see the change.", tabs);
    }

    /**
     * Every tab that can carry a badge, each with a check, ticked while its badge stays off. A change
     * saves at once; the badges are read as Instagram starts, so it shows after a restart. Show all
     * clears every check without closing the list.
     */
    void showTabBadges(Row row) {
        Context context = getActivity();
        if (context == null) return;
        List<String> choices = TabBadges.CHOICES;
        CharSequence[] names = new CharSequence[choices.size()];
        boolean[] ticked = new boolean[choices.size()];
        List<String> saved = TabBadges.parse(Settings.HIDDEN_TAB_BADGES.savedValue());
        for (int i = 0; i < names.length; i++) {
            names[i] = tabLabel(choices.get(i));
            ticked[i] = saved.contains(choices.get(i));
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Hide badges on tabs"));
        // The dialog keeps [ticked] and re-applies its checks at each layout, so every change to a check changes it too.
        builder.setMultiChoiceItems(names, ticked, (dialog, which, on) -> {
            Set<String> picked = new LinkedHashSet<>(TabBadges.parse(Settings.HIDDEN_TAB_BADGES.savedValue()));
            if (on) picked.add(choices.get(which));
            else picked.remove(choices.get(which));
            if (!saveDeferred(row, Settings.HIDDEN_TAB_BADGES, TabBadges.join(picked))) {
                ticked[which] = TabBadges.parse(Settings.HIDDEN_TAB_BADGES.savedValue()).contains(choices.get(which));
                setChecked((AlertDialog) dialog, which, ticked[which]);
                return;
            }
            row.setSummary(tabBadgesSummary(Settings.HIDDEN_TAB_BADGES.savedValue()));
        });
        AlertDialog dialog = show(builder.setNeutralButton(L10n.t("Show all"), null)
                .setPositiveButton(L10n.t("OK"), null));
        if (dialog == null) return;
        // A click listener of its own, so Show all clears every check without closing the list.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(tapped -> {
            if (!saveDeferred(row, Settings.HIDDEN_TAB_BADGES, "")) return;
            row.setSummary(tabBadgesSummary(""));
            for (int i = 0; i < choices.size(); i++) {
                ticked[i] = false;
                dialog.getListView().setItemChecked(i, false);
            }
        });
    }

    /** The row that opens the tab order list. Its summary names the order chosen. */
    Row tabOrderRow(Context context) {
        Row row = new Row(context);
        row.setKey(Settings.TAB_ORDER.key);
        row.setPersistent(false);
        row.setTitle(L10n.t("Tab order"));
        row.setSummary(tabOrderSummary(Settings.TAB_ORDER.savedValue()));
        row.setOnPreferenceClickListener(tapped -> {
            showTabOrder(row);
            return true;
        });
        return row;
    }

    /** What the tab order [saved] does, for its row's summary. */
    static String tabOrderSummary(String saved) {
        if (TabOrder.parse(saved).isEmpty()) {
            return L10n.t("Pick which tabs the bar shows, Activity included, and drag them into your own order. "
                    + "Right now it keeps Instagram's order.");
        }
        List<String> labels = new ArrayList<>();
        for (String name : TabOrder.choices(saved)) labels.add(L10n.isolate(tabLabel(name)));
        String order = String.join(", ", labels);
        return L10n.f("Tabs go in this order: %1$s. Restart Instagram to see the change.", order);
    }

    /** What the tab order list calls the tab named [name] in Instagram's tab enum. */
    static String tabLabel(String name) {
        switch (name) {
            case "SEARCH":
                return L10n.t("Search");
            case "CLIPS":
                return L10n.t("Reels");
            case "DIRECT":
                return L10n.t("Messages");
            case "NEWS":
                return L10n.t("Activity");
            case "CREATION":
                return L10n.t("Create");
            case "PROFILE":
                return L10n.t("Profile");
            default:
                return L10n.t("Home");
        }
    }

    /**
     * Every tab with a box for whether it's on the bar and a handle to drag it up or down, like
     * Piko's (#207, {@link TabPicker}). OK saves what changed, Reset puts the list back to
     * Instagram's order and tabs without saving, and Cancel leaves everything as it was. The bar is
     * built as Instagram starts, so it shows after a restart.
     */
    void showTabOrder(Row row) {
        Context context = getActivity();
        if (context == null) return;
        List<String> order = TabPicker.rows(Settings.TAB_ORDER.savedValue());
        Set<String> ticked = new LinkedHashSet<>();
        for (String tab : order) {
            if (TabPicker.shown(tab)) ticked.add(tab);
        }
        LinearLayout list = TabPicker.list(context, order, ticked);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(list);
        boolean[] reset = {false};
        AlertDialog dialog = show(new AlertDialog.Builder(context)
                .setTitle(L10n.t("Show and reorder tabs"))
                .setView(scroll)
                .setNeutralButton(L10n.t("Reset"), null)
                .setNegativeButton(L10n.t("Cancel"), null)
                .setPositiveButton(L10n.t("OK"), (shown, which) -> {
                    if (!allowMutation(row, true)) return;
                    AbstractPreferenceFragment.restartNoteOnce(context,
                            () -> TabPicker.save(TabPicker.orderOf(list), TabPicker.tickedOf(list), reset[0]));
                    row.setSummary(tabOrderSummary(Settings.TAB_ORDER.savedValue()));
                }));
        if (dialog == null) return;
        // A click listener of its own, so Reset changes the list without closing it.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(tapped -> {
            List<String> instagrams = TabPicker.rows("");
            Set<String> defaults = new LinkedHashSet<>();
            for (String tab : instagrams) {
                if (TabPicker.shownByDefault(tab)) defaults.add(tab);
            }
            TabPicker.fill(list, instagrams, defaults);
            reset[0] = true;
        });
    }

    /** What the chat menu's list calls each button; any box can change. */
    static final TabPicker.Names CHAT_MENU_BUTTONS = new TabPicker.Names() {
        @Override public String label(String name) {
            return HeaderMenu.label(name);
        }

        @Override public boolean fixed(String name) {
            return false;
        }
    };

    /** The row that opens the list of a chat's top bar buttons for its three-dot menu (#966). Its summary names them. */
    Row chatHeaderMenuRow(Context context) {
        Row row = new Row(context);
        row.setKey(Settings.CHAT_HEADER_MENU.key);
        row.setPersistent(false);
        row.setTitle(L10n.t("Chat menu buttons"));
        row.setSummary(chatHeaderMenuSummary(Settings.CHAT_HEADER_MENU.savedValue()));
        row.setOnPreferenceClickListener(tapped -> {
            showChatHeaderMenu(row);
            return true;
        });
        return row;
    }

    /** What the chat menu [saved] holds, for its row's summary. */
    static String chatHeaderMenuSummary(String saved) {
        List<String> picked = HeaderMenu.parse(saved);
        if (picked.isEmpty()) {
            return L10n.t("Pick buttons at the top of a chat to put in one three-dot menu, in your own order. "
                    + "Right now they all stay on the bar.");
        }
        List<String> labels = new ArrayList<>();
        for (String action : picked) labels.add(L10n.isolate(HeaderMenu.label(action)));
        String moved = String.join(", ", labels);
        return L10n.f("In the three-dot menu: %1$s. The rest stay on the bar. Shows the next time a chat opens.", moved);
    }

    /**
     * The chat's top bar buttons, each with a box for whether it goes in the three-dot menu and a handle to drag it
     * into the menu's order, built like the tab list ({@link TabPicker}). OK saves the ticked ones in the list's order,
     * Reset unticks all of them without saving, and Cancel leaves everything as it was (#966).
     */
    void showChatHeaderMenu(Row row) {
        Context context = getActivity();
        if (context == null) return;
        String saved = Settings.CHAT_HEADER_MENU.savedValue();
        LinearLayout list = TabPicker.list(context, HeaderMenu.rows(saved), new LinkedHashSet<>(HeaderMenu.parse(saved)),
                CHAT_MENU_BUTTONS);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(list);
        AlertDialog dialog = show(new AlertDialog.Builder(context)
                .setTitle(L10n.t("Chat menu buttons"))
                .setMessage(L10n.t("Ticked buttons go in the three-dot menu, in this order. The rest stay on the bar."))
                .setView(scroll)
                .setNeutralButton(L10n.t("Reset"), null)
                .setNegativeButton(L10n.t("Cancel"), null)
                .setPositiveButton(L10n.t("OK"), (shown, which) -> {
                    if (!allowMutation(row, true)) return;
                    Set<String> ticked = TabPicker.tickedOf(list);
                    List<String> picked = new ArrayList<>();
                    for (String action : TabPicker.orderOf(list)) {
                        if (ticked.contains(action)) picked.add(action);
                    }
                    String chosen = HeaderMenu.join(picked);
                    if (!chosen.equals(Settings.CHAT_HEADER_MENU.savedValue())) Settings.CHAT_HEADER_MENU.save(chosen);
                    row.setSummary(chatHeaderMenuSummary(Settings.CHAT_HEADER_MENU.savedValue()));
                }));
        if (dialog == null) return;
        // A click listener of its own, so Reset changes the list without closing it.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(
                tapped -> TabPicker.fill(list, HeaderMenu.ACTIONS, new LinkedHashSet<>(), CHAT_MENU_BUTTONS));
    }

    /** What a swipe right on Home opens (#589). Its summary says what the choice does. */
    static HomeSwipeRow homeSwipeRow(Context context) {
        HomeSwipeRow row = new HomeSwipeRow(context);
        row.setKey(Settings.HOME_SWIPE_OPENS.key);
        row.setTitle(L10n.t("Swipe right on Home opens"));
        row.setDialogTitle(L10n.t("Swipe right on Home opens"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        HomeSwipe[] choices = HomeSwipe.values();
        CharSequence[] entries = new CharSequence[choices.length];
        CharSequence[] values = new CharSequence[choices.length];
        for (int i = 0; i < choices.length; i++) {
            entries[i] = homeSwipeLabel(choices[i]);
            values[i] = choices[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.HOME_SWIPE_OPENS.savedValue().name());
        return row;
    }

    /** The tab Instagram opens on when it's started from its icon. Its summary says what the choice does. */
    static StartTabRow startTabRow(Context context) {
        StartTabRow row = new StartTabRow(context);
        row.setKey(Settings.START_TAB.key);
        row.setTitle(L10n.t("Start tab"));
        row.setDialogTitle(L10n.t("Start tab"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        row.setValue(Settings.START_TAB.savedValue().name());
        row.listChoices();
        return row;
    }

    /** Which tab bar Instagram draws. Its summary says what the choice does. */
    static TabBarLayoutRow tabBarLayoutRow(Context context) {
        TabBarLayoutRow row = new TabBarLayoutRow(context);
        row.setKey(Settings.TAB_BAR_LAYOUT.key);
        row.setTitle(L10n.t("Tab bar layout"));
        row.setDialogTitle(L10n.t("Tab bar layout"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        TabBarLayoutChoice[] choices = TabBarLayoutChoice.values();
        CharSequence[] entries = new CharSequence[choices.length];
        CharSequence[] values = new CharSequence[choices.length];
        for (int i = 0; i < choices.length; i++) {
            entries[i] = tabBarLayoutLabel(choices[i]);
            values[i] = choices[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.TAB_BAR_LAYOUT.savedValue().name());
        return row;
    }

    /** What the list calls [choice]. */
    static String tabBarLayoutLabel(TabBarLayoutChoice choice) {
        switch (choice) {
            case SWIPE:
                return L10n.t("Swipe between tabs");
            case CLASSIC:
                return L10n.t("Classic");
            default:
                return L10n.t("Instagram's choice");
        }
    }

    /**
     * How a story's time shows. Like Tap to play's choice of where, its values are the setting's own
     * names and its summary says what the choice does.
     */
    static StoryTimeModeRow storyTimeModeRow(Context context) {
        StoryTimeModeRow row = new StoryTimeModeRow(context);
        row.setKey(Settings.STORY_TIME_MODE.key);
        row.setTitle(L10n.t("How the time shows"));
        row.setDialogTitle(L10n.t("How the time shows"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        StoryTimeMode[] modes = StoryTimeMode.values();
        CharSequence[] entries = new CharSequence[modes.length];
        CharSequence[] values = new CharSequence[modes.length];
        for (int i = 0; i < modes.length; i++) {
            entries[i] = storyTimeModeLabel(modes[i]);
            values[i] = modes[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.STORY_TIME_MODE.savedValue().name());
        return row;
    }

    /** What the list calls [mode]. */
    static String storyTimeModeLabel(StoryTimeMode mode) {
        switch (mode) {
            case TIME_LEFT:
                return L10n.t("Time left");
            case TIME_POSTED:
                return L10n.t("Time posted");
            default:
                return L10n.t("Date and time");
        }
    }

    /** How Page dots on a pill's pill looks (#471), with the dots alone as a choice of its own (#187). */
    static OverlayLookRow carouselPillLookRow(Context context) {
        return overlayLookRow(context, Settings.CAROUSEL_PILL_LOOK, OverlayLook.values(), L10n.t("Pill look"), new String[] {
                L10n.t("A light pill with dark dots, as it's always been."),
                L10n.t("A see-through dark pill with white dots, so more of the photo shows."),
                L10n.t("A frosted glass pill that blurs the photo under it. Before Android 12 it's see-through instead."),
                L10n.t("Just the white dots with no pill behind them. A soft shadow keeps them clear on a bright photo."),
        }, L10n.t("Turn on Page dots on a pill to use this choice."));
    }

    /** How the seek bar on feed videos looks (#471). */
    static OverlayLookRow feedSeekBarLookRow(Context context) {
        return overlayLookRow(context, Settings.FEED_SEEK_BAR_LOOK, OverlayLook.seekBarLooks(), L10n.t("Seek bar look"),
                seekBarLookSummaries(), L10n.t("Turn on Seek bar on feed videos or its button to use this choice."));
    }

    /** How the seek bar on stories looks (#471). */
    static OverlayLookRow storySeekBarLookRow(Context context) {
        return overlayLookRow(context, Settings.STORY_SEEK_BAR_LOOK, OverlayLook.seekBarLooks(), L10n.t("Seek bar look"),
                seekBarLookSummaries(), L10n.t("Turn on Seek bar on stories to use this choice."));
    }

    /** Where the seek bar on stories sits (#636). Its values are the positions' own names. */
    static ChoiceRow<StorySeekBarPosition> storySeekBarPositionRow(Context context) {
        ChoiceRow<StorySeekBarPosition> row = new ChoiceRow<>(context, Settings.STORY_SEEK_BAR_POSITION,
                StorySeekBarPosition.values(), new String[] {
                        L10n.t("The bar sits just above the Send message box at the bottom of a story."),
                        L10n.t("The bar sits in the space under the Send message box. Where there's no room "
                                + "under it, the bar stays above it."),
                }, L10n.t("Turn on Seek bar on stories to use this choice."));
        fill(row, Settings.STORY_SEEK_BAR_POSITION, StorySeekBarPosition.values(), new String[] {
                L10n.t("Above the Send message box"),
                L10n.t("Below the Send message box"),
        }, L10n.t("Seek bar position"));
        return row;
    }

    /** The voice the Voice changer in calls gives you (#733). Its values are the voices' own names. */
    static ChoiceRow<CallVoice> voiceChangerVoiceRow(Context context) {
        ChoiceRow<CallVoice> row = new ChoiceRow<>(context, Settings.VOICE_CHANGER_VOICE,
                CallVoice.values(), new String[] {
                        L10n.t("The other person hears your voice lower."),
                        L10n.t("The other person hears your voice higher."),
                        L10n.t("The other person hears your voice with a buzzing, robot sound."),
                }, L10n.t("Turn on Voice changer in calls to use this choice."));
        fill(row, Settings.VOICE_CHANGER_VOICE, CallVoice.values(), new String[] {
                L10n.t("Deeper voice"),
                L10n.t("Higher voice"),
                L10n.t("Robot voice"),
        }, L10n.t("Voice in calls"));
        return row;
    }

    /** How high the line for writing a comment sits on stories (#826). Its values are the heights' own names. */
    static ChoiceRow<StoryCommentLine> storyCommentLineRow(Context context) {
        ChoiceRow<StoryCommentLine> row = new ChoiceRow<>(context, Settings.STORY_COMMENT_LINE,
                StoryCommentLine.values(), new String[] {
                        L10n.t("The line for writing a comment sits where Instagram puts it, at the bottom of the story."),
                        L10n.t("The line for writing a comment sits a little higher on the story."),
                        L10n.t("The line for writing a comment sits higher on the story, well clear of the bottom edge."),
                }, null);
        fill(row, Settings.STORY_COMMENT_LINE, StoryCommentLine.values(), new String[] {
                L10n.t("Where Instagram puts it"),
                L10n.t("A little higher"),
                L10n.t("Higher"),
        }, L10n.t("Comment line height on stories"));
        return row;
    }

    /** Which side of the centered logo Home's header buttons sit on (#912). Its values are the sides' own names. */
    static ChoiceRow<HomeButtonsSide> homeButtonsSideRow(Context context) {
        ChoiceRow<HomeButtonsSide> row = new ChoiceRow<>(context, Settings.HOME_HEADER_BUTTONS_SIDE,
                HomeButtonsSide.values(), new String[] {
                        L10n.t("The buttons stay on both sides of the logo, as Instagram has them."),
                        L10n.t("Every button sits together on the left of the logo. Restart Instagram to see the change."),
                        L10n.t("Every button sits together on the right of the logo. Restart Instagram to see the change."),
                }, L10n.t("Turn on Center the logo on Home's header to use this choice."));
        fill(row, Settings.HOME_HEADER_BUTTONS_SIDE, HomeButtonsSide.values(), new String[] {
                L10n.t("Both sides"),
                L10n.t("Left"),
                L10n.t("Right"),
        }, L10n.t("Home header buttons"));
        return row;
    }

    /** How Move story controls off the story spaces what it moves (#948, #957). Its values are the spacings' own names. */
    static ChoiceRow<StoryControlsSpacing> storyControlsSpacingRow(Context context) {
        ChoiceRow<StoryControlsSpacing> row = new ChoiceRow<>(context, Settings.STORY_CONTROLS_SPACING,
                StoryControlsSpacing.values(), new String[] {
                        L10n.t("The name and progress bar keep Instagram's spacing and move up as far as there's room."),
                        L10n.t("The name and progress bar sit in the middle of the black space above the story."),
                        L10n.t("The same small gap between the name, progress bar, story, seek bar and reply box. The story moves down to make room."),
                        L10n.t("The same gap between the name, progress bar, story, seek bar and reply box. The story moves down to make room."),
                        L10n.t("A wider gap between the name, progress bar, story, seek bar and reply box. The story moves down to make room."),
                        L10n.t("The widest gap between the name, progress bar, story, seek bar and reply box. The story moves down to make room."),
                }, L10n.t("Turn on Move story controls off the story to use this choice."));
        fill(row, Settings.STORY_CONTROLS_SPACING, StoryControlsSpacing.values(), new String[] {
                L10n.t("Instagram's spacing"),
                L10n.t("Centered above the story"),
                L10n.t("4 dp gaps"),
                L10n.t("6 dp gaps"),
                L10n.t("8 dp gaps"),
                L10n.t("12 dp gaps"),
        }, L10n.t("Story controls spacing"));
        return row;
    }

    /** What a seek bar looks like with each {@link OverlayLook}, in their order. */
    private static String[] seekBarLookSummaries() {
        return new String[] {
                L10n.t("A white bar and handle, as they've always been."),
                L10n.t("A fainter bar and handle, so more of the video shows through."),
                L10n.t("A white bar on a strip of frosted glass that blurs the video under it. Before Android 12 the strip is see-through instead."),
        };
    }

    /**
     * A choice of [setting]'s [looks], titled [title], with [summaries] saying what each look is in their order
     * and [needs] shown while its switch is off. Its values are the looks' own names.
     */
    static OverlayLookRow overlayLookRow(Context context, EnumSetting<OverlayLook> setting, OverlayLook[] looks,
            String title, String[] summaries, String needs) {
        OverlayLookRow row = new OverlayLookRow(context, setting, looks, summaries, needs);
        String[] labels = new String[looks.length];
        for (int i = 0; i < looks.length; i++) labels[i] = overlayLookLabel(looks[i]);
        fill(row, setting, looks, labels, title);
        return row;
    }

    /**
     * The shape every seek bar takes (#586, #592), story progress segments and a chat video's bar
     * included (#630), so it's there with no seek bar switch on. Its values are the shapes' own names.
     */
    static ChoiceRow<SeekShape> seekShapeRow(Context context) {
        String title = L10n.t("Seek bar shape");
        ChoiceRow<SeekShape> row = new ChoiceRow<>(context, Settings.SEEK_BAR_SHAPE, SeekShape.values(), new String[] {
                L10n.t("The bar and round handle you know."),
                L10n.t("A thin line with no handle that grows while you drag it. On feed videos it sits on the bottom edge."),
                L10n.t("A thicker rounded bar with no handle."),
                L10n.t("A rounded bar split by a tall handle."),
                L10n.t("A wavy line for the part played, with a tall handle."),
        }, null);
        fill(row, Settings.SEEK_BAR_SHAPE, SeekShape.values(), new String[] {
                L10n.t("Standard"),
                L10n.t("Thin line"),
                L10n.t("Rounded"),
                L10n.t("Expressive"),
                L10n.t("Wave"),
        }, title);
        return row;
    }

    /**
     * How much of a feed post's caption Expand captions shows (#771): the whole caption to start, or
     * a number of lines with "more" after them. Its values are the choices' own names. A count's
     * summary starts with that count, so the row shows which one is picked.
     */
    static ChoiceRow<CaptionLines> captionLinesRow(Context context) {
        return captionLinesFor(context, Settings.CAPTION_LINES, L10n.t("Caption lines before more"),
                L10n.t("Turn on Expand captions to use this choice."));
    }

    /**
     * How much of a reel's caption Expand captions on reels shows (#771): the whole caption to start, or a
     * number of lines with "more" after them, the same choices as the feed's {@link #captionLinesRow}.
     */
    static ChoiceRow<CaptionLines> reelCaptionLinesRow(Context context) {
        return captionLinesFor(context, Settings.REEL_CAPTION_LINES, L10n.t("Lines before \"more\""),
                L10n.t("Turn on Expand captions on reels to use this choice."));
    }

    /** The caption lines row for [setting], titled [title], saying [waits] while its switch is off. */
    private static ChoiceRow<CaptionLines> captionLinesFor(Context context, EnumSetting<CaptionLines> setting, String title,
                                                           String waits) {
        String cut = L10n.t("Captions longer than that end with \"more\", which opens the rest.");
        String[] labels = {
                L10n.t("Whole caption"),
                L10n.t("1 line"),
                L10n.t("2 lines"),
                L10n.t("3 lines"),
                L10n.t("4 lines"),
                L10n.t("5 lines"),
                L10n.t("6 lines"),
                L10n.t("8 lines"),
                L10n.t("10 lines"),
        };
        String[] summaries = new String[labels.length];
        summaries[0] = L10n.t("The whole caption shows, with no \"more\" to tap.");
        for (int i = 1; i < labels.length; i++) summaries[i] = labels[i] + "\n" + cut;
        ChoiceRow<CaptionLines> row = new ChoiceRow<>(context, setting, CaptionLines.values(), summaries, waits);
        fill(row, setting, CaptionLines.values(), labels, title);
        return row;
    }

    /**
     * The shape of the seek bar on feed videos alone (#567), right under Seek bar shape: the same as
     * every other bar to start, or one of the shapes for the feed only. Its values are the choices' own names.
     */
    static ChoiceRow<FeedSeekShape> feedSeekShapeRow(Context context) {
        String title = L10n.t("Feed seek bar shape");
        ChoiceRow<FeedSeekShape> row = new ChoiceRow<>(context, Settings.FEED_SEEK_SHAPE, FeedSeekShape.values(), new String[] {
                L10n.t("Feed videos use the shape picked in Seek bar shape."),
                L10n.t("The bar and round handle you know, on feed videos only."),
                L10n.t("A thin line with no handle on the bottom edge of feed videos, which grows while you drag it."),
                L10n.t("A thicker rounded bar with no handle, on feed videos only."),
                L10n.t("A rounded bar split by a tall handle, on feed videos only."),
                L10n.t("A wavy line for the part played, with a tall handle, on feed videos only."),
        }, L10n.t("Turn on Seek bar on feed videos or its button to use this choice."));
        fill(row, Settings.FEED_SEEK_SHAPE, FeedSeekShape.values(), new String[] {
                L10n.t("Same as Seek bar shape"),
                L10n.t("Standard"),
                L10n.t("Thin line"),
                L10n.t("Rounded"),
                L10n.t("Expressive"),
                L10n.t("Wave"),
        }, title);
        return row;
    }

    /** What the list calls [look]. */
    static String overlayLookLabel(OverlayLook look) {
        switch (look) {
            case SEE_THROUGH:
                return L10n.t("See-through");
            case FROSTED:
                return L10n.t("Frosted glass");
            case DOTS_ONLY:
                return L10n.t("Dots only");
            default:
                return L10n.t("Solid");
        }
    }

    /**
     * Where the Mark as seen and Download buttons sit on a story (#647, #1012): the header, the
     * bottom row by your thumb, or the story's three-dot menu, offered when Download any story's menu
     * rows are in the build. Story buttons at the bottom, the switch before it, carries over first.
     * Its values are the choices' own names.
     */
    static ChoiceRow<StoryButtonsPlace> storyButtonsPlaceRow(Context context) {
        Settings.carryOverStoryButtonsPlace();
        StoryButtonsPlace[] places = StoryButtonsPlace.menuInBuild() ? StoryButtonsPlace.values()
                : new StoryButtonsPlace[] {StoryButtonsPlace.HEADER, StoryButtonsPlace.THUMB};
        String[] labels = {
                L10n.t("In the header"),
                L10n.t("By your thumb"),
                L10n.t("In the story menu"),
        };
        ChoiceRow<StoryButtonsPlace> row = new ChoiceRow<>(context, Settings.STORY_BUTTONS_PLACE, places, new String[] {
                L10n.t("Mark as seen and Download sit at the top of a story, beside the three dots."),
                L10n.t("Moves the Mark as seen and Download buttons to the bottom right of a story, next to Like "
                        + "and Share, where your thumb is. Stories without Like and Share keep them at the top."),
                L10n.t("Mark as seen and Download leave the story and become rows of its three-dot menu, with "
                        + "Mark as seen at the top."),
        }, L10n.t("Turn on Mark as seen button or Download button on stories to use this choice."));
        fill(row, Settings.STORY_BUTTONS_PLACE, places, Arrays.copyOf(labels, places.length),
                L10n.t("Where story buttons sit"));
        return row;
    }

    /**
     * Where the mention pill goes and what it says (#468), or the story's menu (#1012), offered when
     * Download any story's menu rows are in the build. Its values are the setting's own names.
     */
    static StoryMentionsLookRow storyMentionsLookRow(Context context) {
        StoryMentionsLookRow row = new StoryMentionsLookRow(context);
        row.setKey(Settings.STORY_MENTIONS_LOOK.key);
        row.setTitle(L10n.t("Where the mention pill goes"));
        row.setDialogTitle(L10n.t("Where the mention pill goes"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        StoryMentionsLook[] looks = StoryButtonsPlace.menuInBuild() ? StoryMentionsLook.values()
                : Arrays.copyOf(StoryMentionsLook.values(), StoryMentionsLook.MENU.ordinal());
        CharSequence[] entries = new CharSequence[looks.length];
        CharSequence[] values = new CharSequence[looks.length];
        for (int i = 0; i < looks.length; i++) {
            entries[i] = storyMentionsLookLabel(looks[i]);
            values[i] = looks[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.STORY_MENTIONS_LOOK.savedValue().name());
        return row;
    }

    /** What the list calls [look]. */
    static String storyMentionsLookLabel(StoryMentionsLook look) {
        switch (look) {
            case TOP_BAR:
                return L10n.t("Top bar, @1 mention");
            case TOP_BAR_SHORT:
                return L10n.t("Top bar, @1");
            case MENU:
                return L10n.t("Story menu, @1 mention");
            default:
                return L10n.t("Under the name, 1 mention");
        }
    }

    /** Where the follow chip goes and how big it is (#157). Its values are the setting's own names. */
    static FollowLabelPlaceRow followLabelPlaceRow(Context context) {
        FollowLabelPlaceRow row = new FollowLabelPlaceRow(context);
        row.setKey(Settings.FOLLOW_LABEL_PLACE.key);
        row.setTitle(L10n.t("Follow label"));
        row.setDialogTitle(L10n.t("Follow label"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        FollowLabelPlace[] places = FollowLabelPlace.values();
        CharSequence[] entries = new CharSequence[places.length];
        CharSequence[] values = new CharSequence[places.length];
        for (int i = 0; i < places.length; i++) {
            entries[i] = followLabelPlaceLabel(places[i]);
            values[i] = places[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.FOLLOW_LABEL_PLACE.savedValue().name());
        return row;
    }

    /** What the list calls [place]. */
    static String followLabelPlaceLabel(FollowLabelPlace place) {
        return place == FollowLabelPlace.UNDER_PICTURE ? L10n.t("Small, under the picture") : L10n.t("Under the counts");
    }

    /** Which bars Full screen Reels and Home hide (#231). Its values are the setting's own names. */
    static HiddenBarsRow hiddenBarsRow(Context context) {
        HiddenBarsRow row = new HiddenBarsRow(context);
        row.setKey(Settings.FULL_SCREEN_HIDES.key);
        row.setTitle(L10n.t("Bars to hide"));
        row.setDialogTitle(L10n.t("Bars to hide"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        HiddenBars[] choices = HiddenBars.values();
        CharSequence[] entries = new CharSequence[choices.length];
        CharSequence[] values = new CharSequence[choices.length];
        for (int i = 0; i < choices.length; i++) {
            entries[i] = hiddenBarsLabel(choices[i]);
            values[i] = choices[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.FULL_SCREEN_HIDES.savedValue().name());
        return row;
    }

    /** What the list calls [bars]. */
    static String hiddenBarsLabel(HiddenBars bars) {
        if (bars == HiddenBars.STATUS_BAR) return L10n.t("The status bar only");
        if (bars == HiddenBars.NAVIGATION_BAR) return L10n.t("The navigation bar only");
        return L10n.t("Both bars");
    }

    /**
     * The size the story rings are drawn at. Like the playback quality's row, its values are the
     * setting's own names and its summary says what the choice does.
     */
    static StoryRingRow storyRingRow(Context context) {
        StoryRingRow row = new StoryRingRow(context);
        row.setKey(Settings.STORY_RING_SCALE.key);
        row.setTitle(L10n.t("Ring size"));
        row.setDialogTitle(L10n.t("Ring size"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        StoryRingSize[] sizes = StoryRingSize.values();
        CharSequence[] entries = new CharSequence[sizes.length];
        CharSequence[] values = new CharSequence[sizes.length];
        for (int i = 0; i < sizes.length; i++) {
            entries[i] = storyRingLabel(sizes[i]);
            values[i] = sizes[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.STORY_RING_SCALE.savedValue().name());
        return row;
    }

    /** What the list calls [size]: its share in Instagram's language's percent format, or Instagram's size. */
    static String storyRingLabel(StoryRingSize size) {
        if (size == StoryRingSize.INSTAGRAM) return L10n.t("Instagram's size");
        return NumberFormat.getPercentInstance(L10n.locale()).format(size.percent() / 100.0);
    }

    /**
     * The color the rings of stories that haven't been watched are drawn in. Its values are the
     * setting's own names, and its summary is the color chosen.
     */
    static StoryRingColorRow storyRingColorRow(Context context) {
        StoryRingColorRow row = new StoryRingColorRow(context);
        row.setKey(Settings.STORY_RING_COLOR.key);
        row.setTitle(L10n.t("Ring color"));
        row.setDialogTitle(L10n.t("Ring color"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        StoryRingColor[] colors = StoryRingColor.values();
        CharSequence[] entries = new CharSequence[colors.length];
        CharSequence[] values = new CharSequence[colors.length];
        for (int i = 0; i < colors.length; i++) {
            entries[i] = storyRingColorLabel(colors[i]);
            values[i] = colors[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.STORY_RING_COLOR.savedValue().name());
        return row;
    }

    /**
     * The color typed for Custom under Ring color (#696), saved as #RRGGBB. What isn't a color is
     * refused under the field. Saving one picks Custom in the Ring color list too, so it takes one
     * step.
     */
    static StoryRingCustomRow storyRingCustomRow(Context context) {
        StoryRingCustomRow row = new StoryRingCustomRow(context, Settings.STORY_RING_CUSTOM, "#4A6B82");
        row.setTitle(L10n.t("Custom ring color"));
        row.setDialogTitle(L10n.t("Custom ring color"));
        row.setDialogMessage(L10n.t("A color as six hex digits, like #4A6B82. Saving it picks Custom under "
                + "Ring color. Restart Instagram to see it."));
        row.setOnPreferenceChangeListener((preference, typed) -> {
            if (CustomAccent.normalize(typed == null ? "" : typed.toString()) == null) return false;
            Preference color = preference.getPreferenceManager() == null ? null
                    : preference.getPreferenceManager().findPreference(Settings.STORY_RING_COLOR.key);
            if (color instanceof StoryRingColorRow) ((StoryRingColorRow) color).setValue(StoryRingColor.CUSTOM.name());
            else Settings.STORY_RING_COLOR.save(StoryRingColor.CUSTOM);
            return true;
        });
        return row;
    }

    /**
     * The color Custom's ring fades into (#696), saved as #RRGGBB, or empty for one solid color.
     * What isn't a color is refused under the field.
     */
    static StoryRingCustomRow storyRingCustomEndRow(Context context) {
        StoryRingCustomRow row = new StoryRingCustomRow(context, Settings.STORY_RING_CUSTOM_END, "#FF8A00");
        row.setTitle(L10n.t("Custom ring end color"));
        row.setDialogTitle(L10n.t("Custom ring end color"));
        row.setDialogMessage(L10n.t("A second color as six hex digits, like #FF8A00, that the ring fades into. "
                + "Leave it empty for one solid color. Restart Instagram to see it."));
        return row;
    }

    /**
     * How thick the story rings are drawn (#528). Its values are the setting's own names, and its
     * summary is the thickness chosen.
     */
    static StoryRingThicknessRow storyRingThicknessRow(Context context) {
        StoryRingThicknessRow row = new StoryRingThicknessRow(context);
        row.setKey(Settings.STORY_RING_THICKNESS.key);
        row.setTitle(L10n.t("Ring thickness"));
        row.setDialogTitle(L10n.t("Ring thickness"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        StoryRingThickness[] choices = StoryRingThickness.values();
        CharSequence[] entries = new CharSequence[choices.length];
        CharSequence[] values = new CharSequence[choices.length];
        for (int i = 0; i < choices.length; i++) {
            entries[i] = storyRingThicknessLabel(choices[i]);
            values[i] = choices[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.STORY_RING_THICKNESS.savedValue().name());
        return row;
    }
}
