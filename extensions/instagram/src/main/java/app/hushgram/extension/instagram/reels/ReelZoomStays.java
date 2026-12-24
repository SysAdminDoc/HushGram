/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.ResourceIdCache;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Keep the zoom (#1233): a reel zoomed with two fingers stays zoomed when they lift.
 *
 * <p>Instagram zooms a reel in an overlay over the window: while it zooms, every touch on the reel
 * goes to the overlay's touch handler, which scales with two fingers and moves the picture with
 * any. When the last finger lifts, or the touch is taken away, it springs the reel back. The patch
 * has that handler ask {@link #keep} first, with the touch and the overlay, and a yes leaves the
 * overlay zooming: the next touches still go to it, so one finger looks around the zoomed reel and
 * two zoom again. The handler moves the picture by how far the fingers' middle went since the last
 * touch, so it also asks {@link #landed} as each touch comes in, and on a kept zoom takes the middle
 * from where the finger landed. A tap, a touch shorter than {@link #TAP_MS}, lets the zoom spring
 * back, and so does a swipe the Reels pager takes, which Android ends with a cancel.
 *
 * <p>Only a reel's zoom stays, which keeps feed and everywhere else out: the overlay holds the views
 * it zooms, and one sits under the Reels pager ({@link #PAGER}) only for a reel. Off, paused, or
 * before the settings are read, every lift springs back as Instagram has it. Main thread only.
 * Never throws into Instagram.
 */
public final class ReelZoomStays {
    /** The Reels viewer's pager: a zoomed view under it is a reel's. */
    static final String PAGER = "clips_viewer_view_pager";
    /** A touch shorter than this, in ms, is a tap, which lets a kept zoom go. */
    static final long TAP_MS = 250L;
    /** How many parents of a zoomed view are looked at for the pager. */
    private static final int MAX_DEPTH = 40;
    static final String HOOK = "keep the reel zoom";
    static final String COUNT_KEPT = "reel zooms kept after a lift";

    private static final ResourceIdCache ids = new ResourceIdCache();
    /** The overlays a lift kept zooming. A tap on one of them lets it go. */
    private static final Map<Object, Boolean> kept = new WeakHashMap<>();
    /** Each overlay class's view fields. */
    private static final Map<Class<?>, List<Field>> views = new WeakHashMap<>();

    private ReelZoomStays() {
    }

    /**
     * Whether the zoom overlay [overlay] stays zoomed as [event], a lift or a cancel, ends a touch:
     * yes for the lift ending a zoom, or a drag on a kept one, on a reel with the switch on.
     */
    public static boolean keep(@Nullable MotionEvent event, @Nullable Object overlay) {
        try {
            if (event == null || overlay == null) return false;
            HookStatus.invoked(FamilyNames.REEL_ZOOM);
            boolean was = kept.remove(overlay) != null;
            if (event.getActionMasked() != MotionEvent.ACTION_UP || !wanted()) return false;
            boolean tap = event.getEventTime() - event.getDownTime() < TAP_MS;
            if ((was && tap) || !onReel(overlay)) return false;
            kept.put(overlay, Boolean.TRUE);
            HookStatus.counted(FamilyNames.REEL_ZOOM, COUNT_KEPT);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_ZOOM, HOOK, failure);
            return false;
        }
    }

    /**
     * Whether [event] is a finger landing on [overlay] while a lift keeps it zoomed, so the overlay
     * takes the fingers' middle from it before the next move.
     */
    public static boolean landed(@Nullable MotionEvent event, @Nullable Object overlay) {
        try {
            if (event == null || overlay == null || event.getActionMasked() != MotionEvent.ACTION_DOWN) return false;
            return kept.containsKey(overlay) && wanted();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_ZOOM, HOOK, failure);
            return false;
        }
    }

    /** Whether a zoom stays now: the settings read, HushGram not paused, the switch on. */
    static boolean wanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.REEL_ZOOM_STAYS.get();
    }

    /** Whether one of the views [overlay] holds sits under the Reels pager. */
    static boolean onReel(Object overlay) {
        for (Field field : viewFields(overlay.getClass())) {
            Object value;
            try {
                value = field.get(overlay);
            } catch (IllegalAccessException e) {
                continue;
            }
            if (value instanceof View && underPager((View) value)) return true;
        }
        return false;
    }

    private static boolean underPager(View view) {
        int pager = ids.resolve(view.getResources(), Utils.resourcePackage(view.getContext()), PAGER, false);
        if (pager == 0) return false;
        Object at = view;
        for (int depth = 0; depth < MAX_DEPTH && at instanceof View; depth++) {
            if (((View) at).getId() == pager) return true;
            at = ((View) at).getParent();
        }
        return false;
    }

    private static List<Field> viewFields(Class<?> kind) {
        synchronized (views) {
            List<Field> known = views.get(kind);
            if (known != null) return known;
            List<Field> found = new ArrayList<>();
            for (Class<?> each = kind; each != null && each != Object.class; each = each.getSuperclass()) {
                for (Field field : each.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || !View.class.isAssignableFrom(field.getType())) continue;
                    field.setAccessible(true);
                    found.add(field);
                }
            }
            views.put(kind, found);
            return found;
        }
    }

    /** Gives the pager an id of its own, since a test app has none of Instagram's. */
    static void idForTests(Context context, int id) {
        ids.putForTests(Utils.resourcePackage(context), PAGER, id);
    }

    static void resetForTests() {
        ids.clear();
        kept.clear();
        synchronized (views) {
            views.clear();
        }
    }
}
