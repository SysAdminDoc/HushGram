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
import android.net.Uri;
import android.os.Build;
import android.preference.DialogPreference;
import android.preference.Preference;
import android.preference.SwitchPreference;
import android.text.InputFilter;
import android.text.InputType;
import android.text.format.Formatter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import java.text.NumberFormat;
import java.lang.ref.WeakReference;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import app.hushgram.extension.instagram.direct.ChatAccounts;
import app.hushgram.extension.instagram.direct.ChatLocks;
import app.hushgram.extension.instagram.direct.CollectionLocks;
import app.hushgram.extension.instagram.direct.HiddenChats;
import app.hushgram.extension.instagram.direct.PinnedChats;
import app.hushgram.extension.instagram.direct.MessagesLock;
import app.hushgram.extension.instagram.direct.PinLock;
import app.hushgram.extension.instagram.direct.ShortcutChat;
import app.hushgram.extension.instagram.direct.UnlockWith;
import app.hushgram.extension.instagram.download.DownloadQuality;
import app.hushgram.extension.instagram.media.PlaybackQuality;
import app.hushgram.extension.instagram.feed.HiddenAccounts;
import app.hushgram.extension.instagram.misc.MediaCache;
import app.hushgram.extension.instagram.profile.FollowerHistory;
import app.hushgram.extension.instagram.reels.HiddenSounds;
import app.hushgram.extension.instagram.download.DownloadHistory;
import app.hushgram.extension.instagram.profile.Unfollowers;
import app.hushgram.extension.instagram.download.ReelSoundButton;
import app.hushgram.extension.instagram.download.ViewingHistory;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.EnumSetting;

/**
 * Rows for the locks, locked, hidden and pinned chats, hidden accounts and sounds, the ways into these
 * settings, qualities, the media cache and the follower histories: a layer of {@link
 * HushgramPreferenceFragment}, which extends it through the layers below, so these members are still the
 * fragment's to every caller. Split from the fragment by topic; a member that a layer above uses sits up
 * there with it.
 */
@SuppressWarnings("deprecation")
abstract class LockAndChatRows extends ListPickerRows {
    /** The row listing who left your Followers list, and the row that forgets them. */
    static final String UNFOLLOWERS_ROW = "hushgram_unfollowers_row";
    static final String FOLLOWER_HISTORY_ROW = "hushgram_follower_history_row";
    /** The row that lists the chats locked one at a time. */
    static final String LOCKED_CHATS_ROW = "hushgram_locked_chats_row";
    /** The row that lists the Saved collections locked one at a time. */
    static final String LOCKED_COLLECTIONS_ROW = "hushgram_locked_collections_row";
    /** The row that lists the chats hidden one at a time. */
    static final String HIDDEN_CHATS_ROW = "hushgram_hidden_chats_row";
    /** The row that lists the chats pinned to the top of the inbox. */
    static final String PINNED_CHATS_ROW = "hushgram_pinned_chats_row";
    /** The row that sets or changes the HushGram PIN. */
    static final String CHANGE_PIN_ROW = "hushgram_change_pin_row";
    static final String HIDDEN_ACCOUNTS_ROW = "hushgram_hidden_accounts_row";
    static final String HIDDEN_SOUNDS_ROW = "hushgram_hidden_sounds_row";
    static WeakReference<HushgramPreferenceFragment> newPinOwner = new WeakReference<>(null);

    private static void promptNewPin(Preference row, Activity activity, Consumer<Boolean> done) {
        HushgramPreferenceFragment owner = mutationOwner(row);
        if (!allowMutation(row, true)) {
            done.accept(false);
            return;
        }
        newPinOwner = new WeakReference<>(owner);
        PinLock.promptNew(activity, () -> allowMutation(row, true), saved -> {
            if (newPinOwner.get() == owner) newPinOwner = new WeakReference<>(null);
            done.accept(saved);
        });
    }

    /**
     * What unlocks the messages: the phone's lock, a HushGram PIN, or on Android 11 and up the
     * fingerprint or face alone. Choosing the PIN asks for one first when none is set, choosing the
     * fingerprint or face is refused while the phone has none, and a change while the messages are
     * locked asks the current lock, so the choice can't be used to get around it.
     */
    static UnlockWithRow unlockWithRow(Context context) {
        UnlockWithRow row = new UnlockWithRow(context);
        row.setKey(Settings.UNLOCK_WITH.key);
        row.setTitle(L10n.t("Unlock with"));
        row.setDialogTitle(L10n.t("Unlock with"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        if (Build.VERSION.SDK_INT >= 30) {
            row.setEntries(new CharSequence[]{L10n.t("Phone lock"), L10n.t("HushGram PIN"), L10n.t("Fingerprint or face only")});
            row.setEntryValues(new CharSequence[]{UnlockWith.PHONE_LOCK.name(), UnlockWith.PIN.name(), UnlockWith.BIOMETRICS.name()});
        } else {
            row.setEntries(new CharSequence[]{L10n.t("Phone lock"), L10n.t("HushGram PIN")});
            row.setEntryValues(new CharSequence[]{UnlockWith.PHONE_LOCK.name(), UnlockWith.PIN.name()});
        }
        row.setValue(Settings.UNLOCK_WITH.savedValue().name());
        row.setOnPreferenceChangeListener((preference, value) -> {
            UnlockWith target = UnlockWith.PIN.name().equals(value) ? UnlockWith.PIN
                    : UnlockWith.BIOMETRICS.name().equals(value) ? UnlockWith.BIOMETRICS : UnlockWith.PHONE_LOCK;
            if (target == UnlockWith.BIOMETRICS && !MessagesLock.biometricsReady(preference.getContext())) {
                Utils.showToastLong(noBiometrics(MessagesLock.biometricsState(preference.getContext())));
                return false;
            }
            Activity activity = activityOf(preference.getContext());
            if (activity == null) return !PinLock.protects();
            UnlockWithRow unlockRow = (UnlockWithRow) preference;
            Runnable change = () -> {
                if (!allowMutation(unlockRow, true)) return;
                if (target == UnlockWith.PIN && !PinLock.isSet()) {
                    promptNewPin(unlockRow, activity, saved -> {
                        if (saved) saveDeferred(unlockRow, Settings.UNLOCK_WITH, target);
                    });
                } else {
                    saveDeferred(unlockRow, Settings.UNLOCK_WITH, target);
                }
            };
            MessagesLock.confirmPinThen(activity, change);
            return false;
        });
        return row;
    }

    /** The row that sets or changes the HushGram PIN; changing it while locked asks the current lock first. */
    static Row changePinRow(Context context) {
        Row row = new Row(context);
        row.setKey(CHANGE_PIN_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("HushGram PIN"));
        row.setSummary(L10n.t("Set or change the 4 to 8 digit PIN. It stays on this phone and isn't in a backup."));
        row.setOnPreferenceClickListener(tapped -> {
            Activity activity = activityOf(tapped.getContext());
            if (activity == null) return true;
            Runnable prompt = () -> promptNewPin(row, activity, saved -> {
                if (saved) Utils.showToastShort(L10n.t("PIN saved."));
            });
            // Changing the PIN asks the current one; with no PIN yet there's nothing to ask.
            MessagesLock.confirmPinThen(activity, prompt);
            return true;
        });
        return row;
    }

    /** The row that opens the list of chats locked one at a time. */
    Row lockedChatsRow(Context context) {
        Row row = new Row(context);
        row.setKey(LOCKED_CHATS_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("Locked chats"));
        row.setSummary(L10n.t("Lock single chats. A locked chat opens only once you unlock it the way Unlock with "
                + "says, and its notifications say only that a message came."));
        row.setOnPreferenceClickListener(tapped -> {
            showLockedChats();
            return true;
        });
        return row;
    }

    /**
     * The locked chats of the account you're signed in to, each with a check, and the chat you
     * opened last on it above them when it isn't on the list. Checking one locks it at once;
     * unchecking one asks the phone's lock first while anything is locked, so the list can't be used
     * to get around it. Every change is for the account the list was opened on, and none is offered
     * while that account isn't known.
     */
    private void showLockedChats() {
        Context context = getActivity();
        if (context == null) return;
        String account = ChatAccounts.active();
        List<ChatLocks.Chat> chats = new ArrayList<>(ChatLocks.chats(account));
        ChatLocks.Chat last = ChatLocks.lastOpened(account);
        int offered = last == null ? 0 : 1;
        if (last != null) chats.add(0, last);
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Locked chats"));
        if (chats.isEmpty()) {
            builder.setMessage(L10n.t("Open a chat in Instagram, then come back here to lock it."));
        } else {
            CharSequence[] names = new CharSequence[chats.size()];
            boolean[] locked = new boolean[chats.size()];
            for (int i = 0; i < names.length; i++) {
                boolean offer = i < offered;
                names[i] = offer ? L10n.f("%1$s (opened last)", chats.get(i).name) : chats.get(i).name;
                locked[i] = !offer;
            }
            builder.setMultiChoiceItems(names, locked, (dialog, which, checked) ->
                    lockChat((AlertDialog) dialog, account, chats.get(which), which, checked));
        }
        show(builder.setPositiveButton(L10n.t("OK"), null));
    }

    private void lockChat(AlertDialog dialog, String account, ChatLocks.Chat chat, int position, boolean lock) {
        if (!allowMutation()) {
            setChecked(dialog, position, !lock);
            return;
        }
        if (lock) {
            if (!ChatLocks.add(account, chat.id, chat.name)) {
                notSaved(dialog, position, false);
                return;
            }
            MessagesLock.chatListed();
            Utils.showToastShort(L10n.f("%1$s is locked", L10n.isolate(chat.name)));
            return;
        }
        Runnable unlock = () -> {
            if (!allowMutation()) {
                setChecked(dialog, position, true);
                return;
            }
            if (!ChatLocks.remove(account, chat.id)) {
                notSaved(dialog, position, true);
                return;
            }
            Utils.showToastShort(L10n.f("%1$s is unlocked", L10n.isolate(chat.name)));
            setChecked(dialog, position, false);
        };
        Activity activity = getActivity();
        if (activity == null) {
            setChecked(dialog, position, true);
            return;
        }
        // Stays checked until the phone's lock says it's you, if anything is locked.
        setChecked(dialog, position, true);
        MessagesLock.confirmChatsThen(activity, unlock);
    }

    /** The row that opens the list of Saved collections locked one at a time (#678). */
    Row lockedCollectionsRow(Context context) {
        Row row = new Row(context);
        row.setKey(LOCKED_COLLECTIONS_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("Locked collections"));
        row.setSummary(L10n.t("Lock single collections in Saved. Long press one there to lock it or take its lock off. "
                + "A locked collection opens only once you unlock it the way Unlock with says. Saving a post to it "
                + "never asks."));
        row.setOnPreferenceClickListener(tapped -> {
            showLockedCollections();
            return true;
        });
        return row;
    }

    /**
     * The locked collections of the account you're signed in to, each with a check, and the
     * collection you opened last on it above them when it isn't on the list, as Locked chats lists
     * chats. Unchecking one asks first while anything is locked.
     */
    private void showLockedCollections() {
        Context context = getActivity();
        if (context == null) return;
        // The collection you open next is learned by name for this list, even with nothing locked.
        CollectionLocks.lookForNames();
        String account = ChatAccounts.active();
        List<String> collections = new ArrayList<>(CollectionLocks.names(account));
        String last = CollectionLocks.lastOpened(account);
        int offered = last == null ? 0 : 1;
        if (last != null) collections.add(0, last);
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Locked collections"));
        if (collections.isEmpty()) {
            builder.setMessage(L10n.t("Long press a collection in Saved to lock it, or open one and come back here."));
        } else {
            CharSequence[] names = new CharSequence[collections.size()];
            boolean[] locked = new boolean[collections.size()];
            for (int i = 0; i < names.length; i++) {
                boolean offer = i < offered;
                names[i] = offer ? L10n.f("%1$s (opened last)", collections.get(i)) : collections.get(i);
                locked[i] = !offer;
            }
            builder.setMultiChoiceItems(names, locked, (dialog, which, checked) ->
                    lockCollection((AlertDialog) dialog, account, collections.get(which), which, checked));
        }
        show(builder.setPositiveButton(L10n.t("OK"), null));
    }

    private void lockCollection(AlertDialog dialog, String account, String name, int position, boolean lock) {
        if (!allowMutation()) {
            setChecked(dialog, position, !lock);
            return;
        }
        if (lock) {
            if (!CollectionLocks.add(account, name)) {
                notSaved(dialog, position, false);
                return;
            }
            Utils.showToastShort(L10n.f("%1$s is locked", L10n.isolate(name)));
            return;
        }
        Runnable unlock = () -> {
            if (!allowMutation()) {
                setChecked(dialog, position, true);
                return;
            }
            if (!CollectionLocks.remove(account, name)) {
                notSaved(dialog, position, true);
                return;
            }
            Utils.showToastShort(L10n.f("%1$s is unlocked", L10n.isolate(name)));
            setChecked(dialog, position, false);
        };
        Activity activity = getActivity();
        if (activity == null) {
            setChecked(dialog, position, true);
            return;
        }
        // Stays checked until the phone's lock says it's you, if anything is locked.
        setChecked(dialog, position, true);
        MessagesLock.confirmCollectionsThen(activity, unlock);
    }

    /** The row that opens the list of chats hidden one at a time. */
    Row hiddenChatsRow(Context context) {
        Row row = new Row(context);
        row.setKey(HIDDEN_CHATS_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("Hidden chats"));
        row.setSummary(L10n.t("Hide single chats. A hidden chat leaves your inbox and its notifications don't post "
                + "until you show it here again."));
        row.setOnPreferenceClickListener(tapped -> {
            Activity activity = getActivity();
            if (activity == null) return true;
            // The list names the chats, so it asks the phone's lock first while Lock your messages is on.
            MessagesLock.confirmHiddenThen(activity, this::showHiddenChats);
            return true;
        });
        return row;
    }

    /**
     * The hidden chats of the account you're signed in to, each with a check, and the chat you
     * opened last on it above them when it isn't hidden. Checking one hides it at once; unchecking
     * one shows it again, on that account only. Paused, the list still shows what you chose, though
     * Instagram shows every chat until HushGram is back on. None is offered while the account isn't
     * known.
     */
    private void showHiddenChats() {
        Context context = getActivity();
        if (context == null) return;
        show(hiddenChatsList(context, this::allowMutation));
    }

    /**
     * The same list over whatever Instagram screen [activity] shows, for two quick taps on Messages
     * (#358). Nothing on the list changes while these settings are locked. The caller has already
     * asked the phone's lock when a messages lock is on.
     */
    public static void showHiddenChatsOver(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        AlertDialog dialog = hiddenChatsList(activity, () -> {
            if (!SettingsLock.locked()) return true;
            sayLocked();
            return false;
        }).show();
        ScreenColors.dialog(dialog);
    }

    /** Builds the hidden chats list, asking [allowMutation] before each check changes. */
    private static AlertDialog.Builder hiddenChatsList(Context context, BooleanSupplier allowMutation) {
        String account = ChatAccounts.active();
        List<ChatLocks.Chat> chats = new ArrayList<>(HiddenChats.saved(account));
        ChatLocks.Chat last = HiddenChats.lastOpened(account);
        int offered = last == null ? 0 : 1;
        if (last != null) chats.add(0, last);
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Hidden chats"));
        if (chats.isEmpty()) {
            builder.setMessage(L10n.t("Open a chat in Instagram, then come back here to hide it."));
        } else {
            CharSequence[] names = new CharSequence[chats.size()];
            boolean[] hidden = new boolean[chats.size()];
            for (int i = 0; i < names.length; i++) {
                boolean offer = i < offered;
                names[i] = offer ? L10n.f("%1$s (opened last)", chats.get(i).name) : chats.get(i).name;
                hidden[i] = !offer;
            }
            builder.setMultiChoiceItems(names, hidden, (dialog, which, checked) -> {
                if (!allowMutation.getAsBoolean()) {
                    setChecked((AlertDialog) dialog, which, !checked);
                    return;
                }
                ChatLocks.Chat chat = chats.get(which);
                if (checked) {
                    if (!HiddenChats.add(account, chat.id, chat.name)) {
                        notSaved((AlertDialog) dialog, which, false);
                        return;
                    }
                    Utils.showToastShort(L10n.f("%1$s is hidden", L10n.isolate(chat.name)));
                } else {
                    if (!HiddenChats.remove(account, chat.id)) {
                        notSaved((AlertDialog) dialog, which, true);
                        return;
                    }
                    Utils.showToastShort(L10n.f("%1$s is shown again", L10n.isolate(chat.name)));
                }
            });
        }
        return builder.setPositiveButton(L10n.t("OK"), null);
    }

    /** The row that opens the list of chats pinned to the top of your inbox (#345). */
    Row pinnedChatsRow(Context context) {
        Row row = new Row(context);
        row.setKey(PINNED_CHATS_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("Pinned chats"));
        row.setSummary(L10n.t("Keeps the chats you pick at the top of your inbox. The pins stay on this phone, "
                + "and Instagram's own order holds for every other chat."));
        row.setOnPreferenceClickListener(tapped -> {
            Context host = getActivity();
            if (host == null) return true;
            show(pinnedChatsList(host, this::allowMutation));
            return true;
        });
        return row;
    }

    /**
     * The chats pinned on the account you're signed in to, each with a check, and the chat you opened
     * last above them when it isn't pinned. Checking one pins it at once, below the ones pinned
     * before it; unchecking one puts it back where Instagram has it. Each account keeps its own pins.
     */
    private static AlertDialog.Builder pinnedChatsList(Context context, BooleanSupplier allowMutation) {
        String account = ChatAccounts.active();
        List<ChatLocks.Chat> chats = new ArrayList<>(PinnedChats.saved(account));
        ChatLocks.Chat last = PinnedChats.lastOpened(account);
        int offered = last == null ? 0 : 1;
        if (last != null) chats.add(0, last);
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Pinned chats"));
        if (chats.isEmpty()) {
            builder.setMessage(L10n.t("Open a chat in Instagram, then come back here to pin it."));
        } else {
            CharSequence[] names = new CharSequence[chats.size()];
            boolean[] pinned = new boolean[chats.size()];
            for (int i = 0; i < names.length; i++) {
                boolean offer = i < offered;
                names[i] = offer ? L10n.f("%1$s (opened last)", chats.get(i).name) : chats.get(i).name;
                pinned[i] = !offer;
            }
            builder.setMultiChoiceItems(names, pinned, (dialog, which, checked) -> {
                if (!allowMutation.getAsBoolean()) {
                    setChecked((AlertDialog) dialog, which, !checked);
                    return;
                }
                ChatLocks.Chat chat = chats.get(which);
                if (checked) {
                    if (!PinnedChats.add(account, chat.id, chat.name)) {
                        notSaved((AlertDialog) dialog, which, false);
                        return;
                    }
                    Utils.showToastShort(L10n.f("%1$s is pinned", L10n.isolate(chat.name)));
                } else {
                    if (!PinnedChats.remove(account, chat.id)) {
                        notSaved((AlertDialog) dialog, which, true);
                        return;
                    }
                    Utils.showToastShort(L10n.f("%1$s is unpinned", L10n.isolate(chat.name)));
                }
            });
        }
        return builder.setPositiveButton(L10n.t("OK"), null);
    }

    /** The row that opens the list of accounts whose posts Home and Following leave out. */
    Row hiddenAccountsRow(Context context) {
        Row row = new Row(context);
        row.setKey(HIDDEN_ACCOUNTS_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("Hidden accounts"));
        row.setSummary(L10n.t("Takes posts by the accounts you pick out of Home and Following. Each account you "
                + "sign in to keeps its own list."));
        row.setOnPreferenceClickListener(tapped -> {
            showHiddenAccounts();
            return true;
        });
        return row;
    }

    /**
     * The usernames hidden for the signed-in account, each with a check. Unchecking one shows that
     * account's posts again at once, and checking it again hides them. Add a username opens a box to
     * type one. Paused, the list still shows what you chose, though Home shows every post.
     */
    void showHiddenAccounts() {
        Context context = getActivity();
        if (context == null) return;
        List<String> names = HiddenAccounts.saved();
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Hidden accounts"));
        if (names.isEmpty()) {
            builder.setMessage(L10n.t("No accounts are hidden yet. Add a username to take that account's posts out "
                    + "of Home and Following."));
        } else {
            CharSequence[] shown = new CharSequence[names.size()];
            boolean[] hidden = new boolean[names.size()];
            for (int i = 0; i < shown.length; i++) {
                shown[i] = "@" + names.get(i);
                hidden[i] = true;
            }
            builder.setMultiChoiceItems(shown, hidden, (dialog, which, checked) -> {
                if (!allowMutation()) {
                    setChecked((AlertDialog) dialog, which, !checked);
                    return;
                }
                String name = names.get(which);
                if (checked) {
                    HiddenAccounts.add(name);
                    Utils.showToastShort(L10n.f("Posts from @%1$s are hidden", name));
                } else {
                    HiddenAccounts.remove(name);
                    Utils.showToastShort(L10n.f("Posts from @%1$s show again", name));
                }
            });
        }
        show(builder.setNeutralButton(L10n.t("Add a username"), (dialog, which) -> askHiddenAccount())
                .setPositiveButton(L10n.t("OK"), null));
    }

    /** The row that opens the list of sounds whose reels the Reels tab leaves out. */
    Row hiddenSoundsRow(Context context) {
        Row row = new Row(context);
        row.setKey(HIDDEN_SOUNDS_ROW);
        row.setPersistent(false);
        row.setTitle(L10n.t("Hidden sounds"));
        row.setSummary(L10n.t("The sounds you hid with the music icon. Uncheck one to see its reels again."));
        row.setOnPreferenceClickListener(tapped -> {
            showHiddenSounds();
            return true;
        });
        return row;
    }

    /**
     * The hidden sounds, each with a check. Unchecking one brings its reels back to the Reels tab at
     * once, and checking it again hides them. Paused, the list still shows what you chose, though the
     * tab shows every reel.
     */
    void showHiddenSounds() {
        Context context = getActivity();
        if (context == null) return;
        List<HiddenSounds.Sound> sounds = HiddenSounds.saved();
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(L10n.t("Hidden sounds"));
        if (sounds.isEmpty()) {
            builder.setMessage(L10n.t("No sounds are hidden yet. Turn on Hide reels by sound, then tap the music "
                    + "icon beside a reel."));
        } else {
            CharSequence[] shown = new CharSequence[sounds.size()];
            boolean[] hidden = new boolean[sounds.size()];
            for (int i = 0; i < shown.length; i++) {
                shown[i] = L10n.isolate(ReelSoundButton.label(context, sounds.get(i)));
                hidden[i] = true;
            }
            builder.setMultiChoiceItems(shown, hidden, (dialog, which, checked) -> {
                if (!allowMutation()) {
                    setChecked((AlertDialog) dialog, which, !checked);
                    return;
                }
                HiddenSounds.Sound sound = sounds.get(which);
                String name = L10n.isolate(ReelSoundButton.label(context, sound));
                if (checked) {
                    HiddenSounds.add(sound);
                    Utils.showToastShort(L10n.f("Hiding reels with %1$s", name));
                } else {
                    HiddenSounds.remove(sound.id);
                    Utils.showToastShort(L10n.f("Showing reels with %1$s again", name));
                }
            });
        }
        show(builder.setPositiveButton(L10n.t("OK"), null));
    }

    /** The name the file picker shows for [uri], or null when it gives none. */
    @Nullable
    static String shownName(Context context, Uri uri) {
        try (android.database.Cursor row = context.getContentResolver().query(uri,
                new String[] {android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (row != null && row.moveToFirst() && !row.isNull(0)) return row.getString(0);
        } catch (Exception failure) {
            Logger.printInfo(() -> "Story fonts: the picker gave no file name", failure);
        }
        return null;
    }

    /**
     * A box to type a username in. Hide their posts adds it for the signed-in account and goes back
     * to the list; a name that can't be a username is turned down with a toast saying what one is.
     */
    void askHiddenAccount() {
        Context context = getActivity();
        if (context == null) return;
        EditText field = new EditText(context);
        field.setTag(HIDDEN_ACCOUNTS_ROW);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setHint(L10n.t("Username"));
        field.setContentDescription(L10n.t("Username"));
        int inset = Math.round(20 * context.getResources().getDisplayMetrics().density);
        FrameLayout box = new FrameLayout(context);
        box.setPaddingRelative(inset, inset / 2, inset, 0);
        box.addView(field);
        AlertDialog dialog = show(new AlertDialog.Builder(context)
                .setTitle(L10n.t("Add a username"))
                .setView(box)
                .setPositiveButton(L10n.t("Hide their posts"), (shown, which) -> {
                    if (!allowMutation()) return;
                    String name = HiddenAccounts.add(field.getText().toString());
                    if (name == null) {
                        Utils.showToastShort(L10n.t("Up to 30 letters, numbers, dots and underscores"));
                    } else {
                        Utils.showToastShort(L10n.f("Posts from @%1$s are hidden", name));
                    }
                    showHiddenAccounts();
                })
                .setNegativeButton(L10n.t("Cancel"), (shown, which) -> showHiddenAccounts()));
        fitAboveKeyboard(dialog);
    }

    /** A chat's change couldn't be saved: its check goes back to [saved], what the list still holds, and a toast says so. */
    private static void notSaved(AlertDialog dialog, int position, boolean saved) {
        setChecked(dialog, position, saved);
        Utils.showToastShort(L10n.t("Couldn't finish that change. Showing what's saved."));
    }

    /** A privacy row's summary, plus how much of the patch this build has when it's only part. */
    static String withCoverage(String summary, String encodedCoverage) {
        String note = PatchFamily.partialCoverageNote(encodedCoverage);
        return note.isEmpty() ? summary : summary + " " + note;
    }

    /**
     * [summary] with the note a switch that keeps every video on a TextureView carries, which takes HDR away from them
     * ({@link app.hushgram.extension.instagram.media.VideoSurface}, #1209).
     */
    static String turnsHdrOff(String summary) {
        return summary + " " + L10n.t("Videos play without HDR while it's on.");
    }

    /** [summary] with the note a switch that works the phone hard carries (#510). */
    static String slowsOlderPhones(String summary) {
        return summary + " " + L10n.t("Can slow down older phones.");
    }

    /**
     * Hands [changed] the activity under HushGram settings each time [row] is flipped. Settings are a
     * dialog over Instagram's screen, which never resumes when they close, so a helper that decides as
     * an activity resumes hears of the change here. A list row's new choice counts as a flip.
     */
    static <P extends Preference> P onFlip(P row, java.util.function.Consumer<Activity> changed) {
        row.setOnPreferenceChangeListener((preference, value) -> {
            changed.accept(activityOf(preference.getContext()));
            return true;
        });
        return row;
    }

    /**
     * The quality a video save asks for. The list's values are the setting's own names, which is
     * what the shared page syncs a list by, and the summary says what the choice does.
     */
    static NavigationRow navigationRow(Context context) {
        return tabRow(context, NavigationRow.Use.SETTINGS);
    }

    /**
     * What a way-in switch does, for the shortcut, the logo press and the menu row's hide switch.
     * The hide switch says when it can't hide the row because nothing else opens HushGram.
     */
    static String wayInSummary(Setting<?> setting) {
        if (setting == Settings.SETTINGS_SHORTCUT) {
            return L10n.t("Puts HushGram settings in the menu you get by holding Instagram's icon. Off, it leaves that menu.");
        }
        if (setting == Settings.SETTINGS_LOGO_PRESS) {
            return L10n.t("A long press on the Instagram logo at the top of Home opens these settings. Off, the long "
                    + "press goes back to Instagram.");
        }
        if (Settings.HIDE_MENU_ROW.savedValue() && SettingsEntry.waysInOn() == 0) {
            return L10n.t("No other way into HushGram is on, so the row stays in Instagram's menu.");
        }
        return L10n.t("Instagram's Settings and activity screen leaves out the HushGram row while another way here "
                + "opens HushGram. With every other way off, the row comes back.");
    }

    /**
     * The switch for opening HushGram with a long press on your profile's menu button (#84). The
     * button already on screen takes the change once the setting has it, after this change's own
     * sync, so no restart.
     */
    static SwitchPreference profileMenuRow(Context context) {
        SwitchPreference row = toggle(context, Settings.PROFILE_MENU_LONG_PRESS,
                L10n.t("Open settings with a long press on your profile's menu"),
                L10n.t("A long press on the menu button, the three lines at the top right of your own profile, "
                        + "opens HushGram. A tap still opens Instagram's menu, and other profiles stay the same."));
        row.setOnPreferenceChangeListener((preference, value) -> {
            Utils.runOnMainThread(ProfileMenuPress::applyChoice);
            return true;
        });
        return row;
    }

    /** The row choosing the tab whose long press opens the playback quality list (#93). */
    static NavigationRow qualityTabRow(Context context) {
        return tabRow(context, NavigationRow.Use.QUALITY);
    }

    /** The row choosing the tab whose long press turns Ghost mode on or off (#255). */
    static NavigationRow ghostTabRow(Context context) {
        return tabRow(context, NavigationRow.Use.GHOST);
    }

    /** The row choosing the tab whose long press opens Your saved profiles (#629). */
    static NavigationRow savedProfilesTabRow(Context context) {
        return tabRow(context, NavigationRow.Use.SAVED_PROFILES);
    }

    /** The row choosing the tab whose long press opens Favorites (#643). */
    static NavigationRow favoritesTabRow(Context context) {
        return tabRow(context, NavigationRow.Use.FAVORITES);
    }

    /** The row choosing the tab whose long press opens Saved (discussion #988), on the Tab bar page. */
    static NavigationRow savedTabRow(Context context) {
        return tabRow(context, NavigationRow.Use.SAVED);
    }

    /**
     * The row choosing the tab whose long press opens the shortcut chat (discussion #988), on the Tab bar page. It's
     * greyed until a chat is picked from its long press menu in the inbox.
     */
    static NavigationRow shortcutChatTabRow(Context context) {
        NavigationRow row = tabRow(context, NavigationRow.Use.SHORTCUT_CHAT);
        row.setEnabled(ShortcutChat.isSet());
        return row;
    }

    private static NavigationRow tabRow(Context context, NavigationRow.Use use) {
        EnumSetting<NavigationTarget> setting = use == NavigationRow.Use.QUALITY ? Settings.QUALITY_TAB_TARGET
                : use == NavigationRow.Use.GHOST ? Settings.GHOST_TAB_TARGET
                : use == NavigationRow.Use.SAVED_PROFILES ? Settings.SAVED_PROFILES_TAB_TARGET
                : use == NavigationRow.Use.FAVORITES ? Settings.FAVORITES_TAB_TARGET
                : use == NavigationRow.Use.SAVED ? Settings.SAVED_TAB_TARGET
                : use == NavigationRow.Use.SHORTCUT_CHAT ? Settings.SHORTCUT_CHAT_TAB_TARGET
                : Settings.NAVIGATION_SETTINGS_TARGET;
        NavigationRow row = new NavigationRow(context, use);
        row.setKey(setting.key);
        row.setTitle(use == NavigationRow.Use.QUALITY ? L10n.t("Pick the playback quality with a tab long press")
                : use == NavigationRow.Use.GHOST ? L10n.t("Turn Ghost mode on or off with a tab long press")
                : use == NavigationRow.Use.SAVED_PROFILES ? L10n.t("Open Saved profiles with a tab long press")
                : use == NavigationRow.Use.FAVORITES ? L10n.t("Open Favorites with a tab long press")
                : use == NavigationRow.Use.SAVED ? L10n.t("Open Saved with a tab long press")
                : use == NavigationRow.Use.SHORTCUT_CHAT ? L10n.t("Open the shortcut chat with a tab long press")
                : L10n.t("Open settings with a tab long press"));
        row.setDialogTitle(L10n.t("Choose a tab"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        NavigationTarget[] targets = NavigationTarget.values();
        CharSequence[] labels = new CharSequence[targets.length];
        CharSequence[] values = new CharSequence[targets.length];
        for (int i = 0; i < targets.length; i++) {
            labels[i] = navigationLabel(targets[i]);
            values[i] = targets[i].name();
        }
        row.setEntries(labels);
        row.setEntryValues(values);
        row.setValue(setting.savedValue().name());
        return row;
    }

    static QualityRow qualityRow(Context context) {
        QualityRow row = new QualityRow(context);
        row.setKey(Settings.DOWNLOAD_QUALITY.key);
        row.setTitle(L10n.t("Download quality"));
        row.setDialogTitle(L10n.t("Download quality"));
        // A list's dialog keeps DialogPreference's Cancel, which Android fills in the activity's
        // language unless it's set here, as the folder and file name rows' are.
        row.setNegativeButtonText(L10n.t("Cancel"));
        DownloadQuality[] qualities = DownloadQuality.values();
        CharSequence[] entries = new CharSequence[qualities.length];
        CharSequence[] values = new CharSequence[qualities.length];
        for (int i = 0; i < qualities.length; i++) {
            entries[i] = qualityLabel(qualities[i]);
            values[i] = qualities[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.DOWNLOAD_QUALITY.savedValue().name());
        return row;
    }

    /**
     * What the list shows for [quality]: a word for the two ends, the label itself between them. A
     * Download button's hold lists the same (#1135).
     */
    public static String qualityLabel(DownloadQuality quality) {
        switch (quality) {
            case BEST:
                return L10n.t("Best");
            case ABOVE_1080:
                return L10n.t("Best, even above 1080p");
            case SMALLEST:
                return L10n.t("Smallest");
            default:
                return L10n.isolate(quality.ceilingLabel());
        }
    }

    /**
     * The quality videos play at. Like the download quality's row, its values are the setting's own
     * names and its summary says what the choice does.
     */
    static PlaybackQualityRow playbackQualityRow(Context context) {
        PlaybackQualityRow row = new PlaybackQualityRow(context);
        row.setKey(Settings.PLAYBACK_QUALITY.key);
        row.setTitle(L10n.t("Playback quality"));
        row.setDialogTitle(L10n.t("Playback quality"));
        // Android's own Cancel follows the activity's language, as the download quality's did.
        row.setNegativeButtonText(L10n.t("Cancel"));
        PlaybackQuality[] qualities = PlaybackQuality.values();
        CharSequence[] entries = new CharSequence[qualities.length];
        CharSequence[] values = new CharSequence[qualities.length];
        for (int i = 0; i < qualities.length; i++) {
            entries[i] = playbackQualityLabel(qualities[i]);
            values[i] = qualities[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.PLAYBACK_QUALITY.savedValue().name());
        return row;
    }

    /** What the list calls [quality]: Auto for Instagram's own choice, and a ceiling by its label. */
    static String playbackQualityLabel(PlaybackQuality quality) {
        switch (quality) {
            case DATA_SAVER:
                return L10n.t("Data saver");
            case P480:
            case P720:
            case P1080:
            case P1440:
                return L10n.f("Up to %1$s", L10n.isolate(quality.fileValue));
            case HIGHEST:
                return L10n.t("Highest");
            default:
                return L10n.t("Auto");
        }
    }

    /**
     * Where Tap to play holds starts. Like the playback quality's row, its values are the setting's
     * own names and its summary says what the choice does.
     */
    /** Clear now: empties the media cache off the main thread, then shows what it freed on the row. */
    static void clearMediaCache(Preference row) {
        if (!allowMutation(row, true)) return;
        Context context = row.getContext();
        if (!Utils.runOnBackgroundThread(() -> {
            if (!asyncChangesAllowed()) {
                Utils.showToastLong(heldMessage());
                return;
            }
            long freed = MediaCache.clearNow(context);
            String size = L10n.isolate(Formatter.formatShortFileSize(context, freed));
            String shown = MediaCache.videosWaiting(context)
                    ? L10n.f("Freed %1$s. The videos go the next time Instagram starts.", size)
                    : L10n.f("Freed %1$s.", size);
            Utils.runOnMainThread(() -> {
                row.setSummary(shown);
                Utils.showToastShort(shown);
            });
        })) {
            Utils.showToastLong(L10n.t("Couldn't clear the saved copies. Try again."));
        }
    }

    /** What Clear now does, the summary its row starts with. */
    static String clearMediaCacheSummary() {
        return L10n.t("Deletes the saved photos Instagram keeps to show again, whatever their size, "
                + "and the saved videos the next time it starts.");
    }

    /**
     * Adds how much Instagram's saved photos and videos take up now under what Clear now does (#713),
     * read off the main thread since it walks the cache folders. A row that already says what a clear
     * freed keeps saying that.
     */
    static void showMediaCacheSize(Preference row) {
        Context context = row.getContext();
        Utils.runOnBackgroundThread(() -> {
            String size = L10n.isolate(Formatter.formatShortFileSize(context, MediaCache.size(context)));
            String shown = clearMediaCacheSummary() + "\n" + L10n.f("Saved photos and videos take up %1$s now.", size);
            Utils.runOnMainThread(() -> {
                if (clearMediaCacheSummary().contentEquals(String.valueOf(row.getSummary()))) row.setSummary(shown);
            });
        });
    }

    /** How big Instagram's saved photos and videos may get before Clear the media cache empties them, in MB (#713). */
    static SliderRow mediaCacheLimitRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.MEDIA_CACHE_LIMIT_MB, 100, L10n.t("%1$d MB"));
        row.setTitle(L10n.t("Cache size limit"));
        row.setText(String.valueOf(Settings.MEDIA_CACHE_LIMIT_MB.savedValue()));
        return row;
    }

    /** How many of the newest unfollowers the list row shows. */
    static final int UNFOLLOWERS_SHOWN = 50;

    /**
     * The row listing who left your Followers list, newest first with the day each was seen gone, and
     * when the list was last seen in full. Read off the main thread, so it says so until it's read.
     */
    static Preference unfollowersRow(Context context) {
        Row row = new Row(context);
        row.setKey(UNFOLLOWERS_ROW);
        row.setPersistent(false);
        row.setSelectable(false);
        row.setTitle(L10n.t("Who unfollowed you"));
        row.setSummary(L10n.t("Reading the list…"));
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!Utils.runOnBackgroundThread(() -> {
            String summary = unfollowersSummary(Unfollowers.shown(application));
            Utils.runOnMainThread(() -> row.setSummary(summary));
        })) {
            row.setSummary(unfollowersSummary(Unfollowers.shown(application)));
        }
        return mark(row, SettingsIcons.PERSON);
    }

    /** The row logging who left, came back or is new since each whole Followers list was kept. */
    static Preference followerHistoryRow(Context context) {
        Row row = new Row(context);
        row.setKey(FOLLOWER_HISTORY_ROW);
        row.setPersistent(false);
        row.setSelectable(false);
        row.setTitle(L10n.t("Follower history"));
        row.setSummary(L10n.t("Reading the list…"));
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!Utils.runOnBackgroundThread(() -> {
            String summary = followerHistorySummary(Unfollowers.history(application));
            Utils.runOnMainThread(() -> row.setSummary(summary));
        })) {
            row.setSummary(followerHistorySummary(Unfollowers.history(application)));
        }
        return mark(row, SettingsIcons.PERSON);
    }

    /** What the history row says for [changes], newest first. */
    static String followerHistorySummary(java.util.List<FollowerHistory.Change> changes) {
        if (changes.isEmpty()) {
            return L10n.t("Nothing logged yet. With Recent unfollowers on, each time you scroll your own Followers "
                    + "list to the end, changes since the last time are added here.");
        }
        java.text.DateFormat day = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM);
        StringBuilder text = new StringBuilder();
        int shown = 0;
        for (FollowerHistory.Change change : changes) {
            if (shown == UNFOLLOWERS_SHOWN) break;
            String who = change.username.isEmpty() ? L10n.f("Account %1$s", change.id) : "@" + change.username;
            String when = day.format(new java.util.Date(change.when));
            String line = change.kind == FollowerHistory.UNFOLLOWED ? L10n.f("%1$s unfollowed you, %2$s", who, when)
                    : change.kind == FollowerHistory.FOLLOWED_AGAIN ? L10n.f("%1$s followed you again, %2$s", who, when)
                    : L10n.f("%1$s started following you, %2$s", who, when);
            text.append(line).append('\n');
            shown++;
        }
        if (changes.size() > UNFOLLOWERS_SHOWN) text.append(L10n.t("Only the newest 50 are shown.")).append('\n');
        return text.toString().trim();
    }

    /** What the unfollowers row says for [record]. */
    static String unfollowersSummary(Unfollowers.Record record) {
        if (record.checked <= 0) {
            return L10n.t("Nothing to compare yet. With Recent unfollowers on, open your own Followers list and "
                    + "scroll to the end. The next time you do, anyone missing shows here.");
        }
        java.text.DateFormat day = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM);
        String last = L10n.f("Last seen in full on %1$s.", day.format(new java.util.Date(record.checked)));
        if (record.left.isEmpty()) return L10n.t("No one has left since then.") + "\n" + last;
        StringBuilder text = new StringBuilder();
        int shown = 0;
        for (Unfollowers.Left left : record.left) {
            if (shown == UNFOLLOWERS_SHOWN) break;
            String who = left.username.isEmpty() ? L10n.f("Account %1$s", left.id) : "@" + left.username;
            text.append(L10n.f("%1$s, gone by %2$s", who, day.format(new java.util.Date(left.when)))).append('\n');
            shown++;
        }
        if (record.left.size() > UNFOLLOWERS_SHOWN) text.append(L10n.t("Only the newest 50 are shown.")).append('\n');
        return text.append(last).toString();
    }

    /**
     * After a history list's clear: [message] with Undo, on [bar] or under the settings page [row]
     * is on, for as long as Reset to defaults' Undo stays. Undo puts the whole list back from [held]
     * through [putBack] and then runs [shown]. Leaving the page, a search, another Undo or the time
     * running out drops [held], and the clear is final. With nowhere to show Undo, [message] is a
     * toast and the clear is final at once.
     */
    static void offerUndo(Preference row, @Nullable UndoBar bar, String message, ClearedFiles held,
                          java.util.function.BiPredicate<Context, ClearedFiles> putBack, Runnable shown) {
        Runnable undo = () -> undoClear(row, held, putBack, shown);
        if (bar != null && bar.view.isAttachedToWindow()) {
            bar.show(message, undo, held::drop);
            return;
        }
        HushgramPreferenceFragment owner = mutationOwner(row);
        SettingsDialog screen = owner != null && owner.isAdded() && owner.getParentFragment() instanceof SettingsDialog
                ? (SettingsDialog) owner.getParentFragment() : null;
        if (screen == null || screen.getView() == null) {
            held.drop();
            Utils.showToastShort(message);
            return;
        }
        owner.undoPage = owner.shownPage();
        screen.showUndo(message, undo, held::drop);
    }

    /** Undo on a history list's clear: the whole list back off the main thread, then [shown]. */
    private static void undoClear(Preference row, ClearedFiles held,
                                  java.util.function.BiPredicate<Context, ClearedFiles> putBack, Runnable shown) {
        if (!allowMutation(row, false)) {
            held.drop();
            return;
        }
        Context context = row.getContext();
        if (!Utils.runOnBackgroundThread(() -> {
            // The lock can close while the Undo waits for its thread.
            boolean allowed = asyncChangesAllowed();
            boolean back = allowed && putBack.test(context, held);
            held.drop();
            Utils.runOnMainThread(() -> {
                if (back) Utils.showToastShort(L10n.t("List restored."));
                else Utils.showToastLong(allowed ? L10n.t("Couldn't finish that change. Showing what's saved.") : heldMessage());
                shown.run();
            });
        })) {
            held.drop();
            Utils.showToastLong(L10n.t("Couldn't start that. Try again."));
        }
    }

    /** Puts what [summary] reads off the main thread on [row]. */
    static void readSummary(Preference row, java.util.function.Supplier<String> summary) {
        if (!Utils.runOnBackgroundThread(() -> {
            String text = summary.get();
            Utils.runOnMainThread(() -> row.setSummary(text));
        })) {
            row.setSummary(summary.get());
        }
    }

    /**
     * Forgets every account's saved Followers list and unfollowers, off the main thread, says so, and
     * empties [list]. It's handed over rather than looked up, since a search that hides the list row
     * takes it off the screen, and it came back still naming everyone (S22, 2026-10-15).
     */
    static void clearUnfollowers(Preference row, Preference list, Preference history) {
        if (!allowMutation(row, true)) return;
        Context context = row.getContext();
        if (!Utils.runOnBackgroundThread(() -> {
            if (!asyncChangesAllowed()) {
                Utils.showToastLong(heldMessage());
                return;
            }
            ClearedFiles cleared = Unfollowers.clearForUndo(context);
            Utils.runOnMainThread(() -> {
                if (cleared != null) {
                    list.setSummary(unfollowersSummary(Unfollowers.Record.NONE));
                    history.setSummary(followerHistorySummary(java.util.Collections.emptyList()));
                    offerUndo(row, null, L10n.t("Unfollower list cleared."), cleared, Unfollowers::putBack, () -> {
                        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
                        readSummary(list, () -> unfollowersSummary(Unfollowers.shown(application)));
                        readSummary(history, () -> followerHistorySummary(Unfollowers.history(application)));
                    });
                } else {
                    Utils.showToastLong(L10n.t("Couldn't clear the unfollower list. Try again."));
                }
            });
        })) {
            Utils.showToastLong(L10n.t("Couldn't clear the unfollower list. Try again."));
        }
    }

    /** Forgets every save Skip what's already saved remembers, off the main thread, and says so. */
    static void clearDownloadHistory(Preference row) {
        if (!allowMutation(row, true)) return;
        Context context = row.getContext();
        if (!Utils.runOnBackgroundThread(() -> {
            if (!asyncChangesAllowed()) {
                Utils.showToastLong(heldMessage());
                return;
            }
            ClearedFiles cleared = DownloadHistory.clearForUndo(context);
            Utils.runOnMainThread(() -> {
                if (cleared != null) {
                    offerUndo(row, null, L10n.t("Download history cleared."), cleared, DownloadHistory::putBack, () -> { });
                } else {
                    Utils.showToastLong(L10n.t("Couldn't clear the download history. Try again."));
                }
            });
        })) {
            Utils.showToastLong(L10n.t("Couldn't clear the download history. Try again."));
        }
    }

    /** How many of the newest viewing history rows the settings row shows. Its page has them all. */
    static final int VIEWING_HISTORY_SHOWN = 3;

    /**
     * Keep history for (#228): the newest 500 whatever their age, the start, the newest 1,000 or 2,000,
     * 3, 7, 15 or 30 days, or Custom, which asks for a number of days. A list of everything ever seen
     * isn't offered.
     */
    static HistoryDaysRow historyDaysRow(Context context) {
        HistoryDaysRow row = new HistoryDaysRow(context);
        row.setKey(Settings.VIEWING_HISTORY_DAYS.key);
        row.setTitle(L10n.t("Keep history for"));
        row.setDialogTitle(L10n.t("Keep history for"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        int[] presets = HistoryDaysRow.PRESETS;
        CharSequence[] entries = new CharSequence[presets.length + 1];
        CharSequence[] values = new CharSequence[presets.length + 1];
        for (int i = 0; i < presets.length; i++) {
            entries[i] = historyDaysLabel(presets[i]);
            values[i] = String.valueOf(presets[i]);
        }
        entries[presets.length] = L10n.t("Custom");
        values[presets.length] = HistoryDaysRow.CUSTOM;
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(String.valueOf(Settings.VIEWING_HISTORY_DAYS.savedValue()));
        row.setOnPreferenceChangeListener((preference, value) -> {
            if (!HistoryDaysRow.CUSTOM.equals(value)) return true;
            askHistoryDays((HistoryDaysRow) preference);
            return false;
        });
        return row;
    }

    /** Asks how many days Custom keeps, 1 to 365, and saves a whole number in that range. */
    private static void askHistoryDays(HistoryDaysRow row) {
        Activity activity = activityOf(row.getContext());
        if (activity == null) return;
        int pad = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(pad, pad / 2, pad, 0);
        EditText field = new EditText(activity);
        field.setId(android.R.id.edit);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setSingleLine(true);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)});
        int saved = Settings.VIEWING_HISTORY_DAYS.savedValue();
        if (saved > 0) field.setText(String.valueOf(saved));
        content.addView(field, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(L10n.t("Keep history for"))
                .setMessage(L10n.t("Type how many days to keep, from 1 to 365."))
                .setView(content)
                .setPositiveButton(L10n.t("Save"), (shown, which) -> {
                    int days = HistoryDaysRow.customDays(field.getText().toString());
                    if (days > 0) saveDeferred(row, Settings.VIEWING_HISTORY_DAYS, days);
                })
                .setNegativeButton(L10n.t("Cancel"), null)
                .create();
        dialog.show();
        ScreenColors.dialog(dialog);
        fitAboveKeyboard(dialog);
    }

    /** What Keep history for's list calls [days]: Newest 500 for 0, Newest and the count below 0, else the days. */
    static String historyDaysLabel(int days) {
        if (days < 0) return L10n.f("Newest %1$s", NumberFormat.getIntegerInstance(L10n.locale()).format(-days));
        if (days == 0) return L10n.t("Newest 500");
        if (days == 1) return L10n.t("1 day");
        return L10n.f("%1$s days", NumberFormat.getIntegerInstance(L10n.locale()).format(days));
    }

    /** What the viewing history row says for [rows], newest first, at [now]. */
    static String viewingHistorySummary(List<ViewingHistory.Row> rows, long now) {
        if (rows.isEmpty()) {
            return L10n.t("Nothing here yet. With Keep a viewing history on, what you look at shows up here.");
        }
        StringBuilder text = new StringBuilder();
        int shown = 0;
        for (ViewingHistory.Row seen : rows) {
            if (shown == VIEWING_HISTORY_SHOWN) break;
            String who = seen.owner.isEmpty() ? "" : "@" + seen.owner + ", ";
            String ago = android.text.format.DateUtils.getRelativeTimeSpanString(seen.time, now,
                    android.text.format.DateUtils.MINUTE_IN_MILLIS).toString();
            text.append(who).append(viewingKindLabel(seen.kind)).append(", ").append(ago).append('\n');
            shown++;
        }
        text.append(L10n.f("Tap to see all %1$d, by kind or by search.", rows.size()));
        return text.toString().trim();
    }

    /** What the list calls [kind]. */
    static String viewingKindLabel(ViewingHistory.Kind kind) {
        switch (kind) {
            case POST: return L10n.t("Post");
            case REEL: return L10n.t("Reel");
            case STORY: return L10n.t("Story");
            default: return L10n.t("Profile");
        }
    }
}
