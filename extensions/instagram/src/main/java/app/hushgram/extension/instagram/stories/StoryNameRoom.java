/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.ResourceIdCache;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Keeps the name on a story readable when HushGram's buttons crowd its header (#1052).
 *
 * <p>The name and the time sit in the header's text box, and the buttons in the row to its right
 * ({@link StoryDownloadButton#CONTAINER}) take their width first: Instagram gives the box whatever the
 * row leaves. Download, Mark as seen, Copy text and the Speed button each add a 48dp box there, so on a
 * narrow phone with a few of them on, and the long time Show a story's exact time writes, the name
 * was cut down to a dot or three.
 *
 * <p>Each button HushGram puts in the row is noted here, and the row is looked at after each of its
 * layouts. While the text box is narrower than {@link #ROOM_DP}, HushGram's icon buttons take
 * {@link #COMPACT_DP} of the row's width instead of 48dp, which still fits their 24dp icons, so the
 * name gets that room back. They take their full box again once the text box would stay wide enough
 * with it, so a header doesn't switch back and forth. Instagram's own buttons and the Speed button's
 * text keep their size. Nothing here hides a button. Never throws.
 */
final class StoryNameRoom {
    /** The header's box holding the name and the time, under the name Instagram's resources give it. */
    static final String TEXT = "reel_viewer_text_container";

    /** How wide the text box has to be, in dp, before HushGram's buttons take their full boxes. */
    static final int ROOM_DP = 200;

    /** The full box of each of HushGram's header buttons, and the narrow one, in dp. */
    static final int FULL_DP = 48;
    static final int COMPACT_DP = 32;

    /** What the diagnostic report counts each time a header's buttons were made narrower. */
    static final String COUNT = "story headers given room for the name";

    private static final String HOOK = "story name room";
    private static final ResourceIdCache IDS = new ResourceIdCache();
    private static final Set<View> OURS = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<View> WATCHED = Collections.newSetFromMap(new WeakHashMap<>());
    private static volatile boolean logged;

    private static final View.OnLayoutChangeListener LAID_OUT =
            (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                if (view instanceof LinearLayout) view.post(() -> fit((LinearLayout) view));
            };

    private StoryNameRoom() {
    }

    /** HushGram just put [button] in the header's [row]: it counts as one of ours, and the row is looked at from now on. */
    static void added(LinearLayout row, View button) {
        try {
            OURS.add(button);
            if (WATCHED.add(row)) row.addOnLayoutChangeListener(LAID_OUT);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, HOOK, failure);
        }
    }

    /**
     * Gives HushGram's icon buttons in [row] their narrow or their full box, whichever the text box
     * beside the row needs now, and lays the row out again when that changed. True when it changed.
     */
    static boolean fit(LinearLayout row) {
        try {
            View text = text(row);
            if (text == null || text.getWidth() <= 0) return false;
            float density = row.getResources().getDisplayMetrics().density;
            int full = Math.round(FULL_DP * density);
            int compact = Math.round(COMPACT_DP * density);
            int room = Math.round(ROOM_DP * density);

            List<View> icons = new ArrayList<>();
            boolean narrowed = false;
            for (int i = 0; i < row.getChildCount(); i++) {
                View child = row.getChildAt(i);
                if (!(child instanceof ImageView) || !OURS.contains(child) || child.getVisibility() == View.GONE) continue;
                if (!(child.getLayoutParams() instanceof LinearLayout.LayoutParams)) continue;
                icons.add(child);
                if (child.getLayoutParams().width == compact) narrowed = true;
            }
            if (icons.isEmpty()) return false;

            // Narrowed, the box is that much wider than it would be with full buttons.
            int wouldBe = narrowed ? text.getWidth() - (full - compact) * icons.size() : text.getWidth();
            boolean narrow = wouldBe < room;
            int width = narrow ? compact : full;
            boolean changed = false;
            for (View icon : icons) {
                ViewGroup.LayoutParams params = icon.getLayoutParams();
                if (params.width == width) continue;
                params.width = width;
                icon.setLayoutParams(params);
                changed = true;
            }
            if (!changed) return false;
            if (narrow) {
                HookStatus.counted(FamilyNames.STORY_DOWNLOAD, COUNT);
                if (!logged) {
                    logged = true;
                    Logger.printDebug(() -> "Story header: narrower buttons so the name has room");
                }
            }
            row.requestLayout();
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, HOOK, failure);
            return false;
        }
    }

    /** The text box beside [row], in the header holding both, or null. */
    @Nullable
    private static View text(LinearLayout row) {
        ViewParent parent = row.getParent();
        if (!(parent instanceof ViewGroup)) return null;
        Context context = row.getContext();
        int id = IDS.resolve(row.getResources(), Utils.resourcePackage(context), TEXT, false);
        return id == 0 ? null : ((ViewGroup) parent).findViewById(id);
    }

    @VisibleForTesting
    static void putIdForTests(Context context, int id) {
        IDS.putForTests(Utils.resourcePackage(context), TEXT, id);
    }

    @VisibleForTesting
    static void resetForTests() {
        IDS.clear();
        OURS.clear();
        WATCHED.clear();
    }
}
