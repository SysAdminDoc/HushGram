/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.ImageDecoder;
import android.graphics.Rect;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.ScreenColors;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.ui.Dim;

/**
 * Open comment GIFs full screen's screen (#918): a comment's GIF or sticker, playing on black as
 * large as the screen allows, with View profile picture's pinch zoom, drag and double tap. Back or
 * Close shuts it. Zoom comment photos (#932) shows a comment's photo on the same screen.
 *
 * <p>A GIF can come with {@link Details}: its name, shown under it with Copy name (#931), and a
 * Favorite button that keeps it in the favorite GIFs or takes it out again.
 *
 * <p>The file is fetched the way Save comment photo fetches it, by {@link Downloader} from Meta's
 * media servers only (Instagram's own copy, never Giphy's), into the saves' work folder, read into
 * memory and deleted at once, so nothing is left behind. The animated WebP comes first, as the
 * smaller file, then the GIF. Closing the screen stops a fetch that's still running.
 */
public final class CommentGifViewer {
    private CommentGifViewer() {
    }

    /** The most a comment GIF's or photo's file may hold. Instagram's copies are well under it. */
    static final long MAX_BYTES = 16L * 1024L * 1024L;

    /** Counted when the GIF or photo couldn't be shown. Fixed text. */
    static final String NOT_OPENED = "comment GIF not opened";

    /** Counted when the GIF played. Fixed text. */
    static final String SHOWN = "comment GIF shown";

    /** Counted when a comment's photo showed. Fixed text. */
    static final String PHOTO_SHOWN = "comment photo shown";

    /** Counted when a comment's photo couldn't be shown. Fixed text. */
    static final String PHOTO_NOT_OPENED = "comment photo not opened";

    /** A GIF's Favorite button: whether it's a favorite now, and the tap that changes that. */
    public interface Favorite {
        boolean isFavorite();

        /** Adds the GIF to the favorites, or takes it out, and says so in a toast. Never throws. */
        void toggle(Context context);
    }

    /** What the screen shows of a GIF besides the GIF itself. Either part may be missing. */
    public static final class Details {
        @Nullable final String name;
        @Nullable final Favorite favorite;

        public Details(@Nullable String name, @Nullable Favorite favorite) {
            this.name = name == null || name.trim().isEmpty() ? null : name.trim();
            this.favorite = favorite;
        }
    }

    /**
     * Opens the viewer over [activity] and starts fetching the first of [files]' addresses that
     * comes. Answers whether it opened, false when no file is on Meta's servers. Never throws.
     */
    public static boolean open(Activity activity, List<CommentPhotoDownload.GifFile> files) {
        return open(activity, files, null);
    }

    /** {@link #open(Activity, List)} with [details] under the GIF. Never throws. */
    public static boolean open(Activity activity, List<CommentPhotoDownload.GifFile> files, @Nullable Details details) {
        try {
            return show(activity, addresses(files), details, false);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_GIF_FULL_SCREEN, "open comment GIF", failure);
            return false;
        }
    }

    /**
     * Opens the viewer over [activity] for the comment photo at [address], fetched from Meta's
     * media servers only. Answers whether it opened, false for an address anywhere else. Never throws.
     */
    public static boolean openPhoto(Activity activity, String address) {
        try {
            return show(activity, photoAddresses(address), null, true);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_PHOTO_ZOOM, "open comment photo", failure);
            return false;
        }
    }

    private static boolean show(Activity activity, List<String> addresses, @Nullable Details details, boolean photo) {
        if (addresses.isEmpty() || activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
        Context application = activity.getApplicationContext();
        Screen screen = new Screen(activity, details, photo);
        screen.dialog.show();
        ProfilePictureViewer.Watch watch = screen.watch;
        boolean queued = Utils.runOnBackgroundThread(() -> {
            Drawable shown = load(application, addresses, watch);
            Utils.runOnMainThread(() -> screen.shown(shown));
        });
        if (!queued) {
            screen.dialog.dismiss();
            return false;
        }
        return true;
    }

    /**
     * The addresses to try for [files], in order: each file's WebP, then each file's GIF, keeping
     * only addresses shaped like Meta's media servers. [files] lists Instagram's own copy first.
     */
    static List<String> addresses(@Nullable List<CommentPhotoDownload.GifFile> files) {
        List<String> addresses = new ArrayList<>();
        if (files == null) return addresses;
        for (boolean webp : new boolean[]{ true, false }) {
            for (CommentPhotoDownload.GifFile file : files) {
                String address = file == null ? null : webp ? file.webp : file.gif;
                if (address != null && MediaUrlPolicy.shapeRefusal(address) == null && !addresses.contains(address)) {
                    addresses.add(address);
                }
            }
        }
        return addresses;
    }

    /** [address] alone when it's shaped like Meta's media servers, otherwise nothing to try. */
    static List<String> photoAddresses(@Nullable String address) {
        if (address == null || MediaUrlPolicy.shapeRefusal(address) != null) return Collections.emptyList();
        return Collections.singletonList(address);
    }

    /** The first of [addresses] that fetches and reads as a picture, or null. Blocking. Never throws. */
    @Nullable
    static Drawable load(Context application, List<String> addresses, Downloader.Progress progress) {
        for (String address : addresses) {
            if (progress.cancelled()) return null;
            byte[] bytes = fetch(application, address, progress);
            Drawable drawable = bytes == null ? null : decode(bytes);
            if (drawable != null) return drawable;
        }
        return null;
    }

    /**
     * The first of [addresses] on Meta's media servers that fetches and reads as a picture, as its
     * bytes, or null. For a favorite GIF's preview. Blocking. Never throws.
     */
    @Nullable
    public static byte[] fetchPicture(Context application, List<String> addresses) {
        try {
            ProfilePictureViewer.Watch watch = new ProfilePictureViewer.Watch();
            for (String address : addresses) {
                if (address == null || MediaUrlPolicy.shapeRefusal(address) != null) continue;
                byte[] bytes = fetch(application, address, watch);
                if (bytes != null && decode(bytes) != null) return bytes;
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_PHOTO, "favorite GIF preview", failure);
        }
        return null;
    }

    /** [address]'s file as bytes, fetched into a work file that's gone after, or null. Blocking. Never throws. */
    @Nullable
    static byte[] fetch(Context application, String address, Downloader.Progress progress) {
        File file = null;
        try {
            File folder = DashSave.workFolder(application);
            if (folder == null) return null;
            file = File.createTempFile("gif", ".part", folder);
            Downloader.Result fetched = DashSave.fetchWork(address, Downloader.Kind.IMAGE, file,
                    MediaSave.policyFor(application), MAX_BYTES, progress);
            return fetched.ok() ? Files.readAllBytes(file.toPath()) : null;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_GIF_FULL_SCREEN, "load comment GIF", failure);
            return null;
        } finally {
            DashSave.discard(file);
        }
    }

    /** [bytes] read as a picture, animated when the file is, or null when it isn't one. Never throws. */
    @Nullable
    static Drawable decode(byte[] bytes) {
        try {
            return ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes)));
        } catch (Throwable unreadable) {
            return null;
        }
    }

    /** Couldn't open the picture, in the phone's language. Never throws. */
    static void notOpened(Context context, boolean photo) {
        String family = photo ? FamilyNames.COMMENT_PHOTO_ZOOM : FamilyNames.COMMENT_GIF_FULL_SCREEN;
        try {
            HookStatus.counted(family, photo ? PHOTO_NOT_OPENED : NOT_OPENED);
            Context application = context == null ? null : context.getApplicationContext();
            if (application != null) Feedback.show(application, L10n.t(application, "Couldn't open the picture"), false);
        } catch (Throwable t) {
            HookStatus.threw(family, "comment GIF feedback", t);
        }
    }

    /** Copies [name] and says so, or says it couldn't. Never throws. */
    static void copyName(Context context, String name) {
        try {
            Utils.setClipboard(context, L10n.t(context, "GIF name"), name);
            Utils.showToastShort(L10n.t(context, "GIF name copied"));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_GIF_FULL_SCREEN, "copy full screen GIF name", failure);
            try {
                Utils.showToastShort(L10n.t(context, "Couldn't copy the GIF name"));
            } catch (Throwable feedback) {
                HookStatus.threw(FamilyNames.COMMENT_GIF_FULL_SCREEN, "copy full screen GIF name feedback", feedback);
            }
        }
    }

    /** The label of the Favorite button for [favorite] as it is now. */
    static String favoriteLabel(Context context, Favorite favorite) {
        return favorite.isFavorite() ? L10n.t(context, "Remove favorite") : L10n.t(context, "Favorite");
    }

    /** The full screen dialog and what it shows. Made and used on the main thread. */
    static final class Screen {
        final Dialog dialog;
        final ProfilePictureViewer.ZoomView picture;
        final ProgressBar spinner;
        final TextView close;
        @Nullable final TextView name;
        @Nullable final TextView copy;
        @Nullable final TextView favorite;
        final ProfilePictureViewer.Watch watch = new ProfilePictureViewer.Watch();
        private final Activity activity;
        private final boolean photo;

        Screen(Activity activity, @Nullable Details details, boolean photo) {
            this.activity = activity;
            this.photo = photo;
            dialog = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundColor(ScreenColors.DEFAULT.background);
            FrameLayout preview = new FrameLayout(activity);
            root.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

            picture = new ProfilePictureViewer.ZoomView(activity);
            picture.setVisibility(View.INVISIBLE);
            preview.addView(picture, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
            spinner = new ProgressBar(activity);
            spinner.setIndeterminateTintList(ColorStateList.valueOf(ScreenColors.DEFAULT.heading));
            spinner.setContentDescription(L10n.t(activity, "Loading the picture..."));
            spinner.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            preview.addView(spinner, new FrameLayout.LayoutParams(Dim.dp(48), Dim.dp(48), Gravity.CENTER));

            String shownName = details == null ? null : details.name;
            if (shownName != null) {
                name = new TextView(activity);
                name.setText(shownName);
                name.setTextColor(ScreenColors.DEFAULT.heading);
                name.setTextSize(16);
                name.setMaxLines(2);
                name.setEllipsize(TextUtils.TruncateAt.END);
                name.setGravity(Gravity.CENTER_HORIZONTAL);
                name.setTextIsSelectable(false);
                name.setPaddingRelative(Dim.dp(16), Dim.dp(12), Dim.dp(16), 0);
                root.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
            } else {
                name = null;
            }

            // Copy name and Favorite share a row above Close: three buttons on one row broke
            // "Remove favorite" mid-word on a 720 pixel screen.
            LinearLayout tools = new LinearLayout(activity);
            tools.setOrientation(LinearLayout.HORIZONTAL);
            tools.setBaselineAligned(false);
            tools.setBackgroundColor(ScreenColors.DEFAULT.background);
            tools.setPaddingRelative(Dim.dp(16), Dim.dp(12), Dim.dp(16), 0);
            if (shownName != null) {
                copy = new Button(activity);
                copy.setText(L10n.t(activity, "Copy name"));
                ScreenColors.styleAction(copy, false);
                copy.setOnClickListener(view -> copyName(activity, shownName));
                tools.addView(copy, action(tools));
            } else {
                copy = null;
            }
            Favorite kept = details == null ? null : details.favorite;
            if (kept != null) {
                favorite = new Button(activity);
                favorite.setText(favoriteLabel(activity, kept));
                ScreenColors.styleAction(favorite, false);
                favorite.setOnClickListener(view -> {
                    kept.toggle(activity);
                    favorite.setText(favoriteLabel(activity, kept));
                });
                tools.addView(favorite, action(tools));
            } else {
                favorite = null;
            }
            if (tools.getChildCount() > 0) {
                root.addView(tools, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            LinearLayout bar = new LinearLayout(activity);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            bar.setBackgroundColor(ScreenColors.DEFAULT.background);
            bar.setPaddingRelative(Dim.dp(16), Dim.dp(12), Dim.dp(16), Dim.dp(16));
            close = new Button(activity);
            close.setText(L10n.t(activity, "Close"));
            ScreenColors.styleAction(close, false);
            close.setOnClickListener(view -> dialog.dismiss());
            bar.addView(close, action(bar));
            root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            root.setOnApplyWindowInsetsListener((view, insets) -> {
                Rect safe = ProfilePictureViewer.Screen.safeInsets(insets);
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return insets;
            });
            root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.setFocusableInTouchMode(true);
            root.requestFocus();

            dialog.setContentView(root);
            ProfilePictureViewer.Screen.fill(dialog.getWindow(), ScreenColors.DEFAULT.background);
            dialog.setOnDismissListener(shut -> {
                watch.cancel();
                Drawable shown = picture.getDrawable();
                if (shown instanceof Animatable) ((Animatable) shown).stop();
            });
            dialog.setOnShowListener(shown -> root.requestApplyInsets());
        }

        /**
         * An even share of the row, with a gap before every button but the first. Every button takes the row's
         * height, so one whose label wraps doesn't stand taller than the one beside it.
         */
        private static LinearLayout.LayoutParams action(LinearLayout row) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
            if (row.getChildCount() > 0) params.setMarginStart(Dim.dp(8));
            return params;
        }

        void shown(@Nullable Drawable drawable) {
            String family = photo ? FamilyNames.COMMENT_PHOTO_ZOOM : FamilyNames.COMMENT_GIF_FULL_SCREEN;
            try {
                if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
                if (drawable == null) {
                    dialog.dismiss();
                    notOpened(activity, photo);
                    return;
                }
                spinner.setVisibility(View.GONE);
                if (drawable instanceof AnimatedImageDrawable) {
                    ((AnimatedImageDrawable) drawable).setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE);
                }
                picture.setImageDrawable(drawable);
                picture.fitToView();
                picture.setVisibility(View.VISIBLE);
                if (drawable instanceof Animatable) ((Animatable) drawable).start();
                HookStatus.counted(family, photo ? PHOTO_SHOWN : SHOWN);
            } catch (Throwable failure) {
                HookStatus.threw(family, "show comment GIF", failure);
                dialog.dismiss();
                notOpened(activity, photo);
            }
        }
    }
}
