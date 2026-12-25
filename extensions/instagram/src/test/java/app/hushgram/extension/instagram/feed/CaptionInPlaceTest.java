/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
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
 * Open captions on the post (discussion #1168): the caption tap's first boolean, which picks the caption
 * opened on the post over the comments sheet, becomes true for the feeds' captions while the switch is
 * on. Reels, stories and the comments sheet keep Instagram's answer, and so does everything with the
 * switch off or HushGram paused. Everything here goes through the hook the patch calls.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37)
public class CaptionInPlaceTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** Stands in for Instagram's surface enum, whose constants keep these names. */
    private enum Surface {
        MAIN_FEED, MEDIA_CONTEXTUAL_FEED, SAVE_FEED, EXPLORE_FEED, CLIPS_VIEWER, STORY_VIEWER, COMMENTS_VIEW, AD_PREVIEW
    }

    @Before
    public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.FEED_CAPTION_IN_PLACE.resetToDefault();
        HookStatus.clear();
    }

    @After
    public void restore() {
        Settings.FEED_CAPTION_IN_PLACE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @Test
    public void offToStartEveryTapKeepsInstagramsAnswer() {
        assertEquals(Boolean.FALSE, Settings.FEED_CAPTION_IN_PLACE.defaultValue);
        assertFalse("needs no restart", Settings.FEED_CAPTION_IN_PLACE.rebootApp);
        for (Surface surface : Surface.values()) {
            assertFalse(surface.name(), CaptionInPlace.inPlace(surface, 0));
            assertTrue(surface.name(), CaptionInPlace.inPlace(surface, 1));
        }
        assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains(CaptionInPlace.COUNT_OPENED));
    }

    @Test
    public void onTheFeedsOpenTheCaptionOnThePost() {
        Settings.FEED_CAPTION_IN_PLACE.save(true);
        for (Surface surface : new Surface[]{Surface.MAIN_FEED, Surface.MEDIA_CONTEXTUAL_FEED, Surface.SAVE_FEED, Surface.EXPLORE_FEED}) {
            assertTrue(surface.name(), CaptionInPlace.inPlace(surface, 0));
            assertTrue(surface.name(), CaptionInPlace.inPlace(surface, 1));
        }
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(CaptionInPlace.COUNT_OPENED));
        assertTrue(HookStatus.missing(FamilyNames.EXPAND_CAPTIONS).toString(),
                HookStatus.missing(FamilyNames.EXPAND_CAPTIONS).isEmpty());
    }

    /** Reels, stories, the comments sheet and the ads have no feed's caption listener up, so a forced yes could go unheard. */
    @Test
    public void everywhereElseKeepsInstagramsAnswer() {
        Settings.FEED_CAPTION_IN_PLACE.save(true);
        for (Surface surface : new Surface[]{Surface.CLIPS_VIEWER, Surface.STORY_VIEWER, Surface.COMMENTS_VIEW, Surface.AD_PREVIEW}) {
            assertFalse(surface.name(), CaptionInPlace.inPlace(surface, 0));
            assertTrue(surface.name(), CaptionInPlace.inPlace(surface, 1));
        }
        assertFalse("no surface to read", CaptionInPlace.inPlace(null, 0));
        assertFalse("not an enum", CaptionInPlace.inPlace("MAIN_FEED", 0));
        assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains(CaptionInPlace.COUNT_OPENED));
    }

    @Test
    public void pausedOrUnreadyKeepsInstagramsAnswer() {
        Settings.FEED_CAPTION_IN_PLACE.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", CaptionInPlace.inPlace(Surface.MAIN_FEED, 0));
        assertTrue(CaptionInPlace.inPlace(Surface.MAIN_FEED, 1));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertFalse("unready", CaptionInPlace.inPlace(Surface.MAIN_FEED, 0)));
        assertTrue(CaptionInPlace.inPlace(Surface.MAIN_FEED, 0));
    }

    @Test
    public void aSwitchThatThrowsKeepsInstagramsAnswer() {
        assertFalse(CaptionInPlace.inPlaceWith(Surface.MAIN_FEED, 0, () -> {
            throw new IllegalStateException("boom");
        }));
        String missing = HookStatus.missing(FamilyNames.EXPAND_CAPTIONS).toString();
        assertTrue(missing, missing.contains(CaptionInPlace.HOOK));
    }
}
