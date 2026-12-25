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
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.preference.Preference;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import app.hushgram.extension.instagram.comment.SavedComments;
import app.hushgram.extension.instagram.misc.GlassMenu;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.ui.Dim;

/**
 * The Saved comments page (#1243): a search box and the comments Save comment kept, the newest first,
 * each with who wrote it, when it went up and its text. Tapping one opens its post inside Instagram.
 * A long press copies the comment or its post's link, or takes it off the list.
 */
@SuppressWarnings("deprecation") // Preference is what the settings page builds on.
public final class SavedCommentsPage {
    final Dialog dialog;
    final EditText search;
    final ListView list;
    final TextView empty;
    /** The settings row it was opened from. */
    private final Preference origin;
    private final ScreenColors palette = ScreenColors.current();
    private final Rows rows;
    private final Drawable nothingYet;
    private final Drawable nothingMatches;
    private List<SavedComments.Saved> all = Collections.emptyList();

    private SavedCommentsPage(Context context, Preference row) {
        origin = row;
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
        title.setText(L10n.t(context, "Saved comments"));
        title.setTextColor(palette.title);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setPaddingRelative(Dim.dp(8), 0, 0, 0);
        title.setAccessibilityHeading(true);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(bar);

        TextView hint = new TextView(context);
        hint.setText(L10n.t(context, "Tap a comment to open its post. Hold it to copy it or take it off the list."));
        hint.setTextColor(palette.summary);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        hint.setPaddingRelative(Dim.dp(18), 0, Dim.dp(18), Dim.dp(4));
        root.addView(hint);

        search = new EditText(context);
        search.setHint(L10n.t(context, "Search"));
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        ScreenColors.styleField(search);
        Drawable glass = SettingsIcons.icon(context, SettingsIcons.SEARCH, palette.summary);
        glass.setBounds(0, 0, Dim.dp(20), Dim.dp(20));
        search.setCompoundDrawablesRelative(glass, null, null, null);
        search.setCompoundDrawablePadding(Dim.dp(12));
        LinearLayout.LayoutParams searchSpace = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        // Where the Sent follow requests page's sits.
        searchSpace.setMarginStart(Dim.dp(18));
        searchSpace.setMarginEnd(Dim.dp(18));
        searchSpace.topMargin = Dim.dp(4);
        searchSpace.bottomMargin = Dim.dp(4);
        root.addView(search, searchSpace);

        FrameLayout body = new FrameLayout(context);
        list = new ListView(context);
        list.setDivider(null);
        list.setCacheColorHint(Color.TRANSPARENT);
        list.setClipToPadding(false);
        rows = new Rows(context, palette);
        list.setAdapter(rows);
        list.setOnItemClickListener((parent, view, position, id) -> tapped(view, rows.get(position)));
        list.setOnItemLongClickListener((parent, view, position, id) -> options(view, rows.get(position)));
        body.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        empty = new TextView(context);
        empty.setTextColor(palette.summary);
        empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(Dim.dp(32), Dim.dp(32), Dim.dp(32), Dim.dp(32));
        empty.setCompoundDrawablePadding(Dim.dp(12));
        nothingYet = emptyMark(context, SettingsIcons.COMMENTS);
        nothingMatches = emptyMark(context, SettingsIcons.SEARCH);
        body.addView(empty, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        list.setEmptyView(empty);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
            }
            @Override public void afterTextChanged(Editable text) {
                show();
            }
        });

        SettingsDialog.keepOffTheBars(root);
        FocusRest.on(root);
        dialog.setContentView(root);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(palette.background));
            palette.paintBars(window);
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.setNavigationBarContrastEnforced(false);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
    }

    /** Opens the page over the settings, from the Your saved comments [row]. */
    static SavedCommentsPage open(Context context, Preference row) {
        SavedCommentsPage page = new SavedCommentsPage(context, row);
        page.show();
        page.read();
        page.dialog.show();
        return page;
    }

    /** Reads the list off the main thread, since the first read comes from a file. */
    private void read() {
        Context context = dialog.getContext();
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!Utils.runOnBackgroundThread(() -> {
            List<SavedComments.Saved> read = SavedComments.all(application);
            Utils.runOnMainThread(() -> {
                all = read;
                show();
            });
        })) {
            all = SavedComments.all(application);
            show();
        }
    }

    private void show() {
        rows.set(SavedComments.matching(all, String.valueOf(search.getText())));
        empty.setText(all.isEmpty() ? HushgramPreferenceFragment.savedCommentsSummary(all)
                : L10n.t(dialog.getContext(), "Nothing matches."));
        empty.setCompoundDrawablesRelative(null, all.isEmpty() ? nothingYet : nothingMatches, null, null);
    }

    static final int COPY_COMMENT = 1;
    static final int COPY_LINK = 2;
    static final int REMOVE = 3;

    /** What a long press on [saved]'s row offers: copying its text or its post's link, and taking it off the list. */
    static void fill(Menu menu, SavedComments.Saved saved) {
        menu.add(Menu.NONE, COPY_COMMENT, Menu.NONE, L10n.t("Copy comment"));
        if (!saved.link.isEmpty()) menu.add(Menu.NONE, COPY_LINK, Menu.NONE, L10n.t("Copy link"));
        menu.add(Menu.NONE, REMOVE, Menu.NONE, L10n.t("Remove from the list"));
    }

    /** A tap opens [saved]'s post, or the long press menu for a comment whose post isn't known. */
    private void tapped(View row, SavedComments.Saved saved) {
        if (saved.link.isEmpty()) {
            options(row, saved);
        } else {
            go(row.getContext(), Uri.parse(saved.link));
        }
    }

    private boolean options(View anchor, SavedComments.Saved saved) {
        PopupMenu menu = new PopupMenu(anchor.getContext(), anchor);
        fill(menu.getMenu(), saved);
        menu.setOnMenuItemClickListener(item -> pick(item.getItemId(), saved));
        GlassMenu.pop(menu, anchor);
        return true;
    }

    /** Does what the long press menu's [id] says for [saved]. */
    boolean pick(int id, SavedComments.Saved saved) {
        switch (id) {
            case COPY_COMMENT:
                Utils.setClipboard(dialog.getContext(), L10n.t("Copy comment"), saved.text);
                Utils.showToastShort(L10n.t("Comment copied"));
                return true;
            case COPY_LINK:
                Utils.setClipboard(dialog.getContext(), "Instagram", saved.link);
                Utils.showToastShort(L10n.t("Copied"));
                return true;
            case REMOVE:
                remove(saved);
                return true;
            default:
                return false;
        }
    }

    /**
     * Takes [saved] off the list and the page at once, says so, and brings the settings row up to
     * date. The file catches up off the main thread. The settings lock holds it.
     */
    void remove(SavedComments.Saved saved) {
        if (!HushgramPreferenceFragment.savedCommentsChangeAllowed(origin)) return;
        SavedComments.remove(dialog.getContext(), saved);
        List<SavedComments.Saved> left = new ArrayList<>(all);
        left.remove(saved);
        all = left;
        show();
        origin.setSummary(HushgramPreferenceFragment.savedCommentsSummary(all));
        Utils.showToastShort(L10n.t("Comment removed"));
    }

    private void go(Context context, Uri link) {
        try {
            // This app's own package, so a copy installed next to Instagram opens itself.
            context.startActivity(new Intent(Intent.ACTION_VIEW, link).setPackage(context.getPackageName()));
            // The post opens on the screen under this page, and the settings make way for it.
            Activity activity = SettingsScreenRow.activityOf(context);
            if (activity != null) SettingsEntry.closeForLink(activity);
            dialog.dismiss();
        } catch (ActivityNotFoundException | SecurityException failure) {
            Utils.showToastShort(L10n.t("Couldn't open that one."));
        }
    }

    /** When [saved] went up, or when it was saved for a comment whose time isn't known, as a date. */
    static String when(SavedComments.Saved saved) {
        DateFormat format = DateFormat.getDateInstance(DateFormat.MEDIUM);
        if (saved.posted > 0) return format.format(new Date(saved.posted));
        return L10n.f("Saved %s", format.format(new Date(saved.time)));
    }

    private static RippleDrawable ripple(ScreenColors palette) {
        return new RippleDrawable(ColorStateList.valueOf(ScreenColors.half(palette.heading)), null, new ColorDrawable(Color.WHITE));
    }

    private Drawable emptyMark(Context context, String icon) {
        Drawable mark = SettingsIcons.icon(context, icon, palette.hint);
        mark.setBounds(0, 0, Dim.dp(40), Dim.dp(40));
        return mark;
    }

    private static ImageButton iconButton(Context context, ScreenColors palette, String icon, String label, View.OnClickListener tap) {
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

    /** The list's rows: who wrote the comment, when, then its text. */
    static final class Rows extends BaseAdapter {
        /** How many lines of a comment's text a row shows. A long press copies the rest. */
        static final int TEXT_LINES = 6;

        private final Context context;
        private final ScreenColors palette;
        private List<SavedComments.Saved> shown = Collections.emptyList();

        Rows(Context context, ScreenColors palette) {
            this.context = context;
            this.palette = palette;
        }

        void set(List<SavedComments.Saved> comments) {
            shown = comments;
            notifyDataSetChanged();
        }

        SavedComments.Saved get(int position) {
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
            SavedComments.Saved saved = shown.get(position);
            TextView who = (TextView) row.getChildAt(0);
            who.setText(saved.username.isEmpty() ? "" : "@" + saved.username);
            who.setVisibility(saved.username.isEmpty() ? View.GONE : View.VISIBLE);
            ((TextView) row.getChildAt(1)).setText(when(saved));
            ((TextView) row.getChildAt(2)).setText(saved.text);
            return row;
        }

        private LinearLayout make() {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setMinimumHeight(Dim.dp(64));
            row.setPaddingRelative(Dim.dp(18), Dim.dp(10), Dim.dp(18), Dim.dp(10));
            row.setBackground(ripple(palette));
            TextView who = new TextView(context);
            who.setTextColor(palette.title);
            who.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            who.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            who.setSingleLine(true);
            who.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(who);
            TextView when = new TextView(context);
            when.setTextColor(palette.summary);
            when.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            when.setSingleLine(true);
            row.addView(when);
            TextView text = new TextView(context);
            text.setTextColor(palette.title);
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            text.setMaxLines(TEXT_LINES);
            text.setEllipsize(TextUtils.TruncateAt.END);
            text.setPaddingRelative(0, Dim.dp(4), 0, 0);
            row.addView(text);
            return row;
        }
    }
}
