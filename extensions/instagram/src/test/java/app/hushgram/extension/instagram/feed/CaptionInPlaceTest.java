/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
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
 * on, and for the reels' captions while Open captions on the reel is. Stories and the comments sheet keep
 * Instagram's answer, and so does everything with the switches off or HushGram paused. Everything here goes
 * through the hook the patch calls.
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
        Settings.REEL_CAPTION_IN_PLACE.resetToDefault();
        HookStatus.clear();
    }

    @After
    public void restore() {
        Settings.FEED_CAPTION_IN_PLACE.resetToDefault();
        Settings.REEL_CAPTION_IN_PLACE.resetToDefault();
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

    /**
     * Stories, the comments sheet and the ads have no feed's caption listener up, so a forced yes could go
     * unheard, and the reels go by their own switch, off here.
     */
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
        }, () -> true));
        String missing = HookStatus.missing(FamilyNames.EXPAND_CAPTIONS).toString();
        assertTrue(missing, missing.contains(CaptionInPlace.HOOK));
    }

    /**
     * Open captions on the reel: the reel caption tap's delegate, which opens the caption sheet, goes
     * away for the reels' captions with the switch on, so Instagram opens and shortens the caption in
     * place. Off to start, and everywhere else, paused or thrown, Instagram's delegate stays.
     */
    @Test
    public void onReelsTheCaptionTapLosesTheSheetsDelegate() {
        Object delegate = new Object();
        assertEquals(Boolean.FALSE, Settings.REEL_CAPTION_IN_PLACE.defaultValue);
        assertFalse("needs no restart", Settings.REEL_CAPTION_IN_PLACE.rebootApp);
        assertSame("off to start", delegate, CaptionInPlace.reelDelegate(Surface.CLIPS_VIEWER, delegate));

        Settings.REEL_CAPTION_IN_PLACE.save(true);
        assertNull(CaptionInPlace.reelDelegate(Surface.CLIPS_VIEWER, delegate));
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(CaptionInPlace.COUNT_REEL));
        for (Surface surface : new Surface[]{Surface.MAIN_FEED, Surface.STORY_VIEWER, Surface.COMMENTS_VIEW, Surface.AD_PREVIEW}) {
            assertSame(surface.name(), delegate, CaptionInPlace.reelDelegate(surface, delegate));
        }
        assertNull("none stays none", CaptionInPlace.reelDelegate(Surface.MAIN_FEED, null));
        assertFalse("the feed's switch is apart", CaptionInPlace.inPlace(Surface.MAIN_FEED, 0));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame("paused", delegate, CaptionInPlace.reelDelegate(Surface.CLIPS_VIEWER, delegate));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        assertSame("thrown", delegate, CaptionInPlace.reelDelegateWith(Surface.CLIPS_VIEWER, delegate, () -> {
            throw new IllegalStateException("boom");
        }));
        String missing = HookStatus.missing(FamilyNames.EXPAND_CAPTIONS).toString();
        assertTrue(missing, missing.contains(CaptionInPlace.REEL_HOOK));
    }

    /**
     * Discussion #1168, S22 pass 7: most of the Reels viewer's caption pieces hand the reel caption tap no
     * surface, so "more" on a reel still opened the comments sheet with the switch on. Only reels reach
     * that method, so a missing surface counts as a reel's and loses the sheet's delegate too.
     */
    @Test
    public void aReelCaptionWithNoSurfaceStaysOnTheReel() {
        Object delegate = new Object();
        assertSame("off to start", delegate, CaptionInPlace.reelDelegate(null, delegate));

        Settings.REEL_CAPTION_IN_PLACE.save(true);
        assertNull("no surface is a reel's", CaptionInPlace.reelDelegate(null, delegate));
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(CaptionInPlace.COUNT_REEL));
        assertSame("another surface keeps the sheet", delegate, CaptionInPlace.reelDelegate(Surface.MAIN_FEED, delegate));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame("paused", delegate, CaptionInPlace.reelDelegate(null, delegate));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    /**
     * Discussion #1168, S22 pass 8: the Reels viewer also draws its caption with the feed's spans, whose
     * "more" goes through the feed's caption tap and then the event the caption's screen hears, never the
     * reel caption tap, so it still opened the caption sheet. With Open captions on the reel on, the reels
     * answer yes at the feed's tap and the screen's own delegate takes the reel's where the event is heard.
     */
    @Test
    public void theFeedsSpansOnAReelStayOnTheReel() {
        Object delegate = new Object();
        Object own = new Object();
        assertFalse("off to start", CaptionInPlace.inPlace(Surface.CLIPS_VIEWER, 0));
        assertSame("off to start", delegate, CaptionInPlace.reelEventDelegate(Surface.CLIPS_VIEWER, delegate, own));

        Settings.REEL_CAPTION_IN_PLACE.save(true);
        assertTrue(CaptionInPlace.inPlace(Surface.CLIPS_VIEWER, 0));
        assertFalse("the feed's switch is apart", CaptionInPlace.inPlace(Surface.MAIN_FEED, 0));
        assertSame(own, CaptionInPlace.reelEventDelegate(Surface.CLIPS_VIEWER, delegate, own));
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(CaptionInPlace.COUNT_REEL));
        for (Surface surface : new Surface[]{Surface.MAIN_FEED, Surface.STORY_VIEWER, Surface.COMMENTS_VIEW, Surface.AD_PREVIEW}) {
            assertFalse(surface.name(), CaptionInPlace.inPlace(surface, 0));
            assertSame(surface.name(), delegate, CaptionInPlace.reelEventDelegate(surface, delegate, own));
        }
        assertSame("no surface stays Instagram's", delegate, CaptionInPlace.reelEventDelegate(null, delegate, own));
        assertSame("the screen's own stays", own, CaptionInPlace.reelEventDelegate(Surface.CLIPS_VIEWER, own, own));
        assertSame("nothing to swap in", delegate, CaptionInPlace.reelEventDelegate(Surface.CLIPS_VIEWER, delegate, null));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", CaptionInPlace.inPlace(Surface.CLIPS_VIEWER, 0));
        assertSame("paused", delegate, CaptionInPlace.reelEventDelegate(Surface.CLIPS_VIEWER, delegate, own));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        assertSame("thrown", delegate, CaptionInPlace.reelEventDelegateWith(Surface.CLIPS_VIEWER, delegate, own, () -> {
            throw new IllegalStateException("boom");
        }));
        String missing = HookStatus.missing(FamilyNames.EXPAND_CAPTIONS).toString();
        assertTrue(missing, missing.contains(CaptionInPlace.EVENT_HOOK));
    }
}
