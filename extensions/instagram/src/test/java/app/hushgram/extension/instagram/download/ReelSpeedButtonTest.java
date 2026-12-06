/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.view.Menu;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.PopupMenu;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPopupMenu;
import org.robolectric.shadows.ShadowToast;

import kotlin.jvm.functions.Function1;

import app.hushgram.extension.instagram.reels.HiddenSounds;
import app.hushgram.extension.instagram.reels.ReelSpeed;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * The speed icon beside a reel, for Speed button on reels (#480): it joins the column only with its
 * switch on and only on an organic reel, makes up More's margin only as the last icon there, and a tap
 * offers 0.5x to 3x with the one playing checked and puts the pick on the reel.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelSpeedButtonTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private final ReelDownloadButton.Bridge originalBridge = ReelDownloadButton.bridge;
    private final ReelNotInterestedButton.Bridge originalNotInterested = ReelNotInterestedButton.bridge;
    private final ReelBlockButton.Bridge originalBlock = ReelBlockButton.bridge;
    private final ReelSoundButton.Bridge originalSound = ReelSoundButton.bridge;
    private final ReelSpeedButton.Menus originalMenus = ReelSpeedButton.menus;
    private final Supplier<String> originalAccounts = DownloadHistory.accounts;
    private final FakeBridge bridge = new FakeBridge();
    private final FakeSpeed speed = new FakeSpeed();
    private ActivityController<Activity> controller;
    private Activity activity;

    private enum Kind { ORGANIC, AD }

    /** A reel: what kind it is. */
    private static final class Item {
        final Kind kind;

        Item(Kind kind) {
            this.kind = kind;
        }
    }

    /** The column beside a reel: the reel it shows and the viewer's config its state holds. */
    private static final class Column {
        final Item item;
        final Object config = new Object();

        Column(Item item) {
            this.item = item;
        }
    }

    /** Reads the fake column and keeps what the icon was made with. */
    private static class FakeBridge implements ReelDownloadButton.Bridge {
        final Object made = new Object();
        int icons;
        Drawable drawable;
        CharSequence description;
        Function1<Object, Object> click;
        Function1<Object, Object> hold;
        long margin;
        int moreTop;

        @Override public Object heldIcon(Drawable drawable, CharSequence description, Function1<Object, Object> click,
                                         Function1<Object, Object> hold, long size, long margin) {
            this.hold = hold;
            return icon(drawable, description, click, size, margin);
        }

        @Override public Object item(Object column) {
            return ((Column) column).item;
        }

        @Override public Object media(Object item) {
            return "media";
        }

        @Override public String kind(Object item) {
            return ((Item) item).kind.name();
        }

        @Override public int moreTop(Object column, Context context) {
            return moreTop;
        }

        @Override public Object icon(Drawable drawable, CharSequence description, Function1<Object, Object> click, long size,
                                     long margin) {
            icons++;
            this.drawable = drawable;
            this.description = description;
            this.click = click;
            this.margin = margin;
            return made;
        }
    }

    /** The player on screen: what it plays at and what was picked. */
    private static final class FakeSpeed implements ReelSpeedButton.Speed {
        float playing = 1f;
        boolean takes = true;
        final List<Float> chosen = new ArrayList<>();

        @Override public float playing() {
            return playing;
        }

        @Override public boolean choose(float speed) {
            chosen.add(speed);
            if (takes) playing = speed;
            return takes;
        }
    }

    /** The column's config, so the Not interested icon can tell whether it shows. */
    private static final class FakeNotInterested implements ReelNotInterestedButton.Bridge {
        @Override public Object config(Object column) {
            return ((Column) column).config;
        }

        @Override public Object state(Object column) {
            return new Object();
        }

        @Override public void run(Object delegate, Object item, Object state) {
        }
    }

    /** Someone else's reel, for the Block icon. */
    private static final class FakeBlock implements ReelBlockButton.Bridge {
        @Override public Object owner(Object item) {
            return "user 2";
        }

        @Override public String ownerId(Object item) {
            return "2";
        }

        @Override public void block(Object delegate, Object owner, String module, String ownerId) {
        }
    }

    @Before
    public void setUp() {
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        ReelDownloadButton.bridge = bridge;
        ReelNotInterestedButton.bridge = new FakeNotInterested();
        ReelBlockButton.bridge = new FakeBlock();
        ReelSoundButton.bridge = item -> new HiddenSounds.Sound("111", "Espresso", "Sabrina Carpenter");
        DownloadHistory.accounts = () -> "1";
        ReelNotInterestedButton.resetForTests();
        ReelBlockButton.resetForTests();
        ReelDownloadButton.resetForTests();
        ReelSoundButton.resetForTests();
        ReelTextButton.resetForTests();
        ReelSpeedButton.resetForTests();
        ReelSpeedButton.speed = speed;
        // No glyph of Instagram's here, so one of the framework's stands in.
        ReelSpeedButton.glyph = android.R.drawable.ic_media_ff;
        ReelTextButton.glyph = android.R.drawable.ic_menu_search;
        ReelSoundButton.glyph = android.R.drawable.ic_menu_close_clear_cancel;
        ReelBlockButton.glyph = android.R.drawable.ic_menu_close_clear_cancel;
        ReelNotInterestedButton.glyph = android.R.drawable.ic_menu_close_clear_cancel;
        Settings.SPEED_BUTTON_ON_REELS.save(true);
    }

    @After
    public void tearDown() {
        ReelDownloadButton.bridge = originalBridge;
        ReelNotInterestedButton.bridge = originalNotInterested;
        ReelBlockButton.bridge = originalBlock;
        ReelSoundButton.bridge = originalSound;
        ReelSpeedButton.menus = originalMenus;
        DownloadHistory.accounts = originalAccounts;
        ReelNotInterestedButton.resetForTests();
        ReelBlockButton.resetForTests();
        ReelDownloadButton.resetForTests();
        ReelSoundButton.resetForTests();
        ReelTextButton.resetForTests();
        ReelSpeedButton.resetForTests();
        Settings.SPEED_BUTTON_ON_REELS.resetToDefault();
        Settings.SPEED_ON_BUTTON.resetToDefault();
        Settings.SPEED_BUTTON_STEPS.resetToDefault();
        Settings.SPEED_STEP_LIST.resetToDefault();
        Settings.TEXT_BUTTON_ON_REELS.resetToDefault();
        Settings.HIDE_SOUND_REELS.resetToDefault();
        Settings.REEL_BLOCK_BUTTON.resetToDefault();
        Settings.REEL_NOT_INTERESTED_BUTTON.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    private static Column reel() {
        return new Column(new Item(Kind.ORGANIC));
    }

    /** The icon, sitting on a reel's page in the activity, as a tap finds it. */
    private View iconOnPage() {
        FrameLayout page = new FrameLayout(activity);
        View icon = new View(activity);
        page.addView(icon, new FrameLayout.LayoutParams(40, 40));
        activity.setContentView(page);
        ShadowLooper.idleMainLooper();
        return icon;
    }

    @Test
    public void theSwitchStartsOffAndNeedsNoRestart() {
        assertFalse(Settings.SPEED_BUTTON_ON_REELS.defaultValue);
        assertFalse(Settings.SPEED_BUTTON_ON_REELS.rebootApp);
        assertTrue("it has its own switch", Settings.SPEED_BUTTON_ON_REELS.getParentSettings().isEmpty());
    }

    @Test
    public void offOrPausedLeavesTheColumnAsItWas() {
        Column column = reel();
        Settings.SPEED_BUTTON_ON_REELS.save(false);
        assertFalse(ReelSpeedButton.on());
        assertNull(ReelSpeedButton.litho(column, null, 120, 30));
        assertNull(ReelSpeedButton.lithoAboveMore(column, null, 120, 30));

        Settings.SPEED_BUTTON_ON_REELS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(ReelSpeedButton.on());
        assertNull(ReelSpeedButton.litho(column, null, 120, 30));
        assertEquals(0, bridge.icons);

        List<Float> shown = new ArrayList<>();
        ReelSpeedButton.menus = (anchor, playing, chosen) -> shown.add(playing);
        new ReelSpeedButton.Click().invoke(iconOnPage());
        assertTrue("a tap after it went off shows nothing", shown.isEmpty());
    }

    @Test
    public void anAdGetsNoIcon() {
        assertNull(ReelSpeedButton.litho(new Column(new Item(Kind.AD)), null, 120, 30));
        assertEquals(0, bridge.icons);
    }

    @Test
    public void aBuildWithoutTheGlyphGetsNoIcon() {
        ReelSpeedButton.glyph = -1;
        assertNull(ReelSpeedButton.litho(reel(), null, 120, 30));
        assertEquals(0, bridge.icons);
        assertTrue(String.join("\n", HookStatus.report()).contains(ReelSpeedButton.COUNT_REFUSED));
    }

    @Test
    public void theMenuOffersTheSevenSpeedsAsked() {
        StringBuilder labels = new StringBuilder();
        for (float each : ReelSpeedButton.SPEEDS) labels.append(ReelSpeedButton.label(each)).append(' ');
        assertEquals("2.5x between 2x and 3x (#551)", "0.5x 1x 1.5x 1.75x 2x 2.5x 3x", labels.toString().trim());
    }

    @Test
    public void aTapOffersTheSpeedsWithTheOnePlayingCheckedAndAPickPlays() {
        assertTrue(ReelSpeedButton.on());
        assertSame(bridge.made, ReelSpeedButton.litho(reel(), null, 120, 30));
        assertEquals("Playback speed", String.valueOf(bridge.description));
        assertEquals(30, bridge.margin);
        assertEquals(new PorterDuffColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN), bridge.drawable.getColorFilter());
        assertNotNull(bridge.click);

        speed.playing = 1.5f;
        View icon = iconOnPage();
        assertNull(bridge.click.invoke(icon));
        PopupMenu popup = ShadowPopupMenu.getLatestPopupMenu();
        assertNotNull("Instagram's own kind of menu opens by the icon", popup);
        Menu items = popup.getMenu();
        assertEquals(7, items.size());
        assertEquals("1.75x", String.valueOf(items.getItem(3).getTitle()));
        for (int i = 0; i < items.size(); i++) {
            assertEquals("only what plays now is checked: " + items.getItem(i).getTitle(), i == 2, items.getItem(i).isChecked());
        }

        assertEquals("2.5x", String.valueOf(items.getItem(5).getTitle()));
        Shadows.shadowOf(popup).getOnMenuItemClickListener().onMenuItemClick(items.getItem(5));
        assertEquals(List.of(2.5f), speed.chosen);
        assertNull("a pick that took shows no toast", ShadowToast.getTextOfLatestToast());

        speed.takes = false;
        assertNull(bridge.click.invoke(icon));
        PopupMenu again = ShadowPopupMenu.getLatestPopupMenu();
        assertTrue("now 2.5x is checked", again.getMenu().getItem(5).isChecked());
        Shadows.shadowOf(again).getOnMenuItemClickListener().onMenuItemClick(again.getMenu().getItem(0));
        ShadowLooper.idleMainLooper();
        assertEquals(List.of(2.5f, 0.5f), speed.chosen);
        assertEquals("with no reel playing it says so", "Speed didn't change", ShadowToast.getTextOfLatestToast());
    }

    @Test
    public void aPickAfterTheSwitchWentOffChangesNothing() {
        ReelSpeedButton.litho(reel(), null, 120, 30);
        List<ReelSpeedButton.Chosen> held = new ArrayList<>();
        ReelSpeedButton.menus = (anchor, playing, chosen) -> held.add(chosen);
        bridge.click.invoke(iconOnPage());
        assertEquals(1, held.size());
        Settings.SPEED_BUTTON_ON_REELS.save(false);
        held.get(0).chose(2f);
        assertTrue(speed.chosen.isEmpty());
    }

    @Test
    public void overMoreItMakesUpTheMarginOnlyWhenItIsTheLastIcon() {
        Column column = reel();
        ReelNotInterestedButton.remember(column.config, new Object());
        long eightDp = ReelDownloadButton.PX_BITS | 23;
        bridge.moreTop = -23;

        assertSame(bridge.made, ReelSpeedButton.lithoAboveMore(column, null, 124, eightDp));
        assertEquals("alone over More it makes up Save's 23 pixels and the 23 More pulls up",
                ReelDownloadButton.PX_BITS | 46, bridge.margin);

        Settings.TEXT_BUTTON_ON_REELS.save(true);
        ReelSpeedButton.lithoAboveMore(column, null, 124, eightDp);
        assertEquals("with the Lens icon after it, that one does and this keeps Save's", eightDp, bridge.margin);

        Settings.TEXT_BUTTON_ON_REELS.save(false);
        Settings.HIDE_SOUND_REELS.save(true);
        ReelSpeedButton.lithoAboveMore(column, null, 124, eightDp);
        assertEquals("with the sound icon after it, the same", eightDp, bridge.margin);

        Settings.HIDE_SOUND_REELS.save(false);
        ReelTextButton.glyph = -1;
        Settings.TEXT_BUTTON_ON_REELS.save(true);
        ReelSpeedButton.lithoAboveMore(column, null, 124, eightDp);
        assertEquals("a Lens icon this build can't draw leaves it last", ReelDownloadButton.PX_BITS | 46, bridge.margin);
    }

    /** #990: the two switches under Speed button on reels start off and do nothing while it's off. */
    @Test
    public void theSpeedIconsOwnSwitchesStartOffAndWaitForIt() {
        assertEquals(Boolean.FALSE, Settings.SPEED_ON_BUTTON.defaultValue);
        assertEquals(Boolean.FALSE, Settings.SPEED_BUTTON_STEPS.defaultValue);
        assertEquals("1,1.5,2", Settings.SPEED_STEP_LIST.defaultValue);
        assertFalse(ReelSpeedButton.showsSpeed());
        assertFalse(ReelSpeedButton.stepping());
        Settings.SPEED_ON_BUTTON.save(true);
        Settings.SPEED_BUTTON_STEPS.save(true);
        assertTrue(ReelSpeedButton.showsSpeed());
        assertTrue(ReelSpeedButton.stepping());
        Settings.SPEED_BUTTON_ON_REELS.save(false);
        assertFalse("the label waits for the speed button", ReelSpeedButton.showsSpeed());
        assertFalse("so does a tap that steps", ReelSpeedButton.stepping());
        assertNull(ReelSpeedButton.litho(reel(), null, 120, 30));
        assertEquals(0, bridge.icons);
    }

    /** #990: with Show the speed on the button on, the icon draws the speed playing and TalkBack reads it. */
    @Test
    public void theButtonShowsTheSpeedPlaying() {
        speed.playing = 1.5f;
        ReelSpeedButton.litho(reel(), null, 120, 30);
        assertFalse("off, the dial stays", bridge.drawable instanceof ReelSpeedButton.SpeedText);
        assertEquals("Playback speed", String.valueOf(bridge.description));
        Settings.SPEED_ON_BUTTON.save(true);
        ReelSpeedButton.litho(reel(), null, 120, 30);
        assertTrue(bridge.drawable instanceof ReelSpeedButton.SpeedText);
        ReelSpeedButton.SpeedText text = (ReelSpeedButton.SpeedText) bridge.drawable;
        assertEquals("1.5x", text.text());
        assertEquals("Playback speed, 1.5x", String.valueOf(bridge.description));
        assertEquals("it takes the glyph's box", text.glyph.getIntrinsicWidth(), text.getIntrinsicWidth());
        speed.playing = 1f;
        assertEquals("1x", text.text());
        speed.playing = 2f;
        assertEquals("2x", text.text());

        View icon = new View(activity);
        icon.setBackground(text);
        text.setBounds(0, 0, 40, 40);
        text.draw(new Canvas(Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)));
        assertEquals("the view reads the speed it draws", "Playback speed, 2x", String.valueOf(icon.getContentDescription()));
    }

    /**
     * #990 follow-up: the speed drew small and in the phone's plain bold, out of place beside the like, comment
     * and save glyphs. It now draws larger than the column's 12sp counts, in Instagram's own UI face (here the
     * font chosen under Layout, the phone's, at Prism Sans' semibold weight), and still fits the glyph's box.
     */
    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void theSpeedDrawsLargerInInstagramsFace() {
        Settings.SPEED_ON_BUTTON.save(true);
        Settings.FONT.save(app.hushgram.extension.instagram.misc.FontChoice.SYSTEM);
        resetFonts();
        try {
            speed.playing = 2f;
            ReelSpeedButton.litho(reel(), null, 120, 30);
            ReelSpeedButton.SpeedText text = (ReelSpeedButton.SpeedText) bridge.drawable;
            float counts = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 12f,
                    activity.getResources().getDisplayMetrics());
            assertTrue("larger than the counts: " + text.textSize, text.textSize > counts);
            android.graphics.Typeface face = text.paint.getTypeface();
            assertSame(android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 600, false), face);
            assertEquals(600, face.getWeight());

            text.setBounds(0, 0, 24, 24);
            speed.playing = 1.75f;
            text.draw(new Canvas(Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)));
            assertTrue("a long speed shrinks into the box", text.paint.measureText("1.75x") <= 24.5f);
        } finally {
            Settings.FONT.resetToDefault();
            resetFonts();
        }
    }

    private static void resetFonts() {
        org.robolectric.util.ReflectionHelpers.callStaticMethod(app.hushgram.extension.instagram.misc.Fonts.class,
                "resetForTests");
    }

    /** #990: a speed change redraws every label on screen once, ReelSpeed's own hook included (hold, lock, next reel). */
    @Test
    public void aSpeedChangeRedrawsTheLabels() {
        Settings.SPEED_ON_BUTTON.save(true);
        ReelSpeedButton.speed = ReelSpeedButton.PATCHED;
        try {
            ReelSpeed.speedSet(1f);
            ShadowLooper.idleMainLooper();
            ReelSpeedButton.litho(reel(), null, 120, 30);
            ReelSpeedButton.SpeedText text = (ReelSpeedButton.SpeedText) bridge.drawable;
            int[] redraws = {0};
            text.setCallback(new Drawable.Callback() {
                @Override public void invalidateDrawable(Drawable who) {
                    redraws[0]++;
                }

                @Override public void scheduleDrawable(Drawable who, Runnable what, long when) {
                }

                @Override public void unscheduleDrawable(Drawable who, Runnable what) {
                }
            });
            ReelSpeed.speedSet(2f);
            ReelSpeed.speedSet(2f);
            ShadowLooper.idleMainLooper();
            assertEquals("one redraw for one change", 1, redraws[0]);
            assertEquals("2x", text.text());
            ReelSpeed.speedSet(1f);
            ReelSpeedButton.refresh();
            ShadowLooper.idleMainLooper();
            assertEquals("a second ask while one waits adds none", 2, redraws[0]);
            assertEquals("1x", text.text());
        } finally {
            ReelSpeed.speedSet(1f);
        }
        for (int i = 0; i < ReelSpeedButton.REMEMBERED + 3; i++) ReelSpeedButton.litho(reel(), null, 120, 30);
        assertEquals("only the last few are kept", ReelSpeedButton.REMEMBERED, ReelSpeedButton.rememberedForTests());
    }

    /** #990: with Tap to step through speeds on, a tap goes to the next picked speed and starts over after the last. */
    @Test
    public void aTapStepsThroughThePickedSpeeds() {
        List<Float> shown = new ArrayList<>();
        ReelSpeedButton.menus = (anchor, playing, chosen) -> shown.add(playing);
        Settings.SPEED_BUTTON_STEPS.save(true);
        ReelSpeedButton.litho(reel(), null, 120, 30);
        assertNotNull("a long press goes with it", bridge.hold);
        View icon = iconOnPage();
        bridge.click.invoke(icon);
        bridge.click.invoke(icon);
        bridge.click.invoke(icon);
        assertEquals(List.of(1.5f, 2f, 1f), speed.chosen);
        assertTrue("a tap opens no menu", shown.isEmpty());
        assertEquals(Boolean.TRUE, bridge.hold.invoke(icon));
        assertEquals("a long press opens every speed", List.of(1f), shown);
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(ReelSpeedButton.COUNT_STEPPED));

        Settings.SPEED_STEP_LIST.save("0.5,2.5,3");
        speed.chosen.clear();
        bridge.click.invoke(icon);
        bridge.click.invoke(icon);
        bridge.click.invoke(icon);
        assertEquals("the speeds picked in the list", List.of(2.5f, 3f, 0.5f), speed.chosen);

        speed.takes = false;
        bridge.click.invoke(icon);
        assertEquals("Speed didn't change", ShadowToast.getTextOfLatestToast());
    }

    /** #990: with it off, a tap opens the menu as before and the icon has no long press of its own. */
    @Test
    public void offATapStillOpensTheMenu() {
        List<Float> shown = new ArrayList<>();
        ReelSpeedButton.menus = (anchor, playing, chosen) -> shown.add(playing);
        ReelSpeedButton.litho(reel(), null, 120, 30);
        assertNull(bridge.hold);
        bridge.click.invoke(iconOnPage());
        assertEquals(List.of(1f), shown);
        assertTrue(speed.chosen.isEmpty());
        Settings.SPEED_BUTTON_STEPS.save(true);
        Settings.SPEED_BUTTON_ON_REELS.save(false);
        bridge.click.invoke(iconOnPage());
        assertEquals("with the icon's switch off, a tap does nothing", List.of(1f), shown);
        assertTrue(speed.chosen.isEmpty());
    }

    /** #990: the saved list reads back in the menu's order, each speed once, and fewer than two falls back. */
    @Test
    public void theStepListReadsBackInTheMenusOrder() {
        assertEquals(List.of(1f, 1.5f, 2f), ReelSpeedButton.parse("2, 1.5,1,1,9,x"));
        assertEquals("1,1.5,2", ReelSpeedButton.join(ReelSpeedButton.parse("2,1,1.5")));
        assertTrue(ReelSpeedButton.parse(null).isEmpty());
        assertArrayEquals(new float[]{1f, 1.5f, 2f}, ReelSpeedButton.stepsOf("3"), 0f);
        assertArrayEquals(new float[]{0.5f, 3f}, ReelSpeedButton.stepsOf("3,0.5"), 0f);
        float[] steps = {1f, 1.5f, 2f};
        assertEquals(1.5f, ReelSpeedButton.next(1f, steps), 0f);
        assertEquals("a speed between steps goes to the next one up", 2f, ReelSpeedButton.next(1.75f, steps), 0f);
        assertEquals("after the last, the first", 1f, ReelSpeedButton.next(3f, steps), 0f);
        assertEquals("0.5x", ReelSpeedButton.labelOf(0.5f));
    }

    @Test
    public void nothingThrowsIntoInstagram() {
        ReelSpeedButton.menus = (anchor, playing, chosen) -> {
            throw new NoSuchMethodError("BV2");
        };
        assertNull(new ReelSpeedButton.Click().invoke(iconOnPage()));
        assertNull(new ReelSpeedButton.Click().invoke(null));
        ReelSpeedButton.menus = (anchor, playing, chosen) -> chosen.chose(2f);
        ReelSpeedButton.speed = new ReelSpeedButton.Speed() {
            @Override public float playing() {
                return 1f;
            }

            @Override public boolean choose(float picked) {
                throw new NoSuchMethodError("AZ9");
            }
        };
        assertNull(new ReelSpeedButton.Click().invoke(iconOnPage()));
        ReelDownloadButton.bridge = new FakeBridge() {
            @Override public Object item(Object column) {
                throw new NoSuchMethodError("AZ1");
            }
        };
        assertNull(ReelSpeedButton.litho(reel(), null, 120, 30));
        assertNull(ReelSpeedButton.litho(null, null, 120, 30));
        assertFalse("the Errors were reported, not thrown", HookStatus.report().isEmpty());
    }
}
