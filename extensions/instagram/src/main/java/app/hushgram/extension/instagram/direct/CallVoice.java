/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

/** The voice {@link VoiceChanger} gives you in calls (#733). */
public enum CallVoice {
    DEEPER,
    HIGHER,
    ROBOT;

    /** The pitch ratio for a pitch voice; the robot voice keeps its pitch. */
    public double ratio() {
        switch (this) {
            case DEEPER:
                return 0.75;
            case HIGHER:
                return 1.33;
            default:
                return 1.0;
        }
    }

    /** A shifter for this voice. */
    public PitchShifter shifter(int sampleRate, int channels) {
        return this == ROBOT
                ? PitchShifter.robot(sampleRate, channels, PitchShifter.ROBOT_HZ)
                : PitchShifter.pitch(sampleRate, channels, ratio());
    }
}
