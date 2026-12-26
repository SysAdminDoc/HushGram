/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import java.util.Collections;
import java.util.List;

/**
 * The stub the "Glass tab bar" patch writes, so {@link HomeReelPill} can list a tab host's screens
 * without naming Instagram's renamed fragment manager.
 */
public final class HomeReelPillTargets {
    private HomeReelPillTargets() {
    }

    /** The screens added to a tab [host], the ones its root check reads. Unpatched, none. */
    public static List<?> fragments(Object host) {
        return Collections.emptyList();
    }
}
