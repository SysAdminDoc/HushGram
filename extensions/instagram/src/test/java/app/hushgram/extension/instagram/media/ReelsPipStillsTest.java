/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Looper;
import android.util.Rational;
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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Photo and carousel reels in Instagram's picture in picture window for reels (#873): with the
 * switch on, the window's check takes a photo or a carousel as it takes a video, the window's bind
 * shows a photo page's picture in place of the player and a carousel's dots, and the window's Next
 * and Previous turn a carousel's pages before Instagram goes to another reel. Videos keep their
 * answer, and every other reel stays as Instagram has it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelsPipStillsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final Object photo = new Object();
    private final Object carousel = new Object();
    private final Object live = new Object();
    private final Object unknown = new Object();
    private final Map<Object, Integer> types = new HashMap<>();

    /** Reels for the bind, each with its Media, and the Media's type, pages and picture. */
    private final Map<Object, Object> mediaOf = new HashMap<>();
    private final Map<Object, Integer> typeOf = new HashMap<>();
    private final Map<Object, List<?>> pagesOf = new HashMap<>();
    private final Map<Object, String> pictureOf = new HashMap<>();
    private final Map<Object, Integer> widthOf = new HashMap<>();
    private final Map<Object, Integer> heightOf = new HashMap<>();
    /** The Media that carry a song (#1129). */
    private final List<Object> songs = new ArrayList<>();
    /** The player the bind hands the reel's source, when it goes on with a reel. */
    private Object windowPlayer;
    /** Whether the window's pause reaches the players, for the tests of what it leaves playing. */
    private boolean pausePlayers;
    private final List<String> events = new ArrayList<>();
    /** The shapes the window was set to, and the screen they were set on. */
    private final List<Rational> shapes = new ArrayList<>();
    private Activity shapedOn;
    private boolean refuseShapes;
    /** Whether the screen shows as the small window. A test activity never does, so tests say so. */
    private boolean inWindow;
    private Activity screen;
    private final Object bindLambda = new Object();
    private final Object bindScope = new Object();
    private Object bindReel;
    private FrameLayout layout;

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        ReelsPipStills.forgetForTests();
        types.put(photo, 1);
        types.put(carousel, 8);
        types.put(live, 7);
        ReelsPipStills.typesForTests = types::get;
        ReelsPipStills.reelsForTests = new ReelsPipStills.Reels() {
            @Override
            public Object media(Object reel) {
                return mediaOf.get(reel);
            }

            @Override
            public Integer type(Object media) {
                return typeOf.get(media);
            }

            @Override
            public List<?> pages(Object media) {
                return pagesOf.get(media);
            }

            @Override
            public String picture(Object media, int size) {
                return pictureOf.get(media);
            }

            @Override
            public Integer width(Object media) {
                return widthOf.get(media);
            }

            @Override
            public Integer height(Object media) {
                return heightOf.get(media);
            }

            @Override
            public boolean song(Object media) {
                return songs.contains(media);
            }
        };
        ReelsPipStills.windowForTests = new ReelsPipStills.Window() {
            @Override
            public Bitmap fetch(Context context, String url, int size) {
                events.add("fetch " + url);
                return Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
            }

            @Override
            public void pause() {
                events.add("pause");
                if (pausePlayers) ReelsPipStills.pausePlayers();
            }

            @Override
            public void bind(Object binder, Object scope, View view) {
                assertSame(bindLambda, binder);
                assertSame(bindScope, scope);
                Integer page = instagramBinds(bindReel);
                events.add("bind " + page);
            }

            @Override
            public void shape(Activity on, Rational ratio) {
                if (refuseShapes) throw new IllegalArgumentException("Aspect ratio is too extreme");
                shapes.add(ratio);
                shapedOn = on;
            }

            @Override
            public boolean inWindow(Activity on) {
                return inWindow;
            }
        };
        ReelsPipStills.workForTests = Runnable::run;
        Settings.REELS_PIP_STILLS.save(true);
        screen = Robolectric.buildActivity(Activity.class).setup().get();
        layout = new FrameLayout(screen);
        screen.setContentView(layout);
    }

    @After
    public void restore() {
        ReelsPipStills.typesForTests = null;
        ReelsPipStills.reelsForTests = null;
        ReelsPipStills.windowForTests = null;
        ReelsPipStills.workForTests = null;
        ReelsPipStills.forgetForTests();
        Settings.REELS_PIP_STILLS.resetToDefault();
        Settings.REELS_PIP_SKIP_BUTTONS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    // ---- The window's check ----

    /** Off to start: a photo or a carousel stays out, as Instagram has it. */
    @Test
    public void startsOff() {
        Settings.REELS_PIP_STILLS.resetToDefault();
        assertEquals(0, ReelsPipStills.window(0, photo));
        assertEquals(0, ReelsPipStills.window(0, carousel));
    }

    /** On, a photo and a carousel go in. */
    @Test
    public void photosAndCarouselsGoIn() {
        assertEquals(1, ReelsPipStills.window(0, photo));
        assertEquals(1, ReelsPipStills.window(0, carousel));
    }

    /** A video keeps Instagram's answer, on or off, without its type being read. */
    @Test
    public void videosKeepTheirAnswer() {
        ReelsPipStills.typesForTests = model -> {
            throw new AssertionError("a video's type was read");
        };
        assertEquals(1, ReelsPipStills.window(1, photo));
        Settings.REELS_PIP_STILLS.resetToDefault();
        assertEquals(1, ReelsPipStills.window(1, photo));
    }

    /** A live, or a reel whose type can't be read, stays out. */
    @Test
    public void otherReelsStayOut() {
        assertEquals(0, ReelsPipStills.window(0, live));
        assertEquals(0, ReelsPipStills.window(0, unknown));
    }

    /** Paused, or before HushGram's settings are ready, Instagram decides. */
    @Test
    public void pausedOrNotReadyLeavesItToInstagram() {
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(0, ReelsPipStills.window(0, photo));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertEquals(0, ReelsPipStills.window(0, photo)));
    }

    /** A failure keeps Instagram's no, and is reported. */
    @Test
    public void aFailureKeepsInstagramsAnswer() {
        ReelsPipStills.typesForTests = model -> {
            throw new IllegalStateException("broken");
        };
        assertEquals(0, ReelsPipStills.window(0, photo));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(ReelsPipStills.HOOK));
    }

    /** As built, before the patch writes them, the reads answer nothing. */
    @Test
    public void theReadsAreStubs() {
        assertNull(ReelsPipStills.mediaType(photo));
        assertNull(ReelsPipStills.reelMedia(photo));
        assertNull(ReelsPipStills.mediaWidth(photo));
        assertNull(ReelsPipStills.mediaHeight(photo));
    }

    // ---- The window's bind ----

    /** A photo binds no player: its picture shows over the layout, what played is paused, no dots. */
    @Test
    public void aPhotoShowsItsPictureInPlaceOfThePlayer() {
        Object reel = reel(1, "https://scontent.cdninstagram.com/photo.jpg");
        assertNull(instagramBindsReel(reel));
        ReelsPipStills.Slides slides = slides();
        assertEquals(View.VISIBLE, slides.getVisibility());
        assertEquals(View.VISIBLE, slides.picture.getVisibility());
        assertNotNull("the picture shows", slides.picture.getDrawable());
        assertEquals(View.GONE, slides.dots.getVisibility());
        assertEquals(Arrays.asList("fetch https://scontent.cdninstagram.com/photo.jpg", "pause"), events);
    }

    /** A video reel keeps its player and Instagram's page, and the pictures go once one shows. */
    @Test
    public void aVideoReelKeepsThePlayer() {
        Object video = reel(2, null);
        assertSame(video, instagramBindsReel(video));
        assertNull(ReelsPipStills.page(video));
        assertNull("nothing goes over a video", findSlides());

        instagramBindsReel(reel(1, "https://scontent.cdninstagram.com/photo.jpg"));
        assertEquals(View.VISIBLE, slides().getVisibility());
        assertSame(video, instagramBindsReel(video));
        assertEquals(View.GONE, slides().getVisibility());
        assertNull(slides().picture.getDrawable());
    }

    /** No reel is Instagram's own, and stays none. */
    @Test
    public void noReelStaysNone() {
        assertNull(ReelsPipStills.bound(layout, null));
        assertNull(ReelsPipStills.page(null));
    }

    /** A carousel shows its first page and a dot for each page. */
    @Test
    public void aCarouselShowsItsDots() {
        Object reel = carousel(page(1, "https://scontent.cdninstagram.com/1.jpg"),
                page(1, "https://scontent.cdninstagram.com/2.jpg"), page(2, "https://scontent.cdninstagram.com/3.jpg"));
        assertNull(instagramBindsReel(reel));
        ReelsPipStills.Dots dots = slides().dots;
        assertEquals(View.VISIBLE, dots.getVisibility());
        assertEquals(3, dots.count);
        assertEquals(0, dots.at);
        assertTrue("the next page's picture is fetched ahead", events.contains("fetch https://scontent.cdninstagram.com/2.jpg"));
    }

    /** Next turns a carousel's pages, and at the last one leaves the move to Instagram; Previous the same back. */
    @Test
    public void nextTurnsThePagesThenLeavesTheReelToInstagram() {
        Object reel = carousel(page(1, "https://scontent.cdninstagram.com/1.jpg"), page(1, "https://scontent.cdninstagram.com/2.jpg"));
        instagramBindsReel(reel);
        events.clear();

        assertEquals(1, ReelsPipStills.skip(new Intent(ReelsPipStills.ACTION_NEXT)));
        idle();
        assertEquals(1, slides().dots.at);
        assertNotNull(slides().picture.getDrawable());
        assertEquals("the second page shows", "https://scontent.cdninstagram.com/2.jpg", slides().want);
        assertEquals("past the last page, Instagram moves on", 0, ReelsPipStills.skip(new Intent(ReelsPipStills.ACTION_NEXT)));
        assertEquals(1, slides().dots.at);

        assertEquals(1, ReelsPipStills.skip(new Intent(ReelsPipStills.ACTION_PREVIOUS)));
        idle();
        assertEquals(0, slides().dots.at);
        assertEquals("https://scontent.cdninstagram.com/1.jpg", slides().want);
        assertEquals("before the first page, Instagram goes back", 0, ReelsPipStills.skip(new Intent(ReelsPipStills.ACTION_PREVIOUS)));
    }

    /** Turning to a video page binds Instagram's player again, for that page; back to a photo pauses it. */
    @Test
    public void aVideoPageBindsAgainWithItsPage() {
        Object reel = carousel(page(1, "https://scontent.cdninstagram.com/1.jpg"), page(2, "https://scontent.cdninstagram.com/2.jpg"));
        bindReel = reel;
        instagramBinds(reel);
        events.clear();

        assertEquals(1, ReelsPipStills.skip(new Intent(ReelsPipStills.ACTION_NEXT)));
        idle();
        assertEquals(Arrays.asList("bind 1"), events);
        assertEquals(View.GONE, slides().picture.getVisibility());
        assertEquals("the dots stay over the video", View.VISIBLE, slides().dots.getVisibility());
        assertEquals(1, slides().dots.at);

        events.clear();
        assertEquals(1, ReelsPipStills.skip(new Intent(ReelsPipStills.ACTION_PREVIOUS)));
        idle();
        assertEquals(View.VISIBLE, slides().picture.getVisibility());
        assertTrue(events.toString(), events.contains("pause"));
    }

    /** A carousel whose first page is a video plays that page. */
    @Test
    public void aCarouselOpeningOnAVideoPlaysIt() {
        Object reel = carousel(page(2, "https://scontent.cdninstagram.com/1.jpg"), page(1, "https://scontent.cdninstagram.com/2.jpg"));
        assertSame(reel, ReelsPipStills.bound(layout, reel));
        assertEquals(Integer.valueOf(0), ReelsPipStills.page(reel));
        assertEquals(View.VISIBLE, slides().dots.getVisibility());
        assertEquals(View.GONE, slides().picture.getVisibility());
    }

    /** Another reel starts at its own first page. */
    @Test
    public void aNewReelStartsAtItsFirstPage() {
        Object first = carousel(page(1, "https://scontent.cdninstagram.com/a1.jpg"), page(1, "https://scontent.cdninstagram.com/a2.jpg"));
        instagramBindsReel(first);
        ReelsPipStills.skip(new Intent(ReelsPipStills.ACTION_NEXT));
        idle();
        assertEquals(1, slides().dots.at);
        Object second = carousel(page(1, "https://scontent.cdninstagram.com/b1.jpg"), page(1, "https://scontent.cdninstagram.com/b2.jpg"));
        instagramBindsReel(second);
        assertEquals(0, slides().dots.at);
        assertEquals("https://scontent.cdninstagram.com/b1.jpg", slides().want);
    }

    /** Off or paused, the bind and the buttons are Instagram's, and pictures shown before go. */
    @Test
    public void offOrPausedLeavesItAllToInstagram() {
        Object reel = carousel(page(1, "https://scontent.cdninstagram.com/1.jpg"), page(1, "https://scontent.cdninstagram.com/2.jpg"));
        instagramBindsReel(reel);
        Settings.REELS_PIP_STILLS.save(false);
        assertEquals(0, ReelsPipStills.skip(new Intent(ReelsPipStills.ACTION_NEXT)));
        assertSame(reel, instagramBindsReel(reel));
        assertNull(ReelsPipStills.page(reel));
        assertEquals(View.GONE, slides().getVisibility());

        Settings.REELS_PIP_STILLS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(reel, instagramBindsReel(reel));
    }

    /** Without a carousel showing, any other action or none, the buttons are Instagram's. */
    @Test
    public void theButtonsAreInstagramsWithoutACarousel() {
        assertEquals(0, ReelsPipStills.skip(new Intent(ReelsPipStills.ACTION_NEXT)));
        instagramBindsReel(reel(1, "https://scontent.cdninstagram.com/photo.jpg"));
        assertEquals(0, ReelsPipStills.skip(new Intent(ReelsPipStills.ACTION_NEXT)));
        instagramBindsReel(carousel(page(1, "https://scontent.cdninstagram.com/1.jpg"), page(1, "https://scontent.cdninstagram.com/2.jpg")));
        assertEquals(0, ReelsPipStills.skip(new Intent("app.hushgram.extension.instagram.REELS_PIP_PAUSE")));
        assertEquals(0, ReelsPipStills.skip(new Intent()));
        assertEquals(0, ReelsPipStills.skip(null));
    }

    /** A failure binds Instagram's reel and is reported. */
    @Test
    public void aFailureKeepsInstagramsReel() {
        Object reel = new Object();
        ReelsPipStills.reelsForTests = new ReelsPipStills.Reels() {
            @Override
            public Object media(Object r) {
                throw new IllegalStateException("broken");
            }

            @Override
            public Integer type(Object media) {
                return null;
            }

            @Override
            public List<?> pages(Object media) {
                return null;
            }

            @Override
            public String picture(Object media, int size) {
                return null;
            }

            @Override
            public Integer width(Object media) {
                return null;
            }

            @Override
            public Integer height(Object media) {
                return null;
            }
        };
        assertSame(reel, ReelsPipStills.bound(layout, reel));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(ReelsPipStills.HOOK));
    }

    // ---- The window's shape ----

    /**
     * With Previous and next on, each reel the window binds shapes it to that reel's own size, so a
     * landscape reel after a tall one gets a wide window, and the tall one after it a tall one again.
     */
    @Test
    public void eachReelShapesTheWindow() {
        Settings.REELS_PIP_STILLS.save(false);
        Settings.REELS_PIP_SKIP_BUTTONS.save(true);
        Object wide = sized(reel(2, null), 1920, 1080);
        Object tall = sized(reel(2, null), 1080, 1920);
        assertSame(wide, instagramBindsReel(wide));
        assertSame(tall, instagramBindsReel(tall));
        assertEquals(Arrays.asList(new Rational(16, 9), new Rational(9, 16)), shapes);
        assertSame("on the window's own screen", screen, shapedOn);
        assertNull("nothing goes over a video", findSlides());
    }

    /** With the photos on, a photo gets its own shape, and a carousel without a size its first page's. */
    @Test
    public void photosAndCarouselsShapeTheWindow() {
        instagramBindsReel(sized(reel(1, "https://scontent.cdninstagram.com/photo.jpg"), 1080, 1080));
        Object first = page(1, "https://scontent.cdninstagram.com/1.jpg");
        widthOf.put(first, 1080);
        heightOf.put(first, 1350);
        instagramBindsReel(carousel(first, page(1, "https://scontent.cdninstagram.com/2.jpg")));
        assertEquals(Arrays.asList(new Rational(1, 1), new Rational(4, 5)), shapes);
    }

    /** Past the widest or the tallest window Android takes, the window takes that one. */
    @Test
    public void theShapeStaysWithinAndroidsLimits() {
        assertEquals(new Rational(239, 100), ReelsPipStills.ratio(3000, 1000));
        assertEquals(new Rational(100, 239), ReelsPipStills.ratio(1000, 3000));
        assertEquals(new Rational(239, 100), ReelsPipStills.ratio(239, 100));
        assertEquals(new Rational(100, 239), ReelsPipStills.ratio(100, 239));
        assertEquals(new Rational(16, 9), ReelsPipStills.ratio(1920, 1080));
        assertNull(ReelsPipStills.ratio(null, 1080));
        assertNull(ReelsPipStills.ratio(1080, 0));
        Settings.REELS_PIP_SKIP_BUTTONS.save(true);
        instagramBindsReel(sized(reel(2, null), 640, 4000));
        assertEquals(Arrays.asList(new Rational(100, 239)), shapes);
    }

    /** With both off, paused, or for a reel without a size, the window keeps Instagram's shape. */
    @Test
    public void offOrNoSizeKeepsInstagramsShape() {
        Settings.REELS_PIP_STILLS.save(false);
        Object wide = sized(reel(2, null), 1920, 1080);
        assertSame(wide, instagramBindsReel(wide));
        Settings.REELS_PIP_SKIP_BUTTONS.save(true);
        Object unsized = reel(2, null);
        assertSame(unsized, instagramBindsReel(unsized));
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(wide, instagramBindsReel(wide));
        assertTrue("no shape: " + shapes, shapes.isEmpty());
    }

    /** A shape Android refuses keeps the window as it is and the reel bound, and isn't a failure. */
    @Test
    public void aRefusedShapeKeepsTheReel() {
        refuseShapes = true;
        Settings.REELS_PIP_SKIP_BUTTONS.save(true);
        Object wide = sized(reel(2, null), 1920, 1080);
        assertSame(wide, instagramBindsReel(wide));
        Object photoReel = sized(reel(1, "https://scontent.cdninstagram.com/photo.jpg"), 1080, 1080);
        assertNull("the photo still shows", instagramBindsReel(photoReel));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, !report.contains(ReelsPipStills.HOOK));
    }

    // ---- Sound under a photo (#1006) ----

    /**
     * Going from a video to a photo, Instagram starts the player it had again: it's paused once its
     * start is done, and Play in the window plays nothing over the photo.
     */
    @Test
    public void aVideoStartingUnderAPhotoIsPaused() {
        SettingsPauseForTests.Players players = SettingsPauseForTests.install();
        try {
            inWindow = true;
            Object video = new Object();
            assertNull(instagramBindsReel(reel(1, "https://scontent.cdninstagram.com/photo.jpg")));
            players.start(video);
            assertTrue("its start goes through first", players.isPlaying(video));
            idle();
            assertFalse(players.isPlaying(video));
            assertEquals(Collections.singletonList(video), players.paused);
            String report = String.join("\n", HookStatus.report());
            assertTrue(report, report.contains(ReelsPipStills.COUNT_QUIET + " 1"));

            ReelsPipButtons.playTapped();
            assertTrue("the reel before stays quiet", players.played.isEmpty());
        } finally {
            SettingsPauseForTests.forget();
            ReelsPipButtons.resetForTests();
        }
    }

    /** What still plays once a photo's bind is done is paused then too. */
    @Test
    public void whatStillPlaysAfterAPhotosBindIsPaused() {
        inWindow = true;
        instagramBindsReel(reel(1, "https://scontent.cdninstagram.com/photo.jpg"));
        assertEquals(Arrays.asList("fetch https://scontent.cdninstagram.com/photo.jpg", "pause"), events);
        idle();
        assertEquals(Arrays.asList("fetch https://scontent.cdninstagram.com/photo.jpg", "pause", "pause"), events);
    }

    /** A video reel, a carousel's video page, a screen that isn't the window or the switch off keep a video playing. */
    @Test
    public void aVideoStartingOverAVideoOrOutsideTheWindowPlays() {
        SettingsPauseForTests.Players players = SettingsPauseForTests.install();
        try {
            Object video = new Object();
            instagramBindsReel(reel(1, "https://scontent.cdninstagram.com/photo.jpg"));
            players.start(video);
            idle();
            assertTrue("not the small window", players.isPlaying(video));

            inWindow = true;
            Object reel = reel(2, null);
            assertSame(reel, instagramBindsReel(reel));
            players.start(video);
            idle();
            assertTrue("a video reel", players.isPlaying(video));

            Object pages = carousel(page(2, "https://scontent.cdninstagram.com/1.jpg"), page(1, "https://scontent.cdninstagram.com/2.jpg"));
            assertSame(pages, instagramBindsReel(pages));
            players.start(video);
            idle();
            assertTrue("a carousel's video page", players.isPlaying(video));

            instagramBindsReel(reel(1, "https://scontent.cdninstagram.com/photo.jpg"));
            Settings.REELS_PIP_STILLS.save(false);
            players.start(video);
            idle();
            assertTrue("the switch off", players.isPlaying(video));
            assertTrue(players.paused.isEmpty());
        } finally {
            SettingsPauseForTests.forget();
        }
    }

    // ---- A photo's song (#1129) ----

    /**
     * A photo with a song binds the window's player to the post's own source, its song, as the Reels
     * viewer does: that player plays on under the picture, the reel before's is paused once the bind
     * is done and again when Instagram starts it, and Play in the window plays the song alone.
     */
    @Test
    public void aPhotosSongPlaysWhileTheReelBeforesStops() {
        SettingsPauseForTests.Players players = SettingsPauseForTests.install();
        try {
            inWindow = true;
            pausePlayers = true;
            Object before = new Object();
            windowPlayer = new Object();
            players.start(before);

            Object reel = withSong(reel(1, "https://scontent.cdninstagram.com/photo.jpg"));
            ReelsPipStills.binding(bindLambda, bindScope, layout);
            assertSame("the bind goes on with the reel", reel, ReelsPipStills.bound(layout, reel));
            assertNull("for the post's own source", ReelsPipStills.page(reel));
            ReelsPipStills.bindsPlayer(windowPlayer);
            assertNotNull("the picture shows over the player", slides().picture.getDrawable());
            players.start(windowPlayer);
            idle();
            assertTrue("the song plays", players.isPlaying(windowPlayer));
            assertFalse("the reel before's player stops", players.isPlaying(before));

            players.start(before);
            idle();
            assertFalse("and stops again when Instagram starts it", players.isPlaying(before));
            assertTrue(players.isPlaying(windowPlayer));
            assertEquals(Arrays.asList(before, before), players.paused);
            String report = String.join("\n", HookStatus.report());
            assertTrue(report, report.contains(ReelsPipStills.COUNT_SONG + " 1"));

            ReelsPipButtons.pauseTapped();
            assertFalse(players.isPlaying(windowPlayer));
            ReelsPipButtons.playTapped();
            assertEquals("Play plays the song alone", Collections.singletonList(windowPlayer), players.played);
        } finally {
            SettingsPauseForTests.forget();
            ReelsPipButtons.resetForTests();
        }
    }

    /**
     * A carousel's song plays on as Next turns to its next picture, with no bind. A photo without a
     * song after it binds no player, and the song's player Instagram had is paused under it.
     */
    @Test
    public void aPhotoWithoutASongStaysSilent() {
        SettingsPauseForTests.Players players = SettingsPauseForTests.install();
        try {
            inWindow = true;
            pausePlayers = true;
            windowPlayer = new Object();
            Object pages = withSong(carousel(page(1, "https://scontent.cdninstagram.com/1.jpg"), page(1, "https://scontent.cdninstagram.com/2.jpg")));
            bindReel = pages;
            assertSame(pages, instagramBindsReel(pages));
            players.start(windowPlayer);
            idle();
            events.clear();
            assertEquals(1, ReelsPipStills.skip(new Intent(ReelsPipStills.ACTION_NEXT)));
            idle();
            assertEquals("https://scontent.cdninstagram.com/2.jpg", slides().want);
            assertFalse("no bind and no pause: " + events, events.contains("bind null") || events.contains("pause"));
            assertTrue("the song plays on", players.isPlaying(windowPlayer));

            Object silent = reel(1, "https://scontent.cdninstagram.com/photo.jpg");
            assertNull("no song binds no player", instagramBindsReel(silent));
            assertFalse("the song before stops", players.isPlaying(windowPlayer));
            players.start(windowPlayer);
            idle();
            assertFalse("and stays quiet when Instagram starts it", players.isPlaying(windowPlayer));
        } finally {
            SettingsPauseForTests.forget();
        }
    }

    // ---- Helpers ----

    /** Gives a reel's Media a size. */
    private Object sized(Object reel, int width, int height) {
        Object media = mediaOf.get(reel);
        widthOf.put(media, width);
        heightOf.put(media, height);
        return reel;
    }


    /**
     * The way the patched bind runs: its arguments, then the reel, then the page, and with a reel,
     * its player right before it gets the source. Answers the page.
     */
    private Integer instagramBinds(Object reel) {
        ReelsPipStills.binding(bindLambda, bindScope, layout);
        Object answer = ReelsPipStills.bound(layout, reel);
        Integer page = ReelsPipStills.page(answer);
        if (answer != null && windowPlayer != null) ReelsPipStills.bindsPlayer(windowPlayer);
        return page;
    }

    /** The same, answering the reel the bind goes on with. */
    private Object instagramBindsReel(Object reel) {
        ReelsPipStills.binding(bindLambda, bindScope, layout);
        Object answer = ReelsPipStills.bound(layout, reel);
        ReelsPipStills.page(answer);
        if (answer != null && windowPlayer != null) ReelsPipStills.bindsPlayer(windowPlayer);
        return answer;
    }

    /** Gives a reel's Media a song. */
    private Object withSong(Object reel) {
        songs.add(mediaOf.get(reel));
        return reel;
    }

    private Object reel(int type, String picture) {
        Object reel = new Object();
        Object media = page(type, picture);
        mediaOf.put(reel, media);
        return reel;
    }

    private Object page(int type, String picture) {
        Object media = new Object();
        typeOf.put(media, type);
        if (picture != null) pictureOf.put(media, picture);
        return media;
    }

    private Object carousel(Object... pages) {
        Object reel = new Object();
        Object media = new Object();
        typeOf.put(media, 8);
        pagesOf.put(media, Arrays.asList(pages));
        mediaOf.put(reel, media);
        return reel;
    }

    private ReelsPipStills.Slides findSlides() {
        for (int i = 0; i < layout.getChildCount(); i++) {
            if (layout.getChildAt(i) instanceof ReelsPipStills.Slides) return (ReelsPipStills.Slides) layout.getChildAt(i);
        }
        return null;
    }

    private ReelsPipStills.Slides slides() {
        ReelsPipStills.Slides slides = findSlides();
        assertNotNull("the pictures are over the layout", slides);
        return slides;
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }
}
