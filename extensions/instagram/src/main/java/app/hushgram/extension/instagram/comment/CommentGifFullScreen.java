/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import android.app.Activity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.download.CommentGifViewer;
import app.hushgram.extension.instagram.download.CommentPhotoDownload;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Helper for the Open comment GIFs full screen patch (#918): a tap on a comment's GIF or sticker
 * opens it full screen, where it plays as large as the screen allows and can be zoomed, instead of
 * starting a reply to the comment.
 *
 * <p>A GIF in a comment is a plain view inside the comment's row, and the row reads a tap anywhere
 * on it, the GIF included, as Reply. The patch asks {@link #tapped} first in the row's tap, with
 * the row's activity, its comment and the tap. When the switch is on and the tap lands on a GIF's
 * view, the GIF's files are read the way Save comment photo reads them and {@link CommentGifViewer}
 * opens over the comments. The answer 1 takes the tap, so no reply opens. A tap beside the GIF, or
 * on a comment without one, goes on as before.
 *
 * <p>The hook fails open: with the switch off, HushGram paused, the settings not read yet, no GIF
 * under the tap, no file to show or anything thrown, the row handles the tap as before.
 */
public final class CommentGifFullScreen {
    static final String TAP = "comment GIF tap";
    static final String COUNT_OPENED = "comment GIFs opened full screen";
    static final String COUNT_NO_FILE = "GIF tapped with no file to show";

    /** The id Instagram gives the frame a comment's GIF or sticker plays in. */
    static final String GIF_VIEW = "animated_image_container";

    /** What the hook needs of the screen, so tests can stand in for it. */
    interface Screen {
        /** Whether a comment GIF's view on [activity]'s screen covers the screen point [x], [y]. */
        boolean onGif(Activity activity, float x, float y);

        /** The files of [comment]'s own GIF or sticker, empty when it has none. */
        List<CommentPhotoDownload.GifFile> files(Object comment);

        /** Opens the viewer for [comment]'s [files] over [activity]. Answers whether it opened. */
        boolean open(Activity activity, Object comment, List<CommentPhotoDownload.GifFile> files);
    }

    private static final Screen SCREEN = new Screen() {
        public boolean onGif(Activity activity, float x, float y) {
            return onGifView(activity, x, y);
        }

        public List<CommentPhotoDownload.GifFile> files(Object comment) {
            Object gif = CommentPhoto.gifOrSticker(comment);
            return gif == null ? Collections.emptyList() : CommentPhoto.gifFiles(gif);
        }

        public boolean open(Activity activity, Object comment, List<CommentPhotoDownload.GifFile> files) {
            return CommentGifViewer.open(activity, files, details(activity, comment));
        }
    };

    private CommentGifFullScreen() {
    }

    /**
     * Injected first in a comment row's tap, with the row's activity, its comment and the tap.
     * 1 when the GIF the tap landed on opened full screen, so the row leaves the tap there; 0 lets
     * the row handle it as before. Never throws.
     */
    public static int tapped(Object activity, Object comment, MotionEvent tap) {
        return tappedWhen(activity, comment, tap, CommentGifFullScreen::switchedOn, SCREEN);
    }

    static int tappedWhen(Object activity, Object comment, MotionEvent tap, BooleanSupplier on, Screen screen) {
        try {
            HookStatus.invoked(FamilyNames.COMMENT_GIF_FULL_SCREEN);
            if (!(activity instanceof Activity) || comment == null || tap == null || !on.getAsBoolean()) return 0;
            Activity shown = (Activity) activity;
            if (!screen.onGif(shown, tap.getRawX(), tap.getRawY())) return 0;
            List<CommentPhotoDownload.GifFile> files = screen.files(comment);
            if (files == null || files.isEmpty()) {
                HookStatus.counted(FamilyNames.COMMENT_GIF_FULL_SCREEN, COUNT_NO_FILE);
                return 0;
            }
            if (!screen.open(shown, comment, files)) return 0;
            HookStatus.counted(FamilyNames.COMMENT_GIF_FULL_SCREEN, COUNT_OPENED);
            return 1;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_GIF_FULL_SCREEN, TAP, failure);
            return 0;
        }
    }

    /** Whether a shown {@link #GIF_VIEW} in [activity]'s window covers the screen point [x], [y]. */
    static boolean onGifView(Activity activity, float x, float y) {
        int id = activity.getResources().getIdentifier(GIF_VIEW, "id", activity.getPackageName());
        if (id == 0 || activity.getWindow() == null) return false;
        return covers(activity.getWindow().getDecorView(), id, x, y);
    }

    /** Whether [view], or a view inside it, is a shown view with [id] covering the screen point [x], [y]. */
    static boolean covers(View view, int id, float x, float y) {
        if (view == null || view.getVisibility() != View.VISIBLE) return false;
        if (view.getId() == id && view.isShown()) {
            int[] at = new int[2];
            view.getLocationOnScreen(at);
            if (x >= at[0] && x < at[0] + view.getWidth() && y >= at[1] && y < at[1] + view.getHeight()) return true;
        }
        if (!(view instanceof ViewGroup)) return false;
        ViewGroup group = (ViewGroup) view;
        for (int child = 0; child < group.getChildCount(); child++) {
            if (covers(group.getChildAt(child), id, x, y)) return true;
        }
        return false;
    }

    /**
     * What the viewer shows under [comment]'s GIF: its name when Name on full screen GIFs is on, and
     * the Favorite button when Favorite comment GIFs is on. Null for neither. Never throws.
     */
    static CommentGifViewer.Details details(Activity activity, Object comment) {
        String name = null;
        try {
            if (Utils.settingsReady() && !HushgramPause.isPaused() && Settings.SHOW_FULL_SCREEN_GIF_NAMES.get()) {
                Object gif = CommentPhoto.gifOrSticker(comment);
                Object title = gif == null ? null : CommentPhotoNative.gifTitle(gif);
                if (title instanceof String) name = (String) title;
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_GIF_FULL_SCREEN, "full screen GIF name", failure);
        }
        return details(name, CommentGifFavorites.toggleFor(activity, comment));
    }

    /** [name] and [favorite] as the viewer's details, or null when there's neither. */
    static CommentGifViewer.Details details(String name, CommentGifViewer.Favorite favorite) {
        boolean named = name != null && !name.trim().isEmpty();
        return named || favorite != null ? new CommentGifViewer.Details(named ? name : null, favorite) : null;
    }

    private static boolean switchedOn() {
        return Utils.settingsReady() && Settings.COMMENT_GIF_FULL_SCREEN.get();
    }
}
