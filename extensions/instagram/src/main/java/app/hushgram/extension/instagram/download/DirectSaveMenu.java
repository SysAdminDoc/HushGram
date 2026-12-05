/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 *
 * The Save check that Download voice messages and Save chat photos and videos share is
 * jizzy002's, from PR #1040:
 * https://github.com/SysAdminDoc/HushGram/pull/1040
 */
package app.hushgram.extension.instagram.download;

import app.hushgram.extension.instagram.direct.KeepInChat;

/**
 * The one place a chat message's long-press menu decides on Save, shared by Download voice messages
 * and Save chat photos and videos.
 *
 * <p>Instagram checks a message's kind once when building its long-press menu model. Both {@link
 * VoiceMessage} and {@link DmMediaSave} extend that check without patching the same instruction
 * twice.
 *
 * <p>Instagram's own yes for a photo or video sent in a chat goes by an explicit "permanent" view
 * mode, which {@link KeepInChat} writes over a view once or replayable one in memory. A message
 * holding a photo or video Keep in chat kept never gets Save, whatever Instagram or the switches
 * say.
 */
public final class DirectSaveMenu {
    private DirectSaveMenu() {
    }

    interface OfferCheck {
        boolean offer(Object message);
    }

    /**
     * Whether a message's long-press menu may offer Save: [allowed] (non-zero when Instagram
     * already allows it), or approved by either {@link VoiceMessage} or {@link DmMediaSave}, and
     * never for a photo or video {@link KeepInChat} kept. Never throws.
     */
    public static boolean offer(int allowed, Object message) {
        return offer(allowed != 0, message, KeepInChat::keptInChat, m -> VoiceMessage.offer(0, m),
                m -> DmMediaSave.offer(0, m));
    }

    /**
     * [kept] answers whether the message holds a photo or video Keep in chat kept. A voice message's
     * yes is asked first, so Download voice messages answers exactly as it did on its own: Instagram
     * says no for every voice message, and one holds no photo or video.
     */
    static boolean offer(boolean allowed, Object message, OfferCheck kept, OfferCheck voice, OfferCheck dmMedia) {
        if (!allowed && voice.offer(message)) return true;
        if (kept.offer(message)) return false;
        return allowed || dmMedia.offer(message);
    }
}
