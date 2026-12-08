/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import java.util.List;

/** Lets a test in another package stand in for Instagram's Bloks launch the Likes row calls. */
public final class LikesShortcutForTests {
    private LikesShortcutForTests() {
    }

    /**
     * Instagram's Bloks launch answers [answer] from now on, and each time it's asked, the context, the link and the
     * session it was handed go on [asks] as one entry.
     */
    public static void openWith(List<Object[]> asks, boolean answer) {
        LikesShortcut.opener = (context, link, session) -> {
            asks.add(new Object[] {context, link, session});
            return answer;
        };
    }

    /** Instagram's Bloks launch throws [failure] from now on. */
    public static void openThrowing(RuntimeException failure) {
        LikesShortcut.opener = (context, link, session) -> {
            throw failure;
        };
    }

    /** Back to the patch-written launch, which answers no in a test. */
    public static void reset() {
        LikesShortcut.resetForTests();
    }
}
