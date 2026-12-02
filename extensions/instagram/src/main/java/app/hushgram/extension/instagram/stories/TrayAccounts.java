/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Two switches of Hide suggested stories that leave accounts out of the row of stories at the top
 * of Home, and out of the story viewer that row opens: Hide stories you've muted (#977), and Hide
 * stories from business and creator accounts (#940).
 *
 * <p>Instagram keeps a muted account's stories in the row, gray ringed, and the row's own order
 * can put them up front. With the first switch on, a reel goes when the reel's own muted flag,
 * which Instagram fills from the tray's "muted" field, says so. With the second, a reel goes when
 * its owner is a business or creator account: the owner's is_professional_account, else its
 * account_type (2 a business, 3 a creator). Both read only the reels the row was handed, after
 * {@link WatchedStories} took what it takes, so nothing is sent and nothing is marked seen.
 *
 * <p>Only ordinary story reels are weighed, the ones {@link WatchedStories#seen} reads as 0 or 1.
 * Your own story, add to story, rewinds, lives and anything that can't be read stay, and so does
 * an account whose type Instagram didn't send.
 */
public final class TrayAccounts {
    /** The diagnostic counter routes, and what each counts as taken out. */
    static final String MUTED_ROUTE = "Stories you've muted";
    static final String PAGES_ROUTE = "Stories from business and creator accounts";
    static final String MUTED = "account muted";
    static final String PAGE = "business or creator account";

    /** What {@link #professionalOf} answers: the owner said nothing, a personal account, or a business or creator. */
    static final int UNSAID = 0;
    static final int PERSONAL = 1;
    static final int PROFESSIONAL = 2;

    private static final String HOOK = "tray accounts";

    /** Reads what decides a reel; the patch-filled stubs outside tests. */
    interface Reader {
        /** The account the [holder] (the tray's controller or the story viewer) shows stories for, or null. */
        Object session(Object holder);

        /** What {@link WatchedStories#seen} answers for [reel]. */
        int seen(Object session, Object reel);

        /** Whether [reel] is of an account you've muted. */
        boolean muted(Object reel);

        /** {@link #PROFESSIONAL}, {@link #PERSONAL} or {@link #UNSAID} for [reel]'s owner. */
        int professional(Object reel);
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

        @Override
        public boolean muted(Object reel) {
            return TrayAccounts.muted(reel) != 0;
        }

        @Override
        public int professional(Object reel) {
            return professionalOf(reel);
        }
    };

    private TrayAccounts() {
    }

    /**
     * Called by {@link WatchedStories#hide} on each list of reels Home's stories tray or the story
     * viewer opened from it is handed, after its own pass. Returns [reels] itself unless an account
     * is left out. Never throws.
     */
    static List<Object> hide(Object holder, List<Object> reels) {
        return hideWith(holder, reels, TrayAccounts::mutedOn, TrayAccounts::pagesOn, STUBS);
    }

    static List<Object> hideWith(Object holder, List<Object> reels, BooleanSupplier mutedOn, BooleanSupplier pagesOn,
            Reader reader) {
        if (reels == null || reels.isEmpty()) return reels;
        try {
            boolean muted = mutedOn.getAsBoolean();
            boolean pages = pagesOn.getAsBoolean();
            if (!muted && !pages) return reels;
            HookStatus.invoked(FamilyNames.STORIES_TRAY);
            if (muted) FeedFilterCounters.sawList(MUTED_ROUTE, reels.size());
            if (pages) FeedFilterCounters.sawList(PAGES_ROUTE, reels.size());
            Object session = reader.session(holder);
            if (session == null) return reels;
            List<Object> kept = null;
            int mutedGone = 0;
            int pagesGone = 0;
            for (int index = 0; index < reels.size(); index++) {
                Object reel = reels.get(index);
                String why = reel == null ? null : why(session, reel, muted, pages, reader);
                if (why != null) {
                    if (kept == null) kept = new ArrayList<>(reels.subList(0, index));
                    if (MUTED.equals(why)) mutedGone++;
                    else pagesGone++;
                } else if (kept != null) {
                    kept.add(reel);
                }
            }
            if (kept == null) return reels;
            if (mutedGone > 0) FeedFilterCounters.removed(MUTED_ROUTE, mutedGone, MUTED);
            if (pagesGone > 0) FeedFilterCounters.removed(PAGES_ROUTE, pagesGone, PAGE);
            int gone = mutedGone;
            int paged = pagesGone;
            Logger.printDebug(() -> "Tray accounts: left out " + gone + " muted and " + paged + " business or creator accounts");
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

    /** Why [reel] goes, {@link #MUTED} or {@link #PAGE}, or null when it stays. */
    private static String why(Object session, Object reel, boolean muted, boolean pages, Reader reader) {
        int state = reader.seen(session, reel);
        if (state != 0 && state != 1) return null;
        if (muted && reader.muted(reel)) return MUTED;
        if (pages && reader.professional(reel) == PROFESSIONAL) return PAGE;
        return null;
    }

    /** Whether a test says the patch filled the muted reader, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean mutedReaderForTests;

    /** Whether a test says the patch filled the account type reader, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean pagesReaderForTests;

    /** Whether this build's patch filled {@link #muted}; on a build where the muted flag moved it didn't. */
    static boolean mutedReader() {
        Boolean forced = mutedReaderForTests;
        return forced != null ? forced : SettingsStatus.trayMuted();
    }

    /** Whether this build's patch filled {@link #owner}, {@link #professional} and {@link #accountType}. */
    static boolean pagesReader() {
        Boolean forced = pagesReaderForTests;
        return forced != null ? forced : SettingsStatus.trayPages();
    }

    /**
     * Whether Hide stories you've muted is on, read only once the settings are; off while paused, and
     * off on a build whose patch couldn't fill the muted reader.
     */
    static boolean mutedOn() {
        return Utils.settingsReady() && Settings.HIDE_MUTED_STORIES.get() && mutedReader();
    }

    /**
     * Whether Hide stories from business and creator accounts is on, read only once the settings are;
     * off while paused, and off on a build whose patch couldn't fill the account type reader.
     */
    static boolean pagesOn() {
        return Utils.settingsReady() && Settings.HIDE_PAGE_STORIES.get() && pagesReader();
    }

    /**
     * [reel]'s owner: {@link #PROFESSIONAL} when its is_professional_account says so, else when its
     * account_type is 2 (a business) or 3 (a creator), {@link #PERSONAL} when either says personal,
     * and {@link #UNSAID} when neither says or there's no owner.
     */
    static int professionalOf(Object reel) {
        Object user = owner(reel);
        if (user == null) return UNSAID;
        int said = professional(user);
        if (said == PERSONAL || said == PROFESSIONAL) return said;
        int type = accountType(user);
        return type == 2 || type == 3 ? PROFESSIONAL : type == 1 ? PERSONAL : UNSAID;
    }

    /** 1 when [reel] is of an account you've muted, read from the reel's own flag. The patch writes the body. 0 as built. */
    static int muted(Object reel) {
        return 0;
    }

    /** The account whose reel [reel] is, a User, or null. The patch writes the body. Null as built. */
    static Object owner(Object reel) {
        return null;
    }

    /**
     * 2 when [user]'s is_professional_account says it's a business or creator account, 1 when it
     * says not, 0 when it doesn't say. The patch writes the body. 0 as built.
     */
    static int professional(Object user) {
        return 0;
    }

    /** [user]'s account_type, 1 personal, 2 business, 3 creator, 0 when it doesn't say. The patch writes the body. 0 as built. */
    static int accountType(Object user) {
        return 0;
    }
}
