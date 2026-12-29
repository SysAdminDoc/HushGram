/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.StoryTimeSettingsTest.sectionOf;
import static org.junit.Assert.*;

import android.app.Activity;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.reels.HomeButtonsSide;
import app.hushgram.extension.instagram.reels.TabBarLayoutChoice;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.Setting;

/**
 * Liquid glass (#912): the glass tab bar's look, the screens' glass, the see-through top bars, chats' glass and the
 * reel bars' blur in one section, with the slide, sounds, haptics and hiding left under Tab bar. The new rows of
 * #875 and #912 start off or where the bar has always been, and a search for a row's old section still finds it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
@SuppressWarnings("deprecation")
public class LiquidGlassSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    /** Built per call: a static field of Settings would poison the sandbox if Settings failed to load. */
    private static List<BooleanSetting> newSwitches() {
        return Arrays.asList(Settings.GLASS_TAB_BAR_HIDE_OUTLINE, Settings.GLASS_TAB_BAR_DARK_BUBBLE,
                Settings.GLASS_TAB_BAR_STRETCH, Settings.GLASS_HOME_BUTTONS, Settings.GLASS_SCREEN_EDGES,
                Settings.GLASS_REEL_EDGES, Settings.GLASS_STORY_EDGES, Settings.GLASS_SHEETS, Settings.GLASS_SOFT_FADE,
                Settings.GLASS_ACTIVITY_EDGES, Settings.GLASS_SCREEN_TOP_BARS, Settings.GLASS_MENUS, Settings.GLASS_MENU_RIM,
                Settings.GLASS_DIALOGS);
    }

    @Before public void prepare() {
        reset();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }

    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        reset();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }

    private static void reset() {
        for (BooleanSetting setting : newSwitches()) setting.resetToDefault();
        Settings.GLASS_TAB_BAR.resetToDefault();
        Settings.GLASS_TAB_BAR_BLUR.resetToDefault();
        Settings.GLASS_TAB_BAR_LIQUID.resetToDefault();
        Settings.GLASS_TAB_BAR_SATURATION.resetToDefault();
        Settings.GLASS_TAB_BAR_SIDE_MARGIN.resetToDefault();
        Settings.GLASS_TAB_BAR_PILL_SIDE.resetToDefault();
        Settings.CENTER_HOME_LOGO.resetToDefault();
        Settings.HOME_HEADER_BUTTONS_SIDE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    private void open(PatchFamily... families) throws Exception {
        PatchFamily.inBuildForTests = EnumSet.copyOf(Arrays.asList(families));
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }

    private Preference row(String key) {
        return page.getPreferenceScreen().findPreference(key);
    }

    private static List<String> keys(PreferenceGroup section) {
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < section.getPreferenceCount(); i++) keys.add(section.getPreference(i).getKey());
        return keys;
    }

    /**
     * D#966: Brighter rim on glass menus sits right after Glass menus, starts off, waits on it, shows on the next
     * menu with no restart and is backed up.
     */
    @Test public void theBrighterMenuRimSitsUnderGlassMenus() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        PreferenceGroup glass = sectionOf(page.getPreferenceScreen(), row(Settings.GLASS_MENUS.key));
        List<String> keys = keys(glass);
        assertEquals(Settings.GLASS_MENU_RIM.key, keys.get(keys.indexOf(Settings.GLASS_MENUS.key) + 1));
        SwitchPreference toggle = (SwitchPreference) row(Settings.GLASS_MENU_RIM.key);
        assertEquals("Brighter rim on glass menus", String.valueOf(toggle.getTitle()));
        assertEquals("Gives the glass menus a brighter, wider edge, so a dark menu doesn't fade into a black screen.",
                String.valueOf(toggle.getSummary()));
        assertFalse(toggle.isChecked());
        assertEquals(Boolean.FALSE, Settings.GLASS_MENU_RIM.defaultValue);
        assertFalse(Settings.GLASS_MENU_RIM.rebootApp);
        assertEquals(Collections.singletonList(Settings.GLASS_MENUS), Settings.GLASS_MENU_RIM.getParentSettings());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_MENU_RIM.key));
        toggle.setChecked(true);
        assertTrue(Settings.GLASS_MENU_RIM.get());
    }

    /**
     * D#1075: Glass dialogs sits right after the menu rim, under Glass menus, starts off, waits on Glass menus, shows on
     * the next dialog with no restart and is backed up.
     */
    @Test public void glassDialogsSitUnderGlassMenus() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        PreferenceGroup glass = sectionOf(page.getPreferenceScreen(), row(Settings.GLASS_MENUS.key));
        List<String> keys = keys(glass);
        assertEquals(Settings.GLASS_DIALOGS.key, keys.get(keys.indexOf(Settings.GLASS_MENU_RIM.key) + 1));
        SwitchPreference toggle = (SwitchPreference) row(Settings.GLASS_DIALOGS.key);
        assertEquals("Glass dialogs", String.valueOf(toggle.getTitle()));
        assertEquals("HushGram's own dialogs, like the ones that ask before a list refreshes or a call starts, "
                + "open on the same rounded glass as the menus.", String.valueOf(toggle.getSummary()));
        assertFalse(toggle.isChecked());
        assertEquals(Boolean.FALSE, Settings.GLASS_DIALOGS.defaultValue);
        assertFalse(Settings.GLASS_DIALOGS.rebootApp);
        assertEquals(Collections.singletonList(Settings.GLASS_MENUS), Settings.GLASS_DIALOGS.getParentSettings());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_DIALOGS.key));
        toggle.setChecked(true);
        assertTrue(Settings.GLASS_DIALOGS.get());
    }

    /**
     * #1187: Run Reels behind the tab bar waits on Show content behind the tab bar with the glass on. With it off
     * the switch is for Instagram's own floating bar, so it only needs the layout left to Instagram.
     */
    @Test public void runReelsBehindWorksWithTheGlassOff() throws Exception {
        try {
            open(PatchFamily.GLASS_TAB_BAR, PatchFamily.TAB_BAR_LAYOUT);
            assertFalse("the glass starts off", Settings.GLASS_TAB_BAR.savedValue());
            assertTrue(row(Settings.GLASS_TAB_BAR_REELS_BEHIND.key).isEnabled());
            assertTrue("no switch to turn on first", Settings.GLASS_TAB_BAR_REELS_BEHIND.getParentSettings().isEmpty());
            for (TabBarLayoutChoice layout : TabBarLayoutChoice.values()) {
                Settings.TAB_BAR_LAYOUT.save(layout);
                assertEquals(layout.name(), layout == TabBarLayoutChoice.INSTAGRAM, Settings.GLASS_TAB_BAR_REELS_BEHIND.isAvailable());
            }
            Settings.GLASS_TAB_BAR.save(true);
            assertTrue("the glass has its own floating pill under any layout", Settings.GLASS_TAB_BAR_REELS_BEHIND.isAvailable());
            Settings.GLASS_TAB_BAR_FLOAT.save(false);
            assertFalse(Settings.GLASS_TAB_BAR_REELS_BEHIND.isAvailable());
        } finally {
            Settings.TAB_BAR_LAYOUT.resetToDefault();
            Settings.GLASS_TAB_BAR_FLOAT.resetToDefault();
        }
    }

    /** Each new row sits beside the rows it goes with, and the rows that work on any bar stay under Tab bar. */
    @Test public void theGlassRowsSitUnderLiquidGlassAndTheBarsOwnStayUnderTabBar() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        PreferenceGroup glass = sectionOf(page.getPreferenceScreen(), row(Settings.GLASS_TAB_BAR.key));
        assertEquals("Liquid glass", String.valueOf(glass.getTitle()));
        List<String> keys = keys(glass);
        assertEquals("first in the section", Settings.GLASS_TAB_BAR.key, keys.get(0));
        int strength = keys.indexOf(Settings.GLASS_TAB_BAR_BLUR_RADIUS.key);
        assertEquals("Color saturation right after Blur strength", Settings.GLASS_TAB_BAR_SATURATION.key, keys.get(strength + 1));
        int custom = keys.indexOf(Settings.GLASS_TAB_BAR_TINT_CUSTOM.key);
        assertEquals("the outline right after the tint", Settings.GLASS_TAB_BAR_HIDE_OUTLINE.key, keys.get(custom + 1));
        assertEquals("Dark grey highlight right after the outline (#1257)", Settings.GLASS_TAB_BAR_DARK_BUBBLE.key, keys.get(custom + 2));
        int liquid = keys.indexOf(Settings.GLASS_TAB_BAR_LIQUID.key);
        assertEquals("Stretch between tabs right after the liquid look", Settings.GLASS_TAB_BAR_STRETCH.key, keys.get(liquid + 1));
        int height = keys.indexOf(Settings.GLASS_TAB_BAR_HEIGHT.key);
        assertEquals("Side margin, then Pill position (#1133), right before Tab bar height",
                Arrays.asList(Settings.GLASS_TAB_BAR_SIDE_MARGIN.key, Settings.GLASS_TAB_BAR_PILL_SIDE.key), keys.subList(height - 2, height));
        ListPreference pillSide = (ListPreference) row(Settings.GLASS_TAB_BAR_PILL_SIDE.key);
        assertEquals("Pill position", String.valueOf(pillSide.getTitle()));
        assertEquals(Arrays.asList("Middle", "Left", "Right"), Arrays.asList(Arrays.stream(pillSide.getEntries()).map(String::valueOf).toArray()));
        assertEquals("MIDDLE", pillSide.getValue());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_PILL_SIDE.key));
        int reels = keys.indexOf(Settings.GLASS_TAB_BAR_REELS_BEHIND.key);
        assertEquals(Arrays.asList(Settings.GLASS_HOME_BUTTONS.key, Settings.GLASS_SCREEN_EDGES.key, Settings.GLASS_REEL_EDGES.key,
                Settings.GLASS_STORY_EDGES.key, Settings.GLASS_SHEETS.key, Settings.GLASS_ACTIVITY_EDGES.key,
                Settings.GLASS_SCREEN_TOP_BARS.key, Settings.GLASS_MENUS.key), keys.subList(reels + 1, reels + 9));

        for (BooleanSetting setting : Arrays.asList(Settings.GLASS_TAB_BAR_HIDE_OUTLINE, Settings.GLASS_TAB_BAR_DARK_BUBBLE,
                Settings.GLASS_TAB_BAR_STRETCH, Settings.GLASS_HOME_BUTTONS, Settings.GLASS_SCREEN_EDGES, Settings.GLASS_REEL_EDGES,
                Settings.GLASS_STORY_EDGES, Settings.GLASS_SHEETS, Settings.GLASS_ACTIVITY_EDGES, Settings.GLASS_SCREEN_TOP_BARS,
                Settings.GLASS_MENUS)) {
            SwitchPreference toggle = (SwitchPreference) row(setting.key);
            assertNotNull(setting.key, toggle);
            assertFalse(setting.key, toggle.isChecked());
            assertEquals(setting.key, Boolean.FALSE, setting.defaultValue);
            assertFalse(setting.key + " shows without a restart", setting.rebootApp);
            assertTrue(setting.key, ConfigurationBackup.eligible().containsKey(setting.key));
        }
        HushgramPreferenceFragment.SliderRow saturation = (HushgramPreferenceFragment.SliderRow) row(Settings.GLASS_TAB_BAR_SATURATION.key);
        HushgramPreferenceFragment.SliderRow margin = (HushgramPreferenceFragment.SliderRow) row(Settings.GLASS_TAB_BAR_SIDE_MARGIN.key);
        assertEquals("Color saturation", String.valueOf(saturation.getTitle()));
        assertEquals("Side margin", String.valueOf(margin.getTitle()));
        assertEquals("the look the blur has always had", 150, (int) Settings.GLASS_TAB_BAR_SATURATION.defaultValue);
        assertEquals("the room the pill has always had", 100, (int) Settings.GLASS_TAB_BAR_SIDE_MARGIN.defaultValue);
        for (Setting<?> slider : Arrays.<Setting<?>>asList(Settings.GLASS_TAB_BAR_SATURATION, Settings.GLASS_TAB_BAR_SIDE_MARGIN)) {
            assertFalse(slider.key, slider.rebootApp);
            assertTrue(slider.key, ConfigurationBackup.eligible().containsKey(slider.key));
        }

        for (BooleanSetting stays : Arrays.asList(Settings.GLASS_TAB_BAR_SLIDE, Settings.GLASS_TAB_BAR_HAPTICS,
                Settings.GLASS_TAB_BAR_TAP_SOUND, Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL)) {
            assertEquals(stays.key, "Tab bar", String.valueOf(sectionOf(page.getPreferenceScreen(), row(stays.key)).getTitle()));
        }
        assertEquals("Tab bar", String.valueOf(sectionOf(page.getPreferenceScreen(), row(Settings.GLASS_TAB_BAR_REELS_HIDE.key)).getTitle()));
    }

    /**
     * The new rows wait on the switch they follow: saturation on the blur, the margin and the outline on the glass,
     * Stretch on the liquid look.
     */
    @Test public void theNewRowsWaitOnTheirSwitches() {
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_BLUR.save(false);
        assertTrue(Settings.GLASS_TAB_BAR_SIDE_MARGIN.isAvailable());
        assertFalse(Settings.GLASS_TAB_BAR_SATURATION.isAvailable());
        Settings.GLASS_TAB_BAR_BLUR.save(true);
        assertTrue(Settings.GLASS_TAB_BAR_SATURATION.isAvailable());
        assertFalse("Stretch needs the liquid look", Settings.GLASS_TAB_BAR_STRETCH.isAvailable());
        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        assertTrue(Settings.GLASS_TAB_BAR_STRETCH.isAvailable());
        Settings.GLASS_TAB_BAR.save(false);
        assertFalse(Settings.GLASS_TAB_BAR_SIDE_MARGIN.isAvailable());
        assertFalse(Settings.GLASS_TAB_BAR_HIDE_OUTLINE.isAvailable());
    }

    /** Every glass row from every patch lands in the one section, the top bars' soft fade right after See-through. */
    @Test public void everyGlassPatchAddsItsRowsToTheOneSection() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR, PatchFamily.GLASS_CHAT, PatchFamily.HOME_TOP_BAR, PatchFamily.REEL_BLUR_BARS);
        PreferenceGroup glass = sectionOf(page.getPreferenceScreen(), row(Settings.GLASS_TAB_BAR.key));
        for (Setting<?> setting : Arrays.<Setting<?>>asList(Settings.SEE_THROUGH_HOME_TOP_BAR, Settings.GLASS_SOFT_FADE,
                Settings.GLASS_CHAT, Settings.GLASS_CHAT_TOP_BAR_OPACITY, Settings.HELD_MESSAGE_BLUR,
                Settings.GLASS_STORY_REPLY_BOX, Settings.BLUR_REEL_BARS, Settings.GLASS_SHEETS)) {
            assertSame(setting.key, glass, sectionOf(page.getPreferenceScreen(), row(setting.key)));
        }
        List<String> keys = keys(glass);
        assertEquals(Settings.GLASS_SOFT_FADE.key, keys.get(keys.indexOf(Settings.SEE_THROUGH_HOME_TOP_BAR.key) + 1));
        assertEquals("the reel bars' blur comes last", Settings.BLUR_REEL_BARS.key, keys.get(keys.size() - 1));
    }

    /** A search for the section a row sat in before still finds it; rows that stayed or are new get no old name. */
    @Test public void aSearchForTheOldSectionStillFindsTheMovedRows() throws Exception {
        assertEquals("Tab bar", LiquidGlassCategory.movedFrom(Settings.GLASS_TAB_BAR_OPACITY.key));
        assertEquals("Tab bar", LiquidGlassCategory.movedFrom(Settings.GLASS_TAB_BAR.key));
        assertEquals("Feed", LiquidGlassCategory.movedFrom(Settings.SEE_THROUGH_HOME_TOP_BAR.key));
        assertEquals("Messages", LiquidGlassCategory.movedFrom(Settings.GLASS_CHAT_TOP_BAR.key));
        assertEquals("Messages", LiquidGlassCategory.movedFrom(Settings.HELD_MESSAGE_BLUR.key));
        assertEquals("Stories", LiquidGlassCategory.movedFrom(Settings.GLASS_STORY_REPLY_BOX.key));
        assertEquals("Reels", LiquidGlassCategory.movedFrom(Settings.BLUR_REEL_BARS.key));
        for (Setting<?> stayed : Arrays.<Setting<?>>asList(Settings.GLASS_TAB_BAR_SLIDE, Settings.GLASS_TAB_BAR_HAPTICS,
                Settings.GLASS_TAB_BAR_HAPTIC_STYLE, Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH, Settings.GLASS_TAB_BAR_TAP_SOUND,
                Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME, Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL,
                Settings.GLASS_TAB_BAR_REELS_HIDE, Settings.GLASS_SHEETS, Settings.CENTER_HOME_LOGO,
                Settings.GLASS_ACTIVITY_EDGES, Settings.GLASS_MENUS)) {
            assertNull(stayed.key, LiquidGlassCategory.movedFrom(stayed.key));
        }
        assertNull(LiquidGlassCategory.movedFrom(null));

        open(PatchFamily.GLASS_TAB_BAR, PatchFamily.GLASS_CHAT, PatchFamily.HOME_TOP_BAR, PatchFamily.REEL_BLUR_BARS);
        page.searchSettings("Messages");
        assertNotNull(row(Settings.GLASS_CHAT_TOP_BAR.key));
        assertNotNull(row(Settings.HELD_MESSAGE_BLUR.key));
        page.searchSettings("Stories");
        assertNotNull(row(Settings.GLASS_STORY_REPLY_BOX.key));
        page.searchSettings("Feed");
        assertNotNull(row(Settings.SEE_THROUGH_HOME_TOP_BAR.key));
        page.searchSettings("Reels");
        assertNotNull(row(Settings.BLUR_REEL_BARS.key));
        page.searchSettings("Tab bar");
        assertNotNull(row(Settings.GLASS_TAB_BAR_CORNERS.key));
    }

    /**
     * Where Home's header buttons sit beside the centered logo (#912) is a choice right after Center the logo on
     * Home's header, both sides to start, backed up, waiting on the logo switch and asking for a restart.
     */
    @Test public void theHeaderButtonsSideFollowsTheCenteredLogo() throws Exception {
        open(PatchFamily.REELS_TAB);
        Preference found = row(Settings.HOME_HEADER_BUTTONS_SIDE.key);
        assertTrue(found instanceof HushgramPreferenceFragment.ChoiceRow);
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), found);
        assertEquals("Tab bar", String.valueOf(section.getTitle()));
        List<String> keys = keys(section);
        assertEquals("right after Center the logo on Home's header", keys.indexOf(Settings.CENTER_HOME_LOGO.key) + 1,
                keys.indexOf(Settings.HOME_HEADER_BUTTONS_SIDE.key));
        assertEquals("Home header buttons", String.valueOf(found.getTitle()));
        assertEquals("Turn on Center the logo on Home's header to use this choice.", String.valueOf(found.getSummary()));
        assertEquals(HomeButtonsSide.BOTH_SIDES, Settings.HOME_HEADER_BUTTONS_SIDE.defaultValue);
        assertTrue(Settings.HOME_HEADER_BUTTONS_SIDE.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HOME_HEADER_BUTTONS_SIDE.key));
        assertFalse(Settings.HOME_HEADER_BUTTONS_SIDE.isAvailable());
        Settings.CENTER_HOME_LOGO.save(true);
        assertTrue(Settings.HOME_HEADER_BUTTONS_SIDE.isAvailable());
    }
}
