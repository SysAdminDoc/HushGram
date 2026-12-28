/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for "Sound button on stories" (discussion #1278), a switch of the Start stories with sound
 * patch: a speaker button on each story that mutes or unmutes the story playing.
 *
 * <p>The button sits in the row at the bottom right of someone else's story, before Like and Share,
 * and in the header's row of buttons where that row doesn't show (your own story, a story with
 * replies off), placed the way the Mark as seen and Download buttons are ({@link StoryButtonRows}).
 * It shows Instagram's own sound on or sound off glyph for the story playing.
 *
 * <p>A tap works through the viewer's own story player, its {@code mVideoPlayer}. To unmute, the
 * patch fills {@link #unmute} with the call the player's volume key makes, which sets the account's
 * sound from the media volume and applies it to the story playing, so at zero media volume the tap
 * raises the volume one step first, as the volume key would. To mute it fills {@link #mute} with the
 * player's own mute, and {@link #soundOn} with the player's own answer. Nothing goes to Instagram's
 * servers that its own speaker and volume keys don't send.
 *
 * <p>The viewer comes from {@link StorySound}'s hooks as it's created and each time it resumes, held
 * weakly. The button itself is bound first thing in the story item binder's toolbar bind, after the
 * other buttons' hooks. With the switch off, HushGram paused, the settings not read yet, or anything
 * the patch couldn't find, no button shows and nothing throws into Instagram.
 */
public final class StorySoundButton {
    static final String HOOK = "story sound button";
    static final String TAPPED = "story sound button tapped";
    static final String COUNT_NO_GLYPH = "story sound button skipped, no speaker glyph";

    /** Instagram's speaker glyphs, by name since the numbers change from build to build (as ReelMuteButton's). */
    static final String[] SOUND_ON_NAMES = {"basel_icons_svg_sound_on", "instagram_volume_filled_24"};
    static final String[] SOUND_OFF_NAMES = {"basel_icons_svg_sound_off", "instagram_volume_off_filled_24"};

    /** When the button reads the sound again after a tap, in ms: Instagram applies it off the main thread. */
    static final long[] REREAD_MS = {300, 900};

    /** Whether a button was ever added, so a switch that was never on costs one check per story. */
    private static volatile boolean added;

    /** The story viewer last created or resumed. */
    private static volatile WeakReference<Object> viewer = new WeakReference<>(null);

    /** Instagram's two glyphs, sound on first. Replaced by tests, which have no Instagram resources. */
    static Function<Context, Drawable[]> glyphs = StorySoundButton::instagramGlyphs;

    /** Raises the media volume one step when it's at zero. Replaced by tests. */
    static Runnable volumeUp = StorySoundButton::raiseFromZero;

    private StorySoundButton() {
    }

    /** What the patch fills in, behind an interface so tests can stand in. */
    interface Player {
        /** 1 when the story playing has sound, 0 when it's muted, -1 when it can't be told. */
        int soundOn(Object viewer);

        void unmute(Object viewer);

        void mute(Object viewer);

        @Nullable
        View itemView(Object holder);
    }

    static final Player PATCHED = new Player() {
        @Override
        public int soundOn(Object viewer) {
            return StorySoundButton.soundOn(viewer);
        }

        @Override
        public void unmute(Object viewer) {
            StorySoundButton.unmute(viewer);
        }

        @Override
        public void mute(Object viewer) {
            StorySoundButton.mute(viewer);
        }

        @Override
        public View itemView(Object holder) {
            return StorySoundButton.itemView(holder);
        }
    };

    /** The button this class adds, told apart from the row's own buttons by its class. */
    static final class Speaker extends ImageView {
        Speaker(Context context) {
            super(context);
        }
    }

    /** Told by {@link StorySound}'s hooks: the story viewer being created or resumed. Never throws. */
    static void viewer(@Nullable Object current) {
        if (current != null && viewer.get() != current) viewer = new WeakReference<>(current);
    }

    /**
     * Injected in the story item binder's toolbar bind with the story's view holder, after the Mark as
     * seen, Hide Follow and Download hooks. Never throws.
     */
    public static void bind(Object holder) {
        show(holder, PATCHED, StorySoundButton::switchedOn);
    }

    /** Shows the button in [holder]'s rows while [on], and hides it otherwise. Never throws. */
    static void show(@Nullable Object holder, Player player, BooleanSupplier on) {
        try {
            boolean showing = on.getAsBoolean();
            if (!showing && !added) return;
            View root = holder == null ? null : player.itemView(holder);
            if (root == null) return;
            LinearLayout header = StoryDownloadButton.row(root, false);
            LinearLayout footer = StoryButtonRows.footer(root, FamilyNames.STORY_SOUND, showing);
            Speaker button = header == null ? null : find(header);
            if (button == null && footer != null) button = find(footer);
            Object current = viewer.get();
            if (!showing || current == null) {
                if (button != null) button.setVisibility(View.GONE);
                return;
            }
            if (header == null && footer == null) return;
            if (button == null) {
                button = create(root.getContext(), player, on);
                if (button == null) return;
                added = true;
            }
            StoryButtonRows.place(button, root, header, footer, true, StoryDownloadButton::insert, true,
                    FamilyNames.STORY_SOUND);
            StoryButtonRows.color(button);
            button.setVisibility(View.VISIBLE);
            redraw(button, player);
            // The player may come after the first story's bind.
            Speaker shown = button;
            shown.postDelayed(() -> redraw(shown, player), REREAD_MS[REREAD_MS.length - 1]);
            HookStatus.bound(FamilyNames.STORY_SOUND, HOOK);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SOUND, HOOK, failure);
        }
    }

    /**
     * A tap on [button]: mutes the story playing when it has sound, else raises a zero media volume
     * a step and unmutes it, then draws the glyph again once Instagram has applied it. A switch gone
     * off hides the button; a player that can't be read says so. Never throws.
     */
    static void tapped(Speaker button, Player player, BooleanSupplier on) {
        try {
            if (!on.getAsBoolean()) {
                button.setVisibility(View.GONE);
                return;
            }
            Object current = viewer.get();
            int sound = current == null ? -1 : player.soundOn(current);
            if (sound < 0) {
                Utils.showToastShort(L10n.t("Sound didn't change"));
                return;
            }
            if (sound == 1) {
                player.mute(current);
            } else {
                volumeUp.run();
                player.unmute(current);
            }
            HookStatus.counted(FamilyNames.STORY_SOUND, TAPPED);
            Glyph glyph = glyph(button);
            if (glyph != null) glyph.show(sound != 1);
            said(button, sound != 1);
            for (long delay : REREAD_MS) button.postDelayed(() -> redraw(button, player), delay);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SOUND, HOOK, failure);
        }
    }

    /** Draws the glyph for what the story playing has: sound off only while it's known to be muted. */
    static void redraw(Speaker button, Player player) {
        try {
            Object current = viewer.get();
            Glyph glyph = glyph(button);
            if (current == null || glyph == null) return;
            boolean sound = player.soundOn(current) != 0;
            glyph.show(sound);
            said(button, sound);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SOUND, HOOK, failure);
        }
    }

    /**
     * What a screen reader says after the button's name, On or Off with the glyph (D#1278: it read
     * "Sound" muted or not). Android 11 and up have a state for it; older ones get it in the name.
     */
    static void said(Speaker button, boolean sound) {
        String state = L10n.t(button.getContext(), sound ? "On" : "Off");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            button.setStateDescription(state);
        } else {
            button.setContentDescription(L10n.t(button.getContext(), "Sound") + ", " + state);
        }
    }

    /** Whether the button shows: its own switch. Reads off while paused. */
    static boolean switchedOn() {
        return Utils.settingsReady() && Settings.SOUND_BUTTON_ON_STORIES.get();
    }

    /** Forgets the viewer and that a button was added. */
    static void resetForTests() {
        added = false;
        viewer = new WeakReference<>(null);
    }

    @Nullable
    static Speaker find(LinearLayout row) {
        for (int i = 0; i < row.getChildCount(); i++) {
            if (row.getChildAt(i) instanceof Speaker) return (Speaker) row.getChildAt(i);
        }
        return null;
    }

    @Nullable
    private static Glyph glyph(ImageView button) {
        Drawable drawable = button.getDrawable();
        return drawable instanceof Glyph ? (Glyph) drawable : null;
    }

    @Nullable
    private static Speaker create(Context context, Player player, BooleanSupplier on) {
        Drawable[] pair = glyphs.apply(context);
        if (pair == null || pair.length != 2 || pair[0] == null || pair[1] == null) {
            HookStatus.counted(FamilyNames.STORY_SOUND, COUNT_NO_GLYPH);
            return null;
        }
        Speaker button = new Speaker(context);
        button.setImageDrawable(new Glyph(pair[0], pair[1]));
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setClickable(true);
        button.setFocusable(true);
        button.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        button.setContentDescription(L10n.t(context, "Sound"));
        TypedValue ripple = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
                && ripple.resourceId != 0) {
            button.setBackgroundResource(ripple.resourceId);
        }
        button.setOnClickListener(view -> tapped((Speaker) view, player, on));
        return button;
    }

    /** Copies of Instagram's sound on and sound off glyphs, or null when this build lacks either. */
    @Nullable
    private static Drawable[] instagramGlyphs(Context context) {
        Drawable soundOn = glyph(context, SOUND_ON_NAMES);
        Drawable soundOff = glyph(context, SOUND_OFF_NAMES);
        return soundOn == null || soundOff == null ? null : new Drawable[]{soundOn, soundOff};
    }

    @Nullable
    private static Drawable glyph(Context context, String[] names) {
        Resources resources = context.getResources();
        String pkg = Utils.resourcePackage(context);
        for (String name : names) {
            int id = resources.getIdentifier(name, "drawable", pkg);
            if (id == 0) continue;
            try {
                Drawable found = resources.getDrawable(id, context.getTheme());
                if (found != null) return found.mutate();
            } catch (RuntimeException unreadable) {
                // The next name, or none.
            }
        }
        return null;
    }

    /** One step up on the media volume when it's at zero, so the volume key's unmute has a volume to read. */
    private static void raiseFromZero() {
        Context context = Utils.getContext();
        AudioManager audio = context == null ? null : (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (audio == null || audio.getStreamVolume(AudioManager.STREAM_MUSIC) > 0) return;
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
    }

    /** Instagram's two glyphs, one drawn at a time, in the color the story's own icons take. */
    static final class Glyph extends Drawable implements Drawable.Callback, StoryButtonRows.Colored {
        final Drawable soundOn;
        final Drawable soundOff;
        boolean on = true;

        Glyph(Drawable soundOn, Drawable soundOff) {
            this.soundOn = soundOn;
            this.soundOff = soundOff;
            soundOn.setCallback(this);
            soundOff.setCallback(this);
        }

        /** Draws sound on for [on], sound off otherwise. */
        void show(boolean on) {
            if (this.on == on) return;
            this.on = on;
            invalidateSelf();
        }

        @Override public void color(int color) {
            PorterDuffColorFilter filter = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN);
            soundOn.setColorFilter(filter);
            soundOff.setColorFilter(filter);
            invalidateSelf();
        }

        @Override protected void onBoundsChange(@NonNull Rect bounds) {
            soundOn.setBounds(bounds);
            soundOff.setBounds(bounds);
        }

        @Override public void draw(@NonNull Canvas canvas) {
            (on ? soundOn : soundOff).draw(canvas);
        }

        @Override public int getIntrinsicWidth() {
            return soundOn.getIntrinsicWidth();
        }

        @Override public int getIntrinsicHeight() {
            return soundOn.getIntrinsicHeight();
        }

        @Override public void setAlpha(int alpha) {
            soundOn.setAlpha(alpha);
            soundOff.setAlpha(alpha);
        }

        @Override public void setColorFilter(@Nullable ColorFilter filter) {
            soundOn.setColorFilter(filter);
            soundOff.setColorFilter(filter);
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

    // ------------------------------------------------------------------ what the patch fills in

    /** Filled in by the patch: 1 when [viewer]'s story player has sound, 0 when it's muted, -1 unpatched or with no player. */
    public static int soundOn(Object viewer) {
        return -1;
    }

    /** Filled in by the patch: [viewer]'s story player unmuted the way its volume key does it. */
    public static void unmute(Object viewer) {
    }

    /** Filled in by the patch: [viewer]'s story player muted with its own mute. */
    public static void mute(Object viewer) {
    }

    /** Filled in by the patch: the root view of the story's view holder [holder]. */
    @Nullable
    public static View itemView(Object holder) {
        return null;
    }
}
