/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import java.util.EnumSet;

/** Lets a test in another package say which patches this build carries. */
public final class PatchFamilyForTests {
    private PatchFamilyForTests() {
    }

    /** The build carries [families] and nothing else, until {@link #reset()}. */
    public static void carry(PatchFamily first, PatchFamily... rest) {
        PatchFamily.inBuildForTests = EnumSet.of(first, rest);
    }

    /** Back to asking the build. */
    public static void reset() {
        PatchFamily.inBuildForTests = null;
    }
}
