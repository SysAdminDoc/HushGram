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
 * Hide hashtags in captions (#771): the caption Instagram is about to put after the author's name loses
 * its hashtags on the surfaces whose switch is on. A trailing block of tags goes whole, a tag inside a
 * sentence goes with the space before it, mentions and links stay, and a caption of nothing but tags
 * shows nothing. Everything here goes through the hook the patch calls.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37)
public class CaptionHashtagsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** Stands in for Instagram's surface enum, whose constants keep these names. */
    private enum Surface {
        MAIN_FEED, EXPLORE_FEED, CLIPS_VIEWER, CLIPS_REMIX_ATTRIBUTION_FEED, STORY_VIEWER, COMMENTS_VIEW
    }

    private static final char NO_BREAK_SPACE = (char) 0x00A0;
    private static final char E_ACUTE = (char) 0x00E9;

    @Before
    public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.HIDE_FEED_HASHTAGS.resetToDefault();
        Settings.HIDE_REEL_HASHTAGS.resetToDefault();
        HookStatus.clear();
    }

    @After
    public void restore() {
        Settings.HIDE_FEED_HASHTAGS.resetToDefault();
        Settings.HIDE_REEL_HASHTAGS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    private static String feed(String text) {
        return CaptionHashtags.caption(Surface.MAIN_FEED, text);
    }

    @Test
    public void bothSwitchesStartOffAndLeaveCaptionsAlone() {
        assertEquals(Boolean.FALSE, Settings.HIDE_FEED_HASHTAGS.defaultValue);
        assertEquals(Boolean.FALSE, Settings.HIDE_REEL_HASHTAGS.defaultValue);
        String text = "Lovely day #sun #beach";
        assertSame(text, feed(text));
        assertSame(text, CaptionHashtags.caption(Surface.CLIPS_VIEWER, text));
        assertTrue(HookStatus.report().toString(), !HookStatus.report().toString().contains(CaptionHashtags.COUNT_STRIPPED));
    }

    @Test
    public void aTrailingBlockGoesWholeAndAnInlineTagTakesItsSpace() {
        Settings.HIDE_FEED_HASHTAGS.save(true);
        assertEquals("Lovely day", feed("Lovely day #sun #beach"));
        assertEquals("Lovely day", feed("Lovely day\n\n#sun #beach #fun"));
        assertEquals("Lovely day.", feed("Lovely day. #sun"));
        assertEquals("Went to the today", feed("Went to the #beach today"));
        assertEquals("to last summer", feed("#tbt to last summer"));
        assertEquals("line one\nline three", feed("line one\n#a #b\nline three"));
        assertEquals("after", feed("#one#two after"));
        assertEquals("a long walk, then home", feed("a long walk #hiking, then home"));
        assertEquals("Caf" + E_ACUTE, feed("Caf" + E_ACUTE + " #" + E_ACUTE + "t" + E_ACUTE));
        assertEquals("ok", feed("ok" + NO_BREAK_SPACE + "#tag"));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(CaptionHashtags.COUNT_STRIPPED));
        assertTrue(HookStatus.missing(FamilyNames.EXPAND_CAPTIONS).toString(),
                HookStatus.missing(FamilyNames.EXPAND_CAPTIONS).isEmpty());
    }

    @Test
    public void mentionsLinksAndNumbersStay() {
        Settings.HIDE_FEED_HASHTAGS.save(true);
        assertEquals("Thanks @friend for this", feed("Thanks @friend for this #tbt"));
        for (String kept : new String[]{
                "Link: https://example.com/#top and more",
                "Room#1 and #2024",
                "We're #1",
                "a # on its own",
                "no tags here at all",
                "@friend@other"}) {
            assertSame(kept, feed(kept));
        }
        assertNull(feed(null));
        assertEquals("", feed(""));
    }

    @Test
    public void aCaptionOfOnlyTagsShowsNothing() {
        Settings.HIDE_FEED_HASHTAGS.save(true);
        assertEquals("", feed("#only #tags"));
        assertEquals("", feed("  #only\n#tags  "));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(CaptionHashtags.COUNT_EMPTIED));
        assertFalse(report, report.contains(CaptionHashtags.COUNT_STRIPPED));
    }

    @Test
    public void eachSwitchCoversItsOwnSurfaces() {
        String text = "Sunset #sky";
        Settings.HIDE_REEL_HASHTAGS.save(true);
        assertEquals("Sunset", CaptionHashtags.caption(Surface.CLIPS_VIEWER, text));
        assertEquals("Sunset", CaptionHashtags.caption(Surface.CLIPS_REMIX_ATTRIBUTION_FEED, text));
        assertSame("the feed switch is still off", text, feed(text));

        Settings.HIDE_REEL_HASHTAGS.save(false);
        Settings.HIDE_FEED_HASHTAGS.save(true);
        assertEquals("Sunset", feed(text));
        assertEquals("Sunset", CaptionHashtags.caption(Surface.EXPLORE_FEED, text));
        assertSame("the reels switch is off", text, CaptionHashtags.caption(Surface.CLIPS_VIEWER, text));

        Settings.HIDE_REEL_HASHTAGS.save(true);
        assertSame("stories keep their tags", text, CaptionHashtags.caption(Surface.STORY_VIEWER, text));
        assertSame(text, CaptionHashtags.caption(Surface.COMMENTS_VIEW, text));
        assertSame("no surface to read", text, CaptionHashtags.caption("MAIN_FEED", text));
        assertSame(text, CaptionHashtags.caption(null, text));
    }

    @Test
    public void pausedOrUnreadyLeavesTheCaption() {
        Settings.HIDE_FEED_HASHTAGS.save(true);
        String text = "Sunset #sky";
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame("paused", text, feed(text));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertSame("unready", text, feed(text)));
        assertEquals("Sunset", feed(text));
    }

    @Test
    public void aThrowLeavesTheCaptionAndIsRecorded() {
        String text = "Sunset #sky";
        assertSame(text, CaptionHashtags.captionWith(Surface.MAIN_FEED, text, () -> {
            throw new IllegalStateException("broken");
        }, () -> false));
        String missing = HookStatus.missing(FamilyNames.EXPAND_CAPTIONS).toString();
        assertTrue(missing, missing.contains(CaptionHashtags.HOOK));
    }
}
