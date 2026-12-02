/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Hide Follow on stories' header line switches (#866): the camera credit and See translation each leave a story's
 * header only with their own switch, which starts off, and never while paused. Every other line
 * stays, Meta AI's credit included, which has its own switch.
 */
@RunWith(RobolectricTestRunner.class)
public class StoryHeaderLinesTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** Stands in for Instagram's ReelHeaderAttributionType, by the constant names 457 gives it. */
    enum HeaderLine {
        APP_ATTRIBUTION, CAMERA_FORMAT_ATTRIBUTION, CANVAS_ATTRIBUTION, EFFECT_ATTRIBUTION, META_AI_ATTRIBUTION,
        MUSIC_ATTRIBUTION, TRANSLATION_ATTRIBUTION
    }

    @After public void restore() {
        PauseForTests.resume();
        Settings.HIDE_STORY_CAMERA_CREDIT.resetToDefault();
        Settings.HIDE_STORY_APP_CREDIT.resetToDefault();
        Settings.HIDE_STORY_TRANSLATION.resetToDefault();
    }

    @Test public void bothStartOffAndEveryLineStays() {
        assertFalse(Settings.HIDE_STORY_CAMERA_CREDIT.get());
        assertFalse(Settings.HIDE_STORY_APP_CREDIT.get());
        assertFalse(Settings.HIDE_STORY_TRANSLATION.get());
        for (HeaderLine line : HeaderLine.values()) assertFalse(line + " stays", StoryHeaderLines.hide(line));
    }

    @Test public void theCameraCreditFollowsItsOwnSwitch() {
        Settings.HIDE_STORY_CAMERA_CREDIT.save(true);
        assertTrue(StoryHeaderLines.hide(HeaderLine.EFFECT_ATTRIBUTION));
        for (HeaderLine other : HeaderLine.values()) {
            if (other != HeaderLine.EFFECT_ATTRIBUTION) assertFalse(other + " stays", StoryHeaderLines.hide(other));
        }
    }

    /** #570: Made with Edits on a story is the app credit line, APP_ATTRIBUTION. */
    @Test public void theAppCreditFollowsItsOwnSwitch() {
        Settings.HIDE_STORY_APP_CREDIT.save(true);
        assertTrue(StoryHeaderLines.hide(HeaderLine.APP_ATTRIBUTION));
        for (HeaderLine other : HeaderLine.values()) {
            if (other != HeaderLine.APP_ATTRIBUTION) assertFalse(other + " stays", StoryHeaderLines.hide(other));
        }
        Settings.HIDE_STORY_APP_CREDIT.save(false);
        assertFalse("off again, the next story has it", StoryHeaderLines.hide(HeaderLine.APP_ATTRIBUTION));
    }

    @Test public void seeTranslationFollowsItsOwnSwitch() {
        Settings.HIDE_STORY_TRANSLATION.save(true);
        assertTrue(StoryHeaderLines.hide(HeaderLine.TRANSLATION_ATTRIBUTION));
        for (HeaderLine other : HeaderLine.values()) {
            if (other != HeaderLine.TRANSLATION_ATTRIBUTION) assertFalse(other + " stays", StoryHeaderLines.hide(other));
        }
    }

    @Test public void pausedOrNotAKindInstagramDecides() {
        Settings.HIDE_STORY_CAMERA_CREDIT.save(true);
        Settings.HIDE_STORY_TRANSLATION.save(true);
        Settings.HIDE_STORY_APP_CREDIT.save(true);
        assertFalse("a name that isn't a kind", StoryHeaderLines.hide("TRANSLATION_ATTRIBUTION"));
        assertFalse(StoryHeaderLines.hide(null));
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", StoryHeaderLines.hide(HeaderLine.EFFECT_ATTRIBUTION));
        assertFalse("paused", StoryHeaderLines.hide(HeaderLine.TRANSLATION_ATTRIBUTION));
        assertFalse("paused", StoryHeaderLines.hide(HeaderLine.APP_ATTRIBUTION));
    }
}
