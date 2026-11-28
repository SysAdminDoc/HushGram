/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import java.util.Collection;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the comments from Facebook switch of the "Hide comments" patch (#869).
 *
 * <p>A post shared to Facebook too can have a row in its comments that opens the comments people
 * left there, "18 comments from Facebook" in English, most often after the last comment. Instagram's
 * comment sheet view model builds the list of rows the sheet shows in one method, and adds that row
 * to it in a few places (three on 457: two near the top for some posts, one after the comments). The
 * patch hands the list and the row to {@link #add} in place of each of those adds, so with the switch
 * on the row stays out and the comments end with the last one.
 *
 * <p>The hook fails open: with the switch off, HushGram paused, the settings not read yet or a
 * switch read that throws, the row is added as Instagram has it.
 */
public final class CommentFacebookRow {
    /** The step a failed switch read is reported under. */
    static final String SWITCH = "comments from Facebook row";
    /** What each answer for a row is counted under in Hook status. */
    static final String COUNT_HIDDEN = "comments from Facebook row off";
    static final String COUNT_SHOWN = "comments from Facebook row on";

    private static volatile boolean logged;

    private CommentFacebookRow() {
    }

    /**
     * Injected in place of each add that puts the row opening a post's comments from Facebook into
     * the comment list, handed the list and the row. Adds the row as Instagram does, or with the
     * switch on leaves it out. Read as the list is built, so the switch needs no restart. A failed
     * switch read adds the row; the add itself throws only what Instagram's own add would.
     */
    public static void add(Object list, Object row) {
        addRow(list, row, CommentFacebookRow::switchedOn);
    }

    @SuppressWarnings("unchecked")
    static void addRow(Object list, Object row, BooleanSupplier on) {
        HookStatus.invoked(FamilyNames.HIDE_COMMENTS);
        boolean hide;
        try {
            hide = on.getAsBoolean();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.HIDE_COMMENTS, SWITCH, failure);
            hide = false;
        }
        HookStatus.counted(FamilyNames.HIDE_COMMENTS, hide ? COUNT_HIDDEN : COUNT_SHOWN);
        if (hide) {
            if (!logged) {
                logged = true;
                Logger.printInfo(() -> "Hide comments: left the comments from Facebook row out of a comment list");
            }
            return;
        }
        ((Collection<Object>) list).add(row);
    }

    private static boolean switchedOn() {
        return Utils.settingsReady() && Settings.HIDE_COMMENT_FACEBOOK_ROW.get();
    }

    static void resetForTests() {
        logged = false;
    }
}
