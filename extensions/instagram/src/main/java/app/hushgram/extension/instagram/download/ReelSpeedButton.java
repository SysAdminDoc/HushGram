/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Menu;
import android.view.View;
import android.widget.PopupMenu;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import kotlin.jvm.functions.Function1;

import app.hushgram.extension.instagram.misc.Fonts;
import app.hushgram.extension.instagram.misc.GlassMenu;
import app.hushgram.extension.instagram.reels.ReelSpeed;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.ScreenColors;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * A speed icon in the column beside a reel, for "Speed button on reels" (#480).
 *
 * <p>It joins the column the way the Lens icon does ({@link ReelTextButton}), right in front of the
 * column's other icons, so it only makes up the margin More takes back when none of them shows.
 *
 * <p>A tap opens a short menu of speeds, the one playing checked, and a pick goes on the reel on screen
 * through Keep the reel speed's player setter ({@link ReelSpeed#choose}). With that switch on the
 * next reels play at it too, as after Instagram's own 2x lock.
 *
 * <p>With Show the speed on the button on (#990), the icon shows the speed the reel plays at as text,
 * in the white of the column's counts and Instagram's own UI face, about as tall as the glyphs beside it,
 * and redraws whenever {@link ReelSpeed} sees the speed change:
 * a pick, a hold, a lock or the next reel starting at the kept speed. With Tap to step through speeds
 * on, a tap steps to the next speed of {@link Settings#SPEED_STEP_LIST} and a long press opens the menu.
 *
 * <p>Every part fails open. With the switch off, while paused, on an ad or a card, or without a glyph,
 * nothing joins the column and nothing throws into Instagram.
 */
public final class ReelSpeedButton {
    private static final String SOURCE = "ReelSpeedButton";
    static final String COUNT_REFUSED = "reel speed button not placed";
    static final String COUNT_STEPPED = "reel speed button stepped";
    /** The speeds a tap steps through when none, or only one, is picked. */
    static final float[] DEFAULT_STEPS = {1f, 1.5f, 2f};
    /** The speed labels remembered for a redraw, the newest last. */
    static final int REMEMBERED = 8;
    /**
     * The text's size, in sp: about the height of the like and comment glyphs down the column, so 1x and 2x
     * read as a button there rather than a count. A longer speed still shrinks to the glyph's box (#990).
     */
    static final float TEXT_SP = 18f;
    /** The text's weight: Prism Sans' semibold, as Instagram's own labels down the column (#990). */
    static final int TEXT_WEIGHT = 600;
    /** Instagram's speed glyphs, by name since the numbers change from build to build, then its timer. */
    static final String[] ICON_NAMES = {"basel_icons_svg_speed", "exo_styled_controls_speed",
            "instagram_timer_outline_24", "instagram_timer_pano_outline_24"};
    /** The speeds offered, in the order the menu lists them. 2.5x is for speech still clear past 2x (#551). */
    static final float[] SPEEDS = {0.5f, 1f, 1.5f, 1.75f, 2f, 2.5f, 3f};

    /** Instagram's glyph, looked up once: 0 until then, -1 when this build has none. */
    static volatile int glyph;
    private static volatile boolean logged;
    private static volatile boolean redrawPosted;
    private static final ArrayDeque<WeakReference<SpeedText>> texts = new ArrayDeque<>();

    private ReelSpeedButton() {
    }

    /** What a tap reads and sets. {@link #PATCHED} goes to {@link ReelSpeed}; tests stand in. */
    interface Speed {
        float playing();

        boolean choose(float speed);
    }

    static final Speed PATCHED = new Speed() {
        @Override public float playing() {
            return ReelSpeed.playing();
        }

        @Override public boolean choose(float speed) {
            return ReelSpeed.choose(speed);
        }
    };

    static volatile Speed speed = PATCHED;

    /** Shows the speeds by [anchor], [playing] checked, and hands a pick to [chosen]. Replaced by tests. */
    interface Menus {
        void show(View anchor, float playing, Chosen chosen);
    }

    interface Chosen {
        void chose(float speed);
    }

    static Menus menus = (anchor, playing, chosen) -> {
        PopupMenu menu = new PopupMenu(anchor.getContext(), anchor);
        Menu items = menu.getMenu();
        for (int i = 0; i < SPEEDS.length; i++) {
            items.add(0, i, i, label(SPEEDS[i])).setChecked(same(SPEEDS[i], playing));
        }
        items.setGroupCheckable(0, true, true);
        menu.setOnMenuItemClickListener(item -> {
            int at = item.getItemId();
            if (at >= 0 && at < SPEEDS.length) chosen.chose(SPEEDS[at]);
            return true;
        });
        GlassMenu.pop(menu, anchor);
    };

    /** Shows the speeds as a list over [activity], [playing] checked, and hands a pick to [chosen]. Replaced by tests. */
    interface Lists {
        void show(Activity activity, float playing, Chosen chosen);
    }

    static final Lists LISTS = (activity, playing, chosen) -> {
        CharSequence[] labels = new CharSequence[SPEEDS.length];
        int checked = -1;
        for (int i = 0; i < SPEEDS.length; i++) {
            labels[i] = label(SPEEDS[i]);
            if (checked < 0 && same(SPEEDS[i], playing)) checked = i;
        }
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(L10n.t(activity, "Playback speed"))
                .setSingleChoiceItems(labels, checked, (shown, which) -> {
                    shown.dismiss();
                    if (which >= 0 && which < SPEEDS.length) chosen.chose(SPEEDS[which]);
                })
                .setNegativeButton(L10n.t(activity, "Cancel"), null)
                .create();
        dialog.show();
        ScreenColors.dialog(dialog);
    };

    static volatile Lists lists = LISTS;

    /**
     * Whether a reel's three-dot menu gets Playback speed (#553): its own switch, with Keep the reel
     * speed in the build, since a pick goes through that patch's player setter. Paused answers no.
     * Never throws.
     */
    public static boolean inMenu() {
        try {
            return Utils.settingsReady() && Settings.SPEED_IN_REEL_MENU.get() && PatchFamily.KEEP_REEL_SPEED.inBuild();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu speed switch", failure);
            return false;
        }
    }

    /**
     * A tap on Playback speed in a reel's three-dot menu: the speeds as a list over [activity], the
     * one playing checked, and a pick goes on the reel on screen as the icon's does. Never throws.
     */
    static void fromMenu(@Nullable Activity activity) {
        try {
            if (activity == null || activity.isFinishing() || !inMenu()) return;
            HookStatus.counted(FamilyNames.REEL_DOWNLOAD, "reel menu speed tapped");
            lists.show(activity, speed.playing(), picked -> pickFromMenu(activity, picked));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu speed", failure);
        }
    }

    /** A speed picked from the menu's list: on the reel on screen, or a toast when it didn't take. */
    private static void pickFromMenu(Context context, float picked) {
        try {
            if (!inMenu()) return;
            if (!speed.choose(picked)) Utils.showToastShort(L10n.t(context, "Speed didn't change"));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu speed pick", failure);
        }
    }

    /** Whether the icon's own switch is on. Paused answers no. Never throws. */
    public static boolean on() {
        try {
            return enabled();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel speed button switch", failure);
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
        try {
            if (column == null || !enabled()) return null;
            HookStatus.invoked(FamilyNames.REEL_DOWNLOAD);
            Object item = ReelDownloadButton.bridge.item(column);
            if (item == null || !ReelDownloadButton.ORGANIC.equals(ReelDownloadButton.bridge.kind(item))) return null;
            Context context = Utils.getContext();
            Drawable drawable = context == null ? null : drawable(context, filter instanceof ColorFilter ? (ColorFilter) filter : null);
            Object icon = null;
            if (drawable != null) {
                if (showsSpeed()) {
                    drawable = remember(new SpeedText(drawable, context.getResources(), Fonts.uiFace(context, TEXT_WEIGHT),
                            filter instanceof ColorFilter ? (ColorFilter) filter : null));
                }
                // The last icon over More is the one that makes up the margin More takes back.
                long under = aboveMore && !ReelTextButton.shows(column) && !ReelSoundButton.shows(column)
                        && !ReelBlockButton.shows(column) && !ReelInterestedButton.shows(column) && !ReelNotInterestedButton.shows(column)
                        && !ReelDownloadButton.shows(column)
                        ? ReelDownloadButton.underAboveMore(column, context, margin) : margin;
                CharSequence description = description(context, speed.playing());
                icon = stepping()
                        ? ReelColumnFit.heldIcon(drawable, description, new Click(), new Hold(), size, under)
                        : ReelColumnFit.icon(drawable, description, new Click(), size, under);
            }
            if (icon == null) {
                HookStatus.counted(FamilyNames.REEL_DOWNLOAD, COUNT_REFUSED);
                return null;
            }
            if (!logged) {
                logged = true;
                Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "reel speed button added to a reel's column");
            }
            return icon;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel speed button", failure);
            return null;
        }
    }

    /** Whether the icon shows: its switch. Paused answers no. */
    static boolean enabled() {
        return Utils.settingsReady() && Settings.SPEED_BUTTON_ON_REELS.get();
    }

    /** Whether the icon shows the speed as text: its switch, under the icon's own. */
    static boolean showsSpeed() {
        return enabled() && Settings.SPEED_ON_BUTTON.get();
    }

    /** Whether a tap steps through the picked speeds: its switch, under the icon's own. */
    static boolean stepping() {
        return enabled() && Settings.SPEED_BUTTON_STEPS.get();
    }

    /** What TalkBack reads for the icon: Playback speed, and with the speed shown, the speed too. */
    static CharSequence description(Context context, float playing) {
        if (!showsSpeed()) return L10n.t(context, "Playback speed");
        return String.format(L10n.t(context, "Playback speed, %1$s"), label(playing));
    }

    /**
     * The speeds [text] picks, from the menu's and in its order, each once: "1,1.5,2" picks 1x, 1.5x
     * and 2x. Anything that isn't one of the menu's speeds is left out.
     */
    public static List<Float> parse(@Nullable String text) {
        List<Float> picked = new ArrayList<>();
        if (text == null) return picked;
        boolean[] seen = new boolean[SPEEDS.length];
        for (String part : text.split(",")) {
            float value;
            try {
                value = Float.parseFloat(part.trim());
            } catch (NumberFormatException notANumber) {
                continue;
            }
            for (int i = 0; i < SPEEDS.length; i++) {
                if (same(SPEEDS[i], value)) seen[i] = true;
            }
        }
        for (int i = 0; i < SPEEDS.length; i++) if (seen[i]) picked.add(SPEEDS[i]);
        return picked;
    }

    /** [speeds] as the setting keeps them: "1,1.5,2". */
    public static String join(List<Float> speeds) {
        StringBuilder text = new StringBuilder();
        for (Float each : speeds) {
            if (text.length() > 0) text.append(',');
            text.append(number(each));
        }
        return text.toString();
    }

    /** The speeds a tap steps through: the picked ones, or 1x, 1.5x and 2x when fewer than two are. */
    static float[] steps() {
        return stepsOf(Settings.SPEED_STEP_LIST.get());
    }

    /** The speeds [saved] has a tap step through: the ones it picks, or 1x, 1.5x and 2x when fewer than two. */
    public static float[] stepsOf(@Nullable String saved) {
        List<Float> picked = parse(saved);
        if (picked.size() < 2) return DEFAULT_STEPS.clone();
        float[] steps = new float[picked.size()];
        for (int i = 0; i < steps.length; i++) steps[i] = picked.get(i);
        return steps;
    }

    /** The menu's speeds, in its order, for the settings list. */
    public static float[] offered() {
        return SPEEDS.clone();
    }

    /** A speed as the menu shows it, for the settings list. */
    public static String labelOf(float speed) {
        return label(speed);
    }

    /** The speed a tap steps to from [playing]: the next picked speed above it, or the first after the last. */
    static float next(float playing, float[] steps) {
        for (float step : steps) {
            if (step > playing + 0.01f) return step;
        }
        return steps[0];
    }

    /** Whether the icon shows in [column], so an icon in front of it leaves More's margin to it. Never throws. */
    static boolean shows(@Nullable Object column) {
        try {
            if (column == null || !enabled() || glyph < 0) return false;
            Object item = ReelDownloadButton.bridge.item(column);
            return item != null && ReelDownloadButton.ORGANIC.equals(ReelDownloadButton.bridge.kind(item));
        } catch (Throwable failure) {
            return false;
        }
    }

    /** A speed as the menu shows it: 0.5x, 1x, 1.75x. */
    static String label(float speed) {
        return number(speed) + "x";
    }

    private static String number(float speed) {
        return speed == (int) speed ? String.valueOf((int) speed) : String.valueOf(speed);
    }

    private static boolean same(float a, float b) {
        return Math.abs(a - b) < 0.01f;
    }

    /**
     * A fresh copy of Instagram's glyph, tinted with [filter] when Instagram tints the column's
     * icons, else white like them. Null when the build has no such glyph.
     */
    @Nullable
    public static Drawable drawable(Context context, @Nullable ColorFilter filter) {
        Resources resources = context.getResources();
        int known = glyph;
        if (known == 0) {
            known = ReelNotInterestedButton.glyphId(resources, Utils.resourcePackage(context), ICON_NAMES);
            glyph = known;
        }
        if (known <= 0) return null;
        Drawable drawable;
        try {
            Drawable found = resources.getDrawable(known, context.getTheme());
            drawable = found == null ? null : found.mutate();
        } catch (RuntimeException unreadable) {
            return null;
        }
        if (drawable == null) return null;
        ReelNotInterestedButton.tint(drawable, filter);
        return ReelNotInterestedButton.centered(resources, drawable);
    }

    /** Back to how a fresh start finds it. */
    static void resetForTests() {
        glyph = 0;
        logged = false;
        redrawPosted = false;
        speed = PATCHED;
        lists = LISTS;
        synchronized (texts) {
            texts.clear();
        }
    }

    static int rememberedForTests() {
        synchronized (texts) {
            return texts.size();
        }
    }

    private static SpeedText remember(SpeedText text) {
        synchronized (texts) {
            texts.addLast(new WeakReference<>(text));
            while (texts.size() > REMEMBERED) texts.removeFirst();
        }
        return text;
    }

    /**
     * The speed changed: every speed label still on screen redraws, once, on the main thread.
     * {@link ReelSpeed} calls it whenever the speed it sees changes. Never throws.
     */
    public static void refresh() {
        try {
            if (redrawPosted) return;
            synchronized (texts) {
                if (texts.isEmpty()) return;
            }
            redrawPosted = true;
            Utils.runOnMainThread(ReelSpeedButton::redraw);
        } catch (Throwable failure) {
            redrawPosted = false;
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel speed button redraw", failure);
        }
    }

    static void redraw() {
        redrawPosted = false;
        List<SpeedText> live = new ArrayList<>();
        synchronized (texts) {
            for (Iterator<WeakReference<SpeedText>> it = texts.iterator(); it.hasNext(); ) {
                SpeedText text = it.next().get();
                if (text == null) it.remove();
                else live.add(text);
            }
        }
        for (SpeedText text : live) text.invalidateSelf();
    }

    /** A tap on the icon: the speeds, and a pick goes on the reel on screen; or the next picked speed. */
    static final class Click implements Function1<Object, Object> {
        @Override public Object invoke(Object event) {
            try {
                if (!enabled()) return null;
                View anchor = FeedDownloadButton.viewOf(event);
                if (anchor == null) return null;
                HookStatus.counted(FamilyNames.REEL_DOWNLOAD, "reel speed button tapped");
                if (stepping()) {
                    step(anchor);
                } else {
                    menus.show(anchor, speed.playing(), picked -> pick(anchor, picked));
                }
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel speed button tap", failure);
            }
            return null;
        }
    }

    /** A long press on the icon while a tap steps: the whole menu of speeds, as a tap opens it otherwise. */
    static final class Hold implements Function1<Object, Object> {
        @Override public Object invoke(Object event) {
            try {
                if (!enabled()) return Boolean.TRUE;
                View anchor = FeedDownloadButton.viewOf(event);
                if (anchor == null) return Boolean.TRUE;
                HookStatus.counted(FamilyNames.REEL_DOWNLOAD, "reel speed button held");
                menus.show(anchor, speed.playing(), picked -> pick(anchor, picked));
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel speed button hold", failure);
            }
            return Boolean.TRUE;
        }
    }

    /** A tap while Tap to step through speeds is on: the next picked speed goes on the reel on screen. */
    private static void step(View anchor) {
        float to = next(speed.playing(), steps());
        if (!speed.choose(to)) {
            Utils.showToastShort(L10n.t(anchor.getContext(), "Speed didn't change"));
            return;
        }
        HookStatus.counted(FamilyNames.REEL_DOWNLOAD, COUNT_STEPPED);
        Logger.printDebug(() -> "Reel speed button: a tap stepped to " + label(to));
        refresh();
    }

    /** A speed picked from the list: on the reel on screen, or a toast when it didn't take. */
    private static void pick(View anchor, float picked) {
        try {
            if (!enabled()) return;
            if (!speed.choose(picked)) Utils.showToastShort(L10n.t(anchor.getContext(), "Speed didn't change"));
            else refresh();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel speed pick", failure);
        }
    }

    /**
     * The speed playing as text, 1x or 1.5x, in the box Instagram's glyph would take: white, in Instagram's
     * own UI face [face] (the font chosen under Layout when there is one) or bold without it, about as tall
     * as the glyphs down the column, with a soft shadow like theirs, shrunk to fit a narrow box (#990).
     * TalkBack's description on the view it's drawn in follows the speed too.
     */
    static final class SpeedText extends Drawable {
        final Drawable glyph;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final float textSize;
        @Nullable String drawn;

        SpeedText(Drawable glyph, Resources resources, @Nullable Typeface face, @Nullable ColorFilter filter) {
            this.glyph = glyph;
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TEXT_SP, resources.getDisplayMetrics());
            float density = resources.getDisplayMetrics().density;
            paint.setColor(0xFFFFFFFF);
            paint.setTypeface(face != null ? face : Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setShadowLayer(1.5f * density, 0f, 0.5f * density, 0x66000000);
            if (filter != null) paint.setColorFilter(filter);
        }

        /** The text drawn now: the speed the reel on screen plays at. */
        String text() {
            float playing;
            try {
                playing = speed.playing();
            } catch (Throwable unreadable) {
                playing = 1f;
            }
            return label(playing);
        }

        @Override protected void onBoundsChange(@NonNull Rect bounds) {
            glyph.setBounds(bounds);
        }

        @Override public void draw(@NonNull Canvas canvas) {
            String text = text();
            Rect bounds = getBounds();
            float size = textSize;
            paint.setTextSize(size);
            float width = paint.measureText(text);
            if (bounds.width() > 0 && width > bounds.width()) {
                size = size * bounds.width() / width;
                paint.setTextSize(size);
            }
            Paint.FontMetrics metrics = paint.getFontMetrics();
            float baseline = bounds.exactCenterY() - (metrics.ascent + metrics.descent) / 2f;
            canvas.drawText(text, bounds.exactCenterX(), baseline, paint);
            if (!text.equals(drawn)) {
                drawn = text;
                describe(text);
            }
        }

        /** The view this is drawn in reads the new speed to TalkBack. Best effort. */
        private void describe(String text) {
            try {
                Callback callback = getCallback();
                for (int hops = 0; callback instanceof Drawable && hops < 8; hops++) {
                    callback = ((Drawable) callback).getCallback();
                }
                if (callback instanceof View) {
                    View view = (View) callback;
                    view.setContentDescription(String.format(L10n.t(view.getContext(), "Playback speed, %1$s"), text));
                }
            } catch (Throwable ignored) {
                // Only the description stays as it was.
            }
        }

        @Override public int getIntrinsicWidth() {
            return glyph.getIntrinsicWidth();
        }

        @Override public int getIntrinsicHeight() {
            return glyph.getIntrinsicHeight();
        }

        @Override public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override public void setColorFilter(@Nullable ColorFilter filter) {
            paint.setColorFilter(filter);
        }

        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
