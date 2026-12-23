/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

/** What a glass test outside this package needs of {@link BlurCheck}. */
public final class BlurCheckForTests {
    private BlurCheckForTests() {
    }

    /** The phone's blurs show or draw nothing, as [draws] says. */
    public static void draws(boolean draws) {
        BlurCheck.setForTests(draws);
    }

    /** Back to a real check. */
    public static void reset() {
        BlurCheck.setForTests(null);
    }
}
