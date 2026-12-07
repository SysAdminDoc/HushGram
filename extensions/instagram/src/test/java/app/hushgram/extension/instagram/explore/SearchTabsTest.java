/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Open Accounts first in search results (#1079): the tab a keyword search's results screen starts on,
 * as the hook answers it for the number Instagram read from the screen's arguments.
 */
@RunWith(RobolectricTestRunner.class)
public class SearchTabsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** Stands in for Instagram's enum of search result tabs, which Redex keeps the names of. */
    enum Kind { FOR_YOU, USERS, AUDIO, HASHTAGS, PLACES }

    /** Stands in for the screen's holder of its tabs: the kinds it shows, and whether the bar runs right to left. */
    static final class Holder {
        final List<?> kinds;
        final boolean rightToLeft;
        int reads;

        Holder(List<?> kinds, boolean rightToLeft) {
            this.kinds = kinds;
            this.rightToLeft = rightToLeft;
        }
    }

    /** Stands in for the reader the patch fills: the holder's list, and its kind-to-place read, which counts a right-to-left bar. */
    private static final SearchTabs.Tabs TABS = new SearchTabs.Tabs() {
        @Override public List<?> kinds(Object holder) {
            ((Holder) holder).reads++;
            return ((Holder) holder).kinds;
        }

        @Override public int index(Object holder, Object kind) {
            Holder tabs = (Holder) holder;
            int at = tabs.kinds.indexOf(kind);
            if (at < 0 || !tabs.rightToLeft) return at;
            return tabs.kinds.size() - 1 - at;
        }
    };

    private static Holder searchTabs() {
        return new Holder(Arrays.asList(Kind.FOR_YOU, Kind.USERS, Kind.AUDIO, Kind.HASHTAGS, Kind.PLACES), false);
    }

    @Before public void start() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.SEARCH_ACCOUNTS_FIRST.resetToDefault();
        HookStatus.clear();
    }

    @After public void restore() {
        Settings.SEARCH_ACCOUNTS_FIRST.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    private static long opened() {
        return HookStatus.count(FamilyNames.EXPLORE_GRID, SearchTabs.OPENED);
    }

    /** It starts off, and off the screen starts on For you as Instagram meant, through the entry the patch calls too. */
    @Test public void offByDefaultStartsWhereInstagramMeant() {
        assertFalse(Settings.SEARCH_ACCOUNTS_FIRST.get());
        Holder tabs = searchTabs();
        assertEquals(0, SearchTabs.tabFor(0, tabs, TABS));
        assertEquals("off reads nothing of the screen", 0, tabs.reads);
        assertEquals(0, SearchTabs.startTab(0, tabs));
        assertEquals(3, SearchTabs.startTab(3, tabs));
        assertEquals(0, opened());
    }

    /** On, a screen about to start on its first tab starts on Accounts, and that's counted. */
    @Test public void onStartsOnAccountsInPlaceOfForYou() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        assertEquals(1, SearchTabs.tabFor(0, searchTabs(), TABS));
        assertEquals(1, opened());
        assertTrue(HookStatus.missing(FamilyNames.EXPLORE_GRID).toString(), HookStatus.missing(FamilyNames.EXPLORE_GRID).isEmpty());
    }

    /** A screen asked to open on another tab (a tag's or a place's search) keeps it, Accounts included. */
    @Test public void aScreenOpenedOnAnotherTabKeepsIt() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        assertEquals(2, SearchTabs.tabFor(2, searchTabs(), TABS));
        assertEquals(4, SearchTabs.tabFor(4, searchTabs(), TABS));
        assertEquals(1, SearchTabs.tabFor(1, searchTabs(), TABS));
        assertEquals(0, opened());
    }

    /** A right-to-left bar puts For you last: that's the first tab, and Accounts' place is the holder's own answer. */
    @Test public void aRightToLeftBarCountsFromItsOwnEnd() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        Holder tabs = new Holder(searchTabs().kinds, true);
        assertEquals(3, SearchTabs.tabFor(4, tabs, TABS));
        assertEquals("0 is Places there, not For you", 0, SearchTabs.tabFor(0, tabs, TABS));
        assertEquals(1, opened());
    }

    /** A results screen with no Accounts tab, or tabs that aren't Instagram's enum, starts where it meant to. */
    @Test public void noAccountsTabKeepsTheTab() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        assertEquals(0, SearchTabs.tabFor(0, new Holder(Arrays.asList(Kind.FOR_YOU, Kind.AUDIO, Kind.HASHTAGS), false), TABS));
        assertEquals(0, SearchTabs.tabFor(0, new Holder(Arrays.asList("FOR_YOU", "USERS"), false), TABS));
        assertEquals(0, SearchTabs.tabFor(0, new Holder(Collections.emptyList(), false), TABS));
        assertEquals(0, SearchTabs.tabFor(0, new Holder(null, false), TABS));
        assertEquals(0, SearchTabs.tabFor(0, null, TABS));
        assertEquals(1, SearchTabs.tabFor(1, null, TABS));
        assertEquals(0, opened());
    }

    /** A holder placing Accounts nowhere, or where the first tab already is, changes nothing. */
    @Test public void anAccountsTabWithNoPlaceKeepsTheTab() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        Holder tabs = searchTabs();
        SearchTabs.Tabs nowhere = new SearchTabs.Tabs() {
            @Override public List<?> kinds(Object holder) {
                return tabs.kinds;
            }

            @Override public int index(Object holder, Object kind) {
                return kind == Kind.USERS ? -1 : TABS.index(holder, kind);
            }
        };
        assertEquals(0, SearchTabs.tabFor(0, tabs, nowhere));
        SearchTabs.Tabs same = new SearchTabs.Tabs() {
            @Override public List<?> kinds(Object holder) {
                return tabs.kinds;
            }

            @Override public int index(Object holder, Object kind) {
                return 0;
            }
        };
        assertEquals(0, SearchTabs.tabFor(0, tabs, same));
        assertEquals(0, opened());
    }

    /** Paused, a saved switch reads off and the screen starts on For you. */
    @Test public void pausedStartsWhereInstagramMeant() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.SEARCH_ACCOUNTS_FIRST.get());
        assertTrue(Settings.SEARCH_ACCOUNTS_FIRST.savedValue());
        assertEquals(0, SearchTabs.tabFor(0, searchTabs(), TABS));
        assertEquals(0, opened());
    }

    /** Before the settings can be read, the screen starts where Instagram meant, and nothing reads them. */
    @Test public void beforeTheSettingsAreReadyStartsWhereInstagramMeant() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        Holder tabs = searchTabs();
        List<Integer> answers = new ArrayList<>();
        SettingsContextRule.beforeThePauseIsDecided(() -> answers.add(SearchTabs.tabFor(0, tabs, TABS)));
        assertEquals(Collections.singletonList(0), answers);
        assertEquals(0, tabs.reads);
    }

    /** A read that throws starts the screen where Instagram meant, and the report names the hook. */
    @Test public void aThrowingReadFailsOpenAndIsReported() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        SearchTabs.Tabs broken = new SearchTabs.Tabs() {
            @Override public List<?> kinds(Object holder) {
                throw new ClassCastException("Holder cannot be cast to Tabs");
            }

            @Override public int index(Object holder, Object kind) {
                return 1;
            }
        };
        assertEquals(0, SearchTabs.tabFor(0, searchTabs(), broken));
        String missing = HookStatus.missing(FamilyNames.EXPLORE_GRID).toString();
        assertTrue(missing, missing.contains("'" + SearchTabs.START_TAB + "'"));
        assertEquals(0, opened());
    }

    /** On a build the patch couldn't read, the reader stays a stub and the entry starts where Instagram meant. */
    @Test public void anUnfilledReaderStartsWhereInstagramMeant() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        assertEquals(0, SearchTabs.startTab(0, searchTabs()));
        assertEquals(2, SearchTabs.startTab(2, searchTabs()));
        assertEquals(0, opened());
        assertTrue(HookStatus.missing(FamilyNames.EXPLORE_GRID).toString(), HookStatus.missing(FamilyNames.EXPLORE_GRID).isEmpty());
    }
}
