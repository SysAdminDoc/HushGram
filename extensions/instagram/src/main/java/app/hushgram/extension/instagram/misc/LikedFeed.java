/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import java.util.ArrayList;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Likes feed in the profile menu (#1120): a row on Settings and activity that opens your liked posts
 * and reels as one feed, newest first, scrolled in order, with older likes loading as you go.
 *
 * <p>Instagram still has that feed: a contextual feed of type Liked_Feed, kept in its screen registry
 * under "liked_feed", whose own loader pages through feed/liked/. Your activity > Likes doesn't use
 * it. That grid is a Bloks screen, and a tap there fetches the one post and opens it alone, so a swipe
 * from a liked reel goes to a reel Instagram picks. The row starts Instagram's ModalActivity on the
 * liked feed by name, with the account's session and the three arguments the feed's maker requires:
 * an empty list of posts, an empty start and an empty username, which the feed only carries along.
 * With no posts handed over, the feed loads its first page the way it does on a pull to refresh, and
 * every page after that comes from its own loader. Nothing here asks Meta for anything.
 *
 * <p>The row can't start at a post tapped in the Likes grid: the feed takes posts only from Instagram's
 * cache, which the grid's tiles never reach, and no feed/liked/ cursor exists for a place in the grid.
 * The patch checks that this build's liked feed is made the way the row asks for it, or the switch
 * isn't offered.
 */
public final class LikedFeed {
    /** Instagram's activity for a screen named in its intent, and the extras it reads the screen from. */
    static final String MODAL_SCREEN = "com.instagram.modal.ModalActivity";
    static final String SCREEN_NAME = "fragment_name";
    static final String SCREEN_ARGUMENTS = "fragment_arguments";

    /** The liked feed's name in Instagram's screen registry. */
    public static final String SCREEN = "liked_feed";

    /** The arguments the liked feed's maker requires. */
    static final String MEDIA_IDS = "ContextualFeedFragment.ARGUMENT_MEDIA_ID_LIST";
    static final String START = "ContextualFeedFragment.ARGUMENT_MEDIA_INITIAL_POSITION";
    static final String USERNAME = "ContextualFeedFragment.ARGUMENT_USERNAME";

    static final String OPENED = "likes feed opened";
    static final String NOT_OPENED = "likes feed couldn't open";
    static final String OPEN = "likes feed open";

    /** Starts an intent over an activity: the activity's own start, which tests swap for a stand-in. */
    interface Starter {
        void start(Activity activity, Intent intent);
    }

    static volatile Starter starter = Activity::startActivity;

    private LikedFeed() {
    }

    /**
     * Whether Settings and activity gets the Likes feed row: the switch on, in a build whose patch
     * found the liked feed. Off while paused and before the settings are read. Never throws.
     */
    public static boolean rowOn() {
        try {
            return Utils.settingsReady() && Settings.LIKED_FEED.get() && PatchFamily.likedFeedInBuild();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SAVED_ON_PROFILE, OPEN, failure);
            return false;
        }
    }

    /**
     * Opens the liked feed over [activity] for the account it's signed in to. When that can't happen
     * (no session, or Instagram refused the start) a short toast says so and nothing else happens.
     * Never throws.
     */
    public static void open(Activity activity) {
        try {
            String token = activity == null ? null : ProfileSaved.sessionToken(activity);
            if (token != null) {
                starter.start(activity, intent(activity.getPackageName(), token));
                HookStatus.counted(FamilyNames.SAVED_ON_PROFILE, OPENED);
                Logger.printInfo(() -> "Likes feed: asked Instagram for " + SCREEN);
                return;
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SAVED_ON_PROFILE, OPEN, failure);
        }
        HookStatus.counted(FamilyNames.SAVED_ON_PROFILE, NOT_OPENED);
        Utils.showToastShort(L10n.t("Couldn't open Likes feed."));
    }

    /**
     * What Instagram's own screen launcher makes for the liked feed in [pkg], for the account whose
     * session is [token]: ModalActivity named the screen, with the session and the feed's required
     * arguments, the list of posts empty so the feed loads from its newest page.
     */
    static Intent intent(String pkg, String token) {
        Bundle arguments = new Bundle();
        arguments.putString(ProfileSaved.SESSION_TOKEN, token);
        arguments.putStringArrayList(MEDIA_IDS, new ArrayList<>());
        arguments.putString(START, "");
        arguments.putString(USERNAME, "");
        return new Intent()
                .setClassName(pkg, MODAL_SCREEN)
                .putExtra(SCREEN_NAME, SCREEN)
                .putExtra(SCREEN_ARGUMENTS, arguments);
    }

    static void resetForTests() {
        starter = Activity::startActivity;
    }
}
