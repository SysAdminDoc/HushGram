/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Sound button on stories (discussion #1278): the speaker goes into a story's row of buttons once a
 * viewer is known, shows the story's sound, and a tap mutes a story with sound and unmutes a muted
 * one through the player, a step of volume first.
 */
@RunWith(RobolectricTestRunner.class)
public class StorySoundButtonTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final Function<Context, Drawable[]> originalGlyphs = StorySoundButton.glyphs;
    private final Runnable originalVolumeUp = StorySoundButton.volumeUp;
    private final AtomicBoolean on = new AtomicBoolean(true);
    private final BooleanSupplier switches = on::get;
    private final List<String> calls = new ArrayList<>();
    private final Object viewer = new Object();
    private ActivityController<Activity> controller;
    private Activity activity;
    private int rowId;
    private int menuId;

    /** A story's view holder: its header root, with the row of buttons and the three-dot menu in it. */
    private final class Header {
        final FrameLayout root = new FrameLayout(activity);
        final LinearLayout row = new LinearLayout(activity);
        final ImageView menu = new ImageView(activity);

        Header() {
            row.setId(rowId);
            menu.setId(menuId);
            row.addView(menu);
            root.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    /** The story player as the patch reaches it, its sound flipped by mute and unmute. */
    private final class FakePlayer implements StorySoundButton.Player {
        int sound = 1;

        @Override public int soundOn(Object asked) {
            assertSame(viewer, asked);
            return sound;
        }

        @Override public void unmute(Object asked) {
            calls.add("unmute");
            sound = 1;
        }

        @Override public void mute(Object asked) {
            calls.add("mute");
            sound = 0;
        }

        @Override public View itemView(Object holder) {
            return ((Header) holder).root;
        }
    }

    @Before
    public void prepare() {
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        StoryDownloadButton.resetForTests();
        StoryButtonRows.resetForTests();
        StorySoundButton.resetForTests();
        StorySoundButton.glyphs = context -> new Drawable[] {new ColorDrawable(Color.WHITE), new ColorDrawable(Color.GRAY)};
        StorySoundButton.volumeUp = () -> calls.add("volume up");
        rowId = View.generateViewId();
        menuId = View.generateViewId();
        StoryDownloadButton.putIdForTests(activity, StoryDownloadButton.CONTAINER, rowId);
        StoryDownloadButton.putIdForTests(activity, StoryDownloadButton.MENU, menuId);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @After
    public void restore() {
        StoryDownloadButton.resetForTests();
        StoryButtonRows.resetForTests();
        StorySoundButton.resetForTests();
        StorySoundButton.glyphs = originalGlyphs;
        StorySoundButton.volumeUp = originalVolumeUp;
        Settings.SOUND_BUTTON_ON_STORIES.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    @Test
    public void theSwitchStartsOff() {
        assertEquals(Boolean.FALSE, Settings.SOUND_BUTTON_ON_STORIES.defaultValue);
        assertFalse(StorySoundButton.switchedOn());
    }

    /** Before the menu in the header, sound on drawn; a tap mutes, the next unmutes after a step of volume; off hides it. */
    @Test
    public void aTapMutesAndUnmutesTheStoryPlaying() {
        FakePlayer player = new FakePlayer();
        Header header = new Header();
        StorySoundButton.show(header, player, switches);
        assertEquals("no viewer known yet, no button", null, StorySoundButton.find(header.row));

        StorySoundButton.viewer(viewer);
        StorySoundButton.show(header, player, switches);
        StorySoundButton.Speaker button = StorySoundButton.find(header.row);
        assertNotNull(button);
        assertEquals(View.VISIBLE, button.getVisibility());
        assertEquals("before the three-dot menu", 0, header.row.indexOfChild(button));
        StorySoundButton.Glyph glyph = (StorySoundButton.Glyph) button.getDrawable();
        assertTrue("the story has sound", glyph.on);
        assertEquals("a screen reader hears the sound is on", "On", String.valueOf(button.getStateDescription()));

        button.performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(Arrays.asList("mute"), calls);
        assertFalse("muted", glyph.on);
        assertEquals("and that it's off once muted (D#1278)", "Off", String.valueOf(button.getStateDescription()));

        button.performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(Arrays.asList("mute", "volume up", "unmute"), calls);
        assertTrue("sound again", glyph.on);
        assertEquals("On", String.valueOf(button.getStateDescription()));

        on.set(false);
        StorySoundButton.show(header, player, switches);
        assertEquals(View.GONE, button.getVisibility());
        assertEquals("one button, however often it's bound", 1, header.row.getChildCount() - 1);
    }
}
