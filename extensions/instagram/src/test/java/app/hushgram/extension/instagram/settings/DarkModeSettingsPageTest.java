/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.res.Configuration;
import android.preference.Preference;
import android.preference.SwitchPreference;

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
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Settings page follows dark mode (#930): on to start. While it's on, the page is white while
 * Instagram is light and dark while Instagram is dark. Off, the page stays dark. The redesigned
 * page has no Black, Light or Instagram look switches, so nothing else decides.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37}, qualifiers = "w320dp-h640dp-xhdpi")
@SuppressWarnings("deprecation")
public class DarkModeSettingsPageTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
        Settings.SETTINGS_FOLLOW_DARK_MODE.resetToDefault();
        ScreenColors.settingsClosedForTests();
        ScreenColors.forgetNightForTests();
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS, PatchFamily.FOLLOWING_FEED,
                PatchFamily.NOTIFICATION_GROUPS);
    }

    @After public void close() throws Exception {
        // The look, the night Instagram was last seen in and the open count are process-wide.
        try {
            if (controller != null) controller.close();
            Utils.awaitBackgroundTasksForTests();
        } finally {
            PatchFamily.inBuildForTests = null;
            ScreenColors.shown = null;
            ScreenColors.settingsClosedForTests();
            ScreenColors.forgetNightForTests();
            Settings.SETTINGS_FOLLOW_DARK_MODE.resetToDefault();
            HushgramPreferenceFragment.riskNoticeOffForTests = false;
            SettingsEntry.onClosedByUser();
        }
    }

    /** A screen of Instagram's in its dark or light mode, as the settings open over it. */
    private static Activity instagramScreen(boolean night) {
        Activity screen = Robolectric.buildActivity(Activity.class).setup().get();
        Configuration config = new Configuration(screen.getResources().getConfiguration());
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (night ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        screen.getResources().updateConfiguration(config, screen.getResources().getDisplayMetrics());
        return screen;
    }

    private void open() throws Exception {
        ScreenColors.settingsOpened();
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
    }

    private SwitchPreference followSwitch() {
        Preference row = page.findPreference(Settings.SETTINGS_FOLLOW_DARK_MODE.key);
        assertTrue("no Settings page follows dark mode switch", row instanceof SwitchPreference);
        return (SwitchPreference) row;
    }

    /** What a tap on the switch does: its change listener, then the new state. */
    private void flip(boolean on) {
        SwitchPreference row = followSwitch();
        assertTrue(row.getOnPreferenceChangeListener().onPreferenceChange(row, on));
        row.setChecked(on);
        ShadowLooper.idleMainLooper();
    }

    @Test public void itStartsOnInSettingsEntry() throws Exception {
        open();
        SwitchPreference follow = followSwitch();
        assertEquals("Settings page follows dark mode", follow.getTitle().toString());
        assertTrue("on to start", follow.isChecked());
        assertTrue(Settings.SETTINGS_FOLLOW_DARK_MODE.savedValue());
        assertNotNull("in Settings entry", follow.getParent());
        assertEquals("Settings entry", String.valueOf(((Preference) follow.getParent()).getTitle()));
    }

    @Test public void onThePageFollowsInstagramsDarkMode() {
        ScreenColors.followNight(instagramScreen(false));
        assertSame("white over a light Instagram", ScreenColors.LIGHT, ScreenColors.settingsPage());
        ScreenColors.followNight(instagramScreen(true));
        assertSame("dark over a dark Instagram", ScreenColors.BLACK, ScreenColors.settingsPage());
    }

    @Test public void offThePageStaysDarkOverALightInstagram() {
        Settings.SETTINGS_FOLLOW_DARK_MODE.save(false);
        ScreenColors.followNight(instagramScreen(false));
        assertSame("dark over a light Instagram", ScreenColors.BLACK, ScreenColors.settingsPage());
        ScreenColors.followNight(instagramScreen(true));
        assertSame("and over a dark one", ScreenColors.BLACK, ScreenColors.settingsPage());
    }

    @Test public void beforeAnyScreenTheAppsOwnNightDecides() {
        Configuration config = RuntimeEnvironment.getApplication().getResources().getConfiguration();
        boolean night = (config.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        assertSame(night ? ScreenColors.BLACK : ScreenColors.LIGHT, ScreenColors.settingsPage());
    }

    @Test public void theOpenPageTakesTheLookAndTheHeader() throws Exception {
        ScreenColors.followNight(instagramScreen(false));
        open();
        assertSame(ScreenColors.LIGHT, ScreenColors.current());
        assertEquals("the header leads the page", SettingsHeader.KEY,
                page.getPreferenceScreen().getPreference(0).getKey());
    }

    @Test public void aFlipOnTheOpenPageChangesTheLookAtOnce() throws Exception {
        ScreenColors.followNight(instagramScreen(false));
        open();
        assertSame(ScreenColors.LIGHT, ScreenColors.current());
        flip(false);
        assertFalse(Settings.SETTINGS_FOLLOW_DARK_MODE.savedValue());
        assertSame("off, the page goes dark", ScreenColors.BLACK, ScreenColors.current());
        flip(true);
        assertSame("on, it follows Instagram again", ScreenColors.LIGHT, ScreenColors.current());
    }

    @Test public void aBackupKeepsIt() {
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SETTINGS_FOLLOW_DARK_MODE.key));
    }
}
