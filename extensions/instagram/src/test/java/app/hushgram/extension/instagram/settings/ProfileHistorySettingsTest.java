/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.preference.Preference;
import android.preference.SwitchPreference;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

import app.hushgram.extension.instagram.download.ProfileHistory;
import app.hushgram.extension.instagram.download.ProfileHistory.Field;
import app.hushgram.extension.instagram.download.ProfileHistoryRows;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;

/**
 * Keep profile history (#590, #611): a switch, the list of changes and Clear profile history, in the
 * Profiles category with the profile picture patch in the build. The switch starts off and goes in a
 * settings file, the list never does. Its page searches the changes and opens the profile tapped.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@SuppressWarnings("deprecation")
public class ProfileHistorySettingsTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After public void restore() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.PROFILE_HISTORY.resetToDefault();
        ProfileHistory.clear(RuntimeEnvironment.getApplication());
        ProfileHistoryRows.forget();
        ProfileHistoryPage.forgetPictures();
    }

    @Test public void theSwitchStartsOffBelongsToTheProfilePicturePatchAndIsBackedUp() {
        assertFalse(Settings.PROFILE_HISTORY.get());
        assertTrue(PatchFamily.PROFILE_PICTURE.switches.contains(Settings.PROFILE_HISTORY));
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.PROFILE_PICTURE);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.PROFILE_HISTORY.key));
    }

    @Test public void theRowsAreInProfilesWithTheProfilePicturePatchAndGoneWithoutIt() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.PROFILE_PICTURE);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
            Preference toggle = page.findPreference(Settings.PROFILE_HISTORY.key);
            assertTrue(toggle instanceof SwitchPreference);
            assertEquals("Keep profile history", String.valueOf(toggle.getTitle()));
            assertFalse(((SwitchPreference) toggle).isChecked());
            Preference list = page.findPreference(HushgramPreferenceFragment.PROFILE_HISTORY_ROW);
            assertNotNull(list);
            assertEquals("Profile changes", String.valueOf(list.getTitle()));
            assertTrue("it opens the page", list.isSelectable());
            Preference clear = page.findPreference(HushgramPreferenceFragment.CLEAR_PROFILE_HISTORY);
            assertNotNull(clear);
            assertEquals("Clear profile history", String.valueOf(clear.getTitle()));
            assertTrue(((HushgramPreferenceFragment.Row) clear).actsOnTap());
            for (Preference row : Arrays.asList(toggle, list, clear)) {
                assertEquals(String.valueOf(row.getTitle()), "Profiles",
                        String.valueOf(StoryTimeSettingsTest.sectionOf(page.getPreferenceScreen(), row).getTitle()));
            }
        }
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.VOICE_MESSAGE);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
            assertNull(page.findPreference(Settings.PROFILE_HISTORY.key));
            assertNull(page.findPreference(HushgramPreferenceFragment.PROFILE_HISTORY_ROW));
            assertNull(page.findPreference(HushgramPreferenceFragment.CLEAR_PROFILE_HISTORY));
        }
    }

    /** #715: Save changed pictures sits right under Keep profile history, starts off and waits for it. */
    @Test public void theGallerySwitchSitsUnderKeepProfileHistoryAndWaitsForIt() throws Exception {
        assertFalse(Settings.PROFILE_HISTORY_SAVE_PICTURES.get());
        assertTrue(PatchFamily.PROFILE_PICTURE.switches.contains(Settings.PROFILE_HISTORY_SAVE_PICTURES));
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.PROFILE_PICTURE);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.PROFILE_HISTORY_SAVE_PICTURES.key));
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
            SwitchPreference keep = (SwitchPreference) page.findPreference(Settings.PROFILE_HISTORY.key);
            Preference save = page.findPreference(Settings.PROFILE_HISTORY_SAVE_PICTURES.key);
            assertTrue(save instanceof SwitchPreference);
            assertEquals("Save changed pictures to the gallery", String.valueOf(save.getTitle()));
            assertEquals("When a profile you open has a new picture, puts the old picture and the new one in your "
                    + "gallery, each once. Needs Keep profile history.", String.valueOf(save.getSummary()));
            assertFalse(((SwitchPreference) save).isChecked());
            android.preference.PreferenceGroup profiles = StoryTimeSettingsTest.sectionOf(page.getPreferenceScreen(), save);
            assertEquals("Profiles", String.valueOf(profiles.getTitle()));
            int at = -1;
            for (int row = 0; row < profiles.getPreferenceCount(); row++) {
                if (profiles.getPreference(row) == keep) at = row;
            }
            assertTrue("right under Keep profile history", at >= 0 && profiles.getPreference(at + 1) == save);
            assertFalse("it waits for Keep profile history", save.isEnabled());
            keep.setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(save.isEnabled());
        } finally {
            Settings.PROFILE_HISTORY_SAVE_PICTURES.resetToDefault();
        }
    }

    /**
     * #966: Only these profiles sits under Save changed pictures, says every profile while it's
     * empty, counts the accounts once it isn't, waits for Keep profile history and goes in a
     * settings file, with the same checks as the other username lists.
     */
    @Test public void theUsernameListSitsUnderTheGallerySwitchWaitsForKeepAndIsBackedUp() throws Exception {
        assertEquals("", Settings.PROFILE_HISTORY_ACCOUNTS.get());
        assertTrue(Settings.PROFILE_HISTORY_ACCOUNTS.includeWithImportExport);
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.PROFILE_PICTURE);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.PROFILE_HISTORY_ACCOUNTS.key));
        assertTrue(ConfigurationBackup.textAllowed(Settings.PROFILE_HISTORY_ACCOUNTS, "ann" + (char) 10 + "bo"));
        assertFalse(ConfigurationBackup.textAllowed(Settings.PROFILE_HISTORY_ACCOUNTS, "ann" + (char) 7));
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
            SwitchPreference keep = (SwitchPreference) page.findPreference(Settings.PROFILE_HISTORY.key);
            Preference save = page.findPreference(Settings.PROFILE_HISTORY_SAVE_PICTURES.key);
            Preference found = page.findPreference(Settings.PROFILE_HISTORY_ACCOUNTS.key);
            assertTrue(found instanceof HushgramPreferenceFragment.AccountsRow);
            HushgramPreferenceFragment.AccountsRow list = (HushgramPreferenceFragment.AccountsRow) found;
            assertEquals("Only these profiles", String.valueOf(list.getTitle()));
            assertEquals("Usernames, one on each line. Leave it empty to keep every profile you open. A leading @ "
                    + "and capital letters don't matter.", String.valueOf(list.getDialogMessage()));
            assertEquals("Every profile you open", String.valueOf(list.getSummary()));
            android.preference.PreferenceGroup profiles = StoryTimeSettingsTest.sectionOf(page.getPreferenceScreen(), list);
            assertEquals("Profiles", String.valueOf(profiles.getTitle()));
            int at = -1;
            for (int row = 0; row < profiles.getPreferenceCount(); row++) {
                if (profiles.getPreference(row) == save) at = row;
            }
            assertTrue("right under Save changed pictures", at >= 0 && profiles.getPreference(at + 1) == list);
            assertFalse("it waits for Keep profile history", list.isEnabled());
            keep.setChecked(true);
            ShadowLooper.idleMainLooper();
            assertTrue(list.isEnabled());
            list.setText("@Ann" + (char) 10 + "bo" + (char) 10 + (char) 10 + "ann");
            assertEquals("2 accounts", String.valueOf(list.getSummary()));
            list.setText(" ");
            assertEquals("Every profile you open", String.valueOf(list.getSummary()));
        } finally {
            Settings.PROFILE_HISTORY_ACCOUNTS.resetToDefault();
        }
    }

    @Test public void theRowReadsTheNewestChangesFirstAndNothingWhenEmpty() {
        long now = 10_000_000L;
        assertEquals("Nothing here yet. With Keep profile history on, the old usernames, bios and pictures "
                        + "of profiles you open show up here.",
                HushgramPreferenceFragment.profileHistorySummary(Collections.emptyList(), now));
        Context context = RuntimeEnvironment.getApplication();
        ProfileHistoryRows.visit(context, "1", "ann", null, "", now - 9 * 60_000L);
        ProfileHistoryRows.visit(context, "1", "ann.new", null, "", now - 4 * 60_000L);
        ProfileHistoryRows.visit(context, "2", "bo", "old bio", "", now - 9 * 60_000L);
        ProfileHistoryRows.visit(context, "2", "bo", "new bio", "", now - 3 * 60_000L);
        ProfileHistoryRows.visit(context, "3", "cy", null, "", now - 9 * 60_000L);
        ProfileHistoryRows.visit(context, "3", "cy2", null, "", now - 2 * 60_000L);
        ProfileHistoryRows.visit(context, "4", "dee", null, "", now - 9 * 60_000L);
        ProfileHistoryRows.visit(context, "4", "dee2", null, "", now - 60_000L);
        String[] lines = HushgramPreferenceFragment.profileHistorySummary(ProfileHistory.past(context), now).split("\n");
        assertEquals("the newest three, then how many in all", 4, lines.length);
        assertTrue(lines[0], lines[0].startsWith("@dee2: Was @dee, "));
        assertTrue(lines[1], lines[1].startsWith("@cy2: Was @cy, "));
        assertTrue(lines[2], lines[2].startsWith("@bo: Old bio, "));
        assertEquals("Tap to see all 4, or search them.", lines[3]);
    }

    /** #611's page: a search box over every change, and a tap opens the profile by the username it has now. */
    @Test public void thePageSearchesAndOpensTheProfileTapped() throws Exception {
        long now = System.currentTimeMillis();
        Context context = RuntimeEnvironment.getApplication();
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.PROFILE_PICTURE);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment settings = DownloadSettingsTest.pageIn(controller);
            Preference row = settings.findPreference(HushgramPreferenceFragment.PROFILE_HISTORY_ROW);
            ProfileHistoryPage none = ProfileHistoryPage.open(controller.get(), row);
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            assertTrue(String.valueOf(none.empty.getText()), String.valueOf(none.empty.getText()).startsWith("Nothing here yet."));
            assertNotNull("an empty page shows a mark over its words", none.empty.getCompoundDrawablesRelative()[1]);
            none.dialog.dismiss();

            ProfileHistoryRows.visit(context, "1", "amy", "loves cats", "", now - 5_000L);
            ProfileHistoryRows.visit(context, "1", "amy", "loves dogs", "", now - 4_000L);
            ProfileHistoryRows.visit(context, "2", "zed", null, "", now - 3_000L);
            ProfileHistoryRows.visit(context, "2", "zed.real", null, "", now - 2_000L);
            ProfileHistoryPage page = ProfileHistoryPage.open(controller.get(), row);
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            assertTrue(page.dialog.isShowing());
            assertEquals("the keyboard pushes the list up rather than covering it",
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
                    page.dialog.getWindow().getAttributes().softInputMode & android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST);
            // Dim keeps the density of whichever test loaded it first, so this reads Dim too.
            assertEquals("where the settings search sits, 16dp in", app.hushgram.extension.shared.ui.Dim.dp(16),
                    ((android.view.ViewGroup.MarginLayoutParams) page.search.getLayoutParams()).getMarginStart());
            assertEquals(2, page.list.getAdapter().getCount());
            assertEquals("the newest change first", "zed.real", ((ProfileHistory.Past) page.list.getAdapter().getItem(0)).username);

            android.widget.LinearLayout shown = (android.widget.LinearLayout) page.list.getAdapter().getView(1, null, page.list);
            android.widget.LinearLayout words = (android.widget.LinearLayout) shown.getChildAt(1);
            assertEquals("@amy", String.valueOf(((android.widget.TextView) words.getChildAt(0)).getText()));
            String what = String.valueOf(((android.widget.TextView) words.getChildAt(1)).getText());
            assertTrue(what, what.startsWith("Old bio, ") && what.endsWith("\nloves cats"));

            page.search.setText("@AMY");
            assertEquals("a search goes by the username, in any case, with or without the at", 1, page.list.getAdapter().getCount());
            page.search.setText("zed");
            assertEquals("the old username matches too", 1, page.list.getAdapter().getCount());
            page.search.setText("cats");
            assertEquals("and the old bio's words", 1, page.list.getAdapter().getCount());
            page.search.setText("nobody");
            assertEquals(0, page.list.getAdapter().getCount());
            assertEquals("Nothing matches.", String.valueOf(page.empty.getText()));
            assertNotNull(page.empty.getCompoundDrawablesRelative()[1]);
            page.search.setText("");

            android.app.FragmentManager fragments = controller.get().getFragmentManager();
            new android.app.DialogFragment().show(fragments, SettingsEntry.DIALOG_TAG);
            fragments.executePendingTransactions();
            page.list.performItemClick(null, 0, 0);
            android.content.Intent opened = org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedActivity();
            assertEquals("the username it has now, since the old one may be someone else's",
                    "https://www.instagram.com/zed.real/", String.valueOf(opened.getData()));
            assertEquals("its own package, so a copy next to Instagram opens itself", context.getPackageName(), opened.getPackage());
            assertFalse(page.dialog.isShowing());
            fragments.executePendingTransactions();
            assertNull("the settings make way for the profile", fragments.findFragmentByTag(SettingsEntry.DIALOG_TAG));
        }
    }

    /**
     * The list binds its rows as it lays out, so a row can have two views loading at once. They
     * share one fetch, and both show the picture it brought.
     */
    @Test public void twoViewsOfARowShareOneFetch() throws Exception {
        long now = System.currentTimeMillis();
        Context context = RuntimeEnvironment.getApplication();
        String old = "https://cdn.example/v/one_n.jpg";
        // No copy kept on the visits, so the page fetches the old picture.
        Runnable none = ProfileHistoryRows.fetchAnswering(null);
        try {
            ProfileHistoryRows.visit(context, "1", "amy", null, old, now - 3_000L);
            ProfileHistoryRows.visit(context, "1", "amy", null, "https://cdn.example/v/two_n.jpg", now - 2_000L);
        } finally {
            none.run();
        }
        android.graphics.Bitmap cover = android.graphics.Bitmap.createBitmap(32, 32, android.graphics.Bitmap.Config.ARGB_8888);
        List<String> asked = Collections.synchronizedList(new ArrayList<>());
        Runnable restore = ProfileHistoryRows.slowFetchAnswering(cover, asked, 500L);
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.PROFILE_PICTURE);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment settings = DownloadSettingsTest.pageIn(controller);
            Preference row = settings.findPreference(HushgramPreferenceFragment.PROFILE_HISTORY_ROW);
            ProfileHistoryPage page = ProfileHistoryPage.open(controller.get(), row);
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            int at = -1;
            for (int i = 0; i < page.list.getAdapter().getCount() && at < 0; i++) {
                if (((ProfileHistory.Past) page.list.getAdapter().getItem(i)).entry.field == Field.PICTURE) at = i;
            }
            assertTrue("the old picture's row", at >= 0);
            android.widget.LinearLayout first = (android.widget.LinearLayout) page.list.getAdapter().getView(at, null, page.list);
            android.widget.LinearLayout second = (android.widget.LinearLayout) page.list.getAdapter().getView(at, null, page.list);
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            assertEquals("one fetch for the row: " + asked, 1, Collections.frequency(new ArrayList<>(asked), old));
            android.graphics.Bitmap shown = null;
            for (android.widget.LinearLayout view : Arrays.asList(first, second)) {
                android.graphics.drawable.Drawable drawn = ((android.widget.ImageView) view.getChildAt(0)).getDrawable();
                assertTrue(String.valueOf(drawn), drawn instanceof android.graphics.drawable.BitmapDrawable);
                android.graphics.Bitmap bitmap = ((android.graphics.drawable.BitmapDrawable) drawn).getBitmap();
                if (shown == null) shown = bitmap;
                assertSame("both views show the one load's picture", shown, bitmap);
            }
        } finally {
            restore.run();
        }
    }

    /** A picture's row shows the copy kept of it, read off the main thread, and the other rows a person. */
    @Test public void aPictureRowShowsTheCopyKeptOfIt() throws Exception {
        long now = System.currentTimeMillis();
        Context context = RuntimeEnvironment.getApplication();
        Runnable restore = ProfileHistoryRows.fetchAnswering(
                android.graphics.Bitmap.createBitmap(32, 32, android.graphics.Bitmap.Config.ARGB_8888));
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.PROFILE_PICTURE);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            ProfileHistoryRows.visit(context, "1", "amy", null, "https://cdn.example/v/one_n.jpg", now - 3_000L);
            ProfileHistoryRows.visit(context, "1", "amy", null, "https://cdn.example/v/two_n.jpg", now - 2_000L);
            ProfileHistoryRows.visit(context, "2", "zed", null, "", now - 5_000L);
            ProfileHistoryRows.visit(context, "2", "zed2", null, "", now - 1_000L);
            HushgramPreferenceFragment settings = DownloadSettingsTest.pageIn(controller);
            Preference row = settings.findPreference(HushgramPreferenceFragment.PROFILE_HISTORY_ROW);
            ProfileHistoryPage page = ProfileHistoryPage.open(controller.get(), row);
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            android.widget.LinearLayout username = (android.widget.LinearLayout) page.list.getAdapter().getView(0, null, page.list);
            android.widget.LinearLayout picture = (android.widget.LinearLayout) page.list.getAdapter().getView(1, null, page.list);
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            assertEquals(Field.PICTURE, ((ProfileHistory.Past) page.list.getAdapter().getItem(1)).entry.field);
            // The copy fills its circle edge to edge. The person drawn for a username sits padded inside it.
            android.widget.ImageView kept = (android.widget.ImageView) picture.getChildAt(0);
            android.widget.ImageView person = (android.widget.ImageView) username.getChildAt(0);
            assertEquals(android.widget.ImageView.ScaleType.CENTER_CROP, kept.getScaleType());
            assertEquals(0, kept.getPaddingLeft());
            assertEquals(android.widget.ImageView.ScaleType.FIT_CENTER, person.getScaleType());
            assertTrue(person.getPaddingLeft() > 0);
            assertEquals(ProfileHistoryPage.PICTURE_DP * context.getResources().getDisplayMetrics().density,
                    picture.getChildAt(0).getLayoutParams().width, 1f);

            // #611: tapping the old picture's circle opens it full screen. A username's person isn't a button.
            assertTrue(kept.isClickable());
            assertEquals("View picture", String.valueOf(kept.getContentDescription()));
            assertFalse(person.isClickable());
            assertEquals(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO, person.getImportantForAccessibility());
            kept.performClick();
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            android.app.Dialog viewer = org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertTrue("the picture opened over the page", viewer != page.dialog && viewer.isShowing());
            viewer.dismiss();
            page.dialog.dismiss();
        } finally {
            restore.run();
        }
    }

    /** #611: each change says the dates its old value was seen between, or the one date. */
    @Test public void aChangeSaysTheDatesItsOldValueWasSeen() {
        Context context = RuntimeEnvironment.getApplication();
        // Noon UTC, the same date in every US time zone.
        long january5 = 1_767_614_400_000L, march9 = 1_773_057_600_000L;
        ProfileHistoryRows.visit(context, "1", "amy", "first", "", january5);
        ProfileHistoryRows.visit(context, "1", "amy", "second", "", march9);
        ProfileHistoryRows.visit(context, "2", "zed", null, "", january5);
        ProfileHistoryRows.visit(context, "2", "zed2", null, "", january5 + 60_000L);
        List<ProfileHistory.Past> past = ProfileHistory.past(context);
        assertEquals(2, past.size());
        // The dates fill most of each row, so they're named apart from the "Seen from %1$s to %2$s" text around them.
        String jan5 = "Jan 5, 2026", mar9 = "Mar 9, 2026";
        assertEquals("Seen from " + jan5 + " to " + mar9, ProfileHistoryPage.Rows.dates(context, past.get(0)));
        assertEquals("Seen on " + jan5, ProfileHistoryPage.Rows.dates(context, past.get(1)));
    }

    /** A long press copies the old username or the old bio, and views or saves an old picture (#611). */
    @Test public void aLongPressCopiesTheOldUsernameOrBio() throws Exception {
        long now = System.currentTimeMillis();
        Context context = RuntimeEnvironment.getApplication();
        Runnable restore = ProfileHistoryRows.fetchAnswering(null);
        try {
            ProfileHistoryRows.visit(context, "1", "amy", "first bio", "https://cdn.example/a_n.jpg", now - 3_000L);
            ProfileHistoryRows.visit(context, "1", "amy.b", "second bio", "https://cdn.example/b_n.jpg", now - 2_000L);
        } finally {
            restore.run();
        }
        List<ProfileHistory.Past> past = ProfileHistory.past(context);
        assertEquals(3, past.size());
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.PROFILE_PICTURE);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            List<String> offered = new ArrayList<>();
            for (ProfileHistory.Past change : past) {
                android.view.Menu menu = new android.widget.PopupMenu(context, new android.view.View(context)).getMenu();
                ProfileHistoryPage.fill(menu, change);
                List<String> titles = new ArrayList<>();
                for (int at = 0; at < menu.size(); at++) titles.add(String.valueOf(menu.getItem(at).getTitle()));
                offered.add(change.entry.field + "=" + String.join("|", titles));
            }
            Collections.sort(offered);
            assertEquals(Arrays.asList("BIO=Copy bio", "PICTURE=View picture|Save picture", "USERNAME=Copy username"), offered);

            HushgramPreferenceFragment settings = DownloadSettingsTest.pageIn(controller);
            ProfileHistoryPage page = ProfileHistoryPage.open(controller.get(),
                    settings.findPreference(HushgramPreferenceFragment.PROFILE_HISTORY_ROW));
            ProfileHistory.Past username = null;
            for (ProfileHistory.Past change : past) if (change.entry.field == Field.USERNAME) username = change;
            assertTrue(page.pick(ProfileHistoryPage.COPY_USERNAME, username));
            android.content.ClipboardManager clipboard =
                    (android.content.ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            assertEquals("amy", String.valueOf(clipboard.getPrimaryClip().getItemAt(0).getText()));
            assertEquals("Copied", ShadowToast.getTextOfLatestToast());
        }
    }

    @Test public void clearEmptiesTheListAtOnceAndSaysSoAndTheExportNeverHoldsIt() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        long now = System.currentTimeMillis();
        ProfileHistoryRows.visit(context, "1", "someone", "a secret bio", "", now - 2_000L);
        ProfileHistoryRows.visit(context, "1", "someone.else", "a secret bio", "", now - 1_000L);
        assertEquals(1, ProfileHistory.count(context));
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.PROFILE_PICTURE);
        Settings.PROFILE_HISTORY.save(true);
        String exported = new String(ConfigurationBackup.export(), StandardCharsets.UTF_8);
        assertTrue(exported.contains(Settings.PROFILE_HISTORY.key));
        assertFalse("the profile history went into a settings file", exported.contains("someone"));
        assertFalse("the profile history went into a settings file", exported.contains("a secret bio"));

        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            Preference list = page.findPreference(HushgramPreferenceFragment.PROFILE_HISTORY_ROW);
            assertTrue(String.valueOf(list.getSummary()), String.valueOf(list.getSummary()).startsWith("@someone.else: Was @someone, "));
            Preference clear = page.findPreference(HushgramPreferenceFragment.CLEAR_PROFILE_HISTORY);
            assertTrue(clear.getOnPreferenceClickListener().onPreferenceClick(clear));
            Utils.awaitBackgroundTasksForTests();
            ShadowLooper.idleMainLooper();
            assertEquals("Profile history cleared.", ShadowToast.getTextOfLatestToast());
            assertEquals(0, ProfileHistory.count(context));
            assertTrue(String.valueOf(list.getSummary()).startsWith("Nothing here yet."));
            assertTrue("the switch stays as it is", Settings.PROFILE_HISTORY.get());
        }
        ProfileHistoryRows.forget();
        assertEquals("and the file went with it", 0, ProfileHistory.count(context));
    }
}
