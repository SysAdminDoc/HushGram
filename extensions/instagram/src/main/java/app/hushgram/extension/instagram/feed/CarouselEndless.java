/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for Endless carousel (#1009): a swipe past a carousel post's last page slides back to its
 * first, and one back from the first slides on to the last.
 *
 * <p>Instagram's carousel pager hands each touch to this first, from its onInterceptTouchEvent while
 * a page's own view (a photo keeping the finger for its double tap like) holds the gesture, and from
 * its onTouchEvent once the pager has it; either way this sees the whole gesture and changes none of
 * it. At an end page the pager only springs back, so when one finger went down on a carousel's
 * first or last page, travelled sideways at least {@link #SHARE} of the pager's width, more across
 * than down, and lifted with the pager still on that page, the swipe asked for the page past the
 * end. Once Instagram has handled the lift and the pager's offset is back inside its pages, the pager
 * is set to go round, the carousel mode Instagram itself gives some carousels, and takes one step on
 * (or back) through its own animated page change, the call Carousel arrows' taps make
 * ({@link CarouselArrows#slide}). That's one page's slide in the swipe's direction onto the other end,
 * as between any two pages; sliding to the far end ran through every page between, with a blank frame
 * on the way (#1009). The dots, the page number, the arrows and a video's playback follow it as they
 * do after any swipe, and from then on the pager goes round by itself, until Instagram binds the post
 * again with its own choice. A pager without that mode slides to the far end as before, and the
 * report names the missing member. A swipe past the end can leave the offset past that end page,
 * and while it is, each frame of the pager's settle puts its target back on the end page, so a turn
 * started then is lost: the phone stayed on the last page ({@link #inside}). A
 * right-to-left carousel runs the other way. Nothing is added to the carousel's pages. At an end page
 * Instagram's pager can let a drag past the end go to the views above it, the main tabs' pager
 * among them, so once such a drag is further than the touch slop and more across than down, it asks
 * them to leave this gesture to the carousel ({@link #claim}).
 *
 * <p>Only a pager holding a post's photo or video page frame is a carousel here
 * ({@link CarouselArrows#holdsPage}), so the story viewer and other pagers are left alone, as are a
 * one-page post, a pinch, a tap and a scroll of the feed. Read at each lift, so the switch takes at
 * once. Off, or with HushGram paused, nothing here does anything. Never throws.
 */
public final class CarouselEndless {
    /** What the diagnostic report counts. */
    static final String COUNT = "carousels wrapped around";
    /** What the diagnostic report counts when a pager never came back inside its pages to be wrapped. */
    static final String COUNT_GAVE_UP = "carousel wraps given up";

    /** How much of the pager's width a swipe travels to ask for the page past the end. */
    static final float SHARE = 0.12f;
    /** How often, in milliseconds, a wrap looks again for the pager back inside its pages, and how many looks it takes, about a second. */
    static final long FRAME = 16;
    static final int LOOKS = 64;

    private static final String HOOK = "endless carousel";
    /** The pager's offset getters {@link #inside} reads, in page units. */
    private static final String[] OFFSETS = {"getCurrentOffset", "getMinimumOffset", "getMaximumOffset"};

    /** The gesture on a carousel's end page being followed, or null. Main thread only. */
    @Nullable private static Swipe swipe;
    /** Counts the fingers put down on a carousel, so a wrap still waiting gives way to a new touch. Main thread only. */
    private static int downs;
    /** Each pager class's getReverseLayout(), or null when it has none. */
    private static final Map<Class<?>, Method> reversers = new WeakHashMap<>();
    /** Each pager class's {@link #OFFSETS} getters, or null when it lacks one. */
    private static final Map<Class<?>, Method[]> offsets = new WeakHashMap<>();
    /** Instagram's carousel mode on its pager, which goes round from the last page to the first. */
    private static final String MODE_READ = "getCarouselModeEnabled";
    private static final String MODE_WRITE = "setCarouselModeEnabled";
    /** Each pager class's {@link #MODE_READ} and {@link #MODE_WRITE}, or null when it lacks them. */
    private static final Map<Class<?>, Method[]> modes = new WeakHashMap<>();
    private static boolean logged;

    /** One finger's gesture that started on a carousel's first or last page. */
    private static final class Swipe {
        final WeakReference<View> pager;
        final long downTime;
        final float x, y;
        final int at, count;
        boolean spoiled, claimed;

        Swipe(View pager, long downTime, float x, float y, int at, int count) {
            this.pager = new WeakReference<>(pager);
            this.downTime = downTime;
            this.x = x;
            this.y = y;
            this.at = at;
            this.count = count;
        }
    }

    private CarouselEndless() {
    }

    /** Whether swipes wrap now: the switch on, HushGram not paused, the settings read. */
    static boolean wanted() {
        return Utils.settingsReady() && Settings.CAROUSEL_ENDLESS.get();
    }

    /** Injected first thing in the carousel pager's onInterceptTouchEvent. Never throws. */
    public static void intercepted(View pager, MotionEvent event) {
        follow(pager, event);
    }

    /** Injected first thing in the carousel pager's onTouchEvent. Never throws. */
    public static void touched(View pager, MotionEvent event) {
        follow(pager, event);
    }

    /** Follows one event of a gesture; both hooks can see the same down, so it starts each gesture once. */
    private static void follow(@Nullable View pager, @Nullable MotionEvent event) {
        try {
            if (pager == null || event == null) return;
            int action = event.getActionMasked();
            Swipe on = swipe;
            boolean ours = on != null && on.pager.get() == pager && on.downTime == event.getDownTime();
            if (action == MotionEvent.ACTION_DOWN) {
                if (ours) return;
                downs++;
                swipe = null;
                if (wanted()) begin(pager, event);
                return;
            }
            if (!ours) return;
            switch (action) {
                case MotionEvent.ACTION_POINTER_DOWN:
                    on.spoiled = true;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!on.claimed && !on.spoiled) claim(pager, on, event);
                    break;
                case MotionEvent.ACTION_CANCEL:
                    swipe = null;
                    break;
                case MotionEvent.ACTION_UP:
                    swipe = null;
                    lifted(pager, on, event);
                    break;
                default:
                    break;
            }
        } catch (Throwable failure) {
            swipe = null;
            HookStatus.threw(FamilyNames.CAROUSEL_ARROWS, HOOK, failure);
        }
    }

    /** A finger went down on [pager]: followed when it's a carousel of two pages or more showing an end page. */
    private static void begin(View pager, MotionEvent event) throws ReflectiveOperationException {
        CarouselArrows.Pager methods = CarouselArrows.kind(pager);
        if (methods == null) return;
        int at = methods.index(pager), count = methods.count(pager);
        if (count < 2 || (at != 0 && at != count - 1) || !CarouselArrows.holdsPage(pager)) return;
        // One that goes round already, Instagram's own or one wrapped before, moves past its end by itself.
        if (goRound(pager, false)) return;
        swipe = new Swipe(pager, event.getDownTime(), event.getRawX(), event.getRawY(), at, count);
    }

    /**
     * A sideways drag past the end, once it's further than the touch slop and more across than down,
     * keeps the gesture from the views above the carousel. At an end page Instagram's pager may let the
     * drag go, and the main tabs' pager, which waits for twice the slop, would take it to the next tab.
     */
    private static void claim(View pager, Swipe on, MotionEvent event) throws ReflectiveOperationException {
        float across = event.getRawX() - on.x, down = event.getRawY() - on.y;
        if (Math.abs(across) <= ViewConfiguration.get(pager.getContext()).getScaledTouchSlop() || Math.abs(across) <= Math.abs(down)) return;
        boolean onward = (across < 0) != reversed(pager);
        if (onward ? on.at != on.count - 1 : on.at != 0) return;
        on.claimed = true;
        ViewParent parent = pager.getParent();
        if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
    }

    /** The finger lifted: a swipe past the end it started on slides the pager to the other end. */
    private static void lifted(View pager, Swipe on, MotionEvent event) throws ReflectiveOperationException {
        if (on.spoiled || event.getPointerCount() > 1 || !wanted()) return;
        float across = event.getRawX() - on.x, down = event.getRawY() - on.y;
        int width = pager.getWidth();
        if (width <= 0 || Math.abs(across) < width * SHARE || Math.abs(across) <= Math.abs(down)) return;
        CarouselArrows.Pager methods = CarouselArrows.kind(pager);
        if (methods == null || methods.index(pager) != on.at || methods.count(pager) != on.count) return;
        // A finger moving left asks for the next page, unless the carousel runs right to left.
        boolean onward = (across < 0) != reversed(pager);
        int target;
        if (onward && on.at == on.count - 1) target = 0;
        else if (!onward && on.at == 0) target = on.count - 1;
        else return;
        int from = on.at, touches = downs;
        // After Instagram's own lift, which springs the pager back to the end page.
        Utils.runOnMainThread(() -> wrap(pager, from, target, touches, 1));
    }

    /**
     * Slides [pager] from its page [from] to [target] once its offset is back inside its pages, looking
     * again each {@link #FRAME} until then, {@link #LOOKS} times at most. A finger put down since the
     * lift ([touches] no longer the count of them) or a page change by anything else calls it off.
     */
    private static void wrap(View pager, int from, int target, int touches, int look) {
        try {
            if (touches != downs || !wanted() || !pager.isAttachedToWindow()) return;
            CarouselArrows.Pager methods = CarouselArrows.kind(pager);
            if (methods == null || methods.index(pager) != from) return;
            if (!inside(pager)) {
                if (look < LOOKS) {
                    Utils.runOnMainThreadDelayed(() -> wrap(pager, from, target, touches, look + 1), FRAME);
                } else {
                    HookStatus.counted(FamilyNames.CAROUSEL_ARROWS, COUNT_GAVE_UP);
                }
                return;
            }
            if (goRound(pager, true)) {
                // One page on from the last is the first page of the pager's next round, and one back
                // from the first the last page of the round before: one slide, as a swipe between pages.
                CarouselArrows.slide(pager, from > target ? 1 : -1);
            } else {
                CarouselArrows.goTo(pager, target);
            }
            HookStatus.counted(FamilyNames.CAROUSEL_ARROWS, COUNT);
            if (!logged) {
                logged = true;
                Logger.printDebug(() -> "Endless carousel: wrapped a carousel from page " + from + " to " + target);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CAROUSEL_ARROWS, HOOK, failure);
        }
    }

    /**
     * Whether [pager]'s offset sits within its pages, its first page to its last. Past an end page, as
     * for a moment after a swipe past it, every frame of Instagram's settle sets the pager's target
     * back to that end page, so a page change started then never shows (#1009). True for a pager that
     * can't say, which turns at once as before.
     */
    private static boolean inside(View pager) throws ReflectiveOperationException {
        Class<?> kind = pager.getClass();
        Method[] reads;
        if (offsets.containsKey(kind)) {
            reads = offsets.get(kind);
        } else {
            reads = new Method[OFFSETS.length];
            for (int i = 0; i < OFFSETS.length && reads != null; i++) {
                Method read = null;
                try {
                    read = kind.getMethod(OFFSETS[i]);
                } catch (NoSuchMethodException gone) {
                    // Reported below.
                }
                if (read == null || read.getReturnType() != float.class) {
                    HookStatus.missingMember(FamilyNames.CAROUSEL_ARROWS, "pager member", kind.getName(), OFFSETS[i]);
                    reads = null;
                } else {
                    reads[i] = read;
                }
            }
            offsets.put(kind, reads);
        }
        if (reads == null) return true;
        float offset = (Float) reads[0].invoke(pager);
        return offset >= (Float) reads[1].invoke(pager) && offset <= (Float) reads[2].invoke(pager);
    }

    /**
     * Whether [pager] goes round: its first page again after its last, the way Instagram's carousel mode
     * lets some carousels go round. With [on], one that doesn't is turned that way first. False for a
     * pager without Instagram's carousel mode, which the report names once.
     */
    private static boolean goRound(View pager, boolean on) throws ReflectiveOperationException {
        Class<?> kind = pager.getClass();
        Method[] mode;
        if (modes.containsKey(kind)) {
            mode = modes.get(kind);
        } else {
            mode = null;
            try {
                Method read = kind.getMethod(MODE_READ), write = kind.getMethod(MODE_WRITE, boolean.class);
                if (read.getReturnType() == boolean.class) mode = new Method[]{read, write};
            } catch (NoSuchMethodException gone) {
                // Reported below.
            }
            if (mode == null) HookStatus.missingMember(FamilyNames.CAROUSEL_ARROWS, "pager member", kind.getName(), MODE_WRITE);
            modes.put(kind, mode);
        }
        if (mode == null) return false;
        if ((Boolean) mode[0].invoke(pager)) return true;
        if (!on) return false;
        mode[1].invoke(pager, true);
        return true;
    }

    /** Whether [pager] lays its pages out right to left; false for a pager that can't say. */
    private static boolean reversed(View pager) throws ReflectiveOperationException {
        Class<?> kind = pager.getClass();
        Method reverser;
        if (reversers.containsKey(kind)) {
            reverser = reversers.get(kind);
        } else {
            try {
                reverser = kind.getMethod("getReverseLayout");
                if (reverser.getReturnType() != boolean.class) reverser = null;
            } catch (NoSuchMethodException none) {
                reverser = null;
            }
            reversers.put(kind, reverser);
        }
        return reverser != null && (Boolean) reverser.invoke(pager);
    }

    @VisibleForTesting
    static void resetForTests() {
        swipe = null;
        downs = 0;
        reversers.clear();
        offsets.clear();
        modes.clear();
        logged = false;
    }
}
