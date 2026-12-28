/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Hide badges on tabs: the dot or count Instagram puts on a tab of the tab bar stays off each tab
 * picked under Tab bar. Nothing is picked to start.
 *
 * <p>Instagram 460 badges its tabs two ways, and the patch asks {@link #hidden} at both. The tab
 * button's own update puts the unread count on Messages and a dot on the other tabs it badges; asked
 * at its start, a picked tab skips the update, so its badge stays hidden as the button was built.
 * Home, Profile and Activity are toasting badges with a badge of their own; asked as one is told to
 * show its badge, a picked tab is told to hide it instead. Both hand over the tab button's own tab, an
 * enum whose names (FEED, SEARCH, CLIPS, DIRECT, NEWS, PROFILE) are what the picks save. The screens
 * behind the tabs, the inbox's own unread marks and notifications stay as they are.
 */
public final class TabBadges {
    /** The tabs the list offers, in the bar's usual order, by the names Instagram's tab enum gives them. */
    public static final List<String> CHOICES = Collections.unmodifiableList(
            Arrays.asList("FEED", "SEARCH", "CLIPS", "DIRECT", "NEWS", "PROFILE"));

    /** What the report counts each time a badge is kept off. */
    static final String COUNT_HIDDEN = "tab badge kept off";

    private TabBadges() {
    }

    /**
     * 1 when the badge on Instagram's [tab] stays off: it's picked, and HushGram isn't paused.
     * 0 otherwise, so Instagram badges it as before. Never throws.
     */
    public static int hidden(Object tab) {
        try {
            if (!(tab instanceof Enum) || !Utils.settingsReady() || HushgramPause.isPaused()) return 0;
            String saved = Settings.HIDDEN_TAB_BADGES.get();
            if (saved.isEmpty() || !parse(saved).contains(((Enum<?>) tab).name())) return 0;
            HookStatus.counted(FamilyNames.REELS_TAB, COUNT_HIDDEN);
            return 1;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REELS_TAB, "tab badges", failure);
            return 0;
        }
    }

    /** The tabs [saved] picks, known names only, each once, in the order of {@link #CHOICES}. */
    public static List<String> parse(@Nullable String saved) {
        if (saved == null || saved.trim().isEmpty()) return Collections.emptyList();
        Set<String> named = new HashSet<>();
        for (String part : saved.split(",")) named.add(part.trim());
        List<String> picked = new ArrayList<>();
        for (String tab : CHOICES) {
            if (named.contains(tab)) picked.add(tab);
        }
        return picked;
    }

    /** [tabs] as the saved choice: known names, each once, in the order of {@link #CHOICES}. */
    public static String join(Collection<String> tabs) {
        return String.join(",", parse(String.join(",", tabs)));
    }
}
