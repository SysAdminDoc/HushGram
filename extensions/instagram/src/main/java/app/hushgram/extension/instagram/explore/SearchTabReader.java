/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import java.util.List;

/**
 * What the Hide the Explore grid patch fills in for Open Accounts first in search results (#1079):
 * the search results screen's own read of its row of tabs.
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
}
