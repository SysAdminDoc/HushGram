/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.StoryTimeSettingsTest.sectionOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.view.View;
import android.widget.LinearLayout;

import com.instagram.common.session.UserSession;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import app.hushgram.extension.instagram.feed.FavoritesFeedForTests;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * The tab long press that opens Instagram's Saved page (discussion #988): the chosen tab starts the screen the
 * bookmark on a profile starts, for the signed-in account, and every other tab, the choice off, Pause, a screen
 * with no session and a build without the Saved screen keep Instagram's own action. Favorites, earlier in the
 * order, wins the tab both name. The row is the last one on the Tab bar page.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@SuppressWarnings("deprecation")
public class SavedTabLongPressTest {
    enum Tab { FEED, SEARCH, CLIPS, DIRECT, PROFILE }

    private static final String SAVED_SCREEN = "com.instagram.save.urlhandlers.saved.SavedUrlHandlerActivity";

    /** Instagram's main screen, holding the signed-in account in a field named however the build names it. */
    public static class SignedIn extends Activity {
        private final UserSession A06 = new UserSession("token-988");
    }

    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();
    private ActivityController<? extends Activity> controller;
    private Activity activity;
    private LinearLayout bar;
    private View search;
    private View profile;
    private final AtomicInteger stockSearch = new AtomicInteger();
    private final AtomicInteger stockProfile = new AtomicInteger();

    @Before public void setUp() {
        PauseForTests.resume();
        BaseSettings.PAUSED.save(false);
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REELS_TAB);
        SettingsEntry.onClosedByUser();
        NavigationSettings.forgetTabsForTests();
        Settings.NAVIGATION_SETTINGS_TARGET.save(NavigationTarget.OFF);
        Settings.QUALITY_TAB_TARGET.save(NavigationTarget.OFF);
        Settings.GHOST_TAB_TARGET.save(NavigationTarget.OFF);
        Settings.SAVED_PROFILES_TAB_TARGET.save(NavigationTarget.OFF);
        Settings.FAVORITES_TAB_TARGET.save(NavigationTarget.OFF);
        Settings.SAVED_TAB_TARGET.save(NavigationTarget.SEARCH);
        shadowOf(RuntimeEnvironment.getApplication().getPackageManager()).addActivityIfNotPresent(savedScreen());
        start(SignedIn.class);
    }

    @After public void tearDown() throws Exception {
        if (controller != null) controller.close();
        shadowOf(RuntimeEnvironment.getApplication().getPackageManager()).removeActivity(savedScreen());
        FavoritesFeedForTests.reset();
        PatchFamily.inBuildForTests = null;
        PatchFamily.favoritesFeedForTests = null;
        PauseForTests.resume();
        SettingsEntry.onClosedByUser();
        NavigationSettings.forgetTabsForTests();
        Settings.NAVIGATION_SETTINGS_TARGET.resetToDefault();
        Settings.QUALITY_TAB_TARGET.resetToDefault();
        Settings.GHOST_TAB_TARGET.resetToDefault();
        Settings.SAVED_PROFILES_TAB_TARGET.resetToDefault();
        Settings.FAVORITES_TAB_TARGET.resetToDefault();
        Settings.SAVED_TAB_TARGET.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        Utils.awaitBackgroundTasksForTests();
    }

    private static ComponentName savedScreen() {
        return new ComponentName(RuntimeEnvironment.getApplication().getPackageName(), SAVED_SCREEN);
    }

    /** Instagram's main screen of [type] with a bar holding Search and Profile, each with its own long press. */
    private void start(Class<? extends Activity> type) {
        if (controller != null) controller.close();
        NavigationSettings.forgetTabsForTests();
        controller = Robolectric.buildActivity(type).setup();
        controller.windowFocusChanged(true);
        activity = controller.get();
        bar = new LinearLayout(activity);
        activity.setContentView(bar);
        search = new View(activity);
        profile = new View(activity);
        addTab(search, Tab.SEARCH, stockSearch, 0);
        addTab(profile, Tab.PROFILE, stockProfile, 60);
    }

    /** Puts [button] on the bar at [left] as Instagram's tab [tab], whose own long press counts in [stock]. */
    private void addTab(View button, Tab tab, AtomicInteger stock, int left) {
        bar.addView(button, new LinearLayout.LayoutParams(60, 60));
        bar.layout(0, 0, 300, 100);
        button.layout(left, 0, left + 60, 60);
        button.setOnLongClickListener(NavigationSettings.remember(button, tab, view -> {
            stock.incrementAndGet();
            return true;
        }));
        NavigationSettings.bind(button, tab);
    }

    private void assertOpenedSaved() {
        Intent started = shadowOf(activity).getNextStartedActivity();
        assertNotNull("Saved was asked for", started);
        assertEquals(savedScreen(), started.getComponent());
        assertEquals("instagram://saved", String.valueOf(started.getData()));
        Bundle bundle = started.getBundleExtra("com.instagram.url.extra.BUNDLE");
        assertNotNull("the screen finishes at once without the router's bundle", bundle);
        assertEquals("token-988", bundle.getString("IgSessionManager.SESSION_TOKEN_KEY"));
        assertNull("one press, one screen", shadowOf(activity).getNextStartedActivity());
    }

    private void assertNothingOpened() {
        assertNull(shadowOf(activity).getNextStartedActivity());
    }

    @Test public void theChosenTabOpensSaved() {
        assertTrue(search.performLongClick());
        assertEquals("the tab's own hold waits", 0, stockSearch.get());
        assertOpenedSaved();
    }

    @Test public void anotherTabKeepsItsOwnAction() {
        assertTrue(profile.performLongClick());
        assertEquals(1, stockProfile.get());
        assertNothingOpened();
    }

    @Test public void offLeavesEveryTabAlone() {
        Settings.SAVED_TAB_TARGET.save(NavigationTarget.OFF);
        NavigationSettings.applyChoice();
        assertTrue(search.performLongClick());
        assertTrue(profile.performLongClick());
        assertEquals(1, stockSearch.get());
        assertEquals(1, stockProfile.get());
        assertNothingOpened();
    }

    @Test public void pausedHushGramLeavesTheTabAlone() {
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue(search.performLongClick());
        assertEquals(1, stockSearch.get());
        assertNothingOpened();
    }

    /** A screen holding no session can't name the account, so the tab does what it always did. */
    @Test public void aScreenWithNoSessionHandsThePressBack() {
        start(Activity.class);
        assertTrue(search.performLongClick());
        assertEquals(1, stockSearch.get());
        assertNothingOpened();
    }

    /** A build with no Saved screen by either name leaves the press to Instagram. */
    @Test public void withoutTheSavedScreenTheTabKeepsItsOwnAction() {
        shadowOf(activity.getPackageManager()).removeActivity(savedScreen());
        assertTrue(search.performLongClick());
        assertEquals(1, stockSearch.get());
        assertNothingOpened();
    }

    /** A choice moved in settings reaches the bar at once, and a bar Instagram builds again takes it too. */
    @Test public void aChoiceMovedInSettingsReachesTheBarAndOneBuiltAgain() {
        Settings.SAVED_TAB_TARGET.save(NavigationTarget.PROFILE);
        NavigationSettings.applyChoice();
        assertTrue(search.performLongClick());
        assertEquals("Search has its own hold back", 1, stockSearch.get());
        assertNothingOpened();
        assertTrue(profile.performLongClick());
        assertEquals("the account switcher waits", 0, stockProfile.get());
        assertOpenedSaved();

        // Instagram builds the bar again, as it does after a restart or a change of tabs.
        bar.removeAllViews();
        View newSearch = new View(activity);
        View newProfile = new View(activity);
        AtomicInteger stockNewSearch = new AtomicInteger();
        AtomicInteger stockNewProfile = new AtomicInteger();
        addTab(newSearch, Tab.SEARCH, stockNewSearch, 0);
        addTab(newProfile, Tab.PROFILE, stockNewProfile, 60);
        assertTrue(newSearch.performLongClick());
        assertEquals(1, stockNewSearch.get());
        assertNothingOpened();
        assertTrue(newProfile.performLongClick());
        assertEquals(0, stockNewProfile.get());
        assertOpenedSaved();
    }

    /**
     * Favorites comes before Saved in the order, so it takes the tab both name. A build where Favorites can't open
     * hands the same press on to Saved, not to Instagram.
     */
    @Test public void favoritesOnTheSameTabComesFirst() {
        List<Object[]> shown = new ArrayList<>();
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REELS_TAB, PatchFamily.FOLLOWING_FEED);
        FavoritesFeedForTests.use(shown);
        FavoritesFeedForTests.switchBuiltFor(activity);
        Settings.FAVORITES_TAB_TARGET.save(NavigationTarget.SEARCH);
        assertTrue(search.performLongClick());
        assertEquals("Favorites opened", 1, shown.size());
        assertSame(FavoritesFeedForTests.Feed.FAVORITES, shown.get(0)[1]);
        assertNothingOpened();

        PatchFamily.favoritesFeedForTests = false;
        assertTrue(search.performLongClick());
        assertEquals(1, shown.size());
        assertOpenedSaved();
        assertEquals(0, stockSearch.get());
    }

    /** The haptic answer is HushGram's while the press opens Saved, and Instagram's while paused. */
    @Test @Config(sdk = 37) public void theHapticIsInstagramsWheneverSavedIsNotOffered() {
        AtomicInteger asked = new AtomicInteger();
        View.OnLongClickListener own = new View.OnLongClickListener() {
            @Override public boolean onLongClick(View view) {
                stockSearch.incrementAndGet();
                return true;
            }

            @Override public boolean onLongClickUseDefaultHapticFeedback(View view) {
                asked.incrementAndGet();
                return false;
            }
        };
        search.setOnLongClickListener(NavigationSettings.remember(search, Tab.SEARCH, own));
        NavigationSettings.bind(search, Tab.SEARCH);
        View.OnLongClickListener press = shadowOf(search).getOnLongClickListener();
        assertTrue("Saved's own press", press.onLongClickUseDefaultHapticFeedback(search));
        assertEquals(0, asked.get());
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", press.onLongClickUseDefaultHapticFeedback(search));
        assertEquals(1, asked.get());
    }

    private HushgramPreferenceFragment page(EnumSet<PatchFamily> build) throws Exception {
        PatchFamily.inBuildForTests = build;
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
        HushgramPreferenceFragment page = new HushgramPreferenceFragment();
        activity.getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        return page;
    }

    /** The row is the Tab bar page's last, starts off, says what it does, follows a change and is backed up. */
    @Test public void theRowIsLastOnTheTabBarPageAndStartsOff() throws Exception {
        Settings.SAVED_TAB_TARGET.resetToDefault();
        HushgramPreferenceFragment page = page(EnumSet.of(PatchFamily.REELS_TAB, PatchFamily.GLASS_TAB_BAR,
                PatchFamily.TAB_BAR_LAYOUT));
        Preference found = page.getPreferenceScreen().findPreference(Settings.SAVED_TAB_TARGET.key);
        assertTrue(found instanceof HushgramPreferenceFragment.NavigationRow);
        ListPreference row = (ListPreference) found;
        PreferenceGroup tabBar = sectionOf(page.getPreferenceScreen(), row);
        assertEquals("Tab bar", String.valueOf(tabBar.getTitle()));
        PreferenceGroup parent = row.getParent();
        assertSame("last on the page", row, parent.getPreference(parent.getPreferenceCount() - 1));
        assertEquals("Open Saved with a tab long press", row.getTitle().toString());
        assertEquals("OFF", row.getValue());
        assertEquals("Tab long presses keep Instagram's own action. Choose one to open your Saved posts and reels instead.",
                row.getSummary().toString());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SAVED_TAB_TARGET.key));

        row.setValue("PROFILE");
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(NavigationTarget.PROFILE, Settings.SAVED_TAB_TARGET.savedValue());
        assertTrue(row.getSummary().toString(),
                row.getSummary().toString().startsWith("Long press Profile to open your Saved posts and reels"));
        assertTrue("the order is in the summary", row.getSummary().toString().endsWith(
                "If the same tab opens HushGram, picks the playback quality, turns Ghost mode on or off, or opens "
                        + "Saved profiles or Favorites, that comes first."));
    }

    /** Any one tab bar patch brings the page, and the row with it: Glass on or off, Instagram's bar or the classic one. */
    @Test public void anyTabBarPatchBringsTheRow() throws Exception {
        for (PatchFamily family : new PatchFamily[] {PatchFamily.TAB_BAR_LAYOUT, PatchFamily.GLASS_TAB_BAR, PatchFamily.REELS_TAB}) {
            HushgramPreferenceFragment page = page(EnumSet.of(family));
            Preference row = page.getPreferenceScreen().findPreference(Settings.SAVED_TAB_TARGET.key);
            assertNotNull(family.name(), row);
            assertEquals(family.name(), "Tab bar", String.valueOf(sectionOf(page.getPreferenceScreen(), row).getTitle()));
            assertTrue(family.name(), ConfigurationBackup.eligible().containsKey(Settings.SAVED_TAB_TARGET.key));
            activity.getFragmentManager().beginTransaction().remove(page).commitNow();
            Utils.awaitBackgroundTasksForTests();
        }
    }

    @Test public void withoutATabBarPatchThereIsNoRow() throws Exception {
        HushgramPreferenceFragment page = page(EnumSet.of(PatchFamily.FOLLOWING_FEED));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SAVED_TAB_TARGET.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.SAVED_TAB_TARGET.key));
    }

    /** Search finds the row by the words people use for Saved, and not other Tab bar rows with them. */
    @Test public void searchFindsTheRowByItsOtherNames() throws Exception {
        HushgramPreferenceFragment page = page(EnumSet.of(PatchFamily.REELS_TAB));
        for (String query : new String[] {"saved", "bookmarks", "bookmark", "collections"}) {
            page.searchSettings(query);
            assertNotNull(query, page.getPreferenceScreen().findPreference(Settings.SAVED_TAB_TARGET.key));
            assertNull(query, page.getPreferenceScreen().findPreference(Settings.HIDE_HOME_TAB.key));
            page.searchSettings("");
        }
    }
}
