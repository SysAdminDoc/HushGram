/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ListAdapter;
import android.widget.TextView;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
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
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import app.hushgram.extension.instagram.misc.HeaderPicture;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * The settings page's header (#872): HushGram's logo and name to start, Instagram's icon or a
 * picked picture in place of the logo, a typed name in place of HushGram (trimmed, one line,
 * capped, blank meaning HushGram), a picture that's gone or broken falling back to HushGram's
 * logo, the picture kept across a restart, and Reset putting both back. The version line stays.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SuppressWarnings("deprecation")
public class SettingsHeaderLookTest {
    private static final Uri DOCUMENT = Uri.parse("content://test-documents/logo.png");

    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
        Settings.SETTINGS_BLACK_LOOK.resetToDefault();
        forgetEverything();
    }

    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        PauseForTests.resume();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        Settings.SETTINGS_BLACK_LOOK.resetToDefault();
        forgetEverything();
        SettingsEntry.onClosedByUser();
    }

    private static void forgetEverything() {
        Settings.SETTINGS_HEADER_NAME.resetToDefault();
        Settings.SETTINGS_HEADER_LOGO.resetToDefault();
        SettingsHeader.forgetPicture();
        for (File file : new File[]{copy(), partial(), HeaderPicture.file(app())}) {
            if (file.exists()) assertTrue(file.delete());
        }
    }

    private static Context app() {
        return RuntimeEnvironment.getApplication();
    }

    private static File copy() {
        return SettingsHeader.pictureFile(app());
    }

    private static File partial() {
        return new File(copy().getPath() + ".part");
    }

    /** A [width] by [height] picture all [color], as the bytes of a PNG file. */
    private static byte[] picture(int width, int height, int color) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes));
        return bytes.toByteArray();
    }

    /** The header drawn on its own, as the page draws it. */
    private static View header() {
        Context context = app();
        View view = new SettingsHeader(context).onCreateView(new FrameLayout(context));
        int width = Math.round(320 * context.getResources().getDisplayMetrics().density);
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, width, view.getMeasuredHeight());
        return view;
    }

    private static String nameIn(View header) {
        return ((TextView) header.findViewWithTag(SettingsHeader.NAME)).getText().toString();
    }

    private static Drawable logoIn(View header) {
        return ((ImageView) header.findViewWithTag(SettingsHeader.ICON)).getDrawable();
    }

    private void open() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.HIDE_ADS);
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        finish();
    }

    private static void finish() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
    }

    /** [text] without the direction marks L10n.isolate puts around a name. */
    private static String bare(CharSequence text) {
        StringBuilder kept = new StringBuilder();
        for (int at = 0; at < text.length(); at++) {
            char c = text.charAt(at);
            if (c < 0x2066 || c > 0x2069) kept.append(c);
        }
        return kept.toString();
    }

    private static int indexIn(PreferenceGroup group, Preference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            if (group.getPreference(i) == row) return i;
        }
        return -1;
    }

    /** The page's own header row, drawn by the page's adapter. */
    private View pageHeader() {
        Preference header = page.getPreferenceScreen().findPreference(SettingsHeader.KEY);
        assertNotNull("the header shows with Black settings page on", header);
        ListAdapter adapter = page.getPreferenceScreen().getRootAdapter();
        for (int i = 0; i < adapter.getCount(); i++) {
            if (adapter.getItem(i) == header) return adapter.getView(i, null, new FrameLayout(controller.get()));
        }
        throw new AssertionError("the header isn't on the page");
    }

    /** The page's header row drawn again into [drawn], the view the list hands back after a change. */
    private View pageHeaderAgain(View drawn) {
        Preference header = page.getPreferenceScreen().findPreference(SettingsHeader.KEY);
        ListAdapter adapter = page.getPreferenceScreen().getRootAdapter();
        for (int i = 0; i < adapter.getCount(); i++) {
            if (adapter.getItem(i) == header) return adapter.getView(i, drawn, new FrameLayout(controller.get()));
        }
        throw new AssertionError("the header isn't on the page");
    }

    @Test public void itStartsOnHushGramsLogoAndName() {
        assertEquals("", Settings.SETTINGS_HEADER_NAME.defaultValue);
        assertEquals(SettingsHeader.Logo.HUSHGRAM, Settings.SETTINGS_HEADER_LOGO.defaultValue);
        assertEquals("HushGram", SettingsHeader.name());
        assertEquals(SettingsHeader.Logo.HUSHGRAM, SettingsHeader.shownLogo(app()));
        View header = header();
        assertEquals("HushGram", nameIn(header));
        assertNotNull(logoIn(header));
        TextView version = header.findViewWithTag(SettingsHeader.VERSION);
        assertTrue(version.getText().toString(), version.getText().toString().startsWith("Version "));
    }

    /** The header made and laid out on its own at [width] px, in the direction asked for. */
    private static View laidOut(Context context, int width, boolean rtl) {
        View view = new SettingsHeader(context).onCreateView(new FrameLayout(context));
        view.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, width, view.getMeasuredHeight());
        return view;
    }

    /** [child]'s bounds in [root]'s own coordinates. */
    private static Rect within(View root, View child) {
        int left = 0, top = 0;
        for (View at = child; at != root; at = (View) at.getParent()) {
            left += at.getLeft();
            top += at.getTop();
        }
        return new Rect(left, top, left + child.getWidth(), top + child.getHeight());
    }

    /**
     * #970: one compact row on a phone 1080 px wide at density 2.625, left to right and right to
     * left. The logo sits at the start, lined up with the cards' text below, centred on the name and
     * the version line beside it, and the whole header stays under 80 dp tall. A long name of your
     * own stays on its one line.
     */
    @Test @Config(qualifiers = "en-rUS-w411dp-h891dp-420dpi")
    public void theLogoSitsAtTheStartOfACompactRow() {
        Context context = app();
        int flags = context.getApplicationInfo().flags;
        context.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        try {
            float density = context.getResources().getDisplayMetrics().density;
            assertEquals(2.625f, density, 0.001f);
            int width = 1080;
            int side = Math.round(SettingsHeader.sideDp(ScreenColors.current()) * density);
            for (boolean rtl : new boolean[]{false, true}) {
                String label = rtl ? "right to left" : "left to right";
                View header = laidOut(context, width, rtl);
                ImageView icon = header.findViewWithTag(SettingsHeader.ICON);
                TextView name = header.findViewWithTag(SettingsHeader.NAME);
                TextView version = header.findViewWithTag(SettingsHeader.VERSION);
                Rect logo = within(header, icon);
                Rect named = within(header, name);
                Rect text = within(header, (View) name.getParent());
                Rect versioned = within(header, version);
                assertEquals(label + ": a 44 dp logo", Math.round(SettingsHeader.LOGO_DP * density), logo.width());
                int gap = Math.round(SettingsHeader.LOGO_GAP_DP * density);
                if (rtl) {
                    assertEquals(label + ": the logo at the start, on the right", width - side, logo.right);
                    assertEquals(label + ": the name to its left", logo.left - gap, named.right);
                    assertEquals(label + ": its text from the start", name.getWidth(), name.getLayout().getLineRight(0), 1f);
                } else {
                    assertEquals(label + ": the logo at the start, on the left", side, logo.left);
                    assertEquals(label + ": the name to its right", logo.right + gap, named.left);
                    assertEquals(label + ": its text from the start", 0f, name.getLayout().getLineLeft(0), 1f);
                }
                assertEquals(label + ": the logo centred on the text beside it",
                        text.exactCenterY(), logo.exactCenterY(), 2 * density);
                assertTrue(label + ": the version under the name", versioned.top >= named.bottom);
                assertEquals(label + ": the name on one line", 1, name.getLineCount());
                assertEquals(label + ": HushGram whole", 0, name.getLayout().getEllipsisCount(0));
                assertTrue(label + ": the version on two lines at most", version.getLineCount() <= 2);
                for (int line = 0; line < version.getLineCount(); line++) {
                    assertEquals(label + ": the version never cut short", 0, version.getLayout().getEllipsisCount(line));
                }
                assertTrue(label + ": under 80 dp tall, not " + header.getHeight() / density + " dp",
                        header.getHeight() < 80 * density);
            }

            int height = laidOut(context, width, false).getHeight();
            Settings.SETTINGS_HEADER_NAME.save("WWWWWWWWWWWWWWWWWWWWWWWW");
            View header = laidOut(context, width, false);
            TextView name = header.findViewWithTag(SettingsHeader.NAME);
            assertEquals("a long name stays on one line", 1, name.getLineCount());
            assertTrue("and ends in an ellipsis", name.getLayout().getEllipsisCount(0) > 0);
            assertEquals("the header no taller for it", height, header.getHeight());
        } finally {
            context.getApplicationInfo().flags = flags;
        }
    }

    @Test public void aBlankNameShowsHushGram() {
        Settings.SETTINGS_HEADER_NAME.save("");
        assertEquals("HushGram", SettingsHeader.name());
        Settings.SETTINGS_HEADER_NAME.save("   \n\t  ");
        assertEquals("only spaces is blank too", "HushGram", SettingsHeader.name());
        assertEquals("HushGram", nameIn(header()));
    }

    @Test public void aTypedNameIsTrimmedToOneLineAndCapped() {
        assertEquals("My Gram", SettingsHeader.cleanName("  My \n  Gram  "));
        assertEquals("", SettingsHeader.cleanName(null));
        assertEquals(24, SettingsHeader.MAX_NAME);
        String longName = "abcdefghij abcdefghij abcdefghij abcdefghij";
        assertEquals("cut at 24 characters", longName.substring(0, 24), SettingsHeader.cleanName(longName));
        assertEquals("a cut that lands on a space drops it", "abcdefghijk abcdefghijk",
                SettingsHeader.cleanName("abcdefghijk abcdefghijk xyz"));

        Settings.SETTINGS_HEADER_NAME.save("  Gram   Two ");
        assertEquals("Gram Two", SettingsHeader.name());
        View header = header();
        assertEquals("Gram Two", nameIn(header));
        TextView version = header.findViewWithTag(SettingsHeader.VERSION);
        assertTrue("the version line stays", version.getText().toString().startsWith("Version "));
    }

    @Test public void instagramsIconCanTakeTheLogosPlace() {
        Settings.SETTINGS_HEADER_LOGO.save(SettingsHeader.Logo.INSTAGRAM);
        assertEquals(SettingsHeader.Logo.INSTAGRAM, SettingsHeader.shownLogo(app()));
        assertNotNull(logoIn(header()));
        assertEquals("HushGram", nameIn(header()));
    }

    @Test public void aPickedPictureIsShrunkKeptAndShownAfterARestart() throws Exception {
        SettingsHeader.keepPicture(app(), new ByteArrayInputStream(picture(2000, 1000, Color.RED)));
        assertEquals(SettingsHeader.Logo.PICTURE, Settings.SETTINGS_HEADER_LOGO.savedValue());
        assertTrue(copy().isFile());
        assertFalse("nothing left half written", partial().exists());
        assertFalse("the Home header's picture is untouched", HeaderPicture.file(app()).exists());
        Bitmap kept = BitmapFactory.decodeFile(copy().getPath());
        assertEquals(256, kept.getWidth());
        assertEquals(128, kept.getHeight());

        // A restart keeps nothing in memory: the saved choice and the file are all there is.
        SettingsHeader.forgetPicture();
        assertEquals(SettingsHeader.Logo.PICTURE, SettingsHeader.shownLogo(app()));
        Drawable drawn = logoIn(header());
        assertTrue(String.valueOf(drawn), drawn instanceof BitmapDrawable);
        assertEquals(256, ((BitmapDrawable) drawn).getBitmap().getWidth());
        assertEquals(Color.RED, ((BitmapDrawable) drawn).getBitmap().getPixel(10, 10));
    }

    @Test public void aMissingOrBrokenPictureFallsBackToHushGramsLogo() throws Exception {
        Settings.SETTINGS_HEADER_LOGO.save(SettingsHeader.Logo.PICTURE);
        assertEquals("no copy", SettingsHeader.Logo.HUSHGRAM, SettingsHeader.shownLogo(app()));
        assertNotNull(logoIn(header()));

        Files.write(copy().toPath(), "not a picture".getBytes(StandardCharsets.UTF_8));
        assertEquals("a copy that won't decode", SettingsHeader.Logo.HUSHGRAM, SettingsHeader.shownLogo(app()));
        Drawable drawn = logoIn(header());
        assertNotNull(drawn);
        assertFalse("not a broken picture",
                drawn instanceof BitmapDrawable && ((BitmapDrawable) drawn).getBitmap().getPixel(0, 0) == Color.RED);
        assertEquals("the choice stays for when a picture comes back",
                SettingsHeader.Logo.PICTURE, Settings.SETTINGS_HEADER_LOGO.savedValue());
    }

    @Test public void aFileThatIsntAPictureIsTurnedDownAndTheLogoStays() throws Exception {
        Settings.SETTINGS_HEADER_LOGO.save(SettingsHeader.Logo.INSTAGRAM);
        try {
            SettingsHeader.keepPicture(app(), new ByteArrayInputStream("nope".getBytes(StandardCharsets.UTF_8)));
            fail("not a picture");
        } catch (HeaderPicture.Refused refused) {
            assertEquals(HeaderPicture.Refusal.NOT_A_PICTURE, refused.reason);
        }
        assertEquals(SettingsHeader.Logo.INSTAGRAM, Settings.SETTINGS_HEADER_LOGO.savedValue());
        assertFalse(copy().exists());
        assertFalse(partial().exists());
    }

    @Test public void resetPutsTheLogoAndTheNameBack() throws Exception {
        Settings.SETTINGS_HEADER_NAME.save("Mine");
        SettingsHeader.keepPicture(app(), new ByteArrayInputStream(picture(100, 100, Color.BLUE)));
        assertTrue(copy().isFile());

        assertTrue(SettingsHeader.reset(app()));
        assertEquals("", Settings.SETTINGS_HEADER_NAME.savedValue());
        assertEquals(SettingsHeader.Logo.HUSHGRAM, Settings.SETTINGS_HEADER_LOGO.savedValue());
        assertFalse("the picture's copy goes too", copy().exists());
        assertEquals("HushGram", SettingsHeader.name());
        assertEquals(SettingsHeader.Logo.HUSHGRAM, SettingsHeader.shownLogo(app()));
    }

    @Test public void theNameIsBackedUpAndTheLogoStaysOnThePhone() {
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.SETTINGS_HEADER_NAME.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.SETTINGS_HEADER_LOGO.key));
        assertTrue(ConfigurationBackup.textAllowed(Settings.SETTINGS_HEADER_NAME, "Gram Two"));
        assertFalse("the row never saves this", ConfigurationBackup.textAllowed(Settings.SETTINGS_HEADER_NAME, " Gram\nTwo"));
    }

    @Test public void theRowsFollowTheLookSwitchesAndYourPictureOpensThePicker() throws Exception {
        open();
        Preference logo = page.findPreference(Settings.SETTINGS_HEADER_LOGO.key);
        Preference name = page.findPreference(Settings.SETTINGS_HEADER_NAME.key);
        Preference reset = page.findPreference(HushgramPreferenceFragment.RESET_SETTINGS_HEADER_KEY);
        assertNotNull(logo);
        PreferenceGroup entry = (PreferenceGroup) logo.getParent();
        assertEquals("Settings entry", entry.getTitle().toString());
        // Material 3 switches (#923) is the last of the look switches.
        int look = indexIn(entry, page.findPreference(Settings.SETTINGS_MATERIAL_SWITCHES.key));
        assertTrue(look >= 0);
        assertEquals(indexIn(entry, page.findPreference(Settings.SETTINGS_INSTAGRAM_LOOK.key)) + 1, look);
        assertEquals("right under the look switches", look + 1, indexIn(entry, logo));
        assertEquals(look + 2, indexIn(entry, name));
        assertEquals(look + 3, indexIn(entry, reset));

        ListPreference logos = (ListPreference) logo;
        assertEquals("Settings page logo", logos.getTitle().toString());
        List<String> entries = new ArrayList<>();
        for (CharSequence choice : logos.getEntries()) entries.add(choice.toString());
        assertEquals(Arrays.asList("HushGram's logo", "Instagram's icon", "Your picture"), entries);
        assertEquals("HUSHGRAM", logos.getValue());
        assertEquals("HushGram's logo shows at the top of this page.", logos.getSummary().toString());
        assertEquals("Settings page name", name.getTitle().toString());
        assertEquals("The top of HushGram's main page says HushGram.", name.getSummary().toString());
        assertEquals("Reset the settings page header", reset.getTitle().toString());

        // Your picture opens the picker and changes nothing until a picture comes back.
        assertFalse(logos.getOnPreferenceChangeListener().onPreferenceChange(logos, "PICTURE"));
        ShadowActivity.IntentForResult picked = Shadows.shadowOf(controller.get()).getNextStartedActivityForResult();
        assertNotNull(picked);
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, picked.intent.getAction());
        assertEquals("image/*", picked.intent.getType());
        assertEquals(SettingsHeader.Logo.HUSHGRAM, Settings.SETTINGS_HEADER_LOGO.savedValue());

        Shadows.shadowOf(controller.get().getContentResolver()).registerInputStream(DOCUMENT,
                new ByteArrayInputStream(picture(600, 600, Color.GREEN)));
        Shadows.shadowOf(controller.get()).receiveResult(picked.intent, Activity.RESULT_OK, new Intent().setData(DOCUMENT));
        finish();
        assertEquals(SettingsHeader.Logo.PICTURE, Settings.SETTINGS_HEADER_LOGO.savedValue());
        assertEquals("PICTURE", logos.getValue());
        assertTrue(copy().isFile());
        assertEquals("Settings page logo set.", ShadowToast.getTextOfLatestToast());
        Drawable drawn = logoIn(pageHeader());
        assertTrue(String.valueOf(drawn), drawn instanceof BitmapDrawable);
        assertEquals(Color.GREEN, ((BitmapDrawable) drawn).getBitmap().getPixel(10, 10));

        // Instagram's icon saves at once.
        assertTrue(logos.getOnPreferenceChangeListener().onPreferenceChange(logos, "INSTAGRAM"));

        reset.getOnPreferenceClickListener().onPreferenceClick(reset);
        finish();
        assertEquals(SettingsHeader.Logo.HUSHGRAM, Settings.SETTINGS_HEADER_LOGO.savedValue());
        assertEquals("HUSHGRAM", logos.getValue());
        assertFalse(copy().exists());
        assertEquals("Settings page header reset.", ShadowToast.getTextOfLatestToast());
    }

    @Test public void aCanceledPickerLeavesTheLogoAsItWas() throws Exception {
        open();
        ListPreference logos = (ListPreference) page.findPreference(Settings.SETTINGS_HEADER_LOGO.key);
        logos.getOnPreferenceChangeListener().onPreferenceChange(logos, "PICTURE");
        ShadowActivity.IntentForResult picked = Shadows.shadowOf(controller.get()).getNextStartedActivityForResult();
        Shadows.shadowOf(controller.get()).receiveResult(picked.intent, Activity.RESULT_CANCELED, null);
        finish();
        assertEquals(SettingsHeader.Logo.HUSHGRAM, Settings.SETTINGS_HEADER_LOGO.savedValue());
        assertEquals("HUSHGRAM", logos.getValue());
        assertFalse(copy().exists());
    }

    @Test public void aTypedNameShowsInTheHeaderAndResetTakesItAway() throws Exception {
        open();
        HushgramPreferenceFragment.SettingsNameRow row =
                (HushgramPreferenceFragment.SettingsNameRow) page.findPreference(Settings.SETTINGS_HEADER_NAME.key);
        // In category view the row sits on Settings entry's own page, so it names the page it changes (#951).
        assertTrue(String.valueOf(row.getDialogMessage()),
                row.getDialogMessage().toString().startsWith("A name of your own at the top of HushGram's main page,"));
        row.showDialog(null);
        AlertDialog dialog = (AlertDialog) row.getDialog();
        row.getEditText().setText("  Quiet   Gram ");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        finish();
        assertFalse(dialog.isShowing());
        assertEquals("Quiet Gram", Settings.SETTINGS_HEADER_NAME.savedValue());
        assertEquals("The top of HushGram's main page says Quiet Gram.", bare(row.getSummary()));
        assertEquals("Quiet Gram", nameIn(pageHeader()));

        Preference reset = page.findPreference(HushgramPreferenceFragment.RESET_SETTINGS_HEADER_KEY);
        reset.getOnPreferenceClickListener().onPreferenceClick(reset);
        finish();
        assertEquals("", Settings.SETTINGS_HEADER_NAME.savedValue());
        assertEquals("The top of HushGram's main page says HushGram.", row.getSummary().toString());
        assertEquals("HushGram", nameIn(pageHeader()));
    }

    /**
     * A header already on screen changes with the rows: after a change the list draws the header
     * again into the view it drew before, so the name and the logo can't be set only when it's made.
     */
    @Test public void aHeaderAlreadyDrawnShowsTheNewNameAndLogo() throws Exception {
        open();
        View shown = pageHeader();
        assertEquals("HushGram", nameIn(shown));

        HushgramPreferenceFragment.SettingsNameRow row =
                (HushgramPreferenceFragment.SettingsNameRow) page.findPreference(Settings.SETTINGS_HEADER_NAME.key);
        row.showDialog(null);
        row.getEditText().setText("  Lane Gram ");
        ((AlertDialog) row.getDialog()).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        SettingsHeader.keepPicture(app(), new ByteArrayInputStream(picture(100, 100, Color.RED)));
        page.headerChanged();
        finish();

        View again = pageHeaderAgain(shown);
        assertTrue("the list's view is drawn again, not made anew", again == shown);
        assertEquals("Lane Gram", nameIn(again));
        Drawable drawn = logoIn(again);
        assertTrue(String.valueOf(drawn), drawn instanceof BitmapDrawable);
        assertEquals(Color.RED, ((BitmapDrawable) drawn).getBitmap().getPixel(10, 10));

        Preference reset = page.findPreference(HushgramPreferenceFragment.RESET_SETTINGS_HEADER_KEY);
        reset.getOnPreferenceClickListener().onPreferenceClick(reset);
        finish();
        again = pageHeaderAgain(shown);
        assertEquals("HushGram", nameIn(again));
        drawn = logoIn(again);
        assertFalse("HushGram's logo again, not the picture",
                drawn instanceof BitmapDrawable && ((BitmapDrawable) drawn).getBitmap().getPixel(10, 10) == Color.RED);
    }
}
