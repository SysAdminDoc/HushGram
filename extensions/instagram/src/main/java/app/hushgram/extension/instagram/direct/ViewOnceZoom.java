/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.app.Activity;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.ImageView;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.lang.ref.WeakReference;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.ResourceIdCache;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Zoom view once photos (#1132): two fingers zoom into a view once or replayable photo you opened.
 *
 * <p>Instagram shows a view once photo in its visual message viewer at one size, and a pinch there
 * does nothing. The patch hands every touch on an Instagram screen to {@link #touch} first, in
 * IgFragmentActivity's dispatchTouchEvent. With the switch on, a second finger landing on the
 * viewer's photo starts a zoom: Instagram's views are sent a cancel for the finger they had, so the
 * viewer's hold to pause and swipe down let go, and from then on the touches are the zoom's. Two
 * fingers zoom between 1x and {@link #MOST}x around their middle, one drags the zoomed photo, and
 * lifting them leaves it zoomed. A tap, a touch shorter than {@link #TAP_MS} that didn't move, lets
 * it go back, and so does pinching it back to its size. Once it's back every touch is Instagram's
 * again, so a tap goes to the next photo or closes the viewer as before.
 *
 * <p>Only the drawing changes: the photo's view (and the video's, which shares its place) is scaled
 * and moved with View's own transform. Nothing is saved, copied, replayed or re-opened, no request
 * is made, and the message's view once state is never read or written. A new picture in the photo's
 * view, the viewer closing or the photo going out of sight puts it back at its size.
 *
 * <p>The photo is found by its resource name, {@link #PHOTO}, under the viewer's content,
 * {@link #VIEWER}; a build without either leaves every touch to Instagram. Off, paused, or before
 * the settings are read, nothing is taken. Main thread only. Never throws into Instagram.
 */
public final class ViewOnceZoom {
    /** The viewer's photo, an IgProgressImageView. */
    static final String PHOTO = "viewer_image_view";
    /** The viewer's video, a ScalingTextureView in the photo's place, zoomed with it. */
    static final String VIDEO = "viewer_texture_view";
    /** The visual message viewer's content, which the photo has to sit under. */
    static final String VIEWER = "direct_expiring_media_viewer_content";
    /** How far a pinch zooms the photo. */
    static final float MOST = 4f;
    /** A zoom this close to the photo's size counts as back at it. */
    static final float BACK = 1.02f;
    /** A touch shorter than this, in ms, that didn't move, is a tap, which lets a zoom go. */
    static final long TAP_MS = 250L;
    /** How many parents of the photo are looked at for the viewer. */
    private static final int MAX_DEPTH = 40;

    static final String HOOK = "touch on a view once photo";
    static final String COUNT_ZOOMED = "view once photos zoomed";

    private static final ResourceIdCache ids = new ResourceIdCache();

    /** The zoom on screen, or null when the photo is at its size. */
    @Nullable private static Zoom zoom;

    private ViewOnceZoom() {
    }

    /**
     * Whether [event], a touch on [activity] before any of its views sees it, belongs to a zoom: a
     * second finger starting one on the viewer's photo, or any touch while one is on screen. True
     * keeps it from Instagram.
     */
    public static boolean touch(@Nullable Activity activity, @Nullable MotionEvent event) {
        try {
            if (activity == null || event == null) return false;
            Zoom now = zoom;
            if (now != null) {
                if (!now.stale()) return now.touch(event);
                now.release();
            }
            if (event.getActionMasked() != MotionEvent.ACTION_POINTER_DOWN || event.getPointerCount() != 2 || !wanted()) {
                return false;
            }
            HookStatus.invoked(FamilyNames.VIEW_ONCE_MARK);
            View photo = photo(activity);
            if (photo == null || !holds(photo, event) || !atRest(photo)) return false;
            View video = find(activity, VIDEO);
            Zoom started = new Zoom(activity, photo, video != null && atRest(video) ? video : null, event);
            cancelInstagram(activity.getWindow(), event);
            zoom = started;
            HookStatus.counted(FamilyNames.VIEW_ONCE_MARK, COUNT_ZOOMED);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIEW_ONCE_MARK, HOOK, failure);
            Zoom left = zoom;
            if (left != null) {
                try {
                    left.release();
                } catch (Throwable ignored) {
                    zoom = null;
                }
            }
            return false;
        }
    }

    /** Whether a zoom may start now: the settings read, HushGram not paused, the switch on. */
    static boolean wanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.ZOOM_VIEW_ONCE.get();
    }

    /** The viewer's photo when it's on screen in [activity], under the viewer's content. */
    @Nullable
    static View photo(Activity activity) {
        View photo = find(activity, PHOTO);
        if (photo == null || !photo.isShown() || photo.getWidth() <= 0 || photo.getHeight() <= 0) return null;
        int viewer = id(activity, VIEWER);
        if (viewer == 0) return null;
        ViewParent at = photo.getParent();
        for (int depth = 0; depth < MAX_DEPTH && at instanceof View; depth++) {
            if (((View) at).getId() == viewer) return photo;
            at = at.getParent();
        }
        return null;
    }

    @Nullable
    private static View find(Activity activity, String name) {
        int id = id(activity, name);
        return id == 0 ? null : activity.findViewById(id);
    }

    private static int id(Activity activity, String name) {
        Resources resources = activity.getResources();
        return ids.resolve(resources, Utils.resourcePackage(activity), name, false);
    }

    /** Whether every finger of [event] is on [photo]. */
    private static boolean holds(View photo, MotionEvent event) {
        int[] at = new int[2];
        photo.getLocationInWindow(at);
        for (int i = 0; i < event.getPointerCount(); i++) {
            float x = event.getX(i), y = event.getY(i);
            if (x < at[0] || y < at[1] || x > at[0] + photo.getWidth() || y > at[1] + photo.getHeight()) return false;
        }
        return true;
    }

    /** Whether [view] is drawn as laid out, so a zoom doesn't fight one of Instagram's animations. */
    private static boolean atRest(View view) {
        return view.getScaleX() == 1f && view.getScaleY() == 1f && view.getTranslationX() == 0f
                && view.getTranslationY() == 0f;
    }

    /**
     * Sends Instagram's views a cancel for the finger they had, so the viewer's hold to pause and
     * swipe down let go of it. It goes past the activity's own dispatch, which would hand it back here.
     */
    private static void cancelInstagram(@Nullable Window window, MotionEvent event) {
        if (window == null) return;
        MotionEvent cancel = MotionEvent.obtain(event.getDownTime(), event.getEventTime(), MotionEvent.ACTION_CANCEL,
                event.getX(0), event.getY(0), 0);
        try {
            window.superDispatchTouchEvent(cancel);
        } finally {
            cancel.recycle();
        }
    }

    /** The picture [photo] shows: its own, or that of the first image view in it. */
    @Nullable
    static Drawable picture(View photo) {
        View shown = photo;
        for (int depth = 0; depth < 4 && shown instanceof ViewGroup && ((ViewGroup) shown).getChildCount() > 0; depth++) {
            ViewGroup group = (ViewGroup) shown;
            View next = null;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (group.getChildAt(i) instanceof ImageView) {
                    next = group.getChildAt(i);
                    break;
                }
            }
            shown = next != null ? next : group.getChildAt(0);
        }
        return shown instanceof ImageView ? ((ImageView) shown).getDrawable() : null;
    }

    /** Whether a zoom is on screen. */
    @VisibleForTesting
    static boolean zoomed() {
        return zoom != null;
    }

    @VisibleForTesting
    static void idsForTests(Activity activity, int photo, int video, int viewer) {
        String owner = Utils.resourcePackage(activity);
        ids.putForTests(owner, PHOTO, photo);
        ids.putForTests(owner, VIDEO, video);
        ids.putForTests(owner, VIEWER, viewer);
    }

    @VisibleForTesting
    static void resetForTests() {
        Zoom left = zoom;
        if (left != null) left.release();
        zoom = null;
        ids.clear();
    }

    /**
     * One zoom of the photo, as a map of the window: a point drawn at x when the photo is at its size
     * is drawn at scale * x + shift while zoomed. Each zoomed view gets the View transform that draws
     * it so, from where it sits in the window at its size.
     */
    static final class Zoom implements ViewTreeObserver.OnPreDrawListener {
        private final WeakReference<View> photo;
        @Nullable private final WeakReference<View> video;
        @Nullable private final WeakReference<Drawable> shown;
        private final int[] photoAt = new int[2];
        private final int[] videoAt = new int[2];
        private final float slop;
        @Nullable private ViewTreeObserver observer;

        float scale = 1f;
        float shiftX;
        float shiftY;

        /** The touch going on: when and where its first finger went down, and whether it moved or pinched. */
        private long downTime;
        private float downX;
        private float downY;
        private boolean moved;
        private boolean pinched;
        /** The fingers' middle, their spread and how many there were at the last touch. */
        private float lastX;
        private float lastY;
        private float lastSpread;
        private int lastCount;

        Zoom(Activity activity, View photo, @Nullable View video, MotionEvent event) {
            this.photo = new WeakReference<>(photo);
            this.video = video == null ? null : new WeakReference<>(video);
            Drawable picture = picture(photo);
            this.shown = picture == null ? null : new WeakReference<>(picture);
            photo.getLocationInWindow(photoAt);
            if (video != null) video.getLocationInWindow(videoAt);
            slop = ViewConfiguration.get(activity).getScaledTouchSlop();
            downTime = event.getDownTime();
            downX = event.getX(0);
            downY = event.getY(0);
            pinched = true;
            measure(event, -1);
            ViewTreeObserver tree = photo.getViewTreeObserver();
            if (tree.isAlive()) {
                tree.addOnPreDrawListener(this);
                observer = tree;
            }
        }

        /** Whether the photo went away or shows another picture, so the zoom has to go. */
        boolean stale() {
            View view = photo.get();
            if (view == null || !view.isAttachedToWindow() || !view.isShown()) return true;
            Drawable was = shown == null ? null : shown.get();
            return picture(view) != was;
        }

        /** Takes [event], one of the zoom's touches. Always true: the zoom's touches are its own. */
        boolean touch(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downTime = event.getDownTime();
                    downX = event.getX();
                    downY = event.getY();
                    moved = false;
                    pinched = false;
                    measure(event, -1);
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    pinched = true;
                    measure(event, -1);
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                    measure(event, event.getActionIndex());
                    break;
                case MotionEvent.ACTION_MOVE:
                    move(event);
                    break;
                case MotionEvent.ACTION_UP:
                    boolean tap = !moved && !pinched && event.getEventTime() - downTime < TAP_MS;
                    if (tap || scale < BACK) release();
                    break;
                case MotionEvent.ACTION_CANCEL:
                    if (scale < BACK) release();
                    break;
                default:
                    break;
            }
            return true;
        }

        /** Zooms by how the fingers spread and moves by how their middle moved since the last touch. */
        private void move(MotionEvent event) {
            float wasX = lastX, wasY = lastY, wasSpread = lastSpread;
            int wasCount = lastCount;
            measure(event, -1);
            if (Math.hypot(event.getX(0) - downX, event.getY(0) - downY) > slop) moved = true;
            if (lastCount != wasCount) return;
            float factor = lastCount > 1 && wasSpread > 0f ? lastSpread / wasSpread : 1f;
            float next = Math.max(1f, Math.min(MOST, scale * factor));
            float by = next / scale;
            shiftX = by * (shiftX - wasX) + lastX;
            shiftY = by * (shiftY - wasY) + lastY;
            scale = next;
            View view = photo.get();
            if (view == null) return;
            // The zoomed photo keeps covering the place it had at its size.
            shiftX = clamp(shiftX, (1f - scale) * (photoAt[0] + view.getWidth()), (1f - scale) * photoAt[0]);
            shiftY = clamp(shiftY, (1f - scale) * (photoAt[1] + view.getHeight()), (1f - scale) * photoAt[1]);
            draw(view, photoAt);
            View other = video == null ? null : video.get();
            if (other != null) draw(other, videoAt);
        }

        /** The middle and spread of [event]'s fingers, leaving out the one at [skip] as it lifts. */
        private void measure(MotionEvent event, int skip) {
            int count = 0;
            float sumX = 0f, sumY = 0f;
            for (int i = 0; i < event.getPointerCount(); i++) {
                if (i == skip) continue;
                sumX += event.getX(i);
                sumY += event.getY(i);
                count++;
            }
            if (count == 0) return;
            float x = sumX / count, y = sumY / count, spread = 0f;
            for (int i = 0; i < event.getPointerCount(); i++) {
                if (i == skip) continue;
                spread += (float) Math.hypot(event.getX(i) - x, event.getY(i) - y);
            }
            lastX = x;
            lastY = y;
            lastSpread = spread / count;
            lastCount = count;
        }

        /** Draws [view], at [at] in the window at its size, through the zoom, about its own pivot. */
        private void draw(View view, int[] at) {
            view.setScaleX(scale);
            view.setScaleY(scale);
            view.setTranslationX(shiftX + (scale - 1f) * (at[0] + view.getPivotX()));
            view.setTranslationY(shiftY + (scale - 1f) * (at[1] + view.getPivotY()));
        }

        /** Puts the photo back at its size and ends the zoom. */
        void release() {
            if (zoom == this) zoom = null;
            ViewTreeObserver tree = observer;
            observer = null;
            if (tree != null && tree.isAlive()) tree.removeOnPreDrawListener(this);
            reset(photo.get());
            reset(video == null ? null : video.get());
        }

        private static void reset(@Nullable View view) {
            if (view == null) return;
            view.setScaleX(1f);
            view.setScaleY(1f);
            view.setTranslationX(0f);
            view.setTranslationY(0f);
        }

        /** Lets the zoom go before a frame shows another picture in the photo's place, or none. */
        @Override
        public boolean onPreDraw() {
            try {
                if (stale()) release();
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.VIEW_ONCE_MARK, HOOK, failure);
            }
            return true;
        }

        private static float clamp(float value, float low, float high) {
            return Math.max(Math.min(low, high), Math.min(Math.max(low, high), value));
        }
    }
}
