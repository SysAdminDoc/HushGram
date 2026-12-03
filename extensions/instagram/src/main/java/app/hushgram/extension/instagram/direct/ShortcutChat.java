/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.Nullable;

import java.util.List;

import app.hushgram.extension.instagram.misc.ProfileSaved;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * The shortcut chat (discussion #988): the one chat a tab's long press opens
 * ({@link app.hushgram.extension.instagram.settings.NavigationSettings}), picked from the chat's own long press menu
 * in the inbox.
 *
 * <p>The menu row is another of the rows Instagram builds into that menu and never offers, Edit pin, borrowed through
 * the hooks that bring Hide chat ({@link HiddenChatsMenu}). Nothing in the release app names it: the enum keeps it in
 * no field, and nothing calls the enum's values() or valueOf(). Should a later Instagram offer it all the same, the
 * row turns up twice in one menu, and from then on it's left to Instagram. It reads Shortcut, or ✓ Shortcut on the
 * chat that's set, where a tap clears it, and sits last in the menu. One chat at a time: setting another replaces it.
 *
 * <p>Only the chat's id and the id of the account it was picked on are kept, in a preferences file of their own that
 * never reaches the settings export or the diagnostic report, like {@link SeenChoices}. With another account in
 * front it's as if none were set. The log only says a chat was set or cleared.
 */
public final class ShortcutChat {
    /** The preferences file, in Instagram's own preferences folder. Only this class writes it. */
    static final String FILE = "hushgram_shortcut_chat";
    static final String OWNER = "owner";
    static final String THREAD = "thread";

    /** The menu row borrowed: Instagram builds it but nothing in the release app shows it. */
    static final String ROW = "EDIT_PIN";

    /** Instagram's screen for its own direct-thread links, the one its chat buttons open. */
    static final String THREAD_SCREEN = "com.instagram.urlhandlers.direct.DirectUrlHandlerActivity";
    static final String THREAD_LINK = "instagram://direct-thread?id=";
    /** Where the link's screen reads the link it was opened with. */
    static final String ORIGINAL_URL = "original_url";

    static final String OFFER = "shortcut chat row";
    static final String LAST = "shortcut chat row last";
    static final String LABEL = "shortcut chat label";
    static final String TAP = "shortcut chat tap";
    static final String OPEN = "shortcut chat open";
    static final String SET = "shortcut chat set";
    static final String CLEARED = "shortcut chat cleared";
    static final String OPENED = "shortcut chat opened";
    static final String NOT_OPENED = "shortcut chat not opened";
    static final String LEFT = "shortcut chat row left to Instagram";

    /** Instagram offered the borrowed row itself, so it's Instagram's from then on. */
    private static volatile boolean instagramOffers;

    private ShortcutChat() {
    }

    /**
     * Whether the menu offers the row: HushGram isn't paused, the Tab bar page that picks the tab is in this build,
     * and an account is in front to keep the chat for.
     */
    static boolean offered() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && tabBarInBuild() && ChatAccounts.active() != null;
    }

    /** The Tab bar page, where the tab is picked, comes with any of these patches. */
    public static boolean tabBarInBuild() {
        return PatchFamily.TAB_BAR_LAYOUT.inBuild() || PatchFamily.REELS_TAB.inBuild() || PatchFamily.GLASS_TAB_BAR.inBuild();
    }

    /**
     * Adds the row after the others as Instagram builds a chat's long press menu, once. Instagram adds more rows
     * after its builder (Add labels, Block, Delete, Mute), so {@link #moveLast} moves it to the end later.
     */
    static void offer(List<Object> rows, Object menu) {
        try {
            if (rows == null || !(menu instanceof Class) || instagramOffers || !offered()) return;
            HookStatus.invoked(FamilyNames.MESSAGES_LOCK);
            Object row = row((Class<?>) menu);
            if (row != null && !rows.contains(row)) rows.add(row);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.MESSAGES_LOCK, OFFER, t);
        }
    }

    /**
     * Called as Instagram hands a chat's menu its finished rows, after the last of its own is in: moves the row
     * {@link #offer} added to the end, so it sits last (#988). A list without the row, or holding it twice, is left
     * as it is. Never throws.
     */
    public static void moveLast(List<Object> rows) {
        try {
            if (rows == null || instagramOffers || !offered()) return;
            int at = -1;
            for (int index = 0; index < rows.size(); index++) {
                if (!isRow(rows.get(index))) continue;
                if (at >= 0) return;
                at = index;
            }
            if (at >= 0 && at < rows.size() - 1) rows.add(rows.remove(at));
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.MESSAGES_LOCK, LAST, t);
        }
    }

    /**
     * Labels the row for the chat [menuId] whose menu is open: Remove for the chat that's set, Set for any other. A
     * menu holding the row twice got it from Instagram too, and the row is Instagram's from then on.
     */
    static void label(List<Object> rows, String[] labels, @Nullable String menuId) {
        try {
            if (rows == null || labels == null || instagramOffers) return;
            int count = Math.min(rows.size(), labels.length);
            int seen = 0;
            for (Object row : rows) {
                if (isRow(row)) seen++;
            }
            if (seen == 0) return;
            if (seen > 1) {
                instagramOffers = true;
                HookStatus.counted(FamilyNames.MESSAGES_LOCK, LEFT);
                return;
            }
            // On a 720 px wide screen the menu cuts a row past about two letters wider than Add labels (#988).
            String label = menuId != null && menuId.equals(chosen(ChatAccounts.active()))
                    ? L10n.t("✓ Shortcut") : L10n.t("Shortcut");
            for (int at = 0; at < count; at++) {
                if (isRow(rows.get(at))) labels[at] = label;
            }
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.MESSAGES_LOCK, LABEL, t);
        }
    }

    /**
     * Called first when a row of the menu is tapped, with the row and the chat's key. True when it was the shortcut
     * chat's row and it's done here: the chat is set on the account in front, or cleared when it was the one set.
     */
    static boolean tap(Object chosen, Object key) {
        try {
            if (!isRow(chosen) || instagramOffers) return false;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.MESSAGES_LOCK, TAP, t);
            return false;
        }
        try {
            String id = key == null ? null : ChatAccounts.clean(HiddenChatsMenu.reader.id(key));
            String account = ChatAccounts.active();
            SharedPreferences store = store();
            if (id == null || account == null || store == null) {
                Utils.showToastShort(L10n.t("Couldn't save the chat."));
                return true;
            }
            if (id.equals(chosen(account))) {
                store.edit().clear().apply();
                Logger.printDebug(() -> "Shortcut chat: cleared");
                HookStatus.counted(FamilyNames.MESSAGES_LOCK, CLEARED);
                Utils.showToastShort(L10n.t("Shortcut chat removed"));
            } else {
                store.edit().putString(OWNER, account).putString(THREAD, id).apply();
                Logger.printDebug(() -> "Shortcut chat: set");
                HookStatus.counted(FamilyNames.MESSAGES_LOCK, SET);
                Utils.showToastShort(L10n.t("Shortcut chat set"));
            }
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.MESSAGES_LOCK, TAP, t);
            Utils.showToastShort(L10n.t("Couldn't save the chat."));
        }
        // Instagram's own Edit pin row has nothing to do in a release build.
        return true;
    }

    /** Whether a chat is set for the account in front. Never throws. */
    public static boolean isSet() {
        try {
            return chosen(ChatAccounts.active()) != null;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.MESSAGES_LOCK, OPEN, t);
            return false;
        }
    }

    /** The chat set on [account], or null when none is, or it was set on another account. */
    @Nullable
    static String chosen(@Nullable String account) {
        if (account == null) return null;
        SharedPreferences store = store();
        if (store == null) return null;
        String owner = store.getString(OWNER, null);
        String thread = ChatAccounts.clean(store.getString(THREAD, null));
        return account.equals(owner) ? thread : null;
    }

    /**
     * Opens the chat set for the account in front over [activity], through Instagram's own screen for its
     * direct-thread links, the one its chat buttons open, with the account's session in the bundle Instagram's router
     * would have given it. When it can't be opened (no chat set, no session, no such screen, or the start refused) a
     * short toast says so and nothing else happens. Never throws.
     */
    public static void open(Activity activity) {
        try {
            String thread = chosen(ChatAccounts.active());
            String token = activity == null ? null : ProfileSaved.sessionToken(activity);
            if (thread != null && token != null) {
                Intent intent = threadIntent(activity.getPackageName(), thread, token);
                // Intent.resolveActivity answers an explicit component without asking; the package manager checks it's there.
                if (activity.getPackageManager().resolveActivity(intent, 0) != null) {
                    activity.startActivity(intent);
                    HookStatus.counted(FamilyNames.MESSAGES_LOCK, OPENED);
                    return;
                }
            }
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.MESSAGES_LOCK, OPEN, t);
        }
        HookStatus.counted(FamilyNames.MESSAGES_LOCK, NOT_OPENED);
        Utils.showToastShort(L10n.t("Couldn't open the chat."));
    }

    /** What Instagram's router makes of a direct-thread link to [thread] for the account whose session is [token]. */
    static Intent threadIntent(String pkg, String thread, String token) {
        String link = THREAD_LINK + Uri.encode(thread);
        Bundle bundle = new Bundle();
        bundle.putString(ProfileSaved.SESSION_TOKEN, token);
        bundle.putString(ORIGINAL_URL, link);
        return new Intent(Intent.ACTION_VIEW, Uri.parse(link))
                .setClassName(pkg, THREAD_SCREEN)
                .putExtra(ProfileSaved.LINK_BUNDLE, bundle);
    }

    @Nullable
    private static SharedPreferences store() {
        Context context = Utils.getContext();
        return context == null ? null : context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** The borrowed constant among [menu]'s, or null when this build has none. */
    @Nullable
    static Object row(Class<?> menu) {
        Object[] constants = menu.getEnumConstants();
        if (constants == null) return null;
        for (Object constant : constants) {
            if (isRow(constant)) return constant;
        }
        return null;
    }

    static boolean isRow(Object row) {
        return row instanceof Enum && ROW.equals(((Enum<?>) row).name());
    }

    static void resetForTests() {
        instagramOffers = false;
        SharedPreferences store = store();
        if (store != null) store.edit().clear().commit();
    }
}
