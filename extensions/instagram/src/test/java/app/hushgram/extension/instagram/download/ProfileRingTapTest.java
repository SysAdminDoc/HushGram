/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.Collections;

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
 * A story ring opens the story (#823): the patch passes the profile picture tap's read of
 * Instagram's flag for looking up the account's story first through {@link ProfileRingTap#storyFirst}.
 * Off or paused, Instagram's answer stands; on, the answer is yes, so a tap on a ringed picture
 * opens the story Instagram holds instead of the picture.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ProfileRingTapTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @Before public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HookStatus.clear();
    }

    @After public void restore() {
        Settings.RING_TAP_OPENS_STORY.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @Test public void theSwitchStartsOff() {
        assertFalse(Settings.RING_TAP_OPENS_STORY.get());
        assertEquals("hushgram_ring_tap_opens_story", Settings.RING_TAP_OPENS_STORY.key);
    }

    @Test public void offInstagramsAnswerStands() {
        assertFalse("Instagram's no stays no", ProfileRingTap.storyFirst(0));
        assertTrue("Instagram's yes stays yes", ProfileRingTap.storyFirst(1));
        assertEquals(Collections.singletonList(FamilyNames.PROFILE_PICTURE + ": invoked 2, 0 found, 0 missing"),
                HookStatus.report());
    }

    @Test public void onTheTapLooksForTheStoryFirst() {
        Settings.RING_TAP_OPENS_STORY.save(true);
        assertTrue("Instagram's no becomes a look for the story", ProfileRingTap.storyFirst(0));
        assertTrue(ProfileRingTap.storyFirst(1));
        assertEquals(Collections.singletonList(FamilyNames.PROFILE_PICTURE
                        + ": invoked 2, 0 found, 0 missing. Counted: " + ProfileRingTap.COUNT_STORY_FIRST + " 1"),
                HookStatus.report());
    }

    @Test public void anyNonZeroIsInstagramsYes() {
        assertTrue(ProfileRingTap.storyFirst(-1));
        assertTrue(ProfileRingTap.storyFirst(2));
    }

    @Test public void theSwitchTakesEffectAtTheNextTap() {
        Settings.RING_TAP_OPENS_STORY.save(true);
        assertTrue(ProfileRingTap.storyFirst(0));
        Settings.RING_TAP_OPENS_STORY.save(false);
        assertFalse("off again, the next tap is Instagram's", ProfileRingTap.storyFirst(0));
    }

    @Test public void offAStoryWithNothingLoadedStillShowsThePicture() {
        assertTrue("Instagram's yes stays yes", ProfileRingTap.nothingLoaded(1));
        assertFalse("a loaded story opens as it always did", ProfileRingTap.nothingLoaded(0));
    }

    /** #823 again: for an account you don't follow, the store's story has nothing loaded yet. On, it opens and loads. */
    @Test public void onAStoryWithNothingLoadedOpens() {
        Settings.RING_TAP_OPENS_STORY.save(true);
        assertFalse("Instagram's yes becomes a no, so the story opens", ProfileRingTap.nothingLoaded(1));
        assertFalse(ProfileRingTap.nothingLoaded(-1));
        assertFalse("a loaded story opens as it always did", ProfileRingTap.nothingLoaded(0));
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(ProfileRingTap.COUNT_NOT_LOADED + " 2"));
    }

    @Test public void pausedAStoryWithNothingLoadedStillShowsThePicture() {
        Settings.RING_TAP_OPENS_STORY.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue(ProfileRingTap.nothingLoaded(1));
    }

    /** #823, a live ring: Instagram compares the state with its own LIVE object, as the tap does. */
    @Test public void offALiveRingStillShowsThePicture() {
        Integer live = Integer.valueOf(0);
        assertSame("the tap's test sees LIVE and shows the picture", live, ProfileRingTap.liveRing(live, live));
        assertFalse(ProfileRingTap.lookForLive());
        assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains(ProfileRingTap.COUNT_LIVE_RING));
    }

    @Test public void onALiveRingLooksForTheLive() {
        Settings.RING_TAP_OPENS_STORY.save(true);
        Integer live = Integer.valueOf(0);
        assertNull("nothing the state can match, so the tap looks in the store", ProfileRingTap.liveRing(live, live));
        assertTrue("the store's empty look becomes a look for the live", ProfileRingTap.lookForLive());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(ProfileRingTap.COUNT_LIVE_RING + " 1"));
        assertTrue(report, report.contains(ProfileRingTap.COUNT_LOOKED_FOR_LIVE + " 1"));
    }

    @Test public void onEveryOtherRingKeepsInstagramsTest() {
        Settings.RING_TAP_OPENS_STORY.save(true);
        Integer live = Integer.valueOf(0);
        Integer seen = Integer.valueOf(3);
        assertSame("a ring that isn't live goes on as it did", live, ProfileRingTap.liveRing(seen, live));
        assertSame("a missing state is Instagram's", live, ProfileRingTap.liveRing(null, live));
    }

    @Test public void pausedALiveRingStillShowsThePicture() {
        Settings.RING_TAP_OPENS_STORY.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        Integer live = Integer.valueOf(0);
        assertSame(live, ProfileRingTap.liveRing(live, live));
        assertFalse(ProfileRingTap.lookForLive());
    }

    @Test public void pausedInstagramsAnswerStands() {
        Settings.RING_TAP_OPENS_STORY.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(ProfileRingTap.storyFirst(0));
        assertTrue(ProfileRingTap.storyFirst(1));
    }
}
