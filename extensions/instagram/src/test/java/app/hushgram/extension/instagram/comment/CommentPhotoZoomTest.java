/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** #932: a tap on a comment's photo opens it in HushGram's zoomable viewer instead of Instagram's overlay. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class CommentPhotoZoomTest {
    private static final String PHOTO = "https://scontent-lga3-1.cdninstagram.com/v/t51.2885-15/photo.jpg?stp=dst-jpg";

    private static final class FakeScreen implements CommentPhotoZoom.Screen {
        String address = PHOTO;
        boolean opens = true;
        boolean throwing;
        final List<Object> read = new ArrayList<>();
        final List<String> opened = new ArrayList<>();
        Activity openedOver;

        public String address(Object imageUrl) {
            if (throwing) throw new IllegalStateException("boom");
            read.add(imageUrl);
            return address;
        }

        public boolean open(Activity activity, String address) {
            openedOver = activity;
            opened.add(address);
            return opens;
        }
    }

    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private final FakeScreen screen = new FakeScreen();
    private final Object imageUrl = new Object();
    private Activity activity;

    @Before public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        activity = Robolectric.buildActivity(Activity.class).setup().get();
    }

    @After public void restore() {
        Settings.ZOOM_COMMENT_PHOTOS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    /** Off to start: Instagram's overlay opens, and nothing is read. */
    @Test public void offLeavesInstagramsOverlay() {
        assertEquals(Boolean.FALSE, Settings.ZOOM_COMMENT_PHOTOS.defaultValue);
        assertEquals(0, CommentPhotoZoom.opening(activity, imageUrl));
        assertEquals(0, CommentPhotoZoom.openingWhen(activity, imageUrl, () -> false, screen));
        assertTrue(screen.read.isEmpty());
        assertTrue(screen.opened.isEmpty());
    }

    /** On, the photo's address opens in the viewer over the same activity, and the overlay stays shut. */
    @Test public void onOpensThePhotoInTheViewer() {
        assertEquals(1, CommentPhotoZoom.openingWhen(activity, imageUrl, () -> true, screen));
        assertEquals(1, screen.read.size());
        assertSame(imageUrl, screen.read.get(0));
        assertEquals(1, screen.opened.size());
        assertEquals(PHOTO, screen.opened.get(0));
        assertSame(activity, screen.openedOver);
    }

    /** The switch itself is read through the settings, and Pause turns it off. */
    @Test public void theSwitchAndPauseDecide() {
        Settings.ZOOM_COMMENT_PHOTOS.save(true);
        assertTrue(Settings.ZOOM_COMMENT_PHOTOS.get());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(app.hushgram.extension.shared.settings.HushgramPause.Reason.SWITCH);
        assertEquals("paused", 0, CommentPhotoZoom.opening(activity, imageUrl));
    }

    /** No address, a viewer that doesn't open (an address off Meta's servers) or a throw all leave the overlay. */
    @Test public void anythingMissingFailsOpen() {
        screen.address = null;
        assertEquals(0, CommentPhotoZoom.openingWhen(activity, imageUrl, () -> true, screen));
        screen.address = "";
        assertEquals(0, CommentPhotoZoom.openingWhen(activity, imageUrl, () -> true, screen));
        assertTrue(screen.opened.isEmpty());
        screen.address = PHOTO;
        screen.opens = false;
        assertEquals(0, CommentPhotoZoom.openingWhen(activity, imageUrl, () -> true, screen));
        screen.throwing = true;
        assertEquals(0, CommentPhotoZoom.openingWhen(activity, imageUrl, () -> true, screen));
    }

    /** Something other than an activity, or no ImageUrl, leaves the overlay without reading anything. */
    @Test public void noActivityOrNoPhotoReadsNothing() {
        assertEquals(0, CommentPhotoZoom.openingWhen(new Object(), imageUrl, () -> true, screen));
        assertEquals(0, CommentPhotoZoom.openingWhen(null, imageUrl, () -> true, screen));
        assertEquals(0, CommentPhotoZoom.openingWhen(activity, null, () -> true, screen));
        assertTrue(screen.read.isEmpty());
    }
}
