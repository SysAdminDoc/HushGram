/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.view.View;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for Hide the cover before a reel plays, under Full screen Reels (#740).
 *
 * <p>Each reel in Instagram's viewer is a frame holding the reel's cover picture and its video, and the reel
 * video binder decides on every bind which of the two is on top. For a video reel the video goes on top, and
 * its TextureView draws nothing until the first frame arrives, so the cover underneath shows through until
 * then: up to a second on a slow phone or network, and a cover the poster picked often isn't the video's
 * first frame, so it reads as a flash of another picture. The binder hands each cover here right after it
 * sets that order ({@link #bound}). With the switch on, a cover under its video is made invisible, so the
 * reel stays black until the video starts. A cover Instagram puts on top stays: on 457 the binder does that for
 * ad reels and for reels the server flags, not for a reel's kind.
 *
 * <p>A cover HushGram hid shows again on its next bind once the switch is off or Instagram puts the cover on
 * top, unless something else changed its visibility since, which is left the way that left it.
 */
public final class ReelCover {
    /** What a cover kept out of sight until its video starts is counted under. */
    static final String COUNT_HIDDEN = "reel covers hidden until the video starts";

    /** The covers HushGram made invisible. Weak, so a cover Instagram lets go of isn't kept. */
    static final Map<View, Boolean> HIDDEN = Collections.synchronizedMap(new WeakHashMap<>());

    private ReelCover() {
    }

    /**
     * Handed a reel's cover by the reel video binder right after it decides whether the cover goes on top of
     * the video, non-zero for on top. With Hide the cover before a reel plays on and the cover under its video,
     * a visible cover is made invisible. Otherwise a cover HushGram made invisible, and still is, is shown
     * again. Never throws.
     */
    public static void bound(View cover, int onTop) {
        try {
            if (cover == null) return;
            if (onTop == 0 && Utils.settingsReady() && Settings.HIDE_REEL_COVER.get()) {
                if (cover.getVisibility() != View.VISIBLE) return;
                cover.setVisibility(View.INVISIBLE);
                HIDDEN.put(cover, Boolean.TRUE);
                HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, COUNT_HIDDEN);
                return;
            }
            if (HIDDEN.remove(cover) != null && cover.getVisibility() == View.INVISIBLE) cover.setVisibility(View.VISIBLE);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "reel cover", failure);
        }
    }
}
