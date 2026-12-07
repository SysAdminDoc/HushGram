/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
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
import org.robolectric.shadows.ShadowLooper;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * iOS look for shared posts (#968): the last Stories row, after the story font rows, one flat switch
 * that starts off, is kept in a backup and answers off while paused.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class SharedPostLookSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.IOS_SHARED_POST_LOOK.resetToDefault();
        Settings.IOS_SHARED_POST_SHADOW.resetToDefault();
        Settings.IOS_SHARED_POST_FONT.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.IOS_SHARED_POST_LOOK.resetToDefault();
        Settings.IOS_SHARED_POST_SHADOW.resetToDefault();
        Settings.IOS_SHARED_POST_FONT.resetToDefault();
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
    private static String[] keys(PreferenceGroup group) {
        String[] keys = new String[group.getPreferenceCount()];
        for (int i = 0; i < keys.length; i++) keys[i] = group.getPreference(i).getKey();
        return keys;
    }
    @Test public void theSwitchIsTheLastStoriesRowAfterTheFontsAndStartsOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_UPLOAD_QUALITY, PatchFamily.STORY_FONTS, PatchFamily.SHARED_POST_LOOK));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.IOS_SHARED_POST_LOOK.key);
        assertNotNull(row);
        assertEquals("iOS look for shared posts", row.getTitle().toString());
        assertEquals("A post you share to your story gets a bigger card with a soft shadow and a semibold name, "
                + "the way it looks on an iPhone.", row.getSummary().toString());
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertFalse(row.isChecked());
        assertFalse(Settings.IOS_SHARED_POST_LOOK.get());
        String[] keys = keys(row.getParent());
        int at = Arrays.asList(keys).indexOf(Settings.IOS_SHARED_POST_LOOK.key);
        assertEquals(Arrays.toString(keys), Settings.STORY_EMOJI.key, keys[at - 1]);
        assertEquals(Arrays.toString(keys), Settings.STORY_FONT_STICKERS.key, keys[at - 2]);
        assertEquals(Arrays.toString(keys), HushgramPreferenceFragment.STORY_FONTS_ROW, keys[at - 3]);
        assertEquals(Arrays.toString(keys), Settings.STORY_FONTS.key, keys[at - 4]);
        assertEquals(Arrays.toString(keys), Settings.IOS_SHARED_POST_SHADOW.key, keys[at + 1]);
        assertEquals(Arrays.toString(keys), Settings.IOS_SHARED_POST_FONT.key, keys[at + 2]);
        assertEquals(Arrays.toString(keys), keys.length - 1, at + 2);
        assertEquals("iOS look for shared posts", PatchFamily.SHARED_POST_LOOK.patchName);
        assertEquals(Arrays.asList(Settings.IOS_SHARED_POST_LOOK, Settings.IOS_SHARED_POST_FONT),
                PatchFamily.SHARED_POST_LOOK.switches);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.IOS_SHARED_POST_LOOK.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.IOS_SHARED_POST_SHADOW.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.IOS_SHARED_POST_FONT.key));
    }
    /** Without the story fonts in the build there are no fonts to pick from, so only the slider joins the switch. */
    @Test public void onItsOwnTheSwitchStillHasAStoriesSection() throws Exception {
        open(EnumSet.of(PatchFamily.SHARED_POST_LOOK));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.IOS_SHARED_POST_LOOK.key);
        assertNotNull(row);
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertEquals(Arrays.toString(keys(row.getParent())), 2, row.getParent().getPreferenceCount());
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.IOS_SHARED_POST_SHADOW.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.IOS_SHARED_POST_FONT.key));
    }
    /** Shadow strength (#968) waits for the look, starts at the look's own 100% and saves a pick; the font switch waits too. */
    @Test public void theShadowSliderAndFontSwitchWaitForTheLook() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_FONTS, PatchFamily.SHARED_POST_LOOK));
        Preference found = page.getPreferenceScreen().findPreference(Settings.IOS_SHARED_POST_SHADOW.key);
        assertTrue(String.valueOf(found), found instanceof HushgramPreferenceFragment.SliderRow);
        HushgramPreferenceFragment.SliderRow slider = (HushgramPreferenceFragment.SliderRow) found;
        assertEquals("Shadow strength", String.valueOf(slider.getTitle()));
        assertEquals(100, (int) Settings.IOS_SHARED_POST_SHADOW.defaultValue);
        assertFalse("a change shows on the next sticker", Settings.IOS_SHARED_POST_SHADOW.rebootApp);
        assertEquals(Collections.singletonList(Settings.IOS_SHARED_POST_LOOK), Settings.IOS_SHARED_POST_SHADOW.getParentSettings());
        assertEquals("Turn on iOS look for shared posts to use this slider.", String.valueOf(slider.getSummary()));
        SwitchPreference font = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.IOS_SHARED_POST_FONT.key);
        assertNotNull(font);
        assertEquals("Your font on shared posts", String.valueOf(font.getTitle()));
        assertEquals("The name on a post you share to your story uses the first font in Your story fonts. "
                + "Your phone draws it into the story, so viewers see that font too.", String.valueOf(font.getSummary()));
        assertFalse(font.isChecked());
        assertFalse("waits for the look", font.isEnabled());

        ((SwitchPreference) page.getPreferenceScreen().findPreference(Settings.IOS_SHARED_POST_LOOK.key)).setChecked(true);
        ShadowLooper.idleMainLooper();
        assertEquals("100% (standard)", String.valueOf(slider.getSummary()));
        assertTrue(font.isEnabled());
        slider.choose(250);
        ShadowLooper.idleMainLooper();
        assertEquals(250, (int) Settings.IOS_SHARED_POST_SHADOW.savedValue());
        assertEquals("250%", String.valueOf(slider.getSummary()));
        font.setChecked(true);
        assertTrue(Settings.IOS_SHARED_POST_FONT.get());
    }
    @Test public void flippingTheSwitchSavesIt() throws Exception {
        open(EnumSet.of(PatchFamily.SHARED_POST_LOOK));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.IOS_SHARED_POST_LOOK.key);
        row.setChecked(true);
        assertTrue(Settings.IOS_SHARED_POST_LOOK.get());
        row.setChecked(false);
        assertFalse(Settings.IOS_SHARED_POST_LOOK.get());
    }
    @Test public void aSavedSwitchAnswersOffWhilePaused() throws Exception {
        open(EnumSet.of(PatchFamily.SHARED_POST_LOOK));
        Settings.IOS_SHARED_POST_LOOK.save(true);
        assertTrue(Settings.IOS_SHARED_POST_LOOK.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.IOS_SHARED_POST_LOOK.get());
        assertTrue(Settings.IOS_SHARED_POST_LOOK.savedValue());
    }
    @Test public void missingPatchHasNoSwitch() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_UPLOAD_QUALITY, PatchFamily.STORY_FONTS));
        assertNull(page.getPreferenceScreen().findPreference(Settings.IOS_SHARED_POST_LOOK.key));
    }
}
