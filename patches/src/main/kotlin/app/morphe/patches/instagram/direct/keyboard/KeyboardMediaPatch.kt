/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.keyboard

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patches.instagram.feed.commentlinebreaks.COMMENT_FIELD
import app.morphe.patches.instagram.feed.commentlinebreaks.CreateInputConnectionFingerprint
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterHeldAt
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

internal const val KEYBOARD_MEDIA_STATUS = "keyboardMedia"

private const val PATCH = "Keyboard GIFs and stickers in chats"

/**
 * Keyboard GIFs and stickers in chats (#643): handed the field, the EditorInfo it filled in and the
 * InputConnection it made, right before they go to the keyboard. Answers the connection to return.
 */
internal const val CONNECTION_HOOK = "$EXTENSION_PACKAGE/direct/KeyboardMedia;->connection(" +
    "Ljava/lang/Object;Landroid/view/inputmethod/EditorInfo;Landroid/view/inputmethod/InputConnection;)" +
    "Landroid/view/inputmethod/InputConnection;"

/** Instagram's screen for media shared into a chat from another app, which the extension opens. */
internal const val SEND_SCREEN = "Lcom/instagram/direct/share/handler/DirectExternalMediaShareActivity;"

/** The extra that screen reads a chat's id from (Intent.EXTRA_SHORTCUT_ID), as Android's sharing shortcuts send it. */
internal const val CHAT_EXTRA = "android.intent.extra.shortcut.ID"

/**
 * Hands the field, its EditorInfo and its InputConnection to [CONNECTION_HOOK] before each
 * return-object of the message box field's onCreateInputConnection, on the return's own label so
 * every way there passes through, and returns what the hook answers. A chat's message box is the
 * same class as the comment box ([COMMENT_FIELD]), told apart by its view id in the extension. The
 * field is the method's `this`, which nothing writes; the EditorInfo is read from whichever register
 * still holds it there. A build where `this` isn't sure to be there, the EditorInfo is in no sure
 * register, a register sits past v15, or a return is inside a try block (where the call could throw
 * into a handler not expecting it) is left out with a note, and answers 0.
 */
internal fun handConnectionToKeyboardMedia(): Int {
    val method = CreateInputConnectionFingerprint.matchAllOrNull().orEmpty().map { it.method }
        .filter { it.definingClass == COMMENT_FIELD }.distinctBy { it.name }.singleOrNull()
    if (method == null) {
        patchLog.info("$PATCH found no onCreateInputConnection in $COMMENT_FIELD to hand the keyboard's connection on from.")
        return 0
    }
    val implementation = method.implementation!!
    val code = implementation.instructions.toList()
    val addresses = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> addresses[index + 1] = addresses[index] + instruction.codeUnits }
    val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
    val guarded = returns.filter { at ->
        implementation.tryBlocks.any { block -> addresses[at] >= block.startCodeAddress && addresses[at] < block.startCodeAddress + block.codeUnitCount }
    }
    if (returns.isEmpty() || guarded.isNotEmpty()) {
        patchLog.info("$PATCH: $COMMENT_FIELD returns ${returns.size} times, $guarded inside a try block. $PATCH goes in without its hook.")
        return 0
    }
    val sites = try {
        method.requireThisIntact(PATCH, returns)
        val self = method.localRegisterCount()
        returns.associateWith { at -> listOf(self, method.parameterHeldAt(PATCH, 0, at), (code[at] as OneRegisterInstruction).registerA) }
    } catch (refusal: PatchException) {
        patchLog.info("${refusal.message}. $PATCH goes in without its hook.")
        return 0
    }
    val unusable = sites.filterValues { (self, info, result) -> maxOf(self, info, result) > 15 || result == self || result == info }
    if (unusable.isNotEmpty()) {
        patchLog.info("$PATCH: $COMMENT_FIELD returns at ${unusable.keys} with registers ${unusable.values} the hook can't take. $PATCH goes in without its hook.")
        return 0
    }
    for (at in returns.sortedDescending()) {
        val (self, info, result) = sites.getValue(at)
        method.addInstructionsAtControlFlowLabel(
            at,
            """
                invoke-static { v$self, v$info, v$result }, $CONNECTION_HOOK
                move-result-object v$result
            """,
        )
    }
    return returns.size
}

/**
 * Lets the keyboard's GIFs and stickers go into a chat (#643). Instagram's message box tells the
 * keyboard it takes no pictures, so keyboards refuse to send one there. While the switch is on, the
 * extension lists GIF, PNG and WebP for a chat's message box and takes a picture the keyboard sends,
 * then opens Instagram's own screen for media shared into a chat with it, where you tap Send. Nothing
 * is sent without that tap, and no request of HushGram's own goes out. In the default selection with
 * its switch off. A build the hook can't go into keeps the switch hidden.
 */
@Suppress("unused")
val keyboardMediaPatch = patch(
    name = "Keyboard GIFs and stickers in chats",
    description = "Lets you pick a GIF or sticker in your keyboard while you write in a chat. Instagram's send screen " +
        "opens with it, and it goes to the chat when you tap Send. Starts off. Turn it on in HushGram settings > Messages.",
) {
    category("Messages")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(KEYBOARD_MEDIA_STATUS)
        if (handConnectionToKeyboardMedia() > 0) enableStatus(KEYBOARD_MEDIA_STATUS)
    }
}
