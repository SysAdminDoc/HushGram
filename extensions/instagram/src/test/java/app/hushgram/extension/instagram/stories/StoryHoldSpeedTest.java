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

import android.view.View;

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
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowLog;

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
    private static final int WIDTH = 1080;

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** The speeds handed to the player, in order. */
    private final List<Float> set = new ArrayList<>();
    private final Object viewer = new Object();
    private final Object video = new Object();
    private final Object photo = new Object();
    private final Object ad = new Object();
    /** A reel shared to a story: on 457 a posted story whose media is a video, like any other video story. */
    private final Object reshare = new Object();
    /** A live story, whose media type is LIVE: the kind 457's hold handler sets up its scrubber for. */
    private final Object live = new Object();
    /** A story whose media type isn't known. */
    private final Object untyped = new Object();
    private boolean refuse;
    /** How many times the viewer's resume was asked for. */
    private int resumed;

    /** Stands in for Instagram's MediaType, an enum the extension reads by name. */
    private enum Type { VIDEO, PHOTO, LIVE }

    private class Fake implements StoryHoldSpeed.Access {
        @Override
        public Object mediaType(Object item) {
            if (item == video || item == reshare || item == ad) return Type.VIDEO;
            if (item == photo) return Type.PHOTO;
            if (item == live) return Type.LIVE;
            return null;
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

        @Override
        public boolean resume(Object of) {
            assertSame(viewer, of);
            resumed++;
            return true;
        }

        @Override
        public View view(Object of) {
            assertSame(viewer, of);
            return storyView;
        }
    }

    /** The viewer's view a hold is measured against: 1080 pixels wide, from the screen's left edge. */
    private View storyView;

    @Before
    public void prepare() {
        StoryHoldSpeed.resetForTests();
        StorySpeed.resetForTests();
        StoryHoldSpeed.access = new Fake();
        storyView = new View(RuntimeEnvironment.getApplication());
        storyView.layout(0, 0, WIDTH, 1920);
        Settings.HOLD_STORY_FAST.resetToDefault();
        Settings.HOLD_STORY_FAST_SIDES.resetToDefault();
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
        Settings.HOLD_STORY_FAST_SIDES.resetToDefault();
        BaseSettings.DEBUG.resetToDefault();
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

    /** The same, with the finger [x] pixels across the screen handed over first, as the handler starts. */
    private boolean holdAt(Object item, float x) {
        StoryHoldSpeed.touched(x);
        return hold(item);
    }

    private static boolean logged(String text) {
        for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.contains(text)) return true;
        }
        return false;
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
        assertTrue(StoryHoldSpeed.scrubber(true));
        assertFalse("a story of another kind still gets none", StoryHoldSpeed.scrubber(false));
    }

    @Test
    public void aHeldVideoPlaysAt2xAndLettingGoPutsNormalSpeedBack() {
        Settings.HOLD_STORY_FAST.save(true);
        assertTrue(hold(video));
        assertEquals(Arrays.asList(2f), set);
        // While it plays fast the handler sets up no scrubber, so letting go doesn't seek back.
        assertFalse(StoryHoldSpeed.scrubber(true));
        StoryHoldSpeed.released();
        assertEquals(Arrays.asList(2f, 1f), set);
        assertTrue(StoryHoldSpeed.scrubber(true));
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
        assertTrue(StoryHoldSpeed.scrubber(true));
    }

    @Test
    public void aSpeedThePlayerDidNotTakePauses() {
        Settings.HOLD_STORY_FAST.save(true);
        refuse = true;
        assertFalse(hold(video));
        assertTrue(StoryHoldSpeed.scrubber(true));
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
        assertTrue(StoryHoldSpeed.scrubber(true));
    }

    /** A reader that throws pauses the story and is reported, never thrown into Instagram. */
    @Test
    public void aReaderThatThrowsPausesTheStory() {
        Settings.HOLD_STORY_FAST.save(true);
        StoryHoldSpeed.access = new Fake() {
            @Override
            public Object mediaType(Object item) {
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
        assertNull(StoryHoldSpeedReader.mediaType(video));
        assertFalse(StoryHoldSpeedReader.resume(viewer));
        assertNull(StoryHoldSpeedReader.view(viewer));
        assertFalse(hold(video));
    }

    /**
     * #967 on the S22: the finger going down pauses the story before the hold is known, so a hold
     * that plays at 2x plays the story again through the viewer's resume, a plain video story and a
     * reel shared to a story alike: both are posted stories whose media type is VIDEO.
     */
    @Test
    public void aHeldVideoOrReelReshareIsPlayedAgainAt2x() {
        Settings.HOLD_STORY_FAST.save(true);
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        assertTrue(hold(video));
        assertEquals("played again", 1, resumed);
        StoryHoldSpeed.released();
        assertTrue(logged("Story held: playing at 2.0x until it's let go (video)"));

        assertTrue("a reel shared to a story plays at 2x", hold(reshare));
        assertEquals(2, resumed);
        assertFalse("and sets up no scrubber", StoryHoldSpeed.scrubber(true));
        StoryHoldSpeed.released();
        assertEquals(Arrays.asList(2f, 1f, 2f, 1f), set);
        assertTrue(logged("Story held: playing at 2.0x until it's let go (video)"));
        assertFalse(logged("reel reshare"));
        assertTrue(statusLine(), statusLine().contains(StoryHoldSpeed.SPED + " 2"));
    }

    /** Only at the sides goes the same way on a reel shared to a story: the middle is Instagram's, the sides play at 2x. */
    @Test
    public void onlyAtTheSidesOnAReelReshare() {
        Settings.HOLD_STORY_FAST.save(true);
        Settings.HOLD_STORY_FAST_SIDES.save(true);
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        assertFalse(holdAt(reshare, WIDTH / 2f));
        assertEquals("the middle stays paused", 0, resumed);
        assertTrue(logged("Story held in the middle: left to Instagram (video)"));
        assertTrue(holdAt(reshare, 0f));
        StoryHoldSpeed.released();
        assertTrue(holdAt(reshare, WIDTH - 1));
        StoryHoldSpeed.released();
        assertEquals(2, resumed);
        assertEquals(Arrays.asList(2f, 1f, 2f, 1f), set);
    }

    /** Each hold left paused logs which check left it and what the story is, no ids, and is counted by reason. */
    @Test
    public void aHoldLeftPausedSaysWhichCheckAndWhatTheStoryIs() {
        Settings.HOLD_STORY_FAST.save(true);
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        assertFalse(hold(photo));
        assertFalse(hold(ad));
        assertFalse(hold(untyped));
        assertFalse("a live story isn't a video", hold(live));
        assertFalse("nothing handed over", StoryHoldSpeed.speeds(viewer));
        StoryHoldSpeed.story(video);
        assertFalse(StoryHoldSpeed.speeds(null));
        refuse = true;
        assertFalse(hold(reshare));
        assertEquals("none was played again", 0, resumed);
        assertEquals(Collections.emptyList(), set);

        assertTrue(logged("Story hold left paused: not a video (photo)"));
        assertTrue(logged("Story hold left paused: an ad (ad)"));
        assertTrue(logged("Story hold left paused: not a video (unknown)"));
        assertTrue(logged("Story hold left paused: not a video (unknown, live)"));
        assertTrue(logged("Story hold left paused: no story handed over (unknown)"));
        assertTrue(logged("Story hold left paused: no viewer (video)"));
        assertTrue(logged("Story hold left paused: the player didn't take the speed (video)"));
        String line = statusLine();
        assertTrue(line, line.contains(StoryHoldSpeed.GAVE_UP + StoryHoldSpeed.NOT_A_VIDEO + " 3"));
        assertTrue(line, line.contains(StoryHoldSpeed.GAVE_UP + StoryHoldSpeed.AN_AD + " 1"));
        assertTrue(line, line.contains(StoryHoldSpeed.GAVE_UP + StoryHoldSpeed.NO_STORY + " 1"));
        assertTrue(line, line.contains(StoryHoldSpeed.GAVE_UP + StoryHoldSpeed.NO_VIEWER + " 1"));
        assertTrue(line, line.contains(StoryHoldSpeed.GAVE_UP + StoryHoldSpeed.NO_PLAYER + " 1"));
    }

    /** With Hold for 2x off, or HushGram paused, a hold is Instagram's: nothing played, logged or counted. */
    @Test
    public void offOrPausedAHoldLogsAndCountsNothing() {
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        assertFalse(hold(video));
        assertFalse(hold(photo));
        Settings.HOLD_STORY_FAST.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(hold(video));
        assertFalse(hold(reshare));
        assertEquals(0, resumed);
        assertEquals(Collections.emptyList(), set);
        assertFalse(logged("Story hold"));
        assertFalse(statusLine(), statusLine().contains(StoryHoldSpeed.GAVE_UP));
    }

    /** Only at the sides starts off, sits under Hold for 2x on video stories and is read on every hold. */
    @Test
    public void onlyAtTheSidesStartsOffUnderHoldFor2x() {
        assertEquals(Boolean.FALSE, Settings.HOLD_STORY_FAST_SIDES.defaultValue);
        assertEquals(Collections.singletonList(Settings.HOLD_STORY_FAST), Settings.HOLD_STORY_FAST_SIDES.getParentSettings());
        assertFalse(Settings.HOLD_STORY_FAST_SIDES.rebootApp);
        Settings.HOLD_STORY_FAST.save(true);
        assertFalse(StoryHoldSpeed.sidesOnly());
        // Off, a hold on the middle plays at 2x as before.
        assertTrue(holdAt(video, WIDTH / 2f));
        assertEquals(Arrays.asList(2f), set);
    }

    /**
     * With Only at the sides on, a hold starting on the middle third, its edges included, is left to
     * Instagram's pause; one on the left or right third, out to the story's own edges, plays at 2x.
     */
    @Test
    public void onlyAtTheSidesLeavesTheMiddleThirdToInstagram() {
        Settings.HOLD_STORY_FAST.save(true);
        Settings.HOLD_STORY_FAST_SIDES.save(true);
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        assertTrue(StoryHoldSpeed.sidesOnly());

        for (float x : new float[]{WIDTH / 3f, WIDTH / 2f, WIDTH * 2f / 3f}) {
            assertFalse("x " + x + " pauses", holdAt(video, x));
            assertTrue("x " + x + " keeps Instagram's scrubber", StoryHoldSpeed.scrubber(true));
            StoryHoldSpeed.released();
        }
        assertEquals("nothing reached the player", Collections.emptyList(), set);
        assertTrue(statusLine(), statusLine().contains(StoryHoldSpeed.LEFT_MIDDLE));
        assertTrue("the diagnostics say which", logged("Story held in the middle: left to Instagram"));

        for (float x : new float[]{0f, WIDTH / 3f - 1, WIDTH * 2f / 3f + 1, WIDTH - 1}) {
            set.clear();
            assertTrue("x " + x + " plays at 2x", holdAt(video, x));
            assertFalse("x " + x + " sets up no scrubber", StoryHoldSpeed.scrubber(true));
            StoryHoldSpeed.released();
            assertEquals("x " + x, Arrays.asList(2f, 1f), set);
        }
        assertTrue(logged("Story held: playing at 2.0x until it's let go"));
    }

    /** The thirds are the same thirds in a right-to-left layout: left and right sides both play at 2x. */
    @Test
    public void aRightToLeftLayoutHasTheSameThirds() {
        Settings.HOLD_STORY_FAST.save(true);
        Settings.HOLD_STORY_FAST_SIDES.save(true);
        storyView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        assertTrue(holdAt(video, 0f));
        StoryHoldSpeed.released();
        assertFalse(holdAt(video, WIDTH / 3f));
        assertFalse(holdAt(video, WIDTH * 2f / 3f));
        assertTrue(holdAt(video, WIDTH - 1));
        StoryHoldSpeed.released();
        assertEquals(Arrays.asList(2f, 1f, 2f, 1f), set);
    }

    /** With Hold for 2x on video stories off, Only at the sides changes nothing: every hold pauses. */
    @Test
    public void withTheParentOffOnlyAtTheSidesDoesNothing() {
        Settings.HOLD_STORY_FAST_SIDES.save(true);
        assertFalse(StoryHoldSpeed.sidesOnly());
        assertFalse(holdAt(video, WIDTH / 2f));
        assertFalse(holdAt(video, 0f));
        assertEquals(Collections.emptyList(), set);
        assertFalse(statusLine(), statusLine().contains(StoryHoldSpeed.LEFT_MIDDLE));
    }

    /** A photo story pauses wherever it's held, as it does without the switch, and isn't counted as a middle hold. */
    @Test
    public void aPhotoStoryHeldAnywhereStillPauses() {
        Settings.HOLD_STORY_FAST.save(true);
        Settings.HOLD_STORY_FAST_SIDES.save(true);
        for (float x : new float[]{0f, WIDTH / 2f, WIDTH - 1}) {
            assertFalse("x " + x, holdAt(photo, x));
            assertFalse("x " + x, holdAt(ad, x));
        }
        assertEquals(Collections.emptyList(), set);
        assertFalse(statusLine(), statusLine().contains(StoryHoldSpeed.LEFT_MIDDLE));
    }

    /**
     * A hold whose place wasn't handed over, or whose story has no view yet, plays at 2x as without the
     * switch, and a place counts for one hold only.
     */
    @Test
    public void aPlaceOrViewThatIsNotKnownPlaysAt2x() {
        Settings.HOLD_STORY_FAST.save(true);
        Settings.HOLD_STORY_FAST_SIDES.save(true);
        assertFalse(holdAt(video, WIDTH / 2f));
        assertTrue("the middle's place was used up", hold(video));
        StoryHoldSpeed.released();
        storyView = null;
        assertTrue("no view", holdAt(video, WIDTH / 2f));
        StoryHoldSpeed.released();
        assertEquals(Arrays.asList(2f, 1f, 2f, 1f), set);
        assertFalse(StoryHoldSpeed.inMiddle(null, WIDTH / 2f));
        assertFalse(StoryHoldSpeed.inMiddle(new View(RuntimeEnvironment.getApplication()), 0f));
    }
}
