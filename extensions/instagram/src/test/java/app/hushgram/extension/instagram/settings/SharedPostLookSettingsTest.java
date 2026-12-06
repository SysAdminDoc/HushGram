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
        assertEquals(Arrays.toString(keys), keys.length - 1, at);
        assertEquals("iOS look for shared posts", PatchFamily.SHARED_POST_LOOK.patchName);
        assertEquals(Collections.singletonList(Settings.IOS_SHARED_POST_LOOK), PatchFamily.SHARED_POST_LOOK.switches);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.IOS_SHARED_POST_LOOK.key));
    }
    @Test public void onItsOwnTheSwitchStillHasAStoriesSection() throws Exception {
        open(EnumSet.of(PatchFamily.SHARED_POST_LOOK));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.IOS_SHARED_POST_LOOK.key);
        assertNotNull(row);
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertEquals(Arrays.toString(keys(row.getParent())), 1, row.getParent().getPreferenceCount());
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
