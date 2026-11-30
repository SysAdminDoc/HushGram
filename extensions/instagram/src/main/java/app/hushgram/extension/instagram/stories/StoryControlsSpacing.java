/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

/**
 * How Move story controls off the story spaces what it moves ({@link StoryButtonsRoom}).
 * {@link #INSTAGRAM}, the default, keeps the spacing Instagram gives the header's parts and lifts the
 * header as far as there's room. {@link #CENTERED} puts the header in the middle of the black above the
 * story (#948). The others leave the same gap, in dp, between every part from the name row down to the
 * Send message box (#957): the name row and progress bar, the bar and the story, the story and the seek
 * bar's time, the time and the bar, and the bar and the box. The story moves down to make the gaps even,
 * and the black left over goes above the name.
 */
public enum StoryControlsSpacing {
    INSTAGRAM(0),
    CENTERED(0),
    GAP_4(4),
    GAP_6(6),
    GAP_8(8),
    GAP_12(12);

    /** The gap between the parts, in dp, or 0 for spacing that isn't a gap. */
    public final int dp;

    StoryControlsSpacing(int dp) {
        this.dp = dp;
    }

    /** Whether this spacing leaves an even gap between the parts. */
    public boolean even() {
        return dp > 0;
    }

    /** The gap on a screen of [density], in pixels, or 0 for spacing that isn't a gap. */
    public int px(float density) {
        return Math.round(dp * density);
    }
}
