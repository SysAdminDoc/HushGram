/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Looper;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.PopupMenu;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.download.ReelSpeedButton;
import app.hushgram.extension.instagram.misc.BackgroundWork;
import app.hushgram.extension.instagram.misc.GlassMenu;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.ResourceIdCache;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Speed button on feed videos (#976), part of the Hold for 2x on feed videos patch.
 *
 * <p>The feed's video player, IgFeedVideoPlayer, tells {@link #progress} each time its video moves on, right after
 * it tells {@link FeedSeekBar}. While the switch is on, the video playing gets one small round button in its frame,
 * just over its cover, beside Instagram's sound button and level with it, or in the video's bottom end corner when
 * the sound button isn't there. It shows Instagram's own speed glyph, the one the speed button on reels shows, and a
 * tap opens the same speeds, 0.5x to 3x, the one playing checked.
 *
 * <p>A pick goes on that video alone, through the setter Instagram's own 2x reset puts the speed back with. Keep the
 * reel speed is the Reels page's and isn't followed here, as Keep 2x after you let go keeps 2x on its one video: once
 * the player has another video, the next progress puts the speed back to normal. A held press for 2x takes over the
 * speed, so it forgets the pick ({@link #held}), and a pick takes off a 2x label a kept hold left
 * ({@link FeedHoldSpeed#picked}). Ads get no button. Every {@link #TICK_MS} while the button shows it checks the
 * player still has the same video in the same frame on the screen, and goes away when it doesn't.
 */
public final class FeedSpeedButton {
    /** Where a failure is counted under the Hold for 2x on feed videos family. */
    static final String HOOK = "feed speed button";

    /** What {@link HookStatus} counts: speeds picked, picks put back to normal by the next video, buttons not placed. */
    static final String COUNT_PICKED = "feed video speeds picked";
    static final String COUNT_BACK = "feed videos back to normal speed after a pick";
    static final String COUNT_REFUSED = "feed speed button not placed";
    static final String COUNT_TAPPED = "feed speed button tapped";

    /** How often the button checks it's still on the video playing, while it shows. */
    static final long TICK_MS = 500L;

    /** The button's size with no sound button to match, and its inset from the video's bottom end corner then. */
    static final int SIZE_DP = 28;
    static final int CORNER_DP = 12;

    /** The smallest and largest the button gets when it takes the sound button's height. */
    static final int MIN_DP = 20;
    static final int MAX_DP = 44;

    /** The gap between the button and the sound button beside it. */
    static final int GAP_DP = 8;

    /** The share of the button's side left around the glyph on each side. */
    static final float PADDING = 0.2f;

    /** The button's circle, dark and see-through like the seek bar's toggle. */
    static final int CIRCLE = 0x99000000;

    static final float NORMAL = 1f;

    private static final String SOURCE = "FeedSpeedButton";

    /** What the button reads and sets. {@link #PATCHED} goes to {@link FeedSpeedReader}; tests stand in. */
    interface Feed {
        @Nullable View view(Object player);

        @Nullable Object media(Object player);

        boolean setSpeed(Object player, float speed);

        @Nullable Object adDetailsOf(Object media);
    }

    static final Feed PATCHED = new Feed() {
        @Override public View view(Object player) {
            return FeedSpeedReader.view(player);
        }

        @Override public Object media(Object player) {
            return FeedSpeedReader.media(player);
        }

        @Override public boolean setSpeed(Object player, float speed) {
            return FeedSpeedReader.setSpeed(player, speed);
        }

        @Override public Object adDetailsOf(Object media) {
            return FeedSpeedReader.adDetailsOf(media);
        }
    };

    private static volatile Feed feed = PATCHED;

    /** Shows the speeds by [anchor], [playing] checked, and hands a pick to [chosen]. Replaced by tests. */
    interface Menus {
        void show(View anchor, float playing, Chosen chosen);
    }

    interface Chosen {
        void chose(float speed);
    }

    static final Menus MENUS = (anchor, playing, chosen) -> {
        float[] speeds = ReelSpeedButton.offered();
        PopupMenu menu = new PopupMenu(anchor.getContext(), anchor);
        Menu items = menu.getMenu();
        for (int i = 0; i < speeds.length; i++) {
            items.add(0, i, i, ReelSpeedButton.labelOf(speeds[i])).setChecked(same(speeds[i], playing));
        }
        items.setGroupCheckable(0, true, true);
        menu.setOnMenuItemClickListener(item -> {
            int at = item.getItemId();
            if (at >= 0 && at < speeds.length) chosen.chose(speeds[at]);
            return true;
        });
        GlassMenu.pop(menu, anchor);
    };

    private static volatile Menus menus = MENUS;

    /** Where the button's glyph comes from: Instagram's speed glyph, white, as the reel button has it. Replaced by tests. */
    interface Glyphs {
        @Nullable Drawable of(Context context);
    }

    static final Glyphs GLYPHS = context -> ReelSpeedButton.drawable(context, null);

    private static volatile Glyphs glyphs = GLYPHS;

    /** The speed picked on a player's video, and that video. */
    private static final class Pick {
        final WeakReference<Object> media;
        final float speed;

        Pick(Object media, float speed) {
            this.media = new WeakReference<>(media);
            this.speed = speed;
        }
    }

    /** Each player's pick, by player, weakly, guarded by itself. */
    private static final Map<Object, Pick> PICKS = new WeakHashMap<>();

    /** Whether any pick may be left, so a progress with none returns at once. */
    private static volatile boolean picksLeft;

    /** The one button showing, on the main thread only. */
    @Nullable
    private static SpeedButton shown;

    private static boolean ticking;
    private static boolean refusedLogged;
    private static final ResourceIdCache ids = new ResourceIdCache();

    private static final Runnable TICK = () -> {
        ticking = false;
        tick();
    };

    private FeedSpeedButton() {
    }

    /**
     * Called in the feed video player's progress callback with the player, right after {@link FeedSeekBar} hears it:
     * puts the speed back to normal when the player moved on from a video with a pick, and puts the button on the
     * video it plays now. Returns at once with the switch off and nothing to undo. Never throws.
     */
    public static void progress(Object player) {
        try {
            if (player == null || (!picksLeft && shown == null && !on())) return;
            if (Looper.myLooper() != Looper.getMainLooper()) {
                Utils.runOnMainThread(() -> progress(player));
                return;
            }
            if (picksLeft) movedOn(player);
            if (!BackgroundWork.inFront()) return;
            update(player);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HOLD_FAST, HOOK, failure);
        }
    }

    /**
     * A held press for 2x started: Instagram's hold sets the speed from here, so every pick is forgotten and the
     * button's menu checks the speed the hold leaves. Called from {@link FeedHoldSpeed#pressed}. Never throws.
     */
    static void held() {
        if (!picksLeft) return;
        try {
            synchronized (PICKS) {
                PICKS.clear();
                picksLeft = false;
            }
            log("picks forgotten: a held press set the speed");
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HOLD_FAST, HOOK, failure);
        }
    }

    /** Whether the switch is on. Paused answers no. Never throws. */
    static boolean on() {
        try {
            return Utils.settingsReady() && Settings.FEED_SPEED_BUTTON.get();
        } catch (Throwable failure) {
            return false;
        }
    }

    /** The player's video changed since its pick: the pick goes, and the player plays at normal speed again. */
    private static void movedOn(Object player) {
        Pick pick;
        synchronized (PICKS) {
            pick = PICKS.get(player);
        }
        if (pick == null) return;
        Object media = feed.media(player);
        if (media != null && media == pick.media.get()) return;
        synchronized (PICKS) {
            PICKS.remove(player);
            picksLeft = !PICKS.isEmpty();
        }
        if (feed.setSpeed(player, NORMAL)) {
            HookStatus.counted(FamilyNames.FEED_HOLD_FAST, COUNT_BACK);
            log("the next feed video plays at normal speed again");
        }
    }

    /** The speed [player]'s [media] plays at: its pick, or normal. */
    static float playing(Object player, @Nullable Object media) {
        Pick pick;
        synchronized (PICKS) {
            pick = PICKS.get(player);
        }
        return pick != null && media != null && pick.media.get() == media ? pick.speed : NORMAL;
    }

    /**
     * Puts the button on [player]'s video, or takes it away: off with the switch, and off a video that isn't on the
     * screen, has no post or is an ad, when the button is that player's. A player off the screen leaves another
     * player's button where it is.
     */
    private static void update(Object player) {
        SpeedButton button = shown;
        if (!on()) {
            if (button != null) remove();
            return;
        }
        View cover = feed.view(player);
        ViewParent parent = cover == null ? null : cover.getParent();
        FrameLayout frame = parent instanceof FrameLayout && ((FrameLayout) parent).isShown() ? (FrameLayout) parent : null;
        Object media = frame == null ? null : feed.media(player);
        if (media == null || feed.adDetailsOf(media) != null) {
            if (button != null && button.player.get() == player) remove();
            return;
        }
        if (button == null) {
            Drawable glyph = glyphs.of(frame.getContext());
            if (glyph == null) {
                if (!refusedLogged) {
                    refusedLogged = true;
                    HookStatus.counted(FamilyNames.FEED_HOLD_FAST, COUNT_REFUSED);
                    log("no speed button: this Instagram build has no speed glyph");
                }
                return;
            }
            HookStatus.invoked(FamilyNames.FEED_HOLD_FAST);
            button = new SpeedButton(frame.getContext(), glyph);
            shown = button;
        }
        if (button.player.get() != player) button.player = new WeakReference<>(player);
        if (button.media.get() != media) button.media = new WeakReference<>(media);
        if (button.getParent() != frame) {
            if (button.getParent() instanceof ViewGroup) ((ViewGroup) button.getParent()).removeView(button);
            int size = dp(frame, SIZE_DP);
            frame.addView(button, frame.indexOfChild(cover) + 1, new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.LEFT));
        }
        place(button, frame);
        describe(button, playing(player, media));
        schedule();
    }

    /**
     * Sizes and moves [button] in [frame]: level with Instagram's sound button and as tall as it, a gap past its side
     * toward the middle of the video, or {@link #SIZE_DP} in the bottom end corner without one. It never leaves the
     * frame. Measured in the window each time, so it follows a row the seek bar lifts.
     */
    static void place(View button, FrameLayout frame) {
        int width = frame.getWidth();
        int height = frame.getHeight();
        View sound = soundButton(frame);
        int size;
        int left;
        int top;
        if (sound != null) {
            int[] at = new int[2];
            frame.getLocationInWindow(at);
            int[] there = new int[2];
            sound.getLocationInWindow(there);
            int x = there[0] - at[0];
            int y = there[1] - at[1];
            size = Math.max(dp(frame, MIN_DP), Math.min(dp(frame, MAX_DP), sound.getHeight()));
            top = y + (sound.getHeight() - size) / 2;
            boolean onTheRight = x + sound.getWidth() / 2 >= width / 2;
            left = onTheRight ? x - dp(frame, GAP_DP) - size : x + sound.getWidth() + dp(frame, GAP_DP);
        } else {
            size = dp(frame, SIZE_DP);
            int corner = dp(frame, CORNER_DP);
            boolean rtl = frame.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            left = rtl ? corner : width - corner - size;
            top = height - corner - size;
        }
        left = Math.max(0, Math.min(left, width - size));
        top = Math.max(0, Math.min(top, height - size));
        if (!(button.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) button.getLayoutParams();
        if (params.width == size && params.height == size && params.leftMargin == left && params.topMargin == top
                && params.gravity == (Gravity.TOP | Gravity.LEFT)) {
            return;
        }
        params.width = size;
        params.height = size;
        params.leftMargin = left;
        params.topMargin = top;
        params.gravity = Gravity.TOP | Gravity.LEFT;
        int padding = Math.round(size * PADDING);
        button.setPadding(padding, padding, padding, padding);
        button.setLayoutParams(params);
    }

    /**
     * Instagram's sound button on the video in [frame]: the holder of the sound icon in {@link FeedSeekBar#buttonRow},
     * when that holder is a small one of its own, else the icon. Null when there's no row, no icon showing in it, or
     * the icon lies outside the video's width.
     */
    @Nullable
    static View soundButton(FrameLayout frame) {
        ViewGroup row = FeedSeekBar.buttonRow(frame);
        if (row == null) return null;
        int id = ids.resolve(frame.getResources(), Utils.resourcePackage(frame.getContext()), FeedSeekBar.SOUND_BUTTON, false);
        if (id == 0) return null;
        View icon = shownWithId(row, id);
        if (icon == null || icon.getWidth() == 0 || icon.getHeight() == 0) return null;
        View sound = icon;
        ViewParent holder = icon.getParent();
        if (holder instanceof View && holder != row) {
            View box = (View) holder;
            if (box.getWidth() > 0 && box.getHeight() > 0 && box.getWidth() * 2 < frame.getWidth()) sound = box;
        }
        int[] at = new int[2];
        frame.getLocationInWindow(at);
        int[] there = new int[2];
        sound.getLocationInWindow(there);
        int x = there[0] - at[0];
        if (x < 0 || x + sound.getWidth() > frame.getWidth()) return null;
        return sound;
    }

    /** The first view with [id] under [group] that shows. */
    @Nullable
    private static View shownWithId(ViewGroup group, int id) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            if (child.getId() == id && child.isShown()) return child;
            if (child instanceof ViewGroup) {
                View found = shownWithId((ViewGroup) child, id);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** TalkBack's name for the button: Playback speed, with the speed when it isn't normal. */
    private static void describe(View button, float speed) {
        Context context = button.getContext();
        String text = same(speed, NORMAL) ? L10n.t(context, "Playback speed")
                : L10n.f(context, "Playback speed, %1$s", ReelSpeedButton.labelOf(speed));
        CharSequence was = button.getContentDescription();
        if (was == null || !text.contentEquals(was)) button.setContentDescription(text);
    }

    /** A tap: the speeds by the button, the video's own checked, and a pick goes on that video. */
    private static void tapped(SpeedButton button) {
        try {
            Object player = button.player.get();
            Object media = button.media.get();
            if (!on() || player == null || media == null || feed.media(player) != media) {
                remove();
                return;
            }
            HookStatus.counted(FamilyNames.FEED_HOLD_FAST, COUNT_TAPPED);
            menus.show(button, playing(player, media), picked -> pick(button, player, media, picked));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HOLD_FAST, HOOK, failure);
        }
    }

    /**
     * A speed picked for [player]'s [media]: on the video, kept for it until the player moves on, or a toast when it
     * didn't take or the player has another video by now.
     */
    private static void pick(View anchor, Object player, Object media, float speed) {
        try {
            if (!on()) return;
            if (feed.media(player) != media || !feed.setSpeed(player, speed)) {
                Utils.showToastShort(L10n.t(anchor.getContext(), "Speed didn't change"));
                return;
            }
            synchronized (PICKS) {
                if (same(speed, NORMAL)) {
                    PICKS.remove(player);
                } else {
                    PICKS.put(player, new Pick(media, speed));
                }
                picksLeft = !PICKS.isEmpty();
            }
            FeedHoldSpeed.picked();
            describe(anchor, speed);
            HookStatus.counted(FamilyNames.FEED_HOLD_FAST, COUNT_PICKED);
            log("a feed video plays at " + ReelSpeedButton.labelOf(speed));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HOLD_FAST, HOOK, failure);
        }
    }

    private static void schedule() {
        if (ticking) return;
        ticking = true;
        Utils.runOnMainThreadDelayed(TICK, TICK_MS);
    }

    /** While the button shows: checks it again for its player, or takes it away when the player is gone. */
    static void tick() {
        try {
            SpeedButton button = shown;
            if (button == null) return;
            Object player = button.player.get();
            if (player == null) {
                remove();
                return;
            }
            update(player);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HOLD_FAST, HOOK, failure);
        }
    }

    private static void remove() {
        SpeedButton button = shown;
        shown = null;
        if (button == null) return;
        button.setOnClickListener(null);
        if (button.getParent() instanceof ViewGroup) ((ViewGroup) button.getParent()).removeView(button);
    }

    private static boolean same(float a, float b) {
        return Math.abs(a - b) < 0.01f;
    }

    private static int dp(View view, int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }

    private static void log(String line) {
        Logger.diagnosticInfo(DiagnosticCategory.FEED_AND_NAVIGATION, SOURCE, () -> "Speed button on feed videos: " + line);
    }

    @VisibleForTesting
    static void feedForTests(Feed stand) {
        feed = stand;
    }

    @VisibleForTesting
    static void menusForTests(Menus stand) {
        menus = stand;
    }

    @VisibleForTesting
    static void glyphsForTests(Glyphs stand) {
        glyphs = stand;
    }

    @VisibleForTesting
    @Nullable
    static View buttonForTests() {
        return shown;
    }

    /** Gives Instagram's [name] view id the value [id] in tests, here and in {@link FeedSeekBar}. */
    @VisibleForTesting
    static void idForTests(Context context, String name, int id) {
        ids.putForTests(Utils.resourcePackage(context), name, id);
        FeedSeekBar.idForTests(context, name, id);
    }

    @VisibleForTesting
    static void resetForTests() {
        remove();
        synchronized (PICKS) {
            PICKS.clear();
            picksLeft = false;
        }
        feed = PATCHED;
        menus = MENUS;
        glyphs = GLYPHS;
        ticking = false;
        refusedLogged = false;
        ids.clear();
    }

    /** The button: Instagram's speed glyph on a dark circle. */
    static final class SpeedButton extends ImageView {
        WeakReference<Object> player = new WeakReference<>(null);
        WeakReference<Object> media = new WeakReference<>(null);

        SpeedButton(Context context, Drawable glyph) {
            super(context);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(CIRCLE);
            setBackground(circle);
            setImageDrawable(glyph);
            setClickable(true);
            setFocusable(true);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setContentDescription(L10n.t(context, "Playback speed"));
            setOnClickListener(tapped -> tapped(this));
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            // The feed recycled the frame: the tick takes the button off unless the player brings it back.
            if (shown == this) Utils.runOnMainThread(FeedSpeedButton::tick);
        }
    }
}
