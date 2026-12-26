/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/** Hide captions (#395): the caption host of a post and of a reel go, the rest of the post stays. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class HideCaptionsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private ActivityController<Activity> controller;
    private Activity activity;
    private LinearLayout screen;
    private View postCaption;
    private View reelCaption;
    private TextView author;
    private View actions;

    @Before
    public void prepare() {
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = controller.get();
        HideCaptions.hider().resetForTests();
        int postId = View.generateViewId();
        int reelId = View.generateViewId();
        HideCaptions.hider().idForTests(activity, HideCaptions.POST_CAPTION, postId);
        HideCaptions.hider().idForTests(activity, HideCaptions.REEL_CAPTION, reelId);

        screen = new LinearLayout(activity);
        screen.setOrientation(LinearLayout.VERTICAL);
        author = new TextView(activity);
        actions = new View(activity);
        postCaption = new View(activity);
        postCaption.setId(postId);
        reelCaption = new View(activity);
        reelCaption.setId(reelId);
        screen.addView(author);
        screen.addView(actions);
        screen.addView(postCaption);
        screen.addView(reelCaption);
        FrameLayout root = new FrameLayout(activity);
        root.addView(screen);
        activity.setContentView(root);
        shadowOf(Looper.getMainLooper()).idle();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.HIDE_CAPTIONS.resetToDefault();
        Settings.HIDE_REEL_CAPTIONS.resetToDefault();
        Settings.REEL_CAPTION_IN_COMMENTS.resetToDefault();
        HookStatus.clear();
    }

    @After
    public void restore() {
        HideCaptions.hider().resetForTests();
        Settings.HIDE_CAPTIONS.resetToDefault();
        Settings.HIDE_REEL_CAPTIONS.resetToDefault();
        Settings.REEL_CAPTION_IN_COMMENTS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    private static Bundle fromReels() {
        Bundle arguments = new Bundle();
        arguments.putBoolean(HideCaptions.IS_REELS_VIEWER, true);
        return arguments;
    }

    /** A reel's comments, opened from the Reels viewer, start with its caption once the switch is on (#893). */
    @Test
    public void aReelsCommentsStartWithItsCaptionWithTheSwitchOn() {
        assertEquals("off to start", 0, HideCaptions.captionAsComment(fromReels()));

        Settings.REEL_CAPTION_IN_COMMENTS.save(true);

        assertEquals(1, HideCaptions.captionAsComment(fromReels()));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(HideCaptions.COUNT_CAPTION_IN_COMMENTS + " 1"));
        assertTrue(HookStatus.missing(FamilyNames.HIDE_CAPTIONS).toString(),
                HookStatus.missing(FamilyNames.HIDE_CAPTIONS).isEmpty());
    }

    /** A post's comments and Instagram's own yes are left as Instagram has them, with the switch on or off. */
    @Test
    public void otherCommentsKeepInstagramsAnswer() {
        Bundle shown = new Bundle();
        shown.putBoolean(HideCaptions.SHOW_CAPTION_AS_COMMENT, true);
        assertEquals("Instagram's own yes, the switch off", 1, HideCaptions.captionAsComment(shown));

        Settings.REEL_CAPTION_IN_COMMENTS.save(true);

        assertEquals("Instagram's own yes", 1, HideCaptions.captionAsComment(shown));
        assertEquals("not from the Reels viewer", 0, HideCaptions.captionAsComment(new Bundle()));
        assertEquals("no arguments", 0, HideCaptions.captionAsComment(null));
        String report = HookStatus.report().toString();
        assertFalse(report, report.contains(HideCaptions.COUNT_CAPTION_IN_COMMENTS));
    }

    @Test
    public void pausedOrUnreadyAReelsCommentsKeepInstagramsAnswer() {
        Settings.REEL_CAPTION_IN_COMMENTS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", 0, HideCaptions.captionAsComment(fromReels()));

        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertEquals("unready", 0, HideCaptions.captionAsComment(fromReels())));

        assertEquals("on again once resumed and ready", 1, HideCaptions.captionAsComment(fromReels()));
    }

    /** #991: paused, a comments sheet keeps Instagram's own answer, yes or no, without a debug line per sheet. */
    @Test
    public void pausedACommentsSheetIsInstagramsAndNotLogged() {
        Settings.REEL_CAPTION_IN_COMMENTS.save(true);
        BaseSettings.DEBUG.save(true);
        LogBufferManager.clearLogBuffer();
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try {
            assertEquals("Instagram's no", 0, HideCaptions.captionAsComment(fromReels()));
            Bundle stockYes = fromReels();
            stockYes.putBoolean(HideCaptions.SHOW_CAPTION_AS_COMMENT, true);
            assertEquals("Instagram's yes", 1, HideCaptions.captionAsComment(stockYes));
        } finally {
            BaseSettings.DEBUG.resetToDefault();
        }
        String log = LogBufferManager.buildExportText();
        assertFalse(log, log.contains("Comments sheet"));
    }

    /** #920: the sheet's debug line says whether the caption goes at the top as the sheet is told, the switch's yes included. */
    @Test
    public void theSheetsLineSaysTheAnswerItGets() {
        BaseSettings.DEBUG.save(true);
        try {
            LogBufferManager.clearLogBuffer();
            assertEquals(0, HideCaptions.captionAsComment(fromReels()));
            String off = LogBufferManager.buildExportText();
            assertTrue(off, off.contains("Comments sheet: from the Reels viewer true, caption at the top false"));

            Settings.REEL_CAPTION_IN_COMMENTS.save(true);
            LogBufferManager.clearLogBuffer();
            assertEquals(1, HideCaptions.captionAsComment(fromReels()));
            String on = LogBufferManager.buildExportText();
            assertTrue(on, on.contains("Comments sheet: from the Reels viewer true, caption at the top true"));
            assertFalse(on, on.contains("caption at the top false"));
        } finally {
            BaseSettings.DEBUG.resetToDefault();
        }
    }

    private boolean frame() {
        return screen.getViewTreeObserver().dispatchOnPreDraw();
    }

    @Test
    public void theSwitchStartsOff() {
        assertEquals(Boolean.FALSE, Settings.HIDE_CAPTIONS.defaultValue);
    }

    @Test
    public void offToStartLeavesCaptionsAlone() {
        HideCaptions.hider().watch(activity);

        assertFalse(HideCaptions.hider().listeningForTests(activity));
        assertFalse(frame());
        assertEquals(View.VISIBLE, postCaption.getVisibility());
        assertEquals(View.VISIBLE, reelCaption.getVisibility());
    }

    @Test
    public void onHidesBothCaptionsAndLeavesTheRest() {
        Settings.HIDE_CAPTIONS.save(true);

        HideCaptions.hider().watch(activity);

        assertTrue("the frame that would show them is canceled", frame());
        assertEquals(View.GONE, postCaption.getVisibility());
        assertEquals(View.GONE, reelCaption.getVisibility());
        assertEquals("the author stays", View.VISIBLE, author.getVisibility());
        assertEquals("the buttons stay", View.VISIBLE, actions.getVisibility());
        assertEquals("nothing is taken out", 4, screen.getChildCount());
        assertTrue(HookStatus.missing(FamilyNames.HIDE_CAPTIONS).toString(),
                HookStatus.missing(FamilyNames.HIDE_CAPTIONS).isEmpty());
    }

    @Test
    public void aCaptionInstagramShowsAgainIsHiddenBeforeTheFrame() {
        Settings.HIDE_CAPTIONS.save(true);
        HideCaptions.hider().watch(activity);
        frame();

        postCaption.setVisibility(View.VISIBLE);
        assertTrue(frame());

        assertEquals(View.GONE, postCaption.getVisibility());
    }

    @Test
    public void flippingItOffStopsHidingAndAReboundCaptionStays() {
        Settings.HIDE_CAPTIONS.save(true);
        HideCaptions.hider().watch(activity);
        frame();

        Settings.HIDE_CAPTIONS.save(false);
        frame();
        reelCaption.setVisibility(View.VISIBLE);

        assertFalse("no longer listening after the next frame", frame());
        assertEquals(View.VISIBLE, reelCaption.getVisibility());
    }

    @Test
    public void pausedReadsAsOff() {
        Settings.HIDE_CAPTIONS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);

        HideCaptions.hider().watch(activity);

        assertFalse(HideCaptions.hider().listeningForTests(activity));
        assertEquals(View.VISIBLE, postCaption.getVisibility());
        assertEquals(View.VISIBLE, reelCaption.getVisibility());
    }

    /** 453's feed caption is a component with no view: its render asks, and each yes is counted. */
    @Test
    public void withTheSwitchOnAFeedCaptionIsLeftOutAndCounted() {
        Settings.HIDE_CAPTIONS.save(true);

        assertTrue(HideCaptions.hideFeedCaption());
        assertTrue(HideCaptions.hideFeedCaption());

        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(HideCaptions.COUNT_HIDDEN + " 2"));
        assertTrue(HookStatus.missing(FamilyNames.HIDE_CAPTIONS).toString(),
                HookStatus.missing(FamilyNames.HIDE_CAPTIONS).isEmpty());
    }

    @Test
    public void offPausedAndUnreadyDrawTheFeedCaption() {
        assertFalse("off to start", HideCaptions.hideFeedCaption());

        Settings.HIDE_CAPTIONS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", HideCaptions.hideFeedCaption());

        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertFalse("unready", HideCaptions.hideFeedCaption()));

        assertTrue("on again once resumed and ready", HideCaptions.hideFeedCaption());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(HideCaptions.COUNT_HIDDEN + " 1"));
    }

    /**
     * A reel's caption render asks too (#680), so a hidden caption leaves no room under the username;
     * off, paused or unready it draws as Instagram does.
     */
    @Test
    public void aReelCaptionFollowsTheSwitchAtItsRender() {
        assertFalse("off to start", HideCaptions.hideReelCaption());

        Settings.HIDE_CAPTIONS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", HideCaptions.hideReelCaption());

        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertFalse("unready", HideCaptions.hideReelCaption()));

        assertTrue(HideCaptions.hideReelCaption());
        assertTrue(HideCaptions.hideReelCaption());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(HideCaptions.COUNT_HIDDEN + " 2"));
        assertTrue(HookStatus.missing(FamilyNames.HIDE_CAPTIONS).toString(),
                HookStatus.missing(FamilyNames.HIDE_CAPTIONS).isEmpty());
    }

    @Test
    public void theReelsSwitchStartsOffAndNeedsNoRestart() {
        assertEquals(Boolean.FALSE, Settings.HIDE_REEL_CAPTIONS.defaultValue);
        assertFalse(Settings.HIDE_REEL_CAPTIONS.rebootApp);
    }

    /** Hide captions on reels (#893) answers a reel's caption render, and a feed post's caption still draws. */
    @Test
    public void theReelsSwitchLeavesOutOnlyTheReelCaptionAtItsRender() {
        Settings.HIDE_REEL_CAPTIONS.save(true);

        assertTrue(HideCaptions.hideReelCaption());
        assertFalse("a feed post keeps its caption", HideCaptions.hideFeedCaption());

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", HideCaptions.hideReelCaption());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertFalse("unready", HideCaptions.hideReelCaption()));
    }

    /** With the reels switch alone, the reel's caption host goes and the post's stays. */
    @Test
    public void theReelsSwitchHidesTheReelCaptionHostAndLeavesThePosts() {
        Settings.HIDE_REEL_CAPTIONS.save(true);

        HideCaptions.hider().watch(activity);

        assertTrue("the frame that would show it is canceled", frame());
        assertEquals(View.GONE, reelCaption.getVisibility());
        assertEquals("a feed post keeps its caption", View.VISIBLE, postCaption.getVisibility());
        assertEquals(View.VISIBLE, author.getVisibility());
    }

    /**
     * Turning Hide captions off while the reels switch stays on lets a post's caption go back to
     * Instagram: shown again, it isn't hidden before the next frame, and the reel's stays hidden.
     */
    @Test
    public void turningTheFeedSwitchOffLeavesOnlyReelsHidden() {
        Settings.HIDE_CAPTIONS.save(true);
        Settings.HIDE_REEL_CAPTIONS.save(true);
        HideCaptions.hider().watch(activity);
        frame();
        assertEquals(View.GONE, postCaption.getVisibility());

        Settings.HIDE_CAPTIONS.save(false);
        postCaption.setVisibility(View.VISIBLE);
        reelCaption.setVisibility(View.VISIBLE);
        frame();

        assertEquals("the post's caption is let go", View.VISIBLE, postCaption.getVisibility());
        assertEquals("the reel's stays hidden", View.GONE, reelCaption.getVisibility());
    }
}
