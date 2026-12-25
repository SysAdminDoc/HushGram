/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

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
import app.hushgram.extension.shared.ViewWatcher;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Move story controls off the story (#902), the second switch of Keep story buttons below the story:
 * where the story card leaves black space above and below it, the header over the card's top moves
 * up into the space under the system's bars, with the name row over the progress bar once all of it
 * fits, and the toolbar moves down until the reply box sits at the page's bottom or on the bars.
 *
 * <p>The page is 457's on a tall phone, scaled: 200 px of black above a 1300 px page, a 1000 px card
 * at its top holding a 141 px header (a 6 px progress bar 15 px down, then a 122 px name row that
 * starts 2 px above the bar's bottom), and a 1150 px toolbar whose 150 px row ends in 40 px of
 * padding, so the reply box ends at 1110 with 190 px of page under it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37}, qualifiers = "w720dp-h1800dp-mdpi")
public class StoryControlsOffTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private ActivityController<Activity> controller;
    private FrameLayout viewerView;
    private FrameLayout page;
    private FrameLayout media;
    private LinearLayout header;
    private View progress;
    private View row;
    private FrameLayout toolbar;
    private int pageTop;
    private final Object viewer = new Object();

    @Before
    public void prepare() {
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        Activity activity = controller.get();
        StoryButtonsRoom.resetForTests();
        int pageId = View.generateViewId();
        int mediaId = View.generateViewId();
        int toolbarId = View.generateViewId();
        int footerId = View.generateViewId();
        int headerId = View.generateViewId();
        int progressId = View.generateViewId();
        int rowId = View.generateViewId();
        StoryButtonsRoom.putIdForTests(activity, StoryButtonsRoom.PAGE, pageId);
        StoryButtonsRoom.putIdForTests(activity, StoryButtonsRoom.MEDIA, mediaId);
        StoryButtonsRoom.putIdForTests(activity, StoryButtonsRoom.TOOLBAR, toolbarId);
        StoryButtonsRoom.putIdForTests(activity, StoryButtonsRoom.FOOTER, footerId);
        StoryButtonsRoom.putIdForTests(activity, StoryButtonsRoom.HEADER, headerId);
        StoryButtonsRoom.putIdForTests(activity, StoryButtonsRoom.PROGRESS, progressId);
        StoryButtonsRoom.putIdForTests(activity, StoryButtonsRoom.HEADER_ROW, rowId);

        viewerView = new FrameLayout(activity);
        page = new FrameLayout(activity);
        page.setId(pageId);
        media = new FrameLayout(activity);
        media.setId(mediaId);
        header = new LinearLayout(activity);
        header.setId(headerId);
        header.setOrientation(LinearLayout.VERTICAL);
        progress = new View(activity);
        progress.setId(progressId);
        LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(720, 6);
        bar.topMargin = 15;
        header.addView(progress, bar);
        row = new View(activity);
        row.setId(rowId);
        LinearLayout.LayoutParams name = new LinearLayout.LayoutParams(720, 122);
        name.topMargin = -2;
        header.addView(row, name);
        media.addView(header, new FrameLayout.LayoutParams(720, 141, Gravity.TOP));
        page.addView(media, new FrameLayout.LayoutParams(720, 1000, Gravity.TOP));
        toolbar = new FrameLayout(activity);
        toolbar.setId(toolbarId);
        FrameLayout footer = new FrameLayout(activity);
        footer.setId(footerId);
        footer.setPadding(0, 0, 0, 40);
        toolbar.addView(footer, new FrameLayout.LayoutParams(720, 150, Gravity.BOTTOM));
        page.addView(toolbar, new FrameLayout.LayoutParams(720, 1150, Gravity.TOP));
        FrameLayout.LayoutParams placed = new FrameLayout.LayoutParams(720, 1300, Gravity.TOP);
        placed.topMargin = 200;
        viewerView.addView(page, placed);
        activity.setContentView(viewerView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        StoryButtonsRoom.readerForTests(of -> of == viewer ? viewerView : null);
        idle();
        int[] at = new int[2];
        page.getLocationInWindow(at);
        pageTop = at[1];
        assertTrue("the window holds the whole page", page.getRootView().getHeight() - pageTop >= 1300);
        assertEquals("the name row starts 2 px above the bar's bottom", 19, row.getTop());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.KEEP_STORY_BUTTONS_BELOW.resetToDefault();
        Settings.STORY_PROGRESS_ABOVE_NAME.resetToDefault();
        Settings.STORY_CONTROLS_SPACING.resetToDefault();
        Settings.STORY_SEEK_BAR.resetToDefault();
        Settings.STORY_SEEK_TIME.resetToDefault();
        Settings.HIDE_STORY_REPLY_BOX.resetToDefault();
        Settings.STORY_CONTROLS_OFF_STORY.save(true);
        HookStatus.clear();
    }

    @After
    public void restore() {
        StoryButtonsRoom.resetForTests();
        Settings.KEEP_STORY_BUTTONS_BELOW.resetToDefault();
        Settings.STORY_CONTROLS_OFF_STORY.resetToDefault();
        Settings.STORY_PROGRESS_ABOVE_NAME.resetToDefault();
        Settings.STORY_CONTROLS_SPACING.resetToDefault();
        Settings.STORY_SEEK_BAR.resetToDefault();
        Settings.STORY_SEEK_TIME.resetToDefault();
        Settings.HIDE_STORY_REPLY_BOX.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    /** One frame: the layout pass's listeners, then the pre-draw's. Answers whether a listener cancelled it. */
    private boolean frame() {
        ViewTreeObserver tree = viewerView.getViewTreeObserver();
        tree.dispatchOnGlobalLayout();
        return tree.dispatchOnPreDraw();
    }

    /** Resumes the viewer with [room] pixels between the system's bars and the card, and nothing over the page's bottom. */
    private void open(int room) {
        StoryButtonsRoom.barsForTests(pageTop - room, 0);
        StoryButtonsRoom.resumed(viewer);
        assertFalse("the frame goes on", frame());
    }

    private static int top(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return at[1];
    }

    @Test
    public void theLiftIsTheReachCappedByTheRoomAndTheEmptyStrip() {
        assertEquals("all of it fits", 141, StoryButtonsRoom.lift(141, 141, 15));
        assertEquals("the empty strip may go past the room", 141, StoryButtonsRoom.lift(141, 126, 15));
        assertEquals("as far as there's room", 75, StoryButtonsRoom.lift(141, 60, 15));
        assertEquals("no room, only the strip", 15, StoryButtonsRoom.lift(141, 0, 15));
        assertEquals("not over the story", 0, StoryButtonsRoom.lift(0, 141, 15));
        assertEquals("a room under the bars counts as none", 15, StoryButtonsRoom.lift(141, -20, 15));
    }

    @Test
    public void theDropPutsTheBoxOnTheFloor() {
        assertEquals("box ends at 1110, floor 1300", 190, StoryButtonsRoom.drop(1150, 40, 1300));
        assertEquals("the bars cut the floor", 140, StoryButtonsRoom.drop(1150, 40, 1250));
        assertEquals("already on it", 0, StoryButtonsRoom.drop(1150, 40, 1110));
        assertEquals("never up", 0, StoryButtonsRoom.drop(1150, 0, 1100));
    }

    @Test
    public void theHeaderMovesUpIntoTheBlackWithTheNameOverTheBar() {
        open(141);
        assertEquals("its bottom comes off the card", -141f, header.getTranslationY(), 0f);
        assertEquals("the name row goes where the bar was", -4f, row.getTranslationY(), 0f);
        assertEquals("the bar goes to the header's bottom", 120f, progress.getTranslationY(), 0f);
        assertEquals("the bar sits right on the card", top(media), top(progress) + progress.getHeight());
        assertEquals("the name row starts where the bar did", pageTop - 141 + 15, top(row));
        assertFalse("the card lets the header draw above it", media.getClipChildren());
        assertFalse("so does the page", page.getClipChildren());
        assertFalse("and the viewer lets the page draw above its top", viewerView.getClipChildren());
        assertEquals("the card draws its children up to the bars", Integer.valueOf(141), StoryButtonsRoom.aboveForTests(media));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(FamilyNames.STORY_BUTTONS_ROOM + ": invoked 1"));
        assertTrue(HookStatus.missing(FamilyNames.STORY_BUTTONS_ROOM).toString(),
                HookStatus.missing(FamilyNames.STORY_BUTTONS_ROOM).isEmpty());
    }

    /**
     * #950, #957: 60 px of black over the card is too little for the 126 px the header draws. The card
     * shrinks about the middle of its top and moves down to keep its bottom, so the whole header comes
     * off it and the name row goes on top, under the bars, instead of staying on the story under the bar.
     */
    @Test
    public void withLittleRoomTheCardShrinksSoTheWholeHeaderComesOffWithTheNameOnTop() {
        open(60);
        float scale = media.getScaleY();
        assertEquals("the 1060 px from the bars to the card's bottom, less 3 spare, over 1126", 1057f / 1126f, scale, 0.0001f);
        assertEquals(scale, media.getScaleX(), 0f);
        assertTrue(scale >= StoryButtonsRoom.SMALLEST);
        assertEquals("about the middle of its top", 360f, media.getPivotX(), 0f);
        assertEquals(0f, media.getPivotY(), 0f);
        assertEquals("down as far as it shrank", 61f, media.getTranslationY(), 0f);
        assertEquals("its bottom stays", pageTop + 1000, top(media) + 1000 * scale, 1f);
        assertEquals("the whole header comes off the card", -141f, header.getTranslationY(), 0f);
        assertEquals("the name row goes where the bar was", -4f, row.getTranslationY(), 0f);
        assertEquals("the bar goes to the header's bottom", 120f, progress.getTranslationY(), 0f);
        assertTrue("the bar ends on the card's top", top(progress) + 6 * scale <= top(media) + 1);
        assertTrue("the name row starts under the bars", top(row) >= pageTop - 60);
        assertFalse(media.getClipChildren());
        assertEquals("the card draws up to the bars, in its own pixels", Integer.valueOf(128),
                StoryButtonsRoom.aboveForTests(media));
        frame();
        frame();
        assertEquals("later frames keep it", scale, media.getScaleY(), 0f);
        assertEquals(61f, media.getTranslationY(), 0f);
        assertEquals(-141f, header.getTranslationY(), 0f);

        Settings.STORY_CONTROLS_OFF_STORY.save(false);
        frame();
        assertEquals("the switch going off gives the card its size back", 1f, media.getScaleY(), 0f);
        assertEquals(1f, media.getScaleX(), 0f);
        assertFalse("and its pivot", media.isPivotSet());
        assertEquals(0f, media.getTranslationY(), 0f);
        assertEquals(0f, header.getTranslationY(), 0f);
    }

    /** #957: the card shrinks no smaller than its smallest, and the header goes as far as the bars, in Instagram's order. */
    @Test
    public void theCardShrinksNoSmallerThanItsSmallest() {
        open(-100);
        assertEquals(StoryButtonsRoom.SMALLEST, media.getScaleY(), 0f);
        assertEquals("down 1/8 of 1000", 125f, media.getTranslationY(), 0f);
        assertEquals("the 25 px under the bars are 28 of the card's, plus the empty strip", -43f,
                header.getTranslationY(), 0f);
        assertEquals("the order stays", 0f, row.getTranslationY(), 0f);
        assertEquals(0f, progress.getTranslationY(), 0f);
        assertEquals("what it draws starts right under the bars", pageTop + 100, top(progress), 1);
        assertFalse(media.getClipChildren());
        assertEquals(Integer.valueOf(28), StoryButtonsRoom.aboveForTests(media));
    }

    @Test
    public void progressAboveTheNameKeepsInstagramsOrderUpThere() {
        Settings.STORY_PROGRESS_ABOVE_NAME.save(true);
        open(141);
        assertEquals("the header still comes off the card", -141f, header.getTranslationY(), 0f);
        assertEquals("the bar stays on top", 0f, progress.getTranslationY(), 0f);
        assertEquals("the name row stays under it", 0f, row.getTranslationY(), 0f);
        assertEquals("the bar starts where Instagram put it", pageTop - 141 + 15, top(progress));
        assertEquals("the name row ends on the card", top(media), top(row) + row.getHeight());
        assertFalse("the card still lets the header draw above it", media.getClipChildren());
    }

    @Test
    public void progressAboveTheNameIsReadEachFrame() {
        open(141);
        assertEquals("the name goes on top first", -4f, row.getTranslationY(), 0f);
        Settings.STORY_PROGRESS_ABOVE_NAME.save(true);
        frame();
        assertEquals("then they go back", 0f, row.getTranslationY(), 0f);
        assertEquals(0f, progress.getTranslationY(), 0f);
        assertEquals("the header stays up", -141f, header.getTranslationY(), 0f);
        Settings.STORY_PROGRESS_ABOVE_NAME.save(false);
        frame();
        assertEquals("and swap again", -4f, row.getTranslationY(), 0f);
        assertEquals(120f, progress.getTranslationY(), 0f);
    }

    @Test
    public void withNoRoomEvenAtItsSmallestOnlyTheEmptyStripGoesAndNothingStopsClipping() {
        open(-200);
        assertEquals(StoryButtonsRoom.SMALLEST, media.getScaleY(), 0f);
        assertEquals("the bar comes up to the card's top", -15f, header.getTranslationY(), 0f);
        assertEquals(top(media), top(progress));
        assertTrue(media.getClipChildren());
        assertTrue(page.getClipChildren());
        assertNull("nothing draws above the card", StoryButtonsRoom.aboveForTests(media));
    }

    @Test
    public void aCardClippedToItsShapeKeepsTheHeaderOnItAndItsSize() {
        media.setClipToOutline(true);
        open(60);
        assertEquals("a smaller card gives the header no room", 1f, media.getScaleY(), 0f);
        assertEquals(0f, media.getTranslationY(), 0f);
        assertEquals("only the strip that draws nothing", -15f, header.getTranslationY(), 0f);
        assertEquals(0f, row.getTranslationY(), 0f);
        assertTrue(page.getClipChildren());
        assertNull(StoryButtonsRoom.aboveForTests(media));
    }

    @Test
    public void theReplyBoxGoesToThePagesBottom() {
        Settings.KEEP_STORY_BUTTONS_BELOW.save(false);
        open(141);
        assertEquals("from 1110 down to 1300", 190f, toolbar.getTranslationY(), 0f);
    }

    @Test
    public void theSystemsBarsStopTheBox() {
        Settings.KEEP_STORY_BUTTONS_BELOW.save(false);
        StoryButtonsRoom.barsForTests(pageTop - 141, page.getRootView().getHeight() - pageTop - 1250);
        StoryButtonsRoom.resumed(viewer);
        frame();
        assertEquals("down to the bars at 1250", 140f, toolbar.getTranslationY(), 0f);
    }

    @Test
    public void withBothSwitchesTheFartherMoveWins() {
        FrameLayout.LayoutParams card = (FrameLayout.LayoutParams) media.getLayoutParams();
        card.height = 1040;
        media.setLayoutParams(card);
        idle();
        Settings.STORY_CONTROLS_OFF_STORY.save(false);
        open(141);
        assertEquals("the row covers 40 px of the card", 40f, toolbar.getTranslationY(), 0f);
        Settings.STORY_CONTROLS_OFF_STORY.save(true);
        frame();
        assertEquals(190f, toolbar.getTranslationY(), 0f);
    }

    @Test
    public void laterFramesKeepEverythingWithoutCreeping() {
        open(141);
        header.requestLayout();
        idle();
        frame();
        frame();
        assertEquals(-141f, header.getTranslationY(), 0f);
        assertEquals(-4f, row.getTranslationY(), 0f);
        assertEquals(120f, progress.getTranslationY(), 0f);
        assertEquals(190f, toolbar.getTranslationY(), 0f);
    }

    @Test
    public void theSwitchGoingOffPutsEverythingBack() {
        open(141);
        Settings.STORY_CONTROLS_OFF_STORY.save(false);
        frame();
        assertEquals(0f, header.getTranslationY(), 0f);
        assertEquals(0f, row.getTranslationY(), 0f);
        assertEquals(0f, progress.getTranslationY(), 0f);
        assertEquals("the row never covered the card", 0f, toolbar.getTranslationY(), 0f);
        assertTrue("the clipping comes back", media.getClipChildren());
        assertTrue(page.getClipChildren());
        assertTrue(viewerView.getClipChildren());
        assertNull("the card draws within its box again", StoryButtonsRoom.aboveForTests(media));
    }

    @Test
    public void aPausePutsEverythingBack() {
        open(141);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        frame();
        assertEquals(0f, header.getTranslationY(), 0f);
        assertEquals(0f, progress.getTranslationY(), 0f);
        assertEquals(0f, toolbar.getTranslationY(), 0f);
        assertTrue(media.getClipChildren());
        assertNull(StoryButtonsRoom.aboveForTests(media));
        assertTrue("the saved choice is kept", Settings.STORY_CONTROLS_OFF_STORY.savedValue());
    }

    @Test
    public void instagramsOwnMoveOfTheHeaderWins() {
        open(141);
        header.setTranslationY(-500f);
        frame();
        assertEquals("left where Instagram put it", -500f, header.getTranslationY(), 0f);
        assertEquals("the rows go back in order", 0f, row.getTranslationY(), 0f);
        assertEquals(0f, progress.getTranslationY(), 0f);
        assertTrue("and the clipping comes back", media.getClipChildren());
        header.setTranslationY(0f);
        frame();
        assertEquals("back at rest, it moves again", -141f, header.getTranslationY(), 0f);
    }

    @Test
    public void offToStartLeavesTheHeaderAndBoxAlone() {
        Settings.STORY_CONTROLS_OFF_STORY.resetToDefault();
        assertFalse("off by default", Settings.STORY_CONTROLS_OFF_STORY.get());
        open(141);
        assertEquals(0f, header.getTranslationY(), 0f);
        assertEquals(0f, progress.getTranslationY(), 0f);
        assertEquals(0f, toolbar.getTranslationY(), 0f);
        assertTrue(media.getClipChildren());
        assertFalse("nobody asked for the header's ids",
                HookStatus.missing(FamilyNames.STORY_BUTTONS_ROOM).toString().contains(StoryButtonsRoom.HEADER));
    }

    @Test
    public void onItsOwnItStillRuns() {
        Settings.KEEP_STORY_BUTTONS_BELOW.save(false);
        open(141);
        assertTrue(StoryButtonsRoom.keptForTests());
        assertEquals(-141f, header.getTranslationY(), 0f);
    }

    /**
     * The card's dispatchDraw (#902): for a card whose header is up, the extension clips the canvas
     * to the strip above the card for the children's extra pass, then to the card's own box for its
     * own pass, which it answers 0 for so Instagram's code runs, and puts the canvas back after.
     */
    @Test
    public void aCardWithItsHeaderUpDrawsTheStripThenItself() {
        open(141);
        Clips canvas = new Clips();
        int count = StoryButtonsRoom.drawStart(media, canvas);
        assertEquals("the count before the strip's clip", 1, count);
        assertEquals("the strip above the card", "0,-141,720,0", canvas.clip);
        int own = StoryButtonsRoom.stripDrawn(media, canvas, count);
        assertEquals("the strip's clip is gone and the card's is on", 1, own);
        assertEquals(2, canvas.saves);
        assertEquals("the card's own box", "0,0,720,1000", canvas.clip);
        assertEquals("the card's own pass is Instagram's", 0, StoryButtonsRoom.drawStart(media, canvas));
        StoryButtonsRoom.cardDrawn(canvas, own);
        assertEquals("the canvas is back where it was", 1, canvas.saves);
        assertEquals("the next frame draws the strip again", 1, StoryButtonsRoom.drawStart(media, canvas));
    }

    @Test
    public void everyOtherCardDrawsAsItDid() {
        Clips canvas = new Clips();
        assertEquals("nothing is up yet", 0, StoryButtonsRoom.drawStart(media, canvas));
        open(141);
        assertEquals("another card", 0, StoryButtonsRoom.drawStart(page, canvas));
        assertEquals("not a canvas", 0, StoryButtonsRoom.drawStart(media, new Object()));
        assertEquals("nothing was clipped", 1, canvas.saves);
        Settings.STORY_CONTROLS_OFF_STORY.save(false);
        frame();
        assertEquals("the switch went off", 0, StoryButtonsRoom.drawStart(media, canvas));
        assertNull(canvas.clip);
    }

    /** A tap on the name row up above the card taps it, and Instagram never sees the touch (#902). */
    @Test
    public void aTapOnTheHeaderAboveTheCardTapsItsButton() {
        int[] taps = {0};
        row.setOnClickListener(v -> taps[0]++);
        open(141);
        Activity activity = controller.get();
        float y = top(row) + 40;
        assertTrue("above the card", y < top(media));
        assertTrue("down on it is the header's", StoryButtonsRoom.touch(activity, event(MotionEvent.ACTION_DOWN, 100, y)));
        assertTrue(StoryButtonsRoom.touch(activity, event(MotionEvent.ACTION_MOVE, 102, y + 1)));
        assertTrue(StoryButtonsRoom.touch(activity, event(MotionEvent.ACTION_UP, 102, y + 1)));
        assertEquals("the row was tapped", 1, taps[0]);
        assertFalse("the next touch on the card is Instagram's", StoryButtonsRoom.touch(activity, event(MotionEvent.ACTION_DOWN, 100, top(media) + 50)));
        assertFalse(StoryButtonsRoom.touch(activity, event(MotionEvent.ACTION_UP, 100, top(media) + 50)));
        assertEquals(1, taps[0]);
    }

    @Test
    public void aSwipeOrAnOffSwitchTapsNothing() {
        int[] taps = {0};
        row.setOnClickListener(v -> taps[0]++);
        open(141);
        Activity activity = controller.get();
        float y = top(row) + 40;
        assertTrue(StoryButtonsRoom.touch(activity, event(MotionEvent.ACTION_DOWN, 100, y)));
        assertTrue("a swipe stays the header's", StoryButtonsRoom.touch(activity, event(MotionEvent.ACTION_MOVE, 300, y)));
        assertTrue(StoryButtonsRoom.touch(activity, event(MotionEvent.ACTION_UP, 300, y)));
        assertEquals("but taps nothing", 0, taps[0]);
        Settings.STORY_CONTROLS_OFF_STORY.save(false);
        frame();
        assertFalse("with the header back, the touch is Instagram's", StoryButtonsRoom.touch(activity, event(MotionEvent.ACTION_DOWN, 100, y)));
        assertEquals(0, taps[0]);
    }

    private static MotionEvent event(int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
        return MotionEvent.obtain(now, now, action, x, y, 0);
    }

    /** A canvas that counts its saves and keeps its last clip, the way the card's drawing sees them. */
    private static final class Clips extends Canvas {
        int saves = 1;
        String clip;

        @Override
        public int save() {
            return saves++;
        }

        @Override
        public void restoreToCount(int count) {
            saves = count;
        }

        @Override
        public void restore() {
            saves--;
        }

        @Override
        public boolean clipRect(int left, int top, int right, int bottom) {
            clip = left + "," + top + "," + right + "," + bottom;
            return true;
        }
    }

    /**
     * #950: a header whose bottom strip draws nothing, like 457's on some phones, never fits whole
     * between the bars and the card, though all it draws does. The name row still goes on top.
     */
    @Test
    public void aHeaderWhoseBottomDrawsNothingStillPutsTheNameOnTop() {
        header.setPadding(0, 0, 0, 10);
        header.getLayoutParams().height = 151;
        header.requestLayout();
        idle();
        open(130);
        assertEquals("as far as the bars, 6 px short of the whole box", -145f, header.getTranslationY(), 0f);
        assertEquals("the name row goes on top", -4f, row.getTranslationY(), 0f);
        assertEquals("the bar goes where the name row's bottom was", 120f, progress.getTranslationY(), 0f);
        assertEquals("the name row starts right under the bars", pageTop - 130, top(row));
        assertTrue("the bar ends above the card", top(progress) + progress.getHeight() <= top(media));
    }

    /** #950: a header Instagram already lays out above the card gets the name row on top too. */
    @Test
    public void aHeaderInstagramPutsAboveTheCardGetsTheNameOnTop() {
        media.removeView(header);
        page.addView(header, new FrameLayout.LayoutParams(720, 141, Gravity.TOP));
        FrameLayout.LayoutParams card = (FrameLayout.LayoutParams) media.getLayoutParams();
        card.topMargin = 141;
        media.setLayoutParams(card);
        idle();
        open(60);
        assertEquals("it's off the card already", 0f, header.getTranslationY(), 0f);
        assertEquals("the name row goes on top", -4f, row.getTranslationY(), 0f);
        assertEquals(120f, progress.getTranslationY(), 0f);
        Settings.STORY_PROGRESS_ABOVE_NAME.save(true);
        frame();
        assertEquals("and back with the bar kept on top", 0f, row.getTranslationY(), 0f);
        assertEquals(0f, progress.getTranslationY(), 0f);
    }

    /**
     * #948: while the viewer still zooms in from the story's ring, its pixels in the window are fewer
     * than the ones it lays out with. The header goes where it ends up from the first frame, instead
     * of partway and then jumping when the zoom ends.
     */
    @Test
    public void aViewerStillZoomingInPutsTheHeaderWhereItEndsUp() {
        viewerView.setPivotX(0f);
        viewerView.setPivotY(0f);
        viewerView.setScaleX(0.8f);
        viewerView.setScaleY(0.8f);
        open(141);
        assertEquals("the whole header comes off the card", -141f, header.getTranslationY(), 0f);
        assertEquals("with the name on top", -4f, row.getTranslationY(), 0f);
        assertEquals(120f, progress.getTranslationY(), 0f);
        assertEquals("the card draws it up to the bars", Integer.valueOf(141), StoryButtonsRoom.aboveForTests(media));
        viewerView.setScaleX(1f);
        viewerView.setScaleY(1f);
        frame();
        assertEquals("nothing jumps when the zoom ends", -141f, header.getTranslationY(), 0f);
        assertEquals(-4f, row.getTranslationY(), 0f);
        assertEquals(pageTop - 141 + 15, top(row));
    }

    /** #948: centered, what the header draws sits in the middle of the black between the bars and the card. */
    @Test
    public void centeredPutsTheHeaderInTheMiddleOfTheBlack() {
        Settings.STORY_CONTROLS_SPACING.save(StoryControlsSpacing.CENTERED);
        Settings.STORY_PROGRESS_ABOVE_NAME.save(true);
        open(181);
        assertEquals("55 px left over, 27 of it under", -168f, header.getTranslationY(), 0f);
        assertEquals("the bar stays on top", 0f, progress.getTranslationY(), 0f);
        assertEquals(0f, row.getTranslationY(), 0f);
        int above = top(progress) - (pageTop - 181);
        int below = top(media) - (top(row) + row.getHeight());
        assertTrue(above + " over it, " + below + " under it", Math.abs(above - below) <= 1);
        assertEquals("the card draws it up to the bars", Integer.valueOf(181), StoryButtonsRoom.aboveForTests(media));
        Settings.STORY_PROGRESS_ABOVE_NAME.save(false);
        frame();
        assertEquals("with the name on top it stays centered", -168f, header.getTranslationY(), 0f);
        assertEquals(-4f, row.getTranslationY(), 0f);
        assertEquals(120f, progress.getTranslationY(), 0f);
    }

    /** Centered with too little room for it, the card shrinks and the header sits in the middle of what's left (#957). */
    @Test
    public void centeredWithLittleRoomShrinksTheCardAndCentersTheHeader() {
        Settings.STORY_CONTROLS_SPACING.save(StoryControlsSpacing.CENTERED);
        open(60);
        float scale = media.getScaleY();
        assertTrue(String.valueOf(scale), scale < 1f && scale >= StoryButtonsRoom.SMALLEST);
        assertEquals("128 px of the card's over it, 2 left over, 1 of it under", -142f, header.getTranslationY(), 0f);
        assertEquals(-4f, row.getTranslationY(), 0f);
        float above = top(row) - (pageTop - 60);
        float below = top(media) - (top(progress) + 6 * scale);
        assertTrue(above + " over it, " + below + " under it", Math.abs(above - below) <= 1.5f && below >= -0.5f);
    }

    /** Gives the row along the toolbar's bottom an 88 px reply box ending in its 40 px of padding. */
    private View replyBox() {
        FrameLayout footer = (FrameLayout) toolbar.getChildAt(0);
        View box = new View(footer.getContext());
        footer.addView(box, new FrameLayout.LayoutParams(720, 88, Gravity.BOTTOM));
        idle();
        return box;
    }

    /**
     * #957: with even gaps, the card moves down to sit one gap over the reply box, and the progress bar
     * and the name row stack up from it a gap apart, the name on top, with the black left over above.
     */
    @Test
    public void evenGapsSpaceEveryPartTheSame() {
        Settings.STORY_CONTROLS_SPACING.save(StoryControlsSpacing.GAP_6);
        View box = replyBox();
        int[] taps = {0};
        row.setOnClickListener(v -> taps[0]++);
        open(141);
        assertEquals("the reply box goes down to the page's bottom", 190f, toolbar.getTranslationY(), 0f);
        assertEquals("the card ends a gap over the reply box", 6, top(box) - (top(media) + media.getHeight()));
        assertEquals(206f, media.getTranslationY(), 0f);
        assertEquals("the bar ends a gap over the card", 6, top(media) - (top(progress) + progress.getHeight()));
        assertEquals("the name row ends a gap over the bar", 6, top(progress) - (top(row) + row.getHeight()));
        assertTrue("the black left over is above the name", top(row) > pageTop - 141);
        assertFalse(media.getClipChildren());
        assertEquals("the card draws the header up to the bars", Integer.valueOf(141 + 206),
                StoryButtonsRoom.aboveForTests(media));
        Activity activity = controller.get();
        float y = top(row) + 40;
        assertTrue(StoryButtonsRoom.touch(activity, event(MotionEvent.ACTION_DOWN, 100, y)));
        assertTrue(StoryButtonsRoom.touch(activity, event(MotionEvent.ACTION_UP, 100, y)));
        assertEquals("the name row up there still takes a tap", 1, taps[0]);

        Settings.STORY_PROGRESS_ABOVE_NAME.save(true);
        frame();
        assertEquals("the name row ends a gap over the card", 6, top(media) - (top(row) + row.getHeight()));
        assertEquals("the bar ends a gap over the name row", 6, top(row) - (top(progress) + progress.getHeight()));

        Settings.STORY_CONTROLS_SPACING.save(StoryControlsSpacing.INSTAGRAM);
        frame();
        assertEquals("Instagram's spacing puts the card back", 0f, media.getTranslationY(), 0f);
        assertEquals(-141f, header.getTranslationY(), 0f);
        assertEquals(0f, row.getTranslationY(), 0f);
    }

    /** #957: with the seek bar on above the reply box, the card leaves room for the bar and its time, a gap apart. */
    @Test
    public void evenGapsLeaveRoomForTheSeekBarAndItsTime() {
        Settings.STORY_CONTROLS_SPACING.save(StoryControlsSpacing.GAP_6);
        Settings.STORY_SEEK_BAR.save(true);
        Settings.STORY_SEEK_TIME.save(true);
        View box = replyBox();
        int time = StorySeekBar.timeHeight(media);
        assertTrue(String.valueOf(time), time > 0);
        assertEquals("a gap, the 4 px line, a gap and the time", 6 + 4 + 6 + time, StorySeekBar.reserved(media, 6));
        open(141);
        assertEquals("the card ends a gap over the time", 6 + 4 + 6 + time + 6,
                top(box) - (top(media) + media.getHeight()));
        Settings.STORY_SEEK_BAR.save(false);
        frame();
        assertEquals(6, top(box) - (top(media) + media.getHeight()));
    }

    /**
     * #957: a 1180 px card, like a 9:16 story on a phone that leaves little black, ends a gap over the
     * reply box only 84 px under the bars, too little for the header's parts and three gaps. It shrinks
     * so every gap, the bars to the name row through the card to the reply box, is the same.
     */
    @Test
    public void evenGapsShrinkACardThatLeavesTooLittleRoom() {
        FrameLayout.LayoutParams card = (FrameLayout.LayoutParams) media.getLayoutParams();
        card.height = 1180;
        media.setLayoutParams(card);
        Settings.STORY_CONTROLS_SPACING.save(StoryControlsSpacing.GAP_8);
        View box = replyBox();
        int[] taps = {0};
        row.setOnClickListener(v -> taps[0]++);
        open(60);
        float scale = media.getScaleY();
        assertTrue(String.valueOf(scale), scale < 1f && scale >= StoryButtonsRoom.SMALLEST);
        float cardTop = top(media);
        float cardBottom = cardTop + 1180 * scale;
        float barTop = top(progress);
        float barBottom = barTop + 6 * scale;
        float rowTop = top(row);
        float rowBottom = rowTop + 122 * scale;
        String at = "bars " + (pageTop - 60) + ", row " + rowTop + ".." + rowBottom + ", bar " + barTop + ".."
                + barBottom + ", card " + cardTop + ".." + cardBottom + ", box " + top(box);
        assertEquals(at, 8f, top(box) - cardBottom, 1f);
        assertEquals(at, 8f, cardTop - barBottom, 1f);
        assertEquals(at, 8f, barTop - rowBottom, 1f);
        assertTrue(at, rowTop - (pageTop - 60) >= 7f);
        assertEquals("the name row is on top", -22f, row.getTranslationY(), 0f);
        Activity activity = controller.get();
        float y = top(row) + 40;
        assertTrue(StoryButtonsRoom.touch(activity, event(MotionEvent.ACTION_DOWN, 100, y)));
        assertTrue(StoryButtonsRoom.touch(activity, event(MotionEvent.ACTION_UP, 100, y)));
        assertEquals("the smaller name row up there still takes a tap", 1, taps[0]);
    }

    /** The seek bar's place with even gaps (#957): its line a gap over the reply box, its time a gap over the line. */
    @Test
    public void evenGapsPutTheSeekBarsLineAndTimeAGapApart() {
        // The reply box draws from 100 px over the bottom; 6 px gaps; a 4 px line; a touch area at least 16 px tall.
        int[] at = StorySeekBar.evenly(100, 6, 4, 16);
        assertEquals("a 16 px touch area", 16, at[1]);
        assertEquals("the line's middle is a gap and half a line over the box", 100 + 6 + 2, at[0] + at[1] / 2);
        assertEquals("the time ends a gap over the line", 100 + 6 + 4 + 6, at[2]);
        int[] wide = StorySeekBar.evenly(100, 12, 4, 16);
        assertEquals("wider gaps make a taller touch area that still ends at the box", 28, wide[1]);
        assertEquals(100, wide[0]);
    }

    /**
     * #1076: a 720 x 1640 phone (xhdpi) with 56 px of black between the system's bars and a 9:16 card,
     * and under the card a 130 px footer whose reply box Hide the reply box on stories keeps hidden,
     * with nothing else in it. With 8 dp gaps the card used to stop a gap over the hidden box, leaving
     * its room empty under it and too little room over it, so it shrank. It now takes the box's room,
     * ending a gap over the system's bars, and the name row and progress bar stack up a gap apart over
     * it at full size, with three-button navigation and with gestures.
     */
    @Test
    @Config(qualifiers = "w360dp-h820dp-xhdpi")
    public void onAShortPhoneTheCardTakesTheRoomTheHiddenReplyBoxLeaves() {
        for (int navigation : new int[] {96, 32}) {
            StoryButtonsRoom.resetForTests();
            StoryButtonsRoom.putIdForTests(controller.get(), StoryButtonsRoom.PAGE, page.getId());
            StoryButtonsRoom.putIdForTests(controller.get(), StoryButtonsRoom.MEDIA, media.getId());
            StoryButtonsRoom.putIdForTests(controller.get(), StoryButtonsRoom.TOOLBAR, toolbar.getId());
            StoryButtonsRoom.putIdForTests(controller.get(), StoryButtonsRoom.FOOTER, toolbar.getChildAt(0).getId());
            StoryButtonsRoom.putIdForTests(controller.get(), StoryButtonsRoom.HEADER, header.getId());
            StoryButtonsRoom.putIdForTests(controller.get(), StoryButtonsRoom.PROGRESS, progress.getId());
            StoryButtonsRoom.putIdForTests(controller.get(), StoryButtonsRoom.HEADER_ROW, row.getId());
            StoryButtonsRoom.readerForTests(of -> of == viewer ? viewerView : null);
            assertEquals("a 1640 px window", 1640, page.getRootView().getHeight());
            onAShortPhone(navigation);
        }
    }

    private void onAShortPhone(int navigation) {
        Settings.STORY_CONTROLS_SPACING.save(StoryControlsSpacing.GAP_8);
        Settings.STORY_PROGRESS_ABOVE_NAME.save(true);
        Settings.HIDE_STORY_REPLY_BOX.save(true);
        FrameLayout footer = (FrameLayout) toolbar.getChildAt(0);
        if (footer.getChildCount() == 0) footer.addView(new View(footer.getContext()), new FrameLayout.LayoutParams(720, 88, Gravity.BOTTOM));
        View box = footer.getChildAt(0);
        box.setVisibility(View.INVISIBLE);
        footer.setPadding(0, 0, 0, 20);
        footer.getLayoutParams().height = 130;
        media.getLayoutParams().height = 1280;
        toolbar.getLayoutParams().height = 1410;
        for (View view : new View[] {media, header, progress, row, toolbar}) view.setTranslationY(0f);
        media.setScaleX(1f);
        media.setScaleY(1f);
        FrameLayout.LayoutParams placed = (FrameLayout.LayoutParams) page.getLayoutParams();
        int offset = top(viewerView);
        placed.topMargin = Math.max(0, 104 - offset);
        int pageAt = offset + placed.topMargin;
        int window = page.getRootView().getHeight();
        placed.height = window - navigation - pageAt;
        page.setLayoutParams(placed);
        idle();
        assertTrue("room for the card and the footer: " + placed.height, placed.height >= 1410);
        assertEquals(pageAt, top(page));
        int bars = pageAt - 56;
        StoryButtonsRoom.barsForTests(bars, navigation);
        StoryButtonsRoom.resumed(viewer);
        frame();
        frame();
        int gap = 16;
        String at = "navigation " + navigation + ": card " + top(media) + " scale " + media.getScaleY() + ", floor "
                + (window - navigation);
        assertEquals(at, 1f, media.getScaleY(), 0f);
        assertEquals(at + ": the card ends a gap over the system's bars", gap,
                window - navigation - (top(media) + 1280));
        assertEquals(at + ": the name row ends a gap over the card", gap, top(media) - (top(row) + row.getHeight()));
        assertEquals(at + ": the bar ends a gap over the name row", gap, top(row) - (top(progress) + progress.getHeight()));
        assertTrue(at + ": the bar stays under the bars", top(progress) >= bars + gap);
        assertEquals("the hidden box stays hidden", View.INVISIBLE, box.getVisibility());
    }

    /**
     * #948: a story opened from its ring is first drawn as a copy of its first page, straight on the
     * activity's content, before the viewer exists. The copy's header goes up off the card in the very
     * frame it's first laid out in, so nothing jumps when the viewer's own page takes over.
     */
    @Test
    public void aCopyARingOpensWithHasItsHeaderUpFromItsFirstFrame() {
        Activity activity = controller.get();
        int openingId = View.generateViewId();
        StoryButtonsRoom.putIdForTests(activity, StoryReplyBox.OPENING, openingId);
        viewerView.removeView(page);
        FrameLayout opening = new FrameLayout(activity);
        opening.setId(openingId);
        FrameLayout.LayoutParams placed = new FrameLayout.LayoutParams(720, 1300, Gravity.TOP);
        placed.topMargin = 200;
        opening.addView(page, placed);
        FrameLayout copy = new FrameLayout(activity);
        copy.addView(opening, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        ViewGroup content = activity.findViewById(android.R.id.content);
        content.addView(copy, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        idle();
        StoryButtonsRoom.barsForTests(top(page) - 141, 0);
        StoryButtonsRoom.watch(activity);
        assertTrue("an activity resumed with a switch on looks for copies",
                ViewWatcher.joined(activity, StoryButtonsRoom.OPENINGS));
        assertFalse("the frame goes on", StoryButtonsRoom.OPENINGS.preDraw(activity, true));
        assertEquals("the copy's header is up in the frame it's first laid out in", -141f, header.getTranslationY(), 0f);
        assertEquals("with the name on top", -4f, row.getTranslationY(), 0f);
        assertEquals(120f, progress.getTranslationY(), 0f);
        assertEquals(1, StoryButtonsRoom.openingsForTests());
        StoryButtonsRoom.OPENINGS.preDraw(activity, true);
        assertEquals("a copy already kept isn't taken again", 1, StoryButtonsRoom.openingsForTests());
        frame();
        assertEquals("its own keeper keeps it there", -141f, header.getTranslationY(), 0f);
        Settings.STORY_CONTROLS_OFF_STORY.save(false);
        frame();
        assertEquals("the switch going off puts it back", 0f, header.getTranslationY(), 0f);
        assertFalse(StoryButtonsRoom.OPENINGS.preDraw(activity, true));
        assertTrue("Keep story buttons below the story, on by default, places a copy too",
                ViewWatcher.joined(activity, StoryButtonsRoom.OPENINGS));
        Settings.KEEP_STORY_BUTTONS_BELOW.save(false);
        assertFalse(StoryButtonsRoom.OPENINGS.preDraw(activity, true));
        assertFalse("and with both off it stops looking for copies", ViewWatcher.joined(activity, StoryButtonsRoom.OPENINGS));
    }

    /**
     * #1076: with only Keep story buttons below the story on, a row already at the page's bottom that
     * still covers the card, as on a short screen with three-button navigation, has the card shrink
     * into its top until it ends where the row starts. A card filling the page keeps its size.
     */
    @Test
    public void aRowStuckAtThePagesBottomShrinksTheCardIntoItsTop() {
        Settings.STORY_CONTROLS_OFF_STORY.save(false);
        media.getLayoutParams().height = 1200;
        toolbar.getLayoutParams().height = 1300;
        media.requestLayout();
        idle();
        open(141);
        assertEquals("the row has no room to go down", 0f, toolbar.getTranslationY(), 0f);
        assertEquals("the card ends where the row starts", 1150f / 1200f, media.getScaleY(), 0.0001f);
        assertEquals("from its top", 0f, media.getTranslationY(), 0f);
        assertEquals(top(page), top(media));
        Settings.KEEP_STORY_BUTTONS_BELOW.save(false);
        frame();
        assertEquals("the switch going off gives it its size back", 1f, media.getScaleY(), 0f);
        Settings.KEEP_STORY_BUTTONS_BELOW.save(true);
        media.getLayoutParams().height = 1300;
        media.requestLayout();
        idle();
        frame();
        assertEquals("a card filling the page keeps its size", 1f, media.getScaleY(), 0f);
    }

    @Test
    public void aBuildWithoutTheHeaderIsReportedAndStillMovesTheBox() {
        StoryButtonsRoom.putIdForTests(controller.get(), StoryButtonsRoom.HEADER, 0);
        open(141);
        assertEquals(0f, header.getTranslationY(), 0f);
        assertEquals(190f, toolbar.getTranslationY(), 0f);
        assertTrue(HookStatus.missing(FamilyNames.STORY_BUTTONS_ROOM).toString(),
                HookStatus.missing(FamilyNames.STORY_BUTTONS_ROOM).toString().contains(StoryButtonsRoom.HEADER));
    }
}
