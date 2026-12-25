/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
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
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.stories.StoryButtonsRoom;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * A whole story's frame with Stories fill the screen on: what its first draw shows (#618) and where
 * it sits under the story's header (#1076).
 *
 * <p>The phone is 720x1600, a 20:9 screen like the Infinix Hot 10 Play in #1076, where a story as wide
 * as the screen is 1280 tall. The story's page holds the header at its top, 250 px of it: 48 px under
 * the status bar, a 6 px progress bar 16 px down and a 150 px name row 30 px under that. Gesture
 * navigation gives the page the whole 1600 px with 48 px of bars at the bottom, so a centered story
 * starts at 160, 90 px under the header's bottom. Three-button navigation ends the page at the button
 * bar, 96 px higher, so a centered story starts at 112, or runs under the bar on a page that doesn't
 * stop there. Each draw is played the way a window goes: layout, then the pre-draw, again while a draw
 * is held back.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37}, qualifiers = "w360dp-h800dp-xhdpi")
public class WholeStoryFrameTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final int WIDE = 720;
    private static final int TALL = 1600;
    private static final int WHOLE = 1280;
    private static final int STATUS_BAR = 48;
    private static final int GESTURE_BAR = 48;
    private static final int BUTTON_BAR = 96;
    private static final int HEADER = 250;
    private static final int REPLY_ROW = 120;

    private ActivityController<Activity> controller;
    private FrameLayout page;
    private FrameLayout media;
    private FrameLayout room;
    private View frame;
    private View footer;
    private final Object holder = new Object();

    @Before
    public void setUp() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        StoryButtonsRoom.resetForTests();
        Settings.FILL_STORY_SCREEN.save(true);
        Settings.WHOLE_STORY_IN_STORY_MENU.save(true);
        controller = Robolectric.buildActivity(Activity.class);
        controller.get().setTheme(android.R.style.Theme_Material_NoActionBar);
        controller.create();
    }

    @After
    public void tearDown() {
        for (View each : new java.util.ArrayList<>(ReelFill.PLACERS.keySet())) {
            if (each != null) ReelFill.forget(each);
        }
        StoryWhole.resetForTests();
        StoryButtonsRoom.resetForTests();
        ReelFill.SHARED_REELS.clear();
        ReelFill.SHARED_FRAMES.clear();
        Settings.FILL_STORY_SCREEN.resetToDefault();
        Settings.WHOLE_STORY_IN_STORY_MENU.resetToDefault();
        HookStatus.clear();
    }

    /**
     * Opens the story viewer: a page ending [pageGap] px above the window's bottom, with [barsBottom] px
     * of system bars there, a header [headerHeight] tall, the reply box row showing when [replyBox], and
     * Instagram's frame over the whole page in [storyRoom], or no room yet when that's null.
     */
    private void open(int pageGap, int barsBottom, int headerHeight, boolean replyBox, FrameLayout storyRoom) {
        Activity activity = controller.get();
        int pageId = View.generateViewId();
        int mediaId = View.generateViewId();
        int headerId = View.generateViewId();
        int toolbarId = View.generateViewId();
        int footerId = View.generateViewId();
        // Instagram's names for the story page's views, which the header and reply box are found by.
        StoryButtonsRoom.putIdForTests(activity, "reel_view_group", pageId);
        StoryButtonsRoom.putIdForTests(activity, "reel_viewer_media_layout", mediaId);
        StoryButtonsRoom.putIdForTests(activity, "reel_viewer_header_container", headerId);
        StoryButtonsRoom.putIdForTests(activity, "reel_item_toolbar_container", toolbarId);
        StoryButtonsRoom.putIdForTests(activity, "reel_item_toolbar_footer_container", footerId);
        StoryButtonsRoom.barsForTests(STATUS_BAR, barsBottom);

        page = new FrameLayout(activity);
        page.setId(pageId);
        media = new FrameLayout(activity);
        media.setId(mediaId);
        room = storyRoom;
        if (room != null) {
            frame = new FrameLayout(activity);
            room.addView(frame, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            media.addView(room, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        }
        LinearLayout header = new LinearLayout(activity);
        header.setId(headerId);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(0, STATUS_BAR, 0, 0);
        LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(MATCH_PARENT, 6);
        bar.topMargin = 16;
        header.addView(new View(activity), bar);
        LinearLayout.LayoutParams name = new LinearLayout.LayoutParams(MATCH_PARENT, headerHeight - STATUS_BAR - 16 - 6 - 30);
        name.topMargin = 30;
        header.addView(new View(activity), name);
        media.addView(header, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP));
        page.addView(media, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        FrameLayout toolbar = new FrameLayout(activity);
        toolbar.setId(toolbarId);
        FrameLayout row = new FrameLayout(activity);
        row.setId(footerId);
        row.setPadding(0, 0, 0, pageGap > 0 ? 0 : barsBottom);
        row.setVisibility(replyBox ? View.VISIBLE : View.GONE);
        footer = row;
        toolbar.addView(row, new FrameLayout.LayoutParams(MATCH_PARENT,
                REPLY_ROW + (pageGap > 0 ? 0 : barsBottom), Gravity.BOTTOM));
        page.addView(toolbar, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        FrameLayout window = new FrameLayout(activity);
        FrameLayout.LayoutParams placed = new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT);
        placed.bottomMargin = pageGap;
        window.addView(page, placed);
        activity.setContentView(window, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        controller.start().resume().visible();
        ShadowLooper.idleMainLooper();
        View root = page.getRootView();
        assertEquals("the window is the phone's", TALL, root.getHeight());
        assertEquals(WIDE, root.getWidth());
        assertEquals("the page starts at the window's top", 0, windowTop(page));
        assertEquals("the page ends " + pageGap + " px above the window's bottom", TALL - pageGap, page.getHeight());
        assertEquals("the header ends at " + headerHeight, headerHeight, header.getHeight());
    }

    private void open(int pageGap, int barsBottom) {
        open(pageGap, barsBottom, HEADER, false, new FrameLayout(controller.get()));
    }

    /** What Instagram's binder and whole-screen story layout do as a story opens on the page. */
    private void instagramLaysOut(int sharedReel) {
        ReelFill.storyBound(holder, sharedReel);
        frame.setLayoutParams(new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        ReelFill.storyFrame(holder, frame);
    }

    /**
     * Plays the window's next frame: layout, then the pre-draw, again while a draw is held back. Answers
     * how many draws were held; the frame's place afterwards is what the draw shows.
     */
    private int nextDraw() {
        View root = page.getRootView();
        ViewTreeObserver tree = root.getViewTreeObserver();
        for (int held = 0; held <= ReelFill.MOST_HELD_DRAWS; held++) {
            root.measure(View.MeasureSpec.makeMeasureSpec(root.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(root.getHeight(), View.MeasureSpec.EXACTLY));
            root.layout(root.getLeft(), root.getTop(), root.getRight(), root.getBottom());
            tree.dispatchOnGlobalLayout();
            if (!tree.dispatchOnPreDraw()) return held;
        }
        throw new AssertionError("no draw after " + (ReelFill.MOST_HELD_DRAWS + 1) + " passes");
    }

    private static int windowTop(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return at[1];
    }

    /** Checks where the last draw showed the story's frame: its top from the page's top, its size, centered across. */
    private void assertDrawn(String what, int top, int width, int height) {
        assertEquals(what + ": the story's top", top, windowTop(frame) - windowTop(page));
        assertEquals(what + ": its height", height, frame.getHeight());
        assertEquals(what + ": its width", width, frame.getWidth());
        assertEquals(what + ": centered across", (WIDE - width) / 2, frame.getLeft());
    }

    /**
     * #1076 with gesture navigation: Show the whole story centers the story 90 px under the header's
     * bottom while the band below stays empty. It moves down to start where the header ends.
     */
    @Test
    public void gestureNavigationPutsTheWholeStoryBelowTheHeader() {
        open(0, GESTURE_BAR);
        instagramLaysOut(0);
        nextDraw();
        assertEquals("an ordinary story fills the page", TALL, frame.getHeight());

        assertEquals(StoryWhole.Offer.WHOLE, StoryWhole.toggle(controller.get()));
        assertEquals("laid out before the draw", 0, nextDraw());
        assertDrawn("gesture bar", HEADER, WIDE, WHOLE);
        assertTrue("above the gesture bar", HEADER + WHOLE <= TALL - GESTURE_BAR);
    }

    /**
     * #1076 with three-button navigation: the page stops at the button bar, so the band above a centered
     * story is 112 px and the header covers the story's top. There's no room for the whole 1280 below
     * the header, so the story shrinks to fit between the header and the page's bottom, still 9:16. A
     * page that runs under the button bar gets the same, above the bar.
     */
    @Test
    public void threeButtonNavigationFitsTheWholeStoryBelowTheHeader() {
        open(BUTTON_BAR, BUTTON_BAR);
        instagramLaysOut(0);
        nextDraw();
        assertEquals(StoryWhole.Offer.WHOLE, StoryWhole.toggle(controller.get()));
        nextDraw();
        int fits = TALL - BUTTON_BAR - HEADER;
        assertDrawn("a page above the buttons", HEADER, Math.round(fits * 9f / 16f), fits);
        assertEquals("1254 of 1280", 1254, fits);
        assertEquals(705, frame.getWidth());
    }

    @Test
    public void threeButtonNavigationUnderAPageThatRunsBehindTheButtons() {
        open(0, BUTTON_BAR);
        instagramLaysOut(0);
        nextDraw();
        assertEquals(StoryWhole.Offer.WHOLE, StoryWhole.toggle(controller.get()));
        nextDraw();
        int fits = TALL - BUTTON_BAR - HEADER;
        assertDrawn("a page behind the buttons", HEADER, Math.round(fits * 9f / 16f), fits);
    }

    /** A shared reel with the reply box showing sits between the header and the reply box, covered by neither. */
    @Test
    public void theReplyBoxKeepsItsRowUnderTheStory() {
        open(0, GESTURE_BAR, HEADER, true, new FrameLayout(controller.get()));
        instagramLaysOut(1);
        nextDraw();
        int replyTop = TALL - GESTURE_BAR - REPLY_ROW;
        assertEquals("the reply box row starts at 1432", replyTop, windowTop(footer));
        int fits = replyTop - HEADER;
        assertDrawn("reply box showing", HEADER, Math.round(fits * 9f / 16f), fits);
    }

    /**
     * #1076 with three-button navigation on a page that runs behind the buttons, its reply row padded for
     * them: a story centered under a header that fits the band above ran 56 px under the reply box. It
     * moves up to end over the box, below the header still, and shrinks to fit there.
     */
    @Test
    public void aCenteredStoryClearOfTheHeaderStaysAboveTheReplyBox() {
        open(0, BUTTON_BAR, 150, true, new FrameLayout(controller.get()));
        instagramLaysOut(1);
        nextDraw();
        int replyTop = TALL - BUTTON_BAR - REPLY_ROW;
        assertEquals("the reply box row starts at 1384", replyTop, windowTop(footer));
        assertTrue("a centered story would end at 1440", (TALL - WHOLE) / 2 + WHOLE > replyTop);
        int fits = replyTop - 150;
        assertDrawn("under a header in the band", 150, Math.round(fits * 9f / 16f), fits);
    }

    /** A header that ends in the band above a centered story, or no header, leaves the story centered. */
    @Test
    public void aHeaderInsideTheBandLeavesTheStoryCentered() {
        open(0, GESTURE_BAR, 150, false, new FrameLayout(controller.get()));
        instagramLaysOut(1);
        assertEquals(0, nextDraw());
        assertDrawn("a short header", (TALL - WHOLE) / 2, WIDE, WHOLE);
        assertEquals(Gravity.CENTER, ((FrameLayout.LayoutParams) frame.getLayoutParams()).gravity);
    }

    /**
     * #618: a story page the pager adds binds before its room is laid out, so the binder's layout goes by
     * the screen, centered. The window's next draw already shows the frame where it ends up, below the
     * header, without a draw of it centered first.
     */
    @Test
    public void aPageBoundBeforeItsLayoutDrawsWholeTheFirstTime() {
        open(0, GESTURE_BAR, HEADER, false, null);
        room = new FrameLayout(controller.get());
        frame = new FrameLayout(controller.get());
        room.addView(frame, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        media.addView(room, 0, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        instagramLaysOut(1);
        assertEquals("not laid out at bind", 0, room.getHeight());
        assertEquals("one draw held for the move", 1, nextDraw());
        assertDrawn("first draw", HEADER, WIDE, WHOLE);
    }

    /**
     * #618: Instagram lays the frame out over the whole screen again after the binder asked, before the
     * story's first draw. That draw still shows the whole story, not its sides cut.
     */
    @Test
    public void aLayoutAfterTheBindDoesntReachTheFirstDraw() {
        open(0, GESTURE_BAR);
        instagramLaysOut(1);
        frame.setLayoutParams(new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        assertEquals("one draw held", 1, nextDraw());
        assertDrawn("first draw", HEADER, WIDE, WHOLE);
        assertEquals("later draws go straight through", 0, nextDraw());
    }

    /**
     * A room that lays its frame out over the whole screen on every pass gets two draws held, then
     * draws as Instagram has it, and the frame is asked about again on its next layout from the binder.
     */
    @Test
    public void aFrameRelaidOnEveryPassHoldsTwoDrawsAtMost() {
        open(0, GESTURE_BAR, HEADER, false, new InsistingRoom(controller.get()));
        instagramLaysOut(1);
        assertEquals(ReelFill.MOST_HELD_DRAWS, nextDraw());
        assertEquals("Instagram's layout drawn", TALL, frame.getHeight());
        assertEquals("given up until the next layout", 0, nextDraw());
        ReelFill.storyFrame(holder, frame);
        assertEquals("asked again", ReelFill.MOST_HELD_DRAWS, nextDraw());
    }

    /** The next story on the page shares nothing: Instagram's whole-screen frame draws as it is. */
    @Test
    public void theNextStoryKeepsInstagramsFrame() {
        open(0, GESTURE_BAR);
        instagramLaysOut(1);
        nextDraw();
        assertEquals(WHOLE, frame.getHeight());

        ReelFill.storyBound(holder, 0);
        frame.setLayoutParams(new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        assertEquals("nothing held before the binder's layout", 0, nextDraw());
        assertEquals(TALL, frame.getHeight());
        ReelFill.storyFrame(holder, frame);
        assertEquals(0, nextDraw());
        assertEquals(TALL, frame.getHeight());
        assertFalse(ReelFill.PLACERS.containsKey(frame));

        Settings.FILL_STORY_SCREEN.save(false);
        instagramLaysOut(1);
        assertEquals("off", 0, nextDraw());
        assertEquals(TALL, frame.getHeight());
    }

    /** A room whose own layout puts its frame back over the whole screen each time it measures. */
    private static final class InsistingRoom extends FrameLayout {
        InsistingRoom(Context context) {
            super(context);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            View child = getChildAt(0);
            if (child != null) child.setLayoutParams(new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }
    }
}
