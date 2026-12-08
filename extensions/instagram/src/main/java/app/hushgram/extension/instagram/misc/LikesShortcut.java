/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.net.Uri;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Likes in the profile menu (#1030). Your activity's Likes is a Bloks screen, and no link Instagram
 * follows from outside reaches it. Instagram's Your activity hub opens it by its app id: it makes the
 * screen's data from that id and an empty map, then shows the screen. Instagram's own handler for its
 * {@code instagram://bloks?app_id=} links makes the same data from the same id, from a link with no
 * params an empty map too, and shows the screen over the activity it's handed. The row on Settings and
 * activity hands that handler a link naming the Likes screen, over the activity the row sits in and
 * with the session it holds, so the router and its check on where a link came from are never asked.
 * The screen then loads what Instagram loads when you open Likes yourself, and nothing else.
 */
public final class LikesShortcut {
    /** The Likes screen's app id, the one Your activity's hub hands Instagram's screen maker. */
    public static final String APP_ID = "com.instagram.privacy.activity_center.liked_media_screen";
    /** Instagram's own link for a Bloks screen, naming Likes and nothing else. */
    static final String LINK = "instagram://bloks?app_id=" + APP_ID;

    static final String OPENED = "likes opened";
    static final String NOT_OPENED = "likes couldn't open";
    static final String OPEN = "likes open";

    /** Opens a Bloks screen with Instagram's own call, which tests swap for a stand-in. */
    interface Opener {
        boolean open(Object context, Object link, Object session);
    }

    static volatile Opener opener = LikesShortcut::openBloks;

    private LikesShortcut() {
    }

    /**
     * Whether Settings and activity gets the Likes row: the switch on, in a build whose patch wrote the
     * screen's open. Off while paused and before the settings are read. Never throws.
     */
    public static boolean rowOn() {
        try {
            return Utils.settingsReady() && Settings.LIKES_SHORTCUT.get() && PatchFamily.likesShortcutInBuild();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SAVED_ON_PROFILE, OPEN, failure);
            return false;
        }
    }

    /**
     * Opens Likes over [activity] with the session it's signed in to, through Instagram's handler for its
     * Bloks links. When that can't happen (no session, a build the patch couldn't fit, or Instagram's call
     * failed) a short toast says so and nothing else happens. Never throws.
     */
    public static void open(Activity activity) {
        try {
            Object session = activity == null ? null : ProfileSaved.userSession(activity);
            if (session != null && opener.open(activity, link(), session)) {
                HookStatus.counted(FamilyNames.SAVED_ON_PROFILE, OPENED);
                Logger.printInfo(() -> "Likes in the profile menu: asked Instagram for " + APP_ID);
                return;
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SAVED_ON_PROFILE, OPEN, failure);
        }
        HookStatus.counted(FamilyNames.SAVED_ON_PROFILE, NOT_OPENED);
        Utils.showToastShort(L10n.t("Couldn't open Likes."));
    }

    /** The link Instagram's Bloks handler reads the screen from: Likes' app id and no params. */
    static Uri link() {
        return Uri.parse(LINK);
    }

    /**
     * Hands Instagram's handler for {@code instagram://bloks} links the [link], over [context] for the
     * account whose UserSession is [session], the way its router does for a link it follows. True once
     * the screen was asked for. The patch writes the body. False here, unpatched, and on a build the
     * patch couldn't fit.
     */
    public static boolean openBloks(Object context, Object link, Object session) {
        return false;
    }

    static void resetForTests() {
        opener = LikesShortcut::openBloks;
    }
}
