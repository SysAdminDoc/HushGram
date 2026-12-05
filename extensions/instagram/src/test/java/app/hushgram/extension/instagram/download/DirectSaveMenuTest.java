/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 *
 * Most of these tests are jizzy002's, from PR #1040:
 * https://github.com/SysAdminDoc/HushGram/pull/1040
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.*;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

/** Direct save menu: shared offer check composing voice messages and chat photos/videos. */
public class DirectSaveMenuTest {
    private final Object message = new Object();

    private static final DirectSaveMenu.OfferCheck NOT_KEPT = m -> false;
    private static final DirectSaveMenu.OfferCheck KEPT = m -> true;

    @Test public void instagramsYesShortCircuitsWithoutReadingHandlers() {
        AtomicInteger calls = new AtomicInteger();
        assertTrue(DirectSaveMenu.offer(true, message, NOT_KEPT, m -> {
            calls.incrementAndGet();
            return false;
        }, m -> {
            calls.incrementAndGet();
            return false;
        }));
        assertEquals(0, calls.get());
    }

    @Test public void approvesWhenEitherVoiceOrDmMediaApproves() {
        assertTrue(DirectSaveMenu.offer(false, message, NOT_KEPT, m -> true, m -> false));
        assertTrue(DirectSaveMenu.offer(false, message, NOT_KEPT, m -> false, m -> true));
        assertFalse(DirectSaveMenu.offer(false, message, NOT_KEPT, m -> false, m -> false));
    }

    @Test public void voiceApprovalShortCircuitsBeforeDmMediaCheck() {
        AtomicInteger dmCalls = new AtomicInteger();
        assertTrue(DirectSaveMenu.offer(false, message, NOT_KEPT, m -> true, m -> {
            dmCalls.incrementAndGet();
            return false;
        }));
        assertEquals(0, dmCalls.get());
    }

    /** A photo or video Keep in chat kept gets no Save, whether Instagram or Save chat photos and videos says yes. */
    @Test public void keptInChatTakesSaveOff() {
        assertFalse(DirectSaveMenu.offer(true, message, KEPT, m -> false, m -> true));
        assertFalse(DirectSaveMenu.offer(false, message, KEPT, m -> false, m -> true));
    }

    /** A voice message's yes is asked before Keep in chat, so Download voice messages answers as it did on its own. */
    @Test public void aVoiceMessagesYesNeverWaitsOnKeepInChat() {
        AtomicInteger keptCalls = new AtomicInteger();
        assertTrue(DirectSaveMenu.offer(false, message, m -> {
            keptCalls.incrementAndGet();
            return true;
        }, m -> true, m -> false));
        assertEquals(0, keptCalls.get());
    }

    @Test public void unpatchedBothHandlersDeclineAndMenuIsInstagrams() {
        assertTrue(DirectSaveMenu.offer(1, message));
        assertFalse(DirectSaveMenu.offer(0, message));
    }
}
