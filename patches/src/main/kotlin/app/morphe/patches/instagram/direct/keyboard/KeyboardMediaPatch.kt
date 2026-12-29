/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.keyboard

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.feed.commentlinebreaks.COMMENT_FIELD
import app.morphe.patches.instagram.feed.commentlinebreaks.CreateInputConnectionFingerprint
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterHeldAt
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation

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

/** The extension class holding the hook and the share pass stub. */
internal const val KEYBOARD_MEDIA = "$EXTENSION_PACKAGE/direct/KeyboardMedia;"

/** The extension's stub whose body [handSharePassToKeyboardMedia] writes: (send intent, picture's address), true once issued. */
internal const val SHARE_PASS_STUB = "issueMediaToken"

/** The extra Instagram's share pass rides in, the one its send screen looks for on a file of Instagram's own. */
internal const val SHARE_PASS_EXTRA = "com.instagram.share.ISSUED_MEDIA_TOKEN"

private const val INTENT = "Landroid/content/Intent;"
private const val URI = "Landroid/net/Uri;"

/**
 * Instagram's issuer of its share pass: the one public static (Intent, Uri)V method, in a public
 * class, loading [SHARE_PASS_EXTRA] (`LX/0seV;->A00` on 460's 386614099, `LX/0rHu;` on 386614098,
 * `LX/0ns2;` on 386614100). It keeps a random token in its class's map with the address and the
 * time and puts it on the intent as that extra. Its sibling, (Intent, Uri)Z, is the check: the send
 * screen ([SEND_SCREEN], through `LX/0sOf;->A00`) takes an address with a token under ten minutes old
 * for it, or another app's address Instagram has been let read, and otherwise shows its
 * "direct_share_intent_unsupported_file_type" toast and closes. Instagram's QR code and profile
 * shares issue one the same way. Null when there isn't exactly one.
 */
internal fun sharePassIssuer(): Method? = classesLoadingString(SHARE_PASS_EXTRA)
    .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) }
    .flatMap { it.methods }
    .filter { method ->
        AccessFlags.PUBLIC.isSet(method.accessFlags) && AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.returnType == "V" && method.parameterTypes.map(Any::toString) == listOf(INTENT, URI) &&
            loadsString(method, SHARE_PASS_EXTRA)
    }
    .singleOrNull()

/**
 * Writes KeyboardMedia.issueMediaToken(send, address) as a call to [sharePassIssuer] with both, then
 * true, so the picture the extension offers carries Instagram's own pass. False with a note when the
 * stub or the issuer isn't there; the stub then keeps its false and the patch goes in without its hook.
 */
internal fun handSharePassToKeyboardMedia(): Boolean {
    val owner = mutableClassDefByOrNull(KEYBOARD_MEDIA)
    val stub = owner?.methods?.singleOrNull {
        it.name == SHARE_PASS_STUB && it.parameterTypes.map(Any::toString) == listOf(INTENT, URI) &&
            it.returnType == "Z" && AccessFlags.STATIC.isSet(it.accessFlags)
    }
    if (owner == null || stub == null) {
        patchLog.info("$KEYBOARD_MEDIA has no static $SHARE_PASS_STUB($INTENT$URI)Z. $PATCH goes in without its hook.")
        return false
    }
    val issuer = sharePassIssuer()
    if (issuer == null) {
        patchLog.info("No one method of Instagram's issues its share pass \"$SHARE_PASS_EXTRA\". $PATCH goes in without its hook.")
        return false
    }
    val call = "${issuer.definingClass}->${issuer.name}($INTENT$URI)V"
    // A stub written already starts with its call rather than the false it answers as built.
    if (stub.implementation!!.instructions.first().opcode == Opcode.INVOKE_STATIC) return true
    // D8 may build the stub's false in a parameter's register, so the body gets a fresh one local.
    val written = ImmutableMethod(stub.definingClass, stub.name, stub.parameters, stub.returnType,
        stub.accessFlags, stub.annotations, stub.hiddenApiRestrictions,
        ImmutableMethodImplementation(3, emptyList(), null, null)).toMutable().apply {
        addInstructions(
            0,
            """
                invoke-static { p0, p1 }, $call
                const/4 v0, 0x1
                return v0
            """,
        )
    }
    owner.methods.remove(stub)
    owner.methods.add(written)
    return true
}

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
 * then opens Instagram's own screen for media shared into a chat with the keyboard's own file, where
 * you tap Send. That screen asks for the share pass Instagram issues for an address, so the extension
 * has Instagram issue one first ([handSharePassToKeyboardMedia]). Nothing goes from that screen
 * without that tap. A GIF the keyboard gives a Tenor or Giphy address for goes straight into the chat
 * instead, as Instagram's own GIF message through the send its GIF picker uses, and anything else
 * (Samsung Keyboard's GIFs and stickers come with no address) as a short video through the chat's
 * video send, the one its gallery uses ([handGifSenderToKeyboardMedia]); a build without those sends
 * opens the send screen. No request of HushGram's own goes out. In the default selection with its
 * switch off. A build the hook or the pass can't go into keeps the switch hidden.
 */
@Suppress("unused")
val keyboardMediaPatch = patch(
    name = "Keyboard GIFs and stickers in chats",
    description = "Lets you pick a GIF or sticker in your keyboard while you write in a chat. A GIF from your keyboard's " +
        "GIF search goes straight to the chat and plays there. Anything else goes to the chat as a short video. " +
        "Starts off. Turn it on in HushGram settings > Messages.",
) {
    category("Messages")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(KEYBOARD_MEDIA_STATUS)
        // Without the pass Instagram's send screen may refuse the picture, so the keyboard isn't offered pictures at all.
        if (handSharePassToKeyboardMedia() && handConnectionToKeyboardMedia() > 0) {
            enableStatus(KEYBOARD_MEDIA_STATUS)
            // A build without Instagram's GIF and video sends as the extension needs them opens the send screen.
            handGifSenderToKeyboardMedia()
        }
    }
}
