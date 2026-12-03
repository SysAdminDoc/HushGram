/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.view.View;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.Locale;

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
 * that pauses a story with the reason "long_pressed" and hides its controls. On 457 that pause sits
 * behind a check of the viewer's pager, which answered no on every hold the S22 made, and the finger
 * going down has paused the story already, so the hooks go ahead of that check, not of the pause
 * itself (#967: in front of the pause they were never reached). There the handler hands over the
 * story ({@link #story}) and asks
 * {@link #speeds}: true skips the check and the pause, after the story's player was set to 2x through
 * the same setter the speed button uses and the story was played again through the viewer's own
 * resume. A story is a video when the story's own media type says VIDEO. On 457 a reel shared to a
 * story is a posted story like any other, whose media is a video played by the viewer's video player,
 * so it plays at 2x too and its debug line says video (#967: the kind the handler compares before its
 * scrubber is a live story's, so the old check read every posted video as not a video). The handler
 * sets up its scrubber for a live story only; {@link #scrubber} answers no kind while a hold plays
 * fast, so the handler skips it then. The handler's finger-up method calls {@link #released} first,
 * which puts back the speed the story played at before: the speed button's kept speed while that's
 * on, else normal speed. The controls hide and come back as they do for any hold.
 *
 * <p>Only at the sides, a switch under it, plays a hold at 2x only when it starts on the left or right
 * third of the story, and leaves a hold on the middle third to Instagram, which pauses. The handler
 * gets the finger's place on the screen as its first argument and hands it to {@link #touched} as it
 * starts; {@link #speeds} reads it against the viewer's view, the way a tap on a story's middle is
 * told apart ({@link StoryTaps#middle}). The thirds don't change with the layout direction. A place
 * or a view it can't read plays at 2x, as without the switch.
 *
 * <p>Photo stories and ads, the switch off, HushGram paused, or a speed that didn't reach the player
 * all leave the hold as Instagram has it: the story pauses. With the switch on, each of those holds
 * logs which check left it paused and what the story is (video, photo, ad, or unknown with its media
 * type's name), and the diagnostic report counts them by reason. Nothing here throws into Instagram.
 */
public final class StoryHoldSpeed {
    /** How fast a held video story plays. */
    static final float FAST = 2f;

    /** Counted under the patch's name for each hold that played a video story at 2x. */
    static final String SPED = "holds played at 2x";

    /** Counted under the patch's name for each hold Only at the sides left to Instagram's pause. */
    static final String LEFT_MIDDLE = "holds in the middle left to Instagram";

    /**
     * Why a hold was left paused, each counted under the patch's name as {@link #GAVE_UP} plus the
     * reason, beside {@link #SPED} and {@link #LEFT_MIDDLE} (#967).
     */
    static final String GAVE_UP = "holds left paused: ";
    static final String NO_STORY = "no story handed over";
    static final String NO_VIEWER = "no viewer";
    static final String NOT_A_VIDEO = "not a video";
    static final String AN_AD = "an ad";
    static final String NO_PLAYER = "the player didn't take the speed";

    private static final String FAMILY = FamilyNames.STORY_SPEED;

    /** What a held story is, in words for its debug line. */
    enum Kind {
        VIDEO("video"),
        PHOTO("photo"),
        AD("ad"),
        UNKNOWN("unknown");

        final String words;

        Kind(String words) {
            this.words = words;
        }
    }

    /** The name of the story media type that plays at 2x. */
    static final String VIDEO_TYPE = "VIDEO";

    /** The name of the story media type a photo has. */
    static final String PHOTO_TYPE = "PHOTO";

    /** What this class reads from a story and does to the viewer. {@link #PATCHED} is the patch's; tests stand in. */
    interface Access {
        /** The story's media type, an enum named VIDEO, PHOTO, LIVE and so on, or null. */
        @Nullable
        Object mediaType(Object item);

        /** Whether the story is an ad. */
        boolean ad(Object item);

        /** Sets the speed of the video the viewer plays. True once it reached the player. */
        boolean setSpeed(Object viewer, float speed);

        /**
         * Plays the viewer's story again, through the viewer's own resume, the call lifting a finger
         * makes: on 457 a finger going down pauses the story before the hold is known. True once asked.
         */
        boolean resume(Object viewer);

        /** The viewer's view, the story's width on the screen, or null. */
        @Nullable
        View view(Object viewer);
    }

    static final Access PATCHED = new Access() {
        @Nullable
        @Override
        public Object mediaType(Object item) {
            return StoryHoldSpeedReader.mediaType(item);
        }

        @Override
        public boolean ad(Object item) {
            return StorySpeedReader.ad(item);
        }

        @Override
        public boolean setSpeed(Object viewer, float speed) {
            return StorySpeedReader.setSpeed(viewer, speed);
        }

        @Override
        public boolean resume(Object viewer) {
            return StoryHoldSpeedReader.resume(viewer);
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

    /** Injected right before {@link #speeds}: the story held. Never throws. */
    public static void story(@Nullable Object item) {
        try {
            held = new WeakReference<>(item);
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "held story", failure);
        }
    }

    /**
     * Injected in the hold handler ahead of its pause and of the check in front of it, with the
     * viewer. On 457 the finger going down already paused the story ("tapped"), and the handler
     * skips its own pause on its viewer's pager check, so this goes ahead of that check (#967). True
     * plays the story handed to {@link #story} at 2x, plays it again through the viewer's resume,
     * and skips the handler's pause. False, the story pauses as Instagram has it: the switch off,
     * HushGram paused, a photo, an ad, no story handed over, a hold on the middle third with Only at
     * the sides on, or a speed the player didn't take. Each of those but the first two logs a debug
     * line with the check and the story's kind and is counted. Never throws.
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
            // Off or paused, the hold is Instagram's, with nothing logged or counted.
            if (!on()) return false;
            Access reader = access;
            String type = item == null ? null : typeName(reader.mediaType(item));
            Kind kind = kind(reader, item, type);
            String words = words(kind, type);
            if (item == null) return gaveUp(NO_STORY, words);
            if (viewer == null) return gaveUp(NO_VIEWER, words);
            if (kind == Kind.AD) return gaveUp(AN_AD, words);
            if (kind != Kind.VIDEO) return gaveUp(NOT_A_VIDEO, words);
            if (sidesOnly() && inMiddle(reader.view(viewer), x)) {
                HookStatus.counted(FAMILY, LEFT_MIDDLE);
                Logger.printDebug(() -> "Story held in the middle: left to Instagram (" + words + ")");
                return false;
            }
            if (!reader.setSpeed(viewer, FAST)) return gaveUp(NO_PLAYER, words);
            fastIn = new WeakReference<>(viewer);
            fast = true;
            reader.resume(viewer);
            HookStatus.counted(FAMILY, SPED);
            Logger.printDebug(() -> "Story held: playing at " + FAST + "x until it's let go (" + words + ")");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, "story hold", failure);
            return false;
        }
    }

    /** The name of [type], the story's media type enum, or null when it isn't one. */
    @Nullable
    static String typeName(@Nullable Object type) {
        return type instanceof Enum ? ((Enum<?>) type).name() : null;
    }

    /** What [item], whose media type is named [type], is: an ad first, then a video, a photo. */
    static Kind kind(Access reader, @Nullable Object item, @Nullable String type) {
        if (item == null) return Kind.UNKNOWN;
        if (reader.ad(item)) return Kind.AD;
        if (VIDEO_TYPE.equals(type)) return Kind.VIDEO;
        return PHOTO_TYPE.equals(type) ? Kind.PHOTO : Kind.UNKNOWN;
    }

    /** [kind] in words, with an unknown story's media type name when it has one ("unknown, live"). */
    private static String words(Kind kind, @Nullable String type) {
        if (kind != Kind.UNKNOWN || type == null) return kind.words;
        return kind.words + ", " + type.toLowerCase(Locale.ROOT);
    }

    /** A hold left paused for [reason]: counted, and a debug line naming it and what the story is. False. */
    private static boolean gaveUp(String reason, String words) {
        HookStatus.counted(FAMILY, GAVE_UP + reason);
        Logger.printDebug(() -> "Story hold left paused: " + reason + " (" + words + ")");
        return false;
    }

    /**
     * Injected where the hold handler reads the story's kind to set up its scrubber (a live story's on
     * 457): no kind while a hold plays fast, so no scrubber is set up and letting go doesn't seek back,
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
