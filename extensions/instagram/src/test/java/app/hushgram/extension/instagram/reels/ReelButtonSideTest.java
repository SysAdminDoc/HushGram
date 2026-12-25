/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Reel buttons on the left: which windows it applies to, and what turns it off. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class ReelButtonSideTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @After public void tearDown() {
        Settings.REEL_BUTTON_SIDE.resetToDefault();
        Settings.REEL_BUTTONS_IN_A_ROW.resetToDefault();
        PauseForTests.resume();
    }

    @Test @Config(qualifiers = "sw800dp") public void offLeavesTheButtonsAlone() {
        assertEquals(ReelButtonSideChoice.OFF, Settings.REEL_BUTTON_SIDE.get());
        assertFalse(ReelButtonSide.left());
        assertFalse(ReelButtonSide.otherGutter(0));
        assertTrue(ReelButtonSide.otherGutter(1));
    }

    @Test @Config(qualifiers = "sw599dp") public void largeScreensLeavesOutAPhone() {
        Settings.REEL_BUTTON_SIDE.save(ReelButtonSideChoice.LARGE_SCREENS);
        assertFalse(ReelButtonSide.left());
    }

    @Test @Config(qualifiers = "sw600dp") public void largeScreensTakesATabletOrAnUnfoldedFoldable() {
        Settings.REEL_BUTTON_SIDE.save(ReelButtonSideChoice.LARGE_SCREENS);
        assertTrue(ReelButtonSide.left());
        assertTrue(ReelButtonSide.otherGutter(0));
    }

    @Test @Config(qualifiers = "sw360dp") public void alwaysTakesAPhone() {
        Settings.REEL_BUTTON_SIDE.save(ReelButtonSideChoice.ALWAYS);
        assertTrue(ReelButtonSide.left());
    }

    @Test @Config(qualifiers = "ar-ldrtl-sw800dp") public void rightToLeftAlreadyHasThemOnTheLeft() {
        Settings.REEL_BUTTON_SIDE.save(ReelButtonSideChoice.ALWAYS);
        assertFalse(ReelButtonSide.left());
        assertTrue(ReelButtonSide.otherGutter(1));
    }

    @Test @Config(qualifiers = "sw800dp") public void buttonsInARowAndAPauseTurnItOff() {
        Settings.REEL_BUTTON_SIDE.save(ReelButtonSideChoice.ALWAYS);
        Settings.REEL_BUTTONS_IN_A_ROW.save(true);
        assertFalse(ReelButtonSide.left());
        Settings.REEL_BUTTONS_IN_A_ROW.save(false);
        assertTrue(ReelButtonSide.left());
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(ReelButtonSide.left());
    }
}
