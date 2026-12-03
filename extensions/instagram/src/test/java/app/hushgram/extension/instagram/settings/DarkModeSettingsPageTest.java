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
 * Settings page follows dark mode (#930): off to start, right under Light settings page. While
 * it's on, the page is white while Instagram is light and the dark look while Instagram is dark,
 * the black one when Black settings page is on, whatever Light settings page says. Instagram
 * settings page still takes the place of both.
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
        Settings.CATEGORY_PAGES.save(true);
        Settings.SETTINGS_BLACK_LOOK.resetToDefault();
        Settings.SETTINGS_LIGHT_LOOK.resetToDefault();
        Settings.SETTINGS_INSTAGRAM_LOOK.resetToDefault();
        Settings.SETTINGS_FOLLOW_DARK_MODE.resetToDefault();
        ScreenColors.settingsClosedForTests();
        ScreenColors.forgetNightForTests();
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS, PatchFamily.FOLLOWING_FEED,
                PatchFamily.NOTIFICATION_GROUPS);
    }

    @After public void close() throws Exception {
        // The looks, the night Instagram was last seen in and the open count are process-wide.
        try {
            if (controller != null) controller.close();
            Utils.awaitBackgroundTasksForTests();
        } finally {
            PatchFamily.inBuildForTests = null;
            ScreenColors.shown = null;
            ScreenColors.settingsClosedForTests();
            ScreenColors.forgetNightForTests();
            Settings.SETTINGS_FOLLOW_DARK_MODE.resetToDefault();
            Settings.SETTINGS_INSTAGRAM_LOOK.resetToDefault();
            Settings.SETTINGS_LIGHT_LOOK.resetToDefault();
            Settings.SETTINGS_BLACK_LOOK.resetToDefault();
            Settings.CATEGORY_PAGES.resetToDefault();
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

    @Test public void itStartsOffRightUnderTheLightSwitch() throws Exception {
        open();
        SwitchPreference follow = followSwitch();
        assertEquals("Settings page follows dark mode", follow.getTitle().toString());
        assertFalse("off to start", follow.isChecked());
        Preference light = page.findPreference(Settings.SETTINGS_LIGHT_LOOK.key);
        assertNotNull(light);
        assertSame(light.getParent(), follow.getParent());
        assertEquals(light.getOrder() + 1, follow.getOrder());
    }

    @Test public void offTheLooksStayAsTheyWere() {
        ScreenColors.followNight(instagramScreen(true));
        Settings.SETTINGS_LIGHT_LOOK.save(true);
        assertSame("Light settings page stays white over a dark Instagram", ScreenColors.LIGHT, ScreenColors.settingsPage());
        Settings.SETTINGS_LIGHT_LOOK.save(false);
        ScreenColors.followNight(instagramScreen(false));
        assertSame("the black look stays black over a light Instagram", ScreenColors.BLACK, ScreenColors.settingsPage());
    }

    @Test public void onTheLookFollowsInstagramsDarkMode() {
        Settings.SETTINGS_FOLLOW_DARK_MODE.save(true);
        ScreenColors.followNight(instagramScreen(false));
        assertSame("white over a light Instagram", ScreenColors.LIGHT, ScreenColors.settingsPage());
        ScreenColors.followNight(instagramScreen(true));
        assertSame("black over a dark Instagram", ScreenColors.BLACK, ScreenColors.settingsPage());
        Settings.SETTINGS_BLACK_LOOK.save(false);
        assertSame("charcoal over a dark Instagram with Black settings page off",
                ScreenColors.DEFAULT, ScreenColors.settingsPage());
        Settings.SETTINGS_LIGHT_LOOK.save(true);
        assertSame("Light settings page doesn't turn a dark Instagram's page white",
                ScreenColors.DEFAULT, ScreenColors.settingsPage());
    }

    @Test public void beforeAnyScreenTheAppsOwnNightDecides() {
        Settings.SETTINGS_FOLLOW_DARK_MODE.save(true);
        Configuration config = RuntimeEnvironment.getApplication().getResources().getConfiguration();
        boolean night = (config.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        assertSame(night ? ScreenColors.BLACK : ScreenColors.LIGHT, ScreenColors.settingsPage());
    }

    @Test public void theInstagramLookStillTakesThePlaceOfIt() {
        Settings.SETTINGS_FOLLOW_DARK_MODE.save(true);
        Settings.SETTINGS_INSTAGRAM_LOOK.save(true);
        ScreenColors.followNight(instagramScreen(false));
        assertSame(ScreenColors.INSTAGRAM_LIGHT, ScreenColors.settingsPage());
        ScreenColors.followNight(instagramScreen(true));
        assertSame(ScreenColors.INSTAGRAM_DARK, ScreenColors.settingsPage());
    }

    @Test public void theOpenPageTakesTheLookAndTheHeader() throws Exception {
        Settings.SETTINGS_BLACK_LOOK.save(false);
        Settings.SETTINGS_FOLLOW_DARK_MODE.save(true);
        ScreenColors.followNight(instagramScreen(false));
        open();
        assertSame(ScreenColors.LIGHT, ScreenColors.current());
        assertEquals("the header leads the page", SettingsHeader.KEY,
                page.getPreferenceScreen().getPreference(0).getKey());
    }

    @Test public void aBackupKeepsIt() {
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SETTINGS_FOLLOW_DARK_MODE.key));
    }
}
