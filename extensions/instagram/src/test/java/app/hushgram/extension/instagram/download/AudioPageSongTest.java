/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.view.HapticFeedbackConstants;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** The Download icon on a song's page: a tap ticks with Tap feedback on Download on (#792). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class AudioPageSongTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private Activity activity;

    @Before
    public void setUp() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        Settings.DOWNLOAD_REELS.save(true);
        Settings.DOWNLOAD_REEL_SONG.save(true);
    }

    @After
    public void tearDown() {
        Settings.DOWNLOAD_BUTTON_TICK.resetToDefault();
        Settings.DOWNLOAD_REEL_SONG.resetToDefault();
        Settings.DOWNLOAD_REELS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @Test
    public void aTapTicksOnlyWithTapFeedbackOn() {
        TickedImageView button = new TickedImageView(activity);
        button.setTag(new AudioPageSong.Marker(new Object()));
        AudioPageSong.tap(button);
        assertEquals("off at first", 0, button.ticks);

        Settings.DOWNLOAD_BUTTON_TICK.save(true);
        AudioPageSong.tap(button);
        assertEquals("a tap ticks even when the song hasn't loaded yet", 1, button.ticks);
        assertEquals(HapticFeedbackConstants.VIRTUAL_KEY, button.last);

        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        AudioPageSong.tap(button);
        assertEquals("paused, nothing", 1, button.ticks);
        PauseForTests.resume();

        Settings.DOWNLOAD_REEL_SONG.save(false);
        AudioPageSong.tap(button);
        assertEquals("an icon whose switch went off since does nothing", 1, button.ticks);
    }
}
