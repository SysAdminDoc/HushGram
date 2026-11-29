/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.os.SystemClock;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Keep the reel above other sheets (#939): the Likes and plays sheet, the Share sheet and the More
 * menu of a reel open part way up, the way its comments do, with the reel shrunk into the room
 * above them and still playing.
 *
 * <p>Instagram 457 opens a reel's comments in its own media-pinned mode. The comments sheet's builder
 * is told the clips viewer's sheet listener, which shrinks the reel into the room above the sheet as
 * the sheet moves, and the viewer's handler for taps above the sheet, and it's set not to dim what's
 * behind it and to open to 60% of the screen. Likes and plays and the More menu are built by other
 * builders, which leave all of that out. The patch hands this class each of their builds right
 * before Instagram shows it ({@link #likesOpening}, {@link #optionsOpening}), and the builder gets
 * what the comments builder sets. The More menu has a sheet listener of its own, which stays, so the
 * viewer's listener goes on the sheet's container instead, the way Instagram's own media-pinned Share
 * sheet puts it there.
 *
 * <p>The viewer's listener and tap handler come from the clips viewer whose buttons and captions
 * Instagram hides right before it shows either sheet. The patch hands this class that hide first
 * ({@link #chromeHiding}), and a build within {@link #CHROME_MS} of it is that viewer's.
 *
 * <p>The Share sheet has the media-pinned mode built in, behind checks that all have to pass. Two of
 * them are the Share sheet's own, a server flag and a check of the reel; the patch hands this class
 * the answer of each of those two ({@link #shareGate}), and they pass. The rest, some of which the
 * comments sheet goes by too, stay as Instagram has them.
 *
 * <p>Nothing changes while the switch is off, HushGram is paused, the settings aren't ready, the
 * patch couldn't fill its stubs, or anything here fails: the sheets open as Instagram has them.
 */
public final class ReelAboveSheets {
    /** How far up the sheets open, as a share of the screen: what Instagram opens a reel's comments to. */
    static final float HEIGHT = 0.6f;

    /** How long after the viewer hides its buttons a sheet's build is that viewer's, in ms. */
    static final long CHROME_MS = 1_000L;

    /** Counted under the patch's name for each sheet opened under the reel. */
    static final String LIKES = "likes sheet opened under the reel";
    static final String OPTIONS = "More menu opened under the reel";
    static final String SHARE = "share sheet opened under the reel";

    private static final String FAMILY = FamilyNames.REEL_ABOVE_COMMENTS;

    /** What this class reads from Instagram's sheets and the clips viewer. {@link #PATCHED} is the patch's; tests stand in. */
    interface Pins {
        /** The clips viewer the [chrome], the viewer's buttons and captions, belongs to. */
        @Nullable
        Object viewer(Object chrome);

        /** The [viewer]'s media-pinned sheet helper. */
        @Nullable
        Object pinner(Object viewer);

        /** The [pinner]'s sheet listener, which shrinks the reel above an open sheet. */
        @Nullable
        Object listener(Object pinner);

        /** The [pinner]'s handler for taps above an open sheet. */
        @Nullable
        Object tap(Object pinner);

        /** The builder a built [sheet] was built by. */
        @Nullable
        Object builder(Object sheet);

        /** The sheet the More menu's [menu] built. */
        @Nullable
        Object built(Object menu);

        /** The sheet listener the [builder] already has, or null. */
        @Nullable
        Object listenerIn(Object builder);

        /** Sets the [builder] up the way the comments builder is: the [tap] handler, the [listener] when not null, no dimming and [height]. */
        void pin(Object builder, Object tap, @Nullable Object listener, float height);

        /** Puts the [listener] on the sheet container of the [activity]. */
        void add(Object activity, Object listener);

        /** Whether the [fragment] is Instagram's Likes and plays list. */
        boolean likes(Object fragment);
    }

    static final Pins PATCHED = new Pins() {
        @Nullable
        @Override
        public Object viewer(Object chrome) {
            return viewerOf(chrome);
        }

        @Nullable
        @Override
        public Object pinner(Object viewer) {
            return pinnerOf(viewer);
        }

        @Nullable
        @Override
        public Object listener(Object pinner) {
            return listenerOf(pinner);
        }

        @Nullable
        @Override
        public Object tap(Object pinner) {
            return tapOf(pinner);
        }

        @Nullable
        @Override
        public Object builder(Object sheet) {
            return builderOf(sheet);
        }

        @Nullable
        @Override
        public Object built(Object menu) {
            return builtOf(menu);
        }

        @Nullable
        @Override
        public Object listenerIn(Object builder) {
            return sheetListener(builder);
        }

        @Override
        public void pin(Object builder, Object tap, @Nullable Object listener, float height) {
            pinBuilder(builder, tap, listener, height);
        }

        @Override
        public void add(Object activity, Object listener) {
            addListener(activity, listener);
        }

        @Override
        public boolean likes(Object fragment) {
            return isLikes(fragment) != 0;
        }
    };

    static volatile Pins access = PATCHED;

    /** The viewer buttons hidden last, and when, for the sheet Instagram builds next. */
    @Nullable
    private static WeakReference<Object> hidden;
    private static long hiddenAt;

    private ReelAboveSheets() {
    }

    // ------------------------------------------------------------------ what the patch fills in

    /** Filled in by the patch: the clips viewer the chrome belongs to. */
    @Nullable
    public static Object viewerOf(Object chrome) {
        return null;
    }

    /** Filled in by the patch: the viewer's media-pinned sheet helper. */
    @Nullable
    public static Object pinnerOf(Object viewer) {
        return null;
    }

    /** Filled in by the patch: the helper's sheet listener. */
    @Nullable
    public static Object listenerOf(Object pinner) {
        return null;
    }

    /** Filled in by the patch: the helper's handler for taps above the sheet. */
    @Nullable
    public static Object tapOf(Object pinner) {
        return null;
    }

    /** Filled in by the patch: the builder a built sheet keeps. */
    @Nullable
    public static Object builderOf(Object sheet) {
        return null;
    }

    /** Filled in by the patch: the sheet the More menu built. */
    @Nullable
    public static Object builtOf(Object menu) {
        return null;
    }

    /** Filled in by the patch: the builder's sheet listener. */
    @Nullable
    public static Object sheetListener(Object builder) {
        return null;
    }

    /** Filled in by the patch: the comments builder's media-pinned set up, on the builder. */
    public static void pinBuilder(Object builder, Object tap, @Nullable Object listener, float height) {
    }

    /** Filled in by the patch: the listener on the activity's sheet container. */
    public static void addListener(Object activity, Object listener) {
    }

    /** Filled in by the patch: non-zero for Instagram's Likes and plays list. */
    public static int isLikes(Object fragment) {
        return 0;
    }

    // ------------------------------------------------------------------ the hooks

    /** The hook, right before a clips viewer hides its buttons and captions for a sheet. Never throws. */
    public static void chromeHiding(@Nullable Object chrome) {
        try {
            HookStatus.invoked(FAMILY);
            hidden = chrome == null ? null : new WeakReference<>(chrome);
            hiddenAt = SystemClock.uptimeMillis();
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "viewer buttons", failure);
        }
    }

    /**
     * The hook, right before the clips viewer shows the [sheet] it built for the [fragment] in the
     * [activity]. A Likes and plays list opens under the reel. Never throws.
     */
    public static void likesOpening(@Nullable Object sheet, @Nullable Object activity, @Nullable Object fragment) {
        try {
            HookStatus.invoked(FAMILY);
            Object chrome = takeChrome();
            if (chrome == null || sheet == null || activity == null || fragment == null || !on()) return;
            Pins pins = access;
            if (!pins.likes(fragment)) return;
            if (pin(pins, pins.builder(sheet), activity, chrome)) {
                HookStatus.bound(FAMILY, "likes sheet");
                HookStatus.counted(FAMILY, LIKES);
                Logger.printDebug(() -> "Reel above sheets: the likes sheet opens under the reel");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "likes sheet", failure);
        }
    }

    /** The hook, right before a reel's More menu shows its [menu] in the [activity]. It opens under the reel. Never throws. */
    public static void optionsOpening(@Nullable Object menu, @Nullable Object activity) {
        try {
            HookStatus.invoked(FAMILY);
            Object chrome = takeChrome();
            if (chrome == null || menu == null || activity == null || !on()) return;
            Pins pins = access;
            Object sheet = pins.built(menu);
            if (sheet != null && pin(pins, pins.builder(sheet), activity, chrome)) {
                HookStatus.bound(FAMILY, "More menu");
                HookStatus.counted(FAMILY, OPTIONS);
                Logger.printDebug(() -> "Reel above sheets: the More menu opens under the reel");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "More menu", failure);
        }
    }

    /**
     * The hook, on the answer of each of the Share sheet's own checks for its media-pinned mode: the
     * [answer] as Instagram has it, or 1 while the switch is on. Never throws.
     */
    public static int shareGate(int answer) {
        try {
            HookStatus.invoked(FAMILY);
            if (answer != 0 || !on()) return answer;
            HookStatus.bound(FAMILY, "share sheet");
            HookStatus.counted(FAMILY, SHARE);
            return 1;
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "share sheet", failure);
            return answer;
        }
    }

    // ------------------------------------------------------------------ the rule

    /**
     * Sets the [builder] up for the media-pinned mode with the listener and tap handler of the viewer
     * the [chrome] belongs to. A builder with a listener of its own keeps it, and the viewer's goes on
     * the [activity]'s sheet container. False when something isn't there, and nothing changes then.
     */
    private static boolean pin(Pins pins, @Nullable Object builder, Object activity, Object chrome) {
        if (builder == null) return false;
        Object viewer = pins.viewer(chrome);
        Object pinner = viewer == null ? null : pins.pinner(viewer);
        if (pinner == null) return false;
        Object listener = pins.listener(pinner);
        Object tap = pins.tap(pinner);
        if (listener == null || tap == null) return false;
        boolean own = pins.listenerIn(builder) != null;
        pins.pin(builder, tap, own ? null : listener, HEIGHT);
        if (own) pins.add(activity, listener);
        return true;
    }

    /** The viewer buttons hidden within {@link #CHROME_MS}, or null; either way they're forgotten. */
    @Nullable
    private static Object takeChrome() {
        WeakReference<Object> last = hidden;
        long at = hiddenAt;
        hidden = null;
        if (last == null) return null;
        long since = SystemClock.uptimeMillis() - at;
        return since >= 0 && since <= CHROME_MS ? last.get() : null;
    }

    private static boolean on() {
        return Utils.settingsReady() && Settings.REEL_ABOVE_SHEETS.get();
    }

    /** For tests: forgets the hidden buttons and puts the patch's stubs back. */
    static void forget() {
        hidden = null;
        hiddenAt = 0;
        access = PATCHED;
    }
}
