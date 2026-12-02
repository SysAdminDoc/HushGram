/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.Window;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Instagram reads the screen's width from the window once for each Configuration and keeps it in a
 * map keyed by that Configuration, and lays captions out ahead at that width. A trip through picture
 * in picture can leave the full screen's Configuration with the small window's width, and the
 * captions then wrap after a word or two until Instagram is closed (#909). So once a screen that was
 * in picture in picture comes back to the full screen, the map is emptied, and again the first time
 * that screen lays out at a new width, and Instagram's next read takes the width the window has.
 *
 * <p>The feed's captions also break at a width of their own: each account keeps text builders made
 * at the screen's width and the caption text it laid out with them, and on a phone Instagram makes
 * those again only as its main screen is created. Built while the screen was the small window, they
 * break every caption laid out afterwards a few letters in, while the caption's view is full width.
 * So at the same two moments each account's holder of them empties its laid-out text and makes the
 * builders again at the screen's width, which is what Instagram does itself on a large screen when
 * the screen's size changes.
 *
 * <p>Keep playing in the background's activity watch tells this class each screen's pause, stop and
 * resume, and the patch has Instagram hand over each holder as it makes it. The patch writes the
 * bodies of {@link #forget()} and {@link #remakeCaptions(Object, Context)}. Every call but
 * {@link #captionsMade(Object)} runs on the main thread, and none of them ever throws into Instagram.
 */
public final class PipWindowWidths {
    /** The counter for each time Instagram's widths were emptied. */
    static final String FORGOTTEN = "window widths forgotten after picture in picture";

    /** The counter for each holder of caption builders Instagram made. */
    static final String CAPTIONS_KEPT = "caption builders kept";

    /** The counter for each holder whose captions were made again after picture in picture. */
    static final String CAPTIONS_REMADE = "caption builders remade after picture in picture";

    private static final String HOOK = "window widths after picture in picture";

    /** What the window and the stubs do, for tests that have no Instagram screen. */
    interface Screens {
        boolean showing(Activity screen);

        void forget();

        void remake(Object captions, Activity screen);
    }

    @Nullable
    static volatile Screens screensForTests;

    private static final Object LOCK = new Object();

    /** The screens seen in picture in picture and not back on the full screen since. */
    private static final WeakHashMap<Activity, Boolean> windowed = new WeakHashMap<>();

    /** The screens' views waiting for their first layout at a new width. */
    private static final WeakHashMap<View, NewWidth> waiting = new WeakHashMap<>();

    /** Instagram's holders of caption builders, one for each account signed in since it started. */
    private static final WeakHashMap<Object, Boolean> captions = new WeakHashMap<>();

    private PipWindowWidths() {
    }

    // ---- Stubs the patch fills ----

    /** Empties Instagram's map of the window's width. The patch writes the body. */
    public static void forget() {
    }

    /**
     * Has Instagram's holder [held] empty the caption text it laid out and make its caption builders
     * again at [screen]'s width. The patch writes the body.
     */
    public static void remakeCaptions(Object held, Context screen) {
    }

    // ---- Hook ----

    /** As Instagram makes a holder of caption builders for an account: keeps it, weakly. Any thread. */
    public static void captionsMade(Object held) {
        try {
            if (held == null) return;
            synchronized (LOCK) {
                captions.put(held, Boolean.TRUE);
            }
            HookStatus.counted(FamilyNames.BACKGROUND_PLAY, CAPTIONS_KEPT);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
        }
    }

    // ---- Screens, from Keep playing in the background's activity watch ----

    /** As [screen] pauses or stops: remembers it when it's in picture in picture. */
    static void screenLeft(Activity screen) {
        try {
            if (screen != null && showing(screen)) note(screen);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
        }
    }

    /**
     * As [screen] resumes: one seen in picture in picture and now on the full screen has Instagram's
     * widths emptied, now and as it first lays out at a new width. Nothing while HushGram is paused.
     */
    static void screenResumed(Activity screen) {
        try {
            if (screen == null) return;
            if (showing(screen)) {
                note(screen);
                return;
            }
            boolean back;
            synchronized (LOCK) {
                back = windowed.remove(screen) != null;
            }
            if (!back || HushgramPause.isPaused()) return;
            forgetNow(screen, "the screen came back from picture in picture");
            Window window = screen.getWindow();
            View decor = window == null ? null : window.peekDecorView();
            if (decor == null) return;
            synchronized (LOCK) {
                if (waiting.containsKey(decor)) return;
                NewWidth watch = new NewWidth(screen, decor.getWidth());
                waiting.put(decor, watch);
                decor.addOnLayoutChangeListener(watch);
            }
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
        }
    }

    /** Waits for a screen's view to lay out at a width other than [width], then empties the widths once. */
    private static final class NewWidth implements View.OnLayoutChangeListener {
        /** Weak, since the view this waits on is the screen's, and the map that holds this holds it weakly. */
        private final WeakReference<Activity> screen;
        private final int width;

        NewWidth(Activity screen, int width) {
            this.screen = new WeakReference<>(screen);
            this.width = width;
        }

        @Override
        public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                   int oldLeft, int oldTop, int oldRight, int oldBottom) {
            try {
                if (right - left == width) return;
                view.removeOnLayoutChangeListener(this);
                synchronized (LOCK) {
                    waiting.remove(view);
                }
                if (HushgramPause.isPaused()) return;
                forgetNow(screen.get(), "the screen laid out at its new width");
            } catch (Throwable t) {
                HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
            }
        }
    }

    // ---- Helpers ----

    private static void note(Activity screen) {
        synchronized (LOCK) {
            windowed.put(screen, Boolean.TRUE);
        }
    }

    /** Empties the window's widths, then has each holder make its captions again at [screen]'s width. */
    private static void forgetNow(@Nullable Activity screen, String why) {
        Screens screens = screensForTests;
        if (screens != null) screens.forget();
        else forget();
        HookStatus.counted(FamilyNames.BACKGROUND_PLAY, FORGOTTEN);
        Logger.printDebug(() -> "Instagram's window widths emptied: " + why);
        if (screen == null) return;
        List<Object> held;
        synchronized (LOCK) {
            held = new ArrayList<>(captions.keySet());
        }
        for (Object each : held) {
            if (each == null) continue;
            try {
                if (screens != null) screens.remake(each, screen);
                else remakeCaptions(each, screen);
                HookStatus.counted(FamilyNames.BACKGROUND_PLAY, CAPTIONS_REMADE);
            } catch (Throwable t) {
                HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
            }
        }
        if (!held.isEmpty()) Logger.printDebug(() -> "Instagram's caption builders made again: " + why);
    }

    private static boolean showing(Activity screen) {
        try {
            Screens screens = screensForTests;
            return screens != null ? screens.showing(screen) : screen.isInPictureInPictureMode();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Forgets every screen. For tests. */
    static void resetForTests() {
        synchronized (LOCK) {
            windowed.clear();
            waiting.clear();
            captions.clear();
        }
        screensForTests = null;
    }
}
