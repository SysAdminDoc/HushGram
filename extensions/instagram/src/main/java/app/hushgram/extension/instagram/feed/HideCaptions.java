/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.app.Activity;
import android.content.Context;
import android.os.BaseBundle;

import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Helper for the Hide captions patch (#395): keeps the caption text out of feed posts and out of the
 * Reels viewer while the switch is on. Its second switch, Hide captions on reels (#893), keeps it out
 * of the Reels viewer alone and leaves feed posts' captions. The post, the reel and the comments sheet, which shows the
 * caption at its top, stay as Instagram draws them.
 *
 * <p>Instagram 453 draws a feed post's caption as a declarative component with no view of its own,
 * so the patch asks {@link #hideFeedCaption} at the start of each caption render, and a yes draws
 * nothing. A reel's caption is declarative too: its host is a view, but setting that gone left the
 * room the layout gave it, an empty strip under the username (#680), so its renders ask
 * {@link #hideReelCaption} and a yes leaves no room. {@link ViewHider} still sets any caption host
 * it finds gone before a frame shows it. With the switch off or HushGram paused the views are left
 * alone and the next bind brings them back.
 */
public final class HideCaptions {
    /** The caption host of a feed post and of a reel in the Reels viewer, as Instagram 453 names them. */
    static final String POST_CAPTION = "media_caption_component";
    static final String REEL_CAPTION = "clips_caption_component";

    static final String HOOK = "captions";
    static final String COUNT_HIDDEN = "captions hidden";

    /**
     * A comments sheet's arguments: whether the caption goes at the top of its comments, and whether the
     * sheet was opened from the Reels viewer (#893). Instagram keeps both names.
     */
    static final String SHOW_CAPTION_AS_COMMENT = "show_caption_as_comment";
    static final String IS_REELS_VIEWER = "is_reels_viewer";
    static final String CAPTION_HOOK = "caption in comments";
    static final String COUNT_CAPTION_IN_COMMENTS = "reel comments opened with the caption";

    private static final ViewHider HIDER = new ViewHider(FamilyNames.HIDE_CAPTIONS, HOOK, COUNT_HIDDEN,
            () -> Settings.HIDE_CAPTIONS.get() || Settings.HIDE_REEL_CAPTIONS.get(), null, POST_CAPTION, REEL_CAPTION)
            .only(POST_CAPTION, () -> Settings.HIDE_CAPTIONS.get());

    private HideCaptions() {
    }

    /** Called as the application starts. Does nothing in a build without the patch. */
    public static void install(Context context) {
        HIDER.install(context, SettingsStatus.hideCaptions());
    }

    /**
     * True leaves a feed post's caption out: the patched render draws nothing. Fails open until the
     * settings are ready, with the switch off, or if anything throws. Never throws.
     */
    public static boolean hideFeedCaption() {
        return hide("feed caption", false);
    }

    /**
     * True leaves a reel's caption out: the patched render draws nothing, so the username row moves
     * down into its room (#680). Hide captions on reels (#893) answers yes here alone. Fails open like
     * {@link #hideFeedCaption}. Never throws.
     */
    public static boolean hideReelCaption() {
        return hide("reel caption", true);
    }

    private static boolean hide(String what, boolean reel) {
        try {
            HookStatus.invoked(FamilyNames.HIDE_CAPTIONS);
            if (!Utils.settingsReady()) return false;
            if (!Settings.HIDE_CAPTIONS.get() && !(reel && Settings.HIDE_REEL_CAPTIONS.get())) return false;
            HookStatus.counted(FamilyNames.HIDE_CAPTIONS, COUNT_HIDDEN);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.HIDE_CAPTIONS, what, failure);
            return false;
        }
    }

    /**
     * Called by the patch right after a comments sheet's arguments are read for whether the caption goes at
     * the top of its comments, with those arguments. Answers 1 to put it there: Instagram's own yes, or a
     * reel's comments opened from the Reels viewer with Caption at the top of reel comments on (#893).
     * Answers Instagram's own if anything throws. Never throws.
     */
    public static int captionAsComment(@Nullable BaseBundle arguments) {
        boolean stock = false;
        try {
            HookStatus.invoked(FamilyNames.HIDE_CAPTIONS);
            if (arguments == null) return 0;
            stock = arguments.getBoolean(SHOW_CAPTION_AS_COMMENT, false);
            // Paused, the sheet is Instagram's, without a line per sheet (#991).
            if (Utils.settingsReady() && HushgramPause.isPaused()) return stock ? 1 : 0;
            boolean reels = arguments.getBoolean(IS_REELS_VIEWER, false);
            boolean added = !stock && reels && Utils.settingsReady() && Settings.REEL_CAPTION_IN_COMMENTS.get();
            // The answer the sheet gets, Instagram's own yes or the switch's (#920).
            boolean caption = stock || added;
            Logger.printDebug(() -> "Comments sheet: from the Reels viewer " + reels + ", caption at the top " + caption);
            if (!added) return stock ? 1 : 0;
            HookStatus.counted(FamilyNames.HIDE_CAPTIONS, COUNT_CAPTION_IN_COMMENTS);
            return 1;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.HIDE_CAPTIONS, CAPTION_HOOK, failure);
            return stock ? 1 : 0;
        }
    }

    /** The switch was flipped in HushGram settings, a dialog over [activity]: the screen under it decides now. */
    public static void switchChanged(@Nullable Activity activity) {
        HIDER.switchChanged(activity);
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
