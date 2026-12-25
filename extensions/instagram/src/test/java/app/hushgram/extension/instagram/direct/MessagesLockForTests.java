/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import java.util.List;

/** Lets tests in other packages start the lock from how a fresh start finds it, and drive it. */
public final class MessagesLockForTests {
    private MessagesLockForTests() {
    }

    public static void reset() {
        MessagesLock.resetForTests();
    }

    /** PIN checks run where they're asked, so a tap's answer is in by the time it returns. */
    public static void checkPinsInPlace() {
        PinLock.checker = Runnable::run;
    }

    /** Each ask's two answers (confirmed, not confirmed) go into [asks] instead of a prompt. */
    public static void askWith(List<Runnable[]> asks) {
        MessagesLock.asker = (activity, confirmed, notConfirmed) -> asks.add(new Runnable[]{confirmed, notConfirmed});
    }

    /** As a confirmed ask leaves it. */
    public static void open() {
        MessagesLock.openForTests();
    }

    /** As a leave with Lock again at Right away leaves it. */
    public static void relock() {
        MessagesLock.relock(true);
    }

    /** As Instagram leaving the screen leaves it, an ask that's up included. */
    public static void leave() {
        MessagesLock.left();
    }

    /** Instagram signed in to [account], as the chat lists read it. */
    public static void signIn(String account) {
        ChatAccounts.signInForTests(account);
    }

    /** No account known, as at a fresh start. */
    public static void signOut() {
        ChatAccounts.resetForTests();
    }

    /** The Saved collection called [name] showed, as its page's header names it. */
    public static void collectionShown(String name) {
        CollectionLocks.seen(name);
    }

    /** Whether the collection that shows next is looked for by name, with nothing on any list. */
    public static boolean wantsCollectionName() {
        return CollectionLocks.wantsName();
    }
}
