/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.lang.ref.WeakReference;

import app.hushgram.extension.instagram.download.ReelMuteButton;
import app.hushgram.extension.instagram.download.ReelPlayPauseButton;
import app.hushgram.extension.instagram.media.PausedIcon;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.ResourceIdCache;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * What the Control taps and volume on Reels patch asks. Its volume half is {@link #keepMuted}.
 *
 * <p>Instagram 450's Reels viewer sends a single tap on a reel to its pause and mute navigator,
 * whose tap method either resumes a reel you paused or pauses the one that is playing. The patch
 * asks {@link #muteInsteadOfPause} at the start of that pause path, after the navigator has decided
 * the reel is playing. A yes makes the patch's code turn the sound off or on through the
 * controller's own toggle (the one the audio button calls) and return, so the reel keeps playing.
 * A reel you paused still resumes on a tap, a double tap still likes and a long press does what it
 * did.
 *
 * <p>The speaker icon beside a reel (#608) goes through the same toggle. The patch hands this class
 * the controller each time it starts a reel ({@link #resuming}), so a tap on the icon flips the
 * sound of the reel on screen ({@link #toggle}) and the icon reads it the way the toggle does
 * ({@link #soundOn}).
 *
 * <p>With Keep playing picked, a tap shows Instagram's play icon and sound button over the reel
 * while it goes on playing. The sound button has a click of its own, but the play icon doesn't, so a
 * tap on it reaches the reel's tap like a tap anywhere else (#554). The patch hands every touch to
 * {@link #touch} first, which notes a finger that went down on the play icon shown under it and came
 * up there, and {@link #keepPlaying} lets that one tap pause the reel.
 *
 * <p>Show the pause button first (#706) has a tap on a playing reel show a pause button in the middle of the reel's
 * frame for {@link #BUTTON_MS} while it keeps playing, the feed's button ({@link PausedIcon#showButton}). The button
 * is drawn, not a view, so a tap on it reaches the reel's tap too: {@link #touch} notes a finger that went down and
 * came up on it, and {@link #keepPlaying} lets that tap pause the reel. A tap anywhere else while it shows takes it
 * away and the reel keeps playing. A speaker sits above the button, as a paused reel shows Instagram's own sound
 * button, and a tap on it turns the sound off or on through {@link #toggle} while the reel plays on. With Mute picked
 * a tap mutes, as before. Where no reel frame is under the tap, the
 * tap does what the choice says without a button.
 *
 * <p>Every answer is Instagram's own while the choice is Instagram's default, HushGram is paused,
 * the settings aren't ready, or anything in here throws.
 */
public final class ReelTapAndVolume {
    /** What {@link HookStatus} counts: a tap sent to mute, a tap left to pause the reel, and a tap that left it playing. */
    static final String TAP_MUTED = "taps that muted";
    static final String TAP_PAUSED = "taps that paused";
    static final String TAP_KEPT_PLAYING = "taps that kept it playing";

    /** What {@link HookStatus} counts with Keep playing picked: a tap on the play icon, left to pause the reel (#554). */
    static final String TAP_ON_PLAY_ICON = "taps on the play icon that paused";

    /** The view id of the play icon shown over a reel, which has no click of its own. */
    static final String PLAY_ICON = "clips_pause_button";

    /** How long after the finger came up on the play icon the reel's tap still counts as that tap. */
    static final long TAP_FRESH_MS = 1000;

    /** What {@link HookStatus} counts with Show the pause button first on (#706): a tap that showed the button, and a tap on it that paused. */
    static final String TAP_BUTTON_SHOWN = "taps that showed the pause button";
    static final String TAP_ON_BUTTON = "taps on the pause button that paused";
    /** What {@link HookStatus} counts for the speaker above the pause button (#706): a tap on it that turned the sound. */
    static final String TAP_ON_SPEAKER = "taps on the speaker above the pause button";

    /** How long the pause button stays up, as long as the feed's. */
    static final long BUTTON_MS = 3000;

    /** The view id of the frame a reel's video sits in, which fills the page, for where the pause button goes. */
    static final String FRAME = "clips_viewer_video_layout";

    /** The touch hook's name in a failure report. */
    static final String TOUCH = "reel touch";

    private static final long NO_TAP = Long.MIN_VALUE;

    private static final ResourceIdCache ids = new ResourceIdCache();

    /** Where the play icon was on screen when the finger went down on it; empty when it went down elsewhere. Main thread. */
    private static final Rect pressed = new Rect();

    /** When the last finger came up on the play icon it went down on, in uptime, or {@link #NO_TAP}. Main thread. */
    private static long iconTapUp = NO_TAP;

    /** Whether the last finger went down on the pause button. Main thread. */
    private static boolean buttonPressed;

    /** When the last finger came up on the pause button it went down on, in uptime, or {@link #NO_TAP}. Main thread. */
    private static long buttonTapUp = NO_TAP;

    /** Whether the last finger went down on the speaker above the pause button, and when one came up on it (#706). Main thread. */
    private static boolean speakerPressed;
    private static long speakerTapUp = NO_TAP;

    /** Where the last finger went down on screen, and in which activity, for the reel frame the button goes on. Main thread. */
    private static float downX;
    private static float downY;
    @Nullable
    private static WeakReference<Activity> downIn;

    /** What {@link HookStatus} counts for the volume keys: a volume up whose unmute was skipped. */
    static final String VOLUME_KEPT_MUTED = "volume ups kept muted";

    /** The hook's names in a failure report. */
    static final String TAP = "reel tap";
    static final String VOLUME = "reel volume key";

    /** What {@link HookStatus} counts for the speaker icon (#608): a tap that turned the sound off or on. */
    static final String ICON_TOGGLED = "speaker icon taps";

    /** What {@link HookStatus} counts for the play button (#990): a tap that paused or played the reel. */
    static final String PLAY_TOGGLED = "play button taps";

    /** {@link android.media.AudioManager#ADJUST_RAISE}, the direction a press of volume up hands the Reels runnable. */
    private static final int ADJUST_RAISE = 1;

    /** The Reels controller that started a reel last, weakly: the one on screen, for the speaker icon. */
    @Nullable
    private static volatile WeakReference<Object> onScreen;

    private ReelTapAndVolume() {
    }

    // ------------------------------------------------------------------ what the patch fills in

    /** Filled in by the patch: the controller's audio toggle, called the way its audio button calls it. Only a controller may be passed. */
    public static void toggleAudio(Object controller) {
    }

    /**
     * Filled in by the patch: whether the controller's reel plays with sound, read the way its audio
     * toggle reads it, 1 on, 0 off, -1 when it can't be told. Only a controller may be passed.
     */
    public static int audioOn(Object controller) {
        return -1;
    }

    // ------------------------------------------------------------------ the speaker icon (#608)

    /** The hook, first thing in the Reels controller's maybeResumePlayer: the controller about to start a reel. Never throws. */
    public static void resuming(@Nullable Object controller) {
        try {
            if (controller == null) return;
            WeakReference<Object> held = onScreen;
            if (held == null || held.get() != controller) onScreen = new WeakReference<>(controller);
            // Reels are in front again, so Instagram's Captions reader goes by this reel's sound (#1185).
            MutedCaptions.reelStarting();
            // A new reel may start muted or with sound, so the icon reads it again.
            ReelMuteButton.refresh();
            // And it plays, so the play button shows pause again (#990).
            ReelPlayPauseButton.refresh();
            // A reel the long press buttons hold still stays still while they show (#943).
            LongPressButtons.reelStarting(controller);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, "reel start", failure);
        }
    }

    /**
     * The speaker icon's tap: turns the sound of the reel on screen off or on through its controller's
     * own toggle, so the reel keeps playing. False when HushGram is paused or no reel has started since
     * Instagram did. Never throws.
     */
    public static boolean toggle() {
        try {
            if (!Utils.settingsReady() || HushgramPause.isPaused()) return false;
            Object controller = controller();
            if (controller == null) return false;
            toggleAudio(controller);
            HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, ICON_TOGGLED);
            Logger.printDebug(() -> "Reel speaker icon: sound toggled");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, "speaker icon", failure);
            return false;
        }
    }

    /**
     * Whether the reel on screen plays, for the play button beside it (#990): 1 yes, 0 no, -1 when it
     * can't be told. Asked of the controller's current player, the way a sheet opening over a reel
     * asks. Never throws.
     */
    public static int playing() {
        try {
            Object controller = controller();
            return controller == null ? -1 : LongPressButtons.reelPlaying(controller);
        } catch (Throwable failure) {
            return -1;
        }
    }

    /**
     * The play button's tap (#990): pauses the reel on screen when it plays and plays it again when
     * it's paused, through the controller's own pause and resume, the calls a tap on the reel makes.
     * False when HushGram is paused, no reel has started since Instagram did or the player can't say
     * whether it plays. Never throws.
     */
    public static boolean playOrPause() {
        try {
            if (!Utils.settingsReady() || HushgramPause.isPaused()) return false;
            Object controller = controller();
            if (controller == null) return false;
            int playing = LongPressButtons.reelPlaying(controller);
            if (playing < 0) return false;
            if (playing > 0) LongPressButtons.pauseReel(controller);
            else LongPressButtons.resumeReel(controller);
            HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, PLAY_TOGGLED);
            Logger.printDebug(() -> "Reel play button: " + (playing > 0 ? "paused" : "played") + " the reel");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, "play button", failure);
            return false;
        }
    }

    /** Whether the reel on screen plays with sound: 1 on, 0 off, -1 when it can't be told. Never throws. */
    public static int soundOn() {
        try {
            Object controller = controller();
            return controller == null ? -1 : audioOn(controller);
        } catch (Throwable failure) {
            return -1;
        }
    }

    /** The Reels controller that started a reel last, the one on screen; null before any did. */
    @Nullable
    static Object controller() {
        WeakReference<Object> held = onScreen;
        return held == null ? null : held.get();
    }

    /** Forgets the controller, the ids, the last taps and the pause button. For tests. */
    static void forget() {
        onScreen = null;
        ids.clear();
        pressed.setEmpty();
        iconTapUp = NO_TAP;
        buttonPressed = false;
        buttonTapUp = NO_TAP;
        downIn = null;
        PausedIcon.hide();
    }

    @VisibleForTesting
    static void idForTests(Context context, int id) {
        ids.putForTests(Utils.resourcePackage(context), PLAY_ICON, id);
    }

    @VisibleForTesting
    static void frameIdForTests(Context context, int id) {
        ids.putForTests(Utils.resourcePackage(context), FRAME, id);
    }

    // ------------------------------------------------------------------ the play icon (#554)

    /**
     * The hook, in IgFragmentActivity.dispatchTouchEvent, first or right after Tap to play's: every
     * touch on the activity. With Keep playing picked, it notes a finger that goes down on the play
     * icon shown over a reel and comes up still on it. With Show the pause button first on, it notes
     * where a finger went down and one that goes down on the pause button and comes up on it. Every
     * gesture's start, moves and end also go to {@link ReelLongPress}, which keeps a reel's long press
     * to a finger still down where it went down (#992), and to {@link LongPressButtons}, whose buttons
     * the finger that opened them can slide onto (#1061), and to {@link LongPressSheetSlide}, whose menu rows
     * that finger can slide onto (#1126). Never takes a touch away from Instagram, apart from the cancel a
     * slide over those buttons or that menu sends, and never throws.
     */
    public static void touch(@Nullable Activity activity, @Nullable MotionEvent event) {
        try {
            if (event == null) return;
            ReelLongPress.finger(activity, event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    LongPressButtons.fingerDown(event.getRawX(), event.getRawY());
                    LongPressSheetSlide.fingerDown(event.getRawX(), event.getRawY());
                    iconTapUp = NO_TAP;
                    pressed.setEmpty();
                    buttonTapUp = NO_TAP;
                    buttonPressed = false;
                    speakerTapUp = NO_TAP;
                    speakerPressed = false;
                    if (activity != null && keepPlayingPicked()) playIconUnder(activity, event.getRawX(), event.getRawY(), pressed);
                    if (activity != null && buttonFirstPicked()) {
                        WeakReference<Activity> held = downIn;
                        if (held == null || held.get() != activity) downIn = new WeakReference<>(activity);
                        downX = event.getRawX();
                        downY = event.getRawY();
                        buttonPressed = PausedIcon.buttonHas(downX, downY);
                        speakerPressed = PausedIcon.speakerHas(downX, downY);
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    LongPressButtons.fingerMoved(event.getRawX(), event.getRawY());
                    LongPressSheetSlide.fingerMoved(activity, event.getRawX(), event.getRawY());
                    break;
                case MotionEvent.ACTION_UP:
                    LongPressButtons.fingerUp(event.getRawX(), event.getRawY());
                    LongPressSheetSlide.fingerUp(event.getRawX(), event.getRawY());
                    if (!pressed.isEmpty() && pressed.contains((int) event.getRawX(), (int) event.getRawY())) iconTapUp = event.getEventTime();
                    pressed.setEmpty();
                    // A button whose time ran out under the finger still takes the tap it went down for.
                    if (buttonPressed && (PausedIcon.buttonHas(event.getRawX(), event.getRawY()) || !PausedIcon.buttonShowing())) {
                        buttonTapUp = event.getEventTime();
                    }
                    buttonPressed = false;
                    if (speakerPressed && PausedIcon.speakerHas(event.getRawX(), event.getRawY())) speakerTapUp = event.getEventTime();
                    speakerPressed = false;
                    // A tap on the reel or a hold may have paused or played it, so the play button looks again (#990).
                    ReelPlayPauseButton.settleSoon();
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                    // A second finger or a gesture taken over is no tap on the icon or the button, nor a slide.
                    LongPressButtons.fingerCancelled();
                    LongPressSheetSlide.fingerCancelled();
                    pressed.setEmpty();
                    buttonPressed = false;
                    speakerPressed = false;
                    if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) ReelPlayPauseButton.settleSoon();
                    break;
                default:
                    break;
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, TOUCH, failure);
        }
    }

    private static boolean keepPlayingPicked() {
        return Utils.settingsReady() && Settings.REEL_TAP_CHOICE.get() == ReelTapChoice.KEEP_PLAYING;
    }

    /** Whether a tap shows the pause button first: the switch on and a tap that doesn't mute (#706). */
    private static boolean buttonFirstPicked() {
        return Utils.settingsReady() && buttonFirst(Settings.REEL_TAP_CHOICE.get());
    }

    private static boolean buttonFirst(ReelTapChoice choice) {
        return choice != ReelTapChoice.MUTE && Settings.REEL_TAP_BUTTON_FIRST.get();
    }

    /** Whether the reel's tap at [now] is the one that came up on the pause button, which it uses up. */
    private static boolean onButton(long now) {
        long up = buttonTapUp;
        buttonTapUp = NO_TAP;
        return up != NO_TAP && now >= up && now - up <= TAP_FRESH_MS;
    }

    /** Whether the reel's tap at [now] is the one that came up on the speaker above the pause button, which it uses up. */
    private static boolean onSpeaker(long now) {
        long up = speakerTapUp;
        speakerTapUp = NO_TAP;
        return up != NO_TAP && now >= up && now - up <= TAP_FRESH_MS;
    }

    /**
     * Shows the pause button in the middle of the reel frame under where the last finger went down, over the
     * activity's whole window, so it moves with the reel and goes once the reel is off the screen, with a speaker
     * above it (#706). False when there's no such frame.
     */
    private static boolean showButton() {
        WeakReference<Activity> held = downIn;
        Activity activity = held == null ? null : held.get();
        if (activity == null) return false;
        Window window = activity.getWindow();
        View root = window == null ? null : window.peekDecorView();
        if (!(root instanceof ViewGroup)) return false;
        int id = ids.resolve(activity.getResources(), Utils.resourcePackage(activity), FRAME, false);
        if (id == 0) {
            HookStatus.missingViewId(FamilyNames.REEL_TAP_AND_VOLUME, FRAME);
            return false;
        }
        View frame = find(root, id, downX, downY, new Rect(), new int[2]);
        if (frame == null) return false;
        // A sound that can't be read shows as on, as the speaker icon beside a reel shows it (#608).
        PausedIcon.showButton(root, new FrameSpot(root, frame), BUTTON_MS, soundOn() != 0);
        return PausedIcon.buttonShowing();
    }

    /**
     * The middle of a reel's frame in its host's coordinates, while the frame shows. It always says the reel plays:
     * only a tap on a playing reel shows the button, and its time or the next tap ends it.
     */
    private static final class FrameSpot implements PausedIcon.Spot {
        private final View host;
        private final WeakReference<View> frame;
        private final int[] at = new int[2];
        private final int[] hostAt = new int[2];

        FrameSpot(View host, View frame) {
            this.host = host;
            this.frame = new WeakReference<>(frame);
        }

        @Nullable
        @Override
        public Rect where() {
            View shown = frame.get();
            if (shown == null || !shown.isAttachedToWindow() || !shown.isShown()) return null;
            shown.getLocationOnScreen(at);
            host.getLocationOnScreen(hostAt);
            int left = at[0] - hostAt[0];
            int top = at[1] - hostAt[1];
            return new Rect(left, top, left + shown.getWidth(), top + shown.getHeight());
        }

        @Override
        public boolean playing() {
            return true;
        }
    }

    /**
     * Whether the reel's tap at [now] is the one that came up on the play icon, which it uses up. A
     * tap counts for {@link #TAP_FRESH_MS}, long enough for Instagram to wait out a second tap first.
     */
    private static boolean onPlayIcon(long now) {
        long up = iconTapUp;
        iconTapUp = NO_TAP;
        return up != NO_TAP && now >= up && now - up <= TAP_FRESH_MS;
    }

    /** Sets [out] to the screen bounds of a play icon shown at the screen point [x], [y], or leaves it empty. */
    private static void playIconUnder(Activity activity, float x, float y, Rect out) {
        int id = ids.resolve(activity.getResources(), Utils.resourcePackage(activity), PLAY_ICON, false);
        if (id == 0) {
            HookStatus.missingViewId(FamilyNames.REEL_TAP_AND_VOLUME, PLAY_ICON);
            return;
        }
        Window window = activity.getWindow();
        View root = window == null ? null : window.peekDecorView();
        if (root != null) find(root, id, x, y, out, new int[2]);
    }

    /**
     * Looks under [view] for a view [id] at the screen point [x], [y], sets [out] to its bounds and
     * returns it. A view hidden or see-through at any level, its own included, doesn't count, so
     * neither does an icon Instagram keeps laid out while it isn't showing.
     */
    @Nullable
    private static View find(View view, int id, float x, float y, Rect out, int[] at) {
        if (view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0f) return null;
        if (view.getId() == id) {
            view.getLocationOnScreen(at);
            out.set(at[0], at[1], at[0] + view.getWidth(), at[1] + view.getHeight());
            if (out.contains((int) x, (int) y)) return view;
            out.setEmpty();
            return null;
        }
        if (!(view instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) view;
        // The last child draws on top, so it's the one under the finger.
        for (int child = group.getChildCount() - 1; child >= 0; child--) {
            View found = find(group.getChildAt(child), id, x, y, out, at);
            if (found != null) return found;
        }
        return null;
    }

    /**
     * Asked at the start of the Reels tap's pause path, so only a tap on a playing reel gets here.
     * True means mute the reel instead of pausing it. Never throws.
     */
    public static boolean muteInsteadOfPause() {
        try {
            HookStatus.invoked(FamilyNames.REEL_TAP_AND_VOLUME);
            if (!Utils.settingsReady()) return false;
            ReelTapChoice choice = Settings.REEL_TAP_CHOICE.get();
            if (choice == ReelTapChoice.MUTE) {
                HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, TAP_MUTED);
                Logger.printDebug(() -> "Reel tap: muting instead of pausing");
                return true;
            }
            // Keep playing and Show the pause button first are asked next, by keepPlaying, which says whether the reel pauses.
            if (choice == ReelTapChoice.KEEP_PLAYING || buttonFirst(choice)) return false;
            if (choice == ReelTapChoice.PAUSE) HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, TAP_PAUSED);
            // The reel is about to pause: Burn-in guard's Light when paused (#457) brings the controls back.
            BurnInGuard.reelPaused();
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, TAP, failure);
            return false;
        }
    }

    /**
     * Asked on the same pause path after {@link #muteInsteadOfPause} said no. True means leave the
     * playing reel as it is: the tap does nothing, so a stray touch doesn't stop it (#554). A tap that
     * went down and came up on the play icon shown over the reel still pauses it, since that's what
     * the icon is for. With Show the pause button first on, {@link #buttonTap} answers instead. A
     * paused reel never gets here, so a tap still plays it. Never throws.
     */
    public static boolean keepPlaying() {
        try {
            if (!Utils.settingsReady()) return false;
            ReelTapChoice choice = Settings.REEL_TAP_CHOICE.get();
            if (buttonFirst(choice)) return buttonTap(choice);
            if (choice != ReelTapChoice.KEEP_PLAYING) return false;
            if (onPlayIcon(SystemClock.uptimeMillis())) {
                HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, TAP_ON_PLAY_ICON);
                Logger.printDebug(() -> "Reel tap: on the play icon, pausing");
                // The reel is about to pause: Burn-in guard's Light when paused (#457) brings the controls back.
                BurnInGuard.reelPaused();
                return false;
            }
            HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, TAP_KEPT_PLAYING);
            Logger.printDebug(() -> "Reel tap: kept playing");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, TAP, failure);
            return false;
        }
    }

    /**
     * {@link #keepPlaying}'s answer with Show the pause button first on (#706). A tap that went down and came up on
     * the pause button, or with Keep playing on Instagram's play icon, pauses the reel. A tap anywhere else while the
     * button shows takes it away, and a tap with none showing shows it; both keep the reel playing. With no reel frame
     * under the tap for the button, the tap does what [choice] says.
     */
    private static boolean buttonTap(ReelTapChoice choice) {
        long now = SystemClock.uptimeMillis();
        if (onSpeaker(now)) {
            // The speaker turns the sound and the reel keeps playing, with the button still up.
            boolean was = soundOn() != 0;
            if (toggle()) PausedIcon.speakerReads(!was);
            HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, TAP_ON_SPEAKER);
            Logger.printDebug(() -> "Reel tap: on the speaker above the pause button, sound turned");
            return true;
        }
        boolean onIcon = onPlayIcon(now);
        if (onButton(now) || onIcon) {
            PausedIcon.hideButton();
            HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, TAP_ON_BUTTON);
            Logger.printDebug(() -> "Reel tap: on the pause button, pausing");
            // The reel is about to pause: Burn-in guard's Light when paused (#457) brings the controls back.
            BurnInGuard.reelPaused();
            return false;
        }
        if (PausedIcon.buttonShowing()) {
            PausedIcon.hideButton();
            HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, TAP_KEPT_PLAYING);
            Logger.printDebug(() -> "Reel tap: off the pause button, it goes and the reel keeps playing");
            return true;
        }
        if (showButton()) {
            HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, TAP_BUTTON_SHOWN);
            Logger.printDebug(() -> "Reel tap: showed the pause button, the reel keeps playing");
            return true;
        }
        if (choice == ReelTapChoice.KEEP_PLAYING) {
            HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, TAP_KEPT_PLAYING);
            Logger.printDebug(() -> "Reel tap: no reel frame for the pause button, kept playing");
            return true;
        }
        if (choice == ReelTapChoice.PAUSE) HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, TAP_PAUSED);
        Logger.printDebug(() -> "Reel tap: no reel frame for the pause button, pausing");
        BurnInGuard.reelPaused();
        return false;
    }

    /**
     * Asked by the Reels controller's volume runnable after it has adjusted the phone's stream
     * volume, so the key is never swallowed, and before it unmutes the reel. {@code direction} is the
     * value it just gave AudioManager: 1 for volume up. {@code audioOn} is Instagram's own Reels sound
     * state, read the way its audio button reads it: 1 when sound is on, 0 when it's off, -1 when the
     * patch couldn't ask. True means skip the rest, which is Instagram's unmute, and only a volume up
     * on muted sound gets that: with sound already on the unmute runs, so a fade-in still finishes.
     * Never throws.
     */
    public static boolean keepMuted(int direction, int audioOn) {
        try {
            HookStatus.invoked(FamilyNames.REEL_TAP_AND_VOLUME);
            // Instagram may unmute right after this, so the speaker icon reads the sound again then.
            ReelMuteButton.refresh();
            if (!Utils.settingsReady() || !Settings.KEEP_REELS_MUTED.get() || direction != ADJUST_RAISE) return false;
            if (audioOn != 0) return false;
            HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, VOLUME_KEPT_MUTED);
            Logger.printDebug(() -> "Reel volume key: unmute skipped");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, VOLUME, failure);
            return false;
        }
    }
}
