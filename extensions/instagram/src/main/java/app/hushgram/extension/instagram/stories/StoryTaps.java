/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.lang.ref.WeakReference;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.feed.FeedDoubleTapSkip;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the story tap switches of the "Stop swipe up to reply" patch (#887): Stop story side
 * taps, Tap the middle to pause and Double tap to skip on stories, and the move the Previous and
 * next story buttons make ({@link StoryMoveButtons}).
 *
 * <p>A tap on a story reaches the story viewer's item delegate once the finger is up. After the
 * stickers, links and other parts of the story have had their turn, the delegate hands what's left
 * to the viewer: a tap on the left side to the viewer's tap back handler, any other tap to its tap
 * forward handler, with the tap's place on the screen. The two handlers log the tap and move to the
 * story before or after. The patch asks {@link #keepsForwardTap} or {@link #keepsBackTap} first thing
 * in them, with the viewer and the tap's x and y, and a no returns before anything moves.
 *
 * <p>A tap in the middle third of the story, with Tap the middle to pause on, pauses the story the
 * way a press and hold does, and the next one there plays it on; a mark in the middle shows which
 * ({@link Mark}). With Double tap to skip on stories on, a tap on either side of a video story is held
 * for {@link #DOUBLE_TAP_MS}. A second tap on that side in that time moves the video back or ahead as
 * far as Skip length says, and every quick tap after it as far again, with the feed's skip arrows on
 * that side. A tap nothing follows moves to the story before or after then, through the viewer's own
 * handler ({@link StoryTapsReader}). Photos have nothing to skip, so their taps aren't held. With Stop
 * story side taps on, a tap on either side keeps the story; double taps still skip. The pause, the
 * place in the video and its length come from Seek bar on stories' stubs ({@link StorySeekReader}),
 * so without that patch nothing here changes a tap.
 *
 * <p>Swiping between people's stories, the story ending on its own and Instagram's own next and
 * previous buttons call the viewer's moves directly, so they stay Instagram's. So do taps on a
 * sticker, a link or a mention.
 *
 * <p>Every hook fails open: with the switches off, HushGram paused, the settings not read yet or
 * anything thrown, the tap does what Instagram does.
 */
public final class StoryTaps {
    static final String TAP = "story side tap";
    static final String COUNT_PAUSES = "story middle tap pauses";
    static final String COUNT_SKIPS = "story double tap skips";

    /** How long a second tap on the same side has to make two taps a double tap, as Android's own detector waits. */
    static final long DOUBLE_TAP_MS = 300;

    /**
     * A video paused by a tap in the middle that's no further than this from where it was paused is
     * still paused, in milliseconds. One that moved on was played on some other way, a hold let go say.
     */
    static final int STILL_MS = 250;

    /** What the pause tells Instagram, the reason a press and hold gives. */
    static final String PAUSE_REASON = StorySeekBar.PAUSE_REASON;

    /** How long the pause or play mark shows, and its size. */
    static final long MARK_MS = 700;
    static final int MARK_DP = 72;

    /** The story viewer's player and moves, through the patches' stubs; tests stand in. */
    interface Story {
        @Nullable View view(Object viewer);
        int position(Object viewer);
        int duration(Object viewer);
        boolean seekTo(Object viewer, int positionMs);
        boolean pause(Object viewer, String reason);
        boolean resume(Object viewer);
        boolean forward(Object viewer);
        boolean back(Object viewer);
    }

    static final Story PATCHED = new Story() {
        @Override public View view(Object viewer) { return StorySeekReader.view(viewer); }
        @Override public int position(Object viewer) { return StorySeekReader.position(viewer); }
        @Override public int duration(Object viewer) { return StorySeekReader.duration(viewer); }
        @Override public boolean seekTo(Object viewer, int positionMs) { return StorySeekReader.seekTo(viewer, positionMs); }
        @Override public boolean pause(Object viewer, String reason) { return StorySeekReader.pause(viewer, reason); }
        @Override public boolean resume(Object viewer) { return StorySeekReader.resume(viewer); }
        @Override public boolean forward(Object viewer) { return StoryTapsReader.forward(viewer, null); }
        @Override public boolean back(Object viewer) { return StoryTapsReader.back(viewer, null); }
    };

    private static Story story = PATCHED;

    /** The viewer a tap in the middle paused, and where its video was then, or -1 for a photo. */
    private static WeakReference<Object> paused = new WeakReference<>(null);
    private static int pausedAt = -1;

    /** The side tap held for a double tap, while it's held. */
    @Nullable private static Held held;

    /** Set while this class moves the story itself, so its own call through the handler isn't held or kept. */
    private static boolean moving;

    @Nullable private static WeakReference<Mark> shown;
    private static volatile boolean logged;

    private StoryTaps() {
    }

    /**
     * Injected first thing in the story viewer's tap forward handler, with the viewer and the tap's x
     * and y on the screen, both null when Instagram moves on its own. True lets the tap move to the
     * story after; false keeps the story on screen. Never throws.
     */
    public static boolean keepsForwardTap(@Nullable Object viewer, @Nullable Float x, @Nullable Float y) {
        return tapped(viewer, x, 1, StoryTaps::sideTapsStopped);
    }

    /** The same as {@link #keepsForwardTap}, in the tap back handler: true lets the tap move to the story before. */
    public static boolean keepsBackTap(@Nullable Object viewer, @Nullable Float x, @Nullable Float y) {
        return tapped(viewer, x, -1, StoryTaps::sideTapsStopped);
    }

    /** A tap the handler for [way] got, 1 for forward and -1 for back, with [stopped] saying whether side taps stay put. */
    static boolean tapped(@Nullable Object viewer, @Nullable Float x, int way, BooleanSupplier stopped) {
        try {
            HookStatus.invoked(FamilyNames.STORY_SWIPE_REPLY);
            if (moving) return true;
            boolean stop = stopped.getAsBoolean();
            if (viewer == null || x == null || !Utils.settingsReady()) return !stop;
            View view = story.view(viewer);
            boolean middle = view != null && middle(view, x);
            if (!middle && Settings.STORY_DOUBLE_TAP_SKIP.get() && story.duration(viewer) > 0) {
                hold(viewer, view, way, stop);
                return false;
            }
            flush();
            if (middle && Settings.STORY_MIDDLE_TAP_PAUSE.get() && toggle(viewer, view)) return false;
            if (!stop) left(viewer);
            if (stop) Logger.printDebug(() -> "Story side tap: kept the story on screen");
            return !stop;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SWIPE_REPLY, TAP, failure);
            return true;
        }
    }

    private static boolean sideTapsStopped() {
        return Utils.settingsReady() && Settings.STOP_STORY_SIDE_TAPS.get();
    }

    /**
     * A tap on a reel shared in the story [viewer] shows, with Tap a shared reel to pause on (#1067,
     * {@link StoryReelShare}): pauses the story the way a tap in the middle does, or plays on one this
     * paused, and shows which. False when Seek bar on stories' stubs aren't filled, so the reel opens.
     */
    static boolean reelShareTapped(Object viewer) {
        flush();
        return toggle(viewer, story.view(viewer));
    }

    /** Whether the screen x [x] is in the middle third of [view]. */
    static boolean middle(View view, float x) {
        int width = view.getWidth();
        if (width <= 0) return false;
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        float fraction = (x - at[0]) / width;
        return fraction >= 1f / 3 && fraction <= 2f / 3;
    }

    /** Pauses the story, or plays on one this paused, and shows which. False when the stubs aren't filled. */
    private static boolean toggle(Object viewer, @Nullable View view) {
        if (pausedHere(viewer)) {
            if (!story.resume(viewer)) return false;
            paused = new WeakReference<>(null);
            StoryStuckHold.expect(viewer, "a middle tap");
            mark(view, false);
            Logger.printDebug(() -> "Story middle tap: played the story on");
            return true;
        }
        if (!story.pause(viewer, PAUSE_REASON)) return false;
        paused = new WeakReference<>(viewer);
        pausedAt = story.position(viewer);
        mark(view, true);
        HookStatus.counted(FamilyNames.STORY_SWIPE_REPLY, COUNT_PAUSES);
        Logger.printDebug(() -> "Story middle tap: paused the story");
        return true;
    }

    /** Whether a tap in the middle paused [viewer]'s story and it's still where it was paused. */
    static boolean pausedHere(Object viewer) {
        if (paused.get() != viewer) return false;
        if (pausedAt < 0) return true;
        int now = story.position(viewer);
        return now < 0 || Math.abs(now - pausedAt) <= STILL_MS;
    }

    /** The story on [viewer] moves to another, so the pause this made is gone with it. */
    private static void left(Object viewer) {
        if (paused.get() == viewer) paused = new WeakReference<>(null);
    }

    /** [viewer]'s story was played on another way (a seek's end, a pinch's), so the pause this made is over (#1012). */
    static void playedOn(Object viewer) {
        left(viewer);
    }

    /** A side tap on a video story: the second of a double tap skips, a first waits to see if one follows. */
    private static void hold(Object viewer, @Nullable View view, int way, boolean stop) {
        long now = SystemClock.uptimeMillis();
        Held last = held;
        if (last != null && last.viewer.get() == viewer && last.way == way && now - last.at <= DOUBLE_TAP_MS) {
            last.at = now;
            last.skipped = true;
            skip(viewer, view, way);
            return;
        }
        if (last != null) last.end();
        Held next = new Held(viewer, way, now, stop, story.position(viewer), story.duration(viewer));
        held = next;
        Utils.runOnMainThreadDelayed(next, DOUBLE_TAP_MS);
    }

    /** A held side tap lets go before another kind of tap does its part, so the taps act in order. */
    private static void flush() {
        Held last = held;
        if (last != null) last.end();
    }

    /** Moves the video [way] by Skip length, inside the video, and flashes the arrows on that side. */
    private static void skip(Object viewer, @Nullable View view, int way) {
        int length = story.duration(viewer);
        int from = story.position(viewer);
        if (length <= 0 || from < 0) return;
        int seconds = Settings.STORY_DOUBLE_TAP_SKIP_SECONDS.get();
        int to = target(from, way, length, seconds * 1000);
        boolean stays = pausedHere(viewer);
        boolean resumes = !stays && story.pause(viewer, PAUSE_REASON);
        try {
            if (story.seekTo(viewer, to)) {
                if (stays) pausedAt = to;
                HookStatus.counted(FamilyNames.STORY_SWIPE_REPLY, COUNT_SKIPS);
            }
        } finally {
            if (resumes) {
                story.resume(viewer);
                StoryStuckHold.expect(viewer, "a double tap skip");
            }
        }
        if (view != null && view.getParent() instanceof FrameLayout) {
            StoryMoveButtons.makeRoom(FeedDoubleTapSkip.flash((FrameLayout) view.getParent(), way, seconds));
        }
        if (!logged) {
            logged = true;
            Logger.printDebug(() -> "Double tap to skip on stories: moved a story " + (way < 0 ? "back" : "ahead"));
        }
    }

    /** Where a skip of [skip] milliseconds [way] from [from] lands, inside a video [length] long. */
    static int target(int from, int way, int length, int skip) {
        long to = (long) from + (way < 0 ? -skip : skip);
        return (int) Math.max(0, Math.min(Math.max(0, length - 1), to));
    }

    /**
     * Moves the story [viewer] shows to the one after for a [way] of 1, or before for -1, through the
     * viewer's own handler, as a tap on that side does. The Previous and next story buttons, and a
     * held tap nothing followed, call it. Never throws.
     */
    static boolean move(@Nullable Object viewer, int way) {
        if (viewer == null) return false;
        Held last = held;
        if (last != null && last.viewer.get() == viewer) {
            held = null;
            last.skipped = true;
        }
        moving = true;
        try {
            boolean moved = way < 0 ? story.back(viewer) : story.forward(viewer);
            if (moved) left(viewer);
            return moved;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SWIPE_REPLY, TAP, failure);
            return false;
        } finally {
            moving = false;
        }
    }

    /** A side tap held to see whether a second one makes it a double tap. */
    private static final class Held implements Runnable {
        final WeakReference<Object> viewer;
        final int way;
        final boolean stop;
        /** Where the video was and how long it was at the tap, to tell whether the story moved on meanwhile. */
        final int from;
        final int length;
        long at;
        boolean skipped;
        boolean ended;

        Held(Object viewer, int way, long at, boolean stop, int from, int length) {
            this.viewer = new WeakReference<>(viewer);
            this.way = way;
            this.at = at;
            this.stop = stop;
            this.from = from;
            this.length = length;
        }

        /** Whether the story the tap was on ended or moved on some other way while the tap was held. */
        boolean movedOn(Object on) {
            if (story.duration(on) != length) return true;
            int now = story.position(on);
            return now >= 0 && from >= 0 && now < from - STILL_MS;
        }

        /** The wait is over: a quick tap since restarts it, and otherwise a tap nothing followed moves. */
        @Override
        public void run() {
            try {
                if (ended) return;
                long left = at + DOUBLE_TAP_MS - SystemClock.uptimeMillis();
                if (left > 0) {
                    Utils.runOnMainThreadDelayed(this, left);
                    return;
                }
                end();
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.STORY_SWIPE_REPLY, TAP, failure);
            }
        }

        /**
         * Lets the tap go: a single tap moves now, unless side taps stay put or the story already moved
         * on. A double tap already skipped.
         */
        void end() {
            if (ended) return;
            ended = true;
            if (held == this) held = null;
            Object on = viewer.get();
            if (!skipped && !stop && on != null && !movedOn(on)) move(on, way);
        }
    }

    /** Shows the pause mark, or the play mark, in the middle of the frame holding [view], over what came before. */
    private static void mark(@Nullable View view, boolean pause) {
        if (view == null || !(view.getParent() instanceof FrameLayout)) return;
        FrameLayout frame = (FrameLayout) view.getParent();
        Mark old = shown == null ? null : shown.get();
        if (old != null) old.remove();
        Mark mark = new Mark(frame.getContext(), pause);
        int size = Math.round(MARK_DP * frame.getResources().getDisplayMetrics().density);
        frame.addView(mark, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        shown = new WeakReference<>(mark);
        mark.animate().alpha(0f).setStartDelay(MARK_MS / 2).setDuration(MARK_MS / 2);
        Utils.runOnMainThreadDelayed(mark::remove, MARK_MS);
    }

    /** The story viewer's view, for {@link StoryMoveButtons}. */
    @Nullable
    static View storyView(Object viewer) {
        return story.view(viewer);
    }

    /** Called with the viewer each time it comes on screen, from Seek bar on stories' hook. Never throws. */
    static void viewerResumed(Object viewer) {
        try {
            StoryMoveButtons.resumed(viewer);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SWIPE_REPLY, TAP, failure);
        }
    }

    /** Called with the viewer each time it goes, from Seek bar on stories' hook. Never throws. */
    static void viewerPaused(Object viewer) {
        try {
            left(viewer);
            Held last = held;
            if (last != null && last.viewer.get() == viewer) {
                held = null;
                last.ended = true;
            }
            StoryMoveButtons.paused(viewer);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SWIPE_REPLY, TAP, failure);
        }
    }

    /** A dark circle with two bars for a pause, or a triangle for play, like a video player's. */
    public static final class Mark extends View {
        public final boolean pause;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Mark(Context context, boolean pause) {
            super(context);
            this.pause = pause;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void remove() {
            animate().cancel();
            ViewGroup parent = (ViewGroup) getParent();
            if (parent != null) parent.removeView(this);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float width = getWidth();
            float height = getHeight();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x80000000);
            canvas.drawCircle(width / 2, height / 2, Math.min(width, height) / 2, paint);
            paint.setColor(Color.WHITE);
            float side = Math.min(width, height) * 0.36f;
            float left = (width - side) / 2;
            float top = (height - side) / 2;
            if (pause) {
                float bar = side * 0.32f;
                canvas.drawRect(left, top, left + bar, top + side, paint);
                canvas.drawRect(left + side - bar, top, left + side, top + side, paint);
            } else {
                path.reset();
                path.moveTo(left + side * 0.12f, top);
                path.lineTo(left + side, top + side / 2);
                path.lineTo(left + side * 0.12f, top + side);
                path.close();
                canvas.drawPath(path, paint);
            }
        }
    }

    @VisibleForTesting
    static void storyForTests(@Nullable Story stand) {
        story = stand == null ? PATCHED : stand;
    }

    @VisibleForTesting
    @Nullable
    static Mark markForTests() {
        Mark mark = shown == null ? null : shown.get();
        return mark == null || mark.getParent() == null ? null : mark;
    }

    @VisibleForTesting
    static void resetForTests() {
        Mark mark = shown == null ? null : shown.get();
        if (mark != null) mark.remove();
        shown = null;
        story = PATCHED;
        paused = new WeakReference<>(null);
        pausedAt = -1;
        held = null;
        moving = false;
        logged = false;
    }
}
