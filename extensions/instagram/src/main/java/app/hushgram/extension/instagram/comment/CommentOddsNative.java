/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

/**
 * What {@link CommentOdds} reads from Instagram's comments, a comments screen's session and the
 * posts Instagram keeps. Filled by Search comments once every one of them was found; anything
 * that can't be read answers null.
 */
public final class CommentOddsNative {
    private CommentOddsNative() {}

    /** The id of the account that wrote a comment. */
    public static String author(Object comment) { return null; }

    /** The id of the post a comment is on, as the server sent it. */
    public static String post(Object comment) { return null; }

    /** The signed-in account's id, from a comments screen's session. */
    public static String viewer(Object screen) { return null; }

    /**
     * How many comments Instagram counts on the post with id [media], as the posts Instagram keeps
     * for a comments screen's session have it, or null when it keeps no such post.
     */
    public static Integer comments(Object screen, String media) { return null; }
}
