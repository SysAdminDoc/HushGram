/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;

/**
 * Which reels viewer and pinch listener this account gets, for the [SCREEN] report and the two
 * pinch rows (#1183, #1206, #1234). Pinch to zoom on Reels and Pinch for clear mode both work
 * through the Reels viewer's pinch listener, and the same tablet pinched one way on one account and
 * the other way on another, so the report has to say what each account's viewer is.
 *
 * <p>The pinch listener's touch tells {@link #touched} about each finger that lands on a reel,
 * its scale end tells {@link #scaleEnded}, the Reels pager tells {@link #paged} about each page it
 * lands on and {@link #pager} about itself, and the zoom flags tell {@link #zoomAsked} what
 * Instagram answered. Names are the ones the app has at runtime. A viewer that lands on reels while
 * the listener hears no touch at all doesn't hand its pinch to the listener the patch found, and
 * {@link #rowNote} says so on both rows.
 *
 * <p>Only counts and class names are kept, in memory. Nothing here changes what Instagram does, and
 * nothing here throws.
 */
public final class ReelPinchReport {
    /** The Reels viewer's pager, by its id. */
    static final String PAGER = "clips_viewer_view_pager";

    /**
     * How many reels a viewer lands on with no touch heard before the rows say the pinch can't reach
     * HushGram. More than one, as a reel can come up and the next one play by itself before anyone
     * touches the screen.
     */
    static final int PAGES_WITHOUT_A_TOUCH = 3;

    private static final String OWN_PACKAGE = "app.hushgram.";

    private static final AtomicLong DOWNS = new AtomicLong();
    private static final AtomicLong SECOND_FINGERS = new AtomicLong();
    private static final AtomicLong SCALE_ENDS = new AtomicLong();
    private static final AtomicLong PAGES = new AtomicLong();

    /** The class whose touch handed {@link #touched} its events, as the app names it. */
    @Nullable private static volatile String listener;
    /** The class of the reel's view the listener last heard a finger land on. */
    @Nullable private static volatile String reel;
    /** The class of the Reels viewer's pager, from the listener's reel or the pager's own report. */
    @Nullable private static volatile String viewer;
    @Nullable private static volatile WeakReference<View> lastView;
    /** What Instagram and HushGram last answered for the zoom flags: -1 not asked, 0 no, 1 yes. */
    private static volatile int instagramZoom = -1;
    private static volatile int answeredZoom = -1;
    private static volatile int pagerId = -1;

    private ReelPinchReport() {
    }

    /** From the pinch listener's touch, with each event. Only a finger landing is looked at. */
    static void touched(@Nullable View view, @Nullable MotionEvent event) {
        try {
            if (event == null) return;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                SECOND_FINGERS.incrementAndGet();
                return;
            }
            if (action != MotionEvent.ACTION_DOWN) return;
            DOWNS.incrementAndGet();
            if (listener == null) listener = caller();
            WeakReference<View> last = lastView;
            if (view == null || (last != null && last.get() == view)) return;
            lastView = new WeakReference<>(view);
            reel = view.getClass().getName();
            View pager = pagerAround(view);
            if (pager != null) viewer = pager.getClass().getName();
        } catch (Throwable ignored) {
            // Only a report reads this.
        }
    }

    /** From the pinch listener's scale end: a pinch got to it. */
    static void scaleEnded() {
        SCALE_ENDS.incrementAndGet();
    }

    /** From the Reels pager's report of the page it landed on. */
    static void paged() {
        PAGES.incrementAndGet();
    }

    /** From the Reels pager's scroll state change, with the pager. */
    static void pager(@Nullable Object pager) {
        if (pager == null) return;
        String name = pager.getClass().getName();
        if (!name.equals(viewer)) viewer = name;
    }

    /** From the zoom flags: what Instagram answered, and what HushGram answered for it. */
    static void zoomAsked(boolean instagram, boolean answered) {
        instagramZoom = instagram ? 1 : 0;
        answeredZoom = answered ? 1 : 0;
    }

    /**
     * Whether this account's viewer landed on reels while the pinch listener heard nothing: no finger
     * on a reel and no pinch end since Instagram started.
     */
    static boolean listenerMissing() {
        return PAGES.get() >= PAGES_WITHOUT_A_TOUCH && DOWNS.get() == 0 && SCALE_ENDS.get() == 0;
    }

    /**
     * The line the Pinch to zoom on Reels and Pinch for clear mode rows add to their summary when the
     * pinch listener can't be found on this account's reels, or null when nothing says so.
     */
    @Nullable
    public static String rowNote() {
        try {
            if (!listenerMissing()) return null;
            return L10n.t("This account's reels player didn't pass any touch to HushGram, so pinching can't work here yet.");
        } catch (Throwable failure) {
            return null;
        }
    }

    /**
     * The report's lines on the reels viewer and its pinch listener, or none when neither pinch patch
     * is in this build. [decor] is the window the report describes, or null.
     */
    public static List<String> lines(@Nullable View decor) {
        List<String> lines = new ArrayList<>();
        boolean declutter = PatchFamily.REEL_DECLUTTER.inBuild();
        boolean zoom = PatchFamily.REEL_ZOOM.inBuild();
        if (!declutter && !zoom) return lines;
        View shown = decor == null ? null : pagerIn(decor);
        String seen = viewer;
        StringBuilder line = new StringBuilder("reels viewer: ");
        if (shown != null) {
            line.append(shown.getClass().getName()).append(" id ").append(PAGER)
                    .append(shown.isShown() ? ", on screen" : ", behind this page");
        } else if (seen != null) {
            line.append(seen).append(", seen earlier");
        } else {
            line.append("none seen since Instagram started");
        }
        if (declutter) line.append(", ").append(PAGES.get()).append(" reels landed on");
        lines.add(line.toString());
        if (declutter) {
            long downs = DOWNS.get();
            String heard = listener;
            if (downs > 0 || SCALE_ENDS.get() > 0) {
                lines.add("reels pinch listener: " + (heard == null ? "unknown" : heard)
                        + (reel == null ? "" : " on " + reel) + ", " + downs + " touches, " + SECOND_FINGERS.get()
                        + " with a second finger, " + SCALE_ENDS.get() + " pinch ends");
            } else {
                lines.add("reels pinch listener: none heard a touch on a reel since Instagram started"
                        + (listenerMissing() ? ", so Pinch to zoom on Reels and Pinch for clear mode can't work on this "
                                + "reels viewer" : ""));
            }
        } else {
            lines.add("reels pinch listener: not watched, Clean up Reels isn't in this build");
        }
        if (zoom) {
            int asked = instagramZoom;
            lines.add(asked < 0 ? "reels zoom flags: not read since Instagram started"
                    : "reels zoom flags: Instagram answered " + (asked == 1 ? "yes" : "no") + ", HushGram "
                            + (answeredZoom == 1 ? "yes" : "no"));
        }
        return lines;
    }

    /** The first class on the stack that isn't HushGram's or Java's: the one that called the hook. */
    private static String caller() {
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            String name = frame.getClassName();
            if (!name.startsWith(OWN_PACKAGE) && !name.startsWith("java.") && !name.startsWith("dalvik.")) return name;
        }
        return "unknown";
    }

    /** The Reels viewer's pager around [view], or null. */
    @Nullable
    private static View pagerAround(View view) {
        int id = pagerId(view.getContext());
        if (id == 0) return null;
        ViewParent parent = view.getParent();
        for (int depth = 0; parent instanceof View && depth < 40; depth++) {
            View up = (View) parent;
            if (up.getId() == id) return up;
            parent = up.getParent();
        }
        return null;
    }

    /** The Reels viewer's pager under [decor], or null. */
    @Nullable
    private static View pagerIn(View decor) {
        int id = pagerId(decor.getContext());
        return id == 0 ? null : decor.findViewById(id);
    }

    private static int pagerId(Context context) {
        int id = pagerId;
        if (id < 0) {
            id = context.getResources().getIdentifier(PAGER, "id", Utils.resourcePackage(context));
            pagerId = id;
        }
        return id;
    }

    /** Tests give the pager an id of their own, since a test app has none of Instagram's. */
    static void pagerIdForTests(int id) {
        pagerId = id;
    }

    public static void clearForTests() {
        DOWNS.set(0);
        SECOND_FINGERS.set(0);
        SCALE_ENDS.set(0);
        PAGES.set(0);
        listener = null;
        reel = null;
        viewer = null;
        lastView = null;
        instagramZoom = -1;
        answeredZoom = -1;
        pagerId = -1;
    }
}
