/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.profilesaved

import app.morphe.patcher.patch.patch
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities

/**
 * Adds a bookmark to the tabs on your own profile that opens Saved. See ProfileSaved in the extension.
 * Its second switch, Fast scroll in Saved, is SavedFastScroll in the extension (#644), which also
 * carries Fast scroll on Home and Fast scroll in chats (#826).
 *
 * The bookmark and the fast scroll change no Instagram code. The extension finds the profile's tabs by
 * the ids Instagram's own code looks them up by, and the application-start hook the settings patch
 * already writes is what starts the watching.
 *
 * Two hooks do change Instagram's code, both for #762 (SavedHomeHooks). The screen Instagram's Saved
 * link opens, which the bookmark starts, makes the tabbed Saved the profile menu opens, on All, when
 * the bookmark started it. And both Saved screens ask the extension before they add the + that makes a
 * new collection, the third switch. For #810 the tabbed Saved hands the extension the list of its tabs,
 * which takes the Reels tab out of it, and the Search tab's top bar asks before it makes its Saved
 * bookmark. A build where any of them can't be read keeps Instagram's own, with a note in the patch
 * log, and the bookmark still works. In the default selection with its switches off.
 *
 * Likes in the profile menu (#1030, LikesShortcut and LikesOpener) changes no Instagram code either: the
 * patch reads the launch Instagram's link handler makes for a Bloks link and writes it into the
 * extension's stub, which the Likes row on Settings and activity calls with the Likes screen's app id.
 * A build whose handler has moved keeps the stub's false and the switch isn't offered.
 *
 * The Likes feed row (#1120, LikedFeed and LikedFeedOpener) changes no Instagram code: the extension
 * starts ModalActivity on Instagram's own liked feed by its registry name, and the patch only checks
 * that this build's feed is made the way the row asks for it. A build where it isn't keeps the switch
 * hidden, with a note.
 *
 * The unsave button in Saved (#1142, SavedUnsave and SavedTileUnsave) has each of Saved's tile binds
 * hand its picture, session, screen and post to the extension first, and writes two stubs: the
 * screen's name, and the save call Instagram's Clips template browser makes, which unsaves one post or
 * saves it again. One tap is one post. A build where either side has moved keeps Instagram's own tiles,
 * with a note, and the switch isn't offered.
 */
@Suppress("unused")
val savedOnProfilePatch = patch(
    name = "Saved on your profile",
    description = "Adds a bookmark to the tabs on your own profile, beside posts, reels and tagged, that opens " +
        "Saved on All, a handle to drag through Saved and your collections, and switches that hide the + " +
        "for a new collection, Saved's Reels tab and the Saved bookmark on the Search tab. The same handle " +
        "can run down Home and your chats, and a Likes row and a Likes feed row, which shows your likes " +
        "newest first, can sit near the top of the screen your profile's three lines open. All start off. Turn them on in HushGram settings > Profiles, " +
        "Feed and Messages. The bookmarks need an Instagram restart.",
) {
    category("Profiles")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("savedOnProfile")
        requireStatusMethod("savedOnAll")
        requireStatusMethod("savedNewCollection")
        requireStatusMethod("savedReelsTab")
        requireStatusMethod("exploreSaved")
        requireStatusMethod("likesShortcut")
        requireStatusMethod("likedFeed")
        requireStatusMethod("savedTileUnsave")
        val likes = findLikesOpenerOrSkip()
        val likedFeed = findLikedFeedOrSkip()
        val tiles = findSavedTileUnsaveOrSkip()
        val hooked = hookSavedHome()
        if (hooked.opensOnAll) enableStatus("savedOnAll")
        if (hooked.newCollectionScreens > 0) enableStatus("savedNewCollection")
        if (hooked.reelsTab) enableStatus("savedReelsTab")
        if (hooked.exploreSaved) enableStatus("exploreSaved")
        if (likes != null) {
            writeLikesOpener(likes)
            enableStatus("likesShortcut")
        }
        if (likedFeed != null) enableStatus("likedFeed")
        if (tiles != null) {
            hookSavedTileUnsave(tiles)
            enableStatus("savedTileUnsave")
        }
        enableStatus("savedOnProfile")
    }
}
