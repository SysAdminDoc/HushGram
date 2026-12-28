/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.preference.Preference;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import app.hushgram.extension.instagram.download.DownloadQuality;
import app.hushgram.extension.instagram.download.SaveControl;
import app.hushgram.extension.instagram.download.SaveLog;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.ui.Dim;

/**
 * The Download log's page (#1116): the saves running or waiting now, each with a ring for how far it
 * has got, then every save of the log, the newest first, with the account, how it ended, the quality
 * it asked for and when. Tabs show only the saves running or waiting, as a download queue named by
 * account or file (#792), the failed ones, the ones in lower quality, or one kind (posts, reels,
 * stories, comments or sounds, #1169). A tap on a running save cancels it, on a failed
 * or lower one starts it again while Instagram still holds it, and on any other opens its post. Clear
 * empties the log at once. Nothing here goes over the network.
 */
@SuppressWarnings("deprecation") // Preference is what the settings page builds on.
public final class DownloadLogPage {
    /** The tabs in order. */
    static final SaveLog.Filter[] TABS = {
        SaveLog.Filter.ALL, SaveLog.Filter.QUEUE, SaveLog.Filter.FAILED, SaveLog.Filter.LOWER, SaveLog.Filter.POST,
        SaveLog.Filter.REEL, SaveLog.Filter.STORY, SaveLog.Filter.COMMENT, SaveLog.Filter.AUDIO,
    };

    /** The color a save in lower quality is marked with, between the saved one's and the failed one's. */
    private static final int AMBER = 0xFFF9A825;

    final Dialog dialog;
    final TextView[] tabs = new TextView[TABS.length];
    final ListView list;
    final TextView empty;
    /** The line under the title, which says what a tap does on the tab picked. */
    final TextView hint;
    private final ScreenColors palette = ScreenColors.current();
    private final Rows rows;
    private SaveLog.Filter filter = SaveLog.Filter.ALL;
    private List<SaveLog.Entry> all = Collections.emptyList();
    private final SaveControl.Watcher saves = () -> Utils.runOnMainThread(() -> {
        if (watching()) show();
    });
    private final SaveLog.Watcher logged = () -> Utils.runOnMainThread(() -> {
        if (watching()) read();
    });

    private DownloadLogPage(Context context) {
        dialog = new Dialog(context, palette.theme());
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(palette.background);

        LinearLayout bar = new LinearLayout(context);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPaddingRelative(Dim.dp(4), Dim.dp(4), Dim.dp(4), Dim.dp(4));
        bar.addView(iconButton(context, palette, SettingsIcons.BACK, L10n.t(context, "Back"), v -> dialog.dismiss()),
                new LinearLayout.LayoutParams(Dim.dp(48), Dim.dp(48)));
        TextView title = new TextView(context);
        title.setText(L10n.t(context, "Download log"));
        title.setTextColor(palette.title);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setPaddingRelative(Dim.dp(8), 0, 0, 0);
        title.setAccessibilityHeading(true);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        bar.addView(iconButton(context, palette, SettingsIcons.DELETE, L10n.t(context, "Clear download log"), v -> clear()),
                new LinearLayout.LayoutParams(Dim.dp(48), Dim.dp(48)));
        root.addView(bar);

        hint = new TextView(context);
        hint.setTextColor(palette.summary);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        hint.setPaddingRelative(Dim.dp(18), 0, Dim.dp(18), Dim.dp(4));
        root.addView(hint);

        HorizontalScrollView tabScroll = new HorizontalScrollView(context);
        tabScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout tabRow = new LinearLayout(context);
        tabRow.setPaddingRelative(Dim.dp(8), Dim.dp(4), Dim.dp(8), Dim.dp(4));
        for (int at = 0; at < TABS.length; at++) {
            SaveLog.Filter wanted = TABS[at];
            TextView tab = new TextView(context);
            tab.setText(tabLabel(context, wanted));
            tab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            tab.setGravity(Gravity.CENTER);
            tab.setMinHeight(Dim.dp(48));
            tab.setPaddingRelative(Dim.dp(12), 0, Dim.dp(12), 0);
            tab.setBackground(ViewingHistoryPage.tabSurface(palette));
            tab.setOnClickListener(v -> pick(wanted));
            tabs[at] = tab;
            tabRow.addView(tab, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        tabScroll.addView(tabRow);
        root.addView(tabScroll);

        FrameLayout body = new FrameLayout(context);
        list = new ListView(context);
        list.setDivider(null);
        list.setCacheColorHint(Color.TRANSPARENT);
        list.setClipToPadding(false);
        rows = new Rows(context, palette);
        list.setAdapter(rows);
        list.setOnItemClickListener((parent, view, position, id) -> tapped(rows.get(position)));
        body.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        empty = new TextView(context);
        empty.setTextColor(palette.summary);
        empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(Dim.dp(32), Dim.dp(32), Dim.dp(32), Dim.dp(32));
        empty.setCompoundDrawablePadding(Dim.dp(12));
        Drawable mark = SettingsIcons.icon(context, SettingsIcons.DOWNLOADS, palette.hint);
        mark.setBounds(0, 0, Dim.dp(40), Dim.dp(40));
        empty.setCompoundDrawablesRelative(null, mark, null, null);
        body.addView(empty, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        list.setEmptyView(empty);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        SettingsDialog.keepOffTheBars(root);
        FocusRest.on(root);
        dialog.setContentView(root);
        dialog.setOnDismissListener(d -> stopWatching());
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(palette.background));
            palette.paintBars(window);
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.setNavigationBarContrastEnforced(false);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
    }

    /** Opens the page over the settings, from the Download log [row]. */
    static DownloadLogPage open(Context context, @Nullable Preference row) {
        DownloadLogPage page = new DownloadLogPage(context);
        page.pick(SaveLog.Filter.ALL);
        SaveControl.watch(page.saves);
        SaveLog.watch(page.logged);
        page.read();
        page.dialog.show();
        return page;
    }

    /**
     * Whether the page still shows. One that went with its activity, which never calls the dismiss
     * listener, stops watching at the next change.
     */
    private boolean watching() {
        if (dialog.isShowing()) return true;
        stopWatching();
        return false;
    }

    private void stopWatching() {
        SaveControl.unwatch(saves);
        SaveLog.unwatch(logged);
    }

    /** Reads the log off the main thread, since the first read comes from a file. */
    void read() {
        Context context = dialog.getContext();
        if (!Utils.runOnBackgroundThread(() -> {
            List<SaveLog.Entry> read = SaveLog.all(context);
            Utils.runOnMainThread(() -> {
                all = read;
                show();
            });
        })) {
            all = SaveLog.all(context);
            show();
        }
    }

    void pick(SaveLog.Filter wanted) {
        filter = wanted;
        for (int at = 0; at < TABS.length; at++) {
            boolean picked = TABS[at] == wanted;
            tabs[at].setSelected(picked);
            tabs[at].setTextColor(picked ? palette.heading : palette.summary);
            tabs[at].setTypeface(Typeface.create("sans-serif-medium", picked ? Typeface.BOLD : Typeface.NORMAL));
        }
        Context context = dialog.getContext();
        hint.setText(wanted == SaveLog.Filter.QUEUE ? L10n.t(context, "Tap a save to cancel it.")
                : L10n.t(context, "Tap a failed save to try it again, or another one to open its post."));
        show();
    }

    /** The saves running now, then the log's that the tab shows. Saving now shows only the first. */
    void show() {
        List<Object> shown = new ArrayList<>();
        boolean queue = filter == SaveLog.Filter.QUEUE;
        if (filter == SaveLog.Filter.ALL || queue) shown.addAll(SaveControl.running());
        if (!queue) shown.addAll(SaveLog.matching(all, filter));
        rows.set(shown);
        Context context = dialog.getContext();
        empty.setText(queue ? L10n.t(context, "Nothing is saving or waiting.")
                : all.isEmpty() ? L10n.t(context, "Nothing saved yet.") : L10n.t(context, "Nothing matches."));
    }

    /** A running save cancels, a failed or lower one starts again, any other opens its post. */
    void tapped(Object row) {
        if (row instanceof SaveControl.Running) {
            SaveControl.cancel(((SaveControl.Running) row).id);
            return;
        }
        SaveLog.Entry entry = (SaveLog.Entry) row;
        if (entry.status != SaveLog.Status.SAVED && SaveLog.retry(entry)) return;
        if (!entry.shortcode.isEmpty()) {
            go(dialog.getContext(), Uri.parse("https://www.instagram.com/p/" + Uri.encode(entry.shortcode) + "/"));
            return;
        }
        Utils.showToastShort(L10n.t("Open the post and save it again."));
    }

    /** Empties the log and the page at once, and says so. Files already saved stay. */
    void clear() {
        SaveLog.clear(dialog.getContext());
        all = Collections.emptyList();
        show();
        Utils.showToastShort(L10n.t("Download log cleared"));
    }

    private void go(Context context, Uri link) {
        try {
            // This app's own package, so a copy installed next to Instagram opens itself.
            context.startActivity(new Intent(Intent.ACTION_VIEW, link).setPackage(context.getPackageName()));
            Activity activity = SettingsScreenRow.activityOf(context);
            if (activity != null) SettingsEntry.closeForLink(activity);
            dialog.dismiss();
        } catch (ActivityNotFoundException | SecurityException failure) {
            Utils.showToastShort(L10n.t("Couldn't open that one."));
        }
    }

    static String tabLabel(Context context, SaveLog.Filter filter) {
        switch (filter) {
            case QUEUE: return L10n.t(context, "Saving now");
            case FAILED: return L10n.t(context, "Failed");
            case LOWER: return L10n.t(context, "Lower quality");
            case POST: return L10n.t(context, "Posts");
            case REEL: return L10n.t(context, "Reels");
            case STORY: return L10n.t(context, "Stories");
            case COMMENT: return L10n.t(context, "Comments");
            case AUDIO: return L10n.t(context, "Audio");
            default: return L10n.t(context, "All");
        }
    }

    /**
     * What a running save's row is called: the file or account its notification names, then what it
     * saves, so a queue of saves tells one from another (#792). Just what it saves when neither is known.
     */
    static String runningTitle(SaveControl.Running save) {
        String what = SaveControl.title(save);
        return save.label == null || save.label.isEmpty() ? what : L10n.isolate(save.label) + " · " + what;
    }

    /** What a log row says under the account: how it ended, the quality it asked for, when, and where or why. */
    static String details(Context context, SaveLog.Entry entry) {
        // A save that went fine needs no word for it: its mark says so.
        StringBuilder text = new StringBuilder();
        if (entry.status == SaveLog.Status.FAILED) text.append(L10n.t(context, "Download failed")).append(" · ");
        if (entry.status == SaveLog.Status.LOWER) text.append(L10n.t(context, "Saved in lower quality")).append(" · ");
        DownloadQuality quality = DownloadQuality.fromFile(entry.quality);
        if (quality != null) text.append(HushgramPreferenceFragment.qualityLabel(quality)).append(" · ");
        text.append(DateUtils.formatDateTime(context, entry.time(),
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_MONTH));
        String more = entry.status == SaveLog.Status.FAILED ? entry.reason : entry.where;
        if (!more.isEmpty()) text.append('\n').append(more);
        return text.toString();
    }

    static RippleDrawable ripple(ScreenColors palette) {
        return new RippleDrawable(ColorStateList.valueOf(ScreenColors.half(palette.heading)), null, new ColorDrawable(Color.WHITE));
    }

    static ImageButton iconButton(Context context, ScreenColors palette, String icon, String label, View.OnClickListener tap) {
        ImageButton button = new ImageButton(context);
        Drawable drawable = SettingsIcons.icon(context, icon, palette.title);
        drawable.setBounds(0, 0, Dim.dp(24), Dim.dp(24));
        button.setImageDrawable(drawable);
        button.setPadding(Dim.dp(12), Dim.dp(12), Dim.dp(12), Dim.dp(12));
        button.setBackground(ripple(palette));
        button.setContentDescription(label);
        button.setOnClickListener(tap);
        return button;
    }

    /** The list's rows: a ring or a mark, then who and what. */
    static final class Rows extends BaseAdapter {
        private final Context context;
        private final ScreenColors palette;
        private List<Object> shown = Collections.emptyList();

        Rows(Context context, ScreenColors palette) {
            this.context = context;
            this.palette = palette;
        }

        void set(List<Object> rows) {
            shown = rows;
            notifyDataSetChanged();
        }

        Object get(int position) {
            return shown.get(position);
        }

        @Override public int getCount() {
            return shown.size();
        }

        @Override public Object getItem(int position) {
            return shown.get(position);
        }

        @Override public long getItemId(int position) {
            return position;
        }

        @Override public View getView(int position, View reused, ViewGroup parent) {
            LinearLayout row = reused instanceof LinearLayout ? (LinearLayout) reused : make();
            Object item = shown.get(position);
            Ring ring = (Ring) ((ImageView) row.getChildAt(0)).getDrawable();
            LinearLayout words = (LinearLayout) row.getChildAt(1);
            TextView who = (TextView) words.getChildAt(0);
            TextView what = (TextView) words.getChildAt(1);
            if (item instanceof SaveControl.Running) {
                SaveControl.Running save = (SaveControl.Running) item;
                who.setText(runningTitle(save));
                what.setText(SaveControl.status(save));
                ring.show(palette.heading, save.total > 0 ? (float) save.done / save.total : -1f);
                row.setContentDescription(runningTitle(save) + ". " + SaveControl.cancelDescription(save));
            } else {
                SaveLog.Entry entry = (SaveLog.Entry) item;
                who.setText(entry.owner.isEmpty() ? tabLabel(context, kindTab(entry.kind)) : "@" + entry.owner);
                what.setText(details(context, entry));
                ring.show(entry.status == SaveLog.Status.FAILED ? palette.error
                        : entry.status == SaveLog.Status.LOWER ? AMBER : palette.accent, 2f);
                row.setContentDescription(null);
            }
            return row;
        }

        private static SaveLog.Filter kindTab(SaveLog.Kind kind) {
            switch (kind) {
                case POST: return SaveLog.Filter.POST;
                case REEL: return SaveLog.Filter.REEL;
                case STORY: return SaveLog.Filter.STORY;
                case COMMENT: return SaveLog.Filter.COMMENT;
                case AUDIO: return SaveLog.Filter.AUDIO;
                default: return SaveLog.Filter.ALL;
            }
        }

        private LinearLayout make() {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Dim.dp(64));
            row.setPaddingRelative(Dim.dp(16), Dim.dp(8), Dim.dp(16), Dim.dp(8));
            row.setBackground(ripple(palette));

            ImageView mark = new ImageView(context);
            mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            mark.setImageDrawable(new Ring(Dim.dp(3)));
            LinearLayout.LayoutParams markSpace = new LinearLayout.LayoutParams(Dim.dp(28), Dim.dp(28));
            markSpace.setMarginEnd(Dim.dp(16));
            row.addView(mark, markSpace);

            LinearLayout words = new LinearLayout(context);
            words.setOrientation(LinearLayout.VERTICAL);
            TextView who = new TextView(context);
            who.setTextColor(palette.title);
            who.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            who.setSingleLine(true);
            who.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(who);
            TextView what = new TextView(context);
            what.setTextColor(palette.summary);
            what.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            what.setMaxLines(3);
            what.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(what);
            row.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            return row;
        }
    }

    /**
     * A ring: how far a running save has got (0 to 1), a short arc while that isn't known (below 0),
     * or a filled dot for a finished one (above 1), in the color it's given.
     */
    static final class Ring extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float stroke;
        private final RectF box = new RectF();
        private int color = Color.GRAY;
        float progress = 2f;

        Ring(float stroke) {
            this.stroke = stroke;
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        void show(int color, float progress) {
            this.color = color;
            this.progress = progress;
            invalidateSelf();
        }

        @Override public void draw(@NonNull Canvas canvas) {
            box.set(getBounds());
            box.inset(stroke, stroke);
            if (progress > 1f) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(color);
                float radius = Math.min(box.width(), box.height()) / 4f;
                canvas.drawCircle(box.centerX(), box.centerY(), radius, paint);
                return;
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setColor(ScreenColors.half(color));
            canvas.drawOval(box, paint);
            paint.setColor(color);
            canvas.drawArc(box, -90f, progress < 0f ? 90f : Math.max(6f, 360f * progress), false, paint);
        }

        @Override public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override public void setColorFilter(@Nullable ColorFilter filter) {
            paint.setColorFilter(filter);
        }

        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
