/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.StoryTimeSettingsTest.sectionOf;
import static org.junit.Assert.*;

import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;

/** The tab bar switches: Search, Create and Profile sit under Tab bar and start off, with the Reels tab's patch in the build. */
@RunWith(RobolectricTestRunner.class)
@SuppressWarnings("deprecation")
public class TabSwitchesSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }

    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        Settings.HIDDEN_TAB_BADGES.resetToDefault();
    }

    private void open(PatchFamily... families) throws Exception {
        PatchFamily.inBuildForTests = families.length == 0 ? EnumSet.noneOf(PatchFamily.class) : EnumSet.copyOf(Arrays.asList(families));
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }

    private Preference row(String key) {
        return page.getPreferenceScreen().findPreference(key);
    }

    private Preference titledSection(String title) {
        for (int i = 0; i < page.getPreferenceScreen().getPreferenceCount(); i++) {
            Preference child = page.getPreferenceScreen().getPreference(i);
            if (child instanceof PreferenceGroup && title.equals(String.valueOf(child.getTitle()))) return child;
        }
        return null;
    }

    @Test public void withoutThePatchNoTabRowShows() throws Exception {
        open();
        for (BooleanSettingKey key : keys()) assertNull(key.key, row(key.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.HIDE_SEARCH_TAB.key));
    }

    @Test public void withoutThePatchThereIsNoStartTab() throws Exception {
        open();
        assertNull(row(Settings.START_TAB.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.START_TAB.key));
    }

    @Test public void eachTabHasItsOwnSwitchUnderTabBarThatStartsOffAndAsksForARestart() throws Exception {
        open(PatchFamily.REELS_TAB);
        for (BooleanSettingKey key : keys()) {
            SwitchPreference toggle = (SwitchPreference) row(key.key);
            assertNotNull(key.key, toggle);
            assertEquals("Tab bar", String.valueOf(sectionOf(page.getPreferenceScreen(), toggle).getTitle()));
            assertFalse(key.key, toggle.isChecked());
            assertTrue(key.key, key.rebootApp);
            assertTrue(key.key, PatchFamily.REELS_TAB.switches.stream().anyMatch(setting -> setting.key.equals(key.key)));
            assertTrue(key.key, ConfigurationBackup.eligible().containsKey(key.key));
        }
        Preference home = row(Settings.HIDE_HOME_TAB.key);
        assertEquals("Hide the Home tab", String.valueOf(home.getTitle()));
        assertTrue("says Home stays without a Start tab on the bar", String.valueOf(home.getSummary())
                .contains("pick one other than Home that's on the bar, or Home stays"));
        assertEquals("Hide the Search tab", String.valueOf(row(Settings.HIDE_SEARCH_TAB.key).getTitle()));
        assertEquals("Hide the Create tab", String.valueOf(row(Settings.HIDE_CREATE_TAB.key).getTitle()));
        assertEquals("Hide the Profile tab", String.valueOf(row(Settings.HIDE_PROFILE_TAB.key).getTitle()));
        assertEquals("Show the Messages tab", String.valueOf(row(Settings.SHOW_MESSAGES_TAB.key).getTitle()));
        Preference activity = row(Settings.SHOW_ACTIVITY_TAB.key);
        assertEquals("Show the Activity tab", String.valueOf(activity.getTitle()));
        assertTrue("names the switch that hides the heart", String.valueOf(activity.getSummary())
                .contains("Hide notifications on Home's header"));
        PreferenceGroup tabBar = sectionOf(page.getPreferenceScreen(), home);
        List<String> order = new ArrayList<>();
        for (int i = 0; i < tabBar.getPreferenceCount(); i++) order.add(tabBar.getPreference(i).getKey());
        int after = order.indexOf(Settings.HIDE_HOME_TAB.key);
        assertEquals("the Reels tab's switches come right after Hide the Home tab: " + order,
                Arrays.asList(Settings.HIDE_REELS_TAB.key, Settings.SHOW_REELS_TAB.key), order.subList(after + 1, after + 3));
        assertEquals("Hide the Reels tab", String.valueOf(row(Settings.HIDE_REELS_TAB.key).getTitle()));
        assertEquals("Show the Reels tab", String.valueOf(row(Settings.SHOW_REELS_TAB.key).getTitle()));
        assertNull("Reels lists nothing with only the tab patch", titledSection("Reels"));
        assertNull("the glass bar's rows need their own patch", row(Settings.GLASS_TAB_BAR.key));
    }

    /** The Reels tab's switches sat under Reels before they moved to Tab bar, so a search for Reels still finds them. */
    @Test public void aSearchForReelsStillFindsTheTabSwitches() throws Exception {
        open(PatchFamily.REELS_TAB);
        page.searchSettings("Reels");
        assertNotNull(row(Settings.HIDE_REELS_TAB.key));
        assertNotNull(row(Settings.SHOW_REELS_TAB.key));
        page.searchSettings("Spoof location");
        assertNull(row(Settings.HIDE_REELS_TAB.key));
    }

    /** #298: Hide the Messages tab sits under Tab bar, starts off, needs no restart and points at the header's button. */
    @Test public void hideTheMessagesTabIsATabBarRowThatNeedsNoRestart() throws Exception {
        open(PatchFamily.REELS_TAB);
        SwitchPreference toggle = (SwitchPreference) row(Settings.HIDE_MESSAGES_TAB.key);
        assertNotNull(toggle);
        assertEquals("Hide the Messages tab", String.valueOf(toggle.getTitle()));
        assertEquals("Tab bar", String.valueOf(sectionOf(page.getPreferenceScreen(), toggle).getTitle()));
        assertFalse(toggle.isChecked());
        assertFalse(Settings.HIDE_MESSAGES_TAB.rebootApp);
        assertTrue(String.valueOf(toggle.getSummary()).contains("Messages button on Home's header"));
        assertTrue(PatchFamily.REELS_TAB.switches.stream().anyMatch(setting -> setting.key.equals(Settings.HIDE_MESSAGES_TAB.key)));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_MESSAGES_TAB.key));
    }

    /** #734: Hide the Messages badge sits under Tab bar right after Hide the Messages tab, starts off and asks for a restart. */
    @Test public void hideTheMessagesBadgeIsATabBarRowAfterHideTheMessagesTab() throws Exception {
        open(PatchFamily.REELS_TAB);
        SwitchPreference toggle = (SwitchPreference) row(Settings.HIDE_MESSAGES_BADGE.key);
        assertNotNull(toggle);
        assertEquals("Hide the Messages badge", String.valueOf(toggle.getTitle()));
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), toggle);
        assertEquals("Tab bar", String.valueOf(section.getTitle()));
        int at = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            if (section.getPreference(i) == toggle) at = i;
        }
        assertTrue(at > 0);
        assertEquals(Settings.HIDE_MESSAGES_TAB.key, section.getPreference(at - 1).getKey());
        assertFalse(toggle.isChecked());
        assertEquals(Boolean.FALSE, Settings.HIDE_MESSAGES_BADGE.defaultValue);
        assertTrue(Settings.HIDE_MESSAGES_BADGE.rebootApp);
        assertTrue(String.valueOf(toggle.getSummary()).contains("unread count off the Messages button"));
        assertTrue(PatchFamily.REELS_TAB.switches.stream().anyMatch(setting -> setting.key.equals(Settings.HIDE_MESSAGES_BADGE.key)));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_MESSAGES_BADGE.key));
    }

    /** Hide badges on tabs sits under Tab bar right after Hide the Messages badge, with nothing picked to start. */
    @Test public void hideBadgesOnTabsIsATabBarRowAfterTheMessagesBadge() throws Exception {
        open(PatchFamily.REELS_TAB);
        Preference picker = row(Settings.HIDDEN_TAB_BADGES.key);
        assertNotNull(picker);
        assertEquals("Hide badges on tabs", String.valueOf(picker.getTitle()));
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), picker);
        assertEquals("Tab bar", String.valueOf(section.getTitle()));
        int at = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            if (section.getPreference(i) == picker) at = i;
        }
        assertTrue(at > 0);
        assertEquals(Settings.HIDE_MESSAGES_BADGE.key, section.getPreference(at - 1).getKey());
        assertTrue(String.valueOf(picker.getSummary()).startsWith("Takes the dot or count off each tab you tick."));
        Settings.HIDDEN_TAB_BADGES.save("PROFILE,FEED");
        assertEquals("Badges stay off " + L10n.isolate("Home") + ", " + L10n.isolate("Profile")
                + ". Restart Instagram to see the change.", ListPickerRows.tabBadgesSummary(Settings.HIDDEN_TAB_BADGES.savedValue()));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDDEN_TAB_BADGES.key));
    }

    /** Hide the tab bar with one tab left comes right after the switches that hide tabs and the badge rows. */
    @Test public void hideTheLoneTabBarComesAfterTheSwitchesThatHideTabs() throws Exception {
        open(PatchFamily.REELS_TAB);
        SwitchPreference toggle = (SwitchPreference) row(Settings.HIDE_LONE_TAB_BAR.key);
        assertNotNull(toggle);
        assertEquals("Hide the tab bar with one tab left", String.valueOf(toggle.getTitle()));
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), toggle);
        int at = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            if (section.getPreference(i) == toggle) at = i;
        }
        assertTrue(at > 0);
        assertEquals(Settings.HIDDEN_TAB_BADGES.key, section.getPreference(at - 1).getKey());
        assertTrue(String.valueOf(toggle.getSummary()).contains("Back still works"));
    }

    /** #793: Full-size Reels icon sits under Tab bar right after Tab icon size, starts off and needs no restart. */
    @Test public void fullSizeReelsIconIsATabBarRowAfterTabIconSize() throws Exception {
        open(PatchFamily.REELS_TAB);
        SwitchPreference toggle = (SwitchPreference) row(Settings.FULL_SIZE_REELS_ICON.key);
        assertNotNull(toggle);
        assertEquals("Full-size Reels icon", String.valueOf(toggle.getTitle()));
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), toggle);
        assertEquals("Tab bar", String.valueOf(section.getTitle()));
        int at = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            if (section.getPreference(i) == toggle) at = i;
        }
        assertTrue(at > 0);
        assertEquals(Settings.TAB_ICON_SIZE.key, section.getPreference(at - 1).getKey());
        assertFalse(toggle.isChecked());
        assertEquals(Boolean.FALSE, Settings.FULL_SIZE_REELS_ICON.defaultValue);
        assertFalse("the icon changes on the next frame", Settings.FULL_SIZE_REELS_ICON.rebootApp);
        assertTrue(String.valueOf(toggle.getSummary()).contains("as big as the icons beside it"));
        assertTrue(PatchFamily.REELS_TAB.switches.stream().anyMatch(setting -> setting.key.equals(Settings.FULL_SIZE_REELS_ICON.key)));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.FULL_SIZE_REELS_ICON.key));
    }

    /** #1038: Tab names sits under Tab bar right after Full-size Reels icon, starts off and needs no restart. */
    @Test public void tabNamesIsATabBarRowAfterFullSizeReelsIcon() throws Exception {
        open(PatchFamily.REELS_TAB);
        SwitchPreference toggle = (SwitchPreference) row(Settings.TAB_NAMES.key);
        assertNotNull(toggle);
        assertEquals("Tab names", String.valueOf(toggle.getTitle()));
        assertEquals("Writes each tab's name under its icon, the way Instagram names it in your language. The icons "
                + "move up to make room. With Glass tab bar, Tall gives the names more room.", String.valueOf(toggle.getSummary()));
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), toggle);
        assertEquals("Tab bar", String.valueOf(section.getTitle()));
        int at = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            if (Settings.TAB_NAMES.key.equals(section.getPreference(i).getKey())) at = i;
        }
        assertTrue(at > 0);
        assertEquals(Settings.FULL_SIZE_REELS_ICON.key, section.getPreference(at - 1).getKey());
        assertFalse(toggle.isChecked());
        assertEquals(Boolean.FALSE, Settings.TAB_NAMES.defaultValue);
        assertFalse("the names change on the next frame", Settings.TAB_NAMES.rebootApp);
        assertTrue(PatchFamily.REELS_TAB.switches.stream().anyMatch(setting -> setting.key.equals(Settings.TAB_NAMES.key)));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.TAB_NAMES.key));
    }

    @Test public void withoutThePatchThereIsNoTabIconSize() throws Exception {
        open();
        assertNull(row(Settings.TAB_ICON_SIZE.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.TAB_ICON_SIZE.key));
    }

    /** #541: the tab icon size is a list under Tab bar, starting at Instagram's size and taking effect without a restart. */
    @Test public void tabIconSizeIsAChoiceUnderTabBarThatStartsAtInstagramsSize() throws Exception {
        try {
            open(PatchFamily.REELS_TAB);
            Preference found = row(Settings.TAB_ICON_SIZE.key);
            assertTrue(found instanceof HushgramPreferenceFragment.TabIconSizeRow);
            HushgramPreferenceFragment.TabIconSizeRow choice = (HushgramPreferenceFragment.TabIconSizeRow) found;
            assertEquals("Tab icon size", String.valueOf(choice.getTitle()));
            assertEquals("Tab bar", String.valueOf(sectionOf(page.getPreferenceScreen(), choice).getTitle()));
            List<String> entries = new ArrayList<>();
            for (CharSequence entry : choice.getEntries()) entries.add(String.valueOf(entry));
            assertEquals(Arrays.asList("Instagram's size", "110%", "120%", "130%", "140%", "150%"), entries);
            assertEquals("INSTAGRAM", choice.getValue());
            assertEquals("The icons on the tab bar are the size Instagram gives them.", String.valueOf(choice.getSummary()));
            assertFalse("the icons change on the next frame", Settings.TAB_ICON_SIZE.rebootApp);
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.TAB_ICON_SIZE.key));

            choice.setValue("PERCENT_130");
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            assertEquals(app.hushgram.extension.instagram.misc.TabIconSize.PERCENT_130, Settings.TAB_ICON_SIZE.savedValue());
            assertEquals("The icons on the tab bar are 130% of the size Instagram gives them.",
                    String.valueOf(choice.getSummary()).replaceAll("\\P{ASCII}", ""));

            page.searchSettings("icon size");
            assertNotNull("a search finds it", row(Settings.TAB_ICON_SIZE.key));
        } finally {
            Settings.TAB_ICON_SIZE.resetToDefault();
        }
    }

    @Test public void theStartTabIsAChoiceUnderTabBarThatStartsAtHome() throws Exception {
        open(PatchFamily.REELS_TAB);
        Preference found = row(Settings.START_TAB.key);
        assertTrue(found instanceof HushgramPreferenceFragment.StartTabRow);
        HushgramPreferenceFragment.StartTabRow choice = (HushgramPreferenceFragment.StartTabRow) found;
        assertEquals("Tab bar", String.valueOf(sectionOf(page.getPreferenceScreen(), choice).getTitle()));
        List<String> entries = new java.util.ArrayList<>();
        for (CharSequence entry : choice.getEntries()) entries.add(String.valueOf(entry));
        assertEquals(Arrays.asList("Home", "Always Home", "Search", "Messages", "Reels", "Profile"), entries);
        assertEquals("HOME", choice.getValue());
        assertEquals("Instagram opens the way it always has, which can be Reels if you left it there.",
                String.valueOf(choice.getSummary()));
        assertTrue(Settings.START_TAB.rebootApp);
        assertEquals(app.hushgram.extension.instagram.reels.StartTab.HOME, Settings.START_TAB.get());

        choice.setValue("SEARCH");
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertEquals(app.hushgram.extension.instagram.reels.StartTab.SEARCH, Settings.START_TAB.savedValue());
        assertTrue(String.valueOf(choice.getSummary()).replaceAll("[\u2068\u2069]", "").startsWith("Instagram opens on Search when you start it from its icon."));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.START_TAB.key));

        choice.setValue("ALWAYS_HOME");
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertEquals(app.hushgram.extension.instagram.reels.StartTab.ALWAYS_HOME, Settings.START_TAB.savedValue());
        assertTrue(String.valueOf(choice.getSummary()),
                String.valueOf(choice.getSummary()).startsWith("Instagram opens on Home when you start it from its icon, even if"));
        Settings.START_TAB.resetToDefault();
    }

    @Test public void activityIsAStartTabChoiceWhileShowTheActivityTabPutsItOnTheBar() throws Exception {
        List<String> without = Arrays.asList("Home", "Always Home", "Search", "Messages", "Reels", "Profile");
        List<String> with = Arrays.asList("Home", "Always Home", "Search", "Messages", "Reels", "Activity", "Profile");
        try {
            open(PatchFamily.REELS_TAB);
            HushgramPreferenceFragment.StartTabRow choice = (HushgramPreferenceFragment.StartTabRow) row(Settings.START_TAB.key);
            assertEquals(without, entriesOf(choice));

            // The switch is on the same page, so turning it on lists Activity the next time the list opens.
            Settings.SHOW_ACTIVITY_TAB.save(true);
            choice.showDialog(null);
            android.app.AlertDialog dialog = (android.app.AlertDialog) choice.getDialog();
            assertEquals(with, entriesOf(choice));
            assertEquals(with.size(), dialog.getListView().getCount());
            dialog.dismiss();
            org.robolectric.shadows.ShadowLooper.idleMainLooper();

            choice.setValue("ACTIVITY");
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            assertEquals(app.hushgram.extension.instagram.reels.StartTab.ACTIVITY, Settings.START_TAB.savedValue());
            assertTrue(String.valueOf(choice.getSummary()).replaceAll("[\u2068\u2069]", "")
                    .startsWith("Instagram opens on Activity when you start it from its icon."));

            // Off again, a chosen Activity stays listed so the list still shows what's chosen.
            Settings.SHOW_ACTIVITY_TAB.save(false);
            choice.listChoices();
            assertEquals(with, entriesOf(choice));
            choice.setValue("HOME");
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            choice.listChoices();
            assertEquals(without, entriesOf(choice));
        } finally {
            Settings.SHOW_ACTIVITY_TAB.resetToDefault();
            Settings.START_TAB.resetToDefault();
        }
    }

    private static List<String> entriesOf(HushgramPreferenceFragment.StartTabRow choice) {
        List<String> entries = new ArrayList<>();
        for (CharSequence entry : choice.getEntries()) entries.add(String.valueOf(entry));
        return entries;
    }

    private static final class BooleanSettingKey {
        final String key;
        final boolean rebootApp;

        BooleanSettingKey(app.hushgram.extension.shared.settings.BooleanSetting setting) {
            key = setting.key;
            rebootApp = setting.rebootApp;
        }
    }

    private static List<BooleanSettingKey> keys() {
        return Arrays.asList(new BooleanSettingKey(Settings.HIDE_HOME_TAB),
                new BooleanSettingKey(Settings.HIDE_SEARCH_TAB), new BooleanSettingKey(Settings.HIDE_CREATE_TAB),
                new BooleanSettingKey(Settings.HIDE_PROFILE_TAB), new BooleanSettingKey(Settings.SHOW_MESSAGES_TAB),
                new BooleanSettingKey(Settings.SHOW_ACTIVITY_TAB), new BooleanSettingKey(Settings.HIDE_LONE_TAB_BAR));
    }
}
