/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import androidx.annotation.Nullable;

/**
 * What the Download any story patch fills in for Highlight cover and details (#1035): the
 * highlight Instagram sent for the reel on screen, its cover's two sizes, and the counts and dates
 * it came with. Each answers null, or 0, until the patch writes it, and on a build where the patch
 * couldn't find them all.
 *
 * <p>Apart from {@link StoryDownloadButton} and {@link StoryReelReader} for the same reason: a stub
 * the phone's verifier refused would take its class down with it. Only {@link StoryHighlight}
 * reaches this class, inside its try.
 */
final class StoryHighlightReader {
    private StoryHighlightReader() { }

    /**
     * Filled in by the patch: the viewer's model of the reel [menu], the class running a story's
     * three-dot menu, opened on, for View the cover in that menu.
     */
    @Nullable
    static Object menuReel(Object menu) {
        return null;
    }

    /** Filled in by the patch: what Instagram sent for [reel], the viewer's model of the reel on screen. */
    @Nullable
    static Object response(Object reel) {
        return null;
    }

    /** Filled in by the patch: the [response]'s {@code cover_media}, which only a highlight has. */
    @Nullable
    static Object cover(Object response) {
        return null;
    }

    /** Filled in by the patch: the [cover]'s {@code cropped_image_version}, the size the profile shows. */
    @Nullable
    static Object croppedCover(Object cover) {
        return null;
    }

    /** Filled in by the patch: the [cover]'s {@code full_image_version}, the whole picture. */
    @Nullable
    static Object fullCover(Object cover) {
        return null;
    }

    /** Filled in by the patch: the address of [size], one of the cover's sizes. */
    @Nullable
    static String coverUrl(Object size) {
        return null;
    }

    /** Filled in by the patch: the width of [size] in pixels. */
    static int coverWidth(Object size) {
        return 0;
    }

    /** Filled in by the patch: the height of [size] in pixels. */
    static int coverHeight(Object size) {
        return 0;
    }

    /** Filled in by the patch: the [response]'s {@code media_count}, how many stories the highlight holds. */
    @Nullable
    static Integer storyCount(Object response) {
        return null;
    }

    /** Filled in by the patch: the [response]'s {@code created_at}, in seconds, when the highlight was made. */
    @Nullable
    static Integer madeAt(Object response) {
        return null;
    }

    /** Filled in by the patch: the [response]'s {@code latest_reel_media}, in seconds, when its newest story was posted. */
    @Nullable
    static Long newestAt(Object response) {
        return null;
    }
}
