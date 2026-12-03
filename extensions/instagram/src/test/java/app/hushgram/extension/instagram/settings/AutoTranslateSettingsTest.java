/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.PreferenceGroup;
import android.preference.Preference;
import android.preference.SwitchPreference;
import android.text.InputFilter;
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
 * Translate comments automatically's rows (#920): the switch under Comments, off to start, and
 * Languages to leave alone right under it, which waits for it, names what it understood and goes
 * in a backup.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class AutoTranslateSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.AUTO_TRANSLATE_COMMENTS.resetToDefault();
        Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.AUTO_TRANSLATE_COMMENTS.resetToDefault();
        Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.resetToDefault();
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
    @Test public void missingPatchHasNoRows() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_TAP_REPLY));
        assertNull(page.getPreferenceScreen().findPreference(Settings.AUTO_TRANSLATE_COMMENTS.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.AUTO_TRANSLATE_COMMENTS.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.key));
    }
    /** Alone in the build, Comments still opens, with the switch off and the list right under it. */
    @Test public void theSwitchStartsOffUnderCommentsWithTheListUnderIt() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_TRANSLATE));
        SwitchPreference translate = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.AUTO_TRANSLATE_COMMENTS.key);
        HushgramPreferenceFragment.WordsRow languages = (HushgramPreferenceFragment.WordsRow)
                page.getPreferenceScreen().findPreference(Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.key);
        assertNotNull(translate);
        assertNotNull(languages);
        assertEquals("Translate comments automatically", translate.getTitle().toString());
        assertEquals("Comments and post captions Instagram offers to translate are translated as they show, "
                + "as if you'd tapped See translation, one a second.", translate.getSummary().toString());
        PreferenceGroup comments = translate.getParent();
        assertEquals("Comments", comments.getTitle().toString());
        assertSame(comments, languages.getParent());
        assertEquals("right under its switch", indexOf(comments, translate) + 1, indexOf(comments, languages));
        assertFalse(translate.isChecked());
        assertFalse(Settings.AUTO_TRANSLATE_COMMENTS.get());
        assertFalse("each comment reads the switch, so no restart prompt", Settings.AUTO_TRANSLATE_COMMENTS.rebootApp);
        assertEquals(Collections.singletonList(Settings.AUTO_TRANSLATE_COMMENTS), PatchFamily.COMMENT_TRANSLATE.switches);
        assertEquals("Translate comments automatically", PatchFamily.COMMENT_TRANSLATE.patchName);

        assertEquals("Languages to leave alone", languages.getTitle().toString());
        assertEquals("Translates every language", languages.getSummary().toString());
        assertFalse("waits for the switch", languages.isEnabled());
        translate.setChecked(true);
        ShadowLooper.idleMainLooper();
        assertTrue(languages.isEnabled());
    }
    /** The list says what it understood, keeps what was typed and holds to the backup's limit. */
    @Test public void theListNamesItsLanguagesAndHoldsToTheFilesLimit() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_TRANSLATE));
        HushgramPreferenceFragment.WordsRow languages = (HushgramPreferenceFragment.WordsRow)
                page.getPreferenceScreen().findPreference(Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.key);
        languages.setText("en, Hindi");
        assertEquals("Leaves English, Hindi alone", languages.getSummary().toString());
        assertEquals("en, Hindi", Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.savedValue());
        languages.setText("es\nKlingonese");
        assertEquals("Leaves Spanish alone. Didn't recognize: Klingonese", languages.getSummary().toString());
        languages.setText(" ");
        assertEquals("Translates every language", languages.getSummary().toString());

        Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.save("fr");
        assertEquals("Leaves French alone", HushgramPreferenceFragment.skipLanguagesRow(controller.get()).getSummary().toString());
        InputFilter[] filters = languages.getEditText().getFilters();
        assertEquals(1, filters.length);
        assertEquals(ConfigurationBackup.MAX_WORDS_TEXT, ((InputFilter.LengthFilter) filters[0]).getMax());
    }
    /** Both go in a backup, and the list comes back from one as typed, line breaks and all. */
    @Test public void bothGoInABackup() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.COMMENT_TRANSLATE);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.AUTO_TRANSLATE_COMMENTS.key));
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.key));
        assertEquals("es\nHindi, fr", ConfigurationBackup.accepted(Settings.AUTO_TRANSLATE_SKIP_LANGUAGES, "string", "es\nHindi, fr"));
        assertEquals("", ConfigurationBackup.accepted(Settings.AUTO_TRANSLATE_SKIP_LANGUAGES, "string", ""));
        assertNull("a tab is no list", ConfigurationBackup.accepted(Settings.AUTO_TRANSLATE_SKIP_LANGUAGES, "string", "es\tfr"));
        StringBuilder longest = new StringBuilder();
        while (longest.length() < ConfigurationBackup.MAX_WORDS_TEXT) longest.append('a');
        assertNotNull(ConfigurationBackup.accepted(Settings.AUTO_TRANSLATE_SKIP_LANGUAGES, "string", longest.toString()));
        assertNull(ConfigurationBackup.accepted(Settings.AUTO_TRANSLATE_SKIP_LANGUAGES, "string", longest + "a"));
    }
    /** The search finds the list by its patch's name, which its own title and summary don't hold. */
    @Test public void theSearchFindsTheListByItsPatch() throws Exception {
        open(EnumSet.of(PatchFamily.COMMENT_TRANSLATE, PatchFamily.COMMENT_TAP_REPLY));
        ShadowLooper.idleMainLooper();
        page.searchSettings("automatically");
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.AUTO_TRANSLATE_COMMENTS.key));
        assertNotNull(page.getPreferenceScreen().findPreference(Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.key));
        assertNull(page.getPreferenceScreen().findPreference(Settings.COMMENT_TAP_NO_REPLY.key));
    }
    /** Paused, the switch answers off like every other one. */
    @Test public void pausedReadsOff() {
        Settings.AUTO_TRANSLATE_COMMENTS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Settings.AUTO_TRANSLATE_COMMENTS.get());
    }
    private static int indexOf(PreferenceGroup group, Preference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) if (group.getPreference(i) == row) return i;
        return -1;
    }
}
