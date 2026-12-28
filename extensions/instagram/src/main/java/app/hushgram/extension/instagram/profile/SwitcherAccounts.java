/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import android.app.Activity;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Function;
import java.util.function.LongSupplier;

import app.hushgram.extension.instagram.direct.MessagesLock;
import app.hushgram.extension.instagram.direct.PinLock;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.stories.StoryPriority;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Hide accounts from the switcher (#1277).
 *
 * <p>The accounts on the list leave the places Instagram offers your other accounts: the switcher
 * that opens when you hold the Profile tab or tap your name on your profile, and the older account
 * picker. Instagram builds the switcher's accounts in one place, a list of UserAccountInfo and a map
 * of the same by account, and the patch hands each here ({@link #switcherList},
 * {@link #switcherMap}) before anything reads them. The picker hands over its signed-in users
 * ({@link #users}). Nothing is signed out or changed: a hidden account stays signed in.
 *
 * <p>Show hidden accounts, in HushGram settings, asks the HushGram PIN or the phone's lock and then
 * lets them back in for {@link #REVEAL_MS}. The account you're on always shows. Off, paused, or on
 * any failure, Instagram's own list goes through as it was.
 */
public final class SwitcherAccounts {
    static final String HOOK = "switcher accounts";

    /** What an account kept out of a switcher is counted under in the diagnostics. */
    static final String HIDDEN = "accounts kept out of a switcher";

    /** How long Show hidden accounts lets them back in. */
    static final long REVEAL_MS = 5 * 60_000L;

    private static final String INFO = "UserAccountInfo(";
    private static final String USER_TYPE = ", userType=";
    private static final String USERNAME = ", username=";
    /** How the switcher marks the account you're on. */
    private static final String CURRENT = "CURRENT";

    static volatile LongSupplier clock = SystemClock::elapsedRealtime;
    /** Until when, on {@link #clock}, Show hidden accounts lets them in; never to start. */
    private static volatile long revealedUntil = Long.MIN_VALUE;

    private SwitcherAccounts() { }

    /** The hook, at the return of the switcher's list of accounts: [accounts] without the hidden ones. */
    public static ArrayList<?> switcherList(ArrayList<?> accounts) {
        drop(accounts, SwitcherAccounts::infoName);
        return accounts;
    }

    /** The hook, at the return of the switcher's accounts by account: [accounts] without the hidden ones. */
    public static LinkedHashMap<?, ?> switcherMap(LinkedHashMap<?, ?> accounts) {
        drop(accounts == null ? null : accounts.values(), SwitcherAccounts::infoName);
        return accounts;
    }

    /** The hook, where the account picker keeps its signed-in users: takes the hidden ones out of [users]. */
    public static void users(List<?> users) {
        drop(users, SwitcherAccounts::username);
    }

    /** Takes the accounts on the list out of [accounts], each named by [name], while hiding is on. */
    static void drop(@Nullable Collection<?> accounts, Function<Object, String> name) {
        try {
            if (accounts == null || accounts.isEmpty()) return;
            List<String> hidden = hidden();
            if (hidden.isEmpty()) return;
            HookStatus.invoked(FamilyNames.SWITCHER_ACCOUNTS);
            int dropped = 0;
            for (Iterator<?> each = accounts.iterator(); each.hasNext(); ) {
                List<String> names = StoryPriority.accounts(name.apply(each.next()));
                if (names.isEmpty() || !hidden.contains(names.get(0))) continue;
                each.remove();
                dropped++;
                HookStatus.counted(FamilyNames.SWITCHER_ACCOUNTS, HIDDEN);
            }
            int gone = dropped;
            if (gone > 0) Logger.printDebug(() -> "Switcher accounts: kept " + gone + " out");
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SWITCHER_ACCOUNTS, HOOK, failure);
        }
    }

    /** The usernames to keep out right now: none while off, paused, not ready or shown for a while. */
    static List<String> hidden() {
        if (!Utils.settingsReady() || !Settings.HIDE_SWITCHER_ACCOUNTS.get() || revealed()) return Collections.emptyList();
        return StoryPriority.accounts(Settings.SWITCHER_HIDDEN_ACCOUNTS.get());
    }

    /** Whether Show hidden accounts let them in a little while ago. */
    static boolean revealed() {
        return clock.getAsLong() < revealedUntil;
    }

    /**
     * The username of a switcher entry, read from what it prints of itself, or null for the account
     * you're on and for anything else. The printout names each field, whatever Redex calls them.
     */
    @Nullable
    static String infoName(@Nullable Object info) {
        if (info == null) return null;
        String text = info.toString();
        if (text == null || !text.startsWith(INFO)) return null;
        if (CURRENT.equals(field(text, USER_TYPE))) return null;
        return field(text, USERNAME);
    }

    /** The value printed after [label] in [text], up to the next field, or null. */
    @Nullable
    private static String field(String text, String label) {
        int start = text.indexOf(label);
        if (start < 0) return null;
        start += label.length();
        int end = text.indexOf(", ", start);
        if (end < 0) end = text.lastIndexOf(')');
        return end < start ? null : text.substring(start, end);
    }

    /** Filled by the patch: the username of a signed-in User model, or null. */
    static String username(Object user) {
        return null;
    }

    /**
     * Show hidden accounts: asks as {@link #askThen} does, then lets the hidden accounts into the
     * switcher for {@link #REVEAL_MS}.
     */
    public static void reveal(@Nullable Activity activity) {
        if (activity == null) return;
        askThen(activity, () -> {
            revealedUntil = clock.getAsLong() + REVEAL_MS;
            Utils.showToastLong(L10n.t("Hidden accounts show for 5 minutes."));
        });
    }

    /**
     * Runs [then] once the HushGram PIN says yes while Unlock with says PIN, else the phone's lock,
     * else a PIN that's set. The list of hidden accounts asks this before it opens, since it names
     * them. With neither a screen lock nor a PIN nothing can ask, so [then] runs and a toast says so.
     * A failure asking runs nothing.
     */
    public static void askThen(Activity activity, Runnable then) {
        try {
            if (PinLock.protects()) {
                PinLock.ask(activity, then, () -> { });
                return;
            }
            if (MessagesLock.askForHiddenAccounts(activity, then, () -> { })) return;
            if (PinLock.isSet()) {
                PinLock.ask(activity, then, () -> { });
                return;
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SWITCHER_ACCOUNTS, HOOK, failure);
            return;
        }
        Utils.showToastLong(L10n.t("No screen lock or PIN to ask first."));
        then.run();
    }

    /** Hides them again at once and puts the real clock back, for tests. */
    static void resetForTests() {
        revealedUntil = Long.MIN_VALUE;
        clock = SystemClock::elapsedRealtime;
    }
}
