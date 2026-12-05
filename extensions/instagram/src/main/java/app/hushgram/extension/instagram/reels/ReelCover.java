/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.view.View;
import android.widget.ImageView;

import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.download.InstagramMedia;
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
 * <p>A photo or a carousel with a song binds here too, its picture as the cover under a video view that plays
 * the song and never draws a frame, so hiding that cover left the reel black while the song played (#1028).
 * The binder hands its post along, and a cover whose post's {@code media_type} says photo or carousel stays.
 * With Ambient light on, those covers are kept track of too ({@link #stillCoverIn}): the light took the
 * video view that never draws, so it found nothing to glow with (#1006).
 *
 * <p>A cover HushGram hid shows again on its next bind once the switch is off, Instagram puts the cover on
 * top or the view holds a photo, unless something else changed its visibility since, which is left the way
 * that left it.
 */
public final class ReelCover {
    /** What a cover kept out of sight until its video starts is counted under. */
    static final String COUNT_HIDDEN = "reel covers hidden until the video starts";
    /** What a photo's or a carousel's cover left showing is counted under (#1028). */
    static final String COUNT_PHOTO = "reel covers kept on photos with a song";

    /** Instagram's {@code media_type} for a photo and a carousel. */
    static final int PHOTO = 1;
    static final int CAROUSEL = 8;

    /** The covers HushGram made invisible. Weak, so a cover Instagram lets go of isn't kept. */
    static final Map<View, Boolean> HIDDEN = Collections.synchronizedMap(new WeakHashMap<>());
    /** The covers whose last bind was a photo's or a carousel's, while either switch reads them (#1006). Weak too. */
    static final Map<View, Boolean> STILLS = Collections.synchronizedMap(new WeakHashMap<>());

    /** A post's media_type. {@link InstagramMedia#mediaType} unless a test stands in. */
    interface MediaTypes {
        @Nullable
        Integer of(Object post);
    }

    static volatile MediaTypes mediaTypes = InstagramMedia::mediaType;

    private ReelCover() {
    }

    /**
     * Handed a reel's cover by the reel video binder right after it decides whether the cover goes on top of
     * the video, non-zero for on top, with the binder's post. With Hide the cover before a reel plays on, the
     * cover under its video and a post that isn't a photo or a carousel, a visible cover is made invisible.
     * Otherwise a cover HushGram made invisible, and still is, is shown again. Never throws.
     */
    public static void bound(View cover, int onTop, @Nullable Object post) {
        try {
            if (cover == null) return;
            boolean ready = Utils.settingsReady();
            boolean hide = ready && Settings.HIDE_REEL_COVER.get();
            boolean still = (hide || ready && Settings.AMBIENT_LIGHT.get()) && still(post);
            if (still) {
                STILLS.put(cover, Boolean.TRUE);
            } else {
                STILLS.remove(cover);
            }
            if (onTop == 0 && hide) {
                if (still) {
                    HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, COUNT_PHOTO);
                } else {
                    if (cover.getVisibility() != View.VISIBLE) return;
                    cover.setVisibility(View.INVISIBLE);
                    HIDDEN.put(cover, Boolean.TRUE);
                    HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, COUNT_HIDDEN);
                    return;
                }
            }
            if (HIDDEN.remove(cover) != null && cover.getVisibility() == View.INVISIBLE) cover.setVisibility(View.VISIBLE);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "reel cover", failure);
        }
    }

    /**
     * The cover of a photo or a carousel with a song that shows under [frame], or null. Its video view
     * never draws, so Ambient light lights this picture in its place (#1006). Main thread only.
     */
    @Nullable
    public static ImageView stillCoverIn(@Nullable View frame) {
        if (frame == null) return null;
        synchronized (STILLS) {
            for (View cover : STILLS.keySet()) {
                if (cover instanceof ImageView && ((ImageView) cover).getDrawable() != null && cover.isShown() && within(cover, frame)) {
                    return (ImageView) cover;
                }
            }
        }
        return null;
    }

    /** Marks [cover] as a photo's, as its bind would, for Ambient light's tests. Null forgets every one. */
    public static void stillForTests(@Nullable View cover) {
        if (cover == null) {
            STILLS.clear();
        } else {
            STILLS.put(cover, Boolean.TRUE);
        }
    }

    /** Whether [view] is [frame] or sits under it. */
    private static boolean within(View view, View frame) {
        for (Object at = view; at instanceof View; at = ((View) at).getParent()) {
            if (at == frame) return true;
        }
        return false;
    }

    /** Whether [post] is a photo or a carousel, whose cover is the picture. Unknown counts as no, as before. */
    private static boolean still(@Nullable Object post) {
        Integer type = post == null ? null : mediaTypes.of(post);
        return type != null && (type == PHOTO || type == CAROUSEL);
    }
}
