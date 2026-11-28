/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Part of the "Glass tab bar" patch: the strip under a bottom sheet the floating pill keeps above the
 * navigation bar (#906).
 *
 * <p>With the pill floating, Instagram is answered 0 for the navigation bar's height, and the sheet
 * holder gets that height as a bottom margin instead (#209, #222), so a sheet's buttons stay clear of
 * the bar. The sheet's own background stopped there too, and the screen under the sheet showed through
 * the navigation bar below it, where Instagram's own sheets run down to the edge. While a sheet shows
 * on that room, this puts a strip in the sheet's color on the window's overlay, from the sheet's bottom
 * on screen down to the foot of the holder's parent, the room the margin left, so it follows the sheet
 * as it slides in and out. The overlay draws over the app and under the navigation bar's own handle.
 *
 * <p>The holder cuts its sheets off at its bottom, and the share sheet is taller than the room it shows
 * in, so a sheet ends on screen where it or the holder ends, whichever comes first (the share sheet's
 * own bottom is off the screen).
 *
 * <p>The color is read from the sheet's lowest row on screen, drawn into a one pixel bitmap at a few spots across
 * it, once per sheet. A sheet whose bottom isn't opaque there gets no strip, and it's looked at again
 * for {@link #LOOKS} frames only. A sheet sitting higher than the room gets no strip either.
 */
final class SheetFoot {
    /** Status count for each sheet that gets a strip. */
    static final String COUNT_PAINTED = "sheet foot painted";
    /** How many frames a sheet's color is looked for before the sheet is left without a strip. */
    static final int LOOKS = 12;
    /** Where across the sheet's bottom row its color is read, as shares of its width. */
    private static final float[] SPOTS = {0.5f, 0.12f, 0.88f};

    final ColorDrawable strip = new ColorDrawable(Color.TRANSPARENT);
    private WeakReference<View> shownIn = new WeakReference<>(null);
    /** The sheet the color was read from, the color, and how many times it was looked for. */
    private WeakReference<View> read = new WeakReference<>(null);
    private int color;
    private int looks;
    @Nullable private Bitmap pixel;
    @Nullable private Canvas canvas;
    private final int[] at = new int[2];

    /**
     * Shows the strip under the sheet in [holder], Instagram's bottom sheet holder, when [room], the
     * margin the holder was given above the window's foot, is more than 0, and hides it otherwise.
     * Called each frame.
     */
    void follow(View holder, int room) {
        View sheet = room > 0 ? topSheet(holder) : null;
        View decor = holder.getRootView();
        if (sheet == null || decor == null || !holder.isShown() || !(holder.getParent() instanceof View)) {
            hide();
            return;
        }
        View sheets = (View) holder.getParent();
        sheets.getLocationInWindow(at);
        int foot = at[1] + sheets.getHeight();
        holder.getLocationInWindow(at);
        int holderBottom = at[1] + holder.getHeight();
        sheet.getLocationInWindow(at);
        int top = at[1];
        // The holder cuts its sheets off at its bottom, so a sheet sliding below it, or one taller than
        // the room it shows in, like the share sheet, ends there on screen and not at its own bottom.
        int bottom = Math.min(top + sheet.getHeight(), holderBottom);        // Nothing to cover once the sheet slid out of the holder, nor under a sheet sitting higher than
        // the room it was given. A pixel either way is rounding.
        if (top >= bottom || bottom >= foot || foot - bottom > room + 1) {
            hide();
            return;
        }
        int painted = colorOf(sheet, bottom - top - 1);
        if (Color.alpha(painted) != 0xff) {
            hide();
            return;
        }
        Rect bounds = strip.getBounds();
        int left = at[0];
        int right = at[0] + sheet.getWidth();
        boolean moved = bounds.left != left || bounds.top != bottom || bounds.right != right || bounds.bottom != foot;
        if (moved) strip.setBounds(left, bottom, right, foot);
        if (strip.getColor() != painted) strip.setColor(painted);
        View current = shownIn.get();
        if (current == decor) {
            if (moved) strip.invalidateSelf();
            return;
        }
        if (current != null) current.getOverlay().remove(strip);
        decor.getOverlay().add(strip);
        shownIn = new WeakReference<>(decor);
        HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_PAINTED);
    }

    /** Takes the strip off the window it's on, if any. */
    void hide() {
        View decor = shownIn.get();
        if (decor == null) return;
        shownIn = new WeakReference<>(null);
        decor.getOverlay().remove(strip);
    }

    /** Where the strip is in its window, or null while it's off, for tests. */
    @Nullable
    Rect shown() {
        return shownIn.get() == null ? null : new Rect(strip.getBounds());
    }

    /** The last sheet in [holder] that shows, which is the one drawn on top, or null. */
    @Nullable
    static View topSheet(View holder) {
        if (!(holder instanceof ViewGroup)) return null;
        ViewGroup sheets = (ViewGroup) holder;
        for (int i = sheets.getChildCount() - 1; i >= 0; i--) {
            View sheet = sheets.getChildAt(i);
            if (sheet.getVisibility() == View.VISIBLE && sheet.getHeight() > 0 && sheet.getWidth() > 0) return sheet;
        }
        return null;
    }

    /** [sheet]'s color along [row], its lowest row on screen, read once it's opaque, or 0. */
    private int colorOf(View sheet, int row) {
        if (read.get() != sheet) {
            read = new WeakReference<>(sheet);
            color = 0;
            looks = 0;
        }
        if (Color.alpha(color) == 0xff || looks >= LOOKS) return color;
        looks++;
        color = colorAlong(sheet, row);
        return color;
    }

    /**
     * The color [sheet] draws along [row], counted from its top: the one at least two of the {@link
     * #SPOTS} agree on, else the first opaque one, else 0. A spot that can't be drawn in software, such
     * as a hardware bitmap there, is skipped.
     */
    int colorAlong(View sheet, int row) {
        int width = sheet.getWidth();
        int height = sheet.getHeight();
        if (width <= 0 || height <= 0 || row < 0) return 0;
        row = Math.min(row, height - 1);
        if (pixel == null || canvas == null) {
            pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            canvas = new Canvas(pixel);
        }
        int[] seen = new int[SPOTS.length];
        for (int i = 0; i < SPOTS.length; i++) {
            int x = Math.min(width - 1, (int) (width * SPOTS[i]));
            pixel.eraseColor(Color.TRANSPARENT);
            int saved = canvas.save();
            try {
                canvas.translate(-x, -row);
                sheet.draw(canvas);
                seen[i] = pixel.getPixel(0, 0);
            } catch (IllegalArgumentException | IllegalStateException unreadable) {
                // "Software rendering doesn't support hardware bitmaps": an image at this spot.
                seen[i] = 0;
            } finally {
                canvas.restoreToCount(saved);
            }
        }
        int first = 0;
        for (int i = 0; i < seen.length; i++) {
            if (Color.alpha(seen[i]) != 0xff) continue;
            if (first == 0) first = seen[i];
            for (int j = i + 1; j < seen.length; j++) {
                if (seen[j] == seen[i]) return seen[i];
            }
        }
        return first;
    }
}
