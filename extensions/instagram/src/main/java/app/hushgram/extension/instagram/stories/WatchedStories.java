/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Hide stories you've watched, a switch of Hide suggested stories (#940): leaves accounts whose
 * stories are all watched out of the row of stories at the top of Home, and out of the story viewer
 * that row opens, so stepping through it plays only what's left. Instagram keeps them, gray ringed.
 *
 * <p>Each list the tray's adapter or the viewer's reload is handed comes through {@link #hide}.
 * A reel goes only when the reel's own seen check (the one Stories priority reads) says every story
 * in it is watched. Your own story, add to story, rewinds, lives and anything that can't be read
 * stay, and so does an account with any story not watched yet. Nothing is sent, and nothing is
 * marked seen: this only reads. With View stories anonymously on, Instagram's local seen mark is
 * written only while Gray out stories you've watched is on, so without it nothing reads as watched.
 */
public final class WatchedStories {
    /** The diagnostic counter route, and what it counts as taken out. */
    static final String ROUTE = "Stories you've watched";
    static final String WATCHED = "account watched";

    private static final String HOOK = "watched stories";

    /** What {@link StoryTrayOrder} calls a reel that stays where it is: special, an ad, a live or unreadable. */
    static final int PINNED = StoryTrayOrder.PINNED;
    /** Your own story. */
    static final int OWN = StoryTrayOrder.OWN;

    /** Reads what decides a reel; the patch-filled stubs outside tests. */
    interface Reader {
        /** The account the [holder] (the tray's controller or the story viewer) shows stories for, or null. */
        Object session(Object holder);

        /** 0 for a reel with a story not watched yet, 1 for one all watched, {@link #PINNED} or {@link #OWN} otherwise. */
        int seen(Object session, Object reel);
    }

    private static final Reader STUBS = new Reader() {
        @Override
        public Object session(Object holder) {
            return WatchedStories.session(holder);
        }

        @Override
        public int seen(Object session, Object reel) {
            return WatchedStories.seen(session, reel);
        }
    };

    private WatchedStories() {
    }

    /**
     * Put by the patch on each list of reels Home's stories tray or the story viewer opened from it
     * is handed, [holder] being the tray's controller or the viewer, then hands what's left to
     * {@link TrayAccounts} for the muted and business or creator switches. Returns [reels] itself
     * unless an account is left out. Never throws.
     */
    public static List<Object> hide(Object holder, List<Object> reels) {
        return TrayAccounts.hide(holder, hideWith(holder, reels, WatchedStories::on, STUBS));
    }

    static List<Object> hideWith(Object holder, List<Object> reels, BooleanSupplier on, Reader reader) {
        if (reels == null || reels.isEmpty()) return reels;
        try {
            if (!on.getAsBoolean()) return reels;
            HookStatus.invoked(FamilyNames.STORIES_TRAY);
            FeedFilterCounters.sawList(ROUTE, reels.size());
            Object session = reader.session(holder);
            if (session == null) return reels;
            List<Object> kept = null;
            int dropped = 0;
            for (int index = 0; index < reels.size(); index++) {
                Object reel = reels.get(index);
                if (reel != null && reader.seen(session, reel) == 1) {
                    if (kept == null) kept = new ArrayList<>(reels.subList(0, index));
                    dropped++;
                } else if (kept != null) {
                    kept.add(reel);
                }
            }
            if (kept == null) return reels;
            FeedFilterCounters.removed(ROUTE, dropped, WATCHED);
            int gone = dropped;
            Logger.printDebug(() -> "Watched stories: left out " + gone + " accounts you've watched");
            return kept;
        } catch (Throwable failure) {
            try {
                HookStatus.threw(FamilyNames.STORIES_TRAY, HOOK, failure);
            } catch (Throwable ignored) {
                // Nowhere left to tell; the tray keeps every reel.
            }
            return reels;
        }
    }

    /** Whether the switch is on, read only once the settings are; off while paused. */
    static boolean on() {
        return Utils.settingsReady() && Settings.HIDE_WATCHED_STORIES.get();
    }

    /** The account [holder] shows stories for. The patch writes the body. Null as built. */
    static Object session(Object holder) {
        return null;
    }

    /** What decides [reel] for [session], as {@link Reader#seen} says. The patch writes the body. */
    static int seen(Object session, Object reel) {
        return PINNED;
    }
}
