/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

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
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * #1132: with Zoom view once photos on, a second finger on the view once viewer's photo starts a
 * zoom that Instagram doesn't see, two fingers zoom it, one drags it without letting its edges in,
 * and it stays zoomed when they lift. A tap lets it go back, and then touches are Instagram's again.
 * A new picture in its place lets it go too. Off, paused, or a photo outside the viewer, every touch
 * stays Instagram's.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ViewOnceZoomTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final int PHOTO_ID = 0x7f0b4733;
    private static final int VIDEO_ID = 0x7f0b473b;
    private static final int VIEWER_ID = 0x7f0b1206;
    private static final int SIZE = 200;

    private ActivityController<Activity> controller;
    private Activity activity;
    private FrameLayout viewer;
    private FrameLayout photo;
    private ImageView picture;
    private View video;
    /** Instagram's own touch handler on the viewer: what it was handed last. */
    private int instagramLast = -1;

    @Before
    public void setUp() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.ZOOM_VIEW_ONCE.save(true);
        ViewOnceZoom.resetForTests();
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        ViewOnceZoom.idsForTests(activity, PHOTO_ID, VIDEO_ID, VIEWER_ID);
        viewer = new FrameLayout(activity);
        viewer.setId(VIEWER_ID);
        viewer.setOnTouchListener((view, event) -> {
            instagramLast = event.getActionMasked();
            return true;
        });
        FrameLayout media = new FrameLayout(activity);
        photo = new FrameLayout(activity);
        photo.setId(PHOTO_ID);
        picture = new ImageView(activity);
        picture.setImageDrawable(new BitmapDrawable(activity.getResources(), Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)));
        photo.addView(picture, new FrameLayout.LayoutParams(SIZE, SIZE));
        video = new View(activity);
        video.setId(VIDEO_ID);
        media.addView(photo, new FrameLayout.LayoutParams(SIZE, SIZE));
        media.addView(video, new FrameLayout.LayoutParams(SIZE, SIZE));
        viewer.addView(media, new FrameLayout.LayoutParams(SIZE, SIZE));
        activity.setContentView(viewer, new FrameLayout.LayoutParams(SIZE, SIZE));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("the photo is laid out", SIZE, photo.getWidth());
    }

    @After
    public void tearDown() {
        ViewOnceZoom.resetForTests();
        if (controller != null) controller.close();
        Settings.ZOOM_VIEW_ONCE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    @Test
    public void aPinchZoomsThePhotoAndALiftKeepsIt() {
        assertFalse("one finger is Instagram's", send(MotionEvent.ACTION_DOWN, 0, 80, 150));
        assertTrue("a second finger on the photo starts the zoom", pointerDown(80, 150, 120, 150));
        assertEquals("Instagram's views are told to let go", MotionEvent.ACTION_CANCEL, instagramLast);
        assertTrue(ViewOnceZoom.zoomed());
        assertTrue("spreading the fingers", send(MotionEvent.ACTION_MOVE, 50, 60, 150, 140, 150));
        assertEquals("twice as far apart, twice the size", 2f, photo.getScaleX(), 0.01f);
        assertEquals(2f, photo.getScaleY(), 0.01f);
        assertEquals("the video zooms with it", 2f, video.getScaleX(), 0.01f);
        assertTrue(send(pointerUp(), 60, 60, 150, 140, 150));
        assertTrue(send(MotionEvent.ACTION_UP, 400, 140, 150));
        assertTrue("it stays zoomed after the lift", ViewOnceZoom.zoomed());
        assertEquals(2f, photo.getScaleX(), 0.01f);
        assertEquals("Instagram heard nothing after the cancel", MotionEvent.ACTION_CANCEL, instagramLast);
    }

    @Test
    public void aTapLetsItGoAndInstagramHasTheTouchesAgain() {
        zoomIn();
        assertTrue("a tap on the zoom is the zoom's", send(MotionEvent.ACTION_DOWN, 1000, 100, 150));
        assertTrue(send(MotionEvent.ACTION_UP, 1050, 100, 150));
        assertFalse(ViewOnceZoom.zoomed());
        assertEquals(1f, photo.getScaleX(), 0f);
        assertEquals(0f, photo.getTranslationX(), 0f);
        assertEquals(1f, video.getScaleX(), 0f);
        assertFalse("the next tap is Instagram's", send(MotionEvent.ACTION_DOWN, 2000, 100, 150));
    }

    @Test
    public void oneFingerDragsTheZoomWithoutLettingItsEdgesIn() {
        zoomIn();
        assertTrue(send(MotionEvent.ACTION_DOWN, 1000, 100, 150));
        assertTrue(send(MotionEvent.ACTION_MOVE, 1100, 130, 150));
        float moved = photo.getTranslationX();
        assertTrue(send(MotionEvent.ACTION_MOVE, 1200, 5000, 150));
        assertTrue("the drag moved it", photo.getTranslationX() > moved || moved > 0f);
        assertEquals("its left edge stays at the photo's", SIZE / 2f, photo.getTranslationX(), 0.5f);
        assertTrue(send(MotionEvent.ACTION_UP, 1300, 5000, 150));
        assertTrue("a drag isn't a tap", ViewOnceZoom.zoomed());
    }

    @Test
    public void pinchingBackToItsSizeLetsItGo() {
        assertFalse(send(MotionEvent.ACTION_DOWN, 0, 80, 150));
        assertTrue(pointerDown(80, 150, 120, 150));
        assertTrue(send(MotionEvent.ACTION_MOVE, 50, 90, 150, 110, 150));
        assertEquals("never smaller than its size", 1f, photo.getScaleX(), 0f);
        assertTrue(send(pointerUp(), 60, 90, 150, 110, 150));
        assertTrue(send(MotionEvent.ACTION_UP, 400, 110, 150));
        assertFalse(ViewOnceZoom.zoomed());
    }

    @Test
    public void aNewPictureLetsTheZoomGo() {
        zoomIn();
        picture.setImageDrawable(new BitmapDrawable(activity.getResources(), Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)));
        assertFalse("the next touch is Instagram's", send(MotionEvent.ACTION_DOWN, 1000, 100, 150));
        assertFalse(ViewOnceZoom.zoomed());
        assertEquals(1f, photo.getScaleX(), 0f);
    }

    @Test
    public void offPausedOrOutsideTheViewerNothingIsTaken() {
        Settings.ZOOM_VIEW_ONCE.save(false);
        assertFalse(send(MotionEvent.ACTION_DOWN, 0, 80, 150));
        assertFalse("off", pointerDown(80, 150, 120, 150));
        Settings.ZOOM_VIEW_ONCE.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", pointerDown(80, 150, 120, 150));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertFalse("a finger off the photo", pointerDown(80, 150, SIZE + 50, 150));
        viewer.setId(View.NO_ID);
        assertFalse("a photo outside the viewer", pointerDown(80, 150, 120, 150));
        assertFalse(ViewOnceZoom.zoomed());
        assertFalse("no activity", ViewOnceZoom.touch(null, event(MotionEvent.ACTION_DOWN, 0, 1, 1)));
        assertFalse("no touch", ViewOnceZoom.touch(activity, null));
    }

    /** Two fingers 40 apart spread to 80, then lift. */
    private void zoomIn() {
        assertFalse(send(MotionEvent.ACTION_DOWN, 0, 80, 150));
        assertTrue(pointerDown(80, 150, 120, 150));
        assertTrue(send(MotionEvent.ACTION_MOVE, 50, 60, 150, 140, 150));
        assertTrue(send(pointerUp(), 60, 60, 150, 140, 150));
        assertTrue(send(MotionEvent.ACTION_UP, 400, 140, 150));
        assertTrue(ViewOnceZoom.zoomed());
    }

    private boolean pointerDown(float... xy) {
        return send(MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 20, xy);
    }

    private static int pointerUp() {
        return MotionEvent.ACTION_POINTER_UP;
    }

    /**
     * Hands [action] at [time] ms with a finger at each pair of [xy] to the hook, as the activity does,
     * and to the window's views when the hook leaves it to Instagram.
     */
    private boolean send(int action, long time, float... xy) {
        MotionEvent event = event(action, time, xy);
        try {
            boolean taken = ViewOnceZoom.touch(activity, event);
            if (!taken) activity.getWindow().superDispatchTouchEvent(event);
            return taken;
        } finally {
            event.recycle();
        }
    }

    private static MotionEvent event(int action, long time, float... xy) {
        int fingers = xy.length / 2;
        MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[fingers];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[fingers];
        for (int i = 0; i < fingers; i++) {
            properties[i] = new MotionEvent.PointerProperties();
            properties[i].id = i;
            properties[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = xy[i * 2];
            coords[i].y = xy[i * 2 + 1];
        }
        long down = time >= 1000 ? 1000 * (time / 1000) : 0L;
        return MotionEvent.obtain(down, time, action, fingers, properties, coords, 0, 0, 1f, 1f, 0, 0,
                InputDevice.SOURCE_TOUCHSCREEN, 0);
    }
}
