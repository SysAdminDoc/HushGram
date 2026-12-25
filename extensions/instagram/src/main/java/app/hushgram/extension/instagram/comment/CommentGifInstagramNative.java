/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

/**
 * Filled by Save comment photo once Instagram's own save of a GIF to its favorites, and the comment
 * GIF reads it needs, have been told apart. On a build where they can't be, they stay as they are:
 * the reads answer null and {@link #save} hands nothing over, so no GIF reaches Instagram's favorites.
 */
public final class CommentGifInstagramNative {
    private CommentGifInstagramNative() {}

    /** A comment GIF's own id, as the comment's giphy_media_info lists it, or null. */
    public static Object gifId(Object gif) { return null; }

    /** The username a comment GIF's giphy_media_info lists for it, or null. */
    public static Object gifUsername(Object gif) { return null; }

    /** The size of a comment GIF rendition's GIF file, or null. */
    public static Object gifSize(Object rendition) { return null; }

    /** The size of a comment GIF rendition's WebP file, or null. */
    public static Object gifWebpSize(Object rendition) { return null; }

    /** The size of a comment GIF rendition's MP4 file, or null. */
    public static Object gifMp4Size(Object rendition) { return null; }

    /**
     * Instagram's own save of a GIF to the favorites in its GIF picker, the one it runs for a GIF in a
     * chat, for the GIF [id] by [username] whose file is [file]: its url, webp and mp4 addresses, its
     * width and height as Floats and its size, webp_size and mp4_size as Integers, in that order, each
     * one null where the comment lists none. [context] is an Activity and [session] its UserSession.
     * Answers 1 once Instagram has the save, 0 on a build without it.
     */
    public static int save(Object context, Object session, String id, String username, Object[] file) { return 0; }
}
