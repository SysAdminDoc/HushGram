/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;

import androidx.annotation.Nullable;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import app.hushgram.extension.instagram.direct.InstagramChats;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Clear all on Instagram's Notifications page (#1291), on this phone alone. A clear keeps, for the account, the
 * time of the newest notification its list was last built with, and from then on the list builder leaves out every
 * row no newer than that, from the server's reply, the saved copy or a later page alike. A notification that comes
 * in after has a newer time and shows as usual. Nothing goes to Instagram: no row is deleted or marked read there,
 * and Instagram's own list and badge are left as they come.
 * <p>
 * Each account's line is the newest row time cleared, in the server's own units (seconds), kept in {@link #STORE}
 * under the account's id. The list builder hands its session in as it starts ({@link #building}), so the rows of
 * that pass are checked against that account's line ({@link #skipsClearedRow}). A pass whose last row was cleared
 * asks Instagram for no more pages ({@link #morePages}), as each older one is cleared too. The page hands itself in once its
 * view is made ({@link #pageShown}), which puts the button on it ({@link ClearAllButton}).
 */
public final class ClearedNotifications {
    /** The file each account's line is kept in: {@link #ACCOUNT} and the account's id, to the newest time cleared. */
    public static final String STORE = "hushgram_cleared_notifications";

    /** What's counted for each row left out, and named when anything here goes wrong. */
    static final String CLEARED = "cleared notifications";

    /** What's counted for each pass that ends on a cleared row and so asks for no more pages. */
    static final String NO_MORE_PAGES = "notification pages held back past cleared rows";

    /** What a key in {@link #STORE} starts with, before the account's id (empty when Instagram's id couldn't be read). */
    static final String ACCOUNT = "account_";

    /** The line an account has when nothing was cleared. Every real row time is above it. */
    static final double NONE = 0;

    /** The full name of the session class whose getSession() the page answers. Instagram keeps it. */
    private static final String USER_SESSION = "com.instagram.common.session.UserSession";

    private static final Object lock = new Object();

    /** The account whose list this thread is building, from the builder's first instruction. */
    private static final ThreadLocal<String> building = new ThreadLocal<>();

    /**
     * Whether the last row with a time this thread's pass checked was cleared. The rows come newest first, so
     * every page past it is older and cleared too.
     */
    private static final ThreadLocal<Boolean> endsCleared = new ThreadLocal<>();

    /** Whether the last pass that asked held Instagram back from more pages, so the log notes each change once. */
    private static volatile boolean heldPages;

    /** Each account's newest row time its list has been built with since Instagram started. */
    private static final Map<String, Double> newest = new HashMap<>();

    /** Each account's line, read from {@link #STORE} once. Null until then. */
    @Nullable
    private static Map<String, Double> lines;

    /** Each row class's one public method answering its time, and the classes that have none or several. */
    private static final Map<Class<?>, Method> times = new HashMap<>();
    private static final Set<Class<?>> timeless = new HashSet<>();

    /** How many times the list has been built with the switch on, so the page can tell a new one went through. */
    private static final AtomicInteger passes = new AtomicInteger();

    /** Run on the main thread after each pass while a clear's cover is up, so the cover can come off. */
    @Nullable
    static volatile Runnable afterPass;

    private ClearedNotifications() {
    }

    /**
     * Injected first in the notifications' list builder, with its session. Notes the session's account for the
     * rows of this pass. Does nothing with the switch off or paused. Never throws.
     */
    public static void building(Object session) {
        if (!on()) return;
        try {
            HookStatus.invoked(FamilyNames.PROFILE_SUGGESTIONS);
            buildingFor(account(session));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_SUGGESTIONS, CLEARED, failure);
        }
    }

    /** A pass of the list for [account] starts on this thread. */
    static void buildingFor(String account) {
        building.set(account);
        endsCleared.remove();
        passes.incrementAndGet();
        Runnable after = afterPass;
        if (after != null) Utils.runOnMainThread(after);
    }

    /**
     * Injected where the list builder tests each row's section, before the row is drawn. Answers true, so the
     * builder goes on to the next row, for a row whose time is no newer than its account's line, and false for a
     * newer one, a row without a time, with the switch off, paused or unready, or anything going wrong. Notes each
     * row's time either way, so a clear knows the newest one there. Never throws.
     */
    public static boolean skipsClearedRow(Object row) {
        if (row == null || !on()) return false;
        try {
            double time = time(row);
            if (!(time > NONE)) return false;
            String account = building.get();
            if (account == null) account = "";
            synchronized (lock) {
                Double seen = newest.get(account);
                if (seen == null || time > seen) newest.put(account, time);
                Context context = Utils.getContext();
                Double line = context == null ? null : lines(context).get(account);
                if (line == null || time > line) {
                    endsCleared.set(Boolean.FALSE);
                    return false;
                }
            }
            endsCleared.set(Boolean.TRUE);
            HookStatus.counted(FamilyNames.PROFILE_SUGGESTIONS, CLEARED);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_SUGGESTIONS, CLEARED, failure);
            return false;
        }
    }

    /**
     * Injected right where the list builder reads whether Instagram has more pages to load, after the rows, with
     * that answer (non-zero for yes). Answers no when the last row of this pass was cleared: every older page is
     * cleared too, and with more pages the builder puts the loading row at the end, whose spinner asks for the next
     * page and never stops on a list of cleared rows (#1291). The list then ends as Instagram ends a list with
     * nothing more to load. Answers Instagram's own value otherwise: a newer row last, the switch off or paused,
     * or anything going wrong. Never throws.
     */
    public static boolean morePages(int instagram) {
        boolean more = instagram != 0;
        if (!more || !on()) return more;
        try {
            boolean hold = Boolean.TRUE.equals(endsCleared.get());
            if (hold != heldPages) {
                heldPages = hold;
                Logger.printDebug(() -> hold
                        ? "Notifications: the rest of the list is cleared, so it asks Instagram for no more pages"
                        : "Notifications: a newer row ends the list, so it loads Instagram's next page as usual");
            }
            if (!hold) return true;
            HookStatus.counted(FamilyNames.PROFILE_SUGGESTIONS, NO_MORE_PAGES);
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_SUGGESTIONS, CLEARED, failure);
            return more;
        }
    }

    /**
     * Injected at the end of the Notifications page's onViewCreated, with the page and its view. Puts the Clear
     * all button over the page while the switch is on. Never throws.
     */
    public static void pageShown(Object page, Object view) {
        if (!(view instanceof View) || !on()) return;
        try {
            ClearAllButton.attach((View) view, account(session(page)));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_SUGGESTIONS, CLEARED, failure);
        }
    }

    /**
     * Clears [account]'s notifications up to the newest its list has been built with, or up to now when it hasn't
     * been built with the switch on yet. Answers the line it had before, for Undo ({@link #NONE} for none), or
     * null when nothing newer than its line is there to clear.
     */
    @Nullable
    static Double clear(Context context, String account) {
        synchronized (lock) {
            Double seen = newest.get(account);
            double mark = seen != null ? seen : System.currentTimeMillis() / 1000.0;
            Double before = lines(context).get(account);
            if (before != null && before >= mark) return null;
            keep(context, account, mark);
            return before == null ? NONE : before;
        }
    }

    /** Puts [account]'s line back to [before], what {@link #clear} answered. */
    static void undo(Context context, String account, double before) {
        synchronized (lock) {
            if (before > NONE) keep(context, account, before);
            else forget(context, account);
        }
    }

    /** Forgets [account]'s line, so everything cleared comes back. Answers whether there was one. */
    static boolean showCleared(Context context, String account) {
        synchronized (lock) {
            if (!lines(context).containsKey(account)) return false;
            forget(context, account);
            return true;
        }
    }

    /** [account]'s line, or null when nothing is cleared. */
    @Nullable
    static Double line(Context context, String account) {
        synchronized (lock) {
            return lines(context).get(account);
        }
    }

    /** How many passes of the list have gone through with the switch on. */
    static int passes() {
        return passes.get();
    }

    /** Whether the switch is on and HushGram isn't paused. */
    static boolean on() {
        return Utils.settingsReady() && Settings.CLEAR_NOTIFICATIONS.get();
    }

    /**
     * The row's time, from the one public method its class declares taking nothing and answering a double: the
     * time the server sent with it. NaN when its class has none, or more than one.
     */
    static double time(Object row) throws ReflectiveOperationException {
        Class<?> type = row.getClass();
        Method method;
        synchronized (times) {
            if (timeless.contains(type)) return Double.NaN;
            method = times.get(type);
            if (method == null) {
                for (Method candidate : type.getDeclaredMethods()) {
                    int modifiers = candidate.getModifiers();
                    if (candidate.getReturnType() != double.class || candidate.getParameterTypes().length != 0
                            || Modifier.isStatic(modifiers) || !Modifier.isPublic(modifiers)) continue;
                    if (method != null) {
                        method = null;
                        timeless.add(type);
                        return Double.NaN;
                    }
                    method = candidate;
                }
                if (method == null) {
                    timeless.add(type);
                    return Double.NaN;
                }
                // Instagram's row classes aren't public, so the call needs the check turned off.
                method.setAccessible(true);
                times.put(type, method);
            }
        }
        return (double) method.invoke(row);
    }

    /** The account a session is signed in to, or "" when it can't be read. */
    static String account(@Nullable Object session) {
        if (session == null) return "";
        try {
            String id = InstagramChats.accountId(session);
            return id == null ? "" : id;
        } catch (Throwable unread) {
            return "";
        }
    }

    /** The page's session, from its public getSession(), or null when it has none. */
    @Nullable
    static Object session(@Nullable Object page) {
        if (page == null) return null;
        Method any = null;
        for (Method method : page.getClass().getMethods()) {
            if (!method.getName().equals("getSession") || method.getParameterTypes().length != 0) continue;
            if (method.getReturnType().getName().equals(USER_SESSION)) {
                any = method;
                break;
            }
            if (any == null) any = method;
        }
        if (any == null) return null;
        try {
            // It's declared by a base class Instagram renames, which needn't be public.
            any.setAccessible(true);
            return any.invoke(page);
        } catch (Throwable unread) {
            return null;
        }
    }

    private static Map<String, Double> lines(Context context) {
        if (lines == null) {
            Map<String, Double> read = new HashMap<>();
            for (Map.Entry<String, ?> entry : store(context).getAll().entrySet()) {
                if (!entry.getKey().startsWith(ACCOUNT) || !(entry.getValue() instanceof String)) continue;
                try {
                    double line = Double.parseDouble((String) entry.getValue());
                    if (line > NONE) read.put(entry.getKey().substring(ACCOUNT.length()), line);
                } catch (NumberFormatException unreadable) {
                    // A line that isn't a number clears nothing.
                }
            }
            lines = read;
        }
        return lines;
    }

    private static void keep(Context context, String account, double line) {
        lines(context).put(account, line);
        store(context).edit().putString(ACCOUNT + account, Double.toString(line)).apply();
    }

    private static void forget(Context context, String account) {
        lines(context).remove(account);
        store(context).edit().remove(ACCOUNT + account).apply();
    }

    private static SharedPreferences store(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    /** Forgets what was read from the file and seen in the list, so a test starts clean. */
    static void forgetForTests() {
        synchronized (lock) {
            lines = null;
            newest.clear();
        }
        synchronized (times) {
            times.clear();
            timeless.clear();
        }
        building.remove();
        endsCleared.remove();
        heldPages = false;
        afterPass = null;
    }
}
