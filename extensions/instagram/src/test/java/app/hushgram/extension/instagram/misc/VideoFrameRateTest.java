/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.TextureView;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** When Match the video's frame rate asks for a video's frame rate and a refresh rate it divides, and when it takes them back (#868). */
@RunWith(RobolectricTestRunner.class)
public class VideoFrameRateTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final long NS_PER_SECOND = 1_000_000_000L;
    /** The screen's frames, 120 a second, in milliseconds. */
    private static final long FRAME_MS = 8;

    /**
     * Each video's next frame timestamp and how far apart its frames are, both in nanoseconds; then,
     * optionally, every how many frames one comes late, by how many nanoseconds, and which frame first.
     */
    private final Map<TextureView, long[]> clips = new HashMap<>();
    /** How many pixels of a video show on the screen, all of it unless a test says. */
    private final Map<TextureView, Long> areas = new HashMap<>();
    private final List<Object[]> votes = new ArrayList<>();
    private ActivityController<Activity> controller;
    private FrameLayout screen;
    private VideoFrameRate.Watched watched;
    private long now = 10_000;
    /** What the screen can run and the mode it's on now, a Galaxy S25 at 1080 x 2340 and 60 Hz unless a test says. */
    private RefreshRate.Mode[] modes = s25();
    private int currentMode = 10;

    @Before
    public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.MATCH_VIDEO_FRAME_RATE.save(true);
        HookStatus.clear();
        VideoFrameRate.stamps = view -> {
            long[] clip = clips.get(view);
            return clip == null ? 0 : clip[0];
        };
        VideoFrameRate.voter = (view, rate) -> votes.add(new Object[]{view, rate});
        VideoFrameRate.modes = (decor, current) -> {
            current[0] = currentMode;
            return modes;
        };
        VideoFrameRate.shown = view -> {
            Long area = areas.get(view);
            return area == null ? 1080L * 1920L : area;
        };
        controller = Robolectric.buildActivity(Activity.class).setup();
        screen = new FrameLayout(controller.get());
        controller.get().setContentView(screen);
        watched = new VideoFrameRate.Watched(screen, controller.get().getWindow());
    }

    @After
    public void restore() {
        if (controller != null) controller.close();
        VideoFrameRate.resetForTests();
        RefreshRate.source = RefreshRate::modesOf;
        Settings.MATCH_VIDEO_FRAME_RATE.resetToDefault();
        Settings.HIGHEST_REFRESH_RATE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /**
     * A Galaxy S25's modes in the order SurfaceFlinger lists them, 1440 x 3120 first, then 1080 x 2340.
     * Android numbers display modes from 1 (0 is no preference), one past SurfaceFlinger's own ids.
     */
    private static RefreshRate.Mode[] s25() {
        return new RefreshRate.Mode[]{
                new RefreshRate.Mode(1, 1440, 3120, 120.00001f),
                new RefreshRate.Mode(3, 1440, 3120, 60.000004f),
                new RefreshRate.Mode(5, 1440, 3120, 30.000002f),
                new RefreshRate.Mode(8, 1080, 2340, 120.00001f),
                new RefreshRate.Mode(9, 1080, 2340, 80f),
                new RefreshRate.Mode(10, 1080, 2340, 60.000004f),
                new RefreshRate.Mode(11, 1080, 2340, 48.000004f),
                new RefreshRate.Mode(12, 1080, 2340, 30.000002f),
                new RefreshRate.Mode(13, 1080, 2340, 24.000002f),
                new RefreshRate.Mode(14, 1080, 2340, 10f),
        };
    }

    /** A Galaxy S22's modes, as its dumpsys display lists them: 120, 96, 60, 48, 30, 24 and 10 Hz at 1080 x 2316 (#868). */
    private static RefreshRate.Mode[] s22() {
        return new RefreshRate.Mode[]{
                new RefreshRate.Mode(1, 1440, 3088, 120.00001f),
                new RefreshRate.Mode(2, 1440, 3088, 96.00001f),
                new RefreshRate.Mode(3, 1440, 3088, 60.000004f),
                new RefreshRate.Mode(8, 1080, 2316, 120.00001f),
                new RefreshRate.Mode(9, 1080, 2316, 96.00001f),
                new RefreshRate.Mode(10, 1080, 2316, 60.000004f),
                new RefreshRate.Mode(11, 1080, 2316, 48.000004f),
                new RefreshRate.Mode(12, 1080, 2316, 30.000002f),
                new RefreshRate.Mode(13, 1080, 2316, 24.000002f),
                new RefreshRate.Mode(14, 1080, 2316, 10f),
        };
    }

    private WindowManager.LayoutParams window() {
        return controller.get().getWindow().getAttributes();
    }

    /** Sets the window's own request, the way Instagram or Use the highest refresh rate would. */
    private void windowAsks(int mode, float refresh) {
        WindowManager.LayoutParams params = window();
        params.preferredDisplayModeId = mode;
        params.preferredRefreshRate = refresh;
        controller.get().getWindow().setAttributes(params);
    }

    private void assertWindow(String what, int mode, float refresh) {
        assertEquals(what + ": the mode", mode, window().preferredDisplayModeId);
        assertEquals(what + ": the rate", refresh, window().preferredRefreshRate, 0f);
    }

    private TextureView video() {
        TextureView view = new TextureView(controller.get());
        screen.addView(view, new FrameLayout.LayoutParams(1080, 1920));
        return view;
    }

    /** [view] plays at [perSecond] frames a second from now on, its first frame already shown. */
    private void play(TextureView view, double perSecond) {
        clips.put(view, new long[]{5 * NS_PER_SECOND, Math.round(NS_PER_SECOND / perSecond)});
    }

    /**
     * Draws the screen for [ms] milliseconds at 120 frames a second. Each video moves on to each
     * frame whose time has come, the way a TextureView shows the newest frame it has when the window
     * draws.
     */
    private void run(long ms) {
        run(ms, null);
    }

    /** {@link #run(long)}, with [eachFrame], or nothing when it's null, checked after every frame. */
    private void run(long ms, Runnable eachFrame) {
        long end = now + ms;
        long start = now;
        Map<TextureView, Long> began = new HashMap<>();
        for (Map.Entry<TextureView, long[]> clip : clips.entrySet()) began.put(clip.getKey(), clip.getValue()[0]);
        while (now < end) {
            now += FRAME_MS;
            for (Map.Entry<TextureView, long[]> clip : clips.entrySet()) {
                long[] state = clip.getValue();
                if (state[1] == 0) continue;
                long first = began.get(clip.getKey());
                long shown = (now - start) * 1_000_000L / state[1];
                boolean late = state.length > 4 && shown % state[2] == state[4];
                state[0] = first + shown * state[1] + (late ? state[3] : 0);
            }
            watched.frame(now);
            if (eachFrame != null) eachFrame.run();
        }
    }

    /** [view] laid out off the screen, the way Instagram readies the next and previous reels. */
    private TextureView offScreen(TextureView view) {
        areas.put(view, 0L);
        return view;
    }

    private void pause(TextureView view) {
        clips.get(view)[1] = 0;
    }

    private float lastVote(View view) {
        for (int i = votes.size() - 1; i >= 0; i--) if (votes.get(i)[0] == view) return (float) votes.get(i)[1];
        return 0;
    }

    private static long[] steps(double perSecond, int count, long... jitterNs) {
        long[] out = new long[count];
        long step = Math.round(NS_PER_SECOND / perSecond);
        for (int i = 0; i < count; i++) {
            long jitter = jitterNs.length == 0 ? 0 : jitterNs[i % jitterNs.length];
            out[i] = NS_PER_SECOND + i * step + (i == 0 || i == count - 1 ? 0 : jitter);
        }
        return out;
    }

    @Test
    public void theSwitchStartsOffAndNeedsNoRestart() {
        Settings.MATCH_VIDEO_FRAME_RATE.resetToDefault();
        assertFalse(Settings.MATCH_VIDEO_FRAME_RATE.get());
        assertFalse(Settings.MATCH_VIDEO_FRAME_RATE.rebootApp);
    }

    /** Usual video rates read as themselves, NTSC's included, through frames shown late or early. */
    @Test
    public void readsTheUsualVideoRates() {
        assertEquals(30f, VideoFrameRate.rateOf(steps(30, 31), 31), 0f);
        assertEquals(30f, VideoFrameRate.rateOf(steps(29.97, 31), 31), 0f);
        assertEquals(24f, VideoFrameRate.rateOf(steps(23.976, 31), 31), 0f);
        assertEquals(25f, VideoFrameRate.rateOf(steps(25, 31), 31), 0f);
        assertEquals(60f, VideoFrameRate.rateOf(steps(60, 31), 31), 0f);
        // A screen hopping to 40 Hz shows a 30 fps reel's frames 25 and 50 ms apart: still 30.
        assertEquals(30f, VideoFrameRate.rateOf(steps(30, 31, 8_000_000L, -8_000_000L), 31), 0f);
    }

    /** Too few frames, or a rate no video has, asks for nothing. */
    @Test
    public void tooFewFramesOrAnOddRateAskForNothing() {
        assertEquals(0f, VideoFrameRate.rateOf(steps(30, VideoFrameRate.MIN_FRAMES - 1), VideoFrameRate.MIN_FRAMES - 1), 0f);
        assertEquals(0f, VideoFrameRate.rateOf(steps(38, 31), 31), 0f);
        assertEquals(0f, VideoFrameRate.rateOf(steps(12, 31), 31), 0f);
        assertEquals(0f, VideoFrameRate.rateOf(new long[]{5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5}, 12), 0f);
    }

    /** A 30 fps reel gets 30 asked for on its own view, once, and the request goes when it pauses. */
    @Test
    public void aPlayingReelAsksForItsRateAndAPauseTakesItBack() {
        TextureView reel = video();
        play(reel, 30);
        run(1000);
        assertEquals(30f, lastVote(reel), 0f);
        assertEquals("asked once, not every frame", 1, votes.size());
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(VideoFrameRate.ASKED + " 1"));

        pause(reel);
        run(VideoFrameRate.STOPPED_AFTER_MS + 50);
        assertTrue("back to the default", Float.isNaN(lastVote(reel)));
        assertEquals(2, votes.size());
        run(1000);
        assertEquals("nothing more while paused", 2, votes.size());
    }

    /** A 24 fps clip after a 30 fps one on the same view asks again once its own frames add up. */
    @Test
    public void theNextClipAsksForItsOwnRate() {
        TextureView reel = video();
        play(reel, 30);
        run(1000);
        assertEquals(30f, lastVote(reel), 0f);
        clips.put(reel, new long[]{2 * NS_PER_SECOND, Math.round(NS_PER_SECOND / 24.0)});
        run(1500);
        assertEquals(24f, lastVote(reel), 0f);
    }

    /** Turning the switch off, or pausing HushGram, takes the request back on the next frame. */
    @Test
    public void offOrPausedTakesTheRequestBack() {
        TextureView reel = video();
        play(reel, 30);
        run(1000);
        Settings.MATCH_VIDEO_FRAME_RATE.save(false);
        run(FRAME_MS);
        assertTrue(Float.isNaN(lastVote(reel)));
        int after = votes.size();
        run(1000);
        assertEquals("off asks for nothing", after, votes.size());

        Settings.MATCH_VIDEO_FRAME_RATE.save(true);
        run(1000);
        assertEquals(30f, lastVote(reel), 0f);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        run(FRAME_MS);
        assertTrue(Float.isNaN(lastVote(reel)));
    }

    /** A video taken off the screen gives its request back, and one hidden from the start is never followed. */
    @Test
    public void aVideoThatGoesGivesItBackAndAHiddenOneIsLeftAlone() {
        TextureView reel = video();
        TextureView hidden = video();
        hidden.setVisibility(View.INVISIBLE);
        play(reel, 30);
        play(hidden, 30);
        run(1000);
        assertEquals(30f, lastVote(reel), 0f);
        assertEquals(0f, lastVote(hidden), 0f);

        screen.removeView(reel);
        run(FRAME_MS);
        assertTrue(Float.isNaN(lastVote(reel)));
        assertTrue("neither is followed now", watched.videos.isEmpty());
    }

    /** The slowest mode at the current size whose rate is a whole multiple of the video's, 60 Hz or more. */
    @Test
    public void picksTheSlowestMultipleAtTheCurrentSize() {
        RefreshRate.Mode[] s25 = s25();
        assertEquals("30 fps on 1080 x 2340: its 60 Hz, not 1440 x 3120's", 10, VideoFrameRate.modeFor(30f, 10, s25));
        assertEquals("from 120 Hz too", 10, VideoFrameRate.modeFor(30f, 8, s25));
        assertEquals("on 1440 x 3120, that size's 60 Hz", 3, VideoFrameRate.modeFor(30f, 1, s25));
        assertEquals("24 fps passes over 48 Hz for 120", 8, VideoFrameRate.modeFor(24f, 10, s25));
        assertEquals("24 fps on 1440 x 3120", 1, VideoFrameRate.modeFor(24f, 3, s25));
        assertEquals(10, VideoFrameRate.modeFor(60f, 10, s25));
        assertEquals("no mode fits 25 fps", 0, VideoFrameRate.modeFor(25f, 10, s25));
        assertEquals("a mode the display doesn't list", 0, VideoFrameRate.modeFor(30f, 99, s25));
        assertEquals(0, VideoFrameRate.modeFor(30f, 10, null));
        RefreshRate.Mode[] plain = {new RefreshRate.Mode(1, 1080, 2400, 60f), new RefreshRate.Mode(2, 1080, 2400, 120f)};
        assertEquals("a 60 and 120 Hz panel runs a 30 fps reel at 60", 1, VideoFrameRate.modeFor(30f, 2, plain));
        assertEquals(2, VideoFrameRate.modeFor(24f, 1, plain));

        assertEquals(75f, VideoFrameRate.refreshFor(25f), 0f);
        assertEquals(60f, VideoFrameRate.refreshFor(30f), 0f);
        assertEquals(72f, VideoFrameRate.refreshFor(24f), 0f);
        assertEquals(60f, VideoFrameRate.refreshFor(60f), 0f);
        assertEquals(96f, VideoFrameRate.refreshFor(48f), 0f);
    }

    /** A 30 fps reel asks its window for 60 Hz at the size it's on, once, and the pause gives the window back what it had. */
    @Test
    public void aPlayingReelAsksItsWindowAndAPauseGivesItBack() {
        windowAsks(0, 90f);
        TextureView reel = video();
        play(reel, 30);
        run(1000);
        assertWindow("playing", 10, 90f);
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(VideoFrameRate.WINDOW_ASKED + " 1"));

        pause(reel);
        run(VideoFrameRate.STOPPED_AFTER_MS + 50);
        assertWindow("paused", 0, 90f);
        run(1000);
        assertWindow("nothing more while paused", 0, 90f);
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(VideoFrameRate.WINDOW_ASKED + " 1"));
    }

    /** A 24 fps film asks for 120 Hz, and a 25 fps clip, which no S25 mode fits, asks for 75 Hz by rate. */
    @Test
    public void aFilmAsksForTheModeItDividesAndAnOddRateAsksByRate() {
        TextureView reel = video();
        play(reel, 24);
        run(1500);
        assertWindow("24 fps", 8, 0f);
        clips.put(reel, new long[]{2 * NS_PER_SECOND, Math.round(NS_PER_SECOND / 25.0)});
        run(1500);
        assertWindow("25 fps", 0, 75f);
        pause(reel);
        run(VideoFrameRate.STOPPED_AFTER_MS + 50);
        assertWindow("paused", 0, 0f);
    }

    /** With no modes to read, the window is asked by rate alone. */
    @Test
    public void unreadableModesAskByRate() {
        modes = null;
        TextureView reel = video();
        play(reel, 30);
        run(1000);
        assertWindow("playing", 0, 60f);
    }

    /** Turning the switch off, pausing HushGram, and the activity pausing or closing give the window back what it had. */
    @Test
    public void offPausedOrGoneGivesTheWindowBack() {
        Window window = controller.get().getWindow();
        VideoFrameRate.track(window);
        View decor = window.getDecorView();
        watched = VideoFrameRate.watchedForTests(decor);
        assertNotNull(watched);
        TextureView reel = video();
        play(reel, 30);
        run(1000);
        assertWindow("playing", 10, 0f);

        Settings.MATCH_VIDEO_FRAME_RATE.save(false);
        run(FRAME_MS);
        assertWindow("off", 0, 0f);
        Settings.MATCH_VIDEO_FRAME_RATE.save(true);
        run(1000);
        assertWindow("on again", 10, 0f);

        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        run(FRAME_MS);
        assertWindow("HushGram paused", 0, 0f);
        PauseForTests.resume();
        run(1000);
        assertWindow("HushGram on again", 10, 0f);

        VideoFrameRate.quiet(decor);
        assertWindow("activity paused", 0, 0f);
        run(1000);
        assertWindow("back on screen", 10, 0f);
        VideoFrameRate.release(decor);
        assertWindow("activity closed", 0, 0f);
        assertNull(VideoFrameRate.watchedForTests(decor));
    }

    /**
     * While Use the highest refresh rate is on, a 30 fps reel fits its fastest mode, 120 Hz, so the window
     * is left to it, a request held goes back, and Hook status says the window already fits. The video
     * asks for the fastest mode's rate instead of its own, which let a screen that decides per layer drop
     * to 60 Hz under it (#868).
     */
    @Test
    public void theHighestRefreshRateComesFirst() {
        Settings.HIGHEST_REFRESH_RATE.save(true);
        TextureView reel = video();
        play(reel, 30);
        run(1000);
        assertWindow("never asked", 0, 0f);
        assertEquals("the view asks for the fastest mode at this size", 120.00001f, lastVote(reel), 0f);
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains("window already fits the video 1"));

        Settings.HIGHEST_REFRESH_RATE.save(false);
        run(FRAME_MS);
        assertWindow("asked once it's off", 10, 0f);
        assertEquals("the view asks for its own rate again", 30f, lastVote(reel), 0f);
        Settings.HIGHEST_REFRESH_RATE.save(true);
        run(FRAME_MS);
        assertWindow("given back as it comes on", 0, 0f);

        Settings.HIGHEST_REFRESH_RATE.save(false);
        run(FRAME_MS);
        assertWindow("asked again", 10, 0f);
        // Flipped on in HushGram settings, it asks the window for the fastest mode at once.
        Settings.HIGHEST_REFRESH_RATE.save(true);
        windowAsks(8, 0f);
        run(1000);
        assertWindow("its 120 Hz stays", 8, 0f);
    }

    /**
     * #868: Use the highest refresh rate on its own holds its rate while a video plays. A 60 fps reel,
     * which a vivo X300 Ultra showed at 60 Hz with Use the highest refresh rate on, asks for the fastest
     * mode's rate, the window stays as Use the highest refresh rate asked, and a pause takes it back.
     */
    @Test
    public void theHighestRefreshRateHoldsWhileAVideoPlays() {
        Settings.MATCH_VIDEO_FRAME_RATE.save(false);
        Settings.HIGHEST_REFRESH_RATE.save(true);
        windowAsks(8, 0f);
        TextureView reel = video();
        play(reel, 60);
        run(1000);
        assertEquals(120.00001f, lastVote(reel), 0f);
        assertEquals("asked once, not every frame", 1, votes.size());
        assertWindow("left to Use the highest refresh rate", 8, 0f);

        pause(reel);
        run(VideoFrameRate.STOPPED_AFTER_MS + 50);
        assertTrue("back to the default", Float.isNaN(lastVote(reel)));
        assertWindow("still its fastest mode", 8, 0f);

        Settings.HIGHEST_REFRESH_RATE.save(false);
        play(reel, 60);
        run(1000);
        assertEquals("both switches off ask for nothing", 2, votes.size());
        String report = HookStatus.report().toString();
        assertFalse("with Match the video's frame rate off the window isn't looked at: " + report,
                report.contains("window already fits the video") || report.contains(VideoFrameRate.WINDOW_ASKED));
    }

    /**
     * #868 on a Galaxy S22: with both switches on, a playing video's window was never asked, so the screen
     * stayed at Use the highest refresh rate's 120 Hz whatever the video. A 48 fps video, which 120 Hz
     * doesn't fit, gets the fastest mode it does fit, 96 Hz, its view asks for the same rate, and the window
     * goes back to 120 Hz once the video stops or the viewer closes.
     */
    @Test
    public void bothOnAVideoTheFastestModeDoesntFitGetsTheFastestModeItFits() {
        Settings.HIGHEST_REFRESH_RATE.save(true);
        modes = s22();
        currentMode = 8;
        Window window = controller.get().getWindow();
        VideoFrameRate.track(window);
        View decor = window.getDecorView();
        watched = VideoFrameRate.watchedForTests(decor);
        assertNotNull(watched);
        // Use the highest refresh rate asked the window for 120 Hz as the activity resumed.
        windowAsks(8, 0f);
        TextureView reel = video();
        play(reel, 48);
        run(1500);
        assertWindow("48 fps", 9, 0f);
        assertEquals("the view asks for the window's rate", 96.00001f, lastVote(reel), 0f);
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(VideoFrameRate.WINDOW_ASKED + " 1"));

        pause(reel);
        run(VideoFrameRate.STOPPED_AFTER_MS + 50);
        assertWindow("stopped: back to the fastest mode", 8, 0f);
        play(reel, 48);
        run(1500);
        assertWindow("playing again", 9, 0f);
        VideoFrameRate.quiet(decor);
        assertWindow("activity paused: back to the fastest mode", 8, 0f);
        run(1500);
        assertWindow("back on screen", 9, 0f);
        VideoFrameRate.release(decor);
        assertWindow("viewer closed: back to the fastest mode", 8, 0f);
    }

    /**
     * With both switches on, a video the fastest mode already fits (30 and 24 fps at 120 Hz) leaves the
     * window at 120 Hz, and so does one no mode fits (25 fps on an S22). Nothing changes on screen, so
     * Hook status counts each, once per video rate, for a phone pass to tell it from never running.
     */
    @Test
    public void bothOnAVideoTheFastestModeFitsKeepsItAndSaysSo() {
        Settings.HIGHEST_REFRESH_RATE.save(true);
        modes = s22();
        currentMode = 8;
        windowAsks(8, 0f);
        TextureView reel = video();
        play(reel, 30);
        run(1500);
        assertWindow("30 fps", 8, 0f);
        assertEquals(120.00001f, lastVote(reel), 0f);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("window already fits the video 1"));
        assertFalse(report, report.contains(VideoFrameRate.WINDOW_ASKED));

        clips.put(reel, new long[]{2 * NS_PER_SECOND, Math.round(NS_PER_SECOND / 24.0)});
        run(1500);
        assertWindow("24 fps", 8, 0f);
        report = HookStatus.report().toString();
        assertTrue(report, report.contains("window already fits the video 2"));

        clips.put(reel, new long[]{4 * NS_PER_SECOND, Math.round(NS_PER_SECOND / 25.0)});
        run(1500);
        assertWindow("25 fps", 8, 0f);
        report = HookStatus.report().toString();
        assertTrue(report, report.contains("no display mode fits the video 1"));
        assertFalse(report, report.contains(VideoFrameRate.WINDOW_ASKED));
        assertEquals("the view still holds the fastest rate", 120.00001f, lastVote(reel), 0f);
    }

    /** With the display's modes unreadable, Use the highest refresh rate has a playing video ask for Android's high category. */
    @Test
    public void unreadableModesHoldTheHighCategory() {
        Settings.HIGHEST_REFRESH_RATE.save(true);
        VideoFrameRate.modes = (decor, current) -> null;
        TextureView reel = video();
        play(reel, 30);
        run(1000);
        assertEquals(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH, lastVote(reel), 0f);

        pause(reel);
        run(VideoFrameRate.STOPPED_AFTER_MS + 50);
        assertTrue("back to the default", Float.isNaN(lastVote(reel)));
    }

    /** A window something else asked since keeps that request once the video stops. */
    @Test
    public void aWindowAskedSinceKeepsThatRequest() {
        TextureView reel = video();
        play(reel, 30);
        run(1000);
        assertWindow("playing", 10, 0f);
        windowAsks(5, 0f);
        pause(reel);
        run(VideoFrameRate.STOPPED_AFTER_MS + 50);
        assertWindow("the later request", 5, 0f);
    }

    /** A display that can't be read leaves the window as Instagram has it from then on, and Hook status says so. The view still asks. */
    @Test
    public void aFailureLeavesTheWindowAlone() {
        windowAsks(0, 90f);
        VideoFrameRate.modes = (decor, current) -> {
            throw new IllegalStateException("no display");
        };
        TextureView reel = video();
        play(reel, 30);
        run(1000);
        assertWindow("untouched", 0, 90f);
        assertEquals(30f, lastVote(reel), 0f);
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains("a working 'video refresh rate' hook (it threw java.lang.IllegalStateException)"));

        VideoFrameRate.modes = (decor, current) -> {
            current[0] = currentMode;
            return modes;
        };
        clips.put(reel, new long[]{2 * NS_PER_SECOND, Math.round(NS_PER_SECOND / 24.0)});
        run(1500);
        assertWindow("still untouched", 0, 90f);
    }

    /**
     * #868 on a Galaxy S22 with both switches on: the window follows the reel on the screen alone. The next
     * reel readies at 50 fps off the screen, ahead of the playing one in the view tree (a recycled view), and
     * the reel before plays on at 30 fps above it, then goes quiet. The 48 fps reel's 96 Hz holds through it
     * all, every playing video's view asks for that 96 Hz, and the window gets 120 Hz back once the reel stops.
     */
    @Test
    public void bothOnOnlyTheReelOnTheScreenDecidesTheWindow() {
        Settings.HIGHEST_REFRESH_RATE.save(true);
        modes = s22();
        currentMode = 8;
        windowAsks(8, 0f);
        TextureView next = offScreen(video());
        TextureView reel = video();
        TextureView before = offScreen(video());
        play(reel, 48);
        play(before, 30);
        run(1000);
        assertWindow("48 fps on the screen, the reel before still playing off it", 9, 0f);
        play(next, 50);
        run(1500, () -> assertWindow("the next reel readies at 50 fps", 9, 0f));
        pause(before);
        run(1000, () -> assertWindow("the reel before goes quiet", 9, 0f));
        assertEquals(96.00001f, lastVote(reel), 0f);
        assertEquals("a reel off the screen holds the window's rate too", 96.00001f, lastVote(next), 0f);
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(VideoFrameRate.WINDOW_ASKED + " 1"));

        pause(reel);
        run(VideoFrameRate.STOPPED_AFTER_MS + 50);
        assertWindow("the reel stops: back to the fastest mode, the next one still readying", 8, 0f);
    }

    /**
     * #868 with Match the video's frame rate alone on an S22: a 24 fps reel holds 96 Hz while the next reel
     * readies at 50 fps and the one before plays on at 30 fps, then goes quiet. Neither of those asks for its
     * own rate on its view. Swiped on, the next reel (30 fps now) holds 60 Hz while the 24 fps one plays on
     * off the screen, and that one takes its view's ask back.
     */
    @Test
    public void matchAloneOnlyTheReelOnTheScreenDecidesTheWindow() {
        modes = s22();
        currentMode = 8;
        TextureView next = offScreen(video());
        TextureView reel = video();
        TextureView before = offScreen(video());
        play(reel, 24);
        play(before, 30);
        run(1500);
        assertWindow("24 fps on the screen", 9, 0f);
        play(next, 50);
        run(1500, () -> assertWindow("24 fps while the next reel readies at 50 fps", 9, 0f));
        pause(before);
        run(1000, () -> assertWindow("24 fps once the reel before goes quiet", 9, 0f));
        assertEquals(24f, lastVote(reel), 0f);
        assertEquals("the next reel asks for nothing on its view", 0f, lastVote(next), 0f);
        assertEquals("nor does the reel before", 0f, lastVote(before), 0f);

        clips.put(next, new long[]{8 * NS_PER_SECOND, Math.round(NS_PER_SECOND / 30.0)});
        areas.remove(next);
        areas.put(reel, 0L);
        run(1500);
        assertWindow("30 fps on the screen", 10, 0f);
        run(1000, () -> assertWindow("30 fps while the 24 fps reel plays on off the screen", 10, 0f));
        assertEquals(30f, lastVote(next), 0f);
        assertTrue("the reel off the screen takes its ask back", Float.isNaN(lastVote(reel)));
    }

    /**
     * #868: a 48 fps reel whose frames now and then come two refreshes late at 120 Hz (16 ms) still reads
     * 48 fps, so with both switches on its window holds 96 Hz throughout. Read plainly, a whole window of
     * frames starting with a late one comes to 49.3 fps, nearer 50 than 48.
     */
    @Test
    public void framesShownLateKeepTheVideosRate() {
        Settings.HIGHEST_REFRESH_RATE.save(true);
        modes = s22();
        currentMode = 8;
        windowAsks(8, 0f);
        TextureView reel = video();
        // Every seventh frame, from the fourth, comes 16 ms late.
        clips.put(reel, new long[]{5 * NS_PER_SECOND, Math.round(NS_PER_SECOND / 48.0), 7, 16_000_000L, 3});
        run(400);
        assertWindow("48 fps", 9, 0f);
        run(3000, () -> assertWindow("48 fps, frames late or not", 9, 0f));
        assertEquals(96.00001f, lastVote(reel), 0f);
    }

    /** #868: a reel that loops starts its count of frames again, and its window keeps the reel's rate through it. */
    @Test
    public void aLoopKeepsTheWindow() {
        Settings.HIGHEST_REFRESH_RATE.save(true);
        modes = s22();
        currentMode = 8;
        windowAsks(8, 0f);
        TextureView reel = video();
        play(reel, 48);
        run(1500);
        assertWindow("48 fps", 9, 0f);
        // Back to its first frame without a pause.
        clips.put(reel, new long[]{5 * NS_PER_SECOND, Math.round(NS_PER_SECOND / 48.0)});
        run(1000, () -> assertWindow("the reel loops", 9, 0f));
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains(VideoFrameRate.WINDOW_ASKED + " 1"));
    }

    /**
     * #868: Use the highest refresh rate asking again while a 48 fps reel holds its window at 96 Hz (flipped
     * in HushGram settings over the reel) leaves the 96 Hz, and the window gets the fastest mode back once
     * the reel stops. Turned off over a playing reel, the window gets no preference back instead of 120 Hz.
     */
    @Test
    public void theHighestRefreshRateLeavesAWindowAVideoHolds() {
        Settings.HIGHEST_REFRESH_RATE.save(true);
        modes = s22();
        currentMode = 8;
        RefreshRate.source = (activity, current) -> {
            current[0] = currentMode;
            return modes;
        };
        Activity activity = controller.get();
        Window window = activity.getWindow();
        VideoFrameRate.track(window);
        watched = VideoFrameRate.watchedForTests(window.getDecorView());
        assertNotNull(watched);
        RefreshRate.apply(activity);
        assertWindow("the fastest mode", 8, 0f);
        TextureView reel = video();
        play(reel, 48);
        run(1000);
        assertWindow("48 fps", 9, 0f);
        RefreshRate.apply(activity);
        assertWindow("asked again over the reel", 9, 0f);
        pause(reel);
        run(VideoFrameRate.STOPPED_AFTER_MS + 50);
        assertWindow("the reel stops", 8, 0f);

        play(reel, 48);
        run(1000);
        assertWindow("playing again", 9, 0f);
        Settings.HIGHEST_REFRESH_RATE.save(false);
        RefreshRate.apply(activity);
        run(1000);
        assertWindow("turned off over the reel: Match alone has 96 Hz too", 9, 0f);
        pause(reel);
        run(VideoFrameRate.STOPPED_AFTER_MS + 50);
        assertWindow("the reel stops: no preference, not 120 Hz", 0, 0f);
    }

    /** What shows on the screen: a reel laid out on it counts, one moved off it or see-through doesn't. */
    @Test
    public void aVideoOffTheScreenOrSeeThroughHasNoArea() {
        TextureView reel = shown(View.VISIBLE);
        TextureView next = shown(View.VISIBLE);
        next.setTranslationY(5000f);
        TextureView clear = shown(View.VISIBLE);
        clear.setAlpha(0f);
        TextureView away = shown(View.GONE);
        ShadowLooper.idleMainLooper();
        assertTrue("on the screen", VideoFrameRate.onScreen(reel) > 0);
        assertEquals("below the screen", 0L, VideoFrameRate.onScreen(next));
        assertEquals("see-through", 0L, VideoFrameRate.onScreen(clear));
        assertEquals("the app is in the background", 0L, VideoFrameRate.onScreen(away));
    }

    /** A video whose window reads [window]; Robolectric never reports an activity window as VISIBLE. */
    private TextureView shown(int window) {
        TextureView view = new TextureView(controller.get()) {
            @Override
            public int getWindowVisibility() {
                return window;
            }
        };
        screen.addView(view, new FrameLayout.LayoutParams(1080, 1920));
        return view;
    }
}
