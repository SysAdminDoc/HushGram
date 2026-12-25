/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.comment

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.download.pandoGetter
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

internal const val SAVED_COMMENT_NATIVE = "$EXTENSION_PACKAGE/comment/SavedCommentNative;"

/** The comment fields Save comment keeps (#1243): the extension stub, the field's name in the server's model, what it answers. */
internal val SAVED_COMMENT_FIELDS = listOf(
    Triple("id", "pk", STRING),
    Triple("mediaId", "media_id", STRING),
    Triple("posted", "created_at", "Ljava/lang/Long;"),
)

/** The raw comment's getter for each of [SAVED_COMMENT_FIELDS], by the stub that reads it. */
internal class SavedCommentFacts(val getters: Map<String, MethodReference>)

/**
 * Save comment's reads on top of Copy username's (#1243), or null after the patch log says why. Each
 * getter is the tree-backed comment's one getter loading the field's hash, as Instagram's models read
 * them ([pandoGetter]), and must be on the raw comment's interface too, which every raw comment the
 * selected comment keeps answers. A build where any of them can't be told keeps Save comment without
 * a post link or posting time, and nothing of it is written.
 */
internal fun BytecodePatchContext.findSavedCommentFacts(surface: CommentSurface, classes: Map<String, ClassDef>): SavedCommentFacts? = try {
    if (SAVED_COMMENT_NATIVE !in classes) refuse("missing extension boundary $SAVED_COMMENT_NATIVE")
    for ((stub, _, returns) in SAVED_COMMENT_FIELDS) stub(SAVED_COMMENT_NATIVE, stub, listOf(OBJECT), returns)
    val raw = classes[surface.raw] ?: refuse("missing native class ${surface.raw}")
    requirePublic(raw)
    val getters = SAVED_COMMENT_FIELDS.associate { (stub, field, returns) ->
        val getter = pandoGetter(COPY_PATCH, surface.pando, field, returns)
        val declared = raw.methods.filter {
            it.name == getter.name && it.parameterTypes.isEmpty() && it.returnType == returns &&
                AccessFlags.PUBLIC.isSet(it.accessFlags) && !AccessFlags.STATIC.isSet(it.accessFlags)
        }.one("raw comment getter for $field")
        stub to ImmutableMethodReference.of(declared)
    }
    SavedCommentFacts(getters)
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. Save comment goes in without a post link or the comment's time.")
    null
}

/** Only called once Copy username's reads went in, which keep the raw comment on every selected comment. */
internal fun BytecodePatchContext.applySavedCommentFacts(surface: CommentSurface, facts: SavedCommentFacts) {
    for ((stub, getter) in facts.getters) {
        val returns = SAVED_COMMENT_FIELDS.single { it.first == stub }.third
        replace(stub(SAVED_COMMENT_NATIVE, stub, listOf(OBJECT), returns), 2, """
            instance-of v0, p0, ${surface.selectedType}
            if-eqz v0, :unsupported
            check-cast p0, ${surface.selectedType}
            iget-object p0, p0, ${surface.rawField}
            if-eqz p0, :unsupported
            invoke-interface { p0 }, $getter
            move-result-object p0
            return-object p0
            :unsupported
            const/4 v0, 0x0
            return-object v0
        """)
    }
}
