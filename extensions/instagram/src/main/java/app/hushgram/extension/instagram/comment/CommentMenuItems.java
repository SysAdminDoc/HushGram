/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import android.content.Context;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Items in the comment menu (#1114): the rows of the menu you get holding a comment that can be left
 * out. Instagram's Share, Report and Block are told apart by their icons, which keep their names in
 * every build, and HushGram's own Copy text and Select text by their actions. Every item shows to
 * start. Runs last on the menu's rows, after each family added its own. Never throws.
 */
public final class CommentMenuItems {
    private CommentMenuItems() {}

    /** Each item the comment menu can leave out, in the order the list offers them. */
    public static final List<String> OFFERED = Collections.unmodifiableList(Arrays.asList(
            "SHARE", "REPORT", "BLOCK", "COPY_TEXT", "SELECT_TEXT"));

    static final String COUNT_LEFT_OUT = "comment menu row left out";

    /** The icon each of Instagram's rows draws, by item. Share sends the comment in a chat. */
    static String icon(String item) {
        switch (item) {
            case "SHARE":
                return "instagram_direct_outline_24";
            case "REPORT":
                return "instagram_report_outline_24";
            case "BLOCK":
                return "instagram_circle_block_outline_24";
            default:
                return null;
        }
    }

    interface NativeRows {
        /** The drawable id of a row's icon, or 0 when the build can't tell. */
        int icon(Object row);

        /** The drawable named [name] in Instagram, or 0. */
        int drawable(Context context, String name);

        /** Whether [row] is HushGram's Copy text row. */
        boolean copyText(Object row);

        /** Whether [row] is HushGram's Select text row. */
        boolean selectText(Object row);
    }

    private static final NativeRows NATIVE = new NativeRows() {
        public int icon(Object row) { return CommentActions.icon(row); }
        public int drawable(Context context, String name) {
            return context.getResources().getIdentifier(name, "drawable", Utils.resourcePackage(context));
        }
        public boolean copyText(Object row) { return CommentMenuNative.callback(row) instanceof CommentCopy.CopyAction; }
        public boolean selectText(Object row) { return SelectText.isSelect(CommentAuthorNative.callback(row)); }
    };

    public static List<?> rows(List<?> rows, Context context) {
        return rows(rows, context, hidden(), NATIVE);
    }

    static List<?> rows(List<?> rows, Context context, Set<String> hidden, NativeRows nativeRows) {
        try {
            if (rows == null || context == null || hidden.isEmpty()) return rows;
            List<Integer> icons = new ArrayList<>();
            for (String item : hidden) {
                String name = icon(item);
                int id = name == null ? 0 : nativeRows.drawable(context, name);
                if (id != 0) icons.add(id);
            }
            List<Object> kept = new ArrayList<>(rows.size());
            for (Object row : rows) {
                if (leftOut(row, hidden, icons, nativeRows)) {
                    HookStatus.counted(FamilyNames.COMMENT_COPY, COUNT_LEFT_OUT);
                } else {
                    kept.add(row);
                }
            }
            return kept.size() == rows.size() ? rows : kept;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_COPY, "comment menu items", failure);
            return rows;
        }
    }

    private static boolean leftOut(Object row, Set<String> hidden, List<Integer> icons, NativeRows nativeRows) {
        if (hidden.contains("COPY_TEXT") && nativeRows.copyText(row)) return true;
        if (hidden.contains("SELECT_TEXT") && nativeRows.selectText(row)) return true;
        if (icons.isEmpty()) return false;
        int icon = nativeRows.icon(row);
        return icon != 0 && icons.contains(icon);
    }

    /** The items the setting names now, or none while HushGram is paused or the settings aren't read. */
    static Set<String> hidden() {
        if (!Utils.settingsReady() || HushgramPause.isPaused()) return Collections.emptySet();
        return parse(Settings.HIDDEN_COMMENT_MENU_ITEMS.get());
    }

    /** The offered names in [saved], without blanks, repeats or anything this doesn't offer. */
    public static Set<String> parse(@Nullable String saved) {
        Set<String> names = new LinkedHashSet<>();
        if (saved == null) return names;
        for (String part : saved.split(",")) {
            String name = part.trim();
            if (OFFERED.contains(name)) names.add(name);
        }
        return names;
    }

    /** [hidden] as the saved value, in the order the items are offered. */
    public static String join(Set<String> hidden) {
        List<String> names = new ArrayList<>();
        for (String name : OFFERED) {
            if (hidden.contains(name)) names.add(name);
        }
        return String.join(",", names);
    }
}
