/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.content.Context;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToIntFunction;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Items when you hold a grid post (#603): Like, Share and Report can leave the menu under a post you
 * hold up from a grid. The patch asks {@link #leftOut} with each item's icon as
 * Instagram makes it, which keeps its name in every build, and a yes makes the item a null, which
 * {@link #rows} drops before the menu shows. Every item shows to start. Never throws.
 */
public final class PeekItems {
    private PeekItems() {}

    /** Each item the menu can leave out, in the order the list offers them. */
    public static final List<String> OFFERED = Collections.unmodifiableList(Arrays.asList("LIKE", "SHARE", "REPORT"));

    static final String COUNT_LEFT_OUT = "hold menu item left out";

    /** The icons each item draws. Like shows the outline heart, or the crossed one on a post you like. */
    static List<String> icons(String item) {
        switch (item) {
            case "LIKE":
                return Arrays.asList("instagram_heart_outline_24", "instagram_heart_off_outline_24");
            case "SHARE":
                return Collections.singletonList("instagram_direct_prism_outline_24");
            case "REPORT":
                return Collections.singletonList("instagram_report_outline_24");
            default:
                return Collections.emptyList();
        }
    }

    /** Looks a drawable up by name in Instagram. Replaced by tests. */
    static ToIntFunction<String> drawables = PeekItems::drawable;

    private static int drawable(String name) {
        Context context = Utils.getContext();
        if (context == null) return 0;
        return context.getResources().getIdentifier(name, "drawable", Utils.resourcePackage(context));
    }

    /**
     * Injected first thing where the held post's menu makes an item, with the item's icon. Non-zero
     * leaves the item out. Never throws.
     */
    public static int leftOut(int icon) {
        try {
            if (icon == 0) return 0;
            for (String item : hidden()) {
                for (String name : icons(item)) {
                    if (drawables.applyAsInt(name) == icon) {
                        HookStatus.counted(FamilyNames.ASK_BEFORE_LIKE, COUNT_LEFT_OUT);
                        return 1;
                    }
                }
            }
            return 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ASK_BEFORE_LIKE, "hold menu items", failure);
            return 0;
        }
    }

    /** Injected right before the held post's menu gets its rows: drops the items {@link #leftOut} made null. Never throws. */
    public static void rows(@Nullable List<?> rows) {
        try {
            if (rows != null) rows.removeIf(Objects::isNull);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ASK_BEFORE_LIKE, "hold menu rows", failure);
        }
    }

    /** The items the setting names now, or none while HushGram is paused or the settings aren't read. */
    static Set<String> hidden() {
        if (!Utils.settingsReady() || HushgramPause.isPaused()) return Collections.emptySet();
        return parse(Settings.HIDDEN_PEEK_ITEMS.get());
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
