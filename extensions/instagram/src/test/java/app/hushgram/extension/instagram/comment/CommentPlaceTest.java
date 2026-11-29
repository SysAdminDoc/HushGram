/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.time.Duration;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Keep your place in comments (#895): reopening the same post's comments scrolls back to where you were. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class CommentPlaceTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final int HEIGHT = 1000;

    /**
     * Stands in for Instagram's comments RecyclerView: it scrolls over [content] pixels of comments and
     * tells its scroll listener each move the way RecyclerView's dispatchOnScrolled does, with the
     * scroll position held still and the old one off by the distance moved.
     */
    public static final class Comments extends FrameLayout {
        int content;
        int offset;

        public Comments(Context context, int content) {
            super(context);
            this.content = content;
        }

        @Override
        public CharSequence getAccessibilityClassName() {
            return "androidx.recyclerview.widget.RecyclerView";
        }

        @Override
        public boolean canScrollVertically(int direction) {
            return direction > 0 ? offset < content - getHeight() : offset > 0;
        }

        @Override
        public void scrollBy(int x, int y) {
            int to = Math.max(0, Math.min(Math.max(0, content - getHeight()), offset + y));
            int moved = to - offset;
            offset = to;
            if (moved != 0) onScrollChanged(getScrollX(), getScrollY(), getScrollX(), getScrollY() - moved);
        }
    }

    /** Stands in for a comments screen: androidx Fragment keeps its arguments in this field. */
    public static class Screen {
        public Bundle mArguments;

        Screen(String media, String comment) {
            mArguments = new Bundle();
            mArguments.putString(CommentPlace.MEDIA_ID, media);
            if (comment != null) mArguments.putString(CommentPlace.TARGET_COMMENT_ID, comment);
        }
    }

    private ActivityController<Activity> controller;
    private Activity activity;

    @Before
    public void prepare() {
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.COMMENT_SEARCH.resetToDefault();
        Settings.COMMENT_KEEP_PLACE.save(true);
        CommentPlace.resetForTests();
        HookStatus.clear();
    }

    @After
    public void restore() {
        Settings.COMMENT_SEARCH.resetToDefault();
        Settings.COMMENT_KEEP_PLACE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        CommentPlace.resetForTests();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    /** Opens a comments sheet for [media] with [content] pixels of comments, as the screen's onViewCreated does. */
    private Comments open(String media, int content, String comment) {
        FrameLayout root = new FrameLayout(activity);
        Comments list = new Comments(activity, content);
        root.addView(list, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, HEIGHT));
        CommentSearch.contentShown(new Screen(media, comment), root);
        activity.setContentView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, HEIGHT));
        shadowOf(Looper.getMainLooper()).idle();
        return list;
    }

    private Comments open(String media, int content) {
        return open(media, content, null);
    }

    private static void wait(int millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    @Test
    public void theSwitchStartsOff() {
        assertFalse(Settings.COMMENT_KEEP_PLACE.defaultValue);
    }

    @Test
    public void reopeningTheSamePostsCommentsGoesBackToWhereYouWere() {
        Comments first = open("1", 5000);
        first.scrollBy(0, 1800);
        first.scrollBy(0, -300);
        assertEquals("both moves are added up", 1500, CommentPlace.placeForTests());

        Comments again = open("1", 5000);
        wait(2000);

        assertEquals(1500, again.offset);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(CommentPlace.COUNT_KEPT + " 1"));
        assertNull("Search comments stays off", activity.getWindow().getDecorView().findViewWithTag(CommentSearch.TAG));
    }

    @Test
    public void anotherPostsCommentsStartOver() {
        open("1", 5000).scrollBy(0, 700);

        Comments other = open("2", 5000);
        wait(2000);
        assertEquals("another post opens at the top", 0, other.offset);

        Comments back = open("1", 5000);
        wait(2000);
        assertEquals("one place is kept, and it went with the other post", 0, back.offset);
    }

    /**
     * Instagram's call comes twice as one sheet opens (seen on 457). The list takes one scroll
     * listener, so a second follower took the first one's place, read its steps as your scrolling,
     * and the first went on scrolling a screen at a time past the place until it gave up.
     */
    @Test
    public void twoCallsForOneSheetGoBackOnceAndNoFurther() {
        open("1", 5000).scrollBy(0, 2500);

        FrameLayout root = new FrameLayout(activity);
        Comments again = new Comments(activity, 5000);
        root.addView(again, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, HEIGHT));
        Screen screen = new Screen("1", null);
        CommentSearch.contentShown(screen, root);
        CommentSearch.contentShown(screen, root);
        activity.setContentView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, HEIGHT));
        shadowOf(Looper.getMainLooper()).idle();
        wait((int) CommentPlace.GIVE_UP_MILLIS + 1000);

        assertEquals("back where you were, not past it", 2500, again.offset);
        assertEquals(2500, CommentPlace.placeForTests());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(CommentPlace.COUNT_KEPT + " 1"));

        again.scrollBy(0, 200);
        assertEquals("and your own scrolling still counts", 2700, CommentPlace.placeForTests());
    }

    /**
     * A feed post's comments come back in the same list Instagram kept from the last time, put back
     * at the top. The follower from that last time isn't this sheet's twin, so the list goes back.
     */
    @Test
    public void aListInstagramKeptForTheSamePostGoesBackToo() {
        FrameLayout root = new FrameLayout(activity);
        Comments kept = new Comments(activity, 5000);
        root.addView(kept, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, HEIGHT));
        CommentSearch.contentShown(new Screen("1", null), root);
        activity.setContentView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, HEIGHT));
        shadowOf(Looper.getMainLooper()).idle();
        kept.scrollBy(0, 2172);
        assertEquals(2172, CommentPlace.placeForTests());

        activity.setContentView(new FrameLayout(activity));
        kept.offset = 0;
        wait(5000);
        CommentSearch.contentShown(new Screen("1", null), root);
        CommentSearch.contentShown(new Screen("1", null), root);
        activity.setContentView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, HEIGHT));
        shadowOf(Looper.getMainLooper()).idle();
        wait((int) CommentPlace.GIVE_UP_MILLIS + 1000);

        assertEquals("back where you were, once", 2172, kept.offset);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(CommentPlace.COUNT_KEPT + " 1"));
    }

    /** Comments arrive after the sheet opens, and more load as the list nears its end. */
    @Test
    public void itWaitsForTheCommentsToLoad() {
        open("1", 5000).scrollBy(0, 2500);

        Comments again = open("1", HEIGHT);
        wait(1000);
        assertEquals("nothing to scroll yet", 0, again.offset);

        again.content = 2000;
        wait(500);
        assertEquals("as far as the first page goes", 1000, again.offset);

        again.content = 5000;
        wait(500);
        assertEquals(2500, again.offset);
    }

    @Test
    public void scrollingOnTheWayBackStopsIt() {
        open("1", 5000).scrollBy(0, 2500);
        Comments again = open("1", 1500);
        wait(500);
        assertEquals(500, again.offset);

        again.scrollBy(0, -100);
        again.content = 5000;
        wait(2000);

        assertEquals("left where you scrolled to", 400, again.offset);
        assertEquals(400, CommentPlace.placeForTests());
    }

    @Test
    public void itGivesUpWhenTheCommentsNeverLoad() {
        open("1", 5000).scrollBy(0, 700);
        Comments again = open("1", HEIGHT);
        wait((int) CommentPlace.GIVE_UP_MILLIS + 1000);

        again.content = 5000;
        wait(1000);

        assertEquals("it stopped trying", 0, again.offset);
        assertEquals("and the place is still kept", 700, CommentPlace.placeForTests());
    }

    /** A sheet opened on one comment, from a notification say, is scrolled there by Instagram. */
    @Test
    public void aSheetOpenedOnOneCommentIsLeftToInstagram() {
        open("1", 5000).scrollBy(0, 700);
        Comments again = open("1", 5000, "42");
        wait(2000);
        assertEquals(0, again.offset);
    }

    @Test
    public void offOrPausedNothingIsKept() {
        Settings.COMMENT_KEEP_PLACE.save(false);
        open("1", 5000).scrollBy(0, 700);
        assertEquals(0, CommentPlace.placeForTests());

        Settings.COMMENT_KEEP_PLACE.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        open("1", 5000).scrollBy(0, 700);
        assertEquals(0, CommentPlace.placeForTests());
    }
}
