/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import android.content.Context;

import androidx.annotation.Nullable;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import app.hushgram.extension.instagram.direct.ChatExport;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Export usernames (#1254, #826): saves the usernames your own Following list last loaded, in its
 * order, as a CSV file in Downloads. Only the accounts Instagram had already loaded for the list go
 * in, so nothing more is asked of it, and a list scrolled to the end gives everyone.
 *
 * <p>Instagram rebuilds a follow list's rows from every account it has loaded so far, and the patch
 * hands that list to {@link FollowingList#ordered}, which hands it on here ({@link #seen}). A copy of
 * the accounts is kept, not their names, so the rebuild costs no more than the copy. The names are
 * read when the settings row is tapped, which works after the list is closed.
 */
public final class FollowingExport {
    static final String SEEN = "following export seen";
    static final String SAVE = "following export";
    static final String MIME = "text/csv";

    /** The accounts your own Following list built its rows from last, in its order, or empty. */
    private static volatile List<Object> kept = Collections.emptyList();

    /** Writes the file: {@link ChatExport#save} outside tests. */
    interface Saver {
        boolean save(Context context, String name, String text);
    }

    static volatile Saver saver = (context, name, text) ->
            ChatExport.save(context, name, text, MIME, FamilyNames.FRIENDSHIP_STATUS, SAVE);

    /** The time a file is named for: the clock outside tests. */
    interface Clock {
        long now();
    }

    static volatile Clock clock = System::currentTimeMillis;

    /** Where the list's kind, whose it is and each account's username come from: the patch outside tests. */
    static volatile Unfollowers.Parts parts = Unfollowers.PATCHED;

    private FollowingExport() {
    }

    /** Keeps [users] when [list] is your own Following list. Never throws. */
    static void seen(Object users, Object list) {
        seen(users, list, parts);
    }

    /** Whether the accounts were kept. */
    static boolean seen(Object users, Object list, Unfollowers.Parts parts) {
        try {
            if (!(users instanceof List) || list == null) return false;
            Object binder = parts.binder(list);
            if (binder == null) return false;
            if (!FollowingList.ownFollowingList(parts.kind(binder), parts.owner(binder), parts.viewer(binder))) return false;
            kept = Collections.unmodifiableList(new ArrayList<>((List<?>) users));
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FRIENDSHIP_STATUS, SEEN, failure);
            return false;
        }
    }

    /** The usernames of the accounts kept, in the list's order, each once. Accounts with none are left out. */
    static List<String> usernames(Unfollowers.Parts parts) {
        Set<String> names = new LinkedHashSet<>();
        for (Object user : kept) {
            String name = user == null ? null : parts.username(user);
            if (name != null && !name.trim().isEmpty()) names.add(name.trim());
        }
        return new ArrayList<>(names);
    }

    /** One username a line under a "username" heading, each quoted when it holds what CSV marks. */
    static String csv(List<String> usernames) {
        StringBuilder text = new StringBuilder("username\n");
        for (String name : usernames) {
            boolean quoted = name.indexOf(',') >= 0 || name.indexOf('"') >= 0 || name.indexOf('\n') >= 0 || name.indexOf('\r') >= 0;
            text.append(quoted ? '"' + name.replace("\"", "\"\"") + '"' : name).append('\n');
        }
        return text.toString();
    }

    /** "HushGram following 2026-12-24 1405.csv". */
    static String fileName(long millis) {
        return "HushGram following " + new SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US).format(new Date(millis)) + ".csv";
    }

    /**
     * The settings row's tap: reads the usernames on the main thread, where Instagram keeps its
     * accounts, writes the file off it, and says how it went. Never throws.
     */
    public static void export(@Nullable Context context) {
        try {
            if (context == null) return;
            List<String> names = usernames(parts);
            if (names.isEmpty()) {
                Utils.showToastShort(L10n.t("Open your Following list first."));
                return;
            }
            Context app = context.getApplicationContext() == null ? context : context.getApplicationContext();
            String name = fileName(clock.now());
            String text = csv(names);
            boolean started = Utils.runOnBackgroundThread(() -> {
                boolean saved = false;
                try {
                    saved = saver.save(app, name, text);
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.FRIENDSHIP_STATUS, SAVE, failure);
                }
                boolean done = saved;
                Utils.runOnMainThread(() -> said(done, name, names.size()));
            });
            if (!started) said(false, name, 0);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FRIENDSHIP_STATUS, SAVE, failure);
        }
    }

    /**
     * How it went, in toasts that each fit two lines: how many were saved, where, the file's name,
     * and that only the accounts the list had loaded are in it (#1254).
     */
    private static void said(boolean saved, String name, int count) {
        if (!saved) {
            Utils.showToastShort(L10n.t("Couldn't save the usernames."));
            return;
        }
        Utils.showToastShort(L10n.quantity(count, "Saved %1$d username.", "Saved %1$d usernames.", count));
        Utils.showToastShort(ChatExport.appFolderOnly()
                ? L10n.t("Usernames saved in the app's Download folder.")
                : L10n.t("Usernames saved in Downloads/HushGram."));
        Utils.showToastShort(name);
        Utils.showToastShort(L10n.t("Scroll further to load more."));
    }

    /** Nothing kept, as a restart leaves it, for tests. */
    static void forget() {
        kept = Collections.emptyList();
    }
}
