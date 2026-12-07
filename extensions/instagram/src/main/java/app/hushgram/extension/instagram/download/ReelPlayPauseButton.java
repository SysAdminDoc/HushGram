/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import kotlin.jvm.functions.Function1;

import app.hushgram.extension.instagram.reels.ReelTapAndVolume;
import app.hushgram.extension.instagram.reels.ReelViewCount;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * A pause icon in the column beside a reel, for "Play and pause button on reels" (#990). A tap pauses
 * the reel on screen, and the icon turns into a play icon that plays it again.
 *
 * <p>It joins the column the way the speaker icon does ({@link ReelMuteButton}), right in front of the
 * column's other icons, so it's the first of HushGram's icons under Save and its count. It makes up the
 * margin More takes back only when it's the last thing over More.
 *
 * <p>A tap goes through the Reels controller's own pause and resume ({@link ReelTapAndVolume#playOrPause}),
 * the calls a tap on the reel makes. The glyph is Instagram's pause or play one, read from that
 * controller each time it's drawn, and every icon is drawn again when a reel starts, after a tap or a
 * hold on the reel ends and after the icon's own tap ({@link #refresh}, {@link #settleSoon}). What a
 * screen reader says follows it too: "Pause" while the reel plays, "Play" while it's paused.
 *
 * <p>With Show view counts on reels on, the view count leaves its place under the Comment icon for one
 * right under this icon: the patch hands each list the column's render makes a column of to
 * {@link #arrange} before the column is made, and the count moves there when the list holds both.
 *
 * <p>Every part fails open. With the switch off, while paused, without Control taps and volume on Reels
 * in the build, on an ad, a card, a photo reel or a carousel, or without the glyphs, nothing joins the
 * column, the count stays where Instagram put it and nothing throws into Instagram.
 */
public final class ReelPlayPauseButton {
    private static final String SOURCE = "ReelPlayPauseButton";
    static final String COUNT_REFUSED = "reel play button not placed";
    static final String COUNT_MOVED = "view count moved under the play button";
    /** Instagram's pause and play glyphs, by name since the numbers change from build to build. */
    static final String[] PAUSE_NAMES = {"basel_icons_svg_pause", "instagram_pause_filled_24"};
    static final String[] PLAY_NAMES = {"basel_icons_svg_play", "instagram_play_filled_24"};
    /** A post's media_type for a photo and for a carousel, which no tap pauses. */
    static final int PHOTO = 1;
    static final int CAROUSEL = 8;
    /** How many icons are remembered to draw again, the newest kept. */
    static final int REMEMBERED = 8;
    /** How long after a tap or a hold ends the icons look again, since a pause lands a moment later. */
    static final long[] SETTLE_MS = {150, 600};

    /** Instagram's glyphs, looked up once: 0 until then, -1 when this build has none. */
    static volatile int glyphPause;
    static volatile int glyphPlay;
    /** Whether Control taps and volume on Reels is in the build: 0 until asked, 1 yes, -1 no. */
    static volatile int tapAndVolume;
    private static volatile boolean logged;
    private static volatile boolean movedLogged;
    private static volatile boolean redrawPosted;
    private static final ArrayDeque<WeakReference<Toggle>> toggles = new ArrayDeque<>();
    /** The icon this thread's render made last, so {@link #arrange} can find it in the column's list. */
    private static final ThreadLocal<WeakReference<Object>> made = new ThreadLocal<>();

    private ReelPlayPauseButton() {
    }

    /** The reel on screen's player. {@link #PATCHED} goes to {@link ReelTapAndVolume}; tests stand in. */
    interface Player {
        /** 1 playing, 0 paused, -1 when it can't be told. */
        int playing();

        /** Pauses it when it plays and plays it when it's paused. False when nothing changed. */
        boolean playOrPause();
    }

    static final Player PATCHED = new Player() {
        @Override public int playing() {
            return ReelTapAndVolume.playing();
        }

        @Override public boolean playOrPause() {
            return ReelTapAndVolume.playOrPause();
        }
    };

    static volatile Player player = PATCHED;

    /** A post's media_type. {@link InstagramMedia#mediaType} unless a test stands in. */
    interface MediaTypes {
        @Nullable
        Integer of(Object media);
    }

    static volatile MediaTypes mediaTypes = InstagramMedia::mediaType;

    /** Whether the icon's own switch is on. Paused answers no. Never throws. */
    public static boolean on() {
        try {
            return enabled();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel play button switch", failure);
            return false;
        }
    }

    /**
     * Called as the column beside a reel is composed, in front of its other icons: [column] is the
     * column, [filter] the color filter Instagram gives its icons there or null, and [size] and
     * [margin] what Save was given. Answers the icon to add, or null to leave the column as it is.
     * Never throws.
     */
    @Nullable
    public static Object litho(@Nullable Object column, @Nullable Object filter, long size, long margin) {
        return make(column, filter, size, margin, false);
    }

    /** {@link #litho} where More comes next, making up the margin More takes back. Never throws. */
    @Nullable
    public static Object lithoAboveMore(@Nullable Object column, @Nullable Object filter, long size, long margin) {
        return make(column, filter, size, margin, true);
    }

    @Nullable
    private static Object make(@Nullable Object column, @Nullable Object filter, long size, long margin, boolean aboveMore) {
        made.remove();
        try {
            if (column == null || !enabled()) return null;
            HookStatus.invoked(FamilyNames.REEL_DOWNLOAD);
            Object item = ReelDownloadButton.bridge.item(column);
            if (item == null || !ReelDownloadButton.ORGANIC.equals(ReelDownloadButton.bridge.kind(item))) return null;
            if (still(item)) return null;
            Context context = Utils.getContext();
            Toggle toggle = context == null ? null : toggle(context, filter instanceof ColorFilter ? (ColorFilter) filter : null);
            Object icon = null;
            if (toggle != null) {
                // The last thing over More makes up the margin More takes back. With the view count
                // coming under this icon, that's the count when none of the other icons shows.
                long under = aboveMore && ReelViewCount.lastBuilt() == null && !ReelMuteButton.shows(column)
                        && !ReelFullScreenButton.shows(column) && !ReelSpeedButton.shows(column) && !ReelTextButton.shows(column)
                        && !ReelSoundButton.shows(column) && !ReelBlockButton.shows(column)
                        && !ReelInterestedButton.shows(column) && !ReelNotInterestedButton.shows(column) && !ReelDownloadButton.shows(column)
                        ? ReelDownloadButton.underAboveMore(column, context, margin) : margin;
                icon = ReelColumnFit.icon(ReelNotInterestedButton.centered(context.getResources(), toggle),
                        new Spoken(L10n.t(context, "Pause"), L10n.t(context, "Play")), new Click(), size, under);
            }
            if (icon == null) {
                HookStatus.counted(FamilyNames.REEL_DOWNLOAD, COUNT_REFUSED);
                return null;
            }
            made.set(new WeakReference<>(icon));
            if (!logged) {
                logged = true;
                Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "reel play button added to a reel's column");
            }
            return icon;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel play button", failure);
            return null;
        }
    }

    /** Whether the reel is a photo or a carousel, which plays nothing to pause. Unknown counts as no. */
    private static boolean still(Object item) {
        Object media = ReelDownloadButton.bridge.media(item);
        Integer type = media == null ? null : mediaTypes.of(media);
        return type != null && (type == PHOTO || type == CAROUSEL);
    }

    /**
     * Called by the patch as the column's render reads a list it makes a column of, before the column
     * is made: when [list] holds both the icon this render made and the view count it built, the count
     * moves to right under the icon. Any other list, or one that can't change, stays as it is. Never
     * throws.
     */
    public static void arrange(@Nullable List<Object> list) {
        try {
            if (list == null) return;
            WeakReference<Object> held = made.get();
            Object icon = held == null ? null : held.get();
            if (icon == null) return;
            Object count = ReelViewCount.lastBuilt();
            if (count == null) return;
            int at = indexOf(list, icon);
            int was = at < 0 ? -1 : indexOf(list, count);
            if (was < 0) return;
            // Found: whatever happens next, neither is looked for again until the next render.
            made.remove();
            ReelViewCount.forgetBuilt();
            if (was == at + 1) return;
            list.remove(was);
            if (was < at) at--;
            list.add(at + 1, count);
            HookStatus.counted(FamilyNames.REEL_DOWNLOAD, COUNT_MOVED);
            if (!movedLogged) {
                movedLogged = true;
                Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "view count moved under the play button");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "view count under the play button", failure);
        }
    }

    /** Where [wanted] itself is in [list], not something equal to it, or -1. */
    private static int indexOf(List<Object> list, Object wanted) {
        for (int i = 0; i < list.size(); i++) if (list.get(i) == wanted) return i;
        return -1;
    }

    /** Whether the icon shows: its switch, with Control taps and volume on Reels in the build. Paused answers no. */
    static boolean enabled() {
        return Utils.settingsReady() && Settings.PLAY_PAUSE_BUTTON_ON_REELS.get() && tapAndVolumeInBuild();
    }

    /** Asked once, since the answer comes through reflection and never changes. */
    private static boolean tapAndVolumeInBuild() {
        int known = tapAndVolume;
        if (known == 0) {
            known = PatchFamily.REEL_TAP_AND_VOLUME.inBuild() ? 1 : -1;
            tapAndVolume = known;
        }
        return known > 0;
    }

    /**
     * A fresh icon over copies of Instagram's two glyphs, tinted with [filter] when Instagram tints the
     * column's icons, else white like them, and remembered to draw again. Null when the build lacks
     * either glyph.
     */
    @Nullable
    static Toggle toggle(Context context, @Nullable ColorFilter filter) {
        Resources resources = context.getResources();
        int pause = glyphPause;
        if (pause == 0) {
            pause = ReelNotInterestedButton.glyphId(resources, Utils.resourcePackage(context), PAUSE_NAMES);
            glyphPause = pause;
        }
        int play = glyphPlay;
        if (play == 0) {
            play = ReelNotInterestedButton.glyphId(resources, Utils.resourcePackage(context), PLAY_NAMES);
            glyphPlay = play;
        }
        if (pause <= 0 || play <= 0) return null;
        Drawable pauseGlyph = fresh(context, pause);
        Drawable playGlyph = fresh(context, play);
        if (pauseGlyph == null || playGlyph == null) return null;
        ReelNotInterestedButton.tint(pauseGlyph, filter);
        ReelNotInterestedButton.tint(playGlyph, filter);
        Toggle toggle = new Toggle(pauseGlyph, playGlyph);
        synchronized (toggles) {
            toggles.addLast(new WeakReference<>(toggle));
            while (toggles.size() > REMEMBERED) toggles.removeFirst();
        }
        return toggle;
    }

    @Nullable
    private static Drawable fresh(Context context, int id) {
        try {
            Drawable found = context.getResources().getDrawable(id, context.getTheme());
            return found == null ? null : found.mutate();
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    /** Whether the reel on screen is known to be paused, so the icons show play. */
    static boolean paused() {
        try {
            return player.playing() == 0;
        } catch (Throwable unreadable) {
            return false;
        }
    }

    /**
     * Draws every remembered icon again on the main thread, once however often it's asked before then,
     * so each shows whether the reel on screen plays. Never throws.
     */
    public static void refresh() {
        try {
            if (redrawPosted) return;
            synchronized (toggles) {
                if (toggles.isEmpty()) return;
            }
            redrawPosted = true;
            Utils.runOnMainThread(ReelPlayPauseButton::redraw);
        } catch (Throwable failure) {
            redrawPosted = false;
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel play button redraw", failure);
        }
    }

    /**
     * {@link #refresh} a little after a tap or a hold on a reel ends, and again a little later, since
     * the reel pauses or plays a moment after Instagram takes the touch. Nothing while no icon was
     * made. Never throws.
     */
    public static void settleSoon() {
        try {
            synchronized (toggles) {
                if (toggles.isEmpty()) return;
            }
            for (long delay : SETTLE_MS) Utils.runOnMainThreadDelayed(ReelPlayPauseButton::refresh, delay);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel play button redraw", failure);
        }
    }

    static void redraw() {
        redrawPosted = false;
        List<Toggle> live = new ArrayList<>();
        synchronized (toggles) {
            for (Iterator<WeakReference<Toggle>> it = toggles.iterator(); it.hasNext(); ) {
                Toggle toggle = it.next().get();
                if (toggle == null) it.remove();
                else live.add(toggle);
            }
        }
        for (Toggle toggle : live) toggle.invalidateSelf();
    }

    /** Back to how a fresh start finds it. */
    static void resetForTests() {
        glyphPause = 0;
        glyphPlay = 0;
        tapAndVolume = 0;
        logged = false;
        movedLogged = false;
        redrawPosted = false;
        player = PATCHED;
        mediaTypes = InstagramMedia::mediaType;
        made.remove();
        synchronized (toggles) {
            toggles.clear();
        }
    }

    static int rememberedForTests() {
        synchronized (toggles) {
            return toggles.size();
        }
    }

    /** Instagram's pause glyph, or its play one while the reel on screen is known to be paused. */
    static final class Toggle extends Drawable implements Drawable.Callback {
        final Drawable pause;
        final Drawable play;

        Toggle(Drawable pause, Drawable play) {
            this.pause = pause;
            this.play = play;
            pause.setCallback(this);
            play.setCallback(this);
        }

        /** The glyph drawn now: play only while the reel on screen is known to be paused. */
        Drawable showing() {
            return paused() ? play : pause;
        }

        @Override protected void onBoundsChange(@NonNull Rect bounds) {
            pause.setBounds(bounds);
            play.setBounds(bounds);
        }

        @Override public void draw(@NonNull Canvas canvas) {
            showing().draw(canvas);
        }

        @Override public int getIntrinsicWidth() {
            return pause.getIntrinsicWidth();
        }

        @Override public int getIntrinsicHeight() {
            return pause.getIntrinsicHeight();
        }

        @Override public void setAlpha(int alpha) {
            pause.setAlpha(alpha);
            play.setAlpha(alpha);
        }

        @Override public void setColorFilter(@Nullable ColorFilter filter) {
            pause.setColorFilter(filter);
            play.setColorFilter(filter);
        }

        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override public void invalidateDrawable(@NonNull Drawable who) {
            invalidateSelf();
        }

        @Override public void scheduleDrawable(@NonNull Drawable who, @NonNull Runnable what, long when) {
            scheduleSelf(what, when);
        }

        @Override public void unscheduleDrawable(@NonNull Drawable who, @NonNull Runnable what) {
            unscheduleSelf(what);
        }
    }

    /**
     * What a screen reader says for the icon, read again each time it's read: [pause] while the reel
     * plays, [play] while it's known to be paused, like the glyph.
     */
    static final class Spoken implements CharSequence {
        final String pause;
        final String play;

        Spoken(String pause, String play) {
            this.pause = pause;
            this.play = play;
        }

        private String now() {
            return paused() ? play : pause;
        }

        @Override public int length() {
            return now().length();
        }

        @Override public char charAt(int index) {
            return now().charAt(index);
        }

        @NonNull
        @Override public CharSequence subSequence(int start, int end) {
            return now().subSequence(start, end);
        }

        @NonNull
        @Override public String toString() {
            return now();
        }
    }

    /** A tap on the icon: the reel on screen pauses, or plays again when it was paused. */
    static final class Click implements Function1<Object, Object> {
        @Override public Object invoke(Object event) {
            try {
                if (!enabled()) return null;
                HookStatus.counted(FamilyNames.REEL_DOWNLOAD, "reel play button tapped");
                if (!player.playOrPause()) Utils.showToastShort(L10n.t("Playback didn't change"));
                refresh();
                settleSoon();
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel play button tap", failure);
            }
            return null;
        }
    }
}
