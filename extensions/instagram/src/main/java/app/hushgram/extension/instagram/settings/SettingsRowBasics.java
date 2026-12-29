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
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.Environment;
import android.preference.EditTextPreference;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;
import android.preference.TwoStatePreference;
import android.text.TextUtils;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.text.Normalizer;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

import app.hushgram.extension.instagram.direct.MessagesLock;
import app.hushgram.extension.instagram.comment.SavedComments;
import app.hushgram.extension.instagram.download.SaveControl;
import app.hushgram.extension.instagram.download.SaveFolder;
import app.hushgram.extension.instagram.download.SaveTree;
import app.hushgram.extension.instagram.download.SavedProfiles;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.StringSetting;
import app.hushgram.extension.shared.settings.preference.AbstractPreferenceFragment;
import app.hushgram.extension.shared.settings.preference.ClearLogBufferPreference;
import app.hushgram.extension.shared.settings.preference.ImmediateAction;

/**
 * The rows and dialogs every page is built from (headings, rows, save, clear and folder rows, the risk
 * notice) and the state they read: Settings Meta can see, the status lines, the lock's wait: a layer of
 * {@link HushgramPreferenceFragment}, which extends it through the layers below, so these members are still
 * the fragment's to every caller. Split from the fragment by topic; a member that a layer above uses sits
 * up there with it.
 */
@SuppressWarnings("deprecation")
abstract class SettingsRowBasics extends AbstractPreferenceFragment {
    /** The risk notice's key (Your account could get banned), which finds it on the screen. */
    static final String RISK_NOTICE_KEY = "hushgram_risk_notice";
    static final String SCREEN_KEY = "hushgram_settings_root";
    /** Keep the actual row objects, including their values and listeners, while filtering. */
    final Map<PreferenceCategory, List<Preference>> searchableRows = new LinkedHashMap<>();
    @Nullable Heading metaSection;
    @Nullable Row metaOff;
    /** Whether the page that shows is What's new's rather than Settings Meta can see. */
    boolean whatsNewShown;
    /** The orders the rows on that page had in their own categories, put back as they leave it. */
    private final Map<Preference, Integer> metaOrders = new HashMap<>();

    /** The page's dialogs that may still be on screen, which would outlive it. */
    final List<Dialog> shownDialogs = new ArrayList<>();
    final Set<Dialog> mutatingDialogs = new HashSet<>();
    static final Map<Preference, WeakReference<HushgramPreferenceFragment>> mutationOwners = new WeakHashMap<>();
    /** Choose a folder (#333) and Use Movies and Pictures, under Save folder. */
    @Nullable Row saveTree;
    @Nullable Row galleryFolders;
    /** The same pair for media saved from comments (#959), under Comment media folder. */
    @Nullable Row commentTree;
    @Nullable Row commentsWithSaves;
    /** The same pair for each kind of save from a chat (#1264), by its folder's setting, under those. */
    final Map<StringSetting, Row[]> chatTrees = new LinkedHashMap<>();
    @Nullable Row interruptedSaves;

    /**
     * [text] as search compares it: no accents or invisible marks, one case. Every row's title and
     * summary go through here on each keystroke and resume, so the pattern is compiled once and each
     * string worked out once: done afresh every time, typing a query held the main thread past an
     * ANR on the emulator.
     */
    static String searchText(CharSequence text) {
        if (text == null) return "";
        String key = text.toString();
        synchronized (SEARCH_TEXT) {
            String found = SEARCH_TEXT.get(key);
            if (found != null) return found;
        }
        String normalized = SEARCH_MARKS.matcher(Normalizer.normalize(key, Normalizer.Form.NFKD)
                .toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT)).replaceAll("");
        synchronized (SEARCH_TEXT) {
            SEARCH_TEXT.put(key, normalized);
        }
        return normalized;
    }

    private static final Pattern SEARCH_MARKS = Pattern.compile("\\p{M}+|\\p{Cf}+");
    /** searchText's answers, the least recently used dropped past a few thousand. */
    private static final Map<String, String> SEARCH_TEXT = new LinkedHashMap<String, String>(512, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > 4096;
        }
    };

    /** Whether Pause and diagnostics must stay open: HushGram is paused, the lock holds, or a save was interrupted. */
    boolean recoveryHeldOpen() {
        return HushgramPause.isPaused() || BaseSettings.PAUSED.savedValue() || SettingsLock.locked()
                || interruptedSaves != null;
    }

    @Nullable
    static HushgramPreferenceFragment mutationOwner(Preference row) {
        WeakReference<HushgramPreferenceFragment> reference = mutationOwners.get(row);
        return reference == null ? null : reference.get();
    }

    /** Read-only policy for the final worker transaction, after every provider stream closed. */
    static boolean asyncChangesAllowed() {
        return !SettingsLock.locked() && !MessagesLock.locked();
    }

    static String heldMessage() {
        return SettingsLock.locked() ? L10n.t("These settings are locked. Ask to unlock first.")
                : L10n.t("HushGram settings are locked");
    }

    /** What Lock these settings says in each of the lock's states. */
    static void showLockRow(Row row, SettingsLock.State state) {
        switch (state) {
            case LOCKED:
                row.setTitle(L10n.t("Ask to unlock"));
                SettingsLock.Unlock unlock = SettingsLock.unlock();
                if (unlock == SettingsLock.Unlock.PHONE_LOCK) {
                    row.setSummary(L10n.t("These settings are locked. Tap to unlock them with your fingerprint, face or phone lock."));
                } else if (unlock == SettingsLock.Unlock.PIN) {
                    row.setSummary(L10n.t("These settings are locked. Tap to unlock them with your PIN."));
                } else {
                    row.setSummary(L10n.f("These settings are locked. Tap to start the %1$s wait, then they open for 10 minutes.",
                            waitName(SettingsLock.hours())));
                }
                break;
            case WAITING:
                row.setTitle(L10n.t("Unlock asked"));
                row.setSummary(L10n.f("These settings open at %1$s, for 10 minutes. Tap to stop the wait.",
                        lockTime(row.getContext())));
                break;
            case OPEN:
                row.setTitle(L10n.t("Settings are open"));
                row.setSummary(L10n.f("They lock again at %1$s. Tap to lock them now or turn the lock off.",
                        lockTime(row.getContext())));
                break;
            default:
                row.setTitle(L10n.t("Lock these settings"));
                row.setSummary(L10n.t("Pick a wait from 1 to 72 hours, your phone lock or a HushGram PIN. Locked, "
                        + "nothing here changes until you unlock these settings."));
        }
        // Ask to unlock acts at once. Otherwise a tap opens a choice: the waits, or stopping one.
        row.actsAtOnce = state == SettingsLock.State.LOCKED;
    }

    /** A lock's wait in words: "1 hour", "6 hours". */
    static String waitName(int hours) {
        return L10n.quantity(hours, "%1$d hour", "%1$d hours", hours);
    }

    /**
     * When the wait or the open time ends, as the time of day, with the date too when that isn't
     * today.
     */
    static String lockTime(Context context) {
        long now = SettingsLock.clocks.wall();
        long at = now + SettingsLock.left();
        Locale locale = L10n.locale(context);
        Calendar today = Calendar.getInstance(locale);
        today.setTimeInMillis(now);
        Calendar then = Calendar.getInstance(locale);
        then.setTimeInMillis(at);
        boolean sameDay = today.get(Calendar.YEAR) == then.get(Calendar.YEAR)
                && today.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR);
        DateFormat format = sameDay ? DateFormat.getTimeInstance(DateFormat.SHORT, locale)
                : DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale);
        return L10n.isolate(format.format(new Date(at)));
    }

    /** Says why a change didn't happen while the settings are locked. */
    static void sayLocked() {
        Utils.showToastLong(L10n.t("These settings are locked. Ask to unlock first."));
    }

    /** What the folder rows say and allow now, for the picked folders or none. */
    void showSaveTree(boolean busy) {
        Row comment = commentTree;
        if (comment != null) {
            Context context = comment.getContext();
            comment.setEnabled(!busy);
            comment.setSummary(!SaveTree.picked(Settings.COMMENT_SAVE_TREE)
                    ? L10n.t("Pick any folder on your phone or SD card for the photos, GIFs and videos you save from "
                            + "comments. Your other saves stay where they are.")
                    : SaveTree.reachable(context, Settings.COMMENT_SAVE_TREE)
                    ? L10n.f("Photos, GIFs and videos you save from comments go to %1$s. Tap to pick another folder.",
                            L10n.isolate(SaveTree.label(context, SaveTree.saved(Settings.COMMENT_SAVE_TREE))))
                    : SaveTree.lostMessage(context, Settings.COMMENT_SAVE_TREE));
        }
        if (commentsWithSaves != null) commentsWithSaves.setEnabled(!busy && SaveTree.picked(Settings.COMMENT_SAVE_TREE));
        for (Map.Entry<StringSetting, Row[]> chat : chatTrees.entrySet()) {
            StringSetting place = chat.getKey();
            Row pick = chat.getValue()[0];
            if (pick != null) {
                Context context = pick.getContext();
                pick.setEnabled(!busy);
                if (!SaveTree.picked(place)) {
                    pick.setSummary(place == Settings.CHAT_PHOTO_SAVE_TREE
                            ? L10n.t("Pick any folder on your phone or SD card for the photos you save from chats. "
                                    + "Your other saves stay where they are.")
                            : place == Settings.CHAT_VIDEO_SAVE_TREE
                            ? L10n.t("Pick any folder on your phone or SD card for the videos you save from chats. "
                                    + "Your other saves stay where they are.")
                            : L10n.t("Pick any folder on your phone or SD card for the voice messages you save. "
                                    + "Your other saves stay where they are."));
                } else if (SaveTree.reachable(context, place)) {
                    String folder = L10n.isolate(SaveTree.label(context, SaveTree.saved(place)));
                    pick.setSummary(place == Settings.CHAT_PHOTO_SAVE_TREE
                            ? L10n.f("Photos you save from chats go to %1$s. Tap to pick another folder.", folder)
                            : place == Settings.CHAT_VIDEO_SAVE_TREE
                            ? L10n.f("Videos you save from chats go to %1$s. Tap to pick another folder.", folder)
                            : L10n.f("Voice messages you save go to %1$s. Tap to pick another folder.", folder));
                } else {
                    pick.setSummary(SaveTree.lostMessage(context, place));
                }
            }
            Row back = chat.getValue()[1];
            if (back != null) back.setEnabled(!busy && SaveTree.picked(place));
        }
        Row row = saveTree;
        if (row != null) {
            Context context = row.getContext();
            Uri picked = SaveTree.saved();
            row.setEnabled(!busy);
            if (!SaveTree.picked()) {
                row.setSummary(L10n.t("Saves go to Movies and Pictures. Pick any folder instead, a hidden one too, "
                        + "and every photo and video goes there."));
            } else if (SaveTree.reachable(context)) {
                row.setSummary(L10n.f("Photos and videos go to %1$s. Tap to pick another folder.",
                        L10n.isolate(SaveTree.label(context, picked))));
            } else {
                row.setSummary(SaveTree.lostMessage(context, Settings.SAVE_TREE));
            }
        }
        if (galleryFolders != null) galleryFolders.setEnabled(!busy && SaveTree.picked());
        Preference folder = findPreference(Settings.SAVE_FOLDER.key);
        if (folder instanceof FolderRow) ((FolderRow) folder).showWhere();
        Preference comments = findPreference(Settings.COMMENT_SAVE_FOLDER.key);
        if (comments instanceof FolderRow) ((FolderRow) comments).showWhere();
    }

    /**
     * Writes [bytes] to [uri] and reads the file back. A few document providers ignore "wt"'s
     * truncate, so a file that was longer before kept its old tail after the new settings and
     * wouldn't import, while the export said it worked. A tail like that is cut off through the
     * file's descriptor, and a file that still doesn't match throws. A provider that won't let the
     * file be read back is taken at its word, as before.
     */
    static void writeConfiguration(android.content.ContentResolver resolver, Uri uri, byte[] bytes) throws java.io.IOException {
        try (java.io.OutputStream output = resolver.openOutputStream(uri, "wt")) {
            if (output == null) throw new java.io.IOException();
            output.write(bytes);
        }
        if (!Boolean.FALSE.equals(holds(resolver, uri, bytes))) return;
        android.os.ParcelFileDescriptor file = resolver.openFileDescriptor(uri, "rw");
        if (file == null) throw new java.io.IOException();
        try (java.io.FileOutputStream output = new android.os.ParcelFileDescriptor.AutoCloseOutputStream(file)) {
            java.nio.channels.FileChannel channel = output.getChannel();
            channel.position(0);
            java.nio.ByteBuffer rest = java.nio.ByteBuffer.wrap(bytes);
            while (rest.hasRemaining()) channel.write(rest);
            channel.truncate(bytes.length);
        }
        if (!Boolean.TRUE.equals(holds(resolver, uri, bytes))) throw new java.io.IOException();
    }

    /** Whether [uri] reads back as exactly [bytes], or null when it can't be read back at all. */
    @Nullable
    private static Boolean holds(android.content.ContentResolver resolver, Uri uri, byte[] bytes) {
        // One byte past the length is enough to see a leftover tail.
        byte[] read = new byte[bytes.length + 1];
        int total = 0;
        try (java.io.InputStream input = resolver.openInputStream(uri)) {
            if (input == null) return null;
            for (int count; total < read.length && (count = input.read(read, total, read.length - total)) > 0; ) total += count;
        } catch (java.io.IOException | RuntimeException unreadable) {
            // A write-only grant, a provider with no reads, or a stream that throws: nothing to compare.
            return null;
        }
        return total == bytes.length && java.util.Arrays.equals(java.util.Arrays.copyOf(read, total), bytes);
    }

    /**
     * What an import or an Undo reports, before any restart note. Lock switches a HushGram PIN (or a
     * lock that came back) kept as they are get their own sentence: they're known settings, and
     * counting them as ones this version doesn't know hid why they didn't change. Skipped settings
     * are only mentioned when there are some, and saved profiles and comments a file added when it
     * added some.
     */
    static String configurationReceipt(boolean undo, ConfigurationBackup.Result result) {
        String message = undo ? result.skipped == 0 ? L10n.t("Settings restored.")
                : L10n.f("Restored %1$d settings. Kept %2$d newer choices.", result.applied, result.skipped)
                : result.skipped == 0 ? L10n.f("Imported %1$d settings.", result.applied)
                : L10n.f("Imported %1$d settings. Skipped %2$d that this version doesn't know.", result.applied, result.skipped);
        if (!undo && result.profiles > 0) message += " " + L10n.f("Saved profiles added: %d.", result.profiles);
        if (!undo && result.comments > 0) message += " " + L10n.f("Saved comments added: %d.", result.comments);
        // A setting the file doesn't name went back to its default (#1091), so say why it moved.
        if (!undo && result.reset > 0) message += " " + L10n.f("Put %1$d settings the file doesn't name back to their defaults.", result.reset);
        return result.held == 0 ? message
                : message + " " + L10n.t("Lock switches stay as they are until you change them here.");
    }

    /** Marks the search row's clear cross, so a repaint finds it. */
    static final String SEARCH_CLEAR = "hushgram-settings-search-clear";

    /** Keep ListView's stable row while its search input owns accessibility focus. */
    static final class SearchFocus extends View.AccessibilityDelegate implements View.OnAttachStateChangeListener {
        private final Preference preference;
        private final View row;
        private boolean held;

        SearchFocus(Preference preference, View row) { this.preference = preference; this.row = row; }

        static boolean canAct(Preference preference, View row, View host) {
            return host.isAttachedToWindow() && host.isShown() && RowSemantics.enabledViewTree(host)
                    && preference.isEnabled()
                    && RowSemantics.positionOf(preference, row, RowSemantics.listOf(row))
                    != AdapterView.INVALID_POSITION;
        }

        @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            if (!canAct(preference, row, host)) {
                info.setEnabled(false);
                info.setClickable(false);
                for (AccessibilityNodeInfo.AccessibilityAction action : new ArrayList<>(info.getActionList())) {
                    if (action.getId() != AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS) info.removeAction(action);
                }
            }
        }

        @Override public boolean performAccessibilityAction(View host, int action, Bundle arguments) {
            if (action == AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS) {
                boolean performed = super.performAccessibilityAction(host, action, arguments);
                // Android omits the cleared event when accessibility is disabled.
                hold(false);
                return performed;
            }
            return canAct(preference, row, host) && super.performAccessibilityAction(host, action, arguments);
        }

        @Override public void onInitializeAccessibilityEvent(View host, AccessibilityEvent event) {
            super.onInitializeAccessibilityEvent(host, event);
            if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED) hold(true);
            else if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED) hold(false);
        }

        private void hold(boolean value) {
            if (value == held) return;
            row.setHasTransientState(value);
            held = value;
        }

        @Override public void onViewAttachedToWindow(View view) { }
        @Override public void onViewDetachedFromWindow(View view) { hold(false); }
    }

    /**
     * Your account could get banned, at the top of the home page for good (Matt, 2026-12-03): Meta
     * can suspend an account on a modified Instagram, and the switches with a red "!" are ones Meta
     * can see. Plain text, and Got it at its end takes it off for good (Matt, 2026-12-03). The "!"
     * is {@link MetaSees}' red one.
     */
    static Preference riskNotice(Context context, Runnable gotIt, Runnable seeThem,
                                         java.util.function.BooleanSupplier offered) {
        RiskNotice notice = new RiskNotice(context, gotIt, seeThem, offered);
        notice.setPersistent(false);
        notice.setKey(RISK_NOTICE_KEY);
        notice.setSelectable(false);
        // A stand-in that sizes the icon's place. MetaSees paints the red "!" over it as it binds.
        notice.setIcon(SettingsIcons.icon(context, SettingsIcons.ABOUT, ScreenColors.current().heading));
        // In words anyone can follow, not only people who know what a modified app is (Matt, 2026-12-03).
        notice.setTitle(L10n.t("Your account could get banned"));
        notice.setSummary(shortRiskText());
        return notice;
    }

    /**
     * The notice's one sentence under its title, which already says the ban risk: what the red ! means
     * (the 2026-12-28 review, so the settings start higher on the page). The whole warning stays in the
     * dialog About opens.
     */
    static String shortRiskText() {
        return L10n.t("Meta can see the switches with a red !, so leave those off if you're worried.");
    }

    /** The risk notice's whole warning, in the dialog About opens with it. */
    static String riskText() {
        return L10n.t("Instagram doesn't allow changed versions of its app like this one, and it can "
                + "suspend or ban accounts that use them, sometimes for good. Switches with a red ! change what the "
                + "app tells Meta, the company behind Instagram, so Meta can see when they're on. Leave those off if "
                + "you're worried. If your account really matters to you, try HushGram on a spare account first.");
    }

    /** Whether any row the page builds is on What's new's list, so its row has something to open. */
    boolean anyWhatsNew() {
        for (List<Preference> rows : searchableRows.values()) {
            for (Preference row : rows) if (NewRowDots.onWhatsNew(row)) return true;
        }
        return false;
    }

    /** Whether any row the page builds is one {@link MetaSees} marks, so Settings Meta can see has something to list. */
    boolean anyMetaRow() {
        for (List<Preference> rows : searchableRows.values()) {
            for (Preference row : rows) if (MetaSees.marked(row)) return true;
        }
        return false;
    }

    /**
     * Takes the rows on Settings Meta can see back to their own categories at the orders they had
     * there, without the category's name under them. Before a search ranks them, which keeps the
     * order a row has as it starts.
     */
    void leaveMetaPage() {
        if (metaOrders.isEmpty()) return;
        for (Map.Entry<Preference, Integer> left : metaOrders.entrySet()) {
            Preference row = left.getKey();
            PreferenceGroup in = row.getParent();
            if (in != null) in.removePreference(row);
            row.setOrder(left.getValue());
            MetaSees.placeIn(row, null);
            // Its own category takes it back as filterSettings goes through the categories.
            if (in != null && in != metaSection) in.addPreference(row);
        }
        metaOrders.clear();
    }

    /**
     * Puts every marked row on Settings Meta can see, in the categories' order, each with the name of
     * the category it comes from. A row already in its place stays, so nothing binds again for it.
     */
    void fillMetaPage(Heading section) {
        Row off = metaOff;
        // Turn all of these off is Settings Meta can see's alone.
        if (off != null && whatsNewShown) {
            if (off.getParent() == section) section.removePreference(off);
        } else if (off != null && off.getParent() != section) section.addPreference(off);
        int at = 1;
        for (Map.Entry<PreferenceCategory, List<Preference>> category : searchableRows.entrySet()) {
            CharSequence where = category.getKey().getTitle();
            for (Preference row : category.getValue()) {
                if (whatsNewShown ? !NewRowDots.onWhatsNew(row) : !MetaSees.marked(row)) continue;
                if (!metaOrders.containsKey(row)) metaOrders.put(row, row.getOrder());
                MetaSees.placeIn(row, where);
                int order = at++;
                if (row.getParent() == section && row.getOrder() == order) continue;
                PreferenceGroup from = row.getParent();
                if (from != null) from.removePreference(row);
                row.setOrder(order);
                section.addPreference(row);
            }
        }
    }

    /**
     * The card's line under its title: this start's state, and the next start's when a change on
     * this screen makes it differ.
     */
    void showStatus(Preference card, Context context) {
        boolean pausedNext = HushgramPause.pausesNextStart(context);
        String status;
        if (!HushgramPause.isPaused()) {
            String version = L10n.f("Version %1$s for Instagram %2$s",
                    L10n.isolate(Utils.getPatchesReleaseVersion()), L10n.isolate(Utils.getAppVersionName()));
            status = pausedNext ? version + " " + L10n.t("HushGram pauses when Instagram restarts.") : version;
        } else if (pausedNext) {
            status = pausedSummary(HushgramPause.reason(), context.getPackageName())
                    + " " + L10n.t("Tap to turn it back on.");
        } else {
            status = L10n.t("HushGram turns back on when Instagram restarts.");
        }
        card.setSummary(status);
    }

    /**
     * Why this start runs paused, what a pause does and doesn't reach, and that nothing the reader
     * saved has changed.
     */
    static String pausedSummary(HushgramPause.Reason reason, String packageName) {
        String why;
        switch (reason) {
            case CRASH_LOOP:
                why = L10n.t("Instagram crashed or froze within a minute of starting three times in a row, so "
                        + "HushGram paused itself.");
                break;
            case MARKER_FILE:
                why = L10n.f("A file named %1$s in %2$s paused HushGram.",
                        L10n.isolate(HushgramPause.MARKER_FILE_NAME), L10n.isolate(markerFolder(packageName)));
                break;
            default:
                why = L10n.t("You paused HushGram.");
                break;
        }
        return why + " " + L10n.t("Every switch but Debug logging acts as if it were off, and what was set when you "
                + "patched stays in. Your settings stay as they are.");
    }

    /** Where the marker file goes, the way a file manager shows it. */
    static String markerFolder(String packageName) {
        return "Android/data/" + packageName + "/files";
    }

    /**
     * A section of the page; the icon its row on the list of categories, and its rows without one
     * of their own, lead with; and the line under its expandable heading, or null for a section
     * that never folds.
     */
    static PreferenceCategory category(PreferenceScreen screen, String title, String icon,
                                               @Nullable String intro) {
        Heading category = new Heading(screen.getContext());
        category.setTitle(title);
        category.icon = icon;
        category.intro = intro;
        screen.addPreference(category);
        return category;
    }

    static void setChecked(AlertDialog dialog, int position, boolean checked) {
        try {
            dialog.getListView().setItemChecked(position, checked);
        } catch (RuntimeException e) {
            // The dialog is gone; the list already holds the answer.
            Logger.printInfo(() -> "Locked chats: dialog closed before the row could change");
        }
    }

    /** How many of the newest saved accounts the settings row names. Its page has them all. */
    static final int SAVED_PROFILES_SHOWN = 3;

    /** Names the newest saved accounts on [row], read off the main thread. */
    static void readSavedProfiles(Preference row) {
        Context context = row.getContext();
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!Utils.runOnBackgroundThread(() -> {
            String summary = savedProfilesSummary(SavedProfiles.all(application));
            Utils.runOnMainThread(() -> row.setSummary(summary));
        })) {
            row.setSummary(savedProfilesSummary(SavedProfiles.all(application)));
        }
    }

    /** What the Saved profiles row says for [profiles], newest first. */
    static String savedProfilesSummary(List<SavedProfiles.Profile> profiles) {
        if (profiles.isEmpty()) {
            return L10n.t("Nothing saved yet. With Saved profiles on, tap Save profile in the menu on someone's "
                    + "profile and it shows up here.");
        }
        StringBuilder text = new StringBuilder();
        int shown = 0;
        for (SavedProfiles.Profile profile : profiles) {
            if (shown == SAVED_PROFILES_SHOWN) break;
            text.append('@').append(profile.username).append('\n');
            shown++;
        }
        text.append(L10n.f("Tap to see all %1$d, or search them.", profiles.size()));
        return text.toString().trim();
    }

    /** How many of the newest saved comments the settings row shows. Its page has them all. */
    static final int SAVED_COMMENTS_SHOWN = 3;

    /** How much of a saved comment's text the settings row shows. */
    static final int SAVED_COMMENT_PREVIEW = 60;

    /** Shows the newest saved comments on [row], read off the main thread. */
    static void readSavedComments(Preference row) {
        Context context = row.getContext();
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!Utils.runOnBackgroundThread(() -> {
            String summary = savedCommentsSummary(SavedComments.all(application));
            Utils.runOnMainThread(() -> row.setSummary(summary));
        })) {
            row.setSummary(savedCommentsSummary(SavedComments.all(application)));
        }
    }

    /** What the Your saved comments row says for [comments], newest first. */
    static String savedCommentsSummary(List<SavedComments.Saved> comments) {
        if (comments.isEmpty()) {
            return L10n.t("Nothing saved yet. With Save comments on, hold a comment and tap Save comment.");
        }
        StringBuilder text = new StringBuilder();
        int shown = 0;
        for (SavedComments.Saved saved : comments) {
            if (shown == SAVED_COMMENTS_SHOWN) break;
            String line = saved.text.replaceAll("\\s+", " ").trim();
            if (line.length() > SAVED_COMMENT_PREVIEW) {
                int end = Character.isHighSurrogate(line.charAt(SAVED_COMMENT_PREVIEW - 1))
                        ? SAVED_COMMENT_PREVIEW - 1 : SAVED_COMMENT_PREVIEW;
                line = line.substring(0, end).trim() + "…";
            }
            if (!saved.username.isEmpty()) text.append('@').append(saved.username).append(": ");
            text.append(line).append('\n');
            shown++;
        }
        text.append(L10n.f("Tap to see all %1$d, or search them.", comments.size()));
        return text.toString().trim();
    }

    /**
     * "Videos go to Movies/Instagram and photos to Pictures/Instagram." for the folder [leaf], or
     * "Photos and videos go to Pictures/Instagram." with One album for photos and videos on.
     */
    static String folderSummary(String leaf) {
        String photos = Environment.DIRECTORY_PICTURES + "/" + leaf;
        if (Settings.SAVE_ONE_ALBUM.savedValue()) {
            return L10n.f("Photos and videos go to %1$s.", L10n.isolate(photos));
        }
        String videos = Environment.DIRECTORY_MOVIES + "/" + leaf;
        return L10n.f("Videos go to %1$s and photos to %2$s.", L10n.isolate(videos), L10n.isolate(photos));
    }

    static Preference mark(Preference row, String icon) {
        row.setIcon(SettingsIcons.icon(row.getContext(), icon, ScreenColors.current().heading));
        return row;
    }

    static Preference info(Context context, String title, String summary) {
        Preference preference = new Row(context);
        preference.setTitle(title);
        preference.setSummary(summary);
        preference.setSelectable(false);
        preference.setPersistent(false);
        return preference;
    }

    /**
     * Shows a dialog over this page and remembers it, so it goes with the page. Nothing shows once
     * the view is gone or the activity is finishing. Answers the dialog, or null when none showed.
     */
    @Nullable
    AlertDialog show(AlertDialog.Builder builder) {
        return show(builder, true);
    }

    @Nullable
    AlertDialog show(AlertDialog.Builder builder, boolean mutating) {
        Activity activity = getActivity();
        if (getView() == null || activity == null || activity.isFinishing() || activity.isDestroyed()) return null;
        AlertDialog dialog = builder.show();
        ScreenColors.dialog(dialog);
        shownDialogs.add(dialog);
        if (mutating) mutatingDialogs.add(dialog);
        dialog.setOnDismissListener(shown -> {
            shownDialogs.remove(dialog);
            mutatingDialogs.remove(dialog);
        });
        return dialog;
    }

    /**
     * Lets a row's title and summary wrap to as many lines as they need. Android draws a row's
     * title on one line and cuts its summary at ten.
     *
     * <p>Every line starts at the row's start edge. In a right-to-left layout, English text is a
     * left-to-right paragraph, which the row's start gravity sets flush left inside a text block
     * that sits on the right, so a wrapped summary looked left-aligned beside one-line titles on
     * the right. Left to right, the start edge is the left, as before.
     */
    static void showAllText(View row) {
        TextView title = row.findViewById(android.R.id.title);
        if (title != null) {
            title.setSingleLine(false);
            title.setMaxLines(Integer.MAX_VALUE);
            title.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        TextView summary = row.findViewById(android.R.id.summary);
        if (summary != null) {
            summary.setMaxLines(Integer.MAX_VALUE);
            summary.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
    }

    /** A section title, which a screen reader announces as a heading. */
    static final class Heading extends PreferenceCategory {
        /** The section's icon, one of {@link SettingsIcons}'. */
        String icon = SettingsIcons.SETTINGS;
        /** One short sentence on what the section is for, shown under its expandable heading. */
        @Nullable String intro;
        private final int headingLayout;
        private final int buttonLayout;
        boolean collapsible;
        boolean expanded;
        /** Its tile in the grid shows the title alone, for the black look (#455). */
        boolean compact;
        /** Its group on the list of categories (#642), one of {@link CategoryGroups}', or -1 before it has one. */
        int group = -1;
        /** It heads its own page, where it draws as the page's {@link PageHero} (#970). */
        boolean hero;

        Heading(Context context) {
            super(context);
            headingLayout = getLayoutResource();
            buttonLayout = new Preference(context).getLayoutResource();
            setSelectable(false);
            setPersistent(false);
        }

        void showHero(boolean hero) {
            if (this.hero == hero) return;
            this.hero = hero;
            notifyChanged();
        }

        /**
         * The page's hero while it heads its own page. A row Android hands back from another kind
         * of row is never reused for the other: a hero isn't a heading's layout, nor the other way.
         */
        @Override
        public View getView(View convertView, android.view.ViewGroup parent) {
            boolean wasHero = convertView != null && PageHero.TAG.equals(convertView.getTag());
            if (!hero) return super.getView(wasHero ? null : convertView, parent);
            if (!wasHero) return PageHero.create(parent.getContext(), this);
            PageHero.bind(convertView, this);
            return convertView;
        }

        void display(boolean collapsible, boolean expanded, boolean compact) {
            if (this.collapsible == collapsible && this.expanded == expanded && this.compact == compact) return;
            this.collapsible = collapsible;
            this.expanded = expanded;
            this.compact = compact;
            setLayoutResource(collapsible ? buttonLayout : headingLayout);
            setSelectable(collapsible);
            // The black look's rows say what each category is for too (#642), only its tiles go without.
            setSummary(collapsible ? intro : null);
            notifyChanged();
        }

        @Override public boolean isEnabled() {
            // PreferenceCategory normally disables its heading, independently of its children.
            return collapsible && !super.shouldDisableDependents();
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            view.setAccessibilityHeading(true);
            showAllText(view);
            if (collapsible) {
                ScreenColors.row(view, this);
                view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
                // The list's rows go by their names alone (#970). The line on what each is for
                // stays its summary, which search reads and a screen reader hears.
                View summary = view.findViewById(android.R.id.summary);
                if (summary != null && !expanded) summary.setVisibility(View.GONE);
            } else {
                view.setAccessibilityDelegate(null);
                ScreenColors.heading(view);
            }
        }
    }

    /** A row of text, which a screen reader calls a button when a tap does something. */
    static class Row extends Preference implements ImmediateAction {
        /** Set on a row whose tap does what it says at once, which then goes without a chevron. */
        boolean actsAtOnce;

        /**
         * What the row is for, on the main page's rows under the categories (Report a problem, Export,
         * Import, Settings Meta can see). While it's the summary it goes behind the row's "?", so those
         * rows are their titles alone (the 2026-12-28 review: four to six lines each at the bottom of
         * the page). A line put there later, like an export's result, shows as before.
         */
        @Nullable CharSequence explained;

        Row(Context context) {
            super(context);
        }

        @Override
        public boolean actsOnTap() {
            return actsAtOnce;
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            // A row with a picture of what it picks gets its "?" for it, and one that only explains
            // itself gets one for that; any other is put back as Android drew it.
            CharSequence help = explained != null && TextUtils.equals(explained, getSummary()) ? explained : null;
            DescriptionInfo.bind(view, help, getKey());
            view.setAccessibilityDelegate(isSelectable() ? new RowSemantics(this, Button.class) : null);
            view.setAccessibilityLiveRegion(("hushgram_export_configuration".equals(getKey())
                    || "hushgram_settings_search_empty".equals(getKey()))
                    ? View.ACCESSIBILITY_LIVE_REGION_POLITE : View.ACCESSIBILITY_LIVE_REGION_NONE);
        }
    }

    /**
     * The risk notice's card: the red "!", its title and text, and Got it at its end under the text,
     * which takes the notice off for good (Matt, 2026-12-03). A class of its own, so the list never
     * hands its view, Got it and all, to another row.
     */
    static final class RiskNotice extends Row {
        static final String GOT_IT = "hushgram_risk_notice_got_it";
        /** See them, beside Got it: opens Settings Meta can see (#1094). */
        static final String SEE_THEM = "hushgram_risk_notice_see_them";
        private final Runnable gotIt;
        private final Runnable seeThem;
        private final java.util.function.BooleanSupplier offered;

        RiskNotice(Context context, Runnable gotIt, Runnable seeThem, java.util.function.BooleanSupplier offered) {
            super(context);
            this.gotIt = gotIt;
            this.seeThem = seeThem;
            this.offered = offered;
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            TextView summary = view.findViewById(android.R.id.summary);
            if (summary == null || !(summary.getParent() instanceof android.view.ViewGroup)) return;
            android.view.ViewGroup texts = (android.view.ViewGroup) summary.getParent();
            TextView button = texts.findViewWithTag(GOT_IT);
            if (button == null) {
                button = PageHero.link(view.getContext(), L10n.t("Got it"), GOT_IT);
                android.view.ViewGroup.LayoutParams place;
                if (texts instanceof RelativeLayout) {
                    // Under the text, at its end, where a dialog keeps its button.
                    RelativeLayout.LayoutParams under = new RelativeLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                    under.addRule(RelativeLayout.BELOW, android.R.id.summary);
                    under.addRule(RelativeLayout.ALIGN_PARENT_END);
                    place = under;
                } else {
                    LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                    under.gravity = android.view.Gravity.END;
                    place = under;
                }
                texts.addView(button, place);
            }
            PageHero.paintLink(button, ScreenColors.current());
            button.setOnClickListener(tapped -> gotIt.run());
            // See them, just before Got it, while the build has a switch for the page to list.
            TextView see = texts.findViewWithTag(SEE_THEM);
            if (see == null) {
                see = PageHero.link(view.getContext(), L10n.t("See them"), SEE_THEM);
                android.view.ViewGroup.LayoutParams place;
                if (texts instanceof RelativeLayout) {
                    if (button.getId() == View.NO_ID) button.setId(View.generateViewId());
                    RelativeLayout.LayoutParams beside = new RelativeLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                    beside.addRule(RelativeLayout.BELOW, android.R.id.summary);
                    beside.addRule(RelativeLayout.START_OF, button.getId());
                    place = beside;
                } else {
                    LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                    under.gravity = android.view.Gravity.END;
                    place = under;
                }
                texts.addView(see, texts.indexOfChild(button), place);
            }
            PageHero.paintLink(see, ScreenColors.current());
            see.setVisibility(offered.getAsBoolean() ? View.VISIBLE : View.GONE);
            see.setOnClickListener(tapped -> seeThem.run());
        }
    }

    /**
     * A running save: what it is, what it's doing, how far it has got, and a Cancel button. Its text
     * changes in place: a row rebuilt under a finger loses the tap on its button.
     */
    static final class SaveRow extends Preference {
        /** Before every setting of the section, oldest save first. */
        private static final int FIRST = Integer.MIN_VALUE / 2;

        final int id;
        private final String cancelDescription;
        private String status;
        @Nullable
        private View bound;

        SaveRow(Context context, SaveControl.Running save) {
            super(context);
            id = save.id;
            cancelDescription = SaveControl.cancelDescription(save);
            status = SaveControl.status(save);
            setKey("running_save_" + save.id);
            setPersistent(false);
            setSelectable(false);
            setOrder(FIRST + save.id);
            setTitle(SaveControl.title(save));
            mark(this, SettingsIcons.DOWNLOADS);
        }

        @Override
        public CharSequence getSummary() {
            return status;
        }

        void show(SaveControl.Running save) {
            String next = SaveControl.status(save);
            if (next.equals(status)) return;
            status = next;
            TextView summary = bound == null ? null : bound.findViewById(android.R.id.summary);
            if (summary != null) summary.setText(next);
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            bound = view;
            showAllText(view);
            ScreenColors.row(view, this);
            android.view.ViewGroup frame = view.findViewById(android.R.id.widget_frame);
            if (frame == null) return;
            frame.removeAllViews();
            Button cancel = new Button(getContext());
            cancel.setText(L10n.t("Cancel"));
            // Two saves can be listed at once, so the button says whose it is.
            cancel.setContentDescription(cancelDescription);
            cancel.setAllCaps(false);
            cancel.setTextSize(14);
            ScreenColors colors = ScreenColors.current();
            cancel.setTextColor(ScreenColors.dimmedWhenDisabled(colors.heading));
            ScreenColors.styleIconAction(cancel);
            int touch = Math.round(48 * view.getResources().getDisplayMetrics().density);
            cancel.setMinWidth(touch);
            cancel.setMinimumWidth(touch);
            cancel.setMinHeight(touch);
            cancel.setMinimumHeight(touch);
            cancel.setPadding(touch / 4, 0, touch / 4, 0);
            cancel.setOnClickListener(ignored -> {
                cancel.setEnabled(false);
                SaveControl.cancel(id);
            });
            frame.addView(cancel, new android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
            frame.setVisibility(View.VISIBLE);
        }
    }

    /**
     * An edit dialog shrinks to fit above the keyboard instead of going under it. Android's own
     * EditTextPreference only asks for the keyboard, so at a large font size a long message pushed
     * the dialog's Save and Cancel behind the keyboard, where nobody could reach them. The dialog's
     * keyboard state is kept; only how it adjusts changes.
     */
    static void fitAboveKeyboard(Dialog dialog) {
        Window window = dialog == null ? null : dialog.getWindow();
        if (window == null) return;
        int mode = window.getAttributes().softInputMode;
        window.setSoftInputMode((mode & ~WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    /** Compact edit forms keep the input first and let their help scroll above the actions. */
    static View editDialogBody(EditTextPreference preference) {
        Context context = preference.getContext();
        ScreenColors colors = ScreenColors.current();
        int pad = Math.round(20 * context.getResources().getDisplayMetrics().density);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(pad, pad / 2, pad, pad);
        EditText field = preference.getEditText();
        if (field.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) field.getParent()).removeView(field);
        }
        content.addView(field, new LinearLayout.LayoutParams(-1, -2));
        if (!TextUtils.isEmpty(preference.getDialogMessage())) {
            TextView help = new TextView(context);
            help.setId(android.R.id.message);
            help.setText(preference.getDialogMessage());
            help.setTextSize(14);
            help.setTextColor(colors.summary);
            help.setPadding(0, pad, 0, 0);
            content.addView(help, new LinearLayout.LayoutParams(-1, -2));
        }
        ScrollView scroll = new ScrollView(context);
        scroll.addView(content);
        return scroll;
    }

    /**
     * The save folder's row. Its summary follows its text, whoever sets it: the person, the shared
     * page syncing it from the setting, or an import.
     */
    static class FolderRow extends EditTextPreference {
        FolderRow(Context context) {
            super(context);
        }

        @Override protected View onCreateDialogView() { return editDialogBody(this); }

        @Override protected void onBindDialogView(View view) {
            // EditTextPreference's default binder would move the field out of our scroll body.
            getEditText().setText(getText());
        }

        @Override
        public void setText(String text) {
            super.setText(text);
            showWhere();
        }

        /** Where saves go: a folder that's picked and still there takes them all, and this name isn't used. */
        void showWhere() {
            setSummary(SaveTree.reachable(getContext())
                    ? L10n.t("Not used while you've picked a folder. Saves go there.")
                    : folderSummary(SaveFolder.sanitize(getText())));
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

    static final class ClearRow extends ClearLogBufferPreference {
        ClearRow(Context context) {
            super(context);
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }
    }

    /**
     * What a screen reader hears about a row a tap acts on. The list gives such a row its place and
     * a click action and no role, and the switch drawn in a switch row can't take focus, so on its
     * own a switch row said neither that it was a switch nor whether it was on.
     */
    static final class RowSemantics extends View.AccessibilityDelegate {
        private final Preference preference;
        private final Class<? extends View> role;

        RowSemantics(Preference preference, Class<? extends View> role) {
            this.preference = preference;
            this.role = role;
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            AbsListView list = listOf(host);
            int position = positionOf(preference, host, list);
            if (position != AdapterView.INVALID_POSITION) {
                list.onInitializeAccessibilityNodeInfoForItem(host, position, info);
            }
            info.setClassName(role.getName());
            // A Switch role reads its own label instead of aggregating descendant TextViews.
            CharSequence title = preference.getTitle(), summary = MetaSees.spoken(preference, preference.getSummary());
            info.setContentDescription(TextUtils.isEmpty(summary) ? title : TextUtils.isEmpty(title)
                    ? summary : TextUtils.concat(title, "\n", summary));
            if (preference instanceof TwoStatePreference) {
                info.setCheckable(true);
                info.setChecked(((TwoStatePreference) preference).isChecked());
            }
            boolean enabled = position != AdapterView.INVALID_POSITION
                    && enabledViewTree(host) && preference.isEnabled();
            boolean clickable = enabled && preference.isSelectable();
            info.setEnabled(enabled);
            info.setClickable(clickable);
            // AbsListView may have added a click for a disabled or no longer bound item.
            info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
            if (clickable) {
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
                if (preference instanceof Heading && ((Heading) preference).collapsible) {
                    boolean expanded = ((Heading) preference).expanded;
                    info.addAction(expanded ? AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE
                            : AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND);
                    CharSequence state = expanded ? L10n.t("Expanded") : L10n.t("Collapsed");
                    if (Build.VERSION.SDK_INT >= 30) info.setStateDescription(state);
                    else info.setContentDescription(TextUtils.concat(info.getContentDescription(), ", ", state));
                }
            }
        }

        @Override
        public void onInitializeAccessibilityEvent(View host, AccessibilityEvent event) {
            super.onInitializeAccessibilityEvent(host, event);
            event.setClassName(role.getName());
            if (preference instanceof TwoStatePreference) {
                event.setChecked(((TwoStatePreference) preference).isChecked());
            }
        }

        @Override
        public boolean performAccessibilityAction(View host, int action, Bundle arguments) {
            boolean categoryAction = preference instanceof Heading && ((Heading) preference).collapsible
                    && (action == AccessibilityNodeInfo.ACTION_EXPAND && !((Heading) preference).expanded
                    || action == AccessibilityNodeInfo.ACTION_COLLAPSE && ((Heading) preference).expanded);
            if (action == AccessibilityNodeInfo.ACTION_CLICK || categoryAction) {
                AbsListView list = listOf(host);
                int position = positionOf(preference, host, list);
                if (position == AdapterView.INVALID_POSITION || !enabledViewTree(host)
                        || !preference.isEnabled() || !preference.isSelectable()) return false;
                return list.performItemClick(host, position, list.getItemIdAtPosition(position));
            }
            return super.performAccessibilityAction(host, action, arguments);
        }

        /** A delayed service action must not target the replacement at this row's old position. */
        private static int positionOf(Preference preference, View host, @Nullable AbsListView list) {
            if (list == null || preference.getParent() == null
                    || !host.isAttachedToWindow() || !host.isShown()) {
                return AdapterView.INVALID_POSITION;
            }
            Preference root = preference;
            while (root.getParent() != null) root = root.getParent();
            if (!(root instanceof PreferenceScreen) || root.getPreferenceManager() == null
                    || root.getPreferenceManager().findPreference(SCREEN_KEY) != root
                    || ((PreferenceScreen) root).getRootAdapter() != list.getAdapter()) {
                return AdapterView.INVALID_POSITION;
            }
            int position = list.getPositionForView(host);
            return position >= 0 && position < list.getCount()
                    && list.getItemAtPosition(position) == preference
                    ? position : AdapterView.INVALID_POSITION;
        }

        private static boolean enabledViewTree(View host) {
            for (View view = host; view != null;
                    view = view.getParent() instanceof View ? (View) view.getParent() : null) {
                if (!view.isEnabled()) return false;
            }
            return true;
        }

        @Nullable
        private static AbsListView listOf(View row) {
            return row.getParent() instanceof AbsListView ? (AbsListView) row.getParent() : null;
        }
    }
}
