/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import android.content.Context;

import app.hushgram.extension.instagram.download.CommentGifViewer;
import app.hushgram.extension.instagram.download.CommentPhotoDownload;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** When a tap on a comment opens its GIF full screen, and that the row keeps every other tap. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class CommentGifFullScreenTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final Object comment = new Object();
    private final List<CommentPhotoDownload.GifFile> files = Collections.singletonList(new CommentPhotoDownload.GifFile(
            "https://scontent.cdninstagram.com/g.gif", "https://scontent.cdninstagram.com/g.webp", null, 200, 150));
    private Activity activity;
    private MotionEvent tap;

    /** A screen standing in for the real one, saying what it's told to and noting what it was asked. */
    private static class FakeScreen implements CommentGifFullScreen.Screen {
        boolean onGif = true;
        List<CommentPhotoDownload.GifFile> files = Collections.emptyList();
        boolean opens = true;
        final List<Object> read = new ArrayList<>();
        final List<List<CommentPhotoDownload.GifFile>> opened = new ArrayList<>();
        Activity openedOver;

        public boolean onGif(Activity activity, float x, float y) {
            return onGif;
        }

        public List<CommentPhotoDownload.GifFile> files(Object comment) {
            read.add(comment);
            return files;
        }

        public boolean open(Activity activity, Object comment, List<CommentPhotoDownload.GifFile> files) {
            openedOver = activity;
            opened.add(files);
            return opens;
        }
    }

    @Before
    public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.COMMENT_GIF_FULL_SCREEN.resetToDefault();
        HookStatus.clear();
        activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        long now = SystemClock.uptimeMillis();
        tap = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, 120f, 240f, 0);
    }

    @After
    public void restore() {
        tap.recycle();
        Settings.COMMENT_GIF_FULL_SCREEN.resetToDefault();
        Settings.SHOW_FULL_SCREEN_GIF_NAMES.resetToDefault();
        Settings.FAVORITE_COMMENT_GIFS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** Off to start: the tap goes to the row, and nothing is read or opened. */
    @Test
    public void offToStartTheRowKeepsTheTap() {
        assertEquals(Boolean.FALSE, Settings.COMMENT_GIF_FULL_SCREEN.defaultValue);
        FakeScreen screen = new FakeScreen();
        screen.files = files;
        assertEquals(0, CommentGifFullScreen.tapped(activity, comment, tap));
        assertEquals(0, CommentGifFullScreen.tappedWhen(activity, comment, tap, () -> false, screen));
        assertTrue(screen.read.isEmpty());
        assertTrue(screen.opened.isEmpty());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(FamilyNames.COMMENT_GIF_FULL_SCREEN));
    }

    /** On, a tap on a GIF opens that comment's files over the row's activity and takes the tap. */
    @Test
    public void aTapOnTheGifOpensItAndTakesTheTap() {
        FakeScreen screen = new FakeScreen();
        screen.files = files;
        assertEquals(1, CommentGifFullScreen.tappedWhen(activity, comment, tap, () -> true, screen));
        assertEquals(Collections.singletonList(comment), screen.read);
        assertEquals(1, screen.opened.size());
        assertSame(files, screen.opened.get(0));
        assertSame(activity, screen.openedOver);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(CommentGifFullScreen.COUNT_OPENED));
    }

    /** A tap beside the GIF, or on a comment without one, is the row's, and the files aren't read. */
    @Test
    public void aTapBesideTheGifIsTheRows() {
        FakeScreen screen = new FakeScreen();
        screen.onGif = false;
        screen.files = files;
        assertEquals(0, CommentGifFullScreen.tappedWhen(activity, comment, tap, () -> true, screen));
        assertTrue(screen.read.isEmpty());
        assertTrue(screen.opened.isEmpty());
    }

    /** A GIF with no file to show, or a viewer that didn't open, leaves the tap to the row. */
    @Test
    public void noFileOrNoViewerLeavesTheTapToTheRow() {
        FakeScreen screen = new FakeScreen();
        assertEquals(0, CommentGifFullScreen.tappedWhen(activity, comment, tap, () -> true, screen));
        assertTrue(screen.opened.isEmpty());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(CommentGifFullScreen.COUNT_NO_FILE));

        screen.files = files;
        screen.opens = false;
        assertEquals(0, CommentGifFullScreen.tappedWhen(activity, comment, tap, () -> true, screen));
        assertEquals(1, screen.opened.size());
        assertFalse(HookStatus.report().toString().contains(CommentGifFullScreen.COUNT_OPENED));
    }

    /** No activity, no comment or no tap leaves the tap to the row without asking the screen. */
    @Test
    public void missingPiecesLeaveTheTapToTheRow() {
        FakeScreen screen = new FakeScreen();
        screen.files = files;
        assertEquals(0, CommentGifFullScreen.tappedWhen(new Object(), comment, tap, () -> true, screen));
        assertEquals(0, CommentGifFullScreen.tappedWhen(null, comment, tap, () -> true, screen));
        assertEquals(0, CommentGifFullScreen.tappedWhen(activity, null, tap, () -> true, screen));
        assertEquals(0, CommentGifFullScreen.tappedWhen(activity, comment, null, () -> true, screen));
        assertTrue(screen.read.isEmpty());
        assertTrue(screen.opened.isEmpty());
    }

    /** Anything thrown leaves the tap to the row and says the hook threw. */
    @Test
    public void aThrowLeavesTheTapToTheRowAndIsReported() {
        FakeScreen screen = new FakeScreen() {
            @Override
            public List<CommentPhotoDownload.GifFile> files(Object comment) {
                throw new IllegalStateException("the comment went away");
            }
        };
        assertEquals(0, CommentGifFullScreen.tappedWhen(activity, comment, tap, () -> true, screen));
        String missing = HookStatus.missing(FamilyNames.COMMENT_GIF_FULL_SCREEN).toString();
        assertTrue(missing, missing.contains("'" + CommentGifFullScreen.TAP + "'"));
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }

    /** Only a shown view with the GIF's id covers a point, and only inside its own bounds. */
    @Test
    public void onlyAShownGifViewCoversThePoint() {
        int id = View.generateViewId();
        FrameLayout root = new FrameLayout(activity);
        FrameLayout row = new FrameLayout(activity);
        View gif = new View(activity);
        gif.setId(id);
        row.addView(gif, new FrameLayout.LayoutParams(200, 100));
        root.addView(row, new FrameLayout.LayoutParams(400, 300));
        activity.setContentView(root);
        root.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        row.layout(0, 0, 400, 300);
        gif.layout(50, 60, 250, 160);
        ShadowLooper.idleMainLooper();
        int[] at = new int[2];
        gif.getLocationOnScreen(at);
        View top = activity.getWindow().getDecorView();

        assertTrue(CommentGifFullScreen.covers(top, id, at[0] + 1, at[1] + 1));
        assertTrue(CommentGifFullScreen.covers(top, id, at[0] + 199, at[1] + 99));
        assertFalse("past its right edge", CommentGifFullScreen.covers(top, id, at[0] + 200, at[1] + 1));
        assertFalse("above it", CommentGifFullScreen.covers(top, id, at[0] + 1, at[1] - 1));
        assertFalse("another id", CommentGifFullScreen.covers(top, View.generateViewId(), at[0] + 1, at[1] + 1));
        gif.setVisibility(View.INVISIBLE);
        assertFalse("hidden", CommentGifFullScreen.covers(top, id, at[0] + 1, at[1] + 1));
        gif.setVisibility(View.VISIBLE);
        row.setVisibility(View.GONE);
        assertFalse("inside a hidden row", CommentGifFullScreen.covers(top, id, at[0] + 1, at[1] + 1));
        assertFalse(CommentGifFullScreen.covers(null, id, 0, 0));
    }

    /** A screen without Instagram's GIF view has nothing under any tap. */
    @Test
    public void aScreenWithoutTheGifViewHasNoGif() {
        assertFalse(CommentGifFullScreen.onGifView(activity, 120f, 240f));
    }

    /** #931: the viewer gets a name or a Favorite button only when there's one, and nothing at all with neither. */
    @Test
    public void theViewerGetsDetailsOnlyWhenThereAreSome() {
        CommentGifViewer.Favorite favorite = new CommentGifViewer.Favorite() {
            public boolean isFavorite() { return false; }
            public void toggle(Context context) { }
        };
        assertNull(CommentGifFullScreen.details((String) null, null));
        assertNull("a blank name is no name", CommentGifFullScreen.details("  ", null));
        assertNotNull(CommentGifFullScreen.details("Happy Dance", null));
        assertNotNull(CommentGifFullScreen.details((String) null, favorite));
        assertNotNull(CommentGifFullScreen.details("Happy Dance", favorite));
    }

    /** Both switches off, as they start, a comment's GIF opens with no name and no Favorite button, and nothing is read. */
    @Test
    public void bothSwitchesOffShowJustTheGif() {
        assertEquals(Boolean.FALSE, Settings.SHOW_FULL_SCREEN_GIF_NAMES.defaultValue);
        assertNull(CommentGifFullScreen.details(activity, comment));
        Settings.SHOW_FULL_SCREEN_GIF_NAMES.save(true);
        assertNull("a comment that isn't Instagram's has no name to show", CommentGifFullScreen.details(activity, comment));
        assertFalse("nothing failed on the way", HookStatus.report().toString().contains("full screen GIF name"));
    }
}
