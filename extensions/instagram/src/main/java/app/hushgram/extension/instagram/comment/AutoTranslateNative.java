/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

/**
 * Filled by the Translate comments automatically patch once it has found Instagram's comment rows,
 * the header with the post's caption at the top of the comments, and the See translation link under
 * a feed post's caption. Each read is a few field reads behind instance-of checks, so anything else
 * answers null or 0.
 */
public final class AutoTranslateNative {
    private AutoTranslateNative() {}

    /** The comment a comment row shows, the caption a caption header shows, a footer link itself, or null. */
    public static Object comment(Object row) { return null; }

    /**
     * The comment's or caption's translation state, one of Instagram's SHOW_ORIGINAL, LOADING,
     * SHOW_TRANSLATION and RETRY_TRANSLATION (a feed caption's Original, Translated, Loading and
     * PartiallyTranslated), or its boxed number 0 to 3 in that order where a build keeps the state as
     * a number (459), or null when Instagram doesn't offer to translate it.
     */
    public static Object state(Object comment) { return null; }

    /** The first of the two strings a tap on See translation hands over (a comment's ID, a caption's text, a feed post's ID), or null. */
    public static String first(Object comment) { return null; }

    /** The second of the two strings a tap on See translation hands over, or null. */
    public static String second(Object comment) { return null; }

    /** The comment's or caption's text as written, or null. */
    public static String text(Object comment) { return null; }

    /**
     * Asks for the row's comment's or caption's translation the way a tap on See translation does,
     * only while it still shows as written. 1 when it asked, else 0. Main thread only.
     */
    public static int translate(Object row) { return 0; }
}
