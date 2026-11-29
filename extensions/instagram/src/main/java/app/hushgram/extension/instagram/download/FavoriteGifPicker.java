/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.List;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.ScreenColors;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.ui.Dim;

/**
 * Favorite comment GIFs' list (#931): each favorite GIF with a still of it and its name. A tap on
 * one sends it, and Remove takes it out of the favorites. Close or Back shuts the list. Everything
 * it shows is already on the phone, so it opens with no fetch.
 */
public final class FavoriteGifPicker {
    private FavoriteGifPicker() {
    }

    /** One favorite in the list. */
    public interface Entry {
        /** The GIF's name, or null when it has none. */
        @Nullable String name();

        /** A still of the GIF as a picture file's bytes, or null. Read off the main thread. */
        @Nullable byte[] preview();
    }

    /** What the list's taps do. Both run on the main thread. */
    public interface Choices {
        /** Sends [entry]. Answers whether it went, which closes the list. */
        boolean send(Entry entry);

        /** Takes [entry] out of the favorites. Answers whether it went, which takes its row away. */
        boolean remove(Entry entry);
    }

    /** Opens the list of [entries] over [activity]. Answers whether it opened. Never throws. */
    public static boolean open(Activity activity, List<? extends Entry> entries, Choices choices) {
        try {
            if (activity == null || activity.isFinishing() || activity.isDestroyed()
                    || entries == null || entries.isEmpty() || choices == null) return false;
            new Screen(activity, entries, choices).dialog.show();
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_PHOTO, "open favorite GIFs", failure);
            return false;
        }
    }

    /** The full screen list. Made and used on the main thread. */
    static final class Screen {
        final Dialog dialog;
        final LinearLayout list;
        final TextView close;

        Screen(Activity activity, List<? extends Entry> entries, Choices choices) {
            dialog = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
            ScreenColors colors = ScreenColors.DEFAULT;
            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundColor(colors.background);

            TextView title = new TextView(activity);
            title.setText(L10n.t(activity, "Favorite GIFs"));
            title.setTextColor(colors.heading);
            title.setTextSize(20);
            title.setAccessibilityHeading(true);
            title.setPaddingRelative(Dim.dp(16), Dim.dp(16), Dim.dp(16), Dim.dp(8));
            root.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            ScrollView scroll = new ScrollView(activity);
            list = new LinearLayout(activity);
            list.setOrientation(LinearLayout.VERTICAL);
            scroll.addView(list, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            for (Entry entry : entries) {
                if (entry != null) list.addView(row(activity, entry, choices, colors));
            }

            LinearLayout bar = new LinearLayout(activity);
            bar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            bar.setPaddingRelative(Dim.dp(16), Dim.dp(12), Dim.dp(16), Dim.dp(16));
            close = new Button(activity);
            close.setText(L10n.t(activity, "Close"));
            ScreenColors.styleAction(close, false);
            close.setOnClickListener(view -> dialog.dismiss());
            bar.addView(close, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            root.setOnApplyWindowInsetsListener((view, insets) -> {
                Rect safe = ProfilePictureViewer.Screen.safeInsets(insets);
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return insets;
            });
            dialog.setContentView(root);
            ProfilePictureViewer.Screen.fill(dialog.getWindow(), colors.background);
            dialog.setOnShowListener(shown -> root.requestApplyInsets());
        }

        /** [entry]'s row: its still, its name and Remove. A tap anywhere else on it sends it. */
        private View row(Activity activity, Entry entry, Choices choices, ScreenColors colors) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPaddingRelative(Dim.dp(16), Dim.dp(8), Dim.dp(16), Dim.dp(8));
            row.setMinimumHeight(Dim.dp(72));

            ImageView still = new ImageView(activity);
            still.setScaleType(ImageView.ScaleType.CENTER_CROP);
            still.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(still, new LinearLayout.LayoutParams(Dim.dp(64), Dim.dp(64)));
            Utils.runOnBackgroundThread(() -> {
                Bitmap picture = still(entry);
                if (picture != null) Utils.runOnMainThread(() -> still.setImageBitmap(picture));
            });

            String shown = entry.name();
            TextView name = new TextView(activity);
            name.setText(shown == null || shown.trim().isEmpty() ? L10n.t(activity, "GIF") : shown.trim());
            name.setTextColor(colors.title);
            name.setTextSize(16);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPaddingRelative(Dim.dp(12), 0, Dim.dp(12), 0);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            Button remove = new Button(activity);
            remove.setText(L10n.t(activity, "Remove"));
            ScreenColors.styleAction(remove, false);
            row.addView(remove, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(view -> {
                try {
                    if (choices.send(entry)) dialog.dismiss();
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.COMMENT_PHOTO, "send favorite GIF", failure);
                }
            });
            remove.setOnClickListener(view -> {
                try {
                    if (!choices.remove(entry)) return;
                    list.removeView(row);
                    if (list.getChildCount() == 0) dialog.dismiss();
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.COMMENT_PHOTO, "remove favorite GIF", failure);
                }
            });
            return row;
        }

        /** [entry]'s still, or null. Blocking. Never throws. */
        @Nullable
        private static Bitmap still(Entry entry) {
            try {
                byte[] bytes = entry.preview();
                return bytes == null ? null : BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            } catch (Throwable unreadable) {
                return null;
            }
        }
    }
}
