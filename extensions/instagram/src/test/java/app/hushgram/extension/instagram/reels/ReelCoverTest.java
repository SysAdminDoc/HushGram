/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * #740: the reel video binder hands each reel's cover over right after it decides whether the cover goes on
 * top of the video. With Hide the cover before a reel plays on, a visible cover under its video turns
 * invisible, and a cover HushGram hid comes back once the switch is off or the cover goes on top.
 */
@RunWith(RobolectricTestRunner.class)
public class ReelCoverTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private static final int UNDER = 0;
    private static final int ON_TOP = 1;

    private View cover;

    @Before
    public void prepare() {
        Settings.HIDE_REEL_COVER.resetToDefault();
        BaseSettings.PAUSED.save(false);
        ReelCover.HIDDEN.clear();
        cover = new View(RuntimeEnvironment.getApplication());
    }

    @After
    public void restore() {
        Settings.HIDE_REEL_COVER.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ReelCover.HIDDEN.clear();
    }

    @Test
    public void offLeavesTheCoverAsInstagramSetIt() {
        ReelCover.bound(cover, UNDER);
        assertEquals(View.VISIBLE, cover.getVisibility());
        assertTrue(ReelCover.HIDDEN.isEmpty());
    }

    @Test
    public void onHidesACoverUnderItsVideoAndKeepsItsRoom() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(cover, UNDER);
        assertEquals("invisible, so the frame lays out the same", View.INVISIBLE, cover.getVisibility());
        assertTrue(ReelCover.HIDDEN.containsKey(cover));
    }

    @Test
    public void aCoverOnTopIsThePictureAndStays() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(cover, ON_TOP);
        assertEquals(View.VISIBLE, cover.getVisibility());
        assertTrue(ReelCover.HIDDEN.isEmpty());
    }

    @Test
    public void aCoverInstagramAlreadyHidStaysAsItIs() {
        Settings.HIDE_REEL_COVER.save(true);
        cover.setVisibility(View.GONE);
        ReelCover.bound(cover, UNDER);
        assertEquals(View.GONE, cover.getVisibility());
        assertTrue("not ours to bring back", ReelCover.HIDDEN.isEmpty());
    }

    @Test
    public void aHiddenCoverComesBackOnTheNextBindOnceTheSwitchIsOff() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(cover, UNDER);
        Settings.HIDE_REEL_COVER.save(false);
        ReelCover.bound(cover, UNDER);
        assertEquals(View.VISIBLE, cover.getVisibility());
        assertFalse(ReelCover.HIDDEN.containsKey(cover));
    }

    @Test
    public void aHiddenCoverComesBackWhenItsReelPutsItOnTop() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(cover, UNDER);
        ReelCover.bound(cover, ON_TOP);
        assertEquals("the holder's next reel puts its cover on top", View.VISIBLE, cover.getVisibility());
        assertFalse(ReelCover.HIDDEN.containsKey(cover));
    }

    @Test
    public void aHiddenCoverInstagramMovedOnIsLeftAlone() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(cover, UNDER);
        // The video's first frame arrived and Instagram took the cover out itself.
        cover.setVisibility(View.GONE);
        Settings.HIDE_REEL_COVER.save(false);
        ReelCover.bound(cover, UNDER);
        assertEquals(View.GONE, cover.getVisibility());
        assertFalse(ReelCover.HIDDEN.containsKey(cover));
    }

    @Test
    public void pausedHushGramShowsTheCover() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(cover, UNDER);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try {
            ReelCover.bound(cover, UNDER);
            assertEquals(View.VISIBLE, cover.getVisibility());
        } finally {
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
        }
    }

    @Test
    public void aMissingCoverIsNothing() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(null, UNDER);
        assertTrue(ReelCover.HIDDEN.isEmpty());
    }
}
