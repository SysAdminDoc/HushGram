/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.preference.Preference;
import android.widget.ListView;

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
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Items when you hold a grid post (#603): a Feed row under Ask before a like, every item ticked to
 * start, a change saved at once by name, Show all putting everything back.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37}, qualifiers = "w1080dp-h1920dp")
@SuppressWarnings("deprecation")
public class PeekItemsSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.HIDDEN_PEEK_ITEMS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }

    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.HIDDEN_PEEK_ITEMS.resetToDefault();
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

    private Preference row() {
        return page.getPreferenceScreen().findPreference(Settings.HIDDEN_PEEK_ITEMS.key);
    }

    private ListView openList() {
        Preference row = row();
        row.getOnPreferenceClickListener().onPreferenceClick(row);
        ShadowLooper.idleMainLooper();
        return ShadowAlertDialog.getLatestAlertDialog().getListView();
    }

    private static void tap(ListView list, int at) {
        assertTrue(list.performItemClick(list.getAdapter().getView(at, null, list), at, list.getItemIdAtPosition(at)));
        ShadowLooper.idleMainLooper();
    }

    @Test public void withoutAskBeforeALikeThereIsNoRow() throws Exception {
        open(EnumSet.of(PatchFamily.HIDE_COMMENTS));
        assertNull(row());
    }

    @Test public void theRowListsEveryItemTickedUnderFeed() throws Exception {
        open(EnumSet.of(PatchFamily.ASK_BEFORE_LIKE));
        Preference row = row();
        assertNotNull(row);
        assertEquals("Feed", row.getParent().getTitle().toString());
        assertEquals("Items when you hold a grid post", row.getTitle().toString());
        assertEquals("Every item shows. Untick the ones you don't want under a post you hold in a grid.",
                row.getSummary().toString());
        assertEquals(Collections.singletonList(Settings.HIDDEN_PEEK_ITEMS), PatchFamily.ASK_BEFORE_LIKE.choices());
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.HIDDEN_PEEK_ITEMS.key));
        assertTrue(ConfigurationBackup.textAllowed(Settings.HIDDEN_PEEK_ITEMS, "LIKE,REPORT"));
        assertFalse("out of order", ConfigurationBackup.textAllowed(Settings.HIDDEN_PEEK_ITEMS, "REPORT,LIKE"));
        assertFalse("not offered", ConfigurationBackup.textAllowed(Settings.HIDDEN_PEEK_ITEMS, "BLOCK"));
        ListView list = openList();
        String[] expected = {"Like", "Share", "Report"};
        assertEquals(expected.length, list.getCount());
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], list.getItemAtPosition(i).toString());
            assertTrue("item " + i + " ticked", list.isItemChecked(i));
        }
    }

    @Test public void aChangeSavesAtOnceAndShowAllPutsItBack() throws Exception {
        open(EnumSet.of(PatchFamily.ASK_BEFORE_LIKE));
        ListView list = openList();
        tap(list, 2);
        tap(list, 0);
        assertEquals("LIKE,REPORT", Settings.HIDDEN_PEEK_ITEMS.get());
        assertEquals("Left off when you hold a grid post: " + L10n.isolate("Like") + ", " + L10n.isolate("Report") + ".",
                row().getSummary().toString());
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("", Settings.HIDDEN_PEEK_ITEMS.get());
        for (int i = 0; i < list.getCount(); i++) assertTrue("item " + i + " ticked", list.isItemChecked(i));
        assertTrue(dialog.isShowing());
    }
}
