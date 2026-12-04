/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.VisibleForTesting;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;

/**
 * Stop Instagram's background helpers (#341): turns off two of Instagram's own components that keep
 * its process running after you leave it, and turns them back on when the switch goes off.
 *
 * <p>An app may turn its own components off and on with
 * {@link PackageManager#setComponentEnabledSetting}, no permission needed, and Android keeps that
 * across restarts and updates. So nothing in Instagram's code changes: at the main process's start,
 * with the switch on, each helper still on is turned off, and with it off, each helper this class
 * turned off goes back to how Instagram shipped it. A helper already as wanted gets no call. Which
 * helpers this class turned off is kept in a file of its own, out of Export, so the switch off never
 * touches a component Instagram turned off itself. HushGram paused, or the patch left out of a build,
 * reads as the switch off.
 *
 * <p>Instagram's component manager turns components on again after an update and then broadcasts
 * {@link #COMPONENTS_ENABLED} to itself. With the switch on, the main process listens for it and
 * applies the list again, besides doing so at every start.
 *
 * <p>Only helpers the dex shows start or hold Instagram in the background with nothing a person sees
 * depending on them are listed. Never push (Instagram's MQTT and FBNS services, FCM, PushLite and
 * push registration), never ModuleDownloadJobService (Instagram downloading parts of itself), never
 * analytics, never a camera or browser component, and nothing an existing Battery switch stops.
 */
public final class BackgroundHelpers {
    /** One of Instagram's components the switch turns off. */
    static final class Helper {
        final String className;
        /** A receiver, or else a service. */
        final boolean receiver;

        Helper(String className, boolean receiver) {
            this.className = className;
            this.receiver = receiver;
        }

        String shortName() {
            return className.substring(className.lastIndexOf('.') + 1);
        }
    }

    /**
     * The helpers, both in Instagram's main process and not exported.
     *
     * <p>KeepWarmReceiver: as Instagram goes behind, it broadcasts to this receiver, which holds the
     * broadcast open and sends itself more, so Android keeps the process running instead of caching
     * it. The warm heartbeat alarm lands here too ("Stop the background heartbeat" stops that alarm
     * being set). Off, Android hands those broadcasts to nothing, and Instagram may open a little
     * slower after a while away.
     *
     * <p>TaskLifeDetectingService: started as Instagram's first screen opens, it only notes when the
     * task is swiped away, for Instagram's startup timing, and it runs on with the screen gone
     * (stopWithTask false, started sticky, starting itself again as it ends). Off, Instagram's start of
     * it gets nothing back from Android, and nothing in its code reads that answer.
     */
    static final List<Helper> HELPERS = Collections.unmodifiableList(Arrays.asList(
            new Helper("com.instagram.util.startup.appwarmer.KeepWarmReceiver", true),
            new Helper("com.instagram.util.startup.tracking.TaskLifeDetectingService", false)));

    /** What Instagram's component manager broadcasts to itself after turning components on again. */
    static final String COMPONENTS_ENABLED = "com.facebook.appcomponentmanager.ENABLING_CMPS_DONE";

    /** Which helpers this class turned off, apart from the settings Export writes out. */
    static final String FILE = "hushgram_background_helpers";
    static final String HELD = "held";

    /** The switch's name, for the Diagnostics line. */
    static final String TITLE = "Stop Instagram's background helpers";

    /** What the switch asks of Android's package manager. Tests count the calls. */
    interface Components {
        /** Whether this Instagram has the helper at all; a newer one may not. */
        boolean has(Helper helper, ComponentName component);

        int state(ComponentName component);

        void set(ComponentName component, int state);
    }

    private static volatile boolean listening;

    private BackgroundHelpers() {
    }

    /** At the main process's start: applies the switch, and with it on follows the component manager. Never throws. */
    public static void install(Context context) {
        try {
            Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            if (!applyWith(app, real(app)) || listening) return;
            listening = true;
            BroadcastReceiver again = new BroadcastReceiver() {
                @Override
                public void onReceive(Context received, Intent intent) {
                    try {
                        applyWith(app, real(app));
                    } catch (Throwable failure) {
                        Logger.printException(() -> "Background helpers: could not apply again", failure);
                    }
                }
            };
            app.registerReceiver(again, new IntentFilter(COMPONENTS_ENABLED),
                    Build.VERSION.SDK_INT >= 33 ? Context.RECEIVER_NOT_EXPORTED : 0);
        } catch (Throwable failure) {
            Logger.printException(() -> "Background helpers: could not apply the switch", failure);
        }
    }

    /** Whether the switch is on and its patch is in this build. False until settings can be read. */
    static boolean on() {
        return Utils.settingsReady() && PatchFamily.STOP_HEARTBEAT.inBuild() && Settings.STOP_BACKGROUND_HELPERS.get();
    }

    /**
     * Turns each helper still on off with the switch on, and puts back each one this class turned
     * off with it off, calling only for a state that differs. A helper already off that this class
     * didn't turn off stays Instagram's. A helper this Instagram doesn't have is skipped with one log
     * line. Hands back whether the switch is on. Doesn't catch.
     */
    static boolean applyWith(Context context, Components components) {
        if (!Utils.settingsReady()) return false;
        boolean on = on();
        SharedPreferences saved = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        Set<String> held = held(saved);
        Set<String> before = new LinkedHashSet<>(held);
        if (!on && held.isEmpty()) return false;
        for (Helper helper : HELPERS) {
            if (!on && !held.contains(helper.className)) continue;
            ComponentName component = new ComponentName(context.getPackageName(), helper.className);
            if (!components.has(helper, component)) {
                held.remove(helper.className);
                Logger.printInfo(() -> "Background helpers: " + helper.shortName() + " isn't in this Instagram, skipped");
                continue;
            }
            int state = components.state(component);
            if (on) {
                if (state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) continue;
                // Noted first: a process that ends between the two still puts it back with the switch off.
                held.add(helper.className);
                save(saved, held);
                components.set(component, PackageManager.COMPONENT_ENABLED_STATE_DISABLED);
                Logger.printDebug(() -> "Background helpers: turned off " + helper.shortName() + ", was " + stateName(state));
            } else {
                held.remove(helper.className);
                if (state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) continue;
                components.set(component, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT);
                Logger.printDebug(() -> "Background helpers: put back " + helper.shortName());
            }
        }
        if (!held.equals(before)) save(saved, held);
        return on;
    }

    private static Set<String> held(SharedPreferences saved) {
        Set<String> held = new LinkedHashSet<>();
        String text = saved.getString(HELD, "");
        if (text == null || text.isEmpty()) return held;
        held.addAll(Arrays.asList(text.split(",")));
        return held;
    }

    private static void save(SharedPreferences saved, Set<String> held) {
        saved.edit().putString(HELD, String.join(",", held)).apply();
    }

    /**
     * The Diagnostics line: the switch, then each helper's state now, as
     * "Background helpers (Battery: Stop Instagram's background helpers, on): KeepWarmReceiver off, ...".
     * Never throws.
     */
    static List<String> lines() {
        List<String> lines = new ArrayList<>();
        try {
            String switchState;
            if (!PatchFamily.STOP_HEARTBEAT.inBuild()) {
                switchState = "not in this build";
            } else {
                switchState = on() ? "on" : "off";
            }
            StringBuilder line = new StringBuilder("Background helpers (Battery: ").append(TITLE).append(", ")
                    .append(switchState).append("): ");
            Context context = Utils.getContext();
            if (context == null) {
                lines.add(line.append("couldn't read them").toString());
                return lines;
            }
            Components components = real(context);
            for (int i = 0; i < HELPERS.size(); i++) {
                Helper helper = HELPERS.get(i);
                if (i > 0) line.append(", ");
                line.append(helper.shortName()).append(' ');
                ComponentName component = new ComponentName(context.getPackageName(), helper.className);
                try {
                    line.append(components.has(helper, component) ? stateName(components.state(component)) : "not in this Instagram");
                } catch (Throwable failure) {
                    line.append("couldn't read it");
                }
            }
            lines.add(line.toString());
        } catch (Throwable failure) {
            lines.add("Background helpers: couldn't read them (" + failure.getClass().getSimpleName() + ")");
        }
        return lines;
    }

    static String stateName(int state) {
        switch (state) {
            case PackageManager.COMPONENT_ENABLED_STATE_DEFAULT: return "as shipped";
            case PackageManager.COMPONENT_ENABLED_STATE_ENABLED: return "on";
            case PackageManager.COMPONENT_ENABLED_STATE_DISABLED: return "off";
            case PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER: return "off by the user";
            case PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED: return "off until used";
            default: return "state " + state;
        }
    }

    /** Android's package manager, for the app's own components. */
    static Components real(Context context) {
        PackageManager manager = context.getPackageManager();
        return new Components() {
            @Override
            public boolean has(Helper helper, ComponentName component) {
                try {
                    if (helper.receiver) {
                        manager.getReceiverInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS);
                    } else {
                        manager.getServiceInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS);
                    }
                    return true;
                } catch (PackageManager.NameNotFoundException missing) {
                    return false;
                }
            }

            @Override
            public int state(ComponentName component) {
                return manager.getComponentEnabledSetting(component);
            }

            @Override
            public void set(ComponentName component, int state) {
                manager.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP);
            }
        };
    }

    /** Back to a process that hasn't listened yet, for tests. */
    @VisibleForTesting
    static void forgetForTests() {
        listening = false;
    }
}
