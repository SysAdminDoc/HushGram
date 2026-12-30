/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.HELD_GETTER_PREFIX
import app.morphe.patches.instagram.misc.extension.classesLoading
import app.morphe.patches.instagram.misc.extension.heldField
import app.morphe.patches.instagram.misc.extension.heldGetter
import app.morphe.patches.instagram.misc.extension.holderGetter
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import app.morphe.patches.instagram.misc.extension.isLiveTreeCreate
import app.morphe.patches.instagram.misc.extension.modelMedia
import app.morphe.patches.instagram.misc.extension.modelUser

/** Instagram's post, reel or story, which keeps its name. */
internal val MEDIA: String get() = modelMedia
internal val USER: String get() = modelUser
internal const val VIDEO_VERSION = "Lcom/instagram/api/schemas/VideoVersionIntf;"
internal const val PANDO_VIDEO_VERSION = "Lcom/instagram/api/schemas/ImmutablePandoVideoVersion;"

/** A picture's sizes, and the tree-backed class that reads them. */
internal const val IMAGE_INFO = "Lcom/instagram/model/mediasize/ImageInfo;"
internal const val PANDO_IMAGE_INFO = "Lcom/instagram/model/mediasize/ImmutablePandoImageInfo;"

/** One size of a picture. Its getters keep their names. */
internal const val IMAGE_URL = "Lcom/instagram/common/typedurl/ImageUrl;"

/** An account's full size picture. Its getters keep their names too. */
internal const val PROFILE_PICTURE_INFO = "Lcom/instagram/api/schemas/ProfilePicUrlInfo;"

/** The extension's bridges to Instagram's media model, whose bodies [mediaBridges] and [imageBridges] write. */
internal const val INSTAGRAM_MEDIA = "$EXTENSION_PACKAGE/download/InstagramMedia;"

/**
 * Instagram's getter on [type] for the model field [field]: the one method taking nothing and
 * answering [returns] that loads the field's key. Instagram's models read a field from the tree
 * the server sent by the Java hash of its name, so a getter holds that hash as a constant however
 * the release shortened the getter's own name. 460's Media and User keep their fields in a holder
 * object with no such getter (on 386614099 LX/06xt loads caption's hash and LX/02ha is_verified's
 * only to fill and set them), so there [heldGetter] writes one. None, or two, stop the patch naming [patch].
 */
internal fun pandoGetter(patch: String, type: String, field: String, returns: String): Method {
    val key = field.hashCode()
    val getters = classDefBy(type).methods.filter { method ->
        method.parameterTypes.isEmpty() && method.returnType == returns && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.implementation?.instructions?.any { it.loadsLiteral(key) } == true
    }
    if (getters.isEmpty()) heldGetter(type, field, returns)?.let { return it }
    return getters.singleOrNull() ?: throw PatchException(
        "$patch: expected one getter on $type answering $returns for $field, found " +
            if (getters.isEmpty()) "none" else getters.joinToString { it.name },
    )
}

/**
 * Media's id getter, or null when there isn't exactly one: one named getId(), as the tests' stand-ins
 * name it, or else the public instance getter taking nothing whose whole body answers the String
 * field Media's constructor fills with the id it hands LiveTreeJNI.create after the type name. No
 * 460 build keeps the name getId(); Redex renamed it.
 */
internal fun mediaIdGetter(): Method? {
    val media = classDefByOrNull(MEDIA) ?: return null
    fun gettable(method: Method) = method.parameterTypes.isEmpty() && method.returnType == "Ljava/lang/String;" &&
        AccessFlags.PUBLIC.isSet(method.accessFlags) && !AccessFlags.STATIC.isSet(method.accessFlags)
    media.methods.filter { it.name == "getId" && gettable(it) }.let { if (it.isNotEmpty()) return it.singleOrNull() }
    val idFields = media.methods.filter { it.name == "<init>" }.mapNotNull { init ->
        val code = init.implementation?.instructions?.toList() ?: return@mapNotNull null
        val create = code.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.isLiveTreeCreate() == true }
        if (create < 0) return@mapNotNull null
        val id = (code[create] as? FiveRegisterInstruction)?.registerD ?: return@mapNotNull null
        code.drop(create + 1).firstOrNull { step ->
            step.opcode == Opcode.IPUT_OBJECT && (step as TwoRegisterInstruction).registerA == id &&
                ((step as ReferenceInstruction).reference as FieldReference).let { it.definingClass == MEDIA && it.type == "Ljava/lang/String;" }
        }?.let { ((it as ReferenceInstruction).reference as FieldReference).name }
    }.toSet()
    val field = idFields.singleOrNull() ?: return null
    return media.methods.filter { method ->
        val code = method.implementation?.instructions?.filter { it.opcode != Opcode.NOP } ?: return@filter false
        gettable(method) && code.size == 2 && code[0].opcode == Opcode.IGET_OBJECT && code[1].opcode == Opcode.RETURN_OBJECT &&
            ((code[0] as ReferenceInstruction).reference as FieldReference).let { it.definingClass == MEDIA && it.name == field }
    }.singleOrNull()
}

/** The [mediaIdGetter] as the reference an invoke-virtual takes, or a refusal naming [patch]. */
internal fun mediaIdCall(patch: String): String =
    "$MEDIA->${(mediaIdGetter() ?: throw PatchException("$patch: $MEDIA has no id getter")).name}()Ljava/lang/String;"

/**
 * Writes only the extension's InstagramMedia.mediaId bridge, for a patch that keys things by a post's id
 * without the download bridges. [mediaBridges] writes the same body, and whichever comes second skips it.
 */
internal fun mediaIdBridge(patch: String): () -> Unit {
    val mediaId = mediaIdGetter() ?: throw PatchException("$patch: $MEDIA has no id getter")
    return bridgeWriter(patch, listOf(Bridge("mediaId", MEDIA, virtual(mediaId))))
}

private fun com.android.tools.smali.dexlib2.iface.instruction.Instruction.loadsLiteral(value: Int): Boolean =
    (opcode == Opcode.CONST || opcode == Opcode.CONST_16 || opcode == Opcode.CONST_HIGH16 || opcode == Opcode.CONST_4) &&
        (this as NarrowLiteralInstruction).narrowLiteral == value

/**
 * One bridge: the extension method [name], and the Instagram call [call] its body makes on the
 * argument cast to [receiver]. [primitive] when the call answers an int rather than an object.
 */
private class Bridge(val name: String, val receiver: String, val call: String, val primitive: Boolean = false)

/**
 * Finds what the body of each of the extension's InstagramMedia bridges calls, and answers the
 * step that writes them: the argument cast to Instagram's type and handed to the getter that reads
 * the field, found by [pandoGetter] or, for the media's id, by its kept name. Everything is found
 * here, so a build where one is missing stops the patch naming [patch] before anything changes.
 *
 * Each body uses its parameter register alone, so the stub's own register count doesn't matter,
 * and goes in first, ahead of the stub's own `return null`, which is then never reached.
 */
internal fun mediaBridges(patch: String): () -> Unit {
    val videoVersions = pandoGetter(patch, MEDIA, "video_versions", "Ljava/util/List;")
    val dashManifest = pandoGetter(patch, MEDIA, "video_dash_manifest", "Ljava/lang/String;")
    val owner = pandoGetter(patch, MEDIA, "user", USER)
    val takenAt = pandoGetter(patch, MEDIA, "taken_at", "Ljava/lang/Long;")
    val username = pandoGetter(patch, USER, "username", "Ljava/lang/String;")
    val mediaId = mediaIdGetter() ?: throw PatchException("$patch: $MEDIA has no id getter")
    // A version comes as either of Instagram's two classes, so it's read through their interface,
    // by the name the tree-backed class gives each getter.
    fun version(field: String, returns: String) = throughInterface(patch, VIDEO_VERSION, PANDO_VIDEO_VERSION, field, returns)

    return bridgeWriter(patch, listOf(
        Bridge("videoVersions", MEDIA, virtual(videoVersions)),
        Bridge("dashManifest", MEDIA, virtual(dashManifest)),
        Bridge("mediaId", MEDIA, virtual(mediaId)),
        Bridge("owner", MEDIA, virtual(owner)),
        Bridge("takenAt", MEDIA, virtual(takenAt)),
        Bridge("username", USER, virtual(username)),
        Bridge("versionUrl", VIDEO_VERSION, version("url", "Ljava/lang/String;")),
        Bridge("versionWidth", VIDEO_VERSION, version("width", "Ljava/lang/Integer;")),
        Bridge("versionHeight", VIDEO_VERSION, version("height", "Ljava/lang/Integer;")),
    ))
}

/**
 * The same for a picture's bridges: a Media's sizes, the candidates among them, and each
 * candidate's address and size, read through the interface every candidate implements.
 */
internal fun imageBridges(patch: String): () -> Unit {
    val versions = pandoGetter(patch, MEDIA, "image_versions2", IMAGE_INFO)
    val candidates = throughInterface(patch, IMAGE_INFO, PANDO_IMAGE_INFO, "candidates", "Ljava/util/List;")
    val candidate = anInterface(patch, IMAGE_URL).methods
    fun kept(name: String, returns: String): String {
        if (candidate.none { it.name == name && it.parameterTypes.isEmpty() && it.returnType == returns }) {
            throw PatchException("$patch: $IMAGE_URL has no $name()$returns")
        }
        return "invoke-interface {p0}, $IMAGE_URL->$name()$returns"
    }
    return bridgeWriter(patch, listOf(
        Bridge("imageVersions", MEDIA, virtual(versions)),
        Bridge("imageCandidates", IMAGE_INFO, candidates),
        Bridge("candidateUrl", IMAGE_URL, kept("getUrl", "Ljava/lang/String;")),
        Bridge("candidateWidth", IMAGE_URL, kept("getWidth", "I"), primitive = true),
        Bridge("candidateHeight", IMAGE_URL, kept("getHeight", "I"), primitive = true),
    ))
}

/**
 * A picture's other stills, `additional_candidates`: the video's first frame, its IGTV first frame
 * and its smart frame, each one more size of a picture, and the tree-backed class that reads them.
 */
internal const val ADDITIONAL_CANDIDATES = "Lcom/instagram/model/mediasize/AdditionalCandidates;"
internal const val PANDO_ADDITIONAL_CANDIDATES = "Lcom/instagram/model/mediasize/ImmutablePandoAdditionalCandidates;"
private const val ADDITIONAL_IMAGE_URL = "Lcom/instagram/model/mediasize/ExtendedImageUrl;"

/**
 * The same for the other stills a picture's sizes carry, which Download cover reads besides the
 * candidates: the sizes' `additional_candidates` and its three entries, each read as a candidate
 * through the bridges [imageBridges] writes. The candidates of a reel often hold one size while
 * these hold a larger one, and only Download cover reads them, so a build where any can't be told
 * answers null, after the patch log says why, and the cover saves from the candidates alone.
 */
internal fun coverBridges(patch: String): (() -> Unit)? = try {
    fun frame(field: String) = throughInterface(patch, ADDITIONAL_CANDIDATES, PANDO_ADDITIONAL_CANDIDATES, field, ADDITIONAL_IMAGE_URL)
    bridgeWriter(patch, listOf(
        Bridge("additionalCandidates", IMAGE_INFO, throughInterface(patch, IMAGE_INFO, PANDO_IMAGE_INFO, "additional_candidates", ADDITIONAL_CANDIDATES)),
        Bridge("firstFrame", ADDITIONAL_CANDIDATES, frame("first_frame")),
        Bridge("igtvFirstFrame", ADDITIONAL_CANDIDATES, frame("igtv_first_frame")),
        Bridge("smartFrame", ADDITIONAL_CANDIDATES, frame("smart_frame")),
    ))
} catch (unknown: PatchException) {
    patchLog.info("${unknown.message}. $patch goes in saving a cover from the candidates alone.")
    null
}

/**
 * The same for an account's picture: the one its profile shows, read as a picture's candidate, and
 * its full size, read through the interface both of Instagram's classes for it implement, whose
 * getters keep their names. The account's username names the save, and it and the account's bio
 * are what Copy username and Copy bio copy. Only Copy bio reads the bio, so a build where its
 * getter can't be told leaves that bridge answering null, after the patch log says why, and the
 * patch goes in without Copy bio. The account's name shows under its username on the Saved
 * profiles page and is what Copy full name copies (#912), so a build where its getter can't be told
 * goes in with the name left off and without Copy full name.
 */
internal fun profilePictureBridges(patch: String): () -> Unit {
    val shown = pandoGetter(patch, USER, "profile_pic_url", IMAGE_URL)
    val full = pandoGetter(patch, USER, "hd_profile_pic_url_info", PROFILE_PICTURE_INFO)
    val username = pandoGetter(patch, USER, "username", "Ljava/lang/String;")
    val biography = try {
        pandoGetter(patch, USER, "biography", "Ljava/lang/String;")
    } catch (unknown: PatchException) {
        patchLog.info("${unknown.message}. $patch goes in without Copy bio.")
        null
    }
    val fullName = try {
        pandoGetter(patch, USER, "full_name", "Ljava/lang/String;")
    } catch (unknown: PatchException) {
        patchLog.info("${unknown.message}. $patch goes in without Copy full name or names on the Saved profiles page.")
        null
    }
    return bridgeWriter(patch, listOfNotNull(
        Bridge("profilePicture", USER, virtual(shown)),
        Bridge("fullSizeProfilePicture", USER, virtual(full)),
        Bridge("username", USER, virtual(username)),
        biography?.let { Bridge("biography", USER, virtual(it)) },
        fullName?.let { Bridge("fullName", USER, virtual(it)) },
        Bridge("profilePictureUrl", PROFILE_PICTURE_INFO, kept(patch, PROFILE_PICTURE_INFO, "getUrl", "Ljava/lang/String;")),
        Bridge("profilePictureWidth", PROFILE_PICTURE_INFO, kept(patch, PROFILE_PICTURE_INFO, "getWidth", "I"), primitive = true),
        Bridge("profilePictureHeight", PROFILE_PICTURE_INFO, kept(patch, PROFILE_PICTURE_INFO, "getHeight", "I"), primitive = true),
        Bridge("candidateUrl", IMAGE_URL, kept(patch, IMAGE_URL, "getUrl", "Ljava/lang/String;")),
        Bridge("candidateWidth", IMAGE_URL, kept(patch, IMAGE_URL, "getWidth", "I"), primitive = true),
        Bridge("candidateHeight", IMAGE_URL, kept(patch, IMAGE_URL, "getHeight", "I"), primitive = true),
    ))
}

/**
 * The same for an account in a list: its username and the address of the picture its profile
 * shows, and nothing a profile's own patches read besides, so a build where the full size picture
 * or the bio moved doesn't stop a patch that only lists accounts.
 */
internal fun accountBridges(patch: String): () -> Unit {
    val shown = pandoGetter(patch, USER, "profile_pic_url", IMAGE_URL)
    val username = pandoGetter(patch, USER, "username", "Ljava/lang/String;")
    return bridgeWriter(patch, listOf(
        Bridge("profilePicture", USER, virtual(shown)),
        Bridge("username", USER, virtual(username)),
        Bridge("candidateUrl", IMAGE_URL, kept(patch, IMAGE_URL, "getUrl", "Ljava/lang/String;")),
    ))
}

/** A call through [type]'s getter [name], which keeps its name, after checking the interface has it. */
private fun kept(patch: String, type: String, name: String, returns: String): String {
    if (anInterface(patch, type).methods.none { it.name == name && it.parameterTypes.isEmpty() && it.returnType == returns }) {
        throw PatchException("$patch: $type has no $name()$returns")
    }
    return "invoke-interface {p0}, $type->$name()$returns"
}

/**
 * The same for the pages Instagram's feed photo picker takes a Media's sizes from, which may be a
 * carousel page's rather than the post's own: its two lists of pages, [pages], off Media's [holder].
 */
internal fun pickerPagesBridge(patch: String, holder: FieldReference, pages: List<FieldReference>): () -> Unit =
    bridgeWriter(patch, listOf("pickerPages", "pickerOtherPages").zip(pages).map { (stub, list) ->
        Bridge(stub, MEDIA, virtual(holderGetter(MEDIA, stub, holder, list)))
    })

/**
 * The same for a post's caption, for Details' Copy caption: Media's `caption`, which is a comment,
 * and that comment's `text`, read through the comment's interface by the name its tree-backed class
 * gives the getter, as a comment's own text is. Media's getter is the one taking nothing that holds
 * the key's hash, since the comment's type has no kept name. Only Copy caption needs them, so a
 * build where either can't be told answers null, after the patch log says why and what [without]
 * leaves out, and Details goes in without it. Hide reels by caption words reads the same two.
 */
internal fun captionBridges(
    patch: String,
    without: String = "Details goes in without Copy caption",
): (() -> Unit)? = try {
    val key = "caption".hashCode()
    val captions = classDefBy(MEDIA).methods.filter { method ->
        method.parameterTypes.isEmpty() && method.returnType.startsWith("L") && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.implementation?.instructions?.any { it.loadsLiteral(key) } == true
    }
    // 460 keeps the caption in Media's holder (heldField), with no getter holding the key's hash (LX/06xt on 386614099).
    val caption = captions.singleOrNull() ?: heldGetter(MEDIA, "caption").takeIf { captions.isEmpty() } ?: throw PatchException(
        "$patch: expected one getter on $MEDIA for caption, found " +
            if (captions.isEmpty()) "none" else captions.joinToString { it.name },
    )
    val comment = caption.returnType
    anInterface(patch, comment)
    val textKey = "text".hashCode()
    // Only the classes loading the key's hash are read, through the literal index, not every class.
    val trees = classesLoading(textKey.toLong()).filter { type ->
        comment in type.interfaces && type.methods.any { method ->
            method.parameterTypes.isEmpty() && method.returnType == "Ljava/lang/String;" &&
                method.implementation?.instructions?.any { it.loadsLiteral(textKey) } == true
        }
    }
    val tree = trees.singleOrNull() ?: throw PatchException(
        "$patch: expected one tree-backed $comment reading its text, found " +
            if (trees.isEmpty()) "none" else trees.joinToString { it.type },
    )
    bridgeWriter(patch, listOf(
        Bridge("caption", MEDIA, virtual(caption)),
        Bridge("captionText", comment, throughInterface(patch, comment, tree.type, "text", "Ljava/lang/String;")),
    ))
} catch (unknown: PatchException) {
    patchLog.info("${unknown.message}. $without.")
    null
}

/**
 * The same for who posted a Media: its `user` and that user's `username`, for the @names in Hide
 * reels by caption words' list (#807). A build where either can't be told answers null, after the
 * patch log says why and what [without] leaves out, and the patch goes in without them.
 */
internal fun authorBridges(patch: String, without: String): (() -> Unit)? = try {
    val owner = pandoGetter(patch, MEDIA, "user", USER)
    val username = pandoGetter(patch, USER, "username", "Ljava/lang/String;")
    bridgeWriter(patch, listOf(
        Bridge("owner", MEDIA, virtual(owner)),
        Bridge("username", USER, virtual(username)),
    ))
} catch (unknown: PatchException) {
    patchLog.info("${unknown.message}. $without.")
    null
}

/** The same for an account's username alone, for a save named after an account found elsewhere. */
internal fun usernameBridge(patch: String): () -> Unit {
    val username = pandoGetter(patch, USER, "username", "Ljava/lang/String;")
    return bridgeWriter(patch, listOf(Bridge("username", USER, virtual(username))))
}

/**
 * The same for a carousel's pages, `carousel_media`, which Save all reads in the feed and the Reels
 * viewer's Download saves, since a carousel's own picture there is its first page's (#78).
 */
internal fun carouselBridge(patch: String): () -> Unit {
    val pages = pandoGetter(patch, MEDIA, "carousel_media", "Ljava/util/List;")
    return bridgeWriter(patch, listOf(Bridge("carouselMedia", MEDIA, virtual(pages))))
}

/**
 * The same for whether a story is a photo with music, which Instagram serves as a video: the flag
 * only some uploads set, and `original_media_type`, the type the story was posted as, which
 * Instagram's own story viewer reads to tell such a video from a filmed one (#98).
 */
internal fun storyMusicBridges(patch: String): () -> Unit {
    val photoWithMusic = pandoGetter(patch, MEDIA, "is_story_image_with_music", "Ljava/lang/Boolean;")
    val postedAs = pandoGetter(patch, MEDIA, "original_media_type", "Ljava/lang/Integer;")
    return bridgeWriter(patch, listOf(
        Bridge("storyImageWithMusic", MEDIA, virtual(photoWithMusic)),
        Bridge("originalMediaType", MEDIA, virtual(postedAs)),
    ))
}

/**
 * The same for a story's `accessibility_caption`, Instagram's description of what a photo shows,
 * which quotes the words it read in the picture. Copy text in the story menu copies those (#789).
 */
internal fun altTextBridge(patch: String): () -> Unit {
    val altText = pandoGetter(patch, MEDIA, "accessibility_caption", "Ljava/lang/String;")
    return bridgeWriter(patch, listOf(Bridge("accessibilityCaption", MEDIA, virtual(altText))))
}

/** What a story's link sticker opens, a schema whose getter of the address keeps its name. */
internal const val STORY_LINK_INFO = "Lcom/instagram/api/schemas/StoryLinkInfoDictIntf;"

/**
 * The same for the links a story carries, for Links in the story menu: Media's `story_link_stickers`,
 * each sticker's link and that link's address. No 460 build keeps a getter of the list: Media's
 * refresh copies it into the holder, so this reads it through the getter [heldGetter] writes. The
 * sticker's type is the one that refresh's case names with a const-class (LX/06xt;->A09 naming
 * LX/0UOP; on 386614099, LX/0Mja; on 386614098, LX/0MUz; on 386614100, LX/0MfV; on 386614101), and
 * it implements one public interface with one getter answering [STORY_LINK_INFO], which both the
 * tree-backed and the parsed sticker answer. The link's `getUrl` keeps its name.
 */
internal fun storyLinkBridges(patch: String): () -> Unit {
    val stickers = pandoGetter(patch, MEDIA, "story_link_stickers", "Ljava/util/List;")
    val held = heldField(MEDIA, "story_link_stickers")?.takeIf { stickers.name.startsWith(HELD_GETTER_PREFIX) }
        ?: throw PatchException("$patch: expected $MEDIA to hold story_link_stickers, found the getter ${stickers.name}")
    val types = held.refresh.implementation!!.instructions.toList().subList(held.keyIndex, held.writeIndex)
        .filter { it.opcode == Opcode.CONST_CLASS }
        .map { ((it as ReferenceInstruction).reference as TypeReference).type }.distinct()
    val sticker = types.singleOrNull()
        ?: throw PatchException("$patch: expected $MEDIA's refresh to name one type of link sticker for story_link_stickers, found ${types.size}")
    val holders = classDefBy(sticker).interfaces.mapNotNull { name ->
        val declared = classDefByOrNull(name)?.takeIf { AccessFlags.INTERFACE.isSet(it.accessFlags) } ?: return@mapNotNull null
        declared.methods.filter {
            it.parameterTypes.isEmpty() && it.returnType == STORY_LINK_INFO && AccessFlags.ABSTRACT.isSet(it.accessFlags)
        }.singleOrNull()?.let { declared to it }
    }
    val (shared, link) = holders.singleOrNull()
        ?: throw PatchException("$patch: expected one interface of $sticker with one getter of its link, found ${holders.size}")
    if (!AccessFlags.PUBLIC.isSet(shared.accessFlags)) throw PatchException("$patch: ${shared.type} isn't public")
    return bridgeWriter(patch, listOf(
        Bridge("storyLinkStickers", MEDIA, virtual(stickers)),
        Bridge("storyLinkInfo", shared.type, "invoke-interface {p0}, ${shared.type}->${link.name}()$STORY_LINK_INFO"),
        Bridge("storyLinkUrl", STORY_LINK_INFO, kept(patch, STORY_LINK_INFO, "getUrl", "Ljava/lang/String;")),
    ))
}

/**
 * The same for a post's `media_type`, which Find the reel you came from reads to tell a photo reel,
 * a photo or carousel played in Reels, from a video one (#225).
 */
internal fun mediaTypeBridge(patch: String): () -> Unit {
    val type = pandoGetter(patch, MEDIA, "media_type", "Ljava/lang/Integer;")
    return bridgeWriter(patch, listOf(Bridge("mediaType", MEDIA, virtual(type))))
}

/**
 * The same for a post's `video_subtitles_uri`, the address of its caption file, which Transcript in
 * the reel menu looks a reel's loaded captions up by (#993).
 */
internal fun subtitlesUriBridge(patch: String): () -> Unit {
    val uri = pandoGetter(patch, MEDIA, "video_subtitles_uri", "Ljava/lang/String;")
    return bridgeWriter(patch, listOf(Bridge("subtitlesUri", MEDIA, virtual(uri))))
}

/**
 * The same for what Hide wide videos in Explore reads of a post in the Explore grid (#985): its
 * `media_type`, the `original_width` and `original_height` it was posted at, its `product_type`
 * (clips for a reel), the `longform_title` only long videos carry and its `video_duration`.
 */
internal fun exploreMediaBridges(patch: String): () -> Unit {
    val type = pandoGetter(patch, MEDIA, "media_type", "Ljava/lang/Integer;")
    val width = pandoGetter(patch, MEDIA, "original_width", "Ljava/lang/Integer;")
    val height = pandoGetter(patch, MEDIA, "original_height", "Ljava/lang/Integer;")
    val product = pandoGetter(patch, MEDIA, "product_type", "Ljava/lang/String;")
    val title = pandoGetter(patch, MEDIA, "longform_title", "Ljava/lang/String;")
    val duration = pandoGetter(patch, MEDIA, "video_duration", "Ljava/lang/Double;")
    return bridgeWriter(patch, listOf(
        Bridge("mediaType", MEDIA, virtual(type)),
        Bridge("originalWidth", MEDIA, virtual(width)),
        Bridge("originalHeight", MEDIA, virtual(height)),
        Bridge("productType", MEDIA, virtual(product)),
        Bridge("longformTitle", MEDIA, virtual(title)),
        Bridge("videoDuration", MEDIA, virtual(duration)),
    ))
}

/**
 * The same for whether a reel is on trial, which Find the reel you came from reads to skip a trial
 * reel, one kept off its poster's profile (#225). No 460 build's Media reads an `is_active_trial`
 * flag: each keeps a [TRIAL_KEY] dict in its holder, so the patch writes Media a getter that answers
 * it from the dict's status ([activeTrialGetter]); it goes in with the bridge's body, not before.
 */
internal fun activeTrialBridge(patch: String): () -> Unit {
    val getter = activeTrialGetter(patch)
    val write = bridgeWriter(patch, listOf(Bridge("activeTrial", MEDIA, virtual(getter))))
    return {
        val media = mutableClassDefBy(MEDIA).methods
        if (media.none { it.name == getter.name && it.parameterTypes.isEmpty() }) media.add(getter.toMutable())
        write()
    }
}

/** The key Media keeps a reel's trial under, a [TRIAL_DICT] (09a3.A0Z, read by 06xt.A09, on 386614099). */
internal const val TRIAL_KEY = "clips_trial"

/** A reel's trial and the tree-backed class reading it, which keep their names. */
internal const val TRIAL_DICT = "Lcom/instagram/api/schemas/ClipsTrialDict;"
internal const val PANDO_TRIAL_DICT = "Lcom/instagram/api/schemas/ImmutablePandoClipsTrialDict;"

/** What the server calls a trial that's still running, the status [activeTrialGetter] answers true for. */
internal const val TRIAL_ACTIVE = "active"

/** What [activeTrialGetter] names the getter it writes on Media. */
internal const val ACTIVE_TRIAL_GETTER = "${HELD_GETTER_PREFIX}is_active_trial"

/**
 * A getter for Media answering `is_active_trial` from the [TRIAL_KEY] dict its holder keeps: null
 * with no dict, true when the dict's status is the constant its enum builds with [TRIAL_ACTIVE], and
 * false for any other (graduated, or one this build doesn't know). The status getter is the one
 * [PANDO_TRIAL_DICT] reads by the hash of `status`, which [TRIAL_DICT] declares. On 386614099
 * Media 06xt keeps the dict in 09a3.A0Z, DXd() answers its status and 0UGX.A03 is the active one.
 * Fails naming [patch] when the dict, its status getter or that constant can't be told.
 */
private fun activeTrialGetter(patch: String): Method {
    val held = heldField(MEDIA, TRIAL_KEY) ?: throw PatchException("$patch: $MEDIA keeps no $TRIAL_KEY")
    if (held.value.type != TRIAL_DICT) throw PatchException("$patch: $MEDIA keeps $TRIAL_KEY as ${held.value.type}, not $TRIAL_DICT")
    val key = "status".hashCode()
    val pando = classDefByOrNull(PANDO_TRIAL_DICT) ?: throw PatchException("$patch: no $PANDO_TRIAL_DICT")
    val statuses = pando.methods.filter { method ->
        method.parameterTypes.isEmpty() && method.returnType.startsWith("L") && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.implementation?.instructions?.any { it.loadsLiteral(key) } == true
    }
    val status = statuses.singleOrNull() ?: throw PatchException(
        "$patch: expected one getter on $PANDO_TRIAL_DICT for status, found " + if (statuses.isEmpty()) "none" else statuses.joinToString { it.name },
    )
    if (anInterface(patch, TRIAL_DICT).methods.none { it.name == status.name && it.parameterTypes.isEmpty() && it.returnType == status.returnType }) {
        throw PatchException("$patch: $TRIAL_DICT doesn't declare ${status.name}, the getter for status")
    }
    val active = activeConstant(patch, status.returnType)
    val getter = MutableMethod(
        ImmutableMethod(MEDIA, ACTIVE_TRIAL_GETTER, emptyList(), "Ljava/lang/Boolean;", AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
            null, null, ImmutableMethodImplementation(3, emptyList(), null, null)),
    )
    getter.addInstructions(
        0,
        """
            iget-object v0, p0, ${held.holder}
            if-eqz v0, :none
            iget-object v0, v0, ${held.value}
            if-eqz v0, :none
            invoke-interface { v0 }, $TRIAL_DICT->${status.name}()${status.returnType}
            move-result-object v0
            sget-object v1, $active
            if-ne v0, v1, :other
            sget-object v0, Ljava/lang/Boolean;->TRUE:Ljava/lang/Boolean;
            return-object v0
            :other
            sget-object v0, Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;
            return-object v0
            :none
            const/4 v0, 0x0
            return-object v0
        """,
    )
    patchLog.fine("is_active_trial of $MEDIA read from ${held.holder.name}.${held.value.name}'s ${status.name}() against $active")
    return ImmutableMethod.of(getter)
}

/**
 * The constant of the enum [type] whose static initializer builds it with [TRIAL_ACTIVE] among its
 * constructor's arguments and stores it in one of the enum's own fields. None or several fail.
 */
private fun activeConstant(patch: String, type: String): FieldReference {
    val code = classDefByOrNull(type)?.methods?.singleOrNull { it.name == "<clinit>" }?.implementation?.instructions?.toList()
        ?: throw PatchException("$patch: the trial status $type has no static initializer")
    val strings = HashMap<Int, String>()
    val built = HashSet<Int>()
    val found = mutableListOf<FieldReference>()
    for (step in code) {
        val reference = (step as? ReferenceInstruction)?.reference
        when {
            step.opcode == Opcode.CONST_STRING || step.opcode == Opcode.CONST_STRING_JUMBO -> {
                val register = (step as OneRegisterInstruction).registerA
                built -= register
                strings[register] = (reference as StringReference).string
            }
            reference is MethodReference && reference.definingClass == type && reference.name == "<init>" -> {
                val registers = step.invokedRegisters()
                if (registers.drop(1).any { strings[it] == TRIAL_ACTIVE }) built += registers.first()
            }
            step.opcode == Opcode.SPUT_OBJECT && reference is FieldReference && reference.definingClass == type && reference.type == type -> {
                if ((step as OneRegisterInstruction).registerA in built) found += reference
            }
            step.opcode.setsRegister() && step is OneRegisterInstruction -> {
                strings -= step.registerA
                built -= step.registerA
            }
        }
    }
    return found.singleOrNull() ?: throw PatchException(
        "$patch: expected one constant of $type built with \"$TRIAL_ACTIVE\", found " + if (found.isEmpty()) "none" else found.joinToString { it.name },
    )
}

/** The registers an invoke hands its method, in order. */
private fun com.android.tools.smali.dexlib2.iface.instruction.Instruction.invokedRegisters(): List<Int> = when (this) {
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}

/** A post's music, the track it comes from, and the part of the track the post plays. All keep their names. */
internal const val MUSIC_INFO = "Lcom/instagram/api/schemas/MusicInfo;"
internal const val PANDO_MUSIC_INFO = "Lcom/instagram/api/schemas/ImmutablePandoMusicInfo;"
internal const val TRACK_DATA = "Lcom/instagram/api/schemas/TrackData;"
internal const val PANDO_TRACK_DATA = "Lcom/instagram/api/schemas/ImmutablePandoTrackData;"
// The music's getter for music_consumption_info answers this interface, which keeps the start and
// length getters.
internal const val MUSIC_CONSUMPTION = "Lcom/instagram/api/schemas/MusicConsumptionInfoDict;"
internal const val PANDO_MUSIC_CONSUMPTION = "Lcom/instagram/api/schemas/ImmutablePandoMusicConsumptionInfoDict;"

/**
 * The same for a post's music (#71): where a photo post keeps it (`music_metadata`) or a reel does
 * (`clips_metadata`), the track's addresses, and the part of the track the post plays. Each of
 * the two metadata types is an interface of Instagram's whose one getter answering the music
 * reads it, and the bridge calls that getter.
 */
internal fun musicBridges(patch: String): () -> Unit {
    val (metadata, metadataMusic) = holder(patch, "music_metadata", MUSIC_INFO)
    val (clips, clipsMusic) = holder(patch, "clips_metadata", MUSIC_INFO)
    fun music(field: String, returns: String) = throughInterface(patch, MUSIC_INFO, PANDO_MUSIC_INFO, field, returns)
    fun track(field: String) = throughInterface(patch, TRACK_DATA, PANDO_TRACK_DATA, field, "Ljava/lang/String;")
    fun part(field: String) = throughInterface(patch, MUSIC_CONSUMPTION, PANDO_MUSIC_CONSUMPTION, field, "Ljava/lang/Integer;")

    return bridgeWriter(patch, listOf(
        Bridge("musicMetadata", MEDIA, virtual(metadata)),
        Bridge("metadataMusic", metadata.returnType, metadataMusic),
        Bridge("clipsMetadata", MEDIA, virtual(clips)),
        Bridge("clipsMusic", clips.returnType, clipsMusic),
        Bridge("musicTrack", MUSIC_INFO, music("music_asset_info", TRACK_DATA)),
        Bridge("musicConsumption", MUSIC_INFO, music("music_consumption_info", MUSIC_CONSUMPTION)),
        Bridge("trackUrl", TRACK_DATA, track("progressive_download_url")),
        Bridge("trackFastStartUrl", TRACK_DATA, track("fast_start_progressive_download_url")),
        Bridge("musicStartMs", MUSIC_CONSUMPTION, part("audio_asset_start_time_in_ms")),
        Bridge("musicLengthMs", MUSIC_CONSUMPTION, part("overlap_duration_in_ms")),
    ))
}

/**
 * A music sticker's song in the story editor: Instagram's interface for it, which the sticker's model holds, and
 * the tree-backed class implementing it. Both keep their names.
 */
internal const val FLATTENED_MUSIC_INFO = "Lcom/instagram/api/schemas/FlattenedMusicInfoIntf;"
internal const val PANDO_FLATTENED_MUSIC_INFO = "Lcom/instagram/api/schemas/ImmutablePandoFlattenedMusicInfo;"

/**
 * The same for the song a music sticker carries, for Save stories with their song (#1112): its two progressive
 * addresses, where the picked clip starts and how long it plays. The interface declares each getter.
 */
internal fun stickerMusicBridges(patch: String): () -> Unit {
    fun song(field: String, returns: String) =
        throughInterface(patch, FLATTENED_MUSIC_INFO, PANDO_FLATTENED_MUSIC_INFO, field, returns)
    return bridgeWriter(patch, listOf(
        Bridge("stickerMusicUrl", FLATTENED_MUSIC_INFO, song("progressive_download_url", "Ljava/lang/String;")),
        Bridge("stickerMusicFastStartUrl", FLATTENED_MUSIC_INFO, song("fast_start_progressive_download_url", "Ljava/lang/String;")),
        Bridge("stickerMusicStartMs", FLATTENED_MUSIC_INFO, song("audio_asset_start_time_in_ms", "Ljava/lang/Integer;")),
        Bridge("stickerMusicLengthMs", FLATTENED_MUSIC_INFO, song("overlap_duration_in_ms", "Ljava/lang/Integer;")),
    ))
}

/** A reel's own sound, the audio recorded with it, which keeps its name, and the tree-backed class reading it. */
internal const val ORIGINAL_SOUND = "Lcom/instagram/api/schemas/OriginalSoundDataIntf;"
internal const val PANDO_ORIGINAL_SOUND = "Lcom/instagram/api/schemas/ImmutablePandoOriginalSoundData;"

/**
 * The same for which sound a reel uses, which Hide reels by sound reads (#191): a track's
 * `audio_asset_id`, `title` and `display_artist`, or for a reel with its own sound, the
 * `original_sound_info` its `clips_metadata` holds and that sound's `audio_asset_id` and
 * `original_audio_title`. The music's three bridges are the ones [musicBridges] writes, and either
 * writes them first.
 */
internal fun soundBridges(patch: String): () -> Unit {
    val (clips, clipsMusic) = holder(patch, "clips_metadata", MUSIC_INFO)
    val (_, originalSound) = holder(patch, "clips_metadata", ORIGINAL_SOUND)
    fun track(field: String) = throughInterface(patch, TRACK_DATA, PANDO_TRACK_DATA, field, "Ljava/lang/String;")
    fun sound(field: String) = throughInterface(patch, ORIGINAL_SOUND, PANDO_ORIGINAL_SOUND, field, "Ljava/lang/String;")

    return bridgeWriter(patch, listOf(
        Bridge("clipsMetadata", MEDIA, virtual(clips)),
        Bridge("clipsMusic", clips.returnType, clipsMusic),
        Bridge("musicTrack", MUSIC_INFO, throughInterface(patch, MUSIC_INFO, PANDO_MUSIC_INFO, "music_asset_info", TRACK_DATA)),
        Bridge("originalSound", clips.returnType, originalSound),
        Bridge("trackAudioId", TRACK_DATA, track("audio_asset_id")),
        Bridge("trackTitle", TRACK_DATA, track("title")),
        Bridge("trackArtist", TRACK_DATA, track("display_artist")),
        Bridge("originalSoundAudioId", ORIGINAL_SOUND, sound("audio_asset_id")),
        Bridge("originalSoundTitle", ORIGINAL_SOUND, sound("original_audio_title")),
    ))
}

/**
 * Media's getter for [field], one of its metadata objects, and the call reading [returns] from it:
 * the metadata's type is an interface of Instagram's whose one getter answering [returns] reads it.
 */
private fun holder(patch: String, field: String, returns: String): Pair<Method, String> {
    val key = field.hashCode()
    val getters = classDefBy(MEDIA).methods.filter { method ->
        method.parameterTypes.isEmpty() && method.returnType.startsWith("L") && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.implementation?.instructions?.any { it.loadsLiteral(key) } == true
    }
    // 460 keeps the metadata in Media's holder object (heldGetter writes the getter there), as it does caption on LX/06xt (386614099).
    val getter = getters.singleOrNull() ?: heldGetter(MEDIA, field).takeIf { getters.isEmpty() } ?: throw PatchException(
        "$patch: expected one getter on $MEDIA answering an object for $field, found " +
            if (getters.isEmpty()) "none" else getters.joinToString { it.name },
    )
    val reads = anInterface(patch, getter.returnType).methods.filter {
        it.parameterTypes.isEmpty() && it.returnType == returns && !AccessFlags.STATIC.isSet(it.accessFlags)
    }
    val read = reads.singleOrNull() ?: throw PatchException(
        "$patch: expected one getter of $returns on ${getter.returnType}, the type of $field, found ${reads.size}",
    )
    return getter to "invoke-interface {p0}, ${getter.returnType}->${read.name}()$returns"
}

private fun virtual(getter: Method) = "invoke-virtual {p0}, ${getter.definingClass}->${getter.name}()${getter.returnType}"

/**
 * The call to the getter for [field] through [type], an interface, by the name [pando], the
 * tree-backed class implementing it, gives the getter. The interface must declare it.
 */
internal fun throughInterface(patch: String, type: String, pando: String, field: String, returns: String): String {
    val getter = pandoGetter(patch, pando, field, returns)
    if (anInterface(patch, type).methods.none { it.name == getter.name && it.parameterTypes.isEmpty() && it.returnType == returns }) {
        throw PatchException("$patch: $type doesn't declare ${getter.name}, the getter for $field")
    }
    return "invoke-interface {p0}, $type->${getter.name}()$returns"
}

/** The class [type], which the bridges call through invoke-interface, so it has to be an interface. */
private fun anInterface(patch: String, type: String) = classDefBy(type).also {
    if (!AccessFlags.INTERFACE.isSet(it.accessFlags)) throw PatchException("$patch: $type is no longer an interface")
}

/**
 * Finds each bridge's stub, and answers the step that writes its body. A stub another patch has
 * written already, since two patches share the video's bridges, is left as it is.
 */
private fun bridgeWriter(patch: String, bridges: List<Bridge>): () -> Unit {
    val stubs = mutableClassDefBy(INSTAGRAM_MEDIA).methods
    val found = bridges.associateWith { bridge ->
        stubs.singleOrNull {
            it.name == bridge.name && AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;")
        } ?: throw PatchException("$patch: $INSTAGRAM_MEDIA has no static ${bridge.name}(Object)")
    }
    return {
        found.forEach { (bridge, stub) ->
            if (stub.implementation!!.instructions.first().opcode == Opcode.CHECK_CAST) return@forEach
            stub.addInstructions(
                0,
                if (bridge.primitive) {
                    """
                        check-cast p0, ${bridge.receiver}
                        ${bridge.call}
                        move-result p0
                        return p0
                    """
                } else {
                    """
                        check-cast p0, ${bridge.receiver}
                        ${bridge.call}
                        move-result-object p0
                        return-object p0
                    """
                },
            )
        }
    }
}
