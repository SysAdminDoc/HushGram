/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BooleanSetting;

/**
 * One switch over the switches that keep what you do on Instagram to yourself. It keeps no value of
 * its own: it's on while every one of them it turns is on, and flipping it saves the same value to
 * each. Which ones it turns is your pick ({@link #picked}, #251), all of them to start. Pause still
 * wins, since each switch reads as off while HushGram is paused.
 */
final class GhostMode {
    private GhostMode() { }

    /**
     * The ones of [switches] Ghost mode turns: those {@link Settings#GHOST_MODE_PICKS} names, or all
     * of them when it names none of them.
     */
    static List<BooleanSetting> picked(List<BooleanSetting> switches) {
        Set<String> keys = pickedKeys();
        if (keys.isEmpty()) return switches;
        List<BooleanSetting> picked = new ArrayList<>();
        for (BooleanSetting setting : switches) {
            if (keys.contains(setting.key)) picked.add(setting);
        }
        return picked.isEmpty() ? switches : picked;
    }

    /** The keys {@link Settings#GHOST_MODE_PICKS} holds, as saved. */
    static Set<String> pickedKeys() {
        Set<String> keys = new LinkedHashSet<>();
        String saved = Settings.GHOST_MODE_PICKS.savedValue();
        if (saved == null) return keys;
        for (String key : saved.split(",")) {
            String trimmed = key.trim();
            if (!trimmed.isEmpty()) keys.add(trimmed);
        }
        return keys;
    }

    /**
     * Saves the ones of [switches] whose keys are in [keys] as what Ghost mode turns. All of them saves
     * nothing, the same as all, so a ghost patch added to the build later is turned too.
     */
    static void pick(List<BooleanSetting> switches, Set<String> keys) {
        StringBuilder saved = new StringBuilder();
        boolean every = true;
        for (BooleanSetting setting : switches) {
            if (!keys.contains(setting.key)) {
                every = false;
                continue;
            }
            if (saved.length() > 0) saved.append(',');
            saved.append(setting.key);
        }
        Settings.GHOST_MODE_PICKS.save(every ? "" : saved.toString());
    }

    /** The ghost switches in the order their families list, each one only when its patch is in the build. */
    static List<BooleanSetting> switches(Set<PatchFamily> build) {
        if (build == null) return Collections.emptyList();
        List<BooleanSetting> switches = new ArrayList<>();
        if (build.contains(PatchFamily.STORY_SEEN)) switches.add(Settings.VIEW_STORIES_ANONYMOUSLY);
        if (build.contains(PatchFamily.LIVE_SEEN)) switches.add(Settings.VIEW_LIVE_ANONYMOUSLY);
        if (build.contains(PatchFamily.THREAD_SEEN)) switches.add(Settings.READ_WITHOUT_SEEN_RECEIPT);
        if (build.contains(PatchFamily.DM_MEDIA_SEEN)) switches.add(Settings.VIEW_DM_MEDIA_ANONYMOUSLY);
        if (build.contains(PatchFamily.TYPING)) switches.add(Settings.HIDE_TYPING);
        if (build.contains(PatchFamily.ACTIVE_STATUS)) switches.add(Settings.HIDE_ACTIVE_STATUS);
        if (build.contains(PatchFamily.SCREENSHOT_REPORTS)) switches.add(Settings.HIDE_SCREENSHOTS);
        if (build.contains(PatchFamily.BLEND_VISITS)) switches.add(Settings.HIDE_BLEND_VISITS);
        if (build.contains(PatchFamily.FEED_VIEW_HISTORY)) switches.add(Settings.DONT_SEND_FEED_VIEW_HISTORY);
        return switches;
    }

    /** Whether the master switch shows: only when it would turn at least two switches. */
    static boolean offered(List<BooleanSetting> switches) {
        return switches.size() >= 2;
    }

    /** On while every ghost switch is saved on. */
    static boolean on(List<BooleanSetting> switches) {
        return !switches.isEmpty() && all(switches, true);
    }

    /**
     * Saves the opposite of what the switches show now to each of them, so a build that has them all
     * on turns them all off and any other turns them all on, then toasts which way it went. This is
     * the flip for a place with no settings page open, so the failure toast names HushGram settings.
     * Returns the value it saved.
     */
    static boolean flip(List<BooleanSetting> switches) {
        endTimer();
        boolean on = !on(switches);
        for (BooleanSetting setting : switches) setting.save(on);
        Utils.showToastShort(message(switches, on,
                L10n.t("Ghost mode partly changed. Check HushGram settings.")));
        return on;
    }

    /** What to tell the person after [switches] were saved as [on]: which way they went, or [failure]. */
    static String message(List<BooleanSetting> switches, boolean on, String failure) {
        return all(switches, on)
                ? on ? L10n.t("Ghost mode is on, and so is each of its switches.")
                        : L10n.t("Ghost mode is off, and so is each of its switches.")
                : failure;
    }

    /** Whether every one of [switches] is saved as [value]. */
    static boolean all(List<BooleanSetting> switches, boolean value) {
        for (BooleanSetting setting : switches) {
            if (setting.savedValue() != value) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- for a while

    /** One hour, the shortest of the long press's choices. */
    static final long HOUR_MS = 3_600_000L;

    /** The time since the phone started, which a clock change can't move. Tests move it. */
    static volatile LongSupplier elapsed = SystemClock::elapsedRealtime;

    /** The wall clock, for an end that has to outlast the phone starting again. Tests move it. */
    static volatile LongSupplier wall = System::currentTimeMillis;

    /** How many times the phone has started, so a restart of the phone is told from a run of Instagram. Tests set it. */
    static volatile IntSupplier boots = GhostMode::bootCount;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable CHECK = GhostMode::endIfDue;

    /** The end of [day]'s local day, on the wall clock: the next midnight after it. */
    static long endOfDay(long day) {
        Calendar at = Calendar.getInstance();
        at.setTimeInMillis(day);
        at.set(Calendar.HOUR_OF_DAY, 0);
        at.set(Calendar.MINUTE, 0);
        at.set(Calendar.SECOND, 0);
        at.set(Calendar.MILLISECOND, 0);
        at.add(Calendar.DAY_OF_MONTH, 1);
        return at.getTimeInMillis();
    }

    /**
     * Turns [switches] on for [ms], after which they go off again on their own. The end is kept as the
     * time since the phone started, which a clock change can't move, and on the wall clock for after
     * the phone starts again. A tap that flips Ghost mode ends the timer. Returns when it ends, on the
     * wall clock.
     */
    static long onFor(List<BooleanSetting> switches, long ms) {
        for (BooleanSetting setting : switches) setting.save(true);
        long now = elapsed.getAsLong();
        long end = wall.getAsLong() + ms;
        Settings.GHOST_MODE_UNTIL.save(boots.getAsInt() + "," + now + "," + ms + "," + end);
        later(ms);
        return end;
    }

    /** Lets go of the timer, if there's one, so Ghost mode stays as it's left. */
    static void endTimer() {
        MAIN.removeCallbacks(CHECK);
        if (!Settings.GHOST_MODE_UNTIL.savedValue().isEmpty()) Settings.GHOST_MODE_UNTIL.save("");
    }

    /**
     * How long until the timer ends, in milliseconds, 0 when it's due, or -1 when there's none. While
     * the phone hasn't started again it's read from the time since it started, so a clock change moves
     * nothing. After a restart of the phone only the wall clock is left, and a clock set back can't
     * stretch what's left past the whole of the choice.
     */
    static long leftMs() {
        String[] parts = Settings.GHOST_MODE_UNTIL.savedValue().split(",");
        if (parts.length != 4) return -1;
        try {
            int boot = Integer.parseInt(parts[0]);
            long start = Long.parseLong(parts[1]);
            long length = Long.parseLong(parts[2]);
            long end = Long.parseLong(parts[3]);
            long now = elapsed.getAsLong();
            long left = boot == boots.getAsInt() && now >= start
                    ? start + length - now
                    : Math.min(end - wall.getAsLong(), length);
            return Math.max(left, 0);
        } catch (NumberFormatException bad) {
            return 0;
        }
    }

    /**
     * Turns Ghost mode off when its time is up, with a toast, or looks again when it will be. Called
     * as Home's header draws and when the timer runs out. Ghost mode that someone turned off already
     * stays off and says nothing. Never throws.
     */
    static void endIfDue() {
        try {
            if (!Utils.settingsReady()) return;
            long left = leftMs();
            if (left < 0) return;
            if (left > 0) {
                later(left);
                return;
            }
            endTimer();
            List<BooleanSetting> switches = picked(switches(PatchFamily.inThisBuild()));
            if (!on(switches)) return;
            for (BooleanSetting setting : switches) setting.save(false);
            // Home's button shows it off without waiting for the header to draw again.
            GhostHeaderButton.settingsClosed();
            Utils.showToastShort(L10n.t("Ghost mode's time is up, so it's off."));
            Logger.printDebug(() -> "Ghost mode: its time is up, it's off");
        } catch (Throwable failure) {
            Logger.printException(() -> "Ghost mode: could not end its time", failure);
        }
    }

    private static void later(long ms) {
        MAIN.removeCallbacks(CHECK);
        MAIN.postDelayed(CHECK, ms);
    }

    private static int bootCount() {
        try {
            return android.provider.Settings.Global.getInt(Utils.getContext().getContentResolver(),
                    android.provider.Settings.Global.BOOT_COUNT, -1);
        } catch (Throwable unreadable) {
            return -1;
        }
    }

    /** Back to how a fresh start finds it. */
    static void resetForTests() {
        MAIN.removeCallbacks(CHECK);
        elapsed = SystemClock::elapsedRealtime;
        wall = System::currentTimeMillis;
        boots = GhostMode::bootCount;
    }
}
