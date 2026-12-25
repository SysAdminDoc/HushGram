/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 *
 * The Save check that Download voice messages and Save chat photos and videos share is
 * jizzy002's, from PR #1040:
 * https://github.com/SysAdminDoc/HushGram/pull/1040
 */
package app.hushgram.extension.instagram.download;

import android.content.Context;

import app.hushgram.extension.instagram.direct.KeepInChat;

/**
 * The one place a chat message's long-press menu decides on Save, and the one place its tap is taken,
 * shared by Download voice messages and Save chat photos and videos.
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

    interface SaveCheck {
        boolean save(Context context, Object message);
    }

    /**
     * A tap on Save in a chat message's menu, asked first thing in Instagram's chat media saver:
     * {@link VoiceMessage#save} takes every voice message, then {@link DmMediaSave#save} a plain photo
     * or video a chat folder was picked for (#1264). Answers whether one took it; anything else goes on
     * to Instagram's own save. [context] is the chat's. Never throws.
     */
    public static boolean save(Context context, Object message) {
        return save(context, message, VoiceMessage::save, DmMediaSave::save);
    }

    static boolean save(Context context, Object message, SaveCheck voice, SaveCheck dmMedia) {
        return voice.save(context, message) || dmMedia.save(context, message);
    }
}
