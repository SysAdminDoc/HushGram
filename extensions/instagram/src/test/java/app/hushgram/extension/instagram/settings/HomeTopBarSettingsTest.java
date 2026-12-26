/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
import java.util.Arrays;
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
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** The Keep Home's top bar switch: under Feed, off to start, asks for a restart. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class HomeTopBarSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.KEEP_HOME_TOP_BAR.resetToDefault();
        Settings.SEE_THROUGH_HOME_TOP_BAR.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.KEEP_HOME_TOP_BAR.resetToDefault();
        Settings.SEE_THROUGH_HOME_TOP_BAR.resetToDefault();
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
    @Test public void missingPatchHasNoSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.HIDE_CAPTIONS));
        assertNull(page.getPreferenceScreen().findPreference(Settings.KEEP_HOME_TOP_BAR.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_CAPTIONS.key));
    }
    /** Without the other Feed patches, Feed still opens for this switch alone. */
    @Test public void aloneItStillGetsFeed() throws Exception {
        open(EnumSet.of(PatchFamily.HOME_TOP_BAR));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.KEEP_HOME_TOP_BAR.key);
        assertNotNull(row);
        assertEquals("Feed", row.getParent().getTitle().toString());
    }
    @Test public void switchStartsOffUnderFeedAfterHideCaptions() throws Exception {
        open(EnumSet.of(PatchFamily.FEED_FOLLOW, PatchFamily.HIDE_CAPTIONS, PatchFamily.HOME_TOP_BAR));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.KEEP_HOME_TOP_BAR.key);
        assertNotNull(row);
        assertEquals("Keep Home's top bar", row.getTitle().toString());
        assertEquals("Keeps the Instagram logo and the buttons beside it at the top of Home while you scroll, "
                + "instead of sliding them away.", row.getSummary().toString());
        PreferenceGroup feed = row.getParent();
        assertEquals("Feed", feed.getTitle().toString());
        assertEquals("right after Hide captions", Settings.HIDE_CAPTIONS.key,
                feed.getPreference(indexOf(feed, row) - 1).getKey());
        assertFalse(row.isChecked());
        assertFalse(Settings.KEEP_HOME_TOP_BAR.get());
        assertTrue("Home hands its header over as it opens, so a flip needs a restart", Settings.KEEP_HOME_TOP_BAR.rebootApp);
        assertEquals(Arrays.asList(Settings.KEEP_HOME_TOP_BAR, Settings.SEE_THROUGH_HOME_TOP_BAR, Settings.GLASS_SOFT_FADE),
                PatchFamily.HOME_TOP_BAR.switches);
        assertEquals("Keep Home's top bar", PatchFamily.HOME_TOP_BAR.patchName);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.KEEP_HOME_TOP_BAR.key));
    }
    /**
     * See-through top bar (#418): under Liquid glass with the other glass rows (#912), Soft fade right after it, off to
     * start, asks for a restart.
     */
    @Test public void seeThroughStartsOffUnderLiquidGlass() throws Exception {
        open(EnumSet.of(PatchFamily.FEED_FOLLOW, PatchFamily.HIDE_CAPTIONS, PatchFamily.HOME_TOP_BAR));
        SwitchPreference soft = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.GLASS_SOFT_FADE.key);
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SEE_THROUGH_HOME_TOP_BAR.key);
        assertNotNull(row);
        assertEquals("See-through top bar", row.getTitle().toString());
        assertEquals("Shows your feed blurred under Home's top bar, like frosted glass.", row.getSummary().toString());
        PreferenceGroup glass = row.getParent();
        assertEquals("Liquid glass", glass.getTitle().toString());
        assertNotNull(soft);
        assertEquals("Soft fade under glass top bars", soft.getTitle().toString());
        assertEquals("Soft fade right after it", indexOf(glass, row) + 1, indexOf(glass, soft));
        assertFalse(soft.isChecked());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_SOFT_FADE.key));
        assertFalse(row.isChecked());
        assertFalse(Settings.SEE_THROUGH_HOME_TOP_BAR.get());
        assertTrue("the glass goes on as Home hands its header over", Settings.SEE_THROUGH_HOME_TOP_BAR.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SEE_THROUGH_HOME_TOP_BAR.key));
    }
    /**
     * #1070: with the glass tab bar's patch in too, the row says the Messages and profile top bars frost as well, and
     * no longer names Explore, whose band is Frosted edges on Home and Search's (#1000).
     */
    @Test public void seeThroughNamesTheOtherTopBarsWithTheGlassTabBarsPatch() throws Exception {
        open(EnumSet.of(PatchFamily.HOME_TOP_BAR, PatchFamily.GLASS_TAB_BAR));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.SEE_THROUGH_HOME_TOP_BAR.key);
        assertNotNull(row);
        assertEquals("Shows your feed blurred under Home's top bar, like frosted glass. Messages and profiles "
                + "blur softly just under their top bars too.", row.getSummary().toString());
    }
    @Test public void missingPatchHasNoSeeThroughSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.HIDE_CAPTIONS));
        assertNull(page.getPreferenceScreen().findPreference(Settings.SEE_THROUGH_HOME_TOP_BAR.key));
    }
    private static int indexOf(PreferenceGroup group, SwitchPreference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) if (group.getPreference(i) == row) return i;
        return -1;
    }
}
