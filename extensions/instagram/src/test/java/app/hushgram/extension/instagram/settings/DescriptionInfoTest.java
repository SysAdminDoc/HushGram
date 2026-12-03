/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Dialog;
import android.preference.SwitchPreference;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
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
import org.robolectric.shadows.ShadowDialog;

import app.hushgram.extension.shared.SettingsContextRule;

/** #130: a row's description behind a "?" button beside its switch or chevron, and back again. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37}, qualifiers = "w320dp-h480dp-mdpi")
// Real text widths, so a title is as wide as its words.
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

    /** Every text the help sheet shows, in the order the sheet draws it. */
    private static java.util.List<String> sheetTexts(Dialog sheet) {
        java.util.List<String> texts = new java.util.ArrayList<>();
        collectTexts(sheet.getWindow().getDecorView(), texts);
        return texts;
    }

    private static void collectTexts(View view, java.util.List<String> into) {
        if (view instanceof TextView && ((TextView) view).getText().length() > 0) {
            into.add(((TextView) view).getText().toString());
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collectTexts(group.getChildAt(i), into);
        }
    }

    private static View helpButton(View row) {
        return row.findViewWithTag(DescriptionInfo.BUTTON_TAG);
    }

    /** Where the button's left edge falls in [row], counted from the row's own. */
    private static int buttonLeft(View row) {
        View button = helpButton(row);
        return button.getLeft() + ((View) button.getParent()).getLeft();
    }

    /** A choice row that says what its choice does, set to "High". */
    private HushgramPreferenceFragment.DescribedChoice choice() {
        HushgramPreferenceFragment.DescribedChoice row = new HushgramPreferenceFragment.DescribedChoice(controller.get()) { };
        row.setPersistent(false);
        row.setTitle("Video quality");
        row.setEntries(new CharSequence[]{"Auto", "High"});
        row.setEntryValues(new CharSequence[]{"auto", "high"});
        row.setValue("high");
        row.setSummary(DESCRIPTION);
        return row;
    }

    private View bindChoice(HushgramPreferenceFragment.DescribedChoice row) {
        View view = row.getView(null, parent);
        view.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        return view;
    }

    private static void assertShownAsBefore(View view) {
        TextView summary = view.findViewById(android.R.id.summary);
        assertEquals("the description is under the title", View.VISIBLE, summary.getVisibility());
        assertEquals(DESCRIPTION, summary.getText().toString());
        assertNull("no ?", helpButton(view));
    }

    @Test public void onToStart() {
        Settings.DESCRIPTIONS_BEHIND_INFO.resetToDefault();
        assertTrue("#650", Settings.DESCRIPTIONS_BEHIND_INFO.savedValue());
    }

    @Test public void offLeavesTheDescriptionUnderTheTitle() {
        assertShownAsBefore(bind(row(), null));
    }

    @Test public void onPutsItBehindTheButtonBesideTheSwitchAndATapThereShowsIt() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        View view = bind(row(), null);
        assertEquals("hidden from the row", View.GONE, view.findViewById(android.R.id.summary).getVisibility());
        View button = helpButton(view);
        assertNotNull("a ? button", button);
        ViewGroup frame = (ViewGroup) button.getParent();
        assertSame("in the frame the switch is in", view.findViewById(android.R.id.widget_frame), frame);
        assertTrue("just before the switch",
                frame.indexOfChild(button) + 1 == frame.indexOfChild(view.findViewById(android.R.id.switch_widget)));
        assertTrue("beside it, not over it", button.getRight() <= view.findViewById(android.R.id.switch_widget).getLeft());

        assertNull("nothing shown yet", ShadowDialog.getLatestDialog());
        assertTrue(button.performClick());
        Dialog shown = ShadowDialog.getLatestDialog();
        assertNotNull("a tap on the ? shows the description", shown);
        assertTrue(shown.isShowing());
        java.util.List<String> said = sheetTexts(shown);
        assertTrue("the sheet names the row: " + said, said.contains("Hide the HushGram row"));
        assertTrue("it says what the row does: " + said, said.contains(DESCRIPTION));
        assertTrue("and closes with Got it: " + said, said.contains("Got it"));
    }

    /** The button is not placed after the title's end, which moves with every title, but beside the switch. */
    @Test public void theButtonIsInTheSamePlaceWhateverTheTitle() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        View longer = bind(row(), null);
        SwitchPreference shorter = row();
        shorter.setTitle("Hide chats");
        View shortView = bind(shorter, null);
        TextView longTitle = longer.findViewById(android.R.id.title);
        TextView shortTitle = shortView.findViewById(android.R.id.title);
        assertTrue("the titles differ in width",
                longTitle.getPaint().measureText(longTitle.getText().toString())
                        > shortTitle.getPaint().measureText(shortTitle.getText().toString()));
        assertEquals(buttonLeft(longer), buttonLeft(shortView));
    }

    @Test public void theButtonGrowsWithALargerFont() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        SwitchPreference row = row();
        View view = bind(row, null);
        int inset = Math.round(13 * controller.get().getResources().getDisplayMetrics().density);
        int usual = helpButton(view).getLayoutParams().width - 2 * inset;
        // Android's bind puts the title back to its usual size, so the larger one goes straight
        // to the button, as a larger font size reaches it on a phone.
        TextView title = view.findViewById(android.R.id.title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32);
        DescriptionInfo.bind(view, row);
        int large = helpButton(view).getLayoutParams().width - 2 * inset;
        assertEquals("as tall as the title's letters", Math.round(title.getTextSize()), large);
        assertTrue("grew from " + usual, large > usual);
    }

    @Test public void aRecycledRowGetsItsDescriptionBack() {
        SwitchPreference row = row();
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        View recycled = bind(row, null);
        Settings.DESCRIPTIONS_BEHIND_INFO.save(false);
        View view = bind(row, recycled);
        assertSame("Android handed the same row back", recycled, view);
        assertShownAsBefore(view);
        assertNotNull("the switch is still there", view.findViewById(android.R.id.switch_widget));
    }

    @Test public void aGreyedOutRowPutsItsDescriptionBehindTheButtonToo() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        SwitchPreference row = row();
        row.setEnabled(false);
        View view = bind(row, null);
        assertEquals(View.GONE, view.findViewById(android.R.id.summary).getVisibility());
        View button = helpButton(view);
        assertNotNull("a ? button", button);
        assertTrue("a greyed-out row's ? still works", button.isEnabled());
        assertTrue(button.performClick());
        assertTrue(sheetTexts(ShadowDialog.getLatestDialog()).contains(DESCRIPTION));
    }

    @Test public void aGreyedOutChoiceKeepsTheLineSayingWhyAndItsButton() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        HushgramPreferenceFragment.DescribedChoice row = choice();
        DescriptionInfo.describe(row, DESCRIPTION, "Turn on Video quality to use this choice.");
        row.setEnabled(false);
        View view = bindChoice(row);
        TextView summary = view.findViewById(android.R.id.summary);
        assertEquals("Turn on Video quality to use this choice.", summary.getText().toString());
        assertEquals(View.VISIBLE, summary.getVisibility());
        assertTrue(helpButton(view).performClick());
        assertTrue(sheetTexts(ShadowDialog.getLatestDialog()).contains(DESCRIPTION));
    }

    @Test public void aRowWithAStateShowsItAndKeepsWhatItDoesBehindTheButton() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        HushgramPreferenceFragment.Row row = new HushgramPreferenceFragment.Row(controller.get());
        row.setPersistent(false);
        row.setTitle("Mute notification types");
        DescriptionInfo.describe(row, DESCRIPTION, "2 notification types are muted.");
        View view = row.getView(null, parent);
        assertEquals("2 notification types are muted.", ((TextView) view.findViewById(android.R.id.summary)).getText().toString());
        assertTrue(helpButton(view).performClick());
        assertTrue(sheetTexts(ShadowDialog.getLatestDialog()).contains(DESCRIPTION));

        DescriptionInfo.describe(row, DESCRIPTION);
        assertEquals("with nothing to say, only the button is left", View.GONE,
                row.getView(null, parent).findViewById(android.R.id.summary).getVisibility());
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

    @Test public void aRowWithNoDescriptionGetsNoButton() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        SwitchPreference row = row();
        row.setSummary(null);
        assertNull(helpButton(bind(row, null)));
    }

    /** A reused row that carried the button and now has no description must not keep the old row's. */
    @Test public void aReusedRowWithNoDescriptionLosesTheButton() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        View view = bind(row(), null);
        assertNotNull(helpButton(view));
        SwitchPreference bare = row();
        bare.setSummary(null);
        assertNull("no button for no description", helpButton(bind(bare, view)));
    }

    @Test public void aChoiceRowShowsItsChoiceAndKeepsWhatItDoesBehindTheButton() {
        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        View view = bindChoice(choice());
        TextView summary = view.findViewById(android.R.id.summary);
        assertEquals("the line under the title is the choice", "High", summary.getText().toString());
        assertEquals(View.VISIBLE, summary.getVisibility());
        View button = helpButton(view);
        assertNotNull(button);
        assertSame("beside its chevron, in the same frame", view.findViewById(android.R.id.widget_frame), button.getParent());
        assertTrue(button.performClick());
        assertTrue("the sheet says what the choice does", sheetTexts(ShadowDialog.getLatestDialog()).contains(DESCRIPTION));
    }

    @Test public void aChoiceRowShowsWhatItDoesWhenDescriptionsAreOff() {
        View view = bindChoice(choice());
        assertEquals(DESCRIPTION, ((TextView) view.findViewById(android.R.id.summary)).getText().toString());
        assertNull(helpButton(view));
    }

    @Test public void theChoiceTravelsInABackup() {
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.DESCRIPTIONS_BEHIND_INFO.key));
    }
}
