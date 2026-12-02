/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import app.hushgram.extension.instagram.media.PausedIconForTests;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Control the reel above comments (#665): with a reel's comments open, a tap on the reel above them
 * pauses or plays it and is kept, so the sheet stays, and a hold plays it at 2x until it's let go of.
 * Instagram's own answers stand for every other tap, and off, paused or failing, every tap is
 * Instagram's.
 */
@RunWith(RobolectricTestRunner.class)
public class ReelAboveCommentsTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** Where the reel shows above the sheet, on the screen. */
    private static final Rect REEL = new Rect(100, 50, 600, 400);

    /** Stands in for Instagram's sheet and Reels player: whether the reel plays, and every call made on it. */
    private static final class FakeSheet implements ReelAboveComments.Sheet {
        final Object controller = new Object();
        final List<String> calls = new ArrayList<>();
        boolean open = true;
        Rect reel = new Rect(REEL);
        boolean hasController = true;
        int playing = 1;
        RuntimeException failure;

        @Override
        public boolean open(Object manager) {
            if (failure != null) throw failure;
            return open;
        }

        @Override
        public Rect reel(Object manager) {
            return reel == null ? null : new Rect(reel);
        }

        @Override
        public Object controller(Object manager) {
            return hasController ? controller : null;
        }

        @Override
        public int playing(Object controller) {
            return playing;
        }

        @Override
        public void pause(Object controller) {
            calls.add("pause");
            playing = 0;
        }

        @Override
        public void resume(Object controller) {
            calls.add("resume");
            playing = 1;
        }

        @Override
        public void speed(Object controller, float speed) {
            calls.add("speed " + speed);
        }

        /** The window root the paused icon goes over, none unless a test puts one in. */
        View host;

        @Override
        public View host(Object manager) {
            return host;
        }

        /** The reel view and Instagram's sound button over the sheet, none unless a test puts them in. */
        View media;
        View sound;

        @Override
        public View media(Object manager) {
            return media;
        }

        @Override
        public View sound(Object manager) {
            if (failure != null) throw failure;
            return sound;
        }

        /** Where the layout put the sheet's top, in the reel's parent, none unless a test puts one in, and the bottom sheet's room. */
        int top = -1;
        int room = 1000;

        @Override
        public int top(Object manager) {
            return top;
        }

        @Override
        public int room(Object bottomSheet) {
            return room;
        }

        @Override
        public void move(Object bottomSheet, float ratio) {
            calls.add("move " + ratio);
        }
    }

    /** A parent that keeps its children where a test lays them out, as Instagram's Litho hosts do. */
    private static final class Host extends ViewGroup {
        Host(Context context) {
            super(context);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        }
    }

    private FakeSheet sheet;
    private Object manager;
    private Activity activity;
    private long clock;

    @Before
    public void start() {
        ReelAboveComments.forget();
        ReelSpeed.forget();
        sheet = new FakeSheet();
        ReelAboveComments.access = sheet;
        manager = new Object();
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        clock = 1_000L;
        HookStatus.clear();
        Settings.REEL_ABOVE_COMMENTS.save(true);
        ReelAboveComments.sheetMoved(manager, 300);
    }

    @After
    public void restore() {
        PauseForTests.resume();
        Settings.REEL_ABOVE_COMMENTS.resetToDefault();
        Settings.SOUND_BUTTON_ON_REEL.resetToDefault();
        Settings.COMMENTS_UNDER_REEL.resetToDefault();
        ReelAboveComments.forget();
        ReelSpeed.forget();
        HookStatus.clear();
    }

    private MotionEvent event(long down, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, clock, action, x, y, 0);
        clock += 10;
        return event;
    }

    /** A tap as Instagram's detector confirms it, with Instagram's own answer [handled]: 1 when it's kept. */
    private int tap(int handled, float x, float y) {
        long down = clock;
        MotionEvent confirmed = event(down, MotionEvent.ACTION_UP, x, y);
        return ReelAboveComments.tapped(handled, manager, confirmed) ? 1 : 0;
    }

    private long down(float x, float y) {
        long down = clock;
        ReelAboveComments.touch(activity, event(down, MotionEvent.ACTION_DOWN, x, y));
        return down;
    }

    private void waitHold() {
        ShadowLooper.idleMainLooper(ViewConfiguration.getLongPressTimeout() + 50L, TimeUnit.MILLISECONDS);
    }

    private static String statusLine() {
        for (String line : HookStatus.report()) {
            if (line.startsWith(FamilyNames.REEL_ABOVE_COMMENTS + ":")) return line;
        }
        return null;
    }

    @Test
    public void aTapOnTheReelPausesThenPlaysItAndKeepsTheSheet() {
        assertEquals("a tap on a playing reel isn't kept", 1, tap(0, 300, 200));
        assertEquals(List.of("pause"), sheet.calls);
        assertEquals("a tap on a paused reel isn't kept", 1, tap(0, 300, 200));
        assertEquals(List.of("pause", "resume"), sheet.calls);
        assertTrue(statusLine(), String.join("\n", HookStatus.report()).contains(ReelAboveComments.TAPPED));
    }

    /**
     * #926: a tap that pauses the reel shows Instagram's paused icon in the middle of the reel, over the window, and
     * the tap that plays it takes it away. A reel that plays again by itself, or a sheet that closes, takes it away
     * before the next frame.
     */
    @Test
    public void aPauseShowsThePausedIconOverTheReelUntilItPlays() {
        View root = activity.getWindow().getDecorView();
        sheet.host = root;
        int[] at = new int[2];
        root.getLocationOnScreen(at);

        tap(0, 300, 200);
        Drawable icon = PausedIconForTests.showing();
        assertNotNull("the pause shows the icon", icon);
        assertEquals("in the middle of the reel", REEL.centerX() - at[0], icon.getBounds().centerX());
        assertEquals("in the middle of the reel", REEL.centerY() - at[1], icon.getBounds().centerY());
        tap(0, 300, 200);
        assertNull("the play takes it away", PausedIconForTests.showing());

        tap(0, 300, 200);
        assertNotNull(PausedIconForTests.showing());
        sheet.reel = new Rect(100, 50, 600, 300);
        root.getViewTreeObserver().dispatchOnPreDraw();
        assertEquals("it follows the reel as the sheet moves", 175 - at[1], PausedIconForTests.showing().getBounds().centerY());
        sheet.playing = 1;
        root.getViewTreeObserver().dispatchOnPreDraw();
        assertNull("a reel playing again by itself takes it away", PausedIconForTests.showing());

        sheet.playing = 1;
        tap(0, 300, 200);
        assertNotNull(PausedIconForTests.showing());
        sheet.open = false;
        root.getViewTreeObserver().dispatchOnPreDraw();
        assertNull("a closed sheet takes it away", PausedIconForTests.showing());
    }

    /** #926: with no window to draw in, the pause is made all the same. */
    @Test
    public void aPauseWithNowhereToDrawStillPauses() {
        assertEquals(1, tap(0, 300, 200));
        assertEquals(List.of("pause"), sheet.calls);
        assertNull(PausedIconForTests.showing());
    }

    @Test
    public void instagramsOwnKeptTapStands() {
        // The audio button: Instagram keeps that tap itself.
        assertEquals(1, tap(1, 300, 200));
        assertTrue(sheet.calls.isEmpty());
    }

    @Test
    public void aTapOffTheReelClosesTheSheetAsInstagramHasIt() {
        assertEquals("beside the reel", 0, tap(0, 20, 200));
        assertEquals("on the sheet below the reel", 0, tap(0, 300, 900));
        assertTrue(sheet.calls.isEmpty());
    }

    @Test
    public void withoutAnOpenSheetAReelOrAPlayerTheTapIsInstagrams() {
        sheet.open = false;
        assertEquals("a closing sheet", 0, tap(0, 300, 200));
        sheet.open = true;
        sheet.reel = null;
        assertEquals("no reel shown above the sheet", 0, tap(0, 300, 200));
        sheet.reel = new Rect(REEL);
        sheet.hasController = false;
        assertEquals("no player controller", 0, tap(0, 300, 200));
        sheet.hasController = true;
        sheet.playing = -1;
        assertEquals("no reel in the player", 0, tap(0, 300, 200));
        assertFalse("no manager", ReelAboveComments.tapped(0, null, event(clock, MotionEvent.ACTION_UP, 300, 200)));
        assertFalse("no event", ReelAboveComments.tapped(0, manager, null));
        assertTrue("Instagram's kept tap with no manager", ReelAboveComments.tapped(1, null, null));
        assertTrue(sheet.calls.isEmpty());
    }

    @Test
    public void offTheTapIsInstagrams() {
        assertFalse("the switch starts off", Settings.REEL_ABOVE_COMMENTS.defaultValue);
        Settings.REEL_ABOVE_COMMENTS.save(false);
        assertEquals(0, tap(0, 300, 200));
        down(300, 200);
        waitHold();
        assertTrue(sheet.calls.isEmpty());
    }

    @Test
    public void pausedTheTapIsInstagrams() {
        for (HushgramPause.Reason reason : new HushgramPause.Reason[] {
                HushgramPause.Reason.SWITCH, HushgramPause.Reason.CRASH_LOOP}) {
            PauseForTests.pause(reason);
            assertEquals(reason.name(), 0, tap(0, 300, 200));
            down(300, 200);
            waitHold();
            assertTrue(reason.name(), sheet.calls.isEmpty());
            PauseForTests.resume();
        }
        assertEquals(1, tap(0, 300, 200));
    }

    @Test
    public void withoutSettingsTheTapIsInstagrams() {
        int[] answer = new int[1];
        SettingsContextRule.withoutContext(() -> answer[0] = tap(0, 300, 200));
        assertEquals(0, answer[0]);
        assertTrue(sheet.calls.isEmpty());
    }

    @Test
    public void aHoldPlaysAtTwiceTheSpeedUntilItsLetGoOf() {
        long down = down(300, 200);
        assertTrue("sped up before the long-press time", sheet.calls.isEmpty());
        waitHold();
        assertEquals(List.of("speed 2.0"), sheet.calls);
        ReelAboveComments.touch(activity, event(down, MotionEvent.ACTION_UP, 300, 200));
        assertEquals(List.of("speed 2.0", "speed 1.0"), sheet.calls);
        // Instagram's detector confirms the lift of a hold as a tap: kept, and it doesn't pause.
        assertTrue(ReelAboveComments.tapped(0, manager, event(down, MotionEvent.ACTION_UP, 300, 200)));
        assertEquals(List.of("speed 2.0", "speed 1.0"), sheet.calls);
        assertTrue(String.join("\n", HookStatus.report()).contains(ReelAboveComments.HELD));
    }

    @Test
    public void aHoldPutsBackTheSpeedTheReelHad() {
        ReelSpeed.speedSet(1.5f);
        long down = down(300, 200);
        waitHold();
        ReelAboveComments.touch(activity, event(down, MotionEvent.ACTION_CANCEL, 300, 200));
        assertEquals(List.of("speed 2.0", "speed 1.5"), sheet.calls);
    }

    @Test
    public void aHoldOnAPausedReelPlaysItAndPausesItAgain() {
        sheet.playing = 0;
        long down = down(300, 200);
        waitHold();
        assertEquals(List.of("resume", "speed 2.0"), sheet.calls);
        ReelAboveComments.touch(activity, event(down, MotionEvent.ACTION_UP, 300, 200));
        assertEquals(List.of("resume", "speed 2.0", "speed 1.0", "pause"), sheet.calls);
    }

    @Test
    public void aHoldLeftByALostLiftEndsAtTheNextTouch() {
        down(300, 200);
        waitHold();
        // Another hook swallowed the lift: the next finger down ends the hold.
        down(20, 900);
        assertEquals(List.of("speed 2.0", "speed 1.0"), sheet.calls);
    }

    @Test
    public void aDragOrASecondFingerIsNoHold() {
        long down = down(300, 200);
        ReelAboveComments.touch(activity, event(down, MotionEvent.ACTION_MOVE, 300, 400));
        waitHold();
        assertTrue("a drag sped the reel up", sheet.calls.isEmpty());
        down = down(300, 200);
        ReelAboveComments.touch(activity, event(down, MotionEvent.ACTION_MOVE, 301, 201));
        waitHold();
        assertEquals("a finger that barely moved isn't held", List.of("speed 2.0"), sheet.calls);
        ReelAboveComments.touch(activity, event(down, MotionEvent.ACTION_UP, 301, 201));
        sheet.calls.clear();
        down = down(300, 200);
        ReelAboveComments.touch(activity, MotionEvent.obtain(down, clock, MotionEvent.ACTION_POINTER_DOWN
                | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 300, 200, 0));
        waitHold();
        assertTrue("a pinch sped the reel up", sheet.calls.isEmpty());
    }

    @Test
    public void aShortTouchOrOneOffTheReelIsNoHold() {
        long down = down(300, 200);
        ReelAboveComments.touch(activity, event(down, MotionEvent.ACTION_UP, 300, 200));
        waitHold();
        down(300, 900);
        waitHold();
        sheet.open = false;
        down(300, 200);
        waitHold();
        assertTrue(sheet.calls.isEmpty());
    }

    @Test
    public void aSheetThatNeverMovedIsLeftAlone() {
        ReelAboveComments.forget();
        ReelAboveComments.access = sheet;
        down(300, 200);
        waitHold();
        assertTrue(sheet.calls.isEmpty());
    }

    @Test
    public void aFailureIsReportedAndTheTapIsInstagrams() {
        sheet.failure = new IllegalStateException("the sheet failed");
        assertEquals(0, tap(0, 300, 200));
        assertTrue(HookStatus.missing(FamilyNames.REEL_ABOVE_COMMENTS).get(0)
                .startsWith("a working 'tap' hook (it threw "));
        down(300, 200);
        waitHold();
        assertTrue(sheet.calls.isEmpty());
    }

    @Test
    public void unpatchedStubsDoNothing() {
        ReelAboveComments.access = ReelAboveComments.PATCHED;
        assertEquals(0, tap(0, 300, 200));
        down(300, 200);
        waitHold();
        assertNull(ReelAboveComments.reelOnScreen(null));
        View shown = new View(activity);
        activity.setContentView(shown);
        assertNull("a reel with no sheet over it", ReelAboveComments.reelOnScreen(shown));
    }

    @Test
    public void theReelCountsOnlyAboveTheSheet() {
        assertEquals(new Rect(0, 100, 500, 700), ReelAboveComments.above(new Rect(0, 100, 500, 900), 700));
        assertEquals(new Rect(0, 100, 500, 600), ReelAboveComments.above(new Rect(0, 100, 500, 600), 700));
        assertNull("a reel under the sheet", ReelAboveComments.above(new Rect(0, 800, 500, 900), 700));
        assertNull("a reel the sheet covers to its top", ReelAboveComments.above(new Rect(0, 700, 500, 900), 700));
    }

    // ------------------------------------------------------------------ the sound button (#928)

    private View media;
    private Host overlay;
    private Host button;
    private View circle;

    /**
     * The views Instagram lays a reel out in above its sheet: the reel, 320 by 400, scaled to half from
     * its top middle so it shows at 80..240 across and 0..200 down, and an overlay 20 down holding the
     * 50 by 50 sound button at 220, 150, with its 26 by 26 round background 12 in.
     */
    private Host reelViews() {
        Host root = new Host(activity);
        media = new View(activity);
        overlay = new Host(activity);
        button = new Host(activity);
        circle = new View(activity);
        root.addView(media);
        root.addView(overlay);
        overlay.addView(button);
        button.addView(circle);
        root.layout(0, 0, 320, 470);
        media.layout(0, 0, 320, 400);
        media.setPivotX(160);
        media.setPivotY(0);
        media.setScaleX(0.5f);
        media.setScaleY(0.5f);
        overlay.layout(0, 20, 320, 470);
        button.layout(220, 150, 270, 200);
        circle.layout(12, 12, 38, 38);
        return root;
    }

    /** Clips the reel to [left, top, right, bottom] of it, as Instagram's outline does a landscape reel's video band. */
    private void clipTo(int left, int top, int right, int bottom) {
        media.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(left, top, right, bottom, 12f);
            }
        });
        media.setClipToOutline(true);
    }

    private float inset() {
        return ReelAboveComments.SOUND_INSET_DP * activity.getResources().getDisplayMetrics().density;
    }

    @Test
    public void theSoundButtonGoesOnTheReelsBottomRightCorner() {
        reelViews();
        assertTrue(ReelAboveComments.place(media, button));
        // The round background's right and bottom sit the inset in from the reel's, in the overlay's place.
        assertEquals(240 - inset() - 38, button.getX(), 0.01f);
        assertEquals(200 - inset() - 38 - 20, button.getY(), 0.01f);
        assertNull("nothing of it stands above the reel", button.getClipBounds());
    }

    @Test
    public void onALandscapeReelItGoesOnTheVideosCorner() {
        reelViews();
        // The video fills 100..300 of the reel's 400, so it shows at 50..150 down.
        clipTo(0, 100, 320, 300);
        assertTrue(ReelAboveComments.place(media, button));
        assertEquals(240 - inset() - 38, button.getX(), 0.01f);
        assertEquals(150 - inset() - 38 - 20, button.getY(), 0.01f);
    }

    @Test
    public void whatWouldStandAboveAShortReelIsHidden() {
        reelViews();
        clipTo(0, 0, 320, 40);
        assertTrue(ReelAboveComments.place(media, button));
        float y = 20 - inset() - 38 - 20;
        assertEquals(y, button.getY(), 0.01f);
        // The reel's top is 20 above the overlay's.
        int above = (int) Math.ceil(-20 - y);
        assertEquals(new Rect(0, above, 50, 50), button.getClipBounds());
        clipTo(0, 0, 320, 400);
        assertTrue(ReelAboveComments.place(media, button));
        assertNull("a reel tall enough shows all of it again", button.getClipBounds());
    }

    @Test
    public void aButtonWithNoSizedChildIsAllBackground() {
        View plain = new View(activity);
        plain.layout(0, 0, 60, 60);
        assertEquals(new Rect(0, 0, 60, 60), ReelAboveComments.circleIn(plain));
        Host empty = new Host(activity);
        empty.addView(new View(activity));
        empty.layout(10, 10, 90, 90);
        assertEquals(new Rect(0, 0, 80, 80), ReelAboveComments.circleIn(empty));
        reelViews();
        assertEquals(new Rect(12, 12, 38, 38), ReelAboveComments.circleIn(button));
    }

    @Test
    public void withNoReelOrNoParentTheButtonStaysPut() {
        reelViews();
        assertFalse("no reel", ReelAboveComments.place(null, button));
        assertFalse("a reel not laid out", ReelAboveComments.place(new View(activity), button));
        assertFalse("a button in nothing", ReelAboveComments.place(media, new Host(activity)));
        assertEquals(220f, button.getX(), 0f);
        assertEquals(150f, button.getY(), 0f);
    }

    /** The switch starts off and stands apart from the tap's: on, each layout puts the button on the reel, and off again puts it back. */
    @Test
    public void theSwitchPutsTheButtonOnTheReelAndBack() {
        assertFalse("the switch starts off", Settings.SOUND_BUTTON_ON_REEL.defaultValue);
        reelViews();
        sheet.media = media;
        sheet.sound = button;
        ReelAboveComments.laidOut(manager);
        assertEquals("off, the button stays where Instagram has it", 220f, button.getX(), 0f);

        Settings.REEL_ABOVE_COMMENTS.save(false);
        Settings.SOUND_BUTTON_ON_REEL.save(true);
        ReelAboveComments.laidOut(manager);
        assertEquals(240 - inset() - 38, button.getX(), 0.01f);
        assertEquals(200 - inset() - 38 - 20, button.getY(), 0.01f);

        Settings.SOUND_BUTTON_ON_REEL.save(false);
        // Instagram's own layout puts the button's height back each time, before the hook.
        button.setY(150f);
        ReelAboveComments.laidOut(manager);
        assertEquals("off again, it goes back", 220f, button.getX(), 0f);
        assertEquals(150f, button.getY(), 0f);
    }

    @Test
    public void withoutAButtonSettingsOrStubsTheLayoutIsInstagrams() {
        reelViews();
        Settings.SOUND_BUTTON_ON_REEL.save(true);
        ReelAboveComments.laidOut(null);
        sheet.media = media;
        ReelAboveComments.laidOut(manager);
        sheet.sound = button;
        sheet.media = null;
        ReelAboveComments.laidOut(manager);
        assertEquals("no reel to put it on", 220f, button.getX(), 0f);
        sheet.media = media;
        SettingsContextRule.withoutContext(() -> ReelAboveComments.laidOut(manager));
        assertEquals("settings not ready", 220f, button.getX(), 0f);

        ReelAboveComments.access = ReelAboveComments.PATCHED;
        assertNull(ReelAboveComments.soundButton(manager));
        ReelAboveComments.laidOut(manager);
        assertEquals("unpatched stubs", 220f, button.getX(), 0f);
        assertTrue(HookStatus.missing(FamilyNames.REEL_ABOVE_COMMENTS).isEmpty());
    }

    @Test
    public void aFailingButtonIsReportedAndLeftAlone() {
        reelViews();
        Settings.SOUND_BUTTON_ON_REEL.save(true);
        sheet.media = media;
        sheet.sound = button;
        sheet.failure = new IllegalStateException("the button failed");
        ReelAboveComments.laidOut(manager);
        assertTrue(HookStatus.missing(FamilyNames.REEL_ABOVE_COMMENTS).get(0)
                .startsWith("a working 'layout' hook (it threw "));
        assertEquals(220f, button.getX(), 0f);
    }

    /** A finger held on the button put on the reel is Instagram's, for its sound tap; beside it, on the reel, it's still a hold. */
    @Test
    public void aHoldOnTheSoundButtonIsNoHold() {
        Host root = reelViews();
        activity.setContentView(root);
        ShadowLooper.idleMainLooper();
        Settings.SOUND_BUTTON_ON_REEL.save(true);
        sheet.media = media;
        sheet.sound = button;
        sheet.reel = new Rect(0, 0, 2000, 2000);
        ReelAboveComments.laidOut(manager);
        int[] at = new int[2];
        circle.getLocationOnScreen(at);
        float x = at[0] + 13;
        float y = at[1] + 13;
        assertTrue(ReelAboveComments.onSoundButton(x, y));
        long down = down(x, y);
        waitHold();
        assertTrue("a hold on the button sped the reel up", sheet.calls.isEmpty());
        ReelAboveComments.touch(activity, event(down, MotionEvent.ACTION_UP, x, y));

        assertFalse(ReelAboveComments.onSoundButton(at[0] - 60, y));
        down(at[0] - 60, y);
        waitHold();
        assertEquals(List.of("speed 2.0"), sheet.calls);
    }

    // ---- Move comments up to the reel (#928) ------------------------------------------------

    private float slack() {
        return ReelAboveComments.GAP_SLACK_DP * activity.getResources().getDisplayMetrics().density;
    }

    /**
     * A landscape reel as wide as its parent, the way Instagram lays one out over the sheet at 380: its
     * 320 by 180 video band at 100..280 down, centered in the 380 above the sheet.
     */
    private void landscapeReel() {
        reelViews();
        media.setScaleX(1f);
        media.setScaleY(1f);
        clipTo(0, 100, 320, 280);
    }

    /**
     * With 100 over the reel and 100 under it, and the sheet 250 down its room of 1000, the sheet goes
     * up by both to 950 of it: Instagram centers the reel in the 180 left, which puts it at the top with
     * the sheet right under it.
     */
    @Test
    public void aLandscapeReelMovesTheSheetUpByTheRoomAboveAndBelowIt() {
        landscapeReel();
        assertEquals(0.95f, ReelAboveComments.moveUp(media, 380, 250, 1000, slack()), 0.0001f);
        // The sheet's own top needn't be the layout's: only the room around the reel counts.
        assertEquals(0.85f, ReelAboveComments.moveUp(media, 380, 350, 1000, slack()), 0.0001f);
        assertEquals("all the way open at most", 1f, ReelAboveComments.moveUp(media, 380, 150, 1000, slack()), 0.0001f);
    }

    /** On the device a portrait reel showed Instagram's own margin of a few dp over and under it; that's no gap to close. */
    @Test
    public void aReelNarrowerThanItsParentLeavesTheSheet() {
        reelViews();
        // It shows at 80..240 across of 320, with 50 under it.
        assertEquals("a portrait reel", 0f, ReelAboveComments.moveUp(media, 250, 250, 1000, slack()), 0f);
        landscapeReel();
        clipTo((int) slack() + 1, 100, 320, 280);
        assertEquals("a side in past the slack", 0f, ReelAboveComments.moveUp(media, 380, 250, 1000, slack()), 0f);
        clipTo((int) slack(), 100, 320 - (int) slack(), 280);
        assertTrue("within the slack it's as wide", ReelAboveComments.moveUp(media, 380, 250, 1000, slack()) > 0f);
    }

    @Test
    public void noGapOrNoNumbersLeaveTheSheet() {
        landscapeReel();
        assertEquals("a reel down to the sheet", 0f, ReelAboveComments.moveUp(media, 280, 250, 1000, slack()), 0f);
        assertEquals("a sheet over the reel", 0f, ReelAboveComments.moveUp(media, 260, 250, 1000, slack()), 0f);
        assertEquals("a gap of the slack is rounding", 0f, ReelAboveComments.moveUp(media, 280 + (int) slack(), 250, 1000, slack()), 0f);
        assertTrue("past the slack it moves", ReelAboveComments.moveUp(media, 283 + (int) slack(), 250, 1000, slack()) > 0f);
        assertEquals("no layout yet", 0f, ReelAboveComments.moveUp(media, -1, 250, 1000, slack()), 0f);
        assertEquals("no sheet top yet", 0f, ReelAboveComments.moveUp(media, 380, -1, 1000, slack()), 0f);
        assertEquals("no room", 0f, ReelAboveComments.moveUp(media, 380, 250, 0, slack()), 0f);
        assertEquals("a gap past the sheet's own top", 0f, ReelAboveComments.moveUp(media, 380, 60, 1000, slack()), 0f);
        assertEquals("a reel not laid out", 0f, ReelAboveComments.moveUp(new View(activity), 380, 250, 1000, slack()), 0f);
        View alone = new View(activity);
        alone.layout(0, 0, 320, 180);
        assertEquals("a reel in no parent", 0f, ReelAboveComments.moveUp(alone, 380, 250, 1000, slack()), 0f);
    }

    /** The bottom sheet a test's comments sheet came from, held here since the class keeps it weakly. */
    private Object bottomSheet;

    /** Lays out the landscape reel with the sheet 100 under it, its bottom sheet seen and the sheet 250 down a room of 1000. */
    private void landscapeWithAGap() {
        landscapeReel();
        sheet.media = media;
        sheet.top = 380;
        bottomSheet = new Object();
        ReelAboveComments.sheetSeen(bottomSheet);
        ReelAboveComments.sheetMoved(manager, 250);
    }

    private void idle(long ms) {
        ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS);
    }

    /** The switch starts off and stands apart from the others; on, the sheet moves up once it has sat still. */
    @Test
    public void onceTheSheetSitsStillItMovesUpToTheReel() {
        assertFalse("the switch starts off", Settings.COMMENTS_UNDER_REEL.defaultValue);
        landscapeWithAGap();
        ReelAboveComments.laidOut(manager);
        idle(ReelAboveComments.SETTLE_MS + 50);
        assertTrue("off, the sheet stays", sheet.calls.isEmpty());

        Settings.REEL_ABOVE_COMMENTS.save(false);
        Settings.COMMENTS_UNDER_REEL.save(true);
        ReelAboveComments.laidOut(manager);
        idle(ReelAboveComments.SETTLE_MS - 50);
        // Another frame of the sheet moving starts the wait again.
        ReelAboveComments.laidOut(manager);
        idle(ReelAboveComments.SETTLE_MS - 50);
        assertTrue("still moving, the sheet stays", sheet.calls.isEmpty());
        idle(100);
        assertEquals(List.of("move 0.95"), sheet.calls);
        assertTrue(statusLine(), String.join(" | ", HookStatus.report()).contains(ReelAboveComments.MOVED_UP));
    }

    @Test
    public void aFingerDownHoldsTheSheetUntilItLetsGo() {
        Settings.COMMENTS_UNDER_REEL.save(true);
        landscapeWithAGap();
        long down = down(160, 600);
        ReelAboveComments.laidOut(manager);
        idle(ReelAboveComments.SETTLE_MS + 50);
        assertTrue("under a finger, the sheet stays", sheet.calls.isEmpty());
        ReelAboveComments.touch(activity, event(down, MotionEvent.ACTION_UP, 160, 600));
        assertTrue(sheet.calls.isEmpty());
        idle(ReelAboveComments.SETTLE_MS + 50);
        assertEquals(List.of("move 0.95"), sheet.calls);
    }

    /** Instagram putting the sheet back each time gets it moved up a few times, then it's left, until a finger comes down again. */
    @Test
    public void itNeverFightsInstagramPastAFewMoves() {
        Settings.COMMENTS_UNDER_REEL.save(true);
        landscapeWithAGap();
        for (int layout = 0; layout < ReelAboveComments.MOVES_PER_TOUCH + 2; layout++) {
            ReelAboveComments.laidOut(manager);
            idle(ReelAboveComments.SETTLE_MS + 50);
        }
        assertEquals(ReelAboveComments.MOVES_PER_TOUCH, sheet.calls.size());
        long down = down(160, 600);
        ReelAboveComments.touch(activity, event(down, MotionEvent.ACTION_UP, 160, 600));
        idle(ReelAboveComments.SETTLE_MS + 50);
        assertEquals(ReelAboveComments.MOVES_PER_TOUCH + 1, sheet.calls.size());
    }

    /**
     * Instagram lays the reel out again over the moved sheet, but keeps it a few pixels under its
     * parent's top (10 px on the device, #960): the reel stops at 10..190 and the sheet, moved to 180,
     * covers its bottom 10, its rounded corners and the sound button with them.
     */
    private void instagramStopsTheReelShortOfTheTop() {
        media.setTranslationY(-90f);
        sheet.top = 180;
        ReelAboveComments.sheetMoved(manager, 50);
    }

    /** The sheet this class moved over the reel goes back down by what it covers, and the next reel's sheet stops there right away. */
    @Test
    public void aSheetMovedOverTheReelGoesBackDownToIt() {
        Settings.COMMENTS_UNDER_REEL.save(true);
        landscapeWithAGap();
        ReelAboveComments.laidOut(manager);
        idle(ReelAboveComments.SETTLE_MS + 50);
        assertEquals(List.of("move 0.95"), sheet.calls);

        instagramStopsTheReelShortOfTheTop();
        ReelAboveComments.laidOut(manager);
        idle(ReelAboveComments.SETTLE_MS + 50);
        assertEquals("down by the 10 it covers", List.of("move 0.95", "move 0.94"), sheet.calls);

        // Where the reel stopped flush with the sheet, nothing moves again.
        media.setTranslationY(-90f);
        sheet.top = 190;
        ReelAboveComments.sheetMoved(manager, 60);
        ReelAboveComments.laidOut(manager);
        idle(ReelAboveComments.SETTLE_MS + 50);
        assertEquals(2, sheet.calls.size());

        // The next reel's comments: the sheet goes up by the gap and the room over the reel past those 10.
        long down = down(160, 600);
        ReelAboveComments.touch(activity, event(down, MotionEvent.ACTION_UP, 160, 600));
        media.setTranslationY(0f);
        sheet.top = 380;
        ReelAboveComments.sheetMoved(manager, 250);
        ReelAboveComments.laidOut(manager);
        idle(ReelAboveComments.SETTLE_MS + 50);
        assertEquals("flush in one move", "move 0.94", sheet.calls.get(sheet.calls.size() - 1));
    }

    /** A sheet over a landscape reel that this class didn't put there since the last touch is Instagram's or the finger's, and stays. */
    @Test
    public void aSheetOverTheReelThatThisClassDidNotMoveStays() {
        Settings.COMMENTS_UNDER_REEL.save(true);
        landscapeWithAGap();
        instagramStopsTheReelShortOfTheTop();
        ReelAboveComments.laidOut(manager);
        idle(ReelAboveComments.SETTLE_MS + 50);
        assertTrue(sheet.calls.isEmpty());
    }

    @Test
    public void aClosedSheetNoBottomSheetOrUnfilledStubsLeaveItAlone() {
        Settings.COMMENTS_UNDER_REEL.save(true);
        landscapeReel();
        sheet.media = media;
        sheet.top = 380;
        ReelAboveComments.sheetMoved(manager, 250);
        ReelAboveComments.laidOut(manager);
        idle(ReelAboveComments.SETTLE_MS + 50);
        assertTrue("no bottom sheet seen", sheet.calls.isEmpty());

        ReelAboveComments.sheetSeen(null);
        bottomSheet = new Object();
        ReelAboveComments.sheetSeen(bottomSheet);
        sheet.open = false;
        ReelAboveComments.laidOut(manager);
        idle(ReelAboveComments.SETTLE_MS + 50);
        assertTrue("a closed sheet", sheet.calls.isEmpty());

        sheet.open = true;
        SettingsContextRule.withoutContext(() -> ReelAboveComments.laidOut(manager));
        idle(ReelAboveComments.SETTLE_MS + 50);
        assertTrue("settings not ready", sheet.calls.isEmpty());

        ReelAboveComments.access = ReelAboveComments.PATCHED;
        assertEquals(-1, ReelAboveComments.sheetTop(manager));
        assertEquals(0, ReelAboveComments.sheetRoom(new Object()));
        ReelAboveComments.moveSheet(new Object(), 0.5f);
        ReelAboveComments.laidOut(manager);
        idle(ReelAboveComments.SETTLE_MS + 50);
        assertTrue("unpatched stubs", sheet.calls.isEmpty());
        assertTrue(HookStatus.missing(FamilyNames.REEL_ABOVE_COMMENTS).isEmpty());
    }
}
