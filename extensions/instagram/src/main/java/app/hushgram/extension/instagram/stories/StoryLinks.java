/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.misc.LinkCleaner;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.ScreenColors;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.ui.Dim;

/**
 * Links in the menu a story's three dots open, for "Links in the story menu".
 *
 * <p>The row rides on Download any story's menu hooks: {@link
 * app.hushgram.extension.instagram.download.StoryDownload#labels} adds it and {@link
 * app.hushgram.extension.instagram.download.StoryDownload#save} hands its tap here. It shows only
 * on a story with a link sticker, read from the story's own list of them through InstagramMedia's
 * bridges, so a sticker that's hidden, shrunk or dragged off screen still counts.
 *
 * <p>A tap lists each link once, in the story's order, the way {@link LinkCleaner#storyLink} leaves
 * it: out of Instagram's link shim, without Instagram's tracking keys, Meta's click id and the utm_
 * keys. A link that isn't a web address isn't listed. Nothing is fetched: a link opens only when
 * it's tapped, in the app the phone opens web links with, and a press and hold copies it. The story
 * stays paused while the list shows ({@link #afterList}).
 *
 * <p>Nothing here throws into Instagram.
 */
public final class StoryLinks {
    private StoryLinks() {
    }

    static final String FAMILY = FamilyNames.STORY_DOWNLOAD;
    static final String HOOK = "story links";
    static final String COUNT_LISTED = "story links listed";
    static final String COUNT_OPENED = "story link opened";
    static final String COUNT_COPIED = "story link copied";
    static final String COUNT_UNREAD = "story link sticker not read";

    /** Whether the list a story's menu opened is showing. Main thread only. */
    private static WeakReference<AlertDialog> list = new WeakReference<>(null);

    /** The story menu's own close, waiting for the list to close. Main thread only. */
    @Nullable
    private static Runnable afterList;

    /**
     * Whether a story's menu gets Links: the switch is on, HushGram isn't paused, and Download any
     * story, whose menu hooks carry the row, is in the build. Never throws.
     */
    public static boolean offersRow() {
        try {
            return Utils.settingsReady() && Settings.STORY_LINKS_IN_MENU.get() && SettingsStatus.storyDownload();
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, HOOK, failure);
            return false;
        }
    }

    /**
     * The links the story whose Media is [media] carries, each once, in its order, as {@link
     * LinkCleaner#storyLink} leaves them. Empty when it has none, or none is a web address. A
     * sticker that can't be read is counted and passed over. Never throws.
     */
    static List<String> links(@Nullable Object media) {
        if (media == null) return Collections.emptyList();
        try {
            List<?> stickers = InstagramMedia.storyLinkStickers(media);
            if (stickers == null || stickers.isEmpty()) return Collections.emptyList();
            Set<String> links = new LinkedHashSet<>();
            for (Object sticker : new ArrayList<>(stickers)) {
                try {
                    Object link = sticker == null ? null : InstagramMedia.storyLinkInfo(sticker);
                    String cleaned = link == null ? null : LinkCleaner.storyLink(InstagramMedia.storyLinkUrl(link));
                    if (cleaned != null) links.add(cleaned);
                } catch (Throwable unread) {
                    HookStatus.counted(FAMILY, COUNT_UNREAD);
                }
            }
            return new ArrayList<>(links);
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, HOOK, failure);
            return Collections.emptyList();
        }
    }

    /** The menu's row, Links, for the story whose Media is [media], or null when it doesn't get one. Never throws. */
    @Nullable
    public static String menuLabel(@Nullable Object media) {
        if (media == null || !offersRow() || links(media).isEmpty()) return null;
        return L10n.t(Utils.getContext(), "Links");
    }

    /** Whether [label], a tapped row, is Links, however the menu styled it. */
    public static boolean isMenuLabel(@Nullable CharSequence label) {
        return label != null && L10n.t(Utils.getContext(), "Links").contentEquals(label);
    }

    /**
     * A tap on Links in the menu of the story whose Media is [media]: its links in a list over the
     * screen. Answers whether the list showed. Never throws.
     */
    public static boolean fromMenu(@Nullable Object media) {
        try {
            if (!offersRow()) return false;
            List<String> links = links(media);
            Activity activity = Utils.getActivity();
            if (links.isEmpty() || activity == null || activity.isFinishing()) return false;
            HookStatus.invoked(FAMILY);
            AlertDialog shown = show(activity, links);
            list = new WeakReference<>(shown);
            HookStatus.counted(FAMILY, COUNT_LISTED);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FAMILY, HOOK, failure);
            return false;
        }
    }

    /**
     * Holds [then], the story menu's own close, which plays the story again, while the list shows,
     * and answers true. It runs once the list closes, however it closes. False when no list shows,
     * so the caller runs it now.
     */
    public static boolean afterList(Runnable then) {
        AlertDialog shown = list.get();
        if (shown == null || !shown.isShowing()) return false;
        afterList = then;
        return true;
    }

    /** The list closed: the story menu's close waiting on it, if any, runs now. */
    private static void listClosed() {
        list = new WeakReference<>(null);
        Runnable then = afterList;
        afterList = null;
        if (then != null) then.run();
    }

    /** [links] in a list over [activity], titled Links in this story, with a Close. */
    private static AlertDialog show(Activity activity, List<String> links) {
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(L10n.t(activity, "Links in this story"))
                .setNegativeButton(L10n.t(activity, "Close"), null);
        Context themed = builder.getContext();
        AlertDialog dialog = builder.create();
        LinearLayout rows = new LinearLayout(themed);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, Dim.dp(8), 0, Dim.dp(8));
        for (String link : links) rows.addView(row(themed, link, dialog, activity));
        ScreenColors.startTextAtTheStart(rows);
        ScrollView scroll = new ScrollView(themed);
        scroll.addView(rows);
        dialog.setView(scroll);
        dialog.setOnDismissListener(gone -> {
            try {
                listClosed();
            } catch (Throwable failure) {
                HookStatus.threw(FAMILY, HOOK, failure);
            }
        });
        dialog.show();
        ScreenColors.dialog(dialog);
        return dialog;
    }

    /**
     * One link's row: where it goes over the whole link. A tap closes the list and opens the link,
     * a press and hold copies it and leaves the list open.
     */
    static View row(Context themed, String link, AlertDialog dialog, Activity activity) {
        ScreenColors colors = ScreenColors.DEFAULT;
        LinearLayout row = new LinearLayout(themed);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Dim.dp(56));
        row.setPadding(Dim.dp(16), Dim.dp(10), Dim.dp(16), Dim.dp(10));
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(colors.card);
        surface.setCornerRadius(Dim.dp(12));
        surface.setStroke(Dim.dp(1), colors.outline);
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(ScreenColors.half(colors.heading)), surface, null));
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        place.setMargins(Dim.dp(16), Dim.dp(4), Dim.dp(16), Dim.dp(4));
        row.setLayoutParams(place);
        row.setFocusable(true);

        String host = host(link);
        if (host != null) {
            TextView site = new TextView(themed);
            site.setText(host);
            site.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            site.setTextColor(colors.title);
            site.setTypeface(Typeface.DEFAULT_BOLD);
            site.setSingleLine(true);
            site.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(site);
        }
        TextView address = new TextView(themed);
        address.setText(link);
        address.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        address.setTextColor(colors.summary);
        address.setMaxLines(3);
        address.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(address);

        row.setContentDescription(link);
        row.setOnClickListener(view -> {
            try {
                dialog.dismiss();
                open(activity, link);
            } catch (Throwable failure) {
                HookStatus.threw(FAMILY, HOOK, failure);
            }
        });
        row.setOnLongClickListener(view -> {
            try {
                copy(themed, link);
            } catch (Throwable failure) {
                HookStatus.threw(FAMILY, HOOK, failure);
            }
            return true;
        });
        return row;
    }

    /** Where [link] goes, its host without a leading www., or null when it has none. */
    @Nullable
    static String host(String link) {
        String host = Uri.parse(link).getHost();
        if (host == null || host.isEmpty()) return null;
        return host.regionMatches(true, 0, "www.", 0, 4) && host.length() > 4 ? host.substring(4) : host;
    }

    /**
     * Opens [link] in the app the phone opens web links with. Only an app that declares it opens web
     * links takes it. Says so when none does.
     */
    static void open(Activity activity, String link) {
        Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(link));
        view.addCategory(Intent.CATEGORY_BROWSABLE);
        try {
            activity.startActivity(view);
            HookStatus.counted(FAMILY, COUNT_OPENED);
        } catch (ActivityNotFoundException | SecurityException missing) {
            // Only the class goes to the log: the exception's text quotes the intent, and so the link.
            String kind = missing.getClass().getSimpleName();
            Logger.printDebug(() -> "Story links: no app took the link (" + kind + ")");
            Utils.showToastLong(L10n.t("No app can open this link."));
        }
    }

    /** Puts [link] on the clipboard and says so. */
    static void copy(Context context, String link) {
        Utils.setClipboard(context, L10n.t(context, "Copy link"), link);
        HookStatus.counted(FAMILY, COUNT_COPIED);
        Utils.showToastShort(L10n.t(context, "Link copied"));
    }

    static void resetForTests() {
        AlertDialog shown = list.get();
        list = new WeakReference<>(null);
        afterList = null;
        if (shown != null && shown.isShowing()) shown.dismiss();
    }
}
