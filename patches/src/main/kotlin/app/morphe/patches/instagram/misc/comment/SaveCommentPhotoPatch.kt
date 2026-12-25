/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.comment

import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities

/**
 * Save in the common comment menu, for a photo, GIF or sticker the comment itself carries.
 *
 * The selected comment keeps the raw comment it was converted from (on a build whose selected
 * comment keeps none, the patch keeps it there), and that keeps its own
 * media_comment_info, parsed from the server's JSON or read from its tree, with the photo's Media
 * inside. The extension asks a bridge for that Media and lists the sizes Instagram supplied, so the
 * save picks the largest without building an address. The parent post's media_info is never read.
 * A GIF comment's giphy_media_info lists Giphy's fixed_height rendition twice, Instagram's own copy
 * and Giphy's, each with a GIF, WebP and MP4 address; the bridges read those as they are, and the
 * extension keeps only the ones on Meta's servers. A sticker (is_sticker) has the same model and is
 * saved the same way (#623); only the GIF reply leaves it out. The row shares the renderer's one call with Copy
 * comment and has its own row type, so either patch works alone or with the other.
 *
 * Its second switch, Reply with a comment's GIF (#402), adds a GIF row to a comment carrying a GIF.
 * The comment screen's selection hands the extension the screen and the two IDs it resolved the
 * comment from, and the row runs the screen's own Reply on them, then its GIF send with the comment's
 * GIF, so the reply goes up animated like one picked in Instagram's GIF search. A build where those
 * can't be told still gets Save, without the switch.
 *
 * Its third switch, Show a comment GIF's name (#502), adds a row labelled with the title Instagram
 * keeps for a comment's GIF or sticker. The row and its label are Copy username's, so it takes Copy
 * comment being patched in as well. Without that or the title's getter, the switch isn't offered.
 *
 * Its fourth switch, Send saved GIFs as GIFs (#402), keeps the GIF reply's send model for each GIF
 * Save puts in the gallery, by the file's size and SHA-256. The comment box's gallery pick hands the
 * extension the picked file's path before it scales the file into a still, and a kept GIF goes up
 * through the GIF reply's send instead, animated. It takes the GIF reply and that pick.
 *
 * Favorite comment GIFs' choice, Where favorite GIFs go (#1136), can put a GIF also in the favorites
 * of Instagram's own GIF picker. On the tap that adds it, the GIF's own id, username and Giphy
 * fixed_height rendition go to the save Instagram runs for a GIF in a chat, which sends Instagram's
 * own save request. A build where that save or those reads can't be told keeps HushGram's list only.
 */
@Suppress("unused")
val saveCommentPhotoPatch = bytecodePatch(
    name = "Save comment photo",
    description = "Adds Save to the menu you get by pressing and holding a comment that has its own photo, GIF or " +
        "sticker, saving the largest size Instagram sent. A GIF or sticker is saved as a .gif in Pictures/Instagram, " +
        "taken from Instagram's own copy, not Giphy. If Instagram lists only an animated WebP or an MP4 for it, " +
        "you get that file instead, and an MP4 goes in Movies/Instagram like a video. It can also add a GIF " +
        "reply to a comment with a GIF, sending that same GIF back as your reply, or show a comment GIF's or " +
        "sticker's name in that menu. A GIF it saved, picked again from your gallery in a comment, goes up " +
        "animated instead of as a still. Favorite comment GIFs keeps GIFs you like in a list on your phone, " +
        "to send again as a reply from any comment's menu. Starts off. Turn it on in HushGram settings > Comments.",
    default = true,
) {
    category("Comments")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())
    execute {
        requireStatusMethod("commentPhoto")
        requireStatusMethod(GIF_REPLY_STATUS)
        requireStatusMethod(GIF_NAME_STATUS)
        requireStatusMethod(GIF_PICK_STATUS)
        requireStatusMethod(GIF_INSTAGRAM_STATUS)
        val photo = findCommentPhoto()
        applyCommentPhoto(photo)
        enableStatus("commentPhoto")
        if (photo.gifReply != null) enableStatus(GIF_REPLY_STATUS)
        if (photo.gifName != null) enableStatus(GIF_NAME_STATUS)
        if (photo.gifPick != null) enableStatus(GIF_PICK_STATUS)
        if (photo.gifInstagram != null) enableStatus(GIF_INSTAGRAM_STATUS)
    }
}
