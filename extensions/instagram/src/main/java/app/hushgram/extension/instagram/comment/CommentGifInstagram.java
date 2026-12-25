/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;

import androidx.annotation.Nullable;

import java.util.List;

import app.hushgram.extension.instagram.misc.ProfileSaved;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Favorite comment GIFs' second place, Instagram's own favorites (#1136). With Where favorite GIFs
 * go on HushGram's list and Instagram's, a GIF added from a comment is also handed, on that one tap,
 * to the save Instagram runs when you add a GIF from a chat to the favorites of its GIF picker.
 *
 * <p>What it's handed is the comment GIF's own: the id and username its giphy_media_info lists, and
 * Giphy's fixed_height rendition from its images, each value under the key it has there, which is
 * the key Instagram's GIF model reads it by. Instagram's own copy (first_party_cdn_proxied_images) is
 * never handed over, and a GIF whose Giphy address doesn't hold its id is left out, since Instagram's
 * favorites keep Giphy GIFs by that id. Taking a GIF off HushGram's list leaves Instagram's alone.
 */
public final class CommentGifInstagram {
    private CommentGifInstagram() {}

    // What the diagnostic report counts, fixed text only.
    static final String SENT = "favorite GIF sent to Instagram";
    static final String CANT = "favorite GIF Instagram can't take";
    static final String NO_SESSION = "favorite GIF without an account";

    /** What came of handing a GIF to Instagram's favorites. */
    enum Outcome { SENT, CANT, FAILED }

    /** Whether the build has the save, the reads and the save itself, so tests can stand in for Instagram. */
    interface Reads {
        boolean inBuild();
        Object images(Object gif);
        Object rendition(Object images);
        Object url(Object rendition);
        Object webp(Object rendition);
        Object mp4(Object rendition);
        Object width(Object rendition);
        Object height(Object rendition);
        Object size(Object rendition);
        Object webpSize(Object rendition);
        Object mp4Size(Object rendition);
        Object id(Object gif);
        Object username(Object gif);
        Object sticker(Object gif);
        @Nullable Object session(Activity activity);
        int save(Activity activity, Object session, String id, @Nullable String username, Object[] file);
    }

    static final Reads NATIVE = new Reads() {
        public boolean inBuild() { return PatchFamily.commentGifInstagramInBuild(); }
        public Object images(Object gif) { return CommentPhotoNative.gifImages(gif); }
        public Object rendition(Object images) { return CommentPhotoNative.gifRendition(images); }
        public Object url(Object rendition) { return CommentPhotoNative.gifUrl(rendition); }
        public Object webp(Object rendition) { return CommentPhotoNative.gifWebp(rendition); }
        public Object mp4(Object rendition) { return CommentPhotoNative.gifMp4(rendition); }
        public Object width(Object rendition) { return CommentPhotoNative.gifWidth(rendition); }
        public Object height(Object rendition) { return CommentPhotoNative.gifHeight(rendition); }
        public Object size(Object rendition) { return CommentGifInstagramNative.gifSize(rendition); }
        public Object webpSize(Object rendition) { return CommentGifInstagramNative.gifWebpSize(rendition); }
        public Object mp4Size(Object rendition) { return CommentGifInstagramNative.gifMp4Size(rendition); }
        public Object id(Object gif) { return CommentGifInstagramNative.gifId(gif); }
        public Object username(Object gif) { return CommentGifInstagramNative.gifUsername(gif); }
        public Object sticker(Object gif) { return CommentPhotoNative.gifSticker(gif); }
        public Object session(Activity activity) { return ProfileSaved.userSession(activity); }
        public int save(Activity activity, Object session, String id, String username, Object[] file) {
            return CommentGifInstagramNative.save(activity, session, id, username, file);
        }
    };

    /** Whether a GIF added to the favorites goes to Instagram's too: the choice is that, and this build has the save. Never throws. */
    static boolean wanted(Reads reads) {
        try {
            return Utils.settingsReady() && reads.inBuild()
                    && Settings.FAVORITE_GIFS_PLACE.get() == FavoriteGifPlace.HUSHGRAM_AND_INSTAGRAM;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_PHOTO, "favorite GIFs place", failure);
            return false;
        }
    }

    /** The GIF Instagram's favorites would get: its id, username and file, in the order {@link CommentGifInstagramNative#save} takes it. */
    static final class Request {
        final String id;
        @Nullable final String username;
        final Object[] file;

        Request(String id, @Nullable String username, Object[] file) {
            this.id = id;
            this.username = username;
            this.file = file;
        }
    }

    /**
     * [gif]'s own id, username and Giphy rendition, or null when Instagram's favorites can't take it:
     * a sticker, no id, no GIF address on giphy.com holding that id, or no width or height.
     */
    @Nullable
    static Request request(Object gif, Reads reads) {
        if (gif == null || Boolean.TRUE.equals(reads.sticker(gif))) return null;
        String id = text(reads.id(gif));
        if (id == null) return null;
        Object images = reads.images(gif);
        Object rendition = images == null ? null : reads.rendition(images);
        if (rendition == null) return null;
        String url = text(reads.url(rendition));
        if (url == null || !holdsId(url, id)) return null;
        Integer width = whole(reads.width(rendition));
        Integer height = whole(reads.height(rendition));
        if (width == null || height == null || width <= 0 || height <= 0) return null;
        Object[] file = {
                url, text(reads.webp(rendition)), text(reads.mp4(rendition)),
                (float) width, (float) height,
                whole(reads.size(rendition)), whole(reads.webpSize(rendition)), whole(reads.mp4Size(rendition)),
        };
        return new Request(id, text(reads.username(gif)), file);
    }

    /** Whether [address] is a Giphy file of the GIF [id]: on giphy.com, under media, in a folder named for the id. */
    static boolean holdsId(String address, String id) {
        Uri uri = Uri.parse(address);
        String host = uri.getHost();
        if (!"https".equals(uri.getScheme()) || host == null || !(host.equals("giphy.com") || host.endsWith(".giphy.com"))) {
            return false;
        }
        List<String> segments = uri.getPathSegments();
        return segments.size() >= 3 && "media".equals(segments.get(0)) && id.equals(segments.get(segments.size() - 2));
    }

    /** Hands [gif] to Instagram's favorites once, from a tap in [context]. Never throws. */
    static Outcome add(Context context, Object gif) {
        return add(context, gif, NATIVE);
    }

    static Outcome add(Context context, Object gif, Reads reads) {
        try {
            Request request = request(gif, reads);
            if (request == null) {
                HookStatus.counted(FamilyNames.COMMENT_PHOTO, CANT);
                return Outcome.CANT;
            }
            Activity activity = CommentGifReply.activity(context);
            Object session = activity == null ? null : reads.session(activity);
            if (session == null) {
                HookStatus.counted(FamilyNames.COMMENT_PHOTO, NO_SESSION);
                return Outcome.FAILED;
            }
            if (reads.save(activity, session, request.id, request.username, request.file) != 1) {
                HookStatus.counted(FamilyNames.COMMENT_PHOTO, CANT);
                return Outcome.CANT;
            }
            HookStatus.counted(FamilyNames.COMMENT_PHOTO, SENT);
            return Outcome.SENT;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_PHOTO, "favorite GIF to Instagram", failure);
            return Outcome.FAILED;
        }
    }

    @Nullable
    private static String text(Object value) {
        return value instanceof String && !((String) value).isEmpty() ? (String) value : null;
    }

    @Nullable
    private static Integer whole(Object value) {
        return value instanceof Integer ? (Integer) value : null;
    }
}
