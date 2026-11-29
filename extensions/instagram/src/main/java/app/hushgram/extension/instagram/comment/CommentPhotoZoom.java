/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import android.app.Activity;

import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.download.CommentGifViewer;
import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Helper for the Zoom comment photos patch (#932): a tap on a photo in a comment opens it full
 * screen in {@link CommentGifViewer}, where it can be pinched, dragged and double tapped to zoom.
 * Instagram's own overlay for the photo is a fixed picture over the comments with no zoom.
 *
 * <p>The patch asks {@link #opening} first in the overlay's open method, with the activity and the
 * photo's ImageUrl. With the switch on, the photo's address is read from the ImageUrl, and when it's
 * on Meta's media servers the viewer opens over the comments and fetches it from there. The answer 1
 * leaves the overlay closed.
 *
 * <p>The hook fails open: with the switch off, HushGram paused, the settings not read yet, no address,
 * an address anywhere else or anything thrown, Instagram's overlay opens as before.
 */
public final class CommentPhotoZoom {
    static final String OPENING = "comment photo opening";
    static final String COUNT_OPENED = "comment photos opened to zoom";
    static final String COUNT_NO_ADDRESS = "comment photo with no address";

    /** What the hook needs of Instagram and the viewer, so tests can stand in for them. */
    interface Screen {
        /** The address [imageUrl] points at, or null. */
        String address(Object imageUrl);

        /** Opens the viewer for the photo at [address] over [activity]. Answers whether it opened. */
        boolean open(Activity activity, String address);
    }

    private static final Screen SCREEN = new Screen() {
        public String address(Object imageUrl) {
            return InstagramMedia.candidateUrl(imageUrl);
        }

        public boolean open(Activity activity, String address) {
            return CommentGifViewer.openPhoto(activity, address);
        }
    };

    private CommentPhotoZoom() {
    }

    /**
     * Injected first in Instagram's comment photo overlay's open method, with its activity and the
     * photo's ImageUrl. 1 when the photo opened in HushGram's viewer, so the overlay doesn't; 0 lets
     * the overlay open as before. Never throws.
     */
    public static int opening(Object activity, Object imageUrl) {
        return openingWhen(activity, imageUrl, CommentPhotoZoom::switchedOn, SCREEN);
    }

    static int openingWhen(Object activity, Object imageUrl, BooleanSupplier on, Screen screen) {
        try {
            HookStatus.invoked(FamilyNames.COMMENT_PHOTO_ZOOM);
            if (!(activity instanceof Activity) || imageUrl == null || !on.getAsBoolean()) return 0;
            String address = screen.address(imageUrl);
            if (address == null || address.isEmpty()) {
                HookStatus.counted(FamilyNames.COMMENT_PHOTO_ZOOM, COUNT_NO_ADDRESS);
                return 0;
            }
            if (!screen.open((Activity) activity, address)) return 0;
            HookStatus.counted(FamilyNames.COMMENT_PHOTO_ZOOM, COUNT_OPENED);
            return 1;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_PHOTO_ZOOM, OPENING, failure);
            return 0;
        }
    }

    private static boolean switchedOn() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.ZOOM_COMMENT_PHOTOS.get();
    }
}
