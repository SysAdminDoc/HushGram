/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

/**
 * Changes the pitch of 16-bit PCM sound as it is recorded, for {@link VoiceChanger} (#733). Plain Java,
 * no native code, and cheap enough for a 10 ms buffer at 48 kHz on a slow phone: a few multiplies and two
 * table reads a sample.
 *
 * <p>The pitch moves with a delay line read by two taps half a window apart. Each tap's delay slides
 * steadily, which plays the sound back faster or slower and so moves its pitch by the ratio, and jumps
 * back by a whole window when it runs out. Each tap is faded by sin² of its place in the window, so a tap
 * is silent right where it jumps and the two fades always add to one. The delay never goes past one
 * window ({@link #WINDOW_SECONDS}), however long the call, so nothing builds up.
 *
 * <p>The robot voice is ring modulation: each sample times a slow sine ({@link #ROBOT_HZ}). It adds no
 * delay at all.
 *
 * <p>One shifter holds the state of one recording, so it belongs to one thread. Samples come
 * interleaved by channel, and a buffer may end in the middle of a frame; the next buffer carries on
 * from the channel it stopped at. Output never leaves the 16-bit range.
 */
public final class PitchShifter {
    /** The delay line's window, in seconds. Long enough for a low voice's period, short enough not to echo. */
    static final double WINDOW_SECONDS = 0.040;

    /** The robot voice's carrier, in Hz. */
    static final double ROBOT_HZ = 50.0;

    /** Entries in the fade and sine tables, a power of two. */
    private static final int TABLE_SIZE = 4096;

    /** sin²(πx) for x in [0, 1). */
    private static final float[] FADE = new float[TABLE_SIZE];

    /** sin(2πx) for x in [0, 1). */
    private static final float[] SINE = new float[TABLE_SIZE];

    static {
        for (int i = 0; i < TABLE_SIZE; i++) {
            double x = (double) i / TABLE_SIZE;
            double s = Math.sin(Math.PI * x);
            FADE[i] = (float) (s * s);
            SINE[i] = (float) Math.sin(2 * Math.PI * x);
        }
    }

    private final int channels;
    private final boolean ring;

    /** Pitch: the window in frames. */
    private final int window;

    /** Pitch: ring size minus one; the ring holds a whole window and a little more. */
    private final int mask;

    /** Pitch: one ring of past samples a channel. */
    private final float[][] past;

    /** Pitch: how far the first tap's place in the window moves each frame. Negative to raise the pitch. */
    private final double step;

    /** Robot: how far the carrier's phase moves each frame. */
    private final double carrierStep;

    /** Where the next frame goes in the rings. */
    private int write;

    /** The first tap's place in the window, or the carrier's phase, in [0, 1). */
    private double phase;

    /** The channel the next sample belongs to, carried across buffers that end mid-frame. */
    private int channel;

    private PitchShifter(int sampleRate, int channels, boolean ring, double ratio, double carrierHz) {
        if (sampleRate <= 0) throw new IllegalArgumentException("sample rate " + sampleRate);
        if (channels <= 0) throw new IllegalArgumentException("channels " + channels);
        this.channels = channels;
        this.ring = ring;
        if (ring) {
            window = 0;
            mask = 0;
            past = null;
            step = 0;
            carrierStep = carrierHz / sampleRate;
        } else {
            if (!(ratio > 0)) throw new IllegalArgumentException("ratio " + ratio);
            window = Math.max(32, (int) Math.round(WINDOW_SECONDS * sampleRate));
            int size = Integer.highestOneBit(window + 4) << 1;
            mask = size - 1;
            past = new float[channels][size];
            step = (1.0 - ratio) / window;
            carrierStep = 0;
        }
    }

    /** A shifter that moves the pitch by [ratio]: under 1 lowers it, over 1 raises it. */
    public static PitchShifter pitch(int sampleRate, int channels, double ratio) {
        return new PitchShifter(sampleRate, channels, false, ratio, 0);
    }

    /** A shifter that ring-modulates the sound with a sine of [carrierHz]. */
    public static PitchShifter robot(int sampleRate, int channels, double carrierHz) {
        return new PitchShifter(sampleRate, channels, true, 1, carrierHz);
    }

    /** The most delay this shifter adds, in frames. */
    public int maxDelayFrames() {
        return window;
    }

    /** Changes samples[offset, offset + count) in place. A count of zero or less does nothing. */
    public void process(short[] samples, int offset, int count) {
        if (count <= 0) return;
        if (ring) {
            ringModulate(samples, offset, count);
        } else {
            shiftPitch(samples, offset, count);
        }
    }

    private void ringModulate(short[] samples, int offset, int count) {
        int c = channel;
        double p = phase;
        for (int i = offset, end = offset + count; i < end; i++) {
            float carrier = SINE[(int) (p * TABLE_SIZE) & (TABLE_SIZE - 1)];
            samples[i] = clamp(samples[i] * carrier);
            if (++c == channels) {
                c = 0;
                p += carrierStep;
                if (p >= 1) p -= 1;
            }
        }
        channel = c;
        phase = p;
    }

    private void shiftPitch(short[] samples, int offset, int count) {
        int c = channel;
        int w = write;
        double p = phase;
        int n = window;
        int m = mask;
        for (int i = offset, end = offset + count; i < end; i++) {
            float[] line = past[c];
            line[w] = samples[i];
            double second = p + 0.5;
            if (second >= 1) second -= 1;
            float fade = FADE[(int) (p * TABLE_SIZE) & (TABLE_SIZE - 1)];
            float out = fade * tap(line, w, p * n, m) + (1f - fade) * tap(line, w, second * n, m);
            samples[i] = clamp(out);
            if (++c == channels) {
                c = 0;
                w = (w + 1) & m;
                p += step;
                if (p >= 1) {
                    p -= 1;
                } else if (p < 0) {
                    p += 1;
                }
                if (!(p >= 0 && p < 1)) p = 0;
            }
        }
        channel = c;
        write = w;
        phase = p;
    }

    /** The sample [delay] frames before [write], read between the two frames around it. */
    private static float tap(float[] line, int write, double delay, int mask) {
        int whole = (int) delay;
        float part = (float) (delay - whole);
        float newer = line[(write - whole) & mask];
        float older = line[(write - whole - 1) & mask];
        return newer + (older - newer) * part;
    }

    private static short clamp(float value) {
        int rounded = Math.round(value);
        if (rounded > Short.MAX_VALUE) return Short.MAX_VALUE;
        if (rounded < Short.MIN_VALUE) return Short.MIN_VALUE;
        return (short) rounded;
    }
}
