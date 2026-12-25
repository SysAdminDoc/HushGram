/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

/**
 * The order a profile's loaded posts and reels are shown in, from Order of loaded posts on profiles (#1096).
 * Saved by name, so the order here is only the order the list shows them in.
 */
public enum LoadedOrder {
    /** As Instagram sends them, newest first with pinned posts on top. */
    INSTAGRAM,
    /** The oldest of what has loaded first. */
    OLDEST,
    /** The most liked of what has loaded first. */
    MOST_LIKED,
    /** The most commented of what has loaded first. */
    MOST_COMMENTED
}
