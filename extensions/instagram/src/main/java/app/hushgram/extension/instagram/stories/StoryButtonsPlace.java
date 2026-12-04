/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;

/**
 * Where the Mark as seen and Download buttons sit on someone else's story: in the header's row at
 * the top, as they always have, in the row at the bottom right by Like and Share where a thumb
 * reaches them (#647, {@link StoryButtonRows}), or out of the story as rows of its three-dot menu
 * (#1012). In the menu, Mark as seen is a row at the top ({@link StorySeenButton#menuLabel}) and
 * Download is the menu's Download row. Story buttons at the bottom was a switch before this was a
 * choice, and is carried over once ({@link Settings#STORY_BUTTONS_PLACE}).
 */
public enum StoryButtonsPlace {
    HEADER,
    THUMB,
    MENU;

    /** Whether a test says Download any story's menu hooks are in the build, instead of asking the build. */
    @Nullable
    static volatile Boolean menuInBuildForTests;

    /**
     * Where the buttons sit now: in the header while HushGram is paused or the settings aren't read
     * yet, and when the menu is picked in a build without Download any story's menu rows, which the
     * menu's rows ride on.
     */
    public static StoryButtonsPlace now() {
        if (!Utils.settingsReady()) return HEADER;
        StoryButtonsPlace place = Settings.STORY_BUTTONS_PLACE.get();
        return place == MENU && !menuInBuild() ? HEADER : place;
    }

    /** Whether a story's menu can take the buttons: Download any story's menu hooks are in the build. */
    public static boolean menuInBuild() {
        Boolean forced = menuInBuildForTests;
        return forced != null ? forced : PatchFamily.STORY_DOWNLOAD.inBuild();
    }
}
