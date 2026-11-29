/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the Don't reply on comment tap patch (#917): a tap on a comment's body leaves the
 * reply bar and the keyboard closed.
 *
 * <p>Instagram's comment rows read a tap anywhere on the row as Reply. A tap that just misses View
 * replies or the heart opens the reply bar and the keyboard. The patch asks {@link #skipReply} right
 * before a row's tap starts that reply, and leaves the reply out when it answers 1. The tap is still
 * taken, so nothing else happens. Reply under a comment is its own button and works as before, and
 * so does a tap that closes a reply already open.
 *
 * <p>The hook fails open: with the switch off, HushGram paused, the settings not read yet or
 * anything thrown, the tap replies as before.
 */
public final class CommentTapReply {
    static final String TAP = "comment tap";
    static final String COUNT_KEPT = "comment taps kept from replying";

    private CommentTapReply() {
    }

    /**
     * Injected right before a comment row's tap opens a reply to that comment. 1 leaves the reply
     * out, 0 lets it open. Never throws.
     */
    public static int skipReply() {
        return skipReplyWhen(CommentTapReply::switchedOn);
    }

    static int skipReplyWhen(BooleanSupplier on) {
        try {
            HookStatus.invoked(FamilyNames.COMMENT_TAP_REPLY);
            if (!on.getAsBoolean()) return 0;
            HookStatus.counted(FamilyNames.COMMENT_TAP_REPLY, COUNT_KEPT);
            return 1;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_TAP_REPLY, TAP, failure);
            return 0;
        }
    }

    private static boolean switchedOn() {
        return Utils.settingsReady() && Settings.COMMENT_TAP_NO_REPLY.get();
    }
}
