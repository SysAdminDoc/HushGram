/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.*;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

/** Direct save menu: shared offer check composing voice messages and chat photos/videos. */
public class DirectSaveMenuTest {
    private final Object message = new Object();

    @Test public void instagramsYesShortCircuitsWithoutReadingHandlers() {
        AtomicInteger calls = new AtomicInteger();
        assertTrue(DirectSaveMenu.offer(true, message, m -> {
            calls.incrementAndGet();
            return false;
        }, m -> {
            calls.incrementAndGet();
            return false;
        }));
        assertEquals(0, calls.get());
    }

    @Test public void approvesWhenEitherVoiceOrDmMediaApproves() {
        assertTrue(DirectSaveMenu.offer(false, message, m -> true, m -> false));
        assertTrue(DirectSaveMenu.offer(false, message, m -> false, m -> true));
        assertFalse(DirectSaveMenu.offer(false, message, m -> false, m -> false));
    }

    @Test public void voiceApprovalShortCircuitsBeforeDmMediaCheck() {
        AtomicInteger dmCalls = new AtomicInteger();
        assertTrue(DirectSaveMenu.offer(false, message, m -> true, m -> {
            dmCalls.incrementAndGet();
            return false;
        }));
        assertEquals(0, dmCalls.get());
    }

    @Test public void unpatchedBothHandlersDeclineAndMenuIsInstagrams() {
        assertTrue(DirectSaveMenu.offer(1, message));
        assertFalse(DirectSaveMenu.offer(0, message));
    }
}
