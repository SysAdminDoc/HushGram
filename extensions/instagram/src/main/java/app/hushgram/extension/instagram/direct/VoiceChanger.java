/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.media.AudioFormat;
import android.media.AudioRecord;

import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the Voice changer in calls patch (#733): the other person on an Instagram call hears your
 * voice deeper, higher or as a robot. You hear yourself as you are, since only what goes out changes.
 *
 * <p>The patch hands {@link #recorded} each buffer of microphone sound right after a call's recording
 * thread reads it from Android's AudioRecord and before the call engine takes it. The threads are
 * WebRTC's two Java recorders, {@code org.webrtc.audio.WebRtcAudioRecord$AudioRecordThread} and
 * {@code org.webrtc.voiceengine.WebRtcAudioRecord$AudioRecordThread}. Their buffer is a direct
 * ByteBuffer that AudioRecord fills from its start in the phone's byte order, so the first
 * {@code bytes} bytes are the sound, 16-bit samples interleaved by channel. Those samples are changed
 * in place by a {@link PitchShifter} ({@link CallVoice} says which), and the buffer goes on to the call
 * engine as before.
 *
 * <p>The switch and the voice are read once, when a recording starts (each call starts a new
 * recording thread), so a change takes effect on the next call. Every recording start logs one line
 * naming the thread's class, its rate and channels and the voice or "switch off", so a log shows which
 * recorder a call used. Instagram's call engine can also record below Java, where nothing here sees
 * it; a call that logs no line went that way and keeps your own voice.
 *
 * <p>Nothing throws out of here. Anything that goes wrong leaves that buffer as Instagram read it,
 * logs once, and leaves the rest of that recording alone. Only the samples on the phone change:
 * there's no request, no setting sent anywhere, and nothing kept.
 */
public final class VoiceChanger {
    private static final String HOOK = "recorded";
    private static final String COUNT_CHANGED = "recordings changed";
    private static final String COUNT_PLAIN = "recordings left as they are";

    /** One recording's state, kept on its own thread. */
    private static final ThreadLocal<Recording> RECORDING = new ThreadLocal<>();

    private VoiceChanger() {
    }

    /**
     * Called by the patch right after a call's recording thread reads [bytes] bytes into [buffer] from
     * [record]. [thread] is the recording thread object, for the log. Never throws.
     */
    public static void recorded(Object thread, AudioRecord record, ByteBuffer buffer, int bytes) {
        try {
            if (record == null || buffer == null) return;
            Recording recording = RECORDING.get();
            if (recording == null || recording.record != record) {
                recording = start(thread, record);
                RECORDING.set(recording);
            }
            if (recording.shifter == null || bytes < 2) return;
            recording.change(buffer, bytes);
        } catch (Throwable failure) {
            try {
                Recording recording = RECORDING.get();
                if (recording == null || recording.record != record) {
                    recording = new Recording(record, null);
                    RECORDING.set(recording);
                }
                if (recording.failed) return;
                recording.failed = true;
                HookStatus.threw(FamilyNames.VOICE_CHANGER, HOOK, failure);
            } catch (Throwable ignored) {
                // The recording goes on as Instagram read it.
            }
        }
    }

    private static Recording start(Object thread, AudioRecord record) {
        HookStatus.invoked(FamilyNames.VOICE_CHANGER);
        String owner = thread == null ? "unknown" : thread.getClass().getName();
        int rate = record.getSampleRate();
        int channels = record.getChannelCount();
        int format = record.getAudioFormat();
        CallVoice voice = on() ? Settings.VOICE_CHANGER_VOICE.get() : null;
        PitchShifter shifter = null;
        String why;
        if (voice == null) {
            why = "switch off";
        } else if (format != AudioFormat.ENCODING_PCM_16BIT && format != AudioFormat.ENCODING_DEFAULT) {
            why = "not 16-bit sound (format " + format + ")";
        } else if (rate <= 0 || channels <= 0) {
            why = "no rate or channels";
        } else {
            shifter = voice.shifter(rate, channels);
            why = "voice " + voice.name();
        }
        HookStatus.counted(FamilyNames.VOICE_CHANGER, shifter == null ? COUNT_PLAIN : COUNT_CHANGED);
        String line = "Voice changer: " + owner + " started recording at " + rate + " Hz, " + channels
                + " channel(s), " + why;
        Logger.printInfo(() -> line);
        return new Recording(record, shifter);
    }

    private static boolean on() {
        return Utils.settingsReady() && Settings.VOICE_CHANGER.get();
    }

    static final class Recording {
        final AudioRecord record;
        @Nullable final PitchShifter shifter;
        boolean failed;
        @Nullable private ByteBuffer viewOf;
        @Nullable private ShortBuffer view;
        private short[] scratch = new short[0];

        Recording(AudioRecord record, @Nullable PitchShifter shifter) {
            this.record = record;
            this.shifter = shifter;
        }

        /**
         * Changes the first [bytes] bytes of [buffer], a whole number of samples (an odd last byte stays).
         * The samples are changed in a copy and written back only once that worked, so a failure leaves
         * the buffer as it was.
         */
        void change(ByteBuffer buffer, int bytes) {
            if (failed || shifter == null) return;
            int samples = Math.min(bytes, buffer.capacity()) / 2;
            if (samples <= 0) return;
            if (viewOf != buffer || view == null) {
                ByteBuffer whole = buffer.duplicate();
                whole.clear();
                view = whole.order(ByteOrder.nativeOrder()).asShortBuffer();
                viewOf = buffer;
            }
            if (scratch.length < samples) scratch = new short[samples];
            ShortBuffer shorts = view;
            shorts.clear();
            shorts.get(scratch, 0, samples);
            shifter.process(scratch, 0, samples);
            shorts.clear();
            shorts.put(scratch, 0, samples);
        }
    }
}
