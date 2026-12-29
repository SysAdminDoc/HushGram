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

/** The extension's stub having Instagram describe a video file, as its gallery does, for a sender's chat. */
internal const val CLIP_OF_STUB = "clipOf"

/** The extension's stub sending a described video through a sender. */
internal const val SEND_VIDEO_STUB = "sendVideo"

/** Loaded by Instagram's video send for a chat, the one its gallery calls, on the GIF sender's class. */
internal const val VIDEO_SEND_STRING = "DirectThreadFragment.sendVideoMessage"

/** Logged by the class whose static describes a video file as a ClipInfo. */
internal const val CLIP_UTIL_STRING = "ClipInfoUtil"

internal const val GIF_URL = "Lcom/instagram/model/mediasize/GifUrlImpl;"
internal const val FRAGMENT = "Landroidx/fragment/app/Fragment;"
internal const val CLIP_INFO = "Lcom/instagram/pendingmedia/model/ClipInfo;"
internal const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"

private const val SENDER_PATCH = "Keyboard GIFs and stickers in chats"
private const val OBJECT_TYPE = "Ljava/lang/Object;"
private const val STRING_TYPE = "Ljava/lang/String;"
private const val VIEW_TYPE = "Landroid/view/View;"
private const val FILE_TYPE = "Ljava/io/File;"
private const val MESSAGE_ID_TYPE = "Lcom/instagram/model/direct/messageid/MessageIdentifier;"

/**
 * What a keyboard GIF or sticker needs to go into the chat as a video, on one build.
 *
 * [send] is the sender's video send, the one Instagram's gallery calls (`LX/02Vp;->GiW` on 460's
 * 386614099, `LX/03EE;->GrE` on 386614098, `LX/02WF;->GjJ` on 386614100, `LX/02Vq;->GiW` on 386614101):
 * (reply, caption, ClipInfo, upload, source, String, client context, String, thread, Z, Z). A null
 * reply, caption and upload are what Instagram's own gallery path hands it for a plain video, and the
 * send makes the upload from the clip. The source must not be null. [clip] is Instagram's own public
 * static (UserSession, File, J) builder of a ClipInfo, which reads the file's size, turn and colors
 * (`LX/0EVD;->A01` on 386614099). [session] is the sender's account, the UserSession it holds.
 */
internal data class VideoSend(
    val send: Method,
    val clip: Method,
    val session: Field,
)

/**
 * What a keyboard GIF needs to go out as Instagram's own GIF message, on one build.
 *
 * [send] is the GIF and sticker send of a chat's sender (`LX/02Vp;->Ffy` on 460's 386614099, `LX/03EE;->FoV`
 * on 386614098, `LX/02WF;->Fgd` on 386614100): (View, reply, pick, MessageIdentifier, client context,
 * source, entry point, String), declared by [face], the one interface the sender's class implements
 * with it. [pickFactory] is the pick's own static (GifUrlImpl, id, user name) builder, which wraps the
 * GIF in the animated media Instagram's send reads. [screen] is the sender's field holding its chat
 * screen, a Fragment. [setup] makes the sender, a new instance at [made] in its code. [video] is its
 * video send, or null on a build where it can't be fitted.
 */
internal data class GifSender(
    val send: MethodReference,
    val face: String,
    val pickFactory: Method,
    val screen: Field,
    val setup: Method,
    val made: Int,
    val video: VideoSend?,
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
    val video = try {
        videoSend(sender)
    } catch (refusal: PatchException) {
        patchLog.info("${refusal.message}. Keyboard GIFs with no GIF id and stickers open the send screen.")
        null
    }
    return GifSender(send, face, pickFactory, screen, setup, made, video)
}

/**
 * Finds [VideoSend] on [sender]'s class, or refuses with what's missing: the one public instance
 * method loading [VIDEO_SEND_STRING] taking a ClipInfo third, five Strings and two booleans, the one
 * public UserSession field, and the one public static (UserSession, File, J) ClipInfo builder in the
 * public classes loading [CLIP_UTIL_STRING].
 */
internal fun videoSend(sender: ClassDef): VideoSend {
    val send = sender.methods.filter { method ->
        val parameters = method.parameterTypes.map(Any::toString)
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && parameters.size == 11 &&
            parameters[2] == CLIP_INFO && parameters.subList(4, 9).all { it == STRING_TYPE } &&
            parameters[9] == "Z" && parameters[10] == "Z" && loadsString(method, VIDEO_SEND_STRING)
    }.singleOrNull() ?: refuseGif("${sender.type} has no one video send loading \"$VIDEO_SEND_STRING\"")
    if (!AccessFlags.PUBLIC.isSet(send.accessFlags)) refuseGif("${sender.type}->${send.name} isn't public")
    val session = sender.fields.singleOrNull { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == USER_SESSION }
        ?: refuseGif("${sender.type} holds no one UserSession")
    if (!AccessFlags.PUBLIC.isSet(session.accessFlags)) refuseGif("${sender.type}->${session.name} isn't public")
    publicClass(CLIP_INFO)
    val clip = classesLoadingString(CLIP_UTIL_STRING).filter { AccessFlags.PUBLIC.isSet(it.accessFlags) }.flatMap { it.methods }
        .singleOrNull {
            AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == CLIP_INFO &&
                it.parameterTypes.map(Any::toString) == listOf(USER_SESSION, FILE_TYPE, "J")
        } ?: refuseGif("no one public static ($USER_SESSION${FILE_TYPE}J)$CLIP_INFO in a class logging \"$CLIP_UTIL_STRING\"")
    return VideoSend(send, clip, session)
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
 * no reply, no message id, the client context, [PICKER_SOURCE] and [PICKER_ENTRY]. Where the sender's
 * video send fits ([videoSend]) it writes the two video stubs too ([fillVideoStubs]), so a GIF with no
 * GIF id or a sticker goes into the chat as a short video. True when the sender went in; false, with a
 * note, when this build has no such sender or the extension no stubs, and the keyboard's pictures keep
 * opening the send screen.
 */
internal fun handGifSenderToKeyboardMedia(): Boolean {
    val owner = mutableClassDefByOrNull(KEYBOARD_GIF_MESSAGE)
    if (owner == null) {
        patchLog.info("$SENDER_PATCH: the extension has no $KEYBOARD_GIF_MESSAGE. Keyboard GIFs open the send screen.")
        return false
    }
    val found = try {
        gifSender()
    } catch (refusal: PatchException) {
        patchLog.info("${refusal.message}. Keyboard GIFs open the send screen.")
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
    found.video?.let { fillVideoStubs(it) }
    val setup = mutableClassDefBy(found.setup.definingClass).methods.first {
        it.name == found.setup.name && it.parameterTypes.map(Any::toString) == found.setup.parameterTypes.map(Any::toString) &&
            it.returnType == found.setup.returnType
    }
    val register = (setup.implementation!!.instructions.elementAt(found.made) as OneRegisterInstruction).registerA
    setup.addInstructions(found.made + 2, "invoke-static/range { v$register .. v$register }, $SENDER_HOOK")
    return true
}

/**
 * Writes the extension's two video stubs for [video]. KeyboardGifMessage.clipOf(sender, path, length)
 * reads the sender's UserSession and answers Instagram's own ClipInfo of the file at the path, made by
 * its builder with the length as a long. KeyboardGifMessage.sendVideo(sender, clip, path, client context)
 * hands the clip to the sender's video send as Instagram's gallery path does for a plain video: no
 * reply, no caption, no upload (the send makes it from the clip), the path as the source, which must
 * not be null, the client context, no thread id for its logging, and both flags off. True once handed over.
 */
private fun fillVideoStubs(video: VideoSend) {
    val session = video.session
    val clip = video.clip
    // Locals v0 to v3 (the account, the file, the length as a long), then the sender, the path and the length.
    fillStub(
        KEYBOARD_GIF_MESSAGE, CLIP_OF_STUB, OBJECT_TYPE, 7,
        """
            check-cast p0, ${session.definingClass}
            iget-object v0, p0, ${session.definingClass}->${session.name}:$USER_SESSION
            new-instance v1, $FILE_TYPE
            invoke-direct { v1, p1 }, $FILE_TYPE-><init>($STRING_TYPE)V
            int-to-long v2, p2
            invoke-static { v0, v1, v2, v3 }, ${clip.definingClass}->${clip.name}($USER_SESSION${FILE_TYPE}J)$CLIP_INFO
            move-result-object v0
            return-object v0
        """,
        parameters = listOf(OBJECT_TYPE, STRING_TYPE, "I"),
    )
    val send = video.send
    val sendCall = "${send.definingClass}->${send.name}(${send.parameterTypes.joinToString("")})V"
    // Locals v0 to v11, then the sender, the clip, the path and the client context in v12 to v15. The
    // send's twelve registers go as one range, v0 to v11.
    fillStub(
        KEYBOARD_GIF_MESSAGE, SEND_VIDEO_STUB, "Z", 16,
        """
            check-cast p0, ${send.definingClass}
            check-cast p1, $CLIP_INFO
            move-object v0, p0
            const/4 v1, 0x0
            const/4 v2, 0x0
            move-object v3, p1
            const/4 v4, 0x0
            move-object v5, p2
            const/4 v6, 0x0
            move-object v7, p3
            const/4 v8, 0x0
            const/4 v9, 0x0
            const/4 v10, 0x0
            const/4 v11, 0x0
            invoke-virtual/range { v0 .. v11 }, $sendCall
            const/4 v0, 0x1
            return v0
        """,
        parameters = listOf(OBJECT_TYPE, OBJECT_TYPE, STRING_TYPE, STRING_TYPE),
    )
}
