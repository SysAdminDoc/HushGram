/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.story

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.download.throughInterface
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

/** The extension's stubs Highlight cover and details reads a highlight through (#1035). */
internal const val STORY_HIGHLIGHT_READER = "$EXTENSION_PACKAGE/stories/StoryHighlightReader;"

/** What Instagram sent for a reel, which keeps its name, and the tree-backed class that reads it. */
internal const val HIGHLIGHT_RESPONSE = "Lcom/instagram/model/reels/ReelResponseItemIntf;"
internal const val PANDO_HIGHLIGHT_RESPONSE = "Lcom/instagram/model/reels/ImmutablePandoReelResponseItem;"

/** A highlight's cover, and one of its sizes, whose getters keep their names. */
internal const val HIGHLIGHT_COVER = "Lcom/instagram/api/schemas/ReelCoverMediaClientDictIntf;"
internal const val PANDO_HIGHLIGHT_COVER = "Lcom/instagram/api/schemas/ImmutablePandoReelCoverMediaClientDict;"
internal const val HIGHLIGHT_COVER_SIZE = "Lcom/instagram/api/schemas/ReelCoverMediaImageVersionClientDictIntf;"

private const val HIGHLIGHT_PATCH = "Download any story"
private const val HIGHLIGHT_OBJECT = "Ljava/lang/Object;"
private const val HIGHLIGHT_STRING = "Ljava/lang/String;"
private const val HIGHLIGHT_INTEGER = "Ljava/lang/Integer;"
private const val HIGHLIGHT_LONG = "Ljava/lang/Long;"

/**
 * One stub of [STORY_HIGHLIGHT_READER]: its [name] and what it answers, and the read its body makes
 * on its argument cast to [receiver].
 */
internal class HighlightRead(val name: String, val returns: String, val receiver: String, val read: String) {
    /** The stub's body, which uses its parameter register alone and goes in ahead of the stub's own return. */
    fun body(): String = when {
        read.startsWith("iget-object") -> "check-cast p0, $receiver\n$read\nreturn-object p0"
        returns == "I" -> "check-cast p0, $receiver\n$read\nmove-result p0\nreturn p0"
        else -> "check-cast p0, $receiver\n$read\nmove-result-object p0\nreturn-object p0"
    }
}

/**
 * The step that fills [STORY_HIGHLIGHT_READER] for Highlight cover and details (#1035), or null on
 * a build where something it reads can't be told, after the patch log says why. Only that switch
 * needs it, so the rest of the patch goes in either way, and the Download button's list stays as it
 * was on a highlight.
 */
internal fun BytecodePatchContext.findHighlightReads(reelClass: String): (() -> Unit)? = try {
    highlightReads(reelClass)
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. Download any story goes in without Highlight cover and details.")
    null
}

/**
 * Everything Highlight cover and details reads, found before anything changes: the one field of
 * [reelClass], the viewer's model of the reel on screen, holding what Instagram sent for the reel,
 * then the cover, its two sizes, and the count and dates, each read through the interface Instagram
 * declares it on by the name its tree-backed class gives the getter. Answers the step that writes
 * the stubs.
 */
internal fun BytecodePatchContext.highlightReads(reelClass: String): () -> Unit {
    val fields = classDefBy(reelClass).fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == HIGHLIGHT_RESPONSE }
    val field = fields.singleOrNull()
        ?: throw PatchException("$HIGHLIGHT_PATCH: expected one $HIGHLIGHT_RESPONSE field in $reelClass, the viewer's model of a reel, found ${fields.size}")
    if (!AccessFlags.PUBLIC.isSet(field.accessFlags)) {
        throw PatchException("$HIGHLIGHT_PATCH: $reelClass->${field.name} isn't public, so the extension can't read it")
    }
    // The extension names the first four; the tree-backed classes only give the getters their names.
    listOf(reelClass, HIGHLIGHT_RESPONSE, HIGHLIGHT_COVER, HIGHLIGHT_COVER_SIZE, PANDO_HIGHLIGHT_RESPONSE, PANDO_HIGHLIGHT_COVER)
        .forEachIndexed { at, type ->
            val found = classDefByOrNull(type) ?: throw PatchException("$HIGHLIGHT_PATCH: $type isn't in this build")
            if (at < 4 && !AccessFlags.PUBLIC.isSet(found.accessFlags)) {
                throw PatchException("$HIGHLIGHT_PATCH: $type isn't public, so the extension can't reach it")
            }
        }
    val size = classDefBy(HIGHLIGHT_COVER_SIZE)
    if (!AccessFlags.INTERFACE.isSet(size.accessFlags)) throw PatchException("$HIGHLIGHT_PATCH: $HIGHLIGHT_COVER_SIZE is no longer an interface")
    fun kept(name: String, returns: String): String {
        if (size.methods.none { it.name == name && it.parameterTypes.isEmpty() && it.returnType == returns }) {
            throw PatchException("$HIGHLIGHT_PATCH: $HIGHLIGHT_COVER_SIZE has no $name()$returns")
        }
        return "invoke-interface {p0}, $HIGHLIGHT_COVER_SIZE->$name()$returns"
    }
    fun response(field: String, returns: String) =
        throughInterface(HIGHLIGHT_PATCH, HIGHLIGHT_RESPONSE, PANDO_HIGHLIGHT_RESPONSE, field, returns)
    fun cover(field: String) = throughInterface(HIGHLIGHT_PATCH, HIGHLIGHT_COVER, PANDO_HIGHLIGHT_COVER, field, HIGHLIGHT_COVER_SIZE)

    val reads = listOf(
        HighlightRead("response", HIGHLIGHT_OBJECT, reelClass, "iget-object p0, p0, $reelClass->${field.name}:$HIGHLIGHT_RESPONSE"),
        HighlightRead("cover", HIGHLIGHT_OBJECT, HIGHLIGHT_RESPONSE, response("cover_media", HIGHLIGHT_COVER)),
        HighlightRead("croppedCover", HIGHLIGHT_OBJECT, HIGHLIGHT_COVER, cover("cropped_image_version")),
        HighlightRead("fullCover", HIGHLIGHT_OBJECT, HIGHLIGHT_COVER, cover("full_image_version")),
        HighlightRead("coverUrl", HIGHLIGHT_STRING, HIGHLIGHT_COVER_SIZE, kept("getUrl", HIGHLIGHT_STRING)),
        HighlightRead("coverWidth", "I", HIGHLIGHT_COVER_SIZE, kept("getWidth", "I")),
        HighlightRead("coverHeight", "I", HIGHLIGHT_COVER_SIZE, kept("getHeight", "I")),
        HighlightRead("storyCount", HIGHLIGHT_INTEGER, HIGHLIGHT_RESPONSE, response("media_count", HIGHLIGHT_INTEGER)),
        HighlightRead("madeAt", HIGHLIGHT_INTEGER, HIGHLIGHT_RESPONSE, response("created_at", HIGHLIGHT_INTEGER)),
        HighlightRead("newestAt", HIGHLIGHT_LONG, HIGHLIGHT_RESPONSE, response("latest_reel_media", HIGHLIGHT_LONG)),
    )
    val reader = classDefByOrNull(STORY_HIGHLIGHT_READER)?.let { mutableClassDefBy(STORY_HIGHLIGHT_READER) }
        ?: throw PatchException("$HIGHLIGHT_PATCH: $STORY_HIGHLIGHT_READER isn't in the extension")
    val stubs = reads.associateWith { read ->
        reader.methods.singleOrNull {
            it.name == read.name && it.returnType == read.returns && AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.parameterTypes.map(Any::toString) == listOf(HIGHLIGHT_OBJECT)
        } ?: throw PatchException("$HIGHLIGHT_PATCH: $STORY_HIGHLIGHT_READER has no static ${read.returns} ${read.name}($HIGHLIGHT_OBJECT)")
    }
    return {
        stubs.forEach { (read, stub) ->
            if (stub.implementation!!.instructions.first().opcode == Opcode.CHECK_CAST) return@forEach
            stub.addInstructions(0, read.body())
        }
    }
}
