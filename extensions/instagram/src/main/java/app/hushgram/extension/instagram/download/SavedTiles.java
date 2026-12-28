/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * The green dot of Mark what you've saved on the tiles of a profile's posts grid (#1097), so the
 * posts already saved show while scrolling a profile, the way the Download icon beside a reel shows
 * them ({@link SavedDot}).
 *
 * <p>The patch calls {@link #tileBound} first thing in the grid's tile binder with the tile and the
 * media of the item it binds. With Mark what you've saved and Skip what's already saved on, the tile
 * gets the dot in its overlay, at its top start corner and a little in, clear of the carousel and
 * video glyphs Instagram puts at the top end. Like the icon's, the dot comes and goes as the list of
 * saves changes, with no new bind. A tile bound again for other media drops the old one first, and
 * with either switch off a tile gets none.
 *
 * <p>Binding runs on the main thread, and so does everything here. Never throws.
 */
public final class SavedTiles {
    /** How far in from the tile's corner the dot's box starts, in dp. */
    static final float INSET_DP = 6f;

    /** The dot each tile has in its overlay now, held weakly with the tile. Main thread only. */
    private static final Map<View, Drawable> MARKS = new WeakHashMap<>();

    /** Keeps a tile's dot in its corner when the tile is laid out at another size. */
    private static final View.OnLayoutChangeListener SIZED =
            (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> place(view);

    /** Instagram's id of a Media, and its carousel pages' own ids. Tests stand in. */
    static Function<Object, String> mediaId = InstagramMedia::mediaId;
    static Function<Object, List<String>> pageIds = SavedDot::pageIds;

    private SavedTiles() {
    }

    /** Called first in the posts grid's tile binder with the [tile] and its item's [media]. */
    public static void tileBound(@Nullable Object tile, @Nullable Object media) {
        try {
            if (!(tile instanceof View)) return;
            View view = (View) tile;
            Drawable old = MARKS.remove(view);
            if (old != null) view.getOverlay().remove(old);
            if (media == null || !SavedDot.wanted()) return;
            // A tile is no Download icon, so it never takes the progress ring.
            Drawable mark = SavedDot.mark(view.getContext(), new ColorDrawable(Color.TRANSPARENT),
                    mediaId.apply(media), pageIds.apply(media), false);
            if (!(mark instanceof SavedDot)) return;
            // The dot is drawn at the end corner, so the opposite direction puts it at the start one.
            mark.setLayoutDirection(view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                    ? View.LAYOUT_DIRECTION_LTR : View.LAYOUT_DIRECTION_RTL);
            MARKS.put(view, mark);
            view.getOverlay().add(mark);
            place(view);
            view.removeOnLayoutChangeListener(SIZED);
            view.addOnLayoutChangeListener(SIZED);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "saved dot on a grid tile", failure);
        }
    }

    /** The dot [tile] has now, or null. */
    @Nullable
    static Drawable markOf(View tile) {
        return MARKS.get(tile);
    }

    /** Gives [view]'s dot the tile's box, inset from each edge. */
    private static void place(View view) {
        Drawable mark = MARKS.get(view);
        if (mark == null) return;
        int inset = Math.round(INSET_DP * view.getResources().getDisplayMetrics().density);
        mark.setBounds(inset, inset, Math.max(inset, view.getWidth() - inset), Math.max(inset, view.getHeight() - inset));
    }
}
