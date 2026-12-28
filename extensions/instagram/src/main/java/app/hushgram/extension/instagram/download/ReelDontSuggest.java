/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.os.SystemClock;
import androidx.annotation.Nullable;
import java.util.List;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Don't suggest posts from this account in the reel menu (#1077). A reel's three-dot menu has no
 * such row of Instagram's own, but Instagram still asks about the account in the sheet that follows Not
 * interested, whose "dislike_author" answer sends Instagram's own request for it. With the switch
 * on, the menu gets a row of ours right before Not interested. A tap on it runs Not interested as
 * its own row does, and when that sheet comes up within a few seconds it is answered with the
 * author option for the user instead of being shown, through the sheet's own pick handler. A sheet
 * without that option shows as Instagram has it.
 *
 * <p>The patch calls {@link #row} as the menu adds Not interested, {@link #asked} first thing when
 * a row is tapped, which turns our row into Not interested, and {@link #pick} right before the
 * sheet would show. It fills the three stubs with the sheet's calls.
 */
public final class ReelDontSuggest {
    /** The name our row's option carries, which the menu's handler is asked about. */
    static final String OPTION = "HUSHGRAM_DONT_SUGGEST";

    /** The glyphs the row takes, the first the build has: a person with a minus, else Not interested's eye. */
    static final String[] ICON_NAMES = {"instagram_user_unfollow_outline_24", "instagram_eye_off_outline_24"};

    /** The id of the sheet's answer that stops suggestions from the reel's account. */
    static final String AUTHOR = "dislike_author";

    /** How long after a tap on our row the sheet that follows Not interested is still answered for it. */
    static final long WINDOW_MS = 15_000L;

    static final String COUNT_PICKED = "reel don't suggest answered";
    static final String COUNT_NO_AUTHOR = "reel don't suggest sheet had no author option";

    /** What the patch writes, behind an interface so tests can stand in for it. */
    interface Bridge {
        /** The answers the sheet offers, from its [dict]. */
        @Nullable
        List<?> options(Object dict);

        /** The id of one answer. */
        @Nullable
        String id(Object option);

        /** Hands [option] to the sheet's pick handler [listener], as a tap on it would. */
        void choose(Object listener, Object dict, Object option);
    }

    static Bridge bridge = new Bridge() {
        @Override public List<?> options(Object dict) {
            return followUpOptions(dict);
        }

        @Override public String id(Object option) {
            return followUpId(option);
        }

        @Override public void choose(Object listener, Object dict, Object option) {
            followUpChoose(listener, dict, option);
        }
    };

    /** When our row was last tapped, by {@link SystemClock#uptimeMillis}, or -1 once the sheet took it. */
    private static volatile long askedAt = -1;

    /** The clock, which tests set. Null reads the system's. */
    @Nullable
    static volatile Long nowForTests;

    private ReelDontSuggest() {
    }

    /** The answers of the sheet's [dict]. The patch replaces this body. */
    public static List<?> followUpOptions(Object dict) {
        return null;
    }

    /** The id of one of the sheet's answers. The patch replaces this body. */
    public static String followUpId(Object option) {
        return null;
    }

    /** Calls the sheet's pick handler [listener] with [dict] and [option]. The patch replaces this body. */
    public static void followUpChoose(Object listener, Object dict, Object option) {
    }

    /**
     * Called as the reel menu's adder of one row is handed Not interested, before it adds it, with
     * what the adder was handed. Adds our row there when the switch is on. Never throws.
     */
    public static void row(Object menu, Object context, Object sheet, Object rowState) {
        try {
            if (!on()) return;
            HookStatus.invoked(FamilyNames.REEL_DOWNLOAD);
            Object option = InstagramMedia.reelOption(OPTION);
            if (option != null) InstagramMedia.addReelRow(menu, context, option, sheet, rowState, label());
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel don't suggest row", t);
        }
    }

    /**
     * Called first thing as the reel menu's handler is handed the tapped [option]. Answers whether
     * it is our row, which the handler then runs as Not interested, and notes the tap for
     * {@link #pick}. Our row is never Download, whose ordinal it carries, even with the switch
     * turned off while the menu was open. Never throws.
     */
    public static boolean asked(Object option) {
        boolean ours = option instanceof Enum && OPTION.equals(((Enum<?>) option).name());
        if (!ours) return false;
        try {
            askedAt = now();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel don't suggest tap", t);
        }
        return true;
    }

    /**
     * Called right before the sheet that follows Not interested shows, with its pick handler
     * [listener] and its [dict]. Within {@link #WINDOW_MS} of a tap on our row, hands the sheet's
     * author answer to the handler and answers true, so the sheet isn't shown. Otherwise, or with
     * no such answer, answers false and the sheet shows as Instagram has it. A tap is answered
     * once. Never throws.
     */
    public static boolean pick(Object listener, Object dict) {
        long at = askedAt;
        if (at < 0) return false;
        askedAt = -1;
        try {
            if (now() - at > WINDOW_MS) return false;
            List<?> options = bridge.options(dict);
            if (options != null) {
                for (Object option : options) {
                    if (option == null || !AUTHOR.equals(bridge.id(option))) continue;
                    bridge.choose(listener, dict, option);
                    HookStatus.counted(FamilyNames.REEL_DOWNLOAD, COUNT_PICKED);
                    return true;
                }
            }
            HookStatus.counted(FamilyNames.REEL_DOWNLOAD, COUNT_NO_AUTHOR);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel don't suggest answer", t);
        }
        return false;
    }

    /** Whether the switch is on. Paused answers no. Never throws. */
    static boolean on() {
        try {
            return Utils.settingsReady() && Settings.REEL_DONT_SUGGEST.get();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel don't suggest switch", t);
            return false;
        }
    }

    static String label() {
        return L10n.t(Utils.getContext(), "Don't suggest posts from this account");
    }

    private static long now() {
        Long forced = nowForTests;
        return forced != null ? forced : SystemClock.uptimeMillis();
    }

    static void resetForTests() {
        askedAt = -1;
        nowForTests = null;
    }
}
