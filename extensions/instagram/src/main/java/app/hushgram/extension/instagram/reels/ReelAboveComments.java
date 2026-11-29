/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.app.Activity;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;

import app.hushgram.extension.instagram.media.PausedIcon;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Control the reel above comments (#665): with a reel's comments open, a tap on the reel shown above
 * them pauses or plays it, and a hold plays it at 2x until it's let go of. The comments stay open.
 *
 * <p>Instagram 454 shrinks the reel into the space above an open comments sheet and keeps it playing,
 * and its watch-and-comment manager answers each tap the sheet's own gesture detector sees outside the
 * sheet in onBottomSheetSingleTapConfirmed. Instagram keeps a tap only on the audio button there, and
 * any other tap closes the sheet, the reel included. The patch hands this class that answer
 * ({@link #tapped}): a tap on the reel, above the sheet's content, pauses or plays the reel through the
 * Reels player controller's own pause and resume, the calls Instagram's tap on a full-screen reel makes,
 * and is answered as kept, so the sheet stays.
 *
 * <p>A hold is read from every touch IgFragmentActivity hands on ({@link #touch}). A finger that comes
 * down on the reel with the sheet open and stays there for Android's long-press time sets the reel to
 * 2x through the controller's setPlaybackSpeed, playing it first if it was paused. Letting go, or
 * Android cancelling the touch, puts back the speed it had and pauses it again if the hold played it.
 * Moving the finger before then, or a second finger, leaves the reel alone, so a drag of the sheet
 * still drags it. The lift that ends a hold is the tap Instagram's detector then confirms, and it's
 * answered as kept without pausing.
 *
 * <p>The manager whose sheet moved last ({@link #sheetMoved}) is the one a hold looks at. Dragging the
 * sheet down and Back still close it, since neither is a tap. Nothing changes while the switch is off,
 * HushGram is paused, the settings aren't ready, the patch couldn't fill its stubs, or anything here
 * fails: the tap closes the sheet as Instagram has it.
 *
 * <p>Put the sound button on the reel (#928), a switch of its own: Instagram puts its sound button at
 * the right edge of the screen, right on top of the sheet, each time it lays the reel out above it.
 * The patch hands this class each layout once Instagram is done with it ({@link #placeSoundButton}),
 * and the button goes on the reel's bottom right corner, where a feed video has it. Instagram's own
 * tap callback finds the button where it is, so a tap on it still turns the sound on or off, and a
 * finger held on it doesn't play the reel at 2x.
 */
public final class ReelAboveComments {
    static final float HOLD_SPEED = 2f;

    /** Counted under the patch's name for each tap that paused or played the reel. */
    static final String TAPPED = "reel above the comments paused or played";

    /** Counted under the patch's name for each hold that played the reel at 2x. */
    static final String HELD = "reel above the comments held at 2x";

    private static final String FAMILY = FamilyNames.REEL_ABOVE_COMMENTS;

    /** No touch: a down time no event has. */
    private static final long NONE = Long.MIN_VALUE;

    /** How far the sound button's round background sits in from the reel's right and bottom edges, in dp. */
    static final int SOUND_INSET_DP = 8;

    /** What this class reads from Instagram's sheet and does to its player. {@link #PATCHED} is the patch's; tests stand in. */
    interface Sheet {
        /** Whether the manager's comments sheet is open and not on its way out. */
        boolean open(Object manager);

        /** Where the reel shows above the sheet's content, on the screen, or null when none of it does. */
        @Nullable
        Rect reel(Object manager);

        /** The Reels player controller the manager plays its reel through. */
        @Nullable
        Object controller(Object manager);

        /** 1 while the reel plays, 0 while it's paused, -1 when there's no reel to play. */
        int playing(Object controller);

        void pause(Object controller);

        void resume(Object controller);

        void speed(Object controller, float speed);

        /** The view the paused icon is drawn over the reel in, the reel's window's root, or null. */
        @Nullable
        View host(Object manager);

        /** The manager's reel view, scaled for the sheet, or null. */
        @Nullable
        View media(Object manager);

        /** The sound button Instagram puts over the manager's sheet, or null. */
        @Nullable
        View sound(Object manager);
    }

    static final Sheet PATCHED = new Sheet() {
        @Nullable
        @Override
        public View host(Object manager) {
            View media = mediaView(manager);
            return media == null ? null : media.getRootView();
        }

        @Nullable
        @Override
        public View media(Object manager) {
            return mediaView(manager);
        }

        @Nullable
        @Override
        public View sound(Object manager) {
            return soundButton(manager);
        }

        @Override
        public boolean open(Object manager) {
            return sheetOpen(manager) != 0;
        }

        @Nullable
        @Override
        public Rect reel(Object manager) {
            return reelOnScreen(mediaView(manager));
        }

        @Nullable
        @Override
        public Object controller(Object manager) {
            return controllerOf(manager);
        }

        @Override
        public int playing(Object controller) {
            return playingNow(controller);
        }

        @Override
        public void pause(Object controller) {
            pausePlayer(controller);
        }

        @Override
        public void resume(Object controller) {
            resumePlayer(controller);
        }

        @Override
        public void speed(Object controller, float speed) {
            setPlayerSpeed(controller, speed);
        }
    };

    static volatile Sheet access = PATCHED;

    /** The manager whose sheet moved last, weakly. */
    @Nullable
    private static volatile WeakReference<Object> lastSheet;

    /** A finger down on the reel, waiting for the long-press time. Main thread only. */
    @Nullable
    private static Hold pending;

    /** The hold playing the reel at 2x now. Main thread only. */
    @Nullable
    private static Held held;

    /** The down time of the touch that became a hold, and of the last tap that paused or played. */
    private static volatile long holdDown = NONE;
    private static volatile long tapDown = NONE;

    @Nullable
    private static Handler handler;

    /** The sound button this class last put on a reel, weakly: it goes back from there, and a hold skips it. */
    @Nullable
    private static volatile WeakReference<View> movedButton;

    private ReelAboveComments() {
    }

    // ------------------------------------------------------------------ what the patch fills in

    /** Filled in by the patch: the manager's scaled reel view, or null. */
    @Nullable
    public static View mediaView(Object manager) {
        return null;
    }

    /** Filled in by the patch: non-zero while the manager's sheet is open and not being dismissed. */
    public static int sheetOpen(Object manager) {
        return 0;
    }

    /** Filled in by the patch: the manager's Reels player controller. */
    @Nullable
    public static Object controllerOf(Object manager) {
        return null;
    }

    /** Filled in by the patch: the controller's isVideoPlaying on its current player, -1 with none. */
    public static int playingNow(Object controller) {
        return -1;
    }

    /** Filled in by the patch: the controller's pauseCurrentPlayer, as a tap on a reel calls it. */
    public static void pausePlayer(Object controller) {
    }

    /** Filled in by the patch: the controller's resumeCurrentPlayer, as a tap on a reel calls it. */
    public static void resumePlayer(Object controller) {
    }

    /** Filled in by the patch: the controller's setPlaybackSpeed. */
    public static void setPlayerSpeed(Object controller, float speed) {
    }

    /** Filled in by the patch: the sound button Instagram puts above the manager's sheet, or null. */
    @Nullable
    public static View soundButton(Object manager) {
        return null;
    }

    // ------------------------------------------------------------------ hooks

    /** The hook, first thing in the manager's onBottomSheetHeightChanged. */
    public static void sheetMoved(@Nullable Object manager) {
        try {
            HookStatus.invoked(FAMILY);
            if (manager == null) return;
            WeakReference<Object> last = lastSheet;
            if (last == null || last.get() != manager) lastSheet = new WeakReference<>(manager);
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "sheet", failure);
        }
    }

    /**
     * The hook, on each answer of the manager's onBottomSheetSingleTapConfirmed: [handled] (non-zero
     * for kept) as Instagram has it, or true when the tap was on the reel above the sheet and paused or
     * played it, or was the lift of a hold. Never throws.
     */
    public static boolean tapped(int handled, @Nullable Object manager, @Nullable MotionEvent event) {
        boolean kept = handled != 0;
        try {
            HookStatus.invoked(FAMILY);
            if (kept || manager == null || event == null) return kept;
            long down = event.getDownTime();
            if (down == holdDown || down == tapDown) return true;
            if (!on()) return false;
            Sheet sheet = access;
            if (!sheet.open(manager)) return false;
            Rect reel = sheet.reel(manager);
            if (reel == null || !reel.contains((int) event.getRawX(), (int) event.getRawY())) return false;
            Object controller = sheet.controller(manager);
            if (controller == null) return false;
            int playing = sheet.playing(controller);
            if (playing < 0) return false;
            if (playing > 0) {
                sheet.pause(controller);
                showPaused(sheet, manager, controller);
            } else {
                sheet.resume(controller);
                PausedIcon.hide();
            }
            tapDown = down;
            HookStatus.bound(FAMILY, "tap");
            HookStatus.counted(FAMILY, TAPPED);
            Logger.printDebug(() -> "Reel above comments: " + (playing > 0 ? "paused" : "played") + " the reel, the comments stay open");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "tap", failure);
            return kept;
        }
    }

    /** The hook, in IgFragmentActivity.dispatchTouchEvent: every touch, for a hold on the reel. Never throws. */
    public static void touch(@Nullable Activity activity, @Nullable MotionEvent event) {
        try {
            if (event == null) return;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    cancelPending();
                    endHold();
                    down(activity, event);
                    break;
                case MotionEvent.ACTION_MOVE:
                    Hold waiting = pending;
                    if (waiting != null && waiting.movedOff(event)) cancelPending();
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    cancelPending();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    cancelPending();
                    endHold();
                    break;
                default:
                    break;
            }
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "touch", failure);
        }
    }

    /**
     * The hook, last thing in the manager's layout of the reel above its sheet, after Instagram has
     * scaled the reel for this height of the sheet and put its sound button at the sheet's top edge.
     * With the switch on, the button goes on the reel's bottom right corner; with it off, a button
     * this class moved goes back. Never throws.
     */
    public static void placeSoundButton(@Nullable Object manager) {
        try {
            if (manager == null) return;
            HookStatus.invoked(FAMILY);
            Sheet sheet = access;
            View button = sheet.sound(manager);
            if (button == null) return;
            if (soundOnReel() && place(sheet.media(manager), button)) {
                HookStatus.bound(FAMILY, "sound button");
            } else {
                putBack(button);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "sound button", failure);
        }
    }

    // ------------------------------------------------------------------ the sound button

    /**
     * Puts [button] so its round background sits {@link #SOUND_INSET_DP} in from the bottom right
     * corner of what shows of [media], the reel, and hides any of it that would stand above the reel's
     * top. Answers false, leaving the button alone, when there's no reel to put it on.
     */
    static boolean place(@Nullable View media, View button) {
        if (media == null || media.getWidth() <= 0 || media.getHeight() <= 0) return false;
        ViewParent parent = button.getParent();
        if (!(parent instanceof View)) return false;
        RectF reel = new RectF(shown(media));
        toWindow(media, reel);
        RectF origin = new RectF();
        toWindow((View) parent, origin);
        Rect circle = circleIn(button);
        float inset = SOUND_INSET_DP * button.getResources().getDisplayMetrics().density;
        float x = reel.right - inset - circle.right - origin.left;
        float y = reel.bottom - inset - circle.bottom - origin.top;
        button.setX(x);
        button.setY(y);
        int width = button.getWidth();
        int height = button.getHeight();
        int above = (int) Math.ceil(reel.top - origin.top - y);
        button.setClipBounds(above > 0 ? new Rect(0, Math.min(above, height), width, height) : null);
        WeakReference<View> moved = movedButton;
        if (moved == null || moved.get() != button) movedButton = new WeakReference<>(button);
        return true;
    }

    /** Puts a button this class moved back where Instagram has it. Instagram sets its height and clip on each layout itself. */
    private static void putBack(View button) {
        WeakReference<View> moved = movedButton;
        if (moved == null || moved.get() != button) return;
        movedButton = null;
        button.setTranslationX(0f);
    }

    /**
     * What shows of [media], in its own coordinates: the rectangle its outline clips it to, which
     * for a landscape reel is the band its video fills, or all of it when it doesn't clip.
     */
    static Rect shown(View media) {
        Rect all = new Rect(0, 0, media.getWidth(), media.getHeight());
        ViewOutlineProvider provider = media.getOutlineProvider();
        if (provider == null || !media.getClipToOutline()) return all;
        Outline outline = new Outline();
        provider.getOutline(media, outline);
        Rect clip = new Rect();
        return outline.getRect(clip) && clip.intersect(all) ? clip : all;
    }

    /** Where [button]'s round background sits in it: its one child, or all of it. */
    static Rect circleIn(View button) {
        if (button instanceof ViewGroup && ((ViewGroup) button).getChildCount() > 0) {
            View circle = ((ViewGroup) button).getChildAt(0);
            if (circle.getWidth() > 0 && circle.getHeight() > 0) {
                return new Rect(circle.getLeft(), circle.getTop(), circle.getRight(), circle.getBottom());
            }
        }
        return new Rect(0, 0, button.getWidth(), button.getHeight());
    }

    /** Maps [rect], in [view]'s own coordinates, into its window's, through each scale and move on the way up. */
    static void toWindow(View view, RectF rect) {
        View at = view;
        while (true) {
            Matrix matrix = at.getMatrix();
            if (!matrix.isIdentity()) matrix.mapRect(rect);
            rect.offset(at.getLeft(), at.getTop());
            ViewParent parent = at.getParent();
            if (!(parent instanceof View)) return;
            at = (View) parent;
            rect.offset(-at.getScrollX(), -at.getScrollY());
        }
    }

    /** Whether a touch at [x], [y] on the screen lands on the sound button this class put on a reel. */
    static boolean onSoundButton(float x, float y) {
        WeakReference<View> moved = movedButton;
        View button = moved == null ? null : moved.get();
        if (button == null || !button.isShown()) return false;
        Rect at = new Rect();
        if (!button.getGlobalVisibleRect(at)) return false;
        int[] window = new int[2];
        button.getRootView().getLocationOnScreen(window);
        at.offset(window[0], window[1]);
        return at.contains((int) x, (int) y);
    }

    // ------------------------------------------------------------------ the hold

    /** A finger down: waits for the long-press time when it's on the reel of an open sheet. */
    private static void down(@Nullable Activity activity, MotionEvent event) {
        WeakReference<Object> last = lastSheet;
        Object manager = last == null ? null : last.get();
        // No comments sheet has moved since Instagram started: nothing to read.
        if (manager == null) return;
        HookStatus.invoked(FAMILY);
        if (!on()) return;
        Sheet sheet = access;
        if (!sheet.open(manager)) return;
        Rect reel = sheet.reel(manager);
        float x = event.getRawX();
        float y = event.getRawY();
        if (reel == null || !reel.contains((int) x, (int) y)) return;
        // A finger on the sound button put on the reel is Instagram's to answer.
        if (onSoundButton(x, y)) return;
        Object controller = sheet.controller(manager);
        if (controller == null) return;
        int slop = activity == null ? 0 : ViewConfiguration.get(activity).getScaledTouchSlop();
        Hold hold = new Hold(manager, controller, event.getDownTime(), x, y, slop);
        pending = hold;
        if (handler == null) handler = new Handler(Looper.getMainLooper());
        handler.postDelayed(hold, ViewConfiguration.getLongPressTimeout());
    }

    private static void cancelPending() {
        Hold waiting = pending;
        pending = null;
        if (waiting != null && handler != null) handler.removeCallbacks(waiting);
    }

    /** Puts back the speed the reel had before the hold, and pauses it again if the hold played it. */
    private static void endHold() {
        Held ending = held;
        held = null;
        if (ending == null) return;
        Sheet sheet = access;
        sheet.speed(ending.controller, ending.speedBefore);
        if (ending.played) {
            sheet.pause(ending.controller);
            Object manager = ending.manager.get();
            if (manager != null) showPaused(sheet, manager, ending.controller);
        }
        Logger.printDebug(() -> "Reel above comments: the hold ended, back to " + ending.speedBefore + "x");
    }

    /**
     * Shows Instagram's paused icon in the middle of the reel above the [manager]'s sheet (#926), in its window's
     * overlay, following the reel as the sheet moves, until the reel plays again or the sheet closes.
     */
    private static void showPaused(Sheet sheet, Object manager, Object controller) {
        View host = sheet.host(manager);
        if (host == null) return;
        PausedIcon.show(host, new PausedIcon.Spot() {
            @Nullable
            @Override
            public Rect where() {
                if (!sheet.open(manager)) return null;
                Rect reel = sheet.reel(manager);
                if (reel == null) return null;
                int[] at = new int[2];
                host.getLocationOnScreen(at);
                reel.offset(-at[0], -at[1]);
                return reel;
            }

            @Override
            public boolean playing() {
                return sheet.playing(controller) != 0;
            }
        });
    }

    /** A finger down on the reel, played at 2x if it stays there for the long-press time. */
    private static final class Hold implements Runnable {
        final WeakReference<Object> manager;
        final Object controller;
        final long downTime;
        final float x;
        final float y;
        final int slop;

        Hold(Object manager, Object controller, long downTime, float x, float y, int slop) {
            this.manager = new WeakReference<>(manager);
            this.controller = controller;
            this.downTime = downTime;
            this.x = x;
            this.y = y;
            this.slop = slop;
        }

        boolean movedOff(MotionEvent event) {
            float dx = event.getRawX() - x;
            float dy = event.getRawY() - y;
            return dx * dx + dy * dy > (float) slop * slop;
        }

        @Override
        public void run() {
            try {
                if (pending != this) return;
                pending = null;
                Object sheetManager = manager.get();
                Sheet sheet = access;
                if (sheetManager == null || !on() || !sheet.open(sheetManager)) return;
                int playing = sheet.playing(controller);
                if (playing < 0) return;
                float before = ReelSpeed.playing();
                boolean played = playing == 0;
                if (played) {
                    sheet.resume(controller);
                    PausedIcon.hide();
                }
                held = new Held(sheetManager, controller, before, played);
                holdDown = downTime;
                sheet.speed(controller, HOLD_SPEED);
                HookStatus.bound(FAMILY, "hold");
                HookStatus.counted(FAMILY, HELD);
                Logger.printDebug(() -> "Reel above comments: held, playing at " + HOLD_SPEED + "x from " + before + "x");
            } catch (Throwable failure) {
                HookStatus.threw(FAMILY, "hold", failure);
            }
        }
    }

    /** A hold playing the reel at 2x: the speed to put back, and whether the hold played a paused reel. */
    private static final class Held {
        final WeakReference<Object> manager;
        final Object controller;
        final float speedBefore;
        final boolean played;

        Held(Object manager, Object controller, float speedBefore, boolean played) {
            this.manager = new WeakReference<>(manager);
            this.controller = controller;
            this.speedBefore = speedBefore;
            this.played = played;
        }
    }

    // ------------------------------------------------------------------ the rule

    private static boolean on() {
        return Utils.settingsReady() && Settings.REEL_ABOVE_COMMENTS.get();
    }

    private static boolean soundOnReel() {
        return Utils.settingsReady() && Settings.SOUND_BUTTON_ON_REEL.get();
    }

    /**
     * Where [media], the reel view, shows on the screen above the content of the sheet open over it,
     * or null when it isn't shown, the sheet's content isn't found, or nothing of the reel is above it.
     */
    @Nullable
    static Rect reelOnScreen(@Nullable View media) {
        if (media == null || !media.isShown()) return null;
        Rect reel = new Rect();
        if (!media.getGlobalVisibleRect(reel)) return null;
        View root = media.getRootView();
        int contentId = FullScreenBars.id(media.getContext(), SheetsOnScreen.CONTENT);
        View content = contentId == 0 || root == null ? null : root.findViewById(contentId);
        if (content == null || !content.isShown()) return null;
        Rect sheet = new Rect();
        if (!content.getGlobalVisibleRect(sheet)) return null;
        Rect above = above(reel, sheet.top);
        if (above == null) return null;
        // The visible rects are in the window; a touch's raw position is on the screen.
        int[] window = new int[2];
        root.getLocationOnScreen(window);
        above.offset(window[0], window[1]);
        return above;
    }

    /** The part of [reel] above [sheetTop], or null when none of it is. */
    @Nullable
    static Rect above(Rect reel, int sheetTop) {
        Rect above = new Rect(reel);
        if (above.bottom > sheetTop) above.bottom = sheetTop;
        return above.isEmpty() ? null : above;
    }

    /** Forgets every sheet, touch and hold, and puts the patch's sheet back. For tests. */
    static void forget() {
        Hold waiting = pending;
        pending = null;
        if (waiting != null && handler != null) handler.removeCallbacks(waiting);
        held = null;
        lastSheet = null;
        movedButton = null;
        PausedIcon.hide();
        holdDown = NONE;
        tapDown = NONE;
        access = PATCHED;
    }
}
