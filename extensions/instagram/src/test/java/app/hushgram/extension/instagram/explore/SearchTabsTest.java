/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Open Accounts first in search results (#1079): the tab a keyword search's results screen ends up
 * on, from the number Instagram read from the screen's arguments.
 *
 * <p>The screen here does what 458's set-up does: it asks the hook, hands the answer to its tab
 * controller, and the next frame lays the pager out. Its Accounts page is one of 458's grid pages,
 * whose selected handler reads a grid the page only sets once it's made, so showing Accounts before
 * the pager's first layout throws the way 458 crashed.
 */
@RunWith(RobolectricTestRunner.class)
public class SearchTabsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** Stands in for Instagram's enum of search result tabs, which Redex keeps the names of. */
    enum Kind { FOR_YOU, USERS, AUDIO, HASHTAGS, PLACES }

    /** Stands in for the screen's holder of its tabs, with its pager, which starts on For you's page. */
    static final class Screen {
        final List<?> kinds;
        final boolean rightToLeft;
        final View pager;
        final List<Integer> selected = new ArrayList<>();
        int current;
        int reads;

        Screen(List<?> kinds, boolean rightToLeft, View pager) {
            this.kinds = kinds;
            this.rightToLeft = rightToLeft;
            this.pager = pager;
            current = kinds == null || kinds.isEmpty() ? 0 : place(kinds.get(0));
        }

        /** The holder's own kind-to-place read, which counts a right-to-left bar. */
        int place(Object kind) {
            int at = kinds.indexOf(kind);
            if (at < 0 || !rightToLeft) return at;
            return kinds.size() - 1 - at;
        }

        /** The tab controller showing [tab], as the screen's set-up and a tap on the tab bar do. */
        void show(int tab) {
            if (tab != current && !pager.isLaidOut() && kindAt(tab) == Kind.USERS) {
                throw new IllegalStateException("lateinit property grid has not been initialized");
            }
            current = tab;
        }

        private Object kindAt(int tab) {
            if (kinds == null || tab < 0 || tab >= kinds.size()) return null;
            return kinds.get(rightToLeft ? kinds.size() - 1 - tab : tab);
        }
    }

    /** Stands in for the reader the patch fills. */
    static class Reads implements SearchTabs.Tabs {
        public List<?> kinds(Object holder) {
            ((Screen) holder).reads++;
            return ((Screen) holder).kinds;
        }

        public int index(Object holder, Object kind) {
            return ((Screen) holder).place(kind);
        }

        public Object pager(Object holder) {
            return ((Screen) holder).pager;
        }

        public int current(Object holder) {
            return ((Screen) holder).current;
        }

        public void select(Object holder, int tab) {
            Screen screen = (Screen) holder;
            screen.selected.add(tab);
            screen.show(tab);
        }
    }

    private static final Reads READS = new Reads();

    private ActivityController<Activity> controller;
    private FrameLayout root;

    @Before public void start() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.SEARCH_ACCOUNTS_FIRST.resetToDefault();
        HookStatus.clear();
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        root = new FrameLayout(controller.get());
        controller.get().setContentView(root, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        settle();
    }

    @After public void restore() {
        Settings.SEARCH_ACCOUNTS_FIRST.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    private static void settle() {
        for (int i = 0; i < 4; i++) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20));
    }

    /** A results screen just made: its pager is on the window, waiting for its first layout. */
    private Screen screen(List<?> kinds, boolean rightToLeft) {
        FrameLayout pager = new FrameLayout(controller.get());
        root.addView(pager, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return new Screen(kinds, rightToLeft, pager);
    }

    private Screen searchTabs() {
        return screen(Arrays.asList(Kind.FOR_YOU, Kind.USERS, Kind.AUDIO, Kind.HASHTAGS, Kind.PLACES), false);
    }

    /** The screen's set-up with the hook in it, then its first frames: answers the tab it ends up on. */
    private static int open(int stock, Screen screen, SearchTabs.Tabs read) {
        int answer = SearchTabs.tabFor(stock, screen, read);
        screen.show(answer);
        settle();
        return screen.current;
    }

    private static long opened() {
        return HookStatus.count(FamilyNames.EXPLORE_GRID, SearchTabs.OPENED);
    }

    /** It starts off, and off the screen starts on For you as Instagram meant, through the entry the patch calls too. */
    @Test public void offByDefaultStartsWhereInstagramMeant() {
        assertFalse(Settings.SEARCH_ACCOUNTS_FIRST.get());
        Screen tabs = searchTabs();
        assertEquals(0, open(0, tabs, READS));
        assertEquals("off reads nothing of the screen", 0, tabs.reads);
        assertEquals(0, SearchTabs.startTab(0, tabs));
        assertEquals(3, SearchTabs.startTab(3, tabs));
        settle();
        assertEquals(Collections.emptyList(), tabs.selected);
        assertEquals(0, opened());
    }

    /** On, a keyword search ends up on Accounts, with no crash on the way (the 458 crash in #1079). */
    @Test public void onOpensAKeywordSearchOnAccounts() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        Screen tabs = searchTabs();
        assertEquals(1, open(0, tabs, READS));
        assertEquals(Collections.singletonList(1), tabs.selected);
        assertEquals(1, opened());
        assertTrue(HookStatus.missing(FamilyNames.EXPLORE_GRID).toString(), HookStatus.missing(FamilyNames.EXPLORE_GRID).isEmpty());
    }

    /** The set-up gets For you back, and Accounts is shown only once the pager has laid out. */
    @Test public void accountsWaitsForThePagersFirstLayout() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        Screen tabs = searchTabs();
        assertEquals(0, SearchTabs.tabFor(0, tabs, READS));
        tabs.show(0);
        assertEquals("nothing shown before the layout", Collections.emptyList(), tabs.selected);
        assertEquals(0, opened());
        settle();
        assertTrue(tabs.pager.isLaidOut());
        assertEquals(1, tabs.current);
        assertEquals(Collections.singletonList(1), tabs.selected);
        assertEquals(1, opened());
    }

    /** A pager laid out already when the hook runs gets Accounts on the next step, not inside the set-up. */
    @Test public void aPagerLaidOutAlreadyShowsAccountsOnTheNextStep() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        Screen tabs = searchTabs();
        settle();
        assertTrue(tabs.pager.isLaidOut());
        assertEquals(0, SearchTabs.tabFor(0, tabs, READS));
        tabs.show(0);
        assertEquals(Collections.emptyList(), tabs.selected);
        settle();
        assertEquals(1, tabs.current);
        assertEquals(Collections.singletonList(1), tabs.selected);
    }

    /** Accounts is shown once: a tab picked after it stays through later layouts. */
    @Test public void accountsIsShownOnceAndATabPickedAfterStays() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        Screen tabs = searchTabs();
        assertEquals(1, open(0, tabs, READS));
        tabs.show(2);
        tabs.pager.requestLayout();
        settle();
        tabs.pager.layout(0, 0, 10, 10);
        settle();
        assertEquals(2, tabs.current);
        assertEquals(Collections.singletonList(1), tabs.selected);
        assertEquals(1, opened());
    }

    /** A tab the pager moved to before Accounts could show (picked, or put back by Instagram) stays. */
    @Test public void aTabShownFirstKeepsIt() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        Screen tabs = searchTabs();
        assertEquals(0, SearchTabs.tabFor(0, tabs, READS));
        tabs.show(0);
        tabs.show(3);
        settle();
        assertEquals(3, tabs.current);
        assertEquals(Collections.emptyList(), tabs.selected);
        assertEquals(0, opened());
    }

    /** A screen closed before its pager lays out shows nothing. */
    @Test public void aScreenClosedFirstShowsNothing() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        Screen tabs = searchTabs();
        assertEquals(0, SearchTabs.tabFor(0, tabs, READS));
        tabs.show(0);
        root.removeView(tabs.pager);
        settle();
        assertEquals(Collections.emptyList(), tabs.selected);
        assertEquals(0, opened());
    }

    /** A screen asked to open on another tab (a tag's or a place's search) keeps it, Accounts included. */
    @Test public void aScreenOpenedOnAnotherTabKeepsIt() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        for (int stock : new int[] {2, 4, 1}) {
            Screen tabs = searchTabs();
            assertEquals(stock, SearchTabs.tabFor(stock, tabs, READS));
            settle();
            assertEquals("opened on " + stock, Collections.emptyList(), tabs.selected);
        }
        assertEquals(0, opened());
    }

    /** A right-to-left bar puts For you last: that's the first tab, and Accounts' place is the holder's own answer. */
    @Test public void aRightToLeftBarCountsFromItsOwnEnd() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        List<?> kinds = searchTabs().kinds;
        Screen tabs = screen(kinds, true);
        assertEquals(3, open(4, tabs, READS));
        assertEquals(Collections.singletonList(3), tabs.selected);
        Screen places = screen(kinds, true);
        assertEquals("0 is Places there, not For you", 0, open(0, places, READS));
        assertEquals(Collections.emptyList(), places.selected);
        assertEquals(1, opened());
    }

    /** A results screen with no Accounts tab, or tabs that aren't Instagram's enum, starts where it meant to. */
    @Test public void noAccountsTabKeepsTheTab() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        assertEquals(0, open(0, screen(Arrays.asList(Kind.FOR_YOU, Kind.AUDIO, Kind.HASHTAGS), false), READS));
        assertEquals(0, open(0, screen(Arrays.asList("FOR_YOU", "USERS"), false), READS));
        assertEquals(0, open(0, screen(Collections.emptyList(), false), READS));
        assertEquals(0, open(0, screen(null, false), READS));
        assertEquals(0, SearchTabs.tabFor(0, null, READS));
        assertEquals(1, SearchTabs.tabFor(1, null, READS));
        settle();
        assertEquals(0, opened());
    }

    /** A holder placing Accounts nowhere, or where the first tab already is, changes nothing. */
    @Test public void anAccountsTabWithNoPlaceKeepsTheTab() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        Reads nowhere = new Reads() {
            @Override public int index(Object holder, Object kind) {
                return kind == Kind.USERS ? -1 : super.index(holder, kind);
            }
        };
        Screen tabs = searchTabs();
        assertEquals(0, open(0, tabs, nowhere));
        Reads same = new Reads() {
            @Override public int index(Object holder, Object kind) {
                return 0;
            }
        };
        Screen again = searchTabs();
        assertEquals(0, open(0, again, same));
        assertEquals(Collections.emptyList(), tabs.selected);
        assertEquals(Collections.emptyList(), again.selected);
        assertEquals(0, opened());
    }

    /** Paused, a saved switch reads off and the screen starts on For you. */
    @Test public void pausedStartsWhereInstagramMeant() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.SEARCH_ACCOUNTS_FIRST.get());
        assertTrue(Settings.SEARCH_ACCOUNTS_FIRST.savedValue());
        assertEquals(0, open(0, searchTabs(), READS));
        assertEquals(0, opened());
    }

    /** Before the settings can be read, the screen starts where Instagram meant, and nothing reads them. */
    @Test public void beforeTheSettingsAreReadyStartsWhereInstagramMeant() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        Screen tabs = searchTabs();
        List<Integer> answers = new ArrayList<>();
        SettingsContextRule.beforeThePauseIsDecided(() -> answers.add(SearchTabs.tabFor(0, tabs, READS)));
        assertEquals(Collections.singletonList(0), answers);
        settle();
        assertEquals(0, tabs.reads);
        assertEquals(Collections.emptyList(), tabs.selected);
    }

    /** A read that throws starts the screen where Instagram meant, and the report names the hook. */
    @Test public void aThrowingReadFailsOpenAndIsReported() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        Reads broken = new Reads() {
            @Override public List<?> kinds(Object holder) {
                throw new ClassCastException("Holder cannot be cast to Tabs");
            }
        };
        assertEquals(0, open(0, searchTabs(), broken));
        String missing = HookStatus.missing(FamilyNames.EXPLORE_GRID).toString();
        assertTrue(missing, missing.contains("'" + SearchTabs.START_TAB + "'"));
        assertEquals(0, opened());
    }

    /** Instagram's tab call throwing when Accounts is shown leaves the screen where it was, and is reported. */
    @Test public void aThrowingTabCallIsCaughtAndReported() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        Reads refusing = new Reads() {
            @Override public void select(Object holder, int tab) {
                throw new IllegalStateException("no page " + tab);
            }
        };
        assertEquals(0, open(0, searchTabs(), refusing));
        String missing = HookStatus.missing(FamilyNames.EXPLORE_GRID).toString();
        assertTrue(missing, missing.contains("'" + SearchTabs.START_TAB + "'"));
        assertEquals(0, opened());
    }

    /** On a build the patch couldn't read, the reader stays a stub and the entry starts where Instagram meant. */
    @Test public void anUnfilledReaderStartsWhereInstagramMeant() {
        Settings.SEARCH_ACCOUNTS_FIRST.save(true);
        assertEquals(0, SearchTabs.startTab(0, searchTabs()));
        assertEquals(2, SearchTabs.startTab(2, searchTabs()));
        settle();
        assertEquals(0, opened());
        assertTrue(HookStatus.missing(FamilyNames.EXPLORE_GRID).toString(), HookStatus.missing(FamilyNames.EXPLORE_GRID).isEmpty());
    }
}
