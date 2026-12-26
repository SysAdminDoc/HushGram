/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.Setting;

/**
 * Settings per account (#1199). With {@link Settings#SETTINGS_PER_ACCOUNT} on, each Instagram account
 * keeps its own HushGram settings: when another account comes to the front, the settings as they are
 * now are kept as the copy of the account you left, and the new account's copy is put back. An
 * account seen for the first time has no copy yet and keeps the settings as they are, which is how
 * its copy starts. The locks, Pause, Debug, fonts and pictures are left out of every copy
 * ({@link ConfigurationBackup#accountCopy}), so they stay the same on every account, and so do saved
 * profiles. An import's Undo puts back the settings on the account the file went onto, whichever
 * account is in front when it's tapped.
 *
 * <p>The account in front is the one {@code direct/ChatAccounts} reads off each screen as it comes up,
 * which Lock your messages brings to the build, so the switch shows only with that patch in. The
 * copies sit in a file of HushGram's own ({@link #FILE}), keyed by Instagram's account id, along with
 * the account whose settings are the ones in use. A settings file never carries them, and they never
 * go in the diagnostic report. Nothing changes while HushGram is paused.
 *
 * <p>A copy that changes a setting Instagram reads only as it starts leaves the restart owed, so the
 * settings page offers Restart now, and a toast says to restart. Main thread.
 */
public final class AccountSettings {
    static final String FILE = "hushgram_account_settings";
    /** The account whose settings are the ones in use now. */
    static final String LIVE = "live";
    /** Before an account id: that account's copy, as {@link ConfigurationBackup#accountCopy} wrote it. */
    static final String COPY = "copy.";

    /** The account in use, as read from the file, or null for none. Read once a process. */
    @Nullable private static String live;
    private static boolean read;

    private AccountSettings() {
    }

    /** [account] is in front now, or no account is known when it's null. Never throws. */
    public static void inFront(@Nullable String account) {
        try {
            if (!Settings.SETTINGS_PER_ACCOUNT.savedValue()) {
                // Off: whoever comes first after it's turned on again starts from the settings as they are then.
                if (live() != null) remember(null);
                return;
            }
            if (account == null || Setting.isPaused()) return;
            String was = live();
            if (account.equals(was)) return;
            if (was == null) {
                remember(account);
                return;
            }
            swap(was, account);
        } catch (Throwable failure) {
            Logger.printException(() -> "Settings per account couldn't change the settings", failure);
        }
    }

    /**
     * Settings per account was just flipped [on]. On, the account in front owns the settings as they
     * are, and off, none does.
     */
    static void flipped(boolean on, @Nullable String inFront) {
        try {
            remember(on ? inFront : null);
        } catch (RuntimeException failure) {
            Logger.printException(() -> "Settings per account couldn't note the account", failure);
        }
    }

    /**
     * Keeps the settings as [left]'s copy, then puts [came]'s copy back when it has one. When either
     * can't be saved the settings stay [left]'s, and the next screen that comes up tries again.
     */
    private static void swap(String left, String came) throws java.io.IOException {
        SharedPreferences store = store();
        if (store == null) return;
        ConfigurationBackup.Result result = null;
        // In one step for an import's Undo, which goes with the account the file went onto and runs off the main thread.
        synchronized (ConfigurationBackup.class) {
            String copy = store.getString(COPY + came, null);
            if (!keepCopy(left, new String(ConfigurationBackup.accountCopy(), StandardCharsets.UTF_8))) return;
            ConfigurationBackup.accountLeft(left);
            if (copy != null) {
                try {
                    result = ConfigurationBackup.applyAccountCopy(copy.getBytes(StandardCharsets.UTF_8));
                } catch (Setting.BatchFailed failure) {
                    // The settings stay [left]'s.
                    ConfigurationBackup.accountCame(left);
                    throw failure;
                } catch (java.io.IOException unreadable) {
                    // A copy this build can't read: the account starts again from the settings as they are.
                    store.edit().remove(COPY + came).apply();
                }
            }
            remember(came);
            ConfigurationBackup.accountCame(came);
        }
        if (result == null || result.before.isEmpty()) return;
        Utils.showToastLong(result.restart ? L10n.t("Restart to use this account's settings.")
                : L10n.t("Switched to this account's settings."));
    }

    /** [account]'s copy, as {@link ConfigurationBackup#accountCopy} wrote it, or null when it has none. */
    @Nullable
    static String copyOf(String account) {
        SharedPreferences store = store();
        return store == null ? null : store.getString(COPY + account, null);
    }

    /** Saves [copy] as [account]'s. False, with its copy as it was, when it can't be saved. */
    static boolean keepCopy(String account, String copy) {
        SharedPreferences store = store();
        if (store == null) return false;
        String before = store.getString(COPY + account, null);
        if (store.edit().putString(COPY + account, copy).commit()) return true;
        // A commit that fails still changes what the file answers in this process: put it back.
        SharedPreferences.Editor undo = store.edit();
        if (before == null) undo.remove(COPY + account);
        else undo.putString(COPY + account, before);
        undo.apply();
        return false;
    }

    @Nullable
    private static String live() {
        if (!read) {
            SharedPreferences store = store();
            live = store == null ? null : store.getString(LIVE, null);
            read = true;
        }
        return live;
    }

    private static void remember(@Nullable String account) {
        live = account;
        read = true;
        SharedPreferences store = store();
        if (store == null) return;
        SharedPreferences.Editor editor = store.edit();
        if (account == null) editor.remove(LIVE);
        else editor.putString(LIVE, account);
        editor.apply();
    }

    @Nullable
    private static SharedPreferences store() {
        Context context = Utils.getContext();
        return context == null ? null : context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Back to how a fresh start finds it, with the file emptied. */
    static void resetForTests() {
        live = null;
        read = false;
        SharedPreferences store = store();
        if (store != null) store.edit().clear().commit();
    }
}
