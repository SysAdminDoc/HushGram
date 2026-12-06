/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
import android.view.View;
import android.widget.FrameLayout;

import java.util.Arrays;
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

import app.hushgram.extension.instagram.misc.GlassPreview;
import app.hushgram.extension.instagram.misc.GlassTabBar;
import app.hushgram.extension.instagram.misc.GlassTint;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;

/** The glass tab bar's sample and its refraction slider on the settings page (#391). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class GlassPreviewSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        reset();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }

    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        reset();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }

    private static void reset() {
        Settings.GLASS_TAB_BAR.resetToDefault();
        Settings.GLASS_TAB_BAR_LIQUID.resetToDefault();
        Settings.GLASS_TAB_BAR_MATERIAL.resetToDefault();
        Settings.GLASS_TAB_BAR_REFRACT.resetToDefault();
        Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.resetToDefault();
        Settings.GLASS_TAB_BAR_OPACITY.resetToDefault();
        Settings.GLASS_TAB_BAR_BLUR.resetToDefault();
        Settings.GLASS_TAB_BAR_BLUR_RADIUS.resetToDefault();
        Settings.GLASS_TAB_BAR_TINT.resetToDefault();
        Settings.GLASS_TAB_BAR_TINT_CUSTOM.resetToDefault();
        Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.resetToDefault();
        Settings.GLASS_TAB_BAR_HIDE_OUTLINE.resetToDefault();
    }

    private void open() throws Exception {
        PatchFamily.inBuildForTests = EnumSet.copyOf(Arrays.asList(PatchFamily.GLASS_TAB_BAR));
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }

    private Preference row(String key) {
        return page.getPreferenceScreen().findPreference(key);
    }

    /** Turns the switch at [key] on the way a tap does, so the rows under it hear about it. */
    private void check(String key) {
        ((SwitchPreference) row(key)).setChecked(true);
        ShadowLooper.idleMainLooper();
    }

    @Test public void theRefractionSliderStartsOnTheStandardBendAndSavesWithoutARestart() throws Exception {
        open();
        Preference found = row(Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.key);
        assertTrue(found instanceof HushgramPreferenceFragment.SliderRow);
        HushgramPreferenceFragment.SliderRow slider = (HushgramPreferenceFragment.SliderRow) found;
        assertEquals("Refraction intensity", String.valueOf(slider.getTitle()));
        // Greyed out, the slider names the nearest switch that would wake it, from the bar itself inward.
        assertFalse(slider.isEnabled());
        assertEquals("Turn on Glass tab bar to use this slider.", String.valueOf(slider.getSummary()));
        check(Settings.GLASS_TAB_BAR.key);
        // The standard pill bends too, so the liquid look isn't in the way (#391); the blur starts on.
        assertFalse(Settings.GLASS_TAB_BAR_LIQUID.savedValue());
        assertEquals("Turn on Bend light at the edges to use this slider.", String.valueOf(slider.getSummary()));
        check(Settings.GLASS_TAB_BAR_REFRACT.key);
        assertTrue(slider.isEnabled());
        assertEquals("100% (standard)", String.valueOf(slider.getSummary()));
        assertEquals(100, (int) Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.defaultValue);
        assertEquals(0, slider.valueAt(0));
        assertEquals(200, slider.valueAt(20));
        assertEquals(200, slider.valueAt(99));
        assertFalse(Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.key));

        slider.choose(140);
        ShadowLooper.idleMainLooper();
        assertEquals(140, (int) Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.savedValue());
        assertEquals("140%", String.valueOf(slider.getSummary()));
        Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.save(900);
        assertEquals(200, (int) Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.get());
    }

    @Test public void theTintSliderIsNamedForWhatItDoes() throws Exception {
        open();
        assertEquals("Tint intensity", String.valueOf(row(Settings.GLASS_TAB_BAR_OPACITY.key).getTitle()));
    }

    /** A greyed-out slider says which switch to turn on, in place of a value it can't change. */
    @Test public void aGreyedOutSliderNamesTheSwitchItWaitsOn() throws Exception {
        open();
        HushgramPreferenceFragment.SliderRow tint = (HushgramPreferenceFragment.SliderRow) row(Settings.GLASS_TAB_BAR_OPACITY.key);
        HushgramPreferenceFragment.SliderRow blur = (HushgramPreferenceFragment.SliderRow) row(Settings.GLASS_TAB_BAR_BLUR_RADIUS.key);
        assertFalse(tint.isEnabled());
        assertEquals("Turn on Glass tab bar to use this slider.", String.valueOf(tint.getSummary()));
        assertEquals("the switch two levels up is the one resting",
                "Turn on Glass tab bar to use this slider.", String.valueOf(blur.getSummary()));

        ((SwitchPreference) row(Settings.GLASS_TAB_BAR.key)).setChecked(true);
        ShadowLooper.idleMainLooper();
        assertTrue(tint.isEnabled());
        assertEquals("100% (standard)", String.valueOf(tint.getSummary()));
        assertTrue(blur.isEnabled());
        assertEquals(blur.label(Settings.GLASS_TAB_BAR_BLUR_RADIUS.get()), String.valueOf(blur.getSummary()));

        ((SwitchPreference) row(Settings.GLASS_TAB_BAR_BLUR.key)).setChecked(false);
        ShadowLooper.idleMainLooper();
        assertFalse(blur.isEnabled());
        assertEquals("Turn on Blur behind the tab bar to use this slider.", String.valueOf(blur.getSummary()));
        assertEquals("the tint slider waits on nothing that's off", "100% (standard)", String.valueOf(tint.getSummary()));
    }

    /** A switch that's greyed out itself can't be turned on, so it isn't named even when nothing above it can be. */
    @Test public void aGreyedOutSwitchIsNeverTheOneNamed() throws Exception {
        open();
        HushgramPreferenceFragment.SliderRow blur = (HushgramPreferenceFragment.SliderRow) row(Settings.GLASS_TAB_BAR_BLUR_RADIUS.key);
        // A row with no title can't name its switch. Removing the row wouldn't do it, since the
        // page still finds rows kept for search.
        row(Settings.GLASS_TAB_BAR.key).setTitle("");
        assertFalse(Settings.GLASS_TAB_BAR_BLUR.isAvailable());

        page.updatePreferenceAvailability(blur, Settings.GLASS_TAB_BAR_BLUR_RADIUS);
        assertFalse(blur.isEnabled());
        assertEquals(blur.label(Settings.GLASS_TAB_BAR_BLUR_RADIUS.get()), String.valueOf(blur.getSummary()));
    }

    /** The sample's glass sits on what the bar sits on: black in Instagram's dark theme, white in its light one. */
    @Test @Config(qualifiers = "night") public void theSampleIsDarkGlassInTheDarkTheme() throws Exception {
        open();
        GlassPreviewRow sample = (GlassPreviewRow) row("hushgram_glass_preview");
        GlassPreview view = (GlassPreview) sample.onCreateView(null);
        sample.onBindView(view);
        assertEquals(Color.BLACK, view.base());
    }

    @Test @Config(qualifiers = "notnight") public void theSampleIsLightGlassInTheLightTheme() throws Exception {
        open();
        GlassPreviewRow sample = (GlassPreviewRow) row("hushgram_glass_preview");
        GlassPreview view = (GlassPreview) sample.onCreateView(null);
        sample.onBindView(view);
        assertEquals(Color.WHITE, view.base());
    }

    @Test public void theSampleSitsAboveTheTintSliderAndFollowsIt() throws Exception {
        open();
        Preference sample = row("hushgram_glass_preview");
        assertTrue(sample instanceof GlassPreviewRow);
        assertTrue("above the tint slider", indexOf(sample) < indexOf(row(Settings.GLASS_TAB_BAR_OPACITY.key)));

        View made = ((GlassPreviewRow) sample).onCreateView(null);
        assertTrue(made instanceof GlassPreview);
        GlassPreview view = (GlassPreview) made;
        HushgramPreferenceFragment.SliderRow tint = (HushgramPreferenceFragment.SliderRow) row(Settings.GLASS_TAB_BAR_OPACITY.key);
        tint.live.accept(30);
        assertEquals(30, view.tintPercent());
        assertEquals("the saved value waits for the thumb to lift", 100, (int) Settings.GLASS_TAB_BAR_OPACITY.get());
        tint.live.accept(-1);
        assertEquals(100, view.tintPercent());
    }

    @Test public void theSampleDrawsTheTintTheSliderHolds() throws Exception {
        open();
        GlassPreview view = (GlassPreview) ((GlassPreviewRow) row("hushgram_glass_preview")).onCreateView(null);
        view.setBase(Color.BLACK);
        view.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.live(GlassPreview.TINT, 0);
        view.draw(new Canvas(bitmap));
        assertEquals(0, Color.alpha(view.pillTint()));
        view.live(GlassPreview.TINT, 100);
        view.draw(new Canvas(bitmap));
        int standard = Color.alpha(view.pillTint());
        view.live(GlassPreview.TINT, 150);
        view.draw(new Canvas(bitmap));
        assertTrue(standard > 0);
        assertTrue(Color.alpha(view.pillTint()) > standard);
    }

    /** The sample is the pill alone: round it shows whatever it's drawn on, at any tint and on every redraw. */
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theSampleDrawsNothingBehindThePill() throws Exception {
        open();
        GlassPreview view = (GlassPreview) ((GlassPreviewRow) row("hushgram_glass_preview")).onCreateView(null);
        view.setBase(Color.BLACK);
        view.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        float density = view.getResources().getDisplayMetrics().density;
        float top = (view.getHeight() - GlassPreview.PILL_DP * density) / 2f;
        for (int tint : new int[] {100, 40, 0}) {
            // A color the sample never uses stands in for the card under it.
            bitmap.eraseColor(Color.BLUE);
            view.live(GlassPreview.TINT, tint);
            view.draw(new Canvas(bitmap));
            assertEquals("above the pill", Color.BLUE, bitmap.getPixel(view.getWidth() / 2, Math.round(top / 2f)));
            assertEquals("below the pill", Color.BLUE, bitmap.getPixel(view.getWidth() / 2, Math.round(view.getHeight() - top / 2f)));
            assertEquals("past the pill's round end", Color.BLUE, bitmap.getPixel(1, Math.round(top + 2 * density)));
        }
    }

    /**
     * The sample sits in the card with the rows round it, inside their side padding, with round corners. It
     * used to run from one screen edge to the other and cut the card in two.
     */
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theSampleSitsInsideItsCardLikeTheRowsAroundIt() throws Exception {
        Settings.GLASS_TAB_BAR.save(true);
        open();
        View sample = drawn(row("hushgram_glass_preview"));
        assertTrue(sample instanceof GlassPreview);
        View neighbour = drawn(row(Settings.GLASS_TAB_BAR.key));
        float density = sample.getResources().getDisplayMetrics().density;
        int width = sample.getWidth();
        int side = Math.round(ScreenColors.CARD_SIDE_DP * density);
        int inCard = side + Math.round(4 * density);
        Bitmap shown = picture(sample);
        int middle = sample.getHeight() / 2;
        assertEquals("the page beside the card, left", Color.BLACK, shown.getPixel(side / 2, middle));
        assertEquals("the page beside the card, right", Color.BLACK, shown.getPixel(width - 1 - side / 2, middle));
        int card = picture(neighbour).getPixel(inCard, neighbour.getHeight() / 2);
        assertNotEquals("the rows' card shows on the page", Color.BLACK, card);
        assertEquals("the card between its edge and the sample, left", card, shown.getPixel(inCard, middle));
        assertEquals("the card between its edge and the sample, right", card, shown.getPixel(width - 1 - inCard, middle));
        int start = sample.getPaddingLeft();
        assertEquals("the sample starts where the rows' text does", neighbour.getPaddingLeft(), start);
        assertTrue("clear of the card's edge", start > side);
        assertEquals("the card above the pill, with nothing drawn behind it", card, shown.getPixel(width / 2, sample.getPaddingTop() + 1));
        assertEquals("its full height inside the padding", Math.round(GlassPreview.STAGE_DP * density),
                sample.getHeight() - sample.getPaddingTop() - sample.getPaddingBottom());
    }

    /** [preference]'s row, made and painted the way the list shows it, at 320 dp wide. */
    private View drawn(Preference preference) {
        View made = preference.getView(null, new FrameLayout(controller.get()));
        int width = Math.round(320 * made.getResources().getDisplayMetrics().density);
        made.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        made.layout(0, 0, width, made.getMeasuredHeight());
        return made;
    }

    /** [row] drawn over the black settings page. */
    private static Bitmap picture(View row) {
        Bitmap bitmap = Bitmap.createBitmap(row.getWidth(), row.getHeight(), Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.BLACK);
        row.draw(new Canvas(bitmap));
        return bitmap;
    }

    /** #720: with the Material look on, the sample is the solid pill in the bar's colors, the phone's own on Android 14 and newer. */
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theSampleShowsTheMaterialLook() throws Exception {
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_MATERIAL.save(true);
        open();
        assertNotNull("the Material look has its switch", row(Settings.GLASS_TAB_BAR_MATERIAL.key));
        GlassPreview view = (GlassPreview) ((GlassPreviewRow) row("hushgram_glass_preview")).onCreateView(null);
        view.setBase(Color.BLACK);
        view.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        int[] colors = GlassTabBar.materialColors(view.getContext(), true);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            assertEquals(view.getContext().getColor(android.R.color.system_surface_container_dark), colors[0]);
            assertEquals(view.getContext().getColor(android.R.color.system_secondary_container_dark), colors[1]);
        } else {
            assertArrayEquals(new int[]{0xff211f26, 0xff4a4458}, colors);
        }
        float density = view.getResources().getDisplayMetrics().density;
        float top = (view.getHeight() - GlassPreview.PILL_DP * density) / 2f;
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.BLACK);
        view.draw(new Canvas(bitmap));
        assertEquals("the pill", colors[0], bitmap.getPixel(view.getWidth() * 3 / 4, Math.round(top + 8 * density)));
        // On the first of the five tabs, above its icon.
        int marker = Math.round(view.getWidth() / 10f);
        assertEquals("the marker", colors[1], bitmap.getPixel(marker, Math.round(top + 10 * density)));

        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        bitmap.eraseColor(Color.BLACK);
        view.draw(new Canvas(bitmap));
        assertNotEquals("the liquid look wins", colors[0], bitmap.getPixel(view.getWidth() * 3 / 4, Math.round(top + 8 * density)));
    }

    /**
     * #875: the sample's glass takes the color picked under Tint color, as the bar does: white for light over a dark
     * page, black with no sheen for AMOLED black (frosted white on a light page, #1001), a typed custom color, and
     * Instagram's own while Custom has none.
     * A pick in the list or a color saved under it redraws the sample at once.
     */
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theSampleShowsTheTintPickedAndRedrawsOnAPick() throws Exception {
        Settings.GLASS_TAB_BAR.save(true);
        open();
        GlassPreview view = (GlassPreview) ((GlassPreviewRow) row("hushgram_glass_preview")).onCreateView(null);
        view.setBase(Color.BLACK);
        view.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        float density = view.getResources().getDisplayMetrics().density;
        // Low in the pill, between two tabs and clear of the highlight.
        int x = view.getWidth() * 3 / 4;
        int y = Math.round((view.getHeight() + GlassPreview.PILL_DP * density) / 2f - 5 * density);
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);

        assertEquals(GlassTabBar.tint(Color.BLACK, false, 1f), view.pillTint());
        Settings.GLASS_TAB_BAR_TINT.save(GlassTint.LIGHT);
        bitmap.eraseColor(Color.BLACK);
        view.draw(new Canvas(bitmap));
        assertEquals("light glass on a dark page", GlassTabBar.tint(Color.WHITE, false, 1f), view.pillTint());
        int light = bitmap.getPixel(x, y);
        assertTrue("the pill is light: " + Integer.toHexString(light),
                Color.red(light) > 200 && Color.green(light) > 200 && Color.blue(light) > 200);

        Settings.GLASS_TAB_BAR_TINT.save(GlassTint.AMOLED);
        bitmap.eraseColor(Color.BLACK);
        view.draw(new Canvas(bitmap));
        assertEquals(Color.BLACK, view.pillTint());
        assertEquals("solid black with no sheen", Color.BLACK, bitmap.getPixel(x, y));
        view.setBase(Color.WHITE);
        assertEquals("on a light page AMOLED black is frosted white (#1001)", GlassTabBar.tint(Color.WHITE, false, 1f),
                view.pillTint());
        Settings.GLASS_TAB_BAR_TINT.save(GlassTint.DARK);
        assertEquals("dark gray stays dark gray", GlassTabBar.tint(0xff1c1c1e, false, 1f), view.pillTint());
        view.setBase(Color.BLACK);
        Settings.GLASS_TAB_BAR_TINT.save(GlassTint.AMOLED);

        Settings.GLASS_TAB_BAR_TINT.save(GlassTint.CUSTOM);
        assertEquals("nothing typed, Instagram's glass", GlassTabBar.tint(Color.BLACK, false, 1f), view.pillTint());
        Settings.GLASS_TAB_BAR_TINT_CUSTOM.save("#4A6B82");
        assertEquals(GlassTabBar.tint(0xff4a6b82, false, 1f), view.pillTint());

        ListPreference tint = (ListPreference) row(Settings.GLASS_TAB_BAR_TINT.key);
        org.robolectric.shadows.ShadowView shadow = org.robolectric.Shadows.shadowOf(view);
        shadow.clearWasInvalidated();
        assertTrue(tint.getOnPreferenceChangeListener().onPreferenceChange(tint, GlassTint.DARK.name()));
        assertTrue("a pick redraws the sample", shadow.wasInvalidated());
        Preference custom = row(Settings.GLASS_TAB_BAR_TINT_CUSTOM.key);
        shadow.clearWasInvalidated();
        assertTrue(custom.getOnPreferenceChangeListener().onPreferenceChange(custom, "#FF8A00"));
        assertTrue("a saved color redraws it", shadow.wasInvalidated());
    }

    /**
     * The highlight sits on the tab it marks, and the pill keeps to the middle of its row. The highlight used to
     * sit a quarter of the way along the pill whatever its width, off every tab.
     */
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theHighlightSitsOnTheFirstTabAndThePillIsCentered() throws Exception {
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_MATERIAL.save(true);
        open();
        GlassPreview view = (GlassPreview) ((GlassPreviewRow) row("hushgram_glass_preview")).onCreateView(null);
        view.setBase(Color.BLACK);
        view.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        int[] colors = GlassTabBar.materialColors(view.getContext(), true);
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.BLACK);
        view.draw(new Canvas(bitmap));
        float density = view.getResources().getDisplayMetrics().density;
        // Down the pill three quarters of the way along, clear of the highlight, for its top and bottom edges.
        int column = view.getWidth() * 3 / 4;
        int top = -1;
        int bottom = -1;
        for (int y = 0; y < view.getHeight(); y++) {
            if (bitmap.getPixel(column, y) != colors[0]) continue;
            if (top < 0) top = y;
            bottom = y;
        }
        assertTrue("the pill is drawn", top >= 0);
        // Its ends, across its middle, where the round ends reach furthest.
        int middle = (top + bottom) / 2;
        int left = -1;
        int right = -1;
        for (int x = 0; x < view.getWidth(); x++) {
            int pixel = bitmap.getPixel(x, middle);
            if (pixel != colors[0] && pixel != colors[1]) continue;
            if (left < 0) left = x;
            right = x;
        }
        // The highlight a little below the pill's top edge, above the marks for the tabs.
        int y = top + Math.round(8 * density);
        int markerLeft = -1;
        int markerRight = -1;
        for (int x = 0; x < view.getWidth(); x++) {
            if (bitmap.getPixel(x, y) != colors[1]) continue;
            if (markerLeft < 0) markerLeft = x;
            markerRight = x;
        }
        assertTrue("the highlight is drawn", markerLeft >= 0);
        assertEquals("the pill is as far from either side", left, view.getWidth() - 1 - right, 1);
        float firstTab = left + (right - left) / 10f;
        assertEquals("the highlight is centered on the first of five tabs", firstTab, (markerLeft + markerRight) / 2f, 1.5f);
    }

    /**
     * With the liquid look on, the sample puts Search in a glass circle of its own beside the pill, as the bar does,
     * and Keep Search in the pill takes it back. Flipping either redraws the sample at once.
     */
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theLiquidLookShowsSearchInACircleOfItsOwn() throws Exception {
        Settings.GLASS_TAB_BAR.save(true);
        open();
        GlassPreview view = (GlassPreview) ((GlassPreviewRow) row("hushgram_glass_preview")).onCreateView(null);
        view.setBase(Color.BLACK);
        view.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        float density = view.getResources().getDisplayMetrics().density;
        int middle = view.getHeight() / 2;
        // Where the gap before Search's circle falls, and inside the circle above its icon.
        int gap = Math.round(view.getWidth() - (GlassPreview.PILL_DP + 4) * density);
        int circleX = Math.round(view.getWidth() - GlassPreview.PILL_DP / 2f * density);
        int circleY = Math.round(middle - 18 * density);

        bitmap.eraseColor(Color.BLUE);
        view.draw(new Canvas(bitmap));
        assertNotEquals("one pill to the end", Color.BLUE, bitmap.getPixel(gap, middle));

        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        bitmap.eraseColor(Color.BLUE);
        view.draw(new Canvas(bitmap));
        assertEquals("a gap before Search's circle", Color.BLUE, bitmap.getPixel(gap, middle));
        assertNotEquals("Search's circle", Color.BLUE, bitmap.getPixel(circleX, circleY));

        Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.save(true);
        bitmap.eraseColor(Color.BLUE);
        view.draw(new Canvas(bitmap));
        assertNotEquals("Search back in the pill", Color.BLUE, bitmap.getPixel(gap, middle));

        org.robolectric.shadows.ShadowView shadow = org.robolectric.Shadows.shadowOf(view);
        for (String key : new String[] {Settings.GLASS_TAB_BAR_LIQUID.key, Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.key,
                Settings.GLASS_TAB_BAR_MATERIAL.key}) {
            Preference flipped = row(key);
            shadow.clearWasInvalidated();
            assertTrue(key, flipped.getOnPreferenceChangeListener().onPreferenceChange(flipped, Boolean.FALSE));
            assertTrue("a flip of " + key + " redraws the sample", shadow.wasInvalidated());
        }
    }

    private int indexOf(Preference preference) {
        for (int category = 0; category < page.getPreferenceScreen().getPreferenceCount(); category++) {
            Preference candidate = page.getPreferenceScreen().getPreference(category);
            if (candidate instanceof PreferenceGroup) {
                PreferenceGroup group = (PreferenceGroup) candidate;
                for (int at = 0; at < group.getPreferenceCount(); at++) {
                    if (group.getPreference(at) == preference) return at;
                }
            }
        }
        fail("not on the page: " + preference.getKey());
        return -1;
    }
}
