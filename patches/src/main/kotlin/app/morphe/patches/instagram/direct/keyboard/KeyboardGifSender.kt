/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.keyboard

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.reels.partnership.fillStub
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

/** The extension class keeping the chats' GIF senders and sending a keyboard GIF through one. */
internal const val KEYBOARD_GIF_MESSAGE = "$EXTENSION_PACKAGE/direct/KeyboardGifMessage;"

/** Handed each GIF sender a chat screen makes, right after it's made. */
internal const val SENDER_HOOK = "$KEYBOARD_GIF_MESSAGE->sender(Ljava/lang/Object;)V"

/** The extension's stub answering a sender's chat view while its screen is resumed. */
internal const val CHAT_VIEW_STUB = "chatView"

/** The extension's stub sending a GIF message through a sender. */
internal const val SEND_ANIMATED_STUB = "sendAnimated"

/** Loaded by Instagram's GIF and sticker send for a chat, the one its picker calls. */
internal const val GIF_SEND_STRING = "DirectThreadFragment.sendGifOrStickerMessage"

/** Loaded by the static method that sets up a chat screen's controllers, which makes its GIF sender. */
internal const val CHAT_SETUP_STRING = "DirectThreadToggleController.create"

/** The source names Instagram's GIF picker in the composer hands that send. */
internal const val PICKER_SOURCE = "expression_tray"
internal const val PICKER_ENTRY = "composer_sticker"

internal const val GIF_URL = "Lcom/instagram/model/mediasize/GifUrlImpl;"
internal const val FRAGMENT = "Landroidx/fragment/app/Fragment;"

private const val SENDER_PATCH = "Keyboard GIFs and stickers in chats"
private const val OBJECT_TYPE = "Ljava/lang/Object;"
private const val STRING_TYPE = "Ljava/lang/String;"
private const val VIEW_TYPE = "Landroid/view/View;"
private const val MESSAGE_ID_TYPE = "Lcom/instagram/model/direct/messageid/MessageIdentifier;"

/**
 * What a keyboard GIF needs to go out as Instagram's own GIF message, on one build.
 *
 * [send] is the GIF and sticker send of a chat's sender (`LX/02Vp;->Ffy` on 460's 386614099, `LX/03EE;->FoV`
 * on 386614098, `LX/02WF;->Fgd` on 386614100): (View, reply, pick, MessageIdentifier, client context,
 * source, entry point, String), declared by [face], the one interface the sender's class implements
 * with it. [pickFactory] is the pick's own static (GifUrlImpl, id, user name) builder, which wraps the
 * GIF in the animated media Instagram's send reads. [screen] is the sender's field holding its chat
 * screen, a Fragment. [setup] makes the sender, a new instance at [made] in its code.
 */
internal data class GifSender(
    val send: MethodReference,
    val face: String,
    val pickFactory: Method,
    val screen: Field,
    val setup: Method,
    val made: Int,
)

/**
 * Finds [GifSender] on this build, or refuses with what's missing. The send is the one instance
 * method loading [GIF_SEND_STRING] with that shape; the setup is the one static method loading
 * [CHAT_SETUP_STRING] that makes exactly one instance of the sender's class, constructs it on the
 * next instruction and stores into it right after, where nothing jumps.
 */
internal fun gifSender(): GifSender {
    val send = classesLoadingString(GIF_SEND_STRING).flatMap { it.methods }.filter { method ->
        val parameters = method.parameterTypes.map(Any::toString)
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && parameters.size == 8 &&
            parameters[0] == VIEW_TYPE && parameters[3] == MESSAGE_ID_TYPE && parameters.drop(4).all { it == STRING_TYPE } &&
            loadsString(method, GIF_SEND_STRING)
    }.singleOrNull() ?: refuseGif("no one GIF and sticker send loads \"$GIF_SEND_STRING\"")
    val sender = publicClass(send.definingClass)
    val parameters = send.parameterTypes.map(Any::toString)
    val face = sender.interfaces.singleOrNull { type ->
        classDefByOrNull(type)?.methods?.any { it.name == send.name && it.parameterTypes.map(Any::toString) == parameters && it.returnType == "V" } == true
    } ?: refuseGif("${send.definingClass} implements no one interface declaring ${send.name}")
    publicClass(face)
    val pick = publicClass(parameters[2])
    val pickFactory = pick.methods.singleOrNull {
        AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags) && it.returnType == pick.type &&
            it.parameterTypes.map(Any::toString) == listOf(GIF_URL, STRING_TYPE, STRING_TYPE)
    } ?: refuseGif("${pick.type} has no one public static ($GIF_URL$STRING_TYPE$STRING_TYPE) builder")
    val url = publicClass(GIF_URL)
    if (url.methods.none { it.name == "<init>" && AccessFlags.PUBLIC.isSet(it.accessFlags) && it.parameterTypes.map(Any::toString) == listOf(STRING_TYPE, "F", "F") }) {
        refuseGif("$GIF_URL has no public (${STRING_TYPE}FF) constructor")
    }
    val screen = sender.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && isFragment(it.type) }.singleOrNull()
        ?: refuseGif("${sender.type} holds no one Fragment")
    if (!AccessFlags.PUBLIC.isSet(screen.accessFlags)) refuseGif("${sender.type}->${screen.name} isn't public")
    val fragment = publicClass(FRAGMENT)
    if (fragment.fields.none { it.name == "mView" && it.type == VIEW_TYPE && AccessFlags.PUBLIC.isSet(it.accessFlags) } ||
        fragment.methods.none { it.name == "isResumed" && it.returnType == "Z" && it.parameterTypes.isEmpty() && AccessFlags.PUBLIC.isSet(it.accessFlags) }
    ) refuseGif("$FRAGMENT has no public mView and isResumed()")

    val setups = classesLoadingString(CHAT_SETUP_STRING).flatMap { it.methods }.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) && loadsString(it, CHAT_SETUP_STRING)
    }.mapNotNull { method -> madeAt(method, sender.type)?.let { method to it } }
    val (setup, made) = setups.singleOrNull() ?: refuseGif("no one method loading \"$CHAT_SETUP_STRING\" makes ${sender.type} once")
    return GifSender(send, face, pickFactory, screen, setup, made)
}

/**
 * Where [method] makes its one [type]: the index of the new-instance, when the next instruction
 * constructs it with Object's constructor, the one after stores into it, and nothing jumps between.
 */
private fun madeAt(method: Method, type: String): Int? {
    val code = method.implementation?.instructions?.toList() ?: return null
    val made = code.indices.filter {
        code[it].opcode == Opcode.NEW_INSTANCE && ((code[it] as ReferenceInstruction).reference as TypeReference).type == type
    }.singleOrNull() ?: return null
    val register = (code[made] as OneRegisterInstruction).registerA
    val init = code.getOrNull(made + 1) as? FiveRegisterInstruction ?: return null
    val constructor = (init as ReferenceInstruction).reference as? MethodReference ?: return null
    if (init.opcode != Opcode.INVOKE_DIRECT || init.registerCount != 1 || init.registerC != register ||
        constructor.definingClass != OBJECT_TYPE || constructor.name != "<init>"
    ) return null
    val store = code.getOrNull(made + 2) ?: return null
    if (store.opcode != Opcode.IPUT_OBJECT || (store as TwoRegisterInstruction).registerB != register) return null
    if (method.jumpTargets().any { it == made + 1 || it == made + 2 }) return null
    return made
}

/** Whether [type] is androidx's Fragment or a class of the app's under it. */
private fun isFragment(type: String): Boolean {
    var at: String? = type
    repeat(8) {
        if (at == FRAGMENT) return true
        at = at?.let { classDefByOrNull(it)?.superclass } ?: return false
    }
    return false
}

private fun publicClass(type: String): ClassDef {
    val classDef = classDefByOrNull(type) ?: refuseGif("$type is missing")
    if (!AccessFlags.PUBLIC.isSet(classDef.accessFlags)) refuseGif("$type isn't public, so the extension can't reach it")
    return classDef
}

private fun refuseGif(why: String): Nothing = throw PatchException("$SENDER_PATCH: $why")

/**
 * Lets a keyboard GIF go out as Instagram's own GIF message (#643): hands each GIF sender a chat
 * screen makes to [SENDER_HOOK] right after its constructor, and writes the extension's two stubs.
 * KeyboardGifMessage.chatView(sender) reads the sender's screen and answers its view while it's
 * resumed, null otherwise. KeyboardGifMessage.sendAnimated(sender, id, url, width, height, client
 * context) builds the pick with Instagram's own builder from a GifUrlImpl of the GIF's address and size
 * and the provider id, and hands it to the sender's send as the composer's GIF picker does: no view,
 * no reply, no message id, the client context, [PICKER_SOURCE] and [PICKER_ENTRY]. True when it went
 * in; false, with a note, when this build has no such sender or the extension no stubs, and the
 * keyboard's GIFs keep going as short videos.
 */
internal fun handGifSenderToKeyboardMedia(): Boolean {
    val owner = mutableClassDefByOrNull(KEYBOARD_GIF_MESSAGE)
    if (owner == null) {
        patchLog.info("$SENDER_PATCH: the extension has no $KEYBOARD_GIF_MESSAGE. Keyboard GIFs go as videos.")
        return false
    }
    val found = try {
        gifSender()
    } catch (refusal: PatchException) {
        patchLog.info("${refusal.message}. Keyboard GIFs go as videos.")
        return false
    }
    val screen = found.screen
    val fragmentField = "${screen.definingClass}->${screen.name}:${screen.type}"
    fillStub(
        KEYBOARD_GIF_MESSAGE, CHAT_VIEW_STUB, VIEW_TYPE, 3,
        """
            check-cast p0, ${screen.definingClass}
            iget-object v0, p0, $fragmentField
            if-eqz v0, :none
            invoke-virtual { v0 }, $FRAGMENT->isResumed()Z
            move-result v1
            if-eqz v1, :none
            iget-object v0, v0, $FRAGMENT->mView:$VIEW_TYPE
            return-object v0
            :none
            const/4 v0, 0x0
            return-object v0
        """,
    )
    val send = found.send
    val pick = found.pickFactory
    val sendCall = "${found.face}->${send.name}(${send.parameterTypes.joinToString("")})V"
    // Locals v0 to v9, then the sender, the id, the address, the width, the height and the client
    // context in v10 to v15. The send's nine registers go as one range, v1 to v9.
    fillStub(
        KEYBOARD_GIF_MESSAGE, SEND_ANIMATED_STUB, "Z", 16,
        """
            check-cast p0, ${found.face}
            new-instance v0, $GIF_URL
            int-to-float v1, p3
            int-to-float v2, p4
            invoke-direct { v0, p2, v1, v2 }, $GIF_URL-><init>(${STRING_TYPE}FF)V
            const/4 v1, 0x0
            invoke-static { v0, p1, v1 }, ${pick.definingClass}->${pick.name}($GIF_URL$STRING_TYPE$STRING_TYPE)${pick.returnType}
            move-result-object v4
            move-object v1, p0
            const/4 v2, 0x0
            const/4 v3, 0x0
            const/4 v5, 0x0
            move-object v6, p5
            const-string v7, "$PICKER_SOURCE"
            const-string v8, "$PICKER_ENTRY"
            const/4 v9, 0x0
            invoke-interface/range { v1 .. v9 }, $sendCall
            const/4 v0, 0x1
            return v0
        """,
        parameters = listOf(OBJECT_TYPE, STRING_TYPE, STRING_TYPE, "I", "I", STRING_TYPE),
    )
    val setup = mutableClassDefBy(found.setup.definingClass).methods.first {
        it.name == found.setup.name && it.parameterTypes.map(Any::toString) == found.setup.parameterTypes.map(Any::toString) &&
            it.returnType == found.setup.returnType
    }
    val register = (setup.implementation!!.instructions.elementAt(found.made) as OneRegisterInstruction).registerA
    setup.addInstructions(found.made + 2, "invoke-static/range { v$register .. v$register }, $SENDER_HOOK")
    return true
}
