/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

/**
 * What {@link ReactionPushes} reads from and makes with Instagram's push check. Filled by Group
 * Instagram's notifications once every part was found; until then each answers null.
 */
public final class ReactionPushesNative {
    private ReactionPushesNative() {}

    /** The category of the push a check is about, as the server named it, or null. */
    public static String category(Object check) { return null; }

    /** Instagram's own answer that a push stays out of the shade, the one it gives for a channel turned off. */
    public static Object suppressed() { return null; }
}
