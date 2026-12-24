/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.commentlinebreaks

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.parameterHeldAt
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

internal const val COMMENT_LINE_BREAKS_STATUS = "commentLineBreaks"

private const val PATCH = "Line breaks in comments"

/**
 * Line breaks in comments (#1189): handed the EditorInfo a text field fills for the keyboard, right
 * before it goes back. The extension turns Send into Return there for the comment box alone.
 */
internal const val EDITOR_INFO_HOOK =
    "$EXTENSION_PACKAGE/feed/CommentLineBreaks;->editorInfo(Landroid/view/inputmethod/EditorInfo;)V"

private const val EDITOR_INFO = "Landroid/view/inputmethod/EditorInfo;"
private const val INPUT_CONNECTION = "Landroid/view/inputmethod/InputConnection;"

/**
 * Every override of View.onCreateInputConnection in Instagram's code: Android calls it by that
 * name, so it keeps it in every build. Instagram's comment field fills in the keyboard's Send there,
 * after anything the extension set on the field itself, which is why the field alone wasn't enough.
 */
internal object CreateInputConnectionFingerprint : Fingerprint(
    returnType = INPUT_CONNECTION,
    parameters = listOf(EDITOR_INFO),
    custom = { method, _ ->
        method.name == "onCreateInputConnection" && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            !AccessFlags.ABSTRACT.isSet(method.accessFlags) && method.implementation != null &&
            !method.definingClass.startsWith("Lapp/hushgram/")
    },
)

/**
 * Hands the EditorInfo to [EDITOR_INFO_HOOK] before each return-object of every
 * onCreateInputConnection override, on the return's own label so every way there passes through.
 * The EditorInfo is read from whichever register still holds the parameter there; an override
 * where none is sure to is left out with a warning, as is any build with none at all. The hook
 * itself only acts on a field the extension marked as the comment box.
 */
internal fun BytecodePatchContext.handEditorInfoToLineBreaks(): Int {
    val methods = CreateInputConnectionFingerprint.matchAllOrNull().orEmpty().map { it.method }
        .distinctBy { "${it.definingClass}->${it.name}" }
    var hooked = 0
    for (method in methods) {
        val code = method.implementation!!.instructions.toList()
        val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
        val holders = try {
            returns.associateWith { method.parameterHeldAt(PATCH, 0, it) }
        } catch (refusal: Exception) {
            patchLog.warning("${refusal.message}. $PATCH leaves ${method.definingClass} alone.")
            continue
        }
        for (at in returns.sortedDescending()) {
            val register = holders.getValue(at)
            method.addInstructionsAtControlFlowLabel(
                at,
                "invoke-static/range { v$register .. v$register }, $EDITOR_INFO_HOOK",
            )
        }
        hooked++
    }
    if (hooked == 0) patchLog.warning("$PATCH found no text field to hand the keyboard's settings on from.")
    return hooked
}

/**
 * Lets a comment run over more than one line (#1189): the comment box's keyboard shows Return
 * instead of Send. See CommentLineBreaks in the extension.
 *
 * The extension makes the box's field multi-line as it takes focus, started by the application-start
 * hook the settings patch already writes. On 459 the field fills in Send again in its own
 * onCreateInputConnection, so every override of it hands its EditorInfo to the extension before
 * returning, and the extension puts Return back for the comment box alone. In the default selection
 * with its switch off.
 */
@Suppress("unused")
val commentLineBreaksPatch = bytecodePatch(
    name = PATCH,
    description = "The keyboard shows Return instead of Send while you write a comment, so you can start a new line. " +
        "Post still sends it. Starts off. Turn it on in HushGram settings > Comments.",
) {
    category("Comments")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(COMMENT_LINE_BREAKS_STATUS)
        handEditorInfoToLineBreaks()
        enableStatus(COMMENT_LINE_BREAKS_STATUS)
    }
}
