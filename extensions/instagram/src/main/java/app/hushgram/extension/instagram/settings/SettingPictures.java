/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import app.hushgram.extension.instagram.misc.AccentColor;
import app.hushgram.extension.instagram.misc.AccentHue;
import app.hushgram.extension.instagram.settings.pictures.PicturePair;
import app.hushgram.extension.instagram.settings.pictures.Sketches;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;

/**
 * HushGram's side of the help sheet's pictures: which rows have one, the page's colors for it, Instagram's tab
 * icons, the labels and the line a screen reader reads, in Instagram's language. The pictures themselves are
 * {@link Sketches} drawn by {@link PicturePair}, which know nothing of HushGram.
 */
final class SettingPictures {
    /** The picture's tag in the help sheet, for the tests. */
    static final String TAG = "hushgram_help_picture";
    /** The keys whose sketch has failed, each logged once. */
    private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();

    private SettingPictures() {
    }

    /** Whether [key]'s row has a picture to show. */
    static boolean has(@Nullable String key) {
        return Sketches.of(key) != null;
    }

    /**
     * The picture of what [key]'s row titled [title] changes, or null when it has none or it can't be built.
     * Never throws.
     */
    @Nullable
    static View view(Context context, @Nullable String key, CharSequence title) {
        Sketches.Sketch sketch = Sketches.of(key);
        if (sketch == null) return null;
        try {
            CharSequence off = sketch.off != null ? sketch.off.get() : L10n.t("Off");
            CharSequence on = sketch.on != null ? sketch.on.get() : L10n.t("On");
            CharSequence said = L10n.f("Picture: %1$s, %2$s, then %3$s", title, off, on);
            PicturePair pair = new PicturePair(context, sketch, palette(ScreenColors.current()), icons(context),
                    off, on, said, failure -> failed(key, failure));
            pair.setTag(TAG);
            return pair;
        } catch (Throwable failure) {
            failed(key, failure);
            return null;
        }
    }

    /**
     * The page's colors as a picture's: the phone's screen is the page, its bezel the hairline between rows,
     * the quiet shapes the title's color faintly over the page, the changed part the accent, and the color the
     * accent setting would give Instagram's blue for that setting's own picture.
     */
    static PicturePair.Palette palette(ScreenColors colors) {
        return new PicturePair.Palette(colors.background, colors.divider,
                PicturePair.Palette.blend(colors.title, colors.background, 0.16f),
                PicturePair.Palette.blend(colors.title, colors.background, 0.09f),
                PicturePair.Palette.blend(colors.title, colors.background, 0.42f),
                colors.accent, colors.summary, pickedAccent());
    }

    /**
     * The color Instagram's blue turns into with the accent setting on: the one in use, else the one picked,
     * else the first choice's purple (a wallpaper or typed color can't be read with the switch off).
     */
    static int pickedAccent() {
        int shown = AccentColor.shade(PicturePair.Phone.INSTAGRAM_BLUE);
        if ((shown & 0xffffff) != (PicturePair.Phone.INSTAGRAM_BLUE & 0xffffff)) return shown;
        AccentHue hue = Utils.settingsReady() ? Settings.ACCENT_HUE.get() : null;
        return hue != null && hue.fill != 0 ? hue.fill : AccentHue.PURPLE.fill;
    }

    /** Instagram's own icons by name, from the app the settings run in, as the glass tab bar's sample finds them. */
    static PicturePair.Icons icons(Context context) {
        return names -> {
            String owner = Utils.resourcePackage(context);
            for (String name : names) {
                try {
                    int id = context.getResources().getIdentifier(name, "drawable", owner);
                    Drawable drawable = id == 0 ? null : context.getDrawable(id);
                    if (drawable != null) return drawable;
                } catch (RuntimeException missing) {
                    // The next name, or a plain shape.
                }
            }
            return null;
        };
    }

    private static void failed(@Nullable String key, Throwable failure) {
        if (key == null || FAILED.add(key)) {
            Logger.printInfo(() -> "Help sheet: no picture for " + key + ", its sketch failed: " + failure);
        }
    }

    /** Lets each sketch log its failure again. For tests. */
    static void forgetFailuresForTests() {
        FAILED.clear();
    }
}
