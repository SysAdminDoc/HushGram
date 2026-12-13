/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import java.util.List;

/**
 * What the Hide the Explore grid patch fills in for Open Accounts first in search results (#1079):
 * the search results screen's own read of its row of tabs, its pager, and its way of showing a tab.
 *
 * <p>Apart from {@link SearchTabs} for the reason SearchDateReader is: a stub the phone's verifier
 * refused would take the class the results screen calls down with it. Only SearchTabs reaches this
 * class, inside its try.
 */
final class SearchTabReader {
    private SearchTabReader() { }

    /** Filled in by the patch: the kinds of tab [holder] shows, in Instagram's order, or null. */
    static List<?> kinds(Object holder) {
        return null;
    }

    /** Filled in by the patch: the place in the tab bar [holder] gives a tab of [kind], or -1. */
    static int index(Object holder, Object kind) {
        return -1;
    }

    /** Filled in by the patch: the pager showing [holder]'s tabs, or null. */
    static Object pager(Object holder) {
        return null;
    }

    /** Filled in by the patch: the tab [holder]'s pager shows now, or -1. */
    static int current(Object holder) {
        return -1;
    }

    /** Filled in by the patch: has [holder]'s tab controller show tab [tab], the way a tap on the tab bar does. */
    static void select(Object holder, int tab) {
    }
}
