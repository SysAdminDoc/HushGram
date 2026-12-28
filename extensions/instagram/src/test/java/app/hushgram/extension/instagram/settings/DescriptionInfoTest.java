/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.preference.SwitchPreference;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAlertDialog;

import app.hushgram.extension.shared.SettingsContextRule;

/** #130: a switch's description behind an "i" at the end of its title, and back again. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37}, qualifiers = "w320dp-h480dp-mdpi")
// Real text widths, so the title is as wide as its words and the start of it is clear of the i.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SuppressWarnings("deprecation")
public class DescriptionInfoTest {
    private static final String DESCRIPTION = "Leaves out the HushGram row in Instagram's menu.";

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
        controller.close();
    }

    private SwitchPreference row() {
        SwitchPreference row = HushgramPreferenceFragment.toggle(controller.get(), Settings.HIDE_MENU_ROW,
                "Hide the HushGram row", DESCRIPTION);
        row.setPersistent(false);
        return row;
    }

    private View bind(SwitchPreference row, View recycled) {
        View view = row.getView(recycled, parent);
        view.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        return view;
    }

    private static boolean press(TextView title, float x) {
        long now = SystemClock.uptimeMillis();
        float y = title.getHeight() / 2f;
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, x, y, 0);
        boolean taken = title.dispatchTouchEvent(down);
        title.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
        return taken;
    }

    private static void assertShownAsBefore(View view) {
        TextView title = view.findViewById(android.R.id.title);
        TextView summary = view.findViewById(android.R.id.summary);
        assertEquals("the description is under the title", View.VISIBLE, summary.getVisibility());
        assertEquals(DESCRIPTION, summary.getText().toString());
        assertNull("no i", title.getCompoundDrawablesRelative()[2]);
        assertNotEquals(DescriptionInfo.TAG, title.getTag());
    }

    @Test public void onToStart() {
        Settings.DESCRIPTIONS_BEHIND_INFO.resetToDefault();
        assertTrue("#650", Settings.DESCRIPTIONS_BEHIND_INFO.savedValue());
    }

    @Test public void offLeavesTheDescriptionUnderTheTitle() {
        assertShownAsBefore(bind(row(), null));
    }

    @Test public void onPutsItBehindTheMarkAndATapThereShowsIt() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        View view = bind(row(), null);
        TextView title = view.findViewById(android.R.id.title);
        assertEquals("hidden from the row", View.GONE, view.findViewById(android.R.id.summary).getVisibility());
        assertTrue("an i at the end of the title", title.getCompoundDrawablesRelative()[2] instanceof DescriptionInfo.Mark);
        assertTrue("the title is wider than its i, " + title.getWidth(), title.getWidth() > 80);

        assertFalse("the start of the title is the row's to flip", DescriptionInfo.onMark(title, 1));
        press(title, 1);
        assertNull("no description for a tap off the i", ShadowAlertDialog.getLatestAlertDialog());

        assertTrue(press(title, title.getWidth() - 2));
        AlertDialog shown = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("a tap on the i shows the description", shown);
        assertTrue(shown.isShowing());
        // The help sheet (#970) carries its title and text in its own view.
        assertEquals(DESCRIPTION, HelpSheet.text(shown).getText().toString());
        assertEquals("Hide the HushGram row", HelpSheet.title(shown).getText().toString());
    }

    @Test public void theMarkGrowsWithALargerFont() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        SwitchPreference row = row();
        View view = bind(row, null);
        TextView title = view.findViewById(android.R.id.title);
        int usual = title.getCompoundDrawablesRelative()[2].getBounds().width();
        // Android's bind puts the title back to its usual size, so the larger one goes straight
        // to the "i", as a larger font size reaches it on a phone.
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32);
        DescriptionInfo.bind(view, DESCRIPTION);
        view.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        int large = title.getCompoundDrawablesRelative()[2].getBounds().width();
        assertEquals("a little under the title's letters", Math.round(title.getTextSize() * 0.9f), large);
        assertTrue("grew from " + usual, large > usual);
        assertTrue("a tap on the bigger i still shows the description", press(title, title.getWidth() - 2));
        assertNotNull(ShadowAlertDialog.getLatestAlertDialog());
    }

    /** A touch on [row] at [x], [y], as the list hands it over. Answers whether the row took it. */
    private static boolean pressRow(View row, float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, x, y, 0);
        boolean taken = row.dispatchTouchEvent(down);
        row.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
        return taken;
    }

    private static boolean sheetShown() {
        AlertDialog shown = ShadowAlertDialog.getLatestAlertDialog();
        if (shown == null || !shown.isShowing()) return false;
        shown.dismiss();
        return true;
    }

    /**
     * The "?" takes at least a finger's 48 dp each way inside its row, at the usual text size and at
     * twice it, and a tap a little beside that is still the row's, which flips the switch.
     */
    @Test public void theMarkTakesAFingersWidthEachWay() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        View view = bind(row(), null);
        TextView title = view.findViewById(android.R.id.title);
        float usual = title.getTextSize();
        for (float scale : new float[]{1f, 2f}) {
            title.setTextSize(TypedValue.COMPLEX_UNIT_PX, usual * scale);
            DescriptionInfo.bind(view, DESCRIPTION);
            view.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
            android.graphics.Rect area = DescriptionInfo.target((android.view.ViewGroup) view, title);
            int least = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 48,
                    view.getResources().getDisplayMetrics()));
            String at = scale + "x text, " + area + " in a row " + view.getWidth() + "x" + view.getHeight();
            assertTrue(at, area.width() >= least);
            assertTrue(at, area.height() >= least);
            assertTrue(at, area.top >= 0 && area.bottom <= view.getHeight());

            assertTrue(at, pressRow(view, area.left + 1, area.top + 1));
            assertTrue("a tap at the area's corner shows the description, " + at, sheetShown());
            assertTrue(at, pressRow(view, area.right - 1, area.bottom - 1));
            assertTrue("and at the opposite corner, " + at, sheetShown());
            assertFalse("a tap beside it is the row's, " + at, pressRow(view, area.left - 4, area.exactCenterY()));
            assertFalse(at, sheetShown());
        }
    }

    @Test public void rightToLeftPutsTheMarkOnTheLeft() {
        controller.get().getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        SwitchPreference row = row();
        View view = bind(row, null);
        view.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bind(row, view);
        TextView title = view.findViewById(android.R.id.title);
        assertEquals(View.LAYOUT_DIRECTION_RTL, title.getLayoutDirection());
        assertTrue("the title is wider than its i, " + title.getWidth(), title.getWidth() > 80);

        assertFalse("the title's start, on the right, is the row's to flip",
                DescriptionInfo.onMark(title, title.getWidth() - 1));
        press(title, title.getWidth() - 1);
        assertNull(ShadowAlertDialog.getLatestAlertDialog());

        assertTrue(press(title, 2));
        AlertDialog shown = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("a tap on the i at the left shows the description", shown);
        assertEquals(DESCRIPTION, HelpSheet.text(shown).getText().toString());
    }

    @Test public void aRecycledRowGetsItsDescriptionBack() {
        SwitchPreference row = row();
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        View recycled = bind(row, null);
        Settings.DESCRIPTIONS_BEHIND_INFO.save(false);
        View view = bind(row, recycled);
        assertSame("Android handed the same row back", recycled, view);
        assertShownAsBefore(view);
        press(view.findViewById(android.R.id.title), view.findViewById(android.R.id.title).getWidth() - 2);
        assertNull("no i left to tap", ShadowAlertDialog.getLatestAlertDialog());
    }

    @Test public void aGreyedOutRowKeepsTheLineSayingWhy() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        SwitchPreference row = row();
        row.setEnabled(false);
        assertShownAsBefore(bind(row, null));
    }

    @Test public void aScreenReaderExploringByTouchKeepsTheFullText() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        shadowOf(controller.get().getSystemService(AccessibilityManager.class)).setTouchExplorationEnabled(true);
        assertShownAsBefore(bind(row(), null));
    }

    @Test public void aSearchShowsTheDescriptionsItMatched() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        DescriptionInfo.searching = true;
        assertShownAsBefore(bind(row(), null));
    }

    @Test public void aRowWithNoDescriptionGetsNoMark() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        SwitchPreference row = row();
        row.setSummary(null);
        View view = bind(row, null);
        assertNull(((TextView) view.findViewById(android.R.id.title)).getCompoundDrawablesRelative()[2]);
    }

    /**
     * #689: a reused row that carried the "i" and now carries only a new row's dot, with no
     * description to show, must not keep the old row's tap and show the old row's description.
     */
    @Test public void aReusedRowLeftWithOnlyTheNewRowDotShowsNoOldDescription() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        View view = bind(row(), null);
        TextView title = view.findViewById(android.R.id.title);
        // What the new-row dot leaves on the title just ahead of this bind.
        GradientDrawable dot = new GradientDrawable();
        dot.setBounds(0, 0, 8, 8);
        title.setCompoundDrawablesRelative(null, null, dot, null);
        title.setTag(NewRowDots.TAG);
        DescriptionInfo.bind(view, null);
        assertSame("the dot stays", dot, title.getCompoundDrawablesRelative()[2]);
        assertEquals(NewRowDots.TAG, title.getTag());
        press(title, title.getWidth() - 2);
        assertNull("no description from the row this view showed before", ShadowAlertDialog.getLatestAlertDialog());
    }

    /** #689: the dot then the "i", left to right, and the other way round right to left. */
    @Test public void theDotAndTheMarkSwapSidesRightToLeft() {
        GradientDrawable dot = new GradientDrawable();
        dot.setColor(Color.RED);
        dot.setBounds(0, 0, 8, 8);
        ColorDrawable mark = new ColorDrawable(Color.BLUE);
        mark.setBounds(0, 0, 16, 16);
        DescriptionInfo.Beside both = new DescriptionInfo.Beside(dot, mark, 6);
        assertEquals(30, both.getBounds().width());
        assertEquals(16, both.getBounds().height());

        Bitmap drawn = Bitmap.createBitmap(30, 16, Bitmap.Config.ARGB_8888);
        both.draw(new Canvas(drawn));
        assertEquals("the dot first", Color.RED, drawn.getPixel(4, 8));
        assertEquals("centred on the i", 0, Color.alpha(drawn.getPixel(4, 1)));
        assertEquals("then the i", Color.BLUE, drawn.getPixel(25, 8));

        both.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        drawn.eraseColor(Color.TRANSPARENT);
        both.draw(new Canvas(drawn));
        assertEquals("the i first", Color.BLUE, drawn.getPixel(4, 8));
        assertEquals("then the dot", Color.RED, drawn.getPixel(26, 8));
        assertEquals(0, Color.alpha(drawn.getPixel(19, 8)));
    }

    /**
     * #1146: a slider shows its value under its title, so what it changes goes behind its "?", with
     * descriptions under the titles too, and a tap there shows it.
     */
    @Test public void aSliderKeepsItsValueInSightAndSaysWhatItChangesBehindItsMark() {
        HushgramPreferenceFragment.SliderRow row = HushgramPreferenceFragment.glassBlurRow(controller.get());
        row.setPersistent(false);
        row.setText(String.valueOf(row.setting.defaultValue));
        View view = row.getView(null, parent);
        view.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        TextView title = view.findViewById(android.R.id.title);
        TextView summary = view.findViewById(android.R.id.summary);
        assertEquals("the value stays in sight", View.VISIBLE, summary.getVisibility());
        assertEquals(row.label(row.setting.defaultValue), summary.getText().toString());
        assertTrue("a ? at the end of the title", title.getCompoundDrawablesRelative()[2] instanceof DescriptionInfo.Mark);

        assertTrue(press(title, title.getWidth() - 2));
        AlertDialog shown = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("a tap on the ? shows what the slider changes", shown);
        assertEquals("How much the glass blurs what's behind the tab bar.", HelpSheet.text(shown).getText().toString());
        shown.dismiss();

        DescriptionInfo.searching = true;
        View found = row.getView(view, parent);
        assertNull("a search shows the row as Android drew it",
                ((TextView) found.findViewById(android.R.id.title)).getCompoundDrawablesRelative()[2]);
    }

    @Test public void theChoiceTravelsInABackup() {
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.DESCRIPTIONS_BEHIND_INFO.key));
    }
}
