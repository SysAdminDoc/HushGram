/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.likes

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method

/**
 * Shows a post's like count when its poster hid it and Instagram's server still sent it. Only how
 * the like rows draw changes: the owner's own menus and the request that changes the setting read
 * the flag elsewhere. In the default selection with its switch off.
 */
@Suppress("unused")
val showHiddenLikeCountsPatch = bytecodePatch(
    name = "Show hidden like counts",
    description = "Shows how many likes a post or reel has when its owner hid the count, as long as Instagram's " +
        "server still sends the number. If it doesn't, nothing changes. Starts off. Turn it on in HushGram settings > Feed.",
) {
    category("Feed")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("hiddenLikeCounts")
        applyHiddenLikeCounts(findHiddenLikeCounts())
        enableStatus("hiddenLikeCounts")
    }
}

/**
 * The poster's id and the flag go through [HIDDEN_DECISION] first thing in the decider, the flag as
 * an int, and what it answers is what the decider tests, so every caller of the decider gets the
 * answer for its own poster; the like count reader hands its tree and what it read to
 * [SAW_LIKE_COUNT] right after the read, before its own null test; each like row hands its tree and
 * the flag it just read to [ROW_READ] (boxed first where an outlined helper answered a boolean, and
 * the tree read again out of its field where the row kept the flag over it), and both note under the post's poster whether that post's
 * count came; and the four stubs are filled with Instagram's own reads on the tree, so the
 * extension reads the flag, the count, the poster and the poster's id the way Instagram reads its
 * own fields.
 */
internal fun BytecodePatchContext.applyHiddenLikeCounts(anchors: HiddenLikeCountAnchors) {
    mutable(anchors.counter).addInstructions(
        anchors.countAt + 1,
        "invoke-static { v${anchors.tree}, v${anchors.count} }, $SAW_LIKE_COUNT",
    )
    mutable(anchors.decider).addInstructions(
        0,
        """
            invoke-static/range { v${anchors.poster} .. v${anchors.flag} }, $HIDDEN_DECISION
            move-result v${anchors.flag}
        """,
    )

    // Each like row hands the post it just read the flag of, and the flag, to the extension, which
    // looks at that post's own count and poster. Later reads first, so earlier indexes stay where they were.
    for ((method, reads) in anchors.rows.groupBy { it.method.toString() }.values.map { it.first().method to it }) {
        val target = mutable(method)
        for (row in reads.sortedByDescending { it.at }) {
            // A row that kept the flag over its tree reads the tree again, into a free local.
            val tree = row.treeField?.let { "iget-object v${row.tree}, v${it.owner}, ${it.field}\n" } ?: ""
            // A row reading through an outlined helper kept a boolean, boxed for the hook in a free local.
            val hook = row.box?.let { box ->
                """
                    invoke-static/range { v${row.flag} .. v${row.flag} }, $BOX_BOOLEAN
                    move-result-object v$box
                    invoke-static { v${row.tree}, v$box }, $ROW_READ
                """
            } ?: "invoke-static { v${row.tree}, v${row.flag} }, $ROW_READ"
            target.addInstructions(row.at + 1, tree + hook)
        }
    }

    val stubs = listOf(
        TREE_FLAG_STUB to anchors.treeFlagRead,
        TREE_COUNT_STUB to anchors.countRead,
        TREE_CHILD_STUB to anchors.childRead,
        TREE_TEXT_STUB to anchors.textRead,
    )
    for ((stub, read) in stubs) {
        mutableClassDefBy(HIDDEN_LIKE_COUNTS).methods.single {
            it.name == stub && AccessFlags.STATIC.isSet(it.accessFlags)
        }.addInstructions(
            0,
            """
                check-cast p0, ${read.definingClass}
                invoke-interface { p0, p1 }, ${read.definingClass}->${read.name}(I)${read.returnType}
                move-result-object p0
                return-object p0
            """,
        )
    }
}

private fun BytecodePatchContext.mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
            it.returnType == method.returnType
    }
