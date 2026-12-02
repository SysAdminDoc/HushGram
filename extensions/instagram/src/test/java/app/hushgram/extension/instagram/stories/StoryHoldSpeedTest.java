/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Hold for 2x on video stories (#967): a hold on a video story plays it at 2x instead of pausing it and
 * letting go puts its speed back, while a photo, an ad, the switch off or HushGram paused leave the
 * pause as it is.
 */
@RunWith(RobolectricTestRunner.class)
public class StoryHoldSpeedTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** The speeds handed to the player, in order. */
    private final List<Float> set = new ArrayList<>();
    private final Object viewer = new Object();
    private final Object video = new Object();
    private final Object photo = new Object();
    private final Object ad = new Object();
    private boolean refuse;

    private class Fake implements StoryHoldSpeed.Access {
        @Override
        public boolean video(Object item) {
            return item == video || item == ad;
        }

        @Override
        public boolean ad(Object item) {
            return item == ad;
        }

        @Override
        public boolean setSpeed(Object to, float speed) {
            assertSame(viewer, to);
            if (refuse) return false;
            set.add(speed);
            return true;
        }
    }

    @Before
    public void prepare() {
        StoryHoldSpeed.resetForTests();
        StorySpeed.resetForTests();
        StoryHoldSpeed.access = new Fake();
        Settings.HOLD_STORY_FAST.resetToDefault();
        Settings.STORY_SPEED_BUTTON.resetToDefault();
        Settings.STORY_SPEED_IN_MENU.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @After
    public void restore() {
        StoryHoldSpeed.resetForTests();
        StorySpeed.resetForTests();
        Settings.HOLD_STORY_FAST.resetToDefault();
        Settings.STORY_SPEED_BUTTON.resetToDefault();
        Settings.STORY_SPEED_IN_MENU.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** What the hold handler does: hands over the story, then asks whether to skip the pause. */
    private boolean hold(Object item) {
        StoryHoldSpeed.story(item);
        return StoryHoldSpeed.speeds(viewer);
    }

    private static String statusLine() {
        for (String line : HookStatus.report()) {
            if (line.startsWith(FamilyNames.STORY_SPEED + ":")) return line;
        }
        return "";
    }

    @Test
    public void theSwitchStartsOffAndOffAHoldPauses() {
        assertEquals(Boolean.FALSE, Settings.HOLD_STORY_FAST.defaultValue);
        assertFalse(hold(video));
        StoryHoldSpeed.released();
        assertEquals(Collections.emptyList(), set);
        Integer type = 7;
        assertSame(type, StoryHoldSpeed.scrubber(type));
    }

    @Test
    public void aHeldVideoPlaysAt2xAndLettingGoPutsNormalSpeedBack() {
        Settings.HOLD_STORY_FAST.save(true);
        assertTrue(hold(video));
        assertEquals(Arrays.asList(2f), set);
        // While it plays fast the handler sets up no scrubber, so letting go doesn't seek back.
        assertNull(StoryHoldSpeed.scrubber(7));
        StoryHoldSpeed.released();
        assertEquals(Arrays.asList(2f, 1f), set);
        assertEquals(7, StoryHoldSpeed.scrubber(7));
        // A second finger-up changes nothing.
        StoryHoldSpeed.released();
        assertEquals(Arrays.asList(2f, 1f), set);
        assertTrue(statusLine(), statusLine().contains(StoryHoldSpeed.SPED));
    }

    @Test
    public void lettingGoPutsBackTheSpeedTheStoryMenuKept() {
        Settings.HOLD_STORY_FAST.save(true);
        Settings.STORY_SPEED_IN_MENU.save(true);
        StorySpeed.menuInBuildForTests = true;
        StorySpeed.picked(1.5f);
        assertTrue(hold(video));
        StoryHoldSpeed.released();
        assertEquals(Arrays.asList(2f, 1.5f), set);
    }

    @Test
    public void photosAndAdsStillPause() {
        Settings.HOLD_STORY_FAST.save(true);
        assertFalse(hold(photo));
        assertFalse(hold(ad));
        StoryHoldSpeed.released();
        assertEquals(Collections.emptyList(), set);
        assertEquals(7, StoryHoldSpeed.scrubber(7));
    }

    @Test
    public void aSpeedThePlayerDidNotTakePauses() {
        Settings.HOLD_STORY_FAST.save(true);
        refuse = true;
        assertFalse(hold(video));
        assertEquals(7, StoryHoldSpeed.scrubber(7));
    }

    @Test
    public void pausedHushGramLeavesTheHoldAlone() {
        Settings.HOLD_STORY_FAST.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(hold(video));
        assertEquals(Collections.emptyList(), set);
    }

    /** The story handed over counts for one ask only: an ask with nothing handed over pauses. */
    @Test
    public void aStoryIsUsedOnce() {
        Settings.HOLD_STORY_FAST.save(true);
        assertTrue(hold(video));
        StoryHoldSpeed.released();
        assertFalse(StoryHoldSpeed.speeds(viewer));
        assertFalse(StoryHoldSpeed.speeds(null));
        assertEquals(Arrays.asList(2f, 1f), set);
    }

    /** A hold whose finger-up never came gets its speed back on the next hold before anything else. */
    @Test
    public void aMissedFingerUpIsMadeUpOnTheNextHold() {
        Settings.HOLD_STORY_FAST.save(true);
        assertTrue(hold(video));
        assertFalse(hold(photo));
        assertEquals(Arrays.asList(2f, 1f), set);
        assertEquals(7, StoryHoldSpeed.scrubber(7));
    }

    /** A reader that throws pauses the story and is reported, never thrown into Instagram. */
    @Test
    public void aReaderThatThrowsPausesTheStory() {
        Settings.HOLD_STORY_FAST.save(true);
        StoryHoldSpeed.access = new Fake() {
            @Override
            public boolean video(Object item) {
                throw new IllegalStateException("moved");
            }
        };
        assertFalse(hold(video));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains("IllegalStateException"));
    }

    /** Unpatched, the reader answers no video, so a hold pauses. */
    @Test
    public void theUnpatchedReaderSeesNoVideo() {
        Settings.HOLD_STORY_FAST.save(true);
        StoryHoldSpeed.access = StoryHoldSpeed.PATCHED;
        assertFalse(StoryHoldSpeedReader.video(video));
        assertFalse(hold(video));
    }
}
