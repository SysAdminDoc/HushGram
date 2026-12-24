/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.annotation.VisibleForTesting;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.List;
import java.util.function.ToIntFunction;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.download.PostFullScreen;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Long press to zoom" patch.
 *
 * <p>Every photo and video in a feed of posts on Instagram 450 gets a touch helper of Instagram's,
 * made with the post and the frame its picture sits in. The patch hands each touch on that frame to
 * {@link #touch(MotionEvent)} before Instagram reads it, and hands the frame and the post to
 * {@link #press(View, Object)} when Instagram's own long press detector fires, which it only does
 * once a finger has stayed down for the long press time. With the switch on, a long press on a
 * photo opens the same picture the frame shows over a dimmed screen, {@link #ZOOM} times as big
 * around the finger. Sliding the finger moves the zoom across the photo, and lifting it, a cancel or
 * a second finger closes it, so a pinch still goes to Instagram's own zoom.
 *
 * <p>With Keep the zoom open on as well, lifting the finger or a cancel leaves the zoom up and it
 * takes the touches until it closes: one finger drags the photo, two pinch it between {@link #LEAST}
 * and {@link #MOST} times its size in the feed, and a tap, Back or the accessibility Close action
 * closes it. Turning a switch off or Pause, Instagram going to the background, a rotation and the
 * photo being let go of close it too. A second finger while the first still holds the photo keeps
 * the zoom and drags it.
 *
 * <p>Long press a post for full screen (#505) uses the same press on any post, video included, and
 * opens {@link PostFullScreen} over the zoom's place. It needs neither of the switches above, and goes
 * first when the zoom is on too. With Hold for 2x on feed videos on as well ({@link FeedHoldSpeed}), a
 * press on a video's left or right third ({@link #SIDE}) is left to Instagram, which plays it at 2x the
 * way a reel in the Reels tab does, and only the middle third opens full screen (#912).
 *
 * <p>A yes from press means Instagram's own long press on that photo doesn't run, so the zoom takes
 * its place while the switch is on. A video, a press after the finger wandered further than a tap
 * may, a frame with no picture to show, the switch off, Pause, settings that aren't ready and
 * anything thrown all answer no and leave Instagram's long press as it was. Taps and double taps
 * never reach press, and nothing here takes a touch from Instagram's own views.
 */
public final class LongPressZoom {
    /** How much bigger the photo shows than in the feed. */
    static final float ZOOM = 2f;

    /** How small and how big a pinch makes a zoom that stays open, against the photo in the feed. */
    static final float LEAST = 1f;
    static final float MOST = 4f;

    /** The screen behind the zoomed photo: black at 90 percent. */
    static final int BACKDROP = 0xE6000000;

    /** How long the zoom takes to fade in, in milliseconds. */
    static final long FADE_MS = 120L;

    /** media_type of one photo, of a video and of a carousel. */
    static final int PHOTO = 1;
    static final int VIDEO = 2;
    static final int CAROUSEL = 8;

    /** What {@link HookStatus} counts. */
    static final String FULL_SCREEN = "posts opened full screen";
    static final String NOT_FULL_SCREEN = "long presses with nothing to open full screen";
    static final String ZOOMED = "photos zoomed";
    static final String WANDERED = "long presses after the finger moved";
    static final String NOT_A_PHOTO = "long presses on a video";
    static final String NO_PICTURE = "long presses with no picture to show";
    static final String KEPT = "zooms kept open";
    static final String LEFT_FOR_2X = "long presses on a video's side left for 2x";
    static final String SLID = "full screen carousels slid to another page";
    static final String NOT_SLID = "full screen carousel pages that didn't come into place";

    /** Each side of a video a press there is left to Hold for 2x on feed videos with full screen on (#912): a third. */
    static final float SIDE = 1f / 3f;

    /** The steps a failure is reported under. */
    static final String PRESS = "long press";
    static final String TOUCH = "touch on a photo";
    static final String DRAW = "zoomed photo";
    static final String STEER = "touch on an open zoom";
    static final String SLIDE = "full screen carousel slide";

    /** A picture this much of the frame or more is the photo. Anything smaller is an icon over it. */
    private static final float MOST_OF_THE_FRAME = 0.5f;

    /** How many views a frame is searched through before giving up on it. */
    private static final int MOST_VIEWS = 200;

    /** Whether the finger of the gesture under way went down with the switch on. Main thread only. */
    private static boolean down;

    /** Where that finger went down, on the screen. */
    private static float downX;
    private static float downY;

    /** The square of the furthest that finger has moved from where it went down. */
    private static float farthest;

    /** The zoom on screen, or null. */
    private static Zoom shown;

    /** What a long press opens full screen with. Tests swap it. */
    interface FullScreen {
        /** The pages of the carousel [post], in order, or null. */
        @Nullable List<?> pages(Object post);

        /** Answers whether the viewer opened. [pages] slides a carousel's pages beside it, or is null. */
        boolean photo(Context context, Drawable picture, @Nullable PostFullScreen.Pages pages);

        /** Answers whether the viewer opened. */
        boolean video(Context context, Object media);
    }

    private static final FullScreen VIEWER = new FullScreen() {
        @Override public List<?> pages(Object post) {
            return InstagramMedia.carouselMedia(post);
        }

        @Override public boolean photo(Context context, Drawable picture, @Nullable PostFullScreen.Pages pages) {
            return PostFullScreen.photo(context, picture, pages);
        }

        @Override public boolean video(Context context, Object media) {
            return PostFullScreen.video(context, media);
        }
    };

    @VisibleForTesting
    static FullScreen fullScreen = VIEWER;

    private LongPressZoom() {
    }

    /**
     * Injected first in Instagram's feed media touch helper, with each touch on a photo or video
     * frame. Keeps where the finger went down and how far it moved, moves an open zoom with the
     * finger, and closes it when the finger lifts, the touch is cancelled or a second finger comes
     * down. Never consumes a touch and never throws.
     */
    public static void touch(MotionEvent event) {
        try {
            // Every touch on every feed photo passes here, so the switches off with nothing open cost one check each.
            if (shown == null && !switchedOn() && !fullScreenOn()) return;
            follow(event);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.LONG_PRESS_ZOOM, TOUCH, failure);
            close();
        }
    }

    static void follow(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                close();
                down = true;
                downX = event.getRawX();
                downY = event.getRawY();
                farthest = 0f;
                break;
            case MotionEvent.ACTION_MOVE:
                Zoom zoom = shown;
                if (zoom != null) {
                    // A zoom kept open is the fingers' on the zoom now, not this one's.
                    if (!zoom.view.kept) zoom.aim(event.getRawX(), event.getRawY());
                } else if (down) {
                    float x = event.getRawX() - downX;
                    float y = event.getRawY() - downY;
                    farthest = Math.max(farthest, x * x + y * y);
                }
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                // Two fingers are a pinch, Instagram's own zoom, never a long press.
                farthest = Float.MAX_VALUE;
                close();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                down = false;
                Zoom held = shown;
                if (held != null && staysOpen()) {
                    held.view.keep();
                } else {
                    close();
                }
                break;
            default:
                break;
        }
    }

    /**
     * Injected in Instagram's feed media long press, right after it notes the time of the press,
     * with the frame the picture sits in and the post. Opens the zoom and answers 1, which skips
     * the rest of Instagram's long press, when the switch is on, the finger stayed within a tap's
     * distance of where it went down, the post is a photo or a carousel and the frame shows a
     * picture and no playing video. With Long press a post for full screen on, the same press opens
     * what the post shows full screen first, photo or video, and only goes on to the zoom when there
     * was nothing to open. Answers 0 otherwise, and Instagram's long press goes on as it would have.
     * Never throws.
     */
    public static int press(View frame, Object media) {
        return press(frame, media, LongPressZoom::mediaType);
    }

    static int press(View frame, Object media, ToIntFunction<Object> typeOf) {
        try {
            HookStatus.invoked(FamilyNames.LONG_PRESS_ZOOM);
            if (frame == null || media == null || !down) return 0;
            boolean full = fullScreenOn();
            if (!full && !switchedOn()) return 0;
            float slop = ViewConfiguration.get(frame.getContext()).getScaledTouchSlop();
            if (farthest > slop * slop) {
                HookStatus.counted(FamilyNames.LONG_PRESS_ZOOM, WANDERED);
                return 0;
            }
            int type = typeOf.applyAsInt(media);
            if (full && sideOfAVideo(frame, media, type, typeOf)) {
                // Hold for 2x on feed videos speeds a video up from its sides; full screen keeps the middle.
                HookStatus.counted(FamilyNames.LONG_PRESS_ZOOM, LEFT_FOR_2X);
                return 0;
            }
            if (full) {
                close();
                if (openFullScreen(frame, media, type, typeOf)) {
                    // The finger that opened it still belongs to the feed, which doesn't scroll under the viewer.
                    ViewParent feed = frame.getParent();
                    if (feed != null) feed.requestDisallowInterceptTouchEvent(true);
                    HookStatus.counted(FamilyNames.LONG_PRESS_ZOOM, FULL_SCREEN);
                    return 1;
                }
                HookStatus.counted(FamilyNames.LONG_PRESS_ZOOM, NOT_FULL_SCREEN);
                if (!switchedOn()) return 0;
            }
            if (type != PHOTO && type != CAROUSEL) {
                HookStatus.counted(FamilyNames.LONG_PRESS_ZOOM, NOT_A_PHOTO);
                return 0;
            }
            close();
            Zoom zoom = Zoom.open(frame, downX, downY);
            if (zoom == null) {
                HookStatus.counted(FamilyNames.LONG_PRESS_ZOOM, NO_PICTURE);
                return 0;
            }
            shown = zoom;
            // The feed doesn't scroll under a held zoom. Instagram lets go of this when the finger lifts.
            ViewParent parent = frame.getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
            HookStatus.counted(FamilyNames.LONG_PRESS_ZOOM, ZOOMED);
            Logger.printDebug(() -> "Long press zoom: zoomed a photo");
            return 1;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.LONG_PRESS_ZOOM, PRESS, failure);
            close();
            return 0;
        }
    }

    /**
     * Whether the press went down on the left or right {@link #SIDE} of [frame] while it shows a video, a
     * video post or a carousel's video page, and Hold for 2x on feed videos is on in a build with it (#912).
     * Such a press is Instagram's to play at 2x.
     */
    private static boolean sideOfAVideo(View frame, Object media, int type, ToIntFunction<Object> typeOf) {
        if (!FeedHoldSpeed.holding()) return false;
        int width = frame.getWidth();
        if (width <= 0) return false;
        int[] spot = new int[2];
        frame.getLocationOnScreen(spot);
        float across = (downX - spot[0]) / width;
        if (across > SIDE && across < 1f - SIDE) return false;
        if (type == VIDEO) return true;
        if (type != CAROUSEL) return false;
        Object page = pageShowing(frame, media);
        return page != null && page != media && typeOf.applyAsInt(page) == VIDEO;
    }

    /**
     * Opens what the post shows full screen: a video post, or a carousel's page that Instagram's pager
     * says is a video, plays from its own address; anything else shows the picture on screen under the
     * finger, so nothing is fetched. A carousel whose page can't be told only opens a picture, and never
     * with a video playing under the finger. Answers whether a viewer opened.
     */
    private static boolean openFullScreen(View frame, Object media, int type, ToIntFunction<Object> typeOf) {
        if (!onScreen(frame)) return false;
        Object page = type == CAROUSEL ? pageShowing(frame, media) : media;
        int showing = page == null ? 0 : page == media ? type : typeOf.applyAsInt(page);
        Context context = frame.getContext();
        if (showing == VIDEO) return fullScreen.video(context, page);
        if (showing != PHOTO && type != CAROUSEL) return false;
        if (Zoom.playing(frame, downX, downY)) return false;
        ImageView image = Zoom.picture(frame, downX, downY);
        ZoomView copy = image == null ? null : ZoomView.of(context, image);
        return copy != null && fullScreen.photo(context, copy.picture(),
                type == CAROUSEL ? Slide.of(frame, media, typeOf) : null);
    }

    /** The page of the carousel [media] that Instagram's pager is on, or null when there's no telling. */
    @Nullable
    private static Object pageShowing(View frame, Object media) {
        List<?> pages = fullScreen.pages(media);
        if (pages == null || pages.isEmpty()) return null;
        int index = pagerIndex(frame);
        return index >= 0 && index < pages.size() ? pages.get(index) : null;
    }

    /**
     * The page Instagram's pager is on, from the pager inside [frame] or the nearest one around it, whichever
     * way this carousel is built. -1 when none says.
     */
    private static int pagerIndex(View frame) {
        View pager = pagerIn(frame);
        return pager == null ? -1 : indexOf(pager);
    }

    /** Instagram's pager inside [frame] or the nearest one around it, which tells its page, or null. */
    @Nullable
    private static View pagerIn(View frame) {
        ArrayDeque<View> pending = new ArrayDeque<>();
        pending.add(frame);
        int seen = 0;
        while (!pending.isEmpty() && seen++ < MOST_VIEWS) {
            View next = pending.removeFirst();
            if (indexOf(next) >= 0) return next;
            Zoom.addChildren(next, pending);
        }
        ViewParent parent = frame.getParent();
        for (int depth = 0; depth < CarouselArrows.PAGER_DEPTH && parent instanceof View; depth++) {
            if (indexOf((View) parent) >= 0) return (View) parent;
            parent = parent.getParent();
        }
        return null;
    }

    /**
     * Slides a carousel open full screen to the page beside it (#1137). Instagram's own pager under the
     * viewer turns, the way Carousel arrows turns it, and once that page sits where the pager does the
     * viewer shows its picture, which the feed loaded itself, or plays it when it's a video. A build
     * without Carousel arrows, which writes the turn, slides nothing.
     */
    static final class Slide implements PostFullScreen.Pages {
        /** How often a page is looked for after the turn, in milliseconds, and how many times. */
        static final long STEP_MS = 50L;
        static final int TRIES = 20;

        private final WeakReference<View> pager;
        private final Object media;
        private final ToIntFunction<Object> typeOf;

        private Slide(View pager, Object media, ToIntFunction<Object> typeOf) {
            this.pager = new WeakReference<>(pager);
            this.media = media;
            this.typeOf = typeOf;
        }

        /** The slide for the carousel [media] in [frame], or null without a pager or the turn. */
        @Nullable
        static Slide of(View frame, Object media, ToIntFunction<Object> typeOf) {
            if (!PatchFamily.CAROUSEL_ARROWS.inBuild()) return null;
            View pager = pagerIn(frame);
            return pager == null ? null : new Slide(pager, media, typeOf);
        }

        @Override public boolean slide(int step, PostFullScreen.Shown shown) {
            try {
                View view = pager.get();
                CarouselArrows.Pager methods = view == null ? null : CarouselArrows.Pager.of(view.getClass());
                List<?> pages = methods == null ? null : fullScreen.pages(media);
                if (pages == null || !onScreen(view)) return false;
                int to = methods.index(view) + step;
                if (to < 0 || to >= pages.size()) return false;
                CarouselArrows.go(view, step);
                land(view, methods, to, pages.get(to), shown, TRIES);
                return true;
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.LONG_PRESS_ZOOM, SLIDE, failure);
                return false;
            }
        }

        /** Waits for the page [to] to come into place, then tells [shown] what it shows. */
        private void land(View view, CarouselArrows.Pager methods, int to, Object page, PostFullScreen.Shown shown, int left) {
            view.postDelayed(() -> {
                try {
                    if (methods.index(view) == to) {
                        if (typeOf.applyAsInt(page) == VIDEO) {
                            HookStatus.counted(FamilyNames.LONG_PRESS_ZOOM, SLID);
                            shown.video(page);
                            return;
                        }
                        ImageView image = inPlace(view);
                        ZoomView copy = image == null ? null : ZoomView.of(view.getContext(), image);
                        if (copy != null) {
                            HookStatus.counted(FamilyNames.LONG_PRESS_ZOOM, SLID);
                            shown.picture(copy.picture());
                            return;
                        }
                    }
                    if (left > 1) land(view, methods, to, page, shown, left - 1);
                    else HookStatus.counted(FamilyNames.LONG_PRESS_ZOOM, NOT_SLID);
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.LONG_PRESS_ZOOM, SLIDE, failure);
                }
            }, STEP_MS);
        }

        /** The picture under the middle of [pager] once its page has stopped there, or null while it's still moving. */
        @Nullable
        private static ImageView inPlace(View pager) {
            int[] at = new int[2];
            pager.getLocationOnScreen(at);
            float x = at[0] + pager.getWidth() / 2f;
            float y = at[1] + pager.getHeight() / 2f;
            ImageView image = Zoom.picture(pager, x, y);
            if (image == null || !Zoom.under(image, x, y)) return null;
            int[] spot = new int[2];
            image.getLocationOnScreen(spot);
            return Math.abs(spot[0] + image.getWidth() / 2f - x) <= 1f ? image : null;
        }
    }

    /** [view]'s page when it's Instagram's pager, otherwise -1. */
    private static int indexOf(View view) {
        CarouselArrows.Pager pager = CarouselArrows.Pager.of(view.getClass());
        if (pager == null) return -1;
        try {
            return pager.index(view);
        } catch (ReflectiveOperationException failed) {
            return -1;
        }
    }

    /**
     * The media_type of a post: 1 for a photo, 2 for a video, 8 for a carousel, and 0 when it
     * doesn't say. The patch writes the body, which reads the post's media_type. 0 as built.
     */
    public static int mediaType(Object media) {
        return 0;
    }

    /** Whether a zoom is on screen. */
    static boolean isShown() {
        return shown != null;
    }

    /** The view drawing the zoom, or null. For tests. */
    static View shownView() {
        Zoom zoom = shown;
        return zoom == null ? null : zoom.view;
    }

    /** Closes the zoom, if one is open. */
    static void close() {
        Zoom zoom = shown;
        if (zoom == null) return;
        shown = null;
        zoom.remove();
    }

    /** Closes [view]'s zoom: the one open, or one left on a window it was never seen to leave. */
    static void close(ZoomView view) {
        Zoom zoom = shown;
        if (zoom != null && zoom.view == view) {
            close();
            return;
        }
        view.letGo();
        view.leave();
    }

    /** Closes any zoom and forgets the gesture. For tests. */
    static void resetForTests() {
        close();
        down = false;
        farthest = 0f;
        fullScreen = VIEWER;
    }

    private static boolean switchedOn() {
        return Utils.settingsReady() && Settings.LONG_PRESS_TO_ZOOM.get();
    }

    private static boolean fullScreenOn() {
        return Utils.settingsReady() && Settings.LONG_PRESS_FULL_SCREEN.get();
    }

    /** Whether [frame] is on screen with a size. */
    private static boolean onScreen(View frame) {
        return frame.isAttachedToWindow() && frame.isShown() && frame.getWidth() > 0 && frame.getHeight() > 0;
    }

    /** Whether a zoom stays up after the finger lifts. */
    static boolean staysOpen() {
        return switchedOn() && Settings.LONG_PRESS_ZOOM_STAYS_OPEN.get();
    }

    /** A zoom on screen: the view drawing it, added over the window the photo is in. */
    static final class Zoom {
        final ZoomView view;

        /** Where the window sits on the screen, to turn the finger's place on the screen into the window's. */
        private final int windowX;
        private final int windowY;

        private Zoom(ZoomView view, int windowX, int windowY) {
            this.view = view;
            this.windowX = windowX;
            this.windowY = windowY;
        }

        /**
         * Opens a zoom of the picture [frame] shows, centred on the finger at ([x], [y]) on the screen,
         * or answers null when the frame isn't on screen, shows a playing video or has no picture.
         */
        static Zoom open(View frame, float x, float y) {
            if (!onScreen(frame)) return null;
            View root = frame.getRootView();
            if (!(root instanceof ViewGroup) || playing(frame, x, y)) return null;
            ImageView image = picture(frame, x, y);
            if (image == null) return null;
            ZoomView view = ZoomView.of(frame.getContext(), image);
            if (view == null) return null;
            int[] window = new int[2];
            root.getLocationOnScreen(window);
            Zoom zoom = new Zoom(view, window[0], window[1]);
            zoom.aim(x, y);
            view.frame = new WeakReference<>(frame);
            view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View attached) {
                }

                @Override public void onViewDetachedFromWindow(View detached) {
                    if (shown == zoom) shown = null;
                }
            });
            view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            view.setTranslationZ(1000f);
            ((ViewGroup) root).addView(view, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            view.setAlpha(0f);
            view.animate().alpha(1f).setDuration(FADE_MS);
            return zoom;
        }

        /** Zooms around the finger at ([x], [y]) on the screen. */
        void aim(float x, float y) {
            view.aim(x - windowX, y - windowY);
        }

        void remove() {
            view.animate().cancel();
            view.letGo();
            view.leave();
        }

        /** Whether [frame] holds a video surface under the finger at ([x], [y]) on the screen: a video playing there, not a photo. */
        private static boolean playing(View frame, float x, float y) {
            ArrayDeque<View> pending = new ArrayDeque<>();
            pending.add(frame);
            int seen = 0;
            while (!pending.isEmpty() && seen++ < MOST_VIEWS) {
                View next = pending.removeFirst();
                if ((next instanceof TextureView || next instanceof SurfaceView) && next.isShown()
                        && next.getWidth() > 0 && next.getHeight() > 0 && under(next, x, y)) {
                    return true;
                }
                addChildren(next, pending);
            }
            return false;
        }

        /**
         * The image view on screen in [frame] covering most of it: the biggest one under the finger at
         * ([x], [y]) on the screen, so a carousel gives the page being pressed and not the one beside
         * it, or failing that the biggest one. Null when there is none.
         */
        private static ImageView picture(View frame, float x, float y) {
            long least = (long) (MOST_OF_THE_FRAME * frame.getWidth() * frame.getHeight());
            ImageView best = null;
            ImageView pressed = null;
            long bestArea = 0;
            long pressedArea = 0;
            ArrayDeque<View> pending = new ArrayDeque<>();
            pending.add(frame);
            int seen = 0;
            while (!pending.isEmpty() && seen++ < MOST_VIEWS) {
                View next = pending.removeFirst();
                if (next instanceof ImageView && next.isShown()) {
                    long area = (long) next.getWidth() * next.getHeight();
                    if (area >= least && area > bestArea) {
                        best = (ImageView) next;
                        bestArea = area;
                    }
                    if (area >= least && area > pressedArea && under(next, x, y)) {
                        pressed = (ImageView) next;
                        pressedArea = area;
                    }
                }
                addChildren(next, pending);
            }
            return pressed != null ? pressed : best;
        }

        /** Whether ([x], [y]) on the screen falls inside [view]. */
        private static boolean under(View view, float x, float y) {
            int[] at = new int[2];
            view.getLocationOnScreen(at);
            return x >= at[0] && x < at[0] + view.getWidth() && y >= at[1] && y < at[1] + view.getHeight();
        }

        private static void addChildren(View view, ArrayDeque<View> pending) {
            if (!(view instanceof ViewGroup)) return;
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) pending.add(group.getChildAt(i));
        }
    }

    /**
     * Draws the dimmed screen and the photo over it, mapped from the picture to where it shows in the
     * feed and then scaled by {@link #ZOOM} around the finger. Window coordinates throughout.
     */
    static final class ZoomView extends View {
        private final Drawable picture;
        private final Bitmap bitmap;
        private final Matrix placed = new Matrix();
        private final Matrix drawn = new Matrix();
        private final int[] spot = new int[2];

        /** The frame the photo was pressed in, for TalkBack to go back to when a kept zoom closes. */
        WeakReference<View> frame;

        /** Whether the zoom stays up after the finger that opened it lifted. Main thread only. */
        boolean kept;

        /**
         * Whether the zoom is being taken off its parent now. A finger still on it gets a cancel in
         * the middle of that, before the parent lets go of it, and a close from that cancel would
         * remove it a second time and leave the first removal on a stale index. Main thread only.
         */
        private boolean leaving;

        /** How big the photo shows against the feed. */
        private float scale = ZOOM;

        /** The fingers on a kept zoom: where they were last, how far apart, and whether they did more than tap. */
        private float lastX;
        private float lastY;
        private float lastSpan;
        private float startX;
        private float startY;
        private boolean moved;

        /** What had the focus before a kept zoom took it for Back, to give it back. */
        private WeakReference<View> focusBefore;

        /** Back on Android 13 and later, for an Instagram that takes Back through callbacks. */
        private BackCallback back;

        private ZoomView(Context context, Drawable picture, Bitmap bitmap, RectF from, RectF to) {
            super(context);
            this.picture = picture;
            this.bitmap = bitmap;
            placed.setRectToRect(from, to, Matrix.ScaleToFit.FILL);
            drawn.set(placed);
        }

        /**
         * A view drawing [image]'s picture: a copy of its drawable that shares the bitmap, so nothing
         * is fetched, or failing that a snapshot of the view itself. Null when there is neither.
         */
        static ZoomView of(Context context, ImageView image) {
            int[] at = new int[2];
            image.getLocationInWindow(at);
            Resources resources = image.getResources();
            Drawable original = image.getDrawable();
            if (original != null && !original.getBounds().isEmpty()) {
                Bitmap bitmap = original instanceof BitmapDrawable ? ((BitmapDrawable) original).getBitmap() : null;
                Drawable copy = copyOf(original, bitmap, resources);
                int width = copy == null ? -1 : copy.getIntrinsicWidth();
                int height = copy == null ? -1 : copy.getIntrinsicHeight();
                if (width > 0 && height > 0) {
                    copy.setBounds(0, 0, width, height);
                    RectF shownAt = new RectF(original.getBounds());
                    image.getImageMatrix().mapRect(shownAt);
                    shownAt.offset(at[0] + image.getPaddingLeft(), at[1] + image.getPaddingTop());
                    return new ZoomView(context, copy, bitmap, new RectF(0, 0, width, height), shownAt);
                }
            }
            int width = image.getWidth();
            int height = image.getHeight();
            if (width <= 0 || height <= 0) return null;
            Bitmap snapshot = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            try {
                image.draw(new Canvas(snapshot));
            } catch (IllegalArgumentException | IllegalStateException hardware) {
                // A hardware bitmap can't be drawn into a software canvas (Canvas says so with an
                // IllegalArgumentException): there's no picture to copy.
                snapshot.recycle();
                return null;
            }
            BitmapDrawable copy = new BitmapDrawable(resources, snapshot);
            copy.setBounds(0, 0, width, height);
            return new ZoomView(context, copy, snapshot, new RectF(0, 0, width, height),
                    new RectF(at[0], at[1], at[0] + width, at[1] + height));
        }

        private static Drawable copyOf(Drawable original, Bitmap bitmap, Resources resources) {
            if (original instanceof BitmapDrawable) {
                return bitmap == null || bitmap.isRecycled() ? null : new BitmapDrawable(resources, bitmap);
            }
            Drawable.ConstantState state = original.getConstantState();
            return state == null ? null : state.newDrawable(resources).mutate();
        }

        /** Zooms around ([x], [y]) in the window. */
        void aim(float x, float y) {
            drawn.set(placed);
            drawn.postScale(ZOOM, ZOOM, x, y);
            invalidate();
        }

        /** Where a point of the picture lands in the window. For tests. */
        float[] mapped(float x, float y) {
            float[] point = {x, y};
            drawn.mapPoints(point);
            return point;
        }

        /** The picture drawn. For tests. */
        Drawable picture() {
            return picture;
        }

        /** How big the photo shows against the feed. For tests. */
        float scale() {
            return scale;
        }

        /**
         * Keeps the zoom up after the finger that opened it lifted. It takes the touches, the focus so
         * Back reaches it, and TalkBack's focus with a Close action.
         */
        void keep() {
            if (kept) return;
            kept = true;
            HookStatus.counted(FamilyNames.LONG_PRESS_ZOOM, KEPT);
            View before = getRootView().findFocus();
            focusBefore = before == null ? null : new WeakReference<>(before);
            setFocusable(true);
            setFocusableInTouchMode(true);
            requestFocus();
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setContentDescription(L10n.t("Zoomed photo"));
            if (Build.VERSION.SDK_INT >= 33) back = BackCallback.register(this);
            performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        }

        /**
         * Gives back what a kept zoom took, before it leaves the window: Back, the focus, and TalkBack's
         * focus to the photo's frame.
         */
        void letGo() {
            if (Build.VERSION.SDK_INT >= 33 && back != null) {
                back.unregister();
                back = null;
            }
            if (!kept) return;
            kept = false;
            View before = focusBefore == null ? null : focusBefore.get();
            focusBefore = null;
            if (before != null && before != this && before.isAttachedToWindow()) before.requestFocus();
            View pressed = frame == null ? null : frame.get();
            if (pressed != null && pressed.isAttachedToWindow()) {
                pressed.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
            }
        }

        /** Takes the zoom off its parent, once, whatever a cancel sent meanwhile asks. */
        void leave() {
            if (leaving) return;
            ViewParent parent = getParent();
            if (!(parent instanceof ViewGroup)) return;
            leaving = true;
            try {
                ((ViewGroup) parent).removeView(this);
            } finally {
                leaving = false;
            }
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            // The cancel a finger on it gets while it's being taken off: the close is under way.
            if (leaving) return true;
            try {
                if (!kept && down && event.getActionMasked() == MotionEvent.ACTION_DOWN && staysOpen()) {
                    // A second finger while the first still holds the photo: the zoom stays, and this one drags it.
                    keep();
                }
                if (!kept) {
                    // Only a new touch lands here, and only if the one that opened the zoom was never seen to end.
                    performClick();
                } else if (!staysOpen()) {
                    // A switch went off or HushGram paused while it was open.
                    close(this);
                } else {
                    steer(event);
                }
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.LONG_PRESS_ZOOM, STEER, failure);
                close(this);
            }
            return true;
        }

        @Override public boolean performClick() {
            super.performClick();
            if (!leaving) close(this);
            return true;
        }

        /** On a kept zoom, one finger drags the photo, two pinch it, and a tap closes it. */
        private void steer(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    moved = false;
                    startX = event.getX();
                    startY = event.getY();
                    settle(event, -1);
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    moved = true;
                    settle(event, -1);
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                    // Carry on from the fingers left, so one lifting doesn't make the photo jump.
                    settle(event, event.getActionIndex());
                    break;
                case MotionEvent.ACTION_MOVE:
                    float[] now = fingers(event, -1);
                    if (!moved) {
                        float slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
                        float x = event.getX() - startX;
                        float y = event.getY() - startY;
                        moved = x * x + y * y > slop * slop;
                    }
                    if (moved) {
                        drawn.postTranslate(now[0] - lastX, now[1] - lastY);
                        if (lastSpan > 0f && now[2] > 0f) pinch(now[2] / lastSpan, now[0], now[1]);
                        invalidate();
                    }
                    lastX = now[0];
                    lastY = now[1];
                    lastSpan = now[2];
                    break;
                case MotionEvent.ACTION_UP:
                    if (!moved) performClick();
                    break;
                default:
                    break;
            }
        }

        private void settle(MotionEvent event, int lifting) {
            float[] now = fingers(event, lifting);
            lastX = now[0];
            lastY = now[1];
            lastSpan = now[2];
        }

        /** Scales the photo [by] around ([x], [y]) in this view, kept between {@link #LEAST} and {@link #MOST}. */
        private void pinch(float by, float x, float y) {
            float next = Math.max(LEAST, Math.min(MOST, scale * by));
            if (next == scale) return;
            getLocationInWindow(spot);
            drawn.postScale(next / scale, next / scale, x + spot[0], y + spot[1]);
            scale = next;
        }

        /**
         * Where the fingers down sit, their middle in this view, and how far apart they are, 0 for one
         * finger. The finger at index [lifting] is left out.
         */
        private static float[] fingers(MotionEvent event, int lifting) {
            int count = event.getPointerCount();
            float sumX = 0f;
            float sumY = 0f;
            int fingers = 0;
            for (int i = 0; i < count; i++) {
                if (i == lifting) continue;
                sumX += event.getX(i);
                sumY += event.getY(i);
                fingers++;
            }
            if (fingers == 0) return new float[] {0f, 0f, 0f};
            float x = sumX / fingers;
            float y = sumY / fingers;
            if (fingers < 2) return new float[] {x, y, 0f};
            float spreadX = 0f;
            float spreadY = 0f;
            for (int i = 0; i < count; i++) {
                if (i == lifting) continue;
                spreadX += Math.abs(event.getX(i) - x);
                spreadY += Math.abs(event.getY(i) - y);
            }
            return new float[] {x, y, (float) Math.hypot(spreadX / fingers * 2f, spreadY / fingers * 2f)};
        }

        @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
            if (kept && keyCode == KeyEvent.KEYCODE_BACK) return true;
            return super.onKeyDown(keyCode, event);
        }

        @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
            if (kept && keyCode == KeyEvent.KEYCODE_BACK) {
                if (!event.isCanceled()) close(this);
                return true;
            }
            return super.onKeyUp(keyCode, event);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            if (!kept) return;
            info.setDismissable(true);
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS, L10n.t("Close")));
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, L10n.t("Close")));
        }

        @Override public boolean performAccessibilityAction(int action, Bundle arguments) {
            if (kept && (action == AccessibilityNodeInfo.ACTION_DISMISS || action == AccessibilityNodeInfo.ACTION_CLICK)) {
                close(this);
                return true;
            }
            return super.performAccessibilityAction(action, arguments);
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            // Instagram went to the background, and the photo may be let go of before it's back.
            if (visibility != VISIBLE) post(() -> close(this));
        }

        @Override public void onWindowFocusChanged(boolean focused) {
            super.onWindowFocusChanged(focused);
            // Back from the notification shade with a switch turned off or HushGram paused there.
            if (focused && kept && !staysOpen()) post(() -> close(this));
        }

        @Override protected void onConfigurationChanged(Configuration changed) {
            super.onConfigurationChanged(changed);
            // A rotation moves the photo out from under the zoom.
            post(() -> close(this));
        }

        @Override protected void onDetachedFromWindow() {
            if (Build.VERSION.SDK_INT >= 33 && back != null) {
                back.unregister();
                back = null;
            }
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawColor(BACKDROP);
            if (bitmap != null && bitmap.isRecycled()) {
                // Instagram let go of the photo under the zoom: nothing left to draw.
                post(LongPressZoom::close);
                return;
            }
            getLocationInWindow(spot);
            int saved = canvas.save();
            try {
                canvas.translate(-spot[0], -spot[1]);
                canvas.concat(drawn);
                picture.draw(canvas);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.LONG_PRESS_ZOOM, DRAW, failure);
                post(LongPressZoom::close);
            } finally {
                canvas.restoreToCount(saved);
            }
        }
    }

    /**
     * Back for a kept zoom when Instagram takes Back through callbacks, where the key never reaches a
     * view. Registered over Instagram's own callbacks while the zoom is up.
     */
    @RequiresApi(33)
    static final class BackCallback implements OnBackInvokedCallback {
        private final ZoomView view;
        private final OnBackInvokedDispatcher dispatcher;

        private BackCallback(ZoomView view, OnBackInvokedDispatcher dispatcher) {
            this.view = view;
            this.dispatcher = dispatcher;
        }

        /** Registers one for [view], or answers null when it isn't on a window. */
        static BackCallback register(ZoomView view) {
            OnBackInvokedDispatcher dispatcher = view.findOnBackInvokedDispatcher();
            if (dispatcher == null) return null;
            BackCallback callback = new BackCallback(view, dispatcher);
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback);
            return callback;
        }

        @Override public void onBackInvoked() {
            close(view);
        }

        void unregister() {
            dispatcher.unregisterOnBackInvokedCallback(this);
        }
    }
}
