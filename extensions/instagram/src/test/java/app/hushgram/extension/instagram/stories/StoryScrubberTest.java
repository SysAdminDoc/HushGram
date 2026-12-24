/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * What the story viewer options' scrubber flag becomes (#1000): Instagram's own answer while the switch is
 * off, paused or unready, and yes while it's on. A yes from Instagram, a highlight's, is never turned down.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class StoryScrubberTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @After
    public void restore() {
        Settings.STORY_SCRUBBER.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @Test
    public void theSwitchStartsOff() {
        assertFalse(Settings.STORY_SCRUBBER.get());
    }

    /** Off, the stories row's options stay without the scrubber and a highlight's keep it. */
    @Test
    public void offKeepsInstagramsAnswer() {
        assertFalse(StoryScrubber.scrubber(0));
        assertTrue(StoryScrubber.scrubber(1));
        assertTrue(HookStatus.missing(FamilyNames.STORY_SEEK_BAR).toString(),
                HookStatus.missing(FamilyNames.STORY_SEEK_BAR).isEmpty());
    }

    /** On, every story the viewer opens offers the scrubber, and any non-zero register reads as yes. */
    @Test
    public void onOffersTheScrubberEverywhere() {
        Settings.STORY_SCRUBBER.save(true);
        assertTrue(StoryScrubber.scrubber(0));
        assertTrue(StoryScrubber.scrubber(1));
        assertTrue("a register typed as int", StoryScrubber.scrubber(0xFF));
    }

    /** Paused or before the settings are read, Instagram's answer stands. */
    @Test
    public void pausedAndUnreadyKeepInstagramsAnswer() {
        Settings.STORY_SCRUBBER.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", StoryScrubber.scrubber(0));
        assertTrue("paused, a highlight", StoryScrubber.scrubber(1));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertFalse("no context", StoryScrubber.scrubber(0)));
        SettingsContextRule.beforeThePauseIsDecided(() -> assertFalse("pause undecided", StoryScrubber.scrubber(0)));
    }

    /**
     * The binder's hide is skipped only for the reel it bound before, with the switch on (#1000), so a
     * profile's new stories keep the scrubber open while another person's reel still closes it.
     */
    @Test
    public void keepsTheScrubberOpenOnlyThroughTheSameReel() {
        StoryScrubber.reelCompared(1);
        assertFalse("off", StoryScrubber.keepShown());

        Settings.STORY_SCRUBBER.save(true);
        StoryScrubber.reelCompared(0);
        assertFalse("another reel", StoryScrubber.keepShown());
        StoryScrubber.reelCompared(1);
        assertTrue("the same reel", StoryScrubber.keepShown());
        assertFalse("one answer per comparison", StoryScrubber.keepShown());
    }
}
