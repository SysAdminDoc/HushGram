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
import org.robolectric.shadows.ShadowToast;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import app.hushgram.extension.instagram.direct.ShortcutChat;
import app.hushgram.extension.instagram.direct.ShortcutChatForTests;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * The tab long press that opens the shortcut chat (discussion #988): the chosen tab hands the chat picked for the account
 * in front to Instagram's own call that opens a chat, with the screen it was pressed on and that screen's session, and
 * no link is sent. No chat picked, another account in front, the choice off and Pause keep Instagram's own action; a
 * chat that can't be opened gets a toast, a couldn't open count and nothing else. Saved, earlier in the order, wins the
 * tab both name. The row is the last on the Tab bar page, greyed until a chat is picked.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@SuppressWarnings("deprecation")
public class ShortcutChatTabLongPressTest {
    enum Tab { FEED, SEARCH, CLIPS, DIRECT, PROFILE }

    private static final String ME = "1234";
    private static final String OTHER = "5678";
    private static final String ALICE = "340282366841710300949128";
    private static final String SAVED_SCREEN = "com.instagram.save.urlhandlers.saved.SavedUrlHandlerActivity";

    /** Instagram's main screen, holding the signed-in account in a field named however the build names it. */
    public static class SignedIn extends Activity {
        private final UserSession A07 = new UserSession("token-988b");
    }

    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();
    private ActivityController<? extends Activity> controller;
    private Activity activity;
    private LinearLayout bar;
    private View search;
    private View profile;
    private final AtomicInteger stockSearch = new AtomicInteger();
    private final AtomicInteger stockProfile = new AtomicInteger();
    /** What Instagram's call that opens a chat was handed, one entry per ask: the screen, the session and the chat. */
    private final List<Object[]> asks = new ArrayList<>();

    @Before public void setUp() {
        PauseForTests.resume();
        BaseSettings.PAUSED.save(false);
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.REELS_TAB, PatchFamily.MESSAGES_LOCK);
        SettingsEntry.onClosedByUser();
        NavigationSettings.forgetTabsForTests();
        Settings.NAVIGATION_SETTINGS_TARGET.save(NavigationTarget.OFF);
        Settings.QUALITY_TAB_TARGET.save(NavigationTarget.OFF);
        Settings.GHOST_TAB_TARGET.save(NavigationTarget.OFF);
        Settings.SAVED_PROFILES_TAB_TARGET.save(NavigationTarget.OFF);
        Settings.FAVORITES_TAB_TARGET.save(NavigationTarget.OFF);
        Settings.SAVED_TAB_TARGET.save(NavigationTarget.OFF);
        Settings.SHORTCUT_CHAT_TAB_TARGET.save(NavigationTarget.SEARCH);
        ShortcutChatForTests.signIn(ME);
        ShortcutChatForTests.pick(ME, ALICE);
        ShortcutChatForTests.openWith(asks, true);
        HookStatus.clear();
        ShadowToast.reset();
        start(SignedIn.class);
    }

    @After public void tearDown() throws Exception {
        if (controller != null) controller.close();
        shadowOf(RuntimeEnvironment.getApplication().getPackageManager()).removeActivity(savedScreen());
        ShortcutChatForTests.reset();
        HookStatus.clear();
        PatchFamily.inBuildForTests = null;
        PauseForTests.resume();
        SettingsEntry.onClosedByUser();
        NavigationSettings.forgetTabsForTests();
        Settings.NAVIGATION_SETTINGS_TARGET.resetToDefault();
        Settings.QUALITY_TAB_TARGET.resetToDefault();
        Settings.GHOST_TAB_TARGET.resetToDefault();
        Settings.SAVED_PROFILES_TAB_TARGET.resetToDefault();
        Settings.FAVORITES_TAB_TARGET.resetToDefault();
        Settings.SAVED_TAB_TARGET.resetToDefault();
        Settings.SHORTCUT_CHAT_TAB_TARGET.resetToDefault();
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

    /**
     * One press asked Instagram's call for the chat once, over the screen it was pressed on, with that screen's own
     * session, and sent no link: a direct-thread link's screen fell to Instagram's login (#988).
     */
    private void assertOpenedTheChat() {
        assertEquals("the chat was asked for once", 1, asks.size());
        Object[] ask = asks.remove(0);
        assertSame("over the screen pressed on", activity, ask[0]);
        assertTrue("with a session", ask[1] instanceof UserSession);
        assertEquals("the screen's own session", "token-988b", ((UserSession) ask[1]).getToken());
        assertEquals(ALICE, ask[2]);
        assertNull("no link, no screen of its own", shadowOf(activity).getNextStartedActivity());
    }

    private void assertNothingOpened() {
        assertEquals("Instagram's call wasn't asked", 0, asks.size());
        assertNull(shadowOf(activity).getNextStartedActivity());
    }

    private static String report() {
        return String.join("\n", HookStatus.report());
    }

    private static String toast() {
        shadowOf(Looper.getMainLooper()).idle();
        return ShadowToast.getTextOfLatestToast() == null ? null : String.valueOf(ShadowToast.getTextOfLatestToast());
    }

    @Test public void theChosenTabOpensTheChat() {
        assertTrue(search.performLongClick());
        assertEquals("the tab's own hold waits", 0, stockSearch.get());
        assertOpenedTheChat();
        assertNull("no toast", toast());
        assertTrue(report(), report().contains("shortcut chat opened 1"));
        assertFalse(report(), report().contains("shortcut chat couldn't open"));
    }

    @Test public void anotherTabKeepsItsOwnAction() {
        assertTrue(profile.performLongClick());
        assertEquals(1, stockProfile.get());
        assertNothingOpened();
    }

    @Test public void offLeavesEveryTabAlone() {
        Settings.SHORTCUT_CHAT_TAB_TARGET.save(NavigationTarget.OFF);
        NavigationSettings.applyChoice();
        assertTrue(search.performLongClick());
        assertEquals(1, stockSearch.get());
        assertNothingOpened();
    }

    @Test public void pausedHushGramLeavesTheTabAlone() {
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue(search.performLongClick());
        assertEquals(1, stockSearch.get());
        assertNothingOpened();
    }

    /** Until a chat is picked, the tab does what it always did, with no toast. */
    @Test public void withNoChatPickedTheTabKeepsItsOwnAction() {
        ShortcutChatForTests.reset();
        ShortcutChatForTests.signIn(ME);
        assertTrue(search.performLongClick());
        assertEquals(1, stockSearch.get());
        assertNothingOpened();
        assertNull(toast());
    }

    /** A chat picked on one account is no one's shortcut on another. */
    @Test public void anotherAccountInFrontHandsThePressBack() {
        ShortcutChatForTests.signIn(OTHER);
        assertTrue(search.performLongClick());
        assertEquals(1, stockSearch.get());
        assertNothingOpened();
        ShortcutChatForTests.signIn(ME);
        assertTrue(search.performLongClick());
        assertOpenedTheChat();
    }

    /**
     * When Instagram's call won't take the chat, a short toast says so, the count says it couldn't open, never that it
     * opened, and the tab's own action stays out of it.
     */
    @Test public void aChatThatCantBeOpenedGetsAToastAndNothingElse() {
        ShortcutChatForTests.openWith(asks, false);
        assertTrue(search.performLongClick());
        assertEquals("Couldn't open the chat.", toast());
        assertEquals(0, stockSearch.get());
        assertEquals("asked once", 1, asks.size());
        asks.clear();
        assertNothingOpened();
        assertTrue("the chat stays picked", ShortcutChat.isSet());
        assertTrue(report(), report().contains("shortcut chat couldn't open 1"));
        assertFalse(report(), report().contains("shortcut chat opened"));
    }

    /** A build the patch couldn't fit leaves the call answering no: the toast, and no link sent instead. */
    @Test public void anUnpatchedCallGetsTheToastAndSendsNoLink() {
        ShortcutChatForTests.unpatched();
        assertTrue(search.performLongClick());
        assertEquals("Couldn't open the chat.", toast());
        assertEquals(0, stockSearch.get());
        assertNull("no link screen", shadowOf(activity).getNextStartedActivity());
        assertTrue(report(), report().contains("shortcut chat couldn't open 1"));
        assertFalse(report(), report().contains("shortcut chat opened"));
    }

    /** Instagram's call throwing is caught, counted, and gets the toast. */
    @Test public void aCallThatThrowsGetsTheToast() {
        ShortcutChatForTests.openThrowing(new IllegalStateException("no fragment manager"));
        assertTrue(search.performLongClick());
        assertEquals("Couldn't open the chat.", toast());
        assertEquals(0, stockSearch.get());
        assertTrue(report(), report().contains("shortcut chat couldn't open 1"));
        assertFalse(report(), report().contains("shortcut chat opened"));
    }

    /** A screen holding no session can't name the account to Instagram's call: the toast again, and no ask. */
    @Test public void aScreenWithNoSessionGetsTheToast() {
        start(Activity.class);
        assertTrue(search.performLongClick());
        assertEquals("Couldn't open the chat.", toast());
        assertEquals(0, stockSearch.get());
        assertNothingOpened();
        assertTrue(report(), report().contains("shortcut chat couldn't open 1"));
    }

    /**
     * Saved comes before the shortcut chat in the order, so it takes the tab both name. A build where Saved can't
     * open hands the same press on to the shortcut chat, not to Instagram.
     */
    @Test public void savedOnTheSameTabComesFirst() {
        Settings.SAVED_TAB_TARGET.save(NavigationTarget.SEARCH);
        shadowOf(activity.getPackageManager()).addActivityIfNotPresent(savedScreen());
        assertTrue(search.performLongClick());
        Intent started = shadowOf(activity).getNextStartedActivity();
        assertNotNull(started);
        assertEquals("Saved opened", savedScreen(), started.getComponent());
        assertNothingOpened();

        shadowOf(activity.getPackageManager()).removeActivity(savedScreen());
        assertTrue(search.performLongClick());
        assertOpenedTheChat();
        assertEquals(0, stockSearch.get());
    }

    /** The haptic answer is HushGram's while a chat is picked, and Instagram's once none is. */
    @Test @Config(sdk = 37) public void theHapticIsInstagramsWhileNoChatIsPicked() {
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
        assertTrue("the shortcut chat's own press", press.onLongClickUseDefaultHapticFeedback(search));
        assertEquals(0, asked.get());
        ShortcutChatForTests.reset();
        ShortcutChatForTests.signIn(ME);
        assertFalse("no chat picked", press.onLongClickUseDefaultHapticFeedback(search));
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

    private void close(HushgramPreferenceFragment page) throws Exception {
        activity.getFragmentManager().beginTransaction().remove(page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }

    /** Greyed, under a line saying to pick a chat first, until one is; then it reads like the other tab rows. */
    @Test public void theRowIsLastOnTheTabBarPageAndGreyedUntilAChatIsPicked() throws Exception {
        Settings.SHORTCUT_CHAT_TAB_TARGET.resetToDefault();
        ShortcutChatForTests.reset();
        ShortcutChatForTests.signIn(ME);
        HushgramPreferenceFragment page = page(EnumSet.of(PatchFamily.REELS_TAB, PatchFamily.GLASS_TAB_BAR,
                PatchFamily.TAB_BAR_LAYOUT, PatchFamily.MESSAGES_LOCK));
        Preference found = page.getPreferenceScreen().findPreference(Settings.SHORTCUT_CHAT_TAB_TARGET.key);
        assertTrue(found instanceof HushgramPreferenceFragment.NavigationRow);
        ListPreference row = (ListPreference) found;
        PreferenceGroup tabBar = sectionOf(page.getPreferenceScreen(), row);
        assertEquals("Tab bar", String.valueOf(tabBar.getTitle()));
        PreferenceGroup parent = row.getParent();
        assertSame("last on the page", row, parent.getPreference(parent.getPreferenceCount() - 1));
        assertSame("Saved just before it", parent.findPreference(Settings.SAVED_TAB_TARGET.key),
                parent.getPreference(parent.getPreferenceCount() - 2));
        assertEquals("Open the shortcut chat with a tab long press", row.getTitle().toString());
        assertEquals("OFF", row.getValue());
        assertFalse("greyed", row.isEnabled());
        assertEquals("Pick a chat first. Long press it in your inbox and tap Shortcut.",
                row.getSummary().toString());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SHORTCUT_CHAT_TAB_TARGET.key));
        close(page);

        ShortcutChatForTests.pick(ME, ALICE);
        page = page(EnumSet.of(PatchFamily.REELS_TAB, PatchFamily.MESSAGES_LOCK));
        row = (ListPreference) page.getPreferenceScreen().findPreference(Settings.SHORTCUT_CHAT_TAB_TARGET.key);
        assertTrue("a chat is picked", row.isEnabled());
        assertEquals("Tab long presses keep Instagram's own action. Choose one to open your shortcut chat instead.",
                row.getSummary().toString());
        row.setValue("PROFILE");
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(NavigationTarget.PROFILE, Settings.SHORTCUT_CHAT_TAB_TARGET.savedValue());
        assertTrue(row.getSummary().toString(),
                row.getSummary().toString().startsWith("Long press Profile to open your shortcut chat"));
        assertTrue("the order is in the summary", row.getSummary().toString().endsWith(
                "If the same tab opens HushGram, picks the playback quality, turns Ghost mode on or off, or opens "
                        + "Saved profiles, Favorites or Saved, that comes first."));
    }

    /** The chat is picked from a menu Lock your messages brings, so without it there's no row and nothing backed up. */
    @Test public void withoutLockYourMessagesThereIsNoRow() throws Exception {
        HushgramPreferenceFragment page = page(EnumSet.of(PatchFamily.REELS_TAB));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SHORTCUT_CHAT_TAB_TARGET.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.SHORTCUT_CHAT_TAB_TARGET.key));
        close(page);
        page = page(EnumSet.of(PatchFamily.MESSAGES_LOCK, PatchFamily.FOLLOWING_FEED));
        assertNull("no Tab bar page", page.getPreferenceScreen().findPreference(Settings.SHORTCUT_CHAT_TAB_TARGET.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.SHORTCUT_CHAT_TAB_TARGET.key));
    }

    /** Search finds the row by the words people use for a chat. */
    @Test public void searchFindsTheRowByItsOtherNames() throws Exception {
        HushgramPreferenceFragment page = page(EnumSet.of(PatchFamily.REELS_TAB, PatchFamily.MESSAGES_LOCK));
        for (String query : new String[] {"shortcut", "dm", "chat", "messages"}) {
            page.searchSettings(query);
            assertNotNull(query, page.getPreferenceScreen().findPreference(Settings.SHORTCUT_CHAT_TAB_TARGET.key));
            assertNull(query, page.getPreferenceScreen().findPreference(Settings.HIDE_HOME_TAB.key));
            page.searchSettings("");
        }
    }
}
