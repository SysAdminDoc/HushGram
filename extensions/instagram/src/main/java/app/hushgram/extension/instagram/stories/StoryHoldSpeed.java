/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.view.View;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Hold for 2x on video stories (#967): a press and hold on a video story plays it at twice its speed
 * for as long as the finger stays down, instead of pausing it, and letting go puts the speed back.
 *
 * <p>The Speed button on stories patch puts the hooks in the story viewer's hold handler, the one
 * that pauses a story with the reason "long_pressed" and hides its controls. Right before that pause
 * the handler hands over the story ({@link #story}) and asks {@link #speeds}: true skips the pause,
 * after the story's player was set to 2x through the same setter the speed button uses. The handler
 * then sets up its video scrubber, which seeks a video back to where the hold started once the finger
 * lifts; {@link #scrubber} answers no media type while a hold plays fast, so the handler skips it as
 * it does for a photo, and the time played at 2x stays played. The handler's finger-up method calls
 * {@link #released} first, which puts back the speed the story played at before: the speed button's
 * kept speed while that's on, else normal speed. The controls hide and come back as they do for any
 * hold.
 *
 * <p>Only at the sides, a switch under it, plays a hold at 2x only when it starts on the left or right
 * third of the story, and leaves a hold on the middle third to Instagram, which pauses. The handler
 * gets the finger's place on the screen as its first argument and hands it to {@link #touched} as it
 * starts; {@link #speeds} reads it against the viewer's view, the way a tap on a story's middle is
 * told apart ({@link StoryTaps#middle}). The thirds don't change with the layout direction. A place
 * or a view it can't read plays at 2x, as without the switch.
 *
 * <p>Photo stories and ads, the switch off, HushGram paused, or a speed that didn't reach the player
 * all leave the hold as Instagram has it: the story pauses. Nothing here throws into Instagram.
 */
public final class StoryHoldSpeed {
    /** How fast a held video story plays. */
    static final float FAST = 2f;

    /** Counted under the patch's name for each hold that played a video story at 2x. */
    static final String SPED = "holds played at 2x";

    /** Counted under the patch's name for each hold Only at the sides left to Instagram's pause. */
    static final String LEFT_MIDDLE = "holds in the middle left to Instagram";

    private static final String FAMILY = FamilyNames.STORY_SPEED;

    /** What this class reads from a story and does to the viewer. {@link #PATCHED} is the patch's; tests stand in. */
    interface Access {
        /** Whether the story is a video. */
        boolean video(Object item);

        /** Whether the story is an ad. */
        boolean ad(Object item);

        /** Sets the speed of the video the viewer plays. True once it reached the player. */
        boolean setSpeed(Object viewer, float speed);

        /** The viewer's view, the story's width on the screen, or null. */
        @Nullable
        View view(Object viewer);
    }

    static final Access PATCHED = new Access() {
        @Override
        public boolean video(Object item) {
            return StoryHoldSpeedReader.video(item);
        }

        @Override
        public boolean ad(Object item) {
            return StorySpeedReader.ad(item);
        }

        @Override
        public boolean setSpeed(Object viewer, float speed) {
            return StorySpeedReader.setSpeed(viewer, speed);
        }

        @Nullable
        @Override
        public View view(Object viewer) {
            return StoryHoldSpeedReader.view(viewer);
        }
    };

    static volatile Access access = PATCHED;

    /** The story the hold handler is about to pause, handed over right before it asks {@link #speeds}. */
    private static volatile WeakReference<Object> held = new WeakReference<>(null);

    /** Where on the screen, left to right, the finger of the hold the handler started on is. NaN for none. */
    private static volatile float heldAt = Float.NaN;

    /** The viewer a hold is playing fast in, while one is. */
    private static volatile WeakReference<Object> fastIn = new WeakReference<>(null);

    /** Whether a hold is playing a story at 2x now. */
    private static volatile boolean fast;

    private StoryHoldSpeed() {
    }

    /**
     * Injected first thing in the hold handler, with its first argument: where the finger is across
     * the screen, in pixels. Read at the start, before the handler can reuse the register. Never throws.
     */
    public static void touched(float x) {
        heldAt = x;
    }

    /** Injected right before the hold handler's pause: the story held. Never throws. */
    public static void story(@Nullable Object item) {
        try {
            held = new WeakReference<>(item);
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "held story", failure);
        }
    }

    /**
     * Injected right before the hold handler's pause, with the viewer. True plays the story handed to
     * {@link #story} at 2x and skips the pause. False, the story pauses as Instagram has it: the
     * switch off, HushGram paused, a photo, an ad, no story handed over, a hold on the middle third
     * with Only at the sides on, or a speed the player didn't take. Never throws.
     */
    public static boolean speeds(@Nullable Object viewer) {
        Object item = held.get();
        held = new WeakReference<>(null);
        float x = heldAt;
        heldAt = Float.NaN;
        try {
            HookStatus.invoked(FAMILY);
            // A hold whose finger-up never came gets its speed back before anything else.
            if (fast) putBack();
            if (viewer == null || item == null || !on()) return false;
            Access reader = access;
            if (!reader.video(item) || reader.ad(item)) return false;
            if (sidesOnly() && inMiddle(reader.view(viewer), x)) {
                HookStatus.counted(FAMILY, LEFT_MIDDLE);
                Logger.printDebug(() -> "Story held in the middle: left to Instagram");
                return false;
            }
            if (!reader.setSpeed(viewer, FAST)) return false;
            fastIn = new WeakReference<>(viewer);
            fast = true;
            HookStatus.counted(FAMILY, SPED);
            Logger.printDebug(() -> "Story held: playing at " + FAST + "x until it's let go");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "story hold", failure);
            return false;
        }
    }

    /**
     * Injected where the hold handler reads the story's media type to set up its video scrubber: no
     * type while a hold plays fast, so the scrubber isn't set up and letting go doesn't seek back,
     * else [type] as it was. Never throws.
     */
    @Nullable
    public static Object scrubber(@Nullable Object type) {
        try {
            return fast ? null : type;
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "story hold scrubber", failure);
            return type;
        }
    }

    /** Injected first thing when a finger lifts off a story: a hold playing fast gets its speed back. Never throws. */
    public static void released() {
        try {
            if (fast) putBack();
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "story hold release", failure);
        }
    }

    /** Puts back the speed the story played at before the hold: the speed button's kept speed, else normal. */
    private static void putBack() {
        fast = false;
        Object viewer = fastIn.get();
        fastIn = new WeakReference<>(null);
        if (viewer == null) return;
        float speed = StorySpeed.wanted() ? StorySpeed.current() : StorySpeed.NORMAL;
        boolean set = access.setSpeed(viewer, speed);
        Logger.printDebug(() -> "Story let go: " + (set ? "back to " + speed + "x" : "the player was gone"));
    }

    /** Whether a hold plays a video story fast: the switch on, HushGram not paused, the settings read. */
    static boolean on() {
        return Utils.settingsReady() && Settings.HOLD_STORY_FAST.get();
    }

    /** Whether only a hold on a story's left or right third plays at 2x: Hold for 2x on, and Only at the sides. */
    static boolean sidesOnly() {
        return on() && Settings.HOLD_STORY_FAST_SIDES.get();
    }

    /**
     * Whether a hold [x] pixels across the screen is on the middle third of [view], the story, the
     * thirds' own edges included. False when either isn't known, so the hold plays at 2x.
     */
    static boolean inMiddle(@Nullable View view, float x) {
        return view != null && !Float.isNaN(x) && StoryTaps.middle(view, x);
    }

    /** For tests: forgets a held story and a hold playing fast, and puts the patch's access back. */
    static void resetForTests() {
        held = new WeakReference<>(null);
        heldAt = Float.NaN;
        fastIn = new WeakReference<>(null);
        fast = false;
        access = PATCHED;
    }
}
