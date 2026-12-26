/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.app.Dialog;
import android.content.Context;
import android.view.View;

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
 * Helper for the sticker switch of the "Ask before a like" patch: a question before an answer on a
 * story's or reel's quiz, slider or poll sticker goes, while "Ask before answering a sticker" is on.
 *
 * <p>Each sticker hands its answer to a handler of Instagram's, which sends it and then shows it on the
 * sticker: the quiz handler builds the answer, sends it and plays the right or wrong answer, the
 * slider handler sends the vote, and the poll handler queues the vote and then shows the results. The
 * patch hands each handler's arguments, the handler itself first when it has one, to {@link #quiz},
 * {@link #slider} or {@link #poll} first thing, with the handler's number. While the question is up
 * the answer is held back: Send runs the handler again with the same arguments, as Instagram would
 * have run it, through {@link #again}, which the patch fills, and that second run goes through
 * unasked. Cancel, Back or a tap outside send nothing, since the handler returns before it does
 * anything.
 *
 * <p>The hook fails open: with the switch off, HushGram paused, the settings not read yet, no
 * screen to ask on or anything thrown, the answer goes as it always did.
 */
public final class StickerConfirm {
    /** What the sticker is: a quiz, a slider or a poll. */
    static final int QUIZ = 0;
    static final int SLIDER = 1;
    static final int POLL = 2;

    /** The step a failure is reported under. */
    static final String ASK = "ask before a sticker answer";

    /** What's counted each time an answer waits for the question. */
    static final String ASKED = "asked before a sticker answer";

    /** Runs a handler again, which tests swap for a stand-in. */
    static volatile BiConsumer<Integer, Object[]> replay = StickerConfirm::again;

    /** Set while an answer the person said yes to runs again, so the hooks let it through. Main thread only. */
    private static boolean replaying;

    /** The question that's up, held weakly, since it holds its activity. Main thread only. */
    @Nullable
    private static WeakReference<Dialog> open;

    private StickerConfirm() {
    }

    /** Filled in by the patch: hands handler [site] the [arguments] it was handed, in order, again. */
    static void again(int site, Object[] arguments) {
    }

    /** Injected first thing in a quiz sticker's answer handler. True holds the answer. Never throws. */
    public static boolean quiz(int site, Object[] arguments) {
        return hold(QUIZ, site, arguments);
    }

    /** Injected first thing in a slider sticker's vote handler. True holds the vote. Never throws. */
    public static boolean slider(int site, Object[] arguments) {
        return hold(SLIDER, site, arguments);
    }

    /** Injected first thing in a poll sticker's vote handler. True holds the vote. Never throws. */
    public static boolean poll(int site, Object[] arguments) {
        return hold(POLL, site, arguments);
    }

    static boolean hold(int kind, int site, Object[] arguments) {
        try {
            HookStatus.invoked(FamilyNames.ASK_BEFORE_LIKE);
            if (replaying || arguments == null || !Utils.settingsReady() || !Settings.ASK_BEFORE_STICKER.get()) return false;
            Context context = screenOf(arguments);
            Dialog up = open();
            if (ConfirmDialog.up(up, context)) return true;
            // A question left on another screen, or one that went with its screen, can't be answered here.
            ConfirmDialog.drop(up);
            Dialog question = ConfirmDialog.ask(context, question(kind), L10n.t("Send"), () -> sendAgain(site, arguments),
                    null, StickerConfirm::forget);
            if (question == null) return false;
            open = new WeakReference<>(question);
            HookStatus.counted(FamilyNames.ASK_BEFORE_LIKE, ASKED);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ASK_BEFORE_LIKE, ASK, failure);
            return false;
        }
    }

    /** The question for a sticker of [kind]. */
    static String question(int kind) {
        if (kind == QUIZ) return L10n.t("Send this quiz answer?");
        if (kind == SLIDER) return L10n.t("Send this slider vote?");
        return L10n.t("Send this poll vote?");
    }

    /** The screen of the first view or context the handler was handed, or the one in front. */
    @Nullable
    private static Context screenOf(Object[] arguments) {
        for (Object argument : arguments) {
            if (argument instanceof View) return ((View) argument).getContext();
            if (argument instanceof Context) return (Context) argument;
        }
        return Utils.getActivity();
    }

    private static void sendAgain(int site, Object[] arguments) {
        replaying = true;
        try {
            replay.accept(site, arguments);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ASK_BEFORE_LIKE, ASK, failure);
        } finally {
            replaying = false;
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
        replaying = false;
        replay = StickerConfirm::again;
    }
}
