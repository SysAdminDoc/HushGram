/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.commentphotoback

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.IMAGE_URL
import app.morphe.patches.instagram.download.imageBridges
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val COMMENT_PHOTO_ZOOM_STATUS = "commentPhotoZoom"

private const val ZOOM_PATCH = "Zoom comment photos"

internal const val PHOTO_ZOOM = "$EXTENSION_PACKAGE/comment/CommentPhotoZoom;"
internal const val ZOOM_OPENING = "$PHOTO_ZOOM->opening(Ljava/lang/Object;Ljava/lang/Object;)I"

private fun refuseZoom(detail: String): Nothing = throw PatchException("$ZOOM_PATCH: $detail")

/**
 * Where the zoom goes: the comment photo viewer [viewer]'s open method [open], whose activity is
 * in [activityRegister] and whose ImageUrl is in [imageRegister] when it starts.
 */
internal class PhotoZoomSite(
    val viewer: String,
    val open: MethodReference,
    val activityRegister: Int,
    val imageRegister: Int,
)

/**
 * Finds the comment photo viewer's open method through [findPhotoOpen] and the registers its
 * activity and ImageUrl come in. Fails before anything changes when the method is static, takes
 * more than one ImageUrl, switches (a Redex build may have merged several methods into it) or
 * jumps back to its start.
 */
internal fun BytecodePatchContext.findPhotoZoom(): PhotoZoomSite {
    val (viewer, open) = findPhotoOpen(ZOOM_PATCH)
    val method = viewer.methods.singleOrNull {
        it.name == open.name && it.returnType == open.returnType && it.implementation != null &&
            it.parameterTypes.map(Any::toString) == open.parameterTypes.map(Any::toString)
    } ?: refuseZoom("$open has no body in its own class")
    if (AccessFlags.STATIC.isSet(method.accessFlags)) refuseZoom("$open is static")
    val parameters = open.parameterTypes.map(Any::toString)
    if (parameters.count { it == IMAGE_URL } != 1) refuseZoom("$open takes ${parameters.count { it == IMAGE_URL }} ImageUrls")
    val code = method.implementation!!.instructions.toList()
    if (code.any { it.opcode == Opcode.PACKED_SWITCH || it.opcode == Opcode.SPARSE_SWITCH }) {
        refuseZoom("$open switches, so it may be several methods in one")
    }
    if (0 in method.jumpTargets()) refuseZoom("$open jumps back to its start")
    // p0 is the viewer, so the first parameter, the activity, is p1.
    val first = method.localRegisterCount() + 1
    val image = first + parameters.take(parameters.indexOf(IMAGE_URL)).sumOf { if (it == "J" || it == "D") 2 else 1 }
    return PhotoZoomSite(viewer.type, open, first, image)
}

/**
 * First in the viewer's open method, hands [ZOOM_OPENING] the activity and the photo's ImageUrl.
 * On 1 the photo opened full screen in HushGram's viewer and the method returns at once, so
 * Instagram's own viewer, which can't zoom, never opens. On 0 it goes on as before.
 */
internal fun BytecodePatchContext.openZoomable(site: PhotoZoomSite) {
    val open = mutableClassDefBy(site.viewer).methods.single {
        it.name == site.open.name && it.returnType == site.open.returnType && it.implementation != null &&
            it.parameterTypes.map(Any::toString) == site.open.parameterTypes.map(Any::toString)
    }
    if (0 in open.jumpTargets()) refuseZoom("${site.open} changed before it could be hooked")
    open.requireLocals(ZOOM_PATCH, 2)
    open.addInstructionsWithLabels(
        0,
        """
            move-object/from16 v0, v${site.activityRegister}
            move-object/from16 v1, v${site.imageRegister}
            invoke-static { v0, v1 }, $ZOOM_OPENING
            move-result v0
            if-eqz v0, :stock_photo
            return-void
        """,
        ExternalLabel("stock_photo", open.getInstruction(0)),
    )
}

/**
 * A tap on a photo in a comment opens it full screen in HushGram's viewer, where it can be pinched,
 * dragged and double tapped to zoom (#932). See CommentPhotoZoom in the extension.
 *
 * Instagram shows a comment's photo in a fixed overlay over the comments, with no zoom. The patch
 * asks the extension first in that overlay's open method and, with the switch on, the extension
 * fetches the photo from Meta's media servers and shows it in the viewer Open comment GIFs full
 * screen uses, and the overlay doesn't open. Starts off.
 */
@Suppress("unused")
val commentPhotoZoomPatch = bytecodePatch(
    name = "Zoom comment photos",
    description = "Tapping a photo in a comment opens it full screen, where you can zoom in. " +
        "Starts off. Turn it on in HushGram settings > Comments.",
) {
    category("Comments")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(COMMENT_PHOTO_ZOOM_STATUS)
        val site = findPhotoZoom()
        // The photo's address is read through the ImageUrl's own getter, the bridge Save comment photo uses too.
        val writeImageBridges = imageBridges(ZOOM_PATCH)
        writeImageBridges()
        openZoomable(site)
        enableStatus(COMMENT_PHOTO_ZOOM_STATUS)
    }
}
