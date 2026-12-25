/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.commentlinebreaks

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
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
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction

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
 * The comment box's text field, a class name Redex keeps. Its onCreateInputConnection (#1189) puts
 * Send back after the field's own settings: it sets the Send action and clears the flag that shows
 * Return. Other text fields (search, messages, notes, Compose) never hold the comment box, so they
 * keep Instagram's keyboard untouched.
 */
internal const val COMMENT_FIELD = "Lcom/instagram/ui/widget/textview/ComposerAutoCompleteTextView;"

private const val IME_OPTIONS = "Landroid/view/inputmethod/EditorInfo;->imeOptions:I"

/**
 * Hands the EditorInfo to [EDITOR_INFO_HOOK] before each return-object of [COMMENT_FIELD]'s
 * onCreateInputConnection, on the return's own label so every way there passes through. The
 * EditorInfo is read from whichever register still holds the parameter there. A build whose field
 * doesn't rewrite the keyboard's options there, holds a return inside a try block (where the call
 * could throw into a handler not expecting it) or keeps the EditorInfo nowhere sure is left out
 * with a warning. The hook itself only acts on a field the extension marked as the comment box.
 */
internal fun BytecodePatchContext.handEditorInfoToLineBreaks(): Int {
    val method = CreateInputConnectionFingerprint.matchAllOrNull().orEmpty().map { it.method }
        .filter { it.definingClass == COMMENT_FIELD }.distinctBy { it.name }.singleOrNull()
    if (method == null) {
        patchLog.warning("$PATCH found no onCreateInputConnection in $COMMENT_FIELD to hand the keyboard's settings on from.")
        return 0
    }
    val implementation = method.implementation!!
    val code = implementation.instructions.toList()
    if (code.none { it.opcode == Opcode.IPUT && (it as ReferenceInstruction).reference.toString() == IME_OPTIONS }) {
        patchLog.warning("$PATCH: $COMMENT_FIELD no longer rewrites the keyboard's options. $PATCH goes in without its keyboard hook.")
        return 0
    }
    val addresses = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> addresses[index + 1] = addresses[index] + instruction.codeUnits }
    val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
    val guarded = returns.filter { at ->
        implementation.tryBlocks.any { block -> addresses[at] >= block.startCodeAddress && addresses[at] < block.startCodeAddress + block.codeUnitCount }
    }
    if (guarded.isNotEmpty()) {
        patchLog.warning("$PATCH: $COMMENT_FIELD returns inside a try block at $guarded. $PATCH goes in without its keyboard hook.")
        return 0
    }
    val holders = try {
        returns.associateWith { method.parameterHeldAt(PATCH, 0, it) }
    } catch (refusal: PatchException) {
        patchLog.warning("${refusal.message}. $PATCH goes in without its keyboard hook.")
        return 0
    }
    for (at in returns.sortedDescending()) {
        val register = holders.getValue(at)
        method.addInstructionsAtControlFlowLabel(at, "invoke-static/range { v$register .. v$register }, $EDITOR_INFO_HOOK")
    }
    return returns.size
}

/**
 * Lets a comment run over more than one line (#1189): the comment box's keyboard shows Return
 * instead of Send. See CommentLineBreaks in the extension.
 *
 * The extension makes the box's field multi-line as it takes focus, started by the application-start
 * hook the settings patch already writes. From 459 the field fills in Send again in its own
 * onCreateInputConnection, so that override alone hands its EditorInfo to the extension before
 * returning, and the extension puts Return back for the comment box alone. In the default selection
 * with its switch off.
 */
@Suppress("unused")
val commentLineBreaksPatch = bytecodePatch(
    name = "Line breaks in comments",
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
