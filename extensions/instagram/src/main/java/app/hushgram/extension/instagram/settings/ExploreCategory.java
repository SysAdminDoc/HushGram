/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.category;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.toggle;

import android.content.Context;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;

import java.util.Set;

import app.hushgram.extension.shared.L10n;

/** Builds the Explore category of HushGram settings. */
final class ExploreCategory {
    private ExploreCategory() { }

    static void add(HushgramPreferenceFragment page, PreferenceScreen screen, Context context, Set<PatchFamily> build) {
        if (build.contains(PatchFamily.EXPLORE_GRID) || build.contains(PatchFamily.RECENT_SEARCHES)
                || build.contains(PatchFamily.ALL_RECENT_SEARCHES) || build.contains(PatchFamily.EXPLORE_MENU)
                || build.contains(PatchFamily.FULL_SCREEN_BARS) || build.contains(PatchFamily.SEARCH_MAP)) {
            PreferenceCategory explore = category(screen, L10n.t("Explore"), SettingsIcons.EXPLORE,
                    L10n.t("Search, suggestions and the Explore grid."));
            if (build.contains(PatchFamily.EXPLORE_GRID)) {
                explore.addPreference(toggle(context, Settings.HIDE_EXPLORE_GRID, L10n.t("Hide the Explore grid"),
                        L10n.t("Hides the grid of posts and reels under the Search tab's bar. Search, recent "
                                + "searches and results stay.")));
                explore.addPreference(toggle(context, Settings.HIDE_SEARCH_SUGGESTIONS,
                        L10n.t("Hide suggested accounts in search"),
                        L10n.t("Leaves the Suggested for you accounts out of what shows when you tap the search "
                                + "bar. Recent searches stay.")));
                explore.addPreference(toggle(context, Settings.HIDE_SEARCH_RECOMMENDATIONS,
                        L10n.t("Hide You may also like in search"),
                        L10n.t("Leaves out the You may also like posts Instagram adds below your search results. "
                                + "The results you searched for stay.")));
                explore.addPreference(toggle(context, Settings.HIDE_EXPLORE_TALL_REELS,
                        L10n.t("Hide tall reels in Explore"),
                        L10n.t("Leaves the reels that take up two rows out of the Explore grid, with the few posts "
                                + "beside each one. Pull down on Explore to refresh it.")));
                explore.addPreference(toggle(context, Settings.HIDE_EXPLORE_WIDE_VIDEOS,
                        L10n.t("Hide wide videos in Explore"),
                        L10n.t("Leaves the wide, horizontal videos out of the Explore grid, and the rest of the grid "
                                + "closes up. Pull down on Explore to refresh it.")));
                explore.addPreference(toggle(context, Settings.FILTER_SEARCH_BY_DATE,
                        L10n.t("Filter search results by date"),
                        L10n.t("Keeps only the search results posted from the From day through the To day, both "
                                + "today to start. It filters what Instagram sent back, so a search can show few posts "
                                + "or none.")));
                explore.addPreference(page.searchDateRow(context, Settings.SEARCH_DATE_FROM, L10n.t("From")));
                explore.addPreference(page.searchDateRow(context, Settings.SEARCH_DATE_TO, L10n.t("To")));
                if (PatchFamily.searchDateButtonInBuild()) {
                    explore.addPreference(toggle(context, Settings.SEARCH_DATE_BUTTON,
                            L10n.t("Date button on search results"),
                            L10n.t("Puts a calendar button at the top of search results. Pick the From and To days "
                                    + "there to turn on Filter search results by date, or Any date to turn it off.")));
                }
                explore.addPreference(toggle(context, Settings.SEARCH_ACCOUNTS_FIRST,
                        L10n.t("Open Accounts first in search results"),
                        L10n.t("Search results open on the Accounts tab in place of For you. The other tabs stay a "
                                + "tap away.")));
            }
            if (build.contains(PatchFamily.RECENT_SEARCHES)) {
                explore.addPreference(toggle(context, Settings.DONT_SAVE_RECENT_SEARCHES,
                        L10n.t("Don't save recent searches"),
                        L10n.t("What you open from search stays out of Recent, in the app and on Instagram's side. "
                                + "Searches already there stay until you clear them.")));
                explore.addPreference(toggle(context, Settings.SEARCH_ON_SUBMIT,
                        L10n.t("Search only when I tap search"),
                        L10n.t("What you type isn't sent to Instagram letter by letter, so no suggestions come up "
                                + "while you type. Tap search on the keyboard for results.")));
            }
            if (build.contains(PatchFamily.ALL_RECENT_SEARCHES)) {
                explore.addPreference(toggle(context, Settings.SHOW_ALL_RECENT_SEARCHES,
                        L10n.t("Show all recent searches"),
                        L10n.t("Lists every recent search under the search bar, not just the first few. See all and "
                                + "the x on each row work as before.")));
                if (PatchFamily.searchRecentStoriesInBuild()) {
                    explore.addPreference(toggle(context, Settings.HIDE_SEARCH_RECENT_STORIES,
                            L10n.t("Hide Recent stories in Search"),
                            L10n.t("Takes the Recent row of story circles off Search before you type, header and all. "
                                    + "Recent searches shown as a list stay.")));
                }
            }
            if (build.contains(PatchFamily.EXPLORE_MENU)) {
                explore.addPreference(toggle(context, Settings.EXPLORE_WITHOUT_PERSONALIZATION,
                        L10n.t("Explore without personalization"),
                        L10n.t("Explore asks for the grid that isn't personalized every time it opens, and stays "
                                + "on it past ten minutes. Instagram only promises that grid in the EU.")));
                explore.addPreference(toggle(context, Settings.HIDE_EXPLORE_MENU,
                        L10n.t("Hide Explore's personalized menu"),
                        L10n.t("Hides the top bar button that switches Explore's personalization, where Instagram "
                                + "shows it (in the EU).")));
            }
            if (build.contains(PatchFamily.SEARCH_MAP)) {
                explore.addPreference(toggle(context, Settings.SEARCH_MAP_BUTTON, L10n.t("Map button on Search"),
                        L10n.t("Adds a map button to the Search tab's top bar. It opens Instagram's own map, where you "
                                + "can search for a place and see posts from around it.")));
                explore.addPreference(toggle(context, Settings.SEARCH_BOX_ROOM, L10n.t("Room above the search bar"),
                        L10n.t("Moves the search bar on Search down to the middle of the bar it sits in, so it has room "
                                + "under the status bar and barely moves when you tap it.")));
            }
            if (build.contains(PatchFamily.FULL_SCREEN_BARS)) {
                explore.addPreference(toggle(context, Settings.FULL_SCREEN_EXPLORE, L10n.t("Full screen Explore"),
                        L10n.t("Hides the status bar and the navigation bar while Explore shows. Swipe in from the "
                                + "edge to bring them back for a moment.")));
            }
        }
    }
}
