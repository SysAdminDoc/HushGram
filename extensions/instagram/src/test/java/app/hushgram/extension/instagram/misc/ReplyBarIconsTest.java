/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import android.graphics.Color;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** The reply bar under a reel you open in a chat gives its icons the picked color's light shade (#187). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ReplyBarIconsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.PURPLE);
        Settings.ACCENT_ICONS.save(true);
        HookStatus.clear();
    }

    @After
    public void restore() {
        Settings.ACCENT_COLOR.resetToDefault();
        Settings.ACCENT_HUE.resetToDefault();
        Settings.ACCENT_ICONS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** White icons over the media take the shade for a dark backdrop, a dimmed one keeps its alpha. */
    @Test
    public void whiteIconsTakeTheLightShade() {
        int icons = AccentTheme.replyBarIcons(Color.WHITE);
        assertNotEquals(Color.WHITE, icons);
        assertEquals(0xff, icons >>> 24);
        assertEquals("the light shade the bar icons take", AccentTheme.barIcons(Color.WHITE), icons);
        int dimmed = AccentTheme.replyBarIcons(0x80ffffff);
        assertEquals(0x80, dimmed >>> 24);
        assertEquals(icons & 0xffffff, dimmed & 0xffffff);
    }

    /** With Icons in the accent color off, no color picked or HushGram paused the icons stay white. */
    @Test
    public void offTheIconsStayWhite() {
        Settings.ACCENT_ICONS.save(false);
        assertEquals(Color.WHITE, AccentTheme.replyBarIcons(Color.WHITE));
        Settings.ACCENT_ICONS.save(true);
        Settings.ACCENT_HUE.save(AccentHue.BLUE);
        assertEquals(Color.WHITE, AccentTheme.replyBarIcons(Color.WHITE));
        Settings.ACCENT_HUE.save(AccentHue.PURPLE);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(Color.WHITE, AccentTheme.replyBarIcons(Color.WHITE));
    }

    /** A colored icon, such as a theme's own, stays as the chat's theme made it. */
    @Test
    public void aColoredIconStays() {
        assertEquals(0xffe1306c, AccentTheme.replyBarIcons(0xffe1306c));
    }
}
