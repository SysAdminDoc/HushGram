/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import androidx.annotation.Nullable;

import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Helper for the "Don't save recent searches" and "Show all recent searches" patches.
 *
 * <p>When you open a result from search, Instagram does two things to remember it: it puts it at
 * the top of its recent searches cache, which the Recent list shows, and it tells its servers, which
 * keep Recent for your account. The patch asks {@link #keep} first in both, and a false skips the
 * method, so nothing new reaches Recent while the switch is on. Searches already there stay until
 * you clear them, and searching itself works as before.
 *
 * <p>With the switch off, HushGram paused, the settings not read yet or anything thrown, the answer
 * is true and Instagram saves the search as it always has.
 *
 * <p>Show all recent searches (#257) works on the other end: search's empty screen keeps the whole
 * list on the phone and trims it to the first few before drawing it, and {@link #shown} lifts that
 * trim. Nothing here changes what is saved, so Don't save recent searches still keeps the list from
 * growing.
 */
public final class RecentSearches {
    /** The step a failure is reported under. */
    static final String SAVE = "save a recent search";

    /** What's counted for each search kept out of Recent. */
    static final String SKIPPED = "kept out of Recent";

    /** The step a failure is reported under when the list is built. */
    static final String LIST = "list the recent searches";

    /** What's counted for each time the screen listed every recent search. */
    static final String LISTED = "listed every recent search";

    /** The step a failure is reported under when the Recent row of story circles is weighed. */
    static final String STORY_ROW = "hide the Recent row of story circles";

    /** What's counted for each time the screen left its Recent row of story circles out. */
    static final String STORY_ROW_HIDDEN = "Recent story rows hidden";

    /** The step a failure is reported under when a suggestion fetch is weighed. */
    static final String LOOK_UP = "hold suggestions while typing";

    /** What's counted for each suggestion fetch held until search is tapped. */
    static final String HELD = "suggestion fetches held while typing";

    /** The start every endpoint of search's own suggestions shares. */
    static final String SEARCH_ENDPOINTS = "fbsearch/";

    private RecentSearches() {
    }

    /** Injected first in the cache's add and the call that tells the servers. False skips the method. */
    public static boolean keep() {
        return keep(RecentSearches::switchedOn);
    }

    static boolean keep(BooleanSupplier on) {
        try {
            HookStatus.invoked(FamilyNames.RECENT_SEARCHES);
            if (!on.getAsBoolean()) return true;
            HookStatus.counted(FamilyNames.RECENT_SEARCHES, SKIPPED);
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.RECENT_SEARCHES, SAVE, failure);
            return true;
        }
    }

    /**
     * Injected first in search's fetcher of suggestions while you type (#1198), with the endpoint
     * its query names. Answers false while Search only when I tap search is on and that endpoint is
     * one of search's own ({@code fbsearch/...}), and the fetcher returns before asking Instagram
     * about the letters typed so far. Tapping search on the keyboard opens the results as before,
     * which this doesn't touch. Any other endpoint, the switch off, HushGram paused, the settings not
     * read yet or anything thrown answers true. Never throws.
     */
    public static boolean lookUp(@Nullable String endpoint) {
        return lookUp(endpoint, RecentSearches::submitOnlyOn);
    }

    static boolean lookUp(@Nullable String endpoint, BooleanSupplier on) {
        try {
            HookStatus.invoked(FamilyNames.RECENT_SEARCHES);
            if (endpoint == null || !endpoint.startsWith(SEARCH_ENDPOINTS) || !on.getAsBoolean()) return true;
            HookStatus.counted(FamilyNames.RECENT_SEARCHES, HELD);
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.RECENT_SEARCHES, LOOK_UP, failure);
            return true;
        }
    }

    /**
     * Injected where the search screen works out how many recent searches to list. Answers no limit
     * while Show all recent searches is on, or [cap] as Instagram worked it out. Instagram keeps the
     * whole list on the phone and only trims it to the first few for this screen, so nothing is
     * fetched and nothing is faked. Never throws.
     */
    public static int shown(int cap) {
        return shown(cap, RecentSearches::showAllOn);
    }

    static int shown(int cap, BooleanSupplier on) {
        try {
            HookStatus.invoked(FamilyNames.ALL_RECENT_SEARCHES);
            if (!on.getAsBoolean()) return cap;
            HookStatus.counted(FamilyNames.ALL_RECENT_SEARCHES, LISTED);
            return Integer.MAX_VALUE;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ALL_RECENT_SEARCHES, LIST, failure);
            return cap;
        }
    }

    /**
     * Injected in front of the empty search screen's test for an empty Recent group (#1014), with
     * Instagram's flag for drawing the group as a row of story circles. Answers true while Hide Recent
     * stories in Search is on and the group is drawn that way, and the screen then skips the whole
     * group as if it were empty: its header, the circles and Show more, so no gap is left. A group
     * drawn as a list of searches stays. Never throws.
     */
    public static boolean hidesStoryRow(int circles) {
        return hidesStoryRow(circles, RecentSearches::storyRowOn);
    }

    static boolean hidesStoryRow(int circles, BooleanSupplier on) {
        try {
            HookStatus.invoked(FamilyNames.ALL_RECENT_SEARCHES);
            if (circles == 0 || !on.getAsBoolean()) return false;
            Logger.printDebug(() -> "Hide Recent stories in Search: leaves the Recent row of story circles out");
            HookStatus.counted(FamilyNames.ALL_RECENT_SEARCHES, STORY_ROW_HIDDEN);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.ALL_RECENT_SEARCHES, STORY_ROW, failure);
            return false;
        }
    }

    private static boolean storyRowOn() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.HIDE_SEARCH_RECENT_STORIES.get();
    }

    private static boolean showAllOn() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.SHOW_ALL_RECENT_SEARCHES.get();
    }

    private static boolean switchedOn() {
        return Utils.settingsReady() && Settings.DONT_SAVE_RECENT_SEARCHES.get();
    }

    private static boolean submitOnlyOn() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.SEARCH_ON_SUBMIT.get();
    }
}
