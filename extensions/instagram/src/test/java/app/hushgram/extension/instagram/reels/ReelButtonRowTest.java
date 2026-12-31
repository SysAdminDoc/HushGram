/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Reel buttons in a row (#904): the column beside a reel shows as a row by the author's name. The
 * page is built the way Instagram 457's reel page is: buttons 88 wide in a column 16 in from the
 * right edge, each count right under its button, and the name row near the bottom with a small
 * view after the name.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelButtonRowTest {
    private static final int WIDE = 720;
    private static final int TALL = 1504;
    private static final int BUTTON = 88;
    private static final int COUNT = 47;
    private static final int NAME_LEFT = 32;
    private static final int NAME_WIDE = 288;
    private static final int NAME_TALL = 108;
    private static final int NAME_TOP = 1348;
    private static final int AFTER_NAME = 16;
    private static final int BUTTONS_END = 704;
    private static final float EPSILON = 0.01f;

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private ActivityController<Activity> controller;
    private Activity activity;
    private FrameLayout root;
    private FrameLayout page;
    private FrameLayout chrome;
    private FrameLayout info;
    private View author;
    private View afterName;
    private LinearLayout column;
    private View like;
    private View likeCount;
    private View comment;
    private View share;
    private View shareCount;
    private View download;
    private View more;
    private float gap;
    private int authorId;
    private int nameId;
    private int photoId;

    @Before
    public void prepare() {
        resetAll();
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = controller.get();
        gap = ReelButtonRow.GAP_DP * activity.getResources().getDisplayMetrics().density;
        int pagerId = View.generateViewId();
        int columnId = View.generateViewId();
        authorId = View.generateViewId();
        nameId = View.generateViewId();
        photoId = View.generateViewId();
        ReelButtonRow.idForTests(activity, ReelButtonRow.PAGER, pagerId);
        ReelButtonRow.idForTests(activity, ReelButtonRow.COLUMN, columnId);
        ReelButtonRow.idForTests(activity, ReelButtonRow.AUTHOR, authorId);
        ReelButtonRow.idForTests(activity, "clips_author_username", nameId);
        ReelButtonRow.idForTests(activity, "clips_author_profile_pic", photoId);

        root = new FrameLayout(activity);
        FrameLayout pager = new FrameLayout(activity);
        pager.setId(pagerId);
        FrameLayout list = new FrameLayout(activity);
        page = new FrameLayout(activity);
        chrome = new FrameLayout(activity);

        info = new FrameLayout(activity);
        author = new View(activity);
        author.setId(authorId);
        author.setClickable(true);
        FrameLayout.LayoutParams name = new FrameLayout.LayoutParams(NAME_WIDE, NAME_TALL);
        name.leftMargin = NAME_LEFT;
        info.addView(author, name);
        afterName = new View(activity);
        afterName.setClickable(true);
        FrameLayout.LayoutParams after = new FrameLayout.LayoutParams(AFTER_NAME, 28);
        after.leftMargin = NAME_LEFT + NAME_WIDE;
        after.topMargin = 50;
        info.addView(afterName, after);
        FrameLayout.LayoutParams infoAt = new FrameLayout.LayoutParams(616, NAME_TALL, Gravity.BOTTOM | Gravity.START);
        infoAt.bottomMargin = TALL - NAME_TOP - NAME_TALL;
        chrome.addView(info, infoAt);

        column = new LinearLayout(activity);
        column.setId(columnId);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, 0, 16, 32);
        like = button("Like", BUTTON, 0);
        likeCount = button("Like number is 113", COUNT, 0);
        comment = button("Comment", BUTTON, 0);
        share = button("Share", BUTTON, 16);
        shareCount = button("Reshare number is 1", COUNT, 0);
        download = button("Download", BUTTON, 0);
        more = button("More", BUTTON, 16);
        FrameLayout.LayoutParams columnAt = new FrameLayout.LayoutParams(BUTTON + 16, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        columnAt.bottomMargin = 20;
        chrome.addView(column, columnAt);

        page.addView(chrome, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        list.addView(page, new FrameLayout.LayoutParams(WIDE, TALL));
        pager.addView(list, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(pager, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        activity.setContentView(root);
        layout();
    }

    @After
    public void restore() {
        resetAll();
        controller.pause().stop().destroy();
    }

    private static void resetAll() {
        ReelButtonRow.resetForTests();
        ReelViewCount.forgetForTests();
        Settings.REEL_BUTTONS_IN_A_ROW.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** One of the column's buttons, [tall] high, [above] under the one before it. */
    private View button(String description, int tall, int above) {
        View view = new View(activity);
        view.setClickable(true);
        view.setContentDescription(description);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(BUTTON, tall);
        params.topMargin = above;
        column.addView(view, params);
        return view;
    }

    private void layout() {
        ShadowLooper.idleMainLooper();
        root.measure(View.MeasureSpec.makeMeasureSpec(WIDE, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(TALL, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, WIDE, TALL);
    }

    /** A layout and a frame, then the layout the new stand-ins ask for and the frame after it. */
    private void settle() {
        frame();
        layout();
        frame();
    }

    private void frame() {
        root.getViewTreeObserver().dispatchOnGlobalLayout();
        root.getViewTreeObserver().dispatchOnPreDraw();
    }

    private void on() {
        Settings.REEL_BUTTONS_IN_A_ROW.save(true);
        ReelButtonRow.watch(activity);
    }

    private List<View> originals() {
        List<View> found = new ArrayList<>();
        for (ReelButtonRow.Button button : ReelButtonRow.buttonsForTests(page)) found.add(button.original);
        return found;
    }

    private ReelButtonRow.Button standIn(View original) {
        for (ReelButtonRow.Button button : ReelButtonRow.buttonsForTests(page)) {
            if (button.original == original) return button;
        }
        throw new AssertionError("no stand-in for " + original.getContentDescription());
    }

    private static float drawnLeft(View view) {
        return view.getLeft() + view.getTranslationX();
    }

    private static float drawnTop(View view) {
        return view.getTop() + view.getTranslationY();
    }

    /** The row's slots side by side: like and its count, comment, share and its count, download, more. */
    private float rowWide() {
        return 5 * BUTTON + 4 * gap;
    }

    /**
     * #1065: a row holds its page, the page's column and its stand-ins, so a row kept in the weak map for a page off
     * the window kept that page forever, and every reel swiped past with it. Thirty reels swiped through the pager
     * leave none of the old pages held, and the page in front still has its row.
     */
    @Test
    public void reelsSwipedPastAreLetGo() throws Exception {
        on();
        settle();
        ViewGroup list = (ViewGroup) page.getParent();
        List<java.lang.ref.WeakReference<View>> swiped = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            swiped.add(swapInANewPage(list, column.getId(), author.getId()));
            layout();
            settle();
        }
        View front = list.getChildAt(0);
        assertEquals("the reel in front has its row", 3, ReelButtonRow.buttonsForTests((FrameLayout) front).size());
        front = null;
        swiped.remove(swiped.size() - 1);
        int held = swiped.size();
        for (int round = 0; round < 10 && held > 0; round++) {
            System.gc();
            Thread.sleep(20);
            held = 0;
            for (java.lang.ref.WeakReference<View> each : swiped) {
                if (each.get() != null) held++;
            }
        }
        assertEquals("reels swiped past and still held, of " + swiped.size(), 0, held);
    }

    /**
     * Swaps the page in [list] for a new reel with an author's name and a column of three buttons, the way the pager
     * drops a page it swiped past. Only a weak reference to the new page comes back.
     */
    private static java.lang.ref.WeakReference<View> swapInANewPage(ViewGroup list, int columnId, int authorId) {
        android.content.Context context = list.getContext();
        list.removeAllViews();
        FrameLayout next = new FrameLayout(context);
        FrameLayout layer = new FrameLayout(context);
        View name = new View(context);
        name.setId(authorId);
        name.setClickable(true);
        FrameLayout.LayoutParams nameAt = new FrameLayout.LayoutParams(NAME_WIDE, NAME_TALL, Gravity.BOTTOM | Gravity.START);
        nameAt.leftMargin = NAME_LEFT;
        nameAt.bottomMargin = TALL - NAME_TOP - NAME_TALL;
        layer.addView(name, nameAt);
        LinearLayout buttons = new LinearLayout(context);
        buttons.setId(columnId);
        buttons.setOrientation(LinearLayout.VERTICAL);
        for (String description : new String[]{"Like", "Comment", "Share"}) {
            View button = new View(context);
            button.setClickable(true);
            button.setContentDescription(description);
            buttons.addView(button, new LinearLayout.LayoutParams(BUTTON, BUTTON));
        }
        FrameLayout.LayoutParams columnAt = new FrameLayout.LayoutParams(BUTTON + 16, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        columnAt.bottomMargin = 20;
        layer.addView(buttons, columnAt);
        next.addView(layer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        list.addView(next, new FrameLayout.LayoutParams(WIDE, TALL));
        return new java.lang.ref.WeakReference<>(next);
    }

    @Test
    public void offLeavesTheColumnAlone() {
        ReelButtonRow.watch(activity);
        settle();

        assertEquals(View.VISIBLE, column.getVisibility());
        assertTrue(ReelButtonRow.buttonsForTests(page).isEmpty());
        assertEquals(1, page.getChildCount());
    }

    @Test
    public void theColumnHidesAndEachButtonGetsAStandInInOrder() {
        on();
        settle();

        assertEquals("hidden, so it takes no touches either", View.INVISIBLE, column.getVisibility());
        assertEquals(Arrays.asList(like, likeCount, comment, share, shareCount, download, more), originals());
        for (ReelButtonRow.Button button : ReelButtonRow.buttonsForTests(page)) {
            assertSame("the stand-ins are on the reel's own page", page, button.getParent());
            assertEquals(button.original.getContentDescription(), button.getContentDescription());
            assertEquals(button.original.getWidth(), button.getWidth());
            assertEquals(button.original.getHeight(), button.getHeight());
        }
    }

    /**
     * A layout once the row is up keeps it as it is: the column this hid still counts as showing, so
     * the row isn't taken down and made again on every layout, which asked for another layout each time.
     */
    @Test
    public void aLayoutAfterTheRowIsUpKeepsIt() {
        on();
        frame();
        ReelButtonRow.Button first = standIn(like);
        assertEquals(View.INVISIBLE, column.getVisibility());

        frame();

        assertEquals("still hidden", View.INVISIBLE, column.getVisibility());
        assertSame("the same stand-in, nothing made again", first, standIn(like));
    }

    @Test
    public void theRowEndsWhereTheButtonsEndAndCentersOnTheName() {
        on();
        settle();

        float roomBeside = BUTTONS_END - (NAME_LEFT + NAME_WIDE + AFTER_NAME) - gap;
        float scale = roomBeside / rowWide();
        assertTrue("drawn smaller to fit beside the name: " + scale, scale < 1f && scale >= ReelButtonRow.SMALLEST);
        ReelButtonRow.Button first = standIn(like);
        assertEquals(scale, first.getScaleX(), EPSILON);
        assertEquals(scale, first.getScaleY(), EPSILON);
        assertEquals(0f, first.getPivotX(), 0f);
        assertEquals("starts a gap after what follows the name", NAME_LEFT + NAME_WIDE + AFTER_NAME + gap,
                drawnLeft(first), EPSILON);
        ReelButtonRow.Button last = standIn(more);
        assertEquals("ends where the column's buttons end", BUTTONS_END, drawnLeft(last) + BUTTON * scale, EPSILON);
        float rowTall = (BUTTON + COUNT) * scale;
        assertEquals("centered on the name's row", NAME_TOP + NAME_TALL / 2f - rowTall / 2f, drawnTop(first), EPSILON);
        assertEquals("a count stays under its button", drawnTop(first) + BUTTON * scale,
                drawnTop(standIn(likeCount)), EPSILON);
        assertEquals(drawnLeft(first), drawnLeft(standIn(likeCount)), EPSILON);
        assertEquals("the next button comes a gap later", drawnLeft(first) + (BUTTON + gap) * scale,
                drawnLeft(standIn(comment)), EPSILON);
        assertEquals("every button's top lines up", drawnTop(first), drawnTop(standIn(comment)), EPSILON);
        assertEquals(drawnTop(standIn(share)) + BUTTON * scale, drawnTop(standIn(shareCount)), EPSILON);
    }

    @Test
    public void aRowTooLongForTheNameGoesOnItsOwnLineAbove() {
        afterName.setVisibility(View.GONE);
        author.getLayoutParams().width = 520;
        layout();
        on();
        settle();

        ReelButtonRow.Button first = standIn(like);
        assertTrue("past the smallest beside the name", (BUTTONS_END - NAME_LEFT - 520 - gap) / rowWide()
                < ReelButtonRow.SMALLEST);
        assertEquals("full size, since the line has room", 1f, first.getScaleX(), EPSILON);
        float rowTall = BUTTON + COUNT;
        assertEquals("just above the name's row", NAME_TOP - gap - rowTall, drawnTop(first), EPSILON);
        assertEquals(BUTTONS_END - rowWide(), drawnLeft(first), EPSILON);
        assertEquals(BUTTONS_END, drawnLeft(standIn(more)) + BUTTON, EPSILON);
    }

    /**
     * A small button flush under a count, as Instagram 457 puts one under the share count, gets its
     * own place in the row. Only the count right under a button stays under it.
     */
    @Test
    public void aSmallButtonUnderACountGetsItsOwnPlace() {
        View small = new View(activity);
        small.setClickable(true);
        small.setContentDescription("Small");
        column.addView(small, column.indexOfChild(shareCount) + 1, new LinearLayout.LayoutParams(53, 53));
        layout();
        on();
        settle();

        assertEquals(Arrays.asList(like, likeCount, comment, share, shareCount, small, download, more), originals());
        ReelButtonRow.Button first = standIn(like);
        float scale = first.getScaleX();
        assertEquals("on the row's line, not under the share count", drawnTop(first), drawnTop(standIn(small)), EPSILON);
        assertEquals("a gap after share's place", drawnLeft(standIn(share)) + (BUTTON + gap) * scale,
                drawnLeft(standIn(small)), EPSILON);
        assertEquals("the share count stays under share", drawnTop(standIn(share)) + BUTTON * scale,
                drawnTop(standIn(shareCount)), EPSILON);
    }

    /**
     * Show view counts on reels (#936) puts the view count under the comment count, or right under
     * Comment when that count is hidden. Either way it stays in Comment's place in the row, under
     * what's above it, and doesn't take a place of its own.
     */
    @Test
    public void aViewCountStaysUnderComment() {
        View commentCount = new View(activity);
        commentCount.setClickable(true);
        commentCount.setContentDescription("Comment number is 2");
        column.addView(commentCount, column.indexOfChild(comment) + 1, new LinearLayout.LayoutParams(BUTTON, COUNT));
        View views = new View(activity);
        views.setClickable(true);
        views.setContentDescription(ReelViewCount.description(1234));
        column.addView(views, column.indexOfChild(commentCount) + 1, new LinearLayout.LayoutParams(BUTTON, COUNT));
        layout();
        on();
        settle();

        assertEquals(Arrays.asList(like, likeCount, comment, commentCount, views, share, shareCount, download, more), originals());
        float scale = standIn(like).getScaleX();
        assertEquals("the comment count under Comment", drawnTop(standIn(comment)) + BUTTON * scale,
                drawnTop(standIn(commentCount)), EPSILON);
        assertEquals("the view count under the comment count", drawnTop(standIn(commentCount)) + COUNT * scale,
                drawnTop(standIn(views)), EPSILON);
        assertEquals("in Comment's place", drawnLeft(standIn(comment)), drawnLeft(standIn(views)), EPSILON);
        assertEquals("Share keeps the place after Comment's", drawnLeft(standIn(comment)) + (BUTTON + gap) * scale,
                drawnLeft(standIn(share)), EPSILON);
    }

    /** With the comment count hidden, the view count sits right under Comment, in Comment's place. */
    @Test
    public void aViewCountRightUnderCommentStaysUnderIt() {
        View views = new View(activity);
        views.setClickable(true);
        views.setContentDescription(ReelViewCount.description(1));
        column.addView(views, column.indexOfChild(comment) + 1, new LinearLayout.LayoutParams(BUTTON, COUNT));
        layout();
        on();
        settle();

        assertEquals(Arrays.asList(like, likeCount, comment, views, share, shareCount, download, more), originals());
        float scale = standIn(like).getScaleX();
        assertEquals("right under Comment", drawnTop(standIn(comment)) + BUTTON * scale, drawnTop(standIn(views)), EPSILON);
        assertEquals("in Comment's place", drawnLeft(standIn(comment)), drawnLeft(standIn(views)), EPSILON);
    }

    /** A count of the same size that isn't a view count, under a count, still gets a place of its own. */
    @Test
    public void aCountUnderACountThatIsNotAViewCountGetsItsOwnPlace() {
        View commentCount = new View(activity);
        commentCount.setClickable(true);
        commentCount.setContentDescription("Comment number is 2");
        column.addView(commentCount, column.indexOfChild(comment) + 1, new LinearLayout.LayoutParams(BUTTON, COUNT));
        View other = new View(activity);
        other.setClickable(true);
        other.setContentDescription("1,234 plays");
        column.addView(other, column.indexOfChild(commentCount) + 1, new LinearLayout.LayoutParams(BUTTON, COUNT));
        layout();
        on();
        settle();

        float scale = standIn(like).getScaleX();
        assertEquals("on the row's line", drawnTop(standIn(like)), drawnTop(standIn(other)), EPSILON);
        assertEquals("a gap after Comment's place", drawnLeft(standIn(comment)) + (BUTTON + gap) * scale,
                drawnLeft(standIn(other)), EPSILON);
    }

    @Test
    public void theRowFollowsTheNameWhenItMoves() {
        on();
        settle();
        float before = drawnTop(standIn(comment));

        info.setTranslationY(-120f);
        frame();

        assertEquals(before - 120f, drawnTop(standIn(comment)), EPSILON);
    }

    // Instagram 457's author view is a column (#955): the picture and the name on the top row, Follow
    // after them, and a line under them for each of the audio, who follows them and the post time.
    private static final int PHOTO = 64;
    private static final int NAME_AT = 76;
    private static final int NAME_ONLY = 160;
    /** Where the name starts down the column, and how tall it is. */
    private static final int NAME_DOWN = 12;
    private static final int NAME_ROW = 40;
    private static final int FOLLOW_AT = 248;
    private static final int FOLLOW_WIDE = 72;
    private static final int LINE_TALL = 32;
    private static final int LINE_GAP = 4;
    /** Where the author's column ends, above the caption. */
    private static final int COLUMN_BOTTOM = NAME_TOP + NAME_TALL;

    /**
     * Puts Instagram 457's author column in the name's place, ending [below] over where the name ended,
     * with Follow after the name when [follow], and [lines] lines [lineWide] wide under the name's row:
     * views of their own when [lineViews], else drawn by the column itself. Answers the column.
     */
    private FrameLayout authorColumn(boolean follow, int lines, int lineWide, boolean lineViews, int below) {
        info.removeView(author);
        afterName.setVisibility(View.GONE);
        info.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
        FrameLayout column = new FrameLayout(activity);
        column.setId(authorId);
        column.setClickable(true);
        inColumn(column, photoId, 0, 0, PHOTO, PHOTO).setClickable(true);
        inColumn(column, nameId, NAME_AT, NAME_DOWN, NAME_ONLY, NAME_ROW).setClickable(true);
        if (follow) inColumn(column, View.NO_ID, FOLLOW_AT, NAME_DOWN, FOLLOW_WIDE, NAME_ROW).setClickable(true);
        for (int i = 0; i < lines && lineViews; i++) {
            inColumn(column, View.NO_ID, 0, PHOTO + LINE_GAP + i * (LINE_TALL + LINE_GAP), lineWide, LINE_TALL).setClickable(true);
        }
        int rowWide = follow ? FOLLOW_AT + FOLLOW_WIDE : NAME_AT + NAME_ONLY;
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(lines > 0 ? Math.max(rowWide, lineWide) : rowWide,
                columnTall(lines), Gravity.BOTTOM | Gravity.START);
        at.leftMargin = NAME_LEFT;
        at.bottomMargin = below;
        info.addView(column, at);
        layout();
        return column;
    }

    private View inColumn(FrameLayout column, int id, int left, int top, int wide, int tall) {
        View view = new View(activity);
        view.setId(id);
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(wide, tall);
        at.leftMargin = left;
        at.topMargin = top;
        column.addView(view, at);
        return view;
    }

    private static int columnTall(int lines) {
        return PHOTO + lines * (LINE_GAP + LINE_TALL);
    }

    /**
     * Asserts the row is beside the name's row of a column whose top is [top]: a gap after what ends
     * the row at [rowEnd], drawn as small as that room needs, ending where the column's buttons end,
     * and reaching no lower than the name itself.
     */
    private void assertBesideTheName(String what, float top, float rowEnd) {
        assertBesideTheName(what, top, rowEnd, top + NAME_DOWN + NAME_ROW);
    }

    /** {@link #assertBesideTheName(String, float, float)} for a name ending at [nameEnd] in the page. */
    private void assertBesideTheName(String what, float top, float rowEnd, float nameEnd) {
        float scale = Math.min(1f, (BUTTONS_END - rowEnd - gap) / rowWide());
        assertTrue(what + ": room beside the name's row", scale >= ReelButtonRow.SMALLEST);
        ReelButtonRow.Button first = standIn(like);
        assertEquals(what + ": drawn to the room beside the name", scale, first.getScaleX(), EPSILON);
        assertEquals(what + ": a gap after the name's row", rowEnd + gap, drawnLeft(first), EPSILON);
        assertEquals(what + ": ends where the buttons end", BUTTONS_END, drawnLeft(standIn(more)) + BUTTON * scale, EPSILON);
        float rowTall = (BUTTON + COUNT) * scale;
        float centered = top + PHOTO / 2f - rowTall / 2f;
        assertEquals(what + ": on the name's row, ending no lower than the name",
                Math.min(centered, nameEnd - rowTall), drawnTop(first), EPSILON);
        assertTrue(what + ": clear of the first line under the name", drawnTop(first) + rowTall <= nameEnd + EPSILON);
    }

    /**
     * Puts Instagram 458's author column in the name's place: the picture, and beside it the name
     * with the post time right under it, [lineWide] wide, a view of its own when [lineView], else
     * drawn by the column. The picture is the column's tallest part. Answers the column.
     */
    private FrameLayout authorColumn458(int lineWide, boolean lineView) {
        info.removeView(author);
        afterName.setVisibility(View.GONE);
        info.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
        FrameLayout column = new FrameLayout(activity);
        column.setId(authorId);
        column.setClickable(true);
        inColumn(column, photoId, 0, 0, PHOTO, PHOTO).setClickable(true);
        inColumn(column, nameId, NAME_AT, NAME_458_DOWN, NAME_ONLY, LINE_458).setClickable(true);
        if (lineView) inColumn(column, View.NO_ID, NAME_AT, NAME_458_DOWN + LINE_458, lineWide, LINE_458).setClickable(true);
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(NAME_AT + Math.max(NAME_ONLY, lineWide), PHOTO,
                Gravity.BOTTOM | Gravity.START);
        at.leftMargin = NAME_LEFT;
        info.addView(column, at);
        layout();
        return column;
    }

    /** On Instagram 458 the name starts this far down beside the picture, and it and each line are this tall. */
    private static final int NAME_458_DOWN = 4;
    private static final int LINE_458 = 28;

    /**
     * #955 on Instagram 458: the post time sits right under the name, beside the picture, and reaches
     * further right than the name. The row ended with the picture, so the counts drew over the end of
     * the time. It ends where the name does, above the time.
     */
    @Test
    public void theTimeBesideThePictureStaysClearOfTheRow() {
        authorColumn458(300, true);
        on();
        settle();

        float top = COLUMN_BOTTOM - PHOTO;
        float timeTop = top + NAME_458_DOWN + LINE_458;
        assertBesideTheName("time line as a view", top, NAME_LEFT + NAME_AT + NAME_ONLY, timeTop);
        float rowTall = (BUTTON + COUNT) * standIn(like).getScaleX();
        assertTrue("the counts end above the time", drawnTop(standIn(like)) + rowTall <= timeTop + EPSILON);
    }

    /**
     * #1161, #955: the post time under the name, beside the picture, in two pieces, the second starting
     * past the name's end. That piece counted as following the name on its row, the row had no room
     * left there and went on its own line above the caption. It stays beside the name.
     */
    @Test
    public void aPieceOfTheTimePastTheNameLeavesTheRowBesideTheName() {
        FrameLayout author = authorColumn458(150, true);
        inColumn(author, View.NO_ID, NAME_AT + NAME_ONLY + 8, NAME_458_DOWN + LINE_458, 240, LINE_458).setClickable(true);
        author.getLayoutParams().width = NAME_AT + NAME_ONLY + 8 + 240;
        author.requestLayout();
        layout();
        on();
        settle();

        float top = COLUMN_BOTTOM - PHOTO;
        assertBesideTheName("time in two pieces", top, NAME_LEFT + NAME_AT + NAME_ONLY, top + NAME_458_DOWN + LINE_458);
    }

    /**
     * #1157: Lower the button row moves the row that many dp down from beside the name, under it, and
     * never past the bottom of the author's block, where the caption starts.
     */
    @Test
    public void lowerTheButtonRowMovesItUnderTheNameButNotPastTheAuthor() {
        try {
            authorColumn458(150, true);
            on();
            settle();
            ReelButtonRow.Button first = standIn(like);
            float beside = drawnTop(first);
            float density = activity.getResources().getDisplayMetrics().density;
            float rowTall = (BUTTON + COUNT) * first.getScaleX();
            float blockEnd = COLUMN_BOTTOM;

            Settings.REEL_ROW_LOWER.save(4);
            settle();
            assertEquals("4 dp lower", beside + 4 * density, drawnTop(first), EPSILON);

            Settings.REEL_ROW_LOWER.save(48);
            settle();
            assertEquals("no lower than the author's block", Math.max(beside, blockEnd - rowTall), drawnTop(first), EPSILON);
            assertTrue("the slider reaches the bottom of the block", beside + 48 * density > blockEnd - rowTall);
        } finally {
            Settings.REEL_ROW_LOWER.resetToDefault();
        }
    }

    /** #955 on Instagram 458: the same with the time drawn by the column itself, with no view of its own. */
    @Test
    public void aDrawnTimeBesideThePictureStaysClearOfTheRow() {
        authorColumn458(300, false);
        on();
        settle();

        float top = COLUMN_BOTTOM - PHOTO;
        assertBesideTheName("drawn time line", top, NAME_LEFT + NAME_AT + NAME_ONLY, top + NAME_458_DOWN + LINE_458);
    }

    /**
     * #955: a reel with an audio line under the name, a line as wide as the name's row and Follow,
     * made the author view that wide, and the row went above the name. The row stays beside the name,
     * a gap after Follow.
     */
    @Test
    public void aLineUnderTheNameLeavesTheRowBesideTheName() {
        authorColumn(true, 1, 520, true, 0);
        on();
        settle();

        assertBesideTheName("an audio line", COLUMN_BOTTOM - columnTall(1), NAME_LEFT + FOLLOW_AT + FOLLOW_WIDE);
    }

    /**
     * #955: lines Instagram draws without a view of their own (who follows them, the post time, its
     * seconds) still made the author view tall and wide. The row is beside the name, ending with it.
     */
    @Test
    public void linesDrawnWithoutViewsLeaveTheRowBesideTheName() {
        authorColumn(false, 3, 560, false, 0);
        on();
        settle();

        assertBesideTheName("three drawn lines", COLUMN_BOTTOM - columnTall(3), NAME_LEFT + NAME_AT + NAME_ONLY);
    }

    /**
     * #955: the caption opening moves the author's column up, and closing it brings it back. The row
     * goes with the name's row each time, from the layout it's in at that frame.
     */
    @Test
    public void theRowStaysOnTheNameRowAsTheCaptionOpensAndCloses() {
        FrameLayout author = authorColumn(true, 2, 500, true, 40);
        on();
        settle();
        float rowEnd = NAME_LEFT + FOLLOW_AT + FOLLOW_WIDE;
        assertBesideTheName("caption closed", COLUMN_BOTTOM - 40 - columnTall(2), rowEnd);

        ((FrameLayout.LayoutParams) author.getLayoutParams()).bottomMargin = 400;
        author.requestLayout();
        layout();
        frame();
        assertBesideTheName("caption open", COLUMN_BOTTOM - 400 - columnTall(2), rowEnd);

        ((FrameLayout.LayoutParams) author.getLayoutParams()).bottomMargin = 40;
        author.requestLayout();
        layout();
        frame();
        assertBesideTheName("caption closed again", COLUMN_BOTTOM - 40 - columnTall(2), rowEnd);
    }

    /** #955: a name row too long for the row still sends it above the whole column, as before. */
    @Test
    public void aLongNameStillSendsTheRowAboveTheColumn() {
        FrameLayout author = authorColumn(true, 1, 300, true, 0);
        View name = author.findViewById(nameId);
        name.getLayoutParams().width = 420;
        View follow = author.getChildAt(2);
        ((FrameLayout.LayoutParams) follow.getLayoutParams()).leftMargin = NAME_AT + 420 + 12;
        author.getLayoutParams().width = NAME_AT + 420 + 12 + FOLLOW_WIDE;
        author.requestLayout();
        layout();
        on();
        settle();

        ReelButtonRow.Button first = standIn(like);
        assertEquals("full size on its own line", 1f, first.getScaleX(), EPSILON);
        assertEquals("just above the column", COLUMN_BOTTOM - columnTall(1) - gap - (BUTTON + COUNT), drawnTop(first), EPSILON);
    }

    @Test
    public void standInsFadeWithWhatHoldsTheColumn() {
        on();
        settle();
        ReelButtonRow.Button standIn = standIn(comment);
        assertEquals(1f, standIn.getAlpha(), 0f);

        chrome.setAlpha(0.5f);
        column.setAlpha(0.4f);
        frame();
        assertEquals("clear mode's fade and Burn-in guard's", 0.2f, standIn.getAlpha(), EPSILON);
        assertEquals(View.VISIBLE, standIn.getVisibility());

        chrome.setAlpha(0f);
        frame();
        assertEquals("faded out, it takes no touches", View.INVISIBLE, standIn.getVisibility());

        chrome.setAlpha(1f);
        column.setAlpha(1f);
        chrome.setVisibility(View.INVISIBLE);
        frame();
        assertEquals(View.INVISIBLE, standIn.getVisibility());
    }

    @Test
    public void aButtonAnotherSwitchTakesOutGetsNoStandIn() {
        on();
        settle();
        comment.setVisibility(View.GONE);
        layout();
        settle();

        assertEquals(Arrays.asList(like, likeCount, share, shareCount, download, more), originals());
        assertEquals("the old stand-ins went", 1 + 6, page.getChildCount());
    }

    @Test
    public void aTapAHoldAndAPressAreTheButtonsOwn() {
        int[] taps = new int[1];
        boolean[] held = new boolean[1];
        like.setOnClickListener(v -> taps[0]++);
        more.setLongClickable(true);
        more.setOnLongClickListener(v -> held[0] = true);
        on();
        settle();

        assertTrue("TalkBack's tap", standIn(like).performClick());
        assertEquals(1, taps[0]);
        assertTrue("TalkBack's hold", standIn(more).performLongClick());
        assertTrue(held[0]);

        float[] at = middleOf(standIn(comment));
        long down = SystemClock.uptimeMillis();
        touch(MotionEvent.ACTION_DOWN, at[0], at[1], down);
        idleFor(150);
        assertTrue("a press shows on the button it draws", comment.isPressed());
        touch(MotionEvent.ACTION_UP, at[0], at[1], down);
        ShadowLooper.idleMainLooper();
        assertFalse(comment.isPressed());

        at = middleOf(standIn(like));
        down = SystemClock.uptimeMillis();
        touch(MotionEvent.ACTION_DOWN, at[0], at[1], down);
        touch(MotionEvent.ACTION_UP, at[0], at[1], down);
        ShadowLooper.idleMainLooper();
        assertEquals("a finger's tap", 2, taps[0]);
    }

    /**
     * #954: a finger on a stand-in is the button's own touch, from going down to the lift, at the
     * button's own point. Holding Share shows Instagram's row of friends to send to, which waits for the
     * lift. A long click passed on by hand never told it the finger lifted, and the row stayed up.
     */
    @Test
    public void aHoldOnAStandInIsTheButtonsOwnTouchToTheLift() {
        List<Integer> heard = new ArrayList<>();
        float[] point = new float[2];
        boolean[] held = new boolean[1];
        int[] taps = new int[1];
        share.setLongClickable(true);
        share.setOnLongClickListener(v -> held[0] = true);
        share.setOnClickListener(v -> taps[0]++);
        share.setOnTouchListener((v, event) -> {
            heard.add(event.getActionMasked());
            point[0] = event.getX();
            point[1] = event.getY();
            return false;
        });
        on();
        settle();

        float[] at = middleOf(standIn(share));
        long down = SystemClock.uptimeMillis();
        touch(MotionEvent.ACTION_DOWN, at[0], at[1], down);
        assertEquals("the middle of the button itself", BUTTON / 2f, point[0], 0.5f);
        assertEquals(BUTTON / 2f, point[1], 0.5f);
        idleFor(ViewConfiguration.getLongPressTimeout() + 200);
        assertTrue("held", held[0]);
        touch(MotionEvent.ACTION_MOVE, at[0] + 1, at[1], down);
        touch(MotionEvent.ACTION_UP, at[0] + 1, at[1], down);
        ShadowLooper.idleMainLooper();

        assertEquals("the button heard the whole touch, the lift too",
                Arrays.asList(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP), heard);
        assertFalse("let go", share.isPressed());
        assertEquals("a hold isn't a tap", 0, taps[0]);
    }

    /**
     * #954, #955: going back to a reel, Instagram can hand the column's buttons back in another order
     * than they show in, the bottom one first. The row goes by where each one shows, top to bottom, so
     * Like stays first and each count stays under its own button.
     */
    @Test
    public void aColumnHandedBackInAnotherOrderStillReadsTopToBottom() {
        View[] views = {like, likeCount, comment, share, shareCount, download, more};
        int[] above = {0, 0, 0, 16, 0, 0, 16};
        column.removeAllViews();
        chrome.removeView(column);
        FrameLayout shuffled = new FrameLayout(activity);
        shuffled.setId(column.getId());
        shuffled.setPadding(0, 0, 16, 32);
        int[] tops = new int[views.length];
        int top = 0;
        for (int i = 0; i < views.length; i++) {
            top += above[i];
            tops[i] = top;
            top += views[i] == likeCount || views[i] == shareCount ? COUNT : BUTTON;
        }
        for (int i = views.length - 1; i >= 0; i--) {
            FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(BUTTON,
                    views[i] == likeCount || views[i] == shareCount ? COUNT : BUTTON);
            at.topMargin = tops[i];
            shuffled.addView(views[i], at);
        }
        FrameLayout.LayoutParams columnAt = new FrameLayout.LayoutParams(BUTTON + 16, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        columnAt.bottomMargin = 20;
        chrome.addView(shuffled, columnAt);
        layout();
        on();
        settle();

        assertEquals(Arrays.asList(like, likeCount, comment, share, shareCount, download, more), originals());
        float scale = standIn(like).getScaleX();
        assertEquals("the like count under Like", drawnTop(standIn(like)) + BUTTON * scale,
                drawnTop(standIn(likeCount)), EPSILON);
        assertEquals(drawnLeft(standIn(like)), drawnLeft(standIn(likeCount)), EPSILON);
        assertEquals("More ends the row where the buttons end", BUTTONS_END, drawnLeft(standIn(more)) + BUTTON * scale,
                EPSILON);
    }

    /** A finger event at [x, y] on the page, sent through the window's content as the system sends it. */
    private void touch(int action, float x, float y, long downAt) {
        MotionEvent event = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, x, y, 0);
        try {
            root.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    /** The middle of [standIn] where it's drawn on the page. */
    private static float[] middleOf(ReelButtonRow.Button standIn) {
        float scale = standIn.getScaleX();
        return new float[]{drawnLeft(standIn) + standIn.getWidth() * scale / 2f,
                drawnTop(standIn) + standIn.getHeight() * scale / 2f};
    }

    private static void idleFor(long millis) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    @Test
    public void aGoneColumnHasNoRow() {
        column.setVisibility(View.GONE);
        layout();
        on();
        settle();

        assertTrue(ReelButtonRow.buttonsForTests(page).isEmpty());
        assertEquals(View.GONE, column.getVisibility());
    }

    @Test
    public void turningItOffPutsTheColumnBack() {
        on();
        settle();
        assertEquals(View.INVISIBLE, column.getVisibility());

        Settings.REEL_BUTTONS_IN_A_ROW.save(false);
        frame();

        assertEquals(View.VISIBLE, column.getVisibility());
        assertEquals("the stand-ins went", 1, page.getChildCount());
        assertTrue(ReelButtonRow.buttonsForTests(page).isEmpty());
    }

    @Test
    public void pausedPutsTheColumnBack() {
        on();
        settle();
        assertEquals(View.INVISIBLE, column.getVisibility());

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        frame();

        assertEquals(View.VISIBLE, column.getVisibility());
        assertEquals(1, page.getChildCount());
    }

    @Test
    public void fadedOrInvisibleMoreButtonStaysInTheRow() {
        more.setAlpha(0f);
        more.setVisibility(View.INVISIBLE);
        comment.setVisibility(View.GONE);
        on();
        settle();

        assertEquals("More stays visible", View.VISIBLE, more.getVisibility());
        assertEquals(1f, more.getAlpha(), EPSILON);
        assertTrue("More gets a stand-in", originals().contains(more));
        assertEquals("GONE button stays hidden", View.GONE, comment.getVisibility());
    }

    @Test
    public void sharePopupCentersAboveHorizontalShareButtonAndClamps() {
        int[] centered = ReelButtonRow.sharePopupPosition(
                300, 200, 80,   // popupTop, popupWidth, popupHeight (gap above = 120px)
                500, 200, 400,  // shareTop, shareCenterX, screenWidth
                1f);
        assertEquals(100, centered[0]);
        assertEquals(410, centered[1]);

        int[] clampedRight = ReelButtonRow.sharePopupPosition(300, 200, 80, 500, 320, 400, 1f);
        assertEquals(192, clampedRight[0]);
        assertEquals(410, clampedRight[1]);

        int[] clampedLeft = ReelButtonRow.sharePopupPosition(300, 200, 80, 500, 40, 400, 1f);
        assertEquals(8, clampedLeft[0]);
        assertEquals(410, clampedLeft[1]);

        assertTrue(ReelButtonRow.sharePopupPosition(300, 100, 80, 500, 200, 400, 1f) == null);
        assertTrue(ReelButtonRow.sharePopupPosition(410, 200, 80, 500, 200, 400, 1f) == null);
        assertTrue(ReelButtonRow.sharePopupPosition(100, 200, 80, 500, 200, 400, 1f) == null);
    }
}
