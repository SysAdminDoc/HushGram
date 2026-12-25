/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

/**
 * What {@link CommentSort} reads from Instagram's comments and the rows of a comments list.
 * Filled by Search comments once every one of them was found; unsupported objects answer null.
 */
public final class CommentSortNative {
    private CommentSortNative() {}

    /** A comment's id. */
    public static String pk(Object comment) { return null; }

    /** How many likes a comment has, as the server sent it. */
    public static Integer likes(Object comment) { return null; }

    /** Whether the post's owner pinned the comment. */
    public static Boolean pinned(Object comment) { return null; }

    /** The id of the comment a reply answers, null for a comment that isn't a reply. */
    public static String parent(Object comment) { return null; }

    /** A comments list row's key: a comment's id for a comment row. */
    public static String key(Object row) { return null; }
}
