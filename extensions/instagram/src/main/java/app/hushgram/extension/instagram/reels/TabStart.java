/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Window;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Opens Instagram on the tab the Start tab choice names, when the person started it from its icon.
 *
 * <p>A start is the first activity created while none of Instagram's is alive. That's the first one
 * in the process, and also the one after the person swiped Instagram away from recents, since its
 * keep-alive service keeps the process running then (#55). Coming back to an Instagram that's still
 * open creates no activity and is left alone. An activity recreated in place of the last one carries
 * on that one's start: a rotation or a theme change, and the splash screen some phones show while
 * Instagram gets ready, which recreates itself as the activity it stood in for (#929).
 *
 * <p>Two things are needed, and both fail to Instagram's own start. The start's activity has to have
 * come from the launcher: the MAIN action, the LAUNCHER category, no link, and no saved state to
 * restore. Many launchers add extras of their own to the icon's start, and those still count as the
 * icon (#929). A notification, a link or a shortcut start its activity with something else (a link,
 * another action, or an extra Instagram routes by), so they open what they were meant for. And the
 * first tab Instagram is asked to open has to be a landing tab (Home, or Reels for accounts that open
 * on Reels). That answer is swapped for the chosen tab, once per start, and only while it's still
 * starting: until a moment after its first activity has resumed. A tap on Home or Reels after that is
 * the person's own and is never redirected.
 *
 * <p>Instagram asks for that first tab before the start has built its tab list, and on 454 the
 * pager opens straight on that answer with no switch after it (#534). So a choice that's sure to
 * be on the bar answers it, and when some build follows it with a switch once the list is built,
 * that switch gets the same answer. A choice that isn't sure waits for the list.
 *
 * <p>The chosen tab has to be on the bar. A hidden tab, or one Instagram left off the account's
 * bar (Messages is on some, Activity only with Show the Activity tab), opens Home.
 *
 * <p>Home leaves the start to Instagram, which reopens on Reels after a session that ended there.
 * Always Home swaps that Reels landing for Home and touches nothing else. For Always Home a start
 * also counts when Android ended the process in the background but kept its task, which some
 * phones do all the time (#929): the icon or recents then bring the task's activity back with its
 * saved state as the first activity of a new process, whatever first opened the task. Instagram
 * puts the tab it saved back over any answer to its first ask, and where its tabs swipe it pages
 * straight there with no ask at all. So when the saved state was on Reels, or Instagram asks for
 * Reels while it restores, the tab host is switched to Home once that activity has resumed, the way
 * the Search button on Home's header switches it. A link or a notification that brings the task
 * back opens what it's for, and a restore saved on another tab stays there.
 */
public final class TabStart {
    /** The names of the tabs Instagram lands on when nothing asks for another. */
    private static final Set<String> LANDING = new HashSet<>(Arrays.asList("FEED", "FEED_SWITCHER", "CLIPS"));

    /** The tabs every account's bar has unless a hide switch takes them off, so a choice of one needs no list. */
    private static final Set<String> ALWAYS_ON_THE_BAR = new HashSet<>(Arrays.asList("SEARCH", "CLIPS", "PROFILE"));

    /**
     * Extra keys Instagram 457 reads off a start to open something, matched whole: the tab a cold
     * start asks for, the entrance module an app reset names, a Direct thread, a story's media, a
     * push's routing, and a log-in. A launcher's own extras are none of these (#929).
     */
    private static final Set<String> OPENING_KEYS = new HashSet<>(Arrays.asList(
            "is_cold_start_reel_tab", "is_cold_start_feed", "INSTAGRAM_MAIN_ACTIVITY_INTENT_ENTRANCE_MODULE_EXTRA_FIELD",
            "thread_id", "media_id", "push", "push_id", "push_category", "entry_point_push", "landing_path", "fnc",
            "recipient_id", "sender_id", "LOGIN_EVENT", "FORCE_LOGOUT_LOGIN_EVENT"));

    /**
     * How the other extra keys that open something start: Instagram 457's account switch, link,
     * story, Direct and profile share routing, any key in Instagram's own namespace, Android's
     * shortcut keys and HushGram's own.
     */
    private static final String[] OPENING_KEY_PREFIXES = {
            "MainActivityAccountHelper.", "InstagramUrlLaunchConstants.", "StoryHandlerActivity.", "DirectInbox.",
            "DirectThreadFragment.", "DirectFragment.", "EXTRA_PROFILE_SHARE_", "com.instagram.",
            "android.intent.extra.shortcut.", "app.hushgram."};

    /** How long after the first activity resumes a landing can still be swapped, in milliseconds. */
    static final long STARTUP_MS = 1500;

    /** Where Instagram's main activity saves the open tab, on builds whose tabs swipe sideways. */
    private static final String SAVED_TAB = "InstagramMainActivity.selected_tab";

    /** Where Instagram's tab host saves the tabs it went through, the open one last. */
    private static final String SAVED_TABS = "NavigationController.BUNDLE_KEY_BACK_STACK";

    private static final int UNKNOWN = 0;
    private static final int LAUNCHER = 1;
    private static final int OTHER = 2;
    /** An activity brought back with its saved state, as the first activity in a new process. */
    private static final int RESTORED = 3;
    /** An activity rebuilt from its saved state in the same process, with nothing recreating it in place. */
    private static final int REBUILT = 4;

    /** A start with nothing left to do about Home after a restore: done, not owed, or not a restore. */
    private static final int HOME_SETTLED = 0;
    /** A restore that may still owe Home. */
    private static final int HOME_OPEN = 1;
    /** A restore whose switch to Home is posted and hasn't run yet. */
    private static final int HOME_POSTED = 2;

    /** How the last start's activity was started. Decided by that activity. */
    private static volatile int firstStart = UNKNOWN;

    /** Instagram's activities created and not yet destroyed. Only the main thread touches it. */
    private static int alive;

    /** Instagram's activities created in this process, destroyed or not. Only the main thread touches it. */
    private static int createdInProcess;

    /**
     * When the last of Instagram's activities alive went to be recreated in place, by the
     * elapsed-realtime clock, or -1. The activity created next carries on its start. Only the main
     * thread touches it.
     */
    private static long recreatingSince = -1;

    /** The names of the tabs on the bar, as the tab list hook last answered. Null until a list is built. */
    @Nullable
    private static volatile Set<String> onTheBar;

    /** Whether the tab list hook has answered since the last start, so the bar is that start's own. */
    private static volatile boolean listSinceStart;

    /** Instagram's tab enum, from the last list the tab list hook answered with. Null until a list is built. */
    @Nullable
    private static volatile Class<?> tabEnum;

    /** Whether the start's one landing swap has been decided. */
    private static volatile boolean decided;

    /**
     * Whether the start's landing was answered before its tab list, which leaves the decision open
     * for the first landing asked once the list is built, so a switch that follows gets the same tab.
     */
    private static volatile boolean answeredEarly;

    /** Whether Instagram has asked for a tab since the last start. */
    private static volatile boolean askedSinceStart;

    /** When the start's first activity resumed, by the elapsed-realtime clock, or -1 before it has. */
    private static volatile long resumedAt = -1;

    /** Where a restored start stands on Home. See {@link #homeAfterRestore}. */
    private static volatile int restoreHome = HOME_SETTLED;

    /** Counts the switches to Home posted and the starts, so a switch posted for an activity that has gone never runs. */
    private static volatile int homePosts;

    /** The tab a restored start's saved state had open, as Instagram names it, or null when it names none. */
    @Nullable
    private static volatile String savedTab;

    /** The Reels tab Instagram asked for while a restored start was starting, or null. */
    @Nullable
    private static volatile Enum<?> restoreAskedReels;

    /** The start's activity once it has resumed, for Home owed after that. Only the main thread touches it. */
    @Nullable
    private static WeakReference<Activity> resumedActivity;

    private TabStart() {
    }

    /**
     * Called as the application starts. Does nothing in a build without the Reels tab patch or
     * while HushGram is paused for this start, when Instagram picks its own tab and the Messages tab
     * stays as Instagram made it (#991), and watches activities come and go otherwise, because the
     * choice is only read later.
     */
    public static void install(Context context) {
        installWith(context, SettingsStatus.reelsTab());
    }

    /** As {@link #install(Context)}, with [built] saying whether the Reels tab patch is in the build. */
    static void installWith(Context context, boolean built) {
        try {
            if (!(context instanceof Application) || !built || !Utils.isMainProcess()) return;
            if (Utils.settingsReady() && HushgramPause.isPaused()) return;
            Application application = (Application) context;
            application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override public void onActivityCreated(Activity activity, Bundle state) {
                    try {
                        Logger.printDebug(() -> "Tab start: " + activity.getClass().getSimpleName() + " created, "
                                + alive + " alive before it");
                        activityCreated(activity.getIntent(), state);
                    } catch (Throwable failure) {
                        HookStatus.threw(FamilyNames.REELS_TAB, "start", failure);
                    }
                }
                @Override public void onActivityStarted(Activity activity) { }
                @Override public void onActivityResumed(Activity activity) {
                    noteResumed();
                    MessagesTab.apply(activity);
                    activityResumed(activity);
                }
                @Override public void onActivityPaused(Activity activity) { }
                @Override public void onActivityStopped(Activity activity) { }
                @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
                @Override public void onActivityDestroyed(Activity activity) {
                    activityDestroyed(activity.isChangingConfigurations());
                }
            });
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REELS_TAB, "start", failure);
        }
    }

    /**
     * Counts an activity in. When none was alive it's a new start, or the one recreated in place of
     * the last carrying on that one's.
     */
    static void activityCreated(@Nullable Intent intent, @Nullable Bundle savedState) {
        createdInProcess++;
        if (alive++ > 0) return;
        long since = recreatingSince;
        recreatingSince = -1;
        if (since >= 0 && SystemClock.elapsedRealtime() - since <= STARTUP_MS) {
            carryOn();
        } else {
            noteStart(intent, savedState);
        }
    }

    /** Counts an activity out. [recreating] is whether it goes to be recreated in place. */
    static void activityDestroyed(boolean recreating) {
        if (alive > 0) alive--;
        if (alive == 0) recreatingSince = recreating ? SystemClock.elapsedRealtime() : -1;
    }

    /**
     * Carries the start on into the activity recreated in place of the last one. Its startup starts
     * over when nothing has asked for a tab yet, since the splash screen some phones show can resume
     * well before the activity it stands in for asks, and Home owed to a restore is opened on the new
     * activity once it resumes.
     */
    private static void carryOn() {
        HookStatus.counted(FamilyNames.REELS_TAB, "Recreated in the same process");
        Logger.printDebug(() -> "Tab start: recreated in the same process, carrying on the start");
        if (!askedSinceStart) resumedAt = -1;
        resumedActivity = null;
        homePosts++;
        if (restoreHome == HOME_POSTED) restoreHome = HOME_OPEN;
    }

    /** Records how a start's activity was started, which opens a new landing decision. */
    static void noteStart(@Nullable Intent intent, @Nullable Bundle savedState) {
        String saved = null;
        if (fromLauncher(intent, savedState)) {
            firstStart = LAUNCHER;
        } else if (savedState != null && createdInProcess <= 1) {
            firstStart = RESTORED;
            saved = savedTabOf(savedState);
        } else {
            firstStart = savedState != null ? REBUILT : OTHER;
        }
        int path = firstStart;
        String how = path == LAUNCHER ? "Started from the icon"
                : path == RESTORED ? "Restored in a new process"
                : path == REBUILT ? "Rebuilt in the same process" : "Started another way";
        HookStatus.counted(FamilyNames.REELS_TAB, how);
        String open = saved;
        Logger.printDebug(() -> "Tab start: " + how
                + (path == RESTORED ? ", saved on " + (open == null ? "no tab" : open) : "") + extrasNote(intent));
        decided = false;
        answeredEarly = false;
        askedSinceStart = false;
        resumedAt = -1;
        listSinceStart = false;
        resumedActivity = null;
        savedTab = saved;
        restoreAskedReels = null;
        restoreHome = path == RESTORED ? HOME_OPEN : HOME_SETTLED;
        homePosts++;
    }

    /** The tab [state], a restored activity's saved state, had open, as Instagram names it, or null when it names none. */
    @Nullable
    static String savedTabOf(Bundle state) {
        try {
            String open = state.getString(SAVED_TAB);
            if (open != null && !open.isEmpty()) return open;
            List<String> went = state.getStringArrayList(SAVED_TABS);
            if (went != null && !went.isEmpty()) return went.get(went.size() - 1);
        } catch (Throwable unreadable) {
            HookStatus.threw(FamilyNames.REELS_TAB, "saved tab", unreadable);
        }
        return null;
    }

    /** Keeps [activity] as the start's resumed one, and opens Home on it when a restore may still owe Home. */
    static void activityResumed(Activity activity) {
        try {
            if (resumedActivity == null) resumedActivity = new WeakReference<>(activity);
            if (restoreHome == HOME_OPEN) homeAfterRestore(activity);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REELS_TAB, "home after a restore", failure);
        }
    }

    /**
     * Switches [activity]'s tab host to Home when the restore owes it: Always Home is chosen, and the
     * saved state was on Reels or Instagram asked for Reels while it restored. The switch waits for
     * the work queued on the main thread, so Instagram has finished putting its tab back. A restore
     * saved on another tab stays there. One whose saved state names no tab waits for Instagram to ask
     * for one, until its startup is over.
     */
    private static void homeAfterRestore(Activity activity) {
        if (startupOver() || !Utils.settingsReady() || HushgramPause.isPaused()
                || Settings.START_TAB.get() != StartTab.ALWAYS_HOME) {
            restoreHome = HOME_SETTLED;
            return;
        }
        String saved = savedTab;
        Enum<?> asked = restoreAskedReels;
        boolean onReels = ReelsTab.REELS.equals(saved);
        if (!onReels && asked == null) {
            if (saved == null) return;
            restoreHome = HOME_SETTLED;
            HookStatus.counted(FamilyNames.REELS_TAB, "Restore left alone, not on Reels");
            Logger.printDebug(() -> "Tab start: the restore was on " + saved + ", so it stays there");
            return;
        }
        String path = onReels ? "Restore was on Reels" : "Restore asked for Reels";
        String why = onReels ? "its saved state was on Reels" : "it asked for Reels";
        restoreHome = HOME_POSTED;
        int post = ++homePosts;
        Runnable open = () -> {
            try {
                if (restoreHome != HOME_POSTED || homePosts != post) return;
                Object home = asked != null ? ReelsTab.homeOf(asked) : tabNamed(ReelsTab.HOME);
                if (home == null || SearchHeaderButton.switchTo(activity, home) == 0) {
                    // The splash screen some phones show first has no tab host. The activity it stands in for gets another go.
                    restoreHome = HOME_OPEN;
                    HookStatus.counted(FamilyNames.REELS_TAB, "Start tab after a restore found no tab host");
                    return;
                }
                restoreHome = HOME_SETTLED;
                HookStatus.counted(FamilyNames.REELS_TAB, path);
                HookStatus.counted(FamilyNames.REELS_TAB, "Start tab applied after a restore");
                Logger.printDebug(() -> "Reels tab: opened Home after a restore, since " + why);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REELS_TAB, "home after a restore", failure);
            }
        };
        Window window = activity.getWindow();
        if (window != null) {
            window.getDecorView().post(open);
        } else {
            open.run();
        }
    }

    /**
     * Called as Instagram's main activity gets a new intent. A link or a notification that brings a
     * restore back, which Android hands over before the activity resumes, opens what it's for, so
     * the restore is left to it. The icon's own intent changes nothing.
     */
    public static void newIntent(@Nullable Intent intent) {
        try {
            if (restoreHome == HOME_SETTLED || !opensSomething(intent)) return;
            restoreHome = HOME_SETTLED;
            HookStatus.counted(FamilyNames.REELS_TAB, "Start tab left to a link or notification after a restore");
            Logger.printDebug(() -> "Tab start: a link or notification came in, so the restore opens what it's for");
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REELS_TAB, "new intent", failure);
        }
    }

    /**
     * Whether [intent] opens something in Instagram: a link, which carries data, any action but the
     * launcher's, or an extra Instagram routes by, a tapped notification's included. A launcher's own
     * extras open nothing (#929). Extras that can't be read count as opening something.
     */
    static boolean opensSomething(@Nullable Intent intent) {
        if (intent == null) return false;
        if (intent.getData() != null) return true;
        String action = intent.getAction();
        if (action != null && !Intent.ACTION_MAIN.equals(action)) return true;
        List<String> keys = extraKeys(intent);
        if (keys == null) return true;
        for (String key : keys) {
            if (keyOpensSomething(key)) return true;
        }
        return false;
    }

    /** Whether an extra named [key] opens something: one naming a notification, or one Instagram routes by. */
    static boolean keyOpensSomething(String key) {
        if (key.toLowerCase(Locale.ROOT).contains("notification") || OPENING_KEYS.contains(key)) return true;
        for (String prefix : OPENING_KEY_PREFIXES) {
            if (key.startsWith(prefix)) return true;
        }
        return false;
    }

    /** The names of [intent]'s extras, sorted and never their values: empty for none, null when they can't be read. */
    @Nullable
    static List<String> extraKeys(@Nullable Intent intent) {
        try {
            Bundle extras = intent == null ? null : intent.getExtras();
            if (extras == null) return Collections.emptyList();
            List<String> keys = new ArrayList<>();
            for (String key : extras.keySet()) keys.add(String.valueOf(key));
            Collections.sort(keys);
            return keys;
        } catch (RuntimeException unreadable) {
            // A Parcelable of a class this process can't load (BadParcelableException) on older Android.
            return null;
        }
    }

    /** The start's debug line's note of the extra keys it saw, never their values. */
    private static String extrasNote(@Nullable Intent intent) {
        List<String> keys = extraKeys(intent);
        if (keys == null) return " (extras unreadable)";
        return keys.isEmpty() ? "" : " (extras: " + String.join(", ", keys) + ")";
    }

    /** Records that the start's first activity has resumed, which starts the short window that ends the startup. */
    static void noteResumed() {
        if (resumedAt < 0) resumedAt = SystemClock.elapsedRealtime();
    }

    /** Whether the start's first activity resumed long enough ago that a request for a tab is the person's. */
    private static boolean startupOver() {
        long at = resumedAt;
        return at >= 0 && SystemClock.elapsedRealtime() - at > STARTUP_MS;
    }

    /**
     * Whether [intent] is what the launcher sends, with no state being restored: the MAIN action and
     * the LAUNCHER category, opening nothing. The launcher's own extras don't change that (#929).
     */
    static boolean fromLauncher(@Nullable Intent intent, @Nullable Bundle savedState) {
        if (intent == null || savedState != null) return false;
        if (!Intent.ACTION_MAIN.equals(intent.getAction()) || intent.getData() != null) return false;
        Set<String> categories = intent.getCategories();
        if (categories == null || !categories.contains(Intent.CATEGORY_LAUNCHER)) return false;
        return !opensSomething(intent);
    }

    /** Remembers the tabs on the bar, as the tab list hook answers, for this process and the next start. */
    static void remember(List<?> shown) {
        Set<String> names = new HashSet<>();
        StringBuilder seen = new StringBuilder();
        Class<?> kind = null;
        for (Object tab : shown) {
            if (tab instanceof Enum) {
                String name = ((Enum<?>) tab).name();
                names.add(name);
                if (seen.length() > 0) seen.append(',');
                seen.append(name);
                kind = ((Enum<?>) tab).getDeclaringClass();
            }
        }
        if (kind != null) tabEnum = kind;
        onTheBar = names;
        listSinceStart = true;
        keepSeen(seen.toString());
    }

    /** Keeps the bar's tab names for the next start's first ask, writing only when they changed. */
    private static void keepSeen(String seen) {
        try {
            if (Utils.settingsReady() && !seen.equals(Settings.TAB_BAR_SEEN.get())) Settings.TAB_BAR_SEEN.save(seen);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REELS_TAB, "tab bar seen", failure);
        }
    }

    /** Whether the tab called [name] is on the bar as the tab list hook last answered. False before a list is built. */
    static boolean isOnTheBar(String name) {
        Set<String> bar = onTheBar;
        return bar != null && bar.contains(name);
    }

    /**
     * The tab called [name] in Instagram's tab enum, as the tab list hook last saw it, on the bar or
     * not. Null before a list is built or when the enum has no such tab.
     */
    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Object tabNamed(String name) {
        Class<?> kind = tabEnum;
        if (kind == null) return null;
        try {
            return Enum.valueOf((Class) kind, name);
        } catch (IllegalArgumentException none) {
            return null;
        }
    }

    /**
     * The tab to open in place of [asked], or null to leave it. Only the first landing tab Instagram
     * asks about in a start is a candidate. The icon's first activity asks before the list is built,
     * and the pager can open straight on that answer with no switch after: with Tab order saved
     * (#55), and on 454 without it too (#534). So a choice that needs no list answers then: Always
     * Home for a Reels ask, Search, Reels and Profile, which every bar has unless a hide switch took
     * them off, and Messages or Activity when the bar is known to have it. That early answer leaves the first
     * landing asked once the list is built open, so a build that switches to Home after the list
     * lands on the choice too. Any other choice waits for the list. A restore's asks are never
     * answered, see {@link #restoredAsk}.
     */
    @Nullable
    static Object landing(Enum<?> asked) {
        askedSinceStart = true;
        if (firstStart == RESTORED) {
            restoredAsk(asked);
            return null;
        }
        if (decided) return null;
        if (Utils.settingsReady() && HushgramPause.isPaused()) {
            // Paused, Instagram starts as it ships, so there's nothing to decide or to log (#991).
            decided = true;
            return null;
        }
        Logger.printDebug(() -> "Tab start: asked for " + asked.name() + ", list built " + listSinceStart
                + ", resumed " + (resumedAt < 0 ? "not yet" : (SystemClock.elapsedRealtime() - resumedAt) + " ms ago"));
        if (startupOver()) {
            decided = true;
            if (!answeredEarly) HookStatus.counted(FamilyNames.REELS_TAB, "Start tab skipped, first tab asked after startup");
            return null;
        }
        if (!Utils.settingsReady()) {
            decided = true;
            return null;
        }
        StartTab choice = Settings.START_TAB.get();
        if (choice == StartTab.HOME) {
            decided = true;
            return null;
        }
        Set<String> bar = onTheBar;
        boolean listed = bar != null && listSinceStart;
        if (!listed && !answersBeforeTheList(choice, asked)) return null;
        boolean again = answeredEarly;
        decided = true;
        if (!LANDING.contains(asked.name())) {
            // After an early answer this is the pager settling on it, or something the person opened.
            if (!again) HookStatus.counted(FamilyNames.REELS_TAB, "Start tab skipped, first tab asked was " + asked.name());
            return null;
        }
        if (firstStart != LAUNCHER) {
            HookStatus.counted(FamilyNames.REELS_TAB, "Start tab skipped, not from the icon");
            return null;
        }
        if (choice == StartTab.ALWAYS_HOME) {
            // Either Home landing is Home already. Only Instagram's own reopen on Reels is swapped.
            if (!ReelsTab.isReels(asked)) return null;
            HookStatus.counted(FamilyNames.REELS_TAB, "Start tab applied");
            Logger.printDebug(() -> "Reels tab: opened Home in place of " + asked.name());
            return ReelsTab.homeOf(asked);
        }
        if (choice.tab.equals(asked.name())) return null;
        if (ReelsTab.hiddenByName(choice.tab) || (listed && !bar.contains(choice.tab))) {
            HookStatus.counted(FamilyNames.REELS_TAB, "Start tab not on the bar, opened Home");
            return ReelsTab.isReels(asked) ? ReelsTab.homeOf(asked) : null;
        }
        Object start = ReelsTab.named(asked, choice.tab);
        if (!listed) {
            answeredEarly = true;
            decided = false;
        }
        if (!again) HookStatus.counted(FamilyNames.REELS_TAB, "Start tab applied");
        Logger.printDebug(() -> "Reels tab: opened " + choice.tab + " in place of " + asked.name());
        return start;
    }

    /**
     * Notes what a restored start asks for, and answers nothing, since Instagram puts the tab it
     * saved back over any answer. A Reels ask while it's starting leaves Home owed, opened right
     * away when the activity has resumed already.
     */
    private static void restoredAsk(Enum<?> asked) {
        if (restoreHome != HOME_OPEN) return;
        if (Utils.settingsReady() && HushgramPause.isPaused()) {
            restoreHome = HOME_SETTLED;
            return;
        }
        Logger.printDebug(() -> "Tab start: the restore asked for " + asked.name() + ", resumed "
                + (resumedAt < 0 ? "not yet" : (SystemClock.elapsedRealtime() - resumedAt) + " ms ago"));
        if (startupOver()) {
            restoreHome = HOME_SETTLED;
            return;
        }
        if (!ReelsTab.isReels(asked)) return;
        restoreAskedReels = asked;
        WeakReference<Activity> resumed = resumedActivity;
        Activity activity = resumed == null ? null : resumed.get();
        if (activity != null) homeAfterRestore(activity);
    }

    /** Whether [choice] can answer [asked] before the start has built its tab list. */
    private static boolean answersBeforeTheList(StartTab choice, Enum<?> asked) {
        if (choice == StartTab.ALWAYS_HOME) return ReelsTab.isReels(asked);
        if (ALWAYS_ON_THE_BAR.contains(choice.tab)) return true;
        if (ReelsTab.MESSAGES.equals(choice.tab)) return willBeOnTheBar(ReelsTab.MESSAGES, Settings.SHOW_MESSAGES_TAB.get());
        return ReelsTab.ACTIVITY.equals(choice.tab) && willBeOnTheBar(ReelsTab.ACTIVITY, Settings.SHOW_ACTIVITY_TAB.get());
    }

    /**
     * Whether the tab called [name] will be on this start's bar: put there by its Show switch
     * ([shown]), or on the bar a list built last, in this process or, for a start in a new one, the
     * one kept before it.
     */
    private static boolean willBeOnTheBar(String name, boolean shown) {
        if (shown) return true;
        Set<String> bar = onTheBar;
        if (bar != null) return bar.contains(name);
        return Arrays.asList(Settings.TAB_BAR_SEEN.get().split(",")).contains(name);
    }

    /** Takes the process back to before its first start, for tests. */
    static void forgetForTests() {
        ReelsTab.forgetHomeForTests();
        firstStart = UNKNOWN;
        alive = 0;
        createdInProcess = 0;
        recreatingSince = -1;
        onTheBar = null;
        listSinceStart = false;
        tabEnum = null;
        decided = false;
        answeredEarly = false;
        askedSinceStart = false;
        resumedAt = -1;
        restoreHome = HOME_SETTLED;
        homePosts = 0;
        savedTab = null;
        restoreAskedReels = null;
        resumedActivity = null;
    }
}
