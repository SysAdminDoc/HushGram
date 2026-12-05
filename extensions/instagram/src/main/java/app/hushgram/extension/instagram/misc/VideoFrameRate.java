/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Display;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Match the video's frame rate (#868), a switch of Use the highest refresh rate: tells Android how
 * many frames a second the video playing in a reel, a story or the feed has, and asks Instagram's
 * window for a refresh rate that frame rate divides into, so a screen that picks its own refresh
 * rate has one the video fits into evenly to settle on.
 *
 * <p>Instagram's player draws a video on a TextureView, which Android composes into the app's own
 * window, so the screen only sees the window redrawn and has to guess the video's rate. Some phones
 * guess badly: a vivo X300 Ultra hops between 60, 40 and 30 Hz under a 30 fps reel, and 40 Hz can't
 * show 30 frames evenly, so the reel judders. A video on a SurfaceView has a layer of its own that the
 * screen measures, so it isn't asked about here.
 *
 * <p>Before each frame of a resumed activity this reads the timestamp of the newest frame on each
 * video it found, works out how many frames a second come from the last {@link #WINDOW}, rounds that
 * to the nearest usual video rate and asks for it two ways:
 *
 * <ul>
 *   <li>On the video's view ({@code View.setRequestedFrameRate}, Android 15), which the window passes
 *       on as the rate of a fixed-rate source where the phone's Android does (a Galaxy S25 on One UI
 *       keeps it and never hands it to the screen).
 *   <li>On the window ({@code preferredDisplayModeId}), the way Use the highest refresh rate asks: the
 *       slowest display mode at the current resolution whose rate is a whole multiple of the video's
 *       and at least {@link #LOWEST_REFRESH} Hz, so 60 Hz for a 30 fps reel and 120 Hz for a 24 fps
 *       film where the screen has it. With no such mode it asks for that multiple by rate
 *       ({@code preferredRefreshRate}) and leaves the phone to pick. While Use the highest refresh rate
 *       is on, which asks the same window for the fastest mode, it asks for the fastest mode the video
 *       fits instead, so 96 Hz for a 48 fps video on a 120 Hz screen with a 96 Hz mode. When the fastest
 *       mode already fits (a 30 fps reel at 120 Hz), or no mode fits, the window keeps the fastest mode
 *       and Hook status counts it. One UI ignores the view's ask, so this one is what a Galaxy goes by.
 * </ul>
 *
 * <p>While Use the highest refresh rate is on, with this switch on or off, a playing video's view asks
 * for the rate of that fastest mode instead of its own, or for the slower one its window holds for it.
 * A screen that decides per layer lowers the rate
 * under a playing video that asks for nothing or for its own rate, even with the window holding the
 * fastest mode, and the reporter of #868 traced Instagram's player handing a 60 fps reel's frames to
 * its TextureView about 10 and 20 ms apart: at 60 Hz two frames often land in one refresh and the first
 * is dropped, at 120 Hz they rarely do. When the display's modes can't be read it asks for Android's
 * high category instead.
 *
 * <p>One window has one refresh rate, so it follows one video: the one playing with the most of it on
 * the screen ({@link #onScreen}). Instagram keeps the next and previous reels' players going above and
 * below the one playing, and every video it found used to decide the window's rate: with both switches
 * on, an S22's window went back and forth between 96 and 120 Hz under a 48 fps reel as a 50 fps reel
 * readied off the screen (#868). With Match the video's frame rate alone, only that video's view asks
 * for its rate too, so two rates never pull one window apart. A video's rate also keeps through a loop
 * and through frames shown a refresh late ({@link #HOLD}).
 *
 * <p>Once a video's frames stop (paused, scrolled away), the view goes, the activity pauses or
 * closes, both switches are off or HushGram is paused, the view's request goes back to the
 * default and the window gets back what it held before, the fastest mode while Use the highest
 * refresh rate is on. Below Android 15 it does nothing. Main thread only.
 */
public final class VideoFrameRate {
    /** How each rate asked for on a video is counted in Hook status. */
    static final String ASKED = "Video frame rates asked for";
    /** How each refresh rate asked of a video's window is counted in Hook status. */
    static final String WINDOW_ASKED = "Video refresh rates asked of the window";
    /**
     * How a video's window left at the fastest mode, because that mode's rate is already a whole
     * multiple of the video's, is counted in Hook status: nothing changes on screen, but it ran.
     */
    static final String FITS = "window already fits the video";
    /** How a video's window left at the fastest mode, because no mode at its size fits the video, is counted in Hook status. */
    static final String NO_FIT = "no display mode fits the video";
    /** How often a watched window is searched for videos. */
    static final long SCAN_EVERY_MS = 500;
    /** A video with no new frame for this long has stopped, and its request is taken back. */
    static final long STOPPED_AFTER_MS = 300;
    /** A gap this long between two frames (a seek, the next clip) starts the count again. */
    static final long GAP_NS = 250_000_000L;
    /** How many of the newest frames a rate is worked out from. */
    static final int WINDOW = 31;
    /** The fewest frames a rate is worked out from. */
    static final int MIN_FRAMES = 12;
    /** The rates videos come in. A measured rate counts as the nearest. */
    static final float[] RATES = {24f, 25f, 30f, 48f, 50f, 60f};
    /** How far, as a share of it, a measured rate may be from the nearest usual one. */
    static final float TOLERANCE = 0.08f;
    /**
     * How far, as a share of it, a rate read over a whole {@link #WINDOW} may be from the rate a video
     * settled on and leave it there. 48 and 50 fps, and 24 and 25, are about 4% apart, and a window
     * whose first frame came two refreshes late at 120 Hz reads a 48 fps video about 2.6% fast (#868).
     */
    static final float HOLD = 0.03f;
    /** The most views one search looks at, and the most videos one window follows. */
    static final int SCAN_LIMIT = 5000;
    static final int VIDEO_LIMIT = 8;
    /** What a view asks for when it asks for nothing: Android's default, {@code REQUESTED_FRAME_RATE_CATEGORY_DEFAULT}. */
    static final float DEFAULT = Float.NaN;
    /** What a video asks for to hold a fast rate when the display's modes can't be read. */
    static final float HIGH = View.REQUESTED_FRAME_RATE_CATEGORY_HIGH;
    /** The slowest refresh rate a window is asked for, in Hz: below it, scrolling would stutter. */
    static final float LOWEST_REFRESH = 60f;
    /** How far apart, in Hz, two rates may be and still count as the same (displays report 60.000004). */
    static final float HERTZ_SLACK = 0.5f;

    /** Asks a view for a frame rate. Tests stand in. */
    interface Voter {
        void vote(View view, float rate);
    }

    /** Reads the timestamp of a video's newest frame, in nanoseconds, or 0 when it has none. Tests stand in. */
    interface Stamps {
        long newest(TextureView view);
    }

    /** What the screen showing [decor] can run, the current mode's id in currentId[0], or null when it can't be read. Tests stand in. */
    interface Modes {
        @Nullable RefreshRate.Mode[] of(View decor, int[] currentId);
    }

    /** How many pixels of a video's view show on the screen, 0 when none do. Tests stand in. */
    interface Shown {
        long area(TextureView view);
    }

    static volatile Voter voter = VideoFrameRate::request;
    static volatile Stamps stamps = VideoFrameRate::stampOf;
    static volatile Modes modes = VideoFrameRate::modesOf;
    static volatile Shown shown = VideoFrameRate::onScreen;

    /** The watched windows. Main thread only. */
    private static final Map<View, Watched> WATCHED = new WeakHashMap<>();
    /** Where a view shows, reused. Main thread only. */
    private static final Rect VISIBLE = new Rect();
    private static volatile boolean registered;

    private VideoFrameRate() {
    }

    /** Called as the application starts. Does nothing in a build without Use the highest refresh rate, or below Android 15. */
    public static void install(Context context) {
        try {
            if (registered || !(context instanceof Application) || !SettingsStatus.refreshRate()) return;
            if (Build.VERSION.SDK_INT < 35) return;
            registered = true;
            ((Application) context).registerActivityLifecycleCallbacks(new Watcher());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REFRESH_RATE, "video frame rate start", failure);
        }
    }

    /**
     * Whether either switch has videos ask for a rate right now: this one, or Use the highest refresh
     * rate, which holds its rate while a video plays. Off while paused or before the settings are read.
     */
    static boolean on() {
        return Utils.settingsReady() && !HushgramPause.isPaused()
                && (Settings.MATCH_VIDEO_FRAME_RATE.get() || Settings.HIGHEST_REFRESH_RATE.get());
    }

    /** Whether Use the highest refresh rate asks for the window itself right now, so the window gets the fastest mode a video fits. */
    static boolean highestAsks() {
        return Settings.HIGHEST_REFRESH_RATE.get();
    }

    /** Whether Match the video's frame rate asks a playing video's window for a rate the video fits. */
    static boolean matchAsks() {
        return Settings.MATCH_VIDEO_FRAME_RATE.get();
    }

    /**
     * The usual video rate [count] frame timestamps (nanoseconds, oldest first) come at, or 0 when
     * there are too few or they don't come near one. The rate is read over the whole span, so frames
     * Android showed late or early still add up to the video's own rate.
     */
    static float rateOf(long[] stamps, int count) {
        return nearest(measured(stamps, count));
    }

    /** How many frames a second [count] timestamps (nanoseconds, oldest first) come at, over their whole span, or 0 when there are too few. */
    static double measured(long[] stamps, int count) {
        if (count < MIN_FRAMES) return 0;
        long span = stamps[count - 1] - stamps[0];
        return span <= 0 ? 0 : (count - 1) * 1e9 / span;
    }

    /** The usual video rate nearest [measured] frames a second, or 0 when none is within {@link #TOLERANCE}. */
    static float nearest(double measured) {
        float best = 0;
        double off = Double.MAX_VALUE;
        for (float rate : RATES) {
            double distance = Math.abs(measured - rate) / rate;
            if (distance < off) {
                off = distance;
                best = rate;
            }
        }
        return off <= TOLERANCE ? best : 0;
    }

    /** Whether [hertz] is a whole multiple of [rate], within {@link #HERTZ_SLACK}. */
    static boolean multipleOf(float hertz, float rate) {
        if (rate <= 0) return false;
        long times = Math.round(hertz / rate);
        return times >= 1 && Math.abs(hertz - times * rate) <= HERTZ_SLACK;
    }

    /**
     * The id of the slowest mode with [current]'s pixel size whose rate is a whole multiple of [rate]
     * and at least {@link #LOWEST_REFRESH}, or 0 when there's none or [current] isn't in [modes]
     * (Android numbers display modes from 1). The first of equal rates wins, so the answer doesn't
     * move between calls.
     */
    static int modeFor(float rate, int current, @Nullable RefreshRate.Mode[] modes) {
        if (modes == null || rate <= 0) return 0;
        RefreshRate.Mode now = null;
        for (RefreshRate.Mode mode : modes) if (mode != null && mode.id == current) now = mode;
        if (now == null) return 0;
        RefreshRate.Mode best = null;
        for (RefreshRate.Mode mode : modes) {
            if (mode == null || mode.width != now.width || mode.height != now.height) continue;
            if (mode.hertz < LOWEST_REFRESH - HERTZ_SLACK || !multipleOf(mode.hertz, rate)) continue;
            if (best == null || mode.hertz < best.hertz - HERTZ_SLACK) best = mode;
        }
        return best == null ? 0 : best.id;
    }

    /**
     * The id of the fastest mode with [current]'s pixel size whose rate is [rate] or a whole multiple of
     * it, what a video's window asks for while Use the highest refresh rate is on, or 0 when there's
     * none or [current] isn't in [modes]. The first of equal rates wins.
     */
    static int fastestModeFor(float rate, int current, @Nullable RefreshRate.Mode[] modes) {
        if (modes == null || rate <= 0) return 0;
        RefreshRate.Mode now = null;
        for (RefreshRate.Mode mode : modes) if (mode != null && mode.id == current) now = mode;
        if (now == null) return 0;
        RefreshRate.Mode best = null;
        for (RefreshRate.Mode mode : modes) {
            if (mode == null || mode.width != now.width || mode.height != now.height || !multipleOf(mode.hertz, rate)) continue;
            if (best == null || mode.hertz > best.hertz + HERTZ_SLACK) best = mode;
        }
        return best == null ? 0 : best.id;
    }

    /** The rate of the mode [id] in [modes], or 0 when it isn't there. */
    static float hertzOf(int id, @Nullable RefreshRate.Mode[] modes) {
        if (modes == null || id == 0) return 0;
        for (RefreshRate.Mode mode : modes) if (mode != null && mode.id == id) return mode.hertz;
        return 0;
    }

    /**
     * The rate of the fastest mode with [current]'s pixel size, the one Use the highest refresh rate
     * asks the window for, or 0 when there's none or [current] isn't in [modes].
     */
    static float fastestRate(int current, @Nullable RefreshRate.Mode[] modes) {
        return hertzOf(RefreshRate.fastestId(current, modes), modes);
    }

    /** The smallest whole multiple of [rate] that is at least {@link #LOWEST_REFRESH}: what's asked by rate when no mode has it. */
    static float refreshFor(float rate) {
        long times = Math.max(1, (long) Math.ceil((LOWEST_REFRESH - HERTZ_SLACK) / rate));
        return times * rate;
    }

    /** Starts following [window]'s videos before each frame, once. */
    static void track(@Nullable Window window) {
        View decor = window == null ? null : window.getDecorView();
        if (decor == null || WATCHED.containsKey(decor)) return;
        Watched watched = new Watched(decor, window);
        WATCHED.put(decor, watched);
        decor.getViewTreeObserver().addOnPreDrawListener(watched);
    }

    /** Stops following [decor], taking back what it asked for. */
    static void release(@Nullable View decor) {
        Watched watched = decor == null ? null : WATCHED.remove(decor);
        if (watched == null) return;
        if (decor.getViewTreeObserver().isAlive()) decor.getViewTreeObserver().removeOnPreDrawListener(watched);
        watched.stopAll();
    }

    /** Takes back what [decor]'s videos asked for, and keeps following it. */
    static void quiet(@Nullable View decor) {
        Watched watched = decor == null ? null : WATCHED.get(decor);
        if (watched != null) watched.stopAll();
    }

    @Nullable
    static Watched watchedForTests(View decor) {
        return WATCHED.get(decor);
    }

    /**
     * Called by Use the highest refresh rate before it asks [window] for a mode: whether a playing video
     * holds the window at a mode the video fits right now. If so, the video's ask stays in force, and
     * once the video stops the window gets [mode] back in place of [replaced] (in place of whatever it
     * held before the video asked when [replaced] is -1). Without it, Use the highest refresh rate put its
     * fastest mode over a 48 fps video's 96 Hz (#868). Main thread only.
     */
    static boolean videoHolds(@Nullable Window window, int replaced, int mode) {
        View decor = window == null ? null : window.peekDecorView();
        Watched watched = decor == null ? null : WATCHED.get(decor);
        return watched != null && watched.window.holdsFor(replaced, mode);
    }

    static void resetForTests() {
        WATCHED.clear();
        voter = VideoFrameRate::request;
        stamps = VideoFrameRate::stampOf;
        modes = VideoFrameRate::modesOf;
        shown = VideoFrameRate::onScreen;
    }

    private static void request(View view, float rate) {
        if (Build.VERSION.SDK_INT >= 35) view.setRequestedFrameRate(rate);
    }

    private static long stampOf(TextureView view) {
        SurfaceTexture texture = view.getSurfaceTexture();
        return texture == null || !view.isAvailable() ? 0 : texture.getTimestamp();
    }

    @Nullable
    private static RefreshRate.Mode[] modesOf(View decor, int[] currentId) {
        Display display = decor.getDisplay();
        return display == null ? null : RefreshRate.displayModes(display, currentId);
    }

    /**
     * How many pixels of [view] show on its window's screen: 0 while the window isn't showing, for a
     * see-through view, and for one laid out off the screen, like the next and previous reels Instagram
     * keeps ready above and below the one playing. Main thread only.
     */
    static long onScreen(TextureView view) {
        if (view.getWindowVisibility() != View.VISIBLE || view.getAlpha() <= 0f) return 0;
        if (!view.getGlobalVisibleRect(VISIBLE)) return 0;
        return (long) VISIBLE.width() * VISIBLE.height();
    }

    /**
     * What one window was asked for and what it held before, so it gets that back. Main thread only.
     * Every call is its own try: a failure leaves the window as it was and is reported, never thrown.
     */
    static final class WindowAsk {
        private final WeakReference<Window> window;
        /** Whether the window holds this class's request now. */
        private boolean holding;
        private int earlierMode;
        private float earlierRefresh;
        private int askedMode;
        private float askedRefresh;
        /** The video rate the window was last asked or left about, or 0 when it holds nothing of this class's. */
        float rate;
        /** Whether Use the highest refresh rate was on when the window was last asked or left about. */
        private boolean underHighest;
        /** Whether the window was left as it was for [rate]: the fastest mode already fits it, or none does. */
        private boolean left;
        /**
         * The rate of the mode the window holds for a video while Use the highest refresh rate is on, or 0.
         * The video's view asks for the same rate.
         */
        float held;
        /** Set once a request threw: from then on this window is left as Instagram has it. */
        private boolean broken;

        WindowAsk(@Nullable Window window) {
            this.window = new WeakReference<>(window);
        }

        /**
         * Asks the window for a refresh rate [video]'s frame rate divides into, or gives it back with 0.
         * Alone, that's the slowest mode of 60 Hz or more ({@link #modeFor}). While Use the highest
         * refresh rate is on, it's the fastest mode the video fits ({@link #fastestModeFor}): when that's
         * the fastest mode itself, or no mode fits, the window keeps the fastest mode Use the highest
         * refresh rate asked for, and Hook status counts it ({@link #FITS}, {@link #NO_FIT}). It used to
         * stand aside whenever Use the highest refresh rate was on, so with both on a video's window was
         * never asked (#868).
         */
        void ask(View decor, float video) {
            if (broken) return;
            try {
                Window target = window.get();
                if (target == null) return;
                if (video <= 0) {
                    giveBack();
                    return;
                }
                boolean highest = highestAsks();
                WindowManager.LayoutParams params = target.getAttributes();
                // Something else asked the window since: what it asked is what comes back later.
                if (holding && !holds(params)) holding = false;
                if (video == rate && highest == underHighest && (holding || left)) return;
                int[] current = new int[1];
                RefreshRate.Mode[] found = modes.of(decor, current);
                int id;
                if (highest) {
                    int fastest = RefreshRate.fastestId(current[0], found);
                    id = fastestModeFor(video, current[0], found);
                    if (id == 0 || id == fastest) {
                        leave(video, id != 0, hertzOf(fastest, found));
                        return;
                    }
                } else {
                    id = modeFor(video, current[0], found);
                }
                if (!holding) {
                    earlierMode = params.preferredDisplayModeId;
                    earlierRefresh = params.preferredRefreshRate;
                }
                if (id != 0) {
                    params.preferredDisplayModeId = id;
                    params.preferredRefreshRate = earlierRefresh;
                } else {
                    params.preferredDisplayModeId = earlierMode;
                    params.preferredRefreshRate = refreshFor(video);
                }
                askedMode = params.preferredDisplayModeId;
                askedRefresh = params.preferredRefreshRate;
                holding = true;
                rate = video;
                underHighest = highest;
                left = false;
                float hertz = id != 0 ? hertzOf(id, found) : askedRefresh;
                held = highest ? hertz : 0;
                target.setAttributes(params);
                HookStatus.counted(FamilyNames.REFRESH_RATE, WINDOW_ASKED);
                int mode = id;
                Logger.printDebug(() -> "Video frame rate: the video runs at " + Math.round(video) + " fps, so its window asks for "
                        + Math.round(hertz) + " Hz" + (mode != 0 ? " (display mode " + mode + ")" : " by rate")
                        + (highest ? ", the fastest the video fits" : ""));
            } catch (Throwable failure) {
                broken = true;
                HookStatus.threw(FamilyNames.REFRESH_RATE, "video refresh rate", failure);
                giveBack();
            }
        }

        /**
         * Leaves the window at the fastest mode Use the highest refresh rate asked for ([fastest] Hz) while
         * [video] plays: that mode already [fits] it, or none fits. What this class held goes back first.
         */
        private void leave(float video, boolean fits, float fastest) {
            giveBack();
            rate = video;
            underHighest = true;
            left = true;
            HookStatus.counted(FamilyNames.REFRESH_RATE, fits ? FITS : NO_FIT);
            String mode = fastest > 0 ? "its fastest mode, " + Math.round(fastest) + " Hz" : "its fastest mode";
            Logger.printDebug(() -> "Video frame rate: the video runs at " + Math.round(video) + " fps, and "
                    + (fits ? "the window's fastest mode already fits it, so the window keeps " + mode
                    : "no display mode at this size fits it, so the window keeps " + mode));
        }

        private boolean holds(WindowManager.LayoutParams params) {
            return params.preferredDisplayModeId == askedMode && Float.compare(params.preferredRefreshRate, askedRefresh) == 0;
        }

        /**
         * Whether the window holds this class's request now. If so, [mode] is what it gets back once the
         * video stops, in place of [replaced] (of anything when [replaced] is -1). See {@link #videoHolds}.
         */
        boolean holdsFor(int replaced, int mode) {
            try {
                Window target = window.get();
                if (broken || !holding || target == null || !holds(target.getAttributes())) return false;
                if (replaced < 0 || earlierMode == replaced) earlierMode = mode;
                return true;
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REFRESH_RATE, "video refresh rate hand back", failure);
                return false;
            }
        }

        /**
         * Puts back what the window held before this class asked, while it still holds this class's
         * request: a window something else asked since (Use the highest refresh rate) keeps that.
         */
        void giveBack() {
            rate = 0;
            left = false;
            held = 0;
            if (!holding) return;
            holding = false;
            try {
                Window target = window.get();
                if (target == null) return;
                WindowManager.LayoutParams params = target.getAttributes();
                if (!holds(params)) return;
                params.preferredDisplayModeId = earlierMode;
                params.preferredRefreshRate = earlierRefresh;
                target.setAttributes(params);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REFRESH_RATE, "video refresh rate give back", failure);
            }
        }
    }

    /** One window's videos, looked at before each of its frames. */
    static final class Watched implements ViewTreeObserver.OnPreDrawListener {
        private final WeakReference<View> decor;
        final List<Video> videos = new ArrayList<>();
        final WindowAsk window;
        private long scanned = Long.MIN_VALUE;
        /** The rate a playing video holds while Use the highest refresh rate is on, read once per search; 0 until read. */
        private float hold;
        /** The video the window follows, the one playing with the most of it on the screen, or null. */
        @Nullable private Video deciding;

        Watched(View decor, @Nullable Window window) {
            this.decor = new WeakReference<>(decor);
            this.window = new WindowAsk(window);
        }

        @Override
        public boolean onPreDraw() {
            try {
                frame(SystemClock.uptimeMillis());
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REFRESH_RATE, "video frame rate", failure);
                window.giveBack();
            }
            return true;
        }

        /** What happens before a frame drawn at [now] (uptime, milliseconds). */
        void frame(long now) {
            View root = decor.get();
            if (root == null) return;
            if (!on()) {
                stopAll();
                return;
            }
            if (scanned == Long.MIN_VALUE || now - scanned >= SCAN_EVERY_MS) {
                scanned = now;
                find(root, new int[]{SCAN_LIMIT});
                hold = 0;
            }
            // Use the highest refresh rate holds the window at the fastest mode, and Android 15 lowers the
            // rate under a playing video that asks for nothing or for its own rate (#868). So a video asks
            // for the fastest mode's rate itself.
            if (highestAsks()) {
                if (hold == 0) hold = fastest(root);
            } else {
                hold = 0;
            }
            for (int i = videos.size() - 1; i >= 0; i--) {
                if (!videos.get(i).measure(now)) videos.remove(i);
            }
            // One window has one refresh rate, so it follows the video on the screen alone: the reels
            // Instagram readies off the screen used to decide it as often as the one playing (#868).
            Video decider = decide();
            window.ask(root, matchAsks() && decider != null ? decider.own : 0);
            // With Match the video's frame rate on too, the window may hold a slower mode the video fits, and
            // the video asks for that one: a view asking for the fastest would pull the other way.
            float vote = hold != 0 && window.held > 0 ? window.held : hold;
            for (Video video : videos) {
                if (hold != 0) {
                    if (video.playing()) video.ask(vote);
                } else if (video == decider) {
                    video.ask(video.own);
                } else {
                    // Off the screen or smaller: a view asking for its own rate would pull the window from the one shown.
                    video.takeBack();
                }
            }
        }

        /** The video playing with the most of it on the screen, the one followed so far on a tie, or null when none is. */
        @Nullable
        private Video decide() {
            Video best = null;
            for (Video video : videos) {
                if (video.own <= 0 || video.area <= 0) continue;
                if (best == null || video.area > best.area || (video.area == best.area && video == deciding)) best = video;
            }
            if (best != null && best != deciding) {
                float rate = best.own;
                int others = videos.size() - 1;
                Logger.printDebug(() -> "Video frame rate: the window follows the video on the screen, at " + Math.round(rate)
                        + " fps" + (others > 0 ? ", over " + others + " other video" + (others == 1 ? "" : "s") + " in the window" : ""));
            }
            deciding = best;
            return best;
        }

        void stopAll() {
            for (Video video : videos) video.stop();
            videos.clear();
            scanned = Long.MIN_VALUE;
            hold = 0;
            deciding = null;
            window.giveBack();
        }

        /** The fastest mode's rate on [root]'s screen, or {@link #HIGH} when the modes can't be read. */
        private float fastest(View root) {
            try {
                int[] current = new int[1];
                RefreshRate.Mode[] found = modes.of(root, current);
                float rate = fastestRate(current[0], found);
                return rate > 0 ? rate : HIGH;
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REFRESH_RATE, "video highest rate", failure);
                return HIGH;
            }
        }

        private void find(View view, int[] budget) {
            if (budget[0]-- <= 0 || view.getVisibility() != View.VISIBLE) return;
            if (view instanceof TextureView) {
                follow((TextureView) view);
                return;
            }
            if (!(view instanceof ViewGroup)) return;
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) find(group.getChildAt(i), budget);
        }

        private void follow(TextureView view) {
            for (Video video : videos) if (video.view.get() == view) return;
            if (videos.size() < VIDEO_LIMIT) videos.add(new Video(view));
        }
    }

    /** One video and the timestamps of its newest frames. */
    static final class Video {
        final WeakReference<TextureView> view;
        /** The newest frames' timestamps, a ring of {@link #WINDOW}. */
        private final long[] ring = new long[WINDOW];
        private int start;
        private int count;
        private long newest;
        private long changedAt;
        /** The rate asked for on the view ({@link #HIGH} included), or 0 when it asks for nothing. */
        float asked;
        /**
         * The video's own rate, worked out while it holds a fast rate too, since the window asks by it. It
         * keeps through a seek or a loop until the frames say otherwise, and is 0 when it isn't known.
         */
        float own;
        /** Whether [own] was read over a whole {@link #WINDOW} of frames. */
        private boolean settled;
        /** How many pixels of the view showed on the screen at the last look. */
        long area;

        Video(TextureView view) {
            this.view = new WeakReference<>(view);
        }

        /**
         * Reads the video's newest frame before a frame drawn at [now], works out its rate and where it
         * shows. False once the view is gone for good.
         */
        boolean measure(long now) {
            TextureView video = view.get();
            if (video == null) return false;
            if (!video.isAttachedToWindow() || !video.isShown()) {
                stop();
                return false;
            }
            long stamp = stamps.newest(video);
            if (stamp > 0 && stamp != newest) {
                if (newest != 0 && (stamp < newest || stamp - newest > GAP_NS)) count = 0;
                ring[(start + count) % WINDOW] = stamp;
                if (count < WINDOW) count++;
                else start = (start + 1) % WINDOW;
                newest = stamp;
                changedAt = now;
            } else if (now - changedAt > STOPPED_AFTER_MS) {
                stop();
                return true;
            }
            long[] ordered = new long[count];
            for (int i = 0; i < count; i++) ordered[i] = ring[(start + i) % WINDOW];
            read(ordered);
            area = shown.area(video);
            return true;
        }

        /**
         * Works out the video's rate from its newest frames' timestamps ([ordered], oldest first). A rate
         * it has keeps while the frames still come near it: within {@link #TOLERANCE} over fewer than a
         * whole {@link #WINDOW}, and once read over a whole one, within {@link #HOLD} over a whole one. So
         * a count started again after the reel loops, or frames shown a refresh late, never move a 48 fps
         * video to 50 and back (#868).
         */
        private void read(long[] ordered) {
            double measured = measured(ordered, count);
            if (measured <= 0) return;
            boolean whole = count >= WINDOW;
            if (own > 0 && (!whole || settled) && Math.abs(measured - own) / own <= (whole ? HOLD : TOLERANCE)) return;
            own = nearest(measured);
            settled = whole && own > 0;
        }

        /** Whether the video plays: it has a rate, or enough frames to have one. */
        boolean playing() {
            return own > 0 || count >= MIN_FRAMES;
        }

        /** Asks the view for [rate], once; 0 asks for nothing new. */
        void ask(float rate) {
            TextureView video = view.get();
            if (video == null || rate == 0 || rate == asked) return;
            HookStatus.invoked(FamilyNames.REFRESH_RATE);
            voter.vote(video, rate);
            asked = rate;
            HookStatus.counted(FamilyNames.REFRESH_RATE, ASKED);
        }

        /** Takes back the rate asked for on the view, if any. */
        void takeBack() {
            if (asked == 0) return;
            asked = 0;
            TextureView video = view.get();
            if (video != null) voter.vote(video, DEFAULT);
        }

        /** Takes back the rate asked for, and forgets the frames counted so far. */
        void stop() {
            count = 0;
            start = 0;
            own = 0;
            settled = false;
            area = 0;
            takeBack();
        }
    }

    private static final class Watcher implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityResumed(@NonNull Activity activity) {
            try {
                track(activity.getWindow());
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REFRESH_RATE, "video frame rate watch", failure);
            }
        }

        @Override public void onActivityPaused(@NonNull Activity activity) {
            try {
                Window window = activity.getWindow();
                if (window != null) quiet(window.peekDecorView());
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REFRESH_RATE, "video frame rate pause", failure);
            }
        }

        @Override public void onActivityDestroyed(@NonNull Activity activity) {
            try {
                Window window = activity.getWindow();
                if (window != null) release(window.peekDecorView());
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REFRESH_RATE, "video frame rate release", failure);
            }
        }

        @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) { }
        @Override public void onActivityStarted(@NonNull Activity activity) { }
        @Override public void onActivityStopped(@NonNull Activity activity) { }
        @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle state) { }
    }
}
