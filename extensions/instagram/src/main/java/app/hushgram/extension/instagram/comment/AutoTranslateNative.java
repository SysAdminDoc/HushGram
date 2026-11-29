/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

/**
 * Filled by the Translate comments automatically patch once it has found Instagram's comment rows.
 * Each read is a few field reads behind instance-of checks, so anything else answers null or 0.
 */
public final class AutoTranslateNative {
    private AutoTranslateNative() {}

    /** The comment a comment row shows, or null. */
    public static Object comment(Object row) { return null; }

    /**
     * The comment's translation state, one of Instagram's SHOW_ORIGINAL, LOADING, SHOW_TRANSLATION
     * and RETRY_TRANSLATION, or null when Instagram doesn't offer to translate it.
     */
    public static Object state(Object comment) { return null; }

    /** The first of the two IDs a tap on See translation hands over, or null. */
    public static String first(Object comment) { return null; }

    /** The second of the two IDs a tap on See translation hands over, or null. */
    public static String second(Object comment) { return null; }

    /** The comment's text as written, or null. */
    public static String text(Object comment) { return null; }

    /**
     * Asks for the row's comment's translation the way a tap on See translation does, only while it
     * still shows as written. 1 when it asked, else 0. Main thread only.
     */
    public static int translate(Object row) { return 0; }
}
