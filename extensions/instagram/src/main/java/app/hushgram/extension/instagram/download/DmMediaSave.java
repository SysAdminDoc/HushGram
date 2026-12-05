/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import app.hushgram.extension.instagram.direct.KeepInChat;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Save chat photos and videos: Save in the long-press menu of a photo or video in a chat.
 *
 * <p>Instagram checks a message's kind once when building its long-press menu. When {@link
 * Settings#SAVE_DM_MEDIA} is on, {@link #offer} approves plain photo/video messages and visual
 * media messages (optionally skipping view-once and replayable media while {@link
 * Settings#SAVE_DM_MEDIA_NON_EPHEMERAL_ONLY} is on). When tapped, Instagram's native {@code
 * DirectThreadMediaSaver} performs the save.
 */
public final class DmMediaSave {
    private DmMediaSave() {
    }

    /** Instagram's reads, each one native call or field read. */
    interface Native {
        /** Whether [message] holds a plain chat photo/video Media object. */
        boolean hasPlainMedia(Object message);

        /** The visual/ephemeral media object held by [message], or null. */
        Object visualMedia(Object message);

        /** The view_mode currently stored on [visualMedia], or null. */
        String visualViewMode(Object visualMedia);

        /**
         * The original server view_mode for [visualMedia], accounting for {@link KeepInChat}
         * rewriting "once"/"replayable" to "permanent" in memory.
         */
        String serverViewMode(String mode, Object visualMedia);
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

        @Override
        public String visualViewMode(Object visualMedia) {
            return DmMediaSave.visualViewMode(visualMedia);
        }

        @Override
        public String serverViewMode(String mode, Object visualMedia) {
            return KeepInChat.storedViewMode(mode, visualMedia);
        }
    };

    static final String PERMANENT = "permanent";
    static final String OFFERED = "Save offered";
    static final String SKIPPED_EPHEMERAL = "ephemeral media skipped";

    /**
     * Whether a message's menu may offer Save: [allowed] (non-zero when Instagram already allows
     * it), or a chat photo/video while {@link Settings#SAVE_DM_MEDIA} is on. Never throws.
     */
    public static boolean offer(int allowed, Object message) {
        return offer(allowed != 0, message, NATIVE);
    }

    static boolean offer(boolean allowed, Object message, Native reads) {
        if (allowed) return true;
        try {
            if (message == null || !on()) return false;
            if (reads.hasPlainMedia(message)) {
                HookStatus.invoked(FamilyNames.DM_MEDIA);
                HookStatus.counted(FamilyNames.DM_MEDIA, OFFERED);
                return true;
            }
            Object visual = reads.visualMedia(message);
            if (visual == null) return false;
            HookStatus.invoked(FamilyNames.DM_MEDIA);
            if (nonEphemeralOnly()) {
                String mode = reads.visualViewMode(visual);
                String serverMode = reads.serverViewMode(mode, visual);
                if (!PERMANENT.equals(serverMode)) {
                    HookStatus.counted(FamilyNames.DM_MEDIA, SKIPPED_EPHEMERAL);
                    return false;
                }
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

    static boolean nonEphemeralOnly() {
        try {
            return Settings.SAVE_DM_MEDIA_NON_EPHEMERAL_ONLY.get();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.DM_MEDIA, "chat media safety switch", t);
            return true;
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

    /** Rewritten by the Save chat photos and videos patch. */
    @SuppressWarnings({"unused", "SameReturnValue"})
    public static String visualViewMode(Object visualMedia) {
        return null;
    }
}
