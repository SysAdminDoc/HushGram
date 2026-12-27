/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.DiagnosticRedactor;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.diagnostics.OtherBundles;
import app.hushgram.extension.shared.ui.Dim;

/**
 * Patch health: each patch of this source and whether it took hold in this Instagram, so a bug report
 * can say which ones didn't. A patch in this build is attached until one of its hooks reports something
 * it looked for and didn't find (Hook status), and part missing when a piece of it went in without its
 * anchor when you patched. A patch left out is not in this build. Missing ones come first. Copy puts
 * the list on the clipboard as plain text, in English like the diagnostic report.
 */
public final class PatchHealthPage {
    /** How a patch stands, in the order the page lists them. */
    enum State { MISSING, PART_MISSING, ATTACHED, NOT_IN_BUILD }

    /** One patch's row: its name, how it stands and what it's missing. */
    static final class Entry {
        final String name;
        final State state;
        final List<String> details;

        Entry(String name, State state, List<String> details) {
            this.name = name;
            this.state = state;
            this.details = details;
        }
    }

    /** The color a part missing is marked with, between the attached one's and the missing one's. */
    private static final int AMBER = 0xFFF9A825;

    final Dialog dialog;
    final ListView list;
    final TextView copy;
    /** The top line naming other patch bundles in the app, shown once they're found. */
    final TextView others;
    final List<Entry> entries;
    private final ScreenColors palette = ScreenColors.current();

    private PatchHealthPage(Context context, List<Entry> entries) {
        this.entries = entries;
        dialog = new Dialog(context, palette.theme());
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(palette.background);

        LinearLayout bar = new LinearLayout(context);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPaddingRelative(Dim.dp(4), Dim.dp(4), Dim.dp(4), Dim.dp(4));
        bar.addView(DownloadLogPage.iconButton(context, palette, SettingsIcons.BACK, L10n.t(context, "Back"),
                v -> dialog.dismiss()), new LinearLayout.LayoutParams(Dim.dp(48), Dim.dp(48)));
        TextView title = new TextView(context);
        title.setText(L10n.t(context, "Patch health"));
        title.setTextColor(palette.title);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setPaddingRelative(Dim.dp(8), 0, 0, 0);
        title.setAccessibilityHeading(true);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        copy = new TextView(context);
        copy.setText(L10n.t(context, "Copy"));
        copy.setTextColor(palette.heading);
        copy.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        copy.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        copy.setGravity(Gravity.CENTER);
        copy.setMinWidth(Dim.dp(48));
        copy.setPaddingRelative(Dim.dp(16), 0, Dim.dp(16), 0);
        copy.setBackground(DownloadLogPage.ripple(palette));
        copy.setOnClickListener(v -> copy());
        bar.addView(copy, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Dim.dp(48)));
        root.addView(bar);

        // Another bundle's hooks can break what a patch here does, so the page says first that one's there.
        others = new TextView(context);
        others.setTextColor(palette.title);
        others.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        others.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        others.setPaddingRelative(Dim.dp(18), 0, Dim.dp(18), Dim.dp(8));
        others.setVisibility(View.GONE);
        root.addView(others);

        TextView hint = new TextView(context);
        hint.setText(summary(context));
        hint.setTextColor(palette.summary);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        hint.setPaddingRelative(Dim.dp(18), 0, Dim.dp(18), Dim.dp(8));
        root.addView(hint);

        list = new ListView(context);
        list.setDivider(null);
        list.setCacheColorHint(Color.TRANSPARENT);
        list.setClipToPadding(false);
        list.setAdapter(new Rows(context, palette, entries));
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        SettingsDialog.keepOffTheBars(root);
        FocusRest.on(root);
        dialog.setContentView(root);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(palette.background));
            palette.paintBars(window);
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.setNavigationBarContrastEnforced(false);
        }
    }

    /** The row's and the page's summary. */
    static String summary(Context context) {
        return L10n.t(context, "Which patches took hold in this Instagram and which ones are missing. "
                + "Copy the list for a bug report.");
    }

    /** Opens the page over the settings, as things stand now. */
    static PatchHealthPage open(Context context) {
        PatchHealthPage page = new PatchHealthPage(context, entries(PatchFamily.inThisBuild()));
        page.dialog.show();
        page.readOthers();
        return page;
    }

    /**
     * Names the other patch bundles on the top line, from the diagnostic report's scan of the app's
     * code, read off the main thread the first time.
     */
    private void readOthers() {
        Utils.runOnBackgroundThread(() -> {
            String found = OtherBundles.found();
            if (found == null || found.isEmpty()) return;
            Utils.runOnMainThread(() -> {
                others.setText(L10n.f(others.getContext(), "Other patch bundles in this app: %1$s", L10n.isolate(found)));
                others.setVisibility(View.VISIBLE);
            });
        });
    }

    /** Puts the list on the clipboard with the report's other_bundles line, and says so. */
    void copy() {
        Context context = dialog.getContext();
        // The line reads the app's code the first time, so not on the main thread.
        if (!Utils.runOnBackgroundThread(() -> {
            String text = copyText(entries, OtherBundles.line());
            Utils.runOnMainThread(() -> copied(context, text));
        })) {
            copied(context, copyText(entries, null));
        }
    }

    private static void copied(Context context, String text) {
        Utils.setClipboard(context, L10n.t(context, "Patch health"), text);
        Utils.showToastShort(L10n.t("Copied"));
    }

    /**
     * Every patch with how it stands: the missing ones, then those with a part missing, the attached
     * ones and the ones left out, each group in the order Morphe Manager lists them. A family Hook
     * status heard from that names no patch here is listed as missing when it missed something.
     */
    static List<Entry> entries(Set<PatchFamily> inBuild) {
        List<Entry> missing = new ArrayList<>();
        List<Entry> part = new ArrayList<>();
        List<Entry> attached = new ArrayList<>();
        List<Entry> absent = new ArrayList<>();
        Set<String> named = new HashSet<>();
        for (PatchFamily family : PatchFamily.values()) {
            named.add(family.patchName);
            if (!inBuild.contains(family)) {
                absent.add(new Entry(family.patchName, State.NOT_IN_BUILD, Collections.emptyList()));
                continue;
            }
            List<String> details = new ArrayList<>(HookStatus.missing(family.patchName));
            boolean hookMissed = !details.isEmpty();
            details.addAll(PatchFamily.missingParts(family));
            State state = hookMissed ? State.MISSING : details.isEmpty() ? State.ATTACHED : State.PART_MISSING;
            (state == State.MISSING ? missing : state == State.PART_MISSING ? part : attached)
                    .add(new Entry(family.patchName, state, details));
        }
        for (RegisteredFamily family : RegisteredFamily.all()) {
            named.add(family.patchName);
            if (!family.inBuild()) {
                absent.add(new Entry(family.patchName, State.NOT_IN_BUILD, Collections.emptyList()));
                continue;
            }
            List<String> details = HookStatus.missing(family.patchName);
            State state = details.isEmpty() ? State.ATTACHED : State.MISSING;
            (state == State.MISSING ? missing : attached).add(new Entry(family.patchName, state, details));
        }
        for (String family : HookStatus.families()) {
            if (named.contains(family)) continue;
            List<String> details = HookStatus.missing(family);
            if (!details.isEmpty()) missing.add(new Entry(family, State.MISSING, details));
        }
        List<Entry> all = new ArrayList<>(missing);
        all.addAll(part);
        all.addAll(attached);
        all.addAll(absent);
        return all;
    }

    /**
     * The list as plain text for a bug report: which app and patches, the other patch bundles as
     * [others] names them when it was read, then a line per patch with what it's missing under it,
     * redacted as the diagnostic report is.
     */
    static String copyText(List<Entry> entries, @Nullable String others) {
        int[] counts = new int[State.values().length];
        for (Entry entry : entries) counts[entry.state.ordinal()]++;
        StringBuilder text = new StringBuilder("HushGram patch health\n");
        Context context = Utils.getContext();
        if (context != null) {
            text.append("app: ").append(context.getPackageName()).append(' ').append(Utils.getAppVersionName())
                    .append(" (").append(Utils.getAppVersionCode()).append(")\n");
        }
        text.append("morphe: ").append(Utils.getPatchesReleaseVersion()).append('\n');
        if (others != null) text.append("other_bundles: ").append(DiagnosticRedactor.redact(others)).append('\n');
        text.append(counts[State.MISSING.ordinal()]).append(" missing, ")
                .append(counts[State.PART_MISSING.ordinal()]).append(" part missing, ")
                .append(counts[State.ATTACHED.ordinal()]).append(" attached, ")
                .append(counts[State.NOT_IN_BUILD.ordinal()]).append(" not in this build\n");
        for (Entry entry : entries) {
            text.append(DiagnosticRedactor.redact(entry.name)).append(": ").append(english(entry.state)).append('\n');
            for (String detail : entry.details) text.append("  ").append(DiagnosticRedactor.redact(detail)).append('\n');
        }
        return text.toString();
    }

    private static String english(State state) {
        switch (state) {
            case MISSING: return "missing";
            case PART_MISSING: return "part missing";
            case ATTACHED: return "attached";
            default: return "not in this build";
        }
    }

    static String label(Context context, State state) {
        switch (state) {
            case MISSING: return L10n.t(context, "Missing");
            case PART_MISSING: return L10n.t(context, "Part missing");
            case ATTACHED: return L10n.t(context, "Attached");
            default: return L10n.t(context, "Not in this build");
        }
    }

    /** The list's rows: a dot in the state's color, then the patch and how it stands. */
    static final class Rows extends BaseAdapter {
        private final Context context;
        private final ScreenColors palette;
        private final List<Entry> shown;

        Rows(Context context, ScreenColors palette, List<Entry> shown) {
            this.context = context;
            this.palette = palette;
            this.shown = shown;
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

        @Override public boolean isEnabled(int position) {
            return false;
        }

        @Override public View getView(int position, View reused, ViewGroup parent) {
            LinearLayout row = reused instanceof LinearLayout ? (LinearLayout) reused : make();
            Entry entry = shown.get(position);
            DownloadLogPage.Ring dot = (DownloadLogPage.Ring) ((ImageView) row.getChildAt(0)).getDrawable();
            LinearLayout words = (LinearLayout) row.getChildAt(1);
            TextView name = (TextView) words.getChildAt(0);
            TextView state = (TextView) words.getChildAt(1);
            name.setText(L10n.isolate(entry.name));
            String label = label(context, entry.state);
            state.setText(entry.details.isEmpty() ? label : label + "\n" + TextUtils.join("\n", entry.details));
            dot.show(entry.state == State.MISSING ? palette.error : entry.state == State.PART_MISSING ? AMBER
                    : entry.state == State.ATTACHED ? palette.accent : palette.hint, 2f);
            row.setContentDescription(entry.name + ". " + label);
            return row;
        }

        private LinearLayout make() {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Dim.dp(56));
            row.setPaddingRelative(Dim.dp(16), Dim.dp(8), Dim.dp(16), Dim.dp(8));

            ImageView mark = new ImageView(context);
            mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            mark.setImageDrawable(new DownloadLogPage.Ring(Dim.dp(3)));
            LinearLayout.LayoutParams markSpace = new LinearLayout.LayoutParams(Dim.dp(24), Dim.dp(24));
            markSpace.setMarginEnd(Dim.dp(16));
            row.addView(mark, markSpace);

            LinearLayout words = new LinearLayout(context);
            words.setOrientation(LinearLayout.VERTICAL);
            TextView name = new TextView(context);
            name.setTextColor(palette.title);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            words.addView(name);
            TextView state = new TextView(context);
            state.setTextColor(palette.summary);
            state.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            state.setMaxLines(4);
            state.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(state);
            row.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            return row;
        }
    }
}
