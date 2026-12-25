/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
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
 * above them, still playing above Likes and plays and Share. Under the More menu Instagram still
 * paused it on 457 (phone pass, 2026-12-06): see {@link #moreSheetTop} and {@link #morePausing}.
 *
 * <p>Instagram 457 opens a reel's comments in its own media-pinned mode. The comments sheet's builder
 * is told the clips viewer's sheet listener, which shrinks the reel into the room above the sheet as
 * the sheet moves, and the viewer's handler for taps above the sheet, and it's set not to dim what's
 * behind it and to open to 60% of the screen. The other three sheets are built by other builders,
 * which leave all of that out, and the patch hands this class each of them before Instagram shows
 * it, so the builder gets what the comments builder sets. A builder with a sheet listener of its own
 * keeps it, and the viewer's listener goes on the activity's sheet container instead.
 *
 * <p>The viewer's listener and tap handler come from the clips viewer's buttons and captions:
 * <ul>
 *   <li>Likes and plays: the viewer's sheet presenter hides the buttons right before it shows the
 *   sheet ({@link #chromeHiding}, then {@link #likesOpening}), and a build within {@link #CHROME_MS}
 *   of the hide is that viewer's.</li>
 *   <li>The More menu, the reel's "..." button, its long press and its reduced menu: the viewer's More
 *   helper keeps the buttons, and the patch hands this class the menu, the context and the helper
 *   right before the helper shows the menu ({@link #moreOpening}). The menu's builder is also set to
 *   a half sheet sized by the screen that can still be dragged up to all of it ({@link #MORE_MAX}):
 *   the menu's rows don't scroll inside a sheet stopped part way, so a cap at the comments' height
 *   left a long menu's last rows out of reach (#1060). Once its rows are laid out, the menu moves its
 *   sheet up to fit them, and the patch hands this class each share it moves to ({@link #moreGrowing}),
 *   which keeps it at {@link #HEIGHT}. The menu's sheet listener, which pauses the reel when a sheet's top passes a fifth of the screen, hands this
 *   class the sheet's top first ({@link #moreSheetTop}), so the reel keeps playing above the menu.
 *   The viewer's own sheet listener, which the menu gets, pauses the reel once its sheet is all the
 *   way open, and the Reels player's pause hands this class each reason first ({@link #morePausing}),
 *   which keeps a sheet's pause from the reel right after the menu opens under it (#1060).</li>
 *   <li>Share: the Reels share opener keeps the buttons. It opens the sheet one of two ways, chosen
 *   by one check: as a bottom sheet of its own, the way Likes and plays opens, or pushed onto the
 *   sheet container. The patch hands this class the opener first ({@link #shareStarting}), the
 *   check's answer ({@link #shareRoute}), which takes the bottom sheet while the switch is on, and
 *   the built sheet right before it shows ({@link #shareOpening}).</li>
 * </ul>
 *
 * <p>Nothing changes while the switch is off, HushGram is paused, the settings aren't ready, the
 * patch couldn't fill its stubs, or anything here fails: the sheets open as Instagram has them.
 */
public final class ReelAboveSheets {
    /** How far up the sheets open, as a share of the screen: what Instagram opens a reel's comments to. */
    static final float HEIGHT = 0.6f;

    /**
     * The highest share of the screen the More menu's half sheet can be dragged to: all of it. Its rows
     * don't scroll inside the sheet, so a lower cap hid a long menu's last rows (#1060).
     */
    static final float MORE_MAX = 1.0f;

    /** How long after the viewer hides its buttons a sheet's build is that viewer's, in ms. */
    static final long CHROME_MS = 1_000L;

    /**
     * How long after a More menu opens under the reel the pauses its sheet asks for are kept from the
     * reel, in ms: the menu's own open and the move fitting its rows (#1060). A drag up to the whole
     * screen later pauses it as Instagram has it.
     */
    static final long MORE_PLAYING_MS = 2_000L;

    /** Counted under the patch's name for each sheet opened under the reel. */
    static final String LIKES = "likes sheet opened under the reel";
    static final String MORE = "more menu opened under the reel";
    static final String SHARE = "share sheet opened under the reel";
    /** Counted for each pause a More menu opened under the reel kept from it. */
    static final String KEPT_PLAYING = "reel kept playing under the more menu";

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

        /** The viewer's buttons the viewer's More [helper] keeps. */
        @Nullable
        Object moreChrome(Object helper);

        /** The builder a More [menu] keeps, for the sheet it builds when it's shown. */
        @Nullable
        Object moreBuilder(Object menu);

        /** The viewer's buttons the Reels share [opener] keeps. */
        @Nullable
        Object shareChrome(Object opener);

        /** The sheet listener the [builder] already has, or null. */
        @Nullable
        Object listenerIn(Object builder);

        /** Sets the [builder] up the way the comments builder is: the [tap] handler, the [listener] when not null, no dimming and [height]. */
        void pin(Object builder, Object tap, @Nullable Object listener, float height);

        /** Makes the [builder]'s sheet a half sheet sized by the screen rather than by its rows, no taller than [height]. */
        void cap(Object builder, float height);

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
        public Object moreChrome(Object helper) {
            return moreChromeOf(helper);
        }

        @Nullable
        @Override
        public Object moreBuilder(Object menu) {
            return moreBuilderOf(menu);
        }

        @Nullable
        @Override
        public Object shareChrome(Object opener) {
            return shareChromeOf(opener);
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
        public void cap(Object builder, float height) {
            capBuilder(builder, height);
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

    /** The Reels share opener opening a Share sheet now, from its first instruction to its show. */
    @Nullable
    private static WeakReference<Object> sharing;

    /** The More helper whose menu opened under the reel last, while that's the helper's latest menu. */
    @Nullable
    private static WeakReference<Object> pinnedMore;

    /** The More menu that opened under the reel last, while it's the latest menu shown. */
    @Nullable
    private static WeakReference<Object> pinnedMenu;
    private static long pinnedAt;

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

    /** Filled in by the patch: the viewer's buttons the More helper keeps. */
    @Nullable
    public static Object moreChromeOf(Object helper) {
        return null;
    }

    /** Filled in by the patch: the builder a More menu keeps. */
    @Nullable
    public static Object moreBuilderOf(Object menu) {
        return null;
    }

    /** Filled in by the patch: the viewer's buttons the Reels share opener keeps. */
    @Nullable
    public static Object shareChromeOf(Object opener) {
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

    /** Filled in by the patch: the builder's sheet sized by the screen, a half sheet, at most [height]. */
    public static void capBuilder(Object builder, float height) {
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

    /**
     * The hook, right before the clips viewer's More [helper] shows the More [menu] in the
     * [context]. The menu opens under the reel and can be dragged up to the whole screen. Never throws.
     */
    public static void moreOpening(@Nullable Object menu, @Nullable Object context, @Nullable Object helper) {
        try {
            HookStatus.invoked(FAMILY);
            pinnedMore = null;
            pinnedMenu = null;
            if (menu == null || helper == null || !on()) return;
            Pins pins = access;
            Object chrome = pins.moreChrome(helper);
            Object builder = chrome == null ? null : pins.moreBuilder(menu);
            if (builder != null && pin(pins, builder, activityOf(context), chrome)) {
                pins.cap(builder, MORE_MAX);
                pinnedMore = new WeakReference<>(helper);
                pinnedMenu = new WeakReference<>(menu);
                pinnedAt = SystemClock.uptimeMillis();
                HookStatus.bound(FAMILY, "more menu");
                HookStatus.counted(FAMILY, MORE);
                Logger.printDebug(() -> "Reel above sheets: the more menu opens under the reel");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "more menu", failure);
        }
    }

    /**
     * The hook, on the sheet's [top] the More menu's sheet listener hands Instagram's check, which
     * pauses the [helper]'s reel while a sheet's top is in the top fifth of the screen and plays it
     * otherwise. The [top] as Instagram has it, or one past any screen while the switch is on and the
     * helper's latest menu opened under the reel, so the reel keeps playing above it. Never throws.
     *
     * <p>On 457 the listener reaches this check only when it was built with a menu model
     * ({@code 0Qcp.A03} set, plus two state checks on the helper); the "..." button's plain menu is
     * built without one, so it never asks and the reel still pauses under it. What pauses it there
     * wasn't found: the long press pauses through {@code 0Ckr.A0B}, and the helper's pre-show call
     * ({@code 0Beq.A01}) only cancels pending work (#939).
     */
    public static int moreSheetTop(@Nullable Object helper, int top) {
        try {
            HookStatus.invoked(FAMILY);
            if (helper == null || !on()) return top;
            WeakReference<Object> last = pinnedMore;
            return last != null && last.get() == helper ? Integer.MAX_VALUE : top;
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "more menu playback", failure);
            return top;
        }
    }

    /**
     * The hook, on the share of the screen the More [menu] moves its sheet to after it shows: once its
     * rows are laid out, to fit them, and back to that height after its rows are swapped and put back.
     * The [share] as Instagram has it, or {@link #HEIGHT} at most while the switch is on and the menu
     * is the latest one opened under the reel, so a long menu stays part way up instead of covering
     * the reel. A drag still takes it up to {@link #MORE_MAX} (#1060). Never throws.
     */
    public static double moreGrowing(@Nullable Object menu, double share) {
        try {
            HookStatus.invoked(FAMILY);
            if (menu == null || share <= HEIGHT || !on()) return share;
            WeakReference<Object> last = pinnedMenu;
            return last != null && last.get() == menu ? HEIGHT : share;
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "more menu height", failure);
            return share;
        }
    }

    /**
     * The hook, first thing in the Reels player's pause, handed the pause's [reason] (#1060). The viewer's
     * sheet listener, which the More menu gets when it opens under the reel, pauses the reel once a sheet
     * is all the way open, and a short menu, as tall as its rows, is all the way open as soon as it
     * shows. True keeps the reel playing: the switch is on, a More menu opened under the reel within
     * {@link #MORE_PLAYING_MS} and is still around, and the reason is a sheet's ({@link #sheetPause}).
     * A tap, the app leaving the screen and every other reason pause as Instagram has it. Never throws.
     */
    public static boolean morePausing(@Nullable String reason) {
        try {
            HookStatus.invoked(FAMILY);
            WeakReference<Object> last = pinnedMenu;
            if (reason == null || last == null || last.get() == null) return false;
            long since = SystemClock.uptimeMillis() - pinnedAt;
            if (since < 0 || since > MORE_PLAYING_MS || !on()) return false;
            if (!sheetPause(reason)) {
                Logger.printDebug(() -> "Reel above sheets: the reel paused under the more menu (" + reason + ")");
                return false;
            }
            HookStatus.counted(FAMILY, KEPT_PLAYING);
            Logger.printDebug(() -> "Reel above sheets: kept the reel playing under the more menu (" + reason + ")");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "more menu pause", failure);
            return false;
        }
    }

    /** Whether [reason] is one Instagram pauses a reel with for a sheet over it: all the way open, or past its height threshold. */
    static boolean sheetPause(String reason) {
        return "bottom_sheet".equals(reason) || "bottom_sheet_height_threshold_reached".equals(reason);
    }

    /** The hook, first thing in the Reels share opener, handed the [opener]. Never throws. */
    public static void shareStarting(@Nullable Object opener) {
        try {
            HookStatus.invoked(FAMILY);
            sharing = opener == null ? null : new WeakReference<>(opener);
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "share opener", failure);
        }
    }

    /**
     * The hook, on the answer of the share opener's check choosing how the Share sheet opens: non-zero
     * opens it as a bottom sheet of its own, which {@link #shareOpening} then opens under the reel. The
     * [answer] as Instagram has it, or 1 while the switch is on and the opener's viewer has what that
     * takes. Never throws.
     */
    public static int shareRoute(int answer) {
        try {
            HookStatus.invoked(FAMILY);
            if (answer != 0 || !on()) return answer;
            WeakReference<Object> last = sharing;
            Object opener = last == null ? null : last.get();
            if (opener == null) return answer;
            Pins pins = access;
            Object chrome = pins.shareChrome(opener);
            return chrome != null && pinner(pins, chrome) != null ? 1 : answer;
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "share route", failure);
            return answer;
        }
    }

    /** The hook, right before the share opener shows the [sheet] it built in the [activity]. It opens under the reel. Never throws. */
    public static void shareOpening(@Nullable Object sheet, @Nullable Object activity) {
        try {
            HookStatus.invoked(FAMILY);
            WeakReference<Object> last = sharing;
            sharing = null;
            Object opener = last == null ? null : last.get();
            if (opener == null || sheet == null || activity == null || !on()) return;
            Pins pins = access;
            Object chrome = pins.shareChrome(opener);
            if (chrome != null && pin(pins, pins.builder(sheet), activity, chrome)) {
                HookStatus.bound(FAMILY, "share sheet");
                HookStatus.counted(FAMILY, SHARE);
                Logger.printDebug(() -> "Reel above sheets: the share sheet opens under the reel");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "share sheet", failure);
        }
    }

    // ------------------------------------------------------------------ the rule

    /**
     * Sets the [builder] up for the media-pinned mode with the listener and tap handler of the viewer
     * the [chrome] belongs to. A builder with a listener of its own keeps it, and the viewer's goes on
     * the [activity]'s sheet container. False when something isn't there, and nothing changes then.
     */
    private static boolean pin(Pins pins, @Nullable Object builder, @Nullable Object activity, Object chrome) {
        if (builder == null) return false;
        Object pinner = pinner(pins, chrome);
        if (pinner == null) return false;
        Object listener = pins.listener(pinner);
        Object tap = pins.tap(pinner);
        boolean own = pins.listenerIn(builder) != null;
        if (own && activity == null) return false;
        pins.pin(builder, tap, own ? null : listener, HEIGHT);
        if (own) pins.add(activity, listener);
        return true;
    }

    /** The media-pinned helper of the viewer the [chrome] belongs to, when it has a listener and a tap handler, or null. */
    @Nullable
    private static Object pinner(Pins pins, Object chrome) {
        Object viewer = pins.viewer(chrome);
        Object pinner = viewer == null ? null : pins.pinner(viewer);
        if (pinner == null || pins.listener(pinner) == null || pins.tap(pinner) == null) return null;
        return pinner;
    }

    /** The activity the [context] is or wraps, or null. */
    @Nullable
    private static Activity activityOf(@Nullable Object context) {
        Object at = context;
        for (int depth = 0; depth < 8 && at instanceof Context; depth++) {
            if (at instanceof Activity) return (Activity) at;
            if (!(at instanceof ContextWrapper)) return null;
            at = ((ContextWrapper) at).getBaseContext();
        }
        return null;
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

    /** For tests: forgets the hidden buttons, the share opener and the pinned More helper and menu, and puts the patch's stubs back. */
    static void forget() {
        hidden = null;
        hiddenAt = 0;
        sharing = null;
        pinnedMore = null;
        pinnedMenu = null;
        pinnedAt = 0;
        access = PATCHED;
    }
}
