/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import android.view.View;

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
 * with and hands it to its tab controller. The patch hands that number to {@link #startTab} first,
 * with the screen's holder of its tabs. With the switch on and Instagram about to start on its first
 * tab, the hook still answers that tab, and shows Accounts once the screen's pager has laid out its
 * pages, through the controller's own call for showing a tab. Answering Accounts straight away
 * crashed 458 on every keyword search: the pager isn't laid out yet at that point, so the controller
 * ran Accounts' selected handler on a page it hadn't made yet.
 *
 * <p>A screen opened on another tab keeps it, and so does one coming back to the tab you left it on,
 * since Instagram reads that from somewhere else. Accounts shows once per opening, and only if the
 * pager is still on the tab the screen started on, so a tab you picked first, or one Instagram put
 * back, stays.
 *
 * <p>The patch fills {@link SearchTabReader} with the holder's list of tab kinds, its own read of a
 * kind's place (which already counts a right-to-left tab bar), the controller's pager, the page it
 * shows, and its call showing a tab. The hook fails open: with the switch off, HushGram paused, the
 * settings not read yet, no Accounts tab or anything thrown, the screen stays where Instagram meant.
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

        /** The pager showing [holder]'s tabs, or null. */
        Object pager(Object holder);

        /** The tab [holder]'s pager shows now. */
        int current(Object holder);

        /** Has [holder]'s tab controller show tab [tab], the way Instagram moves between its tabs. */
        void select(Object holder, int tab);
    }

    private static final Tabs READER = new Tabs() {
        @Override public List<?> kinds(Object holder) {
            return SearchTabReader.kinds(holder);
        }

        @Override public int index(Object holder, Object kind) {
            return SearchTabReader.index(holder, kind);
        }

        @Override public Object pager(Object holder) {
            return SearchTabReader.pager(holder);
        }

        @Override public int current(Object holder) {
            return SearchTabReader.current(holder);
        }

        @Override public void select(Object holder, int tab) {
            SearchTabReader.select(holder, tab);
        }
    };

    /**
     * Injected right after the search results screen reads the tab it was asked to start on,
     * [stock], before it hands that to its tab controller. [holder] keeps the screen's tabs. Answers
     * [stock], and with the switch on has Accounts shown once the pager has laid out. Never throws.
     */
    public static int startTab(int stock, Object holder) {
        return tabFor(stock, holder, READER);
    }

    static int tabFor(int stock, Object holder, Tabs read) {
        try {
            HookStatus.invoked(FamilyNames.EXPLORE_GRID);
            if (holder == null || !switchedOn()) return stock;
            int accounts = accountsTab(stock, holder, read);
            if (accounts < 0) return stock;
            Object pager = read.pager(holder);
            if (pager instanceof View) showOnceLaidOut((View) pager, holder, stock, accounts, read);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPLORE_GRID, START_TAB, failure);
        }
        return stock;
    }

    /** The Accounts tab's place when [holder] is about to start on its first tab, [stock], or -1. */
    private static int accountsTab(int stock, Object holder, Tabs read) {
        List<?> kinds = read.kinds(holder);
        if (kinds == null || kinds.isEmpty()) return -1;
        if (stock != read.index(holder, kinds.get(0))) return -1;
        for (Object kind : kinds) {
            if (!(kind instanceof Enum) || !ACCOUNTS.equals(((Enum<?>) kind).name())) continue;
            int accounts = read.index(holder, kind);
            return accounts < 0 || accounts == stock ? -1 : accounts;
        }
        return -1;
    }

    /**
     * Shows [accounts] on the step after [pager]'s first layout, by then the pager has made its
     * pages, or on the next step when it has laid out already. Once, whatever else lays it out.
     */
    private static void showOnceLaidOut(View pager, Object holder, int stock, int accounts, Tabs read) {
        Runnable show = new Runnable() {
            private boolean shown;

            @Override public void run() {
                if (shown) return;
                shown = true;
                show(pager, holder, stock, accounts, read);
            }
        };
        if (pager.isLaidOut() && !pager.isLayoutRequested()) {
            pager.post(show);
            return;
        }
        pager.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                                 int oldLeft, int oldTop, int oldRight, int oldBottom) {
                view.removeOnLayoutChangeListener(this);
                view.post(show);
            }
        });
    }

    private static void show(View pager, Object holder, int stock, int accounts, Tabs read) {
        try {
            if (!pager.isAttachedToWindow()) return;
            // A tab picked before this ran, or one Instagram put back, stays.
            if (read.current(holder) != stock) return;
            read.select(holder, accounts);
            HookStatus.counted(FamilyNames.EXPLORE_GRID, OPENED);
            Logger.printDebug(() -> "Search tabs: showing Accounts, tab " + accounts + " in place of " + stock);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPLORE_GRID, START_TAB, failure);
        }
    }

    static boolean switchedOn() {
        return Utils.settingsReady() && Settings.SEARCH_ACCOUNTS_FIRST.get();
    }
}
