/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.content.Context;

import app.hushgram.extension.shared.Utils;

/** Lets a test in another package sign an account in and pick the shortcut chat as its menu row would. */
public final class ShortcutChatForTests {
    /** The screen a chat opens on, by name. */
    public static final String THREAD_SCREEN = ShortcutChat.THREAD_SCREEN;

    private ShortcutChatForTests() {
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
