/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.view.View;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** What Phone layout on big screens answers Instagram's width sorting and hinge check, and when it leaves them alone. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class PhoneLayoutTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final BooleanSupplier THROWS = () -> {
        throw new IllegalStateException("settings went away");
    };

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.PHONE_LAYOUT.save(true);
        PhoneLayout.forgetHingeForTests();
        PhoneLayout.forgetNarrowedForTests();
        HookStatus.clear();
    }

    @After
    public void restore() {
        PhoneLayout.forgetHingeForTests();
        PhoneLayout.forgetNarrowedForTests();
        Settings.PHONE_LAYOUT.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** A Fold's inner screen (673 dp) and a tablet (1280 dp) sort as compact; a phone's width stays. */
    @Test
    public void withTheSwitchOnEveryWindowSortsAsAPhone() {
        assertEquals(PhoneLayout.PHONE_WIDTH, PhoneLayout.width(673));
        assertEquals(PhoneLayout.PHONE_WIDTH, PhoneLayout.width(1280));
        assertEquals(PhoneLayout.PHONE_WIDTH, PhoneLayout.width(600));
        assertEquals(411, PhoneLayout.width(411));
        assertEquals(0, PhoneLayout.width(0));
        assertTrue(PhoneLayout.PHONE_WIDTH < 600);
        assertFalse(PhoneLayout.foldable(1));
        assertFalse(PhoneLayout.foldable(0));
        assertTrue(HookStatus.missing(FamilyNames.PHONE_LAYOUT).toString(),
                HookStatus.missing(FamilyNames.PHONE_LAYOUT).isEmpty());
    }

    /** The glass needs the bottom tab bar, which a big screen's layout doesn't have (#582). */
    @Test
    public void theGlassTabBarKeepsAPhoneLayoutOnABigScreen() {
        Settings.PHONE_LAYOUT.resetToDefault();
        Settings.GLASS_TAB_BAR.save(true);
        try {
            assertEquals(PhoneLayout.PHONE_WIDTH, PhoneLayout.width(1280));
            assertFalse(PhoneLayout.foldable(1));
            assertEquals(411, PhoneLayout.width(411));
        } finally {
            Settings.GLASS_TAB_BAR.resetToDefault();
        }
        assertEquals(1280, PhoneLayout.width(1280));
        assertTrue(PhoneLayout.foldable(1));
    }

    /**
     * Opened up, a foldable keeps Instagram's big screen layout with the glass on, where the phone layout
     * stretched across the inner screen (#695). The switch still keeps the phone layout there.
     */
    @Test
    public void theGlassTabBarLeavesAFoldablesBigScreenLayout() {
        Settings.PHONE_LAYOUT.resetToDefault();
        Settings.GLASS_TAB_BAR.save(true);
        shadowOf(RuntimeEnvironment.getApplication().getPackageManager())
                .setSystemFeature(PhoneLayout.HINGE_FEATURE, true);
        try {
            assertEquals(673, PhoneLayout.width(673));
            assertTrue(PhoneLayout.foldable(1));
            assertEquals(411, PhoneLayout.width(411));

            Settings.PHONE_LAYOUT.save(true);
            assertEquals(PhoneLayout.PHONE_WIDTH, PhoneLayout.width(673));
            assertFalse(PhoneLayout.foldable(1));
        } finally {
            Settings.GLASS_TAB_BAR.resetToDefault();
        }
        assertTrue(HookStatus.missing(FamilyNames.PHONE_LAYOUT).toString(),
                HookStatus.missing(FamilyNames.PHONE_LAYOUT).isEmpty());
    }

    @Test
    public void offPausedUnreadyAndThrowingKeepInstagramsAnswer() {
        Settings.PHONE_LAYOUT.resetToDefault();
        assertFalse(Settings.PHONE_LAYOUT.get());
        assertEquals(673, PhoneLayout.width(673));
        assertTrue(PhoneLayout.foldable(1));
        Settings.PHONE_LAYOUT.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(673, PhoneLayout.width(673));
        assertTrue(PhoneLayout.foldable(1));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> {
            assertEquals(673, PhoneLayout.width(673));
            assertTrue(PhoneLayout.foldable(1));
        });
        assertEquals(PhoneLayout.PHONE_WIDTH, PhoneLayout.width(673));

        assertEquals(673, PhoneLayout.width(673, THROWS));
        assertTrue(PhoneLayout.foldable(1, THROWS));
        assertFalse(PhoneLayout.foldable(0, THROWS));
        String missing = HookStatus.missing(FamilyNames.PHONE_LAYOUT).toString();
        assertTrue(missing, missing.contains("'" + PhoneLayout.SWITCH + "'"));
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }

    private static final BooleanSupplier ON = () -> true;
    private static final BooleanSupplier OFF = () -> false;
    private static final BooleanSupplier BIG = () -> true;
    private static final BooleanSupplier SMALL = () -> false;

    /** A tablet turns again with the phone layout on, a phone stays in portrait (#700, #714). */
    @Test
    public void theScreensOwnSizePicksWhetherItTurns() {
        assertTrue(PhoneLayout.rotates(0, ON, BIG));
        assertFalse(PhoneLayout.rotates(0, ON, SMALL));
        assertTrue(PhoneLayout.rotates(1, ON, SMALL));
        assertTrue(PhoneLayout.rotates(1, OFF, SMALL));
        assertFalse(PhoneLayout.rotates(0, OFF, BIG));

        assertFalse(PhoneLayout.rotates(0, ON, THROWS));
        assertTrue(PhoneLayout.rotates(1, ON, THROWS));
        String missing = HookStatus.missing(FamilyNames.PHONE_LAYOUT).toString();
        assertTrue(missing, missing.contains("'" + PhoneLayout.SCREEN + "'"));
    }

    /** Instagram's own sorting: past 599 dp wide and at least 480 dp high, each rounded up. */
    @Test
    public void aBigScreenIsWideAndTall() {
        assertTrue(PhoneLayout.big(2f, 2560, 1600));
        assertTrue(PhoneLayout.big(2f, 1600, 2560));
        assertTrue(PhoneLayout.big(2.625f, 1767, 2208));
        assertFalse(PhoneLayout.big(2.625f, 1080, 2400));
        assertFalse(PhoneLayout.big(2.625f, 2400, 1080));
        assertTrue(PhoneLayout.big(1f, 600, 480));
        assertFalse(PhoneLayout.big(1f, 599, 480));
        assertFalse(PhoneLayout.big(1f, 600, 479));
        assertTrue(PhoneLayout.big(2f, 1199, 959));
        assertFalse(PhoneLayout.big(0f, 2560, 1600));
        assertFalse(PhoneLayout.big(Float.NaN, 2560, 1600));
    }

    /**
     * A foldable's inner screen, 2172x2352 at density 3 (724x784 dp, #1266). Instagram 460's sorting of a whole
     * window's size compares the width itself, and its yes kept every reel in a 9:16 column with black bars at the
     * sides. With the switch on the width it sorts comes back as a phone's, and Instagram's own rounding up of
     * any width it hands back sorts as compact at any density.
     */
    @Test
    public void aFoldablesInnerScreenSortsItsSizeAsAPhone() {
        assertTrue(PhoneLayout.big(3f, 2172, 2352));
        int width = PhoneLayout.widthPixels(3f, 2172);
        assertEquals(PhoneLayout.PHONE_WIDTH * 3, width);
        assertFalse(PhoneLayout.big(3f, width, 2352));
        assertEquals(1080, PhoneLayout.widthPixels(2.625f, 1080));
        for (float density : new float[] {0.75f, 1f, 1.5f, 2f, 2.625f, 2.75f, 3f, 3.5f, 4f}) {
            for (int px = 0; px <= 4000; px++) {
                int sorted = PhoneLayout.widthPixels(density, px, ON);
                boolean phone = Math.ceil(px / density) <= PhoneLayout.PHONE_WIDTH;
                assertTrue(density + "x " + px + " px", phone ? sorted == px : sorted < px && !PhoneLayout.big(density, sorted, px * 2));
                assertTrue(density + "x " + px + " px is the widest phone width",
                        phone || Math.ceil((sorted + 1) / density) > PhoneLayout.PHONE_WIDTH);
            }
        }
        assertTrue(HookStatus.missing(FamilyNames.PHONE_LAYOUT).toString(),
                HookStatus.missing(FamilyNames.PHONE_LAYOUT).isEmpty());

        assertEquals(2172, PhoneLayout.widthPixels(3f, 2172, OFF));
        assertEquals(2172, PhoneLayout.widthPixels(0f, 2172, ON));
        assertEquals(2172, PhoneLayout.widthPixels(Float.NaN, 2172, ON));
        Settings.PHONE_LAYOUT.resetToDefault();
        assertEquals(2172, PhoneLayout.widthPixels(3f, 2172));
        assertEquals(2172, PhoneLayout.widthPixels(3f, 2172, THROWS));
        String missing = HookStatus.missing(FamilyNames.PHONE_LAYOUT).toString();
        assertTrue(missing, missing.contains("'" + PhoneLayout.SWITCH + "'"));
    }

    /** Robolectric's default screen is a phone, so it stays in portrait with the switch on. */
    @Test
    public void aPhoneStaysInPortrait() {
        assertFalse(PhoneLayout.rotates(0));
        assertTrue(PhoneLayout.rotates(1));
        Settings.PHONE_LAYOUT.resetToDefault();
        assertFalse(PhoneLayout.rotates(0));
    }

    /** A tablet sized screen turns with the switch on. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    public void aTabletTurnsWithTheSwitchOn() {
        assertTrue(PhoneLayout.rotates(0));
        Settings.PHONE_LAYOUT.resetToDefault();
        assertFalse(PhoneLayout.rotates(0));
        assertTrue(HookStatus.missing(FamilyNames.PHONE_LAYOUT).toString(),
                HookStatus.missing(FamilyNames.PHONE_LAYOUT).isEmpty());
    }

    /**
     * A tablet whose window grew from a phone's size to its own while a reel played. Instagram's Reels viewer lays
     * every reel out again at the new size when its big screen check says yes, and on no lays out again only the
     * reel on screen, from the size it saved for that reel. The phone layout keeps that check at no, so the reel kept
     * its phone-size box in the wider window; through {@link PhoneLayout#resized} it fills the new width.
     */
    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    public void aReelPlayingAsTheWindowGrowsFillsTheNewWidth() {
        FrameLayout viewer = new FrameLayout(RuntimeEnvironment.getApplication());
        View reel = new View(RuntimeEnvironment.getApplication());
        viewer.addView(reel, new FrameLayout.LayoutParams(0, 0));
        viewer.addOnLayoutChangeListener(new ReelsViewer(reel));

        layOut(viewer, 1080, 2117);
        assertEquals("a phone's window", 1080, reel.getWidth());
        assertEquals(2117, reel.getHeight());

        layOut(viewer, 1600, 2253);
        assertEquals("the playing reel fills the grown window", 1600, reel.getWidth());
        assertEquals("and its height", 2253, reel.getHeight());
        assertEquals(1, HookStatus.count(FamilyNames.PHONE_LAYOUT, PhoneLayout.COUNT_RESIZED));

        layOut(viewer, 1080, 2117);
        assertEquals("shrunk back, it fits the phone's window again", 1080, reel.getWidth());
    }

    /** Instagram's own answer while the switch is off, nothing was ever wider than a phone, or a read throws. */
    @Test
    public void aResizeIsLeftToInstagramWithoutTheSwitchOrABigWindow() {
        assertTrue(PhoneLayout.resized(1, OFF, ON));
        assertFalse(PhoneLayout.resized(0, OFF, ON));
        assertFalse(PhoneLayout.resized(0, ON, OFF));
        assertTrue(PhoneLayout.resized(0, ON, ON));
        assertFalse(PhoneLayout.resized(0, THROWS, ON));
        assertFalse("Robolectric's phone screen, no window sorted yet", PhoneLayout.resized(0));
        PhoneLayout.width(800);
        assertTrue("a window wider than a phone sorted as one", PhoneLayout.resized(0));
        Settings.PHONE_LAYOUT.resetToDefault();
        assertFalse(PhoneLayout.resized(0));
    }

    /** Two layout passes, the second taking the reel's size the listener set in the first, as the next frame would. */
    private static void layOut(FrameLayout viewer, int width, int height) {
        for (int pass = 0; pass < 2; pass++) {
            viewer.forceLayout();
            viewer.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            viewer.layout(0, 0, width, height);
        }
    }

    /**
     * Instagram's Reels viewer size listener as 460 has it (0Edj.onLayoutChange on 386614099): it records the viewer's
     * size (0Ceq.A01 and A00), lets a change of two pixels or less go, and asks its big screen check (08xo.A0K), which
     * the phone layout keeps at no, with the answer handed to {@link PhoneLayout#resized} as the patch hands it. Yes
     * evicts the saved reel layouts (0Cew's LruCache) and lays every reel out at the new size; no lays out again
     * only the reel on screen, from its saved layout.
     */
    private static final class ReelsViewer implements View.OnLayoutChangeListener {
        private final View reel;
        private int width;
        private int height;
        private int[] saved;

        ReelsViewer(View reel) {
            this.reel = reel;
        }

        @Override
        public void onLayoutChange(View view, int left, int top, int right, int bottom,
                int oldLeft, int oldTop, int oldRight, int oldBottom) {
            int w = right - left;
            int h = bottom - top;
            if (w <= 0 || h <= 0) return;
            if (Math.abs(w - width) <= 2 && Math.abs(h - height) <= 2) return;
            if (saved == null || PhoneLayout.resized(0)) saved = new int[] {w, h};
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) reel.getLayoutParams();
            params.width = saved[0];
            params.height = saved[1];
            reel.setLayoutParams(params);
            width = w;
            height = h;
        }
    }
}
