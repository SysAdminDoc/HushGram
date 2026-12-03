/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.preference.Preference;
import android.preference.SwitchPreference;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;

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
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Material 3 switches (#923): off to start, right under Settings page follows dark mode, and while
 * it's on every switch on the page is Material 3's: outlined with a small handle while off, filled
 * with a bigger handle while on, in the page's green.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37}, qualifiers = "w320dp-h640dp-xhdpi")
@SuppressWarnings("deprecation")
public class MaterialSwitchesTest {
    private static final String TAG = "material_switches";
    private static final String TITLE = "Material 3 switches";
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;
    private SettingsDialog dialog;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
        Settings.CATEGORY_PAGES.save(true);
        Settings.SETTINGS_BLACK_LOOK.resetToDefault();
        Settings.SETTINGS_LIGHT_LOOK.resetToDefault();
        Settings.SETTINGS_INSTAGRAM_LOOK.resetToDefault();
        Settings.SETTINGS_MATERIAL_SWITCHES.resetToDefault();
        ScreenColors.settingsClosedForTests();
        ScreenColors.forgetNightForTests();
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS);
    }

    @After public void close() throws Exception {
        // The looks, the night seen and the open count are process-wide: put them back even when closing throws.
        try {
            if (dialog != null) dialog.dismissAllowingStateLoss();
            if (controller != null) controller.close();
            Utils.awaitBackgroundTasksForTests();
        } finally {
            PatchFamily.inBuildForTests = null;
            ScreenColors.shown = null;
            ScreenColors.settingsClosedForTests();
            ScreenColors.forgetNightForTests();
            Settings.SETTINGS_MATERIAL_SWITCHES.resetToDefault();
            Settings.SETTINGS_INSTAGRAM_LOOK.resetToDefault();
            Settings.SETTINGS_LIGHT_LOOK.resetToDefault();
            Settings.SETTINGS_BLACK_LOOK.resetToDefault();
            Settings.CATEGORY_PAGES.resetToDefault();
            HushgramPreferenceFragment.riskNoticeOffForTests = false;
            SettingsEntry.onClosedByUser();
        }
    }

    /** The real settings screen, as the shortcut and the logo open it. */
    private void openDialog() throws Exception {
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        dialog = new SettingsDialog();
        dialog.show(controller.get().getFragmentManager(), TAG);
        controller.get().getFragmentManager().executePendingTransactions();
        ShadowLooper.idleMainLooper();
        page = (HushgramPreferenceFragment) dialog.getChildFragmentManager().findFragmentById(SettingsDialog.CONTAINER_ID);
        assertNotNull("the page is up", page);
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
    }

    private void layoutPage() {
        ShadowLooper.idleMainLooper();
        View root = dialog.getView();
        float density = root.getResources().getDisplayMetrics().density;
        int width = Math.round(320 * density), height = Math.round(640 * density);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        ShadowLooper.idleMainLooper();
    }

    private SwitchPreference materialSwitch() {
        Preference row = page.findPreference(Settings.SETTINGS_MATERIAL_SWITCHES.key);
        assertTrue("no Material 3 switches row", row instanceof SwitchPreference);
        return (SwitchPreference) row;
    }

    /** What a tap on the switch does: its change listener, then the new state. */
    private void flip(boolean on) {
        SwitchPreference row = materialSwitch();
        assertTrue(row.getOnPreferenceChangeListener().onPreferenceChange(row, on));
        row.setChecked(on);
        ShadowLooper.idleMainLooper();
    }

    /** The switch drawn on the screen's own Material 3 switches row. */
    private Switch shownSwitch() {
        ListView list = page.getView().findViewById(android.R.id.list);
        for (int i = 0; i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            TextView title = row.findViewById(android.R.id.title);
            if (title == null || !TITLE.contentEquals(title.getText())) continue;
            View toggle = row.findViewById(android.R.id.switch_widget);
            assertTrue("the row's switch: " + toggle, toggle instanceof Switch);
            return (Switch) toggle;
        }
        fail("the Material 3 switches row isn't on the screen");
        return null;
    }

    /** A switch row the way a SwitchPreference lays one out: its title, summary, icon and switch. */
    private static final class Row {
        final LinearLayout view;
        final Switch toggle;

        Row(Activity activity) {
            view = new LinearLayout(activity);
            FrameLayout iconFrame = new FrameLayout(activity);
            ImageView icon = new ImageView(activity);
            icon.setId(android.R.id.icon);
            iconFrame.addView(icon, new FrameLayout.LayoutParams(10, 10));
            view.addView(iconFrame, new LinearLayout.LayoutParams(10, 10));
            TextView title = new TextView(activity);
            title.setId(android.R.id.title);
            view.addView(title);
            TextView summary = new TextView(activity);
            summary.setId(android.R.id.summary);
            view.addView(summary);
            toggle = new Switch(activity);
            toggle.setId(android.R.id.switch_widget);
            view.addView(toggle, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private static ScreenColors[] looks() {
        return new ScreenColors[]{ScreenColors.BLACK, ScreenColors.LIGHT, ScreenColors.INSTAGRAM_LIGHT,
                ScreenColors.INSTAGRAM_DARK};
    }

    private static String name(ScreenColors look) {
        if (look == ScreenColors.BLACK) return "black";
        if (look == ScreenColors.LIGHT) return "light";
        return look == ScreenColors.INSTAGRAM_DARK ? "Instagram dark" : "Instagram light";
    }

    private static int px(View view, int dp) {
        return Math.round(dp * view.getResources().getDisplayMetrics().density);
    }

    private static int state(ColorStateList colors, boolean checked) {
        return colors.getColorForState(checked
                ? new int[]{android.R.attr.state_enabled, android.R.attr.state_checked}
                : new int[]{android.R.attr.state_enabled}, 0x12345678);
    }

    private static void assertColor(String what, int expected, int actual) {
        int off = Math.max(Math.abs(Color.red(expected) - Color.red(actual)),
                Math.max(Math.abs(Color.green(expected) - Color.green(actual)),
                        Math.abs(Color.blue(expected) - Color.blue(actual))));
        assertTrue(what + String.format(": expected %08X, drew %08X", expected, actual), off <= 3);
    }

    @Test public void itStartsOffRightUnderTheDarkModeSwitch() throws Exception {
        openDialog();
        SwitchPreference material = materialSwitch();
        assertEquals(TITLE, material.getTitle().toString());
        assertEquals("Android's Material 3 switches on this page. They're outlined with a small handle when off, "
                + "and filled with a bigger handle when on.", material.getSummary().toString());
        assertFalse("off to start", material.isChecked());
        assertFalse(Settings.SETTINGS_MATERIAL_SWITCHES.savedValue());
        Preference follow = page.findPreference(Settings.SETTINGS_FOLLOW_DARK_MODE.key);
        assertNotNull(follow);
        assertSame("in Settings entry with the page's look", follow.getParent(), material.getParent());
        assertEquals("right under Settings page follows dark mode", follow.getOrder() + 1, material.getOrder());
    }

    @Test public void offEachLookKeepsItsOwnSwitch() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        SwitchPreference preference = new SwitchPreference(activity);
        for (ScreenColors look : looks()) {
            Row row = new Row(activity);
            look.paintRow(row.view, preference);
            assertFalse(name(look) + ": no Material handle", ScreenColors.isMaterialSwitch(row.toggle));
            assertNotNull(name(look) + ": the look still tints its track", row.toggle.getTrackTintList());
        }
    }

    @Test public void onEverySwitchIsMaterialsInEachLooksColours() {
        Settings.SETTINGS_MATERIAL_SWITCHES.save(true);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        SwitchPreference preference = new SwitchPreference(activity);
        for (ScreenColors look : looks()) {
            String what = name(look);
            Row row = new Row(activity);
            look.paintRow(row.view, preference);

            Drawable track = row.toggle.getTrackDrawable();
            assertEquals(what + ": a 52 wide track", px(row.view, 52), track.getIntrinsicWidth());
            assertEquals(what + ": and 32 tall", px(row.view, 32), track.getIntrinsicHeight());
            assertNull(what + ": no tint over the track's own colours", row.toggle.getTrackTintList());
            GradientDrawable pill = (GradientDrawable) ((LayerDrawable) track).getDrawable(0);
            assertEquals(px(row.view, 16), pill.getCornerRadius(), 0.5f);
            assertEquals(what + ": filled in the page's green when on", ScreenColors.GREEN, state(pill.getColor(), true));
            assertEquals(what + ": the row's own surface inside the outline when off", Color.TRANSPARENT,
                    state(pill.getColor(), false));

            Drawable thumb = row.toggle.getThumbDrawable();
            assertTrue(what + ": a handle for each state: " + thumb, thumb instanceof StateListDrawable);
            assertTrue(what + ": and it's Material's", ScreenColors.isMaterialSwitch(row.toggle));
            assertEquals(what + ": measured at the full handle's size", px(row.view, 24), thumb.getIntrinsicHeight());
            assertEquals(what + ": a white handle on the green when on", Color.WHITE, state(row.toggle.getThumbTintList(), true));
            assertEquals(what + ": in the outline's colour when off", look.switchOff, state(row.toggle.getThumbTintList(), false));
        }
    }

    /**
     * Drawn, off and on: off, the 16 handle sits in the outlined pill with the row's surface showing
     * round it, and on, the 24 handle sits in the filled pill. The handle's centre is 16 in from the
     * pill's end either way, as on Material 3's own switch.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theHandleIsSmallOnAnOutlineOffAndFullOnTheFillOn() {
        Settings.SETTINGS_MATERIAL_SWITCHES.save(true);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        SwitchPreference preference = new SwitchPreference(activity);
        for (ScreenColors look : looks()) {
            for (boolean on : new boolean[]{false, true}) {
                Row row = new Row(activity);
                look.paintRow(row.view, preference);
                Switch toggle = row.toggle;
                toggle.setChecked(on);
                toggle.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
                toggle.layout(0, 0, toggle.getMeasuredWidth(), toggle.getMeasuredHeight());
                Bitmap drawn = Bitmap.createBitmap(toggle.getWidth(), toggle.getHeight(), Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(drawn);
                int surface = look.card;
                canvas.drawColor(surface);
                toggle.draw(canvas);

                String state = name(look) + (on ? ", on" : ", off");
                Rect pill = toggle.getTrackDrawable().getBounds();
                assertEquals(state + ": the pill's whole 52", px(toggle, 52), pill.width());
                assertEquals(state + ": and its whole 32", px(toggle, 32), pill.height());
                int middle = pill.centerY();
                int handleX = on ? pill.right - px(toggle, 16) : pill.left + px(toggle, 16);
                int handle = on ? Color.WHITE : look.switchOff;
                int inside = on ? ScreenColors.GREEN : surface;
                int outline = on ? ScreenColors.GREEN : look.switchOff;
                assertColor(state + ": the handle", handle, drawn.getPixel(handleX, middle));
                // 10 out from its centre: past a 16 handle, still on a 24 one.
                int beside = on ? handleX - px(toggle, 10) : handleX + px(toggle, 10);
                assertColor(state + ": beside the handle's centre", on ? handle : inside, drawn.getPixel(beside, middle));
                assertColor(state + ": the outline at the pill's end", outline,
                        drawn.getPixel(on ? pill.right - px(toggle, 1) - 1 : pill.left + px(toggle, 1), middle));
                assertColor(state + ": the outline along the top", outline, drawn.getPixel(pill.centerX(), pill.top + px(toggle, 1)));
                assertColor(state + ": inside the pill at its far end", inside,
                        drawn.getPixel(on ? pill.left + px(toggle, 10) : pill.right - px(toggle, 10) - 1, middle));
            }
        }
    }

    @Test public void aFlipRepaintsTheScreensSwitchesAndItsBackedUpAndFound() throws Exception {
        openDialog();
        page.searchSettings("material 3 switches");
        layoutPage();
        assertFalse("the look's own switch first", ScreenColors.isMaterialSwitch(shownSwitch()));
        flip(true);
        layoutPage();
        assertTrue(Settings.SETTINGS_MATERIAL_SWITCHES.savedValue());
        Switch shown = shownSwitch();
        assertTrue("Material's handle at once", ScreenColors.isMaterialSwitch(shown));
        assertEquals(px(shown, 52), shown.getTrackDrawable().getIntrinsicWidth());
        flip(false);
        layoutPage();
        assertFalse("and back", ScreenColors.isMaterialSwitch(shownSwitch()));

        assertTrue("a backup keeps it", ConfigurationBackup.eligible().containsKey(Settings.SETTINGS_MATERIAL_SWITCHES.key));
        page.searchSettings("material");
        assertNotNull("a word of its name finds it", materialSwitch().getParent());
        page.searchSettings("m3");
        assertNotNull("so does a word people use for it", materialSwitch().getParent());
        page.searchSettings("");
    }
}
