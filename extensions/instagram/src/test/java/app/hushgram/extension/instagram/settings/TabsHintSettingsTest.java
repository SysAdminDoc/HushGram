/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import java.util.ArrayList;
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
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;

/**
 * Tab bar shows for Tab bar layout or Glass tab bar alone, while Tab order, Activity on the bar and Home's header
 * buttons come with Hide the Reels tab, so a build without it says where they are, and search finds that by
 * "tab order" and "activity" (#971).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class TabsHintSettingsTest {
    private static final String HINT = "Tab order isn't in this build";
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(EnumSet<PatchFamily> build) throws Exception {
        PatchFamily.inBuildForTests = build;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
    }
    private void reopen(EnumSet<PatchFamily> build) throws Exception {
        controller.close();
        controller = null;
        PatchFamily.inBuildForTests = null;
        open(build);
    }
    private static List<Preference> rows(PreferenceGroup group) {
        List<Preference> result = new ArrayList<>();
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference row = group.getPreference(i);
            result.add(row);
            if (row instanceof PreferenceGroup) result.addAll(rows((PreferenceGroup) row));
        }
        return result;
    }
    private Preference titled(String title) {
        for (Preference row : rows(page.getPreferenceScreen())) {
            if (row.getTitle() != null && title.equals(row.getTitle().toString())) return row;
        }
        return null;
    }
    private Preference hint() {
        return page.getPreferenceScreen().findPreference(TabBarCategory.TABS_HINT_ROW);
    }
    private Preference tabOrder() {
        return page.getPreferenceScreen().findPreference(Settings.TAB_ORDER.key);
    }

    @Test public void tabBarLayoutAloneSaysWhereTabOrderIs() throws Exception {
        open(EnumSet.of(PatchFamily.TAB_BAR_LAYOUT));
        Preference hint = hint();
        assertNotNull(hint);
        assertSame(hint, titled(HINT));
        assertEquals("Tab bar", hint.getParent().getTitle().toString());
        String summary = hint.getSummary().toString();
        assertTrue(summary, summary.contains("Hide the Reels tab") && summary.contains("Morphe Manager"));
        assertFalse(hint.isSelectable());
        assertFalse(hint.isPersistent());
        assertNull(tabOrder());
        assertNull(page.getPreferenceScreen().findPreference(Settings.SHOW_ACTIVITY_TAB.key));
    }

    @Test public void glassTabBarAloneSaysItToo() throws Exception {
        open(EnumSet.of(PatchFamily.GLASS_TAB_BAR));
        assertNotNull(hint());
        assertNull(tabOrder());
    }

    @Test public void withHideTheReelsTabTabOrderShowsAndNoHint() throws Exception {
        open(EnumSet.of(PatchFamily.REELS_TAB, PatchFamily.TAB_BAR_LAYOUT));
        assertNull(hint());
        assertNull(titled(HINT));
        assertNotNull(tabOrder());
        assertEquals("Tab bar", tabOrder().getParent().getTitle().toString());
    }

    @Test public void searchFindsTheHintByTabOrderAndActivity() throws Exception {
        open(EnumSet.of(PatchFamily.TAB_BAR_LAYOUT));
        page.searchSettings("tab order");
        assertNotNull(titled(HINT));
        assertNull(titled("Tab bar layout"));

        reopen(EnumSet.of(PatchFamily.TAB_BAR_LAYOUT));
        page.searchSettings("activity");
        assertNotNull(titled(HINT));
        assertNull(titled("Tab bar layout"));
    }
}
