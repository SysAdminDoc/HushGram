/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.app.Activity;
import android.content.Context;

import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the comment box switch of the "Hide comments" patch (#762): keeps the box at the
 * bottom of a post's or reel's comments off the screen, your picture, the text field and Post with it.
 *
 * <p>On 456 the comment sheet stacks its list, the area above the box and the box's row in one
 * column, and the row has an id of its own. {@link ViewHider} sets that row gone before the frame
 * that would show it, so the list takes the space. The newer box some sheets draw with Compose has
 * an id of its own too and goes the same way. No Instagram code changes, so the switch needs no
 * restart. With it on there is nowhere to type a comment; turning it off brings the box back the
 * next time comments are opened, since a sheet builds its box anew.
 *
 * <p>457 can draw the whole comment sheet with Compose (#850), with no view of the box to set gone.
 * That sheet places its box from one of two hosts. One tests whether the box's state is the one
 * you type in and draws the box on a yes: the patch hands that test to {@link #composerShown}. The
 * other hands the state on to a composable that draws the box, which the patch has ask
 * {@link #composerLeftOut} first thing and return on a yes. Either way the box isn't composed, so
 * there is nowhere to type a comment or a reply, as on the older sheet. The notes some sheets show
 * there instead of a box (comments limited or turned off) stay, and so does the emoji row, which
 * has a switch of its own. Both count under {@link #COUNT_HIDDEN} with the views set gone.
 */
public final class CommentBox {
    /** The row holding the box, and the Compose box newer sheets show in its place. */
    static final String ROW = "comment_composer_parent_updated";
    static final String COMPOSE = "comment_composer_compose_view";

    static final String HOOK = "comment box";
    static final String COUNT_HIDDEN = "comment boxes hidden";

    private static final ViewHider HIDER = new ViewHider(FamilyNames.HIDE_COMMENTS, HOOK, COUNT_HIDDEN,
            () -> Settings.HIDE_COMMENT_BOX.get(), null, ROW, COMPOSE);

    private static volatile boolean logged;

    private CommentBox() {
    }

    /** Called as the application starts. Does nothing in a build without Hide comments. */
    public static void install(Context context) {
        HIDER.install(context, SettingsStatus.hideComments());
    }

    /** The switch was flipped in HushGram settings, a dialog over [activity]: the screen under it decides now. */
    public static void switchChanged(@Nullable Activity activity) {
        HIDER.switchChanged(activity);
    }

    /**
     * Injected where a Compose comment sheet tests whether the box's state is the one you type in,
     * with that test's answer as an int, non-zero for yes (BooleanHookParametersTest). False, draw no
     * box, when it isn't or the switch is on. The answer Instagram found with the switch off,
     * HushGram paused, the settings not read, or anything going wrong. Read each time the sheet
     * composes, so the switch needs no restart. Never throws.
     */
    public static boolean composerShown(int composing) {
        if (composing == 0) return false;
        return !leftOut();
    }

    /**
     * Injected first thing in the composable a Compose comment sheet draws its box with. True returns
     * before it opens its group, so the box isn't drawn. Read the same way as {@link #composerShown}.
     */
    public static boolean composerLeftOut() {
        return leftOut();
    }

    private static boolean leftOut() {
        try {
            HookStatus.invoked(FamilyNames.HIDE_COMMENTS);
            if (!HIDER.wanted()) return false;
            HookStatus.counted(FamilyNames.HIDE_COMMENTS, COUNT_HIDDEN);
            if (!logged) {
                logged = true;
                Logger.printInfo(() -> "Hide comments: left the comment box out of a Compose comment sheet");
            }
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.HIDE_COMMENTS, HOOK, failure);
            return false;
        }
    }

    static ViewHider hider() {
        return HIDER;
    }

    public static boolean listeningForTests(Activity activity) {
        return HIDER.listeningForTests(activity);
    }

    public static void resetForTests() {
        HIDER.resetForTests();
    }
}
