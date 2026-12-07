/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import java.util.List;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for Open Accounts first in search results (#1079), a switch of the "Hide the Explore grid"
 * patch.
 *
 * <p>A keyword search opens its results on For you, the first of a row of tabs (For you, Accounts,
 * Reels, Audio and the rest). The results screen reads the tab to start on from what it was opened
 * with and hands it to its tab bar. The patch hands that number to {@link #startTab} first, with the
 * screen's holder of its tabs, and the screen starts on the tab it answers: the Accounts tab's place
 * with the switch on and Instagram about to start on its first tab. A screen opened on another tab
 * keeps it, and so does one coming back to the tab you left it on, since Instagram reads that from
 * somewhere else.
 *
 * <p>The patch fills {@link SearchTabReader} with the holder's list of tab kinds and its own read of
 * a kind's place, which already counts a right-to-left tab bar. The hook fails open: with the switch
 * off, HushGram paused, the settings not read yet, no Accounts tab or anything thrown, the screen
 * starts where Instagram meant it to.
 */
public final class SearchTabs {
    /** The Accounts tab's name in Instagram's enum of search result tabs, which Redex keeps. */
    static final String ACCOUNTS = "USERS";

    static final String OPENED = "search opened on Accounts";
    static final String START_TAB = "search start tab";

    private SearchTabs() {
    }

    /** What the results screen's tabs are to the hook: the patch fills these through the reader, and a test stands in. */
    interface Tabs {
        /** The kinds of tab [holder] shows, in Instagram's order, or null. */
        List<?> kinds(Object holder);

        /** The place in the tab bar [holder] gives a tab of [kind], or -1. */
        int index(Object holder, Object kind);
    }

    private static final Tabs READER = new Tabs() {
        @Override public List<?> kinds(Object holder) {
            return SearchTabReader.kinds(holder);
        }

        @Override public int index(Object holder, Object kind) {
            return SearchTabReader.index(holder, kind);
        }
    };

    /**
     * Injected right after the search results screen reads the tab it was asked to start on,
     * [stock], before it hands that to its tab bar. [holder] keeps the screen's tabs. Answers the
     * tab to start on. Never throws.
     */
    public static int startTab(int stock, Object holder) {
        return tabFor(stock, holder, READER);
    }

    static int tabFor(int stock, Object holder, Tabs read) {
        try {
            HookStatus.invoked(FamilyNames.EXPLORE_GRID);
            if (holder == null || !switchedOn()) return stock;
            List<?> kinds = read.kinds(holder);
            if (kinds == null || kinds.isEmpty()) return stock;
            if (stock != read.index(holder, kinds.get(0))) return stock;
            for (Object kind : kinds) {
                if (!(kind instanceof Enum) || !ACCOUNTS.equals(((Enum<?>) kind).name())) continue;
                int accounts = read.index(holder, kind);
                if (accounts < 0 || accounts == stock) return stock;
                HookStatus.counted(FamilyNames.EXPLORE_GRID, OPENED);
                Logger.printDebug(() -> "Search tabs: starting on Accounts, tab " + accounts + " in place of " + stock);
                return accounts;
            }
            return stock;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPLORE_GRID, START_TAB, failure);
            return stock;
        }
    }

    static boolean switchedOn() {
        return Utils.settingsReady() && Settings.SEARCH_ACCOUNTS_FIRST.get();
    }
}
