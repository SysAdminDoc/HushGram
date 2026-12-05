/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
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
import org.robolectric.RuntimeEnvironment;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * #740: the reel video binder hands each reel's cover over right after it decides whether the cover goes on
 * top of the video. With Hide the cover before a reel plays on, a visible cover under its video turns
 * invisible, and a cover HushGram hid comes back once the switch is off or the cover goes on top. #1028: a
 * photo or a carousel with a song keeps its cover, since its video view never draws a frame.
 */
@RunWith(RobolectricTestRunner.class)
public class ReelCoverTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private static final int UNDER = 0;
    private static final int ON_TOP = 1;

    /** A post as the binder holds it, with the media_type the bridge reads. */
    private static final class Post {
        final Integer type;

        Post(Integer type) {
            this.type = type;
        }
    }

    private static final Post VIDEO = new Post(2);
    private static final Post PHOTO = new Post(1);
    private static final Post CAROUSEL = new Post(8);

    private View cover;

    @Before
    public void prepare() {
        Settings.HIDE_REEL_COVER.resetToDefault();
        Settings.AMBIENT_LIGHT.resetToDefault();
        BaseSettings.PAUSED.save(false);
        ReelCover.HIDDEN.clear();
        ReelCover.STILLS.clear();
        ReelCover.mediaTypes = post -> ((Post) post).type;
        HookStatus.clear();
        cover = new View(RuntimeEnvironment.getApplication());
    }

    @After
    public void restore() {
        Settings.HIDE_REEL_COVER.resetToDefault();
        Settings.AMBIENT_LIGHT.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ReelCover.HIDDEN.clear();
        ReelCover.STILLS.clear();
        ReelCover.mediaTypes = InstagramMedia::mediaType;
        HookStatus.clear();
    }

    @Test
    public void offLeavesTheCoverAsInstagramSetIt() {
        ReelCover.bound(cover, UNDER, VIDEO);
        assertEquals(View.VISIBLE, cover.getVisibility());
        assertTrue(ReelCover.HIDDEN.isEmpty());
    }

    @Test
    public void onHidesACoverUnderItsVideoAndKeepsItsRoom() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(cover, UNDER, VIDEO);
        assertEquals("invisible, so the frame lays out the same", View.INVISIBLE, cover.getVisibility());
        assertTrue(ReelCover.HIDDEN.containsKey(cover));
    }

    /** #1028: a photo with a song plays the song through the video view, which never draws, so its picture stays. */
    @Test
    public void aPhotoOrACarouselWithASongKeepsItsCover() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(cover, UNDER, PHOTO);
        assertEquals("the photo is the reel", View.VISIBLE, cover.getVisibility());
        ReelCover.bound(cover, UNDER, CAROUSEL);
        assertEquals("so is a carousel's first page", View.VISIBLE, cover.getVisibility());
        assertTrue(ReelCover.HIDDEN.isEmpty());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(ReelCover.COUNT_PHOTO + " 2"));
        assertFalse(report, report.contains(ReelCover.COUNT_HIDDEN));
    }

    /** A holder that showed a video and then binds a photo shows the photo's cover again. */
    @Test
    public void aCoverHiddenForAVideoComesBackForAPhoto() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(cover, UNDER, VIDEO);
        assertEquals(View.INVISIBLE, cover.getVisibility());
        ReelCover.bound(cover, UNDER, PHOTO);
        assertEquals(View.VISIBLE, cover.getVisibility());
        assertFalse(ReelCover.HIDDEN.containsKey(cover));
    }

    /** A post whose type can't be read, or no post at all, is treated as a video, as before #1028. */
    @Test
    public void anUnknownPostIsHiddenAsBefore() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(cover, UNDER, new Post(null));
        assertEquals(View.INVISIBLE, cover.getVisibility());
        View other = new View(RuntimeEnvironment.getApplication());
        ReelCover.bound(other, UNDER, null);
        assertEquals(View.INVISIBLE, other.getVisibility());
    }

    /**
     * #1006: with Ambient light on, a photo's cover is what its frame shows, as the video view over it
     * never draws. A video's bind forgets it, and a cover outside the frame asked about isn't its.
     */
    @Test
    public void aPhotosCoverIsWhatAmbientLightFinds() {
        Settings.AMBIENT_LIGHT.save(true);
        Activity screen = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout frame = new FrameLayout(screen);
        ImageView picture = new ImageView(screen);
        picture.setImageDrawable(new ColorDrawable(Color.RED));
        frame.addView(picture);
        screen.setContentView(frame);

        ReelCover.bound(picture, UNDER, PHOTO);
        assertSame(picture, ReelCover.stillCoverIn(frame));
        assertEquals("only Hide the cover hides it", View.VISIBLE, picture.getVisibility());
        assertNull("another frame's", ReelCover.stillCoverIn(new FrameLayout(screen)));

        ReelCover.bound(picture, UNDER, VIDEO);
        assertNull("the holder's next reel is a video", ReelCover.stillCoverIn(frame));

        ReelCover.bound(picture, UNDER, CAROUSEL);
        picture.setVisibility(View.GONE);
        assertNull("a cover that doesn't show", ReelCover.stillCoverIn(frame));
        picture.setVisibility(View.VISIBLE);

        Settings.AMBIENT_LIGHT.save(false);
        ReelCover.bound(picture, UNDER, PHOTO);
        assertNull("neither switch reads it", ReelCover.stillCoverIn(frame));
    }

    @Test
    public void aCoverOnTopIsThePictureAndStays() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(cover, ON_TOP, VIDEO);
        assertEquals(View.VISIBLE, cover.getVisibility());
        assertTrue(ReelCover.HIDDEN.isEmpty());
    }

    @Test
    public void aCoverInstagramAlreadyHidStaysAsItIs() {
        Settings.HIDE_REEL_COVER.save(true);
        cover.setVisibility(View.GONE);
        ReelCover.bound(cover, UNDER, VIDEO);
        assertEquals(View.GONE, cover.getVisibility());
        assertTrue("not ours to bring back", ReelCover.HIDDEN.isEmpty());
    }

    @Test
    public void aHiddenCoverComesBackOnTheNextBindOnceTheSwitchIsOff() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(cover, UNDER, VIDEO);
        Settings.HIDE_REEL_COVER.save(false);
        ReelCover.bound(cover, UNDER, VIDEO);
        assertEquals(View.VISIBLE, cover.getVisibility());
        assertFalse(ReelCover.HIDDEN.containsKey(cover));
    }

    @Test
    public void aHiddenCoverComesBackWhenItsReelPutsItOnTop() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(cover, UNDER, VIDEO);
        ReelCover.bound(cover, ON_TOP, VIDEO);
        assertEquals("the holder's next reel puts its cover on top", View.VISIBLE, cover.getVisibility());
        assertFalse(ReelCover.HIDDEN.containsKey(cover));
    }

    @Test
    public void aHiddenCoverInstagramMovedOnIsLeftAlone() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(cover, UNDER, VIDEO);
        // The video's first frame arrived and Instagram took the cover out itself.
        cover.setVisibility(View.GONE);
        Settings.HIDE_REEL_COVER.save(false);
        ReelCover.bound(cover, UNDER, VIDEO);
        assertEquals(View.GONE, cover.getVisibility());
        assertFalse(ReelCover.HIDDEN.containsKey(cover));
    }

    @Test
    public void pausedHushGramShowsTheCover() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(cover, UNDER, VIDEO);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try {
            ReelCover.bound(cover, UNDER, VIDEO);
            assertEquals(View.VISIBLE, cover.getVisibility());
        } finally {
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
        }
    }

    @Test
    public void aMissingCoverIsNothing() {
        Settings.HIDE_REEL_COVER.save(true);
        ReelCover.bound(null, UNDER, VIDEO);
        assertTrue(ReelCover.HIDDEN.isEmpty());
    }
}
