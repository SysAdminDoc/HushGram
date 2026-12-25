/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 *
 * Save in a chat photo or video's long-press menu, saved by Instagram's own chat media saver, is
 * jizzy002's, from PR #1040:
 * https://github.com/SysAdminDoc/HushGram/pull/1040
 */
package app.hushgram.extension.instagram.download;

import android.content.Context;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Save chat photos and videos: Save in the menu you get by holding a photo or video in a chat.
 *
 * <p>Instagram works out once per message which actions that menu may show, and for Save asks the
 * message's kind whether it can be saved. When {@link Settings#SAVE_DM_MEDIA} is on, {@link #offer}
 * turns a no into a yes for a message holding a plain photo or video, the kind sent from the
 * gallery. When Save is tapped, Instagram's own {@code DirectThreadMediaSaver} saves it, unless a
 * folder was picked for chat photos or chat videos: then {@link #save} saves it there (#1264).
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

    /** Instagram's reads, each one native field read, and what kind of media a photo or video is. */
    interface Native {
        /** Whether [message] holds a plain chat photo or video, the kind sent from the gallery. */
        boolean hasPlainMedia(Object message);

        /** The visual media [message] holds, the kind sent to be viewed once, replayed or kept, or null. */
        Object visualMedia(Object message);

        /** The plain chat photo or video [message] holds, Instagram's media model, or null. */
        Object plainMedia(Object message);

        /** Whether [media] is a video: it lists video files or a manifest. */
        boolean isVideo(Object media);
    }

    /** HushGram's own save of a chat photo or video, [video] or not. */
    interface Save {
        boolean media(Context context, Object media, boolean video, PostDetails details);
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
        public Object plainMedia(Object message) {
            return DmMediaSave.plainMedia(message);
        }

        @Override
        public boolean isVideo(Object media) {
            return !ReelDownload.renditions(media).isEmpty() || InstagramMedia.dashManifest(media) != null;
        }
    };

    private static final Save SAVE = DmMediaSave::saveMedia;

    // What the diagnostic report counts. Fixed text: nothing read from the message goes in.
    static final String OFFERED = "Save offered";
    static final String SKIPPED_VISUAL = "also held visual media";
    static final String TAKEN = "Save taken to a chat folder";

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

    /**
     * Takes a tap on Save for [message] when it holds a plain chat photo or video and a folder was
     * picked for that kind of chat save (#1264): HushGram's own save puts it there, and Instagram's
     * saver never sees it. Answers whether it took it. Anything else, a message holding visual media
     * included, goes on to Instagram's own save, which saves where it always has. [context] is the
     * chat's. Never throws.
     */
    public static boolean save(Context context, Object message) {
        return save(context, message, NATIVE, SAVE);
    }

    static boolean save(Context context, Object message, Native reads, Save save) {
        Object media;
        boolean video;
        try {
            if (message == null || !reads.hasPlainMedia(message) || reads.visualMedia(message) != null) return false;
            media = reads.plainMedia(message);
            if (media == null) return false;
            video = reads.isVideo(media);
            if (!SaveTree.picked(SaveTree.chatPlace(false, video))) return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.DM_MEDIA, "chat media save check", failure);
            return false;
        }
        HookStatus.counted(FamilyNames.DM_MEDIA, TAKEN);
        try {
            if (!save.media(context, media, video, details(media))) failed(context);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.DM_MEDIA, "save chat media", failure);
            failed(context);
        }
        return true;
    }

    /**
     * What a chat photo or video's save knows: the poster and the time as its media says them, no
     * public post to link to, filed under Other, and from a chat.
     */
    static PostDetails details(Object media) {
        return ReelDownload.details(media).withPostId(null).withFrom(SaveLog.Kind.OTHER).fromChat();
    }

    /** Saves [media]: its video, or its picture at the largest size listed. */
    private static boolean saveMedia(Context context, Object media, boolean video, PostDetails details) {
        return video
                ? MediaSave.saveVideo(context, ReelDownload.renditions(media), InstagramMedia.dashManifest(media), details)
                : MediaSave.savePhoto(context, StoryDownload.pictures(media), details);
    }

    /** Download failed, in the phone's language. Never throws. */
    private static void failed(Context context) {
        try {
            Context application = context == null ? null : context.getApplicationContext();
            if (application != null) Feedback.show(application, L10n.t(application, "Download failed"), true);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.DM_MEDIA, "save feedback", t);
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
    public static Object plainMedia(Object message) {
        return null;
    }
}
