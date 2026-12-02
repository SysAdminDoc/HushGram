/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import android.app.Activity;
import android.view.View;
import android.view.Window;

import androidx.annotation.Nullable;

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
 * <p>Keep playing in the background's activity watch tells this class each screen's pause, stop and
 * resume. The patch writes the body of {@link #forget()}. Every call runs on the main thread, and
 * none of them ever throws into Instagram.
 */
public final class PipWindowWidths {
    /** The counter for each time Instagram's widths were emptied. */
    static final String FORGOTTEN = "window widths forgotten after picture in picture";

    private static final String HOOK = "window widths after picture in picture";

    /** What the window and the stub do, for tests that have no Instagram screen. */
    interface Screens {
        boolean showing(Activity screen);

        void forget();
    }

    @Nullable
    static volatile Screens screensForTests;

    private static final Object LOCK = new Object();

    /** The screens seen in picture in picture and not back on the full screen since. */
    private static final WeakHashMap<Activity, Boolean> windowed = new WeakHashMap<>();

    /** The screens' views waiting for their first layout at a new width. */
    private static final WeakHashMap<View, NewWidth> waiting = new WeakHashMap<>();

    private PipWindowWidths() {
    }

    // ---- Stub the patch fills ----

    /** Empties Instagram's map of the window's width. The patch writes the body. */
    public static void forget() {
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
            forgetNow("the screen came back from picture in picture");
            Window window = screen.getWindow();
            View decor = window == null ? null : window.peekDecorView();
            if (decor == null) return;
            synchronized (LOCK) {
                if (waiting.containsKey(decor)) return;
                NewWidth watch = new NewWidth(decor.getWidth());
                waiting.put(decor, watch);
                decor.addOnLayoutChangeListener(watch);
            }
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
        }
    }

    /** Waits for a screen's view to lay out at a width other than [width], then empties the widths once. */
    private static final class NewWidth implements View.OnLayoutChangeListener {
        private final int width;

        NewWidth(int width) {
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
                forgetNow("the screen laid out at its new width");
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

    private static void forgetNow(String why) {
        Screens screens = screensForTests;
        if (screens != null) screens.forget();
        else forget();
        HookStatus.counted(FamilyNames.BACKGROUND_PLAY, FORGOTTEN);
        Logger.printDebug(() -> "Instagram's window widths emptied: " + why);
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
        }
        screensForTests = null;
    }
}
