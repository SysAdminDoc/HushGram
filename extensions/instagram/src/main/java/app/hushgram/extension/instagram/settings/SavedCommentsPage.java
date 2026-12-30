/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.app.Activity;
import android.app.AlertDialog;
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
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Objects;

import app.hushgram.extension.instagram.comment.SavedComments;
import app.hushgram.extension.instagram.misc.GlassMenu;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.ui.Dim;

/**
 * The Saved comments page (#1243): a search box and the comments Save comment kept, the newest first,
 * each with who wrote it, when it went up and its text. Tapping one opens its post inside Instagram,
 * at the comment when its id is known.
 * A long press copies the comment or its post's link, moves it to another folder, or takes it off
 * the list.
 *
 * <p>Once there are folders, the list goes by folder, each under its name and the comments in no
 * folder last, and a row of chips under the search box shows All or one folder, as the Saved
 * profiles page's do. A long press on a folder's chip or its name renames it or takes it away, its
 * comments staying saved.
 */
@SuppressWarnings("deprecation") // Preference is what the settings page builds on.
public final class SavedCommentsPage {
    final Dialog dialog;
    final EditText search;
    final ListView list;
    final TextView empty;
    /** The folder chips, gone while there are no folders. */
    final HorizontalScrollView chips;
    final LinearLayout chipRow;
    /** The settings row it was opened from. */
    private final Preference origin;
    private final ScreenColors palette = ScreenColors.current();
    private final Rows rows;
    private final Drawable nothingYet;
    private final Drawable nothingMatches;
    private List<SavedComments.Saved> all = Collections.emptyList();
    /** The folder shown, or null for all of them. */
    @Nullable String folder;
    /** What the chips were last built for. */
    @Nullable private List<String> chipsShown;
    @Nullable private String chipsPicked;
    /** Whether the list has been read, so a folder isn't dropped as empty before its comments are in. */
    private boolean readIn;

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
        hint.setText(L10n.t(context, "Tap a comment to see it on its post. Hold it to copy it, move it to another folder or "
                + "take it off the list. Hold a folder to rename or remove it."));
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
        searchSpace.setMarginStart(Dim.dp(ScreenColors.CARD_SIDE_DP));
        searchSpace.setMarginEnd(Dim.dp(ScreenColors.CARD_SIDE_DP));
        searchSpace.topMargin = Dim.dp(4);
        searchSpace.bottomMargin = Dim.dp(4);
        root.addView(search, searchSpace);

        chipRow = new LinearLayout(context);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPaddingRelative(Dim.dp(18), 0, Dim.dp(10), 0);
        chips = new HorizontalScrollView(context);
        chips.setHorizontalScrollBarEnabled(false);
        chips.addView(chipRow);
        chips.setVisibility(View.GONE);
        root.addView(chips, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout body = new FrameLayout(context);
        list = new ListView(context);
        list.setDivider(null);
        list.setCacheColorHint(Color.TRANSPARENT);
        list.setClipToPadding(false);
        rows = new Rows(context, palette);
        list.setAdapter(rows);
        list.setOnItemClickListener((parent, view, position, id) -> {
            Object entry = rows.getItem(position);
            if (entry instanceof SavedComments.Saved) {
                tapped(view, (SavedComments.Saved) entry);
            } else if (((Group) entry).folder != null) {
                folder = ((Group) entry).folder;
                show();
            }
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            Object entry = rows.getItem(position);
            if (entry instanceof SavedComments.Saved) return options(view, (SavedComments.Saved) entry);
            String name = ((Group) entry).folder;
            return name != null && folderOptions(view, name);
        });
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
                readIn = true;
                show();
            });
        })) {
            all = SavedComments.all(application);
            readIn = true;
            show();
        }
    }

    private void show() {
        // A folder its last comment left is gone, and the page shows them all again.
        if (readIn && folder != null && SavedComments.inFolder(all, folder).isEmpty()) folder = null;
        List<String> folders = SavedComments.folders(all);
        showChips(folders);
        List<SavedComments.Saved> shown = SavedComments.matching(SavedComments.inFolder(all, folder),
                String.valueOf(search.getText()));
        rows.set(entries(shown, folder == null && !folders.isEmpty()));
        empty.setText(all.isEmpty() ? HushgramPreferenceFragment.savedCommentsSummary(all)
                : L10n.t(dialog.getContext(), "Nothing matches."));
        empty.setCompoundDrawablesRelative(null, all.isEmpty() ? nothingYet : nothingMatches, null, null);
    }

    /** A folder's name over its comments on the list, or for null, over the comments in no folder. */
    static final class Group {
        @Nullable final String folder;

        Group(@Nullable String folder) {
            this.folder = folder;
        }
    }

    /**
     * The list's rows for [shown]: with [grouped], each folder's name alphabetically and its comments
     * under it, then the comments in no folder under their own name, each group in [shown]'s order.
     * Without, [shown] as it is.
     */
    static List<Object> entries(List<SavedComments.Saved> shown, boolean grouped) {
        if (!grouped) return new ArrayList<>(shown);
        List<Object> entries = new ArrayList<>(shown.size() + 4);
        for (String name : SavedComments.folders(shown)) {
            entries.add(new Group(name));
            entries.addAll(SavedComments.inFolder(shown, name));
        }
        boolean none = false;
        for (SavedComments.Saved saved : shown) {
            if (!saved.folder.isEmpty()) continue;
            if (!none) entries.add(new Group(null));
            none = true;
            entries.add(saved);
        }
        return entries;
    }

    /** All, then a chip for each folder, built again only when the folders or the one shown changed. */
    private void showChips(List<String> folders) {
        if (folders.equals(chipsShown) && Objects.equals(folder, chipsPicked)) return;
        chipsShown = folders;
        chipsPicked = folder;
        chipRow.removeAllViews();
        chips.setVisibility(folders.isEmpty() ? View.GONE : View.VISIBLE);
        if (folders.isEmpty()) return;
        chipRow.addView(chip(L10n.t(dialog.getContext(), "All"), null));
        for (String name : folders) chipRow.addView(chip(name, name));
    }

    /** A chip that shows folder [name], or every comment for null. */
    private TextView chip(String label, @Nullable String name) {
        boolean shown = name == null ? folder == null : name.equalsIgnoreCase(folder);
        TextView chip = SavedProfilesPage.chipView(dialog.getContext(), palette, label, shown);
        chip.setOnClickListener(v -> {
            folder = name;
            show();
        });
        if (name != null) chip.setOnLongClickListener(v -> folderOptions(v, name));
        return chip;
    }

    static final int COPY_COMMENT = 1;
    static final int COPY_LINK = 2;
    static final int REMOVE = 3;
    static final int MOVE = 4;

    /** What a long press on [saved]'s row offers: copying its text or its post's link, its folder, and taking it off the list. */
    static void fill(Menu menu, SavedComments.Saved saved) {
        menu.add(Menu.NONE, COPY_COMMENT, Menu.NONE, L10n.t("Copy comment"));
        if (!saved.link.isEmpty()) menu.add(Menu.NONE, COPY_LINK, Menu.NONE, L10n.t("Copy link"));
        menu.add(Menu.NONE, MOVE, Menu.NONE, L10n.t("Move to folder"));
        menu.add(Menu.NONE, REMOVE, Menu.NONE, L10n.t("Remove from the list"));
    }

    /**
     * A tap opens [saved]'s post at the comment, or just the post for a comment saved without its
     * id, or the long press menu for a comment whose post isn't known.
     */
    private void tapped(View row, SavedComments.Saved saved) {
        if (saved.link.isEmpty()) {
            options(row, saved);
        } else {
            go(row.getContext(), Uri.parse(SavedComments.commentLink(saved)));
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
            case MOVE:
                chooseFolder(dialog.getContext(), L10n.t("Move to folder"), SavedComments.folders(all), saved.folder,
                        saved.folder, chosen -> moveTo(saved, chosen));
                return true;
            case REMOVE:
                remove(saved);
                return true;
            default:
                return false;
        }
    }

    /** Puts [saved] in [chosen], or in no folder when it's empty, on the page at once, and says where it is now. */
    void moveTo(SavedComments.Saved saved, String chosen) {
        if (!HushgramPreferenceFragment.savedCommentsChangeAllowed(origin)) return;
        SavedComments.Saved moved = SavedComments.moveTo(dialog.getContext(), saved, chosen);
        if (moved == null) return;
        List<SavedComments.Saved> changed = new ArrayList<>(all);
        int at = changed.indexOf(saved);
        if (at >= 0) changed.set(at, moved);
        all = changed;
        show();
        Utils.showToastShort(moved.folder.isEmpty() ? L10n.t("The comment is in no folder now")
                : L10n.f("Comment moved to %s", moved.folder));
    }

    private boolean folderOptions(View anchor, String name) {
        PopupMenu menu = new PopupMenu(anchor.getContext(), anchor);
        SavedProfilesPage.fillFolder(menu.getMenu());
        menu.setOnMenuItemClickListener(item -> pickForFolder(item.getItemId(), name));
        GlassMenu.pop(menu, anchor);
        return true;
    }

    /** Does what the folder menu's [id] says for folder [name], as on the Saved profiles page. */
    boolean pickForFolder(int id, String name) {
        switch (id) {
            case SavedProfilesPage.RENAME_FOLDER:
                SavedProfilesPage.askName(dialog.getContext(), L10n.t("Rename folder"), name, L10n.t("Save"),
                        typed -> renameFolder(name, typed));
                return true;
            case SavedProfilesPage.REMOVE_FOLDER:
                renameFolder(name, "");
                return true;
            default:
                return false;
        }
    }

    /**
     * Puts the comments in folder [from] in [to], or in no folder when [to] is empty, and shows the
     * folder they're in now. They stay saved either way.
     */
    void renameFolder(String from, String to) {
        if (!HushgramPreferenceFragment.savedCommentsChangeAllowed(origin)) return;
        String now = SavedComments.renameFolder(dialog.getContext(), from, to);
        List<SavedComments.Saved> changed = new ArrayList<>(all.size());
        for (SavedComments.Saved saved : all) changed.add(saved.isIn(from) ? saved.in(now) : saved);
        all = changed;
        folder = now.isEmpty() ? null : now;
        show();
        Utils.showToastShort(now.isEmpty() ? L10n.f("Removed the folder %s", from) : L10n.f("Renamed the folder to %s", now));
    }

    /**
     * Asks which folder under [title]: [first] at the top, which is the folder the newest saved
     * comment went into, then the others alphabetically, and No folder, with the [current] one
     * marked when there is one. A tap takes it at once. New folder asks for a name and takes that.
     * The answer goes to [pick], empty for no folder.
     */
    public static AlertDialog chooseFolder(Context context, String title, List<String> folders, @Nullable String first,
                                           @Nullable String current, SavedProfilesPage.FolderPick pick) {
        List<String> order = folderOrder(folders, first);
        CharSequence[] labels = new CharSequence[order.size()];
        int marked = -1;
        for (int at = 0; at < order.size(); at++) {
            String name = order.get(at);
            labels[at] = name.isEmpty() ? L10n.t(context, "No folder") : name;
            if (current != null && name.equalsIgnoreCase(current)) marked = at;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(HushgramPreferenceFragment.themed(context)).setTitle(title);
        if (current == null) {
            builder.setItems(labels, (shown, which) -> pick.picked(order.get(which)));
        } else {
            builder.setSingleChoiceItems(labels, marked, (shown, which) -> {
                shown.dismiss();
                pick.picked(order.get(which));
            });
        }
        AlertDialog question = builder
                .setNeutralButton(L10n.t(context, "New folder"), (shown, which) ->
                        SavedProfilesPage.askName(context, L10n.t(context, "New folder"), "", L10n.t(context, "Create"), pick))
                .setNegativeButton(L10n.t(context, "Cancel"), null)
                .create();
        question.show();
        if (marked >= 0) question.getListView().setItemChecked(marked, true);
        return question;
    }

    /** [folders] in a folder question's order: [first] at the top, then the rest, and "" for No folder last unless it's first. */
    static List<String> folderOrder(List<String> folders, @Nullable String first) {
        String top = first == null ? "" : first;
        List<String> order = new ArrayList<>(folders.size() + 1);
        for (String name : folders) {
            if (name.equalsIgnoreCase(top)) order.add(0, name);
            else order.add(name);
        }
        if (top.isEmpty()) order.add(0, "");
        else order.add("");
        return order;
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

    /** The list's rows: who wrote the comment, when, then its text, and a folder's name over its comments. */
    static final class Rows extends BaseAdapter {
        /** How many lines of a comment's text a row shows. A long press copies the rest. */
        static final int TEXT_LINES = 6;

        private final Context context;
        private final ScreenColors palette;
        /** {@link SavedComments.Saved} rows and {@link Group} names, as {@link #entries} lays them out. */
        private List<Object> shown = Collections.emptyList();

        Rows(Context context, ScreenColors palette) {
            this.context = context;
            this.palette = palette;
        }

        void set(List<Object> entries) {
            shown = entries;
            notifyDataSetChanged();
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

        @Override public int getViewTypeCount() {
            return 2;
        }

        @Override public int getItemViewType(int position) {
            return shown.get(position) instanceof Group ? 1 : 0;
        }

        @Override public View getView(int position, View reused, ViewGroup parent) {
            if (shown.get(position) instanceof Group) {
                TextView name = reused instanceof TextView ? (TextView) reused : heading();
                String folder = ((Group) shown.get(position)).folder;
                name.setText(folder == null ? L10n.t(context, "No folder") : folder);
                return name;
            }
            LinearLayout row = reused instanceof LinearLayout ? (LinearLayout) reused : make();
            SavedComments.Saved saved = (SavedComments.Saved) shown.get(position);
            TextView who = (TextView) row.getChildAt(0);
            who.setText(saved.username.isEmpty() ? "" : "@" + saved.username);
            who.setVisibility(saved.username.isEmpty() ? View.GONE : View.VISIBLE);
            ((TextView) row.getChildAt(1)).setText(when(saved));
            ((TextView) row.getChildAt(2)).setText(saved.text);
            return row;
        }

        /** A folder's name over its comments, in the color the settings' section names have. */
        private TextView heading() {
            TextView name = new TextView(context);
            name.setTextColor(palette.heading);
            name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER_VERTICAL);
            name.setMinHeight(Dim.dp(48));
            name.setPaddingRelative(Dim.dp(18), Dim.dp(8), Dim.dp(18), 0);
            name.setAccessibilityHeading(true);
            name.setBackground(ripple(palette));
            return name;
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
