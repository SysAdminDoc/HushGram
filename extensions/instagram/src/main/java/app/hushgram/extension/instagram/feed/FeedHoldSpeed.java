/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Hold for 2x on feed videos" patch (#552).
 *
 * <p>Instagram 454 already plays a feed video at twice its speed while a finger holds it, behind
 * server flags it reads in the feed's press entry, where a press held past the hold delay goes: one
 * for the whole thing, one for each kind of post, one for the speed-up and one for a carousel's. Two
 * more say where a hold counts, a strip along each side that is either a fixed width or a share of
 * the video's width. A hold anywhere else, or with the flags off, opens the post in Reels. The patch
 * answers each yes through {@link #fast(int)}, the fixed width through {@link #fixedStrip(int)} and
 * the share through {@link #strip(double)}: half the width from each side, so the whole video counts.
 * The lift is Instagram's own release, which puts the speed back.
 *
 * <p>Keep 2x after you let go (#552) keeps that speed past the lift. Instagram keeps one flag per feed
 * that says its video plays fast, and puts the speed back through one reset that clears it, which
 * both the press entry and the release call. The release asks {@link #lifted} before its reset, and
 * a yes skips it: the video goes on at 2x and the lift counts as a fast one, so it doesn't open
 * Reels. The patch still puts the post's 2x look to rest, the part of the reset that brings the
 * name over the video back and takes the time off. The next held press resets the speed as it always does and plays fast again, and its lift
 * lets the speed go back. The press entry tells {@link #pressed} before its reset, so a kept flag
 * Instagram has cleared since, because the video went off the screen, isn't taken for a kept one.
 * A kept video can also leave while still bound, which clears nothing, so the release hands the lift
 * the feed item it ends on, and a lift on another video than the kept one is that video's first lift
 * (#552, 12-06: only the second hold on the next video kept 2x).
 *
 * <p>Show 2x after you let go (#860) puts HushGram's own 2x label across the top of a video a lift keeps at 2x,
 * through {@link #keptLabel}, since Instagram's hold look on 457 hides the name over the video and shows the seek
 * bar but no 2x label anywhere. The lift also asks {@link #showsKept}, and a yes hands the post the hold state the
 * press entry hands it, in place of the resting one, so the video looks the way it did while held. Instagram's
 * speed reset tells {@link #speedReset} first thing, which takes the label off whatever put the speed back: the
 * next held press, the video leaving the screen or the feed going away.
 *
 * <p>Only after a long hold (#552) keeps the speed only past a hold that played at 2x for
 * {@link #LONG_HOLD_MS}, timed from that press entry, so a quick hold to peek at 2x goes back to
 * normal on the lift.
 *
 * <p>Keep the name while you hold (#552) keeps the post's look through the hold. Once the press
 * entry has the video at 2x, it hands the post its hold state, which hides the name over the video
 * and shows Instagram's 2x and time labels. The patch asks {@link #keepsLook} first, and a yes hands
 * it the resting state instead, so only the speed changes.
 *
 * <p>Hold the middle to pause it (#639) narrows the strips to a third each ({@link #SIDE_STRIP}), so a hold
 * on the left or right third plays at 2x, and {@link FeedTapPause#pressed} takes a hold on the middle third
 * before Instagram sees it: the video pauses while the finger stays down and plays again as it lifts.
 */
public final class FeedHoldSpeed {
    /** Each side's strip as a share of the video's width: half, so a hold anywhere on it counts. */
    static final double STRIP = 0.5d;

    /**
     * Each side's strip with Hold the middle to pause it on (#639): a third, so only a hold on the left or right third
     * plays at 2x, and the middle third is left to {@link FeedTapPause#pressed}, which pauses the video while it's held.
     */
    static final double SIDE_STRIP = 1d / 3d;

    /** Whether a test says this build has the Tap a feed video to pause it patch, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean tapPauseInBuildForTests;

    /** What {@link HookStatus} counts: lifts that kept a feed video at 2x, and lifts after one that let it go back. */
    static final String KEPT = "feed videos kept at 2x";
    static final String LET_GO = "feed videos back to normal speed";

    /** Lifts on another feed video while one was kept at 2x, each that video's first lift (#552). */
    static final String NEXT_VIDEO = "first lifts on the next feed video while one was kept at 2x";

    private static final String HOOK = "feed hold for 2x flag";
    private static final String LOCK_HOOK = "feed 2x lock";

    /** Lifts that went back to normal speed because Only after a long hold wanted a longer hold. */
    static final String SHORT = "short feed holds back to normal speed";

    /** Holds that kept the post's look, the name over the video included, for Keep the name while you hold. */
    static final String LOOK_KEPT = "feed holds that kept the name";

    /** Lifts that kept a feed video at 2x and put HushGram's 2x label on it, for Show 2x after you let go. */
    static final String BADGE_SHOWN = "feed videos showing 2x after the lift";

    /** Lifts that kept a feed video at 2x and left it in Instagram's hold look, for Show 2x after you let go. */
    static final String LOOK_HELD = "kept feed videos left in the hold look";

    /** 2x labels a speed reset took off a feed video. */
    static final String LABEL_OFF = "2x labels taken off feed videos";

    /** Where this class's diagnostic lines come from, as the log tag shows it. */
    private static final String SOURCE = "FeedHoldSpeed";

    /** The 2x labels up, by the flag of the feed whose video wears one, guarded by {@link #KEPT_FLAGS}. */
    private static final Map<AtomicBoolean, Label> LABELS = new WeakHashMap<>();

    /** Whether a label may be up, so a reset with none to take off returns at once. */
    private static volatile boolean labelsUp;

    /**
     * How long a hold plays at 2x before Only after a long hold keeps it (#552). The press entry comes
     * after Instagram's hold delay, so with that it's about 3 seconds of finger on the video.
     */
    static final long LONG_HOLD_MS = 2500L;

    /**
     * The flags a lift has kept at 2x, each with the video it kept there (weakly), or none where the build hands none.
     * Weak, so a feed that goes away takes its flag with it.
     */
    private static final Map<AtomicBoolean, WeakReference<Object>> KEPT_FLAGS = new WeakHashMap<>();

    /** When each feed's held press last started, by its flag, guarded by {@link #KEPT_FLAGS}. */
    private static final Map<AtomicBoolean, Long> PRESSED_AT = new WeakHashMap<>();

    /** The clock a hold is timed by; a test steps its own. */
    static volatile LongSupplier clock = SystemClock::uptimeMillis;

    /** Whether a test says this build has the patch, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean inBuildForTests;

    private FeedHoldSpeed() {
    }

    /**
     * Whether a held feed video plays fast: yes while the switch is on, otherwise Instagram's answer
     * ({@code answer} nonzero for yes). Never throws.
     */
    public static boolean fast(int answer) {
        boolean instagram = answer != 0;
        try {
            HookStatus.invoked(FamilyNames.FEED_HOLD_FAST);
            return instagram || on();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HOLD_FAST, HOOK, failure);
            return instagram;
        }
    }

    /**
     * Whether the strip along each side is a fixed width: no while the switch is on, so
     * {@link #strip(double)} sets it, otherwise Instagram's answer. Never throws.
     */
    public static boolean fixedStrip(int answer) {
        boolean instagram = answer != 0;
        try {
            HookStatus.invoked(FamilyNames.FEED_HOLD_FAST);
            return instagram && !on();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HOLD_FAST, HOOK, failure);
            return instagram;
        }
    }

    /**
     * Each side's strip as a share of the video's width: {@link #STRIP} while the switch is on, {@link #SIDE_STRIP}
     * with Hold the middle to pause it on as well, otherwise Instagram's. Never throws.
     */
    public static double strip(double answer) {
        try {
            HookStatus.invoked(FamilyNames.FEED_HOLD_FAST);
            if (!on()) return answer;
            return middlePauses() ? SIDE_STRIP : STRIP;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HOLD_FAST, HOOK, failure);
            return answer;
        }
    }

    /**
     * Told with the feed's fast flag as a held press starts, before Instagram resets the speed for
     * it. A kept flag that's clear again was reset by Instagram on its own, so it's forgotten and
     * this press's lift is a first one. The press's start is noted for Only after a long hold. The hold sets the
     * speed from here, so a speed picked with the speed button on feed videos is forgotten (#976). Never
     * throws.
     */
    public static void pressed(@Nullable AtomicBoolean fast) {
        try {
            HookStatus.invoked(FamilyNames.FEED_HOLD_FAST);
            FeedSpeedButton.held();
            if (fast == null) return;
            synchronized (KEPT_FLAGS) {
                if (!fast.get()) KEPT_FLAGS.remove(fast);
                PRESSED_AT.put(fast, clock.getAsLong());
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HOLD_FAST, LOCK_HOOK, failure);
        }
    }

    /**
     * Whether the lift that ends a held press on {@code video} (the feed item the press stored, or null where the build
     * hands none) keeps the feed video at 2x: yes when the hold sped it up, both switches are on and the speed wasn't
     * already kept from the hold before on the same video, which this lift lets go. A kept video that left without a
     * reset leaves the flag set, so a lift on another video is that video's first (#552). With Only after a long hold
     * on, the hold must also have played at 2x for {@link #LONG_HOLD_MS}. No lets Instagram reset the speed. Never
     * throws.
     */
    public static boolean lifted(@Nullable AtomicBoolean fast, @Nullable Object video) {
        try {
            HookStatus.invoked(FamilyNames.FEED_HOLD_FAST);
            if (fast == null) return false;
            synchronized (KEPT_FLAGS) {
                Long pressedAt = PRESSED_AT.remove(fast);
                if (!fast.get()) {
                    KEPT_FLAGS.remove(fast);
                    log("a lift left the speed to Instagram: the video wasn't playing at 2x");
                    return false;
                }
                if (KEPT_FLAGS.containsKey(fast)) {
                    WeakReference<Object> keptOn = KEPT_FLAGS.remove(fast);
                    if (video == null || keptOn == null || keptOn.get() == video) {
                        HookStatus.counted(FamilyNames.FEED_HOLD_FAST, LET_GO);
                        log("a lift let a feed video kept at 2x go back to normal speed");
                        return false;
                    }
                    HookStatus.counted(FamilyNames.FEED_HOLD_FAST, NEXT_VIDEO);
                    log("a lift on another feed video than the one kept at 2x, which left without a reset, is its first lift");
                }
                if (!keeps()) return false;
                if (longOnly() && (pressedAt == null || clock.getAsLong() - pressedAt < LONG_HOLD_MS)) {
                    HookStatus.counted(FamilyNames.FEED_HOLD_FAST, SHORT);
                    log("a lift let a feed video go back to normal speed: Only after a long hold wants a longer hold");
                    return false;
                }
                KEPT_FLAGS.put(fast, video == null ? null : new WeakReference<>(video));
            }
            HookStatus.counted(FamilyNames.FEED_HOLD_FAST, KEPT);
            log("a lift kept a feed video at 2x");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HOLD_FAST, LOCK_HOOK, failure);
            return false;
        }
    }

    /**
     * Whether a held press that has the feed video at 2x keeps the post's look, the name over the
     * video included: yes with Hold for 2x on feed videos and Keep the name while you hold both on.
     * No lets Instagram show its hold look. Never throws.
     */
    public static boolean keepsLook() {
        try {
            HookStatus.invoked(FamilyNames.FEED_HOLD_FAST);
            if (!on() || !Settings.HOLD_FEED_VIDEO_KEEP_NAME.get()) return false;
            HookStatus.counted(FamilyNames.FEED_HOLD_FAST, LOOK_KEPT);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HOLD_FAST, LOCK_HOOK, failure);
            return false;
        }
    }

    /**
     * Whether a lift that keeps a feed video at 2x hands the post its hold look instead of putting it to rest, so it
     * looks the way it did while held: yes with Hold for 2x on feed videos, Keep 2x after you let go and Show 2x
     * after you let go on, unless Keep the name while you hold kept the resting look through the hold. Never throws.
     */
    public static boolean showsKept() {
        try {
            HookStatus.invoked(FamilyNames.FEED_HOLD_FAST);
            if (!keeps() || !Settings.HOLD_FEED_VIDEO_KEEP_BADGE.get() || Settings.HOLD_FEED_VIDEO_KEEP_NAME.get()) {
                return false;
            }
            HookStatus.counted(FamilyNames.FEED_HOLD_FAST, LOOK_HELD);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HOLD_FAST, LOCK_HOOK, failure);
            return false;
        }
    }

    /**
     * Told the pressed video view and the feed's fast flag on a lift that keeps the video at 2x (#860): puts HushGram's
     * 2x label across the top of the video when {@link #labelDeclined} finds nothing missing, in place of one the
     * feed's flag already has. Logs one line saying it did, over which view, or why it didn't. Never throws.
     */
    public static void keptLabel(@Nullable View video, @Nullable AtomicBoolean fast) {
        try {
            HookStatus.invoked(FamilyNames.FEED_HOLD_FAST);
            String declined = labelDeclined(video, fast);
            if (declined != null) {
                log("no 2x label on a feed video kept at 2x: " + declined);
                return;
            }
            Label label = new Label(video, fast);
            Label before;
            synchronized (KEPT_FLAGS) {
                before = LABELS.put(fast, label);
                labelsUp = true;
            }
            if (before != null) before.takeOff();
            label.putUp();
            HookStatus.counted(FamilyNames.FEED_HOLD_FAST, BADGE_SHOWN);
            String over = video.getClass().getName() + " " + video.getWidth() + "x" + video.getHeight();
            log("2x label shown on a feed video kept at 2x, over " + over);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HOLD_FAST, LOCK_HOOK, failure);
        }
    }

    /**
     * Told the feed's fast flag first thing in Instagram's speed reset, whatever called it: takes off the 2x label the
     * flag's video wears, if any, and logs that it did. Returns at once when no label is up. Never throws.
     */
    public static void speedReset(@Nullable AtomicBoolean fast) {
        if (!labelsUp || fast == null) return;
        try {
            Label label;
            synchronized (KEPT_FLAGS) {
                label = LABELS.remove(fast);
                if (LABELS.isEmpty()) labelsUp = false;
            }
            if (label == null) return;
            label.takeOff();
            HookStatus.counted(FamilyNames.FEED_HOLD_FAST, LABEL_OFF);
            log("2x label taken off a feed video: its speed went back to normal");
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HOLD_FAST, LOCK_HOOK, failure);
        }
    }

    /**
     * A speed was picked with the speed button on feed videos (#976), so the video a kept hold left at 2x plays at
     * that speed now: every 2x label up comes off. Returns at once when no label is up. Never throws.
     */
    static void picked() {
        if (!labelsUp) return;
        try {
            Label[] off;
            synchronized (KEPT_FLAGS) {
                off = LABELS.values().toArray(new Label[0]);
                LABELS.clear();
                labelsUp = false;
            }
            for (Label label : off) {
                if (label == null) continue;
                label.takeOff();
                HookStatus.counted(FamilyNames.FEED_HOLD_FAST, LABEL_OFF);
                log("2x label taken off a feed video: a speed was picked with its speed button");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HOLD_FAST, LOCK_HOOK, failure);
        }
    }

    /** The 2x label the flag's video wears, if one is up. */
    @Nullable
    static Drawable labelFor(AtomicBoolean fast) {
        synchronized (KEPT_FLAGS) {
            return LABELS.get(fast);
        }
    }

    /**
     * Why a lift that kept a feed video at 2x puts no label on it, as the log line says it: a switch off, HushGram
     * paused, no flag, a video that isn't at 2x, no video view or one that isn't on the screen. Null when nothing is
     * missing.
     */
    @Nullable
    static String labelDeclined(@Nullable View video, @Nullable AtomicBoolean fast) {
        if (!on()) return "Hold for 2x on feed videos is off or HushGram is paused";
        if (!Settings.HOLD_FEED_VIDEO_KEEP.get()) return "Keep 2x after you let go is off";
        if (!Settings.HOLD_FEED_VIDEO_KEEP_BADGE.get()) return "Show 2x after you let go is off";
        if (fast == null) return "the feed handed no 2x flag";
        if (!fast.get()) return "the video isn't playing at 2x";
        if (video == null) return "this Instagram build keeps no video view on its 2x controller";
        if (!video.isAttachedToWindow() || video.getWidth() <= 0 || video.getHeight() <= 0) {
            return "the video isn't on the screen";
        }
        return null;
    }

    private static void log(String line) {
        Logger.diagnosticInfo(DiagnosticCategory.FEED_AND_NAVIGATION, SOURCE, () -> line);
    }

    /**
     * HushGram's 2x label (#860): "2x" in white on a dark rounded tag, centered across the video it's on, under the
     * row the name sits in, in that view's overlay. It draws nothing once the feed's flag says the video is back at
     * normal speed, so a label a reset never reached can't show a wrong speed.
     */
    static final class Label extends Drawable implements View.OnLayoutChangeListener {
        static final String TEXT = "2x";

        private final WeakReference<View> host;
        private final WeakReference<AtomicBoolean> flag;
        private final Paint tag = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final float density;

        Label(View host, AtomicBoolean flag) {
            this.host = new WeakReference<>(host);
            this.flag = new WeakReference<>(flag);
            density = Resources.getSystem().getDisplayMetrics().density;
            tag.setColor(0x99000000);
            text.setColor(Color.WHITE);
            text.setTextSize(14f * density);
            text.setTypeface(Typeface.DEFAULT_BOLD);
            text.setTextAlign(Paint.Align.CENTER);
        }

        /** Puts it in its video's overlay, the size of the video, on the main thread. */
        void putUp() {
            View view = host.get();
            if (view == null) return;
            onMain(view, () -> {
                setBounds(0, 0, view.getWidth(), view.getHeight());
                view.getOverlay().add(this);
                view.addOnLayoutChangeListener(this);
            });
        }

        /** Takes it out of its video's overlay, on the main thread. */
        void takeOff() {
            View view = host.get();
            if (view == null) return;
            onMain(view, () -> {
                view.removeOnLayoutChangeListener(this);
                view.getOverlay().remove(this);
            });
        }

        @Override
        public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                   int oldLeft, int oldTop, int oldRight, int oldBottom) {
            setBounds(0, 0, right - left, bottom - top);
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            AtomicBoolean fast = flag.get();
            if (fast == null || !fast.get()) return;
            Rect bounds = getBounds();
            Paint.FontMetrics metrics = text.getFontMetrics();
            float sides = 10f * density;
            float ends = 4f * density;
            float width = text.measureText(TEXT) + 2f * sides;
            float height = (metrics.descent - metrics.ascent) + 2f * ends;
            float middle = bounds.exactCenterX();
            float top = bounds.top + 64f * density;
            box.set(middle - width / 2f, top, middle + width / 2f, top + height);
            canvas.drawRoundRect(box, height / 2f, height / 2f, tag);
            canvas.drawText(TEXT, middle, top + ends - metrics.ascent, text);
        }

        @Override
        public void setAlpha(int alpha) {
            tag.setAlpha(alpha * 0x99 / 0xFF);
            text.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter filter) {
            tag.setColorFilter(filter);
            text.setColorFilter(filter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        private static void onMain(View view, Runnable action) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                action.run();
            } else {
                view.post(action);
            }
        }
    }

    /**
     * Whether a held press on a feed video is Instagram's to speed up: the patch is in and its switch
     * on. {@link FeedTapPause} leaves such a press alone then. Never throws.
     */
    static boolean holding() {
        try {
            Boolean forced = inBuildForTests;
            return (forced != null ? forced : SettingsStatus.feedHoldFast()) && on();
        } catch (Throwable failure) {
            return false;
        }
    }

    private static boolean on() {
        return Utils.settingsReady() && Settings.HOLD_FEED_VIDEO_FAST.get();
    }

    /**
     * Whether a hold on the middle third of a feed video pauses it (#639): Hold for 2x on in a build with it, Hold the
     * middle to pause it on, and the Tap a feed video to pause it patch in the build, whose press hook does the pause.
     * Never throws.
     */
    static boolean middlePauses() {
        try {
            if (!holding() || !Settings.HOLD_FEED_VIDEO_MIDDLE_PAUSES.get()) return false;
            Boolean forced = tapPauseInBuildForTests;
            return forced != null ? forced : SettingsStatus.feedTapPause();
        } catch (Throwable failure) {
            return false;
        }
    }

    private static boolean keeps() {
        return on() && Settings.HOLD_FEED_VIDEO_KEEP.get();
    }

    private static boolean longOnly() {
        return Settings.HOLD_FEED_VIDEO_KEEP_LONG.get();
    }
}
