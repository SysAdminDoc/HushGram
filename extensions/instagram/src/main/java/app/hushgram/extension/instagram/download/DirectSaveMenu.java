/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

/**
 * Shared entry for the chat message long-press Save menu offer hook.
 *
 * <p>Instagram checks a message's kind once when building its long-press menu model. Both {@link
 * VoiceMessage} and {@link DmMediaSave} extend that check without patching the same instruction
 * twice.
 */
public final class DirectSaveMenu {
    private DirectSaveMenu() {
    }

    interface OfferCheck {
        boolean offer(Object message);
    }

    /**
     * Whether a message's long-press menu may offer Save: [allowed] (non-zero when Instagram
     * already allows it), or approved by either {@link VoiceMessage} or {@link DmMediaSave}.
     * Never throws.
     */
    public static boolean offer(int allowed, Object message) {
        return offer(allowed != 0, message, m -> VoiceMessage.offer(0, m), m -> DmMediaSave.offer(0, m));
    }

    static boolean offer(boolean allowed, Object message, OfferCheck voice, OfferCheck dmMedia) {
        if (allowed) return true;
        return voice.offer(message) || dmMedia.offer(message);
    }
}
