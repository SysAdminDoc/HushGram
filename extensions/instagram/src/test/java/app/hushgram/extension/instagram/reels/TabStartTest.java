/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowSystemClock;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsEntry;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** What the Start tab choice does, and the starts it leaves alone. */
@RunWith(RobolectricTestRunner.class)
public class TabStartTest {
    /** Named like Instagram's tab enum, which is all the hooks go by. */
    enum Tab { FEED, FEED_SWITCHER, SEARCH, CREATION, CLIPS, DIRECT, PROFILE, NEWS }

    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private static final List<Tab> BAR = Arrays.asList(Tab.FEED, Tab.SEARCH, Tab.CREATION, Tab.CLIPS, Tab.PROFILE);

    @Before
    public void freshProcess() {
        TabStart.forgetForTests();
        Settings.TAB_BAR_SEEN.resetToDefault();
        HookStatus.clear();
    }

    @After
    public void tearDown() {
        TabStart.forgetForTests();
        SearchHeaderButton.selectForTests = null;
        Settings.START_TAB.resetToDefault();
        Settings.TAB_ORDER.resetToDefault();
        Settings.TAB_BAR_SEEN.resetToDefault();
        Settings.SHOW_MESSAGES_TAB.resetToDefault();
        Settings.SHOW_ACTIVITY_TAB.resetToDefault();
        Settings.HIDE_REELS_TAB.resetToDefault();
        Settings.HIDE_SEARCH_TAB.resetToDefault();
        Settings.HIDE_PROFILE_TAB.resetToDefault();
    }

    private static Intent launcher() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
    }

    /** The hooks as Instagram runs them: the list is built, then the host switches to its landing tab. */
    private static Object coldStart(Intent firstActivity, List<Tab> bar, Tab landing) {
        TabStart.noteStart(firstActivity, null);
        ReelsTab.tabs(bar);
        return ReelsTab.tab(landing);
    }

    @Test
    public void everyChoiceStartsAtHomeAndHomeLeavesInstagramAlone() {
        assertEquals(StartTab.HOME, Settings.START_TAB.get());
        assertSame(Tab.FEED, coldStart(launcher(), BAR, Tab.FEED));
        assertSame("a Reels first account keeps it", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
    }

    @Test
    public void eachChoiceOpensItsTabFromTheIcon() {
        for (StartTab choice : new StartTab[] {StartTab.SEARCH, StartTab.REELS, StartTab.PROFILE}) {
            TabStart.forgetForTests();
            Settings.START_TAB.save(choice);
            Tab want = Tab.valueOf(choice.tab);
            assertSame(choice.name(), want, coldStart(launcher(), BAR, Tab.FEED));
        }
    }

    @Test
    public void onlyTheFirstLandingIsChangedAndLaterSwitchesPass() {
        Settings.START_TAB.save(StartTab.SEARCH);
        assertSame(Tab.SEARCH, coldStart(launcher(), BAR, Tab.FEED));
        assertSame("the next switch to Home", Tab.FEED, ReelsTab.tab(Tab.FEED));
        assertSame(Tab.PROFILE, ReelsTab.tab(Tab.PROFILE));
    }

    @Test
    public void aReelsFirstAccountLandsOnTheChoiceToo() {
        Settings.START_TAB.save(StartTab.PROFILE);
        assertSame(Tab.PROFILE, coldStart(launcher(), BAR, Tab.CLIPS));
    }

    /** #55: Home leaves Instagram's reopen on Reels alone, Always Home sends that one start to Home. */
    @Test
    public void alwaysHomeSendsAReelsReopenToHomeWhereHomeKeepsIt() {
        assertSame("Home is Instagram's own start", Tab.CLIPS, coldStart(launcher(), BAR, Tab.CLIPS));

        TabStart.forgetForTests();
        HookStatus.clear();
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        assertSame(Tab.FEED, coldStart(launcher(), BAR, Tab.CLIPS));
        assertSame("a tap on Reels after that is the person's", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
        String report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Start tab applied 1"));
    }

    /**
     * #55: Instagram's keep-alive service keeps the process running after it's swiped away from
     * recents, so the icon then creates an activity in the same process. With none of Instagram's
     * activities alive that's a new start, and Always Home sends its Reels reopen to Home again. A
     * second activity while one is alive, or coming back to one that's still open, isn't a start.
     */
    @Test
    public void aStartFromTheIconAfterInstagramWasSwipedAwayIsANewStart() {
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        TabStart.activityCreated(launcher(), null);
        ReelsTab.tabs(BAR);
        assertSame(Tab.FEED, ReelsTab.tab(Tab.CLIPS));
        TabStart.noteResumed();
        ShadowSystemClock.advanceBy(Duration.ofMillis(TabStart.STARTUP_MS + 1));
        assertSame("a tap on Reels", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));

        TabStart.activityCreated(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/reel/abc/")), null);
        assertSame("a reel opened over the open app", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
        TabStart.activityDestroyed(false);
        TabStart.noteResumed();
        assertSame("back to the open app on Reels", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));

        TabStart.activityDestroyed(false);
        TabStart.activityCreated(launcher(), null);
        assertSame("asked ahead of the new start's list", Tab.FEED, ReelsTab.tab(Tab.FEED));
        ReelsTab.tabs(BAR);
        assertSame(Tab.FEED, ReelsTab.tab(Tab.CLIPS));
        String report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Start tab applied 2"));

        TabStart.activityDestroyed(false);
        TabStart.activityCreated(launcher(), new Bundle());
        ReelsTab.tabs(BAR);
        assertSame("a start that restores its state", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
    }

    /**
     * #929: on some phones Instagram 457 shows its splash screen in place of the activity it was
     * opening until the app is ready, then recreates it as the real one. The real one, created with
     * the splash screen's saved state in the same process, is the same start. Always Home still swaps
     * the Reels it asks for, though the splash screen resumed long before, and a restore that came
     * back behind the splash screen opens Home once the real activity has resumed.
     */
    @Test
    public void aStartBehindTheSplashScreenIsTheSameStart() {
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        Activity splash = Robolectric.buildActivity(Activity.class).setup().get();
        Activity main = Robolectric.buildActivity(Activity.class).setup().get();
        List<Object> switched = new ArrayList<>();
        SearchHeaderButton.selectForTests = (on, tab) -> {
            if (on != main) return 0;
            switched.add(tab);
            return 1;
        };
        Bundle marked = new Bundle();
        marked.putBoolean("async_app_init_recreate", true);

        TabStart.activityCreated(launcher(), null);
        resumeAndSettle(splash);
        ShadowSystemClock.advanceBy(Duration.ofMillis(TabStart.STARTUP_MS + 1));
        TabStart.activityDestroyed(true);
        TabStart.activityCreated(launcher().putExtra("splash_done", true), marked);
        ReelsTab.tabs(BAR);
        assertSame("the real activity's first ask", Tab.FEED, ReelsTab.tab(Tab.CLIPS));
        resumeAndSettle(main);
        assertTrue(switched.toString(), switched.isEmpty());

        TabStart.forgetForTests();
        Bundle state = saved("CLIPS", "FEED", "CLIPS");
        TabStart.activityCreated(launcher(), state);
        resumeAndSettle(splash);
        assertTrue("the splash screen has no tabs", switched.isEmpty());
        TabStart.activityDestroyed(true);
        TabStart.activityCreated(launcher(), state);
        ReelsTab.tabs(BAR);
        assertSame(Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
        resumeAndSettle(main);
        assertEquals("Home on the real activity", Arrays.asList(Tab.FEED), switched);

        String report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Recreated in the same process 2"));
        assertTrue(report, report.contains("Start tab applied 1"));
        assertTrue(report, report.contains("Start tab applied after a restore 1"));
        assertFalse(report, report.contains("Started another way"));
    }

    /**
     * #929: Android can end Instagram's process in the background and keep its task, which some
     * phones do all the time. The icon then brings the launcher's activity back with its saved state
     * as the first activity of a new process, and Instagram puts its Reels back over any answer to
     * the first ask. Always Home counts that as a start and switches the tab host to Home once the
     * activity has resumed, also when the ask comes after the resume. A rotation recreates it with
     * saved state in the same process and stays on Reels. A task a link first opened is rebuilt the
     * same way and goes to Home too, and the other choices leave a restore alone.
     */
    @Test
    public void alwaysHomeSwitchesARestoreInANewProcessToHome() {
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        List<Object> switched = new ArrayList<>();
        SearchHeaderButton.selectForTests = (activity, tab) -> {
            switched.add(tab);
            return 1;
        };
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();

        TabStart.activityCreated(launcher(), new Bundle());
        assertSame("the restore's own ask", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
        ReelsTab.tabs(BAR);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue("nothing switches before it resumes", switched.isEmpty());
        TabStart.noteResumed();
        TabStart.activityResumed(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Home once it resumed", Arrays.asList(Tab.FEED), switched);
        TabStart.activityResumed(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("a second resume", 1, switched.size());
        ShadowSystemClock.advanceBy(Duration.ofMillis(TabStart.STARTUP_MS + 1));
        assertSame("a tap on Reels", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));

        TabStart.activityDestroyed(true);
        TabStart.activityCreated(launcher(), new Bundle());
        ReelsTab.tabs(BAR);
        assertSame("a rotation on Reels", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
        TabStart.activityResumed(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("a rotation switches nothing", 1, switched.size());

        TabStart.forgetForTests();
        TabStart.activityCreated(launcher(), new Bundle());
        TabStart.noteResumed();
        TabStart.activityResumed(activity);
        ReelsTab.tabs(BAR);
        assertSame("asked after it resumed", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Home after a late ask", Arrays.asList(Tab.FEED, Tab.FEED), switched);

        TabStart.forgetForTests();
        TabStart.activityCreated(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/reel/abc/")),
                new Bundle());
        ReelsTab.tabs(BAR);
        assertSame("a reel link's restore asks for Reels", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
        TabStart.activityResumed(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("a reel link's restore", Arrays.asList(Tab.FEED, Tab.FEED, Tab.FEED), switched);

        TabStart.forgetForTests();
        Settings.START_TAB.save(StartTab.SEARCH);
        TabStart.activityCreated(launcher(), new Bundle());
        ReelsTab.tabs(BAR);
        assertSame("Search leaves a restore", Tab.FEED, ReelsTab.tab(Tab.FEED));
        TabStart.activityResumed(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("only Always Home switches", 3, switched.size());

        String report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Start tab applied after a restore 3"));
        assertTrue(report, report.contains("Restored in a new process 4"));
        assertTrue(report, report.contains("Recreated in the same process 1"));
        assertTrue(report, report.contains("Restore asked for Reels 3"));
        assertFalse(report, report.contains("Started another way"));
        assertFalse(report, report.contains("Start tab applied 1"));
    }

    /** The state Instagram 457's main activity saves: its tab host's tabs, the open one last, and the open tab when its tabs swipe. */
    private static Bundle saved(String selected, String... backStack) {
        Bundle state = new Bundle();
        state.putStringArrayList("NavigationController.BUNDLE_KEY_BACK_STACK", new ArrayList<>(Arrays.asList(backStack)));
        if (selected != null) state.putString("InstagramMainActivity.selected_tab", selected);
        return state;
    }

    /** Records each switch the tab host is asked for, as the patched {@code select} would make it. */
    private static List<Object> recordSwitches() {
        List<Object> switched = new ArrayList<>();
        SearchHeaderButton.selectForTests = (activity, tab) -> {
            switched.add(tab);
            return 1;
        };
        return switched;
    }

    /** The start's activity resumes, as the lifecycle callbacks report it, and the main thread catches up. */
    private static void resumeAndSettle(Activity activity) {
        TabStart.noteResumed();
        TabStart.activityResumed(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    /**
     * #929: on 457, when the tabs swipe sideways, the main activity saves the open tab. Brought back
     * in a new process it asks for Home as it starts, then pages straight to the tab it saved and
     * asks for that one again from its restore, after the start's ask was spent. Some builds page
     * there with no ask at all. Always Home opens Home once the activity has resumed either way.
     */
    @Test
    public void alwaysHomeSwitchesARestoreThatWasOnReelsWhenTheTabsSwipe() {
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        List<Object> switched = recordSwitches();
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();

        TabStart.activityCreated(launcher(), saved("CLIPS", "FEED", "CLIPS"));
        ReelsTab.tabs(BAR);
        assertSame("the start's own ask", Tab.FEED, ReelsTab.tab(Tab.FEED));
        assertSame("the restore asking for the tab it saved", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue("nothing switches before it resumes", switched.isEmpty());
        resumeAndSettle(activity);
        assertEquals("Home once it resumed", Arrays.asList(Tab.FEED), switched);
        resumeAndSettle(activity);
        assertEquals("a second resume", 1, switched.size());

        TabStart.forgetForTests();
        TabStart.activityCreated(launcher(), saved(null, "FEED", "CLIPS"));
        ReelsTab.tabs(BAR);
        assertSame(Tab.FEED, ReelsTab.tab(Tab.FEED));
        resumeAndSettle(activity);
        assertEquals("paged to Reels with no ask", Arrays.asList(Tab.FEED, Tab.FEED), switched);
        ShadowSystemClock.advanceBy(Duration.ofMillis(TabStart.STARTUP_MS + 1));
        assertSame("a tap on Reels", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(2, switched.size());

        String report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Restore was on Reels 2"));
        assertTrue(report, report.contains("Start tab applied after a restore 2"));
    }

    /**
     * #929: Android keeps the intent that first opened the task, so a task a notification, a link or
     * a launcher that adds extras first opened comes back with that intent after its process died.
     * It's still a restore, and Always Home opens Home once it's back on Reels.
     */
    @Test
    public void alwaysHomeSwitchesARestoreWhateverFirstOpenedTheTask() {
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        List<Object> switched = recordSwitches();
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Intent notification = launcher().putExtra("notification_id", "1");
        Intent link = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/reel/abc/"));
        Intent withExtras = launcher().putExtra("profile", 0);
        for (Intent first : new Intent[] {notification, link, withExtras, null}) {
            TabStart.forgetForTests();
            TabStart.activityCreated(first, saved(null, "FEED", "CLIPS"));
            ReelsTab.tabs(BAR);
            assertSame("the restore's own ask", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
            resumeAndSettle(activity);
        }
        assertEquals(Arrays.asList(Tab.FEED, Tab.FEED, Tab.FEED, Tab.FEED), switched);
        String report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Restored in a new process 4"));
        assertTrue(report, report.contains("Start tab applied after a restore 4"));
        assertFalse(report, report.contains("Started another way"));
    }

    /**
     * A link or a notification that brings a restore back is delivered to it as a new intent before
     * it resumes, and opens what it's for. The icon's own intent, which can come the same way, still
     * lands on Home.
     */
    @Test
    public void aLinkOrNotificationThatBringsARestoreBackOpensWhatItsFor() {
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        List<Object> switched = recordSwitches();
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Intent link = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/reel/abc/"));
        Intent notification = launcher().putExtra("notification_id", "1");
        for (Intent opens : new Intent[] {link, notification}) {
            TabStart.forgetForTests();
            TabStart.activityCreated(launcher(), saved("CLIPS", "FEED", "CLIPS"));
            ReelsTab.tabs(BAR);
            assertSame(Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
            SettingsEntry.onNewIntent(activity, opens);
            resumeAndSettle(activity);
        }
        assertTrue("a link or a notification keeps its tab", switched.isEmpty());

        TabStart.forgetForTests();
        TabStart.activityCreated(launcher(), saved("CLIPS", "FEED", "CLIPS"));
        ReelsTab.tabs(BAR);
        SettingsEntry.onNewIntent(activity, launcher());
        resumeAndSettle(activity);
        assertEquals("the icon's intent", Arrays.asList(Tab.FEED), switched);

        String report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Start tab left to a link or notification after a restore 2"));
    }

    /**
     * A restore that wasn't on Reels stays where it was, and a tap on Reels just after it resumed is
     * the person's. Paused, or with another choice, a restore on Reels stays too.
     */
    @Test
    public void aRestoreThatWasNotOnReelsStaysWhereItWas() {
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        List<Object> switched = recordSwitches();
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();

        TabStart.activityCreated(launcher(), saved("PROFILE", "FEED", "PROFILE"));
        ReelsTab.tabs(BAR);
        assertSame(Tab.PROFILE, ReelsTab.tab(Tab.PROFILE));
        resumeAndSettle(activity);
        assertSame("a tap on Reels just after", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        TabStart.forgetForTests();
        Settings.START_TAB.save(StartTab.PROFILE);
        TabStart.activityCreated(launcher(), saved("CLIPS", "FEED", "CLIPS"));
        ReelsTab.tabs(BAR);
        assertSame("another choice", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
        resumeAndSettle(activity);

        TabStart.forgetForTests();
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try {
            TabStart.activityCreated(launcher(), saved("CLIPS", "FEED", "CLIPS"));
            ReelsTab.tabs(BAR);
            assertSame("paused", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
            resumeAndSettle(activity);
        } finally {
            PauseForTests.resume();
        }
        assertTrue(switched.toString(), switched.isEmpty());

        String report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Restore left alone, not on Reels 1"));
    }

    /**
     * A restore whose activity isn't the one holding the tabs finds no tab host, and says so.
     */
    @Test
    public void alwaysHomeAfterARestoreWithNoTabHostSaysSo() {
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        SearchHeaderButton.selectForTests = (activity, tab) -> 0;
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        TabStart.activityCreated(launcher(), new Bundle());
        ReelsTab.tabs(BAR);
        assertSame(Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
        TabStart.noteResumed();
        TabStart.activityResumed(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        String report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Start tab after a restore found no tab host 1"));
    }

    /**
     * #55: the icon's first activity asks for Reels before the tab list is built, and with Tab order
     * reordering the bar no switch follows it, so Always Home swaps that first ask. A Home asked that
     * early still waits for the list, and a reel opened by a link stays.
     */
    @Test
    public void alwaysHomeSwapsAReelsAskedBeforeTheList() {
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        TabStart.noteStart(launcher(), null);
        assertSame(Tab.FEED, ReelsTab.tab(Tab.CLIPS));
        ReelsTab.tabs(BAR);
        assertSame("the decision is spent", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));

        TabStart.forgetForTests();
        TabStart.noteStart(launcher(), null);
        assertSame(Tab.FEED, ReelsTab.tab(Tab.FEED));
        ReelsTab.tabs(BAR);
        assertSame("a Reels switch once the list is built", Tab.FEED, ReelsTab.tab(Tab.CLIPS));

        TabStart.forgetForTests();
        TabStart.noteStart(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/reel/abc/")), null);
        assertSame("a reel opened by a link", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));

        String report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Start tab applied 2"));
        assertTrue(report, report.contains("Start tab skipped, not from the icon 1"));
        assertTrue(report, report.contains("Started from the icon 2"));
        assertTrue(report, report.contains("Started another way 1"));
    }

    /**
     * The pager can open straight on the first tab asked for, which comes before the list (#55,
     * #534), so a Search, Reels or Profile choice answers it, with Tab order saved or not, unless a
     * hide switch took that tab off. Messages, which not every bar has, waits for the list when
     * nothing says it's on this one.
     */
    @Test
    public void searchReelsAndProfileAnswerTheAskBeforeTheList() {
        Settings.TAB_ORDER.save("PROFILE,SEARCH,FEED,CLIPS");
        Settings.START_TAB.save(StartTab.PROFILE);
        TabStart.noteStart(launcher(), null);
        assertSame(Tab.PROFILE, ReelsTab.tab(Tab.CLIPS));

        TabStart.forgetForTests();
        Settings.START_TAB.save(StartTab.SEARCH);
        Settings.HIDE_SEARCH_TAB.save(true);
        TabStart.noteStart(launcher(), null);
        assertSame("a hidden Search sends Reels to Home", Tab.FEED, ReelsTab.tab(Tab.CLIPS));
        Settings.HIDE_SEARCH_TAB.save(false);

        TabStart.forgetForTests();
        Settings.START_TAB.save(StartTab.MESSAGES);
        TabStart.noteStart(launcher(), null);
        assertSame("Messages waits for the list", Tab.FEED, ReelsTab.tab(Tab.FEED));

        Settings.TAB_ORDER.resetToDefault();
        for (StartTab choice : new StartTab[] {StartTab.SEARCH, StartTab.REELS, StartTab.PROFILE}) {
            TabStart.forgetForTests();
            Settings.START_TAB.save(choice);
            TabStart.noteStart(launcher(), null);
            assertSame("no order saved, " + choice, Tab.valueOf(choice.tab), ReelsTab.tab(Tab.FEED));
        }
    }

    /**
     * #534: Instagram 454 with no Tab order saved asks for Home once, before the list, and opens
     * straight on the answer. Builds that switch to Home again once the list is built land on the
     * choice too, and the switch after that is the person's.
     */
    @Test
    public void theAskBeforeTheListOpensTheChoiceAndTheSwitchAfterTheListAgrees() {
        Settings.START_TAB.save(StartTab.PROFILE);
        TabStart.noteStart(launcher(), null);
        assertSame("the one ask on 454", Tab.PROFILE, ReelsTab.tab(Tab.FEED));
        ReelsTab.tabs(BAR);
        assertSame("a switch to Home after the list", Tab.PROFILE, ReelsTab.tab(Tab.FEED));
        assertSame("the next one is the person's", Tab.FEED, ReelsTab.tab(Tab.FEED));
        String report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Start tab applied 1"));

        TabStart.forgetForTests();
        HookStatus.clear();
        TabStart.noteStart(launcher(), null);
        assertSame(Tab.PROFILE, ReelsTab.tab(Tab.FEED));
        ReelsTab.tabs(BAR);
        assertSame("the pager settling on Profile", Tab.PROFILE, ReelsTab.tab(Tab.PROFILE));
        assertSame("then a tap on Home", Tab.FEED, ReelsTab.tab(Tab.FEED));

        TabStart.forgetForTests();
        TabStart.noteStart(launcher(), null);
        assertSame(Tab.PROFILE, ReelsTab.tab(Tab.FEED));
        TabStart.noteResumed();
        ShadowSystemClock.advanceBy(Duration.ofMillis(TabStart.STARTUP_MS + 1));
        assertSame("no switch came, so a tap after startup passes", Tab.FEED, ReelsTab.tab(Tab.FEED));
        report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Start tab applied 2"));
        assertFalse(report, report.contains("Start tab skipped"));
    }

    /**
     * A Messages choice answers the ask before the list when the bar is known to have Messages: Show
     * the Messages tab puts it there, or the bar was last built with it, in this process or the one
     * before. A list built without it after all sends the switch that follows to Home.
     */
    @Test
    public void messagesAnswersBeforeTheListWhenTheBarIsKnownToHaveIt() {
        Settings.START_TAB.save(StartTab.MESSAGES);
        Settings.SHOW_MESSAGES_TAB.save(true);
        TabStart.noteStart(launcher(), null);
        assertSame("Show the Messages tab", Tab.DIRECT, ReelsTab.tab(Tab.FEED));
        Settings.SHOW_MESSAGES_TAB.save(false);

        TabStart.forgetForTests();
        List<Tab> withMessages = Arrays.asList(Tab.FEED, Tab.SEARCH, Tab.DIRECT, Tab.PROFILE);
        coldStart(launcher(), withMessages, Tab.FEED);
        TabStart.forgetForTests();
        TabStart.noteStart(launcher(), null);
        assertSame("the bar kept from the last process", Tab.DIRECT, ReelsTab.tab(Tab.FEED));
        ReelsTab.tabs(BAR);
        assertSame("this start's bar has no Messages", Tab.FEED, ReelsTab.tab(Tab.FEED));

        TabStart.forgetForTests();
        TabStart.noteStart(launcher(), null);
        assertSame("the bar kept is the last one built", Tab.FEED, ReelsTab.tab(Tab.FEED));
        assertTrue(Settings.TAB_BAR_SEEN.get(), Settings.TAB_BAR_SEEN.get().contains("PROFILE"));
        assertFalse(Settings.TAB_BAR_SEEN.get(), Settings.TAB_BAR_SEEN.get().contains("DIRECT"));
    }

    /**
     * Activity is on the bar only while Show the Activity tab puts it there. Then an Activity choice
     * answers the ask before the list, and a start that builds the list first lands on it too. With
     * the switch off the start waits for the list, which has no Activity, so it opens Home.
     */
    @Test
    public void activityOpensWhileShowTheActivityTabPutsItOnTheBar() {
        Settings.START_TAB.save(StartTab.ACTIVITY);
        Settings.SHOW_ACTIVITY_TAB.save(true);
        TabStart.noteStart(launcher(), null);
        assertSame("Show the Activity tab", Tab.NEWS, ReelsTab.tab(Tab.FEED));

        TabStart.forgetForTests();
        HookStatus.clear();
        assertSame("the list built with Activity", Tab.NEWS, coldStart(launcher(), BAR, Tab.FEED));
        String applied = String.join(" | ", HookStatus.report());
        assertTrue(applied, applied.contains("Start tab applied"));

        Settings.SHOW_ACTIVITY_TAB.save(false);
        Settings.TAB_BAR_SEEN.resetToDefault();
        TabStart.forgetForTests();
        HookStatus.clear();
        TabStart.noteStart(launcher(), null);
        assertSame("not sure of the bar, it waits for the list", Tab.FEED, ReelsTab.tab(Tab.FEED));
        ReelsTab.tabs(BAR);
        assertSame("this start's bar has no Activity", Tab.FEED, ReelsTab.tab(Tab.FEED));
        String home = String.join(" | ", HookStatus.report());
        assertTrue(home, home.contains("Start tab not on the bar, opened Home"));
    }

    @Test
    public void alwaysHomeLeavesAHomeLandingAsItCame() {
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        assertSame(Tab.FEED, coldStart(launcher(), BAR, Tab.FEED));
        TabStart.forgetForTests();
        assertSame("Home with the feed switcher is Home already",
                Tab.FEED_SWITCHER, coldStart(launcher(), BAR, Tab.FEED_SWITCHER));
        String report = String.join(" | ", HookStatus.report());
        assertFalse(report, report.contains("Start tab applied"));
    }

    @Test
    public void alwaysHomeLeavesAReelsStartThatIsNotFromTheIcon() {
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        Intent link = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/reel/abc/"));
        assertSame("a reel opened by a link", Tab.CLIPS, coldStart(link, BAR, Tab.CLIPS));

        TabStart.forgetForTests();
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try {
            assertSame("paused", Tab.CLIPS, coldStart(launcher(), BAR, Tab.CLIPS));
        } finally {
            PauseForTests.resume();
        }

        TabStart.forgetForTests();
        TabStart.noteStart(launcher(), null);
        ReelsTab.tabs(BAR);
        TabStart.noteResumed();
        ShadowSystemClock.advanceBy(Duration.ofMillis(TabStart.STARTUP_MS + 1));
        assertSame("a tap on Reels once Instagram is up", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
    }

    /**
     * #991: paused, Instagram's own reopen on Reels stands, and the start leaves no "asked for" line
     * that reads as HushGram choosing the tab.
     */
    @Test
    public void pausedTheStartIsInstagramsAndLogsNothing() {
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try {
            assertSame("Instagram's reopen on Reels", Tab.CLIPS, coldStart(launcher(), BAR, Tab.CLIPS));
        } finally {
            PauseForTests.resume();
            BaseSettings.DEBUG.resetToDefault();
        }
        for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
            assertFalse(item.msg, item.msg != null && item.msg.contains("Tab start: asked for"));
        }
    }

    /**
     * #991: paused, the start watches no activity, so Instagram's first screen comes up without a
     * "created" line, and the Messages tab is left as Instagram made it. Resumed, the same start
     * watches it.
     */
    @Test
    public void pausedTheStartWatchesNoActivity() {
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try {
            TabStart.installWith(RuntimeEnvironment.getApplication(), true);
            Robolectric.buildActivity(Activity.class, launcher()).setup();
            for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
                assertFalse(item.msg, item.msg != null && item.msg.contains("Tab start:"));
            }

            PauseForTests.resume();
            TabStart.installWith(RuntimeEnvironment.getApplication(), true);
            Robolectric.buildActivity(Activity.class, launcher()).setup();
            boolean watched = false;
            for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
                watched |= item.msg != null && item.msg.contains("Tab start: Activity created");
            }
            assertTrue("resumed, the start watches its activities", watched);
        } finally {
            PauseForTests.resume();
            BaseSettings.DEBUG.resetToDefault();
        }
    }

    @Test
    public void aNotificationLinkOrShortcutStartIsLeftAlone() {
        Settings.START_TAB.save(StartTab.SEARCH);
        Intent notification = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .putExtra("notification_id", "1");
        Intent link = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/p/abc/"));
        Intent direct = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setData(Uri.parse("instagram://direct_v2?id=1"));
        Intent noCategory = new Intent(Intent.ACTION_MAIN);
        for (Intent start : new Intent[] {notification, link, direct, noCategory, null}) {
            TabStart.forgetForTests();
            assertSame(String.valueOf(start), Tab.FEED, coldStart(start, BAR, Tab.FEED));
        }
        TabStart.forgetForTests();
        TabStart.noteStart(launcher(), new Bundle());
        ReelsTab.tabs(BAR);
        assertSame("a restored activity", Tab.FEED, ReelsTab.tab(Tab.FEED));
    }

    /**
     * #929: many launchers put extras of their own on the icon's start (Xiaomi's HyperOS Home logs
     * its icon starts "(has extras)", where Android's own launcher sends none). The icon is still the
     * icon, so Always Home sends its Reels reopen to Home, and the start's debug line names the keys
     * it saw, never their values. The plain icon start names none.
     */
    @Test
    public void anIconStartWithTheLaunchersOwnExtrasIsStillTheIcon() {
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        // "profile" is the user serial Launcher3 of the Android 7 era puts on every app icon's intent
        // (AppInfo.makeLaunchIntent, ItemInfo.EXTRA_PROFILE), which launchers forked from it carry on;
        // the other two are made up, as any launcher's own could be.
        Intent profile = launcher().putExtra("profile", 0L);
        Intent madeUp = launcher().putExtra("zz_launcher_secret_value", "do-not-log").putExtra("a_launcher_hint", true);
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        try {
            for (Intent start : new Intent[] {profile, madeUp, launcher()}) {
                TabStart.forgetForTests();
                TabStart.activityCreated(start, null);
                ReelsTab.tabs(BAR);
                assertSame(String.valueOf(start.getExtras()), Tab.FEED, ReelsTab.tab(Tab.CLIPS));
            }
        } finally {
            BaseSettings.DEBUG.resetToDefault();
        }
        assertEquals(Arrays.asList(
                "Tab start: Started from the icon (extras: profile)",
                "Tab start: Started from the icon (extras: a_launcher_hint, zz_launcher_secret_value)",
                "Tab start: Started from the icon"), startLines());
        for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
            assertFalse(item.msg, item.msg != null && item.msg.contains("do-not-log"));
        }
        String report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Started from the icon 3"));
        assertTrue(report, report.contains("Start tab applied 3"));
        assertFalse(report, report.contains("Started another way"));
    }

    /**
     * #929: a start that opens something in Instagram 457 is never the icon, whatever a launcher adds
     * to it: a tapped notification (each of 457's notification builders names a notification key),
     * the keys the main activity reads off a push, a link, the app shortcuts (instagram:// data,
     * whether it comes as a link or on the launcher's own MAIN intent), Direct's share shortcuts (a
     * VIEW action), a start Android marks as a shortcut's, and a launcher-shaped start that carries
     * the main activity's own routing: an account switch, which also puts "profile" on it, the cold
     * start on Reels Instagram asks for itself, and the entrance module an app reset names. Always
     * Home leaves each on Reels, and each start's line names the keys it saw.
     */
    @Test
    public void aStartThatOpensSomethingIsNeverTheIconWhateverTheLauncherAdds() {
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        Intent[] starts = {
                launcher().putExtra("from_notification_id", "x").putExtra("push_category", "x").putExtra("profile", 0L),
                launcher().putExtra("entry_point_push", "x").putExtra("recipient_id", "x"),
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/reel/abc/")),
                new Intent(Intent.ACTION_VIEW, Uri.parse("instagram://reels_home?shortcut_id=reels")),
                launcher().setData(Uri.parse("instagram://mainfeed?pinned_dedicate_account=1")).putExtra("profile", 0L),
                new Intent(Intent.ACTION_VIEW).addCategory(Intent.CATEGORY_LAUNCHER).putExtra("profile", 0L),
                launcher().putExtra("android.intent.extra.shortcut.ID", "reels"),
                launcher().putExtra("MainActivityAccountHelper.ACCOUNT_SWITCH_EVENT", true)
                        .putExtra("MainActivityAccountHelper.STARTUP_TAB", "CLIPS").putExtra("profile", true),
                launcher().putExtra("is_cold_start_reel_tab", true),
                launcher().putExtra("INSTAGRAM_MAIN_ACTIVITY_INTENT_ENTRANCE_MODULE_EXTRA_FIELD", "CLIPS"),
        };
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        try {
            for (Intent start : starts) {
                TabStart.forgetForTests();
                TabStart.activityCreated(start, null);
                ReelsTab.tabs(BAR);
                assertSame(start + " " + start.getExtras(), Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
            }
        } finally {
            BaseSettings.DEBUG.resetToDefault();
        }
        assertEquals(Arrays.asList(
                "Tab start: Started another way (extras: from_notification_id, profile, push_category)",
                "Tab start: Started another way (extras: entry_point_push, recipient_id)",
                "Tab start: Started another way",
                "Tab start: Started another way",
                "Tab start: Started another way (extras: profile)",
                "Tab start: Started another way (extras: profile)",
                "Tab start: Started another way (extras: android.intent.extra.shortcut.ID)",
                "Tab start: Started another way (extras: MainActivityAccountHelper.ACCOUNT_SWITCH_EVENT, "
                        + "MainActivityAccountHelper.STARTUP_TAB, profile)",
                "Tab start: Started another way (extras: is_cold_start_reel_tab)",
                "Tab start: Started another way (extras: INSTAGRAM_MAIN_ACTIVITY_INTENT_ENTRANCE_MODULE_EXTRA_FIELD)"),
                startLines());
        String report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Started another way " + starts.length));
        assertTrue(report, report.contains("Start tab skipped, not from the icon " + starts.length));
        assertFalse(report, report.contains("Started from the icon"));
        assertFalse(report, report.contains("Start tab applied"));
    }

    /**
     * #929: the icon's intent that brings a restore back can carry the launcher's own extras too, and
     * Home still opens on it. A Direct push carries keys Instagram's main activity reads as it gets
     * the new intent, and opens what it's for.
     */
    @Test
    public void theIconsIntentWithLauncherExtrasStillBringsARestoreHome() {
        Settings.START_TAB.save(StartTab.ALWAYS_HOME);
        List<Object> switched = recordSwitches();
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Intent[] icons = {launcher().putExtra("profile", 0L), launcher().putExtra("zz_launcher_hint", "x")};
        for (Intent icon : icons) {
            TabStart.forgetForTests();
            TabStart.activityCreated(launcher(), saved("CLIPS", "FEED", "CLIPS"));
            ReelsTab.tabs(BAR);
            assertSame(Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
            SettingsEntry.onNewIntent(activity, icon);
            resumeAndSettle(activity);
        }
        assertEquals(Arrays.asList(Tab.FEED, Tab.FEED), switched);

        TabStart.forgetForTests();
        TabStart.activityCreated(launcher(), saved("CLIPS", "FEED", "CLIPS"));
        ReelsTab.tabs(BAR);
        SettingsEntry.onNewIntent(activity, launcher()
                .putExtra("DirectThreadFragment.DIRECT_THREAD_FRAGMENT_ARGUMENT_IS_FROM_DIRECT_PUSH", true)
                .putExtra("thread_id", "1"));
        resumeAndSettle(activity);
        assertEquals("the push keeps its tab", Arrays.asList(Tab.FEED, Tab.FEED), switched);
        String report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Start tab left to a link or notification after a restore 1"));
    }

    /** Each start's debug line, from its "Tab start: Started" or "Restored" on. */
    private static List<String> startLines() {
        List<String> lines = new ArrayList<>();
        for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
            String msg = item.msg;
            if (msg == null) continue;
            int at = msg.indexOf("Tab start: Started");
            if (at < 0) at = msg.indexOf("Tab start: Restored");
            if (at >= 0) lines.add(msg.substring(at));
        }
        return lines;
    }

    @Test
    public void aNotificationThatOpensATabIsNeverReplacedEvenFromTheIcon() {
        Settings.START_TAB.save(StartTab.SEARCH);
        TabStart.noteStart(launcher(), null);
        ReelsTab.tabs(BAR);
        assertSame("a thread opened by a notification keeps its tab", Tab.DIRECT, ReelsTab.tab(Tab.DIRECT));
        assertSame("and the decision is spent", Tab.FEED, ReelsTab.tab(Tab.FEED));
    }

    @Test
    public void aHiddenOrMissingTabOpensHome() {
        Settings.START_TAB.save(StartTab.SEARCH);
        Settings.HIDE_SEARCH_TAB.save(true);
        assertSame(Tab.FEED, coldStart(launcher(), BAR, Tab.FEED));

        TabStart.forgetForTests();
        Settings.START_TAB.save(StartTab.REELS);
        Settings.HIDE_REELS_TAB.save(true);
        assertSame(Tab.FEED, coldStart(launcher(), BAR, Tab.FEED));
        assertSame("and a Reels first account is sent to Home", Tab.FEED, coldStart(launcher(), BAR, Tab.CLIPS));

        TabStart.forgetForTests();
        Settings.HIDE_REELS_TAB.save(false);
        Settings.START_TAB.save(StartTab.MESSAGES);
        assertSame("Messages isn't on this bar", Tab.FEED, coldStart(launcher(), BAR, Tab.FEED));

        TabStart.forgetForTests();
        List<Tab> withMessages = Arrays.asList(Tab.FEED, Tab.SEARCH, Tab.DIRECT, Tab.PROFILE);
        assertSame("Messages is on this one", Tab.DIRECT, coldStart(launcher(), withMessages, Tab.FEED));
    }

    @Test
    public void pausedOrNotReadyIsStock() {
        Settings.START_TAB.save(StartTab.SEARCH);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try {
            assertSame(Tab.FEED, coldStart(launcher(), BAR, Tab.FEED));
        } finally {
            PauseForTests.resume();
        }
        TabStart.forgetForTests();
        SettingsContextRule.withoutContext(() -> {
            TabStart.noteStart(launcher(), null);
            assertNull(TabStart.landing(Tab.FEED));
        });
    }

    @Test
    public void aStartTabOnAHiddenSearchAndTheRedirectStillAgree() {
        Settings.START_TAB.save(StartTab.PROFILE);
        Settings.HIDE_PROFILE_TAB.save(true);
        @SuppressWarnings("unchecked")
        List<Tab> shown = (List<Tab>) ReelsTab.tabs(BAR);
        assertFalse(shown.contains(Tab.PROFILE));
        TabStart.noteStart(launcher(), null);
        assertSame(Tab.FEED, ReelsTab.tab(Tab.FEED));
    }

    @Test
    public void whatItDidIsCounted() {
        Settings.START_TAB.save(StartTab.SEARCH);
        coldStart(launcher(), BAR, Tab.FEED);
        String report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Start tab applied 1"));

        TabStart.forgetForTests();
        coldStart(new Intent(Intent.ACTION_VIEW), BAR, Tab.FEED);
        report = String.join(" | ", HookStatus.report());
        assertTrue(report, report.contains("Start tab skipped, not from the icon 1"));
    }

    @Test
    public void aTapAfterStartupIsNeverSwapped() {
        Settings.START_TAB.save(StartTab.SEARCH);
        TabStart.noteStart(launcher(), null);
        ReelsTab.tabs(BAR);
        TabStart.noteResumed();
        ShadowSystemClock.advanceBy(Duration.ofMillis(TabStart.STARTUP_MS + 1));
        assertSame("the person's first tap on Home", Tab.FEED, ReelsTab.tab(Tab.FEED));
        assertSame("and on Reels", Tab.CLIPS, ReelsTab.tab(Tab.CLIPS));
        assertSame(Tab.FEED, ReelsTab.tab(Tab.FEED));
    }

    @Test
    public void theStartupRequestStillSwapsJustAfterTheFirstResume() {
        Settings.START_TAB.save(StartTab.SEARCH);
        TabStart.noteStart(launcher(), null);
        ReelsTab.tabs(BAR);
        TabStart.noteResumed();
        ShadowSystemClock.advanceBy(Duration.ofMillis(TabStart.STARTUP_MS - 1));
        assertSame(Tab.SEARCH, ReelsTab.tab(Tab.FEED));
    }
}
