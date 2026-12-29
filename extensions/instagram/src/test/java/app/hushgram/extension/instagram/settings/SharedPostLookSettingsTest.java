/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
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
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import app.hushgram.extension.instagram.misc.FontsForTests;
import app.hushgram.extension.instagram.stories.SharedPostLook;
import app.hushgram.extension.instagram.stories.StoryFonts;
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
    private static final Uri DOCUMENT = Uri.parse("content://test-documents/shared-post-font.otf");
    private static final byte[] FONT = {0, 1, 0, 0, 0, 12, 0, (byte) 128};
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.IOS_SHARED_POST_LOOK.resetToDefault();
        Settings.IOS_SHARED_POST_SHADOW.resetToDefault();
        Settings.IOS_SHARED_POST_NAME_SIZE.resetToDefault();
        Settings.IOS_SHARED_POST_FONT.resetToDefault();
        Settings.HIDE_SHARED_POST_AVATAR.resetToDefault();
        PatchFamily.sharedPostAvatarForTests = null;
        resetFontFiles();
        FontsForTests.reset();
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
        Settings.IOS_SHARED_POST_NAME_SIZE.resetToDefault();
        Settings.IOS_SHARED_POST_FONT.resetToDefault();
        Settings.HIDE_SHARED_POST_AVATAR.resetToDefault();
        PatchFamily.sharedPostAvatarForTests = null;
        resetFontFiles();
        FontsForTests.reset();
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
        assertEquals(Arrays.toString(keys), Settings.IOS_SHARED_POST_NAME_SIZE.key, keys[at + 2]);
        assertEquals(Arrays.toString(keys), Settings.IOS_SHARED_POST_FONT.key, keys[at + 3]);
        assertEquals(Arrays.toString(keys), Settings.HIDE_SHARED_POST_AVATAR.key, keys[at + 4]);
        assertEquals(Arrays.toString(keys), keys.length - 1, at + 4);
        assertEquals("iOS look for shared posts", PatchFamily.SHARED_POST_LOOK.patchName);
        assertEquals(Arrays.asList(Settings.IOS_SHARED_POST_LOOK, Settings.IOS_SHARED_POST_FONT,
                        Settings.HIDE_SHARED_POST_AVATAR),
                PatchFamily.SHARED_POST_LOOK.switches);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.IOS_SHARED_POST_LOOK.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.IOS_SHARED_POST_SHADOW.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.IOS_SHARED_POST_NAME_SIZE.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.IOS_SHARED_POST_FONT.key));
    }
    /** Without the story fonts in the build there are no fonts to pick from, so only the sliders join the switch. */
    @Test public void onItsOwnTheSwitchStillHasAStoriesSection() throws Exception {
        open(EnumSet.of(PatchFamily.SHARED_POST_LOOK));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.IOS_SHARED_POST_LOOK.key);
        assertNotNull(row);
        assertEquals("Stories", ((PreferenceGroup) row.getParent()).getTitle().toString());
        assertEquals(Arrays.toString(keys(row.getParent())), 4, row.getParent().getPreferenceCount());
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.IOS_SHARED_POST_NAME_SIZE.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.HIDE_SHARED_POST_AVATAR.key));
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
        assertEquals("The name on a post you share to your story uses a font file you pick. Turning it on asks for "
                + "the file. Your phone draws it into the story, so viewers see that font too.", String.valueOf(font.getSummary()));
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
    /** Name size (#1284) waits for the look under the shadow slider, starts at the iOS size's 100% and saves a pick. */
    @Test public void theNameSizeSliderWaitsForTheLook() throws Exception {
        open(EnumSet.of(PatchFamily.SHARED_POST_LOOK));
        Preference found = page.getPreferenceScreen().findPreference(Settings.IOS_SHARED_POST_NAME_SIZE.key);
        assertTrue(String.valueOf(found), found instanceof HushgramPreferenceFragment.SliderRow);
        HushgramPreferenceFragment.SliderRow slider = (HushgramPreferenceFragment.SliderRow) found;
        assertEquals("Name size", String.valueOf(slider.getTitle()));
        assertEquals(100, (int) Settings.IOS_SHARED_POST_NAME_SIZE.defaultValue);
        assertFalse("a change shows on the next sticker", Settings.IOS_SHARED_POST_NAME_SIZE.rebootApp);
        assertEquals(Collections.singletonList(Settings.IOS_SHARED_POST_LOOK), Settings.IOS_SHARED_POST_NAME_SIZE.getParentSettings());
        assertEquals("Turn on iOS look for shared posts to use this slider.", String.valueOf(slider.getSummary()));

        ((SwitchPreference) page.getPreferenceScreen().findPreference(Settings.IOS_SHARED_POST_LOOK.key)).setChecked(true);
        ShadowLooper.idleMainLooper();
        assertEquals("100% (standard)", String.valueOf(slider.getSummary()));
        slider.choose(60);
        ShadowLooper.idleMainLooper();
        assertEquals(60, (int) Settings.IOS_SHARED_POST_NAME_SIZE.savedValue());
        assertEquals("60%", String.valueOf(slider.getSummary()));
    }
    /**
     * Your font on shared posts asks for a font file of its own and shows on only once one loads (#968).
     * Your story fonts keep their own list: the file isn't added to it.
     */
    @Test public void theFontSwitchAsksForAFileOfItsOwnFirst() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_FONTS, PatchFamily.SHARED_POST_LOOK));
        Settings.IOS_SHARED_POST_LOOK.save(true);
        SwitchPreference font = (SwitchPreference) page.findPreference(Settings.IOS_SHARED_POST_FONT.key);
        assertNotNull(font);
        assertFalse("turning it on waits for a file", font.getOnPreferenceChangeListener().onPreferenceChange(font, true));
        assertFalse(Settings.IOS_SHARED_POST_FONT.get());
        ShadowActivity.IntentForResult picked = Shadows.shadowOf(controller.get()).getNextStartedActivityForResult();
        assertNotNull(picked);
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, picked.intent.getAction());

        FontsForTests.loadEveryFile(Typeface.SERIF);
        Shadows.shadowOf(controller.get().getContentResolver()).registerInputStream(DOCUMENT, new ByteArrayInputStream(FONT));
        Shadows.shadowOf(controller.get()).receiveResult(picked.intent, Activity.RESULT_OK, new Intent().setData(DOCUMENT));
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        assertTrue(Settings.IOS_SHARED_POST_FONT.savedValue());
        assertTrue(font.isChecked());
        assertArrayEquals(FONT, Files.readAllBytes(sharedPostFont().toPath()));
        assertEquals("Font saved for shared posts.", ShadowToast.getTextOfLatestToast());
        File[] stories = storyFonts().listFiles((parent, name) -> !name.endsWith(".tmp"));
        assertTrue("Your story fonts are left alone", stories == null || stories.length == 0);
        assertTrue("turning it off needs nothing", font.getOnPreferenceChangeListener().onPreferenceChange(font, false));
    }
    /** A file that isn't a font leaves the switch off and says so. */
    @Test public void aFileThatIsNotAFontLeavesTheFontSwitchOff() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_FONTS, PatchFamily.SHARED_POST_LOOK));
        Settings.IOS_SHARED_POST_LOOK.save(true);
        SwitchPreference font = (SwitchPreference) page.findPreference(Settings.IOS_SHARED_POST_FONT.key);
        assertFalse(font.getOnPreferenceChangeListener().onPreferenceChange(font, true));
        ShadowActivity.IntentForResult picked = Shadows.shadowOf(controller.get()).getNextStartedActivityForResult();
        Shadows.shadowOf(controller.get().getContentResolver()).registerInputStream(DOCUMENT,
                new ByteArrayInputStream(new byte[]{'n', 'o', 't', ' ', 'a', ' ', 'f', 'o', 'n', 't'}));
        Shadows.shadowOf(controller.get()).receiveResult(picked.intent, Activity.RESULT_OK, new Intent().setData(DOCUMENT));
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        assertFalse(Settings.IOS_SHARED_POST_FONT.savedValue());
        assertFalse(sharedPostFont().exists());
        assertEquals("That file isn't a usable font. Yours didn't change.", ShadowToast.getTextOfLatestToast());
    }
    /**
     * Hide the picture on shared posts (#1064) sits last, starts off, is kept in a backup and doesn't wait
     * for the iOS look, since it changes Instagram's own card too.
     */
    @Test public void thePictureSwitchSitsLastStartsOffAndStandsAlone() throws Exception {
        open(EnumSet.of(PatchFamily.STORY_FONTS, PatchFamily.SHARED_POST_LOOK));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.HIDE_SHARED_POST_AVATAR.key);
        assertNotNull(row);
        assertEquals("Hide the picture on shared posts", String.valueOf(row.getTitle()));
        assertEquals("A post you share to your story leaves out the profile picture beside the name on its card. "
                + "The name stays where it was.", String.valueOf(row.getSummary()));
        assertFalse(row.isChecked());
        assertFalse(Settings.HIDE_SHARED_POST_AVATAR.get());
        assertTrue("no need for the look", row.isEnabled());
        assertTrue(Settings.HIDE_SHARED_POST_AVATAR.getParentSettings().isEmpty());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDE_SHARED_POST_AVATAR.key));
        row.setChecked(true);
        assertTrue(Settings.HIDE_SHARED_POST_AVATAR.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("off while paused", Settings.HIDE_SHARED_POST_AVATAR.get());
    }
    /** A build whose sticker draws its picture another way has no switch for it, and the report says why. */
    @Test public void aBuildWithoutThePictureDrawsHasNoPictureSwitchAndSaysSo() throws Exception {
        PatchFamily.sharedPostAvatarForTests = false;
        open(EnumSet.of(PatchFamily.STORY_FONTS, PatchFamily.SHARED_POST_LOOK));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.IOS_SHARED_POST_LOOK.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.HIDE_SHARED_POST_AVATAR.key));
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.SHARED_POST_LOOK), false);
        assertTrue(report.toString(), report.contains(
                "  Hide the picture on shared posts: not in this build (the sticker's picture didn't match)"));

        PatchFamily.sharedPostAvatarForTests = null;
        for (String line : PatchFamily.reportLines(EnumSet.of(PatchFamily.SHARED_POST_LOOK), false)) {
            assertFalse(line, line.contains("not in this build ("));
        }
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
    private static File sharedPostFont() {
        return ReflectionHelpers.callStaticMethod(SharedPostLook.class, "kept",
                ClassParameter.from(Context.class, RuntimeEnvironment.getApplication()));
    }
    private static File storyFonts() {
        return ReflectionHelpers.callStaticMethod(StoryFonts.class, "directory",
                ClassParameter.from(Context.class, RuntimeEnvironment.getApplication()));
    }
    private static void resetFontFiles() {
        File[] picked = sharedPostFont().getParentFile().listFiles();
        if (picked != null) for (File file : picked) if (file.isFile()) file.delete();
        ReflectionHelpers.callStaticMethod(SharedPostLook.class, "resetForTests");
        File[] stories = storyFonts().listFiles();
        if (stories != null) for (File file : stories) if (file.isFile()) file.delete();
        ReflectionHelpers.callStaticMethod(StoryFonts.class, "resetForTests");
    }
}
