/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.io.File;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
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
import org.robolectric.util.ReflectionHelpers;

import app.hushgram.extension.instagram.reels.FullScreenBars;
import app.hushgram.extension.instagram.reels.ReelBlurBars;
import app.hushgram.extension.instagram.reels.ReelSeekRoom;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.IntegerSetting;
import app.hushgram.extension.shared.settings.PauseForTests;

/** The colour and size choices Glass tab bar makes from Instagram's bar colour and the screen's width. */
@RunWith(RobolectricTestRunner.class)
public class GlassTabBarTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @After public void resetGlassSettings() {
        GlassTabBar.animationsOnForTests = null;
        Settings.GLASS_TAB_BAR.resetToDefault();
        Settings.GLASS_TAB_BAR_BLUR.resetToDefault();
        Settings.GLASS_TAB_BAR_FLOAT.resetToDefault();
        Settings.GLASS_TAB_BAR_REELS_BEHIND.resetToDefault();
        Settings.GLASS_TAB_BAR_HEIGHT.resetToDefault();
        Settings.GLASS_TAB_BAR_CORNERS.resetToDefault();
        Settings.GLASS_TAB_BAR_LIFT.resetToDefault();
        Settings.GLASS_TAB_BAR_BLUR_RADIUS.resetToDefault();
        Settings.GLASS_TAB_BAR_OPACITY.resetToDefault();
        Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.resetToDefault();
        Settings.GLASS_TAB_BAR_HAPTICS.resetToDefault();
        Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH.resetToDefault();
        Settings.GLASS_TAB_BAR_TAP_SOUND.resetToDefault();
        Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME.resetToDefault();
        Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.resetToDefault();
        Settings.GLASS_TAB_BAR_SLIDE.resetToDefault();
        Settings.GLASS_TAB_BAR_LIQUID.resetToDefault();
        Settings.GLASS_TAB_BAR_KEEP_SIZE.resetToDefault();
        Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.resetToDefault();
        Settings.GLASS_TAB_BAR_HOLD_LENS.resetToDefault();
        Settings.GLASS_TAB_BAR_SHRINK_ON_SCROLL.resetToDefault();
        Settings.GLASS_TAB_BAR_MATERIAL.resetToDefault();
        Settings.GLASS_TAB_BAR_REFRACT.resetToDefault();
        Settings.GLASS_TAB_BAR_TINT.resetToDefault();
        Settings.GLASS_TAB_BAR_TINT_CUSTOM.resetToDefault();
        Settings.GLASS_TAB_BAR_HIDE_OUTLINE.resetToDefault();
        Settings.GLASS_TAB_BAR_SIDE_MARGIN.resetToDefault();
        Settings.GLASS_TAB_BAR_SATURATION.resetToDefault();
        Settings.GLASS_TAB_BAR_STRETCH.resetToDefault();
        GlassTabBar.animationsOnForTests = null;
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        GlassTabBar.resetForTests();
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void nativeGlassHasTwelveDpCornersAndEightDpSelectionWithoutMovingTouches() throws Exception {
        GlassTabBar.animationsOnForTests = false;
        for (int base : new int[]{Color.BLACK, Color.WHITE}) {
            for (boolean floating : new boolean[]{false, true}) {
                for (GlassHeight height : new GlassHeight[]{GlassHeight.STANDARD, GlassHeight.COMPACT}) {
                    for (boolean rtl : new boolean[]{false, true}) {
                        try (GlassHost host = new GlassHost(base, floating, height, rtl, false)) {
                            GlassTabBar.apply(host.activity);
                            host.layout();
                            Rect[] touches = new Rect[host.bar.getChildCount()];
                            for (int i = 0; i < touches.length; i++) {
                                View tab = host.bar.getChildAt(i);
                                touches[i] = new Rect(tab.getLeft(), tab.getTop(), tab.getRight(), tab.getBottom());
                                assertTrue("native tab remains at least 48dp wide", tab.getWidth() >= host.dp(48));
                                assertTrue("compact styling preserves the 48dp touch height", tab.getHeight() >= host.dp(48));
                            }
                            try (Pixels plain = host.background()) {
                                int outer = GlassTabBar.outerPx(host.bar.getWidth(), host.density);
                                int top = host.dp(1) + GlassTabBar.pillInsetPx(height, host.bar.getHeight(), host.dp(1), host.density);
                                RectF drawn = ReflectionHelpers.getField(host.bar.getBackground(), "rect");
                                assertEquals(outer + host.density / 2f, drawn.left, 0.01f);
                                assertEquals(top + host.density / 2f, drawn.top, 0.01f);
                                int corner = plain.bitmap.getPixel(outer + host.dp(3), top + host.dp(6));
                                if (base == Color.BLACK) assertTrue("a 12dp corner fills where an oval did not", Color.red(corner) > 5);
                                else if (floating) assertTrue("light glass has the same corner footprint", Color.alpha(corner) > 200);
                                if (floating && base == Color.BLACK) {
                                    assertEquals("the panel corner remains clear", 0, plain.bitmap.getPixel(outer, top));
                                }
                                for (int index : new int[]{0, touches.length - 1}) {
                                    View selected = host.bar.getChildAt(index);
                                    assertTrue("the host's real click handler still runs", selected.performClick());
                                    try (Pixels active = host.background()) {
                                        RectF slot = ReflectionHelpers.getField(host.bar.getBackground(), "capsule");
                                        int x = Math.round(slot.left) + host.dp(2);
                                        int y = Math.round(slot.top) + host.dp(4);
                                        int before = Color.red(plain.bitmap.getPixel(x, y));
                                        int after = Color.red(active.bitmap.getPixel(x, y));
                                        assertTrue("the selected slot has an 8dp corner", base == Color.BLACK ? after > before + 10 : after < before - 10);
                                        assertEquals(Math.max(outer + host.dp(4), selected.getLeft() - host.dp(4)), slot.left, 0.01f);
                                        assertEquals(top + host.dp(4), slot.top, 0.01f);
                                    }
                                    for (int i = 0; i < touches.length; i++) {
                                        View tab = host.bar.getChildAt(i);
                                        assertEquals("only the clicked native tab is selected", i == index, tab.isSelected());
                                        assertEquals(touches[i], new Rect(tab.getLeft(), tab.getTop(), tab.getRight(), tab.getBottom()));
                                    }
                                    host.capture((base == Color.BLACK ? "dark" : "light") + (floating ? "-floating" : "-inset")
                                            + "-" + height.name().toLowerCase(java.util.Locale.ROOT) + (rtl ? "-rtl" : "-ltr") + "-selected-" + index);
                                }
                            }
                            assertEquals("selection keeps the host's callbacks", 2, host.clicks.get());
                        }
                    }
                }
            }
        }
    }

    /**
     * #720: the Material look draws the pill solid in Material 3's surface container with fully round ends,
     * and the marker on the tab you're on in its secondary container. Below Android 12 those are the
     * baseline colors. It rests while the liquid look is on.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void theMaterialLookIsASolidRoundPillInMaterialColors() throws Exception {
        GlassTabBar.animationsOnForTests = false;
        for (int base : new int[]{Color.BLACK, Color.WHITE}) {
            int[] expected = base == Color.BLACK ? new int[]{0xff211f26, 0xff4a4458} : new int[]{0xfff3edf7, 0xffe8def8};
            try (GlassHost host = new GlassHost(base, true, GlassHeight.STANDARD, false, false)) {
                Settings.GLASS_TAB_BAR_MATERIAL.save(true);
                assertTrue(GlassTabBar.material());
                GlassTabBar.apply(host.activity);
                host.layout();
                try (Pixels plain = host.background()) {
                    RectF drawn = ReflectionHelpers.getField(host.bar.getBackground(), "rect");
                    int middle = plain.bitmap.getPixel(Math.round(drawn.centerX()), Math.round(drawn.centerY()));
                    assertEquals("the pill is solid: " + Integer.toHexString(middle), expected[0], middle);
                    int corner = plain.bitmap.getPixel(Math.round(drawn.left) + host.dp(3), Math.round(drawn.top) + host.dp(6));
                    assertTrue("its ends are fully round: " + Integer.toHexString(corner), Color.alpha(corner) < 0x40);
                }
                assertTrue(host.bar.getChildAt(0).performClick());
                try (Pixels active = host.background()) {
                    RectF slot = ReflectionHelpers.getField(host.bar.getBackground(), "capsule");
                    int marker = active.bitmap.getPixel(Math.round(slot.centerX()), Math.round(slot.centerY()));
                    assertEquals("the marker: " + Integer.toHexString(marker), expected[1], marker);
                }
                host.capture(base == Color.BLACK ? "material-dark" : "material-light");
            }
        }
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_MATERIAL.save(true);
        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        assertFalse("the liquid look wins", GlassTabBar.material());
    }

    /** #720: Android 12 and 13 give the Material look the phone's own tones, and its pill never blurs. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void theMaterialLookTakesThePhonesTonesAndNeverBlurs() {
        GlassTabBar.animationsOnForTests = false;
        Context context = RuntimeEnvironment.getApplication();
        int[] light = GlassTabBar.materialColors(context, false);
        assertEquals(context.getColor(android.R.color.system_neutral1_50), light[0]);
        assertEquals(context.getColor(android.R.color.system_accent2_100), light[1]);
        int[] dark = GlassTabBar.materialColors(context, true);
        assertEquals(GlassTabBar.blend(context.getColor(android.R.color.system_neutral1_900),
                context.getColor(android.R.color.system_neutral1_800), 0.2f), dark[0]);
        assertEquals(context.getColor(android.R.color.system_accent2_700), dark[1]);
        for (boolean material : new boolean[]{false, true}) {
            try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, true)) {
                Settings.GLASS_TAB_BAR_MATERIAL.save(material);
                GlassTabBar.apply(host.activity);
                host.layout();
                assertEquals("blur with the Material look " + (material ? "on" : "off"), !material,
                        (boolean) ReflectionHelpers.getField(host.glass(), "blurWanted"));
            }
        }
    }

    /**
     * #1083: on a phone whose blur draws nothing (an S25 Ultra on Android 17), the pill takes the frosted tint it uses
     * with the blur off rather than a see-through one, and Diagnostics counts it once. Where the blur draws, it stays on.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aPhoneWhoseBlurDrawsNothingGetsTheFrostedTint() {
        GlassTabBar.animationsOnForTests = false;
        try {
            for (boolean draws : new boolean[]{true, false}) {
                BlurCheck.setForTests(draws);
                HookStatus.clear();
                try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, true)) {
                    GlassTabBar.apply(host.activity);
                    host.layout();
                    assertEquals("blur where it draws " + draws, draws,
                            (boolean) ReflectionHelpers.getField(host.glass(), "blurWanted"));
                    String report = HookStatus.report().toString();
                    assertEquals(report, !draws, report.contains(BlurCheck.COUNT_NO_BLUR + " 1"));
                }
            }
        } finally {
            BlurCheck.setForTests(null);
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void unavailableBlurUsesTheSameCornerFootprintAndOffOrPauseKeepsTheNativeBar() throws Exception {
        for (int base : new int[]{Color.BLACK, Color.WHITE}) {
            try (GlassHost host = new GlassHost(base, true, GlassHeight.STANDARD, false, true)) {
                GlassTabBar.apply(host.activity);
                host.layout();
                assertTrue(host.bar.getChildAt(2).performClick());
                try (Pixels pixels = host.background()) {
                    int outer = GlassTabBar.outerPx(host.bar.getWidth(), host.density);
                    int corner = pixels.bitmap.getPixel(outer + host.dp(3), host.dp(7));
                    assertTrue("unsupported blur still paints the rounded surface", Color.alpha(corner) > 200);
                }
                host.capture((base == Color.BLACK ? "dark" : "light") + "-blur-unavailable");
            }
        }
        for (boolean paused : new boolean[]{false, true}) {
            try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.COMPACT, false, false)) {
                Object nativeBackground = host.bar.getBackground();
                Rect padding = new Rect(host.bar.getPaddingLeft(), host.bar.getPaddingTop(), host.bar.getPaddingRight(), host.bar.getPaddingBottom());
                Settings.GLASS_TAB_BAR.save(paused);
                BaseSettings.PAUSED.save(paused);
                if (paused) PauseForTests.pause(HushgramPause.Reason.SWITCH);
                GlassTabBar.apply(host.activity);
                assertSame(nativeBackground, host.bar.getBackground());
                assertEquals(padding, new Rect(host.bar.getPaddingLeft(), host.bar.getPaddingTop(), host.bar.getPaddingRight(), host.bar.getPaddingBottom()));
                assertTrue(host.bar.getChildAt(0).performClick());
                assertEquals(1, host.clicks.get());
                host.capture(paused ? "glass-paused" : "glass-off");
            }
        }
    }

    /**
     * Space under a floating pill makes the bar that much taller and raises the pill and its tabs by it,
     * so neither gets shorter and the room under the pill shows what's behind. Over Instagram's own bar
     * the choice changes nothing.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void spaceUnderAFloatingPillRaisesItWithoutShrinkingIt() throws Exception {
        for (boolean floating : new boolean[]{true, false}) {
            for (GlassLift lift : GlassLift.values()) {
                try (GlassHost host = new GlassHost(Color.BLACK, floating, GlassHeight.STANDARD, false, false)) {
                    Settings.GLASS_TAB_BAR_LIFT.save(lift);
                    GlassTabBar.apply(host.activity);
                    host.layout();
                    int extra = floating ? host.dp(lift.dp) : 0;
                    String where = lift + (floating ? " floating" : " inset");
                    assertEquals(where, host.dp(52) + extra, host.bar.getHeight());
                    for (int i = 0; i < host.bar.getChildCount(); i++) {
                        View tab = host.bar.getChildAt(i);
                        assertEquals(where + ": the tab keeps its height", host.dp(52) - 2 * host.dp(1), tab.getHeight());
                        assertEquals(where + ": the tab sits above the space", host.dp(1), tab.getTop());
                    }
                    try (Pixels pixels = host.background()) {
                        RectF drawn = ReflectionHelpers.getField(host.bar.getBackground(), "rect");
                        assertEquals(where, host.dp(1) + host.density / 2f, drawn.top, 0.01f);
                        assertEquals(where, host.bar.getHeight() - extra - host.dp(1) - host.density / 2f, drawn.bottom, 0.01f);
                        if (extra > 0) {
                            assertEquals(where + ": the space under the pill is clear", 0,
                                    Color.alpha(pixels.bitmap.getPixel(host.bar.getWidth() / 2, host.bar.getHeight() - extra / 2)));
                        }
                    }
                    host.capture("lift-" + lift.name().toLowerCase(java.util.Locale.ROOT) + (floating ? "-floating" : "-inset"));
                }
            }
        }
    }

    /**
     * #197: Blur the bars around a reel asks which bar wears the glass, so it leaves the pill alone,
     * floating or not (#221).
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aBarSaysWhetherItWearsTheGlass() throws Exception {
        for (boolean floating : new boolean[]{true, false}) {
            try (GlassHost host = new GlassHost(Color.BLACK, floating, GlassHeight.STANDARD, false, false)) {
                assertFalse("not restyled yet", GlassTabBar.wearsGlass(host.bar));
                assertFalse(GlassTabBar.wearsFloatingGlass(host.bar));
                GlassTabBar.apply(host.activity);
                assertTrue(GlassTabBar.wearsGlass(host.bar));
                assertEquals(floating, GlassTabBar.wearsFloatingGlass(host.bar));
            }
        }
        assertFalse(GlassTabBar.wearsGlass(null));
        assertFalse(GlassTabBar.wearsFloatingGlass(null));
    }

    /**
     * #258: with Show content behind the tab bar off, Reels stops above the pill, and the bar round it
     * stayed black with Blur the bars around a reel on. A docked pill shows the reel strip there now, and
     * its own colour when there's none. A floating pill has the reel itself behind it.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aDockedPillShowsTheReelStripRoundItself() throws Exception {
        try {
            for (boolean floating : new boolean[]{false, true}) {
                try (GlassHost host = new GlassHost(Color.BLACK, floating, GlassHeight.STANDARD, false, false)) {
                    GlassTabBar.apply(host.activity);
                    host.layout();
                    GlassTabBar.strip = (canvas, left, top, right, bottom) -> {
                        Paint red = new Paint();
                        red.setColor(Color.RED);
                        canvas.drawRect(left, top, right, bottom, red);
                        return true;
                    };
                    try (Pixels pixels = host.background()) {
                        int corner = pixels.bitmap.getPixel(1, 1);
                        if (floating) assertEquals("nothing round a floating pill", 0, Color.alpha(corner));
                        else assertEquals("the strip round a docked pill", Color.RED, corner);
                    }
                    GlassTabBar.strip = (canvas, left, top, right, bottom) -> false;
                    try (Pixels pixels = host.background()) {
                        int corner = pixels.bitmap.getPixel(1, 1);
                        if (floating) assertEquals(0, Color.alpha(corner));
                        else assertEquals("no strip leaves the bar's own colour", Color.BLACK, corner);
                    }
                    // #487: a reel's ambient light goes over the bar's colour round a docked pill.
                    GlassTabBar.glow = (canvas, bar) -> {
                        Paint green = new Paint();
                        green.setColor(Color.GREEN);
                        canvas.drawRect(0, 0, 4, 4, green);
                    };
                    try (Pixels pixels = host.background()) {
                        int corner = pixels.bitmap.getPixel(1, 1);
                        if (floating) assertEquals("no glow round a floating pill", 0, Color.alpha(corner));
                        else assertEquals("the glow over the bar's colour", Color.GREEN, corner);
                    }
                    GlassTabBar.glow = app.hushgram.extension.instagram.feed.AmbientLight::drawUnderPill;
                }
            }
        } finally {
            GlassTabBar.strip = app.hushgram.extension.instagram.reels.ReelBlurBars::drawStrip;
            GlassTabBar.glow = app.hushgram.extension.instagram.feed.AmbientLight::drawUnderPill;
        }
    }

    /**
     * Glass tab bar turned off without the restart it asks for (#201): the bar still wears the pill, so
     * Instagram's-own-bar slide leaves it to the pill's slide rather than wrapping the window twice.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aBarStillWearingTheGlassGetsNoSecondSlide() {
        try (GlassHost host = new GlassHost(Color.BLACK, false, GlassHeight.STANDARD, false, false)) {
            Settings.GLASS_TAB_BAR_SLIDE.save(true);
            GlassTabBar.apply(host.activity);
            assertTrue(GlassTabBar.wearsGlass(host.bar));
            Window.Callback wrapped = host.activity.getWindow().getCallback();
            Settings.GLASS_TAB_BAR.save(false);
            GlassTabBar.apply(host.activity);
            assertNull(PlainTabSlide.of(host.bar));
            assertSame(wrapped, host.activity.getWindow().getCallback());
        }
    }

    /**
     * #144: while a floating pill shows in the front window, the navigation bar's height Instagram pads
     * its screens by is answered 0, so no strip of Instagram's color is left under the pill, and the
     * pill makes that much more room under itself to stay above the gesture handle. When the pill shows
     * or hides, or its activity comes back, the window's insets go round again so Instagram reads the
     * height anew. Hidden, with another activity in front, or paused, the real height goes through.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aFloatingPillShownInFrontTakesTheNavigationBarsHeight() {
        GlassTabBar.resetForTests();
        HookStatus.clear();
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            int nav = host.dp(24);
            assertEquals("not restyled yet", nav, GlassTabBar.navBarHeight(nav));
            AtomicInteger insets = new AtomicInteger();
            host.activity.getWindow().getDecorView().setOnApplyWindowInsetsListener((view, given) -> {
                insets.incrementAndGet();
                return view.onApplyWindowInsets(given);
            });
            host.controller.pause().resume();
            host.frame();
            int height = host.bar.getLayoutParams().height;
            int under = host.bar.getPaddingBottom();

            assertEquals("shown in front", 0, GlassTabBar.navBarHeight(nav));
            assertEquals("a Reels viewer stops above the slot and the handle", 100 + nav, GlassTabBar.reelsMargin(100));
            host.frame();
            assertEquals("the pill makes room for the handle", height + nav, host.bar.getLayoutParams().height);
            assertEquals("and sits above it", under + nav, host.bar.getPaddingBottom());

            int asked = insets.get();
            host.bar.setVisibility(View.GONE);
            host.frame();
            assertTrue("hidden, the insets went round again", insets.get() > asked);
            assertEquals("hidden", nav, GlassTabBar.navBarHeight(nav));
            assertEquals("Instagram keeps the handle's room itself, so the viewer stops at the slot", 100, GlassTabBar.reelsMargin(100));
            host.frame();
            assertEquals("hidden, no room for the handle", height, host.bar.getLayoutParams().height);

            asked = insets.get();
            host.bar.setVisibility(View.VISIBLE);
            host.frame();
            assertTrue("shown again, the insets went round again", insets.get() > asked);
            assertEquals("shown again", 0, GlassTabBar.navBarHeight(nav));

            // A screen without the bar, in an activity of its own, comes to the front.
            host.controller.pause();
            ActivityController<Activity> other = Robolectric.buildActivity(Activity.class).setup();
            try {
                assertEquals("another activity in front", nav, GlassTabBar.navBarHeight(nav));
                assertEquals(100, GlassTabBar.reelsMargin(100));
            } finally {
                other.pause().stop().destroy();
            }
            asked = insets.get();
            host.controller.resume();
            host.frame();
            assertTrue("back in front, the insets went round again", insets.get() > asked);
            assertEquals("back in front", 0, GlassTabBar.navBarHeight(nav));

            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            asked = insets.get();
            assertEquals("paused", nav, GlassTabBar.navBarHeight(nav));
            assertEquals(100, GlassTabBar.reelsMargin(100));
            host.frame();
            assertTrue("paused, the insets went round again", insets.get() > asked);
            assertEquals("paused, no room for the handle", height, host.bar.getLayoutParams().height);

            String report = String.join("\n", HookStatus.report());
            assertTrue(report, report.contains(GlassTabBar.COUNT_NAV_BEHIND));
            assertTrue(report, report.contains(GlassTabBar.COUNT_INSETS_AGAIN));
        }
    }

    /**
     * Instagram's newer tab bar pads itself for the navigation bar straight from the window's insets, sits its
     * tabs at its bottom, and keeps the height it gets for the 0 a floating pill answers. The pill's own room
     * for the navigation bar went in under that padding too, so the tabs got a sliver at the top of the bar
     * and their icons sat above the pill, cut off (S25, three-button bar, 2026-12-03). The padding is that
     * room, counted once.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aBarPaddedForTheNavigationBarKeepsItsTabsInsideTheFloatingPill() {
        GlassTabBar.resetForTests();
        HookStatus.clear();
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            int nav = host.dp(48);
            host.bar.setGravity(Gravity.BOTTOM | Gravity.START);
            host.bar.setPadding(0, 0, 0, nav);
            host.controller.pause().resume();
            host.frame();
            assertEquals("shown in front", 0, GlassTabBar.navBarHeight(nav));
            host.frame();
            host.frame();

            assertEquals("the bar's padding is the room under the pill, counted once", host.dp(52) + nav,
                    host.bar.getLayoutParams().height);
            RectF pill = new RectF();
            assertTrue("the pill has bounds", ReflectionHelpers.callInstanceMethod(host.bar.getBackground(), "pillBounds",
                    ReflectionHelpers.ClassParameter.from(RectF.class, pill)));
            assertTrue("the pill stays above the navigation bar: " + pill, pill.bottom <= host.bar.getHeight() - nav);
            for (int i = 0; i < host.bar.getChildCount(); i++) {
                View tab = host.bar.getChildAt(i);
                String where = "tab " + i + " at " + tab.getTop() + " to " + tab.getBottom() + ", pill " + pill;
                assertTrue(where + ": as tall as a tab", tab.getHeight() >= host.dp(48));
                assertTrue(where + ": starts in the pill", tab.getTop() >= Math.floor(pill.top));
                assertTrue(where + ": ends in the pill", tab.getBottom() <= Math.ceil(pill.bottom));
            }
        }
    }

    /**
     * Instagram's newer tab bar as it lays out on a phone (#997): 64 dp tall, padded 24 dp each side and 4 dp under
     * its tabs, which are 48 dp tall and sit at its bottom with 12 dp of nothing above them. Left in the pill, that
     * room made it taller than the tabs with their icons under its middle, and the side padding left them bunched in
     * the middle of it. The pill wraps the tabs, with them in its middle, and they run to its ends again.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void theNewerBarsRoomAroundItsTabsStaysOutOfTheFloatingPill() {
        GlassTabBar.resetForTests();
        HookStatus.clear();
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            host.newerBar(0);
            host.controller.pause().resume();
            host.frame();
            host.frame();
            host.frame();

            RectF pill = new RectF();
            assertTrue("the pill has bounds", ReflectionHelpers.callInstanceMethod(host.bar.getBackground(), "pillBounds",
                    ReflectionHelpers.ClassParameter.from(RectF.class, pill)));
            assertEquals("the pill is as tall as the tabs: " + pill, host.dp(48), pill.height(), 1f);
            assertEquals("the tabs start a pill's inset in from its end", host.dp(7), host.bar.getPaddingLeft() - pill.left, 1f);
            assertEquals("and end as far in from its other end", host.dp(7), pill.right - (host.bar.getWidth() - host.bar.getPaddingRight()), 1f);
            for (int i = 0; i < host.bar.getChildCount(); i++) {
                View tab = host.bar.getChildAt(i);
                String where = "tab " + i + " at " + tab.getTop() + " to " + tab.getBottom() + ", pill " + pill;
                assertEquals(where + ": in the pill's middle", pill.centerY(), (tab.getTop() + tab.getBottom()) / 2f, 1f);
            }
        }
    }

    /**
     * Without a floating pill, Instagram's newer bar is told the navigation bar's height and grows by it, after it
     * was first seen without it (#997). The bar keeps that height, so its tabs stay whole above the navigation bar,
     * where the first height seen squeezed them into the bar's top and ran the pill in under the navigation bar.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void theNewerBarKeepsTheHeightItGrowsByForTheNavigationBarWithoutAFloatingPill() {
        GlassTabBar.resetForTests();
        HookStatus.clear();
        try (GlassHost host = new GlassHost(Color.BLACK, false, GlassHeight.STANDARD, false, false)) {
            host.newerBar(0);
            host.controller.pause().resume();
            host.frame();
            int nav = host.dp(24);
            host.newerBar(nav);
            host.frame();
            host.frame();

            assertEquals("Instagram's height kept", host.dp(64) + nav, host.bar.getLayoutParams().height);
            RectF pill = new RectF();
            assertTrue("the pill has bounds", ReflectionHelpers.callInstanceMethod(host.bar.getBackground(), "pillBounds",
                    ReflectionHelpers.ClassParameter.from(RectF.class, pill)));
            assertTrue("the pill stays above the navigation bar: " + pill, pill.bottom <= host.bar.getHeight() - nav);
            for (int i = 0; i < host.bar.getChildCount(); i++) {
                View tab = host.bar.getChildAt(i);
                String where = "tab " + i + " at " + tab.getTop() + " to " + tab.getBottom() + ", pill " + pill;
                assertEquals(where + ": whole", host.dp(48), tab.getHeight());
                assertEquals(where + ": in the pill's middle", pill.centerY(), (tab.getTop() + tab.getBottom()) / 2f, 1f);
            }
        }
    }

    /**
     * #987: a Xiaomi at density 2.75 with a three-button navigation bar 48 dp tall, then gesture insets of 16
     * and 24 dp. The pill stays as tall as the bar Instagram laid out, less the 1 dp gap above and under it,
     * whatever the navigation bar: its height only goes into the room kept under the pill. Font scale 1.3
     * changes nothing, and the [SCREEN] report's line says each number.
     */
    @Test
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-440dpi")
    public void aXiaomisPillKeepsInstagramsHeightOverEveryNavigationBar() {
        RuntimeEnvironment.setFontScale(1.3f);
        try {
            pillKeepsInstagramsHeight(2.75f, 1.3f);
        } finally {
            RuntimeEnvironment.setFontScale(1f);
        }
    }

    /** #987: the same at density 3.0, the Xiaomi's other setting and the S22's, at font scale 1.0. */
    @Test
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xxhdpi")
    public void aPillAtTheS22sDensityKeepsInstagramsHeightOverEveryNavigationBar() {
        pillKeepsInstagramsHeight(3f, 1f);
    }

    private static void pillKeepsInstagramsHeight(float density, float fontScale) {
        GlassTabBar.resetForTests();
        HookStatus.clear();
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            assertEquals(density, host.density, 0.001f);
            assertEquals(fontScale, host.activity.getResources().getConfiguration().fontScale, 0.001f);
            host.controller.pause().resume();
            host.frame();
            int instagrams = host.dp(52);
            int pillHeight = instagrams - 2 * host.dp(GlassTabBar.FIT_GAP_DP);
            int outer = GlassTabBar.outerPx(host.root.getWidth(), density, Settings.GLASS_TAB_BAR_SIDE_MARGIN.get());
            int pillWidth = host.root.getWidth() - 2 * outer;
            for (int navDp : new int[] {48, 16, 24}) {
                int nav = host.dp(navDp);
                assertEquals(navDp + " dp: shown in front", 0, GlassTabBar.navBarHeight(nav));
                host.frame();
                host.frame();
                assertEquals(navDp + " dp: the bar makes the room under the pill", instagrams + nav, host.bar.getHeight());

                String line = GlassTabBar.sizeLine(host.bar);
                assertNotNull(line);
                assertTrue(line, line.startsWith("glass pill: " + pillWidth + "x" + pillHeight + " px ("
                        + Math.round(pillWidth / density) + "x50 dp), Instagram's bar " + instagrams + " px (52 dp), bar "
                        + (instagrams + nav) + " px, room under " + nav + " px, navigation bar "));
                assertTrue(line, line.endsWith(", density " + ScreenReport.number(density)
                        + ", font scale " + ScreenReport.number(fontScale)));
                assertTrue(line, ScreenReport.describe(host.activity).contains(line));
            }
        }
    }

    /**
     * #987: the [SCREEN] report's glass line, numbers only, at a Xiaomi's 2.75 with a three-button bar, a
     * gesture bar, none and one the phone can't name, and a bar Instagram gave no fixed height.
     */
    @Test
    public void theGlassLineGivesThePillsNumbers() {
        assertEquals("buttons", GlassTabBar.navKind(132, 132, true));
        assertEquals("gesture", GlassTabBar.navKind(44, 0, true));
        assertEquals("none", GlassTabBar.navKind(0, 0, true));
        assertEquals("unknown", GlassTabBar.navKind(132, 0, false));

        String xiaomi = GlassTabBar.sizeText(new RectF(57, 3, 1074, 141), 143, 275, 132, 132, "buttons", 2.75f, 1.3f);
        assertEquals("glass pill: 1017x138 px (370x50 dp), Instagram's bar 143 px (52 dp), bar 275 px, room under 132 px, "
                + "navigation bar 132 px (48 dp, buttons), density 2.75, font scale 1.30", xiaomi);
        assertEquals("nothing in it is taken out of a report", xiaomi,
                app.hushgram.extension.shared.diagnostics.DiagnosticRedactor.redact(xiaomi));
        assertEquals("glass pill: 972x150 px (324x50 dp), Instagram's bar not fixed, bar 204 px, room under 48 px, "
                        + "navigation bar 48 px (16 dp, gesture), density 3, font scale 1",
                GlassTabBar.sizeText(new RectF(54, 3, 1026, 153), -1, 204, 48, 48, "gesture", 3f, 1f));
        String line = GlassTabBar.sizeText(new RectF(0, 0, 10, 10), 0, 0, 0, 0, "none", 0f, 1f);
        assertTrue(line, line.startsWith("glass pill: 10x10 px (0x0 dp)"));
        assertNull("a bar without the glass has no line", GlassTabBar.sizeLine(null));
    }

    /**
     * #646: Instagram opens the story camera by moving its main screens, the tab bar with them, beside the
     * window, so the bar still counts as shown. The pill isn't on the screen then, so the camera gets the
     * navigation bar's real height and its bottom row stops above the buttons, and nothing is recorded
     * under the pill. Back from the camera, the screens run behind the pill again.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aPillMovedBesideTheWindowForTheStoryCameraGivesTheNavigationBarBack() {
        GlassTabBar.resetForTests();
        GlassTabBar.animationsOnForTests = false;
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, true)) {
            int nav = host.dp(24);
            host.controller.pause().resume();
            host.frame();
            assertEquals("on the screen", 0, GlassTabBar.navBarHeight(nav));
            Object pill = host.bar.getBackground();
            ReflectionHelpers.setField(pill, "lastRecorded", 1L);
            host.frame();
            assertTrue("on the screen, the glass recorded", (long) ReflectionHelpers.getField(pill, "lastRecorded") != 1L);

            int width = host.activity.getWindow().getDecorView().getWidth();
            assertTrue("the window was laid out", width > 0);
            host.root.setTranslationX(width);
            host.frame();
            assertTrue("still counts as shown", host.bar.isShown());
            assertEquals("the camera stops above the navigation bar", nav, GlassTabBar.navBarHeight(nav));
            ReflectionHelpers.callInstanceMethod(pill, "cancelCatchUp");
            ReflectionHelpers.setField(pill, "lastRecorded", 1L);
            host.frame();
            assertEquals("beside the window, the glass recorded", 1L, (long) ReflectionHelpers.getField(pill, "lastRecorded"));
            assertFalse("beside the window, the glass arranged a catch-up", (boolean) ReflectionHelpers.getField(pill, "catchUpPending"));

            host.root.setTranslationX(-width);
            host.frame();
            assertEquals("moved aside the other way", nav, GlassTabBar.navBarHeight(nav));

            host.root.setTranslationX(0);
            host.frame();
            assertEquals("back from the camera", 0, GlassTabBar.navBarHeight(nav));
            assertTrue("back from the camera, the glass recorded", (long) ReflectionHelpers.getField(pill, "lastRecorded") != 1L);
        }
    }

    /**
     * #646: the camera's 9:16 layout reads the navigation bar's height Instagram keeps once, as it's
     * made, which can be while the pill is still in front and Instagram was answered 0. It gets the
     * height the pill took. A height given through, a bar HushGram's full screen hides and heights
     * nobody knows yet go through as they came.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aCameraLayoutMadeUnderThePillGetsTheNavigationBar() {
        GlassTabBar.resetForTests();
        GlassTabBar.animationsOnForTests = false;
        assertEquals("no heights yet", 0, GlassTabBar.cameraNavBarHeight(0));
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, true)) {
            int nav = host.dp(24);
            host.controller.pause().resume();
            host.frame();
            assertEquals("the pill is in front", 0, GlassTabBar.navBarHeight(nav));
            assertEquals("the camera's layout gets the height the pill took", nav, GlassTabBar.cameraNavBarHeight(0));

            host.root.setTranslationX(host.activity.getWindow().getDecorView().getWidth());
            host.frame();
            assertEquals("beside the window", nav, GlassTabBar.navBarHeight(nav));
            assertEquals("a height given through stays", nav, GlassTabBar.cameraNavBarHeight(nav));
            assertEquals("and a 0 then is Instagram's own", 0, GlassTabBar.cameraNavBarHeight(0));

            host.root.setTranslationX(0);
            host.frame();
            assertEquals("a bar full screen hides", 0, GlassTabBar.navBarHeight(0, nav));
            assertEquals("keeps the camera's 0", 0, GlassTabBar.cameraNavBarHeight(0));
        }
    }

    /**
     * #792: a menu opened from just over the tab bar, as the Download icon under a carousel post in Home is over
     * Instagram's own floating pill, opens over what was tapped instead of running down onto the bar. Plain, its lines
     * go on a menu held to a stand-in that reaches the window's bottom, a tap still reaches the menu's own listener and
     * its close what waits on it. As glass, the pane ends a gap over the bar. A menu with room under what was tapped
     * opens there as ever.
     */
    @Test
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aMenuOpenedJustOverTheTabBarOpensOverWhatWasTapped() {
        GlassTabBar.resetForTests();
        try (GlassHost host = new GlassHost(Color.WHITE, true, GlassHeight.STANDARD, false, false)) {
            // Instagram's own bar: the glass one off, as on the account the menu ran onto the pill.
            Settings.GLASS_TAB_BAR.save(false);
            host.tallDp = 600;
            View low = new View(host.activity);
            View high = new View(host.activity);
            host.root.addView(low, new FrameLayout.LayoutParams(host.dp(48), host.dp(48), Gravity.END | Gravity.TOP));
            host.root.addView(high, new FrameLayout.LayoutParams(host.dp(48), host.dp(48), Gravity.END | Gravity.TOP));
            host.controller.pause().resume();
            host.frame();
            ((FrameLayout.LayoutParams) low.getLayoutParams()).topMargin = host.bar.getTop() - host.dp(52);
            low.requestLayout();
            host.frame();
            assertFalse("Instagram's bar, no glass pill", GlassTabBar.floatingBarInFront());
            int barTop = screenTop(host.bar);
            int lowTop = screenTop(low);
            assertEquals("Download sits 4 dp over the bar", barTop - host.dp(4), lowTop + low.getHeight());

            java.util.List<Integer> picked = new java.util.ArrayList<>();
            java.util.List<android.widget.PopupMenu> closed = new java.util.ArrayList<>();
            android.widget.PopupMenu menu = downloadMenu(low, picked);
            GlassMenu.onClose(menu, closed::add);
            assertFalse("Glass menus is off", GlassMenu.wanted());
            GlassMenu.pop(menu, low);
            android.widget.PopupMenu raised = GlassMenu.raisedFor(menu);
            assertNotNull("opened in the menu's place", raised);
            assertSame(raised, org.robolectric.shadows.ShadowPopupMenu.getLatestPopupMenu());
            assertEquals("Download", raised.getMenu().getItem(0).getTitle().toString());
            assertEquals("Save all", raised.getMenu().getItem(1).getTitle().toString());
            View stand = ReflectionHelpers.getField(raised, "mAnchor");
            int[] at = new int[2];
            stand.getLocationOnScreen(at);
            int[] was = new int[2];
            low.getLocationOnScreen(was);
            View window = host.activity.getWindow().getDecorView();
            assertArrayEquals("the stand-in starts where Download does", was, at);
            assertEquals(low.getWidth(), stand.getWidth());
            assertEquals("and reaches the window's bottom, so Android opens the menu over it",
                    screenTop(window) + window.getHeight(), at[1] + stand.getHeight());
            assertTrue(raised.getMenu().performIdentifierAction(1, 0));
            ShadowLooper.idleMainLooper();
            assertEquals("Save all reached the menu's own listener", java.util.Collections.singletonList(1), picked);
            assertEquals("what waited on the menu heard it close", java.util.Collections.singletonList(menu), closed);
            assertNull(GlassMenu.raisedFor(menu));
            assertFalse("the stand-in went with it", stand.isAttachedToWindow());

            android.widget.PopupMenu roomy = downloadMenu(high, picked);
            GlassMenu.show(roomy, high, false, FamilyNames.GLASS_TAB_BAR);
            assertNull("room under it: Android's menu as ever", GlassMenu.raisedFor(roomy));
            assertSame(roomy, org.robolectric.shadows.ShadowPopupMenu.getLatestPopupMenu());
            GlassMenu.dismiss(roomy);

            GlassMenu.blursForTests = false;
            android.widget.PopupMenu glassy = downloadMenu(low, picked);
            assertTrue(GlassMenu.show(glassy, low, true, FamilyNames.GLASS_TAB_BAR));
            android.app.Dialog glass = GlassMenu.shownFor(glassy);
            assertNotNull(glass);
            View pane = ((ViewGroup) glass.findViewById(android.R.id.content)).getChildAt(0);
            int paneBottom = glass.getWindow().getAttributes().y + pane.getMeasuredHeight();
            assertTrue("the glass ends over Download: " + paneBottom + " > " + lowTop, paneBottom <= lowTop);
            assertTrue("and a gap over the bar", paneBottom <= barTop - host.dp(GlassMenu.GAP_DP));
            GlassMenu.dismiss(glassy);
        } finally {
            GlassMenu.resetForTests();
        }
    }

    private static int screenTop(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return at[1];
    }

    /** The feed's Download menu, Download and Save all, telling [picked] the line tapped. */
    private static android.widget.PopupMenu downloadMenu(View anchor, java.util.List<Integer> picked) {
        android.widget.PopupMenu menu = new android.widget.PopupMenu(anchor.getContext(), anchor);
        menu.getMenu().add(0, 0, 0, "Download");
        menu.getMenu().add(0, 1, 1, "Save all");
        menu.setOnMenuItemClickListener(item -> picked.add(item.getItemId()));
        return menu;
    }

    /**
     * #196: a stopped activity's window stays hidden through its resume, and its screens read the
     * navigation bar's height as they resume. A floating pill set to show in it counts already, so
     * Instagram's copy goes back to the pill's 0 ahead of them. A hidden bar or another activity doesn't.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aFloatingPillCountsWhileItsWindowIsStillHidden() {
        GlassTabBar.resetForTests();
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            host.controller.pause().resume();
            host.frame();
            View decor = host.activity.getWindow().getDecorView();
            decor.setVisibility(View.INVISIBLE);
            assertFalse("its window doesn't show yet", GlassTabBar.floatingBarInFront());
            assertTrue("but the pill is set to float in it", GlassTabBar.floatingBarResuming(host.activity));
            host.bar.setVisibility(View.GONE);
            assertFalse("a hidden bar", GlassTabBar.floatingBarResuming(host.activity));
            host.bar.setVisibility(View.VISIBLE);
            decor.setVisibility(View.VISIBLE);
            ActivityController<Activity> other = Robolectric.buildActivity(Activity.class).setup();
            try {
                assertFalse("another activity", GlassTabBar.floatingBarResuming(other.get()));
            } finally {
                other.pause().stop().destroy();
            }
        }
    }

    /**
     * A floating pill back in front after another window had the navigation bar's height given through
     * keeps the bar's room under itself as its activity resumes, and when Instagram's next insets pass
     * offers back the 0 the resume put in its copy. That 0 read as no navigation bar, and the pill sat in
     * the three-button bar with no lift (S25, 2026-11-11). A sheet over it and the Reels viewers keep the
     * bar's room too, and the real height Instagram offers next is still answered 0.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aPillBackInFrontKeepsTheNavigationBarsRoomWhenInstagramOffersBackItsZero() throws Exception {
        GlassTabBar.resetForTests();
        resetFullScreenHeights();
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            int nav = host.dp(24);
            navBarAtTheFoot(nav);
            host.controller.pause().resume();
            host.frame();
            int height = host.bar.getLayoutParams().height;
            assertEquals("shown in front", 0, FullScreenBars.navBarHeight(nav));
            host.frame();
            assertEquals("the pill makes room for the bar", height + nav, host.bar.getLayoutParams().height);

            host.controller.pause();
            ActivityController<Activity> other = Robolectric.buildActivity(Activity.class).setup();
            try {
                assertEquals("another window gets the height", nav, FullScreenBars.navBarHeight(nav));
            } finally {
                other.pause().stop().destroy();
            }
            host.controller.resume();
            host.frame();
            assertEquals("back in front, before any pass", height + nav, host.bar.getLayoutParams().height);

            assertEquals("Instagram keeps the pill's 0", 0, FullScreenBars.navBarHeight(0));
            host.frame();
            assertEquals("the pill keeps the bar's room", height + nav, host.bar.getLayoutParams().height);
            assertEquals("a sheet stops above the bar", nav, GlassTabBar.cameraNavBarHeight(0));
            assertEquals("a Reels viewer stops above the slot and the bar", 100 + nav, GlassTabBar.reelsMargin(100));

            assertEquals("the real height again", 0, FullScreenBars.navBarHeight(nav));
            host.frame();
            assertEquals(height + nav, host.bar.getLayoutParams().height);
        } finally {
            resetFullScreenHeights();
        }
    }

    /**
     * A floating pill whose window is left with no navigation bar at its foot, as the top half of a
     * split screen is, gives up the bar's room when Instagram then offers 0 (as it does with `Remove the
     * empty space at the bottom` on) rather than floating that high over nothing, and comes back in
     * front with none.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aPillWhoseWindowLosesTheNavigationBarGivesUpItsRoom() throws Exception {
        GlassTabBar.resetForTests();
        resetFullScreenHeights();
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            int nav = host.dp(24);
            navBarAtTheFoot(nav);
            host.controller.pause().resume();
            host.frame();
            int height = host.bar.getLayoutParams().height;
            assertEquals("shown in front", 0, FullScreenBars.navBarHeight(nav));
            host.frame();
            assertEquals("the pill makes room for the bar", height + nav, host.bar.getLayoutParams().height);

            navBarAtTheFoot(0);
            assertEquals(0, FullScreenBars.navBarHeight(0));
            host.frame();
            assertEquals("no bar, no room", height, host.bar.getLayoutParams().height);
            assertEquals("a sheet goes down to the foot", 0, GlassTabBar.cameraNavBarHeight(0));

            host.controller.pause().resume();
            host.frame();
            assertEquals("back in front with no room", height, host.bar.getLayoutParams().height);
        } finally {
            resetFullScreenHeights();
        }
    }

    /**
     * A floating pill coming back in front reads its own window's navigation bar, though FullScreenBars
     * still names the window just left as it hears the resume after GlassTabBar does. Read from that
     * window, which had no bar at its foot (a landscape chat with the bar on the side), the resume gave
     * the pill no room until the next pass.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aPillBackInFrontReadsItsOwnWindowsNavigationBar() throws Exception {
        GlassTabBar.resetForTests();
        resetFullScreenHeights();
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            int nav = host.dp(24);
            ReflectionHelpers.callStaticMethod(FullScreenBars.class, "navBarForTests",
                    ReflectionHelpers.ClassParameter.from(Activity.class, host.controller.get()),
                    ReflectionHelpers.ClassParameter.from(int.class, nav));
            host.controller.pause().resume();
            host.frame();
            int height = host.bar.getLayoutParams().height;
            assertEquals("shown in front", 0, FullScreenBars.navBarHeight(nav));
            host.frame();
            assertEquals("the pill makes room for the bar", height + nav, host.bar.getLayoutParams().height);

            host.controller.pause();
            ActivityController<Activity> other = Robolectric.buildActivity(Activity.class).setup();
            try {
                assertEquals("another window gets the height", nav, FullScreenBars.navBarHeight(nav));
                ReflectionHelpers.callStaticMethod(FullScreenBars.class, "nowResumed",
                        ReflectionHelpers.ClassParameter.from(Activity.class, other.get()));
            } finally {
                other.pause().stop().destroy();
            }
            host.controller.resume();
            host.frame();
            assertEquals("back in front, its own bar read", height + nav, host.bar.getLayoutParams().height);
        } finally {
            resetFullScreenHeights();
        }
    }

    /**
     * #618: Instagram hides its tab bar as a story opens under a floating pill. Its screens still had the
     * pill's 0 for the navigation bar and heard the real height a turn of the main loop after the next
     * insets pass, so the story showed down to the bottom edge for a frame and then jumped up. In the
     * frame the pill goes, the screens hear the real height at once and that frame waits for their new
     * layout. The insets pass that follows tells nobody again, and the next frame draws.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void screensHearTheNavigationBarsHeightInTheFrameThePillGoes() throws Exception {
        GlassTabBar.resetForTests();
        java.util.List<String> told = new java.util.ArrayList<>();
        Class<?> teller = Class.forName("app.hushgram.extension.instagram.reels.FullScreenBars$Teller");
        Object recorder = java.lang.reflect.Proxy.newProxyInstance(teller.getClassLoader(), new Class<?>[] {teller},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "tell": told.add(args[0] + " " + args[1] + " " + args[2]); return null;
                        case "hashCode": return System.identityHashCode(proxy);
                        case "equals": return proxy == args[0];
                        default: return "recorder";
                    }
                });
        ReflectionHelpers.callStaticMethod(FullScreenBars.class, "resetHeightsForTests",
                ReflectionHelpers.ClassParameter.from(teller, recorder));
        ReflectionHelpers.callStaticMethod(FullScreenBars.class, "registeredForTests",
                ReflectionHelpers.ClassParameter.from(boolean.class, true));
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            int nav = host.dp(24);
            int status = host.dp(28);
            navBarAtTheFoot(nav);
            host.controller.pause().resume();
            ReflectionHelpers.callStaticMethod(FullScreenBars.class, "nowResumed",
                    ReflectionHelpers.ClassParameter.from(Activity.class, host.activity));
            host.frame();
            FullScreenBars.heightsAsked(host.activity, "story screen");
            assertEquals(status, FullScreenBars.barHeight(status));
            assertEquals("shown in front", 0, FullScreenBars.navBarHeight(nav));
            host.frame();
            told.clear();

            host.bar.setVisibility(View.GONE);
            boolean held = host.bar.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals("told in the frame the pill went", java.util.Collections.singletonList("story screen " + status + " " + nav), told);
            assertTrue("that frame waits for the new layout", held);
            assertEquals("the pill is out of the way", nav, GlassTabBar.navBarHeight(nav));

            assertEquals(status, FullScreenBars.barHeight(status));
            assertEquals("the insets pass after it", nav, FullScreenBars.navBarHeight(nav));
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200));
            assertEquals("nobody is told twice", 1, told.size());
            assertFalse("the next frame draws", host.bar.getViewTreeObserver().dispatchOnPreDraw());
        } finally {
            ReflectionHelpers.callStaticMethod(FullScreenBars.class, "registeredForTests",
                    ReflectionHelpers.ClassParameter.from(boolean.class, false));
            resetFullScreenHeights();
        }
    }

    /**
     * #835: back on Home from Messages, Instagram puts Home's screen back with a bottom margin as tall as
     * its own bar. Under a floating pill the screen runs to the bottom edge, and the margin went to 0 in
     * that frame's look, but the frame was drawn first with the old layout: the feed stopped at the bar's
     * top with black under the pill for a frame. That frame waits for the new layout now. A frame where
     * nothing moved still draws.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aScreenBackWithTheBarsMarginWaitsForItsNewLayout() {
        GlassTabBar.resetForTests();
        int contentId = 0x7f0b0130;
        Map<String, Integer> ids = ReflectionHelpers.getStaticField(GlassTabBar.class, "IDS");
        Integer previous;
        synchronized (ids) { previous = ids.put(GlassTabBar.CONTENT, contentId); }
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            int barHeight = host.bar.getLayoutParams().height;
            FrameLayout content = new FrameLayout(host.activity);
            content.setId(contentId);
            host.root.addView(content, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            View messages = withMargin(new View(host.activity), barHeight);
            content.addView(messages);
            host.controller.pause().resume();
            host.frame();
            host.frame();
            assertEquals("Messages runs to the bottom edge", 0, margin(messages));
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200));
            assertFalse("nothing moved, so the frame draws", host.bar.getViewTreeObserver().dispatchOnPreDraw());

            content.removeView(messages);
            View home = withMargin(new View(host.activity), barHeight);
            content.addView(home);
            // The next frame's pre-draw, before the window's own pass gets to it.
            boolean held = host.bar.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals("Home runs to the bottom edge", 0, margin(home));
            assertTrue("the frame Home came back in waits for its new layout", held);
            host.layout();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200));
            assertFalse("the next frame draws", host.bar.getViewTreeObserver().dispatchOnPreDraw());
        } finally {
            synchronized (ids) {
                if (previous == null) ids.remove(GlassTabBar.CONTENT);
                else ids.put(GlassTabBar.CONTENT, previous);
            }
        }
    }

    /**
     * #1024: a docked Tall pill on Instagram's older bar, to Reels and back. Instagram gives its bar and the screens'
     * container a new height on Reels, then puts its bar back on Home. The container stops at the bar's top all the
     * way: on Reels it is measured against Instagram's latest height, as the screens in it are, not the first one, and
     * back on Home the margin the glass gave it follows the bar down, so no band is left over the pill.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aDockedBarsScreensFollowItToReelsAndBack() {
        GlassTabBar.resetForTests();
        int contentId = 0x7f0b0131;
        Map<String, Integer> ids = ReflectionHelpers.getStaticField(GlassTabBar.class, "IDS");
        Integer previous;
        synchronized (ids) { previous = ids.put(GlassTabBar.CONTENT, contentId); }
        try (GlassHost host = new GlassHost(Color.BLACK, false, GlassHeight.TALL, false, false)) {
            int home = host.dp(52);
            int reels = host.dp(64);
            FrameLayout content = new FrameLayout(host.activity);
            content.setId(contentId);
            FrameLayout.LayoutParams laid = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            laid.bottomMargin = home;
            host.root.addView(content, 0, laid);
            host.controller.pause().resume();
            host.frame();
            host.frame();
            int tallOnHome = GlassTabBar.barHeightPx(GlassHeight.TALL, home, host.density);
            assertEquals("Home: the Tall bar", tallOnHome, host.bar.getLayoutParams().height);
            assertEquals("Home: the screens stop at its top", tallOnHome, margin(content));

            // Reels: Instagram lays its bar and the screens out again for a taller bar.
            setHeight(host.bar, reels);
            content.setLayoutParams(withBottom(content, reels));
            host.frame();
            host.frame();
            int tallOnReels = GlassTabBar.barHeightPx(GlassHeight.TALL, reels, host.density);
            assertEquals("Reels: the Tall bar over Instagram's", tallOnReels, host.bar.getLayoutParams().height);
            assertEquals("Reels: the screens stop at its top, not under it", tallOnReels, margin(content));

            // Home again: Instagram puts its bar back and leaves the screens as they were.
            setHeight(host.bar, home);
            host.frame();
            host.frame();
            assertEquals("Home again: the bar as it was", tallOnHome, host.bar.getLayoutParams().height);
            assertEquals("Home again: no band between the screens and the bar", tallOnHome, margin(content));
        } finally {
            synchronized (ids) {
                if (previous == null) ids.remove(GlassTabBar.CONTENT);
                else ids.put(GlassTabBar.CONTENT, previous);
            }
        }
    }

    /** Gives [bar] a height of [px], as Instagram does laying it out again. */
    private static void setHeight(View bar, int px) {
        ViewGroup.LayoutParams params = bar.getLayoutParams();
        params.height = px;
        bar.setLayoutParams(params);
    }

    /** [view]'s layout params with a bottom margin of [px]. */
    private static ViewGroup.MarginLayoutParams withBottom(View view, int px) {
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
        params.bottomMargin = px;
        return params;
    }

    /** FullScreenBars starts and ends with nothing offered, taken or kept, telling the patch's listeners. */
    private static void resetFullScreenHeights() throws Exception {
        Class<?> teller = Class.forName("app.hushgram.extension.instagram.reels.FullScreenBars$Teller");
        ReflectionHelpers.callStaticMethod(FullScreenBars.class, "resetHeightsForTests",
                ReflectionHelpers.ClassParameter.from(teller, null));
    }

    /** Gives the front window a navigation bar [height] pixels tall at its foot, 0 for none. */
    private static void navBarAtTheFoot(int height) {
        ReflectionHelpers.callStaticMethod(FullScreenBars.class, "navBarForTests",
                ReflectionHelpers.ClassParameter.from(int.class, height));
    }

    /**
     * #209, #222: a bottom sheet over a floating pill, such as a reel's comments, sat its comment field
     * by the navigation bar's height Instagram keeps, so it went under the navigation bar. Giving
     * Instagram the real height under a sheet moved every screen under it, and the Reels viewer's video
     * stopped on its cover. Now Instagram keeps the 0, the insets don't go round for a sheet, and the
     * sheet holder and its footer stop the navigation bar's height above the edge while the dimmed
     * backdrop still covers the window. The keyboard over a sheet keeps the 0 too. A margin Instagram
     * gives them itself stays, and anything that hands Instagram the real height takes the room back.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aBottomSheetOverTheFloatingPillStopsAboveTheNavigationBarAndMovesNothingUnder() {
        GlassTabBar.resetForTests();
        HookStatus.clear();
        int holderId = 0x7f0b0122;
        int dimmerId = 0x7f0b0124;
        int full = ViewGroup.LayoutParams.MATCH_PARENT;
        Map<String, Integer> ids = ReflectionHelpers.getStaticField(GlassTabBar.class, "IDS");
        Integer previousHolder;
        Integer previousDimmer;
        synchronized (ids) {
            previousHolder = ids.put(GlassTabBar.SHEET_HOLDER, holderId);
            previousDimmer = ids.put(GlassTabBar.SHEET_DIMMER, dimmerId);
        }
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            int nav = host.dp(24);
            AtomicInteger insets = new AtomicInteger();
            host.activity.getWindow().getDecorView().setOnApplyWindowInsetsListener((view, given) -> {
                insets.incrementAndGet();
                return view.onApplyWindowInsets(given);
            });
            host.controller.pause().resume();
            host.frame();
            assertEquals("no sheet holder yet", 0, GlassTabBar.navBarHeight(nav));
            assertEquals("a reel stops above the pill's slot and the handle (#221, #280)", nav, GlassTabBar.reelsMargin(0));
            host.frame();
            int height = host.bar.getLayoutParams().height;

            // Instagram's sheets container, laid over the screens and the bar: the dimmed backdrop, the
            // holder with no sheet in it yet, and a footer at the bottom.
            FrameLayout sheets = new FrameLayout(host.activity);
            View dimmer = new View(host.activity);
            dimmer.setId(dimmerId);
            sheets.addView(dimmer, new FrameLayout.LayoutParams(full, full));
            FrameLayout holder = new FrameLayout(host.activity);
            holder.setId(holderId);
            sheets.addView(holder, new FrameLayout.LayoutParams(full, full));
            View footer = new View(host.activity);
            sheets.addView(footer, new FrameLayout.LayoutParams(full, host.dp(40), Gravity.BOTTOM));
            host.root.addView(sheets, new FrameLayout.LayoutParams(full, full));
            for (int i = 0; i < 4; i++) host.frame();
            assertEquals("the holder stops above the navigation bar ahead of a sheet", nav, bottomMargin(holder));
            assertEquals("so does the footer", nav, bottomMargin(footer));
            assertEquals("the backdrop covers the window", 0, bottomMargin(dimmer));

            int asked = insets.get();
            View sheet = new View(host.activity);
            holder.addView(sheet, new FrameLayout.LayoutParams(full, host.dp(80), Gravity.BOTTOM));
            host.frame();
            host.frame();
            assertEquals("a sheet came up, and the insets didn't go round", asked, insets.get());
            assertTrue("the pill's slide sees the sheet, so the sheet keeps its presses (#526)",
                    ((GlassTabSlide.Host) host.glass()).underASheet());
            assertEquals("under a sheet Instagram keeps the 0", 0, GlassTabBar.navBarHeight(nav));
            assertEquals("the keyboard over the sheet too", 0, GlassTabBar.navBarHeightOverTheKeyboard(nav));
            assertEquals("the Reels viewer under the sheet keeps its size", nav, GlassTabBar.reelsMargin(0));
            host.frame();
            assertEquals("the sheet still stops above the navigation bar", nav, bottomMargin(holder));
            assertEquals("the pill keeps its room under the sheet", height, host.bar.getLayoutParams().height);

            holder.removeView(sheet);
            host.frame();
            assertFalse("the sheet went, and the bar's presses are its own again",
                    ((GlassTabSlide.Host) host.glass()).underASheet());
            assertEquals("the sheet went, and the insets didn't go round", asked, insets.get());
            assertEquals("the keyboard with no sheet gets the height", nav, GlassTabBar.navBarHeightOverTheKeyboard(nav));
            assertEquals("Instagram pads the Reels viewer by it, so the viewer gives up as much (#222)", 0, GlassTabBar.reelsMargin(0));
            host.frame();
            assertEquals("and Instagram keeps the sheets above it itself", 0, bottomMargin(holder));
            assertEquals(0, bottomMargin(footer));
            assertEquals("the keyboard closed", 0, GlassTabBar.navBarHeight(nav));
            assertEquals(nav, GlassTabBar.reelsMargin(0));
            host.frame();
            assertEquals(nav, bottomMargin(holder));

            // A margin Instagram gives the footer itself is left alone.
            ViewGroup.MarginLayoutParams own = (ViewGroup.MarginLayoutParams) footer.getLayoutParams();
            own.bottomMargin = host.dp(7);
            footer.setLayoutParams(own);
            host.frame();
            assertEquals("Instagram's own margin", host.dp(7), bottomMargin(footer));

            host.bar.setVisibility(View.GONE);
            host.frame();
            assertEquals("a screen without the bar gets the height", nav, GlassTabBar.navBarHeight(nav));
            assertEquals(0, GlassTabBar.reelsMargin(0));
            host.frame();
            assertEquals("and the sheets give the room back", 0, bottomMargin(holder));
            assertEquals("full screen, no navigation bar to stop above", 0, GlassTabBar.navBarHeight(0));
            assertEquals(0, GlassTabBar.reelsMargin(0));

            String report = String.join("\n", HookStatus.report());
            assertTrue(report, report.contains(GlassTabBar.COUNT_SHEETS_LIFTED));
        } finally {
            synchronized (ids) {
                if (previousHolder == null) ids.remove(GlassTabBar.SHEET_HOLDER);
                else ids.put(GlassTabBar.SHEET_HOLDER, previousHolder);
                if (previousDimmer == null) ids.remove(GlassTabBar.SHEET_DIMMER);
                else ids.put(GlassTabBar.SHEET_DIMMER, previousDimmer);
            }
        }
    }

    /**
     * #906: a sheet the floating pill keeps above the navigation bar stopped there with its background, and
     * the screen under it showed through the navigation bar. The room under it is now painted in the sheet's
     * color on the window's overlay, from where the holder cuts the sheet off, and the strip goes with the
     * sheet. A button in the middle of the sheet's bottom doesn't change the color, a sheet with no opaque
     * bottom gets no strip, a sheet taller than the holder, as the share sheet is, gets one from the
     * holder's bottom in the color it shows there, and a paused HushGram gives no room and so no strip.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void theRoomUnderASheetOverTheFloatingPillIsPaintedInTheSheetsColor() {
        GlassTabBar.resetForTests();
        HookStatus.clear();
        int holderId = 0x7f0b0122;
        int dimmerId = 0x7f0b0124;
        int full = ViewGroup.LayoutParams.MATCH_PARENT;
        Map<String, Integer> ids = ReflectionHelpers.getStaticField(GlassTabBar.class, "IDS");
        Integer previousHolder;
        Integer previousDimmer;
        synchronized (ids) {
            previousHolder = ids.put(GlassTabBar.SHEET_HOLDER, holderId);
            previousDimmer = ids.put(GlassTabBar.SHEET_DIMMER, dimmerId);
        }
        try (GlassHost host = new GlassHost(Color.WHITE, true, GlassHeight.STANDARD, false, false)) {
            int nav = host.dp(24);
            host.controller.pause().resume();
            host.frame();
            assertEquals(0, GlassTabBar.navBarHeight(nav));
            host.frame();

            FrameLayout sheets = new FrameLayout(host.activity);
            View dimmer = new View(host.activity);
            dimmer.setId(dimmerId);
            dimmer.setBackgroundColor(0x66000000);
            sheets.addView(dimmer, new FrameLayout.LayoutParams(full, full));
            FrameLayout holder = new FrameLayout(host.activity);
            holder.setId(holderId);
            sheets.addView(holder, new FrameLayout.LayoutParams(full, full));
            host.root.addView(sheets, new FrameLayout.LayoutParams(full, full));
            for (int i = 0; i < 4; i++) host.frame();
            assertEquals("the holder stops above the navigation bar", nav, bottomMargin(holder));
            SheetFoot foot = ReflectionHelpers.getField(host.glass(), "sheetFoot");
            assertNull("no sheet yet, no strip", foot.shown());

            int color = 0xff262626;
            FrameLayout sheet = new FrameLayout(host.activity);
            sheet.setBackgroundColor(color);
            View button = new View(host.activity);
            button.setBackgroundColor(0xff0095f6);
            sheet.addView(button, new FrameLayout.LayoutParams(host.dp(60), host.dp(20), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
            holder.addView(sheet, new FrameLayout.LayoutParams(full, host.dp(60), Gravity.BOTTOM));
            host.frame();
            host.frame();
            Rect strip = foot.shown();
            assertNotNull("a sheet came up on the room, and the room is painted", strip);
            int[] at = new int[2];
            sheets.getLocationInWindow(at);
            int bottom = at[1] + sheets.getHeight();
            assertEquals("from the sheet's bottom", bottom - nav, strip.top);
            assertEquals("down to the foot", bottom, strip.bottom);
            assertEquals(at[0], strip.left);
            assertEquals(at[0] + sheets.getWidth(), strip.right);
            assertEquals("in the sheet's color, not the button's at the middle", color, foot.strip.getColor());
            View decor = host.activity.getWindow().getDecorView();
            Bitmap shot = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
            decor.draw(new Canvas(shot));
            assertEquals("the window shows the sheet's color under the sheet", color, shot.getPixel(strip.left + 5, strip.bottom - 2));
            assertEquals(color, shot.getPixel(strip.centerX(), strip.top + 1));

            sheet.setTranslationY(host.dp(10));
            host.frame();
            strip = foot.shown();
            assertNotNull("a sliding sheet keeps its strip", strip);
            assertEquals("from the holder's bottom, where the holder cuts the sheet off", bottom - nav, strip.top);
            assertEquals(bottom, strip.bottom);
            sheet.setTranslationY(host.dp(60));
            host.frame();
            assertNull("a sheet slid out of the holder leaves nothing to cover", foot.shown());
            sheet.setTranslationY(0f);
            host.frame();
            assertNotNull(foot.shown());

            holder.removeView(sheet);
            host.frame();
            assertNull("the sheet went, and its strip with it", foot.shown());
            View clear = new View(host.activity);
            holder.addView(clear, new FrameLayout.LayoutParams(full, host.dp(60), Gravity.BOTTOM));
            for (int i = 0; i < SheetFoot.LOOKS + 2; i++) host.frame();
            assertNull("a see-through sheet gets no strip", foot.shown());
            holder.removeView(clear);
            holder.addView(sheet, new FrameLayout.LayoutParams(full, host.dp(60), Gravity.BOTTOM));
            host.frame();
            host.frame();
            assertNotNull(foot.shown());

            // The share sheet is taller than the holder and slides up inside it, so its own bottom is
            // off the screen. Its strip runs from the holder's bottom, in the color it shows there.
            holder.removeView(sheet);
            host.frame();
            int shareColor = 0xfff0f0fa;
            FrameLayout share = new FrameLayout(host.activity);
            share.setBackgroundColor(shareColor);
            View offScreen = new View(host.activity);
            offScreen.setBackgroundColor(0xff0095f6);
            share.addView(offScreen, new FrameLayout.LayoutParams(full, host.dp(40), Gravity.BOTTOM));
            share.setTranslationY(host.dp(20));
            holder.addView(share, new FrameLayout.LayoutParams(full, host.dp(2000), Gravity.TOP));
            host.frame();
            host.frame();
            strip = foot.shown();
            assertNotNull("a sheet taller than the holder gets its strip", strip);
            sheets.getLocationInWindow(at);
            bottom = at[1] + sheets.getHeight();
            assertEquals("from the holder's bottom", bottom - nav, strip.top);
            assertEquals("down to the foot", bottom, strip.bottom);
            assertEquals("in the color the sheet shows there, not its own bottom's off the screen", shareColor, foot.strip.getColor());
            share.setTranslationY(host.dp(2000));
            host.frame();
            assertNull("slid below the holder, it leaves nothing to cover", foot.shown());

            String report = String.join("\n", HookStatus.report());
            assertTrue(report, report.contains(SheetFoot.COUNT_PAINTED));

            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            host.frame();
            host.frame();
            assertNull("a paused HushGram gives the sheet no room, so no strip", foot.shown());
        } finally {
            PauseForTests.resume();
            synchronized (ids) {
                if (previousHolder == null) ids.remove(GlassTabBar.SHEET_HOLDER);
                else ids.put(GlassTabBar.SHEET_HOLDER, previousHolder);
                if (previousDimmer == null) ids.remove(GlassTabBar.SHEET_DIMMER);
                else ids.put(GlassTabBar.SHEET_DIMMER, previousDimmer);
            }
        }
    }

    private static int bottomMargin(View view) {
        return ((ViewGroup.MarginLayoutParams) view.getLayoutParams()).bottomMargin;
    }

    /**
     * #224: on Android 17 the pill stayed over an open story's reply box, with the navigation bar answered
     * 0 under it. While Instagram's story viewer shows on top in the bar's window the bar is hidden and
     * the real height goes through, and the bar shows again once the story goes. A bar Instagram hides
     * itself, or changes while it's hidden, is left as Instagram has it.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aStoryOnTopHidesThePillAndGetsTheNavigationBarsHeight() {
        GlassTabBar.resetForTests();
        HookStatus.clear();
        int storyId = 0x7f0b0123;
        Map<String, Integer> ids = ReflectionHelpers.getStaticField(GlassTabBar.class, "IDS");
        Integer previous;
        synchronized (ids) { previous = ids.put(GlassTabBar.STORY_ROOT, storyId); }
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            int nav = host.dp(24);
            int full = ViewGroup.LayoutParams.MATCH_PARENT;
            host.controller.pause().resume();
            host.frame();
            assertEquals("no story", 0, GlassTabBar.navBarHeight(nav));

            // The screens' container under the bar, with a story opened in it.
            FrameLayout content = new FrameLayout(host.activity);
            host.root.addView(content, 0, new FrameLayout.LayoutParams(full, full));
            FrameLayout story = new FrameLayout(host.activity);
            story.setId(storyId);
            content.addView(story, new FrameLayout.LayoutParams(full, full));
            for (int i = 0; i < 4; i++) host.frame();
            assertEquals("hidden over the story", View.INVISIBLE, host.bar.getVisibility());
            assertEquals("the story's reply box stops above the navigation bar", nav, GlassTabBar.navBarHeight(nav));

            // A profile opened from the story goes after it in the container, and has the bar.
            View profile = new View(host.activity);
            profile.setBackgroundColor(Color.WHITE);
            content.addView(profile, new FrameLayout.LayoutParams(full, full));
            host.frame();
            assertEquals("a screen over the story", View.VISIBLE, host.bar.getVisibility());
            assertEquals(0, GlassTabBar.navBarHeight(nav));
            content.removeView(profile);
            host.frame();
            assertEquals("back on the story", View.INVISIBLE, host.bar.getVisibility());

            // #1236: a clear, empty view or a strip left after the story is no screen over it.
            FrameLayout clear = new FrameLayout(host.activity);
            content.addView(clear, new FrameLayout.LayoutParams(full, full));
            View strip = new View(host.activity);
            strip.setBackgroundColor(Color.BLACK);
            content.addView(strip, new FrameLayout.LayoutParams(full, host.dp(24)));
            for (int i = 0; i < 4; i++) host.frame();
            assertEquals("still hidden over the story", View.INVISIBLE, host.bar.getVisibility());
            assertEquals(nav, GlassTabBar.navBarHeight(nav));
            content.removeView(clear);
            content.removeView(strip);

            content.removeView(story);
            host.frame();
            assertEquals("the story went", View.VISIBLE, host.bar.getVisibility());
            assertEquals(0, GlassTabBar.navBarHeight(nav));

            // Instagram hiding its own bar for a story, as it does on Android 16, is left to it.
            host.bar.setVisibility(View.GONE);
            content.addView(story);
            for (int i = 0; i < 4; i++) host.frame();
            assertEquals("Instagram's own hide", View.GONE, host.bar.getVisibility());
            content.removeView(story);
            host.bar.setVisibility(View.VISIBLE);
            for (int i = 0; i < 4; i++) host.frame();
            assertEquals(View.VISIBLE, host.bar.getVisibility());

            // A change Instagram makes while the bar is hidden over a story stands.
            content.addView(story);
            for (int i = 0; i < 4; i++) host.frame();
            assertEquals(View.INVISIBLE, host.bar.getVisibility());
            host.bar.setVisibility(View.GONE);
            content.removeView(story);
            for (int i = 0; i < 4; i++) host.frame();
            assertEquals("Instagram's change since", View.GONE, host.bar.getVisibility());

            String report = String.join("\n", HookStatus.report());
            assertTrue(report, report.contains(GlassTabBar.COUNT_STORY_ASIDE));
        } finally {
            synchronized (ids) {
                if (previous == null) ids.remove(GlassTabBar.STORY_ROOT);
                else ids.put(GlassTabBar.STORY_ROOT, previous);
            }
        }
    }

    /**
     * #1086: a chat opening under the floating pill asks for the navigation bar's height before the pill's next
     * frame steps it aside. Answered 0 then, the chat's message box kept it and sat a bar's height low, over the
     * navigation bar. A chat on top gets the real height from the start, and the pill still takes it on Home.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aChatOpeningUnderThePillGetsTheRealHeightBeforeItStepsAside() {
        int chatId = 0x7f0b0124;
        Map<String, Integer> ids = ReflectionHelpers.getStaticField(GlassTabBar.class, "IDS");
        Integer previous;
        synchronized (ids) { previous = ids.put(GlassTabBar.CHAT_ROOT, chatId); }
        GlassTabBar.resetForTests();
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            int nav = host.dp(24);
            int full = ViewGroup.LayoutParams.MATCH_PARENT;
            host.controller.pause().resume();
            host.frame();
            assertEquals("Home under the pill", 0, GlassTabBar.navBarHeight(nav));

            // The Messages tab's screen under the bar, a chat opening in it, laid out with no frame drawn yet.
            FrameLayout content = new FrameLayout(host.activity);
            host.root.addView(content, 0, new FrameLayout.LayoutParams(full, full));
            FrameLayout chat = new FrameLayout(host.activity);
            chat.setId(chatId);
            content.addView(chat, new FrameLayout.LayoutParams(full, full));
            host.root.measure(View.MeasureSpec.makeMeasureSpec(host.dp(411), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(host.dp(104), View.MeasureSpec.EXACTLY));
            host.root.layout(0, 0, host.dp(411), host.dp(104));
            org.robolectric.shadows.ShadowSystemClock.advanceBy(1, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals("the pill hasn't stepped aside yet", View.VISIBLE, host.bar.getVisibility());
            assertEquals("the chat's message box got a 0", nav, GlassTabBar.navBarHeight(nav));
        } finally {
            synchronized (ids) {
                if (previous == null) ids.remove(GlassTabBar.CHAT_ROOT);
                else ids.put(GlassTabBar.CHAT_ROOT, previous);
            }
        }
    }

    /**
     * #632: on Android 17 the floating pill stayed over an open chat's reply box. While a chat shows on
     * top in the bar's window the floating pill steps aside, as over a story, and shows again once the
     * chat goes. A docked bar keeps its place, since Instagram lays the chat's box out above it.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aChatOnTopHidesTheFloatingPillOnly() {
        int chatId = 0x7f0b0124;
        Map<String, Integer> ids = ReflectionHelpers.getStaticField(GlassTabBar.class, "IDS");
        Integer previous;
        synchronized (ids) { previous = ids.put(GlassTabBar.CHAT_ROOT, chatId); }
        try {
            for (boolean floating : new boolean[] {true, false}) {
                GlassTabBar.resetForTests();
                HookStatus.clear();
                try (GlassHost host = new GlassHost(Color.BLACK, floating, GlassHeight.STANDARD, false, false)) {
                    int nav = host.dp(24);
                    int full = ViewGroup.LayoutParams.MATCH_PARENT;
                    host.controller.pause().resume();
                    host.frame();

                    // The Messages tab's screen under the bar, with a chat opened in it.
                    FrameLayout content = new FrameLayout(host.activity);
                    host.root.addView(content, 0, new FrameLayout.LayoutParams(full, full));
                    FrameLayout chat = new FrameLayout(host.activity);
                    chat.setId(chatId);
                    content.addView(chat, new FrameLayout.LayoutParams(full, full));
                    for (int i = 0; i < 4; i++) host.frame();
                    if (!floating) {
                        assertEquals("a docked bar stays under a chat", View.VISIBLE, host.bar.getVisibility());
                        continue;
                    }
                    assertEquals("hidden over the chat", View.INVISIBLE, host.bar.getVisibility());
                    assertEquals("the chat's reply box stops above the navigation bar", nav, GlassTabBar.navBarHeight(nav));

                    // A profile opened from the chat goes after it in the container, and has the bar.
                    View profile = new View(host.activity);
                    profile.setBackgroundColor(Color.WHITE);
                    content.addView(profile, new FrameLayout.LayoutParams(full, full));
                    host.frame();
                    assertEquals("a screen over the chat", View.VISIBLE, host.bar.getVisibility());
                    content.removeView(profile);
                    host.frame();
                    assertEquals("back on the chat", View.INVISIBLE, host.bar.getVisibility());

                    content.removeView(chat);
                    host.frame();
                    assertEquals("the chat went", View.VISIBLE, host.bar.getVisibility());
                    assertEquals(0, GlassTabBar.navBarHeight(nav));

                    String report = String.join("\n", HookStatus.report());
                    assertTrue(report, report.contains(GlassTabBar.COUNT_CHAT_ASIDE));
                    assertFalse(report, report.contains(GlassTabBar.COUNT_STORY_ASIDE));
                }
            }
        } finally {
            synchronized (ids) {
                if (previous == null) ids.remove(GlassTabBar.CHAT_ROOT);
                else ids.put(GlassTabBar.CHAT_ROOT, previous);
            }
        }
    }

    /**
     * #450: the pill stayed over a story at random until Instagram restarted. A story viewer Instagram
     * keeps in the tree, hidden, isn't the one to watch once a new viewer shows, wherever the new one sits.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void anOldHiddenStoryViewerDoesNotHideTheNewOne() {
        GlassTabBar.resetForTests();
        HookStatus.clear();
        int storyId = 0x7f0b0123;
        Map<String, Integer> ids = ReflectionHelpers.getStaticField(GlassTabBar.class, "IDS");
        Integer previous;
        synchronized (ids) { previous = ids.put(GlassTabBar.STORY_ROOT, storyId); }
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            int full = ViewGroup.LayoutParams.MATCH_PARENT;
            host.controller.pause().resume();
            host.frame();

            FrameLayout content = new FrameLayout(host.activity);
            host.root.addView(content, 0, new FrameLayout.LayoutParams(full, full));
            FrameLayout first = new FrameLayout(host.activity);
            first.setId(storyId);
            content.addView(first, new FrameLayout.LayoutParams(full, full));
            for (int i = 0; i < 4; i++) host.frame();
            assertEquals("hidden over the first story", View.INVISIBLE, host.bar.getVisibility());

            // Instagram closes the first viewer by hiding it and keeps it where it was.
            first.setVisibility(View.GONE);
            for (int i = 0; i < 4; i++) host.frame();
            assertEquals("the story closed", View.VISIBLE, host.bar.getVisibility());

            // The next story opens in a viewer of its own, after the old one.
            FrameLayout second = new FrameLayout(host.activity);
            second.setId(storyId);
            content.addView(second, new FrameLayout.LayoutParams(full, full));
            for (int i = 0; i < 4; i++) host.frame();
            assertEquals("hidden over the new story", View.INVISIBLE, host.bar.getVisibility());

            content.removeView(second);
            for (int i = 0; i < 4; i++) host.frame();
            assertEquals(View.VISIBLE, host.bar.getVisibility());

            // With the hidden one first in the tree, a viewer shown in another container is still found.
            FrameLayout elsewhere = new FrameLayout(host.activity);
            host.root.addView(elsewhere, 1, new FrameLayout.LayoutParams(full, full));
            FrameLayout third = new FrameLayout(host.activity);
            third.setId(storyId);
            elsewhere.addView(third, new FrameLayout.LayoutParams(full, full));
            for (int i = 0; i < 4; i++) host.frame();
            assertEquals("hidden over a story elsewhere", View.INVISIBLE, host.bar.getVisibility());
            assertSame(third, GlassTabBar.storyShownOnTop(host.root));

            // A view that shows after the viewer leaves the bar up, and the report says so once for each one.
            long before = HookStatus.count(FamilyNames.GLASS_TAB_BAR, GlassTabBar.COUNT_STORY_UNDER);
            FrameLayout over = new FrameLayout(host.activity);
            over.setBackgroundColor(Color.WHITE);
            elsewhere.addView(over, new FrameLayout.LayoutParams(full, full));
            for (int i = 0; i < 40; i++) host.frame();
            assertEquals("a screen over the story has the bar", View.VISIBLE, host.bar.getVisibility());
            assertEquals(before + 1, HookStatus.count(FamilyNames.GLASS_TAB_BAR, GlassTabBar.COUNT_STORY_UNDER));
            elsewhere.removeView(over);
            for (int i = 0; i < 40; i++) host.frame();
            assertEquals("hidden once the story is on top again", View.INVISIBLE, host.bar.getVisibility());
            assertEquals(before + 1, HookStatus.count(FamilyNames.GLASS_TAB_BAR, GlassTabBar.COUNT_STORY_UNDER));
        } finally {
            synchronized (ids) {
                if (previous == null) ids.remove(GlassTabBar.STORY_ROOT);
                else ids.put(GlassTabBar.STORY_ROOT, previous);
            }
        }
    }

    /** A pill over Instagram's own place, not floating, leaves the navigation bar's height alone and never asks for insets. */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aPillThatDoesNotFloatLeavesTheNavigationBarsHeight() {
        GlassTabBar.resetForTests();
        HookStatus.clear();
        try (GlassHost host = new GlassHost(Color.BLACK, false, GlassHeight.STANDARD, false, false)) {
            int nav = host.dp(24);
            host.controller.pause().resume();
            host.frame();
            int height = host.bar.getLayoutParams().height;
            assertFalse("nothing to take the height for", GlassTabBar.floatingBarResuming(host.activity));
            assertEquals(nav, GlassTabBar.navBarHeight(nav));
            host.frame();
            assertEquals(height, host.bar.getLayoutParams().height);
            String report = String.join("\n", HookStatus.report());
            assertFalse(report, report.contains(GlassTabBar.COUNT_NAV_BEHIND));
            assertFalse(report, report.contains(GlassTabBar.COUNT_INSETS_AGAIN));
        }
    }

    /**
     * #315: a tab badge's ring goes clear at the width it had, once as usual, then again only while the
     * badge waits to redraw after Instagram strokes it in place, without asking for a frame. The drawable
     * it shares a state with, another background and no background stay as they are.
     */
    @Test
    @Config(sdk = 29)
    public void aBadgesRingGoesClearAndStaysClearWhenInstagramStrokesItAgain() {
        Context context = RuntimeEnvironment.getApplication();
        AtomicInteger asked = new AtomicInteger();
        View badge = new View(context) {
            @Override public void invalidateDrawable(Drawable drawable) {
                asked.incrementAndGet();
                super.invalidateDrawable(drawable);
            }
        };
        GradientDrawable shared = new GradientDrawable();
        shared.setColor(Color.RED);
        shared.setStroke(4, Color.WHITE);
        Drawable dot = shared.getConstantState().newDrawable();
        badge.setBackground(dot);
        badge.layout(0, 0, 40, 40);
        Canvas canvas = new Canvas(Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888));
        badge.draw(canvas);
        Set<Drawable> cleared = new HashSet<>();

        assertTrue("a new ring is cleared", GlassTabBar.clearRing(badge, 4, cleared));
        assertEquals(Color.TRANSPARENT, strokeColor(dot));
        assertEquals("the ring keeps its width", 4, (int) ReflectionHelpers.getField(ReflectionHelpers.getField(dot, "mGradientState"), "mStrokeWidth"));
        assertEquals("the shared state keeps its ring", Color.WHITE, strokeColor(shared));

        badge.draw(canvas);
        assertFalse("a badge with nothing to redraw is left alone", GlassTabBar.clearRing(badge, 4, cleared));

        ((GradientDrawable) badge.getBackground()).setStroke(4, Color.WHITE);
        assertTrue("Instagram's stroke asks for the redraw", badge.isDirty());
        int before = asked.get();
        assertFalse("a ring is counted once", GlassTabBar.clearRing(badge, 4, cleared));
        assertEquals("cleared again before the redraw", Color.TRANSPARENT, strokeColor(dot));
        assertEquals("without asking for a frame", before, asked.get());
        assertSame("the badge still hears its drawable", badge, dot.getCallback());

        View plain = new View(context);
        plain.setBackground(new ColorDrawable(Color.RED));
        assertFalse(GlassTabBar.clearRing(plain, 4, cleared));
        assertFalse(GlassTabBar.clearRing(new View(context), 4, cleared));
    }

    private static int strokeColor(Drawable drawable) {
        ColorStateList colors = ReflectionHelpers.getField(ReflectionHelpers.getField(drawable, "mGradientState"), "mStrokeColors");
        return colors.getDefaultColor();
    }

    /** Only a floating pill is lifted, by its step's dp; Standard, no choice and a bar that doesn't float stay put. */
    @Test
    public void onlyAFloatingPillIsLiftedByItsStep() {
        float density = 2.625f;
        assertEquals(0, GlassTabBar.liftPx(GlassLift.STANDARD, true, density));
        assertEquals(Math.round(8 * density), GlassTabBar.liftPx(GlassLift.MORE, true, density));
        assertEquals(Math.round(16 * density), GlassTabBar.liftPx(GlassLift.MOST, true, density));
        for (GlassLift lift : GlassLift.values()) assertEquals(lift.name(), 0, GlassTabBar.liftPx(lift, false, density));
        assertEquals(0, GlassTabBar.liftPx(null, true, density));
        assertEquals(GlassLift.STANDARD, Settings.GLASS_TAB_BAR_LIFT.defaultValue);
    }

    /** Tab bar corners (#144): each step keeps its dp up to half the height, and no choice read is Standard. */
    @Test
    public void cornersKeepTheirDpUpToHalfTheHeight() {
        float density = 2.625f;
        float tall = 50 * density;
        assertEquals(Math.round(12 * density), GlassTabBar.cornerPx(GlassCorners.STANDARD, false, tall, density), 0f);
        assertEquals(Math.round(8 * density), GlassTabBar.cornerPx(GlassCorners.STANDARD, true, tall, density), 0f);
        assertEquals(Math.round(20 * density), GlassTabBar.cornerPx(GlassCorners.ROUNDER, false, tall, density), 0f);
        assertEquals(Math.round(14 * density), GlassTabBar.cornerPx(GlassCorners.ROUNDER, true, tall, density), 0f);
        assertEquals(tall / 2f, GlassTabBar.cornerPx(GlassCorners.ROUND, false, tall, density), 0f);
        assertEquals(tall / 2f, GlassTabBar.cornerPx(GlassCorners.ROUND, true, tall, density), 0f);
        assertEquals("never past half the height", 10f, GlassTabBar.cornerPx(GlassCorners.ROUNDER, false, 20f, density), 0f);
        assertEquals(0f, GlassTabBar.cornerPx(GlassCorners.ROUND, false, -4f, density), 0f);
        assertEquals(Math.round(12 * density), GlassTabBar.cornerPx(null, false, tall, density), 0f);
        assertEquals(GlassCorners.STANDARD, Settings.GLASS_TAB_BAR_CORNERS.defaultValue);
    }

    /**
     * Fully round (#144) gives the pill half circle ends: the spot a 12dp corner fills stays clear and the
     * middle of the end is glass. The selected tab's highlight is as round, so its corner spot stays unlit.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void fullyRoundCornersGiveThePillAndItsHighlightRoundEnds() throws Exception {
        GlassTabBar.animationsOnForTests = false;
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            Settings.GLASS_TAB_BAR_CORNERS.save(GlassCorners.ROUND);
            GlassTabBar.apply(host.activity);
            host.layout();
            int outer = GlassTabBar.outerPx(host.bar.getWidth(), host.density);
            int top = host.dp(1);
            try (Pixels plain = host.background()) {
                assertEquals("where a 12dp corner fills, a round end is clear", 0,
                        plain.bitmap.getPixel(outer + host.dp(3), top + host.dp(6)));
                RectF drawn = ReflectionHelpers.getField(host.bar.getBackground(), "rect");
                int middle = Math.round((drawn.top + drawn.bottom) / 2f);
                assertTrue("the round end's middle is glass", Color.red(plain.bitmap.getPixel(outer + host.dp(3), middle)) > 5);
                assertTrue(host.bar.getChildAt(0).performClick());
                try (Pixels active = host.background()) {
                    RectF slot = ReflectionHelpers.getField(host.bar.getBackground(), "capsule");
                    int x = Math.round(slot.left) + host.dp(2);
                    int y = Math.round(slot.top) + host.dp(4);
                    assertEquals("an 8dp corner would light this spot; a round one leaves it",
                            Color.red(plain.bitmap.getPixel(x, y)), Color.red(active.bitmap.getPixel(x, y)), 2);
                    int inside = Math.round((slot.top + slot.bottom) / 2f);
                    assertTrue("the highlight itself is lit", Color.red(active.bitmap.getPixel(x, inside))
                            > Color.red(plain.bitmap.getPixel(x, inside)) + 10);
                }
            }
            host.capture("dark-floating-round-selected-0");
        }
    }

    /**
     * Instagram's newer bar marks the selected tab with a dark capsule, as that tab's background (seen on
     * the S22's account). The pill draws its own capsule, so each tab's background comes off under the
     * glass, a ripple holding a capsule's included, and comes off again on the next frame when Instagram
     * puts it back. A bare ripple, a tab's touch feedback, stays.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void theTabsOwnCapsulesComeOffUnderTheGlass() throws Exception {
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            for (int i = 0; i < host.bar.getChildCount(); i++) host.bar.getChildAt(i).setBackgroundColor(0xff25292e);
            host.bar.getChildAt(3).setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff), new ColorDrawable(0xff25292e), null));
            RippleDrawable feedback = new RippleDrawable(ColorStateList.valueOf(0x33ffffff), null, new ColorDrawable(Color.WHITE));
            host.bar.getChildAt(4).setBackground(feedback);
            GlassTabBar.apply(host.activity);
            host.layout();
            for (int i = 0; i < 4; i++) assertNull("tab " + i, host.bar.getChildAt(i).getBackground());
            assertSame("a bare ripple is the tab's touch feedback", feedback, host.bar.getChildAt(4).getBackground());

            assertTrue(host.bar.getChildAt(2).performClick());
            host.bar.getChildAt(2).setBackgroundColor(0xff25292e);
            host.bar.getViewTreeObserver().dispatchOnPreDraw();
            assertNull("put back by Instagram, it comes off again", host.bar.getChildAt(2).getBackground());
            assertTrue("the click still reached Instagram", host.bar.getChildAt(2).isSelected());
        }
    }

    /**
     * The registry held every restyled bar, its activity and its recorded backdrop for good, since
     * the bar's Glass held the bar (audit 2026-10-12). A destroyed activity's bar leaves it at once,
     * with no backdrop catch-up left waiting and no backdrop kept, round after round.
     */
    @Test
    public void aDestroyedActivitysBarLeavesTheRegistry() {
        for (int round = 0; round < 3; round++) {
            GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false);
            Object pill;
            try {
                GlassTabBar.apply(host.activity);
                assertTrue(registry().containsKey(host.bar));
                pill = host.bar.getBackground();
                arrangeCatchUp(pill);
                // Robolectric draws on no hardware canvas, so no backdrop is ever recorded here. One
                // is planted, so that letting go of it is what's checked.
                ReflectionHelpers.setField(pill, "node", new android.graphics.RenderNode("planted"));
                ReflectionHelpers.setField(pill, "recorded", true);
            } finally {
                host.close();
            }
            assertFalse("a catch-up still waits for a destroyed bar", (boolean) ReflectionHelpers.getField(pill, "catchUpPending"));
            assertNull("the backdrop was kept", ReflectionHelpers.getField(pill, "node"));
            assertFalse((boolean) ReflectionHelpers.getField(pill, "recorded"));
        }
    }

    /**
     * Instagram rebuilding its tab bar in a living activity: the new bar is restyled, and the old one
     * isn't held by the registry, so it goes once nothing else holds it.
     */
    @Test
    public void aReplacedBarIsRestyledAndTheOldOneCanBeCollected() throws Exception {
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            GlassTabBar.apply(host.activity);
            arrangeCatchUp(host.bar.getBackground());
            java.lang.ref.WeakReference<View> old = new java.lang.ref.WeakReference<>(host.bar);
            Class<?> pillType = host.bar.getBackground().getClass();

            host.replaceBar();
            GlassTabBar.apply(host.activity);

            assertTrue("the new bar wasn't restyled", registry().containsKey(host.bar));
            assertSame(pillType, host.bar.getBackground().getClass());
            for (int i = 0; i < 50 && old.get() != null; i++) {
                ShadowLooper.idleMainLooper();
                System.gc();
                Thread.sleep(5);
            }
            assertNull("the registry kept the replaced bar", old.get());
        }
    }

    /**
     * Discussion #1050: switching accounts builds a new tab bar after the activity resumed, so the restyle on
     * resume never saw it. Once the old bar leaves its window the new one gets the glass, and with Glass tab
     * bar off it doesn't.
     */
    @Test
    public void aBarBuiltAfterAnAccountSwitchGetsTheGlass() {
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            GlassTabBar.nowInFront(host.activity);
            GlassTabBar.apply(host.activity);
            Class<?> pillType = host.bar.getBackground().getClass();

            host.replaceBar();
            ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS);

            assertTrue("the new bar has no glass", GlassTabBar.wearsGlass(host.bar));
            assertSame(pillType, host.bar.getBackground().getClass());

            Settings.GLASS_TAB_BAR.save(false);
            host.replaceBar();
            ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS);
            assertFalse("restyled with Glass tab bar off", GlassTabBar.wearsGlass(host.bar));
        }
    }

    /**
     * #1024: under the Classic layout with Glass tab bar off, Instagram's floating bar style runs the Reels viewer
     * to the window's foot behind Instagram's own bar, which covered clear mode's exit button. The viewer stops
     * at the bar's top, keeps its size while the bar slides, and runs to the foot again over a reel opened from a
     * post (bar hidden), on Instagram's choice, and with the glass on.
     */
    @Test
    public void aReelStopsAboveInstagramsOwnBarUnderTheClassicLayout() {
        Map<String, Integer> ids = ReflectionHelpers.getStaticField(GlassTabBar.class, "IDS");
        Map<String, Integer> before = new java.util.HashMap<>();
        synchronized (ids) {
            for (String name : new String[]{GlassTabBar.TAB_BAR, GlassTabBar.REELS_ROOT, GlassTabBar.REELS_TAB}) {
                before.put(name, ids.get(name));
            }
            ids.put(GlassTabBar.TAB_BAR, 0x7f0b0140);
            ids.put(GlassTabBar.REELS_ROOT, 0x7f0b0141);
            ids.put(GlassTabBar.REELS_TAB, 0x7f0b0142);
        }
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        try {
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
            Settings.GLASS_TAB_BAR.save(false);
            Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.save(false);
            Settings.GLASS_TAB_BAR_SLIDE.save(false);
            Settings.GLASS_TAB_BAR_REELS_HIDE.save(GlassReelsHide.NEVER);
            Settings.TAB_BAR_LAYOUT.save(app.hushgram.extension.instagram.reels.TabBarLayoutChoice.INSTAGRAM);
            Activity activity = controller.get();
            FrameLayout root = new FrameLayout(activity);
            FrameLayout viewer = new FrameLayout(activity);
            viewer.setId(0x7f0b0141);
            root.addView(viewer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout bar = new LinearLayout(activity);
            bar.setId(0x7f0b0140);
            int tall = Math.round(52 * activity.getResources().getDisplayMetrics().density);
            root.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, tall, Gravity.BOTTOM));
            activity.setContentView(root);
            ShadowLooper.idleMainLooper();

            // Instagram's choice, or Classic while paused, puts no watcher on the window.
            GlassTabBar.apply(activity);
            assertNull("watched on Instagram's choice", PlainReelRoom.of(bar));
            Settings.TAB_BAR_LAYOUT.save(app.hushgram.extension.instagram.reels.TabBarLayoutChoice.CLASSIC);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            GlassTabBar.apply(activity);
            assertNull("watched while paused", PlainReelRoom.of(bar));
            PauseForTests.resume();

            GlassTabBar.apply(activity);
            PlainReelRoom room = PlainReelRoom.of(bar);
            assertNotNull("Instagram's own bar isn't watched", room);
            int cover = PlainReelRoom.cover(bar);
            assertTrue("the bar covers the reel's foot: " + cover, cover >= tall);
            room.onPreDraw();
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) viewer.getLayoutParams();
            assertEquals("the reel stops at the bar's top", cover, margins.bottomMargin);

            bar.setTranslationY(tall);
            org.robolectric.shadows.ShadowSystemClock.advanceBy(PlainReelRoom.LOOK_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
            room.onPreDraw();
            assertEquals("the reel kept its size as the bar slid", cover, margins.bottomMargin);
            bar.setTranslationY(0);

            bar.setVisibility(View.GONE);
            room.onPreDraw();
            assertEquals("a reel opened from a post runs to the foot", 0, margins.bottomMargin);
            bar.setVisibility(View.VISIBLE);
            room.onPreDraw();
            assertEquals(cover, margins.bottomMargin);

            Settings.TAB_BAR_LAYOUT.save(app.hushgram.extension.instagram.reels.TabBarLayoutChoice.INSTAGRAM);
            room.onPreDraw();
            assertEquals("Instagram's choice keeps Instagram's layout", 0, margins.bottomMargin);

            // Instagram's own margin stays.
            Settings.TAB_BAR_LAYOUT.save(app.hushgram.extension.instagram.reels.TabBarLayoutChoice.CLASSIC);
            margins.bottomMargin = 7;
            viewer.setLayoutParams(margins);
            room.onPreDraw();
            assertEquals(7, margins.bottomMargin);
        } finally {
            Settings.TAB_BAR_LAYOUT.resetToDefault();
            Settings.GLASS_TAB_BAR_REELS_HIDE.resetToDefault();
            controller.pause().stop().destroy();
            synchronized (ids) {
                for (Map.Entry<String, Integer> entry : before.entrySet()) {
                    if (entry.getValue() == null) ids.remove(entry.getKey());
                    else ids.put(entry.getKey(), entry.getValue());
                }
            }
        }
    }

    /** The names of Instagram's own bar styles, as its enum keeps them. */
    private enum BarStyle { FLOATING, FIXED, FIXED_IN_FLOATING_POSITION }

    /**
     * #1187: on Instagram's choice with Glass tab bar off, Instagram trades its floating bar for a solid one on
     * Reels and stops every screen above it, a black band under the reel. With Run Reels behind the tab bar on,
     * the solid bar isn't asked for, the reel keeps the window's foot, and its caption sits above the bar with
     * the pill's gap. It drops back over a reel opened from a post (bar hidden), with a bar of Instagram's that
     * doesn't float, and with the switch off, where Instagram gets its solid bar too.
     */
    @Test
    public void aReelRunsBehindInstagramsOwnFloatingBar() {
        int barId = 0x7f0b0140, rootId = 0x7f0b0141, mediaId = 0x7f0b0143, infoId = 0x7f0b0144, styleId = 0x7f0b0145;
        GlassTabBar.idForTests(GlassTabBar.TAB_BAR, barId);
        GlassTabBar.idForTests(GlassTabBar.REELS_ROOT, rootId);
        GlassTabBar.idForTests(GlassTabBar.REELS_TAB, 0x7f0b0142);
        GlassTabBar.idForTests(GlassTabBar.REEL_MEDIA, mediaId);
        GlassTabBar.idForTests(GlassTabBar.REEL_INFO, infoId);
        GlassTabBar.idForTests(GlassTabBar.SCRUBBER, 0);
        GlassTabBar.idForTests(GlassTabBar.REEL_FOOTERS, 0);
        GlassTabBar.idForTests(PlainReelRoom.STYLE_TAG, styleId);
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        try {
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
            Settings.GLASS_TAB_BAR.save(false);
            Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.save(false);
            Settings.GLASS_TAB_BAR_SLIDE.save(false);
            Settings.GLASS_TAB_BAR_REELS_HIDE.save(GlassReelsHide.NEVER);
            Settings.TAB_BAR_LAYOUT.save(app.hushgram.extension.instagram.reels.TabBarLayoutChoice.INSTAGRAM);
            Settings.GLASS_TAB_BAR_REELS_BEHIND.save(false);
            assertTrue("switch off: Instagram's solid bar", GlassTabBar.solidBarForReels(1));
            Settings.GLASS_TAB_BAR_REELS_BEHIND.save(true);
            assertFalse("the bar keeps floating", GlassTabBar.solidBarForReels(1));
            assertFalse("a bar nobody asked to be solid", GlassTabBar.solidBarForReels(0));
            for (app.hushgram.extension.instagram.reels.TabBarLayoutChoice layout
                    : app.hushgram.extension.instagram.reels.TabBarLayoutChoice.values()) {
                Settings.TAB_BAR_LAYOUT.save(layout);
                assertEquals(layout + " keeps its own bar",
                        layout != app.hushgram.extension.instagram.reels.TabBarLayoutChoice.INSTAGRAM, GlassTabBar.solidBarForReels(1));
            }
            Settings.TAB_BAR_LAYOUT.save(app.hushgram.extension.instagram.reels.TabBarLayoutChoice.INSTAGRAM);
            // #1063: a floating glass pill that runs Reels behind itself keeps Instagram's bar floating too, so no
            // screen gets the solid bar's margin and its black band under the reel. Docked, the glass leaves it.
            Settings.GLASS_TAB_BAR.save(true);
            Settings.GLASS_TAB_BAR_FLOAT.save(true);
            assertFalse("the glass runs Reels behind its pill", GlassTabBar.solidBarForReels(1));
            Settings.GLASS_TAB_BAR_FLOAT.save(false);
            assertTrue("a docked glass bar", GlassTabBar.solidBarForReels(1));
            Settings.GLASS_TAB_BAR_FLOAT.resetToDefault();
            Settings.GLASS_TAB_BAR.save(false);

            Activity activity = controller.get();
            float density = activity.getResources().getDisplayMetrics().density;
            FrameLayout root = new FrameLayout(activity);
            FrameLayout viewer = new FrameLayout(activity);
            viewer.setId(rootId);
            root.addView(viewer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            FrameLayout column = new FrameLayout(activity);
            viewer.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            swipeToANewReel(column, mediaId, infoId);
            LinearLayout bar = new LinearLayout(activity);
            bar.setId(barId);
            bar.setTag(styleId, BarStyle.FLOATING);
            int tall = Math.round(64 * density);
            root.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, tall, Gravity.BOTTOM));
            activity.setContentView(root);
            ShadowLooper.idleMainLooper();
            View band = (View) ((View) viewer.findViewById(infoId).getParent()).getParent();

            // Turned on in the settings, which close over the activity without a resume.
            Settings.GLASS_TAB_BAR_REELS_BEHIND.save(false);
            GlassTabBar.apply(activity);
            assertNull("switch off", PlainReelRoom.of(bar));
            Settings.GLASS_TAB_BAR_REELS_BEHIND.save(true);
            GlassTabBar.settingsClosed(activity);
            PlainReelRoom room = PlainReelRoom.of(bar);
            assertNotNull("Instagram's floating bar isn't watched", room);
            room.onPreDraw();
            assertEquals("the reel runs to the window's foot", 0, ((ViewGroup.MarginLayoutParams) viewer.getLayoutParams()).bottomMargin);
            int clear = PlainReelRoom.cover(bar) + Math.round(GlassTabBar.REELS_GAP_DP * density);
            assertEquals("the caption clears the bar by the pill's gap", clear, raisedBy(band));
            assertTrue("a seek bar, glow or blur leaves it to that", GlassTabBar.placesReels(bar));
            assertTrue(GlassTabBar.reelsBehindThePlainBar());
            room.onPreDraw();
            assertEquals("once, not again each frame", clear, raisedBy(band));

            bar.setVisibility(View.GONE);
            room.onPreDraw();
            assertEquals("a reel opened from a post is left as Instagram lays it out", 0, raisedBy(band));
            bar.setVisibility(View.VISIBLE);
            room.onPreDraw();
            assertEquals(clear, raisedBy(band));

            bar.setTag(styleId, BarStyle.FIXED_IN_FLOATING_POSITION);
            room.onPreDraw();
            assertEquals("a solid bar already has the reel stop above it", 0, raisedBy(band));
            assertFalse(GlassTabBar.placesReels(bar));
            bar.setTag(styleId, BarStyle.FLOATING);
            Settings.GLASS_TAB_BAR_REELS_BEHIND.save(false);
            room.onPreDraw();
            assertEquals("switch off", 0, raisedBy(band));
            assertFalse(GlassTabBar.reelsBehindThePlainBar());
        } finally {
            Settings.TAB_BAR_LAYOUT.resetToDefault();
            Settings.GLASS_TAB_BAR_REELS_HIDE.resetToDefault();
            Settings.GLASS_TAB_BAR_REELS_BEHIND.resetToDefault();
            controller.pause().stop().destroy();
            for (String name : new String[]{GlassTabBar.TAB_BAR, GlassTabBar.REELS_ROOT, GlassTabBar.REELS_TAB, GlassTabBar.REEL_MEDIA,
                    GlassTabBar.REEL_INFO, GlassTabBar.SCRUBBER, GlassTabBar.REEL_FOOTERS, PlainReelRoom.STYLE_TAG}) {
                GlassTabBar.idForTests(name, null);
            }
        }
    }

    /** How far up [band]'s content was moved: its scroll and its translation together. */
    private static int raisedBy(View band) {
        return band.getScrollY() - Math.round(band.getTranslationY());
    }

    /**
     * Discussion #1050: the old account's bar, hidden, can stay ahead of the new one. The resume's restyle
     * picks the shown bar, and a hidden bar that wears the glass hands it on to a shown one that came later.
     */
    @Test
    public void aHiddenOldBarLeavesTheGlassToTheShownNewOne() {
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            GlassTabBar.nowInFront(host.activity);
            LinearLayout old = host.bar;
            ViewGroup.LayoutParams params = old.getLayoutParams();
            old.setVisibility(View.GONE);
            LinearLayout shown = host.newBarForTests();
            host.root.addView(shown, params);
            host.bar = shown;
            host.layout();
            // A resume with both there restyles the shown one, not the hidden one ahead of it.
            GlassTabBar.apply(host.activity);
            assertTrue("the resume left the shown bar plain", GlassTabBar.wearsGlass(shown));
            assertFalse("the resume restyled a hidden bar", GlassTabBar.wearsGlass(old));

            shown.setVisibility(View.GONE);
            LinearLayout later = host.newBarForTests();
            host.root.addView(later, params);
            host.bar = later;
            assertFalse(GlassTabBar.wearsGlass(later));
            shown.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue("the hidden bar kept the glass to itself", GlassTabBar.wearsGlass(later));
        }
    }

    /**
     * A bar taken off its window for a while keeps its glass: the backdrop catch-up waiting on it is
     * dropped, and back on the window it's restyled each frame again.
     */
    @Test
    public void aBarOffItsWindowForAWhileKeepsItsGlass() {
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            GlassTabBar.apply(host.activity);
            Object pill = host.bar.getBackground();
            arrangeCatchUp(pill);

            ViewGroup.LayoutParams params = host.bar.getLayoutParams();
            host.root.removeView(host.bar);
            assertFalse("a catch-up still waits on a bar off its window", (boolean) ReflectionHelpers.getField(pill, "catchUpPending"));
            assertTrue("off its window for a while, the bar lost its glass", registry().containsKey(host.bar));

            host.root.addView(host.bar, params);
            host.layout();
            host.bar.setBackground(new ColorDrawable(Color.RED));
            host.bar.getViewTreeObserver().dispatchOnPreDraw();
            assertSame("back on its window, the bar wasn't restyled", pill, host.bar.getBackground());
            arrangeCatchUp(pill);
        }
    }

    /**
     * Slide across the tabs (#136): a finger slid along the pill carries the capsule, centered on the
     * finger, nothing opens while it's down, and lifting it over a tab opens that tab, where the capsule
     * then settles.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aFingerSlidAlongThePillCarriesTheCapsuleAndOpensTheTabItLiftsOver() {
        GlassTabBar.animationsOnForTests = false;
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            Settings.GLASS_TAB_BAR_SLIDE.save(true);
            assertTrue(host.bar.getChildAt(0).performClick());
            GlassTabBar.apply(host.activity);
            host.layout();
            Window.Callback callback = host.activity.getWindow().getCallback();
            int[] at = new int[2];
            host.bar.getLocationOnScreen(at);
            float y = at[1] + host.bar.getHeight() / 2f;
            View first = host.bar.getChildAt(0);
            View fourth = host.bar.getChildAt(3);
            float from = (first.getLeft() + first.getRight()) / 2f;
            float to = (fourth.getLeft() + fourth.getRight()) / 2f;
            long down = SystemClock.uptimeMillis();
            send(callback, down, down, MotionEvent.ACTION_DOWN, at[0] + from, y);
            send(callback, down, down + 16, MotionEvent.ACTION_MOVE, at[0] + from + host.dp(30), y);
            send(callback, down, down + 32, MotionEvent.ACTION_MOVE, at[0] + to, y);
            try (Pixels ignored = host.background()) {
                RectF slot = ReflectionHelpers.getField(host.bar.getBackground(), "capsule");
                assertEquals("the capsule sits on the finger", to, slot.centerX(), 0.5f);
            }
            assertEquals("nothing opens while the finger is down", 1, host.clicks.get());

            send(callback, down, down + 48, MotionEvent.ACTION_UP, at[0] + to, y);
            assertEquals(2, host.clicks.get());
            assertTrue(fourth.isSelected());
            try (Pixels ignored = host.background()) {
                RectF slot = ReflectionHelpers.getField(host.bar.getBackground(), "capsule");
                assertEquals("the capsule settles on the tab", to, slot.centerX(), 0.5f);
            }
        }
    }

    /** Off, the same slide is Instagram's: the window isn't wrapped and the capsule stays on the open tab. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void withTheSwitchOffASlideMovesNothing() {
        GlassTabBar.animationsOnForTests = false;
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            Window.Callback before = host.activity.getWindow().getCallback();
            assertTrue(host.bar.getChildAt(0).performClick());
            GlassTabBar.apply(host.activity);
            host.layout();
            assertSame("no watcher without the switch", before, host.activity.getWindow().getCallback());
            View first = host.bar.getChildAt(0);
            int[] at = new int[2];
            host.bar.getLocationOnScreen(at);
            float y = at[1] + host.bar.getHeight() / 2f;
            float from = (first.getLeft() + first.getRight()) / 2f;
            long down = SystemClock.uptimeMillis();
            send(before, down, down, MotionEvent.ACTION_DOWN, at[0] + from, y);
            send(before, down, down + 16, MotionEvent.ACTION_MOVE, at[0] + from + host.dp(200), y);
            try (Pixels ignored = host.background()) {
                RectF slot = ReflectionHelpers.getField(host.bar.getBackground(), "capsule");
                assertTrue("the capsule stays on the open tab", slot.centerX() < first.getRight());
            }
            send(before, down, down + 32, MotionEvent.ACTION_CANCEL, at[0] + from + host.dp(200), y);
        }
    }

    @Test
    public void aSlidCapsuleCentersOnTheFingerInsideThePill() {
        assertEquals(150f, GlassTabBar.followLeft(200f, 100f, 10f, 500f), 0f);
        assertEquals("held at the left end", 10f, GlassTabBar.followLeft(20f, 100f, 10f, 500f), 0f);
        assertEquals("held at the right end", 400f, GlassTabBar.followLeft(490f, 100f, 10f, 500f), 0f);
        assertEquals("no room to move", 10f, GlassTabBar.followLeft(200f, 600f, 10f, 500f), 0f);
    }

    /** The liquid look's shapes (#65): Search's circle at the pill's end, and the pill shrinking to a circle at its start. */
    @Test
    public void theLiquidLookSplitsSearchOffAndShrinksThePillToACircle() {
        RectF pill = new RectF(40, 2, 780, 102);
        RectF holder = new RectF();
        RectF circle = new RectF();
        assertTrue(GlassTabBar.splitOffSearch(pill, 16, false, holder, circle));
        assertEquals(new RectF(680, 2, 780, 102), circle);
        assertEquals(new RectF(40, 2, 664, 102), holder);
        assertTrue("right to left, Search goes to the left", GlassTabBar.splitOffSearch(pill, 16, true, holder, circle));
        assertEquals(new RectF(40, 2, 140, 102), circle);
        assertEquals(new RectF(156, 2, 780, 102), holder);
        RectF narrow = new RectF(0, 0, 300, 100);
        assertFalse("no room for two tabs beside the circle", GlassTabBar.splitOffSearch(narrow, 16, false, holder, circle));
        assertEquals(narrow, holder);
        assertTrue(circle.isEmpty());

        RectF from = new RectF(40, 2, 664, 102);
        RectF into = new RectF();
        GlassTabBar.shrunkHolder(from, false, 0f, into);
        assertEquals(from, into);
        GlassTabBar.shrunkHolder(from, false, 0.5f, into);
        assertEquals(new RectF(40, 2, 402, 102), into);
        GlassTabBar.shrunkHolder(from, false, 1f, into);
        assertEquals(new RectF(40, 2, 140, 102), into);
        GlassTabBar.shrunkHolder(from, true, 1f, into);
        assertEquals("right to left, the circle is at the right", new RectF(564, 2, 664, 102), into);

        assertEquals(50f, GlassTabBar.slotMiddle(0f, 400f, 4, 0), 0f);
        assertEquals(350f, GlassTabBar.slotMiddle(0f, 400f, 4, 3), 0f);
    }

    /** Where [tab] shows across the bar: its middle as laid out, plus how far it was moved. */
    private static float shownMiddle(View tab) {
        return (tab.getLeft() + tab.getRight()) / 2f + tab.getTranslationX();
    }

    /**
     * #65: the liquid look puts Search in a round glass circle of its own at the pill's end (the left, right to
     * left), spreads the other tabs over the round pill beside it in their order, and leaves the gap between
     * the two clear. On dark and light glass. Opened, Search gets a round highlight inside its circle.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void theLiquidLookPutsSearchInItsOwnCircleBesideARoundPill() throws Exception {
        GlassTabBar.animationsOnForTests = false;
        for (int base : new int[]{Color.BLACK, Color.WHITE}) {
            for (boolean rtl : new boolean[]{false, true}) {
                try (GlassHost host = new GlassHost(base, true, GlassHeight.STANDARD, rtl, false)) {
                    host.nameSearch(1);
                    Settings.GLASS_TAB_BAR_LIQUID.save(true);
                    assertTrue(host.bar.getChildAt(0).performClick());
                    GlassTabBar.apply(host.activity);
                    host.frame();
                    host.frame();
                    String where = (base == Color.BLACK ? "dark" : "light") + (rtl ? " rtl" : " ltr");
                    Object glass = host.glass();
                    RectF holder = new RectF(ReflectionHelpers.<RectF>getField(glass, "holder"));
                    RectF circle = new RectF(ReflectionHelpers.<RectF>getField(glass, "circle"));
                    assertFalse(where, circle.isEmpty());
                    assertEquals(where + ": a circle", circle.width(), circle.height(), 0.01f);
                    assertTrue(where + ": at the pill's end", rtl ? circle.right < holder.left : circle.left > holder.right);
                    View search = host.bar.getChildAt(1);
                    assertEquals(where + ": Search sits in its circle", circle.centerX(), shownMiddle(search), 1f);
                    java.util.List<View> others = new java.util.ArrayList<>();
                    for (int i : new int[]{0, 2, 3, 4}) others.add(host.bar.getChildAt(i));
                    others.sort((one, other) -> Integer.compare(one.getLeft(), other.getLeft()));
                    float gap = -1f;
                    for (int k = 0; k < others.size(); k++) {
                        float middle = shownMiddle(others.get(k));
                        assertTrue(where + ": tab " + k + " sits on the pill", middle > holder.left && middle < holder.right);
                        if (k > 0) {
                            float step = middle - shownMiddle(others.get(k - 1));
                            assertTrue(where + ": order kept", step > 0f);
                            if (gap >= 0f) assertEquals(where + ": evenly spread", gap, step, 1.5f);
                            gap = step;
                        }
                    }
                    try (Pixels pixels = host.background()) {
                        int y = Math.round(circle.centerY());
                        int clear = base == Color.BLACK ? 1 : 60;
                        int between = Math.round(rtl ? (circle.right + holder.left) / 2f : (holder.right + circle.left) / 2f);
                        assertTrue(where + ": the gap shows what's behind", Color.alpha(pixels.bitmap.getPixel(between, y)) < clear);
                        assertTrue(where + ": the pill is drawn", Color.alpha(pixels.bitmap.getPixel(Math.round(holder.centerX()), y)) > 200);
                        assertTrue(where + ": the circle is drawn", Color.alpha(pixels.bitmap.getPixel(Math.round(circle.centerX()), y)) > 200);
                        int cornerX = Math.round(holder.left) + host.dp(6);
                        int cornerY = Math.round(holder.top) + host.dp(3);
                        assertTrue(where + ": the pill's ends are round, past where a 12dp corner fills",
                                Color.alpha(pixels.bitmap.getPixel(cornerX, cornerY)) < clear);
                    }
                    host.capture("liquid-" + (base == Color.BLACK ? "dark" : "light") + (rtl ? "-rtl" : "-ltr"));

                    assertTrue(search.performClick());
                    try (Pixels ignored = host.background()) {
                        RectF slot = ReflectionHelpers.getField(host.bar.getBackground(), "capsule");
                        assertEquals(where + ": the highlight sits in Search's circle", circle.centerX(), slot.centerX(), 1f);
                        assertEquals(where + ": and is round", slot.width(), slot.height(), 1f);
                    }
                }
            }
        }
    }

    /**
     * #843: Instagram's floating tab bar pads itself 20 dp each side (16 dp plus 4), so with the liquid look
     * Search's circle at the pill's end sits in that padding. Its whole icon still shows there, where a bar
     * clipping its tabs to its padding cut off everything past the padding's edge, and the other tabs spread
     * over the pill beside it, as far in from its one end as from the other. Right to left too.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void searchsCircleShowsItsWholeIconOnInstagramsPaddedBar() throws Exception {
        GlassTabBar.animationsOnForTests = false;
        for (boolean rtl : new boolean[]{false, true}) {
            try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, rtl, false)) {
                host.nameSearch(1);
                int instagrams = host.dp(20);
                host.bar.setPadding(instagrams, 0, instagrams, 0);
                Settings.GLASS_TAB_BAR_LIQUID.save(true);
                assertTrue(host.bar.getChildAt(0).performClick());
                GlassTabBar.apply(host.activity);
                host.frame();
                host.frame();
                String where = rtl ? "rtl" : "ltr";
                Object glass = host.glass();
                RectF holder = new RectF(ReflectionHelpers.<RectF>getField(glass, "holder"));
                RectF circle = new RectF(ReflectionHelpers.<RectF>getField(glass, "circle"));
                assertFalse(where, circle.isEmpty());
                View search = host.bar.getChildAt(1);
                assertEquals(where + ": Search sits in its circle", circle.centerX(), shownMiddle(search), 1f);

                // Every pixel of Search's icon, the tab drawn on its own with the icon and without it, that falls
                // inside its circle has to change on the whole screen too when the icon goes.
                ImageView icon = (ImageView) search;
                RectF inside = new RectF(circle);
                inside.inset(host.dp(3), host.dp(3));
                int expected = 0;
                int shown = 0;
                try (Pixels alone = new Pixels(search.getWidth(), search.getHeight());
                     Pixels aloneBare = new Pixels(search.getWidth(), search.getHeight());
                     Pixels screen = new Pixels(host.root.getWidth(), host.root.getHeight());
                     Pixels screenBare = new Pixels(host.root.getWidth(), host.root.getHeight())) {
                    drawOn(search, alone);
                    drawOn(host.root, screen);
                    icon.setImageAlpha(0);
                    drawOn(search, aloneBare);
                    drawOn(host.root, screenBare);
                    icon.setImageAlpha(255);
                    float dx = host.bar.getLeft() + search.getLeft() + search.getTranslationX();
                    float dy = host.bar.getTop() + search.getTop() + search.getTranslationY();
                    for (int y = 0; y < alone.bitmap.getHeight(); y++) {
                        for (int x = 0; x < alone.bitmap.getWidth(); x++) {
                            if (apart(alone.bitmap.getPixel(x, y), aloneBare.bitmap.getPixel(x, y)) < 120) continue;
                            float barX = search.getLeft() + search.getTranslationX() + x;
                            float barY = search.getTop() + search.getTranslationY() + y;
                            if (!inside.contains(barX, barY)) continue;
                            expected++;
                            int screenX = Math.round(dx + x);
                            int screenY = Math.round(dy + y);
                            if (apart(screen.bitmap.getPixel(screenX, screenY), screenBare.bitmap.getPixel(screenX, screenY)) >= 30) shown++;
                        }
                    }
                }
                assertTrue(where + ": the icon is there to check, " + expected + " px in " + inside + " from a tab at "
                        + (search.getLeft() + search.getTranslationX()) + "," + search.getTop() + " " + search.getWidth()
                        + "x" + search.getHeight(), expected > 100);
                assertTrue(where + ": Search's whole icon shows in its circle, " + shown + " of " + expected + " px",
                        shown >= expected * 0.97f);

                java.util.List<View> others = new java.util.ArrayList<>();
                for (int i : new int[]{0, 2, 3, 4}) others.add(host.bar.getChildAt(i));
                others.sort((one, other) -> Integer.compare(one.getLeft(), other.getLeft()));
                float first = shownMiddle(others.get(0)) - holder.left;
                float last = holder.right - shownMiddle(others.get(others.size() - 1));
                assertEquals(where + ": the tabs sit in the pill's middle, " + first + " in from one end and "
                        + last + " from the other", first, last, 2f);
                host.capture("liquid-padded-" + where);
            }
        }
    }

    /** Draws [view] on its own onto [pixels], over black. */
    private static void drawOn(View view, Pixels pixels) {
        pixels.bitmap.eraseColor(Color.BLACK);
        view.draw(new Canvas(pixels.bitmap));
    }

    /** How far apart two colors are: the sum of their channels' differences. */
    private static int apart(int one, int other) {
        return Math.abs(Color.red(one) - Color.red(other)) + Math.abs(Color.green(one) - Color.green(other))
                + Math.abs(Color.blue(one) - Color.blue(other));
    }

    /**
     * #65: the compact row keeps the tab you're on, in a circle at the pill's start, and Search in its circle. The
     * other tabs fade and take no touches, the middle shows what's behind, and a slide can't start there. Grown
     * back, every tab is where it was. With Search open there's nothing to shrink to.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void theCompactRowKeepsTheOpenTabAndSearchAndGrowsBackWhole() throws Exception {
        GlassTabBar.animationsOnForTests = false;
        for (boolean rtl : new boolean[]{false, true}) {
            try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, rtl, false)) {
                host.nameSearch(1);
                Settings.GLASS_TAB_BAR_LIQUID.save(true);
                View reels = host.bar.getChildAt(3);
                View search = host.bar.getChildAt(1);
                assertTrue(reels.performClick());
                GlassTabBar.apply(host.activity);
                host.frame();
                host.frame();
                String where = rtl ? "rtl" : "ltr";
                Object glass = host.glass();
                RectF holder = new RectF(ReflectionHelpers.<RectF>getField(glass, "holder"));
                RectF circle = new RectF(ReflectionHelpers.<RectF>getField(glass, "circle"));
                float[] spread = new float[host.bar.getChildCount()];
                for (int i = 0; i < spread.length; i++) spread[i] = shownMiddle(host.bar.getChildAt(i));

                GlassScrollHide.Shrinker shrinker = (GlassScrollHide.Shrinker) glass;
                assertTrue(shrinker.shrink(true, false));
                host.frame();
                float size = holder.height();
                float start = rtl ? holder.right - size / 2f : holder.left + size / 2f;
                assertEquals(where + ": the open tab sits in the circle at the start", start, shownMiddle(reels), 1f);
                assertEquals(where + ": Search stays in its circle", circle.centerX(), shownMiddle(search), 1f);
                for (int i : new int[]{0, 2, 4}) {
                    View tab = host.bar.getChildAt(i);
                    assertEquals(where + ": tab " + i + " faded", 0f, tab.getAlpha(), 0f);
                    assertEquals(where + ": tab " + i + " takes no touch", View.INVISIBLE, tab.getVisibility());
                }
                assertFalse(where + ": no slide on the compact row", ((GlassTabSlide.Host) glass).onPill(start, holder.centerY()));
                try (Pixels pixels = host.background()) {
                    int y = Math.round(holder.centerY());
                    assertEquals(where + ": the middle shows what's behind", 0,
                            Color.alpha(pixels.bitmap.getPixel(Math.round(holder.centerX()), y)));
                    assertTrue(where + ": the open tab's circle is drawn", Color.alpha(pixels.bitmap.getPixel(Math.round(start), y)) > 200);
                    assertTrue(where + ": Search's circle is drawn", Color.alpha(pixels.bitmap.getPixel(Math.round(circle.centerX()), y)) > 200);
                }
                host.capture("liquid-compact-" + where);

                assertTrue(shrinker.shrink(false, false));
                host.frame();
                for (int i = 0; i < spread.length; i++) {
                    View tab = host.bar.getChildAt(i);
                    assertEquals(where + ": tab " + i + " back in place", spread[i], shownMiddle(tab), 1f);
                    assertEquals(1f, tab.getAlpha(), 0f);
                    assertEquals(View.VISIBLE, tab.getVisibility());
                }
                assertTrue(search.performClick());
                host.frame();
                assertFalse(where + ": Search open, nothing to shrink to", shrinker.shrink(true, false));
            }
        }
    }

    /**
     * #875: with Keep Search in the pill on, the liquid look leaves Search in the round pill with the other tabs,
     * every tab where Instagram put it and no circle beside the pill, so the pill's end shows no gap. The compact
     * row shrinks to a circle round the tab you're on, Search included, with the rest faded and out of a touch's
     * reach, and grown back every tab is where it was. Right to left too.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void keepSearchInThePillLeavesNoCircleAndTheCompactRowShrinksRoundSearch() throws Exception {
        GlassTabBar.animationsOnForTests = false;
        for (boolean rtl : new boolean[]{false, true}) {
            try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, rtl, false)) {
                host.nameSearch(1);
                Settings.GLASS_TAB_BAR_LIQUID.save(true);
                Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.save(true);
                View search = host.bar.getChildAt(1);
                assertTrue(host.bar.getChildAt(0).performClick());
                GlassTabBar.apply(host.activity);
                host.frame();
                host.frame();
                String where = rtl ? "rtl" : "ltr";
                Object glass = host.glass();
                RectF holder = new RectF(ReflectionHelpers.<RectF>getField(glass, "holder"));
                RectF circle = new RectF(ReflectionHelpers.<RectF>getField(glass, "circle"));
                RectF whole = new RectF(ReflectionHelpers.<RectF>getField(glass, "whole"));
                assertTrue(where + ": Search has no circle", circle.isEmpty());
                assertEquals(where + ": the pill holds every tab", whole, holder);
                float[] spread = new float[host.bar.getChildCount()];
                for (int i = 0; i < spread.length; i++) {
                    View tab = host.bar.getChildAt(i);
                    spread[i] = shownMiddle(tab);
                    assertEquals(where + ": tab " + i + " where Instagram put it", 0f, tab.getTranslationX(), 0f);
                    assertTrue(where + ": tab " + i + " sits on the pill", spread[i] > holder.left && spread[i] < holder.right);
                }
                RectF apartHolder = new RectF();
                RectF apartCircle = new RectF();
                assertTrue(GlassTabBar.splitOffSearch(whole, host.dp(GlassTabBar.SEARCH_GAP_DP), rtl, apartHolder, apartCircle));
                try (Pixels pixels = host.background()) {
                    int y = Math.round(holder.centerY());
                    // Where the gap before Search's circle would be, there's pill now.
                    int gap = Math.round(rtl ? (apartCircle.right + apartHolder.left) / 2f : (apartHolder.right + apartCircle.left) / 2f);
                    assertTrue(where + ": the pill runs on past where the gap was", Color.alpha(pixels.bitmap.getPixel(gap, y)) > 200);
                }
                host.capture("liquid-search-in-pill-" + where);

                assertTrue(search.performClick());
                host.frame();
                GlassScrollHide.Shrinker shrinker = (GlassScrollHide.Shrinker) glass;
                assertTrue(where + ": Search open, the compact row still comes", shrinker.shrink(true, false));
                host.frame();
                float size = holder.height();
                float start = rtl ? holder.right - size / 2f : holder.left + size / 2f;
                assertEquals(where + ": Search sits in the circle at the start", start, shownMiddle(search), 1f);
                for (int i : new int[]{0, 2, 3, 4}) {
                    View tab = host.bar.getChildAt(i);
                    assertEquals(where + ": tab " + i + " faded", 0f, tab.getAlpha(), 0f);
                    assertEquals(where + ": tab " + i + " takes no touch", View.INVISIBLE, tab.getVisibility());
                }
                try (Pixels pixels = host.background()) {
                    int y = Math.round(holder.centerY());
                    assertEquals(where + ": the middle shows what's behind", 0,
                            Color.alpha(pixels.bitmap.getPixel(Math.round(holder.centerX()), y)));
                    assertTrue(where + ": Search's circle is drawn", Color.alpha(pixels.bitmap.getPixel(Math.round(start), y)) > 200);
                }
                host.capture("liquid-search-in-pill-compact-" + where);

                assertTrue(shrinker.shrink(false, false));
                host.frame();
                for (int i = 0; i < spread.length; i++) {
                    View tab = host.bar.getChildAt(i);
                    assertEquals(where + ": tab " + i + " back in place", spread[i], shownMiddle(tab), 1f);
                    assertEquals(1f, tab.getAlpha(), 0f);
                    assertEquals(View.VISIBLE, tab.getVisibility());
                }
            }
        }
    }

    /**
     * #875: Tint color tints the glass. Light and dark whatever the bar's shade, AMOLED black over a dark bar and
     * frosted white over a light one (#1001), the phone's Material You accent (a deep tone of it over a dark bar, a
     * pale one over a light), a typed custom color, and the bar's own for Instagram's colors and for Custom with
     * nothing typed. AMOLED black is solid, with no sheen. A pick shows on
     * the next draw, with no restart, on the standard pill and the liquid one, and paused the glass is Instagram's.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void eachTintColorsTheGlassAtOnce() throws Exception {
        GlassTabBar.animationsOnForTests = false;
        for (boolean liquid : new boolean[]{false, true}) {
            for (int base : new int[]{Color.BLACK, Color.WHITE}) {
                try (GlassHost host = new GlassHost(base, true, GlassHeight.STANDARD, false, false)) {
                    Settings.GLASS_TAB_BAR_LIQUID.save(liquid);
                    GlassTabBar.apply(host.activity);
                    host.frame();
                    int accent = host.activity.getColor(base == Color.BLACK
                            ? android.R.color.system_accent1_700 : android.R.color.system_accent1_200) | 0xff000000;
                    // #1001: AMOLED black is for Instagram's dark theme, and frosted white in its light one.
                    boolean light = base == Color.WHITE;
                    Object[][] cases = {
                            {GlassTint.INSTAGRAM, "", base},
                            {GlassTint.LIGHT, "", Color.WHITE},
                            {GlassTint.DARK, "", 0xff1c1c1e},
                            {GlassTint.AMOLED, "", light ? Color.WHITE : Color.BLACK},
                            {GlassTint.WALLPAPER, "", accent},
                            {GlassTint.CUSTOM, "#4A6B82", 0xff4a6b82},
                            {GlassTint.CUSTOM, "", base},
                    };
                    for (Object[] each : cases) {
                        GlassTint tint = (GlassTint) each[0];
                        Settings.GLASS_TAB_BAR_TINT.save(tint);
                        Settings.GLASS_TAB_BAR_TINT_CUSTOM.save((String) each[1]);
                        String what = (liquid ? "liquid " : "standard ") + Integer.toHexString(base) + " " + tint + " " + each[1];
                        int expected = tint == GlassTint.AMOLED && !light ? Color.BLACK : GlassTabBar.tint((int) each[2], false, 1f);
                        assertNear(what, expected, lowInThePill(host));
                        if (tint != GlassTint.INSTAGRAM && !(tint == GlassTint.CUSTOM && "".equals(each[1]))) {
                            host.capture("tint-" + (liquid ? "liquid-" : "") + (base == Color.BLACK ? "dark-" : "light-")
                                    + tint.name().toLowerCase(java.util.Locale.ROOT));
                        }
                    }
                    Settings.GLASS_TAB_BAR_TINT.save(base == Color.BLACK ? GlassTint.LIGHT : GlassTint.DARK);
                    BaseSettings.PAUSED.save(true);
                    PauseForTests.pause(HushgramPause.Reason.SWITCH);
                    assertNear("paused, Instagram's glass", GlassTabBar.tint(base, false, 1f), lowInThePill(host));
                    BaseSettings.PAUSED.save(false);
                    PauseForTests.resume();
                }
            }
        }
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_LIQUID.save(false);
        Settings.GLASS_TAB_BAR_MATERIAL.save(true);
        Settings.GLASS_TAB_BAR_TINT.save(GlassTint.LIGHT);
        assertFalse("the Material look draws in its own colors", Settings.GLASS_TAB_BAR_TINT.isAvailable());
        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        assertTrue("the liquid look wins over it", Settings.GLASS_TAB_BAR_TINT.isAvailable());
        assertFalse(Settings.GLASS_TAB_BAR_TINT.rebootApp);
        assertFalse(Settings.GLASS_TAB_BAR_TINT_CUSTOM.rebootApp);
        assertEquals(GlassTint.INSTAGRAM, Settings.GLASS_TAB_BAR_TINT.defaultValue);
    }

    /** The pill's color low in its middle, where the sheen has faded and no tab is selected to put the capsule there. */
    private static int lowInThePill(GlassHost host) {
        try (Pixels pixels = host.background()) {
            RectF drawn = ReflectionHelpers.getField(host.bar.getBackground(), "rect");
            return pixels.bitmap.getPixel(Math.round(drawn.centerX()), Math.round(drawn.bottom) - host.dp(5));
        }
    }

    private static void assertNear(String what, int expected, int actual) {
        String message = what + ": wanted " + Integer.toHexString(expected) + ", drew " + Integer.toHexString(actual);
        assertEquals(message, Color.alpha(expected), Color.alpha(actual), 12);
        assertEquals(message, Color.red(expected), Color.red(actual), 12);
        assertEquals(message, Color.green(expected), Color.green(actual), 12);
        assertEquals(message, Color.blue(expected), Color.blue(actual), 12);
    }

    /**
     * #875: where a tint makes the glass the other shade from the bar Instagram colored the tab icons for, the icons
     * turn the shade that reads on it, Instagram's near black on light glass over a dark bar and white on dark glass
     * over a light bar, each through a layer of its own. Glass of the bar's own shade leaves them as Instagram drew
     * them, and Instagram's colors or a pause gives them their own look back.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aTintOfTheOtherShadeRecolorsTheTabIconsUntilItsPutBack() throws Exception {
        GlassTabBar.animationsOnForTests = false;
        for (int base : new int[]{Color.BLACK, Color.WHITE}) {
            try (GlassHost host = new GlassHost(base, true, GlassHeight.STANDARD, false, false)) {
                host.nameIcons();
                // Over a light bar AMOLED black turns frosted white (#1001), so dark gray is the other shade there.
                GlassTint other = base == Color.BLACK ? GlassTint.LIGHT : GlassTint.DARK;
                GlassTint same = base == Color.BLACK ? GlassTint.DARK : GlassTint.LIGHT;
                int wanted = base == Color.BLACK ? 0xff0c1014 : Color.WHITE;
                String where = base == Color.BLACK ? "dark bar" : "light bar";
                Settings.GLASS_TAB_BAR_TINT.save(other);
                GlassTabBar.apply(host.activity);
                host.frame();
                assertIcons(where + ", " + other, host, wanted);
                Settings.GLASS_TAB_BAR_TINT.save(same);
                host.frame();
                assertIcons(where + ", " + same, host, 0);
                if (base == Color.WHITE) {
                    Settings.GLASS_TAB_BAR_TINT.save(GlassTint.AMOLED);
                    host.frame();
                    assertIcons(where + ", AMOLED turned light", host, 0);
                }
                Settings.GLASS_TAB_BAR_TINT.save(other);
                host.frame();
                assertIcons(where + ", " + other + " again", host, wanted);
                BaseSettings.PAUSED.save(true);
                PauseForTests.pause(HushgramPause.Reason.SWITCH);
                host.frame();
                assertIcons(where + ", paused", host, 0);
                BaseSettings.PAUSED.save(false);
                PauseForTests.resume();
                host.frame();
                assertIcons(where + ", resumed", host, wanted);
                Settings.GLASS_TAB_BAR_TINT.save(GlassTint.INSTAGRAM);
                host.frame();
                assertIcons(where + ", Instagram's colors", host, 0);
            }
        }
    }

    /**
     * Instagram's Dark mode switched on the living screen, with no restart: the pill hides the bar's own color, so
     * it was made from the old theme's, and the icons kept the old theme's white on a pale pill. The pill follows
     * the theme now, and the icons are drawn in the shade that reads on it, both ways. A pause still gives them
     * Instagram's own look.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aLiveDarkModeSwitchTurnsThePillAndItsIconsWithIt() throws Exception {
        GlassTabBar.animationsOnForTests = false;
        try (GlassHost host = new GlassHost(Color.WHITE, true, GlassHeight.STANDARD, false, false)) {
            try {
                host.nameIcons();
                GlassTabBar.apply(host.activity);
                host.frame();
                assertIcons("light, as it went on", host, 0);
                nightInPlace(host.activity, true);
                host.frame();
                assertEquals("the pill is made from the dark theme's", Color.BLACK,
                        (int) ReflectionHelpers.<Integer>getField(host.glass(), "base"));
                assertIcons("switched to dark", host, Color.WHITE);
                nightInPlace(host.activity, false);
                host.frame();
                assertEquals(Color.WHITE, (int) ReflectionHelpers.<Integer>getField(host.glass(), "base"));
                assertIcons("switched back to light", host, 0xff0c1014);
                BaseSettings.PAUSED.save(true);
                PauseForTests.pause(HushgramPause.Reason.SWITCH);
                host.frame();
                assertIcons("paused", host, 0);
            } finally {
                BaseSettings.PAUSED.save(false);
                PauseForTests.resume();
                nightInPlace(host.activity, false);
            }
        }
    }

    /** Lays Dark mode on [activity]'s own configuration in place, as Instagram does with no restart. */
    @SuppressWarnings("deprecation") // Resources.updateConfiguration is how the change reaches a living screen.
    private static void nightInPlace(Activity activity, boolean night) {
        android.content.res.Resources resources = activity.getResources();
        android.content.res.Configuration config = new android.content.res.Configuration(resources.getConfiguration());
        config.uiMode = (config.uiMode & ~android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                | (night ? android.content.res.Configuration.UI_MODE_NIGHT_YES : android.content.res.Configuration.UI_MODE_NIGHT_NO);
        resources.updateConfiguration(config, resources.getDisplayMetrics());
    }

    /** Every tab icon drawn in [color] through a layer of its own, or for 0 with no layer, as Instagram left it. */
    private static void assertIcons(String what, GlassHost host, int color) {
        for (int i = 0; i < host.bar.getChildCount(); i++) {
            View icon = host.bar.getChildAt(i);
            Paint layer = ReflectionHelpers.getField(icon, "mLayerPaint");
            if (color == 0) {
                assertEquals(what + ": icon " + i + " has no layer", View.LAYER_TYPE_NONE, icon.getLayerType());
                assertTrue(what + ": icon " + i + " keeps its own colors", layer == null || layer.getColorFilter() == null);
                continue;
            }
            assertEquals(what + ": icon " + i + " drawn through a layer", View.LAYER_TYPE_HARDWARE, icon.getLayerType());
            assertTrue(what + ": icon " + i + " recolored", layer != null && layer.getColorFilter() instanceof android.graphics.PorterDuffColorFilter);
            assertEquals(what + ": icon " + i + " color", color, (int) ReflectionHelpers.<Integer>getField(layer.getColorFilter(), "mColor"));
        }
    }

    /** Off, or paused after it showed, the liquid look moves no tab, and the bar is the floating pill of before. */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void offOrPausedTheLiquidLookLeavesEveryTabWhereItWas() {
        GlassTabBar.animationsOnForTests = false;
        for (boolean on : new boolean[]{false, true}) {
            try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
                host.nameSearch(1);
                Settings.GLASS_TAB_BAR_LIQUID.save(on);
                assertTrue(host.bar.getChildAt(0).performClick());
                GlassTabBar.apply(host.activity);
                host.frame();
                host.frame();
                GlassScrollHide.Shrinker shrinker = (GlassScrollHide.Shrinker) host.glass();
                if (on) {
                    assertTrue("on, Search moved", host.bar.getChildAt(1).getTranslationX() != 0f);
                    assertTrue(shrinker.shrink(true, true));
                    host.frame();
                    BaseSettings.PAUSED.save(true);
                    PauseForTests.pause(HushgramPause.Reason.SWITCH);
                    host.frame();
                }
                for (int i = 0; i < host.bar.getChildCount(); i++) {
                    View tab = host.bar.getChildAt(i);
                    assertEquals((on ? "paused" : "off") + ": tab " + i, 0f, tab.getTranslationX(), 0f);
                    assertEquals(1f, tab.getAlpha(), 0f);
                    assertEquals(View.VISIBLE, tab.getVisibility());
                }
                assertFalse("nothing shrinks", shrinker.shrink(true, true));
                BaseSettings.PAUSED.save(false);
                PauseForTests.resume();
            }
        }
    }

    /**
     * Keep the pill full size (#256): with the liquid look on, a scroll down still shrinks the bar unless the
     * switch is on, and then nothing watches the scroll at all while the slide-away and Reels wait are off.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void keepThePillFullSizeLeavesTheScrollAlone() {
        GlassTabBar.animationsOnForTests = false;
        for (boolean keep : new boolean[]{false, true}) {
            try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
                host.nameSearch(1);
                Settings.GLASS_TAB_BAR_LIQUID.save(true);
                Settings.GLASS_TAB_BAR_KEEP_SIZE.save(keep);
                GlassTabBar.apply(host.activity);
                host.frame();
                GlassScrollHide hide = ReflectionHelpers.getField(host.glass(), "scrollHide");
                if (keep) {
                    assertNull("kept full size, no scroll watcher", hide);
                } else {
                    assertNotNull("liquid, the scroll shrinks the bar", hide);
                    assertSame(host.glass(), ReflectionHelpers.getField(hide, "shrinker"));
                }
            }
        }
    }

    /**
     * Shrink the pill as you scroll (#638): without the liquid look, the switch has a scroll down make the whole
     * standard pill smaller toward its bottom edge and a scroll up bring it back, every tab kept. Off, or paused,
     * nothing shrinks, and Hide the tab bar as you scroll takes over.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void shrinkThePillAsYouScrollScalesTheStandardPill() {
        GlassTabBar.animationsOnForTests = false;
        for (boolean wanted : new boolean[]{false, true}) {
            try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
                Settings.GLASS_TAB_BAR_SHRINK_ON_SCROLL.save(wanted);
                GlassTabBar.apply(host.activity);
                host.frame();
                GlassScrollHide hide = ReflectionHelpers.getField(host.glass(), "scrollHide");
                if (!wanted) {
                    assertNull("off, no scroll watcher", hide);
                    continue;
                }
                assertNotNull("on, the scroll shrinks the pill", hide);
                GlassScrollHide.Shrinker shrinker = ReflectionHelpers.getField(hide, "shrinker");
                assertSame(host.glass(), shrinker);
                int tabs = host.bar.getChildCount();
                assertTrue(shrinker.shrink(true, true));
                assertEquals(GlassTabBar.SHRUNK_SCALE, host.bar.getScaleX(), 0f);
                assertEquals(GlassTabBar.SHRUNK_SCALE, host.bar.getScaleY(), 0f);
                assertTrue("toward the bottom", host.bar.getPivotY() > host.bar.getHeight() / 2f);
                assertEquals("every tab stays", tabs, host.bar.getChildCount());
                for (int i = 0; i < tabs; i++) assertEquals(View.VISIBLE, host.bar.getChildAt(i).getVisibility());
                assertTrue(shrinker.shrink(false, true));
                assertEquals(1f, host.bar.getScaleX(), 0f);
                assertEquals(1f, host.bar.getScaleY(), 0f);

                BaseSettings.PAUSED.save(true);
                PauseForTests.pause(HushgramPause.Reason.SWITCH);
                assertFalse("paused, nothing shrinks", shrinker.shrink(true, true));
                assertEquals(1f, host.bar.getScaleX(), 0f);
                BaseSettings.PAUSED.save(false);
                PauseForTests.resume();
            }
        }
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            Settings.GLASS_TAB_BAR_SHRINK_ON_SCROLL.save(true);
            Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.save(true);
            GlassTabBar.apply(host.activity);
            host.frame();
            GlassScrollHide hide = ReflectionHelpers.getField(host.glass(), "scrollHide");
            assertNotNull(hide);
            assertNull("the slide-away takes over", ReflectionHelpers.getField(hide, "shrinker"));
        }
    }

    /**
     * Shrink the pill as you scroll under the liquid look (#1228): the whole liquid pill scales down with every tab
     * kept, in place of the compact row, even with Keep the pill full size on.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void shrinkThePillAsYouScrollScalesTheLiquidPillToo() {
        GlassTabBar.animationsOnForTests = false;
        for (boolean keep : new boolean[]{false, true}) {
            try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
                host.nameSearch(1);
                host.bar.getChildAt(0).setSelected(true);
                Settings.GLASS_TAB_BAR_LIQUID.save(true);
                Settings.GLASS_TAB_BAR_KEEP_SIZE.save(keep);
                Settings.GLASS_TAB_BAR_SHRINK_ON_SCROLL.save(true);
                GlassTabBar.apply(host.activity);
                host.frame();
                GlassScrollHide hide = ReflectionHelpers.getField(host.glass(), "scrollHide");
                assertNotNull("the scroll shrinks the liquid pill", hide);
                GlassScrollHide.Shrinker shrinker = ReflectionHelpers.getField(hide, "shrinker");
                assertSame(host.glass(), shrinker);
                assertTrue(shrinker.shrink(true, true));
                assertEquals(GlassTabBar.SHRUNK_SCALE, host.bar.getScaleX(), 0f);
                assertEquals("no compact row", 0f, (float) ReflectionHelpers.getField(host.glass(), "compact"), 0f);
                assertTrue(shrinker.shrink(false, true));
                assertEquals(1f, host.bar.getScaleX(), 0f);
            }
        }
    }

    private static void send(Window.Callback callback, long down, long time, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, time, action, x, y, 0);
        try {
            callback.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static Map<View, ?> registry() {
        return ReflectionHelpers.getStaticField(GlassTabBar.class, "applied");
    }

    /** Has the pill arrange a backdrop catch-up, as a frame drawn just after a recording does. */
    private static void arrangeCatchUp(Object pill) {
        ReflectionHelpers.setField(pill, "recorded", true);
        ReflectionHelpers.setField(pill, "lastRecorded", android.os.SystemClock.uptimeMillis());
        ReflectionHelpers.callInstanceMethod(pill, "recordIfDue");
        assertTrue("no catch-up arranged", (boolean) ReflectionHelpers.getField(pill, "catchUpPending"));
    }

    /** A native host strip. The tab bar and its listeners remain the host's views. */
    private static final class GlassHost implements AutoCloseable {
        private static final int BAR_ID = 0x7f0b0120;
        private static final int SEARCH_ID = 0x7f0b0121;
        private static final int ICON_ID = 0x7f0b0122;
        private Integer previousSearchId;
        private boolean searchNamed;
        private Integer previousIconId;
        private boolean iconsNamed;
        final ActivityController<Activity> controller;
        final Activity activity;
        final FrameLayout root;
        LinearLayout bar;
        final float density;
        final AtomicInteger clicks = new AtomicInteger();
        Runnable barInvalidated;
        /** How tall the test lays the screen's content out, in dp. */
        int tallDp = 104;
        private final Integer previousId;
        private final int base;
        private final GlassTabBar.Watcher watcher = new GlassTabBar.Watcher();

        GlassHost(int base, boolean floating, GlassHeight height, boolean rtl, boolean blur) {
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
            Settings.GLASS_TAB_BAR.save(true);
            Settings.GLASS_TAB_BAR_FLOAT.save(floating);
            Settings.GLASS_TAB_BAR_HEIGHT.save(height);
            Settings.GLASS_TAB_BAR_OPACITY.save(100);
            Settings.GLASS_TAB_BAR_BLUR.save(blur);
            Settings.GLASS_TAB_BAR_HAPTICS.save(false);
            Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.save(false);
            Settings.GLASS_TAB_BAR_SLIDE.save(false);
            Settings.GLASS_TAB_BAR_LIQUID.save(false);
            Settings.GLASS_TAB_BAR_KEEP_SIZE.save(false);
            Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.save(false);
            Settings.GLASS_TAB_BAR_HOLD_LENS.save(false);
            Settings.GLASS_TAB_BAR_SHRINK_ON_SCROLL.save(false);
            Settings.GLASS_TAB_BAR_MATERIAL.save(false);
            Settings.GLASS_TAB_BAR_REFRACT.save(false);
            Settings.GLASS_TAB_BAR_TINT.save(GlassTint.INSTAGRAM);
            Settings.GLASS_TAB_BAR_TINT_CUSTOM.save("");
            controller = Robolectric.buildActivity(Activity.class).setup();
            activity = controller.get();
            activity.getApplicationInfo().flags |= android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;
            density = activity.getResources().getDisplayMetrics().density;
            root = new FrameLayout(activity);
            root.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
            root.setBackgroundColor(base == Color.BLACK ? 0xff0c1014 : 0xffeff2f5);
            this.base = base;
            bar = newBar();
            root.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52), Gravity.BOTTOM));
            activity.setContentView(root);
            Map<String, Integer> ids = ReflectionHelpers.getStaticField(GlassTabBar.class, "IDS");
            synchronized (ids) { previousId = ids.put(GlassTabBar.TAB_BAR, BAR_ID); }
            // Production's own lifecycle watcher, so a destroyed activity lets go of its bar the way it
            // does in Instagram. Added after setup, so it doesn't restyle the bar before a test asks.
            activity.getApplication().registerActivityLifecycleCallbacks(watcher);
            layout();
        }

        LinearLayout newBarForTests() {
            return newBar();
        }

        private LinearLayout newBar() {
            LinearLayout made = new LinearLayout(activity) {
                @Override public void invalidate() {
                    super.invalidate();
                    if (barInvalidated != null) barInvalidated.run();
                }
            };
            made.setId(BAR_ID);
            made.setOrientation(LinearLayout.HORIZONTAL);
            made.setBackgroundColor(base);
            int[] icons = {android.R.drawable.ic_menu_view, android.R.drawable.ic_menu_search,
                    android.R.drawable.ic_input_add, android.R.drawable.ic_media_play, android.R.drawable.ic_menu_myplaces};
            String[] labels = {"Home", "Search", "Create", "Reels", "Profile"};
            for (int i = 0; i < icons.length; i++) {
                ImageView tab = new ImageView(activity);
                tab.setImageResource(icons[i]);
                tab.setContentDescription(labels[i]);
                tab.setImageTintList(new ColorStateList(new int[][]{{android.R.attr.state_selected}, {}},
                        new int[]{0xffcb2861, base == Color.BLACK ? Color.WHITE : Color.BLACK}));
                tab.setPadding(dp(12), dp(10), dp(12), dp(10));
                tab.setOnClickListener(view -> {
                    clicks.incrementAndGet();
                    for (int child = 0; child < bar.getChildCount(); child++) bar.getChildAt(child).setSelected(bar.getChildAt(child) == view);
                });
                made.addView(tab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            }
            return made;
        }

        /**
         * Lays the bar out the way Instagram's newer bar is (#997): 64 dp tall plus [nav], padded 24 dp each side and
         * 4 dp plus [nav] under its tabs, which are 48 dp tall and kept at its bottom.
         */
        void newerBar(int nav) {
            bar.setGravity(Gravity.BOTTOM | Gravity.START);
            bar.setPadding(dp(24), 0, dp(24), dp(4) + nav);
            for (int i = 0; i < bar.getChildCount(); i++) {
                bar.getChildAt(i).setLayoutParams(new LinearLayout.LayoutParams(0, dp(48), 1f));
            }
            ViewGroup.LayoutParams params = bar.getLayoutParams();
            params.height = dp(64) + nav;
            bar.setLayoutParams(params);
            layout();
        }

        /** Swaps a new bar in where the bar was, the way Instagram can rebuild its tab bar in a living activity. */
        void replaceBar() {
            ViewGroup.LayoutParams params = bar.getLayoutParams();
            int at = root.indexOfChild(bar);
            root.removeView(bar);
            bar = newBar();
            root.addView(bar, at, params);
            layout();
        }

        int dp(int value) { return Math.round(value * density); }

        /** Gives the tab at [index] the id Instagram's Search tab has, as the liquid look looks it up. */
        void nameSearch(int index) {
            Map<String, Integer> ids = ReflectionHelpers.getStaticField(GlassTabBar.class, "IDS");
            synchronized (ids) {
                if (!searchNamed) previousSearchId = ids.put(GlassTabBar.SEARCH_TAB, SEARCH_ID);
            }
            searchNamed = true;
            bar.getChildAt(index).setId(SEARCH_ID);
        }

        /** Gives every tab the id Instagram's tab icons have, as a tint looks them up to recolor them (#875). */
        void nameIcons() {
            Map<String, Integer> ids = ReflectionHelpers.getStaticField(GlassTabBar.class, "IDS");
            synchronized (ids) {
                if (!iconsNamed) previousIconId = ids.put("tab_icon", ICON_ID);
            }
            iconsNamed = true;
            for (int i = 0; i < bar.getChildCount(); i++) bar.getChildAt(i).setId(ICON_ID);
        }

        /** The glass restyling this host's bar. */
        Object glass() {
            Object held = registry().get(bar);
            Object glass = held == null ? null : ((java.lang.ref.WeakReference<?>) held).get();
            assertTrue("the bar wasn't restyled", glass != null);
            return glass;
        }

        /** One frame: the bar's pre-draw, what it posted and the window's own pass, then the test's layout. */
        void frame() {
            bar.getViewTreeObserver().dispatchOnPreDraw();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100));
            layout();
        }

        void layout() {
            ShadowLooper.idleMainLooper();
            root.measure(View.MeasureSpec.makeMeasureSpec(dp(411), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(dp(tallDp), View.MeasureSpec.EXACTLY));
            root.layout(0, 0, dp(411), dp(tallDp));
        }

        /** Draws the bar's background into a canvas recorded for the GPU, the way the bar draws on a phone. */
        void recordBackground() {
            android.graphics.RenderNode target = new android.graphics.RenderNode("target");
            target.setPosition(0, 0, bar.getWidth(), bar.getHeight());
            Canvas canvas = target.beginRecording(bar.getWidth(), bar.getHeight());
            try {
                bar.getBackground().setBounds(0, 0, bar.getWidth(), bar.getHeight());
                bar.getBackground().draw(canvas);
            } finally {
                target.endRecording();
            }
        }

        Pixels background() {
            Pixels pixels = new Pixels(bar.getWidth(), bar.getHeight());
            bar.getBackground().setBounds(0, 0, bar.getWidth(), bar.getHeight());
            bar.getBackground().draw(new Canvas(pixels.bitmap));
            return pixels;
        }

        void capture(String name) throws Exception {
            try (Pixels pixels = new Pixels(root.getWidth(), root.getHeight())) {
                root.draw(new Canvas(pixels.bitmap));
                String output = System.getenv("HUSHGRAM_UI_CAPTURES");
                if (output == null || output.isEmpty()) output = System.getProperty("HUSHGRAM_UI_CAPTURES");
                if (output == null || output.isEmpty()) return;
                File directory = new File(output, "overlays");
                assertTrue(directory.mkdirs() || directory.isDirectory());
                try (FileOutputStream stream = new FileOutputStream(new File(directory, "glass-" + name + ".png"))) {
                    assertTrue(pixels.bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
                }
            }
        }

        @Override public void close() {
            barInvalidated = null;
            Map<String, Integer> ids = ReflectionHelpers.getStaticField(GlassTabBar.class, "IDS");
            synchronized (ids) {
                if (previousId == null) ids.remove(GlassTabBar.TAB_BAR);
                else ids.put(GlassTabBar.TAB_BAR, previousId);
                if (searchNamed && previousSearchId == null) ids.remove(GlassTabBar.SEARCH_TAB);
                else if (searchNamed) ids.put(GlassTabBar.SEARCH_TAB, previousSearchId);
                if (iconsNamed && previousIconId == null) ids.remove("tab_icon");
                else if (iconsNamed) ids.put("tab_icon", previousIconId);
            }
            controller.close();
            activity.getApplication().unregisterActivityLifecycleCallbacks(watcher);
            // No cleanup here takes the bar out: the destroyed activity's watcher has to.
            assertFalse("a destroyed activity's bar stayed in the registry", registry().containsKey(bar));
        }
    }

    private static final class Pixels implements AutoCloseable {
        final Bitmap bitmap;
        Pixels(int width, int height) { bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888); }
        @Override public void close() { bitmap.recycle(); }
    }

    /**
     * A missing shadow or content view is looked for again only every RESEARCH_MS, and a run of misses
     * asks for a few redraws so a view that turns up after a screen switch is found without anything
     * else drawing the bar, never more than MISS_REDRAWS until both views are found again.
     */
    @Test
    public void missesAreLookedForAgainOnAScheduleWithAFewRedraws() {
        GlassTabBar.Misses misses = new GlassTabBar.Misses();
        long now = 1_000_000;
        assertTrue("nothing missed yet", misses.lookAgain(now));
        for (int i = 0; i < GlassTabBar.MISS_REDRAWS; i++) {
            assertTrue("miss " + i + " asks for a redraw", misses.looked(now, true, false));
            assertFalse("not again within RESEARCH_MS", misses.lookAgain(now + GlassTabBar.RESEARCH_MS - 1));
            // A draw in between that didn't look must not restart the count.
            assertFalse(misses.looked(now + 1, false, false));
            now += GlassTabBar.RESEARCH_MS;
            assertTrue(misses.lookAgain(now));
        }
        assertFalse("a bar that never has the view stops asking", misses.looked(now, true, false));
        assertFalse(misses.looked(now + 1, false, true));
        assertTrue("finding both starts a new run", misses.looked(now + GlassTabBar.RESEARCH_MS, true, false));
    }

    @Test
    public void blackAndWhiteBarsReadAsDarkAndLight() {
        assertTrue(GlassTabBar.isDark(Color.BLACK));
        assertTrue(GlassTabBar.isDark(0xff0c1014));
        assertFalse(GlassTabBar.isDark(Color.WHITE));
    }

    @Test
    public void darkGlassIsTheBarsOwnDarkUnderHalfOverTheBlurAndLiftedWithout() {
        int blurred = GlassTabBar.tint(Color.BLACK, true);
        assertEquals(0x70, Color.alpha(blurred));
        assertEquals(0, Color.red(blurred));
        int plain = GlassTabBar.tint(Color.BLACK, false);
        assertEquals(0xe6, Color.alpha(plain));
        assertTrue(Color.red(plain) > 0);
    }

    @Test
    public void lightGlassKeepsItsColourAndIsMoreOpaqueWithoutBlur() {
        assertEquals(0xffffff, GlassTabBar.tint(Color.WHITE, true) & 0xffffff);
        assertTrue(Color.alpha(GlassTabBar.tint(Color.WHITE, false)) > Color.alpha(GlassTabBar.tint(Color.WHITE, true)));
    }

    @Test
    public void highlightAndEdgeAreWhiteOnDarkAndGreyOrBlackOnLight() {
        assertEquals(0xff, Color.red(GlassTabBar.highlight(Color.BLACK)));
        assertEquals(0x78, Color.red(GlassTabBar.highlight(Color.WHITE)));
        assertEquals(0xff, Color.red(GlassTabBar.edge(Color.BLACK)));
        assertEquals(0x00, Color.red(GlassTabBar.edge(Color.WHITE)));
    }

    @Test
    public void theStandardOpacityIsExactlyTodaysTint() {
        assertEquals(100, (int) Settings.GLASS_TAB_BAR_OPACITY.defaultValue);
        assertEquals(1f, GlassTabBar.opacityScale(), 0f);
        for (int base : new int[] {Color.BLACK, Color.WHITE}) {
            for (boolean blurred : new boolean[] {true, false}) {
                assertEquals(GlassTabBar.tint(base, blurred), GlassTabBar.tint(base, blurred, GlassTabBar.opacityScale()));
            }
        }
        assertEquals(0x70, Color.alpha(GlassTabBar.tint(Color.BLACK, true, 1f)));
        assertEquals(0xa6, Color.alpha(GlassTabBar.tint(Color.WHITE, true, 1f)));
        assertEquals(0xe6, Color.alpha(GlassTabBar.tint(Color.WHITE, false, 1f)));
    }

    /** #391: every notch of the opacity slider is at least as solid as the one before and stays a real alpha. */
    @Test
    public void moreOpacityIsNeverLessSolidAndStaysInRange() {
        for (int base : new int[] {Color.BLACK, Color.WHITE}) {
            for (boolean blurred : new boolean[] {true, false}) {
                int last = -1;
                for (int percent = Settings.GLASS_TAB_BAR_OPACITY.minimum(); percent <= Settings.GLASS_TAB_BAR_OPACITY.maximum(); percent += 5) {
                    int alpha = Color.alpha(GlassTabBar.tint(base, blurred, percent / 100f));
                    assertTrue(alpha >= 0 && alpha <= 255);
                    assertTrue(percent + " " + blurred, alpha >= last);
                    last = alpha;
                }
                assertEquals("none at all is see-through", 0, Color.alpha(GlassTabBar.tint(base, blurred, 0f)));
                assertTrue(Color.alpha(GlassTabBar.tint(base, blurred, 0.5f))
                        < Color.alpha(GlassTabBar.tint(base, blurred, 1f)));
            }
        }
        // The far end never overflows the alpha byte, and the steps older builds saved still draw what they drew.
        assertEquals(255, Color.alpha(GlassTabBar.tint(Color.WHITE, false, 1.5f)));
        assertEquals(Integer.valueOf(50), GlassOpacity.percentOf("CLEAR"));
        assertEquals(Integer.valueOf(75), GlassOpacity.percentOf("LIGHT"));
        assertEquals(Integer.valueOf(100), GlassOpacity.percentOf("STANDARD"));
        assertEquals(Integer.valueOf(135), GlassOpacity.percentOf("FROSTED"));
        assertNull(GlassOpacity.percentOf("SOLID"));
        assertNull(GlassOpacity.percentOf(null));
    }

    /** #391: the bar reads the slider on every draw, so a new spot shows without a restart, and the range holds. */
    @Test
    public void theOpacitySliderIsReadLiveAndKeptInRange() {
        assertFalse(Settings.GLASS_TAB_BAR_OPACITY.rebootApp);
        Settings.GLASS_TAB_BAR_OPACITY.save(40);
        assertEquals(0.4f, GlassTabBar.opacityScale(), 0.0001f);
        Settings.GLASS_TAB_BAR_OPACITY.save(500);
        assertEquals(150, (int) Settings.GLASS_TAB_BAR_OPACITY.get());
        Settings.GLASS_TAB_BAR_OPACITY.save(-20);
        assertEquals(0, (int) Settings.GLASS_TAB_BAR_OPACITY.get());
    }

    @Test
    public void theStandardHeightChangesNothing() {
        float density = 2.625f;
        int bar = Math.round(52 * density);
        assertEquals(0, GlassTabBar.pillInsetPx(GlassHeight.STANDARD, bar, 3, density));
        assertEquals(0, GlassTabBar.pillInsetPx(GlassHeight.TALL, bar, 3, density));
        assertEquals(bar, GlassTabBar.barHeightPx(GlassHeight.STANDARD, bar, density));
        assertEquals(bar, GlassTabBar.barHeightPx(GlassHeight.COMPACT, bar, density));
    }

    @Test
    public void aCompactPillIsSlimmerButNeverShorterThanFortyDp() {
        float density = 3f;
        int gap = 3;
        // A 52dp bar has room to lose 4dp a side: the pill goes from 50dp to 42dp.
        int bar = Math.round(52 * density);
        int inset = GlassTabBar.pillInsetPx(GlassHeight.COMPACT, bar, gap, density);
        assertEquals(Math.round(4 * density), inset);
        assertTrue(bar - 2 * gap - 2 * inset >= 40 * density);
        // A 44dp bar can only lose what keeps the pill at 40dp, and a 40dp one loses nothing.
        for (int dp = 20; dp <= 90; dp++) {
            int height = Math.round(dp * density);
            int slim = GlassTabBar.pillInsetPx(GlassHeight.COMPACT, height, gap, density);
            assertTrue(dp + "dp", slim >= 0 && slim <= Math.round(4 * density));
            int pill = height - 2 * gap - 2 * slim;
            assertTrue(dp + "dp", slim == 0 || pill >= 40 * density - 1);
        }
        assertEquals(0, GlassTabBar.pillInsetPx(GlassHeight.COMPACT, Math.round(40 * density), gap, density));
    }

    @Test
    public void aTallBarGrowsBy8dpUpToSeventyTwo() {
        float density = 2f;
        assertEquals(Math.round(60 * density), GlassTabBar.barHeightPx(GlassHeight.TALL, Math.round(52 * density), density));
        assertEquals(Math.round(72 * density), GlassTabBar.barHeightPx(GlassHeight.TALL, Math.round(68 * density), density));
        // A bar already taller than the limit is left as Instagram made it.
        assertEquals(Math.round(80 * density), GlassTabBar.barHeightPx(GlassHeight.TALL, Math.round(80 * density), density));
        for (int dp = 30; dp <= 100; dp++) {
            int original = Math.round(dp * density);
            int tall = GlassTabBar.barHeightPx(GlassHeight.TALL, original, density);
            assertTrue(tall >= original && tall <= Math.max(original, Math.round(72 * density)));
        }
    }

    /** A 411dp phone (1080px at 2.625) keeps 5% clear each side: a pill about 90% as wide as the screen. */
    @Test
    public void aPhoneKeepsFivePercentClearEachSide() {
        int outer = GlassTabBar.outerPx(1080, 2.625f);
        assertEquals(54, outer, 1);
        assertEquals(0.90f, (1080 - 2f * outer) / 1080f, 0.01f);
    }

    @Test
    public void aNarrowScreenKeepsAtLeastSixteenDp() {
        assertEquals(Math.round(16 * 3f), GlassTabBar.outerPx(200, 3f));
    }

    @Test
    public void aWideScreenNeverGrowsThePillPastFourHundredTwentyDp() {
        float density = 2f;
        int width = 2400;
        int outer = GlassTabBar.outerPx(width, density);
        assertEquals(420 * density, width - 2f * outer, 1f);
    }

    /**
     * The sheen is a white wash from the pill's top down. It thins with Tint intensity and is gone at 0, so glass
     * with the tint taken off is even from top to bottom instead of lighter at the top (#875, #841).
     */
    @Test
    public void theSheenThinsWithTheTintAndIsGoneAtZero() {
        for (boolean dark : new boolean[] {true, false}) {
            int full = GlassTabBar.sheenTop(dark);
            assertEquals(full, GlassTabBar.sheenTop(dark, 1f));
            assertEquals("never stronger than the standard sheen", full, GlassTabBar.sheenTop(dark, 2f));
            assertEquals(0, Color.alpha(GlassTabBar.sheenTop(dark, 0f)));
            assertEquals(Math.round(Color.alpha(full) * 0.5f), Color.alpha(GlassTabBar.sheenTop(dark, 0.5f)));
            assertEquals("still white", full & 0x00ffffff, GlassTabBar.sheenTop(dark, 0.3f) & 0x00ffffff);
        }
    }

    /** Slim (#875) takes up to 8dp off each side of the pill, but leaves it at least 34dp tall. */
    @Test
    public void aSlimPillIsSlimmerThanCompactButKeepsRoomForAnIcon() {
        float density = 3f;
        int gap = 3;
        int bar = Math.round(52 * density);
        int slim = GlassTabBar.pillInsetPx(GlassHeight.SLIM, bar, gap, density);
        assertTrue(slim > GlassTabBar.pillInsetPx(GlassHeight.COMPACT, bar, gap, density));
        assertEquals(Math.round(8 * density), slim);
        for (int dp = 20; dp <= 90; dp++) {
            int height = Math.round(dp * density);
            int inset = GlassTabBar.pillInsetPx(GlassHeight.SLIM, height, gap, density);
            assertTrue(dp + "dp", inset >= 0 && inset <= Math.round(8 * density));
            assertTrue(dp + "dp", inset == 0 || height - 2 * gap - 2 * inset >= 34 * density - 1);
        }
        assertEquals("the bar keeps its height", bar, GlassTabBar.barHeightPx(GlassHeight.SLIM, bar, density));
    }

    /** Extra tall (#875) grows the bar by 16dp, up to 80dp, and never shrinks one already taller. */
    @Test
    public void anExtraTallBarGrowsBySixteenDpUpToEighty() {
        float density = 2f;
        assertEquals(Math.round(68 * density), GlassTabBar.barHeightPx(GlassHeight.EXTRA_TALL, Math.round(52 * density), density));
        assertEquals(Math.round(80 * density), GlassTabBar.barHeightPx(GlassHeight.EXTRA_TALL, Math.round(70 * density), density));
        assertEquals(Math.round(90 * density), GlassTabBar.barHeightPx(GlassHeight.EXTRA_TALL, Math.round(90 * density), density));
        assertEquals(0, GlassTabBar.pillInsetPx(GlassHeight.EXTRA_TALL, Math.round(52 * density), 3, density));
    }

    /** Side margin (#875): 100% is the margin the pill always had, 0 runs it to the edges, and more never squeezes it to nothing. */
    @Test
    public void theSideMarginSliderScalesTheRoomAtEachSide() {
        float density = 2.625f;
        int standard = GlassTabBar.outerPx(1080, density);
        assertEquals(standard, GlassTabBar.outerPx(1080, density, 100));
        assertEquals(0, GlassTabBar.outerPx(1080, density, 0));
        assertEquals(Math.round(standard * 0.5f), GlassTabBar.outerPx(1080, density, 50));
        assertEquals(Math.round(standard * 2f), GlassTabBar.outerPx(1080, density, 200));
        assertEquals(Math.round(standard * 3f), GlassTabBar.outerPx(1080, density, 300));
        assertTrue(GlassTabBar.outerPx(2560, 2f) * 3 > Math.round(2560 * 0.375f));
        assertEquals("a wide screen's pill keeps a quarter of the width", Math.round(2560 * 0.375f),
                GlassTabBar.outerPx(2560, 2f, 300));
        assertEquals(0, GlassTabBar.outerPx(1080, density, -20));
        assertEquals(100, (int) Settings.GLASS_TAB_BAR_SIDE_MARGIN.defaultValue);
    }

    /** Color saturation (#875): 150% is the boost the blur always had, 100 leaves colors alone, 0 is grey. */
    @Test
    public void colorSaturationIsAShareOfTheColors() {
        assertEquals(1.5f, GlassTabBar.saturation(Settings.GLASS_TAB_BAR_SATURATION.defaultValue), 0f);
        assertEquals(1f, GlassTabBar.saturation(100), 0f);
        assertEquals(0f, GlassTabBar.saturation(0), 0f);
        assertEquals(0f, GlassTabBar.saturation(-5), 0f);
        assertEquals(3f, GlassTabBar.saturation(400), 0f);
    }

    /** Hide the pill's outline (#875) starts off, and the outline shows until it's on. */
    @Test
    public void thePillKeepsItsOutlineUntilHideTheOutlineIsOn() {
        assertEquals(Boolean.FALSE, Settings.GLASS_TAB_BAR_HIDE_OUTLINE.defaultValue);
        Settings.GLASS_TAB_BAR.save(true);
        assertTrue(GlassTabBar.outlined());
        Settings.GLASS_TAB_BAR_HIDE_OUTLINE.save(true);
        assertFalse(GlassTabBar.outlined());
        Settings.GLASS_TAB_BAR.save(false);
        assertTrue("with the glass tab bar off the row isn't there to count", GlassTabBar.outlined());
    }

    /** Dark grey highlight (#1257) starts off, the highlight as it always was, and turns it dark grey on either glass. */
    @Test
    public void theHighlightIsDarkGreyOnlyWithDarkGreyHighlightOn() {
        try {
            assertEquals(Boolean.FALSE, Settings.GLASS_TAB_BAR_DARK_BUBBLE.defaultValue);
            Settings.GLASS_TAB_BAR.save(true);
            assertEquals(0x40ffffff, GlassTabBar.highlight(Color.BLACK));
            assertEquals(0x2a787880, GlassTabBar.highlight(Color.WHITE));
            Settings.GLASS_TAB_BAR_DARK_BUBBLE.save(true);
            assertEquals(GlassTabBar.DARK_BUBBLE, GlassTabBar.highlight(Color.BLACK));
            assertEquals(GlassTabBar.LIGHT_GLASS_DARK_BUBBLE, GlassTabBar.highlight(Color.WHITE));
            Settings.GLASS_TAB_BAR.save(false);
            assertEquals("with the glass tab bar off the row isn't there to count", 0x40ffffff, GlassTabBar.highlight(Color.BLACK));
        } finally {
            Settings.GLASS_TAB_BAR_DARK_BUBBLE.resetToDefault();
        }
    }

    /**
     * Stretch between tabs (#912): the bubble draws out most halfway between two tabs and is whole as it leaves
     * and as it lands, and on the spring's way back past the tab.
     */
    @Test
    public void theBubbleStretchesMostHalfwayAndIsWholeAtEachEnd() {
        assertEquals(0f, GlassTabBar.stretchShare(0f), 0f);
        assertEquals(0f, GlassTabBar.stretchShare(1f), 0f);
        assertEquals(0f, GlassTabBar.stretchShare(1.1f), 0f);
        assertEquals(0f, GlassTabBar.stretchShare(Float.NaN), 0f);
        assertEquals(GlassTabBar.STRETCH_SHARE, GlassTabBar.stretchShare(0.5f), 1e-6f);
        assertTrue(GlassTabBar.stretchShare(0.25f) > 0f && GlassTabBar.stretchShare(0.25f) < GlassTabBar.STRETCH_SHARE);
        assertEquals(GlassTabBar.stretchShare(0.25f), GlassTabBar.stretchShare(0.75f), 1e-6f);

        assertEquals(Boolean.FALSE, Settings.GLASS_TAB_BAR_STRETCH.defaultValue);
        assertFalse(GlassTabBar.stretches());
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        Settings.GLASS_TAB_BAR_STRETCH.save(true);
        assertTrue(GlassTabBar.stretches());
        Settings.GLASS_TAB_BAR_LIQUID.save(false);
        assertFalse("it's the liquid bubble's", GlassTabBar.stretches());
    }

    /** With the phone's animations off, a slide that starts now is already over, so the capsule jumps. */
    @Test
    public void withAnimationsOffTheCapsuleJumpsToTheNewTab() {
        try {
            GlassTabBar.animationsOnForTests = false;
            assertEquals(1f, GlassTabBar.slideProgress(1000L - GlassTabBar.slideStartAt(1000L)), 0f);
            GlassTabBar.animationsOnForTests = true;
            assertEquals(0f, GlassTabBar.slideProgress(1000L - GlassTabBar.slideStartAt(1000L)), 0f);
        } finally {
            GlassTabBar.animationsOnForTests = null;
        }
    }

    /**
     * #289, #391: the blur slider starts at 8dp, worked out at a quarter size at any density, each notch
     * reaches at least as far as the one before, and the steps older builds saved keep the radius they drew.
     */
    @Test
    public void blurRadiusStartsAtTodaysRadiusAndGrowsWithTheSlider() {
        IntegerSetting slider = Settings.GLASS_TAB_BAR_BLUR_RADIUS;
        assertEquals(8, GlassTabBar.BLUR_DP);
        assertEquals(GlassTabBar.BLUR_DP, (int) slider.defaultValue);
        assertFalse("the radius is read on every draw", slider.rebootApp);
        assertEquals(2, slider.minimum());
        assertEquals(48, slider.maximum());
        float quarter = 1f / GlassTabBar.DOWNSAMPLE;
        for (float density : new float[]{1f, 1.5f, 2.625f, 3f, 3.5f}) {
            float todays = Math.max(1f, Math.round(GlassTabBar.BLUR_DP * density) * quarter);
            assertEquals("standard at " + density, todays, GlassBlur.effectRadius(GlassTabBar.BLUR_DP, density, quarter), 0f);
            assertEquals(Math.round(GlassTabBar.BLUR_DP * density), GlassBlur.radiusPx(GlassTabBar.BLUR_DP, density));
            int last = -1;
            for (int dp = slider.minimum(); dp <= slider.maximum(); dp++) {
                int px = GlassBlur.radiusPx(dp, density);
                assertTrue(dp + "dp at " + density, px >= last);
                last = px;
            }
            assertTrue(GlassBlur.radiusPx(slider.minimum(), density) < GlassBlur.radiusPx(GlassTabBar.BLUR_DP, density));
            assertTrue(GlassBlur.radiusPx(GlassTabBar.BLUR_DP, density) < GlassBlur.radiusPx(slider.maximum(), density));
        }
        assertEquals(Integer.valueOf(9), GlassBlur.dpOf("LIGHT"));
        assertEquals(Integer.valueOf(18), GlassBlur.dpOf("STANDARD"));
        assertEquals(Integer.valueOf(30), GlassBlur.dpOf("STRONG"));
        assertNull(GlassBlur.dpOf("HEAVY"));
        assertNull(GlassBlur.dpOf(null));
        assertEquals(0, GlassBlur.radiusPx(-4, 3f));
        assertEquals("never under one pixel", 1f, GlassBlur.effectRadius(slider.minimum(), 0.1f, 0.25f), 0f);
    }

    /** #289: the bubble swells to about 1.08 mid-slide, settles back to exactly 1, and a finger's size eases out. */
    @Test
    public void theBubbleSwellsWhileItMovesAndSettlesAtOne() {
        assertEquals(1f, GlassTabBar.bubbleScale(0, 1f), 0f);
        assertEquals(1f + GlassTabBar.BUBBLE_SWELL, GlassTabBar.bubbleScale(GlassTabBar.SLIDE_MS / 2, 1f), 0.001f);
        assertEquals(1f, GlassTabBar.bubbleScale(GlassTabBar.SLIDE_MS, 1f), 0f);
        assertEquals(1f, GlassTabBar.bubbleScale(GlassTabBar.SLIDE_MS * 4, 1.08f), 0f);
        assertEquals(1f, GlassTabBar.bubbleScale(-30, 1f), 0f);
        assertEquals("a released finger doesn't pop", 1.08f, GlassTabBar.bubbleScale(0, 1.08f), 0.001f);
        for (long t = 0; t < GlassTabBar.SLIDE_MS; t += 20) {
            float now = GlassTabBar.bubbleScale(t, 1.08f);
            assertTrue("never above the swell", now <= 1.0801f);
            assertTrue("never under 1", now >= 1f);
        }
    }

    private static void settle(Object pill, long ago) {
        ReflectionHelpers.setField(pill, "slideStart", android.view.animation.AnimationUtils.currentAnimationTimeMillis() - ago);
    }

    /**
     * #289: with the liquid look on, the selected tab's capsule is a bubble: bigger than at rest while it
     * slides between tabs, exactly the rest size once it settles, lit at its top edge and rimmed. With the
     * liquid look off the capsule is flat and never changes size or draws the rim. On dark and light glass,
     * on Android 10, where there is no lens, so the rim and gradient are all the bubble has.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void theLiquidLooksCapsuleIsABubbleThatSwellsWhileItMoves() {
        GlassTabBar.animationsOnForTests = true;
        for (int base : new int[]{Color.BLACK, Color.WHITE}) {
            for (boolean liquid : new boolean[]{true, false}) {
                try (GlassHost host = new GlassHost(base, true, GlassHeight.STANDARD, false, false)) {
                    String where = (base == Color.BLACK ? "dark" : "light") + (liquid ? " liquid" : " flat");
                    Settings.GLASS_TAB_BAR_LIQUID.save(liquid);
                    assertTrue(host.bar.getChildAt(0).performClick());
                    GlassTabBar.apply(host.activity);
                    host.frame();
                    Object pill = host.bar.getBackground();
                    RectF capsule = ReflectionHelpers.getField(pill, "capsule");
                    try (Pixels ignored = host.background()) { }
                    settle(pill, GlassTabBar.SLIDE_MS * 4);
                    try (Pixels ignored = host.background()) { }
                    float restHeight = capsule.height();
                    assertEquals(where + ": settled", 1f, (float) ReflectionHelpers.getField(pill, "bubbleNow"), 0f);

                    assertTrue(host.bar.getChildAt(3).performClick());
                    try (Pixels ignored = host.background()) { }
                    settle(pill, GlassTabBar.SLIDE_MS / 2);
                    try (Pixels pixels = host.background()) {
                        float now = ReflectionHelpers.getField(pill, "bubbleNow");
                        if (liquid) {
                            assertEquals(where + ": swollen mid-slide", 1.08f, now, 0.01f);
                            assertTrue(where + ": taller", capsule.height() > restHeight * 1.05f);
                            assertTrue(where + ": the rim and gradient were made", (int) ReflectionHelpers.getField(pill, "bubbleShade") != 0);
                            if (base == Color.BLACK) {
                                int x = Math.round(capsule.centerX());
                                int top = Color.red(pixels.bitmap.getPixel(x, Math.round(capsule.top) + host.dp(3)));
                                int bottom = Color.red(pixels.bitmap.getPixel(x, Math.round(capsule.bottom) - host.dp(6)));
                                assertTrue(where + ": lit at the top edge (" + top + " vs " + bottom + ")", top > bottom + 15);
                            }
                        } else {
                            assertEquals(where + ": flat stays 1", 1f, now, 0f);
                            assertEquals(where + ": same height", restHeight, capsule.height(), 0.5f);
                            assertEquals(where + ": no rim", 0, (int) ReflectionHelpers.getField(pill, "bubbleShade"));
                        }
                    }
                    settle(pill, GlassTabBar.SLIDE_MS * 4);
                    try (Pixels ignored = host.background()) { }
                    assertEquals(where + ": settled again", 1f, (float) ReflectionHelpers.getField(pill, "bubbleNow"), 0f);
                    assertEquals(where + ": back to its rest height", restHeight, capsule.height(), 0.5f);
                }
            }
        }
    }

    /** #289: a finger sliding the liquid bubble holds it swollen, and the slide after the lift starts from that size. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aFingerHoldsTheBubbleSwollen() {
        GlassTabBar.animationsOnForTests = true;
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            Settings.GLASS_TAB_BAR_LIQUID.save(true);
            assertTrue(host.bar.getChildAt(0).performClick());
            GlassTabBar.apply(host.activity);
            host.frame();
            Object pill = host.bar.getBackground();
            Object glass = host.glass();
            ReflectionHelpers.setField(glass, "dragX", host.bar.getWidth() / 2f);
            try (Pixels ignored = host.background()) { }
            assertEquals(1.08f, (float) ReflectionHelpers.getField(pill, "bubbleNow"), 0.001f);
            ReflectionHelpers.setField(glass, "dragX", Float.NaN);
            try (Pixels ignored = host.background()) { }
            assertEquals("the lift starts the slide at the held size", 1.08f, (float) ReflectionHelpers.getField(pill, "bubbleFrom"), 0.001f);
            assertTrue((float) ReflectionHelpers.getField(pill, "bubbleNow") > 1.05f);
        }
    }

    /** #705: a held finger grows the bubble over a moment, never past full, and eases it back from wherever it got to. */
    @Test
    public void aHeldFingerGrowsTheBubbleOverAMomentAndEasesItBack() {
        long grow = GlassTabBar.HOLD_GROW_MS;
        assertEquals(0f, GlassTabBar.holdAmount(0, 0f, true), 0f);
        assertEquals("eases out", 0.75f, GlassTabBar.holdAmount(grow / 2, 0f, true), 0.001f);
        assertEquals(1f, GlassTabBar.holdAmount(grow, 0f, true), 0f);
        assertEquals(1f, GlassTabBar.holdAmount(grow * 10, 0f, true), 0f);
        assertEquals("a clock behind starts it at rest", 0f, GlassTabBar.holdAmount(-30, 0f, true), 0f);
        assertEquals("a lift doesn't snap it back", 1f, GlassTabBar.holdAmount(0, 1f, false), 0f);
        assertEquals(0.25f, GlassTabBar.holdAmount(grow / 2, 1f, false), 0.001f);
        assertEquals(0f, GlassTabBar.holdAmount(grow, 1f, false), 0f);
        assertEquals("a lift halfway eases back from there", 0.6f, GlassTabBar.holdAmount(0, 0.6f, false), 0f);
        float last = -1f;
        for (long t = 0; t <= grow; t += 10) {
            float now = GlassTabBar.holdAmount(t, 0f, true);
            assertTrue(t + " ms", now >= last && now <= 1f);
            last = now;
        }
        assertEquals(1f, GlassTabBar.holdScale(0f), 0f);
        assertEquals(1f + GlassTabBar.HOLD_SWELL, GlassTabBar.holdScale(1f), 0f);
        assertEquals("never past full", GlassTabBar.holdScale(1f), GlassTabBar.holdScale(3f), 0f);
        assertEquals(1f, GlassTabBar.holdScale(-1f), 0f);
        assertEquals("no finger, the lens as it always was", 1f, GlassTabBar.lensBoost(0f), 0f);
        assertEquals(1f + GlassLens.HOLD_BEND, GlassTabBar.lensBoost(1f), 0f);
        assertEquals(GlassTabBar.lensBoost(1f), GlassTabBar.lensBoost(4f), 0f);
    }

    /**
     * #705: with Glass lens under your finger on, a finger held on the liquid bubble grows it to its full size
     * and it eases back once the finger lifts. A finger on another tab, not sliding, leaves it be, and with the
     * phone's animations off it grows at once. With the switch off a held finger changes nothing.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aFingerHeldOnTheBubbleGrowsItWithGlassLensUnderYourFinger() {
        for (boolean on : new boolean[]{true, false}) {
            GlassTabBar.animationsOnForTests = true;
            try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
                String where = on ? "on" : "off";
                Settings.GLASS_TAB_BAR_LIQUID.save(true);
                Settings.GLASS_TAB_BAR_HOLD_LENS.save(on);
                assertTrue(host.bar.getChildAt(0).performClick());
                GlassTabBar.apply(host.activity);
                host.frame();
                Object pill = host.bar.getBackground();
                RectF capsule = ReflectionHelpers.getField(pill, "capsule");
                try (Pixels ignored = host.background()) { }
                settle(pill, GlassTabBar.SLIDE_MS * 4);
                try (Pixels ignored = host.background()) { }
                float rest = capsule.height();
                assertEquals(where + ": settled", 1f, (float) ReflectionHelpers.getField(pill, "bubbleNow"), 0f);
                GlassTabSlide.Host glass = (GlassTabSlide.Host) host.glass();
                View first = host.bar.getChildAt(0);
                glass.hold((first.getLeft() + first.getRight()) / 2f);
                try (Pixels ignored = host.background()) { }
                assertEquals(where + ": it grows from rest", 0f, (float) ReflectionHelpers.getField(pill, "holdNow"), 0f);
                holdFor(pill, GlassTabBar.HOLD_GROW_MS);
                try (Pixels ignored = host.background()) { }
                if (!on) {
                    assertEquals(where + ": nothing grows", 0f, (float) ReflectionHelpers.getField(pill, "holdNow"), 0f);
                    assertEquals(where + ": the rest size", rest, capsule.height(), 0.5f);
                    continue;
                }
                assertEquals(where + ": fully grown", 1f, (float) ReflectionHelpers.getField(pill, "holdNow"), 0.001f);
                assertEquals(where + ": swollen by HOLD_SWELL", rest * (1f + GlassTabBar.HOLD_SWELL), capsule.height(), 1f);

                glass.hold(Float.NaN);
                try (Pixels ignored = host.background()) { }
                assertEquals("the lift doesn't snap it back", 1f, (float) ReflectionHelpers.getField(pill, "holdNow"), 0.001f);
                holdFor(pill, GlassTabBar.HOLD_GROW_MS);
                try (Pixels ignored = host.background()) { }
                assertEquals("eased back", 0f, (float) ReflectionHelpers.getField(pill, "holdNow"), 0.001f);
                assertEquals("back to its rest size", rest, capsule.height(), 0.5f);

                View fourth = host.bar.getChildAt(3);
                glass.hold((fourth.getLeft() + fourth.getRight()) / 2f);
                try (Pixels ignored = host.background()) { }
                holdFor(pill, GlassTabBar.HOLD_GROW_MS);
                try (Pixels ignored = host.background()) { }
                assertEquals("a finger on another tab leaves the bubble be", 0f, (float) ReflectionHelpers.getField(pill, "holdNow"), 0f);
                glass.hold(Float.NaN);
                try (Pixels ignored = host.background()) { }

                GlassTabBar.animationsOnForTests = false;
                glass.hold((first.getLeft() + first.getRight()) / 2f);
                try (Pixels ignored = host.background()) { }
                assertEquals("animations off, it grows at once", 1f, (float) ReflectionHelpers.getField(pill, "holdNow"), 0.001f);
            }
        }
    }

    /** #912: a tap's slide grows the lens from nothing to full mid-slide and back, and only inside the slide. */
    @Test
    public void aTapsSlideGrowsTheLensAndEasesItBack() {
        long slide = GlassTabBar.SLIDE_MS;
        assertEquals("before the slide", 0f, GlassTabBar.tapLens(0), 0f);
        assertEquals("a clock behind", 0f, GlassTabBar.tapLens(-30), 0f);
        assertEquals("full mid-slide", 1f, GlassTabBar.tapLens(slide / 2), 0.001f);
        assertEquals("over", 0f, GlassTabBar.tapLens(slide), 0f);
        assertEquals("long over", 0f, GlassTabBar.tapLens(GlassTabBar.SPRING_MS), 0f);
        float last = 0f;
        for (long t = 10; t <= slide / 2; t += 10) {
            float now = GlassTabBar.tapLens(t);
            assertTrue(t + " ms grows", now >= last && now <= 1f);
            last = now;
        }
        for (long t = slide / 2 + 10; t < slide; t += 10) {
            float now = GlassTabBar.tapLens(t);
            assertTrue(t + " ms eases back", now <= last && now >= 0f);
            last = now;
        }
    }

    /**
     * #912: with Glass lens under your finger on, tapping another tab grows the liquid bubble into the lens on its
     * way there, as big as a held finger grows it, and it lands at its rest size. With the switch off the tap's
     * slide only swells it by {@link GlassTabBar#BUBBLE_SWELL}, as before.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aTapGrowsTheBubbleIntoTheLensOnItsWayWithGlassLensUnderYourFinger() {
        for (boolean on : new boolean[]{true, false}) {
            GlassTabBar.animationsOnForTests = true;
            try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
                String where = on ? "on" : "off";
                Settings.GLASS_TAB_BAR_LIQUID.save(true);
                Settings.GLASS_TAB_BAR_HOLD_LENS.save(on);
                assertTrue(host.bar.getChildAt(0).performClick());
                GlassTabBar.apply(host.activity);
                host.frame();
                Object pill = host.bar.getBackground();
                RectF capsule = ReflectionHelpers.getField(pill, "capsule");
                try (Pixels ignored = host.background()) { }
                settle(pill, GlassTabBar.SLIDE_MS * 4);
                try (Pixels ignored = host.background()) { }
                float rest = capsule.height();
                assertEquals(where + ": at rest", 0f, (float) ReflectionHelpers.getField(pill, "lensNow"), 0f);

                assertTrue(host.bar.getChildAt(3).performClick());
                try (Pixels ignored = host.background()) { }
                settle(pill, GlassTabBar.SLIDE_MS / 2);
                try (Pixels ignored = host.background()) { }
                float lens = ReflectionHelpers.getField(pill, "lensNow");
                float swollen = (1f + GlassTabBar.BUBBLE_SWELL) * (on ? 1f + GlassTabBar.HOLD_SWELL : 1f);
                assertEquals(where + ": the lens mid-slide", on ? 1f : 0f, lens, 0.01f);
                assertEquals(where + ": its size mid-slide", rest * swollen, capsule.height(), 1f);
                assertEquals(where + ": no finger held it", 0f, (float) ReflectionHelpers.getField(pill, "holdNow"), 0f);

                settle(pill, GlassTabBar.SLIDE_MS * 4);
                try (Pixels ignored = host.background()) { }
                assertEquals(where + ": eased back", 0f, (float) ReflectionHelpers.getField(pill, "lensNow"), 0f);
                assertEquals(where + ": landed at its rest size", rest, capsule.height(), 0.5f);
            }
        }
    }

    /** Puts the change of a finger on the bubble [ago] ms back on the frame clock (#705). */
    private static void holdFor(Object pill, long ago) {
        ReflectionHelpers.setField(pill, "heldSince", android.view.animation.AnimationUtils.currentAnimationTimeMillis() - ago);
    }

    /**
     * #289: the lens only runs on Android 13 and newer. Before, it answers false without trying, and the bubble
     * has its rim and gradient alone.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29)
    public void theLensDoesNothingBeforeAndroid13() {
        GlassLens lens = new GlassLens();
        android.graphics.RenderNode backdrop = new android.graphics.RenderNode("backdrop");
        backdrop.setPosition(0, 0, 40, 40);
        android.graphics.RenderNode target = new android.graphics.RenderNode("target");
        Canvas canvas = target.beginRecording(200, 100);
        try {
            assertFalse(GlassLens.supported());
            assertFalse(lens.paint(canvas, backdrop, 0f, 0f, 4f, 200, 100, new RectF(20, 20, 80, 60), 20f));
            assertEquals(1, lens.asked);
            assertEquals(0, lens.painted);
        } finally {
            target.endRecording();
        }
    }

    /**
     * #289: on Android 13 the lens paints into a recording canvas, or, where this machine can't run the shader,
     * turns itself off for good and answers false with nothing thrown. A canvas that isn't recorded for the GPU
     * and a missing backdrop get no lens either way.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33)
    public void theLensRunsOnAndroid13AndFailsQuietly() {
        GlassLens lens = new GlassLens();
        android.graphics.RenderNode backdrop = new android.graphics.RenderNode("backdrop");
        backdrop.setPosition(0, 0, 40, 40);
        android.graphics.RenderNode target = new android.graphics.RenderNode("target");
        assertTrue(GlassLens.supported());
        Canvas bitmapCanvas = new Canvas(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888));
        assertFalse("a canvas that isn't recorded for the GPU gets no lens",
                lens.paint(bitmapCanvas, backdrop, 0f, 0f, 4f, 200, 100, new RectF(20, 20, 80, 60), 20f));
        Canvas canvas = target.beginRecording(200, 100);
        try {
            assertFalse("no backdrop, no lens", lens.paint(canvas, null, 0f, 0f, 4f, 200, 100, new RectF(20, 20, 80, 60), 20f));
            boolean drew = lens.paint(canvas, backdrop, 0f, 0f, 4f, 200, 100, new RectF(20, 20, 80, 60), 20f);
            assertEquals(drew ? 1 : 0, lens.painted);
            boolean again = lens.paint(canvas, backdrop, 0f, 0f, 4f, 200, 100, new RectF(30, 20, 90, 60), 20f);
            assertEquals("a lens that failed stays off, one that worked keeps working", drew, again);
        } finally {
            target.endRecording();
        }
        lens.discard();
    }

    /**
     * #1051, D#1045: from Android 12 a list's overscroll stretch lands on the render node its canvas is recording,
     * and a view takes it back off only its own node. The chat's list was drawn straight into the header glass's
     * backdrop, so a pull at the end of a chat stretched the backdrop node more each frame and it never came back:
     * the glass went dark and stayed. A scroller now draws into a node of its own inside the backdrop; a scroller
     * with overscroll off and a plain view still draw straight in.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33)
    public void aListsOverscrollStretchNeverLandsOnTheGlassBackdrop() {
        Context context = RuntimeEnvironment.getApplication();
        Caught list = new Caught(context);
        list.setNestedScrollingEnabled(true);
        list.layout(0, 0, 200, 300);
        Caught still = new Caught(context);
        still.setNestedScrollingEnabled(true);
        still.setOverScrollMode(View.OVER_SCROLL_NEVER);
        still.layout(0, 0, 200, 300);
        Caught.Plain row = new Caught.Plain(context);
        row.layout(0, 0, 200, 40);

        android.graphics.RenderNode backdrop = new android.graphics.RenderNode("backdrop");
        backdrop.setPosition(0, 0, 200, 300);
        Canvas recording = backdrop.beginRecording(200, 300);
        try {
            assertNull(GlassTabBar.drawLeavingOutSurfaces(recording, list, new HashSet<>(), 0));
            assertNull(GlassTabBar.drawLeavingOutSurfaces(recording, still, new HashSet<>(), 0));
            assertNull(GlassTabBar.drawLeavingOutSurfaces(recording, row, new HashSet<>(), 0));
        } finally {
            backdrop.endRecording();
        }
        assertNotNull("the list drew", list.node);
        assertNotSame("the list's stretch lands on a node of its own, not the glass", backdrop, list.node);
        assertSame("a scroller with overscroll off draws straight in", backdrop, still.node);
        assertSame("a plain view draws straight in", backdrop, row.node);
        assertTrue(backdrop.hasDisplayList());
    }

    /** A view group that keeps the render node its last canvas was recording, where an overscroll stretch would land. */
    private static final class Caught extends FrameLayout {
        Object node;

        Caught(Context context) {
            super(context);
        }

        @Override
        public void draw(Canvas canvas) {
            node = ReflectionHelpers.getField(canvas, "mNode");
            super.draw(canvas);
        }

        /** The same for a plain view. */
        static final class Plain extends View {
            Object node;

            Plain(Context context) {
                super(context);
            }

            @Override
            public void draw(Canvas canvas) {
                node = ReflectionHelpers.getField(canvas, "mNode");
                super.draw(canvas);
            }
        }
    }

    /**
     * #369: the rim mirrors the band at the pill's edge. The very edge shows what's two bands in, the order runs
     * backwards across the band, it meets the plain backdrop at the band's inner line, and past it nothing moves.
     */
    @Test
    public void theRimMirrorsTheBandAtTheEdge() {
        float band = 10f;
        assertEquals("the edge shows what's two bands in", 20f, GlassLens.rimSource(0f, band), 0f);
        float last = Float.MAX_VALUE;
        for (float depth = 0f; depth < band; depth += 0.5f) {
            float source = GlassLens.rimSource(depth, band);
            assertTrue("upside down across the band at " + depth, source < last);
            assertTrue("drawn from deeper in at " + depth, source > depth);
            last = source;
        }
        assertEquals("meets the backdrop at the band's inner line", band, GlassLens.rimSource(band - 0.001f, band), 0.01f);
        assertEquals(band, GlassLens.rimSource(band, band), 0f);
        assertEquals("past the band, as it is", 17f, GlassLens.rimSource(17f, band), 0f);
    }

    /**
     * #369: Bend light at the edges paints a rim over the liquid pill and over Search's circle beside it, where
     * the pill is blurred on Android 13 and newer. Off, no rim is made. Paused, the bar is the plain pill and
     * no rim is asked for.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void bendLightAtTheEdgesPaintsTheRimsOnlyWhenOn() {
        GlassTabBar.animationsOnForTests = false;
        for (boolean refract : new boolean[]{true, false}) {
            try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, true)) {
                FrameLayout feed = new FrameLayout(host.activity);
                feed.setBackgroundColor(Color.RED);
                host.root.addView(feed, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                host.nameSearch(1);
                Settings.GLASS_TAB_BAR_LIQUID.save(true);
                Settings.GLASS_TAB_BAR_REFRACT.save(refract);
                GlassTabBar.apply(host.activity);
                host.frame();
                host.frame();
                Object pill = host.bar.getBackground();
                assertTrue("no backdrop recorded", (boolean) ReflectionHelpers.getField(pill, "recorded"));
                host.recordBackground();
                assertTrue("the pill wasn't blurred", (boolean) ReflectionHelpers.getField(pill, "blurShown"));
                GlassLens rim = ReflectionHelpers.getField(pill, "rimLens");
                GlassLens circle = ReflectionHelpers.getField(pill, "circleRim");
                if (!refract) {
                    assertNull("off, no rim", rim);
                    assertNull("off, no rim on Search", circle);
                    continue;
                }
                assertNotNull(rim);
                assertNotNull("Search's circle gets a rim of its own", circle);
                assertEquals(1, rim.asked);
                assertEquals(1, circle.asked);

                PauseForTests.pause(HushgramPause.Reason.SWITCH);
                try {
                    host.recordBackground();
                    assertEquals("paused, the plain pill", 1, rim.asked);
                } finally {
                    PauseForTests.resume();
                }
            }
        }
    }

    /**
     * #391: with the liquid look off, Bend light at the edges paints the rim over the standard pill too, round
     * its own corners, and there's no Search circle to give a rim of its own. Off, no rim is made. Paused, the
     * bar is the plain pill and no rim is asked for.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void theStandardPillBendsLightAtItsEdgesToo() {
        GlassTabBar.animationsOnForTests = false;
        for (boolean refract : new boolean[]{true, false}) {
            try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, true)) {
                FrameLayout feed = new FrameLayout(host.activity);
                feed.setBackgroundColor(Color.RED);
                host.root.addView(feed, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                Settings.GLASS_TAB_BAR_LIQUID.save(false);
                Settings.GLASS_TAB_BAR_REFRACT.save(refract);
                GlassTabBar.apply(host.activity);
                host.frame();
                host.frame();
                Object pill = host.bar.getBackground();
                assertTrue("no backdrop recorded", (boolean) ReflectionHelpers.getField(pill, "recorded"));
                host.recordBackground();
                GlassLens rim = ReflectionHelpers.getField(pill, "rimLens");
                assertNull("no circle beside the standard pill", ReflectionHelpers.getField(pill, "circleRim"));
                if (!refract) {
                    assertNull("off, no rim", rim);
                    continue;
                }
                assertNotNull("the standard pill gets the rim", rim);
                assertEquals(1, rim.asked);

                PauseForTests.pause(HushgramPause.Reason.SWITCH);
                try {
                    host.recordBackground();
                    assertEquals("paused, the plain pill", 1, rim.asked);
                } finally {
                    PauseForTests.resume();
                }
            }
        }
    }

    @Test
    public void theCapsuleSlideIsTimedNotCountedAndEasesOut() {
        assertEquals(0f, GlassTabBar.slideProgress(0), 0f);
        assertEquals(0f, GlassTabBar.slideProgress(-5), 0f);
        assertEquals(1f, GlassTabBar.slideProgress(GlassTabBar.SLIDE_MS), 0f);
        assertEquals(1f, GlassTabBar.slideProgress(GlassTabBar.SLIDE_MS * 3), 0f);
        float half = GlassTabBar.slideProgress(GlassTabBar.SLIDE_MS / 2);
        // Eased out: more than halfway at half time, and always moving forward.
        assertTrue(half > 0.8f && half < 1f);
        float last = 0f;
        for (long t = 0; t <= GlassTabBar.SLIDE_MS; t += 7) {
            float now = GlassTabBar.slideProgress(t);
            assertTrue(now >= last);
            last = now;
        }
    }

    /** #289: the liquid bubble's spring goes a little past the tab, comes back, and rests with no visible step. */
    @Test
    public void theBubblesSpringGoesALittlePastItsTabAndRests() {
        assertEquals(0f, GlassTabBar.springProgress(0), 0f);
        assertEquals(0f, GlassTabBar.springProgress(-5), 0f);
        assertEquals(1f, GlassTabBar.springProgress(GlassTabBar.SPRING_MS), 0f);
        assertEquals(1f, GlassTabBar.springProgress(GlassTabBar.SPRING_MS * 3), 0f);
        float peak = 0f;
        for (long t = 0; t < GlassTabBar.SPRING_MS; t += 7) peak = Math.max(peak, GlassTabBar.springProgress(t));
        assertTrue("past the tab: " + peak, peak > 1.05f);
        assertTrue("only a little: " + peak, peak < 1.09f);
        assertEquals("no step when it rests", 1f, GlassTabBar.springProgress(GlassTabBar.SPRING_MS - 1), 0.004f);
    }

    /**
     * #289: partway through its spring the liquid bubble has gone past the first tab, but it squashes against
     * the pill's end instead of leaving it. The flat capsule has landed on the tab by then and doesn't go past.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void theSpringCarriesTheBubblePastItsTabButNotOutOfThePill() {
        GlassTabBar.animationsOnForTests = true;
        for (boolean liquid : new boolean[]{true, false}) {
            try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
                Settings.GLASS_TAB_BAR_LIQUID.save(liquid);
                assertTrue(host.bar.getChildAt(2).performClick());
                GlassTabBar.apply(host.activity);
                host.frame();
                Object pill = host.bar.getBackground();
                RectF capsule = ReflectionHelpers.getField(pill, "capsule");
                try (Pixels ignored = host.background()) { }
                settle(pill, GlassTabBar.SPRING_MS * 2);
                try (Pixels ignored = host.background()) { }

                assertTrue(host.bar.getChildAt(0).performClick());
                try (Pixels ignored = host.background()) { }
                settle(pill, GlassTabBar.SLIDE_MS + 20);
                try (Pixels ignored = host.background()) { }
                float target = ReflectionHelpers.getField(pill, "toLeft");
                float reached = ReflectionHelpers.getField(pill, "nowLeft");
                if (liquid) {
                    assertTrue("past the tab: " + reached + " vs " + target, reached < target - 1f);
                    RectF shape = ReflectionHelpers.getField(pill, "shrunk");
                    assertTrue("inside the pill: " + capsule + " in " + shape,
                            capsule.left >= shape.left + host.dp(GlassTabBar.HIGHLIGHT_INSET_DP) - 0.5f);
                } else {
                    assertEquals(target, reached, 0.5f);
                }

                settle(pill, GlassTabBar.SPRING_MS);
                try (Pixels ignored = host.background()) { }
                assertEquals("rests on the tab", target, (float) ReflectionHelpers.getField(pill, "nowLeft"), 0f);
            }
        }
    }

    @Test
    public void aLateFrameGetsNoRecordingUntilTheBlurIsTooOld() {
        // The first recording is always made.
        assertTrue(GlassTabBar.shouldRecord(false, 0, 40));
        // Not yet due.
        assertFalse(GlassTabBar.shouldRecord(true, GlassTabBar.RECORD_EVERY_MS - 1, 0));
        // Due, and the frame is on time.
        assertTrue(GlassTabBar.shouldRecord(true, GlassTabBar.RECORD_EVERY_MS, GlassTabBar.LATE_FRAME_MS));
        // Due, but the frame is late: it waits.
        assertFalse(GlassTabBar.shouldRecord(true, GlassTabBar.RECORD_EVERY_MS + 20, GlassTabBar.LATE_FRAME_MS + 1));
        // Too old to keep waiting, so it records even in a late frame.
        assertTrue(GlassTabBar.shouldRecord(true, GlassTabBar.MAX_STALE_MS, 60));
    }

    /**
     * #262: a blur recording that throws leaves the pill on its plain tint only until one works again.
     * Before, one failure turned the blur off for as long as the bar lived, and the pill stayed on the
     * dark tint. A blur that fails too many times in a row rests a while, then tries again, and one that
     * works in between starts the count over.
     */
    @Test
    public void aFailedBlurRecordingIsTriedAgain() {
        GlassTabBar.BlurTries tries = new GlassTabBar.BlurTries();
        long now = 10_000;
        assertFalse(tries.resting(now));
        for (int i = 1; i < GlassTabBar.BLUR_TRIES; i++) {
            assertFalse("a failure is tried again", tries.failed(now));
            assertFalse(tries.resting(now));
        }
        tries.worked();
        for (int i = 1; i < GlassTabBar.BLUR_TRIES; i++) {
            assertFalse("one that worked started the count over", tries.failed(now));
        }
        assertTrue("one too many in a row, and the blur rests", tries.failed(now));
        assertTrue(tries.resting(now));
        assertTrue(tries.resting(now + GlassTabBar.BLUR_REST_MS - 1));
        assertFalse("then tries again", tries.resting(now + GlassTabBar.BLUR_REST_MS));
        assertFalse("with the count started over", tries.failed(now + GlassTabBar.BLUR_REST_MS));
        assertFalse(tries.resting(now + GlassTabBar.BLUR_REST_MS));
    }

    @Test
    public void hapticTicksCloserThanTheMinimumGapAreDropped() {
        assertTrue(GlassTabBar.Haptics.farEnough(1000, 1000 - GlassTabBar.Haptics.MIN_TICK_GAP_MS));
        assertFalse(GlassTabBar.Haptics.farEnough(1000, 1000 - GlassTabBar.Haptics.MIN_TICK_GAP_MS + 1));
        assertTrue(GlassTabBar.Haptics.SOFT_SCALE > 0.2f && GlassTabBar.Haptics.SOFT_SCALE < 0.7f);
        // The short pulse is short and clearly felt, not a long weak buzz.
        assertTrue(GlassTabBar.Haptics.SHORT_MS >= 3 && GlassTabBar.Haptics.SHORT_MS <= 10);
        assertTrue(GlassTabBar.Haptics.SHORT_AMPLITUDE > 100 && GlassTabBar.Haptics.SHORT_AMPLITUDE <= 255);
    }

    /**
     * #640: at 100% every style plays the tick it always has. Lighter and stronger move it to the built-in
     * tick or heavy click, a weaker or harder and longer pulse, or a smaller primitive or the click primitive,
     * and a motor that runs at one strength only gets a longer pulse above 100%.
     */
    @Test
    public void hapticStrengthMovesEachStyleOffItsOwnTick() {
        int q = android.os.Build.VERSION_CODES.Q;
        int t = android.os.Build.VERSION_CODES.TIRAMISU;
        int tick = android.os.VibrationEffect.Composition.PRIMITIVE_TICK;
        int click = android.os.VibrationEffect.Composition.PRIMITIVE_CLICK;
        assertEquals(100, (int) Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH.defaultValue);

        GlassTabBar.Haptics.Plan plan = GlassTabBar.Haptics.plan(HapticStyle.SYSTEM, 100, t, true, true, true);
        assertEquals(android.os.VibrationEffect.EFFECT_CLICK, plan.effect);
        plan = GlassTabBar.Haptics.plan(HapticStyle.SYSTEM, 50, t, true, true, true);
        assertEquals(android.os.VibrationEffect.EFFECT_TICK, plan.effect);
        plan = GlassTabBar.Haptics.plan(HapticStyle.SYSTEM, 150, t, true, true, true);
        assertEquals(android.os.VibrationEffect.EFFECT_HEAVY_CLICK, plan.effect);

        plan = GlassTabBar.Haptics.plan(HapticStyle.SHORT, 100, t, true, true, true);
        assertEquals(-1, plan.effect);
        assertEquals(-1, plan.primitive);
        assertEquals(GlassTabBar.Haptics.SHORT_MS, plan.ms);
        assertEquals(GlassTabBar.Haptics.SHORT_AMPLITUDE, plan.amplitude);
        plan = GlassTabBar.Haptics.plan(HapticStyle.SHORT, 50, t, true, true, true);
        assertEquals(GlassTabBar.Haptics.SHORT_MS, plan.ms);
        assertEquals(85, plan.amplitude);
        plan = GlassTabBar.Haptics.plan(HapticStyle.SHORT, 200, t, true, true, true);
        assertEquals("past the motor's top, the rest goes into the length", 255, plan.amplitude);
        assertTrue(plan.ms > GlassTabBar.Haptics.SHORT_MS);

        plan = GlassTabBar.Haptics.plan(HapticStyle.SOFT, 100, t, true, true, true);
        assertEquals(tick, plan.primitive);
        assertEquals(GlassTabBar.Haptics.SOFT_SCALE, plan.scale, 0.001f);
        plan = GlassTabBar.Haptics.plan(HapticStyle.SOFT, 50, t, true, true, true);
        assertEquals(GlassTabBar.Haptics.SOFT_SCALE / 2f, plan.scale, 0.001f);
        plan = GlassTabBar.Haptics.plan(HapticStyle.FULL, 100, t, true, true, true);
        assertEquals(tick, plan.primitive);
        assertEquals(1f, plan.scale, 0.001f);
        plan = GlassTabBar.Haptics.plan(HapticStyle.FULL, 150, t, true, true, true);
        assertEquals("a full tick made stronger is the click primitive", click, plan.primitive);
        assertEquals(0.75f, plan.scale, 0.001f);
        plan = GlassTabBar.Haptics.plan(HapticStyle.FULL, 150, t, true, true, false);
        assertEquals("without the click primitive the tick stays at its top", tick, plan.primitive);
        assertEquals(1f, plan.scale, 0.001f);

        // A motor that runs at one strength only (#640's phone may be one): the built-in effects as before
        // up to 100%, and a pulse that grows with the slider above it.
        plan = GlassTabBar.Haptics.plan(HapticStyle.SYSTEM, 100, t, false, false, false);
        assertEquals(android.os.VibrationEffect.EFFECT_CLICK, plan.effect);
        plan = GlassTabBar.Haptics.plan(HapticStyle.SHORT, 100, t, false, false, false);
        assertEquals(android.os.VibrationEffect.EFFECT_TICK, plan.effect);
        for (HapticStyle style : HapticStyle.values()) {
            GlassTabBar.Haptics.Plan stronger = GlassTabBar.Haptics.plan(style, 150, t, false, true, true);
            GlassTabBar.Haptics.Plan strongest = GlassTabBar.Haptics.plan(style, 200, t, false, true, true);
            assertEquals(style.name(), -1, stronger.effect);
            assertEquals(style.name(), -1, stronger.primitive);
            assertEquals(style.name(), android.os.VibrationEffect.DEFAULT_AMPLITUDE, stronger.amplitude);
            assertEquals(style.name(), Math.round(GlassTabBar.Haptics.PULSE_MS * 1.5f * 1.5f), stronger.ms);
            assertEquals(style.name(), GlassTabBar.Haptics.PULSE_MS * 4, strongest.ms);
        }
        assertTrue("long enough for a coin motor to spin up", GlassTabBar.Haptics.PULSE_MS * 4 >= 50);

        // Android 10, before primitives, still plays the built-in tick, heavier when stronger.
        plan = GlassTabBar.Haptics.plan(HapticStyle.SOFT, 100, q, true, false, false);
        assertEquals(android.os.VibrationEffect.EFFECT_TICK, plan.effect);
        plan = GlassTabBar.Haptics.plan(HapticStyle.SOFT, 150, q, true, false, false);
        assertEquals(android.os.VibrationEffect.EFFECT_HEAVY_CLICK, plan.effect);
    }

    /**
     * #689: 200% was still barely felt on some phones. Everything past 100% played the one built-in heavy click
     * (or the click primitive at its top), so 125% to 200% felt the same, and a phone's heavy click can be weak.
     * Past 150% every style plays a full-strength pulse that keeps growing to the top of the slider, on any motor.
     */
    @Test
    public void hapticStrengthKeepsGrowingToTheTopOfTheSlider() {
        int t = android.os.Build.VERSION_CODES.TIRAMISU;
        for (HapticStyle style : HapticStyle.values()) {
            for (boolean amplitude : new boolean[] {true, false}) {
                for (boolean primitives : new boolean[] {true, false}) {
                    String what = style + " amplitude=" + amplitude + " primitives=" + primitives;
                    GlassTabBar.Haptics.Plan high = GlassTabBar.Haptics.plan(style, 175, t, amplitude, primitives, primitives);
                    GlassTabBar.Haptics.Plan top = GlassTabBar.Haptics.plan(style, 200, t, amplitude, primitives, primitives);
                    assertEquals(what, -1, top.effect);
                    assertEquals(what, -1, top.primitive);
                    assertEquals(what, amplitude ? 255 : android.os.VibrationEffect.DEFAULT_AMPLITUDE, top.amplitude);
                    assertEquals(what, -1, high.effect);
                    assertTrue(what + " grows from " + high.ms + " to " + top.ms, top.ms > high.ms);
                    assertTrue(what + " clearly felt, even on a coin motor: " + top.ms, top.ms >= 50);
                    assertTrue(what + " still a tap, not a buzz: " + top.ms, top.ms <= 80);
                }
            }
        }
        assertEquals("up to 150% the crisp heavy click stays", android.os.VibrationEffect.EFFECT_HEAVY_CLICK,
                GlassTabBar.Haptics.plan(HapticStyle.SYSTEM, 150, t, true, false, false).effect);
        int last = 0;
        for (int percent = 125; percent <= 200; percent += 25) {
            int ms = GlassTabBar.Haptics.plan(HapticStyle.SYSTEM, percent, t, false, false, false).ms;
            assertTrue("one strength motors get longer at every step: " + percent + "% is " + ms + " ms", ms > last);
            last = ms;
        }
    }

    /** #640: the click's volume follows the slider on a curve, 70% close to the phone's own click and 100% full. */
    @Test
    public void theTapSoundVolumeFollowsTheSliderOnACurve() {
        assertEquals(70, (int) Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME.defaultValue);
        assertFalse("off to start", Settings.GLASS_TAB_BAR_TAP_SOUND.defaultValue);
        assertEquals(1f, GlassTabBar.TapSound.volumeOf(100), 0.001f);
        assertEquals(0.49f, GlassTabBar.TapSound.volumeOf(70), 0.001f);
        assertEquals(0.01f, GlassTabBar.TapSound.volumeOf(10), 0.001f);
        assertTrue(GlassTabBar.TapSound.volumeOf(40) < GlassTabBar.TapSound.volumeOf(50));
        assertEquals(1f, GlassTabBar.TapSound.volumeOf(150), 0.001f);
    }

    /**
     * #640: with the haptics off, the highlight moving to another tab clicks once Tap sound on the tab bar is
     * on, read as it moves so no restart is needed, and stays quiet while it's off.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 34, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void theTapSoundClicksWhenTheHighlightMovesToAnotherTab() throws Exception {
        GlassTabBar.animationsOnForTests = false;
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            GlassTabBar.apply(host.activity);
            host.layout();
            ReflectionHelpers.setStaticField(GlassTabBar.TapSound.class, "lastClick", 0L);
            assertTrue(host.bar.getChildAt(0).performClick());
            host.background().close();
            assertTrue(host.bar.getChildAt(3).performClick());
            host.background().close();
            assertEquals("off, nothing plays", 0L, (long) ReflectionHelpers.getStaticField(GlassTabBar.TapSound.class, "lastClick"));

            Settings.GLASS_TAB_BAR_TAP_SOUND.save(true);
            assertTrue(host.bar.getChildAt(1).performClick());
            host.background().close();
            assertTrue("on, the move to another tab clicks",
                    (long) ReflectionHelpers.getStaticField(GlassTabBar.TapSound.class, "lastClick") > 0L);
        } finally {
            ReflectionHelpers.setStaticField(GlassTabBar.TapSound.class, "lastClick", 0L);
        }
    }

    /**
     * Where the tabs swipe sideways, Home's pager is the content's sibling with the bar's height as its
     * bottom margin. Floating, it runs down behind the pill like the content's own screens; a sibling
     * that isn't the pager, and a margin that isn't the bar's height, are left alone.
     */
    @Test
    public void homesSwipePagerBesideTheContentRunsBehindThePillToo() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout holder = new FrameLayout(context);
        FrameLayout content = new FrameLayout(context);
        View screen = withMargin(new View(context), 126);
        View hiddenBar = withMargin(new View(context), 0);
        content.addView(screen);
        content.addView(hiddenBar);
        View pager = withMargin(new View(context), 126);
        pager.setId(0x7f0b0001);
        View other = withMargin(new View(context), 126);
        other.setId(0x7f0b0002);
        holder.addView(content);
        holder.addView(pager);
        holder.addView(other);

        // The count is what the debug line reports (#509), so a pass that moves nothing writes nothing.
        assertEquals("the content's screen and the pager moved", 2,
                GlassTabBar.screensAboveTheBar(content, 0x7f0b0001, 126, 0));

        assertEquals("the content's screen", 0, margin(screen));
        assertEquals("a screen Instagram already let run down", 0, margin(hiddenBar));
        assertEquals("Home's swipe pager", 0, margin(pager));
        assertEquals("another sibling", 126, margin(other));
        assertEquals("the same pass again moves nothing", 0,
                GlassTabBar.screensAboveTheBar(content, 0x7f0b0001, 126, 0));

        View tallerPager = withMargin(new View(context), 126);
        tallerPager.setId(0x7f0b0003);
        holder.addView(tallerPager);
        assertEquals("only the new pager moved", 1, GlassTabBar.screensAboveTheBar(content, 0x7f0b0003, 126, 150));
        assertEquals("not floating, the pager stops at a taller pill's top", 150, margin(tallerPager));
        assertEquals("a margin already changed stays", 0, margin(pager));

        View noPager = withMargin(new View(context), 126);
        holder.addView(noPager);
        assertEquals(0, GlassTabBar.screensAboveTheBar(content, 0, 126, 0));
        assertEquals("no pager id, no sibling touched", 126, margin(noPager));
    }

    /**
     * #1255, #989, #843: with Full screen Reels hiding the navigation bar, Instagram's solid bar on Reels counts the
     * system's height for the bar it can't see (S22: 56 dp tabs and 42 px, 200 px), while the swipe pager's margin
     * counts the bar as the window shows it, none (158 px). Taken for no margin of Instagram's, the pager stopped
     * 158 px above the screen's foot, a black band under the reel. Short of the bar's height by no more than
     * Instagram counts for an unseen bar, it's Instagram's margin; with the bar shown, or a screen of the content's
     * own, only the bar's height is.
     */
    @Test
    public void aSwipePagerKeptShortOfAHiddenNavigationBarRunsBehindThePillToo() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout holder = new FrameLayout(context);
        FrameLayout content = new FrameLayout(context);
        View screen = withMargin(new View(context), 158);
        content.addView(screen);
        View pager = withMargin(new View(context), 158);
        pager.setId(0x7f0b0001);
        holder.addView(content);
        holder.addView(pager);
        float density = 2.8125f;
        int unseen = GlassTabBar.unseenNavRoom(0, density);
        assertEquals("24 dp, the most Instagram counts for a bar it can't see", 68, unseen);
        assertEquals("a window showing its bar", 0, GlassTabBar.unseenNavRoom(135, density));
        assertEquals("a window that can't say", 0, GlassTabBar.unseenNavRoom(-1, density));

        assertEquals("the bar shown, the pager's margin isn't the bar's height", 0,
                GlassTabBar.screensAboveTheBar(content, 0x7f0b0001, 200, 0, 0, new HashMap<>()));
        assertEquals(158, margin(pager));
        assertEquals("only the pager moved", 1,
                GlassTabBar.screensAboveTheBar(content, 0x7f0b0001, 200, unseen, 0, new HashMap<>()));
        assertEquals("floating, the pager runs to the foot", 0, margin(pager));
        assertEquals("the content's own screens count the whole bar", 158, margin(screen));
        assertEquals("settled", 0, GlassTabBar.screensAboveTheBar(content, 0x7f0b0001, 200, unseen, 0, new HashMap<>()));

        withMargin(pager, 158);
        assertEquals(1, GlassTabBar.screensAboveTheBar(content, 0x7f0b0001, 200, unseen, 230, new HashMap<>()));
        assertEquals("docked, the pager stops at the pill's top", 230, margin(pager));
        withMargin(pager, 120);
        assertEquals("further short than an unseen bar is someone else's", 0,
                GlassTabBar.screensAboveTheBar(content, 0x7f0b0001, 200, unseen, 0, new HashMap<>()));
        assertEquals(120, margin(pager));
        withMargin(pager, 190);
        assertEquals("a docked pill already within reach is left there", 0,
                GlassTabBar.screensAboveTheBar(content, 0x7f0b0001, 200, unseen, 190, new HashMap<>()));
    }

    /**
     * #136 and #144: the glass finds each SurfaceView under the bar and the views on the way down to it, and
     * nothing else. A TextureView draws like any view, so it isn't one, and the bar's own branch isn't looked at.
     */
    @Test
    public void theGlassFindsEachSurfaceViewUnderTheBarAndTheWayDownToIt() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout holder = new FrameLayout(context);
        FrameLayout pager = new FrameLayout(context);
        FrameLayout page = new FrameLayout(context);
        FrameLayout media = new FrameLayout(context);
        SurfaceView video = new SurfaceView(context);
        View cover = new View(context);
        View caption = new View(context);
        FrameLayout other = new FrameLayout(context);
        TextureView texture = new TextureView(context);
        FrameLayout bar = new FrameLayout(context);
        SurfaceView inBar = new SurfaceView(context);
        media.addView(video);
        media.addView(cover);
        page.addView(media);
        page.addView(caption);
        pager.addView(page);
        other.addView(texture);
        bar.addView(inBar);
        holder.addView(pager);
        holder.addView(other);
        holder.addView(bar);
        Set<View> paths = new HashSet<>();
        paths.add(caption);

        assertTrue(GlassTabBar.surfacePaths(holder, 2, paths));
        assertEquals(new HashSet<>(java.util.Arrays.asList(pager, page, media, video)), paths);

        assertFalse("only the views under the bar count", GlassTabBar.surfacePaths(holder, 0, paths));
        assertTrue(paths.isEmpty());
        pager.removeView(page);
        assertFalse("a TextureView isn't left out", GlassTabBar.surfacePaths(holder, 2, paths));
        assertTrue(paths.isEmpty());
    }

    /**
     * #136 and #144: the glass draws the views under the bar without their SurfaceViews, everything else where
     * it sits. Drawn into the glass a second time, a SurfaceView had its video moved under the pill and left
     * black where it played, so the glass gave up its blur whenever a video was on screen anywhere, and the
     * pill went flat and nearly opaque as a feed of videos scrolled. Drawing the views whole, the old way,
     * draws the SurfaceView, so the count below proves it's seen.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theGlassDrawsTheViewsUnderTheBarWithoutTheirSurfaceViews() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout holder = new FrameLayout(context);
        FrameLayout feed = new FrameLayout(context);
        feed.setBackground(new ColorDrawable(Color.RED));
        CountingSurface video = new CountingSurface(context);
        View caption = new View(context);
        caption.setBackground(new ColorDrawable(Color.GREEN));
        View faded = new View(context);
        faded.setBackground(new ColorDrawable(Color.BLUE));
        faded.setAlpha(0f);
        feed.addView(video);
        feed.addView(caption);
        feed.addView(faded);
        holder.addView(feed);
        holder.layout(0, 0, 100, 100);
        feed.layout(0, 10, 100, 100);
        video.layout(0, 0, 100, 50);
        caption.layout(0, 60, 100, 80);
        faded.layout(0, 0, 100, 20);
        feed.scrollTo(0, 5);
        Set<View> paths = new HashSet<>();
        assertTrue(GlassTabBar.surfacePaths(holder, 1, paths));

        Bitmap old = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        Canvas oldCanvas = new Canvas(old);
        oldCanvas.translate(feed.getLeft(), feed.getTop());
        feed.draw(oldCanvas);
        assertTrue("drawn whole, the feed draws its SurfaceView", video.drawn > 0);

        video.drawn = 0;
        Bitmap glass = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        GlassTabBar.drawLeavingOutSurfaces(new Canvas(glass), feed, paths, 0);

        assertEquals("the SurfaceView is left out", 0, video.drawn);
        assertEquals("#144: the video's place is cleared, not the feed's background", 0, glass.getPixel(50, 30));
        assertEquals("the feed's own background still shows round it", Color.RED, glass.getPixel(50, 58));
        assertEquals("a child draws where it sits, scrolled", Color.GREEN, glass.getPixel(50, 66));
        assertEquals(Color.RED, glass.getPixel(50, 86));
        assertEquals("a see-through child isn't drawn", 0, glass.getPixel(50, 12));
        assertEquals("nothing above the feed", 0, glass.getPixel(50, 5));

        // With a copy of the video's frame, the frame draws in its place, under what's drawn after it.
        Bitmap frame = Bitmap.createBitmap(10, 5, Bitmap.Config.ARGB_8888);
        frame.eraseColor(Color.YELLOW);
        Bitmap withFrame = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        GlassTabBar.drawLeavingOutSurfaces(new Canvas(withFrame), feed, paths, new HashSet<>(),
                view -> view == video ? frame : null, 0);
        assertEquals("the copied frame fills the video's place", Color.YELLOW, withFrame.getPixel(50, 30));
        assertEquals("stretched to the whole of it", Color.YELLOW, withFrame.getPixel(98, 53));
        assertEquals(Color.RED, withFrame.getPixel(50, 58));
        assertEquals(Color.GREEN, withFrame.getPixel(50, 66));
        assertEquals(0, video.drawn);
    }

    /**
     * #222: the glass leaves a Reels viewer out of what it draws, the way it leaves out a SurfaceView, so a
     * reel's video is drawn once, where it plays, and never a second time into the blur. What's round the
     * viewer still draws. Drawn the old way, the viewer and its video go into the glass, so the count
     * below proves it's seen.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theGlassLeavesTheReelsViewerOutOfWhatItDraws() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout holder = new FrameLayout(context);
        FrameLayout screens = new FrameLayout(context);
        screens.setBackground(new ColorDrawable(Color.RED));
        FrameLayout viewer = new FrameLayout(context);
        AtomicInteger drawn = new AtomicInteger();
        View video = new View(context) {
            @Override public void draw(Canvas canvas) {
                drawn.incrementAndGet();
                super.draw(canvas);
            }
        };
        video.setBackground(new ColorDrawable(Color.BLUE));
        viewer.addView(video);
        View caption = new View(context);
        caption.setBackground(new ColorDrawable(Color.GREEN));
        screens.addView(viewer);
        screens.addView(caption);
        holder.addView(screens);
        holder.layout(0, 0, 100, 100);
        screens.layout(0, 0, 100, 100);
        viewer.layout(0, 0, 100, 60);
        video.layout(0, 0, 100, 60);
        caption.layout(0, 70, 100, 90);

        Set<View> paths = new HashSet<>();
        Set<View> skipped = new HashSet<>();
        assertFalse("a view elsewhere isn't left out", GlassTabBar.leaveOut(new View(context), holder, paths, skipped));
        assertTrue(paths.isEmpty());
        assertTrue(skipped.isEmpty());
        assertTrue(GlassTabBar.leaveOut(viewer, holder, paths, skipped));
        assertTrue("the way down to the viewer", paths.contains(screens) && paths.contains(viewer));
        assertFalse(paths.contains(holder));
        assertTrue(skipped.contains(viewer));

        // The old way, with no SurfaceView under the bar: the screens draw whole, the viewer among them.
        Bitmap old = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        GlassTabBar.drawLeavingOutSurfaces(new Canvas(old), screens, new HashSet<>(), 0);
        assertTrue("drawn the old way, the reel's video goes into the glass", drawn.get() > 0);
        assertEquals(Color.BLUE, old.getPixel(50, 30));

        drawn.set(0);
        Bitmap glass = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        GlassTabBar.drawLeavingOutSurfaces(new Canvas(glass), screens, paths, skipped, 0);
        assertEquals("the viewer is left out", 0, drawn.get());
        assertEquals("what's behind it still shows", Color.RED, glass.getPixel(50, 30));
        assertEquals("and so does what's round it", Color.GREEN, glass.getPixel(50, 80));
    }

    /**
     * #583: Instagram's rows leave their background to the window, so what the glass recorded there was
     * empty and the sharp screen under the pill showed through. The bar's colour goes under everything now,
     * and what's drawn still goes over it, with a SurfaceView's place still cleared.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theGlassFillsWhatTheScreensLeaveEmptyWithTheBarsColour() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout parent = new FrameLayout(context);
        FrameLayout feed = new FrameLayout(context);
        View row = new View(context);
        row.setBackground(new ColorDrawable(Color.GREEN));
        CountingSurface video = new CountingSurface(context);
        feed.addView(row);
        feed.addView(video);
        View bar = new View(context);
        parent.addView(feed);
        parent.addView(bar);
        parent.layout(0, 0, 100, 100);
        feed.layout(0, 0, 100, 100);
        row.layout(0, 10, 100, 30);
        video.layout(0, 50, 100, 70);
        bar.layout(0, 80, 100, 100);
        Set<View> paths = new HashSet<>();
        assertTrue(GlassTabBar.surfacePaths(parent, 1, paths));

        Bitmap glass = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        GlassTabBar.drawUnderBar(new Canvas(glass), Color.WHITE, parent, 1, 0, 100, paths, new HashSet<>(), null, null);

        assertEquals("nothing drawn there, so the bar's colour fills it", Color.WHITE, glass.getPixel(50, 5));
        assertEquals("and under the last row", Color.WHITE, glass.getPixel(50, 40));
        assertEquals("a row draws over it", Color.GREEN, glass.getPixel(50, 20));
        assertEquals("a SurfaceView's place stays cleared", 0, glass.getPixel(50, 60));
    }

    /**
     * #429: a row that throws as the glass draws it, as one Instagram is recycling while a list scrolls can,
     * is left out of that recording, and what's round it still draws. The throw cut the whole recording short
     * before, and the pill dropped to its plain tint for the frame and back, a flicker while swiping.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void aRowThatThrowsAsTheGlassDrawsItIsLeftOutAndTheRestStillDraws() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout parent = new FrameLayout(context);
        FrameLayout feed = new FrameLayout(context);
        View recycled = new View(context) {
            @Override protected void onDraw(Canvas canvas) {
                canvas.save();
                canvas.translate(0, 40);
                throw new RuntimeException("Canvas: trying to use a recycled bitmap");
            }
        };
        recycled.setBackground(new ColorDrawable(Color.BLUE));
        View row = new View(context);
        row.setBackground(new ColorDrawable(Color.GREEN));
        CountingSurface video = new CountingSurface(context);
        feed.addView(recycled);
        feed.addView(row);
        feed.addView(video);
        View bar = new View(context);
        parent.addView(feed);
        parent.addView(bar);
        parent.layout(0, 0, 100, 100);
        feed.layout(0, 0, 100, 100);
        recycled.layout(0, 0, 100, 20);
        row.layout(0, 30, 100, 50);
        video.layout(0, 60, 100, 75);
        bar.layout(0, 80, 100, 100);
        Set<View> paths = new HashSet<>();
        assertTrue(GlassTabBar.surfacePaths(parent, 1, paths));

        Bitmap glass = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(glass);
        int saves = canvas.getSaveCount();
        Throwable threw = GlassTabBar.drawUnderBar(canvas, Color.WHITE, parent, 1, 0, 100, paths, new HashSet<>(),
                null, null);

        assertNotNull("the throw comes back for the report", threw);
        assertEquals("the saves it left open are gone", saves, canvas.getSaveCount());
        assertEquals("a row after it draws where it sits", Color.GREEN, glass.getPixel(50, 40));
        assertEquals(Color.WHITE, glass.getPixel(50, 55));
        assertEquals("a SurfaceView's place is still cleared", 0, glass.getPixel(50, 70));

        recycled.setVisibility(View.GONE);
        assertNull("nothing threw", GlassTabBar.drawUnderBar(new Canvas(Bitmap.createBitmap(100, 100,
                Bitmap.Config.ARGB_8888)), Color.WHITE, parent, 1, 0, 100, paths, new HashSet<>(), null, null));
    }

    /**
     * #583: the viewer stays out of the glass (#222), and a copy of its reel goes in its place, through
     * the video's own crop, so a floating pill blurs the reel behind it. Before a copy, the place is clear.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void aFloatingPillBlursACopyOfTheReelInTheLeftOutViewersPlace() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout parent = new FrameLayout(context);
        parent.setBackground(new ColorDrawable(Color.RED));
        AtomicInteger drawn = new AtomicInteger();
        FrameLayout viewer = new FrameLayout(context) {
            @Override public void draw(Canvas canvas) {
                drawn.incrementAndGet();
                super.draw(canvas);
            }
        };
        TextureView video = new TextureView(context);
        View elsewhere = new TextureView(context);
        viewer.addView(video);
        viewer.addView(elsewhere);
        parent.addView(viewer);
        parent.addView(new View(context));
        parent.layout(0, 0, 100, 200);
        viewer.layout(0, 0, 100, 200);
        video.layout(0, 80, 100, 200);
        elsewhere.layout(0, 0, 100, 60);
        Matrix shiftedDown = new Matrix();
        shiftedDown.setTranslate(0, 20);
        video.setTransform(shiftedDown);

        Set<View> paths = new HashSet<>();
        Set<View> skipped = new HashSet<>();
        assertTrue(GlassTabBar.leaveOut(viewer, parent, paths, skipped));
        ReelFrames reels = new ReelFrames();

        Bitmap before = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888);
        GlassTabBar.drawUnderBar(new Canvas(before), Color.BLACK, parent, 1, 150, 50, paths, skipped, null, reels);
        assertEquals("no copy yet: the place stays clear, not the bar's colour", 0, before.getPixel(50, 170));

        ReelBlurBars.FrameSource original = ReelFrames.source;
        ReelFrames.Copier originalCopier = ReelFrames.copier;
        // The copy that holds the main thread: before Android 14, and for a video whose surface gives nothing back.
        ReelFrames.copier = null;
        Map<View, Integer> asked = new HashMap<>();
        ReelFrames.source = (from, reuse, width, height) -> {
            asked.merge(from, 1, Integer::sum);
            assertEquals(100 / ReelFrames.SCALE, width);
            assertEquals(120 / ReelFrames.SCALE, height);
            Bitmap frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            frame.eraseColor(Color.YELLOW);
            return frame;
        };
        try {
            assertTrue(reels.copy(viewer, parent, 150, 50, 1000L));
            assertNull("only the video behind the strip is copied", asked.get(elsewhere));
            assertEquals(Integer.valueOf(1), asked.get(video));
            reels.copy(viewer, parent, 150, 50, 1000L + ReelFrames.COPY_EVERY_MS - 1);
            assertEquals("a copy too soon isn't taken", Integer.valueOf(1), asked.get(video));
            reels.copy(viewer, parent, 150, 50, 1000L + ReelFrames.COPY_EVERY_MS);
            assertEquals(Integer.valueOf(2), asked.get(video));

            Bitmap glass = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888);
            GlassTabBar.drawUnderBar(new Canvas(glass), Color.BLACK, parent, 1, 150, 50, paths, skipped, null, reels);
            assertEquals("the reel's copy fills the video's place", Color.YELLOW, glass.getPixel(50, 170));
            assertEquals("through the video's crop", 0, glass.getPixel(50, 90));
            assertEquals("and the viewer's other place stays clear", 0, glass.getPixel(50, 40));
            assertEquals("the viewer itself is never drawn again (#222)", 0, drawn.get());

            viewer.setTranslationY(-100);
            assertFalse("moved off the strip, the reel isn't copied", reels.copy(viewer, parent, 150, 50, 5000L));
            viewer.setTranslationY(0);
        } finally {
            ReelFrames.source = original;
            ReelFrames.copier = originalCopier;
        }
    }

    /**
     * #672: on Android 14 the reel's copy is read from its surface and lands later, so the main thread never
     * waits on the GPU for it. One copy is on its way at a time, into a bitmap the glass isn't drawing, and a
     * video whose surface keeps giving nothing back is read the old way.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 34)
    public void onAndroid14AReelIsCopiedWithoutHoldingTheMainThread() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout parent = new FrameLayout(context);
        FrameLayout viewer = new FrameLayout(context);
        TextureView video = new TextureView(context);
        viewer.addView(video);
        parent.addView(viewer);
        parent.addView(new View(context));
        parent.layout(0, 0, 100, 200);
        viewer.layout(0, 0, 100, 200);
        video.layout(0, 80, 100, 200);
        Set<View> paths = new HashSet<>();
        Set<View> skipped = new HashSet<>();
        assertTrue(GlassTabBar.leaveOut(viewer, parent, paths, skipped));
        ReelFrames reels = new ReelFrames();

        ReelBlurBars.FrameSource originalSource = ReelFrames.source;
        ReelFrames.Copier originalCopier = ReelFrames.copier;
        assertNotNull("Android 14 copies from the video's surface", originalCopier);
        java.util.List<Bitmap> into = new java.util.ArrayList<>();
        java.util.List<java.util.function.Consumer<Boolean>> landing = new java.util.ArrayList<>();
        AtomicInteger heldTheMainThread = new AtomicInteger();
        ReelFrames.copier = (from, bitmap, done) -> {
            assertSame(video, from);
            into.add(bitmap);
            landing.add(done);
        };
        ReelFrames.source = (from, reuse, width, height) -> {
            heldTheMainThread.incrementAndGet();
            Bitmap frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            frame.eraseColor(Color.BLUE);
            return frame;
        };
        try {
            long now = 1000L;
            assertTrue(reels.copy(viewer, parent, 150, 50, now));
            assertEquals("one copy asked for", 1, into.size());
            assertEquals(100 / ReelFrames.SCALE, into.get(0).getWidth());
            assertEquals(120 / ReelFrames.SCALE, into.get(0).getHeight());
            assertEquals("the main thread never waited on the GPU", 0, heldTheMainThread.get());
            assertEquals("not landed yet, the place stays clear", 0, glass(parent, paths, skipped, reels).getPixel(50, 170));

            reels.copy(viewer, parent, 150, 50, now + 3 * ReelFrames.COPY_EVERY_MS);
            assertEquals("one copy on its way at a time", 1, into.size());
            into.get(0).eraseColor(Color.YELLOW);
            landing.get(0).accept(true);
            assertEquals("the landed copy fills the video's place", Color.YELLOW,
                    glass(parent, paths, skipped, reels).getPixel(50, 170));

            for (int miss = 0; miss < ReelFrames.MOST_MISSES; miss++) {
                now += ReelFrames.COPY_EVERY_MS;
                reels.copy(viewer, parent, 150, 50, now);
                assertEquals(2 + miss, into.size());
                assertTrue("the next copy never writes the one being drawn", into.get(into.size() - 1) != into.get(0));
                landing.get(landing.size() - 1).accept(false);
                assertEquals("a copy that comes back empty keeps the last one", Color.YELLOW,
                        glass(parent, paths, skipped, reels).getPixel(50, 170));
            }
            assertEquals(0, heldTheMainThread.get());
            now += ReelFrames.COPY_EVERY_MS;
            reels.copy(viewer, parent, 150, 50, now);
            assertEquals("after that many misses the surface isn't asked again", 1 + ReelFrames.MOST_MISSES, into.size());
            assertEquals("and the video is read the old way", 1, heldTheMainThread.get());
            assertEquals(Color.BLUE, glass(parent, paths, skipped, reels).getPixel(50, 170));
        } finally {
            ReelFrames.source = originalSource;
            ReelFrames.copier = originalCopier;
        }
    }

    /**
     * #583: a reel still loading gives nothing back, so its first copies missed in a row and the video it
     * played in was read the old way for good, the blur falling behind on about half the reels until a
     * scroll let go of it. Its surface is asked again a little later, and a copy that lands puts it back.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 34)
    public void aVideoReadTheOldWayHasItsSurfaceAskedAgain() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout parent = new FrameLayout(context);
        FrameLayout viewer = new FrameLayout(context);
        TextureView video = new TextureView(context);
        viewer.addView(video);
        parent.addView(viewer);
        parent.addView(new View(context));
        parent.layout(0, 0, 100, 200);
        viewer.layout(0, 0, 100, 200);
        video.layout(0, 80, 100, 200);
        Set<View> paths = new HashSet<>();
        Set<View> skipped = new HashSet<>();
        assertTrue(GlassTabBar.leaveOut(viewer, parent, paths, skipped));
        ReelFrames reels = new ReelFrames();

        ReelBlurBars.FrameSource originalSource = ReelFrames.source;
        ReelFrames.Copier originalCopier = ReelFrames.copier;
        java.util.List<Bitmap> into = new java.util.ArrayList<>();
        java.util.List<java.util.function.Consumer<Boolean>> landing = new java.util.ArrayList<>();
        AtomicInteger heldTheMainThread = new AtomicInteger();
        ReelFrames.copier = (from, bitmap, done) -> {
            into.add(bitmap);
            landing.add(done);
        };
        ReelFrames.source = (from, reuse, width, height) -> {
            heldTheMainThread.incrementAndGet();
            Bitmap frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            frame.eraseColor(Color.BLUE);
            return frame;
        };
        try {
            long now = 1000L;
            for (int miss = 0; miss < ReelFrames.MOST_MISSES; miss++) {
                reels.copy(viewer, parent, 150, 50, now);
                assertEquals("still loading, so the surface is asked", 1 + miss, into.size());
                landing.get(landing.size() - 1).accept(false);
                now += ReelFrames.COPY_LATER_EVERY_MS;
            }
            long lastMiss = now - ReelFrames.COPY_LATER_EVERY_MS;
            reels.copy(viewer, parent, 150, 50, now);
            assertEquals("right after the misses it's read the old way", 1, heldTheMainThread.get());
            assertEquals(ReelFrames.MOST_MISSES, into.size());

            now = lastMiss + ReelFrames.SURFACE_AGAIN_MS;
            reels.copy(viewer, parent, 150, 50, now);
            assertEquals("a little later the surface is asked again", ReelFrames.MOST_MISSES + 1, into.size());
            into.get(into.size() - 1).eraseColor(Color.YELLOW);
            landing.get(landing.size() - 1).accept(true);
            assertEquals("the reel's own copy is drawn", Color.YELLOW,
                    glass(parent, paths, skipped, reels).getPixel(50, 170));

            int held = heldTheMainThread.get();
            for (int next = 0; next < ReelFrames.MOST_MISSES + 2; next++) {
                now += ReelFrames.COPY_LATER_EVERY_MS;
                reels.copy(viewer, parent, 150, 50, now);
                assertEquals("each recording asks the surface again", ReelFrames.MOST_MISSES + 2 + next, into.size());
                landing.get(landing.size() - 1).accept(true);
            }
            assertEquals("and the main thread is left alone", held, heldTheMainThread.get());

            for (int miss = 0; miss < ReelFrames.MOST_MISSES; miss++) {
                now += ReelFrames.COPY_LATER_EVERY_MS;
                reels.copy(viewer, parent, 150, 50, now);
                landing.get(landing.size() - 1).accept(false);
            }
            int asked = into.size();
            long missedAgain = now;
            now += ReelFrames.COPY_EVERY_MS;
            reels.copy(viewer, parent, 150, 50, now);
            assertEquals("a surface that stops giving copies is read the old way again", held + 1,
                    heldTheMainThread.get());
            now = missedAgain + ReelFrames.SURFACE_AGAIN_MS;
            reels.copy(viewer, parent, 150, 50, now);
            assertEquals("and asked again later", asked + 1, into.size());
            landing.get(landing.size() - 1).accept(false);
            now += ReelFrames.COPY_EVERY_MS;
            reels.copy(viewer, parent, 150, 50, now);
            assertEquals("a retry that misses waits again", asked + 1, into.size());
            assertEquals(held + 2, heldTheMainThread.get());
        } finally {
            ReelFrames.source = originalSource;
            ReelFrames.copier = originalCopier;
        }
    }

    /**
     * #583: copied eight times a second, the blur under the pill stepped behind the reel. A copy from the
     * surface leaves the main thread alone, so each recording asks for the next one, and a paused reel,
     * still showing the frame copied last, isn't copied again either way.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 34)
    public void theReelBehindThePillIsCopiedEachRecordingOnlyWhileItPlays() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout parent = new FrameLayout(context);
        FrameLayout viewer = new FrameLayout(context);
        TextureView video = new TextureView(context);
        viewer.addView(video);
        parent.addView(viewer);
        parent.addView(new View(context));
        parent.layout(0, 0, 100, 200);
        viewer.layout(0, 0, 100, 200);
        video.layout(0, 80, 100, 200);
        Set<View> paths = new HashSet<>();
        Set<View> skipped = new HashSet<>();
        assertTrue(GlassTabBar.leaveOut(viewer, parent, paths, skipped));
        ReelFrames reels = new ReelFrames();

        ReelBlurBars.FrameSource originalSource = ReelFrames.source;
        ReelFrames.Copier originalCopier = ReelFrames.copier;
        java.util.function.ToLongFunction<TextureView> originalFrameAt = ReelFrames.frameAt;
        long[] made = {1L};
        ReelFrames.frameAt = from -> made[0];
        java.util.List<java.util.function.Consumer<Boolean>> landing = new java.util.ArrayList<>();
        ReelFrames.copier = (from, bitmap, done) -> landing.add(done);
        AtomicInteger heldTheMainThread = new AtomicInteger();
        ReelFrames.source = (from, reuse, width, height) -> {
            heldTheMainThread.incrementAndGet();
            return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        };
        try {
            long now = 1000L;
            reels.copy(viewer, parent, 150, 50, now);
            landing.get(0).accept(true);
            assertTrue("the copy keeps up with the glass", ReelFrames.COPY_LATER_EVERY_MS <= GlassTabBar.RECORD_EVERY_MS);

            made[0]++;
            now += GlassTabBar.RECORD_EVERY_MS;
            reels.copy(viewer, parent, 150, 50, now);
            assertEquals("the next recording asks for the reel's next frame", 2, landing.size());
            landing.get(1).accept(true);

            now += GlassTabBar.RECORD_EVERY_MS;
            reels.copy(viewer, parent, 150, 50, now);
            assertEquals("a paused reel shows the frame copied last, so it isn't copied again", 2, landing.size());

            made[0] = 0L;
            reels.copy(viewer, parent, 150, 50, now);
            assertEquals("a video that doesn't say when its frame was made is copied as before", 3, landing.size());
            landing.get(2).accept(false);
            made[0] = 7L;
            now += GlassTabBar.RECORD_EVERY_MS;
            reels.copy(viewer, parent, 150, 50, now);
            assertEquals(4, landing.size());
            landing.get(3).accept(false);
            now += GlassTabBar.RECORD_EVERY_MS;
            reels.copy(viewer, parent, 150, 50, now);
            assertEquals("a copy that came back empty is asked for again on the same frame", 5, landing.size());
            assertEquals(0, heldTheMainThread.get());

            // The copy that holds the main thread: before Android 14, and for a video whose surface gives nothing back.
            ReelFrames.copier = null;
            ReelFrames reelsTheOldWay = new ReelFrames();
            made[0] = 20L;
            reelsTheOldWay.copy(viewer, parent, 150, 50, now);
            assertEquals(1, heldTheMainThread.get());
            now += GlassTabBar.RECORD_EVERY_MS;
            made[0]++;
            reelsTheOldWay.copy(viewer, parent, 150, 50, now);
            assertEquals("read the old way, it's still taken only every so often (#672)", 1, heldTheMainThread.get());
            now += ReelFrames.COPY_EVERY_MS;
            reelsTheOldWay.copy(viewer, parent, 150, 50, now);
            assertEquals(2, heldTheMainThread.get());
            now += ReelFrames.COPY_EVERY_MS;
            reelsTheOldWay.copy(viewer, parent, 150, 50, now);
            assertEquals("and never for a paused reel", 2, heldTheMainThread.get());
        } finally {
            ReelFrames.source = originalSource;
            ReelFrames.copier = originalCopier;
            ReelFrames.frameAt = originalFrameAt;
        }
    }

    private static Bitmap glass(ViewGroup parent, Set<View> paths, Set<View> skipped, ReelFrames reels) {
        Bitmap drawn = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888);
        GlassTabBar.drawUnderBar(new Canvas(drawn), Color.BLACK, parent, 1, 150, 50, paths, skipped, null, reels);
        return drawn;
    }

    /**
     * #672: only a reel behind the pill itself is copied. With Run Reels behind off, Reels stops its viewer
     * above the pill, inside the blur's reach, and copying it there cost a copy eight times a second for a
     * few blurred rows.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void onlyAReelBehindThePillItselfIsCopied() {
        GlassTabBar.animationsOnForTests = false;
        ReelBlurBars.FrameSource original = ReelFrames.source;
        AtomicInteger copies = new AtomicInteger();
        ReelFrames.source = (from, reuse, width, height) -> {
            copies.incrementAndGet();
            return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        };
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, true)) {
            FrameLayout viewer = new FrameLayout(host.activity);
            TextureView video = new TextureView(host.activity);
            viewer.addView(video);
            host.root.addView(viewer, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            GlassTabBar.apply(host.activity);
            host.frame();
            Object pill = host.bar.getBackground();
            assertTrue("no backdrop recorded", (boolean) ReflectionHelpers.getField(pill, "recorded"));
            ReflectionHelpers.callInstanceMethod(pill, "cancelCatchUp");
            float top = ReflectionHelpers.getField(pill, "stripTop");
            float pad = ReflectionHelpers.getField(pill, "stripPad");
            assertTrue("the blur reaches past the pill", pad > 2);
            Set<View> skipped = ReflectionHelpers.getField(pill, "skipped");
            skipped.add(viewer);
            int width = host.root.getWidth();

            int abovePill = (int) Math.floor(top + pad) - 1;
            viewer.layout(0, 0, width, abovePill);
            video.layout(0, 0, width, abovePill);
            ReflectionHelpers.callInstanceMethod(pill, "copyReels", ReflectionHelpers.ClassParameter.from(long.class, 1000L));
            assertEquals("a reel only in the blur's reach isn't copied", 0, copies.get());

            int intoPill = (int) Math.ceil(top + pad) + 10;
            viewer.layout(0, 0, width, intoPill);
            video.layout(0, 0, width, intoPill);
            ReflectionHelpers.callInstanceMethod(pill, "copyReels", ReflectionHelpers.ClassParameter.from(long.class, 2000L));
            assertEquals("one behind the pill is", 1, copies.get());
        } finally {
            ReelFrames.source = original;
        }
    }

    /**
     * #672: on Reels the screen draws for every frame of the video, and the glass records under the bar with
     * those frames. A catch-up a frame had arranged recorded again a few milliseconds after the next frame
     * already had, and asked for a frame of its own: a third more frames than Reels drew, and the phone ran
     * warm. A frame that records drops the catch-up, and one that finds frames still coming waits for them
     * to stop and asks for nothing until then.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aCatchUpWaitsForFramesToStopAndAFrameThatRecordsDropsIt() {
        GlassTabBar.animationsOnForTests = false;
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, true)) {
            Object[] pill = {null};
            AtomicInteger captures = new AtomicInteger();
            View feed = new View(host.activity) {
                @Override public void draw(Canvas canvas) {
                    if (pill[0] != null && (boolean) ReflectionHelpers.getField(pill[0], "drawingBackdrop")) captures.incrementAndGet();
                    super.draw(canvas);
                }
            };
            host.root.addView(feed, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            GlassTabBar.apply(host.activity);
            host.frame();
            ShadowLooper.idleMainLooper(GlassTabBar.RESEARCH_MS * (GlassTabBar.MISS_REDRAWS + 1), java.util.concurrent.TimeUnit.MILLISECONDS);
            pill[0] = host.bar.getBackground();
            assertTrue("no backdrop recorded", (boolean) ReflectionHelpers.getField(pill[0], "recorded"));
            ReflectionHelpers.callInstanceMethod(pill[0], "cancelCatchUp");
            AtomicInteger askedForFrames = new AtomicInteger();
            host.barInvalidated = askedForFrames::incrementAndGet;

            arrangeCatchUp(pill[0]);
            int before = captures.get();
            ShadowLooper.idleMainLooper(GlassTabBar.RECORD_EVERY_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
            ReflectionHelpers.callInstanceMethod(pill[0], "recordIfDue");
            assertEquals("the due frame recorded", before + 1, captures.get());
            assertFalse("and dropped the catch-up", (boolean) ReflectionHelpers.getField(pill[0], "catchUpPending"));
            ShadowLooper.idleMainLooper(GlassTabBar.MAX_STALE_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
            assertEquals("nothing recorded it again", before + 1, captures.get());
            assertEquals("or asked for a frame", 0, askedForFrames.get());

            arrangeCatchUp(pill[0]);
            before = captures.get();
            for (int i = 0; i < 3; i++) {
                ShadowLooper.idleMainLooper(10, java.util.concurrent.TimeUnit.MILLISECONDS);
                ReflectionHelpers.callInstanceMethod(pill[0], "recordIfDue");
            }
            // Past the time the catch-up was arranged for.
            ShadowLooper.idleMainLooper(10, java.util.concurrent.TimeUnit.MILLISECONDS);
            assertEquals("frames still coming, the catch-up recorded nothing", before, captures.get());
            assertEquals("and asked for no frame of its own", 0, askedForFrames.get());
            assertTrue("it waits for them to stop", (boolean) ReflectionHelpers.getField(pill[0], "catchUpPending"));
            ShadowLooper.idleMainLooper(GlassTabBar.RECORD_EVERY_MS + 4, java.util.concurrent.TimeUnit.MILLISECONDS);
            assertEquals("they stopped, and the last one is caught up", before + 1, captures.get());
            assertEquals("with one frame to show it", 1, askedForFrames.get());
        }
    }

    private static final class CountingSurface extends SurfaceView {
        int drawn;

        CountingSurface(Context context) {
            super(context);
        }

        @Override public void draw(Canvas canvas) {
            drawn++;
            super.draw(canvas);
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            drawn++;
            super.dispatchDraw(canvas);
        }
    }

    /**
     * Home videos played out of place under a scroll-hidden bar (reported on 0.0.9, #136's double draw). The
     * bar slid away is still drawn, and the glass recorded before a video started holds the feed as it
     * draws now, video and all. So a SurfaceView that starts under the hidden bar is left out of a new
     * recording in that frame, not once the bar is back, while a frame with nothing new records nothing.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aVideoStartingUnderTheHiddenBarIsLeftOutOfTheGlassAtOnce() {
        GlassTabBar.animationsOnForTests = false;
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, true)) {
            FrameLayout feed = new FrameLayout(host.activity);
            feed.setBackgroundColor(Color.RED);
            host.root.addView(feed, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.save(true);
            GlassTabBar.apply(host.activity);
            host.frame();
            Object pill = host.bar.getBackground();
            assertTrue("no backdrop recorded", (boolean) ReflectionHelpers.getField(pill, "recorded"));
            Set<View> leftOut = ReflectionHelpers.getField(pill, "leftOut");
            assertTrue(leftOut.isEmpty());

            GlassScrollHide hide = ReflectionHelpers.getField(host.glass(), "scrollHide");
            ReflectionHelpers.setField(hide, "hidden", true);
            host.bar.setTranslationY(host.dp(200));
            assertTrue(hide.isOffScreen());
            ReflectionHelpers.callInstanceMethod(pill, "cancelCatchUp");
            ReflectionHelpers.setField(pill, "lastRecorded", 1L);
            host.frame();
            assertEquals("hidden with nothing new under it, the glass recorded", 1L, (long) ReflectionHelpers.getField(pill, "lastRecorded"));
            assertFalse("hidden, the glass arranged a catch-up", (boolean) ReflectionHelpers.getField(pill, "catchUpPending"));

            CountingSurface video = new CountingSurface(host.activity);
            feed.addView(video, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            host.layout();
            host.frame();
            assertTrue("a video under the hidden bar waited for the bar to come back", (long) ReflectionHelpers.getField(pill, "lastRecorded") != 1L);
            assertTrue("the video isn't left out: " + leftOut, leftOut.contains(video) && leftOut.contains(feed));
            assertEquals("the glass drew the video", 0, video.drawn);

            ReflectionHelpers.setField(pill, "lastRecorded", 1L);
            host.frame();
            assertEquals("the same video recorded again", 1L, (long) ReflectionHelpers.getField(pill, "lastRecorded"));
            assertTrue("still hidden", hide.isOffScreen());
        }
    }

    /**
     * #262: a recording that fails costs the blur that recording and no more. The glass tries again
     * shortly, so the blur comes back even on a still screen, rests on the plain tint after too many
     * failures in a row, and records again once the rest is over. Before, the first throw turned the blur
     * off for as long as the bar lived, and the pill sat on the dark tint. #429: a view that throws as the
     * glass draws it, as one Instagram is recycling can while a list scrolls, is only left out, so the
     * pill keeps its blur instead of flashing the tint.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aBlurRecordingThatThrowsIsTriedAgainInsteadOfTurningTheBlurOff() {
        GlassTabBar.animationsOnForTests = false;
        HookStatus.clear();
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, true)) {
            boolean[] recycled = {false};
            boolean[] throwing = {false};
            Object[] pill = {null};
            View feed = new View(host.activity) {
                @Override public void draw(Canvas canvas) {
                    // Only as the glass records it: the window's own draw goes on.
                    if (pill[0] != null && (boolean) ReflectionHelpers.getField(pill[0], "drawingBackdrop")) {
                        if (recycled[0]) throw new IllegalStateException("recycled");
                        if (throwing[0]) throw new OutOfMemoryError("recording");
                    }
                    super.draw(canvas);
                }
            };
            feed.setBackgroundColor(Color.RED);
            host.root.addView(feed, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            GlassTabBar.apply(host.activity);
            host.frame();
            pill[0] = host.bar.getBackground();
            assertTrue("no backdrop recorded", (boolean) ReflectionHelpers.getField(pill[0], "recorded"));
            GlassTabBar.BlurTries tries = ReflectionHelpers.getField(host.glass(), "tries");
            ReflectionHelpers.callInstanceMethod(pill[0], "cancelCatchUp");

            recycled[0] = true;
            ReflectionHelpers.callInstanceMethod(pill[0], "recordBackdrop");
            assertTrue("a view that throws is left out and the blur stays",
                    (boolean) ReflectionHelpers.getField(pill[0], "recorded"));
            assertFalse(tries.resting(SystemClock.uptimeMillis()));
            assertFalse("nothing to try again", (boolean) ReflectionHelpers.getField(pill[0], "catchUpPending"));
            String report = String.join("\n", HookStatus.report());
            assertTrue(report, report.contains("IllegalStateException"));
            recycled[0] = false;

            throwing[0] = true;
            ReflectionHelpers.callInstanceMethod(pill[0], "recordBackdrop");
            assertFalse("a recording cut short isn't shown", (boolean) ReflectionHelpers.getField(pill[0], "recorded"));
            assertFalse("one failure doesn't rest the blur", tries.resting(SystemClock.uptimeMillis()));
            assertTrue("it's tried again shortly", (boolean) ReflectionHelpers.getField(pill[0], "catchUpPending"));
            throwing[0] = false;
            ShadowLooper.idleMainLooper(GlassTabBar.RECORD_EVERY_MS * 2, java.util.concurrent.TimeUnit.MILLISECONDS);
            assertTrue("the blur came back on a still screen", (boolean) ReflectionHelpers.getField(pill[0], "recorded"));
            String missing = HookStatus.missing(app.hushgram.extension.instagram.settings.FamilyNames.GLASS_TAB_BAR).toString();
            assertTrue(missing, missing.contains("'blur' hook (it threw java.lang.OutOfMemoryError)"));

            // A recording that fails every time.
            throwing[0] = true;
            for (int i = 0; i < GlassTabBar.BLUR_TRIES; i++) ReflectionHelpers.callInstanceMethod(pill[0], "recordBackdrop");
            assertTrue("too many in a row, and the blur rests", tries.resting(SystemClock.uptimeMillis()));
            report = String.join("\n", HookStatus.report());
            assertTrue(report, report.contains(GlassTabBar.COUNT_BLUR_RESTED));
            throwing[0] = false;
            host.frame();
            assertFalse("resting, nothing is recorded", (boolean) ReflectionHelpers.getField(pill[0], "recorded"));

            ShadowLooper.idleMainLooper(GlassTabBar.BLUR_REST_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
            assertFalse(tries.resting(SystemClock.uptimeMillis()));
            assertTrue("the rest over, a still screen recovers without another frame",
                    (boolean) ReflectionHelpers.getField(pill[0], "recorded"));
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aPermanentCaptureFailureHasABoundedRecoveryAndAFreshFrameCanTryAgain() {
        GlassTabBar.animationsOnForTests = false;
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, true)) {
            boolean[] throwing = {false};
            Object[] pill = {null};
            AtomicInteger captures = new AtomicInteger();
            View feed = new View(host.activity) {
                @Override public void draw(Canvas canvas) {
                    if (pill[0] != null && (boolean) ReflectionHelpers.getField(pill[0], "drawingBackdrop")) {
                        captures.incrementAndGet();
                        if (throwing[0]) throw new OutOfMemoryError("still failing");
                    }
                    super.draw(canvas);
                }
            };
            host.root.addView(feed, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            GlassTabBar.apply(host.activity);
            host.frame();
            // This small host has no native content/shadow ids. Let their bounded lookup redraws
            // finish before asking whether capture retries can keep an otherwise still screen awake.
            ShadowLooper.idleMainLooper(GlassTabBar.RESEARCH_MS * (GlassTabBar.MISS_REDRAWS + 1), java.util.concurrent.TimeUnit.MILLISECONDS);
            pill[0] = host.bar.getBackground();
            ReflectionHelpers.callInstanceMethod(pill[0], "cancelCatchUp");
            AtomicInteger frames = new AtomicInteger();
            host.bar.getViewTreeObserver().addOnPreDrawListener(() -> {
                frames.incrementAndGet();
                return true;
            });
            throwing[0] = true;
            ReflectionHelpers.setField(pill[0], "recorded", false);
            ReflectionHelpers.callInstanceMethod(pill[0], "recordIfDue");
            ShadowLooper.idleMainLooper(GlassTabBar.BLUR_REST_MS * 3, java.util.concurrent.TimeUnit.MILLISECONDS);
            assertEquals("failed captures never request their own frames", 0, frames.get());
            assertEquals("one frame, two short retries and one retry after resting", GlassTabBar.BLUR_TRIES + 1, captures.get());
            assertFalse("a permanent failure stops waking the main thread", (boolean) ReflectionHelpers.getField(pill[0], "catchUpPending"));
            int stoppedAt = captures.get();
            ShadowLooper.idleMainLooper(GlassTabBar.BLUR_REST_MS * 3, java.util.concurrent.TimeUnit.MILLISECONDS);
            assertEquals("no timer polls forever", stoppedAt, captures.get());

            throwing[0] = false;
            host.frame();
            assertTrue("new screen activity permits recovery", (boolean) ReflectionHelpers.getField(pill[0], "recorded"));
            assertTrue(captures.get() > stoppedAt);
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void successfulVideoCopiesCannotKeepAFailingBackdropRetrying() {
        GlassTabBar.animationsOnForTests = false;
        SurfaceFrames.Copier previousCopier = SurfaceFrames.copier;
        java.util.function.Predicate<SurfaceView> previousSurface = SurfaceFrames.hasSurface;
        boolean[] canCopy = {false};
        AtomicInteger copies = new AtomicInteger();
        SurfaceFrames.hasSurface = view -> canCopy[0];
        SurfaceFrames.copier = (view, into, done) -> {
            copies.incrementAndGet();
            into.eraseColor(Color.YELLOW);
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> done.copied(true), 1);
        };
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, true)) {
            SurfaceView video = new SurfaceView(host.activity);
            host.root.addView(video, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            boolean[] throwing = {false};
            Object[] pill = {null};
            AtomicInteger captures = new AtomicInteger();
            View feed = new View(host.activity) {
                @Override public void draw(Canvas canvas) {
                    if (pill[0] != null && (boolean) ReflectionHelpers.getField(pill[0], "drawingBackdrop")) {
                        captures.incrementAndGet();
                        if (throwing[0]) throw new OutOfMemoryError("still failing beside video");
                    }
                    super.draw(canvas);
                }
            };
            host.root.addView(feed, 1, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            GlassTabBar.apply(host.activity);
            host.frame();
            ShadowLooper.idleMainLooper(GlassTabBar.RESEARCH_MS * (GlassTabBar.MISS_REDRAWS + 1), java.util.concurrent.TimeUnit.MILLISECONDS);
            pill[0] = host.bar.getBackground();
            SurfaceFrames held = ReflectionHelpers.getField(pill[0], "frames");
            assertTrue("the visible video crosses the captured strip", video.isShown() && video.getHeight() > 0);
            ReflectionHelpers.callInstanceMethod(pill[0], "cancelCatchUp");
            AtomicInteger frames = new AtomicInteger();
            host.bar.getViewTreeObserver().addOnPreDrawListener(() -> {
                frames.incrementAndGet();
                return true;
            });
            canCopy[0] = true;
            // The small host normally drives frames by hand. Coalesce invalidations into window
            // frames here, so PixelCopy's actual refresh callback can renew the retry budget.
            boolean[] framePending = {false};
            Runnable drawFrame = () -> {
                framePending[0] = false;
                host.bar.getViewTreeObserver().dispatchOnPreDraw();
            };
            host.barInvalidated = () -> {
                if (!framePending[0]) {
                    framePending[0] = true;
                    host.bar.postDelayed(drawFrame, 16);
                }
            };
            try {
                throwing[0] = true;
                ReflectionHelpers.setField(pill[0], "recorded", false);
                ReflectionHelpers.callInstanceMethod(pill[0], "recordIfDue");
                ShadowLooper.idleMainLooper(GlassTabBar.BLUR_REST_MS * 3, java.util.concurrent.TimeUnit.MILLISECONDS);
                assertEquals("failed captures beside video never request their own frames (captures=" + captures.get()
                        + ", copies=" + copies.get() + ")", 0, frames.get());
                assertEquals("one frame, two short retries and one retry after resting", GlassTabBar.BLUR_TRIES + 1, captures.get());
                assertEquals("a failed capture never starts a video refresh", 0, copies.get());
                assertFalse("video cannot keep the failure timer alive", (boolean) ReflectionHelpers.getField(pill[0], "catchUpPending"));
                int stoppedAt = captures.get();
                ShadowLooper.idleMainLooper(GlassTabBar.BLUR_REST_MS * 3, java.util.concurrent.TimeUnit.MILLISECONDS);
                assertEquals("no capture polls forever", stoppedAt, captures.get());
                assertEquals("no copy polls forever", 0, copies.get());
                assertEquals("no induced frame polls forever", 0, frames.get());

                throwing[0] = false;
                host.frame();
                assertTrue("a real frame recovers the backdrop", (boolean) ReflectionHelpers.getField(pill[0], "recorded"));
                assertNotNull("the recovered backdrop still copies video", held.frameOf(video));
                assertEquals(Color.YELLOW, held.frameOf(video).getPixel(0, 0));
                int copied = copies.get();
                int refreshed = frames.get();
                ShadowLooper.idleMainLooper(SurfaceFrames.COPY_EVERY_MS * 3, java.util.concurrent.TimeUnit.MILLISECONDS);
                host.frame();
                assertTrue("another real frame can refresh the video", copies.get() > copied);
                assertTrue("landed video asks for a frame beyond the real frame", frames.get() > refreshed + 1);
            } finally {
                host.barInvalidated = null;
                host.bar.removeCallbacks(drawFrame);
            }
        } finally {
            SurfaceFrames.copier = previousCopier;
            SurfaceFrames.hasSurface = previousSurface;
        }
    }

    /**
     * #1209: from Android 17 a feed video on a SurfaceView under the floating pill is blurred in its own view, so the
     * glass copies none of its frames and leaves its place clear for the live video, which keeps its HDR. Once the
     * screen stops blurring, its regions come off and the copies of its frames start again (#144). A feed video takes
     * no frosted tint: that's for a reel.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 37, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void onAndroid17AFeedVideoUnderThePillIsBlurredInItsOwnViewAndNotCopied() {
        GlassTabBar.animationsOnForTests = false;
        SurfaceFrames.Copier previousCopier = SurfaceFrames.copier;
        java.util.function.Predicate<SurfaceView> previousSurface = SurfaceFrames.hasSurface;
        java.util.function.Predicate<View> previousBlurs = SurfaceBlur.screenBlurs;
        SurfaceBlur.Watcher previousWatcher = SurfaceBlur.watcher;
        AtomicInteger copies = new AtomicInteger();
        boolean[] screenBlurs = {true};
        SurfaceFrames.hasSurface = view -> true;
        SurfaceFrames.copier = (view, into, done) -> {
            copies.incrementAndGet();
            into.eraseColor(Color.YELLOW);
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> done.copied(true), 1);
        };
        SurfaceBlur.screenBlurs = view -> screenBlurs[0];
        SurfaceBlur.watcher = (view, changed) -> () -> { };
        BlurCheck.setForTests(true);
        HookStatus.clear();
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, true)) {
            SurfaceView video = new SurfaceView(host.activity);
            host.root.addView(video, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            GlassTabBar.apply(host.activity);
            for (int i = 0; i < 3; i++) {
                host.frame();
                host.recordBackground();
            }
            host.frame();
            assertFalse("blurred in its own view", video.getBlurRegions().isEmpty());
            Object pill = host.bar.getBackground();
            assertNull("its place is left clear", ReflectionHelpers.callInstanceMethod(pill, "frameOf",
                    ReflectionHelpers.ClassParameter.from(View.class, video)));
            int copied = copies.get();
            for (int i = 0; i < 3; i++) {
                ShadowLooper.idleMainLooper(SurfaceFrames.COPY_EVERY_MS * 2, java.util.concurrent.TimeUnit.MILLISECONDS);
                host.frame();
                host.recordBackground();
            }
            assertEquals("no frame of it is copied", copied, copies.get());
            String report = String.join("\n", HookStatus.report());
            assertTrue(report, report.contains(GlassTabBar.COUNT_VIDEO_SURFACE_BLURRED + " 1"));
            assertFalse(report, report.contains(GlassTabBar.COUNT_REEL_SURFACE_BLURRED));

            screenBlurs[0] = false;
            for (int i = 0; i < 3; i++) {
                ShadowLooper.idleMainLooper(SurfaceFrames.COPY_EVERY_MS * 2, java.util.concurrent.TimeUnit.MILLISECONDS);
                host.frame();
                host.recordBackground();
            }
            assertTrue("the screen won't blur: the regions come off", video.getBlurRegions().isEmpty());
            assertTrue("and its frames are copied again", copies.get() > copied);
            assertFalse("a feed video takes no frosted tint", (boolean) ReflectionHelpers.getField(pill, "reelUnblurred"));
        } finally {
            SurfaceFrames.copier = previousCopier;
            SurfaceFrames.hasSurface = previousSurface;
            SurfaceBlur.screenBlurs = previousBlurs;
            SurfaceBlur.watcher = previousWatcher;
            BlurCheck.setForTests(null);
            HookStatus.clear();
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 33)
    public void aRestingRecoveryIsCancelledByResetDetachDiscardAndPause() {
        GlassTabBar.animationsOnForTests = false;
        for (int ending = 0; ending < 4; ending++) {
            try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, true)) {
                GlassTabBar.apply(host.activity);
                host.frame();
                Object pill = host.bar.getBackground();
                GlassTabBar.BlurTries tries = ReflectionHelpers.getField(host.glass(), "tries");
                long now = SystemClock.uptimeMillis();
                for (int i = 0; i < GlassTabBar.BLUR_TRIES; i++) tries.failed(now);
                ReflectionHelpers.callInstanceMethod(pill, "cancelCatchUp");
                ReflectionHelpers.setField(pill, "recorded", false);
                ReflectionHelpers.callInstanceMethod(pill, "retrySoon");
                assertTrue("resting recovery was scheduled", (boolean) ReflectionHelpers.getField(pill, "catchUpPending"));

                if (ending == 0) GlassTabBar.resetForTests();
                else if (ending == 1) host.root.removeView(host.bar);
                else if (ending == 2) ReflectionHelpers.callInstanceMethod(pill, "discard");
                else PauseForTests.pause(HushgramPause.Reason.SWITCH);

                if (ending != 3) assertFalse("the pending task was removed", (boolean) ReflectionHelpers.getField(pill, "catchUpPending"));
                ShadowLooper.idleMainLooper(GlassTabBar.BLUR_REST_MS * 2, java.util.concurrent.TimeUnit.MILLISECONDS);
                assertFalse("nothing stays queued", (boolean) ReflectionHelpers.getField(pill, "catchUpPending"));
                assertFalse("the cancelled task never captures", (boolean) ReflectionHelpers.getField(pill, "recorded"));
            } finally {
                PauseForTests.resume();
            }
        }
    }

    /**
     * Each Reels viewer under a floating pill gets the margin asked for (the navigation bar's room, #221):
     * the Reels tab's in the swipe pager and one opened over another tab. A margin Instagram set stays,
     * the bar's own branch is never touched, a new margin moves them with it, and 0 gives the room back.
     */
    @Test
    public void reelsViewersUnderAFloatingBarGetTheMarginAskedForAndInstagramsStays() {
        Context context = RuntimeEnvironment.getApplication();
        int reels = 0x7f0b0010;
        FrameLayout holder = new FrameLayout(context);
        FrameLayout pager = new FrameLayout(context);
        FrameLayout page = new FrameLayout(context);
        View tab = withMargin(new FrameLayout(context), 0);
        tab.setId(reels);
        page.addView(tab);
        pager.addView(page);
        View overHome = withMargin(new FrameLayout(context), 0);
        overHome.setId(reels);
        pager.addView(overHome);
        View instagrams = withMargin(new View(context), 40);
        instagrams.setId(reels);
        pager.addView(instagrams);
        FrameLayout bar = new FrameLayout(context);
        View insideBar = withMargin(new View(context), 0);
        insideBar.setId(reels);
        bar.addView(insideBar);
        holder.addView(pager);
        holder.addView(bar);
        Map<View, Integer> given = new HashMap<>();

        assertEquals(2, GlassTabBar.reelsAboveTheBar(holder, bar, reels, 126, given));
        assertEquals("the Reels tab", 126, margin(tab));
        assertEquals("a reel opened over Home", 126, margin(overHome));
        assertEquals("Instagram's own margin", 40, margin(instagrams));
        assertEquals("the bar's own branch", 0, margin(insideBar));
        assertEquals("settled, nothing changes", 0, GlassTabBar.reelsAboveTheBar(holder, bar, reels, 126, given));

        assertEquals(2, GlassTabBar.reelsAboveTheBar(holder, bar, reels, 150, given));
        assertEquals("a taller pill", 150, margin(tab));
        assertEquals(2, GlassTabBar.reelsAboveTheBar(holder, bar, reels, 0, given));
        assertEquals("a hidden bar", 0, margin(tab));
        assertEquals(40, margin(instagrams));
        assertTrue(given.isEmpty());
        assertEquals("no id, nothing found", 0, GlassTabBar.reelsAboveTheBar(holder, bar, 0, 126, given));
    }

    /**
     * #512: on the classic bar the Reels viewer is one of the content's own screens. A pill with no lift
     * and no navigation bar room gives it a slot as tall as Instagram's bar, and the walk that runs the
     * screens behind the pill took that slot for Instagram's margin and zeroed it every frame, so the
     * reel jumped. The slot stays, and a plain screen at Instagram's height still runs behind.
     */
    @Test
    public void aReelsSlotAsTallAsInstagramsBarIsNotTakenForInstagramsMargin() {
        Context context = RuntimeEnvironment.getApplication();
        int reels = 0x7f0b0010;
        FrameLayout holder = new FrameLayout(context);
        FrameLayout content = new FrameLayout(context);
        View viewer = withMargin(new FrameLayout(context), 0);
        viewer.setId(reels);
        content.addView(viewer);
        View home = withMargin(new FrameLayout(context), 126);
        content.addView(home);
        FrameLayout bar = new FrameLayout(context);
        holder.addView(content);
        holder.addView(bar);
        Map<View, Integer> given = new HashMap<>();

        assertEquals(1, GlassTabBar.reelsAboveTheBar(holder, bar, reels, 126, given));
        assertEquals(1, GlassTabBar.screensAboveTheBar(content, 0, 126, 0, given));
        assertEquals("the Reels slot", 126, margin(viewer));
        assertEquals("a plain screen", 0, margin(home));
        assertEquals("settled, nothing to give back", 0, GlassTabBar.reelsAboveTheBar(holder, bar, reels, 126, given));

        assertEquals(1, GlassTabBar.reelsAboveTheBar(holder, bar, reels, 0, given));
        withMargin(viewer, 126);
        assertEquals("a margin the pill no longer holds is Instagram's", 1,
                GlassTabBar.screensAboveTheBar(content, 0, 126, 0, given));
        assertEquals(0, margin(viewer));
    }

    /**
     * #347: a reel opened from a feed post has Instagram hide the bar with Home selected, and the
     * pill's slot kept under that viewer was a blank band. The slot stays while the bar shows, and with
     * the Reels tab selected, where Instagram hides the bar for a paused reel (#221).
     */
    @Test
    public void reelsKeepTheSlotWhileTheBarShowsOrReelsIsTheTab() {
        Context context = RuntimeEnvironment.getApplication();
        int reelsTab = 0x7f0b0c68;
        FrameLayout bar = new FrameLayout(context);
        View home = new View(context);
        home.setId(0x7f0b17ff);
        View reels = new View(context);
        reels.setId(reelsTab);
        bar.addView(home);
        bar.addView(reels);
        home.setSelected(true);

        assertTrue("the bar shows over Home", GlassTabBar.reelsKeepTheSlot(bar, reelsTab));
        bar.setTranslationY(200f);
        assertTrue("the bar slid away still holds its slot (#170)", GlassTabBar.reelsKeepTheSlot(bar, reelsTab));
        bar.setVisibility(View.GONE);
        assertFalse("a feed post's reel with the bar hidden", GlassTabBar.reelsKeepTheSlot(bar, reelsTab));
        bar.setVisibility(View.INVISIBLE);
        assertFalse(GlassTabBar.reelsKeepTheSlot(bar, reelsTab));

        home.setSelected(false);
        reels.setSelected(true);
        bar.setVisibility(View.GONE);
        assertTrue("a paused reel in the Reels tab", GlassTabBar.reelsKeepTheSlot(bar, reelsTab));
        assertFalse("no Reels tab id", GlassTabBar.reelsKeepTheSlot(bar, 0));
        reels.setVisibility(View.INVISIBLE);
        assertTrue("a Reels tab tucked out of the bar", GlassTabBar.reelsKeepTheSlot(bar, reelsTab));
        reels.setSelected(false);
        assertFalse(GlassTabBar.reelsKeepTheSlot(bar, reelsTab));
    }

    /**
     * #1063, #1210: a reel or video opened from a Home post plays in the Reels viewer Instagram puts on Home, and
     * the floating pill now stays there ({@link app.hushgram.extension.instagram.reels.HomeReelPill}). With Home
     * selected and the bar showing, that viewer gets the Reels tab's layout: with Run Reels behind the tab bar on
     * it fills the screen behind the pill and only its caption, buttons and seek bar clear the slot; off, it stops
     * at the slot. Before, the bar went away and the viewer ran to the bottom with nothing over it.
     */
    @Test
    public void aHomePostsReelUnderTheKeptPillIsLaidOutAsOnTheReelsTab() {
        Context context = RuntimeEnvironment.getApplication();
        int reelsTab = 0x7f0b0c68;
        int viewerId = 0x7f0b0010;
        FrameLayout holder = new FrameLayout(context);
        FrameLayout content = new FrameLayout(context);
        View viewer = withMargin(new FrameLayout(context), 0);
        viewer.setId(viewerId);
        content.addView(viewer);
        FrameLayout bar = new FrameLayout(context);
        View home = new View(context);
        home.setId(0x7f0b17ff);
        View reels = new View(context);
        reels.setId(reelsTab);
        bar.addView(home);
        bar.addView(reels);
        home.setSelected(true);
        holder.addView(content);
        holder.addView(bar);
        Map<View, Integer> given = new HashMap<>();
        int slot = 126;
        int nav = 63;
        int gap = 21;

        boolean keep = GlassTabBar.reelsKeepTheSlot(bar, reelsTab);
        assertTrue("the kept pill holds its slot over Home", keep);
        assertEquals("behind the pill the viewer keeps no margin", 0, GlassTabBar.reelsViewerMargin(keep, true, slot));
        GlassTabBar.reelsAboveTheBar(holder, bar, viewerId, GlassTabBar.reelsViewerMargin(keep, true, slot), given);
        assertEquals("the reel fills the screen behind the pill", 0, margin(viewer));
        assertEquals("its controls clear the pill", slot + gap, GlassTabBar.reelsBandLift(keep, true, slot, nav, gap));

        assertEquals(1, GlassTabBar.reelsAboveTheBar(holder, bar, viewerId, GlassTabBar.reelsViewerMargin(keep, false, slot), given));
        assertEquals("with the switch off the viewer stops at the slot, as on the Reels tab", slot, margin(viewer));
        assertEquals(gap, GlassTabBar.reelsBandLift(keep, false, slot, nav, gap));

        bar.setVisibility(View.GONE);
        boolean hidden = GlassTabBar.reelsKeepTheSlot(bar, reelsTab);
        assertFalse("with the bar gone, as before, no slot is kept", hidden);
        assertEquals("and the controls only clear the navigation bar", nav, GlassTabBar.reelsBandLift(hidden, true, slot, nav, gap));
    }

    /**
     * #372: with the switch on, the viewer fills the screen behind the pill and its caption, buttons and
     * seek bar are raised by the slot; off, today's layout. A slot not kept (bar hidden) has the viewer
     * run to the window's bottom, so only the navigation bar's height is cleared (#450). Over a kept slot
     * the seek bar also keeps a gap above the pill, either way (#187).
     */
    @Test
    public void reelsBehindThePillRaiseTheControlsInsteadOfStoppingTheViewer() {
        assertFalse("off by default", Settings.GLASS_TAB_BAR_REELS_BEHIND.defaultValue);
        assertEquals(126, GlassTabBar.reelsViewerMargin(true, false, 126));
        assertEquals("only the gap over a viewer that stops at the slot", 8, GlassTabBar.reelsBandLift(true, false, 126, 48, 8));
        assertEquals(0, GlassTabBar.reelsViewerMargin(true, true, 126));
        assertEquals("the slot and the gap behind the pill", 134, GlassTabBar.reelsBandLift(true, true, 126, 48, 8));
        assertEquals("no slot kept, only the navigation bar cleared", 48, GlassTabBar.reelsBandLift(false, true, 126, 48, 8));
        assertEquals(48, GlassTabBar.reelsBandLift(false, false, 126, 48, 8));
        assertEquals("Instagram pads for the navigation bar itself", 0, GlassTabBar.reelsBandLift(false, false, 126, 0, 8));
        assertEquals(0, GlassTabBar.reelsViewerMargin(false, true, 126));
        assertEquals(0, GlassTabBar.reelsViewerMargin(false, false, 126));
        assertEquals(8, GlassTabBar.reelsBandLift(true, true, -5, 48, 8));
        assertEquals(0, GlassTabBar.reelsBandLift(false, true, 126, -5, 8));
        assertEquals(126, GlassTabBar.reelsBandLift(true, true, 126, 48, -3));
        assertTrue("a gap you can see", GlassTabBar.REELS_GAP_DP >= 6);
    }

    /**
     * #736: with Hide the tab bar on Reels the reel runs behind the pill, and once the pill slides away the
     * caption, buttons and seek bar follow it down to just over the navigation bar, so no empty strip of
     * video is left where the pill was. Mid slide they sit in step with it, and back in place they are
     * raised by the slot again.
     */
    @Test
    public void reelsControlsFollowThePillDownWhenItSlidesAway() {
        assertEquals("the pill in place", 134, GlassTabBar.reelsBandLift(true, true, 126, 48, 8, 0f));
        assertEquals("the pill all the way off: only the navigation bar", 48,
                GlassTabBar.reelsBandLift(true, true, 126, 48, 8, 1f));
        assertEquals("half way", 91, GlassTabBar.reelsBandLift(true, true, 126, 48, 8, 0.5f));
        assertEquals("never past all the way", 48, GlassTabBar.reelsBandLift(true, true, 126, 48, 8, 3f));
        assertEquals("Instagram pads for the navigation bar itself", 0,
                GlassTabBar.reelsBandLift(true, true, 126, 0, 8, 1f));
        assertEquals("a viewer that stops at the slot keeps its gap", 8,
                GlassTabBar.reelsBandLift(true, false, 126, 48, 8, 1f));
        assertEquals("no slot kept, the same as before", 48, GlassTabBar.reelsBandLift(false, true, 126, 48, 8, 1f));
        assertEquals(134, GlassTabBar.reelsBandLift(true, true, 126, 48, 8, Float.NaN));
        assertEquals(134, GlassTabBar.reelsBandLift(true, true, 126, 48, 8, -1f));
    }

    /**
     * #843: Run Reels behind the tab bar keeps a reel shorter than its viewer centred on the whole screen, auto-hide
     * or not, so a whole reel on a tall phone isn't lifted a slot's height clear of the pill. Only a Reels auto-hide
     * on its own lifts it to where the slot would put it (#450).
     */
    @Test
    public void runReelsBehindTheTabBarLeavesAShortReelCentred() {
        assertFalse("the switch", GlassTabBar.reelsMediaLifted(true, GlassReelsHide.NEVER));
        assertFalse("the switch with no hide saved", GlassTabBar.reelsMediaLifted(true, null));
        assertFalse("the switch and an auto-hide", GlassTabBar.reelsMediaLifted(true, GlassReelsHide.THREE_SECONDS));
        assertTrue("an auto-hide alone", GlassTabBar.reelsMediaLifted(false, GlassReelsHide.THREE_SECONDS));
        assertTrue(GlassTabBar.reelsMediaLifted(false, GlassReelsHide.EIGHT_SECONDS));
        assertFalse("neither", GlassTabBar.reelsMediaLifted(false, GlassReelsHide.NEVER));
        assertFalse(GlassTabBar.reelsMediaLifted(false, null));
    }

    /**
     * #450: a 1920 pixel reel centred in a 2260 pixel viewer that runs behind a 250 pixel slot sat 125
     * pixels lower than in the 2010 pixel viewer stopped at the slot. A 250 margin puts it back. A reel
     * with only 100 pixels to spare rises by those and no further, a reel filling the viewer or laid
     * from the top stays, and a viewer stopped at the slot, or with no slot kept, gets no margin.
     */
    @Test
    public void aReelBehindThePillSitsWhereTheSlotWouldPutIt() {
        int centre = Gravity.CENTER;
        assertEquals("half the slot, which lifts a centred view by all of it", 125, GlassTabBar.reelsMediaMargin(true, true, 250, 2260, 1920, centre));
        assertEquals("only as far as the reel's top room", 50, GlassTabBar.reelsMediaMargin(true, true, 250, 2260, 2160, centre));
        assertEquals("a reel that fills the viewer", 0, GlassTabBar.reelsMediaMargin(true, true, 250, 2260, 2260, centre));
        assertEquals("a reel taller than the viewer", 0, GlassTabBar.reelsMediaMargin(true, true, 250, 2260, 2400, centre));
        assertEquals("laid from the top", 0, GlassTabBar.reelsMediaMargin(true, true, 250, 2260, 1920, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        assertEquals(125, GlassTabBar.reelsMediaMargin(true, true, 250, 2260, 1920, Gravity.CENTER_VERTICAL));
        assertEquals("a viewer stopped at the slot", 0, GlassTabBar.reelsMediaMargin(true, false, 250, 2010, 1920, centre));
        assertEquals("no slot kept", 0, GlassTabBar.reelsMediaMargin(false, true, 250, 2260, 1920, centre));
        assertEquals(0, GlassTabBar.reelsMediaMargin(true, true, 0, 2260, 1920, centre));
        assertEquals(0, GlassTabBar.reelsMediaMargin(true, true, 250, 0, 1920, centre));
        assertEquals(0, GlassTabBar.reelsMediaMargin(true, true, 250, 2260, 0, centre));
    }

    /**
     * #450: in a 2260 pixel viewer behind a 250 pixel slot, a 1920 pixel reel's video and cover move up to
     * 45 from the top, where a viewer stopped at the slot puts them, and the play button centred over them
     * stays. With the reel no longer behind the pill they go back to 170, and the margin they had is theirs again.
     */
    @Test
    public void aReelBehindThePillMovesItsVideoAndCoverOnly() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout viewer = new FrameLayout(context);
        FrameLayout item = new FrameLayout(context);
        viewer.addView(item, new FrameLayout.LayoutParams(1080, ViewGroup.LayoutParams.MATCH_PARENT));
        ImageView cover = new ImageView(context);
        item.addView(cover, new FrameLayout.LayoutParams(1080, 1920, Gravity.CENTER));
        View video = new com.instagram.ui.simplevideolayout.SimpleVideoLayout(context);
        item.addView(video, new FrameLayout.LayoutParams(1080, 1920, Gravity.CENTER));
        ImageView play = new ImageView(context);
        item.addView(play, new FrameLayout.LayoutParams(120, 120, Gravity.CENTER));
        View inside = new com.instagram.ui.simplevideolayout.SimpleVideoLayout(context);
        ((ViewGroup) video).addView(inside);
        layOutReel(viewer);

        java.util.List<View> media = new java.util.ArrayList<>();
        GlassTabBar.reelMedia(viewer, media, 0);
        assertEquals("the video and its cover, not the play button or inside the video",
                java.util.Arrays.asList(video, cover), media);

        Map<ViewGroup.LayoutParams, Integer> given = new java.util.WeakHashMap<>();
        for (View view : media) assertTrue(GlassTabBar.placeReelMedia(view, true, true, 250, given));
        layOutReel(viewer);
        assertEquals(45, video.getTop());
        assertEquals(45, cover.getTop());
        assertEquals("the play button stays", (2260 - 120) / 2, play.getTop());
        assertFalse("nothing to change the next look", GlassTabBar.placeReelMedia(video, true, true, 250, given));

        for (View view : media) assertTrue(GlassTabBar.placeReelMedia(view, true, false, 250, given));
        layOutReel(viewer);
        assertEquals(170, video.getTop());
        assertEquals(0, ((FrameLayout.LayoutParams) video.getLayoutParams()).bottomMargin);
        assertTrue(given.isEmpty());

        ((FrameLayout.LayoutParams) cover.getLayoutParams()).bottomMargin = 10;
        assertTrue(GlassTabBar.placeReelMedia(cover, true, true, 250, given));
        assertEquals("Instagram's own margin kept under ours", 135, ((FrameLayout.LayoutParams) cover.getLayoutParams()).bottomMargin);
        assertTrue(GlassTabBar.placeReelMedia(cover, false, true, 250, given));
        assertEquals(10, ((FrameLayout.LayoutParams) cover.getLayoutParams()).bottomMargin);
    }

    /**
     * #763: Instagram 456's reel binder gives a reel's video and its cover one layout params object. Placing
     * both behind a 250 pixel slot gives that object half the slot once, so the reel sits at 45 as a viewer
     * stopped at the slot has it, not a whole slot up at the viewer's top, and it stays there look after look
     * and goes back to 170 when the reel no longer runs behind.
     */
    @Test
    public void aVideoAndCoverSharingParamsMoveUpOnce() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout viewer = new FrameLayout(context);
        FrameLayout item = new FrameLayout(context);
        viewer.addView(item, new FrameLayout.LayoutParams(1080, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams shared = new FrameLayout.LayoutParams(1080, 1920, Gravity.CENTER);
        ImageView cover = new ImageView(context);
        item.addView(cover, shared);
        View video = new com.instagram.ui.simplevideolayout.SimpleVideoLayout(context);
        item.addView(video, shared);
        layOutReel(viewer);

        java.util.List<View> media = new java.util.ArrayList<>();
        GlassTabBar.reelMedia(viewer, media, 0);
        assertEquals(2, media.size());

        Map<ViewGroup.LayoutParams, Integer> given = new java.util.WeakHashMap<>();
        for (int look = 0; look < 3; look++) {
            for (View view : media) GlassTabBar.placeReelMedia(view, true, true, 250, given);
            layOutReel(viewer);
            assertEquals("half the slot, given once", 125, shared.bottomMargin);
            assertEquals(45, video.getTop());
            assertEquals(45, cover.getTop());
        }

        for (View view : media) GlassTabBar.placeReelMedia(view, true, false, 250, given);
        layOutReel(viewer);
        assertEquals(0, shared.bottomMargin);
        assertEquals(170, video.getTop());
        assertTrue(given.isEmpty());
    }

    /**
     * #764: unfolding a foldable has Instagram move the bar's own tabs into its side rail. The liquid look's
     * shift, fade and tuck come off each tab that left, so the rail shows them in line, and a tab still in
     * the bar keeps what the look gave it. A change Instagram made after the move is its own and stays.
     */
    @Test
    public void tabsMovedIntoTheRailLoseTheLiquidLook() {
        Context context = RuntimeEnvironment.getApplication();
        LinearLayout bar = new LinearLayout(context);
        LinearLayout rail = new LinearLayout(context);
        rail.setOrientation(LinearLayout.VERTICAL);
        View search = new FrameLayout(context);
        View home = new FrameLayout(context);
        View reels = new FrameLayout(context);
        View profile = new FrameLayout(context);
        View direct = new FrameLayout(context);
        for (View tab : new View[] {search, home, reels, profile, direct}) bar.addView(tab);

        Map<View, Float> shifted = new java.util.WeakHashMap<>();
        Map<View, Float> faded = new java.util.WeakHashMap<>();
        Map<View, Boolean> tucked = new java.util.WeakHashMap<>();
        search.setTranslationX(612f);
        shifted.put(search, 612f);
        home.setTranslationX(-40f);
        shifted.put(home, -40f);
        home.setAlpha(0.4f);
        faded.put(home, 0.4f);
        reels.setTranslationX(25f);
        shifted.put(reels, 25f);
        profile.setVisibility(View.INVISIBLE);
        tucked.put(profile, Boolean.TRUE);
        direct.setTranslationX(-18f);
        shifted.put(direct, -18f);

        assertEquals("every tab still in the bar", 0, GlassTabBar.tabsThatLeft(bar, shifted, faded, tucked));
        assertEquals(612f, search.getTranslationX(), 0f);
        assertEquals(View.INVISIBLE, profile.getVisibility());

        for (View tab : new View[] {search, home, profile, direct}) {
            bar.removeView(tab);
            rail.addView(tab);
        }
        direct.setTranslationX(7f);

        assertEquals(4, GlassTabBar.tabsThatLeft(bar, shifted, faded, tucked));
        assertEquals(0f, search.getTranslationX(), 0f);
        assertEquals(0f, home.getTranslationX(), 0f);
        assertEquals(1f, home.getAlpha(), 0f);
        assertEquals(View.VISIBLE, profile.getVisibility());
        assertEquals("Instagram's own shift", 7f, direct.getTranslationX(), 0f);
        assertEquals("the tab left in the bar", 25f, reels.getTranslationX(), 0f);
        assertEquals(java.util.Collections.singleton(reels), shifted.keySet());
        assertTrue(faded.isEmpty());
        assertTrue(tucked.isEmpty());
        assertEquals(0, GlassTabBar.tabsThatLeft(bar, shifted, faded, tucked));
    }

    private static void layOutReel(View view) {
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2260, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 1080, 2260);
    }

    /**
     * #450: a reel opened from a feed post on a 1600 pixel window with a 48 pixel navigation bar. Run down
     * to the window's foot, as with Instagram answered 0 or Full screen Reels hiding the bar, it reaches all
     * 48 into the bar; stopped above the bar, as where Instagram pads for it, not at all; part way, only
     * that part. Nothing past the bar's own height, and nothing without a bar.
     */
    @Test
    public void aReelOverTheNavigationBarClearsOnlyThePartInsideIt() {
        assertEquals("runs to the foot", 48, GlassTabBar.intoTheNavigationBar(1600, 1600, 48));
        assertEquals("stops above the bar", 0, GlassTabBar.intoTheNavigationBar(1552, 1600, 48));
        assertEquals("well above it", 0, GlassTabBar.intoTheNavigationBar(1400, 1600, 48));
        assertEquals("part way in", 20, GlassTabBar.intoTheNavigationBar(1572, 1600, 48));
        assertEquals("past the foot counts the bar only", 48, GlassTabBar.intoTheNavigationBar(1700, 1600, 48));
        assertEquals("no bar", 0, GlassTabBar.intoTheNavigationBar(1600, 1600, 0));
        assertEquals("no window yet", 0, GlassTabBar.intoTheNavigationBar(1600, 0, 48));
        assertEquals(48, GlassTabBar.reelsBandLift(false, false, 126, GlassTabBar.intoTheNavigationBar(1600, 1600, 48), 8));
        assertEquals(0, GlassTabBar.reelsBandLift(false, false, 126, GlassTabBar.intoTheNavigationBar(1552, 1600, 48), 8));
    }

    /**
     * #450: with the pill away, a reel's seek bar on a gesture navigation phone (a 48 pixel bar under a 64
     * pixel gesture area, as the API 36 emulator reports) goes up past the whole gesture area, so the seek
     * bar's room finds it clear and adds no lift of its own. Lifted 48, the room put 16 on top; a drag made
     * the pill and the room each take the other's for Instagram's, and the bar was left over the caption.
     * The taller of the two counts, and a phone reporting neither falls back to the bar it's taken to have.
     */
    @Test
    public void aReelWithThePillAwayClearsTheGestureAreaSoTheRoomAddsNothing() {
        int lift = GlassTabBar.intoTheSeekBarsStrip(1600, 1600, 48, 64, 63);
        assertEquals("past the gesture area", 64, lift);
        int room = ReflectionHelpers.callStaticMethod(ReelSeekRoom.class, "liftFor",
                ReflectionHelpers.ClassParameter.from(int.class, 1600 - lift),
                ReflectionHelpers.ClassParameter.from(int.class, 1600),
                ReflectionHelpers.ClassParameter.from(int.class, ReelSeekRoom.strip(48, 64, 63)));
        assertEquals("the room has nothing to add", 0, room);
        int navOnly = GlassTabBar.intoTheNavigationBar(1600, 1600, 48);
        int under = ReflectionHelpers.callStaticMethod(ReelSeekRoom.class, "liftFor",
                ReflectionHelpers.ClassParameter.from(int.class, 1600 - navOnly),
                ReflectionHelpers.ClassParameter.from(int.class, 1600),
                ReflectionHelpers.ClassParameter.from(int.class, ReelSeekRoom.strip(48, 64, 63)));
        assertEquals("past the bar alone the room still lifted", 16, under);

        assertEquals("a taller bar counts", 126, GlassTabBar.intoTheSeekBarsStrip(1600, 1600, 126, 0, 63));
        assertEquals("nothing reported", 63, GlassTabBar.intoTheSeekBarsStrip(1600, 1600, 0, 0, 63));
        assertEquals("stopped above the strip", 0, GlassTabBar.intoTheSeekBarsStrip(1536, 1600, 48, 64, 63));
        assertEquals("part way in", 30, GlassTabBar.intoTheSeekBarsStrip(1566, 1600, 48, 64, 63));
        assertEquals("no window yet", 0, GlassTabBar.intoTheSeekBarsStrip(1600, 0, 48, 64, 63));
    }

    /**
     * #903: Seek bar right above the gesture line takes the pill's lift and the seek bar's room down to the
     * navigation bar alone, together, so neither adds to the other's.
     */
    @Test
    public void onTheGestureLineThePillAndTheRoomStopAtTheNavigationBar() {
        Settings.REEL_SEEK_ON_GESTURE_LINE.save(true);
        try {
            int lift = GlassTabBar.intoTheSeekBarsStrip(1600, 1600, 48, 64, 63);
            assertEquals("past the bar alone", 48, lift);
            int room = ReflectionHelpers.callStaticMethod(ReelSeekRoom.class, "liftFor",
                    ReflectionHelpers.ClassParameter.from(int.class, 1600 - lift),
                    ReflectionHelpers.ClassParameter.from(int.class, 1600),
                    ReflectionHelpers.ClassParameter.from(int.class, ReelSeekRoom.strip(48, 64, 63)));
            assertEquals("the room has nothing to add", 0, room);
            assertEquals("a phone reporting no bar keeps the gesture area", 64,
                    GlassTabBar.intoTheSeekBarsStrip(1600, 1600, 0, 64, 63));
        } finally {
            Settings.REEL_SEEK_ON_GESTURE_LINE.resetToDefault();
        }
        assertEquals("off again", 64, GlassTabBar.intoTheSeekBarsStrip(1600, 1600, 48, 64, 63));
    }

    /**
     * #956: Gap above the gesture line raises the pill's lift and the seek bar's room together by as many dp,
     * and only with Seek bar right above the gesture line on and a navigation bar reported.
     */
    @Test
    public void theGapAboveTheGestureLineRaisesThePillAndTheRoomTogether() {
        int gap = Math.round(8 * android.content.res.Resources.getSystem().getDisplayMetrics().density);
        Settings.REEL_SEEK_GESTURE_GAP.save(8);
        try {
            assertEquals("the switch off leaves the gap out", 64, GlassTabBar.intoTheSeekBarsStrip(1600, 1600, 48, 64, 63));
            Settings.REEL_SEEK_ON_GESTURE_LINE.save(true);
            int lift = GlassTabBar.intoTheSeekBarsStrip(1600, 1600, 48, 64, 63);
            assertEquals("the bar and the gap", 48 + gap, lift);
            int room = ReflectionHelpers.callStaticMethod(ReelSeekRoom.class, "liftFor",
                    ReflectionHelpers.ClassParameter.from(int.class, 1600 - lift),
                    ReflectionHelpers.ClassParameter.from(int.class, 1600),
                    ReflectionHelpers.ClassParameter.from(int.class, ReelSeekRoom.strip(48, 64, 63)));
            assertEquals("the room has nothing to add", 0, room);
            assertEquals("a phone reporting no bar keeps the gesture area alone", 64,
                    GlassTabBar.intoTheSeekBarsStrip(1600, 1600, 0, 64, 63));
        } finally {
            Settings.REEL_SEEK_ON_GESTURE_LINE.resetToDefault();
            Settings.REEL_SEEK_GESTURE_GAP.resetToDefault();
        }
    }

    /**
     * #466, #467: with a Reels auto-hide the reel runs behind the pill, so it keeps one size as the pill
     * slides instead of growing into its slot, and leaves no black band while it's away (#335).
     */
    @Test
    public void aReelsAutoHideRunsTheReelBehindThePill() {
        assertFalse(GlassTabBar.reelsRunBehind(false, GlassReelsHide.NEVER));
        assertFalse(GlassTabBar.reelsRunBehind(false, null));
        assertTrue(GlassTabBar.reelsRunBehind(true, GlassReelsHide.NEVER));
        for (GlassReelsHide hide : GlassReelsHide.values()) {
            if (hide != GlassReelsHide.NEVER) assertTrue(hide.name(), GlassTabBar.reelsRunBehind(false, hide));
        }
        assertEquals("never hidden by default", GlassReelsHide.NEVER, Settings.GLASS_TAB_BAR_REELS_HIDE.defaultValue);
    }

    /**
     * #221: what's raised clear of a floating pill is the child of a reel's layer of controls that holds
     * the caption or the seek bar, as in Instagram 451's Reels, never the layer or the reel, so the video,
     * stickers and play button stay where they are. The footer under the viewer (#260) is found apart
     * from them, and nothing inside a hidden view is.
     */
    @Test
    public void aReelsCaptionAndSeekBarRiseByTheirOwnBandOfTheControls() {
        Context context = RuntimeEnvironment.getApplication();
        int media = 0x7f0b0020, info = 0x7f0b0021, scrubber = 0x7f0b0022, footers = 0x7f0b0023;
        FrameLayout viewer = new FrameLayout(context);
        LinearLayout column = new LinearLayout(context);
        viewer.addView(column);
        FrameLayout page = new FrameLayout(context);
        column.addView(page);
        View video = new View(context);
        video.setId(media);
        page.addView(video);
        FrameLayout layer = new FrameLayout(context);
        page.addView(layer);
        FrameLayout infoBand = new FrameLayout(context);
        layer.addView(infoBand);
        FrameLayout infoHost = new FrameLayout(context);
        infoBand.addView(infoHost);
        View caption = new View(context);
        caption.setId(info);
        infoHost.addView(caption);
        FrameLayout scrubBand = new FrameLayout(context);
        layer.addView(scrubBand);
        View seekBar = new View(context);
        seekBar.setId(scrubber);
        scrubBand.addView(seekBar);
        View sticker = new View(context);
        layer.addView(sticker);
        LinearLayout footer = new LinearLayout(context);
        footer.setId(footers);
        column.addView(footer);
        View insideFooter = new View(context);
        insideFooter.setId(scrubber);
        footer.addView(insideFooter);

        java.util.List<View> anchors = new java.util.ArrayList<>(), found = new java.util.ArrayList<>();
        GlassTabBar.reelAnchors(viewer, info, scrubber, footers, anchors, found, 0);
        assertEquals(java.util.Arrays.asList(caption, seekBar), anchors);
        assertEquals("not looked inside", java.util.Collections.singletonList(footer), found);
        assertSame("the caption's band", infoBand, GlassTabBar.reelBand(caption, media, viewer));
        assertSame("the seek bar's", scrubBand, GlassTabBar.reelBand(seekBar, media, viewer));
        assertSame("a band right in the layer is itself", sticker, GlassTabBar.reelBand(sticker, media, viewer));
        assertNull("no video id", GlassTabBar.reelBand(caption, 0, viewer));
        assertNull("no video short of where it stops", GlassTabBar.reelBand(caption, media, layer));

        infoBand.setVisibility(View.GONE);
        anchors.clear();
        found.clear();
        GlassTabBar.reelAnchors(viewer, info, scrubber, footers, anchors, found, 0);
        assertEquals("a hidden caption isn't raised", java.util.Collections.singletonList(seekBar), anchors);
    }

    /**
     * #1065: the band found for a reel's caption is remembered by that caption. The band holds the caption, so a weak
     * map with the band as a strong value never let go of either, and every reel swiped past stayed in memory, its
     * page and video with it, for as long as the floating pill lived. Forty reels swiped through one viewer leave
     * none of the old pages held.
     */
    @Test
    public void reelsSwipedPastUnderAFloatingPillAreLetGo() throws Exception {
        int rootId = 0x7f0b0030, mediaId = 0x7f0b0031, infoId = 0x7f0b0032;
        GlassTabBar.resetForTests();
        GlassTabBar.idForTests(GlassTabBar.REELS_ROOT, rootId);
        GlassTabBar.idForTests(GlassTabBar.REEL_MEDIA, mediaId);
        GlassTabBar.idForTests(GlassTabBar.REEL_INFO, infoId);
        GlassTabBar.idForTests(GlassTabBar.SCRUBBER, 0);
        GlassTabBar.idForTests(GlassTabBar.REEL_FOOTERS, 0);
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            FrameLayout viewer = new FrameLayout(host.activity);
            viewer.setId(rootId);
            host.root.addView(viewer, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            FrameLayout column = new FrameLayout(host.activity);
            viewer.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            GlassTabBar.apply(host.activity);
            java.util.List<java.lang.ref.WeakReference<View>> swiped = new java.util.ArrayList<>();
            int reels = 40;
            for (int i = 0; i < reels; i++) {
                swiped.add(swipeToANewReel(column, mediaId, infoId));
                host.frame();
                if (i == 0) {
                    assertEquals("the caption's band was found", 1, bandsRemembered(host));
                }
            }
            swiped.remove(swiped.size() - 1);
            int held = swiped.size();
            for (int round = 0; round < 10 && held > 0; round++) {
                System.gc();
                Thread.sleep(20);
                held = 0;
                for (java.lang.ref.WeakReference<View> page : swiped) {
                    if (page.get() != null) held++;
                }
            }
            assertEquals("reels swiped past and still held, of " + swiped.size(), 0, held);
            assertTrue("bands remembered", bandsRemembered(host) <= 1);
        } finally {
            GlassTabBar.idForTests(GlassTabBar.REELS_ROOT, null);
            GlassTabBar.idForTests(GlassTabBar.REEL_MEDIA, null);
            GlassTabBar.idForTests(GlassTabBar.REEL_INFO, null);
            GlassTabBar.idForTests(GlassTabBar.SCRUBBER, null);
            GlassTabBar.idForTests(GlassTabBar.REEL_FOOTERS, null);
        }
    }

    /**
     * #1063: a footer laid over a reel that runs behind the bar, such as the comment box under a reel opened
     * from a Home post, sat on the bar's slot and the pill drew over it. It's raised clear of the slot, and the
     * caption goes on above it with the gap. A reel kept above the slot leaves the footer where it lies, and
     * letting go puts it back.
     */
    @Test
    public void aFooterOverAReelBehindTheBarIsRaisedClearOfIt() {
        int mediaId = 0x7f0b0050, infoId = 0x7f0b0051, footersId = 0x7f0b0052;
        GlassTabBar.idForTests(GlassTabBar.REEL_MEDIA, mediaId);
        GlassTabBar.idForTests(GlassTabBar.REEL_INFO, infoId);
        GlassTabBar.idForTests(GlassTabBar.SCRUBBER, 0);
        GlassTabBar.idForTests(GlassTabBar.REEL_FOOTERS, footersId);
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        try {
            Activity activity = controller.get();
            int full = ViewGroup.LayoutParams.MATCH_PARENT;
            FrameLayout viewer = new FrameLayout(activity);
            LinearLayout column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            viewer.addView(column, new FrameLayout.LayoutParams(full, full));
            FrameLayout reel = new FrameLayout(activity);
            column.addView(reel, new LinearLayout.LayoutParams(full, 0, 1f));
            swipeToANewReel(reel, mediaId, infoId);
            FrameLayout footer = new FrameLayout(activity);
            footer.setId(footersId);
            column.addView(footer, new LinearLayout.LayoutParams(full, 158));
            activity.setContentView(viewer);
            ShadowLooper.idleMainLooper();
            View band = (View) ((View) viewer.findViewById(infoId).getParent()).getParent();
            ReelLift lift = new ReelLift();
            java.util.List<View> viewers = java.util.Collections.singletonList(viewer);

            lift.raise(activity, viewers, true, true, view -> 200, 20, 0f);
            assertEquals("laid over the reel", -158, ((ViewGroup.MarginLayoutParams) footer.getLayoutParams()).topMargin);
            assertEquals("the footer clears the slot", -200f, footer.getTranslationY(), 0f);
            assertEquals("the caption goes on above it", 158 + 200 + 20, raisedBy(band));

            lift.raise(activity, viewers, true, false, view -> 200, 20, 0f);
            assertEquals("a reel kept above the slot", 0f, footer.getTranslationY(), 0f);
            assertEquals(158 + 20, raisedBy(band));

            lift.raise(activity, viewers, true, true, view -> 200, 20, 0f);
            lift.release();
            assertEquals("put back", 0f, footer.getTranslationY(), 0f);
            assertEquals(0, ((ViewGroup.MarginLayoutParams) footer.getLayoutParams()).topMargin);
        } finally {
            controller.pause().stop().destroy();
            GlassTabBar.idForTests(GlassTabBar.REEL_MEDIA, null);
            GlassTabBar.idForTests(GlassTabBar.REEL_INFO, null);
            GlassTabBar.idForTests(GlassTabBar.SCRUBBER, null);
            GlassTabBar.idForTests(GlassTabBar.REEL_FOOTERS, null);
        }
    }

    /**
     * #1063: a page of the Reels pager that isn't a reel, such as Suggested for you's accounts card, has no caption
     * band, so with the reel run behind the bar its title and buttons sat on the page's foot under the pill. Its
     * content is raised clear of the slot with the gap, as a reel's caption is, while the reel's own page and a
     * background the card paints stay. A reel kept above the slot leaves the card as it lies, and letting go puts
     * it back.
     */
    @Test
    public void aReelsPageThatIsNotAReelIsRaisedClearOfThePill() {
        int mediaId = 0x7f0b0050, infoId = 0x7f0b0051, pagerId = 0x7f0b0053;
        GlassTabBar.idForTests(GlassTabBar.REEL_MEDIA, mediaId);
        GlassTabBar.idForTests(GlassTabBar.REEL_INFO, infoId);
        GlassTabBar.idForTests(GlassTabBar.SCRUBBER, 0);
        GlassTabBar.idForTests(GlassTabBar.REEL_FOOTERS, 0);
        GlassTabBar.idForTests(GlassTabBar.REELS_PAGER, pagerId);
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        try {
            Activity activity = controller.get();
            int full = ViewGroup.LayoutParams.MATCH_PARENT;
            FrameLayout viewer = new FrameLayout(activity);
            FrameLayout pager = new FrameLayout(activity);
            pager.setId(pagerId);
            viewer.addView(pager, new FrameLayout.LayoutParams(full, full));
            // The pager's list, mid-swipe: a reel above, the card coming up under it.
            LinearLayout pages = new LinearLayout(activity);
            pages.setOrientation(LinearLayout.VERTICAL);
            pager.addView(pages, new FrameLayout.LayoutParams(full, full));
            FrameLayout reel = new FrameLayout(activity);
            pages.addView(reel, new LinearLayout.LayoutParams(full, 0, 1f));
            swipeToANewReel(reel, mediaId, infoId);
            FrameLayout card = new FrameLayout(activity);
            pages.addView(card, new LinearLayout.LayoutParams(full, 0, 1f));
            View background = new View(activity);
            card.addView(background, new FrameLayout.LayoutParams(full, full));
            FrameLayout content = new FrameLayout(activity);
            card.addView(content, new FrameLayout.LayoutParams(full, full));
            View title = new View(activity);
            content.addView(title, new FrameLayout.LayoutParams(full, 100, Gravity.BOTTOM));
            // A reel's page Instagram hasn't filled yet holds nothing to tell it from a card.
            FrameLayout unfilledPage = new FrameLayout(activity);
            pages.addView(unfilledPage, new LinearLayout.LayoutParams(full, 0, 1f));
            FrameLayout unfilled = new FrameLayout(activity);
            unfilledPage.addView(unfilled, new FrameLayout.LayoutParams(full, full));
            activity.setContentView(viewer);
            ShadowLooper.idleMainLooper();
            View band = (View) ((View) viewer.findViewById(infoId).getParent()).getParent();
            View reelPage = reel.getChildAt(0);
            ReelLift lift = new ReelLift();
            java.util.List<View> viewers = java.util.Collections.singletonList(viewer);

            lift.raise(activity, viewers, true, true, view -> 200, 20, 0f);
            assertEquals("the card clears the slot with the gap", 200 + 20, raisedBy(content));
            assertEquals("the reel's caption as before", 200 + 20, raisedBy(band));
            assertEquals("the reel's page stays", 0, raisedBy(reelPage));
            assertEquals("the card's background stays", 0, raisedBy(background));
            assertEquals("an unfilled page stays", 0, raisedBy(unfilled));

            lift.raise(activity, viewers, true, false, view -> 200, 20, 0f);
            assertEquals("a reel kept above the slot", 0, raisedBy(content));

            lift.raise(activity, viewers, true, true, view -> 200, 20, 0f);
            lift.release();
            assertEquals("put back", 0, raisedBy(content));
        } finally {
            controller.pause().stop().destroy();
            GlassTabBar.idForTests(GlassTabBar.REEL_MEDIA, null);
            GlassTabBar.idForTests(GlassTabBar.REEL_INFO, null);
            GlassTabBar.idForTests(GlassTabBar.SCRUBBER, null);
            GlassTabBar.idForTests(GlassTabBar.REEL_FOOTERS, null);
            GlassTabBar.idForTests(GlassTabBar.REELS_PAGER, null);
        }
    }

    private static int bandsRemembered(GlassHost host) {
        Object lift = ReflectionHelpers.getField(host.glass(), "reelLift");
        return ((Map<?, ?>) ReflectionHelpers.getField(lift, "bands")).size();
    }

    /**
     * Swaps the reel in [column] for a new one, the way Instagram's pager drops a page it swiped past: a video, and a
     * layer over it holding the caption's band. Only a weak reference to the new page comes back.
     */
    private static java.lang.ref.WeakReference<View> swipeToANewReel(FrameLayout column, int mediaId, int infoId) {
        Context context = column.getContext();
        column.removeAllViews();
        FrameLayout page = new FrameLayout(context);
        View video = new View(context);
        video.setId(mediaId);
        page.addView(video, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout layer = new FrameLayout(context);
        page.addView(layer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout band = new FrameLayout(context);
        layer.addView(band, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 200, Gravity.BOTTOM));
        FrameLayout host = new FrameLayout(context);
        band.addView(host, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 120, Gravity.BOTTOM));
        View caption = new View(context);
        caption.setId(infoId);
        host.addView(caption, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 80));
        column.addView(page, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return new java.lang.ref.WeakReference<>(page);
    }

    /**
     * #221: a reel's band is raised by scrolling its content, as far as the highest child it shows has room
     * above it. A hidden or empty child doesn't count, and a band showing nothing has no room.
     */
    @Test
    public void aBandScrollsAsFarAsItsHighestShownChildHasRoom() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout band = new FrameLayout(context);
        assertEquals("nothing in it", 0, GlassTabBar.roomAbove(band));
        View buttons = new View(context), caption = new View(context), hidden = new View(context), empty = new View(context);
        band.addView(buttons);
        band.addView(caption);
        band.addView(hidden);
        band.addView(empty);
        buttons.layout(900, 954, 1080, 1700);
        caption.layout(0, 1807, 900, 2000);
        hidden.layout(0, 100, 1080, 200);
        hidden.setVisibility(View.GONE);
        empty.layout(0, 50, 1080, 50);
        assertEquals("the buttons are highest", 954, GlassTabBar.roomAbove(band));
        buttons.setVisibility(View.INVISIBLE);
        assertEquals(1807, GlassTabBar.roomAbove(band));
    }

    /**
     * #450: coming back from picture in picture, Litho's animation ended by putting the seek bar's holder where
     * its layout says, which counts the row's translation, so the holder sat that much lower, on the pill. A
     * view whose translation, with those between it and the band, cancels the band's is put back at 0. A slide
     * still under way, a band that isn't raised and a view past the depth are left alone.
     */
    @Test
    public void aViewLithoPutBackUnderARaisedBandGoesUpWithIt() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout band = new FrameLayout(context);
        FrameLayout holder = new FrameLayout(context);
        View bar = new View(context), sliding = new View(context);
        band.addView(holder);
        band.addView(sliding);
        holder.addView(bar);
        holder.setTranslationY(32f);
        sliding.setTranslationY(25.5f);
        assertEquals("the band isn't raised", 0, GlassTabBar.keepUnderTheLift(band, 3));
        assertEquals(32f, holder.getTranslationY(), 0f);

        band.setTranslationY(-32f);
        assertEquals("only the holder was put back", 1, GlassTabBar.keepUnderTheLift(band, 3));
        assertEquals(0f, holder.getTranslationY(), 0f);
        assertEquals("a slide under way stays", 25.5f, sliding.getTranslationY(), 0f);
        assertEquals("nothing left to put back", 0, GlassTabBar.keepUnderTheLift(band, 3));

        bar.setTranslationY(32f);
        assertEquals("past the depth", 0, GlassTabBar.keepUnderTheLift(band, 1));
        assertEquals("a level down", 1, GlassTabBar.keepUnderTheLift(band, 3));
        assertEquals(0f, bar.getTranslationY(), 0f);

        holder.setTranslationY(12f);
        bar.setTranslationY(20f);
        assertEquals("the two together cancel the band", 1, GlassTabBar.keepUnderTheLift(band, 3));
        assertEquals("the holder's own stays", 12f, holder.getTranslationY(), 0f);
        assertEquals(0f, bar.getTranslationY(), 0f);
        assertEquals("a view isn't a band", 0, GlassTabBar.keepUnderTheLift(sliding, 3));
    }

    /**
     * #704: the seek bar's room lifts a reel's seek bar row out of the navigation bar, and the pill raises the
     * same row. When the room got there first, the pill took its lift for Instagram's and left the row there,
     * with the seek bar behind the pill. The room's lift, and the caption scroll that goes with it, are the
     * pill's to take over now. A translation or a scroll anyone else gave stays theirs.
     */
    @Test
    public void theSeekBarRoomsLiftIsThePillsToTakeOver() {
        Context context = RuntimeEnvironment.getApplication();
        int info = 0x7f0b0633;
        FrameLayout layer = new FrameLayout(context);
        FrameLayout caption = new FrameLayout(context);
        View name = new View(context);
        name.setId(info);
        caption.addView(name);
        FrameLayout row = new FrameLayout(context);
        layer.addView(caption);
        layer.addView(row);
        caption.layout(0, 0, 1080, 2316);
        name.layout(0, 1500, 1080, 1800);
        assertFalse("nothing on it", GlassTabBar.othersTranslation(row, null));
        assertFalse(GlassTabBar.othersScroll(caption, null));

        ReflectionHelpers.callStaticMethod(ReelSeekRoom.class, "due",
                ReflectionHelpers.ClassParameter.from(View.class, row), ReflectionHelpers.ClassParameter.from(long.class, 10_000L));
        ReflectionHelpers.callStaticMethod(ReelSeekRoom.class, "keep",
                ReflectionHelpers.ClassParameter.from(View.class, row), ReflectionHelpers.ClassParameter.from(boolean.class, true),
                ReflectionHelpers.ClassParameter.from(int.class, 2316), ReflectionHelpers.ClassParameter.from(int.class, 2316),
                ReflectionHelpers.ClassParameter.from(int.class, 48));
        ReflectionHelpers.callStaticMethod(ReelSeekRoom.class, "along",
                ReflectionHelpers.ClassParameter.from(View.class, row), ReflectionHelpers.ClassParameter.from(int.class, info));
        float mark = ReflectionHelpers.getStaticField(ReelSeekRoom.class, "MARK");
        assertEquals("the room lifted the row", mark - 48f, row.getTranslationY(), 0f);
        assertEquals("and scrolled the caption", 48, caption.getScrollY());
        assertFalse("the room's lift is the pill's to take", GlassTabBar.othersTranslation(row, null));
        assertFalse("and so is the caption's scroll", GlassTabBar.othersScroll(caption, null));
        assertTrue("moved since the pill raised it", GlassTabBar.othersTranslation(row, -134f));

        View other = new View(context);
        other.setTranslationY(-48f);
        other.scrollTo(0, 48);
        assertTrue("Instagram's", GlassTabBar.othersTranslation(other, null));
        assertTrue(GlassTabBar.othersScroll(other, null));
        assertFalse("the pill's own", GlassTabBar.othersTranslation(other, -48f));
        assertFalse(GlassTabBar.othersScroll(other, 48));
    }

    /**
     * Instagram's touch strip for a reel's seek bar is placed by how far the reel stops above the screens'
     * bottom. Measured with its own margin back on for a frame and the pill's counted too (back from
     * HushGram's settings on the S22), it sat a bar's height too high, over the reel's More button, and
     * took its taps. It goes back so it runs a seek bar's height past the seek bar's bottom edge, or the
     * viewer's with no seek bar showing, where Instagram keeps it over its own bar (#526). A strip hung
     * from the top, or a reel off the screen, is left alone.
     */
    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void theSeekBarsTouchStripStaysOnTheReelAboveThePill() {
        final int BELOW = 28;
        final int NO_FLOOR = Integer.MAX_VALUE;
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        try {
            Activity activity = controller.get();
            FrameLayout root = new FrameLayout(activity);
            View strip = new View(activity);
            FrameLayout.LayoutParams stripParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 112, Gravity.BOTTOM);
            stripParams.bottomMargin = 287;
            root.addView(strip, stripParams);
            FrameLayout viewer = new FrameLayout(activity);
            FrameLayout.LayoutParams viewerParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            viewerParams.bottomMargin = 180;
            root.addView(viewer, viewerParams);
            int scrubberId = 0x7f0b0011;
            View seekBar = new View(activity);
            seekBar.setId(scrubberId);
            FrameLayout.LayoutParams seekParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 28, Gravity.BOTTOM);
            viewer.addView(seekBar, seekParams);
            FrameLayout nextTab = new FrameLayout(activity);
            nextTab.setTranslationX(10000);
            View nextSeekBar = new View(activity);
            nextSeekBar.setId(scrubberId);
            nextTab.addView(nextSeekBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 28, Gravity.TOP));
            root.addView(nextTab, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            activity.setContentView(root);
            java.util.List<View> viewers = java.util.Arrays.asList(nextTab, viewer);
            Rect scratch = new Rect();
            layOut(root);

            assertTrue("a bar's height too high", GlassTabBar.stripOnTheReel(strip, viewers, scrubberId, BELOW, NO_FLOOR, scratch));
            layOut(root);
            assertEquals("on the seek bar of the reel on screen, running on past it as over Instagram's own bar",
                    bottomOnScreen(seekBar) + BELOW, bottomOnScreen(strip));
            assertEquals(180 - BELOW, stripParams.bottomMargin);
            assertFalse("settled, nothing moves", GlassTabBar.stripOnTheReel(strip, viewers, scrubberId, BELOW, NO_FLOOR, scratch));

            stripParams.bottomMargin = 107;
            strip.setLayoutParams(stripParams);
            assertFalse("not laid out again yet", GlassTabBar.stripOnTheReel(strip, viewers, scrubberId, BELOW, NO_FLOOR, scratch));
            layOut(root);
            assertTrue("measured before the reel was kept above the pill", GlassTabBar.stripOnTheReel(strip, viewers, scrubberId, BELOW, NO_FLOOR, scratch));
            assertEquals(180 - BELOW, stripParams.bottomMargin);

            seekParams.bottomMargin = 300;
            seekBar.setLayoutParams(seekParams);
            layOut(root);
            assertTrue("a seek bar higher up", GlassTabBar.stripOnTheReel(strip, viewers, scrubberId, BELOW, NO_FLOOR, scratch));
            layOut(root);
            assertEquals(bottomOnScreen(seekBar) + BELOW, bottomOnScreen(strip));

            seekBar.setVisibility(View.GONE);
            layOut(root);
            assertTrue("no seek bar showing", GlassTabBar.stripOnTheReel(strip, viewers, scrubberId, BELOW, NO_FLOOR, scratch));
            layOut(root);
            assertEquals("past the viewer's bottom edge", bottomOnScreen(viewer) + BELOW, bottomOnScreen(strip));

            stripParams.gravity = Gravity.TOP;
            stripParams.topMargin = 40;
            strip.setLayoutParams(stripParams);
            layOut(root);
            assertFalse("hung from the top", GlassTabBar.stripOnTheReel(strip, viewers, scrubberId, BELOW, NO_FLOOR, scratch));
            stripParams.gravity = Gravity.BOTTOM;
            stripParams.bottomMargin = 287;
            strip.setLayoutParams(stripParams);
            viewer.setTranslationX(-10000);
            layOut(root);
            assertFalse("no reel on the screen", GlassTabBar.stripOnTheReel(strip, viewers, scrubberId, BELOW, NO_FLOOR, scratch));
            assertEquals(287, stripParams.bottomMargin);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /**
     * Past the top of the strip at the window's foot a drag is the system's, so Instagram's touch strip stops
     * there, short of its usual run past the seek bar, and on the bar's own edge when the bar reaches it (#633).
     */
    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void theSeekBarsTouchStripStopsWhereTheSystemsStripStarts() {
        final int BELOW = 28;
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        try {
            Activity activity = controller.get();
            FrameLayout root = new FrameLayout(activity);
            View strip = new View(activity);
            FrameLayout.LayoutParams stripParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 112, Gravity.BOTTOM);
            stripParams.bottomMargin = 287;
            root.addView(strip, stripParams);
            FrameLayout viewer = new FrameLayout(activity);
            root.addView(viewer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            int scrubberId = 0x7f0b0011;
            View seekBar = new View(activity);
            seekBar.setId(scrubberId);
            FrameLayout.LayoutParams seekParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 28, Gravity.BOTTOM);
            seekParams.bottomMargin = 100;
            viewer.addView(seekBar, seekParams);
            activity.setContentView(root);
            java.util.List<View> viewers = java.util.Collections.singletonList(viewer);
            Rect scratch = new Rect();
            layOut(root);
            int barBottom = bottomOnScreen(seekBar);

            assertTrue(GlassTabBar.stripOnTheReel(strip, viewers, scrubberId, BELOW, barBottom + 10, scratch));
            layOut(root);
            assertEquals("short of its run, at the system's strip", barBottom + 10, bottomOnScreen(strip));

            assertTrue(GlassTabBar.stripOnTheReel(strip, viewers, scrubberId, BELOW, barBottom - 40, scratch));
            layOut(root);
            assertEquals("a bar already in it keeps the strip on its own edge", barBottom, bottomOnScreen(strip));

            assertTrue(GlassTabBar.stripOnTheReel(strip, viewers, scrubberId, BELOW, barBottom + 500, scratch));
            layOut(root);
            assertEquals("well clear, the usual run", barBottom + BELOW, bottomOnScreen(strip));
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /**
     * #526: the seek bar's touch strip runs over the pill's top edge, and a sideways drag that starts
     * there seeks the reel. It used to start a slide across the tabs instead. Below the strip, or with no
     * strip showing, the pill is the pill.
     */
    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aDragOnTheSeekBarsStripIsNeverATabSlide() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        try {
            Activity activity = controller.get();
            FrameLayout root = new FrameLayout(activity);
            View bar = new View(activity);
            root.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 177, Gravity.BOTTOM));
            View strip = new View(activity);
            FrameLayout.LayoutParams stripParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 112, Gravity.BOTTOM);
            stripParams.bottomMargin = 177 - 28;
            root.addView(strip, stripParams);
            activity.setContentView(root);
            layOut(root);

            assertTrue("the pill's top edge, under the strip", GlassTabBar.onTheStrip(strip, bar, 300, 10));
            assertTrue(GlassTabBar.onTheStrip(strip, bar, 0, 27));
            assertFalse("past the strip's bottom edge", GlassTabBar.onTheStrip(strip, bar, 300, 28));
            assertFalse("the tabs' row", GlassTabBar.onTheStrip(strip, bar, 300, 90));
            assertFalse("on the strip but above the bar, where the reel's buttons are", GlassTabBar.onTheStrip(strip, bar, 300, -40));
            assertFalse("no strip found", GlassTabBar.onTheStrip(null, bar, 300, 10));
            strip.setVisibility(View.GONE);
            layOut(root);
            assertFalse("a strip that doesn't show", GlassTabBar.onTheStrip(strip, bar, 300, 10));
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /**
     * A press on the pill where Instagram drew something over the bar is that thing's: the Reels share sheet's
     * Send button sits right over the seek bar's strip, and the strip took it (#526). The reel and the strip
     * under the bar never count, and neither does an overlay over it that takes no presses.
     */
    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aPressOnSomethingOverTheBarIsNeverTheBars() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        try {
            Activity activity = controller.get();
            FrameLayout root = new FrameLayout(activity);
            View reel = new View(activity);
            reel.setClickable(true);
            root.addView(reel, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            View strip = new View(activity);
            FrameLayout.LayoutParams stripParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 112, Gravity.BOTTOM);
            stripParams.bottomMargin = 177 - 28;
            root.addView(strip, stripParams);
            FrameLayout tabs = new FrameLayout(activity);
            View bar = new View(activity);
            tabs.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 177, Gravity.BOTTOM));
            root.addView(tabs, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            View overlay = new View(activity);
            root.addView(overlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            FrameLayout sheet = new FrameLayout(activity);
            View send = new View(activity);
            send.setClickable(true);
            // Over the bar's top 40 px, the strip's 28 among them.
            FrameLayout.LayoutParams sendParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 60, Gravity.BOTTOM);
            sendParams.bottomMargin = 177 - 40;
            sheet.addView(send, sendParams);
            root.addView(sheet, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 600, Gravity.BOTTOM));
            activity.setContentView(root);
            layOut(root);

            assertTrue("the Send button, over the pill and the strip", GlassTabBar.coveredAt(bar, 300, 10));
            assertFalse("the sheet's own blank part takes no press", GlassTabBar.coveredAt(bar, 300, 100));
            send.setOnLongClickListener(v -> true);
            send.setClickable(false);
            assertTrue("a long-press target counts too", GlassTabBar.coveredAt(bar, 300, 10));

            sheet.setVisibility(View.GONE);
            layOut(root);
            assertFalse("with the sheet gone the bar has it, the reel and strip under it aside", GlassTabBar.coveredAt(bar, 300, 10));

            sheet.setVisibility(View.VISIBLE);
            root.removeView(sheet);
            root.addView(sheet, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 600, Gravity.BOTTOM));
            layOut(root);
            assertFalse("a sheet drawn under the bar doesn't cover it", GlassTabBar.coveredAt(bar, 300, 10));
            sheet.setElevation(40f);
            assertTrue("one raised over it does", GlassTabBar.coveredAt(bar, 300, 10));

            assertFalse("a bar that isn't in a window is never covered", GlassTabBar.coveredAt(new View(activity), 300, 10));
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /**
     * D#838, D#966: Messages' selection bar (More, Reply and Delete) sat at the bottom of the screen, behind a
     * floating pill that drew over it and took its taps, so it looked frozen. It stops above the pill now, a tap
     * on Delete is Delete's, and it goes back down when the pill doesn't show. A margin Instagram gives it stays
     * under the room, and a docked bar, which Instagram's screens stop above, leaves it alone.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void messagesSelectionBarStopsAboveTheFloatingPillAndTakesItsOwnTaps() {
        GlassTabBar.resetForTests();
        HookStatus.clear();
        int footerId = 0x7f0b0131;
        GlassTabBar.idForTests("direct_inbox_multi_select_footer", footerId);
        try {
            for (boolean floating : new boolean[] {true, false}) {
                try (GlassHost host = new GlassHost(Color.BLACK, floating, GlassHeight.STANDARD, false, false)) {
                    GlassTabBar.apply(host.activity);
                    assertEquals(floating, GlassTabBar.wearsFloatingGlass(host.bar));
                    int full = ViewGroup.LayoutParams.MATCH_PARENT;
                    // Messages under the bar: the list of chats over the selection bar, which holds Delete.
                    LinearLayout inbox = new LinearLayout(host.activity);
                    inbox.setOrientation(LinearLayout.VERTICAL);
                    inbox.addView(new View(host.activity), new LinearLayout.LayoutParams(full, 0, 1f));
                    FrameLayout footer = new FrameLayout(host.activity);
                    footer.setId(footerId);
                    AtomicInteger deletes = new AtomicInteger();
                    View delete = new View(host.activity);
                    delete.setOnClickListener(view -> deletes.incrementAndGet());
                    footer.addView(delete, new FrameLayout.LayoutParams(host.dp(60), full, Gravity.END));
                    inbox.addView(footer, new LinearLayout.LayoutParams(full, host.dp(24)));
                    host.root.addView(inbox, 0, new FrameLayout.LayoutParams(full, full));
                    for (int i = 0; i < 4; i++) host.frame();

                    if (!floating) {
                        assertEquals("a docked bar leaves it where Instagram put it", 0, margin(footer));
                        continue;
                    }
                    int pillTop = laidOutTopOnScreen(host.bar);
                    assertTrue("the selection bar ends above the pill: " + bottomOnScreen(footer) + " > " + pillTop,
                            bottomOnScreen(footer) <= pillTop);
                    assertTrue("and right above it", bottomOnScreen(footer) >= pillTop - 1);
                    int clicks = host.clicks.get();
                    tap(host.root, delete);
                    assertEquals("a tap on Delete is Delete's", 1, deletes.get());
                    assertEquals("not a tab's", clicks, host.clicks.get());

                    host.bar.setVisibility(View.GONE);
                    host.frame();
                    host.frame();
                    assertEquals("no pill, no room kept", 0, margin(footer));

                    host.bar.setVisibility(View.VISIBLE);
                    ViewGroup.MarginLayoutParams own = (ViewGroup.MarginLayoutParams) footer.getLayoutParams();
                    own.bottomMargin = host.dp(5);
                    footer.setLayoutParams(own);
                    for (int i = 0; i < 4; i++) host.frame();
                    assertTrue("Instagram's own margin stays under the room", margin(footer) > host.dp(5));
                    assertTrue(bottomOnScreen(footer) <= laidOutTopOnScreen(host.bar));
                    host.bar.setVisibility(View.GONE);
                    host.frame();
                    host.frame();
                    assertEquals("and is all that's left once the pill goes", host.dp(5), margin(footer));
                    String report = String.join("\n", HookStatus.report());
                    assertTrue(report, report.contains("Selection bar kept above the pill"));
                }
            }
        } finally {
            GlassTabBar.idForTests("direct_inbox_multi_select_footer", null);
        }
    }

    /**
     * D#966: lists in Messages and Activity ran on behind a floating pill with nothing under their last row, so
     * the last chat stayed behind it. A list behind the pill gets room at its bottom for the pill and what's under
     * it, the navigation bar included, and draws into that room, so the last row scrolls clear of the pill while
     * the rows above still pass behind the glass. Its own padding and clipping come back once the pill goes. A
     * short sideways row isn't padded, and a docked bar's lists are left alone.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aListBehindTheFloatingPillGetsRoomForItsLastRow() {
        GlassTabBar.resetForTests();
        HookStatus.clear();
        for (boolean floating : new boolean[] {true, false}) {
            try (GlassHost host = new GlassHost(Color.BLACK, floating, GlassHeight.STANDARD, false, false)) {
                GlassTabBar.apply(host.activity);
                assertEquals(floating, GlassTabBar.wearsFloatingGlass(host.bar));
                int full = ViewGroup.LayoutParams.MATCH_PARENT;
                FrameLayout screen = new FrameLayout(host.activity);
                RecyclerView list = new RecyclerView(host.activity);
                list.setPadding(0, 0, 0, host.dp(8));
                screen.addView(list, new FrameLayout.LayoutParams(full, full));
                RecyclerView tray = new RecyclerView(host.activity);
                screen.addView(tray, new FrameLayout.LayoutParams(full, host.dp(30), Gravity.BOTTOM));
                host.root.addView(screen, 0, new FrameLayout.LayoutParams(full, full));
                // Lists are looked for every half a second, and the first look came before the screen's layout.
                for (int i = 0; i < 7; i++) host.frame();

                if (!floating) {
                    assertEquals("a docked bar's lists keep their padding", host.dp(8), list.getPaddingBottom());
                    assertTrue(list.getClipToPadding());
                    continue;
                }
                int behind = bottomOnScreen(list) - laidOutTopOnScreen(host.bar);
                assertTrue("the list runs behind the pill: " + behind, behind > 0);
                assertEquals("its own padding and the pill's room", host.dp(8) + behind, list.getPaddingBottom());
                assertEquals("the bar's height, the navigation bar's room in it", host.bar.getHeight(), behind);
                assertFalse("the rows still pass behind the glass", list.getClipToPadding());
                assertEquals("a short sideways row is left alone", 0, tray.getPaddingBottom());

                list.setPadding(0, 0, 0, host.dp(12));
                host.frame();
                host.frame();
                assertEquals("padding Instagram sets is its own, and the room goes on top", host.dp(12) + behind,
                        list.getPaddingBottom());

                host.bar.setVisibility(View.GONE);
                host.frame();
                host.frame();
                assertEquals("no pill, Instagram's padding back", host.dp(12), list.getPaddingBottom());
                assertTrue("and its clipping", list.getClipToPadding());
                String report = String.join("\n", HookStatus.report());
                assertTrue(report, report.contains("List given room under the pill"));
            }
        }
    }

    /**
     * #1057: a list holding a row taller than what the pill's room left of it, as Home's feed does with a tall reel,
     * was taken for a pager once padded and put back, then padded again on the next look, twice a second, with a
     * layout each time. It keeps its room now, judged on its height without the room given. Home's feed itself is
     * left as it is, since it never ends and needs no room for a last row. The [TAB BAR] report
     * names each list given room and how often, and says the feed was left alone.
     */
    @Test
    @Config(sdk = 29, qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    public void aListWithATallRowKeepsItsRoomAndHomesFeedIsLeftAlone() {
        GlassTabBar.resetForTests();
        HookStatus.clear();
        try (GlassHost host = new GlassHost(Color.BLACK, true, GlassHeight.STANDARD, false, false)) {
            GlassTabBar.apply(host.activity);
            int full = ViewGroup.LayoutParams.MATCH_PARENT;
            FrameLayout screen = new FrameLayout(host.activity);
            RecyclerView list = new RecyclerView(host.activity);
            // Shorter than the list, taller than what the pill's room leaves of it.
            View tall = new View(host.activity);
            list.addView(tall, new FrameLayout.LayoutParams(full, host.dp(70)));
            screen.addView(list, new FrameLayout.LayoutParams(full, full));
            host.root.addView(screen, 0, new FrameLayout.LayoutParams(full, full));
            for (int i = 0; i < 7; i++) host.frame();
            int behind = bottomOnScreen(list) - laidOutTopOnScreen(host.bar);
            assertTrue("the list runs behind the pill: " + behind, behind > 0);
            assertTrue("its row is taller than what the room leaves", tall.getHeight() >= list.getHeight() - behind);
            for (int i = 0; i < 15; i++) {
                host.frame();
                assertEquals("frame " + i + ": the room stays", behind, list.getPaddingBottom());
                assertFalse(list.getClipToPadding());
            }
            String report = String.join("\n", GlassTabBar.tabBarReport(host.activity));
            assertTrue(report, report.contains("list given room under the pill: RecyclerView, " + behind
                    + " px over its own 0 px, given it 1 time"));
            host.root.removeView(screen);

            FrameLayout home = new FrameLayout(host.activity);
            MainFeedRecyclerView feed = new MainFeedRecyclerView(host.activity);
            feed.setPadding(0, 0, 0, host.dp(4));
            home.addView(feed, new FrameLayout.LayoutParams(full, full));
            host.root.addView(home, 0, new FrameLayout.LayoutParams(full, full));
            for (int i = 0; i < 12; i++) host.frame();
            assertTrue("Home's feed runs behind the pill", bottomOnScreen(feed) > laidOutTopOnScreen(host.bar));
            assertEquals("Home's feed keeps Instagram's padding", host.dp(4), feed.getPaddingBottom());
            assertTrue("and its clipping", feed.getClipToPadding());
            report = String.join("\n", GlassTabBar.tabBarReport(host.activity));
            assertTrue(report, report.contains("Home's feed behind the pill: left as it is"));
        }
    }

    /** Home's feed, by the name Instagram gives it. */
    private static final class MainFeedRecyclerView extends RecyclerView {
        MainFeedRecyclerView(Context context) {
            super(context);
        }
    }

    /** A list as the pill's room knows one: by a class named RecyclerView, whatever Instagram calls its own. */
    private static class RecyclerView extends FrameLayout {
        RecyclerView(Context context) {
            super(context);
        }
    }

    /** Where [view]'s top is on the screen, as laid out, without its translation. */
    private static int laidOutTopOnScreen(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return at[1] - Math.round(view.getTranslationY());
    }

    /** Taps the middle of [target] through [root], the way a finger's press reaches it. */
    private static void tap(ViewGroup root, View target) {
        int[] rootAt = new int[2];
        int[] at = new int[2];
        root.getLocationOnScreen(rootAt);
        target.getLocationOnScreen(at);
        float x = at[0] - rootAt[0] + target.getWidth() / 2f;
        float y = at[1] - rootAt[1] + target.getHeight() / 2f;
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, x, y, 0);
        try {
            root.dispatchTouchEvent(down);
            root.dispatchTouchEvent(up);
        } finally {
            down.recycle();
            up.recycle();
        }
        ShadowLooper.idleMainLooper();
    }

    /** Lays [root] out at the size of the window's content, where the screen shows all of it. */
    private static void layOut(View root) {
        ShadowLooper.idleMainLooper();
        View content = (View) root.getParent();
        root.measure(View.MeasureSpec.makeMeasureSpec(content.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(content.getHeight(), View.MeasureSpec.EXACTLY));
        root.layout(0, 0, content.getWidth(), content.getHeight());
    }

    private static int bottomOnScreen(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return at[1] + view.getHeight();
    }

    private static View withMargin(View view, int bottom) {
        ViewGroup.MarginLayoutParams params = new ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        params.bottomMargin = bottom;
        view.setLayoutParams(params);
        return view;
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = 29)
    public void aFloatingPillBlursWhatsBehindItAndADockedBarReflectsTheStripAboveIt() {
        // A bar at y 2000 whose pill starts 30 px down, 20 px of blur room round it, a 140 px strip, a quarter size.
        Matrix source = new Matrix();
        float top = GlassTabBar.backdropSource(source, true, 0.25f, 100f, 2000f, 2030f, 20f, 140f);
        assertEquals("a floating pill's strip starts behind its own top, less the blur room", 2010f, top, 0f);
        float[] behind = {100f, 2010f, 100f, 2150f};
        source.mapPoints(behind);
        assertArrayEquals("what's behind the pill lands in the node the right way up (#262)",
                new float[]{0f, 0f, 0f, 35f}, behind, 0.001f);

        top = GlassTabBar.backdropSource(source, false, 0.25f, 100f, 2000f, 2030f, 20f, 140f);
        assertEquals("a docked bar's strip ends at the bar's top", 1860f, top, 0f);
        float[] above = {100f, 2000f, 100f, 1860f};
        source.mapPoints(above);
        assertArrayEquals("the strip above a docked bar lands upside down",
                new float[]{0f, 0f, 0f, 35f}, above, 0.001f);
    }

    private static int margin(View view) {
        return ((ViewGroup.MarginLayoutParams) view.getLayoutParams()).bottomMargin;
    }
}
