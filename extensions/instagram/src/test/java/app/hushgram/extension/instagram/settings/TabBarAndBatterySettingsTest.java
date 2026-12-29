/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.StoryTimeSettingsTest.sectionOf;
import static org.junit.Assert.*;

import android.app.Activity;
import android.preference.EditTextPreference;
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
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;
import android.widget.TextView;

import org.robolectric.shadows.ShadowSeekBar;

import app.hushgram.extension.instagram.misc.GlassCorners;
import app.hushgram.extension.instagram.misc.GlassHeight;
import app.hushgram.extension.instagram.misc.GlassLift;
import app.hushgram.extension.instagram.misc.GlassReelsHide;
import app.hushgram.extension.instagram.misc.GlassTint;
import app.hushgram.extension.instagram.misc.HapticStyle;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.preference.AbstractPreferenceFragment;

/**
 * Glass tab bar's section, Saved on your profile's switch and Stop background wake-ups' Battery section: each
 * shows only with its patch in the build, and each main switch starts off.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class TabBarAndBatterySettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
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
        Settings.GLASS_TAB_BAR.resetToDefault();
        Settings.GLASS_TAB_BAR_HAPTICS.resetToDefault();
        Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.resetToDefault();
        Settings.GLASS_TAB_BAR_SLIDE.resetToDefault();
        Settings.GLASS_TAB_BAR_LIQUID.resetToDefault();
        Settings.GLASS_TAB_BAR_MATERIAL.resetToDefault();
        Settings.GLASS_TAB_BAR_KEEP_SIZE.resetToDefault();
        Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.resetToDefault();
        Settings.GLASS_TAB_BAR_HOLD_LENS.resetToDefault();
        Settings.GLASS_TAB_BAR_REFRACT.resetToDefault();
        Settings.GLASS_TAB_BAR_BLUR.resetToDefault();
        Settings.GLASS_TAB_BAR_HAPTIC_STYLE.resetToDefault();
        Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH.resetToDefault();
        Settings.GLASS_TAB_BAR_TAP_SOUND.resetToDefault();
        Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME.resetToDefault();
        Settings.GLASS_TAB_BAR_OPACITY.resetToDefault();
        Settings.GLASS_TAB_BAR_TINT.resetToDefault();
        Settings.GLASS_TAB_BAR_TINT_CUSTOM.resetToDefault();
        Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.resetToDefault();
        Settings.GLASS_TAB_BAR_HEIGHT.resetToDefault();
        Settings.GLASS_TAB_BAR_CORNERS.resetToDefault();
        Settings.GLASS_TAB_BAR_LIFT.resetToDefault();
        Settings.GLASS_TAB_BAR_BLUR_RADIUS.resetToDefault();
        Settings.GLASS_TAB_BAR_REELS_HIDE.resetToDefault();
        Settings.GLASS_TAB_BAR_FLOAT.resetToDefault();
        Settings.SAVED_ON_PROFILE.resetToDefault();
        Settings.SAVED_FAST_SCROLL.resetToDefault();
        Settings.FAST_SCROLL_HOME.resetToDefault();
        Settings.FAST_SCROLL_CHATS.resetToDefault();
        Settings.HIDE_SAVED_NEW_COLLECTION.resetToDefault();
        PatchFamily.savedNewCollectionForTests = null;
        Settings.HIDE_SAVED_REELS_TAB.resetToDefault();
        PatchFamily.savedReelsTabForTests = null;
        Settings.HIDE_EXPLORE_SAVED.resetToDefault();
        PatchFamily.exploreSavedForTests = null;
        Settings.STOP_HEARTBEAT.resetToDefault();
        Settings.STOP_UPLOAD_ALARM.resetToDefault();
        Settings.STOP_BACKGROUND_FETCH.resetToDefault();
        Settings.STOP_GALLERY_SCAN.resetToDefault();
        Settings.STOP_LEAVE_PREFETCH.resetToDefault();
        Settings.ANSWER_ACCOUNT_CHECKS.resetToDefault();
        Settings.STOP_BACKGROUND_HELPERS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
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

    @Test public void withoutThePatchesNoneOfTheirRowsShow() throws Exception {
        open();
        for (String key : List.of(Settings.GLASS_TAB_BAR.key, Settings.GLASS_TAB_BAR_HAPTIC_STYLE.key, Settings.GLASS_TAB_BAR_OPACITY.key, Settings.GLASS_TAB_BAR_HEIGHT.key,
                Settings.GLASS_TAB_BAR_CORNERS.key, Settings.GLASS_TAB_BAR_LIFT.key, Settings.GLASS_TAB_BAR_BLUR_RADIUS.key, Settings.GLASS_TAB_BAR_REELS_HIDE.key,
                Settings.GLASS_TAB_BAR_TINT.key, Settings.GLASS_TAB_BAR_TINT_CUSTOM.key, Settings.SAVED_ON_PROFILE.key, Settings.SAVED_FAST_SCROLL.key, Settings.FAST_SCROLL_HOME.key, Settings.FAST_SCROLL_CHATS.key, Settings.HIDE_SAVED_NEW_COLLECTION.key, Settings.HIDE_SAVED_REELS_TAB.key, Settings.HIDE_EXPLORE_SAVED.key, Settings.STOP_HEARTBEAT.key,
                Settings.STOP_UPLOAD_ALARM.key, Settings.STOP_BACKGROUND_FETCH.key, Settings.STOP_GALLERY_SCAN.key, Settings.STOP_LEAVE_PREFETCH.key, Settings.ANSWER_ACCOUNT_CHECKS.key, Settings.STOP_BACKGROUND_HELPERS.key, Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH.key,
                Settings.GLASS_TAB_BAR_TAP_SOUND.key, Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME.key, Settings.TOASTS_ABOVE_TAB_BAR.key,
                Settings.INSTAGRAM_TOASTS_ABOVE_TAB_BAR.key)) {
            assertNull(key, row(key));
        }
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_HAPTIC_STYLE.key));
    }

    @Test public void theTabBarSectionHoldsItsSwitchesAndTheTickChoice() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        SwitchPreference glass = (SwitchPreference) row(Settings.GLASS_TAB_BAR.key);
        assertNotNull(glass);
        assertEquals("Liquid glass", String.valueOf(sectionOf(page.getPreferenceScreen(), glass).getTitle()));
        assertFalse(glass.isChecked());
        assertTrue(Settings.GLASS_TAB_BAR.rebootApp);
        assertEquals(Arrays.asList(Settings.GLASS_TAB_BAR, Settings.GLASS_TAB_BAR_BLUR, Settings.GLASS_TAB_BAR_FLOAT,
                Settings.GLASS_TAB_BAR_HAPTICS, Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL, Settings.GLASS_TAB_BAR_SLIDE,
                Settings.GLASS_TAB_BAR_LIQUID, Settings.GLASS_TAB_BAR_KEEP_SIZE, Settings.GLASS_TAB_BAR_SEARCH_IN_PILL,
                Settings.GLASS_TAB_BAR_HOLD_LENS, Settings.GLASS_TAB_BAR_SHRINK_ON_SCROLL, Settings.GLASS_TAB_BAR_MATERIAL,
                Settings.GLASS_TAB_BAR_REFRACT, Settings.GLASS_TAB_BAR_REELS_BEHIND, Settings.GLASS_TAB_BAR_TAP_SOUND,
                Settings.GLASS_TAB_BAR_HIDE_OUTLINE, Settings.GLASS_TAB_BAR_STRETCH, Settings.GLASS_HOME_BUTTONS,
                Settings.GLASS_STORY_EDGES, Settings.GLASS_REEL_EDGES, Settings.GLASS_SCREEN_EDGES, Settings.GLASS_SHEETS,
                Settings.GLASS_ACTIVITY_EDGES, Settings.GLASS_SCREEN_TOP_BARS, Settings.GLASS_MENUS, Settings.GLASS_MENU_RIM,
                Settings.GLASS_DIALOGS,
                Settings.TOASTS_ABOVE_TAB_BAR, Settings.INSTAGRAM_TOASTS_ABOVE_TAB_BAR, Settings.GLASS_KEEP_REEL_HDR,
                Settings.GLASS_TAB_BAR_DARK_BUBBLE),
                PatchFamily.GLASS_TAB_BAR.switches);
        // Keep HDR on reels under glass (#1209) starts off.
        assertNotNull(row(Settings.GLASS_KEEP_REEL_HDR.key));
        assertFalse(((SwitchPreference) row(Settings.GLASS_KEEP_REEL_HDR.key)).isChecked());
        for (String key : List.of(Settings.GLASS_TAB_BAR_BLUR.key, Settings.GLASS_TAB_BAR_HAPTICS.key, Settings.GLASS_TAB_BAR_FLOAT.key,
                Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.key, Settings.GLASS_TAB_BAR_SLIDE.key, Settings.GLASS_TAB_BAR_LIQUID.key,
                Settings.GLASS_TAB_BAR_KEEP_SIZE.key, Settings.GLASS_TAB_BAR_SHRINK_ON_SCROLL.key, Settings.GLASS_TAB_BAR_MATERIAL.key,
                Settings.GLASS_TAB_BAR_REFRACT.key, Settings.TOASTS_ABOVE_TAB_BAR.key)) {
            assertNotNull(key, row(key));
        }
        // Toasts above the tab bar (#1084) works on any bar, so it's with the tab bar's rows, and starts off.
        assertEquals("Tab bar", String.valueOf(sectionOf(page.getPreferenceScreen(), row(Settings.TOASTS_ABOVE_TAB_BAR.key)).getTitle()));
        assertFalse(((SwitchPreference) row(Settings.TOASTS_ABOVE_TAB_BAR.key)).isChecked());
        // Instagram's messages too (#1084) sits right under it, off.
        SwitchPreference instagrams = (SwitchPreference) row(Settings.INSTAGRAM_TOASTS_ABOVE_TAB_BAR.key);
        assertNotNull(instagrams);
        assertEquals("Instagram's messages too", String.valueOf(instagrams.getTitle()));
        assertFalse(instagrams.isChecked());
        PreferenceGroup tabBar = sectionOf(page.getPreferenceScreen(), instagrams);
        int under = -1;
        for (int i = 0; i < tabBar.getPreferenceCount(); i++) {
            if (Settings.TOASTS_ABOVE_TAB_BAR.key.equals(tabBar.getPreference(i).getKey())) under = i + 1;
        }
        assertEquals(Settings.INSTAGRAM_TOASTS_ABOVE_TAB_BAR.key, tabBar.getPreference(under).getKey());

        Preference found = row(Settings.GLASS_TAB_BAR_HAPTIC_STYLE.key);
        assertTrue(found instanceof HushgramPreferenceFragment.HapticStyleRow);
        HushgramPreferenceFragment.HapticStyleRow tick = (HushgramPreferenceFragment.HapticStyleRow) found;
        List<String> entries = new ArrayList<>();
        for (CharSequence entry : tick.getEntries()) entries.add(String.valueOf(entry));
        assertEquals(Arrays.asList("Short tick", "System tick", "Soft tick", "Full tick"), entries);
        assertEquals("SYSTEM", tick.getValue());
        assertEquals("System tick", String.valueOf(tick.getSummary()));
        tick.setValue("SOFT");
        ShadowLooper.idleMainLooper();
        assertEquals(HapticStyle.SOFT, Settings.GLASS_TAB_BAR_HAPTIC_STYLE.savedValue());
        assertEquals("Soft tick", String.valueOf(tick.getSummary()));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_HAPTIC_STYLE.key));
    }

    /**
     * #640: right after the tick choice come Haptic strength (25% to 200% in 25% notches), the tap sound switch
     * and its volume (10% to 100%), each starting where the bar has always been, changing it at once, backed up,
     * and the sliders naming the switch they wait on.
     */
    @Test public void hapticStrengthAndTheTapSoundFollowTheTickChoice() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), row(Settings.GLASS_TAB_BAR_HAPTIC_STYLE.key));
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < section.getPreferenceCount(); i++) keys.add(section.getPreference(i).getKey());
        int style = keys.indexOf(Settings.GLASS_TAB_BAR_HAPTIC_STYLE.key);
        assertEquals(Arrays.asList(Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH.key, Settings.GLASS_TAB_BAR_TAP_SOUND.key,
                Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME.key), keys.subList(style + 1, style + 4));

        HushgramPreferenceFragment.SliderRow strength = (HushgramPreferenceFragment.SliderRow) row(Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH.key);
        HushgramPreferenceFragment.SliderRow volume = (HushgramPreferenceFragment.SliderRow) row(Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME.key);
        SwitchPreference sound = (SwitchPreference) row(Settings.GLASS_TAB_BAR_TAP_SOUND.key);
        assertEquals("Haptic strength", String.valueOf(strength.getTitle()));
        assertEquals("Tap sound volume", String.valueOf(volume.getTitle()));
        assertEquals("Tap sound on the tab bar", String.valueOf(sound.getTitle()));
        assertFalse(sound.isChecked());
        assertEquals("Turn on Glass tab bar to use this slider.", String.valueOf(strength.getSummary()));

        ((SwitchPreference) row(Settings.GLASS_TAB_BAR.key)).setChecked(true);
        ShadowLooper.idleMainLooper();
        assertEquals("100% (standard)", String.valueOf(strength.getSummary()));
        assertEquals("Turn on Tap sound on the tab bar to use this slider.", String.valueOf(volume.getSummary()));
        assertEquals("25% to 200% in 25% notches", 7, sliderOf(strength).getMax());
        assertEquals(3, sliderOf(strength).getProgress());
        strength.choose(200);
        ShadowLooper.idleMainLooper();
        assertEquals(200, (int) Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH.savedValue());
        assertEquals("200%", String.valueOf(strength.getSummary()));

        sound.setChecked(true);
        ShadowLooper.idleMainLooper();
        assertTrue(Settings.GLASS_TAB_BAR_TAP_SOUND.savedValue());
        assertEquals("70% (standard)", String.valueOf(volume.getSummary()));
        assertEquals("10% to 100% in 10% notches", 9, sliderOf(volume).getMax());
        volume.choose(40);
        ShadowLooper.idleMainLooper();
        assertEquals(40, (int) Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME.savedValue());

        for (Setting<?> live : List.of(Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH, Settings.GLASS_TAB_BAR_TAP_SOUND,
                Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME)) {
            assertFalse(live.key + " shows on the bar's next tick", live.rebootApp);
            assertFalse(live.key, AbstractPreferenceFragment.restartPending.contains(live.key));
            assertTrue(live.key, ConfigurationBackup.eligible().containsKey(live.key));
        }
    }

    /** Tint intensity (#391) is a slider in steps of 5%, from see-through to past solid, starting on today's tint. */
    @Test public void opacityIsASliderAndHeightAListBothStartingOnTodaysLookAndBackedUp() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        Preference opacityFound = row(Settings.GLASS_TAB_BAR_OPACITY.key);
        assertTrue(opacityFound instanceof HushgramPreferenceFragment.SliderRow);
        HushgramPreferenceFragment.SliderRow opacity = (HushgramPreferenceFragment.SliderRow) opacityFound;
        assertEquals("Tint intensity", String.valueOf(opacity.getTitle()));
        assertEquals("Turn on Glass tab bar to use this slider.", String.valueOf(opacity.getSummary()));
        ((SwitchPreference) row(Settings.GLASS_TAB_BAR.key)).setChecked(true);
        ShadowLooper.idleMainLooper();
        assertEquals("100% (standard)", String.valueOf(opacity.getSummary()));
        assertEquals("Liquid glass", String.valueOf(sectionOf(page.getPreferenceScreen(), opacity).getTitle()));
        assertFalse("a change shows on the bar at once", Settings.GLASS_TAB_BAR_OPACITY.rebootApp);

        SeekBar slider = sliderOf(opacity);
        assertEquals("0% to 150% in 5% notches", 30, slider.getMax());
        assertEquals(20, slider.getProgress());
        opacity.choose(50);
        ShadowLooper.idleMainLooper();
        assertEquals(50, (int) Settings.GLASS_TAB_BAR_OPACITY.savedValue());
        assertEquals("50%", String.valueOf(opacity.getSummary()));
        assertFalse(AbstractPreferenceFragment.restartPending.contains(Settings.GLASS_TAB_BAR_OPACITY.key));
        assertEquals(10, sliderOf(opacity).getProgress());

        Preference heightFound = row(Settings.GLASS_TAB_BAR_HEIGHT.key);
        assertTrue(heightFound instanceof HushgramPreferenceFragment.GlassHeightRow);
        HushgramPreferenceFragment.GlassHeightRow height = (HushgramPreferenceFragment.GlassHeightRow) heightFound;
        List<String> entries = new ArrayList<>();
        for (CharSequence entry : height.getEntries()) entries.add(String.valueOf(entry));
        assertEquals(Arrays.asList("Slim", "Compact", "Standard", "Tall", "Extra tall"), entries);
        assertEquals("STANDARD", height.getValue());
        height.setValue("TALL");
        ShadowLooper.idleMainLooper();
        assertEquals(GlassHeight.TALL, Settings.GLASS_TAB_BAR_HEIGHT.savedValue());
        assertEquals("Tall", String.valueOf(height.getSummary()));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_OPACITY.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_HEIGHT.key));
    }

    /**
     * Tab bar corners (#144) is a list right after Tab bar height, starting on the corners the bar has always
     * had, backed up, and a pick waits on a restart. It rests while the liquid look, always fully round, is on.
     */
    @Test public void tabBarCornersFollowTheHeightAndRestUnderTheLiquidLook() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        Preference found = row(Settings.GLASS_TAB_BAR_CORNERS.key);
        assertTrue(found instanceof HushgramPreferenceFragment.GlassCornersRow);
        HushgramPreferenceFragment.GlassCornersRow corners = (HushgramPreferenceFragment.GlassCornersRow) found;
        assertEquals("Tab bar corners", String.valueOf(corners.getTitle()));
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), corners);
        assertEquals("Liquid glass", String.valueOf(section.getTitle()));
        int heightAt = -1;
        int cornersAt = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            String key = section.getPreference(i).getKey();
            if (Settings.GLASS_TAB_BAR_HEIGHT.key.equals(key)) heightAt = i;
            if (Settings.GLASS_TAB_BAR_CORNERS.key.equals(key)) cornersAt = i;
        }
        assertEquals("right after Tab bar height", heightAt + 1, cornersAt);
        List<String> entries = new ArrayList<>();
        for (CharSequence entry : corners.getEntries()) entries.add(String.valueOf(entry));
        assertEquals(Arrays.asList("Standard", "Rounder", "Fully round"), entries);
        assertEquals("STANDARD", corners.getValue());
        assertEquals("Standard", String.valueOf(corners.getSummary()));
        assertTrue(Settings.GLASS_TAB_BAR_CORNERS.rebootApp);
        corners.setValue("ROUND");
        ShadowLooper.idleMainLooper();
        assertEquals(GlassCorners.ROUND, Settings.GLASS_TAB_BAR_CORNERS.savedValue());
        assertEquals("Fully round", String.valueOf(corners.getSummary()));
        assertTrue(AbstractPreferenceFragment.restartPending.contains(Settings.GLASS_TAB_BAR_CORNERS.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_CORNERS.key));

        Settings.GLASS_TAB_BAR.save(true);
        assertTrue(Settings.GLASS_TAB_BAR_CORNERS.isAvailable());
        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        assertFalse("the liquid look is always round", Settings.GLASS_TAB_BAR_CORNERS.isAvailable());
        Settings.GLASS_TAB_BAR_LIQUID.save(false);
        Settings.GLASS_TAB_BAR.save(false);
        assertFalse("no glass, no corners to pick", Settings.GLASS_TAB_BAR_CORNERS.isAvailable());
        assertEquals(Collections.singletonList(Settings.GLASS_TAB_BAR), Settings.GLASS_TAB_BAR_CORNERS.getParentSettings());
    }

    /**
     * Blur strength (#289, a slider since #391) sits right after Blur behind the tab bar, starts on the blur the
     * pill has always had, is backed up, shows on the bar without a restart, and is offered only where that
     * blur applies.
     */
    @Test public void blurStrengthFollowsTheBlurSwitchStartsOnStandardAndIsBackedUp() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        Preference found = row(Settings.GLASS_TAB_BAR_BLUR_RADIUS.key);
        assertTrue(found instanceof HushgramPreferenceFragment.SliderRow);
        HushgramPreferenceFragment.SliderRow strength = (HushgramPreferenceFragment.SliderRow) found;
        assertEquals("Blur strength", String.valueOf(strength.getTitle()));
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), strength);
        assertEquals("Liquid glass", String.valueOf(section.getTitle()));
        int blurAt = -1;
        int strengthAt = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            String key = section.getPreference(i).getKey();
            if (Settings.GLASS_TAB_BAR_BLUR.key.equals(key)) blurAt = i;
            if (Settings.GLASS_TAB_BAR_BLUR_RADIUS.key.equals(key)) strengthAt = i;
        }
        assertEquals("right after Blur behind the tab bar", blurAt + 1, strengthAt);
        assertEquals("Turn on Glass tab bar to use this slider.", String.valueOf(strength.getSummary()));
        ((SwitchPreference) row(Settings.GLASS_TAB_BAR.key)).setChecked(true);
        ShadowLooper.idleMainLooper();
        assertEquals("8 dp (standard)", String.valueOf(strength.getSummary()));
        assertFalse("the row opens no dialog, the slider is the control", strength.isSelectable());
        assertFalse(Settings.GLASS_TAB_BAR_BLUR_RADIUS.rebootApp);

        SeekBar slider = sliderOf(strength);
        assertEquals("2 dp to 48 dp a notch at a time", 46, slider.getMax());
        assertEquals(6, slider.getProgress());
        assertEquals("Blur strength", String.valueOf(slider.getContentDescription()));
        SeekBar.OnSeekBarChangeListener listener = ((ShadowSeekBar) org.robolectric.Shadows.shadowOf(slider)).getOnSeekBarChangeListener();
        assertNotNull(listener);
        // A drag shows each value as it goes and saves once it's let go.
        listener.onStartTrackingTouch(slider);
        slider.setProgress(28);
        listener.onProgressChanged(slider, 28, true);
        TextView summary = (TextView) ((View) slider.getParent()).findViewById(android.R.id.summary);
        assertEquals("30 dp", String.valueOf(summary.getText()));
        assertEquals("not saved mid-drag", 8, (int) Settings.GLASS_TAB_BAR_BLUR_RADIUS.savedValue());
        listener.onStopTrackingTouch(slider);
        ShadowLooper.idleMainLooper();
        assertEquals(30, (int) Settings.GLASS_TAB_BAR_BLUR_RADIUS.savedValue());
        assertEquals("30 dp", String.valueOf(strength.getSummary()));
        // A key or a screen reader moves it a notch with no drag, and each notch saves.
        slider.setProgress(29);
        listener.onProgressChanged(slider, 29, true);
        ShadowLooper.idleMainLooper();
        assertEquals(31, (int) Settings.GLASS_TAB_BAR_BLUR_RADIUS.savedValue());
        assertFalse(AbstractPreferenceFragment.restartPending.contains(Settings.GLASS_TAB_BAR_BLUR_RADIUS.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_BLUR_RADIUS.key));

        Settings.GLASS_TAB_BAR.save(false);
        Settings.GLASS_TAB_BAR_BLUR.save(true);
        assertFalse("no glass bar, no blur to size", Settings.GLASS_TAB_BAR_BLUR_RADIUS.isAvailable());
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_BLUR.save(false);
        assertFalse("blur is off", Settings.GLASS_TAB_BAR_BLUR_RADIUS.isAvailable());
        Settings.GLASS_TAB_BAR_BLUR.save(true);
        assertTrue(Settings.GLASS_TAB_BAR_BLUR_RADIUS.isAvailable());
        assertEquals(Collections.singletonList(Settings.GLASS_TAB_BAR_BLUR), Settings.GLASS_TAB_BAR_BLUR_RADIUS.getParentSettings());
    }

    /** The slider the row puts under its summary, from a freshly bound view of the row. */
    private SeekBar sliderOf(Preference row) {
        View view = row.getView(null, (ViewGroup) controller.get().findViewById(android.R.id.content));
        View slider = view.findViewWithTag("hushgram_slider");
        assertTrue("the row carries its slider", slider instanceof SeekBar);
        return (SeekBar) slider;
    }

    /**
     * Space under the tab bar (#87) is a list right after Show content behind the tab bar, starting on
     * where the pill has always sat, offered only while that switch is on, and backed up.
     */
    @Test public void spaceUnderTheTabBarFollowsShowContentBehindItAndIsBackedUp() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        Preference found = row(Settings.GLASS_TAB_BAR_LIFT.key);
        assertTrue(found instanceof HushgramPreferenceFragment.GlassLiftRow);
        HushgramPreferenceFragment.GlassLiftRow lift = (HushgramPreferenceFragment.GlassLiftRow) found;
        assertEquals("Space under the tab bar", String.valueOf(lift.getTitle()));
        assertEquals("Liquid glass", String.valueOf(sectionOf(page.getPreferenceScreen(), lift).getTitle()));
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), lift);
        int floatAt = -1;
        int liftAt = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            String key = section.getPreference(i).getKey();
            if (Settings.GLASS_TAB_BAR_FLOAT.key.equals(key)) floatAt = i;
            if (Settings.GLASS_TAB_BAR_LIFT.key.equals(key)) liftAt = i;
        }
        assertEquals("right after Show content behind the tab bar", floatAt + 1, liftAt);
        List<String> entries = new ArrayList<>();
        for (CharSequence entry : lift.getEntries()) entries.add(String.valueOf(entry));
        assertEquals(Arrays.asList("Standard", "A little more", "More"), entries);
        assertEquals("STANDARD", lift.getValue());
        assertEquals("Standard", String.valueOf(lift.getSummary()));
        lift.setValue("MOST");
        ShadowLooper.idleMainLooper();
        assertEquals(GlassLift.MOST, Settings.GLASS_TAB_BAR_LIFT.savedValue());
        assertEquals("More", String.valueOf(lift.getSummary()));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_LIFT.key));

        Settings.GLASS_TAB_BAR_FLOAT.save(true);
        assertFalse("the pill floats, but there's no glass bar", Settings.GLASS_TAB_BAR_LIFT.isAvailable());
        Settings.GLASS_TAB_BAR.save(true);
        assertTrue(Settings.GLASS_TAB_BAR_LIFT.isAvailable());
        Settings.GLASS_TAB_BAR_FLOAT.save(false);
        assertFalse("nothing floats, so there's no space to choose", Settings.GLASS_TAB_BAR_LIFT.isAvailable());
    }

    /**
     * Hide the tab bar on Reels (#170) is a list right after Hide the tab bar as you scroll, starting on
     * Never. Its summary says what the pick does and how the bar comes back, it's backed up, and a pick
     * waits on a restart.
     */
    @Test public void hideTheTabBarOnReelsStartsOnNeverSaysHowTheBarComesBackAndIsBackedUp() throws Exception {
        assertEquals(GlassReelsHide.NEVER, Settings.GLASS_TAB_BAR_REELS_HIDE.defaultValue);
        assertEquals(0L, GlassReelsHide.NEVER.millis);
        open(PatchFamily.GLASS_TAB_BAR);
        Preference found = row(Settings.GLASS_TAB_BAR_REELS_HIDE.key);
        assertTrue(found instanceof HushgramPreferenceFragment.GlassReelsHideRow);
        HushgramPreferenceFragment.GlassReelsHideRow reels = (HushgramPreferenceFragment.GlassReelsHideRow) found;
        assertEquals("Hide the tab bar on Reels", String.valueOf(reels.getTitle()));
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), reels);
        assertEquals("Tab bar", String.valueOf(section.getTitle()));
        int scrollAt = -1;
        int reelsAt = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            String key = section.getPreference(i).getKey();
            if (Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.key.equals(key)) scrollAt = i;
            if (Settings.GLASS_TAB_BAR_REELS_HIDE.key.equals(key)) reelsAt = i;
        }
        assertTrue(scrollAt >= 0);
        assertEquals("right after Hide the tab bar as you scroll", scrollAt + 1, reelsAt);
        List<String> entries = new ArrayList<>();
        for (CharSequence entry : reels.getEntries()) entries.add(String.valueOf(entry));
        assertEquals(Arrays.asList("Never", "After 2 seconds", "After 3 seconds", "After 5 seconds", "After 8 seconds"), entries);
        List<String> values = new ArrayList<>();
        for (CharSequence value : reels.getEntryValues()) values.add(String.valueOf(value));
        assertEquals(Arrays.asList("NEVER", "TWO_SECONDS", "THREE_SECONDS", "FIVE_SECONDS", "EIGHT_SECONDS"), values);
        assertEquals("NEVER", reels.getValue());
        assertEquals("Never. Pick a time and the tab bar slides away once a reel has played that long without a touch. "
                + "Restart Instagram after changing it.", String.valueOf(reels.getSummary()));
        assertFalse("nothing owed before a pick",
                AbstractPreferenceFragment.restartPending.contains(Settings.GLASS_TAB_BAR_REELS_HIDE.key));

        reels.setValue("THREE_SECONDS");
        ShadowLooper.idleMainLooper();
        assertEquals(GlassReelsHide.THREE_SECONDS, Settings.GLASS_TAB_BAR_REELS_HIDE.savedValue());
        assertEquals(3_000L, Settings.GLASS_TAB_BAR_REELS_HIDE.savedValue().millis);
        assertEquals("On Reels, the tab bar slides away after 3 seconds without a touch. Tap the bottom edge of the screen, "
                + "change tab or press Back to bring it back. Restart Instagram after changing it.",
                String.valueOf(reels.getSummary()));
        assertTrue(AbstractPreferenceFragment.restartPending.contains(Settings.GLASS_TAB_BAR_REELS_HIDE.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_REELS_HIDE.key));

        reels.setValue("NEVER");
        ShadowLooper.idleMainLooper();
        assertEquals(GlassReelsHide.NEVER, Settings.GLASS_TAB_BAR_REELS_HIDE.savedValue());
        assertTrue(String.valueOf(reels.getSummary()), String.valueOf(reels.getSummary()).startsWith("Never. "));
        assertFalse("back where it started, nothing is owed",
                AbstractPreferenceFragment.restartPending.contains(Settings.GLASS_TAB_BAR_REELS_HIDE.key));
    }

    /** It stands on its own: Instagram's own bar slides away too (#343), and the scroll switch above it has no say. */
    @Test public void hideTheTabBarOnReelsNeedsNeitherTheGlassBarNorTheScrollSwitch() {
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.save(false);
        assertTrue(Settings.GLASS_TAB_BAR_REELS_HIDE.isAvailable());
        Settings.GLASS_TAB_BAR.save(false);
        assertTrue("Instagram's own bar slides away too", Settings.GLASS_TAB_BAR_REELS_HIDE.isAvailable());
        Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.save(true);
        assertTrue(Settings.GLASS_TAB_BAR_REELS_HIDE.isAvailable());
    }

    /**
     * Slide across the tabs (#136) stays under Tab bar right before Haptics on the tab bar when the glass rows move to
     * Liquid glass (#912), since Instagram's own bar slides too (#201), off to start, offered with or without the
     * glass, backed up, and read as the bar is built, so it asks for a restart. Pause turns it off.
     */
    @Test public void slideAcrossTheTabsStartsOffBeforeTheGlassAndAsksForARestart() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        SwitchPreference slide = (SwitchPreference) row(Settings.GLASS_TAB_BAR_SLIDE.key);
        assertNotNull(slide);
        assertEquals("Slide across the tabs", String.valueOf(slide.getTitle()));
        assertEquals("Put a finger on the tab bar and slide it sideways. A highlight follows your finger, and letting "
                + "go opens the tab under it. Taps and long presses on a tab work as before. It works with or without "
                + "Glass tab bar. Restart Instagram after changing it.", String.valueOf(slide.getSummary()));
        assertFalse(slide.isChecked());
        assertFalse(Settings.GLASS_TAB_BAR_SLIDE.defaultValue);
        assertTrue(Settings.GLASS_TAB_BAR_SLIDE.rebootApp);
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), slide);
        assertEquals("Tab bar", String.valueOf(section.getTitle()));
        int slideAt = -1;
        int glassAt = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            String key = section.getPreference(i).getKey();
            if (Settings.GLASS_TAB_BAR_SLIDE.key.equals(key)) slideAt = i;
            if (Settings.GLASS_TAB_BAR_HAPTICS.key.equals(key)) glassAt = i;
        }
        assertTrue(glassAt >= 0);
        assertEquals("right before Haptics on the tab bar", glassAt - 1, slideAt);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_SLIDE.key));

        Settings.GLASS_TAB_BAR.save(false);
        assertTrue("Instagram's own bar slides too", Settings.GLASS_TAB_BAR_SLIDE.isAvailable());
        Settings.GLASS_TAB_BAR.save(true);
        assertTrue(Settings.GLASS_TAB_BAR_SLIDE.isAvailable());

        Settings.GLASS_TAB_BAR_SLIDE.save(true);
        assertTrue(Settings.GLASS_TAB_BAR_SLIDE.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused, no slide", Settings.GLASS_TAB_BAR_SLIDE.get());
        assertTrue(Settings.GLASS_TAB_BAR_SLIDE.savedValue());
    }

    /**
     * The liquid glass look (#65) is a switch right after Blur behind the tab bar, off to start, offered with the
     * glass bar, backed up, and read as the bar is built, so it asks for a restart. Pause turns it off.
     */
    @Test public void theLiquidLookStartsOffAfterTheBlurAndAsksForARestart() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        SwitchPreference liquid = (SwitchPreference) row(Settings.GLASS_TAB_BAR_LIQUID.key);
        assertNotNull(liquid);
        assertEquals("Liquid glass look", String.valueOf(liquid.getTitle()));
        assertEquals("Rounds the pill and its highlight and puts Search in a glass circle of its own. Scrolling a list "
                + "down shrinks the bar to the tab you're on and Search, unless Hide the tab bar as you scroll is on. "
                + "Restart Instagram after changing it. Can slow down older phones.", String.valueOf(liquid.getSummary()));
        assertFalse(liquid.isChecked());
        assertFalse(Settings.GLASS_TAB_BAR_LIQUID.defaultValue);
        assertTrue(Settings.GLASS_TAB_BAR_LIQUID.rebootApp);
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), liquid);
        assertEquals("Liquid glass", String.valueOf(section.getTitle()));
        int blurAt = -1;
        int tintAt = -1;
        int liquidAt = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            String key = section.getPreference(i).getKey();
            if (Settings.GLASS_TAB_BAR_BLUR_RADIUS.key.equals(key)) blurAt = i;
            if (Settings.GLASS_TAB_BAR_OPACITY.key.equals(key)) tintAt = i;
            if (Settings.GLASS_TAB_BAR_LIQUID.key.equals(key)) liquidAt = i;
        }
        assertEquals("Tint after Blur strength and Color saturation, so they share a screen with the preview",
                blurAt + 2, tintAt);
        assertEquals("right after Tint, its color, Hide the pill's outline (#875) and Dark grey highlight (#1257)", tintAt + 5, liquidAt);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_LIQUID.key));

        Settings.GLASS_TAB_BAR.save(false);
        assertFalse("no glass bar, no liquid look", Settings.GLASS_TAB_BAR_LIQUID.isAvailable());
        Settings.GLASS_TAB_BAR.save(true);
        assertTrue(Settings.GLASS_TAB_BAR_LIQUID.isAvailable());

        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        assertTrue(Settings.GLASS_TAB_BAR_LIQUID.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused, the floating bar of before", Settings.GLASS_TAB_BAR_LIQUID.get());
        assertTrue(Settings.GLASS_TAB_BAR_LIQUID.savedValue());
    }

    /**
     * Keep the pill full size (#256) is a switch right after the liquid look's rim and its slider, off to start,
     * offered while the liquid look is on, backed up, and read as the bar is built, so it asks for a restart.
     */
    @Test public void keepThePillFullSizeSitsUnderTheLiquidLookAndStartsOff() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        SwitchPreference keep = (SwitchPreference) row(Settings.GLASS_TAB_BAR_KEEP_SIZE.key);
        assertNotNull(keep);
        assertEquals("Keep the pill full size", String.valueOf(keep.getTitle()));
        assertEquals("Scrolling a list down leaves the liquid pill as it is, every tab in place. Restart Instagram "
                + "after changing it.", String.valueOf(keep.getSummary()));
        assertFalse(keep.isChecked());
        assertFalse(Settings.GLASS_TAB_BAR_KEEP_SIZE.defaultValue);
        assertTrue(Settings.GLASS_TAB_BAR_KEEP_SIZE.rebootApp);
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), keep);
        int strengthAt = -1;
        int keepAt = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            String key = section.getPreference(i).getKey();
            if (Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.key.equals(key)) strengthAt = i;
            if (Settings.GLASS_TAB_BAR_KEEP_SIZE.key.equals(key)) keepAt = i;
        }
        assertTrue(strengthAt >= 0);
        assertEquals("right after the refraction slider", strengthAt + 1, keepAt);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_KEEP_SIZE.key));

        assertFalse("no liquid look, nothing to keep", Settings.GLASS_TAB_BAR_KEEP_SIZE.isAvailable());
        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        assertFalse("the liquid switch is on, but the glass bar above it is off",
                Settings.GLASS_TAB_BAR_KEEP_SIZE.isAvailable());
        Settings.GLASS_TAB_BAR.save(true);
        assertTrue(Settings.GLASS_TAB_BAR_KEEP_SIZE.isAvailable());
    }

    /**
     * #705: Glass lens under your finger is a switch right after Keep the pill full size, off to start, offered
     * only with the liquid look on, since only its bubble has a lens, backed up, and read as the bar is built.
     */
    @Test public void glassLensUnderYourFingerSitsUnderTheLiquidLookAndStartsOff() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        SwitchPreference lens = (SwitchPreference) row(Settings.GLASS_TAB_BAR_HOLD_LENS.key);
        assertNotNull(lens);
        assertEquals("Glass lens under your finger", String.valueOf(lens.getTitle()));
        assertEquals("Hold a finger on the liquid pill's bubble, or slide it across the tabs, and the bubble swells "
                + "and bends what's behind it harder, like glass under a fingertip. It eases back when you let go. "
                + "Tapping another tab swells it on the way there too. The bend needs Blur behind the tab bar and Android 13 or newer. Restart Instagram after changing it. "
                + "Can slow down older phones.", String.valueOf(lens.getSummary()));
        assertFalse(lens.isChecked());
        assertFalse(Settings.GLASS_TAB_BAR_HOLD_LENS.defaultValue);
        assertTrue(Settings.GLASS_TAB_BAR_HOLD_LENS.rebootApp);
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), lens);
        int keepAt = -1;
        int lensAt = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            String key = section.getPreference(i).getKey();
            if (Settings.GLASS_TAB_BAR_KEEP_SIZE.key.equals(key)) keepAt = i;
            if (Settings.GLASS_TAB_BAR_HOLD_LENS.key.equals(key)) lensAt = i;
        }
        assertTrue(keepAt >= 0);
        assertEquals("right after Keep the pill full size", keepAt + 1, lensAt);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_HOLD_LENS.key));

        assertFalse("no glass bar, no bubble", Settings.GLASS_TAB_BAR_HOLD_LENS.isAvailable());
        Settings.GLASS_TAB_BAR.save(true);
        assertFalse("the standard pill has no bubble to grow", Settings.GLASS_TAB_BAR_HOLD_LENS.isAvailable());
        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        assertTrue(Settings.GLASS_TAB_BAR_HOLD_LENS.isAvailable());
    }

    /**
     * #875: Keep Search in the pill is a switch right after Glass lens under your finger, off to start so the
     * liquid look keeps Search's circle, offered only with the liquid look on, backed up, and read as the bar is
     * built, so it asks for a restart.
     */
    @Test public void keepSearchInThePillSitsUnderTheLiquidLookAndStartsOff() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        SwitchPreference inPill = (SwitchPreference) row(Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.key);
        assertNotNull(inPill);
        assertEquals("Keep Search in the pill", String.valueOf(inPill.getTitle()));
        assertEquals("With Liquid glass look on, Search stays in the pill with the other tabs instead of a glass "
                + "circle of its own. Restart Instagram after changing it.", String.valueOf(inPill.getSummary()));
        assertFalse(inPill.isChecked());
        assertFalse(Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.defaultValue);
        assertTrue(Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.rebootApp);
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), inPill);
        int lensAt = -1;
        int inPillAt = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            String key = section.getPreference(i).getKey();
            if (Settings.GLASS_TAB_BAR_HOLD_LENS.key.equals(key)) lensAt = i;
            if (Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.key.equals(key)) inPillAt = i;
        }
        assertTrue(lensAt >= 0);
        assertEquals("right after Glass lens under your finger", lensAt + 1, inPillAt);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.key));

        assertFalse("no glass bar, no pill", Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.isAvailable());
        Settings.GLASS_TAB_BAR.save(true);
        assertFalse("the standard pill keeps Search anyway", Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.isAvailable());
        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        assertTrue(Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.isAvailable());
    }

    /**
     * #875: Tint color is a list right after Tint intensity, starting on Instagram's colors, with light, dark, AMOLED
     * black, the phone's Material You accent and a custom color, each saying what it does. The custom color is typed
     * in the row after it, and saving one picks Custom. Both rest with the bar off, and while the Material look draws
     * the pill in its own colors, each saying which switch is in the way. Both show at once and are backed up.
     */
    @Test public void tintColorSitsAfterTintIntensityWithItsCustomColorAndStartsOnInstagrams() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        Preference found = row(Settings.GLASS_TAB_BAR_TINT.key);
        assertTrue(found instanceof ListPreference);
        ListPreference tint = (ListPreference) found;
        assertEquals("Tint color", String.valueOf(tint.getTitle()));
        List<String> labels = new ArrayList<>();
        for (CharSequence entry : tint.getEntries()) labels.add(String.valueOf(entry));
        assertEquals(Arrays.asList("Instagram's colors", "Light", "Dark", "AMOLED black", "Material You", "Custom"), labels);
        List<String> values = new ArrayList<>();
        for (CharSequence value : tint.getEntryValues()) values.add(String.valueOf(value));
        assertEquals(Arrays.asList("INSTAGRAM", "LIGHT", "DARK", "AMOLED", "WALLPAPER", "CUSTOM"), values);
        assertEquals("INSTAGRAM", tint.getValue());
        assertEquals(GlassTint.INSTAGRAM, Settings.GLASS_TAB_BAR_TINT.defaultValue);
        assertFalse("a pick shows on the bar at once", Settings.GLASS_TAB_BAR_TINT.rebootApp);
        assertFalse(Settings.GLASS_TAB_BAR_TINT_CUSTOM.rebootApp);
        assertFalse(tint.isEnabled());
        assertEquals("Turn on Glass tab bar to use this choice.", String.valueOf(tint.getSummary()));
        Preference customFound = row(Settings.GLASS_TAB_BAR_TINT_CUSTOM.key);
        assertTrue(customFound instanceof EditTextPreference);
        EditTextPreference custom = (EditTextPreference) customFound;
        assertEquals("Custom tint color", String.valueOf(custom.getTitle()));
        assertEquals("A color as six hex digits, like #4A6B82. Saving it picks Custom under Tint color.",
                String.valueOf(custom.getDialogMessage()));
        assertFalse(custom.isEnabled());
        assertEquals("Turn on Glass tab bar to use this choice.", String.valueOf(custom.getSummary()));

        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), tint);
        assertEquals("Liquid glass", String.valueOf(section.getTitle()));
        int intensityAt = -1;
        int colorAt = -1;
        int customAt = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            String key = section.getPreference(i).getKey();
            if (Settings.GLASS_TAB_BAR_OPACITY.key.equals(key)) intensityAt = i;
            if (Settings.GLASS_TAB_BAR_TINT.key.equals(key)) colorAt = i;
            if (Settings.GLASS_TAB_BAR_TINT_CUSTOM.key.equals(key)) customAt = i;
        }
        assertTrue(intensityAt >= 0);
        assertEquals("right after Tint intensity", intensityAt + 1, colorAt);
        assertEquals("its custom color next", colorAt + 1, customAt);

        ((SwitchPreference) row(Settings.GLASS_TAB_BAR.key)).setChecked(true);
        ShadowLooper.idleMainLooper();
        assertTrue(tint.isEnabled());
        assertTrue(custom.isEnabled());
        assertEquals("The glass takes Instagram's own colors, dark or light with its theme.", String.valueOf(tint.getSummary()));
        assertEquals("None yet. Custom keeps Instagram's colors until you type one.", String.valueOf(custom.getSummary()));
        String[] said = {
                "The glass takes Instagram's own colors, dark or light with its theme.",
                "Frosted white glass whatever Instagram's theme, with the tab icons dark on it.",
                "Dark gray glass whatever Instagram's theme, with the tab icons white on it.",
                "A black pill with no sheen, for AMOLED screens. In Instagram's light theme it turns frosted white. "
                        + "A lower Tint intensity lets what's behind it show through.",
                "The glass takes the accent color Android picks from your wallpaper. Android 12 and newer. Older phones "
                        + "keep Instagram's colors.",
                "The glass takes the color you type under Custom tint color.",
        };
        for (GlassTint each : GlassTint.values()) {
            tint.setValue(each.name());
            ShadowLooper.idleMainLooper();
            assertEquals(each, Settings.GLASS_TAB_BAR_TINT.savedValue());
            assertEquals(each.name(), said[each.ordinal()], String.valueOf(tint.getSummary()));
            assertFalse("no restart for " + each, AbstractPreferenceFragment.restartPending.contains(Settings.GLASS_TAB_BAR_TINT.key));
        }
        tint.setValue(GlassTint.LIGHT.name());
        ShadowLooper.idleMainLooper();

        Preference.OnPreferenceChangeListener typed = custom.getOnPreferenceChangeListener();
        assertFalse("a word isn't a color", typed.onPreferenceChange(custom, "teal"));
        assertEquals(GlassTint.LIGHT, Settings.GLASS_TAB_BAR_TINT.savedValue());
        assertTrue(typed.onPreferenceChange(custom, "#4A6B82"));
        custom.setText("#4A6B82");
        ShadowLooper.idleMainLooper();
        assertEquals("saving a color picks Custom", GlassTint.CUSTOM, Settings.GLASS_TAB_BAR_TINT.savedValue());
        assertEquals("CUSTOM", tint.getValue());
        assertEquals("#4A6B82", Settings.GLASS_TAB_BAR_TINT_CUSTOM.savedValue());
        assertEquals("#4A6B82", String.valueOf(custom.getSummary()));
        assertFalse(AbstractPreferenceFragment.restartPending.contains(Settings.GLASS_TAB_BAR_TINT_CUSTOM.key));

        ((SwitchPreference) row(Settings.GLASS_TAB_BAR_MATERIAL.key)).setChecked(true);
        ShadowLooper.idleMainLooper();
        assertFalse("the Material look draws in its own colors", tint.isEnabled());
        assertFalse(custom.isEnabled());
        assertEquals("Turn off Material look to use this choice.", String.valueOf(tint.getSummary()));
        assertEquals("Turn off Material look to use this choice.", String.valueOf(custom.getSummary()));
        assertEquals("the pick is kept for later", GlassTint.CUSTOM, Settings.GLASS_TAB_BAR_TINT.savedValue());
        ((SwitchPreference) row(Settings.GLASS_TAB_BAR_LIQUID.key)).setChecked(true);
        ShadowLooper.idleMainLooper();
        assertTrue("the liquid look wins over the Material look", tint.isEnabled());
        assertEquals("The glass takes the color you type under Custom tint color.", String.valueOf(tint.getSummary()));

        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_TINT.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_TINT_CUSTOM.key));
        assertTrue(ConfigurationBackup.textAllowed(Settings.GLASS_TAB_BAR_TINT_CUSTOM, "#4A6B82"));
        assertTrue(ConfigurationBackup.textAllowed(Settings.GLASS_TAB_BAR_TINT_CUSTOM, ""));
        assertFalse(ConfigurationBackup.textAllowed(Settings.GLASS_TAB_BAR_TINT_CUSTOM, "4a6b82"));
        assertFalse(ConfigurationBackup.textAllowed(Settings.GLASS_TAB_BAR_TINT_CUSTOM, "teal"));
    }

    /**
     * A color typed under Custom tint color can be taken back: saving the field blank leaves none
     * typed, as at the start, and Tint color keeps its pick. A word is still refused.
     */
    @Test public void aBlankCustomTintColorClearsTheColorTyped() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        HushgramPreferenceFragment.GlassTintCustomRow custom =
                (HushgramPreferenceFragment.GlassTintCustomRow) row(Settings.GLASS_TAB_BAR_TINT_CUSTOM.key);
        ListPreference tint = (ListPreference) row(Settings.GLASS_TAB_BAR_TINT.key);
        ((SwitchPreference) row(Settings.GLASS_TAB_BAR.key)).setChecked(true);
        ShadowLooper.idleMainLooper();
        assertTrue(custom.isEnabled());
        custom.showDialog(null);
        android.app.AlertDialog dialog = (android.app.AlertDialog) custom.getDialog();
        android.widget.EditText field = custom.getEditText();
        field.setText("#4a6b82");
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertFalse(dialog.isShowing());
        assertEquals("#4A6B82", Settings.GLASS_TAB_BAR_TINT_CUSTOM.savedValue());
        assertEquals(GlassTint.CUSTOM, Settings.GLASS_TAB_BAR_TINT.savedValue());

        custom.showDialog(null);
        dialog = (android.app.AlertDialog) custom.getDialog();
        field = custom.getEditText();
        assertEquals("#4A6B82", field.getText().toString());
        field.setText("  ");
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertNull("a blank field is no mistake", field.getError());
        assertFalse("a blank field saves", dialog.isShowing());
        assertEquals("", Settings.GLASS_TAB_BAR_TINT_CUSTOM.savedValue());
        assertEquals("None yet. Custom keeps Instagram's colors until you type one.", String.valueOf(custom.getSummary()));
        assertEquals("Tint color keeps its pick", GlassTint.CUSTOM, Settings.GLASS_TAB_BAR_TINT.savedValue());
        assertEquals("CUSTOM", tint.getValue());

        custom.showDialog(null);
        dialog = (android.app.AlertDialog) custom.getDialog();
        field = custom.getEditText();
        field.setText("teal");
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        assertTrue("a word isn't a color", dialog.isShowing());
        assertEquals("That isn't a color. Try #4A6B82.", String.valueOf(field.getError()));
        assertEquals("", Settings.GLASS_TAB_BAR_TINT_CUSTOM.savedValue());
    }

    /**
     * Bend light at the edges (#369) is a switch right after the liquid look, off to start, offered
     * while the pill is blurred, liquid or not (#391), backed up, and read as the bar is built, so it
     * asks for a restart.
     */
    @Test public void bendLightAtTheEdgesSitsUnderTheBlurAndStartsOff() throws Exception {
        open(PatchFamily.GLASS_TAB_BAR);
        SwitchPreference refract = (SwitchPreference) row(Settings.GLASS_TAB_BAR_REFRACT.key);
        assertNotNull(refract);
        assertEquals("Bend light at the edges", String.valueOf(refract.getTitle()));
        assertEquals("The pill's rim bends what's behind it like real glass, so what passes under the edge "
                + "shows upside down. Android 13 and newer. Restart Instagram after changing it. Can slow down older phones.",
                String.valueOf(refract.getSummary()));
        assertFalse(refract.isChecked());
        assertFalse(Settings.GLASS_TAB_BAR_REFRACT.defaultValue);
        assertTrue(Settings.GLASS_TAB_BAR_REFRACT.rebootApp);
        PreferenceGroup section = sectionOf(page.getPreferenceScreen(), refract);
        int liquidAt = -1;
        int refractAt = -1;
        for (int i = 0; i < section.getPreferenceCount(); i++) {
            String key = section.getPreference(i).getKey();
            if (Settings.GLASS_TAB_BAR_LIQUID.key.equals(key)) liquidAt = i;
            if (Settings.GLASS_TAB_BAR_REFRACT.key.equals(key)) refractAt = i;
        }
        assertTrue(liquidAt >= 0);
        assertEquals("Stretch between tabs right after Liquid glass look (#912)", Settings.GLASS_TAB_BAR_STRETCH.key,
                section.getPreference(liquidAt + 1).getKey());
        assertEquals("then Bend light", liquidAt + 2, refractAt);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_REFRACT.key));

        assertFalse("no glass bar, no rim", Settings.GLASS_TAB_BAR_REFRACT.isAvailable());
        Settings.GLASS_TAB_BAR.save(true);
        assertFalse(Settings.GLASS_TAB_BAR_LIQUID.savedValue());
        assertTrue("the standard pill bends too (#391)", Settings.GLASS_TAB_BAR_REFRACT.isAvailable());
        Settings.GLASS_TAB_BAR_REFRACT.save(true);
        assertTrue("and so is its slider", Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.isAvailable());
        Settings.GLASS_TAB_BAR_BLUR.save(false);
        assertFalse("no blur, nothing to bend", Settings.GLASS_TAB_BAR_REFRACT.isAvailable());
        assertFalse(Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.isAvailable());
    }

    /**
     * A choice two levels under the glass bar rests while the bar is off, even with the switch right
     * above it on, so settings search doesn't offer it (found 2026-10-19: parent() asked one level up).
     */
    @Test public void aChoiceTwoLevelsDownRestsWhileTheGlassBarIsOff() throws Exception {
        assertTrue("Haptics starts on", Settings.GLASS_TAB_BAR_HAPTICS.savedValue());
        assertFalse(Settings.GLASS_TAB_BAR.savedValue());
        assertFalse(Settings.GLASS_TAB_BAR_HAPTICS.isAvailable());
        assertFalse("its switch is on, but the glass bar is off", Settings.GLASS_TAB_BAR_HAPTIC_STYLE.isAvailable());
        open(PatchFamily.GLASS_TAB_BAR);
        Preference style = row(Settings.GLASS_TAB_BAR_HAPTIC_STYLE.key);
        assertNotNull(style);
        assertFalse(style.isEnabled());

        Settings.GLASS_TAB_BAR.save(true);
        assertTrue(Settings.GLASS_TAB_BAR_HAPTIC_STYLE.isAvailable());
        Settings.GLASS_TAB_BAR_HAPTICS.save(false);
        assertFalse(Settings.GLASS_TAB_BAR_HAPTIC_STYLE.isAvailable());
    }

    /** Every wait on the list is a whole number of seconds, shortest first, so the label and the timer agree. */
    @Test public void theReelsWaitsAreWholeSecondsInOrder() {
        long last = -1;
        for (GlassReelsHide delay : GlassReelsHide.values()) {
            assertTrue(delay.name(), delay.millis > last);
            assertEquals(delay.name(), 0L, delay.millis % 1000);
            last = delay.millis;
            String label = HushgramPreferenceFragment.glassReelsHideLabel(delay);
            String summary = HushgramPreferenceFragment.glassReelsHideSummary(delay);
            if (delay == GlassReelsHide.NEVER) {
                assertEquals("Never", label);
            } else {
                assertEquals("After " + delay.millis / 1000 + " seconds", label);
                assertTrue(summary, summary.contains("after " + delay.millis / 1000 + " seconds"));
                assertTrue(summary, summary.contains("press Back"));
            }
            assertTrue(summary, summary.endsWith("Restart Instagram after changing it."));
        }
    }

    /**
     * The pill's height, its corners, the space under it and the wait on Reels are read as Instagram builds
     * the bar, so a pick waits on a restart. The page says so and the screen offers the restart; without
     * that, a pick looked like it did nothing (#87, on the S22). The opacity and blur sliders are read on
     * every draw (#391), so moving them owes nothing.
     */
    @Test public void theGlassChoicesAskForARestart() throws Exception {
        for (Setting<?> setting : List.<Setting<?>>of(Settings.GLASS_TAB_BAR_HEIGHT,
                Settings.GLASS_TAB_BAR_CORNERS, Settings.GLASS_TAB_BAR_LIFT, Settings.GLASS_TAB_BAR_REELS_HIDE)) {
            assertTrue(setting.key, setting.rebootApp);
        }
        for (Setting<?> setting : List.<Setting<?>>of(Settings.GLASS_TAB_BAR_OPACITY, Settings.GLASS_TAB_BAR_BLUR_RADIUS)) {
            assertFalse(setting.key, setting.rebootApp);
        }
        open(PatchFamily.GLASS_TAB_BAR);
        assertFalse("nothing owed yet", page.restartActionAvailable());

        ((HushgramPreferenceFragment.SliderRow) row(Settings.GLASS_TAB_BAR_OPACITY.key)).choose(70);
        ((HushgramPreferenceFragment.SliderRow) row(Settings.GLASS_TAB_BAR_BLUR_RADIUS.key)).choose(40);
        ShadowLooper.idleMainLooper();
        assertEquals(70, (int) Settings.GLASS_TAB_BAR_OPACITY.savedValue());
        assertEquals(40, (int) Settings.GLASS_TAB_BAR_BLUR_RADIUS.savedValue());
        assertFalse("the sliders show at once", page.restartActionAvailable());

        HushgramPreferenceFragment.GlassLiftRow lift = (HushgramPreferenceFragment.GlassLiftRow) row(Settings.GLASS_TAB_BAR_LIFT.key);
        lift.setValue("MORE");
        ShadowLooper.idleMainLooper();
        assertTrue(AbstractPreferenceFragment.restartPending.contains(Settings.GLASS_TAB_BAR_LIFT.key));
        assertTrue("the screen offers the restart", page.restartActionAvailable());

        lift.setValue("STANDARD");
        ShadowLooper.idleMainLooper();
        assertFalse("back where it started, nothing is owed",
                AbstractPreferenceFragment.restartPending.contains(Settings.GLASS_TAB_BAR_LIFT.key));
        assertFalse(page.restartActionAvailable());
    }

    @Test public void savedOnYourProfileStartsOffUnderProfiles() throws Exception {
        open(PatchFamily.SAVED_ON_PROFILE);
        SwitchPreference saved = (SwitchPreference) row(Settings.SAVED_ON_PROFILE.key);
        assertNotNull(saved);
        assertEquals("Saved tab on your profile", String.valueOf(saved.getTitle()));
        assertEquals("Profiles", String.valueOf(sectionOf(page.getPreferenceScreen(), saved).getTitle()));
        assertFalse(saved.isChecked());
        assertTrue(Settings.SAVED_ON_PROFILE.rebootApp);
    }

    /** The fast scroll sits right under the bookmark, starts off, and works without a restart (#644). */
    @Test public void fastScrollInSavedStartsOffUnderTheBookmark() throws Exception {
        open(PatchFamily.SAVED_ON_PROFILE);
        SwitchPreference saved = (SwitchPreference) row(Settings.SAVED_ON_PROFILE.key);
        SwitchPreference fast = (SwitchPreference) row(Settings.SAVED_FAST_SCROLL.key);
        assertNotNull(fast);
        assertEquals("Fast scroll in Saved", String.valueOf(fast.getTitle()));
        assertSame(sectionOf(page.getPreferenceScreen(), saved), sectionOf(page.getPreferenceScreen(), fast));
        assertEquals(saved.getOrder() + 1, fast.getOrder());
        assertFalse(fast.isChecked());
        assertFalse(Settings.SAVED_FAST_SCROLL.rebootApp);
    }

    /** The same handle on Home sits in Feed and in chats in Messages, both off, with no restart (#826). */
    @Test public void fastScrollOnHomeAndInChatsStartOffUnderFeedAndMessages() throws Exception {
        open(PatchFamily.SAVED_ON_PROFILE);
        SwitchPreference home = (SwitchPreference) row(Settings.FAST_SCROLL_HOME.key);
        SwitchPreference chats = (SwitchPreference) row(Settings.FAST_SCROLL_CHATS.key);
        assertNotNull(home);
        assertNotNull(chats);
        assertEquals("Fast scroll on Home", String.valueOf(home.getTitle()));
        assertEquals("Fast scroll in chats", String.valueOf(chats.getTitle()));
        assertEquals("Feed", String.valueOf(sectionOf(page.getPreferenceScreen(), home).getTitle()));
        assertEquals("Messages", String.valueOf(sectionOf(page.getPreferenceScreen(), chats).getTitle()));
        assertFalse(home.isChecked());
        assertFalse(chats.isChecked());
        assertFalse(Settings.FAST_SCROLL_HOME.rebootApp);
        assertFalse(Settings.FAST_SCROLL_CHATS.rebootApp);
    }

    /** Hiding the + sits right under the fast scroll, starts off, and works without a restart (#762). */
    @Test public void hideTheNewCollectionButtonStartsOffUnderTheFastScroll() throws Exception {
        open(PatchFamily.SAVED_ON_PROFILE);
        SwitchPreference fast = (SwitchPreference) row(Settings.SAVED_FAST_SCROLL.key);
        SwitchPreference plus = (SwitchPreference) row(Settings.HIDE_SAVED_NEW_COLLECTION.key);
        assertNotNull(plus);
        assertEquals("Hide the New collection button", String.valueOf(plus.getTitle()));
        assertEquals("Takes the + for a new collection off the top of Saved. Your collections stay.",
                String.valueOf(plus.getSummary()));
        assertSame(sectionOf(page.getPreferenceScreen(), fast), sectionOf(page.getPreferenceScreen(), plus));
        assertEquals(fast.getOrder() + 1, plus.getOrder());
        assertFalse(plus.isChecked());
        assertFalse(Settings.HIDE_SAVED_NEW_COLLECTION.rebootApp);
    }

    /** A build where neither Saved screen's top bar matched keeps the bookmark and fast scroll, without the + switch. */
    @Test public void withoutTheTopBarHookTheNewCollectionSwitchIsLeftOut() throws Exception {
        PatchFamily.savedNewCollectionForTests = false;
        open(PatchFamily.SAVED_ON_PROFILE);
        assertNotNull(row(Settings.SAVED_ON_PROFILE.key));
        assertNotNull(row(Settings.SAVED_FAST_SCROLL.key));
        assertNull(row(Settings.HIDE_SAVED_NEW_COLLECTION.key));
    }

    /**
     * Saved's Reels tab sits right under the +, without a restart, and the Search tab's Saved right
     * under that, with one (#810). Both start off.
     */
    @Test public void savedsReelsTabAndTheSearchTabsSavedFollowThePlus() throws Exception {
        open(PatchFamily.SAVED_ON_PROFILE);
        SwitchPreference plus = (SwitchPreference) row(Settings.HIDE_SAVED_NEW_COLLECTION.key);
        SwitchPreference reels = (SwitchPreference) row(Settings.HIDE_SAVED_REELS_TAB.key);
        SwitchPreference explore = (SwitchPreference) row(Settings.HIDE_EXPLORE_SAVED.key);
        assertNotNull(reels);
        assertNotNull(explore);
        assertEquals("Hide the Reels tab in Saved", String.valueOf(reels.getTitle()));
        assertEquals("Takes the Reels tab out of Saved. Your saved reels stay saved.", String.valueOf(reels.getSummary()));
        assertEquals("Hide Saved on the Search tab", String.valueOf(explore.getTitle()));
        assertEquals("Takes the Saved bookmark off the top of the Search tab. Restart Instagram after changing it.",
                String.valueOf(explore.getSummary()));
        assertSame(sectionOf(page.getPreferenceScreen(), plus), sectionOf(page.getPreferenceScreen(), reels));
        assertSame(sectionOf(page.getPreferenceScreen(), plus), sectionOf(page.getPreferenceScreen(), explore));
        assertEquals(plus.getOrder() + 1, reels.getOrder());
        assertEquals(reels.getOrder() + 1, explore.getOrder());
        assertFalse(reels.isChecked());
        assertFalse(explore.isChecked());
        assertFalse(Settings.HIDE_SAVED_REELS_TAB.rebootApp);
        assertTrue(Settings.HIDE_EXPLORE_SAVED.rebootApp);
    }

    /** A build where Saved's tab list or the Search tab's bar didn't match leaves that switch out, and keeps the rest. */
    @Test public void withoutTheirHooksTheReelsTabAndSearchTabSwitchesAreLeftOut() throws Exception {
        PatchFamily.savedReelsTabForTests = false;
        PatchFamily.exploreSavedForTests = false;
        open(PatchFamily.SAVED_ON_PROFILE);
        assertNotNull(row(Settings.SAVED_ON_PROFILE.key));
        assertNotNull(row(Settings.HIDE_SAVED_NEW_COLLECTION.key));
        assertNull(row(Settings.HIDE_SAVED_REELS_TAB.key));
        assertNull(row(Settings.HIDE_EXPLORE_SAVED.key));
    }

    @Test public void batteryHoldsAllSevenWakeUpSwitchesAndAllStartOff() throws Exception {
        open(PatchFamily.STOP_HEARTBEAT);
        SwitchPreference heartbeat = (SwitchPreference) row(Settings.STOP_HEARTBEAT.key);
        SwitchPreference upload = (SwitchPreference) row(Settings.STOP_UPLOAD_ALARM.key);
        SwitchPreference fetch = (SwitchPreference) row(Settings.STOP_BACKGROUND_FETCH.key);
        SwitchPreference scans = (SwitchPreference) row(Settings.STOP_GALLERY_SCAN.key);
        SwitchPreference downloads = (SwitchPreference) row(Settings.STOP_LEAVE_PREFETCH.key);
        SwitchPreference accounts = (SwitchPreference) row(Settings.ANSWER_ACCOUNT_CHECKS.key);
        SwitchPreference helpers = (SwitchPreference) row(Settings.STOP_BACKGROUND_HELPERS.key);
        assertNotNull(heartbeat);
        assertNotNull(upload);
        assertNotNull(fetch);
        assertNotNull(scans);
        assertNotNull(downloads);
        assertNotNull(accounts);
        assertNotNull(helpers);
        assertEquals("Battery", String.valueOf(sectionOf(page.getPreferenceScreen(), heartbeat).getTitle()));
        assertSame(sectionOf(page.getPreferenceScreen(), heartbeat), sectionOf(page.getPreferenceScreen(), upload));
        assertSame(sectionOf(page.getPreferenceScreen(), heartbeat), sectionOf(page.getPreferenceScreen(), fetch));
        assertSame(sectionOf(page.getPreferenceScreen(), heartbeat), sectionOf(page.getPreferenceScreen(), scans));
        assertSame(sectionOf(page.getPreferenceScreen(), heartbeat), sectionOf(page.getPreferenceScreen(), downloads));
        assertSame(sectionOf(page.getPreferenceScreen(), heartbeat), sectionOf(page.getPreferenceScreen(), accounts));
        assertSame(sectionOf(page.getPreferenceScreen(), heartbeat), sectionOf(page.getPreferenceScreen(), helpers));
        assertEquals("Stop background feed refresh", String.valueOf(fetch.getTitle()));
        assertEquals("Stop background photo scans", String.valueOf(scans.getTitle()));
        assertEquals("Stop feed downloads after you leave", String.valueOf(downloads.getTitle()));
        assertEquals("Let Instagram close after account checks", String.valueOf(accounts.getTitle()));
        assertEquals("Stop Instagram's background helpers", String.valueOf(helpers.getTitle()));
        assertFalse(heartbeat.isChecked());
        assertFalse(upload.isChecked());
        assertFalse(fetch.isChecked());
        assertFalse(scans.isChecked());
        assertFalse(downloads.isChecked());
        assertFalse(accounts.isChecked());
        assertFalse(helpers.isChecked());
        assertTrue("turning the helpers off or on waits for a restart", Settings.STOP_BACKGROUND_HELPERS.rebootApp);
        assertEquals(Arrays.asList(Settings.STOP_HEARTBEAT, Settings.STOP_UPLOAD_ALARM, Settings.STOP_BACKGROUND_FETCH,
                Settings.STOP_GALLERY_SCAN, Settings.STOP_LEAVE_PREFETCH, Settings.ANSWER_ACCOUNT_CHECKS,
                Settings.STOP_BACKGROUND_HELPERS),
                PatchFamily.STOP_HEARTBEAT.switches);
    }
}
