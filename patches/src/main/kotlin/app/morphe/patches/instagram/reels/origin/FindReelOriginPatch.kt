/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.origin

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.download.mediaIdBridge
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.iface.Method

internal const val REEL_ORIGIN_PATCH = "Find the reel you came from"

/**
 * Takes you back to the reel you were watching from its creator's profile (#30). Opening a profile
 * from a reel, in Reels or from a reel's header in the feed (#795), remembers the reel, and the
 * profile's Reels tab scrolls its grid to that reel's tile
 * and labels it You just watched (#781), or for a photo reel the profile's posts grid does (#225).
 * In the default selection with its switch off.
 */
@Suppress("unused")
val findReelOriginPatch = bytecodePatch(
    name = "Find the reel you came from",
    description = "Open a creator's profile from a reel, then their Reels tab, and it scrolls to that reel and " +
        "labels it You just watched for a few seconds. A photo reel is found in their posts. Stop looking ends " +
        "the search, and Wait " +
        "for a tap to find it holds it until you tap Find the reel. Starts off. Turn it on in HushGram settings > Reels.",
) {
    category("Reels")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())
    execute {
        requireStatusMethod("reelOrigin")
        hookReelOrigin()
        // A reel in the feed opens its author's profile from the post's header, not the opener (#795).
        for (tap in findFeedHeaderTapsOrWarn()) hookFeedHeaderTap(tap)
        // A tap on the post's name reaches Instagram's own profile open instead, on the main feed of 456 at least.
        for (open in findFeedProfileOpensOrWarn()) hookFeedProfileOpen(open)
        enableStatus("reelOrigin")
    }
}

/**
 * Calls first in their methods but one, each reading only what it hands over. The profile opener hands the
 * reel's media, read from its one argument into v0, a local nothing has written yet. The Reels tab
 * hands itself from onResume. For photo reels the posts grid does too, just past its super call so
 * Profile posts as a list keeps the first spot, the grid's tile binder hands each tile and its item's
 * media, read into v0 and v1, locals nothing has written yet (#689), and the media type bridge's body
 * is written. None returns anything, so no register or branch of Instagram's changes, and the
 * extension does its work after onResume has returned. The trial reel bridge's body is written too,
 * when Media's getter of it can be told.
 */
internal fun BytecodePatchContext.hookReelOrigin() {
    val targets = findReelOriginTargets()
    // 457 renamed Media's getId, so the extension reads a reel's id through InstagramMedia.mediaId.
    val writeMediaId = mediaIdBridge(REEL_ORIGIN_PATCH)
    writeMediaId()
    val media = targets.media
    val item = targets.item
    if (item == null) {
        mutable(targets.openProfile).addInstructions(
            0,
            """
                move-object/from16 v0, p1
                iget-object v0, v0, ${media.definingClass}->${media.name}:${media.type}
                invoke-static/range { v0 .. v0 }, $OPENING
            """,
        )
    } else {
        // 458: the argument holds the reel's item, which holds the media. No item hands over null.
        mutable(targets.openProfile).addInstructionsWithLabels(
            0,
            """
                move-object/from16 v0, p1
                iget-object v0, v0, ${item.definingClass}->${item.name}:${item.type}
                if-eqz v0, :held
                iget-object v0, v0, ${media.definingClass}->${media.name}:${media.type}
                :held
                invoke-static/range { v0 .. v0 }, $OPENING
            """,
        )
    }
    mutable(targets.tabResume).addInstructions(0, "invoke-static/range { p0 .. p0 }, $TAB_RESUMED")
    targets.writeTrial?.invoke()
    targets.photoReels?.let { photos ->
        photos.writeMediaType()
        val grid = mutable(photos.gridResume)
        grid.addInstructions(grid.afterSuperResume(), "invoke-static/range { p0 .. p0 }, $GRID_RESUMED")
        hookTileBind(photos.tileBind, TILE_BOUND)
    }
}

/**
 * Puts [hook] first in the posts grid's tile binder, with the tile and its item's media read into
 * v0 and v1, locals nothing has written yet, or null for no item. Returns nothing, so no register
 * or branch of Instagram's changes. Another patch's call already in front stays where it is.
 */
internal fun BytecodePatchContext.hookTileBind(tile: TileBind, hook: String) {
    mutable(tile.method).addInstructionsWithLabels(
        0,
        """
            move-object/from16 v0, p0
            move-object/from16 v1, p${tile.item}
            if-eqz v1, :bound
            iget-object v1, v1, ${tile.media}
            :bound
            invoke-static { v0, v1 }, $hook
        """,
    )
}

private fun BytecodePatchContext.mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
            it.returnType == method.returnType
    }
