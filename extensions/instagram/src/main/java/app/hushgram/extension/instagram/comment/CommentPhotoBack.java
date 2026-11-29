/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import java.lang.ref.WeakReference;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the Back closes the comment photo patch (#916): Back on a photo opened from a comment
 * closes the photo and leaves the comments sheet where it was.
 *
 * <p>Instagram shows a comment's photo in a full-screen view over the activity and registers its
 * close with the activity's back dispatcher. The activity's own Back asks its bottom sheet first,
 * though, and the sheet holding the comments closes itself and answers that it took Back, so the
 * dispatcher never reaches the photo. The photo stays up over a reel or post with no comments left.
 *
 * <p>The patch hands {@link #opened} each photo viewer as it registers that close, along with the
 * sheet controller of the activity it opened in. {@link #photoOver} goes first in the sheet's Back
 * and answers the last viewer opened over that controller's activity, which the patch closes the
 * way the photo's own Back would, if it's still open, and then reports Back as taken. The sheet
 * stays. Only the latest viewer is kept, weakly, so an activity that goes away takes it along.
 *
 * <p>The hook fails open: with the switch off, HushGram paused, the settings not read yet, no photo
 * opened over this activity or anything thrown, the sheet handles Back as before.
 */
public final class CommentPhotoBack {
    static final String OPENED = "comment photo opened";
    static final String BACK = "comment photo back";
    static final String COUNT_HANDED = "comment photos Back closed first";

    private static WeakReference<Object> viewer = new WeakReference<>(null);
    private static WeakReference<Object> sheets = new WeakReference<>(null);

    private CommentPhotoBack() {
    }

    /**
     * Injected right after a comment's photo viewer registers its close with the activity's back
     * dispatcher, with the viewer and the sheet controller of that activity (null when the activity
     * has none). Kept whatever the switch says, so turning it on works for a photo already open.
     * Never throws.
     */
    public static void opened(Object photo, Object sheetsOfActivity) {
        try {
            HookStatus.invoked(FamilyNames.COMMENT_PHOTO_BACK);
            synchronized (CommentPhotoBack.class) {
                viewer = new WeakReference<>(photo);
                sheets = new WeakReference<>(sheetsOfActivity);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_PHOTO_BACK, OPENED, failure);
        }
    }

    /**
     * Injected first in the bottom sheet controller's Back, with that controller. The photo viewer
     * last opened over its activity, for the patch to close in place of the sheet when it's still
     * open, while the switch is on. Null, the sheet handles Back as before, with the switch off,
     * HushGram paused, the settings not read, no viewer opened over this activity or anything going
     * wrong. A viewer is handed over once. Never throws.
     */
    public static Object photoOver(Object sheetsBack) {
        return photoOverWhen(sheetsBack, CommentPhotoBack::switchedOn);
    }

    static Object photoOverWhen(Object sheetsBack, BooleanSupplier on) {
        try {
            HookStatus.invoked(FamilyNames.COMMENT_PHOTO_BACK);
            if (sheetsBack == null || !on.getAsBoolean()) return null;
            Object photo;
            synchronized (CommentPhotoBack.class) {
                photo = viewer.get();
                if (photo == null || sheets.get() != sheetsBack) return null;
                viewer = new WeakReference<>(null);
                sheets = new WeakReference<>(null);
            }
            HookStatus.counted(FamilyNames.COMMENT_PHOTO_BACK, COUNT_HANDED);
            Logger.printDebug(() -> "Comment photo back: Back goes to the photo before the sheet under it");
            return photo;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_PHOTO_BACK, BACK, failure);
            return null;
        }
    }

    private static boolean switchedOn() {
        return Utils.settingsReady() && Settings.COMMENT_PHOTO_BACK.get();
    }
}
