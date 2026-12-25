/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.view.View;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Reel buttons on the left: Instagram lays a reel's caption and its column of buttons out in one row,
 * and asks {@link #left} whether to lay that row out in reverse. On a wide window it puts the column in
 * the gutter beside the reel instead, and asks here which gutter. In a language written right to left
 * Instagram already has the buttons on the left, so those keep its layout.
 *
 * <p>Anything thrown leaves the buttons where Instagram has them.
 */
public final class ReelButtonSide {
    /** The smallest width, in dp, Android calls a large screen: tablets and unfolded foldables. */
    static final int LARGE_SCREEN_DP = 600;
    static final String HOOK = "reel button side";

    private ReelButtonSide() {
    }

    /** Whether the buttons go on the left now. Reel buttons in a row lines up with the right, so it wins. */
    public static boolean left() {
        try {
            HookStatus.invoked(FamilyNames.REEL_DECLUTTER);
            if (!Utils.settingsReady() || HushgramPause.isPaused() || Settings.REEL_BUTTONS_IN_A_ROW.get()) return false;
            ReelButtonSideChoice choice = Settings.REEL_BUTTON_SIDE.get();
            if (choice == ReelButtonSideChoice.OFF) return false;
            Configuration window = window();
            if (window == null || window.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) return false;
            return choice == ReelButtonSideChoice.ALWAYS || window.smallestScreenWidthDp >= LARGE_SCREEN_DP;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, HOOK, failure);
            return false;
        }
    }

    /**
     * Handed whether the layout runs right to left (non-zero for yes) where Instagram picks the gutter
     * to measure from. The other gutter is the one it measures for the opposite direction.
     */
    public static boolean otherGutter(int rightToLeft) {
        return (rightToLeft != 0) != left();
    }

    /** The app's window, so split screen counts as the size it leaves Instagram. */
    private static Configuration window() {
        Activity activity = Utils.getActivity();
        Context context = activity != null ? activity : Utils.getContext();
        return context == null ? null : context.getResources().getConfiguration();
    }
}
