/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Looper;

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

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Ask before sending a voice message: with the switch on, a finished voice message's send waits for
 * "Send this voice message?", Send hands it to the chat once, and Cancel sends nothing. Off, paused or
 * with no screen to ask on, it goes at once, as before.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class VoiceConfirmTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final Object host = new Object();
    private final Object task = new Object();
    private final List<Object[]> sent = new ArrayList<>();
    private Activity activity;

    @Before public void start() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        Utils.setActivity(activity);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ShadowDialog.reset();
        HookStatus.clear();
        VoiceConfirm.resetForTests();
        VoiceConfirm.handOff = (to, what) -> sent.add(new Object[]{to, what});
    }

    @After public void restore() {
        Dialog left = VoiceConfirm.open();
        if (left != null) left.dismiss();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        Settings.ASK_BEFORE_VOICE.resetToDefault();
        VoiceConfirm.resetForTests();
        PauseForTests.resume();
        HookStatus.clear();
    }

    @Test public void offTheVoiceMessageGoesAtOnce() {
        VoiceConfirm.send(host, task);
        assertNull("nothing asked", ShadowDialog.getLatestDialog());
        assertSentOnce();
    }

    @Test public void onSendHandsItToTheChatOnce() {
        Settings.ASK_BEFORE_VOICE.save(true);
        VoiceConfirm.send(host, task);
        assertTrue("sent before the question was answered", sent.isEmpty());
        AlertDialog question = shown();
        assertEquals("Send this voice message?", Shadows.shadowOf(question).getTitle().toString());
        tap(question, DialogInterface.BUTTON_POSITIVE);
        assertSentOnce();
        assertNull(VoiceConfirm.open());
    }

    @Test public void onCancelSendsNothing() {
        Settings.ASK_BEFORE_VOICE.save(true);
        VoiceConfirm.send(host, task);
        tap(shown(), DialogInterface.BUTTON_NEGATIVE);
        assertTrue("Cancel sent it", sent.isEmpty());
        assertNull(VoiceConfirm.open());
    }

    @Test public void pausedOrWithNoScreenItGoesAtOnce() {
        Settings.ASK_BEFORE_VOICE.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        VoiceConfirm.send(host, task);
        assertNull(ShadowDialog.getLatestDialog());
        assertSentOnce();
        PauseForTests.resume();

        sent.clear();
        activity.finish();
        VoiceConfirm.send(host, task);
        assertNull("asked over a screen that's going away", ShadowDialog.getLatestDialog());
        assertSentOnce();
    }

    private void assertSentOnce() {
        assertEquals(1, sent.size());
        assertEquals(host, sent.get(0)[0]);
        assertEquals(task, sent.get(0)[1]);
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
}
