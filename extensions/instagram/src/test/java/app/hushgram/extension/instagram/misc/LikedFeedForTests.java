/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.content.Intent;

import java.util.List;

/** Lets a test in another package stand in for the start the Likes feed row makes, and read its constants. */
public final class LikedFeedForTests {
    public static final String MODAL_SCREEN = LikedFeed.MODAL_SCREEN;
    public static final String SCREEN_NAME = LikedFeed.SCREEN_NAME;
    public static final String SCREEN_ARGUMENTS = LikedFeed.SCREEN_ARGUMENTS;
    public static final String MEDIA_IDS = LikedFeed.MEDIA_IDS;
    public static final String START = LikedFeed.START;
    public static final String USERNAME = LikedFeed.USERNAME;
    public static final String SESSION_TOKEN = ProfileSaved.SESSION_TOKEN;

    private LikedFeedForTests() {
    }

    /** Each start from now on goes on [starts] as the activity and the intent, and nothing opens. */
    public static void startWith(List<Object[]> starts) {
        LikedFeed.starter = (Activity activity, Intent intent) -> starts.add(new Object[] {activity, intent});
    }

    /** Each start from now on throws [failure]. */
    public static void startThrowing(RuntimeException failure) {
        LikedFeed.starter = (activity, intent) -> {
            throw failure;
        };
    }

    /** Back to the activity's own start. */
    public static void reset() {
        LikedFeed.resetForTests();
    }
}
