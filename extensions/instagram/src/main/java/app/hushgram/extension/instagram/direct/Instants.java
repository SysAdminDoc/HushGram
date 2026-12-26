/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.app.Activity;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import java.lang.ref.WeakReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Helper for the "Hide Instants" patch.
 *
 * <p>Instagram asks one method whether your account has Instants, its no-edit camera for friends,
 * and every way in (the stack of photos in your messages, the camera's Instants mode, the archive)
 * goes by the answer. The patch asks {@link #hide} first, and while the switch is on that method
 * answers no, as it does for an account Instants hasn't reached.
 *
 * <p>Two finer switches keep Instants and change one thing each (#1269). {@link #hideEmptyStack}
 * is asked each time the stack in your messages gets a new state: while no friend has an Instant
 * for you, Instagram shows its "add Instants" card there, and with the switch on the stack goes
 * away as it does before Instagram has loaded it. {@link #closeAtEnd} is asked where the Instants
 * viewer, past the last friend's Instant, would switch to its camera (which asks for the camera
 * and microphone first): with the switch on, the viewer closes instead.
 *
 * <p>Every hook fails open: with its switch off, HushGram paused, the settings not read yet or
 * anything thrown, Instagram goes its own way.
 */
public final class Instants {
    /** The step a failed switch read is reported under. */
    static final String SWITCH = "switch read";

    /** The step a failed read of Hide Instants when there are none is reported under. */
    static final String EMPTY_SWITCH = "empty stack switch read";

    /** The step a failed close at the end of the stack is reported under. */
    static final String CLOSE = "close at the end";

    /** Counted each time the empty stack's card is kept out of your messages. */
    static final String EMPTY_HIDDEN = "empty stack hidden";

    /** Counted each time the viewer is closed past the last Instant. */
    static final String CLOSED = "viewer closed at the end";

    /** Counted when a second end of the stack comes in for a viewer already closing. */
    static final String CLOSING = "viewer already closing";

    /** How long a viewer told to close counts as closing, so a second end doesn't press Back again. */
    static final long CLOSING_MILLIS = 3000;

    private static volatile boolean logged;

    private static WeakReference<Activity> closing = new WeakReference<>(null);

    private static long closingSince;

    private Instants() {
    }

    /**
     * Asked at the start of Instagram's Instants check. True makes it answer that the account has
     * no Instants. False while the switch is off, HushGram is paused or the settings aren't ready.
     * Never throws.
     */
    public static boolean hide() {
        return hide(Instants::switchedOn);
    }

    static boolean hide(BooleanSupplier on) {
        try {
            HookStatus.invoked(FamilyNames.INSTANTS);
            boolean hide = on.getAsBoolean();
            if (hide && !logged) {
                logged = true;
                Logger.printDebug(() -> "Instants: told Instagram this account has no Instants");
            }
            return hide;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.INSTANTS, SWITCH, t);
            return false;
        }
    }

    /**
     * Asked when the stack in your messages gets its "add Instants" state, the one it has while no
     * friend has an Instant for you. True takes the stack away for that state: Instagram's own
     * state for a stack it hasn't loaded replaces it, and a friend's Instant brings the stack back.
     * False while the switch is off, HushGram is paused or the settings aren't ready. Never throws.
     */
    public static boolean hideEmptyStack() {
        return hideEmptyStack(Instants::emptySwitchedOn);
    }

    static boolean hideEmptyStack(BooleanSupplier on) {
        try {
            HookStatus.invoked(FamilyNames.INSTANTS);
            boolean hide = on.getAsBoolean();
            if (hide) HookStatus.counted(FamilyNames.INSTANTS, EMPTY_HIDDEN);
            return hide;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.INSTANTS, EMPTY_SWITCH, t);
            return false;
        }
    }

    /**
     * Asked where the Instants viewer, having shown every friend's Instant, is about to switch to
     * its camera. True means the viewer is closing: Back is pressed on {@code activity} once the viewer's
     * own step is over, and the camera stays shut, so it asks for no permission. A second end for
     * the same viewer within {@link #CLOSING_MILLIS} answers true without pressing Back again,
     * which would leave your messages too. False, Instagram's camera, while the switch is off,
     * HushGram is paused, the settings aren't ready or the viewer has no activity. Never throws.
     */
    public static boolean closeAtEnd(@Nullable Activity activity) {
        return closeAtEnd(activity, Instants::closeSwitchedOn, Utils::runOnMainThread, SystemClock::uptimeMillis);
    }

    static boolean closeAtEnd(@Nullable Activity activity, BooleanSupplier on, Consumer<Runnable> post, LongSupplier clock) {
        try {
            HookStatus.invoked(FamilyNames.INSTANTS);
            if (activity == null || !on.getAsBoolean()) return false;
            long now = clock.getAsLong();
            synchronized (Instants.class) {
                if (closing.get() == activity && now - closingSince < CLOSING_MILLIS) {
                    HookStatus.counted(FamilyNames.INSTANTS, CLOSING);
                    return true;
                }
            }
            post.accept(() -> back(activity));
            synchronized (Instants.class) {
                closing = new WeakReference<>(activity);
                closingSince = now;
            }
            HookStatus.counted(FamilyNames.INSTANTS, CLOSED);
            Logger.printDebug(() -> "Instants: closed the viewer after the last Instant");
            return true;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.INSTANTS, CLOSE, t);
            return false;
        }
    }

    private static void back(Activity activity) {
        try {
            if (!activity.isFinishing() && !activity.isDestroyed()) activity.onBackPressed();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.INSTANTS, CLOSE, t);
        }
    }

    /** Lets a test start with no viewer closing from an earlier one. */
    static void resetForTests() {
        synchronized (Instants.class) {
            closing = new WeakReference<>(null);
            closingSince = 0;
        }
    }

    private static boolean switchedOn() {
        return Utils.settingsReady() && Settings.HIDE_INSTANTS.get();
    }

    private static boolean emptySwitchedOn() {
        return Utils.settingsReady() && Settings.HIDE_EMPTY_INSTANTS.get();
    }

    private static boolean closeSwitchedOn() {
        return Utils.settingsReady() && Settings.CLOSE_INSTANTS_AT_END.get();
    }
}
