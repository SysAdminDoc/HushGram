/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Outline;
import android.os.Looper;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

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
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * The search behind Rounded post corners' full-screen frames ({@link ReelCorners}, {@link StoryCorners}): each frame
 * found by its id, or by one of the other ids where the build has it, is rounded at Corner size before its first
 * frame, a new page is rounded as it's laid out, and the switch going off puts every one back and leaves the window.
 * Nothing here reads the tab bar: a frame above Instagram's older bar and one behind a floating pill are found the same.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class FrameCornersTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final String FRAME = "test_media_frame";
    private static final String ALSO = "test_other_frame";
    private static final String MISSING = "test_frame_this_build_lacks";

    private ActivityController<Activity> controller;
    private Activity activity;
    private FrameLayout pager;
    private FrameCorners corners;
    private int frameId;
    private int alsoId;
    private final ViewOutlineProvider instagrams = ViewOutlineProvider.BOUNDS;

    @Before
    public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.ROUNDED_STORY_CORNERS.resetToDefault();
        Settings.ROUNDED_CORNER_SIZE.resetToDefault();
        HookStatus.clear();
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = controller.get();
        corners = new FrameCorners(FRAME, new String[] {ALSO, MISSING}, Settings.ROUNDED_STORY_CORNERS, "test frame",
                "test frames rounded", "test frame rounded", false);
        frameId = View.generateViewId();
        alsoId = View.generateViewId();
        corners.idForTests(activity, frameId);
        corners.idForTests(activity, ALSO, alsoId);
        pager = new FrameLayout(activity);
        activity.setContentView(pager);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @After
    public void restore() {
        corners.resetForTests();
        Settings.ROUNDED_STORY_CORNERS.resetToDefault();
        Settings.ROUNDED_CORNER_SIZE.resetToDefault();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    /** A page holding a frame with [id], and a sibling beside it that isn't one. */
    private FrameLayout page(int id) {
        FrameLayout page = new FrameLayout(activity);
        FrameLayout frame = new FrameLayout(activity);
        frame.setId(id);
        frame.setOutlineProvider(instagrams);
        page.addView(frame, new FrameLayout.LayoutParams(400, 700));
        page.addView(new View(activity), new FrameLayout.LayoutParams(400, 40));
        pager.addView(page, new FrameLayout.LayoutParams(400, 800));
        return frame;
    }

    private float radius(View view) {
        Outline outline = new Outline();
        view.getOutlineProvider().getOutline(view, outline);
        return outline.getRadius();
    }

    private float cornerPx() {
        return Settings.ROUNDED_CORNER_SIZE.get().dp * activity.getResources().getDisplayMetrics().density;
    }

    /** Draws one frame. */
    private void frame() {
        pager.getViewTreeObserver().dispatchOnPreDraw();
    }

    /** The window was laid out again, then draws a frame. */
    private void layoutThenFrame() {
        shadowOf(Looper.getMainLooper()).idle();
        pager.getViewTreeObserver().dispatchOnGlobalLayout();
        frame();
    }

    /** The frame and the build's other frame are rounded at Corner size; a sibling and an id the build lacks are not. */
    @Test
    public void framesFoundByEveryIdTheBuildHasAreRoundedAtCornerSize() {
        View frame = page(frameId);
        View other = page(alsoId);
        View sibling = ((FrameLayout) frame.getParent()).getChildAt(1);
        shadowOf(Looper.getMainLooper()).idle();
        Settings.ROUNDED_STORY_CORNERS.save(true);
        corners.watch(activity);
        assertTrue(corners.listeningForTests(activity));
        frame();
        assertEquals(2, corners.roundedForTests());
        assertTrue(frame.getClipToOutline());
        assertTrue(other.getClipToOutline());
        assertEquals(cornerPx(), radius(frame), 0.01f);
        assertEquals(cornerPx(), radius(other), 0.01f);
        assertFalse("the page's other child", sibling.getClipToOutline());
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains("test frames rounded"));
    }

    /** A page added later is rounded with the window's next layout, before its first frame shows. */
    @Test
    public void aNewPageIsRoundedAsItIsLaidOut() {
        page(frameId);
        Settings.ROUNDED_STORY_CORNERS.save(true);
        corners.watch(activity);
        frame();
        assertEquals(1, corners.roundedForTests());
        View next = page(frameId);
        frame();
        assertFalse("no layout yet", next.getClipToOutline());
        layoutThenFrame();
        assertTrue(next.getClipToOutline());
        assertEquals(2, corners.roundedForTests());
    }

    /**
     * Off, or paused, puts every frame back as Instagram had it and leaves the window at its next frame; an activity
     * that resumes with the switch off doesn't join.
     */
    @Test
    public void theSwitchGoingOffPutsEveryFrameBackAndLeaves() {
        View frame = page(frameId);
        shadowOf(Looper.getMainLooper()).idle();
        Settings.ROUNDED_STORY_CORNERS.save(true);
        corners.watch(activity);
        frame();
        assertTrue(frame.getClipToOutline());
        Settings.ROUNDED_STORY_CORNERS.save(false);
        frame();
        assertSame(instagrams, frame.getOutlineProvider());
        assertFalse(frame.getClipToOutline());
        assertEquals(0, corners.roundedForTests());
        assertFalse(corners.listeningForTests(activity));
        corners.watch(activity);
        assertFalse("off at a resume, it doesn't join", corners.listeningForTests(activity));
    }
}
