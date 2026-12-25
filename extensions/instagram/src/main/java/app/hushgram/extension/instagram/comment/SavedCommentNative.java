/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

/**
 * Filled by Copy comment after every native boundary has been validated, for Save comment (#1243). On
 * a build where the comment's getters can't be told apart they stay as they are, and a saved comment
 * keeps no post link or posting time.
 */
public final class SavedCommentNative {
    private SavedCommentNative() {}

    /** Instagram's id for this selected comment; unsupported objects answer null. */
    public static String id(Object comment) { return null; }

    /** The id of the post this selected comment is under; unsupported objects answer null. */
    public static String mediaId(Object comment) { return null; }

    /** When this selected comment went up, in seconds; unsupported objects answer null. */
    public static Long posted(Object comment) { return null; }
}
