/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.media;

import android.os.SystemClock;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Default playback quality: videos, reels and video stories start at the quality picked in
 * HushGram's settings.
 *
 * <p>Instagram's player chooses a video's rung with one DASH format evaluator per track group. The
 * evaluator's custom-quality setter takes a label such as {@code 720p}, finds the track with that
 * label and keeps to it from then on, or chooses by Instagram's bandwidth estimate when no track has
 * it. Instagram itself calls that setter only from its internal video debug overlay; no menu a
 * person sees reaches it.
 *
 * <p>So the patch tells {@link #firstChoice} about the evaluator the first time it chooses a track,
 * right after it keeps the tracks it chooses among, and while the switch is on and a quality is
 * chosen, this hands the setter the one of the video's own labels the choice plays
 * ({@link PlaybackQuality#pick}). Tracks with no labels, such as a video's sound, are left to
 * Instagram, and so is an evaluator that already keeps to a track.
 *
 * <p>The tracks that first choice keeps are only the ones Instagram's caps left it then, such as
 * one by width from its server settings or one while the feed scrolls, and the evaluator never
 * looks at the rest again; Instagram's own chooser lifts the cap at a later choice, a kept track
 * never did, so Highest stayed under a video's top rung for its whole length (#761). Each choice
 * is handed the whole track group as well, so {@link #eachChoice} keeps it until the first choice,
 * and the quality is picked from that group. When the first choice lacks the rung picked, the
 * evaluator chooses among the whole group from then on, the group being the tracks Instagram's
 * track selector already found the phone can play.
 *
 * <p>A kept track skips Instagram's bandwidth chooser altogether, so on a connection too slow for it
 * the video stalls again and again (#599). The patch also tells {@link #eachChoice} about every
 * choice, with the playback position and how much is buffered. When a track this kept keeps
 * loading slower than it plays while little is buffered, the next choice takes the rung below, and
 * so on while it still can't keep up. A video that has never played, and still sits at its start
 * with little buffered {@link #FIRST_FRAMES_MS} after it started or a choice asked for its rung,
 * takes the rung below too, from a check on the main thread, since no choice comes while a chunk
 * loads (#934). One Instagram made ready ahead while another video loads, or one waiting while
 * the last video judged kept up, keeps its rung (#761). For {@link #HELD_DOWN_MS} after a step down, new videos start
 * no higher than the rung it took, so a slow connection stalls one video and not each one, and then
 * at the chosen quality again. A video under the chosen rung that keeps loading well ahead of itself,
 * or keeps its buffer full while it plays on, climbs back a rung at a time, though not again onto a rung it climbed to and then fell behind on,
 * and the rung it climbs to lifts that hold for new videos too, so one slow stretch doesn't leave
 * the next two minutes of videos low (#761). Data saver's lowest rung has nothing below it to take.
 * With {@link Settings#PLAYBACK_QUALITY_STEPS_DOWN} off, a video keeps the chosen quality however
 * the connection does, and no hold applies (#761).
 *
 * <p>It fails open: with the patch not in the build, the switch off, HushGram paused, the settings
 * not ready yet, Auto chosen, or a failure in here, Instagram picks the quality as it plays. A
 * change takes effect for the next video that starts.
 */
public final class QualityChoice {
    /** The name the log lines go under, which is also their logcat tag after Morphe's prefix. */
    static final String SOURCE = "QualityChoice";

    /** What every line of this hook starts with, for a person reading the log. */
    static final String PREFIX = "Playback quality: ";

    /** Counted under the patch's name for each video that started at the chosen quality. */
    static final String APPLIED = "video started at the chosen quality";

    /** Counted under the patch's name for each step down to the rung below. */
    static final String STEPPED_DOWN = "video stepped down a rung to keep playing";

    /** Less buffered than this, in microseconds, while the kept track loads slower than it plays, and a stall is coming. */
    static final long LOW_BUFFER_US = 3_000_000L;

    /** Choices in a row that fall behind before the next one steps down. */
    static final int BEHIND_IN_A_ROW = 2;

    /** How far past the time between two choices the position may move before it counts as a seek. */
    static final long SEEK_SLACK_US = 1_000_000L;

    /** How far short of the time between two choices the load may come before it counts as behind: the clock and the position tick a few milliseconds apart. */
    static final long KEEP_UP_SLACK_US = 250_000L;

    /**
     * How long a video that has never played may sit at its start at a kept rung, with under {@link
     * #LOW_BUFFER_US} buffered, before the rung below is tried (#934). Instagram asks for a video's
     * next chunk only once the last one came, so a first chunk that's slow to come brings no choice
     * to judge the video by, and a check on the main thread this long after the start, or after a
     * choice asked for the rung, looks instead. Instagram makes the next reels ready ahead while one
     * loads, and no choice comes for those until one plays, so a video with no choice since its
     * start counts only while no other video had one either, and no wait counts while the last
     * choice judged kept up (#761).
     */
    static final long FIRST_FRAMES_MS = 6_000L;

    /** How long after a step down new videos start no higher than the rung it took. */
    static final long HELD_DOWN_MS = 120_000L;

    /** Counted under the patch's name for each step back up to the rung above. */
    static final String STEPPED_UP = "video stepped back up a rung";

    /** A choice that loaded at least this many times the time it took is well ahead. */
    static final int AHEAD_BY = 2;

    /**
     * A choice with at least this much buffered, in microseconds, after the video played the whole
     * time since the last one and loaded at least that much, is well ahead too. Instagram's player
     * keeps about six seconds buffered and chooses once for each five-second chunk, so a rung that
     * keeps up shows about that much at every choice and never loads twice its time; one that can't
     * keep up shows two seconds or less.
     */
    static final long STEADY_BUFFER_US = 4_500_000L;

    /** Choices well ahead, since the video last stalled, was seeked or changed rung, before the next one steps up. */
    static final int AHEAD_TO_STEP_UP = 3;

    /** How long after a video starts or changes rung before it may step up: its first seconds often come from Instagram's cache. */
    static final long STEP_UP_AFTER_MS = 10_000L;

    /** Choices logged one by one before the log only counts them. */
    static final int LOGGED_ONE_BY_ONE = 40;

    /** After those, one line per this many choices. */
    static final int SUMMED_UP_BY = 50;

    private static final String FAMILY = FamilyNames.PLAYBACK_QUALITY;

    /** What this class reads from and hands to an evaluator. {@link #PATCHED} is the patch's; tests stand in. */
    interface Evaluator {
        /** The id of the track the evaluator keeps to, or null while it chooses by bandwidth. */
        @Nullable
        String customTrack(Object evaluator);

        /** The tracks the evaluator chooses among, or null before it has them. */
        @Nullable
        Object[] formats(Object evaluator);

        /** A track's quality label, such as 720p, or null when it has none. */
        @Nullable
        String label(Object format);

        /** Hands [label] to the evaluator's custom-quality setter. */
        void setCustomQuality(Object evaluator, String label);

        /** Makes [formats] the tracks the evaluator chooses among and its setter looks labels up in. */
        void setFormats(Object evaluator, Object[] formats);
    }

    static final Evaluator PATCHED = new Evaluator() {
        @Override
        public String customTrack(Object evaluator) {
            return QualityReader.customTrack(evaluator);
        }

        @Override
        public Object[] formats(Object evaluator) {
            return QualityReader.trackFormats(evaluator);
        }

        @Override
        public String label(Object format) {
            return QualityReader.formatLabel(format);
        }

        @Override
        public void setCustomQuality(Object evaluator, String label) {
            QualityReader.setCustomQuality(evaluator, label);
        }

        @Override
        public void setFormats(Object evaluator, Object[] formats) {
            QualityReader.setTrackFormats(evaluator, formats);
        }
    };

    static volatile Evaluator access = PATCHED;

    /** Whether the patch is in this build, when a test says so instead of {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean inBuildForTests;

    /** The quality a test chooses instead of the saved one. The switch is still asked. */
    @Nullable
    static volatile PlaybackQuality qualityForTests;

    /** How many choices this made, for the log. */
    private static final AtomicInteger choices = new AtomicInteger();

    /** The evaluators this kept to a track, weakly, so a finished video's goes when Instagram drops it. */
    private static final Map<Object, Pin> pins = Collections.synchronizedMap(new WeakHashMap<>());

    /** Each evaluator's whole track group, from a choice made before it kept any tracks until its first choice takes it; weakly too. */
    private static final Map<Object, Object[]> groups = Collections.synchronizedMap(new WeakHashMap<>());

    /** The quality the last step down took, 0 before any, and when, on the {@link #choosing} clock. */
    private static int heldQuality;
    private static long heldAtMs;

    /** When a choice last came for any video this kept to a track, on the {@link #choosing} clock; -1 before any. */
    private static volatile long lastChoiceMs = -1;

    /**
     * Whether the last choice judged for any video showed its rung keeping up, with no step down
     * since; false before any. A video that hasn't played and gets no choice while that holds is
     * one Instagram made ready ahead, or loaded ahead to its budget, not one that can't start.
     */
    private static volatile boolean keptUp;

    /** A track this kept an evaluator to, and what the evaluator's last choice saw. */
    private static final class Pin {
        /** The label of the rung kept now. */
        String label;
        /** The label the chosen quality plays, which a step up climbs back to and never past. */
        final String wanted;
        /** False for data saver's lowest rung, which stays, and while the step-down switch is off. */
        final boolean stepsDown;
        boolean played;
        int behind;
        /** Choices well ahead since the video last stalled, was seeked or changed rung. */
        int ahead;
        /** The quality of the rung the last step up took; 0 before any. */
        int climbed;
        /** The lowest rung this video climbed back to and fell behind on again, which a step up stays under; 0 before any. */
        int fellBackAt;
        /** Whether the position ever moved or was past 0:00, after which a wait is a stall for {@link #fallingBehind} to judge. */
        boolean started;
        /** Whether a {@link #waited} check is due on the main thread. */
        boolean checking;
        /** Whether the kept rung is one a {@link #waited} check took and no choice has asked for yet. */
        boolean checkTook;
        /** When the video started or last changed rung, on the {@link #choosing} clock. */
        long changedAtMs;
        /** When a choice first asked for the kept rung: the one that changed it, or the next one. -1 until then. */
        long askedAtMs = -1;
        long atMs = -1;
        long positionUs;
        long bufferedUs;

        Pin(String label, String wanted, boolean stepsDown, long nowMs) {
            this.label = label;
            this.wanted = wanted;
            this.stepsDown = stepsDown;
            this.changedAtMs = nowMs;
        }

        /**
         * Whether the video still waits at its start for the kept rung (#934): it has never played,
         * less than {@link #LOW_BUFFER_US} is buffered, and {@link #FIRST_FRAMES_MS} went by since a
         * choice asked for the rung. A video no choice has asked about since its start counts from
         * the start, while no other video was asked about since either: Instagram makes the next
         * reels ready ahead while one loads, and asks about those only once they play. Neither
         * counts while the last choice judged kept up (#761). A reel that loaded whole, a photo or
         * a paused video brings no choice, and 460 loads a video it made ready ahead only up to a
         * budget before it plays, then asks nothing more: the choice that asked for its first chunk
         * is the last until a swipe, on a fast connection as on any. A rung the check took waits for
         * the next choice, which comes once the last rung's chunk is in.
         */
        boolean waitingToStart(long nowMs) {
            if (started || checkTook || bufferedUs >= LOW_BUFFER_US || keptUp) return false;
            if (askedAtMs >= 0) return nowMs - askedAtMs >= FIRST_FRAMES_MS;
            return nowMs - changedAtMs >= FIRST_FRAMES_MS && lastChoiceMs < changedAtMs;
        }

        /** How long until a video that hasn't started, with little buffered, could be {@link #waitingToStart}; 0 for one not waiting, or due now. */
        long dueInMs(long nowMs) {
            if (started || checkTook || bufferedUs >= LOW_BUFFER_US) return 0;
            return Math.max(0, (askedAtMs >= 0 ? askedAtMs : changedAtMs) + FIRST_FRAMES_MS - nowMs);
        }

        /**
         * Whether the kept rung has loaded well ahead long enough to try the one above: {@link
         * #AHEAD_TO_STEP_UP} choices that each loaded {@link #AHEAD_BY} times the time they took or
         * kept up with {@link #STEADY_BUFFER_US} buffered, with no stall or seek between, at least
         * {@link #STEP_UP_AFTER_MS} after the video started or changed rung, and at least {@link
         * #LOW_BUFFER_US} buffered now.
         */
        boolean wellAhead(long bufferedUs, long nowMs) {
            return ahead >= AHEAD_TO_STEP_UP && nowMs - changedAtMs >= STEP_UP_AFTER_MS && bufferedUs >= LOW_BUFFER_US;
        }

        /** Notes a change to the rung with [label] at [nowMs], after which the counts start over. */
        void changed(String label, long nowMs) {
            this.label = label;
            behind = 0;
            ahead = 0;
            changedAtMs = nowMs;
            askedAtMs = nowMs;
        }

        /**
         * Notes a choice at [nowMs] and answers whether the kept track has fallen behind: the video
         * has played since it started or last stepped down, less than {@link #LOW_BUFFER_US} is buffered, and for {@link #BEHIND_IN_A_ROW}
         * choices in a row loaded short of the time it took by more than {@link #KEEP_UP_SLACK_US}.
         * A choice that loaded under half the time it took is a video already stalling, and counts for
         * the whole row. A position that went back, or moved further than the time allows, is a seek
         * or a loop and starts the count over. A video still {@link #waitingToStart} has fallen
         * behind too.
         *
         * <p>It also counts the choices well ahead toward {@link #wellAhead}. A video held up or
         * paused, its position short of the time, starts that count over too. A gap where Instagram
         * stopped loading with enough buffered and the video played on is neither.
         */
        boolean fallingBehind(long positionUs, long bufferedUs, long nowMs) {
            long lastMs = atMs;
            long lastPositionUs = this.positionUs;
            long lastBufferedUs = this.bufferedUs;
            atMs = nowMs;
            if (askedAtMs < 0) askedAtMs = nowMs;
            checkTook = false;
            this.positionUs = positionUs;
            this.bufferedUs = bufferedUs;
            if (lastMs < 0) {
                // Videos start at 0:00, so a first choice past it comes from one already playing.
                if (positionUs > 0) started = true;
                return false;
            }
            long tookUs = (nowMs - lastMs) * 1000L;
            long playedUs = positionUs - lastPositionUs;
            if (playedUs < 0 || playedUs > tookUs + SEEK_SLACK_US) {
                behind = 0;
                ahead = 0;
                return false;
            }
            if (playedUs > 0) {
                played = true;
                started = true;
            }
            long loadedUs = playedUs + bufferedUs - lastBufferedUs;
            boolean fellShort = played && bufferedUs < LOW_BUFFER_US && loadedUs + KEEP_UP_SLACK_US < tookUs;
            if (played) keptUp = !fellShort;
            behind = !fellShort ? 0 : loadedUs * 2 < tookUs ? BEHIND_IN_A_ROW : behind + 1;
            if (playedUs + KEEP_UP_SLACK_US < tookUs) {
                ahead = 0;
            } else if (played && tookUs > 0 && (loadedUs >= AHEAD_BY * tookUs
                    || (bufferedUs >= STEADY_BUFFER_US && loadedUs + KEEP_UP_SLACK_US >= tookUs))) {
                ahead++;
            }
            return behind >= BEHIND_IN_A_ROW || waitingToStart(nowMs);
        }
    }

    private QualityChoice() {
    }

    /** Whether this build carries the patch. */
    static boolean inBuild() {
        Boolean forced = inBuildForTests;
        return forced != null ? forced : SettingsStatus.defaultPlaybackQuality();
    }

    /**
     * The quality new videos start at: the chosen one while the patch is in, the settings are ready
     * and the switch is on, which a pause answers off. Null for Instagram's own choice.
     */
    @Nullable
    private static PlaybackQuality chosen() {
        if (!inBuild() || !Utils.settingsReady() || !Settings.DEFAULT_PLAYBACK_QUALITY.get()) return null;
        PlaybackQuality forced = qualityForTests;
        PlaybackQuality quality = forced != null ? forced : Settings.PLAYBACK_QUALITY.get();
        return quality == null || quality == PlaybackQuality.AUTO ? null : quality;
    }

    /**
     * Injection point, in the choice of a track of Instagram's DASH format evaluator, right after the
     * evaluator keeps the tracks of its first choice, which happens once for each evaluator. Hands
     * the evaluator's custom-quality setter the label the chosen quality plays, unless the
     * evaluator already keeps to a track. Never throws.
     */
    public static void firstChoice(@Nullable Object evaluator) {
        starting(evaluator, SystemClock.elapsedRealtime());
    }

    /** {@link #firstChoice} at [nowMs], for tests to pass the clock. */
    static void starting(@Nullable Object evaluator, long nowMs) {
        try {
            if (evaluator == null) return;
            Object[] group = groups.remove(evaluator);
            if (!inBuild()) return;
            HookStatus.invoked(FAMILY);
            // Data saver wins while it's saving, whatever this patch's own switch and list say.
            boolean saving = DataSaver.saving();
            PlaybackQuality quality = saving ? PlaybackQuality.DATA_SAVER : chosen();
            if (quality == null || access.customTrack(evaluator) != null) return;
            Object[] kept = access.formats(evaluator);
            List<String> first = labels(kept);
            // The whole group, when it's this evaluator's: it holds each track the first choice kept.
            Object[] whole = holdsAll(group, kept) ? group : null;
            List<String> labels = whole != null ? labels(whole) : first;
            String wanted = quality.pick(labels);
            if (wanted == null) return;
            // Asked only once a quality was found, so the settings are ready.
            boolean stepsDown = !saving && Settings.PLAYBACK_QUALITY_STEPS_DOWN.get();
            int held = stepsDown ? heldUnder(nowMs) : 0;
            String picked = held > 0 && PlaybackQuality.qualityOf(wanted) > held ? PlaybackQuality.atMost(labels, held) : wanted;
            // Only a rung the first choice lacks needs the whole group, which a step up climbs in too.
            boolean widened = !first.contains(wanted);
            if (widened) access.setFormats(evaluator, whole);
            access.setCustomQuality(evaluator, picked);
            if (access.customTrack(evaluator) == null) {
                if (widened) access.setFormats(evaluator, kept);
                // The setter looks the label up the way formatLabel reads it, so this is a stub
                // that reads something else.
                HookStatus.missingMember(FAMILY, "track kept by", "the custom-quality setter", "label");
                return;
            }
            HookStatus.bound(FAMILY, "labelled tracks");
            HookStatus.counted(FAMILY, APPLIED);
            Pin pin = new Pin(picked, wanted, stepsDown, nowMs);
            pins.put(evaluator, pin);
            if (stepsDown) {
                synchronized (pin) {
                    checkLater(evaluator, pin, nowMs);
                }
            }
            if (saving) DataSaver.countVideo();
            log(quality.fileValue + " started a video at " + picked + fpsOf(whole != null ? whole : kept, picked)
                    + " of " + String.join(", ", labels)
                    + (picked.equals(wanted) ? "" : ", held under " + held + "p since a step down")
                    + (widened ? ", where Instagram's first choice had only "
                            + (first.isEmpty() ? "no labelled track" : String.join(", ", first)) : "")
                    + ".");
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "first choice", failure);
        }
    }

    /**
     * Injection point, at the top of the same choice, every time the evaluator chooses a track. The
     * range form hands over all of the choice's parameters at once, so the ones between the evaluator
     * and the last three longs come along unread but for [arg8], the whole track group, which the
     * choice has kept the tracks it chooses among from (#761). Of those longs, the first is the
     * playback position and the second how much is buffered, both in microseconds. Never throws.
     */
    public static void eachChoice(@Nullable Object evaluator, Object arg1, Object arg2, Object arg3, Object arg4,
            Object arg5, Object arg6, Object arg7, Object arg8, float arg9,
            long positionUs, long bufferedUs, long arg12) {
        if (evaluator == null) return;
        if (arg8 instanceof Object[]) offered(evaluator, (Object[]) arg8);
        if (pins.isEmpty()) return;
        choosing(evaluator, positionUs, bufferedUs, SystemClock.elapsedRealtime());
    }

    /**
     * Keeps [group], the whole track group a choice is handed, for {@link #firstChoice} to pick
     * from, while [evaluator] has kept no tracks of its own yet: that's the first choice, before it
     * keeps them. Never throws.
     */
    private static void offered(Object evaluator, Object[] group) {
        try {
            if (access.formats(evaluator) == null) groups.put(evaluator, group);
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "each choice", failure);
        }
    }

    /** Whether [group] holds every track of [kept], the same tracks and not ones alike; false when either is missing. */
    private static boolean holdsAll(@Nullable Object[] group, @Nullable Object[] kept) {
        if (group == null || kept == null) return false;
        for (Object track : kept) {
            if (track == null) continue;
            boolean found = false;
            for (Object offered : group) {
                if (offered == track) {
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        return true;
    }

    /** {@link #eachChoice} at [nowMs], for tests to pass the clock. */
    static void choosing(Object evaluator, long positionUs, long bufferedUs, long nowMs) {
        try {
            Pin pin = pins.get(evaluator);
            if (pin == null) return;
            lastChoiceMs = nowMs;
            if (!pin.stepsDown) return;
            synchronized (pin) {
                if (pin.fallingBehind(positionUs, bufferedUs, nowMs)) {
                    stepDown(evaluator, pin, positionUs, bufferedUs, nowMs);
                } else if (pin.wellAhead(bufferedUs, nowMs)) {
                    stepUp(evaluator, pin, positionUs, bufferedUs, nowMs);
                }
                // No choice comes while the chunk this one asked for loads, so the main thread looks.
                checkLater(evaluator, pin, nowMs);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "each choice", failure);
        }
    }

    /**
     * The main thread's check once a video that hasn't played has waited {@link #FIRST_FRAMES_MS}
     * since it started or a choice asked for its rung: the rung below for a video still {@link
     * Pin#waitingToStart} (#934). Never throws.
     */
    static void waited(Object evaluator, long nowMs) {
        try {
            Pin pin = pins.get(evaluator);
            if (pin == null || !pin.stepsDown) return;
            synchronized (pin) {
                pin.checking = false;
                if (pin.waitingToStart(nowMs)) {
                    // No choice has asked for the rung below yet: the next one does, once the chunk still loading is in.
                    if (stepDown(evaluator, pin, pin.positionUs, pin.bufferedUs, nowMs)) {
                        pin.askedAtMs = -1;
                        pin.checkTook = true;
                    }
                } else {
                    checkLater(evaluator, pin, nowMs);
                }
            }
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "start check", failure);
        }
    }

    /**
     * Has the main thread run {@link #waited} for [evaluator] when [pin], a video that hasn't
     * played, is due to be waiting to start, unless a check is due already, the video isn't waiting,
     * or Instagram drops it first.
     */
    private static void checkLater(Object evaluator, Pin pin, long nowMs) {
        long dueInMs = pin.dueInMs(nowMs);
        if (pin.checking || dueInMs <= 0) return;
        pin.checking = true;
        WeakReference<Object> held = new WeakReference<>(evaluator);
        Utils.runOnMainThreadDelayed(() -> {
            Object waiting = held.get();
            if (waiting != null) waited(waiting, SystemClock.elapsedRealtime());
        }, dueInMs);
    }

    /**
     * Keeps [pin]'s evaluator to the rung below, when there's one, and holds new videos under it.
     * Answers whether it did.
     */
    private static boolean stepDown(Object evaluator, Pin pin, long positionUs, long bufferedUs, long nowMs) {
        String from = pin.label;
        String lower = PlaybackQuality.below(labels(access.formats(evaluator)), from);
        if (lower == null) return false;
        access.setCustomQuality(evaluator, lower);
        if (access.customTrack(evaluator) == null) {
            access.setCustomQuality(evaluator, from);
            HookStatus.missingMember(FAMILY, "track kept by", "the custom-quality setter", "lower label");
            return false;
        }
        // A video that has never played steps down only while it waits to start; the log says how long.
        long waitedMs = pin.started ? -1 : nowMs - pin.changedAtMs;
        pin.changed(lower, nowMs);
        // A rung this video climbed back to and fell behind on again is out of reach for the rest of it.
        int fell = PlaybackQuality.qualityOf(from);
        if (fell == pin.climbed) pin.fellBackAt = pin.fellBackAt > 0 ? Math.min(pin.fellBackAt, fell) : fell;
        // Instagram chooses again at once for the new rung while the video still waits, so
        // it's judged only once it plays again.
        pin.played = false;
        keptUp = false;
        hold(PlaybackQuality.qualityOf(lower), nowMs);
        HookStatus.counted(FAMILY, STEPPED_DOWN);
        Logger.diagnosticDebug(DiagnosticCategory.OTHER, SOURCE, () -> PREFIX + "stepped " + from + " down to "
                + lower + " with " + bufferedUs / 1000 + " ms buffered at " + positionUs / 1000 + " ms"
                + (waitedMs < 0 ? "." : ", " + waitedMs + " ms without playing."));
        return true;
    }

    /**
     * Keeps [pin]'s evaluator to the rung above, no higher than the chosen one and under any rung it
     * climbed to and fell behind on again, and lets new videos start that high too.
     */
    private static void stepUp(Object evaluator, Pin pin, long positionUs, long bufferedUs, long nowMs) {
        // Counted afresh either way, so a video with nothing above doesn't look again each choice.
        pin.ahead = 0;
        int ceiling = PlaybackQuality.qualityOf(pin.wanted);
        if (pin.fellBackAt > 0) ceiling = Math.min(ceiling, pin.fellBackAt - 1);
        String from = pin.label;
        String higher = PlaybackQuality.above(labels(access.formats(evaluator)), from, ceiling);
        if (higher == null) return;
        access.setCustomQuality(evaluator, higher);
        if (access.customTrack(evaluator) == null) {
            access.setCustomQuality(evaluator, from);
            HookStatus.missingMember(FAMILY, "track kept by", "the custom-quality setter", "higher label");
            return;
        }
        pin.changed(higher, nowMs);
        pin.climbed = PlaybackQuality.qualityOf(higher);
        lift(pin.climbed);
        HookStatus.counted(FAMILY, STEPPED_UP);
        Logger.diagnosticDebug(DiagnosticCategory.OTHER, SOURCE, () -> PREFIX + "stepped " + from + " back up to "
                + higher + " with " + bufferedUs / 1000 + " ms buffered at " + positionUs / 1000 + " ms.");
    }

    /** Notes a step down to [quality] at [nowMs]; one still held keeps the lower of the two. */
    private static synchronized void hold(int quality, long nowMs) {
        heldQuality = heldUnder(nowMs) > 0 ? Math.min(heldQuality, quality) : quality;
        heldAtMs = nowMs;
    }

    /** Raises a hold under [quality] to it, since a video just kept up there; the hold ends when it would have. */
    private static synchronized void lift(int quality) {
        if (heldQuality > 0 && quality > heldQuality) heldQuality = quality;
    }

    /** The quality new videos start no higher than at [nowMs], or 0 when no step down is that recent. */
    private static synchronized int heldUnder(long nowMs) {
        return heldQuality > 0 && nowMs - heldAtMs < HELD_DOWN_MS ? heldQuality : 0;
    }

    /** The quality labels of [formats], leaving out the tracks that have none. */
    private static List<String> labels(@Nullable Object[] formats) {
        List<String> labels = new ArrayList<>();
        if (formats == null) return labels;
        for (Object format : formats) {
            if (format == null) continue;
            String label = access.label(format);
            if (PlaybackQuality.qualityOf(label) > 0) labels.add(label);
        }
        return labels;
    }

    /**
     * The frame rate of the track labelled [label] among [formats], as " at 30 fps" for the log, or
     * "" when no track has that label or its text gives none (#761).
     */
    static String fpsOf(@Nullable Object[] formats, String label) {
        if (formats == null) return "";
        for (Object format : formats) {
            if (format == null || !label.equals(access.label(format))) continue;
            float fps = frameRate(String.valueOf(format));
            if (fps <= 0) return "";
            return " at " + (fps == Math.rint(fps) ? String.valueOf((int) fps) : String.format(Locale.US, "%.2f", fps)) + " fps";
        }
        return "";
    }

    /**
     * The frame rate in a track's text, or -1 when the text holds none. Instagram's tracks are
     * media3 Formats, whose text reads "Format(id, label, ..., language, [width, height, frameRate,
     * colorInfo], [channels, sampleRate])", with -1.0 for a frame rate the manifest didn't give.
     */
    static float frameRate(@Nullable String text) {
        if (text == null || !text.startsWith("Format(")) return -1;
        int open = text.indexOf(", [");
        int close = open < 0 ? -1 : text.indexOf(']', open);
        if (close < 0) return -1;
        String[] video = text.substring(open + 3, close).split(", ");
        if (video.length < 3) return -1;
        try {
            return Float.parseFloat(video[2]);
        } catch (NumberFormatException notANumber) {
            return -1;
        }
    }

    /** One line per choice for the first {@link #LOGGED_ONE_BY_ONE}, then one per {@link #SUMMED_UP_BY}. */
    private static void log(String line) {
        int count = choices.incrementAndGet();
        if (count <= LOGGED_ONE_BY_ONE) {
            Logger.diagnosticDebug(DiagnosticCategory.OTHER, SOURCE, () -> PREFIX + line);
        } else if (count % SUMMED_UP_BY == 0) {
            Logger.diagnosticDebug(DiagnosticCategory.OTHER, SOURCE,
                    () -> PREFIX + count + " videos so far. The last one: " + line);
        }
    }

    /** Forgets the line count, the kept tracks and the last step down, as a new process would. */
    static synchronized void forget() {
        choices.set(0);
        pins.clear();
        groups.clear();
        heldQuality = 0;
        heldAtMs = 0;
        lastChoiceMs = -1;
        keptUp = false;
    }
}
