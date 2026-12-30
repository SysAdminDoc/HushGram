/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

/**
 * How quickly Ambient light's glow follows what a video shows (#416). It holds no Android type and
 * reads no setting; the name a person reads is the settings screen's.
 */
public enum AmbientSpeed {
    SLOW(900, 1200, 80),
    MEDIUM(350, 450, 40),
    FAST(120, 160, 20);

    /**
     * How long between two looks at the picture, how long the glow takes to fade to a new color, and
     * the shortest wait between two steps of that fade, each one a redraw (#1201), in milliseconds.
     */
    public final int sampleMillis, fadeMillis, stepMillis;

    AmbientSpeed(int sampleMillis, int fadeMillis, int stepMillis) {
        this.sampleMillis = sampleMillis;
        this.fadeMillis = fadeMillis;
        this.stepMillis = stepMillis;
    }
}
