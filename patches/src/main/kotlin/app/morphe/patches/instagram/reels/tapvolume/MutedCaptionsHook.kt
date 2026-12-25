/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tapvolume

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.reel.rewriteStub
import app.morphe.patches.instagram.feed.sound.FEED_CONTROLLER_STRING
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.classesLoading
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

internal const val MUTED_CAPTIONS = "$EXTENSION_PACKAGE/reels/MutedCaptions;"
internal const val CAPTIONS_ON = "$MUTED_CAPTIONS->captionsOn()Z"

/** Instagram's Captions switch, show_video_captions, as its per-user settings number it (off to start). */
internal const val SHOW_VIDEO_CAPTIONS = 0x15136812

private const val MUTED_CAPTIONS_PATCH = "Control taps and volume on Reels"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"

/**
 * The read of Instagram's Captions switch (#1185): the static (UserSession)Z method that loads
 * [SHOW_VIDEO_CAPTIONS] and asks the per-user settings for it as a Boolean (LX/05vR;->A02 on 386614099),
 * which every place deciding whether a video's captions show calls. The settings' writer and its
 * listener load the number too, in other shapes. Null with a warning when there isn't exactly one, it
 * has no local to borrow, or something jumps to its start: the rest of the patch still goes in, and
 * captions keep Instagram's switch.
 */
internal fun BytecodePatchContext.findCaptionsRead(): Method? {
    val found = classesLoading(SHOW_VIDEO_CAPTIONS.toLong()).flatMap { it.methods }.filter { it.readsCaptionsSwitch() }
    val method = found.singleOrNull()
    val refusal = when {
        method == null -> "expected one static (UserSession)Z read of the Captions setting ${SHOW_VIDEO_CAPTIONS.toString(16)}, found ${found.size}"
        method.localRegisterCount() < 1 -> "${method.definingClass}->${method.name} has no local for the answer"
        0 in method.jumpTargets() -> "something in ${method.definingClass}->${method.name} jumps to its start"
        else -> null
    }
    if (refusal != null) {
        patchLog.warning("$MUTED_CAPTIONS_PATCH: $refusal. Captions keep Instagram's own switch in this build.")
        return null
    }
    return method
}

/** Whether this is the static (UserSession)Z method loading [SHOW_VIDEO_CAPTIONS] and asking for it as a Boolean by number. */
internal fun Method.readsCaptionsSwitch(): Boolean {
    if (!AccessFlags.STATIC.isSet(accessFlags) || returnType != "Z" || parameterTypes.map(Any::toString) != listOf(USER_SESSION)) return false
    val code = implementation?.instructions?.toList() ?: return false
    val at = code.indexOfFirst { it.opcode == Opcode.CONST && (it as NarrowLiteralInstruction).narrowLiteral == SHOW_VIDEO_CAPTIONS }
    if (at < 0) return false
    val asked = code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.INVOKE_INTERFACE }
        ?.let { (it as ReferenceInstruction).reference as MethodReference } ?: return false
    return asked.parameterTypes.map(Any::toString) == listOf("I") && asked.returnType == "Ljava/lang/Boolean;"
}

/**
 * Asks the extension first thing in the Captions read whether captions show because the sound is off;
 * a yes returns true there, a no goes on to Instagram's own read.
 */
internal fun BytecodePatchContext.applyMutedCaptions(read: Method) {
    val method = mutableClassDefBy(read.definingClass).methods.single {
        it.name == read.name && it.returnType == "Z" && it.parameterTypes.map(Any::toString) == listOf(USER_SESSION) &&
            AccessFlags.STATIC.isSet(it.accessFlags)
    }
    method.addInstructionsWithLabels(
        0,
        """
            invoke-static { }, $CAPTIONS_ON
            move-result v0
            if-eqz v0, :read
            const/4 v0, 0x1
            return v0
        """,
        ExternalLabel("read", method.getInstruction(0)),
    )
}

internal const val FEED_CAPTIONS_SOUND = "$MUTED_CAPTIONS->feedSound(Ljava/lang/Object;I)V"
internal const val SUBTITLES_STUB = "subtitles"
internal const val OWN_CAPTIONS_STUB = "instagramCaptions"

/** What the video player's subtitle call traces, the call the feed video's Captions menu row makes. */
internal const val SUBTITLE_TRACE = "HeroManager.setSubtitleLanguage"

private const val FOCUS_LISTENER = "Landroid/media/AudioManager\$OnAudioFocusChangeListener;"

/**
 * What the feed half (#1185) needs: the feed audio controller's sound setter, the fields leading from
 * that controller to the feed's player (as its own volume call reads them), the player's subtitle
 * call, and the controller's user session for Instagram's own Captions read.
 */
internal class FeedCaptionsSite(
    val setter: Method,
    val holder: FieldReference,
    val controller: FieldReference,
    val player: FieldReference,
    val subtitles: MethodReference,
    val session: FieldReference,
)

/**
 * The feed's sound setter (#1185). The feed controller (the class loading [FEED_CONTROLLER_STRING],
 * LX/03kF on 386614099) keeps one audio controller, the field whose class listens for audio focus
 * (LX/03kR). Its one instance (ZI)V method sets the feed's sound on or off; every feed video start and
 * every tap on a feed video's speaker goes through it (LX/03kR;->A0F). Its private (FI)V volume call
 * reads the player through three fields, audio controller to holder to feed controller to player
 * (LX/05Wb), and that player's (Z)V method tracing [SUBTITLE_TRACE] turns its captions on or off.
 * Null with a warning when any of it doesn't match, can't be reached from the extension, or something
 * jumps to the setter's start: reels still get their captions, feed videos keep Instagram's.
 */
internal fun BytecodePatchContext.findFeedCaptionsSite(): FeedCaptionsSite? {
    fun leftOut(why: String): FeedCaptionsSite? {
        patchLog.warning("$MUTED_CAPTIONS_PATCH: $why. Feed videos keep Instagram's own captions in this build.")
        return null
    }
    val controllers = classesLoadingString(FEED_CONTROLLER_STRING)
    val controller = controllers.singleOrNull() ?: return leftOut("expected one class loading \"$FEED_CONTROLLER_STRING\", found ${controllers.size}")
    val audios = controller.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.map { it.type }.distinct()
        .mapNotNull { classDefByOrNull(it) }.filter { FOCUS_LISTENER in it.interfaces }
    val audio = audios.singleOrNull() ?: return leftOut("expected ${controller.type} to keep one audio focus listener, found ${audios.size}")
    val setters = audio.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.implementation != null &&
            it.parameterTypes.map(Any::toString) == listOf("Z", "I")
    }
    val setter = setters.singleOrNull() ?: return leftOut("expected one (ZI)V sound setter in ${audio.type}, found ${setters.size}")
    if (0 in setter.jumpTargets()) return leftOut("something in ${audio.type}->${setter.name} jumps to its start")

    // The volume call: a private (FI)V of the audio controller handing the player a volume.
    val volumes = audio.methods.filter { method ->
        AccessFlags.PRIVATE.isSet(method.accessFlags) && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.returnType == "V" && method.parameterTypes.map(Any::toString) == listOf("F", "I") &&
            method.code().count { it.opcode == Opcode.INVOKE_VIRTUAL && it.method()?.parameterTypes?.map(Any::toString) == listOf("F", "I") } == 1
    }
    val volume = volumes.singleOrNull() ?: return leftOut("expected one private (FI)V volume call in ${audio.type}, found ${volumes.size}")
    val playerType = volume.code().single { it.opcode == Opcode.INVOKE_VIRTUAL && it.method()?.parameterTypes?.map(Any::toString) == listOf("F", "I") }
        .method()!!.definingClass
    val reads = volume.code().filter { it.opcode == Opcode.IGET_OBJECT }.map { (it as ReferenceInstruction).reference as FieldReference }
    val player = reads.singleOrNull { it.definingClass == controller.type && it.type == playerType }
    val toController = reads.singleOrNull { it.type == controller.type }
    val holder = reads.singleOrNull { it.definingClass == audio.type && it.type == toController?.definingClass }
    if (player == null || toController == null || holder == null) {
        return leftOut("${audio.type}->${volume.name} doesn't read the player through a holder and the feed controller")
    }
    val playerClass = classDefByOrNull(playerType) ?: return leftOut("the player $playerType isn't in the app")
    val subtitleCalls = playerClass.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("Z") &&
            loadsString(it, SUBTITLE_TRACE)
    }
    val subtitles = subtitleCalls.singleOrNull() ?: return leftOut("expected one (Z)V subtitle call tracing \"$SUBTITLE_TRACE\" in $playerType, found ${subtitleCalls.size}")
    val sessions = audio.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == USER_SESSION }
    val session = sessions.singleOrNull() ?: return leftOut("expected ${audio.type} to keep one $USER_SESSION field, found ${sessions.size}")

    // The extension's stubs read every piece from its own package, so each must be public in a public class.
    fun open(type: String, name: String): Boolean {
        val owner = classDefByOrNull(type) ?: return false
        val flags = owner.fields.singleOrNull { it.name == name }?.accessFlags ?: owner.methods.firstOrNull { it.name == name }?.accessFlags ?: return false
        return opensTo(MUTED_CAPTIONS, type, flags)
    }
    if (!opensTo(MUTED_CAPTIONS, audio.type, AccessFlags.PUBLIC.value) || !open(audio.type, holder.name) || !open(audio.type, session.name) ||
        !open(holder.definingClass, toController.name) || !open(controller.type, player.name) || !opensTo(MUTED_CAPTIONS, playerType, subtitles.accessFlags)
    ) {
        return leftOut("the extension can't reach the feed player from ${audio.type}")
    }
    return FeedCaptionsSite(
        setter, ImmutableFieldReference.of(holder), ImmutableFieldReference.of(toController), ImmutableFieldReference.of(player),
        ImmutableMethodReference(playerType, subtitles.name, listOf("Z"), "V"), ImmutableFieldReference.of(session),
    )
}

/**
 * Hands [FEED_CAPTIONS_SOUND] the audio controller and the sound first thing in the feed's sound
 * setter, and fills the extension's two stubs: the player's subtitle call, reached the way the volume
 * call reaches the player, and Instagram's Captions read ([read], the one [applyMutedCaptions] asks
 * first) with the controller's session, -1 when there is none.
 */
internal fun BytecodePatchContext.applyFeedCaptions(site: FeedCaptionsSite, read: Method) {
    val setter = mutableClassDefBy(site.setter.definingClass).methods.single {
        it.name == site.setter.name && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("Z", "I")
    }
    setter.addInstructions(0, "invoke-static/range { p0 .. p1 }, $FEED_CAPTIONS_SOUND")

    val bridges = mutableClassDefBy(MUTED_CAPTIONS)
    fun stub(name: String) = bridges.methods.single { it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) }
    val audio = site.setter.definingClass
    rewriteStub(
        bridges, stub(SUBTITLES_STUB), 2,
        """
            check-cast p0, $audio
            iget-object v0, p0, ${site.holder}
            if-eqz v0, :done
            iget-object v0, v0, ${site.controller}
            if-eqz v0, :done
            iget-object v0, v0, ${site.player}
            if-eqz v0, :done
            const/4 v1, 0x0
            if-eqz p1, :call
            const/4 v1, 0x1
            :call
            invoke-virtual { v0, v1 }, ${site.subtitles}
            :done
            return-void
        """,
    )
    rewriteStub(
        bridges, stub(OWN_CAPTIONS_STUB), 1,
        """
            check-cast p0, $audio
            iget-object v0, p0, ${site.session}
            if-eqz v0, :unknown
            invoke-static { v0 }, ${read.definingClass}->${read.name}($USER_SESSION)Z
            move-result v0
            return v0
            :unknown
            const/4 v0, -0x1
            return v0
        """,
    )
}

private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

private fun Instruction.method(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
