/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceGroup;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.EnumSet;

import app.hushgram.extension.shared.SettingsContextRule;

/**
 * Hide my views from (#1217): a username list at the end of View stories anonymously's rows, there only
 * with Download any story's reads in the build too, empty to start, enabled with the switch off, and in
 * settings files with the same checks as the other username lists.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@SuppressWarnings("deprecation")
public class StoryViewsHiddenSettingsTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After public void restore() {
        PatchFamily.inBuildForTests = null;
        Settings.STORY_VIEWS_HIDDEN_FROM.resetToDefault();
    }

    @Test public void theListSitsUnderGrayOutWorksWithTheSwitchOffAndIsBackedUp() throws Exception {
        assertEquals("", Settings.STORY_VIEWS_HIDDEN_FROM.get());
        assertTrue(Settings.STORY_VIEWS_HIDDEN_FROM.includeWithImportExport);
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.STORY_SEEN, PatchFamily.STORY_DOWNLOAD);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.STORY_VIEWS_HIDDEN_FROM.key));
        assertTrue(ConfigurationBackup.textAllowed(Settings.STORY_VIEWS_HIDDEN_FROM, "ann" + (char) 10 + "bo"));
        assertFalse(ConfigurationBackup.textAllowed(Settings.STORY_VIEWS_HIDDEN_FROM, "ann" + (char) 7));
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
            Preference gray = page.findPreference(Settings.GRAY_OUT_WATCHED_STORIES.key);
            HushgramPreferenceFragment.AccountsRow list =
                    (HushgramPreferenceFragment.AccountsRow) page.findPreference(Settings.STORY_VIEWS_HIDDEN_FROM.key);
            assertEquals("Hide my views from", String.valueOf(list.getTitle()));
            assertEquals("Usernames, one on each line. Their stories won't show you on the viewer list, even with View "
                    + "stories anonymously off. A leading @ and capital letters don't matter.",
                    String.valueOf(list.getDialogMessage()));
            assertEquals("No one yet", String.valueOf(list.getSummary()));
            PreferenceGroup section = StoryTimeSettingsTest.sectionOf(page.getPreferenceScreen(), list);
            int at = -1;
            for (int row = 0; row < section.getPreferenceCount(); row++) {
                if (section.getPreference(row) == gray) at = row;
            }
            assertTrue("right under Gray out stories you've watched", at >= 0 && section.getPreference(at + 1) == list);
            assertFalse(Settings.VIEW_STORIES_ANONYMOUSLY.get());
            assertTrue("it works with View stories anonymously off", list.isEnabled());
            list.setText("@Ann" + (char) 10 + "bo" + (char) 10 + "ann");
            assertEquals("2 accounts", String.valueOf(list.getSummary()));
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.STORY_SEEN);
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.STORY_VIEWS_HIDDEN_FROM.key));
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
            assertNull("no username reads, no list", page.findPreference(Settings.STORY_VIEWS_HIDDEN_FROM.key));
        }
    }
}
