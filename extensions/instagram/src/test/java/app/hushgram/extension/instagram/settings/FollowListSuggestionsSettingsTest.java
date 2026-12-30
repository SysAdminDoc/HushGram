/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.preference.PreferenceGroup;
import android.widget.ListView;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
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
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;
import app.hushgram.extension.instagram.profile.NotificationKinds;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Hide suggested people's switches: the profile rows under Profiles, the Notifications page rows under Notifications, each starting off, kept in a backup and off while paused. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class FollowListSuggestionsSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.HIDE_FOLLOW_LIST_SUGGESTIONS.resetToDefault();
        Settings.HIDE_PROFILE_COMPLETION.resetToDefault();
        Settings.HIDE_FOLLOW_BACK_SUGGESTIONS.resetToDefault();
        Settings.HIDE_NOTIFICATION_SUGGESTIONS.resetToDefault();
        Settings.HIDDEN_NOTIFICATION_KINDS.resetToDefault();
        forgetKinds();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    private static void forgetKinds() {
        RuntimeEnvironment.getApplication().getSharedPreferences(NotificationKinds.STORE, Context.MODE_PRIVATE).edit().clear().commit();
        NotificationKinds.forgetForTests();
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.HIDE_FOLLOW_LIST_SUGGESTIONS.resetToDefault();
        Settings.HIDE_PROFILE_COMPLETION.resetToDefault();
        Settings.HIDE_FOLLOW_BACK_SUGGESTIONS.resetToDefault();
        Settings.HIDE_NOTIFICATION_SUGGESTIONS.resetToDefault();
        Settings.CLEAR_NOTIFICATIONS.resetToDefault();
        Settings.HIDDEN_NOTIFICATION_KINDS.resetToDefault();
        forgetKinds();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(EnumSet<PatchFamily> build) throws Exception {
        PatchFamily.inBuildForTests = build;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    @Test public void theSwitchIsUnderProfilesAfterSuggestedPeopleAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_SUGGESTIONS));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.HIDE_FOLLOW_LIST_SUGGESTIONS.key);
        assertNotNull(row);
        assertEquals("Hide Suggested for you on follow lists", row.getTitle().toString());
        String summary = String.valueOf(row.getSummary());
        assertTrue("names the Suggested tab and the mutual list (#302): " + summary,
                summary.contains("the Suggested tab off other people's follow lists") && summary.contains("mutual lists"));
        assertEquals("Profiles", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(Settings.HIDE_FOLLOW_LIST_SUGGESTIONS.get());
        PreferenceGroup profiles = row.getParent();
        String[] keys = new String[profiles.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = profiles.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.HIDE_PROFILE_SUGGESTIONS.key, keys[Arrays.asList(keys).indexOf(Settings.HIDE_FOLLOW_LIST_SUGGESTIONS.key) - 1]);
        assertTrue(PatchFamily.PROFILE_SUGGESTIONS.switches.contains(Settings.HIDE_FOLLOW_LIST_SUGGESTIONS));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_FOLLOW_LIST_SUGGESTIONS.key));
    }
    /** #159: Hide Complete your profile comes right after the follow list switch, starts off and is kept in a backup. */
    @Test public void hideCompleteYourProfileComesNextAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_SUGGESTIONS));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.HIDE_PROFILE_COMPLETION.key);
        assertNotNull(row);
        assertEquals("Hide Complete your profile", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().contains("off your own profile"));
        PreferenceGroup profiles = row.getParent();
        assertEquals("Profiles", profiles.getTitle().toString());
        String[] keys = new String[profiles.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = profiles.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.HIDE_FOLLOW_LIST_SUGGESTIONS.key,
                keys[Arrays.asList(keys).indexOf(Settings.HIDE_PROFILE_COMPLETION.key) - 1]);
        assertFalse(Settings.HIDE_PROFILE_COMPLETION.get());
        assertTrue(PatchFamily.PROFILE_SUGGESTIONS.switches.contains(Settings.HIDE_PROFILE_COMPLETION));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_PROFILE_COMPLETION.key));
    }
    /** #161: Hide People you don't follow back is the first row under Notifications when grouping isn't in the build, starts off, is kept in a backup and answers off while paused. */
    @Test public void hidePeopleYouDontFollowBackComesNextAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_SUGGESTIONS));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.HIDE_FOLLOW_BACK_SUGGESTIONS.key);
        assertNotNull(row);
        assertEquals("Hide People you don't follow back", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().contains("new followers stay"));
        PreferenceGroup notifications = row.getParent();
        assertEquals("Notifications", notifications.getTitle().toString());
        assertEquals(Settings.HIDE_FOLLOW_BACK_SUGGESTIONS.key, notifications.getPreference(0).getKey());
        assertNull("the Profiles rows don't follow it here", notifications.findPreference(Settings.HIDE_PROFILE_COMPLETION.key));
        assertFalse(Settings.HIDE_FOLLOW_BACK_SUGGESTIONS.get());
        assertTrue(PatchFamily.PROFILE_SUGGESTIONS.switches.contains(Settings.HIDE_FOLLOW_BACK_SUGGESTIONS));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_FOLLOW_BACK_SUGGESTIONS.key));
        Settings.HIDE_FOLLOW_BACK_SUGGESTIONS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.HIDE_FOLLOW_BACK_SUGGESTIONS.get());
        assertTrue(Settings.HIDE_FOLLOW_BACK_SUGGESTIONS.savedValue());
    }
    /**
     * With grouping in the build too, the Notifications page's switches come after Group by type, the mute list and
     * Mute reaction notifications (#1248).
     */
    @Test public void withGroupingTheNotificationsPageSwitchesFollowGroupByType() throws Exception {
        open(EnumSet.of(PatchFamily.NOTIFICATION_GROUPS, PatchFamily.PROFILE_SUGGESTIONS));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.HIDE_FOLLOW_BACK_SUGGESTIONS.key);
        PreferenceGroup notifications = row.getParent();
        assertEquals("Notifications", notifications.getTitle().toString());
        String[] keys = new String[notifications.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = notifications.getPreference(i).getKey();
        assertEquals(Arrays.asList(Settings.GROUP_NOTIFICATIONS.key, Settings.GROUP_NOTIFICATIONS_BY_TYPE.key,
                Settings.MUTED_NOTIFICATION_CHANNELS.key, Settings.MUTE_REACTION_PUSHES.key, Settings.HIDE_FOLLOW_BACK_SUGGESTIONS.key,
                Settings.HIDE_NOTIFICATION_SUGGESTIONS.key, Settings.HIDE_NOTIFICATION_CHANNEL_INVITES.key,
                Settings.HIDE_NOTIFICATION_FEATURED.key, Settings.HIDDEN_NOTIFICATION_KINDS.key,
                Settings.HIDE_FEATURED_DOT.key, Settings.HIDE_HEART_BADGE.key, Settings.CLEAR_NOTIFICATIONS.key),
                Arrays.asList(keys));
        assertEquals("Group or mute Instagram's notifications, and take suggestions off the Notifications page.",
                ((HushgramPreferenceFragment.Heading) notifications).intro);
    }
    /** A search for Profiles, where they used to be, still finds the moved rows and nothing else under Notifications. */
    @Test public void aSearchForProfilesStillFindsTheMovedRows() throws Exception {
        open(EnumSet.of(PatchFamily.NOTIFICATION_GROUPS, PatchFamily.PROFILE_SUGGESTIONS));
        page.searchSettings("Profiles");
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_FOLLOW_BACK_SUGGESTIONS.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_NOTIFICATION_SUGGESTIONS.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_NOTIFICATION_FEATURED.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_FEATURED_DOT.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_HEART_BADGE.key));
        assertNull("grouping never sat under Profiles", page.getPreferenceScreen().findPreference(Settings.GROUP_NOTIFICATIONS.key));
    }
    /** #181: Hide suggestions in notifications comes right after Hide People you don't follow back under Notifications, starts off, is kept in a backup and answers off while paused. */
    @Test public void hideSuggestionsInNotificationsComesNextAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_SUGGESTIONS));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.HIDE_NOTIFICATION_SUGGESTIONS.key);
        assertNotNull(row);
        assertEquals("Hide suggestions in notifications", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().contains("new followers stay"));
        PreferenceGroup notifications = row.getParent();
        assertEquals("Notifications", notifications.getTitle().toString());
        String[] keys = new String[notifications.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = notifications.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.HIDE_FOLLOW_BACK_SUGGESTIONS.key,
                keys[Arrays.asList(keys).indexOf(Settings.HIDE_NOTIFICATION_SUGGESTIONS.key) - 1]);
        assertFalse(Settings.HIDE_NOTIFICATION_SUGGESTIONS.get());
        assertTrue(PatchFamily.PROFILE_SUGGESTIONS.switches.contains(Settings.HIDE_NOTIFICATION_SUGGESTIONS));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_NOTIFICATION_SUGGESTIONS.key));
        Settings.HIDE_NOTIFICATION_SUGGESTIONS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.HIDE_NOTIFICATION_SUGGESTIONS.get());
        assertTrue(Settings.HIDE_NOTIFICATION_SUGGESTIONS.savedValue());
    }
    /** #259: Hide channel invites in notifications comes right after Hide suggestions in notifications, starts off and is kept in a backup. */
    @Test public void hideChannelInvitesComesAfterSuggestionsAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_SUGGESTIONS));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.HIDE_NOTIFICATION_CHANNEL_INVITES.key);
        assertNotNull(row);
        assertEquals("Hide channel invites in notifications", row.getTitle().toString());
        PreferenceGroup notifications = row.getParent();
        assertEquals("Notifications", notifications.getTitle().toString());
        String[] keys = new String[notifications.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = notifications.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.HIDE_NOTIFICATION_SUGGESTIONS.key,
                keys[Arrays.asList(keys).indexOf(Settings.HIDE_NOTIFICATION_CHANNEL_INVITES.key) - 1]);
        assertFalse(Settings.HIDE_NOTIFICATION_CHANNEL_INVITES.get());
        assertTrue(PatchFamily.PROFILE_SUGGESTIONS.switches.contains(Settings.HIDE_NOTIFICATION_CHANNEL_INVITES));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_NOTIFICATION_CHANNEL_INVITES.key));
    }
    /** #756: Hide notifications by type comes after Hide Featured in notifications, hides nothing to start, is kept in a backup and shows in the report. */
    @Test public void hideByTypeFollowsFeaturedAndStartsEmpty() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_SUGGESTIONS));
        android.preference.Preference row = kindsRow();
        assertNotNull(row);
        assertEquals("Hide notifications by type", row.getTitle().toString());
        assertEquals("Takes the kinds of notifications you tick off the Notifications page. The list fills in as Instagram sends them.",
                row.getSummary().toString());
        PreferenceGroup notifications = row.getParent();
        assertEquals("Notifications", notifications.getTitle().toString());
        String[] keys = new String[notifications.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = notifications.getPreference(i).getKey();
        assertEquals(Arrays.toString(keys), Settings.HIDE_NOTIFICATION_FEATURED.key,
                keys[Arrays.asList(keys).indexOf(Settings.HIDDEN_NOTIFICATION_KINDS.key) - 1]);
        assertEquals("", Settings.HIDDEN_NOTIFICATION_KINDS.get());
        assertEquals(Collections.singletonList(Settings.HIDDEN_NOTIFICATION_KINDS), PatchFamily.PROFILE_SUGGESTIONS.choices());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDDEN_NOTIFICATION_KINDS.key));
        assertEquals("comment_like,user_followed", ConfigurationBackup.accepted(Settings.HIDDEN_NOTIFICATION_KINDS,
                "string", "comment_like,user_followed"));
        assertEquals("", ConfigurationBackup.accepted(Settings.HIDDEN_NOTIFICATION_KINDS, "string", ""));
        assertNull("out of order", ConfigurationBackup.accepted(Settings.HIDDEN_NOTIFICATION_KINDS, "string",
                "user_followed,comment_like"));
        assertNull("not a kind", ConfigurationBackup.accepted(Settings.HIDDEN_NOTIFICATION_KINDS, "string", "bad name"));
        for (app.hushgram.extension.shared.settings.BooleanSetting each : PatchFamily.PROFILE_SUGGESTIONS.switches) each.save(false);
        try {
            String report = PatchFamily.reportLines(EnumSet.of(PatchFamily.PROFILE_SUGGESTIONS), false).get(0);
            assertTrue(report, report.contains(": disabled by its switch ("));
            Settings.HIDDEN_NOTIFICATION_KINDS.save("user_followed");
            report = PatchFamily.reportLines(EnumSet.of(PatchFamily.PROFILE_SUGGESTIONS), false).get(0);
            assertTrue("a ticked kind acts with every switch off: " + report, report.contains(": on ("));
            assertTrue(report, report.contains(Settings.HIDDEN_NOTIFICATION_KINDS.key + "=user_followed"));
        } finally {
            for (app.hushgram.extension.shared.settings.BooleanSetting each : PatchFamily.PROFILE_SUGGESTIONS.switches) each.resetToDefault();
        }
    }
    /** #756: before the notifications have loaded, the list says to open them once. */
    @Test public void hideByTypeWithNothingSeenSaysToOpenTheNotifications() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_SUGGESTIONS));
        AlertDialog dialog = openKinds();
        assertTrue(dialog.isShowing());
        assertEquals("No notifications seen yet. Open your notifications in Instagram once, then come back here.",
                org.robolectric.Shadows.shadowOf(dialog).getMessage().toString());
    }
    /** #756: the list offers each kind seen with its line, saves a tick at once, and Show all clears it without closing. */
    @Test public void tickingAKindHidesItAndShowAllClears() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_SUGGESTIONS));
        String commented = "dana also commented on erin's post: so true";
        RuntimeEnvironment.getApplication().getSharedPreferences(NotificationKinds.STORE, Context.MODE_PRIVATE).edit()
                .putString("user_followed", "carol started following you.")
                .putString("comment_subscribed", commented)
                .commit();
        NotificationKinds.forgetForTests();
        AlertDialog dialog = openKinds();
        ListView list = dialog.getListView();
        assertEquals(2, list.getCount());
        assertEquals(commented + "\ncomment_subscribed", list.getItemAtPosition(0).toString());
        assertEquals("carol started following you.\nuser_followed", list.getItemAtPosition(1).toString());
        assertFalse(list.isItemChecked(0));

        tap(list, 0);
        assertEquals("comment_subscribed", Settings.HIDDEN_NOTIFICATION_KINDS.get());
        tap(list, 1);
        assertEquals("comment_subscribed,user_followed", Settings.HIDDEN_NOTIFICATION_KINDS.get());
        assertEquals("2 kinds of notification are hidden.", kindsRow().getSummary().toString());
        tap(list, 1);
        assertEquals("1 kind of notification is hidden.", kindsRow().getSummary().toString());

        assertEquals("Show all", dialog.getButton(AlertDialog.BUTTON_NEUTRAL).getText().toString());
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("", Settings.HIDDEN_NOTIFICATION_KINDS.get());
        assertFalse(list.isItemChecked(0));
        assertTrue(dialog.isShowing());
        assertTrue(kindsRow().getSummary().toString(), kindsRow().getSummary().toString().startsWith("Takes the kinds"));
    }
    private android.preference.Preference kindsRow() {
        return page.getPreferenceScreen().findPreference(Settings.HIDDEN_NOTIFICATION_KINDS.key);
    }
    private AlertDialog openKinds() {
        android.preference.Preference row = kindsRow();
        row.getOnPreferenceClickListener().onPreferenceClick(row);
        ShadowLooper.idleMainLooper();
        return ShadowAlertDialog.getLatestAlertDialog();
    }
    private static void tap(ListView list, int at) {
        assertTrue(list.performItemClick(list.getAdapter().getView(at, null, list), at, list.getItemIdAtPosition(at)));
        ShadowLooper.idleMainLooper();
    }
    @Test public void aSavedSwitchAnswersOffWhilePaused() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_SUGGESTIONS));
        Settings.HIDE_FOLLOW_LIST_SUGGESTIONS.save(true);
        assertTrue(Settings.HIDE_FOLLOW_LIST_SUGGESTIONS.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.HIDE_FOLLOW_LIST_SUGGESTIONS.get());
        assertTrue(Settings.HIDE_FOLLOW_LIST_SUGGESTIONS.savedValue());
    }
    /** #1291: the Clear all switch comes last under Notifications, starts off, is kept in a backup and answers off while paused. */
    @Test public void clearAllComesLastUnderNotificationsAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_SUGGESTIONS));
        android.preference.Preference row = page.getPreferenceScreen().findPreference(Settings.CLEAR_NOTIFICATIONS.key);
        assertNotNull(row);
        assertEquals("Clear all button in notifications", row.getTitle().toString());
        assertTrue(row.getSummary().toString(), row.getSummary().toString().contains("on this phone only"));
        PreferenceGroup notifications = row.getParent();
        assertEquals("Notifications", notifications.getTitle().toString());
        assertEquals(row, notifications.getPreference(notifications.getPreferenceCount() - 1));
        assertFalse(Settings.CLEAR_NOTIFICATIONS.get());
        assertTrue(PatchFamily.PROFILE_SUGGESTIONS.switches.contains(Settings.CLEAR_NOTIFICATIONS));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.CLEAR_NOTIFICATIONS.key));
        Settings.CLEAR_NOTIFICATIONS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.CLEAR_NOTIFICATIONS.get());
        assertTrue(Settings.CLEAR_NOTIFICATIONS.savedValue());
    }
    @Test public void missingPatchHasNoSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.PROFILE_HIGHLIGHTS));
        assertNull(page.getPreferenceScreen().findPreference(Settings.CLEAR_NOTIFICATIONS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_FOLLOW_LIST_SUGGESTIONS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_PROFILE_COMPLETION.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_FOLLOW_BACK_SUGGESTIONS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_NOTIFICATION_SUGGESTIONS.key));
    }
}
