/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.ViewParent;
import android.widget.ViewAnimator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Start Home on Following" patch.
 *
 * <p>Instagram has a feed picker at the top of Home that offers For you, Following and Favorites,
 * shows the picked feed's name and remembers the pick. Two server flags turn it on: one has the
 * pick remembered, read on 449 by Home, the picker and the feed request among others, and one puts
 * For you in the picker and the name at the top. The patch passes every read of both through
 * {@link #flag}, which answers yes while the switch is on, and the remembered pick through
 * {@link #saved}, which answers Following while there's none yet, and in place of a For you
 * picked before Instagram last started (#925). A For you picked since then holds until the next
 * start: {@link #picked} sees every switch the picker makes. A start is Instagram's process
 * starting, or later the first activity created while none of Instagram's is alive, other than
 * one coming back from a rotation or a theme change.
 *
 * <p>A second switch keeps Home to accounts you follow, with or without the first (#925):
 * {@link #saved} answers Following in place of a remembered For you, {@link #limitPicker} takes
 * For you out of the picker's list before Instagram freezes it, and Home's post filter leaves out a
 * post from an account you don't follow (#952).
 *
 * <p>Instagram fills a request for the top of Home with a source of its own before the feed you
 * last picked gets a say, and then the picker shows Following over a page of other accounts' posts
 * (#952). While Home is kept to Following, {@link #savedFeedWins} lets the picked feed's source
 * take that place.
 *
 * <p>A third switch, which works without the first, keeps Instagram's logo at the top of Home where
 * the picked feed's name would be, scrolled or not: {@link #keepLogo} is asked as the header's title
 * view is about to show that name, and a yes has it show the logo with its arrow instead. The arrow
 * still opens the picker.
 *
 * <p>The end of Following links back to the plain Home feed, which the picker doesn't offer, so
 * {@link #picked} answers a feed the picker switches Home to in place. When that's Following, the
 * feed Home is already on, the link then taps the Home tab, which takes Home back to its top.
 *
 * <p>Start Home on Favorites (#643) works without the others. Instagram keeps a saved Favorites out
 * of Home's own pages and starts on For you instead, so the saved pick can't carry it: Home starts
 * on Following as with the first switch, and then shows Favorites under the stories row with the
 * tab bar kept. Where Home has a page per feed, {@link #followingPage} has the Following page, made
 * fresh at a start, show Favorites in place of Following. Where Home is one feed the picker
 * switches in place (457 on some accounts), there's no such page: {@link #savedFeedWins} marks each
 * request for the top of Home, and the saved feed that request reads next ({@link #saved}) answers
 * Favorites in place of Following, so Home asks for Favorites' posts. Instagram makes its first such
 * request while it starts, before its first screen, so that screen coming up doesn't start over
 * (#643). The feed picker made at the start reads the saved feed the same way ({@link #limitPicker}
 * marks that read), so its check says Favorites. Home's header names only For you and Following,
 * since Instagram opens a picked Favorites as a page of its own, so {@link #headerOnFavorites} has
 * it name Favorites with the picker's arrow as it names Following, which is how a picked Favorites
 * is titled. Where the picker has no Favorites, {@link #keepLogo} has the logo stand in for
 * Following's name. A feed picked at the top of Home since the start holds until the next one
 * ({@link #picked}): Following picked switches back, and Favorites picked while Home is on it keeps
 * the start.
 *
 * <p>A fourth switch works without the first: an account whose For you holds only suggested posts
 * is moved to Following ({@link ForYouFallback}), and {@link #flag}, {@link #saved} and
 * {@link #picked} answer for that account as they do with the first switch on.
 */
public final class FollowingFeed {
    /** The name Instagram 449 saves for the Following feed, its feed type constant's. */
    static final String FOLLOWING = "FOLLOWING";

    /** The Favorites feed's name, which Start Home on Favorites has Home's Following page show (#643). */
    static final String FAVORITES = "FAVORITES";

    /** What's counted each time Home's Following page, made at a start, shows Favorites. */
    static final String FAVORITES_PAGE = "Following page started on Favorites";

    /** What's counted each time Following, picked at the top of Home, takes its page back from Favorites. */
    static final String FAVORITES_LEFT = "Following page switched back from Favorites";

    /** What's counted each time a request for the top of Home asks for Favorites in place of Following at a start (#643). */
    static final String FAVORITES_ASKED = "Home's request asked for Favorites at the start";

    /** What's counted each time Home's feed picker, made at a start, puts its check on Favorites (#643). */
    static final String FAVORITES_PICKER = "Home's feed picker started on Favorites";

    /** What's counted each time Home's header names Favorites, which Start Home on Favorites put its picker on (#643). */
    static final String FAVORITES_HEADER = "Home's header named Favorites at the start";

    /**
     * The picker's feeds that aren't only accounts you follow: For you, and the plain Home feed
     * the picker shows in its place when For you is off.
     */
    static final Set<String> FOR_YOU = new HashSet<>(Arrays.asList("BLENDED", "BLENDED_FOR_YOU"));

    /** The plain Home feed, which the end of Following's "Back to home" link asks for. */
    static final String PLAIN_HOME = "BLENDED";

    /** The picker's For you. */
    static final String PICKER_FOR_YOU = "BLENDED_FOR_YOU";

    /** What's counted each time a link to the plain Home feed gets a feed the picker switches to in place. */
    static final String HOME_LINK_KEPT = "Back to home kept on Home";

    /** What's counted each time Back to home, with Home already on Following, taps the Home tab to go back to the top. */
    static final String HOME_LINK_TOP = "Back to home took Home back to its top";

    /** What's counted each time Back to home found no Home tab on screen to tap. */
    static final String HOME_LINK_NO_TAB = "Back to home found no Home tab to tap";

    /** The id name of the bottom bar's Home tab. A tap on it while Home shows takes the feed back to its top. */
    static final String HOME_TAB = "feed_tab";

    private static volatile boolean registered;

    /** The activity in front, from its resume to its pause, whose Home tab Back to home taps. Main thread. */
    private static WeakReference<Activity> front = new WeakReference<>(null);

    /** Instagram's activities created and not yet destroyed. Written on the main thread. */
    private static volatile int alive;

    /** Whether the last activity destroyed went only to come back with a new configuration. Main thread. */
    private static boolean relaunching;

    /**
     * Whether an activity of Instagram's was created in this process yet. Main thread. The process's
     * first one doesn't start anything over: the start began with the process, and Instagram asks
     * for the top of Home while it starts, before its first screen (#643).
     */
    private static boolean startedOnce;

    /** What the log last said Home's header shows, so it's said again only when that changes. */
    @Nullable
    private static volatile String loggedHeader;

    /** The feed Home was last switched to since Instagram started, or null when it hasn't been. */
    @Nullable
    private static volatile String pickedSinceStart;

    /** What {@link #saved} last answered, the feed Home starts on, or null before it's asked. */
    @Nullable
    private static volatile String savedAnswer;

    /** Home's Following page while Start Home on Favorites has it on Favorites. */
    private static volatile WeakReference<Object> favoritesPage = new WeakReference<>(null);

    /** Whether a request for the top of Home asked for Favorites since the start (#643). Cleared by a pick and at a start. */
    private static volatile boolean homeOnFavorites;

    /**
     * Set by {@link #savedFeedWins} on the thread building a request for the top of Home, when the
     * saved feed that request reads next is to answer Favorites. {@link #saved} takes it off.
     */
    private static final ThreadLocal<Boolean> ASKING_FOR_FAVORITES = new ThreadLocal<>();

    /**
     * Set by {@link #limitPicker} on the thread making Home's feed picker, when the saved feed the
     * picker reads next, to put its check on, is to answer Favorites. {@link #saved} takes it off.
     */
    private static final ThreadLocal<Boolean> PICKER_ON_FAVORITES = new ThreadLocal<>();

    /** Whether the feed picker made last has its check on Favorites, with no feed picked since (#643). */
    private static volatile boolean pickerOnFavorites;

    private static volatile boolean loggedEarlierPick;

    private static volatile boolean loggedFlag;
    private static volatile boolean loggedDefault;
    private static volatile boolean loggedLimit;
    private static volatile boolean loggedPicker;
    private static volatile boolean loggedLink;
    private static volatile boolean loggedSource;
    private static volatile boolean loggedFavorites;
    private static volatile boolean loggedFavoritesAsked;
    private static volatile boolean loggedPickerFavorites;
    private static volatile boolean loggedHeaderFavorites;

    /** The parameter naming the feed a request for Home's posts is for. */
    static final String SOURCE_PARAM = "pagination_source";

    /** What's counted each time the picked feed's source takes the place of one Instagram put in first. */
    static final String SOURCE_REPLACED = "Picked feed's source kept over Instagram's own";

    /** The name of Home's header, whose title view shows the picked feed's name. Instagram's layouts name it, so it keeps its name. */
    static final String HOME_BAR = "instagram.features.feed.mainfeed.actionbar.MainFeedActionBar";

    /** What's counted each time the logo stands in for the feed's name. */
    static final String LOGO_KEPT = "Home header logo kept in place of the feed name";

    /** How many parents up from the title view the header is looked for. */
    private static final int BAR_REACH = 6;

    /** The feed type field of a picker item's class, looked up once. */
    private static volatile Field feedField;

    private FollowingFeed() {
    }

    /**
     * Called as the application starts. Does nothing in a build without the patch, and watches
     * which activity is in front otherwise, for Back to home to tap its Home tab.
     */
    public static void install(Context context) {
        try {
            if (registered || !(context instanceof Application) || !SettingsStatus.followingFeed()) return;
            registered = true;
            ((Application) context).registerActivityLifecycleCallbacks(new Watcher());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, "start", failure);
        }
    }

    /**
     * Injected right after each read of the feed picker's flags, with Instagram's answer as an int
     * (non-zero is yes). Answers true while either of the first two switches is on, or while the signed-in account was
     * moved to Following ({@link ForYouFallback}), and Instagram's answer otherwise, or when
     * anything goes wrong. Never throws, and never waits for the settings: before they're ready
     * Instagram's answer stands.
     */
    public static boolean flag(int enabled) {
        try {
            HookStatus.invoked(FamilyNames.FOLLOWING_FEED);
            if (!Utils.settingsReady()) return enabled != 0;
            if (!keptToFollowing() && !ForYouFallback.movedToFollowing()) return enabled != 0;
            if (!loggedFlag) {
                loggedFlag = true;
                Logger.printDebug(() -> "Following feed: feed picker flags answered on");
            }
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, "feed flag", failure);
            return enabled != 0;
        }
    }

    /**
     * Injected first thing as Home's title view is about to show the picked feed's name, with the
     * view, whether the picker's arrow shows (non-zero is yes) and the name. Answers 1 to have it
     * show Instagram's logo with its arrow instead, or 2 when the logo is already up, so nothing is
     * shown again: Home asks for the name on every scroll step past the top, and showing the logo
     * again starts its fade over each time. That happens while the logo switch is on, or while
     * Start Home on Favorites has Home's request on Favorites and the picker's check stayed on
     * Following, having no Favorites (#643), and [titleView] sits in Home's header, with or without
     * Start Home on Following. With the check on Favorites the name is Favorites' and shows. Answers 0 for
     * any other title view, the switch off, HushGram paused, the settings not read yet or anything
     * thrown, and the name is shown as Instagram has it. The log says what Home's header shows each
     * time that changes. Never throws, and never waits for the settings.
     */
    public static int keepLogo(Object titleView, int arrow, @Nullable String name) {
        try {
            HookStatus.invoked(FamilyNames.FOLLOWING_FEED);
            if (!(titleView instanceof View) || !Utils.settingsReady()) return 0;
            if (!underBar((View) titleView, HOME_BAR)) return 0;
            boolean logo = Settings.LOGO_ON_FOLLOWING.get() || (onFavoritesSinceStart() && !pickerOnFavorites);
            noteHeader(logo, arrow != 0, name);
            if (!logo) return 0;
            HookStatus.counted(FamilyNames.FOLLOWING_FEED, LOGO_KEPT);
            return titleView instanceof ViewAnimator && ((ViewAnimator) titleView).getDisplayedChild() == 0 ? 2 : 1;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, "feed title logo", failure);
            return 0;
        }
    }

    /**
     * Injected in Home's header setup right before it asks whether Home's feed picker is on
     * Following, the one feed it names there with the picker's arrow, with the feed the picker is
     * on. Answers true when that's Favorites and the picker made at this start put its check there
     * for Start Home on Favorites, with no feed picked since, so the header names Favorites with the
     * arrow as it names Following (#643). Instagram opens a Favorites picked at the top of Home as a
     * page with a header of its own, so Home's header has no name for it otherwise. Answers false
     * for any other feed, the switch off, HushGram paused, the settings not read yet or anything
     * thrown. Never throws, and never waits for the settings.
     */
    public static boolean headerOnFavorites(@Nullable Object feed) {
        try {
            if (!(feed instanceof Enum) || !FAVORITES.equals(((Enum<?>) feed).name())) return false;
            HookStatus.invoked(FamilyNames.FOLLOWING_FEED);
            if (!pickerOnFavorites || !Utils.settingsReady() || !Settings.START_ON_FAVORITES.get()) return false;
            HookStatus.counted(FamilyNames.FOLLOWING_FEED, FAVORITES_HEADER);
            if (!loggedHeaderFavorites) {
                loggedHeaderFavorites = true;
                Logger.printDebug(() -> "Following feed: Home's header names Favorites, where its picker started");
            }
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, "Favorites header", failure);
            return false;
        }
    }

    /** Logs what Home's header shows, the logo in place of [name] or [name] itself, each time that changes. */
    private static void noteHeader(boolean logo, boolean arrow, @Nullable String name) {
        String shown = (logo ? "Instagram's logo in place of " : "") + name + (arrow ? ", with the picker's arrow" : "");
        if (shown.equals(loggedHeader)) return;
        loggedHeader = shown;
        Logger.printDebug(() -> "Following feed: Home's header shows " + shown);
    }

    /** Whether one of Instagram's activities is up in this process. Any thread. */
    static boolean screenUp() {
        return alive > 0;
    }

    /** Whether [view] has a parent, within a few levels, whose class is named [barName]. */
    static boolean underBar(View view, String barName) {
        ViewParent parent = view.getParent();
        for (int level = 0; parent != null && level < BAR_REACH; level++) {
            if (barName.equals(parent.getClass().getName())) return true;
            parent = parent.getParent();
        }
        return false;
    }

    /**
     * Injected where Instagram hands back the feed you last picked, with that feed's name. Answers
     * Following when there's no name and either of the first two switches or Start Home on
     * Favorites is on, in place of a For you picked before Instagram last started, and in place of
     * any For you while the second switch is on. With all three off, answers Following when there's no name and the
     * signed-in account was moved to Following ({@link ForYouFallback}), whose picks this notes so
     * a picked feed keeps winning. Otherwise, or when anything goes wrong, answers the name. A read
     * by a request for the top of Home that {@link #savedFeedWins} marked gets Favorites in place of
     * Following while Start Home on Favorites decides the start (#643), and so does the read the feed
     * picker {@link #limitPicker} marked puts its check by. Notes the answer for {@link #shownFeed}.
     * Never throws.
     */
    public static String saved(String name) {
        String answer = answerSaved(name);
        if (Boolean.TRUE.equals(ASKING_FOR_FAVORITES.get())) {
            answer = favoritesForHome(answer);
        } else if (Boolean.TRUE.equals(PICKER_ON_FAVORITES.get())) {
            answer = favoritesForPicker(answer);
        }
        ASKING_FOR_FAVORITES.remove();
        PICKER_ON_FAVORITES.remove();
        savedAnswer = answer;
        return answer;
    }

    /**
     * The saved feed Home's feed picker puts its check by while Start Home on Favorites decides the
     * start: Favorites in place of [answer] when that's Following, so the check and the name at the
     * top of Home match the Favorites Home shows (#643). [answer] otherwise, or when anything goes
     * wrong. Never throws.
     */
    private static String favoritesForPicker(String answer) {
        try {
            if (!FOLLOWING.equals(answer) || !favoritesStart()) return answer;
            pickerOnFavorites = true;
            HookStatus.counted(FamilyNames.FOLLOWING_FEED, FAVORITES_PICKER);
            if (!loggedPickerFavorites) {
                loggedPickerFavorites = true;
                Logger.printDebug(() -> "Following feed: Home's feed picker starts with Favorites checked");
            }
            return FAVORITES;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, "Favorites picker", failure);
            return answer;
        }
    }

    /**
     * The saved feed a request for the top of Home reads while Start Home on Favorites decides the
     * start: Favorites in place of [answer] when that's Following, so the request asks for
     * Favorites' posts (#643). [answer] otherwise, or when anything goes wrong. Never throws.
     */
    private static String favoritesForHome(String answer) {
        try {
            if (!FOLLOWING.equals(answer) || !favoritesStart()) return answer;
            homeOnFavorites = true;
            HookStatus.counted(FamilyNames.FOLLOWING_FEED, FAVORITES_ASKED);
            if (!loggedFavoritesAsked) {
                loggedFavoritesAsked = true;
                Logger.printDebug(() -> "Following feed: Home starts on Favorites, its request asks for Favorites' posts");
            }
            return FAVORITES;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, "Favorites start", failure);
            return answer;
        }
    }

    private static String answerSaved(String name) {
        boolean picked = name != null && !name.isEmpty();
        if (picked) ForYouFallback.sawPick();
        if (picked && !FOR_YOU.contains(name)) return name;
        try {
            HookStatus.invoked(FamilyNames.FOLLOWING_FEED);
            if (!Utils.settingsReady()) return name;
            boolean only = Settings.ONLY_FOLLOWING.get();
            if (!Settings.START_ON_FOLLOWING.get() && !Settings.START_ON_FAVORITES.get() && !only) {
                if (picked || !ForYouFallback.movedToFollowing()) return name;
                HookStatus.counted(FamilyNames.FOLLOWING_FEED, ForYouFallback.OPENED);
                return FOLLOWING;
            }
            if (picked) {
                if (!only) {
                    String since = pickedSinceStart;
                    if (since != null && FOR_YOU.contains(since)) return name;
                    if (!loggedEarlierPick) {
                        loggedEarlierPick = true;
                        Logger.printDebug(() -> "Following feed: For you was picked before this start, starting on Following");
                    }
                    return FOLLOWING;
                }
                if (!loggedLimit) {
                    loggedLimit = true;
                    Logger.printDebug(() -> "Following feed: For you was picked, Home stays on Following");
                }
                return FOLLOWING;
            }
            if (!loggedDefault) {
                loggedDefault = true;
                Logger.printDebug(() -> "Following feed: no feed picked yet, starting on Following");
            }
            return FOLLOWING;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, "saved feed", failure);
            return name;
        }
    }

    /**
     * Injected first thing where Instagram switches Home to a feed, with the feed type constant.
     * With the picker on, Home switches in place only to For you or Following, and any other feed
     * opens as a page of its own. The end of Following's "Back to home" link asks for the plain
     * Home feed, which has no page, and Instagram closed on the empty one it opened. While the
     * switch is on, answers For you for it, or Following while For you is taken out. Following is
     * the feed Home is already on, so Instagram's switch does nothing and the link then taps the
     * Home tab, a moment later, to take Home back to its newest post. An account moved to Following
     * ({@link ForYouFallback}) gets For you for it. Answers [feed] otherwise, or when anything goes
     * wrong. Notes the feed Home switches to, for {@link #saved}, other than Favorites picked while
     * Start Home on Favorites has Home's request on it, which keeps the start (#643). Never throws.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Object picked(Object feed) {
        if (!(feed instanceof Enum)) return feed;
        String asked = ((Enum<?>) feed).name();
        if (FAVORITES.equals(asked) && onFavoritesSinceStart()) return feed;
        pickedSinceStart = asked;
        homeOnFavorites = false;
        pickerOnFavorites = false;
        if (FOLLOWING.equals(asked)) leaveFavorites(feed);
        if (!PLAIN_HOME.equals(asked)) return feed;
        try {
            HookStatus.invoked(FamilyNames.FOLLOWING_FEED);
            if (!Utils.settingsReady()) return feed;
            boolean following = Settings.ONLY_FOLLOWING.get();
            if (!keptToFollowing() && !ForYouFallback.movedToFollowing()) return feed;
            String name = following ? FOLLOWING : PICKER_FOR_YOU;
            Object kept = Enum.valueOf((Class) ((Enum<?>) feed).getDeclaringClass(), name);
            pickedSinceStart = name;
            HookStatus.counted(FamilyNames.FOLLOWING_FEED, HOME_LINK_KEPT);
            if (following) Utils.runOnMainThread(FollowingFeed::backToTop);
            if (!loggedLink) {
                loggedLink = true;
                Logger.printDebug(() -> "Following feed: Back to home switches Home to " + name);
            }
            return kept;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, "feed link", failure);
            return feed;
        }
    }

    /**
     * The name of the feed Home shows, as far as this run can tell: the one Home was last switched
     * to since Instagram started, else Favorites while Start Home on Favorites has Home's Following
     * page or Home's request on it, else what {@link #saved} last answered. Null before any of
     * them. Never throws.
     */
    @Nullable
    static String shownFeed() {
        String since = pickedSinceStart;
        if (since != null) return since;
        if (favoritesPage.get() != null || homeOnFavorites) return FAVORITES;
        return savedAnswer;
    }

    /** Whether a switch decides what Home starts on: either Following one, or Favorites'. Settings are ready. */
    private static boolean keptToFollowing() {
        return Settings.START_ON_FOLLOWING.get() || Settings.ONLY_FOLLOWING.get() || Settings.START_ON_FAVORITES.get();
    }

    /**
     * Whether Start Home on Favorites decides what Home shows: its switch on, and no feed picked at
     * the top of Home since the start. False before the settings are ready. Never throws.
     */
    private static boolean favoritesStart() {
        try {
            return pickedSinceStart == null && Utils.settingsReady() && Settings.START_ON_FAVORITES.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, "Favorites start", failure);
            return false;
        }
    }

    /** Whether a request for the top of Home asked for Favorites at this start, with no feed picked since. */
    private static boolean onFavoritesSinceStart() {
        return homeOnFavorites && pickedSinceStart == null;
    }

    /**
     * Injected in Home's page for the Following feed as it's made, right after it settles on the
     * feed it shows (Following, or Favorites), with the page, that feed and the state it's
     * restored from. While Start Home on Favorites is on, a page made fresh for Following with no
     * feed picked at the top of Home since the start answers Favorites (#643), which the page then
     * shows in place. A page brought back on Favorites is noted too, so a Following pick can take
     * it back. Answers [feed] otherwise, or when anything goes wrong. Never throws.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Object followingPage(Object page, Object feed, @Nullable Bundle restored) {
        if (!(feed instanceof Enum)) return feed;
        String name = ((Enum<?>) feed).name();
        if (!FOLLOWING.equals(name) && !FAVORITES.equals(name)) return feed;
        try {
            HookStatus.invoked(FamilyNames.FOLLOWING_FEED);
            if (!Utils.settingsReady() || !Settings.START_ON_FAVORITES.get()) return feed;
            if (FAVORITES.equals(name)) {
                favoritesPage = new WeakReference<>(page);
                return feed;
            }
            if (restored != null || pickedSinceStart != null) return feed;
            Object favorites = Enum.valueOf((Class) ((Enum<?>) feed).getDeclaringClass(), FAVORITES);
            favoritesPage = new WeakReference<>(page);
            HookStatus.counted(FamilyNames.FOLLOWING_FEED, FAVORITES_PAGE);
            if (!loggedFavorites) {
                loggedFavorites = true;
                Logger.printDebug(() -> "Following feed: Home's Following page starts on Favorites");
            }
            return favorites;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, "Favorites page", failure);
            return feed;
        }
    }

    /**
     * With Following picked at the top of Home while Start Home on Favorites has Home's Following
     * page on Favorites, switches that page back to [following] once Instagram's switch is done,
     * so the pick shows what it names. Never throws.
     */
    private static void leaveFavorites(Object following) {
        Object page = favoritesPage.get();
        if (page == null) return;
        favoritesPage = new WeakReference<>(null);
        Utils.runOnMainThread(() -> {
            try {
                showPage(page, following);
                HookStatus.counted(FamilyNames.FOLLOWING_FEED, FAVORITES_LEFT);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.FOLLOWING_FEED, "Following page", failure);
            }
        });
    }

    /**
     * Has [page], Home's page for the Following feed, show [feed] in place of the one it shows.
     * The patch fills this with the page's own switch; it does nothing in a build without it.
     */
    public static void showPage(Object page, Object feed) {
    }

    /**
     * Injected where Instagram asks whether a request for the top of Home is still without a
     * source, with that answer and the source so far (458 hands it over by itself, earlier builds
     * in the request's parameters): a yes has the feed you last
     * picked ({@link #saved}) set its source. Instagram gives some accounts a source of its own there
     * first, a mixed feed, so the picker showed Following over posts from accounts you don't follow
     * after each start (#952). Answers yes then too while either switch keeps Home to Following, or
     * the account was moved there ({@link ForYouFallback}). A picked For you has no source, so
     * Instagram's stays. Otherwise, or when anything goes wrong, answers Instagram's [empty], non-zero for yes.
     * While Start Home on Favorites decides the start, a yes also marks this request, so the saved
     * feed it reads next answers Favorites (#643). Never throws.
     */
    public static boolean savedFeedWins(@Nullable Object params, int empty) {
        boolean wins = sourceWins(params, empty);
        ASKING_FOR_FAVORITES.set(wins && favoritesStart());
        return wins;
    }

    /** {@link #savedFeedWins}'s answer. Never throws. */
    private static boolean sourceWins(@Nullable Object params, int empty) {
        if (empty != 0) return true;
        try {
            HookStatus.invoked(FamilyNames.FOLLOWING_FEED);
            if (!Utils.settingsReady()) return false;
            if (!keptToFollowing() && !ForYouFallback.movedToFollowing()) return false;
            HookStatus.counted(FamilyNames.FOLLOWING_FEED, SOURCE_REPLACED);
            if (!loggedSource) {
                loggedSource = true;
                Object source = params instanceof Map ? ((Map<?, ?>) params).get(SOURCE_PARAM) : params;
                Logger.printDebug(() -> "Following feed: the picked feed's source takes the place of " + source);
            }
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, "feed source", failure);
            return false;
        }
    }

    /** Taps the Home tab of the activity in front, which takes Home back to its top. Never throws. */
    static void backToTop() {
        try {
            Activity activity = front.get();
            int tab = activity == null ? 0
                    : activity.getResources().getIdentifier(HOME_TAB, "id", Utils.resourcePackage(activity));
            boolean tapped = tapHome(activity, tab);
            HookStatus.counted(FamilyNames.FOLLOWING_FEED, tapped ? HOME_LINK_TOP : HOME_LINK_NO_TAB);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, "feed link top", failure);
        }
    }

    /** Clicks the view with id [tab] in [activity]'s window, as a finger would, when it's shown. Answers whether it did. */
    static boolean tapHome(@Nullable Activity activity, int tab) {
        if (activity == null || tab == 0 || activity.getWindow() == null) return false;
        View home = activity.getWindow().getDecorView().findViewById(tab);
        return home != null && home.isShown() && home.performClick();
    }

    /**
     * Injected just before Instagram freezes the list of feeds Home's picker offers, right before
     * the picker reads the saved feed to put its check by. While the second switch is on, takes For
     * you out of it, unless that would leave the picker empty. Leaves the list as it was otherwise,
     * or when anything goes wrong. While Start Home on Favorites decides the start and the list has
     * Favorites, marks the read that follows, so {@link #saved} answers Favorites to it (#643).
     * Never throws.
     */
    public static void limitPicker(List<?> feeds) {
        PICKER_ON_FAVORITES.remove();
        try {
            HookStatus.invoked(FamilyNames.FOLLOWING_FEED);
            if (feeds == null || !Utils.settingsReady()) return;
            pickerOnFavorites = false;
            if (favoritesStart() && offers(feeds, FAVORITES)) PICKER_ON_FAVORITES.set(Boolean.TRUE);
            if (!Settings.ONLY_FOLLOWING.get()) return;
            int others = 0;
            for (Object feed : feeds) {
                if (!FOR_YOU.contains(feedName(feed))) others++;
            }
            if (others == 0 || others == feeds.size()) return;
            for (int at = feeds.size() - 1; at >= 0; at--) {
                if (FOR_YOU.contains(feedName(feeds.get(at)))) feeds.remove(at);
            }
            if (!loggedPicker) {
                loggedPicker = true;
                Logger.printDebug(() -> "Following feed: For you taken out of the feed picker");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FOLLOWING_FEED, "feed picker", failure);
        }
    }

    /** Whether one of the picker's [feeds] stands for the feed called [name]. */
    private static boolean offers(List<?> feeds, String name) throws IllegalAccessException {
        for (Object feed : feeds) {
            if (name.equals(feedName(feed))) return true;
        }
        return false;
    }

    /**
     * The name of the feed a picker item stands for: its one field holding an enum constant.
     * Null when the item has no such field.
     */
    static String feedName(Object item) throws IllegalAccessException {
        if (item == null) return null;
        Field field = feedField;
        if (field == null || field.getDeclaringClass() != item.getClass()) {
            field = null;
            for (Field candidate : item.getClass().getDeclaredFields()) {
                if (!candidate.getType().isEnum()) continue;
                if (field != null) return null;
                field = candidate;
            }
            if (field == null) return null;
            field.setAccessible(true);
            feedField = field;
        }
        Object feed = field.get(item);
        return feed instanceof Enum ? ((Enum<?>) feed).name() : null;
    }

    /**
     * Counts an activity in, and when none was alive and none is coming back from a relaunch, starts
     * over, other than for the process's first activity: that start began with the process, and
     * Instagram's request for the top of Home made while it started belongs to it (#643).
     */
    static void activityCreated() {
        if (alive++ == 0 && !relaunching) {
            if (startedOnce) {
                pickedSinceStart = null;
                homeOnFavorites = false;
            }
            startedOnce = true;
        }
        relaunching = false;
    }

    /** Counts an activity out. [changingConfigurations] is whether it's coming straight back with a new configuration. */
    static void activityDestroyed(boolean changingConfigurations) {
        if (alive > 0) alive--;
        relaunching = changingConfigurations;
    }

    /** Takes the process back to before its first start, for tests. */
    static void forgetStartForTests() {
        alive = 0;
        relaunching = false;
        startedOnce = false;
        loggedHeader = null;
        pickedSinceStart = null;
        savedAnswer = null;
        favoritesPage = new WeakReference<>(null);
        homeOnFavorites = false;
        pickerOnFavorites = false;
        ASKING_FOR_FAVORITES.remove();
        PICKER_ON_FAVORITES.remove();
    }

    /** Keeps {@link #front} to the activity between its resume and its pause, and counts Instagram's starts. */
    static final class Watcher implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityResumed(@NonNull Activity activity) {
            front = new WeakReference<>(activity);
        }

        @Override public void onActivityPaused(@NonNull Activity activity) {
            if (front.get() == activity) front = new WeakReference<>(null);
        }

        @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) {
            activityCreated();
        }

        @Override public void onActivityDestroyed(@NonNull Activity activity) {
            activityDestroyed(activity.isChangingConfigurations());
        }

        @Override public void onActivityStarted(@NonNull Activity activity) { }
        @Override public void onActivityStopped(@NonNull Activity activity) { }
        @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle state) { }
    }
}
