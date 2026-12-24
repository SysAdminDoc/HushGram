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

    /** Stand-ins for the sides of a picture that turns between the photo and the avatar, as Instagram's ProfileCoinFlipView holds them. */
    private enum Side { AVATAR, PHOTO }

    /** Instagram's own names for a ring's states (0CZO on 457's 386314341). */
    private enum Ring {
        LIVE, UNSEEN_STORY, UNSEEN_CLOSE_FRIENDS_STORY, SEEN_STORY, SEEN_STORY_WITH_NEW_BADGE,
        NO_REELS, NO_REELS_WITH_NEW_BADGE, NO_REELS_WITH_PROFILE_PIC_CREATION_NUDGE_OVERLAY
    }

    /** The picture turning while someone taps it five times: three of the five land on the avatar. */
    private static final Side[] TURNS = {Side.AVATAR, Side.PHOTO, Side.AVATAR, Side.PHOTO, Side.AVATAR};

    /**
     * The tap as Instagram writes it (0CVO.A02 on 457's 386314341): the side showing goes through
     * the hook, and only the photo's side goes on to the ring's tap. Any other side opens the avatar
     * or the picture.
     */
    private static String tap(Side showing, Ring ring) {
        return ProfileRingTap.coinSide(showing, Side.PHOTO, ring) == Side.PHOTO ? "ring" : "avatar";
    }

    /** #823, a fourth time: off, every tap that lands on the avatar opens it, about 3 in 5 as reported. */
    @Test public void offATurningPictureOpensTheAvatarWheneverItShows() {
        int avatar = 0;
        for (Side showing : TURNS) if (tap(showing, Ring.UNSEEN_STORY).equals("avatar")) avatar++;
        assertEquals(3, avatar);
        assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains(ProfileRingTap.COUNT_AVATAR_SIDE));
    }

    @Test public void onATurningPictureOpensTheStoryOnEveryTap() {
        Settings.RING_TAP_OPENS_STORY.save(true);
        for (Side showing : TURNS) assertEquals(showing + " showing", "ring", tap(showing, Ring.UNSEEN_STORY));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(ProfileRingTap.COUNT_AVATAR_SIDE + " 3"));
    }

    @Test public void onEveryRingWithAStoryOrALiveGoesToTheRingsTap() {
        Settings.RING_TAP_OPENS_STORY.save(true);
        Ring[] withStory = {Ring.LIVE, Ring.UNSEEN_STORY, Ring.UNSEEN_CLOSE_FRIENDS_STORY, Ring.SEEN_STORY, Ring.SEEN_STORY_WITH_NEW_BADGE};
        for (Ring ring : withStory) assertSame(ring.name(), Side.PHOTO, ProfileRingTap.coinSide(Side.AVATAR, Side.PHOTO, ring));
    }

    @Test public void onAPictureWithNoStoryKeepsTheAvatar() {
        Settings.RING_TAP_OPENS_STORY.save(true);
        Ring[] noStory = {Ring.NO_REELS, Ring.NO_REELS_WITH_NEW_BADGE, Ring.NO_REELS_WITH_PROFILE_PIC_CREATION_NUDGE_OVERLAY};
        for (Ring ring : noStory) assertSame(ring.name(), Side.AVATAR, ProfileRingTap.coinSide(Side.AVATAR, Side.PHOTO, ring));
        assertSame("no state is Instagram's", Side.AVATAR, ProfileRingTap.coinSide(Side.AVATAR, Side.PHOTO, null));
        assertSame("a state that isn't one of Instagram's is Instagram's", Side.AVATAR, ProfileRingTap.coinSide(Side.AVATAR, Side.PHOTO, "UNSEEN_STORY"));
        assertSame("no photo's side to send it to", Side.AVATAR, ProfileRingTap.coinSide(Side.AVATAR, null, Ring.UNSEEN_STORY));
        assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains(ProfileRingTap.COUNT_AVATAR_SIDE));
    }

    @Test public void onThePhotosSideIsLeftAlone() {
        Settings.RING_TAP_OPENS_STORY.save(true);
        assertSame(Side.PHOTO, ProfileRingTap.coinSide(Side.PHOTO, Side.PHOTO, Ring.UNSEEN_STORY));
        assertSame(Side.PHOTO, ProfileRingTap.coinSide(Side.PHOTO, Side.PHOTO, Ring.NO_REELS));
        assertFalse(HookStatus.report().toString(), HookStatus.report().toString().contains(ProfileRingTap.COUNT_AVATAR_SIDE));
    }

    @Test public void pausedATurningPictureOpensTheAvatar() {
        Settings.RING_TAP_OPENS_STORY.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(Side.AVATAR, ProfileRingTap.coinSide(Side.AVATAR, Side.PHOTO, Ring.UNSEEN_STORY));
    }

    /** A stand-in for Instagram's profile header (0BG0 on 460's 386614099), holding its ring's state. */
    private static final class Header {
        final Ring ring;

        Header(Ring ring) {
            this.ring = ring;
        }
    }

    /**
     * #823, a fifth time: the turning picture's tap holds the header from the profile's first draw,
     * before the profile loaded, so it reads no story and opens the picture on either side. With the
     * switch on it reads the account's newest header and goes on to the story; off, it keeps its own.
     */
    @Test public void aTurningPictureReadsTheAccountsNewestHeader() {
        Header first = new Header(Ring.NO_REELS);
        ProfileRingTap.coinBound("1823", first);
        Header loaded = new Header(Ring.UNSEEN_STORY);
        ProfileRingTap.coinBound("1823", loaded);
        ProfileRingTap.coinBound("2000", new Header(Ring.NO_REELS));
        assertSame("off, the tap keeps the header it holds", first, ProfileRingTap.coinHeader("1823", first));

        Settings.RING_TAP_OPENS_STORY.save(true);
        Header read = (Header) ProfileRingTap.coinHeader("1823", first);
        assertSame("on, the account's newest", loaded, read);
        assertEquals("ring", tap(Side.AVATAR, read.ring));
        assertSame("the photo's side goes on to the ring's tap with it too", Side.PHOTO, ProfileRingTap.coinSide(Side.PHOTO, Side.PHOTO, read.ring));
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(ProfileRingTap.COUNT_NEWER_HEADER + " 1"));
        assertSame("an account with no header kept keeps its own", first, ProfileRingTap.coinHeader("3000", first));
        assertSame("no id keeps its own", first, ProfileRingTap.coinHeader(null, first));
        ProfileRingTap.coinBound("1823", "not a header");
        assertSame("a kept header of another kind keeps its own", first, ProfileRingTap.coinHeader("1823", first));

        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        ProfileRingTap.coinBound("1823", loaded);
        assertSame("paused, the tap keeps the header it holds", first, ProfileRingTap.coinHeader("1823", first));
    }
}
