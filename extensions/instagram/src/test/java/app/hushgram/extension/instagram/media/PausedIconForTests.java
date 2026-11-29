/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import android.graphics.drawable.Drawable;

/** What tests in other packages read of {@link PausedIcon}. */
public final class PausedIconForTests {
    private PausedIconForTests() { }

    /** The paused icon showing, or null. */
    public static Drawable showing() {
        return PausedIcon.showing();
    }
}
