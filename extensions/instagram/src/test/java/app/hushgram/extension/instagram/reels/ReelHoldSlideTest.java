/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Slide to change the hold speed (#990): while a reel's edge is held at 2x, a slide away from
 * Instagram's lock steps the speed through 2.5x and 3x every 48 dp, back down through 1.5x to 1.25x,
 * and never lets the lock take. A first move toward the lock leaves the hold to Instagram, so the lock
 * works. Off, paused, on an ad or failing, every distance goes back as Instagram measured it.
 *
 * <p>Runs on a 3x screen, so the distances the hook is handed are pixels, as Instagram's are.
 */
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "xxhdpi")
public class ReelHoldSlideTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** Stands in for Instagram's players and reels: the speeds set on each player, and which reels are ads. */
    private static final class FakeReels implements ReelSpeed.Player {
        final List<Float> set = new ArrayList<>();
        final Set<Object> ads = Collections.newSetFromMap(new IdentityHashMap<>());
        RuntimeException failure;
        RuntimeException adFailure;

        @Override
        public void setSpeed(Object player, float speed) {
            if (failure != null) throw failure;
            set.add(speed);
        }

        @Override
        public boolean ad(Object item) {
            if (adFailure != null) throw adFailure;
            return ads.contains(item);
        }
    }

    private FakeReels reels;

    @Before
    public void start() {
        ReelSpeed.forget();
        ReelHoldSlide.forget();
        reels = new FakeReels();
        ReelSpeed.access = reels;
        HookStatus.clear();
        Settings.SLIDE_HOLD_SPEED.save(true);
    }

    @After
    public void restore() {
        PauseForTests.resume();
        Settings.SLIDE_HOLD_SPEED.resetToDefault();
        Settings.KEEP_REEL_SPEED.resetToDefault();
        ReelSpeed.forget();
        ReelHoldSlide.forget();
        HookStatus.clear();
    }

    /** A reel plays, and you hold its edge: Instagram sets 2x through the controller, then keeps where the hold began. */
    private static void hold(Object item) {
        ReelSpeed.item(item);
        ReelSpeed.resuming(new Object());
        ReelSpeed.speedSet(2f);
        ReelHoldSlide.began();
    }

    private static void hold() {
        hold(new Object());
    }

    /** A move [dp] toward Instagram's lock (negative: away from it), in pixels as the hook gets it; what Instagram compares. */
    private static float move(float dp) {
        return ReelHoldSlide.slid(dp * ReelHoldSlide.density());
    }

    private static long stepped() {
        return HookStatus.count(FamilyNames.KEEP_REEL_SPEED, ReelHoldSlide.STEPPED);
    }

    @Test
    public void theSwitchStartsOffAndTheDistancesArePixels() {
        Settings.SLIDE_HOLD_SPEED.resetToDefault();
        assertEquals(Boolean.FALSE, Settings.SLIDE_HOLD_SPEED.defaultValue);
        assertEquals("an xxhdpi screen", 3f, ReelHoldSlide.density(), 0f);
    }

    @Test
    public void slidingUpStepsToTwoAndAHalfThenThree() {
        hold();
        assertEquals("a small move is Instagram's", -5f * 3, move(-5), 0f);
        assertEquals(ReelHoldSlide.UNDECIDED, ReelHoldSlide.mode());
        assertEquals("away from the lock, the hold is a slide", 0f, move(-12), 0f);
        assertEquals(ReelHoldSlide.SLIDING, ReelHoldSlide.mode());
        assertEquals("deciding sets nothing", List.of(), reels.set);
        assertEquals(0f, move(-47), 0f);
        assertEquals(List.of(), reels.set);
        assertEquals(0f, move(-48), 0f);
        assertEquals(List.of(2.5f), reels.set);
        assertEquals("the speed icon shows it", 2.5f, ReelSpeed.playing(), 0f);
        move(-60);
        assertEquals("one set per step", List.of(2.5f), reels.set);
        move(-96);
        assertEquals(List.of(2.5f, 3f), reels.set);
        assertEquals(3f, ReelSpeed.playing(), 0f);
        assertEquals(2, stepped());
        assertEquals("nothing is kept for the next reels", ReelSpeed.NORMAL, ReelSpeed.kept(), 0f);
    }

    @Test
    public void slidingBackDownStepsDownToTheFloor() {
        hold();
        move(-12);
        move(-100);
        reels.set.clear();
        move(-50);
        move(0);
        assertEquals("back where the hold began is 2x", List.of(2.5f, 2f), reels.set);
        assertEquals("down past the start still never reaches the lock", 0f, move(47), 0f);
        assertEquals(List.of(2.5f, 2f), reels.set);
        move(48);
        move(96);
        assertEquals(List.of(2.5f, 2f, 1.5f, 1.25f), reels.set);
        assertEquals(0f, move(500), 0f);
        assertEquals("1.25x is the floor", List.of(2.5f, 2f, 1.5f, 1.25f), reels.set);
        assertEquals(1.25f, ReelSpeed.playing(), 0f);
    }

    @Test
    public void threeIsTheCeiling() {
        hold();
        move(-12);
        assertEquals(0f, move(-1000), 0f);
        move(-2000);
        assertEquals("straight to 3x, and no further", List.of(3f), reels.set);
        assertEquals(1, stepped());
    }

    /** Letting go ends the hold the way Instagram ends it, and the next hold starts over at 2x. */
    @Test
    public void lettingGoPlaysAtNormalSpeedAndTheNextHoldStartsAtTwo() {
        hold();
        move(-12);
        move(-100);
        assertEquals(3f, ReelSpeed.playing(), 0f);
        // Instagram's release: its reset sets normal speed through the controller, and it logs the hold ended.
        ReelSpeed.speedSet(ReelSpeed.resetSpeed(1f));
        ReelSpeed.holdEnded();
        assertEquals(1f, ReelSpeed.playing(), 0f);
        assertEquals("nothing is kept", ReelSpeed.NORMAL, ReelSpeed.kept(), 0f);
        reels.set.clear();
        ReelSpeed.item(new Object());
        ReelSpeed.resuming(new Object());
        assertEquals("the next reel plays as Instagram plays it", List.of(), reels.set);

        hold();
        assertEquals(ReelHoldSlide.UNDECIDED, ReelHoldSlide.mode());
        move(-12);
        move(-48);
        assertEquals("a new hold steps from 2x again", List.of(2.5f), reels.set);
    }

    /** A first move toward the lock is Instagram's hold: every distance goes back as it was, so the lock takes and keeps 2x. */
    @Test
    public void theLockStillWorks() {
        hold();
        assertEquals(12f * 3, move(12), 0f);
        assertEquals(ReelHoldSlide.LOCKING, ReelHoldSlide.mode());
        assertEquals("past Instagram's lock distance too", 200f * 3, move(200), 0f);
        assertEquals("and back up, nothing changes the speed", -100f * 3, move(-100), 0f);
        assertEquals(List.of(), reels.set);
        // Instagram locks; Keep the reel speed keeps the 2x it set.
        ReelSpeed.lockedUp();
        assertEquals(2f, ReelSpeed.kept(), 0f);
        assertEquals(0, stepped());
    }

    @Test
    public void switchedOffTheHoldIsInstagrams() {
        Settings.SLIDE_HOLD_SPEED.save(false);
        hold();
        assertEquals(-12f * 3, move(-12), 0f);
        assertEquals(-200f * 3, move(-200), 0f);
        assertEquals(List.of(), reels.set);
        assertEquals(2f, ReelSpeed.playing(), 0f);
    }

    @Test
    public void pausedTheHoldIsInstagrams() {
        for (HushgramPause.Reason reason : new HushgramPause.Reason[] {
                HushgramPause.Reason.SWITCH, HushgramPause.Reason.CRASH_LOOP}) {
            PauseForTests.pause(reason);
            hold();
            assertEquals(reason.name(), -100f * 3, move(-100), 0f);
            PauseForTests.resume();
        }
        assertEquals(List.of(), reels.set);
    }

    @Test
    public void anAdIsNeverSlid() {
        Object ad = new Object();
        reels.ads.add(ad);
        hold(ad);
        assertEquals(-12f * 3, move(-12), 0f);
        assertEquals(ReelHoldSlide.LOCKING, ReelHoldSlide.mode());
        assertEquals(-100f * 3, move(-100), 0f);
        assertEquals(List.of(), reels.set);
        // An ad flag that can't be read counts as an ad.
        reels.adFailure = new IllegalStateException("the ad flag moved");
        hold();
        assertEquals(-12f * 3, move(-12), 0f);
        assertEquals(ReelHoldSlide.LOCKING, ReelHoldSlide.mode());
        assertEquals(List.of(), reels.set);
    }

    @Test
    public void aFailingSetterIsReportedAndTheHoldGoesBackToInstagram() {
        hold();
        move(-12);
        reels.failure = new IllegalStateException("the setter failed");
        assertEquals(-48f * 3, move(-48), 0f);
        assertEquals(ReelHoldSlide.LOCKING, ReelHoldSlide.mode());
        assertTrue(HookStatus.missing(FamilyNames.KEEP_REEL_SPEED).get(0)
                .startsWith("a working 'hold slide' hook (it threw "));
    }

    @Test
    public void withoutAReelNothingIsSet() {
        ReelHoldSlide.began();
        move(-12);
        assertEquals(0f, move(-48), 0f);
        assertEquals(List.of(), reels.set);
        assertEquals(0, stepped());
    }
}
