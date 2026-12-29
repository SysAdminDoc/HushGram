/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.view.View;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import app.hushgram.extension.instagram.feed.FavoritesFeed;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * What the Hide the Reels tab patch asks as Instagram builds its tab bar and picks a tab.
 *
 * <p>Instagram 449 keeps its tabs in one enum, which its build still calls IgTab, and Reels is the
 * one named CLIPS. The tab host gets its list of tabs from one method, and the patch hands that list
 * to {@link #tabs} as it's returned, so the tab bar, the swipe between tabs and everything else that
 * reads the list sees it without Reels. Some accounts open on Reels, and Instagram treats Reels as
 * their home tab; the patch hands that answer to {@link #tab}, and every switch to a tab goes
 * through {@link #tab} too, so a start, a notification or a link meant for the Reels tab lands on
 * Home instead.
 *
 * <p>The same list hook takes Search, Create and Profile off the bar when their switches are on. It
 * hands back a copy, so the list Instagram shares isn't changed, and the bar and the swipe between
 * tabs are built from the copy, which is why the bar closes up with no gap. These switches never take
 * Home, and a list they would empty comes back as built. A switch meant for a hidden Search or
 * Profile lands on Home, like one meant for Reels.
 *
 * <p>The first landing tab Instagram asks about can become the Start tab choice, see {@link TabStart}.
 * The Tab order choice puts the list in the order picked, as a copy, see {@link TabOrder}.
 *
 * <p>With Show the Reels tab on, a list Instagram built without Reels gets it back right after
 * Home, from the same enum, and Hide the Reels tab wins when both are on. With Show the Messages tab
 * on, a list without Messages gets it before Profile, or last without one (#160). Show the Activity
 * tab does the same for Activity, the enum's NEWS, whose screen is the one the heart on Home's header
 * opens (#156).
 *
 * <p>Hide the Home tab (#90) takes Home, and the feed switcher Instagram puts in its place on some
 * accounts, off the list too, but only when the Start tab names another tab that is still on the
 * bar once the other switches have had their say. That tab stands in for Home from then on: the
 * switch hook sends it in place of Home, and {@link #root} answers it wherever Instagram's back
 * stack takes Home as the tab everything returns to, so Back, a link, a notification and a saved
 * back stack land on it rather than on a Home the bar doesn't have. With the Start tab on Home, or
 * on a tab that isn't on the bar, Home stays and the reason is counted.
 *
 * <p>Favorites on the Reels tab (#643) works on the person's own tap. Instagram's tab button reads its
 * tab first thing in its click handler and hands it to {@link #tapped}, which answers Reels, while
 * it's on the bar, with Home or the tab standing in for it and has
 * {@link FavoritesFeed#openFromReelsTab} open Favorites there once the tap's switch is done. When
 * that tab shows already, {@link #tapStops} ends the handler there, so Home isn't scrolled back and
 * reloaded behind Favorites. The tab keeps Reels' icon. A tap never reaches the tab host's switch,
 * which Instagram also runs as it starts, restores its tabs and follows links, so that switch only
 * sends Reels to Home with the switch on and opens nothing.
 *
 * <p>Hide the tab bar with one tab left takes the whole bar away once the list leaves one button on it,
 * Messages left out while its button folds ({@link MessagesTab}). The main activity hands the visibility
 * it's about to give its bar to {@link #barVisibility} first, both where screens show or hide the bar and
 * where it lays its screens out for it, and gets GONE back, so Instagram hides the bar the way it does for
 * a screen without one, its screens run to the bottom, and a glass pill, drawn on the bar, goes with it.
 *
 * <p>Reels themselves aren't touched. A reel in the feed, a shared reel and the Reels viewer open as
 * before. The list is built as Instagram starts, so a change to the switch shows after a restart.
 * Every tab goes through as it came while the switch is off, HushGram is paused or the settings
 * aren't ready, or when anything in here fails.
 */
public final class ReelsTab {
    /** The Reels tab's name in Instagram's tab enum. */
    static final String REELS = "CLIPS";

    /** The name of the tab a start or a switch meant for Reels goes to instead. */
    static final String HOME = "FEED";

    /** The Search, Create and Profile tabs' names in the same enum. Home stays: every redirect lands on it. */
    static final String SEARCH = "SEARCH";
    static final String CREATE = "CREATION";
    static final String PROFILE = "PROFILE";

    /** The Messages tab's name in the same enum. */
    static final String MESSAGES = "DIRECT";

    /** What a list given the Messages tab is counted under. */
    static final String MESSAGES_ADDED = "Messages tab added";

    /**
     * The Activity tab's name in the same enum. Instagram's tab host builds the same notifications
     * screen for it that the heart on Home's header opens.
     */
    static final String ACTIVITY = "NEWS";

    /** What a list given the Activity tab is counted under. */
    static final String ACTIVITY_ADDED = "Activity tab added";

    /** What a tap on the Reels tab that opened Favorites on Home is counted under (#643). */
    static final String FAVORITES_IN_PLACE = "Favorites opened in place of Reels";

    /** What a failure in either tab tap hook is reported under. */
    private static final String TAP = "tab tap";

    /** What a reel link that opened its reel over Home, the Reels tab being away, is counted under. */
    static final String LINK_OVER_HOME = "reel links opened over Home";

    /** The diagnostic counter route: each tab list Instagram builds, and the tabs taken out of it. */
    static final String ROUTE = "Reels tab";

    /** What a tab taken off the bar is counted under. */
    static final String HIDDEN = "tabs";

    /** What a pager opened on the asked tab because of Tab order is counted under. */
    static final String PAGER_STARTED = "Tab order opened the asked tab";

    /** The feed switcher, which some accounts have as their Home. Hide the Home tab takes it too. */
    static final String HOME_SWITCHER = "FEED_SWITCHER";

    /** What a list Hide the Home tab took Home off is counted under. */
    static final String HOME_HIDDEN = "Home tab hidden";

    /** What a list that kept Home because the Start tab is Home, or Always Home, is counted under. */
    static final String HOME_KEPT_FOR_START = "Home tab kept, Start tab is Home";

    /** What a list that kept Home because the Start tab isn't on the bar is counted under. */
    static final String HOME_KEPT_OFF_BAR = "Home tab kept, Start tab not on the bar";

    /** What a Home sent to the Start tab, by the switch or as the back stack's root, is counted under. */
    static final String HOME_REPLACED = "Start tab opened in place of Home";

    /** What a pager opened on the asked tab because Home is off the bar is counted under. */
    static final String PAGER_STARTED_WITHOUT_HOME = "Hide the Home tab opened the asked tab";

    /**
     * The name of the one tab the next switch opens as asked, even while a switch hides it, or null.
     * Set only around the Search button's own switch ({@link SearchHeaderButton}), and cleared by it.
     */
    @Nullable
    private static volatile String letThrough;

    /**
     * The tab that stands in for Home, from the last list the tab list hook answered, or null while
     * Home is on the bar. Set only by {@link #withoutHome}, so it follows what the bar was built with.
     */
    @Nullable
    private static volatile Enum<?> homeStandIn;

    /** What a tab bar Hide the tab bar with one tab left kept off the screen is counted under. */
    static final String LONE_BAR_HIDDEN = "tab bar hidden, one tab left";

    /** The tabs the last list the tab list hook answered holds besides Messages, or -1 before one. */
    private static volatile int shownBesideMessages = -1;

    /** Whether that list holds Messages, whose button can fold off the bar while it stays in the list. */
    private static volatile boolean shownMessages;

    private ReelsTab() {
    }

    /** Lets the next switch to the tab called [name] through as asked, or with null, stops letting one through. */
    static void letThrough(@Nullable String name) {
        letThrough = name;
    }

    /**
     * Handed each tab list Instagram builds, as it's returned. A copy without the tabs the switches
     * hide, otherwise the list as it came. Never throws, and never answers with an empty list.
     */
    @Nullable
    public static List<?> tabs(@Nullable List<?> tabs) {
        try {
            HookStatus.invoked(FamilyNames.REELS_TAB);
            if (tabs == null) return null;
            FeedFilterCounters.sawList(ROUTE, tabs.size());
            List<?> shown = withoutHidden(tabs);
            if (!hiddenByName(REELS) && showing()) shown = withReels(shown);
            if (showingMessages()) shown = withMessages(shown);
            if (showingActivity()) shown = withActivity(shown);
            shown = withoutHome(shown);
            shown = TabOrder.apply(shown);
            TabStart.remember(shown);
            rememberShown(shown);
            return shown;
        } catch (Throwable failure) {
            // The list goes back as built, Home included, so nothing may stand in for it, and the bar stays.
            homeStandIn = null;
            shownBesideMessages = -1;
            HookStatus.threw(FamilyNames.REELS_TAB, "tab list", failure);
            return tabs;
        }
    }

    /**
     * A copy of [tabs] without Home and the feed switcher while Hide the Home tab is on and the Start
     * tab names another tab in [tabs], which then stands in for Home. Otherwise [tabs] as it came, with
     * nothing standing in: when the switch is off, HushGram is paused or the settings aren't ready,
     * when the Start tab is Home or Always Home, when its tab isn't in [tabs] (Instagram left it off,
     * or a switch hid it), when [tabs] has no Home, or holds something that isn't a tab.
     */
    static List<?> withoutHome(List<?> tabs) {
        homeStandIn = null;
        if (!Utils.settingsReady() || !Settings.HIDE_HOME_TAB.get()) return tabs;
        StartTab choice = Settings.START_TAB.get();
        if (choice == StartTab.HOME || choice == StartTab.ALWAYS_HOME) {
            HookStatus.counted(FamilyNames.REELS_TAB, HOME_KEPT_FOR_START);
            return tabs;
        }
        Enum<?> start = null;
        List<Object> shown = new ArrayList<>(tabs.size());
        int taken = 0;
        for (Object tab : tabs) {
            if (!(tab instanceof Enum)) return tabs;
            Enum<?> each = (Enum<?>) tab;
            if (isHome(each)) {
                taken++;
                continue;
            }
            if (choice.tab.equals(each.name())) start = each;
            shown.add(each);
        }
        if (start == null) {
            HookStatus.counted(FamilyNames.REELS_TAB, HOME_KEPT_OFF_BAR);
            return tabs;
        }
        if (taken == 0) return tabs;
        homeStandIn = start;
        FeedFilterCounters.removed(ROUTE, taken, HIDDEN);
        HookStatus.counted(FamilyNames.REELS_TAB, HOME_HIDDEN);
        Enum<?> standIn = start;
        Logger.printDebug(() -> "Reels tab: took Home off a list of " + tabs.size() + " tabs, " + standIn.name() + " stands in");
        return shown;
    }

    /**
     * A copy of [tabs] without the tabs whose switch is on, in the same order, or [tabs] itself when
     * none is on, none is in the list, or taking them would leave it empty. The built list is never
     * changed: Instagram shares it.
     */
    static List<?> withoutHidden(List<?> tabs) {
        if (!hidingAny()) return tabs;
        List<Object> shown = new ArrayList<>(tabs.size());
        List<String> taken = new ArrayList<>(4);
        for (Object tab : tabs) {
            String name = hiddenName(tab);
            if (name == null) shown.add(tab);
            else taken.add(name);
        }
        if (taken.isEmpty() || shown.isEmpty()) return tabs;
        FeedFilterCounters.removed(ROUTE, taken.size(), HIDDEN);
        for (String name : taken) HookStatus.counted(FamilyNames.REELS_TAB, countLabel(name));
        Logger.printDebug(() -> "Reels tab: took " + taken + " off a list of " + tabs.size() + " tabs");
        return shown;
    }

    /** The label a hidden tab is counted under in the report: fixed text, never read from Instagram. */
    private static String countLabel(String name) {
        switch (name) {
            case SEARCH: return "Search tab hidden";
            case CREATE: return "Create tab hidden";
            case PROFILE: return "Profile tab hidden";
            default: return "Reels tab hidden";
        }
    }

    /** The switch-off tab's name when [tab] is one the switches hide, else null. */
    @Nullable
    private static String hiddenName(@Nullable Object tab) {
        if (!(tab instanceof Enum)) return null;
        String name = ((Enum<?>) tab).name();
        return hiddenByName(name) ? name : null;
    }

    /** Whether the switch for the tab called [name] is on. Off while paused or before settings are ready. */
    static boolean hiddenByName(String name) {
        if (!Utils.settingsReady()) return false;
        switch (name) {
            case REELS: return Settings.HIDE_REELS_TAB.get();
            case SEARCH: return Settings.HIDE_SEARCH_TAB.get();
            case CREATE: return Settings.HIDE_CREATE_TAB.get();
            case PROFILE: return Settings.HIDE_PROFILE_TAB.get();
            default: return false;
        }
    }

    private static boolean hidingAny() {
        return hiddenByName(REELS) || hiddenByName(SEARCH) || hiddenByName(CREATE) || hiddenByName(PROFILE);
    }

    /**
     * A copy of [tabs] with Reels after Home when the list has no Reels, or [tabs] as it came: when
     * it has Reels already, has no Home, is empty, holds something that isn't a tab, or its enum has
     * no Reels.
     */
    @Nullable
    static List<?> withReels(List<?> tabs) {
        if (tabs.isEmpty()) return tabs;
        Object first = tabs.get(0);
        if (!(first instanceof Enum)) return tabs;
        int home = -1;
        for (int index = 0; index < tabs.size(); index++) {
            Object tab = tabs.get(index);
            if (!(tab instanceof Enum)) return tabs;
            if (isReels(tab)) return tabs;
            if (HOME.equals(((Enum<?>) tab).name())) home = index;
        }
        // Without Home there's no place the tab is known to go, so the bar stays as Instagram built it.
        if (home < 0) return tabs;
        Object reels;
        try {
            reels = reelsOf((Enum<?>) first);
        } catch (IllegalArgumentException noReels) {
            return tabs;
        }
        List<Object> shown = new ArrayList<>(tabs);
        shown.add(home + 1, reels);
        Logger.printDebug(() -> "Reels tab: put Reels on a list of " + tabs.size() + " tabs");
        return shown;
    }

    /**
     * A copy of [tabs] with Messages before Profile, or last when there's no Profile, when the list
     * has no Messages; otherwise [tabs] as it came: when it has Messages already, is empty, holds
     * something that isn't a tab, or its enum has no Messages.
     */
    static List<?> withMessages(List<?> tabs) {
        return withBeforeProfile(tabs, MESSAGES, MESSAGES_ADDED);
    }

    /**
     * A copy of [tabs] with Activity before Profile, or last when there's no Profile, when the list
     * has no Activity; otherwise [tabs] as it came, the same as {@link #withMessages}.
     */
    static List<?> withActivity(List<?> tabs) {
        return withBeforeProfile(tabs, ACTIVITY, ACTIVITY_ADDED);
    }

    /** [tabs] with the tab called [name] before Profile, counted under [added], as {@link #withMessages} says. */
    private static List<?> withBeforeProfile(List<?> tabs, String name, String added) {
        if (tabs.isEmpty() || !(tabs.get(0) instanceof Enum)) return tabs;
        int at = tabs.size();
        for (int index = 0; index < tabs.size(); index++) {
            Object tab = tabs.get(index);
            if (!(tab instanceof Enum)) return tabs;
            String each = ((Enum<?>) tab).name();
            if (name.equals(each)) return tabs;
            if (PROFILE.equals(each)) at = index;
        }
        Object wanted;
        try {
            wanted = named((Enum<?>) tabs.get(0), name);
        } catch (IllegalArgumentException missing) {
            return tabs;
        }
        List<Object> shown = new ArrayList<>(tabs);
        shown.add(at, wanted);
        HookStatus.counted(FamilyNames.REELS_TAB, added);
        Logger.printDebug(() -> "Reels tab: put " + name + " on a list of " + tabs.size() + " tabs");
        return shown;
    }

    /**
     * Handed a tab Instagram is about to open, or the one it treats as home. Home in place of Reels,
     * Search or Profile while its switch hides it, otherwise the tab as it came. Create is left
     * alone: Instagram opens its camera from other places too. The one switch the Search button on
     * Home's header makes goes through as asked. While Hide the Home tab has Home off the bar, the
     * tab standing in for it takes Home's place here, both for Home itself and for a hidden tab's
     * redirect. Never throws.
     */
    @Nullable
    public static Object tab(@Nullable Object tab) {
        try {
            HookStatus.invoked(FamilyNames.REELS_TAB);
            if (!(tab instanceof Enum)) return tab;
            String name = ((Enum<?>) tab).name();
            if (name.equals(letThrough)) {
                letThrough = null;
                return tab;
            }
            Object landed = TabStart.landing((Enum<?>) tab);
            if (landed != null) return landed;
            Enum<?> standIn = standInFor((Enum<?>) tab);
            if (standIn != null && isHome(tab)) {
                HookStatus.counted(FamilyNames.REELS_TAB, HOME_REPLACED);
                return standIn;
            }
            if (REELS.equals(name) && !hiddenByName(REELS) && favoritesInPlace()) {
                // Only a tap opens Favorites (tapped): Instagram switches here as it starts and
                // restores its tabs too, and Favorites opened over Home by itself (#643).
                Object home = standIn != null ? standIn : home((Enum<?>) tab);
                Logger.printDebug(() -> "Reels tab: sent Home in place of Reels, Favorites waits for a tap");
                return home;
            }
            if (!REELS.equals(name) && !SEARCH.equals(name) && !PROFILE.equals(name)) return tab;
            if (!hiddenByName(name)) return tab;
            Object home = standIn != null ? standIn : home((Enum<?>) tab);
            Logger.printDebug(() -> "Reels tab: sent Home in place of " + name);
            return home;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REELS_TAB, "tab switch", failure);
            return tab;
        }
    }

    /**
     * Handed the tab a tab bar button is for, as the button's click handler reads it first thing on a
     * tap. Home, or the tab standing in for it, in place of Reels while Favorites on the Reels tab is
     * on and Reels is on the bar (#643), and Favorites opens there once the tap's switch is done.
     * Otherwise the tab as it came. Only the person's own tap comes here. Never throws.
     */
    @Nullable
    public static Object tapped(@Nullable Object tab) {
        try {
            HookStatus.invoked(FamilyNames.REELS_TAB);
            if (!favoritesFor(tab)) return tab;
            Enum<?> standIn = standInFor((Enum<?>) tab);
            Object home = standIn != null ? standIn : home((Enum<?>) tab);
            FavoritesFeed.openFromReelsTab();
            HookStatus.counted(FamilyNames.REELS_TAB, FAVORITES_IN_PLACE);
            Logger.printDebug(() -> "Reels tab: a tap on Reels opens Favorites on Home");
            return home;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REELS_TAB, TAP, failure);
            return tab;
        }
    }

    /**
     * Asked by the same click handler once it knows whether the tab {@link #tapped} answered shows
     * already, [showing] non-zero for yes, with the button's own [tab] again. 1 when a tap on Reels
     * that opens Favorites finds Home, or its stand-in, showing: the handler stops there, so what it
     * does for a tap on the tab showing (scroll Home back to the top and reload it) never runs, and
     * Favorites opens over Home as it was. 0 otherwise. Never throws.
     */
    public static int tapStops(@Nullable Object tab, int showing) {
        try {
            return showing != 0 && favoritesFor(tab) ? 1 : 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REELS_TAB, TAP, failure);
            return 0;
        }
    }

    /** Whether [tab] is Reels, on the bar, with Favorites on the Reels tab on. */
    private static boolean favoritesFor(@Nullable Object tab) {
        return isReels(tab) && !hiddenByName(REELS) && favoritesInPlace();
    }

    /**
     * Handed the tab Instagram's back stack starts from (its home tab, which is also what a link,
     * a notification and Back fall back to), each tab read back from a saved back stack, and both
     * tabs of a switch that can start the stack again. The tab standing in for Home in place of Home
     * or the feed switcher while Hide the Home tab has them off the bar, otherwise the tab as it
     * came. Reads no setting: the tab list hook decided when it built the bar. Never throws.
     */
    @Nullable
    public static Object root(@Nullable Object tab) {
        try {
            if (!(tab instanceof Enum) || !isHome(tab)) return tab;
            Enum<?> standIn = standInFor((Enum<?>) tab);
            if (standIn == null) return tab;
            HookStatus.counted(FamilyNames.REELS_TAB, HOME_REPLACED);
            return standIn;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REELS_TAB, "home root", failure);
            return tab;
        }
    }

    /** The tab standing in for Home when it's from the same enum as [tab], else null. */
    @Nullable
    private static Enum<?> standInFor(Enum<?> tab) {
        Enum<?> standIn = homeStandIn;
        if (standIn == null || standIn.getDeclaringClass() != tab.getDeclaringClass()) return null;
        return standIn;
    }

    /**
     * Handed Instagram's answer to whether its tab pager opens on the tab asked for, as the switch
     * makes the pager: 0 for no, which opens it on the pager's first tab. Yes while Tab order has the
     * bar in another order, or Hide the Home tab took Home off it, since the first tab is then not
     * the one asked for, otherwise Instagram's answer. Never throws.
     */
    public static boolean startAtTab(int instagram) {
        try {
            if (instagram != 0) return true;
            if (TabOrder.reordered()) {
                HookStatus.counted(FamilyNames.REELS_TAB, PAGER_STARTED);
                return true;
            }
            if (homeStandIn != null) {
                HookStatus.counted(FamilyNames.REELS_TAB, PAGER_STARTED_WITHOUT_HOME);
                return true;
            }
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REELS_TAB, "pager start", failure);
            return instagram != 0;
        }
    }

    /** Keeps how many buttons [shown] puts on the bar, for {@link #barVisibility}. */
    static void rememberShown(List<?> shown) {
        int beside = 0;
        boolean messages = false;
        for (Object tab : shown) {
            if (tab instanceof Enum && MESSAGES.equals(((Enum<?>) tab).name())) messages = true;
            else beside++;
        }
        shownMessages = messages;
        shownBesideMessages = beside;
    }

    /**
     * Whether the last tab list leaves one button on the bar, or none: Messages counts only while its
     * button shows, which it folds without a restart. False before a list, or for an empty one.
     */
    static boolean oneTabLeft() {
        int beside = shownBesideMessages;
        boolean messages = shownMessages;
        if (beside < 0 || (beside == 0 && !messages)) return false;
        return beside + (messages && !MessagesTab.hiding() ? 1 : 0) <= 1;
    }

    /**
     * Handed the visibility Instagram's main activity is about to give its tab bar, first thing in the
     * method screens call to show or hide the bar and in the one that lays the screens out for it. GONE
     * while Hide the tab bar with one tab left is on and the last tab list leaves one button on the bar,
     * so Instagram hides the bar its own way and its screens take the room. Otherwise [visibility] as it
     * came: when the switch is off, HushGram is paused or the settings aren't ready. Never throws.
     */
    public static int barVisibility(int visibility) {
        try {
            HookStatus.invoked(FamilyNames.REELS_TAB);
            if (visibility == View.GONE || !hidingLoneBar() || !oneTabLeft()) return visibility;
            HookStatus.counted(FamilyNames.REELS_TAB, LONE_BAR_HIDDEN);
            return View.GONE;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REELS_TAB, "lone tab bar", failure);
            return visibility;
        }
    }

    private static boolean hidingLoneBar() {
        return Utils.settingsReady() && Settings.HIDE_LONE_TAB_BAR.get();
    }

    /** Puts Home back on the bar as far as the hooks know, for tests. */
    static void forgetHomeForTests() {
        homeStandIn = null;
        shownBesideMessages = -1;
        shownMessages = false;
    }

    static boolean isReels(@Nullable Object tab) {
        return tab instanceof Enum && REELS.equals(((Enum<?>) tab).name());
    }

    /** Whether [tab] is Home or the feed switcher some accounts have as Home. */
    static boolean isHome(@Nullable Object tab) {
        if (!(tab instanceof Enum)) return false;
        String name = ((Enum<?>) tab).name();
        return HOME.equals(name) || HOME_SWITCHER.equals(name);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object home(Enum<?> reels) {
        return Enum.valueOf((Class) reels.getDeclaringClass(), HOME);
    }

    /** Home, from [any] tab's enum. */
    static Object homeOf(Enum<?> any) {
        return home(any);
    }

    /** The tab called [name], from [any] tab's enum. Throws if the enum has none. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Object named(Enum<?> any, String name) {
        return Enum.valueOf((Class) any.getDeclaringClass(), name);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object reelsOf(Enum<?> any) {
        return Enum.valueOf((Class) any.getDeclaringClass(), REELS);
    }

    /**
     * Whether a link meant to open its reel on the Reels tab opens it over Home instead: while Hide
     * the Reels tab or Favorites on the Reels tab sends a switch to that tab to Home, which would
     * leave the link's reel unopened. Counts each one. Off while paused or before settings are ready.
     */
    public static boolean linkOverHome() {
        if (!hiddenByName(REELS) && !favoritesInPlace()) return false;
        HookStatus.counted(FamilyNames.REELS_TAB, LINK_OVER_HOME);
        return true;
    }

    /** Whether a tap on the Reels tab opens Favorites on Home: the switch on, in a build that hooked Home's feed switch. */
    static boolean favoritesInPlace() {
        return Utils.settingsReady() && Settings.FAVORITES_ON_REELS_TAB.get() && PatchFamily.favoritesFeedInBuild();
    }

    private static boolean showing() {
        return Utils.settingsReady() && Settings.SHOW_REELS_TAB.get();
    }

    private static boolean showingMessages() {
        return Utils.settingsReady() && Settings.SHOW_MESSAGES_TAB.get();
    }

    private static boolean showingActivity() {
        return Utils.settingsReady() && Settings.SHOW_ACTIVITY_TAB.get();
    }
}
