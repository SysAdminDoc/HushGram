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
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.preference.Preference;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import app.hushgram.extension.instagram.direct.OnlineHistory;
import app.hushgram.extension.instagram.download.ProfileHistory;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.ui.Dim;

/**
 * The online history's own page (#590): a search box and every time someone in your messages was
 * seen coming online or going offline, each with how long ago and the exact time. Tapping a row
 * opens that account's profile. Chips under the search put the list newest or oldest first or by
 * username, and show one account alone (#966); the page remembers both for the next time it opens.
 */
@SuppressWarnings("deprecation") // Preference is what the settings page builds on.
final class OnlineHistoryPage {
    /** The orders the page lists the changes in, saved by name. */
    enum Order {
        NEWEST, OLDEST, USERNAME;

        /** The chip's words, each a literal of its own so the tables can carry it. */
        String label(Context context) {
            switch (this) {
                case OLDEST: return L10n.t(context, "Oldest first");
                case USERNAME: return L10n.t(context, "By username");
                default: return L10n.t(context, "Newest first");
            }
        }

        /** The order saved as [name], newest first for anything else. */
        static Order of(@Nullable String name) {
            for (Order order : values()) if (order.name().equals(name)) return order;
            return NEWEST;
        }
    }

    final Dialog dialog;
    final EditText search;
    /** The order chips. */
    final LinearLayout orders;
    /** Everyone, then a chip for each account with a username. */
    final LinearLayout accounts;
    final ListView list;
    final TextView empty;
    private final ScreenColors palette = ScreenColors.current();
    private final Rows rows;
    private final Drawable nothingYet;
    private final Drawable nothingMatches;
    private List<OnlineHistory.Event> all = Collections.emptyList();
    /** Whether the changes were read, so an account missing from them is really gone. */
    private boolean readYet;
    /** Undo after Clear. Closing the page makes the clear final. */
    final UndoBar undo;

    private OnlineHistoryPage(Context context, Preference row) {
        dialog = new Dialog(context, palette.theme());
        undo = new UndoBar(context, palette);
        dialog.setOnDismissListener(gone -> undo.hide());
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(palette.background);

        LinearLayout bar = new LinearLayout(context);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPaddingRelative(Dim.dp(4), Dim.dp(4), Dim.dp(4), Dim.dp(4));
        bar.addView(iconButton(context, palette, SettingsIcons.BACK, L10n.t(context, "Back"), v -> dialog.dismiss()),
                new LinearLayout.LayoutParams(Dim.dp(48), Dim.dp(48)));
        TextView title = new TextView(context);
        title.setText(L10n.t(context, "Online history"));
        title.setTextColor(palette.title);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setPaddingRelative(Dim.dp(8), 0, 0, 0);
        title.setAccessibilityHeading(true);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        bar.addView(iconButton(context, palette, SettingsIcons.DELETE, L10n.t(context, "Clear online history"), v ->
                HushgramPreferenceFragment.clearOnlineHistory(row, row, this::read, undo)),
                new LinearLayout.LayoutParams(Dim.dp(48), Dim.dp(48)));
        root.addView(bar);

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
        // Where the profile history's search sits.
        searchSpace.setMarginStart(Dim.dp(ScreenColors.CARD_SIDE_DP));
        searchSpace.setMarginEnd(Dim.dp(ScreenColors.CARD_SIDE_DP));
        searchSpace.topMargin = Dim.dp(4);
        searchSpace.bottomMargin = Dim.dp(4);
        root.addView(search, searchSpace);
        orders = chipRow(context, root);
        accounts = chipRow(context, root);

        FrameLayout body = new FrameLayout(context);
        list = new ListView(context);
        list.setDivider(null);
        list.setCacheColorHint(Color.TRANSPARENT);
        list.setClipToPadding(false);
        rows = new Rows(context, palette);
        list.setAdapter(rows);
        list.setOnItemClickListener((parent, view, position, id) -> go(context, link(rows.get(position))));
        body.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        empty = new TextView(context);
        empty.setTextColor(palette.summary);
        empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(Dim.dp(32), Dim.dp(32), Dim.dp(32), Dim.dp(32));
        empty.setCompoundDrawablePadding(Dim.dp(12));
        nothingYet = emptyMark(context, SettingsIcons.PERSON);
        nothingMatches = emptyMark(context, SettingsIcons.SEARCH);
        body.addView(empty, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        list.setEmptyView(empty);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        // Undo after Clear, under the list as it is under the settings.
        LinearLayout.LayoutParams undoSpace = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        undoSpace.setMargins(Dim.dp(ScreenColors.CARD_SIDE_DP), Dim.dp(8), Dim.dp(ScreenColors.CARD_SIDE_DP), Dim.dp(8));
        root.addView(undo.view, undoSpace);

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
            }
            @Override public void afterTextChanged(Editable text) {
                list();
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

    /** Opens the page over the settings, from the online history's row. */
    static OnlineHistoryPage open(Context context, Preference row) {
        OnlineHistoryPage page = new OnlineHistoryPage(context, row);
        page.show();
        page.read();
        page.dialog.show();
        return page;
    }

    /** Reads the changes off the main thread, since the first read comes from a file. */
    private void read() {
        Context application = dialog.getContext().getApplicationContext();
        if (!Utils.runOnBackgroundThread(() -> {
            List<OnlineHistory.Event> read = OnlineHistory.events(application);
            Utils.runOnMainThread(() -> {
                all = read;
                readYet = true;
                show();
            });
        })) {
            all = OnlineHistory.events(application);
            readYet = true;
            show();
        }
    }

    /** The chips for the saved order and account, then the list. */
    private void show() {
        Context context = dialog.getContext();
        String account = Settings.ONLINE_HISTORY_ACCOUNT.savedValue();
        if (readYet && !account.isEmpty() && !hasAccount(all, account)) {
            // Its changes were cleared, so the page goes back to everyone.
            Settings.ONLINE_HISTORY_ACCOUNT.save("");
            account = "";
        }
        Order order = Order.of(Settings.ONLINE_HISTORY_ORDER.savedValue());
        orders.removeAllViews();
        for (Order one : Order.values()) {
            orders.addView(chip(one.label(context), one == order, v -> {
                Settings.ONLINE_HISTORY_ORDER.save(one.name());
                show();
                list.setSelection(0);
            }));
        }
        accounts.removeAllViews();
        List<OnlineHistory.Event> people = people(all);
        if (!people.isEmpty()) {
            accounts.addView(chip(L10n.t(context, "Everyone"), account.isEmpty(), v -> pick("")));
            for (OnlineHistory.Event person : people) {
                boolean picked = person.id.equals(account);
                // A second tap on the account shown goes back to everyone.
                accounts.addView(chip(HushgramPreferenceFragment.onlineName(person), picked, v -> pick(picked ? "" : person.id)));
            }
        }
        ((View) orders.getParent()).setVisibility(all.isEmpty() ? View.GONE : View.VISIBLE);
        ((View) accounts.getParent()).setVisibility(people.isEmpty() ? View.GONE : View.VISIBLE);
        list();
    }

    private void pick(String account) {
        Settings.ONLINE_HISTORY_ACCOUNT.save(account);
        show();
        list.setSelection(0);
    }

    /** Fills the list in the saved order, for the saved account, the search applied. */
    private void list() {
        rows.set(arranged(all, String.valueOf(search.getText()), Order.of(Settings.ONLINE_HISTORY_ORDER.savedValue()),
                Settings.ONLINE_HISTORY_ACCOUNT.savedValue()));
        empty.setText(all.isEmpty() ? HushgramPreferenceFragment.onlineHistorySummary(all, System.currentTimeMillis())
                : L10n.t(dialog.getContext(), "Nothing matches."));
        empty.setCompoundDrawablesRelative(null, all.isEmpty() ? nothingYet : nothingMatches, null, null);
    }

    /**
     * The changes the page lists: those of [account] alone unless it's empty, whose username holds
     * [query], in [order]. By username goes A to Z with the accounts Instagram never named last, and
     * each account's changes newest first.
     */
    static List<OnlineHistory.Event> arranged(List<OnlineHistory.Event> events, @Nullable String query, Order order,
            String account) {
        List<OnlineHistory.Event> kept = new ArrayList<>();
        for (OnlineHistory.Event event : matching(events, query)) {
            if (account.isEmpty() || account.equals(event.id)) kept.add(event);
        }
        // A stable sort, so changes at the same moment keep the order they were noted in.
        Collections.sort(kept, (a, b) -> {
            if (order == Order.OLDEST) return Long.compare(a.time, b.time);
            if (order == Order.USERNAME) {
                if (a.username.isEmpty() != b.username.isEmpty()) return a.username.isEmpty() ? 1 : -1;
                int byName = a.username.toLowerCase(Locale.ROOT).compareTo(b.username.toLowerCase(Locale.ROOT));
                if (byName != 0) return byName;
            }
            return Long.compare(b.time, a.time);
        });
        return kept;
    }

    /** One change for each account Instagram named, by username A to Z, for its chip. */
    static List<OnlineHistory.Event> people(List<OnlineHistory.Event> events) {
        Map<String, OnlineHistory.Event> byId = new LinkedHashMap<>();
        for (OnlineHistory.Event event : events) {
            if (!event.username.isEmpty() && !byId.containsKey(event.id)) byId.put(event.id, event);
        }
        List<OnlineHistory.Event> people = new ArrayList<>(byId.values());
        Collections.sort(people, (a, b) -> a.username.toLowerCase(Locale.ROOT).compareTo(b.username.toLowerCase(Locale.ROOT)));
        return people;
    }

    private static boolean hasAccount(List<OnlineHistory.Event> events, String account) {
        for (OnlineHistory.Event event : events) if (account.equals(event.id)) return true;
        return false;
    }

    /** The changes whose account's username holds [query], in their order. */
    static List<OnlineHistory.Event> matching(List<OnlineHistory.Event> events, @Nullable String query) {
        String wanted = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (wanted.startsWith("@")) wanted = wanted.substring(1);
        List<OnlineHistory.Event> kept = new ArrayList<>();
        for (OnlineHistory.Event event : events) {
            if (!wanted.isEmpty() && !event.username.toLowerCase(Locale.ROOT).contains(wanted)) continue;
            kept.add(event);
        }
        return kept;
    }

    /** The profile [event] belongs to, by its username, or null when Instagram never gave one. */
    @Nullable
    static Uri link(OnlineHistory.Event event) {
        return event.username.isEmpty() ? null
                : Uri.parse("https://www.instagram.com/" + Uri.encode(event.username) + "/");
    }

    /** The exact date and time of [event], beside how long ago it was. */
    static String when(Context context, OnlineHistory.Event event) {
        int flags = android.text.format.DateUtils.FORMAT_SHOW_DATE | android.text.format.DateUtils.FORMAT_SHOW_TIME
                | android.text.format.DateUtils.FORMAT_ABBREV_MONTH;
        return android.text.format.DateUtils.formatDateTime(context, event.time, flags);
    }

    private void go(Context context, @Nullable Uri link) {
        try {
            if (link == null) throw new ActivityNotFoundException();
            // This app's own package, so a copy installed next to Instagram opens itself.
            context.startActivity(new Intent(Intent.ACTION_VIEW, link).setPackage(context.getPackageName()));
            // The profile opens on the screen under this page, and the settings make way for it.
            Activity activity = SettingsScreenRow.activityOf(context);
            if (activity != null) SettingsEntry.closeForLink(activity);
            dialog.dismiss();
        } catch (ActivityNotFoundException | SecurityException failure) {
            Utils.showToastShort(L10n.t("Couldn't open that one."));
        }
    }

    /** A row of chips that scrolls sideways, as the story viewers' page has. */
    private static LinearLayout chipRow(Context context, LinearLayout root) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPaddingRelative(Dim.dp(18), 0, Dim.dp(10), 0);
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        scroll.setVisibility(View.GONE);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private TextView chip(String label, boolean picked, View.OnClickListener tap) {
        TextView chip = new TextView(dialog.getContext());
        chip.setText(label);
        chip.setSingleLine(true);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        chip.setGravity(Gravity.CENTER);
        chip.setTextColor(picked ? palette.onAccent : palette.title);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(Dim.dp(18));
        shape.setColor(picked ? palette.accent : palette.card);
        if (!picked) shape.setStroke(Dim.dp(1), palette.outline);
        chip.setBackground(new RippleDrawable(ColorStateList.valueOf(ScreenColors.half(palette.heading)), shape, null));
        chip.setPaddingRelative(Dim.dp(16), 0, Dim.dp(16), 0);
        chip.setSelected(picked);
        chip.setOnClickListener(tap);
        // 36 dp tall, and with the space above and below, a 48 dp place to tap.
        LinearLayout.LayoutParams space = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Dim.dp(36));
        space.setMarginEnd(Dim.dp(8));
        space.topMargin = Dim.dp(6);
        space.bottomMargin = Dim.dp(6);
        chip.setLayoutParams(space);
        return chip;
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

    /**
     * The list's rows: the account's picture when profile history keeps one (D#966), else a person in the accent
     * color when they came online, then who and when.
     */
    static final class Rows extends BaseAdapter {
        private final Context context;
        private final ScreenColors palette;
        private List<OnlineHistory.Event> shown = Collections.emptyList();
        /** The pictures shown on this page, by account, up to about 2 MB. */
        private final LruCache<String, Bitmap> pictures = new LruCache<String, Bitmap>(2 * 1024 * 1024) {
            @Override protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount();
            }
        };
        /** The accounts profile history keeps no picture for, so a row bound again doesn't look twice. */
        private final Set<String> noPicture = new HashSet<>();

        Rows(Context context, ScreenColors palette) {
            this.context = context;
            this.palette = palette;
        }

        void set(List<OnlineHistory.Event> events) {
            shown = events;
            notifyDataSetChanged();
        }

        OnlineHistory.Event get(int position) {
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
            OnlineHistory.Event event = shown.get(position);
            String what = HushgramPreferenceFragment.onlineChangeLabel(event, System.currentTimeMillis())
                    + "\n" + when(context, event);
            LinearLayout words = (LinearLayout) row.getChildAt(1);
            ((TextView) words.getChildAt(0)).setText(HushgramPreferenceFragment.onlineName(event));
            ((TextView) words.getChildAt(1)).setText(what);
            showPicture((ImageView) row.getChildAt(0), event);
            return row;
        }

        /**
         * Shows the picture profile history keeps for [event]'s account in [mark], at once when this page showed
         * it already, else the person while it's read off the main thread. A recycled row that has moved on to
         * another account by then keeps that one's.
         */
        private void showPicture(ImageView mark, OnlineHistory.Event event) {
            String id = event.id;
            mark.setTag(id);
            Bitmap cached = pictures.get(id);
            if (cached != null) {
                mark.setScaleType(ImageView.ScaleType.CENTER_CROP);
                mark.setPadding(0, 0, 0, 0);
                mark.setImageBitmap(cached);
                return;
            }
            mark.setScaleType(ImageView.ScaleType.FIT_CENTER);
            mark.setPadding(Dim.dp(12), Dim.dp(12), Dim.dp(12), Dim.dp(12));
            mark.setImageDrawable(SettingsIcons.icon(context, SettingsIcons.PERSON,
                    event.online ? palette.heading : palette.summary));
            if (id.isEmpty() || noPicture.contains(id)) return;
            Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            int size = Dim.dp(MARK_DP);
            Utils.runOnBackgroundThread(() -> {
                Bitmap bitmap = ProfileHistory.keptPicture(application, id, size);
                Utils.runOnMainThread(() -> {
                    if (bitmap == null) {
                        noPicture.add(id);
                        return;
                    }
                    pictures.put(id, bitmap);
                    if (!id.equals(mark.getTag())) return;
                    mark.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    mark.setPadding(0, 0, 0, 0);
                    mark.setImageBitmap(bitmap);
                });
            });
        }

        private LinearLayout make() {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Dim.dp(64));
            row.setPaddingRelative(Dim.dp(16), Dim.dp(8), Dim.dp(16), Dim.dp(8));
            row.setBackground(ripple(palette));

            ImageView mark = new ImageView(context);
            GradientDrawable well = new GradientDrawable();
            well.setColor(palette.card);
            well.setShape(GradientDrawable.OVAL);
            mark.setBackground(well);
            mark.setClipToOutline(true);
            mark.setScaleType(ImageView.ScaleType.FIT_CENTER);
            mark.setPadding(Dim.dp(12), Dim.dp(12), Dim.dp(12), Dim.dp(12));
            // The words beside it say what the row is.
            mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams markSpace = new LinearLayout.LayoutParams(Dim.dp(MARK_DP), Dim.dp(MARK_DP));
            markSpace.setMarginEnd(Dim.dp(12));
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

    /** How big a row's mark is, the size of the profile history's pictures. */
    static final int MARK_DP = 48;
}
