/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.content.Context;

import java.util.List;

import app.hushgram.extension.shared.Utils;

/** Lets a test in another package sign an account in and pick the shortcut chat as its menu row would. */
public final class ShortcutChatForTests {
    private ShortcutChatForTests() {
    }

    /**
     * Instagram's call that opens a chat answers [answer] from now on, and each time it's asked, the screen, the
     * session and the chat it was handed go on [asks] as one entry.
     */
    public static void openWith(List<Object[]> asks, boolean answer) {
        ShortcutChat.opener = (activity, session, thread) -> {
            asks.add(new Object[] {activity, session, thread});
            return answer;
        };
    }

    /** Instagram's call that opens a chat throws [failure] from now on. */
    public static void openThrowing(RuntimeException failure) {
        ShortcutChat.opener = (activity, session, thread) -> {
            throw failure;
        };
    }

    /** Back to the patch-written call, which answers no in a test. */
    public static void unpatched() {
        ShortcutChat.opener = ShortcutChat::openThread;
    }

    /** Every screen is signed in to [account] from now on, and it's in front. */
    public static void signIn(String account) {
        ChatAccounts.signInForTests(account);
    }

    /** [thread] is the shortcut chat, picked on [account]. */
    public static void pick(String account, String thread) {
        ShortcutChat.resetForTests();
        Utils.getContext().getSharedPreferences(ShortcutChat.FILE, Context.MODE_PRIVATE).edit()
                .putString(ShortcutChat.OWNER, account).putString(ShortcutChat.THREAD, thread).commit();
    }

    /** No chat picked, no account in front. */
    public static void reset() {
        ShortcutChat.resetForTests();
        ChatAccounts.resetForTests();
    }
}
