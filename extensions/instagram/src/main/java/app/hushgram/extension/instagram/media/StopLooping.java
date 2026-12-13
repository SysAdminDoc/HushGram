/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.feed.MenuItems;
import app.hushgram.extension.instagram.reels.ReelAutoScroll;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.ResourceIdCache;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Stop videos looping" patch.
 *
 * <p>Instagram's video player, the one feed videos and reels play through, hands its player engine
 * a loop flag each time it starts a video and each time something changes it. The patch passes
 * that flag through {@link #loop(Object, int)} on its way in, so with the switch on the engine is
 * told not to loop, and a video stops on its last frame instead of playing again. Stories play
 * through another player and keep their own timer, so they move on as before.
 *
 * <p>Instagram's Reels auto scroll, and Move on when a reel ends, move to the next reel when the
 * engine reports that the reel looped. A reel that doesn't loop never reports it and would sit on
 * its last frame, so a reel in the Reels viewer keeps looping while either of them is on, and the
 * scroller moves on as before.
 *
 * <p>Loop this video, a row in a feed post's and a reel's menu with the switch on (#610), makes
 * that one video loop anyway. The row marks the video by its media ID ({@link #toggle}). Each player
 * that hands its engine a flag is remembered, weakly, and asked for the media ID of what it plays
 * ({@link #videoId}), so a marked video loops in whichever player shows it, and the player playing
 * it now is handed its flag again at once ({@link #reloop}). A player that already stopped on the
 * video's last frame plays it again from the start ({@link #restart}), since a new flag alone
 * doesn't move it. Stop looping this video takes the mark off the same way. Marks last until the
 * app closes.
 *
 * <p>Replay button at the end (#1071): the player's callback for a video that played to its end
 * hands the player to {@link #playedToEnd}, which puts a round replay button over the middle of the view
 * the player draws in ({@link #view}). A tap plays it again from the start ({@link #restart}). The
 * button follows the video as the screen scrolls and goes when the video plays again, leaves the
 * screen or the button's switch is turned off.
 */
public final class StopLooping {
    /** Counted under the patch's name for each video looped, and each loop ended, from a menu. */
    static final String LOOPED = "video looped from a menu";
    static final String UNLOOPED = "video loop ended from a menu";

    /** Counted for each replay button put on, each one tapped, and each ended video with nothing to put it on. */
    static final String REPLAY_SHOWN = "replay button shown";
    static final String REPLAYED = "video replayed from its button";
    static final String REPLAY_NO_VIEW = "ended video not on screen";

    /** The replay button's size, in dp. */
    static final int REPLAY_SIZE = 64;

    /** The Reels viewer's own frame, holding every reel and the overlay Instagram lays over each. */
    static final String REELS_VIEWER = "clips_viewer_container";

    private static final ResourceIdCache ids = new ResourceIdCache();

    /** How near its end, in milliseconds, a video counts as stopped on its last frame. */
    static final int END_MS = 1000;

    /** Whether auto scroll is moving Reels on, when a test says so instead of the settings. */
    @Nullable
    static volatile Boolean autoScrollsForTests;

    /** Whether a player is the Reels viewer's, when a test says so instead of {@link #reels(Object)}. */
    @Nullable
    static volatile Boolean reelsForTests;

    /** What this class reads from and does to a player. {@link #PATCHED} is the patch's; tests stand in. */
    interface Player {
        /** The media ID of what [player] plays, or null. */
        @Nullable
        String videoId(Object player);

        /** Hands [player]'s engine its loop flag again, through the player's own setter. */
        void reloop(Object player);

        /** Where [player] is in its video, in milliseconds, or -1. */
        int position(Object player);

        /** How long [player]'s video is, in milliseconds, or -1. */
        int length(Object player);

        /** Takes [player] back to the start of its video and plays it. */
        void restart(Object player);

        /** The view [player] draws its video in, or null. */
        @Nullable
        View view(Object player);
    }

    static final Player PATCHED = new Player() {
        @Override
        public String videoId(Object player) {
            return StopLooping.videoId(player);
        }

        @Override
        public void reloop(Object player) {
            StopLooping.reloop(player);
        }

        @Override
        public int position(Object player) {
            return StopLooping.position(player);
        }

        @Override
        public int length(Object player) {
            return StopLooping.length(player);
        }

        @Override
        public void restart(Object player) {
            StopLooping.restart(player);
        }

        @Override
        public View view(Object player) {
            return StopLooping.view(player);
        }
    };

    static volatile Player access = PATCHED;

    /** The players that have handed their engine a loop flag, weakly. */
    private static final Set<Object> players = Collections.newSetFromMap(Collections.synchronizedMap(new WeakHashMap<>()));

    /** The videos looped from a menu, by the media's own number, the part of its ID before the owner's. */
    private static final Set<String> looping = Collections.synchronizedSet(new HashSet<>());

    private StopLooping() {
    }

    /**
     * The loop flag for [player]'s engine: Instagram's ([loop] nonzero for yes), or no while the
     * switch is on, except for a video looped from a menu and a reel in the Reels viewer while auto
     * scroll is moving Reels on. Instagram's flag while the switch is off, HushGram is paused or the
     * settings aren't ready. Never throws.
     */
    public static boolean loop(Object player, int loop) {
        boolean instagram = loop != 0;
        try {
            HookStatus.invoked(FamilyNames.STOP_LOOPING);
            // The player is starting a video, so a replay button over its last one goes.
            if (player != null && Replay.count > 0) Utils.runOnMainThreadNowOrLater(() -> Replay.remove(player));
            if (!on()) {
                return instagram;
            }
            if (player != null) players.add(player);
            if (looped(player)) {
                return true;
            }
            return instagram && autoScrolls() && inReels(player);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STOP_LOOPING, "video loop flag", failure);
            return instagram;
        }
    }

    /**
     * Whether [player] plays in the Reels viewer. The patch writes the body, an instance-of on the
     * video logger the player was made with; false in an unpatched build.
     */
    public static boolean reels(Object player) {
        return false;
    }

    /**
     * The media ID of what [player] plays, read from the video source it was handed. The patch
     * writes the body; null for anything else and in an unpatched build.
     */
    @Nullable
    public static String videoId(Object player) {
        return null;
    }

    /**
     * Hands [player]'s engine its loop flag again, through the player's own setter, so the flag goes
     * through {@link #loop} once more. The patch writes the body; nothing in an unpatched build.
     */
    public static void reloop(Object player) {
    }

    /**
     * Where [player] is in its video, in milliseconds, through the player's own reader. The patch
     * writes the body; -1 for anything else and in an unpatched build.
     */
    public static int position(Object player) {
        return -1;
    }

    /**
     * How long [player]'s video is, in milliseconds, through the player's own reader. The patch
     * writes the body; -1 for anything else and in an unpatched build.
     */
    public static int length(Object player) {
        return -1;
    }

    /**
     * Seeks [player] to the start of its video and plays it, the way Instagram resumes a video. The
     * patch writes the body; nothing in an unpatched build or a build it couldn't read.
     */
    public static void restart(Object player) {
    }

    /**
     * The view [player] draws its video in, through the player's own getter. The patch writes the
     * body; null for anything else and in an unpatched build.
     */
    @Nullable
    public static View view(Object player) {
        return null;
    }

    // ------------------------------------------------------------------ Replay button at the end (#1071)

    /**
     * The hook, right before each return of the player's callback for a video that played to its
     * end: puts a replay button over the video while Replay button at the end is on. Never throws.
     */
    public static void playedToEnd(Object player) {
        try {
            HookStatus.invoked(FamilyNames.STOP_LOOPING);
            if (player == null || !replayOn()) return;
            Utils.runOnMainThreadNowOrLater(() -> Replay.show(player));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STOP_LOOPING, "replay button", failure);
        }
    }

    /** Whether Replay button at the end is on, which waits for Stop videos looping. */
    private static boolean replayOn() {
        return on() && Settings.REPLAY_BUTTON.get();
    }

    /** The replay buttons up, one per player that played to its end. Main thread only. */
    static final class Replay {
        private static final Map<Object, ReplayButton> buttons = new WeakHashMap<>();
        /** How many are up, read off the main thread to skip the post when there's none. */
        static volatile int count;

        private Replay() {
        }

        /** Puts the button over the middle of [player]'s video, when the video is on screen. */
        static void show(Object player) {
            try {
                if (!replayOn()) return;
                View video = access.view(player);
                FrameLayout host = video == null ? null : host(video);
                if (host == null || !onScreen(video)) {
                    HookStatus.counted(FamilyNames.STOP_LOOPING, REPLAY_NO_VIEW);
                    return;
                }
                remove(player);
                ReplayButton button = new ReplayButton(host.getContext(), player, video);
                int size = Math.round(REPLAY_SIZE * host.getResources().getDisplayMetrics().density);
                host.addView(button, new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.START));
                buttons.put(player, button);
                count = buttons.size();
                button.follow();
                HookStatus.counted(FamilyNames.STOP_LOOPING, REPLAY_SHOWN);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.STOP_LOOPING, "replay button", failure);
            }
        }

        /** Takes [player]'s button away, if it has one up. */
        static void remove(Object player) {
            ReplayButton button = buttons.remove(player);
            count = buttons.size();
            if (button != null) button.drop();
        }

        /** [player]'s button, for tests. */
        @Nullable
        static View of(Object player) {
            return buttons.get(player);
        }

        /** Takes every button away. */
        static void clear() {
            for (ReplayButton button : new ArrayList<>(buttons.values())) button.drop();
            buttons.clear();
            count = 0;
        }

        /**
         * The frame to put the button in, or null. On a reel it's the Reels viewer's own frame: Instagram
         * 458 lays an overlay over each reel that takes every tap on it for its pause, and draws its play
         * and mute icons over anything under it, so a button in the reel's own frame never got a tap.
         * Elsewhere it's the frame nearest above [video].
         */
        @Nullable
        private static FrameLayout host(View video) {
            int viewer = ids.resolve(video.getResources(), Utils.resourcePackage(video.getContext()), REELS_VIEWER, false);
            FrameLayout nearest = null;
            for (ViewParent parent = video.getParent(); parent != null; parent = parent.getParent()) {
                if (!(parent instanceof FrameLayout)) continue;
                FrameLayout frame = (FrameLayout) parent;
                if (viewer != 0 && frame.getId() == viewer) return frame;
                if (nearest == null) nearest = frame;
            }
            return nearest;
        }

        private static boolean onScreen(View video) {
            return video.isAttachedToWindow() && video.isShown() && video.getWidth() > 0 && video.getHeight() > 0;
        }
    }

    /**
     * A round dark button with a white arrow going round, over the middle of an ended video. It keeps
     * to the video's middle on every frame and goes when the video leaves the screen, the button's
     * switch goes off, or it's tapped, which plays the video again from the start.
     */
    static final class ReplayButton extends View implements ViewTreeObserver.OnPreDrawListener {
        private final WeakReference<Object> player;
        private final WeakReference<View> video;
        private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arrow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint head = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF ring = new RectF();
        private final Path tip = new Path();
        private final Rect bounds = new Rect();
        @Nullable private ViewTreeObserver watched;

        ReplayButton(Context context, Object player, View video) {
            super(context);
            this.player = new WeakReference<>(player);
            this.video = new WeakReference<>(video);
            disc.setColor(0x99000000);
            arrow.setColor(0xFFFFFFFF);
            arrow.setStyle(Paint.Style.STROKE);
            arrow.setStrokeCap(Paint.Cap.ROUND);
            head.setColor(0xFFFFFFFF);
            setClickable(true);
            setFocusable(true);
            setContentDescription(L10n.t("Replay"));
            setOnClickListener(tapped -> replay());
            ViewTreeObserver observer = video.getViewTreeObserver();
            if (observer.isAlive()) {
                observer.addOnPreDrawListener(this);
                watched = observer;
            }
        }

        private void replay() {
            Object held = player.get();
            if (held == null) {
                drop();
                return;
            }
            Replay.remove(held);
            access.restart(held);
            HookStatus.counted(FamilyNames.STOP_LOOPING, REPLAYED);
        }

        /** Keeps to the video's middle, or goes when it can't. */
        @Override
        public boolean onPreDraw() {
            follow();
            return true;
        }

        void follow() {
            View shown = video.get();
            Object held = player.get();
            if (held == null || shown == null || !(getParent() instanceof FrameLayout) || !Replay.onScreen(shown)
                    || !replayOn()) {
                if (held != null && Replay.buttons.get(held) == this) Replay.remove(held);
                else drop();
                return;
            }
            FrameLayout host = (FrameLayout) getParent();
            bounds.set(0, 0, shown.getWidth(), shown.getHeight());
            try {
                host.offsetDescendantRectToMyCoords(shown, bounds);
            } catch (IllegalArgumentException moved) {
                // The video went under another frame, which this button isn't in.
                if (Replay.buttons.get(held) == this) Replay.remove(held);
                else drop();
                return;
            }
            int size = getLayoutParams().width;
            float x = bounds.centerX() - size / 2f, y = bounds.centerY() - size / 2f;
            if (getTranslationX() != x) setTranslationX(x);
            if (getTranslationY() != y) setTranslationY(y);
        }

        /** Takes the button off its frame and stops following the video. */
        void drop() {
            if (watched != null && watched.isAlive()) watched.removeOnPreDrawListener(this);
            watched = null;
            ViewParent parent = getParent();
            if (parent instanceof FrameLayout) ((FrameLayout) parent).removeView(this);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float size = Math.min(getWidth(), getHeight());
            float x = getWidth() / 2f, y = getHeight() / 2f;
            canvas.drawCircle(x, y, size / 2f, disc);
            float stroke = size * 0.07f, radius = size * 0.22f;
            arrow.setStrokeWidth(stroke);
            ring.set(x - radius, y - radius, x + radius, y + radius);
            // From near the top, round clockwise to the upper left, with the head at the start
            // pointing back the other way, as a replay arrow does.
            float start = -80f;
            canvas.drawArc(ring, start, 300f, false, arrow);
            double at = Math.toRadians(start);
            float cos = (float) Math.cos(at), sin = (float) Math.sin(at);
            float px = x + radius * cos, py = y + radius * sin;
            float back = stroke * 2.2f, wide = stroke * 1.6f;
            tip.reset();
            tip.moveTo(px + sin * back, py - cos * back);
            tip.lineTo(px + cos * wide, py + sin * wide);
            tip.lineTo(px - cos * wide, py - sin * wide);
            tip.close();
            canvas.drawPath(tip, head);
        }
    }

    // ------------------------------------------------------------------ Loop this video (#610)

    /**
     * Whether a menu offers Loop this video on a video: the patch is in the build and its switch is
     * on, and for a reel's menu ([reel]), auto scroll isn't keeping Reels looping anyway. Three-dot
     * menu items can leave it out too (#707). The caller checks that there's a video. Never throws.
     */
    public static boolean offersRow(boolean reel) {
        try {
            return SettingsStatus.stopLooping() && on() && !(reel && autoScrolls()) && !MenuItems.hidesLoop();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STOP_LOOPING, "video loop row", failure);
            return false;
        }
    }

    /** Whether [media], a feed post, carousel page or reel, is looped from a menu, for the row's label. Never throws. */
    public static boolean looping(Object media) {
        try {
            String id = number(InstagramMedia.mediaId(media));
            return id != null && looping.contains(id);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STOP_LOOPING, "video loop row", failure);
            return false;
        }
    }

    /**
     * Loops [media], or takes its loop off when it has one, and hands the engine of each player
     * showing it the new flag at once. A player that already stopped at the end of it plays it again
     * from the start when it loops now. Answers whether it loops now, or null when nothing changed:
     * the switch is off, HushGram is paused or [media] has no ID. Never throws.
     */
    @Nullable
    public static Boolean toggle(Object media) {
        try {
            if (!on()) return null;
            String id = number(InstagramMedia.mediaId(media));
            if (id == null) return null;
            boolean loop = !looping.remove(id);
            if (loop) looping.add(id);
            for (Object player : showing(id)) {
                access.reloop(player);
                if (loop && ended(player)) access.restart(player);
            }
            HookStatus.counted(FamilyNames.STOP_LOOPING, loop ? LOOPED : UNLOOPED);
            return loop;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STOP_LOOPING, "video loop", failure);
            return null;
        }
    }

    /** The players remembered whose video is [id]. */
    private static List<Object> showing(String id) {
        List<Object> seen;
        synchronized (players) {
            seen = new ArrayList<>(players);
        }
        List<Object> showing = new ArrayList<>();
        for (Object player : seen) {
            if (player != null && id.equals(number(access.videoId(player)))) showing.add(player);
        }
        return showing;
    }

    /**
     * Whether [player] stopped on its video's last frame: within {@link #END_MS} of the end of a
     * video whose length it knows. A video that ended still reads as playing, so the position is
     * all there is to go on.
     */
    static boolean ended(Object player) {
        int length = access.length(player);
        int position = access.position(player);
        return length > 0 && position >= 0 && length - position <= END_MS;
    }

    private static boolean looped(@Nullable Object player) {
        if (player == null || looping.isEmpty()) return false;
        String id = number(access.videoId(player));
        return id != null && looping.contains(id);
    }

    /**
     * The media's own number from [id]: a post's ID is that number and its owner's joined by an
     * underscore, and a video source may carry either form.
     */
    @Nullable
    static String number(@Nullable String id) {
        if (id == null) return null;
        int cut = id.indexOf('_');
        String number = (cut < 0 ? id : id.substring(0, cut)).trim();
        return number.isEmpty() ? null : number;
    }

    // ------------------------------------------------------------------ the rule

    /**
     * Whether Reels moves on by itself when a reel ends: Move on when a reel ends, or Instagram's own
     * auto scroll as it is now, the last answer Instagram got (#829). The choice Keep Reels auto
     * scroll on remembers isn't enough: it stays on after auto scroll is turned off with the switch
     * off, and then Loop this video was gone with nothing moving the reel on. Both need that patch in
     * the build.
     */
    static boolean autoScrolls() {
        Boolean forced = autoScrollsForTests;
        if (forced != null) {
            return forced;
        }
        return SettingsStatus.reelAutoScroll() && ReelAutoScroll.scrolling();
    }

    private static boolean inReels(Object player) {
        Boolean forced = reelsForTests;
        return forced != null ? forced : reels(player);
    }

    private static boolean on() {
        return Utils.settingsReady() && Settings.STOP_VIDEO_LOOPING.get();
    }

    /** Forgets the players, the loops, the replay buttons and the viewer's id. For tests. */
    static void forget() {
        players.clear();
        looping.clear();
        Replay.clear();
        ids.clear();
        access = PATCHED;
    }

    /** The id the Reels viewer's frame has in a test. */
    static void viewerIdForTests(Context context, int id) {
        ids.putForTests(Utils.resourcePackage(context), REELS_VIEWER, id);
    }
}
