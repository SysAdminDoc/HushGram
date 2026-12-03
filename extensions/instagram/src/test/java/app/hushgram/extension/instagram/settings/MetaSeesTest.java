/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;

import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;
import android.text.Spanned;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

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
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.Setting;

/** The red "!" and the red line on a switch Meta can see, and on no other (Matt, 2026-12-03). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class MetaSeesTest {
    private static final String DESCRIPTION = "Holds back the seen record, so the poster doesn't see you in their viewers.";
    private static final String LINE = "Meta can see this. Using it can get your account suspended.";

    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private FrameLayout parent;

    @Before public void prepare() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(false);
        controller = Robolectric.buildActivity(Activity.class).setup();
        parent = new FrameLayout(controller.get());
        controller.get().setContentView(parent);
    }

    @After public void close() {
        Settings.DESCRIPTIONS_BEHIND_INFO.resetToDefault();
        DescriptionInfo.searching = false;
        PatchFamily.inBuildForTests = null;
        ScreenColors.shown = null;
        controller.close();
    }

    private SwitchPreference marked() {
        SwitchPreference row = HushgramPreferenceFragment.toggle(controller.get(), Settings.VIEW_STORIES_ANONYMOUSLY,
                "View stories anonymously", DESCRIPTION);
        row.setPersistent(false);
        HushgramPreferenceFragment.mark(row, SettingsIcons.STORIES);
        return row;
    }

    private SwitchPreference unmarked() {
        SwitchPreference row = HushgramPreferenceFragment.toggle(controller.get(), Settings.HIDE_ADS,
                "Hide ads", "Takes ads out of the feed.");
        row.setPersistent(false);
        HushgramPreferenceFragment.mark(row, SettingsIcons.BLOCK);
        return row;
    }

    private View bind(Preference row, View recycled) {
        View view = row.getView(recycled, parent);
        view.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        return view;
    }

    private static int red() {
        return MetaSees.red(ScreenColors.current());
    }

    @Test public void aMarkedSwitchLeadsWithTheRedMarkAndEndsWithTheRedLine() {
        View view = bind(marked(), null);
        ImageView icon = view.findViewById(android.R.id.icon);
        assertTrue("the red ! in the icon's place", icon.getDrawable() instanceof MetaSees.Bang);
        assertEquals(red(), ((MetaSees.Bang) icon.getDrawable()).color());
        assertNull("no tint over it", icon.getImageTintList());
        TextView summary = view.findViewById(android.R.id.summary);
        assertEquals(View.VISIBLE, summary.getVisibility());
        assertEquals(DESCRIPTION + "\n" + LINE, summary.getText().toString());
        Spanned text = (Spanned) summary.getText();
        MetaSees.Line[] lines = text.getSpans(0, text.length(), MetaSees.Line.class);
        assertEquals(1, lines.length);
        assertEquals("only the last line is red", DESCRIPTION.length() + 1, text.getSpanStart(lines[0]));
        assertEquals(text.length(), text.getSpanEnd(lines[0]));
        assertEquals(red(), lines[0].getForegroundColor());
    }

    /** The row's own summary stays its own, so a search for its words finds what it always found. */
    @Test public void theRowsOwnSummaryIsUntouched() {
        SwitchPreference row = marked();
        bind(row, null);
        assertEquals(DESCRIPTION, String.valueOf(row.getSummary()));
    }

    /** With descriptions behind the "i", the description goes there and the red line stays in sight. */
    @Test public void behindTheInfoMarkTheRedLineStays() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        View view = bind(marked(), null);
        TextView title = view.findViewById(android.R.id.title);
        TextView summary = view.findViewById(android.R.id.summary);
        assertTrue("the i is still at the title's end", title.getCompoundDrawablesRelative()[2] instanceof DescriptionInfo.Mark);
        assertEquals(View.VISIBLE, summary.getVisibility());
        assertEquals(LINE, summary.getText().toString());
        Spanned text = (Spanned) summary.getText();
        assertEquals(1, text.getSpans(0, text.length(), MetaSees.Line.class).length);
    }

    /** A row bound again into its own view, as a list does, still has the line once. */
    @Test public void bindingAgainDoesntDoubleTheLine() {
        SwitchPreference row = marked();
        View view = bind(row, null);
        view = bind(row, view);
        view = bind(row, view);
        assertEquals(DESCRIPTION + "\n" + LINE, ((TextView) view.findViewById(android.R.id.summary)).getText().toString());
    }

    @Test public void aSwitchMetaCantSeeGetsNeither() {
        View view = bind(unmarked(), null);
        assertFalse(((ImageView) view.findViewById(android.R.id.icon)).getDrawable() instanceof MetaSees.Bang);
        assertEquals("Takes ads out of the feed.", ((TextView) view.findViewById(android.R.id.summary)).getText().toString());
    }

    /** A view the list hands from a marked row to an unmarked one shows only the unmarked row. */
    @Test public void aRecycledViewGoesBackForARowMetaCantSee() {
        View view = bind(marked(), null);
        view = bind(unmarked(), view);
        assertFalse(((ImageView) view.findViewById(android.R.id.icon)).getDrawable() instanceof MetaSees.Bang);
        TextView summary = view.findViewById(android.R.id.summary);
        assertEquals("Takes ads out of the feed.", summary.getText().toString());
    }

    @Test public void aGreyedOutSwitchDimsItsRed() {
        SwitchPreference row = marked();
        row.setEnabled(false);
        View view = bind(row, null);
        assertEquals(ScreenColors.half(red()),
                ((MetaSees.Bang) ((ImageView) view.findViewById(android.R.id.icon)).getDrawable()).color());
    }

    /** Light looks use their own error red; the dark ones a brighter red that reads on black. */
    @Test public void eachLookHasARedThatReads() {
        assertEquals(ScreenColors.LIGHT.error, MetaSees.red(ScreenColors.LIGHT));
        assertEquals(ScreenColors.INSTAGRAM_LIGHT.error, MetaSees.red(ScreenColors.INSTAGRAM_LIGHT));
        assertEquals(MetaSees.DARK_RED, MetaSees.red(ScreenColors.BLACK));
        assertEquals(MetaSees.DARK_RED, MetaSees.red(ScreenColors.DEFAULT));
        assertEquals(MetaSees.DARK_RED, MetaSees.red(ScreenColors.INSTAGRAM_DARK));
    }

    @Test public void aScreenReaderHearsTheLineToo() {
        assertEquals(DESCRIPTION + "\n" + LINE, MetaSees.spoken(marked(), DESCRIPTION).toString());
        assertEquals("Takes ads out of the feed.", MetaSees.spoken(unmarked(), "Takes ads out of the feed.").toString());
    }

    @Test public void everyMarkedKeyIsASwitch() {
        for (String key : MetaSees.KEYS) {
            assertTrue(key, Setting.getSettingFromPath(key) instanceof BooleanSetting);
        }
    }

    /**
     * On the page with every patch in, each marked switch has a row, Ghost mode's row is marked with
     * no key of its own, and a switch outside the list isn't marked.
     */
    @Test public void thePageMarksTheListedSwitchesAndGhostMode() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        Settings.CATEGORY_PAGES.save(false);
        try {
            HushgramPreferenceFragment page = opened();
            for (String key : MetaSees.KEYS) assertNotNull("a row for " + key, page.findPreference(key));
            SwitchPreference ghost = page.ghostMode;
            assertNotNull(ghost);
            assertNull("no key: a key with no setting is logged as a fault", ghost.getKey());
            assertTrue(MetaSees.marked(ghost));
            Preference ads = page.findPreference(Settings.HIDE_ADS.key);
            assertNotNull(ads);
            assertFalse(MetaSees.marked(ads));
        } finally {
            Settings.CATEGORY_PAGES.resetToDefault();
        }
    }

    /** A search for "suspended" finds the section on what to do, not every marked switch. */
    @Test public void aSearchForSuspendedLeavesTheMarkedSwitchesOut() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        HushgramPreferenceFragment page = opened();
        page.searchSettings("suspended");
        PreferenceScreen screen = page.getPreferenceScreen();
        assertNotNull(screen.findPreference(HushgramPreferenceFragment.SUSPENDED_KEY));
        List<String> listed = new ArrayList<>();
        keys(screen, listed);
        for (String key : MetaSees.KEYS) assertFalse(key + " in " + listed, listed.contains(key));
    }

    private HushgramPreferenceFragment opened() throws Exception {
        HushgramPreferenceFragment page = DownloadSettingsTest.pageIn(controller);
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        return page;
    }

    private static void keys(PreferenceGroup group, List<String> keys) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference item = group.getPreference(i);
            if (item.getKey() != null) keys.add(item.getKey());
            if (item instanceof PreferenceGroup) keys((PreferenceGroup) item, keys);
        }
    }
}
