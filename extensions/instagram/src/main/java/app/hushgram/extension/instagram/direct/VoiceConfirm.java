/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.app.Dialog;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.function.BiConsumer;

import app.hushgram.extension.instagram.feed.ConfirmDialog;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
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
 * <p>The hook fails open: with the switch off, HushGram paused, the settings not read yet, no
 * screen to ask on or anything thrown, the voice message goes as it always did.
 */
public final class VoiceConfirm {
    /** The step a failure is reported under. */
    static final String ASK = "ask before a voice message";

    /** What's counted each time a voice message waits for the question. */
    static final String ASKED = "asked before a voice message";

    /** The hand-off to the chat's host, which tests swap for a stand-in. */
    static volatile BiConsumer<Object, Object> handOff = VoiceConfirm::sendNow;

    /** The question that's up, held weakly, since it holds its activity. Main thread only. */
    @Nullable
    private static WeakReference<Dialog> open;

    private VoiceConfirm() {
    }

    /** Filled in by the patch: hands [task], the voice message's send, to the chat's host [host] as Instagram does. */
    public static void sendNow(Object host, Object task) {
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
        try {
            HookStatus.invoked(FamilyNames.ASK_BEFORE_CALL);
            if (host == null || task == null || !Utils.settingsReady() || !Settings.ASK_BEFORE_VOICE.get()) return false;
            // One question at a time: a newer voice message's question takes an older one's place.
            ConfirmDialog.drop(open());
            Dialog question = ConfirmDialog.ask(Utils.getActivity(), L10n.t("Send this voice message?"), L10n.t("Send"),
                    () -> sendAgain(host, task), null, VoiceConfirm::forget);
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
    }
}
