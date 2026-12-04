/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceGroup;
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
import app.hushgram.extension.instagram.feed.CarouselArrows;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Carousel arrows (#417): a Feed switch that starts off, is kept in a backup, reaches the screen under settings and reads off while paused. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class CarouselArrowsSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.CAROUSEL_ARROWS.resetToDefault();
        Settings.CAROUSEL_ARROWS_SWAPPED.resetToDefault();
        Settings.CAROUSEL_DOTS_PILL.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        CarouselArrows.resetForTests();
        Settings.CAROUSEL_ARROWS.resetToDefault();
        Settings.CAROUSEL_ARROWS_SWAPPED.resetToDefault();
        Settings.CAROUSEL_DOTS_PILL.resetToDefault();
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
    @Test public void theSwitchIsUnderFeedAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.CAROUSEL_ARROWS));
        Preference row = page.getPreferenceScreen().findPreference(Settings.CAROUSEL_ARROWS.key);
        assertNotNull(row);
        assertEquals("Carousel arrows", row.getTitle().toString());
        assertEquals("Feed", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(Settings.CAROUSEL_ARROWS.get());
        assertEquals("Carousel arrows", PatchFamily.CAROUSEL_ARROWS.patchName);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.CAROUSEL_ARROWS.key));
    }
    /** Settings are a dialog over Instagram's screen, which doesn't resume when they close, so flipping the switch on reaches it at once. */
    @Test public void flippingTheSwitchOnReachesTheScreenUnderSettings() throws Exception {
        open(EnumSet.of(PatchFamily.CAROUSEL_ARROWS));
        Preference row = page.getPreferenceScreen().findPreference(Settings.CAROUSEL_ARROWS.key);
        assertFalse(CarouselArrows.listeningForTests(controller.get()));
        assertTrue(row.getOnPreferenceChangeListener().onPreferenceChange(row, true));
        // The switch saves after its listener, so the helper reads the value once the change is posted.
        Settings.CAROUSEL_ARROWS.save(true);
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertTrue(CarouselArrows.listeningForTests(controller.get()));
    }
    @Test public void aSavedSwitchAnswersOffWhilePaused() throws Exception {
        open(EnumSet.of(PatchFamily.CAROUSEL_ARROWS));
        Settings.CAROUSEL_ARROWS.save(true);
        assertTrue(Settings.CAROUSEL_ARROWS.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.CAROUSEL_ARROWS.get());
        assertTrue(Settings.CAROUSEL_ARROWS.savedValue());
    }
    @Test public void missingPatchHasNeitherRowNorBackupKey() throws Exception {
        open(EnumSet.of(PatchFamily.ROUNDED_POST_CORNERS));
        assertNull(page.getPreferenceScreen().findPreference(Settings.CAROUSEL_ARROWS.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.CAROUSEL_ARROWS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.CAROUSEL_DOTS_PILL.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.CAROUSEL_DOTS_PILL.key));
    }
    /** Page dots on a pill (#419) comes right after the arrows and Next arrow on the left, and starts off. */
    @Test public void thePillSwitchFollowsTheArrowsAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.CAROUSEL_ARROWS));
        Preference arrows = page.getPreferenceScreen().findPreference(Settings.CAROUSEL_ARROWS.key);
        Preference row = page.getPreferenceScreen().findPreference(Settings.CAROUSEL_DOTS_PILL.key);
        assertNotNull(row);
        assertEquals("Page dots on a pill", row.getTitle().toString());
        assertEquals("Moves a carousel post's page dots onto a round pill at the bottom of its photo or video, with "
                + "the page you're on in blue, or your accent color when Accent color is on. Hold the pill and slide "
                + "left or right to move through the pages.",
                row.getSummary().toString());
        PreferenceGroup feed = arrows.getParent();
        assertSame(feed, row.getParent());
        int at = -1;
        for (int i = 0; i < feed.getPreferenceCount(); i++) if (feed.getPreference(i) == arrows) at = i;
        assertSame(row, feed.getPreference(at + 2));
        assertFalse(Settings.CAROUSEL_DOTS_PILL.get());
        assertTrue(PatchFamily.CAROUSEL_ARROWS.switches.contains(Settings.CAROUSEL_DOTS_PILL));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.CAROUSEL_DOTS_PILL.key));
    }
    /** Next arrow on the left (#981) sits right under the arrows, starts off, waits for them and is part of a backup. */
    @Test public void nextArrowOnTheLeftSitsUnderTheArrowsAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.CAROUSEL_ARROWS));
        Preference arrows = page.getPreferenceScreen().findPreference(Settings.CAROUSEL_ARROWS.key);
        Preference row = page.getPreferenceScreen().findPreference(Settings.CAROUSEL_ARROWS_SWAPPED.key);
        assertNotNull(row);
        assertEquals("Next arrow on the left", row.getTitle().toString());
        PreferenceGroup feed = arrows.getParent();
        assertSame(feed, row.getParent());
        int at = -1;
        for (int i = 0; i < feed.getPreferenceCount(); i++) if (feed.getPreference(i) == arrows) at = i;
        assertSame(row, feed.getPreference(at + 1));
        assertFalse(Settings.CAROUSEL_ARROWS_SWAPPED.get());
        assertFalse(row.isEnabled());
        assertTrue(Settings.CAROUSEL_ARROWS_SWAPPED.getParentSettings().contains(Settings.CAROUSEL_ARROWS));
        assertTrue(PatchFamily.CAROUSEL_ARROWS.switches.contains(Settings.CAROUSEL_ARROWS_SWAPPED));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.CAROUSEL_ARROWS_SWAPPED.key));

        ((android.preference.SwitchPreference) arrows).setChecked(true);
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertTrue(row.isEnabled());
        assertEquals("Swaps the two arrows, so next sits on a carousel's left edge and back on its right. "
                + "Handy when your left thumb does the tapping.", row.getSummary().toString());
        Settings.CAROUSEL_ARROWS_SWAPPED.save(true);
        assertTrue(Settings.CAROUSEL_ARROWS_SWAPPED.get());
        Settings.CAROUSEL_ARROWS.save(false);
        assertFalse("with the arrows off there's nothing to swap, and the row says so",
                Settings.CAROUSEL_ARROWS_SWAPPED.isAvailable());
    }
    /** Hide page number (#581) sits with the carousel switches, starts off and is part of a backup. */
    @Test public void theNumberSwitchIsThereAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.CAROUSEL_ARROWS));
        Preference arrows = page.getPreferenceScreen().findPreference(Settings.CAROUSEL_ARROWS.key);
        Preference row = page.getPreferenceScreen().findPreference(Settings.CAROUSEL_HIDE_NUMBER.key);
        assertNotNull(row);
        assertEquals("Hide page number", row.getTitle().toString());
        assertSame(arrows.getParent(), row.getParent());
        assertFalse(Settings.CAROUSEL_HIDE_NUMBER.get());
        assertTrue(PatchFamily.CAROUSEL_ARROWS.switches.contains(Settings.CAROUSEL_HIDE_NUMBER));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.CAROUSEL_HIDE_NUMBER.key));
    }
    /** Endless carousel (#1009) sits last among the carousel switches, starts off, is part of a backup and has a one-line help. */
    @Test public void theEndlessSwitchIsThereAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.CAROUSEL_ARROWS));
        Preference number = page.getPreferenceScreen().findPreference(Settings.CAROUSEL_HIDE_NUMBER.key);
        Preference row = page.getPreferenceScreen().findPreference(Settings.CAROUSEL_ENDLESS.key);
        assertNotNull(row);
        assertEquals("Endless carousel", row.getTitle().toString());
        assertSame(number.getParent(), row.getParent());
        PreferenceGroup group = row.getParent();
        int at = -1;
        for (int i = 0; i < group.getPreferenceCount(); i++) if (group.getPreference(i) == row) at = i;
        assertSame("right under Hide page number", number, group.getPreference(at - 1));
        assertFalse(Settings.CAROUSEL_ENDLESS.get());
        assertTrue(PatchFamily.CAROUSEL_ARROWS.switches.contains(Settings.CAROUSEL_ENDLESS));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.CAROUSEL_ENDLESS.key));
        assertFalse("one line of help", row.getSummary().toString().contains("\n"));
    }
    @Test public void flippingTheNumberOnReachesTheScreenUnderSettings() throws Exception {
        open(EnumSet.of(PatchFamily.CAROUSEL_ARROWS));
        Preference row = page.getPreferenceScreen().findPreference(Settings.CAROUSEL_HIDE_NUMBER.key);
        assertFalse(CarouselArrows.listeningForTests(controller.get()));
        assertTrue(row.getOnPreferenceChangeListener().onPreferenceChange(row, true));
        Settings.CAROUSEL_HIDE_NUMBER.save(true);
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertTrue(CarouselArrows.listeningForTests(controller.get()));
        Settings.CAROUSEL_HIDE_NUMBER.resetToDefault();
    }
    @Test public void flippingThePillOnReachesTheScreenUnderSettings() throws Exception {
        open(EnumSet.of(PatchFamily.CAROUSEL_ARROWS));
        Preference row = page.getPreferenceScreen().findPreference(Settings.CAROUSEL_DOTS_PILL.key);
        assertFalse(CarouselArrows.listeningForTests(controller.get()));
        assertTrue(row.getOnPreferenceChangeListener().onPreferenceChange(row, true));
        Settings.CAROUSEL_DOTS_PILL.save(true);
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertTrue(CarouselArrows.listeningForTests(controller.get()));
    }
}
