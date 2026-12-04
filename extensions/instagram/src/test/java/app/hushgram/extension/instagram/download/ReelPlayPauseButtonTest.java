/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.View;

import java.util.ArrayList;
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
import org.robolectric.shadows.ShadowToast;

import kotlin.jvm.functions.Function1;

import app.hushgram.extension.instagram.reels.ReelViewCount;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * The play and pause icon beside a reel, for Play and pause button on reels (#990): it joins the
 * column only with its switch on, Control taps and volume on Reels in the build and an organic reel
 * that plays, shows Instagram's play glyph and says "Play" only while the reel on screen is known to
 * be paused, and a tap pauses or plays that reel. With Show view counts on reels on, the view count
 * moves to right under it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelPlayPauseButtonTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private final ReelDownloadButton.Bridge originalBridge = ReelDownloadButton.bridge;
    private final ReelDownloadButton.Actions originalActions = ReelDownloadButton.actions;
    private final FakeBridge bridge = new FakeBridge();
    private final FakePlayer player = new FakePlayer();
    private ActivityController<Activity> controller;
    private Activity activity;

    private enum Kind { ORGANIC, AD }

    /** A reel: what kind it is and its post's media_type, null when it can't be read. */
    private static final class Item {
        final Kind kind;
        final Integer type;

        Item(Kind kind, Integer type) {
            this.kind = kind;
            this.type = type;
        }
    }

    /** The column beside a reel: the reel it shows. */
    private static final class Column {
        final Item item;

        Column(Item item) {
            this.item = item;
        }
    }

    /** Reads the fake column and keeps what each icon was made with, in the order they were made. */
    private static class FakeBridge implements ReelDownloadButton.Bridge {
        final List<Long> margins = new ArrayList<>();
        final List<Object> made = new ArrayList<>();
        Drawable drawable;
        CharSequence description;
        Function1<Object, Object> click;
        long margin;
        int moreTop;

        @Override public Object item(Object column) {
            return ((Column) column).item;
        }

        @Override public Object media(Object item) {
            return item;
        }

        @Override public String kind(Object item) {
            return ((Item) item).kind.name();
        }

        @Override public int moreTop(Object column, Context context) {
            return moreTop;
        }

        @Override public Object icon(Drawable drawable, CharSequence description, Function1<Object, Object> click, long size,
                                     long margin) {
            this.drawable = drawable;
            this.description = description;
            this.click = click;
            this.margin = margin;
            margins.add(margin);
            Object icon = new Object();
            made.add(icon);
            return icon;
        }
    }

    /** The reel on screen's player, as the patch would read and pause it. */
    private static final class FakePlayer implements ReelPlayPauseButton.Player {
        int playing = 1;
        boolean works = true;
        int tapped;

        @Override public int playing() {
            return playing;
        }

        @Override public boolean playOrPause() {
            tapped++;
            if (!works || playing < 0) return false;
            playing = playing == 1 ? 0 : 1;
            return true;
        }
    }

    /** Counts the redraws an icon asks for. */
    private static final class Redraws implements Drawable.Callback {
        int count;

        @Override public void invalidateDrawable(Drawable who) {
            count++;
        }

        @Override public void scheduleDrawable(Drawable who, Runnable what, long when) {
        }

        @Override public void unscheduleDrawable(Drawable who, Runnable what) {
        }
    }

    /** Download's side: every reel has something to save. */
    private static final class SavableActions implements ReelDownloadButton.Actions {
        @Override public boolean savable(Object media) {
            return true;
        }

        @Override public boolean music(Object media) {
            return false;
        }

        @Override public boolean save(String row, Object media, Activity activity) {
            return true;
        }

        @Override public void choose(View anchor, Runnable video, Runnable photo) {
        }

        @Override public void nothing(Context context) {
        }
    }

    @Before
    public void setUp() {
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        ReelDownloadButton.bridge = bridge;
        resetIcons();
        ReelPlayPauseButton.player = player;
        ReelPlayPauseButton.mediaTypes = media -> ((Item) media).type;
        ReelPlayPauseButton.tapAndVolume = 1;
        // No glyphs of Instagram's here, so two of the framework's stand in.
        ReelPlayPauseButton.glyphPause = android.R.drawable.ic_media_pause;
        ReelPlayPauseButton.glyphPlay = android.R.drawable.ic_media_play;
        Settings.PLAY_PAUSE_BUTTON_ON_REELS.save(true);
    }

    @After
    public void tearDown() {
        ReelDownloadButton.bridge = originalBridge;
        ReelDownloadButton.actions = originalActions;
        resetIcons();
        ReelViewCount.forgetBuilt();
        Settings.PLAY_PAUSE_BUTTON_ON_REELS.resetToDefault();
        Settings.SHOW_REEL_VIEW_COUNT.resetToDefault();
        Settings.MUTE_BUTTON_ON_REELS.resetToDefault();
        Settings.FULL_SCREEN_BUTTON_ON_REELS.resetToDefault();
        Settings.SPEED_BUTTON_ON_REELS.resetToDefault();
        Settings.DOWNLOAD_REELS.resetToDefault();
        Settings.REEL_DOWNLOAD_BUTTON.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    private static void resetIcons() {
        ReelNotInterestedButton.resetForTests();
        ReelBlockButton.resetForTests();
        ReelDownloadButton.resetForTests();
        ReelSoundButton.resetForTests();
        ReelTextButton.resetForTests();
        ReelSpeedButton.resetForTests();
        ReelFullScreenButton.resetForTests();
        ReelMuteButton.resetForTests();
        ReelPlayPauseButton.resetForTests();
    }

    private static Column reel() {
        return new Column(new Item(Kind.ORGANIC, 2));
    }

    private static final long EIGHT_DP = ReelDownloadButton.PX_BITS | 23;
    private static final long MORE_MADE_UP = ReelDownloadButton.PX_BITS | 46;

    @Test
    public void theSwitchStartsOffAndNeedsNoRestart() {
        assertFalse(Settings.PLAY_PAUSE_BUTTON_ON_REELS.defaultValue);
        assertFalse(Settings.PLAY_PAUSE_BUTTON_ON_REELS.rebootApp);
        assertTrue("it has its own switch", Settings.PLAY_PAUSE_BUTTON_ON_REELS.getParentSettings().isEmpty());
    }

    @Test
    public void offPausedOrWithoutTheTapPatchLeavesTheColumnAsItWas() {
        Column column = reel();
        Settings.PLAY_PAUSE_BUTTON_ON_REELS.save(false);
        assertFalse(ReelPlayPauseButton.on());
        assertNull(ReelPlayPauseButton.litho(column, null, 120, 30));
        assertNull(ReelPlayPauseButton.lithoAboveMore(column, null, 120, 30));

        Settings.PLAY_PAUSE_BUTTON_ON_REELS.save(true);
        ReelPlayPauseButton.tapAndVolume = -1;
        assertFalse("without Control taps and volume on Reels there's nothing to pause with", ReelPlayPauseButton.on());
        assertNull(ReelPlayPauseButton.litho(column, null, 120, 30));

        ReelPlayPauseButton.tapAndVolume = 1;
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(ReelPlayPauseButton.on());
        assertNull(ReelPlayPauseButton.litho(column, null, 120, 30));
        assertEquals(0, bridge.made.size());

        new ReelPlayPauseButton.Click().invoke(new View(activity));
        assertEquals("a tap after it went off pauses nothing", 0, player.tapped);
    }

    @Test
    public void anAdAPhotoReelOrACarouselGetsNoIcon() {
        assertNull(ReelPlayPauseButton.litho(new Column(new Item(Kind.AD, 2)), null, 120, 30));
        assertNull("a photo reel plays nothing to pause",
                ReelPlayPauseButton.litho(new Column(new Item(Kind.ORGANIC, ReelPlayPauseButton.PHOTO)), null, 120, 30));
        assertNull(ReelPlayPauseButton.litho(new Column(new Item(Kind.ORGANIC, ReelPlayPauseButton.CAROUSEL)), null, 120, 30));
        assertEquals(0, bridge.made.size());
        assertNotNull("a reel whose type can't be read still gets it",
                ReelPlayPauseButton.litho(new Column(new Item(Kind.ORGANIC, null)), null, 120, 30));
        assertNotNull(ReelPlayPauseButton.litho(reel(), null, 120, 30));
    }

    @Test
    public void aBuildWithoutTheGlyphsGetsNoIcon() {
        ReelPlayPauseButton.glyphPlay = -1;
        assertNull(ReelPlayPauseButton.litho(reel(), null, 120, 30));
        assertEquals(0, bridge.made.size());
        assertTrue(String.join("\n", HookStatus.report()).contains(ReelPlayPauseButton.COUNT_REFUSED));
    }

    @Test
    public void theGlyphAndWordsArePlayOnlyWhileTheReelIsKnownToBePaused() {
        assertNotNull(ReelPlayPauseButton.litho(reel(), null, 120, 30));
        CharSequence said = bridge.description;
        ReelPlayPauseButton.Toggle toggle = ReelPlayPauseButton.toggle(activity, null);
        assertNotNull(toggle);

        player.playing = 1;
        assertSame(toggle.pause, toggle.showing());
        assertEquals("Pause", said.toString());
        player.playing = 0;
        assertSame(toggle.play, toggle.showing());
        assertEquals("a screen reader reads it again each time", "Play", said.toString());
        assertEquals(4, said.length());
        assertEquals("la", said.subSequence(1, 3).toString());
        player.playing = -1;
        assertSame("a player it can't read shows pause, Instagram's start", toggle.pause, toggle.showing());
        assertEquals("Pause", said.toString());
        ReelPlayPauseButton.player = new ReelPlayPauseButton.Player() {
            @Override public int playing() {
                throw new NoSuchMethodError("A1h");
            }

            @Override public boolean playOrPause() {
                return false;
            }
        };
        assertSame("and so does one that throws", toggle.pause, toggle.showing());
    }

    @Test
    public void aTapPausesOrPlaysTheReelAndTheIconFollows() {
        assertNotNull(ReelPlayPauseButton.litho(reel(), null, 120, 30));
        ReelPlayPauseButton.Toggle toggle = ReelPlayPauseButton.toggle(activity, null);
        Redraws redraws = new Redraws();
        toggle.setCallback(redraws);

        bridge.click.invoke(new View(activity));
        assertEquals(1, player.tapped);
        assertEquals("the playing reel paused", 0, player.playing);
        ShadowLooper.idleMainLooper();
        assertTrue("the icon is drawn again", redraws.count > 0);
        assertSame(toggle.play, toggle.showing());
        assertEquals("Play", bridge.description.toString());

        bridge.click.invoke(new View(activity));
        ShadowLooper.idleMainLooper();
        assertEquals("and the paused one plays again", 1, player.playing);
        assertSame(toggle.pause, toggle.showing());
        assertNull("one that worked shows no toast", ShadowToast.getTextOfLatestToast());

        player.works = false;
        bridge.click.invoke(new View(activity));
        ShadowLooper.idleMainLooper();
        assertEquals("one that couldn't reach the reel says so", "Playback didn't change", ShadowToast.getTextOfLatestToast());
        assertTrue(String.join("\n", HookStatus.report()).contains("reel play button tapped"));
    }

    @Test
    public void aTouchEndingOnTheReelLooksAgainALittleLater() {
        ReelPlayPauseButton.Toggle toggle = ReelPlayPauseButton.toggle(activity, null);
        Redraws redraws = new Redraws();
        toggle.setCallback(redraws);

        ReelPlayPauseButton.settleSoon();
        ShadowLooper.idleMainLooper();
        assertEquals("nothing before the reel had time to pause", 0, redraws.count);
        ShadowLooper.idleMainLooper(ReelPlayPauseButton.SETTLE_MS[0], java.util.concurrent.TimeUnit.MILLISECONDS);
        assertEquals("once a moment later", 1, redraws.count);
        ShadowLooper.idleMainLooper(ReelPlayPauseButton.SETTLE_MS[1], java.util.concurrent.TimeUnit.MILLISECONDS);
        assertEquals("and again later", 2, redraws.count);

        ReelPlayPauseButton.refresh();
        ReelPlayPauseButton.refresh();
        ShadowLooper.idleMainLooper();
        assertEquals("a reel starting draws it again, once however often it's asked", 3, redraws.count);
    }

    @Test
    public void onlyTheNewestIconsAreRemembered() {
        for (int i = 0; i < ReelPlayPauseButton.REMEMBERED + 5; i++) assertNotNull(ReelPlayPauseButton.toggle(activity, null));
        assertEquals(ReelPlayPauseButton.REMEMBERED, ReelPlayPauseButton.rememberedForTests());
    }

    /**
     * The patch puts the play icon's block in front of the speaker's, Full screen's, the speed icon's
     * and the rest, and Download's last (ReelNotInterestedHookTest), so with all of them on the play
     * icon is the first of HushGram's icons under Save's count, and only Download, the last over
     * More, makes up the margin More takes back.
     */
    @Test
    public void withTheSpeedMuteFullScreenAndDownloadIconsOnItSitsFirstAndDownloadTakesMoresMargin() {
        Column column = reel();
        bridge.moreTop = -23;
        ReelMuteButton.tapAndVolume = 1;
        ReelMuteButton.glyphOn = android.R.drawable.ic_lock_silent_mode_off;
        ReelMuteButton.glyphOff = android.R.drawable.ic_lock_silent_mode;
        ReelFullScreenButton.glyph = android.R.drawable.ic_menu_zoom;
        ReelSpeedButton.glyph = android.R.drawable.ic_media_ff;
        ReelDownloadButton.glyph = android.R.drawable.ic_menu_save;
        ReelDownloadButton.actions = new SavableActions();
        Settings.MUTE_BUTTON_ON_REELS.save(true);
        Settings.FULL_SCREEN_BUTTON_ON_REELS.save(true);
        Settings.SPEED_BUTTON_ON_REELS.save(true);
        Settings.DOWNLOAD_REELS.save(true);
        Settings.REEL_DOWNLOAD_BUTTON.save(true);

        // In the patch's order at the place over More.
        assertNotNull(ReelPlayPauseButton.lithoAboveMore(column, null, 124, EIGHT_DP));
        assertNotNull(ReelMuteButton.lithoAboveMore(column, null, 124, EIGHT_DP));
        assertNotNull(ReelFullScreenButton.lithoAboveMore(column, null, 124, EIGHT_DP));
        assertNotNull(ReelSpeedButton.lithoAboveMore(column, null, 124, EIGHT_DP));
        assertNotNull(ReelDownloadButton.lithoAboveMore(column, null, 124, EIGHT_DP));
        assertEquals(List.of(EIGHT_DP, EIGHT_DP, EIGHT_DP, EIGHT_DP, MORE_MADE_UP), bridge.margins);

        bridge.margins.clear();
        Settings.SPEED_BUTTON_ON_REELS.save(false);
        Settings.REEL_DOWNLOAD_BUTTON.save(false);
        ReelPlayPauseButton.lithoAboveMore(column, null, 124, EIGHT_DP);
        ReelMuteButton.lithoAboveMore(column, null, 124, EIGHT_DP);
        ReelFullScreenButton.lithoAboveMore(column, null, 124, EIGHT_DP);
        assertEquals("with Full screen the last over More, it makes the margin up",
                List.of(EIGHT_DP, EIGHT_DP, MORE_MADE_UP), bridge.margins);

        bridge.margins.clear();
        Settings.MUTE_BUTTON_ON_REELS.save(false);
        Settings.FULL_SCREEN_BUTTON_ON_REELS.save(false);
        ReelPlayPauseButton.lithoAboveMore(column, null, 124, EIGHT_DP);
        ReelPlayPauseButton.litho(column, null, 124, EIGHT_DP);
        assertEquals("alone over More it makes the margin up, over Share it keeps Save's",
                List.of(MORE_MADE_UP, EIGHT_DP), bridge.margins);
    }

    @Test
    public void theViewCountMovesUnderTheIconAndLeavesItsPlace() {
        Settings.SHOW_REEL_VIEW_COUNT.save(true);
        bridge.moreTop = -23;
        Object like = "like";
        Object comment = "comment";
        Object count = new Object();
        Object save = "save";
        Object saveCount = "save count";
        Object more = "more";
        // The render builds the count under the comment icon, then Save, then HushGram's icons.
        List<Object> column = new ArrayList<>(List.of(like, comment));
        ReelViewCount.built(count);
        column.add(count);
        column.add(save);
        column.add(saveCount);
        Object icon = ReelPlayPauseButton.lithoAboveMore(reel(), null, 124, EIGHT_DP);
        assertNotNull(icon);
        assertEquals("with the count coming under it, the count is last over More and this keeps Save's", EIGHT_DP, bridge.margin);
        column.add(icon);
        column.add(more);

        ReelPlayPauseButton.arrange(new ArrayList<>(List.of("a list", "the icon isn't in")));
        ReelPlayPauseButton.arrange(column);
        assertEquals(List.of(like, comment, save, saveCount, icon, count, more), column);
        assertTrue(String.join("\n", HookStatus.report()).contains(ReelPlayPauseButton.COUNT_MOVED));

        ReelPlayPauseButton.arrange(column);
        assertEquals("a list read again stays as it is", List.of(like, comment, save, saveCount, icon, count, more), column);
    }

    @Test
    public void theCountStaysWhereInstagramPutItWithoutTheIconOrTheCount() {
        Settings.SHOW_REEL_VIEW_COUNT.save(true);
        bridge.moreTop = -23;
        Object count = new Object();

        // The icon's switch off: no icon, so the count stays under the comment icon.
        Settings.PLAY_PAUSE_BUTTON_ON_REELS.save(false);
        ReelViewCount.built(count);
        assertNull(ReelPlayPauseButton.lithoAboveMore(reel(), null, 124, EIGHT_DP));
        List<Object> column = new ArrayList<>(List.of("comment", count, "save"));
        ReelPlayPauseButton.arrange(column);
        assertEquals(List.of("comment", count, "save"), column);

        // Show view counts on reels off: nothing to move, and the icon alone over More makes the margin up.
        Settings.PLAY_PAUSE_BUTTON_ON_REELS.save(true);
        Settings.SHOW_REEL_VIEW_COUNT.save(false);
        ReelViewCount.built(count);
        Object icon = ReelPlayPauseButton.lithoAboveMore(reel(), null, 124, EIGHT_DP);
        assertEquals(MORE_MADE_UP, bridge.margin);
        column = new ArrayList<>(List.of("comment", count, "save", icon));
        ReelPlayPauseButton.arrange(column);
        assertEquals(List.of("comment", count, "save", icon), column);

        // No count built for this reel.
        Settings.SHOW_REEL_VIEW_COUNT.save(true);
        ReelViewCount.built(null);
        icon = ReelPlayPauseButton.lithoAboveMore(reel(), null, 124, EIGHT_DP);
        assertEquals(MORE_MADE_UP, bridge.margin);
        column = new ArrayList<>(List.of("comment", count, "save", icon));
        ReelPlayPauseButton.arrange(column);
        assertEquals(List.of("comment", count, "save", icon), column);

        // A list that can't change fails open.
        ReelViewCount.built(count);
        icon = ReelPlayPauseButton.lithoAboveMore(reel(), null, 124, EIGHT_DP);
        List<Object> fixed = List.of("comment", count, "save", icon);
        ReelPlayPauseButton.arrange(fixed);
        assertEquals(List.of("comment", count, "save", icon), fixed);
        ReelPlayPauseButton.arrange(null);
    }
}
