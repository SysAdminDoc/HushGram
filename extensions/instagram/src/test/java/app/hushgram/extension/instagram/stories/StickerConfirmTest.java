/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.os.Looper;
import android.view.View;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.List;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Ask before answering a sticker: with the switch on, a quiz answer, a slider vote or a poll vote
 * waits for its question, Send runs the handler once more with what it was handed, and Cancel sends
 * nothing. Off, paused or with no screen to ask on, the answer goes at once, as before.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class StickerConfirmTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final List<Object[]> replayed = new ArrayList<>();
    private final List<Integer> sites = new ArrayList<>();
    private Activity activity;
    /** The activity in front before the test, kept here since Utils holds it weakly. */
    private Activity before;

    @Before public void start() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        before = Utils.getActivity();
        Utils.setActivity(activity);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ShadowDialog.reset();
        HookStatus.clear();
        StickerConfirm.resetForTests();
        StickerConfirm.replay = (site, arguments) -> {
            sites.add(site);
            replayed.add(arguments);
            assertFalse("the second run goes through unasked", StickerConfirm.poll(site, arguments));
        };
    }

    @After public void restore() {
        Dialog left = StickerConfirm.open();
        if (left != null) left.dismiss();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        Settings.ASK_BEFORE_STICKER.resetToDefault();
        StickerConfirm.resetForTests();
        Utils.setActivity(before);
        PauseForTests.resume();
        HookStatus.clear();
    }

    private static AlertDialog shown() {
        Dialog dialog = ShadowDialog.getLatestDialog();
        assertNotNull("a question is up", dialog);
        assertTrue(dialog.isShowing());
        return (AlertDialog) dialog;
    }

    private static void tap(AlertDialog dialog, int button) {
        dialog.getButton(button).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static String title(AlertDialog dialog) {
        return Shadows.shadowOf(dialog).getTitle().toString();
    }

    @Test public void offEveryAnswerGoesAtOnce() {
        assertFalse(Settings.ASK_BEFORE_STICKER.get());
        Object[] arguments = {new Object(), "a", 1};
        assertFalse(StickerConfirm.quiz(0, arguments));
        assertFalse(StickerConfirm.slider(1, arguments));
        assertFalse(StickerConfirm.poll(2, arguments));
        assertNull("nothing asked", ShadowDialog.getLatestDialog());
        assertTrue("nothing run again", replayed.isEmpty());
    }

    @Test public void onEachStickerAsksItsOwnQuestionAndSendRunsTheHandlerOnce() {
        Settings.ASK_BEFORE_STICKER.save(true);
        Object handler = new Object();
        Object[] quiz = {handler, "answer", 2, Boolean.TRUE};
        assertTrue("held while the question is up", StickerConfirm.quiz(0, quiz));
        AlertDialog question = shown();
        assertEquals("Send this quiz answer?", title(question));
        assertEquals("Send", question.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        assertTrue("nothing sent yet", replayed.isEmpty());
        tap(question, AlertDialog.BUTTON_POSITIVE);
        assertEquals(List.of(0), sites);
        assertSame("the same arguments, in order", quiz, replayed.get(0));
        assertNull("the question is let go", StickerConfirm.open());

        Object[] slider = {handler, 0.75d};
        assertTrue(StickerConfirm.slider(3, slider));
        AlertDialog vote = shown();
        assertEquals("Send this slider vote?", title(vote));
        tap(vote, AlertDialog.BUTTON_POSITIVE);
        assertEquals(List.of(0, 3), sites);
        assertSame(slider, replayed.get(1));

        Object[] poll = {handler, "a", "b", 1};
        assertTrue(StickerConfirm.poll(5, poll));
        AlertDialog pollVote = shown();
        assertEquals("Send this poll vote?", title(pollVote));
        tap(pollVote, AlertDialog.BUTTON_POSITIVE);
        assertEquals(List.of(0, 3, 5), sites);
        assertSame(poll, replayed.get(2));
        assertEquals(List.of(FamilyNames.ASK_BEFORE_LIKE + ": invoked 6, 0 found, 0 missing. Counted: " + StickerConfirm.ASKED + " 3"),
                HookStatus.report());
    }

    @Test public void cancelBackAndATapOutsideSendNothing() {
        Settings.ASK_BEFORE_STICKER.save(true);
        Object[] arguments = {new Object(), 1};
        assertTrue(StickerConfirm.poll(0, arguments));
        AlertDialog question = shown();
        tap(question, AlertDialog.BUTTON_NEGATIVE);
        assertFalse(question.isShowing());
        assertNull(StickerConfirm.open());

        assertTrue(StickerConfirm.quiz(0, arguments));
        AlertDialog again = shown();
        again.cancel();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue("backing out sends nothing", replayed.isEmpty());
        assertNull(StickerConfirm.open());
    }

    /** A second tap while the question is up is held without a second question, so Send sends once. */
    @Test public void aSecondTapWhileTheQuestionIsUpIsHeld() {
        Settings.ASK_BEFORE_STICKER.save(true);
        Object[] first = {new Object(), 1};
        assertTrue(StickerConfirm.poll(0, first));
        AlertDialog question = shown();
        assertTrue("the second tap is held", StickerConfirm.poll(0, new Object[]{new Object(), 2}));
        assertSame("no second question", question, ShadowDialog.getLatestDialog());
        assertEquals(1, ShadowDialog.getShownDialogs().size());
        tap(question, AlertDialog.BUTTON_POSITIVE);
        assertEquals("Send sends the first answer once", 1, replayed.size());
        assertSame(first, replayed.get(0));
    }

    /** The question goes over the screen of a view the handler was handed, or the one in front without one. */
    @Test public void theQuestionGoesOverTheHandlersScreen() {
        Settings.ASK_BEFORE_STICKER.save(true);
        Activity other = Robolectric.buildActivity(Activity.class).setup().get();
        View sticker = new View(other);
        assertTrue(StickerConfirm.slider(0, new Object[]{new Object(), sticker}));
        AlertDialog question = shown();
        assertSame("over the sticker's screen", other, unwrap(question));
        tap(question, AlertDialog.BUTTON_NEGATIVE);

        Utils.setActivity(null);
        assertFalse("no screen to ask on", StickerConfirm.poll(0, new Object[]{new Object(), 1}));
        assertTrue(replayed.isEmpty());
    }

    private static Activity unwrap(Dialog dialog) {
        android.content.Context context = dialog.getContext();
        while (context instanceof android.content.ContextWrapper && !(context instanceof Activity)) {
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        return (Activity) context;
    }

    /** Paused, unready, handed nothing or throwing, the answer goes as Instagram's. */
    @Test public void pausedUnreadyEmptyAndThrowingLetTheAnswerThrough() {
        Settings.ASK_BEFORE_STICKER.save(true);
        Object[] arguments = {new Object(), 1};
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(StickerConfirm.poll(0, arguments));
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertFalse(StickerConfirm.quiz(0, arguments)));
        SettingsContextRule.beforeThePauseIsDecided(() -> assertFalse(StickerConfirm.slider(0, arguments)));
        assertFalse("handed nothing", StickerConfirm.poll(0, null));
        assertNull("nothing asked", ShadowDialog.getLatestDialog());

        StickerConfirm.replay = (site, handed) -> {
            throw new IllegalStateException("the handler threw");
        };
        assertTrue(StickerConfirm.poll(0, arguments));
        AlertDialog question = shown();
        tap(question, AlertDialog.BUTTON_POSITIVE);
        assertFalse(question.isShowing());
        String missing = HookStatus.missing(FamilyNames.ASK_BEFORE_LIKE).toString();
        assertTrue(missing, missing.contains("'" + StickerConfirm.ASK + "'"));
        assertTrue("a later answer still asks", StickerConfirm.poll(0, arguments));
    }

    /** Unpatched, the stub runs nothing. */
    @Test public void theUnpatchedStubRunsNothing() {
        StickerConfirm.again(0, new Object[0]);
    }
}
