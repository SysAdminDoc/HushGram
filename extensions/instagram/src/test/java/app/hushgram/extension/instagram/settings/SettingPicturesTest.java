/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.preference.Preference;
import android.preference.SwitchPreference;
import android.preference.TwoStatePreference;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ListAdapter;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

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
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.instagram.settings.pictures.PicturePair;
import app.hushgram.extension.instagram.settings.pictures.Sketches;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.Setting;

/**
 * The help sheet's pictures of what a visual setting changes: each one is a real row on its page with a "?" that
 * opens it, every sketch draws in each look with its two frames different, right to left mirrors it, and a
 * sketch that fails leaves the sheet as it was.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37, qualifiers = "w320dp-h480dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SuppressWarnings("deprecation")
public class SettingPicturesTest {
    /** The pages the sketched rows are on. */
    private static final String[] PAGES = {"Messages", "Feed", "Explore", "Reels", "Stories", "Profiles", "Notifications",
            "Playback", "Layout", "Tab bar", "Liquid glass"};
    private static final String DESCRIPTION = "Home's feed runs behind the bars at the top and bottom of the screen.";

    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private SettingsDialog dialog;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        SettingPictures.forgetFailuresForTests();
    }

    @After public void close() throws Exception {
        closeDialog();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        ScreenColors.shown = null;
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        DescriptionInfo.searching = false;
        Settings.GLASS_TAB_BAR.resetToDefault();
        Settings.GLASS_TAB_BAR_LIQUID.resetToDefault();
        Settings.DESCRIPTIONS_BEHIND_INFO.resetToDefault();
        Settings.DOWNLOAD_BUTTON_ON_STORIES.resetToDefault();
        SettingPictures.forgetFailuresForTests();
        SettingsEntry.onClosedByUser();
    }

    private void openDialog() throws Exception {
        Settings.CATEGORY_PAGES.save(true);
        Settings.CATEGORY_OWN_PAGE.save(true);
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        dialog = new SettingsDialog();
        dialog.show(controller.get().getFragmentManager(), "pictures");
        controller.get().getFragmentManager().executePendingTransactions();
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
        page = (HushgramPreferenceFragment) dialog.getChildFragmentManager().findFragmentById(SettingsDialog.CONTAINER_ID);
        layoutPage();
    }

    private void closeDialog() {
        if (dialog != null) dialog.dismissAllowingStateLoss();
        if (controller != null) controller.close();
        dialog = null;
        controller = null;
        ShadowAlertDialog.reset();
    }

    private void layoutPage() {
        ShadowLooper.idleMainLooper();
        View root = dialog.getView();
        root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 320, 480);
        ShadowLooper.idleMainLooper();
    }

    /** Opens [title]'s own page from the main page's list. */
    private void openPage(String title) {
        android.preference.PreferenceScreen screen = page.getPreferenceScreen();
        HushgramPreferenceFragment.Heading heading = null;
        for (int i = 0; i < screen.getPreferenceCount() && heading == null; i++) {
            Preference item = screen.getPreference(i);
            if (item.getKey() != null && item.getKey().startsWith(HushgramPreferenceFragment.CATEGORY_ROW_KEY)
                    && title.contentEquals(item.getTitle())) heading = (HushgramPreferenceFragment.Heading) item;
        }
        assertNotNull("no row for " + title, heading);
        assertTrue(heading.getOnPreferenceClickListener().onPreferenceClick(heading));
        ShadowLooper.idleMainLooper();
        layoutPage();
        assertEquals(heading.getKey(), page.currentPage());
    }

    private void leavePage() {
        assertTrue("Back leaves the page", page.closeCategory());
        layoutPage();
    }

    /** Every row the shown page draws, in order. */
    private List<Preference> drawnRows() {
        ListAdapter adapter = page.getPreferenceScreen().getRootAdapter();
        List<Preference> rows = new ArrayList<>();
        for (int i = 0; i < adapter.getCount(); i++) rows.add((Preference) adapter.getItem(i));
        return rows;
    }

    /** [wanted] drawn by the page's own adapter at the test screen's width. */
    private View render(Preference wanted) {
        ListAdapter adapter = page.getPreferenceScreen().getRootAdapter();
        for (int i = 0; i < adapter.getCount(); i++) {
            if (adapter.getItem(i) != wanted) continue;
            View row = adapter.getView(i, null, new FrameLayout(controller.get()));
            row.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            row.layout(0, 0, 320, row.getMeasuredHeight());
            return row;
        }
        throw new AssertionError("not on the page: " + wanted.getTitle());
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

    private static boolean badged(TextView title) {
        Drawable end = title.getCompoundDrawablesRelative()[2];
        return end instanceof DescriptionInfo.Mark || end instanceof DescriptionInfo.Beside;
    }

    /**
     * With the descriptions shown under the titles, as the tests start: each sketched row is a real setting on
     * its page with a "?" that opens its picture over its text, and the other switches stay as they were.
     */
    @Test public void everyPictureIsARealRowOnItsPageWithAQuestionMarkThatOpensIt() throws Exception {
        assertFalse(Settings.DESCRIPTIONS_BEHIND_INFO.savedValue());
        Settings.GLASS_TAB_BAR.save(true);
        // Where story buttons sit rests until a story button is on (#1012).
        Settings.DOWNLOAD_BUTTON_ON_STORIES.save(true);
        Set<String> found = new TreeSet<>();
        Set<String> opened = new TreeSet<>();
        int plain = 0;
        // The corners and the Material look rest while the liquid pill is on, and Search in the pill needs it.
        for (boolean liquid : new boolean[]{false, true}) {
            Settings.GLASS_TAB_BAR_LIQUID.save(liquid);
            openDialog();
            for (String title : PAGES) {
                openPage(title);
                for (Preference row : drawnRows()) {
                    String key = row.getKey();
                    if (key == null || row.getTitle() == null) continue;
                    if (!SettingPictures.has(key)) {
                        if (!(row instanceof TwoStatePreference) || TextUtils.isEmpty(row.getSummary())) continue;
                        // A greyed-out switch shows what to turn on first, so its own lines are behind a ?.
                        if (ScreenColors.restingLine(row) != row.getSummary()) continue;
                        TextView name = render(row).findViewById(android.R.id.title);
                        assertFalse(title + ": " + row.getTitle() + " has no picture, so no ? with the lines shown",
                                badged(name));
                        plain++;
                        continue;
                    }
                    assertNotNull(key + " is a setting", Setting.getSettingFromPath(key));
                    found.add(key);
                    // A greyed-out row keeps its "?" too: the picture shows what turning its parent off gives.
                    View view = render(row);
                    TextView name = view.findViewById(android.R.id.title);
                    TextView summary = view.findViewById(android.R.id.summary);
                    assertTrue(title + ": " + row.getTitle() + " has its ?", badged(name));
                    // Under a greyed-out row that already says why, the line steps aside or shows the value.
                    if (!TextUtils.isEmpty(row.getSummary()) && (row.isEnabled() || !ScreenColors.sameReasonAsAbove(row))) {
                        assertEquals(row.getTitle() + " keeps its line under the title", View.VISIBLE, summary.getVisibility());
                    }
                    assertFalse("the start of the title is the row's", DescriptionInfo.onMark(name, 1));
                    assertTrue(row.getTitle() + "'s ? takes the tap", press(name, name.getWidth() - 2));
                    ShadowLooper.idleMainLooper();
                    AlertDialog sheet = ShadowAlertDialog.getLatestAlertDialog();
                    assertNotNull(row.getTitle() + "'s ? opens the sheet", sheet);
                    assertSheet(sheet, row.getTitle().toString(),
                            row instanceof TwoStatePreference ? row.getSummary().toString() : help(row));
                    sheet.dismiss();
                    ShadowAlertDialog.reset();
                    opened.add(key);
                }
                leavePage();
            }
            closeDialog();
        }
        assertEquals("every picture's row is on a page", new TreeSet<>(Sketches.keys()), found);
        assertEquals("every picture opens from its row's ?", new TreeSet<>(Sketches.keys()), opened);
        assertTrue("only " + plain + " plain switches checked", plain > 20);
    }

    /**
     * Tab bar corners and Material look rest, greyed, while Liquid glass look is on. Each keeps its "?" with the
     * descriptions shown and behind the badges, its line stays in sight, and the "?" opens its picture: the
     * picture is how a user learns what turning Liquid glass look off would give them.
     */
    @Test public void aSketchedRowGreyedByItsParentKeepsItsQuestionMark() throws Exception {
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        for (boolean behind : new boolean[]{false, true}) {
            Settings.DESCRIPTIONS_BEHIND_INFO.save(behind);
            openDialog();
            openPage("Liquid glass");
            Set<String> greyed = new TreeSet<>();
            for (Preference row : drawnRows()) {
                String key = row.getKey();
                if (!Settings.GLASS_TAB_BAR_MATERIAL.key.equals(key) && !Settings.GLASS_TAB_BAR_CORNERS.key.equals(key)) {
                    continue;
                }
                String name = row.getTitle() + (behind ? " (behind)" : " (shown)");
                assertFalse(name + " rests while Liquid glass look is on", row.isEnabled());
                View view = render(row);
                TextView title = view.findViewById(android.R.id.title);
                assertTrue(name + " keeps its ? while greyed", badged(title));
                assertEquals(name + ": its line says why, in sight", View.VISIBLE,
                        view.findViewById(android.R.id.summary).getVisibility());
                assertFalse("the start of the title is the row's", DescriptionInfo.onMark(title, 1));
                assertTrue(name + "'s ? takes the tap while greyed", press(title, title.getWidth() - 2));
                ShadowLooper.idleMainLooper();
                AlertDialog sheet = ShadowAlertDialog.getLatestAlertDialog();
                assertNotNull(name + "'s ? opens the sheet", sheet);
                assertSheet(sheet, row.getTitle().toString(),
                        row instanceof TwoStatePreference ? row.getSummary().toString() : help(row));
                sheet.dismiss();
                ShadowAlertDialog.reset();
                greyed.add(key);
            }
            assertEquals("both greyed rows checked", 2, greyed.size());
            closeDialog();
        }
    }

    /** The sheet [sheet] for a row titled [title]: its picture between the title and [text], or no text. */
    /** What a row that holds a value has behind its "?" under its picture (#1146), or null for none. */
    private static String help(Preference row) {
        CharSequence help = ValueHelp.of(row);
        return help == null ? null : help.toString();
    }

    private static void assertSheet(AlertDialog sheet, String title, String text) {
        assertEquals(title, HelpSheet.title(sheet).getText().toString());
        View picture = HelpSheet.picture(sheet);
        assertNotNull(title + "'s sheet shows its picture", picture);
        assertTrue(picture instanceof PicturePair);
        assertEquals(View.VISIBLE, picture.getVisibility());
        String said = String.valueOf(picture.getContentDescription());
        assertTrue(title + "'s picture is described: " + said, said.startsWith("Picture: " + title + ", "));
        assertTrue(said.contains(", then "));
        TextView body = HelpSheet.text(sheet);
        ViewGroup column = (ViewGroup) picture.getParent();
        assertSame("the picture sits in the sheet with the text", column, body.getParent());
        assertTrue("under the title", column.indexOfChild(HelpSheet.title(sheet)) < column.indexOfChild(picture));
        assertTrue("over the text", column.indexOfChild(picture) < column.indexOfChild(body));
        if (text == null) {
            assertEquals(title + ": a row of choices has no text of its own", View.GONE, body.getVisibility());
        } else {
            assertEquals(View.VISIBLE, body.getVisibility());
            assertEquals(text, body.getText().toString());
        }
    }

    private FrameLayout parent() {
        controller = Robolectric.buildActivity(Activity.class).setup();
        FrameLayout parent = new FrameLayout(controller.get());
        controller.get().setContentView(parent);
        return parent;
    }

    private static View bind(SwitchPreference row, FrameLayout parent) {
        View view = row.getView(null, parent);
        view.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        return view;
    }

    /** Behind the "?" as before, with the picture over the text; a search shows the row as Android drew it. */
    @Test public void aSketchedSwitchKeepsItsQuestionMarkEitherWay() {
        FrameLayout parent = parent();
        SwitchPreference row = HushgramPreferenceFragment.toggle(controller.get(), Settings.FULL_SCREEN_HOME,
                "Full screen Home", DESCRIPTION);
        row.setPersistent(false);

        View shown = bind(row, parent);
        assertTrue("a ? with the descriptions shown", badged(shown.findViewById(android.R.id.title)));
        assertEquals(View.VISIBLE, shown.findViewById(android.R.id.summary).getVisibility());

        Settings.DESCRIPTIONS_BEHIND_INFO.save(true);
        View behind = bind(row, parent);
        TextView title = behind.findViewById(android.R.id.title);
        assertTrue(badged(title));
        assertEquals("the description goes behind it", View.GONE, behind.findViewById(android.R.id.summary).getVisibility());
        assertTrue(press(title, title.getWidth() - 2));
        AlertDialog sheet = ShadowAlertDialog.getLatestAlertDialog();
        assertSheet(sheet, "Full screen Home", DESCRIPTION);
        assertEquals("Picture: Full screen Home, Off, then On",
                HelpSheet.picture(sheet).getContentDescription().toString());
        PicturePair pair = (PicturePair) HelpSheet.picture(sheet);
        assertEquals("Off", pair.firstLabel().getText().toString());
        assertEquals("On", pair.secondLabel().getText().toString());
        sheet.dismiss();

        Settings.DESCRIPTIONS_BEHIND_INFO.save(false);
        DescriptionInfo.searching = true;
        View searched = bind(row, parent);
        assertFalse("a search shows the row as Android drew it", badged(searched.findViewById(android.R.id.title)));
        assertEquals(View.VISIBLE, searched.findViewById(android.R.id.summary).getVisibility());
    }

    /** A row with no picture: no "?" with the descriptions shown, and its sheet is the title and the text. */
    @Test public void aRowWithNoPictureIsAsBefore() {
        FrameLayout parent = parent();
        assertFalse(SettingPictures.has(Settings.HIDE_MENU_ROW.key));
        assertFalse(SettingPictures.has(null));
        SwitchPreference row = HushgramPreferenceFragment.toggle(controller.get(), Settings.HIDE_MENU_ROW,
                "Hide the HushGram row", DESCRIPTION);
        row.setPersistent(false);
        View view = bind(row, parent);
        TextView title = view.findViewById(android.R.id.title);
        assertNull("no ?", title.getCompoundDrawablesRelative()[2]);
        assertNotEquals(DescriptionInfo.TAG, title.getTag());
        assertEquals(View.VISIBLE, view.findViewById(android.R.id.summary).getVisibility());

        AlertDialog sheet = DescriptionInfo.show(controller.get(), "Hide the HushGram row", DESCRIPTION,
                Settings.HIDE_MENU_ROW.key);
        assertNull("no picture", HelpSheet.picture(sheet));
        assertEquals(DESCRIPTION, HelpSheet.text(sheet).getText().toString());
        assertEquals(View.VISIBLE, HelpSheet.text(sheet).getVisibility());
        sheet.dismiss();
        AlertDialog plain = DescriptionInfo.show(controller.get(), "Hide the HushGram row", DESCRIPTION);
        assertNull("the old way in shows none", HelpSheet.picture(plain));
        plain.dismiss();
    }

    /** [sketch]'s frame, [on] or off, as a phone 168 px wide. */
    private static Bitmap frame(Sketches.Sketch sketch, boolean on, PicturePair.Palette palette,
                                PicturePair.Icons icons) {
        int width = 168;
        int height = Math.round(PicturePair.phoneHeight(width));
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        PicturePair.drawPhone(new Canvas(bitmap), new RectF(0, 0, width, height), sketch, on, palette, icons);
        return bitmap;
    }

    private static int differing(Bitmap a, Bitmap b) {
        int count = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (distance(a.getPixel(x, y), b.getPixel(x, y)) > 24) count++;
            }
        }
        return count;
    }

    private static int distance(int a, int b) {
        return Math.abs(Color.red(a) - Color.red(b)) + Math.abs(Color.green(a) - Color.green(b))
                + Math.abs(Color.blue(a) - Color.blue(b));
    }

    /** A stand-in for Instagram's tab icons, so the icon path is drawn too. */
    private static PicturePair.Icons fakeIcons() {
        return names -> {
            GradientDrawable icon = new GradientDrawable();
            icon.setShape(GradientDrawable.OVAL);
            icon.setColor(Color.BLACK);
            icon.setSize(24, 24);
            return icon;
        };
    }

    private static View laidOut(View view, int width) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        return view;
    }

    private static Bitmap drawn(View view, int background) {
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(background);
        view.draw(canvas);
        return bitmap;
    }

    /**
     * Every sketch in the page's dark, light and black looks, with Instagram's icons and without: it draws, its
     * frames differ, and the pair as the sheet shows it is saved under build/pictures to look at.
     */
    @Test public void everySketchDrawsInEveryLookAndItsFramesDiffer() throws Exception {
        controller = Robolectric.buildActivity(Activity.class).setup();
        Map<String, ScreenColors> looks = new LinkedHashMap<>();
        looks.put("dark", ScreenColors.DEFAULT);
        looks.put("light", ScreenColors.LIGHT);
        looks.put("black", ScreenColors.BLACK);
        File folder = new File("build/pictures");
        assertTrue(folder.isDirectory() || folder.mkdirs());
        assertTrue("about twenty rows", Sketches.keys().size() >= 20);
        for (String key : Sketches.keys()) {
            Sketches.Sketch sketch = Sketches.of(key);
            assertNotNull(key, sketch);
            for (Map.Entry<String, ScreenColors> look : looks.entrySet()) {
                PicturePair.Palette palette = SettingPictures.palette(look.getValue());
                for (PicturePair.Icons icons : new PicturePair.Icons[]{null, fakeIcons()}) {
                    Bitmap off = frame(sketch, false, palette, icons);
                    Bitmap on = frame(sketch, true, palette, icons);
                    int changed = differing(off, on);
                    assertTrue(key + " in " + look.getKey() + ": off and on differ in " + changed + " px", changed >= 20);
                }
                ScreenColors.shown = look.getValue();
                View pair = SettingPictures.view(controller.get(), key, key);
                assertNotNull(key, pair);
                Bitmap picture = drawn(laidOut(pair, 2 * PicturePair.HALF_DP), look.getValue().rows);
                assertFalse(key + " drew in " + look.getKey(), ((PicturePair) pair).failed());
                try (FileOutputStream png = new FileOutputStream(new File(folder, key + "-" + look.getKey() + ".png"))) {
                    assertTrue(picture.compress(Bitmap.CompressFormat.PNG, 100, png));
                }
            }
        }
    }

    /**
     * Phone pass 15: three switches that change how the app looks opened their ? sheet with no picture. Each has one
     * now, its own: Seek bar on stories isn't Scrub through stories' sketch.
     */
    @Test public void glassMenusSharedPostsAndTheStorySeekBarHavePictures() {
        for (String key : new String[]{"hushgram_glass_menus", "hushgram_ios_shared_post_look", "hushgram_story_seek_bar"}) {
            assertTrue(key + " has a picture", Sketches.keys().contains(key));
        }
        assertNotSame("the seek bar draws its own", Sketches.of("hushgram_story_scrubber").drawer,
                Sketches.of("hushgram_story_seek_bar").drawer);
    }

    /** The changed part is the accent, and everything around it takes the look's own colors. */
    @Test public void thePictureTakesTheLooksColors() {
        PicturePair.Palette dark = SettingPictures.palette(ScreenColors.DEFAULT);
        PicturePair.Palette light = SettingPictures.palette(ScreenColors.LIGHT);
        PicturePair.Palette black = SettingPictures.palette(ScreenColors.BLACK);
        assertEquals(ScreenColors.DEFAULT.accent | 0xff000000, dark.accent);
        assertEquals(ScreenColors.LIGHT.background | 0xff000000, light.screen);
        assertEquals(0xff000000, black.screen);
        assertTrue("a light screen is light", luminance(light.screen) > luminance(dark.screen));
        for (PicturePair.Palette palette : new PicturePair.Palette[]{dark, light, black}) {
            assertNotEquals("quiet blocks show on the screen", palette.screen, palette.block);
            assertNotEquals(palette.block, palette.accent);
            assertTrue("text lines are louder than blocks",
                    Math.abs(luminance(palette.line) - luminance(palette.screen))
                            > Math.abs(luminance(palette.block) - luminance(palette.screen)));
        }
    }

    /** The pixel of a 168 px wide [frame] at ([x], [y]) in the sketch's screen units. */
    private static int pixelAt(Bitmap frame, float x, float y) {
        float scale = frame.getWidth() / (PicturePair.Phone.WIDTH + 6);
        return frame.getPixel(Math.round((3 + x) * scale), Math.round((3 + y) * scale));
    }

    /**
     * Accent color replaces Instagram's blue, so Off draws the parts it colors (the Follow button, a link) in
     * that blue, #0095F6, and On in the color picked instead, in every look.
     */
    @Test public void accentColorOffShowsInstagramsBlue() {
        Sketches.Sketch sketch = Sketches.of(Settings.ACCENT_COLOR.key);
        for (ScreenColors look : new ScreenColors[]{ScreenColors.DEFAULT, ScreenColors.LIGHT, ScreenColors.BLACK}) {
            PicturePair.Palette palette = SettingPictures.palette(look);
            int off = pixelAt(frame(sketch, false, palette, null), 42, 56.5f);
            int on = pixelAt(frame(sketch, true, palette, null), 42, 56.5f);
            assertEquals("Off's Follow button is Instagram's blue", 0xFF0095F6, off);
            assertTrue("On's is another color: " + Integer.toHexString(on), distance(on, 0xFF0095F6) > 120);
            assertTrue("and not a grey: " + Integer.toHexString(on), saturation(on) > 0.4f);
        }
    }

    /** Ring color's first frame draws Instagram's ring gradient through its orange, pink and purple. */
    @Test public void ringColorOffShowsInstagramsGradient() {
        Sketches.Sketch sketch = Sketches.of(Settings.STORY_RING_COLOR.key);
        for (ScreenColors look : new ScreenColors[]{ScreenColors.DEFAULT, ScreenColors.LIGHT}) {
            Bitmap off = frame(sketch, false, SettingPictures.palette(look), null);
            for (int stop : new int[]{0xFFFA7E1E, 0xFFD62976, 0xFF962FBF}) {
                int near = 0;
                for (int y = 0; y < off.getHeight(); y++) {
                    for (int x = 0; x < off.getWidth(); x++) {
                        if (distance(off.getPixel(x, y), stop) < 60) near++;
                    }
                }
                assertTrue("Off's rings hold " + Integer.toHexString(stop) + ": " + near + " px", near >= 10);
            }
        }
    }

    private static float saturation(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        return hsv[1];
    }

    private static double luminance(int color) {
        return 0.2126 * Color.red(color) + 0.7152 * Color.green(color) + 0.0722 * Color.blue(color);
    }

    /** Right to left, the pair reads the other way: what's on the left in LTR is on the right. */
    @Test public void rightToLeftMirrorsThePicture() {
        controller = Robolectric.buildActivity(Activity.class).setup();
        controller.get().getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        String key = "hushgram_glass_tab_bar_side_margin_percent";
        ScreenColors.shown = ScreenColors.DEFAULT;
        int width = 2 * PicturePair.HALF_DP;
        PicturePair ltr = (PicturePair) SettingPictures.view(controller.get(), key, "Side margin");
        PicturePair rtl = (PicturePair) SettingPictures.view(controller.get(), key, "Side margin");
        FrameLayout left = new FrameLayout(controller.get());
        FrameLayout right = new FrameLayout(controller.get());
        left.addView(ltr);
        right.addView(rtl);
        right.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        laidOut(left, width);
        laidOut(right, width);
        assertEquals(View.LAYOUT_DIRECTION_RTL, rtl.frames().getLayoutDirection());
        Bitmap a = drawn(ltr.frames(), ScreenColors.DEFAULT.rows);
        Bitmap b = drawn(rtl.frames(), ScreenColors.DEFAULT.rows);
        int mirrored = 0, same = 0, total = a.getWidth() * a.getHeight();
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (distance(a.getPixel(x, y), b.getPixel(a.getWidth() - 1 - x, y)) > 48) mirrored++;
                if (distance(a.getPixel(x, y), b.getPixel(x, y)) > 48) same++;
            }
        }
        assertTrue("the right to left frames are the mirror image: " + mirrored + " of " + total + " px differ",
                mirrored < total / 100);
        assertTrue("and not the same picture: " + same + " px differ", same > total / 100);
        assertTrue("Off's label is on the right",
                rtl.firstLabel().getLeft() > rtl.secondLabel().getLeft());
        assertTrue(ltr.firstLabel().getLeft() < ltr.secondLabel().getLeft());
    }

    /** A sketch that throws is reported once and hidden; the sheet still shows. */
    @Test public void aSketchThatFailsHidesItselfAndTheSheetStays() {
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        List<Throwable> heard = new ArrayList<>();
        Sketches.Sketch broken = new Sketches.Sketch((phone, on) -> {
            throw new IllegalStateException("a sketch that fails");
        }, null, null);
        PicturePair pair = new PicturePair(controller.get(), broken, SettingPictures.palette(ScreenColors.DEFAULT),
                null, "Off", "On", "Picture: broken, Off, then On", heard::add);
        FrameLayout holder = new FrameLayout(controller.get());
        holder.addView(pair);
        laidOut(holder, 2 * PicturePair.HALF_DP);
        drawn(holder, Color.BLACK);
        assertTrue(pair.failed());
        assertEquals(1, heard.size());
        // It hides once it's on a window, as in the sheet, where what it posts runs.
        controller.get().setContentView(holder);
        ShadowLooper.idleMainLooper();
        assertEquals("the picture hides", View.GONE, pair.getVisibility());
        pair.frames().draw(new Canvas(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)));
        assertEquals("and doesn't try again", 1, heard.size());

        AlertDialog sheet = DescriptionInfo.show(controller.get(), "Full screen Home", DESCRIPTION,
                Settings.FULL_SCREEN_HOME.key);
        assertNotNull(sheet);
        assertTrue(sheet.isShowing());
        assertEquals(DESCRIPTION, HelpSheet.text(sheet).getText().toString());
        sheet.dismiss();
    }
}
