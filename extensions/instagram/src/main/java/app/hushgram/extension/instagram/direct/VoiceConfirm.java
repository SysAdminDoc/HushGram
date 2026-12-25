/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.app.Dialog;

import androidx.annotation.Nullable;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.function.BiConsumer;
import java.util.function.Function;

import app.hushgram.extension.instagram.feed.ConfirmDialog;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the voice message switch of the "Ask before a call" patch: a question before a
 * finished voice message goes to the chat, while "Ask before sending a voice message" is on.
 *
 * <p>When a recording ends, the chat's voice recorder delegate puts the message bar back as it
 * was and then hands the send itself, a task, to the chat's host (the delegate that logs
 * "DirectThreadFragment.sendVoiceMessage"). The patch puts {@link #send} in place of that hand-off.
 * With the switch on the task waits for "Send this voice message?": Send hands it on as Instagram
 * would have, through {@link #sendNow}, and Cancel, Back or a tap outside drop it, so nothing reaches
 * the chat. The message bar is back to normal either way.
 *
 * <p>The send is handed the recording first, and the patch hands it to {@link #recording} first thing
 * there. A dropped voice message's recording file, the absolute path the recording keeps
 * ({@link #recordingPath}, audio_&lt;time&gt;_voice_message.mp4 in Instagram's audio folder), is deleted,
 * since nothing will send it.
 *
 * <p>The hook fails open: with the switch off, HushGram paused, the settings not read yet, no
 * screen to ask on or anything thrown, the voice message goes as it always did.
 */
public final class VoiceConfirm {
    /** The step a failure is reported under. */
    static final String ASK = "ask before a voice message";

    /** What's counted each time a voice message waits for the question. */
    static final String ASKED = "asked before a voice message";

    /** What's counted each time a dropped voice message's recording file is deleted. */
    static final String DELETED = "recordings deleted after Cancel";

    /** The hand-off to the chat's host, which tests swap for a stand-in. */
    static volatile BiConsumer<Object, Object> handOff = VoiceConfirm::sendNow;

    /** Where a recording keeps its file, which tests swap for a stand-in. */
    static volatile Function<Object, String> pathOf = VoiceConfirm::recordingPath;

    /** The recording the last voice message send was handed. Main thread only. */
    @Nullable
    private static Object lastRecording;

    /** The question that's up, held weakly, since it holds its activity. Main thread only. */
    @Nullable
    private static WeakReference<Dialog> open;

    private VoiceConfirm() {
    }

    /** Filled in by the patch: hands [task], the voice message's send, to the chat's host [host] as Instagram does. */
    public static void sendNow(Object host, Object task) {
    }

    /** Filled in by the patch: the absolute path of [recording]'s file, or null. */
    @Nullable
    public static String recordingPath(Object recording) {
        return null;
    }

    /** The hook, first thing in the chat's voice message send: the recording it was handed. */
    public static void recording(@Nullable Object recording) {
        lastRecording = recording;
    }

    /**
     * Put by the patch in place of the hand-off of a finished voice message's send to the chat's
     * host, with that call's host and task. Hands it on at once, or after Send. Instagram's own
     * hand-off isn't caught: it fails here as it would have without the patch.
     */
    public static void send(Object host, Object task) {
        if (!hold(host, task)) handOff.accept(host, task);
    }

    /** True when the send waits for the question, false when it should go at once. Never throws. */
    static boolean hold(Object host, Object task) {
        Object made = lastRecording;
        lastRecording = null;
        try {
            HookStatus.invoked(FamilyNames.ASK_BEFORE_CALL);
            if (host == null || task == null || !Utils.settingsReady() || !Settings.ASK_BEFORE_VOICE.get()) return false;
            // One question at a time: a newer voice message's question takes an older one's place.
            ConfirmDialog.drop(open());
            Dialog question = ConfirmDialog.ask(Utils.getActivity(), L10n.t("Send this voice message?"), L10n.t("Send"),
                    () -> sendAgain(host, task), () -> discard(made), VoiceConfirm::forget);
            if (question == null) return false;
            open = new WeakReference<>(question);
            HookStatus.counted(FamilyNames.ASK_BEFORE_CALL, ASKED);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ASK_BEFORE_CALL, ASK, failure);
            return false;
        }
    }

    private static void sendAgain(Object host, Object task) {
        try {
            handOff.accept(host, task);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ASK_BEFORE_CALL, ASK, failure);
        }
    }

    /** Deletes the file of [made], a dropped voice message's recording, when it has one. Never throws. */
    private static void discard(@Nullable Object made) {
        try {
            if (made == null) return;
            String path = pathOf.apply(made);
            if (path == null || path.isEmpty()) return;
            File file = new File(path);
            if (!file.isAbsolute() || !file.isFile() || !file.delete()) return;
            HookStatus.counted(FamilyNames.ASK_BEFORE_CALL, DELETED);
            Logger.printDebug(() -> "Ask before sending a voice message: Cancel, recording deleted");
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ASK_BEFORE_CALL, ASK, failure);
        }
    }

    /** The question that's up, or null. */
    @Nullable
    static Dialog open() {
        WeakReference<Dialog> held = open;
        return held == null ? null : held.get();
    }

    /** Lets go of [gone] once it's gone, unless a newer question has taken its place. */
    private static void forget(Dialog gone) {
        Dialog up = open();
        if (up == null || up == gone) open = null;
    }

    /** Lets a test start without a question from an earlier one. */
    static void resetForTests() {
        open = null;
        handOff = VoiceConfirm::sendNow;
        pathOf = VoiceConfirm::recordingPath;
        lastRecording = null;
    }
}
