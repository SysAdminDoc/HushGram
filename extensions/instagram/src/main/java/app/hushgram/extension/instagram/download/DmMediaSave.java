/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 *
 * Save in a chat photo or video's long-press menu, saved by Instagram's own chat media saver, is
 * jizzy002's, from PR #1040:
 * https://github.com/SysAdminDoc/HushGram/pull/1040
 */
package app.hushgram.extension.instagram.download;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Save chat photos and videos: Save in the menu you get by holding a photo or video in a chat.
 *
 * <p>Instagram works out once per message which actions that menu may show, and for Save asks the
 * message's kind whether it can be saved. When {@link Settings#SAVE_DM_MEDIA} is on, {@link #offer}
 * turns a no into a yes for a message holding a plain photo or video, the kind sent from the
 * gallery. When Save is tapped, Instagram's own {@code DirectThreadMediaSaver} saves it.
 *
 * <p>A photo or video sent to be viewed once or replayed never gets the yes. It comes in the
 * message's visual media, never its plain media, and a message holding visual media keeps
 * Instagram's answer whatever view mode the media holds. That mode can't be trusted: Keep in chat
 * writes "permanent" over it in memory. {@link DirectSaveMenu} also takes Instagram's own yes back
 * off a photo or video Keep in chat kept.
 */
public final class DmMediaSave {
    private DmMediaSave() {
    }

    /** Instagram's reads, each one native field read. */
    interface Native {
        /** Whether [message] holds a plain chat photo or video, the kind sent from the gallery. */
        boolean hasPlainMedia(Object message);

        /** The visual media [message] holds, the kind sent to be viewed once, replayed or kept, or null. */
        Object visualMedia(Object message);
    }

    private static final Native NATIVE = new Native() {
        @Override
        public boolean hasPlainMedia(Object message) {
            return DmMediaSave.hasPlainMedia(message);
        }

        @Override
        public Object visualMedia(Object message) {
            return DmMediaSave.visualMedia(message);
        }
    };

    // What the diagnostic report counts. Fixed text: nothing read from the message goes in.
    static final String OFFERED = "Save offered";
    static final String SKIPPED_VISUAL = "also held visual media";

    /**
     * Whether a message's menu may offer Save: [allowed] (non-zero when Instagram already allows
     * it), or a plain chat photo or video while {@link Settings#SAVE_DM_MEDIA} is on. Never throws.
     */
    public static boolean offer(int allowed, Object message) {
        return offer(allowed != 0, message, NATIVE);
    }

    static boolean offer(boolean allowed, Object message, Native reads) {
        if (allowed) return true;
        try {
            if (message == null || !on()) return false;
            if (!reads.hasPlainMedia(message)) return false;
            HookStatus.invoked(FamilyNames.DM_MEDIA);
            if (reads.visualMedia(message) != null) {
                HookStatus.counted(FamilyNames.DM_MEDIA, SKIPPED_VISUAL);
                return false;
            }
            HookStatus.counted(FamilyNames.DM_MEDIA, OFFERED);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.DM_MEDIA, "chat media menu", failure);
            return false;
        }
    }

    static boolean on() {
        try {
            return Utils.settingsReady() && Settings.SAVE_DM_MEDIA.get();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.DM_MEDIA, "chat media switch", t);
            return false;
        }
    }

    /** Rewritten by the Save chat photos and videos patch. */
    @SuppressWarnings({"unused", "SameReturnValue"})
    public static boolean hasPlainMedia(Object message) {
        return false;
    }

    /** Rewritten by the Save chat photos and videos patch. */
    @SuppressWarnings({"unused", "SameReturnValue"})
    public static Object visualMedia(Object message) {
        return null;
    }
}
