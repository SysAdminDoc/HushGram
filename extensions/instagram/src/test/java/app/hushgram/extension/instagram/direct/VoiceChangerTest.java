/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Voice changer in calls (#733): the pitch shifter and the buffer it changes in place. */
public class VoiceChangerTest {
    private static final int RATE = 48_000;

    /** A 10 ms buffer at 48 kHz, what WebRTC's recorders read at a time. */
    private static final int BUFFER = RATE / 100;

    /**
     * Deeper and Higher move a sine's pitch by their ratio, within 5%, once the window has filled; the
     * shifter keeps to the samples it's given, so the output is as long as the input; and a full-scale
     * sine comes out loud with no sample wrapping around the 16-bit range.
     */
    @Test
    public void pitchMovesByTheVoicesRatioWithoutClipping() {
        for (CallVoice voice : new CallVoice[] {CallVoice.DEEPER, CallVoice.HIGHER}) {
            for (double frequency : new double[] {220, 330, 440}) {
                short[] input = sine(frequency, 32_767, RATE * 3 / 2);
                short[] output = Arrays.copyOf(input, input.length + 2);
                output[input.length] = 1234;
                output[input.length + 1] = -1234;
                PitchShifter shifter = voice.shifter(RATE, 1);
                for (int at = 0; at < input.length; at += BUFFER) {
                    shifter.process(output, at, Math.min(BUFFER, input.length - at));
                }
                assertEquals("past the end stays", 1234, output[input.length]);
                assertEquals("past the end stays", -1234, output[input.length + 1]);
                double expected = frequency * voice.ratio();
                double heard = peak(output, RATE / 2, RATE / 2);
                assertTrue(voice + " at " + frequency + " Hz: heard " + heard + " Hz, expected " + expected,
                        Math.abs(heard - expected) <= expected * 0.05);
                int loudest = 0;
                int jump = 0;
                for (int i = RATE / 4; i < input.length; i++) {
                    loudest = Math.max(loudest, Math.abs(output[i]));
                    jump = Math.max(jump, Math.abs(output[i] - output[i - 1]));
                }
                assertTrue(voice + " at " + frequency + " Hz stays loud: " + loudest, loudest > 20_000);
                assertTrue(voice + " at " + frequency + " Hz never wraps: a step of " + jump, jump < 10_000);
            }
        }
    }

    /**
     * Buffers of any length give the same sound as one long buffer, stereo split mid-frame, zero-length
     * and odd-length buffers included; after a minute of talking the delay is still under one window
     * (silence for a window leaves nothing behind, and a click comes out within one).
     */
    @Test
    public void anyBufferLengthSoundsTheSameAndTheDelayStaysBounded() {
        short[] left = sine(300, 12_000, RATE);
        short[] stereo = new short[left.length * 2];
        for (int i = 0; i < left.length; i++) {
            stereo[2 * i] = left[i];
            stereo[2 * i + 1] = (short) -left[i];
        }
        for (CallVoice voice : CallVoice.values()) {
            short[] whole = stereo.clone();
            voice.shifter(RATE, 2).process(whole, 0, whole.length);
            short[] pieces = stereo.clone();
            PitchShifter shifter = voice.shifter(RATE, 2);
            int[] lengths = {441, 0, 1, 37, 960, 3, 0, 2047};
            int at = 0;
            for (int i = 0; at < pieces.length; i++) {
                int count = Math.min(lengths[i % lengths.length], pieces.length - at);
                shifter.process(pieces, at, count);
                at += count;
            }
            assertArrayEquals(voice + ": split buffers", whole, pieces);
        }

        PitchShifter shifter = CallVoice.DEEPER.shifter(RATE, 1);
        short[] talk = sine(300, 12_000, BUFFER * 6_000);
        for (int at = 0; at < talk.length; at += BUFFER) shifter.process(talk, at, BUFFER);
        int window = shifter.maxDelayFrames();
        assertEquals("a 40 ms window", 1_920, window);
        short[] quiet = new short[window + 2];
        shifter.process(quiet, 0, quiet.length);
        short[] after = new short[window + 2];
        after[0] = 20_000;
        shifter.process(after, 0, after.length);
        boolean heard = false;
        for (short sample : after) heard |= sample != 0;
        assertTrue("the click comes out within one window", heard);
        short[] silent = new short[window + 2];
        shifter.process(silent, 0, silent.length);
        assertArrayEquals("nothing older than a window is left", new short[window + 2], silent);
    }

    /**
     * The buffer is changed from its start whatever its position, in the phone's byte order, for the
     * whole samples read: an odd last byte, the bytes past the count, and the position and limit stay.
     */
    @Test
    public void theBufferChangesFromItsStartForTheSamplesRead() {
        short[] samples = {12_000, -8_000, 30_000};
        ByteBuffer buffer = ByteBuffer.allocateDirect(12).order(ByteOrder.nativeOrder());
        for (short sample : samples) buffer.putShort(sample);
        buffer.put((byte) 0x5A);
        while (buffer.hasRemaining()) buffer.put((byte) 0x11);
        buffer.order(ByteOrder.BIG_ENDIAN).position(3).limit(10);

        PitchShifter robot = CallVoice.ROBOT.shifter(RATE, 1);
        new VoiceChanger.Recording(null, robot).change(buffer, 7);

        short[] expected = samples.clone();
        CallVoice.ROBOT.shifter(RATE, 1).process(expected, 0, expected.length);
        ByteBuffer read = buffer.duplicate().order(ByteOrder.nativeOrder());
        read.clear();
        for (short sample : expected) assertEquals(sample, read.getShort());
        assertEquals("the odd byte stays", 0x5A, read.get());
        while (read.hasRemaining()) assertEquals("past the count stays", 0x11, read.get());
        assertEquals(3, buffer.position());
        assertEquals(10, buffer.limit());
    }

    private static short[] sine(double frequency, int amplitude, int length) {
        short[] out = new short[length];
        for (int i = 0; i < length; i++) {
            out[i] = (short) Math.round(amplitude * Math.sin(2 * Math.PI * frequency * i / RATE));
        }
        return out;
    }

    /** The strongest whole frequency from 50 to 2000 Hz in samples[from, from + length), by Goertzel. */
    private static double peak(short[] samples, int from, int length) {
        double best = 0;
        double bestPower = -1;
        for (int frequency = 50; frequency <= 2_000; frequency++) {
            double coefficient = 2 * Math.cos(2 * Math.PI * frequency / RATE);
            double previous = 0;
            double older = 0;
            for (int i = from; i < from + length; i++) {
                double now = samples[i] + coefficient * previous - older;
                older = previous;
                previous = now;
            }
            double power = previous * previous + older * older - coefficient * previous * older;
            if (power > bestPower) {
                bestPower = power;
                best = frequency;
            }
        }
        return best;
    }
}
