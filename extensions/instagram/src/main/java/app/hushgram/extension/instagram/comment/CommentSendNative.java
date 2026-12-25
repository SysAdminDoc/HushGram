/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

/**
 * Filled by Copy comment after every boundary of Send in a chat has been validated (#1244). On a
 * build where any of them can't be told, they stay as they are, so no Send in a chat row is added.
 */
public final class CommentSendNative {
    private CommentSendNative() {}

    /** The id of this selected comment; unsupported objects answer null. */
    public static String id(Object comment) { return null; }

    /**
     * Asks the comment screen behind this menu renderer to share its selected comment, as the
     * menu's own Share does. Answers 1 once asked, 0 for anything else.
     */
    public static int share(Object renderer) { return 0; }
}
